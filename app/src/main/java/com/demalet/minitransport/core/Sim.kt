package com.demalet.minitransport.core

import kotlin.math.*
import kotlin.random.Random

/** Moteur du jeu, sans Android : avance par pas fixes et se teste sur ordinateur. */
class Sim(val state: GameState) {
    val city = city(state.city)
    /** 0 pour la premiere ville, 1 pour la derniere : la seule mesure de sa difficulte. */
    val rank = cities(state.game).indexOf(city) / (CITIES.size - 1f)
    /** La marche est haute entre la premiere ville et la deuxieme, puis la pente s'adoucit. */
    private val hard = rank.pow(.6f)
    val peaks = if (state.road && state.peaks) PEAKS[state.city] ?: 0 else 0
    val land = city.terrain(state.layout, if (state.road && !state.peaks && rank > .1f) 1 + (rank * 2.4f).toInt() else 0, peaks)
    val events = ArrayList<Event>()
    private var cost: Map<Int, FloatArray> = emptyMap()
    // Les jours ont rallonge : une partie reprise garde son heure.
    init { if (state.pace != DAY) { state.time *= DAY / state.pace; state.pace = DAY } }
    // Parties d'avant la 1.8 : routes et bus melaient les deux jeux, le reseau ferre continue sans eux.
    init {
        if (!state.road) state.run {
            roads.clear(); highways.clear(); rounds.clear(); houses.clear(); shops.clear(); cars.clear(); roadStock = 0; highwayStock = 0; roundStock = 0
            if (gifts.any { it.road }) gifts = listOf(Gift.TRAM, Gift.WAGON)
            if (novelty?.road == true) novelty = null
            if (free && !port) { bullets = 1; cables = CABLES }
            planes = max(planes, fleet.count { flies(it.line) })
            if (airports > 0) while (nextPlane <= delivered) nextPlane += PLANE_EVERY
        }
    }
    // Avant init : la reprise d'une partie s'en sert deja.
    val basins = if (state.canal) Basins(land) else null
    val net = Roads(state.roads, land, state.highways, state.rounds, state.lights, basins, state.locks)
    // Avant init : le reseau se reconstruit des la reprise.
    private var blocked: Set<Int> = emptySet()
    private val sea by lazy { Sea(land) }
    private var taken: Map<Int, IntArray> = emptyMap()
    private val rng get() = Random(state.seed++ * 7919 + 17)

    init {
        mapTown()
        rebuild()
        state.fleet.forEach { restorePath(it); spill(it) }
        state.ships.forEach(::course)
    }

    constructor(cityId: String, seed: Long, layout: Long = seed, free: Boolean = false, road: Boolean = false, port: Boolean = false, canal: Boolean = false) : this(GameState(cityId, seed, layout, free = free, road = road || canal, port = port, canal = canal, peaks = true, pace = DAY)) {
        state.bridges = city.bridges
        if (road || canal) {
            state.roadStock = if (canal) CANALS_START else ROADS_START
            // La premiere ville laisse un pont d'avance.
            if (rank == 0f) state.bridges++
            state.tunnels = peaks
            if (canal) { state.lockStock = 3; if (free) state.lockStock = 99 }
            if (free) state.run { bridges = 99; roadStock = 900; highwayStock = 12; roundStock = 20; lightStock = 20; tunnels = 99 }
            // Un batiment, deux maisons : la premiere route se devine.
            var n = 0; while (state.shops.isEmpty() && n++ < 40) buildShop(0)
            n = 0; while (state.houses.size < 2 && n++ < 40) buildHouse(0)
            state.nextHouse = 16f
            return
        }
        if (port) {
            if (free) state.run { lines = TRAMS; trams = 40; wagons = 60; bridges = 99; hubs = 30; routes = ROUTES; cranes = 30 }
            val d = dockSpot(true) ?: V2(800f, 560f)
            addStation(Place.QUAI, d); state.stations[0].nextShip = 3f
            for (k in listOf(Place.ROND, Place.CARRE)) {
                var spot: V2? = null; var n = 0
                while (spot == null && n++ < 3000) { val a = rng.nextFloat() * 6.28f; val q = snap(d + V2(cos(a), sin(a)) * (170f + rng.nextFloat() * 110f + n * .1f)); if (free(q) || n > 1500 && !land.water(q, 40f) && q.x in 90f..WORLD_W - 90f && q.y in 90f..WORLD_H - 90f && state.stations.none { it.pos.dist(q) < 150f }) spot = q }
                addStation(k, spot ?: snap(d + V2(if (k == Place.ROND) -200f else 200f, -160f)))
            }
            return
        }
        // Un wagon des le depart : l'attelage s'apprend tout de suite.
        state.wagons = 1
        if (free) state.run { lines = TRAMS; trams = 40; wagons = 60; bridges = 99; hubs = 30; metros = METROS; bullets = 1; cables = CABLES; airports = 6; planes = FLIGHTS.size; ports = 6 }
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
            !land.water(q, if (state.port) 62f else 34f) && state.stations.none { if (it.kind == Place.QUAI) abs(it.x - q.x) < 160f && abs(it.y - q.y) < 110f else it.pos.dist(q) < 104f }
    }

    /** Les stations tombent sur une trame : tous les traces restent a 0, 45 ou 90 degres. */
    private fun snap(q: V2) = V2((q.x / GRID).roundToInt() * GRID, (q.y / GRID).roundToInt() * GRID)

    private fun addStation(kind: Place, q: V2) {
        val s = Station(state.nextId++, kind, q.x, q.y, state.time)
        s.nextSpawn = 3f + rng.nextFloat() * 8f
        state.stations += s
        events += Event.NewStation(s.id)
    }

    fun docks() = state.stations.filter { it.kind == Place.QUAI }
    fun shore(s: Station) = land.shores.minBy { abs(it.edge(s.x) - s.y) }
    /** Place d'un quai : contre une rive droite, loin des autres et de l'embouchure. */
    private fun dockSpot(central: Boolean = false, r: Float = reveal()): V2? {
        val at = land.shores.flatMap { h -> h.flats.flatMap { (a, b, y) -> (0..40).map { it * GRID }.filter { it in a + 110f..b - 110f }.map { V2(it, y - h.sea * 50f) } } }
            .filter { q -> abs(q.x - land.center.x) < 780f * (if (central) .8f else r) && q.x in 150f..WORLD_W - 150f && state.stations.none { if (it.kind == Place.QUAI) it.pos.dist(q) < 320f else abs(it.x - q.x) < 160f && abs(it.y - q.y) < 100f } && (-2..2).none { land.water(q + V2(it * 50f, 0f), 8f) } }
        return if (central) at.minByOrNull { abs(it.x - land.center.x) + rng.nextInt(120) } else at.randomOrNull(rng) ?: if (r < 1f && docks().size < 2) dockSpot(false, 1f) else null
    }

    private fun growCity() {
        if (state.port && docks().size < min(5, 1 + state.stations.size / 4)) dockSpot()?.let { addStation(Place.QUAI, it); state.stations.last().nextShip = 5f; return }
        if (state.stations.size >= if (state.port) MAX_YARDS else MAX_STATIONS) { state.nextStation = 1e9f; return }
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
        // Une usine exporte surtout ; le reste va aux autres usines.
        if (state.port && from.kind != Place.QUAI && rng.nextFloat() < EXPORT) return Place.QUAI
        val kinds = state.stations.map { it.kind }.distinct().filter { it != from.kind && it != Place.QUAI }
        if (kinds.isEmpty()) return null
        fun weight(k: Place) = if (k.rare) .55f else 1f
        var r = rng.nextFloat() * kinds.sumOf { weight(it).toDouble() }.toFloat()
        for (k in kinds) { r -= weight(k); if (r <= 0) return k }
        return kinds.last()
    }

