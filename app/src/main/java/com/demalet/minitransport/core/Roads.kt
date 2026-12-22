package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlin.math.*

/** Trame des routes : un carreau tous les 40, relie a ses huit voisins. */
object Cell {
    const val SIZE = 40f
    private const val W = 64
    fun of(p: V2) = (p.y / SIZE).roundToInt() * W + (p.x / SIZE).roundToInt()
    fun pos(c: Int) = V2((c % W) * SIZE, (c / W) * SIZE)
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
)

/** Reseau routier trace par le joueur : itineraires, ponts et circulation. */
class Roads(private val edges: MutableList<Int>, private val land: Terrain, private val highways: MutableList<Int> = ArrayList(), private val rounds: MutableList<Int> = ArrayList(), private val lights: MutableList<Int> = ArrayList()) {
    private val near = HashMap<Int, MutableList<Int>>()
    private val trees = HashMap<Int, Pair<Map<Int, Float>, Map<Int, Int>>>()
    /** Maisons et batiments : on y arrive, on ne les traverse pas. */
    var dead: Set<Int> = emptySet(); set(v) { field = v; trees.clear() }
    var wet: Set<Int> = emptySet(); private set
    /** Un pont par traversee, quelle que soit sa longueur. */
    var bridges = 0; private set
    /** Troncons sous une colline, et nombre de tunnels. */
    var dug: Set<Int> = emptySet(); private set
    var tunnels = 0; private set

    init { refresh() }

    fun has(a: Int, b: Int) = near[a]?.contains(b) == true
    fun around(c: Int): List<Int> = near[c].orEmpty()
    val nodes: Set<Int> get() = near.keys
    fun touches(c: Int) = near[c]?.isNotEmpty() == true
    fun meets(c: Int) = (near[c]?.size ?: 0) >= 3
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
        near.clear(); trees.clear()
        for (k in edges + highways) { val (a, b) = Cell.ends(k); near.getOrPut(a) { ArrayList() } += b; near.getOrPut(b) { ArrayList() } += a }
        wet = edges.filterTo(HashSet()) { k -> along(k) { land.water(it, 3f) } }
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
                for (c in Cell.ends(k).toList()) for (n in near[c].orEmpty()) Cell.key(c, n).let { if (left.remove(it)) todo += it }
            }
        }
        return n
    }

    private fun tree(from: Int) = trees.getOrPut(from) {
        val d = hashMapOf(from to 0f); val up = HashMap<Int, Int>()
        val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second })
        q += from to 0f
        while (q.isNotEmpty()) {
            val (c, l) = q.poll()!!
            if (l > d.getValue(c) || c != from && c in dead) continue
            for (n in near[c].orEmpty()) {
                val m = l + Cell.pos(c).dist(Cell.pos(n)) / if (fast(c, n)) FAST else 1f
                if (m < (d[n] ?: 1e9f)) { d[n] = m; up[n] = c; q += n to m }
            }
        }
        d to up
    }
    fun length(a: Int, b: Int): Float = tree(a).first[b] ?: 1e9f
    fun path(a: Int, b: Int): List<Int>? {
        if (a == b || length(a, b) >= 1e9f) return null
        val up = tree(a).second
        return generateSequence(b) { up[it] }.toList().reversed()
    }

    /** Position sur la chaussee : la voiture suit la meme courbe que la route dessinee, sur la voie de droite. */
    fun place(c: Car): Pair<V2, V2> {
        val w = c.way
        val a = Cell.pos(w[c.i]); val b = Cell.pos(w[min(c.i + 1, w.size - 1)])
        val l = a.dist(b); val d = (b - a).unit()
        fun arc(p0: V2, p1: V2, p2: V2, t: Float): Pair<V2, V2> {
            val q = p0 * ((1 - t) * (1 - t)) + p1 * (2 * t * (1 - t)) + p2 * (t * t)
            val e = ((p1 - p0) * (1 - t) + (p2 - p1) * t).unit()
            return q + e.perp() * LANE to e
        }
        fun half(x: V2, y: V2) = min(x.dist(y), 57f) / 2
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
        for (c in run) {
            if ((c.i until c.way.size - 1).any { !has(c.way[it], c.way[it + 1]) }) {
                val fresh = path(c.way[c.i], c.way.last())
                if (fresh == null) { lost(c); continue }
                c.way = fresh; c.i = 0; c.s = 0f
            }
            lanes.getOrPut(lane(c.way[c.i], c.way[c.i + 1])) { ArrayList() } += c
            if (c.s < CLEAR && crossing(c.way[c.i])) busy += c.way[c.i]
        }
        fun left(c: Car) = Cell.pos(c.way[c.i]).dist(Cell.pos(c.way[c.i + 1])) - c.s
        for (c in run.filter { !it.stopped }.sortedBy { left(it) }) {
            val rest = left(c)
            var gap = lanes[lane(c.way[c.i], c.way[c.i + 1])].orEmpty().filter { it !== c && (it.s > c.s || it.s == c.s && it.id < c.id) }.minOfOrNull { it.s - c.s } ?: 1e9f
            if (c.i + 2 < c.way.size) {
                val head = lanes[lane(c.way[c.i + 1], c.way[c.i + 2])].orEmpty().minOfOrNull { it.s } ?: 1e9f
                if (gap > 1e8f) gap = rest + head
                val node = c.way[c.i + 1]
                if (rest < STOP && node in lights && meets(node) && !green(node, c.way[c.i])) gap = min(gap, GAP + max(0f, rest - 9f) * .5f)
                if (rest < STOP && crossing(node)) { if (node in busy || head < GAP) gap = min(gap, GAP + max(0f, rest - 9f) * .5f) else busy += node }
            }
            // Bouchon noue : au bout d'un moment quelqu'un force le passage.
            if (c.stuck > 7f) gap = 1e9f
            val want = ((gap - GAP) * 4f).coerceIn(0f, if (fast(c.way[c.i], c.way[c.i + 1])) SPEED * FAST else SPEED)
            c.v = if (want < c.v) want else min(want, c.v + 120f * dt)
            c.stuck = if (c.v < 4f || c.stuck > 7f) c.stuck + dt else 0f
            if (c.stuck > 8.5f) c.stuck = 0f
            c.s += c.v * dt
            if (c.v * dt >= rest - .01f) {
                if (c.i + 2 < c.way.size) { c.i++; c.s = 0f } else { c.stopped = true; c.v = 0f; arrive(c) }
            }
        }
    }

    companion object { const val LANE = 6f; const val SPEED = 88f; const val FAST = 2.4f; const val GAP = 24f; const val CLEAR = 15f; const val STOP = 24f; /** Duree d'une phase de feu. */ const val LIGHT = 3.4f }
}
