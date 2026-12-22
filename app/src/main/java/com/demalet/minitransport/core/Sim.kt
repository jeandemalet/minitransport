package com.demalet.minitransport.core

import kotlin.math.*
import kotlin.random.Random

/** Moteur du jeu, sans Android : avance par pas fixes et se teste sur ordinateur. */
class Sim(val state: GameState) {
    val city = city(state.city)
    val land = city.terrain(state.layout)
    val events = ArrayList<Event>()
    private var cost: Map<Int, FloatArray> = emptyMap()
    private val rng get() = Random(state.seed++ * 7919 + 17)

    init {
        rebuild()
        state.fleet.forEach { restorePath(it) }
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
    }

    fun room(s: Station) = if (s.hub) 18 else 7

    private fun endDay() {
        state.day++
        state.time = state.day * DAY
        state.trams++
        // Le materiel s'ouvre peu a peu : lignes, trams et ponts d'abord, wagons au deuxieme soir, poles au quatrieme.
        val pool = mutableListOf(Gift.PONT, Gift.TRAM)
        if (state.day >= 2) pool += Gift.WAGON
        if (state.day >= 4) pool += Gift.POLE
        val first = if (state.lines < LINE_COLORS.size && (state.day == 1 || state.day % 2 == 0)) Gift.LIGNE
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
        when (g) {
            Gift.LIGNE -> state.lines++
            Gift.TRAM -> state.trams++
            Gift.WAGON -> state.wagons++
            Gift.PONT -> state.bridges += 2
            Gift.POLE -> state.hubs++
        }
        state.gifts = emptyList()
        state.phase = Phase.PLAY
        events += Event.GiftTaken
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
            if (t.idle < .5f) return
            t.before = t.path?.takeIf { it.pts.last().dist(s.pos) < 3f }
            t.to = n
            restorePath(t)
            t.stopped = false; t.s = 0f; t.v = 0f; t.idle = 0f
            return
        }
        val p = t.path ?: return
        val target = min(l.mode.speed, sqrt(2 * ACCEL * max(0f, p.length - t.s)) + 7f)
        t.v = min(target, t.v + ACCEL * dt)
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
            state.delivered++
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
    private fun hop(a: Int, b: Int) = .6f + station(a).pos.dist(station(b).pos) / 130f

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
                for (n in around(l, s)) relax(c.getValue(key(l.id, n)), hop(s, n))
                for (m in state.network) if (m.id != l.id && s in m.stops) relax(c.getValue(key(m.id, s)), CHANGE)
            }
        }
        cost = c
    }

    private fun along(l: Line, s: Int, n: Int, k: Place) = hop(s, n) + (cost[key(l.id, n)]?.get(k.ordinal) ?: INF)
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
    private var taken: Map<Int, IntArray> = emptyMap()

    private fun rebuild() {
        val shared = HashMap<Pair<Int, Int>, MutableList<Int>>()
        for (l in state.network) for (i in 0 until l.segments) {
            val a = l.stops[i]; val b = l.stops[(i + 1) % l.stops.size]
            shared.getOrPut(min(a, b) to max(a, b)) { mutableListOf() } += l.id
        }
        // Direction deja prise a chaque arret : deux lignes evitent de partir l'une sur l'autre.
        val ports = HashMap<Int, IntArray>()
        fun port(s: Int) = ports.getOrPut(s) { IntArray(8) }
        val chosen = HashMap<Pair<Int, Int>, List<V2>>()
        for (l in state.network) {
            val n = l.stops.size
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
            l.grips = if (l.loop || l.tracks.isEmpty()) emptyList() else listOf(false, true).map { end ->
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

    fun bridgesUsed() = state.network.sumOf { l -> l.bridges.count { it } }
    fun bridgesFree() = state.bridges - bridgesUsed()
    fun tramsFree() = state.trams - state.fleet.size
    fun wagonsFree() = state.wagons - state.fleet.sumOf { it.wagons }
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
        val id = want.takeIf { it in 0 until state.lines && line(it) == null } ?: lineFree() ?: run { refuse("Toutes les lignes sont utilisées"); return null }
        val l = Line(id, listOf(a, b))
        val before = bridgesUsed()
        state.network += l
        rebuild()
        if (bridgesUsed() > state.bridges && bridgesUsed() > before) {
            state.network -= l
            rebuild()
            refuse("Plus de pont disponible")
            return null
        }
        if (tramsFree() > 0) addTram(id, a)
        events += Event.Linked(id, 2)
        return l
    }

    /** Prolonge une extremite ; rejoindre l'autre bout ferme la boucle. */
    fun extend(l: Line, end: Boolean, s: Int): Boolean {
        if (l.loop) return false
        val other = if (end) l.stops.first() else l.stops.last()
        val ok = if (s == other && l.stops.size >= 3) edit(l, l.stops, true)
        else if (s in l.stops) false
        else edit(l, if (end) l.stops + s else listOf(s) + l.stops, false)
        if (ok) events += Event.Linked(l.id, l.stops.size, l.loop)
        return ok
    }

    fun insert(l: Line, seg: Int, s: Int): Boolean {
        if (s in l.stops) return false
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
        val l = line(lineId) ?: return null
        if (tramsFree() <= 0) { refuse("Aucun tram en réserve"); return null }
        val at = near?.takeIf { it in l.stops } ?: l.stops.first()
        val t = Tram(state.nextId++, lineId, at, at, if (state.fleet.count { it.line == lineId } % 2 == 0) 1 else -1)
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
        const val HANDLE = 44f
        /** Rayon de tous les virages du plan. */
        const val RADIUS = 38f
        const val LANE = 13f
        const val GRID = 20f
        private val TURN = floatArrayOf(0f, 1f, 2.6f, 7f, 10f)
        const val CHANGE = 1.6f
        const val INF = 1e6f
    }
}
