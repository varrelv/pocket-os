package com.github.gezimos.inkos.pocket.koreader

import com.github.gezimos.inkos.pocket.data.LuaTable
import com.github.gezimos.inkos.pocket.reader.DictZip
import com.github.gezimos.inkos.pocket.reader.EpubDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.Deflater

class KoreaderFormatsTest {

    /** A sidecar the way KOReader 2024+ writes it (dump with ordered keys), trimmed. */
    private val sidecar = """
        -- /mnt/us/books/Dune.epub
        return {
            ["annotations"] = {
                [1] = {
                    ["chapter"] = "Book One",
                    ["datetime"] = "2026-11-02 21:14:05",
                    ["drawer"] = "lighten",
                    ["page"] = "/body/DocFragment[5]/body/p[12]/text().4",
                    ["pageno"] = 41,
                    ["pos0"] = "/body/DocFragment[5]/body/p[12]/text().4",
                    ["pos1"] = "/body/DocFragment[5]/body/p[12]/text().57",
                    ["text"] = "A beginning is the time for taking the most delicate care",
                },
            },
            ["doc_props"] = {
                ["authors"] = "Frank Herbert",
                ["title"] = "Dune",
            },
            ["last_xpointer"] = "/body/DocFragment[7]/body/div/p[3]/text().120",
            ["partial_md5_checksum"] = "0b1a2c",
            ["percent_finished"] = 0.123456789012,
            ["stats"] = {
                ["highlights"] = 1,
                ["pages"] = 512,
            },
            ["summary"] = {
                ["modified"] = "2026-11-02",
                ["status"] = "reading",
            },
            ["note"] = "line one\
        line two \"quoted\" \\ backslash",
        }
    """.trimIndent()

    @Test fun luaRoundTripKeepsEveryKeyAndValue() {
        val parsed = KoLua.parseFile(sidecar)!!
        val text = KoLua.fileText("/mnt/us/books/Dune.sdr/metadata.epub.lua", parsed)
        assertTrue(text.startsWith("-- /mnt/us/books/Dune.sdr/metadata.epub.lua\nreturn {"))
        val again = KoLua.parseFile(text)!!
        assertEquals(parsed, again)
        assertEquals(0.123456789012, again["percent_finished"])
        assertEquals("line one\nline two \"quoted\" \\ backslash", again["note"])
        // Numbers before strings, strings in order — as KOReader's orderedPairs.
        assertTrue(text.indexOf("[\"annotations\"]") < text.indexOf("[\"doc_props\"]"))
    }

    @Test fun mergeOnlyTouchesOwnKeys() {
        val parsed = KoLua.parseFile(sidecar)!!
        parsed["last_xpointer"] = "/body/DocFragment[8]/body/p[1].0"
        parsed["percent_finished"] = 0.2
        val again = KoLua.parseFile(KoLua.fileText("x", parsed))!!
        assertEquals("Frank Herbert", (again["doc_props"] as Map<*, *>)["authors"])
        assertEquals(1, KoLua.list(again["annotations"] as Map<*, *>).size)
        assertEquals(512L, (again["stats"] as Map<*, *>)["pages"])
    }

    @Test fun luaStringEscapesAreReadable() {
        val s = "tab\there\u0001ctrl \"q\" \\ end\nnext"
        val text = KoLua.dump(linkedMapOf<Any, Any?>("s" to s))
        assertEquals(s, (LuaTable.parse("return $text") as Map<*, *>)["s"])
    }

    @Test fun numbersFormatLikeLuaJit() {
        assertEquals("{\n    [\"a\"] = 1,\n    [\"b\"] = 0.5,\n    [\"c\"] = 1e-05,\n}", KoLua.dump(linkedMapOf<Any, Any?>("a" to 1.0, "b" to 0.5, "c" to 0.00001)))
    }

    @Test fun historyShape() {
        val t = KoLua.fromList(listOf(linkedMapOf<Any, Any?>("file" to "/sdcard/Books/a.epub", "time" to 1700000000L)))
        val f = File.createTempFile("history", ".lua")
        f.writeText(KoLua.fileText(f.absolutePath, t))
        val items = KoHistory.read(f)
        assertEquals(1, items.size)
        assertEquals("/sdcard/Books/a.epub", items[0].file)
        assertEquals(1700000000L, items[0].time)
        f.delete()
    }

