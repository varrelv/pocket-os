package com.github.gezimos.inkos.pocket.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class HubSecurityTest {
    private val root: File = Files.createTempDirectory("hubroot").toFile().also { File(it, "sub").mkdirs() }

    @Test fun resolveStaysInsideRoot() {
        assertEquals(root.canonicalFile, HubFiles.resolve(root, ""))
        assertEquals(File(root, "sub").canonicalFile, HubFiles.resolve(root, "sub"))
        assertNull(HubFiles.resolve(root, "../etc"))
        assertNull(HubFiles.resolve(root, "sub/../../x"))
        assertNull(HubFiles.resolve(root, "a\\b"))
        assertNull(HubFiles.resolve(root, "a\u0000b"))
        // An absolute-looking path is still resolved under the root.
        assertTrue(HubFiles.resolve(root, "/sub")!!.path.startsWith(root.canonicalPath))
    }

    @Test fun symlinkCannotEscape() {
        val outside = Files.createTempDirectory("outside").toFile()
        try {
            Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
            assertNull(HubFiles.resolve(root, "link"))
        } catch (_: UnsupportedOperationException) {
        }
    }

    @Test fun safeNames() {
        assertEquals("Book.epub", HubFiles.safeName(" Book.epub "))
        assertNull(HubFiles.safeName("../x.epub"))
        assertNull(HubFiles.safeName("a/b.epub"))
        assertNull(HubFiles.safeName(".hidden"))
        assertNull(HubFiles.safeName("x:y.epub"))
        assertNull(HubFiles.safeName(""))
        assertTrue(HubFiles.allowedUpload("A.EPUB"))
        assertTrue(!HubFiles.allowedUpload("evil.apk"))
    }

    @Test fun uniqueTargetNumbers() {
        File(root, "b.epub").writeText("x")
        File(root, "b (1).epub").writeText("x")
        assertEquals("b (2).epub", HubFiles.uniqueTarget(root, "b.epub").name)
        assertEquals("new.epub", HubFiles.uniqueTarget(root, "new.epub").name)
    }

    @Test fun parsesRequestHead() {
        val raw = "GET /api/v1/files?dir=Books&path=a%20b HTTP/1.1\r\nHost: 192.168.1.5:8765\r\nX-Pocket-Hub: 1\r\n\r\nBODY"
        val ins = ByteArrayInputStream(raw.toByteArray())
        val text = HubHttp.readHead(ins)!!
        val h = HubHttp.parseHead(text)
        assertEquals("GET", h.method)
        assertEquals("/api/v1/files", h.path)
        assertEquals("a b", h.query["path"])
        assertEquals("192.168.1.5:8765", h.headers["host"])
        assertEquals('B'.code, ins.read()) // body untouched
    }

    @Test fun rejectsBadRequests() {
        for (raw in listOf(
            "GET /../x HTTP/1.1\r\n\r\n",
            "GET /a%2e%2e HTTP/1.1\r\n\r\n",
            "TRACE / HTTP/1.1\r\n\r\n",
            "POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n",
            "GET / HTTP/1.1\r\nHost: a\r\nHost: b\r\n\r\n",
            "GET http://evil/ HTTP/1.1\r\n\r\n"
        )) {
            try { HubHttp.parseHead(raw); fail("accepted: $raw") } catch (_: HubBadRequest) {}
        }
    }

    @Test fun headerSizeLimit() {
        val raw = "GET / HTTP/1.1\r\nX: " + "a".repeat(HubHttp.MAX_HEADER) + "\r\n\r\n"
        try { HubHttp.readHead(ByteArrayInputStream(raw.toByteArray())); fail() } catch (e: HubBadRequest) { assertEquals(431, e.status) }
    }

    @Test fun attachmentHeaderIsSafe() {
        val h = HubHttp.attachment("Bük \"x\".epub")
        assertNotNull(h)
        assertTrue(!h.contains("\r") && !h.contains("\n"))
        assertTrue(h.contains("filename*=UTF-8''B%C3%BCk%20%22x%22.epub"))
    }
}
