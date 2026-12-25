package com.demalet.minitransport.core

import kotlinx.serialization.Serializable

/** Une page du carnet : ce qui a change depuis la precedente. */
@Serializable
class Page(
    val t: Float, val n: Int,
    /** Rails : tout le reseau, s'il a change. Par ligne, son numero, 1 si c'est une boucle, puis ses arrets. */
    val net: List<List<Int>>? = null,
    /** Routes et canaux : troncons poses, puis retires. Ronds-points et feux sont negatifs. */
    val add: List<Int> = emptyList(), val cut: List<Int> = emptyList(),
    /** Autoroutes, de meme. */
    val fly: List<Int> = emptyList(), val fell: List<Int> = emptyList(),
)

/** Compte de voyageurs a un instant de la partie, lu dans son carnet. */
fun GameState.tally(t: Float): Int { val a = book.lastOrNull { it.t <= t }; val b = book.firstOrNull { it.t > t }
    val (t0, n0) = a?.let { it.t to it.n } ?: (0f to 0); val (t1, n1) = b?.let { it.t to it.n } ?: (time to delivered)
    return if (t >= time) delivered else n0 + ((n1 - n0) * ((t - t0) / (t1 - t0).coerceAtLeast(.1f)).coerceIn(0f, 1f)).toInt() }
/** La meilleure partie finie de cette ville : l'allure a battre, soir apres soir. */
class Rival(top: GameState) { val total = top.delivered; private val days = IntArray(top.day + 2) { top.tally(it * Sim.DAY) }
    /** Son compte au soir du jour d. */
    fun at(d: Int) = days.getOrElse(d) { total } }

/** Le carnet d'une partie : assez pour revoir la ville pousser, pas davantage. */
class Chronicle(private val g: GameState) {
    private var net: List<List<Int>> = emptyList(); private val works = HashSet<Int>(); private val ways = HashSet<Int>()
    private var next = 0f
    init { for (p in g.book) { p.net?.let { net = it }; works += p.add; works -= p.cut.toSet(); ways += p.fly; ways -= p.fell.toSet() } }

    private fun rails() = g.network.map { l -> listOf(l.id, if (l.loop) 1 else 0) + l.stops }
    /** Une page toutes les quelques secondes, seulement s'il s'est passe quelque chose. */
    fun note(last: Boolean = false) {
        if (g.free || !last && g.time < next) return
        next = g.time + EVERY
        val now = rails(); val built = g.roads + marks(g); val a = built.filter { it !in works }; val c = built.toHashSet().let { s -> works.filter { it !in s } }
        val f = g.highways.filter { it !in ways }; val d = ways.filter { it !in g.highways }
        if (!last && now == net && a.isEmpty() && c.isEmpty() && f.isEmpty() && d.isEmpty()) return
        g.book += Page(g.time, g.delivered, now.takeIf { it != net }, a, c, f, d)
        net = now; works += a; works -= c.toSet(); ways += f; ways -= d.toSet()
    }
    companion object {
        const val EVERY = 4f
        private const val LIGHT = 5000
        private fun marks(g: GameState) = g.rounds.map { -it } + g.lights.map { -it - LIGHT }
        internal fun round(k: Int) = if (k in -LIGHT + 1..-1) -k else -1
        internal fun light(k: Int) = if (k < -LIGHT) -k - LIGHT else -1
    }
}

/**
 * La partie revue en accelere : une ville jumelle ou tout repousse dans l'ordre. end : l'etat final, jamais modifie.
 * Les rames et les voitures y roulent, mais personne n'y perd.
 */
class Replay(private val end: GameState) {
    val sim: Sim
    /** Instant montre de la partie, et compte de voyageurs a cet instant. */
    var time = 0f; private set
    val score get() = end.tally(time)
    val day get() = (time / Sim.DAY).toInt().coerceAtMost(end.day)
    val done get() = time >= end.time
    private val book = end.book.sortedBy { it.t }
    private var page = 0

