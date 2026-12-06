package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** Pocket Hub connection screen. The server runs only while this screen is in use (see [PocketHub]). */
class PocketHubActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, PocketHubActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubAuth.init(this)
        setContent { InkOSTheme { ProvidePocketType { HubScreen(Theme.colors.text, Theme.colors.background) { finish() } } } }
    }

    /** Opening the screen starts a fresh session. */
    override fun onStart() {
        super.onStart()
        PocketHub.screenBack()
        PocketHub.start(this)
    }

    /** Leaving the screen ends the session after a few seconds' grace (rotation, accidental Back). */
    override fun onStop() {
        PocketHub.screenLeft(this)
        super.onStop()
    }
}

fun qrImage(text: String): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
    for (y in 0 until m.height) for (x in 0 until m.width) bmp.setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return bmp.asImageBitmap()
}

/** Full-width 56dp button: filled for the main action, outlined otherwise. Plain high-contrast monochrome. */
@Composable
private fun HubButton(label: String, ink: Color, paper: Color, filled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.heightIn(min = 52.dp).then(if (filled) Modifier.background(ink, shape) else Modifier.border(2.dp, ink, shape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (filled) paper else ink, fontSize = LocalPocketType.current.body, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HubScreen(ink: Color, paper: Color, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val hub by PocketHub.state.collectAsState()
    val pairing by HubAuth.pairing.collectAsState()
    val sessions by HubAuth.sessions.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // One tick every 30 s, only while this screen is visible and the server runs (for the code countdown).
    LaunchedEffect(hub.running) { while (hub.running) { now = System.currentTimeMillis(); delay(30_000) } }
    // An expired pairing code is replaced while this screen is open. A used or burned one is not: press "New code".
    LaunchedEffect(now, hub.running) {
        if (hub.running && pairing?.let { it.expiresAt <= now } == true) HubAuth.newPairing()
    }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Pocket Hub", ink, onClose) {
            Text(when (hub.serverStatus) { "running" -> if (hub.clientSeen) "Connected" else "Ready"; "starting" -> "Starting"; else -> "Off" },
                color = ink, fontSize = type.label, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = PocketTokens.screenPad).padding(bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (hub.running) {
                val p = pairing?.takeIf { it.expiresAt > now }
                Spacer(Modifier.height(6.dp))
                // The QR carries the address and, while a code is valid, the one-time pairing secret: scanning it pairs the browser.
                val payload = hub.url?.let { if (p != null) "$it/#pair=${p.secret}" else "$it/" }
                val qr = remember(payload) { payload?.let { qrImage(it) } }
                qr?.let {
                    Box(Modifier.size(212.dp).border(2.dp, ink).background(Color.White).padding(6.dp), contentAlignment = Alignment.Center) {
                        Image(it, "Pocket Hub QR code", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
                    }
                }
                Text(if (p != null) "Scan with the iPhone camera" else "Open the address below in Safari",
                    color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(top = 8.dp))
                Text(hub.address ?: "", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                Text("Same Wi-Fi as this S4", color = PocketTokens.secondary(ink), fontSize = type.caption)

                Spacer(Modifier.height(14.dp)); PocketDivider(ink); Spacer(Modifier.height(10.dp))
                if (p != null) {
                    Text("PAIRING CODE", color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text(p.code.chunked(3).joinToString(" "), color = ink, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    val mins = ((p.expiresAt - now) / 60_000L + 1).coerceAtLeast(1)
                    Text("Valid for $mins min · for a new browser", color = PocketTokens.secondary(ink), fontSize = type.caption)
                } else {
                    Text(if (hub.clientSeen) "Browser connected" else if (sessions.isNotEmpty()) "Paired browsers can open the address now" else "No pairing code",
                        color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("Press New code to pair another browser", color = PocketTokens.secondary(ink), fontSize = type.caption)
                }
                hub.uploads.values.firstOrNull()?.let { u ->
                    Text("Receiving ${u.name} · ${u.received * 100 / u.total.coerceAtLeast(1)}%", color = ink, fontSize = type.label, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                }

                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${sessions.size} paired " + if (sessions.size == 1) "browser" else "browsers", color = ink, fontSize = type.body, fontWeight = FontWeight.Bold)
                        Text("Pocket Hub closes when you leave this screen or the browser goes quiet.", color = PocketTokens.secondary(ink), fontSize = type.caption)
                    }
                    if (sessions.isNotEmpty()) PocketButton("Revoke all", ink) { HubAuth.revokeAll(ctx) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubButton("New code", ink, paper, false, Modifier.weight(1f)) { HubAuth.newPairing() }
                    HubButton("Stop", ink, paper, true, Modifier.weight(1f)) { PocketHub.stop(ctx) }
                }
            } else {
                Spacer(Modifier.weight(1f))
                Text(if (hub.starting) "Starting…" else "Pocket Hub is off", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(hub.error ?: "The server runs only while this screen is open, to save battery.",
                    color = PocketTokens.secondary(ink), fontSize = type.body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(20.dp))
                if (!hub.starting) HubButton("Start", ink, paper, true, Modifier.fillMaxWidth()) { PocketHub.start(ctx) }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${sessions.size} paired " + if (sessions.size == 1) "browser" else "browsers", color = ink, fontSize = type.body, modifier = Modifier.weight(1f))
                    if (sessions.isNotEmpty()) PocketButton("Revoke all", ink) { HubAuth.revokeAll(ctx) }
                }
            }
        }
    }
}
