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
                val order = listOf(Gift.LIGNE, Gift.METRO, Gift.AVION, Gift.TRAM, Gift.WAGON, Gift.BUS, Gift.POLE, Gift.ROUTE, Gift.PONT)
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
            // Routes : les paires de formes differentes les plus proches, tant qu'il reste des troncons.
            for ((a, b) in st.stations.flatMap { a -> st.stations.filter { it.id > a.id && it.kind != a.kind && it.pos.dist(a.pos) < 260f }.map { a to it } }.sortedBy { (a, b) -> a.pos.dist(b.pos) }) {
                if (s.road(a.id, b.id) == null) pave(s, a.id, b.id)
            }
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
            for (l in s.state.network) if (l.mode != Mode.AVION) for (t in l.tracks) for (i in 1 until t.pts.size) {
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
        s.state.stations.clear(); s.state.nextStation = 1e9f
        s.state.roadStock = 60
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

    @Test fun carsDriveThemselves() {
        val s = village()
        for (x in s.state.stations) repeat(3) { x.waiting += if (x.kind == Place.ROND) Place.LOSANGE else Place.ROND }
        repeat(1500) {
            s.step(dt)
            // Jamais deux voitures l'une sur l'autre dans la meme file.
            val run = s.state.cars.filter { !it.stopped }
            for (c in run) for (d in run) if (c.id < d.id && c.stuck < 6f && d.stuck < 6f && c.i > 0 && d.i > 0 && c.way[c.i] == d.way[d.i] && c.way[c.i + 1] == d.way[d.i + 1])
                assertTrue("collision", abs(c.s - d.s) > 9f)
        }
        assertEquals(8, s.state.cars.size)
        assertTrue("livres : ${s.state.delivered}", s.state.delivered >= 6)
        // Route coupee en pleine course : rien ne se perd, plus personne ne roule.
        for (k in s.state.roads.toList()) Cell.ends(k).let { (a, b) -> s.dropRoad(a, b) }
        repeat(60) { s.step(dt) }
        assertTrue(s.state.cars.isEmpty())
        assertEquals(s.state.roadStock, s.roadsFree())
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
        assertEquals("ni un wagon", 0, s.wagonsFree())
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
