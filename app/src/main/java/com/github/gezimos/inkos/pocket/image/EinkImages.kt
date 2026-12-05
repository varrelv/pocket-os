package com.github.gezimos.inkos.pocket.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.github.gezimos.inkos.pocket.PocketPrefs
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Shared E-Ink image pipeline for every Pocket OS cover surface (carousel, library, insights, wallpaper).
 *
 * Source covers are kept untouched (a colour thumbnail extracted from the EPUB). Each surface asks for a
 * width bucket; the result is processed once per (source, size, preset, pipeline version) and cached on
 * disk + in a small memory LRU, so screens never re-process the same cover.
 *
 * Steps, tuned for a 16-level E-Ink panel:
 *  1. Resample to the target size (no upscaling).
 *  2. Luminance (Rec. 601 weights, as the panel shows perceived brightness).
 *  3. Soft auto-levels: 0.5 % / 99.5 % percentiles, limited so light covers don't wash out and dark ones keep shadows.
 *  4. Adaptive gamma (darker covers get more midtone lift) + a small black-point lift: E-Ink blacks are deep.
 *  5. Gentle unsharp mask for small sizes only (more for High Detail).
 *  6. Error-diffusion to the panel's 16 grey levels with damped error, so gradients don't band and small type stays clean.
 */
object EinkImages {
    private const val PIPELINE_VERSION = 2
    private const val LEVELS = 16

    enum class Preset(val label: String, val gamma: Float, val lift: Float, val stretch: Float, val sharpen: Float, val diffusion: Float) {
        STANDARD("Standard", 0.74f, 0.06f, 0.62f, 0.35f, 0.65f),
        LIGHT("Light", 0.62f, 0.10f, 0.55f, 0.30f, 0.60f),
        HIGH_DETAIL("High Detail", 0.86f, 0.03f, 0.85f, 0.70f, 0.85f)
    }

    fun preset(ctx: Context): Preset = PocketPrefs.enum(ctx, "image_preset", Preset.STANDARD)

    /** Width buckets keep the number of cached variants small. */
    fun bucket(px: Int): Int = when {
        px <= 160 -> 160
        px <= 320 -> 320
        px <= 480 -> 480
        else -> 720
    }

    private object Mem {
        private val map = object : LinkedHashMap<String, Bitmap>(24, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 36
        }
        @Synchronized fun get(k: String) = map[k]
        @Synchronized fun put(k: String, v: Bitmap) { map[k] = v }
        @Synchronized fun clear() = map.clear()
    }

    fun memoryKey(src: String, widthPx: Int, preset: Preset) = "$src|${File(src).lastModified()}|${bucket(widthPx)}|${preset.name}"
    fun fromMemory(src: String, widthPx: Int, preset: Preset): Bitmap? = Mem.get(memoryKey(src, widthPx, preset))

