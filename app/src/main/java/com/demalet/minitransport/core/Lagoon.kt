package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlin.math.abs

/** Ponton : pose sur l'eau, contre une rive. waiting : couleurs des passants qui y attendent le vaporetto. */
@Serializable
class Pier(val id: Int, var cell: Int, val waiting: MutableList<Int> = mutableListOf()) { val pos get() = Cell.pos(cell) }

/** Vaporetto : un gros bateau qui fait la ronde des pontons. at : ponton ou il est, ou celui ou il va. */
@Serializable
class Vapo(val boat: Car, var at: Int, var dir: Int = 1, val riders: MutableList<Int> = mutableListOf())

/** Passant a pied : d'un lieu vers un ponton (pier), ou d'un ponton vers sa maison (pier = -1). way : points du chemin, x puis y. */
@Serializable
class Walker(val color: Int, val way: List<Float>, val pier: Int, var t: Float = 0f, /** Lieu d'ou il vient : il y retourne si le ponton disparait. */ val shop: Int = -1) {
    private fun pt(i: Int) = V2(way[2 * i], way[2 * i + 1])
    val long by lazy { (1 until way.size / 2).sumOf { pt(it).dist(pt(it - 1)).toDouble() }.toFloat() / Lagoon.WALK }
    val pos: V2 get() { var d = t * Lagoon.WALK; for (i in 1 until way.size / 2) { val a = pt(i - 1); val b = pt(i); val l = a.dist(b); if (d < l) return a + (b - a) * (d / l); d -= l }; return pt(way.size / 2 - 1) }
}

/** Ce qu'on atteint a pied depuis un ponton : cout par carreau de terre, et carreau precedent. */
class Zone(val cost: Map<Int, Float>, val from: Map<Int, Int>) {
    fun home(h: House) = h.cell in cost
    /** Carreau du lieu le plus proche du ponton. */
    fun shop(b: Shop): Int? = b.covers.filter { it in cost }.minByOrNull { cost.getValue(it) }
    /** Du ponton a ce carreau. */
    fun way(to: Int): List<Int> { val l = arrayListOf(to); while (true) l += from[l.last()] ?: break; return l.reversed() }
}

/**
 * La ville a pied et en vaporetto. Un ponton dessert ce qu'on atteint a pied depuis sa rive : les passants d'un lieu y marchent si un
 * autre ponton de la meme ligne touche une maison de leur couleur ; le vaporetto les y depose, ils finissent a pied.
 */
class Lagoon(private val s: Sim, private val basins: Basins) {
    private val g get() = s.state
    fun piersFree() = g.pierStock - g.piers.size
    fun vaposFree() = g.vapoStock - g.vapos.size
    fun pier(id: Int) = g.piers.firstOrNull { it.id == id }
    /** Cote de la rive ou le ponton s'amarre. */
    fun bank(c: Int): V2? {
        if (moored != s.net.version) { moored = s.net.version; banks.clear() }
        return banks.getOrPut(c) { basins.bank(c) { n -> s.net.has(c, n) && !s.net.open(n) } ?: basins.bank(c) ?: NOWHERE }.takeIf { it !== NOWHERE }
    }
    /** Rives deja cherchees : l'image les redemande pour chaque passant. */
    private val banks = HashMap<Int, V2>(); private var moored = -1

