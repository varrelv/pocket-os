package com.github.gezimos.inkos.pocket.quick

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.rememberPocketConfig
import com.github.gezimos.inkos.pocket.toast
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pocket OS Quick Controls + To-Do (swipe down on Home).
 *
 * Android 11 does not let a launcher replace or add to the system notification shade without privileged
 * access, so this is a Pocket OS screen, not the native shade. It keeps the native shade one tap away
 * ("System") for controls only the device offers there (acceleration, colour temperature, notifications).
 */
class PocketQuickActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, PocketQuickActivity::class.java))
    }

    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PocketTodo.load(this)
        setContent {
            InkOSTheme { ProvidePocketType { QuickScreen(Theme.colors.text, Theme.colors.background, tick.intValue) { finish() } } }
        }
    }

    override fun onResume() {
        super.onResume()
        tick.intValue += 1
    }
}

@Composable
private fun QuickScreen(ink: Color, paper: Color, tick: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val cfg = rememberPocketConfig()
    var refresh by remember { mutableIntStateOf(0) }
    val wifiOn = remember(tick, refresh) { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true }
    val btOn = remember(tick, refresh) { bluetoothOn() }
    val battery = remember(tick) { battery(ctx) }
    val expanded = cfg.quickExpanded
    val todos by PocketTodo.items.collectAsState()
    var editing by remember { mutableStateOf<TodoItem?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = { if (total < -140f) onClose() }) { _, dy -> total += dy }
            }
            .padding(horizontal = 16.dp)
    ) {
        // Date and battery
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()), color = ink, fontSize = type.body,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(battery, color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold)
        }
        // Compact controls
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(Icons.Outlined.Wifi, "Wi-Fi", if (wifiOn) "On" else "Off", wifiOn, ink, paper, Modifier.weight(1f)) {
                // Android 10+ apps cannot switch Wi-Fi directly; open the system Wi-Fi panel.
                open(ctx, if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS))
            }
            Tile(Icons.Outlined.Bluetooth, "Bluetooth", if (btOn) "On" else "Off", btOn, ink, paper, Modifier.weight(1f)) {
                if (!toggleBluetooth()) open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                refresh++
            }
            Tile(Icons.Outlined.Tune, "System", "Quick Settings", false, ink, paper, Modifier.weight(1f)) {
                // The native shade holds Acceleration, colour temperature and notifications.
                try { com.github.gezimos.inkos.helper.initActionService(ctx)?.openQuickSettings() } catch (_: Exception) {}
            }
        }
        // Collapsible sliders
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { PocketPrefs.put(ctx, "quick_expanded", !expanded) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Light", color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (expanded) "Hide ▴" else "Show ▾", color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
        }
        if (expanded) {
            BrightnessRow(ink, tick)
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable {
                try { com.github.gezimos.inkos.helper.initActionService(ctx)?.openQuickSettings() } catch (_: Exception) {}
            }, verticalAlignment = Alignment.CenterVertically) {
                Text("Colour temperature", color = ink, fontSize = type.body, modifier = Modifier.weight(1f))
                Text("System ›", color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(ink.copy(alpha = 0.25f)))

        // To-Do: plain checklist rows, then the lighter "Add To-Do List" row.
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            todos.forEach { t ->
                TodoRow(t.text, done = t.done, add = false, ink = ink, onCircle = { PocketTodo.toggle(ctx, t.id) }, onText = { editing = t })
            }
            TodoRow("Add To-Do List", done = false, add = true, ink = ink, onCircle = { adding = true }, onText = { adding = true })
        }
    }

    if (adding) TodoDialog(null, ink, paper, onDismiss = { adding = false }) { text -> PocketTodo.add(ctx, text); adding = false }
    editing?.let { t ->
        TodoDialog(t, ink, paper, onDismiss = { editing = null }) { text -> PocketTodo.update(ctx, t.id, text); editing = null }
    }
}

