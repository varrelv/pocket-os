package com.github.gezimos.inkos.pocket.koreader

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseLockedException
import com.github.gezimos.inkos.pocket.reader.ReaderDb
import java.io.File

/**
 * Writes Pocket Reader page views into KOReader's statistics.sqlite3, using KOReader's own schema and rules
 * (plugins/statistics.koplugin, DB schema 20221111):
 *
 * - book row: matched by partial MD5 (title+authors+md5 is KOReader's unique key; md5 alone finds the row KOReader
 *   made for this file). A book KOReader never opened gets a new row with the same columns KOReader fills.
 * - page_stat_data: `INSERT OR IGNORE (id_book, page, start_time, duration, total_pages)`. The UNIQUE(id_book, page,
 *   start_time) key makes a retried write a no-op, so a crash between commit and our bookkeeping never double counts.
 *   `total_pages` is Pocket Reader's page count for that layout; KOReader's page_stat view rescales it to its own.
 * - book totals (total_read_time, total_read_pages, last_open) are recomputed exactly as insertDB does.
 *
 * Safety: refuses unknown schema versions, takes a verified backup first, uses one immediate transaction with a busy
 * timeout, and on a lock leaves the rows queued for the next sync.
 */
object KoStatsWriter {
    const val KNOWN_SCHEMA = 20221111

    sealed class Result {
        data class Written(val rows: Int, val books: Int) : Result()
        data class Queued(val why: String) : Result()
        data class Refused(val why: String) : Result()
    }

    fun schemaProblem(db: SQLiteDatabase): String? {
        val v = db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        if (v != KNOWN_SCHEMA) return "statistics schema $v is not the known $KNOWN_SCHEMA"
        fun cols(t: String) = db.rawQuery("PRAGMA table_info($t)", null).use { c -> val s = HashSet<String>(); while (c.moveToNext()) s += c.getString(1); s }
        val book = cols("book"); val psd = cols("page_stat_data")
        val needBook = setOf("id", "title", "authors", "notes", "last_open", "highlights", "pages", "series", "language", "md5", "total_read_time", "total_read_pages")
        val needPsd = setOf("id_book", "page", "start_time", "duration", "total_pages")
        if (!book.containsAll(needBook)) return "book table lacks ${needBook - book}"
        if (!psd.containsAll(needPsd)) return "page_stat_data table lacks ${needPsd - psd}"
        val view = db.rawQuery("SELECT name FROM sqlite_master WHERE type='view' AND name='page_stat'", null).use { it.count > 0 }
        if (!view) return "page_stat view missing"
        return null
    }

