package com.demalet.minitransport.core

import kotlin.math.*

/** Ou la ville coince : une memoire des dernieres secondes de jeu, que la carte montre en pause. */
class Strain(private val g: Sim) {
    private val heat = HashMap<Long, Float>()
    private val runs = HashMap<Int, Long>()
    private var due = 0f

    fun step(dt: Float) { due += dt; if (due >= EVERY) { sample(due); due = 0f } }

    private fun sample(d: Float) {
        if (!g.state.road) { for (t in g.state.fleet) pass(t); for (s in g.state.stations) crowd(s, d); return }
        // Rues et canaux : combien de voitures y restent arretees, en moyenne.
        val fade = exp(-d / SPAN); val i = heat.entries.iterator()
        while (i.hasNext()) { val e = i.next(); if (e.value < .02f) i.remove() else e.setValue(e.value * fade) }
        if (g.state.canal) for (v in g.state.vapos) wait(v.boat, d) else for (c in g.state.cars) if (!c.bike) wait(c, d)
    }
    private fun wait(c: Car, d: Float) {
        if (c.stopped || c.i + 1 >= c.way.size) return
        val slow = 1f - c.v / 40f; if (slow > 0f) heat.merge(Cell.key(c.way[c.i], c.way[c.i + 1]).toLong(), slow * d / SPAN, Float::plus)
    }
    /** Une voiture attend devant la porte que la rue se libere. */
    fun hold(a: Int, b: Int) { heat.merge(Cell.key(a, b).toLong(), .1f / SPAN, Float::plus) }
    /** Rails : une rame qui part pleine en laissant du monde a quai charge son troncon ; une rame qui emmene tout le monde le soulage. */
    private fun pass(t: Tram) {
        if (t.stopped || flies(t.line) || t.line == SEA) return
        val k = seg(t.line, t.from, t.to); if (runs.put(t.id, k) == k) return
        val s = g.state.stations.firstOrNull { it.id == t.from } ?: return
        val left = if (t.riders.size < t.capacity) 0f else min(1f, s.waiting.size / (.7f * g.room(s)))
        heat[k] = (heat[k] ?: 0f) * .6f + left * .4f
    }
    /** Une foule qui attend une rame trop rare : la voie qu'elle prendrait chauffe, jusqu'a ce qu'on vienne la chercher. */
    private fun crowd(s: Station, d: Float) {
        val over = s.waiting.size / g.room(s).toFloat() - .75f; if (over <= 0f) return
        val (l, n) = g.wanted(s) ?: return; if (flies(l.id) || l.id == SEA) return
        val k = seg(l.id, s.id, n); val x = heat[k] ?: 0f; if (x < 1f) heat[k] = min(1f, x + min(1f, 2f * over) * d / 9f)
    }
    private fun seg(l: Int, a: Int, b: Int) = l * 1_000_000_000_000L + min(a, b) * 1_000_000L + max(a, b)

    /** Rues chargees : troncon et intensite, de 0 a 1. */
    fun streets(): Map<Int, Float> = heat.entries.mapNotNull { (k, v) -> val x = level((v - .2f) / 1.1f); if (x > 0f && Cell.ends(k.toInt()).let { (a, b) -> g.net.has(a, b) }) k.toInt() to x else null }.toMap()
    /** Troncon i de la ligne : intensite, de 0 a 1. */
    fun rail(l: Line, i: Int): Float = level(((heat[seg(l.id, l.stops[i], l.stops[(i + 1) % l.stops.size])] ?: 0f) - .2f) / .6f)
    private fun level(x: Float) = x.coerceIn(0f, 1f)

    companion object { private const val EVERY = .25f; /** Duree de la memoire, en secondes de jeu. */ private const val SPAN = 18f }
}
