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
    return if (state.road) shop(state.fatal)?.let { jammed(it) } else state.stations.firstOrNull { it.id == state.fatal }?.let { crowded(it) }
}

/** En pause : le geste le plus utile a cet instant. Rien quand la ville va bien, ni en partie libre ou experte. */
fun Sim.advice(): Verdict? = if (state.phase != Phase.PLAY || state.free || state.hard) null else if (state.road) unblock() else relieve()

/** Un exploit annonce et encore en jeu : la pause ne conseille pas ce qui le ferait perdre. */
private fun Sim.vowed(f: Feat) = feat == f && featOpen && !honored && !state.feat && !featLost
private fun Sim.wagonsIdle() = if (vowed(Feat.LEGER)) 0 else wagonsFree()
private fun Sim.highways(live: Boolean = true) = if (live && vowed(Feat.RUES)) 0 else highwaysFree()
private fun Sim.rounds(live: Boolean = true) = if (live && vowed(Feat.FLUIDE)) 0 else roundsFree()
private fun Sim.lights(live: Boolean = true) = if (live && vowed(Feat.FLUIDE)) 0 else lightsFree()
private fun Sim.lineIdle() = lineFree().takeIf { !vowed(Feat.TRIO) || state.network.count { it.id < TRAMS } < 3 }

// ------------------------------------------------------------ rails

/** Une ligne qui prend les rames et les wagons de la reserve. */
private fun takes(l: Line) = l.mode == Mode.TRAM || l.mode == Mode.METRO
private fun Sim.cars(l: Line) = state.fleet.filter { it.line == l.id }.sumOf { it.cars }
private fun Sim.bare() = "Cette ligne n'a pas de train : " + if (tramsFree() > 0) "pose-lui une locomotive" else "prends-en un à une autre ligne"
/** Le moyen propre a la ville, tant qu'il dort en reserve. */
private fun Sim.rare() = specialFree()?.takeIf { special != null }
/** Stations que l'on peut rejoindre d'ici, elle comprise. */
private fun Sim.within(s: Station): Set<Int> {
    val seen = hashSetOf(s.id); val todo = ArrayDeque(listOf(s.id))
    while (todo.isNotEmpty()) { val c = todo.removeFirst(); for (l in state.network) if (c in l.stops && !bare(l)) for (n in l.stops) if (seen.add(n)) todo += n }
    return seen
}
/** Voyageurs d'une station que le reseau ne mene nulle part. */
private fun Sim.stranded(s: Station, seen: Set<Int> = within(s)): List<Place> { val near = state.stations.filter { it.id in seen }.map { it.kind }.toSet(); return s.waiting.filter { it !in near } }

