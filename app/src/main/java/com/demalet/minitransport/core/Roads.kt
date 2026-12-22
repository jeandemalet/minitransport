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

/** Voiture d'une station : un voyageur a la fois, elle part seule et rentre a vide. */
@Serializable
class Car(
    val id: Int, val home: Int, var from: Int, var to: Int, var rider: Place? = null,
    /** Carreaux a suivre, rang du carreau quitte, distance parcourue depuis. */
    var way: List<Int> = emptyList(), var i: Int = 0, var s: Float = 0f, var v: Float = 0f,
    var stopped: Boolean = true, var timer: Float = 0f, var stuck: Float = 0f,
)

/** Reseau routier trace par le joueur : itineraires, ponts et circulation. */
class Roads(private val edges: MutableList<Int>, private val land: Terrain) {
    private val near = HashMap<Int, MutableList<Int>>()
    private val trees = HashMap<Int, Pair<Map<Int, Float>, Map<Int, Int>>>()
    var wet: Set<Int> = emptySet(); private set
    /** Un pont par traversee, quelle que soit sa longueur. */
    var bridges = 0; private set

    init { refresh() }

    fun has(a: Int, b: Int) = near[a]?.contains(b) == true
    fun touches(c: Int) = near[c]?.isNotEmpty() == true
    fun crossing(c: Int) = (near[c]?.size ?: 0) >= 3
    fun add(a: Int, b: Int) { edges += Cell.key(a, b); refresh() }
    fun drop(a: Int, b: Int) { edges.remove(Cell.key(a, b)); refresh() }

    private fun overWater(k: Int): Boolean { val (a, b) = Cell.ends(k); val p = Cell.pos(a); val q = Cell.pos(b); return (0..6).any { land.water(p + (q - p) * (it / 6f), 3f) } }

    private fun refresh() {
        near.clear(); trees.clear()
        for (k in edges) { val (a, b) = Cell.ends(k); near.getOrPut(a) { ArrayList() } += b; near.getOrPut(b) { ArrayList() } += a }
        wet = edges.filterTo(HashSet()) { overWater(it) }
        val left = wet.toMutableSet()
        bridges = 0
        while (left.isNotEmpty()) {
            bridges++
            val todo = arrayListOf(left.first().also { left -= it })
            while (todo.isNotEmpty()) {
                val k = todo.removeAt(todo.size - 1)
                for (c in Cell.ends(k).toList()) for (n in near[c].orEmpty()) Cell.key(c, n).let { if (left.remove(it)) todo += it }
            }
        }
    }

    private fun tree(from: Int) = trees.getOrPut(from) {
        val d = hashMapOf(from to 0f); val up = HashMap<Int, Int>()
        val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second })
        q += from to 0f
        while (q.isNotEmpty()) {
            val (c, l) = q.poll()!!
            if (l > d.getValue(c)) continue
            for (n in near[c].orEmpty()) {
                val m = l + Cell.pos(c).dist(Cell.pos(n))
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

    fun place(c: Car): Pair<V2, V2> {
        val a = Cell.pos(c.way[c.i]); val b = Cell.pos(c.way[min(c.i + 1, c.way.size - 1)])
        val d = (b - a).unit()
        // On roule a droite.
        return a + d * c.s + V2(-d.y, d.x) * LANE to d
    }

    /** Fait avancer les voitures : chacune garde ses distances, un carrefour n'en laisse passer qu'une. */
    fun flow(cars: List<Car>, dt: Float, arrive: (Car) -> Unit, lost: (Car) -> Unit) {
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
                if (rest < STOP && crossing(node)) { if (node in busy || head < GAP) gap = min(gap, GAP + max(0f, rest - 9f) * .5f) else busy += node }
            }
            // Bouchon noue : au bout d'un moment quelqu'un force le passage.
            if (c.stuck > 7f) gap = 1e9f
            val want = ((gap - GAP) * 4f).coerceIn(0f, SPEED)
            c.v = if (want < c.v) want else min(want, c.v + 120f * dt)
            c.stuck = if (c.v < 4f || c.stuck > 7f) c.stuck + dt else 0f
            if (c.stuck > 8.5f) c.stuck = 0f
            c.s += c.v * dt
            if (c.v * dt >= rest - .01f) {
                if (c.i + 2 < c.way.size) { c.i++; c.s = 0f } else { c.stopped = true; c.v = 0f; arrive(c) }
            }
        }
    }

    companion object { const val LANE = 5f; const val SPEED = 74f; const val GAP = 19f; const val CLEAR = 13f; const val STOP = 20f }
}
