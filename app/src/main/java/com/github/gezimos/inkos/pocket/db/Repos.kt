package com.github.gezimos.inkos.pocket.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ---------------------------------------------------------------- Checklist

data class TaskList(val id: Long, val name: String, val open: Int, val total: Int)
data class Task(val id: Long, val listId: Long, val text: String, val done: Boolean, val position: Int)

/**
 * Checklist data. Screens observe [rev] and re-query; every write bumps it, so the full Checklist app
 * and the swipe-down dashboard always show the same records.
 */
object ChecklistRepo {
    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev.asStateFlow()
    private fun bump() { _rev.value = _rev.value + 1 }
    private fun db(ctx: Context) = PocketDb.get(ctx).writableDatabase

    fun lists(ctx: Context): List<TaskList> = db(ctx).rawQuery(
        """SELECT l.id, l.name,
                  (SELECT COUNT(*) FROM tasks t WHERE t.list_id = l.id AND t.done = 0),
                  (SELECT COUNT(*) FROM tasks t WHERE t.list_id = l.id)
           FROM lists l ORDER BY l.position, l.id""", null
    ).use { c -> c.map { TaskList(it.getLong(0), it.getString(1), it.getInt(2), it.getInt(3)) } }

    fun list(ctx: Context, id: Long): TaskList? = lists(ctx).firstOrNull { it.id == id }

    fun tasks(ctx: Context, listId: Long): List<Task> = db(ctx).rawQuery(
        "SELECT id, list_id, text, done, position FROM tasks WHERE list_id = ? ORDER BY done, position, id",
        arrayOf(listId.toString())
    ).use { c -> c.map { Task(it.getLong(0), it.getLong(1), it.getString(2), it.getInt(3) == 1, it.getInt(4)) } }

    fun addList(ctx: Context, name: String): Long {
        val n = name.trim().ifEmpty { return -1 }
        val pos = db(ctx).rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM lists", null).use { it.moveToFirst(); it.getInt(0) }
        return db(ctx).insert("lists", null, ContentValues().apply {
            put("name", n); put("position", pos); put("created", System.currentTimeMillis())
        }).also { bump() }
    }

    fun renameList(ctx: Context, id: Long, name: String) {
        if (name.isBlank()) return
        db(ctx).update("lists", ContentValues().apply { put("name", name.trim()) }, "id = ?", arrayOf(id.toString())); bump()
    }

    /** Deletes a list and its tasks. The last remaining list cannot be deleted (the dashboard needs one). */
    fun deleteList(ctx: Context, id: Long): Boolean {
        if (lists(ctx).size <= 1) return false
        db(ctx).delete("lists", "id = ?", arrayOf(id.toString())); bump(); return true
    }

    fun addTask(ctx: Context, listId: Long, text: String) {
        val t = text.trim().ifEmpty { return }
        val pos = db(ctx).rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM tasks WHERE list_id = ?", arrayOf(listId.toString()))
            .use { it.moveToFirst(); it.getInt(0) }
        db(ctx).insert("tasks", null, ContentValues().apply {
            put("list_id", listId); put("text", t); put("done", 0); put("position", pos); put("created", System.currentTimeMillis())
        }); bump()
    }

    fun updateTask(ctx: Context, id: Long, text: String) {
        if (text.isBlank()) { deleteTask(ctx, id); return }
        db(ctx).update("tasks", ContentValues().apply { put("text", text.trim()) }, "id = ?", arrayOf(id.toString())); bump()
    }

    fun setDone(ctx: Context, id: Long, done: Boolean) {
        db(ctx).update("tasks", ContentValues().apply {
            put("done", if (done) 1 else 0); if (done) put("done_at", System.currentTimeMillis()) else putNull("done_at")
        }, "id = ?", arrayOf(id.toString())); bump()
    }

    fun deleteTask(ctx: Context, id: Long) { db(ctx).delete("tasks", "id = ?", arrayOf(id.toString())); bump() }

    fun clearDone(ctx: Context, listId: Long? = null) {
        if (listId == null) db(ctx).delete("tasks", "done = 1", null)
        else db(ctx).delete("tasks", "done = 1 AND list_id = ?", arrayOf(listId.toString()))
        bump()
    }

    fun moveTaskToList(ctx: Context, id: Long, listId: Long) {
        db(ctx).update("tasks", ContentValues().apply { put("list_id", listId); put("position", 1_000_000) }, "id = ?", arrayOf(id.toString())); bump()
    }

