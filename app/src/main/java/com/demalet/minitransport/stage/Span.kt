package com.demalet.minitransport.stage

import com.demalet.minitransport.core.*
import kotlin.math.*

/** Profil d'une voie dans la maquette : elle s'eleve a l'approche de l'eau et passe assez haut pour les bateaux. */
class Span(val way: Track, land: Terrain) {
    /** Traversees : debut et fin de l'eau, debut et fin des rampes, hauteur. */
    class Leap(val a: Float, val b: Float, val from: Float, val to: Float, val top: Float) {
        private val up = a + min((b - a) * .34f, 34f); private val down = b - min((b - a) * .34f, 34f)
        fun y(s: Float) = if (s <= from || s >= to) 0f else top * min(Relief.smooth((s - from) / (up - from)), Relief.smooth((to - s) / (to - down)))
        /** Dessous de l'ouvrage : plein sur la terre, en arches sur l'eau. */
        fun foot(s: Float): Float {
            if (s <= a || s >= b) return -9f
            val n = if (b - a < 118f) 1 else ((b - a) / 84f).roundToInt().let { it + 1 - it % 2 }; val w = (b - a) / n; val u = ((s - a) % w) / w * 2 - 1; val k = abs(u) * (w / 2) / (w / 2 - 3.4f)
            return if (k >= 1f) -27f else min(y(s) - 2.6f, -9f + (y(s) + 6.4f) * sqrt(1 - k * k))
        }
    }
    val leaps: List<Leap>
    init {
        val l = way.length; val n = max(2, (l / 4f).toInt()); val runs = ArrayList<FloatArray>()
        for (i in 0..n) { val s = l * i / n; if (land.water(way.at(s), 1f)) { val r = runs.lastOrNull(); if (r != null && s - r[1] < 30f) r[1] = s else runs += floatArrayOf(s, s) } }
        leaps = runs.filter { it[1] - it[0] > 6f }.map { (a, b) -> Leap(a, b, max(min(12f, a), a - 74f), min(max(l - 12f, b), b + 74f), if (b - a < 34f) 15f else HIGH) }
    }
    fun y(s: Float): Float { var h = 0f; for (x in leaps) h = max(h, x.y(s)); return h }
    private val pts by lazy { way.samples(6f) }
    private val frame by lazy { Frame(way.pts) }
    /** Hauteur sous un vehicule, et son ecart a la voie. */
    fun near(p: V2): Pair<Float, Float> {
        if (leaps.isEmpty() || !frame.near(p, 14f)) return 0f to 1e9f
        var best = 1e9f; var s = 0f; val step = way.length / (pts.size - 1)
        for (i in 1 until pts.size) { val a = pts[i - 1]; val d = pts[i] - a; val t = (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / (d.x * d.x + d.y * d.y).coerceAtLeast(1e-4f)).coerceIn(0f, 1f); val e = p.dist(a + d * t); if (e < best) { best = e; s = (i - 1 + t) * step } }
        return y(s) to best
    }
    companion object { const val HIGH = 25f }
}

/**
 * Rues en pente : les ponts du reseau routier et leurs rampes. La hauteur ne depend que de la distance a l'eau, comptee
 * le long des rues : une seule pente reguliere, continue a chaque carrefour, et a plat aux portes des maisons.
 */
