package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import com.demalet.minitransport.GameView.Companion.INK
import com.demalet.minitransport.GameView.Companion.PAPER
import com.demalet.minitransport.core.*
import kotlin.math.*

/** Dessin et gestes des villes d'eau, au nom de la vue : quais, palais, lieux, courant, pontons et bateaux. */
internal class Canals(private val g: GameView) {
    private val fill get() = g.fill
    private val stroke get() = g.stroke
    private val box = RectF()
    /** Une seule eau, celle de la lagune comme celle des canaux. */
    val sea get() = g.mix(g.waterNow, 0xFF6FAEC2.toInt(), lerp(.6f, .36f, g.night))
    val stone get() = g.mix(g.mix(g.ground, INK, .3f), 0xFF14161A.toInt(), g.night * .8f)
    private val pave get() = g.mix(g.mix(g.ground, INK, .1f), g.mix(g.ground, PAPER, .13f), g.night)
    /** Un passant : un point a la couleur de sa maison. */
    fun crowd(k: Int) = g.mix(g.townColor(k), INK, .2f * (1f - g.night))

    val shore = Shore()
    fun start() { shore.reset(); look = -1; hops.clear(); glows.clear(); shells.clear(); joined.clear(); met = null; told = -9f; ice.fill(0f); mud = 0f; moodOf = -1; beds = emptyList(); dry.rewind(); ripples = emptyList(); rippleOf = null; born.clear(); zone = 0f; zoneOf = -1; bestKey = -1 }
    private val born = HashMap<Int, Float>()
    fun pop(id: Int, t: Float): Float {
        val b = g.births[id] ?: born.getOrPut(id) { if (g.clock - g.opened < .1f) -9f else g.clock }
        if (g.clock < b) return 0f
        var z = g.spring((g.clock - b) / t); for (e in g.hits) if (e.station == id) z *= 1f + e.amp * g.bounce(g.clock - e.t0); return max(0f, z)
    }
    private inline fun at(c: Canvas, p: V2, deg: Float, z: Float, dx: Float = 0f, dy: Float = 0f, draw: () -> Unit) {
        c.save(); c.translate(g.x(p) + dx * g.cam.scale, g.y(p) + dy * g.cam.scale); c.rotate(deg); c.scale(z * g.cam.scale, z * g.cam.scale); draw(); c.restore()
    }
    private fun deg(d: V2) = g.cam.turn(d).let { Math.toDegrees(atan2(it.y, it.x).toDouble()).toFloat() }
    private fun rect(c: Canvas, l: Float, t: Float, r: Float, b: Float, k: Float, col: Int) { fill.color = col; if (k > 0f) c.drawRoundRect(l, t, r, b, k, k, fill) else c.drawRect(l, t, r, b, fill) }
    private fun disc(c: Canvas, x: Float, y: Float, r: Float, col: Int) { fill.color = col; c.drawCircle(x, y, r, fill) }
    private fun lit(col: Int, a: Float): Int { val k = cos(Math.toRadians((a + 125f).toDouble())).toFloat(); return if (k > 0) g.mix(col, PAPER, .26f * k) else g.mix(col, INK, -.3f * k) }
    /** Pans de toit : chaque forme n'est tracee qu'une fois, puis reprise telle quelle. */
    private val faces = HashMap<Int, Pair<FloatArray, Path>>()
    private fun face(c: Canvas, col: Int, vararg q: Float) {
        val h = q.contentHashCode(); var e = faces[h]
        if (e == null || !e.first.contentEquals(q)) { if (faces.size > 800) faces.clear(); val p = Path(); for (k in q.indices step 2) if (k == 0) p.moveTo(q[0], q[1]) else p.lineTo(q[k], q[k + 1]); p.close(); e = q to p; faces[h] = e }
        fill.color = col; c.drawPath(e.second, fill) }
    /** Toit a quatre pans, le faitage dans le sens de la longueur ; gable : deux pans seulement. */
    private fun roof(c: Canvas, l: Float, t: Float, r: Float, b: Float, col: Int, a: Float, gable: Boolean = false) {
        val w = r - l; val h = b - t; val k = if (gable) 0f else min(w, h) / 2
        if (h > w) { val m = (l + r) / 2; face(c, lit(col, a), r, t, r, b, m, b - k, m, t + k); face(c, lit(col, a + 180f), l, t, l, b, m, b - k, m, t + k)
            if (!gable) { face(c, lit(col, a + 90f), r, b, l, b, m, b - k); face(c, lit(col, a - 90f), l, t, r, t, m, t + k) } }
        else { val m = (t + b) / 2; face(c, lit(col, a + 90f), l, b, r, b, r - k, m, l + k, m); face(c, lit(col, a - 90f), l, t, r, t, r - k, m, l + k, m)
            if (!gable) { face(c, lit(col, a), r, t, r, b, r - k, m); face(c, lit(col, a + 180f), l, t, l, b, l + k, m) } }
    }

    // ================================================================ la ville, de l'eau vers le ciel
    fun world(c: Canvas, s: Sim) {
        breathe(s); waters(c, s, true)
        g.drawGrove(c, s)
        val fresh = g.paving(c, s)
        for (k in s.state.highways) if ((g.drag as? GameView.Drag.Way)?.old != k || !g.moved) Cell.ends(k).let { (a, b) -> vault(c, Cell.pos(a), Cell.pos(b), g.wayGrown(k)) }
        canals(c, s, fresh); ripple(c, s); held(c, s); stream(c, s); g.basinsOf(c, s)
        for (p in s.state.piers) if ((g.drag as? GameView.Drag.Pier)?.id != p.id || !g.moved) pier(c, s, p)
        for (h in s.state.houses) palace(c, s, h)
        for (b in s.state.shops) place(c, s, b)
        for (v in s.state.vapos) if ((g.drag as? GameView.Drag.Vapo)?.id != v.boat.id || !g.moved) g.poses[v.boat.id]?.let { boat(c, s, v, g.x(it), g.y(it), g.turns[v.boat.id] ?: 0f, g.cam.scale * pop(v.boat.id, .4f), under(s, v.boat)) }
        for ((n, d) in s.lagoon!!.spans()) footbridge(c, Cell.pos(n), d)
        for (k in s.state.highways) if ((g.drag as? GameView.Drag.Way)?.old != k || !g.moved) Cell.ends(k).let { (a, b) -> portals(c, Cell.pos(a), Cell.pos(b), g.wayGrown(k)) }
        way(c, s)
        walkers(c, s)
        g.drawBeams(c, s)
        g.drawRings(c); queues(c, s); alarms(c, s)
        above(c, s)
    }
    /** Part cachee d'un bateau : 1 sous la voute d'un canal couvert, 0 a l'air libre. */
    fun under(s: Sim, k: Car): Float {
        if (k.stopped || k.i + 1 >= k.way.size || !s.net.fast(k.way[k.i], k.way[k.i + 1])) return 0f
        val p = g.poses[k.id] ?: return 0f
        return g.ease(12f, 26f, min(p.dist(Cell.pos(k.way[k.i])), p.dist(Cell.pos(k.way[k.i + 1]))))
    }
    /** Ce que le geste montre : canal couvert tendu, quartier d'un ponton, vaporetto tenu. Dessine aussi par-dessus la maquette. */
    fun way(c: Canvas, s: Sim) { (g.drag as? GameView.Drag.Way)?.let { d -> if (g.moved) { val a = Cell.pos(d.from); val b = g.wayEnd(s, g.finger)?.let { Cell.pos(it) } ?: g.finger; vault(c, a, b, 1f); portals(c, a, b, 1f) } } }
    fun above(c: Canvas, s: Sim) { reach(c, s); fireworks(c); carried(c, s); note(c) }

