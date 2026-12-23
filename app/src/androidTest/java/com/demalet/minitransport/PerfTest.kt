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
        ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(2500)
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val v = act.game; val main = Looper.getMainLooper().thread
            fun ui(f: () -> Unit) { val t = java.util.concurrent.FutureTask { f() }; act.runOnUiThread(t); t.get() }
            for (one in spec.split("_")) for (solid in listOf(false, true)) {
                val s = Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(act.filesDir, "perf/$one.json").readText())
                ui { MainActivity::class.java.getDeclaredMethod("play", GameState::class.java).apply { isAccessible = true }.invoke(act, s); v.covered = false; v.solid(solid) }
                val t0 = System.currentTimeMillis(); while (v.depth != (if (solid) 1f else 0f) && System.currentTimeMillis() - t0 < 70000) Thread.sleep(100)
                Thread.sleep(3000)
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
                android.util.Log.i("MiniPerf", "$one ${if (solid) "3D" else "plan"} images=$n soit ${"%.0f".format(n / ((System.nanoTime() - w0) / 1e9))}/s dessin=${"%.2f".format((cpu() - c0) / 1e6 / n)} ms memoire=${mem / n / 1024} Ko/image")
                android.util.Log.i("MiniPerf", "  dans : " + all.entries.sortedByDescending { it.value }.take(16).joinToString { "${it.key} ${it.value * 100 / busy.coerceAtLeast(1)}%" })
                android.util.Log.i("MiniPerf", "  sur : " + self.entries.sortedByDescending { it.value }.take(14).joinToString { "${it.key} ${it.value * 100 / busy.coerceAtLeast(1)}%" })
            }
            ui { v.visibility = android.view.View.GONE }
        }
    }
    /** Temps processeur du fil principal, en nanosecondes : il y a en tete de fichier ce que le systeme a compte. */
    private fun cpu() = File("/proc/self/task/${android.os.Process.myPid()}/schedstat").readText().substringBefore(' ').toLong()
}
