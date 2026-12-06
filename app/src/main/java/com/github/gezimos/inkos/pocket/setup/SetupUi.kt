package com.github.gezimos.inkos.pocket.setup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketProgress
import com.github.gezimos.inkos.pocket.PocketTokens

/** Shared building blocks for the first-run Setup and the walkthrough. Plain, high-contrast, 52dp touch targets. */

@Composable
fun SetupButton(label: String, ink: Color, paper: Color, filled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.heightIn(min = 52.dp)
            .then(if (filled) Modifier.background(ink, shape) else Modifier.border(2.dp, ink, shape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (filled) paper else ink, fontSize = LocalPocketType.current.body, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/** Header (progress, optional skip), scrolling body, pinned footer buttons. */
@Composable
fun StepFrame(
    ink: Color, paper: Color, progressLabel: String, fraction: Float, title: String,
    skipLabel: String?, onSkip: () -> Unit,
    footer: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val type = LocalPocketType.current
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(progressLabel, color = ink, fontSize = type.caption, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (skipLabel != null) Text(skipLabel, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold,
                modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onSkip).padding(start = 12.dp, top = 12.dp))
        }
        PocketProgress(fraction, ink, Modifier.fillMaxWidth().padding(bottom = 12.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(title, color = ink, fontSize = type.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            content()
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { footer() }
    }
}

@Composable
fun BodyText(text: String, ink: Color, modifier: Modifier = Modifier) =
    Text(text, color = ink, fontSize = LocalPocketType.current.body, modifier = modifier.padding(bottom = 8.dp))

@Composable
fun SmallText(text: String, ink: Color, modifier: Modifier = Modifier) =
    Text(text, color = PocketTokens.secondary(ink), fontSize = LocalPocketType.current.caption, modifier = modifier.padding(bottom = 6.dp))

/** A selectable card: outline = option, thick outline + "Selected" tag = chosen. */
@Composable
fun ChoiceCard(title: String, detail: String, selected: Boolean, ink: Color, onClick: () -> Unit) {
    val type = LocalPocketType.current
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .border(if (selected) 3.dp else 1.5.dp, ink, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (selected) Text("Selected", color = ink, fontSize = type.caption, fontWeight = FontWeight.Bold)
        }
        Text(detail, color = ink, fontSize = type.label, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Label, state text and an optional action: one row per checked item. */
@Composable
fun StatusRow(label: String, status: String, ok: Boolean?, ink: Color, detail: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    val type = LocalPocketType.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
            Text((if (ok == true) "✓ " else if (ok == false) "✗ " else "") + status, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
            detail?.let { Text(it, color = PocketTokens.secondary(ink), fontSize = type.caption) }
        }
        if (action != null) Text(action, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 10.dp).border(2.dp, ink, RoundedCornerShape(6.dp)).clickable(onClick = onAction).padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

@Composable
fun SectionLabel(text: String, ink: Color) {
    Text(text.uppercase(), color = ink, fontSize = LocalPocketType.current.caption, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
}

object Net {
    private fun caps(ctx: Context): NetworkCapabilities? = try {
        val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    } catch (_: Exception) { null }

    /** A network that actually reaches the internet. */
    fun online(ctx: Context): Boolean = caps(ctx)?.let {
        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } ?: false

    fun onWifi(ctx: Context): Boolean = caps(ctx)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ?: false
}
