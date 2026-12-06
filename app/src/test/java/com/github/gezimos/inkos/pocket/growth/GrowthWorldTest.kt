package com.github.gezimos.inkos.pocket.growth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GrowthWorldTest {
    private val seed = 123456789L

    @Test
    fun worldIsDeterministic() {
        for (t in GrowthTheme.values()) {
            assertEquals(GrowthWorld.build(t, 700, seed), GrowthWorld.build(t, 700, seed))
        }
    }

    @Test
    fun differentSeedsGiveDifferentLayouts() {
        val a = GrowthWorld.build(GrowthTheme.FOREST, 900, 1L).objects.map { it.x to it.y }
        val b = GrowthWorld.build(GrowthTheme.FOREST, 900, 2L).objects.map { it.x to it.y }
        assertFalse(a == b)
    }

    @Test
    fun growthIsMonotonicAndNeverRemovesObjects() {
        for (t in GrowthTheme.values()) {
            var prev = GrowthWorld.build(t, 0, seed)
            for (p in listOf(10, 30, 90, 180, 400, 600, 1500, 4000, 9000)) {
                val cur = GrowthWorld.build(t, p, seed)
                val before = prev.objects.associateBy { it.id }
                before.forEach { (id, o) ->
                    val n = cur.objects.firstOrNull { it.id == id }
                    assertTrue("$t lost $id at $p", n != null)
                    assertTrue("$t $id regressed", n!!.stage >= o.stage)
                    assertEquals("$t $id moved", o.x to o.y, n.x to n.y)
                    assertEquals("$t $id changed family", o.family, n.family)
                }
                assertTrue(cur.stage >= prev.stage)
                prev = cur
            }
        }
    }

    @Test
    fun eventsBetweenPointsMatchTheWorldDifference() {
        val t = GrowthTheme.FARM
        val a = GrowthWorld.build(t, 200, seed)
        val b = GrowthWorld.build(t, 600, seed)
        val appeared = GrowthWorld.events(t, seed, 200, 600).count { it.kind == "appeared" }
        assertEquals(b.objects.size - a.objects.size, appeared)
    }

    @Test
    fun noEventsWithoutProgress() {
        assertTrue(GrowthWorld.events(GrowthTheme.FOREST, seed, 300, 300).isEmpty())
    }

    @Test
    fun spritesFollowTheSeason() {
        val s = GrowthWorld.build(GrowthTheme.FOREST, 900, seed, "winter")
        assertTrue(s.objects.any { it.sprite.endsWith(".winter") })
        assertEquals("winter", GrowthWorld.seasonOf(LocalDate.of(2026, 12, 6)))
    }

    @Test
    fun themeHolderUpdatesImmediatelyAndPersistsOnce() {
        val saved = ArrayList<GrowthTheme>()
        val h = ThemeHolder(GrowthTheme.FOREST) { saved += it }
        h.select(GrowthTheme.AQUARIUM)
        assertEquals(GrowthTheme.AQUARIUM, h.state.value)
        h.select(GrowthTheme.AQUARIUM)
        assertEquals(listOf(GrowthTheme.AQUARIUM), saved)
        h.select(GrowthTheme.FARM)
        assertEquals(GrowthTheme.FARM, h.state.value)
        assertEquals(2, saved.size)
    }

    @Test
    fun oldCosmicThemeFallsBackToForest() {
        assertEquals(GrowthTheme.FOREST, GrowthTheme.fromId("cosmic"))
        assertEquals(GrowthTheme.FARM, GrowthTheme.fromId("farm"))
    }

    // ------------------------------------------------------------ recap weeks

    @Test
    fun weeksRunMondayToSunday() {
        val sun = LocalDate.of(2026, 12, 6)
        val mon = RecapWeeks.weekStart(sun)
        assertEquals(LocalDate.of(2026, 11, 30), mon)
        assertEquals(sun, RecapWeeks.weekEnd(mon))
        assertFalse(RecapWeeks.isComplete(mon, sun))
        assertTrue(RecapWeeks.isComplete(mon, sun.plusDays(1)))
        assertEquals(LocalDate.of(2026, 11, 23), RecapWeeks.lastComplete(sun))
    }

    @Test
    fun missedWeeksAreGeneratedLater() {
        val today = LocalDate.of(2026, 12, 9)
        val w = RecapWeeks.pending(LocalDate.of(2026, 11, 10), today)
        assertEquals(listOf(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30)), w)
        assertTrue(RecapWeeks.pending(null, today).isEmpty())
    }

    @Test
    fun bestRunAndBookStatus() {
        val d = LocalDate.of(2026, 11, 23)
        assertEquals(3, RecapWeeks.bestRun(setOf(d, d.plusDays(1), d.plusDays(2), d.plusDays(4))))
        assertEquals(0, RecapWeeks.bestRun(emptySet()))
        assertEquals("completed", RecapWeeks.bookStatus(d.minusDays(30), d.plusDays(2), d))
        assertEquals("started", RecapWeeks.bookStatus(d.plusDays(1), null, d))
        assertEquals("continued", RecapWeeks.bookStatus(d.minusDays(30), d.plusDays(20), d))
    }
}
