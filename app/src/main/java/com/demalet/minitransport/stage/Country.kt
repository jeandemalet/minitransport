package com.demalet.minitransport.stage

import com.demalet.minitransport.core.*
import kotlin.math.*
import kotlin.random.Random

/** Plante, culture ou batiment du decor. rank : rang de pousse, de 0 (toujours la) a 24 (ville pleine). paved : pose sur un ilot de pierre. */
class Plant(val p: V2, val kind: Int, val k: Float, val a: Float, val id: Int, val r: Float, val rank: Int = 0, val paved: Boolean = false) { var y = 0f }

/** Pays d'une ville : ses arbres, ses cultures, ses maisons, la couleur de sa terre. */
enum class Clime(val soil: Int, val leaf: Int, val dark: Int, val trees: IntArray, val grove: IntArray, val crops: IntArray, val homes: IntArray, val flats: IntArray, val marks: IntArray) {
    TEMPERE(0xB4BC86, 0x7FA06B, 0x5E8A6C, intArrayOf(TREE, TREE, TREE, POPLAR, BIRCH), intArrayOf(TREE, TREE, PINE, BIRCH), intArrayOf(WHEAT, WHEAT, GREENS, RAPE), intArrayOf(0, 1, 2, 3, 4, 5), intArrayOf(6, 8, 10, 14, 18, 27, 27), intArrayOf(15, 26, 17)),
    VIGNES(0xBBBC84, 0x86A268, 0x5E8A66, intArrayOf(TREE, TREE, POPLAR, PARASOL_PINE), intArrayOf(TREE, PARASOL_PINE, PINE), intArrayOf(VINES, VINES, VINES, WHEAT), intArrayOf(0, 1, 4, 5, 0), intArrayOf(8, 18, 18, 27, 27, 6), intArrayOf(15, 26, 17)),
    NORD(0xA6B08C, 0x86A578, 0x4F7C68, intArrayOf(BIRCH, BIRCH, PINE), intArrayOf(PINE, PINE, PINE, BIRCH), intArrayOf(GREENS, WHEAT, RAPE), intArrayOf(30, 30, 2, 3), intArrayOf(7, 9, 10, 18, 29), intArrayOf(15, 26)),
    SUD(0xC4BB86, 0x8FA26C, 0x55805F, intArrayOf(CYPRESS, PARASOL_PINE, OLIVE, TREE), intArrayOf(PARASOL_PINE, OLIVE, CYPRESS), intArrayOf(LAVENDER, VINES, WHEAT, LAVENDER), intArrayOf(0, 1, 5, 1), intArrayOf(8, 18, 18, 6), intArrayOf(17, 15, 26)),
    DESERT(0xDCC491, 0x86A062, 0x6E8C58, intArrayOf(DATE, DATE, OLIVE), intArrayOf(DATE, DATE, DATE), intArrayOf(GREENS, WHEAT), intArrayOf(32, 32, 32), intArrayOf(8, 14, 32, 6), intArrayOf(33)),
    JAPON(0xAEBC88, 0x7F9F6C, 0x55826A, intArrayOf(CHERRY, CHERRY, TREE, PINE), intArrayOf(PINE, CHERRY, TREE), intArrayOf(RICE, RICE, GREENS), intArrayOf(35, 35, 35, 2), intArrayOf(7, 9, 29, 11, 28), intArrayOf(34)),
    TROPIQUE(0xA8BE7E, 0x74A562, 0x4F8A5E, intArrayOf(DATE, TREE, DATE), intArrayOf(TREE, DATE, TREE), intArrayOf(RICE, RICE, GREENS), intArrayOf(36, 36, 5), intArrayOf(7, 9, 29, 12, 28), intArrayOf(34, 17)),
    /** Memes palmes, mais des tuiles, des facades peintes et des eglises. */
    LATIN(0xACBE7E, 0x78A662, 0x518A5C, intArrayOf(DATE, TREE, DATE), intArrayOf(TREE, DATE, TREE), intArrayOf(GREENS, WHEAT, GREENS), intArrayOf(1, 5, 27, 0), intArrayOf(7, 9, 27, 18, 27, 28), intArrayOf(15, 17, 26));

