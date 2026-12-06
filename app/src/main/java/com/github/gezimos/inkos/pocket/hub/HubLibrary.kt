package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.net.Uri
import com.github.gezimos.inkos.pocket.data.FileScanner
import com.github.gezimos.inkos.pocket.data.LuaTable
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.insights.InsightsState
import com.github.gezimos.inkos.pocket.insights.KoStats
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** One annotation from a KOReader sidecar. Read-only copy; KOReader's file is never written. */
data class HubAnnotation(
    val id: String,
    val bookId: String,
    val kind: String,          // "highlight" | "bookmark"
    val text: String,
    val note: String?,
    val chapter: String?,
    val page: Int?,
    val datetime: String?,     // as KOReader wrote it, e.g. "2026-12-05 21:14:03"
    val drawer: String?,
    val color: String?
)

data class HubBook(
    val id: String,
    val path: String,
    val exists: Boolean,
    val title: String,
    val author: String?,
    val series: String?,
    val format: String,
    val size: Long,
    val added: Long,           // file modified time (ms), 0 if unknown
    val lastRead: Long,        // ms, from KOReader history or sidecar, 0 if never
    val status: String,        // reading | finished | on_hold | not_started | unknown
    val percent: Double?,      // 0..1 from KOReader's percent_finished
    val pages: Int?,
    val readSeconds: Long?,
    val pagesRead: Int?,
    val sidecar: String?,
    val annotations: List<HubAnnotation>,
    val coverFile: String?,    // grayscale E-Ink thumbnail Pocket OS already made, if any
    val statusDate: String? = null // KOReader's summary.modified (yyyy-MM-dd): when the status was last set
) {
    val highlights get() = annotations.filter { it.kind == "highlight" }
    val bookmarks get() = annotations.filter { it.kind == "bookmark" }
}

/**
 * The mirrored library for Pocket Hub: book files on the S4, KOReader history, KOReader sidecars
 * (progress, status, highlights, bookmarks) and KOReader statistics, reconciled by file path.
 * Everything is read-only. Status comes only from KOReader ("complete" = finished); nothing is guessed
 * from a percentage.
 */
object HubLibrary {
    val BOOK_EXT = setOf("epub", "pdf", "mobi", "azw3", "azw", "fb2", "txt", "djvu", "cbz", "docx", "rtf", "md", "html", "htm")
    private const val TTL_MS = 60_000L

    @Volatile private var cache: Pair<Long, List<HubBook>>? = null
    @Volatile private var otherFiles: Pair<Long, List<File>>? = null
    @Volatile var lastSync: Long = 0; private set
    @Volatile var lastError: String? = null; private set

    fun bookId(path: String): String = sha(path).take(16)

    private fun sha(s: String) = HubFiles.hex(MessageDigest.getInstance("SHA-1").digest(s.toByteArray()))

    fun koreaderDir(): File? = PocketAccess.roots().map { File(it, "koreader") }
        .firstOrNull { runCatching { it.isDirectory && (File(it, "history.lua").exists() || File(it, "settings").isDirectory || File(it, "docsettings").isDirectory) }.getOrDefault(false) }

    @Synchronized
    fun books(ctx: Context, force: Boolean = false): List<HubBook> {
        val c = cache
        if (!force && c != null && System.currentTimeMillis() - c.first < TTL_MS) return c.second
        return try {
            build(ctx).also { cache = System.currentTimeMillis() to it; lastSync = System.currentTimeMillis(); lastError = null }
        } catch (e: Exception) {
            lastError = e.message ?: "Library refresh failed"
            c?.second ?: emptyList()
        }
    }

    fun book(ctx: Context, id: String): HubBook? = books(ctx).firstOrNull { it.id == id }

    private fun canon(f: File): String = try { f.canonicalPath } catch (_: Exception) { f.absolutePath }

