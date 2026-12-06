package com.github.gezimos.inkos.pocket.growth

import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The canonical Growth world: what the user's world looks like for a given amount of earned growth.
 *
 * Pure and deterministic. The world is a function of (theme, world points, seed, season) only:
 *  - World points are the sum of the existing engine's Reading and Focus points (GrowthRules). There is no
 *    second points engine: this file only decides how earned points are shown.
 *  - Every theme has a fixed, ordered plan of objects. Each object unlocks at a points threshold and then grows
 *    through its own stages at later thresholds. Points never go down, so objects never disappear or regress.
 *  - Positions come from a persisted seed and are fixed per object, so an object stays where it is and keeps its
 *    identity (same tree variant, same animal) as it grows, and the same inputs always give the same picture.
 *  - Historical weeks are rendered from the points earned up to that week, never from today's world.
 *
 * Coordinates are in the 240 x 180 logical world (S4 draws it at 2x, Pocket Hub at any pixel-perfect scale).
 */
object GrowthWorld {
    const val W = 240
    const val H = 180
    const val ALGORITHM = 1

    data class Obj(
        val id: String,          // stable identity, e.g. "forest.07"
        val family: String,      // oak, pine, fish, chicken, ...
        val sprite: String,      // manifest sprite id for the current stage (and season)
        val x: Int, val y: Int,  // anchor point in world coordinates
        val layer: Int,          // draw order (back to front)
        val flip: Boolean,
        val stage: Int,          // 1-based growth stage
        val stages: Int,
        val unlockAt: Int,
        val label: String        // "an oak sapling", "a young oak", "a neon tetra" ...
    )

    data class State(
        val theme: GrowthTheme,
        val seed: Long,
        val points: Int,
        val stage: Int,          // 0..5, the engine's stage thresholds applied to world points
        val stageName: String,
        val season: String,
        val objects: List<Obj>,
        val nextUnlockAt: Int?,  // points at which the next new object appears
        val nextLabel: String?
    ) {
        val pointsToNext: Int? get() = nextUnlockAt?.let { (it - points).coerceAtLeast(0) }
    }

    data class Event(val kind: String, val objectId: String, val label: String, val at: Int) // kind: appeared | grew

    // ---------------------------------------------------------------- plan

    private class Kind(
        val family: String,
        val stages: Int,
        val zone: Zone,
        val spacing: Int,
        val sprite: (variant: Int, stage: Int, season: String, rnd: java.util.Random) -> String,
        val label: (variant: Int, stage: Int) -> String,
        val variants: Int = 1,
        val flips: Boolean = false,
        val max: Int = 99
    )

    /** Where a family may stand. y is the anchor (feet / base); fish and floaters use their centre. */
    private class Zone(val x0: Int, val x1: Int, val y0: Int, val y1: Int)

    data class PlanItem(
        val id: String, val family: String, val variant: Int, val x: Int, val y: Int, val flip: Boolean,
        val unlockAt: Int, val stageAt: IntArray, val fixedStage: Int
    )

    /** Points at which the i-th object of a plan (1-based) appears. Early objects come quickly, later ones slower. */
    fun unlockPoints(i: Int): Int = if (i <= FREE_OBJECTS) 0 else (12.0 * (i - FREE_OBJECTS).toDouble().pow(1.55)).roundToInt()

    /** Objects every new world starts with (the clearing, the first plants, the empty field). */
    const val FREE_OBJECTS = 2

    /** Points at which an object unlocked at [u] reaches stage 2 and 3. */
    fun growPoints(u: Int, stages: Int): IntArray = when (stages) {
        1 -> intArrayOf(u)
        2 -> intArrayOf(u, u + 80 + u * 7 / 10)
        else -> intArrayOf(u, u + 60 + u / 2, u + 200 + u * 6 / 5)
    }

    private val ground = Zone(10, 230, 78, 176)
    private val back = Zone(8, 232, 70, 104)
    private val farmGround = Zone(12, 228, 104, 176)
    private val water = Zone(18, 222, 24, 136)
    private val bed = Zone(10, 230, 160, 176)

    private fun seasonal(kind: String) = { v: Int, s: Int, season: String, _: java.util.Random -> "$kind.$v.$s.$season" }

