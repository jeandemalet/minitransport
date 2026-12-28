package com.demalet.minitransport

import android.os.Debug
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.demalet.minitransport.core.GameState
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Cout d'une image pour chaque partie de files/perf : temps du fil principal, memoire allouee, methodes les plus vues. Ne fait rien sans l'argument « mesure ». */
@RunWith(AndroidJUnit4::class)
class PerfTest {
    @Test fun frames() {
        val i = InstrumentationRegistry.getInstrumentation(); val args = InstrumentationRegistry.getArguments(); val spec = args.getString("mesure") ?: return
        quiet = true; ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(2500)
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val v = act.game; val main = Looper.getMainLooper().thread
            fun ui(f: () -> Unit) { val t = java.util.concurrent.FutureTask { f() }; act.runOnUiThread(t); t.get() }
            for (one in spec.split("_")) for (look in 0..2) { val solid = look > 0
                val s = Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(act.filesDir, "perf/$one.json").readText())
                ui { MainActivity::class.java.getDeclaredMethod("play", GameState::class.java).apply { isAccessible = true }.invoke(act, s); v.covered = false; v.solid(solid) }
                val t0 = System.currentTimeMillis(); while (v.depth != (if (solid) 1f else 0f) && System.currentTimeMillis() - t0 < 70000) Thread.sleep(100)
                Thread.sleep(3000); if (look == 2) { ui { v.ride.next(v.sim!!, true) }; Thread.sleep(5000) }
                // Le fil principal, vu de cote toutes les deux millisecondes.
                var n0 = 0; ui { n0 = v.drawn }; val m0 = Debug.getRuntimeStat("art.gc.bytes-allocated").toLong(); val c0 = cpu(); val w0 = System.nanoTime()
                val self = HashMap<String, Int>(); val all = HashMap<String, Int>(); var busy = 0
                while (System.nanoTime() - w0 < 6_000_000_000L) {
                    val tr = main.stackTrace; if (tr.any { it.methodName == "onDraw" && it.className.endsWith("GameView") }) { busy++
                        val mine = tr.filter { "demalet" in it.className }; mine.firstOrNull()?.let { self.merge("${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}", 1, Int::plus) }
                        for (m in mine.map { "${it.className.substringAfterLast('.')}.${it.methodName}" }.toSet()) all.merge(m, 1, Int::plus) }
                    Thread.sleep(2)
                }
                var n1 = 0; ui { n1 = v.drawn }; val n = (n1 - n0).coerceAtLeast(1); val mem = Debug.getRuntimeStat("art.gc.bytes-allocated").toLong() - m0
                android.util.Log.i("MiniPerf", "$one ${listOf("plan", "3D", "a bord")[look]} images=$n soit ${"%.0f".format(n / ((System.nanoTime() - w0) / 1e9))}/s dessin=${"%.2f".format((cpu() - c0) / 1e6 / n)} ms memoire=${mem / n / 1024} Ko/image")
                android.util.Log.i("MiniPerf", "  dans : " + all.entries.sortedByDescending { it.value }.take(16).joinToString { "${it.key} ${it.value * 100 / busy.coerceAtLeast(1)}%" })
                android.util.Log.i("MiniPerf", "  sur : " + self.entries.sortedByDescending { it.value }.take(14).joinToString { "${it.key} ${it.value * 100 / busy.coerceAtLeast(1)}%" })
            }
            ui { v.visibility = android.view.View.GONE }
        }
    }
    /** Ce que coute au fil principal chaque carreau de rue trace en 3D, en plus de l'image ordinaire. Argument « trace ». */
    @Test fun tracing() {
        val i = InstrumentationRegistry.getInstrumentation(); val spec = InstrumentationRegistry.getArguments().getString("trace") ?: return
        quiet = true; ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(2500)
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val v = act.game; val main = Looper.getMainLooper().thread
            fun <T> ui(f: () -> T): T { val t = java.util.concurrent.FutureTask { f() }; act.runOnUiThread(t); return t.get() }
            for (one in spec.split("_")) {
                val s = Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(act.filesDir, "perf/$one.json").readText()); s.roadStock = 900
                ui { MainActivity::class.java.getDeclaredMethod("play", GameState::class.java).apply { isAccessible = true }.invoke(act, s); v.covered = false; v.speed = 0; v.solid(true) }
                val t0 = System.currentTimeMillis(); while (v.depth != 1f && System.currentTimeMillis() - t0 < 70000) Thread.sleep(100)
                Thread.sleep(4000)
                fun span(f: () -> Unit): Float { ui(f); val n0 = ui { v.drawn }; val c0 = ui { android.os.SystemClock.currentThreadTimeMillis() }; Thread.sleep(400); val c = ui { android.os.SystemClock.currentThreadTimeMillis() } - c0; return c.toFloat() / (ui { v.drawn } - n0).coerceAtLeast(1) * 1f + c * 0f }
                fun total(f: () -> Unit): Long { val c0 = ui { android.os.SystemClock.currentThreadTimeMillis() }; ui(f); Thread.sleep(400); return ui { android.os.SystemClock.currentThreadTimeMillis() } - c0 }
                val idle = List(8) { total {} }.sorted()[4]; val image = span {}
                val sim = v.sim!!; val all = HashMap<String, Int>(); var seen = 0; val stop = java.util.concurrent.atomic.AtomicBoolean(false)
                val spy = Thread { while (!stop.get()) { val tr = main.stackTrace; if (tr.any { it.methodName == "town" || it.methodName == "ways" || it.methodName == "begin" }) { seen++; for (m in tr.filter { "demalet" in it.className }.map { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }.toSet()) all.merge(m, 1, Int::plus) }; Thread.sleep(1) } }.apply { start() }
                val cost = ArrayList<Long>(); var from = 12 * 64 + 6
                ui { v.drag = GameView.Drag.Road(arrayListOf(from), com.demalet.minitransport.core.Cell.pos(from)) }
                for (k in 0 until 200) { if (cost.size >= 16) break; val c = from + k; var ok = false; val t = total { ok = sim.addRoad(c, c + 1) }; if (ok) cost += t - idle }
                stop.set(true); spy.join(); ui { v.drag = null }
                android.util.Log.i("MiniPerf", "$one TRACE par carreau : ${cost.sorted()} ms en plus, repos $idle ms pour 0,4 s, image ${"%.1f".format(image)} ms")
                android.util.Log.i("MiniPerf", "  dans : " + all.entries.sortedByDescending { it.value }.take(22).joinToString { "${it.key} ${it.value * 100 / seen.coerceAtLeast(1)}%" })
            }
            ui { v.visibility = android.view.View.GONE }
        }
    }
    /** Memoire et temps de chaque fonction de dessin, prise a part : toutes celles qui recoivent (Canvas, Sim) ou (Sim, Float). Argument « sonde ». */
    @Test fun probe() {
        val i = InstrumentationRegistry.getInstrumentation(); val spec = InstrumentationRegistry.getArguments().getString("sonde") ?: return
        quiet = true; ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(2500)
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val v = act.game
            fun <T> ui(f: () -> T): T { val t = java.util.concurrent.FutureTask { f() }; act.runOnUiThread(t); return t.get() }
            for (one in spec.split("_")) for (solid in listOf(false, true)) {
                val s = Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(act.filesDir, "perf/$one.json").readText())
                ui { MainActivity::class.java.getDeclaredMethod("play", GameState::class.java).apply { isAccessible = true }.invoke(act, s); v.covered = false; v.solid(solid) }
                val t0 = System.currentTimeMillis(); while (v.depth != (if (solid) 1f else 0f) && System.currentTimeMillis() - t0 < 70000) Thread.sleep(100)
                Thread.sleep(2500)
                fun field(o: Any, n: String) = o.javaClass.declaredFields.firstOrNull { it.name == n }?.apply { isAccessible = true }?.get(o)
                val all = listOf<Any>(v) + listOf("habits", "blush", "beacon", "atelier", "queues", "diorama").mapNotNull { field(v, it) }
                val out = ArrayList<Triple<String, Float, Float>>()
                for (o in all) for (m in o.javaClass.declaredMethods) {
                    val q = m.parameterTypes.toList(); val c = android.graphics.Canvas::class.java; val z = com.demalet.minitransport.core.Sim::class.java; val f = Float::class.javaPrimitiveType!!
                    if (q !in listOf(listOf(c, z), listOf(c, z, f), listOf(z, f), listOf(z)) || java.lang.reflect.Modifier.isStatic(m.modifiers) || m.name.substringBefore('$') in setOf("start", "swap", "play", "showcase", "film", "scene", "finish", "react", "prepare")) continue
                    m.isAccessible = true
                    ui { val pic = android.graphics.Picture(); val k = pic.beginRecording(v.width, v.height); val sim = v.sim!!; val arg: Array<Any?> = q.map { t -> when (t) { c -> k; z -> sim; else -> .016f } }.toTypedArray()
                        runCatching { repeat(20) { m.invoke(o, *arg) }; val m0 = Debug.getRuntimeStat("art.gc.bytes-allocated").toLong(); val w0 = System.nanoTime(); repeat(60) { m.invoke(o, *arg) }
                            out += Triple("${o.javaClass.simpleName}.${m.name.substringBefore('$')}", (Debug.getRuntimeStat("art.gc.bytes-allocated").toLong() - m0) / 60f / 1024, (System.nanoTime() - w0) / 60e6f) }; pic.endRecording() }
                }
                android.util.Log.i("MiniPerf", "$one ${if (solid) "3D" else "plan"} : " + out.filter { it.second > 1.5f || it.third > .4f }.sortedByDescending { it.second }.take(34).joinToString { "${it.first} ${"%.1f".format(it.second)} Ko ${"%.2f".format(it.third)} ms" })
            }
            ui { v.visibility = android.view.View.GONE }
        }
    }
    /** Temps processeur du fil principal, en nanosecondes : il y a en tete de fichier ce que le systeme a compte. */
    private fun cpu() = File("/proc/self/task/${android.os.Process.myPid()}/schedstat").readText().substringBefore(' ').toLong()
}
