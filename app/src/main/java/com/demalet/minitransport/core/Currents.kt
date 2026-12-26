package com.demalet.minitransport.core

import kotlin.math.max
import kotlin.math.min

/** Ce que l'eau d'une ville a de particulier, a partir du deuxieme jour. L'eau qui court y echappe toujours. */
enum class Water(val title: String, val boon: String) {
    MAREE("Marée", "À marée basse, les impasses s'envasent ; l'eau qui court reste libre"),
    FLEUVE("Fleuve", "Le fleuve porte les bateaux dans son sens et les freine dans l'autre"),
    VENT("Vent", "Sur l'eau libre, vite dans le sens du vent ; il tourne chaque soir"),
    GEL("Gel", "La nuit, l'eau sans bateau gèle ; l'eau qui court ne gèle jamais"),
    LOTUS("Nénuphars", "Les impasses peu empruntées se couvrent de nénuphars"),
}
val WATERS = mapOf(
    "v_venise" to Water.MAREE, "v_hambourg" to Water.MAREE, "v_recife" to Water.MAREE, "v_lauderdale" to Water.MAREE, "v_chioggia" to Water.MAREE,
    "v_bangkok" to Water.FLEUVE, "v_strasbourg" to Water.FLEUVE, "v_cantho" to Water.FLEUVE, "v_tigre" to Water.FLEUVE, "v_rotterdam" to Water.FLEUVE,
    "v_copenhague" to Water.VENT, "v_sete" to Water.VENT, "v_annecy" to Water.VENT, "v_aveiro" to Water.VENT,
    "v_amsterdam" to Water.GEL, "v_stockholm" to Water.GEL, "v_bruges" to Water.GEL,
    "v_suzhou" to Water.LOTUS, "v_giethoorn" to Water.LOTUS, "v_srinagar" to Water.LOTUS, "v_alappuzha" to Water.LOTUS, "v_xochimilco" to Water.LOTUS)

/** Allure de l'eau d'un carreau a son voisin, selon le sens. */
interface Pull { fun ready(); fun at(a: Int, b: Int): Float }

/**
 * Le courant des canaux. Un canal ouvert aux deux bouts, sur l'eau deja la ou sur un autre canal, se met a couler dans le sens du
 * trace ; une impasse dort. On y va plus vite dans le sens de l'eau, et lentement contre elle.
 */
class Currents(private val s: Sim, private val basins: Basins, private val net: Roads) : Pull {
    private val g get() = s.state
    val kind = WATERS[g.city] ?: Water.MAREE
    val awake get() = g.day >= 1
    private val rates = FloatArray(4096 * 8) { 1f }
    private fun slot(a: Int, b: Int): Int { val d = b - a; return a * 8 + when (d) { 1 -> 0; 65 -> 1; 64 -> 2; 63 -> 3; -1 -> 4; -65 -> 5; -64 -> 6; else -> 7 } }
    /** Canaux qui courent, carreau par carreau, dans le sens de l'eau, et sens de chaque troncon : vrai du petit carreau au grand. */
    val streams: List<List<Int>> get() { ready(); return flows }
    private var flows: List<List<Int>> = emptyList()
    private val sense = HashMap<Int, Boolean>()
    private var quick: Set<Int> = emptySet()
    /** Change quand un sens, un gel ou une vase change. */
    var mood = 0; private set
    private var seen = -1; private var dug = -1
    /** Dernier passage d'un bateau par carreau, en secondes de partie ; negatif : jamais. */
    private val trod = FloatArray(4096) { -1f }
    /** Eau prise : gel, vase ou nenuphars. */
    val held = BooleanArray(4096)
    var low = false; private set
    private var wind = -1; private var tick = 0f

    /** 1 dans le sens de l'eau, -1 contre elle, 0 si elle dort. */
    fun runs(a: Int, b: Int): Int { ready(); return sense[Cell.key(a, b)]?.let { if (it == a < b) 1 else -1 } ?: 0 }
    fun still(c: Int): Boolean { ready(); return c !in quick }
    override fun ready() { if (seen != net.version) { val first = seen < 0; seen = net.version; chart(first); weather(); rate() } }
    override fun at(a: Int, b: Int) = rates[slot(a, b)]

