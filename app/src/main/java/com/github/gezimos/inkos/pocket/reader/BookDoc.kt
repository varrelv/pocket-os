package com.github.gezimos.inkos.pocket.reader

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.zip.ZipFile

data class TocEntry(val title: String, val spine: Int, val fragment: String?, val depth: Int)

data class SpineItem(val href: String, val mediaType: String, val linear: Boolean, val size: Long)

/**
 * A book opened for reading: EPUB 2/3 (OPF spine, NCX or nav TOC, embedded fonts incl. IDPF/Adobe obfuscation) or
 * plain TXT. Content is served entry by entry from the zip (nothing is unpacked), so memory stays small.
 */
interface BookDoc {
    val file: File
    val title: String?
    val authors: List<String>
    val language: String?
    val series: String?
    val spine: List<SpineItem>
    val toc: List<TocEntry>
    /** true when positions can be written as KOReader/crengine xpointers (EPUB); TXT uses percent only. */
    val xpointerCompatible: Boolean
    fun open(path: String): Pair<ByteArray, String>?
    fun close()

    /** Uncompressed size before spine item [i], for book-wide percent. */
    fun offsetBefore(i: Int): Long = spine.take(i).sumOf { it.size.coerceAtLeast(1) }
    val totalSize: Long get() = spine.sumOf { it.size.coerceAtLeast(1) }

    companion object {
        fun open(f: File): BookDoc = if (f.name.endsWith(".txt", true)) TxtDoc(f) else EpubDoc(f)
    }
}

class EpubDoc(override val file: File) : BookDoc {
    private val zip = ZipFile(file)
    private var opfDir = ""
    override var title: String? = null; private set
    override val authors = ArrayList<String>()
    override var language: String? = null; private set
    override var series: String? = null; private set
    var seriesIndex: String? = null; private set
    var identifier: String? = null; private set
    override val spine = ArrayList<SpineItem>()
    override val toc = ArrayList<TocEntry>()
    override val xpointerCompatible = true
    private val manifest = HashMap<String, Triple<String, String, String>>() // id -> (href, media-type, properties)
    private val obfuscated = HashMap<String, String>() // path -> algorithm

    init {
        val container = text("META-INF/container.xml") ?: throw IllegalArgumentException("Not an EPUB (no container.xml)")
        val opfPath = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(container)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("container.xml names no package")
        opfDir = if (opfPath.contains('/')) opfPath.substringBeforeLast('/') + "/" else ""
        parseOpf(text(opfPath) ?: throw IllegalArgumentException("Package document missing"))
        runCatching { text("META-INF/encryption.xml")?.let(::parseEncryption) }
        runCatching { buildToc() }
    }

    private fun entry(path: String) = zip.getEntry(path) ?: zip.getEntry(java.net.URLDecoder.decode(path, "UTF-8"))
        ?: zip.entries().asSequence().firstOrNull { it.name.equals(path, true) }

    private fun bytes(path: String): ByteArray? = entry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
    private fun text(path: String): String? = bytes(path)?.let { decodeXml(it) }

    private fun parser(xml: String): XmlPullParser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        .newPullParser().apply { setInput(java.io.StringReader(xml)) }

