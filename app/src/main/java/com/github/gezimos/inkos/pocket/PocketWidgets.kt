package com.github.gezimos.inkos.pocket

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small LRU of decoded cover thumbnails so carousel and library don't decode twice. */
private object CoverCache {
    private val map = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 48
    }
    @Synchronized fun get(k: String) = map[k]
    @Synchronized fun put(k: String, v: ImageBitmap) { map[k] = v }
}

/**
 * Book cover: cached grayscale thumbnail, or a typographic fallback (bold title in a frame).
 * Always a 2:3 frame; the image is cropped, never stretched.
 */
@Composable
fun BookCover(
    coverFile: String?,
    title: String,
    ink: Color,
    paper: Color,
    modifier: Modifier = Modifier,
    border: Dp = 2.dp,
    titleSize: TextUnit = 16.sp
) {
    val img by produceState<ImageBitmap?>(initialValue = coverFile?.let { CoverCache.get(it) }, coverFile) {
        if (value == null && coverFile != null) {
            value = withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(coverFile)?.asImageBitmap() }.getOrNull()
            }?.also { CoverCache.put(coverFile, it) }
        }
    }
    // Real covers can go frameless; the typographic fallback always keeps a thin frame.
    val frame = if (img == null && border < 1.5.dp) 1.5.dp else border
    Box(
        modifier = modifier
            .background(paper)
            .then(if (frame > 0.dp) Modifier.border(frame, ink, RoundedCornerShape(2.dp)) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val bmp = img
        if (bmp != null) {
            Image(bmp, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().padding(frame))
        } else {
            Text(
                title,
                color = ink,
                fontSize = titleSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                lineHeight = titleSize * 1.15f,
                modifier = Modifier.padding(8.dp)
            )
        }
    }
}

/**
 * Battery indicator drawn as a real battery glyph: outlined body, terminal nub,
 * fill proportional to level, bolt when charging, percentage beside it.
 */
@Composable
fun BatteryIndicator(levelText: String, charging: Boolean, ink: Color, paper: Color) {
    val level = levelText.filter { it.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$level%",
            color = ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(end = 6.dp)
        )
        Canvas(modifier = Modifier.width(30.dp).size(width = 30.dp, height = 15.dp)) {
            val stroke = 1.6.dp.toPx()
            val nubW = 2.5.dp.toPx()
            val bodyW = size.width - nubW
            val r = 2.5.dp.toPx()
            // body outline
            drawRoundRect(
                color = ink,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(bodyW - stroke, size.height - stroke),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = stroke)
            )
            // terminal nub
            val nubH = size.height * 0.42f
            drawRoundRect(
                color = ink,
                topLeft = Offset(bodyW, (size.height - nubH) / 2),
                size = Size(nubW, nubH),
                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
            )
            // fill
            val inset = stroke + 1.5.dp.toPx()
            val innerW = bodyW - inset * 2
            val fillW = innerW * level / 100f
            if (fillW > 0f) {
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(inset, inset),
                    size = Size(fillW, size.height - inset * 2),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }
            if (charging) {
                // bolt in the paper colour with an ink outline so it reads on any fill level
                val cx = bodyW / 2; val h = size.height
                val bolt = Path().apply {
                    moveTo(cx + h * 0.10f, h * 0.12f)
                    lineTo(cx - h * 0.28f, h * 0.56f)
                    lineTo(cx - h * 0.02f, h * 0.56f)
                    lineTo(cx - h * 0.12f, h * 0.88f)
                    lineTo(cx + h * 0.28f, h * 0.44f)
                    lineTo(cx + h * 0.02f, h * 0.44f)
                    close()
                }
                drawPath(bolt, paper)
                drawPath(bolt, ink, style = Stroke(width = 1.dp.toPx()))
            }
        }
    }
}