    /** Returns the optimized cover for [src] at about [widthPx] wide. Call off the main thread. */
    fun cover(ctx: Context, src: String, widthPx: Int, preset: Preset = preset(ctx)): Bitmap? {
        val key = memoryKey(src, widthPx, preset)
        Mem.get(key)?.let { return it }
        val srcFile = File(src)
        if (!srcFile.isFile) return null
        val w = bucket(widthPx)
        val out = File(dir(ctx), "${hash("$src|${srcFile.lastModified()}|${srcFile.length()}")}_${preset.name}_${w}_v$PIPELINE_VERSION.png")
        if (out.isFile) {
            BitmapFactory.decodeFile(out.path)?.let { Mem.put(key, it); return it }
        }
        return try {
            val decoded = decodeAtMost(srcFile, w) ?: return null
            val tw = min(w, decoded.width) // never upscale
            val th = (decoded.height.toFloat() * tw / decoded.width).roundToInt().coerceAtLeast(1)
            val scaled = if (tw == decoded.width) decoded else Bitmap.createScaledBitmap(decoded, tw, th, true).also { decoded.recycle() }
            val result = process(scaled, preset, sharpenScale = if (tw <= 320) 1f else 0.6f)
            if (result !== scaled) scaled.recycle()
            FileOutputStream(out).use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Mem.put(key, result)
            result
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Full-screen composition for the wallpaper / sleep screen, processed with the same pipeline. */
    fun wallpaper(ctx: Context, src: String, preset: Preset = preset(ctx)): Bitmap? {
        val (sw, sh) = screenSize(ctx)
        val decoded = decodeAtMost(File(src), sw) ?: return null
        val canvasBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val c = Canvas(canvasBmp)
        c.drawColor(Color.WHITE)
        val fill = max(sw.toFloat() / decoded.width, sh.toFloat() / decoded.height)
        val fit = min(sw.toFloat() / decoded.width, sh.toFloat() / decoded.height)
        // Fill the screen when that crops at most 12 % per side; otherwise fit (no stretching, minimal margins).
        val cropX = 1f - sw / (decoded.width * fill)
        val cropY = 1f - sh / (decoded.height * fill)
        val scale = if (max(cropX, cropY) <= 0.24f) fill else fit
        val dw = (decoded.width * scale).roundToInt()
        val dh = (decoded.height * scale).roundToInt()
        val left = (sw - dw) / 2
        val top = (sh - dh) / 2
        c.drawBitmap(decoded, null, Rect(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        decoded.recycle()
        val out = process(canvasBmp, preset, sharpenScale = 0.5f)
        if (out !== canvasBmp) canvasBmp.recycle()
        return out
    }

    fun screenSize(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    fun clearCache(ctx: Context) {
        Mem.clear()
        dir(ctx).deleteRecursively()
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "pocket_eink").apply { mkdirs() }

    private fun decodeAtMost(f: File, targetW: Int): Bitmap? {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, b)
        if (b.outWidth <= 0) return null
        var sample = 1
        while (b.outWidth / (sample * 2) >= targetW) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
    }

    /** The tone pipeline. Pure function of pixels + preset; exposed for unit tests via [processLuma]. */
    fun process(src: Bitmap, preset: Preset, sharpenScale: Float = 1f): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val lum = FloatArray(w * h) { i ->
            val c = px[i]
            (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f
        }
        val outLum = processLuma(lum, w, h, preset, sharpenScale)
        for (i in px.indices) {
            val v = (outLum[i] * 255f).roundToInt().coerceIn(0, 255)
            px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    fun processLuma(lum: FloatArray, w: Int, h: Int, p: Preset, sharpenScale: Float = 1f): FloatArray {
        val n = lum.size
        // Soft auto-levels from the histogram.
        val hist = IntArray(256)
        var sum = 0f
        for (v in lum) { hist[(v * 255).toInt().coerceIn(0, 255)]++; sum += v }
        val mean = sum / n
        fun pct(q: Float): Float {
            val target = (n * q).toInt(); var acc = 0
            for (i in 0..255) { acc += hist[i]; if (acc > target) return i / 255f }
            return 1f
        }
        val lo = min(pct(0.005f), 0.16f)
        val hi = max(pct(0.995f), 0.86f)
        val lo2 = lo * p.stretch
        val hi2 = 1f - (1f - hi) * p.stretch
        val range = max(hi2 - lo2, 0.2f)
        // Darker covers get more midtone lift; light covers are left close to linear.
        val gamma = (p.gamma * (if (mean < 0.35f) 0.88f else if (mean > 0.7f) 1.1f else 1f)).coerceIn(0.5f, 1f)
        val out = FloatArray(n)
        for (i in 0 until n) {
            val v = ((lum[i] - lo2) / range).coerceIn(0f, 1f).pow(gamma)
            out[i] = p.lift + v * (1f - p.lift)
        }
        // Unsharp mask (3x3 box blur), only as much as the preset and size allow.
        val amount = p.sharpen * sharpenScale
        if (amount > 0.01f && w > 2 && h > 2) {
            val blur = FloatArray(n)
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f; var c = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx in 0 until w && yy in 0 until h) { s += out[yy * w + xx]; c++ }
                }
                blur[y * w + x] = s / c
            }
            for (i in 0 until n) out[i] = (out[i] + amount * (out[i] - blur[i])).coerceIn(0f, 1f)
        }
        // Damped Floyd–Steinberg to 16 levels.
        val q = LEVELS - 1f
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val old = out[i].coerceIn(0f, 1f)
            val new = (old * q).roundToInt() / q
            out[i] = new
            val err = (old - new) * p.diffusion
            if (x + 1 < w) out[i + 1] += err * 7f / 16f
            if (y + 1 < h) {
                if (x > 0) out[i + w - 1] += err * 3f / 16f
                out[i + w] += err * 5f / 16f
                if (x + 1 < w) out[i + w + 1] += err * 1f / 16f
            }
        }
        return out
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)
}
