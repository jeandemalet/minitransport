package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.GameView.Companion.PAPER
import com.demalet.minitransport.core.*
import kotlin.math.*

/** Dessin et gestes des villes d'eau, au nom de la vue : quais, palais, lieux, pontons et vaporetti. */
internal class Canals(private val g: GameView) {
    private val fill get() = g.fill
    private val stroke get() = g.stroke
    private val box = RectF()
    /** Une seule eau, celle de la lagune comme celle des canaux. */
    val sea get() = g.mix(g.waterNow, 0xFF6FAEC2.toInt(), lerp(.6f, .36f, g.night))
    val stone get() = g.mix(g.mix(g.ground, INK, .3f), 0xFF14161A.toInt(), g.night * .8f)
    private val pave get() = g.mix(g.mix(g.ground, INK, .1f), g.mix(g.ground, PAPER, .13f), g.night)
    /** Un passant : un point a la couleur de sa maison. */
    fun crowd(k: Int) = g.mix(g.townColor(k), INK, .2f * (1f - g.night))

    fun start() { look = -1; line = null; ripples = emptyList(); rippleOf = null; born.clear(); zone = 0f; zoneOf = -1; bestKey = -1 }
    private val born = HashMap<Int, Float>()
    fun pop(id: Int, t: Float): Float {
        val b = g.births[id] ?: born.getOrPut(id) { if (g.clock - g.opened < .1f) -9f else g.clock }
        if (g.clock < b) return 0f
        var z = g.spring((g.clock - b) / t); for (e in g.hits) if (e.station == id) z *= 1f + e.amp * g.bounce(g.clock - e.t0); return max(0f, z)
    }
    private inline fun at(c: Canvas, p: V2, deg: Float, z: Float, dx: Float = 0f, dy: Float = 0f, draw: () -> Unit) {
        c.save(); c.translate(g.x(p) + dx * g.cam.scale, g.y(p) + dy * g.cam.scale); c.rotate(deg); c.scale(z * g.cam.scale, z * g.cam.scale); draw(); c.restore()
    }
    private fun deg(d: V2) = g.cam.turn(d).let { Math.toDegrees(atan2(it.y, it.x).toDouble()).toFloat() }
    private fun rect(c: Canvas, l: Float, t: Float, r: Float, b: Float, k: Float, col: Int) { fill.color = col; if (k > 0f) c.drawRoundRect(l, t, r, b, k, k, fill) else c.drawRect(l, t, r, b, fill) }
    private fun disc(c: Canvas, x: Float, y: Float, r: Float, col: Int) { fill.color = col; c.drawCircle(x, y, r, fill) }
    private fun lit(col: Int, a: Float): Int { val k = cos(Math.toRadians((a + 125f).toDouble())).toFloat(); return if (k > 0) g.mix(col, PAPER, .26f * k) else g.mix(col, INK, -.3f * k) }
    private fun face(c: Canvas, col: Int, vararg q: Float) { val p = g.path; p.rewind(); for (k in q.indices step 2) if (k == 0) p.moveTo(q[0], q[1]) else p.lineTo(q[k], q[k + 1]); p.close(); fill.color = col; c.drawPath(p, fill) }
    /** Toit a quatre pans, le faitage dans le sens de la longueur ; gable : deux pans seulement. */
    private fun roof(c: Canvas, l: Float, t: Float, r: Float, b: Float, col: Int, a: Float, gable: Boolean = false) {
        val w = r - l; val h = b - t; val k = if (gable) 0f else min(w, h) / 2
        if (h > w) { val m = (l + r) / 2; face(c, lit(col, a), r, t, r, b, m, b - k, m, t + k); face(c, lit(col, a + 180f), l, t, l, b, m, b - k, m, t + k)
            if (!gable) { face(c, lit(col, a + 90f), r, b, l, b, m, b - k); face(c, lit(col, a - 90f), l, t, r, t, m, t + k) } }
        else { val m = (t + b) / 2; face(c, lit(col, a + 90f), l, b, r, b, r - k, m, l + k, m); face(c, lit(col, a - 90f), l, t, r, t, r - k, m, l + k, m)
            if (!gable) { face(c, lit(col, a), r, t, r, b, r - k, m); face(c, lit(col, a + 180f), l, t, l, b, l + k, m) } }
    }

