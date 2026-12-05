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

/** Productivity Hub: a navigation layer to three independent apps (Checklist, Notes, Focus). */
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
    val cRev by ChecklistRepo.rev.collectAsState()
    val focus by FocusTimer.state.collectAsState()
    val remaining = rememberFocusRemaining()
    val open = remember(cRev, tick) { ChecklistRepo.openCount(ctx) }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Productivity", ink, onClose)
        // Exactly four shortcuts, in the Home shortcut style (outlined icon tile + label), 2 × 2.
        Column(Modifier.fillMaxSize().padding(horizontal = PocketTokens.screenPad), verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Shortcut(Icons.Outlined.CheckCircle, "Checklist", if (open > 0) "$open open" else null, ink, paper) { ChecklistActivity.start(ctx) }
                Shortcut(Icons.Outlined.Description, "Notes", null, ink, paper) { NotesActivity.start(ctx) }
            }
            Spacer(Modifier.height(36.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Shortcut(Icons.Outlined.Timer, "Focus",
                    if (focus.running) "${minutesLabel(remaining)} min" else if (focus.paused) "Paused" else null, ink, paper) { FocusActivity.start(ctx) }
                Shortcut(Icons.Outlined.BarChart, "Reading Stats", null, ink, paper) {
                    com.github.gezimos.inkos.pocket.insights.PocketInsightsActivity.start(ctx)
                }
            }
            Spacer(Modifier.height(56.dp))
        }
    }
}

@Composable
private fun Shortcut(icon: ImageVector, label: String, status: String?, ink: Color, paper: Color, onClick: () -> Unit) {
    val type = LocalPocketType.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(120.dp).clickable(onClick = onClick).padding(6.dp)) {
        Box(
            Modifier.size(72.dp).border(PocketTokens.outline, ink, RoundedCornerShape(14.dp)).background(paper, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(34.dp)) }
        Text(label, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
        Text(status ?: " ", color = PocketTokens.secondary(ink), fontSize = type.caption)
    }
}