    /** Moves an open task up (-1) or down (+1) among the open tasks of its list. */
    fun moveTask(ctx: Context, id: Long, delta: Int) {
        val d = db(ctx)
        val listId = d.rawQuery("SELECT list_id FROM tasks WHERE id = ?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getLong(0) else return }
        val open = tasks(ctx, listId).filter { !it.done }.toMutableList()
        val i = open.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in open.indices) return
        open.add(j, open.removeAt(i))
        d.beginTransaction()
        try {
            open.forEachIndexed { p, t -> d.update("tasks", ContentValues().apply { put("position", p) }, "id = ?", arrayOf(t.id.toString())) }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        bump()
    }

    fun openCount(ctx: Context): Int = db(ctx).rawQuery("SELECT COUNT(*) FROM tasks WHERE done = 0", null).use { it.moveToFirst(); it.getInt(0) }
}

// ---------------------------------------------------------------- Notes

data class Folder(val id: Long, val name: String, val count: Int)
data class Note(
    val id: Long, val title: String, val body: String, val folderId: Long?, val tags: List<String>,
    val pinned: Boolean, val quick: Boolean, val created: Long, val modified: Long
) {
    /** Title for lists: the explicit title, else the first non-empty line of the body. */
    val displayTitle: String
        get() = title.ifBlank { body.lineSequence().map { it.trim().trimStart('#', '-', '*', ' ') }.firstOrNull { it.isNotBlank() } ?: "New note" }
    val preview: String
        get() = body.lineSequence().map { it.trim() }.filter { it.isNotBlank() }
            .let { if (title.isBlank()) it.drop(1) else it }.firstOrNull()?.replace("**", "")?.trimStart('#', '-', '*', ' ') ?: ""
}

/** Notes data: folders, #tags (parsed from the text, Apple Notes style), pin, search, autosave. */
object NotesRepo {
    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev.asStateFlow()
    private fun bump() { _rev.value = _rev.value + 1 }
    private fun db(ctx: Context) = PocketDb.get(ctx).writableDatabase

    private const val COLS = "id, title, body, folder_id, tags, pinned, quick, created, modified"
    private fun note(c: Cursor) = Note(
        c.getLong(0), c.getString(1), c.getString(2), if (c.isNull(3)) null else c.getLong(3),
        c.getString(4).split(',').filter { it.isNotBlank() }, c.getInt(5) == 1, c.getInt(6) == 1, c.getLong(7), c.getLong(8)
    )

    private val TAG = Regex("(?<![\\w#])#([\\p{L}\\p{N}_-]{1,32})")
    fun parseTags(text: String): List<String> = TAG.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()

    /** folderId: null = all notes; -1 = no folder. tag: filter by tag. query: title/body search. */
    fun notes(ctx: Context, folderId: Long? = null, tag: String? = null, query: String = ""): List<Note> {
        val where = ArrayList<String>(); val args = ArrayList<String>()
        when {
            folderId == -1L -> where += "folder_id IS NULL"
            folderId != null -> { where += "folder_id = ?"; args += folderId.toString() }
        }
        if (!tag.isNullOrBlank()) { where += "tags LIKE ?"; args += "%,$tag,%" }
        if (query.isNotBlank()) { where += "(title LIKE ? OR body LIKE ?)"; args += "%${query.trim()}%"; args += "%${query.trim()}%" }
        val sql = "SELECT $COLS FROM notes" + (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) +
            " ORDER BY pinned DESC, modified DESC"
        return db(ctx).rawQuery(sql, args.toTypedArray()).use { c -> c.map { note(it) } }
    }

    fun note(ctx: Context, id: Long): Note? =
        db(ctx).rawQuery("SELECT $COLS FROM notes WHERE id = ?", arrayOf(id.toString())).use { if (it.moveToFirst()) note(it) else null }

    fun create(ctx: Context, folderId: Long?, quick: Boolean, body: String = ""): Long {
        val now = System.currentTimeMillis()
        return db(ctx).insert("notes", null, ContentValues().apply {
            put("title", ""); put("body", body); if (folderId != null && folderId > 0) put("folder_id", folderId) else putNull("folder_id")
            put("tags", tagCol(body)); put("pinned", 0); put("quick", if (quick) 1 else 0); put("created", now); put("modified", now)
        }).also { bump() }
    }

    private fun tagCol(text: String) = parseTags(text).let { if (it.isEmpty()) "" else it.joinToString(",", ",", ",") }

