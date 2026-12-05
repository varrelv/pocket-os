package com.github.gezimos.inkos.pocket

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.gezimos.inkos.pocket.data.LibraryBook
import com.github.gezimos.inkos.pocket.data.RecentBook
import com.github.gezimos.inkos.ui.compose.GestureHelper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.abs

/** Per-distance layout of side covers: scale and centre offset (in centre-cover widths). */
private val SCALE = floatArrayOf(1f, 0.78f, 0.62f, 0.52f)
private val SHIFT = floatArrayOf(0f, 0.50f, 0.82f, 1.04f)

/** One carousel entry: a recently read book, or a recently added one used to fill empty slots. */
data class CarouselBook(val title: String, val author: String?, val coverFile: String?, val recent: RecentBook?, val book: LibraryBook?) {
    /** Stable identity: the library record, else the history path. */
    val key: String get() = book?.uri ?: recent?.path ?: title
}

object PocketCarousel {
    /** Physical page buttons on Home push steps here (+1 next, -1 previous). */
    val steps = MutableSharedFlow<Int>(extraBufferCapacity = 8)

    /**
     * Selection priority: 1) currently reading / most recently read (KOReader history, newest first),
     * 2) other recent books, 3) most recently added books to fill the remaining slots.
     */
    fun build(recent: List<RecentBook>, library: List<LibraryBook>, count: Int): List<CarouselBook> {
        val out = ArrayList<CarouselBook>()
        val used = HashSet<String>()
        for (r in recent) {
            if (out.size >= count) break
            val key = r.book?.uri ?: r.path
            if (!used.add(key)) continue
            out += CarouselBook(r.displayTitle, r.author, r.book?.coverFile, r, r.book)
        }
        for (b in library.sortedByDescending { it.lastModified }) {
            if (out.size >= count) break
            if (!used.add(b.uri)) continue
            out += CarouselBook(b.displayTitle, b.author, b.coverFile, null, b)
        }
        return out
    }
}

/**
 * Layered perspective coverflow, drawn without animation (E-Ink): the selected book is centred,
 * largest and flat; neighbours shrink, step outward and turn inward; far covers are partly hidden.
 * Swipe on the carousel, or the page buttons, to move; tap the centre to open; tap a side cover to select it.
 */
@Composable
fun CoverflowCarousel(
    books: List<CarouselBook>,
    visible: Int,
    large: Boolean,
    showTitle: Boolean,
    showAuthor: Boolean,
    ink: Color,
    paper: Color,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    // Selection is tracked by book identity, not by position, so cover, title and author always come from
    // the same CarouselBook even when the list is refreshed or reordered.
    var selKey by remember { mutableStateOf<String?>(null) }
    val n = books.size
    DisposableEffect(Unit) { onDispose { GestureHelper.exclusionHeight = 0f } }
    if (n == 0) return
    val sel = books.indexOfFirst { it.key == selKey }.let { if (it < 0) 0 else it }
    val currentBooks by rememberUpdatedState(books)

    fun move(d: Int) {
        val list = currentBooks
        val m = list.size
        if (m <= 1) return
        val i = list.indexOfFirst { it.key == selKey }.let { if (it < 0) 0 else it }
        selKey = list[((i + d) % m + m) % m].key
    }
    LaunchedEffect(Unit) { PocketCarousel.steps.collect { move(it) } }
    // A new book at the front (just opened in KOReader) becomes the selection.
    LaunchedEffect(books.firstOrNull()?.key) { selKey = books.firstOrNull()?.key }

    val book = books[sel]
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .onGloballyPositioned { c ->
                    // Home swipes ignore this band, so horizontal swipes here move the carousel instead.
                    GestureHelper.exclusionY = c.positionInRoot().y
                    GestureHelper.exclusionHeight = c.size.height.toFloat()
                }
                .pointerInput(n) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (abs(total) > 48.dp.toPx()) move(if (total < 0) 1 else -1) },
                        onHorizontalDrag = { ch, dx -> total += dx; ch.consume() }
                    )
                },
            // Covers sit on the bottom of the band so title and author read as part of the cover.
            contentAlignment = Alignment.BottomCenter
        ) {
            val half = minOf((visible - 1) / 2, (n - 1) / 2).coerceAtLeast(0)
            // Size the centre cover so the outermost (turned, scaled) cover stays inside the side margins.
            val margin = if (large) 10.dp else 18.dp
            val turned = 0.80f // horizontal footprint of a cover turned ~38°
            val extent = if (half == 0) 0.5f else (1..half).maxOf { SHIFT[it] + SCALE[it] * turned / 2f }
            val byWidth = (maxWidth / 2 - margin) / extent
            val heightLimit = maxHeight * (if (large) 0.98f else 0.92f)
            val w = minOf(heightLimit * (2f / 3f), byWidth)
            // Draw far covers first so nearer ones overlap them.
            for (dist in half downTo 1) {
                for (side in intArrayOf(-1, 1)) {
                    val d = dist * side
                    val idx = ((sel + d) % n + n) % n
                    if (n == 2 && side == -1) continue
                    val b = books[idx]
                    val scale = SCALE[dist]
                    val shift = SHIFT[dist]
                    BookCover(
                        b.coverFile, b.title, ink, paper,
                        modifier = Modifier
                            .zIndex((10 - dist).toFloat())
                            .offset(x = w * shift * side)
                            .width(w)
                            .height(w * 1.5f)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                rotationY = -side * 38f
                                cameraDistance = 14f * density
                            }
                            .clickable { move(d) },
                        titleSize = type.label
                    )
                }
            }
            BookCover(
                book.coverFile, book.title, ink, paper,
                modifier = Modifier
                    .zIndex(20f)
                    .width(w)
                    .height(w * 1.5f)
                    .clickable {
                        val r = book.recent
                        val lb = book.book
                        if (lb != null) PocketBooks.open(ctx, lb) else if (r != null) PocketBooks.open(ctx, r)
                    },
                titleSize = type.heading
            )
        }
        if (showTitle) {
            Text(
                book.title,
                color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 6.dp)
            )
        }
        val author = if (showAuthor) book.author?.takeIf { it.isNotBlank() } else null
        if (author != null) {
            Text(
                author,
                color = ink, fontSize = type.label, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 0.dp)
            )
        }
    }
}
