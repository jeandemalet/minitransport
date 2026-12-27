package com.demalet.minitransport.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Trace d'une autoroute : deux bretelles droites, une seule grande courbe entre elles. Elle sort dans le prolongement de sa rue,
 * contourne les maisons et les batiments, et ne passe au-dessus d'une rue qu'une fois assez haute.
 */
class Flyover(private val near: (Int) -> List<Int>?) {
    /** Maisons, une case par carreau, et milieux des batiments. */
    val homes = BooleanArray(64 * 64); var bodies: List<V2> = emptyList()
    private class Memo(val from: List<V2>, val to: List<V2>, val track: Track, val harm: Float)
    private val memos = HashMap<Int, Memo>()
    var bends: MutableMap<Int, List<Float>> = HashMap()

    /** a et b : carreaux des deux bouts (-1 : bout encore libre). key : autoroute posee, dont le trace d'avant est garde tant qu'il convient. */
    fun trace(p: V2, a: Int, from: List<V2>, q: V2, b: Int, to: List<V2>, others: List<Track>, key: Int = -1): Track {
        val l = p.dist(q); if (l < 1f) return Track(listOf(p, q + V2(.1f, 0f)))
        val u = (q - p).unit(); val out = exits(u, from); val back = exits(u * -1f, to)
        val plain = bend(p, out[0].first, q, back[0].first, 0f, 0f); val harm = harm(plain, a, b, others, 1e9f)
        var best = plain; var least = harm
        val was = if (key >= 0) memos[key]?.takeIf { it.from == from && it.to == to } else null
        if (harm > 0f) {
            if (was != null && harm(was.track.pts, a, b, others, 1e9f) <= was.harm) return was.track
            least += price(plain, l, 0f, 0f)
            val pick = intArrayOf(0, 0, 0, 0)
            fun attempt(i: Int, j: Int, g: Int, h: Int): Boolean { val (d, sd) = out[i]; val (e, se) = back[j]
                val t = bend(p, d, q, e, SWAY[g] * l, SWAY[h] * l); val x = price(t, l, sd - out[0].second, se - back[0].second); if (x >= least) return false
                val y = x + harm(t, a, b, others, least - x); if (y >= least) return false
                least = y; best = t; pick[0] = i; pick[1] = j; pick[2] = g; pick[3] = h; return true }
            for (i in 0 until min(3, out.size)) for (j in 0 until min(3, back.size)) for (g in SWAY.indices) attempt(i, j, g, g)
            // Puis on affine : un bout ou un ventre a la fois.
            fun refine() { var round = 0; do { var better = false
                for (i in out.indices) better = attempt(i, pick[1], pick[2], pick[3]) || better
                for (j in back.indices) better = attempt(pick[0], j, pick[2], pick[3]) || better
                for (g in SWAY.indices) better = attempt(pick[0], pick[1], g, pick[3]) || better
                for (h in SWAY.indices) better = attempt(pick[0], pick[1], pick[2], h) || better
            } while (better && round++ < 3) }
            refine()
            // Encore une maison dessous, ou un virage qui se replie : on essaie toutes les sorties et les courbes en S, et seul un trace net est pris.
            if (b >= 0 && !clean(best, a, b)) { val more = ArrayList<Pair<Float, List<V2>>>()
                for (i in 0 until min(4, out.size)) for (j in 0 until min(4, back.size)) for (g in SWAY.indices) for (h in if (g == 0) S0 else intArrayOf(g, if (g % 2 == 1) g + 1 else g - 1)) { val (d, sd) = out[i]; val (e, se) = back[j]
                    val t = bend(p, d, q, e, SWAY[g] * l, SWAY[h] * l); more += price(t, l, sd - out[0].second, se - back[0].second) + harm(t, a, b, others, 1e9f) to t }
                more.sortBy { it.first }; more.take(24).firstOrNull { clean(it.second, a, b) }?.let { best = it.second } }
        }
        val new = Track(ample(best))
        // Une rue effacee a son pied ne la pousse jamais sur une maison : elle garde alors sa courbe.
        if (key >= 0) memos[key]?.let { m -> if (m.from.containsAll(from) && m.to.containsAll(to) && m.track.pts.first().dist(p) < 1f && m.track.pts.last().dist(q) < 1f && hits(new, a, b) && !hits(m.track, a, b)) {
            store(key, m.track)
            memos[key] = Memo(from, to, m.track, harm(m.track.pts, a, b, others, 1e9f)); return m.track } }
        // Partie reprise : la courbe gardee vient de la sauvegarde.
        if (key >= 0 && key !in memos && hits(new, a, b)) bends[key]?.let { l -> val t = Track(l.chunked(2) { V2(it[0], it[1]) }); if (t.pts.first().dist(p) < 1f && t.pts.last().dist(q) < 1f && !hits(t, a, b)) { memos[key] = Memo(from, to, t, harm(t.pts, a, b, others, 1e9f)); return t } }
        return new.also { if (key >= 0 && harm > 0f) store(key, it); if (key >= 0) memos[key] = Memo(from, to, it, harm(best, a, b, others, 1e9f)) }
    }
    /** Un virage plus serre que le tablier n'est large le replierait sur lui-meme : il s'ouvre jusqu'a tenir. Les bouts, dans l'axe des rues, ne bougent pas. */
    private fun ample(l: List<V2>): List<V2> {
        fun bent(p: List<V2>, i: Int): Boolean { val a = p[i] - p[i - 1]; val b = p[i + 1] - p[i]; val u = a.unit(); val v = b.unit(); return acos((u.x * v.x + u.y * v.y).coerceIn(-1f, 1f)) > min(a.len, b.len) / SNUG }
        val t = Track(l); val len = t.length; if (len < 2 * SEAM + 30f) return l
        val p = (listOf(l.first()) + t.let { s -> val n = ((len - 2 * SEAM) / 5f).toInt(); (0..n).map { s.at(SEAM + (len - 2 * SEAM) * it / n) } } + l.last()).toMutableList()
        // Chaque point va vers la courbe la moins pliee entre ses voisins : le virage s'elargit, sans couper au plus court.
        val m = p.size; val near = BooleanArray(m)
        repeat(120) { turn -> near.fill(false); var tight = false
            for (i in 2 until m - 2) if (bent(p, i)) { tight = true; for (j in max(3, i - 14)..min(m - 4, i + 14)) near[j] = true }
            if (!tight) return p
            for (n in 3 until m - 3) { val i = if (turn % 2 == 0) n else m - 1 - n; if (near[i]) p[i] = p[i] * -.4f + ((p[i - 1] + p[i + 1]) * 4f - p[i - 2] - p[i + 2]) * (1.4f / 6f) } }
        return p
    }
    /** Une fois elargi, le trace ne passe sur rien et ne se replie nulle part. */
    private fun clean(l: List<V2>, a: Int, b: Int): Boolean { val t = Track(ample(l)); if (hits(t, a, b)) return false
        val q = t.samples(6f); for (i in 4 until q.size - 4) { val v = (q[i] - q[i - 1]).unit(); val w = (q[i + 1] - q[i]).unit(); if (acos((v.x * w.x + v.y * w.y).coerceIn(-1f, 1f)) > 6f / 16f) return false }
        return true }
    /** Le trace passe sur une maison ou un batiment. */
    fun hits(t: Track, a: Int, b: Int): Boolean = t.samples(6f).any { p -> bodies.any { max(abs(it.x - p.x), abs(it.y - p.y)) < 45f } ||
        Cell.of(p).let { c -> (-1..1).any { dy -> (-1..1).any { dx -> val n = c + dy * 64 + dx; n in homes.indices && homes[n] && n != a && n != b && Cell.pos(n).dist(p) < 25f } } } }
    private fun store(key: Int, t: Track) { if (homes.any { it } && !(key in bends && t === memos[key]?.track)) bends[key] = t.pts.flatMap { listOf(it.x, it.y) } }
    fun keep(keys: Collection<Int>) { val s = keys.toSet(); memos.keys.retainAll(s); if (bends.isNotEmpty()) bends.keys.retainAll(s) }