    // ================================================================ la ville, de l'eau vers le ciel
    fun world(c: Canvas, s: Sim) {
        waters(c, s, true); ripple(c, s)
        g.drawGrove(c, s)
        val fresh = g.paving(c, s)
        for (k in s.state.highways) if ((g.drag as? GameView.Drag.Way)?.old != k || !g.moved) Cell.ends(k).let { (a, b) -> vault(c, Cell.pos(a), Cell.pos(b), g.wayGrown(k)) }
        canals(c, s, fresh); wakes(c, s); g.basinsOf(c, s)
        for (p in s.state.piers) if ((g.drag as? GameView.Drag.Pier)?.id != p.id || !g.moved) pier(c, s, p)
        for (h in s.state.houses) palace(c, s, h)
        for (b in s.state.shops) place(c, s, b)
        for (k in s.state.cars) boat(c, s, k, under(s, k))
        for (v in s.state.vapos) if ((g.drag as? GameView.Drag.Vapo)?.id != v.boat.id || !g.moved) g.poses[v.boat.id]?.let { vaporetto(c, v, g.x(it), g.y(it), g.turns[v.boat.id] ?: 0f, g.cam.scale * pop(v.boat.id, .4f), under(s, v.boat)) }
        for ((n, d) in s.lagoon!!.spans()) footbridge(c, Cell.pos(n), d)
        for (k in s.state.highways) if ((g.drag as? GameView.Drag.Way)?.old != k || !g.moved) Cell.ends(k).let { (a, b) -> portals(c, Cell.pos(a), Cell.pos(b), g.wayGrown(k)) }
        way(c, s)
        walkers(c, s)
        g.drawBeams(c, s)
        g.drawRings(c); g.drawPins(c, s)
        above(c, s)
    }
    /** Part cachee d'un bateau : 1 sous la voute d'un canal couvert, 0 a l'air libre. */
    fun under(s: Sim, k: Car): Float {
        if (k.stopped || k.i + 1 >= k.way.size || !s.net.fast(k.way[k.i], k.way[k.i + 1])) return 0f
        val p = g.poses[k.id] ?: return 0f
        return g.ease(12f, 26f, min(p.dist(Cell.pos(k.way[k.i])), p.dist(Cell.pos(k.way[k.i + 1]))))
    }
    /** Ce que le geste montre : canal couvert tendu, quartier d'un ponton, vaporetto tenu. Dessine aussi par-dessus la maquette. */
    fun way(c: Canvas, s: Sim) { (g.drag as? GameView.Drag.Way)?.let { d -> if (g.moved) { val a = Cell.pos(d.from); val b = g.wayEnd(s, g.finger)?.let { Cell.pos(it) } ?: g.finger; vault(c, a, b, 1f); portals(c, a, b, 1f) } } }
    fun above(c: Canvas, s: Sim) { reach(c, s); held(c, s) }

    /** Les bras d'eau et la mer, bordes d'un quai de pierre. */
    private fun waters(c: Canvas, s: Sim, rim: Boolean) {
        stroke.strokeCap = Paint.Cap.ROUND
        if (rim) { stroke.color = stone; for (r in s.land.rivers) g.band(c, r.pts, r.width + 7f); stroke.strokeWidth = 7f * g.cam.scale; for (l in s.land.lakes) c.drawPath(g.trace(l, true), stroke) }
        val col = sea; stroke.color = col; for (r in s.land.rivers) g.band(c, r.pts, r.width)
        fill.color = col; for (l in s.land.lakes) c.drawPath(g.trace(l, true), fill)
    }
    /** Rides : de courts traits qui respirent, au large des rives. */
    private var ripples = emptyList<V2>(); private var rippleOf: Sim? = null
    private fun ripple(c: Canvas, s: Sim) {
        if (rippleOf !== s) { rippleOf = s; val w = s.basins!!.cells; val r = kotlin.random.Random(s.state.layout); ripples = w.filter { it + 1 in w && it - 1 in w && it + 64 in w && it - 64 in w && r.nextFloat() < .34f }.map { Cell.pos(it) + V2(r.nextFloat() * 24f - 12f, r.nextFloat() * 24f - 12f) } }
        stroke.strokeWidth = 1.6f * g.cam.scale
        for ((i, p) in ripples.withIndex()) { val a = g.clock * .55f + i * 2.4f; val z = .5f + .5f * sin(a); val q = p + V2(5f * sin(a * .4f), 0f); val w = V2(4f + 7f * z, 0f); stroke.color = g.alpha(PAPER, .08f + .2f * z * (1f - .5f * g.night)); c.drawLine(g.x(q - w), g.y(q - w), g.x(q + w), g.y(q + w), stroke) }
    }

