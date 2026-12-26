package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.GameView.Companion.PAPER
import com.demalet.minitransport.core.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Dessin et gestes de ce que chaque ville du jeu de routes a de particulier : neige, ponts qui s'ouvrent, caravanes, betes, fetes. */
internal class Habits(private val g: GameView) {
    private val fill get() = g.fill
    private val stroke get() = g.stroke
    private val path = Path(); private val cut = Path()
    private fun kind(s: Sim) = s.manners?.takeIf { it.awake }

    private fun deg(d: V2) = g.cam.turn(d).let { Math.toDegrees(atan2(it.y, it.x).toDouble()).toFloat() }
    /** Dessine autour de p, le nez vers d, en unites de carte. */
    private inline fun at(c: Canvas, p: V2, d: V2, z: Float = 1f, dx: Float = 0f, dy: Float = 0f, draw: () -> Unit) {
        val u = g.cam.scale; c.save(); c.translate(g.x(p) + dx * u, g.y(p) + dy * u); c.rotate(deg(d)); c.scale(z * u, z * u); draw(); c.restore()
    }
    private fun disc(c: Canvas, x: Float, y: Float, r: Float, col: Int) { fill.color = col; c.drawCircle(x, y, r, fill) }
    private fun oval(c: Canvas, x: Float, y: Float, a: Float, b: Float, col: Int) { fill.color = col; c.drawOval(x - a, y - b, x + a, y + b, fill) }
    private fun rect(c: Canvas, l: Float, t: Float, r: Float, b: Float, k: Float, col: Int) { fill.color = col; c.drawRoundRect(l, t, r, b, k, k, fill) }
    private fun line(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, w: Float, col: Int) { stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = w; stroke.color = col; c.drawLine(x0, y0, x1, y1, stroke) }

    // ================================================================ chaussee
    /** Decoupe la place des ponts leves avant que les rues ne se dessinent. */
    fun open(c: Canvas, s: Sim) {
        val m = kind(s) ?: return; if (m.kind != Trait.LEVIS) return
        for (o in m.crossed()) { val z = m.raised(o); if (z < .01f) continue; val n = o.way.perp() * 26f; val a = o.way * o.half
            val q = listOf(o.mid - a - n, o.mid + a - n, o.mid + a + n, o.mid - a + n); cut.rewind(); q.forEachIndexed { i, p -> if (i == 0) cut.moveTo(g.x(p), g.y(p)) else cut.lineTo(g.x(p), g.y(p)) }; cut.close(); c.clipOutPath(cut) }
    }
    /** Ce qui se pose sur la chaussee : neige, eau, ponts ouverts, navire. */
    fun over(c: Canvas, s: Sim) {
        val m = kind(s) ?: return
        when (m.kind) {
            Trait.NEIGE -> if (m.q.cover.isNotEmpty()) g.streets.coat(c, s, snow) { k -> (m.q.cover[k] ?: 0f).let { v -> .96f * v * v * (3 - 2 * v) } }
            Trait.MOUSSON -> { val z = m.q.flood; if (z < .02f) return; stroke.strokeCap = Paint.Cap.ROUND
                val deep = .92f * z * z * (3 - 2 * z); g.streets.coat(c, s, g.mix(g.waterNow, 0xFF6FAEC2.toInt(), .5f)) { k -> if (k in m.low) deep else 0f }
                // Ronds dans l'eau, la ou la pluie tombe.
                if (m.q.fall > .1f) for (k in m.low) { val (i, j) = Cell.ends(k); val beat = g.clock * .9f + (k % 17) / 17f; val t = beat % 1f; val p = Cell.pos(i) + (Cell.pos(j) - Cell.pos(i)) * ((k * 7 + beat.toInt() * 5) % 9 / 9f)
                    stroke.strokeWidth = 1.3f * g.cam.scale; stroke.color = g.alpha(PAPER, .8f * (1f - t) * z * m.q.fall); c.drawCircle(g.x(p), g.y(p), (2f + 6f * t) * g.cam.scale, stroke) } }
            Trait.LEVIS -> { for (o in m.crossed()) leaves(c, s, m, o); m.sail()?.let { (p, d) -> ship(c, p, d) } }
            else -> Unit
        }
    }
    val snow get() = g.mix(0xFFFFFFFF.toInt(), 0xFFC9D2DE.toInt(), g.night)

