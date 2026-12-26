package com.demalet.minitransport.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Le dessin des rues, en unites de carte : des bandes d'une largeur franche, un virage la ou deux rues se suivent, et a chaque
 * carrefour un conge dans chaque angle, serre dans un angle aigu, ample dans un angle ouvert. Une maison a son allee, plus etroite.
 */
class Streets(edges: List<Edge>, private val homes: Set<Int>, /** Batiments : leur carreau, et le sens de leur facade. */ private val lots: Map<Int, V2>, private val lead: (Int, Int) -> V2) {
    /** x : part posee du troncon ; y : part arrondie de ses raccords, une fois pose. from : le bout d'ou il pousse. */
    class Edge(val a: Int, val b: Int, val x: Float = 1f, val y: Float = 1f, val from: Int = a, val fast: Boolean = false, /** Autoroute : ses bouts poses au ras du sol. */ val ends: Int = 3)
    /** Conge : le coin k de deux bords, qui s'en eloignent selon d1 et d2, et son rayon. */
    class Gore(val k: V2, val d1: V2, val d2: V2, val r: Float) {
        val o = acos((d1.x * d2.x + d1.y * d2.y).coerceIn(-1f, 1f)); private val b = (d1 + d2).unit()
        /** Contour ferme quand la rue est plus large de e : le coin, un bord, l'arc, l'autre bord. */
        fun shape(e: Float, n: Int = 6): List<V2>? { val z = r - e; if (z < .3f) return null; val (c, a, b, m) = at(e); val u = a - m; val v = b - m; val turn = atan2(u.x * v.y - u.y * v.x, u.x * v.x + u.y * v.y)
            return listOf(c) + (0..n).map { m + u.rot(turn * it / n) } }
        /** Coin, points de contact et centre quand la rue est plus large de e : le centre ne bouge pas, le rayon rend ce que la rue prend. */
        fun at(e: Float): List<V2> { val q = k + b * (e / sin(o / 2)); val t = (r - e) / tan(o / 2); return listOf(k - b * 4f, q + d1 * t, q + d2 * t, k + b * (r / sin(o / 2))) }
    }
    /** Une rue continue tout droit dans une allee : son bord s'amincit en douceur sur la longueur l, du cote u. */
    class Flare(val o: V2, val d: V2, val u: V2, val l: Float) {
        fun shape(e: Float, n: Int = 8): List<V2> { val p = listOf(o + u * (DRIVE - 3f)) + (0..n).map { val t = it / n.toFloat(); o + d * (l * t) + u * (lerp(WIDE, DRIVE, t * t * (3 - 2 * t)) + e) }
            return if (d.x * u.y - d.y * u.x > 0) listOf(p[0]) + p.drop(1).reversed() else p }
    }
    val flares = ArrayList<Flare>(); val lines = ArrayList<List<V2>>(); val drives = ArrayList<List<V2>>(); val gores = ArrayList<Gore>(); val dashes = ArrayList<List<V2>>()
    private class Arm(val d: V2, val w: Float, val reach: Float, val y: Float, val road: Boolean)

    init {
        val at = HashMap<Int, ArrayList<Arm>>()
        val whole = HashSet<Edge>(); val doors = HashMap<Int, ArrayList<Edge>>(); val ways = HashMap<Int, ArrayList<V2>>()
        for (e in edges) for ((n, m) in listOf(e.a to e.b, e.b to e.a)) if (n !in homes) { if (m in homes) doors.getOrPut(n) { ArrayList() } += e else ways.getOrPut(n) { ArrayList() } += (Cell.pos(m) - Cell.pos(n)).unit() }
        // Une rue finit toujours chez quelqu'un : la maison le plus en face garde toute la largeur.
        for ((n, l) in doors) { val w = ways[n].orEmpty(); fun dir(e: Edge) = (Cell.pos(if (e.a == n) e.b else e.a) - Cell.pos(n)).unit()
            if (w.size == 1 && n !in lots) whole += l.minBy { val d = dir(it); d.x * w[0].x + d.y * w[0].y } else if (w.isEmpty() && l.size <= 2) whole += l }
        for (e in edges) {
            val p = Cell.pos(e.a); val q = Cell.pos(e.b); val door = e.a in homes || e.b in homes; val home = door && e !in whole
            if (e.fast) { for ((n, m) in listOf(e.a to e.b, e.b to e.a)) { if (e.ends and (if (n == e.a) 1 else 2) == 0) continue; val d = lead(n, m); val o = Cell.pos(n); lines += listOf(o, o + d * Roads.RAMP); if (n !in homes) at.getOrPut(n) { ArrayList() } += Arm(d, WIDE, Roads.RAMP, 1f, true) }; continue }
            if (e.x < 1f) { val (o, z) = if (e.from == e.b) q to p else p to q; (if (home) drives else lines) += listOf(o, o + (z - o) * e.x); continue }
            val d = (q - p).unit(); val half = p.dist(q) / 2; val w = if (home) DRIVE else WIDE
            if (e.a !in homes) at.getOrPut(e.a) { ArrayList() } += Arm(d, w, half, e.y, !home)
            if (e.b !in homes) at.getOrPut(e.b) { ArrayList() } += Arm(d * -1f, w, half, e.y, !home)
            // La rue s'arrete sous la maison, sans ressortir de l'autre cote.
            if (door) { val o = if (e.a in homes) p else q; val z = p + q - o; if (home) drives += listOf(z, o + (z - o).unit() * 4f) else lines += listOf((p + q) * .5f, o + (z - o).unit() * 7f) } else { val m = (p + q) * .5f; dashes += listOf(m - d * DASH, m + d * DASH) }
        }
        for ((n, arms) in at) node(n, arms)
    }

