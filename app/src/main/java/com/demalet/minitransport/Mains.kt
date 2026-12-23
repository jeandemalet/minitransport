package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.GameView.Companion.ALERT
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.GameView.Companion.PAPER
import com.demalet.minitransport.core.*
import kotlin.math.*

/** Dessin et gestes du jeu de l'eau et de l'electricite, au nom de la vue. */
internal class Mains(private val g: GameView) {
    /** Reseau que le doigt trace ; cutting : le doigt coupe. */
    var flux = Flux.POWER; private set
    var cutting = false; private set
    /** Dernier troncon pose par ce geste : revenir en arriere l'enleve. */
    private var last: Pair<Int, Int>? = null
    private val born = HashMap<Int, Float>()
    private val laid = java.util.IdentityHashMap<Wire, Float>()
    private val twins = java.util.IdentityHashMap<Wire, Float>()
    private val phase = java.util.IdentityHashMap<Wire, Float>()
    private val ways = HashMap<Triple<Int, Int, Flux>, Way>(); private var knots = -1
    private val gauge = HashMap<Int, FloatArray>()
    private val spin = HashMap<Int, Float>()
    private val pastille = floatArrayOf(1f, 0f)
    private class Scrap(val pts: List<V2>, val flux: Flux, val t0: Float)
    private val scraps = ArrayList<Scrap>()
    /** Trace d'une ligne et ses passages au-dessus de l'eau. */
    class Way(val pts: List<V2>, val track: Track, val wet: List<List<V2>>)

    fun start() { flux = Flux.POWER; cutting = false; last = null; born.clear(); laid.clear(); twins.clear(); phase.clear(); ways.clear(); gauge.clear(); spin.clear(); scraps.clear(); knots = -1 }
    fun hue(f: Flux) = g.hueOf(if (f == Flux.POWER) 2 else 1)
    fun hueOf(k: Knot) = hue(if (k.takes(Flux.WATER)) Flux.WATER else Flux.POWER)
    private fun bornAt(id: Int) = born.getOrPut(id) { if (g.clock - g.opened < .1f) -9f else g.clock }
    private fun age(m: java.util.IdentityHashMap<Wire, Float>, w: Wire) = g.clock - m.getOrPut(w) { if (g.clock - g.opened < .1f) -9f else g.clock }
    /** Apparition d'un noeud, rebonds compris. */
    fun size(n: Node): Float { val b = bornAt(n.id); if (g.clock < b) return 0f; var z = g.spring((g.clock - b) / .5f); for (h in g.hits) if (h.station == n.id) z *= 1f + h.amp * g.bounce(g.clock - h.t0); return z }
    /** Avancee de la pose d'une ligne, de 0 a 1. */
    fun laying(w: Wire) = g.ease(0f, .32f, age(laid, w))
    /** Avancee du courant ou de l'eau dans la ligne, en unites de carte. */
    fun drift(w: Wire) = phase[w] ?: 0f
    fun turning(n: Node) = spin[n.id] ?: 0f
    /** Part servie, adoucie : la jauge glisse au lieu de sauter. */
    fun level(n: Node, f: Flux) = gauge[n.id]?.get(f.ordinal) ?: 1f

    fun way(s: Sim, w: Wire): Way {
        val grid = s.grid!!; if (knots != grid.state.wires.size) { knots = grid.state.wires.size; ways.clear() }
        return ways.getOrPut(Triple(w.a, w.b, w.flux)) { val a = grid.node(w.a).pos; val b = grid.node(w.b).pos
            var p = Grid.path(a, b, w.flux)
            // Un cable et un tuyau tout droits entre les deux memes noeuds : cote a cote.
            if (p.size == 2 && grid.wire(w.a, w.b, if (w.flux == Flux.POWER) Flux.WATER else Flux.POWER) != null) { val d = (if (w.a < w.b) b - a else a - b).unit().perp() * (if (w.flux == Flux.POWER) 7f else -7f); p = p.map { it + d } }
            route(s, p, w.flux) }
    }
    private fun route(s: Sim, p: List<V2>, f: Flux): Way {
        val q = rounded(p, false, 26f); val t = Track(q); val wet = ArrayList<List<V2>>(); var run = ArrayList<V2>()
        if (f == Flux.WATER) { for (v in t.samples(5f)) if (s.land.water(v, 5f)) run += v else { if (run.size > 1) wet += run; run = ArrayList() }; if (run.size > 1) wet += run }
        return Way(q, t, wet)
    }

