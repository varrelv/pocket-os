package com.github.gezimos.inkos.pocket.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LuaTableTest {

    private val history = """
        -- we can read Lua syntax here!
        return {
            [1] = {
                ["file"] = "/storage/emulated/0/Books/Dune.epub",
                ["time"] = 1764950000,
            },
            [2] = {
                ["file"] = "/storage/emulated/0/Books/Sapiens \"Illustrated\".epub",
                ["time"] = 1764990000,
            },
            [3] = {
                file = '/storage/emulated/0/Books/Dune.epub',
                time = 1764000000,
            },
            [4] = { ["time"] = 1 },
        }
    """.trimIndent()

    @Test
    fun parsesHistoryNewestFirstAndDedupes() {
        val h = PocketStore.parseHistory(history)
        assertEquals(2, h.size)
        assertEquals("/storage/emulated/0/Books/Sapiens \"Illustrated\".epub", h[0].first)
        assertEquals(1764990000L, h[0].second)
        assertEquals("/storage/emulated/0/Books/Dune.epub", h[1].first)
    }

    @Test
    fun parsesScalarsAndNesting() {
        val t = LuaTable.parse("return { a = true, b = nil, c = 0x10, d = -1.5, e = [[long\nstring]], 'pos' }") as Map<*, *>
        assertEquals(true, t["a"])
        assertEquals(16L, (t["c"] as Number).toLong())
        assertEquals(-1.5, (t["d"] as Number).toDouble(), 0.0001)
        assertEquals("long\nstring", t["e"])
        assertEquals("pos", t[1L])
    }

    @Test
    fun rejectsGarbageWithoutExecuting() {
        val r = runCatching { LuaTable.parse("os.execute('rm -rf /')") }
        assertTrue(r.isFailure || r.getOrNull() !is Map<*, *>)
        assertTrue(PocketStore.parseHistory("not lua at all {{{").isEmpty())
    }
}