    companion object {
        fun of(city: String) = when (city.removePrefix("v_")) {
            "bordeaux", "lyon", "strasbourg" -> VIGNES
            "montreal", "petersbourg", "stockholm", "geneve", "srinagar", "annecy" -> NORD
            "venise", "sete", "chioggia", "istanbul", "sanfrancisco", "rome", "sydney", "aveiro" -> SUD
            "lecaire", "lasvegas", "jaipur" -> DESERT
            "osaka", "tokyo", "suzhou" -> JAPON
            "hongkong", "bangkok", "cantho", "alappuzha" -> TROPIQUE
            "recife", "lauderdale", "tigre", "rio", "xochimilco" -> LATIN
            else -> TEMPERE
        }
    }
}

/** Horizon d'une ville, d'apres le vrai : hauteur des monts, ampleur des ondulations sous la ville, forme des sommets. */
class Skyline(val peak: Float, val roll: Float = 1f, val shape: Shape = Shape.CHAINE) {
    enum class Shape { CHAINE, MESAS, DUNES, VOLCAN }
    companion object {
        fun of(city: String) = when (city.removePrefix("v_")) {
            // Polders, deltas et lagunes : le ciel descend jusqu'aux champs.
            "amsterdam", "giethoorn", "bruges", "venise", "chioggia", "cantho", "alappuzha", "tigre", "lauderdale", "rotterdam", "aveiro" -> Skyline(.05f, .4f)
            "berlin", "petersbourg", "copenhague", "hambourg", "bangkok", "bordeaux", "suzhou", "recife" -> Skyline(.12f, .6f)
            "londres", "paris", "newyork", "stockholm", "sydney" -> Skyline(.22f, .9f)
            "montreal", "budapest", "sete", "istanbul", "rome" -> Skyline(.42f)
            "lyon" -> Skyline(.62f, 1.1f)
            "strasbourg", "sanfrancisco" -> Skyline(.45f, 1.15f)
            "hongkong", "rio" -> Skyline(.48f, 1.15f)
            "geneve", "annecy", "srinagar" -> Skyline(1.25f, 1.1f)
            "lasvegas" -> Skyline(.62f, .8f, Shape.MESAS)
            "jaipur" -> Skyline(.45f, .9f)
            "lecaire" -> Skyline(1f, .6f, Shape.DUNES)
            "tokyo" -> Skyline(.24f, .8f, Shape.VOLCAN)
            "xochimilco" -> Skyline(.3f, .5f, Shape.VOLCAN)
            "osaka" -> Skyline(.6f)
            else -> Skyline(1f)
        }
    }
}

/** Especes du decor. A partir de CITY, le rang dans Kit.city. */
const val TREE = 0; const val PINE = 1; const val ROCK = 2; const val PARASOL = 3; const val DATE = 7
const val POPLAR = 8; const val CYPRESS = 9; const val BIRCH = 10; const val FRUIT = 11; const val CHERRY = 12; const val OLIVE = 13; const val PARASOL_PINE = 14; const val HEDGE = 15
const val WHEAT = 16; const val VINES = 17; const val LAVENDER = 18; const val RICE = 19; const val GREENS = 20; const val RAPE = 21; const val HAY = 22; const val SHEEP = 23; const val POND = 24; const val QUAY = 25
const val CITY = 40

/** Le pays autour du reseau : des villes en quartiers, qui s'effilochent en faubourgs, puis des fermes, leurs champs, des vergers et des bois. */
class Country(private val e: Relief, private val t: Terrain, seed: Long, private val road: Boolean, private val clime: Clime, private val sizes: List<Float>, private val city: String, private val x0: Float, private val x1: Float, private val z0: Float, private val z1: Float) {
    private val r = Random(seed + 7)
    val plants = ArrayList<Plant>()
    /** Voisins par carreau de 60 : le decor compte des milliers de pieces. */
    private val near = HashMap<Int, ArrayList<Plant>>()
    private fun box(v: Float) = floor(v / 60f).toInt()
    private fun free(p: V2, m: Float, k: Float = 1f): Boolean {
        for (j in box(p.y) - 1..box(p.y) + 1) for (i in box(p.x) - 1..box(p.x) + 1) for (q in near[j * 1000 + i] ?: continue) if (q.p.dist(p) < (q.r + m) * k) return false
        return true
    }
    private fun add(p: V2, kind: Int, k: Float, m: Float, a: Float = r.nextFloat() * 6.28f, rank: Int = 0, paved: Boolean = false) {
        val q = Plant(p, kind, k, a, plants.size, m, rank, paved); q.y = e.height(p) - e.lift(p.x, p.y); plants += q; near.getOrPut(box(p.y) * 1000 + box(p.x)) { ArrayList() } += q
    }
    private fun IntArray.pick() = this[r.nextInt(size)]
    private fun inside(p: V2, m: Float) = p.x in x0 + m..x1 - m && p.y in z0 + m..z1 - m
    /** Terre ferme, hors plage et hors phare. */
    private fun solid(p: V2, m: Float) = inside(p, 20f) && e.dry(p) > max(e.strand(p) + 4f, 14f) + m && t.lights.none { it.dist(p) < 30f + m }
    private fun flat(p: V2, d: Float, most: Float) = abs(e.lift(p.x + d, p.y) - e.lift(p.x - d, p.y)) < most && abs(e.lift(p.x, p.y + d) - e.lift(p.x, p.y - d)) < most
    /** Aire de jeu des routes : ses maisons et ses magasins sont les seuls batiments. */
    private fun board(p: V2) = road && p.x in 0f..1600f && p.y in -20f..920f

