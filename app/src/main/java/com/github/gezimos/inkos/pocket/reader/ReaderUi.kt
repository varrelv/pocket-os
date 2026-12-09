package com.github.gezimos.inkos.pocket.reader

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Plain-View building blocks for the reader: monochrome, hairlines, no shadows or animation (E-Ink first). */
object ReaderUi {
    const val INK = Color.BLACK
    const val PAPER = Color.WHITE
    const val MUTED = 0xFF555555.toInt()

    fun dp(ctx: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun text(ctx: Context, s: CharSequence, size: Float = 16f, bold: Boolean = false, color: Int = INK): TextView = TextView(ctx).apply {
        text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    fun outline(ctx: Context, filled: Boolean = false) = GradientDrawable().apply {
        setColor(if (filled) INK else PAPER); setStroke(dp(ctx, 1), INK); cornerRadius = dp(ctx, 4).toFloat()
    }

    /** A 48 dp tall bordered button. */
    fun button(ctx: Context, label: String, selected: Boolean = false, onClick: () -> Unit): TextView = text(ctx, label, 15f, selected, if (selected) PAPER else INK).apply {
        gravity = Gravity.CENTER
        minHeight = dp(ctx, 46)
        setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6))
        background = outline(ctx, selected)
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun row(ctx: Context, vararg views: View, gap: Int = 6): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(ctx, gap) })
        }
    }

    fun column(ctx: Context, pad: Int = 12): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, pad), dp(ctx, pad), dp(ctx, pad), dp(ctx, pad))
    }

    fun hairline(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(INK); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 8) }
    }

    fun label(ctx: Context, s: String) = text(ctx, s.uppercase(), 12f, true, MUTED).apply { setPadding(0, dp(ctx, 10), 0, dp(ctx, 4)) }

    /** "Name   [-]  value  [+]" */
    fun stepper(ctx: Context, name: String, value: () -> String, onMinus: () -> Unit, onPlus: () -> Unit): LinearLayout {
        val v = text(ctx, value(), 16f, true).apply { gravity = Gravity.CENTER }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(text(ctx, name, 15f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f))
            addView(button(ctx, "−") { onMinus(); v.text = value() }, LinearLayout.LayoutParams(dp(ctx, 52), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(button(ctx, "+") { onPlus(); v.text = value() }, LinearLayout.LayoutParams(dp(ctx, 52), ViewGroup.LayoutParams.WRAP_CONTENT))
            setPadding(0, dp(ctx, 3), 0, dp(ctx, 3))
        }
    }

    /** "Name   [a] [b] [c]" segmented choice. */
    fun choice(ctx: Context, name: String, options: List<Pair<String, String>>, current: () -> String, onPick: (String) -> Unit): LinearLayout {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(ctx, 4), 0, dp(ctx, 4)) }
        col.addView(text(ctx, name, 15f))
        val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun build() {
            r.removeAllViews()
            options.forEachIndexed { i, (key, lbl) ->
                r.addView(button(ctx, lbl, key == current()) { onPick(key); build() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(ctx, 4); topMargin = dp(ctx, 4) })
            }
        }
        build()
        col.addView(r)
        return col
    }

    fun toggle(ctx: Context, name: String, current: () -> Boolean, onSet: (Boolean) -> Unit) =
        choice(ctx, name, listOf("off" to "Off", "on" to "On"), { if (current()) "on" else "off" }) { onSet(it == "on") }

    /** Full-screen white sheet with a title bar (Close on the right) and scrolling content. */
    class Sheet(val ctx: Context, title: String, onClose: () -> Unit) {
        val body: LinearLayout = column(ctx, 14)
        val view: LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PAPER)
            isClickable = true
            val bar = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8))
                addView(text(ctx, title, 19f, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(button(ctx, "Close") { onClose() })
            }
            addView(bar)
            addView(View(ctx).apply { setBackgroundColor(INK) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        fun attach(parent: FrameLayout) = parent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun icon(ctx: Context, name: String, color: Int = INK, sizeDp: Int = 24) = ReaderIcon(name, color, dp(ctx, sizeDp))

    /** Icon with a small caption underneath: toolbar and tab buttons. */
    fun iconButton(ctx: Context, iconName: String, caption: String?, selected: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            minimumHeight = dp(ctx, 48); minimumWidth = dp(ctx, 48)
            setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6))
            if (selected) background = outline(ctx, true)
            val fg = if (selected) PAPER else INK
            addView(android.widget.ImageView(ctx).apply { setImageDrawable(icon(ctx, iconName, fg)) }, LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24)))
            if (caption != null) addView(text(ctx, caption, 11f, selected, fg).apply { gravity = Gravity.CENTER; setPadding(0, dp(ctx, 3), 0, 0); maxLines = 1 })
            contentDescription = caption ?: iconName
            isClickable = true
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }

    /** Segmented control whose options are icons with captions (Kindle-style "Aa" rows). */
    fun iconChoice(ctx: Context, name: String, options: List<Triple<String, String, String>>, current: () -> String, onPick: (String) -> Unit): LinearLayout {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(ctx, 6), 0, dp(ctx, 4)) }
        col.addView(text(ctx, name, 14f, color = MUTED))
        val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; background = outline(ctx); setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2)) }
        fun build() {
            r.removeAllViews()
            for ((key, ic, cap) in options) r.addView(iconButton(ctx, ic, cap, key == current()) { onPick(key); build() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        build()
        col.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 4) })
        return col
    }

    /** A wrapping row of on/off chips. */
    fun chips(ctx: Context, options: List<Pair<String, String>>, isOn: (String) -> Boolean, onToggle: (String) -> Unit): LinearLayout {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun build() {
            col.removeAllViews()
            options.chunked(3).forEach { part ->
                val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                part.forEachIndexed { i, (k, lbl) ->
                    val on = isOn(k)
                    r.addView(button(ctx, (if (on) "✓ " else "") + lbl, on) { onToggle(k); build() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(ctx, 4); topMargin = dp(ctx, 4) })
                }
                repeat(3 - part.size) { r.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(ctx, 4) }) }
                col.addView(r)
            }
        }
        build()
        return col
    }

    /** One tappable list line: main text and an optional second line. */
    fun listItem(ctx: Context, main: String, sub: String?, indent: Int = 0, bold: Boolean = false, onClick: () -> Unit, onLong: (() -> Unit)? = null): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 4 + indent * 14), dp(ctx, 10), dp(ctx, 4), dp(ctx, 10))
            addView(text(ctx, main, 16f, bold))
            if (!sub.isNullOrBlank()) addView(text(ctx, sub, 13f, false, MUTED).apply { setPadding(0, dp(ctx, 3), 0, 0) })
            isClickable = true
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }
}
