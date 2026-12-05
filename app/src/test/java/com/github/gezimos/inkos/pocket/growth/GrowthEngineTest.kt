package com.github.gezimos.inkos.pocket.growth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GrowthEngineTest {
    private val today = LocalDate.of(2026, 12, 6)

    @Test
    fun emptyHistoryIsSeedStage() {
        val g = GrowthRules.compute(GrowthKind.READING, emptyMap(), today)
        assertEquals(0, g.stage)
        assertEquals(0, g.points)
        assertTrue(g.isEmpty)
        assertNull(g.milestones.first().achievedOn)
    }

    @Test
    fun openingABookWithoutReadingDoesNotQualifyADay() {
        val g = GrowthRules.compute(GrowthKind.READING, mapOf(today to DayActivity(2)), today)
        assertEquals(0, g.activeDays)
        assertEquals(2, g.points) // only the genuine 2 minutes, no day bonus
    }

    @Test
    fun missedDaysNeverRemoveGrowth() {
        val days = (0 until 10).associate { today.minusDays(40L + it) to DayActivity(30) }
        val before = GrowthRules.compute(GrowthKind.READING, days, today.minusDays(30))
        val after = GrowthRules.compute(GrowthKind.READING, days, today) // 30 idle days later
        assertEquals(before.points, after.points)
        assertEquals(before.stage, after.stage)
        assertEquals(0, after.activeLast7)
    }

    @Test
    fun consistencyAddsMoreThanTheSameMinutesOnOneDay() {
        val spread = GrowthRules.compute(GrowthKind.READING, (0 until 6).associate { today.minusDays(it.toLong()) to DayActivity(20) }, today)
        val oneDay = GrowthRules.compute(GrowthKind.READING, mapOf(today to DayActivity(120)), today)
        assertEquals(spread.totalMinutes, oneDay.totalMinutes)
        assertTrue(spread.points > oneDay.points)
    }

    @Test
    fun focusOnlyCountsCompletedSessions() {
        val g = GrowthRules.compute(GrowthKind.FOCUS, mapOf(today to DayActivity(0, 0)), today)
        assertEquals(0, g.activeDays)
        val g2 = GrowthRules.compute(GrowthKind.FOCUS, mapOf(today to DayActivity(25, 1)), today)
        assertEquals(1, g2.activeDays)
        assertEquals(today, g2.milestones.first { it.id == "f_first" }.achievedOn)
    }

    @Test
    fun stagesRiseMonotonicallyAndProgressStaysInRange() {
        var last = -1
        for (m in listOf(0, 20, 100, 400, 1200, 3500, 9000)) {
            val g = GrowthRules.compute(GrowthKind.READING, mapOf(today to DayActivity(m)), today)
            assertTrue(g.stage >= last)
            assertTrue(g.stageProgress in 0f..1f)
            last = g.stage
        }
        assertEquals(5, last)
    }

    @Test
    fun sameInputGivesSameResult() {
        val days = (0 until 20).associate { today.minusDays(it * 2L) to DayActivity(15 + it) }
        assertEquals(GrowthRules.compute(GrowthKind.READING, days, today), GrowthRules.compute(GrowthKind.READING, days, today))
    }
}
