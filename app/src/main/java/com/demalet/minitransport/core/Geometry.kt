package com.demalet.minitransport.core

import kotlin.math.*

/** Point ou vecteur du plan, range dans un seul nombre : des dizaines de milliers se calculent par image, sans rien laisser a ramasser. */
@JvmInline value class V2(private val both: Long) {
    constructor(x: Float, y: Float) : this((x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xFFFFFFFFL))
    val x get() = Float.fromBits((both shr 32).toInt())
    val y get() = Float.fromBits(both.toInt())
    operator fun component1() = x
    operator fun component2() = y
    operator fun plus(o: V2) = V2(x + o.x, y + o.y)
    operator fun minus(o: V2) = V2(x - o.x, y - o.y)
    operator fun times(k: Float) = V2(x * k, y * k)
    val len get() = sqrt(x * x + y * y)
    fun dist(o: V2): Float { val a = x - o.x; val b = y - o.y; return sqrt(a * a + b * b) }
    fun unit(): V2 { val l = len; return if (l < 1e-5f) V2(1f, 0f) else V2(x / l, y / l) }
    fun perp() = V2(-y, x)
    fun rot(a: Float): V2 { val c = cos(a); val s = sin(a); return V2(x * c - y * s, x * s + y * c) }
    override fun toString() = "($x, $y)"
}

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Appelee des centaines de milliers de fois a l'ouverture d'une carte : aucun objet cree. */
fun distToSegment(p: V2, a: V2, b: V2): Float {
    val dx = b.x - a.x; val dy = b.y - a.y; val px = p.x - a.x; val py = p.y - a.y
    val l2 = dx * dx + dy * dy
    val t = if (l2 < 1e-6f) 0f else ((px * dx + py * dy) / l2).coerceIn(0f, 1f)
    val ex = px - dx * t; val ey = py - dy * t
    return sqrt(ex * ex + ey * ey)
}

/** Cadre d'un trace : ecarte d'un coup les points trop loin. */
class Frame(pts: List<V2>) {
    private val x0 = pts.minOf { it.x }; private val x1 = pts.maxOf { it.x }; private val y0 = pts.minOf { it.y }; private val y1 = pts.maxOf { it.y }
    fun near(p: V2, m: Float) = p.x > x0 - m && p.x < x1 + m && p.y > y0 - m && p.y < y1 + m
    fun near(o: Frame, m: Float) = o.x1 > x0 - m && o.x0 < x1 + m && o.y1 > y0 - m && o.y0 < y1 + m
}

fun inside(p: V2, poly: List<V2>): Boolean {
    var c = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val a = poly[i]; val b = poly[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) c = !c
        j = i
    }
    return c
}

/** Adoucit les angles d'un trace a pans droits. */
fun rounded(pts: List<V2>, closed: Boolean, r: Float): List<V2> {
    val n = pts.size
    if (n < 3) return pts
    val out = ArrayList<V2>()
    for (i in 0 until n) {
        if (!closed && (i == 0 || i == n - 1)) { out += pts[i]; continue }
        val a = pts[(i + n - 1) % n]; val p = pts[i]; val b = pts[(i + 1) % n]
        val l = min(r, min(a.dist(p), b.dist(p)) * .5f)
        val s = p + (a - p).unit() * l; val e = p + (b - p).unit() * l
        out += arc(s, p, e)
    }
    return out
}

/** Arc de cercle tangent aux deux pans [s, p] et [p, e], de meme longueur. */
internal fun arc(s: V2, p: V2, e: V2): List<V2> {
    val u = (p - s).unit(); val v = (e - p).unit()
    val turn = atan2(u.x * v.y - u.y * v.x, u.x * v.x + u.y * v.y)
    if (abs(turn) < .01f || abs(turn) > 3.1f) return listOf(s, p, e)
    val c = s + u.perp() * (s.dist(p) / tan(turn / 2))
    return (0..10).map { c + (s - c).rot(turn * it / 10) }
}

/**
 * Voie entre deux arrets : un seul coude, en arc de cercle de rayon constant.
 * Les voies paralleles tournent autour du meme centre, leur ecart ne varie donc pas dans le virage.
 */
fun lane(pts: List<V2>, off: Float, radius: Float): Track {
    val q = if (off == 0f) pts else shifted(pts, off)
    val out = ArrayList<V2>()
    if (off != 0f) out += pts.first()
    out += q[0]
    for (i in 1 until q.size - 1) {
        val u = (q[i] - q[i - 1]).unit(); val v = (q[i + 1] - q[i]).unit()
        val turn = atan2(u.x * v.y - u.y * v.x, u.x * v.x + u.y * v.y)
        val l = min((radius - off * sign(turn)).coerceAtLeast(8f) * tan(abs(turn) / 2), min(q[i].dist(q[i - 1]), q[i].dist(q[i + 1])) * .6f)
        out += arc(q[i] - u * l, q[i], q[i] + v * l)
    }
    val n = q.size - 1
    out += q[n]
    if (off != 0f) out += pts.last()
    return Track(out, abs(off))
}

