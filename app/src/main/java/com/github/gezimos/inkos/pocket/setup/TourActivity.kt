package com.github.gezimos.inkos.pocket.setup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.ReaderApps
import com.github.gezimos.inkos.pocket.growth.GrowthTheme
import com.github.gezimos.inkos.pocket.growth.GrowthWorld
import com.github.gezimos.inkos.pocket.growth.WorldImage
import com.github.gezimos.inkos.pocket.settings.PocketSettingsActivity
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme

/**
 * Six-page walkthrough: Meet, Read, Create, Grow, Connect, Finish. Static and read-only: it saves no demo data,
 * never starts Pocket Hub and never asks to pair. Replayable from Settings.
 */
class TourActivity : PocketActivity() {
    companion object {
        const val DONE = "tour_done"
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, TourActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { InkOSTheme { ProvidePocketType { TourScreen(Theme.colors.text, Theme.colors.background, this) } } }
    }
}

private const val PAGES = 6

private fun leave(a: Activity, settings: Boolean) {
    PocketPrefs.put(a, TourActivity.DONE, true)
    if (settings) PocketSettingsActivity.start(a)
    a.finish()
}

@Composable
private fun TourScreen(ink: Color, paper: Color, activity: Activity) {
    val ctx = LocalContext.current
    var page by remember { mutableIntStateOf(0) }
    BackHandler { if (page > 0) page-- else leave(activity, false) }
    val last = page == PAGES - 1
    val titles = listOf("Meet Pocket OS", "READ", "CREATE", "GROW", "CONNECT", "You're all set")

    StepFrame(ink, paper, "${page + 1} of $PAGES", (page + 1f) / PAGES, titles[page],
        if (last) null else "Skip tour", { leave(activity, false) },
        footer = {
            if (last) {
                SetupButton("Enter Pocket OS", ink, paper, true, Modifier.fillMaxWidth()) { leave(activity, false) }
                SetupButton("Review Settings", ink, paper, false, Modifier.fillMaxWidth()) { leave(activity, true) }
            } else {
                SetupButton("Next", ink, paper, true, Modifier.fillMaxWidth()) { page++ }
            }
            if (page > 0) SetupButton("Back", ink, paper, false, Modifier.fillMaxWidth()) { page-- }
        }
    ) {
        when (page) {
            0 -> {
                BodyText("A little more out of your XTEINK.", ink)
                BodyText("Pocket OS turns the S4 into a calm home for reading: your books, your progress, a few small tools for thinking, and a world that grows as you spend time on what matters.", ink)
                SmallText("This tour takes a minute. It changes nothing and saves no sample data.", ink)
            }
            1 -> {
                val ko = remember { ReaderApps.koReaderInstalled(ctx) != null }
                Feature("My Library", "Every book on the device in one gallery or list, with covers tuned for E-Ink.", ink)
                Feature("Reading history and progress", "Recent books on Home, with where you left off.", ink)
                Feature("Reading Insights", "Today, stats, calendar and per-book pages.", ink)
                Feature("Your reader", "Books open in the reader you chose. The native XTEINK reader works out of the box.", ink)
                if (ko) Feature("KOReader integration", "Reading time, history and progress are read from KOReader's own files, read-only.", ink)
                SmallText(
                    if (ko) "History, progress and Insights come from KOReader. Pocket OS doesn't read the native reader's data."
                    else "History, progress and Insights come from KOReader's files, so they appear once KOReader is installed and used. The native reader still opens your books.", ink)
            }
            2 -> {
                Preview("Notes", "Plain text with # headings, - lists and #tags found automatically.", ink)
                Preview("Checklist", "Lists and tasks you tick off. The Home dashboard can show one.", ink)
                Preview("Focus", "A timer. Only sessions you run to the end count.", ink)
                SmallText("Examples only. Nothing you see here is saved.", ink)
            }
            3 -> {
                BodyText("Your time becomes a small world that grows through six stages. Choose a theme in Settings; progress is shared by all of them.", ink)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GrowthTheme.entries.forEach { t ->
                        val w = remember(t) { GrowthWorld.build(t, 8000, 12345L, "summer") }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            WorldImage(w, ink, paper, Modifier.fillMaxWidth())
                            Text(t.label, color = ink, fontSize = LocalPocketType.current.caption, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                SmallText("Examples of fully grown worlds, not your progress.", ink, Modifier.padding(top = 8.dp))
                BodyText("Points come from completed Focus sessions and from reading time that KOReader records. Plain reading in the native reader isn't measured, so Focus sessions always count.", ink)
            }
            4 -> {
                BodyText("Pocket Hub opens your library, highlights, notes and files in a browser on the same Wi-Fi. Your phone or computer talks directly to the S4.", ink)
                Feature("Local, not cloud", "Nothing is uploaded. It works only on your network.", ink)
                Feature("Not always on", "It starts when you open Pocket Hub and stops when you leave, to save battery.", ink)
                Feature("Pair once", "Scan a QR code or type a code when you first connect. You can revoke browsers any time.", ink)
                SmallText("Open Pocket Hub from Home whenever you want it. This tour doesn't start it.", ink)
            }
            else -> {
                BodyText("That's Pocket OS. Everything here lives in Settings, and you can replay the setup or this tour from there.", ink)
            }
        }
    }
}

@Composable
private fun Feature(title: String, detail: String, ink: Color) {
    val type = LocalPocketType.current
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(title, color = ink, fontSize = type.body, fontWeight = FontWeight.Bold)
        Text(detail, color = ink, fontSize = type.label)
    }
}

@Composable
private fun Preview(title: String, detail: String, ink: Color) {
    val type = LocalPocketType.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.5.dp, ink, RoundedCornerShape(10.dp)).padding(12.dp)) {
        Text(title, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
        Text(detail, color = ink, fontSize = type.label, modifier = Modifier.padding(top = 2.dp))
    }
}
