package com.github.gezimos.inkos.pocket.koreader

import java.io.File

/**
 * KOReader's reading history (`<data>/history.lua`): an array of { file = "/abs/path", time = <unix s> }, newest first.
 * KOReader reloads it whenever its modification time is newer than its last read (ReadHistory:_read), so an entry
 * Pocket OS adds shows up in KOReader's History and "Open last document".
 */
object KoHistory {
    data class Item(val file: String, val time: Long)

    fun read(f: File?): List<Item> {
        if (f == null || !f.isFile) return emptyList()
        val t = try { KoLua.parseFile(f.readText()) } catch (_: Throwable) { null } ?: return emptyList()
        return KoLua.list(t).mapNotNull { v ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            val file = m["file"] as? String ?: return@mapNotNull null
            Item(file, (m["time"] as? Number)?.toLong() ?: 0L)
        }
    }

    /** Moves [book] to the top with [time] (ReadHistory:addItem semantics). Returns null on success, else the reason. */
    fun touch(env: KoEnv, book: File, time: Long): String? {
        val dir = env.dataDir ?: return "KOReader data folder not found"
        if (!env.writable) return "KOReader folder is read-only"
        val f = env.historyFile ?: File(dir, "history.lua")
        val before = if (f.isFile) f.readText() else null
        // Never replace a history file we cannot read: KOReader's own copy would be lost.
        if (before != null && before.isNotBlank() && (try { KoLua.parseFile(before) } catch (_: Throwable) { null }) == null) {
            return "history.lua could not be parsed; left unchanged"
        }
        val items = read(f).toMutableList()
        val path = book.absolutePath
        if (items.firstOrNull()?.file == path && items.first().time >= time) return null
        items.removeAll { it.file == path }
        items.add(0, Item(path, time))
        if (!KoBackup.ensure(listOf(f))) return "backup of history.lua failed"
        val table = KoLua.fromList(items.map { linkedMapOf<Any, Any?>("file" to it.file, "time" to it.time) })
        return try {
            if (before != null && f.isFile && f.readText() != before) return "history.lua changed during update; retry later"
            KoFiles.writeAtomic(f, KoLua.fileText(f.absolutePath, table))
            null
        } catch (t: Throwable) { "${t.javaClass.simpleName}: ${t.message}" }
    }
}