    /** Les bras d'eau et la mer, bordes d'un quai de pierre. */
    private fun waters(c: Canvas, s: Sim, rim: Boolean) {
        stroke.strokeCap = Paint.Cap.ROUND
        if (rim) { stroke.color = stone; for (r in s.land.rivers) { g.keep(r.open); g.band(c, r.open, r.width + 7f) }; stroke.strokeWidth = 7f; for (l in s.land.open) g.area(c, l, stroke) }
        val col = sea; stroke.color = col; for (r in s.land.rivers) g.band(c, r.open, r.width)
        fill.color = col; for (l in s.land.open) g.area(c, l, fill)
    }
    /** Rides : de courts traits qui respirent, au large des rives ; portes par le vent ou par le fleuve, ils filent dans son sens. */
    private var ripples = emptyList<V2>(); private var rippleOf: Sim? = null
    private fun ripple(c: Canvas, s: Sim) {
        if (rippleOf !== s) { rippleOf = s; val w = s.basins!!.cells; val r = kotlin.random.Random(s.state.layout); ripples = w.filter { it + 1 in w && it - 1 in w && it + 64 in w && it - 64 in w && r.nextFloat() < .34f }.map { Cell.pos(it) + V2(r.nextFloat() * 24f - 12f, r.nextFloat() * 24f - 12f) } }
        val q = s.currents!!; val wind = q.awake && q.kind == Water.VENT; val u = g.cam.scale
        if (!wind) { stroke.strokeWidth = 1.6f * u
            for ((i, p) in ripples.withIndex()) { if (q.drift(Cell.of(p)) != null) continue; val a = g.clock * .55f + i * 2.4f; val z = .5f + .5f * sin(a); val o = p + V2(5f * sin(a * .4f), 0f); val w = V2(4f + 7f * z, 0f); stroke.color = g.alpha(PAPER, .08f + .2f * z * (1f - .5f * g.night)); c.drawLine(g.x(o - w), g.y(o - w), g.x(o + w), g.y(o + w), stroke) } }
        for ((p, d, z) in gusts(s)) { val w = d * (if (wind) 13f else 5.6f); stroke.color = g.alpha(PAPER, (if (wind) .55f else .85f) * z * (1f - .35f * g.night)); stroke.strokeWidth = (if (wind) 1.8f else 2.8f) * u
            if (wind) c.drawLine(g.x(p - w), g.y(p - w), g.x(p + w), g.y(p + w), stroke)
            else { val t = p + w; val n = d.perp() * 6.6f; for (k in intArrayOf(-1, 1)) { val b = p - w + n * k.toFloat(); c.drawLine(g.x(b), g.y(b), g.x(t), g.y(t), stroke) } } }
    }
    /** Souffles du vent et filets du fleuve : place, sens, force. */
    private var blown = emptyList<V2>(); private var blownOf: Any? = null
    fun gusts(s: Sim): List<Triple<V2, V2, Float>> {
        val q = s.currents!!; if (!q.awake || q.kind != Water.VENT && q.kind != Water.FLEUVE) return emptyList()
        val wind = q.kind == Water.VENT; val blow = s.wind()
        if (blownOf !== s) { blownOf = s; blown = s.basins!!.cells.filter { (it % 64 * 7 + it / 64 * 5) % (if (wind) 4 else 3) == 0 }.map(Cell::pos) }
        return blown.mapIndexedNotNull { i, p -> val d = if (wind) blow else q.drift(Cell.of(p)) ?: return@mapIndexedNotNull null
            val t = (g.clock * (if (wind) .5f else .34f) + i * .381f) % 1f; val o = p + d * ((t - .5f) * 56f)
            if (!s.land.water(o + d * 14f) || !s.land.water(o - d * 14f)) null else Triple(o, d, sin(PI.toFloat() * t)) }
    }

