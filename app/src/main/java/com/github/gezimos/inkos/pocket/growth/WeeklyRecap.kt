package com.github.gezimos.inkos.pocket.growth

import android.content.Context
import com.github.gezimos.inkos.pocket.db.FocusSessions
import com.github.gezimos.inkos.pocket.focus.FocusPhase
import com.github.gezimos.inkos.pocket.hub.HubLibrary
import com.github.gezimos.inkos.pocket.insights.InsightsState
import com.github.gezimos.inkos.pocket.insights.KoStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Monday–Sunday week arithmetic in the device's local time zone (pure, unit-tested). */
object RecapWeeks {
    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun weekEnd(start: LocalDate): LocalDate = start.plusDays(6)
    /** A week is complete once its Sunday has ended. */
    fun isComplete(start: LocalDate, today: LocalDate): Boolean = today.isAfter(weekEnd(start))
    fun lastComplete(today: LocalDate): LocalDate = weekStart(today).minusWeeks(1)

    /** Complete weeks from the week of [firstActivity] (at most [max] weeks back) up to last week, oldest first. */
    fun pending(firstActivity: LocalDate?, today: LocalDate, max: Int = 12): List<LocalDate> {
        if (firstActivity == null) return emptyList()
        val last = lastComplete(today)
        var w = maxOf(weekStart(firstActivity), last.minusWeeks((max - 1).toLong()))
        val out = ArrayList<LocalDate>()
        while (!w.isAfter(last)) { out += w; w = w.plusWeeks(1) }
        return out
    }

    /** Longest run of consecutive reading days inside the week. */
    fun bestRun(days: Set<LocalDate>): Int {
        var best = 0; var run = 0; var prev: LocalDate? = null
        for (d in days.sorted()) { run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1; best = maxOf(best, run); prev = d }
        return best
    }

    /** started = first ever KOReader record falls in this week; completed = KOReader status set to complete this week. */
    fun bookStatus(firstEver: LocalDate, completedOn: LocalDate?, start: LocalDate): String = when {
        completedOn != null && !completedOn.isBefore(start) && !completedOn.isAfter(weekEnd(start)) -> "completed"
        !firstEver.isBefore(start) -> "started"
        else -> "continued"
    }
}

/**
 * Weekly Growth Recaps: one persisted summary per completed Monday–Sunday week (filesDir/recaps/<monday>.json).
 * Each recap stores the verified reading numbers from KOReader, the books actually read that week, the growth
 * earned, and the world exactly as it stood at the end of that Sunday, so an old recap never shows today's world.
 * A week's file is written once; asking again returns the stored recap (no duplicates).
 */
object RecapStore {
    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev

    private fun dir(ctx: Context) = File(ctx.filesDir, "recaps").apply { mkdirs() }
    private fun file(ctx: Context, week: LocalDate) = File(dir(ctx), "$week.json")

    fun list(ctx: Context): List<JSONObject> = (dir(ctx).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .sortedByDescending { it.name }.mapNotNull { runCatching { JSONObject(it.readText()) }.getOrNull() }

    fun get(ctx: Context, week: LocalDate): JSONObject? = file(ctx, week).takeIf { it.isFile }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }

    /** Generates every missing recap for completed weeks. Call off the main thread. Returns how many were added. */
    @Synchronized
    fun ensure(ctx: Context, today: LocalDate = LocalDate.now()): Int {
        val inputs = Inputs.load(ctx)
        var added = 0
        for (w in RecapWeeks.pending(inputs.firstActivity, today)) {
            if (file(ctx, w).isFile) continue
            runCatching { write(ctx, w, build(ctx, w, inputs)) }.onSuccess { added++ }
        }
        if (added > 0) _rev.value = _rev.value + 1
        return added
    }

    /** The recap for one week: stored if it exists, generated (and stored) if the week is complete. */
    @Synchronized
    fun forWeek(ctx: Context, week: LocalDate, today: LocalDate = LocalDate.now()): JSONObject? {
        val w = RecapWeeks.weekStart(week)
        get(ctx, w)?.let { return it }
        if (!RecapWeeks.isComplete(w, today)) return null
        val r = build(ctx, w, Inputs.load(ctx))
        write(ctx, w, r); _rev.value = _rev.value + 1
        return r
    }

    private fun write(ctx: Context, w: LocalDate, o: JSONObject) {
        val f = file(ctx, w)
        if (f.isFile) return
        val tmp = File(f.path + ".tmp"); tmp.writeText(o.toString()); tmp.renameTo(f)
    }