    @Test fun partialMd5MatchesKoreaderSampling() {
        val f = File.createTempFile("book", ".epub")
        val data = ByteArray(3_000_000) { (it * 31 + 7).toByte() }
        f.writeBytes(data)
        // Reference: offsets 0, then 1024 << 2i for i = 0..10 while inside the file.
        val md = MessageDigest.getInstance("MD5")
        for (i in -1..10) {
            val off = if (i < 0) 0 else 1024 shl (2 * i)
            if (off >= data.size) break
            md.update(data, off, minOf(1024, data.size - off))
        }
        val expect = md.digest().joinToString("") { "%02x".format(it) }
        assertEquals(expect, KoDigest.partialMd5(f))
        f.delete()
    }

    @Test fun sidecarLocations() {
        val dir = createTempDir()
        val book = File(dir, "My.Book.epub").apply { writeText("x") }
        val env = KoEnv(File(dir, "koreader"), null, null, null, File(dir, "koreader/docsettings"), File(dir, "koreader/hashdocsettings"),
            "doc", false, true, null, null, emptyList())
        assertEquals(File(dir, "My.Book.sdr/metadata.epub.lua"), KoSidecar.preferredFile(book, env))
        val dirEnv = env.copy(metadataFolder = "dir")
        assertEquals(File(dir, "koreader/docsettings" + dir.absolutePath + "/My.Book.sdr/metadata.epub.lua"), KoSidecar.preferredFile(book, dirEnv))
        // An existing sidecar is found and read.
        File(dir, "My.Book.sdr").mkdirs()
        File(dir, "My.Book.sdr/metadata.epub.lua").writeText(sidecar)
        val sc = KoSidecar.open(book, env)!!
        assertTrue(sc.existed)
        assertEquals("/body/DocFragment[7]/body/div/p[3]/text().120", sc.lastXPointer)
        assertTrue(sc.changedByKoreader) // KOReader wrote it, not Pocket
        assertEquals(1, sc.annotations().size)
        sc.setProgress("/body/DocFragment[8]/body/p.0", 0.3, "abc", 1_700_000_000)
        assertFalse(sc.changedByKoreader)
        dir.deleteRecursively()
    }

    @Test fun dictzipRandomAccess() {
        val text = (0 until 5000).joinToString("") { "word$it=definition $it;" }.toByteArray()
        val chunk = 4096
        val chunks = text.toList().chunked(chunk).map { it.toByteArray() }
        val comp = chunks.map { c ->
            val d = Deflater(9, true); d.setInput(c); d.finish()
            val buf = ByteArray(c.size + 512); val n = d.deflate(buf, 0, buf.size, Deflater.FULL_FLUSH); d.end(); buf.copyOf(n)
        }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1f, 0x8b.toByte(), 8, 4, 0, 0, 0, 0, 0, 3))
        val ra = ByteArrayOutputStream()
        fun le16(v: Int) { ra.write(v and 0xff); ra.write((v shr 8) and 0xff) }
        le16(1); le16(chunk); le16(comp.size); comp.forEach { le16(it.size) }
        val raBytes = ra.toByteArray()
        val xlen = 4 + raBytes.size
        out.write(xlen and 0xff); out.write(xlen shr 8)
        out.write('R'.code); out.write('A'.code); out.write(raBytes.size and 0xff); out.write(raBytes.size shr 8)
        out.write(raBytes)
        comp.forEach { out.write(it) }
        val f = File.createTempFile("dict", ".dict.dz"); f.writeBytes(out.toByteArray())
        val off = 4090L; val len = 300
        assertEquals(String(text, off.toInt(), len), String(DictZip.read(f, off, len)))
        f.delete()
    }

    @Test fun epubPathResolution() {
        assertEquals("OEBPS/Text/ch2.xhtml", EpubDoc.resolve("OEBPS/Text/", "ch2.xhtml#n1"))
        assertEquals("OEBPS/Images/c.jpg", EpubDoc.resolve("OEBPS/Text/", "../Images/c.jpg"))
        assertEquals("OEBPS/a b.xhtml", EpubDoc.resolve("OEBPS/", "a%20b.xhtml"))
        assertNotNull(EpubDoc.guessType("x.xhtml"))
    }
}
