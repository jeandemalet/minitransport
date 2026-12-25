package com.demalet.minitransport

import com.demalet.minitransport.core.*

// Vitrines de l'accueil : une petite ville qui vit derriere son nom, une par jeu.

/** Petit reseau qui vit tout seul derriere le nom de la ville. */
internal fun postcard(id: String, seed: Long): Sim = Sim(id, seed).also { s ->
    s.state.bridges = 99; s.state.tunnels = 99; s.state.lines = 3; s.state.trams = 5; s.state.wagons = 3
    s.state.time = Sim.DAY * 2.2f; s.state.day = 2
    var n = 0
    while (s.state.stations.size < 10 && n++ < 60) { s.state.nextStation = 0f; s.step(.02f) }
    val left = s.state.stations.toMutableList()
    fun tour(count: Int) {
        val a = left.minByOrNull { it.x + it.y } ?: return
        left -= a
        var l: Line? = null; var end = a
        repeat(count) { val b = left.minByOrNull { it.pos.dist(end.pos) } ?: return@repeat; left -= b; if (l == null) l = s.open(end.id, b.id) else s.extend(l!!, true, b.id); end = b }
        l?.let { s.addTram(it.id) }
        left += end
    }
    tour(4); tour(3); tour(3)
    s.state.fleet.firstOrNull()?.let { s.addWagon(it); s.addWagon(it) }
}
/** La meme vitrine pour les routes : trois couleurs, leurs maisons, une autoroute. */
internal fun suburb(id: String, seed: Long): Sim = Sim.of(Game.ROAD, id, seed).also { s ->
    s.state.run { bridges = 99; tunnels = 99; roadStock = 900; highwayStock = 1; time = Sim.DAY * 2.2f; day = 4 }
    var n = 0
    while ((s.state.houses.size < 12 || s.state.shops.size < 3) && n++ < 60) { s.state.nextHouse = 0f; s.step(.02f) }
    for (h in s.state.houses) s.state.shops.filter { it.color == h.color }.minByOrNull { it.pos.dist(h.pos) }?.let { s.link(h.cell, it.cell) }
    s.state.houses.maxByOrNull { h -> s.state.shops.filter { it.color == h.color }.minOfOrNull { it.pos.dist(h.pos) } ?: 0f }?.let { h -> s.state.shops.firstOrNull { it.color == h.color }?.let { s.addHighway(h.cell, it.cell) } }
}

/** Vitrine des villes d'eau : trois lieux, leurs palais, et une ligne de vaporetto. */
internal fun haven(id: String, seed: Long): Sim = Sim.of(Game.PORT, id, seed).also { s ->
    s.state.run { roadStock = 900; pierStock = 1; vapoStock = 2; time = Sim.DAY * 2.2f; day = 4 }
    var n = 0
    while ((s.state.houses.size < 10 || s.state.shops.size < 3) && n++ < 60) { s.state.nextHouse = 0f; s.step(.02f) }
    for (h in s.state.houses) s.serve(h)
    s.lagoon?.let { l ->
        for (i in 0..3) l.loose(0)?.let(s::pave) ?: break
        // Un canal en remplace parfois un autre : seconde passe pour les palais qui l'ont perdu.
        for (h in s.state.houses) s.serve(h)
        l.advise()?.let(l::add); for (b in s.state.shops.take(2)) l.launch(b) }
    s.events.clear()
}
