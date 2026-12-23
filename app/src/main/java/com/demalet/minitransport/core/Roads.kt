package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlin.math.*

/** Trame des routes : un carreau tous les 40, relie a ses huit voisins. */
object Cell {
    const val SIZE = 40f
    private const val W = 64
    fun of(p: V2) = (p.y / SIZE).roundToInt() * W + (p.x / SIZE).roundToInt()
    /** Centres des carreaux, poses une fois pour toutes. */
    private val centres = Array(W * W) { V2((it % W) * SIZE, (it / W) * SIZE) }
    fun pos(c: Int) = if (c in 0 until W * W) centres[c] else V2((c % W) * SIZE, (c / W) * SIZE)
    /** Carreau voisin de a en direction de b. */
    fun toward(a: Int, b: Int) = a + (b % W - a % W).sign + (b / W - a / W).sign * W
    fun next(a: Int, b: Int) = a != b && abs(a % W - b % W) <= 1 && abs(a / W - b / W) <= 1
    fun key(a: Int, b: Int) = min(a, b) * 4096 + max(a, b)
    fun ends(k: Int) = k / 4096 to k % 4096
}

/** Maison : deux voitures de sa couleur, qui servent les batiments de la meme couleur. */
@Serializable
class House(val id: Int, val color: Int, val cell: Int, val born: Float) { val pos get() = Cell.pos(cell) }

/** Batiment : on y entre par cell ; il s'etend dans la direction dir. pins : demandes en attente. */
@Serializable
class Shop(
    val id: Int, val color: Int, val cell: Int, val dir: Int, val born: Float,
    var pins: Int = 0, var next: Float = 6f, var overload: Float = 0f,
) {
    val pos get() = Cell.pos(cell)
    val way get() = DIRS[dir]
    val body get() = pos + way * 60f
    /** Carreaux couverts : aucune route n'y passe. */
    val covers get() = listOf(40f, 80f).flatMap { a -> listOf(-40f, 0f, 40f).map { b -> Cell.of(pos + way * a + way.perp() * b) } }
    companion object { val DIRS = listOf(V2(1f, 0f), V2(0f, 1f), V2(-1f, 0f), V2(0f, -1f)) }
}

/** Voiture d'une maison : elle va chercher une demande au batiment de sa couleur, puis rentre. */
@Serializable
class Car(
    val id: Int, val home: Int, var to: Int = -1, var loaded: Boolean = false,
    /** Carreaux a suivre, rang du carreau quitte, distance parcourue depuis. */
    var way: List<Int> = emptyList(), var i: Int = 0, var s: Float = 0f, var v: Float = 0f,
    var stopped: Boolean = true, var timer: Float = 0f, var stuck: Float = 0f,
) {
    /** Trace pour lequel ce trajet a ete verifie, et distance jusqu'au prochain carreau. */
    @kotlinx.serialization.Transient internal var seen = -1
    @kotlinx.serialization.Transient internal var seenWay: List<Int>? = null
    @kotlinx.serialization.Transient internal var rest = 0f
}
private val NEAREST = compareBy<Car> { it.rest }

