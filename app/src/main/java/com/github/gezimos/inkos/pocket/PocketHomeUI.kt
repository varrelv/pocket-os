package com.github.gezimos.inkos.pocket

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.data.findActivity
import com.github.gezimos.inkos.pocket.data.SourceState
import com.github.gezimos.inkos.ui.compose.HomeUiRenderState

/**
 * Pocket OS Reader Edition Home.
 * Three parts, per the Pocket OS design: recent-book carousel, clock + date, four fixed shortcuts.
 * Recent books come from the Pocket OS Data Hub (KOReader history.lua via a SAF folder grant).
 * Monochrome, no animation, large targets. Swipe left opens My Library.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PocketHomeUI(
    state: HomeUiRenderState,
    ink: Color,
    paper: Color,
    showStatusBar: Boolean,
    showNavigationBar: Boolean,
    onOpenLauncherSettings: () -> Unit
) {
    val ctx = LocalContext.current
    var pickFor by remember { mutableStateOf<PocketDock.Slot?>(null) }
    val recent by PocketStore.recent.collectAsState()
    val hub by PocketStore.status.collectAsState()
    LaunchedEffect(Unit) { PocketStore.refresh(ctx) }

    fun launch(slot: PocketDock.Slot) {
        when (val r = PocketDock.launch(ctx, slot)) {
            is PocketDock.LaunchResult.Launched -> Unit
            is PocketDock.LaunchResult.AutoAssigned ->
                Toast.makeText(ctx, "${slot.label} → ${r.label}. Long-press to change.", Toast.LENGTH_LONG).show()
            is PocketDock.LaunchResult.NeedsChoice -> pickFor = slot
        }
    }

    val topPad = if (showStatusBar) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
    val bottomPad = if (showNavigationBar) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp

    val cfg = rememberPocketConfig()
    val type = LocalPocketType.current
    val library by PocketStore.library.collectAsState()
    val carousel = remember(recent, library, cfg.carouselCount) { PocketCarousel.build(recent, library, cfg.carouselCount) }
    val clockText = remember(state.clockText, cfg.clockFormat) {
        val is24 = when (cfg.clockFormat) {
            PocketPrefs.ClockFormat.H24 -> true
            PocketPrefs.ClockFormat.H12 -> false
            PocketPrefs.ClockFormat.SYSTEM -> android.text.format.DateFormat.is24HourFormat(ctx)
        }
        java.text.SimpleDateFormat(if (is24) "HH:mm" else "h:mm", java.util.Locale.getDefault()).format(java.util.Date())
    }
    val dateText = remember(state.clockText, state.dateText, cfg.dateFormat) {
        java.text.SimpleDateFormat(cfg.dateFormat.pattern, java.util.Locale.getDefault()).format(java.util.Date())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(paper)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = onOpenLauncherSettings
            )
            .padding(top = topPad, bottom = bottomPad)
    ) {
        // Status: battery glyph only (no duplicate clock, no divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Compact growth indicator: the reading world's stage, in the selected theme. Tap: Today's Growth.
            HomeGrowthIndicator(ink, paper)
            if (cfg.showBattery) BatteryIndicator(state.batteryText, state.isCharging, ink, paper)
        }

        // Book area: coverflow of recent books, or an actionable empty state
        if (cfg.carouselEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    carousel.isNotEmpty() -> CoverflowCarousel(
                        carousel, cfg.carouselCount, cfg.carouselLarge, cfg.carouselTitle, cfg.carouselAuthor, ink, paper
                    )
                    hub.koreaderState == SourceState.CONNECTED -> EmptyFrame(
                        ink, "No recent books yet.", "Open a book in your reader and it will appear here.",
                        action = "Open reader", onAction = { launch(PocketDock.Slot.READER) }
                    )
                    !hub.fileAccess -> EmptyFrame(
                        ink, "Show your recent books here.",
                        "Allow Pocket OS to read files. It finds KOReader's history and your books by itself, and never changes them.",
                        action = "Allow file access", onAction = { ctx.findActivity()?.let { PocketAccess.request(it) } }
                    )
                    else -> EmptyFrame(
                        ink, "Reading history not found.", "Open a book in KOReader once, then come back to Home.",
                        action = "Open reader", onAction = { launch(PocketDock.Slot.READER) }
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        // Clock + date
        if (cfg.showClock) {
            Text(
                text = clockText,
                color = ink,
                fontSize = type.display,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = type.display,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            )
        }
        if (cfg.showDate) {
            Text(
                text = dateText,
                color = ink,
                fontSize = type.body,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
            )
        }
        Spacer(Modifier.height(14.dp))

        // Dock: the four Home destinations. Reader → My Library (books open in the default reader, KOReader),
        // Productivity → Productivity Hub, Hub → Pocket Hub, Apps → App Drawer. Transfer and Files stay in the drawer.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            DockItem("Reader", Icons.Outlined.MenuBook, ink, paper, { PocketLibraryActivity.start(ctx) }, { pickFor = PocketDock.Slot.READER })
            DockItem("Productivity", Icons.Outlined.CheckCircle, ink, paper, { com.github.gezimos.inkos.pocket.productivity.ProductivityHubActivity.start(ctx) }, null)
            // Hub opens Pocket Hub; long-press Hub (or Quick Controls › Settings) opens Pocket OS Settings.
            DockItem("Hub", Icons.Outlined.Hub, ink, paper, { com.github.gezimos.inkos.pocket.hub.PocketHubActivity.start(ctx) },
                { com.github.gezimos.inkos.pocket.settings.PocketSettingsActivity.start(ctx) })
            DockItem("Apps", Icons.Outlined.Apps, ink, paper, { com.github.gezimos.inkos.pocket.drawer.PocketDrawerActivity.start(ctx) }, null)
        }
    }

    pickFor?.let { slot -> AppPickerDialog(slot, ink, paper, onDismiss = { pickFor = null }) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockItem(
    label: String,
    icon: ImageVector,
    ink: Color,
    paper: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .border(PocketTokens.outline, ink, RoundedCornerShape(12.dp))
                .background(paper, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(28.dp))
        }
        Text(
            label,
            color = ink,
            fontSize = LocalPocketType.current.label,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
internal fun AppPickerDialog(slot: PocketDock.Slot, ink: Color, paper: Color, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember { PocketDock.launchableApps(ctx) }
    val current = remember { PocketDock.assigned(ctx, slot) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = paper,
        title = { Text("Choose app for ${slot.label}", color = ink, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(modifier = Modifier.height(360.dp)) {
                if (slot == PocketDock.Slot.SETTINGS) {
                    item {
                        PickerRow("Android settings (default)", current == null, ink) {
                            PocketDock.assign(ctx, slot, null); onDismiss()
                        }
                    }
                }
                items(apps, key = { it.component.flattenToString() }) { app ->
                    PickerRow(app.label, app.component == current, ink) {
                        PocketDock.assign(ctx, slot, app.component)
                        onDismiss()
                        Toast.makeText(ctx, "${slot.label} → ${app.label}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ink, fontWeight = FontWeight.Bold) } }
    )
}

@Composable
private fun PickerRow(label: String, selected: Boolean, ink: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (selected) "●" else "○", color = ink, fontSize = 16.sp, modifier = Modifier.padding(end = 12.dp))
        Text(label, color = ink, fontSize = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun EmptyFrame(ink: Color, title: String, body: String, action: String, onAction: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxHeight(0.92f)
            .aspectRatio(2f / 3f)
            .border(2.dp, ink, RoundedCornerShape(2.dp))
            .clickable(onClick = onAction)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(body, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Text(
                action,
                color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.border(2.dp, ink, RoundedCornerShape(6.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun HomeGrowthIndicator(ink: Color, paper: Color) {
    val ctx = LocalContext.current
    val cfg = rememberPocketConfig()
    val theme = remember(cfg) { com.github.gezimos.inkos.pocket.growth.GrowthTheme.selected(ctx) }
    val snap by com.github.gezimos.inkos.pocket.growth.GrowthCache.snapshot.collectAsState()
    val recent by PocketStore.recent.collectAsState()
    androidx.compose.runtime.LaunchedEffect(recent) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try { com.github.gezimos.inkos.pocket.growth.GrowthCache.reading(ctx) } catch (_: Throwable) {}
        }
    }
    val stage = snap.reading?.stage ?: com.github.gezimos.inkos.pocket.growth.GrowthCache.lastReadingStage(ctx)
    if (stage < 0) { Spacer(Modifier.size(1.dp)); return }
    Row(
        Modifier.clickable { com.github.gezimos.inkos.pocket.insights.PocketInsightsActivity.start(ctx) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.github.gezimos.inkos.pocket.growth.GrowthGlyph(theme, (stage / 2 + 1).coerceIn(1, 3), ink, paper, Modifier.size(20.dp))
        Text(com.github.gezimos.inkos.pocket.growth.GrowthNames.stage(theme, stage), color = ink,
            fontSize = LocalPocketType.current.caption, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
    }
}
