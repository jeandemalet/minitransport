package com.demalet.minitransport

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.demalet.minitransport.core.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/**
 * Une main qui fait n'importe quoi sur la vraie vue, en pleine partie : doigt, stylet, gomme, deux doigts, gestes coupes.
 * Arguments : partie (fichiers json dans files/, separes par des virgules), gestes (par partie), maquette (camera penchee), graine.
 */
@RunWith(AndroidJUnit4::class)
class ChaosTest {
    init { still = true }
    private class P(val id: Int, val tool: Int, var x: Float, var y: Float)
    private fun send(v: GameView, action: Int, ps: List<P>, button: Int = 0) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, ps.size, ps.map { p -> PointerProperties().apply { id = p.id; toolType = p.tool } }.toTypedArray(), ps.map { p -> PointerCoords().apply { x = p.x; y = p.y; pressure = 1f; size = 1f } }.toTypedArray(), 0, button, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        v.dispatchTouchEvent(e); e.recycle()
    }
    private val said = ArrayDeque<String>()
    private fun say(t: String) { said += t; if (said.size > 14) said.removeFirst() }

    @Test fun chaos() {
        val arg = InstrumentationRegistry.getArguments(); val names = arg.getString("partie")?.split(","); assumeTrue(names != null); val i = InstrumentationRegistry.getInstrumentation()
        val count = arg.getString("gestes")?.toInt() ?: 600; val seed = arg.getString("graine")?.toLong() ?: 1L; val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        ActivityScenario.launch(MainActivity::class.java).use {
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val dir = act.filesDir
            fun <T> ui(f: (GameView) -> T): T { val t = java.util.concurrent.FutureTask { f(act.game) }; act.runOnUiThread(t)
                return try { t.get(60, java.util.concurrent.TimeUnit.SECONDS) } catch (e: java.util.concurrent.ExecutionException) { said.forEach { android.util.Log.e("CHAOS", it) }; android.util.Log.e("CHAOS", "echec", e.cause); throw e.cause!! } }
            for ((n, name) in names!!.withIndex()) {
                val text = File(dir, name).readText(); val r = Random(seed * 31 + n)
                fun fresh(v: GameView) { v.start(Sim(json.decodeFromString<GameState>(text))); v.covered = false; v.hidden = false; v.speed = 2; v.leaning = arg.getString("maquette") != null }
                ui { fresh(it) }; Thread.sleep(2500)
                for (k in 0 until count) {
                    ui { v -> turn(v, r, ::fresh) }
                    if (k % 6 == 5) Thread.sleep(40)
                    if (k % 200 == 199) { ui { v -> val s = v.sim!!; val back = Sim(json.decodeFromString<GameState>(json.encodeToString(GameState.serializer(), s.state))); assertEquals(s.state.delivered, back.state.delivered)
                        assertTrue("camera", v.cam.cx.isFinite() && v.cam.cy.isFinite() && v.cam.scale.isFinite() && v.cam.scale > 0f) }; android.util.Log.i("CHAOS", "$name $k") }
                }
            }
            ui { it.visibility = android.view.View.GONE }
        }
    }

    private fun turn(v: GameView, r: Random, fresh: (GameView) -> Unit) {
        val s = v.sim!!; val st = s.state; v.covered = false; v.hidden = false
        if (st.phase == Phase.OVER) { fresh(v); return }
        if (st.phase == Phase.CHOICE) { s.choose(st.gifts.random(r)); return }
        if (r.nextInt(60) == 0) { v.zoom = 1f; v.panX = 0f; v.panY = 0f; v.unzoom() }
        val w = v.width.toFloat(); val h = v.height.toFloat()
        fun spot(): Pair<Float, Float> {
            val p: V2? = when (r.nextInt(9)) {
                0, 1 -> st.stations.randomOrNull(r)?.pos; 2 -> st.houses.randomOrNull(r)?.pos; 3 -> st.shops.randomOrNull(r)?.body
                4 -> st.network.randomOrNull(r)?.let { l -> s.handle(l, r.nextBoolean()) }
                5 -> st.network.filter { it.segments > 0 }.randomOrNull(r)?.let { l -> val x = r.nextInt(l.segments); (s.station(l.stops[x]).pos + s.station(l.stops[(x + 1) % l.stops.size]).pos) * .5f }
                6 -> s.net.nodes.randomOrNull(r)?.let { Cell.pos(it) }; 7 -> st.piers.randomOrNull(r)?.pos
                else -> null }
            if (p != null) return v.cam.sx(p) to v.cam.sy(p)
            if (r.nextInt(3) > 0) v.items.randomOrNull(r)?.let { return it.x to it.y }
            return r.nextFloat() * w to r.nextFloat() * h
        }
        fun ok(p: Pair<Float, Float>) = p.first.isFinite() && p.second.isFinite() && kotlin.math.hypot(p.first - v.button(4), p.second - 40 * v.dp) > 24 * v.dp
        val path = List(1 + r.nextInt(5)) { spot() }.filter(::ok); if (path.isEmpty()) return
        say("${path.map { (x, y) -> "${x.toInt()},${y.toInt()}" }} drag=${v.drag} zoom=${v.zoom}")
        val tool = if (r.nextInt(3) == 0) TOOL_TYPE_STYLUS else TOOL_TYPE_FINGER; val button = if (tool == TOOL_TYPE_STYLUS && r.nextInt(4) == 0) BUTTON_STYLUS_PRIMARY else 0
        val p = P(0, tool, path[0].first, path[0].second)
        send(v, ACTION_DOWN, listOf(p), button)
        for (q in path.drop(1)) { val x0 = p.x; val y0 = p.y; for (i in 1..7) { p.x = x0 + (q.first - x0) * i / 7; p.y = y0 + (q.second - y0) * i / 7; send(v, ACTION_MOVE, listOf(p), button); if (r.nextInt(9) == 0) s.step(1 / 30f) } }
        when (r.nextInt(12)) {
            0 -> send(v, ACTION_CANCEL, listOf(p))
            1 -> { val z = P(1, TOOL_TYPE_FINGER, r.nextFloat() * w, r.nextFloat() * h); send(v, ACTION_POINTER_DOWN or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(p, z))
                for (i in 1..8) { p.x += r.nextFloat() * 60 - 30; p.y += r.nextFloat() * 60 - 30; z.x += r.nextFloat() * 60 - 30; z.y += r.nextFloat() * 60 - 30; send(v, ACTION_MOVE, listOf(p, z)) }
                send(v, ACTION_POINTER_UP or (1 shl ACTION_POINTER_INDEX_SHIFT), listOf(p, z)); send(v, ACTION_UP, listOf(p)) }
            2 -> Unit // Le doigt reste pose : le geste suivant arrive par-dessus.
            else -> { send(v, ACTION_UP, listOf(p)); assertNull("geste fini", v.drag) }
        }
    }
}
