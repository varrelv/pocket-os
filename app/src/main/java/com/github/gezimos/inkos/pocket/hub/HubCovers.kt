package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * Full-colour covers for Pocket Hub (the S4 keeps its own grayscale E-Ink thumbnails). Read-only:
 * EPUBs are opened as zip files, PDFs through PdfRenderer; results are cached in app storage.
 */
object HubCovers {
    private const val MAX_W = 600

    fun cover(ctx: Context, b: HubBook): File? {
        val dir = File(ctx.cacheDir, "hub_covers").apply { mkdirs() }
        val out = File(dir, "${b.id}.jpg")
        val src = File(b.path)
        if (out.isFile && (!src.isFile || out.lastModified() >= src.lastModified())) return out
        val none = File(dir, "${b.id}.none")
        if (none.isFile && src.isFile && none.lastModified() >= src.lastModified()) return fallback(b)
        val bmp = try {
            when {
                !src.isFile -> null
                b.format == "epub" -> epubCover(src)
                b.format == "pdf" -> pdfCover(src)
                b.format == "cbz" -> cbzCover(src)
                else -> null
            }
        } catch (_: Throwable) { null }
        if (bmp == null) { runCatching { none.writeText("") }; return fallback(b) }
        return try {
            FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
            bmp.recycle(); out
        } catch (_: Exception) { fallback(b) }
    }

    private fun fallback(b: HubBook): File? = b.coverFile?.let(::File)?.takeIf { it.isFile }

    private fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= MAX_W) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return scale(bmp)
    }

    private fun scale(bmp: Bitmap): Bitmap {
        if (bmp.width <= MAX_W) return bmp
        val h = bmp.height * MAX_W / bmp.width
        return Bitmap.createScaledBitmap(bmp, MAX_W, h, true).also { if (it != bmp) bmp.recycle() }
    }

    private fun epubCover(f: File): Bitmap? = ZipFile(f).use { z ->
        val href = EpubOpf.coverHref(z) ?: z.entries().asSequence().map { it.name }
            .firstOrNull { it.contains("cover", true) && it.lowercase().matches(Regex(".*\\.(jpe?g|png|gif|webp)")) }
            ?: return null
        val e = z.getEntry(href) ?: return null
        if (e.size > 15L * 1024 * 1024) return null
        decode(z.getInputStream(e).use { it.readBytes() })
    }

    private fun cbzCover(f: File): Bitmap? = ZipFile(f).use { z ->
        val e = z.entries().asSequence().filter { !it.isDirectory && it.name.lowercase().matches(Regex(".*\\.(jpe?g|png|webp)")) }
            .minByOrNull { it.name } ?: return null
        if (e.size > 15L * 1024 * 1024) return null
        decode(z.getInputStream(e).use { it.readBytes() })
    }

    private fun pdfCover(f: File): Bitmap? {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                if (r.pageCount == 0) return null
                r.openPage(0).use { p ->
                    val w = MAX_W
                    val h = (p.height.toFloat() / p.width * w).toInt().coerceIn(1, 2000)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return bmp
                }
            }
        }
    }
}

/** Minimal OPF reader (title, creator, cover href) for files Pocket Hub has random access to. Never writes. */
object EpubOpf {
    data class Meta(val title: String?, val author: String?)

    private fun opfPath(z: ZipFile): String? {
        val c = z.getEntry("META-INF/container.xml") ?: return null
        val xml = z.getInputStream(c).use { String(it.readBytes().take(200_000).toByteArray()) }
        return Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(xml)?.groupValues?.get(1)
    }

    private fun opf(z: ZipFile): Pair<String, String>? {
        val p = opfPath(z) ?: return null
        val e = z.getEntry(p) ?: return null
        if (e.size > 2L * 1024 * 1024) return null
        return p to z.getInputStream(e).use { String(it.readBytes()) }
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").trim()

    fun meta(f: File): Meta? = try {
        ZipFile(f).use { z ->
            val (_, x) = opf(z) ?: return null
            val title = Regex("<(?:\\w+:)?title[^>]*>([\\s\\S]*?)</(?:\\w+:)?title>").find(x)?.groupValues?.get(1)?.let(::unescape)
            val author = Regex("<(?:\\w+:)?creator[^>]*>([\\s\\S]*?)</(?:\\w+:)?creator>").find(x)?.groupValues?.get(1)?.let(::unescape)
            Meta(title?.takeIf { it.isNotBlank() }, author?.takeIf { it.isNotBlank() })
        }
    } catch (_: Exception) { null }

    fun coverHref(z: ZipFile): String? {
        val (path, x) = opf(z) ?: return null
        val base = path.substringBeforeLast('/', "")
        val items = Regex("<(?:\\w+:)?item\\b[^>]*>").findAll(x).map { it.value }.toList()
        fun attr(tag: String, a: String) = Regex("\\b$a\\s*=\\s*\"([^\"]*)\"").find(tag)?.groupValues?.get(1)
        val href = items.firstOrNull { attr(it, "properties")?.split(' ')?.contains("cover-image") == true }?.let { attr(it, "href") }
            ?: Regex("<(?:\\w+:)?meta\\b[^>]*name\\s*=\\s*\"cover\"[^>]*>").find(x)?.value?.let { attr(it, "content") }
                ?.let { id -> items.firstOrNull { attr(it, "id") == id }?.let { attr(it, "href") } }
            ?: return null
        val decoded = java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
        val full = if (base.isEmpty()) decoded else "$base/$decoded"
        // Normalize "a/../b".
        val parts = ArrayList<String>()
        full.split('/').forEach { if (it == "..") { if (parts.isNotEmpty()) parts.removeAt(parts.size - 1) } else if (it != "." && it.isNotEmpty()) parts += it }
        return parts.joinToString("/")
    }
}
