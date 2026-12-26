package com.demalet.minitransport.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * La rive d'une ville d'eau. Chaque point d'une grille fine connait sa distance a la terre ferme ; bras naturels, canaux, darses et
 * bassins s'y reunissent par un raccord rond, puis le contour se relit de maille en maille. Cout constant, jamais d'echec.
 */
class Shoreline(rivers: List<River>, lakes: List<List<V2>>) {
    private val base = FloatArray(W * H) { FAR }

    init {
        val one = FloatArray(W * H)
        for (r in rivers) { one.fill(FAR); stroke(one, r.pts, r.width / 2); blend(base, one, 14f) }
        for (l in lakes) { one.fill(FAR); lake(one, l); blend(base, one, 14f) }
    }

    /** Traces creuses (milieux, demi-largeur wide), darses (quatre coins) et bassins ronds. Rend le bord de toute l'eau. */
    fun contour(dug: List<List<V2>>, wide: Float, docks: List<List<V2>> = emptyList(), pools: List<Pair<V2, Float>> = emptyList()): Coast {
        val all = base.copyOf(); val one = FloatArray(W * H) { FAR }
        for (l in dug) stroke(one, l, wide)
        for (l in docks) box(one, l)
        for ((o, r) in pools) stroke(one, listOf(o, o + V2(.1f, 0f)), r)
        blend(all, one, FILLET)
        return Coast(loops(all), all, base)
    }

    /** Bord de l'eau en boucles fermees, et distance a ce bord en tout point, negative dans l'eau. */
    class Coast(val loops: List<List<V2>>, private val all: FloatArray, private val base: FloatArray) {
        private fun read(a: FloatArray, p: V2): Float {
            val u = (p.x - LEFT) / STEP; val v = (p.y - TOP) / STEP; val i = u.toInt(); val j = v.toInt(); if (u < 0 || v < 0 || i >= W - 1 || j >= H - 1) return FAR; val k = j * W + i
            return lerp(lerp(a[k], a[k + 1], u - i), lerp(a[k + W], a[k + W + 1], u - i), v - j)
        }
        fun at(p: V2) = read(all, p)
        /** Distance a l'eau d'origine. */
        fun wild(p: V2) = read(base, p)
        /** Distance au bord creuse ; tres loin la ou l'eau est d'origine. */
        fun dug(p: V2): Float { val v = at(p); return if (wild(p) - v > .5f) v else FAR }
        /** Au ras de la grille, le contour se ferme en travers de l'eau : ce n'est pas une rive. */
        private fun rim(p: V2) = p.x < LEFT + 2 * STEP || p.y < TOP + 2 * STEP || p.x > LEFT + (W - 3) * STEP || p.y > TOP + (H - 3) * STEP
        /** Quai : son trace, et s'il fait tout le tour d'une ile ; un ilot n'est que pierre, et son trace en est le bord. */
        class Quay(val pts: List<V2>, val ring: Boolean, val islet: Boolean)
        /** Quais : le bord creuse, lisse, repousse de off vers la terre. bare : la ou rien ne se pose. */
        fun quays(off: Float, bare: (V2) -> Boolean): List<Quay> {
            val out = ArrayList<Quay>()
            for (l in loops) { val ok = l.map { wild(it) > 2.5f && !rim(it) && !bare(it) }; val whole = ok.all { it }; val from = if (whole) 0 else ok.indexOfFirst { !it }; var run = ArrayList<V2>()
                fun end() { if (run.size > 2) { val r = if (whole) run + run[0] else run; val t = Track(r); val p = soft(t.samples(4f), whole); if (whole && abs(area(p)) < 5000f) out += Quay(p.dropLast(1), true, true) else if (t.length > 9f) out += Quay(push(p, off, whole), whole, false) }; run = ArrayList() }
                for (i in l.indices) { val k = (from + i) % l.size; if (ok[k]) run += l[k] else end() }; end() }
            return out
        }
        private fun soft(p: List<V2>, ring: Boolean): List<V2> { var o = p; repeat(2) { val q = o; o = q.indices.map { i -> if (!ring && (i == 0 || i == q.size - 1)) q[i] else { val a = q[if (i == 0) q.size - 2 else i - 1]; val b = q[if (i == q.size - 1) 1 else i + 1]; q[i] * .5f + (a + b) * .25f } } }; return o }
        private fun area(l: List<V2>): Float { var a = 0f; for (i in l.indices) { val u = l[i]; val v = l[(i + 1) % l.size]; a += u.x * v.y - v.x * u.y }; return a }
        private fun push(p: List<V2>, off: Float, ring: Boolean): List<V2> { val e = p.size - 1; val n = p.indices.map { (p[if (it < e) it + 1 else if (ring) 1 else e] - p[if (it > 0) it - 1 else if (ring) e - 1 else 0]).unit().perp() }; val m = p.size / 2; val side = if (at(p[m] + n[m] * off) > at(p[m] - n[m] * off)) off else -off; return p.indices.map { p[it] + n[it] * side }.let { if (ring) it + it.subList(1, 3) else it } }
        /** Mailles d'eau creusee, avec un pas de marge sous les quais. */
        fun cells(f: (V2, Float) -> Unit) { for (j in 0 until H - 1) for (i in 0 until W - 1) { val k = j * W + i
            if (min(min(all[k], all[k + 1]), min(all[k + W], all[k + W + 1])) < .5f && max(max(base[k], base[k + 1]), max(base[k + W], base[k + W + 1])) > -20f && (base[k] - all[k] > .1f || base[k + 1] - all[k + 1] > .1f || base[k + W] - all[k + W] > .1f || base[k + W + 1] - all[k + W + 1] > .1f)) f(V2(LEFT + i * STEP, TOP + j * STEP), STEP) } }
    }

