package com.github.gezimos.inkos.pocket

import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatActivity

/**
 * The S4's physical Home key reaches apps as Back. Pocket OS keeps a short press as Back and turns a
 * long press (held for the system long-press timeout) into "open App Drawer". The key is consumed on
 * DOWN, so one press can never produce both actions. Outside Pocket OS, Android handles the key normally.
 */
class BackLongPress(private val onLongPress: () -> Unit) {
    private var fired = false
    private var tracking = false

    fun handle(activity: ComponentActivity, e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_BACK) return false
        val longMs = ViewConfiguration.getLongPressTimeout().toLong()
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount == 0) {
                    tracking = true
                    fired = false
                } else if (tracking && !fired && (e.isLongPress || e.eventTime - e.downTime >= longMs)) {
                    fired = true
                    onLongPress()
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                val wasTracking = tracking
                tracking = false
                if (e.isCanceled || !wasTracking) return true
                if (!fired) {
                    if (e.eventTime - e.downTime >= longMs) onLongPress()
                    else activity.onBackPressedDispatcher.onBackPressed()
                }
                fired = false
                return true
            }
        }
        return false
    }
}

/**
 * Base for Pocket OS screens: no transition animation (E-Ink), native status bar left visible,
 * and the Back key long-press behaviour.
 */
abstract class PocketActivity : AppCompatActivity() {
    protected open val backLongPressOpensDrawer = true
    private val backKey = BackLongPress { com.github.gezimos.inkos.pocket.drawer.PocketDrawerActivity.start(this) }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (backLongPressOpensDrawer && backKey.handle(this, event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Android Settings screens opened from Pocket OS are always allowed (see SystemGuard). */
    override fun startActivity(intent: android.content.Intent, options: android.os.Bundle?) {
        val action = intent.action.orEmpty()
        val pkg = intent.component?.packageName ?: intent.`package`
        if (action.startsWith("android.settings") || pkg == "com.android.settings" ||
            (pkg != null && pkg != packageName && pkg == PocketDock.nativeSettings(this)?.component?.packageName)) {
            com.github.gezimos.inkos.pocket.system.SystemGuard.grantPass(this)
        }
        super.startActivity(intent, options)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
