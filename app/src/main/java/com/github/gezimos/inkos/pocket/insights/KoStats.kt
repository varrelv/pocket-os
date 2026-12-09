package com.github.gezimos.inkos.pocket.insights

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.github.gezimos.inkos.pocket.data.PocketAccess
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Reading on one calendar day, straight from KOReader's page records. */
data class DayStat(val date: LocalDate, val seconds: Long, val pages: Int, val sessions: Int)

data class BookStat(
    val id: Long,
    val title: String,
    val authors: String?,
    val seconds: Long,
    val pagesRead: Int,
    val totalPages: Int?,
    val lastActivity: Long // unix seconds
)

data class InsightsData(
    val source: String,
    val days: Map<LocalDate, DayStat>,
    val totalSeconds: Long,
    val uniquePages: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val books: List<BookStat>,
    val booksByDay: Map<LocalDate, List<Long>>,
    val loadedAt: Long
)

sealed class InsightsState {
    object Loading : InsightsState()
    data class NoAccess(val why: String) : InsightsState()
    data class NotFound(val why: String) : InsightsState()
    data class Error(val why: String) : InsightsState()
    data class Ready(val data: InsightsData) : InsightsState()
}

/**
 * Reads KOReader's Reading statistics database (statistics.sqlite3) READ-ONLY.
 * It copies the database (and its WAL) to app cache first, so KOReader's live file is never locked or changed.
 * Every number comes from KOReader's own page records; nothing is estimated.
 * Sessions are derived: page records less than [SESSION_GAP_S] apart form one session (rule shown in the UI).
 */
object KoStats {
    const val SESSION_GAP_S = 10 * 60L

    fun findDatabase(): File? {
        val cands = ArrayList<File>()
        for (root in PocketAccess.roots()) {
            cands += File(root, "koreader/settings/statistics.sqlite3")
            cands += File(root, "koreader/statistics.sqlite3")
        }
        return cands.firstOrNull { runCatching { it.isFile && it.canRead() }.getOrDefault(false) }
    }

    @Synchronized
    fun load(ctx: Context): InsightsState {
        if (!PocketAccess.hasAllFiles(ctx)) return InsightsState.NoAccess("Allow file access so Pocket OS can read KOReader's reading statistics.")
        val src = findDatabase()
        if (src == null) {
            // Pocket Reader sessions that could not be written yet still count (KOReader statistics not created yet).
            val pocket = pendingRows(ctx, emptyMap())
            if (pocket.rows.isNotEmpty()) return InsightsState.Ready(build(emptyList(), pocket, emptyList(), "Pocket Reader (KOReader statistics not found)"))
            return InsightsState.NotFound("KOReader's reading statistics were not found. In KOReader, open Tools › Reading statistics and make sure it is enabled, then read for a while.")
        }
        return try {
            val copy = snapshot(ctx, src)
            SQLiteDatabase.openDatabase(copy.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                // Snapshot first, then the outbox: a row written in between is missed once, never counted twice.
                val ids = db.rawQuery("SELECT md5, id FROM book WHERE md5 IS NOT NULL", null).use { c ->
                    val m = HashMap<String, Long>(); while (c.moveToNext()) m.putIfAbsent(c.getString(0), c.getLong(1)); m }
                InsightsState.Ready(read(db, src.absolutePath, pendingRows(ctx, ids)))
            }
        } catch (t: Throwable) {
            InsightsState.Error("Could not read KOReader statistics (${t.javaClass.simpleName}).")
        }
    }

    /** One page view, from KOReader's page_stat_data or from Pocket Reader's not-yet-written outbox. */
    private data class Row(val book: Long, val page: Long, val start: Long, val duration: Long)
    private class Pending(val rows: List<Row>, val books: Map<Long, Pair<String, String?>>)

    /**
     * Pocket Reader page views not yet in KOReader's database (exported = 0). Books KOReader knows keep their KOReader id,
     * others get a stable negative id so they never collide with KOReader rows.
     */
    private fun pendingRows(ctx: Context, ids: Map<String, Long>): Pending = try {
        val rows = ArrayList<Row>(); val books = HashMap<Long, Pair<String, String?>>()
        com.github.gezimos.inkos.pocket.reader.ReaderDb.get(ctx).pendingStats().forEach { r ->
            val id = ids[r.md5] ?: -(r.md5.hashCode().toLong() and 0x7fffffffL) - 1
            if (id < 0) books[id] = (r.title ?: "Untitled") to r.authors?.takeIf { it != "N/A" }?.replace('\n', ',')
            rows += Row(id, r.page.toLong(), r.start, r.duration)
        }
        Pending(rows, books)
    } catch (_: Throwable) { Pending(emptyList(), emptyMap()) }

