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
                Phase.OVER -> { store.record(game.sim!!.state.city, game.sim!!.state.delivered); store.save(null)
                    // La camera s'arrete d'abord sur la station qui a deborde.
                    show(Panel.ENDING)
                    game.postDelayed({ if (panel == Panel.ENDING) show(Panel.OVER) }, 2600)
                }
                Phase.PLAY -> Unit
            }
        }
        setContent {
            val system = isSystemInDarkTheme()
            SideEffect { dark = look == 2 || look == 0 && system; game.dark = dark }
            MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Accent, surface = Paper, background = Paper, onSurface = Ink, onBackground = Ink)
                else lightColorScheme(primary = Accent, surface = Paper, background = Paper, onSurface = Ink, onBackground = Ink)) {
                ProvideTextStyle(TextStyle(fontFamily = Lexend, color = Ink, fontSize = 15.sp)) {
                    Box(Modifier.fillMaxSize().background(Paper)) {
                        AndroidView({ game }, Modifier.fillMaxSize())
                        when (panel) {
                            Panel.HOME -> Home()
                            Panel.PAUSE -> Pause()
                            Panel.SETTINGS -> SettingsPanel()
                            Panel.GIFT -> Gifts()
                            Panel.OVER -> Over()
                            Panel.NONE, Panel.ENDING -> Unit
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
    private fun save() { game.sim?.state?.takeIf { it.phase != Phase.OVER }?.let { store.save(it); if (!it.free) store.record(it.city, it.delivered) } }
    private fun immersive() = WindowInsetsControllerCompat(window, window.decorView).run {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    // ================================================================ elements
    @Composable private fun Icon(s: Sign, size: Dp = 26.dp, color: Color = Ink) = Canvas(Modifier.size(size)) { drawIntoCanvas { Picto.draw(it.nativeCanvas, s, this.size.width / 2, this.size.height / 2, this.size.width, color.toArgb()) } }

    /** Arret : le bouton de tous les menus. Un disque franc sur sa ligne, qui s'enfonce et sonne. */
    @Composable private fun Stop(s: Sign, name: String, size: Dp = 72.dp, fill: Color = Cream, tint: Color = Dark, ring: Color? = null, note: Int = 62, go: () -> Unit) {
        val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val down by touch.collectIsPressedAsState()
        val k by animateFloatAsState(if (down) .84f else 1f, spring(.4f, 700f), label = "")
        Box(Modifier.size(size).graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(ring ?: fill).padding(if (ring != null) size * .085f else 0.dp).clip(CircleShape).background(fill)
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

    /** Ecran de menu : un aplat de couleur qui s'ouvre en cercle et recouvre le jeu. */
    @Composable private fun Stage(color: Color, content: @Composable ColumnScope.() -> Unit) {
        val open = remember { Animatable(0f) }
        LaunchedEffect(Unit) { open.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
        Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}, Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { drawCircle(color, open.value * kotlin.math.hypot(size.width, size.height) * .52f) }
            CompositionLocalProvider(LocalContentColor provides Cream) {
                Column(Modifier.graphicsLayer { alpha = ((open.value - .35f) / .4f).coerceIn(0f, 1f) }.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content)
            }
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
        s.events.clear()
    }

    @Composable private fun Home() {
        val saved = remember(panel) { store.load() }
        val upright = LocalConfiguration.current.run { screenHeightDp > screenWidthDp }
        // Chaque retour a l'accueil retire les cartes au sort : celle qu'on voit est celle qu'on joue.
        val draw = remember(panel) { System.nanoTime() % 1_000_000_007L }
        val total = remember(panel) { store.total() }
        val pager = rememberPagerState(CITIES.indexOfFirst { it.id == saved?.city }.coerceAtLeast(0)) { CITIES.size }
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0) { i ->
                val c = CITIES[i]
                val open = total >= c.unlock
                val best = store.best(c.id)
                val mine = saved?.takeIf { it.city == c.id }
                val col = hue(i % TRAMS)
                Box(Modifier.fillMaxSize()) {
                    Postcard(c, draw, upright, open, pager.currentPage == i)
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = if (upright) 64.dp else 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(c.name, (if (upright) Modifier else Modifier.align(Alignment.Start).padding(start = 12.dp)).padding(horizontal = 16.dp), fontSize = (if (upright) 54 else 46).sp, lineHeight = (if (upright) 60 else 48).sp, fontFamily = Heavy, color = Ink, maxLines = 1, softWrap = false)
                        Row((if (upright) Modifier else Modifier.align(Alignment.Start).padding(start = 28.dp)).height(32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            if (!open || best > 0) { Icon(if (open) Sign.STAR else Sign.LOCK, 22.dp, Ink); Text("${if (open) best else c.unlock - total}", fontSize = 22.sp, fontFamily = Heavy) }
                        }
                        Spacer(Modifier.height(if (upright) 16.dp else 4.dp))
                        // Une seule ligne traverse toutes les villes.
                        Rail(Ink, col, if (upright) 124.dp else 100.dp) {
                            val big = if (upright) 120.dp else 96.dp
                            when {
                                !open -> Stop(Sign.LOCK, "Ville fermée", big * .8f, if (dark) Paper else Cream, Ink, Ink, 50) {}
                                mine != null -> {
                                    Free(c, draw)
                                    Stop(Sign.PLAY, "Reprendre", big, col, Cream, Ink) { play(mine) }
                                    Stop(Sign.DICE, "Nouvelle partie", 72.dp, if (dark) Paper else Cream, Ink, Ink, 65) { play(Sim(c.id, draw).state) }
                                }
                                else -> { Free(c, draw); Stop(Sign.PLAY, "Jouer", big, col, Cream, Ink) { play(Sim(c.id, draw).state) }; Spacer(Modifier.width(72.dp)) }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = if (upright) 48.dp else 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Text(if (upright) "Mini\nTransport" else "Mini Transport", Modifier.weight(1f), fontSize = 30.sp, lineHeight = 31.sp, fontFamily = Heavy, color = Ink)
                UpdateButton()
                Stop(Sign.GEAR, "Réglages", 56.dp, Ink, Paper, note = 57) { show(Panel.SETTINGS) }
            }
        }
    }

    /** Partie libre : tout le materiel, sans fin. Elle reprend la ou on l'a laissee. */
    @Composable private fun Free(c: City, seed: Long) = Stop(Sign.FREE, "Mode libre", 72.dp, if (dark) Paper else Cream, Ink, Ink, 58) { play(store.loadFree(c.id) ?: Sim(c.id, seed, free = true).state) }

    @Composable private fun Postcard(c: City, seed: Long, upright: Boolean, open: Boolean, live: Boolean) {
        val s = remember(c, seed) { postcard(c.id, seed) }
        var tick by remember { mutableLongStateOf(0L) }
        LaunchedEffect(live) {
            var last = 0L
            while (live && !still) withFrameNanos { n ->
                if (last != 0L) s.step(((n - last) / 1e9f).coerceAtMost(.05f))
                last = n
                // Une vitrine : personne n'attend trop longtemps et la ville ne grandit plus.
                for (x in s.state.stations) { while (x.waiting.size > 4) x.waiting.removeAt(0); x.overload = 0f }
                s.state.time = Sim.DAY * 2.2f; s.state.nextStation = 99f; s.events.clear(); tick = n
            }
        }
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            tick
            val m = c.colors
            drawRect(Color(if (dark) m.groundNight else m.groundDay))
            val cam = Camera().apply { w = size.width; h = size.height; this.upright = upright }
            // La carte occupe le haut ; le nom et la ligne, le bas.
            val st = s.state.stations
            val lo = V2(st.minOf { it.x }, st.minOf { it.y }); val hi = V2(st.maxOf { it.x }, st.maxOf { it.y })
            val (across, along) = if (upright) hi.y - lo.y to hi.x - lo.x else hi.x - lo.x to hi.y - lo.y
            cam.scale = minOf(size.width * (if (upright) 1f else .56f) / (across + 150f), size.height * (if (upright) .52f else .58f) / (along + 110f))
            cam.cx = (lo.x + hi.x) / 2; cam.cy = (lo.y + hi.y) / 2
            if (!upright) cam.cx -= size.width * .2f / cam.scale
            cam.oy = -size.height * (if (upright) .1f else .13f)
            val water = Color(if (dark) m.waterNight else m.waterDay)
            fun path(pts: List<V2>, close: Boolean = false) = Path().apply { pts.forEachIndexed { i, v -> if (i == 0) moveTo(cam.sx(v), cam.sy(v)) else lineTo(cam.sx(v), cam.sy(v)) }; if (close) close() }
            fun band(pts: List<V2>, col: Color, w: Float) = drawPath(path(pts), col, style = Stroke(w * cam.scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
            s.land.lakes.forEach { drawPath(path(it, true), water) }
            s.land.rivers.forEach { band(it.pts, water, it.width) }
            val a = if (open) 1f else .25f
            for (l in s.state.network) for (r in l.tracks) band(r.pts, hue(l.id).copy(alpha = a), 13f)
            for (x in st) {
                fun form(k: Float, col: Color) { val p = Path(); Glyphs.of(x.kind).forEachIndexed { i, v -> val q = V2(cam.sx(x.pos), cam.sy(x.pos)) + v * (k * cam.scale); if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y) }; p.close(); drawPath(p, col) }
                form(29f, Color(if (dark) m.groundNight else m.groundDay)); form(24f, Ink.copy(alpha = a))
            }
            if (open) for (v in s.state.fleet) for (k in v.cars - 1 downTo 0) {
                val (p, d) = s.car(v, k); val e = cam.turn(d)
                val o = Offset(cam.sx(p), cam.sy(p))
                rotate(Math.toDegrees(kotlin.math.atan2(e.y, e.x).toDouble()).toFloat(), o) {
                    val u = cam.scale
                    // Motrice pleine a nez rond, wagons clairs cercles de couleur : comme dans la partie.
                    val hue = Color(LINE_COLORS[v.line])
                    if (v.engine(k)) {
                        val back = k > 0
                        drawRoundRect(hue, Offset(o.x - 21 * u, o.y - 13 * u), androidx.compose.ui.geometry.Size(42 * u, 26 * u), androidx.compose.ui.geometry.CornerRadius(12 * u))
                        drawRect(hue, Offset(if (back) o.x else o.x - 21 * u, o.y - 13 * u), androidx.compose.ui.geometry.Size(21 * u, 26 * u))
                        drawRect(Ink, Offset(if (back) o.x - 13 * u else o.x + 8 * u, o.y - 8 * u), androidx.compose.ui.geometry.Size(5 * u, 16 * u))
                    } else {
                        drawRoundRect(hue, Offset(o.x - 20 * u, o.y - 12 * u), androidx.compose.ui.geometry.Size(40 * u, 24 * u), androidx.compose.ui.geometry.CornerRadius(3 * u))
                        drawRect(Paper, Offset(o.x - 16 * u, o.y - 8 * u), androidx.compose.ui.geometry.Size(32 * u, 16 * u))
                    }
                }
            }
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
    @Composable private fun Pause() = Stage(hue(1)) {
        Huge(game.sim?.city?.name ?: "")
        Spacer(Modifier.height(36.dp))
        Rail(Cream, Dark, 128.dp) {
            Stop(Sign.HOME, "Villes", tint = hue(1), note = 57) { save(); show(Panel.HOME) }
            Stop(Sign.PLAY, "Continuer", 124.dp, tint = hue(1), note = 69) { show(Panel.NONE) }
            Stop(Sign.GEAR, "Réglages", tint = hue(1), note = 62) { show(Panel.SETTINGS) }
        }
    }

    /** Reglages : une ligne verticale, un arret par reglage. Plein : actif ; creux : inactif. */
    @Composable private fun SettingsPanel() = Stage(hue(3)) {
        var volume by remember { mutableFloatStateOf(store.volume) }
        var haptics by remember { mutableStateOf(store.haptics) }
        var penOnly by remember { mutableStateOf(store.penOnly) }
        val bg = hue(3)
        val wide = LocalConfiguration.current.run { screenWidthDp > screenHeightDp }
        val dot = if (wide) 46.dp else 56.dp
        @Composable fun Onoff(s: Sign, name: String, on: Boolean, note: Int, go: () -> Unit) = Stop(s, name, dot, if (on) Cream else bg, if (on) bg else Cream, Cream, note, go)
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
        Stage(hue(4)) {
            Huge("Jour ${s.state.day + 1}", if (wide) 40 else 54)
            Spacer(Modifier.height(if (wide) 4.dp else 14.dp))
            val new = s.state.novelty
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                val free = listOfNotNull(Triple(Sign.TRAM, "+1", 0), if (s.state.roadStock > 0 && new != Gift.ROUTE) Triple(Sign.ROAD, "+${Sim.ROADS_DAILY}", 1) else null)
                for ((g, n, i) in free) Row(Modifier.enter(entrance(Conductor.GRID * i + synth.latency)), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(g, 36.dp, Cream); Text(n, fontSize = 24.sp, fontFamily = Heavy, color = Cream) }
            }
            if (new != null) {
                // Nouveau moyen de transport : la vedette de la soiree.
                Spacer(Modifier.height(if (wide) 8.dp else 22.dp))
                Row(Modifier.enter(entrance(Conductor.GRID * 2 + synth.latency), .2f).fillMaxWidth().background(Dark).padding(vertical = if (wide) 6.dp else 14.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Icon(sign(new), if (wide) 44.dp else 60.dp, hue(2)); Text(new.title, fontSize = (if (wide) 32 else 42).sp, fontFamily = Heavy, color = hue(2))
                }
            }
            Spacer(Modifier.height(if (wide) 10.dp else 30.dp))
            Rail(Cream, Dark, big + 4.dp) {
                s.state.gifts.forEachIndexed { i, g ->
                    Box(Modifier.enter(entrance(Conductor.GRID * (3 + 2 * i) + synth.latency), .3f)) {
                        Stop(sign(g), g.title, big, tint = when (g) {
                            Gift.LIGNE -> hue(s.state.lines.coerceAtMost(TRAMS - 1))
                            Gift.METRO -> hue(TRAMS + s.state.metros.coerceIn(0, METROS - 1))
                            else -> Dark
                        }, note = 65 + 4 * i) { s.choose(g); show(Panel.NONE) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) { for (g in s.state.gifts) Text(g.title + if (g == Gift.ROUTE) " +${Sim.ROADS}" else "", Modifier.width(big).padding(top = 6.dp), fontSize = 20.sp, fontFamily = Heavy, color = Cream, textAlign = TextAlign.Center) }
        }
    }

    private fun sign(g: Gift) = when (g) {
        Gift.LIGNE -> Sign.LINE; Gift.TRAM -> Sign.TRAM; Gift.WAGON -> Sign.WAGON; Gift.PONT -> Sign.BRIDGE
        Gift.POLE -> Sign.HUB; Gift.BUS -> Sign.BUS; Gift.METRO -> Sign.METRO; Gift.AVION -> Sign.PLANE; Gift.ROUTE -> Sign.ROAD; Gift.FERRY -> Sign.FERRY; Gift.AUTOROUTE -> Sign.HIGHWAY; Gift.ROND -> Sign.ROUND
    }

    @Composable private fun Over() {
        val s = game.sim ?: return
        Stage(hue(0)) {
            // Le compte defile jusqu'au total.
            val n = remember { Animatable(0f) }
            LaunchedEffect(Unit) { n.animateTo(s.state.delivered.toFloat(), tween(1300, easing = FastOutSlowInEasing)) }
            Text("${n.value.toInt()}", Modifier.semantics { contentDescription = "${s.state.delivered} voyageurs" }, fontSize = 112.sp, lineHeight = 116.sp, fontFamily = Heavy, color = Cream)
            Row(Modifier.enter(entrance(1.2f)), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Icon(Sign.STAR, 30.dp, Cream); Text("${store.best(s.state.city)}", fontSize = 26.sp, fontFamily = Heavy, color = Cream)
                Spacer(Modifier.width(18.dp))
                Icon(Sign.DAY, 30.dp, Cream); Text("${s.state.day + 1}", fontSize = 26.sp, fontFamily = Heavy, color = Cream)
            }
            Spacer(Modifier.height(36.dp))
            Rail(Cream, Dark, 128.dp) {
                Stop(Sign.HOME, "Villes", tint = hue(0), note = 57) { show(Panel.HOME) }
                Stop(Sign.DICE, "Nouvelle carte", 124.dp, tint = hue(0), note = 69) { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L).state) }
                Stop(Sign.AGAIN, "Même carte", tint = hue(0), note = 62) { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L, s.state.layout).state) }
            }
        }
    }
}
