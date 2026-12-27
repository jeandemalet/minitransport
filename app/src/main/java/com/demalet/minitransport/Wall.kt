package com.demalet.minitransport

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.View.MeasureSpec
import com.demalet.minitransport.core.*
import kotlin.math.*

/**
 * Fond d'ecran anime : la derniere ville jouee vit derriere les icones, sans score, sans alarme et sans son.
 * Le plan seul, a trente images par seconde quand on le voit, aucune sinon. Le reseau est relu a chaque retour sur l'ecran d'accueil.
 */
class Wall : WallpaperService() {
    override fun onCreateEngine(): Engine = Town()

    inner class Town : Engine(), Choreographer.FrameCallback {
        private val store by lazy { Store(this@Wall) }
        private var view: GameView? = null; private var shown: Any? = null
        private var on = false; private var lastNs = 0L; private var w = 0; private var h = 0
        private var at = .5f; private var goal = .5f; private var came = 0f

        override fun onCreate(holder: SurfaceHolder) { super.onCreate(holder); setTouchEventsEnabled(false); setOffsetNotificationsEnabled(true) }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { super.onSurfaceChanged(holder, format, width, height); w = width; h = height; view = null; wash(); if (on) begin() }
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) { super.onSurfaceRedrawNeeded(holder); if (view == null) wash() else frame() }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { halt(); w = 0; super.onSurfaceDestroyed(holder) }
        override fun onVisibilityChanged(visible: Boolean) { if (visible) begin() else halt() }
        override fun onDestroy() { halt(); view = null; super.onDestroy() }
        override fun onOffsetsChanged(x: Float, y: Float, xs: Float, ys: Float, px: Int, py: Int) { goal = if (xs > 0f) x.coerceIn(0f, 1f) else .5f }
        /** Un toucher dans le vide de l'ecran d'accueil : la station la plus proche repond. */
        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, result: Boolean): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) view?.let { v -> v.sim?.let { s -> v.greet(s, v.cam.world(x.toFloat(), y.toFloat())) } }
            return super.onCommand(action, x, y, z, extras, result)
        }
        override fun onComputeColors(): WallpaperColors { val c = place().colors; val d = dusk()
            return WallpaperColors(Color.valueOf(if (d) c.groundNight else c.groundDay), Color.valueOf(if (d) c.waterNight else c.waterDay), Color.valueOf(LINE_COLORS[0]), if (d) WallpaperColors.HINT_SUPPORTS_DARK_THEME else WallpaperColors.HINT_SUPPORTS_DARK_TEXT) }

        private fun place() = view?.sim?.city ?: city(store.last(store.game) ?: "paris")
        /** L'aplat de la ville, le temps que la partie se relise. */
        private fun wash() { val c = place().colors; val k = runCatching { surfaceHolder.lockHardwareCanvas() }.getOrNull() ?: return; k.drawColor((if (dusk()) c.groundNight else c.groundDay) or (255 shl 24)); runCatching { surfaceHolder.unlockCanvasAndPost(k) } }
        private fun dusk() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        /** La partie en cours dans le dernier jeu ouvert, sinon son record, sinon la petite ville de l'accueil. */
        private fun town(): Pair<Any, () -> Sim> {
            val g = store.game; val id = store.last(g) ?: CITIES.first().id
            val hard = store.hard(g, id); val kept = store.load(g, id, hard) ?: store.loadFree(id, g) ?: store.top(g, id, hard)
            val plain = { when (g) { Game.RAIL -> postcard(id, 7L); Game.ROAD -> suburb(id, 7L) } }
            if (kept == null || kept.stations.size < 3 && kept.houses.isEmpty()) return "$g $id" to plain
            return "$g $id ${kept.seed} ${kept.time}" to { runCatching { Sim(kept).also { it.state.phase = Phase.PLAY; it.state.fatal = -1 } }.getOrElse { plain() } }
        }
        private var stamped = ""
        private fun open() {
            if (w == 0 || h == 0) return
            // Rien d'ecrit depuis la derniere fois : la partie ne se relit pas.
            val g = store.game; val id = store.last(g) ?: CITIES.first().id; val now = store.stamp(g, id, store.hard(g, id)); val old = view
            if (old != null && now == stamped) { if (old.dark != dusk()) { old.dark = dusk(); notifyColorsChanged() }; return }
            stamped = now; val (key, make) = town()
            if (old == null || key != shown) {
                shown = key
                val v = GameView(this@Wall, store, Synth(), demo = true); v.dark = dusk(); v.wall = { s -> calm(v, s) }; v.start(make())
                v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
                view = v; notifyColorsChanged()
            } else if (old.dark != dusk()) { old.dark = dusk(); notifyColorsChanged() }
        }
        private fun begin() {
            on = true; came = 0f; lastNs = 0L; if (w == 0) return
            if (view == null) desk.post(ready) else ready.run()
        }
        private val desk = android.os.Handler(android.os.Looper.getMainLooper())
        private val ready = Runnable {
            if (on) try { open(); Choreographer.getInstance().run { removeFrameCallback(this@Town); postFrameCallback(this@Town) } } catch (e: Exception) { android.util.Log.w("MiniFond", "ouverture", e) }
        }
        private fun halt() { on = false; Choreographer.getInstance().removeFrameCallback(this) }
        override fun doFrame(ns: Long) {
            if (!on) return
            val pace = if (getSystemService(PowerManager::class.java).isPowerSaveMode) 15 else 30
            Choreographer.getInstance().postFrameCallbackDelayed(this, 1000L / pace - 8)
            if (ns - lastNs < 1_000_000_000L / pace - 4_000_000L) return
            came += if (lastNs == 0L) 0f else ((ns - lastNs) / 1e9f).coerceAtMost(.05f); lastNs = ns; at += (goal - at) * .2f; frame()
        }
        private fun frame() {
            val v = view ?: return; val c = try { surfaceHolder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
            try { v.draw(c) } catch (e: Exception) { android.util.Log.w("MiniFond", "image", e); halt() } finally { runCatching { surfaceHolder.unlockCanvasAndPost(c) } }
        }

        /** La ville est a son aise : ni file qui deborde, ni soir, ni station nouvelle ; elle se cale entre l'horloge et les icones du bas. */
        private fun calm(v: GameView, s: Sim) {
            v.settled(s); val cam = v.cam; cam.w = w.toFloat(); cam.h = h.toFloat(); cam.upright = h > w
            val p = s.state.stations.map { it.pos } + s.state.houses.map { it.pos } + s.state.shops.map { it.body }; if (p.isEmpty()) return
            val x0 = p.minOf { it.x }; val x1 = p.maxOf { it.x }; val y0 = p.minOf { it.y }; val y1 = p.maxOf { it.y }
            val across = (if (cam.upright) y1 - y0 else x1 - x0) + 130f; val along = (if (cam.upright) x1 - x0 else y1 - y0) + 130f
            val k = min(cam.w * .98f / across, cam.h * .55f / along).coerceAtMost(cam.h / 900f); val u = (1f - came / .9f).coerceIn(0f, 1f)
            // En revenant sur l'ecran, la ville se pose ; d'une page a l'autre, elle glisse un peu.
            cam.scale = k * (1f + .06f * u * u * u); cam.cx = (x0 + x1) / 2; cam.cy = (y0 + y1) / 2; cam.oy = 0f
            val slip = (at - .5f) * .12f * cam.w / k; if (cam.upright) cam.cy -= slip else cam.cx += slip
        }
    }

    companion object {
        /** Ouvre l'apercu d'Android, qui propose de poser le fond ; faux si le telephone n'en a pas. */
        fun offer(c: Context): Boolean {
            val it = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(c, Wall::class.java))
            for (i in listOf(it, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))) try { c.startActivity(i); return true } catch (_: ActivityNotFoundException) {} catch (_: SecurityException) {}
            return false
        }
    }
}