    // ---------------------------------------------------------------- canaux
    private fun canals(c: Canvas, s: Sim, fresh: List<Int>) {
        val now = s.state.roads.toHashSet(); val key = s.net.version * 1000L + fresh.size; val bed = g.asphalt
        if (key != g.asphaltKey) {
            g.asphaltKey = key; bed.rewind(); val skip = fresh.toHashSet()
            for (n in s.net.nodes) {
                val p = Cell.pos(n); val near = s.net.around(n).filter { val e = Cell.key(n, it); e in now && e !in skip }
                fun mid(m: Int) = p + (Cell.pos(m) - p) * .5f
                if (near.size == 1 || near.size > 2) for (m in near) mid(m).let { bed.moveTo(p.x, p.y); bed.lineTo(it.x, it.y) }
                for (i in near.indices) for (j in i + 1 until near.size) { val u = mid(near[i]); val v = mid(near[j]); bed.moveTo(u.x, u.y); bed.quadTo(p.x, p.y, v.x, v.y) }
            }
        }
        // Un troncon neuf s'ouvre depuis son milieu, puis l'eau y entre.
        fun grown(k: Int, w: Float) { val (i, j) = Cell.ends(k); val p = Cell.pos(i); val q = Cell.pos(j); val x = (g.clock - g.laid.getValue(k)) / .26f; val m = (p + q) * .5f; val h = (q - p) * (.5f * min(1f, x * 2f)); g.band(c, listOf(m - h, m + h), w * g.spring(x)) }
        stroke.strokeCap = Paint.Cap.ROUND
        // Une seule rive pour toute l'eau ; ce qu'elle ne compte pas encore se pose dessus.
        val whole = shore.of(s, fresh.isEmpty())
        if (whole != null) {
            val late = s.state.roads.filter { it !in whole.roads }; fun add(w: Float) { for (k in late) if (k in fresh) grown(k, w) else Cell.ends(k).let { (a, b) -> g.band(c, listOf(Cell.pos(a), Cell.pos(b)), w) } }
            stroke.color = stone; stroke.strokeWidth = 7f; g.world(c) { c.drawPath(whole.water, stroke) }; add(30f)
            waters(c, s, false); g.world(c) { c.drawPath(whole.water, fill) }; add(23f); return
        }
        stroke.color = stone; stroke.strokeWidth = 30f; g.world(c) { c.drawPath(bed, stroke) }; for (k in fresh) grown(k, 30f)
        waters(c, s, false)
        stroke.color = sea; stroke.strokeWidth = 23f; g.world(c) { c.drawPath(bed, stroke) }; for (k in fresh) grown(k, 23f)
    }
    // ---------------------------------------------------------------- l'eau qui court, l'eau prise
    /** Trace lisse de chaque canal qui court. */
    private var tracks = emptyList<Track>(); private var tracksOf: Any? = null
    fun tracks(s: Sim): List<Track> {
        val l = s.currents!!.also { it.ready() }.streams; if (l === tracksOf) return tracks; tracksOf = l
        tracks = l.map { w -> val p = w.map(Cell::pos); val o = arrayListOf(p[0]); for (i in 1 until p.size - 1) { val a = (p[i - 1] + p[i]) * .5f; val b = (p[i] + p[i + 1]) * .5f; for (t in 0..4) { val u = t / 4f; o += a * ((1 - u) * (1 - u)) + p[i] * (2 * u * (1 - u)) + b * (u * u) } }; o += p.last(); Track(o) }
        return tracks
    }
    private var arrows = FloatArray(0)
    /** Chevrons au fil de l'eau : on lit le sens du courant d'un coup d'oeil. Des segments simples, que la carte graphique trace d'un coup. */
    private fun stream(c: Canvas, s: Sim) {
        val l = tracks(s); if (l.isEmpty()) return; val go = (g.clock * 34f) % 30f; var n = 0
        val most = l.sumOf { (it.length / 30f).toInt() + 2 } * 8; if (arrows.size < most) arrows = FloatArray(most)
        fun line(x: Float, y: Float, u: Float, v: Float) { arrows[n++] = x; arrows[n++] = y; arrows[n++] = u; arrows[n++] = v }
        for (t in l) { var m = go; while (m < t.length - 3f) { if (m > 3f) { val p = t.at(m); val d = t.dir(m); val w = d.perp() * 4.6f; val a = p + d * 3.4f; val b = p - d * 1.6f; line(b.x + w.x, b.y + w.y, a.x, a.y); line(b.x - w.x, b.y - w.y, a.x, a.y) }; m += 30f } }
        stroke.strokeCap = Paint.Cap.ROUND; stroke.color = g.mix(sea, PAPER, .84f - .24f * g.night); stroke.strokeWidth = 2.4f; g.world(c) { c.drawLines(arrows, 0, n, stroke) }
    }
    /** Avance du gel ou des nenuphars en chaque carreau, et de la vase partout a la fois. */
    val ice = FloatArray(4096); var mud = 0f; private set
    private var moodOf = -1; private val dry = Path(); private var beds = emptyList<Pair<V2, V2>>()
    /** Bancs de vase de la maree en cours, gardes tant que ni les canaux ni la maree ne changent. */
    fun bank(s: Sim): List<Pair<V2, V2>> {
        val key = s.net.version * 31 + s.currents!!.mood
        if (key != moodOf && s.currents!!.low) { moodOf = key; beds = s.state.roads.mapNotNull { k -> val (a, b) = Cell.ends(k); silt(s, a, b) }; dry.rewind(); for ((x, y) in beds) { dry.moveTo(x.x, x.y); dry.lineTo(y.x, y.y) } }
        return beds
    }
    /** Maisons que l'eau longe deja : la suivante sursaute quand un canal la rejoint. */
    private val joined = HashSet<Int>()
    fun breathe(s: Sim) {
        val q = s.currents!!; q.ready(); val k = min(1f, g.frame * 1.1f); mud += ((if (q.low) 1f else 0f) - mud) * k
        if (q.kind == Water.GEL || q.kind == Water.LOTUS) for (n in s.net.nodes) { val v = ice[n] + ((if (q.held[n]) 1f else 0f) - ice[n]) * k; ice[n] = if (v < .004f) 0f else v }
        for (h in s.state.houses) if (s.lagoon!!.gates(h).isEmpty()) joined -= h.id else if (joined.add(h.id) && g.clock - g.opened > .3f && !g.demo) { g.hit(h.id, g.clock, .3f); s.events += Event.Joined(h.id, h.pos.x) }
    }
    fun mudColor() = g.mix(g.mix(g.ground, 0xFF8A7352.toInt(), .62f), INK, .25f * g.night)
    /** Contour irregulier d'une plaque de glace, retenu par les rives. */
    private val floes = HashMap<Int, FloatArray>(); private var floesOf: Any? = null
    fun floe(s: Sim, n: Int): FloatArray {
        if (floesOf !== s) { floesOf = s; floes.clear() }
        return floes.getOrPut(n) { val p = Cell.pos(n); val o = FloatArray(16)
            for (i in 0..7) { val a = i * .7854f + (n * 31 + i * 17) % 10 * .04f; val d = V2(cos(a), sin(a)); val most = 19f + (n * 13 + i * 29) % 9
                var r = 9f; if (s.net.open(n)) { r = 6f; while (r < most && s.land.water(p + d * (r + 2f))) r += 2f }; o[2 * i] = p.x + d.x * r; o[2 * i + 1] = p.y + d.y * r }
            o }
    }
    /** Part d'un troncon mort que la vase prend : ni le bras d'eau ou il debouche, ni le canal qui court. */
    private fun silt(s: Sim, a: Int, b: Int): Pair<V2, V2>? {
        if (s.currents!!.runs(a, b) != 0) return null
        val p = Cell.pos(a); val q = Cell.pos(b); val x = s.currents!!.still(a); val y = s.currents!!.still(b)
        val l = (0..12).map { it / 12f }.filter { t -> val m = p + (q - p) * t; !s.land.water(m, 9f) && (x || m.dist(p) > 20f) && (y || m.dist(q) > 20f) }
        return if (l.isEmpty()) null else p + (q - p) * l.first() to p + (q - p) * l.last()
    }
    private val slab = Path()
    private fun held(c: Canvas, s: Sim) {
        val q = s.currents!!
        when (q.kind) {
            Water.MAREE -> if (mud > .01f) {
                bank(s)
                stroke.strokeCap = Paint.Cap.ROUND; stroke.color = g.alpha(mudColor(), min(1f, mud * 3f)); stroke.strokeWidth = 23f; g.world(c) { c.drawPath(dry, stroke) }
                stroke.color = sea; stroke.strokeWidth = lerp(23f, 6f, mud); g.world(c) { c.drawPath(dry, stroke) }
            }
            Water.GEL -> { slab.rewind(); for (n in s.net.nodes) { val k = ice[n]; if (k < .03f) continue; val o = floe(s, n); val p = Cell.pos(n); for (i in 0..7) { val x = p.x + (o[2 * i] - p.x) * k; val y = p.y + (o[2 * i + 1] - p.y) * k; if (i == 0) slab.moveTo(x, y) else slab.lineTo(x, y) }; slab.close() }
                g.world(c) { fill.color = g.alpha(g.mix(PAPER, 0xFFBFDCE6.toInt(), .35f), .78f); c.drawPath(slab, fill); stroke.color = g.alpha(PAPER, .9f); stroke.strokeWidth = 1.2f; c.drawPath(slab, stroke) } }
            Water.LOTUS -> for (n in s.net.nodes) { val k = ice[n]; if (k < .03f) continue; val u = g.cam.scale
                for ((i, v) in pads(n).withIndex()) { val (p, r) = v; val z = r * k * u; disc(c, g.x(p) + u, g.y(p) + 1.4f * u, z, g.alpha(INK, .15f)); disc(c, g.x(p), g.y(p), z, g.mix(0xFF6E9A5B.toInt(), INK, .12f * (i % 2) + .3f * g.night))
                    if (i == 0 && n % 3 == 0) { disc(c, g.x(p), g.y(p), z * .52f, g.mix(0xFFD98FA6.toInt(), INK, .2f * g.night)); disc(c, g.x(p), g.y(p), z * .22f, PAPER) } } }
            else -> Unit
        }
    }
    /** Nenuphars d'un carreau : place et rayon. */
    fun pads(n: Int): List<Pair<V2, Float>> = (0..3).map { i -> val a = (n * 7 + i * 19) % 63 * .1f; Cell.pos(n) + V2(cos(a), sin(a)) * (3f + i * 4.6f % 9f) to 3.4f + (n + i) % 3 * .7f }
    private fun footbridge(c: Canvas, p: V2, d: V2) = at(c, p, deg(d), 1f) {
        rect(c, -19f, -5f, 19f, 9f, 1f, g.alpha(INK, .16f))
        rect(c, -20f, -5.5f, 20f, 5.5f, 1.4f, stone); rect(c, -19f, -3.6f, 19f, 3.6f, 0f, g.mix(g.ground, PAPER, .5f * (1f - g.night) + .1f))
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = g.alpha(stone, .7f); stroke.strokeWidth = 1.1f; for (i in intArrayOf(-3, -2, 2, 3)) c.drawLine(i * 4.6f, -3.6f, i * 4.6f, 3.6f, stroke); stroke.strokeCap = Paint.Cap.ROUND
    }

