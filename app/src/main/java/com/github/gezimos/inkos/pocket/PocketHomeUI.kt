package com.github.gezimos.inkos.pocket

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.data.RecentBook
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
    val pickKoreader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) PocketStore.setKoreaderFolder(ctx, uri)
    }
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End
        ) {
            BatteryIndicator(state.batteryText, state.isCharging, ink, paper)
        }

        // Recent books from KOReader history (Data Hub), or an actionable empty state
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                recent.isNotEmpty() -> RecentCarousel(recent, ink, paper)
                hub.koreaderState == SourceState.CONNECTED -> EmptyFrame(
                    ink, "No recent books yet.", "Open a book in your reader and it will appear here.",
                    action = "Open reader", onAction = { launch(PocketDock.Slot.READER) }
                )
                hub.koreaderState == SourceState.NOT_FOUND -> EmptyFrame(
                    ink, "Reading history not found.", "Choose the koreader folder itself (it holds history.lua).",
                    action = "Choose KOReader folder", onAction = { pickKoreader.launch(null) }
                )
                hub.koreaderState == SourceState.PERMISSION_REQUIRED -> EmptyFrame(
                    ink, "Access to KOReader was lost.", "Choose the koreader folder again to show recent books.",
                    action = "Choose KOReader folder", onAction = { pickKoreader.launch(null) }
                )
                else -> EmptyFrame(
                    ink, "Show your recent books here.", "Pocket OS reads KOReader's history. Choose the koreader folder once.",
                    action = "Choose KOReader folder", onAction = { pickKoreader.launch(null) }
                )
            }
        }

        // Clock + date
        Text(
            text = state.clockText + if (!state.is24Hour && state.amPmText.isNotBlank()) " ${state.amPmText}" else "",
            color = ink,
            fontSize = 60.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = state.dateText,
            color = ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 18.dp)
        )

        // Dock: Reader, Transfer, Files, Settings
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            DockItem(PocketDock.Slot.READER, Icons.Outlined.MenuBook, ink, paper, { launch(it) }, { pickFor = it })
            DockItem(PocketDock.Slot.TRANSFER, Icons.Outlined.SwapHoriz, ink, paper, { launch(it) }, { pickFor = it })
            DockItem(PocketDock.Slot.FILES, Icons.Outlined.Folder, ink, paper, { launch(it) }, { pickFor = it })
            DockItem(PocketDock.Slot.SETTINGS, Icons.Outlined.Settings, ink, paper, { launch(it) }, { pickFor = it })
        }
    }

    pickFor?.let { slot -> AppPickerDialog(slot, ink, paper, onDismiss = { pickFor = null }) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockItem(
    slot: PocketDock.Slot,
    icon: ImageVector,
    ink: Color,
    paper: Color,
    onClick: (PocketDock.Slot) -> Unit,
    onLongClick: (PocketDock.Slot) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onClick(slot) },
                onLongClick = { onLongClick(slot) }
            )
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .border(2.dp, ink, RoundedCornerShape(12.dp))
                .background(paper, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = slot.label, tint = ink, modifier = Modifier.size(30.dp))
        }
        Text(
            slot.label,
            color = ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun AppPickerDialog(slot: PocketDock.Slot, ink: Color, paper: Color, onDismiss: () -> Unit) {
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

/**
 * Recent-books carousel without animation (E-Ink): the selected cover sits in the centre,
 * neighbours peek in at the edges. Tap a neighbour to bring it to the centre, tap the centre to open.
 * Horizontal swipes stay free for Home navigation (swipe left = My Library).
 */
@Composable
private fun RecentCarousel(recent: List<RecentBook>, ink: Color, paper: Color) {
    val ctx = LocalContext.current
    var sel by remember { mutableIntStateOf(0) }
    if (sel > recent.lastIndex) sel = 0
    val current = recent[sel]
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
            contentAlignment = Alignment.Center
        ) {
            val h = maxHeight * 0.96f
            val w = minOf(h * (2f / 3f), maxWidth * 0.58f)
            val ch = w * 1.5f
            val nw = w * 0.72f
            val shift = w / 2 + nw / 2 + 14.dp
            if (sel > 0) {
                val b = recent[sel - 1]
                BookCover(
                    b.book?.coverFile, b.displayTitle, ink, paper,
                    modifier = Modifier.offset(x = -shift).width(nw).aspectRatio(2f / 3f)
                        .clickable { sel -= 1 },
                    titleSize = 12.sp
                )
            }
            if (sel < recent.lastIndex) {
                val b = recent[sel + 1]
                BookCover(
                    b.book?.coverFile, b.displayTitle, ink, paper,
                    modifier = Modifier.offset(x = shift).width(nw).aspectRatio(2f / 3f)
                        .clickable { sel += 1 },
                    titleSize = 12.sp
                )
            }
            BookCover(
                current.book?.coverFile, current.displayTitle, ink, paper,
                modifier = Modifier.width(w).height(ch).clickable { PocketBooks.open(ctx, current) },
                border = 3.dp,
                titleSize = 18.sp
            )
        }
        Text(
            current.displayTitle,
            color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp)
        )
        val sub = listOfNotNull(current.author, if (recent.size > 1) "${sel + 1} of ${recent.size}" else null)
            .joinToString("  ·  ")
        if (sub.isNotEmpty()) {
            Text(
                sub,
                color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
            )
        }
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