    private fun build(ctx: Context): List<HubBook> {
        val ko = koreaderDir()
        // 1. Book files.
        data class Seed(val file: File, var title: String?, var author: String?, var series: String?, var cover: String?)
        val seeds = LinkedHashMap<String, Seed>()
        for (b in PocketStore.library.value) {
            val f = if (b.uri.startsWith("file:")) Uri.parse(b.uri).path?.let(::File) else null
            if (f != null) seeds[canon(f)] = Seed(f, b.title, b.author, b.series, b.coverFile)
        }
        for (f in otherBookFiles()) { val k = canon(f); if (k !in seeds) seeds[k] = Seed(f, null, null, null, null) }
        // 2. KOReader history (may include books that are no longer on the device).
        val history = HashMap<String, Long>()
        ko?.let { File(it, "history.lua") }?.takeIf { it.isFile }?.let { h ->
            PocketStore.parseHistory(h.readText()).forEach { (p, t) ->
                val f = File(p); val k = if (f.exists()) canon(f) else p
                history[k] = maxOf(history[k] ?: 0L, t * 1000)
                if (k !in seeds) seeds[k] = Seed(f, null, null, null, null)
            }
        }
        // 3. KOReader statistics (per-book time and pages), matched by normalized title.
        val stats = (KoStats.load(ctx) as? InsightsState.Ready)?.data?.books?.associateBy { norm(it.title) } ?: emptyMap()

        val out = ArrayList<HubBook>()
        for ((key, s) in seeds) {
            val f = s.file
            val exists = runCatching { f.isFile }.getOrDefault(false)
            val ext = f.name.substringAfterLast('.', "").lowercase()
            val id = bookId(key)
            val sidecar = findSidecar(f, ext, ko)
            val meta = sidecar?.let { runCatching { LuaTable.parse(it.readText()) as? Map<*, *> }.getOrNull() }
            val props = meta?.get("doc_props") as? Map<*, *>
            val sum = meta?.get("summary") as? Map<*, *>
            val title = s.title ?: str(props?.get("title")) ?: f.name.substringBeforeLast('.').replace('_', ' ').trim()
            val author = s.author ?: str(props?.get("authors"))?.replace("\n", ", ")
            val percent = (meta?.get("percent_finished") as? Number)?.toDouble()?.coerceIn(0.0, 1.0)
            val pages = (meta?.get("doc_pages") as? Number)?.toInt() ?: ((meta?.get("stats") as? Map<*, *>)?.get("pages") as? Number)?.toInt()
            val koStatus = str(sum?.get("status"))
            val lastRead = history[key] ?: 0L
            val status = when {
                koStatus == "complete" -> "finished"
                koStatus == "abandoned" -> "on_hold"
                koStatus == "reading" -> "reading"
                meta != null -> "reading"            // KOReader keeps a sidecar only for opened books
                lastRead > 0 -> "unknown"            // opened, but its sidecar can't be found
                else -> "not_started"
            }
            val st = stats[norm(title)]
            out += HubBook(
                id = id, path = key, exists = exists, title = title, author = author?.takeIf { it.isNotBlank() }, series = s.series,
                format = ext.ifBlank { "?" }, size = if (exists) f.length() else 0, added = if (exists) f.lastModified() else 0,
                lastRead = maxOf(lastRead, st?.lastActivity?.times(1000) ?: 0L), status = status, percent = percent, pages = pages,
                readSeconds = st?.seconds, pagesRead = st?.pagesRead, sidecar = sidecar?.path,
                annotations = meta?.let { annotations(id, it) } ?: emptyList(), coverFile = s.cover,
                statusDate = str(sum?.get("modified"))
            )
        }
        return out.sortedByDescending { it.lastRead }
    }

    private fun otherBookFiles(): List<File> {
        val c = otherFiles
        if (c != null && System.currentTimeMillis() - c.first < 10 * 60_000L) return c.second
        val out = ArrayList<File>()
        for (r in PocketAccess.roots()) {
            FileScanner.walk(r, maxDepth = 7) { val e = it.name.substringAfterLast('.', "").lowercase(); e in BOOK_EXT && e != "epub" && e != "md" && e != "html" && e != "htm" }
                .forEach { d -> out += File(d.docId) }
        }
        otherFiles = System.currentTimeMillis() to out
        return out
    }

