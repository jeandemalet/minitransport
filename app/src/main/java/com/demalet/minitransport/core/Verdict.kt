package com.demalet.minitransport.core

/**
 * Ce qui a manque a la fin d'une partie, ou ce qui manque en ce moment : la cause la plus nette, en une phrase.
 * gift : le signe qui l'illustre ; line : la ligne en cause, ou -1 ; at : l'endroit de la carte.
 */
class Verdict(val gift: Gift, val text: String, val line: Int = -1, val at: V2? = null)

private fun some(n: Int, one: String, many: String) = if (n < 2) one else "$n $many"

/** Rien si personne n'a perdu. */
fun Sim.verdict(): Verdict? {
    if (state.phase != Phase.OVER || state.free) return null
    return if (state.canal) house(state.fatal)?.let { drowned(it) } else if (state.road) shop(state.fatal)?.let { jammed(it) } else state.stations.firstOrNull { it.id == state.fatal }?.let { crowded(it) }
}

/** En pause : le geste le plus utile a cet instant. Rien quand la ville va bien, ni en partie libre ou experte. */
fun Sim.advice(): Verdict? = if (state.phase != Phase.PLAY || state.free || state.hard) null else if (state.canal) steer() else if (state.road) unblock() else relieve()

// ------------------------------------------------------------ rails

/** Une ligne qui prend les rames et les wagons de la reserve. */
private fun takes(l: Line) = l.mode == Mode.TRAM || l.mode == Mode.METRO
private fun Sim.cars(l: Line) = state.fleet.filter { it.line == l.id }.sumOf { it.cars }
private fun Sim.bare() = "Cette ligne n'a pas de train : " + if (tramsFree() > 0) "tires-y une locomotive" else "prends-en un à une autre ligne"
/** Stations que l'on peut rejoindre d'ici, elle comprise. */
private fun Sim.within(s: Station): Set<Int> {
    val seen = hashSetOf(s.id); val todo = ArrayDeque(listOf(s.id))
    while (todo.isNotEmpty()) { val c = todo.removeFirst(); for (l in state.network) if (c in l.stops) for (n in l.stops) if (seen.add(n)) todo += n }
    return seen
}
/** Voyageurs d'une station que le reseau ne mene nulle part. */
private fun Sim.stranded(s: Station, seen: Set<Int> = within(s)): List<Place> { val near = state.stations.filter { it.id in seen }.map { it.kind }.toSet(); return s.waiting.filter { it !in near } }

