package com.demalet.minitransport.core

import kotlin.math.*
import kotlin.random.Random

/** Moteur du jeu, sans Android : avance par pas fixes et se teste sur ordinateur. */
class Sim(val state: GameState) {
    val city = city(state.city)
    val land = city.terrain(state.layout)
    val events = ArrayList<Event>()
    private var cost: Map<Int, FloatArray> = emptyMap()
    // Avant init : la reprise d'une partie s'en sert deja.
    val net = Roads(state.roads, land)
    private var taken: Map<Int, IntArray> = emptyMap()
    private val rng get() = Random(state.seed++ * 7919 + 17)

    init {
        rebuild()
        state.fleet.forEach { restorePath(it) }
        state.buses.forEach { restoreRoad(it) }
    }

    constructor(cityId: String, seed: Long, layout: Long = seed) : this(GameState(cityId, seed, layout)) {
        state.bridges = city.bridges
        val c = land.center
        val a0 = rng.nextFloat() * 6.28f
        listOf(Place.ROND, Place.CARRE, Place.TRIANGLE).forEachIndexed { i, k ->
            var spot: V2? = null
            var tries = 0
            while (spot == null && tries++ < 3000) {
                val a = a0 + i * 2.09f + (rng.nextFloat() - .5f) * (if (tries < 150) .8f else 6.28f)
                val q = snap(c + V2(cos(a), sin(a)) * (110f + rng.nextFloat() * 60f + min(tries, 400) * .5f))
                if (free(q)) spot = q
            }
            addStation(k, spot ?: snap(c))
        }
    }

    fun station(id: Int) = state.stations.first { it.id == id }
    fun line(id: Int) = state.network.firstOrNull { it.id == id }
    val dayPart get() = (state.time % DAY) / DAY

    // ---------------------------------------------------------------- ville
    /** Part de la carte deja ouverte a la construction. */
    fun reveal(): Float = (0.50f + 0.5f * (state.time / (DAY * 9f))).coerceAtMost(1f)

    private fun free(q: V2): Boolean {
        val r = reveal()
        return q.x in 90f..WORLD_W - 90f && q.y in 85f..WORLD_H - 95f &&
            // Coins du haut : compteur et boutons.
            !(q.y < 170f && (q.x < 330f || q.x > 1180f)) &&
            abs(q.x - land.center.x) < 800f * r && abs(q.y - land.center.y) < 420f * r &&
            !land.water(q, 34f) && state.stations.none { it.pos.dist(q) < 104f }
    }

    /** Les stations tombent sur une trame : tous les traces restent a 0, 45 ou 90 degres. */
    private fun snap(q: V2) = V2((q.x / GRID).roundToInt() * GRID, (q.y / GRID).roundToInt() * GRID)

    private fun addStation(kind: Place, q: V2) {
        val s = Station(state.nextId++, kind, q.x, q.y, state.time)
        s.nextSpawn = 3f + rng.nextFloat() * 8f
        state.stations += s
        events += Event.NewStation(s.id)
    }

    private fun growCity() {
        if (state.stations.size >= MAX_STATIONS) { state.nextStation = 1e9f; return }
        val missing = Place.entries.filter { it.rare && state.stations.none { s -> s.kind == it } }
        val r0 = rng.nextFloat()
        val kind = when {
            state.day >= 3 && missing.isNotEmpty() && rng.nextFloat() < .24f -> missing.random(rng)
            state.day >= 1 && state.stations.none { it.kind == Place.LOSANGE } -> Place.LOSANGE
            r0 < .46f -> Place.ROND
            r0 < .68f -> Place.CARRE
            r0 < .86f -> Place.TRIANGLE
            else -> Place.LOSANGE
        }
        repeat(80) {
            val r = reveal()
            val q = snap(V2(land.center.x + (rng.nextFloat() * 2 - 1) * 800f * r, land.center.y + (rng.nextFloat() * 2 - 1) * 420f * r))
            if (free(q)) { addStation(kind, q); return }
        }
    }

    private fun destination(from: Station): Place? {
        val kinds = state.stations.map { it.kind }.distinct().filter { it != from.kind }
        if (kinds.isEmpty()) return null
        fun weight(k: Place) = if (k.rare) .55f else 1f
        var r = rng.nextFloat() * kinds.sumOf { weight(it).toDouble() }.toFloat()
        for (k in kinds) { r -= weight(k); if (r <= 0) return k }
        return kinds.last()
    }

    /** Secondes entre deux voyageurs a une station. */
    private fun interval(s: Station): Float {
        val d = state.time / DAY
        val growth = 1f + .085f * d + .0065f * d * d
        val rush = if (dayPart in .08f..(.3f) || dayPart in .62f..(.8f)) 1.3f else .9f
        val ease = if (d < 1f) .75f else 1f
        val young = if (state.time - s.born < 25f) .6f else 1f
        return BASE_INTERVAL / (growth * rush * ease * young * city.demand)
    }

