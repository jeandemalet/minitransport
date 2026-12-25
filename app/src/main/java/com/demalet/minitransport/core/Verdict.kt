package com.demalet.minitransport.core

/** Ce qui a manque a la fin d'une partie : la cause la plus nette, en une phrase. gift : le signe qui l'illustre ; line : la ligne en cause, ou -1. */
class Verdict(val gift: Gift, val text: String, val line: Int = -1)

private fun some(n: Int, one: String, many: String) = if (n < 2) one else "$n $many"

/** Rien si personne n'a perdu. */
fun Sim.verdict(): Verdict? = if (state.phase != Phase.OVER || state.free) null else if (state.canal) drowned() else if (state.road) jammed() else crowded()

/** Rails : la station qui a deborde. */
private fun Sim.crowded(): Verdict? {
    val s = state.stations.firstOrNull { it.id == state.fatal } ?: return null
    val here = state.network.filter { s.id in it.stops }
    if (here.none { laid(it.id) }) return Verdict(Gift.LIGNE, "Aucune ligne ne passait par cette station")
    here.firstOrNull { l -> state.fleet.none { it.line == l.id } }?.let { return Verdict(Gift.TRAM, "Cette ligne n'avait pas de train", it.id) }
    if (tramsFree() > 0) return Verdict(Gift.TRAM, some(tramsFree(), "Une locomotive restait en réserve", "locomotives restaient en réserve"))
    if (wagonsFree() > 0) return Verdict(Gift.WAGON, some(wagonsFree(), "Un wagon restait en réserve", "wagons restaient en réserve"))
    if (lineFree() != null) return Verdict(Gift.LIGNE, "Une ligne restait à tracer")
    if (hubsFree() > 0 && !s.hub) return Verdict(Gift.POLE, "Une grande gare restait en réserve : elle double les places d'une station")
    if (metroFree() != null) return Verdict(Gift.METRO, "Un métro restait à tracer")
    // Ce que le reseau atteint depuis ici.
    val seen = hashSetOf(s.id); val todo = ArrayDeque(listOf(s.id))
    while (todo.isNotEmpty()) { val c = todo.removeFirst(); for (l in state.network) if (c in l.stops) for (n in l.stops) if (seen.add(n)) todo += n }
    val near = state.stations.filter { it.id in seen }.map { it.kind }.toSet(); val lost = s.waiting.filter { it !in near }
    if (lost.size * 3 > s.waiting.size) { val k = lost.groupingBy { it }.eachCount().maxBy { it.value }; return Verdict(Gift.LIGNE, "${some(k.value, "Un voyageur attendait", "voyageurs attendaient")} un ${k.key.label} qu'aucune ligne n'atteignait") }
    // Une ligne trop longue pour ses trains : on y attend trop.
    fun cars(l: Line) = state.fleet.filter { it.line == l.id }.sumOf { it.cars }
    val worst = here.filter { laid(it.id) }.maxByOrNull { it.stops.size / cars(it).coerceAtLeast(1).toFloat() }!!
    if (worst.stops.size >= 7 && worst.stops.size > 3.2f * cars(worst)) return Verdict(Gift.WAGON, "${worst.stops.size} arrêts pour ${some(cars(worst), "une seule voiture", "voitures")} : raccourcis cette ligne ou renforce-la", worst.id)
    if (here.size == 1) return Verdict(Gift.LIGNE, "Une seule ligne passait ici : une deuxième l'aurait soulagée", here[0].id)
    val top = s.waiting.groupingBy { it }.eachCount().maxByOrNull { it.value }
    if (top != null && top.value * 2 > s.waiting.size) return Verdict(Gift.LIGNE, "${top.value} voyageurs sur ${s.waiting.size} voulaient un ${top.key.label} : relie-le de plus près")
    if (!s.hub) return Verdict(Gift.POLE, "Trop de monde ici : une grande gare y double les places")
    return Verdict(Gift.TRAM, "Trop de monde partout : des lignes courtes passent plus souvent")
}

