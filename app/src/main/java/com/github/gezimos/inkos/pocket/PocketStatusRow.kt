package com.github.gezimos.inkos.pocket

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Date

/**
 * Pocket status row: Wi-Fi left, clock centre, battery right. Values come from Android itself
 * (connectivity, battery broadcast, system time and 12/24-hour setting); nothing is estimated.
 * Used where the screen hides Android's own status bar to get this layout (the App Drawer).
 */
@Composable
fun PocketStatusRow(ink: Color, paper: Color, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L + 50); now = System.currentTimeMillis() }
    }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { tick++ } }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        }
        try { ctx.registerReceiver(r, f) } catch (_: Exception) {}
        onDispose { try { ctx.unregisterReceiver(r) } catch (_: Exception) {} }
    }
    val wifi = remember(tick) { wifiConnected(ctx) }
    val battery = remember(tick) { batteryLevel(ctx) }
    Box(modifier.fillMaxWidth().height(28.dp).padding(horizontal = 12.dp)) {
        Icon(if (wifi) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, contentDescription = if (wifi) "Wi-Fi connected" else "Wi-Fi off",
            tint = ink, modifier = Modifier.align(Alignment.CenterStart).size(18.dp))
        Text(DateFormat.getTimeFormat(ctx).format(Date(now)), color = ink, fontSize = LocalPocketType.current.label,
            fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        Box(Modifier.align(Alignment.CenterEnd)) {
            if (battery.first >= 0) BatteryIndicator("${battery.first}", battery.second, ink, paper)
        }
    }
}

private fun wifiConnected(ctx: Context): Boolean = try {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
} catch (_: Exception) { false }

private fun batteryLevel(ctx: Context): Pair<Int, Boolean> {
    val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1 to false
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return (if (level < 0) -1 else level * 100 / scale) to (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
}