    private inline fun around(x0: Float, y0: Float, x1: Float, y1: Float, m: Float, f: (Int, Float, Float) -> Unit) {
        val a = max(1, ((min(x0, x1) - m - LEFT) / STEP).toInt()); val b = min(W - 2, ((max(x0, x1) + m - LEFT) / STEP).toInt() + 1)
        val c = max(1, ((min(y0, y1) - m - TOP) / STEP).toInt()); val d = min(H - 2, ((max(y0, y1) + m - TOP) / STEP).toInt() + 1)
        for (j in c..d) for (i in a..b) f(j * W + i, LEFT + i * STEP, TOP + j * STEP)
    }
    private fun stroke(to: FloatArray, l: List<V2>, half: Float) {
        for (i in 1 until l.size) { val p = l[i - 1]; val q = l[i]; val dx = q.x - p.x; val dy = q.y - p.y; val n = (dx * dx + dy * dy).coerceAtLeast(1e-6f)
            around(p.x, p.y, q.x, q.y, half + REACH) { k, x, y -> val t = (((x - p.x) * dx + (y - p.y) * dy) / n).coerceIn(0f, 1f); val u = x - p.x - dx * t; val w = y - p.y - dy * t; val v = sqrt(u * u + w * w) - half; if (v < to[k]) to[k] = v } }
    }
    private fun lake(to: FloatArray, l: List<V2>) {
        val x0 = l.minOf { it.x }; val x1 = l.maxOf { it.x }; val y0 = l.minOf { it.y }; val y1 = l.maxOf { it.y }
        // D'abord le bord, de part et d'autre, puis le dedans change de signe.
        stroke(to, l + l[0], 0f)
        val cut = ArrayList<Float>()
        for (j in 1 until H - 1) { val y = TOP + j * STEP + .013f; if (y < y0 || y > y1) continue; cut.clear()
            for (i in l.indices) { val p = l[i]; val q = l[(i + 1) % l.size]; if ((p.y > y) != (q.y > y)) cut += p.x + (q.x - p.x) * (y - p.y) / (q.y - p.y) }
            cut.sort(); for (c in 0 until cut.size / 2) { val a = max(1, ((cut[2 * c] - LEFT) / STEP).toInt() + 1); val b = min(W - 2, ((cut[2 * c + 1] - LEFT) / STEP).toInt()); if (cut[2 * c + 1] < LEFT) continue; for (i in a..b) to[j * W + i] = -abs(to[j * W + i]) } }
        if (x0 > x1) return
    }
    private fun box(to: FloatArray, l: List<V2>) {
        val o = (l[0] + l[2]) * .5f; val u = (l[1] - l[0]).unit(); val v = (l[3] - l[0]).unit(); val a = l[0].dist(l[1]) / 2; val b = l[0].dist(l[3]) / 2
        around(l.minOf { it.x }, l.minOf { it.y }, l.maxOf { it.x }, l.maxOf { it.y }, REACH) { k, x, y ->
            val px = abs((x - o.x) * u.x + (y - o.y) * u.y) - a; val py = abs((x - o.x) * v.x + (y - o.y) * v.y) - b
            val u = max(px, 0f); val v = max(py, 0f); val d = sqrt(u * u + v * v) + min(max(px, py), 0f); if (d < to[k]) to[k] = d }
    }
    /** Reunion a raccord rond de rayon r : hors du raccord, la plus proche des deux. */
    private fun blend(a: FloatArray, b: FloatArray, r: Float) { for (k in a.indices) { val y = b[k]; if (y >= FAR) continue; val x = a[k]
        a[k] = if (x >= r || y >= r) min(x, y) else { val u = r - x; val v = r - y; max(r, min(x, y)) - sqrt(u * u + v * v) } } }

