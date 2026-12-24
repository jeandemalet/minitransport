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
    private class Bot(val s: Sim, val active: Boolean = true) {
        val st get() = s.state

        fun act() {
            if (st.phase == Phase.CHOICE) {
                if (st.road) { if (Gift.TUNNEL in st.gifts && s.tunnelsFree() <= 0 && s.peaks > 0) s.choose(Gift.TUNNEL) else s.choose(st.gifts.first { it != Gift.TUNNEL || st.gifts.size == 1 }); return }
                val cut = s.bridgesFree() <= 0 && st.stations.any { x -> st.network.none { x.id in it.stops } }
                val order = listOf(Gift.LIGNE, Gift.METRO, Gift.CABLE, Gift.SHINKANSEN, Gift.TAXI, Gift.MONORAIL, Gift.DIRIGEABLE, Gift.MONTGOLFIERE, Gift.CERFVOLANT, Gift.TUKTUK, Gift.AVION, Gift.TRAM, Gift.WAGON, Gift.FERRY, Gift.POLE, Gift.TERMINAL, Gift.AUTOROUTE, Gift.ROUTE, Gift.ROND, Gift.FEU, Gift.TUNNEL, Gift.PONT)
                val dry = s.peaks > 0 && s.tunnelsFree() <= 0 && st.stations.any { x -> st.network.none { x.id in it.stops } }
                s.choose((if (dry) listOf(Gift.TUNNEL, Gift.PONT) + order else if (cut) listOf(Gift.PONT) + order else order).first { it in st.gifts })
                return
            }
            if (st.road) { drive(); return }
            if (!active) {
                if (st.network.isEmpty()) {
                    val i = st.stations.map { it.id }
                    s.open(i[0], i[1])?.let { l -> s.extend(l, true, i[2]) }
                }
                return
            }
            for (x in st.stations) if (st.network.none { x.id in it.stops && it.mode == Mode.TRAM }) connect(x)
            others()
            if (s.lineFree() != null && s.tramsFree() > 0 && st.stations.size >= 5) secondLine()
            fun load(l: Line) = l.stops.sumOf { s.station(it).waiting.size } / (1f + st.fleet.filter { it.line == l.id }.sumOf { 1 + it.wagons })
            val trams = st.network.filter { it.mode == Mode.TRAM }
            // Une ligne sans tram passe avant tout, quitte a en reprendre un a la mieux servie.
            fun bare() = trams.firstOrNull { l -> st.fleet.none { it.line == l.id } }
            if (s.tramsFree() <= 0 && bare() != null) st.fleet.filter { t -> t.line < TRAMS && st.fleet.count { it.line == t.line } > 1 }.minByOrNull { it.riders.size }?.let { s.recall(it) }
            while (s.tramsFree() > 0 && trams.isNotEmpty()) if (s.addTram((bare() ?: trams.maxBy { load(it) }).id) == null) break
            while (s.wagonsFree() > 0) {
                val t = st.fleet.filter { it.wagons < 3 && it.line < AIR }.maxByOrNull { it.riders.size - it.wagons * 6 } ?: break
                s.addWagon(t)
            }
            while (s.hubsFree() > 0) if (!s.addHub(st.stations.filter { !it.hub }.maxByOrNull { it.waiting.size } ?: break)) break
        }

        /** Bus la ou ca deborde, metro et avion entre les stations chargees et eloignees. */
        private fun others() {
            val full = st.stations.sortedByDescending { it.waiting.size + it.overload * 10 }
            if (s.portsFree() > 0) {
                val ports = st.stations.filter { it.port }
                if (ports.isEmpty()) s.shores().maxByOrNull { (a, b) -> a.waiting.size + b.waiting.size }?.let { (a, b) -> s.addPort(a); s.addPort(b) }
                else full.firstOrNull { x -> !x.port && ports.any { p -> s.shores().any { (a, b) -> a === x && b === p || a === p && b === x } } }?.let { s.addPort(it) }
            }
            s.metroFree()?.let { m ->
                val picks = full.take(6).toMutableList()
                val a = picks.removeAt(0); val b = picks.minBy { it.pos.dist(a.pos) }; picks -= b
                s.open(a.id, b.id, m)?.let { l -> while (picks.isNotEmpty()) { val e = s.station(l.stops.last()).pos; val n = picks.minBy { it.pos.dist(e) }; picks -= n; s.extend(l, true, n.id) } }
            }
            // Le telepherique double la liaison courte la plus chargee, le shinkansen les gares les plus chargees et eloignees.
            for (k in BULLET..LAST) if (s.owned(k) && s.line(k) == null) {
                val a = full.first(); val b = full.drop(1).firstOrNull { it.kind != a.kind && s.fits(k, a.id, it.id) } ?: continue
                val l = s.open(a.id, b.id, k) ?: continue
                if (hauls(k) || k == MONO || k == KITE) for (x in full) if (x.id !in l.stops && l.stops.size < (if (k == TAXI) 4 else 5) && s.fits(k, l.stops.last(), x.id)) s.extend(l, true, x.id)
                if (k == BULLET) for (x in full) if (x.id !in l.stops && l.stops.size < 4 && s.fits(k, l.stops.last(), x.id)) s.extend(l, true, x.id)
            }
            val air = st.stations.filter { it.air }
            if (s.airFree() > 0) full.firstOrNull { x -> !x.air && (air.isEmpty() && full.any { it.pos.dist(x.pos) > 450f } || air.isNotEmpty() && air.all { it.pos.dist(x.pos) > 420f }) }?.let { s.addAirport(it) }
            while (s.planesFree() > 0 && st.stations.count { it.air } > 1) if (s.addPlane(st.stations.filter { it.air }.maxBy { it.waiting.size }) == null) break
        }

        /** Jeu de routes : chaque maison rejoint son batiment, puis les ouvrages vont la ou ca bouche. */
        private fun drive() {
            if (!active && st.roads.isNotEmpty()) return
            for (h in st.houses) {
                val mine = st.shops.filter { it.color == h.color }
                if (mine.none { s.net.length(h.cell, it.cell) < 1e8f }) mine.sortedBy { it.pos.dist(h.pos) }.firstOrNull { s.link(h.cell, it.cell, if (st.canal) .15f else .5f) }
            }
            for (x in st.shops) if (!s.net.touches(x.cell)) st.houses.filter { it.color == x.color }.minByOrNull { it.pos.dist(x.pos) }?.let { s.link(it.cell, x.cell, if (st.canal) .15f else .5f) }
            if (s.highwaysFree() > 0) st.shops.maxByOrNull { it.pins }?.let { b -> st.houses.filter { it.color == b.color && it.pos.dist(b.pos) > 200f }.maxByOrNull { s.net.length(it.cell, b.cell).let { l -> if (l > 1e8f) 0f else l } }?.let { s.addHighway(it.cell, b.cell) } }
            fun knot() = s.net.nodes.filter { s.net.crossing(it) }.maxByOrNull { n -> st.cars.count { !it.stopped && n in it.way } }
            if (active) s.lagoon?.let(::ferry)
            while (s.roundsFree() > 0) if (!s.addRound(knot() ?: break)) break
            while (s.lightsFree() > 0) if (!s.addLight(knot() ?: break)) break
        }

        /** Des pontons pres des lieux charges et des palais, puis des bateaux sur la ronde la plus longue. */
        private var n = 0
        private fun ferry(l: Lagoon) {
            n++
            // Le lieu le plus charge d'abord : un ponton a sa porte, un autre pres de ses maisons, quitte a en deplacer un.
            st.shops.maxByOrNull { it.pins }?.takeIf { it.pins >= 6 && st.piers.size > 1 }?.let { b ->
                fun door(c: Int) = l.zone(c).shop(b) != null
                fun homes(c: Int) = st.houses.count { it.color == b.color && l.zone(c).home(it) }
                for (want in listOf({ c: Int -> if (door(c)) 1 else 0 }, ::homes)) {
                    if (st.piers.any { want(it.cell) > 0 }) continue
                    val c = s.basins!!.cells.filter { l.fits(it) && want(it) > 0 && s.net.length(it, st.piers[0].cell) < 1e8f }.maxByOrNull { want(it) } ?: continue
                    if (l.piersFree() > 0) l.add(c) else st.piers.filter { !door(it.cell) && homes(it.cell) == 0 && it.waiting.isEmpty() }.randomOrNull(kotlin.random.Random(n))?.let { l.move(it, c) }
                }
            }
            while (l.piersFree() > 0) if (l.add(l.advise() ?: break) == null) break
            l.wakes()
            while (l.vaposFree() > 0) { val r = l.loops.maxByOrNull { it.size } ?: break; if (r.size < 2 || l.launch(r.maxBy { it.waiting.size }) == null) break }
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

    private fun play(city: String, seed: Long, active: Boolean, days: Int = 40, road: Boolean = false, game: Game = if (road) Game.ROAD else Game.RAIL): Sim {
        // Des graines voisines donnent presque la meme partie : on les eloigne.
        val s = Sim.of(game, city, seed * 982_451_653L % 1_000_000_007L)
        val b = Bot(s, active)
        var n = 0
        while (s.state.phase != Phase.OVER && s.state.day < days) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.step(dt)
            s.events.clear()
        }
        return s
    }

    /** Une grande gare arrive d'elle-meme le deuxieme soir, dans toutes les villes, puis d'autres. */
    @Test fun hubsAreGiven() {
        for (c in CITIES) {
            val s = Sim(c.id, 3); val seen = ArrayList<Int>()
            while (s.state.day < 8) {
                if (s.state.phase == Phase.CHOICE) { seen += s.state.hubs; s.choose(s.state.gifts.first { it != Gift.POLE }) }
                s.state.stations.forEach { it.overload = 0f; it.waiting.clear() }; s.step(dt)
            }
            assertTrue("${c.name} : $seen", seen[0] == 0 && seen[1] >= 1 && s.state.hubs >= 3)
        }
    }

    /** Le joueur automatique mesure chaque ville : tenable au debut, jamais gagnee d'avance, et de plus en plus dure. */
    /** Chaque ville n'offre que son moyen de transport, et il arrive vite. */
    @Test fun oneSpecialPerCity() {
        assertEquals(CITIES.map { it.id }.toSet(), SPECIAL.keys)
        val own = setOf(Gift.METRO, Gift.CABLE, Gift.SHINKANSEN, Gift.FERRY, Gift.TAXI, Gift.MONORAIL, Gift.DIRIGEABLE, Gift.MONTGOLFIERE, Gift.CERFVOLANT, Gift.TUKTUK)
        for (c in CITIES) { val s = Sim(c.id, 3); val seen = LinkedHashSet<Gift>(); s.state.nextStation = 0f; var n = 0; while (s.state.stations.size < 22 && n++ < 400) { s.state.nextStation = 0f; s.step(.02f) }
            s.state.nextStation = 1e9f
            for (d in 0 until 12) { s.state.time = (s.state.day + 1) * Sim.DAY - .01f; s.state.stations.forEach { it.waiting.clear(); it.overload = 0f }; s.step(.05f); s.state.novelty?.let { seen += it }; seen += s.state.gifts; if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts[0]) }
            assertEquals(c.id, setOf(SPECIAL.getValue(c.id)), seen.intersect(own)) }
    }

    private fun pair(line: Gift, ax: Float, bx: Float) = Sim("paris", 5).also { s -> s.state.stations.clear(); s.state.nextStation = 1e9f; s.state.bridges = 0; s.state.lines = 0
        s.state.stations += Station(900, Place.ROND, ax, 200f, 0f); s.state.stations += Station(901, Place.CARRE, bx, 200f, 0f)
        when (line) { Gift.TAXI -> s.state.taxis = 1; Gift.MONORAIL -> s.state.monos = 1; Gift.MONTGOLFIERE -> s.state.balloons = 1; Gift.CERFVOLANT -> s.state.kites = 1; Gift.TUKTUK -> s.state.tuks = 1; else -> s.state.blimps = 1 } }

    @Test fun ownModes() {
        // Trois taxis se partagent la voie express ; un second cadeau en envoie trois de plus.
        val a = pair(Gift.TAXI, 300f, 700f); a.open(900, 901, TAXI)!!; assertEquals(3, a.state.fleet.size); a.state.gifts = listOf(Gift.TAXI); a.state.phase = Phase.CHOICE; a.choose(Gift.TAXI); assertEquals(6, a.state.fleet.size); assertTrue(a.state.fleet.all { it.capacity == 3 })
        // Le monorail passe l'eau et les collines sans ouvrage.
        val m = Sim("lyon", 4); m.state.stations.clear(); m.state.nextStation = 1e9f; m.state.bridges = 0; m.state.tunnels = 0; m.state.monos = 1; m.state.stations += Station(900, Place.ROND, 120f, 200f, 0f); m.state.stations += Station(901, Place.CARRE, 1480f, 760f, 0f)
        assertNotNull(m.open(900, 901, MONO)); assertEquals(0, m.bridgesUsed()); assertEquals(0, m.tunnelsUsed())
        // Le dirigeable : tout droit, seulement entre stations eloignees, et il livre.
        assertNull(pair(Gift.DIRIGEABLE, 300f, 600f).open(900, 901, BLIMP))
        val b = pair(Gift.DIRIGEABLE, 200f, 1300f); assertNotNull(b.open(900, 901, BLIMP)); b.station(900).waiting += List(5) { Place.CARRE }; val n = b.state.delivered
        for (i in 0 until 2400) { b.state.stations.forEach { it.nextSpawn = 9f }; b.step(1 / 60f) }; assertTrue("livre ${b.state.delivered - n}", b.state.delivered - n >= 5)
    }

    /** Taxis, tuk-tuks et cerfs-volants d'une ligne se suivent sans jamais rester colles. */
    @Test fun smallOnesKeepApart() {
        for ((gift, id) in listOf(Gift.TAXI to TAXI, Gift.TUKTUK to TUK, Gift.CERFVOLANT to KITE)) {
            val s = pair(gift, 200f, 560f); s.state.stations += Station(902, Place.CROIX, 900f, 300f, 0f); val l = s.open(900, 901, id)!!; assertTrue(s.extend(l, true, 902))
            repeat(60 * 25) { s.step(dt) }; var close = 0; var seen = 0
            repeat(60 * 60) { s.step(dt); val run = s.state.fleet.filter { !it.stopped }
                for (a in run) for (b in run) if (a.id < b.id && a.from == b.from && a.to == b.to) { seen++; if (abs(a.s - b.s) < 34f) close++ } }
            println("FILE $gift paires $seen collees $close"); assertTrue("$gift : $close sur $seen", close == 0)
            val turns = s.state.fleet.size; assertTrue(turns >= 3)
        }
    }

    /** Le vent pousse la montgolfiere : l'aller et le retour n'ont pas la meme duree, et il tourne chaque soir. */
    @Test fun windAndString() {
        val s = pair(Gift.MONTGOLFIERE, 200f, 1200f); val w = s.wind(); assertTrue(s.gust(w) > 1.6f); assertTrue(s.gust(w * -1f) < .55f); s.state.day++; assertTrue(s.wind().dist(w) > .5f)
        assertNotNull(s.open(900, 901, BALLOON)); assertEquals(2, s.state.fleet.size)
        // Le fil des cerfs-volants : court entre deux toits, cinq arrets, il se prolonge et s'insere comme une voie.
        val k = pair(Gift.CERFVOLANT, 200f, 500f); for (i in 2..5) k.state.stations += Station(900 + i, Place.ROND, 200f + 300f * i, 200f + 40f * (i % 2), 0f)
        assertNull(k.open(900, 902, KITE)); val l = k.open(900, 901, KITE)!!; for (i in 2..4) assertTrue(k.extend(l, true, 900 + i)); assertFalse(k.extend(l, true, 905)); assertEquals(4, k.state.fleet.size); assertEquals(2, l.grips.size); repeat(900) { k.step(1 / 60f) }
        val u = pair(Gift.TUKTUK, 300f, 600f); u.open(900, 901, TUK)!!; assertEquals(4, u.state.fleet.size); assertTrue(u.state.fleet.all { it.capacity == 2 })
    }

    /** Percer une colline prend un tunnel, et sans tunnel la ligne est refusee. */
    @Test fun railTunnels() {
        var tried = 0
        for (seed in 1L..12L) { val s = Sim("geneve", seed); val h = s.land.hills.firstOrNull() ?: continue; val x = h.map { it.x }; val y = h.map { it.y }.average().toFloat()
            s.state.stations.clear(); s.state.nextStation = 1e9f; s.state.bridges = 99
            val p = V2(x.min() - 70f, y); val q = V2(x.max() + 70f, y); if (s.land.hill(p, 30f) || s.land.hill(q, 30f)) continue
            s.state.stations += Station(900, Place.ROND, p.x, p.y, 0f); s.state.stations += Station(901, Place.CARRE, q.x, q.y, 0f); s.state.tunnels = 0
            assertNull("tirage $seed", s.open(900, 901)); s.state.tunnels = 9; assertNotNull(s.open(900, 901)); assertTrue(s.tunnelsUsed() >= 1); s.close(s.state.network[0]); assertEquals(0, s.tunnelsUsed()); tried++ }
        assertTrue("collines vues $tried", tried >= 3)
    }

    /** Une partie d'avant la 7.0 garde sa carte sans relief et le materiel deja recu. */
    @Test fun oldGamesKeepTheirMap() {
        val s = Sim("lyon", 4); s.state.metros = 1; s.state.bullets = 1
        val j = Json.encodeToString(s.state).replace("\"crests\":true,", "").replace("\"crests\":true", ""); val q = Sim(Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(j))
        assertTrue(q.land.hills.isEmpty()); assertTrue(q.owned(TRAMS) && q.owned(BULLET))
    }

    @Test fun balance() {
        val problems = ArrayList<String>()
        for (game in Game.entries) {
            val road = game.name.lowercase()
            val mid = cities(game).map { c ->
                val good = java.util.stream.IntStream.rangeClosed(1, 11).parallel().mapToObj { play(c.id, it.toLong(), true, game = game) }.toList()
                val lazy = java.util.stream.IntStream.rangeClosed(1, 5).parallel().mapToObj { play(c.id, it.toLong(), false, game = game) }.toList()
                val d = good.map { it.state.time / Sim.DAY }.sorted(); val z = lazy.map { it.state.time / Sim.DAY }.sorted()
                println("BAL $road ${c.name} actif=${d.joinToString { "%.1f".format(it) }} v=${good.map { it.state.delivered }.sorted()[5]} passif=${"%.1f".format(z[2])}")
                if (d[2] < 1.5f) problems += "$road ${c.name} : trop dur au debut"
                if (d[5] < z[2] + .8f) problems += "$road ${c.name} : jouer ne paie pas assez"
                if (d[2] < d[5] * .5f) problems += "$road ${c.name} : le tirage decide de la partie"
                if (d.last() >= 40) problems += "$road ${c.name} : la difficulte ne gagne jamais"
                d[5]
            }
            println("BAL $road medianes ${mid.map { "%.1f".format(it) }}")
            if (mid[0] < mid.drop(1).average() + 1f) problems += "$road : la premiere ville doit etre la plus facile"
            if (mid.take(5).average() < mid.takeLast(5).average() + .7) problems += "$road : la difficulte ne monte pas"
        }
        assertTrue(problems.toString(), problems.isEmpty())
    }

    /** Embarcadere, aeroport et pole se retirent, meme seuls, et reviennent en reserve sans bloquer la ville. */
    @Test fun gearComesBack() {
        var sea = 0
        for (c in CITIES) {
            val s = play(c.id, 5, true, 3); val st = s.state; if (st.phase == Phase.OVER) continue; if (st.phase == Phase.CHOICE) s.choose(st.gifts.first())
            st.stations.forEach { x -> s.gear(x)?.let { s.strip(x, it) } }; st.ports = 3; st.airports = 3; st.planes = 2; st.hubs = 1; st.nextStation = 1e9f; st.nextPlane = Int.MAX_VALUE
            assertTrue(s.addHub(st.stations[0])); assertTrue(s.strip(st.stations[0], Gift.POLE)); assertEquals(1, s.hubsFree()); assertFalse(s.strip(st.stations[0], Gift.POLE))
            // Un seul embarcadere : aucun bateau, il se retire quand meme.
            val pair = s.shores().firstOrNull()
            if (pair != null) { sea++; val (a, b) = pair
                assertTrue(s.addPort(a)); assertTrue(s.strip(a, Gift.FERRY)); assertEquals(3, s.portsFree())
                assertTrue(s.addPort(a)); assertTrue(s.addPort(b)); val third = st.stations.firstOrNull { !it.port && s.quay(it) != null && s.addPort(it) }
                repeat(300) { s.step(dt) }
                if (third != null) { assertTrue(s.strip(third, Gift.FERRY)); assertEquals(1, st.fleet.count { it.line == SEA }); assertEquals(2, s.line(SEA)!!.stops.size) }
                repeat(300) { s.step(dt) }
                assertTrue(s.strip(a, Gift.FERRY)); assertNull(s.line(SEA)); assertTrue(b.port); assertTrue(s.strip(b, Gift.FERRY)); assertEquals(3, s.portsFree()) }
            val far = ArrayList<Station>(); for (x in st.stations.sortedBy { it.x }) if (far.size < 3 && far.all { it.pos.dist(x.pos) > Sim.AIR_GAP } && s.addAirport(x)) far += x
            repeat(300) { s.step(dt) }
            while (far.isNotEmpty()) { assertTrue(s.strip(far.removeAt(0), Gift.TERMINAL)); assertTrue(st.fleet.none { t -> flies(t.line) && s.line(t.line)!!.stops.any { !s.station(it).air } }); repeat(60) { s.step(dt) } }
            assertEquals(2, s.planesFree()); assertEquals(3, s.airFree()); repeat(300) { s.step(dt) }
        }
        assertTrue(sea > 3)
    }

    /** Une partie reprise retrouve son reseau tout de suite, avant toute modification. */
    @Test fun resumedTownHasItsRoads() {
        for (g in listOf(Game.ROAD, Game.PORT)) {
            val s = play(cities(g)[0].id, 3, true, 2, game = g)
            val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
            assertTrue(r.net.nodes.isNotEmpty()); assertEquals(s.net.nodes, r.net.nodes); s.lagoon?.let { assertEquals(it.wakes(), r.lagoon!!.wakes()) }
            for (h in s.state.houses) for (b in s.state.shops) assertEquals(s.net.length(h.cell, b.cell), r.net.length(h.cell, b.cell), .01f)
        }
    }

    /** Un ponton touche toujours une rive, sur l'eau deja la, et on ne marche jamais sur l'eau. */
    @Test fun piersTouchTheShore() {
        val bad = ArrayList<String>(); var walks = 0
        for (c in PORTS) for (k in 1L..3) {
            val s = play(c.id, k, true, 6, game = Game.PORT); val l = s.lagoon!!
            if (s.state.piers.size < 2) bad += "${c.name} $k : ${s.state.piers.size} ponton"
            for (p in s.state.piers) { if (!s.land.water(p.pos) || l.bank(p.cell) == null) bad += "${c.name} $k : ponton hors de l'eau"
                val z = l.zone(p.cell); for ((b, a) in z.from) { walks++; if (s.land.water((Cell.pos(a) + Cell.pos(b)) * .5f, 2f) || s.crosses(a, b)) bad += "${c.name} $k : chemin dans l'eau" } }
            for (a in s.state.piers) for (b in s.state.piers) if (a !== b && a.pos.dist(b.pos) < Lagoon.APART) bad += "${c.name} $k : pontons colles"
        }
        assertTrue("${bad.size} : ${bad.take(12)}", bad.isEmpty()); assertTrue(walks > 500)
    }

    /** Chaque partie commence avec un batiment et deux maisons de sa couleur, dans la partie visible de la carte. */
    @Test fun everyTownHasAStart() {
        val bad = ArrayList<String>()
        for (g in listOf(Game.ROAD, Game.PORT)) for (c in cities(g)) for (k in 1L..40) {
            val s = Sim.of(g, c.id, k); val st = s.state
            if (st.shops.size != 1 || st.houses.size != 2 || st.houses.any { it.color != st.shops[0].color }) bad += "${g.name} ${c.id} $k : ${st.shops.size} batiment, ${st.houses.size} maisons"
        }
        assertTrue("${bad.size} : ${bad.take(12)}", bad.isEmpty())
    }

    /** Une ligne sans tram ne compte pas : personne ne laisse passer un tram utile pour elle. */
    @Test fun nobodyWaitsForAnEmptyLine() {
        val s = Sim("paris", 7); val st = s.state; st.lines = 2; st.bridges = 9; st.nextStation = 1e9f
        val a = st.stations[0]; val b = st.stations[1]; val c = st.stations[2]
        val long = s.open(a.id, b.id)!!; s.extend(long, true, c.id)
        while (s.tramsFree() > 0) s.addTram(long.id)
        val short = s.open(a.id, c.id)!!
        assertTrue("la ligne directe n'a pas de tram", s.bare(short))
        for (x in st.stations) x.nextSpawn = 1e9f
        repeat(4) { a.waiting += c.kind }
        val before = st.delivered; var n = 0
        while (st.delivered < before + 4 && n++ < 60 * 80) s.step(dt)
        assertEquals("tous arrives par la ligne servie", before + 4, st.delivered)
        // Un tram sur la ligne directe, et elle redevient le meilleur trajet.
        s.recall(st.fleet.last { it.line == long.id }); s.addTram(short.id); assertTrue(!s.bare(short))
        repeat(2) { a.waiting += c.kind }; n = 0
        while (st.fleet.none { it.line == short.id && it.riders.isNotEmpty() } && n++ < 60 * 40) s.step(dt)
        assertTrue("la ligne directe charge", st.fleet.any { it.line == short.id && it.riders.isNotEmpty() })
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
                if (dry < .35f) bad += "${c.name} $k : terre $dry"
                if (st.any { t.water(it.pos, 20f) } || st.any { a -> st.any { it !== a && it.pos.dist(a.pos) < 100f } }) bad += "${c.name} $k : depart"
                val l = s.open(st[0].id, st[1].id)
                if (l == null || !s.extend(l, true, st[2].id)) bad += "${c.name} $k : trop peu de ponts"
                seen += st.joinToString { "${it.x.toInt()},${it.y.toInt()}" }
            }
            println("TIRAGES ${c.name} : ${seen.size} departs differents sur 300")
            if (seen.size < 150) bad += "${c.name} : trop peu varie"
        }
        assertTrue(bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    /** Aucun troncon droit hors des angles du plan (0, 45, 90 degres), voies paralleles comprises. */
    @Test fun linesFollowTheGrid() {
        for (seed in 1L..6) {
            val s = play("bordeaux", seed, true, 6)
            for (l in s.state.network) if (l.id < AIR) for (t in l.tracks) for (i in 1 until t.pts.size) {
                val d = t.pts[i] - t.pts[i - 1]
                if (d.len < 12f) continue
                val a = Math.toDegrees(atan2(d.y, d.x).toDouble()) / 45
                assertEquals("angle", Math.rint(a), a, .03)
            }
        }
    }

    @Test fun editing() {
        val s = Sim("bordeaux", 4)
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
        val s = Sim("budapest", 2)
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

    /** Terrain vide du jeu de routes. */
    private fun village(): Sim = Sim("londres", 3, road = true).apply { state.run { shops.clear(); houses.clear(); cars.clear(); nextHouse = 1e9f; roadStock = 90 } }.let { Sim(it.state) }

    /** Un batiment, quatre maisons : les voitures partent seules, se suivent sans se toucher, rentrent. */
    private fun hamlet(): Sim {
        val s = village()
        s.state.shops += Shop(500, 0, Cell.of(V2(520f, 400f)), 0, 0f)
        for (i in 0..3) { s.state.houses += House(510 + i, 0, Cell.of(V2(200f + 80f * i, 600f)), 0f); repeat(2) { s.state.cars += Car(600 + 2 * i + it, 510 + i) } }
        val g = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        for (h in g.state.houses) assertTrue(g.link(h.cell, g.state.shops[0].cell))
        g.state.shops[0].pins = 7
        return g
    }
    /** Fait rouler, sans defaite ni fin de journee ; rend le plus grand nombre de voitures en route. */
    private fun roll(g: Sim, steps: Int = 2400): Int {
        var most = 0
        repeat(steps) {
            g.state.time = 0f
            g.state.shops.forEach { it.overload = 0f; if (it.pins < 4) it.pins++ }
            g.step(dt)
            val run = g.state.cars.filter { !it.stopped }; most = max(most, run.size)
            for (c in run) for (d in run) if (c.id < d.id && c.stuck < 6f && d.stuck < 6f && c.i > 0 && d.i > 0 && c.way[c.i] == d.way[d.i] && c.way[c.i + 1] == d.way[d.i + 1]) assertTrue("collision", abs(c.s - d.s) > 9f)
        }
        return most
    }

    @Test fun townTraffic() {
        val g = hamlet(); val x = g.state.shops[0]
        val most = roll(g)
        assertTrue("du trafic : $most", most >= 4)
        assertTrue("livres ${g.state.delivered}", g.state.delivered >= 12)
        for (k in g.state.roads.toList()) Cell.ends(k).let { (a, b) -> g.dropRoad(a, b) }
        repeat(200) { g.step(dt) }
        assertTrue(g.state.cars.all { g.atHome(it) })
        assertEquals(g.state.roadStock, g.roadsFree())
        assertFalse("pas de route sous un batiment", g.addRoad(x.cell, x.covers[1]))
    }

    /** Une entree par maison et par batiment, jamais un angle droit avec sa diagonale, jamais deux diagonales en croix. */
    @Test fun roadRules() {
        val g = village(); val a = Cell.of(V2(400f, 600f))
        assertTrue(g.addRoad(a, a + 1)); assertTrue(g.addRoad(a + 1, a + 65))
        assertTrue(g.addRoad(a, a + 65)); assertEquals("la diagonale remplace l'angle", listOf(Cell.key(a, a + 65)), g.state.roads.toList())
        g.undoRoad(a, a + 65); assertEquals("et le rend", 2, g.state.roads.size)
        g.addRoad(a, a + 65); g.addRoad(a, a + 1); assertTrue(g.addRoad(a + 1, a + 65)); assertEquals("pas de triangle", 2, g.state.roads.size)
        assertFalse("pas de croix", g.addRoad(a + 1, a + 64))
        val t = hamlet(); val h = t.state.houses[0]; val x = t.state.shops[0]
        fun check(s: Sim) { for (c in s.state.houses.map { it.cell } + s.state.shops.map { it.cell }) assertTrue(s.net.around(c).size <= 1)
            for (k in s.state.roads) Cell.ends(k).let { (p, q) -> assertTrue("triangle", s.net.around(p).none { n -> s.net.has(n, q) && Cell.next(n, p) && Cell.next(n, q) }) } }
        check(t)
        val old = t.door(h.cell)!!; val other = listOf(h.cell - 1, h.cell + 1, h.cell - 64, h.cell + 64).first { it != old && it !in t.net.dead && !Cell.next(it, old) }
        assertTrue(t.addRoad(h.cell, other)); assertEquals("la maison tourne son entree", listOf(other), t.net.around(h.cell))
        val d = t.door(x.cell)!!; val side = listOf(-65, -64, -63, -1, 1, 63, 64, 65).map { x.cell + it }.first { it != d && !t.shut(it) && it !in t.net.dead }
        assertFalse("une entree par batiment", t.addRoad(x.cell, side))
        for (seed in 1L..3) check(play("londres", seed, true, 6, road = true))
    }

    /** Le feu se pose sur un carrefour, laisse passer du monde sans collision, et revient en reserve si le carrefour disparait. */
    @Test fun trafficLights() {
        val g = hamlet(); g.state.lightStock = 1
        val n = g.net.nodes.first { g.net.meets(it) }
        assertFalse(g.addLight(g.state.houses[0].cell)); assertTrue(g.addLight(n)); assertEquals(0, g.lightsFree())
        roll(g)
        assertTrue("livres ${g.state.delivered}", g.state.delivered >= 12)
        for (k in g.state.roads.toList()) Cell.ends(k).let { (a, b) -> g.dropRoad(a, b) }
        g.step(dt); assertEquals(1, g.lightsFree())
    }

    /** Une route ne relie jamais deux maisons entre elles, mais une rue peut en desservir plusieurs. */
    @Test fun homesNeedAShop() {
        val s = village(); val o = Cell.of(V2(640f, 200f)); s.state.houses += House(901, 0, o, 0f); s.state.houses += House(902, 0, o + 4, 0f)
        val g = Sim(s.state)
        for (i in 0..2) assertTrue(g.addRoad(o + i, o + i + 1))
        assertFalse(g.addRoad(o + 3, o + 4)); assertFalse(g.net.has(o + 3, o + 4))
        assertTrue(g.addRoad(o + 2, o + 2 + 64)); assertTrue("la rue reste ouverte", g.addRoad(o + 3, o + 4))
    }

    @Test fun hillsNeedTunnels() {
        val s = Sim(CITIES.last().id, 4, road = true)
        assertTrue(s.land.hills.isNotEmpty()); assertTrue(Sim("bordeaux", 4, road = true).land.hills.isEmpty())
        val h = s.land.hills[0]; val c = V2(h.map { it.x }.average().toFloat(), h.map { it.y }.average().toFloat())
        val a = Cell.of(c); s.state.tunnels = 0
        assertFalse(s.addRoad(a, a + 1)); s.state.tunnels = 1; assertTrue(s.addRoad(a, a + 1)); assertTrue("meme tunnel", s.addRoad(a + 1, a + 2)); assertEquals(0, s.tunnelsFree())
        for (x in CITIES) for (k in 1L..40) { val t = Sim(x.id, k, road = true)
            assertTrue("${x.name} $k : depart", t.state.shops.size == 1 && t.state.houses.size == 2)
            assertTrue("${x.name} $k : premiere route", t.link(t.state.houses[0].cell, t.state.shops[0].cell)) }
    }

    @Test fun wagonsSlowTheLoco() {
        fun lap(w: Int): Float {
            val s = Sim("londres", 3)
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
        val s = Sim("londres", 3)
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
        assertTrue(s.addWagon(t)); assertEquals(6 * Tram.SEATS, t.capacity)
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
            assertEquals(3 * Tram.SEATS, s.state.fleet.last().capacity)
        }
        println("FERRY essaye sur $tried parties"); assertTrue(tried > 60)
    }

    /** Chaque moyen de transport special prend du monde, et le depose la ou il change ou arrive. */
    @Test fun specialsCarry() {
        val trips = HashMap<Mode, Int>(); val up = HashMap<Mode, Int>(); val off = HashMap<Mode, Int>()
        for (c in CITIES) for (k in 1L..4) {
            val s = play(c.id, k, true, 5); val b = Bot(s)
            fun pick() { if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first()) }
            pick(); if (s.state.phase == Phase.OVER) continue
            s.state.run { ports = max(ports, 2); metros = max(metros, 1); cables = max(cables, 1); bullets = max(bullets, 1); airports = max(airports, 2); planes = max(planes, 1) }
            b.act(); s.events.clear()
            repeat(60 * 30) { s.step(dt); pick()
                fun add(m: HashMap<Mode, Int>, line: Int) { m.merge(modeOf(line), 1, Int::plus) }
                fun by(tram: Int) = s.state.fleet.firstOrNull { it.id == tram }?.line
                for (e in s.events) when (e) { is Event.Board -> add(up, e.line); is Event.Arrive -> add(trips, e.line); is Event.Change -> by(e.tram)?.let { add(off, it) }; is Event.Delivered -> by(e.tram)?.let { add(off, it) }; else -> Unit }
                s.events.clear() }
        }
        for (m in trips.keys) println("PORTE $m arrets ${trips[m]} montees ${up[m]} descentes ${off[m]}")
        for (m in listOf(Mode.FERRY, Mode.METRO, Mode.CABLE, Mode.SHINKANSEN, Mode.AVION)) { assertTrue("$m roule a vide", (up[m] ?: 0) * (if (m == Mode.CABLE) 12 else 2) > (trips[m] ?: 0)); assertTrue("$m garde ses voyageurs", (off[m] ?: 0) * 10 > (up[m] ?: 0) * 6) }
    }

    /** Un bateau se retire ou change d'escale, et rien ne se perd en route. */
    @Test fun ferryComesBack() {
        var n = 0
        for (c in CITIES) for (k in 1L..6) {
            val s = play(c.id, k, true, 3); if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first())
            s.line(SEA)?.let { l -> s.close(l) }; s.state.stations.forEach { it.port = false }; val (a, b) = s.shores().firstOrNull() ?: continue
            s.state.ports = 3; s.addPort(a); s.addPort(b)
            val third = s.state.stations.firstOrNull { x -> !x.port && listOf(a, b).all { o -> s.shores().any { (p, q) -> p === x && q === o || q === x && p === o } } }
            repeat(300 * (k.toInt() % 3)) { s.step(dt) }
            if (s.state.phase != Phase.PLAY) continue
            if (third != null) {
                n++
                val boat = s.state.fleet.first { it.line == SEA }; assertTrue(s.moveBoat(boat, third)); assertEquals(1, s.portsFree()); assertTrue(third.id in s.line(SEA)!!.stops)
                repeat(900) { s.step(dt); if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first()); for (t in s.state.fleet) if (t.line == SEA) assertTrue("a terre", s.land.water(s.car(t, 0).first, 12f)) }
                s.state.stations.firstOrNull { !it.port && s.quay(it) != null && it === a || it === b && !it.port }?.let { if (s.addPort(it)) { s.recallBoat(s.state.fleet.last { t -> t.line == SEA }); assertEquals(2, s.line(SEA)!!.stops.size); assertEquals(1, s.state.fleet.count { t -> t.line == SEA }) } }
            }
            s.recallBoat(s.state.fleet.first { it.line == SEA })
            assertEquals(3, s.portsFree()); assertNull(s.line(SEA)); assertTrue(s.state.fleet.none { it.line == SEA })
            assertTrue(s.addPort(a)); assertTrue(s.addPort(b)); assertNotNull(s.line(SEA))
        }
        println("FERRY repris $n fois"); assertTrue(n > 5)
    }

    /** La ville d'eau : reserves tenues, personne ne se perd entre le parvis, le ponton, le vaporetto et la maison. */
    @Test fun vaporettiCarryPeople() {
        val rode = ArrayList<Int>(); val still = ArrayList<String>()
        for (c in PORTS) for (k in 1L..3) {
            val s = Sim.of(Game.PORT, c.id, k); val b = Bot(s); var n = 0; val l = s.lagoon!!; var ashore = 0; val r = java.util.Random(k)
            fun crowd() = s.state.shops.sumOf { it.pins } + s.state.walkers.count { it.pier >= 0 } + s.state.piers.sumOf { it.waiting.size } + s.state.vapos.sumOf { it.riders.size }
            while (s.state.phase != Phase.OVER && s.state.day < 6) {
                if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
                s.step(dt); ashore += s.events.count { it is Event.Ashore }; s.events.clear()
                assertTrue("reserve de canaux", s.roadsFree() >= 0); assertTrue("reserve de pontons", l.piersFree() >= 0 && l.vaposFree() >= 0)
                for (v in s.state.vapos) assertTrue("places", v.riders.size <= Lagoon.SEATS)
                for (p in s.state.piers) assertTrue("ponton bonde", p.waiting.size <= Lagoon.ROOM + 8)
                // De temps en temps, on deplace ou on retire : les passants reviennent a leur lieu.
                if (n % 1500 == 0 && s.state.piers.isNotEmpty()) { val was = crowd(); val p = s.state.piers[r.nextInt(s.state.piers.size)]
                    when (r.nextInt(4)) { 0 -> l.drop(p); 1 -> s.basins!!.cells.sorted().filter { l.fits(it, p) }.let { if (it.isNotEmpty()) l.move(p, it[r.nextInt(it.size)]) }; 2 -> s.state.vapos.firstOrNull()?.let(l::recall); else -> s.state.vapos.firstOrNull()?.let { l.move(it, p) } }
                    assertEquals("${c.name} $k : passants perdus", was, crowd()) }
            }
            rode += ashore; if (ashore == 0 && s.state.day >= 4) still += "${c.name} $k"
        }
        println("VAPORETTI ${rode.sorted()} sans passager $still"); assertTrue("trop de lignes vides : $still", still.size < 5)
    }

    @Test fun highwayIsFasterAndCrossesWater() {
        val far = village().apply { state.highwayStock = 1
            state.shops += Shop(500, 0, Cell.of(V2(400f, 720f)), 0, 0f, pins = 2); state.houses += House(510, 0, Cell.of(V2(400f, 200f)), 0f)
            state.cars += Car(511, 510) }.let { Sim(it.state) }
        val bridges = far.bridgesUsed()
        assertTrue(far.addHighway(far.state.houses[0].cell, far.state.shops[0].cell)); assertEquals(bridges, far.bridgesUsed())
        assertFalse("rien en reserve", far.addHighway(far.state.houses[0].cell, far.state.shops[0].cell + 1))
        repeat(420) { far.step(dt) }
        assertTrue("livre par l'autoroute", far.state.delivered >= 1)
        far.dropHighway(far.state.highways[0]); assertEquals(1, far.highwaysFree())
        repeat(300) { far.step(dt) }
        assertTrue(far.state.cars.all { far.atHome(it) })
    }

    @Test fun freePlayNeverEnds() {
        val s = Sim("bordeaux", 3, free = true)
        repeat((Sim.DAY * 12 / dt).toInt()) { s.step(dt); s.events.clear() }
        val g = Sim("bordeaux", 3, free = true, road = true); repeat((Sim.DAY * 12 / dt).toInt()) { g.step(dt); g.events.clear() }
        assertEquals(Phase.PLAY, g.state.phase)
        assertEquals(Phase.PLAY, s.state.phase)
        assertTrue(s.state.day >= 11)
        assertTrue(s.state.stations.all { it.waiting.size <= 21 })
    }

    @Test fun metroNeedsNoBridge() {
        val s = Sim("budapest", 2)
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

    /** Vite et loin : gares espacees, quatre au plus, rame de trois voitures hors reserve. */
    @Test fun shinkansen() {
        val s = Sim("budapest", 2)
        s.state.bridges = 9; s.state.tunnels = 9; s.state.bullets = 1; s.state.nextStation = 1e9f
        s.state.stations += Station(900, Place.LOSANGE, 200f, 440f, 0f); s.state.stations += Station(901, Place.ROND, 1400f, 440f, 0f)
        s.state.stations += Station(902, Place.CROIX, 1400f, 640f, 0f); s.state.stations += Station(903, Place.ETOILE, 800f, 800f, 0f); s.state.stations += Station(904, Place.CARRE, 200f, 800f, 0f)
        val trams = s.tramsFree(); val wagons = s.wagonsFree()
        assertNull("trop proches", s.open(901, 902, BULLET))
        val l = s.open(900, 901, BULLET)!!
        assertEquals(Mode.SHINKANSEN, l.mode); assertEquals(3 * Tram.SEATS, s.state.fleet.single().capacity)
        assertEquals(trams, s.tramsFree()); assertEquals(wagons, s.wagonsFree())
        assertFalse(s.extend(l, true, 902)); assertTrue(s.extend(l, true, 903)); assertTrue(s.extend(l, true, 904)); assertEquals(4, l.stops.size)
        assertFalse("quatre gares au plus", s.insert(l, 0, s.state.stations[0].id))
        s.station(900).waiting += Place.ROND
        var top = 0f; repeat(900) { s.step(dt); top = max(top, s.state.fleet[0].v) }
        assertTrue("vitesse $top", top > Mode.METRO.speed * 1.4f); assertTrue(s.state.delivered > 0)
        val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state))); repeat(300) { r.step(dt) }
        s.close(l); assertEquals(trams, s.tramsFree()); assertEquals(BULLET, s.specialFree())
    }

    /** Tout droit par-dessus l'eau, sans pont, portee limitee, quatre cabines espacees. */
    @Test fun cableCar() {
        val s = Sim("budapest", 2)
        s.state.bridges = 0; s.state.cables = 1; s.state.nextStation = 1e9f
        s.state.stations += Station(900, Place.LOSANGE, 200f, 100f, 0f); s.state.stations += Station(901, Place.ETOILE, 330f, 470f, 0f); s.state.stations += Station(902, Place.CROIX, 1400f, 640f, 0f)
        assertNull("hors de portee", s.open(900, 902, BULLET + 1))
        val l = s.open(900, 901, BULLET + 1)!!
        assertEquals(0, s.bridgesUsed()); assertEquals(2, l.tracks[0].pts.size); assertEquals(4, s.state.fleet.size)
        assertFalse(s.extend(l, true, s.state.stations[0].id))
        repeat(4) { s.station(900).waiting += Place.ETOILE }
        repeat(600) { s.step(dt) }
        assertTrue("emmenes ${s.state.delivered}", s.state.delivered >= 4)
        assertTrue("cabines espacees", s.state.fleet.map { (s.car(it, 0).first.x / 12).toInt() to it.dir }.distinct().size >= 3)
        s.close(l); assertTrue(s.state.fleet.isEmpty())
    }

    /** Reliees par un cable, deux stations partagent leur foule : l'une ne deborde que si l'autre est pleine aussi. */
    @Test fun cableSharesTheCrowd() {
        fun left(cable: Boolean, other: Int): Float { val s = Sim("budapest", 2); s.state.stations.clear(); s.state.cables = 1; s.state.nextStation = 1e9f
            s.state.stations += Station(900, Place.LOSANGE, 200f, 100f, 1e9f); s.state.stations += Station(901, Place.CARRE, 330f, 470f, 1e9f)
            if (cable) { s.open(900, 901, BULLET + 1); s.state.fleet.clear() }
            repeat(10) { s.station(900).waiting += Place.CROIX }; repeat(other) { s.station(901).waiting += Place.CROIX }; repeat(200) { s.step(dt) }; return s.station(900).overload }
        assertTrue(left(false, 0) > 0f); assertEquals(0f, left(true, 0), 0f); assertTrue(left(true, 6) > 0f)
    }

    /** Un avion de plus vient toujours avec sa piste. */
    @Test fun runwaysKeepUpWithPlanes() {
        val s = Sim("londres", 5); s.state.delivered = Sim.AIRPORT_AT - 1
        repeat(1200) { s.arrived(); assertTrue(s.state.planes == 0 || s.state.airports > s.state.planes || s.state.airports == Sim.AIRPORTS) }
        assertEquals(Sim.AIRPORTS, s.state.airports)
        val old = Sim(GameState(city = "londres", seed = 5, airports = 2, planes = 4)); assertEquals(5, old.state.airports)
    }

    @Test fun airportOpensWithTravellers() {
        val s = Sim("londres", 5)
        val far = Station(901, Place.ETOILE, 1400f, 700f, 0f)
        s.state.stations += Station(900, Place.LOSANGE, 200f, 300f, 0f)
        s.state.stations += far
        s.state.delivered = Sim.AIRPORT_AT - 1
        val (a, b) = s.state.stations.map { it.id }
        s.open(a, b)
        repeat(1200) { s.step(dt) }
        assertEquals(2, s.state.airports); assertEquals(1, s.state.planes)
        assertTrue(s.addAirport(s.station(900)))
        assertFalse("jamais deux fois la meme station", s.addAirport(s.station(900)))
        assertNull(s.line(AIR)); assertNull("il faut deux aeroports", s.addPlane(s.station(900)))
        assertTrue(s.addAirport(far))
        assertNotNull("l'avion en reserve ouvre la liaison", s.line(AIR))
        s.station(900).waiting += Place.ETOILE
        val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        repeat(900) { r.step(dt) }
        assertTrue("l'avion emmene le voyageur", Place.ETOILE !in r.station(900).waiting)
        // Troisieme aeroport : un second avion y va de lui-meme, puis change de destination en plein vol.
        val c = Station(902, Place.PENTAGONE, 800f, 120f, 0f); s.state.stations += c
        s.state.airports = 3; s.state.planes = 2; assertTrue(s.addAirport(c))
        val p = s.state.fleet.last { flies(it.line) }
        assertTrue(902 in s.line(p.line)!!.stops); assertEquals(2, s.state.network.count { it.mode == Mode.AVION })
        while (p.stopped) s.step(dt)
        val other = listOf(900, 901).first { it !in s.line(p.line)!!.stops }
        val home = p.from
        assertTrue(s.divert(p, s.station(other))); assertEquals(setOf(home, other), s.line(p.line)!!.stops.toSet())
        repeat(900) { s.step(dt) }
        s.recallPlane(p); assertEquals(1, s.planesFree())
    }

    /** Une rame ne prend jamais plus que ses places. */
    @Test fun seatsAreLimited() {
        val s = Sim("bordeaux", 4); s.state.bridges = 9; s.state.nextStation = 1e9f
        val (a, b) = s.state.stations; s.open(a.id, b.id); val t = s.state.fleet[0]
        repeat(3000) { while (a.waiting.size < 6) a.waiting += b.kind; a.overload = 0f; b.overload = 0f; s.state.time = 1f; s.step(dt); assertTrue(t.riders.size <= Tram.SEATS) }
        assertTrue(s.addWagon(t)); var most = 0
        repeat(3000) { while (a.waiting.size < 6) a.waiting += b.kind; s.state.stations.forEach { it.overload = 0f }; s.state.time = 1f; s.step(dt); most = max(most, t.riders.size) }
        assertEquals("un wagon ajoute ses places, pas plus", 2 * Tram.SEATS, most)
    }

    /** Eaux de toutes les cartes, pour les comparer aux vraies. */
    /** Parties de demonstration des moyens propres, pour les vues. */
    @Test fun ownDemos() {
        File("build").mkdirs()
        for (id in listOf("paris", "berlin", "lasvegas", "lecaire", "jaipur", "bangkok", "lyon", "osaka")) {
            val s = Sim(id, 4); val b = Bot(s); var n = 0
            while (s.state.day < 5 || s.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.state.stations.forEach { it.overload = 0f }; s.step(dt) }
            repeat(500) { s.state.stations.forEach { it.overload = 0f }; s.step(dt) }
            println("DEMO $id ${s.state.network.filter { it.id >= BULLET }.map { l -> modeOf(l.id).name + l.stops.size + " en " + l.tracks.map { it.at(it.length / 2) } }} collines ${s.land.hills.size} tunnels ${s.tunnelsUsed()}")
            File("build/own_$id.json").writeText(Json.encodeToString(s.state))
        }
        for (id in listOf("v_srinagar", "v_annecy", "v_giethoorn")) {
            val s = Sim.of(Game.PORT, id, 4); val b = Bot(s); var n = 0
            while (s.state.day < 4 || s.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.state.shops.forEach { it.overload = 0f }; s.step(dt) }
            repeat(500) { s.state.shops.forEach { it.overload = 0f }; s.step(dt) }
            File("build/own_$id.json").writeText(Json.encodeToString(s.state))
        }
    }

    @Test fun atlas() = File("build/atlas.txt").writeText((CITIES + PORTS).joinToString("\n") { c -> val t = c.terrain(1)
        c.id + "".plus(t.lakes.joinToString("") { l -> "|L" + l.joinToString(" ") { "${it.x},${it.y}" } }) + t.rivers.joinToString("") { r -> "|${r.width}:" + r.pts.joinToString(" ") { "${it.x},${it.y}" } } })

    /** Partie de la 1.7, avec routes et bus : elle se rouvre, rails seuls. */
    @Test fun oldGamesStillOpen() {
        val s = play("geneve", 3, true, 2); s.state.roadStock = 30; s.state.roads += Cell.key(200, 201); s.state.houses += House(900, 0, 300, 0f)
        val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        assertTrue(r.state.roads.isEmpty() && r.state.houses.isEmpty() && r.state.roadStock == 0)
    }

    /** Partie avancee, pour regarder l'affichage sur l'emulateur. */
    @Test fun demoState() {
        val s = Sim("bordeaux", 9)
        val b = Bot(s)
        var n = 0
        while (s.state.day < 6 || s.state.phase == Phase.CHOICE) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.state.stations.forEach { it.overload = 0f }
            s.step(dt)
        }
        while (s.line(AIR) == null && s.state.phase != Phase.OVER) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.state.stations.forEach { it.overload = 0f }
            s.step(dt)
        }
        repeat(150) { s.step(dt) }
        // Une fin de journee avec nouveaute, et une ville de routes bien lancee.
        val g = Sim("londres", 4); val h = Bot(g)
        while (g.state.novelty == null) { if (n++ % 45 == 0 || g.state.phase == Phase.CHOICE) h.act(); g.state.stations.forEach { it.overload = 0f }; g.step(dt) }
        val z = Sim.of(Game.PORT, "v_hambourg", 6); val y = Bot(z)
        while (z.state.day < 6 || z.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || z.state.phase == Phase.CHOICE) y.act(); z.state.shops.forEach { it.overload = 0f }; z.step(dt) }
        repeat(600) { z.state.shops.forEach { it.overload = 0f }; z.step(dt) }
        File("build").mkdirs(); File("build/demo5.json").writeText(Json.encodeToString(z.state))
        // Ponts routiers de toutes sortes : droits, en biais, en coude, avec un carrefour et une maison pres de la rive.
        val u = Sim("paris", 9, road = true); u.state.run { bridges = 99; roadStock = 900; shops.clear(); houses.clear(); cars.clear() }
        val r = Sim(u.state); val c0 = r.land.center
        fun cell(x: Int, y: Int) = Cell.of(V2(c0.x + x * 40f, c0.y + y * 40f))
        fun way(vararg c: Pair<Int, Int>) { for (i in 1 until c.size) { var a = cell(c[i - 1].first, c[i - 1].second); val b = cell(c[i].first, c[i].second); while (a != b) { val m = Cell.toward(a, b); r.addRoad(a, m); a = m } } }
        way(-6 to -5, -6 to 5); way(-2 to -5, -2 to 0, 3 to 5); way(4 to -6, 4 to 6); way(4 to 0, 9 to 0); way(-6 to 2, -2 to 2); way(-10 to -4, -10 to 1, -6 to 1)
        r.state.houses += House(900, 0, cell(-6, -5), 0f); r.state.houses += House(901, 1, cell(-2, -5), 0f)
        File("build/demo14.json").writeText(Json.encodeToString(r.state))
        for ((k, id) in listOf("v_venise", "v_amsterdam", "v_stockholm").withIndex()) {
            val q = Sim.of(Game.PORT, id, 4); val o = Bot(q)
            while (q.state.day < 3 || q.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || q.state.phase == Phase.CHOICE) o.act(); q.state.shops.forEach { it.overload = 0f }; q.step(dt) }
            repeat(600) { q.state.shops.forEach { it.overload = 0f }; q.step(dt) }
            File("build/demo${9 + k}.json").writeText(Json.encodeToString(q.state))
        }
        val v = Sim("berlin", 7, road = true); val w = Bot(v)
        while (v.state.day < 5 || v.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || v.state.phase == Phase.CHOICE) w.act(); v.state.shops.forEach { it.overload = 0f }; v.step(dt) }
        repeat(600) { v.state.shops.forEach { it.overload = 0f }; v.step(dt) }
        File("build").mkdirs(); File("build/demo3.json").writeText(Json.encodeToString(v.state))
        File("build").mkdirs()
        File("build/demo2.json").writeText(Json.encodeToString(g.state))
        // Le meme reseau, avec les deux nouveautes en service.
        val q = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state))); q.state.bullets = 1; q.state.cables = 2; q.state.bridges += 6
        val o = Bot(q); if (q.state.phase == Phase.CHOICE) o.act(); o.act(); repeat(240) { q.state.stations.forEach { it.overload = 0f }; q.step(dt) }
        File("build/demo4.json").writeText(Json.encodeToString(q.state))
        File("build/demo.json").writeText(Json.encodeToString(s.state))
        // Une ville de montagne et ses tunnels.
        for ((i, id) in listOf("geneve", "sanfrancisco", "hongkong").withIndex()) {
            val m = Sim.of(Game.ROAD, id, 5); val j = Bot(m)
            while (m.state.day < 5 || m.state.phase == Phase.CHOICE) { m.state.tunnels = 12; if (n++ % 45 == 0 || m.state.phase == Phase.CHOICE) j.act(); m.state.shops.forEach { it.overload = 0f }; m.step(dt) }
            // Quelques percees droites a travers les cretes, pour l'oeil.
            m.state.tunnels = 30; m.state.bridges = 30; m.state.roadStock = 900
            for (l in m.land.hills.take(5)) { val o = Cell.of(V2(l.map { it.x }.average().toFloat(), l.map { it.y }.average().toFloat())); val wide = l.maxOf { it.x } - l.minOf { it.x } > l.maxOf { it.y } - l.minOf { it.y }; val d = if (wide) 64 else 1; for (k in -4..3) m.addRoad(o + k * d, o + (k + 1) * d) }
            File("build/demo${6 + i}.json").writeText(Json.encodeToString(m.state))
        }
    }

    @Test fun saveAndResume() {
        val s = play("geneve", 3, true, 3)
        val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
        val before = r.state.delivered
        if (r.state.phase == Phase.CHOICE) r.choose(r.state.gifts.first())
        repeat(900) { r.step(dt) }
        assertTrue(r.state.delivered > before)
    }

    @Test fun music() {
        val synth = Synth()
        val cond = Conductor(synth)
        val s = Sim("bordeaux", 7)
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

    /** De biais comme a la verticale, le doigt retrouve le point de la carte qu'il montre. */
    /** Deux ponts qui se croisent partagent un palier ; une voie longee par une autre garde sa hauteur ; aux stations, tout est au sol. */
    @Test fun bridgesJoin() {
        val land = Terrain(V2(800f, 450f), listOf(River(listOf(V2(800f, -200f), V2(800f, 1100f)), 120f)), emptyList())
        fun line(vararg p: V2) = com.demalet.minitransport.stage.Span(Track(p.toList()), land)
        val a = line(V2(500f, 300f), V2(1100f, 600f)); val b = line(V2(500f, 600f), V2(1100f, 300f)); val c = line(V2(710f, 700f), V2(710f, 200f)); val d = line(V2(300f, 100f), V2(300f, 800f))
        val k = com.demalet.minitransport.stage.Decks(listOf(a, b, c, d).map { com.demalet.minitransport.stage.Decks.Part(it, 10.5f) }, land)
        val m = V2(800f, 450f); assertEquals(a.near(m).first, b.near(m).first, .05f); assertTrue(a.near(m).first > 22f)
        // La voie de la berge monte au niveau des deux rampes qu'elle croise, puis redescend.
        for (y in listOf(405f, 495f)) { val q = V2(710f, y); val o = if (y < 450f) a else b; assertEquals(o.near(q).first, c.near(q).first, .3f); assertTrue(c.near(q).first > 2f) }
        assertTrue(!d.raised); assertEquals(3, k.joints.size)
        for (v in listOf(a, b, c)) { assertEquals(0f, v.y(0f), .01f); assertEquals(0f, v.y(v.way.length), .01f)
            var s = 4f; while (s < v.way.length) { assertTrue("pente", kotlin.math.abs(v.y(s) - v.y(s - 4f)) < 3.4f); s += 4f } }
        assertTrue("parapets ouverts", a.open.any { l -> l.any { it } })
    }
    /** Aucun bateau ne traverse une pile ni une voute : coque et cabine passent sous chaque pont, dans toutes les villes a fleuve. */
    @Test fun boatsPassUnderBridges() {
        var seen = 0; var wide = 0; val bad = ArrayList<String>()
        for (c in CITIES) for (seed in 1L..3L) {
            val s = Sim(c.id, seed); val land = s.land; val boats = Cruise(land, s.state.layout).boats; if (boats.isEmpty()) continue
            val lanes = boats.map { com.demalet.minitransport.stage.Lane(it.way, it.half) }; val r = kotlin.random.Random(seed)
            fun dry(): V2 { while (true) { val p = V2(250f + r.nextFloat() * 1100f, 130f + r.nextFloat() * 640f); if (!land.water(p, 34f)) return p } }
            val parts = List(14) { com.demalet.minitransport.stage.Decks.Part(com.demalet.minitransport.stage.Span(elbow(dry(), dry()), land), if (it % 5 == 0) 15f else 10.5f) }
            val k = com.demalet.minitransport.stage.Decks(parts, land, lanes)
            for (b in boats) { val z = if (b.kind == 0) 1.1f else 1.25f
                // Cotes de Kit.barge et Kit.launch : coque, puis cabine.
                val hull = if (b.kind == 0) listOf(Triple(27f, 6.6f, 3f), Triple(23f, 4f, 8.4f)) else listOf(Triple(13f, 4.6f, 2.4f), Triple(6f, 2.8f, 6.4f))
                val l = b.way.length; var q = 0f
                while (q < l) { val p = b.way.at(q); val d = (b.way.at(min(l, q + 16f)) - b.way.at(max(0f, q - 16f))).unit()
                    for ((x, w, top) in hull) for (u in listOf(-1f, -.5f, 0f, .5f, 1f)) for (v in listOf(-1f, 0f, 1f)) { val e = p + d * (x * u * z * (if (v != 0f && u > .6f) .7f else 1f)) + d.perp() * (w * v * z)
                        for (o in parts) { val (y, m) = o.span.near(e); if (m > o.half || y < 1f) continue; seen++; val s0 = foot(o.span, e); if (s0 < top * z - 4.1f) bad += "${c.id}/$seed bateau ${b.kind} voute=${"%.1f".format(s0)} tablier=${"%.1f".format(y)} haut=${"%.1f".format(top * z - 4.6f)} en ${p.x.toInt()},${p.y.toInt()} voie=${o.span.leaps.map { listOf(it.a.toInt(), it.b.toInt(), it.lo.toInt(), it.hi.toInt()) }} l=${o.span.way.length.toInt()} s=${where(o.span, e).toInt()} m=${m.toInt()}" } }
                    q += 5f } }
            wide += k.joints.count { !it.pile }
        }
        println("PASSAGES $seen joints sans pile $wide mauvais ${bad.size} ${bad.distinct().shuffled().take(10)}")
        assertTrue("essai vide", seen > 2000); assertTrue("${bad.size} chocs", bad.size < seen / 5000)
    }
    private fun elbow(a: V2, b: V2): Track { val d = b - a; val m = min(abs(d.x), abs(d.y)); return Track(rounded(listOf(a, a + V2(m * sign(d.x), m * sign(d.y)), b), false, 40f)) }
    private fun foot(v: com.demalet.minitransport.stage.Span, p: V2) = v.foot(where(v, p))
    private fun where(v: com.demalet.minitransport.stage.Span, p: V2): Float { var best = 1e9f; var s = 0f; var q = 0f; while (q < v.way.length) { val e = v.way.at(q).dist(p); if (e < best) { best = e; s = q }; q += 1f }; return s }
    /** Une station qui nait sur une voie en devient un arret, ou nait ailleurs : jamais une station que les rames traversent sans s'arreter. */
    /** Toute rame de tram ou de metro passe d'une ligne a l'autre avec ses wagons et ses voyageurs, et la reserve reste juste. */
    @Test fun trainsChangeLines() {
        val s = Sim("paris", 5); s.state.bridges = 99; s.state.trams = 5; s.state.wagons = 4; s.state.metros = 1; s.state.nextStation = 1e9f; s.state.lines = 5
        s.state.stations.clear(); for (i in 0..5) s.state.stations += Station(900 + i, Place.entries[i % 4], 500f + 200f * (i % 3), 300f + 240f * (i / 3), 0f)
        val a = s.open(900, 901)!!; val b = s.open(903, 904)!!; val m = s.open(902, 905, TRAMS)!!
        fun on(l: Line) = s.state.fleet.filter { it.line == l.id }
        assertEquals(3, s.tramsFree()); assertEquals(4, s.wagonsFree())
        val t = on(a).single(); s.addWagon(t); t.riders += listOf(Place.LOSANGE, Place.ROND)
        val there = b.tracks[0].let { it.at(it.length / 2) }
        assertTrue(s.shift(t, b.id, there)); assertEquals(2, on(b).size); assertTrue(s.bare(a)); assertEquals(1, t.wagons); assertEquals(2, t.riders.size)
        assertTrue("elle repart de l'endroit ou on la lache", s.car(t, 0).first.dist(there) < 8f)
        assertEquals(3, s.tramsFree()); assertEquals(3, s.wagonsFree())
        // Une motrice de tram renforce le metro.
        assertTrue(s.shift(t, m.id, m.tracks[0].at(60f))); assertEquals(2, on(m).size); assertEquals(3, s.tramsFree()); assertEquals(3, s.wagonsFree())
        assertFalse("elle ne retourne pas sur une ligne : elle vient de la reserve", s.stow(t)); assertEquals(4, s.tramsFree()); assertEquals(4, s.wagonsFree())
        // La rame du metro se prete, puis revient seule.
        val own = on(m).single(); assertTrue(s.shift(own, a.id, a.tracks[0].at(50f))); assertEquals(4, s.tramsFree()); assertEquals(4, s.wagonsFree()); assertTrue(s.bare(m)); assertFalse(s.bare(a))
        assertTrue(s.stow(own)); assertEquals(m.id, own.line)
        // Fermer puis rouvrir le metro ne cree pas de rame.
        s.shift(own, a.id, a.tracks[0].at(50f)); s.close(m); assertEquals(listOf(own), on(a))
        val again = s.open(902, 905, TRAMS)!!; assertEquals(listOf(own), on(again)); assertEquals(2, s.state.fleet.size)
        repeat(60 * 60) { s.step(1f / 60) }; assertTrue(s.state.fleet.all { x -> s.line(x.line) != null })
        // Une partie reprise retrouve la meme reserve.
        val back = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state))); assertEquals(s.tramsFree(), back.tramsFree()); assertEquals(s.wagonsFree(), back.wagonsFree())
    }

    /** Aucun refus muet : tout materiel refuse par une station dit pourquoi, et ce qui est annonce possible l'est vraiment. */
    @Test fun refusalsSpeak() {
        var yes = 0; var no = 0
        for (seed in 1L..25) for (k in listOf(Gift.POLE, Gift.TERMINAL, Gift.AVION, Gift.FERRY)) {
            val s = Sim("londres", seed); s.state.hubs = 9; s.state.airports = 9; s.state.planes = 5; s.state.ports = 9; s.state.nextStation = 0f; s.state.bridges = 99
            repeat(4000) { s.step(1 / 30f); s.state.stations.forEach { it.overload = 0f; it.waiting.clear() }; if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first()) }
            if (k == Gift.AVION) { val g = s.state.stations.sortedBy { it.x }; s.addAirport(g.first()); if (seed % 2 == 0L) s.addAirport(g.last()) ; while (s.state.fleet.any { flies(it.line) }) s.recallPlane(s.state.fleet.first { flies(it.line) }) }
            for (x in s.state.stations.toList()) {
                val why = s.whyNot(k, x); s.events.clear()
                val done = when (k) { Gift.POLE -> s.addHub(x); Gift.TERMINAL -> s.addAirport(x); Gift.AVION -> s.addPlane(x) != null; else -> s.addPort(x) }
                if (k == Gift.AVION && done) s.recallPlane(s.state.fleet.last())
                assertEquals("$k $why", why == null, done); if (done) yes++ else { no++; val e = s.events.filterIsInstance<Event.Refused>().single(); assertEquals(k, e.what); assertEquals(why, e.why) }
            }
        }
        println("refus : $yes poses, $no refus expliques"); assertTrue(yes > 100); assertTrue(no > 100)
        // Wagon : le train complet le dit.
        val s = Sim("paris", 5); s.state.wagons = 9; val (a, b) = s.state.stations; s.open(a.id, b.id); val t = s.state.fleet[0]; repeat(3) { assertTrue(s.addWagon(t)) }; assertFalse(s.room(t))
        s.events.clear(); assertFalse(s.addWagon(t)); assertEquals(Sim.FULL, (s.events.last() as Event.Refused).why); s.state.trams = 5; assertTrue(s.addLoco(t)); assertTrue(s.addWagon(t))
    }

    /** Fin de partie : les formes rares restent des signes rares dans les files. */
    @Test fun rareStaysRare() {
        var rare = 0; var all = 0
        for (seed in 1L..12) { val s = Sim("paris", seed); s.state.bridges = 99
            repeat(60 * 30 * 18) { s.step(1 / 30f); s.state.stations.forEach { it.overload = 0f; if (it.waiting.size > 12) it.waiting.clear() }; if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first())
                for (e in s.events) if (e is Event.Spawn && s.state.stations.count { it.kind.rare } == 4) { all++; if (s.station(e.station).waiting.lastOrNull()?.rare == true) rare++ }; s.events.clear() } }
        println("voyageurs vers une forme rare : $rare sur $all"); assertTrue(all > 500); assertTrue("$rare sur $all", rare in all / 10..all / 5)
    }

    /** Aucune voie n'en cache une autre : deux lignes qui suivent le meme couloir roulent cote a cote. */
    @Test fun railsNeverHide() {
        var hidden = 0f; var total = 0f; var worst = 0f; var far = 0f; var places = 0
        for (c in listOf("paris", "londres", "bordeaux", "berlin", "tokyo").filter { c -> CITIES.any { it.id == c } }) for (seed in 1L..8) {
            val r = kotlin.random.Random(seed); val s = Sim(c, seed); s.state.bridges = 99; s.state.lines = 6; s.state.metros = 2; s.state.trams = 20; s.state.nextStation = 0f
            repeat(12000) { s.step(1 / 30f); s.state.stations.forEach { it.overload = 0f; it.waiting.clear() }; if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.first()) }
            s.state.nextStation = 1e9f
            repeat(6) { val near = s.state.stations.shuffled(r); s.open(near[0].id, near[1].id)?.let { l -> repeat(4) { val last = s.station(l.stops.last()); s.state.stations.filter { it.id !in l.stops }.sortedBy { it.pos.dist(last.pos) }.take(3).randomOrNull(r)?.let { x -> s.extend(l, true, x.id) } } } }
            val lines = s.state.network.filter { laid(it.id) && !hangs(it.id) && it.tracks.isNotEmpty() }
            for (l in lines) for (t in l.tracks) { total += t.length; far = maxOf(far, t.pts[1].dist(t.pts[0]).takeIf { t.pts.size > 3 && it < 60f } ?: 0f)
                for (o in lines) if (o.id < l.id) for (u in o.tracks) { var run = 0f
                    for (i in 0..(t.length / 4).toInt()) { val m = i * 4f; val q = t.at(m); if (s.state.stations.any { it.pos.dist(q) < 40f }) continue
                        val k = (0..(u.length / 4).toInt()).minByOrNull { u.at(it * 4f).dist(q) }!! * 4f; if (u.at(k).dist(q) < 9f && abs(t.dir(m).let { a -> u.dir(k).let { b -> a.x * b.x + a.y * b.y } }) > .97f) run += 4f }
                    if (run > 24f) { hidden += run; places++ }; worst = maxOf(worst, run) } }
        }
        println("rails caches : ${hidden.toInt()} sur ${total.toInt()}, $places endroits, pire ${worst.toInt()}, ecart sous plaque ${far.toInt()}"); assertTrue("$places", places <= 2); assertTrue("$worst", worst < 60f)
    }

    /** Une voie posee sur la piste la fait tourner ; aucune voie ne la traverse quand une place libre existe. */
    @Test fun runwaysLeaveTheRails() {
        var crossed = 0; var laid = 0; var moved = 0
        for (seed in 1L..60) {
            val r = kotlin.random.Random(seed); val s = Sim(listOf("paris", "londres", "bordeaux", "tokyo").filter { c -> CITIES.any { it.id == c } }.random(r), seed); s.state.bridges = 99; s.state.lines = 5; s.state.airports = 1; s.state.nextStation = 1e9f
            val home = s.state.stations.maxBy { x -> -x.pos.dist(s.land.center) }; assertTrue(s.addAirport(home)); val before = home.strip
            val ring = s.state.stations.filter { it !== home }
            // Une ligne dans l'axe de la piste.
            val u = s.field(home).axis; val e = V2(((home.x + u.x * 240f) / 40f).roundToInt() * 40f, ((home.y + u.y * 240f) / 40f).roundToInt() * 40f)
            if (s.land.water(e) || s.land.hill(e) || ring.any { it.pos.dist(e) < 90f }) continue
            s.state.stations += Station(990, Place.CROIX, e.x, e.y, 0f); s.open(home.id, 990) ?: continue; laid++
            if (home.strip != before) moved++
            val f = s.field(home)
            if (s.state.network.any { l -> l.tracks.any { t -> t.samples(5f).any { q -> q.dist(home.pos) > 34f && distToSegment(q, f.mid - f.axis * 84f, f.mid + f.axis * 84f) < 14f } } }) crossed++
        }
        println("pistes : $laid cas, $moved tournees, $crossed encore traversees")
        assertTrue(laid > 25); assertTrue("$moved sur $laid", moved > laid / 2); assertTrue("$crossed sur $laid", crossed <= laid / 20)
    }

    /** Un port est toujours sur la berge, meme loin de sa station ; trop loin de l'eau, il est refuse. */
    @Test fun portsStandOnTheBank() {
        var far = 0; var refused = 0; var all = 0
        for (c in CITIES) for (seed in 1L..3) {
            val s = Sim(c.id, seed); if (s.land.rivers.isEmpty() && s.land.lakes.isEmpty()) continue
            for (x in 2..38 step 3) for (y in 2..20 step 3) {
                val p = V2(x * 40f, y * 40f); if (s.land.water(p, 20f)) continue
                val st = Station(990, Place.CROIX, p.x, p.y, 0f); val q = s.quay(st); all++
                if (q == null) { refused++; continue }
                val b = s.shore(st)!!; val u = (q - p).unit()
                assertTrue("${c.id} : le port est dans l'eau", !s.land.water(b - u * 6f)); assertTrue("${c.id} : le port est loin de l'eau", s.land.water(b + u * 6f, 1f) || b.dist(q) < 6f)
                assertTrue(q.dist(p) <= Sea.REACH); if (b.dist(p) > 150f) far++
            }
        }
        println("ports : $all places, $far loin de l'eau, $refused refusees"); assertTrue(far > 50); assertTrue(refused > 50)
        // Deux ports jamais au meme endroit.
        val s = (1L..40).map { Sim("londres", it) }.first { it.shores().isNotEmpty() }; s.state.ports = 3
        val (a, b) = s.shores().first(); assertTrue(s.addPort(a)); assertTrue(s.addPort(b)); val near = a.pos + (a.pos - s.quay(a)!!).unit() * 40f
        s.state.stations += Station(991, Place.CROIX, near.x, near.y, 0f)
        if (s.quay(s.station(991))?.let { it.dist(s.quay(a)!!) < 60f } == true) assertFalse(s.addPort(s.station(991)))
    }

    @Test fun stationBornOnTheTrack() {
        fun city() = Sim("paris", 7).apply { state.stations.clear(); state.stations += listOf(Station(900, Place.ROND, 400f, 200f, 0f), Station(901, Place.CARRE, 800f, 200f, 0f), Station(902, Place.TRIANGLE, 400f, 480f, 0f)); state.lines = 3; state.bridges = 9; state.trams = 3; state.nextStation = 1e9f }
        val s = city(); val l = s.open(900, 901)!!; val m = s.open(902, 900)!!; val q = V2(600f, 200f); assertTrue(l.tracks[0].dist(q) < 5f)
        assertTrue(s.settle(Place.TRIANGLE, q)); val x = s.state.stations.last(); assertEquals(listOf(900, x.id, 901), l.stops); assertEquals(listOf(902, 900), m.stops)
        assertTrue("on l'annonce", s.events.any { it is Event.Linked && it.line == l.id && it.count == 3 }); assertEquals(1, s.state.stations.count { it.id == x.id })
        repeat(2400) { s.step(1 / 60f) }; assertTrue("une rame s'y arrete", s.state.fleet.any { it.line == l.id }); assertTrue(s.state.stations.none { it.overload > .9f })
        // Plus de pont, ligne en main, shinkansen complet : la ville pousse ailleurs, rien ne bouge.
        val h = city(); val k = h.open(900, 901)!!; h.gripped = k.id; assertFalse(h.settle(Place.ROND, q)); assertEquals(listOf(900, 901), k.stops); assertEquals(3, h.state.stations.size)
        h.gripped = -1; h.state.bullets = 1; h.close(k); val b = h.open(900, 901, BULLET)!!; assertFalse("gares trop proches", h.settle(Place.ROND, q)); assertEquals(listOf(900, 901), b.stops)
        // Partie entiere : a chaque naissance, toute voie qui passe sous une station la dessert.
        var all = 0; for (c in CITIES.map { it.id }) { val v = Sim(c, 11); v.state.lines = 5; v.state.bridges = 40; v.state.trams = 9; var n = 0; var born = 0
            repeat(60 * 420) { v.step(1 / 60f); v.state.stations.forEach { it.overload = 0f }; if (v.state.phase == Phase.CHOICE) v.choose(v.state.gifts.first())
                val known = v.state.stations.size; if (known != n) { val fresh = v.state.stations.last(); if (n > 0) { for (o in v.state.network) if (o.tracks.any { it.dist(fresh.pos) < 26f }) { born++; assertTrue("$c ${fresh.id}", fresh.id in o.stops) } }; n = known
                    if (v.lineFree() != null && known >= 3) v.state.stations.takeLast(3).let { (p, r, _) -> v.open(p.id, r.id) } else v.state.network.randomOrNull(kotlin.random.Random(n))?.let { o -> v.state.stations.lastOrNull { it.id !in o.stops }?.let { v.extend(o, true, it.id) } } } }
            all += born; println("NAISSANCES $c stations=$n sur une voie=$born") }; assertTrue("essai vide", all > 2)
    }
    @Test fun tiltedCamera() {
        for (tilt in listOf(0f, .3f, Camera.TILT, Camera.MOST)) for (up in listOf(false, true)) for (yaw in listOf(0f, .5f, -2.4f)) for (hills in listOf(false, true)) {
            val c = Camera(); c.w = if (up) 1080f else 2340f; c.h = if (up) 2340f else 1080f; c.scale = 1.1f; c.tilt = tilt; c.upright = up; c.yaw = yaw; if (hills) c.rise = { p -> 12f * kotlin.math.sin(p.x / 130f) * kotlin.math.cos(p.y / 150f) }
            for (x in 100..1500 step 200) for (y in 50..850 step 200) {
                val p = V2(x.toFloat(), y.toFloat()); val q = c.world(c.sx(p), c.sy(p))
                assertEquals("$tilt $up $p", 0f, p.dist(q), .5f)
            }
        }
    }

    /** Rond-point : jamais sur l'ilot, toujours dans le meme sens, sans se toucher ni se bloquer. */
    @Test fun roundabout() {
        val o = Cell.of(V2(800f, 440f)); val arms = listOf(1, 64, -1, -64); val edges = ArrayList<Int>()
        for (d in arms) for (i in 0..5) edges += Cell.key(o + d * i, o + d * (i + 1))
        val net = Roads(edges, Terrain(V2(800f, 450f), emptyList(), emptyList()), ArrayList(), arrayListOf(o)); val c = Cell.pos(o)
        fun way(a: Int, b: Int) = (6 downTo 0).map { o + arms[a] * it } + (1..6).map { o + arms[b] * it }
        val cars = ArrayList<Car>(); var done = 0; var close = 0; var id = 0
        for (step in 0 until 60 * 60) {
            if (step % 70 == 0 && id < 40) { val a = id % 4; val b = (a + 1 + id / 4 % 3) % 4; cars += Car(id++, 0, 0, way = way(a, b), stopped = false) }
            val was = cars.filter { !it.stopped }.associateWith { net.place(it).first }
            net.flow(cars, 1 / 60f, { done++ }, { error("perdue") })
            for ((k, p) in was) if (!k.stopped) {
                val q = net.place(k).first; assertTrue("sur l'ilot : ${q.dist(c)}", q.dist(c) > 15f); assertTrue("saut de ${q.dist(p)}", q.dist(p) < 3.2f)
                if (q.dist(c) < 21f) { val turn = (p.x - c.x) * (q.y - c.y) - (p.y - c.y) * (q.x - c.x); assertTrue("a contresens", turn < 1f) }
            }
            val on = cars.filter { !it.stopped }.map { net.place(it).first }.filter { it.dist(c) < 21f }
            for (i in on.indices) for (j in 0 until i) if (on[i].dist(on[j]) < 13f) close++
        }
        println("rond-point : $done arrivees, $close contacts"); assertEquals(40, done); assertTrue("contacts $close", close < 30)
    }
}