/** La station qui a deborde, ou qui va deborder (live). */
private fun Sim.crowded(s: Station, live: Boolean = false): Verdict {
    fun say(g: Gift, now: String, past: String, line: Int = -1) = Verdict(g, if (live) now else past, line, s.pos)
    val here = state.network.filter { s.id in it.stops }; val rails = here.filter { laid(it.id) }
    if (rails.isEmpty()) return say(Gift.LIGNE, "Aucune ligne ne passe par cette station", "Aucune ligne ne passait par cette station")
    here.firstOrNull { l -> takes(l) && state.fleet.none { it.line == l.id } }?.let { return say(Gift.TRAM, bare(), "Cette ligne n'avait pas de train", it.id) }
    // Une ligne trop longue pour ses trains : on y attend trop.
    fun long(l: Line) = l.stops.size / cars(l).coerceAtLeast(1).toFloat()
    val worst = rails.maxByOrNull(::long)!!; val pull = rails.filter(::takes).maxByOrNull(::long); val hook = rails.filter { l -> takes(l) && state.fleet.any { it.line == l.id && room(it) } }.maxByOrNull(::long)
    if (tramsFree() > 0 && (!live || pull != null)) return say(Gift.TRAM, "Une locomotive attend en réserve : pose-la sur cette ligne", some(tramsFree(), "Une locomotive restait en réserve", "locomotives restaient en réserve"), if (live) pull!!.id else -1)
    if (wagonsFree() > 0 && (!live || hook != null)) return say(Gift.WAGON, "Un wagon attend en réserve : accroche-le à cette ligne", some(wagonsFree(), "Un wagon restait en réserve", "wagons restaient en réserve"), if (live) hook!!.id else -1)
    if (!live && lineFree() != null) return say(Gift.LIGNE, "", "Une ligne restait à tracer")
    if (hubsFree() > 0 && !s.hub) return say(Gift.POLE, "Une grande gare attend en réserve : pose-la ici, elle double les places", "Une grande gare restait en réserve : elle double les places d'une station")
    if (metroFree() != null) return say(Gift.METRO, "Un métro attend d'être tracé : fais-le passer ici", "Un métro restait à tracer")
    val lost = stranded(s)
    if (lost.size * 3 > s.waiting.size) { val k = lost.groupingBy { it }.eachCount().maxBy { it.value }
        return say(Gift.LIGNE, "${some(k.value, "Un voyageur attend", "voyageurs attendent")} un ${k.key.label} qu'aucune ligne n'atteint", "${some(k.value, "Un voyageur attendait", "voyageurs attendaient")} un ${k.key.label} qu'aucune ligne n'atteignait") }
    if (worst.stops.size >= 7 && worst.stops.size > 3.2f * cars(worst)) return "${worst.stops.size} arrêts pour ${some(cars(worst), "une seule voiture", "voitures")} : raccourcis cette ligne ou renforce-la".let { say(Gift.WAGON, it, it, worst.id) }
    if (here.size == 1) return say(Gift.LIGNE, "Une seule ligne passe ici : une deuxième la soulagerait", "Une seule ligne passait ici : une deuxième l'aurait soulagée", here[0].id)
    val top = s.waiting.groupingBy { it }.eachCount().maxByOrNull { it.value }
    if (top != null && top.value * 2 > s.waiting.size) return say(Gift.LIGNE, "${top.value} voyageurs sur ${s.waiting.size} veulent un ${top.key.label} : relie-le de plus près", "${top.value} voyageurs sur ${s.waiting.size} voulaient un ${top.key.label} : relie-le de plus près")
    if (!s.hub) return say(Gift.POLE, "Trop de monde ici : prends une grande gare ce soir, elle double les places", "Trop de monde ici : une grande gare y double les places")
    return "Trop de monde partout : des lignes courtes passent plus souvent".let { say(Gift.TRAM, it, it) }
}

private fun Sim.relieve(): Verdict? {
    val st = state.stations; fun full(s: Station) = s.waiting.size / room(s).toFloat()
    st.filter { it.overload > 0f || full(it) > .8f }.maxByOrNull { it.overload * 9f + full(it) }?.let { return crowded(it, true) }
    val rails = state.network.filter { laid(it.id) && it.stops.size > 1 }
    rails.firstOrNull { l -> takes(l) && state.fleet.none { it.line == l.id } }?.let { return Verdict(Gift.TRAM, bare(), it.id, station(it.stops[0]).pos) }
    st.firstOrNull { s -> state.time - s.born > 6f && state.network.none { s.id in it.stops } }?.let { return Verdict(Gift.LIGNE, "Aucune ligne ne passe par cette station", -1, it.pos) }
    // Le meme but manque a plusieurs : une ligne isolee des autres.
    st.map { it to stranded(it) }.filter { it.second.size >= 3 }.maxByOrNull { it.second.size }?.let { (s, lost) -> val k = lost.groupingBy { it }.eachCount().maxBy { it.value }
        return Verdict(Gift.LIGNE, "${some(k.value, "Un voyageur attend", "voyageurs attendent")} un ${k.key.label} qu'aucune ligne n'atteint", -1, s.pos) }
    // Le materiel dort : la ligne qui en a le plus besoin.
    fun need(l: Line) = (l.stops.sumOf { station(it).waiting.size } + l.stops.size) / cars(l).coerceAtLeast(1).toFloat()
    val worst = rails.filter(::takes).maxByOrNull(::need)
    if (worst != null) { val p = station(worst.stops.maxBy { station(it).waiting.size }).pos
        if (tramsFree() > 0) return Verdict(Gift.TRAM, "Une locomotive attend en réserve : pose-la sur cette ligne", worst.id, p)
        if (wagonsFree() > 0 && state.fleet.any { it.line == worst.id && room(it) }) return Verdict(Gift.WAGON, "Un wagon attend en réserve : accroche-le à cette ligne", worst.id, p) }
    if (hubsFree() > 0) st.filter { !it.hub }.maxByOrNull { s -> s.waiting.size + 2 * state.network.count { s.id in it.stops } }?.let { return Verdict(Gift.POLE, "Une grande gare attend en réserve : cette station est la plus chargée", -1, it.pos) }
    if (metroFree() != null) return Verdict(Gift.METRO, "Un métro attend d'être tracé : relie deux quartiers éloignés")
    if (planesFree() > 0 && airFree() > 0) return Verdict(Gift.TERMINAL, "Un aéroport attend en réserve : pose-le loin des autres")
    return null
}