    private fun snapshot(ctx: Context, src: File): File {
        val dir = File(ctx.cacheDir, "kostats").apply { mkdirs() }
        val dst = File(dir, "statistics.sqlite3")
        src.copyTo(dst, overwrite = true)
        for (suffix in listOf("-wal", "-shm")) {
            val s = File(src.path + suffix)
            val d = File(dst.path + suffix)
            if (s.isFile) s.copyTo(d, overwrite = true) else d.delete()
        }
        return dst
    }

    private fun read(db: SQLiteDatabase, source: String, pending: Pending): InsightsData {
        val rows = ArrayList<Row>()
        db.rawQuery("SELECT id_book, page, start_time, duration FROM page_stat_data ORDER BY start_time", null).use { c ->
            while (c.moveToNext()) rows += Row(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3))
        }
        val bookRows = ArrayList<BookStat>()
        db.rawQuery(
            """SELECT b.id, b.title, b.authors, b.pages, SUM(p.duration), COUNT(DISTINCT p.page), MAX(p.start_time + p.duration)
               FROM book b JOIN page_stat_data p ON p.id_book = b.id GROUP BY b.id""", null
        ).use { c ->
            while (c.moveToNext()) {
                bookRows += BookStat(
                    id = c.getLong(0),
                    title = c.getString(1)?.takeIf { it.isNotBlank() } ?: "Untitled",
                    authors = c.getString(2)?.takeIf { it.isNotBlank() && it != "N/A" },
                    totalPages = if (c.isNull(3)) null else c.getInt(3).takeIf { it > 0 },
                    seconds = c.getLong(4),
                    pagesRead = c.getInt(5),
                    lastActivity = c.getLong(6)
                )
            }
        }
        return build(rows, pending, bookRows, source)
    }

    private fun build(koRows: List<Row>, pending: Pending, koBooks: List<BookStat>, source: String): InsightsData {
        val zone = ZoneId.systemDefault()
        fun day(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone).toLocalDate()

        // Raw page records, oldest first: (book, page, start, duration)
        val secs = HashMap<LocalDate, Long>()
        val pages = HashMap<LocalDate, HashSet<Long>>()
        val sessions = HashMap<LocalDate, Int>()
        val booksByDay = HashMap<LocalDate, LinkedHashSet<Long>>()
        val unique = HashSet<Long>()
        var total = 0L
        var lastEnd = Long.MIN_VALUE
        val all = if (pending.rows.isEmpty()) koRows else (koRows + pending.rows).sortedBy { it.start }
        run {
            for (r in all) {
                val book = r.book; val page = r.page; val start = r.start; val dur = r.duration.coerceAtLeast(0)
                val d = day(start)
                secs[d] = (secs[d] ?: 0L) + dur
                total += dur
                val key = (book shl 32) xor page
                pages.getOrPut(d) { HashSet() }.add(key)
                unique.add(key)
                booksByDay.getOrPut(d) { LinkedHashSet() }.add(book)
                if (lastEnd == Long.MIN_VALUE || start - lastEnd > SESSION_GAP_S || day(lastEnd) != d) {
                    sessions[d] = (sessions[d] ?: 0) + 1
                }
                lastEnd = maxOf(lastEnd, start + dur)
            }
        }
        val days = secs.keys.associateWith { DayStat(it, secs[it] ?: 0, pages[it]?.size ?: 0, sessions[it] ?: 0) }

        // Streaks over days with any recorded reading.
        val active = days.filter { it.value.seconds > 0 }.keys.sorted()
        var longest = 0; var run = 0; var prev: LocalDate? = null
        for (d in active) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            longest = maxOf(longest, run); prev = d
        }
        val today = LocalDate.now(zone)
        var current = 0
        var cursor = if (today in days) today else today.minusDays(1)
        while (days[cursor]?.let { it.seconds > 0 } == true) { current++; cursor = cursor.minusDays(1) }

        // KOReader's per-book totals, plus Pocket Reader's pending page views.
        val books = LinkedHashMap<Long, BookStat>()
        koBooks.forEach { books[it.id] = it }
        pending.rows.groupBy { it.book }.forEach { (id, rs) ->
            val secs = rs.sumOf { it.duration.coerceAtLeast(0) }; val last = rs.maxOf { it.start + it.duration }
            val cur = books[id]
            books[id] = if (cur != null) cur.copy(seconds = cur.seconds + secs, lastActivity = maxOf(cur.lastActivity, last),
                pagesRead = cur.pagesRead + rs.map { it.page }.distinct().size)
            else BookStat(id, pending.books[id]?.first ?: "Untitled", pending.books[id]?.second, secs, rs.map { it.page }.distinct().size, null, last)
        }
        return InsightsData(source, days, total, unique.size, current, longest, books.values.toList(),
            booksByDay.mapValues { it.value.toList() }, System.currentTimeMillis())
    }

    data class WeekBook(val id: Long, val title: String, val authors: String?, val totalPages: Int?, val seconds: Long, val pages: Int, val firstEver: LocalDate)
    data class RangeStats(val days: Map<LocalDate, Long>, val totalSeconds: Long, val pages: Int, val books: List<WeekBook>, val firstData: LocalDate?)

    /**
     * Reading between two dates (inclusive, local time zone), straight from KOReader's page records.
     * Identical records are counted once; a record belongs to the day it started on.
     */
    @Synchronized
    fun range(ctx: Context, from: LocalDate, to: LocalDate): RangeStats? {
        if (!PocketAccess.hasAllFiles(ctx)) return null
        val src = findDatabase() ?: return null
        val zone = ZoneId.systemDefault()
        val start = from.atStartOfDay(zone).toEpochSecond()
        val end = to.plusDays(1).atStartOfDay(zone).toEpochSecond()
        return try {
            val copy = snapshot(ctx, src)
            SQLiteDatabase.openDatabase(copy.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val seen = HashSet<Triple<Long, Long, Long>>()
                val days = HashMap<LocalDate, Long>()
                val pages = HashSet<Long>()
                val perBook = HashMap<Long, Pair<Long, HashSet<Long>>>()
                var total = 0L
                db.rawQuery("SELECT id_book, page, start_time, duration FROM page_stat_data WHERE start_time >= ? AND start_time < ? ORDER BY start_time",
                    arrayOf(start.toString(), end.toString())).use { c ->
                    while (c.moveToNext()) {
                        val book = c.getLong(0); val page = c.getLong(1); val st = c.getLong(2); val dur = c.getLong(3).coerceAtLeast(0)
                        if (!seen.add(Triple(book, page, st))) continue
                        val d = Instant.ofEpochSecond(st).atZone(zone).toLocalDate()
                        days[d] = (days[d] ?: 0L) + dur
                        total += dur
                        pages.add((book shl 32) xor page)
                        val cur = perBook.getOrPut(book) { 0L to HashSet() }
                        cur.second.add(page)
                        perBook[book] = (cur.first + dur) to cur.second
                    }
                }
                val books = ArrayList<WeekBook>()
                for ((id, v) in perBook) {
                    db.rawQuery("SELECT b.title, b.authors, b.pages, (SELECT MIN(start_time) FROM page_stat_data WHERE id_book = b.id) FROM book b WHERE b.id = ?", arrayOf(id.toString())).use { c ->
                        if (c.moveToFirst()) books += WeekBook(id, c.getString(0)?.takeIf { it.isNotBlank() } ?: "Untitled",
                            c.getString(1)?.takeIf { it.isNotBlank() && it != "N/A" }, if (c.isNull(2)) null else c.getInt(2).takeIf { it > 0 },
                            v.first, v.second.size, Instant.ofEpochSecond(c.getLong(3)).atZone(zone).toLocalDate())
                    }
                }
                val first = db.rawQuery("SELECT MIN(start_time) FROM page_stat_data", null).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) Instant.ofEpochSecond(c.getLong(0)).atZone(zone).toLocalDate() else null }
                RangeStats(days, total, pages.size, books.sortedByDescending { it.seconds }, first)
            }
        } catch (_: Throwable) { null }
    }

    /** Sessions per day, for the "Today" view (derived, see [SESSION_GAP_S]). */
    fun formatDuration(seconds: Long): String {
        val m = seconds / 60
        return when {
            seconds <= 0 -> "0m"
            m < 1 -> "<1m"
            m < 60 -> "${m}m"
            else -> "${m / 60}h ${m % 60}m"
        }
    }
}
