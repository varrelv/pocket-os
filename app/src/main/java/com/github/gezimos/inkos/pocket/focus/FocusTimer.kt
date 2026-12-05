package com.github.gezimos.inkos.pocket.focus

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.github.gezimos.inkos.R
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.db.FocusSessions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class FocusPhase(val label: String, val key: String) {
    FOCUS("Focus", "focus"), SHORT_BREAK("Short break", "short"), LONG_BREAK("Long break", "long")
}

/** Timer state, persisted so a running session survives leaving the app or a process restart. */
data class FocusState(
    val phase: FocusPhase = FocusPhase.FOCUS,
    val running: Boolean = false,
    val paused: Boolean = false,
    val endAt: Long = 0,          // wall-clock ms when the phase ends (while running)
    val remainingMs: Long = 0,    // remaining time while paused
    val plannedMs: Long = 0,
    val startedAt: Long = 0,
    val intention: String = "",
    val focusInCycle: Int = 0,    // completed focus sessions since the last long break
    val completedAt: Long = 0,    // end time of the focus session that just completed (completion screen), 0 = none
    val completedMin: Int = 0
) {
    val active get() = running || paused
    fun remaining(now: Long = System.currentTimeMillis()) = when {
        running -> (endAt - now).coerceAtLeast(0)
        paused -> remainingMs
        else -> 0L
    }
}

/**
 * Focus / Pomodoro engine. No background service: the end time is stored, an exact alarm (allowed
 * without extra permission on Android 11) records the finished session and shows one notification,
 * and every screen recomputes the remaining time from the stored end time.
 *
 * Only a phase that reaches its end counts as completed. "End" early records the session as incomplete
 * (kept in history, never used for growth).
 */
object FocusTimer {
    private const val KEY = "focus_state"
    private const val CHANNEL = "pocket_focus"
    private const val SESSIONS_BEFORE_LONG = 4

    private val _state = MutableStateFlow(FocusState())
    val state: StateFlow<FocusState> = _state.asStateFlow()
    private var loaded = false

    fun minutes(ctx: Context, p: FocusPhase): Int = when (p) {
        FocusPhase.FOCUS -> PocketPrefs.int(ctx, "focus_min", 25)
        FocusPhase.SHORT_BREAK -> PocketPrefs.int(ctx, "short_break_min", 5)
        FocusPhase.LONG_BREAK -> PocketPrefs.int(ctx, "long_break_min", 15)
    }

    @Synchronized
    fun load(ctx: Context, settleDue: Boolean = true) {
        if (!loaded) {
            loaded = true
            _state.value = try {
                val o = JSONObject(PocketPrefs.str(ctx, KEY, "{}"))
                FocusState(
                    phase = runCatching { FocusPhase.valueOf(o.optString("phase", "FOCUS")) }.getOrDefault(FocusPhase.FOCUS),
                    running = o.optBoolean("running"), paused = o.optBoolean("paused"),
                    endAt = o.optLong("endAt"), remainingMs = o.optLong("remainingMs"), plannedMs = o.optLong("plannedMs"),
                    startedAt = o.optLong("startedAt"), intention = o.optString("intention", ""), focusInCycle = o.optInt("cycle"),
                    completedAt = o.optLong("completedAt"), completedMin = o.optInt("completedMin")
                )
            } catch (_: Exception) { FocusState() }
        }
        if (settleDue) settle(ctx)
    }

    private fun persist(ctx: Context, s: FocusState) {
        _state.value = s
        PocketPrefs.put(ctx, KEY, JSONObject().apply {
            put("phase", s.phase.name); put("running", s.running); put("paused", s.paused); put("endAt", s.endAt)
            put("remainingMs", s.remainingMs); put("plannedMs", s.plannedMs); put("startedAt", s.startedAt)
            put("intention", s.intention); put("cycle", s.focusInCycle)
            put("completedAt", s.completedAt); put("completedMin", s.completedMin)
        }.toString())
    }

    fun selectPhase(ctx: Context, p: FocusPhase) {
        val s = _state.value
        if (s.active) return
        persist(ctx, s.copy(phase = p))
    }

