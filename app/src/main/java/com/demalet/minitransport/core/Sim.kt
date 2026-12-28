package com.demalet.minitransport.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.*
import kotlin.random.Random

/** Moteur du jeu, sans Android : avance par pas fixes et se teste sur ordinateur. */
class Sim(val state: GameState, /** Terrain deja calcule pour la meme ville. */ given: Terrain? = null) {
    val city = city(state.city)
    /** 0 pour la premiere ville, 1 pour la derniere : la seule mesure de sa difficulte. */
    val rank: Float = rank(state.city)
    /** La marche est haute entre la premiere ville et la deuxieme, puis la pente s'adoucit. */
    private val hard = rank.pow(.6f)
    val peaks = if (state.crests) PEAKS[state.city] ?: 0 else if (state.road && state.peaks) PEAKS_6[state.city] ?: 0 else 0
    /** Moyen de transport propre a la ville ; les parties d'avant la 7.0 gardent tous ceux qu'elles ont. */
    /** Rome est passee du metro aux tuk-tuks en 11.16 : une partie qui a deja son metro le garde. */
    val special = if (state.road) null else SPECIAL[state.city]?.let { if (it == Gift.TUKTUK && state.metros > 0) Gift.METRO else it }
    val land = given ?: city.terrain(state.layout, if (state.road && !state.peaks && rank > .1f) 1 + (rank * 2.4f).toInt() else 0, peaks)
    val events = ArrayList<Event>()
    private var cost: Map<Int, FloatArray> = emptyMap()
    // Les jours ont rallonge : une partie reprise garde son heure.
    /** Collines percees par trace deja etudie ; declare avant init, qui reconstruit le reseau. */
    private val seen = HashMap<List<V2>, Int>()
    init { if (state.pace != DAY) { state.time *= DAY / state.pace; state.pace = DAY } }
    // Parties d'avant la 1.8 : routes et bus melaient les deux jeux, le reseau ferre continue sans eux.
    init {
        if (!state.road) state.run {
            roads.clear(); highways.clear(); rounds.clear(); houses.clear(); shops.clear(); cars.clear(); roadStock = 0; highwayStock = 0; roundStock = 0
            if (gifts.any { it.road }) gifts = listOf(Gift.TRAM, Gift.WAGON)
            if (novelty?.road == true) novelty = null
            planes = max(planes, fleet.count { flies(it.line) })
            // Autant de pistes que d'avions, plus une.
            if (airports > 0) airports = max(airports, min(AIRPORTS, planes + 1))
            if (airports > 0) while (nextPlane <= delivered) nextPlane += flightGap(airports)
        }
    }
    // Avant init : la reprise d'une partie s'en sert deja.
    val net = Roads(state.roads, land, state.highways, state.rounds, state.lights).also { it.bends = state.skirts }
    // Avant init : le reseau se reconstruit des la reprise.
    private var blocked: Set<Int> = emptySet()
    /** Ce que les rues de cette ville ont de particulier. */
    val manners = state.habit?.let { h -> TRAITS[state.city]?.takeIf { state.road }?.let { Manners(this, net, it, h) } }
    init { if (state.road && state.city in KEEP_LEFT) net.hand = -1f }
    /** L'exploit de cette ville, son compte, et ou il en est. honored : l'insigne est deja gagne ; on n'en parle plus. */
    val feat: Feat? = if (state.free || state.daily > 0) null else Feat.of(state.game, state.city); val featGoal = if (feat == null) 0 else Feat.goal(state.game, state.city)
    var honored = false
    val featLost get() = !state.feat && state.blot >= Feat.GRACE
    // Une partie d'avant les exploits, deja au-dela du compte : personne n'a vu si elle s'en etait passee.
    init { if (feat != null && !state.feat && state.blot == 0f && state.delivered >= featGoal) state.blot = Feat.GRACE }
    /** Il s'annonce avec la premiere etoile. */
    var featOpen = false; get() = field || state.delivered >= firstStar; private val firstStar = goals(state.game, state.city)[0]
    private fun vow(dt: Float) {
        val f = feat ?: return; if (honored || state.feat || featLost) return
        if (f.broken(this)) { state.blot += dt; if (featLost && featOpen) events += Event.Feat(false) }
        else if (state.delivered >= featGoal) { state.feat = true; events += Event.Feat(true) }
    }
    /** La partie a battre, s'il y en a une, et si c'est deja fait. */
    var rival: Rival? = null; set(v) { field = v?.takeIf { it.total >= 40 && !state.free }; crowned = field != null && state.delivered > field!!.total }
    var crowned = false; private set
    /** Ce que la carte montre en pause : ou ca coince. */
    val strain = Strain(this)
    internal fun dice() = rng
    /** Reseaux d'eau et d'electricite, dans leur jeu seulement. */
    /** Meilleurs trajets deja calcules, oublies a chaque changement de reseau. */
    private val bests = HashMap<Int, Float>()
    private val sea by lazy { Sea(land) }
    private var taken: Map<Int, IntArray> = emptyMap()
    private val rng get() = Random(state.seed++ * 7919 + 17)

    init {
        manners?.plug(); if (on(Twist.BOLIDES)) net.haste = 1.6f
        mapTown()
        rebuild()
        state.fleet.forEach { if (it.home == -2) it.home = if (it.line in TRAMS until AIR) it.line else -1; restorePath(it); spill(it) }
    }

