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
    FOREST("forest", "Growing Forest", "Trees grow from a seed into a quiet forest."),
    AQUARIUM("aquarium", "Living Aquarium", "Plants and fish fill a calm underwater world."),
    COSMIC("cosmic", "Cosmic Journey", "Stars, constellations and planets fill your sky.");

    companion object {
        fun selected(ctx: Context): GrowthTheme = PocketPrefs.str(ctx, "growth_theme", FOREST.id)
            .let { id -> entries.firstOrNull { it.id == id } ?: FOREST }
        fun select(ctx: Context, t: GrowthTheme) = PocketPrefs.put(ctx, "growth_theme", t.id)
    }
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
