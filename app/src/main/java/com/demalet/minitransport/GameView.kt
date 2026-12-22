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
    /** Debout, une reserve fournie tient sur deux rangs : ouvrages, puis vehicules. */
    private var twoRows = false
    private var dock = 58 * resources.displayMetrics.density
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
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(font, 800, false) }
    private val heavy = Typeface.create(font, 800, false)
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
    private val stock = IntArray(Gift.entries.size) { -1 }
    private val stockAt = FloatArray(Gift.entries.size) { -9f }
    /** Bus gare a cote de sa station : 1 a l'arret, 0 en route. */
    private val parked = HashMap<Int, Float>()
    private val busTurn = HashMap<Int, Float>()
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
    private var idleAt = 0f
    private val itemX = HashMap<Int, Float>()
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
    /** Refus : le materiel qui manque, barre, au-dessus du doigt. */
    private var denied: Gift? = null
    private var deniedAt = -9f
    private var denyX = 0f
    private var denyY = 0f
    private fun deny(k: Gift) { denied = k; deniedAt = clock; denyX = touchX; denyY = touchY; buzz(HapticFeedbackConstants.REJECT) }

    fun start(s: Sim) {
        sim = s
        zoom = 1f; panX = 0f; panY = 0f; speed = 1; acc = 0f; drag = null
        picked = -1
        hits.clear(); rings.clear(); walks.clear(); slides.clear(); ghosts.clear(); skins.clear(); laid.clear(); scraps.clear(); asphaltKey = -1L; roundAt.clear(); pinAt.clear(); pinSeen.clear(); pinFlies.clear(); wayAt.clear(); couple = -1; hops.clear(); bits.clear(); tool = 0
        births.clear(); spawns.clear(); cars.clear(); grips.clear(); sketched = emptyList(); sketchOf = null
        retracts.clear(); flies.clear(); glides.clear(); poses.clear(); raws.clear(); hubAt.clear(); glow.clear(); parked.clear(); busTurn.clear(); liveKey.fill(null)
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
        conductor.tick(dt, s.state.network.size, !covered, if (s.state.phase == Phase.PLAY && speed > 0) s.danger() else 0f)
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
        val ids = (s.state.fleet.map { it.id } + s.state.buses.map { it.id } + s.state.cars.map { it.id }).toHashSet()
        for (id in poses.keys.filter { it !in ids }) {
            val p = poses.remove(id)!!
            raws.remove(id); glides.remove(id)
            craft.remove(id).let { if (it != Gift.ROUTE) flies += Fly(it ?: Gift.TRAM, x(p), y(p), ink, clock) }
        }
        for (t in s.state.fleet) {
            val raw = s.car(t, 0).first
            val was = raws[t.id]
            if (was == null) {
                // Un tram neuf vient de la reserve.
                craft[t.id] = when (modeOf(t.line)) { Mode.METRO -> Gift.METRO; Mode.AVION -> Gift.AVION; Mode.FERRY -> Gift.FERRY; else -> Gift.TRAM }
                if (clock - opened > .1f) source(t)?.let { glides[t.id] = Glide(cam.world(it.x, it.y) - raw, clock, .5f) }
            } else if (raw.dist(was) > 14f + modeOf(t.line).speed * .11f) glides[t.id] = Glide((poses[t.id] ?: was) - raw, clock, .38f)
            raws[t.id] = raw
            poses[t.id] = raw + off(t)
            if (t.line == AIR) parked[t.id] = parked.getOrDefault(t.id, 1f).let { it + ((if (t.stopped) 1f else 0f) - it) * min(1f, frame * 6f) }
        }
        for (b in s.state.buses) {
            craft[b.id] = Gift.BUS
            val (at, d) = s.busPos(b)
            val k = parked.getOrDefault(b.id, 1f).let { it + ((if (b.stopped) 1f else 0f) - it) * min(1f, frame * 9f) }
            parked[b.id] = k
            // Plusieurs bus a la meme station se rangent cote a cote.
            val rank = s.state.buses.filter { it.stopped && it.from == b.from }.indexOf(b).coerceAtLeast(0)
            val raw = at + V2(0f, -(36f + 23f * rank)) * k
            val was = raws[b.id]
            if (was == null) { if (clock - opened > .1f) chip(Gift.BUS)?.let { glides[b.id] = Glide(cam.world(it.x, it.y) - raw, clock, .5f) } }
            else if (raw.dist(was) > 30f) glides[b.id] = Glide((poses[b.id] ?: was) - raw, clock, .38f)
            raws[b.id] = raw
            poses[b.id] = raw + slip(b.id)
            // Gare, il se met a plat ; en route il suit la chaussee.
            val e = cam.turn(d); val goal = if (b.stopped) 0f else atan2(e.y, e.x)
            val now = busTurn[b.id] ?: goal
            val turn = (goal - now + PI.toFloat() / 2).mod(PI.toFloat()) - PI.toFloat() / 2
            busTurn[b.id] = now + turn * min(1f, frame * 14f)
        }
        for (k in s.state.cars) {
            craft[k.id] = Gift.ROUTE
            val (at, d) = s.carPos(k)
            // A l'entree et a la sortie du parking, un court glissement.
            val e = if (k.stopped || k.i == 0 && k.s < 30f) min(1f, frame * 12f) else 1f
            poses[k.id] = if (s.atHome(k)) at else (poses[k.id] ?: at).let { it + (at - it) * e }
            val g = cam.turn(d).let { atan2(it.y, it.x) }
            val now = busTurn[k.id] ?: g
            busTurn[k.id] = now + ((g - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * min(1f, frame * 20f)
        }
        for (st in s.state.stations) {
            val on = st.id == over && (drag is Drag.New || drag is Drag.End || drag is Drag.Seg)
            glow[st.id] = (glow[st.id] ?: 0f).let { it + ((if (on) 1f else 0f) - it) * min(1f, frame * 18f) }
        }
        couple = (drag as? Drag.Item)?.takeIf { it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON }?.takeIf { touchY < height - dock }?.let { train(s, cam.world(touchX, touchY - lift()), it.kind)?.id } ?: -1
        val a = aim(s)
        for (i in swell.indices) swell[i] += ((if (a?.id == i) 1f else 0f) - swell[i]) * min(1f, frame * 16f)
        if (drag is Drag.Item || drag is Drag.Car || drag is Drag.Bus) {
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
    private val craft = HashMap<Int, Gift>()
    private fun source(t: Tram) = if (t.line in TRAMS until AIR) items.firstOrNull { it.kind == null && it.line == t.line } else chip(if (t.line == AIR) Gift.AVION else if (t.line == SEA) Gift.FERRY else Gift.TRAM)
    private fun off(t: Tram) = slip(t.id)
    private fun slip(id: Int): V2 = glides[id]?.let { g -> val x = ((clock - g.t0) / g.time).coerceIn(0f, 1f); g.off * ((1 - x) * (1 - x) * (1 - x)) } ?: V2(0f, 0f)
    private fun carAt(s: Sim, t: Tram, k: Int): Pair<V2, V2> { val (p, d) = s.car(t, k); return p + off(t) to d }
    /** Rame ou le materiel tenu va s'atteler. */
    private var couple = -1
    private fun train(s: Sim, p: V2, k: Gift): Tram? {
        fun gap(t: Tram) = (0 until t.cars).minOf { s.car(t, it).first.dist(p) }
        return s.state.fleet.filter { if (k == Gift.TRAM) it.line < TRAMS && it.locos == 1 else it.line < AIR }.minByOrNull(::gap)?.takeIf { gap(it) < reach() * if (k == Gift.TRAM) .95f else 1.6f }
    }
    private fun chip(k: Gift) = items.firstOrNull { it.kind == k }
    private fun lift() = if (pen && (drag is Drag.Car || drag is Drag.Bus)) 0f else 30 * dp
    /** Ligne visee par le materiel tenu. */
    private fun aim(s: Sim): Line? {
        val g = drag
        val ok = g is Drag.Item && (g.kind == Gift.TRAM || g.kind == Gift.WAGON) || g is Drag.Car && moved
        if (!ok || touchY > height - dock) return null
        return nearestLine(s, cam.world(touchX, touchY - lift()), g is Drag.Item && g.kind == Gift.WAGON)?.takeIf { l -> g !is Drag.Car || s.state.fleet.firstOrNull { it.id == g.id }?.line != l.id }
    }
    /** Le tram part de l'endroit ou il a ete lache. */
    private fun land(id: Int) { cam.world(heldX, heldY).let { poses[id] = it; raws[id] = V2(-9999f, -9999f) } }

    private fun react(e: Event) {
        val s = sim ?: return
        val now = clock + synth.latency
        val t = clock + conductor.on(e) + synth.latency
        fun ring(id: Int, at: Float, color: Int, size: Float) { (s.state.stations.firstOrNull { it.id == id }?.pos ?: s.shop(id)?.body)?.let { rings += Ring(it, at, color, size) } }
        when (e) {
            is Event.Arrive -> { hit(e.station, t, .1f); ring(e.station, t, LINE_COLORS[e.line], 26f) }
            is Event.Board -> { walks += Walk(e.kind, e.station, e.tram, e.seat, e.slot, 1, clock, t); slides += Slide(e.station, e.slot, clock) }
            is Event.Delivered -> {
                walks += Walk(e.kind, e.station, e.tram, e.seat, 0, -1, clock, t)
                // Discret : des dizaines de voyageurs par minute, sans anneau ni rebond marque.
                hit(e.station, t, .04f)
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
            is Event.BusStop -> { hit(e.station, t, .08f); ring(e.station, t, 0, 22f) }
            is Event.BusCalled -> { hit(e.station, now, .2f); ring(e.station, now, 0, 50f); ring(e.station, now + .11f, 0, 80f); buzz(HapticFeedbackConstants.CONFIRM) }
            is Event.Milestone -> { burst(side + 80 * dp, 44 * dp, 46); party = now; buzz(HapticFeedbackConstants.CONFIRM) }
            is Event.Bell -> Unit
            is Event.Pin -> Unit
            is Event.Picked -> { pinFlies += PinFly(e.shop, e.car, clock, max(t, clock + .22f)); scored = t; hit(e.shop, t, .06f) }
            is Event.NewHouse -> births[e.id] = t
            is Event.NewShop -> { births[e.id] = t; s.shop(e.id)?.let { rings += Ring(it.body, t + .05f, townColor(it.color), 70f); rings += Ring(it.body, t + Conductor.GRID, townColor(it.color), 110f) } }
            is Event.Horn -> ring(e.station, t, LINE_COLORS[SEA], 60f)
            is Event.TakeOff -> { ring(e.station, t, LINE_COLORS[AIR], 60f); ring(e.station, t + Conductor.GRID, LINE_COLORS[AIR], 100f) }
            is Event.Unlocked -> { flies += Fly(Gift.AVION, side + 112 * dp, 62 * dp, ink, now); gifted = now; buzz(HapticFeedbackConstants.LONG_PRESS) }
            is Event.Refused -> deny(e.why.lowercase().let {
                when { "rond-point" in it -> Gift.ROND; "autoroute" in it.lowercase() -> Gift.AUTOROUTE; "Ferry" in it -> Gift.FERRY; "bus" in it -> Gift.BUS; "route" in it -> Gift.ROUTE; "pont" in it -> Gift.PONT; "ligne" in it -> Gift.LIGNE; "aéroport" in it -> Gift.AVION; "métro" in it -> Gift.METRO; "wagon" in it -> Gift.WAGON; else -> Gift.TRAM }
            })
            is Event.Alarm -> {
                buzz(HapticFeedbackConstants.LONG_PRESS)
                for (i in 0..2) { hit(e.station, t + i * Conductor.GRID, .24f); ring(e.station, t + i * Conductor.GRID, ALERT, 70f) }
            }
            Event.DayEnd -> { dusk = now; burst(width / 2f, height * .3f, 70) }
            Event.GiftTaken -> gifted = now
            Event.Over -> for (i in 0..5) { hit(s.state.fatal, now + i * Conductor.GRID * 2, .3f); ring(s.state.fatal, now + i * Conductor.GRID * 2, ALERT, 120f) }
            Event.Unlinked, is Event.Tap, is Event.Grab, is Event.Placed, Event.Back -> Unit
        }
    }
    private fun buzz(k: Int) { if (store.haptics) performHapticFeedback(k) }

    private fun camera(s: Sim, dt: Float) {
        shownReveal += (s.reveal() - shownReveal) * min(1f, dt * .8f)
        val goalDock = (if (!upright) 58 else if (twoRows) 158 else 108) * dp
        dock = if (dt == 0f || abs(goalDock - dock) > 60 * dp) goalDock else lerp(dock, goalDock, min(1f, dt * 5f))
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
        if (end) s.fatalPos()?.let {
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
        // Clair reste clair, sombre reste sombre : seul le reglage decide, en fondu.
        val goal = if (dark) 1f else 0f
        night = if (clock - opened < .1f) goal else night + (goal - night) * min(1f, frame * 7f)
        val m = s.city.colors
        ground = mix(m.groundDay, m.groundNight, night)
        val water = mix(m.waterDay, m.waterNight, night)
        c.drawColor(ground)
        for (l in s.land.lakes) { fill.color = water; c.drawPath(trace(l, true), fill) }
        for (r in s.land.rivers) { stroke.color = water; band(c, r.pts, r.width) }
        drawPaving(c, s)
        // Ponts : l'eau s'ecarte de part et d'autre de la voie.
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.color = ground
        drawWater(c, s)
        for (l in s.state.network) for (w in l.wet) band(c, w, LINE_W + 10f)
        stroke.strokeCap = Paint.Cap.ROUND
        drawRunways(c, s)
        drawTown(c, s)
        drawLines(c, s)
        drawHighways(c, s)
        drawHandles(c, s)
        drawDrag(c, s)
        drawRings(c)
        for (st in s.state.stations) drawStation(c, st)
        drawRoads(c, s)
        for (t in s.state.fleet) if (t.line < AIR) for (k in t.cars - 1 downTo 0) { val (p, d) = carAt(s, t, k); drawCar(c, t, k, p, d) }
        for (b in s.state.buses) drawBus(c, s, b)
        for (k in s.state.cars) if (!s.atHome(k)) drawAuto(c, s, k)
        for (t in s.state.fleet) if (t.line == SEA) drawBoat(c, s, t)
        drawPins(c, s)
        for (st in s.state.stations) drawQueue(c, st)
        drawWalks(c, s)
        for (t in s.state.fleet) if (t.line == AIR) drawPlane(c, s, t)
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

    /** Piste sous une station qui a son aeroport. */
    private val airAt = HashMap<Int, Float>()
    private fun drawRunways(c: Canvas, s: Sim) {
        for (st in s.state.stations) if (st.air) {
            val k = spring((clock - airAt.getOrPut(st.id) { if (clock - opened < .1f) -9f else clock }) / .5f)
            val d = V2(.7071f, -.7071f)
            stroke.strokeCap = Paint.Cap.BUTT
            stroke.color = mix(ground, LINE_COLORS[AIR], .45f); band(c, listOf(st.pos - d * (62f * k), st.pos + d * (62f * k)), 22f)
            stroke.color = ground
            for (i in intArrayOf(-3, -2, 2, 3)) band(c, listOf(st.pos + d * ((i * 17f - 4f) * k), st.pos + d * ((i * 17f + 4f) * k)), 3f)
            stroke.strokeCap = Paint.Cap.ROUND
        }
    }

    /** Outil : 0 range, 1 trace une route, 2 gomme, 3 tend une autoroute. */
    private var tool = 0
    private val laid = HashMap<Int, Float>()
    private class Scrap(val a: V2, val b: V2, val t0: Float)
    private val scraps = ArrayList<Scrap>()
    /** Chaussee deja posee, en unites de monde : refaite seulement quand le reseau change. */
    private val asphalt = Path()
    private var asphaltKey = -1L
    private val frameOf = android.graphics.Matrix()
    /** Dessine en unites de monde. */
    private inline fun world(c: Canvas, dy: Float = 0f, draw: () -> Unit) {
        val k = cam.scale; val ox = cam.w / 2; val oy = cam.h / 2 + cam.oy + dy
        frameOf.setValues(if (cam.upright) floatArrayOf(0f, -k, ox + cam.cy * k, k, 0f, oy - cam.cx * k, 0f, 0f, 1f) else floatArrayOf(k, 0f, ox - cam.cx * k, 0f, k, oy - cam.cy * k, 0f, 0f, 1f))
        c.save(); c.concat(frameOf); draw(); c.restore()
    }
    private val roadFill get() = mix(0xFFFFFFFF.toInt(), 0xFF565B66.toInt(), night)
    private val roadEdge get() = mix(mix(ground, INK, .42f), 0xFF14161A.toInt(), night)

    private fun drawPaving(c: Canvas, s: Sim) {
        val g = s.state
        if (tool in 1..2 || drag is Drag.Road) {
            // La trame n'apparait que pendant qu'on trace.
            fill.color = alpha(ink, .2f)
            for (i in 1 until (WORLD_W / Cell.SIZE).toInt()) for (j in 1 until (WORLD_H / Cell.SIZE).toInt()) { val p = V2(i * Cell.SIZE, j * Cell.SIZE); c.drawCircle(x(p), y(p), 1.7f * cam.scale, fill) }
        }
        // Troncons retires : ils retrecissent et disparaissent.
        val now = g.roads.toHashSet()
        for (k in laid.keys.filter { it !in now }) { laid.remove(k); val (a, b) = Cell.ends(k); scraps += Scrap(Cell.pos(a), Cell.pos(b), clock) }
        scraps.removeAll { clock - it.t0 > .25f }
        for (e in scraps) { val z = 1f - (clock - e.t0) / .25f; stroke.color = roadEdge; band(c, listOf(e.a, e.b), 28f * z); stroke.color = roadFill; band(c, listOf(e.a, e.b), 23f * z) }
        if (g.roads.isEmpty()) return
        val fresh = g.roads.filter { clock - laid.getOrPut(it) { if (clock - opened < .1f) -9f else clock } < .26f }
        val key = s.net.version * 1000L + fresh.size
        if (key != asphaltKey) {
            asphaltKey = key; asphalt.rewind()
            val skip = fresh.toHashSet()
            for (n in s.net.nodes) {
                val p = Cell.pos(n)
                val near = s.net.around(n).filter { val e = Cell.key(n, it); e in now && e !in skip }
                fun mid(m: Int) = p + (Cell.pos(m) - p) * .5f
                if (near.size == 1 || near.size > 2) for (m in near) mid(m).let { asphalt.moveTo(p.x, p.y); asphalt.lineTo(it.x, it.y) }
                // Chaque paire de branches se rejoint en courbe : virages et carrefours arrondis.
                for (i in near.indices) for (j in i + 1 until near.size) { val a = mid(near[i]); val b = mid(near[j]); asphalt.moveTo(a.x, a.y); asphalt.quadTo(p.x, p.y, b.x, b.y) }
            }
        }
        fun layer(w: Float, col: Int, dy: Float = 0f) {
            stroke.color = col; stroke.strokeWidth = w
            world(c, dy) { c.drawPath(asphalt, stroke) }
            for (k in fresh) {
                val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val x = (clock - laid.getValue(k)) / .26f
                val m = (a + b) * .5f; val h = (b - a) * (.5f * min(1f, x * 2f))
                band(c, listOf(m - h, m + h), w * spring(x))
            }
        }
        layer(28f, alpha(INK, .12f), 4f * cam.scale)
        layer(28f, roadEdge); layer(23f, roadFill)
        // Parapets : une route sur l'eau est un pont.
        for (k in s.net.wet) { val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val n = (b - a).unit().perp() * 14f
            stroke.color = ink; for (q in listOf(n, n * -1f)) band(c, listOf(a + q, b + q), 3f) }
        // Ronds-points.
        for (n in g.rounds) {
            val p = Cell.pos(n); val z = spring((clock - roundAt.getOrPut(n) { if (clock - opened < .1f) -9f else clock }) / .4f) * cam.scale
            fill.color = roadEdge; c.drawCircle(x(p), y(p), 30f * z, fill)
            fill.color = roadFill; c.drawCircle(x(p), y(p), 27.5f * z, fill)
            fill.color = roadEdge; c.drawCircle(x(p), y(p), 11f * z, fill)
            fill.color = LINE_COLORS[4]; c.drawCircle(x(p), y(p), 8.5f * z, fill)
        }
        // Le carreau vise, sous le doigt.
        (drag as? Drag.Road)?.let { d -> val p = Cell.pos(d.way.last()); stroke.color = LINE_COLORS[0]; stroke.strokeWidth = 3f * cam.scale; c.drawCircle(x(p), y(p), (17f + 2f * sin(clock * 9f)) * cam.scale, stroke) }
    }
    private val roundAt = HashMap<Int, Float>()

    // ---------------------------------------------------------------- quartiers
    private fun townColor(k: Int) = mix(LINE_COLORS[Sim.TOWN[k]], PAPER, .12f * night)
    private val pinAt = HashMap<Int, Float>()
    private val pinSeen = HashMap<Int, Int>()
    private fun block(c: Canvas, px: Float, py: Float, h: Float, r: Float, col: Int) { fill.color = col; c.drawRoundRect(px - h, py - h, px + h, py + h, r, r, fill) }

    private fun drawTown(c: Canvas, s: Sim) {
        val u = cam.scale
        for (h in s.state.houses) {
            val born = births.getOrPut(h.id) { if (clock - opened < .1f) -9f else clock }
            if (clock < born) continue
            // La maison sursaute quand on la touche.
            var z = spring((clock - born) / .5f) * u; for (e in hits) if (e.station == h.id) z *= 1f + e.amp * bounce(clock - e.t0)
            if (z <= 0f) continue
            val px = x(h.pos); val py = y(h.pos); val col = townColor(h.color)
            block(c, px + 3f * z, py + 4f * z, 15f * z, 4f * z, alpha(INK, .16f))
            block(c, px, py, 16.5f * z, 5f * z, ground)
            block(c, px, py, 14.5f * z, 4f * z, col)
            // Deux pans de toit et une cheminee.
            fill.color = mix(col, INK, .22f); c.drawRoundRect(px - 14.5f * z, py, px + 14.5f * z, py + 14.5f * z, 4f * z, 4f * z, fill); c.drawRect(px - 14.5f * z, py, px + 14.5f * z, py + 6f * z, fill)
            fill.color = PAPER; c.drawRect(px + 5f * z, py - 9f * z, px + 9f * z, py - 5f * z, fill)
        }
        for (b in s.state.shops) {
            val born = births.getOrPut(b.id) { if (clock - opened < .1f) -9f else clock }
            if (clock < born) continue
            var z = spring((clock - born) / .55f) * u; for (e in hits) if (e.station == b.id) z *= 1f + e.amp * bounce(clock - e.t0)
            // Parking devant l'entree.
            val m = b.pos + b.way * 13f
            stroke.strokeCap = Paint.Cap.BUTT
            stroke.color = roadEdge; band(c, listOf(m - b.way.perp() * 37f, m + b.way.perp() * 37f), 31f)
            stroke.color = roadFill; band(c, listOf(m - b.way.perp() * 34.5f, m + b.way.perp() * 34.5f), 26f)
            stroke.color = alpha(roadEdge, .5f)
            for (i in -2..3) { val q = m + b.way.perp() * ((i - .5f) * 13f); band(c, listOf(q + b.way * 2f, q + b.way * 12f), 1.4f) }
            stroke.strokeCap = Paint.Cap.ROUND
            val px = x(b.body); val py = y(b.body); val col = townColor(b.color)
            block(c, px + 6f * z, py + 8f * z, 32f * z, 8f * z, alpha(INK, .16f))
            block(c, px, py, 35f * z, 10f * z, ground)
            block(c, px, py, 32.5f * z, 8f * z, mix(col, INK, .25f))
            block(c, px, py - 3f * z, 28f * z, 6f * z, col)
        }
    }

    /** Demandes en attente sur le toit, et l'alerte qui fait le tour du batiment. */
    private class PinFly(val shop: Int, val car: Int, val t0: Float, val t1: Float)
    private val pinFlies = ArrayList<PinFly>()
    private fun pinSpot(b: Shop, i: Int): V2 = V2(x(b.body) + (i % 4 - 1.5f) * 12.5f * cam.scale, y(b.body) + (-15f + (i / 4) * 12.5f) * cam.scale)
    private fun drawPins(c: Canvas, s: Sim) {
        val u = cam.scale
        for (b in s.state.shops) {
            if (b.pins > (pinSeen[b.id] ?: 0) && clock - opened > .1f) pinAt[b.id] = clock
            pinSeen[b.id] = b.pins
            for (i in 0 until min(12, b.pins)) {
                val p = pinSpot(b, i)
                val z = if (i == b.pins - 1) spring((clock - (pinAt[b.id] ?: -9f)) / .35f) else 1f
                fill.color = if (i >= Sim.SHOP_ROOM) INK else PAPER; c.drawCircle(p.x, p.y, 4.7f * u * z, fill)
            }
            if (b.overload > 0f) {
                val o = 47f * u * (1f + .05f * conductor.beat()); val px = x(b.body); val py = y(b.body)
                stroke.strokeWidth = 7f * u; stroke.color = alpha(ALERT, .22f); c.drawCircle(px, py, o, stroke)
                stroke.color = ALERT; c.drawArc(px - o, py - o, px + o, py + o, -90f, 360f * b.overload.coerceIn(0f, 1f), false, stroke)
            }
        }
        pinFlies.removeAll { clock >= it.t1 }
        for (f in pinFlies) {
            val b = s.shop(f.shop) ?: continue; val q = poses[f.car] ?: continue
            val e = ((clock - f.t0) / (f.t1 - f.t0)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            val a = pinSpot(b, b.pins)
            fill.color = PAPER; c.drawCircle(lerp(a.x, x(q), e), lerp(a.y, y(q), e) - 16f * u * sin(PI.toFloat() * e), 4.7f * u, fill)
        }
    }

    private fun drawAuto(c: Canvas, s: Sim, k: Car) {
        val p = poses[k.id] ?: return
        val u = 1.12f * cam.scale * (if (k.stopped || k.i > 0) 1f else min(1f, .35f + k.s / 22f))
        val col = townColor(s.house(k.home)?.color ?: return)
        c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees((busTurn[k.id] ?: 0f).toDouble()).toFloat())
        if (night > .5f && !k.stopped) {
            // Phares, la nuit.
            path.rewind(); path.moveTo(9f * u, -3f * u); path.lineTo(30f * u, -9f * u); path.lineTo(30f * u, 9f * u); path.lineTo(9f * u, 3f * u); path.close()
            fill.color = alpha(0xFFF3DDA0.toInt(), .22f); c.drawPath(path, fill)
        }
        fill.color = alpha(INK, .2f); c.drawRoundRect(-9.5f * u, -4.5f * u, 11f * u, 8f * u, 4f * u, 4f * u, fill)
        fill.color = mix(col, INK, .3f); c.drawRoundRect(-10.5f * u, -6.2f * u, 10.5f * u, 6.2f * u, 4.2f * u, 4.2f * u, fill)
        fill.color = col; c.drawRoundRect(-9.4f * u, -5.1f * u, 9.4f * u, 5.1f * u, 3.4f * u, 3.4f * u, fill)
        fill.color = mix(INK, col, .15f); c.drawRoundRect(2.4f * u, -4.1f * u, 5.6f * u, 4.1f * u, 1.2f * u, 1.2f * u, fill); c.drawRoundRect(-7.6f * u, -3.8f * u, -5.6f * u, 3.8f * u, .9f * u, .9f * u, fill)
        if (k.loaded && pinFlies.none { it.car == k.id }) { fill.color = PAPER; c.drawCircle(-1.6f * u, 0f, 3.6f * u, fill) }
        c.restore()
    }

    // ---------------------------------------------------------------- autoroutes
    private val wayAt = HashMap<Int, Float>()
    private fun deck(c: Canvas, a: V2, b: V2, k: Float, ghost: Float = 1f) {
        val e = a + (b - a) * k; val pts = listOf(a, e)
        c.save(); c.translate(3f * cam.scale, 9f * cam.scale); stroke.color = alpha(INK, .18f * ghost); band(c, pts, 28f); c.restore()
        stroke.color = alpha(mix(LINE_COLORS[2], INK, .3f), ghost); band(c, pts, 31f)
        stroke.color = alpha(LINE_COLORS[2], ghost); band(c, pts, 26f)
        val l = a.dist(e); val d = (b - a).unit(); var m = 24f
        stroke.color = alpha(PAPER, ghost)
        while (m < l - 24f) { band(c, listOf(a + d * m, a + d * min(l, m + 11f)), 2.2f); m += 24f }
    }
    private fun drawHighways(c: Canvas, s: Sim) {
        wayAt.keys.retainAll(s.state.highways.toSet())
        for (k in s.state.highways) { val (a, b) = Cell.ends(k); deck(c, Cell.pos(a), Cell.pos(b), ease(0f, .45f, clock - wayAt.getOrPut(k) { if (clock - opened < .1f) -9f else clock })) }
        (drag as? Drag.Way)?.let { d -> if (moved) deck(c, Cell.pos(d.from), wayEnd(s, finger)?.let { Cell.pos(it) } ?: finger, 1f, .75f) }
    }
    /** Bout d'autoroute sous le doigt : station, maison, batiment ou route. */
    private fun wayEnd(s: Sim, p: V2): Int? = near(s, p, reach() * 1.3f)?.let { Cell.of(it.pos) }
        ?: (s.state.shops.filter { it.body.dist(p) < 46f }.map { it.cell } + s.state.houses.filter { it.pos.dist(p) < reach() }.map { it.cell }).firstOrNull()
        ?: s.net.nodes.filter { s.net.touches(it) }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < reach() }

    // ---------------------------------------------------------------- ferry
    private fun drawWater(c: Canvas, s: Sim) {
        val l = s.line(SEA)
        for (st in s.state.stations) if (st.port) s.quay(st)?.let { q ->
            // Ponton de bois, de la station a l'eau.
            stroke.color = mix(LINE_COLORS[7], ground, .25f); stroke.strokeCap = Paint.Cap.ROUND
            val k = spring((clock - airAt.getOrPut(-st.id) { if (clock - opened < .1f) -9f else clock }) / .5f)
            band(c, listOf(st.pos, st.pos + (q - st.pos) * k), 12f)
            stroke.color = ground; var m = 26f; val n = st.pos.dist(q); val d = (q - st.pos).unit()
            while (m < n * k) { val o = st.pos + d * m; band(c, listOf(o - d.perp() * 6f, o + d.perp() * 6f), 1.6f); m += 9f }
        }
        if (l != null) { fill.color = alpha(ink, .28f); for (t in l.tracks) dots(c, t, 20f, 18f, 1.9f) }
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = ground
    }
    private fun drawBoat(c: Canvas, s: Sim, t: Tram) {
        val (p, d) = carAt(s, t, 0)
        val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * spring((clock - born) / .4f)
        val e = cam.turn(d); val goal = atan2(e.y, e.x); val now = busTurn[t.id] ?: goal
        val a = now + ((goal - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * min(1f, frame * 2.6f)
        busTurn[t.id] = a
        c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees(a.toDouble()).toFloat() + 1.6f * sin(clock * 1.7f + t.id))
        // Sillage en eventail.
        if (!t.stopped) for (i in 0..2) { val z = (clock * .7f + i / 3f) % 1f; stroke.color = alpha(PAPER, .55f * (1f - z) * (t.v / Mode.FERRY.speed)); stroke.strokeWidth = 2.4f * u
            for (q in intArrayOf(-1, 1)) c.drawLine(-30f * u - z * 30f * u, q * (6f + 12f * z) * u, -38f * u - z * 30f * u, q * (9f + 14f * z) * u, stroke) }
        fun hull(m: Float) { path.rewind(); path.moveTo((-32f - m) * u, (-11f - m) * u); path.lineTo(12f * u, (-14f - m) * u); path.quadTo(30f * u, (-11f - m) * u, (39f + m) * u, 0f); path.quadTo(30f * u, (11f + m) * u, 12f * u, (14f + m) * u); path.lineTo((-32f - m) * u, (11f + m) * u); path.close() }
        fill.color = ground; hull(2f); c.drawPath(path, fill)
        fill.color = mix(LINE_COLORS[SEA], INK, .2f); hull(0f); c.drawPath(path, fill)
        fill.color = PAPER; c.drawRoundRect(20f * u, -6f * u, 26f * u, 6f * u, 2f * u, 2f * u, fill)
        for (j in t.riders.indices) if (walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) boatSeat(j).let { glyph(c, t.riders[j], it.x * u, it.y * u, 3.7f * u, PAPER) }
        c.restore()
    }
    private fun boatSeat(j: Int) = V2(14f - (j / 3) * 8.4f, (j % 3 - 1) * 7.4f)

    /** Pointilles, tous les pas, a partir de from. */
    private fun dots(c: Canvas, t: Track, from: Float, step: Float, r: Float) {
        var m = ceil(from / step) * step
        while (m < t.length) { val p = t.at(m); c.drawCircle(x(p), y(p), r * cam.scale, fill); m += step }
    }

    /** Route que le bus a devant lui, et cercle de points autour de la station qu'il dessert. */
    private fun drawRoads(c: Canvas, s: Sim) {
        for (b in s.state.buses) {
            fill.color = alpha(ink, .45f)
            if (!b.stopped) b.path?.let { dots(c, it, b.s + 22f, 13f, 2.2f) }
            val h = s.station(b.home).pos
            fill.color = alpha(ink, .55f)
            for (i in 0 until 14) { val a = i * 2 * PI.toFloat() / 14 + clock * .5f; c.drawCircle(x(h) + cos(a) * 36f * cam.scale, y(h) + sin(a) * 36f * cam.scale, 1.9f * cam.scale, fill) }
        }
    }

    private fun drawBus(c: Canvas, s: Sim, b: Bus) {
        val held = (drag as? Drag.Bus)?.id == b.id && moved
        val p = if (held) V2(heldX, heldY) else (poses[b.id] ?: return).let { V2(x(it), y(it)) }
        val born = cars.getOrPut(b.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * (if (held) heldK else 1f) * spring((clock - born) / .4f)
        val a = if (held) 0f else busTurn[b.id] ?: 0f
        busBody(c, p.x, p.y, a, u)
        for (j in b.riders.indices) {
            if (walks.any { it.way == 1 && it.tram == b.id && it.seat == j }) continue
            val o = busSeat(j).rot(a) * u
            glyph(c, b.riders[j], p.x + o.x, p.y + o.y, 4.1f * u, ground)
        }
    }
    private fun busSeat(j: Int) = V2(9.5f - (j / 2) * 9.5f, if (j % 2 == 0) -4.4f else 4.4f)
    /** Carrosserie aux bouts ronds : elle ne se confond pas avec un tram. */
    private fun busBody(c: Canvas, px: Float, py: Float, a: Float, u: Float) {
        c.save(); c.translate(px, py); c.rotate(Math.toDegrees(a.toDouble()).toFloat())
        fill.color = ground; c.drawRoundRect(-19f * u, -12f * u, 19f * u, 12f * u, 12f * u, 12f * u, fill)
        fill.color = ink; c.drawRoundRect(-17f * u, -10f * u, 17f * u, 10f * u, 10f * u, 10f * u, fill)
        c.restore()
    }

    private val planeShape = Picto.PLANE
    private val SIGNS = arrayOf(Sign.LINE, Sign.TRAM, Sign.WAGON, Sign.BRIDGE, Sign.HUB, Sign.BUS, Sign.METRO, Sign.PLANE, Sign.ROAD, Sign.FERRY, Sign.HIGHWAY, Sign.ROUND)
    private fun planeBody(c: Canvas, px: Float, py: Float, a: Float, u: Float, color: Int) {
        path.rewind()
        val n = planeShape.size / 2
        for (i in 0 until 2 * n) {
            // Une moitie, puis son miroir.
            val j = if (i < n) i else 2 * n - 1 - i
            val v = V2(planeShape[2 * j], planeShape[2 * j + 1] * if (i < n) 1f else -1f).rot(a) * u
            if (i == 0) path.moveTo(px + v.x, py + v.y) else path.lineTo(px + v.x, py + v.y)
        }
        path.close()
        stroke.color = ground; stroke.strokeWidth = 5f * u; c.drawPath(path, stroke)
        stroke.color = color; stroke.strokeWidth = 1.5f * u; c.drawPath(path, stroke)
        fill.color = color; c.drawPath(path, fill)
    }
    /** A l'arret, l'avion attend en bout de piste et laisse voir la station. */
    private fun plane(s: Sim, t: Tram): Pair<V2, V2> {
        val (p, d) = carAt(s, t, 0)
        val k = parked.getOrDefault(t.id, 1f)
        val n = s.state.fleet.filter { it.line == AIR && it.stopped && it.from == t.from }.indexOf(t).coerceAtLeast(0)
        return p + V2(-.7071f, .7071f) * ((50f + 34f * n) * k) to if (t.stopped) V2(.7071f, -.7071f) else d
    }
    /** L'avion grandit en prenant de l'altitude, et ses voyageurs le suivent en deux rangs. */
    private fun drawPlane(c: Canvas, s: Sim, t: Tram) {
        val (p, d) = plane(s, t)
        val high = if (t.stopped) 0f else t.path?.let { sin(PI.toFloat() * (t.s / it.length).coerceIn(0f, 1f)) } ?: 0f
        val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * (1.15f + .75f * high) * spring((clock - born) / .4f)
        val e = cam.turn(d)
        val goal = atan2(e.y, e.x)
        val now = busTurn[t.id] ?: goal
        val a = now + ((goal - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * min(1f, frame * 7f)
        busTurn[t.id] = a
        planeBody(c, x(p), y(p), a, u, ink)
        for (j in t.riders.indices) if (walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) {
            val o = V2(-26f - (j / 2) * 10f, if (j % 2 == 0) -5f else 5f).rot(a) * u
            glyph(c, t.riders[j], x(p) + o.x, y(p) + o.y, 4f * u, ink)
        }
    }

    /** Voie selon le mode : trait plein du tram, double filet du metro, pointilles de l'avion. */
    private fun rail(c: Canvas, line: Int, pts: List<V2>, w: Float) {
        if (line == SEA) return
        if (line == AIR) { fill.color = mix(ground, stroke.color, .7f); dots(c, Track(pts), 40f, 16f, 1.9f); return }
        if (line < TRAMS) { band(c, pts, w); return }
        val col = stroke.color
        band(c, pts, w * 1.2f)
        stroke.color = ground; band(c, pts, w * .5f)
        stroke.color = col
    }

    private fun drawLines(c: Canvas, s: Sim) {
        val live = s.state.network.map { it.id }
        for (id in skins.keys.filter { it !in live }) { val k = skins.remove(id)!!; for (i in k.keys.indices) ghosts += Ghost(shown(k, i), LINE_COLORS[id], clock) }
        ghosts.removeAll { clock - it.t0 > .28f }
        // Un troncon retire s'amincit jusqu'a disparaitre.
        for (g in ghosts) { val x = 1f - (clock - g.t0) / .28f; stroke.color = g.color; band(c, g.pts, LINE_W * x * x) }
        // Le metro passe sous les trams.
        for (l in s.state.network.sortedBy { if (it.mode == Mode.METRO) 0 else 1 }) {
            val k = skin(s, l)
            stroke.color = tint(l.id)
            for (i in k.keys.indices) if (held(l, k.keys[i])) { stroke.color = alpha(tint(l.id), .3f); rail(c, l.id, shown(k, i), LINE_W * .5f); stroke.color = tint(l.id) }
                else rail(c, l.id, shown(k, i), LINE_W * (1f + .55f * swell[l.id]))
            // Une onde parcourt le troncon neuf.
            val x = (clock - k.t0 - .08f) / .42f
            if (x in 0f..1f) for (i in k.keys.indices) if (k.fresh[i]) {
                val t = k.src[i]; val m = t.length * x; val w = 46f * sin(PI.toFloat() * x)
                if (l.id >= AIR) continue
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
            val t = s.state.fleet.firstOrNull { it.id == w.tram }
            val a = when {
                t == null -> { val b = poses[w.tram] ?: continue; V2(x(b), y(b)) + if (craft[w.tram] == Gift.ROUTE) V2(0f, 0f) else busSeat(w.seat).rot(busTurn[w.tram] ?: 0f) * u }
                t.line == AIR -> plane(s, t).first.let { V2(x(it), y(it)) }
                t.line == SEA -> (poses[t.id] ?: continue).let { V2(x(it), y(it)) } + boatSeat(w.seat).rot(busTurn[t.id] ?: 0f) * u
                else -> seat(s, t, w.seat).let { V2(x(it), y(it)) }
            }
            val q = if (w.way < 0) V2(x(st.pos), y(st.pos)) else slot(st, if (w.way == 1) w.slot else st.waiting.size - 1, max(1, st.waiting.size))
            val raw = ((clock - w.t0) / (w.t1 - w.t0)).coerceIn(0f, 1f)
            val e = raw * raw * (3 - 2 * raw)
            val k = if (w.way == 1) e else 1f - e
            // k = 0 cote station, 1 dans le tram.
            val p = q + (a - q) * k
            val r = (if (w.way < 0) lerp(9f, 4.4f, k) else lerp(7.4f, 4.4f, k))
            shape(w.kind, p.x, p.y, r * u)
            stroke.color = ground; stroke.strokeWidth = 2.5f * u; c.drawPath(path, stroke)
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
    /** De nuit, les teintes sombres remontent un peu pour rester lisibles. */
    private fun hueOf(line: Int) = mix(LINE_COLORS[line], PAPER, .2f * night)
    private fun tint(line: Int) = hueOf(line).let { if (picked < 0 || picked == line || sim?.line(picked) == null) it else mix(ground, it, .28f) }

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
            val red = mix(ALERT, 0xFFD9604C.toInt(), .5f + .5f * conductor.beat() - .5f)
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
        val hop = 1f + .45f * bounce(clock - (hops[t.id] ?: -9f) - k * .07f)
        c.scale(g * hop, g * hop)
        fun box(a: Float, b: Float, r: Float, q: Paint) = c.drawRoundRect(-a * u, -b * u, a * u, b * u, r * u, r * u, q)
        // Tram souleve : il ne reste que sa place sur la voie.
        val gone = dragTram == t.id && moved
        val engine = t.engine(k)
        if (engine) {
            // Locomotive : pleine couleur, nez effile, pare-brise sombre et phares.
            if (k > 0) c.scale(-1f, 1f)
            val dark = mix(tint(t.line), INK, .12f).let { if (gone) alpha(it, .3f) else it }
            fun nose(m: Float) { val e = m * u; path.rewind(); path.moveTo(-18.5f * u - e, -11f * u - e); path.lineTo(10f * u, -11f * u - e); path.quadTo(24f * u + e, -9f * u, 24f * u + e, 0f); path.quadTo(24f * u + e, 9f * u, 10f * u, 11f * u + e); path.lineTo(-18.5f * u - e, 11f * u + e); path.close() }
            fill.color = ground; nose(1.8f); c.drawPath(path, fill)
            fill.color = dark; nose(0f); c.drawPath(path, fill)
            if (!gone) {
                fill.color = INK; c.drawRoundRect(12.5f * u, -7.4f * u, 17f * u, 7.4f * u, 2f * u, 2f * u, fill)
                fill.color = 0xFFF3DDA0.toInt(); c.drawCircle(20f * u, -4.8f * u, 1.9f * u, fill); c.drawCircle(20f * u, 4.8f * u, 1.9f * u, fill)
            }
        } else {
            // Wagon : caisse claire cerclee de la couleur de la ligne, attelee devant et derriere.
            val body = tint(t.line).let { if (gone) alpha(it, .3f) else it }
            stroke.color = ink; stroke.strokeWidth = 3.4f * u; c.drawLine(17f * u, 0f, 25f * u, 0f, stroke); c.drawLine(-25f * u, 0f, -17f * u, 0f, stroke)
            fill.color = ground; box(20f, 12f, 4f, fill)
            fill.color = body; box(18.5f, 10.8f, 2.6f, fill)
            fill.color = if (gone) alpha(PAPER, .3f) else PAPER; box(15.6f, 7.9f, 1.2f, fill)
        }
        // Cible d'un attelage : la rame visee s'entoure.
        if (couple == t.id) { stroke.color = ink; stroke.strokeWidth = 2.6f * u; val e = (16f + 1.5f * sin(clock * 10f)) * u; c.drawRoundRect(-23f * u, -e, 25f * u, e, 9f * u, 9f * u, stroke) }
        c.restore()
        if (gone) return
        for (i in 0 until Tram.SEATS) {
            val j = k * Tram.SEATS + i
            val r = t.riders.getOrNull(j) ?: break
            if (walks.any { it.way == 1 && it.tram == t.id && it.seat == j }) continue
            val q = sim?.let { seat(it, t, j) } ?: break
            glyph(c, r, x(q), y(q), 4.4f * u, if (t.engine(k)) -1 else INK)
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
            for (g in gone) if (i >= g.slot) { val e = (1f - (clock - g.t0) / .22f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; p += (slot(st, i + 1, size + 1) - slot(st, i, size)) * e }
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
                val col = LINE_COLORS[s.nextLine(picked) ?: return]
                stroke.color = col
                sketched = listOf(follow(0, g.from, s.sketch(g.from, null, true, f)))
                rail(c, s.nextLine(picked) ?: 0, sketched[0], LINE_W); bar(c, sketched[0])
            }
            is Drag.End -> s.line(g.line)?.takeIf { !it.loop }?.let { l ->
                stroke.color = LINE_COLORS[l.id]
                val a = if (g.end) l.stops.last() else l.stops.first()
                sketched = listOf(follow(0, a, s.sketch(a, l, g.end, f)))
                rail(c, l.id, sketched[0], LINE_W); bar(c, sketched[0])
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
                rail(c, l.id, sketched[0] + sketched[1].reversed(), LINE_W)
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
            is Drag.New -> if (Track(p).length > 30f) { s.nextLine(picked)?.let { free -> retracts += Retract(p, LINE_COLORS[free], -1, clock) }; s.events += Event.Back }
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
        text.typeface = heavy
        text.color = ink; text.textSize = 36 * dp * (1f + .1f * bounce(clock - scored) + .4f * bounce(clock - party))
        c.drawText(shownScore.toString(), side + 50 * dp, 53 * dp, text)
        val r = 15 * dp * (1f + .22f * bounce(clock - dusk)); val cx = side + 18 * dp; val cy = 40 * dp
        stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .2f)
        c.drawCircle(cx, cy, r, stroke)
        stroke.color = ink
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360 * s.dayPart, false, stroke)
        // Le numero du jour, dans son cadran.
        text.textAlign = Paint.Align.CENTER; text.textSize = 14 * dp
        c.drawText("${g.day + 1}", cx, cy + 5 * dp, text)

        // Chemin vers l'aeroport : la barre se remplit avec les voyageurs.
        val far = (shownScore / Sim.AIRPORT_AT.toFloat()).coerceIn(0f, 1f)
        if (g.airports == 0) {
            val x0 = side + 46 * dp; val y1 = 66 * dp; val w = 46 * dp
            stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .15f); c.drawLine(x0, y1, x0 + w, y1, stroke)
            if (far > 0f) { stroke.color = ink; c.drawLine(x0, y1, x0 + w * far, y1, stroke) }
            planeBody(c, x0 + w + 14 * dp, y1, -PI.toFloat() / 4, dp * .42f * (1f + .3f * bounce(clock - scored)), mix(ground, ink, .35f + .65f * far))
        }

        // Temps et menu.
        for (i in 0..3) {
            val bx = button(i)
            val z = 1f - .16f * bounce(clock - tapAt[i])
            c.save(); c.scale(z, z, bx, 40 * dp)
            val on = i < 3 && speed == i
            if (i < 3) lit[i] += ((if (on) 1f else 0f) - lit[i]) * min(1f, frame * 14f)
            val a = if (i < 3) lit[i] else 0f
            fill.color = ink; c.drawCircle(bx, 40 * dp, 19 * dp, fill)
            if (a > .01f) { fill.color = LINE_COLORS[0]; c.drawCircle(bx, 40 * dp, 19 * dp * a, fill) }
            fill.color = mix(ground, PAPER, a)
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
        // Les moyens de transport n'apparaissent qu'une fois recus.
        val rails = (0 until TRAMS + g.metros).filter { s.owned(it) }
        val works = listOfNotNull(Gift.PONT, Gift.ROUTE.takeIf { g.roadStock > 0 }, Gift.AUTOROUTE.takeIf { g.highwayStock > 0 }, Gift.ROND.takeIf { g.roundStock > 0 }, Gift.POLE.takeIf { g.hubs > 0 })
        val rolling = listOfNotNull(Gift.TRAM, Gift.WAGON.takeIf { g.wagons > 0 }, Gift.BUS.takeIf { g.busStock > 0 }, Gift.FERRY.takeIf { g.ports > 0 }, Gift.AVION.takeIf { g.airports > 0 })
        twoRows = upright && works.size + rolling.size > 5
        val list = rails.map { null to it } + (rolling + works).map { it to 0 }
        val n0 = rails.size
        val y0 = height - 32 * dp
        val fit = min(1f, (width - 20 * dp) / if (upright) max(n0 * 42 * dp, (if (twoRows) max(works.size, rolling.size) else list.size - n0) * 62 * dp) else (n0 * 42 + (list.size - n0) * 60 + 20) * dp)
        val step = 42 * dp * fit; val wide = 60 * dp * fit
        val whole = n0 * step + 20 * dp * fit + (list.size - n0) * wide
        items = list.mapIndexed { i, (k, l) ->
            val j = i - n0
            // Debout : la reserve au-dessus des lignes.
            val goal = if (upright) { if (i < n0) width / 2f + (i - (n0 - 1) / 2f) * step else if (!twoRows) width / 2f + (j - (list.size - n0 - 1) / 2f) * wide else if (j < rolling.size) width / 2f + (j - (rolling.size - 1) / 2f) * wide else width / 2f + (j - rolling.size - (works.size - 1) / 2f) * wide }
                else (width - whole) / 2 + if (i < n0) (i + .5f) * step else n0 * step + 20 * dp * fit + (j + .5f) * wide
            // Un nouveau venu pousse les autres en douceur.
            val key = k?.let { 100 + it.ordinal } ?: l
            val x = itemX[key]?.let { if (abs(goal - it) > width / 3f) goal else it + (goal - it) * min(1f, frame * 12f) } ?: goal
            itemX[key] = x
            Item(k, l, x, if (!upright || i < n0) y0 else if (twoRows && j >= rolling.size) y0 - 98 * dp else y0 - 48 * dp)
        }
        val disc = mix(ground, ink, .1f)
        for (it in items) {
            if (it.kind == null) {
                val col = LINE_COLORS[it.line]
                // Pastille pleine : ligne en service. Anneau : couleur libre.
                used[it.line] += ((if (s.line(it.line) != null) 1f else 0f) - used[it.line]) * min(1f, frame * 12f)
                // Couleur nouvelle : le point grandit et prend sa teinte.
                owned[it.line] += (1f - owned[it.line]) * min(1f, frame * 7f)
                val o = owned[it.line]
                val h0 = holdPart(it.line)
                val z = dp * lerp(0f, 14.5f, o) * (1f + .2f * bounce(clock - lineTap[it.line])) * (1f - .18f * h0)
                fill.color = mix(disc, col, o); c.drawCircle(it.x, it.y, z, fill)
                // Metro : double filet, comme sa voie.
                if (it.line >= TRAMS) { stroke.color = ground; stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, z * .62f, stroke) }
                if (used[it.line] < .98f) { fill.color = ground; c.drawCircle(it.x, it.y, z * .733f * o * (1f - used[it.line]), fill) }
                chosen[it.line] += ((if (picked == it.line) 1f else 0f) - chosen[it.line]) * min(1f, frame * 16f)
                val q = chosen[it.line]
                if (q > .02f) { stroke.color = alpha(ink, q); stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, lerp(11f, 17.5f, q) * dp, stroke) }
                val h = holdPart(it.line)
                if (h > .2f) {
                    stroke.color = ink; stroke.strokeWidth = 3 * dp
                    c.drawArc(it.x - 18 * dp, it.y - 18 * dp, it.x + 18 * dp, it.y + 18 * dp, -90f, 360 * h, false, stroke)
                    // Maintenir supprime la ligne : la croix le dit avant que le tour soit fini.
                    Picto.draw(c, Sign.CLOSE, it.x, it.y, 20 * dp * min(1f, (h - .2f) * 5f), INK)
                }
            } else {
                val n = when (it.kind) { Gift.TRAM -> s.tramsFree(); Gift.WAGON -> s.wagonsFree(); Gift.POLE -> s.hubsFree(); Gift.BUS -> s.busFree(); Gift.AVION -> s.airFree(); Gift.ROUTE -> s.roadsFree(); Gift.FERRY -> s.portsFree(); Gift.AUTOROUTE -> s.highwaysFree(); Gift.ROND -> s.roundsFree(); else -> s.bridgesFree() }
                val b = it.kind.ordinal
                if (stock[b] != n) { if (stock[b] >= 0) stockAt[b] = clock; stock[b] = n }
                val z = 1f + .16f * bounce(clock - gifted) + .14f * bounce(clock - stockAt[b])
                val on = it.kind == Gift.ROUTE && tool in 1..2 || it.kind == Gift.AUTOROUTE && tool == 3
                if (on) { fill.color = if (tool != 2) LINE_COLORS[1] else ALERT; c.drawCircle(it.x - 5 * dp, it.y, 21 * dp * z, fill) }
                Picto.draw(c, if (on && tool == 2) Sign.CLOSE else SIGNS[b], it.x - 5 * dp, it.y, (if (on) 26 else 30) * dp * z, if (on) PAPER else if (n > 0) ink else mix(ground, ink, .25f))
                if (n > 0 && !g.free) {
                    text.textAlign = Paint.Align.LEFT; text.textSize = 14 * dp * (1f + .4f * bounce(clock - stockAt[b])); text.color = ink
                    c.drawText(n.toString(), it.x + (if (on) 17 else 13) * dp, it.y + 5 * dp, text)
                }
            }
        }
        flies.removeAll { clock - it.t0 > .32f }
        for (f in flies) if (clock >= f.t0) chip(f.kind)?.let { to ->
            val e = ((clock - f.t0) / .32f).let { it * it * (3 - 2 * it) }
            icon(c, f.kind, lerp(f.x, to.x, e), lerp(f.y, to.y, e), f.color, lerp(1.5f, 1f, e))
        }
        (drag as? Drag.Item)?.let {
            c.save(); c.translate(heldX, heldY); c.rotate(Math.toDegrees(heldA.toDouble()).toFloat())
            val a = aim(s)
            icon(c, it.kind, 0f, 0f, if (a != null) mix(LINE_COLORS[a.id], INK, .14f) else ink, heldK)
            c.restore()
        }

        drawBits(c)
        drawHint(c, s)
        val since = clock - deniedAt
        if (since < 1f) denied?.let { k ->
            val a = 1f - ease(.7f, 1f, since)
            val r = 25 * dp * spring(since / .3f)
            val px = denyX.coerceIn(34 * dp, width - 34 * dp) + 7 * dp * sin(since * 46f) * exp(-since * 7f)
            val py = (denyY - 72 * dp).coerceIn(110 * dp, height - dock - 30 * dp)
            fill.color = alpha(ink, a); c.drawCircle(px, py, r, fill)
            Picto.draw(c, SIGNS[k.ordinal], px, py, r * 1.1f, alpha(ground, a))
            stroke.color = alpha(ALERT, a); stroke.strokeWidth = 3.5f * dp
            c.drawLine(px - r * .7f, py + r * .7f, px + r * .7f, py - r * .7f, stroke)
        }
    }

    /** Confettis : les formes des stations, aux couleurs des lignes. */
    private class Bit(val kind: Place, val color: Int, val x: Float, val y: Float, val vx: Float, val vy: Float, val size: Float, val t0: Float)
    private val bits = ArrayList<Bit>()
    private var party = -9f
    private fun burst(x: Float, y: Float, n: Int) {
        val r = kotlin.random.Random
        repeat(n) { val a = r.nextFloat() * 6.28f; val v = (90 + r.nextFloat() * 330) * dp; bits += Bit(Place.entries.random(), LINE_COLORS[r.nextInt(TRAMS)], x, y, cos(a) * v, sin(a) * v - 170 * dp, (4 + r.nextFloat() * 5) * dp, clock) }
    }
    private fun drawBits(c: Canvas) {
        bits.removeAll { clock - it.t0 > 1.7f }
        for (b in bits) {
            val t = clock - b.t0; val k = (1f - exp(-t * 2.2f)) / 2.2f
            c.save(); c.translate(b.x + b.vx * k, b.y + b.vy * k + 260 * dp * t * t); c.rotate(b.vx * k * .8f)
            glyph(c, b.kind, 0f, 0f, b.size * (1f - ease(1.1f, 1.7f, t)), b.color)
            c.restore()
        }
    }

    /** Geste montre par une main fantome : d'un point a un autre, ou sur place (to nul) pour un toucher. */
    private class Hint(val from: V2, val to: V2?, val kind: Gift? = null)
    private fun drawHint(c: Canvas, s: Sim) {
        val h = hint(s)
        // Elle s'efface des qu'on touche l'ecran, et revient apres un moment sans rien faire.
        if (h == null || drag != null || covered) { idleAt = clock; return }
        val x = (clock - idleAt - 1.2f) / 2.1f
        if (x < 0f) return
        val f = x % 1f
        val a = ease(0f, .12f, f) * (1f - ease(.8f, .95f, f))
        if (h.to == null) {
            for (d in floatArrayOf(0f, .18f)) { val q = ((f - .2f - d) / .5f).coerceIn(0f, 1f); if (q > 0f) { stroke.color = alpha(ink, .5f * (1f - q)); stroke.strokeWidth = 2.5f * dp; c.drawCircle(h.from.x, h.from.y, (14 + 26 * q) * dp, stroke) } }
            fill.color = alpha(ink, .45f * a); c.drawCircle(h.from.x, h.from.y, dp * (17f - 5f * ease(.1f, .22f, f) + 5f * ease(.3f, .42f, f)), fill)
            return
        }
        val p = h.from + (h.to - h.from) * ease(.16f, .72f, f)
        if (h.kind == null) { stroke.color = alpha(ink, .22f * a); stroke.strokeWidth = LINE_W * cam.scale; c.drawLine(h.from.x, h.from.y, p.x, p.y, stroke) }
        else Picto.draw(c, SIGNS[h.kind.ordinal], p.x, p.y - 34 * dp, 34 * dp, alpha(ink, .75f * a))
        fill.color = alpha(ink, .4f * a); c.drawCircle(p.x, p.y, dp * (19f - 6f * ease(.04f, .16f, f)), fill)
    }

    private fun button(i: Int) = width - side - (3 - i) * 46 * dp - 19 * dp

    private fun icon(c: Canvas, k: Gift, px: Float, py: Float, color: Int, z: Float = 1f) {
        val u = dp * z
        fill.color = color; stroke.color = color; stroke.strokeWidth = 2.4f * u
        when (k) {
            // Vus d'en haut, comme sur la voie : nez effile d'un cote, caisse a attelages de l'autre.
            Gift.TRAM -> { path.rewind(); path.moveTo(px - 12 * u, py - 6.5f * u); path.lineTo(px + 5 * u, py - 6.5f * u); path.quadTo(px + 14 * u, py - 5 * u, px + 14 * u, py); path.quadTo(px + 14 * u, py + 5 * u, px + 5 * u, py + 6.5f * u); path.lineTo(px - 12 * u, py + 6.5f * u); path.close(); c.drawPath(path, fill)
                fill.color = 0xFFF3DDA0.toInt(); c.drawCircle(px + 10.5f * u, py - 2.8f * u, 1.3f * u, fill); c.drawCircle(px + 10.5f * u, py + 2.8f * u, 1.3f * u, fill) }
            Gift.WAGON -> { c.drawRoundRect(px - 10 * u, py - 6 * u, px + 10 * u, py + 6 * u, 1.5f * u, 1.5f * u, stroke); c.drawLine(px - 14 * u, py, px - 10 * u, py, stroke); c.drawLine(px + 10 * u, py, px + 14 * u, py, stroke) }
            Gift.POLE -> { c.drawCircle(px, py, 10f * u, stroke); c.drawCircle(px, py, 5.5f * u, fill) }
            Gift.PONT -> { c.drawLine(px - 11 * u, py - 5 * u, px + 11 * u, py - 5 * u, stroke); c.drawArc(px - 7 * u, py - 3 * u, px + 7 * u, py + 13 * u, 180f, 180f, false, stroke) }
            Gift.LIGNE -> c.drawCircle(px, py, 9 * u, stroke)
            Gift.ROUTE, Gift.FERRY, Gift.AUTOROUTE, Gift.ROND -> Picto.draw(c, SIGNS[k.ordinal], px, py, 26 * u, color)
            Gift.METRO -> { c.drawCircle(px, py, 10 * u, stroke); c.drawCircle(px, py, 5 * u, stroke) }
            Gift.BUS -> c.drawRoundRect(px - 11 * u, py - 6.5f * u, px + 11 * u, py + 6.5f * u, 6.5f * u, 6.5f * u, fill)
            Gift.AVION -> planeBody(c, px, py, -PI.toFloat() / 4, .62f * u, color)
        }
    }

    private fun eye(p: V2) = V2(x(p), y(p))
    private fun Item.eye() = V2(this.x, this.y)
    private fun hint(s: Sim): Hint? {
        val g = s.state
        if (g.phase != Phase.PLAY || g.stations.size < 2) return null
        if (store.lessons >= 4) return modeHint(s)
        val done = when (store.lessons) {
            0 -> g.network.isNotEmpty()
            1 -> g.network.any { it.stops.size >= 3 }
            2 -> g.delivered >= 12
            else -> g.fleet.size >= 3 || g.day >= 1
        }
        if (done) store.lessons++
        return when (store.lessons) {
            0 -> { val a = g.stations[0]; Hint(eye(a.pos), eye(g.stations.filter { it !== a }.minBy { it.pos.dist(a.pos) }.pos)) }
            1 -> g.network.firstOrNull()?.let { l -> s.handle(l, true)?.let { h -> g.stations.filter { it.id !in l.stops }.minByOrNull { it.pos.dist(h) }?.let { Hint(eye(h), eye(it.pos)) } } }
            3 -> chip(Gift.TRAM)?.takeIf { s.tramsFree() > 0 }?.let { c -> g.network.firstOrNull { it.tracks.isNotEmpty() }?.let { l -> Hint(c.eye(), eye(l.tracks[0].let { it.at(it.length / 2) }), Gift.TRAM) } }
            else -> null
        }
    }

    /** Chaque moyen de transport montre son geste, tant qu'il n'a pas servi une premiere fois. */
    private fun modeHint(s: Sim): Hint? {
        val g = s.state
        fun done(bit: Int) = store.tips and bit != 0
        fun mark(bit: Int) { store.tips = store.tips or bit }
        if (!done(1) && g.buses.isNotEmpty()) mark(1)
        if (!done(4) && g.network.any { it.mode == Mode.METRO }) mark(4)
        if (!done(8) && g.network.any { it.mode == Mode.AVION }) mark(8)
        val full = g.stations.sortedByDescending { it.waiting.size }
        if (!done(32) && g.stations.count { it.port } >= 2) mark(32)
        if (!done(64) && g.highways.isNotEmpty()) mark(64)
        if (!done(128) && g.rounds.isNotEmpty()) mark(128)
        if (!done(256) && g.fleet.any { it.line < TRAMS && it.wagons > 0 }) mark(256)
        return when {
            // Une maison sans route : la tirer jusqu'au batiment de sa couleur.
            s.roadsFree() > 3 && g.houses.isNotEmpty() && g.houses.none { s.net.touches(it.cell) } -> g.houses[0].let { h -> g.shops.firstOrNull { it.color == h.color }?.let { Hint(eye(h.pos), eye(it.pos)) } }
            !done(256) && s.wagonsFree() > 0 && g.day < 3 && g.delivered >= 6 -> g.fleet.firstOrNull { it.line < TRAMS && it.stopped }?.let { v -> chip(Gift.WAGON)?.let { Hint(it.eye(), eye(s.car(v, 0).first), Gift.WAGON) } }
            !done(32) && s.portsFree() > 0 -> chip(Gift.FERRY)?.let { k -> s.shores().firstOrNull()?.let { (a, b) -> Hint(k.eye(), eye((if (a.port) b else a).pos), Gift.FERRY) } }
            !done(64) && s.highwaysFree() > 0 && s.roadsFree() < g.roadStock -> if (tool != 3) chip(Gift.AUTOROUTE)?.let { Hint(it.eye(), null) }
                else g.shops.firstOrNull()?.let { b -> g.houses.maxByOrNull { it.pos.dist(b.pos) }?.let { Hint(eye(it.pos), eye(b.pos)) } }
            !done(128) && s.roundsFree() > 0 -> s.net.nodes.firstOrNull { s.net.crossing(it) }?.let { n -> chip(Gift.ROND)?.let { Hint(it.eye(), eye(Cell.pos(n)), Gift.ROND) } }
            !done(1) && s.busFree() > 0 -> full.firstOrNull { s.onRoad(it.id) }?.let { f -> chip(Gift.BUS)?.let { Hint(it.eye(), eye(f.pos), Gift.BUS) } }
            !done(2) && g.buses.isNotEmpty() -> full.firstOrNull { f -> s.onRoad(f.id) && g.buses.none { it.home == f.id } }?.let { Hint(eye(it.pos), null) }
            !done(4) && s.metroFree() != null -> if ((s.nextLine(picked) ?: 0) >= TRAMS) Hint(eye(full[0].pos), eye(full[1].pos)) else items.firstOrNull { it.kind == null && it.line == s.metroFree() }?.let { Hint(it.eye(), null) }
            !done(8) && s.airFree() > 0 -> chip(Gift.AVION)?.let { c ->
                val a = g.stations.firstOrNull { it.air }
                val to = if (a == null) full[0] else g.stations.maxBy { it.pos.dist(a.pos) }.takeIf { it.pos.dist(a.pos) >= Sim.AIR_GAP }
                to?.let { Hint(c.eye(), eye(it.pos), Gift.AVION) }
            }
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
        class Bus(val id: Int) : Drag
        class Wagon(val id: Int, val loco: Boolean = false) : Drag
        /** Autoroute tendue depuis ce carreau. */
        class Way(val from: Int) : Drag
        /** Route en cours : carreaux deja parcourus par ce trait. */
        class Road(val way: MutableList<Int>, var p: V2) : Drag { /** Troncons poses par ce trait, et non deja la. */ val own = ArrayList<Boolean>() }
        data object Dig : Drag
        data object Tool : Drag
        /** Toucher simple : aucune ligne libre a tracer, mais on peut appeler un bus. */
        class Tap(val from: Int) : Drag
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
            is Drag.Car -> if (moved) sim?.state?.fleet?.firstOrNull { it.id == g.id }?.let { land(it.id) }
            is Drag.Bus -> if (moved) land(g.id)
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
                it.kind == null && !s.owned(it.line) -> Drag.Hud
                it.kind == null -> { tool = 0; Drag.Hold(it.line, clock) }
                it.kind == Gift.ROUTE -> Drag.Tool
                it.kind == Gift.AUTOROUTE && s.highwaysFree() > 0 -> { tool = if (tool == 3) 0 else 3; s.events += Event.Tap(tool); buzz(HapticFeedbackConstants.CLOCK_TICK); Drag.Hud }
                it.kind == Gift.FERRY && s.portsFree() > 0 || it.kind == Gift.ROND && s.roundsFree() > 0 -> Drag.Item(it.kind!!)
                it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON && s.wagonsFree() > 0 || it.kind == Gift.POLE && s.hubsFree() > 0 || it.kind == Gift.BUS && s.busFree() > 0 || it.kind == Gift.AVION && s.airFree() > 0 -> Drag.Item(it.kind)
                else -> Drag.Hud
            }
            when (drag) {
                is Drag.Hold -> { lineTap[it.line] = clock; s.events += Event.Tap(it.line) }
                is Drag.Item -> { heldX = it.x; heldY = it.y; heldK = 1f; heldA = 0f; s.events += Event.Grab(WORLD_W / 2) }
                is Drag.Tool -> { tool = if (tool == 3) 1 else (tool + 1) % 3; stockAt[Gift.ROUTE.ordinal] = clock; s.events += Event.Tap(tool); buzz(HapticFeedbackConstants.CLOCK_TICK) }
                else -> Unit
            }
            return
        }
        if (erase && tool > 0) { drag = Drag.Dig; move(s, px, py); return }
        if (erase) { drag = Drag.Erase; move(s, px, py); return }
        if (store.penOnly && !pen) { drag = Drag.Pan; return }
        if (tool == 2) { drag = Drag.Dig; move(s, px, py); return }
        if (tool == 1) { drag = Drag.Road(mutableListOf(rootAt(s, p) ?: Cell.of(near(s, p, reach())?.pos ?: p)), p); s.events += Event.Grab(p.x); return }
        if (tool == 3) { wayEnd(s, p)?.let { drag = Drag.Way(it); s.events += Event.Grab(p.x) } ?: run { drag = Drag.Pan }; return }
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
        s.state.buses.firstOrNull { b -> poses[b.id]?.let { q -> q.dist(p) < min(r * .7f, 24f) && (st == null || q.dist(p) < st.pos.dist(p)) } == true }?.let {
            drag = Drag.Bus(it.id)
            val q = poses.getValue(it.id)
            heldX = x(q); heldY = y(q); heldK = 1f; heldA = 0f
            s.events += Event.Grab(p.x)
            return
        }
        if (st != null) {
            if (s.nextLine(picked) == null) { drag = Drag.Tap(st.id); return }
            drag = Drag.New(st.id); over = st.id
            hit(st.id, clock, .12f); s.events += Event.Grab(st.x)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        s.state.fleet.filter { it.line < AIR && it.cars > (if (it.line < TRAMS) 1 else 2) }.firstOrNull { t -> (1 until t.cars).minOf { s.car(t, it).first.dist(p) }.let { it < r * .6f && it < s.car(t, 0).first.dist(p) } }?.let {
            val last = it.cars - 1
            drag = Drag.Wagon(it.id, it.engine(last) && s.car(it, last).first.dist(p) <= (0 until last).minOf { k -> s.car(it, k).first.dist(p) }); s.events += Event.Grab(p.x); return
        }
        s.state.fleet.filter { it.line < TRAMS }.minByOrNull { s.car(it, 0).first.dist(p) }?.takeIf { s.car(it, 0).first.dist(p) < r * .7f }?.let {
            drag = Drag.Car(it.id)
            val (q, d) = carAt(s, it, 0)
            heldX = x(q); heldY = y(q); heldK = 1f
            heldA = cam.turn(d).let { e -> atan2(e.y, e.x) }
            s.events += Event.Grab(p.x)
            return
        }
        var seg: Drag.Seg? = null
        var segD = r * .75f
        for (l in s.state.network) if (l.id < AIR) l.tracks.forEachIndexed { i, t ->
            val d = t.dist(p)
            if (d < segD) { segD = d; seg = Drag.Seg(l.id, l.stops[i], l.stops[(i + 1) % l.stops.size]) }
        }
        // Sans outil : on tire une route d'une maison, d'un batiment ou d'une route deja posee.
        if (s.state.roadStock > 0) (rootAt(s, p) ?: s.net.nodes.filter { s.net.touches(it) }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < min(segD, 24f) })?.let {
            drag = Drag.Road(mutableListOf(it), p); s.events += Event.Grab(p.x); hit(s.state.houses.firstOrNull { h -> h.cell == it }?.id ?: s.state.shops.firstOrNull { h -> h.cell == it }?.id ?: -1, clock, .14f); buzz(HapticFeedbackConstants.CLOCK_TICK); return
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
            is Drag.Tap -> if (moved) { deny(Gift.LIGNE); drag = Drag.Hud }
            is Drag.Bus -> hover = if (moved) id else -1
            is Drag.Road -> pave(s, g, st?.takeIf { it.pos.dist(p) < 30f }?.pos ?: p)
            Drag.Dig -> s.state.roads.map { Cell.ends(it) }.map { (a, b) -> Triple(a, b, distToSegment(p, Cell.pos(a), Cell.pos(b))) }.minByOrNull { it.third }?.takeIf { it.third < 15f }?.let { (a, b) ->
                s.dropRoad(a, b); s.events += Event.Tap(0); buzz(HapticFeedbackConstants.CLOCK_TICK)
            } ?: s.state.highways.firstOrNull { val (a, b) = Cell.ends(it); distToSegment(p, Cell.pos(a), Cell.pos(b)) < 15f }?.let { s.dropHighway(it); s.events += Event.Unlinked; buzz(HapticFeedbackConstants.CONFIRM) }
            // Le wagon se decroche des qu'on tire dessus, puis se pose comme un wagon de la reserve.
            is Drag.Wagon -> if (moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val at = s.car(t, if (g.loco) t.cars - 1 else max(1, t.wagons)).first
                if (if (g.loco) s.dropLoco(t) else s.dropWagon(t)) { heldX = x(at); heldY = y(at); heldK = 1f; heldA = 0f; cars.remove(t.id * 8 + t.cars); hops[t.id] = clock; drag = Drag.Item(if (g.loco) Gift.TRAM else Gift.WAGON) }
            }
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
            Drag.Erase -> if (entered) s.state.network.lastOrNull { id in it.stops && it.id < AIR }?.let { hit(id, clock, -.2f); s.remove(it, id) }
            is Drag.Item -> hover = if (g.kind == Gift.POLE || g.kind == Gift.BUS || g.kind == Gift.AVION || g.kind == Gift.FERRY) near(s, cam.world(px, py - lift()), reach() * 1.4f)?.id ?: id else -1
            else -> Unit
        }
        over = id
    }

    /** Un wagon va aussi sur le metro ; un tram, seulement sur une ligne de tram. */
    private fun nearestLine(s: Sim, p: V2, metro: Boolean = false) = s.state.network.filter { it.tracks.isNotEmpty() && it.id < if (metro) AIR else TRAMS }
        .minByOrNull { l -> l.tracks.minOf { it.dist(p) } }?.takeIf { l -> l.tracks.minOf { it.dist(p) } < reach() * 1.5f }

    private fun up(s: Sim, px: Float, py: Float) {
        val g = drag
        // L'icone flotte au-dessus du doigt : c'est elle qui vise.
        val p = if (g is Drag.Item || g is Drag.Car || g is Drag.Bus) cam.world(px, py - lift()) else cam.world(px, py)
        var placed = false
        fun put(at: V2) { placed = true; s.events += Event.Placed(at.x); buzz(HapticFeedbackConstants.CONFIRM) }
        fun closest(l: Line) = l.stops.minBy { s.station(it).pos.dist(p) }
        when (g) {
            is Drag.Item -> when (g.kind) {
                Gift.TRAM -> train(s, p, Gift.TRAM)?.let { if (s.addLoco(it)) { hops[it.id] = clock; put(p) } } ?: nearestLine(s, p)?.let { l -> s.addTram(l.id, closest(l))?.let { land(it.id); cars[it.id * 8] = -9f; put(p) } }
                Gift.WAGON -> (train(s, p, Gift.WAGON)
                    ?: nearestLine(s, p, true)?.let { l -> s.state.fleet.filter { it.line == l.id }.minByOrNull { it.wagons } })
                    ?.let { if (s.addWagon(it)) { hops[it.id] = clock; put(p) } }
                Gift.POLE -> (near(s, p, reach() * 1.4f) ?: near(s, cam.world(px, py), reach()))?.let { if (s.addHub(it)) { hit(it.id, clock, .25f); rings += Ring(it.pos, clock, 0, 70f); put(p) } }
                Gift.BUS -> spot(s, p, px, py)?.let { st -> s.addBus(st.id)?.let { b -> land(b.id); cars[b.id * 8] = -9f; hit(st.id, clock, .2f); put(p) } }
                Gift.AVION -> spot(s, p, px, py)?.let { st -> if (s.addAirport(st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[AIR], 110f); put(p) } }
                Gift.FERRY -> spot(s, p, px, py)?.let { st -> if (s.addPort(st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[SEA], 110f); put(p) } }
                Gift.ROND -> s.net.nodes.filter { s.net.meets(it) && it !in s.state.rounds }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < reach() * 1.6f }.let { n -> if (s.addRound(n ?: -1)) { rings += Ring(Cell.pos(n!!), clock, LINE_COLORS[4], 60f); put(p) } }
                else -> Unit
            }.also { if (!placed) { flies += Fly(g.kind, heldX, heldY, ink, clock); s.events += Event.Back } }
            is Drag.Way -> wayEnd(s, cam.world(px, py))?.takeIf { moved && it != g.from }?.let { if (s.addHighway(g.from, it)) { put(p); if (s.highwaysFree() <= 0) tool = 0 } }
            is Drag.Hold -> { picked = if (picked == g.line) -1 else g.line; buzz(HapticFeedbackConstants.CLOCK_TICK) }
            // Toucher une station sans tracer appelle un bus.
            is Drag.New -> if (!moved) call(s, g.from)
            is Drag.Tap -> if (!moved && !call(s, g.from)) deny(Gift.LIGNE)
            is Drag.Bus -> if (moved) s.state.buses.firstOrNull { it.id == g.id }?.let { b ->
                val st = spot(s, p, px, py)
                if (py > height - dock) { poses[b.id] = cam.world(heldX, heldY); s.recallBus(b); s.events += Event.Back }
                else { if (st != null) { s.moveBus(b, st.id); hit(st.id, clock, .2f); put(p) } else s.events += Event.Back; land(b.id) }
            }
            is Drag.Car -> if (!moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { cheer(it) } else s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val l = nearestLine(s, p)
                if (py > height - dock) { poses[t.id] = cam.world(heldX, heldY); s.recall(t); s.events += Event.Back }
                else if (l != null && l.id != t.line) {
                    val w = t.wagons; val two = t.locos
                    s.recall(t)
                    s.addTram(l.id, closest(l))?.let { n ->
                        n.wagons = w; n.locos = two
                        for (k in 0 until n.cars) cars[n.id * 8 + k] = -9f
                        poses.remove(t.id); raws.remove(t.id)
                        land(n.id); put(p)
                    }
                } else { land(t.id); s.events += Event.Back }
            }
            else -> Unit
        }
        cancel()
    }

    private fun pave(s: Sim, g: Drag.Road, to: V2) {
        // Un geste rapide saute des carreaux : on suit le trait pas a pas.
        val from = g.p; val n = max(1, ceil(from.dist(to) / 8f).toInt())
        g.p = to
        for (i in 1..n) if (drag === g) paveTo(s, g, from + (to - from) * (i / n.toFloat()))
    }
    /** Maison ou batiment sous le doigt : le carreau d'ou part sa route. */
    private fun rootAt(s: Sim, p: V2): Int? = s.state.houses.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < 26f }?.cell
        ?: s.state.shops.firstOrNull { abs(it.body.x - p.x) < 36f && abs(it.body.y - p.y) < 36f || it.pos.dist(p) < 26f }?.cell
    private fun paveTo(s: Sim, g: Drag.Road, p: V2) {
        fun tick() { s.events += Event.Tap(g.way.size % 7); buzz(HapticFeedbackConstants.CLOCK_TICK) }
        // Revenir sur ses pas efface ce que ce trait vient de poser.
        val turn = (max(0, g.way.size - 4)..g.way.size - 2).firstOrNull { Cell.pos(g.way[it]).dist(p) < 17f }
        if (turn != null) {
            while (g.way.size - 1 > turn) { val a = g.way.removeAt(g.way.size - 1); if (g.own.removeAt(g.own.size - 1)) s.dropRoad(a, g.way.last()) }
            tick(); return
        }
        val snap = rootAt(s, p)?.takeIf { it != g.way.first() }
        val goal = snap ?: Cell.of(p)
        while (g.way.last() != goal) {
            val a = g.way.last(); val b = Cell.toward(a, goal)
            // Au dernier carreau, on attend que le doigt y soit vraiment : pas de zigzag.
            if (b == goal && snap == null && Cell.pos(b).dist(p) > 17f || s.shut(b)) return
            val had = s.net.has(a, b)
            if (!s.addRoad(a, b)) { drag = Drag.Hud; return }
            g.way += b; g.own += !had
            tick()
            // Arrivee a une maison ou a un batiment : la route est finie.
            if (b in s.net.dead) {
                hit(s.state.houses.firstOrNull { it.cell == b }?.id ?: s.state.shops.firstOrNull { it.cell == b }?.id ?: -1, clock, .3f)
                s.events += Event.Placed(p.x); buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return
            }
        }
    }
    /** Toucher un tram : il sonne et sursaute. */
    private val hops = HashMap<Int, Float>()
    private fun cheer(t: Tram) { hops[t.id] = clock; sim?.events?.add(Event.Bell(sim!!.car(t, 0).first.x)) }

    private fun spot(s: Sim, p: V2, px: Float, py: Float) = near(s, p, reach() * 1.4f) ?: near(s, cam.world(px, py), reach())
    private fun call(s: Sim, id: Int): Boolean {
        if (s.state.buses.isEmpty()) return false
        if (s.callBus(id)) store.tips = store.tips or 2
        return true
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
        const val INK = 0xFF2B2B30.toInt()
        const val PAPER = 0xFFF8F4EA.toInt()
        const val ALERT = 0xFFC23A28.toInt()
    }
}