    /** Les deux volees d'un pont : elles se redressent, donc raccourcissent vues d'en haut, et leur ombre s'ecarte. */
    private fun leaves(c: Canvas, s: Sim, m: Manners, o: Manners.Span) {
        val z = m.raised(o); val u = g.cam.scale
        if (z > .01f) for (e in intArrayOf(-1, 1)) {
            val foot = o.mid + o.way * (e * o.half); val tip = foot - o.way * (e * o.half * cos(z * 1.32f)); stroke.strokeCap = Paint.Cap.BUTT
            c.save(); c.translate(16f * z * u, 26f * z * u); stroke.color = g.alpha(INK, .16f); g.band(c, listOf(foot, tip), 27f); c.restore()
            stroke.color = g.mix(g.streets.curb, INK, .1f * z); g.band(c, listOf(foot, tip), 27f); stroke.color = g.mix(g.streets.tar, PAPER, .3f * z); g.band(c, listOf(foot, tip), 23f)
            // La tranche de la volee, puis la charniere.
            val n = o.way.perp(); stroke.color = g.mix(RED, g.ground, .1f * g.night); g.band(c, listOf(tip - n * 13.5f, tip + n * 13.5f), 2f + 3f * z)
            stroke.color = g.mix(g.ground, INK, .45f); g.band(c, listOf(foot - n * 17f, foot + n * 17f), 5f)
        }
        // Barrieres : elles s'abaissent en travers des voies qui arrivent.
        val k = gate(m, o)
        if (k > .02f) for ((n, x) in posts(s, o)) {
            val d = s.net.lead(n, x); val p = Cell.pos(n) + d * 15f; val h = d.perp() * (-11f * s.net.hand); val q = p + d.perp() * (-11.5f * s.net.hand); stroke.strokeCap = Paint.Cap.BUTT
            for (i in 0..3) { stroke.color = if (i % 2 == 0) RED else PAPER; g.band(c, listOf(q - h * (k * i / 4f), q - h * (k * (i + 1) / 4f)), 3.4f) } }
    }
    private val gates = HashMap<Int, FloatArray>()
    /** Barrieres d'un pont : chaque rue x qui arrive a l'un de ses bouts n. */
    fun posts(s: Sim, o: Manners.Span): List<Pair<Int, Int>> = o.keys.flatMap { Cell.ends(it).toList() }.distinct().flatMap { n -> s.net.around(n).filter { x -> Cell.key(n, x) !in o.keys && !s.net.fast(n, x) }.map { n to it } }
    /** Barrieres de ce pont, de levees a baissees. */
    fun gate(m: Manners, o: Manners.Span): Float { val k = gates.getOrPut(o.keys.min()) { floatArrayOf(0f, 0f) }; if (k[1] != g.clock) { k[1] = g.clock; k[0] += ((if (m.barred(o)) 1f else 0f) - k[0]) * min(1f, g.frame * 9f) }; return k[0] }

