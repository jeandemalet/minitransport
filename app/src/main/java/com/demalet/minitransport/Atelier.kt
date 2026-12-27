package com.demalet.minitransport

import android.graphics.Canvas
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.GameView.Companion.ALERT
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.GameView.Companion.PAPER
import com.demalet.minitransport.core.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Partie libre : le marteau ouvre une palette ou l'on prend de quoi batir la ville soi-meme. On glisse, ou on touche puis on pose a la chaine. */
internal class Atelier(private val g: GameView) {
    /** Ce que la palette offre : une forme de station, une maison ou un immeuble d'une couleur, sinon la gomme. */
    class Brick(val place: Place? = null, val color: Int = -1, val tall: Boolean = false) { val erase get() = place == null && color < 0 }
    private class Gone(val b: Brick, val at: V2, val a: Float, val t0: Float)

    private var of: Sim? = null; private var bricks = emptyList<Brick>(); private val rubber = Brick()
    var open = false; private set
    var armed: Brick? = null; private set
    /** Palette deployee, de 0 a 1, et place que lui laisse la piece tenue. */
    private var k = 0f; private var lit = 0f; private var tapAt = -9f; private var growAt = -9f; private var armAt = -9f
    private val gone = ArrayList<Gone>()
    /** La ville d'avant le dernier coup de gomme : elle se reprend pendant cinq secondes. */
    private var was: Sim? = null; private var wasAt = -9f
    private val undoY get() = cy + step * 1.5f + 62 * dp
    /** Place ou la piece s'est aimantee, et combien. */
    private var at: V2? = null; private var stuck = 0f
    /** Dernier essai de pose : son refus porte le marteau. */
    private var triedAt = -9f
    fun busy(t: Float) = t in triedAt - .45f..triedAt + .2f
    private val held get() = g.drag as? GameView.Drag.Brick
    private val dp get() = g.dp

    // Sous le bouton du menu : la gauche appartient au compteur, a l'icone de la ville et aux lanternes.
    private val cx get() = g.button(4)
    private val cy get() = 92 * dp
    private val step get() = 44 * dp
    private val cols get() = bricks.size / 2
    private fun spot(i: Int) = cx - step * (cols - i % cols) to cy + step * (i / cols)
    private val rubX get() = cx - step * (cols + 1); private val rubY get() = cy + step / 2
    private fun plate(px: Float, py: Float) = open && px < cx + step / 2 && px > rubX - step * .6f && py > cy - step / 2 && py < cy + step * 1.5f

    /** Hauteur ou la boussole trouve sa place. */
    val low get() = lerp(cy + step, cy + step * 1.5f + 26 * dp, k)

    fun ready(s: Sim) {
        if (of === s) return
        of = s; open = false; armed = null; k = 0f; lit = 0f; gone.clear(); was = null
        bricks = if (s.state.game == Game.RAIL) Place.entries.sortedBy { it.rare }.map { Brick(it) }
            else Sim.TOWN.indices.map { Brick(color = it, tall = true) } + Sim.TOWN.indices.map { Brick(color = it) }
    }
    private fun live(s: Sim) = s.state.free && !g.demo && s.state.phase == Phase.PLAY

