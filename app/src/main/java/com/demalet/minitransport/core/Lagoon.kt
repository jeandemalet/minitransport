package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.min

/** Ponton : pose sur l'eau, contre une rive. waiting : couleurs des passants qui y attendent le vaporetto. */
@Serializable
class Pier(val id: Int, var cell: Int, val waiting: MutableList<Int> = mutableListOf()) { val pos get() = Cell.pos(cell) }

/**
 * Bateau d'un lieu : il ramasse les passants de sa couleur de porte en porte, puis les ramene. at : lieu d'attache ; stop : maison, ponton
 * ou lieu ou il est, ou celui ou il va ; cell : carreau ou il s'est arrete.
 */
@Serializable
class Vapo(val boat: Car, var at: Int, var dir: Int = 1, val riders: MutableList<Int> = mutableListOf(), val seats: Int = Lagoon.SEATS, var stop: Int = at, var cell: Int = -1) { val big get() = seats > Lagoon.SMALL }

/** Passant a pied : de chez lui vers un ponton (pier), ou du quai vers le lieu ou il va (pier = -1). way : points du chemin, x puis y. */
@Serializable
class Walker(val color: Int, val way: List<Float>, val pier: Int, var t: Float = 0f, /** Maison d'ou il vient : il y retourne si le ponton disparait. */ val shop: Int = -1) {
    private fun pt(i: Int) = V2(way[2 * i], way[2 * i + 1])
    val long by lazy { (1 until way.size / 2).sumOf { pt(it).dist(pt(it - 1)).toDouble() }.toFloat() / Lagoon.WALK }
    val pos: V2 get() { var d = t * Lagoon.WALK; for (i in 1 until way.size / 2) { val a = pt(i - 1); val b = pt(i); val l = a.dist(b); if (d < l) return a + (b - a) * (d / l); d -= l }; return pt(way.size / 2 - 1) }
}

/** Ce qu'on atteint a pied depuis un ponton : cout par carreau de terre, et carreau precedent. */
class Zone(val cost: Map<Int, Float>, val from: Map<Int, Int>) {
    fun home(h: House) = h.cell in cost
    /** Du ponton a ce carreau. */
    fun way(to: Int): List<Int> { val l = arrayListOf(to); while (true) l += from[l.last()] ?: break; return l.reversed() }
}

/**
 * La ville en bateau. Les passants attendent devant chez eux ; les bateaux de chaque lieu font la tournee des portes que l'eau longe et
 * ramenent tout le monde. Un ponton rassemble ceux qui y viennent a pied : un seul arret pour tout un quartier.
 */
