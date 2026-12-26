package com.demalet.minitransport

import android.content.ContentValues
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.GameView.Companion.PAPER
import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.Look
import java.nio.ByteBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.*
import kotlin.random.Random

/**
 * Appareil photo de la maquette. L'heure, le flou, la focale, la pose et le rendu se reglent comme sur un boitier ; on touche la ville pour
 * faire le point. Tout se passe dans une copie de la partie : la vraie attend, intacte, et reprend quand on range l'appareil.
 */
internal class Finder(private val g: GameView) {
    private enum class Dial(val sign: Sign, val stops: List<String>? = null) { HEURE(Sign.SUN), FLOU(Sign.IRIS), FOCALE(Sign.LENS), POSE(Sign.TIMER, listOf("Instantané", "1 s", "2 s", "4 s", "8 s")), RENDU(Sign.TINT, Look.entries.map { it.title }), SAISON(Sign.SPROUT, listOf("Hiver", "Printemps", "Été", "Automne")) }

    /** La vraie partie, tant que l'appareil est sorti. */
    var real: Sim? = null; private set
    val on get() = real != null
    /** Appareil sorti, de 0 a 1. */
    var k = 0f; private set
    private var was = 1; private var stopped = 0f; private var opened = -9f
    private val at = FloatArray(Dial.entries.size); private var dial = Dial.FLOU
    private var aim: V2? = null; private var aimAt = -9f; private var known = false
    private var firedAt = -9f; private var tapAt = -9f; private var saved: Uri? = null; private var thumb: Bitmap? = null; private var thumbAt = -9f; private var failedAt = -9f
    private val dp get() = g.dp

    // ---------------------------------------------------------------- reglages
    /** Heure de la maquette, en part de journee. */
    fun hour(s: Sim) = if (k <= 0f) s.dayPart else lerp(s.dayPart, at[0] * .999f, k)
    /** Saison de la maquette, en part d'annee. */
    fun phase(p: Float) = if (k <= 0f) p else lerp(p, notch(Dial.SAISON) + .5f, k)
    /** Le theme sombre fige la nuit ; l'appareil, lui, choisit son heure. */
    val free get() = k > 0f
    /** Recul de la camera, en hauteurs d'ecran : plus il est grand, plus la focale est longue. */
    val reach get() = lerp(Camera.REACH, WIDE * (LONG / WIDE).pow(at[2]), k)
    private val stop get() = if (at[1] < .04f) 0f else 16f * (1.4f / 16f).pow((at[1] - .04f) / .96f)
    /** Flou a l'infini, en part de la hauteur de l'image. */
    val blur get() = if (stop == 0f) 0f else .055f / stop * k
    private val pose get() = POSES[notch(Dial.POSE)]
    private fun notch(d: Dial) = (at[d.ordinal] * (d.stops!!.size - 1)).roundToInt()
    val look get() = if (on) Look.entries[notch(Dial.RENDU)] else Look.NATUREL
    private fun millimetres() = (WIDE * (LONG / WIDE).pow(at[2]) * if (g.width < g.height) 36 else 24).roundToInt()
    private fun label(d: Dial): String = when (d) {
        Dial.HEURE -> { val p = at[0]; val h = (if (p < .77f) 7f + p / .77f * 13f else if (p < .955f) 20f + (p - .77f) / .185f * 9.5f else 29.5f + (p - .955f) / .045f * 1.5f).mod(24f); val m = (h * 6).toInt(); "${m / 6} h ${m % 6}0" }
        Dial.FLOU -> stop.let { if (it == 0f) "Tout net" else "f/" + (if (it < 9.5f) String.format(java.util.Locale.FRANCE, "%.1f", it) else it.roundToInt().toString()) }
        Dial.FOCALE -> "${millimetres()} mm"
        else -> d.stops!![notch(d)]
    }
    /** Distance de mise au point, le long de l'axe, en unites de carte. */
    fun distance(): Float { val c = g.cam; val p = aim ?: c.world(c.w / 2, c.h * .46f); val a = c.turn(p - V2(c.cx, c.cy)); return c.far - a.y * sin(c.tilt) - (c.rise?.invoke(p) ?: 0f) * cos(c.tilt) }