    /** Un vapeur vu d'en haut : coque sombre, pont clair, roufs, cheminee, et son sillage. */
    private fun ship(c: Canvas, p: V2, d: V2) {
        val dark = g.mix(0xFF3A4A5C.toInt(), 0xFF222B36.toInt(), g.night); val deck = g.mix(0xFFEADFC8.toInt(), 0xFF9C9584.toInt(), g.night); val cabin = g.mix(PAPER, 0xFFC9C4B8.toInt(), g.night)
        at(c, p, d) {
            for (i in 0..3) { val z = (g.clock * .3f + i / 4f) % 1f; for (e in intArrayOf(-1, 1)) line(c, -30f - 34f * z, e * (6f + 12f * z), -40f - 34f * z, e * (8.6f + 13f * z), 2f, g.alpha(g.mix(PAPER, g.waterNow, .2f), .65f * (1f - z))) }
        }
        at(c, p, d, dx = 6f, dy = 9f) { hull(0f); fill.color = g.alpha(INK, .18f); c.drawPath(path, fill) }
        at(c, p, d) {
            hull(0f); fill.color = dark; c.drawPath(path, fill); hull(-2.2f); fill.color = deck; c.drawPath(path, fill)
            rect(c, -22f, -6f, 14f, 6f, 2f, g.mix(cabin, INK, .18f)); rect(c, -21f, -5f, 13f, 5f, 1.6f, cabin)
            for (i in 0..4) for (e in intArrayOf(-1, 1)) rect(c, -18f + i * 6f, e * 3.8f - .7f, -15f + i * 6f, e * 3.8f + .7f, .3f, dark)
            rect(c, 6f, -4f, 12f, 4f, 1f, dark); disc(c, -6f, 0f, 3.4f, INK); disc(c, -6f, 0f, 2.7f, RED); disc(c, -6f, 0f, 1.5f, INK)
            line(c, 24f, -3.2f, 24f, 3.2f, 1f, dark)
        }
        // La fumee reste derriere lui.
        for (i in 0..4) { val z = (g.clock * .32f + i / 5f) % 1f; val q = p - d * (6f + 40f * z); disc(c, g.x(q) + 6f * z * g.cam.scale, g.y(q) - 12f * z * g.cam.scale, (2f + 6f * z) * g.cam.scale, g.alpha(g.mix(PAPER, INK, .25f), .4f * (1f - z))) }
    }
    private fun hull(m: Float) {
        val l = 34f + m; val w = 9.6f + m; path.rewind(); path.moveTo(-l + 4f, -w); path.lineTo(l * .42f, -w); path.quadTo(l * .82f, -w * .8f, l, 0f); path.quadTo(l * .82f, w * .8f, l * .42f, w)
        path.lineTo(-l + 4f, w); path.quadTo(-l, w * .8f, -l, 0f); path.quadTo(-l, -w * .8f, -l + 4f, -w); path.close()
    }

    // ================================================================ rues en pente
    /** Les rues qui grimpent passent par-dessus la colline : chevrons tournes vers le sommet. */
    fun climb(c: Canvas, s: Sim) {
        val set = s.net.climbs; if (set.isEmpty()) return; stroke.strokeCap = Paint.Cap.ROUND
        g.streets.over(c, set)
        for (k in set) { val (a, b) = ends(k); val (lo, hi) = if (depth(s, a) <= depth(s, b)) a to b else b to a; val d = (hi - lo).unit()
            for (i in 0..1) { val p = lo + (hi - lo) * (.36f + .28f * i); val n = d.perp() * 5f; stroke.color = g.alpha(PAPER, if (g.night > .5f) .5f else .75f); g.band(c, listOf(p - d * 3f - n, p + d * 1.6f, p - d * 3f + n), 1.9f) } }
    }
    private fun ends(k: Int) = Cell.ends(k).let { (a, b) -> Cell.pos(a) to Cell.pos(b) }
    /** Enfoncement dans la colline : 0 dehors, plus grand vers son coeur. */
    private fun depth(s: Sim, p: V2): Float { for (h in s.land.hills) if (s.land.hill(p)) { val m = h.indices.minOf { distToSegment(p, h[it], h[(it + 1) % h.size]) }; if (m < 400f) return m }; return 0f }

