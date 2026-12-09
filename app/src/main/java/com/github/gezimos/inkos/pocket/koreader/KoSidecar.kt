package com.github.gezimos.inkos.pocket.koreader

import java.io.File

/**
 * A book's KOReader sidecar (`book.sdr/metadata.<ext>.lua`): reading position, percent, status, annotations, and
 * everything else KOReader keeps per book. Located exactly like frontend/docsettings.lua does it: the doc, dir and
 * hash locations and their `.old` backups are candidates, the most recently modified valid one wins, and a new file
 * goes to the location chosen in KOReader's settings.
 *
 * Pocket OS merges into the parsed table and writes it back whole, so keys it does not know are kept untouched.
 * Its own bookkeeping lives under the `pocketos` key, which KOReader preserves like any unknown key.
 */
class KoSidecar private constructor(val book: File, val file: File, val data: MutableMap<Any, Any?>, val existed: Boolean, val mtime: Long) {

    val lastXPointer: String? get() = KoLua.str(data, "last_xpointer")
    val percentFinished: Double? get() = KoLua.num(data, "percent_finished")
    val status: String? get() = KoLua.str(KoLua.map(data, "summary"), "status")
    val partialMd5: String? get() = KoLua.str(data, "partial_md5_checksum")
    val pocketXPointer: String? get() = KoLua.str(KoLua.map(data, "pocketos"), "xpointer")
    val pocketWrittenAt: Long? get() = KoLua.long(KoLua.map(data, "pocketos"), "written")

    /** True when the stored position is not the one Pocket OS last wrote, i.e. KOReader moved it since. */
    val changedByKoreader: Boolean get() = existed && lastXPointer != null && lastXPointer != pocketXPointer

    @Suppress("UNCHECKED_CAST")
    fun annotations(): List<MutableMap<Any, Any?>> = KoLua.list(KoLua.map(data, "annotations")).mapNotNull { it as? MutableMap<Any, Any?> }

    companion object {
        fun sidecarFilename(book: File): String {
            val n = book.name
            val suffix = if (n.contains('.')) n.substringAfterLast('.') else "_"
            return "metadata.$suffix.lua"
        }

        /** docsettings getSidecarDir: path without its last suffix + ".sdr", under the chosen root. */
        fun sidecarDir(book: File, location: String, env: KoEnv): File? {
            val p = book.absolutePath
            val noExt = if (p.substringAfterLast('/').contains('.')) p.substringBeforeLast('.') else p
            return when (location) {
                "doc" -> File("$noExt.sdr")
                "dir" -> env.docSettingsDir?.let { File(it.absolutePath + "$noExt.sdr") }
                "hash" -> {
                    val h = KoDigest.partialMd5(book) ?: return File("$noExt.sdr")
                    env.hashDocSettingsDir?.let { File(it, "${h.substring(0, 2)}/$h.sdr") }
                }
                else -> null
            }
        }

        private fun candidates(book: File, env: KoEnv): List<File> {
            val name = sidecarFilename(book)
            val out = ArrayList<File>()
            sidecarDir(book, "doc", env)?.let { d -> out += File(d, name); out += File(d, "$name.old"); out += File(d, book.name + ".lua") }
            sidecarDir(book, "dir", env)?.let { d -> out += File(d, name); out += File(d, "$name.old") }
            if (env.hashLocationEnabled) sidecarDir(book, "hash", env)?.let { d -> out += File(d, name); out += File(d, "$name.old") }
            return out
        }

        /** Where KOReader itself would write a new sidecar for [book]. */
        fun preferredFile(book: File, env: KoEnv): File? =
            sidecarDir(book, env.metadataFolder, env)?.let { File(it, sidecarFilename(book)) }

        /**
         * Opens the sidecar KOReader would open (MRU among existing candidates, insertion order breaking ties, a
         * primary always beating its own `.old`). A missing sidecar gives an empty table bound to the preferred path.
         */
        fun open(book: File, env: KoEnv): KoSidecar? {
            val existing = candidates(book, env).withIndex().filter { runCatching { it.value.isFile && it.value.length() > 0 }.getOrDefault(false) }
            val sorted = existing.sortedWith(compareByDescending<IndexedValue<File>> { it.value.lastModified() / 1000 }.thenBy { it.index })
            for ((_, f) in sorted) {
                val parsed = try { KoLua.parseFile(f.readText()) } catch (_: Throwable) { null }
                if (parsed != null && parsed.isNotEmpty()) {
                    // Writes always go to the primary file, never to a ".old" backup or legacy name.
                    val target = if (f.name.endsWith(".old")) File(f.path.removeSuffix(".old"))
                        else if (f.name == book.name + ".lua") File(f.parentFile, sidecarFilename(book)) else f
                    return KoSidecar(book, target, parsed, true, if (target.isFile) target.lastModified() else 0L)
                }
            }
            val target = preferredFile(book, env) ?: return null
            return KoSidecar(book, target, LinkedHashMap(), false, 0L)
        }
    }

    /**
     * Writes the table back: a verified backup first, KOReader's own `.old` rotation (only when the current file is
     * older than 60 s, as LuaSettings:backup does), then an atomic replace. Returns null on success, else the reason.
     */
    fun save(): String? {
        return try {
            if (!KoBackup.ensure(listOf(file))) return "backup of ${file.name} failed"
            // Refuse to clobber a sidecar that changed after we read it (KOReader closed the book in between).
            if (file.isFile && file.lastModified() != mtime) return "sidecar changed while open; will merge on next sync"
            data["doc_path"] = book.absolutePath
            if (file.isFile && file.lastModified() < System.currentTimeMillis() - 60_000) {
                runCatching { file.copyTo(File(file.path + ".old"), overwrite = true) }
            }
            KoFiles.writeAtomic(file, KoLua.fileText(file.absolutePath, data))
            // Verify: what we wrote must parse back.
            if (KoLua.parseFile(file.readText()).isNullOrEmpty()) return "written sidecar did not verify"
            null
        } catch (t: Throwable) {
            "${t.javaClass.simpleName}: ${t.message}"
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun sub(key: String): MutableMap<Any, Any?> =
        (data[key] as? MutableMap<Any, Any?>) ?: LinkedHashMap<Any, Any?>().also { data[key] = it }

    /** Position as KOReader's ReaderRolling saves it, plus status/date like ReaderUI's summary. */
    fun setProgress(xpointer: String?, percent: Double, md5: String?, nowSec: Long) {
        if (xpointer != null) data["last_xpointer"] = xpointer
        data["percent_finished"] = percent.coerceIn(0.0, 1.0)
        if (md5 != null && data["partial_md5_checksum"] == null) data["partial_md5_checksum"] = md5
        val summary = sub("summary")
        if (summary["status"] == null) summary["status"] = "reading"
        summary["modified"] = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(nowSec * 1000))
        val p = sub("pocketos")
        p["xpointer"] = xpointer
        p["percent"] = percent
        p["written"] = nowSec
    }

    fun setStatus(status: String) { sub("summary")["status"] = status }

    /** Replaces the annotations array and flags it the way KOHighlights does, so KOReader re-sorts and refreshes it. */
    fun setAnnotations(list: List<Map<Any, Any?>>) {
        data["annotations"] = KoLua.fromList(list)
        data["annotations_externally_modified"] = true
    }
}