    init {
        val s = GameState(end.city, end.seed, end.layout, road = end.road, canal = end.canal, port = end.port, peaks = end.peaks, crests = end.crests, pace = end.pace, tours = end.tours, habit = end.habit?.let { Habit(still = true) })
        // Assez de tout : le rejeu ne refuse rien.
        s.run { lines = 99; trams = 99; wagons = 99; bridges = 999; tunnels = 999; hubs = 99; airports = 99; planes = 0; roadStock = 9999; highwayStock = 99; roundStock = 99; lightStock = 99; pierStock = 99; vapoStock = 99; metros = METROS; bullets = 1; cables = CABLES
            taxis = 1; monos = 1; blimps = 1; balloons = 1; kites = 1; tuks = 1; ports = 99; nextPlane = 1 shl 28; time = 1f; nextStation = 1e9f; nextHouse = 1e9f; bends += end.bends; if (end.habit != null && TRAITS[end.city] == Trait.PENTE) tunnels = end.tunnels }
        sim = Sim(s); show(0f)
    }

    /** Avance jusqu'a l'instant t de la partie. */
    fun show(t: Float) {
        time = t.coerceIn(0f, end.time); val s = sim.state; var town = false
        for (x in end.stations) if (x.born <= time && s.stations.none { it.id == x.id }) { s.stations += Station(x.id, x.kind, x.x, x.y, x.born, x.hub, nextSpawn = 3f + x.id % 7, strip = x.strip); sim.events += Event.NewStation(x.id) }
        for (b in end.shops) if (b.born <= time && s.shops.none { it.id == b.id }) { s.shops += Shop(b.id, b.color, b.cell, b.dir, b.born); town = true; if (s.canal) sim.settleShop(s.shops.last()) }
        for (h in end.houses) if (h.born <= time && s.houses.none { it.id == h.id }) { s.houses += House(h.id, h.color, h.cell, h.born); town = true }
        if (town) sim.replan()
        while (page < book.size && book[page].t <= time) turn(book[page++])
        if (done && !closed) { closed = true; for (x in end.stations) sim.station(x.id).let { it.air = x.air; it.port = x.port }; if (s.game != Game.RAIL) { for (k in end.roads) lay(k); for (k in end.highways) if (k !in s.highways) Cell.ends(k).let { (a, b) -> sim.net.addFast(a, b) } } else redraw(end.network.map { l -> listOf(l.id, if (l.loop) 1 else 0) + l.stops }) }
    }
    private var closed = false
    private fun lay(k: Int) { val (a, b) = Cell.ends(k); if (!sim.net.has(a, b)) sim.net.add(a, b) }
    private fun turn(p: Page) {
        val s = sim.state
        p.net?.let(::redraw)
        for (k in p.cut) if (k > 0) Cell.ends(k).let { (a, b) -> sim.net.drop(a, b) } else { s.rounds -= Chronicle.round(k); s.lights -= Chronicle.light(k) }
        for (k in p.add) if (k > 0) lay(k) else { Chronicle.round(k).let { if (it > 0 && it !in s.rounds) s.rounds += it }; Chronicle.light(k).let { if (it > 0 && it !in s.lights) s.lights += it } }
        for (k in p.fell) sim.net.dropFast(k)
        for (k in p.fly) if (k !in s.highways) Cell.ends(k).let { (a, b) -> sim.net.addFast(a, b) }
    }
    private fun redraw(to: List<List<Int>>) {
        val s = sim.state; val known = s.stations.mapTo(HashSet()) { it.id }
        // Une page prise entre deux naissances peut nommer une station qui n'est pas encore la.
        val rows = to.map { r -> Triple(r[0], r[1] == 1, r.drop(2).filter { it in known }) }.filter { it.third.size > 1 }
        s.network.removeAll { l -> rows.none { it.first == l.id } }
        for ((id, loop, stops) in rows) { val l = s.network.firstOrNull { it.id == id } ?: Line(id, stops, loop, modeOf(id)).also { s.network += it }; l.stops = stops; l.loop = loop && stops.size > 2 }
        // Pistes et embarcaderes arrivent avec leur premiere liaison.
        for (l in s.network) if (l.id == SEA || flies(l.id)) for (id in l.stops) sim.station(id).let { if (l.id == SEA) it.port = true else it.air = true }
        s.fleet.removeAll { t -> s.network.none { it.id == t.line } }
        sim.redraw()
        for (l in s.network) if (s.fleet.none { it.line == l.id }) {
            val mine = end.fleet.filter { it.line == l.id }.ifEmpty { listOf(null) }
            mine.forEachIndexed { i, t -> sim.lend(l, l.stops[i * 2 % l.stops.size], t) }
        }
    }
}
