package com.demalet.minitransport

import com.demalet.minitransport.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.IntStream
import kotlin.random.Random

/** Un joueur qui fait n'importe quoi, sans relache : rien ne plante, rien ne se perd, rien ne se cree. */
class WildTest {
    private val dt = 1 / 30f
    private val json = Json { ignoreUnknownKeys = true }

    /** Un geste au hasard sur les rails : tout ce que l'ecran permet, y compris hors de propos. */
    private fun rail(s: Sim, r: Random): String {
        val st = s.state
        fun st() = st.stations[r.nextInt(st.stations.size)]
        fun l() = st.network.randomOrNull(r)
        fun t() = st.fleet.randomOrNull(r)
        fun p() = V2(r.nextFloat() * WORLD_W, r.nextFloat() * WORLD_H)
        return when (r.nextInt(24)) {
            0, 1, 2 -> { val a = st(); val b = st(); s.open(a.id, b.id, s.palette().randomOrNull(r) ?: -1); "ouvre ${a.id} ${b.id}" }
            3, 4, 5, 6 -> { val x = st(); l()?.let { s.extend(it, r.nextBoolean(), x.id) }; "prolonge ${x.id}" }
            7, 8 -> { val x = st(); l()?.let { if (it.segments > 0) s.insert(it, r.nextInt(it.segments), x.id) }; "insere ${x.id}" }
            9 -> { l()?.let { if (it.id != SEA && !flies(it.id)) s.remove(it, it.stops.random(r)) }; "retire" }
            10 -> { if (r.nextInt(3) == 0) l()?.let { if (it.id != SEA && !flies(it.id)) s.close(it) }; "ferme" }
            11 -> { l()?.let { s.loosen(it) }; "rouvre" }
            12 -> { l()?.let { s.addTram(it.id, st().id) }; "tram" }
            13 -> { t()?.let { if (it.line < AIR) s.addWagon(it) }; "wagon" }
            14 -> { t()?.let { s.addLoco(it) }; "motrice" }
            15 -> { t()?.let { if (r.nextBoolean()) s.dropLoco(it) else s.dropWagon(it) }; "detele" }
            16 -> { t()?.let { if (it.line < AIR) s.stow(it) }; "range" }
            17 -> { val k = l(); t()?.let { if (it.line < AIR && k != null && k.id < AIR) s.shift(it, k.id, p()) }; "change de ligne" }
            18 -> { val x = st(); if (r.nextBoolean()) s.addPort(x) else s.addAirport(x); "port ou aeroport ${x.id}" }
            19 -> { s.addPlane(st()); "avion" }
            20 -> { val x = st(); s.gear(x)?.let { if (r.nextInt(2) == 0) s.strip(x, it) }; "retire l'equipement ${x.id}" }
            21 -> { val x = st(); s.addHub(x); "gare" }
            22 -> { val x = st(); t()?.let { if (flies(it.line)) { if (r.nextBoolean()) s.divert(it, x) else s.recallPlane(it) } else if (it.line == SEA) { if (r.nextBoolean()) s.moveBoat(it, x) else s.recallBoat(it) } }; "detourne ${x.id}" }
            else -> { l()?.let { if (it.segments > 0) s.reshape(it, r.nextInt(it.segments), p()) }; "redessine" }
        }
    }

