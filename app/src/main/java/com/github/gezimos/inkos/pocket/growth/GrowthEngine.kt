package com.github.gezimos.inkos.pocket.growth

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Which activity a growth world belongs to. Reading and Focus are always computed separately. */
enum class GrowthKind { READING, FOCUS }

/** One day of genuine activity: reading minutes from KOReader, or completed focus minutes + sessions. */
data class DayActivity(val minutes: Int, val sessions: Int = 0)

data class Milestone(val id: String, val title: String, val achievedOn: LocalDate?)

data class GrowthState(
    val kind: GrowthKind,
    val totalMinutes: Int,
    val totalSessions: Int,
    val activeDays: Int,         // qualifying days, all time
    val activeLast7: Int,
    val activeLast28: Int,
    val steadyWeeks: Int,        // weeks with at least [GrowthRules.STEADY_WEEK_DAYS] qualifying days
    val points: Int,
    val stage: Int,              // 0..5, see GrowthRules.STAGE_POINTS
    val stageProgress: Float,    // 0..1 toward the next stage (1 at the last stage)
    val pointsToNext: Int,
    val milestones: List<Milestone>,
    val dayLevels: Map<LocalDate, Int>, // 0..3, for calendar indicators
    val weeklyPoints: List<Pair<LocalDate, Int>>, // last 8 weeks (week start → points earned), for history
    val todayPoints: Int = 0      // points earned on the computation day (for "what changed today")
) {
    /** Points earned in the current Monday–Sunday week. */
    val weekPoints: Int get() = weeklyPoints.lastOrNull()?.second ?: 0
    val unlocked: Int get() = milestones.count { it.achievedOn != null }
    val nextMilestone: Milestone? get() = milestones.firstOrNull { it.achievedOn == null }
    val isEmpty: Boolean get() = totalMinutes == 0
}

/**
 * Growth thresholds, in one place so they can be tuned without touching any theme.
 *
 * Points = genuine minutes + a bonus per qualifying day + a bonus per steady week.
 * Every input only accumulates, so points never go down: a missed day never removes growth,
 * it only means no new growth that day. Streaks are not used for progression.
 */
object GrowthRules {
    const val READING_DAY_MIN = 5          // reading minutes that make a day "qualifying"
    const val FOCUS_DAY_SESSIONS = 1       // completed focus sessions that make a day qualifying
    const val DAY_BONUS = 10               // points per qualifying day (consistency)
    const val STEADY_WEEK_DAYS = 3         // qualifying days in one week that make it "steady"
    const val STEADY_WEEK_BONUS = 30       // points per steady week
    /** Points needed for stages 0..5 (Seed/first plant/first star … flourishing world). */
    val STAGE_POINTS = intArrayOf(0, 30, 180, 600, 1500, 4000)

    /** Day intensity for calendar indicators. Reading: minutes; Focus: completed sessions. */
    fun level(kind: GrowthKind, a: DayActivity?): Int {
        if (a == null) return 0
        return when (kind) {
            GrowthKind.READING -> when {
                a.minutes < READING_DAY_MIN -> if (a.minutes > 0) 1 else 0
                a.minutes < 30 -> 1
                a.minutes < 60 -> 2
                else -> 3
            }
            GrowthKind.FOCUS -> when {
                a.sessions <= 0 -> 0
                a.sessions == 1 -> 1
                a.sessions <= 3 -> 2
                else -> 3
            }
        }
    }

    fun qualifies(kind: GrowthKind, a: DayActivity?): Boolean = a != null && when (kind) {
        GrowthKind.READING -> a.minutes >= READING_DAY_MIN
        GrowthKind.FOCUS -> a.sessions >= FOCUS_DAY_SESSIONS
    }

    private class Def(val id: String, val title: String, val test: (Acc) -> Boolean)
    private class Acc { var minutes = 0; var sessions = 0; var days = 0; var steadyWeeks = 0 }

    private val READING = listOf(
        Def("r_first", "First 15 minutes read") { it.minutes >= 15 },
        Def("r_days3", "Read on 3 different days") { it.days >= 3 },
        Def("r_hour1", "First hour of reading") { it.minutes >= 60 },
        Def("r_week", "First steady week (3 reading days)") { it.steadyWeeks >= 1 },
        Def("r_hour5", "5 hours read") { it.minutes >= 300 },
        Def("r_days10", "10 reading days") { it.days >= 10 },
        Def("r_hour10", "10 hours read") { it.minutes >= 600 },
        Def("r_weeks4", "4 steady weeks") { it.steadyWeeks >= 4 },
        Def("r_days30", "30 reading days") { it.days >= 30 },
        Def("r_hour25", "25 hours read") { it.minutes >= 1500 },
        Def("r_hour50", "50 hours read") { it.minutes >= 3000 },
        Def("r_days100", "100 reading days") { it.days >= 100 },
        Def("r_hour100", "100 hours read") { it.minutes >= 6000 }
    )