class Lagoon(private val s: Sim, private val basins: Basins, val currents: Currents) {
    private val g get() = s.state
    fun piersFree() = g.pierStock - g.piers.size
    fun vaposFree() = g.vapoStock - g.vapos.count { it.big }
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
        val ends = g.highways.flatMap { Cell.ends(it).toList() }.toSet(); val quays = g.shops.map { it.cell }.toSet(); val out = LinkedHashMap<Int, V2>()
        for (n in s.net.nodes.sorted()) { if (s.net.open(n) || n in quays || n in g.rounds || n in ends) continue
            val a = s.net.around(n); if (a.size != 2 || a[0] + a[1] != 2 * n || a.any { s.net.open(it) || it in quays } || out.keys.any { Cell.pos(it).dist(Cell.pos(n)) < 90f }) continue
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
        fun over(a: Int, b: Int): Boolean { val d = spans[a] ?: return !s.net.touches(a) || a in solid; val v = (Cell.pos(b) - Cell.pos(a)).unit(); return abs(d.x * v.x + d.y * v.y) > .9f }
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
        return Pier(g.nextId++, c).also { g.piers += it }
    }
    fun move(p: Pier, c: Int): Boolean { if (!fits(c, p)) return false; empty(p); p.cell = c; for (v in g.vapos) if (v.stop == p.id) turn(v); return true }
    fun drop(p: Pier) { g.piers -= p; empty(p); for (v in g.vapos) if (v.stop == p.id) turn(v) }
    /** Son arret a disparu : le bateau choisit la suite depuis le carreau devant lui. */
    private fun turn(v: Vapo) {
        val b = v.boat; if (b.stopped || b.way.size < 2) { v.stop = -1; b.timer = .3f; return }
        b.way = listOf(b.way[b.i], b.way[b.i + 1]); b.i = 0; v.stop = -1
    }
    /** Ceux qui attendaient ou venaient a pied rentrent chez eux. */
    private fun empty(p: Pier) {
        for (w in g.walkers.filter { it.pier == p.id }) { g.walkers -= w; back(w.color, w.pos, w.shop) }
        for (k in p.waiting) back(k, p.pos); p.waiting.clear()
    }
    private fun back(color: Int, q: V2, house: Int = -1) { (g.houses.firstOrNull { it.id == house } ?: g.houses.filter { it.color == color }.minByOrNull { it.pos.dist(q) })?.let { it.pins++ } }
    private fun boat(b: Shop, seats: Int) = Vapo(Car(g.nextId++, -1, timer = .6f, long = if (seats > SMALL) 13f else 2f), b.id, seats = seats, cell = b.cell).also { g.vapos += it }
    /** Chaque lieu nouveau vient avec sa gondole. */
    internal fun gondola(b: Shop) = boat(b, SMALL)
    /** Un vaporetto prend la couleur du lieu ou on le pose. */
    fun launch(b: Shop): Vapo? = if (vaposFree() <= 0) null else boat(b, SEATS)
    private fun land(v: Vapo) { val q = where(v); val k = hue(v); for (x in v.riders) back(k, q); v.riders.clear() }
    fun recall(v: Vapo) { land(v); g.vapos -= v }
    fun move(v: Vapo, b: Shop): Boolean {
        if (v.at == b.id && v.boat.stopped && v.stop == b.id) return false
        if (hue(v) != b.color) land(v)
        v.at = b.id; dock(v, b); return true
    }
    private fun dock(v: Vapo, b: Shop) { v.stop = b.id; v.cell = b.cell; v.boat.run { stopped = true; way = emptyList(); i = 0; s = 0f; this.v = 0f; timer = .5f } }

    /** Bonne place pour le prochain ponton : le plus de passants a portee de marche, ceux que l'eau ne touche pas d'abord. */
    fun advise(): Int? {
        val had = g.piers.flatMapTo(HashSet()) { p -> g.houses.filter { zone(p.cell).home(it) }.map { it.id } }
        fun worth(c: Int): Float { val z = zone(c); return g.houses.filter { it.id !in had && z.home(it) && ports(it.color).any { b -> s.net.rest(c, b.cell) < 1e8f } }.sumOf { (if (served(it)) .6 else 3.0) + it.pins * .4 }.toFloat() }
        return basins.cells.filter { fits(it) }.map { it to worth(it) }.filter { it.second > 1f }.maxByOrNull { it.second }?.first
    }

    // ---------------------------------------------------------------- portes d'eau
    private val gates = HashMap<Int, List<Int>>(); private var gated = -1
    /** Carreaux d'eau qui longent cette maison : un bateau s'y arrete devant sa porte. */
    fun gates(h: House): List<Int> {
        if (gated != s.net.version) { gated = s.net.version; gates.clear() }
        return gates.getOrPut(h.cell) { listOf(h.cell + 64, h.cell + 1, h.cell - 1, h.cell - 64).filter { s.net.touches(it) } }
    }
    fun ports(color: Int) = g.shops.filter { it.color == color }
    fun hue(v: Vapo) = s.shop(v.at)?.color ?: 0
    /** Un bateau de sa couleur peut venir jusqu'ici. */
    fun served(h: House) = ports(h.color).any { b -> gates(h).any { s.net.rest(it, b.cell) < 1e8f } }

    /** Le plus court canal qui prolongerait une impasse jusqu'a l'eau, en gardant spare troncons en reserve : le courant s'y mettrait. */
    fun loose(spare: Int): List<Int>? {
        fun dug(w: List<Int>) = w.zipWithNext().count { (a, b) -> !s.net.has(a, b) }
        return s.net.nodes.filter { !s.net.open(it) && s.net.around(it).size == 1 }.sorted().mapNotNull { c ->
            basins.cells.filter { Cell.pos(it).dist(Cell.pos(c)) < 240f }.sortedBy { Cell.pos(it).dist(Cell.pos(c)) }.take(12).mapNotNull { s.way(listOf(c), it, 1.6f) }.minByOrNull(::dug) }
            .filter { dug(it) in 1..s.roadsFree() - spare }.minByOrNull(::dug)
    }

