package com.github.gezimos.inkos.pocket.growth

import android.content.Context
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.db.FocusSessions
import com.github.gezimos.inkos.pocket.focus.FocusPhase
import com.github.gezimos.inkos.pocket.insights.InsightsData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The visual world the user grows. Only presentation: progress is the same in every theme. */
enum class GrowthTheme(val id: String, val label: String, val description: String) {
    FOREST("forest", "Botanical Forest", "A clearing grows into a flourishing forest. Each tree keeps its identity as it grows."),
    AQUARIUM("aquarium", "Living Aquarium", "Plants, fish species, shrimp and snails gather into a thriving ecosystem."),
    FARM("farm", "Farmstead", "New residents arrive and young animals grow up on your farm.");

    companion object {
        /** Unknown or retired ids (Build 10's "cosmic") fall back to the forest; progress is unaffected. */
        fun fromId(id: String?): GrowthTheme = entries.firstOrNull { it.id == id } ?: FOREST
        /** The single authoritative selection (see [GrowthThemeState]). */
        fun selected(ctx: Context): GrowthTheme = GrowthThemeState.get(ctx).value
        fun select(ctx: Context, t: GrowthTheme) = GrowthThemeState.select(ctx, t)
    }
}

/**
 * One owner for the selected Growth theme. Every screen (Settings theme cards, Productivity, Focus, Insights,
 * Pocket Hub API) reads this StateFlow, so a selection is visible everywhere at once, without recreation
 * or navigation. The preference is only its persistence.
 */
object GrowthThemeState {
    private var holder: ThemeHolder? = null

    @Synchronized
    fun get(ctx: Context): kotlinx.coroutines.flow.StateFlow<GrowthTheme> {
        val h = holder ?: ThemeHolder(GrowthTheme.fromId(PocketPrefs.str(ctx.applicationContext, "growth_theme", GrowthTheme.FOREST.id))) { t ->
            PocketPrefs.put(ctx.applicationContext, "growth_theme", t.id)
        }.also { holder = it }
        return h.state
    }

    fun select(ctx: Context, t: GrowthTheme) { get(ctx); holder!!.select(t) }
}

/** Pure state holder (unit-tested): updates the flow first, then persists. */
class ThemeHolder(initial: GrowthTheme, private val persist: (GrowthTheme) -> Unit) {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(initial)
    val state: kotlinx.coroutines.flow.StateFlow<GrowthTheme> = _state
    fun select(t: GrowthTheme) { if (_state.value == t) return; _state.value = t; persist(t) }
}

/**
 * Inputs for the growth engine, read from the sources of truth each time (nothing is copied or stored):
 *  - Reading: KOReader's page records (statistics.sqlite3), via Reading Insights' loader.
 *  - Focus: completed focus sessions in the Pocket OS database.
 */
object GrowthData {
    fun reading(data: InsightsData): Map<LocalDate, DayActivity> =
        data.days.mapValues { (_, d) -> DayActivity(minutes = (d.seconds / 60).toInt(), sessions = d.sessions) }

    fun focus(ctx: Context): Map<LocalDate, DayActivity> {
        val zone = ZoneId.systemDefault()
        val out = HashMap<LocalDate, DayActivity>()
        for (s in FocusSessions.all(ctx, FocusPhase.FOCUS.key)) {
            if (!s.completed) continue // only completed sessions grow anything
            val d = Instant.ofEpochMilli(s.started).atZone(zone).toLocalDate()
            val cur = out[d] ?: DayActivity(0, 0)
            out[d] = DayActivity(cur.minutes + s.actualS / 60, cur.sessions + 1)
        }
        return out
    }

    fun focusState(ctx: Context, today: LocalDate = LocalDate.now()) = GrowthRules.compute(GrowthKind.FOCUS, focus(ctx), today)
    fun readingState(data: InsightsData, today: LocalDate = LocalDate.now()) = GrowthRules.compute(GrowthKind.READING, reading(data), today)
}
