package com.github.gezimos.inkos.pocket.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/** One file found inside a granted folder tree. */
data class DocEntry(
    val docId: String,
    val uri: String,
    val name: String,
    val relPath: String, // path relative to the granted folder, e.g. "Fiction/Dune.epub"
    val size: Long,
    val lastModified: Long,
    val isDir: Boolean
)

/**
 * Read-only walker for Storage Access Framework trees, using DocumentsContract queries directly
 * (much faster than DocumentFile.listFiles on large folders). Depth-limited; skips hidden and cache folders.
 */
object SafScanner {
    private val COLS = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )
    private val SKIP_DIRS = setOf("cache", ".thumbnails", "thumbnails", "android", "lost+found", "temp", "tmp")

    fun children(ctx: Context, tree: Uri, docId: String, parentRel: String): List<DocEntry> {
        val out = ArrayList<DocEntry>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        try {
            ctx.contentResolver.query(childrenUri, COLS, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    out += DocEntry(
                        docId = id,
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                        name = name,
                        relPath = if (parentRel.isEmpty()) name else "$parentRel/$name",
                        size = if (c.isNull(3)) 0 else c.getLong(3),
                        lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                        isDir = isDir
                    )
                }
            }
        } catch (_: Exception) {
            // Permission lost or provider error: treat as empty; callers report status.
        }
        return out
    }

    /** Walks [tree] breadth-first and returns files accepted by [accept]. */
    fun walk(ctx: Context, tree: Uri, maxDepth: Int, maxFiles: Int = 5000, accept: (DocEntry) -> Boolean): List<DocEntry> {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val result = ArrayList<DocEntry>()
        var level = listOf(rootId to "")
        var depth = 0
        while (level.isNotEmpty() && depth <= maxDepth && result.size < maxFiles) {
            val next = ArrayList<Pair<String, String>>()
            for ((id, rel) in level) {
                for (e in children(ctx, tree, id, rel)) {
                    if (e.isDir) {
                        val n = e.name.lowercase()
                        if (!n.startsWith(".") && n !in SKIP_DIRS && !n.endsWith(".sdr")) {
                            next += e.docId to e.relPath
                        }
                    } else if (accept(e)) {
                        result += e
                    }
                }
            }
            level = next
            depth++
        }
        return result
    }

    fun readText(ctx: Context, uri: String, maxBytes: Int = 5 * 1024 * 1024): String? = try {
        ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { ins ->
            val bytes = ins.readBytes()
            if (bytes.size > maxBytes) null else String(bytes, Charsets.UTF_8)
        }
    } catch (_: Exception) {
        null
    }

    fun hasPermission(ctx: Context, tree: Uri): Boolean =
        ctx.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }

    fun displayName(tree: Uri): String {
        val id = try { DocumentsContract.getTreeDocumentId(tree) } catch (_: Exception) { return tree.toString() }
        // External storage ids look like "primary:Books/Fiction"; show the readable part only.
        val path = id.substringAfter(':', id)
        return if (path.isBlank()) "Internal storage" else "Internal storage › " + path.replace("/", " › ")
    }
}
