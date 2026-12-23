package com.demalet.minitransport

import com.demalet.minitransport.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.min
import kotlin.random.Random

class GridTest {
    private fun grid(vararg n: Node) = Grid(GridState(n.toMutableList(), spans = 99), Terrain(V2(800f, 450f), emptyList(), emptyList())) { Random(1) }
    private fun at(id: Int, k: Knot, x: Float, y: Float = 450f) = Node(id, k, x, y, -99f)

    @Test fun flowRespectsCapacityAndSupply() {
        val g = grid(at(1, Knot.PLANT, 100f), at(2, Knot.FACTORY, 300f), at(3, Knot.FACTORY, 500f), at(4, Knot.FACTORY, 700f))
        for (i in 1..3) assertTrue(g.link(i, i + 1, Flux.POWER, 0))
        g.step(.1f, 10f, .45f, 1f, false)
        assertTrue(g.state.wires.all { kotlin.math.abs(it.flow) <= it.cap + .01f })
        // Trois usines sur une seule ligne simple : la derniere manque de courant.
        assertEquals(1f, g.node(2).served[0], .01f); assertTrue(g.node(4).served[0] < .9f)
        g.state.twins = 1; assertTrue(g.double(g.wire(1, 2, Flux.POWER)!!)); g.step(.1f, 10f, .45f, 1f, false)
        assertEquals("doublee, elle passe", 1f, g.node(4).served[0], .01f)
    }

    /** Ce qui entre dans un abonne moins ce qui en sort est ce qu'il consomme ; ce que donnent les sources est ce que tout le monde recoit. */
    @Test fun nothingIsCreatedOrLost() {
        val r = Random(3)
        repeat(60) {
            val g = grid(*Array(14) { i -> at(i, listOf(Knot.HOUSE, Knot.FACTORY, Knot.PLANT, Knot.WIND, Knot.BATTERY, Knot.FARM)[r.nextInt(6)], 100f + i * 90f, 200f + r.nextInt(5) * 60f).apply { stock = r.nextFloat() * 160f } })
            repeat(26) { g.link(r.nextInt(14), r.nextInt(14), Flux.POWER, 0) }
            g.step(.05f, r.nextFloat() * 500f, r.nextFloat(), 1.2f, true)
            for (n in g.state.nodes) {
                val net = g.state.wires.sumOf { w -> (if (w.b == n.id) w.flow else if (w.a == n.id) -w.flow else 0f).toDouble() }.toFloat()
                assertEquals("${n.kind}", if (n.kind.client) n.served[0] * n.kind.power * 1.2f * g.rush(Flux.POWER, partOf(g)) else -n.output, net, .03f)
            }
            assertTrue(g.state.wires.all { kotlin.math.abs(it.flow) <= it.cap + .01f })
        }
    }
    private fun partOf(g: Grid) = Grid::class.java.getDeclaredField("part").apply { isAccessible = true }.getFloat(g)

    @Test fun networksStayApart() {
        val g = grid(at(1, Knot.PLANT, 100f), at(2, Knot.HOUSE, 300f), at(3, Knot.PUMP, 500f))
        assertFalse("pas d'eau d'une centrale", g.link(1, 2, Flux.WATER, 9)); assertFalse(g.link(3, 2, Flux.POWER, 9)); assertFalse("trop loin", g.link(1, 3, Flux.POWER, 9))
        assertTrue(g.link(1, 2, Flux.POWER, 9)); g.step(.1f, 10f, .4f, 1f, false)
        assertEquals(1f, g.node(2).served[0], .01f); assertEquals(0f, g.node(2).served[1], .01f)
        assertTrue("sans eau, le manque monte", g.node(2).lack > 0f)
        assertTrue(g.link(3, 2, Flux.WATER, 9)); g.step(.1f, 10f, .4f, 1f, false); assertEquals(1f, g.node(2).served[1], .01f)
    }

    @Test fun batteryCarriesTheSunIntoTheNight() {
        val g = grid(at(1, Knot.SOLAR, 100f), at(2, Knot.BATTERY, 300f), at(3, Knot.HOUSE, 500f))
        g.link(1, 2, Flux.POWER, 0); g.link(2, 3, Flux.POWER, 0)
        repeat(200) { g.step(.1f, it * .1f, .35f, 1f, true) }
        assertTrue("chargee ${g.node(2).stock}", g.node(2).stock > 80f)
        val full = g.node(2).stock; g.step(.1f, 60f, .9f, 1f, true)
        assertEquals("la nuit, la batterie sert", 1f, g.node(3).served[0], .01f); assertTrue(g.node(2).stock < full)
    }