    private fun tree(p: V2, kind: Int, k: Float = .9f + r.nextFloat() * .6f, room: Float = 6.4f): Boolean {
        val m = room * k; if (!solid(p, 0f) || !free(p, m)) return false
        add(p, kind, k, m); return true
    }
    private fun build(p: V2, b: Int, a: Float, rank: Int, paved: Boolean, tight: Float = .8f): Boolean {
        val m = sizes[b] + 1f; if (board(p) || !solid(p, sizes[b]) || t.hill(p, 26f) || !free(p, m, tight)) return false
        add(p, CITY + b, 1f, m, a, rank, paved && flat(p, 16f, 5f)); return true
    }

    private class Quarter(val c: V2, val r: Float, val a: Float) { val u = V2(cos(a), sin(a)); val v = V2(-sin(a), cos(a)); fun at(x: Float, y: Float) = c + u * x + v * y }

    /** Le monument de la ville, au fond de la carte : hors du reseau, visible telephone debout comme couche. */
    private fun monument() {
        val i = Landmarks.of(city); if (i < 0) return
        val b = sizes.size - Landmarks.count + i; val k0 = Landmarks.scale(city, sizes[b]); val wet = Landmarks.wet(city); val body = sizes[b] * k0; val m = if (wet) 26f else body + 12f
        // Les stations s'arretent a 60 et 70 du bord, les maisons plus pres encore ; le jet d'eau, au milieu du lac, ne gene personne.
        val x = if (wet) 40f else (if (road) -30f else 14f) - m; val y = if (wet) 40f else (if (road) -46f else 4f) - m
        fun tilt(p: V2) = abs(e.lift(p.x + m, p.y) - e.lift(p.x - m, p.y)) + abs(e.lift(p.x, p.y + m) - e.lift(p.x, p.y - m))
        var best: V2? = null; var least = 1e9f; var sea = false
        for (k in 0..90) for (j in 0..64) {
            val p = V2(x0 + 34f + k * 20f, z0 + 34f + j * 18f); if (p.x > x && p.y > y || !inside(p, 20f)) continue
            val far = e.dry(p) < -(if (wet) 26f else body + 16f); if (!far && (wet || !solid(p, m * .8f) || t.hill(p, 26f))) continue
            // Le mieux : le long du petit cote du fond, un peu en dedans de l'angle, tout pres du cadre. Un ilot vaut mieux qu'une place hors du cadre.
            val s = (if (p.x <= x) (x - p.x) * 1.6f + abs(p.y - 340f) * .5f else 150f + (y - p.y) * 1.6f + abs(p.x - 300f) * .2f) + if (far) (if (Landmarks.isle(city)) -400f else 100f) else tilt(p)
            if (s < least) { least = s; best = p; sea = far }
        }
        val q = best ?: return; val a = Landmarks.turn(city); val slope = if (sea) 0f else tilt(q); val low = if (sea) -e.lift(q.x, q.y) else e.height(q) - e.lift(q.x, q.y)
        // Son socle : un ilot sur l'eau, une terrasse sur une pente.
        val base = if (!wet && (sea || slope > 7f)) low + slope * .22f else low; val k = (body + 7f) / 20f
        if (!wet && (sea || slope > 7f)) { add(q, QUAY, k, m, a); plants.last().y = base }
        add(q, CITY + b, k0, m, a); plants.last().y = if (base != low || sea && !wet) base + 2f * k else low
    }