    /** Sorties possibles, la plus naturelle d'abord : entre le prolongement d'une rue et le cap de l'autre bout, jamais sur une rue. */
    private fun exits(u: V2, spokes: List<V2>): List<Pair<V2, Float>> {
        fun turn(a: V2, b: V2) = acos((a.x * b.x + a.y * b.y).coerceIn(-1f, 1f))
        if (spokes.isEmpty()) return listOf(0f, .5f, -.5f, 1.1f, -1.1f).map { u.rot(it) to it * it }
        // Ni sur une rue, ni en epingle : une voiture n'y tourne jamais de plus d'un angle droit.
        val all = EIGHT.map { d -> val t = turn(d, u); val s = spokes.minOf { turn(d, it * -1f) }
            Triple(d, t * t + 1.2f * s * s + if (t > 1.8f) 6f else 0f, s < 1.7f && spokes.none { turn(d, it) < .4f }) }
        return all.filter { it.third }.ifEmpty { all }.sortedBy { it.second }.map { it.first to it.second }
    }
    private fun bend(p: V2, a: V2, q: V2, b: V2, near: Float, far: Float): List<V2> {
        val r = min(Roads.RAMP, p.dist(q) * .2f); val s = p + a * r; val e = q + b * r; val w = s.dist(e); val h = (w * .42f).coerceIn(min(30f, w * .4f), 150f)
        val o = (q - p).unit().perp(); val c = s + a * h + o * near; val d = e + b * h + o * far; val n = max(8, (w / 7f).toInt())
        return listOf(p) + (0..n).map { val t = it / n.toFloat(); val k = 1 - t; s * (k * k * k) + c * (3 * k * k * t) + d * (3 * k * t * t) + e * (t * t * t) } + q
    }
    /** Ce que coute la forme : detour, sorties peu naturelles, virages serres. */
    private fun price(t: List<V2>, l: Float, sd: Float, se: Float): Float {
        var len = 0f; var tight = 0f
        for (i in 1 until t.size) { val d = t[i] - t[i - 1]; len += d.len
            if (i > 1) { val e = t[i - 1] - t[i - 2]; val m = min(d.len, e.len); if (m > .5f) { val a = acos((d.unit().let { x -> e.unit().let { y -> x.x * y.x + x.y * y.y } }).coerceIn(-1f, 1f)) / m - 1 / 52f; if (a > 0) tight += a * m * 160f * (1f + 60f * a) } } }
        return (len - l) * .3f + 12f * (max(0f, sd) + max(0f, se)) + tight
    }
    /** Ce que le trace ecrase : maisons, batiments, rues croisees trop bas, autres autoroutes longees. 0 quand il ne gene rien. */
    private fun harm(t: List<V2>, a: Int, b: Int, others: List<Track>, cap: Float): Float {
        var len = 0f; for (i in 1 until t.size) len += t[i].dist(t[i - 1])
        var m = 0f; var x = 0f; val pa = t.first(); val pb = t.last()
        for (i in 1 until t.size - 1) {
            val p = t[i]; val step = p.dist(t[i - 1]); m += step; val c = Cell.of(p)
            if (p.x < 14f || p.y < 14f || p.x > WORLD_W - 14f || p.y > WORLD_H - 14f) x += step * 8f
            for (o in bodies) { val d = max(abs(o.x - p.x), abs(o.y - p.y)); if (d < BODY) x += step * (32f + (BODY - d) * 1.2f) }
            val up = rise(m, len)
            for (dy in -1..1) for (dx in -1..1) { val n = c + dy * 64 + dx; if (n !in homes.indices) continue
                if (homes[n] && n != a && n != b) { val d = Cell.pos(n).dist(p); if (d < HOME) x += step * (8f + (HOME - d) * 3f) }
                // Trop bas pour qu'une voiture passe dessous.
                if (up < CLEAR) near(n)?.let { l -> for (o in l) if (o > n && Cell.next(n, o)) {
                    val end = if (n == a || o == a) pa else if (n == b || o == b) pb else null
                    if (end != null && end.dist(p) < 44f) continue
                    val d = distToSegment(p, Cell.pos(n), Cell.pos(o)); if (d < STREET) x += step * 5f * (1f - up / CLEAR) * (1.2f - d / STREET) } }
            }
            if (i % 2 == 0) for (o in others) if (pa.dist(p) > 70f && pb.dist(p) > 70f && o.dist(p) < 26f) x += step * 1.4f
            if (x > cap) return x
        }
        return x
    }

