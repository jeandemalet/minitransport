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
import kotlin.math.*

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
            rest(2500)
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
        rest(5000)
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
            rest(9000)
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
            rest(600)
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
            rest(1500)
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
        rest(9000)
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
        rest(1500)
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
            rest(9000)
            for (kind in listOf(SEA, BULLET + 1, TRAMS)) {
                ui(act) { a -> a.game.covered = false; a.game.hidden = false; a.game.speed = 1 }
                // Attend qu'il soit en route, loin des stations.
                var done = false; var n = 0
                while (!done && n++ < 80) { rest(100); ui(act) { a ->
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
            rest(6000)
            // Rang de la rame, ligne visee, prise (0 motrice, 1 entre motrice et wagon), pose (0 la voiture vise, 1 le doigt vise).
            for ((k, to, how) in listOf(Triple(0, 1, 0), Triple(0, 0, 3), Triple(1, TRAMS, 1), Triple(2, 0, 2), Triple(0, TRAMS, 0))) {
                ui(act) { a -> a.game.covered = false; a.game.hidden = false; a.game.speed = 1 }
                var done = false; var n = 0
                while (!done && n++ < 120) { rest(100); ui(act) { a ->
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

    /** Pastille d'une ligne dans la legende. */
    private fun dot(v: GameView, line: Int): Pair<Float, Float> {
        val list = GameView::class.java.getDeclaredField("items").apply { isAccessible = true }.get(v) as List<*>
        fun f(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
        val o = list.first { f(it!!, "kind") == null && f(it, "line") == line }!!
        return f(o, "x") as Float to f(o, "y") as Float
    }
    private fun three(vararg more: Station) = Sim("bordeaux", 5).apply { state.stations.clear(); state.stations += listOf(Station(900, Place.ROND, 560f, 340f, 0f), Station(901, Place.CARRE, 860f, 340f, 0f), Station(902, Place.TRIANGLE, 860f, 600f, 0f)) + more; state.bridges = 99; state.nextStation = 1e9f }

    /** Carte agrandie : la station qui deborde hors de l'ecran a son repere au bord, il y emmene ; un trait tenu au bord fait defiler. */
    @Test fun beacon() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { station(902).let { it.overload = .55f; repeat(14) { _ -> it.waiting += Place.ROND } } }) }
        rest(3000)
        fun look(v: GameView, p: V2) { v.zoom = 3.4f; v.panX = p.x - v.sim!!.land.center.x; v.panY = p.y - v.sim!!.land.center.y }
        fun photo(name: String) = ui(act) { a -> val shot = android.graphics.Bitmap.createBitmap(a.game.width, a.game.height, android.graphics.Bitmap.Config.ARGB_8888); a.game.draw(android.graphics.Canvas(shot)); java.io.File(a.filesDir, name).outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; assertEquals("tout se voit", null, v.beacon.spot(902)); look(v, V2(560f, 340f)) }
        rest(1500); photo("phare_0.png")
        ui(act) { a -> val v = a.game; val m = v.beacon.spot(902); assertNotNull("repere", m); stroke(v, TOOL_TYPE_FINGER, listOf(m!!)); assertTrue("rien trace", v.sim!!.state.network.isEmpty()) }
        rest(3200); photo("phare_1.png")
        ui(act) { a -> val v = a.game; val p = V2(860f, 600f); assertTrue("la carte y va", v.cam.sx(p) in 0f..v.width.toFloat() && v.cam.sy(p) in v.top..v.height - v.dock); assertEquals(null, v.beacon.spot(902)); look(v, V2(560f, 340f)) }
        rest(1200); var x0 = 0f; var y0 = 0f; lateinit var f: P
        ui(act) { a -> val v = a.game; x0 = v.panX; y0 = v.panY; val p = V2(560f, 340f); f = P(0, TOOL_TYPE_FINGER, v.cam.sx(p), v.cam.sy(p)); send(v, ACTION_DOWN, listOf(f))
            // Vers la station 901 : a droite telephone couche, vers le haut ou le bas debout.
            val q = v.cam.sx(V2(860f, 340f)) - f.x; val r = v.cam.sy(V2(860f, 340f)) - f.y; val tx = if (abs(q) > abs(r)) (if (q > 0) v.width - 8f else 8f) else f.x; val ty = if (abs(q) > abs(r)) f.y else if (r > 0) v.height - v.dock - 8f else v.top + 8f
            val sx = f.x; val sy = f.y; for (i in 1..12) { f.x = sx + (tx - sx) * i / 12; f.y = sy + (ty - sy) * i / 12; send(v, ACTION_MOVE, listOf(f)) } }
        rest(2600); photo("phare_2.png")
        ui(act) { a -> val v = a.game; assertTrue("la carte defile", hypot(v.panX - x0, v.panY - y0) > 90f); send(v, ACTION_UP, listOf(f)); assertEquals("le trait a trouve l'autre station", listOf(900, 901), v.sim!!.state.network.single().stops) }
    }

    /** Partie expert : le geste en cours revient sur ses pas, jamais sur les precedents ; ni poignee, ni troncon, ni pastille, ni gomme. */
    /** Une partie perdue repart d'un soir passe, une seule fois. */
    @Test fun past() = scene { act ->
        lateinit var main: MainActivity; ui(act) { main = it }
        val store = Store(main.applicationContext)
        fun call(name: String, type: Class<*>, arg: Any) = MainActivity::class.java.getDeclaredMethod(name, type).apply { isAccessible = true }.invoke(main, arg)
        val panel = Class.forName("com.demalet.minitransport.Panel"); val none = panel.enumConstants!!.first { it.toString() == "NONE" }
        fun live(days: Float) = ui(act) { a -> val s = a.game.sim!!; val end = s.state.time + days * Sim.DAY; while (s.state.phase == Phase.PLAY && s.state.time < end) { for (x in s.state.stations) { x.overload = 0f; x.waiting.clear() }; s.step(1 / 60f) } }
        fun pick() { rest(1500); ui(act) { a -> val s = a.game.sim!!; assertEquals(Phase.CHOICE, s.state.phase); s.choose(s.state.gifts[0]); call("show", panel, none) }; rest(800) }
        fun lose() { ui(act) { a -> val s = a.game.sim!!; for (x in s.state.stations.take(1)) { x.overload = 1f; repeat(20) { x.waiting += Place.entries.first { k -> k != x.kind } } }; a.game.speed = 1; repeat(30) { if (s.state.phase == Phase.PLAY) s.step(1 / 60f) }; assertEquals("perdu", Phase.OVER, s.state.phase) }; rest(6500) }
        fun photo(name: String) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { b -> java.io.File(main.filesDir, name).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        ui(act) { a -> call("play", GameState::class.java, Sim.of(Game.RAIL, "budapest", 5).state) }; rest(2500)
        repeat(4) { live(1.2f); pick() }
        live(.4f); lose(); photo("past_0.png")
        ui(act) { a -> val s = a.game.sim!!; assertEquals("le soir d'avant", 3, store.past(s.state)); assertEquals("proposee aussi a l'accueil", 3, store.lost(Game.RAIL, "budapest")?.second); val lost = s.state.fatal
            call("play", GameState::class.java, store.rewind(s.state, 3)!!)
            val n = a.game.sim!!.state; assertEquals(3, n.day); assertEquals(Phase.CHOICE, n.phase); assertTrue(n.again); assertEquals(lost, n.omen); assertEquals("reprise, elle ne l'est plus", null, store.lost(Game.RAIL, "budapest")) }
        rest(2500); photo("past_1.png"); pick(); rest(1500); photo("past_2.png")
        ui(act) { a -> assertEquals("montre une fois", -1, a.game.sim!!.state.omen); assertEquals("gardee", 3, store.load(Game.RAIL, "budapest")!!.day) }
        live(1.2f); pick(); live(.8f); lose()
        ui(act) { a -> assertEquals("une seule chance", null, store.past(a.game.sim!!.state)) }
    }

    @Test fun lasting() = scene { act ->
        ui(act) { a -> a.game.start(Sim("bordeaux", 5, hard = true).apply { val o = three().state; state.stations.clear(); state.stations += o.stations; state.bridges = 99; state.nextStation = 1e9f }) }
        rest(5000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            fun at(id: Int) = at(s.station(id).pos)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(901), at(902), at(901)))
            val l = s.state.network.single(); assertEquals("le geste revient sur ses pas", listOf(900, 901), l.stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, true)!!), at(901), at(V2(760f, 420f)))); assertEquals("la poignee ne decroche pas", listOf(900, 901), l.stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(s.handle(l, true)!!), at(902))); assertEquals("elle prolonge", listOf(900, 901, 902), l.stops)
            stroke(v, TOOL_TYPE_STYLUS, listOf(at(901)), BUTTON_STYLUS_PRIMARY); assertEquals("la gomme non plus", listOf(900, 901, 902), l.stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(710f, 340f)), at(V2(710f, 470f)))); assertTrue("trace garde", s.state.bends.isEmpty())
            stroke(v, TOOL_TYPE_FINGER, listOf(dot(v, l.id))); stroke(v, TOOL_TYPE_FINGER, listOf(dot(v, l.id).let { (x, y) -> x to y - 47 * v.resources.displayMetrics.density }))
            assertEquals("la pastille non plus", listOf(900, 901, 902), s.state.network.single().stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(710f, 340f)), at(V2(710f, 470f))))
        }
        rest(900)
        ui(act) { a -> val shot = android.graphics.Bitmap.createBitmap(a.game.width, a.game.height, android.graphics.Bitmap.Config.ARGB_8888); a.game.draw(android.graphics.Canvas(shot))
            java.io.File(a.filesDir, "over.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        var h = 0; var b = 0
        ui(act) { a -> val s = Sim("bordeaux", 5, road = true, hard = true); s.state.nextHouse = 1e9f; s.state.roadStock = 60; s.state.bridges = 9; s.state.highwayStock = 1
            h = s.state.houses[0].cell; b = s.state.shops.first { it.color == s.state.houses[0].color }.cell; a.game.start(s) }
        rest(3500)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(c: Int) = Cell.pos(c).let { v.cam.sx(it) to v.cam.sy(it) }
            s.settle(); assertTrue("relie", s.link(h, b, .5f)); val was = s.state.roads.toSet()
            stroke(v, TOOL_TYPE_STYLUS, listOf(at(h), at(b)), BUTTON_STYLUS_PRIMARY); assertEquals("la gomme laisse la rue", was, s.state.roads.toSet())
            stroke(v, TOOL_TYPE_FINGER, listOf(chip(v, Gift.ROUTE))); stroke(v, TOOL_TYPE_FINGER, listOf(at(h), at(b))); assertTrue("l'outil ne gomme pas", s.state.roads.containsAll(was))
        }
    }


    /** Partie libre : la palette s'ouvre, on glisse, on pose a la chaine, on gomme ; refermee, les gestes d'avant reviennent. */
    @Test fun atelier() = scene { act ->
        for (game in Game.entries) {
            ui(act) { a -> a.game.start(Sim.of(game, "paris", 5, free = true).apply { state.nextStation = 1e9f; state.nextHouse = 1e9f }) }
            rest(4000)
            fun knob(v: GameView) = v.button(4) to 92 * v.dp
            ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; stroke(v, TOOL_TYPE_FINGER, listOf(knob(v))); assertTrue("ouverte", v.atelier.open) }
            rest(7000)
            ui(act) { a ->
                val v = a.game; val s = v.sim!!; val g = s.state; val m = s.mason; val dp = v.dp; val k = knob(v); val rail = game == Game.RAIL; val cols = if (rail) 4 else 5
                fun spot(i: Int) = k.first - 44 * dp * (cols - i % cols) to k.second + 44 * dp * (i / cols)
                val rubber = k.first - 44 * dp * (cols + 1) to k.second + 22 * dp
                fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
                fun low(p: V2) = at(p).let { it.first to it.second + 30 * dp }
                fun seen(p: V2) = at(p).let { (x, y) -> x in 40 * dp..v.width - 40 * dp && y > 90 * dp && y < v.height - v.dock - 40 * dp && (x < v.width - 350 * dp || y > 200 * dp) }
                fun place(ok: (V2) -> Boolean) = (0 until 4000).map { V2(100f + it % 80 * 18f, 90f + it / 80 * 16f) }.filter { seen(it) }.sortedBy { it.dist(s.land.center) }.first { p -> ok(p) && ok(p + V2(9f, 9f)) && ok(p - V2(9f, 9f)) }
                fun count() = g.stations.size + g.houses.size + g.shops.size
                if (rail) {
                    val p = place { m.plot(it) != null }; var n = count(); stroke(v, TOOL_TYPE_FINGER, listOf(spot(1), low(p))); assertEquals("glissee", n + 1, count()); assertEquals(Place.CARRE, g.stations.last().kind); assertTrue(g.stations.last().pos.dist(p) < 90f); assertTrue("la ville attend", g.craft)
                    stroke(v, TOOL_TYPE_FINGER, listOf(spot(5))); assertEquals("choisie", Place.ETOILE, v.atelier.armed?.place); val q = place { m.plot(it) != null }; n = count(); stroke(v, TOOL_TYPE_FINGER, listOf(at(q))); assertEquals("a la chaine", n + 1, count())
                    val star = g.stations.last(); assertEquals(Place.ETOILE, star.kind); val (a0, b0) = g.stations; s.open(a0.id, star.id)!!.let { l -> assertTrue(s.extend(l, true, b0.id)) }
                    stroke(v, TOOL_TYPE_STYLUS, listOf(rubber, at(star.pos))); assertTrue("gommee", star !in g.stations); assertEquals("la ligne se referme", listOf(a0.id, b0.id), g.network.single().stops); assertTrue(g.fleet.all { it.from != star.id && it.to != star.id })
                } else {
                    val p = place { m.lot(1, it) != null }; var n = g.shops.size; stroke(v, TOOL_TYPE_FINGER, listOf(spot(1), low(p))); assertEquals("immeuble", n + 1, g.shops.size); val b = g.shops.last(); assertEquals(1, b.color)
                    stroke(v, TOOL_TYPE_FINGER, listOf(spot(6))); n = g.houses.size; repeat(2) { val q = place { m.yard(it) != null }; stroke(v, TOOL_TYPE_FINGER, listOf(at(q))) }; assertEquals("deux maisons", n + 2, g.houses.size); val h = g.houses.last()
                    stroke(v, TOOL_TYPE_FINGER, listOf(rubber)); assertTrue(v.atelier.armed!!.erase); stroke(v, TOOL_TYPE_FINGER, listOf(at(b.body))); assertTrue("immeuble gomme", b !in g.shops); stroke(v, TOOL_TYPE_FINGER, listOf(at(h.pos))); assertTrue("maison gommee", h !in g.houses); assertTrue(g.cars.none { it.home == h.id })
                }
                stroke(v, TOOL_TYPE_FINGER, listOf(k)); assertFalse("refermee", v.atelier.open); assertNull(v.atelier.armed); val n = count(); s.events.clear()
                if (rail) { val (x, y) = g.stations.filter { z -> seen(z.pos) && g.network.none { z.id in it.stops } }.let { it[0] to (it.getOrNull(1) ?: g.stations[0]) }; stroke(v, TOOL_TYPE_FINGER, listOf(at(x.pos), at(y.pos))); assertEquals("une ligne de plus", 2, g.network.size) }
                assertEquals(n, count()); repeat(1200) { s.step(1 / 60f) }; assertEquals("rien ne pousse", n, count()); v.speed = 1
            }
            rest(500)
        }
    }

    /** Un coup de gomme se reprend : la ville revient telle qu'elle etait, sans que la vue bouge. */
    /** Un arret retire au stylet se reprend : la ligne retrouve sa place et sa forme. */
    @Test fun pared() = scene { act ->
        ui(act) { a -> a.game.start(Sim.of(Game.RAIL, "paris", 5).apply { state.nextStation = 1e9f; state.bridges = 9; state.lines = 3
            val c = land.center; state.stations.clear(); state.network.clear(); state.fleet.clear()
            listOf(-200f to 0f, 0f to 90f, 200f to 0f).forEachIndexed { i, (x, y) -> state.stations += Station(700 + i, Place.entries[i], c.x + x, c.y + y, 0f) }; open(700, 701); extend(line(0)!!, true, 702) }) }
        rest(2500)
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val l = s.state.network.single(); assertEquals(3, l.stops.size)
            fun at(i: Int) = s.station(i).pos.let { v.cam.sx(it) to v.cam.sy(it) }
            stroke(v, TOOL_TYPE_STYLUS, listOf(at(701)), BUTTON_STYLUS_PRIMARY); assertEquals(listOf(700, 702), l.stops) }
        rest(700)
        ui(act) { a -> val v = a.game; val s = v.sim!!; val o = v.backSpot(); assertNotNull("fleche de reprise", o)
            stroke(v, TOOL_TYPE_FINGER, listOf(o!!)); assertEquals(listOf(700, 701, 702), s.state.network.single().stops); assertNull("une seule fois", v.backSpot()) }
    }
    /** La main montre comment tirer une voie jusqu'a une station oubliee ; le geste montre est bien celui qui marche. */
    @Test fun detour() = scene { act ->
        ui(act) { a -> a.game.start(Sim.of(Game.RAIL, "paris", 5).apply { state.nextStation = 1e9f; state.bridges = 9; state.lines = 3; state.time = 30f
            val c = land.center; state.stations.clear(); state.network.clear(); state.fleet.clear()
            listOf(-220f to 0f, 220f to 0f, 0f to 80f).forEachIndexed { i, (x, y) -> state.stations += Station(700 + i, Place.entries[i], c.x + x, c.y + y, 0f) }; open(700, 701) }) }
        rest(2500)
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val h = v.detour(s); assertNotNull("la main montre", h)
            stroke(v, TOOL_TYPE_FINGER, (0..8).map { val p = h!!.from + (h.to!! - h.from) * (it / 8f); p.x to p.y }); assertEquals(listOf(700, 702, 701), s.state.network.single().stops); assertNull("une fois reliee, plus rien", v.detour(s)) }
    }
    @Test fun undone() = scene { act ->
        ui(act) { a -> a.game.start(Sim.of(Game.RAIL, "paris", 5, free = true).apply { state.nextStation = 1e9f }) }
        rest(4000)
        fun knob(v: GameView) = v.button(4) to 92 * v.dp
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; stroke(v, TOOL_TYPE_FINGER, listOf(knob(v))); assertFalse("ouvrir ne change rien", v.sim!!.state.vast) }
        rest(1500); var n = 0; var id = 0; var zoom = 0f
        ui(act) { a -> val v = a.game; val s = v.sim!!; val k = knob(v); val dp = v.dp
            val x = s.state.stations.first(); id = x.id; n = s.state.stations.size; zoom = v.cam.scale
            stroke(v, TOOL_TYPE_FINGER, listOf(k.first - 220 * dp to k.second + 22 * dp)); assertTrue(v.atelier.armed!!.erase)
            stroke(v, TOOL_TYPE_FINGER, listOf(v.cam.sx(x.pos) to v.cam.sy(x.pos))); assertEquals("gommee", n - 1, s.state.stations.size) }
        rest(700); 
        ui(act) { a -> val v = a.game; val k = knob(v); val dp = v.dp
            stroke(v, TOOL_TYPE_FINGER, listOf(k.first - 220 * dp to k.second + 128 * dp)); assertEquals("revenue", n, v.sim!!.state.stations.size); assertTrue(v.sim!!.state.stations.any { it.id == id }); assertTrue("palette ouverte", v.atelier.open); assertEquals(zoom, v.cam.scale, .01f) }
        rest(800)
    }

    /** Appareil photo de la maquette : une copie de la ville pose, la photo arrive dans la galerie, la vraie partie n'a pas bouge. */
    @Test fun finder() = scene { act ->
        fun shots() = act.contentResolver.query(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf("width", "height"), "_display_name LIKE 'Mini Transport %'", null, "_id DESC")!!.use { c -> List(c.count) { c.moveToNext(); c.getInt(0) to c.getInt(1) } }
        ui(act) { a -> a.game.start(Sim.of(Game.ROAD, "paris", 5)); a.game.solid(true); a.game.covered = false; a.game.hidden = false }
        for (i in 0..200) { Thread.sleep(1500); var deep = false; ui(act) { deep = it.game.depth >= 1f }; if (deep) break }
        rest(2500); val had = shots().size; var time = 0f; var truth: Sim? = null
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; assertTrue("maquette", v.depth >= 1f); truth = v.sim; time = v.sim!!.state.time; stroke(v, TOOL_TYPE_FINGER, listOf(v.button(3) to 86 * v.dp)); assertTrue("sorti", v.finder.on); assertNotSame(truth, v.sim); assertSame(truth, v.played); time = truth!!.state.time }
        rest(3000)
        fun knob(v: GameView, name: String): Pair<Float, Float> { val m = Finder::class.java.getDeclaredMethod("get" + name).apply { isAccessible = true }; @Suppress("UNCHECKED_CAST") return m.invoke(v.finder) as Pair<Float, Float> }
        fun dial(v: GameView, i: Int): Pair<Float, Float> { val m = Finder::class.java.getDeclaredMethod("dialSpot", Int::class.java).apply { isAccessible = true }; @Suppress("UNCHECKED_CAST") return m.invoke(v.finder, i) as Pair<Float, Float> }
        ui(act) { a -> val v = a.game; val f = v.finder
            val noon = f.hour(v.sim!!); stroke(v, TOOL_TYPE_FINGER, listOf(dial(v, 0))); val (x, y) = dial(v, 2); stroke(v, TOOL_TYPE_FINGER, listOf(x to y - 42 * v.dp, x - 90 * v.dp to y - 42 * v.dp)); assertTrue("l'heure tourne", f.hour(v.sim!!) > noon + .1f)
            stroke(v, TOOL_TYPE_FINGER, listOf(v.width / 2f to v.height * .4f)); assertEquals("rien n'est trace", truth!!.state.roads.size, v.sim!!.state.roads.size); stroke(v, TOOL_TYPE_FINGER, listOf(knob(v, "Shutter"))) }
        for (i in 0..40) { Thread.sleep(1000); if (shots().size > had) break }
        assertEquals("une photo", had + 1, shots().size); var wide = 0 to 0; ui(act) { wide = it.game.width to it.game.height }; val (w, h) = shots().first(); assertTrue("fine $w x $h", w >= wide.first && h >= wide.second)
        ui(act) { a -> val v = a.game; stroke(v, TOOL_TYPE_FINGER, listOf(dial(v, 3))); val (x, y) = dial(v, 2); stroke(v, TOOL_TYPE_FINGER, listOf(x to y - 42 * v.dp, x - 90 * v.dp to y - 42 * v.dp)); stroke(v, TOOL_TYPE_FINGER, listOf(knob(v, "Shutter"))) }
        for (i in 0..240) { Thread.sleep(1000); if (shots().size > had + 1) break }
        assertEquals("une pose", had + 2, shots().size)
        ui(act) { a -> val v = a.game; assertEquals("la vraie partie attend", time, truth!!.state.time, 0f); stroke(v, TOOL_TYPE_FINGER, listOf(knob(v, "Exit"))); assertFalse(v.finder.on); assertSame(truth, v.sim); v.solid(false) }
    }

    /** A bord d'une rame en maquette : le bouton y monte, elle reste au milieu de l'image, un toucher rend la vue d'avant. */
    @Test fun aboard() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { open(900, 901); open(901, 902) }); a.game.solid(true); a.game.covered = false; a.game.hidden = false }
        for (i in 0..240) { Thread.sleep(1500); var deep = false; ui(act) { it.game.covered = false; it.game.hidden = false; deep = it.game.depth >= 1f }; if (deep) break }
        rest(2500); var was = 0f to 0f; var size = 0f; var id = -1
        ui(act) { a -> val v = a.game; val s = v.sim!!; assertTrue("maquette", v.depth >= 1f); v.speed = 1; was = v.panX to v.panY; size = v.cam.scale; stroke(v, TOOL_TYPE_FINGER, listOf(v.button(2) to 86 * v.dp)); assertTrue("a bord", v.ride.on) }
        for (k in 0..4) { rest(3000); ui(act) { a -> val v = a.game; id = v.sim!!.state.fleet.first { v.ride.isOn(it.id) }.id; val p = v.poses[id]!!; if (k > 0) { assertTrue("de pres ${v.cam.scale / size}", v.cam.scale > size * 2.5f); assertTrue("au milieu ${v.x(p) / v.width} ${v.y(p) / v.height}", v.x(p) / v.width in .3f..(.7f) && v.y(p) / v.height in .3f..(.8f)) } } }
        ui(act) { a -> val v = a.game; val n = v.sim!!.state.network.size; stroke(v, TOOL_TYPE_FINGER, listOf(v.width * .12f to v.height * .5f, v.width * .3f to v.height * .6f)); assertFalse("descendu", v.ride.on); assertEquals("rien n'est trace", n, v.sim!!.state.network.size) }
        for (i in 0..60) { Thread.sleep(500); var still = true; ui(act) { still = it.game.ride.live }; if (!still) break }
        ui(act) { a -> val v = a.game; assertFalse(v.ride.live); assertEquals("la vue d'avant", was.first, v.panX, 2f); assertEquals(was.second, v.panY, 2f); assertEquals(size, v.cam.scale, size * .02f); assertEquals(0f, v.yaw, .02f); assertEquals(Camera.TILT, v.pitch, .02f)
            // Deux touchers sur la rame y montent aussi.
            v.speed = 0; val p = v.poses[id]!!; repeat(2) { stroke(v, TOOL_TYPE_FINGER, listOf(v.x(p) to v.y(p))) }; assertTrue("deux touchers", v.ride.on); v.ride.leave() }
        rest(3000); ui(act) { a -> a.game.solid(false) }
    }

    /** Telepherique : la croix de la legende, le cable lache dans le vide, le cable repose ailleurs. */
    @Test fun cable() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { state.cables = 1; state.day = 9; state.time = Sim.DAY * 9.2f }) }
        rest(5000)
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
        rest(5000)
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

    /** Un cable ne se decroche pas d'un geste a cote, et une ligne rangee par erreur se reprend. */
    @Test fun regrets() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { state.cables = 1; state.taxis = 1 }) }
        rest(4000)
        var spot = 0f to 0f
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val dp = v.resources.displayMetrics.density
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            val l = s.open(900, 901, BULLET + 1)!!; val c = l.tracks[0].at(l.tracks[0].length / 2); val m = at(c); fun off(d: Float) = at(c - V2(0f, d * dp / v.cam.scale))
            stroke(v, TOOL_TYPE_FINGER, listOf(m, off(20f))); assertEquals("a cote, le cable tient", 1, s.state.network.size)
            stroke(v, TOOL_TYPE_FINGER, listOf(m, off(70f))); assertEquals("tire franchement, il part", 0, s.state.network.size)
        }
        rest(700)
        ui(act) { a -> val v = a.game; spot = v.backSpot() ?: error("pas de fleche"); stroke(v, TOOL_TYPE_FINGER, listOf(spot)); assertEquals("repris", BULLET + 1, v.sim!!.state.network.single().id) }
    }

    /** La ligne en main ne prend pas la station qu'elle frole ; elle la prend si le doigt s'y arrete ou y lache. */
    @Test fun brushed() = scene { act ->
        var side = V2(0f, 0f); val f = P(0, TOOL_TYPE_FINGER, 0f, 0f)
        ui(act) { a -> a.game.start(three().apply { state.stations.removeAll { it.id == 902 } }) }
        rest(4000)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            side = V2(710f, 340f + v.reach() * .8f); s.state.stations += Station(904, Place.TRIANGLE, side.x, side.y, 0f)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(560f, 340f)), at(V2(860f, 340f))))
            val l = s.state.network.single(); assertEquals("frolee", listOf(900, 901), l.stops)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(V2(635f, 340f)), at(V2(710f, 340f) + (side - V2(710f, 340f)) * .15f))); assertEquals("lachee dessus", listOf(900, 904, 901), l.stops)
            s.close(l)
            at(V2(560f, 340f)).let { f.x = it.first; f.y = it.second }; send(v, ACTION_DOWN, listOf(f))
            for (i in 1..12) { at(V2(560f + 150f * i / 12, 340f)).let { f.x = it.first; f.y = it.second }; send(v, ACTION_MOVE, listOf(f)) }
            assertTrue("pas encore", s.state.network.isEmpty())
        }
        rest(1200)
        ui(act) { a -> val v = a.game; send(v, ACTION_CANCEL, listOf(f)); assertEquals("arretee dessus", listOf(900, 904), v.sim!!.state.network.single().stops) }
    }

    /** Tiree a travers un batiment, la rue en fait le tour ; un rond-point ne se colle pas a un autre, et revient a sa place s'il est mal lache. */
    @Test fun roundTheShop() = scene { act ->
        var o = V2(0f, 0f)
        ui(act) { a ->
            val s = Sim("bordeaux", 5, road = true).apply { state.nextHouse = 1e9f; state.roadStock = 60; state.roundStock = 2; state.shops.clear(); state.houses.clear(); state.cars.clear() }
            val c = s.land.center; var h = -1
            search@ for (y in -4..4) for (x in -14..6) { val p = V2(c.x + x * 40f, c.y + y * 40f)
                if ((0..9).all { k -> (-3..3).all { l -> !s.land.water(p + V2(k * 40f, l * 40f), 30f) && !s.land.hill(p + V2(k * 40f, l * 40f)) } }) { h = Cell.of(p); break@search } }
            assertTrue("place trouvee", h >= 0); o = Cell.pos(h)
            s.state.shops += Shop(500, 0, Cell.of(o + V2(120f, 0f)), 0, 0f)
            a.game.start(Sim(s.state))
        }
        rest(2500)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val dp = v.resources.displayMetrics.density
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            val b = s.state.shops[0]; val mid = Cell.pos(Cell.of(b.body)); val from = Cell.of(mid + b.way * -80f)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(Cell.pos(from)), at(mid), at(b.pos)))
            assertTrue("contourne : ${s.state.roads.map { Cell.ends(it).let { (x, y) -> Cell.pos(x) - o to Cell.pos(y) - o } }}, refus ${s.events.filterIsInstance<Event.Refused>().map { it.why }}", s.net.length(from, b.cell) < 1e8f)
            assertTrue("jamais dessous", s.state.roads.none { k -> Cell.ends(k).toList().any(s::shut) })
            s.state.roads.toList().forEach { k -> Cell.ends(k).let { (x, y) -> s.dropRoad(x, y) } }; s.state.shops.clear()
            val t = Sim(s.state); a.game.start(t)
        }
        rest(1500)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val dp = v.resources.displayMetrics.density
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            for (i in 0..4) assertTrue(s.addRoad(Cell.of(o + V2(40f * i, 0f)), Cell.of(o + V2(40f * i + 40f, 0f))))
            for (i in 2..3) assertTrue(s.addRoad(Cell.of(o + V2(40f * i, 0f)), Cell.of(o + V2(40f * i, if (i == 2) -40f else 40f))))
            val p = Cell.of(o + V2(80f, 0f)); val q = Cell.of(o + V2(120f, 0f))
            assertTrue(s.addRound(p)); assertFalse("pas colle", s.addRound(q)); assertFalse(s.roomy(q))
            assertFalse("deja la", s.putBack(Gift.ROND, p)); s.state.rounds.remove(p); assertTrue("revient", s.putBack(Gift.ROND, p)); assertEquals(1, s.roundsFree())
        }
    }

    /** Une rue relie en passant les maisons qu'elle longe ; pincer pour agrandir ne laisse ni rue ni trou. */
    @Test fun alongTheHouses() = scene { act ->
        var o = V2(0f, 0f)
        ui(act) { a ->
            val s = Sim("bordeaux", 5, road = true).apply { state.nextHouse = 1e9f; state.roadStock = 60; state.bridges = 9; state.shops.clear(); state.houses.clear(); state.cars.clear() }
            val c = s.land.center; var h = -1
            search@ for (y in -4..4) for (x in -14..6) { val p = V2(c.x + x * 40f, c.y + y * 40f)
                if ((0..9).all { k -> (-2..2).all { l -> !s.land.water(p + V2(k * 40f, l * 40f), 30f) } }) { h = Cell.of(p); break@search } }
            assertTrue("place trouvee", h >= 0); o = Cell.pos(h)
            for (i in 0..2) s.state.houses += House(510 + i, 0, Cell.of(o + V2(80f + 80f * i, 40f)), 0f)
            a.game.start(Sim(s.state))
        }
        rest(2500)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!; val dp = v.resources.displayMetrics.density
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            stroke(v, TOOL_TYPE_FINGER, listOf(at(o), at(o + V2(40f, 16f)), at(o + V2(320f, 16f)), at(o + V2(320f, 0f))))
            assertEquals("maisons reliees", 3, s.state.houses.count { s.door(it.cell) != null }); assertTrue("la rue continue", s.net.length(s.state.houses[0].cell, Cell.of(o + V2(320f, 0f))) < 1e8f)
            val had = s.state.roads.toSet(); val z = P(1, TOOL_TYPE_FINGER, 0f, 0f)
            fun pinch(from: V2, to: V2, what: String) { val (x0, y0) = at(from); val (x1, y1) = at(to); val f = P(0, TOOL_TYPE_FINGER, x0, y0); send(v, ACTION_DOWN, listOf(f)); f.x = x1; f.y = y1; send(v, ACTION_MOVE, listOf(f))
                assertTrue("$what : le premier doigt agit, outil ${v.tool}, geste ${GameView::class.java.getDeclaredField("drag").apply { isAccessible = true }.get(v)}, echelle ${v.cam.scale}, rues ${s.state.roads.map { Cell.ends(it).let { (a, b) -> Cell.pos(a) - o to Cell.pos(b) - o } }}, refus ${s.events.filterIsInstance<Event.Refused>()}", s.state.roads.toSet() != had); z.x = x1 + 90 * dp; z.y = y1
                send(v, ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(f, z)); send(v, ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(f, z)); send(v, ACTION_UP, listOf(f)); assertEquals(what, had, s.state.roads.toSet()) }
            pinch(o + V2(120f, -16f), o + V2(120f, -42f), "rue"); 
            // Revenir sur ses pas detache aussi la maison reliee en passant.
            s.state.houses += House(520, 0, Cell.of(o + V2(120f, -80f)), 0f); stroke(v, TOOL_TYPE_FINGER, listOf(at(o + V2(0f, -120f)), at(o + V2(120f, -104f)), at(o + V2(200f, -120f)), at(o + V2(0f, -120f)))); assertEquals("tout defait", had, s.state.roads.toSet()); s.state.houses.removeAll { it.id == 520 }
            v.tool = 2; pinch(o + V2(180f, 0f), o + V2(182f, 0f), "gomme"); v.tool = 1
        }
    }

    /** Une motrice ou un wagon se prend pres d'une station comme en pleine voie, et se pose sur une autre ligne. */
    /** La gomme n'emporte que ce qu'elle longe : ni l'avenue qu'elle croise, ni les allees des maisons du bord. */
    @Test fun rubbed() = scene { act ->
        var o = V2(0f, 0f)
        ui(act) { a ->
            val s = Sim("bordeaux", 5, road = true).apply { state.nextHouse = 1e9f; state.roadStock = 60; state.bridges = 9; state.shops.clear(); state.houses.clear(); state.cars.clear() }
            val c = s.land.center; var h = -1
            search@ for (y in -4..4) for (x in -14..6) { val p = V2(c.x + x * 40f, c.y + y * 40f)
                if ((0..9).all { k -> (-3..3).all { l -> !s.land.water(p + V2(k * 40f, l * 40f), 30f) } }) { h = Cell.of(p); break@search } }
            assertTrue("place trouvee", h >= 0); o = Cell.pos(h)
            for (i in 0..1) s.state.houses += House(510 + i, 0, Cell.of(o + V2(80f + 160f * i, 40f)), 0f)
            a.game.start(Sim(s.state))
        }
        rest(2500)
        ui(act) { a ->
            val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; val s = v.sim!!
            fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
            fun cell(x: Int, y: Int): Int { return Cell.of(o + V2(x * 40f, y * 40f)) }
            fun key(x: Int, y: Int, z: Int, w: Int) = Cell.key(cell(x, y), cell(z, w))
            for (x in 0..7) assertTrue(s.addRoad(cell(x, 0), cell(x + 1, 0))); for (y in -2..1) assertTrue(s.addRoad(cell(4, y), cell(4, y + 1))); for (x in listOf(2, 6)) assertTrue(s.addRoad(cell(x, 0), cell(x, 1)))
            val avenue = (0..7).map { key(it, 0, it + 1, 0) }.toSet(); val lane = (-2..1).map { key(4, it, 4, it + 1) }.toSet(); val drives = setOf(key(2, 0, 2, 1), key(6, 0, 6, 1))
            stroke(v, TOOL_TYPE_STYLUS, listOf(at(o + V2(160f, -80f)), at(o + V2(160f, 80f))), BUTTON_STYLUS_PRIMARY)
            assertEquals("la ruelle seule s'efface, l'avenue reste", avenue + drives, s.state.roads.toSet()); assertTrue(s.state.roads.none { it in lane })
            stroke(v, TOOL_TYPE_STYLUS, listOf(at(o + V2(0f, 4f)), at(o + V2(320f, 4f))), BUTTON_STYLUS_PRIMARY)
            assertEquals("l'avenue part, les allees restent", drives, s.state.roads.toSet())
            // Un simple toucher a cote l'attrape ; le meme ecart en glissant, non.
            assertTrue(s.addRoad(cell(0, -2), cell(1, -2)) && s.addRoad(cell(1, -2), cell(2, -2))); v.tool = 2; val two = s.state.roads.toSet()
            stroke(v, TOOL_TYPE_FINGER, listOf(at(o + V2(0f, -102f)), at(o + V2(80f, -102f)))); assertEquals("glisser a cote n'efface rien", two, s.state.roads.toSet()); v.tool = 2
            stroke(v, TOOL_TYPE_FINGER, listOf(at(o + V2(20f, -102f)))); assertEquals("toucher a cote efface un troncon", two - key(0, -2, 1, -2), s.state.roads.toSet()); v.tool = 1
        }
    }

    @Test fun carry() = scene { act ->
        ui(act) { a -> a.game.start(three().apply { state.trams = 4; state.wagons = 2 }) }
        rest(5000)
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
        rest(5000)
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
        rest(4000)
        ui(act) { a -> val v = a.game; val p = hold!!; val (x, y) = dot(v, 0); repeat(10) { p.x += (x - p.x) * .4f; p.y += (y - p.y) * .4f; send(v, ACTION_MOVE, listOf(p)) }; send(v, ACTION_UP, listOf(p))
            assertFalse("pole retire", v.sim!!.station(902).hub); assertEquals(1, v.sim!!.hubsFree()) }
    }

    /** L'avion avance toujours dans le sens de son nez, au sol comme en l'air, et ne tourne pas d'un coup. */
    @Test fun planes() = scene { act ->
        ui(act) { a -> a.game.start(three(Station(903, Place.ETOILE, 1360f, 560f, 0f)).apply { state.airports = 3; state.planes = 2; state.stations.first { it.id == 902 }.let { state.stations -= it; state.stations += Station(902, Place.TRIANGLE, 900f, 760f, 0f) } }) }
        rest(5000)
        val bad = ArrayList<String>(); val last = HashMap<Int, Pair<V2, V2>>()
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 1; val s = v.sim!!; for (id in listOf(900, 902, 903)) assertTrue(s.addAirport(s.station(id))); assertEquals(2, s.state.fleet.count { flies(it.line) }) }
        val end = SystemClock.uptimeMillis() + 40_000; var flown = 0; var k = 0
        while (SystemClock.uptimeMillis() < end) { rest(16); if (++k == 900) ui(act) { a -> val s = a.game.sim!!; s.state.fleet.firstOrNull { flies(it.line) && !it.stopped }?.let { t -> s.divert(t, listOf(900, 902, 903).first { it !in s.line(t.line)!!.stops }.let(s::station)) } }
            ui(act) { a -> val v = a.game; val s = v.sim!!; for (t in s.state.fleet) if (flies(t.line)) { val p = v.cam.turn(v.plane(s, t).first); val w = v.turns[t.id] ?: continue; val d = V2(kotlin.math.cos(w), kotlin.math.sin(w)); if (!t.stopped) flown++; if (k < 90) continue
                last[t.id]?.let { (q, e) -> val m = p - q; if (m.len > .6f && (m.x * d.x + m.y * d.y) / m.len < .3f) bad += "recule ${"%.1f".format(m.len)} arret=${t.stopped} s=${t.s.toInt()}"
                    if (d.x * e.x + d.y * e.y < .5f && m.len > .6f) bad += "tourne d'un coup s=${t.s.toInt()}" }
                last[t.id] = p to d } } }
        assertTrue("vole $flown/$k", flown > k / 4); assertTrue(bad.size.toString() + bad.take(12), bad.size < 3)
    }

    /** Le ferry avance dans le sens de sa proue : il fait demi-tour a quai, pas en marche arriere au milieu de l'eau. */
    @Test fun ferries() = scene { act ->
        ui(act) { a -> a.game.start(Sim("budapest", 5).apply { state.ports = 3; state.nextStation = 1e9f }) }
        rest(5000)
        ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 2; val s = v.sim!!; val (p, q) = s.shores().first(); s.addPort(p); s.addPort(q) }
        val bad = ArrayList<String>(); var far = 0f; var back = 0f; var last: V2? = null; var k = 0; val end = SystemClock.uptimeMillis() + 120_000; var legs = 0; var from = -1
        while (SystemClock.uptimeMillis() < end && legs < 5) { rest(16); k++
            ui(act) { a -> val v = a.game; val s = v.sim!!; s.state.stations.forEach { it.overload = 0f }; val t = s.state.fleet.first { it.line == SEA }; if (t.from != from) { from = t.from; legs++ }
                val p = v.cam.turn(v.carAt(s, t, 0).first); val w = v.turns[t.id] ?: return@ui; val d = V2(kotlin.math.cos(w), kotlin.math.sin(w))
                last?.let { q -> val m = p - q; if (m.len > .2f && legs > 1 && !t.stopped) { far += m.len; if (m.x * d.x + m.y * d.y < 0f) { back += m.len; bad += "s=${t.s.toInt()}/${t.path?.length?.toInt()} de ${m.len.toInt()} arret=${t.stopped} k=$k" } } }
                last = p } }
        assertTrue("trajet $far $legs/$k", far > 200f); assertTrue("recule de ${back.toInt()} sur ${far.toInt()} ${bad.take(20)}", back < far * .02f)
    }

    /** Tourner le telephone en plein geste, carte deplacee et agrandie : la ville revient entiere, et rien ne reste en main. */
    @Test fun turned() = scene { act ->
        ui(act) { a -> a.game.start(three()) }
        rest(3000)
        var wide = false; ui(act) { wide = it.game.width > it.game.height }
        val ways = listOf(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        for (way in if (wide) ways.reversed() + ways[1] else ways + ways[0]) {
            ui(act) { a -> val v = a.game; v.covered = false; v.hidden = false; v.speed = 0; v.zoom = 2.2f; v.panX = 400f; v.panY = -250f; v.camera(v.sim!!, 0f)
                val p = P(0, TOOL_TYPE_FINGER, v.cam.sx(v.sim!!.station(900).pos), v.cam.sy(v.sim!!.station(900).pos)); send(v, ACTION_DOWN, listOf(p)); p.x += 120f; send(v, ACTION_MOVE, listOf(p)); a.requestedOrientation = way }
            rest(3500)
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
            rest(2500)
            ui(act) { a ->
                val v = a.game; v.covered = false; v.hidden = false; v.speed = 0
                val s = v.sim!!; val dp = v.resources.displayMetrics.density
                fun at(p: V2) = v.cam.sx(p) to v.cam.sy(p)
                val home = Cell.pos(h); val shop = Cell.pos(b)
                // La main qui montre la rue contourne le batiment, comme le fera la rue.
                val back = s.state.shops[0].let { Cell.of(it.body + (it.body - it.pos).unit() * 80f) }; val shown = v.stroll(s, back, b)
                assertTrue("la main contourne", shown.size > 3 && shown.none { s.shut(Cell.of(it)) } && shown.last().dist(shop) < 1f)
                stroke(v, TOOL_TYPE_FINGER, listOf(at(home), at(home + V2(120f, 0f)), at(home)))
                assertEquals("aller-retour : rien", 0, s.state.roads.size)
                stroke(v, TOOL_TYPE_FINGER, listOf(at(home), at(shop)))
                assertTrue("la route part de la maison", s.net.length(h, b) < 1e8f)
                // Une branche dans le vide fait un carrefour.
                val mid = Cell.pos(Cell.of(home + V2(80f, 0f)))
                val before = s.state.roads.size
                stroke(v, TOOL_TYPE_STYLUS, listOf(at(mid), at(mid + V2(0f, 80f))))
                val laid = s.state.roads.size
                assertTrue("carrefour : $before puis $laid rues, outil ${v.tool}, clock ${v.clock}, refus ${s.events.filterIsInstance<Event.Refused>()}, maisons ${s.state.houses.map { it.pos }}, mid $mid, rues ${s.state.roads.map { Cell.ends(it).let { (a, b) -> Cell.pos(a) to Cell.pos(b) } }}, betes ${s.manners?.javaClass?.simpleName}, pose ${v.cam.scale} ${v.cam.tilt} ${v.depth}", s.net.crossing(Cell.of(mid)))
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
            rest(1500)
        }
    }

    /** Attelage par glisser. */
    @Test fun train() {
        scene { act ->
            ui(act) { it.game.start(Sim("bordeaux", 5).apply { state.nextStation = 1e9f; state.bridges = 9; state.trams = 4; state.wagons = 2 }) }
            rest(2500)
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
            rest(2500)
        }
    }

    /** Le reglage du theme repeint tout de suite le jeu, debout comme couche. */
    @Test fun darkFollowsTheSetting() {
        scene { act ->
            val look = MainActivity::class.java.declaredMethods.first { it.name.startsWith("setLook") }.apply { isAccessible = true }
            for (k in listOf(2, 1, 2)) {
                ui(act) { look.invoke(it, k) }
                rest(700)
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

    private var live: MainActivity? = null
    /** Attend ce temps a l'horloge du jeu : une machine chargee dessine moins d'images, et la ville y vit plus lentement. */
    private fun rest(ms: Int) { val v = live?.game; val c0 = v?.clock ?: 0f; val t0 = System.currentTimeMillis(); Thread.sleep(ms.toLong())
        while (v != null && v.clock - c0 < ms * .0009f && System.currentTimeMillis() - t0 < ms * 7L) Thread.sleep(60) }

    /** Ecran ouvert, trouve sans attendre l'inactivite. Argument « couche » : la meme serie, telephone couche. */
    private fun open(): MainActivity {
        val i = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        var a: MainActivity? = null
        i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("couche") != null) {
            ui(a!!) { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            rest(2500)
            ui(a!!) { assertTrue("couche", it.game.width > it.game.height) }
        }
        // Argument « maquette » : les memes gestes, camera penchee.
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("maquette") != null) { ui(a!!) { it.game.leaning = true }; rest(500) }
        live = a; return a!!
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
            rest(2500)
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
            rest(9000)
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
        rest(2500)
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
        rest(3000)
        ui(act) { a -> assertEquals("retour au nord", 0f, a.game.yaw, 0f); assertEquals(Camera.TILT, a.game.pitch, 0f) }
    }
}