    private val forestKinds = mapOf(
        "oak" to Kind("oak", 3, ground, 22, seasonal("oak"), { _, s -> listOf("an oak sapling", "a young oak", "a grown oak")[s - 1] }, variants = 10),
        "pine" to Kind("pine", 3, ground, 18, seasonal("pine"), { _, s -> listOf("a pine seedling", "a young pine", "a tall pine")[s - 1] }, variants = 10),
        "bush" to Kind("bush", 3, ground, 14, seasonal("bush"), { _, s -> listOf("a small bush", "a leafy bush", "a full bush")[s - 1] }, variants = 10),
        "rock" to Kind("rock", 1, ground, 14, { v, _, season, r -> "rock.$v.${1 + r.nextInt(3)}.$season" }, { _, _ -> "a stone" }, variants = 10),
        "flower" to Kind("flower", 1, ground, 6, { v, _, _, _ -> "prop.flower$v" }, { _, _ -> "wildflowers" }, variants = 3),
        "mushroom" to Kind("mushroom", 1, ground, 8, { _, _, _, _ -> "prop.mushroom" }, { _, _ -> "a mushroom" }),
        "tuft" to Kind("tuft", 1, ground, 6, { _, _, _, _ -> "prop.tuft" }, { _, _ -> "a grass tuft" })
    )
    private val forestPattern = listOf("tuft", "oak", "flower", "bush", "pine", "tuft", "oak", "rock", "flower", "pine", "bush", "mushroom",
        "oak", "flower", "pine", "bush", "tuft", "oak", "rock", "pine", "flower", "oak", "bush", "mushroom")

    private val fishSpecies = listOf(
        "tetra" to "a neon tetra", "guppy" to "a guppy", "danio" to "a zebra danio", "tetra_2" to "a cardinal tetra",
        "guppy2" to "a red guppy", "angelfish" to "an angelfish", "guppy3" to "a mosaic guppy", "puffer_pea" to "a pea puffer",
        "danio_glo" to "a glowing danio", "discus" to "a discus", "angelfish2" to "a golden angelfish", "tetra_glo" to "a glowing tetra",
        "guppy4" to "a blue guppy", "tetra_glo2" to "a glowing red tetra"
    )
    private val aquariumKinds = mapOf(
        "plant" to Kind("plant", 1, bed, 20, { v, _, _, _ -> "aq.aquariumplant$v" }, { _, _ -> "an aquatic plant" }, variants = 3),
        "rock" to Kind("rock", 1, bed, 20, { v, _, _, _ -> listOf("aq.smallrock1", "aq.smallrock2", "aq.midrock1", "aq.midrock2", "aq.largerock1", "aq.largerock2")[v - 1] }, { _, _ -> "a stone" }, variants = 6),
        "log" to Kind("log", 3, bed, 34, { _, s, _, _ -> listOf("aq.log1", "aq.log1_moss", "aq.log1_plants")[s - 1] }, { _, s -> listOf("a driftwood log", "a mossy log", "a planted log")[s - 1] }),
        "marimo" to Kind("marimo", 2, bed, 18, { _, s, _, _ -> listOf("aq.smallmarimomossball", "aq.marimomossballlarge")[s - 1] }, { _, s -> listOf("a small moss ball", "a large moss ball")[s - 1] }),
        "fish" to Kind("fish", 1, water, 30, { v, _, _, _ -> "aq." + fishSpecies[(v - 1) % fishSpecies.size].first }, { v, _ -> fishSpecies[(v - 1) % fishSpecies.size].second }, variants = 14, flips = true, max = 16),
        "shrimp" to Kind("shrimp", 1, bed, 18, { _, _, _, _ -> "aq.shrimp" }, { _, _ -> "a shrimp" }, flips = true),
        "snail" to Kind("snail", 1, bed, 18, { v, _, _, _ -> if (v == 1) "aq.snail" else "aq.snail_weyes" }, { _, _ -> "a snail" }, variants = 2, flips = true),
        "axolotl" to Kind("axolotl", 1, Zone(30, 210, 150, 160), 20, { v, _, _, _ -> if (v == 1) "aq.axolotl" else "aq.axolotl2" }, { _, _ -> "an axolotl" }, variants = 2, flips = true),
        "bubble" to Kind("bubble", 1, Zone(20, 220, 14, 120), 22, { v, _, _, _ -> if (v == 1) "aq.bubble" else "aq.smallbubble" }, { _, _ -> "bubbles" }, variants = 2)
    )
    // Fish arrive in the species order above, one at a time, so a new species is an event worth noticing.
    private val aquariumPattern = listOf("plant", "rock", "fish", "plant", "fish", "marimo", "fish", "rock", "log", "fish", "snail", "plant",
        "fish", "bubble", "shrimp", "fish", "plant", "rock", "fish", "marimo", "axolotl", "fish", "plant", "snail", "fish", "bubble", "fish", "shrimp")

