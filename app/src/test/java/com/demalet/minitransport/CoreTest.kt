package com.demalet.minitransport

import com.demalet.minitransport.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.*

class CoreTest {
    private val dt = 1 / 30f

    /** Joueur automatique simple : relie tout et place ce qu'il recoit. Passif, il ne trace qu'une ligne au debut. */
    private class Bot(val s: Sim, val active: Boolean = true, val modes: Boolean = true) {
        val st get() = s.state

        fun act() {
            if (st.phase == Phase.CHOICE) {
                val cut = s.bridgesFree() <= 0 && st.stations.any { x -> st.network.none { x.id in it.stops } }
                val order = listOf(Gift.LIGNE, Gift.METRO, Gift.AVION, Gift.TRAM, Gift.WAGON, Gift.BUS, Gift.FERRY, Gift.AUTOROUTE, Gift.POLE, Gift.ROUTE, Gift.ROND, Gift.PONT)
                s.choose((if (cut) listOf(Gift.PONT) + order else order).first { it in st.gifts })
                return
            }
            if (!active) {
                if (st.network.isEmpty()) {
                    val i = st.stations.map { it.id }
                    s.open(i[0], i[1])?.let { l -> s.extend(l, true, i[2]) }
                }
                return
            }
            for (x in st.stations) if (st.network.none { x.id in it.stops && it.mode == Mode.TRAM }) connect(x)
            if (modes) others()
            if (s.lineFree() != null && s.tramsFree() > 0 && st.stations.size >= 5) secondLine()
            fun load(l: Line) = l.stops.sumOf { s.station(it).waiting.size } / (1f + st.fleet.filter { it.line == l.id }.sumOf { 1 + it.wagons })
            val trams = st.network.filter { it.mode == Mode.TRAM }
            while (s.tramsFree() > 0 && trams.isNotEmpty()) if (s.addTram(trams.maxBy { load(it) }.id) == null) break
            while (s.wagonsFree() > 0) {
                val t = st.fleet.filter { it.wagons < 3 && it.line < AIR }.maxByOrNull { it.riders.size - it.wagons * 6 } ?: break
                s.addWagon(t)
            }
            while (s.hubsFree() > 0) if (!s.addHub(st.stations.filter { !it.hub }.maxBy { it.waiting.size })) break
        }

        /** Bus la ou ca deborde, metro et avion entre les stations chargees et eloignees. */
        private fun others() {
            val full = st.stations.sortedByDescending { it.waiting.size + it.overload * 10 }
            // Chaque maison isolee est raccordee a son batiment, au plus court.
            for (h in st.houses) st.shops.filter { it.color == h.color }.minByOrNull { it.pos.dist(h.pos) }?.let { x -> if (s.net.length(h.cell, x.cell) >= 1e9f) link(s, h.cell, x.cell) }
            for (x in st.shops) if (!s.net.touches(x.cell)) st.houses.filter { it.color == x.color }.minByOrNull { it.pos.dist(x.pos) }?.let { link(s, it.cell, x.cell) }
            if (s.busFree() > 0 && s.roadsFree() > 30) st.stations.sortedByDescending { it.waiting.size }.take(4).let { l -> for (b in l.drop(1)) if (s.road(l[0].id, b.id) == null) pave(s, l[0].id, b.id) }
            if (s.portsFree() > 0) {
                val ports = st.stations.filter { it.port }
                if (ports.isEmpty()) s.shores().maxByOrNull { (a, b) -> a.waiting.size + b.waiting.size }?.let { (a, b) -> s.addPort(a); s.addPort(b) }
                else full.firstOrNull { x -> !x.port && ports.any { p -> s.shores().any { (a, b) -> a === x && b === p || a === p && b === x } } }?.let { s.addPort(it) }
            }
            if (s.highwaysFree() > 0) full.firstOrNull { s.onRoad(it.id) }?.let { a ->
                st.stations.filter { it.kind != a.kind && it.pos.dist(a.pos) in 260f..620f }.maxByOrNull { it.waiting.size }?.let { b -> s.addHighway(Cell.of(a.pos), Cell.of(b.pos)) }
            }
            if (s.roundsFree() > 0) st.roads.flatMap { Cell.ends(it).toList() }.distinct().firstOrNull { s.net.crossing(it) }?.let { s.addRound(it) }
            full.firstOrNull { s.onRoad(it.id) }?.let { x -> while (s.busFree() > 0) if (s.addBus(x.id) == null) break }
            if (full[0].waiting.size > 6 && st.buses.none { it.home == full[0].id }) s.callBus(full[0].id)
            s.metroFree()?.let { m ->
                val picks = full.take(6).toMutableList()
                val a = picks.removeAt(0); val b = picks.minBy { it.pos.dist(a.pos) }; picks -= b
                s.open(a.id, b.id, m)?.let { l -> while (picks.isNotEmpty()) { val e = s.station(l.stops.last()).pos; val n = picks.minBy { it.pos.dist(e) }; picks -= n; s.extend(l, true, n.id) } }
            }
            if (s.airFree() > 0) {
                val near = st.stations.filter { it.air }
                full.firstOrNull { x -> !x.air && (near.isEmpty() && full.any { it.pos.dist(x.pos) > 450f } || near.isNotEmpty() && near.all { it.pos.dist(x.pos) > 420f }) }?.let { s.addAirport(it) }
            }
        }

