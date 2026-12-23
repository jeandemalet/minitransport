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
class GameView(context: Context, private val store: Store, private val synth: Synth, /** Vitrine de l'accueil : la ville vit seule, sans tableau de bord ni geste. */ private val demo: Boolean = false) : View(context) {
    var sim: Sim? = null; private set
    /** 0 pause, 1 normal, 2 rapide. */
    var speed = 1
    /** Un menu couvre la ville : le temps s'arrete. */
    var covered = false
    /** Theme sombre : la ville reste de nuit. */
    var dark = false
    internal val upright get() = height > width
    /** Place reservee en haut et en bas de l'ecran. */
    internal val top get() = if (upright) 76 * dp else 0f
    /** Debout, une reserve fournie tient sur deux rangs : ouvrages, puis vehicules. */
    internal var twoRows = false
    internal var dock = 58 * resources.displayMetrics.density
    /** Jeu de routes en cours. */
    internal val road get() = sim?.state?.road == true
    var onPhase: (Phase) -> Unit = {}
    var onMenu: () -> Unit = {}

    internal val conductor = Conductor(synth)
    /** Jeu du port : ses grues. */
    internal var cranes: Cranes? = null; private set
    internal val canal get() = sim?.state?.canal == true
    internal fun signOf(g: Gift) = if (canal) sign(g, true) else if (g == Gift.POLE && sim?.state?.port == true) Sign.DEPOT else sign(g)
    internal val cam = Camera()
    internal var zoom = 1f
    internal var panX = 0f
    internal var panY = 0f
    internal var shownReveal = .5f
    internal val dp = resources.displayMetrics.density
    internal val font = ResourcesCompat.getFont(context, R.font.lexend)
    internal val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    internal val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(font, 800, false) }
    internal val heavy = Typeface.create(font, 800, false)
    internal val path = Path()
    internal var lastNs = 0L
    internal var acc = 0f
    internal var clock = 0f
    /** Duree de la derniere image. */
    internal var frame = 0f
    internal var lastPhase = Phase.PLAY
    internal var opened = 0f

    // Animations. Toutes partent a l'instant ou leur note s'entend.
    internal class Hit(val station: Int, val t0: Float, val amp: Float)
    internal class Ring(val at: V2, val t0: Float, val color: Int, val size: Float)
    /** Voyageur en route entre la file et le tram, ou du tram vers la station. */
    internal class Walk(val kind: Place, val station: Int, val tram: Int, val seat: Int, val slot: Int, val way: Int, val t0: Float, val t1: Float) { var from: V2? = null }
    internal class Slide(val station: Int, val slot: Int, val t0: Float)
    internal class Ghost(val pts: List<V2>, val color: Int, val t0: Float)
    /** Dernier etat dessine d'une ligne : un trace modifie glisse de l'ancien vers le nouveau. */
    internal class Skin(val src: List<Track>, val keys: List<Pair<Int, Int>>, val from: List<List<V2>?>, val to: List<List<V2>?>, val fresh: List<Boolean>, val t0: Float)
    internal val hits = ArrayList<Hit>()
    internal val rings = ArrayList<Ring>()
    internal val walks = ArrayList<Walk>()
    internal val slides = ArrayList<Slide>()
    internal val ghosts = ArrayList<Ghost>()
    internal val skins = HashMap<Int, Skin>()
    internal val births = HashMap<Int, Float>()
    internal val spawns = HashMap<Int, Float>()
    internal val cars = HashMap<Int, Float>()
    internal val grips = HashMap<Int, V2>()
    /** Traits tenus par le doigt a la derniere image, et le geste qui les tenait. */
    internal var sketched = emptyList<List<V2>>()
    internal var sketchOf: Drag? = null
    internal val live = arrayOfNulls<List<V2>>(2)
    internal val liveKey = arrayOfNulls<Any>(2)
    /** Trait lache dans le vide : il rentre dans sa station. */
    internal class Retract(val pts: List<V2>, val color: Int, val grip: Int, val t0: Float)
    internal val retracts = ArrayList<Retract>()
    internal class Glide(val off: V2, val t0: Float, val time: Float)
    /** Icone qui retourne a la reserve, en pixels. */
    internal class Fly(val kind: Gift, val x: Float, val y: Float, val color: Int, val t0: Float)
    internal val flies = ArrayList<Fly>()
    internal val glides = HashMap<Int, Glide>()
    internal val poses = HashMap<Int, V2>()
    internal val raws = HashMap<Int, V2>()
    internal val hubAt = HashMap<Int, Float>()
    internal val glow = HashMap<Int, Float>()
    internal val swell = FloatArray(LINE_COLORS.size)
    internal val chosen = FloatArray(LINE_COLORS.size)
    internal val owned = FloatArray(LINE_COLORS.size)
    internal val lineTap = FloatArray(LINE_COLORS.size) { -9f }
    internal val tapAt = FloatArray(5) { -9f }
    internal val stock = IntArray(Gift.entries.size) { -1 }
    internal val stockAt = FloatArray(Gift.entries.size) { -9f }
    /** Avion a la porte : 1 a l'arret, 0 en vol. */
    internal val parked = HashMap<Int, Float>()
    internal val turns = HashMap<Int, Float>()
    /** Objet tenu au-dessus du doigt : il suit avec un leger retard et s'aligne sur la voie visee. */
    internal var heldX = 0f
    internal var heldY = 0f
    internal var heldK = 1f
    internal var heldA = 0f
    internal var downX = 0f
    internal var downY = 0f
    internal var moved = false
    internal var velX = 0f
    internal var velY = 0f
    internal var idleAt = 0f
    internal val itemX = HashMap<Int, Float>()
    internal var scored = -9f
    internal var shownScore = 0
    internal var dusk = -9f
    internal var gifted = -9f
    internal val lit = FloatArray(3)
    internal val used = FloatArray(LINE_COLORS.size)
    internal var focus = 0f

    /** Rebond amorti : monte en 40 ms, depasse, se pose. */
    internal fun bounce(x: Float) = if (x < 0f || x > .8f) 0f else min(1f, x / .04f) * exp(-x * 8f) * cos(x * 15f)
    /** Depart vif, leger depassement, arret net. */
    internal fun spring(x: Float): Float { val t = x.coerceIn(0f, 1f) - 1f; return 1f + 2.4f * t * t * t + 1.4f * t * t }
    internal fun hit(station: Int, t: Float, amp: Float) { hits += Hit(station, t, amp) }
    /** Refus : le materiel qui manque, barre, au-dessus du doigt. */
    internal var denied: Gift? = null
    internal var deniedAt = -9f
    internal var denyX = 0f
    internal var denyY = 0f
    internal fun deny(k: Gift) { denied = k; deniedAt = clock; denyX = touchX; denyY = touchY; buzz(HapticFeedbackConstants.REJECT) }

    fun start(s: Sim) {
        sim = s
        zoom = 1f; panX = 0f; panY = 0f; yaw = 0f; pitch = Camera.TILT; homing = false; speed = 1; acc = 0f; drag = null
        picked = -1
        cranes = if (s.state.port) Cranes(s) else null
        hits.clear(); rings.clear(); walks.clear(); slides.clear(); ghosts.clear(); skins.clear(); laid.clear(); scraps.clear(); asphaltKey = -1L; roundAt.clear(); pinAt.clear(); pinSeen.clear(); pinFlies.clear(); wayAt.clear(); couple = -1; hops.clear(); bits.clear(); tool = rest(s); grove = emptyList(); groveKey = -1; airAt.clear()
        births.clear(); spawns.clear(); cars.clear(); grips.clear(); sketched = emptyList(); sketchOf = null
        retracts.clear(); flies.clear(); glides.clear(); poses.clear(); raws.clear(); hubAt.clear(); glow.clear(); parked.clear(); turns.clear(); liveKey.fill(null)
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
        // Pendant un glissement de menu, le fond ne deborde pas sur la vue voisine.
        c.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0f else ((now - lastNs) / 1e9f).coerceAtMost(.05f)
        lastNs = now
        clock += dt; frame = dt
        val s = sim ?: return
        if (!covered && speed > 0) {
            acc += dt * if (speed == 2) 2.2f else 1f
            while (acc >= STEP) { s.step(STEP); acc -= STEP }
        }
        if (demo) { canvas = c; showcase(s, dt); return }
        for (e in s.events) react(e)
        s.events.clear()
        conductor.tick(dt, if (s.state.road) s.state.shops.size else s.state.network.size, !covered, if (s.state.phase == Phase.PLAY && speed > 0) s.danger() else 0f)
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
        scene(c, s, now)
        // Fin de partie : le tableau de bord s'efface pendant que la camera avance.
        if (focus < .02f) drawHud(c, s)
        else if (focus < .9f) {
            c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * (1f - focus / .9f)).toInt())
            drawHud(c, s); c.restore()
        }
        postInvalidateOnAnimation()
    }

    /** Personne n'attend trop longtemps et la ville ne grandit plus. */
    internal fun showcase(s: Sim, dt: Float) {
        cranes?.let { k -> for (e in s.events) k.on(e, clock, clock + .6f) }
        s.events.clear()
        s.state.run {
            for (x in stations) { while (x.waiting.size > 4) x.waiting.removeAt(0); x.overload = 0f }
            for (x in shops) { x.pins = min(x.pins, 5); x.overload = 0f }
            for (x in ships) x.held = 0f
            time = Sim.DAY * 2.2f; nextStation = 99f; nextHouse = 99f
        }
        cam.w = width.toFloat(); cam.h = height.toFloat(); cam.upright = upright
        val at = s.state.stations.map { it.pos } + s.state.houses.map { it.pos } + s.state.shops.map { it.body }
        val lo = V2(at.minOf { it.x }, at.minOf { it.y }); val hi = V2(at.maxOf { it.x }, at.maxOf { it.y })
        val (across, along) = if (upright) hi.y - lo.y to hi.x - lo.x else hi.x - lo.x to hi.y - lo.y
        // La carte occupe le haut ; le nom et la ligne, le bas.
        cam.scale = min(cam.w * (if (upright) 1f else .58f) / (across + if (s.state.port) 190f else 150f), cam.h * (if (upright) .37f else .6f) / (along + if (s.state.port) 170f else 110f))
        cam.cx = (lo.x + hi.x) / 2; cam.cy = (lo.y + hi.y) / 2
        if (!upright) cam.cx -= cam.w * .19f / cam.scale
        cam.oy = -cam.h * (if (upright) .155f else .15f)
        settle(s); drawWorld(canvas ?: return, s)
        // Vitrine figee pendant les tests : une vue animee n'est jamais au repos.
        if (still) postInvalidateDelayed(500) else postInvalidateOnAnimation()
    }
    internal var canvas: Canvas? = null
    internal var wasX = 0f
    internal var wasY = 0f

    /** Suit chaque tram : un saut de position, voie redessinee ou changement de ligne, devient un glissement. */
    internal fun settle(s: Sim) {
        val ids = (s.state.fleet.map { it.id } + s.state.cars.map { it.id }).toHashSet()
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
                craft[t.id] = when (modeOf(t.line)) { Mode.METRO -> Gift.METRO; Mode.AVION -> Gift.AVION; Mode.FERRY -> Gift.FERRY; Mode.SHINKANSEN -> Gift.SHINKANSEN; Mode.CABLE -> Gift.CABLE; Mode.CAMION -> Gift.CAMION; else -> Gift.TRAM }
                if (clock - opened > .1f) source(t)?.let { glides[t.id] = Glide(cam.world(it.x, it.y) - raw, clock, .5f) }
            } else if (raw.dist(was) > 14f + modeOf(t.line).speed * .11f) glides[t.id] = Glide((poses[t.id] ?: was) - raw, clock, .38f)
            raws[t.id] = raw
            poses[t.id] = raw + off(t)
            if (flies(t.line)) parked[t.id] = parked.getOrDefault(t.id, 1f).let { it + ((if (t.stopped) 1f else 0f) - it) * min(1f, frame * 6f) }
        }
        for (k in s.state.cars) {
            craft[k.id] = Gift.ROUTE
            val (at, d) = s.carPos(k)
            // A l'entree et a la sortie du parking, un court glissement.
            val e = if (k.stopped || k.i == 0 && k.s < 30f) min(1f, frame * 12f) else 1f
            poses[k.id] = if (s.atHome(k)) at else (poses[k.id] ?: at).let { it + (at - it) * e }
            val g = cam.turn(d).let { atan2(it.y, it.x) }
            val now = turns[k.id] ?: g
            turns[k.id] = now + ((g - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * min(1f, frame * 20f)
        }
        for (st in s.state.stations) {
            val on = st.id == over && (drag is Drag.New || drag is Drag.End || drag is Drag.Seg)
            glow[st.id] = (glow[st.id] ?: 0f).let { it + ((if (on) 1f else 0f) - it) * min(1f, frame * 18f) }
        }
        couple = (drag as? Drag.Item)?.takeIf { it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON }?.takeIf { touchY < height - dock }?.let { train(s, cam.world(touchX, touchY - lift()), it.kind)?.id } ?: -1
        val a = aim(s)
        for (i in swell.indices) swell[i] += ((if (a?.id == i) 1f else 0f) - swell[i]) * min(1f, frame * 16f)
        if (drag is Drag.Item || drag is Drag.Car || drag is Drag.Plane) {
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
    internal val craft = HashMap<Int, Gift>()
    internal fun source(t: Tram) = if (t.line >= TRAMS && laid(t.line)) items.firstOrNull { it.kind == null && it.line == t.line } else chip(if (flies(t.line)) Gift.AVION else if (t.line == SEA) Gift.FERRY else Gift.TRAM)
    internal fun off(t: Tram) = slip(t.id)
    internal fun slip(id: Int): V2 = glides[id]?.let { g -> val x = ((clock - g.t0) / g.time).coerceIn(0f, 1f); g.off * ((1 - x) * (1 - x) * (1 - x)) } ?: V2(0f, 0f)
    internal fun carAt(s: Sim, t: Tram, k: Int): Pair<V2, V2> { val (p, d) = s.car(t, k); return p + off(t) to d }
    /** Rame ou le materiel tenu va s'atteler. */
    internal var couple = -1
    internal fun train(s: Sim, p: V2, k: Gift): Tram? {
        fun gap(t: Tram) = (0 until t.cars).minOf { s.car(t, it).first.dist(p) }
        return s.state.fleet.filter { if (k == Gift.TRAM) it.line < TRAMS && it.locos == 1 else it.line < AIR }.minByOrNull(::gap)?.takeIf { gap(it) < reach() * if (k == Gift.TRAM) .95f else 1.6f }
    }
    internal fun chip(k: Gift) = items.firstOrNull { it.kind == k }
    internal fun lift() = if (pen && (drag is Drag.Car || drag is Drag.Plane)) 0f else 30 * dp
    /** Ligne visee par le materiel tenu. */
    internal fun aim(s: Sim): Line? {
        val g = drag
        val ok = g is Drag.Item && (g.kind == Gift.TRAM || g.kind == Gift.WAGON) || g is Drag.Car && moved
        if (!ok || touchY > height - dock) return null
        return nearestLine(s, cam.world(touchX, touchY - lift()), g is Drag.Item && g.kind == Gift.WAGON)?.takeIf { l -> g !is Drag.Car || s.state.fleet.firstOrNull { it.id == g.id }?.line.let { it != null && it < TRAMS && it != l.id } }
    }
    /** Le tram part de l'endroit ou il a ete lache. */
    internal fun land(id: Int) { cam.world(heldX, heldY).let { poses[id] = it; raws[id] = V2(-9999f, -9999f) } }

    internal fun react(e: Event) {
        val s = sim ?: return
        val now = clock + synth.latency
        val t = clock + conductor.on(e) + synth.latency
        fun ring(id: Int, at: Float, color: Int, size: Float) { (s.state.stations.firstOrNull { it.id == id }?.pos ?: s.shop(id)?.body)?.let { rings += Ring(it, at, color, size) } }
        cranes?.on(e, clock, t)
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
            is Event.Medal -> { medal = now; rank = e.rank; burst(width / 2f, height * .3f, 90); buzz(HapticFeedbackConstants.LONG_PRESS) }
            is Event.Milestone -> { burst(side + 80 * dp, 44 * dp, 46); party = now; buzz(HapticFeedbackConstants.CONFIRM) }
            is Event.Bell -> Unit
            is Event.Pin -> Unit
            is Event.Picked -> { pinFlies += PinFly(e.shop, e.car, clock, max(t, clock + .22f)); scored = t; hit(e.shop, t, .06f) }
            is Event.NewHouse -> births[e.id] = t
            is Event.NewShop -> { births[e.id] = t; s.shop(e.id)?.let { rings += Ring(it.body, t + .05f, townColor(it.color), 70f); rings += Ring(it.body, t + Conductor.GRID, townColor(it.color), 110f) } }
            is Event.Lift, is Event.Sluice -> Unit
            is Event.Chime -> ring(e.station, t, LINE_COLORS[BULLET], 60f)
            is Event.Horn -> ring(e.station, t, LINE_COLORS[SEA], 60f)
            is Event.TakeOff -> { ring(e.station, t, ink, 60f); ring(e.station, t + Conductor.GRID, ink, 100f) }
            is Event.Unlocked -> { flies += Fly(Gift.AVION, side + 112 * dp, 62 * dp, ink, now); gifted = now; buzz(HapticFeedbackConstants.LONG_PRESS) }
            is Event.Refused -> deny(e.why.lowercase().let {
                when { "écluse" in it -> Gift.ECLUSE; "pont-canal" in it -> Gift.AUTOROUTE; "camion" in it -> Gift.CAMION; "shinkansen" in it -> Gift.SHINKANSEN; "téléphérique" in it -> Gift.CABLE; "rond-point" in it -> Gift.ROND; "feu" in it -> Gift.FEU; "tunnel" in it -> Gift.TUNNEL; "autoroute" in it -> Gift.AUTOROUTE; "ferry" in it -> Gift.FERRY; "avion" in it -> Gift.AVION; "route" in it -> Gift.ROUTE; "pont" in it -> Gift.PONT; "ligne" in it -> Gift.LIGNE; "aéroport" in it -> Gift.TERMINAL; "métro" in it -> Gift.METRO; "wagon" in it -> Gift.WAGON; else -> Gift.TRAM }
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
    internal fun buzz(k: Int) { if (store.haptics) performHapticFeedback(k) }

    internal fun camera(s: Sim, dt: Float) {
        shownReveal += (s.reveal() - shownReveal) * min(1f, dt * .8f)
        val goalDock = (if (!upright) 58 else if (s.state.road) (if (twoRows) 126 else 76) else if (twoRows) 158 else 108) * dp
        dock = if (dt == 0f || abs(goalDock - dock) > 60 * dp) goalDock else lerp(dock, goalDock, min(1f, dt * 5f))
        cam.w = width.toFloat(); cam.h = height.toFloat(); cam.upright = upright
        cam.oy = (top - dock) / 2
        val r = shownReveal
        val base = if (cam.upright) min(cam.w / (840f * r + 70f), (cam.h - top - dock) / (1600f * r + 120f))
            else min(cam.w / (1600f * r + 120f), (cam.h - dock) / (840f * r + 70f))
        val intro = ((clock - opened) / 1.1f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }
        // La camera ne se penche qu'une fois le decor construit.
        val set = solid && diorama?.let { it.stage.ready && it.prepare(s) } == true
        depth = (depth + dt * (if (set) 1.25f else -1.6f)).coerceIn(0f, 1f)
        val lean = if (leaning) 1f else if (diorama?.stage?.ready == true) ease(0f, 1f, depth) else 0f
        if (homing) { val k = min(1f, dt * 9f); yaw -= yaw * k; pitch += (Camera.TILT - pitch) * k; if (abs(yaw) < .002f && abs(pitch - Camera.TILT) < .002f) { yaw = 0f; pitch = Camera.TILT; homing = false } }
        cam.tilt = pitch * lean
        // Les angles d'ecran gardes d'une image a l'autre tournent avec la vue.
        val was = cam.yaw; cam.yaw = yaw * lean
        (cam.yaw - was).let { e -> if (e != 0f) { for (k in turns.keys.toList()) turns[k] = turns.getValue(k) - e; for (k in facing.keys.toList()) facing[k] = facing.getValue(k) - Math.toDegrees(e.toDouble()).toFloat(); heldA -= e } }
        if (lean == 0f && zoom < .8f) zoom = .8f
        // De biais, le premier plan grossit : on recule un peu pour tout garder.
        cam.scale = base * zoom * (1.14f - .14f * intro) * (1f - .07f * lean)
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
    internal var night = 0f
    internal fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = lerp((a shr sh and 255).toFloat(), (b shr sh and 255).toFloat(), t).toInt() shl sh
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
    internal fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    internal fun ease(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    internal fun nightAt(p: Float) = ease(.68f, .79f, p) * (1 - ease(.94f, 1f, p))
    /** Encre franche, sombre le jour et claire la nuit, jamais grise pendant le crepuscule. */
    internal val ink get() = if (night < .5f) INK else PAPER
    internal var ground = 0

    // ================================================================ projection
    internal fun x(p: V2) = cam.sx(p)
    internal fun y(p: V2) = cam.sy(p)
    internal fun trace(pts: List<V2>, closed: Boolean): Path {
        path.rewind()
        for (i in pts.indices) if (i == 0) path.moveTo(x(pts[i]), y(pts[i])) else path.lineTo(x(pts[i]), y(pts[i]))
        if (closed) path.close()
        return path
    }
    /** Trait dont la largeur est donnee en unites de monde. */
    internal fun band(c: Canvas, pts: List<V2>, w: Float) { stroke.strokeWidth = w * cam.scale; c.drawPath(trace(pts, false), stroke) }
    // ================================================================ ville
    /** Maquette en volume, sous cette vue ; creee au premier passage en 3D. */
    var models: () -> com.demalet.minitransport.stage.Stage? = { null }
    internal var diorama: Diorama? = null
    var solid = false; private set
    /** 0 le plan, 1 la maquette : la camera s'incline de l'un a l'autre. */
    internal var depth = 0f
    internal var waterNow = 0
    /** Essais : la prise de vue de la maquette, sans la maquette. */
    internal var leaning = false
    /** Rotation et inclinaison choisies a deux doigts ; homing : la vue revient au nord. */
    internal var yaw = 0f
    internal var pitch = Camera.TILT
    internal var homing = false
    private var needle = 0f
    internal fun beat() = conductor.beat()
    private var veil: LinearGradient? = null
    private var veilOf = 0
    private var seenAt = 0f
    private val glare2 = Paint()
    fun solid(on: Boolean) {
        if (on && diorama == null) diorama = models()?.let { Diorama(this, it) } ?: return
        solid = on
    }
    private fun scene(c: Canvas, s: Sim, ns: Long) {
        val d = diorama
        if (d == null || depth <= 0f || !d.stage.ready || !d.prepare(s)) { drawWorld(c, s); return }
        // Le plan s'efface pendant que la camera s'incline ; ses animations continuent sans etre vues.
        val plan = 1f - ease(.05f, .5f, depth)
        if (plan > 0f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * plan).toInt()) else { c.save(); c.clipRect(0f, 0f, 0f, 0f) }
        drawWorld(c, s); c.restore()
        // Sous un menu installe, la derniere image reste : rien a recalculer.
        if (!covered) seenAt = clock
        if (clock - seenAt < 1f) { d.show(s); d.stage.draw(cam, ns) }
        if (plan > 0f) return
        val low = height - dock * 1.35f; val high = (if (upright) 150 else 135) * dp
        if (veil == null || veilOf != ground * 31 + height) { veilOf = ground * 31 + height
            veil = LinearGradient(0f, 0f, 0f, height.toFloat(), intArrayOf(alpha(ground, .9f), alpha(ground, 0f), alpha(ground, 0f), alpha(ground, .86f)), floatArrayOf(0f, high / height, low / height, 1f), Shader.TileMode.CLAMP) }
        glare2.shader = veil; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glare2)
        if (s.state.road) {
            (drag as? Drag.Way)?.let { w -> if (moved) deck(c, Cell.pos(w.from), wayEnd(s, finger)?.let { Cell.pos(it) } ?: finger, 1f, .75f) }
            (drag as? Drag.Road)?.let { w -> val p = Cell.pos(w.way.last()); stroke.color = LINE_COLORS[0]; stroke.strokeWidth = 3f * cam.scale; c.drawCircle(x(p), y(p), (17f + 2f * sin(clock * 9f)) * cam.scale, stroke) }
            if (gridK > .02f) { stroke.color = alpha(ink, .3f * gridK); stroke.strokeWidth = 3f * cam.scale; c.drawPoints(dots2, stroke) }
            for (b in s.state.shops) if (b.overload > 0f) { val o = 47f * cam.scale * (1f + .05f * beat()); val px = x(b.body); val py = y(b.body)
                stroke.strokeWidth = 5f * cam.scale; stroke.color = ALERT; c.drawArc(px - o, py - o * .8f, px + o, py + o * .8f, -90f, 360f * b.overload.coerceIn(0f, 1f), false, stroke) }
        } else { for (l in ghosts) { val z = 1f - (clock - l.t0) / .28f; stroke.color = l.color; band(c, l.pts, LINE_W * z * z) }; drawDrag(c, s) }
        drawRings(c)
        s.state.fleet.firstOrNull { it.id == couple }?.let { t -> val p = carAt(s, t, 0).first; stroke.color = ink; stroke.strokeWidth = 3f * cam.scale; c.drawCircle(x(p), y(p) - 8f * cam.scale, (28f + 2f * sin(clock * 10f)) * cam.scale, stroke) }
        if (!s.state.road) drawHeld(c, s)
    }
    internal fun drawWorld(c: Canvas, s: Sim) {
        // Clair reste clair, sombre reste sombre : seul le reglage decide, en fondu.
        val goal = if (dark) 1f else if (solid && depth > .3f && sim === s) nightAt(s.dayPart) else 0f
        night = if (clock - opened < .1f) goal else night + (goal - night) * min(1f, frame * 7f)
        val m = s.city.colors
        ground = mix(m.groundDay, m.groundNight, night)
        val water = mix(m.waterDay, m.waterNight, night).let { if (s.state.port) mix(it, LINE_COLORS[SEA], .3f - .1f * night) else it }
        waterNow = water
        c.drawColor(ground)
        s.basins?.let { b ->
            // Les fleuves passent sous la mer et les lacs : chaque eau a sa teinte, donc son niveau.
            waters(c, s, b); drawTown(c, s); return
        }
        for (l in s.land.lakes) { fill.color = water; c.drawPath(trace(l, true), fill) }
        for (r in s.land.rivers) { stroke.color = water; band(c, r.pts, r.width) }
        if (s.state.road) { drawTown(c, s); return }
        if (s.state.port) { drawPort(c, s); return }
        // Ponts : l'eau s'ecarte de part et d'autre de la voie.
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.color = ground
        drawWater(c, s)
        drawCruise(c, s); stroke.strokeCap = Paint.Cap.BUTT; stroke.color = ground
        for (l in s.state.network) for (w in l.wet) band(c, w, LINE_W + 10f)
        stroke.strokeCap = Paint.Cap.ROUND
        drawRunways(c, s)
        drawLines(c, s)
        drawHandles(c, s)
        drawDrag(c, s)
        drawRings(c)
        for (st in s.state.stations) drawStation(c, st)
        for (t in s.state.fleet) if (laid(t.line) && !hangs(t.line)) for (k in t.cars - 1 downTo 0) { val (p, d) = carAt(s, t, k); drawCar(c, t, k, p, d) }
        for (t in s.state.fleet) if (t.line == SEA) drawBoat(c, s, t)
        for (t in s.state.fleet) if (hangs(t.line)) carAt(s, t, 0).let { (p, d) -> drawCar(c, t, 0, p, d) }
        for (st in s.state.stations) drawQueue(c, st)
        drawWalks(c, s)
        for (t in s.state.fleet) if (flies(t.line)) drawPlane(c, s, t)
        drawHeld(c, s)
    }

    // ================================================================ canaux
    /** Teinte de l'eau par niveau : mer profonde, fleuve, lac clair ; -1, un canal a sec. */
    internal fun shade(level: Int) = when (level) { 0 -> mix(waterNow, LINE_COLORS[SEA], .5f - .15f * night); 1 -> mix(waterNow, 0xFF6FAEC2.toInt(), lerp(.6f, .2f, night)); 2 -> mix(waterNow, 0xFF93CDBF.toInt(), lerp(.75f, .38f, night)); else -> mix(ground, INK, .13f) }
    private fun waters(c: Canvas, s: Sim, b: Basins) {
        for (r in s.land.rivers) { stroke.color = shade(1); band(c, r.pts, r.width) }
        for ((l, _, k) in b.lakes) { fill.color = shade(k); c.drawPath(trace(l, true), fill) }
    }
    private val beds = HashMap<Int, android.graphics.Path>()
    /** Canaux : une berge de pierre, puis l'eau au niveau du plan d'eau qu'ils touchent. */
    private fun drawCanals(c: Canvas, s: Sim, b: Basins, fresh: List<Int>) {
        val now = s.state.roads.toHashSet()
        val key = s.net.version * 1000L + fresh.size
        if (key != asphaltKey) {
            asphaltKey = key; for (p in beds.values) p.rewind(); asphalt.rewind()
            val skip = fresh.toHashSet()
            for (n in s.net.nodes) {
                val p = Cell.pos(n); val near = s.net.around(n).filter { val e = Cell.key(n, it); e in now && e !in skip }; if (near.isEmpty()) continue
                val bed = beds.getOrPut(s.net.levels[n] ?: -1) { android.graphics.Path() }
                fun mid(m: Int) = p + (Cell.pos(m) - p) * .5f
                for (path in arrayOf(bed, asphalt)) {
                    if (near.size == 1 || near.size > 2) for (m in near) mid(m).let { path.moveTo(p.x, p.y); path.lineTo(it.x, it.y) }
                    for (i in near.indices) for (j in i + 1 until near.size) { val u = mid(near[i]); val v = mid(near[j]); path.moveTo(u.x, u.y); path.quadTo(p.x, p.y, v.x, v.y) }
                }
            }
        }
        fun grown(k: Int, w: Float) { val (i, j) = Cell.ends(k); val p = Cell.pos(i); val q = Cell.pos(j); val x = (clock - laid.getValue(k)) / .26f; val m = (p + q) * .5f; val h = (q - p) * (.5f * min(1f, x * 2f)); band(c, listOf(m - h, m + h), w * spring(x)) }
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = roadEdge; stroke.strokeWidth = 30f; world(c) { c.drawPath(asphalt, stroke) }; for (k in fresh) grown(k, 30f)
        // L'eau naturelle reprend le dessus : la berge s'ouvre a l'embouchure.
        waters(c, s, b); stroke.strokeCap = Paint.Cap.ROUND
        for ((l, p) in beds) if (!p.isEmpty) { stroke.color = shade(l); stroke.strokeWidth = 23f; world(c) { c.drawPath(p, stroke) } }
        for (k in fresh) { stroke.color = shade(s.net.levels[Cell.ends(k).first] ?: s.net.levels[Cell.ends(k).second] ?: -1); grown(k, 23f) }
        // Seuils entre deux eaux de niveaux differents.
        stroke.strokeCap = Paint.Cap.BUTT
        for ((i, j) in b.weirs) { if (s.net.lock(i, j)) continue; val p = Cell.pos(i); val q = Cell.pos(j); val m = (p + q) * .5f; val n = (q - p).unit().perp() * 21f
            stroke.color = mix(ground, INK, .3f); band(c, listOf(m - n, m + n), 7f); stroke.color = mix(PAPER, ground, night); band(c, listOf(m - n, m + n), 3f) }
        stroke.strokeCap = Paint.Cap.ROUND
        locks(s)
        for (k in s.state.locks) drawLock(c, s, k)
    }
    /** Etat anime d'une ecluse : ouverture des deux portes, et part de remplissage entre les deux niveaux. */
    internal class Sas(var first: Float = 0f, var second: Float = 0f, var fill: Float = 0f)
    internal val sluices = HashMap<Int, Sas>()
    private var sasAt = -1f
    internal fun locks(s: Sim) {
        if (sasAt == clock) return; sasAt = clock
        sluices.keys.retainAll(s.state.locks.toSet())
        for (k in s.state.locks) {
            val (a, _) = Cell.ends(k); val g = sluices.getOrPut(k) { Sas() }; var one = 0f; var two = 0f; var full = g.fill
            for (v in s.state.cars) { if (v.stopped || v.i + 1 >= v.way.size) continue
                val l = Cell.pos(v.way[v.i]).dist(Cell.pos(v.way[v.i + 1]))
                if (Cell.key(v.way[v.i], v.way[v.i + 1]) == k) { val f = v.s / l; val from = v.way[v.i] == a
                    if (f < .34f) { if (from) one = 1f else two = 1f }; if (f > .62f) { if (from) two = 1f else one = 1f }
                    full = ((f - .34f) / .28f).coerceIn(0f, 1f).let { if (from) it else 1f - it } }
                else if (v.i + 2 < v.way.size && Cell.key(v.way[v.i + 1], v.way[v.i + 2]) == k && l - v.s < 16f && one + two == 0f) { if (v.way[v.i + 1] == a) one = .8f else two = .8f } }
            val e = min(1f, frame * 9f); g.first += (one - g.first) * e; g.second += (two - g.second) * e; g.fill += (full - g.fill) * min(1f, frame * 6f)
        }
    }
    private fun drawLock(c: Canvas, s: Sim, k: Int) {
        val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val l = a.dist(b); val d = (b - a).unit(); val n = d.perp(); val g = sluices[k] ?: return
        val la = s.net.levels[i] ?: 1; val lb = s.net.levels[j] ?: 1; val up = if (lb >= la) 1f else -1f
        val z = spring((clock - laid.getOrPut(k) { if (clock - opened < .1f) -9f else clock }) / .4f); if (z <= 0f) return
        stroke.strokeCap = Paint.Cap.BUTT
        val p0 = a + d * (l * .5f - 17f); val p1 = a + d * (l * .5f + 17f)
        stroke.color = mix(shade(la), shade(lb), g.fill); band(c, listOf(p0, p1), 23f)
        stroke.color = mix(roadEdge, INK, .35f); for (q in intArrayOf(-1, 1)) band(c, listOf(p0 - d * 4f + n * (q * 15.5f), p1 + d * 4f + n * (q * 15.5f)), 8.5f * z)
        stroke.color = mix(PAPER, ground, night * .6f); for (q in intArrayOf(-1, 1)) band(c, listOf(p0 - d * 2f + n * (q * 15.5f), p1 + d * 2f + n * (q * 15.5f)), 4f * z)
        // Portes busquees : elles pointent vers l'eau haute et se rabattent contre les bajoyers.
        stroke.strokeCap = Paint.Cap.ROUND; stroke.color = INK
        for ((o, w) in listOf(p0 to g.first, p1 to g.second)) for (q in intArrayOf(-1, 1)) { val h = o + n * (q * 11f)
            val t = lerp(.42f, PI.toFloat() / 2, w); band(c, listOf(h, h + (n * (-q * cos(t)) + d * (up * sin(t))) * (12.2f * z)), 3.2f) }
    }
    /** Peniche : coque a la couleur de son usine, sillage, et la cargaison qu'elle ramene. */
    private fun drawBarge(c: Canvas, k: Car, p: V2, col: Int, u: Float) {
        c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees((turns[k.id] ?: 0f).toDouble()).toFloat())
        if (night > .5f && !k.stopped) { path.rewind(); path.moveTo(11f * u, -2f * u); path.lineTo(34f * u, -8f * u); path.lineTo(34f * u, 8f * u); path.lineTo(11f * u, 2f * u); path.close(); fill.color = alpha(0xFFF3DDA0.toInt(), .2f); c.drawPath(path, fill) }
        if (!k.stopped && k.v > 6f) { stroke.strokeWidth = 1.5f * u; for (i in 0..1) { val z = (clock * .8f + k.id * .37f + i * .5f) % 1f; stroke.color = alpha(PAPER, .55f * (1f - z)); for (q in intArrayOf(-1, 1)) c.drawLine((-13f - 9f * z) * u, q * (2.4f + 2.4f * z) * u, (-17f - 9f * z) * u, q * (3.2f + 2.4f * z) * u, stroke) } }
        fun hull(m: Float) { val l = 13f - m; val w = 5.4f - m; path.rewind(); path.moveTo(-l * u, -w * u); path.lineTo(l * .35f * u, -w * u); path.quadTo(l * .85f * u, -w * .85f * u, l * u, 0f); path.quadTo(l * .85f * u, w * .85f * u, l * .35f * u, w * u); path.lineTo(-l * u, w * u); path.close(); c.drawPath(path, fill) }
        fill.color = mix(col, INK, .42f); hull(0f); fill.color = col; hull(1.2f)
        fill.color = PAPER; c.drawRoundRect(-10.6f * u, -2.7f * u, -6.8f * u, 2.7f * u, .8f * u, .8f * u, fill)
        fill.color = mix(col, INK, .5f); c.drawRoundRect(-4.8f * u, -3f * u, 6f * u, 3f * u, .8f * u, .8f * u, fill)
        if (k.loaded && pinFlies.none { it.car == k.id }) { fill.color = PAPER; c.drawCircle(.6f * u, 0f, 3.6f * u, fill) }
        c.restore()
    }

    // ================================================================ port
    /** Teinte des conteneurs et des usines : une par forme. */
    internal fun goods(k: Place) = LINE_COLORS[when (k) { Place.ROND -> 0; Place.CARRE -> 1; Place.TRIANGLE -> 2; Place.LOSANGE -> 4; Place.CROIX -> 3; Place.ETOILE -> 5; Place.PENTAGONE -> 6; Place.DEMI -> 11; Place.QUAI -> TRUCKS }].let { mix(it, PAPER, .1f * night) }
    internal fun drawPort(c: Canvas, s: Sim) {
        val k = cranes ?: return
        k.tick(clock, frame)
        drawSwell(c, s); drawBeams(c, s)
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = ground
        for (l in s.state.network) for (w in l.wet) band(c, w, if (hauls(l.id)) LINE_W * 2f + 8f else LINE_W + 10f)
        stroke.strokeCap = Paint.Cap.ROUND
        for (st in s.state.stations) if (st.kind == Place.QUAI) drawQuay(c, s, st)
        drawLines(c, s); drawHandles(c, s); drawDrag(c, s); drawRings(c)
        for (st in s.state.stations) drawStation(c, st)
        for (v in s.state.ships) drawShip(c, s, k, v)
        for (st in s.state.stations) if (st.kind == Place.QUAI) drawYard(c, k, st) else drawQueue(c, st)
        for (t in s.state.fleet) for (n in t.cars - 1 downTo 0) { val (p, d) = carAt(s, t, n); if (hauls(t.line)) drawTruck(c, s, t, p, d) else drawCar(c, t, n, p, d) }
        drawWalks(c, s)
        for (x in k.list) drawCrane(c, s, x)
        drawHeld(c, s)
    }

    /** Phares : une tour vue d'en haut, et deux faisceaux qui balaient l'eau, un demi-tour toutes les deux mesures. */
    internal var lamps = emptyList<V2>()
    internal var lampsOf: Sim? = null
    internal fun sweepAt() = clock * PI.toFloat() / (32 * Conductor.GRID)
    internal var ray: RadialGradient? = null
    internal var rayOf = 0
    internal val glare = Paint(Paint.ANTI_ALIAS_FLAG)
    internal fun lamps(s: Sim): List<V2> { if (lampsOf !== s) { lampsOf = s; lamps = s.land.shores.flatMap { it.lights(s.land) } }; return lamps }
    internal fun drawBeams(c: Canvas, s: Sim) {
        val lamps = lamps(s)
        val u = cam.scale; val far = 400f; val a = .34f + .1f * night; val key = (a * 100).toInt()
        if (ray == null || rayOf != key) { rayOf = key; ray = RadialGradient(0f, 0f, far, intArrayOf(alpha(LAMP, a), alpha(LAMP, a * .45f), alpha(LAMP, 0f)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP); glare.shader = ray }
        for ((i, p) in lamps.withIndex()) {
            c.save(); c.translate(x(p), y(p)); c.scale(u, u); c.rotate(Math.toDegrees((sweepAt() * (if (i % 2 == 0) 1 else -1)).toDouble()).toFloat() + i * 67f + if (cam.upright) 90f else 0f)
            for (q in 0..1) { path.rewind(); path.moveTo(0f, -3f); path.lineTo(far, -58f); path.lineTo(far, 58f); path.lineTo(0f, 3f); path.close(); c.drawPath(path, glare); c.rotate(180f) }
            c.restore()
        }
        for (p in lamps) {
            val a0 = x(p); val b0 = y(p)
            fill.color = alpha(INK, .16f); c.drawCircle(a0 + 6f * u, b0 + 9f * u, 14f * u, fill)
            fill.color = ground; c.drawCircle(a0, b0, 17f * u, fill)
            fill.color = LINE_COLORS[0]; c.drawCircle(a0, b0, 14.5f * u, fill)
            fill.color = PAPER; c.drawCircle(a0, b0, 10f * u, fill)
            fill.color = INK; c.drawCircle(a0, b0, 6f * u, fill)
            fill.color = LAMP; c.drawCircle(a0, b0, 3.6f * u, fill)
        }
    }
    /** Part de lumiere qu'un phare jette sur ce point : la coque s'eclaire au passage. */
    internal fun lit(p: V2): Float = lamps.withIndex().maxOfOrNull { (i, q) ->
        val d = p - q; val t = atan2(d.y, d.x) - sweepAt() * (if (i % 2 == 0) 1 else -1) - Math.toRadians(i * 67.0).toFloat()
        (1f - abs(sin(t)) * 5f).coerceAtLeast(0f) * (1f - d.len / 400f).coerceAtLeast(0f)
    } ?: 0f

    /** Clapot : de courts traits paralleles a la rive, qui respirent. */
    internal fun drawSwell(c: Canvas, s: Sim) {
        stroke.strokeWidth = 1.6f * cam.scale
        for (h in s.land.shores) for (i in 0..38) for (j in 0..2) {
            val a = clock * .5f + i * 2.4f + j * 1.7f; val z = .5f + .5f * sin(a)
            val p = V2(i * 43f + j * 17f + 9f * sin(a * .4f), h.edge(i * 43f + j * 17f) + h.sea * (76f + j * 44f + 10f * sin(i * 1.9f))); val w = V2(5f + 8f * z, 0f)
            stroke.color = alpha(ink, .05f + .07f * z); c.drawLine(x(p - w), y(p - w), x(p + w), y(p + w), stroke)
        }
    }

    /** Rectangle du monde, de coin a coin. */
    internal fun slab(c: Canvas, a: V2, b: V2, r: Float, col: Int) { fill.color = col; c.drawRoundRect(min(x(a), x(b)), min(y(a), y(b)), max(x(a), x(b)), max(y(a), y(b)), r * cam.scale, r * cam.scale, fill) }

    /** Quai : un aplat, son arete, le rail du portique. */
    internal fun drawQuay(c: Canvas, s: Sim, st: Station) {
        val h = s.shore(st); val e = h.sea.toFloat(); val y0 = h.edge(st.x); val k = born(st)
        val w = 112f * k
        slab(c, V2(st.x - w, st.y - e * 25f), V2(st.x + w, y0 + e * 5f), 5f, mix(ground, ink, .13f))
        slab(c, V2(st.x - w, y0 - e), V2(st.x + w, y0 + e * 5f), 2f, mix(ground, ink, .5f))
        stroke.color = mix(ground, ink, .34f)
        band(c, listOf(V2(st.x - w + 6f, y0 - e * 19f), V2(st.x + w - 6f, y0 - e * 19f)), 2f)
    }
    internal fun born(st: Station) = births[st.id]?.let { spring((clock - it) / .5f).coerceAtLeast(0f) } ?: 1f

    /** Conteneur : un aplat, sa forme en clair. high : hauteur au bout du cable, 0 pose. */
    internal fun container(c: Canvas, p: V2, d: V2, kind: Place, high: Float = 0f, k: Float = 1f) {
        val u = cam.scale * k * (1f + .22f * high); val e = cam.turn(d); val col = goods(kind)
        val px = x(p); val py = y(p) - high * 9f * cam.scale; val deg = Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat()
        fun body(m: Float, colour: Int) { fill.color = colour; c.drawRoundRect(-(BOX_L / 2 + m) * u, -(BOX_W / 2 + m) * u, (BOX_L / 2 + m) * u, (BOX_W / 2 + m) * u, 1.6f * u, 1.6f * u, fill) }
        c.save(); c.translate(x(p) + (1.5f + 9f * high) * cam.scale, y(p) + (2f + 13f * high) * cam.scale); c.rotate(deg); body(0f, alpha(INK, .22f - .1f * high)); c.restore()
        c.save(); c.translate(px, py); c.rotate(deg)
        body(1f, ground); body(0f, col); c.restore()
        glyph(c, kind, px, py, 3.8f * u, PAPER)
    }

    internal val along = V2(1f, 0f)
    internal fun drawYard(c: Canvas, k: Cranes, st: Station) {
        val gone = slides.filter { it.station == st.id && clock - it.t0 < .22f }
        val n = st.waiting.size - k.flying(st, Crane.Goal.YARD) - walks.count { it.way == 0 && it.station == st.id }
        for (i in 0 until min(24, n)) {
            var p = k.yard(st, i)
            for (g in gone) if (i >= g.slot && i / 12 == (i + 1) / 12) p += (k.yard(st, i + 1) - p) * (1f - ease(0f, .22f, clock - g.t0))
            val pop = if (i == n - 1) spawns[st.id]?.let { spring((clock - it) / .3f) } ?: 1f else 1f
            if (pop > 0f) container(c, if (i >= 12) p - V2(2.5f, 3f) else p, along, st.waiting[i], if (i >= 12) .12f else 0f, pop)
        }
        // Celui que la grue vient chercher reste a sa place jusqu'a l'accroche.
        for (x in k.list) if (x.station === st && x.load == null) x.jobs.firstOrNull()?.takeIf { it.goal == Crane.Goal.SHIP }?.let { container(c, it.from(), along, it.kind) }
        for (i in 0 until min(12, st.stock - walks.count { it.way == -1 && it.station == st.id })) container(c, k.stock(st, i), along, Place.QUAI)
    }

    internal fun drawShip(c: Canvas, s: Sim, k: Cranes, v: Ship) {
        val (p, d) = s.shipPos(v); val u = cam.scale; val e = cam.turn(d); val st = s.station(v.dock)
        // Il roule doucement, et accuse chaque conteneur.
        val roll = .5f * sin(clock * 1.1f + v.id) + (if (v.phase == 1) 1.1f * bounce(clock - k.shocks(st)) else 0f)
        val go = v.v / Ship.SPEED; val l = v.half; val b = v.beam
        c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat() + roll * .5f)
        if (go > .03f) for (q in intArrayOf(-1, 1)) {
            // Sillage : un simple V.
            stroke.color = alpha(PAPER, .5f * go); stroke.strokeWidth = 3f * u; c.drawLine((-l - 6f) * u, q * b * .7f * u, (-l - 6f - 34f * go) * u, q * (b * .7f + 9f * go) * u, stroke)
        }
        fun hull(m: Float) {
            val n = l * .62f
            path.rewind(); path.moveTo((-l + 5f - m) * u, (-b - m) * u); path.lineTo(n * u, (-b - m) * u)
            path.cubicTo((l - 10f) * u, (-b - m) * u, (l + m) * u, -b * .34f * u, (l + 2f + m) * u, 0f)
            path.cubicTo((l + m) * u, b * .34f * u, (l - 10f) * u, (b + m) * u, n * u, (b + m) * u)
            path.lineTo((-l + 5f - m) * u, (b + m) * u); path.quadTo((-l - m) * u, 0f, (-l + 5f - m) * u, (-b - m) * u); path.close()
        }
        val coat = mix(mix(INK, LINE_COLORS[SEA], if (v.big) .25f else .6f), LAMP, .55f * lit(p))
        fill.color = ground; hull(2.5f); c.drawPath(path, fill)
        fill.color = coat; hull(0f); c.drawPath(path, fill)
        // Passerelle : une seule barre claire.
        val x0 = -l + (if (v.big) 20f else 12f)
        fill.color = PAPER; c.drawRoundRect((x0 - 4f) * u, (-b + 5f) * u, (x0 + 4f) * u, (b - 5f) * u, 2f * u, 2f * u, fill)
        c.restore()
        fun at(i: Int) = v.slot(i).let { p + d * it.x + d.perp() * it.y }
        for (i in v.cargo.indices) container(c, at(i), d, v.cargo[i])
        for (x in k.list) if (x.station === st && x.load == null) x.jobs.firstOrNull()?.takeIf { it.goal == Crane.Goal.YARD }?.let { container(c, it.from(), d, it.kind) }
        for (i in 0 until v.loaded - k.flying(st, Crane.Goal.SHIP)) container(c, at(i), d, Place.QUAI)
        // Il attend devant un quai plein : une pendule bat au-dessus de sa proue.
        if (v.held > 1f) {
            val r = 10f * u; val q = p + d * l; stroke.color = ALERT; stroke.strokeWidth = 3f * u
            c.drawCircle(x(q), y(q), r * (1f + .1f * conductor.beat()), stroke); c.drawLine(x(q), y(q), x(q), y(q) - r * .6f, stroke); c.drawLine(x(q), y(q), x(q) + r * .45f, y(q), stroke)
        }
    }

    internal fun drawTruck(c: Canvas, s: Sim, t: Tram, p: V2, d: V2) {
        val u = cam.scale; val e = cam.turn(d)
        c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat())
        fill.color = alpha(INK, .2f); c.drawRoundRect(-22f * u, -5f * u, 28f * u, 9f * u, 3f * u, 3f * u, fill)
        fill.color = ground; c.drawRoundRect(-24.5f * u, -8.6f * u, 27.5f * u, 8.6f * u, 3f * u, 3f * u, fill)
        fill.color = tint(t.line); c.drawRoundRect(-23f * u, -7f * u, 14f * u, 7f * u, 2f * u, 2f * u, fill)
        fill.color = PAPER; c.drawRoundRect(-20.8f * u, -4.8f * u, 11.8f * u, 4.8f * u, 1f * u, 1f * u, fill)
        fill.color = tint(t.line); c.drawRoundRect(15f * u, -7f * u, 26f * u, 7f * u, 3f * u, 3f * u, fill)
        fill.color = INK; c.drawRoundRect(20.5f * u, -5.4f * u, 23.6f * u, 5.4f * u, 1.2f * u, 1.2f * u, fill)
        c.restore()
        for (j in 0 until Tram.TRUCK) { val q = seat(s, t, j); val r = t.riders.getOrNull(j)
            if (r == null) { fill.color = alpha(INK, .3f); c.drawCircle(x(q), y(q), 1.5f * u, fill) } else if (walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) glyph(c, r, x(q), y(q), 4.5f * u, INK) }
    }

    /** Grue vue d'en haut : son ombre dit la hauteur, le conteneur grossit en montant. */
    internal fun drawCrane(c: Canvas, s: Sim, k: Crane) {
        val u = cam.scale; val steel = LINE_COLORS[2]; val dark = mix(steel, INK, .45f); val z = born(k.station); if (z <= 0f) return
        val h = k.head
        // Poussiere a l'atterrissage.
        val dust = (clock - k.landed) / .4f
        if (dust in 0f..1f) { stroke.color = alpha(ink, .28f * (1f - dust)); stroke.strokeWidth = 2f * u * (1f - dust); c.drawCircle(x(h), y(h), (8f + 13f * dust) * u, stroke) }
        k.load?.let { container(c, h, along, it, k.high) }
        val up = k.high * 9f * u
        fun beam(a: V2, b: V2, w: Float) {
            val l = a.dist(b); if (l < 1f) return
            stroke.color = ground; band(c, listOf(a, b), w + 2.5f); stroke.color = steel; band(c, listOf(a, b), w)
        }
        run {
            val e = s.shore(k.station).sea.toFloat(); val edge = s.shore(k.station).edge(k.station.x); val w = V2(15f, 0f)
            // Pieds sur leur rail.
            V2(h.x, edge - e * 19f).let { o -> stroke.color = dark; band(c, listOf(o - w, o + w), 9f) }
            beam(V2(h.x, k.station.y - e * 20f), V2(h.x, edge + e * (6f + 56f * k.boom)), 6f)
        }
        // Palonnier : un cadre fin qui laisse voir le conteneur, et le chariot au milieu.
        val e = cam.turn(along); val w = 9f * u * (1f + .22f * k.high); val v = 6.8f * u * (1f + .22f * k.high); val (a, b) = if (abs(e.x) > .5f) w to v else v to w
        val cx = x(h); val cy = y(h) - up
        stroke.color = dark; stroke.strokeWidth = 2.6f * u; c.drawRoundRect(cx - a, cy - b, cx + a, cy + b, 2f * u, 2f * u, stroke)
        if (k.load == null) { stroke.strokeWidth = 1.8f * u; c.drawLine(cx - a, cy - b, cx + a, cy + b, stroke); c.drawLine(cx - a, cy + b, cx + a, cy - b, stroke); fill.color = dark; c.drawCircle(cx, cy, 3.6f * u, fill) }
    }

    /** Ville du jeu de routes, du sol vers le ciel : ponts, chaussee, collines, maisons, voitures, autoroutes. */
    internal fun drawTown(c: Canvas, s: Sim) {
        if (s.state.canal) { drawSwell(c, s); drawBeams(c, s) }
        drawGrove(c, s)
        drawPaving(c, s)
        drawHills(c, s)
        drawHomes(c, s)
        fun up(k: Car) = !k.stopped && k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1])
        for (k in s.state.cars) if (!s.atHome(k) && !up(k)) drawAuto(c, s, k)
        drawLights(c, s)
        drawHighways(c, s)
        // La maison au bout d'une bretelle reste visible.
        for (h in s.state.houses) if (s.state.highways.any { k -> Cell.ends(k).toList().contains(h.cell) }) drawHouse(c, h)
        for (k in s.state.cars) if (up(k)) drawAuto(c, s, k)
        drawRings(c)
        drawPins(c, s)
    }

    /** Taille d'une station : naissance, rebonds sur les notes, battement d'alerte. */
    internal fun size(st: Station): Float {
        val b = births[st.id]?.let { val x = (clock - it) / .5f; if (x < 0f) 0f else spring(x) } ?: 1f
        var k = 1f
        for (h in hits) if (h.station == st.id) k += h.amp * bounce(clock - h.t0)
        if (st.overload > 0f && !covered) k += (.05f + .13f * st.overload) * conductor.beat()
        return b * k
    }

    internal fun resample(p: List<V2>): List<V2> { val t = Track(p); return (0..39).map { t.at(t.length * it / 39f) } }

    internal fun skin(s: Sim, l: Line): Skin {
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
    internal var pulled: Pair<Int, Int>? = null
    internal fun held(l: Line, key: Pair<Int, Int>) = (drag as? Drag.Seg)?.let { it.line == l.id && (it.a to it.b == key || it.b to it.a == key) } ?: false

    /** Troncon lache : il revient en place comme une corde. */
    internal fun snap(s: Sim, g: Drag.Seg) {
        val l = s.line(g.line) ?: return
        val k = skins[l.id]?.takeIf { it.src === l.tracks } ?: return
        if (sketched.size < 2) return
        val pts = sketched[0] + sketched[1].reversed()
        val from = k.keys.mapIndexed { i, key -> resample(if (key == g.a to g.b) pts else if (key == g.b to g.a) pts.reversed() else shown(k, i)) }
        skins[l.id] = Skin(k.src, k.keys, from, k.src.map { resample(it.pts) }, k.fresh.map { false }, clock)
    }

    internal fun shown(k: Skin, i: Int): List<V2> {
        val a = k.from[i]; val x = (clock - k.t0) / .34f
        if (a == null || x >= 1f) return k.src[i].pts
        val b = k.to[i]!!; val e = spring(x)
        return List(a.size) { V2(lerp(a[it].x, b[it].x, e), lerp(a[it].y, b[it].y, e)) }
    }

    /** Piste sous une station qui a son aeroport. */
    internal val airAt = HashMap<Int, Float>()
    internal fun drawRunways(c: Canvas, s: Sim) {
        for (st in s.state.stations) if (st.air) {
            val k = spring((clock - airAt.getOrPut(st.id) { if (clock - opened < .1f) -9f else clock }) / .5f)
            val d = V2(.7071f, -.7071f)
            stroke.strokeCap = Paint.Cap.BUTT
            stroke.color = mix(ground, ink, .24f); band(c, listOf(st.pos - d * (62f * k), st.pos + d * (62f * k)), 22f)
            stroke.color = ground
            for (i in intArrayOf(-3, -2, 2, 3)) band(c, listOf(st.pos + d * ((i * 17f - 4f) * k), st.pos + d * ((i * 17f + 4f) * k)), 3f)
            // Aerogare : une porte par liaison, de la couleur de l'avion qui y va.
            val m = st.pos - d.perp() * 43f; val gates = s.state.network.filter { it.mode == Mode.AVION && st.id in it.stops }
            val half = max(20f, gates.size * 8f + 6f) * k
            stroke.color = alpha(INK, .14f); band(c, listOf(m - d * half + V2(3f, 4f), m + d * half + V2(3f, 4f)), 20f)
            stroke.color = mix(ground, ink, .8f); band(c, listOf(m - d * half, m + d * half), 18f)
            stroke.color = mix(ground, ink, .55f); band(c, listOf(m - d * (half - 3f) - d.perp() * 5f, m + d * (half - 3f) - d.perp() * 5f), 3f)
            gates.forEachIndexed { i, l -> val q = m + d * ((i - (gates.size - 1) / 2f) * 15f) + d.perp() * 8f; stroke.color = hueOf(l.id); band(c, listOf(q, q + d.perp() * (9f * k)), 9f) }
            stroke.strokeCap = Paint.Cap.ROUND
        }
    }

    /** Outil : 0 range, 1 trace une route, 2 gomme, 3 tend une autoroute. */
    internal var tool = 0
    /** Au repos, le jeu de routes trace. */
    internal fun rest(s: Sim) = if (s.state.road) 1 else 0
    internal val laid = HashMap<Int, Float>()
    internal class Scrap(val a: V2, val b: V2, val t0: Float)
    internal val scraps = ArrayList<Scrap>()
    /** Chaussee deja posee, en unites de monde : refaite seulement quand le reseau change. */
    internal val asphalt = Path()
    internal var asphaltKey = -1L
    internal val frameOf = android.graphics.Matrix()
    /** Dessine en unites de monde. */
    internal inline fun world(c: Canvas, dy: Float = 0f, draw: () -> Unit) {
        val k = cam.scale; val ox = cam.w / 2; val oy = cam.h / 2 + cam.oy + dy
        frameOf.setValues(if (cam.upright) floatArrayOf(0f, -k, ox + cam.cy * k, k, 0f, oy - cam.cx * k, 0f, 0f, 1f) else floatArrayOf(k, 0f, ox - cam.cx * k, 0f, k, oy - cam.cy * k, 0f, 0f, 1f))
        c.save(); c.concat(frameOf); draw(); c.restore()
    }
    internal val roadFill get() = if (canal) shade(1) else mix(0xFFFFFFFF.toInt(), 0xFF565B66.toInt(), night)
    internal val roadEdge get() = if (canal) mix(mix(ground, INK, .3f), 0xFF14161A.toInt(), night * .8f) else mix(mix(ground, INK, .42f), 0xFF14161A.toInt(), night)

    internal fun drawPaving(c: Canvas, s: Sim) {
        val g = s.state
        if (!demo) {
            // Trame discrete, plus marquee pendant qu'on trace.
            gridK += ((if (drag is Drag.Road || drag is Drag.Way || drag == Drag.Dig) 1f else 0f) - gridK) * min(1f, frame * 10f)
            stroke.color = alpha(ink, .07f + .2f * gridK); stroke.strokeWidth = (3f + gridK) * cam.scale
            for (i in 0 until DOTS.size / 2) { val p = V2(DOTS[2 * i], DOTS[2 * i + 1]); dots2[2 * i] = x(p); dots2[2 * i + 1] = y(p) }
            c.drawPoints(dots2, stroke)
        }
        // Troncons retires : ils retrecissent et disparaissent.
        val now = g.roads.toHashSet()
        for (k in laid.keys.filter { it !in now }) { laid.remove(k); val (a, b) = Cell.ends(k); scraps += Scrap(Cell.pos(a), Cell.pos(b), clock) }
        scraps.removeAll { clock - it.t0 > .25f }
        for (e in scraps) { val z = 1f - (clock - e.t0) / .25f; stroke.color = roadEdge; band(c, listOf(e.a, e.b), 28f * z); stroke.color = roadFill; band(c, listOf(e.a, e.b), 23f * z) }
        if (g.roads.isEmpty() && s.basins == null) return
        val fresh = g.roads.filter { clock - laid.getOrPut(it) { if (clock - opened < .1f) -9f else clock } < .26f }
        s.basins?.let { drawCanals(c, s, it, fresh); basinsOf(c, s); return }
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
        // Ponts : ombre sur l'eau, piles et tablier, sous la chaussee.
        stroke.strokeCap = Paint.Cap.BUTT
        for (k in s.net.wet) { val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val n = (b - a).unit()
            c.save(); c.translate(5f * cam.scale, 11f * cam.scale); stroke.color = alpha(INK, .2f); band(c, listOf(a - n * 3f, b + n * 3f), 32f); c.restore()
            stroke.color = mix(ground, INK, .3f); band(c, listOf(a - n * 5f, b + n * 5f), 40f)
            val m = (a + b) * .5f; stroke.color = mix(ground, INK, .55f); band(c, listOf(m - n.perp() * 24f, m + n.perp() * 24f), 7f) }
        stroke.strokeCap = Paint.Cap.ROUND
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
        for (k in s.net.wet) { val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val n = (b - a).unit().perp() * 15.5f
            stroke.color = mix(ground, ink, .85f); for (q in listOf(n, n * -1f)) band(c, listOf(a + q, b + q), 3.4f) }
        basinsOf(c, s)
    }
    private fun basinsOf(c: Canvas, s: Sim) {
        val g = s.state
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
    internal val roundAt = HashMap<Int, Float>()
    internal var gridK = 0f
    internal val dots2 = FloatArray(DOTS.size)

    /** Arbres epars : ils s'effacent quand la ville arrive. */
    internal var grove = emptyList<Pair<V2, Float>>()
    internal var groveKey = -1
    internal fun drawGrove(c: Canvas, s: Sim) {
        val key = s.net.version * 100 + s.state.houses.size + s.state.shops.size * 7
        if (key != groveKey) {
            groveKey = key
            val r = kotlin.random.Random(s.state.layout)
            grove = (0 until 150).map { V2(r.nextFloat() * WORLD_W, r.nextFloat() * WORLD_H) to 7f + r.nextFloat() * 8f }.filter { (p, _) ->
                !s.land.water(p, 16f) && !s.land.hill(p, 14f) && s.net.nodes.none { Cell.pos(it).dist(p) < 36f } && s.state.houses.none { it.pos.dist(p) < 34f } && s.state.shops.none { it.body.dist(p) < 66f || it.pos.dist(p) < 50f } }
        }
        val leaf = mix(ground, LINE_COLORS[4], .42f); val u = cam.scale
        for ((p, r) in grove) { val a = x(p); val b = y(p)
            // Dans l'accueil, le nom et les boutons gardent un fond uni.
            if (demo && (if (upright) b > cam.h * .53f else a < cam.w * .42f)) continue
            val z = r * u * (1f + .03f * sin(clock * 1.3f + p.x))
            fill.color = alpha(INK, .1f); c.drawCircle(a + 3f * u, b + 4f * u, z, fill); fill.color = leaf; c.drawCircle(a, b, z, fill); fill.color = mix(leaf, PAPER, .18f); c.drawCircle(a - z * .25f, b - z * .25f, z * .5f, fill) }
    }

    /** Collines : la chaussee passe dessous, entre deux voutes. */
    internal fun drawHills(c: Canvas, s: Sim) {
        if (s.land.hills.isEmpty()) return
        val body = mix(ground, LINE_COLORS[6], .5f)
        for (h in s.land.hills) {
            val m = V2(h.map { it.x }.average().toFloat(), h.map { it.y }.average().toFloat())
            c.save(); c.translate(5f * cam.scale, 7f * cam.scale); fill.color = alpha(INK, .14f); c.drawPath(trace(h, true), fill); c.restore()
            for (i in 0..2) { val k = 1f - .27f * i; fill.color = mix(body, PAPER, lerp(.16f, .06f, night) * i); c.drawPath(trace(h.map { m + (it - m) * k }, true), fill) }
        }
        for (k in s.net.dug) {
            val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val n = (b - a).unit()
            // Trace enfoui en pointilles.
            stroke.color = alpha(ink, .35f); for (t in intArrayOf(1, 3, 5)) { val q = a + (b - a) * (t / 6f); if (s.land.hill(q)) band(c, listOf(q - n * 2.5f, q + n * 2.5f), 4f) }
            val ha = s.land.hill(a); val hb = s.land.hill(b)
            if (ha == hb) continue
            val q = (0..12).map { a + (b - a) * (it / 12f) }.first { s.land.hill(it) != ha }
            stroke.strokeCap = Paint.Cap.BUTT
            stroke.color = mix(ground, ink, .75f); band(c, listOf(q - n.perp() * 20f, q + n.perp() * 20f), 12f)
            stroke.color = INK; val o = if (ha) n * 3f else n * -3f; band(c, listOf(q + o - n.perp() * 13f, q + o + n.perp() * 13f), 9f)
            stroke.strokeCap = Paint.Cap.ROUND
        }
    }

    /** Un feu par branche, du cote droit de celui qui arrive. */
    internal fun drawLights(c: Canvas, s: Sim) {
        val u = cam.scale
        for (n in s.state.lights) {
            val p = Cell.pos(n); val z = spring((clock - roundAt.getOrPut(-n) { if (clock - opened < .1f) -9f else clock }) / .4f) * u
            for (m in s.net.around(n)) {
                val d = (Cell.pos(m) - p).unit(); val q = p + d * 21f - d.perp() * 17f
                fill.color = INK; c.drawCircle(x(q), y(q), 6.4f * z, fill)
                fill.color = if (s.net.green(n, m)) 0xFF6FB08C.toInt() else 0xFFD9604C.toInt(); c.drawCircle(x(q), y(q), 4.2f * z, fill)
            }
        }
    }

    // ---------------------------------------------------------------- quartiers
    internal fun townColor(k: Int) = mix(LINE_COLORS[Sim.TOWN[k]], PAPER, .12f * night)
    internal val pinAt = HashMap<Int, Float>()
    internal val pinSeen = HashMap<Int, Int>()
    internal fun block(c: Canvas, px: Float, py: Float, h: Float, r: Float, col: Int) { fill.color = col; c.drawRoundRect(px - h, py - h, px + h, py + h, r, r, fill) }

    internal fun drawHomes(c: Canvas, s: Sim) {
        for (h in s.state.houses) drawHouse(c, h)
        drawShops(c, s)
    }
    internal val facing = HashMap<Int, Float>()
    internal fun drawHouse(c: Canvas, h: House) {
        val u = cam.scale
        run {
            val born = births.getOrPut(h.id) { if (clock - opened < .1f) -9f else clock }
            if (clock < born) return
            // La maison sursaute quand on la touche.
            var z = spring((clock - born) / .5f) * u; for (e in hits) if (e.station == h.id) z *= 1f + e.amp * bounce(clock - e.t0)
            if (z <= 0f) return
            val px = x(h.pos); val py = y(h.pos); val col = townColor(h.color)
// Vue d'en haut : quatre pans autour du faitage, eclaires du meme cote, la facade vers sa route.
            val to = sim?.net?.around(h.cell)?.firstOrNull()?.let { cam.turn(Cell.pos(it) - h.pos) }
            val goal = if (to != null) Math.toDegrees(kotlin.math.atan2(to.y, to.x).toDouble()).toFloat() else (h.id % 4) * 90f
            val was = facing[h.id] ?: goal
            // Quand la route change de cote, la maison tourne par le plus court.
            val a = was + ((goal - was + 540f).mod(360f) - 180f) * min(1f, frame * 12f); facing[h.id] = a
            fun face(vararg q: Float, n: Float) {
                path.rewind(); for (k in q.indices step 2) if (k == 0) path.moveTo(q[0] * z, q[1] * z) else path.lineTo(q[k] * z, q[k + 1] * z); path.close()
                val lit = cos(Math.toRadians((a + n + 125f).toDouble())).toFloat()
                fill.color = if (lit > 0) mix(col, PAPER, .26f * lit) else mix(col, INK, -.3f * lit); c.drawPath(path, fill)
            }
            fun slab(m: Float, color: Int) { fill.color = color; c.drawRoundRect((-12f - m) * z, (-15f - m) * z, (12f + m) * z, (15f + m) * z, (1.5f + m) * z, (1.5f + m) * z, fill) }
            c.save(); c.translate(px + 4f * z, py + 5f * z); c.rotate(a); slab(0f, alpha(INK, .2f)); c.restore()
            c.save(); c.translate(px, py); c.rotate(a)
            slab(2.2f, ground)
            face(12f, -15f, 12f, 15f, 0f, 5f, 0f, -5f, n = 0f); face(-12f, 15f, -12f, -15f, 0f, -5f, 0f, 5f, n = 180f)
            face(12f, 15f, -12f, 15f, 0f, 5f, n = 90f); face(-12f, -15f, 12f, -15f, 0f, -5f, n = -90f)
            c.restore()
        }
    }
    internal fun drawShops(c: Canvas, s: Sim) {
        val u = cam.scale
        for (b in s.state.shops) {
            val born = births.getOrPut(b.id) { if (clock - opened < .1f) -9f else clock }
            if (clock < born) continue
            var z = spring((clock - born) / .55f) * u; for (e in hits) if (e.station == b.id) z *= 1f + e.amp * bounce(clock - e.t0)
            // Parking devant l'entree, ferme par son trottoir ; dans le jeu de canaux, une darse a la hauteur de son eau.
            val roadFill = if (s.state.canal) shade(s.net.levels[b.cell] ?: -1) else roadFill
            val w = b.way.perp(); stroke.strokeCap = Paint.Cap.BUTT
            stroke.color = roadEdge; band(c, listOf(b.pos - b.way * 6f, b.pos + b.way * 30f), 51f)
            stroke.color = roadFill; band(c, listOf(b.pos - b.way * 3.5f, b.pos + b.way * 30f), 46f)
            stroke.color = alpha(roadEdge, .5f)
            for (i in -1..1) { val q = b.pos + b.way * 13f + w * (i * 12.4f); band(c, listOf(q + b.way * 2f, q + b.way * 12f), 1.4f) }
            // Relie : la route entre franchement, avec deux chevrons a la couleur du magasin. Sinon rien ne s'ouvre.
            val to = s.net.around(b.cell).firstOrNull()?.let { (Cell.pos(it) - b.pos).unit() }
            if (to != null) {
                stroke.color = roadFill; band(c, listOf(b.pos + b.way * 4f, b.pos, b.pos + to * 28f), 23f)
                stroke.color = townColor(b.color)
                for (i in 0..1) { val o = b.pos + to * (28f - i * 8f); band(c, listOf(o + to.perp() * 6.5f, o - to * 5f, o - to.perp() * 6.5f), 3f) }
            }
            stroke.strokeCap = Paint.Cap.ROUND
            val px = x(b.body); val py = y(b.body); val col = townColor(b.color)
            block(c, px + 6f * z, py + 8f * z, 32f * z, 8f * z, alpha(INK, .16f))
            block(c, px, py, 35f * z, 10f * z, ground)
            block(c, px, py, 32.5f * z, 8f * z, mix(col, INK, .25f))
            block(c, px, py - 3f * z, 28f * z, 6f * z, col)
        }
    }

    /** Demandes en attente sur le toit, et l'alerte qui fait le tour du batiment. */
    internal class PinFly(val shop: Int, val car: Int, val t0: Float, val t1: Float)
    internal val pinFlies = ArrayList<PinFly>()
    internal fun pinSpot(b: Shop, i: Int): V2 = V2(x(b.body) + (i % 4 - 1.5f) * 12.5f * cam.scale, y(b.body) + (-15f + (i / 4) * 12.5f) * cam.scale)
    internal fun drawPins(c: Canvas, s: Sim) {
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

    internal fun drawAuto(c: Canvas, s: Sim, k: Car) {
        val p = poses[k.id] ?: return
        // Sous la colline, on ne la voit plus.
        if (s.land.hill(p) && !(k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1]))) return
        val u = 1.12f * cam.scale * (if (k.stopped || k.i > 0) 1f else min(1f, .35f + k.s / 22f))
        val col = townColor(s.house(k.home)?.color ?: return)
        if (s.state.canal) { drawBarge(c, k, p, col, u); return }
        c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees((turns[k.id] ?: 0f).toDouble()).toFloat())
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
    internal val wayAt = HashMap<Int, Float>()
    internal fun deck(c: Canvas, a: V2, b: V2, k: Float, ghost: Float = 1f) {
        val e = a + (b - a) * k; val pts = listOf(a, e); val u = cam.scale; val l = a.dist(e); val d = (b - a).unit()
        // Surelevee : ombre portee loin dessous, piles, glissieres, tirets.
        c.save(); c.translate(6f * u, 15f * u); stroke.color = alpha(INK, .16f * ghost); band(c, pts, 28f); c.restore()
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = alpha(mix(LINE_COLORS[2], INK, .55f), ghost)
        var m = 60f; while (m < l - 40f) { val q = a + d * m; band(c, listOf(q - d.perp() * 19f, q + d.perp() * 19f), 7f); m += 80f }
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = alpha(mix(LINE_COLORS[2], INK, .35f), ghost); band(c, pts, 33f)
        stroke.color = alpha(LINE_COLORS[2], ghost); band(c, pts, 26f)
        // Pont-canal : l'eau coule sur le tablier.
        if (canal) { stroke.color = alpha(shade(1), ghost); band(c, pts, 20f) }
        stroke.color = alpha(PAPER, ghost); m = 26f
        if (!canal) while (m < l - 24f) { band(c, listOf(a + d * m, a + d * min(l, m + 11f)), 2.2f); m += 24f }
        // Bretelles : c'est la que les routes se raccordent, et qu'on la reprend.
        for (q in listOf(a, e)) { fill.color = alpha(mix(LINE_COLORS[2], INK, .35f), ghost); c.drawCircle(x(q), y(q), 18f * u, fill); fill.color = alpha(PAPER, ghost); c.drawCircle(x(q), y(q), 7f * u, fill) }
    }
    internal fun drawHighways(c: Canvas, s: Sim) {
        wayAt.keys.retainAll(s.state.highways.toSet())
        for (k in s.state.highways) if ((drag as? Drag.Way)?.old != k || !moved) { val (a, b) = Cell.ends(k); deck(c, Cell.pos(a), Cell.pos(b), ease(0f, .45f, clock - wayAt.getOrPut(k) { if (clock - opened < .1f) -9f else clock })) }
        (drag as? Drag.Way)?.let { d -> if (moved) deck(c, Cell.pos(d.from), wayEnd(s, finger)?.let { Cell.pos(it) } ?: finger, 1f, .75f) }
    }
    /** Bout d'autoroute sous le doigt : maison, batiment, route deja posee, sinon le carreau libre. */
    internal fun wayEnd(s: Sim, p: V2): Int? = (s.state.shops.filter { it.body.dist(p) < 46f }.map { it.cell } + s.state.houses.filter { it.pos.dist(p) < reach() }.map { it.cell }).firstOrNull()
        ?: s.net.nodes.filter { s.net.touches(it) && !s.net.open(it) }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < 28f }
        ?: Cell.of(p).takeIf { s.ramp(it) }

    // ---------------------------------------------------------------- ferry
    internal fun drawWater(c: Canvas, s: Sim) {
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
    private var fleetOf: Terrain? = null
    private var passing: Cruise? = null
    internal fun cruise(s: Sim): Cruise { if (fleetOf !== s.land) { fleetOf = s.land; passing = Cruise(s.land, s.state.layout) }; return passing!! }
    /** Bateaux de passage : une coque claire et son sillage, a peine poses sur l'eau. */
    private fun drawCruise(c: Canvas, s: Sim) {
        stroke.strokeCap = Paint.Cap.ROUND
        for (b in cruise(s).boats) {
            val (p, d, k) = cruise(s).at(b, clock); if (k <= 0f) continue
            val u = cam.scale * k; val e = cam.turn(d); val l = if (b.kind == 0) 25f else 12f; val w = if (b.kind == 0) 6f else 4.4f
            c.save(); c.translate(x(p), y(p)); c.rotate(Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat())
            for (i in 0..1) { val z = (clock * .35f + i * .5f) % 1f; stroke.color = alpha(ground, .7f * (1f - z)); stroke.strokeWidth = 1.8f * u; for (q in intArrayOf(-1, 1)) c.drawLine((-l - 2f - 18f * z) * u, q * (w * .5f + 6f * z) * u, (-l - 8f - 18f * z) * u, q * (w * .5f + 1.6f + 6f * z) * u, stroke) }
            path.rewind(); path.moveTo(-l * u, -w * .8f * u); path.lineTo(l * .4f * u, -w * u); path.quadTo(l * .85f * u, -w * .7f * u, l * u, 0f); path.quadTo(l * .85f * u, w * .7f * u, l * .4f * u, w * u); path.lineTo(-l * u, w * .8f * u); path.close()
            val hull = mix(waterNow, ink, if (b.kind == 0) .42f else .1f); fill.color = if (b.kind == 0) hull else mix(PAPER, ground, night * .5f); c.drawPath(path, fill)
            if (b.kind == 2) { path.rewind(); path.moveTo(4f * u, 0f); path.lineTo(-9f * u, -5.5f * u); path.lineTo(-8f * u, .5f * u); path.close(); fill.color = mix(LINE_COLORS[0], ground, .25f); c.drawPath(path, fill) }
            else { fill.color = mix(ground, waterNow, .2f); c.drawRect(-l * .75f * u, -w * .5f * u, -l * .4f * u, w * .5f * u, fill) }
            c.restore()
        }
    }
    internal fun drawBoat(c: Canvas, s: Sim, t: Tram) {
        val (p, d) = carAt(s, t, 0)
        val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * spring((clock - born) / .4f)
        val e = cam.turn(d); val goal = atan2(e.y, e.x); val now = turns[t.id] ?: goal
        val a = now + ((goal - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * min(1f, frame * 2.6f)
        turns[t.id] = a
        if (dragTram != t.id || !moved) hull(c, t, x(p), y(p), a, u)
    }
    private fun hull(c: Canvas, t: Tram, px: Float, py: Float, a: Float, u: Float) {
        c.save(); c.translate(px, py); c.rotate(Math.toDegrees(a.toDouble()).toFloat() + 1.6f * sin(clock * 1.7f + t.id))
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
    internal fun boatSeat(j: Int) = V2(14f - (j / 3) * 8.4f, (j % 3 - 1) * 7.4f)

    /** Pointilles, tous les pas, a partir de from. */
    internal fun dots(c: Canvas, t: Track, from: Float, step: Float, r: Float) {
        var m = ceil(from / step) * step
        while (m < t.length) { val p = t.at(m); c.drawCircle(x(p), y(p), r * cam.scale, fill); m += step }
    }

    internal val planeShape = Picto.PLANE
    internal fun planeBody(c: Canvas, px: Float, py: Float, a: Float, u: Float, color: Int) {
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
    internal fun plane(s: Sim, t: Tram): Pair<V2, V2> {
        val (p, d) = carAt(s, t, 0)
        val k = parked.getOrDefault(t.id, 1f)
        val n = s.state.fleet.filter { flies(it.line) && it.stopped && it.from == t.from }.indexOf(t).coerceAtLeast(0)
        return p + V2(-.7071f, .7071f) * ((50f + 34f * n) * k) to if (t.stopped) V2(.7071f, -.7071f) else d
    }
    /** L'avion grandit en prenant de l'altitude, et ses voyageurs le suivent en deux rangs. */
    internal fun drawPlane(c: Canvas, s: Sim, t: Tram) {
        val held = (drag as? Drag.Plane)?.id == t.id && moved
        val (p, d) = if (held) cam.world(heldX, heldY).let { q -> q to (q - s.station(t.from).pos).unit() } else plane(s, t)
        if (held) {
            // Nouvelle liaison, en pointilles, de son aeroport au doigt.
            val a = s.station(t.from).pos; fill.color = hueOf(t.line); if (a.dist(p) > 60f) dots(c, Track(listOf(a, p)), 40f, 14f, 2.6f)
        }
        val high = if (t.stopped) 0f else t.path?.let { sin(PI.toFloat() * (t.s / it.length).coerceIn(0f, 1f)) } ?: 0f
        val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * (1.15f + .75f * high) * spring((clock - born) / .4f)
        val e = cam.turn(d)
        val goal = atan2(e.y, e.x)
        val now = turns[t.id] ?: goal
        val a = now + ((goal - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * min(1f, frame * 7f)
        turns[t.id] = a
        planeBody(c, x(p), y(p), a, u, mix(hueOf(t.line), ink, .12f))
        for (j in t.riders.indices) if (walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) {
            val o = V2(-26f - (j / 2) * 10f, if (j % 2 == 0) -5f else 5f).rot(a) * u
            glyph(c, t.riders[j], x(p) + o.x, y(p) + o.y, 4f * u, ink)
        }
    }

    internal var dashes: DashPathEffect? = null
    internal var dashOf = 0f
    /** Voie selon le mode : trait plein du tram, double filet du metro, pointilles de l'avion. */
    internal fun rail(c: Canvas, line: Int, pts: List<V2>, w: Float) {
        if (line == SEA) return
        if (hauls(line)) {
            // Route : bitume borde de la teinte de la ligne, axe en tirets.
            val col = stroke.color; band(c, pts, w * 2f)
            stroke.color = mix(roadEdge, 0xFF6E7076.toInt(), .6f).let { if (Color.alpha(col) < 255) alpha(it, Color.alpha(col) / 255f) else it }; band(c, pts, w * 1.45f)
            stroke.color = alpha(PAPER, .8f); stroke.strokeWidth = 1.6f * cam.scale; trace(pts, false)
            if (dashOf != cam.scale) dashes = null
            stroke.pathEffect = dashes ?: DashPathEffect(floatArrayOf(7f * cam.scale, 8f * cam.scale), 0f).also { dashes = it; dashOf = cam.scale }
            stroke.strokeCap = Paint.Cap.BUTT; c.drawPath(path, stroke); stroke.pathEffect = null; stroke.strokeCap = Paint.Cap.ROUND; stroke.color = col
            return
        }
        if (flies(line)) { fill.color = mix(ground, stroke.color, .8f); dots(c, Track(pts), 40f, 15f, 2.3f); return }
        if (line < TRAMS) { band(c, pts, w); return }
        if (hangs(line)) {
            // Cable fin et ses pylones.
            band(c, pts, w * .32f)
            val t = Track(pts); val n = (t.length / 95f).toInt()
            for (i in 1..n) { val m = t.length * i / (n + 1); val q = t.at(m); val e = t.dir(m).perp() * 8f; band(c, listOf(q - e, q + e), w * .5f) }
            return
        }
        if (line == BULLET) {
            // Trait a tirets clairs, comme les grandes lignes sur les plans japonais.
            val col = stroke.color; band(c, pts, w * 1.25f)
            stroke.color = mix(col, PAPER, .9f).let { if (Color.alpha(col) < 255) alpha(it, Color.alpha(col) / 255f) else it }; stroke.strokeCap = Paint.Cap.BUTT
            val t = Track(pts); var m = 12f
            while (m < t.length - 8f) { val e = min(t.length, m + 15f); band(c, listOf(t.at(m), t.at((m + e) / 2), t.at(e)), w * .62f); m += 30f }
            stroke.strokeCap = Paint.Cap.ROUND; stroke.color = col
            return
        }
        val col = stroke.color
        band(c, pts, w * 1.2f)
        stroke.color = ground; band(c, pts, w * .5f)
        stroke.color = col
    }

    internal fun drawLines(c: Canvas, s: Sim) {
        val live = s.state.network.map { it.id }
        for (id in skins.keys.filter { it !in live }) { val k = skins.remove(id)!!; for (i in k.keys.indices) ghosts += Ghost(shown(k, i), LINE_COLORS[id], clock) }
        ghosts.removeAll { clock - it.t0 > .28f }
        // Un troncon retire s'amincit jusqu'a disparaitre.
        for (g in ghosts) { val x = 1f - (clock - g.t0) / .28f; stroke.color = g.color; band(c, g.pts, LINE_W * x * x) }
        // Le metro passe sous les trams.
        for (l in s.state.network.sortedBy { if (it.mode == Mode.METRO) 0 else if (hangs(it.id)) 2 else 1 }) {
            val k = skin(s, l)
            stroke.color = tint(l.id)
            for (i in k.keys.indices) if (held(l, k.keys[i])) { stroke.color = alpha(tint(l.id), .3f); rail(c, l.id, shown(k, i), LINE_W * .5f); stroke.color = tint(l.id) }
                else rail(c, l.id, shown(k, i), LINE_W * (1f + .55f * swell[l.id]))
            // Une onde parcourt le troncon neuf.
            val x = (clock - k.t0 - .08f) / .42f
            if (x in 0f..1f) for (i in k.keys.indices) if (k.fresh[i]) {
                val t = k.src[i]; val m = t.length * x; val w = 46f * sin(PI.toFloat() * x)
                if (!laid(l.id)) continue
                stroke.color = mix(LINE_COLORS[l.id], PAPER, .45f)
                band(c, (0..8).map { t.at((m + w * (it / 4f - 1f)).coerceIn(0f, t.length)) }, LINE_W * .5f)
            }
        }
    }

    internal fun seat(s: Sim, t: Tram, i: Int): V2 {
        if (hauls(t.line)) { val (p, d) = carAt(s, t, 0); return p + d * (4.6f - i * 17f) }
        val (p, d) = carAt(s, t, i / Tram.SEATS)
        val j = i % Tram.SEATS
        // Dans une motrice, les places reculent derriere le pare-brise.
        val back = if (hangs(t.line) || !t.engine(i / Tram.SEATS)) 0f else if (i < Tram.SEATS) -2.5f else 2.5f
        return p + d * (back + 6f - (j / 2) * 12f) + d.perp() * (if (j % 2 == 0) -4.6f else 4.6f)
    }

    /** Voyageurs qui montent ou descendent : ils arrivent sur leur note. */
    internal fun drawWalks(c: Canvas, s: Sim) {
        walks.removeAll { clock >= it.t1 }
        val u = cam.scale
        for (w in walks) {
            val st = s.state.stations.firstOrNull { it.id == w.station } ?: continue
            val t = s.state.fleet.firstOrNull { it.id == w.tram }
            val a = when {
                t == null -> { val b = poses[w.tram] ?: continue; V2(x(b), y(b)) }
                flies(t.line) -> plane(s, t).first.let { V2(x(it), y(it)) }
                t.line == SEA -> (poses[t.id] ?: continue).let { V2(x(it), y(it)) } + boatSeat(w.seat).rot(turns[t.id] ?: 0f) * u
                else -> seat(s, t, w.seat).let { V2(x(it), y(it)) }
            }
            val q = if (w.way < 0) (if (st.kind == Place.QUAI) cranes?.let { eye(it.stock(st, st.stock - 1)) } else null) ?: eye(st.pos) else slot(st, if (w.way == 1) w.slot else st.waiting.size - 1, max(1, st.waiting.size))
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

    internal fun drawRings(c: Canvas) {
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
    internal fun hueOf(line: Int) = mix(LINE_COLORS[line], PAPER, .2f * night)
    internal fun tint(line: Int) = hueOf(line).let { if (picked < 0 || picked == line || sim?.line(picked) == null) it else mix(ground, it, .28f) }

    internal fun drawHandles(c: Canvas, s: Sim) {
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
    internal val halos = HashMap<Int, Float>()
    internal fun drawStation(c: Canvas, st: Station) {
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

    internal fun drawCar(c: Canvas, t: Tram, k: Int, p: V2, d: V2) {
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
        val pale = t.line == BULLET || hangs(t.line)
        if (hangs(t.line) && gone) { c.restore(); return }
        if (hangs(t.line)) {
            // Cabine : son ombre loin dessous, une caisse claire a toit colore, la pince sur le cable.
            c.save(); c.rotate(-Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat()); c.translate(5f * u, 10f * u); fill.color = alpha(INK, .15f); box(13f, 13f, 5f, fill); c.restore()
            fill.color = ground; box(16f, 15f, 6f, fill)
            fill.color = tint(t.line); box(14.4f, 13.4f, 5f, fill)
            fill.color = PAPER; box(11f, 10f, 2.6f, fill)
            stroke.color = tint(t.line); stroke.strokeWidth = 3f * u; c.drawLine(-14f * u, 0f, 14f * u, 0f, stroke)
        } else if (t.line == BULLET) {
            // Shinkansen : caisse blanche cerclee, nez tres long a chaque bout.
            if (k > 0 && engine) c.scale(-1f, 1f)
            val col = tint(BULLET)
            fun hull(m: Float) { val z = m * u; path.rewind(); path.moveTo(-20.5f * u, -11f * u - z)
                if (engine) { path.lineTo(6f * u, -11f * u - z); path.cubicTo(20f * u, -10f * u - z, 32f * u + z, -4f * u, 33f * u + z, 0f); path.cubicTo(32f * u + z, 4f * u, 20f * u, 10f * u + z, 6f * u, 11f * u + z) }
                else { path.lineTo(20.5f * u, -11f * u - z); path.lineTo(20.5f * u, 11f * u + z) }
                path.lineTo(-20.5f * u, 11f * u + z); path.close() }
            fill.color = ground; hull(1.8f); c.drawPath(path, fill)
            fill.color = col; hull(0f); c.drawPath(path, fill)
            fill.color = PAPER; hull(-2.8f); c.drawPath(path, fill)
            if (engine) { fill.color = INK; path.rewind(); path.moveTo(13f * u, -5.6f * u); path.quadTo(20f * u, -4f * u, 20.5f * u, 0f); path.quadTo(20f * u, 4f * u, 13f * u, 5.6f * u); path.close(); c.drawPath(path, fill) }
        } else if (engine) {
            // Locomotive : pleine couleur, nez effile, pare-brise sombre.
            if (k > 0) c.scale(-1f, 1f)
            val dark = mix(tint(t.line), INK, .12f).let { if (gone) alpha(it, .3f) else it }
            fun nose(m: Float) { val e = m * u; path.rewind(); path.moveTo(-18.5f * u - e, -11f * u - e); path.lineTo(10f * u, -11f * u - e); path.quadTo(24f * u + e, -9f * u, 24f * u + e, 0f); path.quadTo(24f * u + e, 9f * u, 10f * u, 11f * u + e); path.lineTo(-18.5f * u - e, 11f * u + e); path.close() }
            fill.color = ground; nose(1.8f); c.drawPath(path, fill)
            fill.color = dark; nose(0f); c.drawPath(path, fill)
            if (!gone) {
                fill.color = INK; c.drawRoundRect(12.5f * u, -7.4f * u, 17f * u, 7.4f * u, 2f * u, 2f * u, fill)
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
            val r = t.riders.getOrNull(j)
            // Place libre : un point. On voit d'un coup d'oeil ce qu'une rame peut encore prendre.
            if (r == null) { sim?.let { seat(it, t, j) }?.let { q -> fill.color = if (engine && !pale) alpha(PAPER, .5f) else alpha(INK, .3f); c.drawCircle(x(q), y(q), 1.5f * u, fill) }; continue }
            if (walks.any { it.way == 1 && it.tram == t.id && it.seat == j }) continue
            val q = sim?.let { seat(it, t, j) } ?: break
            glyph(c, r, x(q), y(q), 4.5f * u, if (engine && !pale) -1 else INK)
        }
    }

    internal fun shape(k: Place, px: Float, py: Float, r: Float) {
        path.rewind()
        Glyphs.of(k).forEachIndexed { i, v -> if (i == 0) path.moveTo(px + v.x * r, py + v.y * r) else path.lineTo(px + v.x * r, py + v.y * r) }
        path.close()
    }
    internal fun glyph(c: Canvas, k: Place, px: Float, py: Float, r: Float, color: Int) {
        shape(k, px, py, r)
        fill.color = color
        c.drawPath(path, fill)
    }

    /** Place i d'une file de n voyageurs : a droite de la station, dessous quand le telephone est debout. */
    internal fun slot(st: Station, i: Int, n: Int): V2 {
        if (st.kind == Place.QUAI) cranes?.let { return eye(it.yard(st, i)) }
        val u = cam.scale
        val cols = if (n > 8) 6 else 4
        val gap = 19.5f * u
        val far = if (st.hub) 42f else 31f
        val left = x(st.pos) + if (cam.upright) -min(n, cols) * gap / 2 else far * u
        val up = y(st.pos) + if (cam.upright) far * u else -21f * u
        return V2(left + (i % cols + .5f) * gap, up + (i / cols + .5f) * gap)
    }

    internal fun drawQueue(c: Canvas, st: Station) {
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
    internal fun follow(arm: Int, key: Any, target: List<V2>, first: List<V2>? = null): List<V2> {
        val goal = resample(if (target.size < 2) listOf(target[0], target[0] + V2(.5f, 0f)) else target)
        val old = if (liveKey[arm] == key) live[arm] else first?.let { resample(it) }
        val k = min(1f, frame * 20f)
        val now = if (old == null) goal else List(goal.size) { val w = it / (goal.size - 1f); val e = k + (1 - k) * w * w * w; V2(lerp(old[it].x, goal[it].x, e), lerp(old[it].y, goal[it].y, e)) }
        live[arm] = now; liveKey[arm] = key
        return now
    }
    /** Barre de terminus au bout d'un trait. */
    internal fun bar(c: Canvas, p: List<V2>) {
        val t = Track(p)
        if (t.length < 26f) return
        val n = (p.last() - t.at(t.length - 6f)).unit().perp() * 12f
        band(c, listOf(p.last() + n, p.last() - n), LINE_W)
    }

    /** Pendant le trace, ce qui est a portee : les autres stations se voilent. */
    internal fun range(c: Canvas, s: Sim, line: Int, from: Int) {
        if (line != BULLET && !hangs(line)) return
        val at = s.station(from).pos
        stroke.color = alpha(LINE_COLORS[line], .45f); stroke.strokeWidth = 2.5f * cam.scale
        c.drawCircle(x(at), y(at), (if (line == BULLET) Sim.BULLET_MIN else Sim.CABLE_MAX) * cam.scale, stroke)
        for (st in s.state.stations) if (st.id != from && s.fits(line, from, st.id)) c.drawCircle(x(st.pos), y(st.pos), (36f + 3f * conductor.beat()) * cam.scale, stroke)
    }

    internal fun drawDrag(c: Canvas, s: Sim) {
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
                val next = s.nextLine(picked) ?: return
                range(c, s, next, g.from)
                val col = LINE_COLORS[next]
                stroke.color = col
                sketched = listOf(follow(0, g.from, s.sketch(g.from, null, true, f, next)))
                rail(c, s.nextLine(picked) ?: 0, sketched[0], LINE_W); bar(c, sketched[0])
            }
            is Drag.End -> s.line(g.line)?.takeIf { !it.loop }?.let { l ->
                stroke.color = LINE_COLORS[l.id]
                val a = if (g.end) l.stops.last() else l.stops.first()
                if (l.stops.size < Sim.BULLET_STOPS) range(c, s, l.id, a)
                stroke.color = LINE_COLORS[l.id]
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
                sketched = listOf(follow(0, g.a, s.sketch(g.a, null, true, f, l.id), one), follow(1, g.b, s.sketch(g.b, null, true, f, l.id), two))
                pulled = g.a to g.b
                rail(c, l.id, sketched[0] + sketched[1].reversed(), LINE_W)
            }
            else -> Unit
        }
        sketchOf = g
    }

    /** Le geste s'arrete : ce qui n'est pas pose retourne d'ou il vient. */
    internal fun release(s: Sim) {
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
    internal fun drawHeld(c: Canvas, s: Sim) {
        val t = (drag as? Drag.Car)?.let { g -> s.state.fleet.firstOrNull { it.id == g.id } } ?: return
        if (!moved) return
        val u = cam.scale * heldK
        if (t.line == SEA) { hull(c, t, heldX, heldY, turns[t.id] ?: 0f, u); return }
        val col = aim(s)?.id ?: t.line
        c.save(); c.translate(heldX, heldY); c.rotate(Math.toDegrees(heldA.toDouble()).toFloat())
        fill.color = ground; c.drawRoundRect(-21f * u, -13f * u, 21f * u, 13f * u, 6f * u, 6f * u, fill)
        fill.color = mix(LINE_COLORS[col], INK, .14f); c.drawRoundRect(-18.5f * u, -10.5f * u, 18.5f * u, 10.5f * u, 4.5f * u, 4.5f * u, fill)
        c.restore()
        val co = cos(heldA); val si = sin(heldA)
        for (j in 0 until min(Tram.SEATS, t.riders.size)) {
            val a = (6f - (j / 2) * 12f) * u; val b = (if (j % 2 == 0) -4.6f else 4.6f) * u
            glyph(c, t.riders[j], heldX + a * co - b * si, heldY + a * si + b * co, 4.4f * u, -1)
        }
    }

    // ================================================================ tableau de bord
    internal class Item(val kind: Gift?, val line: Int, val x: Float, val y: Float)
    internal var items = emptyList<Item>()
    /** Couleur choisie dans la legende, -1 si aucune. */
    internal var picked = -1
    internal val side get() = 30 * dp

    internal fun drawHud(c: Canvas, s: Sim) {
        val g = s.state
        // Voyageurs transportes et heure de la journee.
        text.textAlign = Paint.Align.LEFT
        // Le compteur avance quand le voyageur touche la station, sur sa note.
        if (clock >= scored) shownScore = g.delivered
        text.typeface = heavy
        text.color = ink; text.textSize = 36 * dp * (1f + .1f * bounce(clock - scored) + .4f * bounce(clock - party))
        // Un grand nombre se resserre plutot que de passer sous les boutons.
        (button(0) - 25 * dp - side - 50 * dp).let { room -> val w = text.measureText(shownScore.toString()); if (w > room) text.textSize *= room / w }
        c.drawText(shownScore.toString(), side + 50 * dp, 53 * dp, text)
        val r = 15 * dp * (1f + .22f * bounce(clock - dusk)); val cx = side + 18 * dp; val cy = 40 * dp
        stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .2f)
        c.drawCircle(cx, cy, r, stroke)
        stroke.color = ink
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360 * s.dayPart, false, stroke)
        // Le numero du jour, dans son cadran.
        text.textAlign = Paint.Align.CENTER; text.textSize = 14 * dp
        c.drawText("${g.day + 1}", cx, cy + 5 * dp, text)

        // Chemin vers le prochain avion : la barre se remplit avec les voyageurs.
        val gap = if (g.airports == 0) Sim.AIRPORT_AT else Sim.PLANE_EVERY
        val far = (1f - (g.nextPlane - shownScore) / gap.toFloat()).coerceIn(0f, 1f)
        if (!g.road && !g.port && g.planes < FLIGHTS.size && !g.free) {
            val x0 = side + 46 * dp; val y1 = 66 * dp; val w = 46 * dp
            stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .15f); c.drawLine(x0, y1, x0 + w, y1, stroke)
            if (far > 0f) { stroke.color = ink; c.drawLine(x0, y1, x0 + w * far, y1, stroke) }
            planeBody(c, x0 + w + 14 * dp, y1, -PI.toFloat() / 4, dp * .42f * (1f + .3f * bounce(clock - scored)), mix(ground, ink, .35f + .65f * far))
        }

        // Trois etoiles a gagner ; la prochaine se remplit.
        if (!g.free) goals(g.game, g.city).forEachIndexed { i, goal ->
            val (px, py) = starAt(i); val was = if (i == 0) 0 else goals(g.game, g.city)[i - 1]; val flying = rank == i + 1 && clock - medal < 2.2f
            val k = if (flying) 0f else ((shownScore - was) / (goal - was).toFloat()).coerceIn(0f, 1f); val r = 17 * dp * (1f + if (rank == i + 1) .5f * bounce(clock - medal - 2.2f) else 0f)
            Picto.draw(c, Sign.STAR, px, py, r, alpha(ink, .17f))
            if (k > 0f) { c.save(); c.clipRect(px - r, py + r * .42f - r * .84f * k, px + r, py + r); Picto.draw(c, Sign.STAR, px, py, r, if (k >= 1f) LINE_COLORS[2] else ink); c.restore() }
        }

        // Temps et menu.
        for (i in 0..4) {
            val bx = button(i)
            val z = 1f - .16f * bounce(clock - tapAt[i])
            c.save(); c.scale(z, z, bx, 40 * dp)
            val on = i < 3 && speed == i
            if (i < 3) lit[i] += ((if (on) 1f else 0f) - lit[i]) * min(1f, frame * 14f)
            val a = if (i < 3) lit[i] else if (i == SOLID) ease(0f, .6f, depth) else 0f
            fill.color = ink; c.drawCircle(bx, 40 * dp, 19 * dp, fill)
            if (a > .01f) { fill.color = LINE_COLORS[0]; c.drawCircle(bx, 40 * dp, 19 * dp * a, fill) }
            fill.color = mix(ground, PAPER, a)
            val y0 = 40 * dp; val q = 6 * dp
            fun tri(ox: Float) { path.rewind(); path.moveTo(ox - q * .7f, y0 - q); path.lineTo(ox + q * .9f, y0); path.lineTo(ox - q * .7f, y0 + q); path.close(); c.drawPath(path, fill) }
            when (i) {
                0 -> { c.drawRect(bx - q * .9f, y0 - q, bx - q * .25f, y0 + q, fill); c.drawRect(bx + q * .25f, y0 - q, bx + q * .9f, y0 + q, fill) }
                1 -> tri(bx)
                2 -> { tri(bx - q * .7f); tri(bx + q * .7f) }
                SOLID -> {
                    text.typeface = heavy; text.textAlign = Paint.Align.CENTER; text.textSize = 15 * dp; text.color = fill.color; c.drawText("3D", bx, y0 + 5.4f * dp, text)
                    // La maquette se construit : un arc tourne autour du bouton.
                    if (solid && depth <= 0f) { stroke.color = LINE_COLORS[0]; stroke.strokeWidth = 3 * dp; c.drawArc(bx - 17.5f * dp, y0 - 17.5f * dp, bx + 17.5f * dp, y0 + 17.5f * dp, clock * 300f % 360f, 100f, false, stroke) }
                }
                else -> for (k in -1..1) c.drawRect(bx - q, y0 + k * q * .8f - dp, bx + q, y0 + k * q * .8f + dp, fill)
            }
            c.restore()
        }

        // Boussole : elle n'apparait que si la vue a tourne ; la toucher remet le nord en haut.
        needle += ((if (depth > .9f && (abs(yaw) > .03f || abs(pitch - Camera.TILT) > .06f)) 1f else 0f) - needle) * min(1f, frame * 9f)
        if (needle > .02f) {
            val bx = button(4); val by = NORTH * dp; val u = dp * needle
            fill.color = ink; c.drawCircle(bx, by, 19 * u, fill)
            c.save(); c.translate(bx, by); c.rotate(-Math.toDegrees(cam.yaw.toDouble()).toFloat())
            for (e in intArrayOf(-1, 1)) { path.rewind(); path.moveTo(0f, e * 12 * u); path.lineTo(4.6f * u, 0f); path.lineTo(-4.6f * u, 0f); path.close(); fill.color = if (e < 0) LINE_COLORS[0] else ground; c.drawPath(path, fill) }
            c.restore()
        }

        // Legende : une rangee de pastilles, les lignes puis la reserve.
        // Les moyens de transport n'apparaissent qu'une fois recus.
        val rails = if (g.road) emptyList() else s.palette()
        val works = if (g.canal) listOfNotNull(Gift.ECLUSE, Gift.TUNNEL.takeIf { s.land.hills.isNotEmpty() }) else if (g.road) listOfNotNull(Gift.PONT, Gift.TUNNEL.takeIf { s.land.hills.isNotEmpty() })
            else if (g.port) listOfNotNull(Gift.PONT.takeIf { s.land.rivers.isNotEmpty() }, Gift.POLE.takeIf { g.hubs > 0 }, Gift.GRUE.takeIf { g.cranes > 0 })
            else listOfNotNull(Gift.PONT, Gift.POLE.takeIf { g.hubs > 0 }, Gift.TERMINAL.takeIf { g.airports > 0 })
        val rolling = if (g.road) listOfNotNull(Gift.ROUTE, Gift.AUTOROUTE.takeIf { g.highwayStock > 0 }, Gift.ROND.takeIf { g.roundStock > 0 }, Gift.FEU.takeIf { g.lightStock > 0 })
            else listOfNotNull(Gift.TRAM, Gift.WAGON.takeIf { g.wagons > 0 }, Gift.FERRY.takeIf { g.ports > 0 }, Gift.AVION.takeIf { g.airports > 0 })
        twoRows = upright && works.size + rolling.size > 5
        val list = rails.map { null to it } + (rolling + works).map { it to 0 }
        val n0 = rails.size
        val y0 = height - (if (g.road && upright) 0 else 32) * dp
        val fit = min(1f, (width - 20 * dp) / if (upright) max(n0 * 42 * dp, (if (twoRows) max(works.size, rolling.size) else list.size - n0) * 62 * dp) else (n0 * 42 + (list.size - n0) * 60 + 20) * dp)
        // Beaucoup de lignes : les pastilles se resserrent sans se toucher.
        val slim = min(1f, fit * 1.18f)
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
                val z = slim * dp * lerp(0f, 14.5f, o) * (1f + .2f * bounce(clock - lineTap[it.line])) * (1f - .18f * h0)
                fill.color = mix(disc, col, o); c.drawCircle(it.x, it.y, z, fill)
                // Metro : double filet, comme sa voie.
                if (it.line in TRAMS until AIR) { stroke.color = ground; stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, z * .62f, stroke) }
                if (used[it.line] < .98f) { fill.color = ground; c.drawCircle(it.x, it.y, z * .733f * o * (1f - used[it.line]), fill) }
                if (it.line >= BULLET) Picto.draw(c, if (it.line == BULLET) Sign.BULLET else if (hauls(it.line)) Sign.TRUCK else Sign.CABLE, it.x, it.y, z * 1.24f, mix(mix(ground, col, o), PAPER, used[it.line]))
                chosen[it.line] += ((if (picked == it.line) 1f else 0f) - chosen[it.line]) * min(1f, frame * 16f)
                val q = chosen[it.line]
                if (q > .02f) { stroke.color = alpha(ink, q); stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, lerp(11f, 17.5f, q) * dp * slim, stroke) }
                val h = holdPart(it.line)
                if (h > .2f) {
                    stroke.color = ink; stroke.strokeWidth = 3 * dp
                    c.drawArc(it.x - 18 * dp, it.y - 18 * dp, it.x + 18 * dp, it.y + 18 * dp, -90f, 360 * h, false, stroke)
                    // Maintenir supprime la ligne : la croix le dit avant que le tour soit fini.
                    Picto.draw(c, Sign.CLOSE, it.x, it.y, 20 * dp * min(1f, (h - .2f) * 5f), INK)
                }
            } else {
                val n = when (it.kind) { Gift.TRAM -> s.tramsFree(); Gift.WAGON -> s.wagonsFree(); Gift.POLE -> s.hubsFree(); Gift.TERMINAL -> s.airFree(); Gift.AVION -> s.planesFree(); Gift.GRUE -> s.cranesFree(); Gift.TUNNEL -> s.tunnelsFree(); Gift.ECLUSE -> s.locksFree(); Gift.FEU -> s.lightsFree(); Gift.ROUTE -> s.roadsFree(); Gift.FERRY -> s.portsFree(); Gift.AUTOROUTE -> s.highwaysFree(); Gift.ROND -> s.roundsFree(); else -> s.bridgesFree() }
                val b = it.kind.ordinal
                if (stock[b] != n) { if (stock[b] >= 0) stockAt[b] = clock; stock[b] = n }
                val z = 1f + .16f * bounce(clock - gifted) + .14f * bounce(clock - stockAt[b])
                val on = it.kind == Gift.ROUTE && tool in 1..2 || it.kind == Gift.AUTOROUTE && tool == 3
                if (on) { fill.color = if (tool != 2) LINE_COLORS[1] else ALERT; c.drawCircle(it.x - 5 * dp, it.y, 21 * dp * z, fill) }
                Picto.draw(c, if (on && tool == 2) Sign.CLOSE else signOf(it.kind), it.x - 5 * dp, it.y, (if (on) 26 else 30) * dp * z, if (on) PAPER else if (n > 0) ink else mix(ground, ink, .25f))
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
            Picto.draw(c, signOf(k), px, py, r * 1.1f, alpha(ground, a))
            stroke.color = alpha(ALERT, a); stroke.strokeWidth = 3.5f * dp
            c.drawLine(px - r * .7f, py + r * .7f, px + r * .7f, py - r * .7f, stroke)
        }
    }

    /** Confettis : les formes des stations, aux couleurs des lignes. */
    internal class Bit(val kind: Place, val color: Int, val x: Float, val y: Float, val vx: Float, val vy: Float, val size: Float, val t0: Float)
    internal val bits = ArrayList<Bit>()
    internal var party = -9f
    internal var medal = -9f
    internal var rank = 0
    /** Etoile gagnee : elle surgit au milieu de l'ecran, tourne, puis file se ranger sous le compteur. */
    internal fun drawMedal(c: Canvas) {
        val t = clock - medal; if (t !in 0f..2.4f) return
        val go = ease(1.5f, 2.2f, t); val a = V2(width / 2f, height * .3f); val (bx, by) = starAt(rank - 1)
        val p = a + (V2(bx, by) - a) * go; val r = lerp(150 * dp * spring(t / .5f), 15 * dp, go)
        val halo = ((t - .1f) / .7f).coerceIn(0f, 1f)
        if (halo < 1f) { stroke.color = alpha(LINE_COLORS[2], 1f - halo); stroke.strokeWidth = 10 * dp * (1f - halo); c.drawCircle(a.x, a.y, (60 + 120 * halo) * dp, stroke) }
        c.save(); c.translate(p.x, p.y); c.rotate(-40f * (1f - ease(0f, .6f, t)) + 360f * go)
        Picto.draw(c, Sign.STAR, 0f, 0f, r * 1.18f, ground); Picto.draw(c, Sign.STAR, 0f, 0f, r, LINE_COLORS[2]); c.restore()
    }
    internal fun starAt(i: Int) = side + (57 + 19 * i) * dp to (if (sim!!.state.let { !it.road && !it.port && it.planes < FLIGHTS.size }) 86 else 69) * dp
    internal fun burst(x: Float, y: Float, n: Int) {
        val r = kotlin.random.Random
        repeat(n) { val a = r.nextFloat() * 6.28f; val v = (90 + r.nextFloat() * 330) * dp; bits += Bit(Place.entries.random(), LINE_COLORS[r.nextInt(TRAMS)], x, y, cos(a) * v, sin(a) * v - 170 * dp, (4 + r.nextFloat() * 5) * dp, clock) }
    }
    internal fun drawBits(c: Canvas) {
        drawMedal(c)
        bits.removeAll { clock - it.t0 > 1.7f }
        for (b in bits) {
            val t = clock - b.t0; val k = (1f - exp(-t * 2.2f)) / 2.2f
            c.save(); c.translate(b.x + b.vx * k, b.y + b.vy * k + 260 * dp * t * t); c.rotate(b.vx * k * .8f)
            glyph(c, b.kind, 0f, 0f, b.size * (1f - ease(1.1f, 1.7f, t)), b.color)
            c.restore()
        }
    }

    /** Geste montre par une main fantome : d'un point a un autre, ou sur place (to nul) pour un toucher. */
    internal class Hint(val from: V2, val to: V2?, val kind: Gift? = null)
    internal fun drawHint(c: Canvas, s: Sim) {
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
        else Picto.draw(c, signOf(h.kind), p.x, p.y - 34 * dp, 34 * dp, alpha(ink, .75f * a))
        fill.color = alpha(ink, .4f * a); c.drawCircle(p.x, p.y, dp * (19f - 6f * ease(.04f, .16f, f)), fill)
    }

    internal fun button(i: Int) = width - side - (4 - i) * 43 * dp - 19 * dp

    internal fun icon(c: Canvas, k: Gift, px: Float, py: Float, color: Int, z: Float = 1f) {
        val u = dp * z
        fill.color = color; stroke.color = color; stroke.strokeWidth = 2.4f * u
        when (k) {
            // Vus d'en haut, comme sur la voie : nez effile d'un cote, caisse a attelages de l'autre.
            Gift.TRAM -> { path.rewind(); path.moveTo(px - 12 * u, py - 6.5f * u); path.lineTo(px + 5 * u, py - 6.5f * u); path.quadTo(px + 14 * u, py - 5 * u, px + 14 * u, py); path.quadTo(px + 14 * u, py + 5 * u, px + 5 * u, py + 6.5f * u); path.lineTo(px - 12 * u, py + 6.5f * u); path.close(); c.drawPath(path, fill)
                fill.color = INK; c.drawRoundRect(px + 6.5f * u, py - 4.2f * u, px + 9.2f * u, py + 4.2f * u, u, u, fill) }
            Gift.WAGON -> { c.drawRoundRect(px - 10 * u, py - 6 * u, px + 10 * u, py + 6 * u, 1.5f * u, 1.5f * u, stroke); c.drawLine(px - 14 * u, py, px - 10 * u, py, stroke); c.drawLine(px + 10 * u, py, px + 14 * u, py, stroke) }
            Gift.POLE -> if (sim?.state?.port == true) Picto.draw(c, Sign.DEPOT, px, py, 26 * u, color) else { c.drawCircle(px, py, 10f * u, stroke); c.drawCircle(px, py, 5.5f * u, fill) }
            Gift.PONT -> { c.drawLine(px - 11 * u, py - 5 * u, px + 11 * u, py - 5 * u, stroke); c.drawArc(px - 7 * u, py - 3 * u, px + 7 * u, py + 13 * u, 180f, 180f, false, stroke) }
            Gift.LIGNE -> c.drawCircle(px, py, 9 * u, stroke)
            Gift.ROUTE, Gift.FERRY, Gift.AUTOROUTE, Gift.ROND, Gift.FEU, Gift.TUNNEL, Gift.TERMINAL, Gift.SHINKANSEN, Gift.CABLE, Gift.CAMION, Gift.GRUE, Gift.CARGO, Gift.ECLUSE -> Picto.draw(c, signOf(k), px, py, 26 * u, color)
            Gift.METRO -> { c.drawCircle(px, py, 10 * u, stroke); c.drawCircle(px, py, 5 * u, stroke) }
            Gift.AVION -> planeBody(c, px, py, -PI.toFloat() / 4, .62f * u, color)
        }
    }

    internal fun eye(p: V2) = V2(x(p), y(p))
    internal fun Item.eye() = V2(this.x, this.y)
    internal fun hint(s: Sim): Hint? {
        val g = s.state
        if (g.phase == Phase.PLAY && g.road) return roadHint(s)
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
    internal fun modeHint(s: Sim): Hint? {
        val g = s.state
        fun done(bit: Int) = store.tips and bit != 0
        fun mark(bit: Int) { store.tips = store.tips or bit }
        if (!done(4) && g.network.any { it.mode == Mode.METRO }) mark(4)
        if (!done(8) && g.network.any { it.mode == Mode.AVION }) mark(8)
        if (!done(16) && g.network.count { it.mode == Mode.AVION } > 1) mark(16)
        if (!done(2048) && g.network.any { it.mode == Mode.CABLE }) mark(2048)
        if (!done(4096) && g.network.any { it.mode == Mode.SHINKANSEN }) mark(4096)
        val full = g.stations.sortedByDescending { it.waiting.size }
        if (!done(32) && g.stations.count { it.port } >= 2) mark(32)
        if (!done(256) && g.fleet.any { it.line < TRAMS && it.wagons > it.base }) mark(256)
        return when {
            !done(256) && s.wagonsFree() > 0 && g.day < 3 && g.delivered >= 6 -> g.fleet.firstOrNull { it.line < TRAMS && it.stopped }?.let { v -> chip(Gift.WAGON)?.let { Hint(it.eye(), eye(s.car(v, 0).first), Gift.WAGON) } }
            !done(32) && s.portsFree() > 0 -> chip(Gift.FERRY)?.let { k -> s.shores().firstOrNull()?.let { (a, b) -> Hint(k.eye(), eye((if (a.port) b else a).pos), Gift.FERRY) } }
            !done(4) && s.metroFree() != null -> if ((s.nextLine(picked) ?: 0) in TRAMS until AIR) Hint(eye(full[0].pos), eye(full[1].pos)) else items.firstOrNull { it.kind == null && it.line == s.metroFree() }?.let { Hint(it.eye(), null) }
            // Telepherique, shinkansen : toucher la pastille, puis relier deux stations a la bonne distance.
            !done(2048) && s.owned(BULLET + 1) && s.line(BULLET + 1) == null -> special(s, BULLET + 1, full)
            !done(4096) && s.owned(BULLET) && s.line(BULLET) == null -> special(s, BULLET, full)
            !done(8) && s.airFree() > 0 -> chip(Gift.TERMINAL)?.let { c ->
                val a = g.stations.firstOrNull { it.air }
                val to = if (a == null) full[0] else g.stations.maxBy { it.pos.dist(a.pos) }.takeIf { it.pos.dist(a.pos) >= Sim.AIR_GAP }
                to?.let { Hint(c.eye(), eye(it.pos), Gift.TERMINAL) }
            }
            // Avion en reserve : sur un aeroport. Puis, des le troisieme aeroport, le tirer vers une autre destination.
            !done(16) && s.planesFree() > 0 && g.stations.count { it.air } > 1 -> chip(Gift.AVION)?.let { c -> Hint(c.eye(), eye(g.stations.filter { it.air }.maxBy { it.waiting.size }.pos), Gift.AVION) }
            !done(512) && g.stations.count { it.air } > 2 -> g.fleet.firstOrNull { flies(it.line) && it.stopped }?.let { t -> g.stations.firstOrNull { it.air && it.id !in s.line(t.line)!!.stops }?.let { Hint(eye(plane(s, t).first), eye(it.pos), Gift.AVION) } }
            else -> null
        }
    }

    internal fun special(s: Sim, line: Int, full: List<Station>): Hint? {
        val (a, b) = full.firstNotNullOfOrNull { a -> full.firstOrNull { it !== a && it.kind != a.kind && s.fits(line, a.id, it.id) }?.let { a to it } } ?: return null
        return if (s.nextLine(picked) == line) Hint(eye(a.pos), eye(b.pos)) else items.firstOrNull { it.kind == null && it.line == line }?.let { Hint(it.eye(), null) }
    }

    internal fun roadHint(s: Sim): Hint? {
        val g = s.state
        fun done(bit: Int) = store.tips and bit != 0
        fun mark(bit: Int) { if (!done(bit)) store.tips = store.tips or bit }
        if (g.highways.isNotEmpty()) mark(64)
        if (g.rounds.isNotEmpty()) mark(128)
        if (g.lights.isNotEmpty()) mark(1024)
        val knot = s.net.nodes.firstOrNull { s.net.crossing(it) }
        return when {
            // Une maison sans route : la tirer jusqu'au batiment de sa couleur.
            s.roadsFree() > 3 && g.houses.isNotEmpty() && g.houses.none { s.net.touches(it.cell) } -> g.houses[0].let { h -> g.shops.firstOrNull { it.color == h.color }?.let { Hint(eye(h.pos), eye(it.pos)) } }
            !done(64) && s.highwaysFree() > 0 -> if (tool != 3) chip(Gift.AUTOROUTE)?.let { Hint(it.eye(), null) }
                else g.shops.firstOrNull()?.let { b -> g.houses.maxByOrNull { it.pos.dist(b.pos) }?.let { Hint(eye(it.pos), eye(b.pos)) } }
            !done(128) && s.roundsFree() > 0 && knot != null -> chip(Gift.ROND)?.let { Hint(it.eye(), eye(Cell.pos(knot)), Gift.ROND) }
            !done(1024) && s.lightsFree() > 0 && knot != null -> chip(Gift.FEU)?.let { Hint(it.eye(), eye(Cell.pos(knot)), Gift.FEU) }
            else -> null
        }
    }

    // ================================================================ gestes
    internal sealed interface Drag {
        class New(val from: Int) : Drag
        class End(val line: Int, val end: Boolean) : Drag
        class Seg(val line: Int, val a: Int, val b: Int) : Drag
        class Item(val kind: Gift) : Drag
        class Car(val id: Int) : Drag
        class Plane(val id: Int) : Drag
        class Wagon(val id: Int, val loco: Boolean = false) : Drag
        /** Autoroute tendue depuis ce carreau. */
        class Way(val from: Int, /** Autoroute reprise par un bout, sinon -1. */ val old: Int = -1) : Drag
        /** Route en cours : carreaux deja parcourus par ce trait. */
        class Road(val way: MutableList<Int>, var p: V2) : Drag { /** Troncons poses par ce trait, et non deja la. */ val own = ArrayList<Boolean>() }
        data object Dig : Drag
        data object Tool : Drag
        /** Toucher simple : aucune ligne libre a tracer. */
        class Tap(val from: Int) : Drag
        class Hold(val line: Int, val t0: Float) : Drag
        data object Pan : Drag
        data object Erase : Drag
        data object Hud : Drag
    }
    internal var drag: Drag? = null
    internal val dragTram get() = (drag as? Drag.Car)?.id ?: -1
    internal var finger = V2(0f, 0f)
    internal var touchX = 0f
    internal var touchY = 0f
    internal var over = -1
    internal var hover = -1
    internal var pen = false

    internal fun near(s: Sim, p: V2, r: Float) = s.state.stations.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < r }
    /** Le S Pen est precis : zone de contact plus fine que pour le doigt. */
    internal fun reach() = max(if (pen) 24f else 30f, (if (pen) 13f else 25f) * dp / cam.scale)

    internal fun holdPart(line: Int): Float = (drag as? Drag.Hold)?.takeIf { it.line == line && sim?.line(line) != null }?.let { ((clock - it.t0) / .8f).coerceIn(0f, 1f) } ?: 0f
    internal fun checkHold() {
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
        if (demo) return false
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
            MotionEvent.ACTION_UP -> { if (gesture == null) up(s, e.x, e.y); gesture?.let(::settleNorth); gesture = null }
            MotionEvent.ACTION_CANCEL -> { giveBack(); cancel(); gesture = null }
        }
        return true
    }

    internal fun cancel() { sim?.let(::release); drag = null; over = -1; hover = -1 }

    /** Geste interrompu : l'objet tenu rentre seul. */
    internal fun giveBack() {
        when (val g = drag) {
            is Drag.Item -> flies += Fly(g.kind, heldX, heldY, ink, clock)
            is Drag.Car -> if (moved) sim?.state?.fleet?.firstOrNull { it.id == g.id }?.let { land(it.id) }
            is Drag.Plane -> if (moved) land(g.id)
            else -> Unit
        }
    }

    internal fun down(s: Sim, px: Float, py: Float, erase: Boolean) {
        downX = px; downY = py; moved = false; velX = 0f; velY = 0f
        touchX = px; touchY = py; over = -1; hover = -1
        val p = cam.world(px, py); finger = p
        if (needle > .5f && hypot(px - button(4), py - NORTH * dp) < 23 * dp) { homing = true; s.events += Event.Tap(1); buzz(HapticFeedbackConstants.CLOCK_TICK); drag = Drag.Hud; return }
        for (i in 0..4) if (hypot(px - button(i), py - 40 * dp) < 21.5f * dp) {
            if (i == SOLID) { solid(!solid); store.solid = solid; tapAt[i] = clock; s.events += Event.Tap(if (solid) 4 else 1); buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return }
            if (i < 3) speed = i else onMenu()
            tapAt[i] = clock; s.events += Event.Tap(i)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            drag = Drag.Hud
            return
        }
        items.firstOrNull { abs(px - it.x) < 22 * dp && abs(py - it.y) < 26 * dp }?.let {
            drag = when {
                it.kind == null && !s.owned(it.line) -> Drag.Hud
                it.kind == null -> { tool = rest(s); Drag.Hold(it.line, clock) }
                it.kind == Gift.ROUTE -> Drag.Tool
                it.kind == Gift.AUTOROUTE -> { tool = if (tool == 3) 1 else 3; s.events += Event.Tap(tool); buzz(HapticFeedbackConstants.CLOCK_TICK); Drag.Hud }
                it.kind == Gift.FERRY && s.portsFree() > 0 || it.kind == Gift.ROND && s.roundsFree() > 0 || it.kind == Gift.FEU && s.lightsFree() > 0 || it.kind == Gift.TERMINAL && s.airFree() > 0 -> Drag.Item(it.kind!!)
                it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON && s.wagonsFree() > 0 || it.kind == Gift.POLE && s.hubsFree() > 0 || it.kind == Gift.GRUE && s.cranesFree() > 0 || it.kind == Gift.AVION && s.planesFree() > 0 -> Drag.Item(it.kind)
                else -> Drag.Hud
            }
            when (drag) {
                is Drag.Hold -> { lineTap[it.line] = clock; s.events += Event.Tap(it.line) }
                is Drag.Item -> { heldX = it.x; heldY = it.y; heldK = 1f; heldA = 0f; s.events += Event.Grab(WORLD_W / 2) }
                is Drag.Tool -> { tool = if (tool == 1) 2 else 1; stockAt[Gift.ROUTE.ordinal] = clock; s.events += Event.Tap(tool); buzz(HapticFeedbackConstants.CLOCK_TICK) }
                else -> Unit
            }
            return
        }
        if (erase && tool > 0) { drag = Drag.Dig; move(s, px, py); return }
        if (erase) { drag = Drag.Erase; move(s, px, py); return }
        if (store.penOnly && !pen) { drag = Drag.Pan; return }
        if (tool == 2) { drag = Drag.Dig; move(s, px, py); return }
        if (tool == 1) { drag = Drag.Road(mutableListOf(rootAt(s, p)?.let { c -> if (s.state.shops.any { it.cell == c }) s.door(c) ?: c else c } ?: Cell.of(near(s, p, reach())?.pos ?: p)), p); s.events += Event.Grab(p.x); return }
        if (tool == 3) {
            // Un bout d'autoroute deja posee se reprend ; ailleurs, une neuve part d'ici.
            val old = s.state.highways.firstOrNull { k -> Cell.ends(k).toList().any { Cell.pos(it).dist(p) < 30f } }
            if (old != null) { val (a, b) = Cell.ends(old); drag = Drag.Way(if (Cell.pos(a).dist(p) < Cell.pos(b).dist(p)) b else a, old) }
            else if (s.highwaysFree() <= 0) { deny(Gift.AUTOROUTE); drag = Drag.Hud; return }
            else drag = wayEnd(s, p)?.let { Drag.Way(it) } ?: Drag.Pan
            s.events += Event.Grab(p.x); return
        }
        val r = reach()
        var bestEnd: Drag.End? = null
        var bestD = r * .8f
        for (l in s.state.network) for (end in listOf(true, false)) s.handle(l, end)?.let { if (it.dist(p) < bestD) { bestD = it.dist(p); bestEnd = Drag.End(l.id, end) } }
        val st = near(s, p, r)
        // Un avion gare sur la poignee d'une ligne : le plus proche du doigt l'emporte.
        val jet = s.state.fleet.filter { flies(it.line) }.minOfOrNull { plane(s, it).first.dist(p) } ?: 1e9f
        // Bateau, metro, cabine ou shinkansen : le doigt pose dessus le prend, meme pres d'une station.
        val ride = s.state.fleet.filter { it.line >= TRAMS && !flies(it.line) && (it.line == SEA || !it.stopped) }.minByOrNull { s.car(it, 0).first.dist(p) }
            ?.takeIf { t -> s.car(t, 0).first.dist(p).let { it < max(26f, r * .8f) && it < bestD && (st == null || it < st.pos.dist(p)) } }
        if (bestEnd != null && ride == null && jet > bestD && (st == null || st.pos.dist(p) > bestD)) {
            drag = bestEnd
            s.events += Event.Grab(p.x)
            over = s.line(bestEnd!!.line)!!.let { if (bestEnd!!.end) it.stops.last() else it.stops.first() }
            return
        }
        s.state.fleet.filter { flies(it.line) }.minByOrNull { plane(s, it).first.dist(p) }?.takeIf { t -> plane(s, t).first.dist(p).let { it < max(26f, r * .8f) && (st == null || it < st.pos.dist(p)) } }?.let {
            drag = Drag.Plane(it.id)
            val q = plane(s, it).first
            heldX = x(q); heldY = y(q); heldK = 1f
            s.events += Event.Grab(p.x)
            return
        }
        if (ride != null) { grab(s, ride, p); return }
        if (st != null) {
            if (s.nextLine(picked) == null) { drag = Drag.Tap(st.id); return }
            drag = Drag.New(st.id); over = st.id
            hit(st.id, clock, .12f); s.events += Event.Grab(st.x)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        s.state.fleet.filter { it.line < AIR && (it.wagons > it.base || it.locos > 1) }.firstOrNull { t -> (1 until t.cars).minOf { s.car(t, it).first.dist(p) }.let { it < r * .6f && it < s.car(t, 0).first.dist(p) } }?.let {
            val last = it.cars - 1
            drag = Drag.Wagon(it.id, it.engine(last) && s.car(it, last).first.dist(p) <= (0 until last).minOf { k -> s.car(it, k).first.dist(p) }); s.events += Event.Grab(p.x); return
        }
        s.state.fleet.filter { !flies(it.line) }.minByOrNull { s.car(it, 0).first.dist(p) }?.takeIf { s.car(it, 0).first.dist(p) < r * if (it.line == SEA) 1f else .7f }?.let {
            grab(s, it, p)
            return
        }
        var seg: Drag.Seg? = null
        var segD = r * .75f
        for (l in s.state.network) if (laid(l.id) && !hangs(l.id)) l.tracks.forEachIndexed { i, t ->
            val d = t.dist(p)
            if (d < segD) { segD = d; seg = Drag.Seg(l.id, l.stops[i], l.stops[(i + 1) % l.stops.size]) }
        }
        drag = seg ?: Drag.Pan
        if (seg != null) s.events += Event.Grab(p.x)
    }

    private fun grab(s: Sim, t: Tram, p: V2) {
        drag = Drag.Car(t.id)
        val (q, d) = carAt(s, t, 0)
        heldX = x(q); heldY = y(q); heldK = 1f
        heldA = cam.turn(d).let { e -> atan2(e.y, e.x) }
        s.events += Event.Grab(p.x)
    }

    internal fun move(s: Sim, px: Float, py: Float) {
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
            is Drag.Car -> hover = if (moved && s.state.fleet.any { it.id == g.id && it.line == SEA }) near(s, cam.world(px, py - lift()), reach() * 1.4f)?.takeIf { !it.port && s.quay(it) != null }?.id ?: -1 else -1
            is Drag.Plane -> hover = if (moved) near(s, cam.world(px, py - lift()), reach() * 1.6f)?.takeIf { it.air }?.id ?: -1 else -1
            is Drag.Road -> pave(s, g, st?.takeIf { it.pos.dist(p) < 30f }?.pos ?: p)
            Drag.Dig -> if (s.state.rounds.removeAll { Cell.pos(it).dist(p) < 16f } || s.state.lights.removeAll { Cell.pos(it).dist(p) < 16f }) { s.events += Event.Back; buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud }
                else s.state.roads.map { Cell.ends(it) }.map { (a, b) -> Triple(a, b, distToSegment(p, Cell.pos(a), Cell.pos(b))) }.minByOrNull { it.third }?.takeIf { it.third < 15f }?.let { (a, b) ->
                s.dropRoad(a, b); s.events += Event.Tap(0); buzz(HapticFeedbackConstants.CLOCK_TICK)
            } ?: s.state.highways.firstOrNull { val (a, b) = Cell.ends(it); distToSegment(p, Cell.pos(a), Cell.pos(b)) < 15f }?.let { s.dropHighway(it); s.events += Event.Unlinked; buzz(HapticFeedbackConstants.CONFIRM) }
            // Le wagon se decroche des qu'on tire dessus, puis se pose comme un wagon de la reserve.
            is Drag.Wagon -> if (moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val at = s.car(t, if (g.loco) t.cars - 1 else max(1, t.wagons)).first
                if (if (g.loco) s.dropLoco(t) else s.dropWagon(t)) { heldX = x(at); heldY = y(at); heldK = 1f; heldA = 0f; cars.remove(t.id * 8 + t.cars); hops[t.id] = clock; drag = Drag.Item(if (g.loco) Gift.TRAM else Gift.WAGON) }
            }
            // Une station hors de portee se traverse : le refus n'arrive qu'en lachant dessus.
            is Drag.New -> if (entered && s.nextLine(picked)?.let { s.fits(it, g.from, id) } != false) s.open(g.from, id, picked)?.let { picked = -1; drag = Drag.End(it.id, true) }
            is Drag.End -> if (entered) s.line(g.line)?.let { l ->
                val list = if (g.end) l.stops else l.stops.reversed()
                if (!l.loop && list.size >= 2 && id == list[list.size - 2]) {
                    // Revenir en arriere enleve le dernier arret.
                    hit(list.last(), clock, -.2f)
                    s.remove(l, list.last())
                    if (s.line(g.line) == null) drag = Drag.New(id)
                } else if (s.fits(l.id, list.last(), id)) s.extend(l, g.end, id)
            }
            is Drag.Seg -> if (entered) s.line(g.line)?.let { l ->
                if (id == g.a || id == g.b) {
                    if (l.stops.size > 2) { hit(id, clock, -.2f); s.remove(l, id); drag = Drag.Hud }
                } else {
                    val i = (0 until l.segments).firstOrNull { l.stops[it] == g.a && l.stops[(it + 1) % l.stops.size] == g.b }
                    if (i != null && s.insert(l, i, id)) drag = Drag.Seg(l.id, id, g.b)
                }
            }
            Drag.Erase -> if (entered) s.state.network.lastOrNull { id in it.stops && laid(it.id) }?.let { hit(id, clock, -.2f); s.remove(it, id) }
            is Drag.Item -> hover = if (g.kind == Gift.POLE || g.kind == Gift.GRUE || g.kind == Gift.TERMINAL || g.kind == Gift.AVION || g.kind == Gift.FERRY) near(s, cam.world(px, py - lift()), reach() * 1.4f)?.id ?: id else -1
            else -> Unit
        }
        over = id
    }

    /** Un wagon va aussi sur le metro ; un tram, seulement sur une ligne de tram. */
    internal fun nearestLine(s: Sim, p: V2, metro: Boolean = false) = s.state.network.filter { it.tracks.isNotEmpty() && it.id < if (metro) AIR else TRAMS }
        .minByOrNull { l -> l.tracks.minOf { it.dist(p) } }?.takeIf { l -> l.tracks.minOf { it.dist(p) } < reach() * 1.5f }

    internal fun up(s: Sim, px: Float, py: Float) {
        val g = drag
        // L'icone flotte au-dessus du doigt : c'est elle qui vise.
        val p = if (g is Drag.Item || g is Drag.Car || g is Drag.Plane) cam.world(px, py - lift()) else cam.world(px, py)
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
                Gift.GRUE -> spot(s, p, px, py)?.let { if (s.addCrane(it)) { hit(it.id, clock, .25f); rings += Ring(it.pos, clock, LINE_COLORS[2], 110f); put(p) } }
                Gift.TERMINAL -> spot(s, p, px, py)?.let { st -> if (s.addAirport(st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, 0, 110f); put(p) } }
                Gift.AVION -> spot(s, p, px, py)?.let { st -> s.addPlane(st)?.let { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[it.line], 110f); put(p) } }
                Gift.FEU -> knot(s, p)?.let { n -> if (s.addLight(n)) { rings += Ring(Cell.pos(n), clock, LINE_COLORS[4], 60f); put(p) } }
                Gift.FERRY -> spot(s, p, px, py)?.let { st -> if (s.addPort(st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[SEA], 110f); put(p) } }
                Gift.ROND -> knot(s, p)?.let { n -> if (s.addRound(n)) { rings += Ring(Cell.pos(n), clock, LINE_COLORS[4], 60f); put(p) } }
                else -> Unit
            }.also { if (!placed) { flies += Fly(g.kind, heldX, heldY, ink, clock); s.events += Event.Back } }
            is Drag.Way -> wayEnd(s, cam.world(px, py))?.takeIf { moved && it != g.from }.let { to ->
                if (g.old >= 0 && moved) s.dropHighway(g.old)
                // Rate : l'ancienne revient en place.
                if (to != null && s.addHighway(g.from, to)) { put(p); if (s.highwaysFree() <= 0) tool = 1 }
                else if (g.old >= 0 && moved) { if (py > height - dock) { s.events += Event.Back; tool = 1 } else Cell.ends(g.old).let { (a, b) -> s.addHighway(a, b); wayAt[g.old] = -9f } }
            }
            is Drag.Hold -> { picked = if (picked == g.line) -1 else g.line; buzz(HapticFeedbackConstants.CLOCK_TICK) }
            is Drag.Tap -> if (!moved) deny(Gift.LIGNE)
            is Drag.New -> s.nextLine(picked)?.let { n -> if (over >= 0 && over != g.from && !s.fits(n, g.from, over)) deny(if (n == BULLET) Gift.SHINKANSEN else Gift.CABLE) }
            is Drag.End -> s.line(g.line)?.let { l -> if (over >= 0 && over !in l.stops && !s.fits(l.id, if (g.end) l.stops.last() else l.stops.first(), over)) deny(Gift.SHINKANSEN) }
            is Drag.Plane -> s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                if (!moved) { cheer(t); return@let }
                if (py > height - dock) { poses[t.id] = cam.world(heldX, heldY); s.recallPlane(t); s.events += Event.Back }
                else { val st = near(s, p, reach() * 1.6f) ?: near(s, cam.world(px, py), reach())
                    if (st != null && s.divert(t, st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[t.line], 110f); put(p); store.tips = store.tips or 512 } else s.events += Event.Back
                    land(t.id) }
            }
            is Drag.Car -> if (!moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { cheer(it) } else s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val l = nearestLine(s, p)
                if (t.line >= TRAMS) {
                    // Metro, telepherique, shinkansen, camions, ferry : pose dans la barre, le service rentre en reserve. Un bateau change aussi d'escale.
                    val st = if (t.line == SEA) spot(s, p, px, py) else null
                    if (py > height - dock) { poses[t.id] = cam.world(heldX, heldY); if (t.line == SEA) s.recallBoat(t) else s.line(t.line)?.let(s::close); s.events += Event.Back; buzz(HapticFeedbackConstants.CONFIRM) }
                    else { if (st != null && !st.port && s.moveBoat(t, st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[SEA], 110f); put(p) } else s.events += Event.Back; land(t.id) }
                }
                else if (py > height - dock) { poses[t.id] = cam.world(heldX, heldY); s.recall(t); s.events += Event.Back }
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

    internal fun pave(s: Sim, g: Drag.Road, to: V2) {
        // Un geste rapide saute des carreaux : on suit le trait pas a pas.
        val from = g.p; val n = max(1, ceil(from.dist(to) / 8f).toInt())
        g.p = to
        for (i in 1..n) if (drag === g) paveTo(s, g, from + (to - from) * (i / n.toFloat()))
    }
    /** Maison ou batiment sous le doigt : le carreau d'ou part sa route. */
    internal fun rootAt(s: Sim, p: V2): Int? = s.state.houses.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < 26f }?.cell
        ?: s.state.shops.firstOrNull { abs(it.body.x - p.x) < 36f && abs(it.body.y - p.y) < 36f || it.pos.dist(p) < 26f }?.cell
    internal fun paveTo(s: Sim, g: Drag.Road, p: V2) {
        fun tick() { s.events += Event.Tap(g.way.size % 7); buzz(HapticFeedbackConstants.CLOCK_TICK) }
        // Revenir sur ses pas efface ce que ce trait vient de poser.
        val turn = (max(0, g.way.size - 4)..g.way.size - 2).firstOrNull { Cell.pos(g.way[it]).dist(p) < 17f }
        if (turn != null) {
            while (g.way.size - 1 > turn) { val a = g.way.removeAt(g.way.size - 1); if (g.own.removeAt(g.own.size - 1)) s.undoRoad(a, g.way.last()) }
            tick(); return
        }
        // Une seule entree : vers une maison ou un batiment deja relie, on rejoint sa route.
        val snap = rootAt(s, p)?.takeIf { it != g.way.first() }?.let { s.door(it) ?: it }
        val goal = snap ?: Cell.of(p)
        while (g.way.last() != goal) {
            val a = g.way.last(); var b = Cell.toward(a, goal)
            // Une diagonale deja la : on la rejoint par un coin.
            if (s.crosses(a, b)) b = s.corners(a, b).toList().firstOrNull { !s.shut(it) && it !in s.net.dead } ?: return
            // Au dernier carreau, on attend que le doigt y soit vraiment : pas de zigzag.
            if (b == goal && snap == null && Cell.pos(b).dist(p) > 17f || s.shut(b)) return
            val had = s.net.has(a, b)
            if (!s.addRoad(a, b)) { drag = Drag.Hud; return }
            g.way += b; g.own += !had && s.net.has(a, b)
            tick()
            // Arrivee a une maison ou a un batiment : la route est finie.
            if (b in s.net.dead) {
                hit(s.state.houses.firstOrNull { it.cell == b }?.id ?: s.state.shops.firstOrNull { it.cell == b }?.id ?: -1, clock, .3f)
                s.events += Event.Placed(p.x); buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return
            }
        }
    }
    /** Toucher un tram : il sonne et sursaute. */
    internal val hops = HashMap<Int, Float>()
    internal fun cheer(t: Tram) { hops[t.id] = clock; sim?.events?.add(Event.Bell(sim!!.car(t, 0).first.x)) }

    internal fun spot(s: Sim, p: V2, px: Float, py: Float) = near(s, p, reach() * 1.4f) ?: near(s, cam.world(px, py), reach())
    /** Carrefour nu le plus proche. */
    internal fun knot(s: Sim, p: V2) = s.net.nodes.filter { s.net.crossing(it) }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < reach() * 1.6f }

    // ---------------------------------------------------------------- deux doigts
    internal class Gesture(e: MotionEvent) {
        var x = (e.getX(0) + e.getX(1)) / 2
        var y = (e.getY(0) + e.getY(1)) / 2
        var span = span(e)
        var angle = kotlin.math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))
        /** Depart du geste, et ce qu'il s'est revele etre : 0 pas encore, 1 inclinaison, 2 deplacement. */
        val x0 = x; val y0 = y; val span0 = span; val angle0 = angle
        val a0 = e.getY(0); val b0 = e.getY(1)
        var kind = 0
        var turning = false
        companion object { fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f) }
    }
    internal var gesture: Gesture? = null

    /** Le point de la carte pris entre les deux doigts reste sous les deux doigts. */
    internal fun twoFingers(g: Gesture, e: MotionEvent) {
        val s = sim ?: return
        val now = Gesture(e)
        val deep = depth > .9f || leaning
        fun turn(d: Float) = (d + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()
        if (deep && g.kind == 0) {
            // Deux doigts cote a cote qui glissent ensemble vers le haut ou le bas : la camera s'incline.
            val u = e.getY(0) - g.a0; val v = e.getY(1) - g.b0; val lone = abs(turn(now.angle - g.angle0)) < .16f && abs(now.span - g.span0) < 22 * dp
            if (lone && abs(sin(g.angle0)) < .5f && u * v > 0 && min(abs(u), abs(v)) > 9 * dp && abs(now.y - g.y0) > 1.6f * abs(now.x - g.x0)) g.kind = 1
            else if (!lone || hypot(now.x - g.x0, now.y - g.y0) > 26 * dp) g.kind = 2
            else return
            g.x = now.x; g.y = now.y; g.span = now.span; g.angle = now.angle; homing = false
            return
        }
        if (deep && g.kind == 1) {
            pitch = (pitch - (now.y - g.y) / height * 2.2f).coerceIn(Camera.LEAST, Camera.MOST); g.x = now.x; g.y = now.y; camera(s, 0f); return
        }
        val a = cam.world(g.x, g.y)
        zoom = (zoom * now.span / g.span).coerceIn(if (deep) .62f else .8f, 4f)
        if (deep) {
            // La carte ne tourne qu'apres un vrai pivot : un simple zoom garde le nord.
            if (!g.turning && abs(turn(now.angle - g.angle0)) > .15f) { g.turning = true; g.angle = now.angle }
            if (g.turning) yaw = turn(yaw - turn(now.angle - g.angle))
        }
        camera(s, 0f)
        val b = cam.world(now.x, now.y)
        panX += a.x - b.x; panY += a.y - b.y
        camera(s, 0f)
        g.x = now.x; g.y = now.y; g.span = now.span; g.angle = now.angle
    }
    /** Doigts leves presque au nord : la vue s'y range. */
    private fun settleNorth(g: Gesture) { if (g.turning && abs(yaw) < .11f && abs(pitch - Camera.TILT) < .06f) homing = true }

    companion object {
        const val STEP = 1 / 60f
        /** Trame des carreaux. */
        private val DOTS = (1 until (WORLD_W / Cell.SIZE).toInt()).flatMap { i -> (1 until (WORLD_H / Cell.SIZE).toInt()).flatMap { j -> listOf(i * Cell.SIZE, j * Cell.SIZE) } }.toFloatArray()
        const val LINE_W = 11f
        /** Hauteur de la boussole, et rang du bouton 3D. */
        const val NORTH = 86f
        const val SOLID = 3
        /** Lumiere des phares. */
        val LAMP = 0xFFF6E3A6.toInt()
        const val INK = 0xFF2B2B30.toInt()
        const val PAPER = 0xFFF8F4EA.toInt()
        const val ALERT = 0xFFC23A28.toInt()
    }
}
