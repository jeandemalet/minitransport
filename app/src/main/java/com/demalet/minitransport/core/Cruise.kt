package com.demalet.minitransport.core

import kotlin.math.*
import kotlin.random.Random

/** Bateaux de passage sur les cartes de trains : ils animent l'eau, sans rien changer au jeu. */
class Cruise(land: Terrain, seed: Long) {
    /** kind : 0 peniche, 1 vedette, 2 voilier. */
    class Boat(val way: Track, val loop: Boolean, val kind: Int, val lead: Float, val speed: Float) { /** Demi-largeur de la coque. */ val half get() = if (kind == 0) 7.4f else 5.8f }
    val boats: List<Boat>

    init {
        val r = Random(seed * 13 + 3); val out = ArrayList<Boat>()
        fun near(p: V2) = p.x in -160f..WORLD_W + 160f && p.y in -160f..WORLD_H + 160f
        for (v in land.rivers) if (v.width >= 38f) {
            val pts = Track(v.pts).samples(12f).let { l -> val i = l.indexOfFirst(::near); val j = l.indexOfLast(::near); if (i < 0) emptyList() else l.subList(i, j + 1) }
            if (pts.size < 25) continue
            val n = (pts.size * 12f / 750f).roundToInt().coerceIn(1, 3)
            for (k in 0 until n) { val back = k % 2 == 1; val way = Track(shifted(if (back) pts.reversed() else pts, v.width * .16f)); out += Boat(way, false, if (v.width >= 48f && k == 0) 0 else 1, way.length * (k + r.nextFloat() * .6f) / n, 15f + r.nextFloat() * 7f) }
        }
        // En mer, des voiliers tournent la ou l'eau est la plus large.
        val spots = ArrayList<Pair<V2, Float>>()
        for (j in 1..8) for (i in 1..15) { val c = V2(i * 100f, j * 100f - 10f); if (!land.water(c)) continue
            var m = 40f; while (m < 170f && (0..11).all { land.water(c + V2(m + 20f, 0f).rot(it * .5236f)) }) m += 20f
            if (m >= 80f) spots += c to m }
        val kept = ArrayList<Pair<V2, Float>>()
        for (x in spots.sortedByDescending { it.second }) if (kept.size < 3 && kept.none { it.first.dist(x.first) < it.second + x.second }) kept += x
        for ((c, m) in kept) for (k in 0 until if (m > 120f) 2 else 1) {
            val a = r.nextFloat() * 3f; val u = m * (.72f - .3f * k); val ring = (0..40).map { val t = it * .15708f; c + V2(cos(t) * u, sin(t) * u * .7f).rot(a) }
            out += Boat(Track(if (k == 0) ring else ring.reversed()), true, 2, r.nextFloat() * 400f, 10f + r.nextFloat() * 5f)
        }
        boats = out
    }
    /** Place, cap et taille : un bateau de fleuve apparait et disparait en douceur au bout de sa route. */
    fun at(b: Boat, t: Float): Triple<V2, V2, Float> {
        val l = b.way.length; val s = (b.lead + b.speed * t).mod(l); val k = if (b.loop) 1f else (min(s, l - s) / 40f).coerceIn(0f, 1f)
        // Cap lisse : les virages de la rive ne font pas pivoter le bateau d'un coup.
        val a = b.way.at(if (b.loop) (s - 16f).mod(l) else max(0f, s - 16f)); val z = b.way.at(if (b.loop) (s + 16f).mod(l) else min(l, s + 16f))
        return Triple(b.way.at(s), (z - a).unit(), k)
    }
}
