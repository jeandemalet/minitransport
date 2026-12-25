package com.demalet.minitransport

import com.demalet.minitransport.core.*
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cartes de l'accueil : dans chaque ville, quel que soit le tirage, une petite ville complete et reliee. */
class VitrineTest {
    @Test fun vitrines() {
        val faults = ArrayList<String>()
        for (g in Game.entries) for (c in cities(g)) for (seed in 1L..6L) {
            val s = when (g) { Game.RAIL -> postcard(c.id, seed); Game.ROAD -> suburb(c.id, seed); Game.PORT -> haven(c.id, seed) }
            val name = "$g ${c.id} $seed"
            if (g == Game.RAIL) { if (s.state.stations.size < 8 || s.state.network.size < 3 || s.state.fleet.size < 3) faults += "$name : ${s.state.stations.size} stations, ${s.state.network.size} lignes, ${s.state.fleet.size} trams" }
            else { if (s.state.shops.size < 2 || s.state.houses.size < 6) faults += "$name : ${s.state.shops.size} lieux, ${s.state.houses.size} maisons"
                val alone = s.state.houses.count { h -> s.state.shops.none { it.color == h.color && s.lagoon?.served(h) ?: (s.net.length(h.cell, it.cell) < 1e8f) } }
                if (alone > 0) faults += "$name : $alone maisons sans route sur ${s.state.houses.size}" }
        }
        faults.forEach { println("VITRINE $it") }; println("VITRINE total ${faults.size}")
        assertTrue(faults.take(5).joinToString(), faults.isEmpty())
    }

    /** Meme si le joueur tarde a relier, aucune maison ni aucun lieu ne nait mure par ses voisins. */
    @Test fun personneMure() {
        val lost = ArrayList<String>()
        for (g in listOf(Game.PORT, Game.ROAD)) for (c in cities(g)) for (seed in 1L..2L) {
            val s = Sim.of(g, c.id, seed); s.state.roadStock = 99999; s.state.bridges = 99; s.state.tunnels = 99
            var n = 0
            while (s.state.houses.size < 34 && n++ < 300) { s.state.time = maxOf(s.state.time, Sim.DAY * n / 40f); s.state.nextHouse = 0f; s.step(.02f); for (h in s.state.houses) h.pins = 0; for (b in s.state.shops) { b.pins = 0; b.overload = 0f } }
            if (s.state.houses.size < 30) lost += "$g ${c.id} $seed : ${s.state.houses.size} maisons seulement"
            for (h in s.state.houses) { val near = if (g == Game.PORT) listOf(h.cell + 64, h.cell + 1, h.cell - 1, h.cell - 64) else listOf(h.cell)
                if (s.state.shops.filter { it.color == h.color }.none { b -> s.way(near, b.cell) != null }) lost += "$g ${c.id} $seed ${h.cell}" }
        }
        assertTrue(lost.take(5).joinToString(), lost.isEmpty())
    }
}