    /** Engine inputs, read once per generation pass from the sources of truth (KOReader, Pocket OS database). */
    private class Inputs(val reading: Map<LocalDate, DayActivity>?, val focus: Map<LocalDate, DayActivity>, val readingWhy: String?) {
        val firstActivity: LocalDate? get() = listOfNotNull(reading?.keys?.minOrNull(), focus.keys.minOrNull()).minOrNull()
        companion object {
            fun load(ctx: Context): Inputs {
                val st = KoStats.load(ctx)
                return Inputs((st as? InsightsState.Ready)?.data?.let { GrowthData.reading(it) }, GrowthData.focus(ctx),
                    when (st) { is InsightsState.NoAccess -> st.why; is InsightsState.NotFound -> st.why; is InsightsState.Error -> st.why; else -> null })
            }
        }
        fun points(asOf: LocalDate): Int =
            (reading?.let { GrowthRules.compute(GrowthKind.READING, it, asOf).points } ?: 0) + GrowthRules.compute(GrowthKind.FOCUS, focus, asOf).points
    }

    private fun build(ctx: Context, w: LocalDate, inp: Inputs): JSONObject {
        val end = RecapWeeks.weekEnd(w)
        val zone = ZoneId.systemDefault()
        val theme = GrowthTheme.selected(ctx)
        val seed = WorldStore.seed(ctx)
        val pointsEnd = inp.points(end)
        val pointsStart = inp.points(w.minusDays(1))
        val world = GrowthWorld.build(theme, pointsEnd, seed, WorldStore.season(ctx, end))
        val events = GrowthWorld.events(theme, seed, pointsStart, pointsEnd)

        val o = JSONObject().put("week", w.toString()).put("weekEnd", end.toString()).put("generatedAt", System.currentTimeMillis())
            .put("timezone", zone.id).put("version", 1)

        // Reading (KOReader statistics only).
        val rs = KoStats.range(ctx, w, end)
        if (rs != null) {
            val lib = runCatching { HubLibrary.books(ctx) }.getOrDefault(emptyList()).associateBy { HubLibrary.norm(it.title) }
            val books = JSONArray()
            var completed = 0
            for (b in rs.books) {
                val hb = lib[HubLibrary.norm(b.title)]
                val doneOn = if (hb?.status == "finished") hb.statusDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } else null
                val status = RecapWeeks.bookStatus(b.firstEver, doneOn, w)
                if (status == "completed") completed++
                books.put(JSONObject().put("title", hb?.title ?: b.title).put("author", hb?.author ?: b.authors ?: JSONObject.NULL)
                    .put("bookId", hb?.id ?: JSONObject.NULL).put("seconds", b.seconds).put("pages", b.pages).put("status", status))
            }
            val readDays = rs.days.filterValues { it > 0 }.keys
            o.put("reading", JSONObject().put("seconds", rs.totalSeconds).put("pages", rs.pages).put("days", readDays.size)
                .put("booksRead", rs.books.size).put("booksCompleted", completed).put("bestRun", RecapWeeks.bestRun(readDays))
                .put("perDay", JSONArray().apply { for (i in 0..6) { val d = w.plusDays(i.toLong()); put(JSONObject().put("date", d.toString()).put("seconds", rs.days[d] ?: 0)) } }))
            o.put("books", books)
            // A partial week: KOReader's first record (or Pocket OS's first activity) falls after Monday.
            val first = listOfNotNull(rs.firstData, inp.firstActivity).minOrNull()
            if (first != null && first.isAfter(w)) o.put("partialFrom", first.toString())
        } else {
            o.put("reading", JSONObject.NULL).put("books", JSONArray())
            o.put("readingNote", inp.readingWhy ?: "KOReader reading statistics were not available when this recap was made.")
            inp.firstActivity?.takeIf { it.isAfter(w) }?.let { o.put("partialFrom", it.toString()) }
        }

        // Focus (Pocket OS database): completed sessions only.
        val fs = FocusSessions.all(ctx, FocusPhase.FOCUS.key).filter { it.completed }
            .filter { val d = Instant.ofEpochMilli(it.started).atZone(zone).toLocalDate(); !d.isBefore(w) && !d.isAfter(end) }
        o.put("focus", JSONObject().put("sessions", fs.size).put("minutes", fs.sumOf { it.actualS } / 60))

        o.put("growth", JSONObject().put("theme", theme.id).put("points", pointsEnd).put("weekPoints", (pointsEnd - pointsStart).coerceAtLeast(0))
            .put("stage", world.stage).put("stageName", world.stageName).put("events", WorldStore.eventsJson(events))
            .put("headline", if (events.isEmpty()) "A quiet week. Your world kept everything it has grown." else GrowthWorld.celebrate(theme)))
        o.put("world", WorldStore.worldJson(world))
        return o
    }
}