    /** Un geste au hasard sur les routes ou les canaux. */
    private fun town(s: Sim, r: Random): String {
        val st = s.state
        fun near() = (st.houses.map { it.cell } + st.shops.map { it.cell } + s.net.nodes.take(40)).random(r) + r.nextInt(-3, 4) + 64 * r.nextInt(-3, 4)
        val lag = s.lagoon
        return when (r.nextInt(if (lag != null) 17 else 12)) {
            0, 1, 2 -> { val a = near(); val b = a + listOf(1, -1, 64, -64, 65, -65, 63, -63).random(r); if (r.nextBoolean()) s.addRoad(a, b) else if (r.nextBoolean()) s.undoRoad(a, b) else s.dropRoad(a, b); "troncon $a $b" }
            3, 4, 5 -> { val h = st.houses.random(r); if (lag != null) s.serve(h) else st.shops.filter { it.color == h.color }.randomOrNull(r)?.let { s.link(h.cell, it.cell, r.nextFloat()) }; "relie ${h.id}" }
            6 -> { repeat(4) { st.roads.randomOrNull(r)?.let { val (a, b) = Cell.ends(it); s.dropRoad(a, b) } }; "efface" }
            7 -> { val a = near(); val b = near(); s.addHighway(a, b); "autoroute $a $b" }
            8 -> { st.highways.randomOrNull(r)?.let(s::dropHighway); "retire l'autoroute" }
            9 -> { s.addRound(s.net.nodes.randomOrNull(r) ?: near()); "rond-point" }
            10 -> { s.addLight(s.net.nodes.randomOrNull(r) ?: near()); "feu" }
            11 -> { if (s.manners?.shoo(Cell.pos(near()), 90f) == true) "chasse" else if (r.nextBoolean()) st.rounds.removeFirstOrNull() else st.lights.removeFirstOrNull(); s.net.let { }; "retire l'ouvrage" }
            12 -> { lag!!.spot(Cell.pos(near()), 200f)?.let { lag.add(it) }; "ponton" }
            13 -> { st.piers.randomOrNull(r)?.let { p -> if (r.nextBoolean()) lag!!.drop(p) else lag!!.spot(Cell.pos(near()), 200f, p)?.let { lag.move(p, it) } }; "bouge un ponton" }
            14 -> { lag!!.launch(st.shops.random(r)); "vaporetto" }
            15 -> { st.vapos.randomOrNull(r)?.let { v -> if (v.big && r.nextInt(3) == 0) lag!!.recall(v) else lag!!.move(v, st.shops.random(r)) }; "bouge un bateau" }
            else -> { s.currents!!.near(Cell.pos(near()), 60f)?.let { s.currents!!.flip(it) }; "inverse" }
        }
    }

    /** Partie libre : on batit et on rase au hasard. */
    private fun craft(s: Sim, r: Random): String {
        val st = s.state; val m = s.mason; val p = V2(r.nextFloat() * WORLD_W, r.nextFloat() * WORLD_H); st.vast = true
        return if (st.game == Game.RAIL) if (r.nextInt(5) < 3) { val k = Place.entries[r.nextInt(8)]; m.found(k, p)?.let { "pose $k ${it.id}" } ?: "refuse" } else st.stations.randomOrNull(r)?.let { m.raze(it); "rase ${it.id}" } ?: ""
        else when (r.nextInt(8)) {
            0, 1, 2 -> { m.house(r.nextInt(5), p); "maison" }
            3, 4 -> { m.shop(r.nextInt(5), p); "immeuble" }
            5, 6 -> { st.houses.randomOrNull(r)?.let(m::raze); "rase une maison" }
            else -> { st.shops.randomOrNull(r)?.let(m::raze); "rase un immeuble" }
        }
    }