    /** Le doigt a trace ce troncon de a vers b. */
    fun draw(a: Int, b: Int) { val k = Cell.key(a, b); if (a > b) g.flows += k else g.flows -= k }

    /** Troncons qui ne sont pas des impasses : ceux qu'aucun pont du graphe ne porte, toute l'eau deja la ne comptant que pour un point. */
    private fun chart(first: Boolean) {
        val keys = g.roads + g.highways; val own = g.roads.size; g.flows.retainAll(g.roads.toHashSet())
        fun n(c: Int) = if (net.open(c)) 0 else c
        val at = HashMap<Int, ArrayList<Int>>(); val a = IntArray(keys.size); val b = IntArray(keys.size)
        for ((i, k) in keys.withIndex()) { val (x, y) = Cell.ends(k); a[i] = n(x); b[i] = n(y); at.getOrPut(a[i]) { ArrayList() } += i; if (a[i] != b[i]) at.getOrPut(b[i]) { ArrayList() } += i }
        val order = HashMap<Int, Int>(); val low = HashMap<Int, Int>(); val dead = BooleanArray(keys.size)
        fun walk(v: Int, by: Int) {
            order[v] = order.size; low[v] = order.getValue(v)
            for (e in at.getValue(v)) { if (e == by) continue; val w = a[e] + b[e] - v; if (w == v) continue
                if (w in order) low[v] = min(low.getValue(v), order.getValue(w)) else { walk(w, e); low[v] = min(low.getValue(v), low.getValue(w)); if (low.getValue(w) > order.getValue(v)) dead[e] = true } }
        }
        for (v in at.keys.sorted()) if (v !in order) walk(v, -1)
        // Chaines entre deux carrefours : le dernier troncon trace donne le sens a toute la chaine.
        val run = LinkedHashMap<Int, Int>(); for (i in 0 until own) if (!dead[i]) run[keys[i]] = i
        val by = HashMap<Int, ArrayList<Int>>(); for (k in run.keys) { val (x, y) = Cell.ends(k); by.getOrPut(x) { ArrayList() } += y; by.getOrPut(y) { ArrayList() } += x }
        val old = HashMap(sense); sense.clear(); val left = LinkedHashSet(run.keys); val out = ArrayList<List<Int>>(); var fresh: V2? = null
        while (left.isNotEmpty()) {
            val k = left.first(); left -= k; val (x, y) = Cell.ends(k); val l = ArrayDeque(listOf(x, y))
            fun more(end: Int): Int? = if (net.open(end) || by.getValue(end).size != 2) null else by.getValue(end).firstOrNull { left.remove(Cell.key(end, it)) }
            while (true) l.addLast(more(l.last()) ?: break); while (true) l.addFirst(more(l.first()) ?: break)
            val pairs = l.zipWithNext(); val (p, q) = pairs.maxBy { (c, d) -> run.getValue(Cell.key(c, d)) }
            // Le troncon le plus recent va-t-il de p vers q ?
            val with = (p > q) == (Cell.key(p, q) in g.flows); val way = if (with) l.toList() else l.reversed()
            for ((c, d) in way.zipWithNext()) { draw(c, d); val e = Cell.key(c, d); sense[e] = c < d; if (e !in old && fresh == null) fresh = Cell.pos(way[way.size / 2]) }
            out += way
        }
        flows = out; quick = sense.keys.flatMapTo(HashSet()) { Cell.ends(it).toList() }; mood++
        for (k in g.roads) for (c in Cell.ends(k).toList()) if (trod[c] < 0f) trod[c] = g.time
        if (!first && fresh != null && !quiet) s.events += Event.Stream(fresh.x, fresh.y, true)
    }
    /** Pendant la reprise d'une partie, rien ne sonne. */
    internal var quiet = false

    /** Canal qui court sous le doigt. */
    fun near(p: V2, reach: Float): List<Int>? { ready(); return flows.map { l -> l to l.zipWithNext().minOf { (a, b) -> distToSegment(p, Cell.pos(a), Cell.pos(b)) } }.filter { it.second < reach }.minByOrNull { it.second }?.first }
    /** L'eau repart dans l'autre sens. */
    fun flip(l: List<Int>) {
        for ((a, b) in l.zipWithNext()) { draw(b, a); sense[Cell.key(a, b)] = b < a }
        flows = flows.map { if (it === l) l.reversed() else it }; mood++; rate()
        val m = Cell.pos(l[l.size / 2]); s.events += Event.Stream(m.x, m.y, false)
    }

