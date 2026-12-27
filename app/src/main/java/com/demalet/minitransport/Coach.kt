package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Paint
import com.demalet.minitransport.core.*
import kotlin.math.*

/** Le conseil de la pause : le geste le plus utile a cet instant, en une phrase, et l'endroit qui se cercle. Rien quand la ville va bien.
 * Toucher la carte la range jusqu'au conseil suivant ; un endroit hors de vue s'y montre. */
internal class Coach(private val g: GameView) {
    private var k = 0f; private var ring = 0f; private var seen: String? = null; private var since = -9f; private var readAt = -9f; private var of: Sim? = null
    private var tip: Verdict? = null; private var next: Verdict? = null; private var high = false; private var mid = 0f; private var laid = 0
    private var words = emptyList<String>(); private var wide = 0f

    fun draw(c: Canvas, s: Sim) {
        if (of !== s) { of = s; k = 0f; ring = 0f; seen = null; tip = null; next = null }
        // Partie perdue : la cause s'ecrit la ou c'est arrive, avant l'ecran de fin.
        val end = s.state.phase == Phase.OVER && !g.demo && !g.hidden
        val on = end && !s.state.free || g.speed == 0 && !g.covered && s.state.phase == Phase.PLAY && g.clock - g.opened > 1.4f; if (!on) since = g.clock; if (g.speed > 0 && !end) seen = null
        if (on && g.clock - readAt > .4f && g.drag == null) { readAt = g.clock; next = if (end) s.verdict() else s.advice()?.let { v -> if (g.halted) Verdict(v.gift, (if (s.state.road) "Trop de demandes à un bâtiment" else "Trop de monde à une station") + " : si son anneau se ferme, la partie est perdue.\n" + v.text, v.line, v.at) else v } }
        // Une phrase laisse sa place avant que la suivante n'arrive.
        val same = tip?.text == next?.text && tip?.line == next?.line; if (same && next != null) tip = next
        val near = on && same && tip != null && g.clock - since > (if (end) .8f else .35f) && !g.blush.talking && g.wipeSpot() == null && g.backSpot() == null; val go = near && g.drag == null && tip?.text != seen
        ring += ((if (near) 1f else 0f) - ring) * min(1f, g.frame * 9f); if (ring > .02f) tip?.at?.let { halo(c, it, ring) }
        k += ((if (go) 1f else 0f) - k) * min(1f, g.frame * if (go) 9f else 16f)
        if (k < .02f) { k = 0f; if (!same) { tip = next; ring = 0f; tip?.let { lay(s, it) } } else if (go) tip?.let { lay(s, it) }; if (!go) return }
        if (laid != g.width) tip?.let { lay(s, it) }
        val v = tip ?: return; val d = g.dp; val z = k.coerceIn(0f, 1f)
        val h = tall(); val x0 = mid - wide / 2; val y0 = place(h) + (1f - z) * (if (high) -14 else 14) * d; val r = 17 * d; val cx = x0 + 10 * d + r; val cy = y0 + h / 2
        g.fill.color = g.alpha(g.ink, z); c.drawRoundRect(x0, y0, x0 + wide, y0 + h, 12 * d, 12 * d, g.fill)
        val hue = if (v.line >= 0) LINE_COLORS[v.line] else g.ground
        g.fill.color = g.alpha(hue, z); c.drawCircle(cx, cy, r, g.fill); Picto.draw(c, sign(v.gift), cx, cy, 20 * d, g.alpha(if (v.line >= 0) GameView.PAPER else g.ink, z))
        pen(); g.text.color = g.alpha(g.ground, z); words.forEachIndexed { i, w -> c.drawText(w, cx + r + 11 * d, cy + (5 + (i - (words.size - 1) / 2f) * 18) * d, g.text) }
        g.text.textAlign = Paint.Align.CENTER
    }
    fun halo(c: Canvas, p: V2, z: Float) { val x = g.x(p); val y = g.y(p)
        for (i in 0..1) { val q = (g.clock * .55f + i * .5f) % 1f; g.stroke.color = g.alpha(g.ink, z * .55f * (1f - q)); g.stroke.strokeWidth = 2.5f * g.dp; c.drawCircle(x, y, 22 * g.cam.scale + (4 + 22 * q) * g.dp, g.stroke) } }
    fun down(x: Float, y: Float): Boolean { val v = tip ?: return false; if (k < .5f || g.wipeSpot() != null || g.backSpot() != null || g.speed != 0) return false
        val y0 = place(tall()); if (abs(x - mid) > wide / 2 + 4 * g.dp || y !in y0 - 4 * g.dp..y0 + tall() + 4 * g.dp) return false
        seen = v.text; v.at?.let { p -> val m = 30 * g.dp; if (g.x(p) !in m..g.width - m || g.y(p) !in g.top + m..g.height - g.dock - m) g.beacon.go(p) }; return true }
    private fun tall() = max(46f, words.size * 18f + 14f) * g.dp
    fun place(h: Float, high: Boolean = this.high) = if (high) (if (!g.upright) 66 else 108) * g.dp else g.height - g.dock - h - (if (g.upright) 4 else 8) * g.dp
    private fun pen() { g.text.textSize = 14 * g.dp; g.text.textAlign = Paint.Align.LEFT; g.text.typeface = g.heavy }
    /** Une phrase est a l'ecran. */
    val talks get() = k > .02f || next != null && g.speed == 0
    fun cut(t: String, room: Float): List<String> { if ('\n' in t) return t.split('\n').flatMap { cut(it, room) }; val out = ArrayList<String>(); var line = ""
        for (w in t.split(" ")) { val l = if (line.isEmpty()) w else "$line $w"; if (line.isNotEmpty() && g.text.measureText(l) > room && w.length > 1) { out += line; line = w } else line = l }
        return out + line }
    /** Coupe la phrase et choisit la place, en bas ou en haut, qui cache le moins de monde. */
    private fun lay(s: Sim, v: Verdict) {
        val d = g.dp; pen(); var room = min(g.width - 24 * d, 430 * d) - 66 * d; words = cut(v.text, room)
        // Meme nombre de lignes, mais de longueurs voisines : pas de mot seul en dessous.
        if (words.size > 1) while (true) { room -= 4 * d; val t = cut(v.text, room); if (t.size > words.size) break; words = t }
        wide = words.maxOf { g.text.measureText(it) } + 66 * d; seat(s, wide, tall()).let { (top, x) -> high = top; mid = x }; laid = g.width
    }
    /** Place d'un cartouche, en bas ou en haut, a gauche, au milieu ou a droite : celle qui cache le moins de monde. */
    fun seat(s: Sim, wide: Float, h: Float): Pair<Boolean, Float> {
        val d = g.dp; val st = s.state; val all = st.stations.map { it.pos } + st.shops.map { it.body } + st.houses.map { it.pos }
        fun under(p: Pair<Boolean, Float>): Int { val y = place(h, p.first); return all.count { q -> abs(g.x(q) - p.second) < wide / 2 + 14 * d && g.y(q) in y - 24 * d..y + h + 14 * d } }
        val w = g.width.toFloat(); val spots = listOf(false, true).flatMap { top -> listOf(w / 2, (if (top && !g.upright) 215 else 12) * d + wide / 2, w - 12 * d - wide / 2).map { top to it } }
        return spots.minBy(::under)
    }
}
