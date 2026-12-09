package com.github.gezimos.inkos.pocket.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View

/**
 * First-run guide, drawn over the reader: (1) the tap map, (2) making the page yours, (3) highlights and KOReader sync.
 * Solid white with black line work so it reads cleanly on E-Ink. Any tap moves on; the last step closes it.
 */
@SuppressLint("ViewConstructor")
class ReaderTour(
    ctx: Context,
    private val web: Rect,
    private val topBar: Rect?,
    private val bottomBar: Rect?,
    private val tapMode: String,
    private val touchPaging: Boolean,
    private val onDone: () -> Unit,
) : View(ctx) {

    companion object {
        /** In-app Reader guide: (heading, text). Kept short for a 480×800 screen. */
        val GUIDE = listOf(
            "Turning pages" to "Tap the right side of the page to go forward and the left side to go back. The page keys do the same; hold one to jump a chapter. You can switch tapping off in Aa › Display and use the keys only.",
            "Menu" to "Tap the top edge of the page. The toolbar has Contents, Search, Aa (text and display), Bookmark and More. The bottom of the menu shows where you are, with a slider to move through the book and buttons for the previous or next chapter.",
            "Bookmarks" to "Tap the top-right corner of the page, or use Bookmark in the menu. A small mark appears in that corner.",
            "Text size and style" to "Pinch the page with two fingers to make text bigger or smaller. Tap the bottom edge of the page for Aa: quick styles, typeface, spacing, margins, alignment and more. Choose “Only this book” to keep a setting for one book.",
            "Status bars" to "Tap the top or bottom bar to switch what it shows: chapter, title, clock, battery, page, progress or time left. Hold a bar to pick exactly what it shows, or to hide it.",
            "Highlights, notes and look-up" to "Hold a word, then drag to select. Choose Highlight, Note, Look up or Copy. Tap a highlight to edit its note, style or delete it. Everything is listed under Notes, and saved to Pocket OS/My Clippings.txt.",
            "Dictionary" to "Put StarDict dictionaries in koreader/data/dict, Dictionaries or Pocket OS/Dictionaries. KOReader’s own dictionaries work as they are.",
            "Reading aids" to "Aa › Aids has Focus Reading, Bionic fixation, Guide Dots and ruled lines. They change how text looks, never your place in the book.",
            "KOReader sync" to "When you close a book, your place, highlights, history and reading time are written to KOReader’s own files. Close KOReader before switching between the two apps. Settings live in Pocket Settings › Pocket Reader & KOReader sync.",
            "Leaving" to "Press Back (the Home key) or tap Close in the menu. Your place is saved straight away.",
        )
    }

    private var step = 0
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f * d }
    private val dash = Paint(ink).apply { strokeWidth = 1.5f * d; pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f) }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 15f * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF333333.toInt(); textSize = 12.5f * d; textAlign = Paint.Align.CENTER }
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 16f * d }
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 22f * d; typeface = Typeface.DEFAULT_BOLD }

    init { isClickable = true; setBackgroundColor(Color.WHITE) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) { if (++step > 2) onDone() else invalidate() }
        return true
    }

    override fun onDraw(c: Canvas) {
        when (step) {
            0 -> drawMap(c)
            1 -> drawCard(c, "Make the page yours", listOf(
                "Pinch with two fingers to change the text size.",
                "Tap the bottom edge for Aa: styles, typeface, spacing, margins and display.",
                "Tap the top or bottom bar to switch what it shows. Hold a bar to customise or hide it.",
                "Tap-to-turn can be switched off in Aa › Display if you prefer the page keys."), "2 of 3  ·  Tap to continue")
            else -> drawCard(c, "Read, mark, sync", listOf(
                "Hold a word to Highlight, add a Note, Look up or Copy.",
                "Hold a page key to jump to the next chapter. Back closes the book.",
                "Your place, highlights and reading time sync with KOReader when you close the book.",
                "Find this guide again under Menu › More › Reader guide."), "3 of 3  ·  Tap to start reading")
        }
    }

    private fun zoneText(c: Canvas, r: RectF, main: String, sub: String? = null) {
        val cy = r.centerY() - if (sub != null) 6 * d else -5 * d
        c.drawText(main, r.centerX(), cy, label)
        if (sub != null) c.drawText(sub, r.centerX(), cy + 18 * d, small)
    }

    private fun drawMap(c: Canvas) {
        val w = web.width().toFloat(); val h = web.height().toFloat(); val x0 = web.left.toFloat(); val y0 = web.top.toFloat()
        val topY = y0 + h * 0.12f; val botY = y0 + h * 0.88f; val cornerX = x0 + w * 0.8f
        val m = RectF(x0 + 2 * d, y0 + 2 * d, x0 + w - 2 * d, y0 + h - 2 * d)
        c.drawRect(m, ink)
        // Top band: menu + bookmark corner
        c.drawLine(m.left, topY, m.right, topY, dash); c.drawLine(cornerX, m.top, cornerX, topY, dash)
        zoneText(c, RectF(m.left, m.top, cornerX, topY), "MENU", "tap the top edge")
        zoneText(c, RectF(cornerX, m.top, m.right, topY), "MARK", "bookmark")
        // Bottom band: Aa
        c.drawLine(m.left, botY, m.right, botY, dash)
        zoneText(c, RectF(m.left, botY, m.right, m.bottom), "Aa  TEXT & DISPLAY", "tap the bottom edge")
        // Middle: page turns
        val mid = RectF(m.left, topY, m.right, botY)
        if (!touchPaging) {
            zoneText(c, mid, "TAP-TO-TURN IS OFF", "use the page keys")
        } else when (tapMode) {
            "all" -> zoneText(c, mid, "NEXT PAGE", "tap anywhere")
            "tb" -> {
                val split = y0 + h * 0.45f
                c.drawLine(m.left, split, m.right, split, dash)
                zoneText(c, RectF(m.left, topY, m.right, split), "PREVIOUS PAGE")
                zoneText(c, RectF(m.left, split, m.right, botY), "NEXT PAGE")
            }
            else -> {
                val split = x0 + w * 0.33f
                c.drawLine(split, topY, split, botY, dash)
                zoneText(c, RectF(m.left, topY, split, botY), "BACK")
                zoneText(c, RectF(split, topY, m.right, botY), "NEXT PAGE")
            }
        }
        // Pinch hint, centred in the page area
        c.drawText("Pinch anywhere to resize text", mid.centerX(), mid.centerY() + 56 * d, small)
        // Status bars
        topBar?.let { r -> c.drawRect(RectF(r).apply { inset(2 * d, 1 * d) }, dash); c.drawText("Status bar: tap to switch, hold to customise", r.exactCenterX(), r.exactCenterY() + 4 * d, small) }
        bottomBar?.let { r -> c.drawRect(RectF(r).apply { inset(2 * d, 1 * d) }, dash); c.drawText("Status bar: tap to switch, hold to customise", r.exactCenterX(), r.exactCenterY() + 4 * d, small) }
        // Footer pill
        val pill = "1 of 3  ·  Tap to continue"
        val pw = label.measureText(pill) + 32 * d
        val pr = RectF(mid.centerX() - pw / 2, mid.centerY() + 80 * d, mid.centerX() + pw / 2, mid.centerY() + 116 * d)
        c.drawRoundRect(pr, 18 * d, 18 * d, solid)
        label.color = Color.WHITE; c.drawText(pill, pr.centerX(), pr.centerY() + 5 * d, label); label.color = Color.BLACK
    }

    private fun drawCard(c: Canvas, heading: String, points: List<String>, footer: String) {
        val pad = 28 * d
        var y = height * 0.14f
        c.drawText(heading, pad, y, title)
        y += 14 * d
        c.drawLine(pad, y, width - pad, y, ink)
        y += 26 * d
        val textW = (width - pad * 2 - 22 * d).toInt()
        for (p in points) {
            c.drawCircle(pad + 4 * d, y + 9 * d, 3.5f * d, solid)
            val sl = StaticLayout.Builder.obtain(p, 0, p.length, body, textW).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.2f).build()
            c.save(); c.translate(pad + 22 * d, y); sl.draw(c); c.restore()
            y += sl.height + 22 * d
        }
        val pw = label.measureText(footer) + 32 * d
        val pr = RectF(width / 2f - pw / 2, height - 110 * d, width / 2f + pw / 2, height - 74 * d)
        c.drawRoundRect(pr, 18 * d, 18 * d, solid)
        label.color = Color.WHITE; c.drawText(footer, pr.centerX(), pr.centerY() + 5 * d, label); label.color = Color.BLACK
    }
}
