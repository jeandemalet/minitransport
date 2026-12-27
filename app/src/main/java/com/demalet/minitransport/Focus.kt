package com.demalet.minitransport

import android.graphics.Canvas
import com.demalet.minitransport.core.*
import kotlin.math.*

/** Toucher un batiment ou une maison : ses trajets s'allument, d'autant plus larges qu'ils servent a plus de maisons, et celles qui ne menent nulle part clignotent. */
internal class Focus(private val g: GameView) {
    private var shop = -1; private var home = -1; private var at = -99f; private var of: Sim? = null; private var key = 0L
    private var ways = emptyList<Track>(); private var edges = emptyList<Pair<List<V2>, Int>>(); private var tied = emptyList<V2>(); private var loose = emptyList<V2>(); private var hue = 0

    /** Vrai si le doigt a touche une maison ou un batiment. */
    fun tap(s: Sim, p: V2): Boolean {
        val cell = g.rootAt(s, p); val b = s.state.shops.firstOrNull { it.cell == cell }?.id ?: -1; val h = if (b >= 0) -1 else s.state.houses.firstOrNull { it.cell == cell }?.id ?: -1
        if (b < 0 && h < 0 || of === s && b == shop && h == home && g.clock - at < LAST - .4f) { if (g.clock - at < LAST - .4f) at = g.clock - LAST + .4f; return b >= 0 || h >= 0 }
        from = -1; of = s; shop = b; home = h; at = g.clock; key = -1; return true
    }
    /** Les trajets d'un batiment, sans condition : c'est lui qui vient de perdre la ville. */
    fun show(s: Sim, id: Int) { from = -1; of = s; shop = id; home = -1; at = g.clock; key = -1 }
    // ---------------------------------------------------------------- rails : ou va la foule d'une station
    private var from = -1; private var lost = emptyList<Place>(); private var legs = emptyList<Triple<List<V2>, Int, Int>>(); private var stops = emptyList<Int>(); private var ends = emptyList<Int>()
    /** Une station montre sa foule : les autres voies s'effacent. */
    val crowd get() = from >= 0 && g.clock - at < LAST - .4f && of === g.sim
    /** Toucher une station : les voies que prendront ses voyageurs, d'autant plus larges qu'ils sont nombreux. */
    fun stop(s: Sim, id: Int): Boolean {
        if (crowd && id == from) { hush(); return true }
        if (s.station(id).waiting.isEmpty()) return false
        g.store.tips = g.store.tips or GameView.CROWD; of = s; shop = -1; home = -1; from = id; at = g.clock; key = -1; return true
    }
    fun hush() { if (g.clock - at < LAST - .4f) at = g.clock - LAST + .4f }
    private fun crowd(s: Sim) {
        val here = s.station(from); val sum = LinkedHashMap<Triple<Int, Int, Int>, Triple<List<V2>, Int, Int>>(); val out = ArrayList<Track>(); val none = ArrayList<Place>(); val on = LinkedHashSet<Int>(); val last = LinkedHashSet<Int>()
        for ((k, n) in here.waiting.groupingBy { it }.eachCount()) { val trip = s.trip(from, k); if (trip == null) { none += k; continue }
            val pts = ArrayList<V2>()
            for (l in trip) { val t = s.course(l)?.samples(6f) ?: continue; val e = Triple(l.line.id, min(l.a, l.b), max(l.a, l.b)); sum[e] = Triple(t, l.line.id, (sum[e]?.third ?: 0) + n); pts += t; on += l.b }
            last += trip.last().b; if (pts.size > 1) out += Track(pts) }
        ways = out; legs = sum.values.sortedBy { it.third }; lost = none; stops = on.toList(); ends = last.toList()
    }
    private fun paint(c: Canvas, s: Sim, a: Float) {
        val now = (g.clock * 2).toLong(); if (now != key) { key = now; crowd(s) }
        val z = g.ease(0f, .22f, a) * (1f - g.ease(LAST - .4f, LAST, a)); if (z <= 0f) return
        val here = s.station(from); val pen = g.stroke; pen.strokeCap = android.graphics.Paint.Cap.ROUND
        val layer = c.saveLayerAlpha(0f, 0f, g.width.toFloat(), g.height.toFloat(), (255 * z).toInt())
        for (q in 0..1) for ((l, id, n) in legs) { pen.color = if (q == 0) g.ground else g.hueOf(id); g.loft(c, s, l, (if (flies(id)) 3.5f else GameView.LINE_W) + min(n, 10) * .7f + if (q == 0) 5f else 0f) }
        g.fill.color = GameView.PAPER; ways.forEachIndexed { i, t -> for (j in 0..1) { val p = t.at(t.length * ((a * 150f / t.length + i * .19f + j * .5f) % 1f)); val h = high(s, p, legs.map { it.first }); c.drawCircle(g.cam.sx(p, h), g.cam.sy(p, h), 2.9f * g.cam.scale, g.fill) } }
        for (i in stops) g.drawStation(c, s.station(i))
        g.drawStation(c, here); pen.strokeWidth = 2.4f * g.dp; val r = (36f + 2f * sin(a * 6f)) * g.cam.scale
        pen.color = if (lost.isEmpty()) g.ink else GameView.ALERT; c.drawCircle(g.x(here.pos), g.y(here.pos), r, pen)
        pen.color = g.ink; for (i in ends) s.station(i).pos.let { c.drawCircle(g.x(it), g.y(it), 34f * g.cam.scale, pen) }
        // Les formes que rien ne dessert battent en rouge au-dessus de la station.
        lost.forEachIndexed { i, k -> g.glyph(c, k, g.x(here.pos) + (i - (lost.size - 1) / 2f) * 22f * g.cam.scale, g.y(here.pos) - 52f * g.cam.scale, (8f + 1.2f * sin(a * 9f)) * g.cam.scale, GameView.ALERT) }
        c.restoreToCount(layer)
    }