    // ---------------------------------------------------------------- canaux
    private fun canals(c: Canvas, s: Sim, fresh: List<Int>) {
        val now = s.state.roads.toHashSet(); val key = s.net.version * 1000L + fresh.size; val bed = g.asphalt
        if (key != g.asphaltKey) {
            g.asphaltKey = key; bed.rewind(); val skip = fresh.toHashSet()
            for (n in s.net.nodes) {
                val p = Cell.pos(n); val near = s.net.around(n).filter { val e = Cell.key(n, it); e in now && e !in skip }
                fun mid(m: Int) = p + (Cell.pos(m) - p) * .5f
                if (near.size == 1 || near.size > 2) for (m in near) mid(m).let { bed.moveTo(p.x, p.y); bed.lineTo(it.x, it.y) }
                for (i in near.indices) for (j in i + 1 until near.size) { val u = mid(near[i]); val v = mid(near[j]); bed.moveTo(u.x, u.y); bed.quadTo(p.x, p.y, v.x, v.y) }
            }
        }
        // Un troncon neuf s'ouvre depuis son milieu, puis l'eau y entre.
        fun grown(k: Int, w: Float) { val (i, j) = Cell.ends(k); val p = Cell.pos(i); val q = Cell.pos(j); val x = (g.clock - g.laid.getValue(k)) / .26f; val m = (p + q) * .5f; val h = (q - p) * (.5f * min(1f, x * 2f)); g.band(c, listOf(m - h, m + h), w * g.spring(x)) }
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = stone; stroke.strokeWidth = 30f; g.world(c) { c.drawPath(bed, stroke) }; for (k in fresh) grown(k, 30f)
        waters(c, s, false)
        stroke.color = sea; stroke.strokeWidth = 23f; g.world(c) { c.drawPath(bed, stroke) }; for (k in fresh) grown(k, 23f)
    }
    private fun footbridge(c: Canvas, p: V2, d: V2) = at(c, p, deg(d), 1f) {
        rect(c, -19f, -5f, 19f, 9f, 1f, g.alpha(INK, .16f))
        rect(c, -20f, -5.5f, 20f, 5.5f, 1.4f, stone); rect(c, -19f, -3.6f, 19f, 3.6f, 0f, g.mix(g.ground, PAPER, .5f * (1f - g.night) + .1f))
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = g.alpha(stone, .7f); stroke.strokeWidth = 1.1f; for (i in intArrayOf(-3, -2, 2, 3)) c.drawLine(i * 4.6f, -3.6f, i * 4.6f, 3.6f, stroke); stroke.strokeCap = Paint.Cap.ROUND
    }

    // ---------------------------------------------------------------- canal couvert
    /** Une voute sous la ville : son trace en pointilles, et des puits de lumiere. */
    private fun vault(c: Canvas, a: V2, b: V2, k: Float) {
        val l = a.dist(b) * k; if (l < 2f) return; val d = (b - a).unit(); val n = d.perp()
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = g.mix(g.ground, INK, .13f); g.band(c, listOf(a, a + d * l), 25f)
        stroke.color = g.alpha(stone, .9f); var m = 6f
        while (m < l - 4f) { for (q in intArrayOf(-1, 1)) g.band(c, listOf(a + d * m + n * (q * 13f), a + d * min(l, m + 9f) + n * (q * 13f)), 2.6f); m += 17f }
        stroke.strokeCap = Paint.Cap.ROUND
        m = 42f; while (m < l - 30f) { val q = a + d * m; disc(c, g.x(q), g.y(q), 7.4f * g.cam.scale, stone); disc(c, g.x(q), g.y(q), 5f * g.cam.scale, sea); m += 40f }
    }
    private fun portals(c: Canvas, a: V2, b: V2, k: Float) {
        for ((p, d) in listOf(a to (b - a).unit(), a + (b - a) * k to (a - b).unit())) at(c, p, deg(d), 1f) {
            rect(c, -13f, -11.5f, 14f, 11.5f, 8f, sea)
            rect(c, 10f, -19f, 23f, 19f, 2.5f, g.mix(stone, INK, .25f)); rect(c, 11.6f, -17.4f, 21.4f, 17.4f, 1.4f, g.mix(PAPER, g.ground, .35f + .4f * g.night)); rect(c, 9f, -11f, 15.5f, 11f, 2f, INK)
            if (g.tool == 3) { disc(c, -1f, 0f, 9f, g.hueOf(2)); disc(c, -1f, 0f, 4f, PAPER) }
        }
    }

