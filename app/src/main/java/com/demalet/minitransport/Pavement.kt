package com.demalet.minitransport

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.core.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Les rues du plan. Toute la chaussee est une seule surface : on pose d'abord toutes les bordures, puis tout le bitume, donc
 * aucun raccord ne se voit. Une rue neuve se deroule depuis la rue d'ou elle part, puis ses angles s'arrondissent.
 */
class Pavement(private val g: GameView) {
    /** Depart, bout d'ou la rue pousse, duree de la pousse. */
    private class Step(val t0: Float, val from: Int, val d: Float = .15f)
    private val born = HashMap<Int, Step>(); private val gone = HashMap<Int, Step>()
    private var seen = -1; private var key = -1L; private var last = 0f
    private val lines = Path(); private val drives = Path(); private val inner = Path(); private val outer = Path(); private val marks = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val box = RectF()
    /** Rues effacees encore parcourues, et ce qu'il reste de leur trace. */
    private val worn = HashMap<Int, Float>()
    fun reset() { worn.clear(); born.clear(); gone.clear(); seen = -1; key = -1L }

    /** Bitume et bordure du moment. */
    val tar get() = g.mix(DAY, NIGHT, g.night)
    val curb get() = g.mix(0xFFFDFBF6.toInt(), 0xFF7E828C.toInt(), g.night)
    private val chalk get() = g.alpha(0xFFFDFBF6.toInt(), if (g.night > .5f) .5f else .75f)

    private fun follow(s: Sim) {
        if (seen == s.net.version) return
        seen = s.net.version; val now = s.state.roads; val set = now.toHashSet(); val fresh = g.clock - g.opened < .1f
        for (k in born.keys.filter { it !in set }) { val b = born.remove(k)!!; if (!fresh) gone[k] = Step(g.clock, b.from) }
        val add = now.filter { it !in born }; val used = HashSet<Int>(); for (k in born.keys) Cell.ends(k).toList().forEach(used::add)
        // Les troncons se deroulent l'un apres l'autre, d'autant plus vite que le doigt a pris de l'avance.
        val tip = HashMap<Int, Step>(); for ((k, e) in born) if (g.clock - e.t0 < e.d) Cell.ends(k).let { (a, b) -> tip[if (e.from == a) b else a] = e }
        for (k in add) { val (a, b) = Cell.ends(k); val from = if (b in used && a !in used) b else a; used += a; used += b; gone.remove(k)
            val t0 = max(g.clock, tip[from]?.let { it.t0 + .6f * it.d } ?: 0f); val e = Step(if (fresh) -9f else t0, from, (.15f - .3f * (t0 - g.clock)).coerceIn(.05f, .15f)); born[k] = e; tip[if (from == a) b else a] = e }
    }

    private fun build(s: Sim) {
        val edges = ArrayList<Streets.Edge>(); val t = g.clock
        for (k in s.state.roads) { val (a, b) = Cell.ends(k); val e = born[k] ?: continue; if (t < e.t0) continue
            edges += Streets.Edge(a, b, g.ease(-.02f, e.d, t - e.t0), g.ease(e.d - .02f, e.d + .25f, t - e.t0), e.from) }
        for ((k, e) in gone) { val (a, b) = Cell.ends(k); val x = 1f - g.ease(.08f, .24f, t - e.t0); if (x > .01f) edges += Streets.Edge(a, b, x, 1f - g.ease(0f, .1f, t - e.t0), e.from) }
        for (k in s.state.highways) { val (a, b) = Cell.ends(k); edges += Streets.Edge(a, b, fast = true) }
        val w = Streets(edges, s.net.homes, s.state.shops.associate { it.cell to it.way }, s.net::lead)
        fun Path.go(l: List<V2>) { moveTo(l[0].x, l[0].y); for (i in 1 until l.size) lineTo(l[i].x, l[i].y) }
        lines.rewind(); for (l in w.lines) lines.go(l)
        drives.rewind(); for (l in w.drives) drives.go(l)
        marks.rewind(); for (l in w.dashes) marks.go(l)
        inner.rewind(); outer.rewind()
        for (q in w.flares) for ((path, e) in listOf(inner to 0f, outer to EDGE)) { path.go(q.shape(e)); path.close() }
        for (q in w.gores) for ((path, e) in listOf(inner to 0f, outer to EDGE)) {
            val r = q.r - e; if (r < .2f) continue; val (k, a, b, m) = q.at(e)
            path.moveTo(k.x, k.y); path.lineTo(a.x, a.y)
            val from = Math.toDegrees(atan2(a.y - m.y, a.x - m.x).toDouble()).toFloat(); val to = Math.toDegrees(atan2(b.y - m.y, b.x - m.x).toDouble()).toFloat()
            box.set(m.x - r, m.y - r, m.x + r, m.y + r); path.arcTo(box, from, (to - from + 540f).mod(360f) - 180f, false); path.lineTo(b.x, b.y); path.close()
        }
    }