    private fun check(s: Sim): String? {
        val st = s.state
        if (!st.free) {
            if (s.tramsFree() < 0) return "reserve de trams ${s.tramsFree()}"; if (s.wagonsFree() < 0) return "reserve de wagons ${s.wagonsFree()}"
            if (s.hubsFree() < 0) return "grandes gares"; if (s.airFree() < 0) return "aeroports"; if (s.planesFree() < 0) return "avions"; if (s.portsFree() < 0) return "ports"
            if (s.roadsFree() < 0) return "routes ${s.roadsFree()}"; if (s.highwaysFree() < 0) return "autoroutes"; if (s.roundsFree() < 0) return "ronds-points"; if (s.lightsFree() < 0) return "feux"
            s.lagoon?.let { if (it.piersFree() < 0) return "pontons"; if (it.vaposFree() < 0) return "vaporetti" }
        }
        val ids = st.stations.map { it.id }.toSet()
        for (l in st.network) {
            if (l.stops.any { it !in ids }) return "arret inconnu sur la ligne ${l.id}"; if (l.stops.toSet().size != l.stops.size) return "arret double sur la ligne ${l.id} : ${l.stops}"
            if (l.stops.size < 2 && l.id != SEA) return "ligne ${l.id} a un arret"; if (l.tracks.size != l.segments) return "ligne ${l.id} : ${l.tracks.size} voies pour ${l.segments}"
            for (t in l.tracks) if (t.pts.any { !it.x.isFinite() || !it.y.isFinite() } || !t.length.isFinite()) return "voie infinie sur ${l.id}"
        }
        if (st.network.map { it.id }.toSet().size != st.network.size) return "ligne en double"
        for (t in st.fleet) {
            val l = s.line(t.line) ?: return "rame ${t.id} sur la ligne ${t.line}, disparue"
            if (t.riders.size > t.capacity) return "rame ${t.id} (${modeOf(t.line)}) : ${t.riders.size} pour ${t.capacity}"
            if (!t.s.isFinite() || !t.v.isFinite()) return "rame ${t.id} perdue"; if (t.from !in ids || t.to !in ids) return "rame ${t.id} vers nulle part"
            if (t.stopped && t.idle > 0f && t.from !in l.stops && !t.aloft) return "rame ${t.id} (${modeOf(t.line)}) a l'arret hors de sa ligne"
            s.car(t, 0).first.let { if (!it.x.isFinite() || !it.y.isFinite()) return "rame ${t.id} sans place" }
        }
        for (x in st.stations) if (x.kind in x.waiting) return "un voyageur attend chez lui, station ${x.id}"
        for (c in st.cars) { if (!c.stopped && c.way.size < 2) return "voiture ${c.id} sans trajet"; if (!s.carPos(c).first.let { it.x.isFinite() && it.y.isFinite() }) return "voiture ${c.id} perdue" }
        for (k in st.roads) { val (a, b) = Cell.ends(k); if (!Cell.next(a, b)) return "troncon $a $b" }
        if (st.roads.toSet().size != st.roads.size) return "troncon en double"
        for (h in st.houses) if (h.pins < 0) return "maison ${h.id} a ${h.pins}"
        s.manners?.let { m -> val q = m.q
            if (q.cover.values.any { it !in 0f..1f }) return "neige ${q.cover.values.max()}"; if (q.cover.keys.any { it !in st.roads }) return "neige sur une rue disparue"
            if (q.fall !in 0f..1f || q.flood !in 0f..1f) return "pluie ${q.fall} ${q.flood}"; if (!q.s.isFinite() || q.halt > 9.5f) return "passage ${q.s} attend ${q.halt}"
            for (x in q.beasts) { if (x.t !in 0f..60f) return "bete ${x.id} depuis ${x.t}"; if (!m.beast(x).first.let { it.x.isFinite() && it.y.isFinite() }) return "bete perdue" }
            for (o in m.crossed()) if (m.raised(o) !in 0f..1f || o.half !in 0f..40f || !o.mid.x.isFinite()) return "pont leve de ${m.raised(o)}"
            if (q.shop >= 0 && st.shops.none { it.id == q.shop }) return "fete nulle part"; for (k in st.roads) { val v = m.pace(k); if (v !in .3f..1f) return "allure $v" } }
        for (v in st.vapos) if (v.riders.size > v.seats) return "bateau ${v.boat.id} plein"
        return null
    }