    private fun node(n: Int, arms: ArrayList<Arm>) {
        val p = Cell.pos(n); val roads = arms.filter { it.road }.sortedByDescending { it.y }; var bend = 0f
        val lot = lots[n]
        if (roads.size >= 2 && lot == null) {
            // Deux rues se suivent : un virage. Une troisieme qui arrive le redresse a mesure qu'elle se raccorde.
            val (a, b) = roads; val rest = arms.filter { it !== a && it !== b }.maxOfOrNull { it.y } ?: 0f; val grip = min(a.y, b.y)
            // Rien au dehors du virage : il garde son arrondi, plus serre.
            val free = a.d.x * b.d.x + a.d.y * b.d.y < .1f && (a.d + b.d).let { m -> arms.all { it === a || it === b || it.d.x * m.x + it.d.y * m.y > .1f } }
            bend = grip * (1f - rest); val turn = if (free) max(bend, .55f * grip) else bend
            val u = p + a.d * (a.reach * turn); val v = p + b.d * (b.reach * turn)
            // Deux rues serrees l'une contre l'autre, sans virage : chacune part du carrefour, sinon leur jointure ferait une pointe.
            if (turn < .01f && a.d.x * b.d.x + a.d.y * b.d.y > .3f) { lines += listOf(p, p + a.d * a.reach); lines += listOf(p, p + b.d * b.reach) } else lines += listOf(p + a.d * a.reach) + (0..12).map { val t = it / 12f; u * ((1 - t) * (1 - t)) + p * (2 * t * (1 - t)) + v * (t * t) } + (p + b.d * b.reach)
            if (arms.size == 2) dashes += (0..4).map { val t = .39f + .055f * it; u * ((1 - t) * (1 - t)) + p * (2 * t * (1 - t)) + v * (t * t) }
        }
        for ((i, a) in roads.withIndex()) if (i > 1 || roads.size < 2 || lot != null) lines += listOf(p, p + a.d * a.reach)
        if (lot != null) { for (a in arms) if (a.road) apron(p, lot, a); return }
        if (arms.size < 2) return
        val round = arms.sortedBy { atan2(it.d.y, it.d.x) }
        for ((i, a) in round.withIndex()) { val b = round[(i + 1) % round.size]; if (a === b) continue; val grown = min(a.y, b.y) * (1f - bend); gore(p, a, b, grown)
            if (a.road != b.road && grown > .05f && a.d.x * b.d.x + a.d.y * b.d.y < -.97f) { val z = if (a.road) b else a; flares += Flare(p, z.d, z.d.perp() * (if (a.road) -1f else 1f), 17f * grown) } }
    }

    private fun gore(p: V2, a: Arm, b: Arm, grown: Float) {
        val o = (atan2(b.d.y, b.d.x) - atan2(a.d.y, a.d.x)).mod(2 * PI.toFloat()); if (o < .4f || o > 2.9f || grown < .02f) return
        val slope = 1f / tan(o / 2); val s0 = (b.w + a.w * cos(o)) / sin(o); val t0 = (a.w + b.w * cos(o)) / sin(o)
        // Un angle aigu mord sur le carreau d'apres ; les autres restent chez eux.
        val more = if (o < 1.3f) 1.7f else 1f
        val r = min(round(o) * grown, min((a.reach * more - s0) / slope, (b.reach * more - t0) / slope)); if (r <= .3f) return
        gores += Gore(p + a.d * s0 + a.d.perp() * a.w, a.d, b.d, r)
    }

    /** Parking d'un batiment : chaque bord de la rue s'y raccorde en courbe, la ou il touche le bord du parking. */
    private fun apron(p: V2, way: V2, a: Arm) {
        val n = way.perp(); val dx = a.d.x * n.x + a.d.y * n.y; val dy = a.d.x * way.x + a.d.y * way.y
        for (side in floatArrayOf(-1f, 1f)) {
            val e = a.d.perp() * (side * a.w); val ex = e.x * n.x + e.y * n.y; val ey = e.x * way.x + e.y * way.y
            val tx = if (abs(dx) < .01f) 999f else ((if (dx > 0) LOT else -LOT) - ex) / dx; val ty = if (dy > -.01f) 999f else (-WIDE - ey) / dy
            val t = min(tx, ty); if (t > 60f || t < 0f) continue
            // Le long du bord touche, en s'ecartant de la rue ; place qui reste avant le coin.
            val wall = if (tx < ty) way else n; val along = if (e.x * wall.x + e.y * wall.y > 0) 1f else -1f
            val left = if (tx < ty) (if (along > 0) 30f - (ey + dy * t) else (ey + dy * t) + WIDE - ROUND) else LOT - ROUND - abs(ex + dx * t).let { if ((ex + dx * t) * along > 0) it else -it }
            val d2 = wall * along; val o = acos((a.d.x * d2.x + a.d.y * d2.y).coerceIn(-1f, 1f)); if (o < .4f || o > 2.9f) continue
            val r = min(round(o) * a.y, min(left, a.reach * 1.2f - t) * tan(o / 2)); if (r > .3f) gores += Gore(p + e + a.d * t, a.d, d2, r)
        }
    }

    companion object {
        /** Demi-largeurs d'une rue et d'une allee, demi-largeur d'un parking, demi-longueur d'un tiret. */
        const val WIDE = 11.5f; const val DRIVE = 7.5f; const val LOT = 23f; const val DASH = 4.5f; const val ROUND = 6f
        private fun round(o: Float) = if (o < 1.57f) lerp(2.6f, 11f, max(0f, (o - .78f) / .79f)) else lerp(11f, 30f, min(1f, (o - 1.57f) / .79f))
    }
}