    // ---------------------------------------------------------------- vie
    private var call = 0f
    fun step(dt: Float) {
        currents.step(dt)
        call -= dt
        if (call <= 0f) { call = PACE; if (g.piers.isNotEmpty()) for (h in g.houses) if (h.pins > 0) summon(h) }
        for (w in g.walkers) w.t += dt
        for (w in g.walkers.filter { it.t >= it.long }) { g.walkers -= w; if (w.pier >= 0) pier(w.pier)?.let { it.waiting += w.color } }
        for (v in g.vapos.toList()) if (v.boat.stopped) dwell(v, dt)
    }
    /** Un ponton a portee de marche : on y va, sauf si un bateau arrive deja a la porte. */
    private fun summon(h: House) {
        if (g.vapos.any { it.stop == h.id }) return
        fun load(p: Pier) = p.waiting.size + g.walkers.count { it.pier == p.id }
        val p = g.piers.filter { p -> load(p) < ROOM && zone(p.cell).home(h) && ports(h.color).any { s.net.rest(p.cell, it.cell) < 1e8f } }.minByOrNull { zone(it.cell).cost.getValue(h.cell) } ?: return
        h.pins--
        g.walkers += Walker(h.color, (zone(p.cell).way(h.cell).reversed().map(Cell::pos) + deck(p, load(p))).flat(), p.id, shop = h.id)
    }
    /** A l'arret : on descend, on monte, un par un, puis le bateau repart. */
    private fun dwell(v: Vapo, dt: Float) {
        val b = v.boat; b.timer -= dt; if (b.timer > 0f) return
        val k = hue(v); val room = v.riders.size < v.seats
        s.shop(v.stop)?.let { shop ->
            if (v.riders.isEmpty()) { if (!next(v)) b.timer = .4f; return }
            v.riders.removeAt(v.riders.size - 1); b.timer = STEP; val p = moor(v).first
            g.walkers += Walker(k, listOf(p, shop.pos + shop.way * 34f + shop.way.perp() * (((b.id + v.riders.size) % 5 - 2) * 6f)).flat(), -1)
            s.arrived(); s.events += Event.Ashore(shop.id, b.id, p.x, k); return
        }
        s.house(v.stop)?.let { h -> if (room && h.pins > 0) { h.pins--; v.riders += k; b.timer = STEP; s.events += Event.Aboard(h.id, b.id, h.pos.x, k); return } }
        pier(v.stop)?.let { p -> val i = p.waiting.indexOf(k); if (room && i >= 0) { p.waiting.removeAt(i); v.riders += k; b.timer = STEP; s.events += Event.Aboard(p.id, b.id, p.pos.x, k); return } }
        if (!next(v)) home(v)
    }
    /** Arret suivant : beaucoup de monde pour peu de detour. Faux si mieux vaut rentrer, ou attendre a quai. */
    private fun next(v: Vapo): Boolean {
        val k = hue(v); val from = v.cell; val free = v.seats - v.riders.size; if (free <= 0) return false
        val ports = ports(k); fun home(c: Int) = ports.minOf { s.net.rest(c, it.cell) }
        val base = home(from); var best = -1; var at = -1; var top = if (v.riders.isEmpty()) -1e8f else 0f
        fun ask(id: Int, cells: List<Int>, wait: Int, rush: Float) {
            val due = wait - g.vapos.sumOf { if (it !== v && it.stop == id && !it.boat.stopped) it.seats - it.riders.size else 0 }; if (due <= 0) return
            val c = cells.minByOrNull { s.net.length(from, it) } ?: return; val l = s.net.length(from, c) + home(c); if (l >= 1e8f) return
            val worth = min(due, free) * EACH + rush * 900f - (l - base) * if (v.riders.isEmpty()) .55f else 1f
            if (worth > top) { top = worth; best = id; at = c }
        }
        for (h in g.houses) if (h.color == k && h.pins > 0) ask(h.id, gates(h), h.pins, h.overload)
        for (p in g.piers) p.waiting.count { it == k }.let { if (it > 0) ask(p.id, listOf(p.cell), it, 0f) }
        if (best < 0) return false
        return sail(v, best, at)
    }
    private fun sail(v: Vapo, id: Int, c: Int): Boolean {
        if (v.cell == c) { v.stop = id; v.boat.timer = .25f; return true }
        if (!s.launch(v.boat, v.cell, c)) return false
        v.stop = id; return true
    }
    private fun home(v: Vapo) {
        val b = ports(hue(v)).minByOrNull { s.net.length(v.cell, it.cell) }
        if (b != null && s.net.length(v.cell, b.cell) < 1e8f && sail(v, b.id, b.cell)) v.at = b.id else lost(v)
    }
    /** Le canal s'est referme : on rentre chez soi, le bateau revient a son lieu. */
    private fun lost(v: Vapo) { land(v); (s.shop(v.at) ?: g.shops.first()).let { v.at = it.id; dock(v, it) } }
    fun lost(b: Car) = lost(g.vapos.first { it.boat === b })
    fun docked(b: Car) {
        val v = g.vapos.first { it.boat === b }; val d = if (b.way.size > 1) (Cell.pos(b.way.last()) - Cell.pos(b.way[b.way.size - 2])).unit() else V2(1f, 0f)
        v.cell = b.way.last(); b.way = emptyList(); b.timer = if (v.stop < 0) 0f else .4f
        side(v)?.let { (_, n) -> val t = n.perp(); v.dir = if (t.x * d.x + t.y * d.y >= 0f) 1 else -1 }
        val x = Cell.pos(v.cell).x
        if (v.stop >= 0) s.events += Event.Moored(v.stop, x, v.riders.size)
        // Rentre plein : une lanterne de plus ; la derniere lance la fete.
        if (s.shop(v.stop) != null && v.riders.size >= v.seats) {
            s.events += Event.Full(b.id, x, ++g.lanterns)
            if (g.lanterns >= garland()) { g.lanterns = 0; g.feasts++; if (!g.free) g.roadStock += FEAST; s.events += Event.Feast(x) }
        }
    }

