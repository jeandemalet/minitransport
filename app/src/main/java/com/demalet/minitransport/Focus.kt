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
        of = s; shop = b; home = h; at = g.clock; key = -1; return true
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
    fun draw(c: Canvas, s: Sim) {
        val a = g.clock - at; if (of !== s || a > LAST || g.demo) return
        val now = s.net.version * 4096L + s.state.houses.size * 64 + s.state.shops.size; if (now != key) { key = now; ways = emptyList(); edges = emptyList(); tied = emptyList(); loose = emptyList(); read(s) }
        val z = g.ease(0f, .22f, a) * (1f - g.ease(LAST - .4f, LAST, a)); if (z <= 0f) return
        val ink = g.townColor(hue); val pen = g.stroke; pen.strokeCap = android.graphics.Paint.Cap.ROUND
        val layer = c.saveLayerAlpha(0f, 0f, g.width.toFloat(), g.height.toFloat(), (255 * z).toInt())
        for (q in 0..1) for ((l, n) in edges) { pen.color = if (q == 0) GameView.PAPER else ink; g.band(c, l, 4f + min(n, 8) * 1.3f + if (q == 0) 4.5f else 0f) }
        // De petits points courent de la maison vers le batiment : le sens se lit sans mot.
        g.fill.color = GameView.PAPER; ways.forEachIndexed { i, t -> val p = t.at(t.length * ((a * 150f / t.length + i * .19f) % 1f)); c.drawCircle(g.x(p), g.y(p), 2.6f * g.cam.scale, g.fill) }
        pen.strokeWidth = 2.2f * g.dp
        for (p in tied) { pen.color = ink; c.drawCircle(g.x(p), g.y(p), 21f * g.cam.scale, pen) }
        for (p in loose) { pen.color = GameView.ALERT; c.drawCircle(g.x(p), g.y(p), (21f + 4f * sin(a * 9f)) * g.cam.scale, pen) }
        c.restoreToCount(layer)
    }
    private companion object { const val LAST = 5f }
}