    // ---------------------------------------------------------------- equilibre
    /**
     * Pression : part de la capacite theorique que la demande reclame. Sous 1 la partie tient avec un bon trace ;
     * elle part d'autant plus haut et monte d'autant plus vite que la ville est loin dans la liste, puis depasse 1.
     */
    fun pressure(): Float {
        val d = (state.time / DAY).let { if (state.free) min(it, 3f) else it }
        val a = if (state.canal) lerp(CANAL_EASY, CANAL_HARD, hard) else if (state.port) lerp(PORT_EASY, PORT_HARD, hard) else if (state.road) lerp(ROAD_EASY, ROAD_HARD, hard) else lerp(RAIL_EASY, RAIL_HARD, hard)
        val climb = lerp(.09f, .14f, hard)
        return a * (1f + climb * d + .006f * d * d)
    }
    /** Matin et soir charges, creux entre les deux. */
    private fun rush() = if (dayPart in .08f..(.3f) || dayPart in .62f..(.8f)) 1.3f else .85f

    /**
     * Voyageurs par seconde pour tout le reseau. Une rame de vitesse v dessert un arret toutes les 2Ns/(vT) secondes
     * (N arrets espaces de s, T rames) : a demande totale egale, chaque passage trouve 2.demande.s/(vT) personnes, quel
     * que soit N. La demande doit donc suivre les places en service : celles qu'un joueur a normalement recues ce jour-la,
     * et non les siennes, pour qu'un bon choix de materiel paie toujours.
     */
    private fun demand(): Float {
        val d = (state.time / DAY).let { if (state.free) min(it, 3f) else it }
        return pressure() * Tram.SEATS * (2f + 1.55f * d) * FLOW * rush()
    }
    private fun share(s: Station) = if (state.time - s.born < 25f) .6f else 1f
    /** Secondes entre deux voyageurs a une station. */
    private fun interval(s: Station) = state.stations.sumOf { if (it.kind == Place.QUAI) 0.0 else share(it).toDouble() }.toFloat() / (demand() * share(s) * if (state.port) 1f - IMPORT else 1f)

    // ---------------------------------------------------------------- navires
    fun ship(id: Int) = state.ships.firstOrNull { it.id == id }
    /** Trajectoire : du large au quai en S, puis du quai au large. Sens unique, donc jamais face a face. */
    private fun course(k: Ship) {
        val d = station(k.dock); val h = shore(d); val e = h.sea.toFloat()
        val y = h.edge(d.x) + e * (k.beam + 9f)
        val pts = if (k.phase < 2) listOf(V2(if (e > 0) min(-200f, d.x - 400f) else max(WORLD_W + 200f, d.x + 400f), h.lane), V2(d.x - e * 165f, h.lane), V2(d.x - e * 60f, y), V2(d.x, y)) else listOf(V2(d.x, y), V2(d.x + e * 60f, y), V2(d.x + e * 165f, h.lane), V2(if (e > 0) max(WORLD_W + 200f, d.x + 400f) else min(-200f, d.x - 400f), h.lane))
        k.path = Track(rounded(pts, false, 90f))
        if (k.phase == 1) k.s = k.path!!.length
    }
    fun shipPos(k: Ship): Pair<V2, V2> = k.path!!.let { it.at(k.s) to it.dir(k.s) }

    private fun sail(dt: Float) {
        val docks = docks()
        for (d in docks) {
            d.nextShip -= dt
            if (d.nextShip > 0 || state.ships.any { it.dock == d.id }) continue
            val big = state.day >= BIG_SHIPS && rng.nextFloat() < .42f
            val n = if (big) 7 + rng.nextInt(5) else 3 + rng.nextInt(3)
            val k = Ship(state.nextId++, d.id, big, MutableList(n) { destination(d) ?: Place.ROND }, n)
            course(k)
            // Le chenal doit etre libre a l'entree.
            if (state.ships.any { shipPos(it).first.dist(k.path!!.at(0f)) < 260f }) continue
            state.ships += k
            d.nextShip = n / (demand() * IMPORT / docks.size) * (.8f + rng.nextFloat() * .4f)
        }
        for (k in state.ships.toList()) {
            val d = station(k.dock)
            if (k.phase == 1) {
                k.timer -= dt
                if (k.timer > 0) continue
                val turn = LIFT / d.cranes
                if (k.cargo.isNotEmpty()) {
                    if (d.waiting.size >= room(d)) { k.held += dt; continue }
                    k.held = 0f; k.timer = turn
                    val c = k.cargo.removeAt(k.cargo.size - 1); d.waiting += c
                    events += Event.Lift(d.id, d.x, k.id, c, -1, k.cargo.size, d.waiting.size - 1)
                } else if (d.stock > 0 && k.loaded < k.want) {
                    d.stock--; k.loaded++; k.timer = turn
                    events += Event.Lift(d.id, d.x, k.id, Place.QUAI, 1, k.loaded - 1, min(d.stock, 11))
                } else if (k.timer < -1.4f && state.ships.none { it !== k && it.phase != 1 && shore(station(it.dock)) === shore(d) && abs(shipPos(it).first.x - d.x - shore(d).sea * 60f) < 330f }) {
                    k.phase = 2; k.s = 0f; k.v = 0f; course(k); events += Event.Horn(d.id, d.x)
                }
                continue
            }
            val p = k.path!!; val (at, dir) = shipPos(k)
            // Garde ses distances avec le navire de devant, dans le chenal.
            val jam = state.ships.any { o -> o !== k && o.phase != 1 && shipPos(o).first.let { q -> val f = q - at; val along = f.x * dir.x + f.y * dir.y; along > 0f && along < k.half + o.half + 50f && abs(f.x * dir.y - f.y * dir.x) < if (o.phase == 2 && shore(station(o.dock)) === shore(d)) 170f else 44f } }
            val goal = if (jam) 0f else if (k.phase == 0) min(Ship.SPEED, sqrt(2 * Ship.ACCEL * .7f * max(0f, p.length - k.s)) + 3f) else Ship.SPEED
            k.v = if (goal < k.v) max(goal, k.v - Ship.ACCEL * 2.4f * dt) else min(goal, k.v + Ship.ACCEL * dt)
            k.s += k.v * dt
            if (k.s >= p.length) if (k.phase == 0) { k.s = p.length; k.v = 0f; k.phase = 1; k.timer = .9f; events += Event.Horn(d.id, d.x) } else state.ships -= k
        }
    }

    /** Aller-retour normal d'une peniche vers cette usine : la distance a vol d'oiseau, un detour raisonnable et les manoeuvres. */
    private fun voyage(s: Shop): Float {
        val d = state.houses.filter { h -> h.color == s.color && state.shops.none { it.color == s.color && it.pos.dist(h.pos) < s.pos.dist(h.pos) - 1f } }.map { it.pos.dist(s.pos) }
        return max(VOYAGE, 4f + DETOUR * 2f * (if (d.isEmpty()) 400f else d.average().toFloat()) / Roads.BARGE)
    }
    /** Demandes par seconde d'un batiment : ce que ses maisons peuvent servir par une route directe, fois la pression. */
    private fun orders(s: Shop): Float {
        val homes = state.houses.count { it.color == s.color }.coerceAtLeast(1)
        // Une seule entree par batiment : au-dela d'un quartier normal, elle sature avant les voitures.
        val each = homes / state.shops.count { it.color == s.color }.toFloat()
        return pressure() * (if (each > QUARTER) QUARTER + (each - QUARTER) * .3f else each) * CARS / (if (state.canal) voyage(s) else ROUND_TRIP) * rush() * if (state.time - s.born < 40f) .6f else 1f
    }

