package com.demalet.minitransport

import android.graphics.*
import com.demalet.minitransport.core.*
import com.demalet.minitransport.GameView.Companion.ALERT
import kotlin.math.*

/** En pause, la carte rougit la ou ca coince : rues bouchees, trains qui partent pleins en laissant du monde a quai. */
internal class Blush(private val g: GameView) {
    /** Une gare en volume ne se laisse pas recouvrir : au-dessus de la maquette, le halo s'arrete a son pied. */
    private class Spot(val pts: List<V2>, val heat: Float, val inner: List<V2> = pts)
    private var k = 0f; private var readAt = -9f; private var of: Sim? = null
    private var low = emptyList<Spot>(); private var high = emptyList<Spot>()
    private var since = -9f; private var laidAt = -9f; private var laid = 0; private var seat = false to 0f
    /** La phrase des premieres pauses est a l'ecran. */
    var talking = false; private set

    fun tick(s: Sim) {
        val on = !g.demo && (g.speed == 0 && s.state.phase == Phase.PLAY || g.peek)
        if (!on) since = g.clock
        k += ((if (on) 1f else 0f) - k) * min(1f, g.frame * 6f); if (k < .01f) { k = 0f; if (!on) return }
        if (of !== s) { idle = emptyList(); idleOf = -1L }
        if (of !== s || on && g.clock - readAt > .3f) { of = s; readAt = g.clock; read(s) }
    }
    /** Rues qu'aucun trajet n'emprunte : elles palissent en pause, ce qui se reprend se voit. */
    private var idle = emptyList<List<V2>>(); private var idleOf = -1L
    private fun unused(s: Sim) {
        val q = s.state; val key = s.net.version * 65536L + q.houses.size * 64 + q.shops.size; if (key == idleOf) return; idleOf = key
        val used = HashSet<Int>()
        for (h in q.houses) for (b in q.shops) if (h.color == b.color || h.color == CAB) for (w in listOf(s.net.path(h.cell, b.cell), s.net.path(b.cell, h.cell))) w?.zipWithNext { x, y -> used += Cell.key(x, y) }
        for (k in q.cars) k.way.zipWithNext { x, y -> used += Cell.key(x, y) }
        idle = q.roads.filter { it !in used }.map { Cell.ends(it).let { (a, b) -> listOf(Cell.pos(a), Cell.pos(b)) } }
    }
    private fun read(s: Sim) {
        if (s.state.road) unused(s)
        if (s.state.road) {
            val (sky, ground) = s.strain.streets().entries.partition { Cell.ends(it.key).let { (a, b) -> s.net.fast(a, b) } }
            low = ground.map { (e, x) -> Cell.ends(e).let { (a, b) -> Spot(listOf(Cell.pos(a), Cell.pos(b)), x) } }.sortedBy { it.heat }
            high = sky.filter { it.key in s.state.highways }.map { (e, x) -> Spot(g.flown(s, e).pts, x) }
        } else low = s.state.network.flatMap { l -> l.tracks.indices.mapNotNull { i -> s.strain.rail(l, i).let { if (it > .15f) Spot(l.tracks[i].pts, it, l.tracks[i].let { t -> val m = min(27f, t.length * .4f); (0..16).map { j -> t.at(lerp(m, t.length - m, j / 16f)) } }) else null } } }.sortedBy { it.heat }
    }
    /** Un halo sous la rue ou les voies, a deux couronnes. */
    fun halo(c: Canvas, s: Sim) { val w = if (s.state.road) 2 * Streets.WIDE else GameView.LINE_W; paint(c, low, w + 34f, .2f); paint(c, low, w + 19f, .42f) }
    /** La chaussee elle-meme se teinte, sous les voitures. */
    fun ground(c: Canvas) { fade(c); paint(c, low, 2 * Streets.WIDE, .62f) }
    private fun fade(c: Canvas) {
        if (k <= 0f || idle.isEmpty() || g.mute || g.peek || g.sim?.state?.road != true) return
        val z = c.saveLayerAlpha(0f, 0f, g.width.toFloat(), g.height.toFloat(), ((if (g.depth > .5f) 95 else 150) * k).toInt()); val pen = g.stroke; pen.strokeCap = Paint.Cap.ROUND; pen.color = g.ground
        for (l in idle) g.band(c, l, 2 * Streets.WIDE + 1f); c.restoreToCount(z)
    }
    fun sky(c: Canvas) = paint(c, high, 23f, .6f)
    /** Par-dessus la maquette. */
    fun above(c: Canvas, s: Sim) { val w = if (s.state.road) 2 * Streets.WIDE else GameView.LINE_W; if (s.state.road) fade(c); paint(c, low, w + 26f, .24f, true); paint(c, low, w + 7f, .5f, true); paint(c, high, 23f, .5f) }
    private fun paint(c: Canvas, l: List<Spot>, w: Float, most: Float, inner: Boolean = false) {
        if (k <= 0f || l.isEmpty() || g.mute) return; val s = of ?: return
        // Une seule couche : deux troncons qui se touchent ne se foncent pas l'un l'autre.
        val z = c.saveLayerAlpha(0f, 0f, g.width.toFloat(), g.height.toFloat(), (255 * k * most * (.93f + .07f * sin(g.clock * 3f))).toInt()); val pen = g.stroke; pen.strokeCap = Paint.Cap.ROUND
        for (e in l) { pen.color = g.mix(AMBER, ALERT, g.ease(.2f, .75f, e.heat)); g.loft(c, s, if (inner) e.inner else e.pts, w * (.72f + .28f * e.heat)) }
        c.restoreToCount(z)
    }
    /** La premiere fois, une phrase le dit, pres du pire endroit. */
    fun word(c: Canvas, s: Sim) {
        talking = false
        if (k <= 0f || g.demo || g.store.tips and SEEN != 0 || g.drag != null || g.peek || g.halted) return
        val top = (low + high).maxByOrNull { it.heat }?.takeIf { it.heat > .35f } ?: return; val a = g.clock - since; if (a > 6f) { g.store.tips = g.store.tips or SEEN; return }
        val z = g.ease(.5f, .8f, a) * (1f - g.ease(5.6f, 6f, a)); if (z <= 0f) return; talking = true
        val p = top.pts[top.pts.size / 2]; val t = g.text; val dp = g.dp; t.textSize = 13.5f * dp; t.textAlign = Paint.Align.CENTER
        val words = listOf("En pause, la carte montre où ça coince", if (s.state.road) "En rouge, les voitures n'avancent plus" else "En rouge, les trains partent pleins")
        val w = words.maxOf { t.measureText(it) } / 2 + 14 * dp; val h = 50 * dp
        // Jamais sur l'endroit dont elle parle : elle prend la place des conseils, et l'endroit se cercle.
        if (laidAt != since || laid != g.width) { laidAt = since; laid = g.width; seat = g.coach.seat(s, 2 * w, h) }
        g.coach.halo(c, p, z)
        val x = seat.second; val y = g.coach.place(h, seat.first) + h
        g.fill.color = g.alpha(g.ink, z); c.drawRoundRect(x - w, y - h, x + w, y, 10 * dp, 10 * dp, g.fill); t.color = g.alpha(g.ground, z); words.forEachIndexed { i, l -> c.drawText(l, x, y - h + (20 + 18 * i) * dp, t) }
    }
    companion object { const val SEEN = 268435456; private const val AMBER = 0xFFD98A3C.toInt() }
}
