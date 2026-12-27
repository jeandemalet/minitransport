package com.demalet.minitransport

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.content.FileProvider
import com.demalet.minitransport.core.*
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * L'affiche d'une partie : son nom, son plan, et une ligne qui a un arret par jour tenu. Le rejeu la remplit ;
 * immobile, elle se partage en image. Tout est en unites d'un quatre-centieme du petit cote.
 */
class Poster(internal val g: GameView, private val end: GameState, /** Hauteur laissee aux boutons, en pixels. */ private val foot: () -> Float) {
    var replay = Replay(end); private set
    /** Duree du rejeu : une seconde par jour environ. */
    private val long = (3f + 1.15f * (end.time / Sim.DAY)).coerceIn(5f, 17f)
    private var t = -.7f
    private var chimed = -1
    /** Appele a chaque jour franchi : son rang, et vrai au dernier. */
    var onDay: (Int, Boolean) -> Unit = { _, _ -> }
    val done get() = replay.done && t > long + 1.6f
    /** Part du rejeu deja vue, de 0 a 1. */
    val gone get() = (t / (long + 1.6f)).coerceIn(0f, 1f)
    /** Ce que vit la ville pendant qu'elle repousse. */
    var onEvent: ((Event) -> Unit)? = null
    /** Chaque jour monte d'un degre ; le dernier pose l'accord. */
    fun chime(synth: Synth, d: Int, last: Boolean) {
        if (last) for ((i, n) in intArrayOf(60, 67, 72, 76).withIndex()) synth.play(Timbre.CORDE, n.toFloat(), .16f, delay = i * .06f)
        else if (d > 0) synth.play(Timbre.CORDE, 60f + intArrayOf(0, 2, 4, 7, 9)[d % 5] + 12 * (d / 5 % 2), .11f)
    }
    /** Au bas de ce qui se partage : le jeu, et la date. */
    fun sign(c: Canvas, w: Float, h: Float) {
        val u = w / 400f; text.textSize = 13 * u; text.color = g.mix(g.ground, g.ink, .6f); text.textAlign = Paint.Align.LEFT; c.drawText("Mini Transport", 24 * u, h - 18 * u, text); text.textAlign = Paint.Align.RIGHT
        c.drawText((if (end.daily > 0) Daily.of(end.daily).date else java.time.LocalDate.now()).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.FRENCH)), w - 24 * u, h - 18 * u, text)
    }
    /** Une ville ne desapprend pas : revoir la partie en repart d'une neuve. */
    fun again() { t = -.35f; chimed = -1; replay = Replay(end); g.start(replay.sim) }

    /** Affiche finie, pour l'image a partager. */
    fun finish() { t = 1e4f; replay.show(end.time); repeat(900) { calm(replay.sim); replay.sim.step(1 / 60f); replay.sim.events.clear() } }

    fun calm(s: Sim) = s.state.run {
        for (x in stations) { while (x.waiting.size > 3) x.waiting.removeAt(0); x.overload = 0f }
        for (x in shops) { x.pins = min(x.pins, 4); x.overload = 0f }
        time = Sim.DAY * 2.2f; nextStation = 99f; nextHouse = 99f
    }

    private val part get() = (t / long).coerceIn(0f, 1f)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = g.heavy }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    /** Cadre du plan : entre le nom et la ligne des jours, sans jamais bouger pendant le rejeu. */
    fun frame(cam: Camera, w: Float, h: Float) {
        val u = min(w, h) / 400f; val tall = h > w; cam.w = w; cam.h = h; cam.upright = tall
        val at = end.stations.map { it.pos } + end.houses.map { it.pos } + end.shops.map { it.body }
        val lo = V2(at.minOf { it.x }, at.minOf { it.y }); val hi = V2(at.maxOf { it.x }, at.maxOf { it.y })
        val (across, along) = if (tall) hi.y - lo.y to hi.x - lo.x else hi.x - lo.x to hi.y - lo.y
        val top = (if (tall) 122f else 24f) * u; val low = h - foot() - (if (tall) 118f else 92f) * u; val left = if (tall) 0f else w * .3f
        high = if (tall) 112f * u else 0f; deep = low + 6f * u
        cam.scale = min((w - left) / (across + 120f), (low - top) / (along + 110f)).coerceAtMost(2.6f * u)
        cam.cx = (lo.x + hi.x) / 2; cam.cy = (lo.y + hi.y) / 2; cam.oy = (top + low) / 2 - h / 2
        if (!tall) cam.cx -= left / 2 / cam.scale
    }

    /** Bandes du nom et des jours : ni arbre ni decor dessous. */
    fun bare(y: Float, r: Float) = y < high + r || y > deep - r
    private var high = 0f
    private var deep = 0f

    fun advance(dt: Float) {
        t += dt
        if (t >= 0f && !replay.done) replay.show(part * end.time)
        val d = replay.day; if (t >= 0f && d != chimed) { chimed = d; onDay(d, false) }
        if (replay.done && chimed != 999) { chimed = 999; onDay(end.day, true) }
    }

    fun draw(c: Canvas, w: Float, h: Float, ink: Int, paper: Int) {
        val u = min(w, h) / 400f; val tall = h > w; val m = 24 * u
        val s = replay.sim; text.color = ink; text.textAlign = Paint.Align.LEFT
        // Le nom, aussi grand que la largeur le permet.
        val name = s.city.name; val top = (if (tall) 46f else 20f) * u; text.textSize = 58 * u; val room = if (tall) w - 2 * m else w * .34f
        text.measureText(name).let { if (it > room) text.textSize *= room / it }
        val base = top + text.textSize * .8f; c.drawText(name, m, base, text)
        // Un defi dit sa date et sa regle.
        end.twist?.let { text.textSize = 15 * u; text.color = g.mix(paper, ink, .75f); val d = Daily.of(end.daily).date.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.FRENCH)); val label = "Défi du $d, ${it.title.lowercase()}"; text.measureText(label).let { q -> if (q > room) text.textSize *= room / q }; c.drawText(label, m + 2 * u, base + 22 * u, text) }
        // La ligne des jours : un arret par jour tenu, le dernier plus gros.
        val days = end.day + 1; val y = h - foot() - (if (tall) 54f else 44f) * u; val x0 = m + 9 * u; val x1 = w - m - 15 * u
        fun stop(i: Int) = if (days == 1) x1 else x0 + (x1 - x0) * i / (days - 1f)
        val at = x0 + (x1 - x0) * if (days == 1) part else (part * (end.time / Sim.DAY) / max(.5f, days - 1f)).coerceIn(0f, 1f).let { if (replay.done) 1f else it }
        val col = LINE_COLORS[0]
        line.strokeWidth = 8 * u; line.color = g.mix(paper, ink, .16f); c.drawLine(x0, y, x1, y, line)
        if (t > 0f) { line.color = col; c.drawLine(x0, y, max(x0, at), y, line) }
        for (i in 0 until days) {
            val x = stop(i); val on = t > 0f && at >= x - 1f; val last = i == days - 1; val r = (if (last) 13f else if (days > 14) 5f else 7f) * u * (if (on && !last) 1f else if (on) 1f + .18f * g.bounce(t - long) else 1f)
            fill.color = if (on) ink else g.mix(paper, ink, .3f); c.drawCircle(x, y, r, fill); fill.color = paper; c.drawCircle(x, y, r * .56f, fill)
            if (last && on) { fill.color = col; c.drawCircle(x, y, r * .56f, fill) }
        }
        text.textSize = 12.5f * u; text.textAlign = Paint.Align.CENTER; text.color = g.mix(paper, ink, .75f)
        for (i in 0 until days) if (days <= 12 || i % (1 + days / 12) == 0 || i == days - 1) c.drawText("${i + 1}", stop(i), y + 27 * u, text)
        // Le compte, au-dessus de sa ligne, et les etoiles gagnees.
        text.textAlign = Paint.Align.RIGHT; text.textSize = 54 * u; text.color = ink; val n = replay.score.toString()
        c.drawText(n, w - m, y - 24 * u, text)
        val gone = end.goals(); val won = gone.count { replay.score >= it }
        for (i in 0..2) Picto.draw(c, Sign.STAR, m + (11 + 25 * i) * u, y - 37 * u, 25 * u, if (i < won) LINE_COLORS[2] else g.mix(paper, ink, .16f))
    }

    companion object {
        /** L'image a partager, au format d'une story. */
        suspend fun image(context: Context, store: Store, synth: com.demalet.minitransport.core.Synth, end: GameState, dark: Boolean): Bitmap {
            val w = 1440; val h = 2560; val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val v = GameView(context, store, synth, demo = true); v.dark = dark
            val p = Poster(v, end) { 34f * w / 400 }; // Le rejeu prend son temps : il se fait a cote du fil de l'image.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { p.finish() }; v.poster = p; v.start(p.replay.sim)
            v.layout(0, 0, w, h); val c = Canvas(out); v.draw(c)
            p.sign(c, w.toFloat(), h.toFloat())
            return out
        }
        /** Fichier a partager. Ceux de la veille s'effacent ; un plus recent peut encore etre en route vers une messagerie. */
        fun room(context: Context, end: GameState, ext: String): File { val dir = File(context.cacheDir, "affiche").apply { mkdirs(); listFiles()?.forEach { if (it.lastModified() < System.currentTimeMillis() - 86_400_000L) it.delete() } }; return File(dir, "mini-transport-${end.city}-${end.delivered}.$ext") }
        /** La feuille de partage du telephone. */
        fun share(context: Context, f: File, mime: String): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
            return Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }, null)
        }
    }
}
