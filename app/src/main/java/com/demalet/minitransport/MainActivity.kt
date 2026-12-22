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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.demalet.minitransport.core.*

private var dark by mutableStateOf(false)
private val Ink get() = if (dark) Color(0xFFEDF1F8) else Color(0xFF14203F)
private val Paper get() = if (dark) Color(0xFF141B2E) else Color(0xFFF3F5F9)
private val Card get() = if (dark) Color(0xFF1F2942) else Color.White
private val Soft get() = if (dark) Color(0xFF2B3654) else Color(0xFFDDE3EE)
private val Accent get() = if (dark) Color(0xFF86ABFF) else Color(0xFF1F5FD6)
private val Lexend = FontFamily(Font(R.font.lexend, FontWeight.Medium))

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
    private fun save() { game.sim?.state?.takeIf { it.phase != Phase.OVER }?.let { store.save(it); store.record(it.city, it.delivered) } }
    private fun immersive() = WindowInsetsControllerCompat(window, window.decorView).run {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    // ================================================================ elements
    @Composable private fun Icon(s: Sign, size: Dp = 26.dp, color: Color = Ink) = Canvas(Modifier.size(size)) { drawIntoCanvas { Picto.draw(it.nativeCanvas, s, this.size.width / 2, this.size.height / 2, this.size.width, color.toArgb()) } }

    /** Bouton rond ; le nom ne sert qu'au lecteur d'ecran. */
    @Composable private fun Round(s: Sign, name: String, primary: Boolean = false, size: Dp = 56.dp, go: () -> Unit) =
        Box(Modifier.size(size).clip(CircleShape).background(if (primary) Ink else Soft).clickable(onClick = go).semantics { contentDescription = name; role = Role.Button }, Alignment.Center) {
            Icon(s, size * .46f, if (primary) Paper else Ink)
        }
    /** Entree a ressort, apres un delai cale sur la musique. */
    @Composable private fun entrance(delay: Float = 0f): Float {
        val a = remember { Animatable(0f) }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay((delay * 1000).toLong()); a.animateTo(1f, spring(.68f, 420f)) }
        return a.value
    }
    private fun Modifier.enter(a: Float, from: Float = .9f) = graphicsLayer { val k = from + (1f - from) * a; scaleX = k; scaleY = k; alpha = a.coerceIn(0f, 1f) }

    @Composable private fun Sheet(width: Dp, content: @Composable ColumnScope.() -> Unit) {
        val a = entrance()
        Box(Modifier.fillMaxSize().background(Color(0xFF080D1C).copy(alpha = .5f * a.coerceIn(0f, 1f))).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}, Alignment.Center) {
            Column(Modifier.enter(a).padding(16.dp).widthIn(max = width).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Paper).verticalScroll(rememberScrollState()).padding(24.dp), content = content)
        }
    }

    private fun DrawScope.shape(pts: List<V2>, color: Color, k: Float, ox: Float, oy: Float, width: Float = 0f) {
        val p = Path()
        pts.forEachIndexed { i, v -> if (i == 0) p.moveTo(v.x * k + ox, v.y * k + oy) else p.lineTo(v.x * k + ox, v.y * k + oy) }
        if (width > 0) drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)) else { p.close(); drawPath(p, color) }
    }

    // ================================================================ accueil
    @Composable private fun Home() {
        val saved = remember(panel) { store.load() }
        val upright = LocalConfiguration.current.run { screenHeightDp > screenWidthDp }
        // Chaque retour a l'accueil retire les cartes au sort : celle qu'on voit est celle qu'on joue.
        val draw = remember(panel) { System.nanoTime() % 1_000_000_007L }
        val lands = remember(draw) { CITIES.map { it.terrain(draw) } }
        val total = remember(panel) { store.total() }
        val side = if (upright) 20.dp else 44.dp
        Column(Modifier.fillMaxSize().background(Paper).padding(start = side, end = side, top = if (upright) 48.dp else 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Mini\nTransport".let { if (upright) it else it.replace('\n', ' ') }, Modifier.weight(1f), fontSize = 30.sp, lineHeight = 33.sp, fontFamily = Lexend, color = Ink)
                if (saved != null) Round(Sign.PLAY, "Reprendre", true) { play(saved) }
                UpdateButton()
                Round(Sign.GEAR, "Réglages") { show(Panel.SETTINGS) }
            }
            Spacer(Modifier.height(16.dp))
            LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(CITIES) { i, c ->
                    val open = total >= c.unlock
                    val ground = Color(if (dark) c.colors.groundNight else c.colors.groundDay)
                    val water = Color(if (dark) c.colors.waterNight else c.colors.waterDay)
                    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(Card).clickable(enabled = open) { play(Sim(c.id, draw).state) }) {
                        Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).clipToBounds()) {
                            drawRect(ground)
                            val k = maxOf(size.width / WORLD_W, size.height / WORLD_H)
                            val ox = (size.width - WORLD_W * k) / 2; val oy = (size.height - WORLD_H * k) / 2
                            lands[i].lakes.forEach { shape(it, water, k, ox, oy) }
                            lands[i].rivers.forEach { shape(it.pts, water, k, ox, oy, it.width * k) }
                            if (!open) drawRect(Card.copy(alpha = .6f))
                        }
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                            Text(c.name, fontSize = 17.sp, maxLines = 1, color = if (open) Ink else Ink.copy(alpha = .6f))
                            val best = store.best(c.id)
                            if (!open || best > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(if (open) Sign.STAR else Sign.LOCK, 14.dp, Ink.copy(alpha = .6f))
                                Text("${if (open) best else c.unlock - total}", fontSize = 14.sp, color = Ink.copy(alpha = .7f))
                            } else Spacer(Modifier.height(20.dp))
                        }
                    }
                }
            }
        }
    }

    /** Fleche s'il y a une nouvelle version, puis cercle qui se remplit. Rien sinon. */
    @Composable private fun UpdateButton(always: Boolean = false) {
        when (val u = updater.state.collectAsState().value) {
            is Update.Available -> Round(Sign.UPDATE, "Installer la version ${u.m.version}", true) { save(); updater.install() }
            is Update.Downloading -> CircularProgressIndicator({ u.part }, Modifier.size(56.dp), color = Ink, trackColor = Soft)
            Update.Installing -> CircularProgressIndicator(Modifier.size(56.dp), color = Ink, trackColor = Soft)
            Update.Checking -> if (always) CircularProgressIndicator(Modifier.size(56.dp), color = Ink, trackColor = Soft)
            Update.UpToDate -> if (always) Round(Sign.CHECK, "À jour, vérifier encore") { updater.check(true) }
            else -> if (always) Round(Sign.AGAIN, "Chercher une mise à jour") { updater.check(true) }
        }
    }

    // ================================================================ panneaux
    @Composable private fun Pause() = Sheet(360.dp) {
        Text(game.sim?.city?.name ?: "", Modifier.fillMaxWidth(), fontSize = 24.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Round(Sign.HOME, "Villes") { save(); show(Panel.HOME) }
            Round(Sign.PLAY, "Continuer", true, 84.dp) { show(Panel.NONE) }
            Round(Sign.GEAR, "Réglages") { show(Panel.SETTINGS) }
        }
    }

    @Composable private fun SettingsPanel() = Sheet(440.dp) {
        var volume by remember { mutableFloatStateOf(store.volume) }
        var haptics by remember { mutableStateOf(store.haptics) }
        var penOnly by remember { mutableStateOf(store.penOnly) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                listOf(Sign.AUTO to "Thème automatique", Sign.SUN to "Clair", Sign.MOON to "Sombre").forEachIndexed { i, (s, n) -> Round(s, n, look == i, 48.dp) { look = i; store.theme = i } }
            }
            Round(Sign.CLOSE, "Fermer", size = 48.dp) { show(back) }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Sign.SOUND); Spacer(Modifier.width(16.dp))
            Slider(volume, { volume = it; store.volume = it; synth.volume = it * 1.6f }, Modifier.weight(1f).semantics { contentDescription = "Volume" })
        }
        Toggle(Sign.BUZZ, "Vibrations", haptics) { haptics = it; store.haptics = it }
        Toggle(Sign.PEN, "S Pen seul", penOnly) { penOnly = it; store.penOnly = it }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val u by updater.state.collectAsState()
            Column(Modifier.weight(1f)) {
                Text(BuildConfig.VERSION_NAME)
                (u as? Update.Failed)?.let { Text(it.why, color = Color(0xFFD8485C), fontSize = 13.sp) }
            }
            UpdateButton(true)
        }
    }

    @Composable private fun Toggle(s: Sign, name: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Switch, onValueChange = set), verticalAlignment = Alignment.CenterVertically) {
        Icon(s); Spacer(Modifier.width(16.dp)); Text(name, Modifier.weight(1f)); Switch(on, null)
    }

    @Composable private fun Gifts() {
        val s = game.sim ?: return
        Sheet(560.dp) {
            val new = s.state.novelty
            // Ce que la nuit apporte d'office : un tram, et parfois un nouveau moyen de transport.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                listOfNotNull(Gift.TRAM, new).forEachIndexed { i, g ->
                    Row(Modifier.enter(entrance(Conductor.GRID * i + synth.latency), .7f).then(if (g == new) Modifier.clip(CircleShape).background(Ink).padding(horizontal = 20.dp, vertical = 10.dp) else Modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val col = if (g == new) Paper else Ink
                        Text(if (g == new) g.title else "+1", fontSize = 20.sp, color = col)
                        Icon(sign(g), 34.dp, col)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                s.state.gifts.forEachIndexed { i, g ->
                    Column(Modifier.enter(entrance(Conductor.GRID * (1 + 2 * i) + synth.latency), .7f).weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Card)
                        .clickable { s.choose(g); show(Panel.NONE) }.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(sign(g), 64.dp, when (g) {
                            Gift.LIGNE -> Color(LINE_COLORS[s.state.lines.coerceAtMost(6)])
                            Gift.METRO -> Color(LINE_COLORS[TRAMS + s.state.metros.coerceIn(0, METROS - 1)])
                            else -> Ink
                        })
                        Spacer(Modifier.height(10.dp))
                        Text(g.title, fontSize = 16.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }

    private fun sign(g: Gift) = when (g) {
        Gift.LIGNE -> Sign.LINE; Gift.TRAM -> Sign.TRAM; Gift.WAGON -> Sign.WAGON; Gift.PONT -> Sign.BRIDGE
        Gift.POLE -> Sign.HUB; Gift.BUS -> Sign.BUS; Gift.METRO -> Sign.METRO; Gift.AVION -> Sign.PLANE
    }

    @Composable private fun Over() {
        val s = game.sim ?: return
        Sheet(360.dp) {
            Text("${s.state.delivered}", Modifier.fillMaxWidth().semantics { contentDescription = "${s.state.delivered} voyageurs" }, fontSize = 60.sp, lineHeight = 66.sp, textAlign = TextAlign.Center)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                Icon(Sign.STAR, 20.dp); Text("${store.best(s.state.city)}", fontSize = 18.sp)
                Spacer(Modifier.width(14.dp))
                Icon(Sign.DAY, 20.dp); Text("${s.state.day + 1}", fontSize = 18.sp)
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                Round(Sign.HOME, "Villes") { show(Panel.HOME) }
                Round(Sign.DICE, "Nouvelle carte", true, 84.dp) { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L).state) }
                Round(Sign.AGAIN, "Même carte") { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L, s.state.layout).state) }
            }
        }
    }
}