// ------------------------------------------------------------ routes

/** Le batiment qui a deborde, ou qui va deborder (live). */
private fun Sim.jammed(b: Shop, live: Boolean = false): Verdict {
    fun say(g: Gift, now: String, past: String) = Verdict(g, if (live) now else past, -1, b.body)
    val homes = state.houses.filter { it.color == b.color }; val (tied, loose) = homes.partition { net.length(it.cell, b.cell) < 1e8f }
    if (tied.isEmpty()) return say(Gift.ROUTE, "Aucune maison de sa couleur ne lui est reliée", "Aucune maison de sa couleur ne lui était reliée")
    if (loose.size > 1 || loose.size == 1 && tied.size < 4) return say(Gift.ROUTE, some(loose.size, "Une maison de sa couleur n'est pas reliée", "maisons de sa couleur ne sont pas reliées"), some(loose.size, "Une maison de sa couleur n'était pas reliée", "maisons de sa couleur n'étaient pas reliées"))
    if (highwaysFree() > 0) return say(Gift.AUTOROUTE, "Une autoroute attend en réserve : amène-la jusqu'ici", some(highwaysFree(), "Une autoroute restait en réserve", "autoroutes restaient en réserve"))
    val ids = tied.map { it.id }.toSet(); val out = state.cars.filter { !it.bike && !it.stopped && it.home in ids }
    // Des voitures arretees en route : la rue est pleine.
    if (out.size >= 4 && out.count { it.v < 14f } * 2 > out.size) {
        val mixed = out.flatMap { c -> c.way.zipWithNext { x, y -> Cell.key(x, y) } }.toSet().let { mine -> state.cars.any { c -> !c.stopped && !c.bike && c.home !in ids && c.way.zipWithNext { x, y -> Cell.key(x, y) }.any { it in mine } } }
        if (mixed) return say(Gift.AUTOROUTE, "Ses voitures sont prises dans les bouchons : sépare les couleurs", "Les voitures étaient prises dans les bouchons : sépare les couleurs")
        if (roundsFree() + lightsFree() == 0) return say(Gift.ROUTE, "Ses voitures se gênent : ouvre une deuxième rue vers ce bâtiment", "Les voitures se gênaient : ouvre une deuxième rue vers ce bâtiment")
        val round = roundsFree() > 0; val what = if (round) "un rond-point" else "un feu"
        return say(if (round) Gift.ROND else Gift.FEU, "Ses voitures attendent aux carrefours : $what y aiderait", "Les voitures attendaient aux carrefours : $what restait en réserve")
    }
    val far = tied.map { net.length(it.cell, b.cell) }.average()
    if (far > 620) return say(Gift.AUTOROUTE, "Les maisons de sa couleur sont loin : raccourcis leur trajet", "Les maisons de sa couleur étaient loin : une autoroute raccourcit le trajet")
    if (tied.size < 4) return "Trop peu de maisons pour lui : relie les nouvelles dès qu'elles naissent".let { say(Gift.ROUTE, it, it) }
    return "Trop de voitures par le même carrefour : multiplie les entrées de la ville".let { say(Gift.ROND, it, it) }
}

private fun Sim.unblock(): Verdict? {
    state.shops.filter { it.overload > 0f || it.pins >= Sim.SHOP_ROOM - 1 }.maxByOrNull { it.overload * 20f + it.pins }?.let { return jammed(it, true) }
    val loose = state.houses.filter { h -> state.time - h.born > 6f && state.shops.any { it.color == h.color } && state.shops.none { it.color == h.color && net.length(h.cell, it.cell) < 1e8f } }
    if (loose.isNotEmpty()) return Verdict(Gift.ROUTE, some(loose.size, "Une maison ne mène à aucun bâtiment de sa couleur", "maisons ne mènent à aucun bâtiment de leur couleur"), -1, loose[0].pos)
    // La rue la plus chargee, si quelque chose en reserve peut l'aider.
    val (e, heat) = strain.streets().maxByOrNull { it.value }?.toPair() ?: return null; if (heat < .45f) return null
    val (a, b) = Cell.ends(e); val mid = (Cell.pos(a) + Cell.pos(b)) * .5f
    if (highwaysFree() > 0) return Verdict(Gift.AUTOROUTE, "Une autoroute attend en réserve : elle passerait au-dessus de ce bouchon", -1, mid)
    val node = listOf(a, b).firstOrNull { net.meets(it) && it !in state.rounds && it !in state.lights } ?: return null
    if (roundsFree() > 0 && roomy(node)) return Verdict(Gift.ROND, "Un rond-point attend en réserve : ce carrefour en a besoin", -1, Cell.pos(node))
    if (lightsFree() > 0) return Verdict(Gift.FEU, "Un feu attend en réserve : ce carrefour en a besoin", -1, Cell.pos(node))
    return null
}