    fun on(s: Sim, e: Event, now: Float, t: Float) {
        val grid = s.grid ?: return
        when (e) {
            is Event.NewNode -> { born[e.id] = t; grid.state.nodes.firstOrNull { it.id == e.id }?.let { n -> val c = if (n.kind.client) 0 else hueOf(n.kind); g.rings += GameView.Ring(n.pos, t + .05f, c, 60f); g.rings += GameView.Ring(n.pos, t + Conductor.GRID, c, 90f) } }
            is Event.Wired -> { grid.wire(e.a, e.b, e.flux)?.let { laid[it] = now }; for (id in intArrayOf(e.a, e.b)) { g.hit(id, now, .18f); g.rings += GameView.Ring(grid.node(id).pos, now, hue(e.flux), 40f) }; g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
            is Event.Unwired -> g.buzz(HapticFeedbackConstants.CONFIRM)
            is Event.Doubled -> g.buzz(HapticFeedbackConstants.CONFIRM)
            else -> Unit
        }
    }

    /** Animations d'une image, que le plan soit visible ou non. */
    private var ticked = -1f
    fun tick(s: Sim) {
        if (ticked == g.clock) return; ticked = g.clock
        val grid = s.grid!!
        val run = if (g.speed == 0 && !g.isDemo) 0f else g.frame * if (g.speed == 2) 2.2f else 1f
        for (w in grid.state.wires) phase[w] = (phase[w] ?: 0f) + w.flow * run * (if (w.flux == Flux.POWER) 17f else 11f) / (if (w.twin) 1.8f else 1f)
        for (n in grid.state.nodes) {
            val a = gauge.getOrPut(n.id) { n.served.copyOf() }; for (i in 0..1) a[i] += (n.served[i] - a[i]) * min(1f, g.frame * 6f)
            if (n.kind == Knot.WIND) spin[n.id] = (spin[n.id] ?: 0f) + run * grid.supply(n, s.state.time, s.state.let { it.time / Sim.DAY % 1f }) * .32f
        }
        for (f in Flux.entries) pastille[f.ordinal] += ((if (f == flux) 1f else 0f) - pastille[f.ordinal]) * min(1f, g.frame * 16f)
        scraps.removeAll { g.clock - it.t0 > .3f }
    }

    fun world(c: Canvas, s: Sim) {
        val grid = s.grid!!; tick(s); val u = g.cam.scale
        g.stroke.strokeCap = Paint.Cap.ROUND
        for (f in listOf(Flux.WATER, Flux.POWER)) for (w in grid.state.wires) if (w.flux == f) wire(c, s, w)
        for (x in scraps) { val z = 1f - (g.clock - x.t0) / .3f; g.stroke.color = hue(x.flux); g.band(c, x.pts, (if (x.flux == Flux.POWER) 7f else 10f) * z * z) }
        drag(c, s)
        g.drawRings(c)
        for (n in grid.state.nodes) node(c, n)
        for (n in grid.state.nodes) wants(c, s, n, u)
    }

    /** Au-dessus de la maquette : geste en cours, alertes, manques. */
    fun above(c: Canvas, s: Sim) {
        val u = g.cam.scale; drag(c, s)
        for (n in s.grid!!.state.nodes) { if (n.lack > 0f) { g.stroke.color = ALERT; g.stroke.strokeWidth = 5f * u; val k = max(2, (44 * n.lack).toInt()); val o = (0..k).map { val a = -PI.toFloat() / 2 + 6.283f * n.lack * it / k; n.pos + V2(cos(a), sin(a)).rot(g.cam.angle) * (39f * (1f + .05f * g.beat())) }; c.drawPath(g.trace(o, false), g.stroke) } }
        for (n in s.grid!!.state.nodes) wants(c, s, n, u, 12f)
    }
    /** Cercle couche sur la carte : il suit l'inclinaison de la maquette. */
    private fun circle(c: Canvas, p: V2, r: Float, w: Float) { g.stroke.strokeWidth = w * g.cam.scale; c.drawPath(g.trace((0 until 60).map { p + V2(cos(it * .10472f), sin(it * .10472f)) * r }, true), g.stroke) }

    private fun part(t: Track, a: Float, b: Float): List<V2> { val n = max(2, ((b - a) / 6f).toInt()); return (0..n).map { t.at(a + (b - a) * it / n) } }
    private fun wire(c: Canvas, s: Sim, w: Wire) {
        val v = way(s, w); val k = laying(w); if (k <= 0f) return
        val u = g.cam.scale; val power = w.flux == Flux.POWER; val col = hue(w.flux); val live = abs(w.flow) > .05f
        val two = if (w.twin) g.spring(age(twins, w) / .4f) else 0f
        val wide = (if (power) 7f else 10f) * (1f + .75f * two); val pts = if (k < 1f) part(v.track, 0f, v.track.length * k) else v.pts
        // Pont : le tuyau franchit l'eau sur un tablier clair.
        if (k >= 1f) for (p in v.wet) { g.stroke.strokeCap = Paint.Cap.BUTT; g.stroke.color = g.ground; g.band(c, p, wide + 15f); g.stroke.color = g.mix(g.ground, g.ink, .22f); g.band(c, p, wide + 9f); g.stroke.color = g.ground; g.band(c, p, wide + 5f); g.stroke.strokeCap = Paint.Cap.ROUND }
        g.stroke.color = g.ground; g.band(c, pts, wide + 5f)
        // Ligne pleine a ras bord : elle rougit et bat.
        val full = abs(w.flow) > w.cap - .08f
        if (full) { g.stroke.color = g.alpha(ALERT, .55f + .35f * g.beat()); g.band(c, pts, wide + 5f) }
        g.stroke.color = if (live) col else g.mix(col, g.ground, .5f); g.band(c, pts, wide)
        if (two > .02f) { g.stroke.color = g.mix(col, INK, .28f); g.band(c, pts, 1.8f * two) }
        if (!live || k < 1f) return
        // Le debit se lit d'un coup d'oeil : des points qui filent, plus vite quand il en passe plus.
        val gap = if (power) 24f else 30f; val l = v.track.length; var m = drift(w).mod(gap); g.fill.color = PAPER
        while (m < l) { if (m > 20f && m < l - 20f) { val p = v.track.at(m); val x = g.x(p); val y = g.y(p); val r = (if (power) 2.1f else 2.9f) * u
            if (two > .5f) { val d = v.track.dir(m).perp() * (wide * .27f); val a = g.cam.turn(d); c.drawCircle(x + a.x * u, y + a.y * u, r * .85f, g.fill); c.drawCircle(x - a.x * u, y - a.y * u, r * .85f, g.fill) } else c.drawCircle(x, y, r, g.fill) }; m += gap }
    }

    private fun arc(c: Canvas, x: Float, y: Float, r: Float, a: Float, sweep: Float) = c.drawArc(x - r, y - r, x + r, y + r, a, sweep, false, g.stroke)
    private fun node(c: Canvas, n: Node) {
        val z = size(n); if (z <= 0f) return
        val u = g.cam.scale * z * (1f + .14f * (g.glow[n.id] ?: 0f)); val x = g.x(n.pos); val y = g.y(n.pos)
        if (n.kind.client) {
            // Abonne : une forme claire dans deux demi-jauges, le courant a gauche, l'eau a droite.
            g.fill.color = g.ground; c.drawCircle(x, y, 33f * u, g.fill)
            g.stroke.strokeCap = Paint.Cap.BUTT
            for (f in Flux.entries) {
                val side = if (f == Flux.POWER) 97f else -83f; val v = level(n, f).coerceIn(0f, 1f); val col = hue(f)
                g.stroke.strokeWidth = 5f * u; g.stroke.color = g.mix(g.ground, col, .26f); arc(c, x, y, 28f * u, side, 166f)
                // Les deux jauges se remplissent du bas vers le haut.
                if (v > .01f) { g.stroke.color = col; if (f == Flux.POWER) arc(c, x, y, 28f * u, 97f, 166f * v) else arc(c, x, y, 28f * u, 83f, -166f * v) }
            }
            g.stroke.strokeCap = Paint.Cap.ROUND
            val k = when (n.kind) { Knot.FACTORY -> Place.CARRE; Knot.FARM -> Place.TRIANGLE; else -> Place.ROND }; val r = (if (n.kind == Knot.HOUSE) 14f else 17f) * u
            val on = min(level(n, Flux.POWER), level(n, Flux.WATER))
            g.shape(k, x, y, r); g.fill.color = g.mix(g.ground, g.mix(PAPER, LINE_COLORS[2], .3f * g.night), .25f + .75f * on); c.drawPath(g.path, g.fill)
            g.stroke.color = g.ink; g.stroke.strokeWidth = 3.4f * u; c.drawPath(g.path, g.stroke)
            if (n.lack > 0f) { val o = 38f * u * (1f + .05f * g.beat()); g.stroke.strokeWidth = 5f * u; g.stroke.color = g.alpha(ALERT, .2f); c.drawCircle(x, y, o, g.stroke); g.stroke.color = ALERT; arc(c, x, y, o, -90f, 360f * n.lack.coerceIn(0f, 1f)) }
            return
        }
        // Ouvrage : disque plein, cercle de sa production ; une reserve montre son niveau.
        val col = hueOf(n.kind); val r = 25f * u
        g.fill.color = g.ground; c.drawCircle(x, y, r + 7f * u, g.fill)
        g.fill.color = g.ink; c.drawCircle(x, y, r, g.fill)
        if (n.kind.store) { val h = n.stock / Grid.STOCK; if (h > .01f) { c.save(); c.clipRect(x - r, y + r - 2 * r * h, x + r, y + r); g.fill.color = g.mix(col, INK, .18f); c.drawCircle(x, y, r, g.fill); c.restore() } }
        if (n.kind == Knot.WIND) {
            g.fill.color = g.ground; c.save(); c.translate(x, y); c.rotate(Math.toDegrees(turning(n).toDouble()).toFloat())
            for (i in 0..2) { c.rotate(120f); g.path.rewind(); g.path.moveTo(-2.6f * u, 0f); g.path.quadTo(-4f * u, -8f * u, -.6f * u, -17f * u); g.path.lineTo(1f * u, -17f * u); g.path.lineTo(1.6f * u, 0f); g.path.close(); c.drawPath(g.path, g.fill) }
            c.restore(); c.drawCircle(x, y, 3.6f * u, g.fill)
        } else Picto.draw(c, sign(n.kind), x, y, 31f * u, g.ground)
        g.stroke.strokeCap = Paint.Cap.BUTT; g.stroke.strokeWidth = 4.6f * u; g.stroke.color = g.mix(g.ground, col, .3f); c.drawCircle(x, y, r + 3.4f * u, g.stroke)
        val give = if (n.kind.store) abs(n.output) / n.kind.give else n.output / n.kind.give
        g.stroke.color = col; if (give > .01f) arc(c, x, y, r + 3.4f * u, -90f, 360f * give.coerceIn(0f, 1f)); g.stroke.strokeCap = Paint.Cap.ROUND
    }
    fun sign(k: Knot) = when (k) { Knot.PLANT -> Sign.PLANT; Knot.SOLAR -> Sign.SOLAR; Knot.WIND -> Sign.WIND; Knot.PUMP -> Sign.DROP; Knot.BATTERY -> Sign.BATTERY; Knot.TOWER -> Sign.TOWER; else -> Sign.HOME }

    /** Ce qui manque a un abonne, au-dessus de lui : un eclair, une goutte. */
    fun wants(c: Canvas, s: Sim, n: Node, u: Float, up: Float = 0f) {
        if (!n.kind.client || g.clock - bornAt(n.id) < .6f || g.isDemo) return
        val miss = Flux.entries.filter { level(n, it) < .96f }; if (miss.isEmpty()) return
        val hop = 3f * g.beat() * u
        miss.forEachIndexed { i, f -> val x = g.x(n.pos) + (i - (miss.size - 1) / 2f) * 27f * u; val y = g.y(n.pos) - (49f + up) * u - hop
            g.fill.color = g.ground; c.drawCircle(x, y, 14.5f * u, g.fill); g.fill.color = hue(f); c.drawCircle(x, y, 12f * u, g.fill); Picto.draw(c, if (f == Flux.POWER) Sign.BOLT else Sign.DROP, x, y, 17f * u, PAPER) }
    }

    /** Ligne tenue au doigt, et ouvrage tenu au-dessus de la carte. */
    fun drag(c: Canvas, s: Sim) {
        val grid = s.grid!!; val u = g.cam.scale
        for (n in grid.state.nodes) g.glow[n.id] = (g.glow[n.id] ?: 0f).let { it + ((if (n.id == g.over && g.drag is GameView.Drag.Wire) 1f else 0f) - it) * min(1f, g.frame * 18f) }
        val d = g.drag
        if (d is GameView.Drag.Wire) {
            val a = grid.state.nodes.firstOrNull { it.id == d.from } ?: return; val col = hue(flux)
            // Portee de la ligne, et noeuds qu'elle peut atteindre.
            g.stroke.color = g.alpha(col, .3f); circle(c, a.pos, Grid.REACH, 2.5f)
            for (n in grid.state.nodes) if (grid.refusal(a, n, flux, s.state.bridges) == null) { g.stroke.color = g.alpha(col, .5f + .3f * g.beat()); circle(c, n.pos, 40f, 4f) }
            val v = g.finger - a.pos; val to = if (v.len > Grid.REACH) a.pos + v.unit() * Grid.REACH else g.finger
            val p = rounded(Grid.path(a.pos, to, flux), false, 26f)
            g.stroke.color = g.ground; g.band(c, p, 14f); g.stroke.color = col; g.band(c, p, if (flux == Flux.POWER) 7f else 10f)
            g.fill.color = col; c.drawCircle(g.x(to), g.y(to), 9f * u, g.fill)
        }
        val k = (d as? GameView.Drag.Item)?.kind ?: return; if (g.touchY > g.height - g.dock) return
        val p = g.cam.world(g.heldX, g.heldY)
        if (k == Gift.DOUBLE) { aim(s, p)?.let { g.stroke.color = g.alpha(g.ink, .5f); g.band(c, way(s, it).pts, 22f); g.stroke.color = hue(it.flux); g.band(c, way(s, it).pts, 13f) }; return }
        val knot = k.knot ?: return; val ok = grid.fits(knot, p); val col = if (ok) hueOf(knot) else ALERT
        if (knot == Knot.PUMP && !ok) shores(c, s)
        g.fill.color = g.alpha(col, .22f); c.drawCircle(g.x(p), g.y(p), 32f * u, g.fill)
        g.stroke.color = g.alpha(col, .3f); if (ok) circle(c, p, Grid.REACH, 2.5f)
        g.stroke.color = col; circle(c, p, 32f, 4f)
    }
    /** Une pompe se pose au bord de l'eau : les rives s'allument. */
    private fun shores(c: Canvas, s: Sim) { g.stroke.color = g.alpha(hue(Flux.WATER), .35f + .25f * g.beat()); for (l in s.land.lakes) { g.stroke.strokeWidth = 8f * g.cam.scale; c.drawPath(g.trace(l, true), g.stroke) }; for (r in s.land.rivers) for (e in intArrayOf(-1, 1)) { val t = Track(r.pts); val p = t.samples(14f); val l = t.length / (p.size - 1); g.band(c, p.mapIndexed { i, v -> v + t.dir(i * l).perp() * (e * (r.width / 2 + 4f)) }, 8f) } }
    private fun aim(s: Sim, p: V2) = s.grid!!.state.wires.filter { !it.twin }.map { it to way(s, it).track.dist(p) }.minByOrNull { it.second }?.takeIf { it.second < g.reach() }?.first

    // ================================================================ barre du bas
    /** Pastilles des deux reseaux, longueur de ligne, ponts ; au-dessus, les ouvrages a poser. */
    fun legend(c: Canvas, s: Sim) {
        val st = s.grid!!.state; val dp = g.dp
        val base = listOfNotNull(Gift.LIGNES, Gift.PONT.takeIf { s.land.lakes.isNotEmpty() || s.land.rivers.isNotEmpty() })
        val tools = KNOTS.filter { k -> st.spare.any { it == k.knot } } + listOfNotNull(Gift.DOUBLE.takeIf { s.grid!!.twinsFree() > 0 })
        val cell = 62 * dp; val wide = g.width - 24 * dp
        val y0 = g.height - 32 * dp
        val out = ArrayList<GameView.Item>()
        fun x(key: Int, goal: Float) = (g.itemX[key]?.let { if (abs(goal - it) > g.width / 3f) goal else it + (goal - it) * min(1f, g.frame * 12f) } ?: goal).also { g.itemX[key] = it }
        val row = 2 * 50 * dp + 14 * dp + base.size * cell; val all = row + tools.size * cell
        val one = !g.upright; val fit = min(1f, wide / if (one) all else max(row, tools.size * cell))
        var px = g.width / 2f - (if (one) all else row) * fit / 2
        for (f in Flux.entries) { out += GameView.Item(null, NET + f.ordinal, x(NET + f.ordinal, px + 25 * dp * fit), y0); px += 50 * dp * fit }
        px += 14 * dp * fit
        for (k in base) { out += GameView.Item(k, 0, x(100 + k.ordinal, px + cell * fit / 2), y0); px += cell * fit }
        if (!one) px = g.width / 2f - tools.size * cell * fit / 2
        for (k in tools) { out += GameView.Item(k, 0, x(100 + k.ordinal, px + cell * fit / 2), if (one) y0 else y0 - 50 * dp); px += cell * fit }
        g.items = out
        for (it in out) {
            if (it.kind == null) {
                val f = Flux.entries[it.line - NET]; val q = pastille[f.ordinal]; val col = if (cutting && f == flux) ALERT else hue(f)
                val z = (16.5f + 3f * q) * dp * fit * (1f + .2f * g.bounce(g.clock - g.lineTap[f.ordinal]))
                g.fill.color = g.mix(col, g.ground, .45f * (1 - q)); c.drawCircle(it.x, it.y, z, g.fill)
                Picto.draw(c, if (cutting && f == flux) Sign.CLOSE else if (f == Flux.POWER) Sign.BOLT else Sign.DROP, it.x, it.y, z * 1.3f, PAPER)
                if (q > .02f) { g.stroke.color = g.alpha(g.ink, q); g.stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, z + 3.4f * dp, g.stroke) }
                continue
            }
            val n = when (it.kind) { Gift.LIGNES -> s.grid!!.spansFree(); Gift.PONT -> s.state.bridges - s.grid!!.bridgesUsed(); Gift.DOUBLE -> s.grid!!.twinsFree(); else -> st.spare.count { k -> k == it.kind.knot } }
            val b = it.kind.ordinal; if (g.stock[b] != n) { if (g.stock[b] >= 0) g.stockAt[b] = g.clock; g.stock[b] = n }
            val z = 1f + .16f * g.bounce(g.clock - g.gifted) + .14f * g.bounce(g.clock - g.stockAt[b])
            // Un ouvrage qui attend d'etre pose respire.
            val wait = if (it.kind.knot != null) .05f * g.beat() else 0f
            Picto.draw(c, sign(it.kind), it.x - 6 * dp, it.y, 30 * dp * fit * (z + wait), if (it.kind.knot != null) hueOf(it.kind.knot!!).let { h -> g.mix(h, g.ink, .15f) } else if (n > 0) g.ink else g.mix(g.ground, g.ink, .25f))
            if (n > 0 && !s.state.free) { g.text.textAlign = Paint.Align.LEFT; g.text.textSize = 14 * dp * (1f + .4f * g.bounce(g.clock - g.stockAt[b])); g.text.color = g.ink; c.drawText(n.toString(), it.x + 12 * dp, it.y + 5 * dp, g.text) }
        }
    }