    private fun parseOpf(xml: String) {
        val p = parser(xml)
        val spineIds = ArrayList<Pair<String, Boolean>>()
        var tocId: String? = null
        var inMeta = false
        var cur: String? = null
        val sb = StringBuilder()
        var refines: String? = null
        var metaProp: String? = null
        val ids = HashMap<String, String>() // creator ids for refines
        var uidRef: String? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    val n = p.name
                    when (n) {
                        "package" -> uidRef = p.getAttributeValue(null, "unique-identifier")
                        "metadata" -> inMeta = true
                        "item" -> {
                            val id = p.getAttributeValue(null, "id") ?: ""
                            manifest[id] = Triple(resolve(opfDir, p.getAttributeValue(null, "href") ?: ""),
                                p.getAttributeValue(null, "media-type") ?: "", p.getAttributeValue(null, "properties") ?: "")
                        }
                        "spine" -> tocId = p.getAttributeValue(null, "toc")
                        "itemref" -> spineIds += (p.getAttributeValue(null, "idref") ?: "") to (p.getAttributeValue(null, "linear") != "no")
                        "meta" -> if (inMeta) {
                            val name = p.getAttributeValue(null, "name"); val content = p.getAttributeValue(null, "content")
                            if (name == "calibre:series") series = content
                            if (name == "calibre:series_index") seriesIndex = content
                            metaProp = p.getAttributeValue(null, "property"); refines = p.getAttributeValue(null, "refines")
                            cur = "meta"; sb.setLength(0)
                        }
                        else -> if (inMeta && p.namespace?.contains("purl.org/dc") == true) {
                            cur = n; sb.setLength(0)
                            if (n == "creator") p.getAttributeValue(null, "id")?.let { ids["#$it"] = "" }
                            if (n == "identifier") { val id = p.getAttributeValue(null, "id"); if (id != null && id == uidRef) cur = "uid" }
                        }
                    }
                }
                XmlPullParser.TEXT -> if (cur != null) sb.append(p.text)
                XmlPullParser.END_TAG -> {
                    val v = sb.toString().trim()
                    when {
                        p.name == "metadata" -> inMeta = false
                        cur == "title" && p.name == "title" -> { if (title == null && v.isNotEmpty()) title = v; cur = null }
                        cur == "creator" && p.name == "creator" -> { if (v.isNotEmpty()) authors += v; cur = null }
                        cur == "language" && p.name == "language" -> { if (language == null && v.isNotEmpty()) language = v; cur = null }
                        cur == "uid" && p.name == "identifier" -> { identifier = v; cur = null }
                        cur == "identifier" && p.name == "identifier" -> { if (identifier == null) identifier = v; cur = null }
                        cur == "meta" && p.name == "meta" -> {
                            if (metaProp == "belongs-to-collection" && series == null && v.isNotEmpty()) series = v
                            if (metaProp == "group-position" && seriesIndex == null && v.isNotEmpty()) seriesIndex = v
                            cur = null
                        }
                        p.name == cur -> cur = null
                    }
                }
            }
        }
        for ((id, linear) in spineIds) {
            val m = manifest[id] ?: continue
            spine += SpineItem(m.first, m.second, linear, entry(m.first)?.size ?: 0L)
        }
        if (spine.isEmpty()) throw IllegalArgumentException("EPUB has an empty spine")
        ncxPath = tocId?.let { manifest[it]?.first } ?: manifest.values.firstOrNull { it.second == "application/x-dtbncx+xml" }?.first
        navPath = manifest.values.firstOrNull { it.third.split(' ').contains("nav") }?.first
    }

    private var ncxPath: String? = null
    private var navPath: String? = null

    private fun spineIndexOf(path: String): Int {
        val clean = path.substringBefore('#')
        return spine.indexOfFirst { it.href == clean }
    }

    private fun buildToc() {
        navPath?.let { np ->
            val xml = text(np) ?: return@let
            val dir = if (np.contains('/')) np.substringBeforeLast('/') + "/" else ""
            // EPUB 3 nav: <nav epub:type="toc"> <ol><li><a href>..</a><ol>…
            val p = parser(xml)
            var inToc = false; var depth = -1; var href: String? = null; val sb = StringBuilder(); var inA = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "nav" -> { val t = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it) == "type" }?.let { p.getAttributeValue(it) }; inToc = t?.split(' ')?.contains("toc") == true }
                        "ol" -> if (inToc) depth++
                        "a", "span" -> if (inToc) { inA = true; sb.setLength(0); href = p.getAttributeValue(null, "href") }
                    }
                    XmlPullParser.TEXT -> if (inA) sb.append(p.text)
                    XmlPullParser.END_TAG -> when (p.name) {
                        "nav" -> inToc = false
                        "ol" -> if (inToc) depth--
                        "a", "span" -> if (inToc && inA) {
                            inA = false
                            val h = href
                            if (h != null) {
                                val full = resolve(dir, h)
                                val si = spineIndexOf(full)
                                if (si >= 0) toc += TocEntry(sb.toString().trim().replace(Regex("\\s+"), " "), si, h.substringAfter('#', "").ifBlank { null }, depth.coerceAtLeast(0))
                            }
                        }
                    }
                }
            }
        }
        if (toc.isNotEmpty()) return
        val np = ncxPath ?: return
        val xml = text(np) ?: return
        val dir = if (np.contains('/')) np.substringBeforeLast('/') + "/" else ""
        val p = parser(xml)
        var depth = -1; val sb = StringBuilder(); var inText = false; var label = ""
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "navPoint" -> { depth++; label = "" }
                    "text" -> { inText = true; sb.setLength(0) }
                    "content" -> {
                        val src = p.getAttributeValue(null, "src") ?: ""
                        val si = spineIndexOf(resolve(dir, src))
                        if (si >= 0) toc += TocEntry(label.ifBlank { "Section ${toc.size + 1}" }, si, src.substringAfter('#', "").ifBlank { null }, depth.coerceAtLeast(0))
                    }
                }
                XmlPullParser.TEXT -> if (inText) sb.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "navPoint" -> depth--
                    "text" -> { inText = false; label = sb.toString().trim().replace(Regex("\\s+"), " ") }
                }
            }
        }
    }

    private fun parseEncryption(xml: String) {
        val p = parser(xml)
        var alg: String? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "EncryptionMethod" -> alg = p.getAttributeValue(null, "Algorithm")
                "CipherReference" -> {
                    val uri = p.getAttributeValue(null, "URI") ?: continue
                    if (alg != null) obfuscated[resolve("", uri)] = alg
                }
            }
        }
    }

    /** IDPF (sha1 of the unique identifier, 1040 bytes) and Adobe (uuid bytes, 1024 bytes) font obfuscation. */
    private fun deobfuscate(path: String, data: ByteArray): ByteArray {
        val alg = obfuscated[path] ?: return data
        val id = identifier ?: return data
        val (key, len) = when {
            alg.contains("idpf.org/2008/embedding") ->
                MessageDigest.getInstance("SHA-1").digest(id.replace(Regex("[\\u0020\\u0009\\u000D\\u000A]"), "").toByteArray()) to 1040
            alg.contains("ns.adobe.com/pdf/enc#RC") -> {
                val hex = id.lowercase().removePrefix("urn:uuid:").replace("-", "").filter { it in "0123456789abcdef" }
                if (hex.length < 32) return data
                ByteArray(16) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() } to 1024
            }
            else -> return data
        }
        val out = data.copyOf()
        for (i in 0 until minOf(len, out.size)) out[i] = (out[i].toInt() xor key[i % key.size].toInt()).toByte()
        return out
    }

    override fun open(path: String): Pair<ByteArray, String>? {
        val p = path.trimStart('/')
        val data = bytes(p) ?: return null
        val type = manifest.values.firstOrNull { it.first == p }?.second?.ifBlank { null } ?: guessType(p)
        return deobfuscate(p, data) to type
    }

    override fun close() { runCatching { zip.close() } }

    companion object {
        fun resolve(base: String, href: String): String {
            val h = java.net.URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8")
            if (h.startsWith("/")) return h.trimStart('/')
            val parts = ArrayList(base.split('/').filter { it.isNotEmpty() })
            for (seg in h.split('/')) when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts += seg
            }
            return parts.joinToString("/")
        }

        fun guessType(p: String): String = when (p.substringAfterLast('.').lowercase()) {
            "xhtml", "xht" -> "application/xhtml+xml"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "webp" -> "image/webp"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            else -> "application/octet-stream"
        }

        fun decodeXml(b: ByteArray): String {
            val head = String(b, 0, minOf(b.size, 200), Charsets.ISO_8859_1)
            val enc = Regex("encoding\\s*=\\s*[\"']([A-Za-z0-9_\\-]+)[\"']").find(head)?.groupValues?.get(1)
            val cs = try { if (enc != null) Charset.forName(enc) else Charsets.UTF_8 } catch (_: Throwable) { Charsets.UTF_8 }
            var s = String(b, cs)
            if (s.startsWith("\uFEFF")) s = s.substring(1)
            return s
        }
    }
}