    fun write(env: KoEnv, rdb: ReaderDb, bookPages: Map<String, Int>, bookMeta: Map<String, Triple<String, String, String>>): Result {
        val pending = rdb.pendingStats()
        if (pending.isEmpty()) return Result.Written(0, 0)
        val dbFile = env.statsDb ?: return Result.Queued("KOReader statistics database not found (enable Reading statistics in KOReader)")
        if (!env.writable) return Result.Refused("KOReader folder is read-only")
        if (!KoBackup.ensure(listOf(dbFile))) return Result.Queued("could not back up statistics.sqlite3")
        val db = try {
            // Keep KOReader's journal mode (WAL on Android) and never add Android's android_metadata table.
            val walFlag = if (isWal(dbFile)) SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING else 0
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS or walFlag)
        } catch (t: Throwable) { return Result.Queued("cannot open statistics.sqlite3: ${t.message}") }
        return try {
            db.rawQuery("PRAGMA busy_timeout = 4000", null).use { it.moveToFirst() }
            schemaProblem(db)?.let { return Result.Refused(it) }
            val byBook = pending.groupBy { it.md5 }
            db.beginTransaction()
            try {
                for ((md5, rows) in byBook) {
                    val meta = bookMeta[md5]
                    val title = meta?.first ?: rows.first().title ?: "Untitled"
                    val authors = meta?.second ?: rows.first().authors ?: "N/A"
                    val language = meta?.third ?: "N/A"
                    val id = resolveBook(db, md5, title, authors, language, bookPages[md5] ?: rows.last().totalPages)
                    val st = db.compileStatement("INSERT OR IGNORE INTO page_stat_data (id_book, page, start_time, duration, total_pages) VALUES (?,?,?,?,?)")
                    for (r in rows) {
                        st.clearBindings()
                        st.bindLong(1, id); st.bindLong(2, r.page.toLong()); st.bindLong(3, r.start)
                        st.bindLong(4, r.duration); st.bindLong(5, r.totalPages.toLong())
                        st.executeInsert()
                    }
                    st.close()
                    // Same totals insertDB keeps in the book table (plain, uncapped).
                    val (pages, secs) = db.rawQuery("SELECT count(DISTINCT page), sum(duration) FROM page_stat WHERE id_book = ?", arrayOf(id.toString()))
                        .use { c -> if (c.moveToFirst()) c.getLong(0) to c.getLong(1) else 0L to 0L }
                    val lastOpen = rows.maxOf { it.start + it.duration }
                    db.execSQL("UPDATE book SET last_open = MAX(COALESCE(last_open,0), ?), total_read_time = ?, total_read_pages = ? WHERE id = ?",
                        arrayOf<Any>(lastOpen, secs, pages, id))
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            rdb.markExported(pending)
            KoLog.i("Statistics: wrote ${pending.size} page view(s) for ${byBook.size} book(s) into ${dbFile.name}")
            Result.Written(pending.size, byBook.size)
        } catch (t: SQLiteDatabaseLockedException) {
            KoLog.i("Statistics: database busy (KOReader writing?); ${pending.size} row(s) stay queued")
            Result.Queued("database busy")
        } catch (t: Throwable) {
            KoLog.i("Statistics: write failed ${t.javaClass.simpleName}: ${t.message}; rows stay queued")
            Result.Queued(t.message ?: t.javaClass.simpleName)
        } finally {
            try { db.close() } catch (_: Throwable) {}
        }
    }

    /** SQLite header bytes 18/19 are 2 when the database is in WAL mode. */
    fun isWal(f: File): Boolean = try {
        java.io.RandomAccessFile(f, "r").use { r -> r.seek(18); r.read() == 2 && r.read() == 2 }
    } catch (_: Throwable) { false }

    /** id of KOReader's row for this file, creating it like getIdBookDB does when KOReader never opened the book. */
    private fun resolveBook(db: SQLiteDatabase, md5: String, title: String, authors: String, language: String, pages: Int): Long {
        db.rawQuery("SELECT id, title FROM book WHERE md5 = ? ORDER BY (title = ?) DESC, last_open DESC", arrayOf(md5, title)).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        val st = db.compileStatement("INSERT INTO book (title, authors, notes, last_open, highlights, pages, series, language, md5, total_read_time, total_read_pages) VALUES (?,?,?,?,?,?,?,?,?,?,?)")
        st.bindString(1, title); st.bindString(2, authors); st.bindLong(3, 0); st.bindLong(4, System.currentTimeMillis() / 1000)
        st.bindLong(5, 0); st.bindLong(6, pages.toLong()); st.bindString(7, "N/A"); st.bindString(8, language); st.bindString(9, md5)
        st.bindLong(10, 0); st.bindLong(11, 0)
        val id = st.executeInsert(); st.close()
        KoLog.i("Statistics: new KOReader book row $id for \"$title\"")
        return id
    }

    /** Ids of KOReader book rows by partial MD5, read from a snapshot copy (for Insights merging). */
    fun idsByMd5(snapshot: File): Map<String, Long> = try {
        SQLiteDatabase.openDatabase(snapshot.absolutePath, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
            db.rawQuery("SELECT md5, id FROM book WHERE md5 IS NOT NULL", null).use { c ->
                val m = HashMap<String, Long>(); while (c.moveToNext()) m.putIfAbsent(c.getString(0), c.getLong(1)); m
            }
        }
    } catch (_: Throwable) { emptyMap() }
}
