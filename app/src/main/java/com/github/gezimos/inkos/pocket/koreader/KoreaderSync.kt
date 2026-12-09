package com.github.gezimos.inkos.pocket.koreader

import android.content.Context
import com.github.gezimos.inkos.pocket.reader.ReaderDb
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The one entry point for all KOReader data access. Reader screens never touch KOReader files themselves.
 *
 *  Read:  sidecar position/percent/status/annotations, history.lua, statistics.sqlite3 (via Insights' KoStats).
 *  Write: sidecar position/percent/status/annotations, history.lua entry, statistics page views, KOSync progress.
 *
 * Every write is backed up first, atomic, and verified; on any doubt it stays queued in pocket_reader.db and is retried
 * on the next trigger (app start/resume, opening/closing a book, manual "Refresh KOReader data").
 */
object KoreaderSync {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "pocket-koreader-sync").apply { isDaemon = true } }
    private const val PREFS = "pocket_koreader_sync"

    data class Book(val file: File, val md5: String, val title: String, val authors: String, val language: String)

    data class Start(val xpointer: String?, val percent: Double, val source: String, val note: String?)

    data class Status(
        val env: KoEnv, val lastSync: Long, val lastWrite: Long, val lastImport: Long,
        val pendingStats: Int, val pendingProgress: Int, val pendingKoSync: Int, val lastError: String?
    )

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(ctx: Context, what: String) = prefs(ctx).getBoolean("sync_$what", true) // progress, stats, annotations, history
    fun setEnabled(ctx: Context, what: String, on: Boolean) = prefs(ctx).edit().putBoolean("sync_$what", on).apply()
    /** "newest" (default): newest change wins; "ask": keep both, ask when opening; "pocket"/"koreader": that side always wins. */
    fun conflictPolicy(ctx: Context) = prefs(ctx).getString("conflict", "newest")!!
    fun setConflictPolicy(ctx: Context, v: String) = prefs(ctx).edit().putString("conflict", v).apply()

    private fun stamp(ctx: Context, key: String) = prefs(ctx).edit().putLong(key, System.currentTimeMillis()).apply()
    private fun error(ctx: Context, msg: String?) { prefs(ctx).edit().putString("last_error", msg).apply(); if (msg != null) KoLog.i("ERROR $msg") }

    fun status(ctx: Context): Status {
        val p = prefs(ctx); val db = ReaderDb.get(ctx)
        return Status(KoDiscovery.env(ctx), p.getLong("last_sync", 0), p.getLong("last_write", 0), p.getLong("last_import", 0),
            db.pendingCount(), db.pendingProgressWrites().size, db.koSyncQueue().size, p.getString("last_error", null))
    }

    // ------------------------------------------------------------------ opening a book

    /**
     * Decides where a book opens. Candidates: Pocket's own last position, the KOReader sidecar, and KOSync (if set up).
     * Policy "newest": the sidecar wins when KOReader changed it after Pocket's last write; KOSync wins when its
     * timestamp is newer than both. Every decision is logged.
     */
    fun startPosition(ctx: Context, book: Book): Start {
        KoLog.init(ctx)
        val env = KoDiscovery.env(ctx)
        val db = ReaderDb.get(ctx)
        val local = db.progress(book.md5)
        val side = if (env.found && enabled(ctx, "progress")) KoSidecar.open(book.file, env) else null
        stamp(ctx, "last_import")
        val policy = conflictPolicy(ctx)
        var best = Start(local?.xpointer, local?.percent ?: 0.0, if (local != null) "Pocket OS" else "start", null)
        var bestTime = local?.updated ?: 0L
        if (side != null && side.existed && side.lastXPointer != null) {
            val sideTime = side.mtime
            val koMoved = side.changedByKoreader
            val takeSide = when (policy) {
                "pocket" -> local == null
                "koreader" -> true
                else -> local == null || (koMoved && sideTime > bestTime) || (koMoved && local.xpointer == null)
            }
            if (takeSide) {
                best = Start(side.lastXPointer, side.percentFinished ?: 0.0, "KOReader",
                    if (local != null && koMoved) "Continued from KOReader's newer position." else null)
                bestTime = sideTime
                KoLog.i("Open \"${book.title}\": using KOReader position ${side.lastXPointer} (${pct(side.percentFinished)})")
            } else if (koMoved) {
                KoLog.i("Open \"${book.title}\": KOReader position differs but Pocket's is newer (${pct(local?.percent)}); kept Pocket's")
            }
        }
        // KOSync: only when configured, set to automatic, and quick.
        val ks = KoSyncClient.settings(ctx)
        if (ks.configured && ks.auto) {
            val doc = KoSyncClient.documentId(ks, book.md5, book.file.name)
            if (doc != null) try {
                val r = KoSyncClient.pull(ks, doc)
                if (r?.progress != null && r.deviceId != ks.deviceId) {
                    val rt = (r.timestamp ?: 0L) * 1000
                    if ((rt > bestTime && rt > 0) || (r.timestamp == null && r.percentage > best.percent + 0.0001)) {
                        best = Start(r.progress, r.percentage, "KOSync (${r.device ?: "other device"})", "Synced from ${r.device ?: "another device"}.")
                        KoLog.i("Open \"${book.title}\": KOSync position ${r.progress} from ${r.device}")
                    }
                }
            } catch (t: Throwable) { KoLog.i("KOSync pull skipped: ${t.message}") }
        }
        return best
    }

    private fun pct(d: Double?) = if (d == null) "?" else "${Math.round(d * 1000) / 10.0}%"

    // ------------------------------------------------------------------ while reading

    fun saveLocal(ctx: Context, book: Book, xpointer: String?, percent: Double, spine: Int, finished: Boolean = false) {
        val db = ReaderDb.get(ctx)
        val prev = db.progress(book.md5)
        db.saveProgress(ReaderDb.Progress(book.md5, book.file.absolutePath, book.title, xpointer, percent, spine,
            System.currentTimeMillis(), "pocket", false, finished || prev?.finished == true))
    }

    /** One page view in KOReader's sense: page number in the current layout, start (unix s), seconds, page count. */
    fun recordPage(ctx: Context, book: Book, page: Int, start: Long, seconds: Long, totalPages: Int) {
        if (seconds <= 0 || totalPages <= 0) return
        ReaderDb.get(ctx).addPageStat(ReaderDb.PageStat(book.md5, page.coerceIn(1, totalPages), start, seconds, totalPages, book.title, book.authors))
    }

    // ------------------------------------------------------------------ writing back

    /** Closing a book / leaving the reader: write everything for this book now (background), then the rest of the queue. */
    fun flushBook(ctx: Context, book: Book, totalPages: Int, done: ((String) -> Unit)? = null) {
        val app = ctx.applicationContext
        io.execute {
            val msg = try { writeBook(app, book, totalPages) } catch (t: Throwable) { "Sync failed: ${t.message}" }
            try { syncPendingNow(app, mapOf(book.md5 to totalPages), mapOf(book.md5 to Triple(book.title, book.authors, book.language))) } catch (_: Throwable) {}
            done?.invoke(msg)
        }
    }

    private fun writeBook(ctx: Context, book: Book, totalPages: Int): String {
        KoLog.init(ctx)
        val env = KoDiscovery.env(ctx, force = true)
        val db = ReaderDb.get(ctx)
        val p = db.progress(book.md5) ?: return "Nothing to save."
        if (!env.found) { error(ctx, "KOReader data not found; progress kept in Pocket OS"); return "Saved in Pocket OS (KOReader data not found)." }
        val problems = ArrayList<String>()
        if (enabled(ctx, "progress") || enabled(ctx, "annotations")) {
            val side = KoSidecar.open(book.file, env)
            if (side == null) problems += "no sidecar location"
            else {
                if (enabled(ctx, "progress")) {
                    // Conflict guard: KOReader moved the position after we last read it and it is newer than ours.
                    if (side.changedByKoreader && side.mtime > p.updated && conflictPolicy(ctx) != "pocket") {
                        KoLog.i("Write \"${book.title}\": KOReader's position is newer (${side.lastXPointer}); not overwritten")
                        db.saveProgress(p.copy(xpointer = side.lastXPointer, percent = side.percentFinished ?: p.percent, source = "koreader", koWritten = true, updated = side.mtime))
                    } else {
                        side.setProgress(p.xpointer, p.percent, book.md5, p.updated / 1000)
                        if (p.finished) side.setStatus("complete")
                    }
                }
                if (enabled(ctx, "annotations")) mergeAnnotations(db, book, side)
                val err = side.save()
                if (err == null) { db.markKoWritten(book.md5, p.updated); stamp(ctx, "last_write"); KoLog.i("Write \"${book.title}\": ${side.file.absolutePath} at ${pct(p.percent)}") }
                else problems += "sidecar: $err"
            }
        }
        if (enabled(ctx, "history")) KoHistory.touch(env, book.file, p.updated / 1000)?.let { problems += "history: $it" }
        // KOSync push (queued offline).
        val ks = KoSyncClient.settings(ctx)
        if (ks.configured && ks.auto && p.xpointer != null) {
            KoSyncClient.documentId(ks, book.md5, book.file.name)?.let { doc -> db.queueKoSync(doc, p.xpointer, p.percent) }
        }
        stamp(ctx, "last_sync")
        return if (problems.isEmpty()) { error(ctx, null); "Saved to KOReader." } else { error(ctx, problems.joinToString("; ")); "Saved in Pocket OS. KOReader: ${problems.first()}" }
    }

    /** Statistics outbox, unwritten positions and the KOSync queue. Safe to call often; does nothing when idle. */
    fun syncPendingNow(ctx: Context, pages: Map<String, Int> = emptyMap(), meta: Map<String, Triple<String, String, String>> = emptyMap()): String {
        KoLog.init(ctx)
        val env = KoDiscovery.env(ctx)
        val db = ReaderDb.get(ctx)
        KoFiles.cleanupTemp(env.dataDir); KoFiles.cleanupTemp(env.statsDb?.parentFile)
        val out = ArrayList<String>()
        if (enabled(ctx, "stats") && db.pendingCount() > 0) {
            when (val r = KoStatsWriter.write(env, db, pages, meta)) {
                is KoStatsWriter.Result.Written -> { if (r.rows > 0) { out += "${r.rows} page views written"; stamp(ctx, "last_write") } }
                is KoStatsWriter.Result.Queued -> out += "statistics queued: ${r.why}"
                is KoStatsWriter.Result.Refused -> { out += "statistics not written: ${r.why}"; error(ctx, r.why) }
            }
        }
        // Positions saved while KOReader data was unreachable.
        if (env.found) for (p in db.pendingProgressWrites()) {
            val f = File(p.path)
            if (!f.isFile) continue
            try { writeBook(ctx, Book(f, p.md5, p.title ?: f.nameWithoutExtension, "N/A", "N/A"), 0) } catch (_: Throwable) {}
        }
        // KOSync queue.
        val ks = KoSyncClient.settings(ctx)
        if (ks.configured) for ((doc, prog, pctv) in db.koSyncQueue()) {
            try { KoSyncClient.push(ks, doc, prog, pctv); db.dequeueKoSync(doc); KoLog.i("KOSync: pushed $doc at ${pct(pctv)}") }
            catch (t: Throwable) { KoLog.i("KOSync: push queued (${t.message})"); break }
        }
        stamp(ctx, "last_sync")
        return if (out.isEmpty()) "Up to date." else out.joinToString("; ")
    }

    @Volatile private var lastAuto = 0L

    /** App start / return to Pocket OS (e.g. back from KOReader): at most once a minute, only when work is queued. */
    fun syncIfDue(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastAuto < 60_000) return
        lastAuto = now
        val app = ctx.applicationContext
        io.execute {
            try {
                val db = ReaderDb.get(app)
                if (db.pendingCount() > 0 || db.pendingProgressWrites().isNotEmpty() || db.koSyncQueue().isNotEmpty()) syncPendingNow(app)
            } catch (t: Throwable) { KoLog.i("Auto sync failed: ${t.message}") }
        }
    }

    /** App start, return to Pocket OS, manual refresh: background, never blocks the UI. */
    fun syncInBackground(ctx: Context, done: ((String) -> Unit)? = null) {
        val app = ctx.applicationContext
        io.execute {
            val m = try { KoDiscovery.env(app, force = true); syncPendingNow(app) } catch (t: Throwable) { "Sync failed: ${t.message}" }
            done?.invoke(m)
        }
    }

    // ------------------------------------------------------------------ annotations

    /**
     * Union of Pocket's and KOReader's annotations, keyed by creation `datetime` (KOReader's identity for an item).
     * KOReader's items keep every field they have; an item deleted in Pocket (tombstone) is removed from both; when both
     * sides edited one item the later `datetime_updated` wins. Result goes to the sidecar and back into Pocket's table.
     */
    fun mergeAnnotations(db: ReaderDb, book: Book, side: KoSidecar) {
        val local = db.annotations(book.md5).associate { (k, j) -> k to jsonToMap(JSONObject(j)) }
        val dead = db.deletedAnnotations(book.md5)
        val merged = LinkedHashMap<String, MutableMap<Any, Any?>>()
        for (a in side.annotations()) {
            val k = a["datetime"] as? String ?: continue
            if (k in dead) continue
            merged[k] = a
        }
        for ((k, a) in local) {
            val cur = merged[k]
            if (cur == null) merged[k] = a
            else {
                val lu = a["datetime_updated"] as? String ?: ""; val ku = cur["datetime_updated"] as? String ?: ""
                if (lu > ku) { cur.putAll(a) }
            }
        }
        val list = merged.values.toList()
        val before = side.annotations().map { it["datetime"] }.toSet()
        if (list.map { it["datetime"] }.toSet() != before || local.isNotEmpty()) side.setAnnotations(list)
        for ((k, a) in merged) db.putAnnotation(book.md5, k, mapToJson(a).toString())
    }

    /** Annotations for the reader, merged with the sidecar's (read-only here; written on close). */
    fun annotationsFor(ctx: Context, book: Book): List<Map<Any, Any?>> {
        val db = ReaderDb.get(ctx)
        val env = KoDiscovery.env(ctx)
        val dead = db.deletedAnnotations(book.md5)
        val out = LinkedHashMap<String, Map<Any, Any?>>()
        if (env.found && enabled(ctx, "annotations")) KoSidecar.open(book.file, env)?.annotations()?.forEach { a ->
            val k = a["datetime"] as? String ?: return@forEach
            if (k !in dead) out[k] = a
        }
        for ((k, j) in db.annotations(book.md5)) out[k] = jsonToMap(JSONObject(j))
        return out.values.toList()
    }

    fun jsonToMap(o: JSONObject): MutableMap<Any, Any?> {
        val m = LinkedHashMap<Any, Any?>()
        for (k in o.keys()) {
            val v = o.get(k)
            m[k] = when (v) {
                is JSONObject -> jsonToMap(v)
                is JSONArray -> KoLua.fromList((0 until v.length()).map { v.get(it) })
                JSONObject.NULL -> null
                else -> v
            }
        }
        return m
    }

    fun mapToJson(m: Map<*, *>): JSONObject {
        val o = JSONObject()
        for ((k, v) in m) o.put(k.toString(), if (v is Map<*, *>) mapToJson(v) else v)
        return o
    }
}