    // ---------------------------------------------------------------- canal couvert
    /** Une voute sous la ville : son trace en pointilles, et des puits de lumiere. */
    private fun vault(c: Canvas, a: V2, b: V2, k: Float) {
        val l = a.dist(b) * k; if (l < 2f) return; val d = (b - a).unit(); val n = d.perp()
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = g.mix(g.ground, INK, .13f); g.band(c, listOf(a, a + d * l), 25f)
        stroke.color = g.alpha(stone, .9f); var m = 6f
        while (m < l - 4f) { for (q in intArrayOf(-1, 1)) g.band(c, listOf(a + d * m + n * (q * 13f), a + d * min(l, m + 9f) + n * (q * 13f)), 2.6f); m += 17f }
        stroke.strokeCap = Paint.Cap.ROUND
        m = 42f; while (m < l - 30f) { val q = a + d * m; disc(c, g.x(q), g.y(q), 7.4f * g.cam.scale, stone); disc(c, g.x(q), g.y(q), 5f * g.cam.scale, sea); m += 40f }
    }
    private fun portals(c: Canvas, a: V2, b: V2, k: Float) {
        for ((p, d) in listOf(a to (b - a).unit(), a + (b - a) * k to (a - b).unit())) at(c, p, deg(d), 1f) {
            rect(c, -13f, -11.5f, 14f, 11.5f, 8f, sea)
            rect(c, 10f, -19f, 23f, 19f, 2.5f, g.mix(stone, INK, .25f)); rect(c, 11.6f, -17.4f, 21.4f, 17.4f, 1.4f, g.mix(PAPER, g.ground, .35f + .4f * g.night)); rect(c, 9f, -11f, 15.5f, 11f, 2f, INK)
            if (g.tool == 3) { disc(c, -1f, 0f, 9f, g.hueOf(2)); disc(c, -1f, 0f, 4f, PAPER) }
        }
    }

    // ---------------------------------------------------------------- palais et lieux
    /** Un palais et son quai : l'eau passe devant, les passants y attendent. */
    private fun palace(c: Canvas, s: Sim, h: House) {
        val z = pop(h.id, .5f); if (z <= 0f) return
        val a = g.face(h); val col = g.townColor(h.color); val wet = s.lagoon!!.gates(h).isNotEmpty()
        at(c, h.pos, a, z) { rect(c, -4f, -17f, if (wet) 28.5f else 23f, 17f, 2f, stone); rect(c, -4f, -15.2f, if (wet) 26.6f else 21.2f, 15.2f, 1f, pave) }
        at(c, h.pos, a, z, 4f, 5f) { rect(c, -22f, -18f, -3f, 18f, 1.5f, g.alpha(INK, .2f)) }
        at(c, h.pos, a, z) {
            rect(c, -23.6f, -19.6f, -1.4f, 19.6f, 2.4f, g.ground); roof(c, -22f, -18f, -3f, 18f, col, a)
            for (q in intArrayOf(-1, 1)) { disc(c, -16.5f, q * 9f, 1.9f, g.mix(col, INK, .4f)); if (wet) { disc(c, 27.5f, q * 14.6f, 2.7f, PAPER); disc(c, 27.5f, q * 14.6f, 1.4f, col) } }
        }
    }
    /** Un lieu par couleur, ferme par sa darse et son parvis : on sait ou vont les passants. */
    private fun place(c: Canvas, s: Sim, b: Shop) {
        val z = pop(b.id, .55f); if (z <= 0f) return
        val a = deg(b.way); val col = g.townColor(b.color)
        if (!shore.holds(s, b)) at(c, b.pos, a, 1f) { rect(c, -9f, -29f, 26f, 29f, 3f, stone); rect(c, -5.5f, -25.5f, 26f, 25.5f, 1.5f, sea) }
        for (to in s.net.around(b.cell)) if (!s.net.fast(b.cell, to)) { stroke.strokeCap = Paint.Cap.BUTT; stroke.color = sea; g.band(c, listOf(b.pos + b.way * 6f, b.pos, b.pos + (Cell.pos(to) - b.pos).unit() * 27f), 23f); stroke.strokeCap = Paint.Cap.ROUND }
        at(c, b.pos, a, 1f) {
            rect(c, 23.5f, -51f, 99f, 51f, 4f, stone); rect(c, 25.5f, -49f, 97f, 49f, 2.5f, pave)
            for (i in intArrayOf(-3, -1, 1, 3)) disc(c, 23.5f, i * 8.3f, 1.7f, INK)
        }
        val m = b.pos + b.way * 75f
        at(c, m, a, z, 5f, 7f) { fill.color = g.alpha(INK, .17f); c.drawPath(outline(b.color), fill) }
        at(c, m, a, z) { landmark(c, s, b.color, col, a) }
    }
    private val shapes = HashMap<Int, Path>()
    /** Contour au sol de chaque lieu, centre sur le batiment ; l'eau est du cote des x negatifs. */
    private fun outline(k: Int) = shapes.getOrPut(k) { Path().apply { when (k) {
        CHURCH -> { addRoundRect(-22f, -10f, 21f, 10f, 1f, 1f, Path.Direction.CW); addRect(-9f, -27f, 11f, 27f, Path.Direction.CW); addRect(6f, 30f, 20f, 44f, Path.Direction.CW) }
        THEATRE -> addArc(-61f, -41f, 21f, 41f, -90f, 180f)
        else -> addRoundRect(-20f, -44f, 20f, 44f, 2f, 2f, Path.Direction.CW)
    } } }
    private fun landmark(c: Canvas, s: Sim, k: Int, col: Int, a: Float) {
        val dark = g.mix(col, INK, .28f); val pale = g.mix(col, PAPER, .8f)
        when (k) {
            // Marche : une halle sous ses bandes de toile.
            MARKET -> { rect(c, -20f, -44f, 20f, 44f, 2f, dark); for (i in 0..6) { val y = -42f + i * 12f; val q = if (i % 2 == 0) col else pale; disc(c, -17f, y + 6f, 6f, q); rect(c, -17f, y, 17.5f, y + 12f, 0f, q) }
                rect(c, -.8f, -42f, .8f, 42f, 0f, g.alpha(INK, .18f)) }
            // Gare : deux longues nefs de verre, et l'heure sur le quai.
            STATION -> { rect(c, -20f, -44f, 20f, 44f, 2f, dark)
                for (x in floatArrayOf(-18f, .8f)) { rect(c, x, -42f, x + 17.2f, 42f, 0f, col); rect(c, x + 5.6f, -42f, x + 11.6f, 42f, 0f, pale); stroke.color = g.alpha(INK, .22f); stroke.strokeWidth = 1.2f; stroke.strokeCap = Paint.Cap.BUTT; for (i in -3..3) c.drawLine(x, i * 12f, x + 17.2f, i * 12f, stroke) }
                stroke.strokeCap = Paint.Cap.ROUND; disc(c, -19f, 0f, 8f, INK); disc(c, -19f, 0f, 6.2f, PAPER); stroke.color = INK; stroke.strokeWidth = 1.3f
                val t = s.dayPart * 2 * PI.toFloat(); c.drawLine(-19f, 0f, -19f + 4.4f * cos(t), 4.4f * sin(t), stroke); c.drawLine(-19f, 0f, -19f + 2.8f * cos(t / 12), 2.8f * sin(t / 12), stroke) }
            // Eglise : la croix, le dome et le campanile.
            CHURCH -> { rect(c, -23f, -11f, 22f, 11f, 1f, dark); rect(c, -10f, -28f, 12f, 28f, 1f, dark); roof(c, -9f, -27f, 11f, 27f, col, a, true); roof(c, -22f, -10f, 21f, 10f, col, a, true)
                disc(c, 1f, 0f, 14.6f, dark); disc(c, 1f, 0f, 13f, g.mix(col, PAPER, .3f)); disc(c, -.6f, -1.6f, 8.6f, g.mix(col, PAPER, .52f)); disc(c, 1f, 0f, 3.2f, INK); disc(c, 1f, 0f, 1.8f, PAPER)
                rect(c, 5f, 29f, 21f, 45f, 1f, dark); roof(c, 6.4f, 30.4f, 19.6f, 43.6f, g.mix(col, PAPER, .2f), a) }
            // Theatre : des gradins en demi-cercle devant leur scene.
            THEATRE -> { fill.color = dark; box.set(-62f, -42f, 22f, 42f); c.drawArc(box, -90f, 180f, true, fill)
                for ((i, r) in floatArrayOf(40f, 32.5f, 25f, 17.5f).withIndex()) { fill.color = if (i % 2 == 0) col else pale; box.set(-20f - r, -r, -20f + r, r); c.drawArc(box, -90f, 180f, true, fill) }
                stroke.color = g.alpha(INK, .2f); stroke.strokeWidth = 1.2f; for (i in -2..2) { val t = i * .52f; c.drawLine(-20f + 17f * cos(t), 17f * sin(t), -20f + 40f * cos(t), 40f * sin(t), stroke) }
                fill.color = INK; box.set(-30f, -10f, -10f, 10f); c.drawArc(box, -90f, 180f, true, fill) }
            // Jardin : allees, arbres et kiosque.
            else -> { rect(c, -20f, -44f, 20f, 44f, 6f, dark); rect(c, -18.6f, -42.6f, 18.6f, 42.6f, 5f, col); rect(c, -18.6f, -2.6f, 18.6f, 2.6f, 0f, pale); rect(c, -2.6f, -42.6f, 2.6f, 42.6f, 0f, pale)
                val leaf = g.mix(col, INK, .2f); for ((i, q) in TREES.withIndex()) { val r = (5.6f + i % 3) * (1f + .03f * sin(g.clock * 1.3f + i)); disc(c, q.x + 1.6f, q.y + 2f, r, g.alpha(INK, .16f)); disc(c, q.x, q.y, r, leaf); disc(c, q.x - 1.6f, q.y - 1.6f, r * .5f, g.mix(leaf, PAPER, .2f)) }
                disc(c, 0f, 0f, 10.5f, INK); disc(c, 0f, 0f, 9f, PAPER); disc(c, 0f, 0f, 4.4f, col) }
        }
    }