    // ---------------------------------------------------------------- a pied
    private val zones = HashMap<Int, Zone>(); private var known = -1; private var crossed = -1
    /** Passerelles, la ou un canal creuse file droit : carreau, et sens de la marche. */
    var spans: Map<Int, V2> = emptyMap(); private set
    fun spans(): Map<Int, V2> {
        val key = s.net.version * 64 + g.rounds.size; if (key == crossed) return spans; crossed = key; known = -1
        val ends = g.highways.flatMap { Cell.ends(it).toList() }.toSet(); val out = LinkedHashMap<Int, V2>()
        for (n in s.net.nodes.sorted()) { if (s.net.open(n) || n in s.net.dead || n in g.rounds || n in ends) continue
            val a = s.net.around(n); if (a.size != 2 || a[0] + a[1] != 2 * n || a.any { s.net.open(it) || it in s.net.dead } || out.keys.any { Cell.pos(it).dist(Cell.pos(n)) < 90f }) continue
            val d = (Cell.pos(a[0]) - Cell.pos(n)).unit().perp(); if (listOf(d, d * -1f).any { q -> land.water(Cell.pos(n) + q * 40f) || s.net.touches(Cell.of(Cell.pos(n) + q * if (q.x != 0f && q.y != 0f && abs(q.x) > .1f && abs(q.y) > .1f) 56f else 40f)) }) continue
            out[n] = d }
        spans = out; return out
    }
    private val land get() = s.land
    /** On marche sur la terre et par les passerelles ; jamais a travers un canal ni l'eau deja la. */
    fun zone(c: Int): Zone {
        spans(); val now = s.net.version * 4096 + g.houses.size * 32 + g.shops.size; if (now != known) { known = now; zones.clear() }
        return zones.getOrPut(c) { spread(c) }
    }
    private fun spread(c: Int): Zone {
        val d = basins.bank(c) ?: return Zone(emptyMap(), emptyMap()); val first = Cell.of(Cell.pos(c) + d * if (d.x != 0f && d.y != 0f) 56f else 40f)
        val solid = HashSet<Int>(); for (h in g.houses) solid += h.cell; for (b in g.shops) solid += b.covers
        val cost = HashMap<Int, Float>(); val from = HashMap<Int, Int>(); val done = HashSet<Int>(); cost[first] = 0f
        // Une passerelle se prend dans son sens ; une diagonale ne coupe pas un canal.
        fun over(a: Int, b: Int): Boolean { val d = spans[a] ?: return a !in s.net.dead && !s.net.touches(a) || a in solid; val v = (Cell.pos(b) - Cell.pos(a)).unit(); return abs(d.x * v.x + d.y * v.y) > .9f }
        fun dry(a: Int, b: Int) = b % 64 in 1..39 && b / 64 in 1..21 && b !in basins.cells && !land.water((Cell.pos(a) + Cell.pos(b)) * .5f, 2f) && over(a, b) && over(b, a) && !s.crosses(a, b)
        if (first in basins.cells) return Zone(emptyMap(), emptyMap())
        while (true) {
            val a = cost.keys.filter { it !in done }.minByOrNull { cost.getValue(it) } ?: break; done += a
            for (b in listOf(a + 1, a - 1, a + 64, a - 64, a + 65, a - 65, a + 63, a - 63)) {
                if (b in done || !Cell.next(a, b) || !dry(a, b)) continue
                val k = cost.getValue(a) + Cell.pos(a).dist(Cell.pos(b)) * (if (b in solid) 1.3f else 1f)
                if (k < REACH && k < (cost[b] ?: 1e9f)) { cost[b] = k; from[b] = a }
            }
        }
        return Zone(cost, from)
    }
    private fun List<V2>.flat() = flatMap { listOf(it.x, it.y) }

    // ---------------------------------------------------------------- pose
    /** Un ponton tient ici : sur l'eau, contre une rive, a distance des autres. */
    fun fits(c: Int, but: Pier? = null) = c % 64 in 1..39 && c / 64 in 1..21 && bank(c) != null && g.piers.none { it !== but && it.pos.dist(Cell.pos(c)) < APART }
    /** Place la plus proche du doigt. */
    fun spot(p: V2, reach: Float, but: Pier? = null): Int? = basins.cells.filter { Cell.pos(it).dist(p) < reach && fits(it, but) }.minByOrNull { Cell.pos(it).dist(p) }
    fun add(c: Int): Pier? {
        if (piersFree() <= 0 || !fits(c)) return null
        return Pier(g.nextId++, c).also { g.piers += it; turn() }
    }
    fun move(p: Pier, c: Int): Boolean { if (!fits(c, p)) return false; empty(p); p.cell = c; turn(); for (v in g.vapos.filter { it.at == p.id }) divert(v, p); return true }
    fun drop(p: Pier) {
        g.piers -= p; empty(p); turn()
        for (v in g.vapos.filter { it.at == p.id }) g.piers.minByOrNull { it.pos.dist(where(v)) }?.let { divert(v, it) } ?: recall(v)
    }
    /** Son ponton a disparu ou change de rive : le bateau met le cap sur un autre. */
    private fun divert(v: Vapo, p: Pier) {
        val b = v.boat; val from = if (b.stopped || b.way.size < 2) null else b.way[b.i + 1]
        val path = from?.let { if (it == p.cell) listOf(it) else s.net.path(it, p.cell) }
        v.at = p.id
        if (path != null) { b.way = listOf(b.way[b.i]) + path; b.i = 0 } else b.run { stopped = true; way = emptyList(); i = 0; s = 0f; timer = .5f }
    }
    /** Ceux qui attendaient ou venaient a pied retournent d'ou ils viennent. */
    private fun empty(p: Pier) {
        for (w in g.walkers.filter { it.pier == p.id }) { g.walkers -= w; back(w.color, w.pos, w.shop) }
        for (k in p.waiting) back(k, p.pos); p.waiting.clear()
    }
    private fun back(color: Int, q: V2, shop: Int = -1) { (g.shops.firstOrNull { it.id == shop } ?: g.shops.filter { it.color == color }.minByOrNull { it.pos.dist(q) })?.let { it.pins++ } }
    fun launch(p: Pier): Vapo? {
        if (vaposFree() <= 0) return null
        // Un bateau sur deux tourne dans l'autre sens : personne n'attend deux bateaux qui se suivent.
        return Vapo(Car(g.nextId++, -1, timer = .6f, long = 13f), p.id, if (g.vapos.sumOf { it.dir } > 0) -1 else 1).also { g.vapos += it }
    }
    fun recall(v: Vapo) { val q = where(v); g.vapos -= v; for (k in v.riders) back(k, q) }
    fun move(v: Vapo, p: Pier): Boolean { if (v.at == p.id && v.boat.stopped) return false; v.at = p.id; v.boat.run { stopped = true; way = emptyList(); i = 0; s = 0f; timer = .5f }; return true }