/** Routes : le batiment qui a deborde. */
private fun Sim.jammed(): Verdict? {
    val b = shop(state.fatal) ?: return null
    val homes = state.houses.filter { it.color == b.color }; val (tied, loose) = homes.partition { net.length(it.cell, b.cell) < 1e8f }
    if (tied.isEmpty()) return Verdict(Gift.ROUTE, "Aucune maison de sa couleur ne lui était reliée")
    if (loose.size > 1 || loose.size == 1 && tied.size < 4) return Verdict(Gift.ROUTE, some(loose.size, "Une maison de sa couleur n'était pas reliée", "maisons de sa couleur n'étaient pas reliées"))
    if (highwaysFree() > 0) return Verdict(Gift.AUTOROUTE, some(highwaysFree(), "Une autoroute restait en réserve", "autoroutes restaient en réserve"))
    val ids = tied.map { it.id }.toSet(); val out = state.cars.filter { !it.bike && !it.stopped && it.home in ids }
    // Des voitures arretees en route : la rue est pleine.
    if (out.size >= 4 && out.count { it.v < 14f } * 2 > out.size) {
        val mixed = out.flatMap { c -> c.way.zipWithNext { x, y -> Cell.key(x, y) } }.toSet().let { mine -> state.cars.any { c -> !c.stopped && !c.bike && c.home !in ids && c.way.zipWithNext { x, y -> Cell.key(x, y) }.any { it in mine } } }
        return if (mixed) Verdict(Gift.AUTOROUTE, "Les voitures étaient prises dans les bouchons : sépare les couleurs") else if (roundsFree() + lightsFree() > 0) Verdict(if (roundsFree() > 0) Gift.ROND else Gift.FEU, "Les voitures attendaient aux carrefours : ${if (roundsFree() > 0) "un rond-point" else "un feu"} restait en réserve") else Verdict(Gift.ROUTE, "Les voitures se gênaient : ouvre une deuxième rue vers ce bâtiment")
    }
    val far = tied.map { net.length(it.cell, b.cell) }.average()
    if (far > 620) return Verdict(Gift.AUTOROUTE, "Les maisons de sa couleur étaient loin : une autoroute raccourcit le trajet")
    if (tied.size < 4) return Verdict(Gift.ROUTE, "Trop peu de maisons pour lui : relie les nouvelles dès qu'elles naissent")
    return Verdict(Gift.ROND, "Trop de voitures par le même carrefour : multiplie les entrées de la ville")
}

/** Villes d'eau : la maison qui a deborde. */
private fun Sim.drowned(): Verdict? {
    val h = house(state.fatal) ?: return null; val lag = lagoon ?: return null; val gates = lag.gates(h)
    if (gates.isEmpty()) return Verdict(Gift.ROUTE, "Aucun canal ne passait devant cette maison")
    if (!lag.served(h)) return Verdict(Gift.ROUTE, "Aucun bateau de sa couleur ne pouvait l'atteindre")
    if (lag.vaposFree() > 0) return Verdict(Gift.VAPORETTO, some(lag.vaposFree(), "Un vaporetto restait en réserve", "vaporetti restaient en réserve"))
    val near = lag.ports(h.color).map { it.id }; val crew = state.vapos.count { it.at in near }; val same = state.houses.count { it.color == h.color }
    if (gates.all { currents!!.still(it) }) return Verdict(Gift.ROUTE, "Cette maison était au fond d'une impasse : en boucle, l'eau court et les bateaux filent")
    if (same > 4 * crew) return Verdict(Gift.VAPORETTO, "$same maisons pour ${some(crew, "un seul bateau", "bateaux")} : il en fallait un de plus")
    if (roadsFree() > 12) return Verdict(Gift.ROUTE, "Il restait ${roadsFree()} canaux à creuser : un raccourci aurait suffi")
    return Verdict(Gift.VAPORETTO, "La tournée était trop longue : un raccourci ou une deuxième boucle l'aurait coupée")
}