    private fun loops(v: FloatArray): List<List<V2>> {
        // Le tour de la grille est de la terre : chaque boucle se ferme.
        for (i in 0 until W) { v[i] = FAR; v[(H - 1) * W + i] = FAR }; for (j in 0 until H) { v[j * W] = FAR; v[j * W + W - 1] = FAR }
        val next = IntArray(2 * W * H) { -1 }; val starts = ArrayList<Int>()
        fun link(a: Int, b: Int) { next[a] = b; starts += a }
        for (j in 0 until H - 1) for (i in 0 until W - 1) {
            val k = j * W + i; val a = v[k] < 0; val b = v[k + 1] < 0; val c = v[k + W + 1] < 0; val d = v[k + W] < 0
            val code = (if (a) 1 else 0) or (if (b) 2 else 0) or (if (c) 4 else 0) or (if (d) 8 else 0); if (code == 0 || code == 15) continue
            val n = 2 * k; val e = 2 * (k + 1) + 1; val s = 2 * (k + W); val w = 2 * k + 1
            when (code) {
                1 -> link(n, w); 2 -> link(e, n); 4 -> link(s, e); 8 -> link(w, s)
                3 -> link(e, w); 6 -> link(s, n); 12 -> link(w, e); 9 -> link(n, s)
                14 -> link(w, n); 13 -> link(n, e); 11 -> link(e, s); 7 -> link(s, w)
                5 -> if (v[k] + v[k + 1] + v[k + W] + v[k + W + 1] < 0) { link(n, e); link(s, w) } else { link(n, w); link(s, e) }
                10 -> if (v[k] + v[k + 1] + v[k + W] + v[k + W + 1] < 0) { link(w, n); link(e, s) } else { link(e, n); link(w, s) }
            }
        }
        fun at(e: Int): V2 { val k = e / 2; val i = k % W; val j = k / W; val o = if (e % 2 == 0) k + 1 else k + W; val t = v[k].coerceIn(-STEP, STEP).let { x -> x / (x - v[o].coerceIn(-STEP, STEP)) }
            return if (e % 2 == 0) V2(LEFT + (i + t) * STEP, TOP + j * STEP) else V2(LEFT + i * STEP, TOP + (j + t) * STEP) }
        val out = ArrayList<List<V2>>()
        for (a in starts) { if (next[a] < 0) continue; val l = ArrayList<V2>(); var e = a
            while (next[e] >= 0) { l += at(e); val f = next[e]; next[e] = -1; e = f }
            if (l.size > 3 && !crumb(l)) out += l }
        return out
    }

    /** Miette de terre au milieu de l'eau : trop petite ou trop fine pour qu'on y voie une ile. */
    private fun crumb(l: List<V2>): Boolean {
        var a = 0f; var p = 0f; for (i in l.indices) { val u = l[i]; val v = l[(i + 1) % l.size]; a += u.x * v.y - v.x * u.y; p += u.dist(v) }
        return a < 0 && (-a < 1000f || -a < 7f * p)
    }

    companion object {
        const val STEP = 5f; private const val LEFT = -80f; private const val TOP = -80f
        private val W = ((WORLD_W + 160f) / STEP).toInt() + 1; private val H = ((WORLD_H + 160f) / STEP).toInt() + 1
        private const val FAR = 99f; private const val REACH = 32f
        /** Rayon du raccord entre un canal et l'eau ou il debouche. */ private const val FILLET = 13f
    }
}
