package com.demalet.minitransport

import com.demalet.minitransport.core.*
import kotlin.math.*

/**
 * Cote ou attendent les voyageurs d'une station : a droite, ou dessous quand le telephone est debout ;
 * si des voies y passent et qu'un autre cote est libre, la file en fait le tour et s'y range.
 */
internal class Queues(private val g: GameView) {
    private class Side(var now: Int, var old: Int, var t0: Float)
    private val sides = HashMap<Int, Side>(); private var turn = 0; private var stood = false
    fun reset() { sides.clear() }
    /** Somme des cotes, pour qui doit refaire son decor quand l'un change. */
    fun key() = sides.entries.sumOf { (it.key * 31 + 7) * (it.value.now + 1) }

    /** Une station relue toutes les quatre images ; toutes la premiere fois. */
    fun tick(s: Sim) {
        if (stood != g.cam.upright) { stood = g.cam.upright; sides.clear() }
        val all = s.state.stations; if (all.isEmpty()) return
        for (x in all) if (x.id !in sides) sides[x.id] = pick(s, x, -1).let { Side(it, it, -9f) }
        if (g.drag != null || turn++ % 4 != 0) return
        val x = all[turn / 4 % all.size]; val z = sides.getValue(x.id); if (g.clock - z.t0 < 1.5f) return
        val n = pick(s, x, z.now); if (n != z.now) { z.old = z.now; z.now = n; z.t0 = g.clock }
    }

    /** Place i d'une file de n voyageurs, vue de l'ecran non tourne, en unites de carte depuis la station. */
    fun at(x: Station, i: Int, n: Int, far: Float): V2 {
        val z = sides[x.id] ?: return seat(usual(), i, n, far)
        val k = ((g.clock - z.t0) / .5f).coerceIn(0f, 1f); val b = seat(z.now, i, n, far); if (k >= 1f || z.old == z.now) return b
        // Le tour de la station, chacun a sa distance.
        val a = seat(z.old, i, n, far); val e = k * k * (3 - 2 * k); val u = atan2(a.y, a.x); var d = atan2(b.y, b.x) - u
        if (d > PI) d -= 2 * PI.toFloat(); if (d < -PI) d += 2 * PI.toFloat()
        val r = a.len + (b.len - a.len) * e; return V2(cos(u + d * e) * r, sin(u + d * e) * r)
    }
    /** Le meme point sur la carte. */
    fun world(p: V2) = if (g.cam.upright) V2(p.y, -p.x) else p
    /** Vrai si le point, a d de la station, gene sa file, a m pres. */
    fun near(x: Station, d: V2, m: Float): Boolean {
        val a = if (g.cam.upright) -d.y else d.x; val b = if (g.cam.upright) d.x else d.y; val side = sides[x.id]?.now ?: usual()
        return when (side) { RIGHT -> a in -m..145f + m && abs(b) < 42f + m; LEFT -> a in -145f - m..m && abs(b) < 42f + m; BELOW -> b in -m..104f + m && abs(a) < 60f + m; else -> b in -104f - m..m && abs(a) < 60f + m }
    }

    private fun usual() = if (g.cam.upright) BELOW else RIGHT
    private fun seat(side: Int, i: Int, n: Int, far: Float): V2 {
        val cols = if (n > 8) 6 else 4; val c = (i % cols + .5f) * GAP; val r = (i / cols + .5f) * GAP; val mid = min(n, cols) * GAP / 2
        return when (side) { RIGHT -> V2(far + c, r - 21f); LEFT -> V2(-far - c, r - 21f); BELOW -> V2(c - mid, far + r); else -> V2(c - mid, -far - r) }
    }

    private fun pick(s: Sim, x: Station, now: Int): Int {
        val cost = FloatArray(4); val far = if (x.hub) 42f else 31f; val up = g.cam.upright
        for (k in 0..3) cost[k] = (if (k == usual()) 0f else when (k) { ABOVE -> 20f; LEFT -> 15f; else -> 12f }) - if (k == now) 9f else 0f
        // Emprise de deux rangs de quatre ; le premier compte double.
        fun weigh(p: V2, w: Float) {
            val d = p - x.pos; val a = if (up) -d.y else d.x; val b = if (up) d.x else d.y; if (abs(a) > far + 84f || abs(b) > far + 84f) return
            for (k in 0..3) {
                val out = when (k) { RIGHT -> a; LEFT -> -a; BELOW -> b; else -> -b } - far; val off = if (k == RIGHT || k == LEFT) b else a
                val deep = if (k == RIGHT || k == LEFT) 78f else 39f; val wide = if (k == RIGHT || k == LEFT) 24f else 42f
                if (out in -4f..deep + 3f && abs(off) < wide) cost[k] += w * if (out < deep / 2) 1f else .5f
            }
        }
        for (l in s.state.network) {
            val w = if (flies(l.id) || l.id == SEA) .8f else 4.5f
            for (t in l.tracks) for (i in 1 until t.pts.size) { val a = t.pts[i - 1]; val b = t.pts[i]; val m = a.dist(b); if (distToSegment(x.pos, a, b) > 130f) continue
                val n = max(1, (m / 8f).roundToInt()); for (j in 0 until n) weigh(a + (b - a) * ((j + .5f) / n), w * m / n / 8f) }
            for (e in booleanArrayOf(false, true)) s.handle(l, e)?.let { h -> val o = s.station(if (e) l.stops.last() else l.stops.first()).pos; if (o.dist(x.pos) < 180f) { val d = (h - o).unit().perp() * 11f; weigh(h, 7f); weigh(h + d, 5f); weigh(h - d, 5f); weigh(o + (h - o) * .7f, 4f) } }
        }
        for (o in s.state.stations) if (o !== x && o.pos.dist(x.pos) < 190f) { weigh(o.pos, 60f); for (q in RIM) weigh(o.pos + q * 24f, 22f)
            val z = sides[o.id] ?: continue; for (i in 0..7) weigh(o.pos + world(seat(z.now, i, 8, if (o.hub) 42f else 31f)), 5f) }
        if (x.port) s.quay(x)?.let { q -> for (i in 2..5) weigh(x.pos + (q - x.pos) * (i / 5f), 6f) }
        // Hors de l'ecran ou sous les boutons, carte entiere : non plus.
        if (g.zoom < 1.03f && g.width > 0 && !g.demo) for (k in 0..3) for (i in intArrayOf(0, 3, 4)) { val p = x.pos + world(seat(k, i, 8, far)); val a = g.x(p); val b = g.y(p); val m = 9f * g.cam.scale
            if (a < m || a > g.width - m || b < g.top + m || b > g.height - g.dock - m || !g.upright && b < 64 * g.dp + m && (a < 190 * g.dp + m || a > g.button(0) - 23 * g.dp - m)) cost[k] += 25f }
        return (0..3).minByOrNull { cost[it] }!!
    }
    private companion object { const val RIGHT = 0; const val BELOW = 1; const val LEFT = 2; const val ABOVE = 3; const val GAP = 19.5f; val RIM = listOf(V2(1f, 0f), V2(-1f, 0f), V2(0f, 1f), V2(0f, -1f)) }
}
