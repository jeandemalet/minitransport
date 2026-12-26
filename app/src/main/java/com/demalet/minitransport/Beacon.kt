package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Path
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.core.*
import kotlin.math.*

/**
 * Carte agrandie ou penchee : ce qui presse hors de l'ecran se signale au bord, du cote ou il faut regarder. Toucher le repere y emmene.
 * Un trait tire jusqu'au bord fait defiler la carte.
 */
internal class Beacon(private val g: GameView) {
    private class Mark(val id: Int) { var k = 0f; var x = 0f; var y = 0f; var angle = 0f; var at = V2(0f, 0f); var alarm = 0f; var on = false; var kind: Place? = null; var color = 0 }
    private val marks = LinkedHashMap<Int, Mark>()
    private val tip = Path()
    private var goal: V2? = null; private var since = 0f; private var push = 0f

    fun reset() { marks.clear(); goal = null; push = 0f }
    fun halt() { goal = null }
    fun go(p: V2) { if (g.ride.live) { g.ride.land(p); return }; goal = p; since = g.clock }
    /** Place du repere de ce lieu, s'il est affiche. */
    fun spot(id: Int) = marks[id]?.takeIf { it.on && it.k > .5f }?.let { it.x to it.y }

    /** La carte glisse vers le lieu demande. */
    fun glide(s: Sim, dt: Float) { val p = goal ?: return
        val k = 1f - exp(-dt * 7f); val o = s.land.center; val dx = p.x - o.x - g.panX; val dy = p.y - o.y - g.panY
        g.panX += dx * k; g.panY += dy * k; if (hypot(dx, dy) < 2f || g.clock - since > 1.1f) goal = null }

    /** Doigt au bord avec quelque chose en main, carte agrandie : elle avance dessous, de plus en plus vite. */
    fun edge(s: Sim, dt: Float) {
        val held = when (g.drag) { null, GameView.Drag.Pan, GameView.Drag.Hud, GameView.Drag.Tool, is GameView.Drag.Hold, is GameView.Drag.Tap -> false; else -> g.moved }
        val d = g.dp; val x = g.touchX; val y = g.touchY; val low = g.height - g.dock; val m = 46 * d
        if (!held || g.zoom < 1.08f || y > low || dt <= 0f) { push = 0f; return }
        fun pull(v: Float, a: Float, b: Float) = if (v < a + m) -((a + m - v) / m).coerceAtMost(1f) else if (v > b - m) ((v - b + m) / m).coerceAtMost(1f) else 0f
        val vx = pull(x, 0f, g.width.toFloat()); val vy = pull(y, g.top, low)
        if (vx == 0f && vy == 0f) { push = 0f; return }
        push = min(1f, push + dt * 1.6f); val v = 520 * d * dt * max(0f, push - .25f)
        val a = g.cam.world(g.width / 2f, (g.top + low) / 2); val b = g.cam.world(g.width / 2f + vx * v, (g.top + low) / 2 + vy * v)
        g.panX += b.x - a.x; g.panY += b.y - a.y; g.camera(s, 0f); g.move(s, x, y)
    }