/** La station qui a deborde, ou qui va deborder (live). */
private fun Sim.crowded(s: Station, live: Boolean = false): Verdict {
    fun say(g: Gift, now: String, past: String, line: Int = -1) = Verdict(g, if (live) now else past, line, s.pos)
    val here = state.network.filter { s.id in it.stops }; val rails = here.filter { laid(it.id) }
    if (rails.isEmpty() && here.isNotEmpty()) return say(Gift.LIGNE, "Trop de monde pour un seul moyen de transport : amène aussi une ligne ici", "Trop de monde ici sans aucune ligne de trains")
    if (rails.isEmpty()) return say(Gift.LIGNE, "Aucune ligne ne passe par cette station", "Aucune ligne ne passait par cette station")
    here.firstOrNull { l -> takes(l) && state.fleet.none { it.line == l.id } }?.let { return say(Gift.TRAM, bare(), "Cette ligne n'avait pas de train", it.id) }
    // Une ligne trop longue pour ses trains : on y attend trop.
    fun long(l: Line) = l.stops.size / cars(l).coerceAtLeast(1).toFloat()
    val worst = rails.maxByOrNull(::long)!!; val pull = rails.filter(::takes).maxByOrNull(::long); val hook = rails.filter { l -> takes(l) && state.fleet.any { it.line == l.id && room(it) } }.maxByOrNull(::long)
    // L'anneau tourne : la grande gare l'arrete tout de suite, une rame de plus mettrait un tour a venir.
    if (live && s.overload > 0f && hubsFree() > 0 && !s.hub) return say(Gift.POLE, "Une grande gare attend en réserve : pose-la ici, 14 places au lieu de 6", "")
    if (live && lineIdle() != null && tramsFree() > 0 && rails.size == 1) return say(Gift.LIGNE, "Une ligne et sa locomotive attendent : fais-la passer ici", "")
    if (tramsFree() > 0 && (!live || pull != null)) return say(Gift.TRAM, "Une locomotive attend en réserve : pose-la sur cette ligne", some(tramsFree(), "Une locomotive restait en réserve", "locomotives restaient en réserve"), if (live) pull!!.id else -1)
    if ((if (live) wagonsIdle() else wagonsFree()) > 0 && (!live || hook != null)) return say(Gift.WAGON, "Un wagon attend en réserve : accroche-le à cette ligne", some(wagonsFree(), "Un wagon restait en réserve", "wagons restaient en réserve"), if (live) hook!!.id else -1)
    if (hubsFree() > 0 && !s.hub) return say(Gift.POLE, "Une grande gare attend en réserve : pose-la ici, 14 places au lieu de 6", "Une grande gare restait en réserve : elle offre 14 places au lieu de 6")
    if (metroFree() != null) return say(Gift.METRO, "Un métro attend d'être tracé : fais-le passer ici", "Un métro restait à tracer")
    rare()?.takeIf { id -> state.stations.any { it.id != s.id && fits(id, s.id, it.id) } }?.let { return say(special!!, "Un autre moyen de transport attend d'être tracé : fais-le passer ici", "Un autre moyen de transport restait à tracer") }
    val lost = stranded(s)
    if (lost.size * 3 > s.waiting.size) { val k = lost.groupingBy { it }.eachCount().maxBy { it.value }
        return say(Gift.LIGNE, "${some(k.value, "Un voyageur attend", "voyageurs attendent")} ${k.key.one} : aucune ligne n'y mène d'ici", "${some(k.value, "Un voyageur attendait", "voyageurs attendaient")} ${k.key.one} : aucune ligne n'y menait d'ici") }
    if (!live && lineFree() != null) return say(Gift.LIGNE, "", "Une ligne restait à tracer")
    if (worst.stops.size >= 7 && worst.stops.size > 3.2f * cars(worst)) return "${worst.stops.size} arrêts pour ${some(cars(worst), "une seule voiture", "voitures")} : retires-en, ou prends un train à une autre ligne".let { say(Gift.WAGON, it, it, worst.id) }
    if (here.size == 1) return say(Gift.LIGNE, "Une seule ligne passe ici : fais-y passer aussi une autre", "Une seule ligne passait ici : une deuxième l'aurait soulagée", here[0].id)
    val top = s.waiting.groupingBy { it }.eachCount().maxByOrNull { it.value }
    if (top != null && top.value * 2 > s.waiting.size) return say(Gift.LIGNE, "${top.value} voyageurs sur ${s.waiting.size} veulent ${top.key.one} : relie-${top.key.it} de plus près", "${top.value} voyageurs sur ${s.waiting.size} voulaient ${top.key.one} : relie-${top.key.it} de plus près")
    if (!s.hub) return say(Gift.POLE, "Trop de monde ici : garde la prochaine grande gare pour cette station", "Trop de monde ici : une grande gare y offre 14 places au lieu de 6")
    return "Trop de monde partout : sur une ligne courte, les trains repassent plus vite".let { say(Gift.TRAM, it, it) }
}

private fun Sim.relieve(): Verdict? {
    val st = state.stations; fun full(s: Station) = s.waiting.size / room(s).toFloat()
    st.filter { it.overload > 0f || full(it) > .8f }.maxByOrNull { it.overload * 9f + full(it) }?.let { return crowded(it, true) }
    val rails = state.network.filter { laid(it.id) && it.stops.size > 1 }
    rails.firstOrNull { l -> takes(l) && state.fleet.none { it.line == l.id } }?.let { return Verdict(Gift.TRAM, bare(), it.id, station(it.stops[0]).pos) }
    st.firstOrNull { s -> state.time - s.born > 6f && state.network.none { s.id in it.stops } }?.let { return Verdict(Gift.LIGNE, "Aucune ligne ne passe par cette station", -1, it.pos) }
    // Le meme but manque a plusieurs : une ligne isolee des autres.
    st.map { it to stranded(it) }.filter { it.second.size >= 3 }.maxByOrNull { it.second.size }?.let { (s, lost) -> val k = lost.groupingBy { it }.eachCount().maxBy { it.value }
        return Verdict(Gift.LIGNE, "${some(k.value, "Un voyageur attend", "voyageurs attendent")} ${k.key.one} : aucune ligne n'y mène d'ici", -1, s.pos) }
    // Le materiel dort : la ligne qui en a le plus besoin.
    fun need(l: Line) = (l.stops.sumOf { station(it).waiting.size } + l.stops.size) / cars(l).coerceAtLeast(1).toFloat()
    val worst = rails.filter(::takes).maxByOrNull(::need)
    if (worst != null) { val p = station(worst.stops.maxBy { station(it).waiting.size }).pos
        if (tramsFree() > 0 && lineIdle() != null && rails.size < 3) return Verdict(Gift.LIGNE, "Une ligne et sa locomotive attendent : trace-la depuis cette station", -1, p)
        if (tramsFree() > 0) return Verdict(Gift.TRAM, "Une locomotive attend en réserve : pose-la sur cette ligne", worst.id, p)
        if (wagonsIdle() > 0 && state.fleet.any { it.line == worst.id && room(it) }) return Verdict(Gift.WAGON, "Un wagon attend en réserve : accroche-le à cette ligne", worst.id, p) }
    if (hubsFree() > 0) st.filter { !it.hub }.maxByOrNull { s -> s.waiting.size + 2 * state.network.count { s.id in it.stops } }?.let { return Verdict(Gift.POLE, "Une grande gare attend en réserve : cette station est la plus chargée", -1, it.pos) }
    if (metroFree() != null) return Verdict(Gift.METRO, "Un métro attend d'être tracé : relie deux quartiers éloignés")
    rare()?.let { return Verdict(special!!, "Un autre moyen de transport attend d'être tracé") }
    if (planesFree() > 0 && airFree() > 0 && !vowed(Feat.TERRE)) return Verdict(Gift.TERMINAL, "Un aéroport attend en réserve : pose-le loin des autres")
    return null
}

