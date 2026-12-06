package com.github.gezimos.inkos.pocket.growth

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketDivider
import com.github.gezimos.inkos.pocket.PocketProgress
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.settings.PocketSettingsActivity
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Growth detail: the world, what changed today and this week, the theme, and the Weekly Recap history. */
class GrowthWorldActivity : PocketActivity() {
    companion object {
        const val EXTRA_WEEK = "week"
        fun start(ctx: Context, week: String? = null) = ctx.startActivity(
            Intent(ctx, GrowthWorldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (week != null) putExtra(EXTRA_WEEK, week) })
    }

    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val week = intent.getStringExtra(EXTRA_WEEK)
        setContent { InkOSTheme { ProvidePocketType { WorldScreen(Theme.colors.text, Theme.colors.background, tick.intValue, week) { finish() } } } }
    }

    override fun onResume() { super.onResume(); tick.intValue += 1 }
}

private val dayFmt = DateTimeFormatter.ofPattern("d MMM")

fun weekLabel(start: String): String = runCatching {
    val s = LocalDate.parse(start); val e = s.plusDays(6)
    "${s.format(dayFmt)} – ${e.format(dayFmt)}"
}.getOrDefault(start)

fun hmS(seconds: Long): String { val m = seconds / 60; return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m" }

@Composable
private fun WorldScreen(ink: Color, paper: Color, tick: Int, openWeek: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val live = rememberLiveWorld(tick)
    val rev by RecapStore.rev.collectAsState()
    var recaps by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var open by remember { mutableStateOf<String?>(openWeek) }
    LaunchedEffect(tick) { withContext(Dispatchers.IO) { runCatching { RecapStore.ensure(ctx) } } }
    LaunchedEffect(rev) { recaps = withContext(Dispatchers.IO) { RecapStore.list(ctx) } }

    val shown = open?.let { w -> recaps.firstOrNull { it.optString("week") == w } }
    if (shown != null) { RecapView(shown, ink, paper) { open = null }; return }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("My world", ink, onClose) {
            Text("Theme", color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { PocketSettingsActivity.start(ctx, "Growth Theme") }.padding(horizontal = 10.dp, vertical = 12.dp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)) {
            if (live == null) { Text("Gathering your progress…", color = ink, fontSize = type.body, modifier = Modifier.padding(vertical = 24.dp)); return@Column }
            val w = live.world
            WorldImage(w, ink, paper, Modifier.fillMaxWidth())
            Text(w.stageName, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            if (w.stage < GrowthRules.STAGE_POINTS.size - 1) {
                val lo = GrowthRules.STAGE_POINTS[w.stage]; val hi = GrowthRules.STAGE_POINTS[w.stage + 1]
                PocketProgress(((w.points - lo).toFloat() / (hi - lo)).coerceIn(0f, 1f), ink, Modifier.fillMaxWidth().padding(top = 6.dp))
                Text("${hi - w.points} growth points to ${GrowthWorld.stageName(w.theme, w.stage + 1).lowercase()}", color = PocketTokens.secondary(ink), fontSize = type.caption)
            }
            w.pointsToNext?.let { Text("Next: ${w.nextLabel} in $it points", color = PocketTokens.secondary(ink), fontSize = type.caption) }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Fig("${live.todayPoints}", "today", ink); Fig("${live.weekPoints}", "this week", ink)
                Fig("${live.readingPoints}", "from reading", ink); Fig("${live.focusPoints}", "from focus", ink)
            }
            Section("Today", ink)
            if (live.today.isEmpty()) Text("Nothing new yet today. Reading or a completed focus session adds growth.", color = PocketTokens.secondary(ink), fontSize = type.body)
            live.today.takeLast(6).forEach { Line(eventText(it), ink) }
            Section("This week", ink)
            if (live.week.isEmpty()) Text("No new growth this week yet. Everything you've grown stays.", color = PocketTokens.secondary(ink), fontSize = type.body)
            live.week.takeLast(8).forEach { Line(eventText(it), ink) }
            Section("Weekly recaps", ink)
            if (recaps.isEmpty()) Text("Your first recap appears after your first full Monday–Sunday week.", color = PocketTokens.secondary(ink), fontSize = type.body)
            recaps.forEach { r ->
                Row(Modifier.fillMaxWidth().clickable { open = r.optString("week") }.padding(vertical = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(weekLabel(r.optString("week")), color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
                        val rd = r.optJSONObject("reading")
                        Text(listOfNotNull(rd?.let { hmS(it.optLong("seconds")) + " read" }, rd?.let { "${it.optInt("booksRead")} books" },
                            "+${r.optJSONObject("growth")?.optInt("weekPoints") ?: 0} growth").joinToString(" · "),
                            color = PocketTokens.secondary(ink), fontSize = type.caption)
                    }
                    Text("›", color = ink, fontSize = type.title)
                }
                PocketDivider(ink)
            }
            Text("Share a recap as an Instagram Story from Pocket Hub on your phone.", color = PocketTokens.secondary(ink), fontSize = type.caption,
                modifier = Modifier.padding(vertical = 14.dp))
        }
    }
}

fun eventText(e: GrowthWorld.Event) = e.label.replaceFirstChar { it.uppercase() } + if (e.kind == "grew") " grew" else " appeared"

@Composable private fun Fig(v: String, k: String, ink: Color) {
    val type = LocalPocketType.current
    Column { Text(v, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold); Text(k, color = PocketTokens.secondary(ink), fontSize = type.caption) }
}

@Composable private fun Section(t: String, ink: Color) {
    Text(t.uppercase(), color = PocketTokens.secondary(ink), fontSize = LocalPocketType.current.caption, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
}

@Composable private fun Line(t: String, ink: Color) {
    Text("• $t", color = ink, fontSize = LocalPocketType.current.body, modifier = Modifier.padding(vertical = 2.dp))
}

/** One stored recap: the world as it stood that Sunday, verified reading numbers, books read, focus. */
@Composable
private fun RecapView(r: JSONObject, ink: Color, paper: Color, onBack: () -> Unit) {
    val type = LocalPocketType.current
    val world = remember(r) { r.optJSONObject("world")?.let { WorldStore.fromJson(it) } }
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Week of " + weekLabel(r.optString("week")), ink, onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)) {
            world?.let { WorldImage(it, ink, paper, Modifier.fillMaxWidth()) }
            val g = r.optJSONObject("growth")
            Text(g?.optString("headline") ?: "", color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Text("${world?.stageName ?: ""} · +${g?.optInt("weekPoints") ?: 0} growth this week", color = PocketTokens.secondary(ink), fontSize = type.caption)
            r.optString("partialFrom").takeIf { it.isNotBlank() }?.let {
                Text("Partial week: activity starts ${runCatching { LocalDate.parse(it).format(dayFmt) }.getOrDefault(it)}.", color = PocketTokens.secondary(ink), fontSize = type.caption)
            }
            val rd = r.optJSONObject("reading")
            Section("Reading", ink)
            if (rd == null) Text(r.optString("readingNote"), color = PocketTokens.secondary(ink), fontSize = type.body)
            else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Fig(hmS(rd.optLong("seconds")), "read", ink); Fig("${rd.optInt("pages")}", "pages", ink)
                    Fig("${rd.optInt("days")}/7", "days", ink); Fig("${rd.optInt("booksRead")}", "books", ink)
                }
                if (rd.optInt("booksCompleted") > 0 || rd.optInt("bestRun") > 1)
                    Text(listOfNotNull(rd.optInt("booksCompleted").takeIf { it > 0 }?.let { "$it finished" },
                        rd.optInt("bestRun").takeIf { it > 1 }?.let { "best run $it days in a row" }).joinToString(" · "),
                        color = ink, fontSize = type.caption, modifier = Modifier.padding(top = 4.dp))
            }
            val books = r.optJSONArray("books")
            if (books != null && books.length() > 0) {
                Section("Books this week", ink)
                for (i in 0 until books.length()) {
                    val b = books.getJSONObject(i)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(b.optString("title"), color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(b.optString("author").takeIf { it.isNotBlank() && it != "null" }, hmS(b.optLong("seconds"))).joinToString(" · "),
                                color = PocketTokens.secondary(ink), fontSize = type.caption, maxLines = 1)
                        }
                        Text(b.optString("status").replaceFirstChar { it.uppercase() }, color = ink, fontSize = type.caption, fontWeight = FontWeight.Bold)
                    }
                }
            }
            val f = r.optJSONObject("focus")
            if (f != null && f.optInt("sessions") > 0) {
                Section("Focus", ink)
                Text("${f.optInt("sessions")} completed sessions · ${f.optInt("minutes")} min", color = ink, fontSize = type.body)
            }
            val ev = g?.optJSONArray("events")
            if (ev != null && ev.length() > 0) {
                Section("New in your world", ink)
                for (i in maxOf(0, ev.length() - 8) until ev.length()) {
                    val e = ev.getJSONObject(i)
                    Line(e.optString("label").replaceFirstChar { it.uppercase() } + if (e.optString("kind") == "grew") " grew" else " appeared", ink)
                }
            }
            Text("Open Pocket Hub › Growth › Weekly recaps on your phone to share this as an Instagram Story.",
                color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(vertical = 16.dp))
        }
    }
}