    private val farmKinds = mapOf(
        "fence" to Kind("fence", 1, back, 30, { _, _, _, _ -> "prop.fence" }, { _, _ -> "a fence" }),
        "hay" to Kind("hay", 1, farmGround, 23, { _, _, _, _ -> "prop.hay" }, { _, _ -> "a hay bale" }),
        "barn" to Kind("barn", 1, Zone(30, 210, 96, 100), 50, { _, _, _, _ -> "prop.barn" }, { _, _ -> "a barn" }),
        "pond" to Kind("pond", 1, Zone(40, 200, 150, 170), 50, { _, _, _, _ -> "prop.pond" }, { _, _ -> "a pond" }),
        "flower" to Kind("flower", 1, farmGround, 7, { v, _, _, _ -> "prop.flower$v" }, { _, _ -> "flowers" }, variants = 3),
        // Young animals grow into the adult of the same colour (only pairs the pack actually provides).
        "chicken" to Kind("chicken", 3, farmGround, 26, { v, s, _, _ -> if (v == 1) listOf("farm.egg_white", "farm.chick_yellow", "farm.chicken_white")[s - 1] else listOf("farm.egg_brown", "farm.chick_brown", "farm.chicken_brown")[s - 1] },
            { _, s -> listOf("an egg", "a chick", "a chicken")[s - 1] }, variants = 2, flips = true),
        "pig" to Kind("pig", 2, farmGround, 36, { _, s, _, _ -> listOf("farm.piglet", "farm.pig")[s - 1] }, { _, s -> listOf("a piglet", "a pig")[s - 1] }, flips = true),
        "sheep" to Kind("sheep", 2, farmGround, 36, { _, s, _, _ -> listOf("farm.lamb", "farm.sheep_white")[s - 1] }, { _, s -> listOf("a lamb", "a sheep")[s - 1] }, flips = true),
        "cow" to Kind("cow", 2, farmGround, 41, { _, s, _, _ -> listOf("farm.calf", "farm.cow_brown")[s - 1] }, { _, s -> listOf("a calf", "a cow")[s - 1] }, flips = true),
        "duck" to Kind("duck", 1, farmGround, 31, { v, _, _, _ -> if (v == 1) "farm.duck_white" else "farm.duck_mallard" }, { _, _ -> "a duck" }, variants = 2, flips = true),
        "rooster" to Kind("rooster", 1, farmGround, 28, { _, _, _, _ -> "farm.rooster" }, { _, _ -> "a rooster" }, flips = true),
        "goat" to Kind("goat", 1, farmGround, 36, { v, _, _, _ -> if (v == 1) "farm.goat_white" else "farm.goat_brown" }, { _, _ -> "a goat" }, variants = 2, flips = true),
        "horse" to Kind("horse", 1, farmGround, 44, { v, _, _, _ -> listOf("farm.horse_brown", "farm.horse_white", "farm.horse_black", "farm.pony", "farm.donkey")[v - 1] }, { v, _ -> if (v == 4) "a pony" else if (v == 5) "a donkey" else "a horse" }, variants = 5, flips = true),
        "dog" to Kind("dog", 1, farmGround, 33, { v, _, _, _ -> listOf("farm.dog_brown", "farm.dog_white", "farm.dog_black")[v - 1] }, { _, _ -> "a dog" }, variants = 3, flips = true),
        "cat" to Kind("cat", 1, farmGround, 31, { v, _, _, _ -> listOf("farm.cat_orange", "farm.cat_gray", "farm.cat_black", "farm.cat_white")[v - 1] }, { _, _ -> "a cat" }, variants = 4, flips = true),
        "rabbit" to Kind("rabbit", 1, farmGround, 28, { v, _, _, _ -> if (v == 1) "farm.rabbit_brown" else "farm.rabbit_white" }, { _, _ -> "a rabbit" }, variants = 2, flips = true),
        "critter" to Kind("critter", 1, farmGround, 15, { v, _, _, _ -> listOf("farm.frog", "farm.ladybug", "farm.snail")[v - 1] },
            { v, _ -> listOf("a frog", "a ladybug", "a snail")[v - 1] }, variants = 3, flips = true, max = 4),
        "flyer" to Kind("flyer", 1, Zone(14, 226, 40, 84), 26, { v, _, _, _ -> listOf("farm.butterfly_orange", "farm.bee", "farm.butterfly_blue")[v - 1] },
            { v, _ -> listOf("a butterfly", "a bee", "a butterfly")[v - 1] }, variants = 3, flips = true, max = 3)
    )
    private val farmPattern = listOf("fence", "flower", "chicken", "fence", "hay", "pig", "fence", "chicken", "barn", "sheep", "flower", "duck",
        "fence", "cow", "flyer", "goat", "chicken", "hay", "pond", "dog", "sheep", "rabbit", "critter", "pig", "horse", "cat", "flower",
        "cow", "rooster", "flyer", "goat", "horse", "duck", "rabbit", "sheep", "critter")

