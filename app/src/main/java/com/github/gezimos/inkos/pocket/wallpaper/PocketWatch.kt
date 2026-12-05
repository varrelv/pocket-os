package com.github.gezimos.inkos.pocket.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import com.github.gezimos.inkos.pocket.data.PocketStore
import java.io.File

/**
 * Keeps the book-cover wallpaper in step with what KOReader is reading, without a background service.
 *
 * KOReader rewrites koreader/history.lua the moment a book is opened (newest entry first), so the
 * launcher process watches that one file (inotify via FileObserver: no polling, no wake-ups) and
 * refreshes the Data Hub when it changes; the refresh re-reads history and re-applies the wallpaper.
 * As a fallback, the same refresh runs when the screen turns off, i.e. just before the sleep screen.
 *
 * Limits: this lives in the Pocket OS process. If Android stops that process while another app is in
 * front, updates resume the next time Home is shown or the screen turns off with Pocket OS running.
 */
object PocketWatch {
    private val main = Handler(Looper.getMainLooper())
    private var observer: FileObserver? = null
    private var watchedDir: String? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var app: Context? = null
    private val refresh = Runnable { app?.let { PocketStore.refresh(it) } }

    @Synchronized
    fun ensure(ctx: Context, historyFile: String?) {
        val appCtx = ctx.applicationContext
        app = appCtx
        if (screenReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) { schedule(0) }
            }
            try { appCtx.registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_OFF)); screenReceiver = r } catch (_: Exception) {}
        }
        val f = historyFile?.let(::File)?.takeIf { it.isAbsolute } ?: return
        val dir = f.parentFile ?: return
        if (dir.path == watchedDir && observer != null) return
        try { observer?.stopWatching() } catch (_: Exception) {}
        @Suppress("DEPRECATION")
        val o = object : FileObserver(dir.path, FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.CREATE) {
            override fun onEvent(event: Int, path: String?) {
                if (path != null && path.startsWith(f.name)) schedule(1500) // history.lua or its temp/rename
            }
        }
        try { o.startWatching(); observer = o; watchedDir = dir.path } catch (_: Exception) { observer = null; watchedDir = null }
    }

    private fun schedule(delayMs: Long) {
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, delayMs)
    }
}
