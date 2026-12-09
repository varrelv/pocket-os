package com.github.gezimos.inkos.pocket.reader

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Pocket Reader's own local store (`pocket_reader.db`), separate from pocket.db so its migrations never touch notes,
 * tasks or focus data. Books are keyed by KOReader's partial MD5, the same identity KOReader's statistics and KOSync use.
 *
 * - progress: last known position per book and where it came from (pocket / koreader / kosync).
 * - page_stats: the statistics outbox. One row per page view, in KOReader's page_stat_data shape. `exported = 1` once
 *   the row is committed into KOReader's statistics.sqlite3; Reading Insights merges only rows with exported = 0, so a
 *   session is never counted twice.
 * - annotations: bookmarks and highlights in KOReader's annotation shape (JSON), merged with the book's sidecar.
 * - deleted_annotations: tombstones so a removed highlight is not merged back from an older sidecar.
 * - book_prefs: per-book typography (JSON). dict_history: lookups. kosync_queue: offline progress pushes.
 */
class ReaderDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, NAME, null, VERSION) {
    companion object {
        const val NAME = "pocket_reader.db"
        const val VERSION = 1
        @Volatile private var inst: ReaderDb? = null
        fun get(ctx: Context): ReaderDb = inst ?: synchronized(this) { inst ?: ReaderDb(ctx.applicationContext).also { inst = it } }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE progress (
            md5 TEXT PRIMARY KEY, path TEXT NOT NULL, title TEXT, xpointer TEXT, percent REAL NOT NULL DEFAULT 0,
            spine INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL, source TEXT NOT NULL,
            ko_written INTEGER NOT NULL DEFAULT 0, finished INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("CREATE INDEX progress_updated ON progress(updated)")
        db.execSQL("""CREATE TABLE page_stats (
            md5 TEXT NOT NULL, page INTEGER NOT NULL, start_time INTEGER NOT NULL, duration INTEGER NOT NULL,
            total_pages INTEGER NOT NULL, title TEXT, authors TEXT, exported INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (md5, page, start_time))""")
        db.execSQL("CREATE INDEX page_stats_exported ON page_stats(exported, start_time)")
        db.execSQL("""CREATE TABLE annotations (
            md5 TEXT NOT NULL, datetime TEXT NOT NULL, json TEXT NOT NULL, updated INTEGER NOT NULL,
            PRIMARY KEY (md5, datetime))""")
        db.execSQL("CREATE TABLE deleted_annotations (md5 TEXT NOT NULL, datetime TEXT NOT NULL, PRIMARY KEY (md5, datetime))")
        db.execSQL("CREATE TABLE book_prefs (md5 TEXT PRIMARY KEY, json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE dict_history (word TEXT NOT NULL, time INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE kosync_queue (md5 TEXT PRIMARY KEY, progress TEXT NOT NULL, percent REAL NOT NULL, queued INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 is the first schema. Future steps: if (oldVersion < 2) { ... }
    }

    // ---------- progress ----------
    data class Progress(val md5: String, val path: String, val title: String?, val xpointer: String?, val percent: Double,
                        val spine: Int, val updated: Long, val source: String, val koWritten: Boolean, val finished: Boolean)

    fun progress(md5: String): Progress? = readableDatabase.rawQuery(
        "SELECT md5,path,title,xpointer,percent,spine,updated,source,ko_written,finished FROM progress WHERE md5=?", arrayOf(md5)
    ).use { c -> if (c.moveToFirst()) rowProgress(c) else null }

    fun allProgress(): List<Progress> = readableDatabase.rawQuery(
        "SELECT md5,path,title,xpointer,percent,spine,updated,source,ko_written,finished FROM progress ORDER BY updated DESC", null
    ).use { c -> val l = ArrayList<Progress>(); while (c.moveToNext()) l += rowProgress(c); l }

    private fun rowProgress(c: android.database.Cursor) = Progress(c.getString(0), c.getString(1), c.getString(2), c.getString(3),
        c.getDouble(4), c.getInt(5), c.getLong(6), c.getString(7), c.getInt(8) == 1, c.getInt(9) == 1)

    fun saveProgress(p: Progress) {
        writableDatabase.insertWithOnConflict("progress", null, ContentValues().apply {
            put("md5", p.md5); put("path", p.path); put("title", p.title); put("xpointer", p.xpointer); put("percent", p.percent)
            put("spine", p.spine); put("updated", p.updated); put("source", p.source); put("ko_written", if (p.koWritten) 1 else 0)
            put("finished", if (p.finished) 1 else 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun markKoWritten(md5: String, updated: Long) {
        writableDatabase.execSQL("UPDATE progress SET ko_written=1 WHERE md5=? AND updated<=?", arrayOf<Any>(md5, updated))
    }

    fun pendingProgressWrites(): List<Progress> = allProgress().filter { !it.koWritten }

    // ---------- statistics outbox ----------
    data class PageStat(val md5: String, val page: Int, val start: Long, val duration: Long, val totalPages: Int, val title: String?, val authors: String?)

    fun addPageStat(s: PageStat) {
        writableDatabase.insertWithOnConflict("page_stats", null, ContentValues().apply {
            put("md5", s.md5); put("page", s.page); put("start_time", s.start); put("duration", s.duration)
            put("total_pages", s.totalPages); put("title", s.title); put("authors", s.authors); put("exported", 0)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun pendingStats(): List<PageStat> = readableDatabase.rawQuery(
        "SELECT md5,page,start_time,duration,total_pages,title,authors FROM page_stats WHERE exported=0 ORDER BY start_time", null
    ).use { c -> val l = ArrayList<PageStat>(); while (c.moveToNext()) l += PageStat(c.getString(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getString(5), c.getString(6)); l }

    fun markExported(rows: List<PageStat>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (r in rows) db.execSQL("UPDATE page_stats SET exported=1 WHERE md5=? AND page=? AND start_time=?", arrayOf<Any>(r.md5, r.page, r.start))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun pendingCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM page_stats WHERE exported=0", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Seconds read in Pocket Reader for a book (all rows, exported or not): for the book-details screen. */
    fun pocketSeconds(md5: String): Long = readableDatabase.rawQuery("SELECT COALESCE(SUM(duration),0) FROM page_stats WHERE md5=?", arrayOf(md5))
        .use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

    // ---------- annotations ----------
    fun annotations(md5: String): List<Pair<String, String>> = readableDatabase.rawQuery(
        "SELECT datetime,json FROM annotations WHERE md5=? ORDER BY datetime", arrayOf(md5)
    ).use { c -> val l = ArrayList<Pair<String, String>>(); while (c.moveToNext()) l += c.getString(0) to c.getString(1); l }

    fun putAnnotation(md5: String, datetime: String, json: String) {
        writableDatabase.insertWithOnConflict("annotations", null, ContentValues().apply {
            put("md5", md5); put("datetime", datetime); put("json", json); put("updated", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.delete("deleted_annotations", "md5=? AND datetime=?", arrayOf(md5, datetime))
    }

    fun deleteAnnotation(md5: String, datetime: String) {
        writableDatabase.delete("annotations", "md5=? AND datetime=?", arrayOf(md5, datetime))
        writableDatabase.insertWithOnConflict("deleted_annotations", null, ContentValues().apply { put("md5", md5); put("datetime", datetime) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun deletedAnnotations(md5: String): Set<String> = readableDatabase.rawQuery("SELECT datetime FROM deleted_annotations WHERE md5=?", arrayOf(md5))
        .use { c -> val s = HashSet<String>(); while (c.moveToNext()) s += c.getString(0); s }

    /** Every annotation of every book, newest first, for the clippings library. */
    fun allAnnotations(): List<Triple<String, String, String>> = readableDatabase.rawQuery(
        "SELECT md5,datetime,json FROM annotations ORDER BY datetime DESC", null
    ).use { c -> val l = ArrayList<Triple<String, String, String>>(); while (c.moveToNext()) l += Triple(c.getString(0), c.getString(1), c.getString(2)); l }

    // ---------- per-book prefs, dictionary history, kosync queue ----------
    fun bookPrefs(md5: String): String? = readableDatabase.rawQuery("SELECT json FROM book_prefs WHERE md5=?", arrayOf(md5)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    fun setBookPrefs(md5: String, json: String?) {
        if (json == null) writableDatabase.delete("book_prefs", "md5=?", arrayOf(md5))
        else writableDatabase.insertWithOnConflict("book_prefs", null, ContentValues().apply { put("md5", md5); put("json", json) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun addLookup(word: String) {
        writableDatabase.insert("dict_history", null, ContentValues().apply { put("word", word); put("time", System.currentTimeMillis()) })
        writableDatabase.execSQL("DELETE FROM dict_history WHERE rowid NOT IN (SELECT rowid FROM dict_history ORDER BY time DESC LIMIT 200)")
    }
    fun lookups(): List<String> = readableDatabase.rawQuery("SELECT word FROM dict_history ORDER BY time DESC LIMIT 200", null)
        .use { c -> val l = ArrayList<String>(); while (c.moveToNext()) l += c.getString(0); l.distinct() }

    fun queueKoSync(md5: String, progress: String, percent: Double) {
        writableDatabase.insertWithOnConflict("kosync_queue", null, ContentValues().apply {
            put("md5", md5); put("progress", progress); put("percent", percent); put("queued", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun koSyncQueue(): List<Triple<String, String, Double>> = readableDatabase.rawQuery("SELECT md5,progress,percent FROM kosync_queue", null)
        .use { c -> val l = ArrayList<Triple<String, String, Double>>(); while (c.moveToNext()) l += Triple(c.getString(0), c.getString(1), c.getDouble(2)); l }
    fun dequeueKoSync(md5: String) { writableDatabase.delete("kosync_queue", "md5=?", arrayOf(md5)) }
}