    fun draw(c: Canvas, s: Sim) {
        g.trame(c); follow(s); gone.values.removeAll { g.clock - it.t0 > .26f }
        val moving = gone.isNotEmpty() || born.values.any { g.clock - it.t0 < .45f }
        val now = s.net.version * 1000L + s.state.houses.size + s.state.shops.size
        if (moving || last > 0f || now != key) { build(s); key = now }; last = if (moving) 1f else 0f
        val u = g.cam.scale; val ground = g.ground
        // Rue effacee sous une voiture : une trace pale la porte jusqu'au bout.
        for (k in s.state.cars) if (!k.stopped && k.i + 1 < k.way.size) { val a = k.way[k.i]; val b = k.way[k.i + 1]; if (Cell.next(a, b) && !s.net.has(a, b)) worn[Cell.key(a, b)] = 1f }
        if (worn.isNotEmpty()) { g.stroke.strokeCap = Paint.Cap.ROUND
            for ((k, z) in worn) { val (a, b) = Cell.ends(k); g.stroke.color = g.alpha(tar, .32f * min(1f, z)); g.band(c, listOf(Cell.pos(a), Cell.pos(b)), 2 * Streets.WIDE) }
            for (k in worn.keys.toList()) { val z = worn.getValue(k) - g.frame * 3f; if (z <= 0f || Cell.ends(k).let { (a, b) -> s.net.has(a, b) }) worn.remove(k) else worn[k] = z } }
        // Ponts : ombre sur l'eau, pile et tablier, sous la chaussee.
        val pen = g.stroke; pen.strokeCap = Paint.Cap.BUTT
        for (k in s.net.wet) { val (i, j) = Cell.ends(k); val a = foot(s, i, j); val b = foot(s, j, i); val n = (b - a).unit()
            c.save(); c.translate(4f * u, 9f * u); pen.color = g.alpha(INK, .16f); g.band(c, listOf(a - n * 3f, b + n * 3f), 31f); c.restore()
            val m = (a + b) * .5f; pen.color = g.mix(ground, INK, .5f); g.band(c, listOf(m - n.perp() * 19f, m + n.perp() * 19f), 7f)
            pen.color = g.mix(ground, INK, .3f); g.band(c, listOf(a - n * 5f, b + n * 5f), 33f) }
        pen.strokeCap = Paint.Cap.ROUND
        for (e in 0..1) {
            val wide = if (e == 0) EDGE else 0f; paint.color = if (e == 0) curb else tar
            g.world(c) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2 * (Streets.DRIVE + wide); c.drawPath(drives, paint)
                paint.strokeWidth = 2 * (Streets.WIDE + wide); c.drawPath(lines, paint)
                paint.style = Paint.Style.FILL; c.drawPath(if (e == 0) outer else inner, paint)
                for (b in s.state.shops) lot(c, b, wide)
            }
        }
        g.world(c) {
            paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.BUTT; paint.color = chalk; paint.strokeWidth = 1.5f; c.drawPath(marks, paint)
            // Places de stationnement.
            for (b in s.state.shops) { val z = grown(b); if (z > .9f) for (i in -1..1) { val q = b.pos + b.way.perp() * (i * 12.4f); val m = q + b.way * 11f; val n = q + b.way * 29f; c.drawLine(m.x, m.y, n.x, n.y, paint) } }
            paint.strokeCap = Paint.Cap.ROUND
        }
        // Parapets : une rue sur l'eau est un pont.
        for (k in s.net.wet) { val (i, j) = Cell.ends(k); val a = foot(s, i, j); val b = foot(s, j, i); val n = (b - a).unit().perp() * 14.2f
            pen.color = g.mix(ground, INK, if (g.night > .5f) .1f else .72f); for (q in listOf(n, n * -1f)) g.band(c, listOf(a + q, b + q), 3f) }
        g.roundsOf(c, s)
    }
    private val zone = Path()
    private fun surface(c: Canvas, wide: Float) {
        paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2 * (Streets.DRIVE + wide); c.drawPath(drives, paint); paint.strokeWidth = 2 * (Streets.WIDE + wide); c.drawPath(lines, paint)
        paint.style = Paint.Style.FILL; c.drawPath(if (wide > 0f) outer else inner, paint); paint.style = Paint.Style.STROKE
    }
    /** Repeint ces troncons par-dessus une colline, en suivant leurs virages. */
    fun over(c: Canvas, keys: Iterable<Int>) {
        for (e in 0..1) {
            zone.rewind()
            // Le bitume deborde un peu au bout : la bordure ne laisse aucun filet.
            for (k in keys) { val (i, j) = Cell.ends(k); val d = (Cell.pos(j) - Cell.pos(i)).unit(); val n = d.perp() * 21f; val a = Cell.pos(i) - d * (e * 3f); val b = Cell.pos(j) + d * (e * 3f)
                zone.moveTo(a.x + n.x, a.y + n.y); zone.lineTo(b.x + n.x, b.y + n.y); zone.lineTo(b.x - n.x, b.y - n.y); zone.lineTo(a.x - n.x, a.y - n.y); zone.close() }
            g.world(c) { c.save(); c.clipPath(zone); paint.color = if (e == 0) curb else tar; surface(c, if (e == 0) EDGE else 0f); c.restore() }
        }
    }

    private var verts = FloatArray(0); private var tints = IntArray(0); private var count = 0
    private val veil = Paint(); private val keep = Paint().apply { blendMode = BlendMode.DST_IN }; private val sums = FloatArray(4096); private val much = IntArray(4096)
    private fun tri(a: V2, b: V2, d: V2, p: Int, q: Int, r: Int) {
        if (count * 2 + 6 > verts.size) { verts = verts.copyOf(verts.size * 2 + 1536); tints = IntArray(verts.size).also { tints.copyInto(it) } }
        put(a, p); put(b, q); put(d, r)
    }
    private fun put(v: V2, t: Int) { verts[count * 2] = v.x; verts[count * 2 + 1] = v.y; tints[count++] = t }
    /** Voile sur la chaussee, de cette couleur, plus ou moins dense selon le troncon ; il se fond de l'un a l'autre. */
    fun coat(c: Canvas, s: Sim, color: Int, dense: (Int) -> Float) {
        val keys = s.state.roads; sums.fill(0f); much.fill(0); count = 0; var top = 0f
        for (k in keys) { val v = dense(k); top = max(top, v); val (a, b) = Cell.ends(k); sums[a] += v; sums[b] += v; much[a]++; much[b]++ }
        if (top < .02f) return
        fun node(n: Int) = g.alpha(color, sums[n] / much[n])
        for (n in much.indices) if (much[n] > 0 && sums[n] > 0f) { val o = Cell.pos(n); val t = node(n); for (i in 0 until 8) tri(o, o + SIDES[i] * 24f, o + SIDES[(i + 1) % 8] * 24f, t, t, t) }
        for (k in keys) { val (i, j) = Cell.ends(k); if (sums[i] + sums[j] <= 0f) continue; val a = Cell.pos(i); val b = Cell.pos(j); val m = (a + b) * .5f; val n = (b - a).unit().perp() * 17f; val x = g.alpha(color, .5f * dense(k) + .25f * (sums[i] / much[i] + sums[j] / much[j])); val p = node(i); val q = node(j)
            tri(a + n, m + n, m - n, p, x, x); tri(a + n, m - n, a - n, p, x, p); tri(m + n, b + n, b - n, x, q, q); tri(m + n, b - n, m - n, x, q, x) }
        g.world(c) {
            c.saveLayer(null, null); veil.blendMode = BlendMode.SRC; c.drawVertices(Canvas.VertexMode.TRIANGLES, count * 2, verts, 0, null, 0, tints, 0, null, 0, 0, veil)
            c.saveLayer(null, keep); paint.color = INK; surface(c, 0f); c.restore(); c.restore()
        }
    }
    /** Ou commence le pont de n vers m : au bout du troncon, ou un peu plus loin si d'autres rues s'y raccordent. */
    private fun foot(s: Sim, n: Int, m: Int): V2 {
        val o = Cell.pos(n); val d = (Cell.pos(m) - o).unit(); val rest = s.net.around(n).filter { it != m }.map { s.net.lead(n, it) }
        val straight = rest.isEmpty() || rest.size == 1 && rest[0].let { it.x * d.x + it.y * d.y } < -.95f
        return if (straight) o else o + d * if (rest.size > 1) 15f else 11f
    }
    private fun grown(b: Shop) = g.births[b.id]?.let { g.spring((g.clock - it) / .55f) } ?: 1f
    /** Parking devant la facade, de la largeur du batiment. */
    private fun lot(c: Canvas, b: Shop, e: Float) {
        val z = grown(b); if (z < .05f) return; val w = b.way; val n = w.perp(); val m = (Streets.LOT + e) * z
        val p = b.pos - w * (Streets.WIDE + e) - n * m; val q = b.pos + w * 34f + n * m
        box.set(min(p.x, q.x), min(p.y, q.y), max(p.x, q.x), max(p.y, q.y)); c.drawRoundRect(box, Streets.ROUND + e, Streets.ROUND + e, paint)
    }

    /** Un feu : une ligne d'arret en travers de chaque voie qui arrive. */
    fun lights(c: Canvas, s: Sim) {
        val pen = g.stroke; pen.strokeCap = Paint.Cap.ROUND
        for (n in s.state.lights) {
            val p = Cell.pos(n); val z = g.spring((g.clock - g.roundAt.getOrPut(-n) { if (g.clock - g.opened < .1f) -9f else g.clock }) / .4f)
            val arms = s.net.around(n).map { it to s.net.lead(n, it) }
            for ((m, d) in arms) {
                if (m in s.net.homes) continue
                // La ligne se pose la ou la rue est seule, avant que les voisines ne la rejoignent.
                val free = arms.maxOf { (_, e) -> val co = d.x * e.x + d.y * e.y; if (co > .95f || co < -.2f) 0f else Streets.WIDE * (1 + co) / sqrt(1 - co * co) }
                val o = p + d * (free + 4f).coerceIn(17f, 27f) - d.perp() * (5.7f * s.net.hand); val h = d.perp() * (4f * z)
                pen.color = g.mix(tar, INK, .55f); g.band(c, listOf(o - h, o + h), 6.2f * z)
                pen.color = if (s.net.green(n, m)) 0xFF7CC79A.toInt() else 0xFFE8604A.toInt(); g.band(c, listOf(o - h, o + h), 3.6f * z)
            }
        }
    }

    companion object {
        private val SIDES = List(8) { V2(1f, 0f).rot(it * PI.toFloat() / 4) }
        /** Largeur de la bordure. */
        const val EDGE = 2f
        val DAY = 0xFF85878C.toInt(); val NIGHT = 0xFF4C515C.toInt()
    }
}
