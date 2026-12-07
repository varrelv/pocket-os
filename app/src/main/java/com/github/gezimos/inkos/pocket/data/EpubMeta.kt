package com.github.gezimos.inkos.pocket.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/** Embedded EPUB metadata. Missing values stay null: nothing is invented. */
data class EpubInfo(val title: String?, val author: String?, val series: String?, val coverFile: String?)

/**
 * Reads title, author, series and cover from an EPUB through a SAF content URI.
 * Read-only: the EPUB is never modified. Two streaming passes (SAF gives streams, not random access):
 *  1. container.xml + OPF text  →  metadata and cover href
 *  2. the cover entry only      →  grayscale thumbnail in app-private storage
 */
object EpubMeta {
    private const val MAX_TEXT = 2 * 1024 * 1024
    private const val MAX_IMAGE = 8 * 1024 * 1024
    private const val SRC_W = 720

    fun read(ctx: Context, uri: String, cacheKey: String): EpubInfo {
        val texts = HashMap<String, String>()
        var containerXml: String? = null
        try {
            ZipInputStream(ctx.contentResolver.openInputStream(Uri.parse(uri)) ?: return EpubInfo(null, null, null, null)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val n = e.name
                    val lower = n.lowercase()
                    if (lower == "meta-inf/container.xml") containerXml = readLimited(z, MAX_TEXT)
                    else if (lower.endsWith(".opf")) texts[n] = readLimited(z, MAX_TEXT) ?: continue
                }
            }
        } catch (_: Exception) {
            return EpubInfo(null, null, null, null)
        }
        // container.xml is the EPUB index, but some otherwise readable EPUBs contain
        // malformed/non-standard XML or point to a missing OPF. Treat it as a hint,
        // then fall back to an OPF entry discovered in the ZIP.
        val declaredOpfPath = containerXml?.let { rootfile(it) }
        val opfEntry = declaredOpfPath?.let { path ->
            texts.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }
        } ?: texts.entries.firstOrNull()
        val opfPath = opfEntry?.key ?: return EpubInfo(null, null, null, null)
        val opf = opfEntry.value
        val parsed = parseOpf(opf)
        val coverHref = parsed.coverHref?.let { resolve(opfPath, it) }
        val coverFile = coverHref?.let { extractCover(ctx, uri, it, cacheKey) }
        return EpubInfo(parsed.title, parsed.author, parsed.series, coverFile)
    }

    private fun readLimited(z: ZipInputStream, max: Int): String? {
        val buf = java.io.ByteArrayOutputStream()
        val tmp = ByteArray(8192)
        while (true) {
            val r = z.read(tmp)
            if (r < 0) break
            buf.write(tmp, 0, r)
            if (buf.size() > max) return null
        }
        return buf.toString("UTF-8")
    }

    /** A malformed container.xml must not prevent discovery of OPF files in the ZIP. */
    private fun rootfile(xml: String): String? {
        return try {
            val p = Xml.newPullParser()
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            p.setInput(xml.removePrefix("\uFEFF").reader())
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && local(p.name) == "rootfile") {
                    return p.getAttributeValue(null, "full-path")
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private data class Opf(val title: String?, val author: String?, val series: String?, val coverHref: String?)

    private fun local(n: String?) = n?.substringAfter(':')?.lowercase() ?: ""

    private fun parseOpf(xml: String): Opf {
        var title: String? = null
        var author: String? = null
        var series: String? = null
        var coverId: String? = null
        var coverHrefByProp: String? = null
        val items = HashMap<String, String>()
        var guessHref: String? = null
        try {
            val p = Xml.newPullParser()
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            p.setInput(xml.reader())
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    when (local(p.name)) {
                        "title" -> if (title == null) title = p.nextText().trim().ifBlank { null }
                        "creator" -> if (author == null) author = p.nextText().trim().ifBlank { null }
                        "meta" -> {
                            val name = p.getAttributeValue(null, "name")
                            val content = p.getAttributeValue(null, "content")
                            val prop = p.getAttributeValue(null, "property")
                            if (name == "cover") coverId = content
                            if (name == "calibre:series" && series == null) series = content
                            if (prop == "belongs-to-collection" && series == null) series = runCatching { p.nextText().trim() }.getOrNull()
                        }
                        "item" -> {
                            val id = p.getAttributeValue(null, "id")
                            val href = p.getAttributeValue(null, "href")
                            val props = p.getAttributeValue(null, "properties") ?: ""
                            val mt = p.getAttributeValue(null, "media-type") ?: ""
                            if (id != null && href != null) items[id] = href
                            if (props.split(' ').contains("cover-image") && href != null) coverHrefByProp = href
                            if (guessHref == null && mt.startsWith("image/") && href != null &&
                                (id?.contains("cover", true) == true || href.contains("cover", true))) guessHref = href
                        }
                    }
                }
                ev = p.next()
            }
        } catch (_: Exception) {
        }
        val href = coverHrefByProp ?: coverId?.let { items[it] } ?: guessHref
        return Opf(title, author, series, href)
    }

    private fun resolve(opfPath: String, href: String): String {
        val base = opfPath.substringBeforeLast('/', "")
        val raw = (if (base.isEmpty()) href else "$base/$href").substringBefore('#')
        val parts = ArrayList<String>()
        for (seg in Uri.decode(raw).split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts += seg
            }
        }
        return parts.joinToString("/")
    }

    private fun extractCover(ctx: Context, uri: String, entryName: String, cacheKey: String): String? {
        try {
            ZipInputStream(ctx.contentResolver.openInputStream(Uri.parse(uri)) ?: return null).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (!e.name.equals(entryName, true)) continue
                    val bytes = z.readBytesLimited(MAX_IMAGE) ?: return null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= SRC_W) sample *= 2
                    val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: return null
                    // Keep an untouched colour source; E-Ink processing happens per surface in EinkImages.
                    val w = minOf(SRC_W, src.width)
                    val h = (src.height.toFloat() * w / src.width).toInt().coerceAtLeast(1)
                    val out = if (w == src.width) src else Bitmap.createScaledBitmap(src, w, h, true).also { src.recycle() }
                    val dir = File(ctx.filesDir, "pocket_covers").apply { mkdirs() }
                    val f = File(dir, "$cacheKey.src.jpg")
                    FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    out.recycle()
                    return f.absolutePath
                }
            }
        } catch (_: Exception) {
        } catch (_: OutOfMemoryError) {
        }
        return null
    }

    private fun ZipInputStream.readBytesLimited(max: Int): ByteArray? {
        val buf = java.io.ByteArrayOutputStream()
        val tmp = ByteArray(16384)
        while (true) {
            val r = read(tmp)
            if (r < 0) break
            buf.write(tmp, 0, r)
            if (buf.size() > max) return null
        }
        return buf.toByteArray()
    }
}
