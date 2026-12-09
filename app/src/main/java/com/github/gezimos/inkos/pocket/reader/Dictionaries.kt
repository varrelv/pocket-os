package com.github.gezimos.inkos.pocket.reader

import android.content.Context
import com.github.gezimos.inkos.pocket.data.PocketAccess
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/**
 * Offline StarDict dictionaries, the format KOReader uses: `.ifo` + `.idx` (or `.idx.gz`) + `.dict` or dictzip `.dict.dz`.
 * Found in `koreader/data/dict`, `dict`, `Dictionaries` and `Pocket OS/Dictionaries`. The index is loaded on first lookup
 * and binary-searched; definitions are read straight from the (dictzip) file by chunk, never unpacked.
 */
object Dictionaries {
    class Dict(val name: String, val ifo: File, val wordCount: Int, val sameType: String?) {
        @Volatile private var words: Array<String>? = null
        private var offsets = LongArray(0)
        private var sizes = IntArray(0)

        private fun base() = ifo.path.removeSuffix(".ifo")

        @Synchronized
        private fun load() {
            if (words != null) return
            val idxFile = File(base() + ".idx").takeIf { it.isFile } ?: File(base() + ".idx.gz")
            val raw = if (idxFile.name.endsWith(".gz")) GZIPInputStream(idxFile.inputStream()).use { it.readBytes() } else idxFile.readBytes()
            val w = ArrayList<String>(wordCount.coerceAtLeast(16)); val o = ArrayList<Long>(); val s = ArrayList<Int>()
            var i = 0
            val off64 = ifoValue("idxoffsetbits") == "64"
            while (i < raw.size) {
                var j = i; while (j < raw.size && raw[j] != 0.toByte()) j++
                w += String(raw, i, j - i, Charsets.UTF_8)
                j++
                var off = 0L
                val n = if (off64) 8 else 4
                for (k in 0 until n) off = (off shl 8) or (raw[j + k].toLong() and 0xff)
                j += n
                var sz = 0
                for (k in 0 until 4) sz = (sz shl 8) or (raw[j + k].toInt() and 0xff)
                j += 4
                o += off; s += sz; i = j
            }
            offsets = o.toLongArray(); sizes = s.toIntArray(); words = w.toTypedArray()
        }

        private fun ifoValue(key: String) = ifo.readLines().firstOrNull { it.startsWith("$key=") }?.substringAfter('=')

        /** StarDict sorts by g_ascii_strcasecmp: only A-Z fold, other characters compare as they are. */
        private fun fold(s: String): String { val c = s.toCharArray(); for (i in c.indices) if (c[i] in 'A'..'Z') c[i] = c[i] + 32; return String(c) }

        fun lookup(word: String): List<String> {
            load()
            val ws = words ?: return emptyList()
            var lo = 0; var hi = ws.size - 1; var hit = -1
            val key = fold(word)
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = compareUtf8(fold(ws[mid]), key)
                if (c == 0) { hit = mid; hi = mid - 1 } else if (c < 0) lo = mid + 1 else hi = mid - 1
            }
            if (hit < 0) return emptyList()
            val out = ArrayList<String>()
            var k = hit
            while (k < ws.size && ws[k].equals(word, true) && out.size < 4) { out += read(offsets[k], sizes[k]); k++ }
            return out
        }

        /** strcmp on UTF-8 bytes (Kotlin compares UTF-16 units, which differs above U+FFFF). */
        private fun compareUtf8(a: String, b: String): Int {
            val x = a.toByteArray(); val y = b.toByteArray()
            for (i in 0 until minOf(x.size, y.size)) { val d = (x[i].toInt() and 0xff) - (y[i].toInt() and 0xff); if (d != 0) return d }
            return x.size - y.size
        }

        private fun read(off: Long, size: Int): String {
            val dz = File(base() + ".dict.dz")
            val bytes = if (dz.isFile) DictZip.read(dz, off, size) else RandomAccessFile(File(base() + ".dict"), "r").use { r ->
                r.seek(off); ByteArray(size).also { r.readFully(it) }
            }
            return render(bytes)
        }

        /** sametypesequence: m/l/t/y plain text, h/x/g markup. Multi-field entries are separated by NUL. */
        private fun render(b: ByteArray): String {
            val t = sameType
            if (t == null) {
                // Each field: type char + NUL-terminated data.
                val sb = StringBuilder(); var i = 0
                while (i < b.size) {
                    val type = b[i].toInt().toChar(); i++
                    var j = i; while (j < b.size && b[j] != 0.toByte()) j++
                    val s = String(b, i, j - i, Charsets.UTF_8)
                    sb.append(if (type == 'h' || type == 'x' || type == 'g') s else escape(s)).append("<br/>"); i = j + 1
                }
                return sb.toString()
            }
            val s = String(b, Charsets.UTF_8)
            return if (t.contains('h') || t.contains('x') || t.contains('g')) s else escape(s).replace("\n", "<br/>")
        }

