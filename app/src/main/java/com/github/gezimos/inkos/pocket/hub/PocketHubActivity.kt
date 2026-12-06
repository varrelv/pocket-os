package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketDivider
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay

/** Pocket Hub connection screen: start/stop, address, pairing QR + code, paired browsers. One viewport. */
class PocketHubActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, PocketHubActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubAuth.init(this)
        setContent { InkOSTheme { ProvidePocketType { HubScreen(Theme.colors.text, Theme.colors.background) { finish() } } } }
    }
}

fun qrImage(text: String): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
    for (y in 0 until m.height) for (x in 0 until m.width) bmp.setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return bmp.asImageBitmap()
}

@Composable
private fun HubScreen(ink: Color, paper: Color, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val hub by PocketHub.state.collectAsState()
    val pairing by HubAuth.pairing.collectAsState()
    val sessions by HubAuth.sessions.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var qrByIp by remember { mutableStateOf(PocketPrefs.bool(ctx, "hub_qr_ip", false)) }
    LaunchedEffect(pairing) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    // An expired pairing code is replaced while this screen is open. A used or burned one is not: press "New code".
    LaunchedEffect(now, hub.running) {
        if (hub.running && pairing?.let { it.expiresAt <= now } == true) HubAuth.newPairing()
        if (hub.running && pairing == null && sessions.isEmpty()) HubAuth.newPairing()
    }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Pocket Hub", ink, onClose) {
            Text(when (hub.serverStatus) { "running" -> "On"; "starting" -> "Starting"; "recovering" -> "Waiting"; else -> "Off" },
                color = ink, fontSize = type.label, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = PocketTokens.screenPad, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
            if (hub.running) {
                val stable = hub.stableUrl ?: ""
                val direct = hub.url ?: ""
                val target = if (qrByIp) direct else stable
                // The QR is only the address: it never changes while Pocket Hub is on (and the IP stays the same, for the IP variant).
                Text(target.removePrefix("http://"), color = ink, fontSize = type.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                val qr = remember(target) { qrImage("$target/") }
                Box(Modifier.size(176.dp).background(Color.White), contentAlignment = Alignment.Center) {
                    Image(qr, "Pocket Hub address QR code", Modifier.size(168.dp), filterQuality = FilterQuality.None)
                }
                Text(if (qrByIp) "This QR uses the IP address. It changes if the S4 gets a new IP." else "Stable address. The QR stays the same while Pocket Hub is on.",
                    color = PocketTokens.secondary(ink), fontSize = type.caption, textAlign = TextAlign.Center)
                Text("If the name does not open: ${direct.removePrefix("http://")}  ·  port ${hub.port}" + if (!hub.mdns) "  ·  name not advertised" else "",
                    color = ink, fontSize = type.label, textAlign = TextAlign.Center)
                val p = pairing?.takeIf { it.expiresAt > now }
                if (p != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(p.code.chunked(3).joinToString(" "), color = ink, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        val mins = ((p.expiresAt - now) / 60_000L + 1).coerceAtLeast(1)
                        Text("Code for a new browser · $mins min", color = PocketTokens.secondary(ink), fontSize = type.caption)
                    }
                } else {
                    Text(if (sessions.isNotEmpty()) "Paired · no code needed to return" else "No pairing code", color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
                }
                hub.uploads.values.firstOrNull()?.let { u ->
                    Text("Receiving ${u.name} · ${u.received * 100 / u.total.coerceAtLeast(1)}%", color = ink, fontSize = type.label, maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PocketButton("New code", ink) { HubAuth.newPairing() }
                    PocketButton(if (qrByIp) "QR: IP" else "QR: name", ink) { qrByIp = !qrByIp; PocketPrefs.put(ctx, "hub_qr_ip", qrByIp) }
                    PocketButton("Stop", ink) { PocketHub.stop(ctx) }
                }
            } else if (hub.enabled) {
                Text(if (hub.starting) "Starting…" else "Waiting for Wi-Fi", color = ink, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(hub.error ?: "Pocket Hub is on and returns by itself, on the same address, when the S4 is back on Wi-Fi. Paired browsers stay paired.",
                    color = ink, fontSize = type.label, textAlign = TextAlign.Center)
                PocketButton("Stop", ink) { PocketHub.stop(ctx) }
            } else {
                Text("Off", color = ink, fontSize = 48.sp, fontWeight = FontWeight.Bold)
                hub.error?.let { Text(it, color = ink, fontSize = type.label, textAlign = TextAlign.Center) }
                PocketButton("Start", ink) { PocketHub.start(ctx) }
            }
            Column(Modifier.fillMaxWidth()) {
                PocketDivider(ink)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${sessions.size} paired " + (if (sessions.size == 1) "browser" else "browsers") + (if (sessions.isNotEmpty()) " · stays paired for ${HubAuth.SESSION_TTL_MS / 86_400_000L} days of use" else ""), color = ink, fontSize = type.body,
                        modifier = Modifier.weight(1f))
                    if (sessions.isNotEmpty()) PocketButton("Revoke all", ink) { HubAuth.revokeAll(ctx) }
                }
            }
        }
    }
}