@Composable
private fun Tile(icon: ImageVector, label: String, state: String, on: Boolean, ink: Color, paper: Color, modifier: Modifier, onClick: () -> Unit) {
    val type = LocalPocketType.current
    Column(
        modifier.heightIn(min = 64.dp)
            .background(if (on) ink else paper, RoundedCornerShape(12.dp))
            .border(2.dp, ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (on) paper else ink, modifier = Modifier.size(22.dp))
        Text(label, color = if (on) paper else ink, fontSize = type.caption, fontWeight = FontWeight.Bold)
        Text(state, color = if (on) paper else ink, fontSize = type.caption)
    }
}

@Composable
private fun TodoRow(text: String, done: Boolean, add: Boolean, ink: Color, onCircle: () -> Unit, onText: () -> Unit) {
    val type = LocalPocketType.current
    val tone = if (add) ink.copy(alpha = 0.45f) else ink
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clickable(onClick = onCircle), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(20.dp)) {
                val st = 1.8.dp.toPx()
                drawCircle(tone, radius = size.minDimension / 2 - st / 2, style = Stroke(st))
                if (done) drawCircle(tone, radius = size.minDimension / 2 - st * 2.2f)
                if (add) {
                    val c = size.width / 2; val r = size.width * 0.24f
                    drawLine(tone, Offset(c - r, c), Offset(c + r, c), st)
                    drawLine(tone, Offset(c, c - r), Offset(c, c + r), st)
                }
            }
        }
        Text(
            text, color = tone, fontSize = type.body, fontWeight = if (add) FontWeight.Medium else FontWeight.SemiBold,
            textDecoration = if (done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f).clickable(onClick = onText).padding(vertical = 10.dp)
        )
    }
}

@Composable
private fun TodoDialog(item: TodoItem?, ink: Color, paper: Color, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(item?.text ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = paper,
        title = { Text(if (item == null) "New task" else "Edit task", color = ink, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = false, maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ink, unfocusedTextColor = ink,
                        focusedBorderColor = ink, unfocusedBorderColor = ink, cursorColor = ink),
                    modifier = Modifier.fillMaxWidth()
                )
                if (item != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PocketButton("Up", ink) { PocketTodo.move(ctx, item.id, -1) }
                        PocketButton("Down", ink) { PocketTodo.move(ctx, item.id, 1) }
                        PocketButton("Delete", ink) { PocketTodo.delete(ctx, item.id); onDismiss() }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save", color = ink, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ink) } }
    )
}

@Composable
private fun BrightnessRow(ink: Color, tick: Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    var rev by remember { mutableIntStateOf(0) }
    val can = remember(tick, rev) { Settings.System.canWrite(ctx) }
    val level = remember(tick, rev) { try { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { -1 } }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Front light", color = ink, fontSize = type.body, modifier = Modifier.weight(1f))
        if (!can) {
            PocketButton("Allow", ink) { open(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
        } else {
            PocketButton("–", ink) { setBrightness(ctx, level - 26); rev++ }
            Text(if (level >= 0) "${level * 100 / 255}%" else "–", color = ink, fontSize = type.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            PocketButton("+", ink) { setBrightness(ctx, level + 26); rev++ }
        }
    }
}

private fun setBrightness(ctx: Context, v: Int) {
    try {
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v.coerceIn(1, 255))
    } catch (_: Exception) {
        toast(ctx, "Brightness could not be changed on this device.")
    }
}

@SuppressLint("MissingPermission")
private fun bluetoothOn(): Boolean = try { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true } catch (_: Exception) { false }

/** Android 11 (API 30) still lets apps with BLUETOOTH_ADMIN switch Bluetooth; newer versions need the panel. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun toggleBluetooth(): Boolean = try {
    if (Build.VERSION.SDK_INT > 30) false else {
        val a = BluetoothAdapter.getDefaultAdapter()
        if (a == null) false else if (a.isEnabled) a.disable() else a.enable()
    }
} catch (_: Exception) { false }

private fun battery(ctx: Context): String {
    val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return ""
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    if (level < 0) return ""
    return "${level * 100 / scale}%" + if (st == BatteryManager.BATTERY_STATUS_CHARGING) " · charging" else ""
}

private fun open(ctx: Context, i: Intent) {
    try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast(ctx, "This screen isn't available on this device.") }
}