        private fun secondLine() {
            val a = st.stations.maxBy { it.waiting.size }
            val b = st.stations.filter { it !== a && it.kind != a.kind }.minByOrNull { it.pos.dist(a.pos) } ?: return
            val l = s.open(a.id, b.id) ?: return
            st.stations.filter { it.id !in l.stops && it.kind != a.kind && it.kind != b.kind }
                .sortedBy { it.pos.dist(b.pos) }.take(2).forEach { s.extend(l, true, it.id) }
        }

        private fun connect(x: Station) {
            if (s.lineFree() != null && st.network.count { it.mode == Mode.TRAM } < 1 + st.stations.size / 5) {
                val o = st.stations.filter { it !== x }.sortedBy { it.pos.dist(x.pos) + if (it.kind == x.kind) 200 else 0 }
                for (b in o.take(3)) if (s.open(b.id, x.id, s.lineFree()!!) != null) return
            }
            val opts = ArrayList<Pair<Float, () -> Boolean>>()
            for (l in st.network) if (l.mode == Mode.TRAM) {
                val pen = l.stops.size * 9f
                if (!l.loop) {
                    opts += (x.pos.dist(s.station(l.stops.last()).pos) + pen) to { s.extend(l, true, x.id) }
                    opts += (x.pos.dist(s.station(l.stops.first()).pos) + pen) to { s.extend(l, false, x.id) }
                }
                for (i in 0 until l.segments) {
                    val a = s.station(l.stops[i]).pos
                    val b = s.station(l.stops[(i + 1) % l.stops.size]).pos
                    opts += (a.dist(x.pos) + b.dist(x.pos) - a.dist(b) + pen) to { s.insert(l, i, x.id) }
                }
            }
            for (o in opts.sortedBy { it.first }.take(6)) if (o.second()) return
        }
    }

