package com.demalet.minitransport

import android.content.Context
import android.graphics.*
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.Clime
import com.demalet.minitransport.core.Camera
import kotlin.math.*

/** Dessin et gestes. Le doigt ou le S Pen trace, deux doigts zooment et deplacent la carte. */
class GameView(context: Context, internal val store: Store, private val synth: Synth, /** Vitrine de l'accueil : la ville vit seule, sans tableau de bord ni geste. */ internal val demo: Boolean = false) : View(context) {
    internal val isDemo get() = demo
    var sim: Sim? = null; private set
    /** 0 pause, 1 normal, 2 rapide. */
    /** Un changement d'allure, meme venu du jeu, compte comme un geste : l'oubli se mesure depuis la. */
    var speed = 1; set(v) { if (v != field) stir(); field = v }
    /** Un menu couvre la ville : le temps s'arrete. */
    /** Un panneau couvre la carte : le geste en cours se range, comme si le doigt se levait. */
    var covered = false; set(v) { if (v && !field) { giveBack(); cancel(); gesture = null; coveredAt = clock } else if (!v && field) { wakes = clock + if (still || demo) 0f else .42f; if (clock - opened < .3f) unveil = wakes }; field = v }
    /** Le panneau met un instant a decouvrir la ville : le temps, les naissances et le recul de la camera l'attendent. */
    private var wakes = -9f; private var unveil = -9f; private val dawn = ArrayList<Event>()
    private var coveredAt = 0f; private var skips = false
    /** Theme sombre : la ville reste de nuit. */
    var dark = false; set(v) { if (v != field) stir(); field = v }
    /** Debout, sauf dans une demi-fenetre presque carree, ou la carte tient mieux couchee. */
    internal val upright get() = height > width * 1.25f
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
    internal val cam = Camera()
    internal var zoom = 1f
    internal var panX = 0f
    internal var panY = 0f
    internal var shownReveal = .5f
    internal val dp = resources.displayMetrics.density
    internal val font = ResourcesCompat.getFont(context, R.font.lexend)
    internal val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    internal val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    /** La meme graisse que les menus : la police est variable, une simple demande de gras ne l'epaissit pas. */
    internal val heavy: Typeface = Paint().run { typeface = font; fontVariationSettings = "'wght' 850"; typeface }
    internal val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = heavy }
    internal val path = Path()
    internal var lastNs = 0L
    /** Images dessinees depuis l'ouverture. */
    internal var drawn = 0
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
    /** Place de chaque avion a terre : son aeroport, et son rang sur le tarmac. */
    internal val bays = HashMap<Int, Pair<Int, Int>>()
    private val heights = HashMap<Int, Float>()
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
    internal var focus = 0f; private var fallAt = -9f

    /** Rebond amorti : monte en 40 ms, depasse, se pose. */
    internal fun bounce(x: Float) = if (x < 0f || x > .8f) 0f else min(1f, x / .04f) * exp(-x * 8f) * cos(x * 15f)
    /** Depart vif, leger depassement, arret net. */
    internal fun spring(x: Float): Float { val t = x.coerceIn(0f, 1f) - 1f; return 1f + 2.4f * t * t * t + 1.4f * t * t }
    internal fun hit(station: Int, t: Float, amp: Float) { hits += Hit(station, t, amp) }
    /** Refus : le materiel en cause et la raison, ecrite, au-dessus du doigt. */
    internal var denied: Gift? = null
    internal var deniedAt = -9f
    internal var denyX = 0f
    internal var denyY = 0f
    private var most = ""
    internal fun deny(k: Gift, note: String = "") { deniedAt = if (denied == k && most == note && clock - deniedAt < 2.3f) clock - .4f else clock; denied = k; most = note; denyX = touchX; denyY = touchY; buzz(HapticFeedbackConstants.REJECT) }

    /** Quand la partie s'est ouverte : son nom s'ecrit, puis s'en va. */
    private var entry = -9f
    /** Combien de temps il reste : moins longtemps sur une partie reprise. */
    private var stay = 2.7f
    fun start(s: Sim) {
        sim = s; feast(); conductor.tune(s.state.city)
        zoom = 1f; panX = 0f; panY = 0f; yaw = 0f; pitch = Camera.TILT; homing = false; ride.drop(); speed = 1; acc = 0f; drag = null
        picked = -1
        fields.clear(); hits.clear(); rings.clear(); walks.clear(); slides.clear(); ghosts.clear(); skins.clear(); laid.clear(); scraps.clear(); streets.reset(); lost.clear(); wayAt.clear(); sweeps.clear(); asphaltKey = -1L; roundAt.clear(); pinAt.clear(); pinSeen.clear(); pinFlies.clear(); wayAt.clear(); couple = -1; hops.clear(); bits.clear(); tool = rest(s); grove = emptyList(); groveKey = -1; airAt.clear()
        beacon.reset(); queues.reset(); births.clear(); spawns.clear(); cars.clear(); berths.clear(); strays = emptyList(); straysOf = -1L; idleOf = -1L; slabs.clear(); idle = emptyList(); haltAt = -1f; halted = false; sleepy = -1f; wiped = null; swipe = null; grips.clear(); sketched = emptyList(); sketchOf = null
        retracts.clear(); flies.clear(); glides.clear(); poses.clear(); raws.clear(); hubAt.clear(); glow.clear(); bays.clear(); turns.clear(); facing.clear(); liveKey.fill(null)
        owned.fill(0f); used.fill(0f); chosen.fill(0f); swell.fill(0f); stock.fill(-1); velX = 0f; velY = 0f
        // Partie d'avant les exploits, deja hors des clous : on n'annonce pas un exploit perdu d'avance.
        if (s.state.blot == 0f && s.state.time > 5f && s.feat?.broken(s) == true) s.state.blot = Feat.GRACE
        if (s.feat != null && !demo) { s.honored = store.badge(s.state.game, s.state.city); if (store.dared(s.state.game, s.state.city)) s.featOpen = true; pinned = if (s.featOpen) -9f else 1e9f }; honor = -9f; flunk = -9f
        opened = clock; entry = clock; stay = if (s.state.time > 0f) 1.4f else 2.7f; focus = 0f; fallAt = -9f; shownScore = s.state.delivered; scored = -9f
        // Nouvelle partie : les premieres stations se posent une a une.
        habits.start()
        unveil = clock; dawn.clear()
        if (s.state.time == 0f) { if (demo) for (st in s.state.stations) s.events += Event.NewStation(st.id) else {
            for (st in s.state.stations) dawn += Event.NewStation(st.id); for (b in s.state.shops) dawn += Event.NewShop(b.id, b.body.x); for (h in s.state.houses) dawn += Event.NewHouse(h.id, h.pos.x)
            for (id in s.state.stations.map { it.id } + s.state.shops.map { it.id } + s.state.houses.map { it.id }) births[id] = 1e9f } }
        shownReveal = s.reveal()
        lastPhase = Phase.PLAY
        invalidate()
    }

    /** La meme ville, telle qu'elle etait un instant plus tot : la vue et l'allure ne bougent pas. */
    internal fun restore(s: Sim) {
        val v = floatArrayOf(zoom, panX, panY, yaw, pitch); val pace = speed; start(s)
        zoom = v[0]; panX = v[1]; panY = v[2]; yaw = v[3]; pitch = v[4]; speed = pace; opened = clock - 9f; entry = clock - 9f; unveil = clock - 9f
    }

    // ================================================================ boucle
    /** Ecran tourne ou redimensionne : le geste en cours se termine proprement et la ville se recadre. */
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh); stir()
        if (ow == 0 || oh == 0 || demo) return
        giveBack(); cancel(); gesture = null; velX = 0f; velY = 0f; hover = -1; idleAt = clock
        flies.clear(); retracts.clear(); itemX.clear(); dock = -999f; denied = null
        if ((w > h) != (ow > oh)) { ride.turned(); zoom = 1f; panX = 0f; panY = 0f; if (sim != null && depth < .01f) { opened = min(opened, clock - 2f); unveil = min(unveil, clock - 2f) } }
        lastNs = 0L; invalidate()
    }
    override fun onDraw(c: Canvas) {
        // Pendant un glissement de menu, le fond ne deborde pas sur la vue voisine.
        c.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        drawn++
        // L'heure de l'image, pas celle du dessin : le mouvement reste regulier quand le dessin prend plus ou moins de temps.
        val now = System.nanoTime().let { if (it - beatNs in 0L..40_000_000L) beatNs else it }
        Choreographer.getInstance().run { removeFrameCallback(beat); postFrameCallback(beat) }
        val dt = finder.pulse() ?: if (tempo > 0f) tempo else if (lastNs == 0L) 0f else ((now - lastNs) / 1e9f).coerceIn(0f, .05f)
        lastNs = now
        clock += dt; frame = dt
        val s = sim ?: return
        settleStars(s)
        if (drag != null || gesture != null || homing || finder.k > 0f || ride.live) stirred = clock
        val led = s.ahead
        if (!covered && clock >= wakes && dawn.isNotEmpty()) { s.events += dawn; dawn.clear() }
        // La ville s'arrete et repart en douceur, sauf quand une alerte la fige.
        if (covered || halted) gait = 0f else if (gait < .04f && speed == 0) gait = 0f
        if (!covered && (speed > 0 || gait > 0f) && clock >= wakes) {
            // En rapide, le temps reprend son pas normal tant qu'on trace ou qu'on tient une piece.
            val busy = moved && drag.let { it != null && it !is Drag.Hud && it !is Drag.Pan && it !is Drag.Hold && it !is Drag.Tool }
            gait += ((if (speed == 0) 0f else if (speed == 2 && !busy) 2.2f else 1f) - gait) * min(1f, dt * if (speed == 0) 16f else 9f); acc += dt * gait
            s.gripped = when (val d = drag) { is Drag.Seg -> d.line; is Drag.End -> d.line; is Drag.Rope -> d.line; else -> -1 }
            while (acc >= STEP) { s.step(STEP); acc -= STEP }
        }
        // Le jeu avance par pas fixes, l'ecran a son propre rythme : l'image montre les vehicules la ou ils sont entre deux pas.
        if (tempo == 0f) s.ahead = if (s.state.phase == Phase.PLAY) acc else led
        finder.tick(s)
        if (demo) { canvas = c; poster?.let { film(c, s, it, dt); return }; wall?.let { it(s); settle(s); drawWorld(c, s); return }; showcase(s, dt); return }
        for (e in s.events) react(e)
        s.events.clear()
        conductor.tick(dt, if (s.state.road) s.state.shops.size else s.state.network.size, !covered, if (s.state.phase == Phase.PLAY && speed > 0) s.danger() else 0f)
        if (s.state.phase != lastPhase) { lastPhase = s.state.phase; onPhase(lastPhase) }
        // Un menu installe cache tout : le jeu ne dessine plus rien.
        if (!hidden) hiddenAt = clock else if (clock - hiddenAt > 1f) { removeCallbacks(lull); postDelayed(lull, 40); return }
        checkHold()
        // La carte lancee continue sur son elan.
        val px = panX; val py = panY
        if (drag == null && gesture == null) { panX += velX * dt; panY += velY * dt; exp(-dt * 5f).let { velX *= it; velY *= it } }
        else if (dt > 0f && (drag == Drag.Pan || gesture != null)) {
            velX = lerp(velX, (panX - wasX) / dt, .4f); velY = lerp(velY, (panY - wasY) / dt, .4f)
        } else { velX = 0f; velY = 0f }
        if (gesture != null || drag == Drag.Pan) beacon.halt() else beacon.glide(s, dt)
        camera(s, dt); beacon.edge(s, dt)
        if (velX != 0f && abs(panX - px) < .001f && drag == null) velX = 0f
        wasX = panX; wasY = panY
        settle(s); ride.tick(s, dt)
        synth.night = nightAt(s.dayPart)
        halt(s); blush.tick(s)
        // Seconde chance : ce qui avait deborde se montre, des qu'il est la.
        if (s.state.omen >= 0 && !covered && speed > 0) s.spot(s.state.omen)?.let { for (i in 0..5) rings += Ring(it, clock + .5f + i * Conductor.GRID * 2, ALERT, 110f); s.state.omen = -1 }
        finder.frame(s, dt); scene(c, s, now)
        // Fin de partie : le tableau de bord s'efface pendant que la camera avance.
        if (finder.k > 0f) { if (finder.k < 1f) { c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * (1f - finder.k)).toInt()); drawHud(c, s); c.restore() }; finder.draw(c) }
        else if (focus < .02f) drawHud(c, s)
        else if (focus < .9f) {
            c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * (1f - focus / .9f)).toInt())
            drawHud(c, s); c.restore()
        }
        // La cause de la defaite reste lisible quand le tableau de bord s'est efface.
        if (s.state.phase == Phase.OVER) { if (focus >= .9f) trails.draw(c, s); coach.draw(c, s) }
        pace(s)
    }
    /** Affiche de la partie : la ville y repousse en accelere. */
    internal var poster: Poster? = null
    /** Pas fixe d'une image, en secondes, quand on tourne un film ; 0 : le temps qui passe. */
    internal var tempo = 0f
    private fun film(c: Canvas, s: Sim, p: Poster, dt: Float) {
        p.advance(dt)
        for (e in s.events) if (e is Event.NewStation) { births[e.id] = clock; s.state.stations.firstOrNull { it.id == e.id }?.let { rings += Ring(it.pos, clock + .05f, 0, 60f) } }
        p.onEvent?.let { s.events.forEach(it) }; s.events.clear(); p.calm(s)
        if (clock - opened > .1f) { for (h in s.state.houses) births.getOrPut(h.id) { clock }; for (b in s.state.shops) births.getOrPut(b.id) { clock } }
        else { for (h in s.state.houses) births[h.id] = -9f; for (b in s.state.shops) births[b.id] = -9f }
        p.frame(cam, width.toFloat(), height.toFloat()); settle(s); drawWorld(c, s); p.draw(c, width.toFloat(), height.toFloat(), ink, ground)
        if (still) postInvalidateDelayed(500) else postInvalidateOnAnimation()
    }
    /** Un menu opaque couvre le jeu. */
    var hidden = false; set(v) { if (field != v) { field = v; hiddenAt = clock; invalidate() } }
    private var hiddenAt = 0f
    /** Sous un menu installe, seule la mesure de la musique avance : aucune image n'est redessinee. */
    private val lull = object : Runnable { override fun run() {
        val still = sim?.takeIf { !hidden && forgotten(it, 20f) }
        if (!hidden && still == null) { invalidate(); return }; if (windowVisibility != VISIBLE) return
        still?.let { s -> forgotten(s, 60f).let { if (it != dozing) { dozing = it; onDoze(it) } } }
        val now = System.nanoTime(); val dt = ((now - lastNs) / 1e9f).coerceIn(0f, .05f); lastNs = now; clock += dt; frame = dt
        sim?.let { conductor.tick(dt, if (it.state.road) it.state.shops.size else it.state.network.size, !covered, 0f) }; postDelayed(this, 40) } }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); if (v == VISIBLE) invalidate() }
    /** Dernier geste. */
    private var stirred = 0f
    /** Quelque chose a change hors d'un geste : la maquette se redessine. */
    fun stir() { stirred = clock; invalidate() }
    /** Pause oubliee : la maquette garde sa derniere image, puis l'ecran peut s'eteindre. */
    private fun forgotten(s: Sim, t: Float) = speed == 0 && !covered && !demo && clock - stirred > t && s.state.phase != Phase.OVER && !finder.on && !ride.live && (depth == 0f && !solid || depth == 1f)
    private var dozing = false
    var onDoze: (Boolean) -> Unit = {}
    /** Le telephone chauffe : 0 non, 1 a peine, 2 un peu, 3 beaucoup. */
    var heat = 0; set(v) { field = v; diorama?.stage?.ease(v) }
    /** Images par seconde demandees a l'ecran ; 0, autant qu'il peut. */
    var onPace: (Int) -> Unit = {}
    /** Toucher pendant l'arret sur le lieu perdu : passer a la suite. */
    var onSkip = {}
    private var rate = -1
    fun repace() { rate = -1; onPace(0) }
    /** L'ecran se ferme pour de bon : la maquette rend sa memoire. */
    fun shutDown() { solid = false; diorama?.stage?.close(); diorama = null }
    private var frameAt = 0L
    /** Heure de l'image en cours, donnee par l'ecran. */
    private var beatNs = 0L
    private val beat = Choreographer.FrameCallback { beatNs = it }
    /** Prochaine image : la maquette se contente de soixante par seconde, une ville en pause de trente. */
    private fun pace(s: Sim) {
        val deep = depth > 0f && diorama?.stage?.ready == true; val calm = (speed == 0 || covered) && clock - stirred > 1.2f && s.state.phase != Phase.OVER && (depth == 0f || depth == 1f)
        val want = if (calm) 30 else if (heat > 2) (if (deep) 30 else 60) else if (heat > 1 && !deep) 60 else if (deep) 60 else 0
        if (want != rate) { rate = want; diorama?.stage?.rate = if (want == 0) 60 else want; onPace(if (want == 0) 0 else 60) }
        forgotten(s, 60f).let { if (it != dozing) { dozing = it; onDoze(it) } }
        // Pause oubliee : la derniere image reste, seule la musique avance.
        if (forgotten(s, 20f)) { removeCallbacks(lull); postDelayed(lull, 40) } else if (want == 0) postInvalidateOnAnimation() else later()
    }
    private fun later() { val c = Choreographer.getInstance(); c.removeFrameCallback(wake); c.postFrameCallback(wake) }
    private val wake = object : Choreographer.FrameCallback { override fun doFrame(ns: Long) {
        // Marge d'un quart d'image : la cadence reste reguliere quel que soit l'ecran.
        if (ns - frameAt >= 1_000_000_000L / max(1, rate) - 4_000_000L) { frameAt = ns; invalidate() } else Choreographer.getInstance().postFrameCallback(this) } }

    /** Fond d'ecran : ce qui cale la ville et la camera avant chaque image. */
    internal var wall: ((Sim) -> Unit)? = null
    /** Un salut, sans rien changer : la station ou la maison sous le doigt rebondit. */
    internal fun greet(s: Sim, p: V2) {
        val r = 46f; val x = s.state.stations.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < r }; val h = s.state.houses.minByOrNull { it.pos.dist(p) }?.takeIf { it.pos.dist(p) < r }; val b = s.state.shops.minByOrNull { it.body.dist(p) }?.takeIf { it.body.dist(p) < r }
        val (id, at) = x?.let { it.id to it.pos } ?: b?.let { it.id to it.body } ?: h?.let { it.id to it.pos } ?: return
        hit(id, clock, .3f); rings += Ring(at, clock, 0, 60f)
    }
    /** Personne n'attend trop longtemps et la ville ne grandit plus. */
    internal fun settled(s: Sim) {
        s.events.clear()
        s.state.run {
            for (x in stations) { while (x.waiting.size > 4) x.waiting.removeAt(0); x.overload = 0f }
            for (x in shops) { x.pins = min(x.pins, 5); x.overload = 0f }
            time = Sim.DAY * 2.2f; nextStation = 99f; nextHouse = 99f
        }
    }
    internal fun showcase(s: Sim, dt: Float) {
        settled(s)
        cam.w = width.toFloat(); cam.h = height.toFloat(); cam.upright = upright
        val at = s.state.stations.map { it.pos } + s.state.houses.map { it.pos } + s.state.shops.map { it.body }
        val lo = V2(at.minOf { it.x }, at.minOf { it.y }); val hi = V2(at.maxOf { it.x }, at.maxOf { it.y })
        val (across, along) = if (upright) hi.y - lo.y to hi.x - lo.x else hi.x - lo.x to hi.y - lo.y
        // La carte occupe le haut ; le nom et la ligne, le bas. Couchee, elle se range sous les boutons, ou a leur gauche si elle y est plus grande ; seul le metro y a la place, les autres jeux ont un arret en haut.
        val a = across + 150f; val l = along + 110f
        fun fit(x: Float, y: Float) = min(cam.w * x / a, cam.h * y / l)
        val under = fit(.58f, .43f); val beside = if (s.state.road) 0f else fit(.41f, .6f)
        cam.scale = if (upright) fit(1f, .37f) else max(under, beside)
        cam.cx = (lo.x + hi.x) / 2; cam.cy = (lo.y + hi.y) / 2
        if (!upright) cam.cx -= cam.w * (if (under > beside) .19f else .035f) / cam.scale
        cam.oy = -cam.h * (if (upright) .155f else if (under > beside) .125f else .15f)
        settle(s); drawWorld(canvas ?: return, s)
        // Vitrine figee pendant les tests : une vue animee n'est jamais au repos. Sinon, soixante images par seconde lui suffisent.
        if (still) postInvalidateDelayed(500) else { rate = 60; later() }
    }
    internal var canvas: Canvas? = null
    internal val habits = Habits(this)
    internal val blush = Blush(this)
    internal val coach = Coach(this)
    internal val trails = Focus(this)
    /** Le soir, un doigt sur l'oeil : la ville se montre avant qu'on choisisse. */
    var peek = false
    internal val atelier = Atelier(this)
    internal val finder = Finder(this)
    /** Mois du calendrier : la partie s'ouvre a sa saison. Fixe pour les essais. */
    internal var month = java.time.LocalDate.now().monthValue
    /** Nuit du 31 decembre et du 1er janvier : feux d'artifice, chaque soir de la partie. */
    internal var gala = false
    private fun feast() { val d = java.time.LocalDate.now(); gala = d.monthValue == 12 && d.dayOfMonth == 31 || d.dayOfMonth == 1 && d.monthValue == 1 }
    /** Une salve : ou elle eclate (de 0 a 1), sa couleur, son age. Quatre se relaient. */
    internal inline fun salvo(each: (Float, Float, Int, Float) -> Unit) { for (i in 0..3) { val t = clock / 2.8f + i * .27f; val n = floor(t).toInt(); val age = (t - n) * 2.8f; if (age > 1.8f) continue
        val r = kotlin.random.Random(n * 31 + i); each(r.nextFloat(), r.nextFloat(), LINE_COLORS[r.nextInt(5)], age) } }
    /** Sur le plan : des bouquets de points, sous les lignes et les rues, le soir. */
    private fun bouquets(c: Canvas, s: Sim) {
        val k = if (demo) 1f else nightAt(s.dayPart); if (k < .05f) return
        salvo { u, v, col, age -> val f = 1f - age / 1.8f; val px = width * (.08f + .84f * u); val py = height * (.12f + .6f * v); val w = 1f - exp(-age * 3f)
            fill.color = alpha(mix(col, ground, .25f), k * min(1f, 2f * f))
            for (ring in 0..1) { val m = if (ring == 0) 14 else 7; for (j in 0 until m) { val a = 6.2832f * j / m + ring * .3f; val d = (if (ring == 0) 52f else 27f) * dp * w; c.drawCircle(px + cos(a) * d, py + sin(a) * d + 9f * dp * age * age, (if (ring == 0) 3.4f else 2.6f) * dp * f, fill) } } }
    }
    /** Part d'annee d'une ville, et sa saison selon son pays. La ou la neige bloque les rues, l'hiver ne finit pas. */
    internal fun phase(s: Sim) = if (s.state.road && TRAITS[s.state.city] == Trait.NEIGE) .5f else Year.phase(if (s.state.city in AUSTRAL) month + 6 else month, if (demo) 0f else s.state.time)
    private var seasonNow = Season.NONE; private var seasonKey = ""; private var seasonAt = -1f
    internal fun season(s: Sim): Season {
        val p = finder.phase(phase(s)); if (abs(p - seasonAt) < .002f && seasonKey == s.state.city) return seasonNow
        seasonAt = p; seasonKey = s.state.city; val e = Year.at(p)
        seasonNow = when (Clime.of(s.state.city)) { Clime.DESERT, Clime.TROPIQUE, Clime.LATIN -> Season.NONE; Clime.SUD -> e.scaled(0f, .6f, .8f); Clime.VIGNES -> e.scaled(.75f, 1f, .8f); else -> e }
        return seasonNow
    }
    internal val ride = Ride(this)
    internal val beacon = Beacon(this)
    internal val queues = Queues(this)
    /** La partie jouee, meme quand l'appareil photo en montre une copie. */
    val played get() = finder.real ?: sim
    /** Change de partie sans rien reposer : la meme ville continue sous les yeux. */
    internal fun swap(s: Sim) { sim = s; drag = null; acc = 0f; s.events.clear(); shownScore = s.state.delivered; scored = -9f; lastPhase = s.state.phase; invalidate() }
    /** Range l'appareil photo, ou descend du vehicule ; faux s'il n'y avait rien a quitter. */
    fun unzoom(): Boolean { if (finder.on) { finder.close(); return true }; if (!ride.on) return false; ride.leave(); return true }
    internal fun synthClick(k: Int) = conductor.snap(k)
    internal var wasX = 0f
    internal var wasY = 0f

    /** Suit chaque tram : un saut de position, voie redessinee ou changement de ligne, devient un glissement. */
    internal fun settle(s: Sim) {
        swing(s)
        val ids = (s.state.fleet.map { it.id } + s.state.cars.map { it.id }).toHashSet()
        for (id in poses.keys.filter { it !in ids }) {
            val p = poses.remove(id)!!
            raws.remove(id); glides.remove(id)
            craft.remove(id).let { if (it != Gift.ROUTE) flies += Fly(it ?: Gift.TRAM, x(p), y(p), ink, clock) }
        }
        for (t in s.state.fleet) {
            // Naissance de chaque voiture, notee pour les deux vues : une rame posee sur la maquette y prend aussi son elan.
            for (k in 0 until t.cars) cars.getOrPut(t.id * 8 + k) { if (clock - opened < .1f) -9f else clock }
            val raw = s.car(t, 0).first
            val was = raws[t.id]
            if (was == null) {
                // Un tram neuf vient de la reserve.
                craft[t.id] = when (modeOf(t.line)) { Mode.METRO -> Gift.METRO; Mode.AVION -> Gift.AVION; Mode.FERRY -> Gift.FERRY; Mode.SHINKANSEN -> Gift.SHINKANSEN; Mode.CABLE -> Gift.CABLE; Mode.TAXI -> Gift.TAXI; Mode.MONORAIL -> Gift.MONORAIL; Mode.DIRIGEABLE -> Gift.DIRIGEABLE; Mode.MONTGOLFIERE -> Gift.MONTGOLFIERE; Mode.CERFVOLANT -> Gift.CERFVOLANT; Mode.TUKTUK -> Gift.TUKTUK; else -> Gift.TRAM }
                if (clock - opened > .1f) source(t)?.let { glides[t.id] = Glide(cam.world(it.x, it.y) - raw, clock, .5f) }
            } else if (raw.dist(was) > 14f + modeOf(t.line).speed * .11f) glides[t.id] = Glide((poses[t.id] ?: was) - raw, clock, .38f)
            raws[t.id] = raw
            poses[t.id] = raw + off(t)
            if (flies(t.line)) {
                val len = t.path?.length ?: 1f; val at = if (t.stopped) t.from else if (t.s > len / 2) t.to else -1
                if (at >= 0 && bays[t.id]?.first != at) { val taken = s.state.fleet.mapNotNull { o -> bays[o.id]?.takeIf { o !== t && it.first == at }?.second }; bays[t.id] = at to (0..9).first { it !in taken } }
                val high = if (t.stopped) 0f else ease(0f, 1f, min(if (t.aloft) 1f else (t.s - 14f) / 200f, (len - t.s - 10f) / 200f))
                heights[t.id] = heights.getOrDefault(t.id, high).let { it + (high - it) * min(1f, frame * 9f) }
            }
            // Cap d'un avion ou d'un bateau, tenu ici : le plan et la maquette lisent le meme.
            if (flies(t.line) || t.line == SEA || t.line == BLIMP) {
                val held = (drag as? Drag.Plane)?.id == t.id && moved
                val d = if (held) (cam.world(heldX, heldY) - s.station(t.from).pos).unit() else if (flies(t.line)) plane(s, t).second else s.bow(t) ?: carAt(s, t, 0).second
                val goal = cam.turn(d).let { atan2(it.y, it.x) }; val now = turns[t.id] ?: goal
                val gap = (goal - now + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()
                // Un bateau vire lentement. En vol, un avion suit son trace ; au sol, il fait demi-tour sans se presser.
                turns[t.id] = now + if (t.line == SEA) gap * min(1f, frame * 2.6f) else if (t.line == BLIMP) gap * min(1f, frame * 1.7f) else if (t.stopped && !held) gap.coerceIn(-3.2f * frame, 3.2f * frame) else gap * min(1f, frame * 16f)
            }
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
        gripK += ((if (tool == 3) 1f else 0f) - gripK) * min(1f, frame * 10f)
        for (st in s.state.stations) {
            val on = st.id == over && (drag is Drag.New || drag is Drag.End || drag is Drag.Seg) || depth > .5f && st.id == hover && drag is Drag.Item
            glow[st.id] = (glow[st.id] ?: 0f).let { it + ((if (on) 1f else 0f) - it) * min(1f, frame * 18f) }
        }
        couple = (drag as? Drag.Item)?.takeIf { it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON }?.takeIf { touchY < height - dock }?.let { train(s, cam.world(touchX, touchY - lift()), it.kind)?.id } ?: -1
        val a = aim(s)
        // Une ligne choisie, touchee dans la legende, ou la foule d'une station : le reste du plan s'efface.
        val lone = if (picked >= 0 && s.line(picked) != null) picked else if (trails.crowd) -2 else if (axe >= 0 && s.line(axe) != null) axe else if (shown >= 0 && clock - shownAt < 4f && s.line(shown) != null) shown else -1
        if (lone != -1) spot = lone; fog += ((if (lone != -1) 1f else 0f) - fog) * min(1f, frame * 10f)
        for (i in swell.indices) swell[i] += ((if (a?.id == i || axe == i) 1f else 0f) - swell[i]) * min(1f, frame * 16f)
        if (drag is Drag.Item || drag is Drag.Car || drag is Drag.Plane || drag is Drag.Brick) {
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
    internal fun source(t: Tram) = if (t.base > 0) items.firstOrNull { it.kind == null && it.line == t.home } else if (t.line < AIR) chip(Gift.TRAM) else if (t.line >= TRAMS && laid(t.line)) items.firstOrNull { it.kind == null && it.line == t.line } else chip(if (flies(t.line)) Gift.AVION else if (t.line == SEA) Gift.FERRY else Gift.TRAM)
    internal fun off(t: Tram) = slip(t.id)
    internal fun slip(id: Int): V2 = glides[id]?.let { g -> val x = ((clock - g.t0) / g.time).coerceIn(0f, 1f); g.off * ((1 - x) * (1 - x) * (1 - x)) } ?: V2(0f, 0f)
    internal fun carAt(s: Sim, t: Tram, k: Int): Pair<V2, V2> { val (p, d) = s.car(t, k); return p + off(t) to d }
    /** Rame ou le materiel tenu va s'atteler. */
    internal var couple = -1
    internal fun train(s: Sim, p: V2, k: Gift): Tram? {
        fun gap(t: Tram) = (0 until t.cars).minOf { s.car(t, it).first.dist(p) }
        return s.state.fleet.filter { it.line < AIR && if (k == Gift.TRAM) it.locos == 1 else s.room(it) }.minByOrNull(::gap)?.takeIf { gap(it) < reach() * if (k == Gift.TRAM) .95f else 1.6f }
    }
    /** Shinkansen ou telepherique sous le doigt : leur materiel ne change pas. */
    private fun sealed(s: Sim, p: V2) = s.state.network.any { l -> l.id >= AIR && laid(l.id) && l.tracks.any { it.dist(p) < reach() * 1.2f } }
    internal fun chip(k: Gift) = items.firstOrNull { it.kind == k }
    internal fun lift() = if (drag is Drag.Brick) atelier.lift() else if (pen) 0f else 30 * dp
    /** Ligne visee par le materiel tenu. */
    internal fun aim(s: Sim): Line? {
        val g = drag
        val ok = g is Drag.Item && (g.kind == Gift.TRAM || g.kind == Gift.WAGON) || g is Drag.Car && moved
        if (!ok || touchY > height - dock) return null
        val p = cam.world(touchX, touchY - lift())
        val t = (g as? Drag.Car)?.let { s.state.fleet.firstOrNull { o -> o.id == it.id } ?: return null }
        return if (t != null) berth(s, t, touchX, touchY)?.first else nearestLine(s, p)
    }
    /** Ligne ou poser la rame tenue, et l'endroit : la voiture flottante et le doigt visent tous les deux. Une rame de tram ou de metro va sur toute ligne
     *  de tram ou de metro, et a portee egale on prefere en changer ; les autres restent sur leur voie. */
    private fun berth(s: Sim, t: Tram, px: Float, py: Float): Pair<Line, V2>? {
        val a = cam.world(px, py - lift()); val b = cam.world(px, py); var best: Pair<Line, V2>? = null; var d = reach() * 1.5f
        for (l in s.state.network) if (l.tracks.isNotEmpty() && (if (t.line < AIR) l.id < AIR else l.id == t.line && laid(l.id) && !soars(l.id))) {
            val e = l.tracks.minOf { it.dist(a) }; val f = l.tracks.minOf { it.dist(b) } + 8f; val m = min(e, f) + if (l.id == t.line && t.line < AIR) 16f else 0f
            if (m < d) { d = m; best = l to if (e <= f) a else b }
        }
        return best
    }
    /** Le tram part de l'endroit ou il a ete lache. */
    internal fun land(id: Int) { cam.world(heldX, heldY).let { poses[id] = it; raws[id] = V2(-9999f, -9999f) } }

    internal fun react(e: Event) {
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
                // Une arrivee deja en route garde son heure : sinon, en rapide, le compte n'avancerait plus.
                if (clock >= scored) scored = t
                // Les premieres arrivees se voient : la forme est arrivee chez la sienne.
                if (store.lessons < 4) ring(e.station, t, ink, 58f)
            }
            is Event.Change -> walks += Walk(e.kind, e.station, e.tram, e.seat, 0, 0, clock, t)
            is Event.Spawn -> spawns[e.station] = t
            is Event.NewStation -> {
                births[e.id] = t
                ring(e.id, t + .05f, 0, 60f); ring(e.id, t + Conductor.GRID, 0, 90f); buzzAt(t, HapticFeedbackConstants.CONFIRM)
            }
            is Event.Linked -> {
                buzz(HapticFeedbackConstants.CLOCK_TICK)
                if (e.loop) s.line(e.line)?.stops?.forEachIndexed { i, id ->
                    val beat = now + min(i + 1, 6) * Conductor.GRID; hit(id, beat, .22f); ring(id, beat, LINE_COLORS[e.line], 40f)
                }
                if (over >= 0) { hit(over, now, .2f); ring(over, now, LINE_COLORS[e.line], 40f) }
            }
            is Event.Medal -> { medal = now; rank = e.rank; burst(width / 2f, height * .3f, 90); buzz(HapticFeedbackConstants.LONG_PRESS) }
            is Event.Feat -> if (e.won) { honor = now; if (!demo) store.honor(s.state.game, s.state.city); burst(width / 2f, height * .3f, 110); buzz(HapticFeedbackConstants.LONG_PRESS) } else { flunk = now; buzz(HapticFeedbackConstants.REJECT) }
            is Event.Record -> { crown = now; burst(width / 2f, height * .3f, 100); buzz(HapticFeedbackConstants.LONG_PRESS) }
            is Event.Milestone -> { burst(side + 80 * dp, 44 * dp, 46); party = now; buzz(HapticFeedbackConstants.CONFIRM) }
            is Event.Bell -> Unit
            is Event.Pin -> Unit
            is Event.Picked -> { pinFlies += PinFly(e.shop, e.car, clock, max(t, clock + .22f)); if (clock >= scored) scored = t; hit(e.shop, t, .06f) }
            is Event.NewHouse -> births[e.id] = t
            is Event.NewShop -> { births[e.id] = t; buzzAt(t, HapticFeedbackConstants.CONFIRM); s.shop(e.id)?.let { rings += Ring(it.body, t + .05f, townColor(it.color), 70f); rings += Ring(it.body, t + Conductor.GRID, townColor(it.color), 110f) } }
            is Event.Chime -> ring(e.station, t, LINE_COLORS[if (s.special == Gift.MONORAIL) MONO else BULLET], 60f)
            is Event.Horn -> ring(e.station, t, LINE_COLORS[if (s.special == Gift.DIRIGEABLE) BLIMP else SEA], 60f)
            is Event.TakeOff -> { ring(e.station, t, ink, 60f); ring(e.station, t + Conductor.GRID, ink, 100f) }
            is Event.Unlocked -> { flies += Fly(Gift.TERMINAL, side + 112 * dp, 62 * dp, ink, now); flies += Fly(Gift.AVION, side + 112 * dp, 62 * dp, ink, now + .25f); gifted = now; buzz(HapticFeedbackConstants.LONG_PRESS) }
            is Event.Festive, is Event.Peak, is Event.Passing, is Event.Shooed -> habits.react(s, e, t)
            is Event.Refused -> deny(e.what ?: e.why.lowercase().let {
                when { "expert" in it -> if (!s.state.road) Gift.LIGNE else if (tool == 3) Gift.AUTOROUTE else Gift.ROUTE; "taxi" in it -> Gift.TAXI; "monorail" in it -> Gift.MONORAIL; "dirigeable" in it -> Gift.DIRIGEABLE; "montgolfière" in it -> Gift.MONTGOLFIERE; "cerfs-volants" in it -> Gift.CERFVOLANT; "tuk-tuk" in it -> Gift.TUKTUK; "shinkansen" in it -> Gift.SHINKANSEN; "téléphérique" in it -> Gift.CABLE; "rond-point" in it -> Gift.ROND; "feu" in it -> Gift.FEU; "tunnel" in it -> Gift.TUNNEL; "autoroute" in it -> Gift.AUTOROUTE; "ferry" in it -> Gift.FERRY; "avion" in it -> Gift.AVION; "route" in it -> Gift.ROUTE; "pont" in it -> Gift.PONT; "ligne" in it -> Gift.LIGNE; "aéroport" in it -> Gift.TERMINAL; "métro" in it -> Gift.METRO; "wagon" in it -> Gift.WAGON; else -> if (s.state.road) Gift.ROUTE else Gift.TRAM }
            }, e.why)
            is Event.Saved -> { buzzAt(t, HapticFeedbackConstants.CONFIRM); for (i in 0..1) { hit(e.station, t + i * Conductor.GRID, .2f); ring(e.station, t + i * Conductor.GRID, ink, 80f + 50f * i) } }
            is Event.Alarm -> {
                buzzAt(t, HapticFeedbackConstants.LONG_PRESS)
                for (i in 0..2) { hit(e.station, t + i * Conductor.GRID, .24f); ring(e.station, t + i * Conductor.GRID, ALERT, 70f) }
                val bit = if (s.state.road) 16384 else 8192; if (store.tips and bit == 0) { if (green(s)) haltAt = clock + 1.1f else store.tips = store.tips or bit }
            }
            is Event.Dire -> { buzz(HapticFeedbackConstants.LONG_PRESS); hit(e.station, now, .3f); ring(e.station, now, ALERT, 110f) }
            Event.DayEnd -> { dusk = now; buzz(HapticFeedbackConstants.LONG_PRESS); if (s.state.free) burst(width / 2f, height * .3f, 70) }
            Event.GiftTaken -> { buzz(HapticFeedbackConstants.CONFIRM) }
            Event.Over -> { fallAt = now; buzz(Haptics.FALL); if (s.state.road) s.fatalPos()?.let { trails.show(s, s.state.fatal) }; for (i in 0..5) { hit(s.state.fatal, now + i * Conductor.GRID * 2, .3f); ring(s.state.fatal, now + i * Conductor.GRID * 2, ALERT, 120f) } }
            Event.Unlinked, is Event.Tap, is Event.Grab, Event.Back -> buzz(HapticFeedbackConstants.CLOCK_TICK)
            is Event.Placed -> buzz(HapticFeedbackConstants.CONFIRM)
        }
    }
    /** Le cadeau choisi descend se ranger dans la barre, et sa pastille rebondit quand il y arrive. */
    fun hail(k: Gift) { if (still) return; hailed = k.ordinal; hailAt = clock + .66f; flies += Fly(k, width / 2f, height * .5f, ink, clock + .34f) }
    private var hailed = -1; private var hailAt = -9f
    private val haptics = Haptics(context, store)
    internal fun buzz(k: Int) { if (!demo) haptics.play(k) }
    /** La vibration tombe avec le son et l'animation. */
    internal fun buzzAt(t: Float, k: Int) { if (!demo) postDelayed({ haptics.play(k) }, ((t - clock) * 1000).toLong().coerceIn(0, 1500)) }

    private var widening = 0f
    /** Echelle de la carte entiere, en pixels par unite. */
    internal var unit = 1f; private set
    /** Pose la vue : centre, echelle, cap et inclinaison. */
    internal fun hold(cx: Float, cy: Float, size: Float, turn: Float, lean: Float) {
        val s = sim ?: return; panX = cx - s.land.center.x; panY = cy - s.land.center.y; zoom = size / unit; yaw = turn; pitch = lean; velX = 0f; velY = 0f; camera(s, 0f)
    }
    internal fun camera(s: Sim, dt: Float) {
        // La vue s'elargit par petits glissements, puis se pose : entre deux, le fond ne change pas d'un pixel et ne coute rien.
        val scope = s.reveal(); if (abs(scope - shownReveal) > .012f) widening = min(1f, scope + .01f)
        if (widening > 0f) { shownReveal += (widening - shownReveal) * min(1f, dt * 1.1f); if (abs(widening - shownReveal) < .0004f) { shownReveal = widening; widening = 0f } }
        val goalDock = (if (!upright) 58 else if (s.state.road) (if (twoRows) 126 else 76) else if (twoRows) 158 else 108) * dp
        dock = if (dt == 0f || abs(goalDock - dock).let { it > 60 * dp || it < .4f }) goalDock else lerp(dock, goalDock, min(1f, dt * 5f))
        val held = cam.angle
        cam.w = width.toFloat(); cam.h = height.toFloat(); cam.upright = upright
        cam.oy = (top - dock) / 2; cam.reach = if (ride.live) ride.lens else finder.reach
        val r = shownReveal
        val base = if (cam.upright) min(cam.w / (840f * r + 70f), (cam.h - top - dock) / (1600f * r + 120f))
            else min(cam.w / (1600f * r + 120f), (cam.h - dock) / (840f * r + 70f))
        val intro = ((clock - unveil) / 1.1f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }
        // La camera ne se penche qu'une fois le decor construit.
        val set = solid && diorama?.let { it.stage.ready && it.prepare(s) } == true
        depth = (depth + dt * (if (set) 1.25f else -1.6f)).coerceIn(0f, 1f)
        val lean = if (leaning) 1f else if (diorama?.stage?.ready == true) ease(0f, 1f, depth) else 0f
        if (homing) { val k = min(1f, dt * 9f); yaw -= yaw * k; pitch += (Camera.TILT - pitch) * k; if (abs(yaw) < .002f && abs(pitch - Camera.TILT) < .002f) { yaw = 0f; pitch = Camera.TILT; homing = false } }
        cam.tilt = (if (ride.live) pitch else min(pitch, roof)) * lean
        // Les angles d'ecran gardes d'une image a l'autre tournent avec la vue.
        cam.yaw = yaw * lean
        (cam.angle - held).let { e -> if (e != 0f) { for (k in turns.keys.toList()) turns[k] = turns.getValue(k) - e; for (k in facing.keys.toList()) facing[k] = facing.getValue(k) - Math.toDegrees(e.toDouble()).toFloat(); heldA -= e } }
        if (lean == 0f && zoom < .8f) zoom = .8f
        // De biais, le premier plan grossit : on recule un peu pour tout garder.
        unit = base * (1.14f - .14f * intro) * (1f - .07f * lean); cam.scale = unit * zoom
        // La vue ne s'eloigne jamais de la ville : il en reste toujours une bonne part a l'ecran.
        val wide = cam.w / cam.scale / 2; val tall = (cam.h - top - dock) / cam.scale / 2; val slack = if (lean > 0f) 260f else 130f
        val rx = max(0f, 800f * r - if (upright) tall else wide) + slack; val ry = max(0f, 450f * r - if (upright) wide else tall) + slack
        panX = panX.coerceIn(-rx, rx); panY = panY.coerceIn(-ry, ry)
        cam.cx = s.land.center.x + panX
        cam.cy = s.land.center.y + panY
        val end = s.state.phase == Phase.OVER
        // La ville se fige, puis la camera part doucement vers le lieu perdu.
        if (end && fallAt > 0f) focus = max(focus, ease(.15f, 1.35f, clock - fallAt)) else focus += ((if (end) 1f else 0f) - focus) * min(1f, dt * 2.2f)
        if (end) s.fatalPos()?.let {
            cam.cx = lerp(cam.cx, it.x, focus); cam.cy = lerp(cam.cy, it.y, focus); cam.scale = lerp(cam.scale, base * 2.4f, focus)
        }
        if (depth > 0f && dt > 0f && pitch > Camera.TILT) roof += (cam.over() - roof) * min(1f, dt * 5f)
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
    /** Stations de la maquette, la nuit : des lanternes d'un jaune chaud. Le plan sombre garde ses stations claires. */
    internal val lantern get() = if (night < .5f) INK else mix(PAPER, GLOW, ease(.5f, .85f, night))
    internal var ground = 0

    // ================================================================ projection
    internal fun x(p: V2) = cam.sx(p)
    internal fun y(p: V2) = cam.sy(p)
    /** Le plan est cache sous la maquette : ses animations avancent, ses traces ne sont pas calcules. */
    internal var mute = false
    internal fun trace(pts: List<V2>, closed: Boolean): Path {
        path.rewind(); if (mute) return path
        for (i in pts.indices) { val p = pts[i]; if (i == 0) path.moveTo(x(p), y(p)) else path.lineTo(x(p), y(p)) }
        if (closed) path.close()
        return path
    }
    /**
     * Traces qui durent (rives, fleuves, collines, voies posees) : un seul objet par liste, en unites de monde. La carte graphique garde
     * alors ce qu'elle en a calcule d'une image a l'autre, au lieu de tout refaire soixante ou cent vingt fois par seconde.
     */
    internal class Kept(val open: Path, val shut: Path) { var at = 0 }
    private val kept = java.util.IdentityHashMap<List<V2>, Kept>()
    internal fun keep(pts: List<V2>) = kept.getOrPut(pts) {
        if (kept.size > 400) kept.values.removeAll { drawn - it.at > 240 }
        fun go(shut: Boolean) = Path().apply { for (i in pts.indices) { val p = pts[i]; if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; if (shut) close() }
        Kept(go(false), go(true)) }.also { it.at = drawn }
    private val flat get() = cam.tilt == 0f && cam.yaw == 0f
    /** Surface qui dure. */
    internal fun area(c: Canvas, pts: List<V2>, p: Paint) { if (mute) return; if (flat) { val k = keep(pts).shut; world(c) { c.drawPath(k, p) } } else { val w = p.strokeWidth; p.strokeWidth = w * cam.scale; c.drawPath(trace(pts, true), p); p.strokeWidth = w } }
    /** Trait dont la largeur est donnee en unites de monde. */
    internal fun band(c: Canvas, pts: List<V2>, w: Float) { if (mute) return
        val k = if (flat) kept[pts] else null
        if (k == null) { stroke.strokeWidth = w * cam.scale; c.drawPath(trace(pts, false), stroke) } else { k.at = drawn; stroke.strokeWidth = w; world(c) { c.drawPath(k.open, stroke) } } }
    /** Le meme trait sur la maquette : il suit l'autoroute ou le pont, au lieu de rester au sol dessous. */
    internal fun loft(c: Canvas, s: Sim, pts: List<V2>, w: Float) {
        val h = (if (depth > .5f) diorama?.loft(s, pts) else null) ?: return band(c, pts, w); if (mute) return
        path.rewind(); for (i in pts.indices) { val p = pts[i]; if (i == 0) path.moveTo(cam.sx(p, h[i]), cam.sy(p, h[i])) else path.lineTo(cam.sx(p, h[i]), cam.sy(p, h[i])) }
        stroke.strokeWidth = w * cam.scale; c.drawPath(path, stroke) }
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
    /** Inclinaison permise par le relief devant la camera. */
    private var roof = Camera.MOST
    internal var homing = false
    private var needle = 0f; private var lens = 0f; private var aside = 0f
    private var tappedAt = -9f; private var tappedX = 0f; private var tappedY = 0f
    internal fun beat() = conductor.beat()
    private var veil: LinearGradient? = null
    private var veilOf = 0
    private var seenAt = 0f
    private val glare2 = Paint()
    fun solid(on: Boolean) {
        if (on) diorama?.stage?.visibility = VISIBLE
        if (on && diorama == null) diorama = models()?.let { Diorama(this, it) }?.also { it.stage.ease(heat) } ?: return
        solid = on
    }
    /** Note qu'une maquette est a l'ecran, tant qu'elle y est (Store.deep). */
    internal var awake = false; private var sunk = false
    internal fun dive() { val b = awake && solid && !hidden && !demo; if (b != sunk) { sunk = b; store.deep = b } }
    /** Partie perdue : les anneaux des autres lieux se referment, celui de la cause reste seul. */
    private fun hush(s: Sim, p: V2) = if (s.state.phase != Phase.OVER || s.fatalPos()?.let { it.dist(p) < 30f } != false) 1f else 1f - ease(0f, .12f, focus)
    private fun scene(c: Canvas, s: Sim, ns: Long) {
        val d = diorama; dive()
        // Revenue au plan, la maquette ne garde ni ecran ni tampons.
        if (d != null && depth <= 0f && !solid && d.stage.visibility == VISIBLE) post { if (depth <= 0f && !solid) d.stage.visibility = INVISIBLE }
        if (d == null || depth <= 0f || !d.stage.ready || !d.prepare(s)) { drawWorld(c, s); return }
        // Le plan s'efface pendant que la camera s'incline ; ses animations continuent sans etre vues.
        val plan = 1f - ease(.05f, .5f, depth)
        if (plan > 0f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * plan).toInt()) else { c.save(); c.clipRect(0f, 0f, 0f, 0f) }
        mute = plan <= 0f; drawWorld(c, s); mute = false; c.restore()
        // Sous un menu installe, la derniere image reste : rien a recalculer.
        if (!hidden) seenAt = clock
        if (clock - seenAt < 1f && !forgotten(s, 20f)) { d.show(s); d.stage.draw(cam, ns) }
        if (plan > 0f || finder.k > .5f) return
        val low = height - dock - 46 * dp; val high = (if (upright) 150 else 135) * dp
        if (veil == null || veilOf != (ground * 31 + height) * 31 + dock.toInt()) { veilOf = (ground * 31 + height) * 31 + dock.toInt()
            veil = LinearGradient(0f, 0f, 0f, height.toFloat(), intArrayOf(alpha(ground, .9f), alpha(ground, 0f), alpha(ground, 0f), alpha(ground, .66f), alpha(ground, .92f)), floatArrayOf(0f, high / height, low / height, (height - dock + 6 * dp) / height, 1f), Shader.TileMode.CLAMP) }
        val bare = ease(0f, 1f, ride.clear)
        blush.above(c, s)
        if (s.land.hills.isNotEmpty()) buried(c, s, .7f)
        glare2.shader = veil; glare2.alpha = (255 * (1f - finder.k)).toInt(); c.drawRect(0f, 0f, width.toFloat(), low, glare2)
        if (bare < 1f) { glare2.alpha = (255 * (1f - finder.k) * (1f - bare)).toInt(); c.drawRect(0f, low, width.toFloat(), height.toFloat(), glare2) }
        if (s.state.road) {
            (drag as? Drag.Way)?.let { w -> if (moved) deck(c, held(s, w), 1f, .82f, bad = barred) }
            // Outil en main, les bouts des autoroutes se reprennent, comme sur le plan.
            if (gripK > .02f) for (k in s.state.highways) if ((drag as? Drag.Way)?.old != k || !moved) flown(s, k).pts.let { listOf(it.first(), it.last()) }.forEach { q -> fill.color = mix(LINE_COLORS[2], INK, .35f); c.drawCircle(x(q), y(q), 12f * cam.scale * gripK, fill); fill.color = PAPER; c.drawCircle(x(q), y(q), 6.5f * cam.scale * gripK, fill) }
            (drag as? Drag.Road)?.let { w -> val p = Cell.pos(w.way.last()); stroke.color = LINE_COLORS[0]; stroke.strokeWidth = 3f * cam.scale; c.drawCircle(x(p), y(p), (17f + 2f * sin(clock * 9f)) * cam.scale, stroke) }
            if (gridK > .02f) { stroke.color = alpha(ink, .3f * gridK); stroke.strokeWidth = 3f * cam.scale; c.drawPoints(dots2, stroke) }
            for (b in s.state.shops) if (b.overload > 0f && hush(s, b.body) > 0f) { val o = 47f * cam.scale * (1f + .05f * beat()) * hush(s, b.body); val px = x(b.body); val py = y(b.body)
                stroke.strokeWidth = 7f * cam.scale; stroke.color = alpha(ALERT, .22f * ease(0f, .012f, b.overload)); c.drawOval(px - o, py - o * .8f, px + o, py + o * .8f, stroke)
                stroke.strokeWidth = 5f * cam.scale; stroke.color = ALERT; c.drawArc(px - o, py - o * .8f, px + o, py + o * .8f, -90f, 360f * b.overload.coerceIn(0f, 1f), false, stroke) }
        } else { for (l in ghosts) { val z = 1f - (clock - l.t0) / .28f; stroke.color = l.color; band(c, l.pts, LINE_W * z * z) }; drawIdle(c, s); drawDrag(c, s) }
        if (s.state.road) habits.above(c, s)
        drawRings(c)
        s.state.fleet.firstOrNull { it.id == couple }?.let { t -> val p = carAt(s, t, 0).first; stroke.color = ink; stroke.strokeWidth = 3f * cam.scale; c.drawCircle(x(p), y(p) - 8f * cam.scale, (28f + 2f * sin(clock * 10f)) * cam.scale, stroke) }
        if (!s.state.road) { for (st in s.state.stations) if (st.overload > 0f && hush(s, st.pos) > 0f) alert(c, x(st.pos), y(st.pos), (if (st.hub) 46f else 38f) * cam.scale * hush(s, st.pos), st.overload); drawHeld(c, s) }
        (drag as? Drag.Plane)?.takeIf { moved }?.let { g -> s.state.fleet.firstOrNull { it.id == g.id } }?.let { drawPlane(c, s, it) }
        habits.drift(c, s)
    }
    internal fun drawWorld(c: Canvas, s: Sim) {
        // Clair reste clair, sombre reste sombre : seul le reglage decide, en fondu.
        val goal = if (dark && !finder.free) 1f else if (solid && depth > .3f && sim === s) nightAt(finder.hour(s)) else 0f
        night = if (clock - opened < .1f) goal else night + (goal - night) * min(1f, frame * 7f)
        val m = s.city.colors
        ground = mix(m.groundDay, m.groundNight, night); if (!s.state.road) queues.tick(s)
        val water = mix(m.waterDay, m.waterNight, night)
        waterNow = water
        c.drawColor(ground)
        if (mute && s.state.road) { quiet(s); return }
        
        for (l in s.land.open) { fill.color = water; area(c, l, fill) }
        for (r in s.land.rivers) { stroke.color = water; keep(r.open); band(c, r.open, r.width) }
        if (gala && !mute) bouquets(c, s)
        if (s.state.road) { drawTown(c, s); return }
        // Ponts : l'eau s'ecarte de part et d'autre de la voie.
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.color = ground
        drawWater(c, s)
        drawCruise(c, s); stroke.strokeCap = Paint.Cap.BUTT; stroke.color = ground
        for (l in s.state.network) for (w in l.wet) { keep(w); band(c, w, LINE_W + 10f) }
        stroke.strokeCap = Paint.Cap.ROUND
        if (mute) { walks.removeAll { clock >= it.t1 }; drawLines(c, s, false); drawHills(c, s); drawLines(c, s, true); drawHandles(c, s); return }
        drawRunways(c, s)
        blush.halo(c, s)
        drawLines(c, s, false); drawHills(c, s); drawLines(c, s, true)
        drawHandles(c, s)
        drawDrag(c, s)
        drawRings(c)
        for (st in s.state.stations) drawStation(c, st)
        // Sous une colline, la rame disparait : le relief decoupe son dessin.
        var holes: List<Path>? = null
        for (t in s.state.fleet) if (laid(t.line) && !lofty(t.line)) {
            val near = s.line(t.line)?.dug?.any { it.isNotEmpty() } == true && (0 until t.cars).any { s.land.hill(carAt(s, t, it).first, 34f) }
            if (near) { c.save(); for (h in holes ?: s.land.hills.map { Path(trace(it, true)) }.also { holes = it }) c.clipOutPath(h) }
            for (k in t.cars - 1 downTo 0) { val (p, d) = carAt(s, t, k); drawCar(c, t, k, p, d) }
            if (near) c.restore()
        }
        for (t in s.state.fleet) if (t.line == MONO) for (k in t.cars - 1 downTo 0) { val (p, d) = carAt(s, t, k); drawCar(c, t, k, p, d) }
        for (t in s.state.fleet) if (t.line == SEA) drawBoat(c, s, t)
        for (t in s.state.fleet) if (t.line == BLIMP) drawBlimp(c, s, t) else if (t.line == BALLOON) drawBalloon(c, s, t) else if (hangs(t.line) || t.line == KITE) carAt(s, t, 0).let { (p, d) -> drawCar(c, t, 0, p, d) }
        drawWind(c, s)
        drawIdle(c, s)
        for (st in s.state.stations) drawQueue(c, st)
        drawWalks(c, s)
        for (t in s.state.fleet) if (flies(t.line)) drawPlane(c, s, t)
        drawHeld(c, s)
    }

    /** Ville du jeu de routes, du sol vers le ciel : ponts, chaussee, collines, maisons, voitures, autoroutes. */
    /** Plan de la ville cache sous la maquette : seuls avancent les etats que la 3D lit (naissances, orientations, demandes). */
    private fun quiet(s: Sim) {
        val g = s.state
        fun first(m: HashMap<Int, Float>, k: Int) { if (k !in m) m[k] = if (clock - opened < .1f) -9f else clock }
        grain()
        if (laidAt != s.net.version) { laidAt = s.net.version; val now = g.roads.toHashSet(); laid.keys.retainAll(now); scraps.clear(); for (k in now) first(laid, k) }
        for (n in g.rounds) first(roundAt, n)
        for (n in g.lights) first(roundAt, -n)
        for (h in g.houses) { first(births, h.id); face(h) }
        for (b in g.shops) { first(births, b.id); demand(b.id, b.pins) }
        
        ways(s); for (k in g.highways) first(wayAt, k)
        pinFlies.removeAll { clock >= it.t1 }
    }
    private var laidAt = -1
    internal fun drawTown(c: Canvas, s: Sim) {
        drawGrove(c, s)
        blush.halo(c, s); c.save(); habits.open(c, s); streets.draw(c, s); c.restore(); habits.over(c, s); blush.ground(c)
        drawHills(c, s); habits.climb(c, s)
        drawHomes(c, s)
        fun up(k: Car) = !k.stopped && k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1])
        streets.lights(c, s)
        for (k in s.state.cars) if (!s.atHome(k) && !up(k)) { if (k.bike) habits.bike(c, s, k) else drawAuto(c, s, k) }
        habits.walkers(c, s)
        // Une voiture rentre sous son toit.
        for (h in s.state.houses) drawHouse(c, h)
        drawHighways(c, s)
        // La maison au bout d'une bretelle reste visible.
        for (h in s.state.houses) if (s.net.landing(h.cell)) drawHouse(c, h)
        blush.sky(c)
        for (k in s.state.cars) if (up(k)) drawAuto(c, s, k)
        habits.crowds(c, s); drawRings(c)
        drawPins(c, s); habits.sky(c, s)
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
    private var wished = -1
    /** Troncon que le doigt ecarte. */
    internal var pulled: Pair<Int, Int>? = null
    internal fun held(l: Line, key: Pair<Int, Int>) = (drag as? Drag.Seg)?.let { it.line == l.id && (it.a to it.b == key || it.b to it.a == key) } ?: false

    /** Troncon lache : il revient en place comme une corde. */
    internal fun snap(s: Sim, g: Drag.Seg) {
        val l = s.line(g.line) ?: return
        val k = skins[l.id]?.takeIf { it.src.size == l.tracks.size } ?: return
        if (sketched.size < 2) return
        val pts = sketched[0] + sketched[1].reversed()
        val from = k.keys.mapIndexed { i, key -> resample(if (key == g.a to g.b) pts else if (key == g.b to g.a) pts.reversed() else shown(k, i)) }
        skins[l.id] = Skin(l.tracks, k.keys, from, l.tracks.map { resample(it.pts) }, k.fresh.map { false }, clock)
    }

    internal fun shown(k: Skin, i: Int): List<V2> {
        val a = k.from[i]; val x = (clock - k.t0) / .34f
        if (a == null || x >= 1f) return k.src[i].pts.also { keep(it) }
        val b = k.to[i]!!; val e = spring(x)
        return List(a.size) { V2(lerp(a[it].x, b[it].x, e), lerp(a[it].y, b[it].y, e)) }
    }

    /** Pistes telles qu'on les voit : quand une voie les gene, elles pivotent en douceur vers leur nouvelle place. */
    private val fields = HashMap<Int, Sim.Field>()
    internal fun field(s: Sim, x: Station) = fields.getOrPut(x.id) { s.field(x) }
    private fun swing(s: Sim) {
        for (x in s.state.stations) if (x.air) {
            val o = field(s, x); val f = s.field(x)
            val turn = atan2(o.axis.x * f.axis.y - o.axis.y * f.axis.x, o.axis.x * f.axis.x + o.axis.y * f.axis.y).let { if (it > PI / 2) it - PI.toFloat() else if (it < -PI / 2) it + PI.toFloat() else it }
            if (abs(turn) < .01f && o.mid.dist(f.mid) + o.hall.dist(f.hall) < 1f) { fields[x.id] = f; continue }
            val k = min(1f, frame * 7f); fields[x.id] = Sim.Field(o.mid + (f.mid - o.mid) * k, o.axis.rot(turn * k), o.hall + (f.hall - o.hall) * k)
        }
    }
    /** Piste sous une station qui a son aeroport, ou a cote d'elle. */
    internal val airAt = HashMap<Int, Float>()
    /** Apparition d'une grande gare, d'un aeroport : la meme en plan et en maquette, comptee des la premiere image. */
    internal fun crowned(st: Station) = if (st.hub) spring((clock - hubAt.getOrPut(st.id) { if (clock - opened < .1f) -9f else clock }) / .45f) else 0f
    /** Un port qui pousse, de la berge a l'eau, sur le plan comme en maquette. */
    internal fun docked(st: Station) = spring((clock - airAt.getOrPut(-st.id) { if (clock - opened < .1f) -9f else clock }) / .5f)
    internal fun landed(st: Station) = spring((clock - airAt.getOrPut(st.id) { if (clock - opened < .1f) -9f else clock }) / .5f)
    internal fun drawRunways(c: Canvas, s: Sim) {
        for (st in s.state.stations) if (st.air) {
            val k = landed(st)
            val f = field(s, st); val d = f.axis; val o = f.mid
            stroke.strokeCap = Paint.Cap.BUTT
            stroke.color = mix(ground, ink, .24f); band(c, listOf(o - d * (84f * k), o + d * (84f * k)), 22f)
            stroke.color = ground
            for (i in if (o.dist(st.pos) > 40f) intArrayOf(-4, -3, -2, -1, 0, 1, 2, 3, 4) else intArrayOf(-4, -3, -2, 2, 3, 4)) band(c, listOf(o + d * ((i * 17f - 4f) * k), o + d * ((i * 17f + 4f) * k)), 3f)
            // Aerogare : une porte par liaison, de la couleur de l'avion qui y va.
            val m = f.hall; val n = (o - m).unit(); val gates = s.state.network.filter { it.mode == Mode.AVION && st.id in it.stops }
            val half = max(20f, gates.size * 8f + 6f) * k
            stroke.color = alpha(INK, .14f); band(c, listOf(m - d * half + V2(3f, 4f), m + d * half + V2(3f, 4f)), 20f)
            stroke.color = mix(ground, ink, .8f); band(c, listOf(m - d * half, m + d * half), 18f)
            stroke.color = mix(ground, ink, .55f); band(c, listOf(m - d * (half - 3f) - n * 5f, m + d * (half - 3f) - n * 5f), 3f)
            gates.forEachIndexed { i, l -> val q = m + d * ((i - (gates.size - 1) / 2f) * 15f) + n * 8f; stroke.color = hueOf(l.id); band(c, listOf(q, q + n * (9f * k)), 9f) }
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
    internal val roadFill get() = streets.tar
    internal val roadEdge get() = streets.curb

    internal fun grain() {
        gridK += ((if (drag is Drag.Road || drag is Drag.Way || drag == Drag.Dig) 1f else 0f) - gridK) * min(1f, frame * 10f)
        if (!mute || gridK > .02f) for (i in 0 until DOTS.size / 2) { val p = V2(DOTS[2 * i], DOTS[2 * i + 1]); dots2[2 * i] = x(p); dots2[2 * i + 1] = y(p) }
    }
    /** Trame discrete, plus marquee pendant qu'on trace. */
    internal fun trame(c: Canvas) {
        if (demo) return
        grain(); stroke.color = alpha(ink, .07f + .2f * gridK); stroke.strokeWidth = (3f + gridK) * cam.scale; stroke.strokeCap = Paint.Cap.ROUND
        c.drawPoints(dots2, stroke)
    }
    internal val streets = Pavement(this)
    internal fun roundsOf(c: Canvas, s: Sim) {
        val g = s.state
        // Ronds-points.
        for (n in g.rounds) {
            val p = Cell.pos(n); val z = spring((clock - roundAt.getOrPut(n) { if (clock - opened < .1f) -9f else clock }) / .4f) * cam.scale
            fill.color = roadEdge; c.drawCircle(x(p), y(p), 30f * z, fill); fill.color = roadFill; c.drawCircle(x(p), y(p), 27.5f * z, fill)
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
    private var groveOf = -1L
    private val rooted = BooleanArray(150)
    private val leafy = FloatArray(150)
    internal fun drawGrove(c: Canvas, s: Sim) {
        val fresh = groveOf != s.state.layout
        if (fresh) { groveOf = s.state.layout; groveKey = -1; val r = kotlin.random.Random(s.state.layout); grove = List(150) { V2(r.nextFloat() * WORLD_W, r.nextFloat() * WORLD_H) to 7f + r.nextFloat() * 8f } }
        val key = s.net.version * 100 + s.state.houses.size + s.state.shops.size * 7
        if (key != groveKey) {
            groveKey = key
            for ((i, t) in grove.withIndex()) { val p = t.first
                rooted[i] = !s.land.water(p, 16f) && !s.land.hill(p, 14f) && s.net.nodes.none { Cell.pos(it).dist(p) < 36f } && s.state.houses.none { it.pos.dist(p) < 34f } && s.state.shops.none { it.body.dist(p) < 66f || it.pos.dist(p) < 50f } }
        }
        val u = cam.scale; val film = poster; val e = season(s); val green = mix(ground, LEAF, .42f)
        for ((i, t) in grove.withIndex()) { val (p, r) = t; val a = x(p); val b = y(p); val m = r * u
            // Rien ne pousse sous le nom, le compte et les boutons.
            val bare = if (film != null) film.bare(b, m) else if (demo) if (upright) b > cam.h * .53f else a < cam.w * .42f
                else b > cam.h - dock - m || b < 58 * dp + m && (upright || a < side + 170 * dp || a > cam.w - side - 250 * dp)
            val goal = if (rooted[i] && !bare) 1f else 0f
            leafy[i] = if (fresh) goal else leafy[i] + (goal - leafy[i]) * min(1f, frame * 7f)
            if (leafy[i] < .02f) continue
            val z = m * leafy[i] * (1f + .03f * sin(clock * 1.3f + p.x))
            // Les arbres du plan suivent aussi la saison, chacun a son heure.
            var leaf = green
            if (e.bloom > 0f && i % 3 == 0) leaf = mix(leaf, mix(ground, 0xFFDC93A2.toInt(), .5f), e.bloom)
            if (e.gold > 0f) leaf = mix(leaf, mix(ground, FALL[i % 3], .5f), (e.gold * 1.5f - i % 7 / 14f).coerceIn(0f, 1f))
            if (e.snow > 0f) leaf = mix(leaf, mix(ground, 0xFF9FB4C0.toInt(), .3f), e.snow)
            fill.color = alpha(INK, .1f); c.drawCircle(a + 3f * u, b + 4f * u, z, fill); fill.color = leaf; c.drawCircle(a, b, z, fill); fill.color = mix(leaf, PAPER, .09f + .5f * e.snow); c.drawCircle(a - z * .16f, b - z * .18f, z * .7f, fill) }
    }

    /** Courbes de niveau de chaque colline. */
    private var mounds = emptyList<List<List<V2>>>(); private var moundsOf: Terrain? = null
    /** Trace enfoui, en pointilles a la surface : on voit quelle voie sort ou, a plat comme en relief. */
    private fun buried(c: Canvas, s: Sim, k: Float = 1f) {
        for (l in s.state.network) for ((i, runs) in l.dug.withIndex()) { val t = l.tracks.getOrNull(i) ?: continue
            fill.color = alpha(mix(tint(l.id), ground, .12f), k); for ((a, b) in runs) { var m = a + 12f; while (m < b - 8f) { val q = t.at(m); c.drawCircle(x(q), y(q), 2.7f * cam.scale, fill); m += 11f } } }
        stroke.color = alpha(ink, .35f * k); for (w in dig(s).dashes) band(c, w, 4f)
    }
    /** Tunnels des rues : tirets a la surface, bouches et leur ombre. Le relief n'est sonde que lorsque le reseau change. */
    private class Dig(val net: Any, val land: Any, val version: Int, val dashes: List<List<V2>>, val arches: List<Pair<List<V2>, List<V2>>>)
    private var dug: Dig? = null
    private fun dig(s: Sim): Dig = dug?.takeIf { it.net === s.net && it.land === s.land && it.version == s.net.version } ?: run {
        val dashes = ArrayList<List<V2>>(); val arches = ArrayList<Pair<List<V2>, List<V2>>>()
        for (e in s.net.dug) { val (i, j) = Cell.ends(e); val a = Cell.pos(i); val b = Cell.pos(j); val n = (b - a).unit()
            for (t in 1..5 step 2) { val q = a + (b - a) * (t / 6f); if (s.land.hill(q)) dashes += listOf(q - n * 2.5f, q + n * 2.5f) }
            val high = s.land.hill(a); if (high == s.land.hill(b)) continue
            val q = (0..12).map { a + (b - a) * (it / 12f) }.first { s.land.hill(it) != high }; val o = q + if (high) n * 3f else n * -3f
            arches += listOf(q - n.perp() * 20f, q + n.perp() * 20f) to listOf(o - n.perp() * 13f, o + n.perp() * 13f) }
        Dig(s.net, s.land, s.net.version, dashes, arches).also { dug = it }
    }
    /** Collines : la chaussee passe dessous, entre deux voutes. */
    internal fun drawHills(c: Canvas, s: Sim) {
        if (s.land.hills.isEmpty()) return
        val body = mix(ground, MOSS, .5f)
        if (moundsOf !== s.land) { moundsOf = s.land; mounds = s.land.hills.map { h -> val m = V2(h.map { it.x }.average().toFloat(), h.map { it.y }.average().toFloat()); (0..2).map { i -> val k = 1f - .27f * i; h.map { m + (it - m) * k } } } }
        for (h in mounds) {
            c.save(); c.translate(5f * cam.scale, 7f * cam.scale); fill.color = alpha(INK, .14f); area(c, h[0], fill); c.restore()
            for (i in 0..2) { fill.color = mix(body, PAPER, lerp(.16f, .06f, night) * i); area(c, h[i], fill) }
        }
        buried(c, s)
        // Voies ferrees : une bouche a chaque bout.
        for (l in s.state.network) for ((i, runs) in l.dug.withIndex()) { val t = l.tracks.getOrNull(i) ?: continue
            for ((a, b) in runs) {
                stroke.strokeCap = Paint.Cap.BUTT
                for ((o, way) in listOf(a to 1f, b to -1f)) { if (o < 2f || o > t.length - 2f) continue; val q = t.at(o); val n = t.dir(o) * way; val z = if (hauls(l.id)) 18f else 14f
                    stroke.color = mix(ground, ink, .75f); band(c, listOf(q - n.perp() * z, q + n.perp() * z), 9f)
                    stroke.color = INK; band(c, listOf(q + n * 3f - n.perp() * (z - 5f), q + n * 3f + n.perp() * (z - 5f)), 7f) }
                stroke.strokeCap = Paint.Cap.ROUND
            } }
        stroke.strokeCap = Paint.Cap.BUTT
        for ((arch, dark) in dig(s).arches) { stroke.color = mix(ground, ink, .75f); band(c, arch, 12f); stroke.color = INK; band(c, dark, 9f) }
        stroke.strokeCap = Paint.Cap.ROUND
    }

    // ---------------------------------------------------------------- quartiers
    internal fun townColor(k: Int) = mix(if (k == CAB) Habits.CABS else LINE_COLORS[Sim.TOWN[k]], PAPER, .12f * night)
    internal val pinAt = HashMap<Int, Float>()
    internal val pinSeen = HashMap<Int, Int>()
    internal fun block(c: Canvas, px: Float, py: Float, h: Float, r: Float, col: Int) { fill.color = col; c.drawRoundRect(px - h, py - h, px + h, py + h, r, r, fill) }

    internal fun drawHomes(c: Canvas, s: Sim) {
        drawShops(c, s)
    }
    internal val facing = HashMap<Int, Float>()
    /** Orientation d'une maison : quand la route change de cote, elle tourne par le plus court. */
    internal fun face(h: House): Float {
        val to = (sim?.net?.around(h.cell)?.firstOrNull()?.let { Cell.pos(it) - h.pos })?.let { cam.turn(it) }
        val goal = if (to != null) Math.toDegrees(atan2(to.y, to.x).toDouble()).toFloat() else (h.id % 4) * 90f
        val was = facing[h.id] ?: goal
        return (was + ((goal - was + 540f).mod(360f) - 180f) * min(1f, frame * 12f)).also { facing[h.id] = it }
    }
    internal fun drawHouse(c: Canvas, h: House) {
        val u = cam.scale
        run {
            val born = births.getOrPut(h.id) { if (clock - opened < .1f) -9f else clock }
            if (clock < born) return
            // La maison sursaute quand on la touche.
            var z = spring((clock - born) / .5f) * u; for (e in hits) if (e.station == h.id) z *= 1f + e.amp * bounce(clock - e.t0)
            if (z <= 0f) return
            val px = x(h.pos); val py = y(h.pos); val col = townColor(h.color)
            // Les voitures rentrees attendent de part et d'autre de la porte : d'un coup d'oeil, ce qui reste pour repondre.
            sim?.let { s -> var i = 0; for (k in s.state.cars) { if (k.home != h.id || k.bike) continue; if (i == 2) break; val e = if (i++ == 0) -1 else 1
                val b = berth(s, k); if (b < .02f) continue
                val w = z * .62f * b; c.save(); c.translate(px, py); c.rotate(face(h)); c.translate(17f * z, e * 12.6f * z)
                fill.color = alpha(INK, .2f); c.drawRoundRect(-9.5f * w, -4.5f * w, 11f * w, 8f * w, 4f * w, 4f * w, fill); fill.color = mix(col, INK, .3f); c.drawRoundRect(-10.5f * w, -6.2f * w, 10.5f * w, 6.2f * w, 4.2f * w, 4.2f * w, fill)
                fill.color = col; c.drawRoundRect(-9.4f * w, -5.1f * w, 9.4f * w, 5.1f * w, 3.4f * w, 3.4f * w, fill); fill.color = mix(INK, col, .15f); c.drawRoundRect(2.4f * w, -4.1f * w, 5.6f * w, 4.1f * w, 1.2f * w, 1.2f * w, fill); c.restore() } }
            // Vue d'en haut : quatre pans autour du faitage, eclaires du meme cote, la facade vers sa route.
            roof(c, px, py, face(h), z, col, if (h.color != CAB) null else { -> fill.color = PAPER; c.drawRect(-12f * z, -3.2f * z, 12f * z, 3.2f * z, fill); habits.checker(c, -12f * z, -3.2f * z, 12f * z, 8, 3.2f * z) })
        }
    }
    private val berths = HashMap<Int, Float>()
    /** Voiture garee devant chez elle : 1 ; en route : 0. */
    internal fun berth(s: Sim, k: Car): Float { val goal = if (s.atHome(k)) 1f else 0f; return (berths[k.id] ?: goal).let { it + (goal - it) * min(1f, frame * 9f) }.also { berths[k.id] = it } }
    /** Maisons qu'aucune rue ne mene a leur couleur : passe un moment, un anneau bat doucement autour. */
    private var strays = emptyList<House>(); private var straysOf = -1L; private var idle = emptyList<Shop>(); private var idleOf = -1L
    private fun drawStrays(c: Canvas, s: Sim) {
        if (demo) return; val g = s.state; val key = s.net.version * 65536L + g.houses.size * 64 + g.shops.size
        if (key != straysOf) { straysOf = key; val was = strays; strays = g.houses.filter { h -> g.shops.any { it.color == h.color || h.color == CAB } && g.shops.none { (it.color == h.color || h.color == CAB) && s.net.length(h.cell, it.cell) < 1e8f } }
            // Reliee : l'anneau rouge s'ouvre en une onde a sa couleur.
            for (h in was) if (g.time - h.born > 12f && h !in strays) rings += Ring(h.pos, clock, townColor(h.color), 60f) }
        if (idleOf != key) { idleOf = key; val was = idle; idle = g.shops.filter { b -> g.houses.any { it.color == b.color } && g.houses.none { (it.color == b.color || it.color == CAB) && s.net.length(it.cell, b.cell) < 1e8f } }
            for (b in was) if (g.time - b.born > 12f && b !in idle) rings += Ring(b.body, clock, townColor(b.color), 90f) }
        for (b in idle) { val a = g.time - b.born - 12f; if (a <= 0f || b.overload > 0f) continue; val q = .5f + .5f * sin(clock * 3.2f + b.id)
            stroke.color = alpha(ALERT, min(1f, a) * (.35f + .4f * q)); stroke.strokeWidth = 2.2f * dp; c.drawCircle(x(b.body), y(b.body), (50f + 2.5f * q) * cam.scale, stroke) }
        for (h in strays) { val a = g.time - h.born - 12f; if (a <= 0f) continue; val q = .5f + .5f * sin(clock * 3.2f + h.id)
            stroke.color = alpha(ALERT, min(1f, a) * (.35f + .4f * q)); stroke.strokeWidth = 2.2f * dp; c.drawCircle(x(h.pos), y(h.pos), (25f + 2.5f * q) * cam.scale, stroke) }
    }
    /** Toit d'une maison ; over : ce qui se pose sur le faitage. */
    internal fun roof(c: Canvas, px: Float, py: Float, a: Float, z: Float, col: Int, over: (() -> Unit)? = null) {
        fun slab(m: Float, color: Int) { fill.color = color; c.drawRoundRect((-12f - m) * z, (-15f - m) * z, (12f + m) * z, (15f + m) * z, (1.5f + m) * z, (1.5f + m) * z, fill) }
        c.save(); c.translate(px + 4f * z, py + 5f * z); c.rotate(a); slab(0f, alpha(INK, .2f)); c.restore()
        c.save(); c.translate(px, py); c.rotate(a)
        slab(2.2f, ground); c.save(); c.scale(z, z)
        for (i in 0..3) { val lit = cos(Math.toRadians((a + 90f * i + 125f).toDouble())).toFloat(); fill.color = if (lit > 0) mix(col, PAPER, .26f * lit) else mix(col, INK, -.3f * lit); c.drawPath(ROOF[i], fill) }
        c.restore()
        // Garage de taxis : une bande de damier.
        over?.invoke()
        c.restore()
    }
    internal fun drawShops(c: Canvas, s: Sim) {
        val u = cam.scale
        for (b in s.state.shops) {
            val born = births.getOrPut(b.id) { if (clock - opened < .1f) -9f else clock }
            if (clock < born) continue
            var z = spring((clock - born) / .55f) * u; for (e in hits) if (e.station == b.id) z *= 1f + e.amp * bounce(clock - e.t0)
            val px = x(b.body); val py = y(b.body); val col = townColor(b.color)
            tower(c, px, py, z, col)
        }
    }
    internal fun tower(c: Canvas, px: Float, py: Float, z: Float, col: Int) {
        block(c, px + 6f * z, py + 8f * z, 32f * z, 8f * z, alpha(INK, .16f))
        block(c, px, py, 35f * z, 10f * z, ground)
        block(c, px, py, 32.5f * z, 8f * z, mix(col, INK, .25f))
        block(c, px, py - 3f * z, 28f * z, 6f * z, col)
    }

    /** Demandes en attente sur le toit, et l'alerte qui fait le tour du batiment. */
    internal class PinFly(val shop: Int, val car: Int, val t0: Float, val t1: Float)
    internal val pinFlies = ArrayList<PinFly>()
    internal fun pinSpot(b: Shop, i: Int): V2 = V2(x(b.body) + (i % 4 - 1.5f) * 12.5f * cam.scale, y(b.body) + (-15f + (i / 4) * 12.5f) * cam.scale)
    /** Une demande de plus : elle apparait en rebondissant. */
    internal fun demand(id: Int, n: Int) {
        if (n > (pinSeen[id] ?: 0) && clock - opened > .1f) pinAt[id] = clock
        pinSeen[id] = n
    }
    internal fun drawPins(c: Canvas, s: Sim) {
        val u = cam.scale
        for (b in s.state.shops) {
            demand(b.id, b.pins)
            for (i in 0 until min(16, b.pins)) {
                val p = pinSpot(b, i)
                val z = if (i == b.pins - 1) spring((clock - (pinAt[b.id] ?: -9f)) / .35f) else 1f
                fill.color = if (i >= Sim.SHOP_ROOM) INK else PAPER; c.drawCircle(p.x, p.y, 4.7f * u * z, fill)
            }
            if (b.overload > 0f) {
                val o = 47f * u * (1f + .05f * conductor.beat()); val px = x(b.body); val py = y(b.body)
                stroke.strokeWidth = 7f * u; stroke.color = alpha(ALERT, .22f * ease(0f, .012f, b.overload)); c.drawCircle(px, py, o, stroke)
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

    /** Hauteur d'une voiture sur son autoroute, de 0 a 1 ; 0 dans la rue. */
    internal fun aloft(s: Sim, k: Car): Float { if (k.stopped || k.i + 1 >= k.way.size) return 0f; val a = k.way[k.i]; val b = k.way[k.i + 1]; return if (s.net.fast(a, b)) high(s.net.seen(k), s.net.span(a, b)) else 0f }
    internal fun drawAuto(c: Canvas, s: Sim, k: Car) {
        val p = poses[k.id] ?: return
        // Sous la colline, on ne la voit plus.
        if (s.land.hill(p) && !(k.i + 1 < k.way.size && (s.net.fast(k.way[k.i], k.way[k.i + 1]) || Cell.key(k.way[k.i], k.way[k.i + 1]) in s.net.climbs))) return
        val u = .92f * cam.scale * (if (k.stopped || k.i > 0 || k.loaded) 1f else min(1f, .35f + k.s / 22f)) * (1f + .1f * aloft(s, k))
        val col = townColor(s.house(k.home)?.color ?: return)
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
        val cab = s.house(k.home)?.color == CAB
        if (cab) for (e in intArrayOf(-1, 1)) habits.checker(c, -9f * u, (if (e < 0) -5f else 2.6f) * u, 9f * u, 9, 1.2f * u)
        if (k.loaded && pinFlies.none { it.car == k.id }) { if (cab) { fill.color = INK; c.drawCircle(-1.6f * u, 0f, 4.2f * u, fill) }; fill.color = PAPER; c.drawCircle(-1.6f * u, 0f, 3.6f * u, fill) }
        c.restore()
    }

    // ---------------------------------------------------------------- autoroutes
    internal val wayAt = HashMap<Int, Float>()
    /** Rampe d'une autoroute longue de l : elle monte sur cette distance, puis court a plat. */
    internal fun slant(l: Float) = Flyover.slant(l)
    /** Hauteur a la distance m de son depart, de 0 au sol a 1 tout en haut. */
    internal fun high(m: Float, l: Float) = Flyover.high(m, l)
    /** Autoroute vue d'en haut : la rue devient bretelle, s'elargit en montant, et son ombre s'ecarte avec elle. */
    internal fun deck(c: Canvas, t: Track, k: Float, ghost: Float = 1f, tier: Int = 0, bad: Boolean = false) {
        if (mute) return
        val u = cam.scale; val l = t.length
        // Encore au bout du doigt : l'ouvrage entier, bretelles comprises, d'une seule transparence.
        if (ghost < 1f) { val z = c.saveLayerAlpha(null, (ghost * 255).toInt()); for ((col, w) in listOf(roadEdge to 27f, roadFill to 23f)) for (q in 0..1) { stroke.strokeCap = Paint.Cap.ROUND; stroke.color = col; band(c, (0..4).map { t.at(min(l, SEAM + 3f) * it / 4f).let { p -> if (q == 0) p else t.at(l - min(l, SEAM + 3f) * it / 4f) } }, w) }
            deck(c, t, k, 1f, tier, bad); c.restoreToCount(z); return }
        val end = lerp(SEAM, l - SEAM, k); if (end - SEAM < 4f) return
        val n = max(2, ((end - SEAM) / 6f).toInt()); val at = Array(n + 1) { t.at(lerp(SEAM, end, it / n.toFloat())) }; val h = FloatArray(n + 1) { high(lerp(SEAM, end, it / n.toFloat()), l) }
        val out = Array(n + 1) { (at[min(n, it + 1)] - at[max(0, it - 1)]).unit().perp() }
        fun side(low: Float, top: Float, dx: Float, dy: Float, col: Int) {
            path.rewind()
            for (e in 0..1) for (j in 0..n) { val i = if (e == 0) j else n - j; val p = at[i] + out[i] * (lerp(low, top, h[i]) * (1 - 2 * e)); val a = x(p) + dx * h[i] * u; val b = y(p) + dy * h[i] * u; if (e == 0 && j == 0) path.moveTo(a, b) else path.lineTo(a, b) }
            path.close(); fill.color = col; c.drawPath(path, fill)
        }
        val base = if (bad) ALERT else LINE_COLORS[2]; val rim = mix(base, INK, .35f)
        side(13f, 15f, 7f + 4f * tier, 17f + 9f * tier, alpha(INK, .17f * ghost))
        stroke.strokeCap = Paint.Cap.BUTT; stroke.color = alpha(mix(base, INK, .55f), ghost)
        var m = SEAM + 40f; while (m < end - 30f) { if (high(m, l) > .75f) { val q = t.at(m); val d = t.dir(m).perp() * 19f; band(c, listOf(q - d, q + d), 7f) }; m += 78f }
        // A chaque bout, la rue prend peu a peu la couleur de l'autoroute.
        val nf = min(n / 3, (34f / ((end - SEAM) / n)).roundToInt()); val tail = if (k >= 1f) nf else 0
        fun strip(i0: Int, i1: Int, low: Float, top: Float, more: Float) {
            path.rewind()
            for (e in 0..1) for (j in i0..i1) { val i = if (e == 0) j else i0 + i1 - j; val slip = if (i == i0 && i0 == 0 || i == i0 && i0 == n - tail) -more else if (i == i1 && (i1 == n || i1 == nf)) more else 0f
                val p = at[i] + out[i] * (lerp(low, top, h[i]) * (1 - 2 * e)) + out[i].perp() * -slip; if (e == 0 && j == i0) path.moveTo(x(p), y(p)) else path.lineTo(x(p), y(p)) }
            path.close(); c.drawPath(path, fill)
        }
        fun coat(low: Float, top: Float, col: Int, road: Int, more: Float) {
            fill.color = alpha(col, ghost); strip(nf, n - tail, low, top, 0f)
            for (e in 0..1) { if (e == 0 && nf == 0 || e == 1 && tail == 0) continue
                val i = if (e == 0) 0 else n; val j = if (e == 0) nf else n - tail
                fill.color = alpha(INK, ghost); fill.shader = LinearGradient(x(at[i]), y(at[i]), x(at[j]), y(at[j]), road, col, Shader.TileMode.CLAMP)
                if (e == 0) strip(0, nf, low, top, more) else strip(n - tail, n, low, top, more); fill.shader = null }
        }
        coat(13.6f, 16.5f, rim, roadEdge, .6f); coat(11.5f, 13f, base, roadFill, 2f)
        stroke.color = alpha(PAPER, ghost); m = SEAM + 9f
        while (m < end - 10f) { band(c, listOf(t.at(m), t.at(m + 5f), t.at(min(end, m + 10f))), 2.2f); m += 22f }
        stroke.strokeCap = Paint.Cap.ROUND
        // Outil en main, ses deux bouts se reprennent.
        if (gripK > .02f) for (q in listOf(t.pts.first(), t.at(if (k >= 1f) l else end))) { fill.color = alpha(rim, ghost); c.drawCircle(x(q), y(q), 12f * u * gripK, fill); fill.color = alpha(PAPER, ghost); c.drawCircle(x(q), y(q), 6.5f * u * gripK, fill) }
    }
    private var gripK = 0f
    /** Trace montre : quand une rue se branche ou s'en va, l'autoroute glisse vers sa nouvelle courbe. */
    private class Sweep(val to: Track, val from: Track?, val t0: Float)
    private val sweeps = HashMap<Int, Sweep>()
    private fun swept(e: Sweep): Track { val x = ease(0f, .32f, clock - e.t0); if (e.from == null || x >= 1f) return e.to
        return Track((0..40).map { val k = it / 40f; val a = e.from.at(e.from.length * k); a + (e.to.at(e.to.length * k) - a) * x }) }
    internal fun flown(s: Sim, k: Int): Track { val (a, b) = Cell.ends(k); val t = s.net.fly(a, b); val was = sweeps[k]
        if (was == null || was.to !== t) sweeps[k] = if (was != null && was.to.pts == t.pts) Sweep(t, was.from, was.t0) else Sweep(t, was?.let(::swept), clock)
        return swept(sweeps.getValue(k)) }
    /** Forme montree sous le doigt : quand le trace change d'avis, la courbe y va en souplesse. */
    private var loose: Array<V2>? = null; private var looseAt = -9f
    private fun settle(t: Track): Track {
        val a = t.pts.first(); val b = t.pts.last(); val n = 40; val was = loose.takeIf { clock - looseAt < .1f }; val k = min(1f, frame * 13f)
        if (clock != looseAt || was == null) { loose = Array(n + 1) { i -> val e = t.at(t.length * i / n) - (a + (b - a) * (i / n.toFloat())); was?.let { o -> o[i] + (e - o[i]) * k } ?: e }; looseAt = clock }
        return Track((0..n).map { a + (b - a) * (it / n.toFloat()) + loose!![it] })
    }
    /** Autoroute encore au bout du doigt. */
    internal fun held(s: Sim, d: Drag.Way): Track {
        val to = wayEnd(s, finger)?.takeIf { it != d.from }?.let { s.door(it) ?: it }; val a = s.door(d.from) ?: d.from; val key = listOf(a, to, s.net.version, if (to == null) (finger.x / 3).toInt() * 4096 + (finger.y / 3).toInt() else 0)
        if (key != heldKey) { heldKey = key; heldTo = s.net.fly(a, to?.let(Cell::pos) ?: finger, to, d.old); barred = to != null && (Cell.pos(a).dist(Cell.pos(to)) < Sim.HIGHWAY_MIN || s.net.walled(a, to, heldTo!!)) }
        return settle(heldTo!!) }
    private var heldKey: Any? = null; private var heldTo: Track? = null
    /** Aucun passage jusqu'au bout vise : le trace le montre en rouge. */
    internal var barred = false
    /** Autoroute retiree : elle se replie vers son depart. */
    internal class Lost(val key: Int, val t: Track, val tier: Int, private val t0: Float) { fun left(now: Float) = 1f - ((now - t0) / .3f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; fun over(now: Float) = now - t0 >= .3f }
    internal val lost = ArrayList<Lost>()
    /** Autoroute lachee du doigt : elle prend corps la ou elle etait montree. */
    private val setAt = HashMap<Int, Float>(); private val tiers = HashMap<Int, Int>()
    private fun ways(s: Sim) {
        if (lost.isNotEmpty()) lost.removeAll { it.over(clock) }
        val now = s.state.highways; if (now.isEmpty() && wayAt.isEmpty()) return
        for (k in wayAt.keys.filter { it !in now }) { wayAt.remove(k); setAt.remove(k); val e = sweeps.remove(k); if (e != null && clock - opened > .1f) lost += Lost(k, swept(e), tiers[k] ?: 0, clock) }
        for (k in now) tiers[k] = s.net.tier(k)
    }
    internal fun wayGrown(k: Int) = ease(0f, .45f, clock - wayAt.getOrPut(k) { if (clock - opened < .1f) -9f else clock })
    /** Autoroute en place : dessinee une fois, puis seulement deplacee et agrandie avec la carte. */
    private class Slab(val t: Track, val look: Int, val node: android.graphics.RenderNode, val u: Float, val ox: Float, val oy: Float)
    private val slabs = HashMap<Int, Slab>()
    private fun slab(c: Canvas, k: Int, t: Track, tier: Int) {
        val look = ((((tier * 31 + roadEdge) * 31 + roadFill) * 31 + LINE_COLORS[2]) * 31 + PAPER) * 2 + if (cam.upright) 1 else 0; val o = t.pts.first(); val u = cam.scale; var q = slabs[k]
        if (q == null || q.t !== t || q.look != look || u / q.u !in .5f..2f || !q.node.hasDisplayList()) {
            val n = q?.node ?: android.graphics.RenderNode("autoroute").apply { clipToBounds = false }
            n.setPosition(0, 0, width, height); val r = n.beginRecording(width, height); try { deck(r, t, 1f, 1f, tier) } finally { n.endRecording() }
            q = Slab(t, look, n, u, x(o), y(o)); slabs[k] = q }
        val z = u / q.u; c.save(); c.translate(x(o) - q.ox * z, y(o) - q.oy * z); c.scale(z, z); c.drawRenderNode(q.node); c.restore()
    }
    internal fun drawHighways(c: Canvas, s: Sim) {
        ways(s)
        for (e in lost) deck(c, e.t, e.left(clock), 1f, e.tier)
        for (k in s.state.highways) if ((drag as? Drag.Way)?.old != k || !moved) {
            val t = flown(s, k); val g = wayGrown(k); val a = .82f + .18f * ease(0f, .16f, clock - (setAt[k] ?: -9f))
            if (g >= 1f && a >= 1f && gripK < .02f && flat && c.isHardwareAccelerated && !mute && sweeps[k]?.to === t) slab(c, k, t, s.net.tier(k)) else deck(c, t, g, a, s.net.tier(k)) }
        if (slabs.size > s.state.highways.size) slabs.keys.retainAll(s.state.highways.toSet())
        (drag as? Drag.Way)?.let { d -> if (moved) deck(c, held(s, d), 1f, .82f, bad = barred) }
    }
    /** Bout d'autoroute sous le doigt : maison, batiment, route deja posee, sinon le carreau libre. */
    internal fun wayEnd(s: Sim, p: V2): Int? = (s.state.shops.filter { it.body.dist(p) < 46f }.map { it.cell } + s.state.houses.filter { it.pos.dist(p) < reach() }.map { it.cell }).firstOrNull()
        ?: s.net.nodes.filter { s.net.touches(it) }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < 28f }
        ?: Cell.of(p).takeIf { s.ramp(it) }

    // ---------------------------------------------------------------- ferry
    /** Plus loin que cela de la rive, le port se separe de sa station. */
    internal val PATH = 52f
    internal fun drawWater(c: Canvas, s: Sim) {
        val l = s.line(SEA)
        for (st in s.state.stations) if (st.port) s.quay(st)?.let { q ->
            val k = docked(st)
            val b = s.shore(st)!!; val d = (q - st.pos).unit(); val far = b.dist(st.pos) > PATH; val root = if (far) b - d * 14f else st.pos
            stroke.strokeCap = Paint.Cap.ROUND
            if (far) {
                // Loin de l'eau, un chemin mene de la station au port.
                stroke.color = mix(ground, ink, .17f); band(c, listOf(st.pos, st.pos + (root - st.pos) * k.coerceIn(0f, 1f)), 9f)
                fill.color = ground; var m = 30f; val n = st.pos.dist(root) * k - 16f; while (m < n) { val o = st.pos + d * m; c.drawCircle(x(o), y(o), 1.7f * cam.scale, fill); m += 11f }
            }
            // Ponton de bois, de la berge a l'eau.
            stroke.color = mix(LINE_COLORS[7], ground, .25f); band(c, listOf(root, root + (q - root) * k), 12f)
            stroke.color = ground; var m = if (far) 16f else 26f; val n = root.dist(q)
            while (m < n * k) { val o = root + d * m; band(c, listOf(o - d.perp() * 6f, o + d.perp() * 6f), 1.6f); m += 9f }
            if (far && k > 0f) {
                val u = cam.scale * k; fill.color = mix(LINE_COLORS[7], ground, .25f); c.drawCircle(x(root), y(root), 16f * u, fill)
                fill.color = ground; c.drawCircle(x(root), y(root), 13f * u, fill); Picto.draw(c, Sign.FERRY, x(root), y(root), 17f * u, ink)
            }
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
        val a = turns[t.id] ?: cam.turn(d).let { atan2(it.y, it.x) }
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
    /** Altitude d'un avion, de 0 a terre a 1 en croisiere. */
    internal fun height(t: Tram) = heights[t.id] ?: 0f
    /** Au sol, l'avion attend en bout de piste, tourne vers son prochain depart ; a plusieurs, ils se rangent cote a cote. */
    internal fun plane(s: Sim, t: Tram): Pair<V2, V2> {
        val (p, d) = carAt(s, t, 0); val way = t.path ?: return p to d
        val near = if (t.stopped) 0f else min(if (t.aloft) 1e9f else t.s, way.length - t.s)
        val aside = s.field(s.station(if (t.stopped || !t.aloft && t.s < way.length / 2) t.from else t.to)).axis.perp() * (34f * (bays[t.id]?.second ?: 0) * (1f - ease(0f, 150f, near)))
        return p + aside to if (!t.stopped) d else if (t.s > way.length / 2) d * -1f else way.dir(0f)
    }
    /** Inclinaison dans le virage, positive vers la droite. */
    internal fun bank(t: Tram): Float {
        val w = t.path ?: return 0f; if (t.stopped) return 0f
        val a = w.dir(max(0f, t.s - 34f)); val b = w.dir(min(w.length, t.s + 34f))
        return (atan2(a.x * b.y - a.y * b.x, a.x * b.x + a.y * b.y) * .8f).coerceIn(-.62f, .62f) * height(t)
    }
    /** L'avion grandit en prenant de l'altitude, et ses voyageurs le suivent en deux rangs. */
    internal fun drawPlane(c: Canvas, s: Sim, t: Tram) {
        val held = (drag as? Drag.Plane)?.id == t.id && moved
        val (p, d) = if (held) cam.world(heldX, heldY).let { q -> q to (q - s.station(t.from).pos).unit() } else plane(s, t)
        if (held) {
            // Nouvelle liaison, en pointilles, de son aeroport au doigt.
            val a = s.station(t.from).pos; fill.color = hueOf(t.line); if (a.dist(p) > 60f) dots(c, Track(listOf(a, p)), 40f, 14f, 2.6f)
        }
        val high = height(t)
        val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * (1.15f + .75f * high) * spring((clock - born) / .4f)
        val a = turns[t.id] ?: cam.turn(d).let { atan2(it.y, it.x) }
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
            val fine = if (line == TUK) .78f else 1f; val col = stroke.color; band(c, pts, w * 2f * fine)
            stroke.color = streets.tar.let { if (Color.alpha(col) < 255) alpha(it, Color.alpha(col) / 255f) else it }; band(c, pts, w * 1.45f * fine)
            stroke.color = alpha(PAPER, .8f); stroke.strokeWidth = 1.6f * cam.scale; trace(pts, false)
            if (dashOf != cam.scale) dashes = null
            stroke.pathEffect = dashes ?: DashPathEffect(floatArrayOf(7f * cam.scale, 8f * cam.scale), 0f).also { dashes = it; dashOf = cam.scale }
            stroke.strokeCap = Paint.Cap.BUTT; c.drawPath(path, stroke); stroke.pathEffect = null; stroke.strokeCap = Paint.Cap.ROUND; stroke.color = col
            return
        }
        if (drifts(line)) {
            // Route du ciel en pointilles, un mat a chaque bout.
            fill.color = mix(ground, stroke.color, .8f); dots(c, Track(pts), 14f, 15f, 2.6f)
            for (q in listOf(pts.first(), pts.last())) { fill.color = stroke.color; c.drawCircle(x(q), y(q), 8f * cam.scale, fill); fill.color = ground; c.drawCircle(x(q), y(q), 4.4f * cam.scale, fill) }
            return
        }
        if (line == KITE) {
            // Fil tendu, et ses fanions en chevrons.
            band(c, pts, w * .26f); val t = Track(pts); val n = max(1, (t.length / 34f).toInt()); fill.color = stroke.color
            for (i in 0 until n) { val m = t.length * (i + .5f) / n; val q = t.at(m); val d = t.dir(m); val e = d.perp() * (if (i % 2 == 0) 9f else -9f); path.rewind()
                path.moveTo(x(q - d * 5f), y(q - d * 5f)); (q + d * 5f).let { path.lineTo(x(it), y(it)) }; (q + e).let { path.lineTo(x(it), y(it)) }; path.close(); c.drawPath(path, fill) }
            return
        }
        if (line == MONO) {
            // Poutre en hauteur : son ombre, une bande pleine et un filet clair.
            val col = stroke.color; stroke.color = alpha(INK, .16f * Color.alpha(col) / 255f); band(c, pts.map { it + V2(3f, 6f) }, w * .9f)
            stroke.color = col; band(c, pts, w * 1.1f); stroke.color = mix(col, PAPER, .85f).let { if (Color.alpha(col) < 255) alpha(it, Color.alpha(col) / 255f) else it }; band(c, pts, w * .26f); stroke.color = col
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

    private var dash: android.graphics.DashPathEffect? = null
    private var dashFor = 0f
    /** high : seulement les voies qui passent au-dessus du relief, ou seulement les autres. */
    internal fun drawLines(c: Canvas, s: Sim, high: Boolean) {
        val live = s.state.network.map { it.id }
        for (id in skins.keys.filter { it !in live }) { val k = skins.remove(id)!!; for (i in k.keys.indices) ghosts += Ghost(shown(k, i), LINE_COLORS[id], clock) }
        ghosts.removeAll { clock - it.t0 > .28f }
        if (!high)
        // Un troncon retire s'amincit jusqu'a disparaitre.
        for (g in ghosts) { val x = 1f - (clock - g.t0) / .28f; stroke.color = g.color; band(c, g.pts, LINE_W * x * x) }
        // Le metro passe sous les trams.
        for (l in s.state.network.sortedBy { if (it.mode == Mode.METRO) 0 else if (hangs(it.id)) 2 else 1 }) {
            if (lofty(l.id) != high) continue
            val k = skin(s, l)
            stroke.color = tint(l.id)
            for (i in k.keys.indices) if (held(l, k.keys[i])) { stroke.color = alpha(tint(l.id), .3f); rail(c, l.id, shown(k, i), LINE_W * .5f); stroke.color = tint(l.id) }
                else rail(c, l.id, shown(k, i), LINE_W * (1f + .55f * swell[l.id]))
            // Sans tram, la ligne est en tirets, comme une ligne en projet sur un plan.
            if (!mute && s.bare(l)) {
                stroke.color = mix(tint(l.id), ground, .72f); for (i in k.keys.indices) if (!held(l, k.keys[i])) band(c, shown(k, i), LINE_W + 1f)
                if (dashFor != cam.scale) { dashFor = cam.scale; dash = android.graphics.DashPathEffect(floatArrayOf(9f * dashFor, 19f * dashFor), 0f) }
                stroke.color = tint(l.id); stroke.pathEffect = dash; for (i in k.keys.indices) if (!held(l, k.keys[i])) band(c, shown(k, i), LINE_W); stroke.pathEffect = null
            }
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

    /** Une ligne sans tram le reclame : l'icone bat au milieu de la voie. */
    private fun drawIdle(c: Canvas, s: Sim) {
        for (l in s.state.network) if (l.tracks.isNotEmpty() && s.bare(l)) {
            val t = l.tracks.maxBy { it.length }; val p = t.at(t.length / 2); val u = cam.scale; val z = 1f + .1f * beat(); val px = x(p); val py = y(p)
            fill.color = ground; c.drawCircle(px, py, 23f * u * z, fill)
            stroke.color = tint(l.id); stroke.strokeWidth = 4f * u; c.drawCircle(px, py, 21f * u * z, stroke)
            Picto.draw(c, sign(Gift.TRAM), px, py, 27f * u * z, ink)
        }
    }

    private fun basketSeat(i: Int) = if (i == 0) V2(0f, 0f) else V2(13f, 0f).rot((i - 1) * 6.2832f / 7)
    /** Montgolfiere vue d'en haut : huit fuseaux, la couronne, les voyageurs en rond. Son ombre s'eloigne quand elle monte. */
    private fun drawBalloon(c: Canvas, s: Sim, t: Tram) {
        val p = carAt(s, t, 0).first; val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * spring((clock - born) / .4f); val col = tint(BALLOON); val len = t.path?.length ?: 1f; val up = if (t.stopped) .2f else .2f + .8f * ease(0f, 90f, min(t.s, len - t.s)); val r = 25f * u * (1f + .05f * up)
        fill.color = alpha(INK, .15f); c.drawCircle(x(p) + 13f * up * u, y(p) + 26f * up * u, r * .95f, fill)
        fill.color = ground; c.drawCircle(x(p), y(p), r + 2f * u, fill); fill.color = col; c.drawCircle(x(p), y(p), r, fill)
        fill.color = mix(col, PAPER, .55f); val spin = clock * 4f + t.id * 20f; for (i in 0..3) c.drawArc(x(p) - r, y(p) - r, x(p) + r, y(p) + r, spin + i * 90f, 45f, true, fill)
        fill.color = PAPER; c.drawCircle(x(p), y(p), 19f * u, fill)
        for (i in 0 until Tram.BASKET) { if (walks.any { it.way == 1 && it.tram == t.id && it.seat == i }) continue; val q = seat(s, t, i); val k = t.riders.getOrNull(i)
            if (k == null) { fill.color = alpha(INK, .3f); c.drawCircle(x(q), y(q), 1.4f * u, fill) } else glyph(c, k, x(q), y(q), 4.2f * u, INK) }
    }
    /** Le vent du jour souffle au milieu de la ligne : trois chevrons qui filent dans son sens. */
    private fun drawWind(c: Canvas, s: Sim) {
        val t = s.line(BALLOON)?.tracks?.firstOrNull() ?: return; val w = s.wind(); val m = t.at(t.length / 2) + t.dir(0f).perp() * 34f
        for (i in 0..2) { val z = (clock * .55f + i / 3f) % 1f; val q = m + w * (z * 66f - 33f); val e = w.perp() * 7f
            stroke.color = alpha(tint(BALLOON), sin(PI.toFloat() * z)); band(c, listOf(q - w * 6f + e, q, q - w * 6f - e), 3.6f) }
    }
    internal fun blimpSeat(i: Int) = V2(22f - (i / 3) * 9.8f, (i % 3 - 1) * 9.2f)
    /** Dirigeable vu d'en haut : son ombre glisse loin dessous, l'enveloppe porte ses voyageurs sur un panneau clair. */
    private fun drawBlimp(c: Canvas, s: Sim, t: Tram) {
        val p = carAt(s, t, 0).first; val born = cars.getOrPut(t.id * 8) { if (clock - opened < .1f) -9f else clock }
        val u = cam.scale * spring((clock - born) / .4f); val a = Math.toDegrees((turns[t.id] ?: 0f).toDouble()).toFloat(); val col = tint(BLIMP)
        val len = t.path?.length ?: 1f; val up = if (t.stopped) .25f else .25f + .75f * ease(0f, 110f, min(t.s, len - t.s))
        fun hull(m: Float) { path.rewind(); path.moveTo((-45f - m) * u, 0f); path.cubicTo(-28f * u, (-17f - m) * u, -6f * u, (-19f - m) * u, 10f * u, (-18.5f - m) * u); path.cubicTo(30f * u, (-17f - m) * u, (41f + m) * u, -9f * u, (41f + m) * u, 0f)
            path.cubicTo((41f + m) * u, 9f * u, 30f * u, (17f + m) * u, 10f * u, (18.5f + m) * u); path.cubicTo(-6f * u, (19f + m) * u, -28f * u, (17f + m) * u, (-45f - m) * u, 0f); path.close() }
        c.save(); c.translate(x(p) + 12f * up * u, y(p) + 24f * up * u); c.rotate(a); fill.color = alpha(INK, .15f); hull(-2f); c.drawPath(path, fill); c.restore()
        c.save(); c.translate(x(p), y(p) + 1.6f * sin(clock * 1.1f + t.id) * u); c.rotate(a)
        for (q in intArrayOf(-1, 1)) { path.rewind(); path.moveTo(-24f * u, q * 8f * u); path.lineTo(-38f * u, q * 21f * u); path.lineTo(-48f * u, q * 21f * u); path.lineTo(-42f * u, q * 2f * u); path.close(); fill.color = mix(col, INK, .18f); c.drawPath(path, fill) }
        fill.color = ground; hull(2f); c.drawPath(path, fill); fill.color = col; hull(0f); c.drawPath(path, fill)
        fill.color = PAPER; c.drawRoundRect(-25f * u, -14.4f * u, 29f * u, 14.4f * u, 7f * u, 7f * u, fill)
        fill.color = mix(col, INK, .18f); c.drawRoundRect(-46f * u, -1.3f * u, -27f * u, 1.3f * u, u, u, fill)
        c.restore()
        for (i in 0 until Tram.GONDOLA) { if (walks.any { it.way == 1 && it.tram == t.id && it.seat == i }) continue; val q = seat(s, t, i); val r = t.riders.getOrNull(i)
            if (r == null) { fill.color = alpha(INK, .3f); c.drawCircle(x(q), y(q), 1.4f * u, fill) } else glyph(c, r, x(q), y(q), 4.2f * u, INK) }
    }
    internal fun seat(s: Sim, t: Tram, i: Int): V2 {
        if (t.line == BALLOON) return carAt(s, t, 0).first + basketSeat(i)
        if (t.line == BLIMP) return carAt(s, t, 0).first + blimpSeat(i).rot((turns[t.id] ?: 0f) + cam.angle)
        val (p, d) = carAt(s, t, if (hauls(t.line) || t.line == KITE) 0 else i / Tram.SEATS); return seatAt(t, i, p, d)
    }
    /** La place i, quand la voiture qui la porte est en p, tournee vers d. */
    private fun seatAt(t: Tram, i: Int, p: V2, d: V2): V2 {
        if (hauls(t.line)) return p + d * (if (t.line == TUK) 1.6f - i * 9.4f else 7f - i * 9.4f)
        if (t.line == KITE) return p + d.perp() * (4.8f - i * 9.6f) + d * 3f
        // Dans une motrice, les places reculent derriere le pare-brise.
        val j = i % Tram.SEATS; val back = if (hangs(t.line) || !t.engine(i / Tram.SEATS)) 0f else if (i < Tram.SEATS) -2.5f else 2.5f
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
            val q = if (w.way < 0) eye(st.pos) else slot(st, if (w.way == 1) w.slot else st.waiting.size - 1, max(1, st.waiting.size))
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

    /** Une ligne choisie dans la legende ressort, les autres s'effacent. spot : elle, ou -2 pour aucune ; fog : a quel point. */
    private var spot = -1; private var fog = 0f; private var shown = -1; private var shownAt = -9f; private var gait = 1f
    /** De nuit, les teintes sombres remontent un peu pour rester lisibles. */
    internal fun hueOf(line: Int) = mix(LINE_COLORS[line], PAPER, .2f * night)
    internal fun tint(line: Int) = hueOf(line).let { if (fog < .01f || spot == line) it else mix(ground, it, 1f - .72f * fog) }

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

    private fun alert(c: Canvas, px: Float, py: Float, r: Float, k: Float) { val o = r * (1f + .05f * conductor.beat()); stroke.strokeWidth = 5.5f * cam.scale; stroke.color = alpha(ALERT, .22f * ease(0f, .012f, k)); c.drawCircle(px, py, o, stroke); stroke.color = ALERT; c.drawArc(px - o, py - o, px + o, py + o, -90f, 360f * k.coerceIn(0f, 1f), false, stroke) }
    /** La station est sa forme, en aplat, detachee des voies par un lisere. */
    internal val halos = HashMap<Int, Float>()
    internal fun drawStation(c: Canvas, st: Station) {
        val k = size(st)
        if (k <= 0f) return
        val u = cam.scale
        val w = crowned(st)
        val r = (22f + 3f * w) * (1f + .16f * (glow[st.id] ?: 0f)) * k * u
        val px = x(st.pos); val py = y(st.pos)
        fun line(color: Int, w: Float) { stroke.color = color; figure(c, st.kind, px, py, r, stroke, w) }
        val halo = max(w, halos.getOrDefault(st.id, 0f).let { it + ((if (hover == st.id) 1f else 0f) - it) * min(1f, frame * 18f) }.also { halos[st.id] = it })
        if (halo > .02f) {
            // L'anneau sort de la forme.
            line(ground, max(9f, 24f * halo) * u); line(ink, 18f * halo * u); line(ground, (9f + 2f * halo) * u)
        } else line(ground, 9f * u)
        // Angles a peine adoucis, comme le reste du plan.
        line(ink, 3f * u); glyph(c, st.kind, px, py, r, ink)
        if (st.overload > 0f) {
            // Trop de monde : la forme se remplit de rouge, de bas en haut.
            val e = r * 1.35f
            c.save()
            c.clipRect(px - e, py + e - 2 * e * st.overload.coerceIn(0f, 1f), px + e, py + e)
            val red = mix(ALERT, 0xFFD9604C.toInt(), .5f + .5f * conductor.beat() - .5f)
            line(red, 3f * u); glyph(c, st.kind, px, py, r, red)
            c.restore()
            // Et l'anneau se ferme, comme autour d'un batiment : quand il est plein, c'est fini.
            alert(c, px, py, (if (st.hub) 46f else 38f) * u, st.overload)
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
        val pale = t.line >= BULLET
        if (hangs(t.line) && gone) { c.restore(); return }
        if (hangs(t.line)) {
            // Cabine : son ombre loin dessous, une caisse claire a toit colore, la pince sur le cable.
            c.save(); c.rotate(-Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat()); c.translate(5f * u, 10f * u); fill.color = alpha(INK, .15f); box(13f, 13f, 5f, fill); c.restore()
            fill.color = ground; box(16f, 15f, 6f, fill)
            fill.color = tint(t.line); box(14.4f, 13.4f, 5f, fill)
            fill.color = PAPER; box(11f, 10f, 2.6f, fill)
            stroke.color = tint(t.line); stroke.strokeWidth = 3f * u; c.drawLine(-14f * u, 0f, 14f * u, 0f, stroke)
        } else if (t.line == TAXI) {
            // Taxi : caisse claire a capot et coffre de couleur, lanterne jaune.
            fill.color = ground; box(19f, 10.4f, 6f, fill); fill.color = tint(TAXI); box(17.6f, 9f, 5f, fill)
            fill.color = PAPER; c.drawRoundRect(-14.6f * u, -7.4f * u, 12.4f * u, 7.4f * u, 3.4f * u, 3.4f * u, fill)
            fill.color = 0xFFE2AB3C.toInt(); c.drawRoundRect(13.4f * u, -4.6f * u, 16.4f * u, 4.6f * u, 1.4f * u, 1.4f * u, fill)
        } else if (t.line == TUK) {
            // Tuk-tuk : un nez etroit, une roue devant, l'auvent clair raye.
            val col = tint(TUK); fun hull(m: Float) { val z = m * u; path.rewind(); path.moveTo(-15f * u - z, -8.6f * u - z); path.lineTo(5f * u, -8.6f * u - z); path.lineTo(15f * u + z, -3.4f * u - z * .6f); path.lineTo(15f * u + z, 3.4f * u + z * .6f); path.lineTo(5f * u, 8.6f * u + z); path.lineTo(-15f * u - z, 8.6f * u + z); path.close() }
            fill.color = ground; hull(1.8f); c.drawPath(path, fill); fill.color = col; hull(0f); c.drawPath(path, fill)
            fill.color = PAPER; c.drawRoundRect(-13.4f * u, -7f * u, 7f * u, 7f * u, 2f * u, 2f * u, fill)
            fill.color = 0xFFE2AB3C.toInt(); c.drawRoundRect(9.4f * u, -2.6f * u, 12.6f * u, 2.6f * u, u, u, fill)
        } else if (t.line == KITE) {
            // Cerf-volant : un losange bicolore, sa croix de baguettes et sa queue qui ondule.
            val col = tint(KITE); stroke.color = col; stroke.strokeWidth = 2f * u; path.rewind(); path.moveTo(-17f * u, 0f)
            for (i in 1..12) path.lineTo((-17f - i * 2.2f) * u, 3.4f * sin(i * .9f - clock * 7f + t.id) * min(1f, i / 4f) * u); c.drawPath(path, stroke)
            fun sail(m: Float) { val z = m * u; path.rewind(); path.moveTo(16f * u + z, 0f); path.lineTo(3f * u, 15f * u + z); path.lineTo(-18f * u - z, 0f); path.lineTo(3f * u, -15f * u - z); path.close() }
            c.save(); c.rotate(-Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat()); c.translate(8f * u, 16f * u); c.rotate(Math.toDegrees(atan2(e.y, e.x).toDouble()).toFloat()); fill.color = alpha(INK, .13f); sail(0f); c.drawPath(path, fill); c.restore()
            fill.color = ground; sail(2.4f); c.drawPath(path, fill); fill.color = col; sail(0f); c.drawPath(path, fill)
            fill.color = PAPER; path.rewind(); path.moveTo(12f * u, 0f); path.lineTo(3f * u, 11.4f * u); path.lineTo(-4.6f * u, 6.4f * u); path.lineTo(-4.6f * u, -6.4f * u); path.lineTo(3f * u, -11.4f * u); path.close(); c.drawPath(path, fill)
        } else if (t.line == MONO) {
            // Monorail : rame a nez rond, toit clair d'un bout a l'autre.
            if (k > 0 && engine) c.scale(-1f, 1f)
            fun hull(m: Float) { val z = m * u; path.rewind(); path.moveTo(-20.5f * u, -11f * u - z)
                if (engine) { path.lineTo(12f * u, -11f * u - z); path.cubicTo(22f * u, -11f * u - z, 27f * u + z, -6f * u, 27f * u + z, 0f); path.cubicTo(27f * u + z, 6f * u, 22f * u, 11f * u + z, 12f * u, 11f * u + z) }
                else { path.lineTo(20.5f * u, -11f * u - z); path.lineTo(20.5f * u, 11f * u + z) }
                path.lineTo(-20.5f * u, 11f * u + z); path.close() }
            fill.color = ground; hull(1.8f); c.drawPath(path, fill); fill.color = tint(MONO); hull(0f); c.drawPath(path, fill)
            fill.color = PAPER; c.drawRoundRect(-20.5f * u, -7.8f * u, (if (engine) 13f else 20.5f) * u, 7.8f * u, 1.5f * u, 1.5f * u, fill)
            if (engine) { fill.color = INK; path.rewind(); path.moveTo(15.4f * u, -7f * u); path.quadTo(22.6f * u, -5.6f * u, 22.8f * u, 0f); path.quadTo(22.6f * u, 5.6f * u, 15.4f * u, 7f * u); path.close(); c.drawPath(path, fill) }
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
            c.save(); c.scale(u, u); fill.color = ground; c.drawPath(NOSES[1], fill); fill.color = dark; c.drawPath(NOSES[0], fill); c.restore()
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
        for (i in 0 until if (t.cargo > 0) t.cargo else Tram.SEATS) {
            val j = k * Tram.SEATS + i
            val r = t.riders.getOrNull(j)
            // Place libre : un point. On voit d'un coup d'oeil ce qu'une rame peut encore prendre.
            if (r == null) { val q = seatAt(t, j, p, d); fill.color = if (engine && !pale) alpha(PAPER, .5f) else alpha(INK, .3f); c.drawCircle(x(q), y(q), 1.5f * u, fill); continue }
            if (walks.any { it.way == 1 && it.tram == t.id && it.seat == j }) continue
            val q = seatAt(t, j, p, d)
            glyph(c, r, x(q), y(q), 4.5f * u, if (engine && !pale) -1 else INK)
        }
    }

    internal fun shape(k: Place, px: Float, py: Float, r: Float) {
        path.rewind()
        Glyphs.of(k).forEachIndexed { i, v -> if (i == 0) path.moveTo(px + v.x * r, py + v.y * r) else path.lineTo(px + v.x * r, py + v.y * r) }
        path.close()
    }
    /** Dessine la forme avec ce pinceau ; w : epaisseur du trait, en pixels. */
    internal fun figure(c: Canvas, k: Place, px: Float, py: Float, r: Float, p: Paint, w: Float = 0f) {
        if (r <= 0f) return
        p.strokeWidth = w / r; c.save(); c.translate(px, py); c.scale(r, r); c.drawPath(FIGURES[k.ordinal], p); c.restore()
    }
    internal fun glyph(c: Canvas, k: Place, px: Float, py: Float, r: Float, color: Int) { fill.color = color; figure(c, k, px, py, r, fill) }

    /** Place i d'une file de n voyageurs, a l'ecran. */
    internal fun slot(st: Station, i: Int, n: Int): V2 { val p = queues.at(st, i, n, if (st.hub) 42f else 31f); return V2(x(st.pos) + p.x * cam.scale, y(st.pos) + p.y * cam.scale) }

    internal fun drawQueue(c: Canvas, st: Station) {
        val size = st.waiting.size
        if (size == 0) return
        val u = cam.scale
        val n = min(size, 24)
        val landing = walks.count { it.way == 0 && it.station == st.id }
        val gone = slides.filter { it.station == st.id && clock - it.t0 < .22f }
        val pop = spawns[st.id]?.let { (clock - it) / .3f } ?: 1f
        val at = Array(n) { i ->
            var p = slot(st, i, size)
            // Un depart : ceux de derriere avancent d'une place.
            for (g in gone) { val e = (1f - (clock - g.t0) / .22f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; p += (slot(st, if (i >= g.slot) i + 1 else i, size + 1) - slot(st, i, size)) * e }
            // Une arrivee : les autres lui font place pendant qu'il grandit.
            if (pop < 1f && i < size - 1) p += (slot(st, i, size - 1) - slot(st, i, size)) * (1f - ease(0f, 1f, pop))
            p
        }
        fun r(i: Int) = 7.4f * u * (if (i >= size - landing) 0f else if (i == size - 1 && pop < 1f) (if (pop < 0f) 0f else spring(pop)) else 1f)
        // Ceux qui debordent, et remplissent l'anneau, prennent sa teinte.
        val ample = sim?.ample(st) ?: size
        // Un lisere de la couleur du fond detache chaque forme des voies qui passent dessous.
        for (i in 0 until n) if (r(i) > 0f) {
            stroke.color = ground; figure(c, st.waiting[i], at[i].x, at[i].y, r(i), stroke, 5f * u)
        }
        for (i in 0 until n) if (r(i) > 0f) glyph(c, st.waiting[i], at[i].x, at[i].y, r(i), if (i >= ample) ALERT else ink)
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
        if (s.least(line) == 0f && s.most(line) > 1e8f) return
        val at = s.station(from).pos
        stroke.color = alpha(LINE_COLORS[line], .45f); stroke.strokeWidth = 2.5f * cam.scale
        c.drawCircle(x(at), y(at), (if (s.least(line) > 0f) s.least(line) else s.most(line)) * cam.scale, stroke)
        for (st in s.state.stations) if (st.id != from && s.fits(line, from, st.id)) c.drawCircle(x(st.pos), y(st.pos), (36f + 3f * conductor.beat()) * cam.scale, stroke)
    }

    /** Ponts et tunnels que prendrait le trait tenu. */
    private var due = 0 to 0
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
        if (g !is Drag.New && g !is Drag.End && g !is Drag.Seg) { sketched = emptyList(); sketchOf = null; pulled = null; liveKey.fill(null); due = 0 to 0; return }
        val f = finger; due = 0 to 0
        // Ce trait demande plus de ponts ou de tunnels qu'il n'en reste : il palit avant qu'on le lache.
        fun owe(line: Int, b: Int, d: Int) { if (!moved) return; due = b to d; if (b > 0 && b > s.bridgesFree() || d > 0 && d > s.tunnelsFree()) stroke.color = mix(ground, LINE_COLORS[line], .35f) }
        when (g) {
            is Drag.New -> {
                val next = s.nextLine(picked) ?: return
                range(c, s, next, g.from)
                val col = LINE_COLORS[next]
                stroke.color = col
                sketched = listOf(follow(0, g.from, s.sketch(g.from, null, true, f, next)))
                s.toll(next, sketched[0]).let { (b, d) -> owe(next, b, d) }
                rail(c, s.nextLine(picked) ?: 0, sketched[0], LINE_W); bar(c, sketched[0])
            }
            is Drag.End -> s.line(g.line)?.takeIf { !it.loop }?.let { l ->
                stroke.color = LINE_COLORS[l.id]
                val a = if (g.end) l.stops.last() else l.stops.first()
                if (l.id == BULLET && l.stops.size < Sim.BULLET_STOPS || l.id == KITE && l.stops.size < 5) range(c, s, l.id, a)
                stroke.color = LINE_COLORS[l.id]
                sketched = listOf(follow(0, a, s.sketch(a, l, g.end, f)))
                s.toll(l.id, sketched[0]).let { (b, d) -> owe(l.id, b, d) }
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
                // La forme qu'il prendra si on lache ici.
                val w = if (moved && over < 0 && i != null) s.wish(l, i, f) else null
                if (w != null) { if (w.first != wished) { wished = w.first; buzz(HapticFeedbackConstants.CLOCK_TICK) }; stroke.color = alpha(LINE_COLORS[l.id], .38f); band(c, w.second, LINE_W); stroke.color = LINE_COLORS[l.id] } else wished = -1
                if (i != null && (over >= 0 || w != null)) { val (b0, d0) = s.toll(l.id, w?.second ?: sketched[0]); val (b1, d1) = if (w != null) 0 to 0 else s.toll(l.id, sketched[1]); owe(l.id, b0 + b1 - (if (l.bridges.getOrElse(i) { false }) 1 else 0), d0 + d1 - (l.dug.getOrNull(i)?.size ?: 0)) }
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
    internal class Item(val kind: Gift?, val line: Int, val x: Float, val y: Float, /** Emprise au doigt, de part et d'autre. */ val left: Float, val right: Float)
    internal var items = emptyList<Item>()
    /** Couleur choisie dans la legende, -1 si aucune. */
    internal var picked = -1
    /** Ligne en service touchee dans la legende : une croix au-dessus d'elle la retire. */
    private var axe = -1
    private var axeAt = 0f
    private fun axeSpot() = if (axe < 0 || clock - axeAt > 4f || sim?.line(axe) == null) null else items.firstOrNull { it.kind == null && it.line == axe }?.let { it.x to it.y - 47 * dp }
    private var noteOf = -1
    private var noteAt = 0f
    /** La gomme a deja servi : elle ne s'explique plus. */
    private val GUM = 1 shl 30
    private var gumOf = 0; private var gumAt = -9f
    /** Au-dessus de la barre, un instant : ce qu'apporte la ligne speciale que l'on vient de choisir. */
    private fun drawNote(c: Canvas) {
        if (picked != noteOf) { noteOf = picked; noteAt = clock }
        if (tool != gumOf) { gumOf = tool; gumAt = clock }
        val gum = tool == 2 && store.met and GUM == 0 && sim?.state?.road == true
        val kind = when { gum -> Gift.ROUTE; picked < TRAMS -> null; hangs(picked) -> Gift.CABLE; picked == BULLET -> Gift.SHINKANSEN; picked == TAXI -> Gift.TAXI; picked == MONO -> Gift.MONORAIL; picked == BLIMP -> Gift.DIRIGEABLE; picked == BALLOON -> Gift.MONTGOLFIERE; picked == KITE -> Gift.CERFVOLANT; picked == TUK -> Gift.TUKTUK; picked < AIR -> Gift.METRO; else -> null }
        val a = clock - if (gum) gumAt else noteAt; val it = items.firstOrNull { if (gum) it.kind == Gift.ROUTE else it.kind == null && it.line == picked }; val note = if (gum) "gomme : passe sur une rue pour l'effacer ; touche encore pour tracer" else kind?.boon
        if (note == null || gum && wipeSpot() != null || it == null || lent || drag != null || axe >= 0 || a > 5f) return
        val words = note.split(" ; "); val z = ease(0f, .2f, a) * (1f - ease(4.7f, 5f, a))
        text.textSize = 13.5f * dp; text.textAlign = Paint.Align.CENTER
        val w = words.maxOf { s -> text.measureText(s) } / 2 + 14 * dp; val h = (words.size * 18 + 14) * dp
        val px = it.x.coerceIn(w + 8 * dp, max(w + 8 * dp, width - w - 8 * dp)); val b = it.y - 32 * dp
        fill.color = alpha(ink, z); c.drawRoundRect(px - w, b - h, px + w, b, 10 * dp, 10 * dp, fill)
        text.color = alpha(ground, z); words.forEachIndexed { i, s -> c.drawText(s.replaceFirstChar(Char::uppercase), px, b - h + (20 + 18 * i) * dp, text) }
    }
    /** Ligne qu'on vient de supprimer : cinq secondes pour la reprendre, au meme endroit que la croix. */
    private var back = -1; private var backAt = -9f; private var backOf: Sim? = null
    private fun drop(s: Sim, l: Line, short: Boolean = false) = s.close(l, true).also { if (it) { back = if (short || l.stops.size > 2) l.id else -1; pared = null; backAt = clock; backOf = s } }
    /** Arrets retires d'un coup de stylet : la ligne d'avant, et ce qu'il en reste. pare : geste en cours ; pared : a reprendre. */
    private class Pared(val id: Int, val stops: List<Int>, val loop: Boolean, val bends: Map<Int, Int>) { var rest = stops }
    private var pare: Pared? = null; private var pared: Pared? = null
    private fun mend(s: Sim) { val q = pare ?: return; pare = null; val l = s.line(q.id) ?: return
        if (l.stops != q.stops) { q.rest = l.stops; pared = q; back = q.id; backAt = clock; backOf = s } }
    internal fun backSpot() = if (back < 0 || clock - backAt > 5f || sim !== backOf || sim?.line(back)?.let { l -> pared?.takeIf { it.id == back && it.rest == l.stops } == null } == true) null else items.firstOrNull { it.kind == null && it.line == back }?.let { it.x to it.y - 47 * dp }
    /** Coup de gomme : la ville d'avant, reprise pendant cinq secondes au-dessus du bouton des rues. */
    private var wiped: Sim.Wipe? = null; private var wipedAt = -9f; private var swipe: Sim.Wipe? = null
    /** La ville au debut de ce coup de gomme-ci, sans remonter aux precedents. */
    private var intact: Sim.Wipe? = null
    private var rubbed = false
    private fun wipe(s: Sim) { rubbed = false; intact = if (s.state.hard) null else s.mapped(); swipe = if (s.state.hard) null else wiped?.takeIf { clock - wipedAt < 5f && s.lacks(it) } ?: s.mapped(); wiped = null }
    internal fun wipeSpot() = if (wiped == null || clock - wipedAt > 5f) null else items.firstOrNull { it.kind == Gift.ROUTE }?.let { it.x to it.y - 47 * dp }
    private fun drawAxe(c: Canvas) {
        wipeSpot()?.let { (px, py) -> val a = clock - wipedAt; val r = 18 * dp * spring(a / .3f) * (1f - ease(4.8f, 5f, a))
            stroke.color = ink; stroke.strokeWidth = 5 * dp * r / (18 * dp); c.drawLine(px, py, px, py + 26 * dp, stroke)
            fill.color = ground; c.drawCircle(px, py, r + 3 * dp, fill); fill.color = ink; c.drawCircle(px, py, r, fill); Picto.draw(c, Sign.PAST, px, py, r * 1.2f, ground) } ?: run { wiped = null }
        backSpot()?.let { (px, py) -> val a = clock - backAt; val r = 18 * dp * spring(a / .3f) * (1f - ease(4.8f, 5f, a)); val col = LINE_COLORS[back]
            stroke.color = col; stroke.strokeWidth = 5 * dp * r / (18 * dp); c.drawLine(px, py, px, py + 30 * dp, stroke)
            fill.color = ground; c.drawCircle(px, py, r + 3 * dp, fill); fill.color = col; c.drawCircle(px, py, r, fill); Picto.draw(c, Sign.PAST, px, py, r * 1.2f, PAPER) } ?: run { back = -1 }
        val (px, py) = axeSpot() ?: run { axe = -1; return }
        val a = clock - axeAt; val z = spring(a / .3f) * (1f - ease(3.8f, 4f, a)); val r = 18 * dp * z
        stroke.color = LINE_COLORS[axe]; stroke.strokeWidth = 5 * dp * z; c.drawLine(px, py, px, py + 30 * dp, stroke)
        fill.color = ground; c.drawCircle(px, py, r + 3 * dp, fill); fill.color = LINE_COLORS[axe]; c.drawCircle(px, py, r, fill)
        Picto.draw(c, Sign.CLOSE, px, py, r * 1.15f, PAPER)
    }
    internal val side get() = 30 * dp
    /** Boussole : sous le menu, ou sous la palette d'une partie libre. */
    private val north get() = if (sim?.state?.free == true) atelier.low else NORTH * dp

    internal fun drawHud(c: Canvas, s: Sim) {
        val g = s.state; atelier.ghost(c, s); drawHold(c, s); beacon.draw(c, s, frame)
        // Voyageurs transportes et heure de la journee.
        text.textAlign = Paint.Align.LEFT
        // Le compteur avance quand le voyageur touche la station, sur sa note.
        if (clock >= scored) shownScore = g.delivered
        text.typeface = heavy
        text.color = ink; text.textSize = 36 * dp * (1f + .1f * bounce(clock - scored) + .4f * bounce(clock - party))
        // Un grand nombre se resserre plutot que de passer sous les boutons.
        (button(0) - 31 * dp - side - 50 * dp).coerceAtLeast(26 * dp).let { room -> val w = text.measureText(shownScore.toString()); if (w > room) text.textSize *= room / w }
        c.drawText(shownScore.toString(), side + 50 * dp, 53 * dp, text)
        val r = 15 * dp * (1f + .22f * bounce(clock - dusk)); val cx = side + 18 * dp; val cy = 40 * dp
        stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .2f)
        c.drawCircle(cx, cy, r, stroke)
        // Les heures de pointe s'y lisent plus epaisses.
        if (!s.on(Twist.AFFLUENCE)) { stroke.strokeWidth = 5.5f * dp; stroke.strokeCap = Paint.Cap.BUTT; stroke.color = mix(ground, ink, .3f); for (h in Sim.RUSH) c.drawArc(cx - r, cy - r, cx + r, cy + r, 360 * h.start - 90f, 360 * (h.endInclusive - h.start), false, stroke) }
        stroke.color = ink; stroke.strokeWidth = 3 * dp; stroke.strokeCap = Paint.Cap.ROUND
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360 * if (g.phase == Phase.CHOICE) 1f else s.dayPart, false, stroke)
        // Le numero du jour, dans son cadran.
        text.textAlign = Paint.Align.CENTER; text.textSize = 14 * dp
        c.drawText("${g.day + 1}", cx, cy + 5 * dp, text)

        if (g.road) habits.mark(c, s)

        // Chemin vers le prochain avion : la barre se remplit avec les voyageurs.
        val gap = Sim.flightGap(g.airports)
        val far = (1f - (g.nextPlane - shownScore) / gap.toFloat()).coerceIn(0f, 1f)
        if (g.game == Game.RAIL && s.wings && !g.free) {
            val x0 = side + 46 * dp; val y1 = 66 * dp; val w = 46 * dp
            stroke.strokeWidth = 3 * dp; stroke.color = alpha(ink, .15f); c.drawLine(x0, y1, x0 + w, y1, stroke)
            if (far > 0f) { stroke.color = ink; c.drawLine(x0, y1, x0 + w * far, y1, stroke) }
            planeBody(c, x0 + w + 14 * dp, y1, -PI.toFloat() / 4, dp * .42f * (1f + .3f * bounce(clock - scored)), mix(ground, ink, .35f + .65f * far))
        }

        // Partie expert : une flamme au bout des etoiles.
        if (g.hard) starAt(3).let { (px, py) -> Picto.draw(c, Sign.FLAME, px, py - .5f * dp, 17 * dp, LINE_COLORS[0]) }
        // Exploit de la ville : son insigne se cercle a mesure, clignote quand on y manque, s'efface s'il est perdu.
        s.feat?.takeIf { badged(s) }?.let { f -> if (pinned > 1e8f) pinned = clock
            val (px, y0) = starAt(if (g.hard) 4 else 3); val py = y0 + 1.5f * dp; val won = s.honored || g.feat; if (won && clock - honor < 2.2f) return@let
            val z = 17 * dp * spring((clock - pinned) / .5f).coerceAtLeast(0f) * (1f + (if (honor > 0f) .5f * bounce(clock - honor - 2.2f) else 0f) + .4f * bounce(clock - flunk)); val x0 = px + 3 * dp
            val dull = ease(0f, .5f, if (s.featLost) (if (flunk > 0f) clock - flunk else 9f) else 0f)
            val slip = !won && !s.featLost && f.broken(s) && sin(clock * 11f) > 0f
            Picto.badge(c, f, x0, py, z, if (won) LINE_COLORS[2] else mix(ground, if (slip) ALERT else ink, if (slip) 1f else .2f - .1f * dull), if (won) INK else if (slip) PAPER else mix(ground, ink, 1f - .75f * dull))
            if (!won && dull < 1f) { stroke.color = alpha(ink, 1f - dull); stroke.strokeWidth = 1.6f * dp; c.drawArc(x0 - z * .59f, py - z * .59f, x0 + z * .59f, py + z * .59f, -90f, 360f * (shownScore / s.featGoal.toFloat()).coerceIn(0f, 1f), false, stroke) }
        }
        // Le record approche : sa couronne se remplit au bout de la rangee, et passe au jaune quand il tombe.
        s.rival?.let { v -> val base = s.aims.last(); val past = base < v.total && shownScore >= base; val near = shownScore / v.total.toFloat(); if (near < .75f && !past) return@let; val (px, py) = starAt(crownSlot(s)); val x0 = px + 3 * dp; val won = s.crowned; val r = 15 * dp * (1f + if (won && crown > 0f) .5f * bounce(clock - crown - 2.2f) else 0f)
            val k = if (won && clock - crown < 2.2f) 0f else if (won) 1f else if (base < v.total) ((shownScore - base) / (v.total - base).toFloat()).coerceIn(0f, 1f) else ((near - .75f) / .25f).coerceIn(0f, 1f)
            Picto.draw(c, Sign.CROWN, x0, py, r, alpha(ink, .17f))
            if (k > 0f) { c.save(); c.clipRect(x0 - r, py + r * .4f - r * .85f * k, x0 + r, py + r); Picto.draw(c, Sign.CROWN, x0, py, r, if (won) LINE_COLORS[2] else ink); c.restore() } }
        // Trois etoiles a gagner ; la prochaine se remplit.
        if (!g.free) s.aims.let { all -> all.forEachIndexed { i, goal ->
            val (px, py) = starAt(i); val was = if (i == 0) 0 else all[i - 1]; val flying = rank == i + 1 && clock - medal < 2.2f
            val k = if (flying) 0f else ((shownScore - was) / (goal - was).toFloat()).coerceIn(0f, 1f); val r = 17 * dp * (1f + if (rank == i + 1) .5f * bounce(clock - medal - 2.2f) else 0f)
            Picto.draw(c, Sign.STAR, px, py, r, alpha(ink, .17f))
            if (k > 0f) { c.save(); c.clipRect(px - r, py + r * .42f - r * .84f * k, px + r, py + r); Picto.draw(c, Sign.STAR, px, py, r, if (k >= 1f) LINE_COLORS[2] else ink); c.restore() }
        } }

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

        atelier.draw(c, s)
        // Boussole : elle n'apparait que si la vue a tourne ; la toucher remet le nord en haut.
        needle += ((if (depth > .9f && (abs(yaw) > .03f || abs(pitch - Camera.TILT) > .06f)) 1f else 0f) - needle) * min(1f, frame * 9f)
        if (needle > .02f) {
            val bx = button(4); val by = north; val u = dp * needle
            fill.color = ink; c.drawCircle(bx, by, 19 * u, fill)
            c.save(); c.translate(bx, by); c.rotate(-Math.toDegrees(cam.yaw.toDouble()).toFloat())
            for (e in intArrayOf(-1, 1)) { path.rewind(); path.moveTo(0f, e * 12 * u); path.lineTo(4.6f * u, 0f); path.lineTo(-4.6f * u, 0f); path.close(); fill.color = if (e < 0) LINE_COLORS[0] else ground; c.drawPath(path, fill) }
            c.restore()
        }

        // Monter a bord, a cote de l'appareil photo.
        aside += ((if (depth > .9f && s.state.phase == Phase.PLAY && ride.any(s)) 1f else 0f) - aside) * min(1f, frame * 9f)
        if (aside > .02f) { val bx = button(2); val by = north; fill.color = if (ride.on) LINE_COLORS[2] else ink; c.drawCircle(bx, by, 19 * dp * aside, fill)
            Picto.draw(c, if (s.state.road) Sign.TAXI else Sign.TRAM, bx, by, 21 * dp * aside, if (ride.on) INK else ground) }
        // Appareil photo, sous le bouton de la maquette.
        lens += ((if (depth > .9f && s.state.phase == Phase.PLAY) 1f else 0f) - lens) * min(1f, frame * 9f)
        if (lens > .02f) { val bx = button(SOLID); val by = north; fill.color = ink; c.drawCircle(bx, by, 19 * dp * lens, fill); Picto.draw(c, Sign.CAMERA, bx, by, 21 * dp * lens, ground) }

        if (ride.clear < 1f) { c.save(); c.translate(0f, ease(0f, 1f, ride.clear) * (dock + 24 * dp)); drawLegend(c, s); c.restore() }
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

        drawTitle(c, s)
        if (s.state.road) drawStrays(c, s)
        trails.draw(c, s); blush.word(c, s); if (s.state.phase != Phase.OVER) coach.draw(c, s)
        drawNote(c)
        drawAxe(c)
        drawBits(c)
        if (!atelier.open) drawHint(c, s)
        // Materiel tenu au-dessus d'une station qui ne lui convient pas : la raison s'ecrit avant qu'on le lache.
        (drag as? Drag.Item)?.takeIf { it.kind in SITED && touchY < height - dock }?.let { g ->
            for (st in s.state.stations) if (s.whyNot(g.kind, st) == null) { val z = 1f + .12f * sin(clock * 5f); stroke.color = alpha(LINE_COLORS[3], .8f); stroke.strokeWidth = 3 * dp; c.drawCircle(x(st.pos), y(st.pos), 25f * z * cam.scale, stroke) }
            val st = s.state.stations.firstOrNull { it.id == hover }; val why = st?.let { s.whyNot(g.kind, it) }
            if (why != null) { denied = g.kind; most = why; deniedAt = clock - .4f; denyX = touchX; denyY = touchY - lift() }
        }
        // Rond-point ou feu en main : les carrefours qui le recoivent s'entourent, celui qu'il vise se remplit.
        (drag as? Drag.Item)?.takeIf { (it.kind == Gift.ROND || it.kind == Gift.FEU) && touchY < height - dock }?.let { g -> val round = g.kind == Gift.ROND
            val at = knot(s, cam.world(touchX, touchY - lift()), round)
            for (n in s.net.nodes) if (s.net.crossing(n) && (!round || s.roomy(n))) { val p = Cell.pos(n); val r = (if (n == at) 30f else 20f + 2f * sin(clock * 5f)) * cam.scale
                if (n == at) { fill.color = alpha(LINE_COLORS[3], .4f); c.drawCircle(x(p), y(p), r, fill) }
                stroke.color = alpha(LINE_COLORS[3], .85f); stroke.strokeWidth = 3 * dp; c.drawCircle(x(p), y(p), r, stroke) } }
        val since = clock - deniedAt
        if (since < 2.6f) denied?.let { k ->
            val a = 1f - ease(2.3f, 2.6f, since); val z = spring(since / .3f); val r = 19 * dp
            text.textAlign = Paint.Align.LEFT; text.typeface = heavy; text.textSize = 14.5f * dp
            // Une raison longue tient sur deux lignes, de longueurs voisines.
            val room = min(width - 90 * dp, 300 * dp); var said = if (most.isEmpty()) emptyList() else coach.cut(most, room)
            if (said.size > 1) { var q = room; while (true) { q -= 6 * dp; val t = coach.cut(most, q); if (t.size > said.size) break; said = t } }
            val w = if (said.isEmpty()) 0f else said.maxOf { text.measureText(it) } + 12 * dp; val tall = r + max(0, said.size - 1) * 9 * dp
            val half = r + w / 2; val px = denyX.coerceIn(half + 10 * dp, max(half + 10 * dp, width - half - 10 * dp)) + 7 * dp * sin(since * 46f) * exp(-since * 7f)
            val py = (denyY - 72 * dp).coerceIn(110 * dp, height - dock - 30 * dp)
            c.save(); c.scale(z, z, px, py)
            fill.color = alpha(ink, a); c.drawRoundRect(px - half, py - tall, px + half, py + tall, r, r, fill)
            fill.color = alpha(ALERT, a); c.drawCircle(px - half + r, py, r - 3 * dp, fill)
            Picto.draw(c, if (atelier.busy(deniedAt)) Sign.BUILD else sign(k), px - half + r, py, r * 1.05f, alpha(PAPER, a))
            text.color = alpha(ground, a); said.forEachIndexed { i, l -> c.drawText(l, px - half + 2 * r + 2 * dp, py + (5.2f + (i - (said.size - 1) / 2f) * 18f) * dp, text) }
            c.restore()
        }
    }
    /** Place du nom de la ville : en bas a gauche, sinon la premiere, en remontant, qui ne cache ni maison, ni station, ni le geste montre. */
    private var titleOf = -9f; private var titleX = 0f; private var titleY = 0f
    private fun titleSpot(s: Sim, x0: Float, w: Float, z: Float, under: Float) {
        if (titleOf == entry) return; titleOf = entry
        val q = s.state; val spots = q.stations.map { it.pos to 22f } + q.houses.map { it.pos to 20f } + q.shops.flatMap { listOf(it.body to 40f, it.pos to 20f) }
        val all = spots + if (spots.size > 7) emptyList() else spots.flatMap { a -> spots.flatMap { b -> (1..5).map { a.first + (b.first - a.first) * (it / 6f) to 8f } } }
        val low = height - max(0f, dock) - 30 * dp - under; val top = max(this.top, north + 26 * dp) + z; val far = width - x0 - w
        var best = 1e9f; var y = low
        while (y >= top || y == low) { for (x in if (under > 0f || far - x0 < 40 * dp) listOf(x0) else listOf(x0, far)) {
            val hit = all.sumOf { (p, r) -> val m = r * cam.scale + 6 * dp; if (x(p) in x - m..x + w + m && y(p) in y - z - m..y + under + 10 * dp + m) r.toDouble() else 0.0 }.toFloat() + (low - y) / height * .5f + if (x > x0) .1f else 0f
            if (hit < best) { best = hit; titleX = x; titleY = y } }; y -= 26 * dp }
    }
    /** Le nom de la ville monte lettre a lettre, comme sur un quai ; dessous, la regle du defi. */
    private fun drawTitle(c: Canvas, s: Sim) {
        val t = clock - entry - .45f; if (t < 0f || t > stay + .8f) return
        val twist = s.state.twist; val dare = s.feat?.takeIf { s.featOpen && !s.honored && !s.state.feat && !s.featLost }; val rule = twist?.title ?: dare?.let { "${it.title} · ${s.featGoal}" }; val name = s.city.name; val x0 = side.coerceAtLeast(20 * dp)
        text.typeface = heavy; text.textAlign = Paint.Align.LEFT; text.textSize = 52 * dp
        text.measureText(name).let { w -> val room = width - 2 * x0; if (w > room) text.textSize *= room / w }
        val z = text.textSize; titleSpot(s, x0, text.measureText(name), z, if (rule == null) 0f else 56 * dp); val base = titleY
        c.save(); c.clipRect(0f, base - z, width.toFloat(), base + z * .26f)
        text.color = ink; val each = FloatArray(name.length); text.getTextWidths(name, each); var x = titleX
        for (i in name.indices) { val up = spring((t - i * .035f) / .42f).coerceAtLeast(0f); val away = ease(stay, stay + .4f, t - i * .02f)
            if (up > 0f) c.drawText(name, i, i + 1, x, base + z * 1.3f * (1f - up + away), text); x += each[i] }
        c.restore()
        if (rule == null) return
        val e = ease(.35f, .75f, t).let { 1f - (1f - it) * (1f - it) } - ease(stay + .1f, stay + .5f, t); if (e <= 0f) return
        text.textSize = 21 * dp; val room = width - x0 - 72 * dp; text.measureText(rule).let { if (it > room) text.textSize *= room / it }; val w = x0 + 34 * dp + text.measureText(rule) + 26 * dp; val h = 21 * dp; val y = base + 20 * dp + h; val o = (e - 1f) * w
        fill.color = ink; c.drawRoundRect(o - h, y - h, o + w, y + h, h, h, fill)
        val on = if ((ground and 255) < 128) ground else LINE_COLORS[2]
        if (twist != null) Picto.draw(c, sign(twist.gift), o + x0 + 12 * dp, y, 27 * dp, on) else Picto.badge(c, dare!!, o + x0 + 10 * dp, y, 34 * dp, on, ink); text.color = on; c.drawText(rule, o + x0 + 34 * dp, y + 7.4f * dp, text)
    }
    /** Materiel qui se pose sur une station. */
    private val SITED = setOf(Gift.POLE, Gift.TERMINAL, Gift.AVION, Gift.FERRY)

    /** Ce qui reste d'une piece en reserve. */
    /** Largeur d'un nombre de la barre, mesuree une fois. */
    private val wides = HashMap<Int, Float>(); private var widesAt = 0f
    private fun wideOf(n: Int): Float { if (widesAt != text.textSize) { widesAt = text.textSize; wides.clear() }; return wides.getOrPut(n) { text.measureText(n.toString()) } }
    private fun left(s: Sim, k: Gift) = when (k) { Gift.TRAM -> s.tramsFree(); Gift.WAGON -> s.wagonsFree(); Gift.POLE -> s.hubsFree(); Gift.TERMINAL -> s.airFree(); Gift.AVION -> s.planesFree(); Gift.TUNNEL -> s.tunnelsFree(); Gift.FEU -> s.lightsFree(); Gift.ROUTE -> s.roadsFree(); Gift.FERRY -> s.portsFree(); Gift.AUTOROUTE -> s.highwaysFree(); Gift.ROND -> s.roundsFree(); else -> s.bridgesFree() }
    /** En mode libre la reserve parait sans fin : son compte ne se montre qu'a l'approche du fond. */
    private fun told(g: GameState, n: Int) = !g.free || n <= 5
    private fun drawLegend(c: Canvas, s: Sim) {
        val g = s.state
        // Legende : une rangee de pastilles, les lignes puis la reserve.
        // Les moyens de transport n'apparaissent qu'une fois recus.
        val rails = if (g.road) emptyList() else s.palette()
        val works = if (g.road) listOfNotNull(Gift.PONT, Gift.TUNNEL.takeIf { s.land.hills.isNotEmpty() })
            else listOfNotNull(Gift.PONT, Gift.TUNNEL.takeIf { s.land.hills.isNotEmpty() }, Gift.POLE.takeIf { g.hubs > 0 }, Gift.TERMINAL.takeIf { g.airports > 0 })
        val rolling = if (g.road) listOfNotNull(Gift.ROUTE, Gift.AUTOROUTE.takeIf { g.highwayStock > 0 }, Gift.ROND.takeIf { g.roundStock > 0 }, Gift.FEU.takeIf { g.lightStock > 0 })
            else listOfNotNull(Gift.TRAM, Gift.WAGON.takeIf { g.wagons > 0 }, Gift.FERRY.takeIf { g.ports > 0 }, Gift.AVION.takeIf { g.airports > 0 })
        val list = rails.map { null to it } + (rolling + works).map { it to 0 }
        val n0 = rails.size
        // Chaque piece prend la place de son icone et de son nombre : jamais un compte sous l'icone d'a cote.
        text.typeface = heavy; text.textSize = 14 * dp
        val room = FloatArray(list.size) { i -> val k = list[i].first; if (k == null) 42 * dp else (if (k == Gift.ROUTE || k == Gift.AUTOROUTE) 57 else 47) * dp + if (!told(g, left(s, k))) 0f else wideOf(max(1, left(s, k))) }
        fun wide(a: Int, b: Int): Float { var w = 0f; for (i in a until b) w += room[i]; return w }
        val span = width - 2 * max(10 * dp, side - 8 * dp); val gear = n0 + rolling.size
        twoRows = upright && works.isNotEmpty() && wide(n0, list.size) > span
        val gap = if (upright || n0 == 0) 0f else 20 * dp
        val fit = min(1f, span / if (upright) max(wide(0, n0), if (twoRows) max(wide(n0, gear), wide(gear, list.size)) else wide(n0, list.size)) else wide(0, list.size) + gap)
        // Beaucoup de lignes : les pastilles se resserrent sans se toucher.
        val slim = min(1f, fit * 1.18f); val y0 = height - (if (g.road && upright) 0 else 32) * dp
        var at = 0f
        items = list.mapIndexed { i, (k, l) ->
            // Debout : la reserve au-dessus des lignes.
            if (i == 0 || upright && (i == n0 || twoRows && i == gear)) at = (width - fit * if (!upright) wide(0, list.size) + gap else if (i < n0) wide(0, n0) else if (!twoRows) wide(n0, list.size) else if (i < gear) wide(n0, gear) else wide(gear, list.size)) / 2
            if (i == n0) at += gap * fit
            val w = room[i] * fit; val goal = at + if (k == null) w / 2 else (if (k == Gift.ROUTE || k == Gift.AUTOROUTE) 32 else 26) * dp * fit
            at += w
            // Un nouveau venu pousse les autres en douceur.
            val key = k?.let { 100 + it.ordinal } ?: l
            val x = itemX[key]?.let { if (abs(goal - it) > width / 3f) goal else it + (goal - it) * min(1f, frame * 12f) } ?: goal
            itemX[key] = x
            Item(k, l, x, if (!upright || i < n0) y0 else if (twoRows && i >= gear) y0 - 98 * dp else y0 - 48 * dp, goal - (at - w), at - goal)
        }
        val disc = mix(ground, ink, .1f)
        // Ce qu'on a repris sur la carte rentre ici : un anneau bat autour de sa pastille.
        shelter(s)?.let { val low = touchY > height - dock; val r = (23f + 2.5f * sin(clock * 6f)) * dp
            if (low) { fill.color = alpha(ink, .12f); c.drawCircle(it.x - (if (it.kind == null) 0f else 2 * dp), it.y, r, fill) }
            stroke.color = alpha(ink, if (low) .9f else .5f); stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x - (if (it.kind == null) 0f else 2 * dp), it.y, r, stroke) }
        for (it in items) {
            if (it.kind == null) {
                val col = LINE_COLORS[it.line]
                // Pastille pleine : ligne en service. Anneau : couleur libre.
                used[it.line] += ((if (s.line(it.line) != null) 1f else 0f) - used[it.line]) * min(1f, frame * 12f)
                // Couleur nouvelle : le point grandit et prend sa teinte.
                if (clock >= wakes) owned[it.line] += (1f - owned[it.line]) * min(1f, frame * 7f)
                val o = owned[it.line]
                val h0 = holdPart(it.line)
                val z = slim * dp * lerp(0f, 14.5f, o) * (1f + .2f * bounce(clock - lineTap[it.line])) * (1f - .18f * h0)
                fill.color = mix(disc, col, o); c.drawCircle(it.x, it.y, z, fill)
                // Metro : double filet, comme sa voie.
                if (it.line in TRAMS until AIR) { stroke.color = ground; stroke.strokeWidth = 2.5f * dp; c.drawCircle(it.x, it.y, z * .62f, stroke) }
                if (used[it.line] < .98f) { fill.color = ground; c.drawCircle(it.x, it.y, z * .733f * o * (1f - used[it.line]), fill) }
                if (it.line >= BULLET) Picto.draw(c, when (it.line) { BULLET -> Sign.BULLET; TAXI -> Sign.TAXI; MONO -> Sign.MONO; BLIMP -> Sign.BLIMP; BALLOON -> Sign.BALLOON; KITE -> Sign.KITE; TUK -> Sign.TUK; else -> Sign.CABLE }, it.x, it.y, z * 1.24f, mix(mix(ground, col, o), PAPER, used[it.line]))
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
                val n = left(s, it.kind) - if (g.free) 0 else if (it.kind == Gift.PONT) due.first else if (it.kind == Gift.TUNNEL) due.second else 0
                val b = it.kind.ordinal
                if (stock[b] != n) { if (stock[b] >= 0) stockAt[b] = if (b == hailed && clock < hailAt) hailAt else clock; stock[b] = n }
                val z = 1f + .16f * bounce(clock - gifted) + .14f * bounce(clock - stockAt[b])
                val on = it.kind == Gift.ROUTE && tool in 1..2 || it.kind == Gift.AUTOROUTE && tool == 3
                if (on) { fill.color = if (tool != 2) LINE_COLORS[1] else ALERT; c.drawCircle(it.x - 5 * dp, it.y, 21 * dp * z, fill) }
                Picto.draw(c, if (on && tool == 2) Sign.CLOSE else sign(it.kind), it.x - 5 * dp, it.y, (if (on) 26 else 30) * dp * z * slim, if (on) PAPER else if (n > 0) ink else if (n < 0) mix(ALERT, ground, .3f * conductor.beat()) else mix(ground, ink, .25f))
                if (n > 0 && told(g, n)) {
                    text.textAlign = Paint.Align.LEFT; text.textSize = 14 * dp * slim * (1f + .4f * bounce(clock - stockAt[b])); text.color = ink
                    c.drawText(n.toString(), it.x + (if (on) 20 else 13) * dp * slim, it.y + 5 * dp, text)
                }
            }
        }
    }

    /** Confettis : les formes des stations, aux couleurs des lignes. */
    internal class Bit(val kind: Place, val color: Int, val x: Float, val y: Float, val vx: Float, val vy: Float, val size: Float, val t0: Float)
    internal val bits = ArrayList<Bit>()
    internal var party = -9f
    internal var medal = -9f
    /** Secondes qui restent a la fete en cours : le soir ne s'ouvre pas dessus. */
    val feast get() = (maxOf(medal, crown, honor) + Conductor.FEAST - clock).coerceIn(0f, Conductor.FEAST)
    internal var rank = 0
    /** Exploit : quand il est apparu sous le compteur, quand il est accompli, quand il est perdu. */
    private var pinned = 1e9f; private var honor = -9f; private var flunk = -9f
    private fun drawHonor(c: Canvas) {
        val f = sim?.feat ?: return; val t = clock - honor; if (t !in 0f..2.4f) return
        val go = ease(1.5f, 2.2f, t); val a = V2(width / 2f, height * .3f); val (bx, by) = starAt(if (sim!!.state.hard) 4 else 3); val p = a + (V2(bx + 3 * dp, by) - a) * go
        for (k in 0..1) { val halo = ((t - .1f - .16f * k) / .7f).coerceIn(0f, 1f); if (halo > 0f && halo < 1f) { stroke.color = alpha(LINE_COLORS[2], 1f - halo); stroke.strokeWidth = 10 * dp * (1f - halo); c.drawCircle(a.x, a.y, (64 + 130 * halo) * dp, stroke) } }
        val r = lerp(136 * dp * spring(t / .5f), 19 * dp, go); fill.color = ground; c.drawCircle(p.x, p.y, r * .56f, fill); Picto.badge(c, f, p.x, p.y, r, LINE_COLORS[2], INK)
        val e = ease(.3f, .6f, t) - ease(1.4f, 1.7f, t); if (e > 0f) { text.typeface = heavy; text.textAlign = Paint.Align.CENTER; text.textSize = 24 * dp; text.color = alpha(ink, e); c.drawText(f.title, a.x, a.y + 104 * dp + 12 * dp * (1f - e), text) }
    }
    /** Instant ou le record est tombe. */
    private var crown = -9f
    /** L'insigne se montre des que l'exploit est annonce, sauf s'il etait deja manque : on ne montre pas ce qu'on vient de perdre sans le savoir. */
    private fun badged(s: Sim) = s.feat != null && s.featOpen && (!s.featLost || flunk > 0f || s.honored)
    private fun crownSlot(s: Sim) = 3 + (if (s.state.hard) 1 else 0) + (if (badged(s)) 1 else 0)
    /** Etoile gagnee : elle surgit au milieu de l'ecran, tourne, puis file se ranger sous le compteur. Une couronne pour le record. */
    internal fun drawMedal(c: Canvas) { prize(c, Sign.STAR, clock - medal, rank - 1, 0f); sim?.let { prize(c, Sign.CROWN, clock - crown, crownSlot(it), 3 * dp) } }
    private fun prize(c: Canvas, sign: Sign, t: Float, slot: Int, dx: Float) {
        if (t !in 0f..2.4f) return
        val go = ease(1.5f, 2.2f, t); val a = V2(width / 2f, height * .3f); val (bx, by) = starAt(slot)
        val p = a + (V2(bx + dx, by) - a) * go; val r = lerp((if (sign == Sign.STAR) 150 else 112) * dp * spring(t / .5f), 15 * dp, go)
        val halo = ((t - .1f) / .7f).coerceIn(0f, 1f)
        if (halo < 1f) { stroke.color = alpha(LINE_COLORS[2], 1f - halo); stroke.strokeWidth = 10 * dp * (1f - halo); c.drawCircle(a.x, a.y, (60 + 120 * halo) * dp, stroke) }
        c.save(); c.translate(p.x, p.y); c.rotate(-40f * (1f - ease(0f, .6f, t)) + 360f * go)
        Picto.draw(c, sign, 0f, 0f, r * 1.18f, ground); Picto.draw(c, sign, 0f, 0f, r, LINE_COLORS[2]); c.restore()
    }
    internal fun starAt(i: Int) = side + (57 + 19 * i) * dp to (69 + 17 * starRow) * dp
    /** Les etoiles descendent d'un cran sous la barre de l'avion, et remontent quand il n'y a plus rien a gagner. */
    private var starRow = 0f; private var rowOf: Sim? = null
    private fun settleStars(s: Sim) { val z = if (s.state.game == Game.RAIL && s.wings) 1f else 0f; if (rowOf !== s) { rowOf = s; starRow = z } else starRow += (z - starRow) * min(1f, frame * 5f) }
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
        drawHonor(c)
    }

    /** Geste montre par une main fantome : d'un point a un autre, ou sur place (to nul) pour un toucher. */
    internal class Hint(val from: V2, val to: V2?, val kind: Gift? = null, val pair: Boolean = false, /** Lecon retenue une fois montree. */ val bit: Int = 0, /** Station ou maison visee : la main repart aussitot quand elle change. */ val key: Int = -1,
        /** Carreaux d'une rue a tirer : la main suit son vrai trajet, autour des batiments. */ val street: Pair<Int, Int>? = null)
    /** Trajet de la rue que ce geste poserait, coins adoucis. Vide : tout droit. */
    internal fun stroll(s: Sim, a: Int, goal: Int): List<V2> {
        val w = mutableListOf(a)
        while (w.last() != goal) { val b = Cell.toward(w.last(), goal); if (w.size > 60) return emptyList()
            if (b != goal && s.shut(b)) { w += detour(s, w.last(), goal) ?: return emptyList(); break }; w += b }
        val p = w.map(Cell::pos); if (p.size < 3) return emptyList()
        return listOf(p.first()) + (1 until p.size - 1).flatMap { i -> listOf(p[i] + (p[i - 1] - p[i]) * .3f, p[i] + (p[i + 1] - p[i]) * .3f) } + p.last()
    }
    private var strolled = emptyList<V2>()
    private var askAt = -1f
    internal fun drawHint(c: Canvas, s: Sim) {
        // La maquette a sa propre lecon : deux doigts cote a cote qui montent, et la camera se couche.
        val lean = depth >= 1f && store.tips and TILTED == 0 && s.state.phase == Phase.PLAY
        // Rien a montrer : la question ne se repose que quatre fois par seconde.
        val h = (if (clock < askAt) null else hint(s).also { if (it == null) askAt = clock + .25f }) ?: if (lean) Hint(V2(width / 2f, height * .56f + 34 * dp), V2(width / 2f, height * .56f - 34 * dp), pair = true) else null
        // Elle s'efface des qu'on touche l'ecran, et revient apres un moment sans rien faire.
        // Une phrase a l'ecran a la parole ; la main ne montre alors que les tout premiers gestes.
        val mute = !halted && !lean && coach.talks && (h?.key ?: -1) < 7000 && (if (s.state.road) store.tips and HOMES != 0 else store.lessons >= 4)
        if (h == null || drag != null || covered || mute) { idleAt = clock; return }
        if (h.key != keyed) { keyed = h.key; if (h.key >= 0) idleAt = clock }
        val x = (clock - idleAt - 1.2f) / 2.1f
        if (x < 0f) { hintOf = -1; return }
        // Deux passages, puis un long silence : la main rappelle, elle n'insiste pas. Les tout premiers pas reviennent plus vite.
        val pass = x.toInt()
        if (h.bit == 0 && !h.pair && (if (if (s.state.road) store.tips and HOMES == 0 else store.lessons < 4) pass % 5 > 2 else pass % 10 > 1)) return
        // Un passage garde son but jusqu'au bout, meme si une autre station devient la plus chargee.
        if (pass != hintOf || held?.kind != h.kind) { hintOf = pass; held = h; strolled = h.street?.let { stroll(s, it.first, it.second) } ?: emptyList() }
        drawHand(c, s, held!!, x)
    }
    private var hintOf = -1; private var held: Hint? = null; private var keyed = -1
    private fun drawHand(c: Canvas, s: Sim, h: Hint, x: Float) {
        val f = x % 1f
        val a = ease(0f, .12f, f) * (1f - ease(.8f, .95f, f))
        if (h.to == null) {
            for (d in floatArrayOf(0f, .18f)) { val q = ((f - .2f - d) / .5f).coerceIn(0f, 1f); if (q > 0f) { stroke.color = alpha(ink, .5f * (1f - q)); stroke.strokeWidth = 2.5f * dp; c.drawCircle(h.from.x, h.from.y, (14 + 26 * q) * dp, stroke) } }
            fill.color = alpha(ink, .45f * a); c.drawCircle(h.from.x, h.from.y, dp * (17f - 5f * ease(.1f, .22f, f) + 5f * ease(.3f, .42f, f)), fill)
            return
        }
        if (strolled.isNotEmpty() && h.street != null) {
            var left = ease(.16f, .72f, f) * (1 until strolled.size).sumOf { strolled[it].dist(strolled[it - 1]).toDouble() }.toFloat(); var q = strolled[0]
            path.rewind(); path.moveTo(x(q), y(q))
            for (i in 1 until strolled.size) { val b = strolled[i]; val d = q.dist(b); val t = if (d < .01f) 1f else min(1f, left / d); q = q + (b - q) * t; path.lineTo(x(q), y(q)); left -= d; if (left <= 0f) break }
            stroke.color = alpha(ink, .22f * a); stroke.strokeWidth = LINE_W * cam.scale; c.drawPath(path, stroke)
            fill.color = alpha(ink, .4f * a); c.drawCircle(x(q), y(q), dp * (19f - 6f * ease(.04f, .16f, f)), fill); return
        }
        val p = h.from + (h.to - h.from) * ease(.16f, .72f, f)
        if (h.bit != 0 && x > 3f) store.tips = store.tips or h.bit
        if (h.pair) {
            if (x > 4f) store.tips = store.tips or TILTED
            for (o in floatArrayOf(-25f, 25f)) { val px = p.x + o * dp; val py = p.y - o * .22f * dp
                stroke.color = alpha(ink, .22f * a); stroke.strokeWidth = 9 * dp; c.drawLine(px, h.from.y - o * .22f * dp, px, py, stroke)
                fill.color = alpha(ink, .45f * a); c.drawCircle(px, py, dp * (19f - 6f * ease(.04f, .16f, f)), fill) }
            return
        }
        if (h.kind == null) { stroke.color = alpha(ink, .22f * a); stroke.strokeWidth = LINE_W * cam.scale; c.drawLine(h.from.x, h.from.y, p.x, p.y, stroke) }
        else Picto.draw(c, sign(h.kind), p.x, p.y - 34 * dp, 34 * dp, alpha(ink, .75f * a))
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
            Gift.POLE -> { c.drawCircle(px, py, 10f * u, stroke); c.drawCircle(px, py, 5.5f * u, fill) }
            Gift.PONT -> { c.drawLine(px - 11 * u, py - 5 * u, px + 11 * u, py - 5 * u, stroke); c.drawArc(px - 7 * u, py - 3 * u, px + 7 * u, py + 13 * u, 180f, 180f, false, stroke) }
            Gift.LIGNE -> c.drawCircle(px, py, 9 * u, stroke)
            Gift.ROUTE, Gift.FERRY, Gift.AUTOROUTE, Gift.ROND, Gift.FEU, Gift.TUNNEL, Gift.TERMINAL, Gift.SHINKANSEN, Gift.CABLE, Gift.TAXI, Gift.MONORAIL, Gift.DIRIGEABLE, Gift.MONTGOLFIERE, Gift.CERFVOLANT, Gift.TUKTUK -> Picto.draw(c, sign(k), px, py, 26 * u, color)
            Gift.METRO -> { c.drawCircle(px, py, 10 * u, stroke); c.drawCircle(px, py, 5 * u, stroke) }
            Gift.AVION -> planeBody(c, px, py, -PI.toFloat() / 4, .62f * u, color)
        }
    }

    internal fun eye(p: V2) = V2(x(p), y(p))
    internal fun Item.eye() = V2(this.x, this.y)
    internal fun hint(s: Sim): Hint? {
        val g = s.state
        // Arret de la premiere alerte : apres le conseil, la main montre comment repartir.
        if (halted) return if (clock - haltedAt > 5f) Hint(V2(button(1), 40 * dp), null) else null
        if (g.phase == Phase.PLAY && g.road) return roadHint(s)
        if (g.phase != Phase.PLAY || g.stations.size < 2) return null
        // Une station oubliee passe d'abord, tant que le geste n'est pas connu.
        if (store.lessons >= 4 && store.tips and BENT == 0 && g.day < 8) detour(s)?.let { return it }
        // Une locomotive qui dort se rappelle, tant qu'aucune etoile n'est gagnee.
        if (s.tramsFree() > 0 && store.lessons >= 4 && green(s)) { if (sleepy < 0f || sleepy > g.time) sleepy = g.time; if (g.time - sleepy > 8f) spare(s)?.let { return it } } else sleepy = -1f
        if (store.lessons >= 4) return modeHint(s)
        val done = when (store.lessons) {
            0 -> g.network.isNotEmpty()
            1 -> g.network.any { it.stops.size >= 3 }
            2 -> store.tips and CROWD != 0 || g.day >= 2
            else -> g.network.size > 1 && s.tramsFree() == 0 || g.day >= 3
        }
        if (done) store.lessons++
        if (store.lessons in 2..3) stray(s)?.let { return it }
        return when (store.lessons) {
            0 -> { val a = g.stations[0]; Hint(eye(a.pos), eye(g.stations.filter { it !== a }.minBy { it.pos.dist(a.pos) }.pos)) }
            1 -> g.network.firstOrNull()?.let { l -> s.handle(l, true)?.let { h -> g.stations.filter { it.id !in l.stops }.minByOrNull { it.pos.dist(h) }?.let { Hint(eye(h), eye(it.pos)) } } }
            // Une forme va vers la meme forme : toucher une station le montre.
            2 -> g.stations.filter { x -> x.waiting.size >= 2 && g.network.any { x.id in it.stops } }.maxByOrNull { it.waiting.size }?.let { Hint(eye(it.pos), null) }
            // Une seconde ligne, qui recoit sa locomotive d'elle-meme ; sinon la locomotive va ou l'on attend le plus.
            3 -> if (g.network.size < 2 && s.lineFree() != null) fresh(s, g.stations.maxBy { it.waiting.size }) else spare(s)
            else -> null
        }
    }

    private fun spare(s: Sim): Hint? { if (s.tramsFree() <= 0) return null; val c = chip(Gift.TRAM) ?: return null
        val l = s.state.network.filter { it.id < AIR && it.tracks.isNotEmpty() }.maxByOrNull { l -> (l.stops.size + l.stops.sumOf { s.station(it).waiting.size }) / s.state.fleet.count { it.line == l.id }.coerceAtLeast(1).toFloat() } ?: return null
        return Hint(c.eye(), eye(l.tracks[0].let { it.at(it.length / 2) }), Gift.TRAM) }
    /** Ouvrir une ligne depuis cette station vers la plus proche d'une autre forme, sans pont s'il n'en reste pas. */
    private fun fresh(s: Sim, from: Station): Hint? { val dry = s.bridgesFree() <= 0
        return s.state.stations.filter { o -> o.kind != from.kind && s.state.network.none { from.id in it.stops && o.id in it.stops } && (!dry || (1..24).none { s.land.water(from.pos + (o.pos - from.pos) * (it / 24f)) }) }.minByOrNull { it.pos.dist(from.pos) }?.let { Hint(eye(from.pos), eye(it.pos)) } }
    /** Aucune etoile encore dans cette ville, dans une partie ordinaire : le joueur apprend. */
    private fun green(s: Sim) = !demo && s.state.run { !free && !hard && daily == 0 } && store.best(s.state) < s.aims[0]
    /** Premiere alerte : le temps s'arrete une fois, et le conseil dit quoi faire. */
    private var haltAt = -1f; internal var halted = false; private var haltedAt = -9f
    private fun halt(s: Sim) {
        if (halted && speed != 0) halted = false
        if (covered) wipedAt = clock
        if (haltAt < 0f) return
        // Un menu, le soir, ou une station deja soulagee : la lecon attend une vraie alerte.
        if (covered || s.state.phase != Phase.PLAY || speed == 0 || s.danger() < .02f) { haltAt = -1f; return }
        if (clock < haltAt || drag != null) return
        haltAt = -1f; store.tips = store.tips or (if (s.state.road) 16384 else 8192); speed = 0; halted = true; haltedAt = clock
        (s.state.stations.map { it.pos to it.overload } + s.state.shops.map { it.body to it.overload }).maxByOrNull { it.second }?.first?.let { p -> val m = 40 * dp; if (x(p) !in m..width - m || y(p) !in top + m..height - dock - m) beacon.go(p) }
    }
    private var sleepy = -1f

    /** Station oubliee ou l'on attend deja : tirer jusqu'a elle le bout de ligne le plus proche, ou une ligne neuve, sans franchir l'eau s'il ne reste aucun pont. */
    private fun stray(s: Sim): Hint? {
        val g = s.state; val lost = g.stations.filter { x -> x.waiting.size >= 2 && g.network.none { x.id in it.stops } }.maxByOrNull { it.waiting.size } ?: return null
        val dry = s.bridgesFree() <= 0
        fun clear(a: V2) = !dry || (1..24).none { s.land.water(a + (lost.pos - a) * (it / 24f)) }
        val ends = g.network.filter { it.mode == Mode.TRAM && !it.loop }.flatMap { l -> listOfNotNull(s.handle(l, false), s.handle(l, true)) }.filter(::clear)
        val near = ends.minByOrNull { it.dist(lost.pos) }
        // Plutot une ligne neuve qu'une ligne interminable.
        if (near != null && s.lineFree() != null && g.network.any { l -> l.stops.size >= 5 && (s.handle(l, false) == near || s.handle(l, true) == near) }) g.stations.filter { it.kind != lost.kind && it !== lost && clear(it.pos) }.minByOrNull { it.pos.dist(lost.pos) }?.let { return Hint(eye(it.pos), eye(lost.pos), key = lost.id) }
        val from = near ?: if (s.lineFree() == null) null else g.stations.filter { it !== lost && it.kind != lost.kind && clear(it.pos) }.minByOrNull { it.pos.dist(lost.pos) }?.pos
        return from?.let { Hint(eye(it), eye(lost.pos), key = lost.id) }
    }

    /** Station sans ligne au bord d'une voie : la main tire la voie jusqu'a elle. Seulement si c'est plus court que de prolonger un bout. */
    internal fun detour(s: Sim): Hint? {
        val g = s.state; val dry = s.bridgesFree() <= 0
        for (x in g.stations) { if (g.time - x.born < 6f || g.network.any { x.id in it.stops }) continue
            var best: V2? = null; var least = 130f
            for (l in g.network) if (l.id < TRAMS) for (t in l.tracks) { val m = t.near(x.pos).coerceIn(t.length * .2f, t.length * .8f); val p = t.at(m); val d = p.dist(x.pos)
                if (d in 30f..least && (!dry || (0..12).none { s.land.water(p + (x.pos - p) * (it / 12f)) }) && !s.land.hill(p)) { least = d; best = p } }
            val end = g.network.filter { it.id < TRAMS && !it.loop }.flatMap { listOfNotNull(s.handle(it, false), s.handle(it, true)) }.minOfOrNull { it.dist(x.pos) } ?: 1e9f
            best?.takeIf { least < end * .9f }?.let { return Hint(eye(it), eye(x.pos), key = 7000 + x.id) } }
        return null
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
        for ((line, bit) in OWN) if (!done(bit) && s.line(line) != null) mark(bit)
        val full = g.stations.sortedByDescending { it.waiting.size }
        if (!done(HUBBED) && g.stations.any { it.hub }) mark(HUBBED)
        if (!done(32) && g.stations.count { it.port } >= 2) mark(32)
        if (!done(256) && g.fleet.any { it.line < TRAMS && it.wagons > it.base }) mark(256)
        return when {
            !done(256) && s.wagonsFree() > 0 && g.day < 6 && g.delivered >= 6 && g.fleet.any { it.line < TRAMS && s.room(it) } -> chip(Gift.WAGON)?.let { k ->
                // Vers la ligne la plus chargee : le wagon y trouve son train.
                val l = g.network.filter { l -> g.fleet.any { it.line == l.id && l.id < TRAMS && s.room(it) } }.maxBy { l -> l.stops.sumOf { s.station(it).waiting.size } }; Hint(k.eye(), eye(s.station(l.stops.maxBy { s.station(it).waiting.size }).pos), Gift.WAGON, key = 5000 + l.id) }
            !done(HUBBED) && s.hubsFree() > 0 -> chip(Gift.POLE)?.let { Hint(it.eye(), eye(full[0].pos), Gift.POLE) }
            !done(32) && s.portsFree() > 0 -> chip(Gift.FERRY)?.let { k -> s.shores().firstOrNull()?.let { (a, b) -> Hint(k.eye(), eye((if (a.port) b else a).pos), Gift.FERRY) } }
            // Un embarcadere ou un aeroport deja pose se reprend : du quai vers la barre.
            !done(TAKEN) && g.stations.any { it.port || it.air } -> g.stations.first { it.port || it.air }.let { x -> val k = if (x.port) Gift.FERRY else Gift.TERMINAL
                chip(k)?.let { Hint(eye(if (x.port) s.shore(x) ?: x.pos else s.field(x).let { it.mid + it.axis * 56f }), it.eye(), k, bit = TAKEN) } }
            !done(4) && s.metroFree() != null -> if ((s.nextLine(picked) ?: 0) in TRAMS until AIR) Hint(eye(full[0].pos), eye(full[1].pos)) else items.firstOrNull { it.kind == null && it.line == s.metroFree() }?.let { Hint(it.eye(), null) }
            // Telepherique, shinkansen : toucher la pastille, puis relier deux stations a la bonne distance.
            !done(2048) && s.owned(BULLET + 1) && s.line(BULLET + 1) == null -> special(s, BULLET + 1, full)
            !done(4096) && s.owned(BULLET) && s.line(BULLET) == null -> special(s, BULLET, full)
            OWN.any { (l, bit) -> !done(bit) && s.owned(l) && s.line(l) == null } -> special(s, OWN.first { (l, bit) -> !done(bit) && s.owned(l) && s.line(l) == null }.first, full)
            !done(8) && s.airFree() > 0 -> chip(Gift.TERMINAL)?.let { c ->
                val a = g.stations.firstOrNull { it.air }
                val to = if (a == null) full[0] else g.stations.maxBy { it.pos.dist(a.pos) }.takeIf { it.pos.dist(a.pos) >= Sim.AIR_GAP }
                to?.let { Hint(c.eye(), eye(it.pos), Gift.TERMINAL) }
            }
            // Avion en reserve : sur un aeroport. Puis, des le troisieme aeroport, le tirer vers une autre destination.
            !done(16) && s.planesFree() > 0 && g.stations.count { it.air } > 1 -> chip(Gift.AVION)?.let { c -> Hint(c.eye(), eye(g.stations.filter { it.air }.maxBy { it.waiting.size }.pos), Gift.AVION) }
            !done(512) && g.stations.count { it.air } > 2 -> g.fleet.firstOrNull { flies(it.line) && it.stopped }?.let { t -> g.stations.firstOrNull { it.air && it.id !in s.line(t.line)!!.stops }?.let { Hint(eye(plane(s, t).first), eye(it.pos), Gift.AVION) } }
            // Une file deja longue, et plusieurs lignes : ou vont-ils tous ?
            !done(CROWD) && g.day >= 2 && g.network.size > 2 -> full[0].takeIf { it.waiting.size >= 5 }?.let { Hint(eye(it.pos), null) }
            else -> null
        }
    }

    internal fun special(s: Sim, line: Int, full: List<Station>): Hint? {
        val (a, b) = full.firstNotNullOfOrNull { a -> full.firstOrNull { it !== a && it.kind != a.kind && s.fits(line, a.id, it.id) }?.let { a to it } } ?: return null
        return if (s.nextLine(picked) == line) Hint(eye(a.pos), eye(b.pos)) else items.firstOrNull { it.kind == null && it.line == line }?.let { Hint(it.eye(), null) }
    }

    private var lonelyKey = -1; private var lonelyAt: Pair<House, V2>? = null
    private fun lonely(s: Sim): Pair<House, V2>? {
        val g = s.state; val key = s.net.version * 4096 + g.houses.size * 64 + g.time.toInt() / 4 % 64; if (key == lonelyKey) return lonelyAt; lonelyKey = key
        lonelyAt = g.houses.filter { g.time - it.born > 8f && !s.net.touches(it.cell) }.minByOrNull { it.born }?.let { h ->
            val b = g.shops.filter { it.color == h.color }.minByOrNull { it.pos.dist(h.pos) } ?: return@let null; val homes = g.houses.map { it.cell }.toSet()
            val street = s.net.nodes.filter { it !in homes && it !in s.net.dead && s.net.rest(it, b.cell) < 1e8f }.map(Cell::pos).minByOrNull { it.dist(h.pos) }
            h to (street?.takeIf { it.dist(h.pos) < b.pos.dist(h.pos) } ?: b.pos) }
        return lonelyAt
    }

    /** La maison qui gagnerait le plus a une autoroute, et son batiment : meme couleur, deja relies, loin, et rien au milieu. */
    private fun far(s: Sim): Pair<House, Shop>? { if (clock - farAt > 1f || clock < farAt || farOf !== s) { farAt = clock; farOf = s
        farthest = s.state.houses.flatMap { h -> s.state.shops.filter { it.color == h.color }.map { h to it } }.filter { (h, b) -> h.pos.dist(b.pos) > Sim.HIGHWAY_MIN * 1.3f && s.net.length(h.cell, b.cell) < 1e8f }.sortedByDescending { (h, b) -> h.pos.dist(b.pos) }.take(6).firstOrNull { (h, b) -> !s.net.walled(h.cell, b.cell) } }
        return farthest }
    private var farAt = -9f; private var farOf: Sim? = null; private var farthest: Pair<House, Shop>? = null
    internal fun roadHint(s: Sim): Hint? {
        val g = s.state
        // Gomme en main : la main ne montre pas de tracer, mais comment la rendre, tant que rien n'a ete efface.
        if (tool == 2) return null
        fun done(bit: Int) = store.tips and bit != 0
        fun mark(bit: Int) { if (!done(bit)) store.tips = store.tips or bit }
        val way = 64; val ring = 128
        if (g.highways.isNotEmpty()) mark(way)
        if (g.rounds.isNotEmpty()) mark(ring)
        if (g.lights.isNotEmpty()) mark(1024)
        if (g.delivered >= 60) mark(HOMES)
        val knot = s.net.nodes.firstOrNull { s.net.crossing(it) && s.roomy(it) }
        habits.hint(s)?.let { return it }
        return when {
            // Une maison sans route : la tirer jusqu'au batiment de sa couleur.
            s.roadsFree() > 3 && g.houses.isNotEmpty() && g.houses.none { s.net.touches(it.cell) } -> g.houses[0].let { h -> g.shops.firstOrNull { it.color == h.color }?.let { Hint(eye(h.pos), eye(it.pos), street = h.cell to it.cell) } }
            // Puis chaque maison qui attend encore sa route, jusqu'a la rue la plus proche qui mene chez elle.
            !done(HOMES) && s.roadsFree() > 2 && lonely(s) != null -> lonely(s)!!.let { (h, to) -> Hint(eye(h.pos), eye(to), key = h.id, street = h.cell to Cell.of(to)) }
            !done(way) && s.highwaysFree() > 0 && far(s) != null -> if (tool != 3) chip(Gift.AUTOROUTE)?.let { Hint(it.eye(), null) }
                else far(s)!!.let { (h, b) -> Hint(eye(h.pos), eye(b.pos)) }
            !done(ring) && s.roundsFree() > 0 && knot != null -> chip(Gift.ROND)?.let { Hint(it.eye(), eye(Cell.pos(knot)), Gift.ROND) }
            !done(1024) && s.lightsFree() > 0 && knot != null -> chip(Gift.FEU)?.let { Hint(it.eye(), eye(Cell.pos(knot)), Gift.FEU) }
            else -> null
        }
    }

    // ================================================================ gestes
    internal sealed interface Drag {
        class New(val from: Int) : Drag
        /** touch : a cette distance, repasser sur le dernier arret le decroche ; 0 tant que le doigt n'en est pas sorti. */
        class End(val line: Int, val end: Boolean, var touch: Float = 0f) : Drag
        class Seg(val line: Int, val a: Int, val b: Int) : Drag
        /** Cable de telepherique : tire, il se decroche de la station free et reste tenu a from. set : il vient d'y etre pose. */
        class Rope(val line: Int, val from: Int, val free: Int, val set: Boolean = false) : Drag
        /** back : repris sur la carte, il attend de rentrer. */
        class Item(val kind: Gift, val back: Boolean = false, /** Carrefour d'ou il vient. */ val home: Int = -1) : Drag
        /** Piece de la palette. fresh : elle en sort tout juste ; away : elle l'a quittee. */
        class Brick(val brick: Atelier.Brick, val fresh: Boolean) : Drag { var away = !fresh }
        /** Embarcadere, aeroport ou pole sous le doigt : il se detache des qu'on tire. */
        class Gear(val id: Int, val kind: Gift) : Drag
        class Car(val id: Int) : Drag
        class Plane(val id: Int) : Drag
        class Wagon(val id: Int, val loco: Boolean = false) : Drag
        /** Autoroute tendue depuis ce carreau. */
        class Way(val from: Int, /** Autoroute reprise par un bout, sinon -1. */ val old: Int = -1) : Drag
        /** Route en cours : carreaux deja parcourus par ce trait. */
        class Road(val way: MutableList<Int>, var p: V2) : Drag { /** Ce qu'il reste du tour d'un batiment ; refus deja dit. */ val round = ArrayList<Int>(); var told = false; var balked = ""; /** Troncons poses par ce trait, et non deja la. */ val own = ArrayList<Boolean>(); /** Maison reliee en passant : le trait repart d'a cote si le doigt continue. */ var home = -1; var rest = false; /** Longueur du trait, maison, carreau d'a cote. */ val stubs = ArrayList<Triple<Int, Int, Int>>() }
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
    /** Un trace est en cours. */
    val busy get() = drag != null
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
    private var pressAt = 0f
    /** Embarcadere ou piste sous le doigt, a cote de la station qui les porte. */
    internal fun gearAt(s: Sim, p: V2): Pair<Station, Gift>? {
        val r = min(34f, reach() * .55f); var best: Pair<Station, Gift>? = null; var d = r
        for (x in s.state.stations) {
            if (x.pos.dist(p) < 22f) continue
            if (x.port) s.quay(x)?.let { q -> val l = q.dist(x.pos); val b = s.shore(x)!!; val a = if (b.dist(x.pos) > PATH) b - (q - x.pos).unit() * 20f else if (l > 34f) x.pos + (q - x.pos) * (30f / l) else q; val e = distToSegment(p, a, q); if (e < d && q.dist(p) < x.pos.dist(p) * 1.2f) { d = e; best = x to Gift.FERRY } }
            if (x.air) s.field(x).let { f -> for (o in if (x.strip < 8) floatArrayOf(-74f, 74f) else floatArrayOf(-74f, -37f, 0f, 37f, 74f)) { val e = p.dist(f.mid + f.axis * o); if (e < d) { d = e; best = x to Gift.TERMINAL } } }
        }
        return best
    }
    private fun undress(x: Station) { hit(x.id, clock, -.2f); hubAt.remove(x.id); airAt.remove(x.id); airAt.remove(-x.id); fields.remove(x.id); store.tips = store.tips or TAKEN }
    /** Il quitte la station et suit le doigt : pose ailleurs, il y reste ; lache dans le vide ou dans la barre, il rentre en reserve. */
    private fun take(s: Sim, x: Station, k: Gift) {
        val at = if (k == Gift.FERRY) s.shore(x) ?: x.pos else x.pos
        if (!s.strip(x, k)) { drag = Drag.Hud; return }
        undress(x); heldX = x(at); heldY = y(at); heldK = 1f; heldA = 0f; drag = Drag.Item(k, true)
    }
    /** Pastille ou rentre ce que le doigt tient. */
    private fun shelter(s: Sim): Item? = when (val g = drag) {
        is Drag.Item -> if (g.back) chip(g.kind) else null
        is Drag.New -> if (lent) items.firstOrNull { it.kind == null && it.line == picked } else null
        is Drag.Car -> if (moved) s.state.fleet.firstOrNull { it.id == g.id }?.let(::source) else null
        is Drag.Plane -> if (moved) chip(Gift.AVION) else null
        else -> null
    }
    /** Station frolee par la ligne en main, et depuis quand. */
    private var brush = -1
    private var brushAt = 0f
    private var brushP = V2(0f, 0f)
    /** Dernier instant ou la station tenue n'avait rien a detacher. */
    private var bareAt = 0f
    private var landing = false
    /** Dernier point du geste : la station a portee est bien celle qu'on vise. */
    private fun land(s: Sim, px: Float, py: Float) { landing = true; move(s, px, py); landing = false; brush = -1 }
    /** Pour tracer comme pour detacher, on part de la station : l'anneau previent avant de changer de geste. */
    private fun held(s: Sim, g: Drag.New): Float { val x = s.station(g.from)
        if (moved || s.gear(x) == null && s.state.fleet.none { it.stopped && it.from == x.id && it.line != SEA && !flies(it.line) && !soars(it.line) }) { bareAt = clock; return 0f }
        return ((clock - max(pressAt, bareAt) - .35f) / .55f).coerceIn(0f, 1f) }
    internal fun drawHold(c: Canvas, s: Sim) { val g = drag as? Drag.New ?: return; val k = held(s, g); if (k <= 0f) return
        val at = s.station(g.from).pos; val r = 38 * dp; val px = x(at); val py = y(at); stroke.strokeWidth = 5 * dp; stroke.color = alpha(ink, .2f); c.drawCircle(px, py, r, stroke)
        stroke.color = ink; c.drawArc(px - r, py - r, px + r, py + r, -90f, 360f * k, false, stroke) }
    /** Deux doigts poses presque ensemble : le premier voulait zoomer, ni tracer ni gommer. */
    private fun unpinch(s: Sim) {
        if (swipe != null) intact?.let { s.repave(it) }
        (drag as? Drag.Road)?.let { g -> while (g.way.size > 1) { val a = g.way.removeAt(g.way.size - 1); if (g.own.removeAt(g.own.size - 1)) s.undoRoad(a, g.way.last()) }; unstub(s, g, 1) }
    }
    /** Le trait recule : les maisons reliees plus loin en passant se detachent. */
    private fun unstub(s: Sim, g: Drag.Road, n: Int) { g.stubs.removeAll { (at, home, side) -> (at > n || n == 1).also { if (it) s.undoRoad(home, side) } } }
    internal fun checkHold() {
        if (brush >= 0 && drag != null && clock - brushAt > .12f) sim?.let { move(it, touchX, touchY) }
        // Rester appuye sur une station equipee detache ce qu'elle porte.
        val g = drag
        if ((g is Drag.New || g is Drag.Tap) && !moved && if (g is Drag.New) held(s = sim ?: return, g) >= 1f else clock - pressAt > .5f) sim?.let { s ->
            val x = s.station(if (g is Drag.New) g.from else (g as Drag.Tap).from)
            // Une rame a quai se prend de la meme facon.
            s.state.fleet.firstOrNull { it.stopped && it.from == x.id && it.line != SEA && !flies(it.line) && !soars(it.line) }?.let { over = -1; grab(s, it, x.pos); buzz(HapticFeedbackConstants.LONG_PRESS); return }
            val k = s.gear(x) ?: return@let
            take(s, x, k); buzz(HapticFeedbackConstants.LONG_PRESS); return
        }
        // Appui long sur un rond-point ou un feu : il se reprend, et se pose ailleurs.
        if (g is Drag.Road && !moved && clock - pressAt > .45f) sim?.let { s ->
            fun take(l: MutableList<Int>, k: Gift): Boolean { val n = l.minByOrNull { Cell.pos(it).dist(g.p) }?.takeIf { Cell.pos(it).dist(g.p) < max(18f, reach() * .6f) } ?: return false; if (s.state.hard) { s.refuse(Sim.LASTING); drag = Drag.Hud; return true }
                l.remove(n); drag = Drag.Item(k, true, n); heldX = x(Cell.pos(n)); heldY = y(Cell.pos(n)); heldK = 1f; heldA = 0f; buzz(HapticFeedbackConstants.LONG_PRESS); return true }
            if (take(s.state.rounds, Gift.ROND) || take(s.state.lights, Gift.FEU)) return
        }
        val h = drag as? Drag.Hold ?: return
        if (sim?.line(h.line) != null && clock - h.t0 > .8f) {
            picked = -1; sim?.let { s -> s.line(h.line)?.let { l -> drop(s, l) } }; buzz(HapticFeedbackConstants.LONG_PRESS); drag = Drag.Hud }
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val s = sim ?: return false
        pen = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        val was = hover
        hover = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) -1 else near(s, cam.world(e.x, e.y), reach())?.id ?: -1
        if (hover != was) stir()
        if (hover >= 0 && hover != was) buzz(HapticFeedbackConstants.CLOCK_TICK)
        return true
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (demo) return false
        val s = sim ?: return false; stir()
        if (covered) {
            // Seul un toucher commence pendant l'arret final le passe, une fois la cause affichee.
            if (e.actionMasked == MotionEvent.ACTION_DOWN) skips = s.state.phase == Phase.OVER && !hidden && clock - coveredAt > 1f
            else if (e.actionMasked == MotionEvent.ACTION_UP && skips) { skips = false; if (!hidden) onSkip() }
            return true
        }
        // Paume posee : tant que le stylet touche, les autres contacts sont ignores.
        val stylus = (0 until e.pointerCount).firstOrNull { e.getToolType(it) == MotionEvent.TOOL_TYPE_STYLUS || e.getToolType(it) == MotionEvent.TOOL_TYPE_ERASER }
        if (stylus != null) {
            val mine = e.actionIndex == stylus
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> if (mine) {
                    // Ce que la paume avait commence se defait.
                    if (drag != null) { unpinch(s); giveBack(); cancel() }
                    gesture = null; pen = true; requestUnbufferedDispatch(e)
                    down(s, e.getX(stylus), e.getY(stylus), e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0 || e.getToolType(stylus) == MotionEvent.TOOL_TYPE_ERASER)
                }
                MotionEvent.ACTION_MOVE -> {
                    for (h in 0 until e.historySize) move(s, e.getHistoricalX(stylus, h), e.getHistoricalY(stylus, h))
                    move(s, e.getX(stylus), e.getY(stylus))
                }
                // Un geste vif peut finir plus loin que son dernier mouvement recu : on y va d'abord.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (mine) { land(s, e.getX(stylus), e.getY(stylus)); up(s, e.getX(stylus), e.getY(stylus)) }
                MotionEvent.ACTION_CANCEL -> { giveBack(); cancel() }
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pen = false; gesture = null; down(s, e.x, e.y, false) }
            MotionEvent.ACTION_POINTER_DOWN -> { if (e.pointerCount == 2 && e.eventTime - e.downTime < 250 && hypot(e.getX(0) - downX, e.getY(0) - downY) < 20 * dp) unpinch(s); giveBack(); cancel(); if (e.pointerCount == 2) gesture = Gesture(e) }
            MotionEvent.ACTION_MOVE -> {
                val g = gesture
                if (g != null) { if (e.pointerCount >= 2) twoFingers(g, e) }
                else { for (h in 0 until e.historySize) move(s, e.getHistoricalX(h), e.getHistoricalY(h)); move(s, e.x, e.y) }
            }
            MotionEvent.ACTION_POINTER_UP -> Unit
            MotionEvent.ACTION_UP -> { if (gesture == null) { land(s, e.x, e.y); up(s, e.x, e.y) }; gesture?.let(::settleNorth); gesture = null }
            MotionEvent.ACTION_CANCEL -> { giveBack(); cancel(); gesture = null }
        }
        return true
    }

    internal fun cancel() { sim?.let(::release); sim?.let(::mend); swipe?.let { w -> if (sim?.lacks(w) == true) { wiped = w; wipedAt = clock }; swipe = null }; sim?.lifted(); drag = null; over = -1; brush = -1; hover = -1; if (lent) { lent = false; picked = -1 } }
    /** Le doigt passe vraiment sur la station, pas seulement a cote. */
    private fun core() = max(20f, reach() * .6f)
    /** Decroche un arret ; faux si un pont manque pour refermer la ligne. */
    private fun detach(s: Sim, l: Line, id: Int): Boolean {
        if (l.stops.size <= 2) s.undo(l) else s.remove(l, id); if (s.line(l.id) != null && id in l.stops) return false
        hit(id, clock, -.2f); buzz(HapticFeedbackConstants.CLOCK_TICK); return true
    }
    /** La ligne n'a plus qu'un arret : le doigt en retrace une de la meme couleur, depuis lui. */
    private var lent = false
    private fun again(line: Int, from: Int) { picked = line; lent = true; drag = Drag.New(from) }

    /** Rond-point ou feu repris puis lache ailleurs : il se repose d'ou il vient. */
    private fun sit(g: Drag.Item) = g.home >= 0 && sim?.putBack(g.kind, g.home) == true && true.also { rings += Ring(Cell.pos(g.home), clock, LINE_COLORS[4], 60f) }
    /** Geste interrompu : l'objet tenu rentre seul. */
    internal fun giveBack() {
        when (val g = drag) {
            is Drag.Item -> if (!sit(g)) flies += Fly(g.kind, heldX, heldY, ink, clock)
            is Drag.Car -> if (moved) sim?.state?.fleet?.firstOrNull { it.id == g.id }?.let { land(it.id) }
            is Drag.Plane -> if (moved) land(g.id)
            else -> Unit
        }
    }

    internal fun down(s: Sim, px: Float, py: Float, erase: Boolean) {
        s.settle(); val hard = s.state.hard
        downX = px; downY = py; moved = false; velX = 0f; velY = 0f; pressAt = clock
        touchX = px; touchY = py; over = -1; hover = -1
        val p = cam.world(px, py); finger = p
        if (finder.on) { finder.down(s, px, py); return }
        if (lens > .5f && hypot(px - button(SOLID), py - north) < 23 * dp) { finder.open(s); buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return }
        if (aside > .5f && hypot(px - button(2), py - north) < 23 * dp) { ride.next(s, true); drag = Drag.Hud; return }
        if (needle > .5f && hypot(px - button(4), py - north) < 23 * dp) { if (ride.on) ride.leave() else homing = true; s.events += Event.Tap(1); buzz(HapticFeedbackConstants.CLOCK_TICK); drag = Drag.Hud; return }
        for (i in 0..4) if (hypot(px - button(i), py - 40 * dp) < 21.5f * dp) {
            if (i == SOLID) { solid(!solid); store.solid = solid; tapAt[i] = clock; s.events += Event.Tap(if (solid) 4 else 1); buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return }
            if (i < 3) speed = i else onMenu()
            tapAt[i] = clock; s.events += Event.Tap(i)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            drag = Drag.Hud
            return
        }
        if (atelier.down(s, px, py)) { axe = -1; return }
        if (coach.down(px, py)) { axe = -1; velX = 0f; velY = 0f; s.events += Event.Tap(3); buzz(HapticFeedbackConstants.CLOCK_TICK); drag = Drag.Hud; return }
        if (beacon.down(s, px, py)) { axe = -1; velX = 0f; velY = 0f; drag = Drag.Hud; return }
        // A bord : toucher un autre vehicule y monte, son propre train sonne, le reste redescend.
        if (ride.on) { val v = ride.pick(s, px, py); if (v != null && !ride.isOn(v)) ride.board(s, v) else v?.let { i -> s.state.fleet.firstOrNull { it.id == i } }?.let(::cheer) ?: ride.leave(); axe = -1; drag = Drag.Hud; return }
        if (ride.live) { axe = -1; drag = Drag.Hud; return }
        val cut = axeSpot(); val had = axe; axe = -1
        if (cut != null && hypot(px - cut.first, py - cut.second) < 24 * dp) { s.line(had)?.let { l -> drop(s, l) }; buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return }
        wipeSpot()?.let { (qx, qy) -> if (hypot(px - qx, py - qy) < 24 * dp) { val ok = wiped?.let(s::repave) == true; wiped = null; stockAt[Gift.ROUTE.ordinal] = clock; if (ok) { s.events += Event.Linked(0, 2); buzz(HapticFeedbackConstants.CONFIRM) } else { touchX = px; touchY = py; s.refuse("Tout ne peut pas revenir ici", Gift.ROUTE) }; drag = Drag.Hud; return } }
        backSpot()?.let { (qx, qy) -> if (hypot(px - qx, py - qy) < 24 * dp) { val ok = pared?.takeIf { it.id == back }?.let { s.regrow(it.id, it.stops, it.loop, it.bends) } ?: s.revive(back); pared = null; if (ok) lineTap[back] = clock; back = -1; buzz(if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT); drag = Drag.Hud; return } }
        items.firstOrNull { px > it.x - it.left && px <= it.x + it.right && abs(py - it.y) < 26 * dp }?.let {
            if (cut != null && it.kind == null && it.line == had) { lineTap[had] = clock; s.events += Event.Tap(had); drag = Drag.Hud; return }
            drag = when {
                it.kind == null && !s.owned(it.line) -> Drag.Hud
                it.kind == null -> { tool = rest(s); Drag.Hold(it.line, clock) }
                it.kind == Gift.ROUTE -> Drag.Tool
                it.kind == Gift.AUTOROUTE -> { tool = if (tool == 3) 1 else 3; s.events += Event.Tap(tool); buzz(HapticFeedbackConstants.CLOCK_TICK); Drag.Hud }
                it.kind == Gift.FERRY && s.portsFree() > 0 || it.kind == Gift.ROND && s.roundsFree() > 0 || it.kind == Gift.FEU && s.lightsFree() > 0 || it.kind == Gift.TERMINAL && s.airFree() > 0 -> Drag.Item(it.kind!!)
                it.kind == Gift.TRAM && s.tramsFree() > 0 || it.kind == Gift.WAGON && s.wagonsFree() > 0 || it.kind == Gift.POLE && s.hubsFree() > 0 || it.kind == Gift.AVION && s.planesFree() > 0 -> Drag.Item(it.kind)
                else -> {
                    // Reserve vide : on le dit, plutot que de laisser le doigt tirer dans le vide.
                    val none = when (it.kind) { Gift.FERRY -> "Aucun port"; Gift.ROND -> "Aucun rond-point"; Gift.FEU -> "Aucun feu"; Gift.TERMINAL -> "Aucun aéroport"
                        Gift.TRAM -> "Aucune locomotive"; Gift.WAGON -> "Aucun wagon"; Gift.POLE -> "Aucune grande gare"; Gift.AVION -> "Aucun avion"; else -> null }
                    if (none != null) { touchX = px; touchY = py; s.refuse("$none en réserve", it.kind) }
                    Drag.Hud
                }
            }
            when (drag) {
                is Drag.Hold -> { lineTap[it.line] = clock; s.events += Event.Tap(it.line) }
                is Drag.Item -> { heldX = it.x; heldY = it.y; heldK = 1f; heldA = 0f; s.events += Event.Grab(WORLD_W / 2) }
                is Drag.Tool -> { tool = if (tool == 1 && !hard) 2 else 1; stockAt[Gift.ROUTE.ordinal] = clock; s.events += Event.Tap(tool); buzz(HapticFeedbackConstants.CLOCK_TICK) }
                else -> Unit
            }
            return
        }
        if (erase && tool > 0) { if (hard) { s.refuse(Sim.LASTING); drag = Drag.Hud; return }; wipe(s); drag = Drag.Dig; move(s, px, py); return }
        if (erase) { drag = Drag.Erase; move(s, px, py); return }
        if (store.penOnly && !pen) { drag = Drag.Pan; return }
        if (tool == 2) { wipe(s); drag = Drag.Dig; move(s, px, py); return }
        if (s.state.road && habits.down(s, p)) { drag = Drag.Hud; return }
        if (tool == 1) { wiped = null; drag = Drag.Road(mutableListOf(rootAt(s, p)?.let { c -> if (s.state.shops.any { it.cell == c }) s.door(c) ?: c else c } ?: Cell.of(near(s, p, reach())?.pos ?: p)), p); s.events += Event.Grab(p.x); return }
        if (tool == 3) {
            // Un bout d'autoroute deja posee se reprend ; ailleurs, une neuve part d'ici.
            fun gap(k: Int) = Cell.ends(k).let { (a, b) -> min(Cell.pos(a).dist(p), Cell.pos(b).dist(p)) }
            val old = s.state.highways.minByOrNull(::gap)?.takeIf { gap(it) < max(30f, reach() * .8f) }
            if (old != null && !hard) { val (a, b) = Cell.ends(old); drag = Drag.Way(if (Cell.pos(a).dist(p) < Cell.pos(b).dist(p)) b else a, old) }
            else if (s.highwaysFree() <= 0) { s.refuse("Plus d'autoroute en réserve", Gift.AUTOROUTE); drag = Drag.Hud; return }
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
        // Une rame ou un wagon pose sous le doigt passe devant la voie, la poignee et la station voisine.
        val ride = carUnder(s, p, st, min(jet, if (bestEnd != null) bestD else 1e9f))
        if (bestEnd != null && ride == null && jet > bestD && (st == null || st.pos.dist(p) > bestD)) {
            drag = bestEnd
            s.events += Event.Grab(p.x)
            over = s.line(bestEnd!!.line)!!.let { if (bestEnd!!.end) it.stops.last() else it.stops.first() }
            bestEnd!!.touch = min(core(), s.station(over).pos.dist(p) * .6f)
            return
        }
        s.state.fleet.filter { flies(it.line) }.minByOrNull { plane(s, it).first.dist(p) }?.takeIf { t -> plane(s, t).first.dist(p).let { it < max(26f, r * .8f) && (st == null || it < st.pos.dist(p)) } }?.let {
            drag = Drag.Plane(it.id)
            val q = plane(s, it).first
            heldX = x(q); heldY = y(q); heldK = 1f
            s.events += Event.Grab(p.x)
            return
        }
        if (ride != null) {
            val (t, k) = ride
            // Un wagon se decroche seul ; la motrice de tete emmene toute la rame.
            if (k > 0 && t.line < AIR && (t.engine(k) || t.wagons > t.base)) { drag = Drag.Wagon(t.id, t.engine(k)); hops[t.id] = clock; s.events += Event.Grab(p.x); buzz(HapticFeedbackConstants.CLOCK_TICK) } else grab(s, t, p)
            return
        }
        gearAt(s, p)?.let { (x, k) -> drag = Drag.Gear(x.id, k); hit(x.id, clock, .12f); s.events += Event.Grab(p.x); buzz(HapticFeedbackConstants.CLOCK_TICK); return }
        if (st != null) {
            if (s.nextLine(picked) == null) { drag = Drag.Tap(st.id); hit(st.id, clock, .12f); buzz(HapticFeedbackConstants.CLOCK_TICK); return }
            drag = Drag.New(st.id); over = st.id
            hit(st.id, clock, .12f); s.events += Event.Grab(st.x)
            buzz(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        var seg: Drag.Seg? = null
        var segD = r * .75f
        for (l in s.state.network) if (laid(l.id) && !soars(l.id)) l.tracks.forEachIndexed { i, t ->
            val d = t.dist(p)
            if (d < segD) { segD = d; seg = Drag.Seg(l.id, l.stops[i], l.stops[(i + 1) % l.stops.size]) }
        }
        var rope: Drag.Rope? = null
        if (!hard) for (l in s.state.network) if (soars(l.id) && l.tracks.isNotEmpty()) { val d = l.tracks[0].dist(p); if (d < segD) { segD = d; val (a, b) = l.stops; rope = if (s.station(a).pos.dist(p) < s.station(b).pos.dist(p)) Drag.Rope(l.id, b, a) else Drag.Rope(l.id, a, b) } }
        drag = rope ?: seg ?: Drag.Pan
        if (drag != Drag.Pan) s.events += Event.Grab(p.x)
    }

    /** Voiture sous le doigt. Le coeur d'une station reste a la station : c'est de la que part une ligne. */
    private fun carUnder(s: Sim, p: V2, st: Station?, limit: Float): Pair<Tram, Int>? {
        var best: Pair<Tram, Int>? = null; var d = min(limit, max(26f, reach() * .85f))
        for (t in s.state.fleet) if (!flies(t.line) && !soars(t.line)) for (k in 0 until if (t.line == SEA) 1 else t.cars) {
            // Entre motrice et wagon, le doigt prend plutot la motrice, donc toute la rame.
            val e = carAt(s, t, k).first.dist(p) * if (t.engine(k)) 1f else 1.3f; if (e < d) { d = e; best = t to k } }
        return if (st != null && st.pos.dist(p).let { it < 19f || it < d }) null else best
    }
    private fun segment(l: Line, g: Drag.Seg) = (0 until l.segments).firstOrNull { l.stops[it] == g.a && l.stops[(it + 1) % l.stops.size] == g.b } ?: -1
    private fun grab(s: Sim, t: Tram, p: V2) {
        drag = Drag.Car(t.id)
        val (q, d) = carAt(s, t, 0)
        heldX = x(q); heldY = y(q); heldK = 1f
        heldA = cam.turn(d).let { e -> atan2(e.y, e.x) }
        hops[t.id] = clock; buzz(HapticFeedbackConstants.CLOCK_TICK)
        s.events += Event.Grab(p.x)
    }

    internal fun move(s: Sim, px: Float, py: Float) {
        val g = drag ?: return
        if (hypot(px - downX, py - downY) > 10 * dp) { if (!moved && trails.crowd && g !is Drag.Pan) trails.hush(); moved = true }
        if (finder.on && finder.move(px)) return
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
        if (g is Drag.Brick) { atelier.move(px, py); return }
        val was = finger; finger = p
        val st = near(s, p, reach())
        // Une ligne en main ne prend pas les stations qu'elle frole : il faut passer dessus, s'y arreter ou y lacher.
        val id = if (st == null) { brush = -1; -1 } else if (st.id == over || g !is Drag.New && g !is Drag.End && g !is Drag.Seg || landing || distToSegment(st.pos, was, p) < core() || brush == st.id && clock - brushAt > .12f) { brush = -1; st.id }
            else { if (brush != st.id || brushP.dist(p) * cam.scale > 5 * dp) { brush = st.id; brushAt = clock; brushP = p }; -1 }
        val entered = id != over && id >= 0
        when (g) {
            // Plus de ligne libre : tirer un terminus prolonge la ligne qui s'y arrete.
            is Drag.Tap -> if (moved) drag = s.state.network.filter { laid(it.id) && !it.loop && (it.stops.first() == g.from || it.stops.last() == g.from) }.maxByOrNull { if (it.id < AIR) 1 else 0 }?.let { l -> s.events += Event.Grab(p.x); Drag.End(l.id, l.stops.last() == g.from) } ?: run { s.refuse("Plus de ligne libre : tire le bout d'une ligne déjà tracée", Gift.LIGNE); Drag.Pan }
            is Drag.Car -> hover = if (moved && s.state.fleet.any { it.id == g.id && it.line == SEA }) near(s, cam.world(px, py - lift()), reach() * 1.4f)?.takeIf { !it.port && s.quay(it) != null }?.id ?: -1 else -1
            is Drag.Plane -> hover = if (moved) near(s, cam.world(px, py - lift()), reach() * 1.6f)?.takeIf { it.air }?.id ?: -1 else -1
            is Drag.Road -> pave(s, g, st?.takeIf { it.pos.dist(p) < 30f }?.pos ?: p)
            Drag.Dig -> { val n = max(1, ceil(was.dist(p) / 8f).toInt()); if (!moved) rub(s, p) else for (i in 1..n) if (drag == Drag.Dig) rub(s, was + (p - was) * (i / n.toFloat())) }
            // Le wagon se decroche des qu'on tire dessus, puis se pose comme un wagon de la reserve.
            is Drag.Wagon -> if (moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val at = s.car(t, if (g.loco) t.cars - 1 else max(1, t.wagons)).first
                if (if (g.loco) s.dropLoco(t) else s.dropWagon(t)) { heldX = x(at); heldY = y(at); heldK = 1f; heldA = 0f; cars.remove(t.id * 8 + t.cars); hops[t.id] = clock; drag = Drag.Item(if (g.loco) Gift.TRAM else Gift.WAGON, true) }
            }
            is Drag.Gear -> if (moved) take(s, s.station(g.id), g.kind)
            // Une station hors de portee se traverse : le refus n'arrive qu'en lachant dessus.
            is Drag.New -> if (entered && s.nextLine(picked)?.let { s.fits(it, g.from, id) } != false) s.open(g.from, id, picked)?.let { picked = -1; lent = false; drag = if (soars(it.id)) Drag.Rope(it.id, g.from, id, true) else Drag.End(it.id, true) }
            is Drag.Rope -> if (moved && (g.set && s.station(g.free).pos.dist(p) > max(56f, reach() * 1.5f) || !g.set && s.line(g.line)?.tracks?.firstOrNull()?.let { it.dist(p) * cam.scale > 34 * dp } == true)) s.line(g.line)?.let { l -> if (g.set) s.close(l) else drop(s, l, true); hit(g.free, clock, -.2f); buzz(HapticFeedbackConstants.CLOCK_TICK); again(g.line, g.from) }
            is Drag.End -> s.line(g.line)?.let { l ->
                val list = if (g.end) l.stops else l.stops.reversed()
                // Une boucle finit la ou elle commence.
                val last = if (l.loop) list.first() else list.last(); val at = s.station(last).pos
                if (g.touch > 0f && distToSegment(at, was, p) < g.touch) {
                    // Repasser sur l'arret deja relie le decroche ; le trace continue depuis le precedent.
                    g.touch = 0f
                    if (l.loop) { hit(last, clock, -.2f); s.loosen(l); buzz(HapticFeedbackConstants.CLOCK_TICK) }
                    else if (detach(s, l, last) && s.line(g.line) == null) again(g.line, list[list.size - 2])
                } else {
                    if (id != last) g.touch = core()
                    // Revenir sur l'arret d'avant decroche le dernier : seulement si le doigt passe vraiment dessus.
                    if (!l.loop && list.size >= 2 && id == list[list.size - 2] && distToSegment(s.station(id).pos, was, p) < core() && s.station(id).pos.dist(was) >= core()) { g.touch = 0f; if (detach(s, l, last) && s.line(g.line) == null) again(g.line, id); over = id; return }
                    if (entered) {
                        if (l.loop) { if (id == list.last()) { g.touch = 0f; hit(last, clock, -.2f); s.loosen(l) } }
                        else if (id !in l.stops.drop(1).dropLast(1) && s.fits(l.id, last, id) && s.extend(l, g.end, id)) g.touch = 0f
                    }
                }
            }
            // Un troncon tire sur l'un de ses deux arrets le decroche ; on garde en main celui qui le remplace.
            is Drag.Seg -> if (entered) s.line(g.line)?.let { l ->
                val i = segment(l, g); if (i < 0) return@let
                if (id == g.a || id == g.b) {
                    val n = l.stops.size; val first = id == g.a; val stay = if (first) g.b else g.a
                    val next = if (first) { if (i > 0) l.stops[i - 1] else if (l.loop) l.stops[n - 1] else -1 } else if (i + 2 < n || l.loop) l.stops[(i + 2) % n] else -1
                    if (detach(s, l, id)) {
                        if (s.line(g.line) == null) again(g.line, stay)
                        else if (next < 0) drag = Drag.End(l.id, !first)
                        else { val (a, b) = if (first) next to stay else stay to next
                            drag = if ((0 until l.segments).any { l.stops[it] == a && l.stops[(it + 1) % l.stops.size] == b }) Drag.Seg(l.id, a, b) else Drag.Seg(l.id, b, a) }
                    }
                } else if (s.insert(l, i, id).also { if (it && !demo) store.tips = store.tips or BENT }) drag = Drag.Seg(l.id, id, g.b)
            }
            Drag.Erase -> {
                val l = if (entered) s.state.network.filter { id in it.stops && laid(it.id) }.let { on -> on.firstOrNull { it.id == picked } ?: on.minByOrNull { l -> l.tracks.minOf { it.dist(p) } } } else null
                if (l != null) { hit(id, clock, -.2f); if (l.stops.size <= 2) drop(s, l, true) else { if (pare?.id != l.id) pare = Pared(l.id, l.stops, l.loop, s.state.bends.toMap()); s.remove(l, id) } }
                else (gearAt(s, p) ?: st?.takeIf { entered }?.let { x -> s.gear(x)?.let { x to it } })?.let { (x, k) -> if (s.strip(x, k)) { undress(x); flies += Fly(k, px, py, ink, clock); buzz(HapticFeedbackConstants.CONFIRM) } }
            }
            is Drag.Item -> hover = if (g.kind == Gift.POLE || g.kind == Gift.TERMINAL || g.kind == Gift.AVION || g.kind == Gift.FERRY) near(s, cam.world(px, py - lift()), reach() * 1.4f)?.id ?: id else -1
            else -> Unit
        }
        over = id
    }

    /** Ligne de tram ou de metro sous le materiel pose. */
    internal fun nearestLine(s: Sim, p: V2) = s.state.network.filter { it.tracks.isNotEmpty() && it.id < AIR }
        .minByOrNull { l -> l.tracks.minOf { it.dist(p) } }?.takeIf { l -> l.tracks.minOf { it.dist(p) } < reach() * 1.5f }

    internal fun up(s: Sim, px: Float, py: Float) {
        if (finder.on) { finder.up(px, py); drag = null; return }
        // En maquette, toucher deux fois un vehicule y fait monter.
        if (!moved && depth > .9f && s.state.phase == Phase.PLAY && drag != Drag.Hud && tool != 2) {
            if (clock - tappedAt < .4f && hypot(px - tappedX, py - tappedY) < 26 * dp) ride.pick(s, px, py)?.let { cancel(); ride.board(s, it); tappedAt = -9f; return }
            tappedAt = clock; tappedX = px; tappedY = py
        }
        val g = drag
        // L'icone flotte au-dessus du doigt : c'est elle qui vise.
        val p = if (g is Drag.Item || g is Drag.Car || g is Drag.Plane) cam.world(px, py - lift()) else cam.world(px, py)
        var placed = false
        fun put(at: V2) { placed = true; s.events += Event.Placed(at.x); buzz(HapticFeedbackConstants.CONFIRM) }
        fun closest(l: Line) = l.stops.minBy { s.station(it).pos.dist(p) }
        when (g) {
            is Drag.Brick -> atelier.up(s, px, py)
            is Drag.Item -> when (g.kind) {
                Gift.TRAM -> train(s, p, Gift.TRAM)?.takeIf { it.wagons > it.base || nearestLine(s, p) == null }?.let { if (s.addLoco(it)) { hops[it.id] = clock; put(p) } } ?: nearestLine(s, p)?.let { l -> s.addTram(l.id, closest(l))?.let { s.place(it, p); land(it.id); cars[it.id * 8] = -9f; put(p) } } ?: if (sealed(s, p)) s.refuse("Cette ligne a déjà son train", Gift.TRAM) else Unit
                Gift.WAGON -> {
                    // Le train vise, sinon le moins charge de la ligne qui a encore de la place.
                    val l = nearestLine(s, p); val t = train(s, p, Gift.WAGON) ?: l?.let { s.state.fleet.filter { t -> t.line == l.id && s.room(t) }.minByOrNull { it.wagons } }
                    if (t != null) { if (s.addWagon(t)) { hops[t.id] = clock; put(p) } else Unit }
                    else if (l != null) s.refuse(if (s.bare(l)) "Cette ligne n'a pas de locomotive" else Sim.FULL, Gift.WAGON)
                    else if (sealed(s, p)) s.refuse("Cette ligne ne prend pas de wagon", Gift.WAGON) else Unit
                }
                Gift.POLE -> (near(s, p, reach() * 1.4f) ?: near(s, cam.world(px, py), reach()))?.let { if (s.addHub(it)) { hit(it.id, clock, .25f); rings += Ring(it.pos, clock, 0, 70f); put(p) } }
                Gift.TERMINAL -> spot(s, p, px, py)?.let { st -> if (s.addAirport(st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, 0, 110f); put(p) } }
                Gift.AVION -> spot(s, p, px, py)?.let { st -> s.addPlane(st)?.let { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[it.line], 110f); put(p) } }
                Gift.FEU -> knot(s, p)?.let { n -> if (s.addLight(n)) { rings += Ring(Cell.pos(n), clock, LINE_COLORS[4], 60f); put(p) } } ?: if (py < height - dock) s.refuse("Un feu se pose sur un carrefour", Gift.FEU) else Unit
                Gift.FERRY -> spot(s, p, px, py)?.let { st -> if (s.addPort(st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[SEA], 110f); put(p) } }
                Gift.ROND -> knot(s, p, true)?.let { n -> if (s.addRound(n)) { rings += Ring(Cell.pos(n), clock, LINE_COLORS[4], 60f); put(p) } } ?: if (py < height - dock) s.refuse(if (knot(s, p) != null) "Un rond-point n'a pas la place ici" else "Un rond-point se pose sur un carrefour", Gift.ROND) else Unit
                else -> Unit
            }.also { if (!placed && py < height - dock && sit(g)) s.events += Event.Back else if (!placed) {
                // Lache hors de sa cible, sans autre refus : ce qui le recoit. Remis dans la barre, ou repris de la carte, rien a dire.
                if (!g.back && py < height - dock && s.events.none { it is Event.Refused }) when (g.kind) {
                    Gift.TRAM, Gift.WAGON -> s.refuse(if (g.kind == Gift.TRAM) "Une locomotive se pose sur une ligne" else "Un wagon s'accroche à un train", g.kind)
                    Gift.POLE, Gift.TERMINAL, Gift.FERRY -> s.refuse("Se pose sur une station", g.kind); Gift.AVION -> s.refuse("Un avion se pose sur un aéroport", g.kind); else -> Unit }
                flies += Fly(g.kind, heldX, heldY, ink, clock); if (s.events.none { it is Event.Refused }) s.events += Event.Back } }
            // Un long trait de gomme dans le vide : on croyait sans doute tracer.
            Drag.Dig -> if (tool == 2 && !rubbed && !moved) rub(s, p, true) else if (tool == 2 && !rubbed && hypot(px - downX, py - downY) > 60 * dp) s.refuse("La gomme est prise : touche son icône pour tracer", Gift.ROUTE)
            is Drag.Way -> wayEnd(s, cam.world(px, py))?.takeIf { moved && it != g.from }.let { to ->
                // Reprise par un bout, l'ancienne n'est deja plus la : elle ne se replie pas.
                if (to == null && moved && py < height - dock && wayEnd(s, cam.world(px, py)) == null) s.refuse("Autoroute : pas de place ici", Gift.AUTOROUTE)
                if (g.old >= 0 && moved) { s.dropHighway(g.old, false); wayAt.remove(g.old); sweeps.remove(g.old) }
                // Rate : l'ancienne revient en place.
                if (to != null && s.addHighway(g.from, to)) { put(p); if (!solid) s.state.highways.last().let { wayAt[it] = -9f; setAt[it] = clock }; if (s.highwaysFree() <= 0) tool = 1 }
                else if (g.old >= 0 && moved) { if (py > height - dock) { s.events += Event.Back; tool = 1 } else Cell.ends(g.old).let { (a, b) -> s.addHighway(a, b, true); wayAt[g.old] = -9f } }
                s.tidy()
            }
            is Drag.Road -> if (!moved && trails.tap(s, p)) buzz(HapticFeedbackConstants.CLOCK_TICK)
            is Drag.Hold -> if (s.line(g.line) != null && s.state.hard) { shown = if (shown == g.line && clock - shownAt < 4f) -1 else g.line; shownAt = clock; buzz(HapticFeedbackConstants.CLOCK_TICK) } else if (s.line(g.line) != null) { axe = g.line; axeAt = clock; buzz(HapticFeedbackConstants.CLOCK_TICK) } else { picked = if (picked == g.line) -1 else g.line.also(conductor::voice); buzz(HapticFeedbackConstants.CLOCK_TICK) }
            // Toucher une ligne sans tram lui en envoie un.
            is Drag.Wagon -> s.state.fleet.firstOrNull { it.id == g.id }?.let { cheer(it) }
            // Lache loin d'une station, le troncon garde la forme que le doigt lui a donnee.
            is Drag.Seg -> if (moved) { if (over >= 0) { if (over != g.a && over != g.b && s.line(g.line)?.stops?.contains(over) == true) s.refuse("Déjà sur cette ligne", Gift.LIGNE) } else if (py < height - dock) s.line(g.line)?.let { l -> segment(l, g).let { i -> if (i >= 0 && s.reshape(l, i, p)) put(p) } } }
                else s.line(g.line)?.takeIf { s.bare(it) }?.let { l -> if (s.tramsFree() <= 0) s.refuse("Aucune locomotive en réserve", Gift.TRAM) else if (s.addTram(l.id, closest(l)) != null) put(p) }
            is Drag.Tap -> if (!moved && trails.stop(s, g.from)) buzz(HapticFeedbackConstants.CLOCK_TICK)
            is Drag.New -> if (!moved) { if (trails.stop(s, g.from)) buzz(HapticFeedbackConstants.CLOCK_TICK) } else s.nextLine(picked)?.let { n -> if (over >= 0 && over != g.from && !s.fits(n, g.from, over)) s.refuse(if (n == BULLET) "Gares trop proches" else if (drifts(n)) "Stations trop proches" else "Stations trop éloignées", when (n) { BULLET -> Gift.SHINKANSEN; BLIMP -> Gift.DIRIGEABLE; BALLOON -> Gift.MONTGOLFIERE; KITE -> Gift.CERFVOLANT; else -> Gift.CABLE }) }
            is Drag.End -> s.line(g.line)?.let { l -> if (moved && over >= 0 && !l.loop && over in l.stops.drop(1).dropLast(1)) s.refuse("Déjà sur cette ligne", Gift.LIGNE) else if (over >= 0 && over !in l.stops && !s.fits(l.id, if (g.end) l.stops.last() else l.stops.first(), over)) { if (l.id == KITE) s.refuse("Fil trop long", Gift.CERFVOLANT) else s.refuse("Gares trop proches", Gift.SHINKANSEN) } }
            is Drag.Plane -> s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                if (!moved) { cheer(t); return@let }
                if (py > height - dock) { poses[t.id] = cam.world(heldX, heldY); s.recallPlane(t); s.events += Event.Back }
                else { val st = near(s, p, reach() * 1.6f) ?: near(s, cam.world(px, py), reach())
                    if (st != null && s.divert(t, st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[t.line], 110f); put(p); store.tips = store.tips or 512 } else s.events += Event.Back
                    land(t.id) }
            }
            is Drag.Car -> if (!moved) s.state.fleet.firstOrNull { it.id == g.id }?.let { cheer(it) } else s.state.fleet.firstOrNull { it.id == g.id }?.let { t ->
                val st = if (t.line == SEA) spot(s, p, px, py) else null; val goal = berth(s, t, px, py)
                if (py > height - dock) {
                    // Pose dans la barre, un service special rentre en reserve avec sa ligne ; une locomotive, seule. Une rame de metro pretee retourne sur la sienne.
                    poses[t.id] = cam.world(heldX, heldY)
                    if (t.line == SEA) s.recallBoat(t) else if (t.line < AIR && t.line != t.home) { if (s.stow(t)) land(t.id) } else if (s.line(t.line)?.let { drop(s, it, true) } == false) land(t.id)
                    s.events += Event.Back; buzz(HapticFeedbackConstants.CONFIRM)
                } else if (goal != null) {
                    val (l, q) = goal
                    if (l.id == t.line || !s.shift(t, l.id, q)) s.place(t, q)
                    land(t.id); put(q)
                } else { if (st != null && !st.port && s.moveBoat(t, st)) { hit(st.id, clock, .25f); rings += Ring(st.pos, clock, LINE_COLORS[SEA], 110f); put(p) } else s.events += Event.Back; land(t.id) }
            }
            else -> Unit
        }
        cancel()
    }

    /** La gomme : un seul troncon a la fois, et jamais les rues que le geste ne fait que croiser. */
    private fun rub(s: Sim, p: V2, broad: Boolean = false) {
        val g = s.state; val was = g.roads.size + g.highways.size + g.rounds.size + g.lights.size
        rubAt(s, p, broad); if (g.roads.size + g.highways.size + g.rounds.size + g.lights.size != was) { rubbed = true; if (store.met and GUM == 0) store.met = store.met or GUM }
    }
    /** broad : simple toucher, ou le doigt vise moins juste qu'en glissant. */
    private fun rubAt(s: Sim, p: V2, broad: Boolean = false) {
        val g = s.state; val r = if (broad) 27f else 15f
        val knot = (g.rounds + g.lights).minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < if (broad) 24f else 16f }
        if (knot != null && (g.rounds.remove(knot) or g.lights.remove(knot))) { s.events += Event.Back; buzz(HapticFeedbackConstants.CONFIRM); drag = Drag.Hud; return }
        // Ce qui etait la au debut du geste compte encore : passe sur une rue effacee, le doigt ne prend pas sa voisine.
        val near = ((intact?.roads ?: emptyList()) + g.roads).distinct().map { k -> val (a, b) = Cell.ends(k); k to distToSegment(p, Cell.pos(a), Cell.pos(b)) }.minByOrNull { it.second }?.takeIf { it.second < r }?.first
        if (near != null) { val (a, b) = Cell.ends(near)
            if (near !in g.roads || moved && min(Cell.pos(a).dist(p), Cell.pos(b).dist(p)) < 14f) return
            s.dropRoad(a, b); if (near !in g.roads) stockAt[Gift.ROUTE.ordinal] = clock; s.events += Event.Tap(0); buzz(HapticFeedbackConstants.CLOCK_TICK); return }
        g.highways.firstOrNull { val (a, b) = Cell.ends(it); s.net.fly(a, b).dist(p) < r }?.let { s.dropHighway(it); s.events += Event.Unlinked; buzz(HapticFeedbackConstants.CONFIRM) }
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
        fun tick() { s.events += Event.Tap(g.way.size); buzz(HapticFeedbackConstants.CLOCK_TICK) }
        if (g.rest) { val d = Cell.pos(g.home).dist(p)
            if (d < 14f) { drag = Drag.Hud; return }; if (d < 30f) return
            g.rest = false; g.way.removeAt(g.way.size - 1); if (g.own.removeAt(g.own.size - 1)) g.stubs += Triple(g.way.size, g.home, g.way.last()) }
        // Revenir sur ses pas efface ce que ce trait vient de poser.
        val turn = (max(0, g.way.size - 4)..g.way.size - 2).firstOrNull { Cell.pos(g.way[it]).dist(p) < 17f }
        if (turn != null) {
            while (g.way.size - 1 > turn) { val a = g.way.removeAt(g.way.size - 1); if (g.own.removeAt(g.own.size - 1)) s.undoRoad(a, g.way.last()) }
            unstub(s, g, g.way.size); tick(); return
        }
        // Une seule entree : vers une maison ou un batiment deja relie, on rejoint sa route.
        val snap = rootAt(s, p)?.takeIf { it != g.way.first() }?.let { s.door(it) ?: it }
        val goal = snap ?: Cell.of(p)
        while (g.way.last() != goal) {
            val a = g.way.last(); var b = Cell.toward(a, goal)
            
            // Un batiment barre le passage : le trait le contourne, au plus court.
            if (g.round.isEmpty() && s.shut(b)) { if (s.shut(goal) || snap == null && Cell.pos(goal).dist(p) > 17f) return
                g.round += detour(s, a, goal) ?: run { if (!g.told) { g.told = true; s.refuse("Un bâtiment barre le passage", Gift.ROUTE) }; return } }
            if (g.round.isNotEmpty()) b = g.round.removeAt(0)
            // Une diagonale deja la : on la rejoint par un coin.
            else if (s.crosses(a, b)) b = s.corners(a, b).toList().firstOrNull { !s.shut(it) && it !in s.net.dead } ?: return
            // Au dernier carreau, on attend que le doigt y soit vraiment : pas de zigzag.
            if (b == goal && snap == null && Cell.pos(b).dist(p) > 17f || s.shut(b)) return
            if (b == g.home) { drag = Drag.Hud; return }
            val had = s.net.has(a, b)
            // Refuse : on le dit une fois, et le trait reprend des que le doigt revient ou l'on peut.
            val n = s.events.size
            if (!s.addRoad(a, b)) { val why = (s.events.lastOrNull() as? Event.Refused)?.why.orEmpty(); if (g.balked == why) while (s.events.size > n) s.events.removeAt(s.events.size - 1); g.balked = why; g.round.clear(); return }
            g.way += b; g.own += !had && s.net.has(a, b)
            tick()
            // Arrivee a une maison ou a un batiment : la route est finie.
            if (b in s.net.dead) {
                hit(s.state.houses.firstOrNull { it.cell == b }?.id ?: s.state.shops.firstOrNull { it.cell == b }?.id ?: -1, clock, .3f)
                s.events += Event.Placed(p.x); buzz(HapticFeedbackConstants.CONFIRM)
                // Seulement frolee : la rue longe le quartier et peut continuer.
                if ((s.state.houses.any { it.cell == b } || s.state.shops.any { it.cell == b && (abs(it.body.x - p.x) >= 36f || abs(it.body.y - p.y) >= 36f) }) && b != g.home && Cell.pos(b).dist(p) >= 14f) { g.home = b; g.rest = true } else drag = Drag.Hud
                return
            }
        }
    }
    /** Petit tour d'un batiment, sur la terre ferme et de six carreaux au plus. */
    private fun detour(s: Sim, a: Int, to: Int): List<Int>? = if (Cell.pos(a).dist(Cell.pos(to)) > 6 * 1.42f * Cell.SIZE) null else s.way(listOf(a), to, 1f)?.drop(1)?.takeIf { w -> w.size <= 6 && w.all { c -> Cell.pos(c).let { !s.land.water(it, 4f) && !s.land.hill(it) } } }
    /** Toucher un tram : il sonne et sursaute. */
    internal val hops = HashMap<Int, Float>()
    internal fun cheer(t: Tram) { hops[t.id] = clock; sim?.events?.add(Event.Bell(sim!!.car(t, 0).first.x)) }

    internal fun spot(s: Sim, p: V2, px: Float, py: Float) = near(s, p, reach() * 1.4f) ?: near(s, cam.world(px, py), reach())
    /** Carrefour nu le plus proche. */
    internal fun knot(s: Sim, p: V2, round: Boolean = false) = s.net.nodes.filter { s.net.crossing(it) && (!round || s.roomy(it)) }.minByOrNull { Cell.pos(it).dist(p) }?.takeIf { Cell.pos(it).dist(p) < reach() * 1.6f }

    // ---------------------------------------------------------------- deux doigts
    internal class Gesture(e: MotionEvent) {
        var x = (e.getX(0) + e.getX(1)) / 2
        var y = (e.getY(0) + e.getY(1)) / 2
        var span = span(e)
        var angle = kotlin.math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))
        /** Ce que le geste s'est revele etre : 0 pas encore, 1 inclinaison, 2 deplacement, zoom et rotation. */
        var kind = 0
        var angle0 = angle
        /** Point de depart de chaque doigt, repris quand le geste change de nature. */
        private val from = FloatArray(4)
        init { mark(e) }
        fun mark(e: MotionEvent) { from[0] = e.getX(0); from[1] = e.getY(0); from[2] = e.getX(1); from[3] = e.getY(1) }
        /** Chemin fait ensemble, en travers puis en hauteur, et chemin fait l'un contre l'autre. */
        val across get() = x - (from[0] + from[2]) / 2
        val up get() = y - (from[1] + from[3]) / 2
        fun apart(e: MotionEvent) = hypot(e.getX(1) - e.getX(0) - from[2] + from[0], e.getY(1) - e.getY(0) - from[3] + from[1]) / 2
        var turning = false
        companion object { fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f) }
    }
    internal var gesture: Gesture? = null

    /** Le point de la carte pris entre les deux doigts reste sous les deux doigts. */
    internal fun twoFingers(g: Gesture, e: MotionEvent) {
        val s = sim ?: return; if (ride.live) { roof = max(roof, pitch); ride.drop() }
        val now = Gesture(e)
        val deep = depth > .9f || leaning
        fun turn(d: Float) = (d + PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()
        if (deep && g.kind < 2) {
            // Comme sur un globe : deux doigts qui montent ou descendent ensemble inclinent, quelle que soit la facon de les poser.
            val was = g.y; g.x = now.x; g.y = now.y; g.span = now.span; g.angle = now.angle
            val up = abs(g.up); val across = abs(g.across); val apart = g.apart(e)
            if (g.kind == 0) {
                if (max(hypot(up, across), apart) < 9 * dp) return
                homing = false; g.kind = if (up > 1.15f * across && up > 1.15f * apart) 1 else 2
                g.mark(e); g.angle0 = now.angle; if (g.kind == 1) buzz(HapticFeedbackConstants.CLOCK_TICK)
                return
            }
            // En route, un vrai pincement ou un vrai glissement de cote reprend la main.
            if (apart > 30 * dp && apart > 1.3f * up || across > 44 * dp && across > 1.8f * up) { g.kind = 2; g.angle0 = now.angle; return }
            val free = pitch - (now.y - was) / min(width, height) * 2.2f
            val most = roof.coerceIn(Camera.TILT, Camera.MOST)
            if (free < Camera.LEAST || free > most) g.mark(e)
            pitch = free.coerceIn(Camera.LEAST, most); store.tips = store.tips or TILTED; camera(s, 0f); return
        }
        val a = cam.world(g.x, g.y)
        zoom = (zoom * now.span / g.span).coerceIn(if (deep) .62f else .8f, max(4f, zoom))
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
        /** Formes de rayon 1, et les quatre pans d'un toit : un seul trace chacun, mis a l'echelle au moment de dessiner. */
        private fun shut(q: List<V2>) = Path().apply { for ((i, v) in q.withIndex()) if (i == 0) moveTo(v.x, v.y) else lineTo(v.x, v.y); close() }
        internal val FIGURES = Array(Place.entries.size) { shut(Glyphs.of(Place.entries[it])) }
        /** Nez d'une locomotive, a l'echelle de la carte ; le second deborde pour son lisere. */
        private val NOSES = listOf(0f, 1.8f).map { e -> Path().apply { moveTo(-18.5f - e, -11f - e); lineTo(10f, -11f - e); quadTo(24f + e, -9f, 24f + e, 0f); quadTo(24f + e, 9f, 10f, 11f + e); lineTo(-18.5f - e, 11f + e); close() } }
        internal val ROOF = listOf(listOf(V2(12f, -15f), V2(12f, 15f), V2(0f, 5f), V2(0f, -5f)), listOf(V2(12f, 15f), V2(-12f, 15f), V2(0f, 5f)),
            listOf(V2(-12f, 15f), V2(-12f, -15f), V2(0f, -5f), V2(0f, 5f)), listOf(V2(-12f, -15f), V2(12f, -15f), V2(0f, -5f))).map(::shut)
        /** Une bretelle quitte la chaussee a cette distance du carrefour. */
        const val SEAM = Flyover.SEAM
        const val STEP = 1 / 60f
        /** Lecon de l'inclinaison a deux doigts apprise. */
        const val TILTED = 131072
        const val TAKEN = 262144
        const val HUBBED = 524288
        /** Toucher une station pour voir ou va sa foule. */
        const val CROWD = 536870912
        /** Tirer une voie jusqu'a une station oubliee. */
        const val BENT = 1073741824
        /** Relier les maisons une a une est acquis. */
        const val HOMES = 134217728
        /** Taxi, monorail, dirigeable : leur geste est-il connu ? */
        val OWN = listOf(TAXI to 1048576, MONO to 2097152, BLIMP to 4194304, BALLOON to 8388608, KITE to 16777216, TUK to 33554432)
        /** Trame des carreaux. */
        private val DOTS = (1 until (WORLD_W / Cell.SIZE).toInt()).flatMap { i -> (1 until (WORLD_H / Cell.SIZE).toInt()).flatMap { j -> listOf(i * Cell.SIZE, j * Cell.SIZE) } }.toFloatArray()
        const val LINE_W = 11f
        /** Feuilles d'automne, sur le plan et dans l'air. */
        internal val FALL = intArrayOf(0xFFD9A048.toInt(), 0xFFC8743C.toInt(), 0xFFA64E38.toInt())
        /** Hauteur de la boussole, et rang du bouton 3D. */
        const val NORTH = 86f
        const val SOLID = 3
        /** Jaune des lanternes. */
        val GLOW = 0xFFFFE08C.toInt()
        const val INK = 0xFF2B2B30.toInt()
        const val PAPER = 0xFFF8F4EA.toInt()
        const val ALERT = 0xFFC23A28.toInt()
    }
}