    // ---------------------------------------------------------------- temps
    fun step(dt: Float) {
        if (state.phase != Phase.PLAY) return
        state.time += dt
        if (state.time >= (state.day + 1) * DAY) { endDay(); return }
        if (state.road) { growTown(dt); if (trade(dt)) traffic(dt); return }
        state.nextStation -= dt
        if (state.nextStation <= 0) {
            state.nextStation = max(14f, 31f - state.day * 1.2f) * (.8f + rng.nextFloat() * .4f)
            growCity()
        }
        for (s in state.stations) {
            s.nextSpawn -= dt
            if (s.nextSpawn <= 0 && s.kind != Place.QUAI) {
                s.nextSpawn = interval(s) * (.55f + rng.nextFloat() * .9f)
                if (!state.free || s.waiting.size < 21) destination(s)?.let { s.waiting += it; events += Event.Spawn(s.id, s.x) }
            }
            if (state.free) continue
            // Un navire coince devant un quai plein compte autant qu'une file trop longue.
            val over = s.waiting.size > room(s) || state.port && state.ships.any { it.dock == s.id && it.held > 2f }
            val was = s.overload
            s.overload = if (over) s.overload + dt / PATIENCE else max(0f, s.overload - dt / (PATIENCE * .6f))
            if (was < .02f && s.overload >= .02f && over) events += Event.Alarm(s.id)
            if (s.overload >= 1f) {
                state.phase = Phase.OVER; state.fatal = s.id
                events += Event.Over
                return
            }
        }
        if (state.port) sail(dt)
        for (t in state.fleet) move(t, dt)
    }

    // ---------------------------------------------------------------- routes et voitures
    fun roadsFree() = state.roadStock - state.roads.size
    fun locksFree() = state.lockStock - state.locks.size
    fun tunnelsFree() = state.tunnels - net.tunnels

    /** Routes d'une maison ou d'un batiment, autoroutes a part : une seule entree chacun. */
    private fun doors(c: Int) = net.around(c).filter { !net.fast(c, it) }
    /** Carreau par ou l'on entre deja dans cette maison ou ce batiment. */
    fun door(c: Int): Int? = if (c in net.dead) doors(c).firstOrNull { it !in net.dead } else null
    /** Deux diagonales ne se croisent pas au milieu d'un carreau. */
    fun crosses(a: Int, b: Int): Boolean { val (c, d) = corners(a, b); return c != a && c != b && net.has(c, d) && !net.fast(c, d) }
    /** Les deux autres coins du carre dont a et b sont la diagonale. */
    fun corners(a: Int, b: Int) = a / 64 * 64 + b % 64 to b / 64 * 64 + a % 64
    /** Troncons qu'un trace a remplaces, pour les rendre si l'on revient sur ses pas. */
    private val swaps = HashMap<Int, List<Int>>()