    // ================================================================ betes, velos et taxis
    /** Caravane et betes couchees, au ras des voitures. */
    fun walkers(c: Canvas, s: Sim) {
        val m = kind(s) ?: return
        if (m.kind == Trait.CARAVANE) m.route?.let { t ->
            for (i in Manners.CAMELS - 1 downTo 0) { val x = m.q.s - Manners.PACE * i; if (x < 0f || x > t.length) continue; camel(c, t.at(x), t.dir(x), i, m.q.halt > 0f) }
        }
        for (b in m.q.beasts) { val (p, d, low) = m.beast(b); if (m.kind == Trait.VACHE) cow(c, p, d, low, b) else cat(c, p, d, low, b) }
        calls(c, s)
    }
    /** Couchee, une bete invite a la toucher. */
    fun calls(c: Canvas, s: Sim) {
        val m = kind(s) ?: return
        for (b in m.q.beasts) { if (b.up >= 0f) continue; val (p, _, low) = m.beast(b); if (low < .9f) continue; val z = (g.clock * .8f + b.id * .3f) % 1f; stroke.strokeWidth = 2.6f * g.cam.scale; stroke.color = g.alpha(g.ink, .7f * (1f - z)); c.drawCircle(g.x(p), g.y(p), (15f + 13f * z) * g.cam.scale, stroke) }
    }
    /** Balancement d'une patte : k, avant ou arriere ; e, cote. */
    private fun swing(w: Float, k: Float, e: Float) = sin(w + (if (k > 0) 0f else PI.toFloat()) + (if (e > 0) 0f else PI.toFloat()))
    private fun camel(c: Canvas, p: V2, d: V2, i: Int, still: Boolean) {
        val w = if (still) i * 1.7f else g.clock * 5f + i * 1.7f; val coat = g.mix(0xFFC29A62.toInt(), 0xFF8E7450.toInt(), g.night); val rug = LINE_COLORS[intArrayOf(0, 1, 4)[i % 3]]
        // Une corde les relie.
        if (i > 0) { val a = p + d * 9f; val b = p + d * (Manners.PACE - 9f); line(c, g.x(a), g.y(a), g.x(b), g.y(b), .9f * g.cam.scale, g.mix(coat, INK, .4f)) }
        at(c, p, d, 1.05f, 4f, 6f) { oval(c, 0f, 0f, 9f, 5f, g.alpha(INK, .18f)) }
        at(c, p + d.perp() * (sin(w * .5f) * .8f), d, 1.05f) {
            for (k in floatArrayOf(-5.5f, 5f)) for (e in floatArrayOf(-1f, 1f)) line(c, k, e * 3f, k + swing(w, k, e) * 2.6f, e * 4.6f, 2f, g.mix(coat, INK, .25f))
            line(c, -8f, 0f, -11f, sin(w) * 1.2f, 1.2f, g.mix(coat, INK, .3f)); oval(c, 0f, 0f, 8.6f, 4.8f, coat)
            line(c, 7f, 0f, 12.6f, 0f, 3f, coat); oval(c, 14.6f, 0f, 3.2f, 2.1f, g.mix(coat, INK, .12f))
            rect(c, -4.6f, -5.4f, 4.4f, 5.4f, 1.4f, rug); rect(c, -4.6f, -1.1f, 4.4f, 1.1f, .4f, g.mix(rug, PAPER, .6f)); disc(c, 0f, 0f, 2.7f, g.mix(coat, PAPER, .25f))
        }
    }
    private fun cow(c: Canvas, p: V2, d: V2, low: Float, b: Beast) {
        val w = g.clock * 6f + b.id; val coat = g.mix(PAPER, 0xFFBDB8AC.toInt(), g.night); val hide = g.mix(coat, 0xFF8A6A4E.toInt(), .55f); val breath = 1f + .025f * sin(g.clock * 2f) * low
        at(c, p, d, 1.15f, 3.5f, 5f) { oval(c, 0f, 0f, 11.5f, 6.4f + 1.4f * low, g.alpha(INK, .2f)) }
        at(c, p, d, 1.15f * breath) {
            for (k in floatArrayOf(-6.5f, 6f)) for (e in floatArrayOf(-1f, 1f)) line(c, k, e * 4f, k + swing(w, k, e) * 2.8f * (1f - low) + 2.5f * low, e * (5.8f + 1.8f * low), 2.4f, hide)
            line(c, -10f, 0f, -14f, 2.4f * sin(g.clock * 1.6f), 1.3f, hide); oval(c, -.4f, 0f, 11f, 6f + 1f * low, coat)
            oval(c, -4f, 2.6f, 3.4f, 2.2f, hide); oval(c, 2.4f, -2.6f, 2.8f, 2f, hide)
            // Guirlande de fleurs, puis la tete et ses cornes.
            for (i in -2..2) disc(c, 8.6f - abs(i) * .5f, i * 2.1f, 1.5f, if (i % 2 == 0) MARIGOLD else LINE_COLORS[0])
            val nod = 1.4f * sin(g.clock * 1.3f) * low; oval(c, 13.2f, nod, 4f, 3.1f, coat); oval(c, 16f, nod, 1.8f, 2.2f, g.mix(coat, 0xFFD49C94.toInt(), .6f))
            for (e in intArrayOf(-1, 1)) { line(c, 11.6f, nod + e * 2.6f, 10.8f, nod + e * 5.4f, 1.8f, hide); line(c, 13f, nod + e * 2.4f, 14.6f, nod + e * 5f, 1.3f, g.mix(INK, coat, .2f)) }
        }
    }
    /** Robe d'un chat, une sur trois. */
    fun coat(b: Beast) = when (b.id % 3) { 0 -> 0xFFB4B7BF.toInt(); 1 -> 0xFFD08A44.toInt(); else -> g.mix(PAPER, 0xFFC4BFB2.toInt(), g.night) }
    private fun cat(c: Canvas, p: V2, d: V2, low: Float, b: Beast) {
        val coat = coat(b); val dark = g.mix(coat, INK, .3f); val w = g.clock * 9f + b.id
        at(c, p, d, 1.25f, 3f, 4f) { oval(c, 0f, 0f, 9f, 5f + 3f * low, g.alpha(INK, .2f)) }
        at(c, p, d, 1.25f * (1f + .03f * sin(g.clock * 2.2f) * low)) {
            if (low < .5f) {
                line(c, -7f, 0f, -14f, 2.6f * sin(w * .5f), 2f, dark); for (k in floatArrayOf(-4.5f, 4f)) for (e in floatArrayOf(-1f, 1f)) line(c, k, e * 2.4f, k + swing(w, k, e) * 2.4f, e * 3.6f, 1.8f, dark)
                oval(c, 0f, 0f, 8f, 3.8f, coat); for (i in -1..1) line(c, i * 3f, -2.6f, i * 3f, 2.6f, 1.1f, dark); head(c, 9f, 0f, coat, dark)
            } else {
                // Roule en boule, la queue autour.
                oval(c, 0f, 0f, 8.4f, 7.6f, coat); stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = 2.6f; stroke.color = dark; c.drawArc(-7f, -6.4f, 7f, 6.4f, 40f, 200f, false, stroke)
                for (i in 0..2) { stroke.strokeWidth = 1.1f; c.drawArc(-4.6f + i, -5f, 1f + i * 2.4f, 1f, 200f, 90f, false, stroke) }; head(c, 5f, 2.4f, coat, dark)
            }
        }
        if (low > .9f) dreams(c, p, 0f)
    }
    /** Les z d'une sieste. up : plus haut, au-dessus de la maquette. */
    fun dreams(c: Canvas, p: V2, up: Float) { for (i in 0..1) { val z = (g.clock * .4f + i * .5f) % 1f; val u = g.cam.scale; g.text.textAlign = Paint.Align.CENTER; g.text.textSize = (6f + 6f * z) * u; g.text.color = g.alpha(g.ink, .8f * (1f - z)); c.drawText("z", g.x(p) + (10f + 8f * z) * u, g.y(p) - (10f + up + 14f * z) * u, g.text) } }
    private fun head(c: Canvas, x: Float, y: Float, coat: Int, dark: Int) {
        for (e in intArrayOf(-1, 1)) { path.rewind(); path.moveTo(x - 1.6f, y + e * 3.4f); path.lineTo(x + 1.4f, y + e * 4.4f); path.lineTo(x + 1.8f, y + e * 1.4f); path.close(); fill.color = dark; c.drawPath(path, fill) }
        disc(c, x, y, 3.5f, coat); disc(c, x + 2.6f, y, .8f, dark)
    }
    /** Un cycliste vu d'en haut : son guidon, ses epaules, son casque a la couleur de sa maison. */
    fun bike(c: Canvas, s: Sim, k: Car) {
        val p = g.poses[k.id] ?: return; if (s.land.hill(p)) return; val col = g.townColor(s.house(k.home)?.color ?: return); val a = g.turns[k.id] ?: 0f; val u = g.cam.scale; val w = g.clock * 9f + k.id
        c.save(); c.translate(g.x(p), g.y(p)); c.rotate(Math.toDegrees(a.toDouble()).toFloat()); c.scale(1.3f * u, 1.3f * u)
        val lean = if (k.stopped) 0f else sin(w) * .5f
        fill.color = g.alpha(INK, .18f); c.drawOval(-7f, -1.4f, 8.6f, 5.4f, fill)
        line(c, -7f, 0f, 7f, 0f, 1.7f, g.mix(INK, g.ground, .15f)); line(c, 3.8f, -3.2f, 3.8f, 3.2f, 1.3f, g.mix(INK, g.ground, .15f))
        if (!k.stopped) { oval(c, -.6f, lean, 2.2f, 3.8f, g.mix(col, INK, .25f)); disc(c, .4f, lean, 2.7f, col); disc(c, .9f, lean, 1.1f, g.mix(col, PAPER, .45f)) }
        if (k.loaded && g.pinFlies.none { it.car == k.id }) { disc(c, -5.4f, 0f, 3.1f, INK); disc(c, -5.4f, 0f, 2.6f, PAPER) }
        c.restore()
    }
    /** Damier d'un taxi, le long de ses flancs ; et le toit de son garage. */
    fun checker(c: Canvas, l: Float, t: Float, r: Float, n: Int, z: Float) { fill.color = INK; val w = (r - l) / n; for (i in 0 until n) c.drawRect(l + i * w, t + (i % 2) * z, l + (i + 1) * w, t + (i % 2 + 1) * z, fill) }