    // ---------------------------------------------------------------- gestes
    /** Vrai si le doigt a touche la palette ; drag dit alors ce qu'il tient. */
    fun down(s: Sim, px: Float, py: Float): Boolean {
        if (!live(s)) return false; ready(s)
        fun tap(n: Int) { s.events += Event.Tap(n); g.buzz(HapticFeedbackConstants.CLOCK_TICK); g.drag = GameView.Drag.Hud }
        was?.let { v -> was = null; if (g.clock - wasAt < 5f && open && hypot(px - rubX, py - undoY) < 24 * dp) {
            g.restore(v); of = v; tapAt = g.clock; g.drag = GameView.Drag.Hud; v.events += Event.Linked(0, 2); g.buzz(HapticFeedbackConstants.CONFIRM); return true } }
        if (hypot(px - cx, py - cy) < 22 * dp) { open = !open; armed = null; tapAt = g.clock; tap(if (open) 4 else 1); return true }
        if (plate(px, py)) {
            if (hypot(px - cx, py - cy - step) < 22 * dp) { s.state.craft = !s.state.craft; if (!s.state.craft && s.state.nextStation > 1e6f) s.state.nextStation = 15f; growAt = g.clock; tap(if (s.state.craft) 1 else 3); return true }
            val b = bricks.indices.minByOrNull { i -> spot(i).let { (x, y) -> hypot(px - x, py - y) } }?.takeIf { i -> spot(i).let { (x, y) -> abs(px - x) <= step / 2 && abs(py - y) <= step / 2 } }?.let(bricks::get)
                ?: rubber.takeIf { abs(px - rubX) < step * .6f }
            if (b == null) { g.drag = GameView.Drag.Hud; return true }
            // Une piece en main : toute la carte s'ouvre.
            if (!b.erase) s.state.vast = true
            g.drag = GameView.Drag.Brick(b, true); g.heldX = px; g.heldY = py; g.heldK = 1f; g.heldA = 0f
            s.events += Event.Grab(WORLD_W / 2); g.buzz(HapticFeedbackConstants.CLOCK_TICK); return true
        }
        // Une piece est choisie : chaque toucher en pose une.
        armed?.takeIf { py < g.height - g.dock }?.let { g.drag = GameView.Drag.Brick(it, false); g.heldX = px; g.heldY = py; g.heldK = 1f; g.heldA = 0f; return true }
        return false
    }
    /** La piece flotte au-dessus du doigt des qu'il la tire ; un simple toucher la pose dessous. */
    fun lift() = held?.let { d -> if (g.pen) 0f else if (d.fresh) 30 * dp else (hypot(g.touchX - g.downX, g.touchY - g.downY) - 10 * dp).coerceIn(0f, 30 * dp) } ?: 0f
    fun move(px: Float, py: Float) { held?.let { if (!plate(px, py)) it.away = true } }
    private fun aimed(px: Float, py: Float) = g.cam.world(px, py - lift())

    fun up(s: Sim, px: Float, py: Float) {
        val d = held ?: return; val b = d.brick
        // Lachee sans avoir quitte la palette : elle est choisie, ou rendue.
        if (d.fresh && !d.away) { armed = if (armed === b) null else b; armAt = g.clock; s.events += Event.Tap(if (armed != null) 3 else 1); return }
        if (py > g.height - g.dock) { s.events += Event.Back; return }
        triedAt = g.clock
        val p = aimed(px, py)
        // La premiere piece posee arrete la pousse : la ville le dit.
        val grew = !s.state.craft; try { place(s, b, p, px, py) } finally { if (grew && s.state.craft) growAt = g.clock }
    }
    private fun place(s: Sim, b: Brick, p: V2, px: Float, py: Float) {
        if (b.erase) {
            val old = if (victim(s, p) ?: victim(s, g.cam.world(px, py)) != null) s.twin() else null; val n = gone.size
            when (val x = victim(s, p) ?: victim(s, g.cam.world(px, py))) {
                is Station -> if (s.mason.raze(x)) wipe(Brick(x.kind), x.pos, 0f)
                is House -> { val a = g.face(x); if (s.mason.raze(x)) wipe(Brick(color = x.color), x.pos, a) }
                is Shop -> if (s.mason.raze(x)) wipe(Brick(color = x.color, tall = true), x.body, 0f)
                else -> s.events += Event.Back
            }
            if (gone.size > n) { was = old; wasAt = g.clock }
            return
        }
        val at = if (b.place != null) s.mason.found(b.place, p)?.pos else if (b.tall) s.mason.shop(b.color, p)?.body else s.mason.house(b.color, p)?.pos
        if (at != null) { s.events += Event.Placed(at.x); g.buzz(HapticFeedbackConstants.CONFIRM) }
    }
    private fun wipe(b: Brick, at: V2, a: Float) { gone += Gone(b, at, a, g.clock); g.over = -1; g.hover = -1; g.rings += GameView.Ring(at, g.clock, 0, 70f); g.buzz(HapticFeedbackConstants.CONFIRM) }
    /** Ce que la gomme effacerait ici. */
    private fun victim(s: Sim, p: V2): Any? {
        if (s.state.game == Game.RAIL) return g.near(s, p, g.reach() * 1.2f)
        val h = s.state.houses.filter { it.color != CAB }.minByOrNull { it.pos.dist(p) }; val b = s.state.shops.minByOrNull { it.body.dist(p) }
        val dh = h?.pos?.dist(p) ?: 1e9f; val db = (b?.body?.dist(p) ?: 1e9f) - 22f
        return if (min(dh, db) > g.reach() * 1.2f) null else if (dh < db) h else b
    }

