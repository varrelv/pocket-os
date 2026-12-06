package com.github.gezimos.inkos.pocket.drawer

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketDock
import com.github.gezimos.inkos.pocket.PocketStatusRow
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pocket OS App Drawer: every launchable app (system apps included), A–Z, drawn with the same tile as the
 * Home shortcuts (outlined rounded square + label). No title. A Pocket status row (Wi-Fi left, clock centre,
 * battery right, all read from Android) replaces the native status bar here, whose layout an app cannot change.
 * Page buttons scroll a screen at a time. Long-press a tile for App info.
 * Discovery reuses PocketDock.launchableApps (PackageManager ACTION_MAIN/LAUNCHER).
 */
class PocketDrawerActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(
            Intent(ctx, PocketDrawerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    override val backLongPressOpensDrawer = false
    private val pageSteps = mutableIntStateOf(0)
    private var pageDir = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideNativeStatusBar()
        setContent { InkOSTheme { ProvidePocketType { DrawerScreen(Theme.colors.text, Theme.colors.background, pageSteps.intValue) { pageDir } } } }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val d = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_PAGE_DOWN, android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            android.view.KeyEvent.KEYCODE_PAGE_UP, android.view.KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> 0
        }
        if (d != 0) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) { pageDir = d; pageSteps.intValue += 1 }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hideNativeStatusBar() {
        try {
            val c = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        } catch (_: Exception) {}
    }

    override fun onStop() {
        super.onStop()
        finish() // leaving the drawer (e.g. after launching an app) always returns to Home next time
    }
}

private object IconCache {
    private val map = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 120
    }
    @Synchronized fun get(k: String) = map[k]
    @Synchronized fun put(k: String, v: ImageBitmap) { map[k] = v }
}

/** Grey, then a contrast lift (x1.5 around mid grey): coloured app icons read as dark ink on the E-Ink panel, like the Home shortcuts. */
private val GRAY = ColorFilter.colorMatrix(ColorMatrix().apply {
    setToSaturation(0f)
    val c = 1.5f; val t = (1f - c) * 0.5f * 255f
    val contrast = ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
    timesAssign(contrast)
})

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerScreen(ink: Color, paper: Color, pageSteps: Int, pageDir: () -> Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    var apps by remember { mutableStateOf<List<PocketDock.LaunchableApp>>(emptyList()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            // The vendor/AOSP Settings app is hidden: its entry is replaced by Pocket OS Settings.
            val native = PocketDock.nativeSettings(ctx)?.component
            val hidden = PocketDock.launchableApps(ctx).filter { a ->
                a.component == native || a.component.packageName == "com.android.settings" ||
                    a.label.trim().equals("settings", true) || a.label.trim().equals("setting", true)
            }.map { it.component }.toSet()
            val pocketSettings = PocketDock.LaunchableApp("Settings", ComponentName(ctx.packageName, com.github.gezimos.inkos.pocket.settings.PocketSettingsActivity::class.java.name))
            listOf(pocketSettings) + PocketDock.launchableApps(ctx).filter { it.component !in hidden }
        }
    }
    var info by remember { mutableStateOf<PocketDock.LaunchableApp?>(null) }
    val grid = rememberLazyGridState()
    LaunchedEffect(pageSteps) { if (pageSteps > 0) page(grid, pageDir()) }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
    PocketStatusRow(ink, paper, Modifier.padding(top = 4.dp))
    Box(Modifier.fillMaxSize()) {
        if (apps.isEmpty()) {
            Text("Loading apps…", color = ink, fontSize = type.body, modifier = Modifier.align(Alignment.Center))
        }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(apps, key = { it.component.flattenToString() }) { app ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().combinedClickable(
                        onClick = {
                            if (app.component.className == com.github.gezimos.inkos.pocket.settings.PocketSettingsActivity::class.java.name)
                                com.github.gezimos.inkos.pocket.settings.PocketSettingsActivity.start(ctx)
                            else PocketDock.start(ctx, app.component)
                        },
                        onLongClick = { info = app }
                    ).padding(4.dp)
                ) {
                    val k = app.component.flattenToString()
                    var icon by remember(k) { mutableStateOf(IconCache.get(k)) }
                    LaunchedEffect(k) {
                        if (icon == null) icon = withContext(Dispatchers.IO) {
                            try { ctx.packageManager.getActivityIcon(app.component).toBitmap(96, 96).asImageBitmap().also { IconCache.put(k, it) } } catch (_: Exception) { null }
                        }
                    }
                    // Same tile as the Home shortcuts: 56dp outlined rounded square.
                    Box(
                        Modifier.size(56.dp).border(com.github.gezimos.inkos.pocket.PocketTokens.outline, ink, RoundedCornerShape(12.dp)).background(paper, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        icon?.let { Image(it, contentDescription = null, colorFilter = GRAY, modifier = Modifier.size(34.dp)) }
                    }
                    Text(
                        app.label, color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        lineHeight = type.label * 1.1f, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
    }

    info?.let { app ->
        AlertDialog(
            onDismissRequest = { info = null },
            containerColor = paper,
            title = { Text(app.label, color = ink, fontWeight = FontWeight.Bold) },
            text = { Text(app.component.packageName, color = ink, fontSize = type.caption) },
            confirmButton = {
                TextButton(onClick = {
                    info = null
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.component.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                }) { Text("App info", color = ink, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { info = null }) { Text("Close", color = ink) } }
        )
    }
}

/** Scrolls one screen of rows (no animation, for E-Ink). */
private suspend fun page(grid: LazyGridState, dir: Int) {
    val visible = grid.layoutInfo.visibleItemsInfo.size.coerceAtLeast(4)
    val target = (grid.firstVisibleItemIndex + dir * (visible - 4)).coerceIn(0, (grid.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
    grid.scrollToItem(target)
}