    // ---------------------------------------------------------------- sortir et ranger
    fun open(s: Sim) {
        if (on) return
        val copy = s.twin(); copy.state.craft = true
        real = s; was = g.speed; opened = g.clock; aim = null; saved = null; thumb = null; run = null; bath = 0
        at[0] = if (g.dark) .86f else s.dayPart; at[1] = .72f; at[2] = ln(Camera.REACH / WIDE) / ln(LONG / WIDE); at[3] = 0f; at[4] = 0f; at[5] = g.phase(s).toInt() / 3f; dial = Dial.FLOU
        // La journee s'arrete sur cet instant ; la ville, elle, peut continuer de rouler.
        stopped = min(copy.state.time, (copy.state.day + 1) * Sim.DAY - 1f); g.swap(copy)
        g.synthClick(0)
    }
    fun close() { val s = real ?: return; run = null; g.tempo = 0f; real = null; g.speed = was; g.swap(s); g.synthClick(1) }
    /** Avant le dessin : l'heure ne bouge pas, personne n'attend trop longtemps. */
    fun tick(s: Sim) {
        k = (k + g.frame * (if (on) 3.2f else -3.2f)).coerceIn(0f, 1f)
        if (!on) return
        s.state.time = stopped; for (x in s.state.stations) x.overload = 0f; for (x in s.state.houses) x.overload = 0f; for (x in s.state.shops) x.overload = 0f
    }

    // ---------------------------------------------------------------- places
    private val tall get() = g.width < g.height
    private val plateW get() = min(330 * dp, g.width - 32 * dp)
    private val rx get() = g.width / 2f
    private val ry get() = g.height - (if (tall) 190 else 84) * dp + (1f - k) * 220 * dp
    private fun dialSpot(i: Int) = rx + (i - 2.5f) * 50 * dp to ry + 42 * dp
    private val shutter get() = if (tall) rx to g.height - 58 * dp + (1f - k) * 220 * dp else g.width - 58 * dp + (1f - k) * 120 * dp to g.height / 2f
    private val pocket get() = if (tall) g.width * .5f - 112 * dp to shutter.second else shutter.first to g.height - 58 * dp
    private val exit get() = if (tall) g.width * .5f + 112 * dp to shutter.second else shutter.first to 58 * dp
    private val hold get() = 40 * dp to 52 * dp - (1f - k) * 120 * dp
    private fun hit(p: Pair<Float, Float>, px: Float, py: Float, r: Float) = hypot(px - p.first, py - p.second) < r * dp