    // ---------------------------------------------------------------- dessin
    private fun piece(c: Canvas, b: Brick, px: Float, py: Float, z: Float, col: Int, a: Float = 0f) {
        if (b.place != null) g.glyph(c, b.place, px, py, 11f * z, col)
        else if (b.erase) Picto.draw(c, Sign.ERASER, px, py, 25f * z, col)
        else if (b.tall) g.tower(c, px, py, .4f * z, g.townColor(b.color)) else g.roof(c, px, py, a, .72f * z, g.townColor(b.color))
    }
    /** Sous les boutons : ou la piece tomberait, ce que la gomme vise, ce qui s'en va. */
    fun ghost(c: Canvas, s: Sim) {
        if (!live(s)) return; ready(s); val u = g.cam.scale
        gone.removeAll { g.clock - it.t0 > .3f }
        if (g.depth < .5f) for (x in gone) { val z = 1f - g.ease(0f, .3f, g.clock - x.t0); val px = g.x(x.at); val py = g.y(x.at)
            if (x.b.place != null) piece(c, x.b, px, py, 1.6f * u * z, g.ink) else if (x.b.tall) g.tower(c, px, py, u * z, g.townColor(x.b.color)) else g.roof(c, px, py, x.a, u * z, g.townColor(x.b.color)) }
        val d = held; if (d == null || d.fresh && !d.away || g.touchY > g.height - g.dock) { stuck = 0f; at = null; return }
        val p = aimed(g.touchX, g.touchY); val b = d.brick; val m = s.mason; val beat = 1f + .06f * sin(g.clock * 8f)
        fun ring(q: V2, r: Float, col: Int) { g.stroke.color = col; g.stroke.strokeWidth = 3 * dp; c.drawCircle(g.x(q), g.y(q), r * u * beat, g.stroke) }
        if (b.erase) { when (val x = victim(s, p) ?: victim(s, g.cam.world(g.touchX, g.touchY))) { is Station -> ring(x.pos, 28f, ALERT); is House -> ring(x.pos, 25f, ALERT); is Shop -> ring(x.body, 52f, ALERT) }; return }
        // Des qu'une place convient, la piece quitte le doigt et s'y aimante.
        val lot = if (b.tall) m.lot(b.color, p) else null; val q = lot?.body ?: if (b.place != null) m.plot(p) else if (!b.tall) m.yard(p)?.let(Cell::pos) else null
        stuck += ((if (q != null) 1f else 0f) - stuck) * min(1f, g.frame * 20f); if (q == null) return
        at = at?.takeIf { it.dist(q) < 400f }?.let { it + (q - it) * min(1f, g.frame * 24f) } ?: q
        val px = g.x(at!!); val py = g.y(at!!); val col = g.townColor(max(0, b.color))
        ring(at!!, if (b.place != null) 26f else if (b.tall) 54f else 26f, g.alpha(g.ink, .45f))
        if (b.place != null) g.glyph(c, b.place, px, py, 14f * u, g.alpha(g.ink, .8f))
        else { val z = c.saveLayerAlpha(0f, 0f, g.width.toFloat(), g.height.toFloat(), 215); if (lot != null) { g.fill.color = col; c.drawCircle(g.x(lot.pos), g.y(lot.pos), 9f * u * beat, g.fill); g.tower(c, px, py, u, col) } else g.roof(c, px, py, 0f, u, col); c.restoreToCount(z) }
    }

