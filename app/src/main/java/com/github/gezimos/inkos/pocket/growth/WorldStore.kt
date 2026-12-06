package com.github.gezimos.inkos.pocket.growth

import android.content.Context
import com.github.gezimos.inkos.pocket.PocketPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.LocalDate

/**
 * The live Growth world on this S4, built from the existing engine's output (GrowthCache) and the selected theme.
 * Nothing here awards points: world points = Reading points + Focus points, exactly as the engine computed them.
 * Pocket OS screens and the Pocket Hub API both read [current], so they always show the same world.
 */
object WorldStore {
    data class Live(
        val world: GrowthWorld.State,
        val readingPoints: Int,
        val focusPoints: Int,
        val weekPoints: Int,
        val todayPoints: Int,
        val today: List<GrowthWorld.Event>,
        val week: List<GrowthWorld.Event>,
        val updatedAt: Long
    ) {
        /** Latest visible change: today's if any, otherwise this week's. */
        val latest: String? get() = GrowthWorld.headline(world.theme, today.ifEmpty { week })
    }

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live.asStateFlow()

    /** Persisted once per install, so the same progress always gives the same composition. */
    @Synchronized
    fun seed(ctx: Context): Long {
        val s = PocketPrefs.str(ctx, "world_seed", "")
        s.toLongOrNull()?.let { return it }
        val n = SecureRandom().nextLong() and 0x7fffffffffffL
        PocketPrefs.put(ctx, "world_seed", n.toString())
        return n
    }

    fun seasonsOn(ctx: Context) = PocketPrefs.bool(ctx, "world_seasons", false)
    fun season(ctx: Context, d: LocalDate = LocalDate.now()) = if (seasonsOn(ctx)) GrowthWorld.seasonOf(d) else "summer"

    /** Builds the current world. Call off the main thread (reading growth may re-read KOReader's statistics). */
    fun refresh(ctx: Context, theme: GrowthTheme = GrowthTheme.selected(ctx)): Live {
        val r = GrowthCache.reading(ctx)
        val f = GrowthCache.focus(ctx)
        return compose(ctx, theme, r, f).also { _live.value = it }
    }

    /** Same as [refresh] but reuses the cached engine output; cheap enough for a theme switch. */
    fun rebuild(ctx: Context, theme: GrowthTheme): Live? {
        val s = GrowthCache.snapshot.value
        if (s.reading == null && s.focus == null) return null
        return compose(ctx, theme, s.reading, s.focus).also { _live.value = it }
    }

    private fun compose(ctx: Context, theme: GrowthTheme, r: GrowthState?, f: GrowthState?): Live {
        val seed = seed(ctx)
        val points = (r?.points ?: 0) + (f?.points ?: 0)
        val week = (r?.weekPoints ?: 0) + (f?.weekPoints ?: 0)
        val today = (r?.todayPoints ?: 0) + (f?.todayPoints ?: 0)
        val world = GrowthWorld.build(theme, points, seed, season(ctx))
        return Live(world, r?.points ?: 0, f?.points ?: 0, week, today,
            GrowthWorld.events(theme, seed, points - today, points),
            GrowthWorld.events(theme, seed, points - week, points),
            System.currentTimeMillis())
    }

    // ---------------------------------------------------------------- JSON (Pocket Hub + recap history)

    fun objectsJson(w: GrowthWorld.State): JSONArray {
        val a = JSONArray()
        w.objects.forEach { o ->
            a.put(JSONObject().put("id", o.id).put("family", o.family).put("sprite", o.sprite).put("x", o.x).put("y", o.y)
                .put("layer", o.layer).put("flip", o.flip).put("stage", o.stage).put("stages", o.stages).put("label", o.label))
        }
        return a
    }

    fun worldJson(w: GrowthWorld.State): JSONObject = JSONObject()
        .put("algorithm", GrowthWorld.ALGORITHM).put("theme", w.theme.id).put("seed", w.seed.toString())
        .put("points", w.points).put("stage", w.stage).put("stageName", w.stageName).put("season", w.season)
        .put("size", JSONArray().put(GrowthWorld.W).put(GrowthWorld.H))
        .put("nextUnlockAt", w.nextUnlockAt ?: JSONObject.NULL).put("pointsToNext", w.pointsToNext ?: JSONObject.NULL)
        .put("nextLabel", w.nextLabel ?: JSONObject.NULL)
        .put("objects", objectsJson(w))

    /** A stored world (recap history) back into a drawable state. Objects are taken as stored, never recomputed. */
    fun fromJson(o: JSONObject): GrowthWorld.State {
        val a = o.optJSONArray("objects") ?: JSONArray()
        val objs = (0 until a.length()).map { i ->
            val x = a.getJSONObject(i)
            GrowthWorld.Obj(x.getString("id"), x.optString("family"), x.getString("sprite"), x.getInt("x"), x.getInt("y"), x.optInt("layer"),
                x.optBoolean("flip"), x.optInt("stage", 1), x.optInt("stages", 1), 0, x.optString("label"))
        }
        val theme = GrowthTheme.fromId(o.optString("theme"))
        return GrowthWorld.State(theme, o.optString("seed").toLongOrNull() ?: 0L, o.optInt("points"), o.optInt("stage"),
            o.optString("stageName", GrowthWorld.stageName(theme, o.optInt("stage"))), o.optString("season", "summer"), objs, null, null)
    }

    fun eventsJson(ev: List<GrowthWorld.Event>): JSONArray {
        val a = JSONArray()
        ev.forEach { a.put(JSONObject().put("kind", it.kind).put("id", it.objectId).put("label", it.label).put("at", it.at)) }
        return a
    }

    fun liveJson(l: Live): JSONObject = worldJson(l.world)
        .put("readingPoints", l.readingPoints).put("focusPoints", l.focusPoints)
        .put("weekPoints", l.weekPoints).put("todayPoints", l.todayPoints)
        .put("today", eventsJson(l.today)).put("week", eventsJson(l.week))
        .put("latest", l.latest ?: JSONObject.NULL).put("updatedAt", l.updatedAt)
}