// ------------------------------------------------------------ routes

/** Le batiment qui a deborde, ou qui va deborder (live). */
private fun Sim.jammed(b: Shop, live: Boolean = false): Verdict {
    fun say(g: Gift, now: String, past: String) = Verdict(g, if (live) now else past, -1, b.body)
    // Une maison toute neuve n'est pas une faute.
    val (tied, loose) = state.houses.filter { it.color == b.color }.partition { net.length(it.cell, b.cell) < 1e8f }.let { (t, l) -> t to l.filter { state.time - it.born > 6f } }
    if (tied.isEmpty()) return say(Gift.ROUTE, "Aucune maison de sa couleur ne lui est reliée", "Aucune maison de sa couleur ne lui était reliée")
    if (loose.isNotEmpty() && (loose.size * 2 >= tied.size || tied.size < 4)) return say(Gift.ROUTE, some(loose.size, "Une maison de sa couleur n'est pas reliée", "maisons de sa couleur ne sont pas reliées"), some(loose.size, "Une maison de sa couleur n'était pas reliée", "maisons de sa couleur n'étaient pas reliées"))
    val ids = tied.map { it.id }.toSet(); val out = state.cars.filter { !it.bike && !it.stopped && it.home in ids }
    val packed = out.size >= 4 && out.count { it.v < 14f } * 2 > out.size; val far = tied.map { net.length(it.cell, b.cell) }.average(); val busy = state.cars.none { !it.bike && it.home in ids && atHome(it) }
    // Ce que la ville a de particulier, quand c'est lui qui a fait deborder.
    state.habit?.takeIf { manners != null }?.let { q ->
        if (q.shop == b.id) return say(Gift.ROUTE, "Il est en fête, la foule y double presque : garde-lui une rue à part", "Il était en fête, la foule y double presque : garde-lui une rue à part")
        if (q.color == b.color) return say(Gift.ROUTE, "C'est l'heure de pointe de sa couleur : garde-lui une rue à part", "C'était l'heure de pointe de sa couleur : garde-lui une rue à part") }
    // L'autoroute de la reserve ne vaut que si le trajet est long, bouche, ou s'il manque des bras.
    if (highways(live) > 0 && (packed || far > 420 || busy)) return say(Gift.AUTOROUTE, "Une autoroute attend en réserve : amène-la jusqu'ici", some(highwaysFree(), "Une autoroute restait en réserve", "autoroutes restaient en réserve"))
    // La neige ou l'eau, quand elles couvrent vraiment son trajet.
    val mine = tied.flatMapTo(HashSet()) { h -> net.path(h.cell, b.cell)?.zipWithNext { x, y -> Cell.key(x, y) } ?: emptyList() }
    if (!live || !vowed(Feat.RUES)) state.habit?.let { q ->
        if (mine.count { (q.cover[it] ?: 0f) > .5f } * 3 > mine.size) return say(Gift.AUTOROUTE, "Ses rues sont enneigées, on y roule moitié moins vite : une autoroute reste dégagée", "Ses rues étaient enneigées : une autoroute reste dégagée")
        if (q.flood > .5f && mine.count { it in manners?.low.orEmpty() } * 4 > mine.size) return say(Gift.AUTOROUTE, "Ses rues sont inondées, on y roule bien moins vite : une autoroute reste au sec", "Ses rues étaient inondées : une autoroute reste au sec") }
    // Des voitures arretees en route : la rue est pleine.
    if (packed) {
        val mixed = out.flatMap { c -> c.way.zipWithNext { x, y -> Cell.key(x, y) } }.toSet().let { mine -> state.cars.any { c -> !c.stopped && !c.bike && c.home !in ids && c.way.zipWithNext { x, y -> Cell.key(x, y) }.any { it in mine } } }
        if (mixed) return say(if (live && vowed(Feat.RUES)) Gift.ROUTE else Gift.AUTOROUTE, "Ses voitures sont prises dans les bouchons : sépare les couleurs", "Les voitures étaient prises dans les bouchons : sépare les couleurs")
        // Le carrefour ou elles attendent le plus, s'il peut recevoir ce qui dort en reserve.
        val knot = out.filter { it.v < 14f }.flatMap { it.way }.groupingBy { it }.eachCount().filterKeys { net.crossing(it) && (lights(live) > 0 || roomy(it)) }.maxByOrNull { it.value }?.key
        if (rounds(live) + lights(live) == 0 || live && knot == null) return say(Gift.ROUTE, "Ses voitures se gênent : fais arriver des maisons par une autre rue", "Les voitures se gênaient : fais arriver des maisons par une autre rue")
        val round = rounds(live) > 0 && (knot == null || roomy(knot)) || lights(live) == 0; val what = if (round) "un rond-point" else "un feu"
        if (live) return Verdict(if (round) Gift.ROND else Gift.FEU, "Les voitures attendent à ce carrefour : pose-y $what", -1, Cell.pos(knot!!))
        return say(if (round) Gift.ROND else Gift.FEU, "", "Les voitures attendaient aux carrefours : $what restait en réserve")
    }
    if (far > 620) return say(if (live && vowed(Feat.RUES)) Gift.ROUTE else Gift.AUTOROUTE, "Les maisons de sa couleur sont loin : raccourcis leur trajet", "Les maisons de sa couleur étaient loin : une autoroute raccourcit le trajet")
    // Personne ne reste a la maison : il manque des bras, ou des trajets plus courts.
    if (busy) return say(Gift.ROUTE, "Toutes ses voitures sont déjà en route : raccourcis leurs trajets", "Toutes ses voitures étaient déjà en route : raccourcis leurs trajets")
    if (strain.streets().any { it.value >= .45f && it.key in mine }) return "Trop de voitures au même carrefour : ouvre une rue à côté".let { say(Gift.ROND, it, it) }
    return say(Gift.ROUTE, "Ses voitures peinent à sortir : donne une autre rue à leur quartier", "Ses voitures peinaient à sortir : donne une autre rue à leur quartier")
}