    fun draw(c: Canvas, s: Sim) {
        if (!live(s)) return; ready(s)
        val d = held; val show = open && d?.away != true
        k += ((if (show) 1f else 0f) - k) * min(1f, g.frame * 13f); if (k < .004f) k = 0f
        lit += ((if (open) 1f else 0f) - lit) * min(1f, g.frame * 14f)
        // Le bouton rond s'ouvre et devient la plaque.
        val r = 19 * dp; val z = 1f - .16f * g.bounce(g.clock - tapAt); val pad = lerp(r * z, 22 * dp, k)
        g.fill.color = g.ink; c.drawRoundRect(cx - lerp(pad, step * (cols + 1.62f), k), cy - pad, cx + pad, cy + lerp(pad, step * 1.5f, k), pad, pad, g.fill)
        if (k > .02f) {
            c.save(); c.clipRect(cx - lerp(pad, step * (cols + 1.62f), k), cy - pad, cx + pad, cy + lerp(pad, step * 1.5f, k))
            fun pop(i: Int) = g.spring(((k - .25f - .03f * i) / .5f).coerceAtLeast(0f))
            fun chosen(b: Brick, x: Float, y: Float, r: Float) { if (armed === b) { g.fill.color = if (b.erase) ALERT else g.mix(g.ink, g.ground, .22f); c.drawCircle(x, y, r * g.spring((g.clock - armAt) / .3f), g.fill) } }
            bricks.forEachIndexed { i, b -> val (x, y) = spot(i); chosen(b, x, y, 19 * dp); if (d?.brick !== b) piece(c, b, x, y, pop(cols - 1 - i % cols) * dp, g.ground) }
            chosen(rubber, rubX, rubY, 22 * dp); if (d?.brick !== rubber) piece(c, rubber, rubX, rubY, 1.12f * pop(cols) * dp, if (armed === rubber) PAPER else g.ground)
            // La pousse : pleine quand la ville grandit seule, barree quand c'est au joueur.
            val y = cy + step; val w = (1f + .3f * g.bounce(g.clock - growAt)) * pop(0); val on = !s.state.craft
            if (on) { g.fill.color = LINE_COLORS[4]; c.drawCircle(cx, y, 16 * dp * w, g.fill) }
            Picto.draw(c, Sign.SPROUT, cx, y, 22 * dp * w, if (on) PAPER else g.mix(g.ink, g.ground, .55f))
            if (!on) { val q = 9 * dp * w; g.stroke.color = g.ink; g.stroke.strokeWidth = 5.5f * dp; c.drawLine(cx - q, y - q, cx + q, y + q, g.stroke); g.stroke.color = g.ground; g.stroke.strokeWidth = 2.4f * dp; c.drawLine(cx - q, y - q, cx + q, y + q, g.stroke) }
            c.restore()
        }
        // Un coup de gomme se reprend.
        was?.let { val a = g.clock - wasAt; if (a > 5f || !open) { was = null; return@let }; val q = 18 * dp * g.spring(a / .3f) * (1f - g.ease(4.8f, 5f, a)); val y = undoY
            g.fill.color = g.ground; c.drawCircle(rubX, y, q + 3 * dp, g.fill); g.fill.color = g.ink; c.drawCircle(rubX, y, q, g.fill); Picto.draw(c, Sign.PAST, rubX, y, q * 1.2f, g.ground) }
        if (lit > .01f) { g.fill.color = LINE_COLORS[0]; c.drawCircle(cx, cy, 19 * dp * lit * z, g.fill) }
        val b = armed
        // Palette rangee, une piece choisie : le bouton la montre.
        Picto.draw(c, if (open) Sign.CLOSE else Sign.BUILD, cx, cy, 24 * dp * z, g.mix(g.ground, PAPER, lit))
        if (d != null && (d.away || !d.fresh || g.moved)) piece(c, d.brick, g.heldX, g.heldY, g.heldK * dp * (1f - stuck), g.ink)
        words(c, s, b)
    }
    /** Un mot pour dire ce qui vient de changer. */
    private fun words(c: Canvas, s: Sim, b: Brick?) {
        val a = g.clock - max(growAt, armAt); if (a > 2.4f || k < .5f) return
        val w = if (growAt > armAt) (if (s.state.craft) "La ville attend que tu bâtisses" else "La ville pousse seule") else if (b == null) return else if (b.erase) "Touche ce qu'il faut retirer" else "Touche la carte pour poser"
        val e = g.ease(0f, .2f, a) * (1f - g.ease(2.1f, 2.4f, a)); val t = g.text; t.typeface = g.heavy; t.textAlign = android.graphics.Paint.Align.LEFT; t.textSize = 13.5f * dp
        val n = t.measureText(w); val x = cx + 22 * dp - n - 26 * dp; val y = cy + step * 1.5f + 8 * dp
        g.fill.color = g.alpha(g.ink, e); c.drawRoundRect(x, y, x + n + 26 * dp, y + 30 * dp, 15 * dp, 15 * dp, g.fill); t.color = g.alpha(g.ground, e); c.drawText(w, x + 13 * dp, y + 20 * dp, t)
    }
}
