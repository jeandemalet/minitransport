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

/** La suite complete se partage entre plusieurs processus (-Pparts) : chaque essai court une fois, dans une seule de ces classes. */
class CoreTestB : CoreTest() { override val part get() = 1 }
class CoreTestC : CoreTest() { override val part get() = 2 }
class CoreTestD : CoreTest() { override val part get() = 3 }
class CoreTestE : CoreTest() { override val part get() = 4 }
open class CoreTest {
    protected open val part get() = 0
    @get:org.junit.Rule val share = org.junit.rules.TestRule { run, what -> object : org.junit.runners.model.Statement() { override fun evaluate() {
        val own = if (System.getProperty("parts") != "1") 0 else when (val n = what.methodName) { "dailies" -> 0; "wipedStreetsComeBack" -> 1; "specialsCarry", "adviceHelps" -> 2; "strainShowsTheBottleneck", "everyLossIsExplained" -> 3; else -> 1 + Math.floorMod(n.hashCode(), 4) }
        org.junit.Assume.assumeTrue("ailleurs", own == part); run.evaluate() } } }
    private val dt = 1 / 30f

    /** Joueur automatique simple : relie tout et place ce qu'il recoit. Passif, il ne trace qu'une ligne au debut. */
    internal class Bot(val s: Sim, val active: Boolean = true, val loops: Boolean = true, /** Exploit que le joueur s'impose. */ val vow: Feat? = null) {
        val st get() = s.state

