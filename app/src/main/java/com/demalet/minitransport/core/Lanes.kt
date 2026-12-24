package com.demalet.minitransport.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.tan

/** Trace d'un troncon entre deux stations, avec la largeur de toutes les lignes qui le suivent. */
class Bed(val pts: List<V2>, val width: Float) {
    /** Ecart de chaque pan, vers la droite du sens du trace. */
    val off = FloatArray(max(0, pts.size - 1))
}

/**
 * Deux trajets differents qui empruntent le meme couloir roulent cote a cote, jamais l'un sur l'autre : chaque pan droit recoit son ecart,
 * les angles du plan ne changent pas. L'ordre suit les virages, pour que deux voies ne se croisent pas sans raison en se quittant.
 */
object Lanes {
    /** Au-dela, une voie sortirait de sous la plaque de sa station. */
    private const val MOST = 30f
    /** Longueur commune en dessous de laquelle deux voies ne se genent pas : elles se croisent ou se quittent. */
    private const val SHARED = 14f

    private class Leg(val bed: Int, val i: Int, a: V2, b: V2, val width: Float, before: V2?, after: V2?) {
        val axis: Int; val from: Float; val to: Float; val home: Float; val flip: Boolean
        /** Cote vers lequel la voie s'en va a chaque bout : -1, 0 (elle s'arrete a une station) ou 1. */
        val low: Float; val high: Float
        var at: Float
        init {
            val k = Math.round(atan2(b.y - a.y, b.x - a.x) / (Math.PI / 4)).toInt().mod(8)
            axis = k % 4; flip = k >= 4; val u = if (flip) (a - b).unit() else (b - a).unit(); val n = u.perp()
            fun along(p: V2) = p.x * u.x + p.y * u.y
            fun side(p: V2?, o: V2) = if (p == null) 0f else ((p.x - o.x) * n.x + (p.y - o.y) * n.y).let { if (abs(it) < 2f) 0f else sign(it) }
            from = min(along(a), along(b)); to = max(along(a), along(b)); home = a.x * n.x + a.y * n.y; at = home
            low = if (flip) side(after, b) else side(before, a); high = if (flip) side(before, a) else side(after, b)
        }
        fun meets(o: Leg) = min(to, o.to) - max(from, o.from) > SHARED
        fun room(o: Leg) = (width + o.width) / 2
        /** Positif si cette voie doit passer du cote positif de l'autre. */
        fun beyond(o: Leg): Float {
            val end = if (abs(to - o.to) < 2f) high - o.high else if (to < o.to) high else -o.high
            val start = if (abs(from - o.from) < 2f) low - o.low else if (from > o.from) low else -o.low
            return (home - o.home) * 10f + end + start
        }
    }

    fun part(beds: List<Bed>) {
        val all = ArrayList<Leg>()
        for ((k, b) in beds.withIndex()) for (i in b.off.indices) if (b.pts[i].dist(b.pts[i + 1]) > SHARED) all += Leg(k, i, b.pts[i], b.pts[i + 1], b.width, b.pts.getOrNull(i - 1), b.pts.getOrNull(i + 2))
        for (axis in 0 until 4) {
            val legs = all.filter { it.axis == axis }; val group = IntArray(legs.size) { it }
            fun root(i: Int): Int { var k = i; while (group[k] != k) k = group[k]; return k }
            // Un groupe qui s'elargit peut toucher son voisin : on recommence jusqu'a ce que plus rien ne se touche.
            for (pass in 0 until 6) {
                var moved = false
                for (i in legs.indices) for (j in 0 until i) if (root(i) != root(j) && legs[i].meets(legs[j]) && abs(legs[i].at - legs[j].at) < legs[i].room(legs[j]) - .1f) { group[root(i)] = root(j); moved = true }
                if (!moved) break
                for (g in legs.indices.groupBy(::root).values) if (g.size > 1) {
                    val row = ArrayList<Leg>()
                    for (l in g.map { legs[it] }.sortedWith(compareBy({ it.home }, { it.bed }))) {
                        // Chaque voie s'insere au plus loin que ses voisines de couloir le lui permettent.
                        var k = row.size; while (k > 0 && (!l.meets(row[k - 1]) || l.beyond(row[k - 1]) < 0f)) k--
                        while (k < row.size && !l.meets(row[k])) k++
                        row.add(k, l)
                    }
                    for ((k, l) in row.withIndex()) l.at = (0 until k).filter { l.meets(row[it]) }.maxOfOrNull { row[it].at + row[it].room(l) }?.let { if (l.home > it) l.home else it } ?: l.home
                    val shift = row.map { it.at - it.home }.let { (it.max() + it.min()) / 2 }
                    for (l in row) l.at = l.home + (l.at - l.home - shift).coerceIn(-MOST, MOST)
                }
            }
            for (l in legs) beds[l.bed].off[l.i] = (l.at - l.home) * if (l.flip) -1f else 1f
        }
    }
}

/** Decale chaque pan de son propre ecart ; les coudes se recalent la ou les pans decales se rencontrent. */
fun shifted(pts: List<V2>, off: FloatArray): List<V2> = pts.indices.map { i ->
    val n1 = if (i > 0) (pts[i] - pts[i - 1]).unit().perp() else null; val n2 = if (i < pts.size - 1) (pts[i + 1] - pts[i]).unit().perp() else null
    if (n1 == null) pts[i] + n2!! * off[i] else if (n2 == null) pts[i] + n1 * off[i - 1] else {
        val a = off[i - 1]; val b = off[i]; val det = n1.x * n2.y - n1.y * n2.x
        if (abs(det) < .2f) pts[i] + n1 * ((a + b) / 2) else pts[i] + V2((a * n2.y - b * n1.y) / det, (n1.x * b - n2.x * a) / det)
    }
}

/** Voie entre deux arrets dont chaque pan a son ecart : coudes en arc de cercle, bouts glisses sous la plaque des stations. */
fun lane(pts: List<V2>, off: FloatArray, radius: Float): Track {
    if (off.all { abs(it) < .05f }) return lane(pts, 0f, radius)
    val q = shifted(pts, off); val out = ArrayList<V2>(); out += pts.first(); if (abs(off.first()) >= .05f) out += q[0]
    for (i in 1 until q.size - 1) {
        val u = (q[i] - q[i - 1]).unit(); val v = (q[i + 1] - q[i]).unit(); val turn = atan2(u.x * v.y - u.y * v.x, u.x * v.x + u.y * v.y)
        val l = min((radius - (off[i - 1] + off[i]) / 2 * sign(turn)).coerceAtLeast(8f) * tan(abs(turn) / 2), min(q[i].dist(q[i - 1]), q[i].dist(q[i + 1])) * .6f)
        out += arc(q[i] - u * l, q[i], q[i] + v * l)
    }
    out += q.last(); if (abs(off.last()) >= .05f) out += pts.last()
    return Track(out, max(abs(off.first()), abs(off.last())))
}