    // ---------------------------------------------------------------- palais et lieux
    /** Un palais, sa porte d'eau, et l'amarrage de ses deux bateaux. */
    private fun palace(c: Canvas, s: Sim, h: House) {
        val z = pop(h.id, .5f); if (z <= 0f) return
        val a = g.face(h); val col = g.townColor(h.color)
        at(c, h.pos, a, z) { rect(c, -4f, -16f, 22f, 16f, 2f, stone); rect(c, -4f, -12.6f, if (s.net.touches(h.cell)) 27f else 19f, 12.6f, 0f, sea) }
        at(c, h.pos, a, z, 4f, 5f) { rect(c, -22f, -18f, -3f, 18f, 1.5f, g.alpha(INK, .2f)) }
        at(c, h.pos, a, z) {
            rect(c, -23.6f, -19.6f, -1.4f, 19.6f, 2.4f, g.ground); roof(c, -22f, -18f, -3f, 18f, col, a)
            for (q in intArrayOf(-1, 1)) { disc(c, -16.5f, q * 9f, 1.9f, g.mix(col, INK, .4f)); disc(c, 20.5f, q * 14.3f, 2.7f, PAPER); disc(c, 20.5f, q * 14.3f, 1.4f, col) }
        }
    }
    /** Un lieu par couleur, ferme par sa darse et son parvis : on sait ou vont les passants. */
    private fun place(c: Canvas, s: Sim, b: Shop) {
        val z = pop(b.id, .55f); if (z <= 0f) return
        val a = deg(b.way); val col = g.townColor(b.color)
        at(c, b.pos, a, 1f) { rect(c, -9f, -29f, 26f, 29f, 3f, stone); rect(c, -5.5f, -25.5f, 26f, 25.5f, 1.5f, sea) }
        s.net.around(b.cell).firstOrNull()?.let { to -> stroke.strokeCap = Paint.Cap.BUTT; stroke.color = sea; g.band(c, listOf(b.pos + b.way * 6f, b.pos, b.pos + (Cell.pos(to) - b.pos).unit() * 27f), 23f); stroke.strokeCap = Paint.Cap.ROUND }
        at(c, b.pos, a, 1f) {
            rect(c, 23.5f, -51f, 99f, 51f, 4f, stone); rect(c, 25.5f, -49f, 97f, 49f, 2.5f, pave)
            for (i in intArrayOf(-3, -1, 1, 3)) disc(c, 23.5f, i * 8.3f, 1.7f, INK)
        }
        val m = b.pos + b.way * 75f
        at(c, m, a, z, 5f, 7f) { fill.color = g.alpha(INK, .17f); c.drawPath(outline(b.color), fill) }
        at(c, m, a, z) { landmark(c, s, b.color, col, a) }
    }
    private val shapes = HashMap<Int, Path>()
    /** Contour au sol de chaque lieu, centre sur le batiment ; l'eau est du cote des x negatifs. */
    private fun outline(k: Int) = shapes.getOrPut(k) { Path().apply { when (k) {
        CHURCH -> { addRoundRect(-22f, -10f, 21f, 10f, 1f, 1f, Path.Direction.CW); addRect(-9f, -27f, 11f, 27f, Path.Direction.CW); addRect(6f, 30f, 20f, 44f, Path.Direction.CW) }
        THEATRE -> addArc(-61f, -41f, 21f, 41f, -90f, 180f)
        else -> addRoundRect(-20f, -44f, 20f, 44f, 2f, 2f, Path.Direction.CW)
    } } }
    private fun landmark(c: Canvas, s: Sim, k: Int, col: Int, a: Float) {
        val dark = g.mix(col, INK, .28f); val pale = g.mix(col, PAPER, .8f)
        when (k) {
            // Marche : une halle sous ses bandes de toile.
            MARKET -> { rect(c, -20f, -44f, 20f, 44f, 2f, dark); for (i in 0..6) { val y = -42f + i * 12f; val q = if (i % 2 == 0) col else pale; disc(c, -17f, y + 6f, 6f, q); rect(c, -17f, y, 17.5f, y + 12f, 0f, q) }
                rect(c, -.8f, -42f, .8f, 42f, 0f, g.alpha(INK, .18f)) }
            // Gare : deux longues nefs de verre, et l'heure sur le quai.
            STATION -> { rect(c, -20f, -44f, 20f, 44f, 2f, dark)
                for (x in floatArrayOf(-18f, .8f)) { rect(c, x, -42f, x + 17.2f, 42f, 0f, col); rect(c, x + 5.6f, -42f, x + 11.6f, 42f, 0f, pale); stroke.color = g.alpha(INK, .22f); stroke.strokeWidth = 1.2f; stroke.strokeCap = Paint.Cap.BUTT; for (i in -3..3) c.drawLine(x, i * 12f, x + 17.2f, i * 12f, stroke) }
                stroke.strokeCap = Paint.Cap.ROUND; disc(c, -19f, 0f, 8f, INK); disc(c, -19f, 0f, 6.2f, PAPER); stroke.color = INK; stroke.strokeWidth = 1.3f
                val t = s.dayPart * 2 * PI.toFloat(); c.drawLine(-19f, 0f, -19f + 4.4f * cos(t), 4.4f * sin(t), stroke); c.drawLine(-19f, 0f, -19f + 2.8f * cos(t / 12), 2.8f * sin(t / 12), stroke) }
            // Eglise : la croix, le dome et le campanile.
            CHURCH -> { rect(c, -23f, -11f, 22f, 11f, 1f, dark); rect(c, -10f, -28f, 12f, 28f, 1f, dark); roof(c, -9f, -27f, 11f, 27f, col, a, true); roof(c, -22f, -10f, 21f, 10f, col, a, true)
                disc(c, 1f, 0f, 14.6f, dark); disc(c, 1f, 0f, 13f, g.mix(col, PAPER, .3f)); disc(c, -.6f, -1.6f, 8.6f, g.mix(col, PAPER, .52f)); disc(c, 1f, 0f, 3.2f, INK); disc(c, 1f, 0f, 1.8f, PAPER)
                rect(c, 5f, 29f, 21f, 45f, 1f, dark); roof(c, 6.4f, 30.4f, 19.6f, 43.6f, g.mix(col, PAPER, .2f), a) }
            // Theatre : des gradins en demi-cercle devant leur scene.
            THEATRE -> { fill.color = dark; box.set(-62f, -42f, 22f, 42f); c.drawArc(box, -90f, 180f, true, fill)
                for ((i, r) in floatArrayOf(40f, 32.5f, 25f, 17.5f).withIndex()) { fill.color = if (i % 2 == 0) col else pale; box.set(-20f - r, -r, -20f + r, r); c.drawArc(box, -90f, 180f, true, fill) }
                stroke.color = g.alpha(INK, .2f); stroke.strokeWidth = 1.2f; for (i in -2..2) { val t = i * .52f; c.drawLine(-20f + 17f * cos(t), 17f * sin(t), -20f + 40f * cos(t), 40f * sin(t), stroke) }
                fill.color = INK; box.set(-30f, -10f, -10f, 10f); c.drawArc(box, -90f, 180f, true, fill) }
            // Jardin : allees, arbres et kiosque.
            else -> { rect(c, -20f, -44f, 20f, 44f, 6f, dark); rect(c, -18.6f, -42.6f, 18.6f, 42.6f, 5f, col); rect(c, -18.6f, -2.6f, 18.6f, 2.6f, 0f, pale); rect(c, -2.6f, -42.6f, 2.6f, 42.6f, 0f, pale)
                val leaf = g.mix(col, INK, .2f); for ((i, q) in TREES.withIndex()) { val r = (5.6f + i % 3) * (1f + .03f * sin(g.clock * 1.3f + i)); disc(c, q.x + 1.6f, q.y + 2f, r, g.alpha(INK, .16f)); disc(c, q.x, q.y, r, leaf); disc(c, q.x - 1.6f, q.y - 1.6f, r * .5f, g.mix(leaf, PAPER, .2f)) }
                disc(c, 0f, 0f, 10.5f, INK); disc(c, 0f, 0f, 9f, PAPER); disc(c, 0f, 0f, 4.4f, col) }
        }
    }

