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
    val net = Roads(state.roads, land, state.highways, state.rounds)
    // Avant init : le reseau se reconstruit des la reprise.
    private var blocked: Set<Int> = emptySet()
    private val sea by lazy { Sea(land) }
    private var taken: Map<Int, IntArray> = emptyMap()
    private val rng get() = Random(state.seed++ * 7919 + 17)

    init {
        // Anciennes parties : leurs voitures partaient des stations.
        state.cars.removeAll { c -> state.houses.none { it.id == c.home } }
        mapTown()
        rebuild()
        state.fleet.forEach { restorePath(it) }
        state.buses.forEach { restoreRoad(it) }
    }

    constructor(cityId: String, seed: Long, layout: Long = seed, free: Boolean = false) : this(GameState(cityId, seed, layout, free = free)) {
        state.bridges = city.bridges
        // Un wagon des le depart : l'attelage s'apprend tout de suite.
        state.wagons = 1
        if (free) state.run { lines = TRAMS; trams = 40; wagons = 60; bridges = 99; hubs = 30; busStock = 12; metros = METROS; airports = 6; ports = 6; roadStock = 500; highwayStock = 12; roundStock = 20 }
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
            !land.water(q, 34f) && state.stations.none { it.pos.dist(q) < 104f } &&
            state.houses.none { it.pos.dist(q) < 64f } && state.shops.none { it.body.dist(q) < 100f || it.pos.dist(q) < 70f } && !net.touches(Cell.of(q))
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
        val d = (state.time / DAY).let { if (state.free) min(it, 5f) else it }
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
                if (!state.free || s.waiting.size < 21) destination(s)?.let { s.waiting += it; events += Event.Spawn(s.id, s.x) }
            }
            if (state.free) continue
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
        if (state.roadStock > 0) { growTown(dt); if (!trade(dt)) return; traffic(dt) }
    }

    // ---------------------------------------------------------------- routes et voitures
    fun roadsFree() = state.roadStock - state.roads.size
    private fun cell(id: Int) = Cell.of(station(id).pos)
    fun onRoad(id: Int) = net.touches(cell(id))

    /** Trace un troncon entre deux carreaux voisins ; vrai s'il existe a la fin. */
    fun addRoad(a: Int, b: Int): Boolean {
        if (!Cell.next(a, b)) return false
        if (net.has(a, b)) return true
        if (a in blocked || b in blocked) return false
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

    // ---------------------------------------------------------------- autoroutes et ronds-points
    fun highwaysFree() = state.highwayStock - state.highways.size
    fun roundsFree() = state.roundStock - state.rounds.size
    /** Entre deux carreaux quelconques, tout droit, par-dessus l'eau et le reste. */
    fun addHighway(a: Int, b: Int): Boolean {
        if (a == b || net.fast(a, b)) return false
        if (highwaysFree() <= 0) { refuse("Plus d'autoroute en réserve"); return false }
        if (Cell.pos(a).dist(Cell.pos(b)) < HIGHWAY_MIN) { refuse("Autoroute trop courte"); return false }
        net.addFast(a, b)
        return true
    }
    fun dropHighway(k: Int) = net.dropFast(k)
    fun addRound(c: Int): Boolean {
        if (c in state.rounds) return false
        if (roundsFree() <= 0 || !net.meets(c)) { refuse("Un rond-point se pose sur un carrefour"); return false }
        state.rounds += c
        return true
    }

    // ---------------------------------------------------------------- quartiers
    fun house(id: Int) = state.houses.firstOrNull { it.id == id }
    fun shop(id: Int) = state.shops.firstOrNull { it.id == id }
    fun shut(c: Int) = c in blocked
    private fun mapTown() {
        blocked = state.shops.flatMapTo(HashSet()) { it.covers }
        net.dead = (state.houses.map { it.cell } + state.shops.map { it.cell }).toHashSet()
    }
    /** Endroit ou la partie s'est perdue. */
    fun fatalPos(): V2? = state.stations.firstOrNull { it.id == state.fatal }?.pos ?: shop(state.fatal)?.body
    /** Alerte la plus forte, stations et batiments confondus. */
    fun danger() = max(state.stations.maxOf { it.overload }, state.shops.maxOfOrNull { it.overload } ?: 0f)

    private fun open(q: V2, margin: Float): Boolean {
        val r = reveal()
        return q.x in 60f..WORLD_W - 60f && q.y in 70f..WORLD_H - 80f && !(q.y < 170f && (q.x < 330f || q.x > 1180f)) &&
            abs(q.x - land.center.x) < 780f * r && abs(q.y - land.center.y) < 420f * r && !land.water(q, margin)
    }
    private fun vacant(c: Int): Boolean {
        val q = Cell.pos(c)
        return open(q, 22f) && c !in blocked && !net.touches(c) && c !in net.dead && state.stations.none { it.pos.dist(q) < 64f } &&
            state.network.none { l -> l.id < AIR && l.tracks.any { it.dist(q) < 30f } }
    }
    private fun crossed(a: V2, b: V2) = (1..11).any { land.water(a + (b - a) * (it / 12f)) }

    private fun buildShop(color: Int): Shop? {
        val r = reveal()
        var best: Shop? = null; var top = -1e9f
        repeat(140) {
            val c = Cell.of(V2(land.center.x + (rng.nextFloat() * 2 - 1) * 700f * r, land.center.y + (rng.nextFloat() * 2 - 1) * 380f * r))
            if (!vacant(c)) return@repeat
            val s = Shop(0, color, c, rng.nextInt(4), state.time)
            if (s.covers.any { !vacant(it) } || state.stations.any { it.pos.dist(s.body) < 100f } || state.shops.any { it.body.dist(s.body) < 180f }) return@repeat
            // Loin des autres batiments, avec de la place devant l'entree.
            val gap = state.shops.minOfOrNull { it.body.dist(s.body) } ?: 400f
            val score = min(gap, 420f) + (if (vacant(Cell.of(s.pos - s.way * Cell.SIZE))) 200f else 0f) + rng.nextFloat() * 120f
            if (score > top) { top = score; best = s }
        }
        return best?.let { b -> Shop(state.nextId++, color, b.cell, b.dir, state.time).also { state.shops += it; mapTown(); events += Event.NewShop(it.id, it.pos.x) } }
    }
    private fun buildHouse(color: Int): House? {
        val shops = state.shops.filter { it.color == color }.ifEmpty { return null }
        val kin = state.houses.filter { it.color == color }
        var best = -1; var top = -1e9f
        repeat(120) {
            // Souvent pres d'une maison de la meme couleur : un quartier se forme.
            val near = if (kin.isNotEmpty() && rng.nextFloat() < .7f) kin.random(rng).pos else null
            val a = rng.nextFloat() * 6.28f; val shop = shops.random(rng)
            val c = Cell.of((near ?: shop.pos) + V2(cos(a), sin(a)) * if (near != null) 40f + rng.nextFloat() * 50f else 150f + rng.nextFloat() * 260f)
            if (!vacant(c)) return@repeat
            val q = Cell.pos(c)
            val score = -abs(q.dist(shop.pos) - 230f) - (if (crossed(q, shop.pos)) 260f else 0f) + rng.nextFloat() * 90f
            if (score > top) { top = score; best = c }
        }
        if (best < 0) return null
        return House(state.nextId++, color, best, state.time).also { h ->
            state.houses += h; mapTown()
            repeat(CARS) { state.cars += Car(state.nextId++, h.id, timer = 1f + it) }
            events += Event.NewHouse(h.id, h.pos.x)
        }
    }

    private fun growTown(dt: Float) {
        state.nextHouse -= dt
        if (state.nextHouse > 0) return
        val age = state.day - (state.shops.minOfOrNull { (it.born / DAY).toInt() } ?: state.day)
        val kinds = state.shops.map { it.color }.distinct()
        state.nextHouse = max(9f, 17f - age * .8f) * (.8f + rng.nextFloat() * .4f)
        // Une couleur de plus tous les jours et demi, puis un second batiment pour les anciennes.
        if (state.shops.isEmpty() || state.shops.size < min(MAX_SHOPS, 1 + age * 2 / 3) && rng.nextFloat() < .5f) {
            val color = (0 until TOWN.size).filter { it !in kinds }.minOrNull() ?: kinds.random(rng)
            if (buildShop(color) != null) { repeat(if (color in kinds) 1 else 2) { buildHouse(color) }; return }
        }
        if (state.houses.size >= MAX_HOUSES) return
        // La couleur la moins bien servie d'abord.
        kinds.minByOrNull { k -> state.houses.count { it.color == k } / state.shops.count { it.color == k }.toFloat() + rng.nextFloat() }?.let(::buildHouse)
    }

    private fun trade(dt: Float): Boolean {
        for (s in state.shops) {
            s.next -= dt
            if (s.next <= 0) {
                val d = (state.time / DAY).let { if (state.free) min(it, 5f) else it }
                s.next = PIN / ((1f + .07f * d) * city.demand * if (state.time - s.born < 40f) .6f else 1f) * (.6f + rng.nextFloat() * .8f)
                if (!state.free || s.pins < 12) { s.pins++; events += Event.Pin(s.id, s.body.x) }
            }
            val over = s.pins > SHOP_ROOM && !state.free
            val was = s.overload
            s.overload = if (over) s.overload + dt / PATIENCE else max(0f, s.overload - dt / (PATIENCE * .5f))
            if (was < .02f && s.overload >= .02f && over) events += Event.Alarm(s.id)
            if (s.overload >= 1f) { state.phase = Phase.OVER; state.fatal = s.id; events += Event.Over; return false }
        }
        return true
    }

    /** Case de stationnement devant le batiment. */
    private fun bay(s: Shop, c: Car): V2 { val n = state.cars.filter { it.stopped && it.to == s.id }.indexOf(c).coerceAtLeast(0); return s.pos + s.way * 14f + s.way.perp() * ((n % 5 - 2) * 13f) }
    fun atHome(c: Car) = c.stopped && c.to < 0
    fun carPos(c: Car): Pair<V2, V2> = if (!c.stopped && c.way.size >= 2) net.place(c)
        else shop(c.to)?.let { bay(it, c) to it.way } ?: ((house(c.home)?.pos ?: V2(0f, 0f)) to V2(1f, 0f))

    private fun send(c: Car, from: Int, to: Int): Boolean {
        c.way = net.path(from, to) ?: return false
        c.i = 0; c.s = 0f; c.v = 0f; c.stuck = 0f; c.stopped = false
        return true
    }
    private fun rest(c: Car, t: Float) { c.stopped = true; c.to = -1; c.loaded = false; c.timer = t }

    private var watch = 0f
    private fun traffic(dt: Float) {
        // Une route enlevee emporte son rond-point.
        if (state.rounds.isNotEmpty()) state.rounds.removeAll { !net.touches(it) }
        for (c in state.cars) if (c.stopped) {
            c.timer -= dt
            if (c.timer > 0 || c.to < 0) continue
            val s = shop(c.to) ?: run { rest(c, 0f); null } ?: continue
            if (!c.loaded) {
                c.loaded = true; s.pins = max(0, s.pins - 1); c.timer = .45f
                arrived(); events += Event.Picked(s.id, s.body.x, c.id)
            } else { val h = house(c.home); if (h == null || !send(c, s.cell, h.cell)) rest(c, 1f) else c.to = -1 }
        }
        // Chaque demande sans voiture appelle la plus proche de sa couleur.
        watch -= dt
        if (watch <= 0f) {
            watch = .3f
            for (s in state.shops) {
                val due = s.pins - state.cars.count { it.to == s.id && !it.loaded }
                if (due <= 0 || !net.touches(s.cell)) continue
                state.cars.filter { atHome(it) && it.timer <= 0f && house(it.home)?.color == s.color && net.length(house(it.home)!!.cell, s.cell) < 1e8f }
                    .distinctBy { it.home }.sortedBy { net.length(house(it.home)!!.cell, s.cell) }.take(due)
                    .forEach { if (send(it, house(it.home)!!.cell, s.cell)) it.to = s.id }
            }
        }
        net.flow(state.cars, dt, arrive = { if (it.to < 0) rest(it, .8f) else { it.timer = .5f } }, lost = { rest(it, 1.5f) })
    }

    fun room(s: Station) = if (s.hub) 18 else 7

    private fun endDay() {
        state.day++
        state.time = state.day * DAY
        if (state.free) { events += Event.DayEnd; return }
        state.trams++
        // Un seul moyen de transport nouveau a la fois, offert en plus du choix.
        state.novelty = when {
            state.roadStock == 0 -> Gift.ROUTE
            // Le ferry attend que deux stations bordent la meme eau.
            state.ports == 0 && shores().isNotEmpty() && state.day >= 2 -> Gift.FERRY
            state.metros == 0 && state.day >= 2 -> Gift.METRO
            state.highwayStock == 0 && state.day >= 3 -> Gift.AUTOROUTE
            state.busStock == 0 && state.day >= 4 -> Gift.BUS
            state.roundStock == 0 && state.day >= 5 -> Gift.ROND
            else -> null
        }
        if (state.roadStock > 0) state.roadStock += ROADS_DAILY
        state.novelty?.let(::give)
        // Le materiel s'ouvre peu a peu : lignes, trams et ponts d'abord, wagons au deuxieme soir, poles au quatrieme.
        val pool = mutableListOf(Gift.PONT, Gift.TRAM, Gift.WAGON)
        if (state.day >= 4) pool += Gift.POLE
        if (state.day >= 3) pool += Gift.ROUTE
        if (state.day >= 7 && state.busStock in 1..3) pool += Gift.BUS
        if (state.day >= 7 && state.metros == 1) pool += Gift.METRO
        if (state.airports in 2..3) pool += Gift.AVION
        if (state.day >= 5 && state.ports in 2..3) pool += Gift.FERRY
        if (state.day >= 5 && state.highwayStock in 1..5) pool += Gift.AUTOROUTE
        if (state.day >= 6 && state.roundStock in 1..6) pool += Gift.ROND
        val first = if (state.lines < TRAMS && (state.day == 1 || state.day % 2 == 0)) Gift.LIGNE
            // La premiere fois qu'un materiel existe, il est propose.
            else if (state.day == 3 && state.wagons <= 1) Gift.WAGON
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
        Gift.FERRY -> state.ports += if (state.ports == 0) 2 else 1
        Gift.AUTOROUTE -> state.highwayStock++
        Gift.ROND -> state.roundStock += 2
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
        val c = Cell.of(p).let { if (net.touches(it)) it else net.ramp(p) ?: it }
        return if (c == cell(to)) paved(listOf(c), p.takeIf { it.dist(Cell.pos(c)) > 1f }) else net.path(c, cell(to))?.let { q -> paved(if (Cell.pos(c).dist(p) > Cell.SIZE) q else q.drop(1), p) }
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

    // ---------------------------------------------------------------- ferry
    fun portsFree() = state.ports - state.stations.count { it.port }
    /** Embarcadere d'une station proche de l'eau, null sinon. */
    fun quay(s: Station): V2? = sea.quay(s.pos)
    /** Couples de stations que l'eau relie, les plus eloignees d'abord. */
    fun shores(): List<Pair<Station, Station>> {
        val near = state.stations.mapNotNull { s -> sea.quay(s.pos)?.let { s to sea.basin(it) } }
        return near.flatMap { (a, i) -> near.filter { (b, j) -> i == j && b.id > a.id && a.pos.dist(b.pos) > 240f }.map { (b, _) -> a to b } }.sortedByDescending { (a, b) -> a.pos.dist(b.pos) }
    }
    fun addPort(s: Station): Boolean {
        if (portsFree() <= 0 || s.port) return false
        val q = quay(s) ?: run { refuse("Ferry : trop loin de la rive"); return false }
        val list = state.stations.filter { it.port }
        if (list.any { sea.basin(quay(it)!!) != sea.basin(q) }) { refuse("Ferry : aucune voie d'eau"); return false }
        s.port = true
        if (list.isNotEmpty()) {
            val l = line(SEA)
            if (l == null) state.network += Line(SEA, listOf(list[0].id, s.id), false, Mode.FERRY)
            // L'escale s'insere la ou elle rallonge le moins.
            else { val i = (0..l.stops.size).minBy { k -> val t = l.stops.toMutableList().apply { add(k, s.id) }; t.zipWithNext().sumOf { (a, b) -> station(a).pos.dist(station(b).pos).toDouble() } }; l.stops = l.stops.toMutableList().apply { add(i, s.id) } }
            rebuild()
            launch(line(SEA)!!, s.id, 2)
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
                t.trail.clear()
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
            if (l.mode == Mode.FERRY) events += Event.Horn(s.id, s.x)
            val last = t.path?.takeIf { it.pts.last().dist(s.pos) < 3f }
            if (last == null) t.trail.clear() else { t.trail.add(0, last); while (t.trail.size > 3) t.trail.removeAt(3) }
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
        for (l in state.network) if (l.id < AIR) for (i in 0 until l.segments) {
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
            if (l.mode == Mode.FERRY) {
                l.tracks = (0 until l.segments).map { sea.route(quay(station(l.stops[it]))!!, quay(station(l.stops[(it + 1) % n]))!!) }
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
            l.grips = if (l.loop || l.id >= AIR || l.tracks.isEmpty()) emptyList() else listOf(false, true).map { end ->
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
    fun tramsFree() = state.trams - state.fleet.filter { it.line < TRAMS }.sumOf { it.locos }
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
        if (t.wagons >= if (t.locos > 1) 4 else 3) { refuse("Trop de wagons pour la motrice"); return false }
        t.wagons++
        return true
    }

    /** Attelle une seconde motrice en queue. */
    fun addLoco(t: Tram): Boolean {
        if (t.line >= TRAMS || t.locos > 1) return false
        if (tramsFree() <= 0) { refuse("Aucun tram en réserve"); return false }
        t.locos = 2
        return true
    }
    /** La seconde motrice repart en reserve, avec le wagon qu'elle seule pouvait tirer. */
    fun dropLoco(t: Tram): Boolean {
        if (t.locos < 2) return false
        t.locos = 1; t.wagons = min(3, t.wagons)
        spill(t)
        return true
    }
    private fun spill(t: Tram) { while (t.riders.size > t.capacity) station(if (t.stopped) t.from else t.to).waiting += t.riders.removeAt(t.riders.size - 1) }

    /** Decroche le dernier wagon : il revient en reserve, ceux qui n'ont plus de place descendent. */
    fun dropWagon(t: Tram): Boolean {
        if (t.wagons <= (if (t.line < TRAMS) 0 else 1) || t.line >= AIR) return false
        t.wagons--
        spill(t)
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
        var left = -s
        for (b in t.trail) { if (left < b.length) return b.at(b.length - left) to b.dir(b.length - left); left -= b.length }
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
        const val AIRPORT_AT = 260
        const val AIR_GAP = 420f
        const val HIGHWAY_MIN = 150f
        const val HANDLE = 44f
        /** Rayon de tous les virages du plan. */
        const val RADIUS = 38f
        const val LANE = 13f
        const val GRID = Cell.SIZE
        /** Voitures par maison ; secondes entre deux demandes ; demandes qu'un batiment supporte. */
        const val CARS = 2
        const val PIN = 5f
        const val SHOP_ROOM = 8
        const val MAX_SHOPS = 8
        const val MAX_HOUSES = 34
        /** Teintes des quartiers, dans la palette des lignes. */
        val TOWN = intArrayOf(0, 1, 2, 4, 5)
        /** Troncons de route par renfort, puis chaque soir. */
        const val ROADS = 34
        const val ROADS_DAILY = 12
        private val TURN = floatArrayOf(0f, 1f, 2.6f, 7f, 10f)
        const val CHANGE = 1.6f
        const val INF = 1e6f
    }
}