    private fun read(s: Sim) {
        val all = s.state.shops; val pairs = ArrayList<Pair<House, Shop?>>()
        if (shop >= 0) { val b = s.shop(shop) ?: return; hue = b.color; for (h in s.state.houses) if (h.color == b.color) pairs += h to b.takeIf { s.net.length(h.cell, it.cell) < 1e8f } }
        else { val h = s.house(home) ?: return; hue = h.color; val on = all.filter { (it.color == h.color || h.color == CAB) && s.net.length(h.cell, it.cell) < 1e8f }; if (on.isEmpty()) pairs += h to null else for (b in on) pairs += h to b }
        val sum = LinkedHashMap<Int, Pair<List<V2>, Int>>(); val out = ArrayList<Track>()
        for ((h, b) in pairs) { val w = b?.let { s.net.path(h.cell, it.cell) } ?: continue; val pts = ArrayList<V2>()
            for (i in 1 until w.size) { val e = Cell.key(w[i - 1], w[i]); val l = if (s.net.fast(w[i - 1], w[i])) s.net.fly(w[i - 1], w[i]).samples(9f) else listOf(Cell.pos(w[i - 1]).let { if (i == 1) it + (Cell.pos(w[1]) - it).unit() * 21f else it }, Cell.pos(w[i])); sum[e] = l to (sum[e]?.second ?: 0) + 1; pts += if (i == 1) l else l.drop(1) }
            if (pts.size > 1) out += Track(pts) }
        ways = out; edges = sum.values.sortedBy { it.second }; tied = pairs.filter { it.second != null }.map { it.first.pos }.distinct(); loose = pairs.filter { it.second == null }.map { it.first.pos }
    }
    /** Hauteur d'un point qui court sur ces traits, en volume. */
    private fun high(s: Sim, p: V2, on: List<List<V2>>): Float {
        if (g.depth <= .5f) return 0f; val d = g.diorama ?: return 0f; var best = 6f; var h = 0f
        for (l in on) { val z = d.loft(s, l) ?: continue; for (i in l.indices) { val e = l[i].dist(p); if (e < best) { best = e; h = z[i] } } }
        return h }
    fun draw(c: Canvas, s: Sim) {
        val a = g.clock - at; if (of !== s || a > LAST || g.demo) return
        if (from >= 0) { paint(c, s, a); return }
        val now = s.net.version * 4096L + s.state.houses.size * 64 + s.state.shops.size; if (now != key) { key = now; ways = emptyList(); edges = emptyList(); tied = emptyList(); loose = emptyList(); read(s) }
        val z = g.ease(0f, .22f, a) * (1f - g.ease(LAST - .4f, LAST, a)); if (z <= 0f) return
        val ink = g.townColor(hue); val pen = g.stroke; pen.strokeCap = android.graphics.Paint.Cap.ROUND
        val layer = c.saveLayerAlpha(0f, 0f, g.width.toFloat(), g.height.toFloat(), (255 * z).toInt())
        for (q in 0..1) for ((l, n) in edges) { pen.color = if (q == 0) GameView.PAPER else ink; g.loft(c, s, l, 4f + min(n, 8) * 1.3f + if (q == 0) 4.5f else 0f) }
        // De petits points courent de la maison vers le batiment : le sens se lit sans mot.
        g.fill.color = GameView.PAPER; ways.forEachIndexed { i, t -> val p = t.at(t.length * ((a * 150f / t.length + i * .19f) % 1f)); val h = high(s, p, edges.map { it.first }); c.drawCircle(g.cam.sx(p, h), g.cam.sy(p, h), 2.6f * g.cam.scale, g.fill) }
        pen.strokeWidth = 2.2f * g.dp
        for (p in tied) { pen.color = ink; c.drawCircle(g.x(p), g.y(p), 21f * g.cam.scale, pen) }
        for (p in loose) { pen.color = GameView.ALERT; c.drawCircle(g.x(p), g.y(p), (21f + 4f * sin(a * 9f)) * g.cam.scale, pen) }
        c.restoreToCount(layer)
    }
    private companion object { const val LAST = 5f }
}
