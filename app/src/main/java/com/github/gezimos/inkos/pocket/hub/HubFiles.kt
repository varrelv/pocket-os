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
    val ROOT_NAMES = listOf("Books", "Download", "Pocket OS")
    const val MAX_UPLOAD = 200L * 1024 * 1024
    const val MAX_LIST = 500
    val UPLOAD_EXT = setOf(
        "epub", "pdf", "mobi", "azw3", "azw", "fb2", "txt", "md", "rtf", "html", "htm", "djvu", "cbz", "cbr", "docx",
        "png", "jpg", "jpeg", "bmp", "gif", "webp"
    )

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