    // ---------------------------------------------------------------- temps
    fun step(dt: Float) {
        if (state.phase != Phase.PLAY) return
        state.time += dt
        if (state.time >= (state.day + 1) * DAY) { endDay(); return }
        state.nextStation -= dt
        if (state.nextStation <= 0) {
            state.nextStation = max(14f, 31f - state.day * 1.2f) * (.8f + rng.nextFloat() * .4f)
            growCity()
        }
        for (s in state.stations) {
            s.nextSpawn -= dt
            if (s.nextSpawn <= 0) {
                s.nextSpawn = interval(s) * (.55f + rng.nextFloat() * .9f)
                destination(s)?.let { s.waiting += it; events += Event.Spawn(s.id, s.x) }
            }
            val over = s.waiting.size > room(s)
            val was = s.overload
            s.overload = if (over) s.overload + dt / PATIENCE else max(0f, s.overload - dt / (PATIENCE * .6f))
            if (was < .02f && s.overload >= .02f && over) events += Event.Alarm(s.id)
            if (s.overload >= 1f) {
                state.phase = Phase.OVER; state.fatal = s.id
                events += Event.Over
                return
            }
        }
        for (t in state.fleet) move(t, dt)
        for (b in state.buses) drive(b, dt)
        traffic(dt)
    }

    // ---------------------------------------------------------------- routes et voitures
    fun roadsFree() = state.roadStock - state.roads.size
    private fun cell(id: Int) = Cell.of(station(id).pos)
    fun onRoad(id: Int) = net.touches(cell(id))

    /** Trace un troncon entre deux carreaux voisins ; vrai s'il existe a la fin. */
    fun addRoad(a: Int, b: Int): Boolean {
        if (!Cell.next(a, b)) return false
        if (net.has(a, b)) return true
        if (roadsFree() <= 0) { refuse("Plus de route en réserve"); return false }
        val before = bridgesUsed()
        net.add(a, b)
        if (bridgesUsed() > state.bridges && bridgesUsed() > before) { net.drop(a, b); refuse("Plus de pont disponible"); return false }
        return true
    }
    fun dropRoad(a: Int, b: Int) {
        if (!net.has(a, b)) return
        val before = bridgesUsed()
        net.drop(a, b)
        // Couper un pont en deux en demanderait un de plus.
        if (bridgesUsed() > state.bridges && bridgesUsed() > before) { net.add(a, b); refuse("Plus de pont disponible") }
    }

    fun carPos(c: Car): Pair<V2, V2> = if (c.stopped || c.way.size < 2) station(c.from).pos to V2(1f, 0f) else net.place(c)

    private fun traffic(dt: Float) {
        for (s in state.stations) if (net.touches(Cell.of(s.pos)) && state.cars.none { it.home == s.id })
            repeat(CARS) { state.cars += Car(state.nextId++, s.id, s.id, s.id, timer = 1f + it * 3f) }
        state.cars.removeAll { it.stopped && it.rider == null && it.from == it.home && !onRoad(it.home) }
        for (c in state.cars) if (c.stopped) park(c, dt)
        net.flow(state.cars, dt, arrive = {
            it.from = it.to; it.timer = .1f
            if (it.from == it.home) it.timer = REST
        }, lost = {
            // Route coupee : le voyageur finit a pied, la voiture rentre.
            it.rider?.let { k -> station(it.to).waiting += k }
            it.rider = null; it.stopped = true; it.from = it.home; it.timer = REST
        })
    }

    private fun park(c: Car, dt: Float) {
        c.timer -= dt
        if (c.timer > 0) return
        val s = station(c.from)
        c.rider?.let { k ->
            if (s.kind == k) {
                c.rider = null; c.timer = Conductor.GRID
                arrived(); events += Event.Delivered(k, s.id, s.x, c.id, 0)
                return
            }
            // Monte a sa station : il part vers la plus proche de la bonne forme.
            val g = goal(c.from, k, ROAD_RANGE)
            if (g == null) { s.waiting += k; c.rider = null; c.timer = 1f } else go(c, g.id)
            return
        }
        if (c.from != c.home) { if (!go(c, c.home)) { c.from = c.home; c.timer = REST }; return }
        // D'abord ceux qu'aucune ligne ne peut emmener ; les autres seulement quand la file s'allonge.
        val up = s.waiting.indices.filter { goal(s.id, s.waiting[it], ROAD_RANGE) != null }
            .let { l -> l.firstOrNull { best(s.id, s.waiting[it]) >= INF } ?: l.firstOrNull().takeIf { s.waiting.size >= 2 } }
        if (up == null) { c.timer = .5f; return }
        val k = s.waiting.removeAt(up)
        c.rider = k; c.timer = Conductor.GRID
        events += Event.Board(-1, s.x, s.id, c.id, k, up, 0)
    }