    /** Bateaux pleins qu'il faut pour la prochaine fete : un peu plus a chaque fois. */
    fun garland() = (LANTERNS + 2 * g.feasts) / if (s.on(Twist.CARNAVAL)) 2 else 1

    // ---------------------------------------------------------------- places
    /** Place du passant n sur le ponton. */
    fun deck(p: Pier, n: Int): V2 { val d = bank(p.cell) ?: V2(0f, 1f); val k = n % ROOM; return p.pos + d * (17.5f + (k / 5) * 7f) + d.perp() * ((k % 5 - 2) * 7f) }
    /** Quai ou ce bateau accoste : le point ou il se range, et le cote de la terre. */
    private fun side(v: Vapo): Pair<V2, V2>? {
        s.shop(v.stop)?.let { return it.pos + it.way * 13f to it.way }
        s.house(v.stop)?.let { h -> val c = Cell.pos(v.cell); val d = (h.pos - c).unit(); return c + d * 4.5f to d }
        pier(v.stop)?.let { p -> val d = bank(p.cell) ?: V2(0f, 1f); return p.pos + d * 5f to d }
        return null
    }
    /** Bateau a l'arret : le long du quai, tourne comme il est arrive ; plusieurs se rangent cote a cote. */
    fun moor(v: Vapo): Pair<V2, V2> {
        val (p, d) = side(v) ?: return Cell.pos(v.cell) to V2(1f, 0f)
        val n = g.vapos.filter { it.stop == v.stop && it.boat.stopped }.indexOf(v).coerceAtLeast(0)
        return p - d * (n * 11f) to d.perp() * v.dir.toFloat()
    }
    fun where(v: Vapo) = if (v.boat.stopped || v.boat.way.size < 2) moor(v).first else s.net.place(v.boat).first

    companion object {
        /** Chemin a pied le plus long depuis un ponton, ecart entre deux pontons, allure d'un passant, places. */
        private val NOWHERE = V2(0f, 0f)
        const val REACH = 230f; const val APART = 90f; const val WALK = 52f; const val ROOM = 10; /** Lanternes de la guirlande, bateaux pleins pour la premiere fete, et canaux que donne chaque fete. */ const val LANTERNS = 5; const val FEAST = 5
        const val SEATS = 8; const val SMALL = 4; /** Detour qu'un passant de plus merite. */ const val EACH = 130f
        /** Secondes entre deux departs a pied d'une meme maison ; pour monter ou descendre. */
        const val PACE = .9f; const val STEP = .17f
    }
}