    // ================================================================ gestes
    private fun near(s: Sim, p: V2, r: Float = g.reach() * 1.15f) = s.grid!!.state.nodes.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < max(r, 34f) }
    fun down(s: Sim, px: Float, py: Float, erase: Boolean, idle: Boolean) {
        val st = s.grid!!.state; val dp = g.dp; last = null
        g.items.firstOrNull { abs(px - it.x) < 24 * dp && abs(py - it.y) < 25 * dp }?.let {
            g.drag = GameView.Drag.Hud
            if (it.kind == null) { val f = Flux.entries[it.line - NET]; if (f == flux) cutting = !cutting else { flux = f; cutting = false }; g.lineTap[f.ordinal] = g.clock; s.events += Event.Tap(f.ordinal * 2 + if (cutting) 0 else 2); g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
            else if (it.kind == Gift.DOUBLE && s.grid!!.twinsFree() > 0 || it.kind.knot in st.spare) { g.drag = GameView.Drag.Item(it.kind); g.heldX = it.x; g.heldY = it.y; g.heldK = 1f; g.heldA = 0f; s.events += Event.Grab(WORLD_W / 2) }
            return
        }
        if (idle) { g.drag = GameView.Drag.Pan; return }
        if (erase || cutting) { g.drag = GameView.Drag.Dig; move(s, g.finger); return }
        val n = near(s, g.finger)
        if (n == null) { g.drag = GameView.Drag.Pan; return }
        // Une source impose son reseau ; un abonne garde celui de la pastille.
        if (!n.kind.takes(flux)) flux = if (flux == Flux.POWER) Flux.WATER else Flux.POWER
        g.drag = GameView.Drag.Wire(n.id); g.over = n.id; g.hit(n.id, g.clock, .12f); s.events += Event.Grab(n.x); g.buzz(HapticFeedbackConstants.CLOCK_TICK)
    }
    private fun cut(s: Sim, w: Wire) { scraps += Scrap(way(s, w).pts, w.flux, g.clock); s.unwire(w) }
    fun move(s: Sim, p: V2) {
        val grid = s.grid!!; val d = g.drag
        if (d == GameView.Drag.Dig) { grid.state.wires.map { it to way(s, it).track.dist(p) }.minByOrNull { it.second }?.takeIf { it.second < max(12f, g.reach() * .45f) }?.let { cut(s, it.first) }; return }
        if (d !is GameView.Drag.Wire) return
        val n = near(s, p); val id = n?.id ?: -1
        if (n != null && id != g.over && id != d.from) {
            val was = last
            if (was != null && was.first == id && was.second == d.from) { grid.wire(was.first, was.second, flux)?.let { cut(s, it) }; last = null; g.drag = GameView.Drag.Wire(id) }
            else if (grid.wire(d.from, id, flux) != null) { g.drag = GameView.Drag.Wire(id); last = null }
            else if (grid.refusal(grid.node(d.from), n, flux, s.state.bridges) == null && s.wire(d.from, id, flux)) { last = d.from to id; g.drag = GameView.Drag.Wire(id) }
        }
        g.over = id
    }
    fun up(s: Sim, px: Float, py: Float) {
        val grid = s.grid!!; val p = g.cam.world(px, py - g.lift())
        when (val d = g.drag) {
            is GameView.Drag.Item -> {
                val at = if (d.kind == Gift.DOUBLE) aim(s, p)?.let { w -> if (s.twin(w)) { twins[w] = g.clock; p } else null } else if (py > g.height - g.dock) null else d.kind.knot?.let { s.build(it, p)?.pos }
                if (at != null) { s.events += Event.Placed(at.x); g.buzz(HapticFeedbackConstants.CONFIRM) }
                else { g.flies += GameView.Fly(d.kind, g.heldX, g.heldY, g.ink, g.clock); s.events += Event.Back }
            }
            // Lache sur un noeud refuse : on dit ce qui manque.
            is GameView.Drag.Wire -> if (g.over >= 0 && g.over != d.from) s.wire(d.from, g.over, flux)
            else -> Unit
        }
    }

    /** Main fantome : le courant, puis l'eau, puis poser un ouvrage. */
    fun hint(s: Sim): GameView.Hint? {
        val st = s.grid!!.state; val grid = s.grid!!
        for (f in Flux.entries) if (st.wires.none { it.flux == f }) { val a = st.nodes.firstOrNull { !it.kind.client && it.kind.takes(f) } ?: continue
            val b = st.nodes.filter { it.kind.client && grid.refusal(a, it, f, s.state.bridges) == null }.minByOrNull { it.pos.dist(a.pos) } ?: continue; return GameView.Hint(g.eye(a.pos), g.eye(b.pos)) }
        val k = st.spare.firstOrNull() ?: return null; val gift = KNOTS.first { it.knot == k }; val chip = g.chip(gift) ?: return null
        val at = spotFor(s, k) ?: return null
        return GameView.Hint(V2(chip.x, chip.y), g.eye(at), gift)
    }
    private var spotKey: Any? = null; private var spot: V2? = null
    private fun spotFor(s: Sim, k: Knot): V2? {
        val st = s.grid!!.state; val key = listOf(k, st.nodes.size); if (key == spotKey) return spot
        spotKey = key; val f = if (k.takes(Flux.WATER)) Flux.WATER else Flux.POWER
        val by = st.nodes.filter { it.kind.client }.sortedBy { it.served[f.ordinal] }
        spot = by.asSequence().flatMap { n -> (0 until 96).asSequence().map { n.pos + V2(1f, 0f).rot(it * .7f) * (96f + it * 2.6f) } }.firstOrNull { s.grid!!.fits(k, it) }
        return spot
    }

    companion object {
        /** Numero des pastilles de reseau dans la barre. */
        const val NET = 900
        val KNOTS = listOf(Gift.CENTRALE, Gift.SOLAIRE, Gift.EOLIENNE, Gift.POMPE, Gift.BATTERIE, Gift.RESERVOIR)
    }
}