        private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }

    @Volatile private var all: List<Dict>? = null

    fun list(ctx: Context, refresh: Boolean = false): List<Dict> {
        if (!refresh) all?.let { return it }
        if (!PocketAccess.hasAllFiles(ctx)) return emptyList()
        val out = ArrayList<Dict>()
        for (root in PocketAccess.roots()) for (dir in listOf("koreader/data/dict", "dict", "Dictionaries", "Pocket OS/Dictionaries")) {
            File(root, dir).walkTopDown().maxDepth(3).filter { it.isFile && it.name.endsWith(".ifo") }.forEach { ifo ->
                try {
                    val lines = ifo.readLines()
                    fun v(k: String) = lines.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')
                    val base = ifo.path.removeSuffix(".ifo")
                    val hasIdx = File("$base.idx").isFile || File("$base.idx.gz").isFile
                    val hasDict = File("$base.dict").isFile || File("$base.dict.dz").isFile
                    if (hasIdx && hasDict && out.none { it.ifo.canonicalPath == ifo.canonicalPath })
                        out += Dict(v("bookname") ?: ifo.nameWithoutExtension, ifo, v("wordcount")?.toIntOrNull() ?: 0, v("sametypesequence"))
                } catch (_: Throwable) {}
            }
        }
        return out.also { all = it }
    }

    fun enabled(ctx: Context, d: Dict) = !ctx.getSharedPreferences("pocket_dict", Context.MODE_PRIVATE).getBoolean("off_" + d.ifo.absolutePath, false)
    fun setEnabled(ctx: Context, d: Dict, on: Boolean) = ctx.getSharedPreferences("pocket_dict", Context.MODE_PRIVATE).edit().putBoolean("off_" + d.ifo.absolutePath, !on).apply()

    /** Exact word, then lower case, then simple English endings. Returns (dictionary, html) pairs. */
    fun lookup(ctx: Context, raw: String): List<Pair<String, String>> {
        val word = raw.trim().trim { !it.isLetterOrDigit() && it != '-' && it != '\'' }
        if (word.isEmpty()) return emptyList()
        val forms = LinkedHashSet<String>().apply {
            add(word); add(word.lowercase())
            val w = word.lowercase()
            if (w.endsWith("ies")) add(w.dropLast(3) + "y")
            if (w.endsWith("es")) add(w.dropLast(2))
            if (w.endsWith("s")) add(w.dropLast(1))
            if (w.endsWith("ed")) { add(w.dropLast(2)); add(w.dropLast(1)) }
            if (w.endsWith("ing")) { add(w.dropLast(3)); add(w.dropLast(3) + "e") }
            if (w.endsWith("ly")) add(w.dropLast(2))
        }
        val out = ArrayList<Pair<String, String>>()
        for (d in list(ctx).filter { enabled(ctx, it) }) {
            for (f in forms) {
                val defs = try { d.lookup(f) } catch (_: Throwable) { emptyList() }
                if (defs.isNotEmpty()) { out += d.name to "<b>${f}</b><br/>" + defs.joinToString("<hr/>"); break }
            }
        }
        return out
    }
}

/** Random access into dictzip (.dz) files: gzip with an "RA" extra field listing independently inflatable chunks. */
object DictZip {
    private class Header(val chunkLen: Int, val chunkSizes: IntArray, val dataStart: Long)
    private val headers = HashMap<String, Header>()

    private fun header(f: File): Header = synchronized(headers) {
        headers[f.path]?.let { return it }
        RandomAccessFile(f, "r").use { r ->
            val b = ByteArray(10); r.readFully(b)
            if (b[0] != 0x1f.toByte() || b[1] != 0x8b.toByte()) throw IllegalStateException("not gzip")
            val flg = b[3].toInt()
            var chunkLen = 0; var sizes = IntArray(0)
            if (flg and 4 != 0) {
                val xlen = r.read() or (r.read() shl 8)
                val extra = ByteArray(xlen); r.readFully(extra)
                var i = 0
                while (i + 4 <= xlen) {
                    val si1 = extra[i].toInt().toChar(); val si2 = extra[i + 1].toInt().toChar()
                    val len = (extra[i + 2].toInt() and 0xff) or ((extra[i + 3].toInt() and 0xff) shl 8)
                    if (si1 == 'R' && si2 == 'A') {
                        val d = i + 4
                        chunkLen = (extra[d + 2].toInt() and 0xff) or ((extra[d + 3].toInt() and 0xff) shl 8)
                        val cnt = (extra[d + 4].toInt() and 0xff) or ((extra[d + 5].toInt() and 0xff) shl 8)
                        sizes = IntArray(cnt) { k -> (extra[d + 6 + 2 * k].toInt() and 0xff) or ((extra[d + 7 + 2 * k].toInt() and 0xff) shl 8) }
                    }
                    i += 4 + len
                }
            }
            if (flg and 8 != 0) { while (r.read() > 0) {} }
            if (flg and 16 != 0) { while (r.read() > 0) {} }
            if (flg and 2 != 0) { r.read(); r.read() }
            if (chunkLen == 0) throw IllegalStateException("dictzip without RA field")
            return Header(chunkLen, sizes, r.filePointer).also { headers[f.path] = it }
        }
    }

    fun read(f: File, off: Long, size: Int): ByteArray {
        val h = header(f)
        val first = (off / h.chunkLen).toInt(); val last = ((off + size - 1) / h.chunkLen).toInt()
        val out = java.io.ByteArrayOutputStream()
        RandomAccessFile(f, "r").use { r ->
            var pos = h.dataStart
            for (k in 0 until first) pos += h.chunkSizes[k]
            for (k in first..last) {
                val comp = ByteArray(h.chunkSizes[k]); r.seek(pos); r.readFully(comp); pos += comp.size
                val inf = Inflater(true); inf.setInput(comp)
                val buf = ByteArray(h.chunkLen); val n = inf.inflate(buf); inf.end()
                out.write(buf, 0, n)
            }
        }
        val all = out.toByteArray()
        val start = (off - first.toLong() * h.chunkLen).toInt()
        return all.copyOfRange(start, minOf(all.size, start + size))
    }
}
