package com.github.gezimos.inkos.pocket.growth

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Theme presentation for the shared growth model. One scene renderer per theme, all driven by the same
 * inputs (stage 0..5 and the number of unlocked milestones), all drawn as static grayscale line art:
 * an ink outline, at most two light tints, generous white space. No animation (E-Ink).
 *
 * Reading and Focus share the selected world but grow different subjects, so they stay recognisable:
 *  Forest: broadleaf tree (Reading) / pine (Focus). Aquarium: plant garden (Reading) / coral reef (Focus).
 *  Farm: a barn with grazing sheep (Reading) / a fenced paddock with hens (Focus).
 */
object GrowthNames {
    fun stage(theme: GrowthTheme, stage: Int): String = when (theme) {
        GrowthTheme.FOREST -> listOf("Seed", "Sprout", "Sapling", "Young tree", "Mature tree", "Flourishing forest")
        GrowthTheme.AQUARIUM -> listOf("Empty aquarium", "First plant", "First fish", "Growing school", "Decorated reef", "Thriving aquarium")
        GrowthTheme.FARM -> listOf("Empty field", "First resident", "Small farm", "Growing farm", "Thriving farm", "Flourishing farmstead")
    }[stage.coerceIn(0, 5)]

    /** What each unlocked milestone adds to the world, in unlock order. */
    fun reward(theme: GrowthTheme, index: Int): String = when (theme) {
        GrowthTheme.FOREST -> listOf("a small pine", "a bush", "wildflowers", "a mushroom", "a stone", "a bird", "the sun",
            "a young birch", "tall grass", "a second bird", "more flowers", "a mossy rock", "a far hill")
        GrowthTheme.AQUARIUM -> listOf("a round fish", "seagrass", "a shell", "a long fish", "bubbles", "a stone",
            "a striped fish", "a starfish", "more seagrass", "a small fish", "a crab", "a second shell", "a pair of fish")
        GrowthTheme.FARM -> listOf("a chick", "flowers", "a fence", "a piglet", "a hay bale", "a lamb", "a duck",
            "a calf", "a butterfly", "a goat", "a rabbit", "a pony", "a cat")
    }.let { it[index % it.size] }

    fun world(theme: GrowthTheme, kind: GrowthKind): String = when (theme) {
        GrowthTheme.FOREST -> if (kind == GrowthKind.READING) "Reading grove" else "Focus grove"
        GrowthTheme.AQUARIUM -> if (kind == GrowthKind.READING) "Reading garden" else "Focus reef"
        GrowthTheme.FARM -> if (kind == GrowthKind.READING) "Reading meadow" else "Focus paddock"
    }
}

@Composable
fun GrowthScene(theme: GrowthTheme, kind: GrowthKind, stage: Int, unlocked: Int, ink: Color, paper: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) { drawGrowthScene(theme, kind, stage, unlocked, ink, paper) }
}

/** The scene as a plain DrawScope call, so the same art can be rendered off-screen (Pocket Hub API PNGs). */
fun DrawScope.drawGrowthScene(theme: GrowthTheme, kind: GrowthKind, stage: Int, unlocked: Int, ink: Color, paper: Color) {
    val p = Pen(ink, paper, min(size.width, size.height) / 160f)
    when (theme) {
        GrowthTheme.FOREST -> forest(p, kind, stage.coerceIn(0, 5), unlocked)
        GrowthTheme.AQUARIUM -> aquarium(p, kind, stage.coerceIn(0, 5), unlocked)
        GrowthTheme.FARM -> farm(p, kind, stage.coerceIn(0, 5), unlocked)
    }
}