private fun Sim.unblock(): Verdict? {
    state.shops.filter { it.overload > 0f || it.pins >= Sim.SHOP_ROOM - 1 }.maxByOrNull { it.overload * 20f + it.pins }?.let { return jammed(it, true) }
    val loose = state.houses.filter { h -> state.time - h.born > 6f && state.shops.any { it.color == h.color } && state.shops.none { it.color == h.color && net.length(h.cell, it.cell) < 1e8f } }
    if (loose.isNotEmpty()) return Verdict(Gift.ROUTE, some(loose.size, "Une maison ne mène à aucun bâtiment de sa couleur", "maisons ne mènent à aucun bâtiment de leur couleur"), -1, loose[0].pos)
    // La rue la plus chargee, si quelque chose en reserve peut l'aider.
    val (e, heat) = strain.streets().maxByOrNull { it.value }?.toPair() ?: return null; if (heat < .45f) return null
    val (a, b) = Cell.ends(e); val mid = (Cell.pos(a) + Cell.pos(b)) * .5f
    if (highways() > 0) return Verdict(Gift.AUTOROUTE, "Une autoroute attend en réserve : elle passerait au-dessus de ce bouchon", -1, mid)
    val node = listOf(a, b).firstOrNull { net.meets(it) && it !in state.rounds && it !in state.lights } ?: return null
    if (rounds() > 0 && roomy(node)) return Verdict(Gift.ROND, "Un rond-point attend en réserve : ce carrefour en a besoin", -1, Cell.pos(node))
    if (lights() > 0) return Verdict(Gift.FEU, "Un feu attend en réserve : ce carrefour en a besoin", -1, Cell.pos(node))
    return null
}
