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
        ActivityScenario.launch(MainActivity::class.java).use {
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
}
