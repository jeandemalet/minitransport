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
 * Photographie des parties, separees par « , », avec l'appareil du jeu. Arguments : partie (json dans files/) et vues, separees par « ; » :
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
            val at = Finder::class.java.getDeclaredField("at").apply { isAccessible = true }; val shoot = Finder::class.java.getDeclaredMethod("shoot", Sim::class.java).apply { isAccessible = true }
            for (file in name!!.split(",")) { val tag = file.removeSuffix(".json").removePrefix("partie_")
            ui { it.finder.close(); it.start(Sim(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(File(dir, file).readText().replace("\"free\":false,", "").replaceFirst("{", "{\"free\":true,")))); it.covered = false; it.hidden = false }
            for (n in 0..900) { Thread.sleep(700); if (ui { it.covered = false; it.hidden = false; if (!it.solid) it.solid(true); it.depth >= 1f }) break }
            ui { it.covered = false; it.hidden = false; it.finder.open(it.sim!!) }
            // A bord : quelques vehicules de suite, captures avec le tableau de bord.
            val rides = arg.getString("bord")?.toInt() ?: 0
            val panel = Class.forName("com.demalet.minitransport.Panel"); val none = panel.enumConstants!!.first { it.toString() == "NONE" }
            if (rides > 0) { ui { it.finder.close(); it.speed = 1; MainActivity::class.java.getDeclaredMethod("show", panel).apply { isAccessible = true }.invoke(act, none) }; Thread.sleep(1800)
                for (n in 0 until rides) { ui { it.ride.next(it.sim!!, true) }; for (m in 0..1) { Thread.sleep(if (m == 0) 4200 else 2600); var shot: android.graphics.Bitmap? = null; for (t in 0..5) { shot = i.uiAutomation.takeScreenshot(); if (shot != null) break; Thread.sleep(200) }
                    shot?.let { b -> File(dir, "photo_${tag}_b$n$m.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) } }; ui { g -> android.util.Log.i("PHOTO", "$tag bord $n zoom ${g.zoom} hauteur ${g.cam.tilt} sorte ${g.craft.size}") } } }
                ui { it.ride.leave() }; Thread.sleep(1800); ui { g -> android.util.Log.i("PHOTO", "$tag retour zoom ${g.zoom} cap ${g.yaw} inclinaison ${g.pitch} pan ${g.panX} ${g.panY}") }; continue }
            // Bouts d'autoroute, vus de derriere et de pres : « bouts » donne l'agrandissement.
            val near = arg.getString("bouts")?.toFloat() ?: 0f
            // Un lieu de la carte, vu des quatre cotes : « lieu » donne x, y et l'agrandissement.
            val place = arg.getString("lieu")?.split(",")?.map { it.toFloat() }?.takeIf { it.size == 3 }
            val views = if (place != null) ui { g -> val o = g.sim!!.land.center; (0..3).map { listOf(.9f, .3f + it * 1.571f, place[2], place[0] - o.x, place[1] - o.y, .45f, 0f, .7f, 0f, 0f) } } else if (near > 0f) ui { g -> val s = g.sim!!; s.state.highways.take(2).flatMap { k -> val (c, d) = Cell.ends(k); val t = s.net.fly(c, d); listOf(0f, t.length).map { m -> val e = t.at(m); val f = t.dir(m) * (if (m == 0f) 1f else -1f)
                val turn = kotlin.math.atan2(f.y, f.x) + Math.PI.toFloat() / 2 + if (g.cam.upright) Math.PI.toFloat() / 2 else 0f; listOf(.95f, turn, near, e.x + f.x * 30f - s.land.center.x, e.y + f.y * 30f - s.land.center.y, .45f, 0f, .7f, 0f, 0f) } } }
                else arg.getString("vues")!!.split(";").map { view -> view.trim().split(",").map { it.toFloat() } }
            for ((n, v) in views.withIndex()) {
                ui { g -> g.pitch = v[0]; g.yaw = v[1]; g.zoom = v[2]; g.panX = v[3]; g.panY = v[4]; val f = at.get(g.finder) as FloatArray; for (k in 0..4) f[k] = v[5 + k]; if (v.size > 10) f[5] = v[10] }
                Thread.sleep(3000); val had = last(); val t0 = System.currentTimeMillis(); ui { shoot.invoke(it.finder, it.sim) }
                for (k in 0..480) { Thread.sleep(500); if (last() != had) break; if (k % 20 == 19) Finder::class.java.getDeclaredField("run").apply { isAccessible = true }.get(act.game.finder)?.let { r -> android.util.Log.i("PHOTO", listOf("n", "asked", "got").joinToString { q -> r.javaClass.getDeclaredField(q).apply { isAccessible = true }.get(r).toString() }) } }
                val id = last(); assertTrue("photo $tag $n", id != had); android.util.Log.i("PHOTO", "$tag $n en ${System.currentTimeMillis() - t0} ms")
                act.contentResolver.openInputStream(android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))!!.use { s -> File(dir, "photo_${tag}_$n.jpg").outputStream().use { s.copyTo(it) } }
            }
            }
            ui { it.finder.close(); it.visibility = android.view.View.GONE }
        }
    }
}
