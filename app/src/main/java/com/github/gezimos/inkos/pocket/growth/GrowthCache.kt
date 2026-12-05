package com.github.gezimos.inkos.pocket.growth

import android.content.Context
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.insights.InsightsState
import com.github.gezimos.inkos.pocket.insights.KoStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Last computed growth result, for places that should not re-read KOReader's database on every draw
 * (Home indicator, Pocket Hub API). It is a cache of the engine's output, never a second engine:
 * it is overwritten whenever the engine runs.
 */
object GrowthCache {
    data class Snapshot(val reading: GrowthState?, val focus: GrowthState?, val readingAt: Long, val focusAt: Long)

    private val _snap = MutableStateFlow(Snapshot(null, null, 0, 0))
    val snapshot: StateFlow<Snapshot> = _snap.asStateFlow()

    fun storeReading(ctx: Context, g: GrowthState) {
        _snap.value = _snap.value.copy(reading = g, readingAt = System.currentTimeMillis())
        PocketPrefs.put(ctx, "growth_reading_stage", g.stage)
    }

    fun storeFocus(g: GrowthState) { _snap.value = _snap.value.copy(focus = g, focusAt = System.currentTimeMillis()) }

    /** Reading growth, recomputed from KOReader if the cached value is older than [maxAgeMs]. Call off the main thread. */
    fun reading(ctx: Context, maxAgeMs: Long = 10 * 60_000L): GrowthState? {
        val s = _snap.value
        if (s.reading != null && System.currentTimeMillis() - s.readingAt < maxAgeMs) return s.reading
        val st = KoStats.load(ctx)
        return if (st is InsightsState.Ready) GrowthData.readingState(st.data).also { storeReading(ctx, it) } else s.reading
    }

    /** Focus growth is cheap (Pocket OS database): always fresh. */
    fun focus(ctx: Context): GrowthState = GrowthData.focusState(ctx).also { storeFocus(it) }

    /** Last stage seen, for an instant first draw on Home before the cache is filled. */
    fun lastReadingStage(ctx: Context): Int = PocketPrefs.int(ctx, "growth_reading_stage", -1)
}