        fun act() {
            if (st.phase == Phase.CHOICE) {
                if (st.road) { if (Gift.TUNNEL in st.gifts && s.tunnelsFree() <= 0 && s.peaks > 0 && s.manners?.climbs != true) s.choose(Gift.TUNNEL) else s.choose(st.gifts.first { it != Gift.TUNNEL || st.gifts.size == 1 }); return }
                val cut = s.bridgesFree() <= 0 && st.stations.any { x -> st.network.none { x.id in it.stops } }
                val order = listOf(Gift.LIGNE, Gift.METRO, Gift.CABLE, Gift.SHINKANSEN, Gift.TAXI, Gift.MONORAIL, Gift.DIRIGEABLE, Gift.MONTGOLFIERE, Gift.CERFVOLANT, Gift.TUKTUK, Gift.AVION, Gift.TRAM, Gift.WAGON, Gift.FERRY, Gift.POLE, Gift.TERMINAL, Gift.AUTOROUTE, Gift.ROUTE, Gift.ROND, Gift.FEU, Gift.TUNNEL, Gift.PONT)
                val dry = s.peaks > 0 && s.tunnelsFree() <= 0 && st.stations.any { x -> st.network.none { x.id in it.stops } }
                if (!dry && !cut && st.day % 2 == 1 && Gift.WAGON in st.gifts && Gift.TRAM in st.gifts) { s.choose(Gift.WAGON); return }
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
            if (vow == Feat.RONDE) for (l in st.network) if (l.id < TRAMS && l.stops.size > 2 && !l.loop) s.extend(l, true, l.stops.first())
            if (vow != Feat.TRIO) others()
            if (s.lineFree() != null && s.tramsFree() > 0 && st.stations.size >= 5 && room()) secondLine()
            fun load(l: Line) = l.stops.sumOf { s.station(it).waiting.size } / (1f + st.fleet.filter { it.line == l.id }.sumOf { 1 + it.wagons })
            val trams = st.network.filter { it.mode == Mode.TRAM }
            // Une ligne sans tram passe avant tout, quitte a en reprendre un a la mieux servie.
            fun bare() = trams.firstOrNull { l -> st.fleet.none { it.line == l.id } }
            if (s.tramsFree() <= 0 && bare() != null) st.fleet.filter { t -> t.line < TRAMS && st.fleet.count { it.line == t.line } > 1 }.minByOrNull { it.riders.size }?.let { s.recall(it) }
            while (s.tramsFree() > 0 && trams.isNotEmpty()) if (s.addTram((bare() ?: trams.maxBy { load(it) }).id) == null) break
            while (s.wagonsFree() > 0) {
                val t = st.fleet.filter { it.wagons < 3 && it.line < AIR && (vow != Feat.LEGER || it.line >= TRAMS) }.maxByOrNull { it.riders.size - it.wagons * 6 } ?: break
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
            if (s.airFree() > 0 && vow != Feat.TERRE) full.firstOrNull { x -> !x.air && (air.isEmpty() && full.any { it.pos.dist(x.pos) > 450f } || air.isNotEmpty() && air.all { it.pos.dist(x.pos) > 420f }) }?.let { s.addAirport(it) }
            while (s.planesFree() > 0 && st.stations.count { it.air } > 1) if (s.addPlane(st.stations.filter { it.air }.maxBy { it.waiting.size }) == null) break
        }

        /** Jeu de routes : chaque maison rejoint son batiment, puis les ouvrages vont la ou ca bouche. */
        private fun drive() {
            if (!active && st.roads.isNotEmpty()) return
            st.habit?.beasts?.firstOrNull { it.up < 0f && it.t > Manners.WALK + 3f }?.let { s.manners!!.shoo(Cell.pos(it.node), 60f) }
            for (h in st.houses) {
                val mine = st.shops.filter { it.color == h.color || h.color == CAB }
                if (mine.none { s.net.length(h.cell, it.cell) < 1e8f }) mine.sortedBy { it.pos.dist(h.pos) }.firstOrNull { s.link(h.cell, it.cell, .5f) }
            }
            for (x in st.shops) if (!s.net.touches(x.cell)) st.houses.filter { it.color == x.color }.minByOrNull { it.pos.dist(x.pos) }?.let { s.link(it.cell, x.cell, .5f) }
            if (s.highwaysFree() > 0 && vow != Feat.RUES) st.shops.maxByOrNull { it.pins }?.let { b -> st.houses.filter { it.color == b.color && it.pos.dist(b.pos) > 200f }.maxByOrNull { s.net.length(it.cell, b.cell).let { l -> if (l > 1e8f) 0f else l } }?.let { s.addHighway(it.cell, b.cell) } }
            fun knot(round: Boolean = false) = s.net.nodes.filter { s.net.crossing(it) && (!round || s.roomy(it)) }.maxByOrNull { n -> st.cars.count { !it.stopped && n in it.way } }
            if (vow == Feat.FLUIDE) return
            while (s.roundsFree() > 0) if (!s.addRound(knot(true) ?: break)) break
            while (s.lightsFree() > 0) if (!s.addLight(knot() ?: break)) break
        }

        private fun room() = vow != Feat.TRIO || st.network.size < 3

        private fun secondLine() {
            val a = st.stations.maxBy { it.waiting.size }
            val b = st.stations.filter { it !== a && it.kind != a.kind }.minByOrNull { it.pos.dist(a.pos) } ?: return
            val l = s.open(a.id, b.id) ?: return
            st.stations.filter { it.id !in l.stops && it.kind != a.kind && it.kind != b.kind }
                .sortedBy { it.pos.dist(b.pos) }.take(2).forEach { s.extend(l, true, it.id) }
        }

        private fun connect(x: Station) {
            if (s.lineFree() != null && room() && st.network.count { it.mode == Mode.TRAM } < 1 + st.stations.size / 5) {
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

    /** Mesures d'equilibre, de longues minutes : TOUT=1 ou JEU=... ; a lancer des qu'une regle change. */
    private val long = System.getenv("TOUT") != null || System.getenv("JEU") != null
    private fun play(city: String, seed: Long, active: Boolean, days: Int = 40, road: Boolean = false, game: Game = if (road) Game.ROAD else Game.RAIL, loops: Boolean = true): Sim {
        // Des graines voisines donnent presque la meme partie : on les eloigne.
        val s = Sim.of(game, city, seed * 982_451_653L % 1_000_000_007L)
        val b = Bot(s, active, loops)
        var n = 0
        while (s.state.phase != Phase.OVER && s.state.day < days) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.step(dt)
            s.events.clear()
        }
        return s
    }

    /** Chaque defaite s'explique en une phrase courte, et jamais toujours la meme. */
    @Test fun everyLossIsExplained() {
        for (g in Game.entries) {
            val all = CITIES.flatMap { c -> (1L..4L).map { c.id to it } }.parallelStream().map { (c, k) -> play(c, k, k > 1, 60, game = g).let { s -> if (s.state.phase == Phase.OVER) Triple(c, k, s.verdict()) else null } }.toList().filterNotNull()
            assertTrue("${g.name} : ${all.size} defaites", all.size > 40); for ((c, k, v) in all) { assertNotNull("${g.name} $c $k", v); assertTrue(v!!.text, v.text.length in 12..100) }
            val kinds = all.groupingBy { it.third!!.text.replace(Regex("[0-9]+"), "#").replace(Regex("un [a-zé-]+ (qu|:)"), "un X $1") }.eachCount().entries.sortedByDescending { it.value }
            for ((t, n) in kinds) println("VERDICT ${g.name} $n $t"); assertTrue(g.name, kinds.size >= 3)
        }
    }

    /** Le conseil de la pause : jamais d'erreur, court, sur la carte, et silencieux quand tout va bien. */
    @Test fun adviceHelps() {
        for (g in Game.entries) {
            val said = java.util.concurrent.ConcurrentHashMap<String, Int>(); val mute = java.util.concurrent.atomic.AtomicInteger(); val all = java.util.concurrent.atomic.AtomicInteger()
            CITIES.flatMap { c -> (1L..2L).map { c.id to it } }.parallelStream().forEach { (c, k) ->
                val s = Sim.of(g, c, k * 982_451_653L % 1_000_000_007L); val b = Bot(s, true, true); var n = 0
                while (s.state.phase != Phase.OVER && s.state.day < 12) {
                    if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
                    s.step(dt); s.events.clear()
                    if (n % 240 != 0 || s.state.phase != Phase.PLAY) continue
                    val v = s.advice(); all.incrementAndGet(); if (v == null) { mute.incrementAndGet(); continue }
                    assertTrue(v.text, v.text.length in 12..100); said.merge(v.text.replace(Regex("[0-9]+"), "#").replace(Regex("un [a-zé-]+ (qu|:)"), "un X $1"), 1, Int::plus)
                    // Le conseil doit pouvoir se suivre : le materiel nomme se pose bien la ou il le dit.
                    if ("attend en réserve" in v.text) { val t = s.twin(); val here = t.state.stations.minByOrNull { p -> v.at?.let { p.pos.dist(it) } ?: 1e9f }; val cell = v.at?.let(Cell::of) ?: 0
                        assertTrue("$g $c ${v.text}", when (v.gift) { Gift.TRAM -> t.addTram(v.line) != null; Gift.WAGON -> t.state.fleet.any { it.line == v.line && t.room(it) && t.addWagon(it) }; Gift.POLE -> t.addHub(here!!)
                            Gift.ROND -> t.addRound(cell); Gift.FEU -> t.addLight(cell); Gift.AUTOROUTE -> t.highwaysFree() > 0; else -> true }) }
                }
            }
            println("CONSEIL ${g.name} muet ${mute.get()} sur ${all.get()}"); for ((t, n) in said.entries.sortedByDescending { it.value }) println("CONSEIL ${g.name} $n $t")
            assertTrue(g.name, said.size >= 4 && mute.get() > 0)
        }
    }

    /** Les voitures ne se montent pas dessus, meme dans les bouchons. */
    @Test fun carsKeepApart() {
        val rows = CITIES.flatMap { c -> (1L..2L).map { c.id to it } }.parallelStream().map { (c, k) ->
            val s = Sim.of(Game.ROAD, c, k * 982_451_653L % 1_000_000_007L); val b = Bot(s, true, true); var n = 0; val sum = IntArray(3)
            while (s.state.phase != Phase.OVER && s.state.day < 14) {
                if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
                s.step(dt); s.events.clear(); if (n % 30 != 0 || s.state.phase != Phase.PLAY) continue
                val run = s.state.cars.filter { !it.stopped && !it.bike && it.way.size > it.i + 1 }.map { it to s.net.place(it) }; sum[0] += run.size
                for (i in run.indices) for (j in 0 until i) { val (x, p) = run[i]; val (y, q) = run[j]; if (p.first.dist(q.first) > 22f || listOf(-5.6f, 5.6f).none { m -> listOf(-5.6f, 5.6f).any { n -> (p.first + p.second * m).dist(q.first + q.second * n) < 9f } }) continue
                    if (s.net.fast(x.way[x.i], x.way[x.i + 1]) != s.net.fast(y.way[y.i], y.way[y.i + 1])) continue
                    sum[1]++; if (x.way[x.i] == y.way[y.i] && x.way[x.i + 1] == y.way[y.i + 1]) sum[2]++ }
            }
            Triple(c, sum, s.state.delivered) }.toList()
        val all = rows.sumOf { it.second[0] }; val hit = rows.sumOf { it.second[1] }; val same = rows.sumOf { it.second[2] }
        println("CHOCS $hit dont $same sur la meme voie, pour $all voitures ; voyageurs ${rows.sumOf { it.third }}")
        assertTrue("des voitures se montent dessus : $hit sur $all", hit < all * .03f); assertTrue("meme voie : $same sur $all", same < all * .007f)
    }

    /** Trois stations en ligne : decrocher celle du milieu contourne son rond, et la ligne retracee du meme geste retrouve ses rames. */
    @Test fun redrawnLinesKeepTheirTrains() {
        val s = Sim.of(Game.RAIL, "londres", 4L); val st = s.state; st.run { trams = 9; wagons = 9; bridges = 99; tunnels = 99 }
        val (a, b) = st.stations.let { l -> l.flatMap { x -> l.map { x to it } }.filter { (x, y) -> x !== y && s.fits(0, x.id, y.id) }.first() }
        val l = s.open(a.id, b.id)!!; val t = st.fleet.first { it.line == l.id }; assertTrue(s.addLoco(t)); repeat(2) { assertTrue(s.addWagon(t)) }
        val free = s.tramsFree(); s.undo(l); assertEquals(free + 2, s.tramsFree());
        val m = s.open(a.id, b.id, l.id)!!; val u = st.fleet.filter { it.line == m.id }; assertEquals(1, u.size); assertEquals(2, u[0].locos); assertEquals(2, u[0].wagons); assertEquals(free, s.tramsFree())
        s.undo(m); s.lifted(); val n = s.open(a.id, b.id, l.id)!!; assertEquals("le doigt leve, une rame neuve", 0, st.fleet.first { it.line == n.id }.wagons)
        // Un metro aussi : sa rame garde les voitures qu'on y a mises.
        s.close(n); st.metros = 1; val k = s.open(a.id, b.id, TRAMS)!!; val r = st.fleet.first { it.line == k.id }; assertTrue(s.addWagon(r)); val w = r.wagons; val libres = s.wagonsFree()
        s.undo(k); val q = s.open(a.id, b.id, TRAMS)!!; assertEquals("metro retrace", w, st.fleet.single { it.line == q.id }.wagons); assertEquals(libres, s.wagonsFree())
    }

    /** Une rame garde sa voie quand la ligne change de forme sous elle. */
    @Test fun trainsStayOnTheirTracks() {
        var seen = 0; var far = 0f
        for (c in listOf("paris", "londres", "berlin")) { val s = Sim.of(Game.RAIL, c, 6L); val b = Bot(s, true); var n = 0
            while (s.state.phase != Phase.OVER && s.state.day < 6) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) { b.act()
                    for (t in s.state.fleet) { val l = s.line(t.line) ?: continue; if (t.stopped || !laid(l.id) || l.stops.let { t.from !in it || t.to !in it }) continue; val p = t.path?.at(t.s) ?: continue; if (l.tracks.none { q -> q.pts.first().dist(t.path!!.pts.first()) < 3f && q.pts.last().dist(t.path!!.pts.last()) < 3f || q.pts.last().dist(t.path!!.pts.first()) < 3f && q.pts.first().dist(t.path!!.pts.last()) < 3f }) continue; seen++; far = max(far, l.tracks.minOf { it.dist(p) }) } }
                s.step(dt); s.events.clear() } }
        println("VOIES $seen rames, au pire $far"); assertTrue("$seen, $far", seen > 300 && far < 2f)
    }

    /** Un coup de gomme se reprend : toute la ville revient, voies, ronds-points, feux et autoroutes. */
    @Test fun wipedStreetsComeBack() {
        var n = 0; var far = 0f
        for (k in 1L..5L) for (c in listOf("paris", "londres", "lyon")) { val s = play(c, k, true, 5, road = true); val w = s.mapped(); val roads = s.state.roads.toSet(); val links = s.state.houses.map { h -> s.state.shops.map { s.net.length(h.cell, it.cell) } }
            for (e in s.state.highways.toList()) s.dropHighway(e); for (e in roads.shuffled(java.util.Random(k))) Cell.ends(e).let { (a, b) -> s.dropRoad(a, b) }; assertTrue(s.lacks(w)); s.events.clear()
            assertTrue("$c $k : ${roads.size} rues, ${s.state.roads.size} revenues", s.repave(w)); assertEquals(roads, s.state.roads.toSet()); val now = s.state.houses.map { h -> s.state.shops.map { s.net.length(h.cell, it.cell) } }
            // Une autoroute retendue peut trouver une courbe plus courte : tout reste relie, sans detour.
            for ((a, b) in links.flatten() zip now.flatten()) { far = max(far, a - b); assertTrue("$c $k $a $b", (a < 1e8f) == (b < 1e8f) && b < a * 1.1f + 1f) }; n += roads.size }
        // Un pont ou un tunnel efface a moitie, la reserve a zero, dans les deux ordres.
        var cut = 0
        for (k in 1L..5L) for (c in listOf("paris", "londres", "lyon", "rio")) { val s = play(c, k, true, 5, road = true); s.state.bridges = s.bridgesUsed(); s.state.tunnels = s.tunnelsUsed(); val all = s.state.roads.toSet()
            for (e in all.toList()) { val near = all.filter { it != e && Cell.ends(it).let { (a, b) -> Cell.ends(e).let { (x, y) -> a == x || a == y || b == x || b == y } } }.take(1); if (near.isEmpty()) continue
                for (o in listOf(listOf(e) + near, near + e)) { val w = s.mapped(); for (r in o) Cell.ends(r).let { (a, b) -> s.dropRoad(a, b) }; s.events.clear(); if (!s.lacks(w)) continue; cut++; assertTrue("$c $k $o", s.repave(w)) } } }
        println("GOMME $n rues revenues, $cut reprises partielles, au mieux $far de moins"); assertTrue(n > 200 && cut > 200)
    }

    /** Couper un pont par le milieu, sans reserve, l'enleve tout entier ; une autoroute refusee ne laisse rien derriere elle ; un pont manquant est toujours offert. */
    @Test fun wholeWorksAndCleanRefusals() {
        var works = 0; var many = 0; var refused = 0; var nights = 0
        for (k in 1L..6L) for (c in listOf("paris", "londres", "lyon", "rio", "budapest", "petersbourg")) { val s = play(c, k, true, 7, road = true); s.state.bridges = s.bridgesUsed(); s.state.tunnels = s.tunnelsUsed(); if (s.manners?.climbs == true) s.net.bore(s.state.tunnels)
            for (e in s.state.roads.toList()) { if (e !in s.state.roads) continue; val w = s.mapped(); val whole = s.net.work(e); if (whole.size > 1) many++; s.events.clear(); Cell.ends(e).let { (a, b) -> s.dropRoad(a, b) }
                assertTrue("$c $k $e", e !in s.state.roads); assertTrue("$c $k $e", s.events.none { it is Event.Refused }); assertTrue("$c $k $e ponts ${s.bridgesUsed()}/${s.state.bridges} tunnels ${s.tunnelsUsed()}/${s.state.tunnels} ${s.net.work(e)}", s.bridgesUsed() <= s.state.bridges && s.tunnelsUsed() <= s.state.tunnels)
                if (w.roads.count { it !in s.state.roads } > 1) { works++; assertTrue("$c $k $e", w.roads.filter { it !in s.state.roads }.all { it in whole }) }
                s.repave(w) } }
        for (k in 1L..6L) for (c in listOf("paris", "londres", "lyon")) { val s = play(c, k, true, 4, road = true); s.state.highwayStock = s.state.highways.size + 1; s.state.roadStock += 20
            for (a in s.state.houses.map { it.cell }) for (b in s.state.shops.map { it.cell }) { val had = s.state.roads.toSet(); val ways = s.state.highways.size
                if (s.addHighway(a, b)) { s.dropHighway(s.state.highways.last()); for (e in s.state.roads.filter { it !in had }) Cell.ends(e).let { (x, y) -> s.dropRoad(x, y) } } else { refused++; assertEquals("$c $k", had, s.state.roads.toSet()); assertEquals(ways, s.state.highways.size) } } }
        for (k in 1L..10L) for (c in listOf("paris", "londres", "bordeaux")) { val s = Sim.of(Game.ROAD, c, k); val b = Bot(s, true); var n = 0
            while (s.state.phase != Phase.OVER && s.state.day < 8 && n++ < 60000) { if (s.state.phase == Phase.CHOICE) { if (s.bridgesFree() <= 0) { nights++; assertTrue("$c $k jour ${s.state.day} ${s.state.gifts}", Gift.PONT in s.state.gifts) } }
                if (n % 15 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt) } }
        println("OUVRAGES $works entiers sur $many, $refused autoroutes refusees, $nights soirs sans pont"); assertTrue(works > 0 && refused > 5 && nights > 2)
    }

    /** Une partie reprise garde ses autoroutes ou elles etaient : jamais sur une maison qu'elles contournaient. */
    @Test fun highwaysSurviveReload() { var cut = 0; val bad = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val all = (1L..10L).flatMap { k -> listOf("paris", "londres", "berlin", "rome", "tokyo").map { it to k } }
        all.parallelStream().forEach { (c, k) -> val s = play(c, k, true, 7, road = true)
            for (h in s.state.highways.toList()) { val (a, b) = Cell.ends(h); if (s.net.walled(a, b, s.net.fly(a, b))) continue
                for (e in s.state.roads.filter { x -> Cell.ends(x).let { it.first == a || it.second == a || it.first == b || it.second == b } }) { val w = s.mapped(); Cell.ends(e).let { (x, y) -> s.dropRoad(x, y) }
                    if (h in s.state.highways) { synchronized(bad) { cut++ }; val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state))); val t = r.net.fly(a, b); if (!s.net.walled(a, b, s.net.fly(a, b)) && r.net.walled(a, b, t)) bad += "$c $k $h" }
                    s.repave(w) } } }
        println("REPRISE $cut coupes, ${bad.size} sur une maison"); assertTrue(bad.take(5).toString(), bad.isEmpty()) }
    /** Sortie fermee : rien ne s'entasse pour surgir a la reouverture. Coupe ou silencieux, le son se repose. */
    @Test fun soundRests() { val y = Synth(); val b = FloatArray(960); fun loud(n: Int): Float { var p = 0f; repeat(n) { y.render(b); p = max(p, b.maxOf { abs(it) }) }; return p }
        y.live = false; repeat(50) { y.play(Timbre.CORDE, 60f, .2f) }; assertEquals(0f, loud(20), 0f)
        y.live = true; y.play(Timbre.CORDE, 45f, .2f); assertTrue(!y.idle && loud(20) > .01f)
        // Une corde s'eteint d'elle-meme : pas de marche au moment ou elle se retire.
        val z = Synth(); z.play(Timbre.CORDE, 45f, .2f); var last = 0f; var jump = 0f; repeat(260) { k -> z.render(b); for (i in 0 until 480) { if (k > 200) jump = max(jump, abs(b[2 * i] - last)); last = b[2 * i] } }; assertTrue("saut $jump", jump < .004f)
        loud(1200); assertTrue(y.idle); y.volume = 0f; y.play(Timbre.CORDE, 60f, .2f); loud(20); assertTrue(y.idle); y.hush(); y.volume = .8f; loud(1200); assertTrue(y.idle) }
    /** Une note de menu tombe toujours dans la gamme du moment, et bouge a peine. */
    @Test fun menusInTune() { for (c in CITIES) { val y = Synth(); val m = Conductor(y); m.tune(c.id); repeat(400) { m.tick(.5f, 3, true); for (n in 50..76) { val g = m.near(n); assertTrue("${c.id} $n", g != null && abs(g - n) <= 2) } } } }

    /** Un batiment dont personne n'a encore la couleur ne demande rien, et la partie s'enregistre ; la premiere maison le reveille. */
    @Test fun lonelyShopWaits() { val s = Sim("paris", 3, road = true); while (s.state.shops.isEmpty()) s.step(dt); s.state.nextHouse = 1e9f
        s.state.houses.clear(); s.state.cars.clear(); val b = s.state.shops[0]; b.pins = 0; b.next = 0f; repeat(3000) { s.step(dt) }
        assertEquals(0, b.pins); assertTrue(b.next.isFinite()); kotlinx.serialization.json.Json.encodeToString(GameState.serializer(), s.state)
        s.state.houses += House(9000, b.color, b.cell + 6, s.state.time); repeat(6000) { if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts[0]); s.step(dt) }; assertTrue(b.pins > 0) }

    /** Un defi passe a les memes paliers en jeu, a la fin et au calendrier. */
    @Test fun dailyGoalsAgree() { val d0 = java.time.LocalDate.of(2026, 12, 1)
        for (i in 0L until 60L) { val d = Daily(d0.plusDays(i)); val s = d.start(); assertEquals("${d.id}", d.aims, s.aims); s.aims.forEachIndexed { k, g -> assertEquals(k + 1, d.stars(g)); assertEquals(k, d.stars(g - 1)) } } }

    /** Toute premiere arrivee : fetee dans la premiere partie, et seulement la. Le rejeu d'un defi garde sa regle, donc sa vitesse. */
    @Test fun firstArrival() {
        for (first in listOf(true, false)) { val s = Sim("paris", 3L); s.maiden = first; s.arrived(); assertEquals(first, s.events.any { it is Event.Milestone }); s.events.clear(); s.arrived(); assertTrue(s.events.none { it is Event.Milestone }) }
        val d = Daily(java.time.LocalDate.of(2026, 12, 28)); for (i in 0L until 12L) { val s = Daily(d.date.plusDays(i)).start(); assertEquals(s.state.twist, Replay(s.state).sim.state.twist) }
    }

    /** Une boucle a une seule rame ne mene que dans son sens ; deux rames s'y partagent les deux ; une ligne ouverte en pause compte aussitot. */
    @Test fun loopsKeepTheirWay() {
        var n = 0
        for (k in 1L..6L) for (c in listOf("paris", "berlin", "londres")) { val s = Sim(c, k); s.state.bridges = 99; s.state.tunnels = 99; s.state.trams = 4; s.state.lines = 4
            while (s.state.stations.size < 5 && s.state.time < 400f) { for (x in s.state.stations) { x.overload = 0f; x.waiting.clear() }; if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts[0]); s.step(dt) }
            val ids = s.state.stations.map { it.id }.take(4); val l = s.open(ids[0], ids[1]) ?: continue
            assertNotNull("$c $k ligne neuve en pause", s.trip(ids[0], s.station(ids[1]).kind))
            if (!s.extend(l, true, ids[2]) || !s.extend(l, true, ids[3]) || !s.extend(l, true, ids[0]) || !l.loop) continue; n++
            val t = s.state.fleet.single { it.line == l.id }; val way = if (t.dir >= 0) 1 else -1
            fun step(a: Int, b: Int) = Math.floorMod(l.stops.indexOf(b) - l.stops.indexOf(a), l.stops.size)
            for (a in l.stops) for (p in l.stops.map { s.station(it).kind }.distinct()) if (p != s.station(a).kind) for (e in s.trip(a, p)!!) if (e.line.id == l.id) assertEquals("$c $k", if (way > 0) 1 else l.stops.size - 1, step(e.a, e.b))
            val o = s.addTram(l.id)!!; assertTrue("un dans chaque sens", o.dir * t.dir < 0); s.recall(t); val q = s.addTram(l.id)!!; assertTrue("$c $k encore", q.dir * o.dir < 0)
            // Deux dans un sens, une dans l'autre : celle-ci partie, le partage se refait seul.
            s.addTram(l.id)!!; val all = s.state.fleet.filter { it.line == l.id }; val alone = all.first { x -> all.count { it.dir * x.dir > 0 } == 1 }; s.recall(alone)
            assertEquals("$c $k partage refait", 0, s.state.fleet.filter { it.line == l.id }.sumOf { it.dir }) }
        println("BOUCLES $n"); assertTrue(n > 6)
    }

    /** Une ligne supprimee revient entiere ; un voyage annonce mene bien a la forme voulue ; une ville perdue continue en partie libre. */
    @Test fun linesComeBackAndTripsLead() {
        var back = 0; var trips = 0
        for (k in 1L..6L) for (c in listOf("paris", "londres", "berlin")) { val s = play(c, k, true, 4); if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts[0]); if (s.state.phase != Phase.PLAY) { val free = Sim(Sim.freed(s.state, Json)); assertTrue(free.state.free); repeat(60 * 200) { free.step(dt); free.events.clear() }; assertEquals(Phase.PLAY, free.state.phase); assertTrue(free.state.stations.none { it.overload > 0f }) }
            for (st in s.state.stations) for (p in st.waiting.distinct()) s.trip(st.id, p)?.let { t -> trips++; assertEquals(st.id, t.first().a); assertEquals(p, s.station(t.last().b).kind); t.zipWithNext { a, b -> assertEquals(a.b, b.a) }; for (l in t) assertNotNull(s.course(l)) }
            for (l in s.state.network.filter { it.id < AIR }.toList()) { val stops = l.stops; val loop = l.loop; val gear = s.state.fleet.filter { it.line == l.id }.map { it.locos to it.wagons }.sortedBy { it.first * 100 + it.second }; val spans = s.bridgesUsed() to s.tunnelsUsed()
                if (!s.close(l, true)) continue; assertTrue("$c $k ligne ${l.id} ${l.mode} ${l.stops} parmi ${s.state.network.map { it.id }} de ${s.state.lines} ${s.state.metros}", s.revive(l.id)); val n = s.line(l.id)!!; back++; assertEquals(stops, n.stops); assertEquals(loop, n.loop); assertEquals(gear, s.state.fleet.filter { it.line == n.id }.map { it.locos to it.wagons }.sortedBy { it.first * 100 + it.second }); assertFalse(s.revive(l.id)); repeat(30) { s.step(dt) }; s.events.clear() } }
        println("RETOURS $back lignes, $trips voyages"); assertTrue(back > 30 && trips > 100)
    }

    /** Rejouer la meme carte rend le meme depart ; deux soirs de suite n'offrent pas la meme paire ; un sauvetage se salue une fois. */
    @Test fun nightsAndRescues() {
        for (g in Game.entries) for (c in listOf("paris", "londres", "berlin")) {
            val a = play(c, 3L, true, 3, game = g); val b = Sim.of(g, c, a.state.layout, a.state.layout); val first = Sim.of(g, c, 3L * 982_451_653L % 1_000_000_007L)
            assertEquals(first.state.stations.map { it.kind to it.pos }, b.state.stations.map { it.kind to it.pos }); assertEquals(first.state.shops.map { it.cell to it.color }, b.state.shops.map { it.cell to it.color })
        }
        var twice = 0; var nights = 0; var saved = 0; var over = 0
        for (g in Game.entries) for (k in 1L..8L) { val s = Sim.of(g, "paris", k); val b = Bot(s, true); var n = 0; var last = emptySet<Gift>(); val told = HashSet<Pair<Int, Int>>()
            while (s.state.phase != Phase.OVER && s.state.day < 12) { if (s.state.phase == Phase.CHOICE) { val now = s.state.gifts.toSet(); nights++; if (now == last) twice++; last = now }
                if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
                // Un lieu frole la defaite puis se vide : le bot ne sauve presque jamais personne lui-meme.
                if (n % 4000 == 0) { s.state.stations.firstOrNull()?.let { it.waiting.clear(); it.overload = .8f }; s.state.shops.firstOrNull()?.let { it.pins = 0; it.overload = .8f } }; s.step(dt)
                for (e in s.events) if (e is Event.Saved) { saved++; assertTrue(told.add(e.station to s.state.day)); assertTrue((s.state.stations.firstOrNull { it.id == e.station }?.overload ?: s.shop(e.station)!!.overload) <= 0f) }; s.events.clear() }
            if (s.state.phase == Phase.OVER) over++ }
        println("SOIRS $nights, $twice paires repetees, $saved sauvetages, $over defaites"); assertTrue("$twice sur $nights", twice <= nights / 12); assertTrue(saved > 5)
    }

    /** Une bete couchee que personne ne chasse : la file attend derriere, sans se monter dessus. */
    @Test fun carsWaitBehindBeasts() {
        var run = 0; var hit = 0
        for ((c, k) in listOf("jaipur" to 3L, "jaipur" to 8L, "istanbul" to 3L, "rome" to 5L)) { val s = Sim.of(Game.ROAD, c, k); val b = Bot(s, true); var n = 0
            while (s.state.phase != Phase.OVER && s.state.day < 6) { if (s.state.phase == Phase.CHOICE || n < 60 * 90 && n % 45 == 0) b.act(); n++; s.step(dt); s.events.clear(); s.state.shops.forEach { it.overload = 0f }; if (n % 30 != 0) continue
                val l = s.state.cars.filter { !it.stopped && !it.bike && it.way.size > it.i + 1 }; run += l.size
                for (x in l) for (y in l) if (x.id < y.id && x.way[x.i] == y.way[y.i] && x.way[x.i + 1] == y.way[y.i + 1] && abs(x.s - y.s) < 13f) hit++ } }
        println("BETES $hit sur $run"); assertTrue("$hit sur $run", run > 5000 && hit < run * .004f)
    }

    /** Une diagonale remplacee puis effacee ne fait jamais revenir l'ancien angle, et un ouvrage defait rentre aussitot, meme en pause. */
    @Test fun erasedRoadsStayErased() {
        val s = Sim("paris", 9, road = true); s.state.run { roadStock = 40; bridges = 9; shops.clear(); houses.clear(); cars.clear() }; val r = Sim(s.state)
        val o = (4..18).flatMap { y -> (4..34).map { y * 64 + it } }.first { c -> (-2..2).all { y -> (-2..2).all { x -> Cell.pos(c + y * 64 + x).let { !r.land.water(it, 9f) && !r.land.hill(it, 9f) } } } }
        assertTrue(r.addRoad(o, o + 1) && r.addRoad(o + 1, o + 65)); assertTrue(r.addRoad(o, o + 65)); assertEquals(1, r.state.roads.size)
        r.dropRoad(o, o + 65); assertEquals(0, r.state.roads.size); r.addRoad(o, o + 65); r.undoRoad(o, o + 65); assertEquals("l'angle efface ne revient pas", 0, r.state.roads.size)
        for (d in listOf(1, -1, 64)) assertTrue("rue $d : " + r.events, r.addRoad(o, o + d)); r.state.roundStock = 1; assertTrue("${r.state.roads.map(Cell::ends)} ${r.events}", r.addRound(o)); assertEquals(0, r.roundsFree()); r.dropRoad(o, o + 64); assertEquals("rendu en pause", 1, r.roundsFree())
        // Une autoroute qu'on deplace par un bout ne fait pas rentrer le rond-point de l'autre.
        r.state.highwayStock = 1; val far = r.land.let { _ -> (4..18).flatMap { y -> (4..34).map { y * 64 + it } }.filter { r.ramp(it) && Cell.pos(it).dist(Cell.pos(o)) > Sim.HIGHWAY_MIN * 1.3f } }; val to = far.first { r.addHighway(o, it) }
        assertTrue(r.addRound(o)); val k = Cell.key(o, to); r.dropHighway(k, false); assertTrue(r.addHighway(o, far.first { it != to })); r.tidy(); assertEquals("garde", 0, r.roundsFree())
        r.dropHighway(r.state.highways.last()); assertEquals("rendu", 1, r.roundsFree())
    }

    /** Deux batiments d'une meme couleur, trop peu de voitures : celui qui deborde est servi d'abord. */
    @Test fun theMostPressedIsServedFirst() {
        var first = 0; var all = 0
        for (k in 1L..12L) for (c in listOf("paris", "bordeaux", "berlin")) { val s = Sim.of(Game.ROAD, c, k * 982_451_653L % 1_000_000_007L); val st = s.state; val b = Bot(s, true); var n = 0
            fun twins() = st.shops.groupBy { it.color }.values.firstOrNull { l -> l.size > 1 && l.all { b -> s.net.touches(b.cell) } }
            while (st.phase != Phase.OVER && st.day < 13 && (st.phase != Phase.PLAY || twins() == null)) { if (n++ % 45 == 0 || st.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }
            if (st.phase != Phase.PLAY) continue
            val two = twins() ?: continue; val (old, young) = two.sortedBy { it.id }
            val far = st.houses.filter { it.color == old.color && s.net.length(it.cell, old.cell) < 1e8f && s.net.length(it.cell, young.cell) < 1e8f }; if (far.size < 3) continue
            st.cars.forEach { it.stopped = true; it.to = -1; it.loaded = false; it.timer = if (far.any { h -> h.id == it.home }) 0f else 99f }; st.shops.forEach { it.pins = 0 }; old.pins = 1; young.pins = 9; young.overload = .5f
            repeat(60) { if (st.cars.none { !it.stopped && !it.loaded }) s.step(dt) }; val t = st.cars.filter { !it.stopped }.groupBy { it.to }; all++; if ((t[young.id]?.size ?: 0) > (t[old.id]?.size ?: 0)) first++ }
        println("PRESSES $first sur $all"); assertTrue("$first sur $all", all >= 4 && first >= all - 1)
    }

    /** Une rue effacee plus loin : les voitures en route changent de chemin sans sauter ; celles qui y roulaient finissent de la parcourir. */
    @Test fun detours() {
        var tried = 0; var turned = 0; var far = 0f; var sum = 0f; var seen = 0
        for ((c, k) in listOf("bordeaux" to 5L, "londres" to 7L, "berlin" to 9L)) {
            val s = Sim.of(Game.ROAD, c, k); val b = Bot(s, true, true); val rnd = kotlin.random.Random(k); var n = 0
            while (s.state.phase != Phase.OVER && s.state.day < 6) {
                if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
                s.step(dt); s.events.clear(); if (n % 200 != 0 || s.state.phase != Phase.PLAY || s.state.roads.isEmpty()) continue
                val e = s.state.roads.toList().random(rnd); val (x, y) = Cell.ends(e)
                val on = s.state.cars.filter { !it.stopped && !s.net.fast(it.way[it.i], it.way[it.i + 1]) }.associateWith { Triple(s.carPos(it).first, it.way, Cell.key(it.way[it.i], it.way[it.i + 1]) == e) }
                s.net.drop(x, y); s.step(dt); tried++
                for ((car, was) in on) if (!car.stopped) { val d = s.carPos(car).first.dist(was.first); if (car.way !== was.second) turned++; far = max(far, d); sum += d; seen++; assertTrue("$c : une voiture saute de $d", d < 24f) }
                s.net.add(x, y)
            }
        }
        println("DETOURS $turned pour $tried rues effacees ; saut moyen ${sum / seen}, le plus grand $far"); assertTrue(turned > 5)
    }

    /** Les rames d'une meme ligne se suivent sans rouler l'une dans l'autre. */
    @Test fun tramsKeepApart() {
        val rows = CITIES.flatMap { c -> (1L..3L).map { c.id to it } }.parallelStream().map { (c, k) ->
            val s = Sim.of(Game.RAIL, c, k * 982_451_653L % 1_000_000_007L); val b = Bot(s, true, true); var n = 0; val sum = IntArray(4)
            while (s.state.phase != Phase.OVER && s.state.day < 16) {
                if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
                s.step(dt); s.events.clear(); if (n % 30 != 0 || s.state.phase != Phase.PLAY) continue
                for (g in s.state.fleet.filter { laid(it.line) }.groupBy { it.line }.values) { sum[0] += g.size
                    for (i in g.indices) for (j in 0 until i) { val x = g[i]; val y = g[j]; if (x.from != y.from || x.to != y.to) continue
                        if (x.stopped && y.stopped) sum[2]++ else if (!x.stopped && !y.stopped && abs(x.s - y.s) < 22f) sum[1]++ else if (x.stopped != y.stopped) sum[3]++ } }
            }
            Triple(c, sum, s.state) }.toList()
        val all = rows.sumOf { it.second[0] }; val hit = rows.sumOf { it.second[1] }; assertTrue("$hit rames l'une dans l'autre sur $all", hit < all * .004f)
        println("RAMES ${rows.sumOf { it.second[0] }} l'une dans l'autre ${rows.sumOf { it.second[1] }} a quai ensemble ${rows.sumOf { it.second[2] }} voyageurs ${rows.sumOf { it.third.delivered }} jours ${rows.map { it.third.time / Sim.DAY }.average()}")
    }

    /** Sur un ecran a 120 images par seconde, et en vitesse rapide, les vehicules avancent d'autant a chaque image. */
    @Test fun movesSmoothly() {
        for (g in Game.entries) for (fast in listOf(1f, 2.2f)) {
            val s = Sim.of(g, CITIES[1].id, 41); val b = Bot(s, true, true); var n = 0
            while (s.state.phase != Phase.OVER && s.state.day < 3) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }
            fun all(): Map<Int, Pair<V2, Float>> = s.state.fleet.filter { !it.stopped }.associate { it.id to (s.car(it, 0).first to it.v) } + s.state.cars.filter { !it.stopped && it.way.size > 1 }.associate { it.id to (s.net.place(it).first to it.v) }
            var acc = 0f; var was = all(); var bad = 0; var seen = 0; val d = 1 / 120f * fast
            repeat(2400) {
                acc += d; while (acc >= dt) { s.step(dt); acc -= dt }; s.events.clear(); s.ahead = acc
                if (s.state.phase == Phase.CHOICE) b.act()
                val now = all(); for ((k, x) in now) was[k]?.let { y -> if (min(x.second, y.second) > 40f && abs(x.second - y.second) < 3f) { seen++; if (abs(x.first.dist(y.first) - x.second * d) > .4f * x.second * d) bad++ } }; was = now
            }
            println("FLUIDE $g x$fast : $bad images irregulieres sur $seen"); assertTrue("$g saccade : $bad sur $seen", seen > 500 && bad < seen * .1f)
        }
    }

    /** Rues en pente de la maquette : la chaussee reste d'un seul tenant d'un bord a l'autre et a chaque carrefour, a plat aux portes et sur les parkings. */
    @Test fun slopesHoldTogether() {
        val seen = java.util.concurrent.atomic.AtomicInteger(); val worst = java.util.concurrent.ConcurrentHashMap<String, Float>()
        CITIES.flatMap { c -> (1L..2L).map { c.id to it } }.parallelStream().forEach { (c, k) ->
            val s = play(c, k, true, 8, game = Game.ROAD); val up = com.demalet.minitransport.stage.Slopes(s.net, s.land); if (up.pieces.isEmpty()) return@forEach
            fun note(what: String, v: Float) { worst.merge(what, v, ::maxOf) }
            for (h in s.state.houses) note("porte", up.deck(h.pos)); for (b in s.state.shops) for (a in -12..12 step 4) note("parking", up.deck(b.pos + b.way.perp() * a.toFloat()))
            for (p in up.pieces) { seen.incrementAndGet(); val d = (p.b - p.a).unit(); val n = d.perp(); val l = p.a.dist(p.b).toInt()
                for (m in 0 until l) for (e in -14..14 step 2) { val q = p.a + d * m.toFloat() + n * e.toFloat(); val y = up.deck(q); note(if (abs(e) < 12) "en long" else "bord en long", abs(up.deck(q + d) - y)); if (e < 14) note(if (abs(e) < 12) "en travers" else "bord en travers", abs(up.deck(q + n) - y)) } }
        }
        println("PENTES ${seen.get()} troncons : " + worst.entries.sortedBy { it.key }.joinToString { "${it.key} ${"%.2f".format(it.value)}" }); assertTrue(seen.get() > 100)
        assertTrue("porte", worst["porte"]!! < .1f); assertTrue("parking", worst["parking"]!! < .6f); assertTrue("marche", worst["en long"]!! < 1.2f)
    }

    /** Le record : son allure soir apres soir, et la couronne quand il tombe, une seule fois. */
    @Test fun recordFalls() {
        val old = play("paris", 3, true); val r = Rival(old.state)
        assertEquals(old.state.delivered, r.total); assertEquals(0, r.at(0)); assertEquals(r.total, r.at(old.state.day + 5))
        for (d in 1..old.state.day) assertTrue("jour $d", r.at(d) >= r.at(d - 1))
        val s = Sim("paris", 4); s.rival = r; s.state.delivered = r.total - 1; s.events.clear()
        s.arrived(); assertFalse(s.crowned); s.arrived(); s.arrived()
        assertTrue(s.crowned); assertEquals(1, s.events.count { it is Event.Record })
        // Une partie reprise au-dela du record ne le refete pas.
        val again = Sim(s.state); again.rival = r; assertTrue(again.crowned); again.events.clear(); again.arrived(); assertEquals(0, again.events.count { it is Event.Record })
    }
    /** En pause, la carte ne rougit que la ou ca coince : jamais partout, et presque toujours quand la partie se perd. */
    @Test fun strainShowsTheBottleneck() {
        for (g in Game.entries) {
            val r = CITIES.flatMap { c -> (if (long) 2L..4L else 3L..3L).map { c.id to it } }.parallelStream().map { (c, k) ->
                val s = Sim.of(g, c, k * 982_451_653L % 1_000_000_007L); val b = Bot(s, true, true); var n = 0; val share = ArrayList<Float>()
                fun red(): Pair<Int, Int> = if (s.state.road) s.strain.streets().count { it.value > .3f } to s.state.roads.size else s.state.network.sumOf { l -> (0 until l.segments).count { s.strain.rail(l, it) > .3f } } to s.state.network.sumOf { it.segments }
                while (s.state.phase != Phase.OVER && s.state.day < 60) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear(); if (n % 1800 == 0) red().let { (x, y) -> if (y > 0) share += x / y.toFloat() } }
                val end = red(); val jam = Regex("carrefour|bouchon|gênaient|peinaient").containsMatchIn(s.verdict()?.text ?: "")
                // Une ville perdue sans bouchon (maisons non reliees, trop loin) n'a rien a rougir : seule la circulation mise en cause compte comme muette.
                if (s.state.road && end.first == 0 && !jam) Triple(share.average().toFloat(), 0f, -1) else Triple(share.average().toFloat(), end.first / max(1, end.second).toFloat(), end.first) }.toList()
            println("STRAIN ${g.name} en cours ${"%.3f".format(r.map { it.first }.average())} max ${"%.2f".format(r.maxOf { it.first })} fin ${"%.3f".format(r.map { it.second }.average())} troncons ${r.map { it.third }.sorted()} ")
            run { assertTrue("${g.name} rougit trop", r.maxOf { it.first } < .15f); assertTrue("${g.name} muet", r.count { it.third != 0 } > r.size * .85f && r.count { it.third > 0 } > r.size * .7f) }
        }
    }

    /** On roule a gauche la ou c'est l'usage : chacun reste de son cote, sur la rue comme dans l'anneau d'un rond-point. */
    @Test fun someTownsKeepLeft() {
        assertTrue(CITIES.map { it.id }.containsAll(KEEP_LEFT))
        for (id in listOf("paris", "londres")) {
            val s = Sim(GameState(id, 5, road = true, roadStock = 99, roundStock = 1)); val k = if (id == "londres") -1f else 1f; assertEquals(k, s.net.hand)
            val base = (300..1200).first { c -> val x = c % 64; val y = c / 64; x in 5..34 && y in 5..16 && (-3..3).all { d -> !s.shut(c + d) && !s.shut(c + 64 * d) && !s.land.water(Cell.pos(c + d), 20f) && !s.land.water(Cell.pos(c + 64 * d), 20f) && !s.land.hill(Cell.pos(c + d), 20f) && !s.land.hill(Cell.pos(c + 64 * d), 20f) } }
            for (d in -3..2) { assertTrue(s.addRoad(base + d, base + d + 1)); assertTrue(s.addRoad(base + 64 * d, base + 64 * d + 64)) }
            val car = Car(1, 0, way = (-3..3).map { base + it }, stopped = false, s = 20f); val (p, d) = s.net.place(car)
            assertEquals(k * Roads.LANE, (p - Cell.pos(base - 3)).let { it.x * d.perp().x + it.y * d.perp().y }, .6f)
            assertTrue(s.addRound(base)); val o = Cell.pos(base); var turned = 0f; var was: Float? = null
            val c = Car(2, 0, way = (-3..3).map { base + it }, stopped = false); s.net.flow(listOf(c), .01f, {}, {})
            repeat(1200) { s.net.flow(listOf(c), .01f, {}, {}); if (!c.stopped) { val q = s.net.place(c).first - o; if (q.len < 24f) { val a = kotlin.math.atan2(q.y, q.x); was?.let { w -> turned += (a - w + 9.4247f).mod(6.2832f) - 3.1416f }; was = a } } }
            assertTrue("$id tourne de $turned", -k * turned in 1.6f..4.6f)
        }
    }

    /** Un joueur automatique qui tente l'exploit de cette ville : la partie, arretee quand il est accompli ou perdu, ou [short] voyageurs avant. */
    private fun attempt(game: Game, city: String, seed: Long, short: Int = 0): Sim {
        val s = Sim.of(game, city, seed * 982_451_653L % 1_000_000_007L); val b = Bot(s, vow = s.feat); var n = 0
        while (s.state.phase != Phase.OVER && s.state.day < 40 && !s.state.feat && !s.featLost && (short == 0 || s.state.delivered < s.featGoal - short)) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }
        return s
    }
    @Test fun featReach() { org.junit.Assume.assumeTrue(System.getenv("FEAT") != null)
        for (g in Game.entries) for (c in CITIES) { val f = Feat.of(g, c.id); if (f.name !in System.getenv("FEAT")!!) continue
            println("FEAT ${c.id} $f ${Feat.goal(g, c.id)} " + (1L..12).toList().parallelStream().map { k -> val s = Sim.of(g, c.id, k * 982_451_653L % 1_000_000_007L); val b = Bot(s, vow = f); var n = 0
                while (s.state.phase != Phase.OVER && s.state.day < 40 && !s.featLost) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }; s.state.delivered }.toList().sorted()) } }

    /** Chaque ville a un exploit, hors de portee d'une partie ordinaire et a la portee d'un joueur qui s'y tient ; il ne s'accomplit ni en partie libre, ni au defi du jour. */
    @Test fun everyTownHasAFeat() {
        val all = Game.entries.flatMap { g -> CITIES.map { g to it.id } }; File("build/atlas").mkdirs()
        val r = all.parallelStream().map { (g, c) ->
            val f = Feat.of(g, c); val k = (1L..24).firstOrNull { attempt(g, c, it).state.feat }
            if (System.getenv("GALERIE") != null && k != null) File("build/atlas/feat_${g.name.lowercase()}_$c.json").writeText(Json.encodeToString(attempt(g, c, k, 3).state))
            assertTrue("$c $f trop bas", Feat.goal(g, c) > goals(g, c)[0]); Triple(f, "${g.name} $c $f ${Feat.goal(g, c)}", k) }.toList()
        for (x in r) println("EXPLOIT ${x.second} essai ${x.third}")
        for ((f, l) in r.groupBy { it.first }) assertTrue("$f presque impossible : ${l.filter { it.third == null }.map { it.second }}", l.count { it.third != null } > l.size * .7f)
        assertEquals(Feat.entries.toSet(), r.map { it.first }.toSet())
        assertTrue(Sim.of(Game.RAIL, "paris", 5, free = true).feat == null); assertTrue(Daily(java.time.LocalDate.of(2026, 12, 25)).start().feat == null)
        // Une faute breve se rattrape, une longue perd l'exploit une fois pour toutes.
        val s = Sim.of(Game.ROAD, "lyon", 5); assertEquals(Feat.of(Game.ROAD, "lyon"), s.feat); s.featOpen = true; s.state.blot = Feat.GRACE - .01f; assertFalse(s.featLost)
        val t = Sim.of(Game.RAIL, "paris", 5); t.featOpen = true; t.state.lines = 6; t.state.trams = 6; t.state.bridges = 9; repeat(3) { t.state.stations += Station(900 + it, Place.ROND, 300f + 60 * it, 200f, 0f) }
        val ids = t.state.stations.map { it.id }; for (q in 0..3) assertTrue(t.open(ids[q % ids.size], ids[(q + 1) % ids.size]) != null)
        repeat(((Feat.GRACE + 1f) / dt).toInt()) { t.step(dt) }; assertTrue(t.featLost); assertEquals(1, t.events.count { it is Event.Feat && !it.won })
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
        org.junit.Assume.assumeTrue(long)
        val problems = ArrayList<String>()
        for (game in Game.entries) {
            if (System.getenv("JEU")?.let { it != game.name } == true) continue
            val road = game.name.lowercase()
            val some = System.getenv("VILLES")?.split(" ")
            val mid = CITIES.filter { c -> some == null || c.id in some }.map { c ->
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
            if (some != null) continue
            if (mid[0] < mid.drop(1).average() + 1f) problems += "$road : la premiere ville doit etre la plus facile"
            if (mid.take(5).average() < mid.takeLast(5).average() + .7) problems += "$road : la difficulte ne monte pas"
        }
        assertTrue(problems.toString(), problems.isEmpty())
    }

    /** Partie expert : un geste peut revenir sur lui-meme, jamais sur les precedents ; et la partie se relit comme telle. */
    @Test fun lasting() {
        val s = Sim.of(Game.RAIL, "londres", 5, hard = true); val (a, b, c) = s.state.stations.map { it.id }
        s.settle(); val l = s.open(a, b)!!; s.extend(l, true, c); s.remove(l, c); assertEquals(listOf(a, b), l.stops)
        s.extend(l, true, c); s.extend(l, true, a); assertTrue(l.loop); s.loosen(l); assertFalse(l.loop); s.extend(l, true, a); assertTrue(l.loop)
        s.settle(); s.loosen(l); s.remove(l, b); assertFalse(s.close(l)); assertTrue(l.loop && l.stops.size == 3 && s.line(l.id) === l)
        assertTrue(s.events.any { it is Event.Refused && it.why == Sim.LASTING })
        val r = Sim.of(Game.ROAD, CITIES[0].id, 5, hard = true); val h = r.state.houses[0]; val x = r.state.shops.first { it.color == h.color }
        r.settle(); assertTrue(r.link(h.cell, x.cell, .5f)); val k = r.state.roads.toList(); assertTrue(k.isNotEmpty())
        Cell.ends(k.last()).let { (p, q) -> r.dropRoad(p, q); assertFalse(k.last() in r.state.roads); assertTrue(r.addRoad(p, q)) }
        r.settle(); for (e in r.state.roads.toList()) Cell.ends(e).let { (p, q) -> r.dropRoad(p, q) }; assertEquals(k.toSet(), r.state.roads.toSet())
        assertTrue(Json.decodeFromString<GameState>(Json.encodeToString(r.state)).hard)
    }

    /** Defi du jour : la date donne tout, chaque regle revient, et chacune fait une partie qui dure sans s'eterniser. */
    @Test fun dailies() {
        val from = java.time.LocalDate.of(2026, 12, 25); val year = List(400) { Daily(from.plusDays(it.toLong())) }
        assertEquals(Twist.entries.toSet(), year.map { it.twist }.toSet()); assertTrue(year.all { it.twist.game == it.game && Daily.of(it.id).date == it.date })
        // Les defis d'avant le 28 decembre 2026 gardent leur jeu ; ensuite les deux alternent, et chacun passe par toutes les villes.
        val turns = year.filter { it.id >= 20261228 }; assertTrue(turns.zipWithNext().all { (a, b) -> a.game != b.game }); for (g in Game.entries) assertEquals(CITIES.map { it.id }.toSet(), turns.filter { it.game == g }.map { it.city }.toSet())
        assertTrue(turns.zipWithNext().all { (a, b) -> a.city != b.city })
        val two = List(800) { Daily(java.time.LocalDate.of(2026, 12, 28).plusDays(it.toLong())) }.groupBy { it.game to it.city }; for ((k, l) in two) assertEquals("$k", Twist.entries.count { it.game == k.first }, l.map { it.twist }.toSet().size)
        for (d in year.take(40)) { val a = d.start().state; val b = d.start().state; assertEquals(Json.encodeToString(a), Json.encodeToString(b)); assertEquals(d.id, a.daily) }
        val weeks = Daily.weeks(from); assertEquals(35, weeks.size); assertTrue(from in weeks.takeLast(7) && weeks[0].dayOfWeek == java.time.DayOfWeek.MONDAY)
        val problems = ArrayList<String>()
        for (t in Twist.entries) {
            val l = year.filter { it.twist == t }.take(24)
            fun run(active: Boolean) = l.parallelStream().map { d -> val s = d.start(); val b = Bot(s, active); var n = 0
                while (s.state.phase != Phase.OVER && s.state.day < 40) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }; s }.toList()
            val a = run(true); val d = a.map { it.state.time / Sim.DAY }.sorted(); val z = run(false).map { it.state.time / Sim.DAY }.sorted(); val stars = a.map { stars(it.state.game, it.state.city, it.state.delivered, it.state.twist) }.sorted()
            println("DEFI ${t.name} ${d.joinToString { "%.1f".format(it) }} v=${a.map { it.state.delivered }.sorted()[a.size / 2]} etoiles=$stars passif=${"%.1f".format(z[z.size / 2])}")
            if (d[d.size / 2] < 3f) problems += "$t : trop dur"; if (d[d.size / 2] > 16f) problems += "$t : trop long"; if (d[d.size / 2] < z[z.size / 2] + .6f) problems += "$t : jouer ne paie pas"
            // Ni donnees, ni hors d'atteinte : la troisieme etoile se merite.
            if (stars.count { it == 3 } !in 4..18) problems += "$t : trois etoiles ${stars.count { it == 3 }} fois sur 24"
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
        for (g in listOf(Game.ROAD)) {
            val s = play(CITIES[0].id, 3, true, 2, game = g)
            val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state)))
            assertTrue(r.net.nodes.isNotEmpty()); assertEquals(s.net.nodes, r.net.nodes);
            if (g == Game.ROAD) for (h in s.state.houses) for (b in s.state.shops) assertEquals(s.net.length(h.cell, b.cell), r.net.length(h.cell, b.cell), .01f)
        }
    }

    /** Chaque partie commence avec un batiment et deux maisons de sa couleur, dans la partie visible de la carte. */
    @Test fun everyTownHasAStart() {
        val bad = ArrayList<String>()
        for (g in listOf(Game.ROAD)) for (c in CITIES) for (k in 1L..40) {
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

    /** Une autoroute sort dans le prolongement de sa rue et rentre de meme : ni angle vif, ni saut, ni voiture qui se retourne. */
    @Test fun flyoversCurve() {
        val ends = listOf(-7 to -5, 3 to -5, -7 to 0, -1 to -3, -6 to 4, 4 to 0, -2 to 1, 8 to 0, -8 to 6, 4 to 5, 6 to -5, 1 to 1)
        val (u, c0) = CITIES.firstNotNullOf { c -> val s = Sim(c.id, 9, road = true); (11..29).flatMap { x -> (6..15).map { y -> V2(x * 40f, y * 40f) } }.firstOrNull { o -> ends.all { (x, y) -> s.ramp(Cell.of(V2(o.x + x * 40f, o.y + y * 40f))) } }?.let { s to it } }
        u.state.run { roadStock = 900; highwayStock = 9; roundStock = 3; bridges = 99; tunnels = 99; shops.clear(); houses.clear(); cars.clear(); nextHouse = 1e9f }
        val s = Sim(u.state); fun cell(x: Int, y: Int) = Cell.of(V2(c0.x + x * 40f, c0.y + y * 40f))
        fun way(vararg c: Pair<Int, Int>) { for (i in 1 until c.size) { var a = cell(c[i - 1].first, c[i - 1].second); val b = cell(c[i].first, c[i].second); while (a != b) { val m = Cell.toward(a, b); s.addRoad(a, m); a = m } } }
        // Dans l'axe, a angle droit, en tete-a-queue, sur une rue qui continue, depuis un rond-point, et deux qui se croisent.
        way(-10 to -5, -7 to -5); way(3 to -5, 6 to -5); way(-10 to 0, -7 to 0); way(-1 to -3, 2 to -3); way(-10 to 4, -4 to 4); way(4 to 0, 4 to 5); way(8 to -5, 8 to 5); way(8 to 0, 10 to 0); way(-2 to 1, 1 to 1); way(-10 to 6, -8 to 6)
        fun fly(a: Pair<Int, Int>, b: Pair<Int, Int>) = assertTrue("$a $b", s.addHighway(cell(a.first, a.second), cell(b.first, b.second)))
        fly(-7 to -5, 3 to -5); fly(-7 to 0, -1 to -3); fly(-6 to 4, 4 to 0); fly(-2 to 1, 8 to 0); fly(-8 to 6, 4 to 5); fly(6 to -5, 1 to 1)
        assertTrue(s.addRound(cell(8, 0)))
        s.state.shops += Shop(500, 0, cell(10, 0), 0, 0f); s.state.day = 7; s.state.time = 7.3f * Sim.DAY; s.state.tunnels = 0; File("build").mkdirs(); File("build/demo19.json").writeText(Json.encodeToString(s.state))
        for (k in s.state.highways) { val (a, b) = Cell.ends(k); val t = s.net.fly(a, b); assertTrue("detour", t.length < Cell.pos(a).dist(Cell.pos(b)) * 1.5f)
            for (m in 8 until t.length.toInt() - 8 step 8) { val d = t.dir(m - 4f); val e = t.dir(m + 4f); assertTrue("angle vif", d.x * e.x + d.y * e.y > .8f) }
            for ((x, y) in listOf(a to b, b to a)) { val d = s.net.lead(x, y); val turns = s.net.around(x).filter { !s.net.fast(x, it) }.map { n -> s.net.lead(x, n).let { d.x * it.x + d.y * it.y } }
                if (turns.isNotEmpty()) assertTrue("demi-tour en ${Cell.pos(x)} : $turns", turns.max() < .8f && turns.min() < .1f) }
            assertEquals(t.length, s.net.fly(b, a).length, .1f) }
        // Une voiture traverse tout : sa place et son cap ne sautent jamais.
        val from = cell(-10, -5); val to = cell(8, 5); val car = Car(1, -1); val path = s.net.path(from, to)!!; assertTrue(path.zipWithNext().any { (a, b) -> s.net.fast(a, b) })
        for (p in listOf(path, s.net.path(cell(-10, 0), cell(2, -3))!!, s.net.path(cell(-10, 6), cell(4, 0))!!)) { car.way = p; car.i = 0; car.s = 0f; car.stopped = false; car.v = 0f; var was: Pair<V2, V2>? = null; var n = 0
            while (!car.stopped && n++ < 4000) { s.net.flow(listOf(car), 1 / 60f, {}, { fail("perdue") }); if (car.stopped) break; val now = s.net.place(car)
                was?.let { (q, d) -> val go = q.dist(now.first); assertTrue("saut de $go en ${now.first}", go < 6.5f); assertTrue("tete-a-queue en ${now.first}", d.x * now.second.x + d.y * now.second.y > .55f) }; was = now }
            assertTrue(car.stopped) }
    }

    /** Une autoroute contourne maisons et batiments, ne frole pas une rue tant qu'elle est basse, et rien ne se construit dessous. */
    @Test fun flyoversKeepClear() {
        val rng = kotlin.random.Random(5); var ways = 0; var hit = 0; var low = 0; var worst = 0L; var sum = 0L; var calls = 0; var raw = 0; var snug = 999f; var sharp = 0
        repeat(60) { n ->
            val s = Sim(CITIES[n % CITIES.size].id, n.toLong(), road = true); val o = s.land.center; val g = s.state
            g.shops.clear(); g.houses.clear(); g.cars.clear(); g.nextHouse = 1e9f; g.roadStock = 900; g.highwayStock = 9; g.bridges = 99; g.tunnels = 99; g.time = 1f
            val all = (0 until 900).map { Cell.of(o + V2((rng.nextInt(25) - 12) * 40f, (rng.nextInt(15) - 7) * 40f)) }
            val busy = HashSet<Int>(); for (c in all) { if (g.houses.size > 26 || !s.ramp(c) || c in busy) continue; busy += c; g.houses += House(1000 + g.houses.size, 0, c, 0f) }
            for (c in all) { if (g.shops.size > 3) break; val b = Shop(2000 + g.shops.size, 0, c, rng.nextInt(4), 0f); if (c !in busy && s.ramp(c) && b.covers.all { it !in busy && s.ramp(it) }) { busy += c; busy += b.covers; g.shops += b } }
            val u = Sim(g); var k = 0
            for (i in 0 until 60) { var c = all[rng.nextInt(all.size)]; if (c in busy) continue; repeat(6) { val d = all[rng.nextInt(all.size)]; val to = Cell.toward(c, d); if (to !in busy && u.addRoad(c, to)) c = to } }
            while (k++ < 40 && u.state.highways.size < 3) { val a = all[rng.nextInt(all.size)]; val b = all[rng.nextInt(all.size)]; if (a in busy || b in busy || a == b || Cell.pos(a).dist(Cell.pos(b)) < 200f) continue
                val t0 = System.nanoTime(); u.addHighway(a, b); for (h in u.state.highways) Cell.ends(h).let { (x, y) -> u.net.fly(x, y) }; if (n > 5) worst = max(worst, System.nanoTime() - t0); sum += System.nanoTime() - t0; calls++ }
            for (h in u.state.highways) { val (a, b) = Cell.ends(h); val t = u.net.fly(a, b); ways++; val l = t.length
                fun over(q: V2) = u.state.houses.any { it.pos.dist(q) < 25f } || u.state.shops.any { max(abs(it.body.x - q.x), abs(it.body.y - q.y)) < 44f }
                if (Flyover { null }.trace(Cell.pos(a), a, emptyList(), Cell.pos(b), b, emptyList(), emptyList()).samples(5f).any(::over)) raw++
                // Aucun virage plus serre que le tablier n'est large.
                t.samples(6f).let { q -> for (i in 4 until q.size - 4) { val v = (q[i] - q[i - 1]).unit(); val w = (q[i + 1] - q[i]).unit(); val r = 6f / kotlin.math.acos((v.x * w.x + v.y * w.y).coerceIn(-1f, 1f)).coerceAtLeast(1e-4f); if (r < snug) snug = r; if (r < 14f) { sharp++; break } } }
                val pts = t.samples(5f); if (pts.any(::over)) { hit++; println("SUR $n l=${l.toInt()} corde ${Cell.pos(a).dist(Cell.pos(b)).toInt()} m=${pts.indices.filter { over(pts[it]) }.map { it * 5 }} voisins ${u.net.around(a).size}/${u.net.around(b).size} autres ${u.state.highways.indexOf(h)}") }
                if ((8 until (l / 5).toInt() - 8).any { i -> val m = i * 5f; val q = t.at(m); Flyover.rise(m, l) < 9f && u.state.roads.any { r -> val (x, y) = Cell.ends(r); x != a && y != a && x != b && y != b && distToSegment(q, Cell.pos(x), Cell.pos(y)) < 14f } }) low++ }
            // Rien ne nait dessous.
            u.state.nextHouse = 0f; val old = u.state.houses.map { it.id }.toSet() + u.state.shops.map { it.id }; repeat(60 * 90) { u.step(1 / 60f) }
            for (h in u.state.houses) if (h.id !in old) assertTrue("maison sous l'autoroute", u.state.highways.none { k2 -> val (a, b) = Cell.ends(k2); u.net.fly(a, b).dist(h.pos) < 25f })
        }
        println("AUTOROUTES $ways, sur une maison $hit (tout droit $raw), sur une rue basse $low, pire calcul ${worst / 1000} us, moyen ${sum / 1000 / calls} us")
        println("RAYON le plus court $snug, trop serres $sharp"); assertTrue("$hit sur $ways", hit * 60 < ways); assertTrue("virages trop serres : $sharp", sharp * 60 < ways)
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
        for (c in CITIES) for (k in 1L..(if (long) 12L else 4L)) {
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
        println("FERRY essaye sur $tried parties"); assertTrue(tried > if (long) 60 else 20)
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
    }

    /** Ville de routes jouee par l'automate, sans jamais perdre, jusqu'a ce que la condition soit remplie. */
    private fun until(id: String, seed: Long, days: Float, ok: (Sim, List<Event>) -> Boolean): Sim? {
        val s = Sim.of(Game.ROAD, id, seed); val b = Bot(s); var n = 0
        while (s.state.time < days * Sim.DAY) {
            if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act()
            s.state.shops.forEach { it.overload = 0f; it.pins = min(it.pins, 9) }; s.events.clear(); s.step(dt); if (ok(s, s.events)) return s
        }
        return null
    }

    /** Chaque ville de routes a son caractere : il se montre des le deuxieme jour, jamais le premier, et survit a une reprise. */
    @Test fun everyTownHasItsManner() {
        val bad = java.util.concurrent.ConcurrentLinkedQueue<String>()
        CITIES.parallelStream().forEach { c ->
            val kind = TRAITS[c.id]; val calm = until(c.id, 4, .98f) { s, e -> e.any { it is Event.Festive || it is Event.Peak || it is Event.Passing } || s.state.cars.any { it.bike } || s.state.houses.any { it.color == CAB } || s.state.habit?.let { it.fall > 0f || it.cover.isNotEmpty() } == true || s.net.climbs.isNotEmpty() }
            if (calm != null) bad += "${c.id} : deja le premier jour"
            if (kind == null) { if (Sim.of(Game.ROAD, c.id, 4).manners != null) bad += "${c.id} : caractere inattendu"; return@forEach }
            val seen = (1L..4L).map { seed -> until(c.id, seed, 5f) { s, e -> when (kind) {
                Trait.VELO -> s.state.cars.any { it.bike && it.loaded }; Trait.LEVIS -> s.manners!!.let { m -> m.crossed().any { m.raised(it) > .99f } }; Trait.PENTE -> s.state.cars.any { k -> !k.stopped && Cell.key(k.way[k.i], k.way[k.i + 1]) in s.net.climbs }
                Trait.NEIGE -> s.state.habit!!.cover.values.any { it > .9f }; Trait.CARAVANE -> s.manners!!.crossed().any { it.lo < s.state.habit!!.s && it.lo > s.state.habit!!.s - 60f }; Trait.MOUSSON -> s.state.habit!!.flood > .9f && s.manners!!.low.isNotEmpty()
                Trait.TAXI -> s.state.cars.any { it.loaded && s.house(it.home)?.color == CAB }; Trait.FETE -> s.state.habit!!.shop >= 0; Trait.VACHE, Trait.CHAT -> s.state.habit!!.beasts.any { s.manners!!.held(it.node) }; Trait.POINTE -> s.state.habit!!.color >= 0 } } }
            val n = seen.count { it != null }; println("CARACTERE ${c.id} $kind vu $n fois sur 4, au jour ${seen.filterNotNull().map { "%.1f".format(it.state.time / Sim.DAY) }}")
            if (n < 3) bad += "${c.id} : $kind ne se voit que $n fois sur 4"
            // Repris en plein milieu, tout continue.
            seen.firstOrNull { it != null }?.let { s -> val r = Sim(Json.decodeFromString<GameState>(Json.encodeToString(s.state))); if (r.net.climbs != s.net.climbs) bad += "${c.id} : pentes perdues a la reprise"; repeat(900) { r.step(dt); s.step(dt) }; if (r.state.delivered < s.state.delivered - 4) bad += "${c.id} : reprise ${r.state.delivered} contre ${s.state.delivered}" }
        }
        // Ni dans un defi, ni dans une partie libre, ni dans une partie commencee avant.
        if (Sim.of(Game.ROAD, "londres", 4, daily = 20261225).manners != null || Sim.of(Game.ROAD, "londres", 4, free = true).manners != null || Sim(GameState("londres", 4, 4, road = true)).manners != null) bad += "caractere hors de propos"
        assertTrue(bad.toString(), bad.isEmpty())
    }

    /** Pont ouvert : aucune voiture dessus. Bete couchee : personne ne la traverse ; touchee, elle libere le carrefour. */
    @Test fun nobodyDrivesThrough() {
        val bad = java.util.concurrent.ConcurrentLinkedQueue<String>()
        listOf("londres", "petersbourg").flatMap { c -> (1L..4L).map { c to it } }.parallelStream().forEach { (c, seed) -> var over = 0; var up = 0
            until(c, seed, 7f) { s, _ -> val m = s.manners!!; for (o in m.crossed()) if (m.raised(o) > .15f) { up++; if (s.state.cars.any { k -> !k.stopped && s.net.place(k).first.let { p -> val v = p - o.mid; abs(v.x * o.way.x + v.y * o.way.y) < o.half && abs(v.x * o.way.y - v.y * o.way.x) < 14f } && Cell.key(k.way[k.i], k.way[k.i + 1]) in o.keys }) over++ }; false }
            println("PONT $c $seed ouvert $up images, $over avec une voiture"); if (over > up * .02f) bad += "$c $seed : $over sur $up" }
        listOf("jaipur", "istanbul").flatMap { c -> (1L..4L).map { c to it } }.parallelStream().forEach { (c, seed) -> var hit = 0; var lain = 0
            until(c, seed, 7f) { s, _ -> val m = s.manners!!; for (b in s.state.habit!!.beasts) if (b.up < 0f && b.t > Manners.WALK + 1.5f) { lain++; val o = Cell.pos(b.node); if (s.state.cars.any { k -> !k.stopped && s.net.place(k).first.dist(o) < 9f && (k.way[k.i] == b.node || k.way[k.i + 1] == b.node) }) hit++ }; false }
            println("BETE $c $seed couchee $lain images, $hit traversee"); if (hit > lain * .02f) bad += "$c $seed : $hit sur $lain" }
        val s = until("jaipur", 1, 9f) { s, _ -> s.state.habit!!.beasts.any { it.t > Manners.WALK + 1f } }!!; val b = s.state.habit!!.beasts.first(); assertTrue(s.manners!!.shoo(Cell.pos(b.node), 30f)); repeat(60) { s.step(dt) }; assertTrue(!s.manners!!.held(b.node))
        // Un chat ne dort jamais longtemps ; une vache, si.
        fun wakes(c: String): Boolean { val k = until(c, 1, 9f) { s, _ -> s.state.habit!!.beasts.any { it.up < 0f && it.t > Manners.WALK + 1f } }!!; val b = k.state.habit!!.beasts.first { it.up < 0f && it.t > Manners.WALK + 1f }
            repeat((Manners.DOZE / dt).toInt()) { k.step(dt) }; return b.up >= 0f }
        assertTrue("chat", wakes("rome")); assertTrue("vache", !wakes("jaipur"))
        assertTrue(bad.toString(), bad.isEmpty())
    }

    /** Chaque caractere au moment ou il agit, a regarder sur l'emulateur (atlas, motif habit). */
    @Test fun habitViews() {
        org.junit.Assume.assumeTrue(System.getenv("GALERIE") != null); File("build/atlas").mkdirs()
        TRAITS.entries.parallelStream().forEach { (id, kind) ->
            val s = until(id, 4, 9f) { s, _ -> val h = s.state.habit!!; val m = s.manners!!; s.state.time > 3f * Sim.DAY && when (kind) {
                Trait.LEVIS -> m.crossed().any { m.raised(it) > .9f }; Trait.CARAVANE -> m.crossed().any { h.s > it.lo + 30f && h.s < it.lo + 60f }; Trait.NEIGE -> h.cover.values.count { it > .6f } > s.state.roads.size / 4; Trait.MOUSSON -> h.flood > .95f
                Trait.VACHE, Trait.CHAT -> h.beasts.any { it.up < 0f && it.t > Manners.WALK + .8f }; Trait.FETE -> h.shop >= 0 && s.dayPart > .6f; Trait.POINTE -> h.color >= 0 && s.dayPart > .15f; Trait.TAXI -> s.state.cars.count { !it.stopped && s.house(it.home)?.color == CAB } > 1; Trait.PENTE -> s.net.climbs.isNotEmpty(); else -> s.state.cars.count { it.bike && !it.stopped } > 3 } }
            println("VUE $id ${s?.state?.time?.div(Sim.DAY)}"); s?.let { File("build/atlas/habit_$id.json").writeText(Json.encodeToString(it.state)) }
        }
    }

    /** Toutes les villes, dans les trois jeux, au troisieme et au huitieme jour : a regarder sur l'emulateur (ViewTest.atlas). */
    @Test fun gallery() {
        org.junit.Assume.assumeTrue(System.getenv("GALERIE") != null)
        File("build/atlas").mkdirs()
        val all = Game.entries.flatMap { g -> CITIES.map { g to it.id } }
        java.util.stream.IntStream.range(0, all.size).parallel().forEach { k ->
            val (g, id) = all[k]; val s = if (g == Game.RAIL) Sim(id, 4) else Sim.of(g, id, 4); val b = Bot(s); var n = 0
            for (d in listOf(3, 8)) {
                while (s.state.day < d || s.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.state.stations.forEach { it.overload = 0f }; s.state.shops.forEach { it.overload = 0f }; s.step(dt) }
                repeat(600) { s.state.stations.forEach { it.overload = 0f }; s.state.shops.forEach { it.overload = 0f }; s.step(dt) }
                File("build/atlas/${g.name.lowercase()}_${id}_$d.json").writeText(Json.encodeToString(s.state))
            }
        }
    }

    @Test fun atlas() = File("build/atlas.txt").writeText(CITIES.joinToString("\n") { c -> val t = c.terrain(1)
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
        // Ponts routiers de toutes sortes : droits, en biais, en coude, avec un carrefour et une maison pres de la rive.
        val u = Sim("paris", 9, road = true); u.state.run { bridges = 99; roadStock = 900; shops.clear(); houses.clear(); cars.clear() }
        val r = Sim(u.state); val c0 = r.land.center
        fun cell(x: Int, y: Int) = Cell.of(V2(c0.x + x * 40f, c0.y + y * 40f))
        fun way(vararg c: Pair<Int, Int>) { for (i in 1 until c.size) { var a = cell(c[i - 1].first, c[i - 1].second); val b = cell(c[i].first, c[i].second); while (a != b) { val m = Cell.toward(a, b); r.addRoad(a, m); a = m } } }
        way(-6 to -5, -6 to 5); way(-2 to -5, -2 to 0, 3 to 5); way(4 to -6, 4 to 6); way(4 to 0, 9 to 0); way(-6 to 2, -2 to 2); way(-10 to -4, -10 to 1, -6 to 1)
        r.state.houses += House(900, 0, cell(-6, -5), 0f); r.state.houses += House(901, 1, cell(-2, -5), 0f)
        File("build/demo14.json").writeText(Json.encodeToString(r.state))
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

    private fun wav(path: String, d: ByteArray) = DataOutputStream(File(path).outputStream().buffered()).use { o ->
        fun i(v: Int) = o.writeInt(Integer.reverseBytes(v))
        fun h(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
        o.writeBytes("RIFF"); i(36 + d.size); o.writeBytes("WAVEfmt "); i(16); h(1); h(2); i(48000); i(192000); h(4); h(16); o.writeBytes("data"); i(d.size); o.write(d)
    }

    /** Chaque gamme : cinq notes sans demi-ton, et la quinte de chaque accord en fait partie ; aucune ville nommee n'est inconnue. */
    @Test fun townsHaveTheirOwnColour() {
        for (m in Conductor.Mood.entries) {
            assertEquals(5, m.degrees.size)
            for (a in m.degrees) for (b in m.degrees) assertTrue("$m $a $b", (a - b).mod(12) != 1)
            for (x in m.roots) assertTrue("$m $x", (x + 7).mod(12) in m.degrees)
        }
        val ids = CITIES.map { it.id }.toSet()
        assertEquals(emptySet<String>(), Conductor.Mood.named - ids)
        assertTrue(ids.map { Conductor.Mood.of(it) }.toSet().size == Conductor.Mood.entries.size)
    }

    /** Ecoute hors ligne, a la demande (SON=1) : une minute de chaque jeu, au debut et en pleine partie, puis chaque signal seul. */
    @Test fun listen() {
        org.junit.Assume.assumeTrue(System.getenv("SON") != null)
        fun tape(name: String, seconds: Int, each: (Int, Conductor) -> Pair<Int, Float>) {
            val synth = Synth(); val cond = Conductor(synth); val block = FloatArray(960); val pcm = ByteArrayOutputStream()
            repeat(seconds * 100) { k -> val (lines, alarm) = each(k, cond); cond.tick(.01f, lines, true, alarm); synth.render(block); for (x in block) { val v = (x * 32767).toInt(); pcm.write(v and 255); pcm.write(v shr 8 and 255) } }
            wav("build/son_$name.wav", pcm.toByteArray())
        }
        for (g in Game.entries) for (late in listOf(false, true)) {
            val town = System.getenv("VILLE")?.takeIf { v -> CITIES.any { it.id == v } } ?: CITIES[1].id; if (System.getenv("VILLE").let { it != null && it != town }) continue
            val s = Sim.of(g, town, 7); val b = Bot(s); var n = 0
            fun calm() { s.state.shops.forEach { it.overload = 0f }; s.state.stations.forEach { it.overload = 0f } }
            if (late) while (s.state.day < 6 && s.state.phase != Phase.OVER) { calm(); if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }
            tape("${if (System.getenv("VILLE") != null) town + "_" else ""}${g.name.lowercase()}_${if (late) "plein" else "debut"}", 60) { k, cond -> if (k == 0) cond.tune(town); if (k % 90 == 0 || s.state.phase == Phase.CHOICE) b.act(); calm(); s.step(.01f); s.events.forEach(cond::on); s.events.clear(); (if (g == Game.RAIL) s.state.network.size else 3) to 0f }
        }
        val x = 800f
        val signals = listOf<Pair<String, Event>>("over" to Event.Over, "dayend" to Event.DayEnd, "refused" to Event.Refused(""), "medal" to Event.Medal(3), "exploit" to Event.Feat(true), "perdu" to Event.Feat(false), "alarm" to Event.Alarm(0), "placed" to Event.Placed(x))
        for ((name, e) in signals) tape("signal_$name", 9) { k, cond -> if (k == 100) cond.on(e); 0 to 0f }
    }

    /** Parties toutes jeunes, pour l'oeil (JEUNE=1). */
    @Test fun young() {
        org.junit.Assume.assumeTrue(System.getenv("JEUNE") != null)
        for ((g, id, day) in listOf(Triple(Game.ROAD, "paris", 1), Triple(Game.ROAD, "londres", 2), Triple(Game.ROAD, "tokyo", 3), Triple(Game.RAIL, "londres", 2))) {
            val s = Sim.of(g, id, 11); val b = Bot(s); var n = 0
            while (s.state.day < day && s.state.phase != Phase.OVER) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) b.act(); s.step(dt); s.events.clear() }
            File("build/j_${g.name.lowercase()}_$id.json").writeText(Json.encodeToString(s.state))
        }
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
        fun line(a: V2, b: V2) = com.demalet.minitransport.stage.Span(Track(listOf(a, b)), land)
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
    /** Debit d'un carrefour a quatre branches ou l'on se presse : le feu et le rond-point doivent valoir leur place. */
    @Test fun crossings() {
        val o = Cell.of(V2(800f, 440f)); val arms = listOf(1, 64, -1, -64); val edges = ArrayList<Int>()
        for (d in arms) for (i in 0..7) edges += Cell.key(o + d * i, o + d * (i + 1))
        fun way(a: Int, b: Int) = (8 downTo 0).map { o + arms[a] * it } + (1..8).map { o + arms[b] * it }
        val got = HashMap<String, Int>()
        for ((name, every) in listOf("dense" to 20, "moyen" to 70, "axe" to 45)) for (kind in listOf("nu", "feu", "rond")) {
            val net = Roads(edges.toMutableList().let { ArrayList(it) }, Terrain(V2(800f, 450f), emptyList(), emptyList()), ArrayList(), if (kind == "rond") arrayListOf(o) else ArrayList(), if (kind == "feu") arrayListOf(o) else ArrayList())
            val cars = ArrayList<Car>(); var done = 0; var id = 0; var wait = 0f; val r = java.util.Random(5)
            for (step in 0 until 60 * 180) {
                if (step % every == 0) { val a = if (name == "axe" && r.nextInt(6) > 0) r.nextInt(2) * 2 else r.nextInt(4); val b = (a + if (name == "axe" && r.nextInt(5) > 0) 2 else 1 + r.nextInt(3)) % 4
                    if (cars.none { !it.stopped && it.i == 0 && it.way[1] == o + arms[a] * 7 && it.s < 24f }) cars += Car(id++, 0, 0, way = way(a, b), stopped = false) }
                net.flow(cars, 1 / 60f, { done++ }, { error("perdue") }); cars.removeAll { it.stopped }; wait += cars.count { it.v < 4f } / 60f
            }
            got["$name $kind"] = done; if (kind == "rond") assertTrue(done >= got.getValue("$name nu") - 3); if (kind == "feu" && name != "dense") assertTrue(done >= got.getValue("$name nu") - 3)
            println("CARREFOUR $name $kind : $done passages, ${"%.1f".format(wait / id)} s d'attente par voiture")
        }
    }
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