/** Reseau routier trace par le joueur : itineraires, ponts et circulation. */
class Roads(private val edges: MutableList<Int>, private val land: Terrain, private val highways: MutableList<Int> = ArrayList(), private val rounds: MutableList<Int> = ArrayList(), private val lights: MutableList<Int> = ArrayList(),
    /** Jeu de canaux : l'eau deja la, et les ecluses posees. */ private val basins: Basins? = null, val locks: MutableList<Int> = ArrayList()) {
    /** Voisins de chaque carreau, lus des milliers de fois par image : un tableau, pas une table. */
    private val near = arrayOfNulls<ArrayList<Int>>(CELLS)
    private val many = BooleanArray(CELLS)
    private fun by(c: Int): List<Int> = near.getOrNull(c) ?: emptyList()
    // Avant init, qui les vide.
    private val turns = HashMap<Triple<Int, Int, Int>, Turn>()
    /** Plus courts trajets depuis un carreau : distance et carreau precedent, par rang de carreau relie. */
    private class Tree(val far: FloatArray, val up: IntArray)
    private val trees = HashMap<Int, Tree>()
    private val rank = IntArray(CELLS)
    /** Carreaux relies. Declare avant init, qui le remplit des la reprise d'une partie. */
    var nodes: Set<Int> = emptySet(); private set
    private var linked = IntArray(0)
    /** Maisons et batiments : on y arrive, on ne les traverse pas. */
    var dead: Set<Int> = emptySet(); set(v) { field = v; trees.clear(); fill() }
    var wet: Set<Int> = emptySet(); private set
    /** Un pont par traversee, quelle que soit sa longueur. */
    var bridges = 0; private set
    /** Troncons sous une colline, et nombre de tunnels. */
    var dug: Set<Int> = emptySet(); private set
    var tunnels = 0; private set

    // ---------------------------------------------------------------- canaux
    /** Eau naturelle : on y navigue partout, sans attendre a un croisement. */
    fun open(c: Int) = basins != null && c in basins.cells
    fun natural(a: Int, b: Int) = basins != null && Cell.key(a, b) in basins.lanes
    fun lock(a: Int, b: Int) = locks.isNotEmpty() && Cell.key(a, b) in locks
    /** Niveau de l'eau sur chaque carreau relie a un plan d'eau ; un canal a sec n'y est pas. */
    var levels: Map<Int, Int> = emptyMap(); private set
    /** Marches que rattrape une ecluse. */
    fun step(k: Int): Int { val (a, b) = Cell.ends(k); return abs((levels[a] ?: return 1) - (levels[b] ?: return 1)).coerceAtLeast(1) }
    private fun fill() {
        val b = basins ?: return; val out = HashMap(b.cells); val todo = ArrayList(b.cells.keys)
        while (todo.isNotEmpty()) { val c = todo.removeAt(todo.size - 1); if (c in dead) continue; for (n in by(c)) if (n !in out && !lock(c, n)) { out[n] = out.getValue(c); todo += n } }
        levels = out
    }
    /** Allure : une peniche va moins vite qu'une voiture. */
    private val pace = if (basins == null) SPEED else BARGE
    private fun sas(k: Int) = Cell.ends(k).let { (a, b) -> Cell.pos(a).dist(Cell.pos(b)) } / (LOCK * (.6f + .4f * step(k)))

    init { refresh() }

    fun has(a: Int, b: Int): Boolean { val l = near.getOrNull(a) ?: return false; for (i in l.indices) if (l[i] == b) return true; return false }
    fun around(c: Int): List<Int> = by(c)
    fun touches(c: Int) = near.getOrNull(c) != null
    fun meets(c: Int) = c in many.indices && many[c]
    /** Un rond-point laisse entrer plusieurs voitures a la fois. */
    fun crossing(c: Int) = meets(c) && c !in rounds && c !in lights
    fun fast(a: Int, b: Int) = highways.isNotEmpty() && Cell.key(a, b) in highways
    fun addFast(a: Int, b: Int) { highways += Cell.key(a, b); refresh() }
    fun dropFast(k: Int) { highways.remove(k); refresh() }
    /** Sortie la plus proche quand on roule au milieu d'une autoroute. */
    fun ramp(p: V2): Int? = highways.minByOrNull { val (a, b) = Cell.ends(it); distToSegment(p, Cell.pos(a), Cell.pos(b)) }?.let { val (a, b) = Cell.ends(it); if (Cell.pos(a).dist(p) < Cell.pos(b).dist(p)) a else b }
    fun add(a: Int, b: Int) { edges += Cell.key(a, b); refresh() }
    fun drop(a: Int, b: Int) { edges.remove(Cell.key(a, b)); refresh() }

    private fun along(k: Int, test: (V2) -> Boolean): Boolean { val (a, b) = Cell.ends(k); val p = Cell.pos(a); val q = Cell.pos(b); return (0..6).any { test(p + (q - p) * (it / 6f)) } }

    // ---------------------------------------------------------------- feux
    private var clock = 0f
    private fun way(from: Int, to: Int): Int { val d = Cell.pos(to) - Cell.pos(from); return ((atan2(d.y, d.x) / (PI.toFloat() / 4)).roundToInt() + 8) % 8 }
    /** Le feu ouvre tour a tour l'axe principal du carrefour, puis les autres branches ; un court rouge general entre les deux. */
    fun green(node: Int, from: Int): Boolean {
        val dirs = around(node).map { way(node, it) }
        val main = (dirs.firstOrNull { (it + 4) % 8 in dirs } ?: dirs.firstOrNull() ?: return true) % 4
        val t = (clock + node % 7) % (2 * LIGHT)
        return t % LIGHT < LIGHT - .7f && (way(node, from) % 4 == main) == (t < LIGHT)
    }

    /** Change a chaque modification du trace. */
    var version = 0; private set
    private fun refresh() {
        version++
        near.fill(null); trees.clear(); turns.clear()
        val all = HashSet<Int>()
        fun tie(a: Int, b: Int) { (near[a] ?: ArrayList<Int>(4).also { near[a] = it; all += a }) += b }
        for (k in if (basins == null) edges + highways else edges + highways + basins.lanes) { val (a, b) = Cell.ends(k); tie(a, b); tie(b, a) }
        nodes = all; linked = all.toIntArray(); rank.fill(-1); for (i in linked.indices) { val c = linked[i]; rank[c] = i }
        for (c in many.indices) many[c] = (near[c]?.size ?: 0) >= 3 && !open(c)
        fill()
        wet = if (basins != null) emptySet() else edges.filterTo(HashSet()) { k -> along(k) { land.water(it, 3f) } }
        dug = if (land.hills.isEmpty()) emptySet() else edges.filterTo(HashSet()) { k -> along(k) { land.hill(it) } }
        bridges = runs(wet); tunnels = runs(dug)
    }
    /** Ouvrages distincts : des troncons qui se suivent n'en font qu'un. */
    private fun runs(set: Set<Int>): Int {
        val left = set.toMutableSet(); var n = 0
        while (left.isNotEmpty()) {
            n++
            val todo = arrayListOf(left.first().also { left -= it })
            while (todo.isNotEmpty()) {
                val k = todo.removeAt(todo.size - 1)
                for (c in Cell.ends(k).toList()) for (n in by(c)) Cell.key(c, n).let { if (left.remove(it)) todo += it }
            }
        }
        return n
    }

    private fun tree(from: Int) = trees.getOrPut(from) { grow(from, emptyMap()) }
    /** Peniches qui ont encore chaque ecluse sur leur route. */
    private fun queues(cars: List<Car>): Map<Int, Int> { val out = HashMap<Int, Int>(); for (c in cars) if (!c.stopped) for (i in c.i until c.way.size - 1) if (lock(c.way[i], c.way[i + 1])) out.merge(Cell.key(c.way[i], c.way[i + 1]), 1, Int::plus); return out }
    /** Trajet qui se repartit entre les ecluses : une file d'attente vaut un detour. */
    fun route(a: Int, b: Int, cars: List<Car>): List<Int>? {
        if (locks.size < 2) return path(a, b)
        if (a == b || length(a, b) >= 1e9f) return null
        return back(grow(a, queues(cars)), b)
    }
    private fun back(t: Tree, b: Int): List<Int> { val out = ArrayList<Int>(); var c = b; while (c >= 0) { out += c; c = t.up[rank[c]] }; out.reverse(); return out }
    /** Tas binaire en tableaux : carreaux a visiter, le plus proche d'abord. */
    private var heapAt = FloatArray(256)
    private var heapOf = IntArray(256)
    private var heaped = 0
    private fun push(c: Int, l: Float) {
        if (heaped == heapOf.size) { heapAt = heapAt.copyOf(heaped * 2); heapOf = heapOf.copyOf(heaped * 2) }
        var i = heaped++
        while (i > 0) { val p = (i - 1) / 2; if (heapAt[p] <= l) break; heapAt[i] = heapAt[p]; heapOf[i] = heapOf[p]; i = p }
        heapAt[i] = l; heapOf[i] = c
    }
    private fun pop() {
        val l = heapAt[--heaped]; val c = heapOf[heaped]; var i = 0
        while (true) { var k = 2 * i + 1; if (k >= heaped) break; if (k + 1 < heaped && heapAt[k + 1] < heapAt[k]) k++; if (heapAt[k] >= l) break; heapAt[i] = heapAt[k]; heapOf[i] = heapOf[k]; i = k }
        if (heaped > 0) { heapAt[i] = l; heapOf[i] = c }
    }
    private fun grow(from: Int, wait: Map<Int, Int>): Tree {
        val t = Tree(FloatArray(linked.size) { 1e9f }, IntArray(linked.size) { -1 })
        if (from !in rank.indices || rank[from] < 0) return t
        t.far[rank[from]] = 0f; heaped = 0; push(from, 0f)
        while (heaped > 0) {
            val c = heapOf[0]; val l = heapAt[0]; pop()
            if (l > t.far[rank[c]] || c != from && c in dead) continue
            val to = near[c] ?: continue
            for (i in to.indices) {
                val n = to[i]
                val m = l + (if (lock(c, n)) pace * LOCK * (.8f + .4f * step(Cell.key(c, n)) + 1.3f * (wait[Cell.key(c, n)] ?: 0)) else Cell.pos(c).dist(Cell.pos(n)) / if (fast(c, n)) FAST else 1f)
                val r = rank[n]; if (m < t.far[r]) { t.far[r] = m; t.up[r] = c; push(n, m) }
            }
        }
        return t
    }
    fun length(a: Int, b: Int): Float = if (a == b) 0f else if (b !in rank.indices || rank[b] < 0) 1e9f else tree(a).far[rank[b]]
    fun path(a: Int, b: Int): List<Int>? = if (a == b || length(a, b) >= 1e9f) null else back(tree(a), b)

    // ---------------------------------------------------------------- ronds-points
    /** Passage d'une branche a une autre par l'anneau, toujours dans le meme sens. w : longueurs nominales avant et apres le centre. */
    private class Turn(val track: Track, val before: Float, val after: Float) { val rate = (before + after) / track.length }
    fun round(c: Int) = c in rounds && meets(c)
    private fun half(x: V2, y: V2) = min(x.dist(y), 57f) / 2
    private fun turn(z: Int, a: Int, b: Int) = turns.getOrPut(Triple(z, a, b)) {
        val o = Cell.pos(a); val u = (Cell.pos(z) - o).unit(); val v = (Cell.pos(b) - o).unit(); val before = half(Cell.pos(z), o); val after = half(o, Cell.pos(b))
        val from = atan2(u.y, u.x); val pi2 = 2 * PI.toFloat(); val sweep = (from - atan2(v.y, v.x)).mod(pi2).let { if (it < .05f) pi2 else it }
        val phi = min(.7f, sweep * .4f); val out = ArrayList<V2>()
        fun on(t: Float) = o + V2(cos(t), sin(t)) * RING
        fun bend(p: V2, q: V2, e: V2) { for (i in 0..5) { val t = i / 5f; out += p * ((1 - t) * (1 - t)) + q * (2 * t * (1 - t)) + e * (t * t) } }
        val side = u.perp() * -LANE; bend(o + u * before + side, o + u * min(before - 2f, RING * .94f) + side, on(from - phi))
        val n = max(2, ((sweep - 2 * phi) / .16f).toInt()); for (i in 1 until n) out += on(from - phi - (sweep - 2 * phi) * i / n)
        val far = v.perp() * LANE; bend(on(from - sweep + phi), o + v * min(after - 2f, RING * .94f) + far, o + v * after + far)
        Turn(Track(out), before, after)
    }
    /** Voiture engagee dans un anneau : son centre, le virage, et la distance deja faite dedans. */
    private fun ring(c: Car): Triple<Int, Turn, Float>? {
        val w = c.way; if (rounds.isEmpty() || c.i + 1 >= w.size) return null
        if (c.i > 0 && round(w[c.i])) turn(w[c.i - 1], w[c.i], w[c.i + 1]).let { if (c.s < it.after) return Triple(w[c.i], it, (it.before + c.s) / it.rate) }
        if (c.i + 2 < w.size && round(w[c.i + 1])) turn(w[c.i], w[c.i + 1], w[c.i + 2]).let { val s = c.s - (Cell.pos(w[c.i]).dist(Cell.pos(w[c.i + 1])) - it.before); if (s > 0f) return Triple(w[c.i + 1], it, s / it.rate) }
        return null
    }

    /** Position sur la chaussee : la voiture suit la meme courbe que la route dessinee, sur la voie de droite. */
    fun place(c: Car): Pair<V2, V2> {
        ring(c)?.let { (_, t, s) -> return t.track.at(s) to (t.track.at(s + 3f) - t.track.at(max(0f, s - 3f))).unit() }
        val w = c.way
        val a = Cell.pos(w[c.i]); val b = Cell.pos(w[min(c.i + 1, w.size - 1)])
        val l = a.dist(b); val d = (b - a).unit()
        fun arc(p0: V2, p1: V2, p2: V2, t: Float): Pair<V2, V2> {
            val q = p0 * ((1 - t) * (1 - t)) + p1 * (2 * t * (1 - t)) + p2 * (t * t)
            val e = ((p1 - p0) * (1 - t) + (p2 - p1) * t).unit()
            return q + e.perp() * LANE to e
        }
        if (c.i > 0 && c.s < half(a, b)) {
            val z = Cell.pos(w[c.i - 1])
            return arc(a - (a - z).unit() * half(z, a), a, a + d * half(a, b), .5f + .5f * c.s / half(a, b))
        }
        if (c.i + 2 < w.size && l - c.s < half(a, b)) {
            val z = Cell.pos(w[c.i + 2])
            return arc(b - d * half(a, b), b, b + (z - b).unit() * half(b, z), .5f - .5f * (l - c.s) / half(a, b))
        }
        return a + d * c.s + d.perp() * LANE to d
    }

    /** Fait avancer les voitures : chacune garde ses distances, un carrefour n'en laisse passer qu'une. */
    fun flow(cars: List<Car>, dt: Float, arrive: (Car) -> Unit, lost: (Car) -> Unit) {
        clock += dt
        val run = cars.filter { !it.stopped }
        if (run.isEmpty()) return
        fun lane(a: Int, b: Int) = a * 4096 + b
        val lanes = HashMap<Int, MutableList<Car>>()
        val busy = HashSet<Int>()
        // Un seul bateau dans un sas, dans un sens ou dans l'autre.
        val sluice = HashSet<Int>()
        for (c in run) {
            // Le trajet n'est relu que si le trace a change depuis.
            if (c.seen != version || c.seenWay !== c.way) { c.seen = version; c.seenWay = c.way; if ((c.i until c.way.size - 1).any { !has(c.way[it], c.way[it + 1]) }) {
                val fresh = path(c.way[c.i], c.way.last())
                if (fresh == null) { lost(c); continue }
                c.way = fresh; c.i = 0; c.s = 0f; c.seenWay = fresh
            } }
            lanes.getOrPut(lane(c.way[c.i], c.way[c.i + 1])) { ArrayList() } += c
            if (c.s < CLEAR && crossing(c.way[c.i])) busy += c.way[c.i]
            if (lock(c.way[c.i], c.way[c.i + 1])) sluice += Cell.key(c.way[c.i], c.way[c.i + 1])
        }
        // Dans les anneaux : qui y roule, et ou.
        val inside = HashMap<Int, MutableList<Triple<Car, Float, Float>>>()
        val rings = HashMap<Car, Triple<Int, Turn, Float>>()
        fun angle(o: V2, p: V2) = atan2(p.y - o.y, p.x - o.x)
        fun join(c: Car, r: Triple<Int, Turn, Float>) { rings[c] = r; val o = Cell.pos(r.first); val t = r.second.track; inside.getOrPut(r.first) { ArrayList() } += Triple(c, angle(o, t.at(r.third)), (t.length - r.third) / RING) }
        if (rounds.isNotEmpty()) for (c in run) if (!c.stopped) ring(c)?.let { join(c, it) }
        val full = 2 * PI.toFloat()
        fun left(c: Car) = Cell.pos(c.way[c.i]).dist(Cell.pos(c.way[c.i + 1])) - c.s
        val order = ArrayList<Car>(run.size); for (c in run) if (!c.stopped) { c.rest = left(c); order += c }; order.sortWith(NEAREST)
        for (c in order) {
            val rest = c.rest
            var gap = 1e9f; lanes[lane(c.way[c.i], c.way[c.i + 1])]?.let { l -> for (o in l) if (o !== c && (o.s > c.s || o.s == c.s && o.id < c.id)) gap = min(gap, o.s - c.s) }
            if (c.i + 2 < c.way.size) {
                val head = lanes[lane(c.way[c.i + 1], c.way[c.i + 2])].orEmpty().minOfOrNull { it.s } ?: 1e9f
                if (gap > 1e8f) gap = rest + head
                val node = c.way[c.i + 1]
                if (rest < STOP && node in lights && meets(node) && !green(node, c.way[c.i])) gap = min(gap, GAP + max(0f, rest - 9f) * .5f)
                if (rest < STOP && lock(node, c.way[c.i + 2])) Cell.key(node, c.way[c.i + 2]).let { if (it in sluice) { gap = min(gap, GAP + max(0f, rest - 4f) * .5f); c.stuck = 0f } else sluice += it }
                if (rest < STOP && crossing(node)) { if (node in busy || head < GAP) gap = min(gap, GAP + max(0f, rest - 9f) * .5f) else busy += node }
            }
            val here = rings[c]
            if (here != null) {
                // Dans l'anneau, on suit la voiture de devant.
                val mine = inside.getValue(here.first).first { it.first === c }
                for ((o, a, _) in inside.getValue(here.first)) if (o !== c) { val d = (mine.second - a).mod(full); if (d < min(mine.third + .5f, 2.6f)) gap = min(gap, d * RING * 1.15f) }
            } else if (c.i + 2 < c.way.size && round(c.way[c.i + 1])) {
                // A l'entree, priorite a ceux qui tournent deja.
                val node = c.way[c.i + 1]; val t = turn(c.way[c.i], node, c.way[c.i + 2])
                if (rest < t.before + 9f) {
                    val gate = angle(Cell.pos(node), Cell.pos(c.way[c.i])) - .5f
                    if (inside[node].orEmpty().any { (_, a, more) -> val come = (a - gate).mod(full); val gone = (gate - a).mod(full); come < 1.45f && more > come || gone < 1.15f }) gap = min(gap, GAP + max(0f, rest - t.before - 1f) * .5f)
                    else if (rest < t.before + 2f) join(c, Triple(node, t, 0f))
                }
            }
            // Bouchon noue : au bout d'un moment quelqu'un force le passage.
            if (c.stuck > 7f) gap = 1e9f
            val want = ((gap - GAP) * 4f).coerceIn(0f, if (lock(c.way[c.i], c.way[c.i + 1])) sas(Cell.key(c.way[c.i], c.way[c.i + 1])) else if (fast(c.way[c.i], c.way[c.i + 1])) pace * FAST else pace)
            c.v = if (want < c.v) want else min(want, c.v + 120f * dt)
            c.stuck = if (c.v < 4f || c.stuck > 7f) c.stuck + dt else 0f
            if (c.stuck > 8.5f) c.stuck = 0f
            val go = c.v * dt * (here?.second?.rate ?: 1f)
            c.s += go
            if (go >= rest - .01f) {
                if (c.i + 2 < c.way.size) { c.i++; c.s = 0f } else { c.stopped = true; c.v = 0f; arrive(c) }
            }
        }
    }

    companion object { private const val CELLS = 64 * 64; const val LANE = 6f; /** Vitesse d'une peniche ; secondes dans un sas d'une marche. */ const val BARGE = 66f; const val LOCK = 1.9f; /** Rayon du milieu de l'anneau. */ const val RING = 18.5f; const val SPEED = 88f; const val FAST = 2.4f; const val GAP = 24f; const val CLEAR = 15f; const val STOP = 24f; /** Duree d'une phase de feu. */ const val LIGHT = 3.4f }
}
