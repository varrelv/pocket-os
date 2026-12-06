package com.github.gezimos.inkos.pocket.growth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Draws a [GrowthWorld.State] from the sprite manifest. The S4 uses the E-Ink sprite set (posterised greys with
 * a black edge); Pocket Hub and recap stories use the colour set of the same manifest, so both show one world.
 * The 240 x 180 world is rendered once per state into a small bitmap and shown with nearest-neighbour scaling:
 * no blur, no animation, one E-Ink refresh per change.
 */
object WorldRenderer {
    class Sprite(val img: String, val x: Int, val y: Int, val w: Int, val h: Int, val ax: Int, val ay: Int, val scale: Int)
    class Manifest(val sprites: Map<String, Sprite>, val backgrounds: Map<String, String>)

    @Volatile private var manifest: Manifest? = null
    @Volatile private var missing = false
    private val images = HashMap<String, Bitmap?>()
    private val rendered = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 6
    }

    /** False when the APK was built without the licensed sprite packs (then the line-art scene is used). */
    fun available(ctx: Context): Boolean = manifest(ctx) != null

    @Synchronized
    fun manifest(ctx: Context): Manifest? {
        manifest?.let { return it }
        if (missing) return null
        return try {
            val o = JSONObject(ctx.assets.open("world/manifest.json").use { it.readBytes().toString(Charsets.UTF_8) })
            val sp = HashMap<String, Sprite>()
            val so = o.getJSONObject("sprites")
            so.keys().forEach { k ->
                val s = so.getJSONObject(k)
                sp[k] = Sprite(s.getString("img"), s.getInt("x"), s.getInt("y"), s.getInt("w"), s.getInt("h"), s.getInt("ax"), s.getInt("ay"), s.optInt("scale", 1))
            }
            val bo = o.getJSONObject("backgrounds")
            val bg = HashMap<String, String>(); bo.keys().forEach { bg[it] = bo.getString(it) }
            Manifest(sp, bg).also { manifest = it }
        } catch (_: Exception) { missing = true; null }
    }

    @Synchronized
    private fun image(ctx: Context, set: String, rel: String): Bitmap? = images.getOrPut("$set/$rel") {
        try { ctx.assets.open("world/$set/$rel").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) } } catch (_: Exception) { null }
    }

    /** Renders the world at 1x (240 x 180), or null when no sprite set is bundled. */
    @Synchronized
    fun render(ctx: Context, w: GrowthWorld.State, eink: Boolean = true): Bitmap? {
        val m = manifest(ctx) ?: return null
        val set = if (eink) "eink" else "color"
        val key = "$set|${w.theme.id}|${w.seed}|${w.points}|${w.season}"
        rendered[key]?.let { return it }
        val out = Bitmap.createBitmap(GrowthWorld.W, GrowthWorld.H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        m.backgrounds[w.theme.id]?.let { rel -> image(ctx, set, rel)?.let { c.drawBitmap(it, 0f, 0f, paint) } }
        for (o in w.objects) {
            val s = m.sprites[o.sprite] ?: continue
            val src = image(ctx, set, s.img) ?: continue
            val dw = s.w * s.scale; val dh = s.h * s.scale
            val ax = if (o.flip) dw - s.ax * s.scale else s.ax * s.scale
            val left = o.x - ax; val top = o.y - s.ay * s.scale
            if (o.flip) {
                c.save(); c.scale(-1f, 1f, left + dw / 2f, 0f)
                c.drawBitmap(src, Rect(s.x, s.y, s.x + s.w, s.y + s.h), Rect(left, top, left + dw, top + dh), paint)
                c.restore()
            } else c.drawBitmap(src, Rect(s.x, s.y, s.x + s.w, s.y + s.h), Rect(left, top, left + dw, top + dh), paint)
        }
        rendered[key] = out
        return out
    }

    /** Integer nearest-neighbour upscale, for exports (recap stories, Pocket Hub PNG). */
    fun scaled(b: Bitmap, factor: Int): Bitmap {
        val m = Matrix().apply { setScale(factor.toFloat(), factor.toFloat()) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, false)
    }
}

/**
 * The world as a Compose element (4:3). Falls back to the Build 10 line-art scene when the sprite set is absent,
 * so builds without the private packs still work.
 */
@Composable
fun WorldImage(state: GrowthWorld.State, ink: Color, paper: Color, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var none by remember { mutableStateOf(false) }
    LaunchedEffect(state.theme, state.points, state.seed, state.season) {
        val b = withContext(Dispatchers.Default) { WorldRenderer.render(ctx, state) }
        if (b == null) none = true else bmp = b
    }
    Box(modifier.aspectRatio(GrowthWorld.W / GrowthWorld.H.toFloat())) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), contentDescription = state.stageName, contentScale = ContentScale.FillBounds,
            filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
        else if (none) GrowthScene(state.theme, GrowthKind.READING, state.stage, state.objects.size / 4, ink, paper, Modifier.fillMaxSize())
    }
}

/** The selected theme, observed: every screen recomposes the moment a theme is chosen anywhere. */
@Composable
fun rememberGrowthTheme(): GrowthTheme {
    val ctx = LocalContext.current
    val t by GrowthThemeState.get(ctx).collectAsState()
    return t
}

/** The live world (shared by every Pocket OS screen), refreshed off the main thread when the theme or data changes. */
@Composable
fun rememberLiveWorld(refreshKey: Any? = null): WorldStore.Live? {
    val ctx = LocalContext.current
    val theme = rememberGrowthTheme()
    val live by WorldStore.live.collectAsState()
    val cfg = com.github.gezimos.inkos.pocket.rememberPocketConfig() // seasons preference
    LaunchedEffect(theme, cfg) { withContext(Dispatchers.Default) { WorldStore.rebuild(ctx, theme) } }
    LaunchedEffect(theme, refreshKey) { withContext(Dispatchers.IO) { runCatching { WorldStore.refresh(ctx, theme) } } }
    return live?.takeIf { it.world.theme == theme }
}