    constructor(cityId: String, seed: Long, layout: Long = seed, free: Boolean = false, road: Boolean = false, daily: Int = 0, twist: Twist? = null, hard: Boolean = false) : this(GameState(cityId, seed, layout, free = free, road = road, peaks = true, crests = true, pace = DAY, daily = daily, twist = twist, hard = hard, habit = if (road && daily == 0 && !free && cityId in TRAITS) Habit() else null)) {
        state.bridges = city.bridges
        if (road) {
            state.roadStock = ROADS_START
            // La premiere ville laisse un pont d'avance.
            if (rank == 0f) state.bridges++
            // La ou les rues grimpent, un tunnel est un raccourci, plus une obligation.
            state.tunnels = if (TRAITS[state.city] == Trait.PENTE && daily == 0 && !free) 1 else peaks
            when (twist) {
                Twist.VIADUCS -> { state.highwayStock = 2; state.roadStock -= 6 }
                Twist.MANEGE -> state.roundStock = 4
                else -> Unit
            }
            if (free) state.run { bridges = 99; roadStock = 900; highwayStock = 12; roundStock = 20; lightStock = 20; tunnels = 99 }
            // Un batiment, deux maisons : la premiere route se devine.
            var n = 0; while (state.shops.isEmpty() && n++ < 40) buildShop(0)
            n = 0; while (state.houses.size < 2 && n++ < 40) buildHouse(0)
            if (on(Twist.PALETTE)) for (k in 1..2) if (buildShop(k) != null) repeat(2) { buildHouse(k) }
            state.nextHouse = 16f
            return
        }
        // Un wagon des le depart : l'attelage s'apprend tout de suite.
        state.wagons = 1
        if (free) state.run { lines = TRAMS; trams = 40; wagons = 60; bridges = 99; hubs = 30; airports = 6; planes = FLIGHTS.size; tunnels = 99 }
        else state.tunnels = if (peaks > 0) peaks + 1 else 0
        if (free) repeat(3) { special?.takeIf(::more)?.let(::give) }
        when (twist) {
            Twist.QUATRE -> { state.lines = 4; state.trams = 4 }
            Twist.GARES -> state.hubs = 1
            Twist.AFFLUENCE -> state.wagons = 3
            else -> Unit
        }
        val c = land.center
        val a0 = rng.nextFloat() * 6.28f
        (listOf(Place.ROND, Place.CARRE, Place.TRIANGLE) + if (on(Twist.MOSAIQUE)) listOf(Place.LOSANGE, Place.entries.filter { it.rare }.random(rng)) else emptyList()).forEachIndexed { i, k ->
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

    private val diary = Chronicle(state)
    /** Derniere page, quand la partie s'arrete. */
    fun sign() = diary.note(true)
    // Le rejeu pose stations, quartiers et lignes sans passer par les gestes.
    internal fun replan() { mapTown() }
    internal fun redraw() { rebuild(); for (t in state.fleet) restorePath(t) }
    internal fun lend(l: Line, at: Int, like: Tram?) { launch(l, at, like?.wagons ?: 0, like?.home ?: -1).let { it.locos = like?.locos ?: 1 } }
    /** Partie libre : ce que le joueur batit de sa main. */
    val mason = Mason(this)
    /** Une station a disparu : les voies se refont, et ces rames repartent de l'endroit ou elles etaient. */
    internal fun mend(lost: List<Pair<Tram, V2>>) { rebuild(); prune(); for ((t, p) in lost) place(t, p) }
    internal fun dwell(color: Int, c: Int) = House(state.nextId++, color, c, state.time).also { h ->
        state.houses += h; mapTown()
        repeat(CARS) { state.cars += Car(state.nextId++, h.id, timer = 1f + it) }
        events += Event.NewHouse(h.id, h.pos.x)
    }
    internal fun trader(b: Shop) = Shop(state.nextId++, b.color, b.cell, b.dir, state.time).also { state.shops += it; mapTown(); events += Event.NewShop(it.id, it.pos.x) }
    fun station(id: Int) = state.stations.first { it.id == id }
    fun line(id: Int) = state.network.firstOrNull { it.id == id }
    val dayPart get() = (state.time % DAY) / DAY

    // ---------------------------------------------------------------- ville
    /** Part de la carte deja ouverte a la construction. */
    fun reveal(): Float = if (state.vast) 1f else (0.50f + 0.5f * (state.time / (DAY * 9f))).coerceAtMost(1f)

    internal fun free(q: V2): Boolean {
        val r = reveal()
        return q.x in 90f..WORLD_W - 90f && q.y in 85f..WORLD_H - 95f && !masked(q - land.center, r) &&
            abs(q.x - land.center.x) < 800f * r && abs(q.y - land.center.y) < 420f * r &&
            !land.water(q, 34f) && !land.hill(q, 34f) && state.stations.none { it.pos.dist(q) < 104f }
    }

    /** Les stations tombent sur une trame : tous les traces restent a 0, 45 ou 90 degres. */
    internal fun snap(q: V2) = V2((q.x / GRID).roundToInt() * GRID, (q.y / GRID).roundToInt() * GRID)

    private fun addStation(kind: Place, q: V2) {
        val s = Station(state.nextId++, kind, q.x, q.y, state.time)
        s.nextSpawn = 3f + rng.nextFloat() * 8f
        state.stations += s
        events += Event.NewStation(s.id)
    }

    // Une partie gardee du temps ou la ville s'arretait a trente stations repart.
    init { if (!state.craft && state.nextStation > 1e6f && state.stations.size in CALM_STATIONS until MAX_STATIONS) state.nextStation = 50f }
    private fun growCity() {
        if (state.stations.size >= MAX_STATIONS) { state.nextStation = 1e9f; return }
        val missing = Place.entries.filter { it.rare && state.stations.none { s -> s.kind == it } }
        val kind = when {
            (state.day >= 3 || on(Twist.MOSAIQUE)) && missing.isNotEmpty() && rng.nextFloat() < (if (on(Twist.MOSAIQUE)) .34f else .24f) -> missing.random(rng)
            state.day >= 1 && state.stations.none { it.kind == Place.LOSANGE } -> Place.LOSANGE
            else -> common()
        }
        // Deux emplacements tires : le plus loin des stations de meme forme, pour que chaque quartier ait de tout.
        val spots = ArrayList<V2>()
        for (i in 0 until 90) {
            val r = reveal()
            val q = snap(V2(land.center.x + (rng.nextFloat() * 2 - 1) * 800f * r, land.center.y + (rng.nextFloat() * 2 - 1) * 420f * r))
            if (free(q)) { spots += q; if (spots.size == 2) break }
        }
        spots.sortedByDescending { q -> state.stations.filter { it.kind == kind }.minOfOrNull { it.pos.dist(q) } ?: 0f }.firstOrNull { settle(kind, it) }
    }
    /** Lignes dont la voie passe sous ce point, avec le troncon. */
    private fun under(q: V2) = state.network.filter { laid(it.id) && !straight(it.id) }.mapNotNull { l -> l.tracks.indices.minByOrNull { l.tracks[it].dist(q) }?.takeIf { l.tracks[it].dist(q) < TOUCH }?.let { l to it } }
    /** Ligne que le joueur tient en main : aucune station ne vient s'y glisser. */
    var gripped = -1
    /**
     * Une station qui nait sur une voie en devient un arret : la ligne s'y arrete aussitot, sans quoi la foule monterait sous des rames
     * qui passent. Faux si une ligne ne peut pas la prendre (plus de pont, shinkansen complet) : la ville pousse alors ailleurs.
     */
    internal fun settle(kind: Place, q: V2): Boolean {
        if (under(q).isEmpty()) { addStation(kind, q); return true }
        val was = state.network.map { Triple(it, it.stops, it.loop) }; val before = bridgesUsed(); val holes = tunnelsUsed(); val s = Station(state.nextId, kind, q.x, q.y, state.time); val joined = LinkedHashSet<Line>()
        state.stations += s
        // Une voie deviee par l'arret nouveau peut a son tour passer dessous.
        var ok = true; var n = 0
        while (ok && n++ < 4) { val on = under(q).filter { (l, _) -> s.id !in l.stops }; if (on.isEmpty()) break
            for ((l, i) in on) { val a = l.stops[i]; val b = l.stops[(i + 1) % l.stops.size]
                if (l.id == gripped || l.stops.size >= most(l) || !fits(l.id, a, s.id) || !fits(l.id, s.id, b)) { ok = false; break }
                l.stops = l.stops.toMutableList().apply { add(i + 1, s.id) }; joined += l }
            rebuild() }
        if (ok) ok = under(q).all { (l, _) -> s.id in l.stops } && lacks(before, holes) == null
        state.stations -= s
        if (!ok) { for ((l, stops, loop) in was) { l.stops = stops; l.loop = loop }; rebuild(); return false }
        addStation(kind, q); rebuild(); prune(); follow()
        for (l in joined) events += Event.Linked(l.id, l.stops.size, l.loop)
        return true
    }
    /** Forme courante la plus en retard sur sa part, avec du hasard : jamais une serie de six ronds pour un seul losange. */
    private fun common(): Place {
        val n = state.stations.count { !it.kind.rare }
        val late = SHARE.map { (k, part) -> k to max(.04f, part * (n + 2) - state.stations.count { it.kind == k }) }
        var r = rng.nextFloat() * late.sumOf { it.second.toDouble() }.toFloat()
        for ((k, w) in late) { r -= w; if (r <= 0) return k }
        return Place.ROND
    }

    private fun destination(from: Station): Place? {
        val kinds = state.stations.map { it.kind }.distinct().filter { it != from.kind }
        if (kinds.isEmpty()) return null
        // Une forme se demande a la mesure du nombre de stations qui l'offrent. Les formes rares, une station chacune, ne prennent jamais
        // ensemble plus d'un voyageur sur six : au-dela, les files de fin de partie ne montrent plus qu'elles.
        val rare = kinds.count { it.rare }
        val plain = kinds.sumOf { k -> if (k.rare) 0.0 else min(1.2f, .45f + .275f * state.stations.count { it.kind == k }).toDouble() }.toFloat()
        fun weight(k: Place) = if (k.rare) min(.4f, plain * .2f / rare) else min(1.2f, .45f + .275f * state.stations.count { it.kind == k })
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
        val a = if (state.road) lerp(ROAD_EASY, ROAD_HARD, hard) else lerp(RAIL_EASY, RAIL_HARD, rank)
        // La fin de partie se tend lentement, surtout dans les premieres villes. La demande suit deja le materiel recu.
        val rail = !state.road
        val climb = if (rail) lerp(.045f, .11f, rank) else lerp(.05f, .14f, hard); val bend = if (rail) lerp(.002f, .005f, rank) else lerp(.003f, .006f, hard)
        return a * ((if (state.road) TRIM else RAILS)[state.city] ?: 1f) * (manners?.let { EASE[state.city] } ?: 1f) * (if (rail && peaks > 0) .94f else 1f) * (if (state.road) min(1f, .84f + .06f * d) else 1f) * (1f + climb * d + bend * d * d)
    }
    /** Regle du defi en cours. */
    fun on(t: Twist) = state.twist == t
    /** Ce que la regle ajoute a la foule. */
    private val crowdFactor = when (state.twist) { Twist.EXPRESS -> 1.75f; Twist.QUATRE -> 1.35f; Twist.GARES -> 1.3f; Twist.AFFLUENCE -> 1.2f; Twist.MOSAIQUE -> .85f; Twist.BOLIDES -> 1.15f; Twist.VIADUCS -> .95f; Twist.PALETTE -> .88f; else -> 1f }
    /** Matin et soir charges, creux entre les deux. */
    private fun rush() = crowdFactor * if (on(Twist.AFFLUENCE)) 1.3f else lerp(.9f, 1.33f, RUSH.maxOf(::swell))
    /** Montee et descente d'une heure chargee, six secondes chacune : la foule enfle, elle ne bondit pas. */
    internal fun swell(r: ClosedFloatingPointRange<Float>) = (min(dayPart - r.start, r.endInclusive - dayPart) / .067f).coerceIn(0f, 1f)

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
    private fun interval(s: Station) = state.stations.sumOf { share(it).toDouble() }.toFloat() / (demand() * share(s))

    /** Demandes par seconde d'un batiment : ce que ses maisons peuvent servir par une route directe, fois la pression. */
    private fun orders(s: Shop): Float {
        // Une maison neuve ne pese qu'une fois reliee, ou au bout d'un moment : la relier rapporte, sa naissance ne punit pas.
        val homes = state.houses.count { it.color == s.color && (net.touches(it.cell) || state.time - it.born > SETTLE) }.coerceAtLeast(1)
        // Une seule entree par batiment : au-dela d'un quartier normal, elle sature avant les voitures.
        val each = homes / state.shops.count { it.color == s.color }.toFloat()
        return pressure() * (if (each > QUARTER) QUARTER + (each - QUARTER) * .3f else each) * CARS / ROUND_TRIP * rush() * (manners?.appetite(s) ?: 1f) * if (state.time - s.born < if (net.touches(s.cell)) 40f else 60f) .6f else 1f
    }


    // ---------------------------------------------------------------- temps
    /** La meme partie, a part : ce qui s'y passe ne touche pas a celle-ci. */
    fun twin() = Sim(Json.decodeFromString<GameState>(Json.encodeToString(state)), land)

    fun step(dt: Float) {
        if (state.phase != Phase.PLAY) return
        ahead = 0f
        state.time += dt; diary.note()
        if (state.time >= (state.day + 1) * DAY) { endDay(); return }
        strain.step(dt); vow(dt)
        
        if (state.road) { if (!state.craft) growTown(dt); manners?.step(dt); if (trade(dt)) traffic(dt); return }
        if (stale()) route()
        if (!state.craft) state.nextStation -= dt
        if (state.nextStation <= 0) {
            state.nextStation = (if (!state.free && state.stations.size >= CALM_STATIONS) (if (state.stations.size >= 36) 75f else 50f) else max(14f, 31f - state.day * 1.2f)) * (.8f + rng.nextFloat() * .4f) * if (state.brisk && state.day == 0) .6f else 1f
            growCity()
        }
        for (s in state.stations) {
            s.nextSpawn -= dt
            if (s.nextSpawn <= 0) {
                s.nextSpawn = interval(s) * (.55f + rng.nextFloat() * .9f)
                if (!state.free || s.waiting.size < 21) destination(s)?.let { s.waiting += it; events += Event.Spawn(s.id, s.x) }
            }
            if (state.free) continue
            val over = s.waiting.size > room(s) + spare(s)
            val was = s.overload
            s.overload = if (over) s.overload + dt / PATIENCE else max(0f, s.overload - dt / (PATIENCE * .6f))
            alert(s.id, was, s.overload, over)
            relief(s.id, was, s.overload, s.x)
            if (s.overload >= 1f) {
                state.phase = Phase.OVER; state.fatal = s.id
                events += Event.Over
                return
            }
        }
        for (t in state.fleet) move(t, dt)
    }

    // ---------------------------------------------------------------- partie expert
    private var kept: Set<Int> = emptySet(); private var tied: Map<Int, Pair<List<Int>, Boolean>> = emptyMap()
    /** Debut d'un geste : tout ce qui est deja trace devient definitif. Le geste en cours, lui, peut encore revenir sur ses pas. */
    fun settle() { if (!state.hard) return; kept = HashSet(state.roads); tied = state.network.associate { it.id to (it.stops to it.loop) } }
    private fun stuck(): Boolean { refuse(LASTING); return true }

    // ---------------------------------------------------------------- routes et voitures
    fun roadsFree() = state.roadStock - state.roads.size
    fun tunnelsFree() = state.tunnels - tunnelsUsed()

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
        if (!Cell.next(a, b) || !Cell.inside(a) || !Cell.inside(b)) return false
        if (net.has(a, b)) return true
        if (a in blocked || b in blocked || crosses(a, b)) return false
        
        val gone = ArrayList<Int>()
        for (c in listOf(a, b)) if (c in net.dead) for (n in doors(c)) {
            // La maison tourne son entree ; un batiment garde la sienne, d'autres en dependent.
            if (state.shops.any { it.cell == c }) { refuse("Une seule entrée par bâtiment", Gift.ROUTE); return false }
            gone += Cell.key(c, n)
        }
        if (gone.any { it in kept }) { stuck(); return false }
        val third = net.around(a).filter { n -> n !in net.dead && Cell.next(n, a) && Cell.next(n, b) && net.has(n, b) && !net.fast(n, a) && !net.fast(n, b) && Cell.key(a, n) !in gone && Cell.key(b, n) !in gone }
        if (third.isNotEmpty()) {
            val n = third.singleOrNull()?.takeIf { a % 64 != b % 64 && a / 64 != b / 64 && net.around(it).size == 2 } ?: return true
            if (Cell.key(a, n) in kept || Cell.key(n, b) in kept) return true
            gone += Cell.key(a, n); gone += Cell.key(n, b)
        }
        if (roadsFree() + gone.size <= 0) { refuse("Plus de rues en réserve"); return false }
        val before = bridgesUsed(); val dug = net.tunnels
        // Une rue au pied d'une autoroute en change la courbe : jamais jusqu'a la faire passer sur une maison.
        val over = state.highways.map(Cell::ends).filter { (x, y) -> (x == a || x == b || y == a || y == b) && !flown(x, y) }
        for (k in gone) Cell.ends(k).let { (x, y) -> net.drop(x, y) }
        net.add(a, b)
        val why = if (bridgesUsed() > state.bridges && bridgesUsed() > before) "Plus de pont en réserve" else if (net.tunnels > state.tunnels && net.tunnels > dug) "Plus de tunnel en réserve"
            else if (idle(a, b)) "Relie ces maisons à un bâtiment" else if (over.any { (x, y) -> flown(x, y) }) "L'autoroute passerait sur une maison" else null
        if (why != null) { net.drop(a, b); restore(gone); refuse(why); return false }
        if (gone.isNotEmpty()) swaps[Cell.key(a, b)] = gone
        return true
    }
    /** Une autoroute en place, telle qu'elle est tracee, passe sur une maison. */
    private fun flown(x: Int, y: Int) = net.walled(x, y, net.fly(x, y))
    /** Route qui ne relie que des maisons : ni batiment au bout, ni bout encore libre. */
    private fun idle(a: Int, b: Int): Boolean {
        val homes = state.houses.mapTo(HashSet()) { it.cell }; val seen = hashSetOf(a, b); val todo = arrayListOf(a, b); var n = 0
        while (todo.isNotEmpty()) {
            val c = todo.removeAt(todo.size - 1)
            if (c in net.dead) { if (c !in homes) return false; n++; continue }
            val near = net.around(c); if (near.size < 2) return false
            for (x in near) if (seen.add(x)) todo += x
        }
        return n > 1
    }
    private fun restore(l: List<Int>) { for (k in l) Cell.ends(k).let { (x, y) -> if (!net.has(x, y)) net.add(x, y) } }
    /** Revient sur un troncon qu'on vient de poser : ce qu'il remplacait reapparait. */
    fun undoRoad(a: Int, b: Int) { val old = swaps[Cell.key(a, b)]; cutRoad(a, b); if (!net.has(a, b)) old?.let(::restore); tidy() }
    fun dropRoad(a: Int, b: Int) { cutRoad(a, b); tidy() }
    private fun cutRoad(a: Int, b: Int) {
        if (!net.has(a, b)) return
        if (Cell.key(a, b) in kept && stuck()) return
        val before = bridgesUsed(); val dug = net.tunnels
        net.drop(a, b); swaps.remove(Cell.key(a, b))
        // Couper un ouvrage en deux en demanderait un de plus : il s'en va tout entier.
        if (bridgesUsed() > state.bridges && bridgesUsed() > before || net.tunnels > state.tunnels && net.tunnels > dug) {
            net.add(a, b); val whole = net.work(Cell.key(a, b))
            if (whole.any { it in kept }) { stuck(); return }
            for (k in whole) Cell.ends(k).let { (x, y) -> net.drop(x, y); swaps.remove(k) } }
    }
    /** Trace la route la moins chere entre deux carreaux : l'existant est presque gratuit, eau et collines tres cheres. */
    fun link(from: Int, to: Int, reuse: Float = .1f): Boolean = way(listOf(from), to, reuse)?.let(::pave) ?: false
    /** Le chemin le moins cher depuis l'un de ces carreaux, et de quoi le tracer ; nul si la reserve n'y suffit pas. */
    fun way(from: List<Int>, to: Int, reuse: Float = .1f): List<Int>? {
        val d = HashMap<Int, Float>(); val up = HashMap<Int, Int>()
        val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second }); for (c in from) if (c !in blocked) { d[c] = 0f; q += c to 0f }
        while (q.isNotEmpty()) {
            val (c, l) = q.poll()!!
            if (c == to) break
            if (l > d.getValue(c) || c !in from && c in net.dead) continue
            for (y in -1..1) for (x in -1..1) {
                val n = c + y * 64 + x
                if (n == c || !Cell.inside(n) || !Cell.next(c, n) || n in blocked) continue
                if (!net.has(c, n) && (crosses(c, n) || c in net.dead && doors(c).isNotEmpty() || n in net.dead && doors(n).isNotEmpty())) continue
                val m = l + if (net.has(c, n)) reuse else (if (x != 0 && y != 0) 1.2f else 1f) + (if (land.water(Cell.pos(n), 4f) || land.hill(Cell.pos(n))) (if (manners?.climbs == true && !land.water(Cell.pos(n), 4f)) 2f else 6f) else 0f)
                if (m < (d[n] ?: 1e9f)) { d[n] = m; up[n] = c; q += n to m }
            }
        }
        if (to !in d) return null
        val way = generateSequence(to) { up[it] }.toList().reversed()
        return way.takeIf { way.zipWithNext().count { (x, y) -> !net.has(x, y) } <= roadsFree() }
    }
    fun pave(way: List<Int>) = way.zipWithNext().all { (x, y) -> addRoad(x, y) }
    // ---------------------------------------------------------------- autoroutes et ronds-points
    /** Les rues telles qu'elles etaient avant un coup de gomme. */
    class Wipe(val roads: List<Int>, val highways: List<Int>, val rounds: List<Int>, val lights: List<Int>)
    fun mapped() = Wipe(state.roads.toList(), state.highways.toList(), state.rounds.toList(), state.lights.toList())
    fun lacks(w: Wipe) = w.roads.any { it !in state.roads } || w.highways.any { it !in state.highways } || w.rounds.any { it !in state.rounds } || w.lights.any { it !in state.lights }
    /** Repose ce qui manque, sauf ce qu'une maison nouvelle ou la reserve empeche ; vrai si tout est revenu. */
    fun repave(w: Wipe): Boolean {
        // Un ouvrage efface a moitie se referme depuis sa rive : on repasse tant qu'une rue revient.
        do { val had = state.roads.size; for (k in w.roads) if (k !in state.roads) { val (a, b) = Cell.ends(k)
            if (a in blocked || b in blocked || crosses(a, b) || roadsFree() <= 0 || listOf(a, b).any { it in net.dead && doors(it).isNotEmpty() } || net.around(a).any { n -> n !in net.dead && Cell.next(n, b) && net.has(n, b) && !net.fast(n, a) && !net.fast(n, b) }) continue
            val before = bridgesUsed(); val dug = net.tunnels; net.add(a, b)
            if (bridgesUsed() > state.bridges && bridgesUsed() > before || net.tunnels > state.tunnels && net.tunnels > dug) net.drop(a, b) } } while (state.roads.size > had)
        for (k in w.highways) if (k !in state.highways && highwaysFree() > 0) { val (a, b) = Cell.ends(k); if (ramp(a) && ramp(b) && !net.walled(a, b)) net.addFast(a, b) }
        for (c in w.rounds) if (c !in state.rounds && c !in state.lights && roundsFree() > 0 && net.meets(c)) state.rounds += c
        for (c in w.lights) if (c !in state.lights && c !in state.rounds && lightsFree() > 0 && net.meets(c)) state.lights += c
        tidy(); return !lacks(w)
    }
    fun highwaysFree() = state.highwayStock - state.highways.size
    fun roundsFree() = state.roundStock - state.rounds.size
    /** Entre deux carreaux quelconques, tout droit, par-dessus l'eau et le reste. */
    fun addHighway(from: Int, to: Int, back: Boolean = false): Boolean {
        if (from == to) return false; if (net.fast(from, to)) { refuse("Cette autoroute existe déjà"); return false }
        if (highwaysFree() > 0 && Cell.pos(from).dist(Cell.pos(to)) >= HIGHWAY_MIN) { val had = state.roads.toHashSet(); val a = foot(from, to); val b = foot(to, from)
            // Refusee, elle n'emporte pas les bouts de rue poses pour elle. Sans tidy() : l'autoroute qu'on deplacait n'est pas encore reposee.
            if (a != from || b != to) return (a != null && b != null && addHighway(a, b)).also { ok -> if (!ok) for (k in state.roads.filter { it !in had }) Cell.ends(k).let { (x, y) -> val old = swaps[k]; cutRoad(x, y); if (!net.has(x, y)) old?.let(::restore) } } }
        val a = from; val b = to
        if (highwaysFree() <= 0) { refuse("Plus d'autoroute en réserve"); return false }
        if (!ramp(a) || !ramp(b)) { refuse("Autoroute : pas de place ici"); return false }
        if (Cell.pos(a).dist(Cell.pos(b)) < HIGHWAY_MIN) { refuse("Autoroute trop courte"); return false }
        if (!back && net.walled(a, b)) { refuse("Autoroute : une maison barre le passage"); return false }
        // Posee au pied d'une autre, elle en change la courbe : jamais jusqu'a la faire passer sur une maison.
        val near = if (back) emptyList() else state.highways.map(Cell::ends).filter { (x, y) -> (x == a || x == b || y == a || y == b) && !flown(x, y) }
        net.addFast(a, b)
        if (near.any { (x, y) -> flown(x, y) }) { net.dropFast(Cell.key(a, b)); refuse("L'autoroute voisine passerait sur une maison"); return false }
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
    /** clean : faux quand elle va etre reposee aussitot ; le rond-point ou le feu de son autre bout doit l'attendre, puis tidy() passe. */
    fun dropHighway(k: Int, clean: Boolean = true) { if (!state.hard || !stuck()) { net.dropFast(k); if (clean) tidy() } }
    fun lightsFree() = state.lightStock - state.lights.size
    fun addLight(c: Int): Boolean {
        if (c in state.lights || c in state.rounds) return false
        if (lightsFree() <= 0 || !net.meets(c)) { refuse("Un feu se pose sur un carrefour"); return false }
        state.lights += c
        return true
    }
    fun addRound(c: Int): Boolean {
        if (c in state.rounds || c in state.lights) return false
        if (roundsFree() > 0 && net.meets(c) && tight(c)) { refuse("Un rond-point n'a pas la place ici"); return false }
        if (roundsFree() <= 0 || !roomy(c)) { refuse("Un rond-point se pose sur un carrefour"); return false }
        state.rounds += c
        return true
    }

    // ---------------------------------------------------------------- quartiers
    fun house(id: Int) = state.houses.firstOrNull { it.id == id }
    fun shop(id: Int) = state.shops.firstOrNull { it.id == id }
    /** Carrefour ou un rond-point tient : ni contre un autre, ni contre le flanc d'un parking. */
    fun roomy(c: Int) = net.meets(c) && !tight(c)
    private fun tight(c: Int) = (-1..1).any { y -> (-1..1).any { x -> (x != 0 || y != 0) && c + y * 64 + x in state.rounds } } || Cell.pos(c).let { p -> state.shops.any { val d = p - it.pos; d.len < 41f && abs(d.x * it.way.x + d.y * it.way.y) < 1f } }
    /** Un rond-point ou un feu repris sur la carte et mal lache revient a son carrefour. */
    fun putBack(k: Gift, c: Int): Boolean {
        if (!net.meets(c) || c in state.rounds || c in state.lights) return false
        if (k == Gift.ROND && roundsFree() > 0) state.rounds += c else if (k == Gift.FEU && lightsFree() > 0) state.lights += c else return false
        return true
    }
    fun shut(c: Int) = c in blocked
    private fun mapTown() {
        blocked = state.shops.flatMapTo(HashSet()) { it.covers }
        net.homes = state.houses.mapTo(HashSet()) { it.cell }
        net.bodies = state.shops.map { it.body }
        net.dead = (state.houses.map { it.cell } + state.shops.map { it.cell }).toHashSet()
    }
    /** Endroit ou la partie s'est perdue. */
    fun fatalPos(): V2? = spot(state.fatal)
    /** Station, batiment ou maison de ce numero. */
    fun spot(id: Int): V2? = state.stations.firstOrNull { it.id == id }?.pos ?: shop(id)?.body ?: house(id)?.pos
    /** Alerte la plus forte, stations et batiments confondus. */
    fun danger() = maxOf(state.stations.maxOfOrNull { it.overload } ?: 0f, state.shops.maxOfOrNull { it.overload } ?: 0f)

    private fun open(q: V2, margin: Float, up: Boolean = false) = ground(q, margin, reveal(), up)
    private fun ground(q: V2, margin: Float, r: Float, /** Une colline convient aussi. */ up: Boolean = false): Boolean {
        return q.x in 60f..WORLD_W - 60f && q.y in 70f..WORLD_H - 80f && !masked(q - land.center, r) &&
            abs(q.x - land.center.x) < 780f * r && abs(q.y - land.center.y) < 420f * r && !land.water(q, margin) && (up || !land.hill(q, margin))
    }
    /** Au-dela de la carte ou la ville peut s'etendre. */
    internal fun off(q: V2) = (q - land.center).let { abs(it.x) > 780f || abs(it.y) > 420f || masked(it, 1f) }
    internal fun vacant(c: Int) = vacant(c, false)
    private fun vacant(c: Int, up: Boolean): Boolean {
        val q = Cell.pos(c)
        return open(q, 22f, up) && c !in blocked && !net.touches(c) && c !in net.dead && !net.under(q, 40f)
    }
    private fun crossed(a: V2, b: V2) = (1..11).any { (a + (b - a) * (it / 12f)).let { q -> land.water(q) || land.hill(q) } }

    /** Maisons et lieux dont l'entree donne encore sur le dehors, le plus grand espace d'un seul tenant, si une maison ou un lieu de plus naissait ici. */
    private fun airy(home: Int = -1, more: Shop? = null): Int {
        val zone = IntArray(64 * 23); val all = if (more != null) state.shops + more else state.shops; val homes = state.houses.map { it.cell } + listOf(home).filter { it >= 0 }
        for (c in zone.indices) if (!Cell.inside(c) || c in blocked) zone[c] = -1
        for (c in homes) zone[c] = -1
        for (b in all) { for (c in b.covers) if (c in zone.indices) zone[c] = -1; zone[b.cell] = -1 }
        var n = 0; var best = 0; var most = 0; val todo = IntArray(zone.size)
        for (from in zone.indices) if (zone[from] == 0) {
            n++; var i = 0; var k = 0; todo[k++] = from; zone[from] = n
            while (i < k) { val c = todo[i++]; for (y in -1..1) for (x in -1..1) { val e = c + y * 64 + x; if (e in zone.indices && zone[e] == 0) { zone[e] = n; todo[k++] = e } } }
            if (k > most) { most = k; best = n }
        }
        fun out(c: Int, wide: Boolean) = (-1..1).any { y -> (-1..1).any { x -> (wide || x == 0 || y == 0) && zone.getOrElse(c + y * 64 + x) { -1 } == best } }
        return homes.count { out(it, true) } + all.count { out(it.cell, true) }
    }

    /** Entre deux points, une eau ou une colline que la reserve ne permet plus de passer. */
    private fun barred(a: V2, b: V2, wet: Boolean, steep: Boolean) = (1..11).any { (a + (b - a) * (it / 12f)).let { q -> wet && land.water(q) || steep && land.hill(q) } }
    private fun buildShop(color: Int): Shop? {
        val kin = state.houses.filter { it.color == color }; val wet = bridgesFree() <= 0; val steep = tunnelsFree() <= 0
        val before = airy()
        val r = reveal()
        var best: Shop? = null; var top = -1e9f
        // Dans une ville serree, les batiments se rapprochent plutot que de ne plus venir.
        for (gapMin in listOf(180f, 116f)) if (best == null) repeat(140) {
            val c = Cell.of(V2(land.center.x + (rng.nextFloat() * 2 - 1) * 700f * r, land.center.y + (rng.nextFloat() * 2 - 1) * 380f * r))
            if (!vacant(c)) return@repeat
            val s = Shop(0, color, c, rng.nextInt(4), state.time)
            if (s.covers.any { !vacant(it) } || state.shops.any { it.body.dist(s.body) < gapMin }) return@repeat
            // Loin des autres batiments, avec de la place devant l'entree.
            val gap = state.shops.minOfOrNull { it.body.dist(s.body) } ?: 400f
            // Aucune maison de sa couleur a portee sans un pont ou un tunnel qui manque : ailleurs de preference.
            val far = kin.isNotEmpty() && (wet || steep) && kin.all { barred(it.pos, s.pos, wet, steep) }
            val score = (if (far) -400f else 0f) + min(gap, 420f) + (if (vacant(Cell.of(s.pos - s.way * Cell.SIZE))) 200f else 0f) + rng.nextFloat() * 120f
            // Rien ne nait qui murerait un voisin, ni soi-meme.
            if (score > top && airy(more = s) > before) { top = score; best = s }
        }
        return best?.let(::trader)
    }
    private fun buildHouse(color: Int): House? {
        val shops = state.shops.filter { it.color == color }.ifEmpty { return null }
        val kin = state.houses.filter { it.color == color }; val before = airy()
        var best = -1; var top = -1e9f
        // Ponts levants : la ville pousse sur les deux rives, sinon personne ne les prendrait. En pente, elle monte sur les collines.
        val apart = manners?.kind?.takeIf { state.houses.size % 3 == 2 }; val across = lerp(420f, 120f, rank)
        val steep = apart == Trait.PENTE && manners?.climbs == true
        fun over(a: V2, b: V2) = (1..11).any { (a + (b - a) * (it / 12f)).let { q -> if (apart == Trait.LEVIS) land.water(q) else steep && land.hill(q) } }
        // Reserve vide : une maison ne nait pas de l'autre cote de l'eau ou d'une colline, sauf si une rue y mene deja.
        val wet = bridgesFree() <= 0; val high = tunnelsFree() <= 0; val roots = if (apart == null && (wet || high)) shops.map { it.pos } + kin.map { it.pos } else emptyList()
        fun stranded(q: V2) = roots.isNotEmpty() && roots.all { barred(it, q, wet, high) } && net.nodes.minByOrNull { Cell.pos(it).dist(q) }?.let { barred(Cell.pos(it), q, wet, high) } != false
        repeat(120) {
            // Souvent pres d'une maison de la meme couleur : un quartier se forme.
            val near = if (kin.isNotEmpty() && rng.nextFloat() < .7f) kin.random(rng).pos else null
            val a = rng.nextFloat() * 6.28f; val shop = shops.random(rng)
            val c = Cell.of((near ?: shop.pos) + V2(cos(a), sin(a)) * if (near != null) 40f + rng.nextFloat() * 50f else 150f + rng.nextFloat() * 260f)
            if (!vacant(c, steep)) return@repeat
            val q = Cell.pos(c)
            val score = -abs(q.dist(shop.pos) - 230f) - (if (apart != null && over(q, shop.pos)) -260f else if (crossed(q, shop.pos)) across else 0f) - (if (stranded(q)) 400f else 0f) + rng.nextFloat() * 90f
            if (score > top && airy(c) > before) { top = score; best = c }
        }
        if (best < 0) return null
        return dwell(color, best)
    }

    /** Un garage de taxis : pres des rues deja tracees, au milieu des quartiers. */
    internal fun garage() {
        val before = airy(); val o = state.shops.map { it.pos }.let { l -> V2(l.map { it.x }.average().toFloat(), l.map { it.y }.average().toFloat()) }; val used = state.houses.filter { it.color == CAB }
        var best = -1; var top = -1e9f
        repeat(160) {
            val a = rng.nextFloat() * 6.28f; val c = Cell.of(o + V2(cos(a), sin(a)) * (rng.nextFloat() * 420f)); if (!vacant(c)) return@repeat; val q = Cell.pos(c)
            val road = net.nodes.filter { it !in net.dead }.minOfOrNull { Cell.pos(it).dist(q) } ?: 0f
            val score = -abs(road - 90f) - q.dist(o) * .25f + (used.minOfOrNull { min(it.pos.dist(q), 400f) } ?: 0f) - (if (crossed(q, o)) 60f else 0f) + rng.nextFloat() * 60f
            if (score > top && airy(c) > before) { top = score; best = c }
        }
        if (best < 0) return
        House(state.nextId++, CAB, best, state.time).let { h -> state.houses += h; mapTown(); repeat(CABS) { state.cars += Car(state.nextId++, h.id, timer = 1f + it) }; events += Event.NewHouse(h.id, h.pos.x) }
    }

    private fun growTown(dt: Float) {
        state.nextHouse -= dt
        if (state.nextHouse > 0) return
        val age = state.day - (state.shops.minOfOrNull { (it.born / DAY).toInt() } ?: state.day)
        val kinds = state.shops.map { it.color }.distinct()
        state.nextHouse = (if (!state.free && state.houses.size >= CALM_HOUSES) lerp(22f, 45f, ((state.houses.size - CALM_HOUSES) / 12f).coerceIn(0f, 1f)) else max(9f, 18f - age * .8f)) * (.8f + rng.nextFloat() * .4f) * if (state.brisk && state.day == 0) .6f else 1f
        // Une couleur de plus tous les jours et demi, puis un second batiment pour les anciennes.
        fun crowd(k: Int) = state.houses.count { it.color == k } / state.shops.count { it.color == k }.toFloat()
        val full = kinds.isNotEmpty() && kinds.all { crowd(it) >= QUARTER }
        if (state.shops.isEmpty() || on(Twist.PALETTE) && kinds.size < TOWN.size || state.shops.size < mostShops && (full || state.shops.size < 1 + age * 2 / 3 && rng.nextFloat() < .5f)) {
            val color = (0 until TOWN.size).filter { it !in kinds }.minOrNull() ?: kinds.maxBy(::crowd)
            if (buildShop(color) != null) { repeat(if (color in kinds) 1 else 2) { buildHouse(color) }; return }
        }
        // Pleine, la ville loge encore la couleur qui n'a aucune maison.
        if (state.houses.size >= mostHouses && kinds.all { k -> state.houses.any { it.color == k } }) return
        // La couleur la moins bien servie d'abord.
        kinds.minByOrNull { k -> crowd(k) + rng.nextFloat() }?.let(::buildHouse)
    }

    /** Pire moment de chaque lieu depuis son dernier calme, et jour ou son sauvetage a ete salue. */
    private val worst = HashMap<Int, Float>(); private val saved = HashMap<Int, Int>()
    /** Derniere heure de debordement de chaque lieu ; ceux dont le danger a deja ete dit. */
    private val tense = HashMap<Int, Float>()
    private val dire = HashSet<Int>()
    /** Un lieu qui oscille autour de sa limite n'alerte qu'une fois, jusqu'a dix secondes de calme. */
    private fun alert(id: Int, was: Float, now: Float, over: Boolean) {
        if (over && was < .02f && now >= .02f && state.time - (tense[id] ?: -99f) > 10f) events += Event.Alarm(id)
        if (now >= .02f) tense[id] = state.time
        if (now >= .7f && over) { if (dire.add(id)) events += Event.Dire(id) } else if (now < .3f) dire.remove(id)
    }
    private fun relief(id: Int, was: Float, now: Float, x: Float) {
        if (now > .5f) worst[id] = max(now, worst[id] ?: 0f)
        if (now <= 0f && was > 0f && worst.remove(id) != null && saved.put(id, state.day) != state.day) events += Event.Saved(id, x)
    }
    private fun trade(dt: Float): Boolean {
        for (s in state.shops) {
            s.next -= dt
            // Tant que personne de sa couleur n'habite la ville, il ne demande rien et repasse voir.
            if (s.next <= 0 && state.houses.none { it.color == s.color }) s.next = 2f
            else if (s.next <= 0) {
                s.next = (.6f + rng.nextFloat() * .8f) / orders(s)
                if (!state.free || s.pins < 12) { s.pins++; events += Event.Pin(s.id, s.body.x) }
            }
            val over = s.pins > SHOP_ROOM && !state.free
            val was = s.overload
            s.overload = if (over) s.overload + dt / PATIENCE else max(0f, s.overload - dt / (PATIENCE * .5f))
            alert(s.id, was, s.overload, over)
            relief(s.id, was, s.overload, s.body.x)
            if (s.overload >= 1f) { state.phase = Phase.OVER; state.fatal = s.id; events += Event.Over; return false }
        }
        return true
    }

    /** Case de stationnement devant le batiment. */
    private fun bay(s: Shop, c: Car): V2 { if (c.bike) { val n = state.cars.filter { it.bike && it.stopped && it.to == s.id }.indexOf(c).coerceAtLeast(0); return s.pos + s.way.perp() * (if (n % 2 == 0) 27.5f else -27.5f) + s.way * (6f + n / 2 * 7f) }
        if (c.slot < 0) { var used = 0; for (o in state.cars) if (o !== c && !o.bike && o.stopped && o.to == s.id && o.slot >= 0) used = used or (1 shl o.slot); c.slot = (0..29).firstOrNull { used and (1 shl it) == 0 } ?: 0 }
        val n = c.slot; return s.pos + s.way * Shop.BAY + s.way.perp() * ((n % 4 - 1.5f) * 12.4f) }
    /** Une ville sans defaite continue de pousser plus longtemps. */
    val mostHouses get() = if (state.free) 60 else MAX_HOUSES
    val mostShops get() = if (state.free) 14 else MAX_SHOPS
    fun atHome(c: Car) = c.stopped && c.to < 0
    fun carPos(c: Car): Pair<V2, V2> = if (!c.stopped && c.way.size >= 2) net.place(c)
        else (if (c.to >= 0) shop(c.to) else null)?.let { bay(it, c) to it.way } ?: ((house(c.home)?.pos ?: V2(0f, 0f)) to V2(1f, 0f))

    private fun send(c: Car, from: Int, to: Int): Boolean {
        val way = net.path(from, to) ?: return false
        c.way = way; c.i = 0; c.s = 0f; c.v = GO; c.stuck = 0f; c.stopped = false; c.slot = -1
        return true
    }
    /** Personne ne part sur un pont qui se leve, juste devant sa porte. */
    private fun walled(from: Int, to: Int): Boolean { val g = net.gate ?: return false; if (net.around(from).none { g.shut(from, it) }) return false; return net.path(from, to)?.let { it.size > 1 && g.shut(it[0], it[1]) } == true }
    internal fun launch(c: Car, from: Int, to: Int) = send(c, from, to)
    /** Une voiture vient de partir par la meme rue : la suivante attend qu'elle ait laisse la place. */
    private fun queued(c: Car, from: Int, to: Int): Car? {
        if (c.bike) return null
        val w = net.path(from, to) ?: return null; if (w.size < 2) return null
        return state.cars.firstOrNull { o -> o !== c && !o.stopped && !o.bike && o.way.size > o.i + 1 && o.way[o.i] == from && o.way[o.i + 1] == w[1] && o.s < START }.also { if (it != null) strain.hold(from, w[1]) }
    }
    private fun rest(c: Car, t: Float) { c.stopped = true; c.to = -1; c.loaded = false; c.timer = t }

    /** Un carrefour defait rend son rond-point ou son feu. */
    fun tidy() { state.rounds.removeAll { !net.meets(it) }; state.lights.removeAll { !net.meets(it) } }
    private var watch = 0f
    private fun traffic(dt: Float) {
        tidy()
        for (c in state.cars) if (c.stopped) {
            c.timer -= dt
            if (c.timer > 0 || c.to < 0) continue
            val s = shop(c.to) ?: run { rest(c, 0f); null } ?: continue
            if (!c.loaded) {
                c.loaded = true; s.pins = max(0, s.pins - 1); c.timer = .45f
                arrived(); if (manners?.double(s) == true) arrived(); events += Event.Picked(s.id, s.body.x, c.id)
            } else { val h = house(c.home); if (h != null && (queued(c, s.cell, h.cell) != null || walled(s.cell, h.cell))) c.timer = .1f else if (h == null || !send(c, s.cell, h.cell)) rest(c, 1f) else c.to = -1 }
        }
        // Chaque demande sans voiture appelle la plus proche de sa couleur.
        watch -= dt
        if (watch <= 0f) {
            watch = .3f
            val free = state.cars.filter { atHome(it) && it.timer <= 0f }
            // Un taxi sert toutes les couleurs, mais laisse d'abord partir les voitures du quartier.
            fun far(c: Car, s: Shop): Float { val h = house(c.home) ?: return 1e9f; if (h.color != s.color && h.color != CAB) return 1e9f; return net.length(h.cell, s.cell).let { if (it > 1e8f) 1e9f else if (h.color == CAB) it + 60f else it } }
            class Call(val s: Shop, var due: Int) { val near = ArrayDeque(free.map { it to far(it, s) }.filter { (c, d) -> d < 1e8f && (!c.bike || manners?.kind == Trait.VELO && d < RIDE) }.sortedBy { (c, d) -> if (c.bike) d - 1e6f else d }.map { it.first }) }
            val calls = if (free.isEmpty()) ArrayList() else state.shops.mapNotNullTo(ArrayList()) { s -> val due = s.pins - state.cars.count { it.to == s.id && !it.loaded }; if (due <= 0 || !net.touches(s.cell)) null else Call(s, due) }
            val gone = HashSet<Int>()
            // Le batiment le plus en danger choisit, une voiture a la fois : aucun n'attend parce qu'un plus ancien a tout pris.
            while (calls.isNotEmpty()) {
                val w = calls.maxBy { it.s.overload * 20f + it.due }; val c = w.near.removeFirstOrNull(); if (c == null) { calls.remove(w); continue }
                if (!atHome(c) || !gone.add(c.home * 2 + if (c.bike) 1 else 0)) continue
                val home = house(c.home)!!.cell; val ahead = queued(c, home, w.s.cell)
                // Une voiture arretee bouche la sortie, derriere une bete ou un bouchon : la demande passe a une autre maison.
                if (ahead != null && ahead.v < 4f) continue
                if (ahead == null) {
                    // Sortie barree pour un moment : une autre voiture, meme plus loin, prend la demande.
                    if (walled(home, w.s.cell)) continue
                    if (send(c, home, w.s.cell)) c.to = w.s.id }
                if (--w.due <= 0) calls.remove(w)
            }
        }
        val come: (Car) -> Unit = { if (it.to < 0) rest(it, .8f) else { it.timer = .5f } }; val lost: (Car) -> Unit = { rest(it, 1.5f) }
        if (manners?.kind == Trait.VELO) { val (bikes, cars) = state.cars.partition { it.bike }; net.flow(cars, dt, come, lost); net.pedal(bikes, dt, come, lost) } else net.flow(state.cars, dt, come, lost)
    }

    /** Paliers des etoiles de cette partie. */
    val aims by lazy { state.goals() }
    fun room(s: Station) = if (s.hub) 14 else 6
    /** Voyageurs qui tiennent a la station avant que son anneau se remplisse. */
    fun ample(s: Station) = if (state.free) Int.MAX_VALUE else room(s) + spare(s)
    /** Places libres aux autres bouts de ses telepheriques, chaque station une fois : elles partagent leur foule. */
    private fun spare(s: Station) = if (state.network.none { hangs(it.id) }) 0 else state.network.filter { hangs(it.id) && s.id in it.stops }.map { l -> l.stops.first { it != s.id } }.distinct().sumOf { id -> station(id).let { max(0, room(it) - it.waiting.size) } }

    private fun endDay() {
        state.day++
        state.time = state.day * DAY
        // Le vent a tourne : les trajets se recalculent.
        if (line(BALLOON) != null) rebuild()
        if (state.free) { events += Event.DayEnd; return }
        // Le bonus du defi d'abord : le tirage du soir n'offre pas ce qu'il vient de donner.
        state.twist?.bonus?.let(::give)
        if (state.road) roadNight() else railNight()
        state.phase = Phase.CHOICE
        events += Event.DayEnd
    }

    /** Qui a deja une etoile ici n'attend pas la quatrieme station. */
    fun quicken() { if (!state.free && state.daily == 0 && state.time < 1f) { state.brisk = true; if (state.road) { state.nextHouse = 8f; state.roadStock += 8 } else state.nextStation = 8f } }
    /** Ce qui dort deja en reserve ne s'offre pas, tant qu'il reste de quoi choisir. */
    private fun awake(pool: List<Gift>): MutableList<Gift> {
        // Part de reserve deja dormante : au-dela de 1, l'offre attend ; il en reste toujours deux, les moins fournies d'abord, et trois si ces deux-la sont celles de la veille.
        fun sleep(g: Gift) = spare(g) / when (g) { Gift.PONT, Gift.TRAM -> 3f; Gift.WAGON -> 4f; Gift.TUNNEL, Gift.ROND, Gift.AUTOROUTE -> 2f; Gift.POLE -> 1f; Gift.ROUTE -> 40f; else -> if (g == special) 1f else 99f }
        val l = pool.sortedBy(::sleep); val n = max(if (l.take(2).toSet() == state.eve.toSet()) 3 else 2, l.count { sleep(it) < 1f }); return l.take(n).sortedBy(pool::indexOf).toMutableList()
    }
    /** Second cadeau : jamais deux soirs de suite la meme paire, s'il y a autre chose a offrir. */
    private fun other(first: Gift, pool: List<Gift>): Gift { val rest = pool - first; return rest.filter { setOf(first, it) != state.eve.toSet() }.ifEmpty { rest }.random(rng) }
    /** Rues livrees avec un ouvrage : une autoroute vient seule, un petit ouvrage vient avec de quoi s'en servir. */
    fun along(g: Gift) = if (g == Gift.ROND || g == Gift.FEU) 6 else 0
    /** Exemplaires encore en reserve. */
    fun spare(g: Gift) = when (g) { Gift.LIGNE -> (0 until state.lines).count { line(it) == null }; Gift.TRAM -> tramsFree(); Gift.WAGON -> wagonsFree(); Gift.PONT -> bridgesFree(); Gift.TUNNEL -> tunnelsFree(); Gift.POLE -> hubsFree(); Gift.ROUTE -> roadsFree(); Gift.AUTOROUTE -> highwaysFree(); Gift.ROND -> roundsFree(); Gift.FEU -> lightsFree(); Gift.FERRY -> portsFree(); Gift.METRO -> (TRAMS until TRAMS + state.metros).count { line(it) == null }; else -> if (g == special && specialFree() != null) 1 else 0 }.coerceAtLeast(0)
    /** Ce que chaque soir offre d'office : rues ou locomotives. */
    val nightly get() = if (state.road) (if (on(Twist.VIADUCS)) ROADS_DAILY / 2 else ROADS_DAILY) else if (on(Twist.QUATRE)) 2 else 1

    /** Une eau qu'on ne contourne pas : un fleuve, un bras de mer. Un petit lac ne demande aucun pont. */
    private val broad = land.rivers.isNotEmpty() || land.lakes.any { l -> max(l.maxOf { it.x } - l.minOf { it.x }, l.maxOf { it.y } - l.minOf { it.y }) > 200f }
    private fun roadNight() {
        state.roadStock += nightly
        // En montagne, un tunnel de plus un soir sur deux.
        if (peaks > 1 && state.day % 2 == 1 && manners?.climbs != true) state.tunnels++
        
        // Pas de feu : mesure faite (CoreTest.crossings), il ne vaut jamais un carrefour nu. Il reste aux parties libres.
        var pool = mutableListOf(Gift.ROUTE, Gift.ROND)
        if (broad) pool += Gift.PONT
        if (land.hills.isNotEmpty()) pool += Gift.TUNNEL
        if (state.day >= 2) pool += Gift.AUTOROUTE
        pool = awake(pool)
        // La ou les rues grimpent, un tunnel ne presse jamais.
        val bored = Gift.TUNNEL in pool && tunnelsFree() <= 0 && manners?.climbs != true
        // Le deuxieme soir ouvre les autoroutes ; ensuite, un ouvrage epuise revient d'abord.
        val first = if (state.day % 4 == 2 && Gift.AUTOROUTE in pool) Gift.AUTOROUTE else if (Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else if (bored) Gift.TUNNEL else pool.random(rng)
        // Reserve vide : le pont ou le tunnel est propose meme le soir des autoroutes.
        val second = if (first != Gift.PONT && Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else if (first != Gift.TUNNEL && bored) Gift.TUNNEL else other(first, pool)
        state.gifts = listOf(first, second); state.eve = state.gifts
    }

    /** Exemplaires deja recus d'un moyen de transport, et s'il peut encore grandir. */
    private fun had(g: Gift) = state.run { when (g) { Gift.METRO -> metros; Gift.CABLE -> cables; Gift.FERRY -> if (ports > 0) ports - 1 else 0; Gift.SHINKANSEN -> bullets; Gift.TAXI -> taxis; Gift.MONORAIL -> monos; Gift.DIRIGEABLE -> blimps; Gift.MONTGOLFIERE -> balloons; Gift.CERFVOLANT -> kites; Gift.TUKTUK -> tuks; else -> 0 } }
    private fun more(g: Gift) = had(g) < if (g == Gift.METRO || g == Gift.CABLE) 2 else 3
    /** Un exemplaire de plus aurait sa place : aucun ne dort, et un port trouverait sa berge. */
    private fun ripe(g: Gift) = more(g) && spare(g) == 0 && (g != Gift.FERRY || state.stations.any { whyNot(g, it) == null })
    private fun railNight() {
        state.trams += nightly
        // Un seul moyen de transport nouveau a la fois, offert en plus du choix.
        val had = special?.let(::had) ?: 9
        state.novelty = when {
            // Le pole d'abord : c'est lui qui sauve une station qui deborde. Puis un autre, un soir sur deux.
            state.hubs == 0 && state.day >= 2 -> Gift.POLE
            // Le moyen propre a la ville, puis un renfort trois soirs plus tard. Le ferry attend que deux stations bordent la meme eau.
            state.day >= 3 && had == 0 && special != null && (special != Gift.FERRY || shores().isNotEmpty()) -> special
            state.day >= 6 && had == 1 && special != null && ripe(special) -> special
            state.day >= 5 && state.day % 2 == 1 -> Gift.POLE
            else -> null
        }
        state.novelty?.let(::give)
        // Le materiel s'ouvre peu a peu : lignes, trams et ponts d'abord, wagons au deuxieme soir, poles au quatrieme.
        var pool = mutableListOf(Gift.TRAM, Gift.WAGON)
        if (broad || land.lakes.size > 2) pool += Gift.PONT
        if (state.day >= 4 && state.novelty != Gift.POLE) pool += Gift.POLE
        if (land.hills.isNotEmpty()) pool += Gift.TUNNEL
        if (state.day >= 7 && special != null && had(special) > 0 && ripe(special)) pool += special
        pool = awake(pool)
        val first = if (state.lines < TRAMS && lineFree() == null && !on(Twist.QUATRE) && (state.day == 1 || state.day % 2 == 0)) Gift.LIGNE
            // La premiere fois qu'un materiel existe, il est propose.
            else if (state.day == 3 && state.wagons <= 1) Gift.WAGON
            else pool.random(rng)
        pool -= first
        // Jamais bloque par l'eau : un pont est propose des que la reserve est vide.
        val second = if (Gift.PONT in pool && bridgesFree() <= 0) Gift.PONT else if (Gift.TUNNEL in pool && tunnelsFree() <= 0) Gift.TUNNEL else other(first, pool)
        // La ligne promise ce soir ne cede sa place a rien ; c'est l'autre offre qui change.
        // Reserve vide au bord de l'eau : le pont ou le tunnel revient, meme deux soirs de suite.
        val again = setOf(first, second) == state.eve.toSet() && !(second == Gift.PONT && bridgesFree() <= 0 || second == Gift.TUNNEL && tunnelsFree() <= 0)
        state.gifts = if (!again) listOf(first, second) else if (first == Gift.LIGNE) listOf(first, other(first, pool)) else listOf((pool - second).randomOrNull(rng) ?: first, second); state.eve = state.gifts
    }

    fun choose(g: Gift) {
        if (state.phase != Phase.CHOICE || g !in state.gifts) return
        give(g); state.roadStock += along(g)
        state.gifts = emptyList()
        state.novelty = null
        state.phase = Phase.PLAY
        events += Event.GiftTaken
    }

    private fun give(g: Gift) = when (g) {
        Gift.LIGNE -> state.lines++
        Gift.TRAM -> state.trams++
        // Une locomotive porte autant et tire : le wagon ne se choisit que par deux.
        Gift.WAGON -> state.wagons += if (state.twist == Twist.AFFLUENCE) 1 else 2
        Gift.PONT -> state.bridges += 2
        Gift.POLE -> state.hubs++
        Gift.METRO -> state.metros++
        Gift.SHINKANSEN -> { state.bullets++; line(BULLET)?.let(::staff) ?: Unit }
        Gift.CABLE -> state.cables++
        Gift.TAXI -> { state.taxis++; line(TAXI)?.let(::staff) ?: Unit }
        Gift.MONORAIL -> { state.monos++; line(MONO)?.let(::staff) ?: Unit }
        Gift.DIRIGEABLE -> { state.blimps++; line(BLIMP)?.let(::staff) ?: Unit }
        Gift.MONTGOLFIERE -> { state.balloons++; line(BALLOON)?.let(::staff) ?: Unit }
        Gift.CERFVOLANT -> { state.kites++; line(KITE)?.let(::staff) ?: Unit }
        Gift.TUKTUK -> { state.tuks++; line(TUK)?.let(::staff) ?: Unit }
        Gift.TERMINAL -> state.airports++
        Gift.AVION -> state.planes++
        Gift.ROUTE -> state.roadStock += ROADS
        Gift.FERRY -> state.ports += if (state.ports == 0) 2 else 1
        Gift.AUTOROUTE -> state.highwayStock++
        Gift.ROND -> state.roundStock++
        Gift.FEU -> state.lightStock += 2
        Gift.TUNNEL -> state.tunnels += if (peaks > 1) 2 else 1
    }

    /** Un palier de voyageurs peut encore offrir un avion. */
    val wings get() = state.airports < AIRPORTS || state.planes < PLANES
    /** Toute premiere partie : la premiere arrivee se fete. */
    var maiden = false
    internal fun arrived() {
        state.delivered++; if (maiden && state.delivered == 1) events += Event.Milestone(1)
        val soar = state.game == Game.RAIL && state.delivered >= state.nextPlane && wings
        val star = if (state.free) -1 else aims.indexOf(state.delivered)
        if (star >= 0) events += Event.Medal(star + 1)
        else if (!crowned && state.delivered > (rival?.total ?: Int.MAX_VALUE)) { crowned = true; events += Event.Record }
        // Une fete reste rare : tous les cinquante au debut, puis de plus en plus espacee.
        else if (!soar && state.delivered % (if (state.delivered <= 200) 50 else if (state.delivered <= 1000) 100 else 250) == 0) events += Event.Milestone(state.delivered)
        // Deux aeroports et un avion d'un coup, puis un aeroport et son avion a chaque palier, de plus en plus loin. Aucun autre moyen d'en gagner.
        if (soar) {
            if (state.airports == 0) state.airports = 2 else if (state.airports < AIRPORTS) state.airports++
            if (state.planes < PLANES) state.planes++
            state.nextPlane = state.delivered + flightGap(state.airports)
            events += Event.Unlocked(Gift.AVION)
        }
    }

    // ---------------------------------------------------------------- aeroports
    fun planesFree() = state.planes - state.fleet.count { flies(it.line) }
    /** Pourquoi ce materiel ne peut pas aller sur cette station ; null si elle convient. Le jeu l'ecrit au joueur, avant meme qu'il ne lache. */
    fun whyNot(k: Gift, s: Station): String? = when (k) {
        Gift.POLE -> if (s.hub) "Déjà une grande gare ici" else null
        Gift.TERMINAL -> if (s.air) "Déjà un aéroport ici" else if (state.stations.any { it.air && it.pos.dist(s.pos) < AIR_GAP }) "Trop près d'un autre aéroport" else null
        Gift.AVION -> if (state.stations.count { it.air } < 2) "Il faut d'abord deux aéroports" else if (!s.air) "Un avion se pose sur un aéroport" else null
        Gift.FERRY -> { val q = quay(s); if (s.port) "Déjà un port ici" else if (q == null) "Trop loin de l'eau" else if (state.stations.any { it.port && sea.basin(quay(it)!!) != sea.basin(q) }) "Pas la même eau que l'autre port" else if (moored(q, null)) "Trop près d'un autre port" else null }
        else -> null
    }
    fun addAirport(s: Station): Boolean {
        if (airFree() <= 0) return false
        whyNot(Gift.TERMINAL, s)?.let { refuse(it, Gift.TERMINAL); return false }
        s.air = true; s.strip = 0; orient()
        // Un avion attendait : il ouvre la liaison tout de suite.
        if (planesFree() > 0 && state.stations.count { it.air } >= 2) addPlane(s)
        return true
    }
    private fun flightBetween(a: Int, b: Int) = state.network.firstOrNull { it.mode == Mode.AVION && a in it.stops && b in it.stops }
    /** Pose un avion : il part vers l'aeroport le plus demande que rien ne relie encore a celui-ci. */
    fun addPlane(s: Station): Tram? {
        if (planesFree() <= 0) { refuse("Aucun avion en réserve"); return null }
        whyNot(Gift.AVION, s)?.let { refuse(it, Gift.AVION); return null }
        val goal = state.stations.filter { it.air && it !== s }.maxByOrNull { o ->
            o.waiting.size + s.waiting.count { it == o.kind } * 3 - 100 * state.fleet.count { t -> flies(t.line) && line(t.line)?.stops?.let { o.id in it && s.id in it } == true }
        } ?: return null
        return launch(flightLine(s.id, goal.id) ?: run { refuse("Toutes les liaisons aériennes sont prises", Gift.AVION); return null }, s.id, 1)
    }
    private fun flightLine(a: Int, b: Int): Line? = flightBetween(a, b) ?: FLIGHTS.firstOrNull { line(it) == null }?.let { id ->
        Line(id, listOf(a, b), false, Mode.AVION).also { state.network += it; rebuild() }
    }
    /** Nouvelle destination, meme en plein vol : l'avion garde son aeroport de depart. */
    fun divert(t: Tram, c: Station): Boolean {
        val old = line(t.line) ?: return false
        if (!c.air) { refuse("Un avion se pose sur un aéroport"); return false }
        if (c.id == t.from || c.id in old.stops && old.stops.size == 2) return false
        val (here, way) = car(t, 0)
        // La liaison abandonnee libere sa couleur avant que la nouvelle en prenne une.
        val alone = state.fleet.none { it !== t && it.line == t.line }
        if (alone) state.network -= old
        val l = flightLine(t.from, c.id) ?: run { if (alone) state.network += old; rebuild(); return false }
        rebuild()
        t.line = l.id; t.to = c.id; t.dir = 1; t.trail.clear(); if (t.stopped) t.s = 0f
        if (t.stopped) restorePath(t) else { t.path = flight(null, field(c), here to way); t.s = 0f; t.aloft = true }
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
    /** Le port est sur la berge ; un chemin y mene depuis la station, si loin soit-elle de l'eau. */
    fun shore(s: Station): V2? = quay(s)?.let { sea.shore(s.pos, it) }
    /** Port deja construit au meme endroit de la rive. */
    private fun moored(q: V2, but: Station?) = state.stations.any { it.port && it !== but && quay(it)!!.dist(q) < 60f }
    /** Couples de stations que l'eau relie, les plus eloignees d'abord. */
    fun shores(): List<Pair<Station, Station>> {
        val near = state.stations.mapNotNull { s -> sea.quay(s.pos)?.let { s to sea.basin(it) } }
        return near.flatMap { (a, i) -> near.filter { (b, j) -> i == j && b.id > a.id && a.pos.dist(b.pos) > 240f && quay(a)!!.dist(quay(b)!!) > 160f }.map { (b, _) -> a to b } }.sortedByDescending { (a, b) -> a.pos.dist(b.pos) }
    }
    fun addPort(s: Station): Boolean {
        if (portsFree() <= 0) return false
        whyNot(Gift.FERRY, s)?.let { refuse(it, Gift.FERRY); return false }
        val list = state.stations.filter { it.port }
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
    /** Ce qu'une station porte, du plus discret au plus visible. */
    fun gear(s: Station): Gift? = if (s.hub) Gift.POLE else if (s.air) Gift.TERMINAL else if (s.port) Gift.FERRY else null
    /** Retire l'embarcadere, l'aeroport ou le pole d'une station : il revient en reserve. */
    fun strip(s: Station, g: Gift): Boolean {
        when (g) {
            Gift.POLE -> { if (!s.hub) return false; s.hub = false }
            Gift.TERMINAL -> {
                if (!s.air) return false; s.air = false
                // Ses avions repartent de l'autre bout de leur liaison, s'il leur reste une destination.
                for (t in state.fleet.filter { flies(it.line) && line(it.line)?.stops?.contains(s.id) == true }) {
                    val other = station(line(t.line)!!.stops.first { it != s.id }); recallPlane(t)
                    if (state.stations.count { it.air } > 1) addPlane(other)
                }
            }
            Gift.FERRY -> {
                if (!s.port) return false; s.port = false
                val l = line(SEA)
                if (l != null) {
                    if (l.stops.size <= 2) { state.fleet.filter { it.line == SEA }.forEach(::recall); state.network -= l }
                    else { state.fleet.filter { it.line == SEA }.minByOrNull { car(it, 0).first.dist(s.pos) }?.let(::recall); l.stops -= s.id; astray(s) }
                    rebuild()
                }
            }
            else -> return false
        }
        events += Event.Unlinked
        return true
    }
    /** Deplace l'escale la plus proche du bateau vers une autre station de la meme eau. */
    fun moveBoat(t: Tram, to: Station): Boolean {
        val l = line(SEA) ?: return false; val s = closest(t)
        if (to.port) return false
        val q = quay(to) ?: run { refuse("Trop loin de l'eau", Gift.FERRY); return false }
        if (l.stops.any { it != s.id && sea.basin(quay(station(it))!!) != sea.basin(q) }) { refuse("Pas la même eau que l'autre port", Gift.FERRY); return false }
        if (moored(q, s)) { refuse("Trop près d'un autre port", Gift.FERRY); return false }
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

    /** Piste d'un aeroport : son milieu, son axe, l'aerogare. L'axe est tourne pour que l'aerogare soit toujours du meme cote. */
    class Field(val mid: V2, val axis: V2, val hall: V2)
    fun field(s: Station) = field(s, s.strip)
    /** Seize facons de poser une piste : quatre directions, l'aerogare d'un cote ou de l'autre, piste sous la station ou a cote d'elle. */
    private fun field(s: Station, k: Int): Field {
        val u = AXIS.rot(k % 4 * PI.toFloat() / 4) * if (k / 4 % 2 == 0) 1f else -1f; val n = u.perp()
        return if (k < 8) Field(s.pos, u, s.pos - n * 43f) else Field(s.pos + n * 74f, u, s.pos + n * 31f)
    }
    /** Tourne chaque aeroport vers la place la plus degagee : hors des voies, de l'eau, des collines et des autres stations. */
    private fun orient() {
        for (s in state.stations) if (s.air) {
            val rails = ArrayList<V2>()
            for (l in state.network) if (laid(l.id) && !straight(l.id)) for (t in l.tracks) if (t.dist(s.pos) < 180f) for (q in t.samples(9f)) if (q.dist(s.pos).let { it > 30f && it < 180f }) rails += q
            fun bad(p: V2, r: Float): Float {
                var c = 0f
                if (rails.any { it.dist(p) < r + 7f }) c += 4f
                if (land.water(p, r) || land.hill(p, r)) c += 4f
                if (p.x !in 30f..WORLD_W - 30f || p.y !in 30f..WORLD_H - 30f) c += 4f
                if (state.stations.any { it !== s && it.pos.dist(p) < r + 20f }) c += 6f
                return c
            }
            s.strip = (0 until 16).minBy { k ->
                val f = field(s, k)
                // Sans gene, elle ne bouge pas ; la file des voyageurs, a droite, reste libre.
                (if (k == s.strip) 0f else 2f) + (if (k >= 8) 1.5f else 0f) + (if ((f.hall - s.pos).unit().x > .5f) 3f else 0f) +
                    (-5..5).sumOf { bad(f.mid + f.axis * (it * 16f), 12f).toDouble() }.toFloat() + (-1..1).sumOf { bad(f.hall + f.axis * (it * 20f), 10f).toDouble() }.toFloat()
            }
        }
        for (l in state.network) if (l.mode == Mode.AVION) {
            val old = l.tracks
            l.tracks = (0 until l.segments).map { flight(field(station(l.stops[it])), field(station(l.stops[(it + 1) % l.stops.size]))) }
            l.bridges = l.tracks.map { false }; l.wet = emptyList(); l.dug = emptyList()
            // Une piste a tourne : ceux qui sont en l'air visent la nouvelle, ceux qui attendent s'y rangent.
            if (old.isNotEmpty() && old.zip(l.tracks).any { (a, b) -> a.pts.first().dist(b.pts.first()) > 1f || a.pts.last().dist(b.pts.last()) > 1f }) for (t in state.fleet) if (t.line == l.id) {
                if (t.stopped) restorePath(t) else { val (here, way) = car(t, 0); t.path = flight(null, field(station(t.to)), here to way); t.s = 0f; t.aloft = true }
            }
        }
    }

    /** Grand arc entre deux aeroports. */
    /** L'avion s'elance du bout de sa piste, vire large et se pose dans l'axe de l'autre ; le retour suit le meme trace. out : deja en vol, son cap. */
    private fun flight(a: Field?, b: Field, out: Pair<V2, V2>? = null): Track {
        val r = ((out?.first ?: a!!.mid).dist(b.mid) * .2f).coerceIn(46f, 95f)
        fun ways(f: Field) = listOf(f.axis, f.axis * -1f)
        return (if (out != null) listOf(out) else ways(a!!).map { a.mid + it * APRON to it }).flatMap { (p, u) -> ways(b).map { soar(p, u, b.mid - it * APRON, it, r) } }.minBy { it.length }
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

    /** Dernier depart de chaque arret, par sens, pour les vehicules qui se suivent. */
    private val gone = HashMap<Triple<Int, Int, Int>, Float>()
    /** Intervalle entre deux departs : un peu moins que le tour partage entre les vehicules, donc jamais un frein. */
    private fun headway(l: Line): Float { val round = (0 until l.segments).sumOf { hop(l, l.stops[it], l.stops[(it + 1) % l.stops.size]).toDouble() }.toFloat() * if (l.loop) 1f else 2f
        return (.55f * round / max(1, state.fleet.count { it.line == l.id })).coerceIn(.4f, if (laid(l.id)) .9f else 3f) }
    private fun restorePath(t: Tram) {
        val l = line(t.line) ?: return
        t.path = trackBetween(l, t.from, t.to) ?: Track(listOf(station(t.from).pos, station(t.to).pos + V2(.1f, 0f)))
    }

    /** La rame de la meme ligne qui roule juste devant, sur le meme troncon ; et la longueur a lui laisser, ses voitures comprises. */
    private fun front(t: Tram, a: Int, b: Int, s: Float): Tram? { var o: Tram? = null
        for (x in state.fleet) if (x !== t && x.line == t.line && !x.stopped && x.from == a && x.to == b && (x.s > s || x.s == s && x.id < t.id) && x.s < (o?.s ?: INF)) o = x
        return o }
    private fun tail(t: Tram) = CAR_GAP * t.cars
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
            // Bateau et avion ne partent pas a vide tout de suite : ils laissent une chance a qui arrive.
            if (t.idle < l.mode.pause * (if (t.riders.isEmpty() && (l.mode == Mode.AVION || l.mode == Mode.FERRY || drifts(l.id))) 2.4f else 1f)) return
            // Chacun laisse filer celui d'avant, sinon ils finissent les uns dans les autres.
            if (hauls(l.id) || l.id == KITE || laid(l.id) && !s.hub) { val way = Triple(l.id, s.id, n); if (state.time - (gone[way] ?: -99f) in 0f..headway(l)) return; gone[way] = state.time }
            if (laid(l.id)) front(t, s.id, n, 0f)?.let { if (it.s < tail(it) * .8f) return }
            if (l.mode == Mode.AVION) events += Event.TakeOff(s.id, s.x)
            if (l.mode == Mode.FERRY || l.mode == Mode.DIRIGEABLE) events += Event.Horn(s.id, s.x)
            if (l.mode == Mode.SHINKANSEN || l.mode == Mode.MONORAIL) events += Event.Chime(s.id, s.x)
            val last = t.path?.takeIf { it.pts.last().dist(s.pos) < 3f }
            if (last == null) t.trail.clear() else { t.trail.add(0, last); while (t.trail.size > 3) t.trail.removeAt(3) }
            t.to = n; t.aloft = false
            restorePath(t)
            t.stopped = false; t.s = 0f; t.v = 0f; t.idle = 0f
            return
        }
        val p = t.path ?: return
        // Chaque wagon alourdit la rame : plus de places, mais une locomotive plus lente.
        val haste = if (on(Twist.EXPRESS) && laid(l.id)) 1.7f else 1f
        val pull = l.mode.accel * haste / (1f + .3f * t.load)
        var target = min(l.mode.speed * haste * (if (l.id == BALLOON) gust(station(t.to).pos - station(t.from).pos) else 1f) * (1f - .08f * t.load), sqrt(2 * l.mode.accel * haste * max(0f, p.length - t.s)) + 7f)
        // Une rame legere rattrape une rame chargee : elle la suit, elle ne la traverse pas.
        if (laid(l.id)) front(t, t.from, t.to, t.s)?.let { target = min(target, it.v + sqrt(2 * l.mode.accel * max(0f, it.s - tail(it) - t.s))) }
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
        // Il change si c'est plus court ailleurs, ou si cette ligne ne mene plus chez lui.
        val change = t.riders.indexOfFirst { val c = stay(l, s.id, next, it); c >= INF || best(s.id, it) + CHANGE < c - .01f - ease(l, s.id, next) }
        if (change >= 0) {
            val k = t.riders.removeAt(change)
            s.waiting += k
            events += Event.Change(k, s.id, s.x, t.id, change)
            return true
        }
        if (t.riders.size < t.capacity) {
            // Une foule qui deborde accepte un trajet un peu plus long que le meilleur.
            val slack = if (s.waiting.size > room(s)) 1.5f else .6f
            val up = s.waiting.indexOfFirst { val c = stay(l, s.id, next, it); c < INF && c <= best(s.id, it) + max(slack, ease(l, s.id, next)) }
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
    /** Vent du jour : une des huit directions, qui tourne chaque soir. */
    fun wind(): V2 { val a = ((state.layout % 8 + 8) % 8 + 3 * state.day) % 8 * PI.toFloat() / 4; return V2(cos(a), sin(a)) }
    /** Allure d'une montgolfiere qui va dans ce sens : 1,7 vent arriere, 0,5 vent debout. */
    fun gust(way: V2): Float { val w = wind(); val u = way.unit(); val k = u.x * w.x + u.y * w.y; return if (k > 0f) 1f + .7f * k else 1f + .5f * k }
    private fun hop(l: Line, a: Int, b: Int) = (.1f + l.mode.pause) + station(a).pos.dist(station(b).pos) / 130f * (Mode.TRAM.speed / (l.mode.speed * if (l.id == BALLOON) gust(station(b).pos - station(a).pos) else 1f))

    private fun around(l: Line, s: Int): List<Int> {
        val i = l.stops.indexOf(s); val n = l.stops.size
        if (i < 0 || n < 2) return emptyList()
        // Une boucle ne mene que dans le sens ou ses rames tournent ; sans rame, dans les deux.
        if (l.loop) { val go = runs(l, forth); val back = runs(l, behind); val a = l.stops[(i + 1) % n]; val b = l.stops[(i + n - 1) % n]; return if (go == back) listOf(a, b) else listOf(if (go) a else b) }
        return listOfNotNull(l.stops.getOrNull(i - 1), l.stops.getOrNull(i + 1))
    }

    /** Cout pour atteindre chaque type de lieu, depuis chaque couple ligne et station. */
    private fun route() {
        bests.clear(); forth = crew(1); behind = crew(-1)
        val c = HashMap<Int, FloatArray>()
        for (l in state.network) for (s in l.stops)
            c[key(l.id, s)] = FloatArray(Place.entries.size) { if (station(s).kind.ordinal == it) 0f else INF }
        var changed = true
        while (changed) {
            changed = false
            for (l in state.network) if (runs(l)) for (s in l.stops) {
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
    /** Lignes qui ont au moins une rame : personne n'attend un tram qui ne viendra pas. */
    private var forth = 0L; private var behind = 0L
    /** Lignes qui ont une rame dans ce sens. Ailleurs que sur une boucle, une rame fait l'aller et le retour. */
    private fun crew(way: Int): Long { var m = 0L; for (i in state.fleet.indices) { val t = state.fleet[i]; if ((if (t.dir >= 0) 1 else -1) == way || line(t.line)?.loop != true) m = m or (1L shl (t.line and 63)) }; return m }
    private fun stale() = crew(1) != forth || crew(-1) != behind
    private fun runs(l: Line, m: Long = forth or behind) = m shr (l.id and 63) and 1L != 0L

    /** Bateau, cabine, avion, metro ou shinkansen a quai : on le prend meme s'il est un peu plus long que le train. Toujours moins que le trajet lui-meme, donc personne ne tourne en rond. */
    private fun ease(l: Line, s: Int, n: Int) = if (l.mode == Mode.TRAM) 0f else .92f * hop(l, s, n)
    private fun along(l: Line, s: Int, n: Int, k: Place) = hop(l, s, n) + (cost[key(l.id, n)]?.get(k.ordinal) ?: INF)
    private fun stay(l: Line, s: Int, next: Int, k: Place): Float = along(l, s, next, k)
    /** Meilleur trajet d'une station vers un type de lieu. */
    private fun best(s: Int, k: Place): Float = bests.getOrPut(s * 32 + k.ordinal) {
        var b = INF
        for (l in state.network) if (s in l.stops && runs(l)) for (n in around(l, s)) b = min(b, along(l, s, n, k))
        b
    }

    /** Voie que la foule d'une station attend : la ligne et l'arret d'apres que prendrait le plus grand nombre. */
    internal fun wanted(s: Station): Pair<Line, Int>? {
        if (stale()) route()
        val votes = HashMap<Pair<Line, Int>, Int>()
        for ((k, n) in s.waiting.groupingBy { it }.eachCount()) { var b = INF; var w: Pair<Line, Int>? = null
            for (l in state.network) if (s.id in l.stops && runs(l)) for (x in around(l, s.id)) along(l, s.id, x, k).let { if (it < b) { b = it; w = l to x } }
            w?.let { votes.merge(it, n, Int::plus) } }
        return votes.maxByOrNull { it.value }?.key
    }

    /** Une etape : la ligne, et les deux arrets. */
    class Leg(val line: Line, val a: Int, val b: Int)
    /** Le voyage d'un voyageur de cette station vers cette forme ; null si rien n'y mene. */
    fun trip(s: Int, k: Place): List<Leg>? {
        // En pause aussi, une ligne qu'on vient d'ouvrir ou de vider compte tout de suite.
        if (stale()) route()
        val out = ArrayList<Leg>(); var at = s; var on = -1
        while (out.isEmpty() || station(at).kind != k) {
            if (out.size > 80) return null
            var b = INF; var go: Leg? = null
            for (m in state.network) if (at in m.stops && runs(m)) for (x in around(m, at)) { val c = along(m, at, x, k) + if (on >= 0 && m.id != on) CHANGE else 0f; if (c < b) { b = c; go = Leg(m, at, x) } }
            out += go ?: return null; on = go.line.id; at = go.b
        }
        return out
    }
    fun course(l: Leg) = trackBetween(l.line, l.a, l.b)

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

    private fun pair(a: Int, b: Int) = min(a, b) * 4096 + max(a, b)
    /** Toutes les formes d'un troncon, de l'arret le plus ancien au plus recent : les deux coudes, deux doubles coudes, ou un detour si la voie est droite. */
    private fun forms(i: Int, j: Int): List<List<V2>> {
        val a = station(min(i, j)).pos; val b = station(max(i, j)).pos; val base = shapes(a, b); val d = b - a; val l = d.len
        val more = if (base.size == 2) { val m = base[0][1] - a; val f = base[1][1] - a
            if (min(m.len, f.len) < 60f) emptyList() else listOf(listOf(a, a + f * .5f, a + f * .5f + m, b), listOf(a, a + m * .5f, a + m * .5f + f, b)) }
        else if (l < 130f) emptyList() else { val u = d.unit(); val h = min(60f, l * .3f); listOf(1f, -1f).map { k -> val n = u.perp() * (h * k); listOf(a, a + u * h + n, b - u * h + n, b) } }
        return base + more
    }
    /** Forme que le doigt demande pour ce troncon, null si elle ne change pas. */
    fun wish(l: Line, seg: Int, p: V2): Pair<Int, List<V2>>? {
        val a = l.stops.getOrNull(seg) ?: return null; val b = l.stops[(seg + 1) % l.stops.size]; val now = l.tracks.getOrNull(seg) ?: return null
        if (!laid(l.id) || straight(l.id) || min(station(a).pos.dist(p), station(b).pos.dist(p)) < 34f) return null
        val all = forms(a, b)
        // Une voie detournee ne passe pas sous une station qu'elle ne dessert pas.
        val ok = all.indices.filter { k -> k < 2 && all[k].size < 4 || state.stations.none { it.id != a && it.id != b && Track(all[k]).dist(it.pos) < 26f } }
        val k = ok.minByOrNull { Track(all[it]).dist(p) } ?: return null; val t = lane(all[k], 0f, radius(l.id))
        if (now.dist(p) - t.dist(p) < 9f || now.samples(12f).all { t.dist(it) < 12f }) return null
        return k to t.pts
    }
    /** Redessine un troncon sous le doigt ; les rames qui y roulent suivent. */
    fun reshape(l: Line, seg: Int, p: V2): Boolean {
        if (l.id in tied && stuck()) return false
        val (k, _) = wish(l, seg, p) ?: return false
        val a = l.stops[seg]; val b = l.stops[(seg + 1) % l.stops.size]; val key = pair(a, b); val old = state.bends[key]; val before = bridgesUsed(); val holes = tunnelsUsed()
        state.bends[key] = k; rebuild()
        lacks(before, holes)?.let { if (old == null) state.bends -= key else state.bends[key] = old; rebuild(); refuse(it); return false }
        follow()
        return true
    }

    /** Une voie a change de forme : les rames qui y roulent, wagons compris, passent sur la nouvelle au meme endroit. */
    private fun follow() {
        for (t in state.fleet) { val o = line(t.line)?.takeIf { laid(it.id) && !straight(it.id) } ?: continue; val was = t.path ?: continue
            fun now(q: Track): Track? { val x = q.pts.first(); val y = q.pts.last()
                for (i in 0 until o.segments) { val a = station(o.stops[i]).pos; val b = station(o.stops[(i + 1) % o.stops.size]).pos
                    if (x.dist(a) < 3f && y.dist(b) < 3f) return o.tracks[i]; if (x.dist(b) < 3f && y.dist(a) < 3f) return o.tracks[i].reversed() }
                return null }
            now(was)?.takeIf { it.pts != was.pts }?.let { t.path = it; t.s = t.s / was.length * it.length }
            for (i in t.trail.indices) now(t.trail[i])?.let { t.trail[i] = it }
            // Son troncon n'existe plus, un arret en moins ou en plus : elle reprend la voie la plus proche.
            if (!t.stopped && trackBetween(o, t.from, t.to) == null) place(t, car(t, 0).first) }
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
    private fun width(line: Int): Double = if (line == TUK) LANE * 1.7 else if (hauls(line)) LANE * 2.15 else LANE.toDouble()

    /** Le shinkansen ne prend que des courbes amples. */
    private fun radius(line: Int) = if (line == BULLET) 110f else RADIUS

    /** Trace provisoire sous le doigt : la meme regle que la voie definitive. */
    fun sketch(from: Int, l: Line?, end: Boolean, to: V2, line: Int = l?.id ?: 0): List<V2> {
        val a = station(from).pos
        if (a.dist(to) < 4f) return listOf(a, to + V2(.1f, 0f))
        if (straight(line)) return listOf(a, to)
        val arriving = l?.tracks?.takeIf { it.isNotEmpty() }?.let { if (end) heading(it.last().run { dir(length) }) else heading(it.first().dir(0f) * -1f) } ?: -1
        val pts = shapes(a, to).minBy { q -> heading(q[1] - q[0]).let { bend(arriving, it) + 4f * (taken[from]?.get(it) ?: 0) } + if (land.hills.isEmpty() || modeOf(line) == Mode.METRO || modeOf(line) == Mode.MONORAIL) 0f else 3f * pierced(q) }
        return lane(pts, 0f, radius(line)).pts
    }

    private fun rebuild() {
        val shared = HashMap<Pair<Int, Int>, MutableList<Int>>()
        for (l in state.network) if (laid(l.id) && !straight(l.id)) for (i in 0 until l.segments) {
            val a = l.stops[i]; val b = l.stops[(i + 1) % l.stops.size]
            shared.getOrPut(min(a, b) to max(a, b)) { mutableListOf() } += l.id
        }
        // Direction deja prise a chaque arret : deux lignes evitent de partir l'une sur l'autre.
        val ports = HashMap<Int, IntArray>()
        fun port(s: Int) = ports.getOrPut(s) { IntArray(8) }
        val chosen = HashMap<Pair<Int, Int>, List<V2>>()
        val beds = ArrayList<Pair<List<V2>, Boolean>>()
        val rows = LinkedHashMap<Pair<Int, Int>, Bed>()
        for (l in state.network) {
            val n = l.stops.size
            // Les liaisons aeriennes attendent que les pistes aient trouve leur place.
            if (l.mode == Mode.AVION) continue
            if (straight(l.id)) {
                l.tracks = (0 until l.segments).map { val a = station(l.stops[it]).pos; val b = station(l.stops[(it + 1) % n]).pos
                    // Le dirigeable s'amarre a cote de la station, il ne la couvre pas.
                    val u = if (drifts(l.id)) (b - a).unit() * (if (l.id == BLIMP) BERTH else 56f) else V2(0f, 0f); Track(listOf(a + u, b - u)) }
                l.bridges = l.tracks.map { false }; l.wet = emptyList(); l.dug = emptyList()
                continue
            }
            if (l.mode == Mode.FERRY) {
                l.tracks = (0 until l.segments).map { sea.route(quay(station(l.stops[it]))!!, quay(station(l.stops[(it + 1) % n]))!!) }
                l.bridges = l.tracks.map { false }; l.wet = emptyList(); l.dug = emptyList()
                continue
            }
            var arriving = -1
            for (i in 0 until l.segments) {
                val from = l.stops[i]; val to = l.stops[(i + 1) % n]
                val key = min(from, to) to max(from, to)
                val a = station(from).pos; val b = station(to).pos
                val known = chosen[key]?.let { if (from < to) it else it.reversed() }
                val road = hauls(l.id)
                val drawn = if (known == null) state.bends[pair(from, to)]?.let { forms(from, to).getOrNull(it) }?.let { if (from < to) it else it.reversed() } else null
                fun under(q: List<V2>) = state.stations.count { x -> x.id != from && x.id != to && (1 until q.size).any { distToSegment(x.pos, q[it - 1], q[it]) < TOUCH } }
                // Aucun trace simple n'evite une station que la ligne ne dessert pas : on la contourne.
                val simple = shapes(a, b).size
                val ways = shapes(a, b).let { w -> if (w.all { under(it) > 0 }) w + forms(from, to).drop(w.size).map { if (from < to) it else it.reversed() } else w }
                val pts = known ?: drawn ?: ways.withIndex().minBy { (_, q) ->
                    val out = heading(q[1] - q[0]); val back = heading(q[q.size - 2] - q.last())
                    bend(arriving, out) + 4f * port(from)[out] + 4f * port(to)[back] +
                        // La droite de la station est reservee aux voyageurs qui attendent.
                        (if (out == 0) 1.3f else 0f) + (if (back == 0) 1.3f else 0f) +
                        // Ni sous une station que cette voie ne dessert pas : on la croirait reliee.
                        5f * under(q) +
                        // Le contournement ne va pas chercher l'eau que le trace droit evite.
                        (if (ways.size > simple) 4f * soaked(q) else 0f) +
                        // Contourner une colline plutot que la percer, quand le detour ne coute rien.
                        (if (land.hills.isEmpty() || l.mode == Mode.METRO || l.mode == Mode.MONORAIL) 0f else 3f * pierced(q)) +
                        .7f * (q.size - 2) + beds.sumOf { (o, r) -> (rubs(q, o, if (r != road) 22f else if (road) 24f else 10f) * if (r != road) .09f else .02f).toDouble() }.toFloat()
                }.value
                if (known == null) {
                    chosen[key] = if (from < to) pts else pts.reversed()
                    beds += pts to road
                    rows[key] = Bed(chosen.getValue(key), shared.getValue(key).sumOf(::width).toFloat())
                    port(from)[heading(pts[1] - pts[0])]++
                    port(to)[heading(pts[pts.size - 2] - pts.last())]++
                }
                arriving = heading(pts.last() - pts[pts.size - 2])
            }
        }
        Lanes.part(rows.values.toList())
        for (l in state.network) if (laid(l.id) && !straight(l.id)) {
            l.tracks = (0 until l.segments).map { i ->
                val from = l.stops[i]; val to = l.stops[(i + 1) % l.stops.size]; val key = min(from, to) to max(from, to); val bed = rows.getValue(key); val ids = shared.getValue(key)
                val own = (ids.takeWhile { it != l.id }.sumOf(::width) + width(l.id) / 2 - ids.sumOf(::width) / 2).toFloat(); val off = FloatArray(bed.off.size) { bed.off[it] + own }
                if (from < to) lane(bed.pts, off, radius(l.id)) else lane(bed.pts.reversed(), FloatArray(off.size) { -off[off.size - 1 - it] }, radius(l.id))
            }
            // Le metro passe dessous : ni pont, ni berge ecartee.
            if (l.mode == Mode.METRO) { l.bridges = l.tracks.map { false }; l.wet = emptyList(); l.dug = l.tracks.map(::burrow); continue }
            l.dug = l.tracks.map(::burrow)
            // La poutre du monorail enjambe l'eau et les collines.
            if (l.mode == Mode.MONORAIL) { l.bridges = l.tracks.map { false }; l.wet = emptyList(); l.dug = emptyList(); continue }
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
        orient()
        taken = ports.mapValues { it.value.clone() }
        for (l in state.network) {
            l.grips = if (l.loop || !laid(l.id) || soars(l.id) || l.tracks.isEmpty()) emptyList() else listOf(false, true).map { end ->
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

    private fun pierced(q: List<V2>) = seen.getOrPut(q) { burrow(Track(q)).size }
    /** Passages d'une voie sous les collines. */
    private fun burrow(t: Track): List<Pair<Float, Float>> {
        if (land.hills.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Float, Float>>(); var from = -1f; var m = 0f
        while (m <= t.length) { val q = land.hill(t.at(m)); if (q && from < 0f) from = m; if (!q && from >= 0f) { if (m - from > 12f) out += from to m; from = -1f }; m += 4f }
        return out
    }
    /** Ponts et tunnels que demanderait ce trace. */
    fun toll(line: Int, pts: List<V2>): Pair<Int, Int> {
        val m = modeOf(line); if (!laid(line) || straight(line) || m == Mode.METRO || m == Mode.MONORAIL || pts.size < 2) return 0 to 0
        val t = Track(pts); return (if (t.samples(5f).any { land.water(it) }) 1 else 0) to burrow(t).size
    }
    fun tunnelsUsed() = state.network.sumOf { l -> if (l.mode == Mode.METRO) 0 else l.dug.sumOf { it.size } } + net.tunnels
    /** Ce qui manque pour un trace qui vient de changer ; null s'il tient avec le materiel. b, d : ouvrages d'avant. */
    private fun lacks(b: Int, d: Int): String? = if (bridgesUsed() > state.bridges && bridgesUsed() > b) "Plus de pont en réserve" else if (tunnelsUsed() > state.tunnels && tunnelsUsed() > d) "Plus de tunnel en réserve" else null
    fun bridgesUsed() = state.network.sumOf { l -> l.bridges.count { it } } + net.bridges
    fun bridgesFree() = state.bridges - bridgesUsed()
    /** La rame d'origine d'un metro ne compte ni comme locomotive ni comme wagon de la reserve. */
    fun tramsFree() = state.trams - state.fleet.sumOf { if (it.line < AIR) it.locos - it.base else 0 }
    fun wagonsFree() = state.wagons - state.fleet.filter { it.line < AIR }.sumOf { it.wagons - it.base }
    fun airFree() = state.airports - state.stations.count { it.air }
    fun metroFree(): Int? = (TRAMS until TRAMS + state.metros).firstOrNull { line(it) == null }
    fun owned(line: Int) = line < state.lines || line in TRAMS until TRAMS + state.metros || line == BULLET && state.bullets > 0 || line in BULLET + 1..BULLET + state.cables || line == TAXI && state.taxis > 0 || line == MONO && state.monos > 0 || line == BLIMP && state.blimps > 0 || line == BALLOON && state.balloons > 0 || line == KITE && state.kites > 0 || line == TUK && state.tuks > 0
    /** Lignes a tracer que l'on possede, dans l'ordre de la legende. */
    fun palette() = ((0 until AIR) + (BULLET..LAST)).filter { owned(it) }
    fun specialFree(): Int? = (BULLET..LAST).firstOrNull { owned(it) && line(it) == null }
    /** Deux stations peuvent-elles se suivre sur cette ligne ? Le shinkansen veut de l'elan, le cable a une portee. */
    fun fits(line: Int, a: Int, b: Int): Boolean {
        val d = station(a).pos.dist(station(b).pos)
        return d >= least(line) && d <= most(line)
    }
    private fun apart(line: Int, a: Int, b: Int): Boolean {
        if (fits(line, a, b)) return true
        refuse(when (line) { BULLET -> "Shinkansen : gares trop proches"; BLIMP -> "Dirigeable : stations trop proches"; BALLOON -> "Montgolfière : stations trop proches"; KITE -> "Cerfs-volants : fil trop long"; else -> "Téléphérique : trop loin" })
        return false
    }
    /** Ligne qui s'ouvrira au prochain trace : la couleur choisie, sinon un tram, sinon un metro. */
    fun nextLine(want: Int): Int? = want.takeIf { it >= 0 && owned(it) && line(it) == null } ?: lineFree() ?: metroFree() ?: specialFree()
    fun hubsFree() = state.hubs - state.stations.count { it.hub }
    /** Ligne tracee mais sans aucun tram : elle ne transporte personne. */
    fun bare(l: Line): Boolean { if (l.mode != Mode.TRAM && l.mode != Mode.METRO) return false; for (i in state.fleet.indices) if (state.fleet[i].line == l.id) return false; return true }
    fun lineFree(): Int? = (0 until state.lines).firstOrNull { line(it) == null }

    fun refuse(why: String, what: Gift? = null) { events += Event.Refused(why, what) }

    private fun edit(l: Line, stops: List<Int>, loop: Boolean): Boolean {
        val oldStops = l.stops; val oldLoop = l.loop; val before = bridgesUsed(); val holes = tunnelsUsed()
        l.stops = stops; l.loop = loop && stops.size >= 3
        rebuild()
        lacks(before, holes)?.let {
            l.stops = oldStops; l.loop = oldLoop
            rebuild()
            refuse(it)
            return false
        }
        prune(); follow(); if (l.loop && !oldLoop) spread(l)
        return true
    }
    /** Une boucle se ferme : ses rames tournent moitie dans un sens, moitie dans l'autre. */
    private fun spread(l: Line) { val all = state.fleet.filter { it.line == l.id }; if (all.size > 1 && all.all { it.dir >= 0 == all[0].dir >= 0 }) all.forEachIndexed { i, t -> if (i % 2 == 1) t.dir = -t.dir } }
    /** Une rame a quitte la boucle : si toutes les autres tournent du meme cote, ou presque, l'une d'elles repart dans l'autre sens. */
    private fun even(id: Int) {
        if (line(id)?.loop != true) return
        val all = state.fleet.filter { it.line == id }; val go = all.filter { it.dir >= 0 }; val back = all.filter { it.dir < 0 }
        if (abs(go.size - back.size) > 1) (if (go.size > back.size) go else back).minByOrNull { it.riders.size }?.let { it.dir = -it.dir }
    }
    /** Sens d'une rame de plus : sur une boucle, celui qui en a le moins. */
    private fun side(id: Int): Int { val all = state.fleet.filter { it.line == id }; return if (line(id)?.loop == true) (if (all.count { it.dir >= 0 } * 2 <= all.size) 1 else -1) else if (all.size % 2 == 0) 1 else -1 }
    /** Un troncon defait oublie la forme qu'on lui avait donnee. */
    private fun prune() { if (state.bends.isEmpty()) return
        val on = state.network.flatMap { l -> (0 until l.segments).map { pair(l.stops[it], l.stops[(it + 1) % l.stops.size]) } }.toHashSet(); state.bends.keys.retainAll(on) }

    /** want : couleur choisie dans la legende, si elle est libre. */
    fun open(a: Int, b: Int, want: Int = -1): Line? {
        if (a == b) return null
        val id = nextLine(want) ?: run { refuse("Toutes les lignes sont utilisées"); return null }
        if (!apart(id, a, b)) return null
        val l = Line(id, listOf(a, b), false, modeOf(id))
        val before = bridgesUsed(); val holes = tunnelsUsed()
        state.network += l
        rebuild()
        lacks(before, holes)?.let {
            state.network -= l
            rebuild()
            refuse(it)
            return null
        }
        man(l)
        follow(); events += Event.Linked(id, 2)
        return l
    }
    /** Une ligne qui s'ouvre recoit ses rames. */
    private fun man(l: Line) { val id = l.id; val a = l.stops[0]; val b = l.stops[1]
        // Sa rame, pretee a une autre ligne, revient.
        if (l.mode == Mode.METRO) state.fleet.firstOrNull { it.home == id }?.let { shift(it, id, station(a).pos) }.let { if (it == null) launch(l, a, 1, id); if (crewOf?.first == id) { refit(l, ownOf, crewOf!!.second); crewOf = null } }
        // Une motrice a chaque bout : rame indeformable de trois voitures.
        else if (units(id) > 0) staff(l)
        // Deux cabines de chaque cote, la seconde part a mi-parcours.
        else if (l.mode == Mode.CABLE) for (k in 0..3) launch(l, if (k % 2 == 0) a else b, 0).timer = (k / 2) * l.tracks[0].length / l.mode.speed / 2
        // Une ligne defaite puis retracee du meme geste retrouve ses rames et leurs wagons.
        else if (crewOf?.first == id) { crewOf!!.second.forEachIndexed { i, (locos, wagons) -> if (tramsFree() >= locos) launch(l, l.stops[i * l.stops.size / crewOf!!.second.size], 0).let { t -> t.locos = locos; t.wagons = min(wagons, wagonsFree()) } }; crewOf = null }
        else if (tramsFree() > 0) addTram(id, a)
    }
    /** La derniere ligne supprimee, telle qu'elle etait. */
    private class Fallen(val rank: Int, val line: Line, val bends: Map<Int, Int>, val crew: List<Pair<Int, Int>>, /** La rame d'origine d'un metro, avec ce qu'on y avait ajoute. */ val own: Pair<Int, Int>?)
    private var fallen: Fallen? = null
    /** La remet en place, avec ses rames et ses wagons s'ils sont encore libres. */
    fun revive(id: Int): Boolean {
        val f = fallen?.takeIf { it.line.id == id } ?: return false; val o = f.line; fallen = null
        if (line(o.id) != null || !owned(o.id) || o.stops.any { i -> state.stations.none { it.id == i } }) return false
        val l = Line(o.id, o.stops, o.loop, modeOf(o.id)); val before = bridgesUsed(); val holes = tunnelsUsed(); val was = state.bends.toMap()
        for ((k, v) in f.bends) if (k !in state.bends) state.bends[k] = v
        // A son rang d'avant : les voies voisines reprennent exactement leur dessin.
        state.network.add(f.rank.coerceIn(0, state.network.size), l); rebuild()
        lacks(before, holes)?.let { state.network -= l; state.bends.clear(); state.bends.putAll(was); rebuild(); refuse(it); return false }
        if (l.mode == Mode.TRAM) crewOf = l.id to f.crew
        man(l); crewOf = null
        if (l.mode == Mode.METRO) refit(l, f.own, f.crew)
        follow(); events += Event.Linked(l.id, l.stops.size, l.loop); return true
    }
    /** Un metro refait retrouve ce qu'on avait ajoute a sa rame, et ses renforts. */
    private fun refit(l: Line, own: Pair<Int, Int>?, crew: List<Pair<Int, Int>>) {
            own?.let { (n, w) -> state.fleet.firstOrNull { it.line == l.id && it.home == l.id }?.let { t -> if (n > t.locos) t.locos += min(n - t.locos, tramsFree()); if (w > t.wagons) t.wagons += min(w - t.wagons, wagonsFree()) } }
            crew.forEachIndexed { i, (n, w) -> if (tramsFree() >= n) launch(l, l.stops[(i + 1) * (l.stops.size - 1) / crew.size], 0).let { t -> t.locos = n; t.wagons = min(w, wagonsFree()) } }
    }

    /** Vehicules que la ville a donnes a cette ligne : chaque cadeau en ajoute. */
    private fun units(line: Int) = when (line) { BULLET -> state.bullets; TAXI -> 3 * state.taxis; MONO -> state.monos; BLIMP -> state.blimps; BALLOON -> 2 * state.balloons; KITE -> 4 * state.kites; TUK -> 4 * state.tuks; else -> 0 }
    /** Met en service ceux qui manquent, repartis entre les arrets. */
    private fun staff(l: Line) {
        var n = state.fleet.count { it.line == l.id }
        while (n < units(l.id)) {
            val t = launch(l, l.stops[(n * (l.stops.size - 1)) % l.stops.size], if (l.mode == Mode.MONORAIL) 1 else if (l.mode == Mode.SHINKANSEN) 1 else 0)
            if (l.mode == Mode.SHINKANSEN || l.mode == Mode.MONORAIL) t.locos = 2
            if (hauls(l.id) || l.id == KITE) t.timer = n * .9f
            n++
        }
    }
    /** Distances permises entre deux arrets d'une ligne. */
    fun least(line: Int) = when (line) { BULLET -> BULLET_MIN; BLIMP -> BLIMP_MIN; BALLOON -> BALLOON_MIN; else -> 0f }
    fun most(line: Int) = if (hangs(line)) CABLE_MAX else if (line == KITE) KITE_MAX else 1e9f
    private fun most(l: Line) = when (l.mode) { Mode.SHINKANSEN -> BULLET_STOPS; Mode.CABLE, Mode.DIRIGEABLE, Mode.MONTGOLFIERE -> 2; Mode.TAXI -> 4; Mode.CERFVOLANT -> 5; Mode.MONORAIL, Mode.TUKTUK -> 6; else -> 99 }
    private fun full(l: Line): Boolean {
        if (l.stops.size < most(l)) return false
        refuse(when (l.mode) { Mode.SHINKANSEN -> "Shinkansen : quatre gares au plus"; Mode.TAXI -> "Taxis : quatre arrêts au plus"; Mode.MONORAIL -> "Monorail : six arrêts au plus"; Mode.DIRIGEABLE -> "Dirigeable : deux stations"; Mode.MONTGOLFIERE -> "Montgolfière : deux stations"; Mode.CERFVOLANT -> "Cerfs-volants : cinq arrêts au plus"; Mode.TUKTUK -> "Tuk-tuks : six arrêts au plus"; else -> "Téléphérique : deux stations" })
        return true
    }

    /** Prolonge une extremite ; rejoindre l'autre bout ferme la boucle. */
    fun extend(l: Line, end: Boolean, s: Int): Boolean {
        if (l.loop || l.id == SEA || flies(l.id) || !apart(l.id, if (end) l.stops.last() else l.stops.first(), s)) return false
        val other = if (end) l.stops.first() else l.stops.last()
        val ok = if (s == other && l.stops.size >= 3) edit(l, l.stops, true)
        else if (s in l.stops || full(l)) false
        else edit(l, if (end) l.stops + s else listOf(s) + l.stops, false)
        if (ok) events += Event.Linked(l.id, l.stops.size, l.loop)
        return ok
    }

    /** Part du trace au-dessus de l'eau, en centaines d'unites. */
    private fun soaked(q: List<V2>): Float { var n = 0; for (i in 1 until q.size) { val m = (q[i].dist(q[i - 1]) / 20f).toInt() + 1; for (j in 0 until m) if (land.water(q[i - 1] + (q[i] - q[i - 1]) * (j / m.toFloat()), 0f)) n++ }; return n / 5f }
    fun insert(l: Line, seg: Int, s: Int): Boolean {
        if (s in l.stops || l.id == SEA || flies(l.id) || full(l) || !apart(l.id, l.stops[seg], s) || !apart(l.id, s, l.stops[(seg + 1) % l.stops.size])) return false
        val ok = edit(l, l.stops.toMutableList().apply { add(seg + 1, s) }, l.loop)
        if (ok) events += Event.Linked(l.id, l.stops.size)
        return ok
    }

    /** Rames, motrices et wagons, de la ligne que le doigt vient de defaire : elle les retrouve s'il la retrace avant de se lever. */
    private var crewOf: Pair<Int, List<Pair<Int, Int>>>? = null; private var ownOf: Pair<Int, Int>? = null
    fun undo(l: Line) { val c = l.id to state.fleet.filter { it.line == l.id && it.base <= 0 }.map { it.locos to it.wagons }; val own = state.fleet.firstOrNull { it.line == l.id && it.home == l.id }?.let { it.locos to it.wagons }
        if (close(l) && (l.mode == Mode.TRAM && c.second.isNotEmpty() || l.mode == Mode.METRO)) { crewOf = c; ownOf = own } }
    /** Le doigt s'est leve. */
    fun lifted() { crewOf = null }

    fun remove(l: Line, s: Int) {
        if (s !in l.stops || tied[l.id]?.first?.contains(s) == true && stuck()) return
        if (l.stops.size <= 2) { close(l); return }
        // Les deux voisines doivent pouvoir se relier : un cerf-volant ne vole pas si loin.
        val i = l.stops.indexOf(s); val n = l.stops.size
        if ((l.loop || i in 1 until n - 1) && !apart(l.id, l.stops[(i + n - 1) % n], l.stops[(i + 1) % n])) return
        if (edit(l, l.stops - s, l.loop)) events += Event.Unlinked
    }

    /** Rend a une ligne les arrets qu'un geste vient de lui retirer, avec la forme de ses troncons. */
    fun regrow(id: Int, stops: List<Int>, loop: Boolean, bends: Map<Int, Int>): Boolean {
        val l = line(id) ?: return false
        if (stops.any { s -> state.stations.none { it.id == s } }) return false
        val was = state.bends.toMap(); state.bends.putAll(bends)
        if (!edit(l, stops, loop)) { state.bends.clear(); state.bends.putAll(was); rebuild(); return false }
        events += Event.Linked(l.id, l.stops.size, l.loop); return true
    }

    /** Rouvre une boucle, sans rien retirer. */
    fun loosen(l: Line) { if (l.loop && !(tied[l.id]?.second == true && stuck()) && edit(l, l.stops, false)) events += Event.Unlinked }

    /** keep : cette ligne pourra se reprendre (revive). */
    fun close(l: Line, keep: Boolean = false): Boolean {
        if (l.id in tied && stuck()) return false
        val on = (0 until l.segments).map { pair(l.stops[it], l.stops[(it + 1) % l.stops.size]) }.toSet()
        if (keep) fallen = Fallen(state.network.indexOf(l), Line(l.id, l.stops, l.loop, l.mode), state.bends.filterKeys { it in on }, state.fleet.filter { it.line == l.id && it.base <= 0 }.map { it.locos to it.wagons }, state.fleet.firstOrNull { it.line == l.id && it.home == l.id }?.let { it.locos to it.wagons })
        state.network -= l
        state.fleet.filter { it.line == l.id }.forEach { stow(it) }
        rebuild(); prune(); follow()
        events += Event.Unlinked
        return true
    }

    /** Pose une rame sur sa ligne, la ou on l'a lachee : elle repart de ce point, ses voyageurs a bord. */
    fun place(t: Tram, p: V2) {
        val l = line(t.line) ?: return; val i = l.tracks.indices.minByOrNull { l.tracks[it].dist(p) } ?: return
        val tr = l.tracks[i]; val n = max(1, (tr.length / 5f).toInt()); val at = (0..n).minBy { tr.at(tr.length * it / n).dist(p) } * tr.length / n
        val a = l.stops[i]; val b = l.stops[(i + 1) % l.stops.size]; val ahead = t.dir >= 0; val s = if (ahead) at else tr.length - at
        t.trail.clear(); t.v = 0f; t.idle = 0f; t.timer = 0f
        t.from = if (ahead) a else b; t.to = if (ahead) b else a; t.s = s; t.stopped = false
        // Au bord d'un arret, elle s'y range et fait monter ceux qui attendent.
        if (s < 16f || s > tr.length - 16f) { if (s >= 16f) t.from = t.to; t.s = 0f; t.stopped = true; t.to = next(t, l, t.from) }
        restorePath(t)
    }

    /** Fait passer une rame d'une ligne a une autre, la ou on la lache : wagons et voyageurs restent a bord, chacun changera au prochain arret s'il le faut. */
    fun shift(t: Tram, to: Int, p: V2): Boolean {
        val l = line(to) ?: return false
        if (t.line == to || t.line >= AIR || l.id >= AIR || l.tracks.isEmpty()) return false
        val old = t.line; t.dir = side(to)
        t.line = to; place(t, p); even(old)
        return true
    }
    /** Range une rame : celle d'un metro retourne sur sa ligne, les autres en reserve. Vrai si elle est retournee sur sa ligne. */
    fun stow(t: Tram): Boolean {
        val l = line(t.home)?.takeIf { it.id != t.line }
        if (l != null) return shift(t, l.id, closest(t).pos)
        recall(t); return false
    }

    /** Le tram retourne en reserve, ses voyageurs descendent a la station la plus proche. */
    fun recall(t: Tram) {
        closest(t).let { s -> s.waiting += t.riders.filter { it != s.kind } }
        t.riders.clear()
        state.fleet -= t
        even(t.line)
    }

    /** Station la plus proche d'une rame : la, ou l'un des deux bouts du troncon. */
    fun closest(t: Tram) = station(if (t.stopped || t.path.let { it != null && t.s < it.length / 2 }) t.from else t.to)

    fun addTram(lineId: Int, near: Int? = null): Tram? {
        val l = line(lineId)?.takeIf { it.mode == Mode.TRAM || it.mode == Mode.METRO } ?: return null
        if (tramsFree() <= 0) { refuse("Aucune locomotive en réserve"); return null }
        return launch(l, near?.takeIf { it in l.stops } ?: l.stops.first(), 0)
    }

    private fun launch(l: Line, at: Int, wagons: Int, home: Int = -1): Tram {
        val t = Tram(state.nextId++, l.id, at, at, side(l.id), wagons, cargo = when (l.id) { TAXI -> Tram.CAB; BLIMP -> Tram.GONDOLA; BALLOON -> Tram.BASKET; KITE, TUK -> Tram.PAIR; else -> 0 }, home = home)
        t.to = next(t, l, at)
        restorePath(t)
        state.fleet += t
        return t
    }

    /** Reste-t-il une place pour un wagon ? Une motrice en tire trois, deux en tirent quatre. */
    fun room(t: Tram) = t.wagons < if (t.locos > 1) 4 else 3
    fun addWagon(t: Tram): Boolean {
        if (wagonsFree() <= 0) { refuse("Aucun wagon en réserve"); return false }
        if (!room(t)) { refuse(FULL, Gift.WAGON); return false }
        t.wagons++
        return true
    }

    /** Attelle une seconde motrice en queue. */
    fun addLoco(t: Tram): Boolean {
        if (t.line >= AIR || t.locos > 1) return false
        if (tramsFree() <= 0) { refuse("Aucune locomotive en réserve"); return false }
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
    /** Ceux qui n'ont plus de place descendent ; qui se trouve deja chez lui est rendu. */
    private fun spill(t: Tram) { val s = station(if (t.stopped) t.from else t.to); while (t.riders.size > t.capacity) t.riders.removeAt(t.riders.size - 1).let { if (it != s.kind) s.waiting += it } }

    /** Decroche le dernier wagon : il revient en reserve, ceux qui n'ont plus de place descendent. */
    fun dropWagon(t: Tram): Boolean {
        if (t.wagons <= t.base || t.line >= AIR) return false
        t.wagons--
        spill(t)
        return true
    }

    fun addHub(s: Station): Boolean {
        if (hubsFree() <= 0) return false
        whyNot(Gift.POLE, s)?.let { refuse(it, Gift.POLE); return false }
        s.hub = true
        return true
    }

    /** Secondes ecoulees depuis le dernier pas : a l'image, les vehicules avancent d'autant. Un pas du jeu l'annule. */
    var ahead = 0f; set(v) { field = v; net.ahead = v }
    /** Position et sens de la voiture k (0 = motrice). */
    fun car(t: Tram, k: Int): Pair<V2, V2> {
        val p = t.path ?: return station(t.from).pos to V2(1f, 0f)
        val s = (if (t.stopped || ahead == 0f) t.s else min(p.length, t.s + t.v * ahead)) - k * CAR_GAP
        if (s >= 0) return p.at(s) to p.dir(s)
        var left = -s
        for (b in t.trail) { if (left < b.length) return b.at(b.length - left) to b.dir(b.length - left); left -= b.length }
        // Voie passee inconnue (partie rouverte, rame qu'on vient de poser) : la suite s'aligne droit derriere, sans suivre le petit decalage du depart.
        val d = p.dir(0f); return p.at(0f) - d * left to d
    }

    /** Cap du prochain depart d'un bateau a quai : il vire avant de larguer, jamais en marche arriere au large. */
    fun bow(t: Tram): V2? = line(t.line)?.takeIf { t.stopped }?.let { l -> trackBetween(l, t.from, next(t, l, t.from))?.dir(0f) }

    /** Poignee au bout d'une ligne : on la tire pour prolonger ou raccourcir. */
    fun handle(l: Line, end: Boolean): V2? = l.grips.getOrNull(if (end) 1 else 0)

    companion object {
        const val DAY = 90f
        /** Axe des pistes, et distance ou les avions attendent leur depart. */
        val AXIS = V2(.7071f, -.7071f)
        const val APRON = 54f
        /** Part de chaque forme courante dans une ville. */
        private val SHARE = listOf(Place.ROND to .42f, Place.CARRE to .23f, Place.TRIANGLE to .2f, Place.LOSANGE to .15f)
        const val PATIENCE = 42f
        /** Voyageurs par seconde et par place quand la pression vaut 1 : vitesse commerciale, deux arrets et demi par voyage. */
        const val FLOW = .047f
        /** Pression au premier matin, premiere et derniere ville. */
        const val RAIL_EASY = .5f
        const val RAIL_HARD = .92f
        const val ROAD_EASY = .28f
        const val ROAD_HARD = .48f
        /** Aller-retour d'une voiture sur une route directe, arret compris. */
        const val ROUND_TRIP = 10f
        /** Villes ou le site aide ou gene plus que son rang ne le dit : mesure en parties jouees. */
        private val RAILS = mapOf("paris" to .95f, "londres" to 1.11f, "sanfrancisco" to .84f, "petersbourg" to .97f, "istanbul" to .91f, "tokyo" to .93f, "hongkong" to 1.09f)
        /** Villes dont le caractere pese plus, ou moins, que leur rang : mesure de meme. */
        private val EASE = mapOf("budapest" to .93f, "lasvegas" to .85f, "jaipur" to .88f, "osaka" to .88f, "istanbul" to .77f, "tokyo" to .84f, "petersbourg" to .9f)
        private val TRIM = mapOf("geneve" to .9f, "sanfrancisco" to .87f, "hongkong" to .82f, "lecaire" to .92f, "jaipur" to .94f, "rio" to .9f)
        /** Au-dela, la ville ne pousse plus que lentement : toujours de quoi relier, sans presser. */
        const val CALM_STATIONS = 30; const val CALM_HOUSES = 34
        const val MAX_STATIONS = 42
        const val SETTLE = 20f
        const val LASTING = "Mode expert : ce qui est tracé reste"
        /** La ville d'une partie perdue, en partie libre : memes voies, memes stations, tout le materiel et plus d'alerte. */
        fun freed(s: GameState, json: kotlinx.serialization.json.Json): GameState {
            val o = json.encodeToJsonElement(GameState.serializer(), s) as kotlinx.serialization.json.JsonObject; fun b(x: Boolean) = kotlinx.serialization.json.JsonPrimitive(x)
            return json.decodeFromJsonElement(GameState.serializer(), kotlinx.serialization.json.JsonObject(o + mapOf("free" to b(true), "hard" to b(false)))).also(::release)
        }
        /** Une partie perdue devient libre : rien n'y deborde plus, et la reserve s'ouvre en grand. */
        fun release(s: GameState) = s.run {
            phase = Phase.PLAY; fatal = -1; gifts = emptyList(); novelty = null; book.clear()
            for (x in stations) { x.overload = 0f; while (x.waiting.size > 6) x.waiting.removeAt(x.waiting.size - 1) }
            for (x in shops) { x.overload = 0f; x.pins = min(x.pins, SHOP_ROOM) }
            bridges = 99; tunnels = 99
            if (road) { roadStock = 900; highwayStock = max(12, highwayStock); roundStock = max(20, roundStock); lightStock = max(20, lightStock) }
            else { lines = TRAMS; trams = max(40, trams); wagons = max(60, wagons); hubs = 30; airports = 6; planes = FLIGHTS.size }
        }
        fun of(game: Game, city: String, seed: Long, layout: Long = seed, free: Boolean = false, daily: Int = 0, twist: Twist? = null, hard: Boolean = false) = Sim(city, seed, layout, free, game == Game.ROAD, daily = daily, twist = twist, hard = hard)
        const val ACCEL = 110f
        const val CAR_GAP = 41f
        const val BULLET_STOPS = 4
        /** Sous cette distance, une voie passe sous la station. */
        const val TOUCH = 26f
        const val BULLET_MIN = 280f
        const val CABLE_MAX = 420f
        const val BLIMP_MIN = 420f
        const val BERTH = 80f
        const val BALLOON_MIN = 300f
        const val KITE_MAX = 380f
        /** Voyageurs transportes pour ouvrir l'aeroport, et distance minimale entre deux aeroports. */
        const val AIRPORT_AT = 240
        /** Voyageurs a transporter jusqu'au prochain avion : les deux premiers aeroports, le troisieme vers 700, le dernier vers 1 500. */
        fun flightGap(airports: Int) = if (airports == 0) AIRPORT_AT else if (airports < 3) 460 else 800
        const val AIRPORTS = 4
        const val PLANES = 3
        const val AIR_GAP = 280f
        const val FULL = "Train complet : ajoute une locomotive"
        const val HIGHWAY_MIN = 150f
        const val HANDLE = 44f
        /** Rayon de tous les virages du plan. */
        const val RADIUS = 38f
        const val LANE = 13f
        const val GRID = Cell.SIZE
        /** Voitures par maison ; demandes qu'un batiment supporte. */
        const val CARS = 2
        /** Taxis par garage ; distance d'un trajet a velo. */
        const val CABS = 3
        const val RIDE = 230f
        /** Place a laisser devant soi avant de partir. */ const val START = 22f; /** Elan au depart. */ const val GO = 40f
        /** Maisons par batiment dans un quartier normal. */
        const val QUARTER = 6f
        const val SHOP_ROOM = 8
        const val MAX_SHOPS = 8
        const val MAX_HOUSES = 46
        /** Heures de pointe, en part de la journee. */
        val RUSH = listOf(.08f..(.3f), .62f..(.8f))
        /** Teintes des quartiers, dans la palette des lignes. */
        val TOWN = intArrayOf(0, 1, 2, 4, 5)
        /** Troncons de route par renfort, puis chaque soir. */
        const val ROADS_START = 26
        const val ROADS = 20
        const val ROADS_DAILY = 14
        private val TURN = floatArrayOf(0f, 1f, 2.6f, 7f, 10f)
        const val CHANGE = 1.6f
        const val INF = 1e6f
    }
}