    /** Closes the completion summary. */
    fun dismissCompletion(ctx: Context) {
        val s = _state.value
        if (s.completedAt != 0L) persist(ctx, s.copy(completedAt = 0))
    }

    fun setIntention(ctx: Context, text: String) = persist(ctx, _state.value.copy(intention = text.take(80)))

    fun start(ctx: Context) {
        val s = _state.value
        if (s.active) return
        val ms = minutes(ctx, s.phase) * 60_000L
        val now = System.currentTimeMillis()
        val n = s.copy(running = true, paused = false, endAt = now + ms, plannedMs = ms, startedAt = now, remainingMs = 0, completedAt = 0)
        persist(ctx, n); schedule(ctx, n.endAt)
    }

    fun pause(ctx: Context) {
        val s = _state.value
        if (!s.running) return
        persist(ctx, s.copy(running = false, paused = true, remainingMs = s.remaining()))
        cancel(ctx)
    }

    fun resume(ctx: Context) {
        val s = _state.value
        if (!s.paused) return
        val n = s.copy(running = true, paused = false, endAt = System.currentTimeMillis() + s.remainingMs)
        persist(ctx, n); schedule(ctx, n.endAt)
    }

    /** Reset = end early: the time is kept in history as incomplete and earns no growth. */
    fun end(ctx: Context) {
        val s = _state.value
        if (!s.active) return
        cancel(ctx)
        val now = System.currentTimeMillis()
        val actual = ((s.plannedMs - s.remaining(now)) / 1000).toInt()
        if (s.phase == FocusPhase.FOCUS && actual >= 60) {
            FocusSessions.record(ctx, s.phase.key, s.startedAt, now, (s.plannedMs / 1000).toInt(), actual, false, s.intention)
        }
        persist(ctx, s.copy(running = false, paused = false, endAt = 0, remainingMs = 0))
    }

    /** Records a phase whose end time has passed (called on open, on resume and by the alarm). */
    @Synchronized
    fun settle(ctx: Context): Boolean {
        val s = _state.value
        if (!s.running || System.currentTimeMillis() < s.endAt) return false
        val planned = (s.plannedMs / 1000).toInt()
        FocusSessions.record(ctx, s.phase.key, s.startedAt, s.endAt, planned, planned, true, s.intention)
        val next: FocusPhase
        var cycle = s.focusInCycle
        if (s.phase == FocusPhase.FOCUS) {
            cycle += 1
            next = if (cycle >= SESSIONS_BEFORE_LONG) FocusPhase.LONG_BREAK else FocusPhase.SHORT_BREAK
        } else {
            if (s.phase == FocusPhase.LONG_BREAK) cycle = 0
            next = FocusPhase.FOCUS
        }
        val done = s.phase == FocusPhase.FOCUS
        persist(ctx, s.copy(phase = next, running = false, paused = false, endAt = 0, remainingMs = 0, focusInCycle = cycle,
            completedAt = if (done) s.endAt else 0, completedMin = if (done) planned / 60 else 0))
        return true
    }

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 4101, Intent(ctx, FocusAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun schedule(ctx: Context, at: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx))
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx))
        } catch (_: Exception) {
            try { am.set(AlarmManager.RTC_WAKEUP, at, pending(ctx)) } catch (_: Exception) {}
        }
    }

    private fun cancel(ctx: Context) {
        try { (ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(pending(ctx)) } catch (_: Exception) {}
    }

    internal fun notifyDone(ctx: Context, finished: FocusPhase) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Focus timer", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val open = PendingIntent.getActivity(ctx, 4102, Intent(ctx, FocusActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val text = if (finished == FocusPhase.FOCUS) "Focus session complete. Time for a break." else "Break is over. Ready to focus?"
            nm.notify(4103, NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Pocket OS Focus").setContentText(text)
                .setContentIntent(open).setAutoCancel(true).build())
        } catch (_: Exception) {
        }
    }
}

class FocusAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        FocusTimer.load(context, settleDue = false)
        val phase = FocusTimer.state.value.phase
        if (FocusTimer.settle(context)) FocusTimer.notifyDone(context, phase)
    }
}
