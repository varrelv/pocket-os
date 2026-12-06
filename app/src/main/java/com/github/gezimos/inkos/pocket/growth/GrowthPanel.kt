package com.github.gezimos.inkos.pocket.growth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketProgress
import com.github.gezimos.inkos.pocket.PocketTokens
import java.time.format.DateTimeFormatter

/**
 * The one growth layout used by Reading (in Insights) and Focus (in the Focus app).
 * Same typography, progress and spacing in every theme; only the illustration changes.
 */
@Composable
fun GrowthPanel(g: GrowthState, theme: GrowthTheme, ink: Color, paper: Color, modifier: Modifier = Modifier) {
    val type = LocalPocketType.current
    var showAll by remember { mutableStateOf(false) }
    val unit = if (g.kind == GrowthKind.READING) "reading" else "focus"
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(GrowthNames.world(theme, g.kind).uppercase(), color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold)
        WorldOrScene(g, theme, ink, paper, Modifier.height(190.dp).padding(vertical = 6.dp))
        Text(GrowthNames.stage(theme, g.stage), color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
        if (g.stage < GrowthRules.STAGE_POINTS.size - 1) {
            PocketProgress(g.stageProgress, ink, Modifier.fillMaxWidth(0.7f).padding(top = 8.dp))
            Text(
                if (g.isEmpty) (if (g.kind == GrowthKind.READING) "Read in KOReader to plant the first seed." else "Complete a focus session to begin.")
                else "${g.pointsToNext} growth points to ${GrowthNames.stage(theme, g.stage + 1).lowercase()}",
                color = PocketTokens.secondary(ink), fontSize = type.caption, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp)
            )
        } else Text("Fully grown. Keep going: new details still unlock.", color = PocketTokens.secondary(ink), fontSize = type.caption)

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            Figure(hm(g.totalMinutes), "total $unit", ink, Modifier.weight(1f))
            if (g.kind == GrowthKind.FOCUS) Figure("${g.totalSessions}", "sessions", ink, Modifier.weight(1f))
            Figure("${g.activeDays}", "active days", ink, Modifier.weight(1f))
            Figure("${g.activeLast28}/28", "recent days", ink, Modifier.weight(1f))
        }

        // Weekly history: 8 thin bars (growth points per week).
        Spacer(Modifier.height(14.dp))
        val maxW = (g.weeklyPoints.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
        Row(Modifier.fillMaxWidth(0.86f).height(48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            g.weeklyPoints.forEach { (_, pts) ->
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    if (pts > 0) Box(Modifier.fillMaxWidth().fillMaxHeight((pts.toFloat() / maxW).coerceAtLeast(0.08f)).background(ink, RoundedCornerShape(2.dp)))
                    else Box(Modifier.fillMaxWidth().height(1.dp).background(PocketTokens.divider(ink)))
                }
            }
        }
        Text("Growth per week, last 8 weeks", color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(top = 4.dp))

        // Milestones and collection.
        Spacer(Modifier.height(16.dp))
        g.nextMilestone?.let { m ->
            Box(Modifier.fillMaxWidth().border(PocketTokens.hairline, ink, RoundedCornerShape(PocketTokens.radius)).padding(12.dp)) {
                Column {
                    Text("Next milestone", color = PocketTokens.secondary(ink), fontSize = type.caption, fontWeight = FontWeight.Bold)
                    Text(m.title, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
                    Text("Adds ${GrowthNames.reward(theme, g.unlocked)} to your world.", color = PocketTokens.secondary(ink), fontSize = type.caption)
                }
            }
        }
        val got = g.milestones.filter { it.achievedOn != null }
        if (got.isNotEmpty()) {
            Text("Collection · ${got.size} of ${g.milestones.size}", color = ink, fontSize = type.label, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp))
            val f = DateTimeFormatter.ofPattern("d MMM yyyy")
            (if (showAll) got else got.takeLast(3).reversed()).forEach { m ->
                val idx = g.milestones.indexOf(m)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(GrowthNames.reward(theme, idx).replaceFirstChar { it.uppercase() }, color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold)
                        Text(m.title, color = PocketTokens.secondary(ink), fontSize = type.caption)
                    }
                    Text(m.achievedOn!!.format(f), color = PocketTokens.secondary(ink), fontSize = type.caption)
                }
            }
            if (got.size > 3) Text(if (showAll) "Show less" else "Show all ${got.size}", color = ink, fontSize = type.label, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { showAll = !showAll }.padding(vertical = 10.dp))
        }
    }
}

@Composable
private fun Figure(value: String, label: String, ink: Color, modifier: Modifier) {
    val type = LocalPocketType.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(value, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
        Text(label, color = PocketTokens.secondary(ink), fontSize = type.caption, textAlign = TextAlign.Center)
    }
}

fun hm(minutes: Int): String = when {
    minutes < 60 -> "${minutes}m"
    else -> "${minutes / 60}h ${minutes % 60}m"
}

/** Compact growth identity: illustration, stage, progress bar and points to the next stage. */
@Composable
fun GrowthHeader(g: GrowthState, theme: GrowthTheme, ink: Color, paper: Color, sceneHeight: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val type = LocalPocketType.current
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        WorldOrScene(g, theme, ink, paper, Modifier.height(sceneHeight))
        Text(GrowthNames.stage(theme, g.stage), color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp))
        if (g.stage < GrowthRules.STAGE_POINTS.size - 1) {
            PocketProgress(g.stageProgress, ink, Modifier.fillMaxWidth(0.62f).padding(top = 6.dp))
            Text("${g.pointsToNext} growth points to ${GrowthNames.stage(theme, g.stage + 1).lowercase()}",
                color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(top = 3.dp))
        } else Text("Fully grown", color = PocketTokens.secondary(ink), fontSize = type.caption)
    }
}

/** Weekly growth bars (last 8 weeks). */
@Composable
fun WeeklyBars(g: GrowthState, ink: Color, modifier: Modifier = Modifier) {
    val maxW = (g.weeklyPoints.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
    Row(modifier.height(36.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        g.weeklyPoints.forEach { (_, pts) ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                if (pts > 0) Box(Modifier.fillMaxWidth().fillMaxHeight((pts.toFloat() / maxW).coerceAtLeast(0.08f)).background(ink, RoundedCornerShape(2.dp)))
                else Box(Modifier.fillMaxWidth().height(1.dp).background(PocketTokens.divider(ink)))
            }
        }
    }
}

/** The shared Growth world when the sprite set is bundled; otherwise the per-activity line-art scene. */
@Composable
fun WorldOrScene(g: GrowthState, theme: GrowthTheme, ink: Color, paper: Color, modifier: Modifier) {
    val live = rememberLiveWorld()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sprites = remember { WorldRenderer.available(ctx) }
    if (sprites && live != null) WorldImage(live.world, ink, paper, modifier)
    else GrowthScene(theme, g.kind, g.stage, g.unlocked, ink, paper, modifier.fillMaxWidth())
}
