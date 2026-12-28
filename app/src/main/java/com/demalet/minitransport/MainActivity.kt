package com.demalet.minitransport

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.demalet.minitransport.core.*

private var dark by mutableStateOf(false)
/** Tests : menus immobiles, sinon l'outil attend sans fin une image fixe. */
internal var still = false
/** Tests : pas de nouveautes a l'ouverture. */
internal var quiet = false
/** Papier : jamais de blanc pur. */
private val Cream = Color(0xFFF8F4EA)
private val Dark = Color(0xFF2B2B30)
/** Braise du mode expert. */
private val EMBER = Color(0xFF8C2F24)
private val Ink get() = if (dark) Color(0xFFF8F4EA) else Color(0xFF2B2B30)
private val Paper get() = if (dark) Color(0xFF23262D) else Color(0xFFF3EFE5)
private val Accent get() = if (dark) Color(0xFF7BA6B6) else Color(0xFF2F5D8A)
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun lexend(w: Int) = FontFamily(Font(R.font.lexend, FontWeight(w), variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w))))
private val Lexend = lexend(600)
private val Heavy = lexend(850)
/** Couleurs des menus : celles des lignes, en aplat. */
private fun hue(i: Int) = apart.let { Color(LINE_COLORS[i]) }
/** La meme en fond de menu, assombrie juste ce qu'il faut pour que le texte creme s'y lise. */
private fun field(i: Int): Color { var c = hue(i); val top = Cream.luminance() + .05f; while (top / (c.luminance() + .05f) < 4.5f) c = Color.Black.copy(alpha = .04f).compositeOver(c); return c }
/** Teintes ecartees : lu par chaque aplat, pour que tout se repeigne d'un coup. */
private var apart by mutableStateOf(false)

private enum class Panel { NONE, HOME, PAUSE, SETTINGS, GIFT, ENDING, OVER, POSTER, DAILY, LINES }

class MainActivity : ComponentActivity() {
    private val store by lazy { Store(applicationContext) }
    private val synth = Synth()
    private val sound = Sound(synth)
    private val updater by lazy { Updater.live ?: Updater(applicationContext) }
    internal lateinit var game: GameView
    private val floor3 by lazy { android.widget.FrameLayout(this) }
    private var panel by mutableStateOf(Panel.HOME)
    private var back = Panel.HOME
    /** La ville de l'accueil est construite : l'ouverture peut s'effacer. */
    private var landed = false
    /** Arret « Jouer » de la ville regardee, dans la fenetre, et sa teinte. */
    private var stand: Pair<android.graphics.RectF, Int>? = null
    private var look by mutableIntStateOf(0)

