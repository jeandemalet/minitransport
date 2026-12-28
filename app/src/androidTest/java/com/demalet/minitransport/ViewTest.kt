package com.demalet.minitransport

import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Planche de vues de la maquette, pour l'oeil. Argument « vues » : nom,rotation,inclinaison,zoom,x,y,heure separes par « _ » entre vues.
 * Argument « jour » : clair ou sombre. La partie est celle deja en cours sur l'appareil (files/view.json), arretee.
 */
@RunWith(AndroidJUnit4::class)
class ViewTest {
    @Test fun views() {
        val i = InstrumentationRegistry.getInstrumentation(); val args = InstrumentationRegistry.getArguments(); val spec = args.getString("vues") ?: return
        still = true
        quiet = true; ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(1500)
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val v = act.game
            fun ui(f: () -> Unit) { val t = java.util.concurrent.FutureTask { f() }; act.runOnUiThread(t); t.get() }
            ui { act.requestedOrientation = if (args.getString("couche") != null) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            Thread.sleep(2500)
            still = false
            // Comme un appui sur « jouer » : le menu se referme.
            ui {
                val g = Json { ignoreUnknownKeys = true }.decodeFromString<com.demalet.minitransport.core.GameState>(File(act.filesDir, "view.json").readText())
                MainActivity::class.java.getDeclaredMethod("play", com.demalet.minitransport.core.GameState::class.java).apply { isAccessible = true }.invoke(act, g); v.speed = 0; v.solid(true); v.diorama!!.stage.steady = true
            }
            val t0 = System.currentTimeMillis(); while (v.depth < 1f && System.currentTimeMillis() - t0 < 420000) Thread.sleep(200)
            android.util.Log.i("MiniVue", "pret en ${System.currentTimeMillis() - t0} ms, profondeur ${v.depth}")
            for (one in spec.split("_")) {
                val p = one.split(","); fun f(k: Int) = p[k].toFloat()
                ui { v.covered = false; v.yaw = f(1); v.pitch = f(2); v.zoom = f(3); v.panX = f(4); v.panY = f(5); if (f(4) > 300f) { v.panX -= v.sim!!.land.center.x; v.panY -= v.sim!!.land.center.y }; v.sim!!.state.run { time = (kotlin.math.floor(time / com.demalet.minitransport.core.Sim.DAY) + f(6)) * com.demalet.minitransport.core.Sim.DAY } }
                Thread.sleep(3200)
                val shot = i.uiAutomation.takeScreenshot(); File(act.filesDir, "v_${p[0]}.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            ui { v.visibility = android.view.View.GONE }
        }
    }

    /** Planche des pictogrammes et des insignes, en grand puis a la taille du compteur : files/signes.png. */
    @Test fun signs() {
        val b = Bitmap.createBitmap(1920, 1500, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); c.drawColor(0xFFF3EFE5.toInt()); val ink = 0xFF2B2B30.toInt()
        Sign.entries.forEachIndexed { i, s -> Picto.draw(c, s, 60f + i % 16 * 120f, 60f + i / 16 * 120f, 84f, ink) }
        com.demalet.minitransport.core.Feat.entries.forEachIndexed { i, f -> val x = 90f + i * 168f
            Picto.badge(c, f, x, 760f, 150f, 0xFFE3AC3B.toInt(), ink); Picto.badge(c, f, x, 930f, 90f, 0xFFD5D1C8.toInt(), ink); Picto.badge(c, f, x, 1060f, 51f, 0xFFD5D1C8.toInt(), ink); Picto.badge(c, f, x, 1160f, 51f, 0xFFE3AC3B.toInt(), ink) }
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "signes.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Toutes les parties posees dans files/atlas, l'une apres l'autre : une image du plan, puis une de la maquette si « maquette ». */
    @Test fun atlas() {
        val i = InstrumentationRegistry.getInstrumentation(); val args = InstrumentationRegistry.getArguments(); val only = args.getString("atlas") ?: return
        still = true
        quiet = true; ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(1500)
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val v = act.game; val dir = File(act.filesDir, "atlas")
            fun ui(f: () -> Unit) { val t = java.util.concurrent.FutureTask { f() }; act.runOnUiThread(t); t.get() }
            fun shot(n: String) { var s: Bitmap? = null; var k = 0; while (s == null && k++ < 8) { s = i.uiAutomation.takeScreenshot(); if (s == null) Thread.sleep(700) }; if (s != null) File(dir, "$n.jpg").outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
            if (args.getString("couche") != null) ui { act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            Thread.sleep(2500); still = false
            for (f in dir.listFiles()!!.filter { it.name.endsWith(".json") && Regex(only).containsMatchIn(it.name) }.sortedBy { it.name }) {
                val n = f.name.removeSuffix(".json")
                ui {
                    val g = Json { ignoreUnknownKeys = true }.decodeFromString<com.demalet.minitransport.core.GameState>(f.readText())
                    MainActivity::class.java.getDeclaredMethod("play", com.demalet.minitransport.core.GameState::class.java).apply { isAccessible = true }.invoke(act, g); v.solid(false); v.speed = 1
                }
                Thread.sleep(if (args.getString("maquette") == null) 3500 else 1200); shot("p_$n")
                if (args.getString("maquette") == null) continue
                ui { v.solid(true); v.diorama!!.stage.steady = true; v.speed = 0 }
                val t0 = System.currentTimeMillis(); while (v.depth < 1f && System.currentTimeMillis() - t0 < 90000) Thread.sleep(200)
                val n0 = v.diorama!!.stage.painted; val t1 = System.currentTimeMillis(); while (v.diorama!!.stage.painted < n0 + 12 && System.currentTimeMillis() - t1 < 40000) Thread.sleep(200)
                ui { v.speed = 1 }; Thread.sleep(1500); shot("m_$n"); android.util.Log.i("MiniVue", "$n en ${System.currentTimeMillis() - t0} ms")
            }
            ui { v.visibility = android.view.View.GONE }
        }
    }
}