    private fun run(game: Game, city: String, seed: Long, days: Int, bad: MutableMap<String, String>, acts: AtomicInteger) {
        var s = Sim.of(game, city, seed * 982_451_653L % 1_000_000_007L); val r = Random(seed * 31 + city.hashCode()); if (r.nextInt(2) == 0) Twist.entries.filter { it.game == game }.let { s = Sim.of(game, city, seed * 982_451_653L % 1_000_000_007L, daily = 20261225, twist = it[r.nextInt(it.size)]) } else if (r.nextInt(2) == 0) s = Sim.of(game, city, seed * 982_451_653L % 1_000_000_007L, hard = true); val last = ArrayDeque<String>(); var n = 0
        fun fail(w: String) { bad.putIfAbsent("${game.name} $w".replace(Regex("[0-9]+"), "#"), "$city $seed pas $n : $w | ${last.takeLast(5)}") }
        try {
            if (r.nextInt(3) == 0) s.state.run { lines = 6; trams = 12; wagons = 20; bridges = 40; tunnels = 40; hubs = 5; airports = 4; planes = 3; ports = 3; metros = 2; if (game == Game.ROAD || game == Game.PORT) { roadStock = 300; highwayStock = 5; roundStock = 5; lightStock = 5 }; if (game == Game.PORT) { pierStock = 6; vapoStock = 4 } }
            while (s.state.day < days && n < days * 4000) {
                n++
                if (s.state.phase == Phase.CHOICE) s.choose(s.state.gifts.random(r))
                if (r.nextInt(12) == 0) { val had = s.state.delivered; s.settle(); val firm = if (s.state.hard) Triple(s.state.roads.toSet(), s.state.highways.toSet(), s.state.network.map { Triple(it.id, it.stops.toSet(), it.loop) }) else null; last += if (game == Game.RAIL) rail(s, r) else town(s, r); if (last.size > 8) last.removeFirst(); acts.incrementAndGet(); if (s.state.delivered != had) fail("un geste livre du monde")
                    // Partie expert : aucun geste ne retire ce qui etait trace avant lui.
                    if (firm != null) { if (!s.state.roads.containsAll(firm.first)) fail("expert : rue retiree"); if (!s.state.highways.containsAll(firm.second)) fail("expert : autoroute retiree")
                        for ((id, stops, loop) in firm.third) if (id != SEA && !flies(id)) { val l = s.line(id); if (l == null || !l.stops.containsAll(stops) || loop && !l.loop) fail("expert : ligne defaite") } } }
                // La ville tient : c'est l'usure qu'on cherche, pas la defaite.
                s.state.stations.forEach { it.overload = 0f }; s.state.shops.forEach { it.overload = 0f }; s.state.houses.forEach { it.overload = 0f }
                s.step(dt); s.events.clear()
                if (n % 6 == 0) check(s)?.let { fail(it); return }
                // Quitter et reprendre au milieu de n'importe quoi.
                if (n % 1500 == 0) { val a = json.encodeToString(s.state); s = Sim(json.decodeFromString<GameState>(a)); check(s)?.let { fail("a la reprise : $it"); return } }
            }
            // Le carnet redonne la meme ville, sans rien toucher a la partie.
            s.sign(); val was = json.encodeToString(s.state); val p = Replay(s.state); var t = 0f
            while (!p.done) { t += 1.7f; p.show(t); p.sim.state.run { nextStation = 99f; nextHouse = 99f; time = 100f; shops.forEach { it.overload = 0f }; houses.forEach { it.overload = 0f }; stations.forEach { it.overload = 0f } }; repeat(3) { p.sim.step(dt) }; p.sim.events.clear() }
            val a = p.sim.state; val b = s.state
            if (a.roads.toSet() != b.roads.toSet()) fail("rejeu : routes"); if (a.highways.toSet() != b.highways.toSet()) fail("rejeu : autoroutes"); if (a.network.map { it.id to it.stops }.toSet() != b.network.map { it.id to it.stops }.toSet()) fail("rejeu : lignes")
            if (a.stations.size != b.stations.size || a.houses.size != b.houses.size || a.shops.size != b.shops.size) fail("rejeu : ville"); if (p.score != b.delivered) fail("rejeu : compte"); if (was != json.encodeToString(s.state)) fail("rejeu : la partie a change")
            if (json.encodeToString(b.book).length > 90_000) fail("carnet trop lourd ${json.encodeToString(b.book).length} pour ${b.book.size} pages")
        } catch (e: Throwable) { fail("${e.javaClass.simpleName} ${e.message?.take(90)} @ ${e.stackTrace.filter { "minitransport" in it.className }.take(4).joinToString { it.fileName + ":" + it.lineNumber }}") }
    }

