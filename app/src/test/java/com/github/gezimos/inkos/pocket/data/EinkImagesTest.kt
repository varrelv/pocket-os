package com.github.gezimos.inkos.pocket.data

import com.github.gezimos.inkos.pocket.image.EinkImages
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class EinkImagesTest {
    private val w = 60
    private val h = 90

    private fun mean(a: FloatArray) = a.average().toFloat()

    @Test
    fun darkCoverGetsLighterButKeepsShadows() {
        // Dark cover: mostly 0.08..0.30 with a bright title band.
        val src = FloatArray(w * h) { i -> val y = i / w; if (y in 20..28) 0.9f else 0.08f + 0.22f * ((i % w) / w.toFloat()) }
        val out = EinkImages.processLuma(src, w, h, EinkImages.Preset.STANDARD, 0f)
        assertTrue("lighter", mean(out) > mean(src) + 0.08f)
        assertTrue("shadows not lifted to grey", out.minOrNull()!! < 0.2f)
    }

    @Test
    fun lightCoverIsNotWashedOut() {
        val src = FloatArray(w * h) { i -> 0.75f + 0.2f * ((i % w) / w.toFloat()) }
        val out = EinkImages.processLuma(src, w, h, EinkImages.Preset.STANDARD, 0f)
        assertTrue("not washed out", mean(out) < 0.97f)
        assertTrue("tonal separation kept", out.maxOrNull()!! - out.minOrNull()!! > 0.1f)
    }

    @Test
    fun outputUsesSixteenLevels() {
        val src = FloatArray(w * h) { i -> (i % w) / w.toFloat() }
        for (p in EinkImages.Preset.entries) {
            val out = EinkImages.processLuma(src, w, h, p, 0.5f)
            for (v in out) assertTrue(abs(v * 15f - (v * 15f).roundToInt()) < 1e-4f)
        }
    }

    @Test
    fun lightPresetIsBrighterThanStandard() {
        val src = FloatArray(w * h) { i -> 0.1f + 0.5f * ((i % w) / w.toFloat()) }
        val s = mean(EinkImages.processLuma(src, w, h, EinkImages.Preset.STANDARD, 0f))
        val l = mean(EinkImages.processLuma(src, w, h, EinkImages.Preset.LIGHT, 0f))
        assertTrue(l > s)
    }
}