    fun invalidate() { cache = null; otherFiles = null }

    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun str(v: Any?): String? = (v as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** KOReader keeps sidecars next to the book (default), under koreader/docsettings, or under koreader/hashdocsettings. */
    fun findSidecar(book: File, ext: String, ko: File?): File? {
        val name = "metadata.$ext.lua"
        val stem = book.path.substringBeforeLast('.')
        val cands = ArrayList<File>()
        cands += File("$stem.sdr", name)
        if (ko != null) {
            cands += File(File(ko, "docsettings"), "${stem.trimStart('/')}.sdr/$name")
            if (runCatching { book.isFile }.getOrDefault(false)) partialMd5(book)?.let { md5 ->
                cands += File(ko, "hashdocsettings/${md5.take(2)}/$md5.sdr/$name")
            }
        }
        return cands.firstOrNull { runCatching { it.isFile && it.canRead() }.getOrDefault(false) }
    }

    /** KOReader's partial MD5 (util.partialMD5): 1 KB samples at 0, 1 KB, 4 KB, 16 KB … 1024·4^10. */
    fun partialMd5(f: File): String? = try {
        val md = MessageDigest.getInstance("MD5")
        RandomAccessFile(f, "r").use { raf ->
            val buf = ByteArray(1024)
            for (i in -1..10) {
                val off = if (i < 0) 0L else 1024L shl (2 * i)
                if (off >= raf.length()) break
                raf.seek(off)
                val n = raf.read(buf, 0, 1024)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        HubFiles.hex(md.digest())
    } catch (_: Exception) { null }

    private val AUTO_NOTE = Regex("""^Page \S+ .* @ \d{4}-\d{2}-\d{2}""", RegexOption.DOT_MATCHES_ALL)

    /** Reads both the current (`annotations`) and the older (`highlight` + `bookmarks`) KOReader formats. */
    fun annotations(bookId: String, meta: Map<*, *>): List<HubAnnotation> {
        val out = ArrayList<HubAnnotation>()
        val ann = meta["annotations"] as? Map<*, *>
        if (ann != null) {
            for (v in ann.values) {
                val a = v as? Map<*, *> ?: continue
                val isHighlight = a["pos0"] != null || a["drawer"] != null
                val text = str(a["text"]) ?: if (isHighlight) continue else ""
                out += make(bookId, if (isHighlight) "highlight" else "bookmark", text, str(a["note"]), str(a["chapter"]),
                    (a["pageno"] as? Number)?.toInt() ?: (a["page"] as? Number)?.toInt(), str(a["datetime"]), str(a["drawer"]), str(a["color"]),
                    a["pos0"]?.toString() ?: a["page"]?.toString())
            }
        } else {
            val bms = meta["bookmarks"] as? Map<*, *>
            bms?.values?.forEach { v ->
                val b = v as? Map<*, *> ?: return@forEach
                val highlighted = b["highlighted"] == true || b["pos0"] != null
                val page = (b["page"] as? Number)?.toInt()
                if (highlighted) {
                    val text = str(b["notes"]) ?: return@forEach
                    val note = str(b["text"])?.takeIf { it != text && !AUTO_NOTE.containsMatchIn(it) }
                    out += make(bookId, "highlight", text, note, str(b["chapter"]), page, str(b["datetime"]), null, null, b["pos0"]?.toString() ?: b["page"]?.toString())
                } else {
                    out += make(bookId, "bookmark", str(b["notes"]) ?: "", str(b["text"])?.takeIf { !AUTO_NOTE.containsMatchIn(it) }, str(b["chapter"]),
                        page, str(b["datetime"]), null, null, b["page"]?.toString())
                }
            }
            if (bms == null) (meta["highlight"] as? Map<*, *>)?.forEach { (pg, list) ->
                (list as? Map<*, *>)?.values?.forEach { v ->
                    val h = v as? Map<*, *> ?: return@forEach
                    val text = str(h["text"]) ?: return@forEach
                    out += make(bookId, "highlight", text, null, str(h["chapter"]), (pg as? Number)?.toInt(), str(h["datetime"]), str(h["drawer"]), null, h["pos0"]?.toString())
                }
            }
        }
        return out.distinctBy { it.id }.sortedWith(compareBy({ it.page ?: Int.MAX_VALUE }, { it.datetime ?: "" }))
    }

    private fun make(bookId: String, kind: String, text: String, note: String?, chapter: String?, page: Int?, dt: String?, drawer: String?, color: String?, pos: String?) =
        HubAnnotation(sha("$bookId|$kind|${pos ?: page}|$text").take(16), bookId, kind, text.take(20_000), note?.take(20_000), chapter, page, dt, drawer, color)
}