    // ---------------------------------------------------------------- gestes
    private var turning = false; private var lastX = 0f
    fun down(s: Sim, px: Float, py: Float) {
        turning = false; g.drag = GameView.Drag.Hud
        if (run != null) return
        when {
            hit(shutter, px, py, 40f) -> shoot(s)
            hit(exit, px, py, 28f) -> close()
            hit(pocket, px, py, 30f) && saved != null -> share()
            hit(hold, px, py, 28f) -> { g.speed = if (g.speed == 0) 1 else 0; tapAt = g.clock; g.synthClick(2) }
            abs(px - rx) < plateW / 2 && py > ry - 46 * dp && py < ry + 66 * dp -> {
                val i = Dial.entries.indices.minBy { abs(px - dialSpot(it).first) }
                if (py > ry + 18 * dp) { if (dial.ordinal != i) { dial = Dial.entries[i]; tapAt = g.clock; g.synthClick(3) } } else { turning = true; lastX = px }
            }
            else -> g.drag = GameView.Drag.Pan
        }
    }
    /** Vrai si le geste tourne la molette. */
    fun move(px: Float): Boolean {
        if (!turning) return g.drag !== GameView.Drag.Pan
        val i = dial.ordinal; val old = at[i]; at[i] = (old - (px - lastX) / (TICKS * GAP * dp)).coerceIn(0f, 1f); lastX = px
        val n = dial.stops?.size
        if (if (n != null) (at[i] * (n - 1)).roundToInt() != (old * (n - 1)).roundToInt() else (at[i] * TICKS).toInt() != (old * TICKS).toInt()) g.buzz(HapticFeedbackConstants.CLOCK_TICK)
        return true
    }
    fun up(px: Float, py: Float) {
        if (turning) { dial.stops?.let { at[dial.ordinal] = notch(dial) / (it.size - 1f) }; turning = false }
        else if (g.drag === GameView.Drag.Pan && !g.moved) { aim = g.cam.world(px, py); aimAt = g.clock; known = true; g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
    }

    // ---------------------------------------------------------------- prise de vue
    /** Pose longue en cours : n images a additionner, au pas d'un trentieme de seconde. */
    private class Run(val n: Int, val w: Int, val h: Int) { val sum = FloatArray(w * h * 3); var asked = 0; var got = 0; val t0 = System.nanoTime(); val spare = ArrayDeque(List(2) { ByteBuffer.allocateDirect(w * h * 4) }) }
    private var run: Run? = null
    private val crew = Executors.newFixedThreadPool(4) { Thread(it, "photo").apply { isDaemon = true } }
    private val desk = Executors.newSingleThreadExecutor { Thread(it, "tirage").apply { isDaemon = true } }
    /** Photos encore au developpement : au-dela de deux, le declencheur attend, chacune pesant pres de cent megaoctets. */
    private var bath = 0
    private fun shoot(s: Sim) {
        val stage = g.diorama?.stage ?: return; if (bath > 1) return
        firedAt = g.clock; g.buzz(HapticFeedbackConstants.CONFIRM); g.synthClick(4)
        if (pose == 0f) {
            val z = min(3840f / max(g.width, g.height), 2f); val w = (g.width * z).toInt() / 2 * 2; val h = (g.height * z).toInt() / 2 * 2; val name = s.city.name
            runCatching { val b = ByteBuffer.allocateDirect(w * h * 4); bath++; stage.grab(w, h, true, b) { desk.execute { develop(name, w, h) { y, row -> b.duplicate().apply { position(y * w * 4) }.get(row) } } } }.onFailure { failedAt = g.clock }
        } else run = runCatching { Run((pose * 30).toInt(), g.width, g.height) }.onFailure { failedAt = g.clock }.getOrNull()
    }
    /**
     * Pas de la prochaine image, pendant une pose : un trentieme de seconde quand la precedente est rangee, sinon rien ne bouge.
     * Nul quand aucune pose n'est en cours.
     */
    fun pulse(): Float? {
        val r = run ?: return null
        if (r.asked >= r.n || r.spare.isEmpty() || (System.nanoTime() - r.t0) / 1e9 * 30 < r.asked) return 0f
        return 1 / 30f
    }
    /** L'image que l'on s'apprete a dessiner entre dans la pose. */
    fun frame(s: Sim, dt: Float) {
        val r = run ?: return; if (dt == 0f || r.asked >= r.n) return; val stage = g.diorama?.stage ?: return
        val b = r.spare.removeFirst(); r.asked++; val name = s.city.name
        stage.grab(r.w, r.h, false, b) { desk.execute { add(r, b); g.post { r.spare.addLast(b); r.got++; if (r.got == r.n && run === r) { run = null; bath++; firedAt = g.clock; g.synthClick(5); g.buzz(HapticFeedbackConstants.CONFIRM); desk.execute { print(r, name) } } } } }
    }
    private fun rows(h: Int, work: (Int) -> Unit) { val n = 4; crew.invokeAll((0 until n).map { i -> Callable { for (y in h * i / n until h * (i + 1) / n) work(y) } }) .forEach { it.get() } }
    /** La lumiere s'additionne comme sur un capteur : une lanterne qui passe pese bien plus qu'un pre, et laisse son trait. */
    private fun add(r: Run, b: ByteBuffer) = rows(r.h) { y ->
        val row = line.get()!!.let { if (it.size == r.w * 4) it else ByteArray(r.w * 4).also(line::set) }; b.duplicate().apply { position(y * r.w * 4) }.get(row); var o = y * r.w * 3; var i = 0
        while (i < row.size) { r.sum[o] += LIGHT[row[i].toInt() and 255]; r.sum[o + 1] += LIGHT[row[i + 1].toInt() and 255]; r.sum[o + 2] += LIGHT[row[i + 2].toInt() and 255]; o += 3; i += 4 }
    }
    private val line = ThreadLocal.withInitial { ByteArray(0) }
    private fun print(r: Run, name: String) = develop(name, r.w, r.h) { y, row -> var o = y * r.w * 3; for (x in 0 until r.w) for (c in 0..2) row[x * 4 + c] = shade(r.sum[o++] / r.n).toByte() }
    private fun shade(v: Float): Int { val l = v / (1f + HEAD * v); return ((if (l <= .0031308f) l * 12.92f else 1.055f * l.pow(1 / 2.4f) - .055f) * 255f + .5f).toInt().coerceIn(0, 255) }

    private fun develop(name: String, w: Int, h: Int, read: (Int, ByteArray) -> Unit) {
        val done = runCatching {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val px = IntArray(w * h); val grain = look.grain; val seed = Random.nextInt()
            rows(h) { y -> val row = ByteArray(w * 4); read(y, row); val r = Random(seed + y); var o = y * w; var i = 0
                while (i < row.size) { var a = row[i].toInt() and 255; var b = row[i + 1].toInt() and 255; var c = row[i + 2].toInt() and 255
                    if (grain > 0f) { val e = ((r.nextFloat() + r.nextFloat() - 1f) * grain * (1f - abs(b - 118) / 200f)).toInt(); a = (a + e).coerceIn(0, 255); b = (b + e).coerceIn(0, 255); c = (c + e).coerceIn(0, 255) }
                    px[o++] = (255 shl 24) or (a shl 16) or (b shl 8) or c; i += 4 } }
            out.setPixels(px, 0, w, 0, 0, w, h)
            val uri = save(out, name); val z = 256f / min(w, h); val small = Bitmap.createScaledBitmap(out, (w * z).toInt(), (h * z).toInt(), true); out.recycle(); uri to small
        }.onFailure { android.util.Log.e("mini", "photo", it) }.getOrNull()
        g.post { bath = max(0, bath - 1); if (done == null) failedAt = g.clock else { saved = done.first; thumb = done.second; thumbAt = g.clock } }
    }
    private fun save(b: Bitmap, name: String): Uri {
        val r = g.context.contentResolver; val now = System.currentTimeMillis()
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Mini Transport $name ${java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.FRANCE).format(now)}.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Mini Transport"); put(MediaStore.Images.Media.DATE_TAKEN, now); put(MediaStore.Images.Media.IS_PENDING, 1) }
        val uri = r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: error("galerie")
        r.openOutputStream(uri)!!.use { check(b.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
        r.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null); return uri
    }
    private fun share() { val u = saved ?: return; tapAt = g.clock
        g.context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, u) }, null)) }

    // ---------------------------------------------------------------- dessin
    private val round = Path(); private val matrix = Matrix(); private val photo = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val lit = FloatArray(Dial.entries.size)
    fun draw(c: Canvas) {
        if (k <= 0f) return
        val fill = g.fill; val stroke = g.stroke; val text = g.text; val r = run
        // Le rideau : un battement noir, et la pose montre la ville a travers.
        (g.clock - firedAt).let { if (r == null && it in 0f..CURTAIN) { fill.color = g.alpha(0xFF000000.toInt(), 1f - it / CURTAIN); c.drawRect(0f, 0f, g.width.toFloat(), g.height.toFloat(), fill) } }
        // Point fait ici : l'anneau se resserre sur le sujet.
        (g.clock - aimAt).let { t -> val p = aim; if (p != null && t < 1.4f) { val z = 1f - g.ease(0f, .22f, t); stroke.color = g.alpha(LINE_COLORS[2], 1f - g.ease(1f, 1.4f, t)); stroke.strokeWidth = 2.6f * dp; c.drawCircle(g.x(p), g.y(p), (26 + 22 * z) * dp, stroke); fill.color = stroke.color; c.drawCircle(g.x(p), g.y(p), 3 * dp, fill) } }
        // Plaque : la molette, puis les six reglages.
        val w = plateW / 2; fill.color = INK; c.drawRoundRect(rx - w, ry - 46 * dp, rx + w, ry + 66 * dp, 30 * dp, 30 * dp, fill)
        c.save(); c.clipRect(rx - w, ry - 46 * dp, rx + w, ry + 20 * dp)
        val v = at[dial.ordinal]; val n = dial.stops?.size; val each = if (n != null) TICKS / (n - 1) else 5
        stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = 2 * dp
        for (i in 0..TICKS) { val x = rx + (i - v * TICKS) * GAP * dp; val a = 1f - (abs(x - rx) / (w - 10 * dp)).pow(2); if (a <= 0f) continue; val big = i % each == 0
            stroke.color = g.alpha(PAPER, a * (if (big) .95f else .4f)); c.drawLine(x, ry + (if (big) -5 else 0) * dp, x, ry + 9 * dp, stroke) }
        stroke.color = LINE_COLORS[0]; stroke.strokeWidth = 3.4f * dp; c.drawLine(rx, ry - 9 * dp, rx, ry + 11 * dp, stroke); c.restore()
        text.typeface = g.heavy; text.textAlign = Paint.Align.CENTER; text.textSize = 19 * dp; text.color = PAPER; c.drawText(label(dial), rx, ry - 20 * dp, text)
        for (d in Dial.entries) { val i = d.ordinal; val (x, y) = dialSpot(i); lit[i] += ((if (d == dial) 1f else 0f) - lit[i]) * min(1f, g.frame * 14f)
            if (lit[i] > .01f) { fill.color = LINE_COLORS[0]; c.drawCircle(x, y, 18 * dp * lit[i], fill) }
            Picto.draw(c, d.sign, x, y, 23 * dp, PAPER) }
        // Declencheur ; pendant une pose, son anneau se remplit.
        shutter.let { (x, y) -> val z = 1f - .12f * g.bounce(g.clock - firedAt); fill.color = INK; c.drawCircle(x, y, 38 * dp, fill); fill.color = LINE_COLORS[0]; c.drawCircle(x, y, 27 * dp * z * (if (r != null) .62f else 1f), fill)
            stroke.strokeWidth = 4 * dp; stroke.color = g.alpha(PAPER, if (r != null) .3f else 1f); c.drawCircle(x, y, 32.5f * dp, stroke)
            if (r != null) { stroke.color = LINE_COLORS[2]; c.drawArc(x - 32.5f * dp, y - 32.5f * dp, x + 32.5f * dp, y + 32.5f * dp, -90f, 360f * r.got / r.n, false, stroke) } }
        fun knob(p: Pair<Float, Float>, s: Sign?) { fill.color = INK; c.drawCircle(p.first, p.second, 22 * dp, fill); if (s != null) Picto.draw(c, s, p.first, p.second, 21 * dp, PAPER) else { fill.color = PAPER; for (e in intArrayOf(-1, 1)) c.drawRoundRect(p.first + (e * 4 - 1.8f) * dp, p.second - 7 * dp, p.first + (e * 4 + 1.8f) * dp, p.second + 7 * dp, dp, dp, fill) } }
        knob(exit, Sign.CLOSE); knob(hold, if (g.speed == 0) Sign.PLAY else null)
        // La derniere photo glisse dans sa pastille ; la toucher la partage.
        thumb?.let { b -> val e = g.ease(0f, .42f, g.clock - thumbAt); val (tx, ty) = pocket; val x = lerp(g.width / 2f, tx, e); val y = lerp(g.height / 2f, ty, e); val hw = lerp(g.width / 2f, 24 * dp, e); val hh = lerp(g.height / 2f, 24 * dp, e); val rr = lerp(0f, 24 * dp, e)
            round.rewind(); round.addRoundRect(x - hw, y - hh, x + hw, y + hh, rr, rr, Path.Direction.CW); c.save(); c.clipPath(round); val z = max(2 * hw / b.width, 2 * hh / b.height); matrix.setScale(z, z); matrix.postTranslate(x - b.width * z / 2, y - b.height * z / 2); c.drawBitmap(b, matrix, photo); c.restore()
            stroke.strokeWidth = 3 * dp; stroke.color = PAPER; c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, rr, rr, stroke) }
        val word = if (g.clock - failedAt < 3f) "Photo impossible" else if (g.clock - thumbAt in .4f..2.6f) "Dans la galerie" else if (!known && g.clock - opened in .5f..5f) "Touche la ville pour faire le point" else null
        if (word != null) { text.textSize = 14.5f * dp; val hw = text.measureText(word) / 2 + 15 * dp; val y = ry - 74 * dp; fill.color = INK; c.drawRoundRect(rx - hw, y - 16 * dp, rx + hw, y + 16 * dp, 16 * dp, 16 * dp, fill); text.color = PAPER; c.drawText(word, rx, y + 5 * dp, text) }
    }

    companion object {
        const val WIDE = 1.1f; const val LONG = 5.6f
        private const val TICKS = 40; private const val GAP = 9f; private const val CURTAIN = .22f; private const val HEAD = .985f
        private val POSES = floatArrayOf(0f, 1f, 2f, 4f, 8f)
        /** Lumiere d'un ton de l'ecran, hautes lumieres rendues a leur vraie force. */
        private val LIGHT = FloatArray(256) { val s = it / 255f; val l = if (s <= .04045f) s / 12.92f else ((s + .055f) / 1.055f).pow(2.4f); l / (1f - HEAD * l) }
    }
}
