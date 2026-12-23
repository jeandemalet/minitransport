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
    private val ways = java.util.IdentityHashMap<Wire, Way>(); private var knots = -1
    private val gauge = HashMap<Int, FloatArray>()
    private val spin = HashMap<Int, Float>()
    private val pastille = floatArrayOf(1f, 0f)
    private class Scrap(val pts: List<V2>, val flux: Flux, val t0: Float)
    private val scraps = ArrayList<Scrap>()
    /** Trace d'une ligne et ses passages au-dessus de l'eau. */
    class Way(val pts: List<V2>, val track: Track, val wet: List<List<V2>>, val off: Float)

    fun start() { flux = Flux.POWER; cutting = false; last = null; born.clear(); laid.clear(); twins.clear(); phase.clear(); ways.clear(); apart.clear(); air.fill(0f); reach = null; tip = null; flash = null; gauge.clear(); spin.clear(); scraps.clear(); knots = -1 }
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

    /** Ecart d'une ligne a l'axe de ses deux noeuds : nul seule, cote a cote quand l'autre reseau la double. */
    private val apart = HashMap<Int, Float>()
    private fun pair(w: Wire) = min(w.a, w.b) * 100_000 + max(w.a, w.b)
    fun way(s: Sim, w: Wire): Way {
        // En maquette, les pylones demandent plus de place, et rien n'est refait pendant le glissement.
        val solid = g.depth > .5f; val k = (apart[pair(w)] ?: 0f).let { if (solid) (if (it > 0f) 1f else 0f) else (it * 10).roundToInt() / 10f }
        val off = k * (if (solid) 14f else 6.5f) * (if (w.flux == Flux.POWER) 1f else -1f) * (if (w.a < w.b) 1f else -1f)
        ways[w]?.let { if (it.off == off) return it }
        val t = lane(s.grid!!.line(w), off, 26f); val wet = ArrayList<List<V2>>(); var run = ArrayList<V2>()
        if (w.flux == Flux.WATER) { for (v in t.samples(5f)) if (s.land.water(v, 5f)) run += v else { if (run.size > 1) wet += run; run = ArrayList() }; if (run.size > 1) wet += run }
        return Way(t.pts, t, wet, off).also { ways[w] = it }
    }

    fun on(s: Sim, e: Event, now: Float, t: Float) {
        val grid = s.grid ?: return
        when (e) {
            is Event.NewNode -> { born[e.id] = t; grid.state.nodes.firstOrNull { it.id == e.id }?.let { n -> val c = if (n.kind.client) 0 else hueOf(n.kind); g.rings += GameView.Ring(n.pos, t + .05f, c, 60f); g.rings += GameView.Ring(n.pos, t + Conductor.GRID, c, 90f) } }
            is Event.Wired -> { grid.wire(e.a, e.b, e.flux)?.let { laid[it] = now }; for (id in intArrayOf(e.a, e.b)) { g.hit(id, now, .18f); g.rings += GameView.Ring(grid.node(id).pos, now, hue(e.flux), 40f) }; g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
            is Event.Unwired -> g.buzz(HapticFeedbackConstants.CONFIRM)
            is Event.Reset -> { g.store.tips = g.store.tips or 65536; g.buzz(HapticFeedbackConstants.CONFIRM) }
            is Event.Doubled -> g.buzz(HapticFeedbackConstants.CONFIRM)
            is Event.Tripped -> { if (e.bolt) { flash = V2(e.x, e.y); flashAt = t }; g.buzz(HapticFeedbackConstants.LONG_PRESS); for (i in 0..1) g.rings += GameView.Ring(V2(e.x, e.y), t + i * Conductor.GRID, ALERT, 80f) }
            else -> Unit
        }
    }

    /** Animations d'une image, que le plan soit visible ou non. */
    private var ticked = -1f
    fun tick(s: Sim) {
        if (ticked == g.clock) return; ticked = g.clock
        val grid = s.grid!!
        val run = if (g.speed == 0 && !g.isDemo) 0f else g.frame * if (g.speed == 2) 2.2f else 1f
        val ws = grid.state.wires
        if (knots != ws.size) { knots = ws.size; val now = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Wire, Boolean>()).apply { addAll(ws) }; for (m in listOf(ways, laid, twins, phase)) m.keys.retainAll(now); reach = null }
        for (w in ws) if (w.flux == Flux.WATER) { val two = grid.wire(w.a, w.b, Flux.POWER) != null; val k = pair(w); val was = apart[k]; if (two || was != null) { val v = (was ?: if (g.clock - g.opened < .2f) 1f else 0f) + (if (two) 1f else -1f) * g.frame * 5f; if (v <= 0f && !two) apart.remove(k) else apart[k] = min(1f, v) } }
        for (w in ws) if (w.flux == Flux.POWER && pair(w) in apart && grid.wire(w.a, w.b, Flux.WATER) == null) { val v = apart.getValue(pair(w)) - g.frame * 5f; if (v <= 0f) apart.remove(pair(w)) else apart[pair(w)] = v }
        for (i in air.indices) air[i] += ((if (grid.state.weather?.ordinal == i) 1f else 0f) - air[i]) * min(1f, g.frame * 1.6f)
        for (w in ws) phase[w] = (phase[w] ?: 0f) + w.flow * run * (if (w.flux == Flux.POWER) 17f else 11f) / (if (w.twin) 1.8f else 1f)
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
        for (w in grid.state.wires) if (w.off > 0f) broken(c, s, w)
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
        for (w in s.grid!!.state.wires) if (w.off > 0f) broken(c, s, w)
        for (n in s.grid!!.state.nodes) wants(c, s, n, u, 12f)
    }
    /** Cercle couche sur la carte : il suit l'inclinaison de la maquette. */
    private fun circle(c: Canvas, p: V2, r: Float, w: Float) { g.stroke.strokeWidth = w * g.cam.scale; c.drawPath(g.trace((0 until 60).map { p + V2(cos(it * .10472f), sin(it * .10472f)) * r }, true), g.stroke) }

    /** Ligne sautee : une pastille a toucher, et le temps qu'il lui reste. */
    private fun broken(c: Canvas, s: Sim, w: Wire) {
        val u = g.cam.scale; val p = mid(s, w); val x = g.x(p); val y = g.y(p); val r = 17f * u * (1f + .08f * g.beat())
        g.fill.color = g.ground; c.drawCircle(x, y, r + 4f * u, g.fill); g.fill.color = ALERT; c.drawCircle(x, y, r, g.fill); Picto.draw(c, Sign.AGAIN, x, y, r * 1.35f, PAPER)
        g.stroke.color = ALERT; g.stroke.strokeWidth = 3f * u; arc(c, x, y, r + 5f * u, -90f, 360f * (w.off / Grid.OFF).coerceIn(0f, 1f))
    }
    private fun mid(s: Sim, w: Wire) = way(s, w).track.let { it.at(it.length / 2) }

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
        if (w.off > 0f) { g.stroke.color = g.mix(col, g.ground, .72f); g.band(c, pts, wide); return }
        if (w.heat > .02f) { g.stroke.color = g.alpha(ALERT, (.25f + .75f * w.heat) * (.75f + .25f * g.beat())); g.band(c, pts, wide + 3f + 6f * w.heat) }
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
            // Un quartier qui a grandi : un noyau, puis un noyau plus gros.
            if (n.level > 1) { g.shape(k, x, y, r * (if (n.level == 2) .36f else .62f)); g.fill.color = g.ink; c.drawPath(g.path, g.fill) }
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
    /** Part de carte a montrer : tout ouvrage pose reste a l'ecran. */
    fun span(s: Sim): Float { var r = s.reveal(); for (n in s.grid!!.state.nodes) r = max(r, max((abs(n.x - s.land.center.x) - 5f) / 800f, (abs(n.y - s.land.center.y) + 25f) / 420f)); return min(r, 1.15f) }
    fun sign(k: Knot) = when (k) { Knot.PLANT -> Sign.PLANT; Knot.SOLAR -> Sign.SOLAR; Knot.WIND -> Sign.WIND; Knot.PUMP -> Sign.DROP; Knot.BATTERY -> Sign.BATTERY; Knot.TOWER -> Sign.TOWER; else -> Sign.HOME }

    /** Ce qui manque a un abonne, au-dessus de lui : un eclair, une goutte. */
    fun wants(c: Canvas, s: Sim, n: Node, u: Float, up: Float = 0f) {
        if (g.clock - bornAt(n.id) < .6f || g.isDemo) return
        val miss = Flux.entries.filter { n.kind.needs(it) > 0f && level(n, it) < .96f }; if (miss.isEmpty()) return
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
            for (n in open(s, a)) { g.stroke.color = g.alpha(col, .5f + .3f * g.beat()); circle(c, n.pos, 40f, 4f) }
            val v = g.finger - a.pos; val to = if (v.len > Grid.REACH) a.pos + v.unit() * Grid.REACH else g.finger
            val aim = grid.state.nodes.firstOrNull { it.id == g.over && it !== a && it in open(s, a) }
            val p = rounded(if (aim != null) Grid.path(a.pos, aim.pos, grid.bend(a, aim, flux)) else Grid.path(a.pos, to, abs(v.x) < abs(v.y)), false, 26f)
            for (n in open(s, a) + a) pips(c, grid, n)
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
    private var reach: Set<Node>? = null; private var reachKey: Any? = null
    /** Noeuds que la ligne tenue peut rejoindre. */
    private fun open(s: Sim, a: Node): Set<Node> { val grid = s.grid!!; val key = listOf(a.id, flux, grid.state.wires.size, grid.state.nodes.size); if (key != reachKey || reach == null) { reachKey = key; reach = grid.state.nodes.filter { grid.refusal(a, it, flux, s.state.bridges) == null }.toSet() }; return reach!! }
    /** Branchements d'un noeud, pleins ou libres, sous lui. */
    private fun pips(c: Canvas, grid: Grid, n: Node) { val u = g.cam.scale; val m = grid.room(n); val k = grid.ports(n, flux); val y = g.y(n.pos) + 52f * u
        for (i in 0 until m) { val x = g.x(n.pos) + (i - (m - 1) / 2f) * 13f * u; g.fill.color = g.ground; c.drawCircle(x, y, 6.4f * u, g.fill); g.fill.color = if (i < k) hue(flux) else g.alpha(g.ink, .22f); c.drawCircle(x, y, 4.4f * u, g.fill) } }
    /** Une pompe se pose au bord de l'eau : les rives s'allument. */
    private fun shores(c: Canvas, s: Sim) { g.stroke.color = g.alpha(hue(Flux.WATER), .35f + .25f * g.beat()); for (l in s.land.lakes) { g.stroke.strokeWidth = 8f * g.cam.scale; c.drawPath(g.trace(l, true), g.stroke) }; for (r in s.land.rivers) for (e in intArrayOf(-1, 1)) { val t = Track(r.pts); val p = t.samples(14f); val l = t.length / (p.size - 1); g.band(c, p.mapIndexed { i, v -> v + t.dir(i * l).perp() * (e * (r.width / 2 + 4f)) }, 8f) } }
    private fun aim(s: Sim, p: V2) = s.grid!!.state.wires.filter { !it.twin }.map { it to way(s, it).track.dist(p) }.minByOrNull { it.second }?.takeIf { it.second < g.reach() }?.first

    // ================================================================ temps qu'il fait
    private val air = FloatArray(Weather.entries.size); private val drops = FloatArray(4 * 64); private var flash: V2? = null; private var flashAt = -9f
    fun sign(w: Weather) = when (w) { Weather.CANICULE -> Sign.SUN; Weather.FROID -> Sign.SNOW; Weather.GRISAILLE -> Sign.CLOUD; Weather.ORAGE -> Sign.STORM }
    fun hue(w: Weather) = when (w) { Weather.CANICULE -> g.hueOf(2); Weather.FROID -> g.hueOf(1); Weather.GRISAILLE -> g.mix(g.ground, g.ink, .55f); Weather.ORAGE -> ALERT }
    /** Part du jour prise par les nuages, pour la lumiere de la maquette. */
    val gloom get() = max(air[Weather.GRISAILLE.ordinal], air[Weather.ORAGE.ordinal])
    private val dice = FloatArray(64 * 6).also { a -> val r = java.util.Random(5); for (i in a.indices) a[i] = r.nextFloat() }
    private fun seed(i: Int, k: Int) = dice[i * 6 + k]
    /** Pluie, neige, nuages ou chaleur par-dessus la carte ; quelques traits en un seul appel. */
    fun sky(c: Canvas, s: Sim) {
        val w = g.width.toFloat(); val h = g.height.toFloat(); val dp = g.dp; val t = g.clock
        val rain = air[Weather.ORAGE.ordinal]; val snow = air[Weather.FROID.ordinal]; val heat = air[Weather.CANICULE.ordinal]; val grey = gloom
        if (grey > .01f) for (i in 0..4) {
            // Ombres de nuages qui passent.
            val r = (70f + 50f * seed(i, 3)) * dp; val x = ((seed(i, 1) * 1.6f + t * (.012f + .008f * seed(i, 2))) % 1.6f - .3f) * w; val y = (.1f + .8f * seed(i, 4)) * h
            g.fill.color = g.alpha(if (g.night > .5f) 0xFF000000.toInt() else 0xFF45505E.toInt(), .07f * grey); g.path.rewind()
            for (k in -2..2) g.path.addCircle(x + k * r * .62f, y - (2 - abs(k)) * r * .16f, r * (.62f - .1f * abs(k)), android.graphics.Path.Direction.CW); c.drawPath(g.path, g.fill)
        }
        if (heat > .01f) { val k = .1f * heat * (1f + .25f * sin(t * .9f)); g.fill.shader = warm ?: android.graphics.LinearGradient(0f, 0f, 0f, h * .7f, 0xFFE8923A.toInt(), 0x00E8923A, android.graphics.Shader.TileMode.CLAMP).also { warm = it }; g.fill.color = g.alpha(-1, k * 2f); c.drawRect(0f, 0f, w, h * .7f, g.fill); g.fill.shader = null }
        if (rain > .01f || snow > .01f) {
            val wet = rain > snow; val n = 64
            for (i in 0 until n) {
                val v = if (wet) 1.25f + .5f * seed(i, 2) else .07f + .05f * seed(i, 2); val y = ((seed(i, 1) + t * v) % 1f) * (h + 40 * dp) - 20 * dp
                val x = if (wet) ((seed(i, 5) + 1f - y / h * .12f) % 1f) * w else (seed(i, 5) + .02f * sin(t * .8f + i)) * w; val l = (if (wet) 17f + 9f * seed(i, 3) else .1f) * dp
                drops[i * 4] = x; drops[i * 4 + 1] = y; drops[i * 4 + 2] = x - l * .16f; drops[i * 4 + 3] = y + l
            }
            g.stroke.strokeCap = Paint.Cap.ROUND; g.stroke.strokeWidth = (if (wet) 1.3f else 4f) * dp; g.stroke.color = g.alpha(if (g.night > .5f || g.depth > .5f && !wet) PAPER else g.mix(g.hueOf(1), g.ground, .3f), (if (wet) .34f else .5f) * max(rain, snow)); c.drawLines(drops, g.stroke)
        }
        // Eclair : un trait brise du ciel a la ligne, et l'ecran qui blanchit.
        val a = t - flashAt; val p = flash ?: return; if (a < 0f) return; if (a > .4f) { flash = null; return }
        val z = 1f - a / .4f; c.drawColor(g.alpha(PAPER, .45f * z * z)); val x = g.x(p); val y = g.y(p); g.path.rewind(); g.path.moveTo(x + 46 * dp, -10f)
        for (i in 1..6) g.path.lineTo(x + (46f * (1f - i / 6f) + (if (i == 6) 0f else if (i % 2 == 0) 16f else -16f)) * dp, y * i / 6f)
        g.stroke.color = g.alpha(g.hueOf(2), z); g.stroke.strokeWidth = 9 * dp * z; c.drawPath(g.path, g.stroke); g.stroke.color = g.alpha(PAPER, z); g.stroke.strokeWidth = 4 * dp * z; c.drawPath(g.path, g.stroke)
    }
    private var warm: android.graphics.Shader? = null

    // ================================================================ barre du bas
    /** Pastilles des deux reseaux, longueur de ligne, ponts ; au-dessus, les ouvrages a poser. */
    fun legend(c: Canvas, s: Sim) {
        val st = s.grid!!.state; val dp = g.dp
        // Le temps du jour, sous le cadran.
        st.weather?.let { val z = air[it.ordinal]; Picto.draw(c, sign(it), g.side + 18 * dp, 73 * dp, 24 * dp * z * (1f + .06f * g.beat()), hue(it)) }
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
            if (it.kind == null) { asked = true; val f = Flux.entries[it.line - NET]; if (f == flux) cutting = !cutting else { flux = f; cutting = false }; g.lineTap[f.ordinal] = g.clock; s.events += Event.Tap(f.ordinal * 2 + if (cutting) 0 else 2); g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
            else if (it.kind == Gift.DOUBLE && s.grid!!.twinsFree() > 0 || it.kind.knot in st.spare) { g.drag = GameView.Drag.Item(it.kind); g.heldX = it.x; g.heldY = it.y; g.heldK = 1f; g.heldA = 0f; s.events += Event.Grab(WORLD_W / 2) }
            return
        }
        s.grid!!.state.wires.filter { it.off > 0f }.minByOrNull { mid(s, it).dist(g.finger) }?.takeIf { mid(s, it).dist(g.finger) < max(26f, g.reach()) }?.let { s.reset(it); g.drag = GameView.Drag.Hud; return }
        if (idle) { g.drag = GameView.Drag.Pan; return }
        if (erase || cutting) { g.drag = GameView.Drag.Dig; move(s, g.finger); return }
        val n = near(s, g.finger)
        if (n == null) { g.drag = GameView.Drag.Pan; return }
        pick(guess(s, n))
        g.drag = GameView.Drag.Wire(n.id); g.over = n.id; g.hit(n.id, g.clock, .12f); s.events += Event.Grab(n.x); g.buzz(HapticFeedbackConstants.CLOCK_TICK)
    }
    /** Le joueur vient de choisir un reseau a la pastille : le prochain trait le respecte. */
    private var asked = false
    /** Le reseau que ce noeud peut transmettre, ou celui qui lui manque pour tourner : le geste passe seul du courant a l'eau. */
    private fun guess(s: Sim, n: Node): Flux {
        val grid = s.grid!!; val both = Flux.entries.filter { n.kind.takes(it) }; if (both.size == 1) return both[0]; if (asked) return flux
        val free = both.filter { grid.ports(n, it) < grid.room(n) }; if (free.size == 1) return free[0]
        val power = grid.reached(Flux.POWER); val water = grid.reached(Flux.WATER)
        return when (n.kind) {
            Knot.PLANT -> if (n.id in power && n.id !in water && water.isNotEmpty()) Flux.WATER else Flux.POWER
            Knot.PUMP -> if (n.id !in power && power.isNotEmpty()) Flux.POWER else Flux.WATER
            else -> if ((n.id in power) != (n.id in water)) (if (n.id in power) Flux.POWER else Flux.WATER) else flux
        }
    }
    /** Refaire le meme trait pose l'autre reseau ; un trait sans source prend celui que l'un des deux bouts peut donner. */
    private fun settle(s: Sim, a: Node, n: Node, f: Flux): Flux {
        if (asked) return f; val grid = s.grid!!; val o = if (f == Flux.POWER) Flux.WATER else Flux.POWER
        if (grid.refusal(a, n, o, s.state.bridges) != null) return f
        val has = grid.reached(o); if ((a.id in has) == (n.id in has)) return f
        return if (grid.wire(a.id, n.id, f) != null || !a.kind.takes(f) || !n.kind.takes(f) || grid.reached(f).let { a.id !in it && n.id !in it }) o else f
    }
    private fun pick(f: Flux) { if (f != flux) { flux = f; g.lineTap[f.ordinal] = g.clock } }
    private fun cut(s: Sim, w: Wire) { scraps += Scrap(way(s, w).pts, w.flux, g.clock); s.unwire(w) }
    fun move(s: Sim, p: V2) {
        val grid = s.grid!!; val d = g.drag
        if (d == GameView.Drag.Dig) { grid.state.wires.map { it to way(s, it).track.dist(p) }.minByOrNull { it.second }?.takeIf { it.second < max(12f, g.reach() * .45f) }?.let { cut(s, it.first) }; return }
        if (d !is GameView.Drag.Wire) return
        val n = near(s, p); val id = n?.id ?: -1
        if (n != null && id != g.over && id != d.from) {
            pick(settle(s, grid.node(d.from), n, flux))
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
                if (at != null) { g.store.tips = g.store.tips or if (d.kind == Gift.DOUBLE) DOUBLED else BUILT; s.events += Event.Placed(at.x); g.buzz(HapticFeedbackConstants.CONFIRM) }
                else { g.flies += GameView.Fly(d.kind, g.heldX, g.heldY, g.ink, g.clock); s.events += Event.Back }
            }
            // Lache sur un noeud refuse : on dit ce qui manque.
            is GameView.Drag.Wire -> { if (g.over >= 0 && g.over != d.from) s.wire(d.from, g.over, flux); asked = false }
            else -> Unit
        }
    }

    /** Main fantome : le courant, puis l'eau, puis poser un ouvrage. */
    fun hint(s: Sim): GameView.Hint? { if (g.clock - tipAt > .25f || g.clock < tipAt) { tipAt = g.clock; tip = think(s) }; return tip }
    private var tip: GameView.Hint? = null; private var tipAt = -1f
    private fun think(s: Sim): GameView.Hint? {
        val st = s.grid!!.state; val grid = s.grid!!
        // Une ligne sautee se touche.
        st.wires.firstOrNull { it.off > 0f }?.let { if (g.store.tips and 65536 == 0) return GameView.Hint(g.eye(mid(s, it)), null) }
        // Lecon des deux reseaux : le courant au quartier, puis a la pompe ; l'eau au quartier, puis a la centrale.
        val pump = st.nodes.firstOrNull { it.kind == Knot.PUMP }; val plant = st.nodes.firstOrNull { it.kind == Knot.PLANT }; val home = st.nodes.first { it.kind.client }
        fun fed(f: Flux) = grid.reached(f)
        if (pump != null && plant != null && st.nodes.count { !it.kind.client } == 2 && s.state.day < 1) for ((f, goal, src) in listOf(Triple(Flux.POWER, home, plant), Triple(Flux.POWER, pump, plant), Triple(Flux.WATER, home, pump), Triple(Flux.WATER, plant, pump))) {
            val on = fed(f); if (goal.id in on) continue
            val (a, b) = st.nodes.filter { it.id in on || it === src }.flatMap { a -> (listOf(goal) + st.nodes.filter { it.id !in on && it.kind.client }).map { a to it } }.filter { (a, b) -> a !== b && grid.refusal(a, b, f, s.state.bridges) == null }.minByOrNull { (a, b) -> a.pos.dist(b.pos) + b.pos.dist(goal.pos) } ?: continue
            // Mauvaise pastille : la main la touche d'abord.
            if (cutting || settle(s, a, b, guess(s, a)) != f) return g.items.firstOrNull { it.kind == null && it.line == NET + f.ordinal }?.let { GameView.Hint(V2(it.x, it.y), null) }
            return GameView.Hint(g.eye(a.pos), g.eye(b.pos))
        }
        // Une ligne qui chauffe se double.
        if (g.store.tips and DOUBLED == 0 && grid.twinsFree() > 0) st.wires.filter { !it.twin && it.heat > .25f }.maxByOrNull { it.heat }?.let { w -> g.chip(Gift.DOUBLE)?.let { return GameView.Hint(V2(it.x, it.y), g.eye(mid(s, w)), Gift.DOUBLE) } }
        // Le premier ouvrage pose, la main ne revient plus.
        if (g.store.tips and BUILT != 0) return null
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
        /** Lecons apprises : poser un ouvrage, doubler une ligne. */
        const val BUILT = 262144
        const val DOUBLED = 524288
        val KNOTS = listOf(Gift.CENTRALE, Gift.SOLAIRE, Gift.EOLIENNE, Gift.POMPE, Gift.BATTERIE, Gift.RESERVOIR)
    }
}