/** Plain text as a book: paragraphs on blank lines, split into ~120 KB sections so each page stays fast. */
class TxtDoc(override val file: File) : BookDoc {
    override val title: String? = null
    override val authors: List<String> = emptyList()
    override val language: String? = null
    override val series: String? = null
    override val toc = ArrayList<TocEntry>()
    override val xpointerCompatible = false
    private val sections = ArrayList<String>()
    override val spine = ArrayList<SpineItem>()

    init {
        val raw = file.readBytes()
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(raw)).toString()
        } catch (_: Throwable) { String(raw, Charset.forName("windows-1252")) }.removePrefix("\uFEFF").replace("\r\n", "\n")
        val paras = text.split(Regex("\\n\\s*\\n"))
        val sb = StringBuilder()
        fun flush() {
            if (sb.isEmpty()) return
            val i = sections.size
            sections += sb.toString(); sb.setLength(0)
            spine += SpineItem("section$i.html", "text/html", true, sections[i].length.toLong())
        }
        for (p in paras) {
            val t = p.trim()
            if (t.isEmpty()) continue
            val esc = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br/>")
            // Short lines in capitals or "Chapter N" become headings and TOC entries.
            if (t.length < 80 && !t.contains('\n') && (Regex("^(chapter|bab|part|book)\\b.*", RegexOption.IGNORE_CASE).matches(t) || (t == t.uppercase() && t.any { it.isLetter() }))) {
                toc += TocEntry(t, sections.size, null, 0)
                sb.append("<h2>").append(esc).append("</h2>\n")
            } else sb.append("<p>").append(esc).append("</p>\n")
            if (sb.length > 120_000) flush()
        }
        flush()
        if (spine.isEmpty()) { sections += ""; spine += SpineItem("section0.html", "text/html", true, 1) }
    }

    override fun open(path: String): Pair<ByteArray, String>? {
        val i = Regex("section(\\d+)\\.html").find(path)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val body = sections.getOrNull(i) ?: return null
        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"/><title>${file.nameWithoutExtension}</title></head><body>$body</body></html>"
        return html.toByteArray() to "text/html"
    }

    override fun close() {}
}