    /** Bonne place pour le prochain ponton : le premier pres du lieu le plus charge, le suivant pres de palais de sa couleur, sur la meme eau. */
    fun advise(): Int? {
        val free = basins.cells.filter { fits(it) }; if (free.isEmpty()) return null
        fun near(c: Int) = g.piers.firstOrNull()?.let { s.net.length(it.cell, c) < 1e8f } ?: true
        // Couleurs qu'un ponton prend deja sur un parvis, et celles qu'il sait ramener.
        val up = g.piers.flatMap { p -> g.shops.filter { zone(p.cell).shop(it) != null }.map { it.color } }.toSet()
        val down = g.piers.flatMap { p -> g.houses.filter { zone(p.cell).home(it) }.map { it.color } }.toSet()
        fun worth(c: Int): Float {
            val z = zone(c); val homes = g.houses.filter { z.home(it) }; val shops = g.shops.filter { z.shop(it) != null }
            if (g.piers.isEmpty()) return shops.sumOf { 3.0 + it.pins }.toFloat() + homes.size * .3f
            return homes.count { it.color in up && it.color !in down } * 3f + homes.count { it.color in up } * .8f + shops.sumOf { if (it.color in down) 2.0 + it.pins * .6 else .3 }.toFloat()
        }
        return free.filter(::near).map { it to worth(it) }.filter { it.second > 0f }.maxByOrNull { it.second }?.first
    }

    // ---------------------------------------------------------------- ligne
    /** Rondes : les pontons que l'eau relie, dans l'ordre le plus court. */
    var loops: List<List<Pier>> = emptyList(); private set
    private var seen = -1
    private fun turn() { seen = -1 }
    internal fun chart() {
        if (seen == s.net.version) return; seen = s.net.version
        val left = g.piers.toMutableList(); val out = ArrayList<List<Pier>>()
        fun far(a: Pier, b: Pier) = s.net.length(a.cell, b.cell)
        while (left.isNotEmpty()) {
            val a = left.removeAt(0); val l = arrayListOf(a); val near = left.filter { far(a, it) < 1e8f }.toMutableList(); left -= near.toSet()
            while (near.isNotEmpty()) near.minBy { far(l.last(), it) }.let { l += it; near -= it }
            // Deux troncons qui se croisent se denouent.
            var better = l.size > 3; var n = 0
            while (better && n++ < 20) { better = false
                for (i in 1 until l.size - 1) for (j in i + 1 until l.size) { val z = l[(j + 1) % l.size]
                    if (far(l[i - 1], l[j]) + far(l[i], z) < far(l[i - 1], l[i]) + far(l[j], z) - 1f) { l.subList(i, j + 1).reverse(); better = true } } }
            out += l
        }
        loops = out
    }
    fun loopOf(id: Int) = loops.firstOrNull { l -> l.any { it.id == id } }
    /** Trajets de chaque ronde, pour la dessiner. */
    fun wakes(): List<List<Int>> { chart(); return loops.filter { it.size > 1 }.flatMap { l -> (if (l.size == 2) 0..0 else l.indices).mapNotNull { i -> s.net.path(l[i].cell, l[(i + 1) % l.size].cell) } } }
    fun serves(p: Pier, color: Int) = zone(p.cell).let { z -> g.houses.any { it.color == color && z.home(it) } }
    /** Ce ponton ouvre un trajet utile a cette couleur. */
    private fun opens(p: Pier, color: Int): Boolean { val l = loopOf(p.id) ?: return false; return l.any { it !== p && serves(it, color) } && g.vapos.any { v -> l.any { it.id == v.at } } }

