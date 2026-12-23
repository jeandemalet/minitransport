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

/** Rues en pente : les ponts du reseau routier et leurs rampes. */
class Slopes(net: Roads, land: Terrain) {
    class Piece(val a: V2, val b: V2, val ha: Float, val hm: Float, val hb: Float, val wet: Boolean, /** Part du troncon au-dessus de l'eau. */ val t0: Float, val t1: Float) {
        fun y(t: Float) = if (!wet) lerp(ha, hb, Relief.smooth(t)) else if (t < .5f) lerp(ha, hm, Relief.smooth(t * 2)) else lerp(hm, hb, Relief.smooth(t * 2 - 1))
    }
    val pieces: List<Piece>
    /** Noeuds sureleves et leur hauteur. */
    val nodes = HashMap<Int, Float>()
    /** Hauteur de chaque pont : une rue qui ne fait que longer la rive reste au ras de l'eau. */
    private val tops = HashMap<Int, Float>()
    init {
        val left = net.wet.toMutableSet()
        while (left.isNotEmpty()) {
            val run = arrayListOf(left.first().also { left -= it }); var i = 0; var wide = 0f
            while (i < run.size) { val (a, b) = Cell.ends(run[i++]); val p = Cell.pos(a); val q = Cell.pos(b); wide += p.dist(q) * (0..20).count { land.water(p + (q - p) * (it / 20f), 1f) } / 21f
                for (c in intArrayOf(a, b)) for (n in net.around(c)) Cell.key(c, n).let { if (left.remove(it)) run += it } }
            for (k in run) tops[k] = if (wide < 30f) 2.5f else TOP
        }
        for (k in net.wet) for (c in Cell.ends(k).toList()) {
            if (c in net.dead || net.around(c).size < 2) continue
            val top = tops[k] ?: TOP; nodes[c] = max(nodes[c] ?: 0f, if (land.water(Cell.pos(c), 3f)) top else top * .45f)
        }
        val out = LinkedHashMap<Int, Piece>()
        fun put(k: Int) = out.getOrPut(k) { val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val wet = k in net.wet; val ha = nodes[i] ?: 0f; val hb = nodes[j] ?: 0f
            val w = (0..20).filter { land.water(a + (b - a) * (it / 20f), 1f) }; Piece(a, b, ha, if (wet) tops[k] ?: TOP else 0f, hb, wet, (w.firstOrNull() ?: 0) / 20f, (w.lastOrNull() ?: 0) / 20f) }
        for (k in net.wet) put(k)
        for (c in nodes.keys) for (n in net.around(c)) if (!net.fast(c, n)) put(Cell.key(c, n))
        pieces = out.values.toList()
    }
    fun y(p: V2): Float {
        var best = 15f; var h = 0f
        for (q in pieces) { val d = q.b - q.a; val t = (((p.x - q.a.x) * d.x + (p.y - q.a.y) * d.y) / (d.x * d.x + d.y * d.y)).coerceIn(0f, 1f); val e = p.dist(q.a + d * t); if (e < best) { best = e; h = q.y(t) } }
        return h
    }
    companion object { const val TOP = 19f }
}