    fun grow(): Country {
        monument()
        shoreline()
        // Une ou deux villes, tirees au sort ; l'urbanite baisse en s'en eloignant.
        val hearts = List(2 + r.nextInt(2)) { i -> V2(if (i == 0) 500f + r.nextFloat() * 600f else x0 + 150f + r.nextFloat() * (x1 - x0 - 300f), if (i == 0) 250f + r.nextFloat() * 400f else z0 + 120f + r.nextFloat() * (z1 - z0 - 240f)) to (if (i == 0) 1f else .5f + r.nextFloat() * .35f) }
        val spots = ArrayList<Quarter>(); var tries = 0
        while (tries++ < 900) {
            val p = V2(x0 + 50f + r.nextFloat() * (x1 - x0 - 100f), z0 + 50f + r.nextFloat() * (z1 - z0 - 100f)); val m = 88f + r.nextFloat() * 52f
            if (e.dry(p) < 24f || spots.any { it.c.dist(p) < (it.r + m) * .82f }) continue
            spots += Quarter(p, m, (r.nextInt(4) * .25f + .06f * (r.nextFloat() - .5f)) * PI.toFloat() + if (r.nextInt(3) == 0) r.nextFloat() * .6f else 0f)
        }
        var mark = 0
        for (q in spots.sortedByDescending { urban(it.c, hearts) }) {
            val u = urban(q.c, hearts) + (r.nextFloat() - .5f) * .16f
            if (board(q.c)) { when (r.nextInt(6)) { 0, 1 -> wood(q); 2 -> orchard(q); 3 -> park(q); 4 -> fields(q, false); else -> meadow(q) }; continue }
            when {
                u > .6f -> town(q, true, mark++ == 0)
                u > .37f -> if (r.nextInt(6) == 0) park(q) else town(q, false, mark++ % 2 == 0)
                u > .24f -> when (r.nextInt(5)) { 0 -> works(q); 1 -> park(q); else -> suburb(q) }
                else -> when (r.nextInt(12)) { 0, 1 -> hamlet(q); 2, 3, 4, 5 -> fields(q, true); 6 -> orchard(q); 7, 8, 9 -> wood(q); 10 -> meadow(q); else -> if (u > .1f) works(q) else fields(q, true) }
            }
        }
        // Arbres isoles, par petits bouquets, pour lier le tout.
        for (i in 0 until 170) { val p = V2(x0 + 20f + r.nextFloat() * (x1 - x0 - 40f), z0 + 20f + r.nextFloat() * (z1 - z0 - 40f)); val kind = clime.trees.pick(); for (j in 0..r.nextInt(3)) tree(p + V2(r.nextFloat() - .5f, r.nextFloat() - .5f) * (26f * min(1, j)), kind) }
        return this
    }
    private fun urban(p: V2, hearts: List<Pair<V2, Float>>) = hearts.maxOf { (c, k) -> k * (1f - p.dist(c) / 620f) } + .22f * (e.noise(p.x / 260f + 11f, p.y / 260f) - .5f)