    private fun kinds(t: GrowthTheme) = when (t) { GrowthTheme.FOREST -> forestKinds; GrowthTheme.AQUARIUM -> aquariumKinds; GrowthTheme.FARM -> farmKinds }
    private fun pattern(t: GrowthTheme) = when (t) { GrowthTheme.FOREST -> forestPattern; GrowthTheme.AQUARIUM -> aquariumPattern; GrowthTheme.FARM -> farmPattern }

    /** How many plan objects a theme has. The plan repeats its pattern so the world keeps developing for months. */
    const val PLAN_SIZE = 140

    /** The full, fixed plan for a theme and seed. The same arguments always return the same plan. */
    fun plan(theme: GrowthTheme, seed: Long): List<PlanItem> {
        val rnd = java.util.Random(seed * 31 + theme.ordinal)
        val ks = kinds(theme); val pat = pattern(theme)
        val placed = ArrayList<PlanItem>()
        val perFamily = HashMap<String, Int>()
        var fenceX = 0
        for (i in 0 until PLAN_SIZE) {
            val fam = pat[i % pat.size]
            val k = ks.getValue(fam)
            val n = perFamily.getOrDefault(fam, 0); perFamily[fam] = n + 1
            // Singletons (one barn, one pond) only once; afterwards the slot becomes a flower or a critter.
            val family = if ((fam == "barn" || fam == "pond") && n > 0) (if (theme == GrowthTheme.FARM) "flower" else fam) else
                if (fam == "fence" && n >= 8) "flower" else fam
            val kk = ks.getValue(family)
            val variant = when {
                family == "fish" -> (perFamily["fish"]!! - 1) % kk.variants + 1     // species in a fixed order
                kk.variants > 1 -> 1 + rnd.nextInt(kk.variants)
                else -> 1
            }
            val xy = if (family == "fence") {
                // The fence is built left to right along the back of the farm.
                val fx = 16 + fenceX * 30; fenceX++
                fx to 92
            } else if (placed.count { it.family == family } >= kk.max) null else spot(kk, placed, rnd, ks)
            if (xy == null) continue // no room left for this kind: the world stays composed instead of crowded
            val (x, y) = xy
            val u = unlockPoints(placed.size + 1)
            val fixed = if (family == "rock" && theme == GrowthTheme.FOREST) 1 else 0
            placed += PlanItem("${theme.id}.%02d".format(placed.size + 1), family, variant, x, y, kk.flips && rnd.nextBoolean(), u, growPoints(u, kk.stages), fixed)
        }
        return placed
    }

    /** Best-candidate placement: of a dozen seeded candidates, keep the one furthest from its neighbours. */
    private fun spot(k: Kind, placed: List<PlanItem>, rnd: java.util.Random, ks: Map<String, Kind>): Pair<Int, Int>? {
        val z = k.zone
        var best: Pair<Int, Int>? = null; var bestScore = -1.0
        repeat(24) {
            val x = z.x0 + rnd.nextInt(z.x1 - z.x0 + 1)
            val y = z.y0 + rnd.nextInt(z.y1 - z.y0 + 1)
            var score = Double.MAX_VALUE   // smallest clearance to any neighbour, relative to the space both need
            for (p in placed) {
                val dx = (x - p.x).toDouble(); val dy = (y - p.y) * 1.8
                val need = (k.spacing + (ks[p.family]?.spacing ?: k.spacing)) / 2.0
                score = minOf(score, kotlin.math.sqrt(dx * dx + dy * dy) / need)
            }
            if (score >= 1.0 && score > bestScore) { bestScore = score; best = x to y }
        }
        return best
    }

