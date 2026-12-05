package com.github.gezimos.inkos.pocket

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Pocket OS design tokens: one source for line weights, radii and spacing on every screen.
 * Hierarchy comes from type weight and spacing; lines stay thin but never fainter than the
 * panel can show (E-Ink drops anything under ~1px or ~25% grey).
 */
object PocketTokens {
    val hairline = 1.dp            // separators, cover outlines
    val outline = 1.5.dp           // cards, tiles, inputs
    val radius = 10.dp             // cards, tiles
    val coverRadius = 2.dp
    val screenPad = 18.dp
    val rowMin = 52.dp
    /** Cover outline: visible on white covers, quiet on dark ones. */
    fun coverLine(ink: Color) = ink.copy(alpha = 0.5f)
    fun divider(ink: Color) = ink.copy(alpha = 0.3f)
    fun secondary(ink: Color) = ink.copy(alpha = 0.72f)
}

/** Screen header used by every Pocket app: back arrow, title, optional trailing actions. */
@Composable
fun PocketTopBar(title: String, ink: Color, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        PocketIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", ink, onBack)
        Text(title, color = ink, fontSize = LocalPocketType.current.title, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun PocketDivider(ink: Color, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(PocketTokens.hairline).background(PocketTokens.divider(ink)))

/** Outlined surface (thin line, soft corners) for grouped content. */
@Composable
fun PocketCard(ink: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        modifier
            .border(PocketTokens.outline, ink, RoundedCornerShape(PocketTokens.radius))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp)
    ) { content() }
}

/** Round check control shared by Checklist and the dashboard. */
@Composable
fun CheckCircle(done: Boolean, ink: Color, add: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(22.dp)) {
            val st = 1.8.dp.toPx()
            drawCircle(ink, radius = size.minDimension / 2 - st / 2, style = Stroke(st))
            if (done) {
                drawCircle(ink, radius = size.minDimension / 2 - st / 2)
                val s = size.width
                val mark = if (ink.luminance() > 0.5f) Color.Black else Color.White
                drawLine(mark, Offset(s * 0.28f, s * 0.52f), Offset(s * 0.44f, s * 0.68f), st)
                drawLine(mark, Offset(s * 0.44f, s * 0.68f), Offset(s * 0.74f, s * 0.34f), st)
            }
            if (add) {
                val c = size.width / 2; val r = size.width * 0.24f
                drawLine(ink, Offset(c - r, c), Offset(c + r, c), st)
                drawLine(ink, Offset(c, c - r), Offset(c, c + r), st)
            }
        }
    }
}

/** One checklist row: circle + text. Done tasks are struck through and quieter. */
@Composable
fun TaskRow(text: String, done: Boolean, ink: Color, onToggle: () -> Unit, onOpen: () -> Unit) {
    val type = LocalPocketType.current
    val tone = if (done) PocketTokens.secondary(ink) else ink
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        CheckCircle(done, tone, onClick = onToggle)
        Text(text, color = tone, fontSize = type.body, fontWeight = if (done) FontWeight.Normal else FontWeight.SemiBold,
            textDecoration = if (done) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 10.dp))
    }
}

/** The lighter "add" row that always sits last in a list. */
@Composable
fun AddRow(label: String, ink: Color, onClick: () -> Unit) {
    val tone = ink.copy(alpha = 0.55f)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        CheckCircle(false, tone, add = true, onClick = onClick)
        Text(label, color = tone, fontSize = LocalPocketType.current.body, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun EmptyState(title: String, body: String, ink: Color, action: String? = null, onAction: () -> Unit = {}) {
    val type = LocalPocketType.current
    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
        Text(body, color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp))
        if (action != null) { Spacer(Modifier.height(16.dp)); PocketButton(action, ink, onClick = onAction) }
    }
}

/** Single text input dialog (new list, rename, new folder, task text). Extra actions go in [extra]. */
@Composable
fun TextInputDialog(
    title: String, initial: String, ink: Color, paper: Color,
    confirm: String = "Save", singleLine: Boolean = true,
    onDismiss: () -> Unit, extra: @Composable () -> Unit = {}, onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = paper,
        title = { Text(title, color = ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = singleLine, maxLines = if (singleLine) 1 else 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ink, unfocusedTextColor = ink,
                        focusedBorderColor = ink, unfocusedBorderColor = ink, cursorColor = ink),
                    modifier = Modifier.fillMaxWidth()
                )
                extra()
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirm, color = ink, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = ink) } }
    )
}

/** Thin progress bar (outline + fill), used by growth and focus. */
@Composable
fun PocketProgress(fraction: Float, ink: Color, modifier: Modifier = Modifier) {
    Box(modifier.height(10.dp).border(PocketTokens.outline, ink, RoundedCornerShape(5.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(10.dp).background(ink, RoundedCornerShape(5.dp)))
    }
}