    // ---------------------------------------------------------------- bateaux
    /** Gondole ou vaporetto, a la couleur de son lieu ; on y compte les passants. */
    private fun boat(c: Canvas, s: Sim, v: Vapo, px: Float, py: Float, a: Float, z: Float, under: Float = 0f) {
        if (z <= 0f) return
        val col = g.townColor(s.lagoon!!.hue(v)); val hull = if (v.big) liner else skiff; val k = v.boat; val size = if (v.big) z else z * 1.24f
        c.save(); c.translate(px, py); c.rotate(Math.toDegrees(a.toDouble()).toFloat()); c.scale(size, size)
        if (under > .5f) { fill.color = g.alpha(INK, .22f); c.drawPath(hull, fill); c.restore(); return }
        if (v.big) wake(c, k, 24f, 6f) else wake(c, k, 12f, 3.2f)
        if (g.night > .5f && !k.stopped) { val x = if (v.big) 24f else 12f; face(c, g.alpha(0xFFF3DDA0.toInt(), .2f), x, -2f, x + 24f, -10f, x + 24f, 10f, x, 2f) }
        fill.color = g.mix(col, INK, .5f); c.drawPath(hull, fill)
        c.save(); c.scale(if (v.big) .93f else .88f, if (v.big) .8f else .72f); fill.color = col; c.drawPath(hull, fill); c.restore()
        if (v.big) { rect(c, -20f, -5.4f, 10f, 5.4f, 1.6f, PAPER); rect(c, 11.6f, -4f, 14.6f, 4f, 1f, INK) }
        for (i in 0 until v.seats) { val x = if (v.big) 6.4f - (i / 2) * 7.2f else 6.6f - i * 4.9f; val y = if (!v.big) 0f else if (i % 2 == 0) -2.7f else 2.7f; val on = i < v.riders.size && hops.none { it.boat == k.id && it.seat == i }
            if (v.big) disc(c, x, y, if (on) 2.7f else 1.1f, if (on) g.mix(col, INK, .3f) else g.mix(PAPER, INK, .22f)) else disc(c, x, y, if (on) 2.3f else .9f, if (on) PAPER else g.mix(col, INK, .4f)) }
        c.restore()
    }
    private fun wake(c: Canvas, k: Car, l: Float, w: Float) {
        if (k.stopped || k.v < 6f) return
        stroke.strokeWidth = 1.4f; for (i in 0..1) { val z = (g.clock * .8f + k.id * .37f + i * .5f) % 1f; stroke.color = g.alpha(PAPER, .6f * (1f - z)); for (q in intArrayOf(-1, 1)) c.drawLine(-l - 9f * z, q * (w * .6f + 2.6f * z), -l - 4f - 9f * z, q * (w * .8f + 2.6f * z), stroke) }
    }
    /** Coque effilee aux deux bouts. */
    private val skiff = Path().apply { moveTo(-13.4f, 0f); quadTo(-9f, -4.6f, 0f, -4.6f); quadTo(9f, -4.6f, 14.4f, 0f); quadTo(9f, 4.6f, 0f, 4.6f); quadTo(-9f, 4.6f, -13.4f, 0f); close() }
    private val liner = Path().apply { moveTo(-25f, -5f); quadTo(-24f, -7.8f, -19f, -7.8f); lineTo(12f, -7.8f); quadTo(22f, -7f, 27f, 0f); quadTo(22f, 7f, 12f, 7.8f); lineTo(-19f, 7.8f); quadTo(-24f, 7.8f, -25f, 5f); close() }
    /** Passant qui saute du quai au bateau. */
    class Hop(val from: V2, val boat: Int, val seat: Int, val color: Int, val t0: Float, val t1: Float)
    val hops = ArrayList<Hop>()
    fun aboard(s: Sim, e: Event.Aboard, t: Float) {
        val v = s.state.vapos.firstOrNull { it.boat.id == e.boat } ?: return; val l = s.lagoon!!
        val from = s.house(e.pier)?.let { s.wait(it, it.pins) } ?: l.pier(e.pier)?.let { l.deck(it, it.waiting.size) } ?: return
        hops += Hop(from, e.boat, v.riders.size - 1, e.color, g.clock, max(t, g.clock + .2f))
    }
    /** Passants devant chaque porte ; ceux de trop virent au noir. */
    private fun queues(c: Canvas, s: Sim) {
        val u = g.cam.scale; hops.removeAll { g.clock >= it.t1 }
        for (h in s.state.houses) { g.demand(h.id, h.pins); if (pop(h.id, .5f) < .6f) continue
            for (i in 0 until min(QUEUE, h.pins)) { val p = s.wait(h, i); val z = if (i == h.pins - 1) g.spring((g.clock - (g.pinAt[h.id] ?: -9f)) / .35f) else 1f; val y = g.y(p) - abs(sin(g.clock * 2.2f + h.id + i * 1.7f)).pow(6f) * 2f * u
                disc(c, g.x(p) + .8f * u, g.y(p) + 1.8f * u, 3.2f * u * z, g.alpha(INK, .15f)); disc(c, g.x(p), y, 3.4f * u * z, if (i >= Sim.HOUSE_ROOM) g.ink else crowd(h.color)) } }
        for (o in hops) { val q = g.poses[o.boat] ?: continue; val e = ((g.clock - o.t0) / (o.t1 - o.t0)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; disc(c, lerp(g.x(o.from), g.x(q), e), lerp(g.y(o.from), g.y(q), e) - 12f * u * sin(PI.toFloat() * e), 3.6f * u, crowd(o.color)) }
    }
    /** Une maison deborde : l'anneau se ferme autour d'elle. */
    fun alarms(c: Canvas, s: Sim) {
        val u = g.cam.scale
        for (h in s.state.houses) if (h.overload > 0f) { val o = 33f * u * (1f + .05f * g.conductor.beat()); val x = g.x(h.pos); val y = g.y(h.pos)
            stroke.strokeWidth = 6.5f * u; stroke.color = g.alpha(GameView.ALERT, .24f); c.drawCircle(x, y, o, stroke); stroke.color = GameView.ALERT; c.drawArc(x - o, y - o, x + o, y + o, -90f, 360f * h.overload.coerceIn(0f, 1f), false, stroke) }
    }

    // ---------------------------------------------------------------- pontons
    private fun pier(c: Canvas, s: Sim, p: Pier) {
        stage(c, p.pos, s.lagoon!!.bank(p.cell) ?: return, pop(p.id, .45f))
        for (i in 0 until min(Lagoon.ROOM, p.waiting.size)) { val q = s.lagoon.deck(p, i); disc(c, g.x(q), g.y(q), 3.3f * g.cam.scale, crowd(p.waiting[i])) }
    }
    private fun stage(c: Canvas, p: V2, d: V2, z: Float) {
        if (z <= 0f) return; val a = deg(d)
        at(c, p, a, z, 3f, 5f) { rect(c, 11f, -22f, 31f, 22f, 2f, g.alpha(INK, .18f)) }
        at(c, p, a, z) {
            rect(c, 27f, -5.5f, 42f, 5.5f, 1f, INK); rect(c, 27f, -3.8f, 42f, 3.8f, 0f, PAPER)
            rect(c, 11f, -23f, 31f, 23f, 2.4f, INK); rect(c, 12.6f, -21.4f, 29.4f, 21.4f, 1.2f, PAPER); for (q in intArrayOf(-1, 1)) { val y = q * 19.4f; rect(c, 12.6f, y - 2f, 29.4f, y + 2f, 0f, g.hueOf(2)); disc(c, 9f, q * 21f, 2.4f, INK) }
        }
    }
    private fun walkers(c: Canvas, s: Sim) {
        for (w in s.state.walkers) { val p = w.pos; val left = w.long - w.t; val z = min(1f, .3f + w.t * 5f) * if (w.pier < 0) (left * 3f + .1f).coerceIn(0f, 1f) else 1f; val u = g.cam.scale
            val y = g.y(p) - abs(sin(w.t * 8f + w.color)) * 2f * u; disc(c, g.x(p) + u, g.y(p) + 2.4f * u, 3.6f * z * u, g.alpha(INK, .16f)); disc(c, g.x(p), y, 4f * z * u, crowd(w.color)) }
    }

    // ================================================================ gestes
    /** Ponton montre du doigt : son quartier s'allume un instant. */
    private var look = -1; private var lookAt = -9f
    private var zone = 0f; private var zoneOf = -1
    /** Place visee par le ponton tenu. */
    private fun aim(s: Sim): Int? {
        val d = g.drag; if (g.touchY > g.height - g.dock || !g.moved) return null
        val l = s.lagoon ?: return null; val but = (d as? GameView.Drag.Pier)?.let { l.pier(it.id) }
        if (but == null && (d as? GameView.Drag.Item)?.kind != Gift.PONTON) return null
        return l.spot(g.cam.world(g.touchX, g.touchY - g.lift()), SNAP, but)
    }
    /** Quartier desservi a pied : ses carreaux et ses batiments s'allument pendant la pose. */
    private fun reach(c: Canvas, s: Sim) {
        val l = s.lagoon!!; val at = aim(s); val cell = at ?: l.pier(look)?.takeIf { g.clock - lookAt < 2.2f }?.cell
        zone += ((if (cell != null) 1f else 0f) - zone) * min(1f, g.frame * 12f); if (cell != null) zoneOf = cell
        if (zone < .02f || zoneOf < 0) return
        val z = l.zone(zoneOf); val u = g.cam.scale
        for ((k, v) in z.cost) { val p = Cell.pos(k); disc(c, g.x(p), g.y(p), (6.4f - 3.4f * v / Lagoon.REACH) * u * zone, g.alpha(g.ink, .34f * zone)) }
        stroke.strokeWidth = 3.4f * u; stroke.color = g.alpha(g.ink, zone)
        for (h in s.state.houses) if (z.home(h)) c.drawCircle(g.x(h.pos), g.y(h.pos), (28f + 1.6f * sin(g.clock * 7f)) * u, stroke)
        if (at != null) l.bank(at)?.let { stage(c, Cell.pos(at), it, 1f) }
    }
    private fun carried(c: Canvas, s: Sim) {
        val v = (g.drag as? GameView.Drag.Vapo)?.let { d -> s.state.vapos.firstOrNull { it.boat.id == d.id } }
        if (v != null && g.moved) boat(c, s, v, g.heldX, g.heldY, 0f, g.cam.scale * g.heldK)
        // Le lieu qui va prendre le vaporetto s'allume.
        if (g.moved && (v != null || (g.drag as? GameView.Drag.Item)?.kind == Gift.VAPORETTO) && g.touchY < g.height - g.dock) dock(s, g.cam.world(g.touchX, g.touchY - g.lift()))?.let { b ->
            stroke.strokeWidth = 4f * g.cam.scale; stroke.color = g.townColor(b.color); c.drawCircle(g.x(b.body), g.y(b.body), (66f + 2f * sin(g.clock * 7f)) * g.cam.scale, stroke) }
    }
    /** Premier canal qui court : une phrase a cote de lui, une fois. */
    private var met: V2? = null; private var told = -9f; private var words = emptyList<String>(); private var corner = false
    fun tell(p: V2) { if (g.demo || g.store.wet and FLIP != 0) return; met = p; told = g.clock; corner = false; words = listOf("L'eau court : on va plus vite dans son sens", "Touche le canal pour l'inverser") }
    private fun note(c: Canvas) {
        val p = met ?: return; val a = g.clock - told; if (a > 7f) { met = null; return }
        val z = g.ease(.3f, .6f, a) * (1f - g.ease(6.6f, 7f, a)); val t = g.text; val dp = g.dp
        t.textSize = 13.5f * dp; t.textAlign = Paint.Align.CENTER; val w = words.maxOf { t.measureText(it) } / 2 + 14 * dp; val h = 50 * dp
        // Celle des lanternes se tient sous la guirlande, l'autre a cote de son canal.
        val x = (if (corner) g.side + w else g.x(p)).coerceIn(w + 8 * dp, max(w + 8 * dp, g.width - w - 8 * dp)); val y = if (corner) 126 * dp + h else (g.y(p) - 34 * dp).coerceIn(h + 70 * dp, g.height - g.dock)
        fill.color = g.alpha(g.ink, z); c.drawRoundRect(x - w, y - h, x + w, y, 10 * dp, 10 * dp, fill); t.color = g.alpha(g.ground, z); words.forEachIndexed { i, l -> c.drawText(l, x, y - h + (20 + 18 * i) * dp, t) }
    }
    /** Un simple toucher sur un canal qui court : l'eau repart dans l'autre sens. */
    fun tap(s: Sim, p: V2): Boolean {
        val q = s.currents!!; val l = q.near(p, max(20f, g.reach() * .5f)) ?: return false
        q.flip(l); met = null; g.store.wet = g.store.wet or FLIP; g.buzz(HapticFeedbackConstants.CONFIRM); return true
    }
    // ---------------------------------------------------------------- lanternes et fete
    /** Lanterne en vol, du bateau plein jusqu'a sa place sous le compteur. */
    private class Glow(val from: V2, val fill: Float, val t0: Float)
    private val glows = ArrayList<Glow>()
    /** Fusee tiree au-dessus d'un lieu : place dans la ville, couleur, instant, hauteur. */
    private class Shell(val at: V2, val color: Int, val t0: Float, val up: Float)
    private val shells = ArrayList<Shell>(); private var feasted = -9f
    fun full(s: Sim, e: Event.Full, t: Float) {
        val v = s.state.vapos.firstOrNull { it.boat.id == e.boat } ?: return; val p = g.poses[e.boat] ?: s.lagoon!!.where(v)
        val of = if (s.state.lanterns == 0) e.n else s.lagoon!!.garland(); glows += Glow(p, (e.n - .01f) / of * Lagoon.LANTERNS, t); g.rings += GameView.Ring(p, t, PAPER, 46f); g.buzzAt(t, HapticFeedbackConstants.CONFIRM)
        if (!g.demo && !s.state.free && g.store.wet and LAMP == 0) { g.store.wet = g.store.wet or LAMP; met = p; told = t; corner = true; words = listOf("Un bateau rentré plein allume une lanterne", "Toutes allumées : la fête t'offre des canaux") }
    }
    fun feast(s: Sim, t: Float) { feasted = t; val b = s.state.shops; if (b.isEmpty()) return; for (i in 0 until 12) { val o = b[i % b.size]; shells += Shell(o.body + V2((i * 37 % 70) - 35f, 0f), g.townColor(o.color), t + i * Conductor.GRID * 1.5f, 74f + i * 29 % 60) } }
    /** Une lanterne de papier ; k : part de lumiere, qui monte du bas. */
    private fun lantern(c: Canvas, x: Float, y: Float, r: Float, k: Float) {
        if (k > 0f) { if (k >= 1f) disc(c, x, y, r * 1.8f, g.alpha(GLOW, .2f)); c.save(); c.clipRect(x - r, y + r - 2 * r * k, x + r, y + r); disc(c, x, y, r, GLOW); c.restore() }
        stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = r * .3f; stroke.color = g.alpha(g.ink, if (k >= 1f) 1f else .32f + .3f * k); c.drawCircle(x, y, r, stroke)
        c.drawLine(x, y - r * 1.9f, x, y - r, stroke); for (e in -1..1) c.drawLine(x + e * r * .42f, y + r * 1.25f, x + e * r * .42f, y + r * (if (e == 0) 1.95f else 1.6f), stroke)
    }
    /** Guirlande sous le compteur : elle se remplit a chaque bateau plein ; le temps des fusees, elle danse. */
    private var shown = 0f; private var glowOf: Sim? = null
    private fun lanterns(c: Canvas, s: Sim) {
        glows.removeAll { g.clock > it.t0 + 1.4f }; val dp = g.dp; val party = g.clock - feasted; val n = Lagoon.LANTERNS; val gay = party in 0f..2.4f
        val fly = glows.lastOrNull { g.clock < it.t0 + .9f }; val real = s.state.lanterns.toFloat() / s.lagoon!!.garland() * n
        val goal = if (gay) n.toFloat() else fly?.let { min(shown, real) } ?: real
        if (glowOf !== s) { glowOf = s; shown = real }; shown = if (abs(goal - shown) < .01f) goal else shown + (goal - shown) * min(1f, g.frame * 7f)
        fun slot(i: Int) = V2(g.side + (9 + i * 17) * dp, 112 * dp)
        stroke.strokeCap = Paint.Cap.ROUND; stroke.strokeWidth = 1.6f * dp; stroke.color = g.alpha(g.ink, .5f); c.drawLine(slot(0).x - 7 * dp, slot(0).y - 10.3f * dp, slot(n - 1).x + 7 * dp, slot(0).y - 10.3f * dp, stroke)
        for (i in 0 until n) { val p = slot(i); val hop = if (gay) abs(sin((g.clock - i * .12f) * 9f)) * 3 * dp else 0f; lantern(c, p.x, p.y - hop, 5.4f * dp, (shown - i).coerceIn(0f, 1f)) }
        for (o in glows) { val e = (g.clock - o.t0) / .9f; if (e !in 0f..1f) continue; val z = e * e * (3 - 2 * e); val p = slot(o.fill.toInt().coerceIn(0, n - 1)); lantern(c, lerp(g.x(o.from), p.x, z), lerp(g.y(o.from), p.y, z) - 70 * dp * sin(PI.toFloat() * z), lerp(11f, 5.4f, z) * dp, 1f) }
    }
    private fun fireworks(c: Canvas) {
        if (shells.isEmpty()) return; shells.removeAll { g.clock > it.t0 + 1.7f }; val u = g.cam.scale; stroke.strokeCap = Paint.Cap.ROUND
        for (o in shells) { val a = g.clock - o.t0 + .45f; if (a < 0f) continue; val x = g.x(o.at); val y = g.y(o.at); val rise = min(1f, a / .45f); val top = y - o.up * u * (1f - (1f - rise) * (1f - rise))
            if (a < .45f) { stroke.strokeWidth = 3f * u; stroke.color = g.alpha(GLOW, .9f); c.drawLine(x, top, x, min(y, top + 16f * u), stroke); continue }
            val b = (a - .45f) / 1.25f; if (b > 1f) continue; val e = 1f - (1f - b).pow(3f); val r = 104f * u; val fall = 26f * u * b * b; val z = 1f - b * b
            if (b < .22f) disc(c, x, top, r * .34f * (1f - b / .22f), g.alpha(GLOW, .55f))
            // Rayons longs a la couleur du lieu, courts en or entre eux, une perle au bout de chacun.
            for (i in 0 until 20) { val w = i * .31416f + o.up; val far = r * if (i % 2 == 0) 1f else .6f; val col = if (i % 2 == 0) o.color else GLOW; val m = far * e; val n = far * (e - .3f * z).coerceAtLeast(0f); val s = sin(w); val k = cos(w)
                stroke.strokeWidth = 3.2f * u * z; stroke.color = g.alpha(col, .85f * z); c.drawLine(x + k * n, top + s * n + fall * .7f, x + k * m, top + s * m + fall, stroke); disc(c, x + k * m, top + s * m + fall, 4.6f * u * z, col) } }
    }
    /** Le temps de la ville, sous le compteur : maree, vent, gel. */
    fun drawWater(c: Canvas, s: Sim) {
        val q = s.currents!!; lanterns(c, s); if (!q.awake) return; val x = g.side + 18 * g.dp; val y = 78 * g.dp
        val on = when (q.kind) { Water.MAREE -> mud; Water.GEL -> if (s.dayPart > .56f) 1f else 0f; else -> 1f }
        c.save(); if (q.kind == Water.VENT) c.rotate(deg(s.wind()), x, y); Picto.draw(c, sign(q.kind), x, y, 24 * g.dp, g.alpha(g.ink, .28f + .72f * on)); c.restore()
    }
    private fun spotOf(v: Vapo) = g.poses[v.boat.id] ?: V2(-999f, -999f)
    fun deckOf(s: Sim, p: Pier) = p.pos + (s.lagoon!!.bank(p.cell) ?: V2(0f, 0f)) * 21f
    /** Le doigt se pose sur un vaporetto ou un ponton : il le prend. */
    fun down(s: Sim, p: V2): GameView.Drag? {
        val r = max(20f, g.reach() * .55f)
        val v = s.state.vapos.filter { it.big }.minByOrNull { spotOf(it).dist(p) }?.takeIf { spotOf(it).dist(p) < r }
        val q = s.state.piers.minByOrNull { deckOf(s, it).dist(p) }?.takeIf { deckOf(s, it).dist(p) < r + 4f }
        val boat = v != null && (q == null || spotOf(v).dist(p) < deckOf(s, q).dist(p))
        val from = if (boat) spotOf(v!!) else deckOf(s, q ?: return null)
        g.heldX = g.x(from); g.heldY = g.y(from); g.heldK = 1f; g.heldA = 0f; s.events += Event.Grab(p.x)
        return if (boat) GameView.Drag.Vapo(v!!.boat.id) else GameView.Drag.Pier(q!!.id)
    }
    /** La gomme reprend aussi pontons et vaporetti. */
    fun rub(s: Sim, p: V2): Boolean {
        s.state.vapos.firstOrNull { it.big && spotOf(it).dist(p) < 14f }?.let { s.lagoon!!.recall(it); return true }
        s.state.piers.firstOrNull { deckOf(s, it).dist(p) < 16f }?.let { s.lagoon!!.drop(it); fly(g.x(it.pos), g.y(it.pos)); return true }
        return false
    }
    private fun fly(x: Float, y: Float) { g.flies += GameView.Fly(Gift.PONTON, x, y, g.ink, g.clock) }
    /** Lieu le plus proche du vaporetto tenu. */
    private fun dock(s: Sim, p: V2) = s.state.shops.minByOrNull { it.body.dist(p) }?.takeIf { min(it.body.dist(p), it.pos.dist(p)) < max(90f, g.reach() * 2f) }
    /** L'objet tenu se pose ; faux s'il rentre. low : lache sur la reserve. */
    fun up(s: Sim, d: GameView.Drag, p: V2, low: Boolean): Boolean {
        val l = s.lagoon ?: return false
        when (d) {
            is GameView.Drag.Item -> if (d.kind == Gift.PONTON) { val q = l.spot(p, SNAP)?.let { l.add(it) } ?: return false; show(q.id); g.rings += GameView.Ring(q.pos, g.clock, g.hueOf(2), 80f) }
                else { val q = dock(s, p) ?: return false; val v = l.launch(q) ?: return false; g.poses[v.boat.id] = g.cam.world(g.heldX, g.heldY); g.hit(q.id, g.clock, .2f); g.rings += GameView.Ring(q.body, g.clock, g.townColor(q.color), 90f) }
            is GameView.Drag.Pier -> { val q = l.pier(d.id) ?: return true
                if (!g.moved) { show(q.id); g.hit(q.id, g.clock, .2f); g.buzz(HapticFeedbackConstants.CLOCK_TICK) }
                else if (low) { l.drop(q); fly(g.heldX, g.heldY); return false }
                else { val c = l.spot(p, SNAP, q) ?: return false; if (c != q.cell) l.move(q, c); show(q.id) } }
            is GameView.Drag.Vapo -> { val v = s.state.vapos.firstOrNull { it.boat.id == d.id } ?: return true
                if (!g.moved) { s.events += Event.Bell(spotOf(v).x); return true }
                g.poses[d.id] = g.cam.world(g.heldX, g.heldY)
                if (low) { l.recall(v); return false }
                return dock(s, p)?.let { l.move(v, it) } == true }
            else -> Unit
        }
        return true
    }
    private fun show(id: Int) { look = id; lookAt = g.clock }

    // ---------------------------------------------------------------- lecons
    fun hint(s: Sim, chip: (Gift) -> V2?): GameView.Hint? {
        val st = s.state; val l = s.lagoon!!; val up = V2(0f, g.lift())
        fun done(bit: Int) = g.store.wet and bit != 0
        fun mark(bit: Int) { if (!done(bit)) g.store.wet = g.store.wet or bit }
        if (st.highways.isNotEmpty()) mark(VAULT)
        if (st.piers.isNotEmpty()) mark(PIER)
        if (st.delivered >= 60) mark(HOMES)
        if (st.vapos.any { it.big }) mark(VAPO)
        if (s.currents!!.streams.isNotEmpty()) mark(LOOP)
        return when {
            // Premier canal : du lieu jusqu'a la porte d'un palais de sa couleur ; puis l'impasse se prolonge jusqu'a l'eau, et le courant s'y met.
            s.roadsFree() > 3 && st.houses.isNotEmpty() && st.houses.none(l::served) -> st.houses.minBy { h -> l.ports(h.color).minOfOrNull { it.pos.dist(h.pos) } ?: 1e9f }.let { h -> l.ports(h.color).minByOrNull { it.pos.dist(h.pos) }?.let { GameView.Hint(g.eye(it.pos), g.eye(h.pos)) } }
            !done(LOOP) && s.roadsFree() > 6 && st.time > 12f -> close(s)?.let { (a, b) -> GameView.Hint(g.eye(Cell.pos(a)), g.eye(Cell.pos(b))) }
            // Puis chaque palais que rien ne dessert : du canal le plus proche qui mene a son lieu, jusqu'a sa porte.
            !done(HOMES) && s.roadsFree() > 2 && lonely(s) != null -> lonely(s)!!.let { (h, a, b) -> GameView.Hint(g.eye(a), g.eye(b), key = h) }
            // Un ponton pres de ceux que l'eau ne touche pas ; un vaporetto sur le lieu le plus demande.
            !done(PIER) && l.piersFree() > 0 -> chip(Gift.PONTON)?.let { from -> best(s)?.let { GameView.Hint(from, g.eye(Cell.pos(it)) + up, Gift.PONTON) } }
            !done(VAPO) && l.vaposFree() > 0 -> chip(Gift.VAPORETTO)?.let { from -> st.shops.maxByOrNull { b -> st.houses.sumOf { if (it.color == b.color) it.pins + 1 else 0 } }?.let { GameView.Hint(from, g.eye(it.body) + up, Gift.VAPORETTO) } }
            !done(VAULT) && s.highwaysFree() > 0 && g.tool != 3 -> chip(Gift.AUTOROUTE)?.let { GameView.Hint(it, null) }
            else -> null
        }
    }
    private var lonelyKey = -1; private var lonelyAt: Triple<Int, V2, V2>? = null
    private fun lonely(s: Sim): Triple<Int, V2, V2>? {
        val st = s.state; val l = s.lagoon!!; val key = s.net.version * 4096 + st.houses.size * 64 + st.time.toInt() / 4 % 64; if (key == lonelyKey) return lonelyAt; lonelyKey = key
        lonelyAt = st.houses.filter { st.time - it.born > 12f && !l.served(it) }.minByOrNull { it.born }?.let { h ->
            val quays = l.ports(h.color)
            val from = (s.net.nodes.filter { n -> n !in s.net.dead && quays.any { s.net.rest(n, it.cell) < 1e8f } }.map(Cell::pos) + quays.map { it.pos }).minByOrNull { it.dist(h.pos) } ?: return@let null
            Triple(h.id, from, h.pos) }
        return lonelyAt
    }
    private var closeKey = -1; private var closeAt: Pair<Int, Int>? = null
    private fun close(s: Sim): Pair<Int, Int>? { if (closeKey != s.net.version) { closeKey = s.net.version; closeAt = s.lagoon!!.loose(3)?.let { it.first() to it.last() } }; return closeAt }
    private var bestKey = -1; private var bestAt: Int? = null
    private fun best(s: Sim): Int? {
        val key = s.net.version * 1024 + s.state.piers.size * 64 + s.state.houses.size; if (key != bestKey) { bestKey = key; bestAt = s.lagoon!!.advise() }; return bestAt
    }
    companion object {
        /** Lieux, par rang de couleur. */
        const val MARKET = 0; const val STATION = 1; const val CHURCH = 2; const val GARDEN = 3; const val THEATRE = 4
        private const val SNAP = 74f
        private const val VAULT = 8192; private const val PIER = 262144; private const val VAPO = 524288; private const val LOOP = 1048576; private const val FLIP = 2097152; private const val LAMP = 4194304; private const val HOMES = 8388608
        /** Papier d'une lanterne allumee. */ private const val GLOW = 0xFFE9B44C.toInt()
        /** Passants montres devant une porte. */ private const val QUEUE = 12
        private val TREES = listOf(V2(-12f, -34f), V2(10f, -36f), V2(-10f, -18f), V2(12f, -20f), V2(-12f, 16f), V2(11f, 19f), V2(-11f, 34f), V2(12f, 35f), V2(0f, -28f), V2(1f, 27f))
    }
}