    companion object {
        /** Rayon le plus court d'un virage : un peu plus que la moitie du tablier et de son parapet. */ const val SNUG = 21f
        /** Ou commence le tablier, au bout de la rue. */ const val SEAM = 21f
        /** Rampe d'une autoroute longue de l : elle monte sur cette distance, puis court a plat. */
        fun slant(l: Float) = min(108f, (l - 2 * SEAM) * .42f)
        /** Hauteur a la distance m de son depart, de 0 au sol a 1 tout en haut. */
        fun high(m: Float, l: Float): Float { val x = ((min(m, l - m) - SEAM) / slant(l)).coerceIn(0f, 1f); return x * x * (3 - 2 * x) }
        /** Hauteur vraie, en unites de carte. */
        fun rise(m: Float, l: Float) = min(34f, 16f + slant(l) * .2f) * high(m, l)
        /** Sous cette hauteur, une voiture ne passe pas. */ const val CLEAR = 15f
        private const val HOME = 33f; private const val BODY = 52f; private const val STREET = 26f
        private val SWAY = floatArrayOf(0f, .16f, -.16f, .34f, -.34f, .56f, -.56f, .85f, -.85f)
        private val S0 = intArrayOf(0)
        private val EIGHT = (0 until 8).map { V2(cos(it * PI.toFloat() / 4), sin(it * PI.toFloat() / 4)) }
    }
}
