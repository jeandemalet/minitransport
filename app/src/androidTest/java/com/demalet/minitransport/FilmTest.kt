package com.demalet.minitransport

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.MotionEvent.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.demalet.minitransport.core.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Filme une animation image par image, horloge tenue a la main : l'emulateur, trop lent, n'en montre que des bribes.
 * Arguments : partie (json dans files/), script, cadre « x,y,cote » en coordonnees de la carte, pas (ms).
 * Script : « tool 3 », « down x y », « to x y images », « up », « wait images », « skip images » (sans filmer).
 */
@RunWith(AndroidJUnit4::class)
class FilmTest {
    init { still = true }

    @Test fun film() {
        val arg = InstrumentationRegistry.getArguments(); val name = arg.getString("partie"); assumeTrue(name != null)
        ActivityScenario.launch(MainActivity::class.java).use {
            var a: MainActivity? = null
            val i = InstrumentationRegistry.getInstrumentation()
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val dir = act.filesDir; dir.listFiles()?.filter { it.name.startsWith("film_") }?.forEach { it.delete() }
            i.runOnMainSync {
                act.game.start(Sim(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(dir, name!!).readText())))
            }
            Thread.sleep(4500)
            i.runOnMainSync { play(act.game, dir, arg.getString("script")!!.split(";"), arg.getString("cadre")!!.split(",").map { it.toFloat() }, (arg.getString("pas") ?: "33").toFloat()) }
            i.runOnMainSync { act.game.visibility = android.view.View.GONE }
        }
    }

    private fun play(v: GameView, dir: File, script: List<String>, box: List<Float>, step: Float) {
        v.covered = false; v.hidden = false
        val last = GameView::class.java.getDeclaredField("lastNs").apply { isAccessible = true }
        val side = 360; var n = 0; var fx = 0f; var fy = 0f; var held = false
        fun send(action: Int) { val t = SystemClock.uptimeMillis(); MotionEvent.obtain(t, t, action, fx, fy, 0).let { v.dispatchTouchEvent(it); it.recycle() } }
        val spare = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        fun frame(keep: Boolean) {
            last.setLong(v, System.nanoTime() - (step * 1e6f).toLong())
            val b = if (keep) Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888) else spare
            val o = V2(box[0], box[1]).let { v.cam.sx(it) to v.cam.sy(it) }; val z = side / (box[2] * v.cam.scale)
            Canvas(b).apply { translate(side / 2f, side / 2f); scale(z, z); translate(-o.first, -o.second); v.draw(this) }
            if (keep) File(dir, "film_%03d.png".format(n++)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
        fun aim(x: String, y: String) { val p = V2(x.toFloat(), y.toFloat()); fx = v.cam.sx(p); fy = v.cam.sy(p) }
        for (l in script.map { it.trim().split(" ") }) when (l[0]) {
            "tool" -> v.tool = l[1].toInt()
            "down" -> { aim(l[1], l[2]); held = true; send(ACTION_DOWN); frame(true) }
            "to" -> { val x0 = fx; val y0 = fy; aim(l[1], l[2]); val x1 = fx; val y1 = fy; val k = l[3].toInt(); for (i in 1..k) { fx = x0 + (x1 - x0) * i / k; fy = y0 + (y1 - y0) * i / k; send(ACTION_MOVE); frame(true) } }
            "up" -> { send(ACTION_UP); held = false; frame(true) }
            "wait" -> repeat(l[1].toInt()) { frame(true) }
            "skip" -> repeat(l[1].toInt()) { frame(false) }
        }
        if (held) send(ACTION_CANCEL)
    }
}