// ------------------------------------------------------------ villes d'eau

/** La maison qui a deborde, ou qui va deborder (live). */
private fun Sim.drowned(h: House, live: Boolean = false): Verdict? {
    val lag = lagoon ?: return null; val gates = lag.gates(h)
    fun say(g: Gift, now: String, past: String) = Verdict(g, if (live) now else past, -1, h.pos)
    if (gates.isEmpty()) return say(Gift.ROUTE, "Aucun canal ne passe devant cette maison", "Aucun canal ne passait devant cette maison")
    if (!lag.served(h)) return say(Gift.ROUTE, "Aucun bateau de sa couleur ne peut l'atteindre", "Aucun bateau de sa couleur ne pouvait l'atteindre")
    if (lag.vaposFree() > 0) return say(Gift.VAPORETTO, "Un vaporetto attend en réserve : pose-le sur le lieu de sa couleur", some(lag.vaposFree(), "Un vaporetto restait en réserve", "vaporetti restaient en réserve"))
    val near = lag.ports(h.color).map { it.id }; val crew = state.vapos.count { it.at in near }; val same = state.houses.count { it.color == h.color }
    if (gates.all { currents!!.still(it) }) return say(Gift.ROUTE, "Cette maison est au fond d'une impasse : en boucle, l'eau court et les bateaux filent", "Cette maison était au fond d'une impasse : en boucle, l'eau court et les bateaux filent")
    if (same > 4 * crew) return say(Gift.VAPORETTO, "$same maisons pour ${some(crew, "un seul bateau", "bateaux")} : prends un vaporetto ce soir", "$same maisons pour ${some(crew, "un seul bateau", "bateaux")} : il en fallait un de plus")
    if (roadsFree() > 12) return say(Gift.ROUTE, "Il reste ${roadsFree()} canaux à creuser : un raccourci suffirait", "Il restait ${roadsFree()} canaux à creuser : un raccourci aurait suffi")
    return say(Gift.VAPORETTO, "La tournée est trop longue : un raccourci ou une deuxième boucle la couperait", "La tournée était trop longue : un raccourci ou une deuxième boucle l'aurait coupée")
}

private fun Sim.steer(): Verdict? {
    val lag = lagoon ?: return null; val homes = state.houses
    homes.filter { it.overload > 0f || it.pins >= Sim.HOUSE_ROOM - 1 }.maxByOrNull { it.overload * 20f + it.pins }?.let { return drowned(it, true) }
    val dry = homes.filter { state.time - it.born > 6f && !lag.served(it) }
    if (dry.isNotEmpty()) return Verdict(Gift.ROUTE, some(dry.size, "Aucun bateau de sa couleur n'atteint cette maison", "maisons n'ont aucun bateau de leur couleur"), -1, dry[0].pos)
    if (lag.vaposFree() > 0) state.shops.maxByOrNull { b -> homes.filter { it.color == b.color }.sumOf { 1 + it.pins } / (1f + state.vapos.count { it.at == b.id }) }?.let { return Verdict(Gift.VAPORETTO, "Un vaporetto attend en réserve : pose-le sur ce lieu", -1, it.body) }
    val calm = homes.filter { h -> lag.gates(h).all { currents!!.still(it) } }
    if (calm.size >= 3 && calm.size * 2 > homes.size) return Verdict(Gift.ROUTE, "L'eau dort devant ${calm.size} maisons : ouvre le canal aux deux bouts, elle se mettra à courir", -1, calm.maxBy { it.pins }.pos)
    return null
}