    // ---------------------------------------------------------------- bateaux
    private fun boat(c: Canvas, s: Sim, k: Car, under: Float) {
        val p = g.poses[k.id] ?: return; val col = g.townColor(s.house(k.home)?.color ?: return)
        val z = 1.08f * pop(k.home, .5f); if (z <= 0f) return
        c.save(); c.translate(g.x(p), g.y(p)); c.rotate(Math.toDegrees((g.turns[k.id] ?: 0f).toDouble()).toFloat()); c.scale(z * g.cam.scale, z * g.cam.scale)
        if (under > .5f) { fill.color = g.alpha(INK, .22f); c.drawPath(skiff, fill); c.restore(); return }
        wake(c, k, 12f, 3.2f)
        if (g.night > .5f && !k.stopped) face(c, g.alpha(0xFFF3DDA0.toInt(), .2f), 12f, -1.5f, 32f, -8f, 32f, 8f, 12f, 1.5f)
        fill.color = g.mix(col, INK, .5f); c.drawPath(skiff, fill)
        c.save(); c.scale(.86f, .7f); fill.color = col; c.drawPath(skiff, fill); c.restore()
        rect(c, -7.6f, -2.5f, -2.6f, 2.5f, .8f, PAPER)
        if (k.loaded && g.pinFlies.none { it.car == k.id }) disc(c, 2.6f, 0f, 3.1f, PAPER)
        c.restore()
    }
    private fun wake(c: Canvas, k: Car, l: Float, w: Float) {
        if (k.stopped || k.v < 6f) return
        stroke.strokeWidth = 1.4f; for (i in 0..1) { val z = (g.clock * .8f + k.id * .37f + i * .5f) % 1f; stroke.color = g.alpha(PAPER, .6f * (1f - z)); for (q in intArrayOf(-1, 1)) c.drawLine(-l - 9f * z, q * (w * .6f + 2.6f * z), -l - 4f - 9f * z, q * (w * .8f + 2.6f * z), stroke) }
    }
    /** Coque effilee aux deux bouts. */
    private val skiff = Path().apply { moveTo(-13.4f, 0f); quadTo(-9f, -4.6f, 0f, -4.6f); quadTo(9f, -4.6f, 14.4f, 0f); quadTo(9f, 4.6f, 0f, 4.6f); quadTo(-9f, 4.6f, -13.4f, 0f); close() }
    private val liner = Path().apply { moveTo(-25f, -5f); quadTo(-24f, -7.8f, -19f, -7.8f); lineTo(12f, -7.8f); quadTo(22f, -7f, 27f, 0f); quadTo(22f, 7f, 12f, 7.8f); lineTo(-19f, 7.8f); quadTo(-24f, 7.8f, -25f, 5f); close() }
    /** Vaporetto : un long pont clair ou l'on compte les passants, chacun a sa couleur. */
    private fun vaporetto(c: Canvas, v: Vapo, px: Float, py: Float, a: Float, z: Float, under: Float = 0f) {
        if (z <= 0f) return
        c.save(); c.translate(px, py); c.rotate(Math.toDegrees(a.toDouble()).toFloat()); c.scale(z, z)
        if (under > .5f) { fill.color = g.alpha(INK, .22f); c.drawPath(liner, fill); c.restore(); return }
        wake(c, v.boat, 24f, 6f)
        if (g.night > .5f) face(c, g.alpha(0xFFF3DDA0.toInt(), .2f), 24f, -2f, 52f, -13f, 52f, 13f, 24f, 2f)
        fill.color = INK; c.drawPath(liner, fill); c.save(); c.scale(.93f, .78f); fill.color = PAPER; c.drawPath(liner, fill); c.restore()
        rect(c, 11.5f, -4f, 14.6f, 4f, 1f, INK)
        for (i in 0 until Lagoon.SEATS) { val x = 6f - (i / 2) * 7.2f; val y = if (i % 2 == 0) -2.9f else 2.9f; val k = v.riders.getOrNull(i); if (k == null) disc(c, x, y, 1.1f, g.mix(PAPER, INK, .22f)) else disc(c, x, y, 2.9f, g.mix(g.townColor(k), INK, .12f)) }
        c.restore()
    }