    // ================================================================ fete et heure de pointe
    /** Ce batiment est en fete, ou c'est l'heure de pointe de sa couleur : de 0 a 1. */
    fun lively(m: Manners, b: Shop): Float {
        val on = m.q.shop == b.id || m.q.color == b.color && m.kind == Trait.POINTE; val k = lively.getOrPut(b.id) { floatArrayOf(0f, 0f) }
        if (k[1] != g.clock) { k[1] = g.clock; k[0] += ((if (on) 1f else 0f) - k[0]) * min(1f, g.frame * 5f) }; return k[0]
    }
    /** Autour d'un batiment : guirlandes et confettis d'une fete, rayons d'une heure de pointe. */
    fun crowds(c: Canvas, s: Sim) {
        val m = kind(s) ?: return; if (m.kind != Trait.FETE && m.kind != Trait.POINTE) return; val u = g.cam.scale
        for (b in s.state.shops) {
            val z = lively(m, b); if (z < .02f) continue; val px = g.x(b.body); val py = g.y(b.body)
            if (m.kind == Trait.FETE) {
                // Ampoules qui courent autour du toit.
                for (i in 0 until 20) { val q = around(i / 20f, 40f); val lit = (i + (g.clock * 5f).toInt()) % 3 == 0; disc(c, px + q.x * u * z, py + q.y * u * z, (if (lit) 3.4f else 2.3f) * u, if (lit) BULB else g.mix(BULB, g.ground, .45f)) }
                confetti(c, px, py, b.id, z)
            } else {
                val col = g.townColor(b.color); stroke.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 12) { val a = i * PI.toFloat() / 6 + g.clock * .25f; val r0 = 45f + 2.4f * g.beat(); val r1 = r0 + (if (i % 2 == 0) 9f else 5.5f) * z; stroke.strokeWidth = 3.2f * u; stroke.color = g.alpha(col, z); c.drawLine(px + cos(a) * r0 * u, py + sin(a) * r0 * u, px + cos(a) * r1 * u, py + sin(a) * r1 * u, stroke) }
            }
        }
    }
    private fun confetti(c: Canvas, px: Float, py: Float, id: Int, z: Float) {
        val u = g.cam.scale
        for (i in 0 until 14) { val t = (g.clock * .45f + i * .37f) % 1f; val a = i * 2.4f + id; val r = (30f + 44f * t) * z; val h = -26f * sin(PI.toFloat() * t)
            c.save(); c.translate(px + cos(a) * r * u, py + (sin(a) * r + h) * u); c.rotate(a * 57f + g.clock * 200f); fill.color = g.alpha(LINE_COLORS[Sim.TOWN[i % 5]], min(1f, 3f * (1f - t)) * z); c.drawRect(-2.6f * u, -1.5f * u, 2.6f * u, 1.5f * u, fill); c.restore() }
    }
    private val lively = HashMap<Int, FloatArray>()
    /** Par-dessus la maquette : ce qui n'a pas de volume. */
    fun above(c: Canvas, s: Sim) {
        val m = kind(s) ?: return
        calls(c, s); if (m.kind == Trait.CHAT) for (b in m.q.beasts) m.beast(b).let { (p, _, low) -> if (low > .9f) dreams(c, p, 8f) }
        if (m.kind == Trait.FETE) for (b in s.state.shops) { val z = lively(m, b); if (z > .02f) confetti(c, g.x(b.body), g.y(b.body) - 20f * g.cam.scale, b.id, z) } else crowds(c, s)
        sky(c, s)
    }
    /** Point du tour d'un carre, t de 0 a 1. */
    fun around(t: Float, h: Float): V2 { val q = t.mod(1f) * 4f; val i = q.toInt(); val f = (q - i) * 2 - 1; return when (i) { 0 -> V2(f * h, -h); 1 -> V2(h, f * h); 2 -> V2(-f * h, h); else -> V2(-h, -f * h) } }

    // ================================================================ ciel et compteur
    private fun hash(i: Int, k: Float) = (sin(i * k) * 43758.547f).let { it - kotlin.math.floor(it) }
    /** Neige ou pluie, devant tout le reste. */
    fun sky(c: Canvas, s: Sim) {
        val m = kind(s) ?: return; val z = m.q.fall; if (z < .02f) return; val w = g.width.toFloat(); val h = g.height.toFloat(); val dp = g.dp
        if (m.kind == Trait.NEIGE) for (i in 0 until 90) {
            val far = hash(i, 12.9f); val v = .045f + .05f * far; val y = (hash(i, 78.2f) + g.clock * v).mod(1.06f) * h - 10f * dp; val x = (hash(i, 37.7f) * w + 14f * dp * sin(g.clock * (.6f + far) + i) + g.clock * 6f * dp).mod(w)
            // Sur un fond clair, chaque flocon garde un liseré d'ombre.
            if (g.night < .5f) { fill.color = g.alpha(0xFF8FA3B8.toInt(), .3f * z); c.drawCircle(x, y + .7f * dp, (1.7f + 1.9f * far) * dp, fill) }
            fill.color = g.alpha(snow, (.6f + .4f * far) * z); c.drawCircle(x, y, (1.3f + 1.9f * far) * dp, fill) }
        if (m.kind == Trait.MOUSSON) {
            fill.color = g.alpha(STORM, .1f * z); c.drawRect(0f, 0f, w, h, fill); stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = 1.5f * dp; val tint = g.mix(g.waterNow, if (g.night > .5f) PAPER else STORM, .55f)
            for (i in 0 until 70) { val far = hash(i, 12.9f); val y = (hash(i, 78.2f) + g.clock * (1.1f + .5f * far)).mod(1.1f) * h - 30f * dp; val x = (hash(i, 37.7f) * w - y * .16f).mod(w); val l = (12f + 12f * far) * dp; stroke.color = g.alpha(tint, (.3f + .35f * far) * z); c.drawLine(x, y, x - l * .16f, y + l, stroke) }
        }
    }
    /** Ce que la saison laisse tomber sur la maquette, par bouffees : flocons, petales ou feuilles. */
    fun drift(c: Canvas, s: Sim) {
        val z = ((sin(g.clock * .15f) + .15f) * 2f).coerceIn(0f, 1f) * ((g.depth - .5f) * 2f).coerceIn(0f, 1f); if (z < .02f || (kind(s)?.q?.fall ?: 0f) > .02f) return
        val e = g.season(s); val w = g.width.toFloat(); val h = g.height.toFloat(); val dp = g.dp
        if (e.snow > .3f) for (i in 0 until 44) {
            val far = hash(i, 12.9f); val y = (hash(i, 78.2f) + g.clock * (.045f + .05f * far)).mod(1.06f) * h - 10f * dp; val x = (hash(i, 37.7f) * w + 14f * dp * sin(g.clock * (.6f + far) + i) + g.clock * 6f * dp).mod(w)
            fill.color = g.alpha(snow, (.5f + .4f * far) * z * e.snow); c.drawCircle(x, y, (1.1f + 1.7f * far) * dp, fill) }
        val gold = e.gold > .3f; val k = if (gold) e.gold else e.bloom
        if (k > .3f) for (i in 0 until if (gold) 20 else 26) {
            val far = hash(i, 12.9f); val t = g.clock * (.05f + .04f * far); val y = (hash(i, 78.2f) + t).mod(1.08f) * h - 14f * dp; val x = (hash(i, 37.7f) * w + 26f * dp * sin(g.clock * (.5f + .5f * far) + i) + g.clock * 13f * dp).mod(w)
            val r = (if (gold) 3.1f else 2.1f) * (.7f + .6f * far) * dp; val turn = sin(g.clock * (1.3f + far) + i * 2f)
            c.save(); c.rotate(40f * turn + i * 47f, x, y); fill.color = g.alpha(if (gold) GameView.FALL[i % 3] else if (i % 3 == 0) 0xFFF7E3E3.toInt() else 0xFFEDB6C2.toInt(), .85f * z * k); c.drawOval(x - r, y - r * (.3f + .3f * abs(turn)), x + r, y + r * (.3f + .3f * abs(turn)), fill); c.restore() }
    }
    /** Le caractere de la ville sous le compteur : vif quand il agit. */
    fun mark(c: Canvas, s: Sim) {
        val m = kind(s) ?: return; val q = m.q; val x = g.side + 18 * g.dp; val y = 78 * g.dp; val peak = m.kind == Trait.POINTE
        val on = when (m.kind) {
            Trait.NEIGE -> q.fall; Trait.MOUSSON -> max(q.fall, q.flood); Trait.LEVIS, Trait.CARAVANE -> if (q.s >= 0f) 1f else 0f; Trait.FETE -> if (q.shop >= 0) 1f else 0f
            Trait.VACHE, Trait.CHAT -> if (q.beasts.any { it.up < 0f }) 1f else 0f; Trait.POINTE -> if (q.color >= 0) 1f else 0f; else -> 1f }
        val col = if (peak) (if (q.color >= 0) q.color else q.next).let { if (it < 0) g.ink else g.mix(g.townColor(it), g.ink, .1f) } else g.ink
        shown += (on - shown) * min(1f, g.frame * 5f)
        Picto.draw(c, sign(m.kind), x, y, 24 * g.dp * (1f + .16f * g.bounce(g.clock - told)), g.alpha(col, if (peak) .6f + .4f * shown else .3f + .7f * shown))
    }
    private var shown = 0f; private var told = -9f
    fun start() { shown = 0f; told = -9f; lively.clear(); gates.clear() }

    fun react(s: Sim, e: Event, t: Float) {
        told = t
        when (e) {
            is Event.Festive -> s.shop(e.shop)?.let { b -> g.hit(b.id, t, .2f); for (i in 0..2) g.rings += GameView.Ring(b.body, t + i * Conductor.GRID, if (i == 1) BULB else g.townColor(b.color), 90f + 20f * i); g.buzzAt(t, HapticFeedbackConstants.CONFIRM) }
            is Event.Peak -> { for (b in s.state.shops) if (b.color == e.color) { g.hit(b.id, t, .16f); g.rings += GameView.Ring(b.body, t, g.townColor(b.color), 96f) }; g.buzzAt(t, HapticFeedbackConstants.CONFIRM) }
            is Event.Passing -> g.buzzAt(t, HapticFeedbackConstants.CLOCK_TICK)
            is Event.Shooed -> { s.state.habit?.beasts?.firstOrNull { it.id == e.id }?.let { b -> g.rings += GameView.Ring(s.manners!!.beast(b).first, g.clock, PAPER, 46f) }; g.buzz(HapticFeedbackConstants.CONFIRM); g.store.tips = g.store.tips or SHOO }
            else -> Unit
        }
    }
    /** Le doigt touche une bete : elle s'en va. */
    fun down(s: Sim, p: V2) = s.manners?.shoo(p, max(26f, g.reach() * .9f)) == true
    /** Premiere lecon de la ville. */
    fun hint(s: Sim): GameView.Hint? {
        val m = kind(s) ?: return null
        if (g.store.tips and SHOO == 0) m.q.beasts.firstOrNull { it.up < 0f && it.t > Manners.WALK }?.let { return GameView.Hint(g.eye(m.beast(it).first), null) }
        // Un garage de taxis attend sa rue.
        if (m.kind == Trait.TAXI && s.roadsFree() > 3) s.state.houses.firstOrNull { it.color == CAB && !s.net.touches(it.cell) }?.let { h ->
            s.net.nodes.filter { it !in s.net.dead }.minByOrNull { Cell.pos(it).dist(h.pos) }?.let { return GameView.Hint(g.eye(h.pos), g.eye(Cell.pos(it))) } }
        return null
    }

    companion object {
        /** Taxis et garages : creme a damier, ni la couleur d'un quartier ni celle d'une rue. */
        const val CABS = 0xFFF3E6C6.toInt()
        const val BULB = 0xFFF0BE4A.toInt()
        const val RED = 0xFFC4452F.toInt()
        const val MARIGOLD = 0xFFDD8A2E.toInt()
        private const val STORM = 0xFF33506A.toInt()
        private const val SHOO = 67108864
    }
}
