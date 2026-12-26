package com.demalet.minitransport

import android.view.HapticFeedbackConstants
import com.demalet.minitransport.core.*
import kotlin.math.*

/**
 * A bord, en maquette : la camera descend derriere un vehicule et le suit. Le bouton passe au suivant, toucher un autre vehicule y monte,
 * toucher ailleurs redescend et retrouve la vue d'avant. La ville continue de tourner.
 */
internal class Ride(private val g: GameView) {
    /** Une vue : centre, pixels par unite, cap, inclinaison et focale. */
    private class Eye(val x: Float, val y: Float, val size: Float, val turn: Float, val lean: Float, val lens: Float)
    private var id = -1; private var home: Eye? = null; private var from: Eye? = null; private var last: Eye? = null
    private var way = 0f; private var look = 0f; private var high = 0f; private var back = 1f; private var gone = 0f; private var kind: Gift? = null
    val on get() = id >= 0
    fun isOn(v: Int) = v == id
    /** La camera est tenue : a bord, en route vers un vehicule, ou sur le retour. */
    val live get() = on || from != null
    /** Part du tableau de bord qui s'efface pour laisser voir. */
    var clear = 0f; private set
    /** Focale du moment. */
    var lens = Camera.REACH; private set

    // ---------------------------------------------------------------- vehicules
    /** Ce qui roule, vole ou navigue en ce moment. */
    private fun all(s: Sim): List<Int> = s.state.fleet.filter { g.dragTram != it.id }.map { it.id } +
        s.state.cars.filter { !s.atHome(it) && (it.id == id || !it.stopped && it.i + 2 < it.way.size) }.map { it.id } + s.state.vapos.map { it.boat.id }
    fun any(s: Sim) = s.state.fleet.isNotEmpty() || s.state.vapos.isNotEmpty() || s.state.cars.any { !s.atHome(it) }
    private fun next(s: Sim): Int? {
        // Un vehicule sous terre ne montre rien : on en choisit un autre tant qu'il en reste.
        val able = all(s).filter { it != id && g.poses[it] != null }; val pool = able.filter { g.diorama?.loft?.containsKey(it) == true }.ifEmpty { able }; if (pool.isEmpty()) return null
        // D'abord un autre genre de vehicule, s'il y en a : le tour montre tout ce que la ville possede.
        val other = pool.filter { g.craft[it] != kind }.groupBy { g.craft[it] }.values.toList()
        return (if (other.isNotEmpty()) other.random() else pool).random()
    }
    /** Vehicule sous le doigt. */
    fun pick(s: Sim, px: Float, py: Float): Int? = all(s).mapNotNull { v -> g.poses[v]?.takeIf { g.cam.ahead(it) }?.let { p -> v to hypot(g.x(p) - px, g.y(p) - (g.diorama?.loft?.get(v) ?: 0f) * sin(g.cam.tilt) * g.cam.scale - py) } }
        .minByOrNull { it.second }?.takeIf { it.second < max(26 * g.dp, 13f * g.cam.scale) }?.first
    private fun heading(s: Sim, v: Int): Float {
        val t = s.state.fleet.firstOrNull { it.id == v }
        return if (t == null || t.line == SEA || t.line == BLIMP) (g.turns[v] ?: 0f) + g.cam.angle else (if (flies(t.line)) g.plane(s, t).second else g.carAt(s, t, 0).second).let { atan2(it.y, it.x) }
    }
    private fun turn(a: Float) = (a + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()

    // ---------------------------------------------------------------- monter, descendre
    private fun now() = Eye(g.cam.cx, g.cam.cy, g.cam.scale, g.yaw, g.cam.tilt, g.cam.reach)
    fun board(s: Sim, v: Int) {
        if (!live) home = now()
        from = now(); way = 0f; id = v; kind = g.craft[v]; look = heading(s, v); high = height(s, v); back = 1f; gone = 0f; last = null
        g.homing = false; g.synthClick(0); g.buzz(HapticFeedbackConstants.CONFIRM)
    }
    fun next(s: Sim, first: Boolean) { val v = next(s); if (v != null) board(s, v) else if (!first) leave() }
    /** Descendre ailleurs : la vue se pose au-dessus de ce lieu. */
    fun land(p: V2) { home = Eye(p.x, p.y, max(g.unit * 1.7f, home?.size ?: 0f), 0f, Camera.TILT, Camera.REACH); if (on) leave() else { from = now(); way = 0f } }
    fun leave() { if (!on) return; id = -1; from = now(); way = 0f; g.synthClick(1); g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
    /** Deux doigts reprennent la main : la vue reste ou elle est. */
    fun drop() { id = -1; from = null; home = null }
    /** L'ecran a tourne : la vue d'avant n'a plus cours. */
    fun turned() { home = null; if (from != null) { from = null; way = 1f } }

    // ---------------------------------------------------------------- suivre
    /** Hauteur a garder a l'image ; dans un tunnel, celle de la colline. */
    private fun height(s: Sim, v: Int): Float { val p = g.poses[v] ?: return 0f; return max(g.diorama?.loft?.get(v) ?: 0f, if (s.land.hill(p)) g.cam.rise?.invoke(p) ?: 0f else 0f).coerceAtLeast(0f) }
    private fun aboard(s: Sim, dt: Float): Eye? {
        val p = g.poses[id]; val car = s.state.cars.firstOrNull { it.id == id }
        // Arrivee chez elle, la voiture disparait : on passe a une autre.
        if (p == null || car != null && s.atHome(car) || p != null && car == null && all(s).none { it == id }) { gone += dt; if (gone > .7f) next(s, false); return last }
        gone = 0f
        look += turn(heading(s, id) - look) * (1f - exp(-dt * 1.9f)); val y0 = height(s, id); high += (y0 - high) * (1f - exp(-dt * 3.2f))
        val tall = g.cam.upright; val t = s.state.fleet.firstOrNull { it.id == id }; val fly = t != null && (flies(t.line) || t.line == BLIMP || t.line == BALLOON)
        val lean = if (fly) 1f else 1.06f; val f = V2(cos(look), sin(look)); val reach = lerp(if (tall) 1.2f else 1.65f, g.finder.reach, g.finder.k)
        val near = (if (fly) 250f else if (t != null) 185f else if (s.state.canal) 175f else 145f) * (if (tall) 1.35f else 1f)
        // Une colline derriere nous : on prend du recul jusqu'a passer au-dessus.
        val rise = g.cam.rise; var far = 1f
        if (rise != null) while (far < 3f && (1..6).any { k -> val q = k / 6f * near * far; rise(p - f * (q * sin(lean))) > high + q * cos(lean) - 7f }) far += .2f
        back += (far - back) * (1f - exp(-dt * (if (far > back) 4f else 1.3f)))
        // Le vehicule est vu a sa hauteur, un peu sous le milieu de l'image : la route compte autant que lui.
        val c = p + f * (high * tan(lean) + near * back * .15f); val size = reach * g.cam.h / (near * back + high / cos(lean))
        return Eye(c.x, c.y, size, turn(look + PI.toFloat() / 2 + if (tall) PI.toFloat() / 2 else 0f), lean, reach)
    }
    /** Apres le deplacement des vehicules : la camera se pose avec eux. */
    fun tick(s: Sim, dt: Float) {
        if (on && (!g.solid || s.state.phase == Phase.OVER)) leave()
        clear = (clear + dt * if (on) 1.4f else -2.4f).coerceIn(0f, 1f)
        if (!live) return
        val goal = (if (on) aboard(s, dt) else home ?: Eye(s.land.center.x, s.land.center.y, g.unit, 0f, Camera.TILT, Camera.REACH)) ?: return
        if (on) last = goal
        way = min(1f, way + dt / if (on) 1.7f else 1.15f); val f = from; val e = way * way * way * (way * (way * 6 - 15) + 10)
        val eye = if (f == null) goal else {
            // On zoome vers un point fixe ; entre deux vehicules, un petit bond laisse voir la ville.
            val even = abs(ln(goal.size / f.size)) < .5f; val far = hypot(goal.x - f.x, goal.y - f.y); val size = exp(lerp(ln(f.size), ln(goal.size), e) - if (even) min(1.1f, far / 420f) * sin(PI.toFloat() * e) else 0f)
            val w = if (even) e else ((1 / size - 1 / f.size) / (1 / goal.size - 1 / f.size)).coerceIn(0f, 1f)
            Eye(lerp(f.x, goal.x, w), lerp(f.y, goal.y, w), size, turn(f.turn + turn(goal.turn - f.turn) * e), lerp(f.lean, goal.lean, e), lerp(f.lens, goal.lens, e))
        }
        lens = eye.lens; g.hold(eye.x, eye.y, eye.size, eye.turn, eye.lean)
        if (way >= 1f) { from = null; if (!on) home = null }
    }
}