    private val FOCUS = listOf(
        Def("f_first", "First focus session completed") { it.sessions >= 1 },
        Def("f_days3", "Focused on 3 different days") { it.days >= 3 },
        Def("f_s5", "5 focus sessions") { it.sessions >= 5 },
        Def("f_week", "First steady week (3 focus days)") { it.steadyWeeks >= 1 },
        Def("f_hour5", "5 hours of focus") { it.minutes >= 300 },
        Def("f_days10", "10 focus days") { it.days >= 10 },
        Def("f_s25", "25 focus sessions") { it.sessions >= 25 },
        Def("f_weeks4", "4 steady weeks") { it.steadyWeeks >= 4 },
        Def("f_hour10", "10 hours of focus") { it.minutes >= 600 },
        Def("f_s50", "50 focus sessions") { it.sessions >= 50 },
        Def("f_days30", "30 focus days") { it.days >= 30 },
        Def("f_hour25", "25 hours of focus") { it.minutes >= 1500 },
        Def("f_s100", "100 focus sessions") { it.sessions >= 100 }
    )

    /** Pure and deterministic: the same activity history always gives the same growth. */
    fun compute(kind: GrowthKind, days: Map<LocalDate, DayActivity>, today: LocalDate): GrowthState {
        val defs = if (kind == GrowthKind.READING) READING else FOCUS
        val achieved = arrayOfNulls<LocalDate>(defs.size)
        val acc = Acc()
        var todayEarned = 0
        val weekDays = HashMap<LocalDate, Int>()
        val weekPoints = HashMap<LocalDate, Int>()
        fun weekOf(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        for (d in days.keys.filter { !it.isAfter(today) }.sorted()) {
            val a = days[d] ?: continue
            val wk = weekOf(d)
            var earned = a.minutes.coerceAtLeast(0)
            acc.minutes += a.minutes.coerceAtLeast(0)
            acc.sessions += a.sessions.coerceAtLeast(0)
            if (qualifies(kind, a)) {
                acc.days += 1
                earned += DAY_BONUS
                val n = (weekDays[wk] ?: 0) + 1
                weekDays[wk] = n
                if (n == STEADY_WEEK_DAYS) { acc.steadyWeeks += 1; earned += STEADY_WEEK_BONUS }
            }
            weekPoints[wk] = (weekPoints[wk] ?: 0) + earned
            if (d == today) todayEarned = earned
            defs.forEachIndexed { i, def -> if (achieved[i] == null && def.test(acc)) achieved[i] = d }
        }
        val points = acc.minutes + acc.days * DAY_BONUS + acc.steadyWeeks * STEADY_WEEK_BONUS
        var stage = 0
        for (i in STAGE_POINTS.indices) if (points >= STAGE_POINTS[i]) stage = i
        val last = STAGE_POINTS.size - 1
        val progress = if (stage == last) 1f else
            (points - STAGE_POINTS[stage]).toFloat() / (STAGE_POINTS[stage + 1] - STAGE_POINTS[stage])
        val toNext = if (stage == last) 0 else STAGE_POINTS[stage + 1] - points

        fun activeWithin(n: Long) = days.count { (d, a) -> !d.isAfter(today) && d.isAfter(today.minusDays(n)) && qualifies(kind, a) }
        val thisWeek = weekOf(today)
        val weekly = (7 downTo 0).map { w -> thisWeek.minusWeeks(w.toLong()).let { it to (weekPoints[it] ?: 0) } }

        return GrowthState(
            kind = kind,
            totalMinutes = acc.minutes,
            totalSessions = acc.sessions,
            activeDays = acc.days,
            activeLast7 = activeWithin(7),
            activeLast28 = activeWithin(28),
            steadyWeeks = acc.steadyWeeks,
            points = points,
            stage = stage,
            stageProgress = progress.coerceIn(0f, 1f),
            pointsToNext = toNext,
            milestones = defs.mapIndexed { i, d -> Milestone(d.id, d.title, achieved[i]) },
            dayLevels = days.mapValues { level(kind, it.value) }.filterValues { it > 0 },
            weeklyPoints = weekly,
            todayPoints = todayEarned
        )
    }
}