    @Test fun pipesNeedBridgesPowerDoesNot() {
        val t = CITIES.first { it.id == "bordeaux" }.terrain(1); val r = Random(5); var seen = 0
        repeat(4000) {
            val a = V2(100f + r.nextInt(1400), 100f + r.nextInt(700)); val b = a + V2(r.nextInt(300).toFloat(), 0f)
            if (seen < 5 && a.dist(b) > 120f && !t.water(a, 30f) && !t.water(b, 30f) && b.x < 1500f) {
                val g = Grid(GridState(mutableListOf(at(1, Knot.HOUSE, a.x, a.y), at(2, Knot.HOUSE, b.x, b.y)), spans = 50), t) { r }
                if (g.wet(a, b)) { seen++; assertFalse(g.link(1, 2, Flux.WATER, 0)); assertTrue(g.link(1, 2, Flux.POWER, 0)); assertTrue(g.link(1, 2, Flux.WATER, 1)) }
            }
        }
        assertEquals(5, seen)
    }

    @Test fun fastEnough() {
        val r = Random(9); val g = grid(*Array(44) { i -> at(i, if (i % 5 == 0) Knot.PLANT else Knot.HOUSE, 80f + (i % 11) * 135f, 100f + (i / 11) * 180f) }); g.state.spans = 999
        repeat(400) { g.link(r.nextInt(44), r.nextInt(44), Flux.POWER, 0) }
        repeat(200) { g.solve() }; val t = System.nanoTime(); repeat(200) { g.solve() }; val us = (System.nanoTime() - t) / 200_000
        println("GRILLE ${g.state.wires.size} lignes, $us us par calcul"); assertTrue(us < 4000)
    }

