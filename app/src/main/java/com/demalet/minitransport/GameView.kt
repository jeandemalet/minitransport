package com.demalet.minitransport

import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.demalet.minitransport.core.*
import com.demalet.minitransport.core.Camera
import kotlin.math.*

/** Dessin et gestes. Le doigt ou le S Pen trace, deux doigts zooment et deplacent la carte. */
class GameView(context: Context, private val store: Store, private val synth: Synth) : View(context) {
    var sim: Sim? = null; private set
    /** 0 pause, 1 normal, 2 rapide. */
    var speed = 1
    /** Un menu couvre la ville : le temps s'arrete. */
    var covered = false
    /** Theme sombre : la ville reste de nuit. */
    var dark = false
    private val upright get() = height > width
    /** Place reservee en haut et en bas de l'ecran. */
    private val top get() = if (upright) 76 * dp else 0f
    private val dock get() = (if (upright) 108 else 58) * dp
    var onPhase: (Phase) -> Unit = {}
    var onMenu: () -> Unit = {}

    private val conductor = Conductor(synth)
    internal val cam = Camera()
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var shownReveal = .5f
    private val dp = resources.displayMetrics.density
    private val font = ResourcesCompat.getFont(context, R.font.lexend)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(font, 500, false) }
    private val path = Path()
    private var lastNs = 0L
    private var acc = 0f
    private var clock = 0f
    /** Duree de la derniere image. */
    private var frame = 0f
    private var lastPhase = Phase.PLAY
    private var opened = 0f

    // Animations. Toutes partent a l'instant ou leur note s'entend.
    private class Hit(val station: Int, val t0: Float, val amp: Float)
    private class Ring(val at: V2, val t0: Float, val color: Int, val size: Float)
    /** Voyageur en route entre la file et le tram, ou du tram vers la station. */
    private class Walk(val kind: Place, val station: Int, val tram: Int, val seat: Int, val slot: Int, val way: Int, val t0: Float, val t1: Float) { var from: V2? = null }
    private class Slide(val station: Int, val slot: Int, val t0: Float)
    private class Ghost(val pts: List<V2>, val color: Int, val t0: Float)
    /** Dernier etat dessine d'une ligne : un trace modifie glisse de l'ancien vers le nouveau. */
    private class Skin(val src: List<Track>, val keys: List<Pair<Int, Int>>, val from: List<List<V2>?>, val to: List<List<V2>?>, val fresh: List<Boolean>, val t0: Float)
    private val hits = ArrayList<Hit>()
    private val rings = ArrayList<Ring>()
    private val walks = ArrayList<Walk>()
    private val slides = ArrayList<Slide>()
    private val ghosts = ArrayList<Ghost>()
    private val skins = HashMap<Int, Skin>()
    private val births = HashMap<Int, Float>()
    private val spawns = HashMap<Int, Float>()
    private val cars = HashMap<Int, Float>()
    private val grips = HashMap<Int, V2>()
    /** Traits tenus par le doigt a la derniere image, et le geste qui les tenait. */
    private var sketched = emptyList<List<V2>>()
    private var sketchOf: Drag? = null
    private val live = arrayOfNulls<List<V2>>(2)
    private val liveKey = arrayOfNulls<Any>(2)
    /** Trait lache dans le vide : il rentre dans sa station. */
    private class Retract(val pts: List<V2>, val color: Int, val grip: Int, val t0: Float)
    private val retracts = ArrayList<Retract>()
    private class Glide(val off: V2, val t0: Float, val time: Float)
    /** Icone qui retourne a la reserve, en pixels. */
    private class Fly(val kind: Gift, val x: Float, val y: Float, val color: Int, val t0: Float)
    private val flies = ArrayList<Fly>()
    private val glides = HashMap<Int, Glide>()
    private val poses = HashMap<Int, V2>()
    private val raws = HashMap<Int, V2>()
    private val hubAt = HashMap<Int, Float>()
    private val glow = HashMap<Int, Float>()
    private val swell = FloatArray(LINE_COLORS.size)
    private val chosen = FloatArray(LINE_COLORS.size)
    private val owned = FloatArray(LINE_COLORS.size)
    private val lineTap = FloatArray(LINE_COLORS.size) { -9f }
    private val tapAt = FloatArray(4) { -9f }
    private val stock = IntArray(4) { -1 }
    private val stockAt = FloatArray(4) { -9f }
    /** Objet tenu au-dessus du doigt : il suit avec un leger retard et s'aligne sur la voie visee. */
    private var heldX = 0f
    private var heldY = 0f
    private var heldK = 1f
    private var heldA = 0f
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var velX = 0f
    private var velY = 0f
    private var tip = ""
    private var tipA = 0f
    private var scored = -9f
    private var shownScore = 0
    private var dusk = -9f
    private var gifted = -9f
    private val lit = FloatArray(3)
    private val used = FloatArray(LINE_COLORS.size)
    private var focus = 0f

    /** Rebond amorti : monte en 40 ms, depasse, se pose. */
    private fun bounce(x: Float) = if (x < 0f || x > .8f) 0f else min(1f, x / .04f) * exp(-x * 8f) * cos(x * 15f)
    /** Depart vif, leger depassement, arret net. */
    private fun spring(x: Float): Float { val t = x.coerceIn(0f, 1f) - 1f; return 1f + 2.4f * t * t * t + 1.4f * t * t }
    private fun hit(station: Int, t: Float, amp: Float) { hits += Hit(station, t, amp) }
    private var notice = ""
    private var noticeAt = -9f

    fun start(s: Sim) {
        sim = s
        zoom = 1f; panX = 0f; panY = 0f; speed = 1; acc = 0f; drag = null
        picked = -1
        hits.clear(); rings.clear(); walks.clear(); slides.clear(); ghosts.clear(); skins.clear()
        births.clear(); spawns.clear(); cars.clear(); grips.clear(); sketched = emptyList(); sketchOf = null
        retracts.clear(); flies.clear(); glides.clear(); poses.clear(); raws.clear(); hubAt.clear(); glow.clear(); liveKey.fill(null)
        owned.fill(0f); used.fill(0f); chosen.fill(0f); swell.fill(0f); stock.fill(-1); velX = 0f; velY = 0f
        opened = clock; focus = 0f; shownScore = s.state.delivered; scored = -9f
        // Nouvelle partie : les premieres stations se posent une a une.
        if (s.state.time == 0f) for (st in s.state.stations) s.events += Event.NewStation(st.id)
        shownReveal = s.reveal()
        lastPhase = Phase.PLAY
        invalidate()
    }

    // ================================================================ boucle
    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0f else ((now - lastNs) / 1e9f).coerceAtMost(.05f)
        lastNs = now
        clock += dt; frame = dt
        val s = sim ?: return
        if (!covered && speed > 0) {
            acc += dt * if (speed == 2) 2.2f else 1f
            while (acc >= STEP) { s.step(STEP); acc -= STEP }
        }
        for (e in s.events) react(e)
        s.events.clear()
        conductor.tick(dt, s.state.network.size, !covered, if (s.state.phase == Phase.PLAY && speed > 0) s.state.stations.maxOf { it.overload } else 0f)
        if (s.state.phase != lastPhase) { lastPhase = s.state.phase; onPhase(lastPhase) }
        checkHold()
        // La carte lancee continue sur son elan.
        val px = panX; val py = panY
        if (drag == null && gesture == null) { panX += velX * dt; panY += velY * dt; exp(-dt * 5f).let { velX *= it; velY *= it } }
        else if (dt > 0f && (drag == Drag.Pan || gesture != null)) {
            velX = lerp(velX, (panX - wasX) / dt, .4f); velY = lerp(velY, (panY - wasY) / dt, .4f)
        } else { velX = 0f; velY = 0f }
        camera(s, dt)
        if (velX != 0f && abs(panX - px) < .001f && drag == null) velX = 0f
        wasX = panX; wasY = panY
        settle(s)
        synth.night = nightAt(s.dayPart)
        drawWorld(c, s)
        // Fin de partie : le tableau de bord s'efface pendant que la camera avance.
        if (focus < .02f) drawHud(c, s)
        else if (focus < .9f) {
            c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * (1f - focus / .9f)).toInt())
            drawHud(c, s); c.restore()
        }
        postInvalidateOnAnimation()
    }

    private var wasX = 0f
    private var wasY = 0f

    /** Suit chaque tram : un saut de position, voie redessinee ou changement de ligne, devient un glissement. */
    private fun settle(s: Sim) {
        val ids = s.state.fleet.map { it.id }
        for (id in poses.keys.filter { it !in ids }) {
            val p = poses.remove(id)!!
            raws.remove(id); glides.remove(id)
            flies += Fly(Gift.TRAM, x(p), y(p), ink, clock)
        }
        for (t in s.state.fleet) {
            val raw = s.car(t, 0).first
            val was = raws[t.id]
            if (was == null) {
                // Un tram neuf vient de la reserve.
                if (clock - opened > .1f) chip(Gift.TRAM)?.let { glides[t.id] = Glide(cam.world(it.x, it.y) - raw, clock, .5f) }
            } else if (raw.dist(was) > 22f) glides[t.id] = Glide((poses[t.id] ?: was) - raw, clock, .38f)
            raws[t.id] = raw
            poses[t.id] = raw + off(t)
        }
        for (st in s.state.stations) {
            val on = st.id == over && (drag is Drag.New || drag is Drag.End || drag is Drag.Seg)
            glow[st.id] = (glow[st.id] ?: 0f).let { it + ((if (on) 1f else 0f) - it) * min(1f, frame * 18f) }
        }
        val a = aim(s)
        for (i in swell.indices) swell[i] += ((if (a?.id == i) 1f else 0f) - swell[i]) * min(1f, frame * 16f)
        if (drag is Drag.Item || drag is Drag.Car) {
            val k = min(1f, frame * 26f)
            heldX = lerp(heldX, touchX, k); heldY = lerp(heldY, touchY - lift(), k)
            heldK = lerp(heldK, if (drag is Drag.Item) 1.7f else 1.3f, min(1f, frame * 14f))
            var goal = 0f
            if (a != null) {
                val p = cam.world(touchX, touchY - lift())
                val t = a.tracks.minBy { it.dist(p) }
                val m = (0..24).minBy { t.at(t.length * it / 24f).dist(p) }
                goal = cam.turn(t.dir(t.length * m / 24f)).let { atan2(it.y, it.x) }
            }
            // Un tram est symetrique : il tourne du cote le plus court.
            val d = (goal - heldA + PI.toFloat() / 2).mod(PI.toFloat()) - PI.toFloat() / 2
            heldA += d * min(1f, frame * 16f)
        }
    }
    private fun off(t: Tram): V2 = glides[t.id]?.let { g -> val x = ((clock - g.t0) / g.time).coerceIn(0f, 1f); g.off * ((1 - x) * (1 - x) * (1 - x)) } ?: V2(0f, 0f)
    private fun carAt(s: Sim, t: Tram, k: Int): Pair<V2, V2> { val (p, d) = s.car(t, k); return p + off(t) to d }
    private fun chip(k: Gift) = items.firstOrNull { it.kind == k }
    private fun lift() = if (pen && drag is Drag.Car) 0f else 30 * dp
    /** Ligne visee par le materiel tenu. */
    private fun aim(s: Sim): Line? {
        val g = drag
        val ok = g is Drag.Item && (g.kind == Gift.TRAM || g.kind == Gift.WAGON) || g is Drag.Car && moved
        if (!ok || touchY > height - dock) return null
        return nearestLine(s, cam.world(touchX, touchY - lift()))?.takeIf { l -> g !is Drag.Car || s.state.fleet.firstOrNull { it.id == g.id }?.line != l.id }
    }
    /** Le tram part de l'endroit ou il a ete lache. */
    private fun land(t: Tram) { cam.world(heldX, heldY).let { poses[t.id] = it; raws[t.id] = V2(-9999f, -9999f) } }

    private fun react(e: Event) {
        val s = sim ?: return
        val now = clock + synth.latency
        val t = clock + conductor.on(e) + synth.latency
        fun ring(id: Int, at: Float, color: Int, size: Float) { rings += Ring(s.station(id).pos, at, color, size) }
        when (e) {
            is Event.Arrive -> { hit(e.station, t, .1f); ring(e.station, t, LINE_COLORS[e.line], 26f) }
            is Event.Board -> { walks += Walk(e.kind, e.station, e.tram, e.seat, e.slot, 1, clock, t); slides += Slide(e.station, e.slot, clock) }
            is Event.Delivered -> {
                walks += Walk(e.kind, e.station, e.tram, e.seat, 0, -1, clock, t)
                hit(e.station, t, .16f); ring(e.station, t, 0, 34f)
                scored = t
            }
            is Event.Change -> walks += Walk(e.kind, e.station, e.tram, e.seat, 0, 0, clock, t)
            is Event.Spawn -> spawns[e.station] = t
            is Event.NewStation -> {
                births[e.id] = t
                ring(e.id, t + .05f, 0, 60f); ring(e.id, t + Conductor.GRID, 0, 90f)
            }
            is Event.Linked -> {
                buzz(HapticFeedbackConstants.CLOCK_TICK)
                if (e.loop) s.line(e.line)?.stops?.forEachIndexed { i, id ->
                    hit(id, now + (i + 1) * Conductor.GRID / 2, .22f); ring(id, now + (i + 1) * Conductor.GRID / 2, LINE_COLORS[e.line], 40f)
                }
                if (over >= 0) { hit(over, now, .2f); ring(over, now, LINE_COLORS[e.line], 40f) }
            }
            is Event.Refused -> { notice = e.why; noticeAt = clock; buzz(HapticFeedbackConstants.REJECT) }
            is Event.Alarm -> {
                buzz(HapticFeedbackConstants.LONG_PRESS)
                for (i in 0..2) { hit(e.station, t + i * Conductor.GRID, .24f); ring(e.station, t + i * Conductor.GRID, ALERT, 70f) }
            }
            Event.DayEnd -> dusk = now
            Event.GiftTaken -> gifted = now
            Event.Over -> for (i in 0..5) { hit(s.state.fatal, now + i * Conductor.GRID * 2, .3f); ring(s.state.fatal, now + i * Conductor.GRID * 2, ALERT, 120f) }
            Event.Unlinked, is Event.Tap, is Event.Grab, is Event.Placed, Event.Back -> Unit
        }
    }
    private fun buzz(k: Int) { if (store.haptics) performHapticFeedback(k) }

    private fun camera(s: Sim, dt: Float) {
        shownReveal += (s.reveal() - shownReveal) * min(1f, dt * .8f)
        cam.w = width.toFloat(); cam.h = height.toFloat(); cam.upright = upright
        cam.oy = (top - dock) / 2
        val r = shownReveal
        val base = if (cam.upright) min(cam.w / (840f * r + 70f), (cam.h - top - dock) / (1600f * r + 120f))
            else min(cam.w / (1600f * r + 120f), (cam.h - dock) / (840f * r + 70f))
        val intro = ((clock - opened) / 1.1f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }
        cam.scale = base * zoom * (1.14f - .14f * intro)
        val rx = 700f * r; val ry = 380f * r
        panX = panX.coerceIn(-rx, rx); panY = panY.coerceIn(-ry, ry)
        cam.cx = s.land.center.x + panX
        cam.cy = s.land.center.y + panY
        val end = s.state.phase == Phase.OVER
        focus += ((if (end) 1f else 0f) - focus) * min(1f, dt * 2.2f)
        if (end) s.state.stations.firstOrNull { it.id == s.state.fatal }?.pos?.let {
            cam.cx = lerp(cam.cx, it.x, focus); cam.cy = lerp(cam.cy, it.y, focus); cam.scale = lerp(cam.scale, base * 2.4f, focus)
        }
    }

    // ================================================================ couleurs
    private var night = 0f
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = lerp((a shr sh and 255).toFloat(), (b shr sh and 255).toFloat(), t).toInt() shl sh
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
    private fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    private fun ease(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    private fun nightAt(p: Float) = ease(.62f, .8f, p) * (1 - ease(.93f, 1f, p))
    /** Encre franche, sombre le jour et claire la nuit, jamais grise pendant le crepuscule. */
    private val ink get() = if (night < .5f) INK else PAPER
    private var ground = 0

    // ================================================================ projection
    private fun x(p: V2) = cam.sx(p)
    private fun y(p: V2) = cam.sy(p)
    private fun trace(pts: List<V2>, closed: Boolean): Path {
        path.rewind()
        for (i in pts.indices) if (i == 0) path.moveTo(x(pts[i]), y(pts[i])) else path.lineTo(x(pts[i]), y(pts[i]))
        if (closed) path.close()
        return path
    }
    /** Trait dont la largeur est donnee en unites de monde. */
    private fun band(c: Canvas, pts: List<V2>, w: Float) { stroke.strokeWidth = w * cam.scale; c.drawPath(trace(pts, false), stroke) }
    // ================================================================ ville
    private fun drawWorld(c: Canvas, s: Sim) {
        night = if (dark) 1f else nightAt(s.dayPart)
        val m = s.city.colors
        ground = mix(m.groundDay, m.groundNight, night)
        val water = mix(m.waterDay, m.waterNight, night)
        c.drawColor(ground)
        for (l in s.land.lakes) { fill.color = water; c.drawPath(trace(l, true), fill) }
        for (r in s.land.rivers) { stroke.color = water; band(c, r.pts, r.width) }
        // Ponts : l'eau s'ecarte de part et d'autre de la voie.
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.color = ground
        for (l in s.state.network) for (w in l.wet) band(c, w, LINE_W + 10f)
        stroke.strokeCap = Paint.Cap.ROUND
        drawLines(c, s)
        drawHandles(c, s)
        drawDrag(c, s)
        drawRings(c)
        for (st in s.state.stations) drawStation(c, st)
        for (t in s.state.fleet) for (k in t.wagons downTo 0) { val (p, d) = carAt(s, t, k); drawCar(c, t, k, p, d) }
        for (st in s.state.stations) drawQueue(c, st)
        drawWalks(c, s)
        drawHeld(c, s)
    }

    /** Taille d'une station : naissance, rebonds sur les notes, battement d'alerte. */
    private fun size(st: Station): Float {
        val b = births[st.id]?.let { val x = (clock - it) / .5f; if (x < 0f) 0f else spring(x) } ?: 1f
        var k = 1f
        for (h in hits) if (h.station == st.id) k += h.amp * bounce(clock - h.t0)
        if (st.overload > 0f && !covered) k += (.05f + .13f * st.overload) * conductor.beat()
        return b * k
    }

    private fun resample(p: List<V2>): List<V2> { val t = Track(p); return (0..39).map { t.at(t.length * it / 39f) } }

    private fun skin(s: Sim, l: Line): Skin {
        val k = skins[l.id]
        if (k != null && k.src === l.tracks) return k
        val keys = (0 until l.segments).map { l.stops[it] to l.stops[(it + 1) % l.stops.size] }
        val still = List<List<V2>?>(keys.size) { null }
        // Partie qu'on reprend : rien a animer.
        if (k == null && clock - opened < .1f) return Skin(l.tracks, keys, still, still, keys.map { false }, clock).also { skins[l.id] = it }
        val old = HashMap<Pair<Int, Int>, List<V2>>()
        k?.keys?.forEachIndexed { i, key -> old[key] = shown(k, i) }
        val fresh = keys.map { (a, b) -> (a to b) !in old && (b to a) !in old }
        val from = keys.mapIndexed { i, (a, b) ->
            val pa = s.station(a).pos; val pb = s.station(b).pos
            val was = old[a to b] ?: old[b to a]?.reversed()
                // Troncon neuf : il part du trait que tenait le doigt.
                ?: sketched.firstOrNull { it.first().dist(pa) < 5f } ?: sketched.firstOrNull { it.first().dist(pb) < 5f }?.reversed()
                ?: listOf(pa, pa + V2(.5f, 0f))
            if (was == l.tracks[i].pts) null else resample(was)
        }
        for ((key, p) in old) if (key !in keys && (key.second to key.first) !in keys && key != pulled) ghosts += Ghost(p, LINE_COLORS[l.id], clock)
        return Skin(l.tracks, keys, from, from.mapIndexed { i, f -> f?.let { resample(l.tracks[i].pts) } }, fresh, clock).also { skins[l.id] = it }
    }
    /** Troncon que le doigt ecarte. */
    private var pulled: Pair<Int, Int>? = null
    private fun held(l: Line, key: Pair<Int, Int>) = (drag as? Drag.Seg)?.let { it.line == l.id && (it.a to it.b == key || it.b to it.a == key) } ?: false

    /** Troncon lache : il revient en place comme une corde. */
    private fun snap(s: Sim, g: Drag.Seg) {
        val l = s.line(g.line) ?: return
        val k = skins[l.id]?.takeIf { it.src === l.tracks } ?: return
        if (sketched.size < 2) return
        val pts = sketched[0] + sketched[1].reversed()
        val from = k.keys.mapIndexed { i, key -> resample(if (key == g.a to g.b) pts else if (key == g.b to g.a) pts.reversed() else shown(k, i)) }
        skins[l.id] = Skin(k.src, k.keys, from, k.src.map { resample(it.pts) }, k.fresh.map { false }, clock)
    }

    private fun shown(k: Skin, i: Int): List<V2> {
        val a = k.from[i]; val x = (clock - k.t0) / .34f
        if (a == null || x >= 1f) return k.src[i].pts
        val b = k.to[i]!!; val e = spring(x)
        return List(a.size) { V2(lerp(a[it].x, b[it].x, e), lerp(a[it].y, b[it].y, e)) }
    }

    private fun drawLines(c: Canvas, s: Sim) {
        val live = s.state.network.map { it.id }
        for (id in skins.keys.filter { it !in live }) { val k = skins.remove(id)!!; for (i in k.keys.indices) ghosts += Ghost(shown(k, i), LINE_COLORS[id], clock) }
        ghosts.removeAll { clock - it.t0 > .28f }
        // Un troncon retire s'amincit jusqu'a disparaitre.
        for (g in ghosts) { val x = 1f - (clock - g.t0) / .28f; stroke.color = g.color; band(c, g.pts, LINE_W * x * x) }
        for (l in s.state.network) {
            val k = skin(s, l)
            stroke.color = tint(l.id)
            for (i in k.keys.indices) if (held(l, k.keys[i])) { stroke.color = alpha(tint(l.id), .3f); band(c, shown(k, i), LINE_W * .5f); stroke.color = tint(l.id) }
                else band(c, shown(k, i), LINE_W * (1f + .55f * swell[l.id]))
            // Une onde parcourt le troncon neuf.
            val x = (clock - k.t0 - .08f) / .42f
            if (x in 0f..1f) for (i in k.keys.indices) if (k.fresh[i]) {
                val t = k.src[i]; val m = t.length * x; val w = 46f * sin(PI.toFloat() * x)
                stroke.color = mix(LINE_COLORS[l.id], PAPER, .45f)
                band(c, (0..8).map { t.at((m + w * (it / 4f - 1f)).coerceIn(0f, t.length)) }, LINE_W * .5f)
            }
        }
    }

    private fun seat(s: Sim, t: Tram, i: Int): V2 {
        val (p, d) = carAt(s, t, i / Tram.SEATS)
        val j = i % Tram.SEATS
        return p + d * (11f - (j / 2) * 11f) + d.perp() * (if (j % 2 == 0) -4.9f else 4.9f)
    }

    /** Voyageurs qui montent ou descendent : ils arrivent sur leur note. */
    private fun drawWalks(c: Canvas, s: Sim) {
        walks.removeAll { clock >= it.t1 }
        val u = cam.scale
        for (w in walks) {
            val st = s.state.stations.firstOrNull { it.id == w.station } ?: continue
            val t = s.state.fleet.firstOrNull { it.id == w.tram } ?: continue
            val a = seat(s, t, w.seat).let { V2(x(it), y(it)) }
            val q = if (w.way < 0) V2(x(st.pos), y(st.pos)) else slot(st, if (w.way == 1) w.slot else st.waiting.size - 1, max(1, st.waiting.size))
            val raw = ((clock - w.t0) / (w.t1 - w.t0)).coerceIn(0f, 1f)
            val e = raw * raw * (3 - 2 * raw)
            val k = if (w.way == 1) e else 1f - e
            // k = 0 cote station, 1 dans le tram.
            val p = q + (a - q) * k
            val r = (if (w.way < 0) lerp(9f, 4.4f, k) else lerp(7.4f, 4.4f, k)) + 2.4f * sin(PI.toFloat() * raw)
            shape(w.kind, p.x, p.y, r * u)
            stroke.color = ground; stroke.strokeWidth = 4f * u; c.drawPath(path, stroke)
            fill.color = ink; c.drawPath(path, fill)
        }
    }

    private fun drawRings(c: Canvas) {
        rings.removeAll { clock - it.t0 > .7f }
        hits.removeAll { clock - it.t0 > .8f }
        for (r in rings) {
            val x = (clock - r.t0) / .7f
            if (x < 0f) continue
            val e = 1f - (1f - x) * (1f - x) * (1f - x)
            stroke.color = alpha(if (r.color == 0) ink else r.color, .75f * (1f - x))
            stroke.strokeWidth = (4.5f * (1f - x) + .5f) * cam.scale
            c.drawCircle(x(r.at), y(r.at), (20f + r.size * e) * cam.scale, stroke)
        }
    }

    /** Une ligne choisie dans la legende ressort, les autres s'effacent. */
    private fun tint(line: Int) = if (picked < 0 || picked == line || sim?.line(picked) == null) LINE_COLORS[line] else mix(ground, LINE_COLORS[line], .28f)

    private fun drawHandles(c: Canvas, s: Sim) {
        for (l in s.state.network) for (end in listOf(false, true)) s.handle(l, end)?.let { goal ->
            val a = s.station(if (end) l.stops.last() else l.stops.first()).pos
            // Le terminus pivote autour de sa station quand la ligne change.
            val key = l.id * 2 + if (end) 1 else 0
            // Le bout tenu par le doigt porte lui-meme sa barre.
            if ((drag as? Drag.End)?.let { it.line == l.id && it.end == end } == true || retracts.any { it.grip == key }) { grips[key] = a; return@let }
            val h = (grips[key] ?: a).let { g -> val k = min(1f, frame * 16f); V2(lerp(g.x, goal.x, k), lerp(g.y, goal.y, k)) }
            grips[key] = h
            // Terminus : la voie se termine par une barre en travers.
            val n = (h - a).unit().perp() * 12f
            stroke.color = tint(l.id); band(c, listOf(a, h), LINE_W); band(c, listOf(h + n, h - n), LINE_W)
        }
    }

    /** La station est sa forme, en aplat, detachee des voies par un lisere. */
    private val halos = HashMap<Int, Float>()
    private fun drawStation(c: Canvas, st: Station) {
        val k = size(st)
        if (k <= 0f) return
        val u = cam.scale
        val w = (if (st.hub) spring((clock - hubAt.getOrPut(st.id) { if (clock - opened < .1f) -9f else clock }) / .45f) else 0f)
        val r = (22f + 3f * w) * (1f + .16f * (glow[st.id] ?: 0f)) * k * u
        val px = x(st.pos); val py = y(st.pos)
        shape(st.kind, px, py, r)
        val halo = max(w, halos.getOrDefault(st.id, 0f).let { it + ((if (hover == st.id) 1f else 0f) - it) * min(1f, frame * 18f) }.also { halos[st.id] = it })
        if (halo > .02f) {
            // L'anneau sort de la forme.
            stroke.color = ground; stroke.strokeWidth = max(9f, 24f * halo) * u; c.drawPath(path, stroke)
            stroke.color = ink; stroke.strokeWidth = 18f * halo * u; c.drawPath(path, stroke)
            stroke.color = ground; stroke.strokeWidth = (9f + 2f * halo) * u; c.drawPath(path, stroke)
        } else { stroke.color = ground; stroke.strokeWidth = 9f * u; c.drawPath(path, stroke) }
        // Angles a peine adoucis, comme le reste du plan.
        stroke.color = ink; stroke.strokeWidth = 3f * u; c.drawPath(path, stroke)
        fill.color = ink; c.drawPath(path, fill)
        if (st.overload > 0f) {
            // Trop de monde : la forme se remplit de rouge, de bas en haut.
            val e = r * 1.35f
            c.save()
            c.clipRect(px - e, py + e - 2 * e * st.overload.coerceIn(0f, 1f), px + e, py + e)
            val red = mix(ALERT, 0xFFFF6A5A.toInt(), .5f + .5f * conductor.beat() - .5f)
            stroke.color = red; c.drawPath(path, stroke)
            fill.color = red; c.drawPath(path, fill)
            c.restore()
        }
    }

    private fun drawCar(c: Canvas, t: Tram, k: Int, p: V2, d: V2) {
        val u = cam.scale
        c.save()
        c.translate(x(p), y(p))
        val e = cam.turn(d)
        c.rotate(Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat())
        val born = cars.getOrPut(t.id * 8 + k) { if (clock - opened < .1f) -9f else clock }
        val g = spring((clock - born) / .4f).let { if (clock - born > .4f) 1f else it }
        c.scale(g, g)
        fun box(a: Float, b: Float, r: Float, q: Paint) = c.drawRoundRect(-a * u, -b * u, a * u, b * u, r * u, r * u, q)
        // Tram souleve : il ne reste que sa place sur la voie.
        val gone = dragTram == t.id && moved
        fill.color = ground; box(20f, 12f, 6f, fill)
        fill.color = mix(tint(t.line), INK, .14f).let { if (gone) alpha(it, .3f) else it }; box(18.5f, 10.5f, 4.5f, fill)
        c.restore()
        if (gone) return
        for (i in 0 until Tram.SEATS) {
            val j = k * Tram.SEATS + i
            val r = t.riders.getOrNull(j) ?: break
            if (walks.any { it.way == 1 && it.tram == t.id && it.seat == j }) continue
            val q = sim?.let { seat(it, t, j) } ?: break
            glyph(c, r, x(q), y(q), 4.4f * u, -1)
        }
    }

    private fun shape(k: Place, px: Float, py: Float, r: Float) {
        path.rewind()
        Glyphs.of(k).forEachIndexed { i, v -> if (i == 0) path.moveTo(px + v.x * r, py + v.y * r) else path.lineTo(px + v.x * r, py + v.y * r) }
        path.close()
    }
    private fun glyph(c: Canvas, k: Place, px: Float, py: Float, r: Float, color: Int) {
        shape(k, px, py, r)
        fill.color = color
        c.drawPath(path, fill)
    }

    /** Place i d'une file de n voyageurs : a droite de la station, dessous quand le telephone est debout. */
    private fun slot(st: Station, i: Int, n: Int): V2 {
        val u = cam.scale
        val cols = if (n > 8) 6 else 4
        val gap = 19.5f * u
        val far = if (st.hub) 42f else 31f
        val left = x(st.pos) + if (cam.upright) -min(n, cols) * gap / 2 else far * u
        val up = y(st.pos) + if (cam.upright) far * u else -21f * u
        return V2(left + (i % cols + .5f) * gap, up + (i / cols + .5f) * gap)
    }

    private fun drawQueue(c: Canvas, st: Station) {
        val size = st.waiting.size
        if (size == 0) return
        val u = cam.scale
        val n = min(size, 24)
        val landing = walks.count { it.way == 0 && it.station == st.id }
        val gone = slides.filter { it.station == st.id && clock - it.t0 < .22f }
        val at = Array(n) { i ->
            var p = slot(st, i, size)
            // Un depart : ceux de derriere avancent d'une place.
            for (g in gone) if (i >= g.slot) { val e = 1f - spring((clock - g.t0) / .22f); p += (slot(st, i + 1, size + 1) - slot(st, i, size)) * e }
            p
        }
        val pop = spawns[st.id]?.let { (clock - it) / .3f } ?: 1f
        fun r(i: Int) = 7.4f * u * (if (i >= size - landing) 0f else if (i == size - 1 && pop < 1f) (if (pop < 0f) 0f else spring(pop)) else 1f)
        // Un lisere de la couleur du fond detache chaque forme des voies qui passent dessous.
        for (i in 0 until n) if (r(i) > 0f) {
            shape(st.waiting[i], at[i].x, at[i].y, r(i))
            stroke.color = ground; stroke.strokeWidth = 5f * u
            c.drawPath(path, stroke)
        }
        for (i in 0 until n) if (r(i) > 0f) glyph(c, st.waiting[i], at[i].x, at[i].y, r(i), ink)
    }

    /** Trait tenu : il suit le doigt sans retard au bout, et passe en douceur d'un coude a l'autre. */
    private fun follow(arm: Int, key: Any, target: List<V2>, first: List<V2>? = null): List<V2> {
        val goal = resample(if (target.size < 2) listOf(target[0], target[0] + V2(.5f, 0f)) else target)
        val old = if (liveKey[arm] == key) live[arm] else first?.let { resample(it) }
        val k = min(1f, frame * 20f)
        val now = if (old == null) goal else List(goal.size) { val w = it / (goal.size - 1f); val e = k + (1 - k) * w * w * w; V2(lerp(old[it].x, goal[it].x, e), lerp(old[it].y, goal[it].y, e)) }
        live[arm] = now; liveKey[arm] = key
        return now
    }
    /** Barre de terminus au bout d'un trait. */
    private fun bar(c: Canvas, p: List<V2>) {
        val t = Track(p)
        if (t.length < 26f) return
        val n = (p.last() - t.at(t.length - 6f)).unit().perp() * 12f
        band(c, listOf(p.last() + n, p.last() - n), LINE_W)
    }

    private fun drawDrag(c: Canvas, s: Sim) {
        slides.removeAll { clock - it.t0 > .3f }
        retracts.removeAll { clock - it.t0 > .22f }
        for (r in retracts) {
            val x = (clock - r.t0) / .22f
            val t = Track(r.pts); val m = t.length * (1f - x * x)
            val p = (0..24).map { t.at(m * it / 24f) }
            stroke.color = r.color; band(c, p, LINE_W); bar(c, p)
        }
        val g = drag
        if (g !is Drag.New && g !is Drag.End && g !is Drag.Seg) { sketched = emptyList(); sketchOf = null; pulled = null; liveKey.fill(null); return }
        val f = finger
        when (g) {
            is Drag.New -> {
                val col = LINE_COLORS[picked.takeIf { it >= 0 && s.line(it) == null } ?: s.lineFree() ?: return]
                stroke.color = col
                sketched = listOf(follow(0, g.from, s.sketch(g.from, null, true, f)))
                band(c, sketched[0], LINE_W); bar(c, sketched[0])
            }
            is Drag.End -> s.line(g.line)?.takeIf { !it.loop }?.let { l ->
                stroke.color = LINE_COLORS[l.id]
                val a = if (g.end) l.stops.last() else l.stops.first()
                sketched = listOf(follow(0, a, s.sketch(a, l, g.end, f)))
                band(c, sketched[0], LINE_W); bar(c, sketched[0])
            }
            is Drag.Seg -> s.line(g.line)?.let { l ->
                stroke.color = LINE_COLORS[l.id]
                // Au premier contact, les deux brins sont les deux moities du troncon.
                var one: List<V2>? = null; var two: List<V2>? = null
                val i = (0 until l.segments).firstOrNull { l.stops[it] == g.a && l.stops[(it + 1) % l.stops.size] == g.b }
                if (liveKey[1] == null && i != null) {
                    val t = l.tracks[i]
                    val m = (0..60).minBy { t.at(t.length * it / 60f).dist(f) } / 60f * t.length
                    one = (0..30).map { t.at(m * it / 30f) }
                    two = (0..30).map { t.at(t.length - (t.length - m) * it / 30f) }
                }
                sketched = listOf(follow(0, g.a, s.sketch(g.a, null, true, f), one), follow(1, g.b, s.sketch(g.b, null, true, f), two))
                pulled = g.a to g.b
                band(c, sketched[0] + sketched[1].reversed(), LINE_W)
            }
            else -> Unit
        }
        sketchOf = g
    }

    /** Le geste s'arrete : ce qui n'est pas pose retourne d'ou il vient. */
    private fun release(s: Sim) {
        val g = drag ?: return
        if (g !== sketchOf || sketched.isEmpty()) return
        val p = sketched[0]
        when (g) {
            is Drag.New -> if (Track(p).length > 30f) { s.lineFree()?.let { free -> retracts += Retract(p, LINE_COLORS[picked.takeIf { it >= 0 && s.line(it) == null } ?: free], -1, clock) }; s.events += Event.Back }
            is Drag.End -> if (s.line(g.line)?.loop == false && Track(p).length > 30f) { retracts += Retract(p, LINE_COLORS[g.line], g.line * 2 + if (g.end) 1 else 0, clock); s.events += Event.Back }
            is Drag.Seg -> { snap(s, g); s.events += Event.Back }
            else -> Unit
        }
    }

    /** Tram souleve de sa voie. */
    private fun drawHeld(c: Canvas, s: Sim) {
        val t = (drag as? Drag.Car)?.let { g -> s.state.fleet.firstOrNull { it.id == g.id } } ?: return
        if (!moved) return
        val u = cam.scale * heldK
        val col = aim(s)?.id ?: t.line
        c.save(); c.translate(heldX, heldY); c.rotate(Math.toDegrees(heldA.toDouble()).toFloat())
        fill.color = ground; c.drawRoundRect(-21f * u, -13f * u, 21f * u, 13f * u, 6f * u, 6f * u, fill)
        fill.color = mix(LINE_COLORS[col], INK, .14f); c.drawRoundRect(-18.5f * u, -10.5f * u, 18.5f * u, 10.5f * u, 4.5f * u, 4.5f * u, fill)
        c.restore()
        val co = cos(heldA); val si = sin(heldA)
        for (j in 0 until min(Tram.SEATS, t.riders.size)) {
            val a = (11f - (j / 2) * 11f) * u; val b = (if (j % 2 == 0) -4.9f else 4.9f) * u
            glyph(c, t.riders[j], heldX + a * co - b * si, heldY + a * si + b * co, 4.4f * u, -1)
        }
    }

    // ================================================================ tableau de bord
    private class Item(val kind: Gift?, val line: Int, val x: Float, val y: Float)
    private var items = emptyList<Item>()
    /** Couleur choisie dans la legende, -1 si aucune. */
    private var picked = -1
    private val side get() = 30 * dp

    private fun drawHud(c: Canvas, s: Sim) {
        val g = s.state
        // Voyageurs transportes et heure de la journee.
        text.textAlign = Paint.Align.LEFT
        // Le compteur avance quand le voyageur touche la station, sur sa note.
        if (clock >= scored) shownScore = g.delivered
        text.color = ink; text.textSize = 30 * dp * (1f + .12f * bounce(clock - scored))
        c.drawText(shownScore.toString(), side + 44 * dp, 43 * dp, text)
        text.textSize = 13 * dp
        c.drawText("Jour ${g.day + 1}", side + 44 * dp, 60 * dp, text)
        val r = 15 * dp * (1f + .22f * bounce(clock - dusk)); val cx = side + 18 * dp; val cy = 40 * dp
        stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .2f)
        c.drawCircle(cx, cy, r, stroke)
        stroke.color = ink
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360 * s.dayPart, false, stroke)
        fill.color = ink; c.drawCircle(cx, cy, 6 * dp, fill)
        if (night > .02f) { fill.color = ground; c.drawCircle(cx + 3.5f * dp, cy - 2 * dp, 5.4f * dp * night, fill) }

        // Temps et menu.
        for (i in 0..3) {
            val bx = button(i)
            val z = 1f - .16f * bounce(clock - tapAt[i])
            c.save(); c.scale(z, z, bx, 40 * dp)
            val on = i < 3 && speed == i
            if (i < 3) lit[i] += ((if (on) 1f else 0f) - lit[i]) * min(1f, frame * 14f)
            val a = if (i < 3) lit[i] else 0f
            fill.color = alpha(ink, .1f); c.drawCircle(bx, 40 * dp, 19 * dp, fill)
            if (a > .01f) { fill.color = ink; c.drawCircle(bx, 40 * dp, 19 * dp * a, fill) }
            fill.color = mix(ink, ground, a)
            val y0 = 40 * dp; val q = 6 * dp
            fun tri(ox: Float) { path.rewind(); path.moveTo(ox - q * .7f, y0 - q); path.lineTo(ox + q * .9f, y0); path.lineTo(ox - q * .7f, y0 + q); path.close(); c.drawPath(path, fill) }
            when (i) {
                0 -> { c.drawRect(bx - q * .9f, y0 - q, bx - q * .25f, y0 + q, fill); c.drawRect(bx + q * .25f, y0 - q, bx + q * .9f, y0 + q, fill) }
                1 -> tri(bx)
                2 -> { tri(bx - q * .7f); tri(bx + q * .7f) }
                3 -> for (k in -1..1) c.drawRect(bx - q, y0 + k * q * .8f - dp, bx + q, y0 + k * q * .8f + dp, fill)
            }
            c.restore()
        }

        // Legende : une rangee de pastilles, les lignes puis la reserve.
        val list = LINE_COLORS.indices.map { null to it } + listOf(Gift.TRAM to 0, Gift.WAGON to 0, Gift.POLE to 0, Gift.PONT to 0)
        val step = 46 * dp
        val y0 = height - 34 * dp
        val n0 = LINE_COLORS.size
        items = if (upright) list.mapIndexed { i, (k, l) ->
            // Debout : la reserve au-dessus des lignes.
            if (i < n0) Item(k, l, width / 2f + (i - (n0 - 1) / 2f) * step, y0) else Item(k, l, width / 2f + (i - n0 - 1.5f) * 58 * dp, y0 - 50 * dp)
        } else {
            var px = width / 2f - (list.size * step + 22 * dp) / 2 + step / 2
            list.mapIndexed { i, (k, l) -> if (i == n0) px += 22 * dp; Item(k, l, px, y0).also { px += step } }
        }
        val disc = mix(ground, ink, .1f)
        for (it in items) {
            if (it.kind == null) {
                if (it.line >= g.lines) { fill.color = disc; c.drawCircle(it.x, it.y, 5 * dp, fill); continue }
                val col = LINE_COLORS[it.line]
                // Pastille pleine : ligne en service. Anneau : couleur libre.
                used[it.line] += ((if (s.line(it.line) != null) 1f else 0f) - used[it.line]) * min(1f, frame * 12f)
                // Couleur nouvelle : le point grandit et prend sa teinte.
                owned[it.line] += (1f - owned[it.line]) * min(1f, frame * 7f)
                val o = owned[it.line]
                val h0 = holdPart(it.line)
                val z = dp * lerp(5f, 15f, o) * (1f + .2f * bounce(clock - lineTap[it.line])) * (1f - .18f * h0)
                fill.color = mix(disc, col, o); c.drawCircle(it.x, it.y, z, fill)
                if (used[it.line] < .98f) { fill.color = ground; c.drawCircle(it.x, it.y, z * .733f * o * (1f - used[it.line]), fill) }
                chosen[it.line] += ((if (picked == it.line) 1f else 0f) - chosen[it.line]) * min(1f, frame * 16f)
                val q = chosen[it.line]
                if (q > .02f) { stroke.color = alpha(ink, q); stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, lerp(13f, 19.5f, q) * dp, stroke) }
                val h = holdPart(it.line)
                if (h > .2f) {
                    stroke.color = ink; stroke.strokeWidth = 3 * dp
                    c.drawArc(it.x - 20 * dp, it.y - 20 * dp, it.x + 20 * dp, it.y + 20 * dp, -90f, 360 * h, false, stroke)
                    label(c, "Maintenir pour supprimer la ligne", it.x, it.y - 40 * dp, ((h - .2f) * 6f).coerceAtMost(1f))
                }
            } else {
                val n = when (it.kind) { Gift.TRAM -> s.tramsFree(); Gift.WAGON -> s.wagonsFree(); Gift.POLE -> s.hubsFree(); else -> s.bridgesFree() }
                // Un materiel jamais recu n'est encore qu'un point.
                if (it.kind == Gift.WAGON && g.wagons == 0 || it.kind == Gift.POLE && g.hubs == 0) { fill.color = disc; c.drawCircle(it.x, it.y, 5 * dp, fill); continue }
                val b = when (it.kind) { Gift.TRAM -> 0; Gift.WAGON -> 1; Gift.POLE -> 2; else -> 3 }
                if (stock[b] != n) { if (stock[b] >= 0) stockAt[b] = clock; stock[b] = n }
                val z = 1f + .16f * bounce(clock - gifted) + .14f * bounce(clock - stockAt[b])
                fill.color = disc; c.drawCircle(it.x, it.y, 19 * dp * z, fill)
                icon(c, it.kind, it.x, it.y, if (n > 0) ink else mix(disc, ink, .3f), z)
                if (n > 0) {
                    fill.color = ink; c.drawCircle(it.x + 14 * dp, it.y - 14 * dp, 8.5f * dp * (1f + .4f * bounce(clock - stockAt[b])), fill)
                    text.textAlign = Paint.Align.CENTER; text.textSize = 11 * dp; text.color = ground
                    c.drawText(n.toString(), it.x + 14 * dp, it.y - 10 * dp, text)
                }
            }
        }
        flies.removeAll { clock - it.t0 > .32f }
        for (f in flies) chip(f.kind)?.let { to ->
            val e = ((clock - f.t0) / .32f).let { it * it * (3 - 2 * it) }
            icon(c, f.kind, lerp(f.x, to.x, e), lerp(f.y, to.y, e), f.color, lerp(1.5f, 1f, e))
        }
        (drag as? Drag.Item)?.let {
            c.save(); c.translate(heldX, heldY); c.rotate(Math.toDegrees(heldA.toDouble()).toFloat())
            val a = aim(s)
            icon(c, it.kind, 0f, 0f, if (a != null) mix(LINE_COLORS[a.id], INK, .14f) else ink, heldK)
            c.restore()
        }

        val lesson = lesson(s)
        // Un message sort avant que le suivant entre ; un refus secoue la tete.
        val want = if (clock - noticeAt < 2.2f) notice else lesson ?: ""
        if (tip != want && (tipA < .05f || want == notice && notice.isNotEmpty())) tip = want
        tipA += ((if (tip == want && want.isNotEmpty()) 1f else 0f) - tipA) * min(1f, frame * 14f)
        val since = clock - noticeAt
        val shake = if (tip == notice && since < .6f) 7 * dp * sin(since * 46f) * exp(-since * 7f) else 0f
        if (tip.isNotEmpty() && tipA > .03f) label(c, tip, width / 2f, height - dock - 20 * dp + (1f - tipA) * 14 * dp, tipA, shake)
    }

    private fun button(i: Int) = width - side - (3 - i) * 46 * dp - 19 * dp

    private fun label(c: Canvas, t: String, cx: Float, cy: Float, a: Float = 1f, dx: Float = 0f) {
        text.textSize = 14 * dp; text.textAlign = Paint.Align.CENTER
        val room = width - 44 * dp
        text.measureText(t).let { if (it > room) text.textSize *= room / it }
        val w = text.measureText(t) / 2 + 14 * dp
        val x0 = cx.coerceIn(w + 8 * dp, max(w + 8 * dp, width - w - 8 * dp)) + dx
        fill.color = alpha(ink, a)
        c.drawRoundRect(x0 - w, cy - 17 * dp, x0 + w, cy + 13 * dp, 15 * dp, 15 * dp, fill)
        text.color = alpha(ground, a)
        c.drawText(t, x0, cy + 3 * dp, text)
    }

    private fun icon(c: Canvas, k: Gift, px: Float, py: Float, color: Int, z: Float = 1f) {
        val u = dp * z
        fill.color = color; stroke.color = color; stroke.strokeWidth = 2.4f * u
        when (k) {
            Gift.TRAM -> {
                c.drawRoundRect(px - 11 * u, py - 6.5f * u, px + 11 * u, py + 6.5f * u, 3 * u, 3 * u, fill)
            }
            Gift.WAGON -> c.drawRoundRect(px - 10 * u, py - 6 * u, px + 10 * u, py + 6 * u, 3 * u, 3 * u, stroke)
            Gift.POLE -> { c.drawCircle(px, py, 10f * u, stroke); c.drawCircle(px, py, 5.5f * u, fill) }
            Gift.PONT -> { c.drawLine(px - 11 * u, py - 5 * u, px + 11 * u, py - 5 * u, stroke); c.drawArc(px - 7 * u, py - 3 * u, px + 7 * u, py + 13 * u, 180f, 180f, false, stroke) }
            Gift.LIGNE -> c.drawCircle(px, py, 9 * u, stroke)
        }
    }

    private fun lesson(s: Sim): String? {
        val g = s.state
        if (store.lessons >= 4) return null
        val done = when (store.lessons) {
            0 -> g.network.isNotEmpty()
            1 -> g.network.any { it.stops.size >= 3 }
            2 -> g.delivered >= 12
            else -> g.fleet.size >= 3 || g.day >= 1
        }
        if (done) store.lessons++
        return when (store.lessons) {
            0 -> "Trace d'une station à une autre pour ouvrir une ligne"
            1 -> "Tire le bout de la ligne vers une troisième station"
            2 -> "Chaque voyageur a la forme de la station où il va"
            3 -> "Glisse un tram de la réserve sur une ligne chargée"
            else -> null
        }
    }

    // ================================================================ gestes
    private sealed interface Drag {
        class New(val from: Int) : Drag
        class End(val line: Int, val end: Boolean) : Drag
        class Seg(val line: Int, val a: Int, val b: Int) : Drag
        class Item(val kind: Gift) : Drag
        class Car(val id: Int) : Drag
        class Hold(val line: Int, val t0: Float) : Drag
        data object Pan : Drag
        data object Erase : Drag
        data object Hud : Drag
    }
    private var drag: Drag? = null
    private val dragTram get() = (drag as? Drag.Car)?.id ?: -1
    private var finger = V2(0f, 0f)
    private var touchX = 0f
    private var touchY = 0f
    private var over = -1
    private var hover = -1
    private var pen = false

    private fun near(s: Sim, p: V2, r: Float) = s.state.stations.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < r }
    /** Le S Pen est precis : zone de contact plus fine que pour le doigt. */
    private fun reach() = max(if (pen) 24f else 30f, (if (pen) 13f else 25f) * dp / cam.scale)

    private fun holdPart(line: Int): Float = (drag as? Drag.Hold)?.takeIf { it.line == line && sim?.line(line) != null }?.let { ((clock - it.t0) / .8f).coerceIn(0f, 1f) } ?: 0f
    private fun checkHold() {
        val h = drag as? Drag.Hold ?: return
        if (sim?.line(h.line) != null && clock - h.t0 > .8f) {
            picked = -1; sim?.let { s -> s.line(h.line)?.let(s::close) }; buzz(HapticFeedbackConstants.LONG_PRESS); drag = Drag.Hud }
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val s = sim ?: return false
        pen = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        val was = hover
        hover = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) -1 else near(s, cam.world(e.x, e.y), reach())?.id ?: -1
        if (hover >= 0 && hover != was) buzz(HapticFeedbackConstants.CLOCK_TICK)
        return true
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = sim ?: return false
        if (covered) return true
        // Paume posee : tant que le stylet touche, les autres contacts sont ignores.
        val stylus = (0 until e.pointerCount).firstOrNull { e.getToolType(it) == MotionEvent.TOOL_TYPE_STYLUS || e.getToolType(it) == MotionEvent.TOOL_TYPE_ERASER }
        if (stylus != null) {
            val mine = e.actionIndex == stylus
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> if (mine) {
                    gesture = null; pen = true; requestUnbufferedDispatch(e)
                    down(s, e.getX(stylus), e.getY(stylus), e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0 || e.getToolType(stylus) == MotionEvent.TOOL_TYPE_ERASER)
                }
                MotionEvent.ACTION_MOVE -> {
                    for (h in 0 until e.historySize) move(s, e.getHistoricalX(stylus, h), e.getHistoricalY(stylus, h))
                    move(s, e.getX(stylus), e.getY(stylus))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (mine) up(s, e.getX(stylus), e.getY(stylus))
                MotionEvent.ACTION_CANCEL -> { giveBack(); cancel() }
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pen = false; gesture = null; down(s, e.x, e.y, false) }
            MotionEvent.ACTION_POINTER_DOWN -> { giveBack(); cancel(); if (e.pointerCount == 2) gesture = Gesture(e) }
            MotionEvent.ACTION_MOVE -> {
                val g = gesture
                if (g != null) { if (e.pointerCount >= 2) twoFingers(g, e) }
                else { for (h in 0 until e.historySize) move(s, e.getHistoricalX(h), e.getHistoricalY(h)); move(s, e.x, e.y) }
            }
            MotionEvent.ACTION_POINTER_UP -> Unit
            MotionEvent.ACTION_UP -> { if (gesture == null) up(s, e.x, e.y); gesture = null }
            MotionEvent.ACTION_CANCEL -> { giveBack(); cancel(); gesture = null }
        }
        return true
    }

    private fun cancel() { sim?.let(::release); drag = null; over = -1; hover = -1 }

    /** Geste interrompu : l'objet tenu rentre seul. */
    private fun giveBack() {
        when (val g = drag) {
            is Drag.Item -> flies += Fly(g.kind, heldX, heldY, ink, clock)
            is Drag.Car -> if (moved) sim?.state?.fleet?.firstOrNull { it.id == g.id }?.let(::land)
            else -> Unit
        }
    }

    private fun down(s: Sim, px: Float, py: Float, erase: Boolean) {
        downX = px; downY = py; moved = false; velX = 0f; velY = 0f
        touchX = px; touchY = py; over = -1; hover = -1
        val p = cam.world(px, py); finger = p
        for (i in 0..3) if (hypot(px - button(i), py - 40 * dp) < 23 * dp) {
            if (i < 3) speed = i else onMenu()
            tapAt[i] = clock; s.events += Event.Tap(i)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            drag = Drag.Hud
            return
        }
        items.firstOrNull { abs(px - it.x) < 22 * dp && abs(py - it.y) < 26 * dp }?.let {
            drag = when {
                it.kind == null && it.line >= s.state.lines -> Drag.Hud
                it.kind == null -> Drag.Hold(it.line, clock)
                it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON && s.wagonsFree() > 0 || it.kind == Gift.POLE && s.hubsFree() > 0 -> Drag.Item(it.kind)
                else -> Drag.Hud
            }
            when (drag) {
                is Drag.Hold -> { lineTap[it.line] = clock; s.events += Event.Tap(it.line) }
                is Drag.Item -> { heldX = it.x; heldY = it.y; heldK = 1f; heldA = 0f; s.events += Event.Grab(WORLD_W / 2) }
                else -> Unit
            }
            return
        }
        if (erase) { drag = Drag.Erase; move(s, px, py); return }
        if (store.penOnly && !pen) { drag = Drag.Pan; return }
        val r = reach()
        var bestEnd: Drag.End? = null
        var bestD = r * .8f
        for (l in s.state.network) for (end in listOf(true, false)) s.handle(l, end)?.let { if (it.dist(p) < bestD) { bestD = it.dist(p); bestEnd = Drag.End(l.id, end) } }
        val st = near(s, p, r)
        if (bestEnd != null && (st == null || st.pos.dist(p) > bestD)) {
            drag = bestEnd
            s.events += Event.Grab(p.x)
            over = s.line(bestEnd!!.line)!!.let { if (bestEnd!!.end) it.stops.last() else it.stops.first() }
            return
        }
        if (st != null) {
            if (s.lineFree() == null) { notice = "Toutes les lignes sont utilisées"; noticeAt = clock; drag = Drag.Hud; return }
            drag = Drag.New(st.id); over = st.id
            hit(st.id, clock, .12f); s.events += Event.Grab(st.x)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        s.state.fleet.minByOrNull { s.car(it, 0).first.dist(p) }?.takeIf { s.car(it, 0).first.dist(p) < r * .7f }?.let {
            drag = Drag.Car(it.id)
            val (q, d) = carAt(s, it, 0)
            heldX = x(q); heldY = y(q); heldK = 1f
            heldA = cam.turn(d).let { e -> atan2(e.y, e.x) }
            s.events += Event.Grab(p.x)
            return
        }
        var seg: Drag.Seg? = null
        var segD = r * .75f
        for (l in s.state.network) l.tracks.forEachIndexed { i, t ->
            val d = t.dist(p)
            if (d < segD) { segD = d; seg = Drag.Seg(l.id, l.stops[i], l.stops[(i + 1) % l.stops.size]) }
        }
        drag = seg ?: Drag.Pan
        if (seg != null) s.events += Event.Grab(p.x)
    }

    private fun move(s: Sim, px: Float, py: Float) {
        val g = drag ?: return
        if (hypot(px - downX, py - downY) > 10 * dp) moved = true
        val p = cam.world(px, py)
        when (g) {
            Drag.Pan -> {
                val a = cam.world(touchX, touchY)
                panX += a.x - p.x; panY += a.y - p.y
                camera(s, 0f)
            }
            is Drag.Hold -> if (hypot(px - touchX, py - touchY) > 20 * dp) drag = Drag.Hud
            else -> Unit
        }
        if (g !is Drag.Hold) { touchX = px; touchY = py }
        finger = p
        val st = near(s, p, reach())
        val id = st?.id ?: -1
        val entered = id != over && id >= 0
        when (g) {
            is Drag.New -> if (entered) s.open(g.from, id, picked)?.let { picked = -1; drag = Drag.End(it.id, true) }
            is Drag.End -> if (entered) s.line(g.line)?.let { l ->
                val list = if (g.end) l.stops else l.stops.reversed()
                if (!l.loop && list.size >= 2 && id == list[list.size - 2]) {
                    // Revenir en arriere enleve le dernier arret.
                    hit(list.last(), clock, -.2f)
                    s.remove(l, list.last())
                    if (s.line(g.line) == null) drag = Drag.New(id)
                } else s.extend(l, g.end, id)
            }
            is Drag.Seg -> if (entered) s.line(g.line)?.let { l ->
                if (id == g.a || id == g.b) {
                    if (l.stops.size > 2) { hit(id, clock, -.2f); s.remove(l, id); drag = Drag.Hud }
                } else {
                    val i = (0 until l.segments).firstOrNull { l.stops[it] == g.a && l.stops[(it + 1) % l.stops.size] == g.b }
                    if (i != null && s.insert(l, i, id)) drag = Drag.Seg(l.id, id, g.b)
                }
            }
            Drag.Erase -> if (entered) s.state.network.lastOrNull { id in it.stops }?.let { hit(id, clock, -.2f); s.remove(it, id) }
            is Drag.Item -> hover = if (g.kind == Gift.POLE) id else -1
            else -> Unit
        }
        over = id
    }

    private fun nearestLine(s: Sim, p: V2) = s.state.network.filter { it.tracks.isNotEmpty() }
        .minByOrNull { l -> l.tracks.minOf { it.dist(p) } }?.takeIf { l -> l.tracks.minOf { it.dist(p) } < reach() * 1.5f }

    private fun up(s: Sim, px: Float, py: Float) {
        val g = drag
        // L'icone flotte au-dessus du doigt : c'est elle qui vise.
        val p = if (g is Drag.Item || g is Drag.Car) cam.world(px, py - lift()) else cam.world(px, py)
        var placed = false
        fun put(at: V2) { placed = true; s.events += Event.Placed(at.x); buzz(HapticFeedbackConstants.CONFIRM) }
        fun closest(l: Line) = l.stops.minBy { s.station(it).pos.dist(p) }
        when (g) {
            is Drag.Item -> when (g.kind) {
                Gift.TRAM -> nearestLine(s, p)?.let { l -> s.addTram(l.id, closest(l))?.let { land(it); cars[it.id * 8] = -9f; put(p) } }
                Gift.WAGON -> (s.state.fleet.minByOrNull { s.car(it, 0).first.dist(p) }?.takeIf { s.car(it, 0).first.dist(p) < reach() * 1.6f }
                    ?: nearestLine(s, p)?.let { l -> s.state.fleet.filter { it.line == l.id }.minByOrNull { it.wagons } })
                    ?.let { if (s.addWagon(it)) put(p) }
                Gift.POLE -> (near(s, p, reach() * 1.4f) ?: near(s, cam.world(px, py), reach()))?.let { if (s.addHub(it)) { hit(it.id, clock, .25f); rings += Ring(it.pos, clock, 0, 70f); put(p) } }
                else -> Unit
            }.also { if (!placed) { flies += Fly(g.kind, heldX, heldY, ink, clock); s.events += Event.Back } }
            is Drag.Hold -> { picked = if (picked == g.line) -1 else g.line; buzz(HapticFeedbackConstants.CLOCK_TICK) }
            is Drag.Car -> if (moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val l = nearestLine(s, p)
                if (py > height - dock) { poses[t.id] = cam.world(heldX, heldY); s.recall(t); s.events += Event.Back }
                else if (l != null && l.id != t.line) {
                    val w = t.wagons
                    s.recall(t)
                    s.addTram(l.id, closest(l))?.let { n ->
                        n.wagons = w
                        for (k in 0..w) cars[n.id * 8 + k] = -9f
                        poses.remove(t.id); raws.remove(t.id)
                        land(n); put(p)
                    }
                } else { land(t); s.events += Event.Back }
            }
            else -> Unit
        }
        cancel()
    }

    // ---------------------------------------------------------------- deux doigts
    private class Gesture(e: MotionEvent) {
        var x = (e.getX(0) + e.getX(1)) / 2
        var y = (e.getY(0) + e.getY(1)) / 2
        var span = span(e)
        companion object { fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f) }
    }
    private var gesture: Gesture? = null

    /** Le point de la carte pris entre les deux doigts reste sous les deux doigts. */
    private fun twoFingers(g: Gesture, e: MotionEvent) {
        val s = sim ?: return
        val now = Gesture(e)
        val a = cam.world(g.x, g.y)
        zoom = (zoom * now.span / g.span).coerceIn(.8f, 4f)
        camera(s, 0f)
        val b = cam.world(now.x, now.y)
        panX += a.x - b.x; panY += a.y - b.y
        camera(s, 0f)
        g.x = now.x; g.y = now.y; g.span = now.span
    }

    companion object {
        const val STEP = 1 / 60f
        const val LINE_W = 11f
        const val INK = 0xFF14203F.toInt()
        const val PAPER = 0xFFFFFFFF.toInt()
        const val ALERT = 0xFFE0321F.toInt()
    }
}
