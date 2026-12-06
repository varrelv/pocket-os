package com.github.gezimos.inkos.pocket.hub

import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * The only folders Pocket Hub can read or write. Every path is resolved under one of these roots and
 * checked again after canonicalization (so "..", absolute paths and symlinks cannot escape).
 */
object HubFiles {
    val ROOT_NAMES = listOf("Books", "Download", "Documents", "Pictures", "Pocket OS")
    const val MAX_UPLOAD = 500L * 1024 * 1024
    const val MAX_LIST = 1000

    private val BOOKS = setOf("epub", "pdf", "mobi", "azw3", "azw", "fb2", "djvu", "cbz", "cbr", "kepub")
    private val DOCS = setOf("txt", "md", "rtf", "doc", "docx", "odt", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "csv", "json", "html", "htm", "srt", "lua")
    private val IMAGES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif", "svg")
    private val AUDIO = setOf("mp3", "m4a", "m4b", "aac", "wav", "flac", "ogg", "opus")
    private val VIDEO = setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp")
    private val ARCHIVES = setOf("zip", "7z", "rar", "tar", "gz")
    /** Everything Pocket Hub accepts. Executables and installers (apk, sh, …) are never accepted. */
    val UPLOAD_EXT = BOOKS + DOCS + IMAGES + AUDIO + VIDEO + ARCHIVES

    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

    fun kind(name: String): String = when (ext(name)) {
        in BOOKS -> "book"; in IMAGES -> "image"; in AUDIO -> "audio"; in VIDEO -> "video"; in ARCHIVES -> "archive"
        in DOCS -> "document"; else -> "other"
    }

    fun mime(name: String): String = when (ext(name)) {
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"; "bmp" -> "image/bmp"
        "heic" -> "image/heic"; "heif" -> "image/heif"
        "mp3" -> "audio/mpeg"; "m4a", "m4b" -> "audio/mp4"; "aac" -> "audio/aac"; "wav" -> "audio/wav"; "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        "mp4", "m4v" -> "video/mp4"; "mov" -> "video/quicktime"; "webm" -> "video/webm"
        "pdf" -> "application/pdf"; "txt", "md", "srt", "csv" -> "text/plain; charset=utf-8"
        "epub" -> "application/epub+zip"; else -> "application/octet-stream"
    }

    /** Types that can be shown inline without running anything (no HTML, no SVG). */
    fun inlineSafe(mime: String) = mime.startsWith("image/") && mime != "image/svg+xml" || mime.startsWith("audio/") ||
        mime.startsWith("video/") || mime == "application/pdf" || mime.startsWith("text/plain")

    /** "Title - Author.ext", made safe; null when the title is unknown. */
    fun proposedName(title: String?, author: String?, ext: String): String? {
        val t = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val raw = if (author.isNullOrBlank()) t else "$t - ${author.trim()}"
        val clean = raw.map { if (it == '/' || it == '\\' || it.code < 32 || it in ":*?\"<>|") ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim().trimStart('.').take(170)
        return safeName("$clean.$ext")
    }

    fun storageBase(): File = Environment.getExternalStorageDirectory()

    fun root(name: String?, base: File = storageBase()): File? =
        ROOT_NAMES.firstOrNull { it == name }?.let { File(base, it) }

    /** A single file name, never a path. Returns null when it is unsafe. */
    fun safeName(name: String?): String? {
        val n = name?.trim() ?: return null
        if (n.isEmpty() || n.length > 180 || n.startsWith(".") || n.endsWith(".")) return null
        if (n.any { it == '/' || it == '\\' || it.code < 32 || it.code == 127 || it in ":*?\"<>|" }) return null
        return n
    }

    fun allowedUpload(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in UPLOAD_EXT

    /** Resolves [rel] (slash separated, may be empty) under [root]; null if it would leave the root. */
    fun resolve(root: File, rel: String?): File? {
        val r = rel ?: ""
        if (r.contains('\\') || r.contains('\u0000') || r.length > 1024) return null
        val parts = r.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        val f = if (parts.isEmpty()) root else File(root, parts.joinToString(File.separator))
        return try {
            val rc = root.canonicalFile
            val fc = f.canonicalFile
            if (fc == rc || fc.path.startsWith(rc.path + File.separator)) fc else null
        } catch (_: Exception) { null }
    }

    /** "name.ext", then "name (1).ext", "name (2).ext"… */
    fun uniqueTarget(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists() && i < 1000) { f = File(dir, "$stem ($i)$ext"); i++ }
        return f
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return hex(md.digest())
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

/** A small bounded walker for Pocket Hub's own folders (hidden entries and .sdr folders skipped). */
object FileScannerLite {
    fun walk(root: File, maxDepth: Int, maxFiles: Int): List<File> {
        val out = ArrayList<File>()
        val q = ArrayDeque<Pair<File, Int>>()
        q.add(root to 0)
        while (q.isNotEmpty() && out.size < maxFiles) {
            val (d, depth) = q.removeFirst()
            val kids = try { d.listFiles() } catch (_: Throwable) { null } ?: continue
            for (f in kids) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) { if (depth < maxDepth && !f.name.endsWith(".sdr", true)) q.add(f to depth + 1) }
                else { out += f; if (out.size >= maxFiles) break }
            }
        }
        return out
    }
}