    private lateinit var haptic: Haptics
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // L'ouverture passe la main a un rideau dessine ici : sa station va se poser sur l'arret « Jouer ».
        splashScreen.setOnExitAnimationListener { v ->
            fun shut() { runCatching {
                val at = IntArray(2); val icon = v.iconView; icon?.getLocationInWindow(at); val top = window.decorView as android.view.ViewGroup
                if (icon == null || icon.width == 0 || panel != Panel.HOME) { v.remove(); return }
                // Le dessin deborde de moitie le cadre que le telephone annonce.
                val x = at[0] + icon.width / 2f; val y = at[1] + icon.height / 2f; val h = icon.width * .75f
                val veil = Curtain(this, android.graphics.RectF(x - h, y - h, x + h, y + h), Paper.toArgb(), Ink.toArgb(), (if (dark) Paper else Cream).toArgb()) { stand }
                veil.onDrawn = { runCatching { v.remove() } }; veil.onEnd = { top.removeView(veil) }
                top.addView(veil, android.view.ViewGroup.LayoutParams(-1, -1))
            }.onFailure { runCatching { v.remove() } } }
            // La premiere ville est prete ; ou bien elle tarde, et l'on n'attend pas plus d'une seconde.
            val since = android.os.SystemClock.uptimeMillis()
            fun wait() { if (landed || android.os.SystemClock.uptimeMillis() - since > 1000) v.postDelayed(::shut, 60) else v.postOnAnimation(::wait) }
            wait()
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 120 images par seconde quand l'ecran le permet.
        quick = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 60f
        hertz(quick)
        synth.volume = store.volume * 1.6f
        look = store.theme; apart = store.apart; paint(apart)
        haptic = Haptics(this, store); if (store.told < 0) store.told = store.total()
        game = GameView(this, store, synth)
        game.covered = true; game.hidden = true
        // La maquette vit sous la vue de jeu ; elle n'est creee que si on la demande.
        game.models = { runCatching { com.demalet.minitransport.stage.Stage(this).also { floor3.addView(it) } }.onFailure { android.util.Log.e("mini", "maquette", it) }.getOrNull() }
        // Morte pendant une maquette, l'application rouvre sur le plan : jamais deux echecs de suite.
        if (store.deep) { store.deep = false; store.solid = false }
        if (store.solid) game.post { game.solid(true) }
        store.full = { runOnUiThread { say("Plus de place : la partie ne s'enregistre plus") } }
        updater.busy = { game.awake && (news != null || panel != Panel.HOME && panel != Panel.LINES && panel != Panel.DAILY && !(panel == Panel.SETTINGS && back == Panel.HOME)) }
        waits = updater.busy
        updater.before = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { save() } }
        game.onDoze = { if (panel == Panel.NONE) lit(!it) }
        game.onPace = { hertz(if (it == 0) quick else it.toFloat()) }
        // Quand le telephone chauffe, la maquette s'allege d'elle-meme.
        getSystemService(android.os.PowerManager::class.java)?.let { pm -> thermal = android.os.PowerManager.OnThermalStatusChangedListener { game.heat = if (it >= android.os.PowerManager.THERMAL_STATUS_SEVERE) 3 else if (it >= android.os.PowerManager.THERMAL_STATUS_MODERATE) 2 else if (it >= android.os.PowerManager.THERMAL_STATUS_LIGHT) 1 else 0 }.also { pm.addThermalStatusListener(mainExecutor, it) } }
        game.onMenu = { show(Panel.PAUSE) }
        game.onSkip = { if (panel == Panel.ENDING) show(Panel.OVER) }
        game.onPhase = {
            when (it) {
                // Une etoile gagnee a la derniere seconde a droit a sa fete : le soir attend.
                // Et l'anneau du jour se ferme, en deux temps, avant que le panneau ne descende.
                Phase.CHOICE -> if (panel == Panel.NONE) game.postDelayed({ if (panel == Panel.NONE && game.sim?.state?.phase == Phase.CHOICE) show(Panel.GIFT) }, ((game.feast + if (still) 0f else 2 * Conductor.GRID) * 1000).toLong()) else show(Panel.GIFT)
                Phase.OVER -> { game.sim!!.sign(); store.record(game.sim!!.state); store.keep(game.sim!!.state); store.save(game.sim!!.state)
                    // La camera s'arrete d'abord sur la station qui a deborde.
                    show(Panel.ENDING)
                    game.postDelayed({ if (panel == Panel.ENDING) show(Panel.OVER) }, if (game.sim!!.state.free) 2600 else if (store.total() >= 60) 3600 else 4600)
                }
                Phase.PLAY -> Unit
            }
        }
        setContent {
            // Lu ici, et pas seulement dans l'effet : un changement de reglage doit redessiner l'ecran tout de suite.
            val night = if (look == 0) isSystemInDarkTheme() else look == 2
            if (dark != night) dark = night
            SideEffect { game.dark = night }
            // La prochaine ouverture prend le theme choisi, meme s'il n'est pas celui du telephone.
            LaunchedEffect(look) { splashScreen.setSplashScreenTheme(when (look) { 1 -> R.style.Theme_Mini_Sun; 2 -> R.style.Theme_Mini_Moon; else -> R.style.Theme_Mini }) }
            MaterialTheme(colorScheme = if (night) darkColorScheme(primary = Accent, surface = Paper, background = Paper, onSurface = Ink, onBackground = Ink)
                else lightColorScheme(primary = Accent, surface = Paper, background = Paper, onSurface = Ink, onBackground = Ink)) {
                ProvideTextStyle(TextStyle(fontFamily = Lexend, color = Ink, fontSize = 15.sp, lineBreak = androidx.compose.ui.text.style.LineBreak.Heading)) {
                    Box(Modifier.fillMaxSize().background(Paper)) {
                        AndroidView({ floor3 }, Modifier.fillMaxSize())
                        AndroidView({ game }, Modifier.fillMaxSize())
                        Atlas(panel) {
                            when (it) {
                                Panel.HOME -> Home()
                                Panel.PAUSE -> Pause()
                                Panel.SETTINGS -> SettingsPanel()
                                Panel.GIFT -> Gifts()
                                Panel.OVER -> Over()
                                Panel.POSTER -> Affiche()
                                Panel.DAILY -> Challenge()
                                Panel.LINES -> Lines()
                                Panel.NONE, Panel.ENDING -> Unit
                            }
                        }
                        BackHandler(panel != Panel.HOME) {
                            when (panel) {
                                Panel.NONE -> if (!game.unzoom()) show(Panel.PAUSE)
                                Panel.PAUSE -> show(Panel.NONE)
                                Panel.SETTINGS -> show(back)
                                Panel.OVER -> show(if ((game.sim?.state?.daily ?: 0) > 0) Panel.DAILY else Panel.HOME)
                                Panel.DAILY, Panel.LINES -> show(Panel.HOME)
                                Panel.POSTER -> show(shownFrom)
                                // Le soir attend dans la sauvegarde : « Reprendre » le rouvre.
                                Panel.GIFT -> { save(); show(Panel.HOME) }
                                Panel.ENDING -> show(Panel.OVER)
                                Panel.HOME -> Unit
                            }
                        }
                        LaunchedEffect(panel == Panel.HOME) { if (panel == Panel.HOME) herald() }
                        Gazette()
                    }
                }
            }
        }
        updater.check(false)
        if (b == null) from(intent)
    }
    override fun onNewIntent(i: android.content.Intent) { super.onNewIntent(i); from(i) }
    /** Raccourci de l'icone : droit a la partie laissee, ou au defi du jour. */
    private fun from(i: android.content.Intent?) { when (i?.getStringExtra(Shortcuts.GO)) {
        Shortcuts.DAILY -> { save(); show(Panel.DAILY) }
        Shortcuts.RESUME -> { save(); val g = store.game; store.last(g)?.let { store.load(g, it, store.hard(g, it)) }?.let(::play) } } }

    private var quick = 60f
    private fun hertz(k: Float) { if (window.attributes.preferredRefreshRate != k) window.attributes = window.attributes.apply { preferredRefreshRate = k } }
    /** Un menu que personne ne touche se contente de 60 images par seconde : il reste aussi doux, et le telephone ne chauffe pas. */
    private val doze = Runnable { if (panel != Panel.NONE && panel != Panel.ENDING) hertz(60f) }
    private fun wake() { game.removeCallbacks(doze); if (panel == Panel.NONE) { game.repace(); return }; hertz(quick); game.postDelayed(doze, 2500) }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { if (panel != Panel.NONE) wake(); return super.dispatchTouchEvent(e) }
    private var waits: (() -> Boolean)? = null
    private fun say(what: String) = android.widget.Toast.makeText(this, what, android.widget.Toast.LENGTH_LONG).show()
    override fun onDestroy() { if (updater.busy === waits) { updater.busy = { false }; updater.before = {} }; thermal?.let { getSystemService(android.os.PowerManager::class.java)?.removeThermalStatusListener(it) }; studio.coroutineContext[kotlinx.coroutines.Job]?.cancel(); if (::game.isInitialized) game.shutDown(); super.onDestroy() }
    private var thermal: android.os.PowerManager.OnThermalStatusChangedListener? = null

    private fun lit(on: Boolean) = if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    private fun show(to: Panel) {
        dated()
        val p = if (to == Panel.NONE && panel != Panel.GIFT && game.sim?.state?.phase == Phase.CHOICE) Panel.GIFT else to
        if (p == Panel.SETTINGS && panel != Panel.SETTINGS) back = panel
        // Le soir s'ouvre sur une animation : la partie s'ecrit alors a cote du fil de l'image.
        if (panel == Panel.NONE && p == Panel.GIFT) game.played?.state?.let { store.jot(it); store.record(it) } else if (panel == Panel.NONE && p == Panel.PAUSE) game.played?.state?.takeIf { it.phase != Phase.OVER }?.let { store.jot(it); store.record(it) }
        panel = p
        // L'ecran ne reste allume que pendant qu'on joue ou qu'on regarde : un telephone oublie sur un menu s'eteint.
        lit(p == Panel.NONE || p == Panel.ENDING || p == Panel.POSTER); game.stir()
        wake()
        if ((p == Panel.NONE || p == Panel.HOME) && game.awake && !sound.on) listen()
        game.covered = p != Panel.NONE; game.hidden = p != Panel.NONE && p != Panel.ENDING
    }

    private var rival by mutableStateOf<Rival?>(null)
    private fun play(state: GameState) {
        val s = Sim(state); if (state.time == 0f && stars(state.game, state.city, store.best(state.city, state.game)) > 0) s.quicken(); s.maiden = store.total() == 0; game.start(s); deal = fresh(); rival = null; watched = -1
        studio.launch { val r = store.rival(state); runOnUiThread { if (game.sim === s) { s.rival = r; rival = s.rival } } }
        show(if (state.phase == Phase.CHOICE) Panel.GIFT else Panel.NONE)
        // Une mise a jour s'installe et peut fermer le jeu : la partie s'ecrit tout de suite, puis souvent.
        if (updater.state.value == Update.Installing) { save(); game.removeCallbacks(jot); game.postDelayed(jot, 2000) }
    }

    /** Toutes les quinze secondes de jeu : un arret brutal ne coute jamais une partie. */
    private val jot = object : Runnable { override fun run() { if (panel == Panel.NONE && !game.busy) game.played?.state?.takeIf { it.phase == Phase.PLAY }?.let(store::jot); game.postDelayed(this, if (updater.state.value == Update.Installing) 2000 else 15000) } }
    override fun onResume() { super.onResume(); dated(); game.awake = true; game.stir(); game.removeCallbacks(jot); game.postDelayed(jot, 15000); listen(); immersive(); updater.resumed(); registerReceiver(unplugged, android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }
    private val audio by lazy { getSystemService(android.media.AudioManager::class.java) }
    /** Un appel ou une autre application prend le son : la partie attend. Une simple notification ne l'arrete pas. */
    private val focus by lazy { android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_GAME).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener { k -> when (k) {
            android.media.AudioManager.AUDIOFOCUS_GAIN -> if (game.awake) sound.start()
            android.media.AudioManager.AUDIOFOCUS_LOSS, android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> hold() } }.build() }
    private val unplugged = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: android.content.Intent) { if (panel == Panel.NONE) show(Panel.PAUSE) } }
    private fun hold() { sound.stop(); if (panel == Panel.NONE) show(Panel.PAUSE) }
    /** Le joueur ecoute deja quelque chose : le jeu ne le lui coupe pas. */
    private fun listen() { if (sound.on || audio.isMusicActive || audio.requestAudioFocus(focus) != android.media.AudioManager.AUDIOFOCUS_REQUEST_FAILED) sound.start() }
    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); if (f) immersive() }
    override fun onPause() {
        game.awake = false; game.dive()
        super.onPause(); game.removeCallbacks(jot)
        updater.paused(); unregisterReceiver(unplugged)
        sound.stop(); audio.abandonAudioFocusRequest(focus)
        game.unzoom(); save(); Shortcuts.refresh(this, store)
        if (panel == Panel.NONE) show(Panel.PAUSE)
    }
    private fun save() { game.played?.state?.takeIf { it.phase != Phase.OVER }?.let { store.save(it); store.record(it) } }
    private fun immersive() = WindowInsetsControllerCompat(window, window.decorView).run {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    // ================================================================ plan des menus
    /**
     * Les menus sont les quartiers d'un meme plan : passer de l'un a l'autre deplace la vue, et une ligne relie
     * l'arret qu'on a touche a celui ou l'on arrive. ports : centre de chaque arret, dans son panneau.
     */
    private val ports = mutableStateMapOf<Pair<Panel, Sign>, Offset>()
    private val here = staticCompositionLocalOf<Pair<Panel, () -> androidx.compose.ui.layout.LayoutCoordinates?>?> { null }
    private class Trip(val from: Panel, val to: Panel)
    private fun paint(p: Panel) = when (p) { Panel.PAUSE -> field(1); Panel.SETTINGS -> field(3); Panel.GIFT -> field(4); Panel.OVER -> field(0); Panel.DAILY -> hue(2); Panel.LINES -> field(4); else -> Color.Transparent }
    /** Ordre du plan, de haut en bas : reglages, villes, pause et bilans, partie. */
    private fun floor(p: Panel) = when (p) { Panel.SETTINGS, Panel.DAILY, Panel.LINES -> 0; Panel.HOME -> 1; Panel.PAUSE, Panel.GIFT, Panel.OVER -> 2; Panel.POSTER -> 3; else -> 4 }
    /** Arret de depart et arret d'arrivee, du haut vers le bas. */
    private fun link(up: Panel, low: Panel): Pair<Sign?, Sign?> = when {
        up == Panel.SETTINGS -> Sign.CLOSE to Sign.GEAR
        up == Panel.DAILY && low == Panel.HOME -> Sign.CLOSE to Sign.DAILY
        up == Panel.LINES && low == Panel.HOME -> Sign.CLOSE to Sign.STOPS
        up == Panel.HOME && floor(low) == 2 -> Sign.PLAY to Sign.HOME
        else -> null to null
    }

    @Composable private fun Atlas(panel: Panel, content: @Composable (Panel) -> Unit) {
        val last = remember { arrayOf(Trip(panel, panel)) }
        // On rebrousse chemin en route : le plan repart d'ou il est, sans saut.
        val move = remember { arrayOfNulls<Animatable<Float, *>>(1) }; val old = last[0]
        if (old.to != panel) last[0] = Trip(old.to, panel)
        val trip = last[0]
        val k = remember(trip) { Animatable(if (trip.from == trip.to || floor(trip.from) == floor(trip.to)) 1f else if (trip !== old && trip.to == old.from) 1f - (move[0]?.value ?: 1f) else 0f).also { move[0] = it } }
        var done by remember(trip) { mutableStateOf(k.value == 1f) }
        LaunchedEffect(trip) { if (!done) { k.animateTo(1f, tween(if (still) 1 else (760 * (1f - k.value)).toInt().coerceAtLeast(200), easing = CubicBezierEasing(.55f, 0f, .15f, 1f))); done = true } }
        val down = floor(trip.to) > floor(trip.from)
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
            val h = constraints.maxHeight.toFloat(); val w = constraints.maxWidth.toFloat()
            val veil = animateFloatAsState(if (peek) 0f else 1f, tween(220), label = "")
            // key doit etre seul dans la boucle : derriere un if, le panneau quitte serait refait a neuf au lieu de glisser.
            for (p in listOf(trip.from, trip.to).distinct().filter { floor(it) < 4 && (it == trip.to || !done) }) key(p) {
                val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                fun shift() = if (p == trip.to) (1f - k.value) * (if (down) h else -h) else -k.value * (if (down) h else -h)
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = shift(); alpha = if (p == Panel.GIFT) veil.value else 1f }.background(paint(p)).anchor { at[0] = it }
                    // Un panneau qui sort ne repond plus : un double toucher ne lance pas deux parties.
                    .pointerInput(p != trip.to) { if (p != trip.to) awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() } } }
                    .then(if (p == Panel.HOME) Modifier else Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {})) {
                    val draw: DrawScope.() -> Unit = {
                        val (up, low) = if (down) trip.from to trip.to else trip.to to trip.from
                        val (a, b) = link(up, low)
                        val s = a?.let { ports[up to it] }; val e = b?.let { ports[low to it] }
                        val u = 1.dp.toPx(); val pts = when {
                            // Relie les deux arrets par un pan a 45 degres, au passage d'un quartier a l'autre.
                            s != null && e != null -> {
                                val c = minOf(kotlin.math.abs(e.x - s.x) / 2, h - s.y, e.y).coerceAtLeast(0f); val g = if (e.x > s.x) c else -c
                                listOf(V2(s.x, s.y), V2(s.x, h - c), V2(s.x + g, h), V2(e.x - g, h), V2(e.x, h + c), V2(e.x, h + e.y))
                            }
                            // Vers la partie : la ligne continue sous l'ecran.
                            floor(low) == 4 && up != Panel.HOME && up != Panel.POSTER -> (ports[up to if (up != Panel.OVER) Sign.PLAY else if ((game.sim?.state?.daily ?: 0) > 0) Sign.AGAIN else Sign.DICE] ?: Offset(w / 2, h * .66f)).let { listOf(V2(w / 2, it.y), V2(w / 2, h * 1.02f)) }
                            else -> null
                        }
                        if (pts != null && (up == p || low == p)) drawPath(Path().apply { rounded(pts.filterIndexed { i, v -> i == 0 || v.dist(pts[i - 1]) > 1f }, false, 40 * u).forEachIndexed { i, v -> val y = v.y - if (p == low) h else 0f; if (i == 0) moveTo(v.x, y) else lineTo(v.x, y) } },
                            if (p == Panel.HOME) Ink else Cream, style = Stroke(12 * u, join = StrokeJoin.Round))
                    }
                    if (p != Panel.HOME) Canvas(Modifier.fillMaxSize()) { draw() }
                    CompositionLocalProvider(here provides (p to { at[0] }), wire provides draw) { content(p) }
                }
            }
        }
    }
    /** Trait de liaison, que l'accueil pose entre sa carte et ses boutons. */
    private val wire = staticCompositionLocalOf<DrawScope.() -> Unit> { {} }
    private fun Modifier.anchor(f: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit) = then(Modifier.onPlaced(f))

    // ================================================================ elements
    /** Assez large pour la mise en page couchee. Une demi-fenetre presque carree garde celle du telephone debout, qui defile. */
    @Composable private fun broad() = LocalConfiguration.current.run { screenWidthDp >= 600 && screenWidthDp * 1.25f >= screenHeightDp }
    @Composable private fun Badge(f: Feat, size: Dp, disc: Color, ink: Color, m: Modifier = Modifier, base: Color = Paper) = Canvas(m.size(size)) { drawIntoCanvas { Picto.badge(it.nativeCanvas, f, this.size.width / 2, this.size.height / 2, this.size.width, disc.compositeOver(base).toArgb(), ink.toArgb()) } }
    @Composable private fun Icon(s: Sign, size: Dp = 26.dp, color: Color = Ink, m: Modifier = Modifier) = Canvas(m.size(size)) { drawIntoCanvas { Picto.draw(it.nativeCanvas, s, this.size.width / 2, this.size.height / 2, this.size.width, color.toArgb()) } }

    /** Arret : le bouton de tous les menus. Un disque franc sur sa ligne, qui s'enfonce et sonne. */
    @Composable private fun Stop(s: Sign, name: String, size: Dp = 72.dp, fill: Color = Cream, tint: Color = Dark, ring: Color? = null, note: Int = 62, port: Boolean = true, on: Boolean? = null, go: () -> Unit) {
        val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val down by touch.collectIsPressedAsState()
        val k by animateFloatAsState(if (down) .84f else 1f, spring(.4f, 700f), label = "")
        val spot = here.current
        Box(Modifier.size(size).onGloballyPositioned { c -> if (port && spot != null) spot.second()?.takeIf { it.isAttached }?.let { ports[spot.first to s] = it.localPositionOf(c, Offset(c.size.width / 2f, c.size.height / 2f)) } }
            .graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(ring ?: fill).padding(if (ring != null) size * .085f else 0.dp).clip(CircleShape).background(fill)
            .clickable(touch, null) { if (note > 0) game.conductor.menu(Timbre.CORDE, note.toFloat(), .2f); go(); haptic.play(android.view.HapticFeedbackConstants.CONFIRM) }.semantics { contentDescription = name; role = if (on == null) Role.Button else Role.Switch; if (on != null) toggleableState = ToggleableState(on) }, Alignment.Center) { Icon(s, size * .46f, tint) }
    }

    /** Arret qui remplace une partie : le premier toucher previent, un anneau se vide, le second confirme. */
    @Composable private fun Twice(s: Sign, name: String, size: Dp = 72.dp, fill: Color = Cream, tint: Color = Dark, ring: Color? = null, note: Int = 62, lost: String? = null, go: () -> Unit) {
        var armed by remember { mutableStateOf(false) }; val left = remember { Animatable(0f) }
        LaunchedEffect(armed) { if (armed) {
            // Le delai ne depend pas de l'animation : elle est instantanee quand Android les coupe.
            launch { left.snapTo(1f); left.animateTo(0f, androidx.compose.animation.core.tween(if (lost != null) 3600 else 2400, easing = androidx.compose.animation.core.LinearEasing)) }
            kotlinx.coroutines.delay(if (lost != null) 3600 else 2400); armed = false } }
        Box(Modifier.size(size)) {
            Stop(s, if (armed) "$name : toucher encore pour ${lost ?: "effacer la partie en cours"}" else name, size, if (armed) hue(0) else fill, if (armed) Cream else tint, ring, if (armed) note + 7 else note) { if (armed) { armed = false; go() } else armed = true }
            // Ce qui va disparaitre, ecrit au-dessus de l'arret.
            if (armed && lost != null) androidx.compose.ui.window.Popup(Alignment.BottomCenter, androidx.compose.ui.unit.IntOffset(0, -with(androidx.compose.ui.platform.LocalDensity.current) { (size + 8.dp).roundToPx() })) {
                Text("Toucher encore pour $lost", Modifier.widthIn(max = 270.dp).background(Dark, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp), fontSize = 16.sp, lineHeight = 21.sp, fontFamily = Heavy, color = Cream) }
            if (armed) Canvas(Modifier.matchParentSize()) { val w = 5.dp.toPx(); drawArc(Cream, -90f, 360f * left.value, false, Offset(w * 1.6f, w * 1.6f), androidx.compose.ui.geometry.Size(this.size.width - w * 3.2f, this.size.height - w * 3.2f), style = androidx.compose.ui.graphics.drawscope.Stroke(w)) }
        }
    }

    /** Le plan de ligne, avec une pastille doree tant qu'une ville nouvelle attend. */
    @Composable private fun Plan() = Box {
        Stop(Sign.STOPS, "Plan de ligne", 56.dp, Ink, Paper, note = 60) { show(Panel.LINES) }
        if (remember { Game.entries.any { g -> FRESH.any { id -> CITIES.any { it.id == id } && store.fresh(g, id) } } }) Box(Modifier.align(Alignment.TopEnd).size(17.dp).background(Paper, CircleShape).padding(3.dp).background(hue(2), CircleShape))
    }

    /** Ligne pleine largeur sur laquelle sont poses les arrets ; une rame y passe. */
    @Composable private fun Rail(color: Color, train: Color, height: Dp, content: @Composable RowScope.() -> Unit) = Box(Modifier.fillMaxWidth().height(height), Alignment.Center) {
        // La rame passe, puis la ligne reste libre un moment : entre deux passages, plus rien ne se redessine.
        val lane = remember { Animatable(-1f) }
        if (!still) LaunchedEffect(Unit) { while (true) { lane.snapTo(-.3f); lane.animateTo(1.5f, tween(3400, easing = LinearEasing)); kotlinx.coroutines.delay(5200) } }
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height / 2; val u = 1.dp.toPx()
            drawLine(color, Offset(0f, y), Offset(size.width, y), 12 * u)
            // La motrice a un nez rond.
            val run = lane.value; if (run > -.9f && run < 1.49f) { drawRoundRect(train, Offset(run * size.width + 12 * u, y - 11 * u), androidx.compose.ui.geometry.Size(43 * u, 22 * u), androidx.compose.ui.geometry.CornerRadius(11 * u))
            for (i in 0..2) drawRoundRect(train, Offset(run * size.width - i * 45 * u, y - 11 * u), androidx.compose.ui.geometry.Size(41 * u, 22 * u), androidx.compose.ui.geometry.CornerRadius(6 * u)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }

    /** Entree a ressort, apres un delai cale sur la musique. */
    private var calm = false
    /** La valeur ne se lit qu'au dessin : rien ne se recompose pendant une entree. */
    @Composable private fun entrance(delay: Float = 0f): () -> Float {
        val a = remember { Animatable(if (calm) 1f else 0f) }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay((delay * 1000).toLong()); a.animateTo(1f, spring(.55f, 380f)) }
        return { a.value }
    }
    private fun Modifier.enter(a: () -> Float, from: Float = .6f) = graphicsLayer { val v = a(); val k = from + (1f - from) * v; scaleX = k; scaleY = k; alpha = v.coerceIn(0f, 1f) }

    /** Contenu d'un menu ; l'aplat de couleur et la ligne qui y mene viennent du plan. */
    @Composable private fun Stage(side: Alignment.Horizontal = Alignment.CenterHorizontally, content: @Composable ColumnScope.() -> Unit) =
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides Cream) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp), horizontalAlignment = side, content = content)
            }
        }
    @Composable private fun Huge(t: String, size: Int = 54, color: Color = Cream) = Text(t, Modifier.padding(horizontal = 20.dp), fontSize = size.sp, lineHeight = (size * 1.08f).sp, fontFamily = Heavy, color = color, textAlign = TextAlign.Center)

    // ================================================================ accueil
    /** Vitrines deja construites : revenir sur une ville ou changer d'etage ne la fait jamais disparaitre. */
    private val towns = object : LinkedHashMap<String, kotlinx.coroutines.Deferred<Sim>>(32, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, kotlinx.coroutines.Deferred<Sim>>) = size > 18 }
    private val studio = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private fun town(g: Game, i: Int, seed: Long) = CITIES[i].id.let { id -> towns.getOrPut("$g $id $seed") { studio.async { when (g) { Game.RAIL -> postcard(id, seed); Game.ROAD -> suburb(id, seed) } } } }
    private fun fresh() = System.nanoTime() % 1_000_000_007L
    private var deal = fresh()

    /** Hauteur de la ligne dans chaque ville, en part d'ecran : elle monte et descend d'une ville a l'autre. */
    private fun level(i: Int, upright: Boolean) = if (upright) floatArrayOf(.80f, .735f, .825f, .75f, .81f, .73f)[i.mod(6)] else floatArrayOf(.735f, .685f, .745f, .695f, .74f, .68f)[i.mod(6)]

    /** Ville qu'on regardait : on la retrouve en revenant d'un autre menu, jusqu'a la prochaine partie. */
    private var watched = -1
    @Composable private fun Home() {
        val scope = rememberCoroutineScope()
        val upright = LocalConfiguration.current.run { screenHeightDp > screenWidthDp * 1.25f }
        // Chaque partie lancee retire les cartes au sort : celle qu'on voit est celle qu'on joue.
        val draw = remember { deal }
        val total = remember { store.total() }
        val pager = rememberPagerState(remember { aim.also { aim = -1 }.takeIf { it >= 0 } ?: watched.takeIf { it >= 0 } ?: CITIES.indexOfFirst { it.id == store.last(store.game) }.coerceAtLeast(0) }) { CITIES.size }
        glide = { k -> scope.launch { pager.animateScrollToPage(k) } }
        // Quatre etages : rails, routes, port, reseaux. On glisse vers le haut ou le bas pour en changer.
        val mode = remember { Animatable(store.game.ordinal.toFloat()) }
        fun go(k: Int) { val g = Game.entries[k.coerceIn(0, Game.entries.lastIndex)]; if (g != store.game) game.conductor.menu(Timbre.CORDE, 57f + 5 * g.ordinal, .16f); store.game = g; scope.launch { mode.animateTo(g.ordinal.toFloat(), spring(.85f, 170f)) } }
        // Celle qu'on regarde d'abord, seule ; puis les voisines, a cote, au-dessus et au-dessous.
        LaunchedEffect(Unit) { snapshotFlow { pager.targetPage to kotlin.math.round(mode.targetValue).toInt().coerceIn(0, Game.entries.lastIndex) }.collectLatest { (i, k) ->
            watched = i; town(Game.entries[k], i, draw).join(); landed = true
            for (j in listOf(i + 1, i - 1)) if (j in CITIES.indices) town(Game.entries[k], j, draw).join()
            for (g in Game.entries) town(g, i, draw).join()
        } }
        val wire = wire.current
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            var from = 0f; val v = androidx.compose.ui.input.pointer.util.VelocityTracker()
            // Un geste bref suffit : c'est l'elan qui decide, sinon la distance.
            detectVerticalDragGestures(onDragStart = { from = kotlin.math.round(mode.value); v.resetTracking() }, onDragCancel = { go(kotlin.math.round(mode.value).toInt()) },
                onDragEnd = { val fling = -v.calculateVelocity().y / size.height; val d = mode.value - from
                    go((from + if (d > .14f || fling > .6f && d > .01f) 1 else if (d < -.14f || fling < -.6f && d < -.01f) -1 else 0).toInt()) }) { c, d ->
                c.consume(); v.addPosition(c.uptimeMillis, c.position)
                // Au bout de la course, la carte resiste.
                val x = mode.value - d / size.height * if (mode.value < 0f || mode.value > Game.entries.lastIndex) .3f else 1f
                scope.launch { mode.snapTo(x.coerceIn(-.12f, Game.entries.lastIndex + .12f)) }
            }
        }) {
            val high = maxHeight
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0) { i ->
                Box(Modifier.fillMaxSize().clipToBounds()) {
                    for (game in Game.entries) key(game) {
                        val k = game.ordinal
                        val near by remember { derivedStateOf { abs(mode.value - k) < .999f } }
                        if (near) Box(Modifier.fillMaxSize().graphicsLayer { translationY = (k - mode.value) * size.height }.clipToBounds()) {
                            City(i, game, draw, upright, high, total, pager.currentPage == i && store.game == game, { (pager.currentPage - i) + pager.currentPageOffsetFraction }, if (pager.currentPage == i && kotlin.math.round(mode.targetValue).toInt() == k) wire else { {} }) { go(it) }
                        }
                    }
                }
            }
            Text(if (upright || maxWidth < 560.dp) "Mini\nTransport" else "Mini Transport", Modifier.graphicsLayer { translationY = -mode.value * size.height * 3; alpha = (1f - mode.value).coerceIn(0f, 1f) }.padding(start = 24.dp, top = if (upright) 48.dp else 18.dp), fontSize = 30.sp, lineHeight = 31.sp, fontFamily = Heavy, color = Ink)
            // Fenetre etroite : deux arrets de front, comme debout, pour laisser la ligne des jeux au milieu.
            val tight = upright || maxWidth < 560.dp
            Row(Modifier.fillMaxWidth().padding(end = 20.dp, top = if (upright) 48.dp else 18.dp), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
                // Debout, trois arrets de front couvriraient la ligne des jeux : la mise a jour passe sous les reglages.
                val novice = store.novice
                if (!tight) { UpdateButton(); if (!novice) Plan() }
                // Jaune tant que le defi du jour attend.
                val fresh = remember(date) { Daily(date).let { store.best(it) < 0 || store.has(it) } }
                if (!novice) Stop(Sign.DAILY, "Défi du jour", 56.dp, if (fresh) hue(2) else Ink, if (fresh) Dark else Paper, note = 64) { show(Panel.DAILY) }
                Stop(Sign.GEAR, "Réglages", 56.dp, Ink, Paper, note = 57) { show(Panel.SETTINGS) }
            }
            if (tight) Row(Modifier.align(Alignment.TopEnd).padding(end = 20.dp, top = if (upright) 114.dp else 84.dp), Arrangement.spacedBy(10.dp)) { UpdateButton(); if (!store.novice) Plan() }
            // Un echec de mise a jour s'explique sous son bouton.
            (updater.state.collectAsState().value as? Update.Failed)?.takeIf { it.m != null }?.let {
                Text(it.why, Modifier.align(Alignment.TopEnd).padding(end = 20.dp, top = if (upright) 180.dp else if (tight) 150.dp else 84.dp).background(Paper, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 14.sp, color = Ink)
            }
        }
    }

    /** Une ville : sa carte vivante, son nom, et la ligne qui traverse tout le plan avec ses arrets. */
    @Composable private fun City(i: Int, game: Game, seed: Long, upright: Boolean, high: Dp, total: Int, live: Boolean, drift: () -> Float, wire: DrawScope.() -> Unit, flip: (Int) -> Unit) {
        val c = CITIES[i]; val road = game == Game.ROAD
        // Le jeu s'ouvre d'abord, puis ses villes, avec les memes voyageurs.
        val allowed = remember { store.opened(game) }
        val open = total >= c.unlock && allowed
        val lack = maxOf(c.unlock, if (allowed) 0 else game.need) - total
        // Mode expert, ouvert par la deuxieme etoile : la flamme bascule la ville, avec son record et sa partie a lui.
        val expert = remember { store.expert(game, c.id) }; var hard by remember { mutableStateOf(store.hard(game, c.id)) }
        val best = store.best(c.id, game, hard)
        val lost = remember { if (open) store.lost(game, c.id) else null }
        val mine = remember(hard) { store.has(game, c.id, hard) }; val top = remember(hard) { store.hasTop(game, c.id, hard) }
        val col by androidx.compose.animation.animateColorAsState(if (hard) EMBER else hue((i + 3 * game.ordinal) % TRAMS), tween(260), label = "")
        val y = high * level(i, upright)
        val big = if (upright) 120.dp else 92.dp; val small = if (upright) 72.dp else 62.dp; val swap = if (upright) 58.dp else 46.dp
        // La vitrine se construit hors du fil d'affichage, puis apparait : le glissement d'une ville a l'autre reste fluide.
        val job = town(game, i, seed)
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val sim by produceState(if (job.isCompleted) job.getCompleted() else null, job) { value = job.await() }
        val seen by animateFloatAsState(if (sim == null) 0f else if (open) 1f else .25f, tween(if (still) 0 else 320), label = "")
        val night = dark
        Box(Modifier.fillMaxSize().background(Color(if (night) c.colors.groundNight else c.colors.groundDay)))
        sim?.let { town -> AndroidView({ x -> GameView(x, store, synth, demo = true).also { it.dark = night; it.start(town) } }, Modifier.fillMaxSize().graphicsLayer { alpha = seen }) { it.dark = night } }
        val run by if (still) remember { mutableFloatStateOf(-1f) } else rememberInfiniteTransition(label = "").animateFloat(0f, 1f, infiniteRepeatable(tween(6200, easing = LinearEasing)), label = "")
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            wire()
            val u = 1.dp.toPx(); val w = size.width; val m = size.height * level(i, upright)
            // Moitie de la marche vers chaque ville voisine : la page d'a cote dessine l'autre moitie.
            val a = if (i == 0) 0f else size.height * (level(i - 1, upright) - level(i, upright)) / 2
            val b = if (i == CITIES.lastIndex) 0f else size.height * (level(i + 1, upright) - level(i, upright)) / 2
            val pts = listOf(V2(-40 * u, m + a + 40 * u * kotlin.math.sign(a)), V2(abs(a), m), V2(w - abs(b), m), V2(w + 40 * u, m + b + 40 * u * kotlin.math.sign(b)))
            val way = Track(rounded(pts, false, minOf(46 * u, 1.3f * (listOf(abs(a), abs(b)).filter { it > 0f }.minOrNull() ?: 46f))))
            fun line(p: List<V2>, col: Color, k: Float, fx: androidx.compose.ui.graphics.PathEffect? = null) = drawPath(Path().apply { p.forEachIndexed { n, v -> if (n == 0) moveTo(v.x, v.y) else lineTo(v.x, v.y) } }, col, style = Stroke(k * u, join = StrokeJoin.Round, pathEffect = fx))
            // Correspondances entre les jeux, d'un etage a l'autre.
            val x = w / 2
            if (game != Game.entries.last()) line(listOf(V2(x, m), V2(x, size.height + 2f)), Ink, 12f)
            if (game != Game.RAIL) line(listOf(V2(x, -2f), V2(x, (if (upright) 76.dp else 46.dp).toPx())), Ink, 12f)
            if (road) {
                line(way.pts, if (night) Color(0xFF7E828C) else Color(0xFFFDFBF6), 37f); line(way.pts, Color(if (night) Pavement.NIGHT else Pavement.DAY), 32f)
                line(way.pts, Color(0xFFFDFBF6).copy(alpha = if (night) .5f else .8f), 2.2f, androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(11 * u, 11 * u)))
            } else line(way.pts, Ink, 12f)
            fun car(s: Float, half: Float, tall: Float, hue: Color, nose: Boolean, side: Float = 0f, back: Boolean = false) {
                if (s < 0f || s > way.length) return
                val q = way.at(s); val d = way.dir(s) * if (back) -1f else 1f; val o = q + d.perp() * (side * u)
                rotate(Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat(), Offset(o.x, o.y)) {
                    val r = androidx.compose.ui.geometry.CornerRadius((if (nose) tall else 5f) * u)
                    drawRoundRect(hue, Offset(o.x - half * u, o.y - tall * u), androidx.compose.ui.geometry.Size(2 * half * u, 2 * tall * u), r)
                    if (nose) { drawRoundRect(hue, Offset(o.x - half * u, o.y - tall * u), androidx.compose.ui.geometry.Size(half * u, 2 * tall * u), androidx.compose.ui.geometry.CornerRadius(3 * u)); drawRect(Dark, Offset(o.x + half * .38f * u, o.y - tall * .62f * u), androidx.compose.ui.geometry.Size(4 * u, tall * 1.24f * u)) }
                    else drawRoundRect(Cream, Offset(o.x - (half - 3.5f) * u, o.y - (tall - 3.5f) * u), androidx.compose.ui.geometry.Size(2 * (half - 3.5f) * u, 2 * (tall - 3.5f) * u), androidx.compose.ui.geometry.CornerRadius(2 * u))
                }
            }
            if (run >= 0f) if (road) for (n in 0..4) { val z = ((run + n * .23f) % 1f) * way.length; car(if (n % 2 == 0) z else way.length - z, 11f, 5.6f, hue(n), true, 7.4f, n % 2 == 1) }
                else { val z = run * (way.length + 160 * u); car(z, 21f, 11f, col, true); for (n in 1..2) car(z - n * 45 * u, 20f, 11f, col, false) }
        }
        // Le nom se pose autrement dans chaque ville, et glisse un peu moins vite que la carte.
        val side = if (!upright) 0 else i % 3
        Column(Modifier.fillMaxWidth().height(y - big / 2).graphicsLayer { translationX = drift() * size.width * .35f }.padding(horizontal = 22.dp).padding(bottom = if (upright) 6.dp else 0.dp),
            Arrangement.Bottom, if (side == 0) Alignment.Start else if (side == 1) Alignment.End else Alignment.CenterHorizontally) {
            // Le nom tient toujours sur sa ligne, quelle que soit la taille de texte du telephone.
            val ruler = androidx.compose.ui.text.rememberTextMeasurer(); val room = with(androidx.compose.ui.platform.LocalDensity.current) { (LocalConfiguration.current.screenWidthDp.dp * (if (upright) 1f else .5f) - 48.dp).toPx() }; val plate = LocalTextStyle.current; val full = if (upright) 52f else 44f
            val fit = remember(c.name, room) { full * minOf(1f, room / ruler.measure(c.name, plate.merge(TextStyle(fontSize = full.sp, fontFamily = Heavy)), softWrap = false, maxLines = 1).size.width) }
            Text(c.name, fontSize = fit.sp, lineHeight = (if (upright) 56 else 46).sp, fontFamily = Heavy, color = Ink, maxLines = 1, softWrap = false)
            // Ce que demande l'exploit, en grand le temps de le lire.
            // Un seul mot a la fois : l'exploit, ou ce que la ville a de particulier.
            var told by remember { mutableStateOf<String?>(null) }; var says by remember { mutableStateOf("") }
            fun tell(t: String) { told = if (told == t) null else t; says = t; this@MainActivity.game.conductor.menu(Timbre.CORDE, if (told != null) 64f else 60f, .16f) }
            LaunchedEffect(told, live) { if (!live) told = null; if (told != null) { kotlinx.coroutines.delay(3600); told = null } }
            androidx.compose.animation.AnimatedVisibility(told != null) { Text(says, Modifier.padding(bottom = 3.dp), fontSize = 19.sp, lineHeight = 23.sp, fontFamily = Heavy, color = Ink, maxLines = 3) }
            // Toucher le record rejoue la partie qui l'a fait.
            Row(Modifier.heightIn(min = 32.dp).then(if (top && open) Modifier.clip(CircleShape).clickable { store.top(game, c.id, hard)?.let { poster(it, Panel.HOME) } }.semantics { contentDescription = "Revoir la meilleure partie" } else Modifier), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                if (!open) { Icon(Sign.LOCK, 22.dp, Ink); Text("$lack", fontSize = 22.sp, fontFamily = Heavy) }
                else { Medals(stars(game, c.id, best), 24.dp); if (best > 0) Text("$best", Modifier.padding(start = 5.dp), fontSize = 22.sp, fontFamily = Heavy); if (top) Icon(Sign.POSTER, 24.dp, Ink)
                    if (expert) Box(Modifier.padding(start = 2.dp).size(46.dp, 32.dp).clip(CircleShape).background(if (hard) EMBER else Ink.copy(alpha = .1f)).clickable { hard = !hard; store.hard(game, c.id, hard); this@MainActivity.game.conductor.menu(Timbre.CORDE, if (hard) 50f else 62f, .2f); haptic.play(android.view.HapticFeedbackConstants.CONFIRM) }.semantics { contentDescription = if (hard) "Mode expert, actif" else "Mode expert"; role = Role.Switch }, Alignment.Center) { Icon(Sign.FLAME, 22.dp, if (hard) hue(2) else Ink) }
                    // Ce que cette ville a de particulier.
                    own(game, c.id)?.let { (s, n) -> Icon(s, 24.dp, Ink.copy(alpha = .55f), Modifier.clip(CircleShape).clickable { tell(if (game == Game.ROAD) TRAITS[c.id]!!.boon else n) }.semantics { contentDescription = n }) }
                    // Son exploit : l'insigne, dore une fois gagne. Le toucher dit ce qu'il demande.
                    if (store.dared(game, c.id)) { val won = store.badge(game, c.id); val f = Feat.of(game, c.id)
                        Badge(f, 30.dp, if (won) hue(2) else Ink.copy(alpha = .13f), if (won) Dark else Ink, Modifier.clip(CircleShape).clickable { tell("${f.title} · ${Feat.goal(game, c.id)}") }.semantics { contentDescription = "Exploit : ${f.title}" + if (won) ", accompli" else "" }) } }
            }
        }
        val plain = if (night) Paper else Cream
        Row(Modifier.fillMaxWidth().offset(y = y - big / 2).height(big), Arrangement.spacedBy(if (upright) 22.dp else 30.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (!open) Box(Modifier.size(big * .8f)) {
                // L'anneau se remplit avec les records ; le toucher mene a la ville ou ils montent le plus vite.
                Stop(Sign.LOCK, "Encore $lack voyageurs pour ouvrir ${c.name}", big * .8f, plain, Ink, Ink, 50, port = false) {
                    val g = if (allowed) game else Game.RAIL; if (g != game) flip(g.ordinal)
                    glide(CITIES.indices.filter { total >= CITIES[it].unlock }.minByOrNull { store.best(CITIES[it].id, g).toFloat() / goals(g, CITIES[it].id)[2] } ?: 0) }
                Canvas(Modifier.matchParentSize()) { val w = big.toPx() * .8f * .085f; drawArc(hue(2), -90f, 360f * (1f - lack.toFloat() / (lack + total)).coerceIn(0f, 1f), false, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = androidx.compose.ui.graphics.drawscope.Stroke(w)) }
            }
            else {
                // Partie libre : tout le materiel, sans fin. Elle reprend la ou on l'a laissee.
                if (store.novice && !store.hasFree(c.id, game)) Spacer(Modifier.width(small)) else Stop(Sign.FREE, "Mode libre", small, plain, Ink, Ink, 58) { play(store.loadFree(c.id, game) ?: Sim.of(game, c.id, seed, free = true).state) }
                Box(Modifier.onGloballyPositioned { if (live) stand = it.boundsInWindow().let { b -> android.graphics.RectF(b.left, b.top, b.right, b.bottom) } to col.toArgb() }) {
                    Stop(Sign.PLAY, if (mine) "Reprendre" else "Jouer", big, col, Cream, Ink, port = live) { play(store.load(game, c.id, hard) ?: Sim.of(game, c.id, seed, hard = hard).state) } }
                if (mine) Twice(Sign.DICE, "Nouvelle partie", small, plain, Ink, Ink, 65) { store.load(game, c.id, hard)?.let(store::keep); play(Sim.of(game, c.id, seed, hard = hard).state) }
                else if (lost != null && !hard) Stop(Sign.PAST, "Reprendre la partie perdue au jour ${lost.second + 1}", small, plain, Ink, Ink, 67) { store.rewind(lost.first, lost.second)?.let(::play) } else Spacer(Modifier.width(small))
            }
        }
        Box(Modifier.fillMaxSize().padding(top = if (upright) 47.dp else 20.dp, bottom = if (upright) 14.dp else 6.dp)) {
            @Composable fun to(k: Int, at: Alignment) = Box(Modifier.align(at)) { Stop(face(Game.entries[k]), names[k], swap, Ink, Paper, note = 57 + 6 * k, port = false) { flip(k) } }
            if (game != Game.RAIL) to(game.ordinal - 1, Alignment.TopCenter)
            if (game != Game.entries.last() && !store.novice) to(game.ordinal + 1, Alignment.BottomCenter)
        }
    }
    /** Ce qui n'appartient qu'a cette ville dans ce jeu. */
    private fun own(g: Game, id: String): Pair<Sign, String>? = when (g) { Game.RAIL -> SPECIAL[id]?.let { sign(it) to it.title }; Game.ROAD -> TRAITS[id]?.let { sign(it) to it.title } }
    private val names = listOf("Vers les rails", "Vers les routes")
    private fun face(g: Game) = when (g) { Game.RAIL -> Sign.TRAM; Game.ROAD -> Sign.CAR }
    /** Trois etoiles, pleines quand elles sont gagnees. */
    @Composable private fun Medals(n: Int, size: Dp, off: Color = Ink.copy(alpha = .18f), won: Color = hue(2)) = Row(Modifier.semantics { contentDescription = if (n < 2) "$n étoile" else "$n étoiles" }) { for (i in 0..2) Icon(Sign.STAR, size, if (i < n) won else off) }

    /** Fleche s'il y a une nouvelle version, puis cercle qui se remplit. Rien sinon. */
    @Composable private fun UpdateButton(always: Boolean = false, size: Dp = 56.dp) {
        val (a, b) = if (always) Cream to hue(3) else hue(0) to Cream
        val u = updater.state.collectAsState().value
        when (u) {
            is Update.Available -> Stop(Sign.UPDATE, "Installer la version ${u.m.version}", size, a, b) { save(); updater.install() }
            is Update.Downloading -> Box(Modifier.semantics { contentDescription = if (u.part >= 1f) "Prête : s’installe à l’accueil" else "Téléchargement" }, Alignment.Center) {
                CircularProgressIndicator({ u.part }, Modifier.size(size), color = a, strokeWidth = 7.dp, trackColor = a.copy(alpha = .3f))
                // Arrivee : elle attend l'accueil pour ne pas couper la partie.
                if (u.part >= 1f) Icon(Sign.HOME, 24.dp, if (always) Cream else Ink) else Text("${(u.part * 100).toInt()}", fontSize = 16.sp, fontFamily = Heavy, color = if (always) Cream else Ink)
            }
            Update.Installing -> CircularProgressIndicator(Modifier.size(size), color = a, strokeWidth = 7.dp)
            Update.Checking -> if (always) CircularProgressIndicator(Modifier.size(size), color = a, strokeWidth = 7.dp)
            Update.UpToDate -> if (always) Stop(Sign.CHECK, "À jour, vérifier encore", size, a, b) { updater.check(true) }
            is Update.Failed -> if (always || u.m != null) Stop(Sign.AGAIN, "Réessayer la mise à jour", size, a, b) { save(); updater.install() }
            else -> if (always) Stop(Sign.AGAIN, "Chercher une mise à jour", size, a, b) { updater.check(true) }
        }
    }

    // ================================================================ panneaux
    @Composable private fun Pause() = Stage(Alignment.Start) {
        // La partie quittee reste celle du panneau pendant qu'il glisse.
        val s = remember { game.sim }; Huge(s?.city?.name ?: ""); val wide = broad()
        @Composable fun Rule(title: String, line: String, gold: Boolean, icon: @Composable () -> Unit) = Column {
            Row(Modifier.padding(top = 12.dp).background(Dark, RoundedCornerShape(topEnd = 40.dp, bottomEnd = 40.dp)).padding(start = 22.dp, end = 30.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { icon(); Text(title, fontSize = 23.sp, fontFamily = Heavy, color = if (gold) hue(2) else Cream) }
            Text(line, Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp), fontSize = 17.sp, color = Cream)
        }
        // La regle du defi ou du mode expert, le caractere de la ville pour qui l'a oublie, et son exploit.
        val rules = ArrayList<@Composable () -> Unit>()
        s?.state?.twist?.let { t -> rules += { Rule(t.title, t.boon, true) { Icon(sign(t.gift), 34.dp, hue(2)) } } }
        if (s?.state?.hard == true) rules += { Rule("Expert", "Ce qui est tracé ne se retire plus", true) { Icon(Sign.FLAME, 34.dp, hue(2)) } }
        s?.let { it.manners?.takeIf { m -> m.awake }?.kind?.let { k -> Triple(sign(k), k.title, k.boon) } }?.let { (i, t, b) -> rules += { Rule(t, b, false) { Icon(i, 34.dp, hue(2)) } } }
        s?.feat?.takeIf { s.featOpen }?.let { f -> val won = s.honored || s.state.feat
            rules += { Rule(f.title, if (won) "Exploit accompli, l’insigne est à toi" else if (s.featLost) "Exploit perdu pour cette partie" else "Exploit : ${s.featGoal} voyageurs, déjà ${s.state.delivered}", won) { Badge(f, 38.dp, if (won) hue(2) else Cream.copy(alpha = if (s.featLost) .3f else 1f), Dark, base = Dark) } } }
        // Telephone couche : deux regles par rangee, pour que les arrets du bas restent entiers.
        for (row in rules.chunked(if (wide) 2 else 1)) Row { for (r in row) Box(if (wide) Modifier.weight(1f, fill = false) else Modifier) { r() } }
        Spacer(Modifier.height(if (rules.isEmpty()) 36.dp else 20.dp))
        @Composable fun again() { if (s?.state?.free == true) Twice(Sign.DICE, "Nouvelle ville libre", 72.dp, tint = hue(1), note = 65, lost = "effacer cette ville libre") { play(Sim.of(s.state.game, s.state.city, System.nanoTime() % 1_000_000_007L, free = true).state) }
            // Recommencer sans repasser par les villes : le de se touche deux fois.
            else if (s != null) Twice(Sign.DICE, if (s.state.daily > 0) "Recommencer le défi" else "Nouvelle partie", 72.dp, tint = hue(1), note = 65) { s.sign(); save(); store.keep(s.state)
                play(if (s.state.daily > 0) Daily.of(s.state.daily).start().state else Sim.of(s.state.game, s.state.city, System.nanoTime() % 1_000_000_007L, hard = s.state.hard).state) } }
        Rail(Cream, Dark, 128.dp) {
            if (wide) Spacer(Modifier.width(72.dp))
            Stop(Sign.HOME, "Villes", tint = hue(1), note = 57) { save(); show(Panel.HOME) }
            Stop(Sign.PLAY, "Continuer", 124.dp, tint = hue(1), note = 69) { show(Panel.NONE) }
            if (wide) again()
            Stop(Sign.GEAR, "Réglages", tint = hue(1), note = 62) { show(Panel.SETTINGS) }
        }
        // Debout, le de de la ville libre a sa place sur la ligne qui descend.
        if (!wide) Box(Modifier.fillMaxWidth().padding(top = 44.dp), Alignment.Center) { again() }
    }

    /** Reglages : une ligne verticale, un arret par reglage. Plein : actif ; creux : inactif. */
    // ================================================================ nouveautes
    /** Nouveautes a l'ecran. from : version d'avant, vide si on l'ignore, null pour tout l'historique ; full : le detail par version. */
    private class Bulletin(val from: String?, val all: List<NewsEdition>, val full: Boolean)
    /** Un arret de la fenetre : titre de rubrique ou de version, ou bien une nouveaute. */
    private class Halt(val head: String?, val sign: Sign?, val text: String?)
    private var news by mutableStateOf<Bulletin?>(null)
    private var heralded = false
    private suspend fun editions() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { News.read(assets.open("nouveautes.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList()) }
    /** Apres une mise a jour, une fois a l'accueil : ce qui a change depuis la version d'avant. */
    private suspend fun herald() {
        if (heralded || still || quiet) return
        val now = BuildConfig.VERSION_NAME
        val from = News.due(store.news, now, packageManager.getPackageInfo(packageName, 0).run { firstInstallTime == lastUpdateTime })
        val all = if (from == null) emptyList() else editions()
        if (from == null || News.digest(all, from, now).isEmpty()) { heralded = true; store.news = now; return }
        // La ville se pose d'abord ; partir jouer avant remet l'annonce au prochain accueil.
        while (!landed) kotlinx.coroutines.delay(50)
        kotlinx.coroutines.delay(1500)
        heralded = true; news = Bulletin(from, all, false); game.conductor.menu(Timbre.CORDE, 64f, .2f)
    }
    /** La version n'est vue qu'une fois la fenetre fermee : une coupure ne fait rien perdre. */
    private fun shut() { news = null; store.news = BuildConfig.VERSION_NAME }
    private fun face(type: String) = when (type) { "nouveau" -> Sign.SPROUT; "ameliore" -> Sign.BUILD; else -> Sign.CHECK }

    @Composable private fun Gazette() {
        val last = remember { arrayOfNulls<Bulletin>(1) }; news?.let { last[0] = it }
        val k by animateFloatAsState(if (news != null) 1f else 0f, if (still) snap() else if (news != null) spring(.72f, 320f) else tween(180), label = "")
        BackHandler(news != null) { shut() }
        val b = last[0] ?: return
        if (news == null && k <= .01f) return
        val now = BuildConfig.VERSION_NAME; val wide = broad(); val bg = field(1); val lane = 48.dp
        var full by remember(b) { mutableStateOf(b.full) }
        // Une ligne, ses stations : un grand arret par rubrique ou par version, un petit par nouveaute.
        val rows = remember(b, full) { if (full) News.span(b.all, b.from, now).flatMap { e -> listOf(Halt(e.version, null, null)) + e.lignes.sortedBy { l -> News.TYPES.indexOfFirst { it.first == l.type } }.map { Halt(null, face(it.type), it.texte) } }
            else News.digest(b.all, b.from, now).flatMap { (name, l) -> listOf(Halt(name, face(l[0].type), null)) + l.map { Halt(null, null, it.texte) } } }
        // Rien de plus a voir que le resume : pas de bouton.
        val more = remember(b) { News.span(b.all, b.from, now).sumOf { it.lignes.size } > News.digest(b.all, b.from, now).sumOf { it.second.size } }
        Box(Modifier.fillMaxSize().background(Dark.copy(alpha = .62f * k.coerceIn(0f, 1f))).pointerInput(Unit) { this.detectTapGestures { } }
            .padding(horizontal = 18.dp, vertical = if (wide) 14.dp else 44.dp), Alignment.Center) {
            Column(Modifier.graphicsLayer { translationY = (1f - k) * 90.dp.toPx(); alpha = k.coerceIn(0f, 1f) }.widthIn(max = if (wide) 620.dp else 440.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(bg)) {
                val since = if (b.from.isNullOrEmpty()) now else "${b.from} → $now"
                if (wide) Row(Modifier.fillMaxWidth().padding(start = 26.dp, end = 26.dp, top = 16.dp, bottom = 10.dp), Arrangement.SpaceBetween) {
                    Text("Nouveautés", Modifier.alignByBaseline(), fontSize = 32.sp, fontFamily = Heavy, color = Cream); Text(since, Modifier.alignByBaseline(), fontSize = 17.sp, color = Cream)
                } else Column(Modifier.padding(start = 26.dp, end = 26.dp, top = 24.dp, bottom = 12.dp)) {
                    Text("Nouveautés", fontSize = 34.sp, fontFamily = Heavy, color = Cream); Text(since, fontSize = 17.sp, color = Cream)
                }
                key(full) { androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f, false).padding(horizontal = 26.dp)) { items(rows.size) { i ->
                    val r = rows[i]
                    Row(Modifier.fillMaxWidth().drawBehind {
                        val x = lane.toPx() / 2; val u = 1.dp.toPx(); val y = if (r.head != null) size.height / 2 else 17 * u
                        drawLine(Cream, Offset(x, if (i == 0) y else -u), Offset(x, if (i == rows.lastIndex) y else size.height + u), 9 * u)
                        if (r.head == null) { drawCircle(bg, 8.5f * u, Offset(x, y)); drawCircle(Cream, 5f * u, Offset(x, y)) }
                    }, verticalAlignment = if (r.head != null) Alignment.CenterVertically else Alignment.Top) {
                        if (r.head != null) {
                            Box(Modifier.padding(vertical = 6.dp).size(lane), Alignment.Center) { Box(Modifier.size(if (r.sign != null) 44.dp else 30.dp).background(Cream, CircleShape), Alignment.Center) { if (r.sign != null) Icon(r.sign, 28.dp, bg) else Box(Modifier.size(16.dp).background(bg, CircleShape)) } }
                            Text(r.head, Modifier.padding(start = 14.dp), fontSize = 20.sp, fontFamily = Heavy, color = Cream)
                        } else {
                            Spacer(Modifier.width(lane + 14.dp))
                            Text(r.text ?: "", Modifier.weight(1f).padding(vertical = 6.dp), fontSize = 16.sp, lineHeight = 21.sp, color = Cream, style = LocalTextStyle.current.copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph))
                            if (r.sign != null) Icon(r.sign, 20.dp, Cream, Modifier.padding(start = 10.dp, top = 7.dp))
                        }
                    }
                } } }
                Row(Modifier.fillMaxWidth().padding(start = 26.dp, end = 26.dp, top = 12.dp, bottom = if (wide) 14.dp else 24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    if (!full && more) { Stop(Sign.STOPS, "Tout voir", 48.dp, bg, Cream, Cream, 60) { full = true }; Text("Tout voir", fontSize = 17.sp, color = Cream) }
                    Spacer(Modifier.weight(1f))
                    Stop(Sign.CLOSE, "Fermer", 60.dp, Cream, bg, note = 57) { shut() }
                }
            }
        }
    }

    @Composable private fun SettingsPanel() = Stage {
        var volume by remember { mutableFloatStateOf(store.volume) }
        var haptics by remember { mutableStateOf(store.haptics) }
        var penOnly by remember { mutableStateOf(store.penOnly) }
        val bg = hue(3)
        val wide = broad()
        val dot = if (wide) 46.dp else 56.dp
        @Composable fun Onoff(s: Sign, name: String, on: Boolean, note: Int, go: () -> Unit) = Stop(s, name, dot, if (on) Cream else bg, if (on) bg else Cream, Cream, note, on = on, go = go)
        Box(Modifier.widthIn(max = if (wide) 470.dp else 400.dp).fillMaxWidth().padding(horizontal = 28.dp)) {
            Canvas(Modifier.matchParentSize()) { val x = dot.toPx() / 2; drawLine(Cream, Offset(x, 28.dp.toPx()), Offset(x, size.height - 28.dp.toPx()), 12.dp.toPx()) }
            Column(verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 18.dp)) {
                val line = Modifier.fillMaxWidth()
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    Stop(Sign.CLOSE, "Fermer", dot, tint = bg, note = 57) { show(back) }
                    Text("Réglages", fontSize = 34.sp, fontFamily = Heavy, color = Cream)
                }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    listOf(Sign.AUTO to "Thème du téléphone", Sign.SUN to "Clair", Sign.MOON to "Sombre").forEachIndexed { i, (s, n) -> Onoff(s, n, look == i, 60 + 2 * i) { look = i; store.theme = i } }
                }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    Onoff(Sign.SOUND, "Son", volume > 0f, 65) { volume = if (volume > 0f) 0f else .8f; store.volume = volume; synth.volume = volume * 1.6f }
                    // Volume : dix traverses qu'on touche ou qu'on balaie.
                    Canvas(Modifier.weight(1f).height(dot).semantics { contentDescription = "Volume"; progressBarRangeInfo = ProgressBarRangeInfo(volume, 0f..1f, 9); setProgress { x -> volume = x.coerceIn(0f, 1f); store.volume = volume; synth.volume = volume * 1.6f; true } }.pointerInput(Unit) {
                        awaitEachGesture {
                            var p = awaitFirstDown()
                            while (true) {
                                volume = ((p.position.x / size.width) * 10).let { kotlin.math.ceil(it) / 10 }.coerceIn(0f, 1f); store.volume = volume; synth.volume = volume * 1.6f
                                p.consume()
                                p = awaitPointerEvent().changes.first()
                                if (!p.pressed) break
                            }
                            game.conductor.menu(Timbre.CORDE, 62f, .2f)
                        }
                    }) { for (i in 0 until 10) { val x = size.width * (i + .5f) / 10; val h = size.height * (.22f + .05f * i) / 2 * 1.5f; drawLine(Cream.copy(alpha = if (volume * 10 > i + .01f) 1f else .3f), Offset(x, size.height / 2 - h), Offset(x, size.height / 2 + h), 8.dp.toPx(), StrokeCap.Round) } }
                }
                @Composable fun buzz() { Onoff(Sign.BUZZ, "Vibrations", haptics, 67) { haptics = !haptics; store.haptics = haptics }; Text("Vibrations", fontSize = 19.sp, color = Cream) }
                @Composable fun pen() { Onoff(Sign.PEN, "S Pen seul", penOnly, 69) { penOnly = !penOnly; store.penOnly = penOnly }; Text("S Pen seul", fontSize = 19.sp, color = Cream, maxLines = 1) }
                // Telephone couche : les deux tiennent sur un rang.
                if (wide) Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { buzz(); Spacer(Modifier.width(2.dp)); pen() }
                else { Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { buzz() }; Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { pen() } }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { Onoff(Sign.EYE, "Teintes contrastées", apart, 71) { store.apart = !apart; paint(!apart); apart = !apart }; Text("Teintes contrastées", fontSize = 19.sp, color = Cream) }
                // La derniere ville jouee, derriere les icones du telephone.
                @Composable fun paper() { Stop(Sign.WALL, "Fond d'écran", dot, bg, Cream, Cream, 72) { if (!Wall.offer(this@MainActivity)) game.conductor.menu(Timbre.BOIS, 50f, .3f) }; Text("Fond d'écran", fontSize = 19.sp, color = Cream, maxLines = 1) }
                if (!wide) Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { paper() }
                val scope = rememberCoroutineScope()
                @Composable fun sprout() = Stop(Sign.SPROUT, "Nouveautés", dot, bg, Cream, Cream, 74) { scope.launch { news = Bulletin(null, editions(), true) } }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    UpdateButton(true, dot)
                    val u by updater.state.collectAsState()
                    Text((u as? Update.Failed)?.why ?: BuildConfig.VERSION_NAME, if (wide) Modifier.weight(1f, false) else Modifier, fontSize = 19.sp, color = Cream, maxLines = 2)
                    if (wide) { sprout(); paper() }
                }
                if (!wide) Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { sprout(); Text("Nouveautés", fontSize = 19.sp, color = Cream) }
            }
        }
    }

    private var peek by mutableStateOf(false); private var glance = 0
    private fun peek(on: Boolean) { peek = on; game.peek = on; game.hidden = !on && panel != Panel.NONE }
    /** Tenir l'oeil efface le menu : la ville apparait telle qu'on l'a laissee, avec ce qui coince. */
    @Composable private fun Gifts() = Box {
        Evening()
        DisposableEffect(Unit) { onDispose { if (peek) peek(false) } }
        val wide = broad()
        Box(Modifier.align(Alignment.TopEnd).padding(top = if (wide) 20.dp else 52.dp, end = 24.dp).size(56.dp).clip(CircleShape).background(Cream).semantics { contentDescription = "Voir la ville"; role = Role.Button; onClick { peek(!peek); true } }.pointerInput(Unit) {
            this.detectTapGestures(onPress = { haptic.play(android.view.HapticFeedbackConstants.CONFIRM); game.conductor.menu(Timbre.CORDE, 60f, .16f); peek(true); val me = ++glance; val t = System.nanoTime(); tryAwaitRelease(); if (System.nanoTime() - t < 400_000_000L) kotlinx.coroutines.delay(1500); if (me == glance && panel == Panel.GIFT) peek(false) }) }, Alignment.Center) { Icon(Sign.EYE, 30.dp, field(4)) }
    }
    @Composable private fun Evening() {
        val s = remember { game.sim } ?: return; remember { calm = false }
        // Telephone couche : tout tient en hauteur.
        val wide = broad()
        val big = if (wide) 100.dp else 136.dp
        // Aplat vert ; les choix sont deux grands arrets.
        Stage {
            // Face au record, soir contre soir.
            @Composable fun race() { rival?.takeIf { s.state.day > 0 }?.let { r -> val d = s.state.delivered - r.at(s.state.day); val c = if (d >= 0) hue(2) else Cream
                Row(Modifier.enter(entrance(synth.latency)), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(Sign.CROWN, if (wide) 24.dp else 28.dp, c)
                    Text(if (s.crowned) "Record battu" else if (d > 0) "$d d'avance" else if (d < 0) "${-d} de retard" else "À égalité", fontSize = (if (wide) 18 else 21).sp, fontFamily = Heavy, color = c) } } }
            if (wide) Row(verticalAlignment = Alignment.CenterVertically) { Huge("Jour ${s.state.day + 1}", 40); race() } else { Huge("Jour ${s.state.day + 1}", 54); race() }
            Spacer(Modifier.height(if (wide) 4.dp else 14.dp))
            // Le choix fait, le panneau garde ses cadeaux tant qu'il glisse.
            val gifts = remember(s.state.day) { s.state.gifts }; val held = remember(s.state.day) { gifts.map(s::spare) }; val new = remember(s.state.day) { s.state.novelty }; val water = s.manners?.kind?.takeIf { s.state.day == 1 }?.let { Triple(sign(it), it.title, it.boon) }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                val free = listOf(if (s.state.road) Triple(Sign.ROAD, "+${s.nightly}", 0) else Triple(Sign.TRAM, "+${s.nightly}", 0)) + listOfNotNull(s.state.twist?.bonus?.let { Triple(sign(it), "+1", 1) })
                for ((g, n, i) in free) Row(Modifier.enter(entrance(Conductor.GRID * i + synth.latency)), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(g, 36.dp, Cream); Text(n, fontSize = 24.sp, fontFamily = Heavy, color = Cream) }
            }
            if (new != null) {
                // Nouveau moyen de transport : la vedette de la soiree.
                Spacer(Modifier.height(if (wide) 8.dp else 22.dp))
                Row(Modifier.enter(entrance(Conductor.GRID * 2 + synth.latency), .2f).fillMaxWidth().background(Dark).padding(vertical = if (wide) 6.dp else 14.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Icon(sign(new), if (wide) 44.dp else 60.dp, hue(2)); Text(new.title, fontSize = (if (wide || new.title.length > 10) 32 else 42).sp, fontFamily = Heavy, color = hue(2))
                }
                new.boon?.let { Text(it, Modifier.enter(entrance(Conductor.GRID * 3 + synth.latency)).padding(horizontal = 28.dp).padding(top = if (wide) 4.dp else 10.dp), fontSize = (if (wide) 16 else 19).sp, fontFamily = Heavy, color = Cream, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
            // L'eau de la ville se reveille : ce qu'elle change, en une ligne.
            if (water != null) {
                Spacer(Modifier.height(if (wide) 8.dp else 22.dp))
                Row(Modifier.enter(entrance(Conductor.GRID * 2 + synth.latency), .2f).fillMaxWidth().background(Dark).padding(vertical = if (wide) 6.dp else 14.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Icon(water.first, if (wide) 44.dp else 60.dp, hue(2)); Text(water.second, fontSize = (if (wide || water.second.length > 10) 32 else 42).sp, fontFamily = Heavy, color = hue(2))
                }
                Text(water.third, Modifier.enter(entrance(Conductor.GRID * 3 + synth.latency)).padding(horizontal = 28.dp).padding(top = if (wide) 4.dp else 10.dp), fontSize = (if (wide) 16 else 19).sp, fontFamily = Heavy, color = Cream, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            Spacer(Modifier.height(if (wide) 8.dp else 30.dp))
            val spot = here.current
            val tints = remember(s.state.day) { gifts.map { g -> when (g) {
                Gift.LIGNE -> hue(s.state.lines.coerceAtMost(TRAMS - 1))
                Gift.METRO -> hue(TRAMS + s.state.metros.coerceIn(0, METROS - 1))
                Gift.CABLE -> hue(BULLET + 1 + s.state.cables.coerceIn(0, CABLES - 1))
                Gift.SHINKANSEN -> hue(BULLET); Gift.TAXI -> hue(TAXI); Gift.MONORAIL -> hue(MONO); Gift.DIRIGEABLE -> hue(BLIMP); Gift.MONTGOLFIERE -> hue(BALLOON); Gift.CERFVOLANT -> hue(KITE); Gift.TUKTUK -> hue(TUK)
                else -> Dark
                } } }
            Rail(Cream, Dark, big + 4.dp) {
                gifts.forEachIndexed { i, g ->
                    // La ligne qui descend vers la partie part de celle des cadeaux, a leur hauteur exacte.
                    Box(Modifier.onGloballyPositioned { c -> if (i == 0 && spot != null) spot.second()?.takeIf { it.isAttached }?.let { ports[Panel.GIFT to Sign.PLAY] = it.localPositionOf(c, Offset(c.size.width / 2f, c.size.height / 2f)) } }.enter(entrance(Conductor.GRID * (4 + 2 * i) + synth.latency), .3f)) {
                        Stop(sign(g), g.title, big, tint = tints[i], note = 0) { if (!peek && g in s.state.gifts) { store.met = store.met or (1 shl g.ordinal); s.choose(g); show(Panel.NONE); this@MainActivity.game.hail(g) } }
                    }
                }
            }
            // Un materiel jamais choisi dit ce qu'il fait.
            val fresh = remember(s.state.day) { gifts.filter { it.brief != null && store.met and (1 shl it.ordinal) == 0 }.map { it.ordinal } }
            // Les deux noms ont la meme taille : celle que permet le plus long.
            val names = gifts.map { g -> g.title + if (g == Gift.ROUTE) " +${Sim.ROADS}" else if (g == Gift.FEU) "x ×2" else if (g == Gift.WAGON && s.state.twist != Twist.AFFLUENCE) "s ×2" else "" }; val fit = ((if (wide) 146f else 165f) / (names.maxOfOrNull { it.length } ?: 1)).coerceIn(if (wide) 12f else 14f, 20f).div(androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)).sp
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) { names.forEachIndexed { i, name -> Column(Modifier.width(big).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, maxLines = 1, softWrap = false, fontSize = fit, fontFamily = Heavy, color = Cream, textAlign = TextAlign.Center)
                // Ce qui vient avec, puis ce qu'on a deja.
                val g = gifts[i]; if (s.along(g) > 0) Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(Sign.ROAD, 20.dp, Cream); Text("+${s.along(g)}", fontSize = 16.sp, fontFamily = Heavy, color = Cream) }
                val n = held[i]; if (n > 0) Text("$n en réserve", Modifier.padding(top = 2.dp), fontSize = 14.sp, color = Cream.copy(alpha = .8f), maxLines = 1, softWrap = false)
                if (g.ordinal in fresh) Text(g.brief!!, Modifier.padding(top = 4.dp), fontSize = 13.sp, lineHeight = 16.sp, color = Cream, textAlign = TextAlign.Center)
            } } }
        }
    }

    // ================================================================ defi du jour
    private var chosen: java.time.LocalDate? = null
    /** Le jour qu'il est : releve a chaque retour et a chaque ecran, pour qu'une nuit passee en memoire ne laisse pas le defi d'hier. */
    private var date by mutableStateOf(java.time.LocalDate.now())
    private fun dated() { val n = java.time.LocalDate.now(); if (n != date) { date = n; chosen = null } }
    /** Cinq semaines de defis. Le jour touche montre sa ville et sa regle ; un jour manque se rattrape. */
    @Composable private fun Challenge() {
        val today = date; remember(today) { store.tidy(today) }
        var day by remember(today) { mutableStateOf(chosen?.takeIf { it <= today } ?: today) }
        val d = remember(day) { Daily(day) }; val best = store.best(d); val wide = broad()
        val top = remember(day) { store.hasTop(d) }; val mine = remember(day) { store.has(d) }; val streak = remember(today) { store.streak(today) }
        val name = remember(day) { day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRENCH)).replaceFirstChar { it.uppercase() } }
        @Composable fun Facts() = Column(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(face(d.game), 30.dp, Dark); Text(name, fontSize = 19.sp, fontFamily = Heavy, color = Dark) }
            val town = city(d.city).name
            Text(town, Modifier.padding(horizontal = 24.dp), fontSize = ((if (town.length > 14) 36 else if (town.length > 10) 44 else 54) / androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)).sp, lineHeight = 60.sp, fontFamily = Heavy, color = Dark, maxLines = 1, softWrap = false)
            Row(Modifier.padding(top = 6.dp).background(Dark, RoundedCornerShape(topEnd = 40.dp, bottomEnd = 40.dp)).padding(start = 24.dp, end = 30.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(sign(d.twist.gift), 36.dp, hue(2)); Text(d.twist.title, fontSize = 26.sp, fontFamily = Heavy, color = hue(2)) }
            Text(d.twist.boon, Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp).heightIn(min = 46.dp), fontSize = 17.sp, lineHeight = 22.sp, color = Dark)
            Row(Modifier.padding(start = 22.dp, top = 6.dp).height(32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Medals(if (best < 0) 0 else d.stars(best), 26.dp, Dark.copy(alpha = .2f), Dark); if (best >= 0) Text("$best", fontSize = 24.sp, fontFamily = Heavy, color = Dark)
                // Ce que demande chaque etoile.
                Text(d.aims.joinToString(" · "), Modifier.padding(start = 4.dp), fontSize = 16.sp, color = Dark.copy(alpha = .75f), maxLines = 1, softWrap = false) }
        }
        Stage {
            if (wide) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Facts() }; Box(Modifier.weight(.8f).padding(end = 24.dp), Alignment.Center) { Weeks(today, day, 33.dp) { day = it; chosen = it } } }
            else { Facts(); Spacer(Modifier.height(22.dp)); Weeks(today, day, 46.dp) { day = it; chosen = it } }
            // La serie en cours, des qu'il y en a une.
            Text(if (streak > 1) "$streak jours de suite" else "", Modifier.height(if (wide) 22.dp else 30.dp).padding(top = if (wide) 0.dp else 6.dp), fontSize = 16.sp, fontFamily = Heavy, color = Dark)
            Rail(Dark, hue(0), if (wide) 100.dp else 132.dp) {
                val a = if (wide) 60.dp else 72.dp; val b = if (wide) 94.dp else 124.dp
                Stop(Sign.CLOSE, "Fermer", a, Dark, hue(2), note = 57) { show(Panel.HOME) }
                Stop(Sign.PLAY, if (mine) "Reprendre le défi" else "Jouer le défi", b, Dark, hue(2), note = 69) { chosen = day; play(store.load(d) ?: d.start().state) }
                if (mine) Twice(Sign.AGAIN, "Recommencer le défi", a, Dark, hue(2), note = 62) { chosen = day; store.load(d)?.let(store::keep); play(d.start().state) }
                else if (top) Stop(Sign.POSTER, "Revoir le défi", a, Dark, hue(2), note = 62) { store.top(d)?.let { poster(it, Panel.DAILY) } } else Spacer(Modifier.width(a))
            }
        }
    }
    /** Fait defiler l'accueil jusqu'a une ville. */
    private var glide: (Int) -> Unit = {}
    /** Ville a montrer en revenant a l'accueil ; -1 : celle de la derniere partie. */
    private var aim = -1
    /** Plan de ligne : chaque jeu est une ligne, chaque ville un arret, avec ses etoiles et son insigne. Toucher un arret y mene. */
    @Composable private fun Lines() {
        val wide = broad(); val total = remember { store.total() }
        val scope = rememberCoroutineScope()
        @Composable fun Count(g: Game, m: Modifier = Modifier) = Row(m, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Icon(Sign.STAR, 20.dp, hue(2)); Text("${CITIES.sumOf { stars(g, it.id, store.best(it.id, g)) }}", fontSize = 20.sp, fontFamily = Heavy, color = Cream)
            Spacer(Modifier.width(6.dp)); Box(Modifier.size(20.dp).background(hue(2), CircleShape), Alignment.Center) { Icon(Sign.CHECK, 15.dp, Dark) }; Text("${CITIES.count { store.badge(g, it.id) }}", fontSize = 20.sp, fontFamily = Heavy, color = Cream)
        }
        @Composable fun Track(g: Game, step: Dp, tail: Dp) = Box(Modifier.fillMaxWidth()) {
            val all = CITIES; val allowed = remember { store.opened(g) }; val open = remember { all.map { allowed && total >= it.unlock } }; val fresh = remember { all.map { store.fresh(g, it.id) } }; val at = remember { all.indexOfFirst { it.id == store.last(g) } }
            // La ligne serpente comme sur un plan : deux pans a 45 degres, et l'arret suit.
            fun lane(i: Int) = if (i in 7..12 && !wide) 1 else 0
            Canvas(Modifier.matchParentSize()) {
                val u = 1.dp.toPx(); val s = step.toPx()
                fun px(i: Int) = (34 + 22 * lane(i)) * u
                fun py(i: Int) = s * (i + .5f)
                fun way(a: Int, b: Int) = Path().apply { moveTo(px(a), py(a)); for (i in a + 1..b) { if (px(i) != px(i - 1)) { val m = (py(i - 1) + py(i)) / 2; val d = kotlin.math.abs(px(i) - px(i - 1)) / 2; lineTo(px(i - 1), m - d); lineTo(px(i), m + d) }; lineTo(px(i), py(i)) } }
                val last = open.lastIndexOf(true); val dim = Cream.copy(alpha = .3f).compositeOver(field(4))
                drawPath(way(0, all.lastIndex), dim, style = Stroke(9 * u, join = StrokeJoin.Round, cap = StrokeCap.Round))
                if (last > 0) drawPath(way(0, last), Cream, style = Stroke(9 * u, join = StrokeJoin.Round, cap = StrokeCap.Round))
                if (tail > 0.dp) drawLine(if (last == all.lastIndex) Cream else dim, Offset(px(all.lastIndex), py(all.lastIndex)), Offset(px(all.lastIndex), size.height + tail.toPx()), 9 * u)
                for (i in all.indices) { val o = Offset(px(i), py(i)); if (open[i]) { drawCircle(Dark, 9.5f * u, o); drawCircle(if (fresh[i]) hue(2) else Cream, 6f * u, o) } else drawLine(dim, o, o + Offset(12 * u, 0f), 5 * u) }
                if (at >= 0) { val o = Offset(px(at), py(at)); drawCircle(Cream, 13 * u, o); drawCircle(hue(0), 9.5f * u, o) }
            }
            Column { all.forEachIndexed { i, c ->
                Row(Modifier.fillMaxWidth().height(step).clickable { game.conductor.menu(Timbre.CORDE, 52f + i, .18f); haptic.play(android.view.HapticFeedbackConstants.CONFIRM); store.game = g; aim = i; show(Panel.HOME) }.semantics { contentDescription = c.name + if (open[i]) "" else ", fermée"; role = Role.Button }.padding(start = (56 + 22 * lane(i)).dp, end = 18.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    // Telephone couche, trois lignes de front : les etoiles passent sous le nom.
                    val n = stars(g, c.id, store.best(c.id, g))
                    Column(Modifier.weight(1f)) { val big = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f).let { minOf(it, 1.12f) / it }; Text(c.name, fontSize = ((if (wide) 16 else 17) * big).sp, lineHeight = (19 * big).sp, fontFamily = Heavy, color = Cream.copy(alpha = if (open[i]) 1f else .72f), maxLines = 1, softWrap = false)
                        if (wide && n > 0) Medals(n, 13.dp, Cream.copy(alpha = .25f)) }
                    if (open[i]) { if (!wide) Medals(n, 17.dp, Cream.copy(alpha = .25f)); val f = Feat.of(g, c.id); if (store.dared(g, c.id)) { val won = store.badge(g, c.id); Badge(f, 24.dp, if (won) hue(2) else Cream.copy(alpha = .25f), if (won) Dark else Cream, base = field(4)) } else Spacer(Modifier.width(24.dp)) }
                    else { Icon(Sign.LOCK, 15.dp, Cream.copy(alpha = .72f)); Text("${maxOf(c.unlock, if (allowed) 0 else g.need) - store.total()}", fontSize = 14.sp, color = Cream.copy(alpha = .6f)) } } } }
        }
        CompositionLocalProvider(LocalContentColor provides Cream) {
            if (wide) Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(92.dp).fillMaxHeight().padding(bottom = 20.dp), Alignment.BottomCenter) { Stop(Sign.CLOSE, "Fermer", 64.dp, Cream, field(4), note = 57) { show(Panel.HOME) } }
                Row(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 18.dp)) { for (g in Game.entries) Column(Modifier.weight(1f)) {
                    Row(Modifier.padding(start = 16.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Box(Modifier.size(38.dp).background(Cream, CircleShape), Alignment.Center) { Icon(face(g), 24.dp, field(4)) }; Count(g) }
                    Track(g, 40.dp, 0.dp) } }
            }
            else BoxWithConstraints(Modifier.fillMaxSize()) {
                val step = ((maxHeight - 214.dp) / CITIES.size).coerceIn(27.dp, 38.dp); val pages = rememberPagerState(store.game.ordinal) { Game.entries.size }
                Column(Modifier.fillMaxSize().padding(top = 46.dp)) {
                    Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        for (g in Game.entries) { val on = pages.targetPage == g.ordinal; Stop(face(g), listOf("Lignes de rails", "Lignes de routes")[g.ordinal], 52.dp, if (on) Cream else field(4), if (on) field(4) else Cream, Cream, 57 + 4 * g.ordinal, port = false) { scope.launch { pages.animateScrollToPage(g.ordinal) } } }
                        Spacer(Modifier.weight(1f)); Count(Game.entries[pages.targetPage]) }
                    HorizontalPager(pages, Modifier.fillMaxWidth().weight(1f)) { Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { Track(Game.entries[it], step, 60.dp) } }
                    Box(Modifier.padding(start = 6.dp, bottom = 26.dp)) { Stop(Sign.CLOSE, "Fermer", 56.dp, Cream, field(4), note = 57) { show(Panel.HOME) } }
                }
            }
        }
    }
    /** Un jour, une station : la forme dit les etoiles gagnees, rond pour aucune, triangle, carre, puis etoile. */
    @Composable private fun Weeks(today: java.time.LocalDate, day: java.time.LocalDate, cell: Dp, pick: (java.time.LocalDate) -> Unit) {
        val days = remember(today) { Daily.weeks(today) }
        val won = remember(days) { days.map { x -> val q = Daily(x); store.best(q).let { if (it < 0) -1 else q.stars(it) } } }
        val beat by if (still) remember { mutableFloatStateOf(0f) } else rememberInfiniteTransition(label = "").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "")
        val at by androidx.compose.animation.core.animateOffsetAsState(days.indexOf(day).let { Offset(it % 7f, (it / 7).toFloat()) }, spring(.7f, 500f), label = "")
        Box { Canvas(Modifier.size(cell * 7, cell * 5).pointerInput(days) { this.detectTapGestures { p -> val u = minOf(size.width / 7f, size.height / 5f); val i = (p.y / u).toInt().coerceIn(0, 4) * 7 + (p.x / u).toInt().coerceIn(0, 6); if (days[i] <= today) { game.conductor.menu(Timbre.CORDE, 60f + 2 * (i % 7), .16f); pick(days[i]) } } }) {
            val u = minOf(size.width / 7f, size.height / 5f); fun spot(i: Int) = Offset((i % 7 + .5f) * u, (i / 7 + .5f) * u)
            // Chaque semaine est une ligne ; seule la partie deja passee est tracee.
            for (r in 0..4) { val n = (0..6).count { days[r * 7 + it] <= today }; if (n > 1) drawLine(Dark, spot(r * 7), spot(r * 7 + n - 1), u * .11f); if (n < 7) drawLine(Dark.copy(alpha = .18f), spot(r * 7 + maxOf(0, n - 1)), spot(r * 7 + 6), u * .11f) }
            val o = Offset((at.x + .5f) * u, (at.y + .5f) * u)
            drawCircle(Dark, u * .46f, o); drawCircle(Cream, u * .385f, o)
            drawIntoCanvas { c -> for (i in days.indices) { val p = spot(i); val x = days[i]; val on = x == day
                if (x > today) { drawCircle(hue(2), u * .13f, p); drawCircle(Dark.copy(alpha = .3f), u * .09f, p); continue }
                val w = won[i]; val k = if (x == today && w < 0) 1f + .16f * beat else 1f
                if (w < 0) { drawCircle(Dark, u * .2f * k, p); drawCircle(if (on) Cream else hue(2), u * .115f * k, p) }
                else Picto.station(c.nativeCanvas, w, p.x, p.y, u * .27f, Dark.toArgb(), (if (on) Cream else hue(2)).toArgb())
            } }
        }
            // Lecteur d'ecran : un jour, une case, sans rien changer aux doigts.
            Column { for (r in 0..4) Row { for (k in 0..6) { val i = r * 7 + k; val x = days[i]; Box(Modifier.size(cell).then(if (x > today) Modifier else Modifier.semantics {
                contentDescription = "Défi du ${x.dayOfMonth}/${x.monthValue}, " + (if (won[i] < 0) "à jouer" else if (won[i] == 1) "1 étoile" else "${won[i]} étoiles") + if (x == day) ", choisi" else ""; role = Role.Button; onClick { pick(x); true } })) } } }
        }
    }

    /** Partie affichee, et le menu d'ou l'on vient. */
    private var shown: GameState? = null
    private var shownFrom = Panel.OVER
    private fun poster(g: GameState, from: Panel) { shown = g; shownFrom = from; show(Panel.POSTER) }
    /** La partie repousse sous les yeux, puis reste en affiche a partager. */
    @Composable private fun Affiche() {
        val end = shown ?: return; val scope = rememberCoroutineScope(); val night = dark
        val wide = broad()
        val foot = with(androidx.compose.ui.platform.LocalDensity.current) { (if (wide) 92.dp else 132.dp).toPx() }
        val room = rememberUpdatedState(foot); var busy by remember { mutableStateOf(false) }; var part by remember { mutableFloatStateOf(0f) }
        var drawn by remember { mutableStateOf(false) }
        val view = remember(end) { GameView(this, store, synth, demo = true).also { v -> v.dark = night
            val p = Poster(v, end) { room.value }; v.poster = p; v.start(p.replay.sim)
            p.onDay = { d, last -> p.chime(synth, d, last) } } }
        val c = view.sim!!.city
        Box(Modifier.fillMaxSize().background(Color(if (night) c.colors.groundNight else c.colors.groundDay))) {
            AndroidView({ view }, Modifier.fillMaxSize()) { it.dark = night }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 6.dp else 18.dp)) {
                Rail(Ink, hue(0), if (wide) 84.dp else 108.dp) {
                    val a = 56.dp; val b = if (wide) 72.dp else 80.dp
                    Stop(Sign.CLOSE, "Fermer", a, if (night) Paper else Cream, Ink, Ink, 57) { show(shownFrom) }
                    // Le film se tourne pendant que l'on regarde ; son bouton se remplit.
                    Box(contentAlignment = Alignment.Center) {
                        Stop(Sign.FILM, "Partager le film", b, hue(0), Cream, Ink, 64) { if (!busy) { busy = true; part = .001f; scope.launch {
                            val f = Poster.room(this@MainActivity, end, "mp4"); val ok = runCatching { Reel(this@MainActivity, store, end, night).shoot(f) { part = it } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; android.util.Log.e("Mini", "film", it) }.isSuccess
                            if (ok) startActivity(Poster.share(this@MainActivity, f, "video/mp4")) else { game.conductor.menu(Timbre.BOIS, 57f, .16f); say("Le film n'a pas pu être créé") }
                            part = 0f; busy = false } } }
                        if (part > 0f) Canvas(Modifier.size(b)) { val w = b.toPx() * .085f; drawArc(hue(2), -90f, 360f * part, false, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = androidx.compose.ui.graphics.drawscope.Stroke(w)) }
                    }
                    Box(contentAlignment = Alignment.Center) {
                    Stop(Sign.SHARE, "Partager l'affiche", b, hue(0), Cream, Ink, 69) { if (!busy) { busy = true; drawn = true
                        scope.launch {
                            val f = Poster.room(this@MainActivity, end, "png"); val ok = runCatching { val pic = Poster.image(this@MainActivity, store, synth, end, night); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { f.outputStream().use { check(pic.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) } } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; android.util.Log.e("Mini", "affiche", it) }.isSuccess
                            if (ok) startActivity(Poster.share(this@MainActivity, f, "image/png")) else { game.conductor.menu(Timbre.BOIS, 57f, .16f); say("L'affiche n'a pas pu être créée") }
                            busy = false; drawn = false } } }
                        // L'affiche se dessine : un anneau tourne autour du bouton.
                        if (drawn) { val turn by rememberInfiniteTransition(label = "").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "")
                            Canvas(Modifier.size(b)) { val w = b.toPx() * .085f; drawArc(hue(2), turn, 100f, false, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = androidx.compose.ui.graphics.drawscope.Stroke(w)) } }
                    }
                    Stop(Sign.AGAIN, "Revoir", a, if (night) Paper else Cream, Ink, Ink, 62) { view.poster?.again() }
                }
            }
        }
    }

    /** Ville annoncee a la fin de cette partie : elle le reste quand on revient de l'affiche. */
    private class Tally(val sim: Sim, val fresh: Game?, val expert: Boolean, val gate: City?)
    private var tally: Tally? = null
    @Composable private fun Over() {
        // La partie jugee, meme si la suivante a deja commence derriere le panneau qui sort.
        val s = remember { game.sim } ?: return
        // De retour de l'affiche, le bilan est deja dit : rien ne se recompte ni ne resonne.
        val told = remember { tally?.takeIf { it.sim === s } }; remember { calm = told != null }
        val wide = broad()
        Stage(Alignment.End) {
            // Le compte defile jusqu'au total.
            val n = remember { Animatable(if (told != null) s.state.delivered.toFloat() else 0f) }
            // Chaque etoile gagnee sonne en se posant ; la derniere pose l'accord.
            if (!s.state.free && told == null) LaunchedEffect(Unit) { val won = s.aims.count { s.state.delivered >= it }; for (i in 0 until won) { kotlinx.coroutines.delay((2 * Conductor.GRID * 1000).toLong()); game.conductor.star(i, i == won - 1); haptic.play(android.view.HapticFeedbackConstants.CONFIRM) } }
            LaunchedEffect(Unit) { n.animateTo(s.state.delivered.toFloat(), tween(1300, easing = FastOutSlowInEasing)) }
            @Composable fun count() = Text("${n.value.toInt()}", Modifier.semantics { contentDescription = "${s.state.delivered} voyageurs" }.padding(horizontal = 24.dp), maxLines = 1, softWrap = false, fontSize = (if (wide) 76 else 112).sp, lineHeight = (if (wide) 78 else 116).sp, fontFamily = Heavy, color = Cream)
            // Les etoiles gagnees tombent une a une pendant que le compte monte.
            @Composable fun medals() { if (!s.state.free) Row(Modifier.padding(horizontal = if (wide) 4.dp else 22.dp).padding(bottom = if (wide) 2.dp else 10.dp)) { s.aims.forEachIndexed { i, g ->
                val won = s.state.delivered >= g
                Column(Modifier.enter(entrance(Conductor.GRID * (2 + 2 * i) + synth.latency), if (won) 2.4f else .8f), horizontalAlignment = Alignment.CenterHorizontally) { Icon(Sign.STAR, if (wide) 44.dp else 62.dp, if (won) hue(2) else Dark.copy(alpha = .28f)); Text("$g", fontSize = 15.sp, color = Cream.copy(alpha = if (won) 1f else .6f)) } }
                if (s.state.hard) Box(Modifier.enter(entrance(1.25f), 2.4f).padding(start = 8.dp)) { Icon(Sign.FLAME, if (wide) 44.dp else 62.dp, Dark) }
                // L'insigne gagne pendant cette partie.
                if (s.state.feat) s.feat?.let { f -> Box(Modifier.enter(entrance(1.4f), 2.4f).padding(start = 10.dp, top = 3.dp)) { Badge(f, if (wide) 40.dp else 56.dp, hue(2), Dark) } } } }
            // Telephone couche : etoiles et compte sur une meme ligne, pour que les arrets du bas restent entiers.
            // Ce qui a manque, en une phrase : de quoi mieux faire a la suivante.
            val verdict = remember { s.verdict() }
            @Composable fun why(m: Modifier) { if (verdict != null) Row(m.enter(entrance(1.1f), .9f), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(if (verdict.line >= 0) Color(LINE_COLORS[verdict.line]) else Dark, CircleShape).then(if (verdict.line >= 0) Modifier.border(3.dp, Cream, CircleShape) else Modifier), Alignment.Center) { Icon(sign(verdict.gift), 28.dp, Cream) }
                // Qui a deborde, puis pourquoi : la carte n'est plus la pour le dire.
                val who = if (s.state.road) "Un bâtiment a débordé" else s.state.stations.firstOrNull { it.id == s.state.fatal }?.kind?.one?.replaceFirstChar(Char::uppercase)?.let { "$it a débordé" }
                Column(Modifier.weight(1f)) { if (who != null && !wide) Text(who, fontSize = 18.sp, fontFamily = Heavy, color = Cream); Text(verdict.text, fontSize = 18.sp, lineHeight = 23.sp, color = Cream) } } }
            if (wide) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { if (verdict != null) why(Modifier.weight(1f).padding(start = 28.dp, end = 12.dp)) else Spacer(Modifier.weight(1f)); medals(); count() }
            else { count(); medals(); why(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 16.dp)) }
            // Un jeu vient de s'ouvrir : il s'annonce.
            val fresh = remember { if (told != null) told.fresh else Game.entries.filter { it.need > 0 && store.total() >= it.need && store.seen < it.ordinal }.lastOrNull()?.also { store.seen = it.ordinal } }
            // Deuxieme etoile, la toute premiere fois : le mode expert s'annonce de meme.
            val expert = remember { if (told != null) told.expert else (fresh == null && !s.state.free && !s.state.hard && s.state.daily == 0 && !store.expertSeen && store.expert(s.state.game, s.state.city)).also { if (it) store.expertSeen = true } }
            @Composable fun band(g: Sign, t: String) = Row(Modifier.enter(entrance(1.5f), .2f).fillMaxWidth().padding(bottom = if (wide) 4.dp else 14.dp).background(Dark).padding(vertical = 10.dp), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Icon(g, 48.dp, hue(2)); Text(t, fontSize = 34.sp, fontFamily = Heavy, color = hue(2)) }
            // Ville que ces voyageurs viennent d'ouvrir : l'arret « Villes » y mene.
            val gate = remember { if (told != null) told.gate else if (fresh != null || expert) null else { val all = store.total(); CITIES.filter { it.unlock in store.told + 1..all }.maxByOrNull { it.unlock }.also { store.told = all } } }
            remember { if (told == null) tally = Tally(s, fresh, expert, gate) }
            // Sinon, ce qu'il manquait de peu : etoile, record ou ville suivante.
            val near = remember { if (s.state.free || fresh != null || expert || gate != null || s.crowned) null else { val d = s.state.delivered
                listOfNotNull(s.aims.firstOrNull { it > d }?.let { Triple(Sign.STAR, it - d, "avant l'étoile") }, s.rival?.total?.takeIf { it > d }?.let { Triple(Sign.CROWN, it - d, "avant le record") },
                    CITIES.filter { it.unlock > store.total() && s.state.daily == 0 && !s.state.hard }.minByOrNull { it.unlock }?.let { Triple(Sign.LOCK, it.unlock - store.total() + maxOf(0, store.best(s.state) - d), "pour ouvrir ${it.name}") }).filter { it.second <= maxOf(12, d / 4) }.minByOrNull { it.second } } }
            if (fresh != null) band(face(fresh), "Routes") else if (expert) band(Sign.FLAME, "Expert") else if (gate != null) band(Sign.STOPS, gate.name) else if (s.crowned) band(Sign.CROWN, "Record")
            else if (near != null) Row(Modifier.enter(entrance(1.5f)).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(near.first, 30.dp, hue(2)); Text("Encore ${near.second} ${near.third}", fontSize = 18.sp, fontFamily = Heavy, color = Cream) }
            // Rien d'autre a viser de pres : l'exploit de la ville, s'il reste a faire.
            else if (s.featOpen && !s.honored && !s.state.feat) s.feat?.let { f -> Row(Modifier.enter(entrance(1.5f)).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Badge(f, 34.dp, Cream, Dark); Text("À tenter ici : ${f.title.lowercase()} · ${s.featGoal}", fontSize = 18.sp, fontFamily = Heavy, color = Cream) } }
            // Une seule fois par partie : repartir du soir ou tout pouvait encore se corriger.
            val past = remember { store.past(s.state) }
            val keepable = !s.state.free && s.state.daily == 0; val spare = remember { !store.hasFree(s.state.city, s.state.game) }
            @Composable fun chance() { if (past != null) {
                Stop(Sign.PAST, "Reprendre au jour ${past + 1}", if (wide) 58.dp else if (s.state.delivered < s.aims[0]) 92.dp else 72.dp, Cream, hue(0), note = 67) { store.rewind(s.state, past)?.let(::play) }
                Column(Modifier.padding(start = 5.dp)) { Text("Reprendre au jour ${past + 1}", fontSize = (if (wide) 18 else 21).sp, fontFamily = Heavy, color = Cream); Text("Une seule fois par partie", fontSize = 15.sp, color = Cream.copy(alpha = .75f)) } } }
            if (!wide && past != null) Row(Modifier.enter(entrance(1.35f)).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { chance() }
            // Record et jour : deux petits blocs, qui ne se coupent jamais.
            @Composable fun tally() = listOf(Triple(Sign.CROWN, maxOf(0, store.best(s.state)), "Record"), Triple(Sign.DAY, s.state.day + 1, "Jour")).forEach { (g, v, t) ->
                Row(Modifier.padding(start = 9.dp).clearAndSetSemantics { contentDescription = "$t $v" }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Icon(g, 30.dp, Cream); Text("$v", maxLines = 1, softWrap = false, fontSize = 26.sp, fontFamily = Heavy, color = Cream) } }
            Row(Modifier.enter(entrance(1.2f)).fillMaxWidth().padding(horizontal = 28.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Stop(Sign.POSTER, "Revoir la partie", if (wide) 58.dp else 72.dp, Dark, Cream, note = 64) { poster(s.state, Panel.OVER) }
                // La ville continue au calme ; si une partie libre y attend deja, il faut confirmer.
                if (keepable && !spare) Twice(Sign.FREE, "Continuer cette ville en mode libre", if (wide) 58.dp else 72.dp, Dark, Cream, note = 60, lost = "remplacer ta ville libre de ${city(s.state.city).name}") { store.freed(s.state)?.let(::play) }
                else if (keepable) Stop(Sign.FREE, "Continuer cette ville en mode libre", if (wide) 58.dp else 72.dp, Dark, Cream, note = 60) { store.freed(s.state)?.let(::play) }
                if (wide) chance()
                Spacer(Modifier.weight(1f))
                if (wide) tally() else Column(horizontalAlignment = Alignment.End) { tally() }
            }
            Spacer(Modifier.height(if (wide) 8.dp else 36.dp))
            Rail(Cream, Dark, 128.dp) {
                if (s.state.daily > 0) {
                    Stop(Sign.DAILY, "Défis", tint = hue(0), note = 57) { show(Panel.DAILY) }
                    Stop(Sign.AGAIN, "Rejouer le défi", 124.dp, tint = hue(0), note = 69) { play(Daily.of(s.state.daily).start().state) }
                    Stop(Sign.HOME, "Villes", tint = hue(0), note = 62) { if (fresh != null) store.game = fresh; gate?.let { aim = CITIES.indexOf(it) }; show(Panel.HOME) }
                    return@Rail
                }
                Stop(Sign.HOME, "Villes", tint = hue(0), note = 57) { if (fresh != null) store.game = fresh; gate?.let { aim = CITIES.indexOf(it) }; show(Panel.HOME) }
                Stop(Sign.DICE, "Nouvelle carte", 124.dp, tint = hue(0), note = 69) { play(Sim.of(s.state.game, s.state.city, System.nanoTime() % 1_000_000_007L, hard = s.state.hard).state) }
                Stop(Sign.AGAIN, "Même carte", tint = hue(0), note = 62) { play(Sim.of(s.state.game, s.state.city, s.state.layout, s.state.layout, hard = s.state.hard).state) }
            }
        }
    }
}