    private fun go(c: Car, to: Int): Boolean {
        c.way = net.path(cell(c.from), cell(to)) ?: return false
        c.to = to; c.i = 0; c.s = 0f; c.v = 0f; c.stuck = 0f; c.stopped = false
        return true
    }

    fun room(s: Station) = if (s.hub) 18 else 7

    private fun endDay() {
        state.day++
        state.time = state.day * DAY
        state.trams++
        // Un seul moyen de transport nouveau a la fois, offert en plus du choix.
        state.novelty = when {
            state.day >= 2 && state.roadStock == 0 -> Gift.ROUTE
            state.day >= 4 && state.metros == 0 -> Gift.METRO
            state.day >= 6 && state.busStock == 0 -> Gift.BUS
            else -> null
        }
        if (state.roadStock > 0) state.roadStock += ROADS_DAILY
        state.novelty?.let(::give)
        // Le materiel s'ouvre peu a peu : lignes, trams et ponts d'abord, wagons au deuxieme soir, poles au quatrieme.
        val pool = mutableListOf(Gift.PONT, Gift.TRAM)
        if (state.day >= 2) pool += Gift.WAGON
        if (state.day >= 4) pool += Gift.POLE
        if (state.day >= 3) pool += Gift.ROUTE
        if (state.day >= 7 && state.busStock in 1..3) pool += Gift.BUS
        if (state.day >= 7 && state.metros == 1) pool += Gift.METRO
        if (state.airports in 2..3) pool += Gift.AVION
        val first = if (state.lines < TRAMS && (state.day == 1 || state.day % 2 == 0)) Gift.LIGNE
            // La premiere fois qu'un materiel existe, il est propose.
            else if (state.day == 3 && state.wagons == 0) Gift.WAGON
            else if (state.day == 5 && state.hubs == 0) Gift.POLE
            else pool.random(rng)
        pool -= first
        // Jamais bloque par l'eau : un pont est propose des que la reserve est vide.
        val second = if (Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else pool.random(rng)
        state.gifts = listOf(first, second)
        state.phase = Phase.CHOICE
        events += Event.DayEnd
    }

    fun choose(g: Gift) {
        if (state.phase != Phase.CHOICE || g !in state.gifts) return
        give(g)
        state.gifts = emptyList()
        state.novelty = null
        state.phase = Phase.PLAY
        events += Event.GiftTaken
    }

    private fun give(g: Gift) = when (g) {
        Gift.LIGNE -> state.lines++
        Gift.TRAM -> state.trams++
        Gift.WAGON -> state.wagons++
        Gift.PONT -> state.bridges += 2
        Gift.POLE -> state.hubs++
        Gift.BUS -> state.busStock++
        Gift.METRO -> state.metros++
        Gift.AVION -> state.airports++
        Gift.ROUTE -> state.roadStock += ROADS
    }

    private fun arrived() {
        state.delivered++
        if (state.delivered % 50 == 0) events += Event.Milestone(state.delivered)
        if (state.airports == 0 && state.delivered >= AIRPORT_AT) { state.airports = 2; events += Event.Unlocked(Gift.AVION) }
    }

    // ---------------------------------------------------------------- bus
    private fun paved(cells: List<Int>, first: V2? = null) = lane((listOfNotNull(first) + cells.map { Cell.pos(it) }).let { if (it.size < 2) it + (it[0] + V2(.1f, 0f)) else it }, 0f, 16f)
    /** Route entre deux stations, null si rien ne les relie. */
    fun road(a: Int, b: Int): Track? = net.path(cell(a), cell(b))?.let { paved(it) }
    /** Depuis un point de la chaussee. */
    private fun detour(p: V2, to: Int): Track? {
        val c = Cell.of(p)
        return if (c == cell(to)) paved(listOf(c), p.takeIf { it.dist(Cell.pos(c)) > 1f }) else net.path(c, cell(to))?.let { q -> paved(q.drop(1), p) }
    }
    private fun restoreRoad(b: Bus) {
        if (b.from == b.to && !b.detour) return
        b.path = (if (b.detour) detour(V2(b.x, b.y), b.to) else road(b.from, b.to)) ?: Track(listOf(if (b.detour) V2(b.x, b.y) else station(b.from).pos, station(b.to).pos + V2(.1f, 0f)))
    }
    /** Station de la forme voulue la plus proche par la route. */
    private fun goal(from: Int, k: Place, range: Float = BUS_RANGE): Station? {
        val at = cell(from)
        if (!net.touches(at)) return null
        return state.stations.filter { it.kind == k && it.id != from }.minByOrNull { net.length(at, Cell.of(it.pos)) }?.takeIf { net.length(at, Cell.of(it.pos)) < range }
    }
    fun busPos(b: Bus): Pair<V2, V2> = b.path?.takeIf { !b.stopped }?.let { it.at(b.s) to it.dir(b.s) } ?: (station(b.from).pos to (b.path?.let { it.dir(it.length) } ?: V2(1f, 0f)))

    private fun leave(b: Bus, to: Int) {
        b.to = to; b.detour = false; b.path = road(b.from, to)
        if (b.path == null) { b.to = b.from; b.timer = 1f; return }
        b.stopped = false; b.s = 0f; b.v = 0f; b.idle = 0f
    }

    private fun drive(b: Bus, dt: Float) {
        if (!b.stopped) {
            val p = b.path ?: run { b.stopped = true; return }
            b.v = min(min(BUS_SPEED, sqrt(2 * ACCEL * max(0f, p.length - b.s)) + 7f), b.v + ACCEL * dt)
            b.s += b.v * dt
            if (b.s >= p.length) {
                b.stopped = true; b.v = 0f; b.timer = .15f; b.idle = 0f; b.from = b.to; b.detour = false
                if (b.from == b.home) b.called = false
                events += Event.BusStop(b.from, station(b.from).x)
            }
            return
        }
        b.timer -= dt; b.idle += dt
        if (b.timer > 0) return
        val s = station(b.from)
        val done = b.riders.indexOf(s.kind)
        if (done >= 0) {
            b.riders.removeAt(done); arrived()
            events += Event.Delivered(s.kind, s.id, s.x, b.id, done)
            b.timer = Conductor.GRID; return
        }
        if (b.called && b.from != b.home) { leave(b, b.home); return }
        if (b.from == b.home && b.riders.size < Bus.SEATS) {
            // D'abord ceux qu'aucune ligne ne peut emmener.
            val order = s.waiting.indices.sortedByDescending { best(s.id, s.waiting[it]) >= INF }
            val up = order.firstOrNull { goal(s.id, s.waiting[it]) != null } ?: -1
            if (up >= 0) {
                val k = s.waiting.removeAt(up)
                b.riders += k
                events += Event.Board(-1, s.x, s.id, b.id, k, up, b.riders.size - 1)
                b.timer = Conductor.GRID; b.idle = 0f; return
            }
        }
        if (b.riders.isNotEmpty()) {
            // Il attend un peu de remplir, sauf si la station deborde deja.
            if (b.from == b.home && b.riders.size < 3 && b.idle < 2.5f) return
            val next = b.riders.distinct().mapNotNull { goal(b.from, it) }.minByOrNull { it.pos.dist(s.pos) }
            if (next != null) { leave(b, next.id); return }
            // Plus de route d'ici : ils continuent a pied.
            s.waiting += b.riders; b.riders.clear()
        }
        if (b.from != b.home) leave(b, b.home) else b.timer = .3f
    }

    /** Envoie vers cette station le bus le mieux place. */
    fun callBus(id: Int): Boolean {
        val at = station(id)
        fun way(b: Bus) = if (b.stopped) { if (b.from == id) Track(listOf(at.pos, at.pos + V2(.1f, 0f))) else road(b.from, id) } else detour(busPos(b).first, id)
        val b = state.buses.filter { it.home != id }.mapNotNull { b -> way(b)?.let { b to it } }.minByOrNull { (b, t) -> t.length + b.riders.size * 25f }
        if (b == null) {
            if (state.buses.isNotEmpty() && state.buses.none { it.home == id }) refuse("Aucune route pour le bus")
            return false
        }
        val (bus, t) = b
        bus.home = id; bus.called = bus.from != id || !bus.stopped; bus.timer = 0f
        if (!bus.stopped) {
            val p = busPos(bus).first
            bus.x = p.x; bus.y = p.y; bus.detour = true; bus.to = id; bus.path = t; bus.s = 0f
        }
        events += Event.BusCalled(id, at.x)
        return true
    }

    fun addBus(id: Int): Bus? {
        if (busFree() <= 0) { refuse("Aucun bus en réserve"); return null }
        return Bus(state.nextId++, id, id, id).also { state.buses += it }
    }
    /** Bus souleve par le joueur et pose ailleurs, meme de l'autre cote de l'eau. */
    fun moveBus(b: Bus, id: Int) {
        b.home = id; b.from = id; b.to = id; b.stopped = true; b.path = null; b.detour = false; b.called = false; b.timer = .2f; b.idle = 0f
    }
    fun recallBus(b: Bus) { station(b.to).waiting += b.riders; b.riders.clear(); state.buses -= b }

    // ---------------------------------------------------------------- aeroports
    fun addAirport(s: Station): Boolean {
        if (airFree() <= 0 || s.air) return false
        if (state.stations.any { it.air && it.pos.dist(s.pos) < AIR_GAP }) { refuse("Trop près de l'autre aéroport"); return false }
        s.air = true
        val list = state.stations.filter { it.air }.map { it.id }
        if (list.size >= 2) {
            val l = line(AIR)
            if (l == null) state.network += Line(AIR, list, false, Mode.AVION)
            else { l.stops = l.stops + s.id; l.loop = l.stops.size > 2 }
            rebuild()
            // Un avion par liaison.
            launch(line(AIR)!!, s.id, 1)
        }
        return true
    }

    /** Grand arc entre deux aeroports. */
    private fun flight(a: V2, b: V2): Track {
        val n = (b - a).perp() * (if (a.x + a.y * .01f < b.x + b.y * .01f) .14f else -.14f)
        val c = (a + b) * .5f + n
        return Track((0..32).map { val t = it / 32f; a * ((1 - t) * (1 - t)) + c * (2 * t * (1 - t)) + b * (t * t) })
    }

    // ---------------------------------------------------------------- trams
    private fun next(t: Tram, l: Line, at: Int): Int {
        val i = l.stops.indexOf(at)
        val n = l.stops.size
        if (l.loop) return l.stops[(i + t.dir + n) % n]
        if (i + t.dir !in 0 until n) t.dir = -t.dir
        return l.stops[i + t.dir]
    }

    private fun trackBetween(l: Line, a: Int, b: Int): Track? {
        val n = l.stops.size
        for (i in 0 until l.segments) {
            val x = l.stops[i]; val y = l.stops[(i + 1) % n]
            if (x == a && y == b) return l.tracks[i]
            if (x == b && y == a) return l.tracks[i].reversed()
        }
        return null
    }

    private fun restorePath(t: Tram) {
        val l = line(t.line) ?: return
        t.path = trackBetween(l, t.from, t.to) ?: Track(listOf(station(t.from).pos, station(t.to).pos + V2(.1f, 0f)))
    }

    private fun move(t: Tram, dt: Float) {
        val l = line(t.line) ?: return
        if (t.stopped) {
            if (t.from !in l.stops) {
                // L'arret a quitte la ligne : le tram reprend au plus proche.
                val here = station(t.from).pos
                t.from = l.stops.minBy { station(it).pos.dist(here) }
                t.before = null
                t.to = next(t, l, t.from); t.s = 0f
                restorePath(t)
            }
            t.timer -= dt; t.idle += dt
            if (t.timer > 0) return
            val s = station(t.from)
            val n = next(t, l, t.from)
            if (exchange(t, l, s, n)) { t.timer = if (s.hub) Conductor.GRID / 2 else Conductor.GRID; return }
            if (t.idle < l.mode.pause) return
            if (l.mode == Mode.AVION) events += Event.TakeOff(s.id, s.x)
            t.before = t.path?.takeIf { it.pts.last().dist(s.pos) < 3f }
            t.to = n
            restorePath(t)
            t.stopped = false; t.s = 0f; t.v = 0f; t.idle = 0f
            return
        }
        val p = t.path ?: return
        // Chaque wagon alourdit la rame : plus de places, mais une locomotive plus lente.
        val pull = l.mode.accel / (1f + .3f * t.load)
        val target = min(l.mode.speed * (1f - .08f * t.load), sqrt(2 * l.mode.accel * max(0f, p.length - t.s)) + 7f)
        t.v = min(target, t.v + pull * dt)
        t.s += t.v * dt
        if (t.s >= p.length) {
            t.s = p.length; t.stopped = true; t.v = 0f; t.timer = .12f; t.idle = 0f; t.from = t.to
            events += Event.Arrive(l.id, max(0, l.stops.indexOf(t.from)), station(t.from).x, t.from)
        }
    }

    /** Un seul mouvement a la fois : descendre d'abord, monter ensuite. */
    private fun exchange(t: Tram, l: Line, s: Station, next: Int): Boolean {
        val done = t.riders.indexOfFirst { it == s.kind }
        if (done >= 0) {
            t.riders.removeAt(done)
            arrived()
            events += Event.Delivered(s.kind, s.id, s.x, t.id, done)
            return true
        }
        val change = t.riders.indexOfFirst { best(s.id, it) + CHANGE < stay(l, s.id, next, it) - .01f }
        if (change >= 0) {
            val k = t.riders.removeAt(change)
            s.waiting += k
            events += Event.Change(k, s.id, s.x, t.id, change)
            return true
        }
        if (t.riders.size < t.capacity) {
            val up = s.waiting.indexOfFirst { val c = stay(l, s.id, next, it); c < INF && c <= best(s.id, it) + .6f }
            if (up >= 0) {
                val k = s.waiting.removeAt(up)
                t.riders += k
                events += Event.Board(l.id, s.x, s.id, t.id, k, up, t.riders.size - 1)
                return true
            }
        }
        return false
    }

    // ---------------------------------------------------------------- itineraires
    private fun key(l: Int, s: Int) = l * 10000 + s
    private fun hop(l: Line, a: Int, b: Int) = (.1f + l.mode.pause) + station(a).pos.dist(station(b).pos) / 130f * (Mode.TRAM.speed / l.mode.speed)

    private fun around(l: Line, s: Int): List<Int> {
        val i = l.stops.indexOf(s); val n = l.stops.size
        if (i < 0 || n < 2) return emptyList()
        return if (l.loop) listOf(l.stops[(i + 1) % n], l.stops[(i + n - 1) % n])
        else listOfNotNull(l.stops.getOrNull(i - 1), l.stops.getOrNull(i + 1))
    }

    /** Cout pour atteindre chaque type de lieu, depuis chaque couple ligne et station. */
    private fun route() {
        val c = HashMap<Int, FloatArray>()
        for (l in state.network) for (s in l.stops)
            c[key(l.id, s)] = FloatArray(Place.entries.size) { if (station(s).kind.ordinal == it) 0f else INF }
        var changed = true
        while (changed) {
            changed = false
            for (l in state.network) for (s in l.stops) {
                val me = c.getValue(key(l.id, s))
                fun relax(o: FloatArray, w: Float) {
                    for (k in me.indices) if (o[k] + w < me[k] - 1e-3f) { me[k] = o[k] + w; changed = true }
                }
                for (n in around(l, s)) relax(c.getValue(key(l.id, n)), hop(l, s, n))
                for (m in state.network) if (m.id != l.id && s in m.stops) relax(c.getValue(key(m.id, s)), CHANGE)
            }
        }
        cost = c
    }

    private fun along(l: Line, s: Int, n: Int, k: Place) = hop(l, s, n) + (cost[key(l.id, n)]?.get(k.ordinal) ?: INF)
    private fun stay(l: Line, s: Int, next: Int, k: Place): Float =
        if (l.loop) around(l, s).minOf { along(l, s, it, k) } else along(l, s, next, k)
    private fun best(s: Int, k: Place): Float {
        var b = INF
        for (l in state.network) if (s in l.stops) for (n in around(l, s)) b = min(b, along(l, s, n, k))
        return b
    }

    // ---------------------------------------------------------------- voies
    private fun heading(v: V2) = ((atan2(v.y, v.x) / (PI.toFloat() / 4)).roundToInt() + 8) % 8

    /** Entre deux arrets, un seul coude : un pan droit et un pan a 45 degres, dans un ordre ou l'autre. */
    private fun shapes(a: V2, b: V2): List<List<V2>> {
        val d = b - a
        val m = min(abs(d.x), abs(d.y))
        val diag = V2(sign(d.x) * m, sign(d.y) * m)
        val flat = d - diag
        if (m < 8f || flat.len < 8f) return listOf(listOf(a, b))
        return listOf(listOf(a, a + diag, b), listOf(a, a + flat, b))
    }

    private fun bend(from: Int, out: Int) = if (from < 0) 0f else TURN[((out - from + 8) % 8).let { min(it, 8 - it) }]

    /** Trace provisoire sous le doigt : la meme regle que la voie definitive. */
    fun sketch(from: Int, l: Line?, end: Boolean, to: V2): List<V2> {
        val a = station(from).pos
        if (a.dist(to) < 4f) return listOf(a, to + V2(.1f, 0f))
        val arriving = l?.tracks?.takeIf { it.isNotEmpty() }?.let { if (end) heading(it.last().run { dir(length) }) else heading(it.first().dir(0f) * -1f) } ?: -1
        val pts = shapes(a, to).minBy { q -> heading(q[1] - q[0]).let { bend(arriving, it) + 4f * (taken[from]?.get(it) ?: 0) } }
        return lane(pts, 0f, RADIUS).pts
    }

    private fun rebuild() {
        val shared = HashMap<Pair<Int, Int>, MutableList<Int>>()
        for (l in state.network) if (l.mode != Mode.AVION) for (i in 0 until l.segments) {
            val a = l.stops[i]; val b = l.stops[(i + 1) % l.stops.size]
            shared.getOrPut(min(a, b) to max(a, b)) { mutableListOf() } += l.id
        }
        // Direction deja prise a chaque arret : deux lignes evitent de partir l'une sur l'autre.
        val ports = HashMap<Int, IntArray>()
        fun port(s: Int) = ports.getOrPut(s) { IntArray(8) }
        val chosen = HashMap<Pair<Int, Int>, List<V2>>()
        for (l in state.network) {
            val n = l.stops.size
            if (l.mode == Mode.AVION) {
                l.tracks = (0 until l.segments).map { flight(station(l.stops[it]).pos, station(l.stops[(it + 1) % n]).pos) }
                l.bridges = l.tracks.map { false }; l.wet = emptyList()
                continue
            }
            var arriving = -1
            l.tracks = (0 until l.segments).map { i ->
                val from = l.stops[i]; val to = l.stops[(i + 1) % n]
                val key = min(from, to) to max(from, to)
                val a = station(from).pos; val b = station(to).pos
                val known = chosen[key]?.let { if (from < to) it else it.reversed() }
                val pts = known ?: shapes(a, b).withIndex().minBy { (_, q) ->
                    val out = heading(q[1] - q[0]); val back = heading(q[q.size - 2] - q.last())
                    bend(arriving, out) + 4f * port(from)[out] + 4f * port(to)[back] +
                        // La droite de la station est reservee aux voyageurs qui attendent.
                        (if (out == 0) 1.3f else 0f) + (if (back == 0) 1.3f else 0f)
                }.value
                if (known == null) {
                    chosen[key] = if (from < to) pts else pts.reversed()
                    port(from)[heading(pts[1] - pts[0])]++
                    port(to)[heading(pts[pts.size - 2] - pts.last())]++
                }
                arriving = heading(pts.last() - pts[pts.size - 2])
                val ids = shared.getValue(key)
                val off = (if (from < to) 1f else -1f) * (ids.indexOf(l.id) - (ids.size - 1) / 2f) * LANE
                lane(pts, off, RADIUS)
            }
            // Le metro passe dessous : ni pont, ni berge ecartee.
            if (l.mode == Mode.METRO) { l.bridges = l.tracks.map { false }; l.wet = emptyList(); continue }
            val wet = ArrayList<List<V2>>()
            l.bridges = l.tracks.map { tr ->
                var run = ArrayList<V2>()
                for (q in tr.samples(5f)) {
                    if (land.water(q, 5f)) run += q else { if (run.size > 1) wet += run; run = ArrayList() }
                }
                if (run.size > 1) wet += run
                tr.samples(5f).any { land.water(it) }
            }
            l.wet = wet
        }
        taken = ports.mapValues { it.value.clone() }
        for (l in state.network) {
            l.grips = if (l.loop || l.mode == Mode.AVION || l.tracks.isEmpty()) emptyList() else listOf(false, true).map { end ->
                val s = if (end) l.stops.last() else l.stops.first()
                val out = if (end) l.tracks.last().let { heading(it.dir(it.length)) } else heading(l.tracks.first().dir(0f) * -1f)
                val free = port(s)
                // Au plus pres du prolongement naturel, hors des voies et de la file d'attente (a droite).
                val d = (0 until 8).minBy { k ->
                    val turn = ((k - out + 8) % 8).let { min(it, 8 - it) }
                    turn + 10f * free[k] + (if (k == 0) 6f else if (k == 7) 3f else 0f)
                }
                free[d]++
                val r = d * PI.toFloat() / 4
                station(s).pos + V2(cos(r), sin(r)) * HANDLE
            }
        }
        route()
    }

    fun bridgesUsed() = state.network.sumOf { l -> l.bridges.count { it } } + net.bridges
    fun bridgesFree() = state.bridges - bridgesUsed()
    fun tramsFree() = state.trams - state.fleet.count { it.line < TRAMS }
    /** Une rame de metro a deja deux voitures. */
    fun wagonsFree() = state.wagons - state.fleet.filter { it.line < AIR }.sumOf { it.wagons - if (it.line >= TRAMS) 1 else 0 }
    fun busFree() = state.busStock - state.buses.size
    fun airFree() = state.airports - state.stations.count { it.air }
    fun metroFree(): Int? = (TRAMS until TRAMS + state.metros).firstOrNull { line(it) == null }
    fun owned(line: Int) = line < state.lines || line in TRAMS until TRAMS + state.metros
    /** Ligne qui s'ouvrira au prochain trace : la couleur choisie, sinon un tram, sinon un metro. */
    fun nextLine(want: Int): Int? = want.takeIf { it >= 0 && owned(it) && line(it) == null } ?: lineFree() ?: metroFree()
    fun hubsFree() = state.hubs - state.stations.count { it.hub }
    fun lineFree(): Int? = (0 until state.lines).firstOrNull { line(it) == null }

    private fun refuse(why: String) { events += Event.Refused(why) }

    private fun edit(l: Line, stops: List<Int>, loop: Boolean): Boolean {
        val oldStops = l.stops; val oldLoop = l.loop; val before = bridgesUsed()
        l.stops = stops; l.loop = loop && stops.size >= 3
        rebuild()
        val used = bridgesUsed()
        if (used > state.bridges && used > before) {
            l.stops = oldStops; l.loop = oldLoop
            rebuild()
            refuse("Plus de pont disponible")
            return false
        }
        return true
    }

    /** want : couleur choisie dans la legende, si elle est libre. */
    fun open(a: Int, b: Int, want: Int = -1): Line? {
        if (a == b) return null
        val id = nextLine(want) ?: run { refuse("Toutes les lignes sont utilisées"); return null }
        val l = Line(id, listOf(a, b), false, modeOf(id))
        val before = bridgesUsed()
        state.network += l
        rebuild()
        if (bridgesUsed() > state.bridges && bridgesUsed() > before) {
            state.network -= l
            rebuild()
            refuse("Plus de pont disponible")
            return null
        }
        if (l.mode == Mode.METRO) launch(l, a, 1) else if (tramsFree() > 0) addTram(id, a)
        events += Event.Linked(id, 2)
        return l
    }

    private fun full(l: Line): Boolean {
        if (l.mode != Mode.METRO || l.stops.size < METRO_STOPS) return false
        refuse("Six stations au plus pour le métro")
        return true
    }

    /** Prolonge une extremite ; rejoindre l'autre bout ferme la boucle. */
    fun extend(l: Line, end: Boolean, s: Int): Boolean {
        if (l.loop) return false
        val other = if (end) l.stops.first() else l.stops.last()
        val ok = if (s == other && l.stops.size >= 3) edit(l, l.stops, true)
        else if (s in l.stops || full(l)) false
        else edit(l, if (end) l.stops + s else listOf(s) + l.stops, false)
        if (ok) events += Event.Linked(l.id, l.stops.size, l.loop)
        return ok
    }

    fun insert(l: Line, seg: Int, s: Int): Boolean {
        if (s in l.stops || full(l)) return false
        val ok = edit(l, l.stops.toMutableList().apply { add(seg + 1, s) }, l.loop)
        if (ok) events += Event.Linked(l.id, l.stops.size)
        return ok
    }

    fun remove(l: Line, s: Int) {
        if (s !in l.stops) return
        if (l.stops.size <= 2) { close(l); return }
        if (edit(l, l.stops - s, l.loop)) events += Event.Unlinked
    }

    fun close(l: Line) {
        state.fleet.filter { it.line == l.id }.forEach { recall(it) }
        state.network -= l
        rebuild()
        events += Event.Unlinked
    }

    /** Le tram retourne en reserve, ses voyageurs descendent a la station la plus proche. */
    fun recall(t: Tram) {
        station(if (t.stopped) t.from else t.to).waiting += t.riders
        t.riders.clear()
        state.fleet -= t
    }

    fun addTram(lineId: Int, near: Int? = null): Tram? {
        val l = line(lineId)?.takeIf { it.mode == Mode.TRAM } ?: return null
        if (tramsFree() <= 0) { refuse("Aucun tram en réserve"); return null }
        return launch(l, near?.takeIf { it in l.stops } ?: l.stops.first(), 0)
    }

    private fun launch(l: Line, at: Int, wagons: Int): Tram {
        val t = Tram(state.nextId++, l.id, at, at, if (state.fleet.count { it.line == l.id } % 2 == 0) 1 else -1, wagons)
        t.to = next(t, l, at)
        restorePath(t)
        state.fleet += t
        return t
    }

    fun addWagon(t: Tram): Boolean {
        if (wagonsFree() <= 0) { refuse("Aucun wagon en réserve"); return false }
        if (t.wagons >= 3) { refuse("Trois wagons au plus"); return false }
        t.wagons++
        return true
    }

    /** Decroche le dernier wagon : il revient en reserve, ceux qui n'ont plus de place descendent. */
    fun dropWagon(t: Tram): Boolean {
        if (t.load <= 0) return false
        t.wagons--
        while (t.riders.size > t.capacity) station(if (t.stopped) t.from else t.to).waiting += t.riders.removeAt(t.riders.size - 1)
        return true
    }

    fun addHub(s: Station): Boolean {
        if (hubsFree() <= 0 || s.hub) return false
        s.hub = true
        return true
    }

    /** Position et sens de la voiture k (0 = motrice). */
    fun car(t: Tram, k: Int): Pair<V2, V2> {
        val p = t.path ?: return station(t.from).pos to V2(1f, 0f)
        val s = t.s - k * CAR_GAP
        if (s >= 0) return p.at(s) to p.dir(s)
        val b = t.before
        if (b != null && b.length + s > 0) return b.at(b.length + s) to b.dir(b.length + s)
        return p.at(s) to p.dir(0f)
    }

    /** Poignee au bout d'une ligne : on la tire pour prolonger ou raccourcir. */
    fun handle(l: Line, end: Boolean): V2? = l.grips.getOrNull(if (end) 1 else 0)

    companion object {
        const val DAY = 72f
        const val BASE_INTERVAL = 21f
        const val PATIENCE = 45f
        const val MAX_STATIONS = 30
        const val ACCEL = 110f
        const val CAR_GAP = 41f
        const val BUS_SPEED = 105f
        /** Un bus depose ses voyageurs dans ce rayon. */
        const val BUS_RANGE = 520f
        const val METRO_STOPS = 6
        /** Voyageurs transportes pour ouvrir l'aeroport, et distance minimale entre deux aeroports. */
        const val AIRPORT_AT = 250
        const val AIR_GAP = 420f
        const val HANDLE = 44f
        /** Rayon de tous les virages du plan. */
        const val RADIUS = 38f
        const val LANE = 13f
        const val GRID = Cell.SIZE
        /** Voitures par station raccordee, repos entre deux courses, portee d'une course. */
        const val CARS = 2
        const val REST = 14f
        const val ROAD_RANGE = 420f
        /** Troncons de route par renfort, puis chaque soir. */
        const val ROADS = 18
        const val ROADS_DAILY = 5
        private val TURN = floatArrayOf(0f, 1f, 2.6f, 7f, 10f)
        const val CHANGE = 1.6f
        const val INF = 1e6f
    }
}