    /**
     * Trace un troncon entre deux carreaux voisins ; vrai si on peut passer de l'un a l'autre a la fin.
     * Jamais un angle droit et sa diagonale ensemble : la diagonale remplace l'angle, ou le trace suit l'existant.
     */
    fun addRoad(a: Int, b: Int): Boolean {
        if (!Cell.next(a, b)) return false
        if (net.has(a, b)) return true
        if (state.canal && net.open(a) && net.open(b) && net.levels[a] == net.levels[b]) return false
        if (a in blocked || b in blocked || crosses(a, b)) return false
        val gone = ArrayList<Int>()
        for (c in listOf(a, b)) if (c in net.dead) for (n in doors(c)) {
            // La maison tourne son entree ; un batiment garde la sienne, d'autres en dependent.
            if (state.shops.any { it.cell == c }) { refuse("Une seule entrée par bâtiment"); return false }
            gone += Cell.key(c, n)
        }
        val third = net.around(a).filter { n -> n !in net.dead && Cell.next(n, a) && Cell.next(n, b) && !net.natural(n, a) && !net.natural(n, b) && net.has(n, b) && !net.fast(n, a) && !net.fast(n, b) && Cell.key(a, n) !in gone && Cell.key(b, n) !in gone }
        if (third.isNotEmpty()) {
            val n = third.singleOrNull()?.takeIf { a % 64 != b % 64 && a / 64 != b / 64 && net.around(it).size == 2 } ?: return true
            gone += Cell.key(a, n); gone += Cell.key(n, b)
        }
        if (roadsFree() + gone.size <= 0) { refuse("Plus de route en réserve"); return false }
        val before = bridgesUsed(); val dug = net.tunnels
        state.locks -= gone.toSet()
        for (k in gone) Cell.ends(k).let { (x, y) -> net.drop(x, y) }
        // Deux plans d'eau de niveaux differents se rejoignent : une ecluse prend place ici.
        val sas = state.canal && a !in net.dead && b !in net.dead && net.levels[a].let { x -> val y = net.levels[b]; x != null && y != null && x != y }
        if (sas && locksFree() <= 0) { restore(gone); refuse("Plus d'écluse disponible"); return false }
        if (sas) state.locks += Cell.key(a, b)
        net.add(a, b)
        val why = if (bridgesUsed() > state.bridges && bridgesUsed() > before) "Plus de pont disponible" else if (net.tunnels > state.tunnels && net.tunnels > dug) "Plus de tunnel disponible"
            else if (idle(a, b)) "Une route mène à un bâtiment" else null
        if (why != null) { state.locks -= Cell.key(a, b); net.drop(a, b); restore(gone); refuse(why); return false }
        if (gone.isNotEmpty()) swaps[Cell.key(a, b)] = gone
        return true
    }
    /** Route qui ne relie que des maisons : ni batiment au bout, ni bout encore libre. */
    private fun idle(a: Int, b: Int): Boolean {
        val homes = state.houses.mapTo(HashSet()) { it.cell }; val seen = hashSetOf(a, b); val todo = arrayListOf(a, b); var n = 0
        while (todo.isNotEmpty()) {
            val c = todo.removeAt(todo.size - 1)
            if (net.open(c)) return false
            if (c in net.dead) { if (c !in homes) return false; n++; continue }
            val near = net.around(c); if (near.size < 2) return false
            for (x in near) if (seen.add(x)) todo += x
        }
        return n > 1
    }
    private fun restore(l: List<Int>) { for (k in l) Cell.ends(k).let { (x, y) -> if (!net.has(x, y)) { val i = net.levels[x]; val j = net.levels[y]
        if (state.canal && x !in net.dead && y !in net.dead && i != null && j != null && i != j) { if (locksFree() <= 0) return@let; state.locks += k }
        net.add(x, y) } } }
    /** Revient sur un troncon qu'on vient de poser : ce qu'il remplacait reapparait. */
    fun undoRoad(a: Int, b: Int) { dropRoad(a, b); if (!net.has(a, b)) swaps.remove(Cell.key(a, b))?.let(::restore) }
    fun dropRoad(a: Int, b: Int) {
        if (!net.has(a, b)) return
        if (net.natural(a, b)) return
        val before = bridgesUsed(); val dug = net.tunnels
        state.locks -= Cell.key(a, b)
        net.drop(a, b)
        // Couper un pont en deux en demanderait un de plus.
        if (bridgesUsed() > state.bridges && bridgesUsed() > before) { net.add(a, b); refuse("Plus de pont disponible") }
        else if (net.tunnels > state.tunnels && net.tunnels > dug) { net.add(a, b); refuse("Plus de tunnel disponible") }
    }
    /** Trace la route la moins chere entre deux carreaux : l'existant est presque gratuit, eau et collines tres cheres. */
    fun link(from: Int, to: Int, reuse: Float = .1f): Boolean {
        val d = hashMapOf(from to 0f); val up = HashMap<Int, Int>()
        val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second }); q += from to 0f
        while (q.isNotEmpty()) {
            val (c, l) = q.poll()!!
            if (c == to) break
            if (l > d.getValue(c) || c != from && c in net.dead) continue
            for (y in -1..1) for (x in -1..1) {
                val n = c + y * 64 + x
                if (n == c || n % 64 !in 1..39 || n / 64 !in 1..21 || !Cell.next(c, n) || n in blocked) continue
                if (!net.has(c, n) && (crosses(c, n) || c in net.dead && doors(c).isNotEmpty() || n in net.dead && doors(n).isNotEmpty())) continue
                val m = l + if (net.has(c, n)) reuse else (if (x != 0 && y != 0) 1.2f else 1f) + (if (!state.canal && land.water(Cell.pos(n), 4f) || land.hill(Cell.pos(n))) 6f else 0f) + (if (state.canal && net.levels[c].let { x -> val y = net.levels[n]; x != null && y != null && x != y }) (if (locksFree() > 0) 4f else 60f) else 0f)
                if (m < (d[n] ?: 1e9f)) { d[n] = m; up[n] = c; q += n to m }
            }
        }
        val way = generateSequence(to) { up[it] }.toList().reversed()
        if (way.first() != from || way.zipWithNext().count { (x, y) -> !net.has(x, y) } > roadsFree()) return false
        return way.zipWithNext().all { (x, y) -> addRoad(x, y) }
    }

    // ---------------------------------------------------------------- autoroutes et ronds-points
    fun highwaysFree() = state.highwayStock - state.highways.size
    fun roundsFree() = state.roundStock - state.rounds.size
    /** Entre deux carreaux quelconques, tout droit, par-dessus l'eau et le reste. */
    fun addHighway(from: Int, to: Int): Boolean {
        if (from == to || net.fast(from, to)) return false
        if (highwaysFree() > 0 && Cell.pos(from).dist(Cell.pos(to)) >= HIGHWAY_MIN) { val a = foot(from, to); val b = foot(to, from); if (a != from || b != to) return a != null && b != null && addHighway(a, b) }
        val a = from; val b = to
        if (highwaysFree() <= 0) { refuse("Plus d'autoroute en réserve"); return false }
        if (!ramp(a) || !ramp(b)) { refuse("Autoroute : pas de place ici"); return false }
        if (Cell.pos(a).dist(Cell.pos(b)) < HIGHWAY_MIN) { refuse("Autoroute trop courte"); return false }
        if (net.levels[a].let { x -> val y = net.levels[b]; x != null && y != null && x != y }) { refuse("Pont-canal : même niveau d'eau aux deux bouts"); return false }
        net.addFast(a, b)
        return true
    }
    /** La bretelle d'une maison ou d'un batiment se pose sur sa route, tracee au besoin du cote ou l'on va. */
    private fun foot(c: Int, to: Int): Int? {
        if (c !in net.dead) return c
        door(c)?.let { return it }
        val at = (-1..1).flatMap { y -> (-1..1).map { x -> c + y * 64 + x } }.filter { it != c && Cell.next(c, it) && it !in net.dead && ramp(it) && !crosses(c, it) }.minByOrNull { Cell.pos(it).dist(Cell.pos(to)) }
        if (at == null) refuse("Autoroute : pas de place ici")
        return at?.takeIf { addRoad(c, it) }
    }
    /** Une bretelle se pose sur la terre ferme, contre une route ou seule en attendant la sienne. */
    fun ramp(c: Int) = c !in blocked && Cell.pos(c).let { !land.water(it, 8f) && !land.hill(it, 8f) && it.x in 40f..WORLD_W - 40f && it.y in 40f..WORLD_H - 40f }
    fun dropHighway(k: Int) = net.dropFast(k)
    fun lightsFree() = state.lightStock - state.lights.size
    fun addLight(c: Int): Boolean {
        if (c in state.lights || c in state.rounds) return false
        if (lightsFree() <= 0 || !net.meets(c)) { refuse("Un feu se pose sur un carrefour"); return false }
        state.lights += c
        return true
    }
    fun addRound(c: Int): Boolean {
        if (c in state.rounds || c in state.lights) return false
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
    fun danger() = max(state.stations.maxOfOrNull { it.overload } ?: 0f, state.shops.maxOfOrNull { it.overload } ?: 0f)

    /** Le jeu de canaux s'ouvre plus large : ses rives sont loin du centre. */
    private fun scope() = if (state.canal) max(.72f, reveal()) else reveal()
    private fun open(q: V2, margin: Float): Boolean {
        val r = scope()
        return q.x in 60f..WORLD_W - 60f && q.y in 70f..WORLD_H - 80f && !(q.y < 170f && (q.x < 330f || q.x > 1180f)) &&
            abs(q.x - land.center.x) < 780f * r && abs(q.y - land.center.y) < 420f * r && !land.water(q, margin) && !land.hill(q, margin)
    }
    private fun vacant(c: Int): Boolean {
        val q = Cell.pos(c)
        return open(q, 22f) && c !in blocked && !net.touches(c) && c !in net.dead
    }
    private fun crossed(a: V2, b: V2) = (1..11).any { (a + (b - a) * (it / 12f)).let { q -> land.water(q) || land.hill(q) } }

    private fun buildShop(color: Int): Shop? {
        val r = scope()
        var best: Shop? = null; var top = -1e9f
        repeat(140) {
            val c = Cell.of(V2(land.center.x + (rng.nextFloat() * 2 - 1) * 700f * r, land.center.y + (rng.nextFloat() * 2 - 1) * 380f * r))
            if (!vacant(c)) return@repeat
            val s = Shop(0, color, c, rng.nextInt(4), state.time)
            if (s.covers.any { !vacant(it) } || state.shops.any { it.body.dist(s.body) < 180f }) return@repeat
            // Loin des autres batiments, avec de la place devant l'entree.
            val gap = state.shops.minOfOrNull { it.body.dist(s.body) } ?: 400f
            val score = min(gap, 420f) + (if (vacant(Cell.of(s.pos - s.way * Cell.SIZE))) 200f else 0f) + rng.nextFloat() * 120f - (basins?.shore(s.pos)?.let { max(0f, it.first - 110f) * 4f } ?: 0f)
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
            val c = Cell.of((near ?: shop.pos) + V2(cos(a), sin(a)) * if (near != null) 40f + rng.nextFloat() * 50f else if (state.canal) 260f + rng.nextFloat() * 420f else 150f + rng.nextFloat() * 260f)
            if (!vacant(c)) return@repeat
            val q = Cell.pos(c)
            // Chantiers au bord de l'eau, souvent sur un autre plan d'eau que l'usine : c'est au joueur de les relier.
            val score = if (basins != null) { val (d, l) = basins.shore(q); -abs(q.dist(shop.pos) - 400f) * .4f - max(0f, d - 90f) * 4f + (if (l != basins.shore(shop.pos).second) lerp(0f, 90f, hard) else 0f) + rng.nextFloat() * 120f }
                else -abs(q.dist(shop.pos) - 230f) - (if (crossed(q, shop.pos)) lerp(420f, 120f, rank) else 0f) + rng.nextFloat() * 90f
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
        state.nextHouse = max(9f, 18f - age * .8f) * (.8f + rng.nextFloat() * .4f)
        // Une couleur de plus tous les jours et demi, puis un second batiment pour les anciennes.
        fun crowd(k: Int) = state.houses.count { it.color == k } / state.shops.count { it.color == k }.toFloat()
        val full = kinds.isNotEmpty() && kinds.all { crowd(it) >= QUARTER }
        if (state.shops.isEmpty() || state.shops.size < MAX_SHOPS && (full || state.shops.size < 1 + age * 2 / 3 && rng.nextFloat() < .5f)) {
            val color = (0 until TOWN.size).filter { it !in kinds }.minOrNull() ?: kinds.maxBy(::crowd)
            if (buildShop(color) != null) { repeat(if (color in kinds) 1 else 2) { buildHouse(color) }; return }
        }
        if (state.houses.size >= MAX_HOUSES) return
        // La couleur la moins bien servie d'abord.
        kinds.minByOrNull { k -> crowd(k) + rng.nextFloat() }?.let(::buildHouse)
    }

    private fun trade(dt: Float): Boolean {
        for (s in state.shops) {
            s.next -= dt
            if (s.next <= 0) {
                s.next = (.6f + rng.nextFloat() * .8f) / orders(s)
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
    private fun bay(s: Shop, c: Car): V2 { val n = state.cars.filter { it.stopped && it.to == s.id }.indexOf(c).coerceAtLeast(0); return s.pos + s.way * 14f + s.way.perp() * ((n % 4 - 1.5f) * 12.4f) }
    fun atHome(c: Car) = c.stopped && c.to < 0
    fun carPos(c: Car): Pair<V2, V2> = if (!c.stopped && c.way.size >= 2) net.place(c)
        else shop(c.to)?.let { bay(it, c) to it.way } ?: ((house(c.home)?.pos ?: V2(0f, 0f)) to V2(1f, 0f))

    private fun send(c: Car, from: Int, to: Int): Boolean {
        c.way = net.route(from, to, state.cars) ?: return false
        c.i = 0; c.s = 0f; c.v = 0f; c.stuck = 0f; c.stopped = false
        return true
    }
    private fun rest(c: Car, t: Float) { c.stopped = true; c.to = -1; c.loaded = false; c.timer = t }

    private var watch = 0f
    private val sluiced = HashMap<Int, Int>()
    private fun traffic(dt: Float) {
        // Un carrefour defait rend son rond-point ou son feu.
        state.rounds.removeAll { !net.meets(it) }; state.lights.removeAll { !net.meets(it) }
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
        if (state.locks.isNotEmpty()) for (c in state.cars) { val k = if (c.stopped || c.i + 1 >= c.way.size || !net.lock(c.way[c.i], c.way[c.i + 1])) 0 else Cell.key(c.way[c.i], c.way[c.i + 1])
            if (k == 0) sluiced.remove(c.id) else if (sluiced.put(c.id, k) != k) events += Event.Sluice(Cell.pos(c.way[c.i]).x, (net.levels[c.way[c.i]] ?: 0) < (net.levels[c.way[c.i + 1]] ?: 0)) }
        net.flow(state.cars, dt, arrive = { if (it.to < 0) rest(it, .8f) else { it.timer = .5f } }, lost = { rest(it, 1.5f) })
    }

    fun room(s: Station) = if (state.port) (if (s.kind == Place.QUAI) 12 else 7) + (if (s.hub) 10 else 0) else if (s.hub) 14 else 6

    private fun endDay() {
        state.day++
        state.time = state.day * DAY
        if (state.free) { events += Event.DayEnd; return }
        if (state.road) roadNight() else if (state.port) portNight() else railNight()
        state.phase = Phase.CHOICE
        events += Event.DayEnd
    }

    private fun roadNight() {
        state.roadStock += if (state.canal) CANALS_DAILY else ROADS_DAILY
        // En montagne, un tunnel de plus un soir sur deux.
        if (peaks > 1 && state.day % 2 == 1) state.tunnels++
        if (state.canal) { canalNight(); return }
        val pool = mutableListOf(Gift.ROUTE, Gift.FEU, Gift.ROND)
        if (land.rivers.isNotEmpty() || land.lakes.isNotEmpty()) pool += Gift.PONT
        if (land.hills.isNotEmpty()) pool += Gift.TUNNEL
        if (state.day >= 2) pool += Gift.AUTOROUTE
        // Le deuxieme soir ouvre les autoroutes ; ensuite, un ouvrage epuise revient d'abord.
        val first = if (state.day == 2) Gift.AUTOROUTE else if (Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else if (Gift.TUNNEL in pool && tunnelsFree() <= 0) Gift.TUNNEL else pool.random(rng)
        state.gifts = listOf(first, (pool - first).random(rng))
    }

    /** Le premier soir donne une ecluse, le deuxieme un pont-canal ; ensuite, l'ouvrage epuise revient d'abord. */
    private fun canalNight() {
        val pool = mutableListOf(Gift.ROUTE, Gift.ROND, Gift.ECLUSE)
        if (state.day >= 2) pool += Gift.AUTOROUTE
        val first = if (state.day == 1 || locksFree() <= 0) Gift.ECLUSE else if (state.day == 2) Gift.AUTOROUTE else pool.random(rng)
        state.gifts = listOf(first, (pool - first).random(rng))
    }

    private fun portNight() {
        state.trams++
        state.novelty = when (state.day) { 1 -> Gift.CAMION; 3 -> Gift.GRUE; BIG_SHIPS -> Gift.CARGO; else -> null }
        state.novelty?.let(::give)
        val pool = mutableListOf(Gift.TRAM, Gift.WAGON)
        if (land.rivers.isNotEmpty()) pool += Gift.PONT
        if (state.day >= 2) pool += Gift.POLE
        if (state.day >= 4) pool += Gift.GRUE
        if (state.day >= 4 && state.routes < ROUTES) pool += Gift.CAMION
        val first = if (state.lines < TRAMS && state.day % 2 == 0) Gift.LIGNE else pool.random(rng)
        pool -= first
        state.gifts = listOf(first, if (Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else pool.random(rng))
    }

    private fun railNight() {
        state.trams++
        // Un seul moyen de transport nouveau a la fois, offert en plus du choix.
        state.novelty = when {
            // Le ferry attend que deux stations bordent la meme eau.
            state.ports == 0 && state.day >= 3 && shores().isNotEmpty() -> Gift.FERRY
            state.metros == 0 && state.day >= 4 -> Gift.METRO
            state.cables == 0 && state.day >= 6 -> Gift.CABLE
            state.bullets == 0 && state.day >= 8 -> Gift.SHINKANSEN
            else -> null
        }
        state.novelty?.let(::give)
        // Le materiel s'ouvre peu a peu : lignes, trams et ponts d'abord, wagons au deuxieme soir, poles au quatrieme.
        val pool = mutableListOf(Gift.PONT, Gift.TRAM, Gift.WAGON)
        if (state.day >= 4) pool += Gift.POLE
        if (state.day >= 8 && state.metros == 1) pool += Gift.METRO
        if (state.day >= 10 && state.cables == 1) pool += Gift.CABLE
        if (state.airports in 2..4) pool += Gift.TERMINAL
        if (state.airports > 0 && state.planes < FLIGHTS.size) pool += Gift.AVION
        if (state.day >= 7 && state.ports in 2..3) pool += Gift.FERRY
        val first = if (state.lines < TRAMS && (state.day == 1 || state.day % 2 == 0)) Gift.LIGNE
            // La premiere fois qu'un materiel existe, il est propose.
            else if (state.day == 3 && state.wagons <= 1) Gift.WAGON
            else if (state.day == 5 && state.hubs == 0) Gift.POLE
            else pool.random(rng)
        pool -= first
        // Jamais bloque par l'eau : un pont est propose des que la reserve est vide.
        val second = if (Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else pool.random(rng)
        state.gifts = listOf(first, second)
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
        Gift.METRO -> state.metros++
        Gift.SHINKANSEN -> state.bullets++
        Gift.CABLE -> state.cables++
        Gift.CAMION -> state.routes++
        Gift.GRUE -> state.cranes++
        Gift.CARGO -> Unit
        Gift.ECLUSE -> state.lockStock += 2
        Gift.TERMINAL -> state.airports++
        Gift.AVION -> state.planes++
        Gift.ROUTE -> state.roadStock += if (state.canal) CANALS else ROADS
        Gift.FERRY -> state.ports += if (state.ports == 0) 2 else 1
        Gift.AUTOROUTE -> state.highwayStock++
        Gift.ROND -> state.roundStock++
        Gift.FEU -> state.lightStock += 2
        Gift.TUNNEL -> state.tunnels += if (peaks > 1) 2 else 1
    }

    private fun arrived() {
        state.delivered++
        val star = if (state.free) -1 else goals(state.game, state.city).indexOf(state.delivered)
        if (star >= 0) events += Event.Medal(star + 1)
        else if (state.delivered % 50 == 0) events += Event.Milestone(state.delivered)
        // Deux aeroports et un avion d'un coup, puis un avion de plus a chaque palier.
        if (!state.road && !state.port && state.delivered >= state.nextPlane && (state.airports == 0 || state.planes < FLIGHTS.size)) {
            if (state.airports == 0) state.airports = 2
            state.planes++; state.nextPlane = state.delivered + PLANE_EVERY
            events += Event.Unlocked(Gift.AVION)
        }
    }

    // ---------------------------------------------------------------- aeroports
    fun planesFree() = state.planes - state.fleet.count { flies(it.line) }
    fun addAirport(s: Station): Boolean {
        if (airFree() <= 0 || s.air) return false
        if (state.stations.any { it.air && it.pos.dist(s.pos) < AIR_GAP }) { refuse("Trop près de l'autre aéroport"); return false }
        s.air = true
        // Un avion attendait : il ouvre la liaison tout de suite.
        if (planesFree() > 0 && state.stations.count { it.air } >= 2) addPlane(s)
        return true
    }
    private fun flightBetween(a: Int, b: Int) = state.network.firstOrNull { it.mode == Mode.AVION && a in it.stops && b in it.stops }
    /** Pose un avion : il part vers l'aeroport le plus demande que rien ne relie encore a celui-ci. */
    fun addPlane(s: Station): Tram? {
        if (planesFree() <= 0) { refuse("Aucun avion en réserve"); return null }
        if (!s.air) { refuse("Un avion se pose sur un aéroport"); return null }
        val goal = state.stations.filter { it.air && it !== s }.maxByOrNull { o ->
            o.waiting.size + s.waiting.count { it == o.kind } * 3 - 100 * state.fleet.count { t -> flies(t.line) && line(t.line)?.stops?.let { o.id in it && s.id in it } == true }
        } ?: run { refuse("Il faut un second aéroport"); return null }
        return launch(flightLine(s.id, goal.id) ?: return null, s.id, 1)
    }
    private fun flightLine(a: Int, b: Int): Line? = flightBetween(a, b) ?: FLIGHTS.firstOrNull { line(it) == null }?.let { id ->
        Line(id, listOf(a, b), false, Mode.AVION).also { state.network += it; rebuild() }
    }
    /** Nouvelle destination, meme en plein vol : l'avion garde son aeroport de depart. */
    fun divert(t: Tram, c: Station): Boolean {
        val old = line(t.line) ?: return false
        if (!c.air) { refuse("Un avion se pose sur un aéroport"); return false }
        if (c.id == t.from || c.id in old.stops && old.stops.size == 2) return false
        val here = if (t.stopped) station(t.from).pos else car(t, 0).first
        // La liaison abandonnee libere sa couleur avant que la nouvelle en prenne une.
        val alone = state.fleet.none { it !== t && it.line == t.line }
        if (alone) state.network -= old
        val l = flightLine(t.from, c.id) ?: run { if (alone) state.network += old; rebuild(); return false }
        rebuild()
        t.line = l.id; t.to = c.id; t.dir = 1; t.trail.clear()
        if (t.stopped) restorePath(t) else { t.path = flight(here, c.pos); t.s = 0f }
        return true
    }
    fun recallPlane(t: Tram) {
        val l = line(t.line)
        recall(t)
        if (l != null && state.fleet.none { it.line == l.id }) { state.network -= l; rebuild() }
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

    /** Retire un bateau et l'escale la plus proche ; des deux dernieres, il ne reste rien. Tout revient en reserve. */
    fun recallBoat(t: Tram) {
        val l = line(SEA) ?: return
        val s = closest(t)
        recall(t)
        if (l.stops.size <= 2) {
            state.fleet.filter { it.line == SEA }.forEach(::recall)
            state.stations.forEach { it.port = false }
            state.network -= l
        } else { s.port = false; l.stops -= s.id; astray(s) }
        rebuild()
        events += Event.Unlinked
    }
    /** Deplace l'escale la plus proche du bateau vers une autre station de la meme eau. */
    fun moveBoat(t: Tram, to: Station): Boolean {
        val l = line(SEA) ?: return false; val s = closest(t)
        if (to.port) return false
        val q = quay(to) ?: run { refuse("Ferry : trop loin de la rive"); return false }
        if (l.stops.any { it != s.id && sea.basin(quay(station(it))!!) != sea.basin(q) }) { refuse("Ferry : aucune voie d'eau"); return false }
        s.port = false; to.port = true
        l.stops = l.stops.map { if (it == s.id) to.id else it }
        astray(s); rebuild()
        return true
    }
    /** Les bateaux qui desservaient l'escale retiree rejoignent la plus proche des autres, sans traverser la terre. */
    private fun astray(s: Station) {
        val l = line(SEA)!!
        for (t in state.fleet) if (t.line == SEA && (t.from == s.id || t.to == s.id)) {
            // Ceux qui sont a bord y restent, sauf s'ils y arrivent.
            t.from = l.stops.minBy { station(it).pos.dist(s.pos) }; t.to = next(t, l, t.from)
            t.stopped = true; t.s = 0f; t.v = 0f; t.timer = .6f; t.idle = 0f; t.trail.clear()
            rebuild(); restorePath(t)
        }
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
            if (l.mode == Mode.SHINKANSEN) events += Event.Chime(s.id, s.x)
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
            if (s.kind == Place.QUAI) s.stock++
            arrived()
            events += Event.Delivered(s.kind, s.id, s.x, t.id, done)
            return true
        }
        // Il change si c'est plus court ailleurs, ou si cette ligne ne mene plus chez lui.
        val change = t.riders.indexOfFirst { val c = stay(l, s.id, next, it); c >= INF || best(s.id, it) + CHANGE < c - .01f - ease(l, s.id, next) }
        if (change >= 0) {
            val k = t.riders.removeAt(change)
            s.waiting += k
            events += Event.Change(k, s.id, s.x, t.id, change)
            return true
        }
        if (t.riders.size < t.capacity) {
            val up = s.waiting.indexOfFirst { val c = stay(l, s.id, next, it); c < INF && c <= best(s.id, it) + max(.6f, ease(l, s.id, next)) }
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

    /** Bateau, cabine, avion, metro ou shinkansen a quai : on le prend meme s'il est un peu plus long que le train. Toujours moins que le trajet lui-meme, donc personne ne tourne en rond. */
    private fun ease(l: Line, s: Int, n: Int) = if (l.mode == Mode.TRAM || state.port) 0f else .75f * hop(l, s, n)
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

    /** Quand route et rails se partagent le port : des detours a deux coudes de plus, pour ne jamais rouler l'un sur l'autre. */
    private fun detours(a: V2, b: V2): List<List<V2>> {
        val d = b - a; val m = min(abs(d.x), abs(d.y)); val diag = V2(sign(d.x) * m, sign(d.y) * m); val flat = d - diag
        if (m >= 8f && flat.len >= 8f) return listOf(listOf(a, a + flat * .5f, a + flat * .5f + diag, b), listOf(a, a + diag * .5f, a + diag * .5f + flat, b))
        val u = d.unit(); val k = min(34f, d.len * .24f)
        return listOf(1f, -1f).map { e -> val v = u.perp() * e; listOf(a, a + (u + v) * k, b + (v - u) * k, b) }
    }
    /** Longueur ou un trace en longe un autre de trop pres, loin des arrets. */
    private fun rubs(q: List<V2>, o: List<V2>, gap: Float): Float {
        var n = 0
        for (i in 1 until q.size) { val l = q[i].dist(q[i - 1]); val u = (q[i] - q[i - 1]).unit(); var m = 6f
            while (m < l) { val p = q[i - 1] + u * m; m += 12f
                if (p.dist(q.first()) < 30f || p.dist(q.last()) < 30f) continue
                for (j in 1 until o.size) { val v = (o[j] - o[j - 1]).unit(); if (abs(u.x * v.x + u.y * v.y) > .85f && distToSegment(p, o[j - 1], o[j]) < gap) { n++; break } } } }
        return n * 12f
    }

    private fun bend(from: Int, out: Int) = if (from < 0) 0f else TURN[((out - from + 8) % 8).let { min(it, 8 - it) }]

    /** Place d'une ligne dans un faisceau : une route est deux fois plus large qu'une voie. */
    private fun width(line: Int): Double = if (hauls(line)) LANE * 2.15 else LANE.toDouble()

    /** Le shinkansen ne prend que des courbes amples. */
    private fun radius(line: Int) = if (line == BULLET) 110f else RADIUS

    /** Trace provisoire sous le doigt : la meme regle que la voie definitive. */
    fun sketch(from: Int, l: Line?, end: Boolean, to: V2, line: Int = l?.id ?: 0): List<V2> {
        val a = station(from).pos
        if (a.dist(to) < 4f) return listOf(a, to + V2(.1f, 0f))
        if (hangs(line)) return listOf(a, to)
        val arriving = l?.tracks?.takeIf { it.isNotEmpty() }?.let { if (end) heading(it.last().run { dir(length) }) else heading(it.first().dir(0f) * -1f) } ?: -1
        val pts = shapes(a, to).minBy { q -> heading(q[1] - q[0]).let { bend(arriving, it) + 4f * (taken[from]?.get(it) ?: 0) } }
        return lane(pts, 0f, radius(line)).pts
    }

    private fun rebuild() {
        val shared = HashMap<Pair<Int, Int>, MutableList<Int>>()
        for (l in state.network) if (laid(l.id) && !hangs(l.id)) for (i in 0 until l.segments) {
            val a = l.stops[i]; val b = l.stops[(i + 1) % l.stops.size]
            shared.getOrPut(min(a, b) to max(a, b)) { mutableListOf() } += l.id
        }
        // Direction deja prise a chaque arret : deux lignes evitent de partir l'une sur l'autre.
        val ports = HashMap<Int, IntArray>()
        fun port(s: Int) = ports.getOrPut(s) { IntArray(8) }
        val chosen = HashMap<Pair<Int, Int>, List<V2>>()
        val beds = ArrayList<Pair<List<V2>, Boolean>>()
        for (l in state.network) {
            val n = l.stops.size
            if (l.mode == Mode.AVION) {
                l.tracks = (0 until l.segments).map { flight(station(l.stops[it]).pos, station(l.stops[(it + 1) % n]).pos) }
                l.bridges = l.tracks.map { false }; l.wet = emptyList()
                continue
            }
            if (l.mode == Mode.CABLE) {
                l.tracks = (0 until l.segments).map { Track(listOf(station(l.stops[it]).pos, station(l.stops[it + 1]).pos)) }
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
                val road = hauls(l.id)
                val pts = known ?: (shapes(a, b) + if (state.port) detours(a, b) else emptyList()).withIndex().minBy { (_, q) ->
                    val out = heading(q[1] - q[0]); val back = heading(q[q.size - 2] - q.last())
                    bend(arriving, out) + 4f * port(from)[out] + 4f * port(to)[back] +
                        // La droite de la station est reservee aux voyageurs qui attendent.
                        (if (out == 0) 1.3f else 0f) + (if (back == 0) 1.3f else 0f) + (if (state.port) (if (out == 4) 1.3f else 0f) + (if (back == 4) 1.3f else 0f) else 0f) +
                        .7f * (q.size - 2) + beds.sumOf { (o, r) -> (rubs(q, o, if (r != road) 22f else if (road) 24f else 10f) * if (r != road) .09f else .02f).toDouble() }.toFloat()
                }.value
                if (known == null) {
                    chosen[key] = if (from < to) pts else pts.reversed()
                    beds += pts to road
                    port(from)[heading(pts[1] - pts[0])]++
                    port(to)[heading(pts[pts.size - 2] - pts.last())]++
                }
                arriving = heading(pts.last() - pts[pts.size - 2])
                val ids = shared.getValue(key)
                val off = (if (from < to) 1f else -1f) * (ids.takeWhile { it != l.id }.sumOf(::width) + width(l.id) / 2 - ids.sumOf(::width) / 2).toFloat()
                lane(pts, off, radius(l.id))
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
            l.grips = if (l.loop || !laid(l.id) || hangs(l.id) || l.tracks.isEmpty()) emptyList() else listOf(false, true).map { end ->
                val s = if (end) l.stops.last() else l.stops.first()
                val out = if (end) l.tracks.last().let { heading(it.dir(it.length)) } else heading(l.tracks.first().dir(0f) * -1f)
                val free = port(s)
                // Au plus pres du prolongement naturel, hors des voies et de la file d'attente (a droite).
                val d = (0 until 8).minBy { k ->
                    val turn = ((k - out + 8) % 8).let { min(it, 8 - it) }
                    turn + 10f * free[k] + (if (k == 0) 6f else if (k == 7) 3f else if (k == 4 && state.port) 6f else 0f)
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
    fun wagonsFree() = state.wagons - state.fleet.filter { it.line < AIR }.sumOf { it.wagons - it.base }
    fun cranesFree() = state.cranes - state.stations.sumOf { it.cranes - 1 }
    fun addCrane(s: Station): Boolean {
        if (cranesFree() <= 0 || s.cranes > 1 || s.kind != Place.QUAI) return false
        s.cranes = 2
        return true
    }
    fun airFree() = state.airports - state.stations.count { it.air }
    fun metroFree(): Int? = (TRAMS until TRAMS + state.metros).firstOrNull { line(it) == null }
    fun owned(line: Int) = line < state.lines || line in TRAMS until TRAMS + state.metros || line in BULLET until BULLET + state.bullets || line in BULLET + 1..BULLET + state.cables || line in TRUCKS until TRUCKS + state.routes
    /** Lignes a tracer que l'on possede, dans l'ordre de la legende. */
    fun palette() = ((0 until AIR) + (BULLET until TRUCKS + ROUTES)).filter { owned(it) }
    fun specialFree(): Int? = (BULLET until TRUCKS + ROUTES).firstOrNull { owned(it) && line(it) == null }
    /** Deux stations peuvent-elles se suivre sur cette ligne ? Le shinkansen veut de l'elan, le cable a une portee. */
    fun fits(line: Int, a: Int, b: Int): Boolean {
        val d = station(a).pos.dist(station(b).pos)
        return if (line == BULLET) d >= BULLET_MIN else !hangs(line) || d <= CABLE_MAX
    }
    private fun apart(line: Int, a: Int, b: Int): Boolean {
        if (fits(line, a, b)) return true
        refuse(if (line == BULLET) "Shinkansen : gares trop proches" else "Téléphérique : trop loin")
        return false
    }
    /** Ligne qui s'ouvrira au prochain trace : la couleur choisie, sinon un tram, sinon un metro. */
    fun nextLine(want: Int): Int? = want.takeIf { it >= 0 && owned(it) && line(it) == null } ?: lineFree() ?: metroFree() ?: specialFree()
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
        if (!apart(id, a, b)) return null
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
        if (l.mode == Mode.METRO) launch(l, a, 1)
        // Une motrice a chaque bout : rame indeformable de trois voitures.
        else if (l.mode == Mode.SHINKANSEN) launch(l, a, 1).locos = 2
        // Deux cabines de chaque cote, la seconde part a mi-parcours.
        else if (l.mode == Mode.CABLE) for (k in 0..3) launch(l, if (k % 2 == 0) a else b, 0).timer = (k / 2) * l.tracks[0].length / l.mode.speed / 2
        // Trois camions, repartis sur la route.
        else if (l.mode == Mode.CAMION) for (k in 0..2) launch(l, if (k % 2 == 0) a else b, 0).timer = k * .9f
        else if (tramsFree() > 0) addTram(id, a)
        events += Event.Linked(id, 2)
        return l
    }

    private fun full(l: Line): Boolean {
        val most = when (l.mode) { Mode.METRO -> METRO_STOPS; Mode.SHINKANSEN -> BULLET_STOPS; Mode.CABLE -> 2; Mode.CAMION -> 4; else -> return false }
        if (l.stops.size < most) return false
        refuse(when (l.mode) { Mode.METRO -> "Six stations au plus pour le métro"; Mode.SHINKANSEN -> "Shinkansen : quatre gares au plus"; Mode.CAMION -> "Camion : quatre arrêts au plus"; else -> "Téléphérique : deux stations" })
        return true
    }

    /** Prolonge une extremite ; rejoindre l'autre bout ferme la boucle. */
    fun extend(l: Line, end: Boolean, s: Int): Boolean {
        if (l.loop || !apart(l.id, if (end) l.stops.last() else l.stops.first(), s)) return false
        val other = if (end) l.stops.first() else l.stops.last()
        val ok = if (s == other && l.stops.size >= 3) edit(l, l.stops, true)
        else if (s in l.stops || full(l)) false
        else edit(l, if (end) l.stops + s else listOf(s) + l.stops, false)
        if (ok) events += Event.Linked(l.id, l.stops.size, l.loop)
        return ok
    }

    fun insert(l: Line, seg: Int, s: Int): Boolean {
        if (s in l.stops || full(l) || !apart(l.id, l.stops[seg], s) || !apart(l.id, s, l.stops[(seg + 1) % l.stops.size])) return false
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
        closest(t).let { s -> s.waiting += t.riders.filter { it != s.kind } }
        t.riders.clear()
        state.fleet -= t
    }

    /** Station la plus proche d'une rame : la, ou l'un des deux bouts du troncon. */
    fun closest(t: Tram) = station(if (t.stopped || t.path.let { it != null && t.s < it.length / 2 }) t.from else t.to)

    fun addTram(lineId: Int, near: Int? = null): Tram? {
        val l = line(lineId)?.takeIf { it.mode == Mode.TRAM } ?: return null
        if (tramsFree() <= 0) { refuse("Aucun tram en réserve"); return null }
        return launch(l, near?.takeIf { it in l.stops } ?: l.stops.first(), 0)
    }

    private fun launch(l: Line, at: Int, wagons: Int): Tram {
        val t = Tram(state.nextId++, l.id, at, at, if (state.fleet.count { it.line == l.id } % 2 == 0) 1 else -1, wagons, cargo = if (l.mode == Mode.CAMION) Tram.TRUCK else 0)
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
        if (t.wagons <= t.base || t.line >= AIR) return false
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
        const val DAY = 90f
        const val PATIENCE = 42f
        /** Voyageurs par seconde et par place quand la pression vaut 1 : vitesse commerciale, deux arrets et demi par voyage. */
        const val FLOW = .047f
        /** Pression au premier matin, premiere et derniere ville. */
        const val RAIL_EASY = .46f
        const val RAIL_HARD = .66f
        const val ROAD_EASY = .28f
        const val ROAD_HARD = .46f
        /** Aller-retour d'une voiture sur une route directe, arret compris. */
        const val ROUND_TRIP = 10f
        /** Jeu de canaux : pression au premier matin, aller-retour d'une peniche. */
        const val CANAL_EASY = .44f
        const val CANAL_HARD = .5f
        const val VOYAGE = 14f
        const val DETOUR = 1.45f
        const val MAX_STATIONS = 30
        /** Port : usines et quais au plus, part des exports, part de la demande qui vient de la mer, jour des gros navires. */
        const val MAX_YARDS = 20
        const val EXPORT = .6f
        const val IMPORT = .45f
        const val BIG_SHIPS = 5
        const val PORT_EASY = .48f
        const val PORT_HARD = .76f
        /** Duree d'un conteneur au bout de la grue. */
        const val LIFT = Conductor.GRID * 4
        fun of(game: Game, city: String, seed: Long, layout: Long = seed, free: Boolean = false) = Sim(city, seed, layout, free, game == Game.ROAD, canal = game == Game.PORT)
        const val ACCEL = 110f
        const val CAR_GAP = 41f
        const val METRO_STOPS = 6
        const val BULLET_STOPS = 4
        const val BULLET_MIN = 280f
        const val CABLE_MAX = 420f
        /** Voyageurs transportes pour ouvrir l'aeroport, et distance minimale entre deux aeroports. */
        const val AIRPORT_AT = 240
        const val PLANE_EVERY = 150
        const val AIR_GAP = 420f
        const val HIGHWAY_MIN = 150f
        const val HANDLE = 44f
        /** Rayon de tous les virages du plan. */
        const val RADIUS = 38f
        const val LANE = 13f
        const val GRID = Cell.SIZE
        /** Voitures par maison ; demandes qu'un batiment supporte. */
        const val CARS = 2
        /** Maisons par batiment dans un quartier normal. */
        const val QUARTER = 6f
        const val SHOP_ROOM = 8
        const val MAX_SHOPS = 8
        const val MAX_HOUSES = 34
        /** Teintes des quartiers, dans la palette des lignes. */
        val TOWN = intArrayOf(0, 1, 2, 4, 5)
        /** Troncons de route par renfort, puis chaque soir. */
        const val ROADS_START = 26
        const val ROADS = 20
        const val ROADS_DAILY = 14
        /** Troncons de canal : l'eau deja la ne coute rien, il en faut moins que de routes. */
        const val CANALS_START = 24
        const val CANALS = 14
        const val CANALS_DAILY = 10
        private val TURN = floatArrayOf(0f, 1f, 2.6f, 7f, 10f)
        const val CHANGE = 1.6f
        const val INF = 1e6f
    }
}
