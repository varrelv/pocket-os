package com.github.gezimos.inkos.pocket.productivity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketCard
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.db.ChecklistRepo
import com.github.gezimos.inkos.pocket.db.FocusSessions
import com.github.gezimos.inkos.pocket.db.NotesRepo
import com.github.gezimos.inkos.pocket.focus.FocusActivity
import com.github.gezimos.inkos.pocket.focus.FocusPhase
import com.github.gezimos.inkos.pocket.focus.FocusTimer
import com.github.gezimos.inkos.pocket.focus.minutesLabel
import com.github.gezimos.inkos.pocket.focus.rememberFocusRemaining
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Productivity: the Growth world on top, the four existing shortcuts (Checklist, Notes, Focus, Reading Stats) in one row below. */
class ProductivityHubActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, ProductivityHubActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FocusTimer.load(this)
        setContent { InkOSTheme { ProvidePocketType { HubScreen(Theme.colors.text, Theme.colors.background, tick.intValue) { finish() } } } }
    }

    override fun onResume() { super.onResume(); FocusTimer.load(this); tick.intValue += 1 }
}

@Composable
private fun HubScreen(ink: Color, paper: Color, tick: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val cRev by ChecklistRepo.rev.collectAsState()
    val sRev by FocusSessions.rev.collectAsState()
    val focus by FocusTimer.state.collectAsState()
    val remaining = rememberFocusRemaining()
    val open = remember(cRev, tick) { ChecklistRepo.openCount(ctx) }
    val live = com.github.gezimos.inkos.pocket.growth.rememberLiveWorld(tick + sRev)
    val recapRev by com.github.gezimos.inkos.pocket.growth.RecapStore.rev.collectAsState()
    var lastRecap by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(tick, recapRev) {
        lastRecap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.github.gezimos.inkos.pocket.growth.RecapStore.ensure(ctx) }
            val last = com.github.gezimos.inkos.pocket.growth.RecapWeeks.lastComplete(LocalDate.now()).toString()
            last.takeIf { com.github.gezimos.inkos.pocket.growth.RecapStore.get(ctx, LocalDate.parse(it)) != null &&
                com.github.gezimos.inkos.pocket.PocketPrefs.str(ctx, "recap_seen", "") != it }
        }
    }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Productivity", ink, onClose)
        // Section 1: the user's Growth world, the centrepiece (about the upper half on the S4's 480 x 800 panel).
        // Display only: the illustration is not a button. Themes change only in Pocket OS Settings.
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = PocketTokens.screenPad)) {
            if (live != null) {
                val w = live.world
                com.github.gezimos.inkos.pocket.growth.WorldImage(w, ink, paper, Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(w.stageName, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("+${live.weekPoints} this week", color = ink, fontSize = type.caption, fontWeight = FontWeight.SemiBold)
                    Text("Recaps ›", color = ink, fontSize = type.caption, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 10.dp).clickable { com.github.gezimos.inkos.pocket.growth.GrowthWorldActivity.start(ctx) }.padding(vertical = 6.dp))
                }
                Text(live.latest ?: (w.nextLabel?.let { "Next: ${it} in ${w.pointsToNext} growth points" } ?: "Fully grown. Everything you add stays."),
                    color = PocketTokens.secondary(ink), fontSize = type.caption, maxLines = 2)
                if (w.nextLabel != null && live.latest != null)
                    Text("Next: ${w.nextLabel} in ${w.pointsToNext} points", color = PocketTokens.secondary(ink), fontSize = type.caption, maxLines = 1)
                lastRecap?.let { wk ->
                    Text("Your weekly recap for ${com.github.gezimos.inkos.pocket.growth.weekLabel(wk)} is ready ›", color = ink, fontSize = type.caption,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp).border(PocketTokens.hairline, ink, RoundedCornerShape(8.dp))
                            .clickable { com.github.gezimos.inkos.pocket.PocketPrefs.put(ctx, "recap_seen", wk); com.github.gezimos.inkos.pocket.growth.GrowthWorldActivity.start(ctx, wk) }
                            .padding(horizontal = 10.dp, vertical = 6.dp))
                }
            } else Text("Gathering your progress…", color = ink, fontSize = type.body, modifier = Modifier.padding(vertical = 24.dp))
        }
        // Section 2: the four existing shortcuts, unchanged in label, icon and destination, in one row.
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Shortcut(Icons.Outlined.CheckCircle, "Checklist", if (open > 0) "$open open" else null, ink, paper) { ChecklistActivity.start(ctx) }
            Shortcut(Icons.Outlined.Description, "Notes", null, ink, paper) { NotesActivity.start(ctx) }
            Shortcut(Icons.Outlined.Timer, "Focus",
                if (focus.running) "${minutesLabel(remaining)} min" else if (focus.paused) "Paused" else null, ink, paper) { FocusActivity.start(ctx) }
            Shortcut(Icons.Outlined.BarChart, "Reading Stats", null, ink, paper) {
                com.github.gezimos.inkos.pocket.insights.PocketInsightsActivity.start(ctx)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Shortcut(icon: ImageVector, label: String, status: String?, ink: Color, paper: Color, onClick: () -> Unit) {
    val type = LocalPocketType.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp).clickable(onClick = onClick).padding(4.dp)) {
        Box(
            Modifier.size(58.dp).border(PocketTokens.outline, ink, RoundedCornerShape(14.dp)).background(paper, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(30.dp)) }
        Text(label, color = ink, fontSize = type.caption, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp), maxLines = 1)
        Text(status ?: " ", color = PocketTokens.secondary(ink), fontSize = type.caption)
    }
}
