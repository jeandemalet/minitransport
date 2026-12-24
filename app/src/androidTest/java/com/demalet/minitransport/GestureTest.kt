package com.demalet.minitransport

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.demalet.minitransport.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Gestes envoyes a la vraie vue : S Pen, paume, doigt, deux doigts. */
@RunWith(AndroidJUnit4::class)
class GestureTest {
    init { still = true }
    private class P(val id: Int, val tool: Int, var x: Float, var y: Float)

    private fun send(v: GameView, action: Int, ps: List<P>, button: Int = 0) {
        val t = SystemClock.uptimeMillis()
        val props = ps.map { p -> PointerProperties().apply { id = p.id; toolType = p.tool } }.toTypedArray()
        val at = ps.map { p -> PointerCoords().apply { x = p.x; y = p.y; pressure = 1f; size = 1f } }.toTypedArray()
        val e = MotionEvent.obtain(t, t, action, ps.size, props, at, 0, button, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun stroke(v: GameView, tool: Int, path: List<Pair<Float, Float>>, button: Int = 0) {
        val p = P(0, tool, path[0].first, path[0].second)
        send(v, ACTION_DOWN, listOf(p), button)
        for (q in path.drop(1)) {
            val x0 = p.x; val y0 = p.y
            for (i in 1..12) { p.x = x0 + (q.first - x0) * i / 12; p.y = y0 + (q.second - y0) * i / 12; send(v, ACTION_MOVE, listOf(p), button) }
        }
        send(v, ACTION_UP, listOf(p))
    }

    @Test fun gestures() {
        scene { act ->
            ui(act) { it.game.start(Sim("bordeaux", 5).apply { state.bridges = 9 }) }
            Thread.sleep(2500)
            ui(act) { a ->
                // L'image attend le son : le retard de la sortie audio est mesure, pas suppose.
                val late = (MainActivity::class.java.getDeclaredField("synth").apply { isAccessible = true }.get(a) as Synth).latency
                android.util.Log.i("MiniSon", "retard=$late")
                assertTrue("retard audio mesure : $late", late > 0f && late < .3f)
            }
            ui(act) { a ->
                val v = a.game
                v.covered = false; v.hidden = false; v.speed = 0
                val s = v.sim!!
                val n = s.state.stations.map { it.id }
                fun at(id: Int) = s.station(id).let { v.cam.sx(it.pos) to v.cam.sy(it.pos) }
                fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)

                stroke(v, TOOL_TYPE_STYLUS, listOf(at(n[0]), at(n[1])))
                assertEquals("le stylet ouvre une ligne", 1, s.state.network.size)
                val l = s.state.network[0]
                stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, true)!!), at(n[2])))
                assertEquals("le doigt prolonge", listOf(n[0], n[1], n[2]), l.stops)

                stroke(v, TOOL_TYPE_STYLUS, listOf(at(n[2])), BUTTON_STYLUS_PRIMARY)
                assertEquals("le bouton du stylet retire l'arret", listOf(n[0], n[1]), l.stops)

                // Paume posee pendant un trace au stylet.
                val from = at(s.handle(l, true)!!); val to = at(n[2])
                val pen = P(0, TOOL_TYPE_STYLUS, from.first, from.second)
                val palm = P(1, TOOL_TYPE_FINGER, 300f, 900f)
                send(v, ACTION_DOWN, listOf(pen))
                send(v, ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(pen, palm))
                for (i in 1..12) { pen.x = from.first + (to.first - from.first) * i / 12; pen.y = from.second + (to.second - from.second) * i / 12; send(v, ACTION_MOVE, listOf(pen, palm)) }
                send(v, ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(pen, palm))
                send(v, ACTION_UP, listOf(pen))
                assertEquals("la paume ne gene pas", 3, l.stops.size)