    fun draw(c: Canvas, s: Sim, dt: Float) {
        for (m in marks.values) m.on = false
        if (s.state.phase == Phase.PLAY && g.clock - g.opened > 1.6f) {
            fun see(id: Int, p: V2, alarm: Float, kind: Place?, color: Int) {
                val young = g.zoom > 1.05f && g.births[id]?.let { g.clock - it in .3f..5f } ?: false; if (alarm <= .02f && !young || !place(p)) return
                val m = marks.getOrPut(id) { Mark(id) }; m.on = true; m.at = p; m.alarm = alarm; m.kind = kind; m.color = color; m.x = px; m.y = py; m.angle = pa
            }
            for (x in s.state.stations) see(x.id, x.pos, x.overload, x.kind, 0)
            for (b in s.state.shops) see(b.id, b.body, b.overload, null, g.townColor(b.color))
            if (s.state.canal) for (h in s.state.houses) if (h.overload > 0f) see(h.id, h.pos, h.overload, null, g.townColor(h.color))
        }
        for (m in marks.values) m.k += ((if (m.on) 1f else 0f) - m.k) * min(1f, dt * 11f)
        marks.values.removeAll { !it.on && it.k < .03f }
        // Deux reperes l'un sur l'autre : seul le plus pressant reste.
        val all = marks.values.sortedByDescending { it.alarm }; val shown = ArrayList<Mark>()
        for (m in all) if (shown.none { hypot(it.x - m.x, it.y - m.y) < 42 * g.dp }) { shown += m; one(c, m) } else m.k = min(m.k, .02f)
    }
    private var px = 0f; private var py = 0f; private var pa = 0f
    /** Faux si le point se voit ; sinon, sa place au bord et la direction. */
    private fun place(p: V2): Boolean {
        val d = g.dp; val w = g.width.toFloat(); val high = g.top; val low = g.height - g.dock; val cam = g.cam
        var x = cam.sx(p); var y = cam.sy(p)
        if (!cam.ahead(p)) { val t = cam.turn(p - V2(cam.cx, cam.cy)); val l = hypot(t.x, t.y).coerceAtLeast(1f); x = w / 2 + t.x / l * 9 * w; y = (high + low) / 2 + t.y / l * 9 * w }
        val out = 7 * d; if (x > -out && x < w + out && y > high - out && y < low + out) return false
        val ox = w / 2; val oy = ((if (g.upright) high + 56 * d else 36 * d) + low - 30 * d) / 2; val hx = w / 2 - 31 * d; val hy = low - 30 * d - oy
        val dx = x - ox; val dy = y - oy; val t = min(1f, min(hx / abs(dx).coerceAtLeast(.01f), hy / abs(dy).coerceAtLeast(.01f)))
        px = ox + dx * t; py = oy + dy * t; if (!g.upright && py < 116 * d && (px < 200 * d || px > g.button(0) - 40 * d)) py = 116 * d; pa = atan2(y - py, x - px); return true
    }
    private fun one(c: Canvas, m: Mark) {
        val d = g.dp; val r = 17 * d * m.k * (1f + if (m.alarm > 0f) .07f * g.beat() else 0f); val hot = m.alarm > .02f
        // Pointe tournee vers le lieu, disque, puis anneau qui se ferme a mesure que la place deborde.
        g.fill.color = if (hot) GameView.ALERT else g.ink
        val ux = cos(m.angle); val uy = sin(m.angle); tip.rewind(); tip.moveTo(m.x + ux * r * 1.72f, m.y + uy * r * 1.72f)
        tip.lineTo(m.x + ux * r * .9f - uy * r * .62f, m.y + uy * r * .9f + ux * r * .62f); tip.lineTo(m.x + ux * r * .9f + uy * r * .62f, m.y + uy * r * .9f - ux * r * .62f); tip.close(); c.drawPath(tip, g.fill)
        c.drawCircle(m.x, m.y, r * 1.2f, g.fill); g.fill.color = g.ground; c.drawCircle(m.x, m.y, r * 1.02f, g.fill)
        if (hot) { g.stroke.strokeWidth = 4.5f * d * m.k; g.stroke.color = GameView.ALERT; val o = r * .86f; c.drawArc(m.x - o, m.y - o, m.x + o, m.y + o, -90f, 360f * m.alarm.coerceIn(0f, 1f), false, g.stroke) }
        m.kind?.let { g.glyph(c, it, m.x, m.y, r * .5f, g.ink) } ?: run { g.fill.color = m.color; c.drawRect(m.x - r * .4f, m.y - r * .4f, m.x + r * .4f, m.y + r * .4f, g.fill) }
    }
    fun down(s: Sim, x: Float, y: Float): Boolean {
        goal = null
        val m = marks.values.filter { it.on && it.k > .5f }.minByOrNull { hypot(it.x - x, it.y - y) } ?: return false; if (hypot(m.x - x, m.y - y) > 25 * g.dp) return false
        go(m.at); s.events += Event.Tap(3); g.buzz(HapticFeedbackConstants.CONFIRM); return true
    }
}
