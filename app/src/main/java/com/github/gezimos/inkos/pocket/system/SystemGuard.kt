package com.github.gezimos.inkos.pocket.system

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.github.gezimos.inkos.pocket.PocketDock
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.services.ActionService

/**
 * Pocket OS and Android's own system interface.
 *
 * 1. Gesture conflict: a downward swipe that starts on the top edge belongs to Android (status bar /
 *    shade). Home ignores swipes that start there, and ignores any swipe while Android's shade has
 *    taken window focus, so one gesture never opens both panels.
 *
 * 2. Optional, reversible soft restrictions (off by default). Android 11 offers no public API for a
 *    launcher to disable the notification shade, Quick Settings or the Settings app; that needs
 *    device-owner (provisioned over ADB on a device with no accounts) or system privileges, which the
 *    S4 setup (no USB debugging) does not allow. What a normal app can do, through the inkOS
 *    accessibility service the user enables themselves:
 *      - close the shade / Quick Settings when it opens over Pocket OS screens;
 *      - send Android Settings back to Pocket OS, unless it was opened from Pocket OS (a 5-minute pass).
 *    Android Settings' Accessibility screen is never blocked, so the service can always be turned off.
 *    Turning a toggle off, or disabling the service, removes the restriction immediately.
 */
object SystemGuard {
    // ---------------------------------------------------------------- gesture conflict
    @Volatile private var homeHasFocus = true
    @Volatile private var focusLostAt = 0L

    fun onHomeFocus(hasFocus: Boolean) {
        homeHasFocus = hasFocus
        if (!hasFocus) focusLostAt = SystemClock.uptimeMillis()
    }

    /** False while (or just after) Android's shade holds focus over Home. */
    fun homeSwipeAllowed(): Boolean = homeHasFocus && SystemClock.uptimeMillis() - focusLostAt > 700

    /** Height of the band at the top of the window reserved for Android's own gesture. */
    fun topEdgeGuardPx(ctx: Context): Float {
        val res = ctx.resources
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        val bar = if (id > 0) res.getDimensionPixelSize(id) else (24 * res.displayMetrics.density).toInt()
        return bar + 24 * res.displayMetrics.density
    }

    // ---------------------------------------------------------------- soft restrictions
    private const val SYSTEMUI = "com.android.systemui"
    private const val PASS_MS = 5 * 60_000L

    fun shadeGuard(ctx: Context) = PocketPrefs.bool(ctx, "guard_shade", false)
    fun settingsGuard(ctx: Context) = PocketPrefs.bool(ctx, "guard_settings", false)

    /** Opening Android Settings from inside Pocket OS grants a short pass, so Pocket's own links keep working. */
    fun grantPass(ctx: Context) = PocketPrefs.put(ctx, "guard_pass_until", (System.currentTimeMillis() + PASS_MS).toString())
    fun passActive(ctx: Context) = (PocketPrefs.str(ctx, "guard_pass_until", "0").toLongOrNull() ?: 0L) > System.currentTimeMillis()

    fun serviceRunning(): Boolean = ActionService.instance() != null

    fun serviceEnabled(ctx: Context): Boolean = serviceRunning() || try {
        (Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").contains(ctx.packageName)
    } catch (_: Exception) { false }

    fun openAccessibilitySettings(ctx: Context) {
        grantPass(ctx)
        try { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    private fun settingsPackages(ctx: Context): Set<String> {
        val out = HashSet<String>()
        out += "com.android.settings"
        try { PocketDock.nativeSettings(ctx)?.component?.packageName?.let { out += it } } catch (_: Exception) {}
        return out
    }

    @Volatile private var foreground: String? = null
    @Volatile private var settingsPkgs: Set<String>? = null
    @Volatile private var lastAction = 0L

    /** Called by the accessibility service for window changes. Cheap: returns at once when both guards are off. */
    fun onAccessibilityEvent(service: AccessibilityService, event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val ctx = service.applicationContext
        val pkg = event.packageName?.toString() ?: return
        val shade = shadeGuard(ctx)
        val settings = settingsGuard(ctx)
        if (pkg != SYSTEMUI) foreground = pkg
        if (!shade && !settings) return
        val now = SystemClock.uptimeMillis()

        if (shade && pkg == SYSTEMUI && foreground == ctx.packageName && looksLikeShade(event)) {
            if (now - lastAction < 400) return
            lastAction = now
            collapseShade(service)
            return
        }
        if (settings && pkg != ctx.packageName) {
            val pkgs = settingsPkgs ?: settingsPackages(ctx).also { settingsPkgs = it }
            if (pkg in pkgs && !passActive(ctx)) {
                val cls = event.className?.toString().orEmpty()
                if (cls.contains("Accessibility", true)) return // recovery route stays open
                if (now - lastAction < 800) return
                lastAction = now
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                try {
                    Toast.makeText(ctx, "Android Settings is restricted. Open it from Pocket OS Settings › System Interface.", Toast.LENGTH_LONG).show()
                } catch (_: Exception) {}
            }
        }
    }

    private fun looksLikeShade(e: AccessibilityEvent): Boolean {
        val text = (e.text?.joinToString(" ") ?: "") + " " + (e.contentDescription ?: "") + " " + (e.className ?: "")
        val t = text.lowercase()
        if (t.contains("volume") || t.contains("power") || t.contains("keyguard") || t.contains("lock")) return false
        return t.contains("notification") || t.contains("quick settings") || t.contains("shade") || t.contains("statusbar") ||
            t.contains("status bar") || t.contains("panel")
    }

    @Suppress("DEPRECATION")
    private fun collapseShade(service: AccessibilityService) {
        if (Build.VERSION.SDK_INT >= 31) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            return
        }
        try {
            // Android 11 and older: closes the shade and Quick Settings.
            service.sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
        } catch (_: Exception) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
    }

    fun resetCaches() { settingsPkgs = null }
}