    // ---------------------------------------------------------------- state

    fun stageOf(points: Int): Int {
        var s = 0
        for (i in GrowthRules.STAGE_POINTS.indices) if (points >= GrowthRules.STAGE_POINTS[i]) s = i
        return s
    }

    fun stageName(theme: GrowthTheme, stage: Int): String = when (theme) {
        GrowthTheme.FOREST -> listOf("Forest clearing", "First growth", "Young forest", "Mature forest", "Flourishing forest", "Old-growth forest")
        GrowthTheme.AQUARIUM -> listOf("Fresh aquarium", "First plants", "Early aquarium", "Developing aquarium", "Mature aquarium", "Thriving ecosystem")
        GrowthTheme.FARM -> listOf("Small farm", "First residents", "Growing farm", "Thriving farm", "Flourishing farmstead", "Countryside farmstead")
    }[stage.coerceIn(0, 5)]

    /** Season for a date (northern-hemisphere months). Used only when the user turns seasons on. */
    fun seasonOf(d: LocalDate): String = when (d.monthValue) { 3, 4, 5 -> "spring"; 6, 7, 8 -> "summer"; 9, 10, 11 -> "autumn"; else -> "winter" }

    fun build(theme: GrowthTheme, points: Int, seed: Long, season: String = "summer"): State {
        val p = points.coerceAtLeast(0)
        val ks = kinds(theme)
        val objs = ArrayList<Obj>()
        val plan = plan(theme, seed)
        for (it in plan) {
            if (p < it.unlockAt) continue
            val k = ks.getValue(it.family)
            val stage = if (it.fixedStage > 0) it.fixedStage else it.stageAt.count { at -> p >= at }.coerceIn(1, k.stages)
            val spriteRnd = java.util.Random(seed xor it.id.hashCode().toLong())
            objs += Obj(it.id, it.family, k.sprite(it.variant, stage, season, spriteRnd), it.x, it.y, layerOf(it), it.flip, stage, k.stages, it.unlockAt, k.label(it.variant, stage))
        }
        objs.sortWith(compareBy<Obj>({ it.layer }, { it.y }, { it.x }))
        val next = plan.firstOrNull { it.unlockAt > p }
        val stage = stageOf(p)
        return State(theme, seed, p, stage, stageName(theme, stage), season, objs, next?.unlockAt,
            next?.let { ks.getValue(it.family).label(it.variant, 1) })
    }

    private fun layerOf(it: PlanItem): Int = when (it.family) {
        "fence", "barn" -> 0
        "pond" -> 1
        "bubble" -> 9
        "fish" -> 5
        else -> 2
    }

    /** What changed between two point totals: new objects and objects that reached a new stage. */
    fun events(theme: GrowthTheme, seed: Long, from: Int, to: Int): List<Event> {
        if (to <= from) return emptyList()
        val ks = kinds(theme)
        val out = ArrayList<Event>()
        for (it in plan(theme, seed)) {
            val k = ks.getValue(it.family)
            if (it.unlockAt in (from + 1)..to) out += Event("appeared", it.id, k.label(it.variant, 1), it.unlockAt)
            if (it.fixedStage == 0) for (s in 2..k.stages) {
                val at = it.stageAt[s - 1]
                if (at in (from + 1)..to) out += Event("grew", it.id, k.label(it.variant, s), at)
            }
        }
        return out.sortedBy { it.at }
    }

    /** One short, human line for an event list ("A young oak grew. 2 more changes."). */
    fun headline(theme: GrowthTheme, ev: List<Event>): String? {
        if (ev.isEmpty()) return null
        val last = ev.last()
        val first = if (last.kind == "grew") "${cap(last.label)} grew" else "${cap(last.label)} appeared"
        return if (ev.size == 1) "$first." else "$first, plus ${ev.size - 1} more change${if (ev.size > 2) "s" else ""}."
    }

    fun celebrate(theme: GrowthTheme): String = when (theme) {
        GrowthTheme.FOREST -> "Your forest grew this week."
        GrowthTheme.AQUARIUM -> "Your aquarium became more alive."
        GrowthTheme.FARM -> "Your farm welcomed new residents."
    }

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
}