    /** Joueur automatique : raccorde au plus court, pose les sources pres du manque, double les lignes pleines. */
    private fun act(s: Sim, active: Boolean) {
        val g = s.grid!!; val st = g.state
        if (s.state.phase == Phase.CHOICE) { s.choose(s.state.gifts.first()); if (!active && s.state.day > 1) return }
        if (!active && s.state.day >= 1) return
        for (k in st.spare.toList()) {
            val f = if (k.takes(Flux.WATER)) Flux.WATER else Flux.POWER
            val poor = st.nodes.filter { it.kind.client }.sortedBy { it.served[f.ordinal] - it.lack }.take(4)
            val r = Random(st.nodes.size * 31 + s.state.day)
            poor.asSequence().flatMap { p -> (0..60).asSequence().map { p.pos + V2(1f, 0f).rot(r.nextFloat() * 6.28f) * (95f + it * 4f) } }.firstOrNull { g.fits(k, it) }?.let { s.build(k, it) }
        }
        for (f in listOf(Flux.POWER, Flux.WATER)) for (n in st.nodes.filter { it.kind.takes(f) && (it.kind.client && it.served[f.ordinal] < .97f || !it.kind.client && st.wires.none { w -> w.a == it.id || w.b == it.id }) }.sortedByDescending { it.lack }.take(4)) {
            if (if (n.kind.client) n.served[f.ordinal] >= .97f else st.wires.any { w -> w.a == n.id || w.b == n.id }) continue
            val full = st.wires.filter { it.flux == f && !it.twin && kotlin.math.abs(it.flow) > it.cap - .1f }
            if (full.isNotEmpty() && g.twinsFree() > 0) s.twin(full.first())
            val opts = st.nodes.filter { it.id != n.id && it.kind.takes(f) && g.refusal(n, it, f, s.state.bridges) == null }
            // Il essaie les plus courtes et garde celle qui sert vraiment, comme on le voit a l'ecran.
            if (!n.kind.client) { opts.minByOrNull { Grid.cost(n.pos, it.pos) }?.let { s.wire(n.id, it.id, f) }; continue }
            var best: Node? = null; var top = n.served[f.ordinal] + .05f
            for (o in opts.sortedBy { Grid.cost(n.pos, it.pos) }.take(6)) { if (!g.link(n.id, o.id, f, s.state.bridges)) continue; val v = n.served[f.ordinal]; g.cut(g.wire(n.id, o.id, f)!!); if (v > top) { top = v; best = o }; if (top > .97f) break }
            best?.let { s.wire(n.id, it.id, f) }
        }
    }
    private fun play(city: String, seed: Long, active: Boolean): Sim {
        val s = Sim.of(Game.GRID, city, seed); var n = 0
        while (s.state.phase != Phase.OVER && s.state.day < 40) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) act(s, active); s.step(1 / 30f); s.events.clear() }
        return s
    }
    @Test fun balance() {
        val bad = ArrayList<String>()
        val mid = cities(Game.GRID).map { c ->
            fun runs(n: Int, a: Boolean) = java.util.stream.IntStream.rangeClosed(1, n).parallel().mapToObj { play(c.id, it.toLong(), a) }.toList()
            val good = runs(11, true); val d = good.map { it.state.time / Sim.DAY }.sorted(); val z = runs(5, false).map { it.state.time / Sim.DAY }.sorted()
            println("GRILLE ${c.name} actif=${d.joinToString { "%.1f".format(it) }} points=${good.map { it.state.delivered }.sorted()[5]} passif=${"%.1f".format(z[2])}")
            if (d[2] < 1.5f) bad += "${c.name} : trop dur au debut"; if (d[5] < z[2] + .8f) bad += "${c.name} : jouer ne paie pas"; if (d.last() >= 40) bad += "${c.name} : sans fin"
            d[5]
        }
        println("GRILLE medianes ${mid.map { "%.1f".format(it) }}")
        if (mid[0] < mid.drop(1).average() + 1f) bad += "la premiere ville doit etre la plus facile"
        if (mid.take(5).average() < mid.takeLast(5).average() + .7) bad += "la difficulte ne monte pas"
        assertTrue(bad.toString(), bad.isEmpty())
    }
    @Test fun why() { for (c in listOf("paris", "lyon", "tokyo")) for (seed in 1L..2L) { val s = play(c, seed, true); val st = s.grid!!.state
        println("MORT $c jour ${"%.2f".format(s.state.time / Sim.DAY)} press ${"%.2f".format(s.pressure())} libres ${s.grid!!.spansFree()} ponts ${s.state.bridges}/${s.grid!!.bridgesUsed()} reserve ${st.spare}")
        for (n in st.nodes) println("   ${n.id} ${n.kind} ${n.x.toInt()},${n.y.toInt()} ne=${n.born.toInt()} manque=${"%.2f".format(n.lack)} servi=${n.served.map { "%.2f".format(it) }} sortie=${"%.1f".format(n.output)} liens=${st.wires.filter { it.a == n.id || it.b == n.id }.map { "${it.flux.name[0]}${it.other(n.id)}" }}") } }
    /** Parties avancees, pour regarder l'affichage sur l'emulateur. */
    @Test fun demoState() {
        for ((k, id) in listOf("paris" to 3, "bordeaux" to 4, "newyork" to 0).withIndex()) {
            val (c, day) = id; val s = Sim.of(Game.GRID, c, 2); var n = 0
            while (s.state.day < day || s.state.phase == Phase.CHOICE) { if (n++ % 45 == 0 || s.state.phase == Phase.CHOICE) act(s, true); s.grid!!.state.nodes.forEach { it.lack = min(it.lack, .4f) }; s.step(1 / 30f); s.events.clear() }
            repeat(if (day == 0) 0 else 900) { if (it % 45 == 0 && it < 500) act(s, true); s.step(1 / 30f) }
            if (k == 0) { val q = Sim.of(Game.GRID, c, 2); var m = 0; while (q.state.phase != Phase.CHOICE) { if (m++ % 45 == 0) act(q, true); q.grid!!.state.nodes.forEach { it.lack = min(it.lack, .4f) }; q.step(1 / 30f); q.events.clear() }
                java.io.File("build/demo18.json").writeText(kotlinx.serialization.json.Json.encodeToString(GameState.serializer(), q.state)) }
            java.io.File("build/demo${15 + k}.json").writeText(kotlinx.serialization.json.Json.encodeToString(GameState.serializer(), s.state))
        }
    }
}