    /** La plage : parasols en petits groupes, palmiers au fond, rochers sur les rives nues. */
    private fun shoreline() {
        for (i in 0 until 5200) {
            val p = V2(x0 + 20f + r.nextFloat() * (x1 - x0 - 40f), z0 + 20f + r.nextFloat() * (z1 - z0 - 40f)); val d = e.dry(p); val w = e.strand(p)
            if (d < 7f || d > w + 8f || t.lights.any { it.dist(p) < 46f }) continue
            if (w > 20f && d < w - 5f) { if (e.noise(p.x / 90f, p.y / 90f + 7f) > .42f && free(p, 8f)) add(p, PARASOL + r.nextInt(4), 1f, 8f) }
            else if (w > 20f && d > w - 2f) { if (i % 3 == 0 && free(p, 10f)) add(p, if (clime == Clime.NORD) PINE else DATE, .85f + r.nextFloat() * .4f, 9f) }
            else if (w < 13f && i % 5 == 0 && free(p, 10f)) add(p, ROCK, .7f + r.nextFloat() * .7f, 6f)
        }
    }
    /** Quartier dense : ilots de pierre alignes, rues plantees, tours au coeur, une place et son monument. */
    private fun town(q: Quarter, heart: Boolean, mark: Boolean) {
        val step = 38f; val n = (q.r * 1.15f / step).toInt() + 1; val every = 3 + r.nextInt(2); val off = r.nextInt(every)
        if (mark) build(q.c, clime.marks.pick(), q.a, 0, true)
        for (j in -n..n) for (i in -n..n) {
            val street = (i + off).mod(every) == 0; val p = q.at(i * step + (r.nextFloat() - .5f) * 2f, j * step + (r.nextFloat() - .5f) * 2f); val d = p.dist(q.c) / q.r
            if (d > .92f + .45f * e.noise(p.x / 70f, p.y / 70f)) continue
            if (street) { if (r.nextInt(3) > 0) for (s in -1..1) tree(p + q.v * (s * 12.6f), clime.trees[0], .72f, 6f); continue }
            val rank = (24 * d.coerceIn(0f, 1f).pow(1.5f)).toInt().coerceIn(0, 23); val a = q.a + r.nextInt(4) * PI.toFloat() / 2
            val b = when { heart && d < .55f -> if (r.nextInt(4) == 0) clime.flats.pick() else TOWERS.pick(); d > .85f -> clime.homes.pick(); r.nextInt(16) == 0 -> SQUARE; else -> clime.flats.pick() }
            if (b == SQUARE) { for (k in 0..4) tree(p + V2(cos(k * 1.26f), sin(k * 1.26f)) * 11f, clime.trees.pick(), .8f, 6f) } else build(p, b, a, rank, true)
        }
    }
    /** Faubourg : pavillons le long de rues courbes, chacun son jardin et sa haie. */
    private fun suburb(q: Quarter) {
        val bend = (r.nextFloat() - .5f) * .012f; val home = clime.homes.pick()
        for (row in -2..2) for (i in -4..4) {
            val x = i * 36f + row % 2 * 9f; val y = row * 47f + bend * x * x; val p = q.at(x, y); val d = p.dist(q.c) / q.r
            if (d > 1.05f || r.nextInt(9) == 0) continue
            val a = q.a + atan(2 * bend * x)
            if (build(p, if (r.nextInt(3) == 0) clime.homes.pick() else home, a, (20 * d).toInt().coerceIn(0, 23), false)) { val o = p + V2(-sin(a), cos(a)) * 18f; tree(o + V2(cos(a), sin(a)) * ((r.nextFloat() - .5f) * 20f), if (r.nextInt(3) == 0) FRUIT else clime.trees.pick(), .7f + r.nextFloat() * .3f, 5f) }
        }
        if (r.nextInt(2) == 0) build(q.at(0f, 0f), WATER_TOWER, 0f, 0, false)
    }
    /** Village : l'eglise au milieu, les maisons serrees autour, des potagers et un pre. */
    private fun hamlet(q: Quarter) {
        build(q.c, clime.marks[0], q.a, 0, false)
        for (i in 0 until 15) { val a = i * 2.4f; val d = 40f + 15f * sqrt(i.toFloat()); val p = q.c + V2(cos(a), sin(a)) * d; build(p, clime.homes.pick(), a + PI.toFloat() / 2 + (r.nextFloat() - .5f) * .3f, i, false, .76f) }
        plot(Quarter(q.at(q.r * .9f, 0f), 40f, q.a), GREENS, 3, 2)
        ring(q, q.r * .95f, 16)
    }
    /** Usines : halls, cheminees, cuves et silos sur une trame large. */
    private fun works(q: Quarter) {
        val kinds = intArrayOf(23, 16, 23, 24, 25, 21, 23)
        for (j in -1..1) for (i in -1..1) { val p = q.at(i * 56f, j * 44f); val d = p.dist(q.c) / q.r; build(p, kinds.pick(), q.a + r.nextInt(2) * PI.toFloat(), (16 * d).toInt().coerceIn(0, 23), true) }
        for (i in -5..5) { tree(q.at(i * 15f, 74f), POPLAR, .8f, 6f); tree(q.at(i * 15f, -74f), POPLAR, .8f, 6f) }
    }
    /** Parc : un etang, des allees d'arbres en rond. */
    private fun park(q: Quarter) {
        if (flat(q.c, 15f, 2.6f) && solid(q.c, 20f) && free(q.c, 20f)) add(q.c, POND, 1f, 19f)
        for ((k, d) in listOf(34f, 52f, 72f).withIndex()) { val kind = clime.trees.pick(); val n = (6.28f * d / (17f + k * 2f)).toInt(); for (i in 0 until n) if (i % 7 != k) { val a = 6.28f * i / n + q.a; tree(q.c + V2(cos(a), sin(a)) * d, kind, .8f + r.nextFloat() * .3f) } }
    }
    /** Ferme : corps de batiments, silo, et trois ou quatre parcelles de cultures bordees de haies. */
    private fun fields(q: Quarter, farm: Boolean) {
        if (farm) { build(q.c, FARMHOUSE, q.a, 0, false); build(q.at(34f, 8f), if (r.nextInt(3) == 0) 22 else 21, q.a, 0, false); tree(q.at(-26f, 14f), clime.trees.pick(), 1.2f) }
        val main = clime.crops.pick()
        for ((k, s) in listOf(V2(-1f, -1f), V2(1f, -1f), V2(1f, 1f), V2(-1f, 1f)).withIndex()) {
            if (r.nextInt(6) == 0) { flock(q.at(s.x * 56f, s.y * 52f)); continue }
            plot(Quarter(q.at(s.x * (52f + r.nextFloat() * 8f), s.y * (50f + r.nextFloat() * 8f)), 40f, q.a), if (k == 0 || r.nextInt(2) == 0) main else clime.crops.pick(), 2, 2 + r.nextInt(2))
        }
    }
    /** Parcelle : des carres de culture jointifs. Chaque carre s'efface seul sous une voie. */
    private fun plot(q: Quarter, crop: Int, w: Int, h: Int) {
        val far = crop == WHEAT
        for (j in -h..h) for (i in -w..w) { val p = q.at(i * 14.8f, j * 14.8f)
            if (!solid(p, 5f) || t.hill(p, 12f) || !flat(p, 7f, 3f) || !free(p, 7.3f, .97f)) continue
            add(p, crop, 1f, 7.3f, q.a)
        }
        if (r.nextInt(3) > 0) for (i in -w..w) { val p = q.at(i * 14.8f, (h + .9f) * 14.8f); if (solid(p, 3f) && !t.hill(p, 9f) && flat(p, 7f, 2.4f) && free(p, 6f, .9f)) add(p, HEDGE, 1f, 6f, q.a) }
        if (far) for (i in 0..3) { val p = q.at((w + .95f) * 14.8f, (i - 1.5f) * 17f); if (solid(p, 3f) && !t.hill(p, 9f) && flat(p, 5f, 2.4f) && free(p, 4f, .9f)) add(p, HAY, .8f + r.nextFloat() * .3f, 4f) }
    }
    private fun orchard(q: Quarter) {
        val kind = if (clime == Clime.JAPON) CHERRY else if (clime == Clime.DESERT || clime == Clime.TROPIQUE || clime == Clime.LATIN) DATE else if (clime == Clime.SUD) OLIVE else FRUIT
        for (j in -3..3) for (i in -4..4) if (r.nextInt(14) > 0) tree(q.at(i * 16.5f, j * 18f), kind, .85f + r.nextFloat() * .15f, 6.4f)
    }
    /** Bois : serre au coeur, clairseme a la lisiere. */
    private fun wood(q: Quarter) {
        val main = clime.grove.pick()
        for (i in 0 until 210) { val a = r.nextFloat() * 6.28f; val d = q.r * 1.15f * sqrt(r.nextFloat()); val p = q.c + V2(cos(a) * 1.15f, sin(a) * .9f) * d
            if (d / q.r > .55f + .65f * e.noise(p.x / 60f + 4f, p.y / 60f)) continue
            tree(p, if (r.nextInt(4) == 0) clime.grove.pick() else main, .85f + r.nextFloat() * .75f, 5.6f) }
    }
    private fun meadow(q: Quarter) { flock(q.c); flock(q.at(40f, 26f)); ring(q, q.r * .8f, 11); tree(q.at(-30f, 10f), clime.trees.pick(), 1.4f) }
    private fun flock(c: V2) { for (i in 0 until 9) { val p = c + V2(r.nextFloat() - .5f, r.nextFloat() - .5f) * 46f; if (solid(p, 2f) && free(p, 3.4f)) add(p, SHEEP, .85f + r.nextFloat() * .3f, 3.4f) } }
    private fun ring(q: Quarter, d: Float, n: Int) { for (i in 0 until n) { val a = 6.28f * (i + r.nextFloat() * .4f) / n; tree(q.c + V2(cos(a), sin(a)) * d, clime.trees.pick()) } }

    companion object {
        private val TOWERS = intArrayOf(7, 9, 11, 12, 13, 28, 29, 14); private const val SQUARE = -1; private const val WATER_TOWER = 19; private const val FARMHOUSE = 20
    }
}