    companion object {
        /** Route la moins chere entre deux carreaux : l'existant est presque gratuit, l'eau tres chere. */
        fun link(s: Sim, from: Int, to: Int): Boolean {
            val d = hashMapOf(from to 0f); val up = HashMap<Int, Int>()
            val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second }); q += from to 0f
            val shut = s.state.shops.flatMap { it.covers }.toSet()
            while (q.isNotEmpty()) {
                val (c, l) = q.poll()!!
                if (c == to) break
                if (l > d.getValue(c) || c != from && c in s.net.dead) continue
                for (y in -1..1) for (x in -1..1) {
                    val n = c + y * 64 + x
                    if (n == c || n % 64 !in 1..39 || n / 64 !in 1..21 || !Cell.next(c, n) || n in shut) continue
                    val m = l + if (s.net.has(c, n)) .1f else (if (x != 0 && y != 0) 1.2f else 1f) + (if (s.land.water(Cell.pos(n), 4f)) 6f else 0f)
                    if (m < (d[n] ?: 1e9f)) { d[n] = m; up[n] = c; q += n to m }
                }
            }
            val way = generateSequence(to) { up[it] }.toList().reversed()
            if (way.first() != from || way.zipWithNext().count { (x, y) -> !s.net.has(x, y) } > s.roadsFree()) return false
            return way.zipWithNext().all { (x, y) -> s.addRoad(x, y) }
        }
        /** Route directe entre deux stations, si la reserve suffit et sans traverser l'eau. */
        fun pave(s: Sim, a: Int, b: Int): Boolean {
            val end = Cell.of(s.station(b).pos)
            val way = generateSequence(Cell.of(s.station(a).pos)) { if (it == end) null else Cell.toward(it, end) }.toList()
            if (way.zipWithNext().count { (x, y) -> !s.net.has(x, y) } > s.roadsFree()) return false
            if (way.zipWithNext().any { (x, y) -> (0..4).any { s.land.water(Cell.pos(x) + (Cell.pos(y) - Cell.pos(x)) * (it / 4f), 4f) } }) return false
            return way.zipWithNext().all { (x, y) -> s.addRoad(x, y) }
        }
    }

    private fun play(city: String, seed: Long, active: Boolean, days: Int = 40, modes: Boolean = true): Sim {
        val s = Sim(city, seed)
        val b = Bot(s, active, modes)
        var n = 0
        while (s.state.phase != Phase.OVER && s.state.day < days) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.step(dt)
            s.events.clear()
        }
        return s
    }

    @Test fun balance() {
        val problems = ArrayList<String>()
        for (c in CITIES) {
            val good = (1L..9).map { play(c.id, it, true) }
            val lazy = (1L..9).map { play(c.id, it, false) }
            val d = good.map { it.state.day }.sorted()
            val z = lazy.map { it.state.day }.sorted()
            val old = (1L..9).map { play(c.id, it, true, modes = false).state.day }.sorted()
            println("MODES ${c.name} sans=$old avec=$d")
            println("BAL ${c.name} actif=$d v=${good.map { it.state.delivered }.sorted()} passif=$z v=${lazy.map { it.state.delivered }.sorted()}")
            if (d[2] < 3) problems += "${c.name} : trop dur au debut"
            if (d[4] < z[4] + 2) problems += "${c.name} : jouer ne paie pas assez"
            if (d.last() >= 40) problems += "${c.name} : la difficulte ne gagne jamais"
        }
        assertTrue(problems.toString(), problems.isEmpty())
    }

    @Test fun cameraRoundTrip() {
        val c = Camera().apply { w = 3120f; h = 1440f; scale = 1.8f }
        for (up in listOf(false, true)) {
            c.upright = up; c.oy = 40f
            val g = c.world(c.sx(V2(300f, 700f)), c.sy(V2(300f, 700f)))
            assertEquals(300f, g.x, .1f)
            assertEquals(700f, g.y, .1f)
        }
    }

    /** Chaque tirage de chaque ville est jouable : assez de terre, trois stations au sec, reliables avec les ponts de depart. */
    @Test fun everyDrawIsPlayable() {
        val bad = ArrayList<String>()
        for (c in CITIES) {
            val seen = HashSet<String>()
            for (k in 1L..300) {
                val s = Sim(c.id, k)
                val t = s.land
                val spots = (4..15).flatMap { x -> (2..7).map { y -> V2(x * 100f - 150f, y * 100f) } }
                val dry = spots.count { !t.water(it, 34f) } / spots.size.toFloat()
                val st = s.state.stations
                if (dry < .5f) bad += "${c.name} $k : terre $dry"
                if (st.any { t.water(it.pos, 20f) } || st.any { a -> st.any { it !== a && it.pos.dist(a.pos) < 100f } }) bad += "${c.name} $k : depart"
                val l = s.open(st[0].id, st[1].id)
                if (l == null || !s.extend(l, true, st[2].id)) bad += "${c.name} $k : trop peu de ponts"
                seen += (t.rivers.map { it.pts } + t.lakes).joinToString { r -> r.joinToString { "${it.x.toInt()},${it.y.toInt()}" } }
            }
            println("TIRAGES ${c.name} : ${seen.size} reliefs differents sur 300")
            if (seen.size < 200) bad += "${c.name} : trop peu varie"
        }
        assertTrue(bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    /** Aucun troncon droit hors des angles du plan (0, 45, 90 degres), voies paralleles comprises. */
    @Test fun linesFollowTheGrid() {
        for (seed in 1L..6) {
            val s = play("brisemer", seed, true, 6)
            for (l in s.state.network) if (l.id < AIR) for (t in l.tracks) for (i in 1 until t.pts.size) {
                val d = t.pts[i] - t.pts[i - 1]
                if (d.len < 12f) continue
                val a = Math.toDegrees(atan2(d.y, d.x).toDouble()) / 45
                assertEquals("angle", Math.rint(a), a, .03)
            }
        }
    }

    @Test fun editing() {
        val s = Sim("brisemer", 4)
        s.state.bridges = 99
        val (a, b, c) = s.state.stations.map { it.id }
        val l = s.open(a, b)!!
        assertEquals(1, s.state.fleet.size)
        assertTrue(s.extend(l, true, c))
        assertTrue(s.extend(l, true, a))
        assertTrue(l.loop)
        repeat(1800) { s.step(dt) }
        assertTrue(s.state.delivered > 0)
        s.remove(l, c)
        assertFalse(l.loop)
        assertEquals(2, l.stops.size)
        repeat(300) { s.step(dt) }
        s.remove(l, a)
        assertTrue(s.state.network.isEmpty())
        assertTrue(s.state.fleet.isEmpty())
    }

    @Test fun bridgesAreLimited() {
        val s = Sim("hautelune", 2)
        s.state.bridges = 0
        s.state.stations += Station(900, Place.LOSANGE, 200f, 440f, 0f)
        s.state.stations += Station(901, Place.ROND, 1400f, 440f, 0f)
        assertNull(s.open(900, 901))
        assertTrue(s.events.last() is Event.Refused)
        assertTrue(s.state.network.isEmpty())
        s.state.bridges = 1
        assertNotNull(s.open(900, 901))
        assertEquals(1, s.bridgesUsed())
    }

    /** Le bus transporte sans aucune ligne, et repond a l'appel. */
    /** Quatre stations espacees, des routes en etoile, aucune ligne. */
    private fun village(): Sim {
        val s = Sim("rocval", 3)
        s.state.stations.clear(); s.state.nextStation = 1e9f; s.state.nextHouse = 1e9f
        s.state.roadStock = 90
        for ((i, k) in listOf(Place.ROND, Place.CARRE, Place.TRIANGLE, Place.LOSANGE).withIndex()) s.state.stations += Station(900 + i, k, 160f + 160f * (i % 2), 320f + 160f * (i / 2), 0f)
        for (i in 1..3) assertTrue(pave(s, 900, 900 + i))
        return s
    }

    @Test fun busWorksAlone() {
        val s = village()
        s.state.busStock = 1
        val a = s.station(900); val o = s.station(901)
        val b = s.addBus(a.id)!!
        assertNull("un seul bus en reserve", s.addBus(a.id))
        a.waiting.clear(); repeat(4) { a.waiting += o.kind }
        repeat(1200) { s.step(dt) }
        assertTrue("le bus livre", s.state.delivered >= 4)
        assertTrue(s.callBus(o.id))
        repeat(600) { s.step(dt) }
        assertEquals(o.id, b.home)
    }

    /** Un batiment, quatre maisons : les voitures partent seules, se suivent sans se toucher, rentrent. */
    @Test fun townTraffic() {
        val s = village()
        val x = Shop(500, 0, Cell.of(V2(520f, 400f)), 0, 0f); s.state.shops += x
        for (i in 0..3) { s.state.houses += House(510 + i, 0, Cell.of(V2(200f + 80f * i, 600f)), 0f); repeat(2) { s.state.cars += Car(600 + 2 * i + it, 510 + i) } }
        val g = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        for (h in g.state.houses) assertTrue(link(g, h.cell, x.cell))
        g.state.shops[0].pins = 7
        var most = 0
        repeat(2400) {
            // Le debit est teste ici : ni defaite, ni fin de journee.
            g.state.time = 0f
            g.state.shops[0].overload = 0f
            g.step(dt)
            val run = g.state.cars.filter { !it.stopped }; most = max(most, run.size)
            for (c in run) for (d in run) if (c.id < d.id && c.stuck < 6f && d.stuck < 6f && c.i > 0 && d.i > 0 && c.way[c.i] == d.way[d.i] && c.way[c.i + 1] == d.way[d.i + 1]) assertTrue("collision", abs(c.s - d.s) > 9f)
        }
        assertTrue("du trafic : $most", most >= 4)
        assertTrue("livres ${g.state.delivered}", g.state.delivered >= 12)
        // Route coupee en pleine course : tout le monde rentre, plus personne ne roule.
        for (k in g.state.roads.toList()) Cell.ends(k).let { (a, b) -> g.dropRoad(a, b) }
        repeat(200) { g.step(dt) }
        assertTrue(g.state.cars.all { g.atHome(it) })
        assertEquals(g.state.roadStock, g.roadsFree())
        assertFalse("pas de route sous un batiment", g.addRoad(x.cell, x.covers[1]))
    }

    @Test fun wagonsSlowTheLoco() {
        fun lap(w: Int): Float {
            val s = Sim("rocval", 3)
            s.state.stations.clear(); s.state.nextStation = 1e9f; s.state.wagons = 3
            s.state.stations += Station(900, Place.ROND, 200f, 440f, 0f); s.state.stations += Station(901, Place.ROND, 600f, 440f, 0f)
            s.open(900, 901)
            val t = s.state.fleet[0]
            repeat(w) { assertTrue(s.addWagon(t)) }
            var n = 0
            while (t.from == 900) { s.step(dt); n++ }
            repeat(w) { assertTrue(s.dropWagon(t)) }
            assertFalse(s.dropWagon(t)); assertEquals(3, s.wagonsFree())
            return n * dt
        }
        assertTrue(lap(3) > lap(0) * 1.15f)
    }

    @Test fun twoLocosPullEverything() {
        val s = Sim("rocval", 3)
        s.state.wagons = 9; s.state.trams = 3
        val (a, b) = s.state.stations.map { it.id }
        s.state.bridges = 9
        s.open(a, b)
        val t = s.state.fleet[0]
        repeat(3) { assertTrue(s.addWagon(t)) }
        assertFalse("trois wagons par motrice", s.addWagon(t))
        assertTrue(t.load > 0)
        assertTrue(s.addLoco(t)); assertFalse(s.addLoco(t))
        assertEquals(1, s.tramsFree()); assertEquals(0, t.load)
        assertTrue(s.addWagon(t)); assertEquals(36, t.capacity)
        assertTrue(t.engine(5)); assertFalse(t.engine(4))
        // La queue de la rame reste sur les voies.
        repeat(2000) { s.step(dt); for (k in 0 until t.cars) { val p = s.car(t, k).first; if (t.trail.size >= 2) assertTrue("queue hors voie", s.state.network[0].tracks.minOf { it.dist(p) } < 6f) } }
        repeat(30) { t.riders += Place.LOSANGE }
        assertTrue(s.dropLoco(t))
        assertEquals(3, t.wagons); assertTrue(t.riders.size <= t.capacity); assertEquals(6, s.wagonsFree())
    }

    @Test fun ferryFollowsTheWater() {
        var tried = 0
        for (c in CITIES) for (k in 1L..12) {
            val s = play(c.id, k, true, 4)
            if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first())
            if (s.state.stations.any { it.port }) { s.line(SEA)?.let { l -> tried++
                for (t in l.tracks) for (p in t.samples(6f)) assertTrue("${c.name} $k : a terre", s.land.water(p, 12f)) }; continue }
            val (a, b) = s.shores().firstOrNull() ?: continue
            s.state.ports = 2
            assertTrue(s.addPort(a)); assertTrue(s.addPort(b)); tried++
            for (t in s.line(SEA)!!.tracks) for (p in t.samples(6f)) assertTrue("${c.name} $k : a terre", s.land.water(p, 12f))
            assertEquals(18, s.state.fleet.last().capacity)
        }
        println("FERRY essaye sur $tried parties"); assertTrue(tried > 60)
    }

    @Test fun highwayIsFasterAndCrossesWater() {
        val s = village()
        s.state.stations += Station(910, Place.CROIX, 160f, 760f, 0f)
        val a = Cell.of(s.station(900).pos); val b = Cell.of(s.station(910).pos)
        assertFalse("rien en reserve", s.addHighway(a, b))
        s.state.highwayStock = 1
        val bridges = s.bridgesUsed()
        assertTrue(s.addHighway(a, b)); assertEquals(bridges, s.bridgesUsed())
        val far = Sim("rocval", 3).apply { state.nextHouse = 1e9f; state.roadStock = 1; state.highwayStock = 1
            state.shops += Shop(500, 0, Cell.of(V2(400f, 720f)), 0, 0f, pins = 2); state.houses += House(510, 0, Cell.of(V2(400f, 200f)), 0f)
            state.cars += Car(511, 510) }
        assertTrue(far.addHighway(far.state.houses[0].cell, far.state.shops[0].cell))
        repeat(420) { far.step(dt) }
        assertTrue("livre par l'autoroute", far.state.delivered >= 1)
        // Le bus l'emprunte, et se laisse rappeler en plein milieu.
        s.state.busStock = 1; s.addBus(900); assertTrue(s.callBus(910)); repeat(45) { s.step(dt) }
        assertTrue(s.callBus(901)); repeat(600) { s.step(dt) }
        assertEquals(901, s.state.buses[0].from)
        s.state.roundStock = 1; assertTrue(s.addRound(a)); assertFalse(s.net.crossing(a))
        s.dropHighway(s.state.highways[0]); assertEquals(1, s.highwaysFree())
        repeat(300) { s.step(dt) }
    }

    @Test fun freePlayNeverEnds() {
        val s = Sim("brisemer", 3, free = true)
        repeat((Sim.DAY * 12 / dt).toInt()) { s.step(dt); s.events.clear() }
        assertEquals(Phase.PLAY, s.state.phase)
        assertTrue(s.state.day >= 11)
        assertTrue(s.state.stations.all { it.waiting.size <= 21 })
    }

    @Test fun metroNeedsNoBridge() {
        val s = Sim("hautelune", 2)
        s.state.bridges = 0; s.state.metros = 1
        s.state.stations += Station(900, Place.LOSANGE, 200f, 440f, 0f)
        s.state.stations += Station(901, Place.ROND, 1400f, 440f, 0f)
        val trams = s.tramsFree()
        val l = s.open(900, 901, TRAMS)!!
        assertEquals(Mode.METRO, l.mode)
        assertEquals(0, s.bridgesUsed())
        assertEquals("la rame ne prend pas un tram", trams, s.tramsFree())
        assertEquals("ni un wagon", 1, s.wagonsFree())
        s.station(900).waiting += Place.ROND
        repeat(900) { s.step(dt) }
        assertTrue(s.state.delivered > 0)
        s.close(l)
        assertEquals(trams, s.tramsFree())
        assertNotNull(s.metroFree())
    }

    @Test fun airportOpensWithTravellers() {
        val s = Sim("rocval", 5)
        val far = Station(901, Place.ETOILE, 1400f, 700f, 0f)
        s.state.stations += Station(900, Place.LOSANGE, 200f, 300f, 0f)
        s.state.stations += far
        s.state.delivered = Sim.AIRPORT_AT - 1
        val (a, b) = s.state.stations.map { it.id }
        s.open(a, b)
        repeat(1200) { s.step(dt) }
        assertEquals(2, s.state.airports)
        assertTrue(s.addAirport(s.station(900)))
        assertFalse("jamais deux fois la meme station", s.addAirport(s.station(900)))
        assertNull(s.line(AIR))
        assertTrue(s.addAirport(far))
        s.station(900).waiting += Place.ETOILE
        val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        repeat(900) { r.step(dt) }
        assertTrue("l'avion emmene le voyageur", Place.ETOILE !in r.station(900).waiting)
    }

    /** Partie avancee, pour regarder l'affichage sur l'emulateur. */
    @Test fun demoState() {
        val s = Sim("brisemer", 9)
        val b = Bot(s)
        var n = 0
        while (s.state.day < 6 && s.state.phase != Phase.OVER || s.state.phase == Phase.CHOICE) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.step(dt)
        }
        while (s.line(AIR) == null && s.state.phase != Phase.OVER) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.step(dt)
        }
        repeat(150) { s.step(dt) }
        // Une fin de journee avec nouveaute, pour regarder ce menu.
        val g = Sim("rocval", 4)
        val h = Bot(g)
        while (g.state.novelty == null) { if (n++ % 45 == 0 || g.state.phase == Phase.CHOICE) h.act(); g.step(dt) }
        File("build").mkdirs()
        File("build/demo2.json").writeText(Json.encodeToString(g.state))
        File("build/demo.json").writeText(Json.encodeToString(s.state))
    }

    @Test fun saveAndResume() {
        val s = play("valcombe", 3, true, 3)
        val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        val before = r.state.delivered
        if (r.state.phase == Phase.CHOICE) r.choose(r.state.gifts.first())
        repeat(900) { r.step(dt) }
        assertTrue(r.state.delivered > before)
    }

    @Test fun music() {
        val synth = Synth()
        val cond = Conductor(synth)
        val s = Sim("brisemer", 7)
        val b = Bot(s)
        val block = FloatArray(960)
        val pcm = ByteArrayOutputStream()
        var peak = 0f
        var sum = 0.0
        var n = 0
        repeat(100 * 90) { k ->
            if (k % 90 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.step(.01f)
            s.events.forEach(cond::on)
            s.events.clear()
            cond.tick(.01f, s.state.network.size, true)
            synth.render(block)
            for (x in block) {
                assertTrue(x.isFinite())
                peak = max(peak, abs(x)); sum += x * x; n++
                val v = (x * 32767).toInt()
                pcm.write(v and 255); pcm.write(v shr 8 and 255)
            }
        }
        println("SON crete=$peak rms=${sqrt(sum / n)}")
        val d = pcm.toByteArray()
        File("build").mkdirs()
        DataOutputStream(File("build/musique.wav").outputStream().buffered()).use { o ->
            fun i(v: Int) = o.writeInt(Integer.reverseBytes(v))
            fun h(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            o.writeBytes("RIFF"); i(36 + d.size); o.writeBytes("WAVEfmt "); i(16); h(1); h(2); i(48000); i(192000); h(4); h(16)
            o.writeBytes("data"); i(d.size); o.write(d)
        }
        assertTrue(peak > .1f && peak < .99f)
    }
}
