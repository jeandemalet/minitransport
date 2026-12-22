package com.demalet.minitransport

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
private val tone get() = Ink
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
    private val updater by lazy { Updater(applicationContext, store) }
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
    @Composable private fun Big(t: String, primary: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, go: () -> Unit) {
        Button(go, modifier.height(48.dp), enabled = enabled, shape = CircleShape, contentPadding = PaddingValues(horizontal = 14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (primary) Ink else Soft, contentColor = if (primary) Paper else Ink)) {
            Text(t, fontFamily = Lexend, fontSize = 15.sp, maxLines = 1, softWrap = false, color = LocalContentColor.current)
        }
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

    @Composable private fun Title(t: String) = Text(t, fontSize = 24.sp, fontFamily = Lexend, color = Ink)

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
            val name = @Composable { m: Modifier -> Text("Mini Transport", fontSize = 32.sp, fontFamily = Lexend, color = Ink, modifier = m, maxLines = 1, softWrap = false) }
            if (upright) { name(Modifier); Spacer(Modifier.height(14.dp)) }
            Row(Modifier.fillMaxWidth().then(if (upright) Modifier.horizontalScroll(rememberScrollState()) else Modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!upright) name(Modifier.weight(1f))
                if (saved != null) Big("Reprendre") { play(saved) }
                Big("Réglages", false) { show(Panel.SETTINGS) }
                UpdateButton()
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
                            Text(if (!open) "Encore ${c.unlock - total} trajets" else if (best > 0) "Record : $best" else "Nouvelle ville",
                                fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, color = Ink.copy(alpha = .7f))
                        }
                    }
                }
            }
        }
    }

    @Composable private fun UpdateButton() {
        when (val u = updater.state.collectAsState().value) {
            is Update.Available -> Big("Installer la ${u.m.version}") { save(); updater.install() }
            is Update.Downloading -> Text("Téléchargement ${(u.part * 100).toInt()} %")
            Update.Installing -> Text("Installation")
            Update.NeedsToken -> Big("Mises à jour", false) { show(Panel.SETTINGS) }
            else -> Unit
        }
    }

    // ================================================================ panneaux
    @Composable private fun Pause() = Sheet(380.dp) {
        Title(game.sim?.city?.name ?: "")
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Big("Continuer", modifier = Modifier.fillMaxWidth()) { show(Panel.NONE) }
            Big("Réglages", false, modifier = Modifier.fillMaxWidth()) { show(Panel.SETTINGS) }
            Big("Quitter vers les villes", false, modifier = Modifier.fillMaxWidth()) { save(); show(Panel.HOME) }
        }
    }

    @Composable private fun SettingsPanel() = Sheet(520.dp) {
        var volume by remember { mutableFloatStateOf(store.volume) }
        var haptics by remember { mutableStateOf(store.haptics) }
        var penOnly by remember { mutableStateOf(store.penOnly) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title("Réglages") }
            Big("Fermer") { show(back) }
        }
        Spacer(Modifier.height(12.dp))
        Text("Volume")
        Slider(volume, { volume = it; store.volume = it; synth.volume = it * 1.6f })
        Toggle("Vibrations", haptics) { haptics = it; store.haptics = it }
        Toggle("Seul le S Pen trace, le doigt déplace la carte", penOnly) { penOnly = it; store.penOnly = it }
        Spacer(Modifier.height(6.dp))
        Text("Thème")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Auto", "Clair", "Sombre").forEachIndexed { i, t -> Big(t, look == i) { look = i; store.theme = i } }
        }
        Spacer(Modifier.height(10.dp))
        Text("Bouton du S Pen enfoncé : passer sur un arrêt le retire de sa ligne.", fontSize = 13.sp, color = Ink.copy(alpha = .7f))
        HorizontalDivider(Modifier.padding(vertical = 14.dp))
        Text("Version ${BuildConfig.VERSION_NAME}")
        Spacer(Modifier.height(8.dp))
        Updates()
    }

    @Composable private fun Toggle(t: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Text(t, Modifier.weight(1f)); Switch(on, set)
    }

    @Composable private fun Updates() {
        val u by updater.state.collectAsState()
        var token by remember { mutableStateOf("") }
        var edit by remember { mutableStateOf(store.token == null) }
        if (edit) {
            Text("Le dépôt est privé : crée un jeton GitHub limité à jeandemalet/minitransport (Contents, lecture seule), puis colle-le ici.", fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text("Jeton") })
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Big("Ouvrir GitHub", false) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.TOKEN_PAGE))) }
                Big("Enregistrer", enabled = token.isNotBlank()) { store.token = token; token = ""; edit = false; updater.check(true) }
            }
            return
        }
        when (val s = u) {
            is Update.Available -> { s.m.notes?.let { Text(it, fontSize = 13.sp); Spacer(Modifier.height(8.dp)) }; Big("Installer la ${s.m.version}") { save(); updater.install() } }
            is Update.Downloading -> LinearProgressIndicator({ s.part }, Modifier.fillMaxWidth())
            Update.Checking -> Text("Vérification")
            Update.Installing -> Text("Installation")
            else -> {
                if (s is Update.Failed) Text(s.why, color = Color(0xFFB3243A), fontSize = 13.sp)
                if (s is Update.UpToDate) Text("Le jeu est à jour.", fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big("Vérifier") { updater.check(true) }
                    Big("Changer le jeton", false) { edit = true }
                }
            }
        }
    }

    @Composable private fun Gifts() {
        val s = game.sim ?: return
        Sheet(560.dp) {
            Title("Fin du jour ${s.state.day}")
            Spacer(Modifier.height(6.dp))
            val new = s.state.novelty
            if (new != null) {
                // Nouveau moyen de transport : offert, et explique en une phrase.
                Spacer(Modifier.height(8.dp))
                Row(Modifier.enter(entrance(Conductor.GRID + synth.latency), .8f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(56.dp)) { gift(new, s, Paper) }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Nouveau : ${if (new == Gift.BUS) "le bus" else "le métro"}", fontSize = 18.sp, color = Paper)
                        Text(if (new == Gift.BUS) "Il roule sans ligne. Touche une station, il accourt la vider." else "Une ligne rapide qui passe sous l'eau, six stations au plus.", fontSize = 14.sp, color = Paper.copy(alpha = .8f))
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            Text("Un tram rejoint la réserve. Choisis un renfort en plus.")
            Spacer(Modifier.height(18.dp))
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                s.state.gifts.forEachIndexed { i, g ->
                    Column(Modifier.enter(entrance(Conductor.GRID * (1 + 2 * i) + synth.latency), .7f).weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Card)
                        .clickable { s.choose(g); show(Panel.NONE) }.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Canvas(Modifier.size(64.dp)) { gift(g, s) }
                        Spacer(Modifier.height(10.dp))
                        Text(g.title, fontSize = 18.sp, textAlign = TextAlign.Center)
                        Text(when (g) {
                            Gift.LIGNE -> "Une couleur de plus"
                            Gift.TRAM -> "Un second tram"
                            Gift.WAGON -> "Six places de plus"
                            Gift.PONT -> "Pour franchir l'eau"
                            Gift.POLE -> "18 voyageurs peuvent attendre"
                            Gift.BUS -> "Un de plus à appeler"
                            Gift.METRO -> "Une seconde ligne sous l'eau"
                            Gift.AVION -> "Une escale et un avion"
                        }, fontSize = 13.sp, color = Ink.copy(alpha = .7f), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }

    private fun DrawScope.gift(g: Gift, s: Sim, Ink: Color = tone) = scale(size.width / 64f, Offset.Zero) {
        val st = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val round = androidx.compose.ui.geometry.CornerRadius(7f)
        when (g) {
            Gift.LIGNE -> drawCircle(Color(LINE_COLORS[s.state.lines.coerceAtMost(6)]), 25f, Offset(32f, 32f))
            Gift.TRAM -> { drawRoundRect(Ink, Offset(8f, 18f), androidx.compose.ui.geometry.Size(48f, 28f), round) }
            Gift.WAGON -> drawRoundRect(Ink, Offset(8f, 20f), androidx.compose.ui.geometry.Size(48f, 24f), round, style = st)
            Gift.PONT -> { drawLine(Ink, Offset(4f, 24f), Offset(60f, 24f), 5f, StrokeCap.Round); drawArc(Ink, 180f, 180f, false, Offset(14f, 28f), androidx.compose.ui.geometry.Size(36f, 40f), style = st) }
            Gift.BUS -> drawRoundRect(Ink, Offset(7f, 18f), androidx.compose.ui.geometry.Size(50f, 28f), androidx.compose.ui.geometry.CornerRadius(14f))
            Gift.METRO -> { val col = Color(LINE_COLORS[TRAMS + (s.state.metros - if (s.state.novelty == g) 1 else 0).coerceIn(0, METROS - 1)]); drawCircle(col, 25f, Offset(32f, 32f), style = st); drawCircle(col, 13f, Offset(32f, 32f), style = st) }
            Gift.AVION -> drawPath(androidx.compose.ui.graphics.Path().apply {
                val p = floatArrayOf(20f, 0f, 16f, -3f, 6f, -3.4f, -3f, -18f, -8f, -18f, -4f, -3.4f, -12f, -3f, -16f, -8f, -19f, -8f, -17f, 0f)
                for (i in 0 until 20) {
                    val j = if (i < 10) i else 19 - i
                    val v = V2(p[2 * j], p[2 * j + 1] * if (i < 10) 1f else -1f).rot(-.785f) * 1.35f
                    if (i == 0) moveTo(32 + v.x, 32 + v.y) else lineTo(32 + v.x, 32 + v.y)
                }
                close()
            }, Ink)
            Gift.POLE -> { drawCircle(Ink, 24f, Offset(32f, 32f), style = st); drawCircle(Ink, 13f, Offset(32f, 32f)) }
        }
    }

    @Composable private fun Over() {
        val s = game.sim ?: return
        Sheet(440.dp) {
            val where = s.state.stations.firstOrNull { it.id == s.state.fatal }
            Title("${s.state.delivered} voyageurs")
            Spacer(Modifier.height(6.dp))
            Text("${s.city.name} a tenu ${s.state.day + 1} jours. Trop de monde attendait à la station en forme de ${where?.kind?.label ?: ""}.")
            val best = store.best(s.state.city)
            Text("Record : $best", color = Ink.copy(alpha = .7f))
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Big("Nouvelle carte") { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L).state) }
                Big("Même carte", false) { play(Sim(s.state.city, System.nanoTime() % 1_000_000_007L, s.state.layout).state) }
            }
            Spacer(Modifier.height(10.dp))
            Big("Choisir une ville", false) { show(Panel.HOME) }
        }
    }
}