/** Small calendar mark for one day: level 1..3 (light, steady, strong). Level 0 draws nothing. */
@Composable
fun GrowthGlyph(theme: GrowthTheme, level: Int, ink: Color, paper: Color, modifier: Modifier = Modifier) {
    if (level <= 0) return
    Canvas(modifier) {
        val p = Pen(ink, paper, size.minDimension / 20f)
        val s = size.minDimension * (0.55f + 0.15f * level)
        val c = Offset(size.width / 2, size.height / 2)
        when (theme) {
            GrowthTheme.FOREST -> {
                // sprout → leafy sprout → small tree
                val base = Offset(c.x, c.y + s / 2)
                drawLine(ink, base, Offset(c.x, c.y - s * 0.15f), p.w * 1.2f, StrokeCap.Round)
                leaf(p, Offset(c.x, c.y), s * 0.42f, -40f, filled = level >= 2)
                if (level >= 2) leaf(p, Offset(c.x, c.y + s * 0.12f), s * 0.36f, 220f, filled = level >= 3)
                if (level >= 3) drawCircle(ink, s * 0.20f, Offset(c.x, c.y - s * 0.28f))
            }
            GrowthTheme.AQUARIUM -> fish(p, c, s * 0.9f, facingRight = true, variant = 0, filled = level >= 3, stripes = level == 2)
            GrowthTheme.FARM -> {
                // egg → chick → hen, as a simple outline
                val r = s * (0.22f + 0.06f * level)
                drawOval(if (level >= 3) ink else paper, Offset(c.x - r, c.y - r * 0.9f), Size(r * 2, r * 1.9f))
                drawOval(ink, Offset(c.x - r, c.y - r * 0.9f), Size(r * 2, r * 1.9f), style = Stroke(p.w))
                if (level >= 2) drawCircle(if (level >= 3) paper else ink, p.u * 1.2f, Offset(c.x + r * 0.35f, c.y - r * 0.3f))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ drawing kit

private class Pen(val ink: Color, val paper: Color, val u: Float) {
    val w get() = 1.6f * u                // standard outline
    val thin get() = 1.1f * u
    val tint get() = ink.copy(alpha = 0.16f)
    val mid get() = ink.copy(alpha = 0.42f)
}

private fun DrawScope.leaf(p: Pen, at: Offset, len: Float, angle: Float, filled: Boolean) {
    rotate(angle, at) {
        val path = Path().apply {
            moveTo(at.x, at.y)
            quadraticBezierTo(at.x + len * 0.5f, at.y - len * 0.45f, at.x + len, at.y)
            quadraticBezierTo(at.x + len * 0.5f, at.y + len * 0.45f, at.x, at.y)
            close()
        }
        drawPath(path, if (filled) p.mid else p.paper)
        drawPath(path, p.ink, style = Stroke(p.thin))
    }
}

private fun DrawScope.star(p: Pen, c: Offset, r: Float, filled: Boolean, points: Int = 4) {
    val path = Path()
    val n = points * 2
    for (i in 0 until n) {
        val rr = if (i % 2 == 0) r else r * (if (points == 4) 0.32f else 0.45f)
        val a = -PI / 2 + i * PI / points
        val x = c.x + (rr * cos(a)).toFloat(); val y = c.y + (rr * sin(a)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    if (filled) drawPath(path, p.ink) else { drawPath(path, p.paper); drawPath(path, p.ink, style = Stroke(p.thin)) }
}

private fun DrawScope.fish(p: Pen, c: Offset, len: Float, facingRight: Boolean, variant: Int, filled: Boolean, stripes: Boolean = false) {
    val dir = if (facingRight) 1f else -1f
    val bodyH = len * when (variant % 3) { 0 -> 0.55f; 1 -> 0.32f; else -> 0.45f }
    val bodyW = len * 0.72f
    val bodyC = Offset(c.x + dir * len * 0.08f, c.y)
    val tail = Path().apply {
        val tx = bodyC.x - dir * bodyW / 2
        moveTo(tx + dir * bodyW * 0.06f, c.y)
        lineTo(tx - dir * len * 0.26f, c.y - bodyH * 0.45f)
        lineTo(tx - dir * len * 0.26f, c.y + bodyH * 0.45f)
        close()
    }
    drawPath(tail, if (filled) p.ink else p.paper)
    drawPath(tail, p.ink, style = Stroke(p.thin))
    val tl = Offset(bodyC.x - bodyW / 2, bodyC.y - bodyH / 2)
    drawOval(if (filled) p.mid else p.paper, tl, Size(bodyW, bodyH))
    drawOval(p.ink, tl, Size(bodyW, bodyH), style = Stroke(p.thin))
    if (stripes) for (k in 1..2) {
        val x = bodyC.x - dir * bodyW * (0.05f + 0.18f * (k - 1))
        drawLine(p.ink, Offset(x, bodyC.y - bodyH * 0.38f), Offset(x, bodyC.y + bodyH * 0.38f), p.thin)
    }
    drawCircle(p.ink, bodyH * 0.09f + p.u * 0.4f, Offset(bodyC.x + dir * bodyW * 0.26f, bodyC.y - bodyH * 0.1f))
}

private fun DrawScope.blobTree(p: Pen, baseX: Float, ground: Float, h: Float, filled: Boolean = false) {
    val trunkTop = ground - h * 0.55f
    drawLine(p.ink, Offset(baseX, ground), Offset(baseX, trunkTop), p.w * 1.3f, StrokeCap.Round)
    val r = h * 0.26f
    val centers = listOf(Offset(baseX, ground - h * 0.74f), Offset(baseX - r * 0.8f, ground - h * 0.58f), Offset(baseX + r * 0.8f, ground - h * 0.6f))
    centers.forEach { drawCircle(if (filled) p.mid else p.tint, r, it) }
    centers.forEach { drawCircle(p.ink, r, it, style = Stroke(p.thin)) }
}

private fun DrawScope.pine(p: Pen, baseX: Float, ground: Float, h: Float, tiers: Int = 3, filled: Boolean = false) {
    drawLine(p.ink, Offset(baseX, ground), Offset(baseX, ground - h * 0.2f), p.w * 1.3f, StrokeCap.Round)
    for (t in 0 until tiers) {
        val bottom = ground - h * (0.16f + t * 0.24f)
        val top = bottom - h * 0.42f
        val half = h * (0.32f - t * 0.07f)
        val path = Path().apply { moveTo(baseX, top); lineTo(baseX + half, bottom); lineTo(baseX - half, bottom); close() }
        drawPath(path, if (filled) p.mid else p.tint)
        drawPath(path, p.ink, style = Stroke(p.thin))
    }
}

// ------------------------------------------------------------------------------------------ forest

private fun DrawScope.forest(p: Pen, kind: GrowthKind, stage: Int, unlocked: Int) {
    val w = size.width; val h = size.height
    val ground = h * 0.86f
    if (stage >= 5 || unlocked >= 13) {
        val hill = Path().apply {
            moveTo(0f, ground); quadraticBezierTo(w * 0.25f, ground - h * 0.22f, w * 0.5f, ground - h * 0.04f)
            quadraticBezierTo(w * 0.78f, ground - h * 0.26f, w, ground); close()
        }
        drawPath(hill, p.ink.copy(alpha = 0.07f))
    }
    drawLine(p.ink, Offset(w * 0.02f, ground), Offset(w * 0.98f, ground), p.w)
    // Collection along the ground and in the sky, in unlock order (deterministic slots).
    val slots = listOf(0.14f, 0.86f, 0.27f, 0.73f, 0.07f, 0.93f, 0.36f, 0.64f, 0.20f, 0.80f, 0.42f, 0.58f, 0.03f)
    for (i in 0 until unlocked.coerceAtMost(13)) {
        val x = w * slots[i]
        when (i % 13) {
            0, 7 -> if (kind == GrowthKind.READING) pine(p, x, ground, h * 0.26f, 2) else blobTree(p, x, ground, h * 0.26f)
            1 -> { drawCircle(p.tint, h * 0.06f, Offset(x, ground - h * 0.04f)); drawCircle(p.ink, h * 0.06f, Offset(x, ground - h * 0.04f), style = Stroke(p.thin)) }
            2, 10 -> for (k in -1..1) {
                val fx = x + k * h * 0.035f
                drawLine(p.ink, Offset(fx, ground), Offset(fx, ground - h * 0.07f), p.thin)
                drawCircle(if (k == 0) p.ink else p.mid, h * 0.017f, Offset(fx, ground - h * 0.075f))
            }
            3 -> {
                drawLine(p.ink, Offset(x, ground), Offset(x, ground - h * 0.045f), p.w)
                drawArc(p.mid, 180f, 180f, true, Offset(x - h * 0.04f, ground - h * 0.08f), Size(h * 0.08f, h * 0.07f))
                drawArc(p.ink, 180f, 180f, true, Offset(x - h * 0.04f, ground - h * 0.08f), Size(h * 0.08f, h * 0.07f), style = Stroke(p.thin))
            }
            4, 11 -> { drawOval(p.mid, Offset(x - h * 0.05f, ground - h * 0.045f), Size(h * 0.1f, h * 0.05f)); drawOval(p.ink, Offset(x - h * 0.05f, ground - h * 0.045f), Size(h * 0.1f, h * 0.05f), style = Stroke(p.thin)) }
            5, 9 -> {
                val by = h * (0.18f + 0.05f * (i % 2)); val s = h * 0.035f
                val bird = Path().apply { moveTo(x - s, by); quadraticBezierTo(x - s / 2, by - s * 0.7f, x, by); quadraticBezierTo(x + s / 2, by - s * 0.7f, x + s, by) }
                drawPath(bird, p.ink, style = Stroke(p.thin, cap = StrokeCap.Round))
            }
            6 -> { val c = Offset(w * 0.86f, h * 0.14f); drawCircle(p.ink, h * 0.055f, c, style = Stroke(p.thin)); for (k in 0 until 8) { val a = k * PI / 4; drawLine(p.ink, Offset(c.x + (h * 0.075f * cos(a)).toFloat(), c.y + (h * 0.075f * sin(a)).toFloat()), Offset(c.x + (h * 0.1f * cos(a)).toFloat(), c.y + (h * 0.1f * sin(a)).toFloat()), p.thin) } }
            8 -> for (k in 0..4) { val gx = x + (k - 2) * h * 0.018f; drawLine(p.ink, Offset(gx, ground), Offset(gx + (k - 2) * h * 0.008f, ground - h * (0.05f + 0.012f * (k % 2))), p.thin) }
            12 -> drawArc(p.ink, 200f, 140f, false, Offset(x - h * 0.2f, ground - h * 0.3f), Size(h * 0.4f, h * 0.5f), style = Stroke(p.thin))
        }
    }
    // Main subject in the centre.
    val cx = w * 0.5f
    when (stage) {
        0 -> {
            // Seed: a soil mound, the seed, and its first shoot (clearly visible even in a small scene).
            drawArc(p.tint, 180f, 180f, true, Offset(cx - h * 0.2f, ground - h * 0.09f), Size(h * 0.4f, h * 0.18f))
            drawArc(p.ink, 180f, 180f, false, Offset(cx - h * 0.2f, ground - h * 0.09f), Size(h * 0.4f, h * 0.18f), style = Stroke(p.w))
            drawOval(p.ink, Offset(cx - h * 0.05f, ground - h * 0.075f), Size(h * 0.1f, h * 0.065f))
            drawLine(p.ink, Offset(cx, ground - h * 0.07f), Offset(cx, ground - h * 0.2f), p.w, StrokeCap.Round)
            leaf(p, Offset(cx, ground - h * 0.19f), h * 0.09f, -35f, filled = true)
        }
        1 -> {
            drawLine(p.ink, Offset(cx, ground), Offset(cx, ground - h * 0.3f), p.w * 1.2f, StrokeCap.Round)
            leaf(p, Offset(cx, ground - h * 0.27f), h * 0.16f, -30f, filled = false)
            leaf(p, Offset(cx, ground - h * 0.2f), h * 0.14f, 210f, filled = true)
        }
        2 -> if (kind == GrowthKind.READING) blobTree(p, cx, ground, h * 0.36f) else pine(p, cx, ground, h * 0.38f, 2)
        3 -> if (kind == GrowthKind.READING) blobTree(p, cx, ground, h * 0.52f) else pine(p, cx, ground, h * 0.54f, 3)
        else -> {
            val big = if (stage == 5) 0.74f else 0.66f
            if (stage == 5) {
                if (kind == GrowthKind.READING) { pine(p, cx - h * 0.34f, ground, h * 0.34f, 2); pine(p, cx + h * 0.34f, ground, h * 0.36f, 2) }
                else { blobTree(p, cx - h * 0.34f, ground, h * 0.34f); blobTree(p, cx + h * 0.34f, ground, h * 0.36f) }
            }
            if (kind == GrowthKind.READING) blobTree(p, cx, ground, h * big, filled = stage == 5) else pine(p, cx, ground, h * big, 3, filled = stage == 5)
        }
    }
}

// ------------------------------------------------------------------------------------------ aquarium

private fun DrawScope.seagrass(p: Pen, x: Float, bottom: Float, h: Float, blades: Int = 3) {
    for (b in 0 until blades) {
        val bx = x + (b - (blades - 1) / 2f) * h * 0.09f
        val path = Path().apply {
            moveTo(bx, bottom)
            cubicTo(bx - h * 0.08f, bottom - h * 0.35f, bx + h * 0.08f, bottom - h * 0.6f, bx + (b % 2 - 0.5f) * h * 0.1f, bottom - h * (0.85f + 0.1f * (b % 2)))
        }
        drawPath(path, p.ink, style = Stroke(p.thin * 1.2f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.coral(p: Pen, x: Float, bottom: Float, h: Float, filled: Boolean) {
    val c = if (filled) p.mid else p.tint
    val branches = listOf(Triple(0f, 1f, 0f), Triple(-0.25f, 0.7f, -0.35f), Triple(0.25f, 0.75f, 0.35f), Triple(-0.12f, 0.45f, -0.6f), Triple(0.14f, 0.5f, 0.6f))
    for ((dx, len, lean) in branches) {
        val sx = x + dx * h * 0.3f
        val ex = sx + lean * h * 0.18f
        val ey = bottom - len * h
        drawLine(c, Offset(sx, bottom), Offset(ex, ey), h * 0.09f, StrokeCap.Round)
        drawLine(p.ink, Offset(sx, bottom), Offset(ex, ey), p.thin, StrokeCap.Round)
    }
}

private fun DrawScope.aquarium(p: Pen, kind: GrowthKind, stage: Int, unlocked: Int) {
    val w = size.width; val h = size.height
    val left = w * 0.04f; val right = w * 0.96f; val top = h * 0.06f; val bottom = h * 0.94f
    val sand = h * 0.84f
    // Tank, water line and sand.
    drawRoundRect(p.ink, Offset(left, top), Size(right - left, bottom - top), CornerRadius(p.u * 6, p.u * 6), style = Stroke(p.w))
    drawLine(p.ink, Offset(left, top + h * 0.07f), Offset(right, top + h * 0.07f), p.thin,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(p.u * 6, p.u * 4)))
    val sandPath = Path().apply {
        moveTo(left, sand)
        var x = left; var up = true
        while (x < right) { val nx = (x + w * 0.12f).coerceAtMost(right); quadraticBezierTo((x + nx) / 2, sand + (if (up) -1 else 1) * h * 0.025f, nx, sand); x = nx; up = !up }
        lineTo(right, bottom); lineTo(left, bottom); close()
    }
    drawPath(sandPath, p.ink.copy(alpha = 0.1f))
    drawLine(p.ink, Offset(left, sand), Offset(right, sand), p.thin)

    val cx = w * 0.5f
    // Stage subject (Reading: plant garden; Focus: coral reef).
    fun subject(x: Float, hh: Float, filled: Boolean) = if (kind == GrowthKind.READING) seagrass(p, x, sand, hh, 3) else coral(p, x, sand, hh, filled)
    if (stage >= 1) subject(cx - w * 0.1f, h * 0.42f, false)
    if (stage >= 2) fish(p, Offset(cx + w * 0.08f, h * 0.38f), h * 0.2f, facingRight = false, variant = if (kind == GrowthKind.READING) 0 else 1, filled = false)
    if (stage >= 3) {
        fish(p, Offset(cx - w * 0.22f, h * 0.27f), h * 0.15f, true, 2, false, stripes = true)
        fish(p, Offset(cx + w * 0.26f, h * 0.55f), h * 0.13f, false, 0, true)
    }
    if (stage >= 4) {
        // Arch rock decoration.
        val ax = cx + w * 0.18f
        drawArc(p.mid, 180f, 180f, true, Offset(ax - h * 0.14f, sand - h * 0.2f), Size(h * 0.28f, h * 0.4f))
        drawArc(p.ink, 180f, 180f, true, Offset(ax - h * 0.14f, sand - h * 0.2f), Size(h * 0.28f, h * 0.4f), style = Stroke(p.thin))
        drawArc(p.paper, 180f, 180f, true, Offset(ax - h * 0.06f, sand - h * 0.1f), Size(h * 0.12f, h * 0.2f))
        drawArc(p.ink, 180f, 180f, false, Offset(ax - h * 0.06f, sand - h * 0.1f), Size(h * 0.12f, h * 0.2f), style = Stroke(p.thin))
    }
    if (stage >= 5) {
        subject(cx + w * 0.36f, h * 0.36f, true)
        fish(p, Offset(cx - w * 0.05f, h * 0.2f), h * 0.12f, true, 1, true)
        subject(cx - w * 0.38f, h * 0.3f, true)
    }
    if (stage == 0) {
        for (k in 0..2) drawCircle(p.ink, h * (0.012f + 0.006f * k), Offset(cx, sand - h * (0.08f + 0.1f * k)), style = Stroke(p.thin))
    }
    // Collection (unlock order).
    val rng = Random(7 + kind.ordinal)
    for (i in 0 until unlocked.coerceAtMost(13)) {
        val x = left + (right - left) * (0.08f + 0.84f * rng.nextFloat())
        val y = top + h * 0.14f + (sand - top - h * 0.24f) * rng.nextFloat()
        when (i) {
            0, 3, 6, 9, 12 -> fish(p, Offset(x, y), h * (0.1f + 0.02f * (i % 3)), facingRight = i % 2 == 0, variant = i, filled = i % 3 == 0, stripes = i == 6)
            1, 8 -> seagrass(p, left + (right - left) * (if (i == 1) 0.1f else 0.9f), sand, h * 0.3f, 2)
            2, 11 -> { val sx = left + (right - left) * (if (i == 2) 0.3f else 0.62f); drawArc(p.tint, 180f, 180f, true, Offset(sx - h * 0.04f, sand - h * 0.04f), Size(h * 0.08f, h * 0.08f)); drawArc(p.ink, 180f, 180f, true, Offset(sx - h * 0.04f, sand - h * 0.04f), Size(h * 0.08f, h * 0.08f), style = Stroke(p.thin)); for (k in -1..1) drawLine(p.ink, Offset(sx, sand), Offset(sx + k * h * 0.025f, sand - h * 0.035f), p.thin * 0.8f) }
            4 -> for (k in 0..3) drawCircle(p.ink, h * (0.01f + 0.004f * k), Offset(x, y - k * h * 0.05f), style = Stroke(p.thin))
            5 -> { val sx = left + (right - left) * 0.78f; drawOval(p.mid, Offset(sx - h * 0.06f, sand - h * 0.05f), Size(h * 0.12f, h * 0.06f)); drawOval(p.ink, Offset(sx - h * 0.06f, sand - h * 0.05f), Size(h * 0.12f, h * 0.06f), style = Stroke(p.thin)) }
            7 -> star(p, Offset(left + (right - left) * 0.22f, sand - h * 0.025f), h * 0.04f, filled = false, points = 5)
            10 -> { val sx = left + (right - left) * 0.45f; drawArc(p.mid, 180f, 180f, true, Offset(sx - h * 0.04f, sand - h * 0.04f), Size(h * 0.08f, h * 0.06f)); drawLine(p.ink, Offset(sx - h * 0.05f, sand - h * 0.04f), Offset(sx - h * 0.07f, sand - h * 0.07f), p.thin); drawLine(p.ink, Offset(sx + h * 0.05f, sand - h * 0.04f), Offset(sx + h * 0.07f, sand - h * 0.07f), p.thin) }
        }
    }
}

// ------------------------------------------------------------------------------------------ cosmic

private fun DrawScope.planet(p: Pen, c: Offset, r: Float, ring: Boolean, filled: Boolean) {
    drawCircle(if (filled) p.mid else p.tint, r, c)
    drawCircle(p.ink, r, c, style = Stroke(p.thin))
    if (ring) rotate(-18f, c) {
        drawOval(p.ink, Offset(c.x - r * 1.8f, c.y - r * 0.45f), Size(r * 3.6f, r * 0.9f), style = Stroke(p.thin))
        drawArc(if (filled) p.mid else p.tint, 180f, 180f, true, Offset(c.x - r, c.y - r), Size(r * 2, r * 2))
        drawArc(p.ink, 180f, 180f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(p.thin))
    }
}

private fun DrawScope.constellation(p: Pen, pts: List<Offset>, r: Float) {
    for (i in 0 until pts.size - 1) drawLine(p.ink.copy(alpha = 0.55f), pts[i], pts[i + 1], p.thin * 0.8f,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(p.u * 3, p.u * 3)))
    pts.forEachIndexed { i, o -> star(p, o, r * (if (i % 2 == 0) 1f else 0.75f), filled = true) }
}

private fun DrawScope.farm(p: Pen, kind: GrowthKind, stage: Int, unlocked: Int) {
    val w = size.width; val h = size.height
    val ground = h * 0.78f
    drawLine(p.ink, Offset(0f, ground), Offset(w, ground), p.w)
    // Fence along the back from stage 1.
    if (stage >= 1) {
        val fy = ground - h * 0.16f
        drawLine(p.ink, Offset(w * 0.04f, fy), Offset(w * 0.96f, fy), p.thin)
        drawLine(p.ink, Offset(w * 0.04f, fy + h * 0.07f), Offset(w * 0.96f, fy + h * 0.07f), p.thin)
        var x = w * 0.04f
        while (x <= w * 0.97f) { drawLine(p.ink, Offset(x, fy - h * 0.03f), Offset(x, ground), p.thin); x += w * 0.08f }
    }
    // Barn from stage 2.
    if (stage >= 2) {
        val bx = if (kind == GrowthKind.READING) w * 0.18f else w * 0.72f
        val bw = h * 0.36f; val bh = h * 0.3f
        drawRect(p.paper, Offset(bx - bw / 2, ground - bh), Size(bw, bh))
        drawRect(p.ink, Offset(bx - bw / 2, ground - bh), Size(bw, bh), style = Stroke(p.w))
        val roof = Path().apply { moveTo(bx - bw * 0.6f, ground - bh); lineTo(bx, ground - bh * 1.6f); lineTo(bx + bw * 0.6f, ground - bh); close() }
        drawPath(roof, if (stage >= 4) p.mid else p.paper); drawPath(roof, p.ink, style = Stroke(p.w))
        drawRect(p.ink, Offset(bx - bw * 0.18f, ground - bh * 0.6f), Size(bw * 0.36f, bh * 0.6f), style = Stroke(p.thin))
    }
    // Animals: woolly sheep (Reading) or round hens (Focus); more with each stage and milestone.
    val n = (stage + unlocked / 2).coerceAtMost(9)
    for (i in 0 until n) {
        val x = w * (0.32f + (i % 5) * 0.12f) + (i / 5) * w * 0.06f
        val y = ground - h * 0.02f - (i / 5) * h * 0.05f
        if (kind == GrowthKind.READING) {
            val r = h * 0.055f
            drawOval(if (i % 3 == 0) p.tint else p.paper, Offset(x - r * 1.3f, y - r * 1.7f), Size(r * 2.6f, r * 1.6f))
            drawOval(p.ink, Offset(x - r * 1.3f, y - r * 1.7f), Size(r * 2.6f, r * 1.6f), style = Stroke(p.thin))
            drawCircle(p.ink, r * 0.45f, Offset(x + r * 1.35f, y - r * 1.25f))
            drawLine(p.ink, Offset(x - r * 0.6f, y - r * 0.2f), Offset(x - r * 0.6f, y), p.thin)
            drawLine(p.ink, Offset(x + r * 0.6f, y - r * 0.2f), Offset(x + r * 0.6f, y), p.thin)
        } else {
            val r = h * 0.045f
            drawCircle(if (i % 2 == 0) p.paper else p.tint, r, Offset(x, y - r))
            drawCircle(p.ink, r, Offset(x, y - r), style = Stroke(p.thin))
            drawCircle(p.ink, r * 0.18f, Offset(x + r * 0.45f, y - r * 1.3f))
        }
    }
    if (stage == 0) {
        // A single egg waiting in the grass.
        val r = h * 0.05f
        drawOval(p.ink, Offset(w / 2 - r * 0.8f, ground - r * 2f), Size(r * 1.6f, r * 2f), style = Stroke(p.w))
    }
}
