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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
/** Papier : jamais de blanc pur. */
private val Cream = Color(0xFFF8F4EA)
private val Dark = Color(0xFF2B2B30)
private val Ink get() = if (dark) Color(0xFFF8F4EA) else Color(0xFF2B2B30)
private val Paper get() = if (dark) Color(0xFF23262D) else Color(0xFFF3EFE5)
private val Accent get() = if (dark) Color(0xFF7BA6B6) else Color(0xFF2F5D8A)
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun lexend(w: Int) = FontFamily(Font(R.font.lexend, FontWeight(w), variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w))))
private val Lexend = lexend(600)
private val Heavy = lexend(850)
/** Couleurs des menus : celles des lignes, en aplat. */
private fun hue(i: Int) = Color(LINE_COLORS[i])

private enum class Panel { NONE, HOME, PAUSE, SETTINGS, GIFT, ENDING, OVER }

class MainActivity : ComponentActivity() {
    private val store by lazy { Store(applicationContext) }
    private val synth = Synth()
    private val sound = Sound(synth)
    private val updater by lazy { Updater(applicationContext) }
    internal lateinit var game: GameView
    private var panel by mutableStateOf(Panel.HOME)
    private var back = Panel.HOME
    private var look by mutableIntStateOf(0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 120 images par seconde quand l'ecran le permet.
        display?.supportedModes?.maxByOrNull { it.refreshRate }?.let { m -> window.attributes = window.attributes.apply { preferredRefreshRate = m.refreshRate } }
        synth.volume = store.volume * 1.6f
        look = store.theme
        game = GameView(this, store, synth)
        game.covered = true
        game.onMenu = { show(Panel.PAUSE) }
        game.onPhase = {
            when (it) {
                Phase.CHOICE -> show(Panel.GIFT)
                Phase.OVER -> { store.record(game.sim!!.state); store.save(game.sim!!.state)
                    // La camera s'arrete d'abord sur la station qui a deborde.
                    show(Panel.ENDING)
                    game.postDelayed({ if (panel == Panel.ENDING) show(Panel.OVER) }, 2600)
                }
                Phase.PLAY -> Unit
            }
        }
        setContent {
            // Lu ici, et pas seulement dans l'effet : un changement de reglage doit redessiner l'ecran tout de suite.
            val night = if (look == 0) isSystemInDarkTheme() else look == 2
            if (dark != night) dark = night
            SideEffect { game.dark = night }
            MaterialTheme(colorScheme = if (night) darkColorScheme(primary = Accent, surface = Paper, background = Paper, onSurface = Ink, onBackground = Ink)
                else lightColorScheme(primary = Accent, surface = Paper, background = Paper, onSurface = Ink, onBackground = Ink)) {
                ProvideTextStyle(TextStyle(fontFamily = Lexend, color = Ink, fontSize = 15.sp)) {
                    Box(Modifier.fillMaxSize().background(Paper)) {
                        AndroidView({ game }, Modifier.fillMaxSize())
                        Atlas(panel) {
                            when (it) {
                                Panel.HOME -> Home()
                                Panel.PAUSE -> Pause()
                                Panel.SETTINGS -> SettingsPanel()
                                Panel.GIFT -> Gifts()
                                Panel.OVER -> Over()
                                Panel.NONE, Panel.ENDING -> Unit
                            }
                        }
                        BackHandler(panel != Panel.HOME) {
                            when (panel) {
                                Panel.NONE -> show(Panel.PAUSE)
                                Panel.PAUSE -> show(Panel.NONE)
                                Panel.SETTINGS -> show(back)
                                Panel.OVER -> show(Panel.HOME)
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
        updater.check(false)
    }

    private fun show(p: Panel) {
        if (p == Panel.SETTINGS) back = panel
        panel = p
        game.covered = p != Panel.NONE
    }

    private fun play(state: GameState) {
        game.start(Sim(state))
        show(if (state.phase == Phase.CHOICE) Panel.GIFT else Panel.NONE)
    }

    override fun onResume() { super.onResume(); sound.start(); immersive() }
    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); if (f) immersive() }
    override fun onPause() {
        super.onPause()
        sound.stop()
        save()
        if (panel == Panel.NONE) show(Panel.PAUSE)
    }
    private fun save() { game.sim?.state?.takeIf { it.phase != Phase.OVER }?.let { store.save(it); store.record(it) } }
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
    private fun paint(p: Panel) = when (p) { Panel.PAUSE -> hue(1); Panel.SETTINGS -> hue(3); Panel.GIFT -> hue(4); Panel.OVER -> hue(0); else -> Color.Transparent }
    /** Ordre du plan, de haut en bas : reglages, villes, pause et bilans, partie. */
    private fun floor(p: Panel) = when (p) { Panel.SETTINGS -> 0; Panel.HOME -> 1; Panel.PAUSE, Panel.GIFT, Panel.OVER -> 2; else -> 3 }
    /** Arret de depart et arret d'arrivee, du haut vers le bas. */
    private fun link(up: Panel, low: Panel): Pair<Sign?, Sign?> = when {
        up == Panel.SETTINGS -> Sign.CLOSE to Sign.GEAR
        up == Panel.HOME && floor(low) == 2 -> Sign.PLAY to Sign.HOME
        else -> null to null
    }

    @Composable private fun Atlas(panel: Panel, content: @Composable (Panel) -> Unit) {
        val last = remember { arrayOf(Trip(panel, panel)) }
        if (last[0].to != panel) last[0] = Trip(last[0].to, panel)
        val trip = last[0]
        val k = remember(trip) { Animatable(if (trip.from == trip.to || floor(trip.from) == floor(trip.to)) 1f else 0f) }
        var done by remember(trip) { mutableStateOf(k.value == 1f) }
        LaunchedEffect(trip) { if (!done) { k.animateTo(1f, tween(if (still) 1 else 760, easing = CubicBezierEasing(.55f, 0f, .15f, 1f))); done = true } }
        val down = floor(trip.to) > floor(trip.from)
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
            val h = constraints.maxHeight.toFloat(); val w = constraints.maxWidth.toFloat()
            for (p in listOf(trip.from, trip.to).distinct()) if (floor(p) < 3 && (p == trip.to || !done)) key(p) {
                val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                fun shift() = if (p == trip.to) (1f - k.value) * (if (down) h else -h) else -k.value * (if (down) h else -h)
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = shift() }.background(paint(p)).anchor { at[0] = it }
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
                            floor(low) == 3 && up != Panel.HOME -> (ports[up to if (up == Panel.OVER) Sign.DICE else Sign.PLAY] ?: Offset(w / 2, h * .66f)).let { listOf(V2(w / 2, it.y), V2(w / 2, h * 1.02f)) }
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
    @Composable private fun Icon(s: Sign, size: Dp = 26.dp, color: Color = Ink) = Canvas(Modifier.size(size)) { drawIntoCanvas { Picto.draw(it.nativeCanvas, s, this.size.width / 2, this.size.height / 2, this.size.width, color.toArgb()) } }

    /** Arret : le bouton de tous les menus. Un disque franc sur sa ligne, qui s'enfonce et sonne. */
    @Composable private fun Stop(s: Sign, name: String, size: Dp = 72.dp, fill: Color = Cream, tint: Color = Dark, ring: Color? = null, note: Int = 62, port: Boolean = true, go: () -> Unit) {
        val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val down by touch.collectIsPressedAsState()
        val k by animateFloatAsState(if (down) .84f else 1f, spring(.4f, 700f), label = "")
        val spot = here.current
        Box(Modifier.size(size).onGloballyPositioned { c -> if (port && spot != null) spot.second()?.takeIf { it.isAttached }?.let { ports[spot.first to s] = it.localPositionOf(c, Offset(c.size.width / 2f, c.size.height / 2f)) } }
            .graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(ring ?: fill).padding(if (ring != null) size * .085f else 0.dp).clip(CircleShape).background(fill)
            .clickable(touch, null) { synth.play(Timbre.CORDE, note.toFloat(), .2f); go() }.semantics { contentDescription = name; role = Role.Button }, Alignment.Center) { Icon(s, size * .46f, tint) }
    }

    /** Ligne pleine largeur sur laquelle sont poses les arrets ; une rame y passe. */
    @Composable private fun Rail(color: Color, train: Color, height: Dp, content: @Composable RowScope.() -> Unit) = Box(Modifier.fillMaxWidth().height(height), Alignment.Center) {
        val run by if (still) remember { mutableFloatStateOf(-1f) } else rememberInfiniteTransition(label = "").animateFloat(-.3f, 1.9f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "")
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height / 2; val u = 1.dp.toPx()
            drawLine(color, Offset(0f, y), Offset(size.width, y), 12 * u)
            // La motrice a un nez rond.
            drawRoundRect(train, Offset(run * size.width + 12 * u, y - 11 * u), androidx.compose.ui.geometry.Size(43 * u, 22 * u), androidx.compose.ui.geometry.CornerRadius(11 * u))
            for (i in 0..2) drawRoundRect(train, Offset(run * size.width - i * 45 * u, y - 11 * u), androidx.compose.ui.geometry.Size(41 * u, 22 * u), androidx.compose.ui.geometry.CornerRadius(6 * u))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }

    /** Entree a ressort, apres un delai cale sur la musique. */
    @Composable private fun entrance(delay: Float = 0f): Float {
        val a = remember { Animatable(0f) }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay((delay * 1000).toLong()); a.animateTo(1f, spring(.55f, 380f)) }
        return a.value
    }
    private fun Modifier.enter(a: Float, from: Float = .6f) = graphicsLayer { val k = from + (1f - from) * a; scaleX = k; scaleY = k; alpha = a.coerceIn(0f, 1f) }

    /** Contenu d'un menu ; l'aplat de couleur et la ligne qui y mene viennent du plan. */
    @Composable private fun Stage(side: Alignment.Horizontal = Alignment.CenterHorizontally, content: @Composable ColumnScope.() -> Unit) =
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides Cream) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp), horizontalAlignment = side, content = content)
            }
        }
    @Composable private fun Huge(t: String, size: Int = 54, color: Color = Cream) = Text(t, Modifier.padding(horizontal = 20.dp), fontSize = size.sp, lineHeight = (size * 1.08f).sp, fontFamily = Heavy, color = color, textAlign = TextAlign.Center)

    // ================================================================ accueil
    /** Petit reseau qui vit tout seul derriere le nom de la ville. */
    private fun postcard(id: String, seed: Long): Sim = Sim(id, seed).also { s ->
        s.state.bridges = 99; s.state.lines = 3; s.state.trams = 5; s.state.wagons = 3
        s.state.time = Sim.DAY * 2.2f; s.state.day = 2
        var n = 0
        while (s.state.stations.size < 10 && n++ < 60) { s.state.nextStation = 0f; s.step(.02f) }
        val left = s.state.stations.toMutableList()
        fun tour(count: Int) {
            val a = left.minByOrNull { it.x + it.y } ?: return
            left -= a
            var l: Line? = null; var end = a
            repeat(count) { val b = left.minByOrNull { it.pos.dist(end.pos) } ?: return@repeat; left -= b; if (l == null) l = s.open(end.id, b.id) else s.extend(l!!, true, b.id); end = b }
            l?.let { s.addTram(it.id) }
            left += end
        }
        tour(4); tour(3); tour(3)
        s.state.fleet.firstOrNull()?.let { s.addWagon(it); s.addWagon(it) }
    }
    /** La meme vitrine pour les routes : trois couleurs, leurs maisons, une autoroute. */
    private fun suburb(id: String, seed: Long): Sim = Sim(id, seed, road = true).also { s ->
        s.state.run { bridges = 99; tunnels = 99; roadStock = 900; highwayStock = 1; time = Sim.DAY * 2.2f; day = 4 }
        var n = 0
        while ((s.state.houses.size < 12 || s.state.shops.size < 3) && n++ < 60) { s.state.nextHouse = 0f; s.step(.02f) }
        for (h in s.state.houses) s.state.shops.filter { it.color == h.color }.minByOrNull { it.pos.dist(h.pos) }?.let { s.link(h.cell, it.cell) }
        s.state.houses.maxByOrNull { h -> s.state.shops.filter { it.color == h.color }.minOfOrNull { it.pos.dist(h.pos) } ?: 0f }?.let { h -> s.state.shops.firstOrNull { it.color == h.color }?.let { s.addHighway(h.cell, it.cell) } }
    }

    /** Hauteur de la ligne dans chaque ville, en part d'ecran : elle monte et descend d'une ville a l'autre. */
    private fun level(i: Int, upright: Boolean) = if (upright) floatArrayOf(.80f, .735f, .825f, .75f, .81f, .73f)[i.mod(6)] else floatArrayOf(.72f, .62f, .74f, .64f, .73f, .60f)[i.mod(6)]

    @Composable private fun Home() {
        val scope = rememberCoroutineScope()
        val saved = remember { listOf(false, true).associateWith { store.load(it) } }
        val upright = LocalConfiguration.current.run { screenHeightDp > screenWidthDp }
        // Chaque retour a l'accueil retire les cartes au sort : celle qu'on voit est celle qu'on joue.
        val draw = remember { System.nanoTime() % 1_000_000_007L }
        val total = remember { store.total() }
        val pager = rememberPagerState(CITIES.indexOfFirst { it.id == (saved[store.road]?.city) }.coerceAtLeast(0)) { CITIES.size }
        // 0 : les rails, en haut ; 1 : les routes, en bas.
        val mode = remember { Animatable(if (store.road) 1f else 0f) }
        fun go(road: Boolean) { store.road = road; scope.launch { mode.animateTo(if (road) 1f else 0f, spring(.85f, 170f)) } }
        val wire = wire.current
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            var from = 0f
            detectVerticalDragGestures(onDragStart = { from = mode.value }, onDragCancel = { go(mode.value > .5f) },
                onDragEnd = { go(if (mode.value - from > .12f) true else if (from - mode.value > .12f) false else from > .5f) }) { c, d -> c.consume(); scope.launch { mode.snapTo((mode.value - d / size.height).coerceIn(0f, 1f)) } }
        }) {
            val high = maxHeight
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0) { i ->
                Box(Modifier.fillMaxSize().clipToBounds()) {
                    for (road in listOf(false, true)) {
                        val near by remember { derivedStateOf { if (road) mode.value > .001f else mode.value < .999f } }
                        if (near) Box(Modifier.fillMaxSize().graphicsLayer { translationY = ((if (road) 1f else 0f) - mode.value) * size.height }) {
                            City(i, road, draw, upright, high, total, saved[road], pager.currentPage == i && store.road == road, { (pager.currentPage - i) + pager.currentPageOffsetFraction }, if (pager.currentPage == i && (mode.targetValue > .5f) == road) wire else { {} }) { go(!road) }
                        }
                    }
                }
            }
            Text(if (upright) "Mini\nTransport" else "Mini Transport", Modifier.graphicsLayer { translationY = -mode.value * size.height * 3; alpha = 1f - mode.value }.padding(start = 24.dp, top = if (upright) 48.dp else 18.dp), fontSize = 30.sp, lineHeight = 31.sp, fontFamily = Heavy, color = Ink)
            Row(Modifier.fillMaxWidth().padding(end = 20.dp, top = if (upright) 48.dp else 18.dp), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
                UpdateButton()
                Stop(Sign.GEAR, "Réglages", 56.dp, Ink, Paper, note = 57) { show(Panel.SETTINGS) }
            }
        }
    }

    /** Une ville : sa carte vivante, son nom, et la ligne qui traverse tout le plan avec ses arrets. */
    @Composable private fun City(i: Int, road: Boolean, seed: Long, upright: Boolean, high: Dp, total: Int, saved: GameState?, live: Boolean, drift: () -> Float, wire: DrawScope.() -> Unit, flip: () -> Unit) {
        val c = CITIES[i]
        val open = total >= c.unlock
        val best = store.best(c.id, road)
        val mine = saved?.takeIf { it.city == c.id }
        val col = hue((i + if (road) 3 else 0) % TRAMS)
        val y = high * level(i, upright)
        val big = if (upright) 120.dp else 92.dp; val small = if (upright) 72.dp else 62.dp; val swap = if (upright) 58.dp else 46.dp
        // La vitrine se construit hors du fil d'affichage, puis apparait : le glissement d'une ville a l'autre reste fluide.
        val sim by produceState<Sim?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { if (road) suburb(c.id, seed) else postcard(c.id, seed) } }
        val seen by animateFloatAsState(if (sim == null) 0f else if (open) 1f else .25f, tween(if (still) 0 else 320), label = "")
        val night = dark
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
            // Correspondance entre les deux jeux, du bas des rails au haut des routes.
            val x = w / 2
            if (!road) line(listOf(V2(x, m), V2(x, size.height)), Ink, 12f)
            else line(listOf(V2(x, -2f), V2(x, (if (upright) 76.dp else 46.dp).toPx())), Ink, 12f)
            if (road) {
                val edge = if (night) Color(0xFF14161A) else Color(0xFF9A968F)
                line(way.pts, edge, 34f); line(way.pts, if (night) Color(0xFF565B66) else Color.White, 29f)
                line(way.pts, edge, 2.4f, androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(11 * u, 11 * u)))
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
            Text(c.name, fontSize = (if (!upright) 44 else if (c.name.length > 10) 46 else 52).sp, lineHeight = (if (upright) 56 else 46).sp, fontFamily = Heavy, color = Ink, maxLines = 1, softWrap = false)
            Row(Modifier.height(28.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                if (!open || best > 0) { Icon(if (open) Sign.STAR else Sign.LOCK, 22.dp, Ink); Text("${if (open) best else c.unlock - total}", fontSize = 22.sp, fontFamily = Heavy) }
            }
        }
        val plain = if (night) Paper else Cream
        Row(Modifier.fillMaxWidth().offset(y = y - big / 2).height(big), Arrangement.spacedBy(if (upright) 22.dp else 30.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (!open) Stop(Sign.LOCK, "Ville fermée", big * .8f, plain, Ink, Ink, 50, port = false) {}
            else {
                // Partie libre : tout le materiel, sans fin. Elle reprend la ou on l'a laissee.
                Stop(Sign.FREE, "Mode libre", small, plain, Ink, Ink, 58) { play(store.loadFree(c.id, road) ?: Sim(c.id, seed, free = true, road = road).state) }
                Stop(Sign.PLAY, if (mine != null) "Reprendre" else "Jouer", big, col, Cream, Ink, port = live) { play(mine ?: Sim(c.id, seed, road = road).state) }
                if (mine != null) Stop(Sign.DICE, "Nouvelle partie", small, plain, Ink, Ink, 65) { play(Sim(c.id, seed, road = road).state) } else Spacer(Modifier.width(small))
            }
        }
        Box(Modifier.fillMaxSize().padding(top = if (upright) 47.dp else 20.dp, bottom = if (upright) 14.dp else 6.dp), if (road) Alignment.TopCenter else Alignment.BottomCenter) {
            Stop(if (road) Sign.TRAM else Sign.CAR, if (road) "Vers les rails" else "Vers les routes", swap, Ink, Paper, note = if (road) 69 else 57, go = flip)
        }
    }

    /** Fleche s'il y a une nouvelle version, puis cercle qui se remplit. Rien sinon. */
    @Composable private fun UpdateButton(always: Boolean = false) {
        val (a, b) = if (always) Cream to hue(3) else hue(0) to Cream
        when (val u = updater.state.collectAsState().value) {
            is Update.Available -> Stop(Sign.UPDATE, "Installer la version ${u.m.version}", 56.dp, a, b) { save(); updater.install() }
            is Update.Downloading -> CircularProgressIndicator({ u.part }, Modifier.size(56.dp), color = a, strokeWidth = 7.dp, trackColor = a.copy(alpha = .3f))
            Update.Installing -> CircularProgressIndicator(Modifier.size(56.dp), color = a, strokeWidth = 7.dp)
            Update.Checking -> if (always) CircularProgressIndicator(Modifier.size(56.dp), color = a, strokeWidth = 7.dp)
            Update.UpToDate -> if (always) Stop(Sign.CHECK, "À jour, vérifier encore", 56.dp, a, b) { updater.check(true) }
            else -> if (always) Stop(Sign.AGAIN, "Chercher une mise à jour", 56.dp, a, b) { updater.check(true) }
        }
    }

    // ================================================================ panneaux
    @Composable private fun Pause() = Stage(Alignment.Start) {
        Huge(game.sim?.city?.name ?: "")
        Spacer(Modifier.height(36.dp))
        Rail(Cream, Dark, 128.dp) {
            Stop(Sign.HOME, "Villes", tint = hue(1), note = 57) { save(); show(Panel.HOME) }
            Stop(Sign.PLAY, "Continuer", 124.dp, tint = hue(1), note = 69) { show(Panel.NONE) }
            Stop(Sign.GEAR, "Réglages", tint = hue(1), note = 62) { show(Panel.SETTINGS) }
        }
    }

    /** Reglages : une ligne verticale, un arret par reglage. Plein : actif ; creux : inactif. */
    @Composable private fun SettingsPanel() = Stage {
        var volume by remember { mutableFloatStateOf(store.volume) }
        var haptics by remember { mutableStateOf(store.haptics) }
        var penOnly by remember { mutableStateOf(store.penOnly) }
        val bg = hue(3)
        val wide = LocalConfiguration.current.run { screenWidthDp > screenHeightDp }
        val dot = if (wide) 46.dp else 56.dp
        @Composable fun Onoff(s: Sign, name: String, on: Boolean, note: Int, go: () -> Unit) = Stop(s, name, dot, if (on) Cream else bg, if (on) bg else Cream, Cream, note, go = go)
        Box(Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(horizontal = 28.dp)) {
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
                    Canvas(Modifier.weight(1f).height(dot).semantics { contentDescription = "Volume" }.pointerInput(Unit) {
                        awaitEachGesture {
                            var p = awaitFirstDown()
                            while (true) {
                                volume = ((p.position.x / size.width) * 10).let { kotlin.math.ceil(it) / 10 }.coerceIn(0f, 1f); store.volume = volume; synth.volume = volume * 1.6f
                                p.consume()
                                p = awaitPointerEvent().changes.first()
                                if (!p.pressed) break
                            }
                            synth.play(Timbre.CORDE, 62f, .2f)
                        }
                    }) { for (i in 0 until 10) { val x = size.width * (i + .5f) / 10; val h = size.height * (.22f + .05f * i) / 2 * 1.5f; drawLine(Cream.copy(alpha = if (volume * 10 > i + .01f) 1f else .3f), Offset(x, size.height / 2 - h), Offset(x, size.height / 2 + h), 8.dp.toPx(), StrokeCap.Round) } }
                }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { Onoff(Sign.BUZZ, "Vibrations", haptics, 67) { haptics = !haptics; store.haptics = haptics }; Text("Vibrations", fontSize = 19.sp, color = Cream) }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { Onoff(Sign.PEN, "S Pen seul", penOnly, 69) { penOnly = !penOnly; store.penOnly = penOnly }; Text("S Pen seul", fontSize = 19.sp, color = Cream) }
                Row(line, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    UpdateButton(true)
                    val u by updater.state.collectAsState()
                    Text((u as? Update.Failed)?.why ?: BuildConfig.VERSION_NAME, fontSize = 19.sp, color = Cream)
                }
            }
        }
    }

    @Composable private fun Gifts() {
        val s = game.sim ?: return
        // Telephone couche : tout tient en hauteur.
        val wide = LocalConfiguration.current.run { screenWidthDp > screenHeightDp }
        val big = if (wide) 100.dp else 136.dp
        // Aplat vert ; les choix sont deux grands arrets.
        Stage {
            Huge("Jour ${s.state.day + 1}", if (wide) 40 else 54)
            Spacer(Modifier.height(if (wide) 4.dp else 14.dp))
            val new = s.state.novelty
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                val free = listOf(if (s.state.road) Triple(Sign.ROAD, "+${Sim.ROADS_DAILY}", 0) else Triple(Sign.TRAM, "+1", 0))
                for ((g, n, i) in free) Row(Modifier.enter(entrance(Conductor.GRID * i + synth.latency)), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(g, 36.dp, Cream); Text(n, fontSize = 24.sp, fontFamily = Heavy, color = Cream) }
            }
            if (new != null) {
                // Nouveau moyen de transport : la vedette de la soiree.
                Spacer(Modifier.height(if (wide) 8.dp else 22.dp))
                Row(Modifier.enter(entrance(Conductor.GRID * 2 + synth.latency), .2f).fillMaxWidth().background(Dark).padding(vertical = if (wide) 6.dp else 14.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Icon(sign(new), if (wide) 44.dp else 60.dp, hue(2)); Text(new.title, fontSize = (if (wide || new.title.length > 10) 32 else 42).sp, fontFamily = Heavy, color = hue(2))
                }
            }
            Spacer(Modifier.height(if (wide) 10.dp else 30.dp))
            Rail(Cream, Dark, big + 4.dp) {
                s.state.gifts.forEachIndexed { i, g ->
                    Box(Modifier.enter(entrance(Conductor.GRID * (3 + 2 * i) + synth.latency), .3f)) {
                        Stop(sign(g), g.title, big, tint = when (g) {
                            Gift.LIGNE -> hue(s.state.lines.coerceAtMost(TRAMS - 1))
                            Gift.METRO -> hue(TRAMS + s.state.metros.coerceIn(0, METROS - 1))
                            Gift.CABLE -> hue(BULLET + 1 + s.state.cables.coerceIn(0, CABLES - 1))
                            else -> Dark
                        }, note = 65 + 4 * i) { s.choose(g); show(Panel.NONE) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) { for (g in s.state.gifts) Text(g.title + if (g == Gift.ROUTE) " +${Sim.ROADS}" else if (g == Gift.FEU) "x ×2" else "", Modifier.width(big).padding(top = 6.dp), maxLines = 1, softWrap = false, fontSize = (if (g.title.length > 11) (if (wide) 13 else 17) else 20).sp, fontFamily = Heavy, color = Cream, textAlign = TextAlign.Center) }
        }
    }

    @Composable private fun Over() {
        val s = game.sim ?: return
        Stage(Alignment.End) {
            // Le compte defile jusqu'au total.
            val n = remember { Animatable(0f) }
            LaunchedEffect(Unit) { n.animateTo(s.state.delivered.toFloat(), tween(1300, easing = FastOutSlowInEasing)) }
            Text("${n.value.toInt()}", Modifier.semantics { contentDescription = "${s.state.delivered} voyageurs" }.padding(horizontal = 24.dp), fontSize = 112.sp, lineHeight = 116.sp, fontFamily = Heavy, color = Cream)
            Row(Modifier.enter(entrance(1.2f)).padding(horizontal = 28.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Icon(Sign.STAR, 30.dp, Cream); Text("${store.best(s.state.city, s.state.road)}", fontSize = 26.sp, fontFamily = Heavy, color = Cream)
                Spacer(Modifier.width(18.dp))
                Icon(Sign.DAY, 30.dp, Cream); Text("${s.state.day + 1}", fontSize = 26.sp, fontFamily = Heavy, color = Cream)
            }
            Spacer(Modifier.height(36.dp))
            Rail(Cream, Dark, 128.dp) {
                Stop(Sign.HOME, "Villes", tint = hue(0), note = 57) { show(Panel.HOME) }
                Stop(Sign.DICE, "Nouvelle carte", 124.dp, tint = hue(0), note = 69) { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L, road = s.state.road).state) }
                Stop(Sign.AGAIN, "Même carte", tint = hue(0), note = 62) { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L, s.state.layout, road = s.state.road).state) }
            }
        }
    }
}
