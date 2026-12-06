package com.github.gezimos.inkos.pocket.insights

import com.github.gezimos.inkos.pocket.growth.DayActivity
import com.github.gezimos.inkos.pocket.growth.GrowthData
import com.github.gezimos.inkos.pocket.growth.GrowthGlyph
import com.github.gezimos.inkos.pocket.growth.GrowthKind
import com.github.gezimos.inkos.pocket.growth.GrowthHeader
import com.github.gezimos.inkos.pocket.growth.WeeklyBars
import com.github.gezimos.inkos.pocket.PocketProgress
import com.github.gezimos.inkos.pocket.PocketDivider
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.growth.GrowthRules
import com.github.gezimos.inkos.pocket.growth.GrowthTheme

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.BookCover
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketIconButton
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.SectionLabel
import com.github.gezimos.inkos.pocket.data.LibraryBook
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.data.findActivity
import com.github.gezimos.inkos.pocket.insights.KoStats.formatDuration
import com.github.gezimos.inkos.pocket.rememberPocketConfig
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Reading Insights: Today's Growth (today + reading gamification), Stats, Calendar, Books, from KOReader's own
 * Reading statistics. Unavailable numbers are shown as unavailable, never guessed.
 * Navigation: ‹ section name ›, or swipe. Swipe from the left edge / Back returns Home.
 */
class PocketInsightsActivity : com.github.gezimos.inkos.pocket.PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, PocketInsightsActivity::class.java))
    }

    private val reload = mutableIntStateOf(0)
    /** Physical volume keys step through sections, only while Insights is open. */
    private val sectionSteps = mutableIntStateOf(0)
    private var stepDir = 0

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val d = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> 1
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> -1
            else -> 0
        }
        if (d != 0) {
            // One step per physical press: ignore key repeats and the UP event.
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                stepDir = d
                sectionSteps.intValue += 1
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        setContent {
            InkOSTheme {
                ProvidePocketType {
                    InsightsScreen(Theme.colors.text, Theme.colors.background, reload.intValue, sectionSteps.intValue) { stepDir }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reload.intValue += 1
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

private val SECTIONS = listOf("Today's Growth", "Stats", "Calendar", "Books")

@Composable
private fun InsightsScreen(ink: Color, paper: Color, reloadKey: Int, keySteps: Int, keyDir: () -> Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    var section by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<InsightsState>(InsightsState.Loading) }
    LaunchedEffect(reloadKey) { state = withContext(Dispatchers.IO) { KoStats.load(ctx) } }

    fun go(d: Int) { section = (section + d + SECTIONS.size) % SECTIONS.size }
    LaunchedEffect(keySteps) { if (keySteps > 0) go(keyDir()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(paper)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (kotlin.math.abs(total) > 100f) go(if (total < 0) 1 else -1) },
                    onHorizontalDrag = { _, dx -> total += dx }
                )
            }
    ) {
        // Minimal navigation: ‹  Section  ›
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PocketIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Previous section", ink) { go(-1) }
            Text(
                SECTIONS[section], color = ink, fontSize = type.title, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            PocketIconButton(Icons.AutoMirrored.Outlined.ArrowForward, "Next section", ink) { go(1) }
        }
        Box(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            when (val s = state) {
                InsightsState.Loading -> Message(ink, "Reading KOReader statistics…", null, null)
                is InsightsState.NoAccess -> Message(ink, "Reading data unavailable", s.why, "Allow file access") {
                    ctx.findActivity()?.let { PocketAccess.request(it) }
                }
                is InsightsState.NotFound -> Message(ink, "Reading data unavailable", s.why, null)
                is InsightsState.Error -> Message(ink, "Reading data unavailable", s.why, null)
                is InsightsState.Ready -> when (section) {
                    0 -> TodaysGrowthSection(s.data, ink, paper)
                    1 -> StatsSection(s.data, ink, paper)
                    2 -> CalendarSection(s.data, ink, paper)
                    else -> BooksSection(s.data, ink, paper)
                }
            }
        }
    }
}

@Composable
private fun Message(ink: Color, title: String, body: String?, action: String?, onAction: () -> Unit = {}) {
    val type = LocalPocketType.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        body?.let { Text(it, color = ink, fontSize = type.body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp)) }
        action?.let { Spacer(Modifier.height(18.dp)); PocketButton(it, ink, onClick = onAction) }
    }
}

@Composable
private fun Metric(value: String, label: String, ink: Color, big: Boolean = false) {
    val type = LocalPocketType.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = ink, fontSize = if (big) type.display else type.title, fontWeight = FontWeight.Bold, lineHeight = if (big) type.display else type.title)
        Text(label, color = ink, fontSize = type.label, fontWeight = FontWeight.Medium)
    }
}