    // ---------------------------------------------------------------- pontons
    private fun pier(c: Canvas, s: Sim, p: Pier) {
        stage(c, p.pos, s.lagoon!!.bank(p.cell) ?: return, pop(p.id, .45f))
        for (i in 0 until min(Lagoon.ROOM, p.waiting.size)) { val q = s.lagoon.deck(p, i); disc(c, g.x(q), g.y(q), 3.3f * g.cam.scale, crowd(p.waiting[i])) }
    }
    private fun stage(c: Canvas, p: V2, d: V2, z: Float) {
        if (z <= 0f) return; val a = deg(d)
        at(c, p, a, z, 3f, 5f) { rect(c, 11f, -22f, 31f, 22f, 2f, g.alpha(INK, .18f)) }
        at(c, p, a, z) {
            rect(c, 27f, -5.5f, 42f, 5.5f, 1f, INK); rect(c, 27f, -3.8f, 42f, 3.8f, 0f, PAPER)
            rect(c, 11f, -23f, 31f, 23f, 2.4f, INK); rect(c, 12.6f, -21.4f, 29.4f, 21.4f, 1.2f, PAPER); for (q in intArrayOf(-1, 1)) { val y = q * 19.4f; rect(c, 12.6f, y - 2f, 29.4f, y + 2f, 0f, g.hueOf(2)); disc(c, 9f, q * 21f, 2.4f, INK) }
        }
    }
    /** Ligne de vaporetto : un pointille leger d'un ponton a l'autre. */
    private var line: List<List<Pier>>? = null; private var dots = FloatArray(0)
    /** Points du pointille, x puis y ; refaits quand la ronde change. */
    fun course(s: Sim): FloatArray {
        val l = s.lagoon!!; l.chart(); if (line === l.loops) return dots; line = l.loops
        dots = l.wakes().flatMap { p -> p.zipWithNext() }.distinctBy { (a, b) -> Cell.key(a, b) }.flatMap { (a, b) -> val p = Cell.pos(min(a, b)); val q = Cell.pos(max(a, b)); val n = if (p.dist(q) > 60f) (p.dist(q) / 13f).toInt() else 3; (0 until n).flatMap { i -> (p + (q - p) * (i / n.toFloat())).let { listOf(it.x, it.y) } } }.toFloatArray()
        return dots
    }
    private fun wakes(c: Canvas, s: Sim) {
        if (course(s).isEmpty()) return
        stroke.strokeCap = Paint.Cap.ROUND; stroke.color = g.alpha(g.mix(INK, PAPER, g.night), .3f); stroke.strokeWidth = 3f; g.world(c) { c.drawPoints(dots, stroke) }
    }
    private fun walkers(c: Canvas, s: Sim) {
        for (w in s.state.walkers) { val p = w.pos; val left = w.long - w.t; val z = min(1f, .3f + w.t * 5f) * if (w.pier < 0) (left * 3f + .1f).coerceIn(0f, 1f) else 1f; val u = g.cam.scale
            val y = g.y(p) - abs(sin(w.t * 8f + w.color)) * 2f * u; disc(c, g.x(p) + u, g.y(p) + 2.4f * u, 3.6f * z * u, g.alpha(INK, .16f)); disc(c, g.x(p), y, 4f * z * u, crowd(w.color)) }
    }