    // ---------------------------------------------------------------- vie
    private var call = 0f
    fun step(dt: Float) {
        chart()
        call -= dt
        if (call <= 0f) { call = PACE; for (b in g.shops) summon(b) }
        for (w in g.walkers) w.t += dt
        for (w in g.walkers.filter { it.t >= it.long }) { g.walkers -= w; pier(w.pier)?.let { it.waiting += w.color } }
        for (v in g.vapos.toList()) if (v.boat.stopped) dwell(v, dt)
    }
    /** Un passant que nul bateau de maison ne vient chercher part vers le ponton le moins charge. */
    private fun summon(b: Shop) {
        if (b.pins - g.cars.count { it.to == b.id && !it.loaded } <= 0) return
        fun load(p: Pier) = p.waiting.size + g.walkers.count { it.pier == p.id }
        val p = g.piers.filter { load(it) < ROOM && zone(it.cell).shop(b) != null && opens(it, b.color) }.minByOrNull { load(it) * 20f + zone(it.cell).let { z -> z.cost.getValue(z.shop(b)!!) } } ?: return
        b.pins--
        val z = zone(p.cell)
        g.walkers += Walker(b.color, (listOf(b.wait(b.pins)) + z.way(z.shop(b)!!).reversed().drop(1).map(Cell::pos) + deck(p, load(p))).flat(), p.id, shop = b.id)
    }
    /** A quai : on descend, on monte, un par un, puis le bateau repart. */
    private fun dwell(v: Vapo, dt: Float) {
        val b = v.boat; b.timer -= dt; if (b.timer > 0f) return
        val here = pier(v.at) ?: run { b.timer = 1f; return }
        val out = v.riders.firstOrNull { serves(here, it) }
        if (out != null) {
            v.riders -= out; b.timer = STEP
            val z = zone(here.cell); val h = g.houses.filter { it.color == out && z.home(it) }.minBy { z.cost.getValue(it.cell) }; val p = deck(here, 2)
            g.walkers += Walker(out, (listOf(p) + z.way(h.cell).map(Cell::pos)).flat(), -1); s.arrived(); s.events += Event.Ashore(here.id, b.id, p.x, out)
            return
        }
        val l = loopOf(here.id) ?: return
        val on = if (v.riders.size < SEATS) here.waiting.indexOfFirst { k -> l.any { it !== here && serves(it, k) } } else -1
        if (on >= 0) { val k = here.waiting.removeAt(on); v.riders += k; b.timer = STEP; s.events += Event.Aboard(here.id, b.id, here.pos.x, k); return }
        if (l.size < 2) { b.timer = 1f; return }
        val i = l.indexOf(here); val next = l[(i + v.dir + l.size) % l.size]
        if (s.launch(b, here.cell, next.cell)) v.at = next.id else b.timer = 1f
    }
    fun docked(b: Car) { val v = g.vapos.first { it.boat === b }; b.timer = .45f; b.way = emptyList(); s.events += Event.Moored(v.at, pier(v.at)?.pos?.x ?: 0f, v.riders.size) }

    // ---------------------------------------------------------------- places
    /** Place du passant n sur le ponton. */
    fun deck(p: Pier, n: Int): V2 { val d = bank(p.cell) ?: V2(0f, 1f); val k = n % ROOM; return p.pos + d * (17.5f + (k / 5) * 7f) + d.perp() * ((k % 5 - 2) * 7f) }
    /** Vaporetto a quai : le long du ponton, tourne comme il est arrive. */
    fun moor(v: Vapo): Pair<V2, V2> {
        val p = pier(v.at) ?: return V2(0f, 0f) to V2(1f, 0f); val d = bank(p.cell) ?: V2(0f, 1f)
        val n = g.vapos.filter { it.at == v.at && it.boat.stopped }.indexOf(v).coerceAtLeast(0)
        return p.pos + d * 5f + d.perp() * (n * 46f) to d.perp() * if (v.dir > 0) 1f else -1f
    }
    fun where(v: Vapo) = if (v.boat.stopped || v.boat.way.size < 2) moor(v).first else s.net.place(v.boat).first

    companion object {
        /** Chemin a pied le plus long depuis un ponton, ecart entre deux pontons, allure d'un passant, places. */
        private val NOWHERE = V2(0f, 0f)
        const val REACH = 230f; const val APART = 90f; const val WALK = 52f; const val ROOM = 10; const val SEATS = 8
        /** Secondes entre deux departs a pied d'un meme lieu ; pour monter ou descendre. */
        const val PACE = .9f; const val STEP = .17f
    }
}
