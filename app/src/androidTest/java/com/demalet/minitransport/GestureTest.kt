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
}
