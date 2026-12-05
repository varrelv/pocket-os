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
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.github.gezimos.inkos.ui.compose.HomeUiRenderState

/**
 * Pocket OS Reader Edition Home (sprint 1).
 * Three parts, per the Pocket OS design: recent-book area, clock + date, four fixed shortcuts.
 * Recent books need the Data Hub (later sprint), so the book area shows an honest empty state
 * that opens the Reader shortcut. Monochrome, no animation, large targets.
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
        // Status: battery only (no duplicate clock, no divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.End
        ) {
            if (state.batteryText.isNotBlank()) {
                Text(
                    text = state.batteryText.removeSuffix("%") + if (state.isCharging) "+" else "",
                    color = ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .border(2.dp, ink, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }

        // Recent-book area (empty state until the Data Hub supplies KOReader history)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight(0.92f)
                    .aspectRatio(2f / 3f)
                    .border(2.dp, ink, RoundedCornerShape(2.dp))
                    .clickable { launch(PocketDock.Slot.READER) }
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "No recent books yet.",
                        color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Tap to open your reader.",
                        color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center
                    )
                }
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