    // ================================================================ gestes
    /** Ponton montre du doigt : son quartier s'allume un instant. */
    private var look = -1; private var lookAt = -9f
    private var zone = 0f; private var zoneOf = -1
    /** Place visee par le ponton tenu. */
    private fun aim(s: Sim): Int? {
        val d = g.drag; if (g.touchY > g.height - g.dock || !g.moved) return null
        val l = s.lagoon ?: return null; val but = (d as? GameView.Drag.Pier)?.let { l.pier(it.id) }
        if (but == null && (d as? GameView.Drag.Item)?.kind != Gift.PONTON) return null
        return l.spot(g.cam.world(g.touchX, g.touchY - g.lift()), SNAP, but)
    }
    /** Quartier desservi a pied : ses carreaux et ses batiments s'allument pendant la pose. */
    private fun reach(c: Canvas, s: Sim) {
        val l = s.lagoon!!; val at = aim(s); val cell = at ?: l.pier(look)?.takeIf { g.clock - lookAt < 2.2f }?.cell
        zone += ((if (cell != null) 1f else 0f) - zone) * min(1f, g.frame * 12f); if (cell != null) zoneOf = cell
        if (zone < .02f || zoneOf < 0) return
        val z = l.zone(zoneOf); val u = g.cam.scale
        for ((k, v) in z.cost) { val p = Cell.pos(k); disc(c, g.x(p), g.y(p), (6.4f - 3.4f * v / Lagoon.REACH) * u * zone, g.alpha(g.ink, .34f * zone)) }
        stroke.strokeWidth = 3.4f * u; stroke.color = g.alpha(g.ink, zone)
        for (h in s.state.houses) if (z.home(h)) c.drawCircle(g.x(h.pos), g.y(h.pos), (28f + 1.6f * sin(g.clock * 7f)) * u, stroke)
        for (b in s.state.shops) if (z.shop(b) != null) c.drawCircle(g.x(b.body), g.y(b.body), (60f + 2f * sin(g.clock * 7f)) * u, stroke)
        if (at != null) l.bank(at)?.let { stage(c, Cell.pos(at), it, 1f) }
    }
    private fun held(c: Canvas, s: Sim) {
        val v = (g.drag as? GameView.Drag.Vapo)?.let { d -> s.state.vapos.firstOrNull { it.boat.id == d.id } } ?: return
        if (g.moved) vaporetto(c, v, g.heldX, g.heldY, 0f, g.cam.scale * g.heldK)
    }
    private fun spotOf(v: Vapo) = g.poses[v.boat.id] ?: V2(-999f, -999f)
    fun deckOf(s: Sim, p: Pier) = p.pos + (s.lagoon!!.bank(p.cell) ?: V2(0f, 0f)) * 21f
    /** Le doigt se pose sur un vaporetto ou un ponton : il le prend. */
    fun down(s: Sim, p: V2): GameView.Drag? {
        val r = max(20f, g.reach() * .55f)
        val v = s.state.vapos.minByOrNull { spotOf(it).dist(p) }?.takeIf { spotOf(it).dist(p) < r }
        val q = s.state.piers.minByOrNull { deckOf(s, it).dist(p) }?.takeIf { deckOf(s, it).dist(p) < r + 4f }
        val boat = v != null && (q == null || spotOf(v).dist(p) < deckOf(s, q).dist(p))
        val from = if (boat) spotOf(v!!) else deckOf(s, q ?: return null)
        g.heldX = g.x(from); g.heldY = g.y(from); g.heldK = 1f; g.heldA = 0f; s.events += Event.Grab(p.x)
        return if (boat) GameView.Drag.Vapo(v!!.boat.id) else GameView.Drag.Pier(q!!.id)
    }
    /** La gomme reprend aussi pontons et vaporetti. */
    fun rub(s: Sim, p: V2): Boolean {
        s.state.vapos.firstOrNull { spotOf(it).dist(p) < 14f }?.let { s.lagoon!!.recall(it); return true }
        s.state.piers.firstOrNull { deckOf(s, it).dist(p) < 16f }?.let { s.lagoon!!.drop(it); fly(g.x(it.pos), g.y(it.pos)); return true }
        return false
    }
    private fun fly(x: Float, y: Float) { g.flies += GameView.Fly(Gift.PONTON, x, y, g.ink, g.clock) }
    /** Ponton le plus proche du materiel tenu. */
    private fun dock(s: Sim, p: V2) = s.state.piers.minByOrNull { deckOf(s, it).dist(p) }?.takeIf { deckOf(s, it).dist(p) < max(70f, g.reach() * 1.6f) }
    /** L'objet tenu se pose ; faux s'il rentre. low : lache sur la reserve. */
    fun up(s: Sim, d: GameView.Drag, p: V2, low: Boolean): Boolean {
        val l = s.lagoon ?: return false
        when (d) {
            is GameView.Drag.Item -> if (d.kind == Gift.PONTON) { val q = l.spot(p, SNAP)?.let { l.add(it) } ?: return false; show(q.id); g.rings += GameView.Ring(q.pos, g.clock, g.hueOf(2), 80f) }
                else { val q = dock(s, p) ?: return false; val v = l.launch(q) ?: return false; g.poses[v.boat.id] = g.cam.world(g.heldX, g.heldY); g.hit(q.id, g.clock, .2f); g.rings += GameView.Ring(q.pos, g.clock, g.hueOf(1), 70f) }
            is GameView.Drag.Pier -> { val q = l.pier(d.id) ?: return true
                if (!g.moved) { show(q.id); g.hit(q.id, g.clock, .2f); g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
                else if (low) { l.drop(q); fly(g.heldX, g.heldY); return false }
                else { val c = l.spot(p, SNAP, q) ?: return false; if (c != q.cell) l.move(q, c); show(q.id) } }
            is GameView.Drag.Vapo -> { val v = s.state.vapos.firstOrNull { it.boat.id == d.id } ?: return true
                if (!g.moved) { s.events += Event.Bell(spotOf(v).x); return true }
                g.poses[d.id] = g.cam.world(g.heldX, g.heldY)
                if (low) { l.recall(v); return false }
                return dock(s, p)?.let { l.move(v, it) } == true }
            else -> Unit
        }
        return true
    }
    private fun show(id: Int) { look = id; lookAt = g.clock }

    // ---------------------------------------------------------------- lecons
    fun hint(s: Sim, chip: (Gift) -> V2?): GameView.Hint? {
        val st = s.state; val l = s.lagoon!!; val up = V2(0f, g.lift())
        fun done(bit: Int) = g.store.tips and bit != 0
        fun mark(bit: Int) { if (!done(bit)) g.store.tips = g.store.tips or bit }
        fun dig(c: Int) = s.basins!!.cells.minByOrNull { Cell.pos(it).dist(Cell.pos(c)) }?.let { GameView.Hint(g.eye(Cell.pos(c)), g.eye(Cell.pos(it))) }
        if (st.highways.isNotEmpty()) mark(VAULT)
        if (st.rounds.isNotEmpty()) mark(BASIN)
        if (st.piers.size > 1) mark(PIER)
        if (st.vapos.isNotEmpty()) mark(VAPO)
        val knot = s.net.nodes.firstOrNull { s.net.crossing(it) && s.roomy(it) }
        return when {
            // Premiers canaux : du palais a l'eau, puis du lieu a l'eau.
            s.roadsFree() > 3 && st.houses.isNotEmpty() && st.houses.none { s.net.touches(it.cell) } -> dig(st.houses[0].cell)
            s.roadsFree() > 3 && st.shops.isNotEmpty() && st.shops.none { s.net.touches(it.cell) } -> dig(st.shops[0].cell)
            // Deux pontons, l'un pres d'un lieu, l'autre pres d'un palais de sa couleur ; puis le bateau.
            !done(PIER) && l.piersFree() > 0 -> chip(Gift.PONTON)?.let { from -> best(s)?.let { GameView.Hint(from, g.eye(Cell.pos(it)) + up, Gift.PONTON) } }
            !done(VAPO) && l.vaposFree() > 0 && st.piers.size > 1 -> chip(Gift.VAPORETTO)?.let { GameView.Hint(it, g.eye(st.piers[0].pos) + up, Gift.VAPORETTO) }
            !done(VAULT) && s.highwaysFree() > 0 && g.tool != 3 -> chip(Gift.AUTOROUTE)?.let { GameView.Hint(it, null) }
            !done(BASIN) && s.roundsFree() > 0 && knot != null -> chip(Gift.ROND)?.let { GameView.Hint(it, g.eye(Cell.pos(knot)) + up, Gift.ROND) }
            else -> null
        }
    }
    private var bestKey = -1; private var bestAt: Int? = null
    private fun best(s: Sim): Int? {
        val key = s.net.version * 1024 + s.state.piers.size * 64 + s.state.houses.size; if (key != bestKey) { bestKey = key; bestAt = s.lagoon!!.advise() }; return bestAt
    }
    companion object {
        /** Lieux, par rang de couleur. */
        const val MARKET = 0; const val STATION = 1; const val CHURCH = 2; const val GARDEN = 3; const val THEATRE = 4
        private const val SNAP = 74f
        private const val VAULT = 8192; private const val BASIN = 16384; private const val PIER = 32768; private const val VAPO = 65536
        private val TREES = listOf(V2(-12f, -34f), V2(10f, -36f), V2(-10f, -18f), V2(12f, -20f), V2(-12f, 16f), V2(11f, 19f), V2(-11f, 34f), V2(12f, 35f), V2(0f, -28f), V2(1f, 27f))
    }
}