/** Decale un trace parallelement a lui-meme. */
fun shifted(pts: List<V2>, off: Float): List<V2> = pts.indices.map { i ->
    val n1 = if (i > 0) (pts[i] - pts[i - 1]).unit().perp() else null
    val n2 = if (i < pts.size - 1) (pts[i + 1] - pts[i]).unit().perp() else null
    if (n1 == null || n2 == null) pts[i] + (n1 ?: n2!!) * off
    else pts[i] + (n1 + n2) * (off / max(.3f, 1 + n1.x * n2.x + n1.y * n2.y))
}

/**
 * Polyligne avec longueur cumulee : on y roule a distance donnee.
 * lead : glissement lateral sous la plaque, du centre de la station a la voie ; le tram y garde son cap.
 */
class Track(val pts: List<V2>, private val lead: Float = 0f) {
    private val cum = FloatArray(pts.size)
    init { for (i in 1 until pts.size) cum[i] = cum[i - 1] + pts[i].dist(pts[i - 1]) }
    val length get() = cum.last()

    private fun seg(s: Float): Int {
        var lo = 0; var hi = cum.size - 1
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (cum[m] <= s) lo = m else hi = m }
        return lo
    }
    fun at(s: Float): V2 {
        if (s <= 0f) return pts.first() + (pts.first() - pts[1]).unit() * -s
        if (s >= length) return pts.last()
        val i = seg(s)
        val t = (s - cum[i]) / (cum[i + 1] - cum[i]).coerceAtLeast(1e-5f)
        return pts[i] + (pts[i + 1] - pts[i]) * t
    }
    fun dir(s: Float): V2 = seg(s.coerceIn(lead + .01f, max(lead + .01f, length - lead - .01f))).let { (pts[it + 1] - pts[it]).unit() }
    fun samples(step: Float): List<V2> { val n = max(1, (length / step).toInt()); return (0..n).map { at(length * it / n) } }
    fun reversed() = Track(pts.reversed(), lead)
    /** Distance le long du trace du point le plus proche de p. */
    fun near(p: V2): Float {
        var m = Float.MAX_VALUE; var s = 0f
        for (i in 1 until pts.size) { val a = pts[i - 1]; val d = pts[i] - a; val l = d.x * d.x + d.y * d.y; val t = if (l < 1e-6f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / l).coerceIn(0f, 1f)
            val e = (a + d * t).dist(p); if (e < m) { m = e; s = cum[i - 1] + (cum[i] - cum[i - 1]) * t } }
        return s
    }
    fun dist(p: V2): Float {
        var m = Float.MAX_VALUE
        for (i in 1 until pts.size) m = min(m, distToSegment(p, pts[i - 1], pts[i]))
        return m
    }
}

/** Vol d'une pose a une autre, toujours vers l'avant et sans virer plus serre que r : un arc, un droit, un arc. */
fun soar(a: V2, out: V2, b: V2, into: V2, r: Float): Track {
    val tau = 2 * PI.toFloat(); var best: List<V2> = listOf(a, b); var least = Float.MAX_VALUE
    fun sweep(u: V2, v: V2, side: Int): Float { val t = ((atan2(v.y, v.x) - atan2(u.y, u.x)) * side).mod(tau); return if (t > tau - .003f) 0f else t }
    fun turn(c: V2, p: V2, t: Float, side: Int): List<V2> { val n = max(1, ceil(t / .1f).toInt()); return (0..n).map { c + (p - c).rot(side * t * it / n) } }
    for (i in intArrayOf(1, -1)) for (j in intArrayOf(1, -1)) {
        val c = a + out.perp() * (i * r); val e = b + into.perp() * (j * r); val d = e - c; val l = d.len
        if (i != j && l < 2.02f * r) continue
        val h = atan2(d.y, d.x) + if (i == j) 0f else i * asin(2 * r / l)
        val u = if (l < .01f) out else V2(cos(h), sin(h))
        val t0 = sweep(out, u, i); val t1 = sweep(u, into, j)
        val all = (t0 + t1) * r + if (i == j) l else sqrt(max(0f, l * l - 4 * r * r))
        if (all >= least) continue
        least = all; best = turn(c, a, t0, i) + turn(e, e - u.perp() * (j * r), t1, j)
    }
    val out2 = ArrayList<V2>(); for (p in best) if (out2.isEmpty() || out2.last().dist(p) > .05f) out2 += p
    return Track(if (out2.size > 1) out2 else listOf(a, b + V2(.1f, 0f)))
}
