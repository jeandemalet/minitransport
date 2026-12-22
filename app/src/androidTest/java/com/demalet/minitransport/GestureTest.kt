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
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { it.game.start(Sim("brisemer", 5).apply { state.bridges = 9 }) }
            Thread.sleep(2500)
            sc.onActivity { a ->
                // L'image attend le son : le retard de la sortie audio est mesure, pas suppose.
                val late = (MainActivity::class.java.getDeclaredField("synth").apply { isAccessible = true }.get(a) as Synth).latency
                android.util.Log.i("MiniSon", "retard=$late")
                assertTrue("retard audio mesure : $late", late > 0f && late < .3f)
            }
            sc.onActivity { a ->
                val v = a.game
                v.covered = false; v.speed = 0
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
                two { a1.y -= 10f; a2.y -= 10f }
                assertTrue("deplacement", V2(v.cam.cx, v.cam.cy).dist(was) > 20f)
                assertEquals("aucun geste a deux doigts ne modifie le reseau", 3, l.stops.size)
            }
        }
    }

    /** Bus, metro et aeroport par les vrais gestes. */
    @Test fun otherModes() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { a ->
                val s = Sim("rocval", 5)
                s.state.stations += Station(900, Place.LOSANGE, 300f, 440f, 0f)
                s.state.stations += Station(901, Place.ETOILE, 1300f, 440f, 0f)
                s.state.busStock = 1; s.state.metros = 1; s.state.airports = 2; s.state.lines = 0; s.state.roadStock = 60; s.state.bridges = 9; s.state.nextStation = 1e9f
                a.game.start(s)
                // Toute la carte a l'ecran.
                s.state.time = Sim.DAY * 9; s.state.day = 9
            }
            Thread.sleep(9000)
            sc.onActivity { a ->
                val v = a.game
                v.covered = false; v.speed = 0
                val s = v.sim!!
                val dp = v.resources.displayMetrics.density
                fun at(id: Int) = s.station(id).let { v.cam.sx(it.pos) to v.cam.sy(it.pos) }
                @Suppress("UNCHECKED_CAST")
                fun chip(k: Gift?): Pair<Float, Float> {
                    val list = GameView::class.java.getDeclaredField("items").apply { isAccessible = true }.get(v) as List<Any>
                    fun f(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
                    val o = list.first { if (k == null) f(it, "kind") == null && f(it, "line") == TRAMS else f(it, "kind") == k }
                    return f(o, "x") as Float to f(o, "y") as Float
                }
                fun above(id: Int) = at(id).let { it.first to it.second + 30 * dp }

                // La route se trace case par case, revenir en arriere l'efface.
                val near = s.state.stations.filter { it.id < 900 }.minByOrNull { it.pos.dist(s.station(900).pos) }!!
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(Gift.ROUTE)))
                stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(near.id), at(900)))
                assertEquals("aller-retour : rien", 0, s.state.roads.size)
                stroke(v, TOOL_TYPE_STYLUS, listOf(at(900), at(near.id)))
                assertNotNull("la route relie les deux stations", s.road(900, near.id))
                val laid = s.state.roads.size
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(Gift.ROUTE)))
                val (i, j) = Cell.ends(s.state.roads[laid / 2]); val m = (Cell.pos(i) + Cell.pos(j)) * .5f
                stroke(v, TOOL_TYPE_FINGER, listOf(v.cam.sx(m) to v.cam.sy(m)))
                assertEquals("la gomme retire un troncon", laid - 1, s.state.roads.size)
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(Gift.ROUTE)))
                assertTrue(s.addRoad(i, j))

                stroke(v, TOOL_TYPE_FINGER, listOf(chip(Gift.BUS), above(900)))
                assertEquals("le bus se pose", 900, s.state.buses.single().home)
                val q = at(near.id)
                stroke(v, TOOL_TYPE_FINGER, listOf(q, q))
                assertEquals("toucher une station appelle le bus", near.id, s.state.buses.single().home)

                stroke(v, TOOL_TYPE_FINGER, listOf(chip(null)))
                stroke(v, TOOL_TYPE_FINGER, listOf(at(900), at(901)))
                assertEquals("le metro se trace", Mode.METRO, s.state.network.single().mode)
                assertEquals(0, s.bridgesUsed())

                stroke(v, TOOL_TYPE_FINGER, listOf(chip(Gift.AVION), above(900)))
                stroke(v, TOOL_TYPE_FINGER, listOf(chip(Gift.AVION), above(901)))
                assertNotNull("les deux aeroports ouvrent la liaison", s.line(AIR))
            }
            Thread.sleep(1500)
        }
    }

    /** Decrocher un wagon le rend a la reserve ; puis l'ecran de fin, photographie. */
    @Test fun wagonAndOver() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { it.game.start(Sim("brisemer", 5).apply { state.bridges = 9; state.wagons = 1; state.nextStation = 1e9f; state.delivered = 137 }) }
            Thread.sleep(2500)
            sc.onActivity { a ->
                val v = a.game
                v.covered = false; v.speed = 0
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
            sc.onActivity { a ->
                assertEquals(Phase.OVER, a.game.sim!!.state.phase)
                java.io.File(a.filesDir, "over.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