                // Deux doigts : zoom et deplacement, jamais de trace.
                val a1 = P(0, TOOL_TYPE_FINGER, 900f, 800f); val a2 = P(1, TOOL_TYPE_FINGER, 1200f, 800f)
                fun two(end: () -> Unit) {
                    send(v, ACTION_DOWN, listOf(a1)); send(v, ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(a1, a2))
                    repeat(20) { end(); send(v, ACTION_MOVE, listOf(a1, a2)) }
                    send(v, ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(a1, a2)); send(v, ACTION_UP, listOf(a1))
                }
                val scale = v.cam.scale
                two { a1.x -= 12f; a2.x += 12f }
                assertTrue("zoom", v.cam.scale > scale * 1.3f)
                val was = V2(v.cam.cx, v.cam.cy)
                // A plat, glisser vers le haut deplace ; en maquette, cela incline, et glisser de cote deplace.
                if (v.leaning) { val p = v.pitch; two { a1.y -= 10f; a2.y -= 10f }; assertTrue("inclinaison", v.pitch > p + .05f); two { a1.x -= 10f; a2.x -= 10f } }
                else two { a1.y -= 10f; a2.y -= 10f }
                assertTrue("deplacement", V2(v.cam.cx, v.cam.cy).dist(was) > 20f)
                assertEquals("aucun geste a deux doigts ne modifie le reseau", 3, l.stops.size)
            }
        }
    }

    /** Poignee ou troncon ramene sur un arret deja relie : il se decroche, et le doigt garde la ligne en main. */
    @Test fun backOverAStop() = scene { act ->
        ui(act) { a -> a.game.start(Sim("bordeaux", 5).apply { state.stations.clear(); state.stations += listOf(Station(900, Place.ROND, 520f, 300f, 0f), Station(901, Place.CARRE, 800f, 300f, 0f), Station(902, Place.TRIANGLE, 1080f, 300f, 0f), Station(903, Place.ROND, 1080f, 560f, 0f)); state.bridges = 99; state.nextStation = 1e9f }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            fun at(id: Int) = at(s.station(id).pos)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(901), at(902)))
            val l = s.state.network.single(); assertEquals(listOf(900, 901, 902), l.stops)
            // La poignee repasse sur son propre arret, puis s'arrete avant le precedent.
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, true)!!), at(902), at(V2(960f, 300f))))
            assertEquals("la poignee decroche", listOf(900, 901), l.stops)
            // Dans le meme geste : decrocher, puis relier une autre station.
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, true)!!), at(902), at(V2(960f, 400f)), at(903)))
            assertEquals(listOf(900, 901, 902, 903), l.stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, true)!!), at(903), at(V2(960f, 460f))))
            assertEquals(listOf(900, 901, 902), l.stops)
            // L'autre bout.
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, false)!!), at(900), at(V2(660f, 300f))))
            assertEquals("l'autre poignee aussi", listOf(901, 902), l.stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, false)!!), at(900)))
            assertEquals(listOf(900, 901, 902), l.stops)
            // Le troncon tire sur l'arret du milieu, puis lache dans le vide.
            stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(660f, 300f)), at(901), at(V2(800f, 460f))))
            assertEquals("le troncon decroche", listOf(900, 902), l.stops)
            // Une boucle se ferme, et se rouvre en repassant.
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, false)!!), at(V2(400f, 270f)), at(V2(400f, 460f)), at(V2(800f, 470f)), at(903), at(V2(1200f, 460f)), at(902)))
            assertTrue("boucle ${l.stops}", l.loop)
            // A deux arrets, la ligne se retire toute, puis repart de la meme couleur.
            s.loosen(l); s.remove(l, 903); val was = l.id
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, false)!!), at(900), at(V2(660f, 420f)), at(901)))
            assertEquals("meme couleur, nouvel arret", setOf(901, 902), s.state.network.single().stops.toSet()); assertEquals(was, s.state.network.single().id)
        }
    }

    /** Pastille de la reserve ; null : le metro. */
    private fun chip(v: GameView, k: Gift?): Pair<Float, Float> {
        val list = GameView::class.java.getDeclaredField("items").apply { isAccessible = true }.get(v) as List<*>
        fun f(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
        val o = list.first { if (k == null) f(it!!, "kind") == null && f(it, "line") == TRAMS else f(it!!, "kind") == k }!!
        return f(o, "x") as Float to f(o, "y") as Float
    }

    /** Metro, terminaux et avions par les vrais gestes. */
    @Test fun otherModes() {
        scene { act ->
            ui(act) { a ->
                val s = Sim("londres", 5)
                s.state.stations += Station(900, Place.LOSANGE, 300f, 440f, 0f)
                s.state.stations += Station(901, Place.ETOILE, 1300f, 440f, 0f)
                s.state.stations += Station(902, Place.CROIX, 800f, 130f, 0f)
                s.state.metros = 1; s.state.airports = 3; s.state.planes = 1; s.state.lines = 0; s.state.bridges = 9; s.state.nextStation = 1e9f
                a.game.start(s)
                // Toute la carte a l'ecran.
                s.state.time = Sim.DAY * 9; s.state.day = 9
            }
            Thread.sleep(9000)
            ui(act) { a ->
                val v = a.game
                v.covered = false; v.hidden = false; v.speed = 0
                val s = v.sim!!
                val dp = v.resources.displayMetrics.density
                fun at(id: Int) = s.station(id).let { v.cam.sx(it.pos) to v.cam.sy(it.pos) }
                fun above(id: Int) = at(id).let { it.first to it.second + 30 * dp }

                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, null)))
                stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(901)))
                assertEquals("le metro se trace", Mode.METRO, s.state.network.single().mode)
                assertEquals(0, s.bridgesUsed())

                for (id in 900..902) stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.TERMINAL), above(id)))
                assertEquals("trois terminaux", 3, s.state.stations.count { it.air })
                if (s.planesFree() > 0) stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.AVION), above(900)))
                val p = s.state.fleet.single { flies(it.line) }
                assertEquals(0, s.planesFree())
            }
            Thread.sleep(600)
            ui(act) { a ->
                val v = a.game; val s = v.sim!!; val dp = v.resources.displayMetrics.density
                val p = s.state.fleet.single { flies(it.line) }
                // Tire vers l'aeroport qu'il ne dessert pas, l'avion change de destination.
                val other = (900..902).first { it !in s.line(p.line)!!.stops }
                val q = v.plane(s, p).first
                val to = s.station(other).pos
                stroke(v, TOOL_TYPE_FINGER, listOf(v.cam.sx(q) to v.cam.sy(q), v.cam.sx(to) to v.cam.sy(to) + 30 * dp))
                assertTrue("nouvelle destination", other in s.line(p.line)!!.stops)
                v.speed = 1
            }
            Thread.sleep(1500)
        }
    }

    /** Shinkansen et telepherique : choisir la pastille, puis relier ; hors de portee, rien ne s'ouvre. */
    @Test fun specials() = scene { act ->
        ui(act) { a ->
            val s = Sim("londres", 5)
            s.state.stations += Station(900, Place.LOSANGE, 300f, 440f, 0f); s.state.stations += Station(901, Place.ETOILE, 1300f, 440f, 0f); s.state.stations += Station(902, Place.CROIX, 1300f, 640f, 0f)
            s.state.bullets = 1; s.state.cables = 1; s.state.bridges = 9; s.state.nextStation = 1e9f; s.state.time = Sim.DAY * 9; s.state.day = 9
            a.game.start(s)
        }
        Thread.sleep(9000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(id: Int) = s.station(id).let { v.cam.sx(it.pos) to v.cam.sy(it.pos) }
            fun dot(line: Int): Pair<Float, Float> {
                val list = GameView::class.java.getDeclaredField("items").apply { isAccessible = true }.get(v) as List<*>
                fun f(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
                val o = list.first { f(it!!, "kind") == null && f(it, "line") == line }!!
                return f(o, "x") as Float to f(o, "y") as Float
            }
            stroke(v, TOOL_TYPE_FINGER, listOf(dot(BULLET)))
            stroke(v, TOOL_TYPE_FINGER, listOf(at(901), at(902)))
            assertNull("gares trop proches", s.line(BULLET))
            stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(901)))
            assertNotNull("le shinkansen s'ouvre", s.line(BULLET))
            stroke(v, TOOL_TYPE_FINGER, listOf(dot(BULLET + 1)))
            stroke(v, TOOL_TYPE_FINGER, listOf(at(901), at(902)))
            assertEquals("le telepherique s'ouvre", listOf(901, 902), s.line(BULLET + 1)?.stops)
            v.speed = 1
        }
        Thread.sleep(1500)
    }

    /** Metro, telepherique et ferry : le vehicule tire dans la barre rentre en reserve. */
    @Test fun takenBack() {
        scene { act ->
            ui(act) { a ->
                val s = (1L..60).map { Sim("londres", it) }.first { s -> s.state.stations += listOf(Station(900, Place.LOSANGE, 300f, 440f, 0f), Station(901, Place.ETOILE, 1300f, 640f, 0f), Station(902, Place.CROIX, 1000f, 600f, 0f), Station(903, Place.CROIX, 520f, 440f, 0f)); s.shores().isNotEmpty() }
                s.state.metros = 1; s.state.cables = 1; s.state.ports = 2; s.state.bridges = 9; s.state.nextStation = 1e9f; s.state.time = Sim.DAY * 9; s.state.day = 9
                s.open(900, 903, TRAMS); s.open(901, 902, BULLET + 1)
                val (p, q) = s.shores().first(); s.addPort(p); s.addPort(q)
                a.game.start(s)
            }
            Thread.sleep(9000)
            for (kind in listOf(SEA, BULLET + 1, TRAMS)) {
                ui(act) { a -> a.game.covered = false; a.game.hidden = false; a.game.speed = 1 }
                // Attend qu'il soit en route, loin des stations.
                var done = false; var n = 0
                while (!done && n++ < 80) { Thread.sleep(100); ui(act) { a ->
                    val v = a.game; val s = v.sim!!
                    val t = s.state.fleet.firstOrNull { it.line == kind && !it.stopped && s.car(it, 0).first.let { p -> s.state.stations.all { x -> x.pos.dist(p) > 70f } } } ?: return@ui
                    v.speed = 0; val p = s.car(t, 0).first
                    val to = chip(v, if (kind == SEA) Gift.FERRY else null)
                    stroke(v, TOOL_TYPE_FINGER, listOf(v.cam.sx(p) to v.cam.sy(p), to)); done = true
                    assertNull("rentre en reserve : $kind", s.line(kind)); assertTrue(s.state.fleet.none { it.line == kind })
                    if (kind == SEA) assertEquals(2, s.portsFree())
                } }
                assertTrue("jamais en route : $kind", done)
            }
        }
    }

    /** Une rame prise en route change de ligne d'un seul geste : tram vers tram, tram vers metro, metro vers tram, puis retour a la barre. */
    @Test fun trains() {
        scene { act ->
            ui(act) { a ->
                val s = Sim("paris", 5); s.state.bridges = 99; s.state.trams = 5; s.state.wagons = 4; s.state.metros = 1; s.state.lines = 5; s.state.nextStation = 1e9f
                s.state.stations.clear(); for (i in 0..5) s.state.stations += Station(900 + i, Place.entries[i % 4], 440f + 360f * (i % 3), 300f + 280f * (i / 3), 0f)
                s.open(900, 901); s.open(903, 904); s.open(902, 905, TRAMS); s.addWagon(s.state.fleet[0]); s.state.fleet[0].wagons = 2
                a.game.start(s)
            }
            Thread.sleep(6000)
            // Rang de la rame, ligne visee, prise (0 motrice, 1 entre motrice et wagon), pose (0 la voiture vise, 1 le doigt vise).
            for ((k, to, how) in listOf(Triple(0, 1, 0), Triple(0, 0, 3), Triple(1, TRAMS, 1), Triple(2, 0, 2), Triple(0, TRAMS, 0))) {
                ui(act) { a -> a.game.covered = false; a.game.hidden = false; a.game.speed = 1 }
                var done = false; var n = 0
                while (!done && n++ < 120) { Thread.sleep(100); ui(act) { a ->
                    val v = a.game; val s = v.sim!!; val t = s.state.fleet[k]
                    if (t.stopped || s.state.fleet.any { o -> o !== t && (0 until o.cars).any { i -> (0 until t.cars).any { j -> s.car(o, i).first.dist(s.car(t, j).first) < 90f } } } || (0 until t.cars).any { i -> s.state.stations.any { x -> x.pos.dist(s.car(t, i).first) < 60f } }) return@ui
                    v.speed = 0; val l = s.line(to)!!; val riders = t.riders.size; val wagons = t.wagons
                    val p = if (how and 1 == 1 && t.cars > 1) s.car(t, 0).first.let { it + (s.car(t, 1).first - it) * .45f } else s.car(t, 0).first
                    val goal = l.tracks[0].let { it.at(it.length * .5f) }; val low = if (how and 2 == 2) 0f else v.lift()
                    stroke(v, TOOL_TYPE_FINGER, listOf(v.cam.sx(p) to v.cam.sy(p), v.cam.sx(goal) to v.cam.sy(goal) + low)); done = true
                    assertEquals("rame $k vers $to, geste $how", to, t.line); assertTrue(t in s.state.fleet); assertEquals(wagons, t.wagons); assertEquals(riders, t.riders.size)
                    assertTrue("posee ou on la lache", s.car(t, 0).first.dist(goal) < 40f + if (how and 2 == 2) v.lift() / v.cam.scale else 0f)
                } }
                assertTrue("jamais en route : $k", done)
            }
        }
    }

    /** Reseaux : cables et tuyaux, ouvrages, coupe. */
    @Test fun mains() = scene { act ->
        ui(act) { a -> a.game.start(Sim.of(Game.GRID, "paris", 5).apply { grid!!.state.spans = 200; state.bridges = 9; grid!!.state.spare += listOf(Knot.WIND, Knot.PUMP); grid!!.state.twins = 1 }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val grid = s.grid!!; val st = grid.state
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            fun free(k: Knot) = (0 until 1600).map { V2(it % 40 * 40f, it / 40 * 40f) }.filter { grid.fits(k, it) && at(it).let { (x, y) -> x > 150f && x < v.width - 150f && y > v.height * .25f && y < v.height * .72f } }.minByOrNull { it.dist(s.land.center) }!!
            val source = st.nodes.first { it.kind == Knot.PLANT }; val homes = st.nodes.filter { it.kind.client }
            val home = homes.first { grid.refusal(source, it, Flux.POWER, 9) == null }
            // Un cable du doigt, puis au stylet jusqu'au voisin.
            stroke(v, TOOL_TYPE_FINGER, listOf(at(source.pos), at(home.pos)))
            assertNotNull("un cable se tire", grid.wire(source.id, home.id, Flux.POWER))
            homes.firstOrNull { it !== home && grid.refusal(home, it, Flux.POWER, 9) == null }?.let { stroke(v, TOOL_TYPE_STYLUS, listOf(at(home.pos), at(it.pos))); assertNotNull(grid.wire(home.id, it.id, Flux.POWER)) }
            // Une pompe sans courant en demande d'abord ; ensuite, elle donne l'eau.
            val pump = st.nodes.first { it.kind == Knot.PUMP }; val near = homes.filter { grid.refusal(pump, it, Flux.WATER, 9) == null && it.id in grid.reached(Flux.POWER) }.minByOrNull { it.pos.dist(pump.pos) }
            if (near != null) { if (pump.id !in grid.reached(Flux.POWER)) { stroke(v, TOOL_TYPE_FINGER, listOf(at(pump.pos), at(near.pos))); assertTrue("la pompe se branche au courant", pump.id in grid.reached(Flux.POWER)) }; stroke(v, TOOL_TYPE_FINGER, listOf(at(pump.pos), at(near.pos))); assertTrue("l'eau part de la pompe", near.id in grid.reached(Flux.WATER)); assertEquals(Flux.WATER, v.mains.flux) }
        }
        Thread.sleep(700)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val grid = s.grid!!; val st = grid.state
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            // Un ouvrage se tire de la barre ; l'icone flotte au-dessus du doigt.
            val spot = (0 until 1600).map { V2(it % 40 * 40f, it / 40 * 40f) }.filter { grid.fits(Knot.WIND, it) && at(it).let { (x, y) -> x > 150f && x < v.width - 150f && y > v.height * .25f && y < v.height * .7f } }.minByOrNull { it.dist(s.land.center) }!!
            val n = st.nodes.size; stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.EOLIENNE), at(spot).let { it.first to it.second + v.lift() }))
            assertEquals("l'eolienne se pose", n + 1, st.nodes.size); assertFalse(Knot.WIND in st.spare)
            // La seconde ligne se lache sur un cable.
            val w = st.wires.first { it.flux == Flux.POWER }; val m = v.mains.way(s, w).track.let { it.at(it.length / 2) }
            stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.DOUBLE), at(m).let { it.first to it.second + v.lift() }))
            assertTrue("la ligne double", w.twin)
            // Une ligne sautee se rearme d'un toucher.
            w.off = 9f; stroke(v, TOOL_TYPE_FINGER, listOf(at(m))); assertEquals("la ligne se rearme", 0f, w.off)
            // Le bouton du stylet coupe ; la pastille active passe aussi en coupe.
            val c = st.wires.size; stroke(v, TOOL_TYPE_STYLUS, listOf(at(m)), BUTTON_STYLUS_PRIMARY)
            assertEquals("le stylet coupe", c - 1, st.wires.size)
            val chip = v.items.first { it.kind == null && it.line == 900 + v.mains.flux.ordinal }; stroke(v, TOOL_TYPE_FINGER, listOf(chip.x to chip.y)); assertTrue(v.mains.cutting)
            st.wires.firstOrNull()?.let { x -> val q = v.mains.way(s, x).track.let { it.at(it.length / 2) }; stroke(v, TOOL_TYPE_FINGER, listOf(at(q))); assertFalse("le doigt coupe", x in st.wires) }
        }
    }

    /** Pastille d'une ligne dans la legende. */
    private fun dot(v: GameView, line: Int): Pair<Float, Float> {
        val list = GameView::class.java.getDeclaredField("items").apply { isAccessible = true }.get(v) as List<*>
        fun f(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
        val o = list.first { f(it!!, "kind") == null && f(it, "line") == line }!!
        return f(o, "x") as Float to f(o, "y") as Float
    }
    private fun three(vararg more: Station) = Sim("bordeaux", 5).apply { state.stations.clear(); state.stations += listOf(Station(900, Place.ROND, 560f, 340f, 0f), Station(901, Place.CARRE, 860f, 340f, 0f), Station(902, Place.TRIANGLE, 860f, 600f, 0f)) + more; state.bridges = 99; state.nextStation = 1e9f }

    /** Villes d'eau : creuser jusqu'a l'eau, poser deux pontons et un vaporetto, tout reprendre. */
    @Test fun canals() = scene { act ->
        ui(act) { a -> a.game.start(Sim.of(Game.PORT, "v_venise", 5).apply { state.nextHouse = 1e9f; state.roadStock = 90; state.pierStock = 4; state.vapoStock = 1 }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val b = s.basins!!; val l = s.lagoon!!
            fun at(c: Int) = Cell.pos(c).let { v.cam.sx(it) to v.cam.sy(it) }
            fun seen(c: Int) = at(c).let { (x, y) -> x > 90f && x < v.width - 90f && y > v.height * .16f && y < v.height * .8f }
            val shop = s.state.shops.first(); val home = s.state.houses.first { it.color == shop.color }
            for (c in listOf(home.cell, shop.cell)) if (!s.net.touches(c)) { val w = b.cells.minBy { Cell.pos(it).dist(Cell.pos(c)) }; stroke(v, TOOL_TYPE_FINGER, listOf(at(c), at(w))) }
            assertTrue("deux canaux suffisent", s.net.length(home.cell, shop.cell) < 1e8f); assertTrue("creuse", s.state.roads.isNotEmpty())
            val was = s.state.piers.size
            repeat(2) { n -> val spot = b.cells.filter { seen(it) && l.fits(it) }.minBy { Cell.pos(it).dist(s.land.center) }
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.PONTON), at(spot).let { it.first to it.second + v.lift() })); assertEquals("ponton pose", was + n + 1, s.state.piers.size) }
            val p = s.state.piers.last(); val free = l.vaposFree()
            stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.VAPORETTO), at(p.cell).let { it.first to it.second + v.lift() })); assertEquals("vaporetto lance", free - 1, l.vaposFree())
            stroke(v, TOOL_TYPE_FINGER, listOf(at(p.cell), chip(v, Gift.PONTON))); if (l.vaposFree() < free) stroke(v, TOOL_TYPE_FINGER, listOf(at(p.cell), chip(v, Gift.PONTON)))
            assertTrue("ponton repris", s.state.piers.none { it.id == p.id })
            repeat(1500) { s.step(1 / 60f); s.state.shops.forEach { it.overload = 0f } }
            assertTrue("les bateaux livrent", s.state.delivered >= 1); v.speed = 1
        }
        Thread.sleep(1500)
    }

    /** Telepherique : la croix de la legende, le cable lache dans le vide, le cable repose ailleurs. */
    @Test fun cable() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { state.cables = 1; state.day = 9; state.time = Sim.DAY * 9.2f }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val id = BULLET + 1
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            assertNotNull(s.open(900, 901, id)); val spot = dot(v, id)
            stroke(v, TOOL_TYPE_FINGER, listOf(spot)); assertNotNull("un toucher ne retire rien", s.line(id))
            stroke(v, TOOL_TYPE_FINGER, listOf(spot.first to spot.second - 47 * v.dp)); assertNull("la croix retire la ligne", s.line(id)); assertTrue(s.state.fleet.none { hangs(it.line) })
            s.open(900, 901, id); stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(760f, 340f)), at(V2(700f, 520f)))); assertNull("le cable lache disparait", s.line(id))
            s.open(900, 901, id); stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(640f, 340f)), at(V2(700f, 480f)), at(V2(860f, 600f)))); assertEquals("le cable change de station", setOf(901, 902), s.line(id)!!.stops.toSet())
            s.open(900, 901)!!.let { l -> val q = dot(v, l.id); stroke(v, TOOL_TYPE_FINGER, listOf(q)); stroke(v, TOOL_TYPE_FINGER, listOf(q.first to q.second - 47 * v.dp)); assertNull("la croix vaut pour toute ligne", s.line(l.id)) }
        }
    }

    /** Un troncon tire dans le vide change de forme et garde ses arrets ; la forme survit a une reprise. */
    @Test fun reshape() = scene { act ->
        ui(act) { a -> a.game.start(three(Station(903, Place.ROND, 1160f, 480f, 0f)).apply { state.stations.removeAll { it.id in 901..902 } }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            val l = s.open(900, 903)!!; val seen = HashSet<List<V2>>(); seen += l.tracks[0].pts
            for (d in listOf(V2(0f, 150f), V2(0f, -150f), V2(-60f, 120f), V2(60f, -120f))) {
                val m = l.tracks[0].let { it.at(it.length * .5f) }; stroke(v, TOOL_TYPE_FINGER, listOf(at(m), at(m + d))); assertEquals("memes arrets", listOf(900, 903), l.stops); seen += l.tracks[0].pts }
            assertTrue("formes : ${seen.size}", seen.size >= 2); assertTrue(s.state.bends.isNotEmpty())
            val r = Sim(kotlinx.serialization.json.Json.decodeFromString<GameState>(kotlinx.serialization.json.Json.encodeToString(GameState.serializer(), s.state)))
            assertEquals("forme gardee", l.tracks[0].pts.map { it.x.toInt() }, r.state.network[0].tracks[0].pts.map { it.x.toInt() })
        }
    }

    /** Une motrice ou un wagon se prend pres d'une station comme en pleine voie, et se pose sur une autre ligne. */
    @Test fun carry() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { state.trams = 4; state.wagons = 2 }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val up = 30 * v.dp
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            val l = s.open(900, 901)!!; val m = s.open(901, 902)!!; val t = s.state.fleet.first { it.line == l.id }; val o = s.state.fleet.first { it.line == m.id }
            assertTrue(s.addWagon(t)); var n = 0
            // Juste apres le depart, le wagon encore contre la station.
            while (n++ < 3000 && (t.stopped || t.s < 46f || t.s > 70f)) s.step(1 / 60f)
            while (n++ < 6000 && (o.stopped || o.s < 90f)) { val k = t.s; val f = t.stopped; s.step(1 / 60f); if (t.stopped != f && k > 1e6f) break }
            while (n++ < 9000 && t.stopped) s.step(1 / 60f)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.car(t, 1).first), at(s.car(o, 0).first).let { it.first to it.second + up })); assertEquals("wagon decroche", 0, t.wagons); assertEquals("wagon attele a l'autre rame", 1, o.wagons)
            val mid = m.tracks[0].let { it.at(it.length * .3f) }
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.car(t, 0).first), at(mid).let { it.first to it.second + up })); val u = s.state.fleet.single { it.line == m.id && it.id != o.id }; assertTrue("la motrice quitte sa ligne", s.state.fleet.none { it.line == l.id })
            assertTrue("posee ou le doigt la lache : ${s.car(u, 0).first.dist(mid)}", s.car(u, 0).first.dist(mid) < 60f)
            // Toucher une station n'a jamais tort.
            v.denied = null; for (id in listOf(900, 901, 902)) stroke(v, TOOL_TYPE_FINGER, listOf(at(s.station(id).pos))); assertNull("aucun refus au toucher", v.denied)
        }
    }

    /** L'aeroport se retire par sa piste, le pole en maintenant sa station puis en tirant. */
    @Test fun gear() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { state.airports = 2; state.hubs = 1; state.planes = 1 }) }
        Thread.sleep(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            assertTrue(s.addAirport(s.station(900))); assertTrue(s.addHub(s.station(902)))
            val q = s.field(s.station(900)).let { it.mid + it.axis * 74f }
            assertEquals(Gift.TERMINAL, v.gearAt(s, q)?.second)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(q), dot(v, 0).let { it.first to it.second })); assertFalse("aeroport retire", s.station(900).air); assertEquals(2, s.airFree())
        }
        // Maintenir la station, puis tirer.
        var hold: P? = null
        ui(act) { a -> val v = a.game; val q = v.sim!!.station(902).pos; hold = P(0, TOOL_TYPE_FINGER, v.cam.sx(q), v.cam.sy(q)); send(v, ACTION_DOWN, listOf(hold!!)) }
        Thread.sleep(4000)
        ui(act) { a -> val v = a.game; val p = hold!!; val (x, y) = dot(v, 0); repeat(10) { p.x += (x - p.x) * .4f; p.y += (y - p.y) * .4f; send(v, ACTION_MOVE, listOf(p)) }; send(v, ACTION_UP, listOf(p))
            assertFalse("pole retire", v.sim!!.station(902).hub); assertEquals(1, v.sim!!.hubsFree()) }
    }

    /** L'avion avance toujours dans le sens de son nez, au sol comme en l'air, et ne tourne pas d'un coup. */
    @Test fun planes() = scene { act ->
        ui(act) { a -> a.game.start(three(Station(903, Place.ETOILE, 1360f, 560f, 0f)).apply { state.airports = 3; state.planes = 2; state.stations.first { it.id == 902 }.let { state.stations -= it; state.stations += Station(902, Place.TRIANGLE, 900f, 760f, 0f) } }) }
        Thread.sleep(5000)
        val bad = ArrayList<String>(); val last = HashMap<Int, Pair<V2, V2>>()
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 1; val s = v.sim!!; for (id in listOf(900, 902, 903)) assertTrue(s.addAirport(s.station(id))); assertEquals(2, s.state.fleet.count { flies(it.line) }) }
        val end = SystemClock.uptimeMillis() + 40_000; var flown = 0; var k = 0
        while (SystemClock.uptimeMillis() < end) { Thread.sleep(16); if (++k == 900) ui(act) { a -> val s = a.game.sim!!; s.state.fleet.firstOrNull { flies(it.line) && !it.stopped }?.let { t -> s.divert(t, listOf(900, 902, 903).first { it !in s.line(t.line)!!.stops }.let(s::station)) } }
            ui(act) { a -> val v = a.game; val s = v.sim!!; for (t in s.state.fleet) if (flies(t.line)) { val p = v.cam.turn(v.plane(s, t).first); val w = v.turns[t.id] ?: continue; val d = V2(kotlin.math.cos(w), kotlin.math.sin(w)); if (!t.stopped) flown++; if (k < 90) continue
                last[t.id]?.let { (q, e) -> val m = p - q; if (m.len > .6f && (m.x * d.x + m.y * d.y) / m.len < .3f) bad += "recule ${"%.1f".format(m.len)} arret=${t.stopped} s=${t.s.toInt()}"
                    if (d.x * e.x + d.y * e.y < .5f && m.len > .6f) bad += "tourne d'un coup s=${t.s.toInt()}" }
                last[t.id] = p to d } } }
        assertTrue("vole $flown/$k", flown > k / 4); assertTrue(bad.size.toString() + bad.take(12), bad.size < 3)
    }

    /** Le ferry avance dans le sens de sa proue : il fait demi-tour a quai, pas en marche arriere au milieu de l'eau. */
    @Test fun ferries() = scene { act ->
        ui(act) { a -> a.game.start(Sim("budapest", 5).apply { state.ports = 3; state.nextStation = 1e9f }) }
        Thread.sleep(5000)
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 2; val s = v.sim!!; val (p, q) = s.shores().first(); s.addPort(p); s.addPort(q) }
        val bad = ArrayList<String>(); var far = 0f; var back = 0f; var last: V2? = null; var k = 0; val end = SystemClock.uptimeMillis() + 120_000; var legs = 0; var from = -1
        while (SystemClock.uptimeMillis() < end && legs < 5) { Thread.sleep(16); k++
            ui(act) { a -> val v = a.game; val s = v.sim!!; s.state.stations.forEach { it.overload = 0f }; val t = s.state.fleet.first { it.line == SEA }; if (t.from != from) { from = t.from; legs++ }
                val p = v.cam.turn(v.carAt(s, t, 0).first); val w = v.turns[t.id] ?: return@ui; val d = V2(kotlin.math.cos(w), kotlin.math.sin(w))
                last?.let { q -> val m = p - q; if (m.len > .2f && legs > 1 && !t.stopped) { far += m.len; if (m.x * d.x + m.y * d.y < 0f) { back += m.len; bad += "s=${t.s.toInt()}/${t.path?.length?.toInt()} de ${m.len.toInt()} arret=${t.stopped} k=$k" } } }
                last = p } }
        assertTrue("trajet $far $legs/$k", far > 200f); assertTrue("recule de ${back.toInt()} sur ${far.toInt()} ${bad.take(20)}", back < far * .02f)
    }

    /** Tourner le telephone en plein geste, carte deplacee et agrandie : la ville revient entiere, et rien ne reste en main. */
    @Test fun turned() = scene { act ->
        ui(act) { a -> a.game.start(three()) }
        Thread.sleep(3000)
        var wide = false; ui(act) { wide = it.game.width > it.game.height }
        val ways = listOf(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        for (way in if (wide) ways.reversed() + ways[1] else ways + ways[0]) {
            ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; v.zoom = 2.2f; v.panX = 400f; v.panY = -250f; v.camera(v.sim!!, 0f)
                val p = P(0, TOOL_TYPE_FINGER, v.cam.sx(v.sim!!.station(900).pos), v.cam.sy(v.sim!!.station(900).pos)); send(v, ACTION_DOWN, listOf(p)); p.x += 120f; send(v, ACTION_MOVE, listOf(p)); a.requestedOrientation = way }
            Thread.sleep(3500)
            ui(act) { a -> val v = a.game; assertEquals(way == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, v.width > v.height)
                assertNull("geste fini", GameView::class.java.getDeclaredField("drag").apply { isAccessible = true }.get(v)); assertEquals("recadre", 1f, v.zoom, .01f)
                for (st in v.sim!!.state.stations) { val x = v.cam.sx(st.pos); val y = v.cam.sy(st.pos); assertTrue("station hors de l'ecran $x $y", x > 0 && x < v.width && y > 0 && y < v.height) }
                val (x, y) = chip(v, Gift.TRAM); assertTrue("barre $x $y", x > 0 && x < v.width && y > v.height * .7f && y < v.height)
                val s = v.sim!!; s.state.network.toList().forEach(s::close); fun at(id: Int) = s.station(id).let { v.cam.sx(it.pos) to v.cam.sy(it.pos) }
                stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(901))); assertEquals("le jeu repond", 1, s.state.network.size) }
        }
        ui(act) { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    /** Jeu de routes : tracer, gommer, autoroute, rond-point et feu ; la voiture part et revient. */
    @Test fun town() {
        scene { act ->
            var h = 0; var b = 0
            ui(act) { a ->
                val s = Sim("bordeaux", 5, road = true).apply { state.nextHouse = 1e9f; state.roadStock = 60; state.bridges = 9; state.highwayStock = 1; state.roundStock = 1; state.lightStock = 1
                    state.shops.clear(); state.houses.clear(); state.cars.clear() }
                val c = s.land.center
                // Emplacement libre et au sec autour du centre.
                search@ for (y in -4..4) for (x in -14..6) { val p = V2(c.x + x * 40f, c.y + y * 40f)
                    if ((0..9).all { k -> (-2..2).all { l -> !s.land.water(p + V2(k * 40f, l * 40f), 30f) } }) { h = Cell.of(p); b = Cell.of(p + V2(280f, 0f)); break@search } }
                assertTrue("place trouvee", h > 0)
                s.state.shops += Shop(500, 0, b, 0, 0f, pins = 4); s.state.houses += House(510, 0, h, 0f); s.state.cars += Car(511, 510)
                a.game.start(Sim(s.state))
            }
            Thread.sleep(2500)
            ui(act) { a ->
                val v = a.game; v.covered = false; v.hidden = false; v.speed = 0
                val s = v.sim!!; val dp = v.resources.displayMetrics.density
                fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
                val home = Cell.pos(h); val shop = Cell.pos(b)
                stroke(v, TOOL_TYPE_FINGER, listOf(at(home), at(home + V2(120f, 0f)), at(home)))
                assertEquals("aller-retour : rien", 0, s.state.roads.size)
                stroke(v, TOOL_TYPE_FINGER, listOf(at(home), at(shop)))
                assertTrue("la route part de la maison", s.net.length(h, b) < 1e8f)
                // Une branche dans le vide fait un carrefour.
                val mid = Cell.pos(Cell.of(home + V2(80f, 0f)))
                stroke(v, TOOL_TYPE_STYLUS, listOf(at(mid), at(mid + V2(0f, 80f))))
                val laid = s.state.roads.size
                assertTrue("carrefour", s.net.crossing(Cell.of(mid)))
                fun knot() = at(mid).let { it.first to it.second + 30 * dp }
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.FEU), knot()))
                assertEquals("feu pose", 0, s.lightsFree())
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.ROUTE)))
                stroke(v, TOOL_TYPE_FINGER, listOf(at(mid)))
                assertEquals("la gomme reprend le feu", 1, s.lightsFree())
                stroke(v, TOOL_TYPE_FINGER, listOf(at(mid + V2(0f, 60f))))
                assertEquals("la gomme retire un troncon", laid - 1, s.state.roads.size)
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.ROUTE)))
                stroke(v, TOOL_TYPE_FINGER, listOf(at(mid), at(mid + V2(0f, 80f))))
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.ROND), knot()))
                assertEquals("rond-point pose", 0, s.roundsFree())

                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.AUTOROUTE)))
                stroke(v, TOOL_TYPE_FINGER, listOf(at(home), at(shop)))
                assertEquals("autoroute posee", 1, s.state.highways.size)
                repeat(90) { s.step(1 / 60f) }
                assertTrue("la voiture roule", s.state.cars.any { !it.stopped })
                repeat(900) { s.step(1 / 60f) }
                assertTrue("demande emportee", s.state.delivered >= 1)
                v.speed = 1
            }
            Thread.sleep(1500)
        }
    }

    /** Attelage par glisser. */
    @Test fun train() {
        scene { act ->
            ui(act) { it.game.start(Sim("bordeaux", 5).apply { state.nextStation = 1e9f; state.bridges = 9; state.trams = 4; state.wagons = 2 }) }
            Thread.sleep(2500)
            ui(act) { a ->
                val v = a.game; v.covered = false; v.hidden = false; v.speed = 0
                val s = v.sim!!; val dp = v.resources.displayMetrics.density
                val n = s.state.stations.map { it.id }
                assertNotNull(s.open(n[0], n[1])); val t = s.state.fleet[0]
                fun drop() = s.car(t, 0).first.let { v.cam.sx(it) to v.cam.sy(it) + 30 * dp }
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.WAGON), drop()))
                assertEquals("wagon attele", 1, t.wagons)
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.TRAM), drop()))
                assertEquals("seconde motrice attelee", 2, t.locos)
                // Une ligne sans tram en recoit un d'un seul toucher.
                val l = s.open(n[1], n[2])!!; s.state.fleet.filter { it.line == l.id }.forEach(s::recall); assertTrue(s.bare(l)); assertTrue(s.tramsFree() > 0)
                val m = l.tracks[0].let { it.at(it.length / 2) }; val free = s.tramsFree()
                stroke(v, TOOL_TYPE_FINGER, listOf(v.cam.sx(m) to v.cam.sy(m)))
                assertFalse("le tram est parti sur la ligne", s.bare(l)); assertEquals(free - 1, s.tramsFree())
                v.speed = 1
            }
            Thread.sleep(2500)
        }
    }

    /** Le reglage du theme repeint tout de suite le jeu, debout comme couche. */
    @Test fun darkFollowsTheSetting() {
        scene { act ->
            val look = MainActivity::class.java.declaredMethods.first { it.name.startsWith("setLook") }.apply { isAccessible = true }
            for (k in listOf(2, 1, 2)) {
                ui(act) { look.invoke(it, k) }
                Thread.sleep(700)
                ui(act) { assertEquals("theme $k", k == 2, it.game.dark) }
            }
            ui(act) { look.invoke(it, 0) }
        }
    }

    /** Une fois l'essai fini, reussi ou non, la vue cesse de se redessiner : la fermeture attend l'inactivite. */
    private fun scene(block: (MainActivity) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use {
        val act = open()
        try { block(act) } finally { ui(act) { it.game.visibility = android.view.View.GONE } }
    }

    /** Ecran ouvert, trouve sans attendre l'inactivite. Argument « couche » : la meme serie, telephone couche. */
    private fun open(): MainActivity {
        val i = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        var a: MainActivity? = null
        i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("couche") != null) {
            ui(a!!) { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            Thread.sleep(2500)
            ui(a!!) { assertTrue("couche", it.game.width > it.game.height) }
        }
        // Argument « maquette » : les memes gestes, camera penchee.
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("maquette") != null) { ui(a!!) { it.game.leaning = true }; Thread.sleep(500) }
        return a!!
    }

    /** Sur le fil d'affichage, sans attendre l'inactivite : un jeu anime n'est jamais inactif. */
    private fun ui(a: MainActivity, block: (MainActivity) -> Unit) {
        val task = java.util.concurrent.FutureTask { block(a) }
        a.runOnUiThread(task)
        try { task.get(20, java.util.concurrent.TimeUnit.SECONDS) } catch (e: java.util.concurrent.ExecutionException) { throw e.cause!! }
        catch (e: java.util.concurrent.TimeoutException) { a.mainLooper.thread.stackTrace.take(14).forEach { android.util.Log.e("MiniBloque", "$it") }; throw e }
    }

    /** Decrocher un wagon le rend a la reserve ; puis l'ecran de fin, photographie. */
    @Test fun wagonAndOver() {
        scene { act ->
            ui(act) { it.game.start(Sim("bordeaux", 5).apply { state.bridges = 9; state.wagons = 1; state.nextStation = 1e9f; state.delivered = 137 }) }
            Thread.sleep(2500)
            ui(act) { a ->
                val v = a.game
                v.covered = false; v.hidden = false; v.speed = 0
                val s = v.sim!!
                val n = s.state.stations.map { it.id }
                val l = s.open(n[0], n[1])!!
                val t = s.state.fleet[0]
                assertTrue(s.addWagon(t))
                // Rame en pleine voie, loin des poignees.
                val half = l.tracks[0].length / 2
                var guard = 0
                while (guard++ < 2000 && (t.stopped || t.s < half + 20f)) s.step(1 / 60f)
                fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
                stroke(v, TOOL_TYPE_FINGER, listOf(at(s.car(t, 1).first), 40f to v.height * .55f))
                assertEquals("le wagon est decroche", 0, t.wagons)
                assertEquals(1, s.wagonsFree())
                for (x in s.state.stations) { repeat(30) { x.waiting += Place.LOSANGE }; x.overload = .99f }
                v.speed = 1
            }
            Thread.sleep(9000)
            val shot = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ui(act) { a ->
                assertEquals(Phase.OVER, a.game.sim!!.state.phase)
                java.io.File(a.filesDir, "over.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** En maquette : deux doigts font tourner la carte, l'inclinent, et le point tenu reste sous les doigts. */
    @Test fun orbit() = scene { act ->
        ui(act) { it.game.start(Sim("bordeaux", 5)); it.game.leaning = true }
        Thread.sleep(2500)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val x = v.width / 2f; val y = v.height / 2f; val r = v.width.coerceAtMost(v.height) * .3f
            fun two(at: (Float) -> List<Pair<Float, Float>>) {
                val p = at(0f).mapIndexed { i, q -> P(i, TOOL_TYPE_FINGER, q.first, q.second) }
                send(v, ACTION_DOWN, p.take(1)); send(v, ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), p)
                for (i in 1..30) { at(i / 30f).forEachIndexed { k, q -> p[k].x = q.first; p[k].y = q.second }; send(v, ACTION_MOVE, p) }
                send(v, ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), p); send(v, ACTION_UP, p.take(1))
            }
            val held = v.cam.world(x, y)
            two { t -> val c = kotlin.math.cos(t); val s = kotlin.math.sin(t); listOf(x - r * c to y - r * s, x + r * c to y + r * s) }
            assertTrue("rotation ${v.yaw}", v.yaw < -.7f && v.yaw > -1.02f)
            assertTrue("le point tenu glisse de ${held.dist(v.cam.world(x, y))}", held.dist(v.cam.world(x, y)) < 6f)
            assertEquals("un pivot n'incline pas", Camera.TILT, v.pitch, .001f)
            val yaw = v.yaw
            two { t -> listOf(x - r to y - 120 * t, x + r to y - 120 * t) }
            assertTrue("inclinaison ${v.pitch}", v.pitch > Camera.TILT + .08f); assertEquals("une inclinaison ne tourne pas", yaw, v.yaw, .001f)
            val z = v.zoom; two { t -> listOf(x - r * (.5f + t * .5f) to y, x + r * (.5f + t * .5f) to y) }
            assertTrue("zoom", v.zoom > z * 1.4f); assertEquals("un zoom garde le cap", yaw, v.yaw, .001f)
            // De vrais doigts : en biais, l'un plus lent que l'autre, avec un peu de derive ; seul le glissement commun incline.
            val bad = ArrayList<String>()
            fun hand(name: String, deg: Int, tilts: Boolean, a: Pair<Float, Float>, b: Pair<Float, Float>) {
                v.pitch = Camera.TILT; v.yaw = 0f; v.zoom = 1f; v.panX = 0f; v.panY = 0f; v.camera(v.sim!!, 0f)
                val w = Math.toRadians(deg.toDouble()).toFloat(); val c = kotlin.math.cos(w) * r * .7f; val s = kotlin.math.sin(w) * r * .7f; val d = v.dp
                two { t -> listOf(x - c + a.first * d * t to y - s + a.second * d * t, x + c + b.first * d * t to y + s + b.second * d * t) }
                if ((kotlin.math.abs(v.pitch - Camera.TILT) > .1f) != tilts) bad += "$name $deg : ${v.pitch}"
            }
            for (deg in listOf(-70, -40, 0, 35, 55, 90)) {
                hand("monter", deg, true, 6f to -70f, 14f to -95f); hand("descendre", deg, true, -12f to 95f, 4f to 62f)
                hand("deplacer", deg, false, 80f to -14f, 95f to 10f)
                val w = Math.toRadians(deg.toDouble()).toFloat(); val c = kotlin.math.cos(w) * 60f; val s = kotlin.math.sin(w) * 60f
                hand("ecarter", deg, false, -c to -s, c to s); hand("ecarter d'un doigt", deg, false, 0f to 0f, c to s); hand("pivoter", deg, false, s to -c, -s to c)
            }
            assertTrue("gestes mal compris : $bad", bad.isEmpty())
            v.yaw = .5f; v.homing = true
        }
        Thread.sleep(3000)
        ui(act) { a -> assertEquals("retour au nord", 0f, a.game.yaw, 0f); assertEquals(Camera.TILT, a.game.pitch, 0f) }
    }
}
