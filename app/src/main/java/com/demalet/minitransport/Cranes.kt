package com.demalet.minitransport

import com.demalet.minitransport.core.*
import kotlin.math.*

/** Conteneur vu d'en haut, et pas des piles, en unites de monde. */
const val BOX_L = 15.5f
const val BOX_W = 11f
const val STACK_X = 17.5f
const val STACK_Y = 13f

/**
 * Une grue et ses mouvements : elle va chercher, descend, accroche, leve, porte, pose. Le conteneur touche sa place
 * exactement sur sa note. Le portique roule le long du quai.
 */
class Crane(val station: Station, val idle: V2) {
    /** goal : ou va le conteneur. */
    class Job(val kind: Place, val from: () -> V2, val to: () -> V2, val t0: Float, val t1: Float, val goal: Goal)
    enum class Goal { SHIP, YARD }

    val jobs = ArrayDeque<Job>()
    var head = idle; private set
    /** 1 en haut, 0 au sol. */
    var high = 1f; private set
    var load: Place? = null; private set
    /** Fleche du portique : relevee sans navire, abaissee des qu'il accoste. */
    var boom = 0f
    private var start = idle
    private var from = 1f
    private var on: Job? = null
    /** Dernier choc au sol, pour la poussiere et le rebond. */
    var landed = -9f; private set

    private fun ease(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * t * (t * (6 * t - 15) + 10) }
    private fun sweep(a: V2, b: V2, k: Float) = a + (b - a) * k

    /** busy : navire a quai, la fleche s'abaisse. */
    fun tick(clock: Float, dt: Float, busy: Boolean) {
        boom += ((if (busy) 1f else 0f) - boom) * min(1f, dt * 2.2f)
        var j = jobs.firstOrNull()
        while (j != null && clock >= j.t1) { head = j.to(); high = 0f; load = null; landed = j.t1; on = null; jobs.removeAt(0); j = jobs.firstOrNull() }
        if (j == null || clock < j.t0) {
            // Au repos : le crochet remonte, puis la grue revient a sa place.
            high = min(1f, high + dt * 4f)
            if (j == null && clock - landed > 1.3f) head = sweep(head, idle, min(1f, dt * 1.6f))
            return
        }
        if (on !== j) { on = j; start = head; from = high }
        val x = (clock - j.t0) / (j.t1 - j.t0); val a = j.from(); val b = j.to()
        // Le trajet commence pendant la levee et finit pendant la descente : aucun arret sec.
        if (x < .28f) {
            val k = x / .28f
            head = sweep(start, a, ease(min(1f, k * 1.25f)))
            high = if (k < .5f) max(from, min(1f, from + k * 2f)) else 1f - ease((k - .5f) * 2f)
            load = null
        } else {
            head = if (x < .4f) a else sweep(a, b, ease((x - .4f) / .42f))
            high = if (x < .46f) ease((x - .28f) / .18f) else if (x < .8f) 1f else 1f - ease((x - .8f) / .2f).let { it * it }
            load = j.kind
        }
    }
}

/** Toutes les grues d'un port, et ce que l'image doit cacher tant qu'un conteneur est en l'air. */
class Cranes(private val s: Sim) {
    private val all = LinkedHashMap<Pair<Int, Int>, Crane>()
    private val turn = HashMap<Int, Int>()
    val list: Collection<Crane> get() = all.values

    /** Pile de conteneurs qui attendent un train : a droite de l'arret, douze au sol puis un second etage. */
    fun yard(st: Station, i: Int) = st.pos + V2(41f + (i % 12) / 3 * STACK_X, (i % 3 - 1) * STACK_Y)
    /** Exports qui attendent un navire, a gauche. */
    fun stock(st: Station, i: Int) = i.coerceIn(0, 11).let { st.pos + V2(-41f - it / 3 * STACK_X, (it % 3 - 1) * STACK_Y) }
    fun onShip(k: Ship, i: Int): V2 { val (p, d) = s.shipPos(k); return p + d * k.slot(i).x + d.perp() * k.slot(i).y }

    private fun crane(st: Station) = get(st, if (st.cranes > 1) (turn[st.id] ?: 0).also { turn[st.id] = 1 - it } else 0)
    private fun get(st: Station, n: Int) = all.getOrPut(st.id to n) { V2(st.x + (if (n == 0) 34f else -48f), s.shore(st).edge(st.x) - s.shore(st).sea * 22f).let { Crane(st, it) } }
    private fun add(c: Crane, k: Place, from: () -> V2, to: () -> V2, t0: Float, t1: Float, g: Crane.Goal) {
        c.jobs += Crane.Job(k, from, to, min(t1 - .05f, max(t0, c.jobs.lastOrNull()?.t1 ?: 0f)), t1, g)
    }

    /** now, t : depart du geste et instant de la note. */
    fun on(e: Event, now: Float, t: Float) {
        fun st(id: Int) = s.state.stations.firstOrNull { it.id == id }
        when (e) {
            is Event.Lift -> {
                val x = st(e.station) ?: return; val k = s.ship(e.ship) ?: return
                if (e.way < 0) yard(x, e.slot).let { b -> add(crane(x), e.kind, { onShip(k, e.seat) }, { b }, now, t, Crane.Goal.YARD) }
                else stock(x, e.slot).let { a -> add(crane(x), e.kind, { a }, { onShip(k, e.seat) }, now, t, Crane.Goal.SHIP) }
            }
            else -> Unit
        }
    }
    /** Conteneurs encore en l'air vers cette destination : on ne les dessine pas deja poses. */
    fun flying(st: Station, g: Crane.Goal) = all.values.sumOf { c -> if (c.station === st) c.jobs.count { it.goal == g } else 0 }
    fun shocks(st: Station) = all.values.filter { it.station === st }.maxOfOrNull { it.landed } ?: -9f

    fun tick(clock: Float, dt: Float) {
        for (st in s.docks()) for (n in 0 until st.cranes) get(st, n)
        val docked = s.state.ships.filter { it.phase == 1 || it.phase == 0 && it.path!!.length - it.s < 60f }.map { it.dock }
        for (c in all.values) c.tick(clock, dt, c.station.id in docked)
    }
}
