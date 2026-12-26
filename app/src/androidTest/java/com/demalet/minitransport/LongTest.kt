package com.demalet.minitransport

import android.os.Debug
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.demalet.minitransport.core.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Une longue soiree : ville apres ville dans le meme processus, plan puis maquette et retour, la memoire relevee a chaque fois.
 * Arguments : partie (fichiers json dans files/, separes par des virgules), tours.
 */
@RunWith(AndroidJUnit4::class)
class LongTest {
    init { still = true }
    @Test fun evening() {
        val arg = InstrumentationRegistry.getArguments(); val names = arg.getString("partie")?.split(","); assumeTrue(names != null); val i = InstrumentationRegistry.getInstrumentation()
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }; val tours = arg.getString("tours")?.toInt() ?: 5
        ActivityScenario.launch(MainActivity::class.java).use {
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val used = ArrayList<Int>()
            fun <T> ui(f: (GameView) -> T): T { val t = java.util.concurrent.FutureTask { f(act.game) }; act.runOnUiThread(t); return t.get(60, java.util.concurrent.TimeUnit.SECONDS) }
            for (n in 0 until tours * names!!.size) {
                val name = names[n % names.size]; val t0 = System.currentTimeMillis()
                ui { it.start(Sim(json.decodeFromString<GameState>(File(act.filesDir, name).readText()))); it.covered = false; it.hidden = false; it.speed = 2; it.solid(true) }
                for (k in 0..300) { Thread.sleep(500); if (ui { it.depth >= 1f }) break }
                val t1 = System.currentTimeMillis(); Thread.sleep(3000); ui { it.solid(false) }; Thread.sleep(2000)
                Runtime.getRuntime().gc(); Thread.sleep(600); val m = Debug.MemoryInfo().also(Debug::getMemoryInfo); used += m.totalPss / 1024
                android.util.Log.i("LONG", "$n $name maquette en ${t1 - t0} ms, ${m.totalPss / 1024} Mo dont natif ${m.nativePss / 1024}, java ${m.dalvikPss / 1024}, graphique ${m.getMemoryStat("summary.graphics").toInt() / 1024}")
            }
            // Le premier tour remplit les reserves ; ensuite, plus rien ne doit s'accumuler.
            val first = used.subList(names.size, 2 * names.size).average(); val last = used.takeLast(names.size).average(); assertTrue("memoire $first puis $last Mo", last < first * 1.15f + 20)
            ui { it.visibility = android.view.View.GONE }
        }
    }
}