class Slopes(private val net: Roads, private val land: Terrain) {
    /** wet : bouts du troncon au-dessus de l'eau, de 0 a 1 ; null sur la terre ferme. */
    inner class Piece(val i: Int, val j: Int, val wet: ClosedFloatingPointRange<Float>?, private val top: Float) {
        val a = Cell.pos(i); val b = Cell.pos(j); private val full = a.dist(b); private val l = ramp(i, j); private val pad = pad(i)
        private fun run(t: Float) = (t * full - pad).coerceIn(0f, l)
        private val w0 = wet?.let { run(it.start) } ?: 0f; private val w1 = wet?.let { run(it.endInclusive) } ?: 0f
        fun y(t: Float): Float {
            val x = run(t)
            var h = 0f
            for ((best, far) in listOf(TOP to high, LOW to low)) {
                var d = min((far[i] ?: 1e6f) + x, (far[j] ?: 1e6f) + l - x)
                if (wet != null && top == best) d = min(d, if (x in w0..w1) 0f else min(abs(x - w0), abs(x - w1)))
                h = max(h, best * Relief.smooth(1f - d / (best * RUN)))
            }
            // Au seuil d'une maison ou d'un batiment, la rue est au sol.
            val door = min((flat[i] ?: 1e6f) + x, (flat[j] ?: 1e6f) + l - x) - 8f
            return h * Relief.smooth(door / (h * RUN * .8f).coerceAtLeast(12f))
        }
    }
    /** Un carrefour est un palier : la pente ne reprend qu'apres lui, et sa longueur ne compte pas dans la rampe. */
    private fun pad(c: Int) = if (net.around(c).count { !net.fast(c, it) } > 2) 15f else 0f
    private fun ramp(i: Int, j: Int) = Cell.pos(i).dist(Cell.pos(j)) - pad(i) - pad(j)
    private val high: Map<Int, Float>; private val low: Map<Int, Float>; private val flat: Map<Int, Float>
    val pieces: List<Piece>
    init {
        // Un pont est une suite de troncons mouilles ; une rue qui ne fait que longer la rive reste au ras de l'eau.
        val left = net.wet.toMutableSet(); val tops = HashMap<Int, Float>(); val spans = HashMap<Int, ClosedFloatingPointRange<Float>>()
        for (k in net.wet) { val (a, b) = Cell.ends(k); val p = Cell.pos(a); val q = Cell.pos(b); val w = (0..40).filter { land.water(p + (q - p) * (it / 40f), 1f) }; if (w.isNotEmpty()) spans[k] = w.first() / 40f..w.last() / 40f }
        while (left.isNotEmpty()) {
            val run = arrayListOf(left.first().also { left -= it }); var i = 0; var wide = 0f
            while (i < run.size) { val k = run[i++]; val (a, b) = Cell.ends(k); spans[k]?.let { wide += (it.endInclusive - it.start) * Cell.pos(a).dist(Cell.pos(b)) }
                for (c in intArrayOf(a, b)) for (n in net.around(c)) Cell.key(c, n).let { if (left.remove(it)) run += it } }
            for (k in run) tops[k] = if (wide < 26f) LOW else TOP
        }
        fun reach(from: Map<Int, Float>, most: Float): Map<Int, Float> {
            val d = HashMap(from); val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second }); for ((c, x) in from) q += c to x
            while (q.isNotEmpty()) { val (c, x) = q.poll()!!; if (x > d.getValue(c)) continue
                for (n in net.around(c)) { if (net.fast(c, n)) continue; val e = x + ramp(c, n); if (e < most && e < (d[n] ?: 1e6f)) { d[n] = e; q += n to e } } }
            return d
        }
        fun banks(top: Float): Map<Int, Float> { val o = HashMap<Int, Float>()
            for ((k, r) in spans) if (tops[k] == top) { val (a, b) = Cell.ends(k); val l = Cell.pos(a).dist(Cell.pos(b)); val e = ramp(a, b); val pa = pad(a)
                val from = (r.start * l - pa).coerceIn(0f, e); val to = (r.endInclusive * l - pa).coerceIn(0f, e)
                o[a] = min(o[a] ?: 1e6f, from); o[b] = min(o[b] ?: 1e6f, e - to) }
            return o }
        high = reach(banks(TOP), TOP * RUN); low = reach(banks(LOW), LOW * RUN)
        flat = if (net.wet.isEmpty()) emptyMap() else reach(net.dead.filter { net.around(it).isNotEmpty() }.associateWith { 0f }, 160f)
        val near = net.wet + (high.keys + low.keys).flatMap { c -> net.around(c).filter { !net.fast(c, it) }.map { Cell.key(c, it) } }
        pieces = near.toSet().map { k -> val (i, j) = Cell.ends(k); Piece(i, j, spans[k], tops[k] ?: 0f) }
    }
    /** Troncon sous ce point, et la part parcourue. */
    fun at(p: V2): Pair<Piece, Float>? {
        var best = 15f; var o: Pair<Piece, Float>? = null
        for (q in pieces) { val d = q.b - q.a; val t = (((p.x - q.a.x) * d.x + (p.y - q.a.y) * d.y) / (d.x * d.x + d.y * d.y)).coerceIn(0f, 1f); val e = p.dist(q.a + d * t); if (e < best) { best = e; o = q to t } }
        return o
    }
    fun y(p: V2) = at(p)?.let { (q, t) -> q.y(t) } ?: 0f
    /** Dessous de l'ouvrage : plein sur la terre, une arche au-dessus de chaque bras d'eau. */
    fun foot(p: V2, y: Float): Float {
        val (q, t) = at(p) ?: return -9f; val w = q.wet; if (w == null || t !in w) return -9f
        // Une pile tous les troncons ; le haut de l'arche suit le tablier.
        val u = abs((t - w.start) / (w.endInclusive - w.start).coerceAtLeast(.01f) * 2 - 1) * 1.14f
        return if (u >= 1f) -27f else min(y - 2.6f, -9f + (y + 6.4f) * sqrt(1 - u * u))
    }
    companion object { /** Hauteur d'un pont, et longueur de rampe par unite de hauteur. */ const val TOP = 19f; const val LOW = 2.5f; const val RUN = 5f }
}