    // ---------------------------------------------------------------- l'eau de la ville
    /** Sens du fleuve en chaque carreau, une fois pour toutes. */
    private val drift: Map<Int, V2> by lazy {
        val big = s.land.rivers.filter { it.width >= 50f }; val out = HashMap<Int, V2>()
        for (c in basins.cells) { val p = Cell.pos(c); for (r in big) { val i = (1 until r.pts.size).minByOrNull { distToSegment(p, r.pts[it - 1], r.pts[it]) } ?: continue; if (distToSegment(p, r.pts[i - 1], r.pts[i]) < r.width / 2 + 6f) { out[c] = (r.pts[i] - r.pts[i - 1]).unit(); break } } }
        out
    }
    fun drift(c: Int): V2? = if (kind == Water.FLEUVE && awake) drift[c] else null
    fun step(dt: Float) {
        for (v in g.vapos) { val b = v.boat; if (!b.stopped && b.i + 1 < b.way.size) { trod[b.way[b.i]] = g.time; trod[b.way[b.i + 1]] = g.time } else if (v.cell > 0) trod[v.cell] = g.time }
        tick -= dt; if (tick > 0f) return; tick = 1.5f
        ready(); if (weather()) { mood++; rate() }
    }
    /** Vrai si quelque chose a change. */
    private fun weather(): Boolean {
        var new = false; val t = g.time; val h = s.dayPart
        fun set(c: Int, v: Boolean) { if (held[c] != v) { held[c] = v; new = true } }
        when (if (awake) kind else null) {
            Water.MAREE -> { val l = h in .2f..(.42f) || h in .68f..(.9f); if (l != low) { low = l; new = true }; for (c in net.nodes) set(c, l && !net.open(c) && c !in quick && !home(c)) }
            Water.GEL -> { val dusk = (g.day + .56f) * Sim.DAY; for (c in net.nodes) set(c, h > .56f && c !in quick && t - max(trod[c], dusk + (c * 37 % 64) * .25f) > ICE) }
            Water.LOTUS -> for (c in net.nodes) set(c, !net.open(c) && c !in quick && !home(c) && t - trod[c] > BLOOM)
            Water.VENT -> if (wind != g.day) { wind = g.day; new = true }
            else -> Unit
        }
        return new
    }
    private fun home(c: Int) = g.shops.any { it.cell == c }
    private fun rate() {
        val w = if (awake && kind == Water.VENT) s.wind() else null; val river = awake && kind == Water.FLEUVE
        fun put(a: Int, b: Int, v: Float) { rates[slot(a, b)] = v }
        for (k in basins.lanes) { val (a, b) = Cell.ends(k); val d = (Cell.pos(b) - Cell.pos(a)).unit()
            val f = w ?: if (river && a in drift && b in drift) drift.getValue(a) else null
            if (f != null) { val u = (f.x * d.x + f.y * d.y) * if (w != null) GUST else RUSH; put(a, b, 1f + u); put(b, a, 1f - u) } else { val v = if (held[a] || held[b]) STUCK else 1f; put(a, b, v); put(b, a, v) } }
        for (k in g.roads) { val (a, b) = Cell.ends(k); val r = sense[k]
            if (r != null) { val down = if (s.on(Twist.TORRENT)) 2.4f else DOWN; put(a, b, if (r) down else UP); put(b, a, if (r) UP else down) } else { val v = if (held[a] && held[b]) STUCK else 1f; put(a, b, v); put(b, a, v) } }
        net.stir()
    }

    companion object {
        /** Allure dans le sens de l'eau, contre elle, et dans l'eau prise. */
        const val DOWN = 1.55f; const val UP = .6f; const val STUCK = .34f
        const val GUST = .45f; const val RUSH = .5f
        /** Secondes sans bateau avant le gel, avant les nenuphars. */
        const val ICE = 9f; const val BLOOM = 32f
    }
}