    /** Autosave: only writes (and bumps modified) when the text actually changed. */
    fun save(ctx: Context, id: Long, title: String, body: String) {
        val cur = note(ctx, id) ?: return
        if (cur.title == title && cur.body == body) return
        db(ctx).update("notes", ContentValues().apply {
            put("title", title); put("body", body); put("tags", tagCol("$title\n$body")); put("modified", System.currentTimeMillis())
        }, "id = ?", arrayOf(id.toString())); bump()
    }

    fun setPinned(ctx: Context, id: Long, pinned: Boolean) {
        db(ctx).update("notes", ContentValues().apply { put("pinned", if (pinned) 1 else 0) }, "id = ?", arrayOf(id.toString())); bump()
    }

    fun moveToFolder(ctx: Context, id: Long, folderId: Long?) {
        db(ctx).update("notes", ContentValues().apply { if (folderId == null) putNull("folder_id") else put("folder_id", folderId) }, "id = ?", arrayOf(id.toString())); bump()
    }

    fun delete(ctx: Context, id: Long) { db(ctx).delete("notes", "id = ?", arrayOf(id.toString())); bump() }

    /** Empty notes (e.g. a Quick Note opened and left blank) are removed instead of cluttering the list. */
    fun deleteIfEmpty(ctx: Context, id: Long) {
        val n = note(ctx, id) ?: return
        if (n.title.isBlank() && n.body.isBlank()) delete(ctx, id)
    }

    fun folders(ctx: Context): List<Folder> = db(ctx).rawQuery(
        "SELECT f.id, f.name, (SELECT COUNT(*) FROM notes n WHERE n.folder_id = f.id) FROM folders f ORDER BY f.name COLLATE NOCASE", null
    ).use { c -> c.map { Folder(it.getLong(0), it.getString(1), it.getInt(2)) } }

    fun addFolder(ctx: Context, name: String): Long {
        val n = name.trim().ifEmpty { return -1 }
        return db(ctx).insert("folders", null, ContentValues().apply { put("name", n); put("created", System.currentTimeMillis()) }).also { bump() }
    }

    fun renameFolder(ctx: Context, id: Long, name: String) {
        if (name.isBlank()) return
        db(ctx).update("folders", ContentValues().apply { put("name", name.trim()) }, "id = ?", arrayOf(id.toString())); bump()
    }

    /** Deleting a folder keeps its notes (they move to "Notes", no folder). */
    fun deleteFolder(ctx: Context, id: Long) { db(ctx).delete("folders", "id = ?", arrayOf(id.toString())); bump() }

    fun allTags(ctx: Context): List<String> = db(ctx).rawQuery("SELECT tags FROM notes WHERE tags != ''", null)
        .use { c -> c.map { it.getString(0) } }.flatMap { it.split(',') }.filter { it.isNotBlank() }.distinct().sorted()

    fun count(ctx: Context): Int = db(ctx).rawQuery("SELECT COUNT(*) FROM notes", null).use { it.moveToFirst(); it.getInt(0) }
}

// ---------------------------------------------------------------- Focus sessions

data class FocusSession(
    val id: Long, val kind: String, val started: Long, val ended: Long,
    val plannedS: Int, val actualS: Int, val completed: Boolean, val intention: String?
)

object FocusSessions {
    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev.asStateFlow()
    private fun db(ctx: Context) = PocketDb.get(ctx).writableDatabase

    fun record(ctx: Context, kind: String, started: Long, ended: Long, plannedS: Int, actualS: Int, completed: Boolean, intention: String?) {
        db(ctx).insert("focus_sessions", null, ContentValues().apply {
            put("kind", kind); put("started", started); put("ended", ended); put("planned_s", plannedS)
            put("actual_s", actualS.coerceAtLeast(0)); put("completed", if (completed) 1 else 0)
            if (intention.isNullOrBlank()) putNull("intention") else put("intention", intention.trim())
        })
        _rev.value = _rev.value + 1
    }

    fun all(ctx: Context, kind: String? = null): List<FocusSession> = db(ctx).rawQuery(
        "SELECT id, kind, started, ended, planned_s, actual_s, completed, intention FROM focus_sessions" +
            (if (kind != null) " WHERE kind = ?" else "") + " ORDER BY started DESC",
        if (kind != null) arrayOf(kind) else null
    ).use { c -> c.map { FocusSession(it.getLong(0), it.getString(1), it.getLong(2), it.getLong(3), it.getInt(4), it.getInt(5), it.getInt(6) == 1, it.getString(7)) } }
}

internal inline fun <T> Cursor.map(f: (Cursor) -> T): List<T> {
    val out = ArrayList<T>(count.coerceAtLeast(0))
    while (moveToNext()) out += f(this)
    return out
}
