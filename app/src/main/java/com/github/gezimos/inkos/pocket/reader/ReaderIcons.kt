package com.github.gezimos.inkos.pocket.reader

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/**
 * Line icons for the reader, drawn in code: crisp at any density, one colour, no anti-alias halos on E-Ink,
 * and no icon assets to license. Each icon is drawn on a 24×24 grid scaled to the drawable's bounds.
 */
class ReaderIcon(private val name: String, private val color: Int, private val sizePx: Int) : Drawable() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = this@ReaderIcon.color; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@ReaderIcon.color; style = Paint.Style.FILL }

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) / 24f
        c.save()
        c.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f)
        c.scale(s, s)
        p.strokeWidth = 1.8f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, p)
        fun lines(ys: List<Float>, x1: Float = 4f, x2: Float = 20f, short: Set<Int> = emptySet(), shortX2: Float = 14f, shortX1: Float = x1) =
            ys.forEachIndexed { i, y -> if (i in short) line(shortX1, y, shortX2, y) else line(x1, y, x2, y) }
        fun text(t: String, x: Float, y: Float, size: Float, bold: Boolean = false) {
            fill.textSize = size; fill.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.SERIF; fill.textAlign = Paint.Align.CENTER
            c.drawText(t, x, y, fill)
        }
        when (name) {
            "back" -> { line(19f, 12f, 5f, 12f); line(11f, 6f, 5f, 12f); line(11f, 18f, 5f, 12f) }
            "close" -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            "toc" -> { for (y in listOf(6f, 12f, 18f)) { c.drawCircle(4.5f, y, 1.2f, fill); line(8.5f, y, 20f, y) } }
            "search" -> { c.drawCircle(10.5f, 10.5f, 6f, p); line(15f, 15f, 20f, 20f) }
            "aa" -> { text("A", 8f, 19f, 13f); text("a", 17f, 19f, 10f) }
            "bookmark" -> { val path = Path().apply { moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(18f, 20.5f); lineTo(12f, 15.5f); lineTo(6f, 20.5f); close() }; c.drawPath(path, p) }
            "bookmark_on" -> { val path = Path().apply { moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(18f, 20.5f); lineTo(12f, 15.5f); lineTo(6f, 20.5f); close() }; c.drawPath(path, fill) }
            "more" -> { for (x in listOf(5f, 12f, 19f)) c.drawCircle(x, 12f, 1.7f, fill) }
            "notes" -> { c.drawRect(RectF(5f, 3.5f, 19f, 20.5f), p); lines(listOf(8.5f, 12f, 15.5f), 8f, 16f, setOf(2), 13f) }
            "goto" -> { c.drawCircle(12f, 12f, 8f, p); line(12f, 12f, 12f, 7.5f); line(12f, 12f, 15.5f, 14f) }
            "lookup" -> { c.drawRect(RectF(4f, 4f, 20f, 20f), p); text("Ab", 12f, 16f, 9f, true) }
            "sync" -> {
                c.drawArc(RectF(5f, 5f, 19f, 19f), 200f, 200f, false, p); line(18.3f, 8f, 19f, 11.5f); line(19f, 11.5f, 15.5f, 11f)
                c.drawArc(RectF(5f, 5f, 19f, 19f), 20f, 140f, false, p); line(5.7f, 16f, 5f, 12.5f); line(5f, 12.5f, 8.5f, 13f)
            }
            "done" -> { line(5f, 12.5f, 10f, 17.5f); line(10f, 17.5f, 19.5f, 7f) }
            "help" -> { c.drawCircle(12f, 12f, 9f, p); text("?", 12f, 16.5f, 12f, true) }
            "settings" -> { lines(listOf(7f, 12f, 17f), 4f, 20f); c.drawCircle(15f, 7f, 2f, fill); c.drawCircle(8f, 12f, 2f, fill); c.drawCircle(14f, 17f, 2f, fill) }
            "prev_ch" -> { line(6f, 6f, 6f, 18f); val path = Path().apply { moveTo(18f, 6f); lineTo(9f, 12f); lineTo(18f, 18f); close() }; c.drawPath(path, p) }
            "next_ch" -> { line(18f, 6f, 18f, 18f); val path = Path().apply { moveTo(6f, 6f); lineTo(15f, 12f); lineTo(6f, 18f); close() }; c.drawPath(path, p) }
            "tab_font" -> { text("A", 8.5f, 19f, 15f); text("a", 17.5f, 19f, 11f) }
            "tab_layout" -> { lines(listOf(5f, 9.5f, 14f, 18.5f), 4f, 20f, setOf(3), 13f) }
            "tab_aids" -> { lines(listOf(8f, 16f), 3.5f, 20.5f); for (x in listOf(6f, 12f, 18f)) c.drawCircle(x, 12f, 1.2f, fill) }
            "tab_display" -> { c.drawRect(RectF(5f, 2.5f, 19f, 21.5f), p); line(5f, 6.5f, 19f, 6.5f); line(5f, 17.5f, 19f, 17.5f) }
            "align_left" -> lines(listOf(6f, 10f, 14f, 18f), 4f, 20f, setOf(1, 3), 15f)
            "align_justify" -> lines(listOf(6f, 10f, 14f, 18f), 4f, 20f, setOf(3), 13f)
            "align_book" -> { c.drawRect(RectF(4f, 4f, 20f, 20f), p); lines(listOf(9f, 12.5f, 16f), 7f, 17f, setOf(2), 13f) }
            "lh_book" -> { c.drawRect(RectF(4f, 4f, 20f, 20f), p); lines(listOf(9f, 12.5f, 16f), 7f, 17f) }
            "lh_tight" -> lines(listOf(6f, 9.5f, 13f, 16.5f, 20f))
            "lh_normal" -> lines(listOf(5f, 9.5f, 14f, 18.5f))
            "lh_loose" -> lines(listOf(5f, 12f, 19f))
            "lh_xloose" -> lines(listOf(6f, 18f))
            "mg_narrow" -> { lines(listOf(7f, 11f, 15f, 19f), 3f, 21f); line(1.5f, 4f, 1.5f, 21f); line(22.5f, 4f, 22.5f, 21f) }
            "mg_normal" -> { lines(listOf(7f, 11f, 15f, 19f), 6.5f, 17.5f); line(1.5f, 4f, 1.5f, 21f); line(22.5f, 4f, 22.5f, 21f) }
            "mg_wide" -> { lines(listOf(7f, 11f, 15f, 19f), 9f, 15f); line(1.5f, 4f, 1.5f, 21f); line(22.5f, 4f, 22.5f, 21f) }
            "light" -> { c.drawRect(RectF(4f, 4f, 20f, 20f), p); text("A", 12f, 17f, 11f) }
            "dark" -> { c.drawRect(RectF(4f, 4f, 20f, 20f), fill); fill.color = if (color == android.graphics.Color.BLACK) android.graphics.Color.WHITE else android.graphics.Color.BLACK; text("A", 12f, 17f, 11f); fill.color = color }
            "font_small" -> text("A", 12f, 17f, 11f)
            "font_large" -> text("A", 12f, 21f, 20f)
            "portrait" -> c.drawRect(RectF(7f, 3f, 17f, 21f), p)
            "landscape" -> c.drawRect(RectF(3f, 7f, 21f, 17f), p)
            "reverse" -> { c.drawRect(RectF(7f, 3f, 17f, 21f), p); line(10f, 18f, 14f, 18f) }
            else -> c.drawCircle(12f, 12f, 3f, fill)
        }
        c.restore()
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha; fill.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf; fill.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