/** Today's Growth: the reading world (theme, stage, progress) with today's reading and long-term growth. */
@Composable
private fun TodaysGrowthSection(data: InsightsData, ink: Color, paper: Color) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val cfg = rememberPocketConfig()
    val theme = com.github.gezimos.inkos.pocket.growth.rememberGrowthTheme()
    val g = remember(data) { GrowthData.readingState(data).also { com.github.gezimos.inkos.pocket.growth.GrowthCache.storeReading(ctx, it) } }
    val today = LocalDate.now()
    val d = data.days[today]
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        GrowthHeader(g, theme, ink, paper, sceneHeight = 118.dp)
        Spacer(Modifier.height(12.dp))
        Text(formatDuration(d?.seconds ?: 0), color = ink, fontSize = type.display * 0.8f, fontWeight = FontWeight.Bold, lineHeight = type.display * 0.8f)
        Text("reading time today", color = ink, fontSize = type.label, fontWeight = FontWeight.Medium)
        Text("${d?.pages ?: 0} pages read  |  ${d?.sessions ?: 0} sessions", color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp))
        if (cfg.goalMinutes > 0) {
            val done = ((d?.seconds ?: 0) / 60).toInt()
            PocketProgress(done.toFloat() / cfg.goalMinutes, ink, Modifier.fillMaxWidth(0.62f).padding(top = 6.dp))
            Text("$done of ${cfg.goalMinutes} min goal", color = PocketTokens.secondary(ink), fontSize = type.caption)
        }
        Spacer(Modifier.height(12.dp))
        PocketDivider(ink)
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            MiniStat(com.github.gezimos.inkos.pocket.growth.hm(g.totalMinutes), "total", ink, Modifier.weight(1f))
            MiniStat("${g.activeDays}", "active days", ink, Modifier.weight(1f))
            MiniStat("${g.activeLast28}/28", "recent days", ink, Modifier.weight(1f))
        }
        WeeklyBars(g, ink, Modifier.fillMaxWidth(0.8f))
        g.nextMilestone?.let { m ->
            Text("Next: ${m.title}", color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun MiniStat(value: String, label: String, ink: Color, modifier: Modifier) {
    val type = LocalPocketType.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
        Text(label, color = PocketTokens.secondary(ink), fontSize = type.caption)
    }
}

@Composable
private fun StatsSection(data: InsightsData, ink: Color, paper: Color) {
    val type = LocalPocketType.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Metric(formatDuration(data.totalSeconds), "total reading time", ink, big = true)
        Spacer(Modifier.height(30.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Metric("${data.uniquePages}", "unique pages", ink)
            Metric("${data.books.size}", "books", ink)
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Metric("${data.currentStreak} d", "current streak", ink)
            Metric("${data.longestStreak} d", "longest streak", ink)
        }
        Spacer(Modifier.height(20.dp))
        MilestoneList(GrowthData.readingState(data), com.github.gezimos.inkos.pocket.growth.rememberGrowthTheme(), ink)
    }
}


@Composable
private fun CalendarSection(data: InsightsData, ink: Color, paper: Color) {
    val type = LocalPocketType.current
    val cfg = rememberPocketConfig()
    val ctx = LocalContext.current
    val theme = com.github.gezimos.inkos.pocket.growth.rememberGrowthTheme()
    val today = LocalDate.now()
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    val first = if (cfg.weekStartsMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
    val dows = (0 until 7).map { first.plus(it.toLong()) }
    val lead = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
    val cells = (List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) })

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PocketIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Previous month", ink) { month = month.minusMonths(1) }
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            PocketIconButton(Icons.AutoMirrored.Outlined.ArrowForward, "Next month", ink) { month = month.plusMonths(1) }
        }
        Row(Modifier.fillMaxWidth()) {
            dows.forEach { Text(it.getDisplayName(TextStyle.NARROW, Locale.getDefault()), color = ink, fontSize = type.caption,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                for (i in 0 until 7) {
                    val date = week.getOrNull(i)
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (date != null) {
                            val lv = GrowthRules.level(GrowthKind.READING, data.days[date]?.let { DayActivity((it.seconds / 60).toInt()) })
                            Box(
                                Modifier.fillMaxSize()
                                    .then(if (date == selected) Modifier.border(2.dp, ink, RoundedCornerShape(4.dp)) else Modifier)
                                    .clickable { selected = date },
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Text("${date.dayOfMonth}", color = ink, fontSize = type.caption,
                                    fontWeight = if (date == today) FontWeight.Black else FontWeight.Medium,
                                    textDecoration = if (date == today) androidx.compose.ui.text.style.TextDecoration.Underline else null,
                                    modifier = Modifier.padding(top = 1.dp))
                                GrowthGlyph(theme, lv, ink, paper, Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(1 to "under 30 min", 2 to "30–60", 3 to "1 h+").forEach { (lv, label) ->
                GrowthGlyph(theme, lv, ink, paper, Modifier.size(18.dp))
                Text(label, color = ink, fontSize = type.caption, modifier = Modifier.padding(start = 2.dp, end = 10.dp))
            }
        }
        // Selected-day details
        val d = data.days[selected]
        Spacer(Modifier.height(14.dp))
        Text(selected.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), color = ink, fontSize = type.body, fontWeight = FontWeight.Bold)
        if (d == null || d.seconds <= 0) {
            Text("No reading recorded.", color = ink, fontSize = type.label)
        } else {
            Text("${formatDuration(d.seconds)} · ${d.pages} pages · ${d.sessions} sessions", color = ink, fontSize = type.label)
            val titles = data.booksByDay[selected].orEmpty().mapNotNull { id -> data.books.firstOrNull { it.id == id }?.title }
            titles.take(4).forEach { Text("• $it", color = ink, fontSize = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun BooksSection(data: InsightsData, ink: Color, paper: Color) {
    val type = LocalPocketType.current
    val library by PocketStore.library.collectAsState()
    var mostRead by remember { mutableStateOf(false) }
    val list = remember(data, mostRead) {
        if (mostRead) data.books.sortedByDescending { it.seconds } else data.books.sortedByDescending { it.lastActivity }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Toggle("Recently Read", !mostRead, ink, paper) { mostRead = false }
            Text("·", color = ink, fontSize = type.label)
            Toggle("Most Read", mostRead, ink, paper) { mostRead = true }
        }
        if (list.isEmpty()) {
            Message(ink, "No books yet", "Books appear here once KOReader has recorded reading time.", null)
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            list.take(40).forEach { b ->
                val cover = remember(b.title, library) { matchCover(b, library) }
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    BookCover(cover?.coverFile, b.title, ink, paper, modifier = Modifier.width(44.dp).aspectRatio(2f / 3f), border = 0.dp, titleSize = type.caption * 0.6f)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(b.title, color = ink, fontSize = type.body, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        b.authors?.let { Text(it, color = ink, fontSize = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        val pages = if (b.totalPages != null) "${b.pagesRead} of ${b.totalPages} pages seen" else "${b.pagesRead} pages read"
                        Text("${formatDuration(b.seconds)} · $pages · ${relative(b.lastActivity)}", color = ink, fontSize = type.caption,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Compact text tab: bold + underlined when active, 40dp tall touch target, no box. */
@Composable
private fun Toggle(label: String, on: Boolean, ink: Color, @Suppress("UNUSED_PARAMETER") paper: Color, onClick: () -> Unit) {
    Box(Modifier.height(40.dp).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(
            label, color = if (on) ink else ink.copy(alpha = 0.55f), fontSize = LocalPocketType.current.label,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
            textDecoration = if (on) androidx.compose.ui.text.style.TextDecoration.Underline else null
        )
    }
}

private fun matchCover(b: BookStat, library: List<LibraryBook>): LibraryBook? {
    val t = b.title.trim().lowercase()
    return library.firstOrNull { it.title?.trim()?.lowercase() == t }
        ?: library.firstOrNull { it.displayTitle.trim().lowercase() == t }
}

private fun relative(unixSeconds: Long): String {
    if (unixSeconds <= 0) return "last activity unknown"
    val d = Instant.ofEpochSecond(unixSeconds).atZone(ZoneId.systemDefault()).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(d, LocalDate.now())
    return when {
        days <= 0 -> "today"
        days == 1L -> "yesterday"
        days < 7 -> "$days days ago"
        else -> d.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

@Composable
private fun MilestoneList(g: com.github.gezimos.inkos.pocket.growth.GrowthState, theme: GrowthTheme, ink: Color) {
    val type = LocalPocketType.current
    val got = g.milestones.filter { it.achievedOn != null }
    Text("Milestones · ${got.size} of ${g.milestones.size}", color = ink, fontSize = type.label, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
    val f = DateTimeFormatter.ofPattern("d MMM yyyy")
    got.reversed().forEach { m ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Column(Modifier.weight(1f)) {
                Text(m.title, color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold)
                Text("Added " + com.github.gezimos.inkos.pocket.growth.GrowthNames.reward(theme, g.milestones.indexOf(m)), color = PocketTokens.secondary(ink), fontSize = type.caption)
            }
            Text(m.achievedOn!!.format(f), color = PocketTokens.secondary(ink), fontSize = type.caption)
        }
    }
    g.nextMilestone?.let { Text("Next: ${it.title}", color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(top = 6.dp)) }
}
