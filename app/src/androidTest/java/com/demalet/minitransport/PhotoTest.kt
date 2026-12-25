package com.demalet.minitransport

import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.demalet.minitransport.core.*
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Photographie une partie avec l'appareil du jeu. Arguments : partie (json dans files/) et vues, separees par « ; » :
 * inclinaison, cap, zoom, decalage x, decalage y, puis heure, flou, focale, pose et pellicule, de 0 a 1.
 */
@RunWith(AndroidJUnit4::class)
class PhotoTest {
    init { still = true }
    @Test fun photos() {
        val arg = InstrumentationRegistry.getArguments(); val name = arg.getString("partie"); assumeTrue(name != null); val i = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java).use {
            var a: MainActivity? = null
            i.runOnMainSync { a = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().first() }
            val act = a!!; val dir = act.filesDir; dir.listFiles()?.filter { it.name.startsWith("photo_") }?.forEach { it.delete() }
            fun <T> ui(f: (GameView) -> T): T { val t = java.util.concurrent.FutureTask { f(act.game) }; act.runOnUiThread(t); return t.get(60, java.util.concurrent.TimeUnit.SECONDS) }
            fun last() = act.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf("_id"), "_display_name LIKE 'Mini Transport %' AND is_pending = 0", null, "_id DESC")!!.use { if (it.moveToNext()) it.getLong(0) else 0L }
            ui { it.start(Sim(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(dir, name!!).readText()))); it.solid(true); it.covered = false; it.hidden = false }
            for (n in 0..100) { Thread.sleep(1500); if (ui { it.depth >= 1f }) break }
            ui { it.covered = false; it.hidden = false; it.finder.open(it.sim!!) }
            val at = Finder::class.java.getDeclaredField("at").apply { isAccessible = true }; val shoot = Finder::class.java.getDeclaredMethod("shoot", Sim::class.java).apply { isAccessible = true }
            for ((n, view) in arg.getString("vues")!!.split(";").withIndex()) {
                val v = view.trim().split(",").map { it.toFloat() }
                ui { g -> g.pitch = v[0]; g.yaw = v[1]; g.zoom = v[2]; g.panX = v[3]; g.panY = v[4]; val f = at.get(g.finder) as FloatArray; for (k in 0..4) f[k] = v[5 + k] }
                Thread.sleep(4500); val had = last(); val t0 = System.currentTimeMillis(); ui { shoot.invoke(it.finder, it.sim) }
                for (k in 0..480) { Thread.sleep(500); if (last() != had) break; if (k % 20 == 19) Finder::class.java.getDeclaredField("run").apply { isAccessible = true }.get(act.game.finder)?.let { r -> android.util.Log.i("PHOTO", listOf("n", "asked", "got").joinToString { q -> r.javaClass.getDeclaredField(q).apply { isAccessible = true }.get(r).toString() }) } }
                val id = last(); assertTrue("photo $n", id != had); android.util.Log.i("PHOTO", "$n en ${System.currentTimeMillis() - t0} ms")
                act.contentResolver.openInputStream(android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))!!.use { s -> File(dir, "photo_$n.jpg").outputStream().use { s.copyTo(it) } }
            }
            ui { it.finder.close(); it.visibility = android.view.View.GONE }
        }
    }
}