    /** Batir soi-meme dans une partie libre : tout raser, tout reposer, et la ville roule encore. */
    @Test fun ownTown() {
        val bad = ConcurrentHashMap<String, String>(); val put = AtomicInteger(); val per = (System.getenv("WILD") ?: "2").toInt()
        val all = Game.entries.flatMap { g -> cities(g).flatMap { c -> (1L..per).map { Triple(g, c.id, it) } } }
        IntStream.range(0, all.size).parallel().forEach { i -> val (game, city, seed) = all[i]; var n = 0; val last = ArrayList<String>()
            fun fail(w: String) { bad.putIfAbsent("${game.name} $w".replace(Regex("[0-9]+"), "#"), "$city $seed pas $n : $w | ${last.takeLast(5)}") }
            try {
                var s = Sim.of(game, city, seed * 7_451_653L % 1_000_000_007L, free = true); val r = Random(seed * 37 + city.hashCode())
                while (n < 9000) { n++
                    if (r.nextInt(10) == 0) { val st = s.state; val empty = if (st.game == Game.RAIL) st.stations.isEmpty() else st.houses.isEmpty() || st.shops.isEmpty() || s.net.nodes.isEmpty()
                        last += if (r.nextInt(3) == 0 || empty) craft(s, r) else if (st.game == Game.RAIL) rail(s, r) else town(s, r) }
                    // De temps en temps, table rase.
                    if (n % 2500 == 0) s.state.run { val m = s.mason; stations.toList().forEach(m::raze); shops.toList().forEach(m::raze); houses.toList().forEach(m::raze); last += "table rase"; check(s)?.let { fail("$it, table rase"); return@forEach }
                        if (stations.size + shops.size + houses.size + fleet.size + cars.size + vapos.size > 0) { fail("il reste ${stations.size} ${shops.size} ${houses.size} ${fleet.size} ${cars.size} ${vapos.size}"); return@forEach } }
                    if (s.state.craft) { val k = s.state.run { stations.size + houses.size + shops.size }; s.step(dt); if (s.state.run { stations.size + houses.size + shops.size } > k && s.manners?.kind != Trait.TAXI) { fail("la ville pousse seule"); return@forEach } } else s.step(dt)
                    s.events.clear(); if (n % 6 == 0) check(s)?.let { fail(it); return@forEach }
                    if (n % 1500 == 0) { s = Sim(json.decodeFromString<GameState>(json.encodeToString(s.state))); check(s)?.let { fail("a la reprise : $it"); return@forEach } }
                }
                put.addAndGet(s.state.delivered)
            } catch (e: Throwable) { fail("${e.javaClass.simpleName} ${e.message?.take(90)} @ ${e.stackTrace.filter { "minitransport" in it.className }.take(5).joinToString { it.fileName + ":" + it.lineNumber }}") }
        }
        println("BATIR ${all.size} parties, ${put.get()} arrives, ${bad.size} fautes"); bad.values.forEach { println("  FAUTE $it") }
        assertTrue("${bad.size} fautes\n" + bad.values.joinToString("\n"), bad.isEmpty())
    }

    @Test fun anythingGoes() {
        val bad = ConcurrentHashMap<String, String>(); val acts = AtomicInteger(); val per = (System.getProperty("wild") ?: System.getenv("WILD") ?: "2").toInt()
        val all = Game.entries.flatMap { g -> cities(g).flatMap { c -> (1L..per).map { Triple(g, c.id, it) } } }
        IntStream.range(0, all.size).parallel().forEach { val (g, c, k) = all[it]; run(g, c, k, 10, bad, acts) }
        println("SAUVAGE ${all.size} parties, ${acts.get()} gestes, ${bad.size} fautes"); bad.values.forEach { println("  FAUTE $it") }
        assertTrue("${bad.size} fautes\n" + bad.values.joinToString("\n"), bad.isEmpty())
    }
}
