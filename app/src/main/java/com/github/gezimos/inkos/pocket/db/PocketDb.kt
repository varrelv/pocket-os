package com.github.gezimos.inkos.pocket.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.JsonParser
import java.io.File

/**
 * Pocket OS local database (SQLite, on the S4 only; no account, no network).
 *
 * Holds productivity data: checklist lists + tasks, notes + folders, focus sessions.
 * Reading data is never copied here: KOReader stays the source of truth for reading.
 * Gamification is derived on demand from KOReader statistics and the focus_sessions table,
 * so there is no second activity record to drift out of sync.
 *
 * Migrations: bump [VERSION] and add a step to [onUpgrade]; never drop user tables.
 */
class PocketDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, NAME, null, VERSION) {

    companion object {
        const val NAME = "pocket.db"
        const val VERSION = 1

        @Volatile private var inst: PocketDb? = null

        fun get(ctx: Context): PocketDb = inst ?: synchronized(this) {
            inst ?: PocketDb(ctx.applicationContext).also { inst = it }
        }
    }

    private val context: Context = ctx.applicationContext

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE lists (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 name TEXT NOT NULL,
                 position INTEGER NOT NULL DEFAULT 0,
                 created INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE tasks (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 list_id INTEGER NOT NULL REFERENCES lists(id) ON DELETE CASCADE,
                 text TEXT NOT NULL,
                 done INTEGER NOT NULL DEFAULT 0,
                 position INTEGER NOT NULL DEFAULT 0,
                 created INTEGER NOT NULL,
                 done_at INTEGER)"""
        )
        db.execSQL("CREATE INDEX tasks_list ON tasks(list_id, position)")
        db.execSQL(
            """CREATE TABLE folders (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 name TEXT NOT NULL,
                 created INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE notes (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 title TEXT NOT NULL DEFAULT '',
                 body TEXT NOT NULL DEFAULT '',
                 folder_id INTEGER REFERENCES folders(id) ON DELETE SET NULL,
                 tags TEXT NOT NULL DEFAULT '',
                 pinned INTEGER NOT NULL DEFAULT 0,
                 quick INTEGER NOT NULL DEFAULT 0,
                 created INTEGER NOT NULL,
                 modified INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX notes_mod ON notes(pinned, modified)")
        db.execSQL(
            """CREATE TABLE focus_sessions (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 kind TEXT NOT NULL,
                 started INTEGER NOT NULL,
                 ended INTEGER NOT NULL,
                 planned_s INTEGER NOT NULL,
                 actual_s INTEGER NOT NULL,
                 completed INTEGER NOT NULL,
                 intention TEXT)"""
        )
        db.execSQL("CREATE INDEX focus_started ON focus_sessions(started)")
        seed(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 is the first schema. Future steps go here, e.g. if (oldVersion < 2) db.execSQL("ALTER TABLE ...").
    }

    /** First run: one default list, filled from the Build 9 To-Do file if it exists. */
    private fun seed(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val listId = db.insert("lists", null, ContentValues().apply {
            put("name", "To-Do"); put("position", 0); put("created", now)
        })
        try {
            val f = File(context.filesDir, "pocket_todo.json")
            if (!f.isFile) return
            val items = JsonParser.parseString(f.readText()).asJsonObject.getAsJsonArray("items") ?: return
            var pos = 0
            for (e in items) {
                val o = e.asJsonObject
                val text = o.get("text")?.asString?.trim().orEmpty()
                if (text.isEmpty()) continue
                val done = o.get("done")?.asBoolean == true
                db.insert("tasks", null, ContentValues().apply {
                    put("list_id", listId); put("text", text); put("done", if (done) 1 else 0)
                    put("position", pos++); put("created", now); if (done) put("done_at", now)
                })
            }
            // Keep the old file as a backup, renamed so it is not imported twice.
            f.renameTo(File(context.filesDir, "pocket_todo.migrated.json"))
        } catch (_: Exception) {
        }
    }
}
