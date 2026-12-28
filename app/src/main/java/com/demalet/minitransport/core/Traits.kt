package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Ce que les rues d'une ville ont de particulier, a partir du deuxieme jour. Paris n'a rien : on y apprend. */
enum class Trait(val title: String, val boon: String) {
    VELO("Vélos", "Pour un trajet court, on prend son vélo : jamais dans les bouchons"),
    LEVIS("Ponts levants", "Un navire passe : les ponts se lèvent, les autoroutes non"),
    PENTE("Rues en pente", "Les rues grimpent les collines sans tunnel, mais lentement"),
    NEIGE("Neige", "Le soir, les rues peu passantes s'enneigent ; les autoroutes restent dégagées"),
    CARAVANE("Caravane", "Elle coupe les rues sur son passage ; les autoroutes sautent par-dessus"),
    MOUSSON("Mousson", "Quand il pleut, les rues près de l'eau s'inondent ; ponts et autoroutes restent au sec"),
    TAXI("Taxis", "Relie leur garage : ils servent toutes les couleurs"),
    FETE("Fête", "Chaque soir, un lieu en fête attire la foule ; chaque visite y compte double"),
    VACHE("Vaches sacrées", "Une vache se couche au carrefour : touche-la, elle s'en va"),
    CHAT("Chats", "Souvent deux à la fois, leur sieste est courte : patiente, ou touche-les"),
    POINTE("Heure de pointe", "Matin et soir, une couleur demande bien plus ; l'icône l'annonce"),
}
/** Villes ou l'on roule a gauche. */
val KEEP_LEFT = setOf("londres", "jaipur", "bangkok", "osaka", "tokyo", "hongkong", "sydney")
val TRAITS = mapOf("bordeaux" to Trait.VELO, "londres" to Trait.LEVIS, "lyon" to Trait.PENTE, "geneve" to Trait.NEIGE, "budapest" to Trait.FETE, "montreal" to Trait.NEIGE,
    "berlin" to Trait.VELO, "newyork" to Trait.TAXI, "lasvegas" to Trait.FETE, "lecaire" to Trait.CARAVANE, "jaipur" to Trait.VACHE, "bangkok" to Trait.MOUSSON,
    "rome" to Trait.CHAT, "sydney" to Trait.POINTE, "rio" to Trait.FETE, "sanfrancisco" to Trait.PENTE, "osaka" to Trait.POINTE, "petersbourg" to Trait.LEVIS, "istanbul" to Trait.CHAT, "tokyo" to Trait.POINTE, "hongkong" to Trait.TAXI)

/** Couleur d'un garage de taxis : aucune, donc toutes. */
const val CAB = 90

/** Une bete qui vient se coucher a un carrefour. t : depuis qu'elle marche ; up : quand elle s'est relevee, ou -1. */
@Serializable
class Beast(val id: Int, val node: Int, val from: Float, var t: Float = 0f, var up: Float = -1f, /** Repart d'ou elle vient. */ var back: Boolean = false)

/** Ou en est ce que la ville a de particulier ; se garde avec la partie. */
@Serializable
class Habit(
    /** Ville rejouee : rien n'arrive, seules restent les rues telles qu'elles sont. */ val still: Boolean = false,
    /** Neige par troncon, de 0 a 1. */ val cover: MutableMap<Int, Float> = mutableMapOf(),
    /** Pluie ou neige qui tombe, eau dans les rues. */ var fall: Float = 0f, var flood: Float = 0f,
    /** Navire ou caravane : sa route, la distance de sa tete, -1 si personne ne passe ; delai avant le prochain passage. */
    var path: List<Float> = emptyList(), var s: Float = -1f, var wait: Float = 8f, var halt: Float = 0f,
    val beasts: MutableList<Beast> = mutableListOf(),
    /** Batiment en fete ; couleur de l'heure de pointe, et celle qui vient. */
    var shop: Int = -1, var color: Int = -1, var next: Int = -1,
)

/** Allure d'une rue d'un carreau a son voisin, selon le sens. */
interface Pull { fun ready(); fun at(a: Int, b: Int): Float }
/** Ce qui barre une rue pour un moment. */
interface Gate { /** Ce troncon ne laisse plus entrer. */ fun shut(a: Int, b: Int): Boolean; /** Quelqu'un occupe ce carrefour. */ fun held(c: Int): Boolean }

/** Le caractere d'une ville dans le jeu de routes : ce qui ralentit une rue, la barre, ou attire la foule. */
class Manners(private val s: Sim, private val net: Roads, val kind: Trait, val q: Habit) : Pull, Gate {
    private val g get() = s.state
    val awake get() = !q.still && g.day >= 1
    /** Change quand une allure change. */
    var mood = 0; private set
    private val rates = FloatArray(4096 * 8) { 1f }
    private fun slot(a: Int, b: Int): Int { val d = b - a; return a * 8 + when (d) { 1 -> 0; 65 -> 1; 64 -> 2; 63 -> 3; -1 -> 4; -65 -> 5; -64 -> 6; else -> 7 } }
    /** Les rues grimpent les collines sans tunnel. */
    val climbs get() = kind == Trait.PENTE && (q.still || g.day >= 1)
    /** Se branche sur le reseau. */
    fun plug() { if (kind == Trait.PENTE || kind == Trait.NEIGE || kind == Trait.MOUSSON) net.pull = this; if (kind == Trait.LEVIS || kind == Trait.CARAVANE || kind == Trait.VACHE || kind == Trait.CHAT) net.gate = this; if (climbs) net.bore(g.tunnels) }
    private var seen = -1; private var tick = 0f; private var level = -1
    /** Rues au bord de l'eau, sauf les ponts. */
    var low: Set<Int> = emptySet(); private set
    override fun ready() { if (seen != net.version) { seen = net.version; chart(); rate() } }
    override fun at(a: Int, b: Int) = rates[slot(a, b)]

    private fun chart() {
        if (kind == Trait.MOUSSON) low = g.roads.filterTo(HashSet()) { k -> k !in net.wet && Cell.ends(k).let { (a, b) -> s.land.water((Cell.pos(a) + Cell.pos(b)) * .5f, SHORE) } }
        if (kind == Trait.NEIGE) q.cover.keys.retainAll(g.roads.toHashSet())
        spans = null
    }
    private fun rate() {
        for (k in g.roads) { val (a, b) = Cell.ends(k); val v = pace(k); rates[slot(a, b)] = v; rates[slot(b, a)] = v }
        net.stir()
    }
    /** Allure d'une rue, 1 quand rien ne la gene. */
    fun pace(k: Int) = when (kind) {
        Trait.PENTE -> if (k in net.climbs) STEEP else 1f
        Trait.NEIGE -> lerp(1f, SNOWED, q.cover[k] ?: 0f)
        Trait.MOUSSON -> if (k in low) lerp(1f, FLOODED, q.flood) else 1f
        else -> 1f
    }

    // ---------------------------------------------------------------- le temps qui passe
    fun step(dt: Float) {
        if (climbs) net.bore(g.tunnels)
        ready(); if (!awake) return
        when (kind) {
            Trait.NEIGE -> snow(dt)
            Trait.MOUSSON -> rain(dt)
            Trait.LEVIS, Trait.CARAVANE -> parade(dt)
            Trait.VACHE, Trait.CHAT -> herd(dt)
            Trait.FETE -> { val on = s.dayPart > DUSK; if (on && q.shop < 0) pick()?.let { q.shop = it.id; s.events += Event.Festive(it.id, it.body.x) } else if (!on) q.shop = -1 }
            Trait.POINTE -> peak()
            Trait.TAXI -> if (g.houses.count { it.color == CAB } < 1 + (g.day - 1) / 3 && g.houses.count { it.color == CAB } < 3) { q.wait -= dt; if (q.wait <= 0f) { q.wait = 6f; s.garage() } }
            Trait.VELO -> for (h in g.houses) if (g.cars.none { it.bike && it.home == h.id }) g.cars += Car(g.nextId++, h.id, timer = 1f, bike = true)
            Trait.PENTE -> Unit
        }
    }

    private fun snow(dt: Float) {
        q.fall = (q.fall + if (s.dayPart > SNOWFALL) dt / 3f else -dt / 3f).coerceIn(0f, 1f)
        for (c in g.cars) if (!c.stopped && c.i + 1 < c.way.size) { val k = Cell.key(c.way[c.i], c.way[c.i + 1]); val v = q.cover[k] ?: continue; val w = v - dt * 1.7f; if (w <= 0f) q.cover -= k else q.cover[k] = w }
        tick -= dt; if (tick > 0f) return; tick = .5f
        if (q.fall > .3f) for (k in g.roads) q.cover[k] = min(1f, (q.cover[k] ?: 0f) + .5f / FILL)
        else if (q.cover.isNotEmpty()) { val i = q.cover.entries.iterator(); while (i.hasNext()) { val e = i.next(); val w = e.value - .5f / MELT; if (w <= 0f) i.remove() else e.setValue(w) } }
        // Les trajets ne se recalculent que si une rue a vraiment change.
        var h = 7; for (k in g.roads) h = h * 31 + ((q.cover[k] ?: 0f) * 4f).toInt()
        if (h != level) { level = h; mood++; rate() }
    }

    private fun rain(dt: Float) {
        q.fall = (q.fall + if (s.dayPart in RAIN) dt / 3f else -dt / 3f).coerceIn(0f, 1f)
        q.flood = (q.flood + if (q.fall > .5f) dt / 9f else -dt / 14f).coerceIn(0f, 1f)
        val h = (q.flood * 8f).toInt(); if (h != level) { level = h; mood++; rate() }
    }

    private fun pick(): Shop? = g.shops.filter { b -> g.houses.any { it.color == b.color && net.length(it.cell, b.cell) < 1e8f } }.ifEmpty { null }?.random(s.dice())
    private fun peak() {
        fun other(c: Int) = g.shops.map { it.color }.distinct().filter { it != c }.ifEmpty { listOf(c) }.random(s.dice())
        if (g.shops.isEmpty()) return; if (q.next < 0) q.next = other(-1)
        val on = s.dayPart in MORNING || s.dayPart in EVENING
        if (on && q.color < 0) { q.color = q.next; s.events += Event.Peak(q.color) } else if (!on && q.color >= 0) { q.next = other(q.color); q.color = -1 }
    }
    /** Ce que la ville ajoute ou retire a la demande d'un batiment. */
    fun appetite(b: Shop): Float {
        if (!awake || q.shop < 0 && q.color < 0) return 1f
        // La foule grossit de jour en jour ; ailleurs, c'est plus calme pendant ce temps.
        val z = ((g.day - 1) / 6f).coerceIn(0f, 1f)
        return if (q.shop == b.id) lerp(1.35f, 1.9f, z) else { val k = max(s.swell(MORNING), s.swell(EVENING)); if (q.color >= 0) lerp(1f, if (q.color == b.color) lerp(1.3f, 1.8f, z) else .78f, k) else .78f }
    }
    /** Une visite y compte double. */
    fun double(b: Shop) = q.shop == b.id

    // ---------------------------------------------------------------- navires et caravanes
    /** Rues que la route du moment croise, d'un seul tenant : ou elles commencent et finissent le long de cette route. */
    class Span(val keys: Set<Int>, val lo: Float, val hi: Float, /** Avance qu'il faut pour que les voitures engagees sortent. */ val early: Float = 0f, /** Ou la route le coupe, dans quel sens il court, et demi-longueur qui s'ouvre. */ val mid: V2 = V2(0f, 0f), val way: V2 = V2(1f, 0f), val half: Float = 0f)
    private var spans: List<Span>? = null
    private var routed: List<Float> = emptyList(); private var way: Track? = null
    /** Route du navire ou de la caravane en chemin. */
    val route: Track? get() { if (q.s < 0f) return null; if (routed !== q.path) { routed = q.path; way = Track(q.path.chunked(2).map { V2(it[0], it[1]) }); spans = null }; return way }
    fun crossed(): List<Span> = spans ?: route?.let { t -> (if (kind == Trait.LEVIS) bridges(t) else streets(t)).also { spans = it } } ?: emptyList()

    /** Ponts entiers au-dessus de cette riviere. */
    private fun bridges(t: Track): List<Span> {
        val left = net.wet.toMutableSet(); val out = ArrayList<Span>()
        while (left.isNotEmpty()) {
            val run = arrayListOf(left.first().also { left -= it }); var i = 0
            while (i < run.size) for (c in Cell.ends(run[i++]).toList()) for (n in net.around(c)) Cell.key(c, n).let { if (left.remove(it)) run += it }
            // Seule la partie au-dessus du milieu de l'eau dit ou le navire passe.
            val at = run.flatMap { k -> val (a, b) = Cell.ends(k); val p = Cell.pos(a); val r = Cell.pos(b); (0..4).map { p + (r - p) * (it / 4f) } }.mapNotNull { p -> t.near(p).takeIf { t.at(it).dist(p) < 16f } }
            if (at.isEmpty()) continue
            // Le tablier s'ouvre la ou le navire passe, sur ce qu'il reste de pont de part et d'autre.
            val (k, mid) = run.flatMap { k -> val (a, b) = Cell.ends(k); val p = Cell.pos(a); val r = Cell.pos(b); (0..20).map { k to p + (r - p) * (it / 20f) } }.minBy { (_, p) -> t.at(t.near(p)).dist(p) }
            val (a, b) = Cell.ends(k); val way = (Cell.pos(b) - Cell.pos(a)).unit()
            fun room(d: V2): Float { var m = 0f; while (m < 32f && s.land.water(mid + d * (m + 3f), 1f)) m += 2f; return m }
            // Un pont coude ne s'ouvre pas au-dela de son coude.
            fun bend(n: Int) = if (net.around(n).any { Cell.key(n, it) in run && Cell.key(n, it) != k && net.lead(n, it).let { e -> abs(e.x * way.y - e.y * way.x) } > .1f }) mid.dist(Cell.pos(n)) else 99f
            val half = minOf(30f, room(way), room(way * -1f)).let { min(it, min(bend(a), bend(b))) }.coerceAtLeast(12f)
            out += Span(run.toHashSet(), at.min(), at.max(), SPEED.getValue(kind) * (.6f + run.size * 50f / Roads.SPEED), mid, way, half)
        }
        return out
    }
    private fun streets(t: Track) = g.roads.filter { it !in net.wet && it !in net.dug }.mapNotNull { k ->
        val (a, b) = Cell.ends(k); val p = Cell.pos(a); val r = Cell.pos(b); val at = (0..8).map { p + (r - p) * (it / 8f) }.minBy { x -> t.at(t.near(x)).dist(x) }; val m = t.near(at)
        if (t.at(m).dist(at) < 7f) Span(setOf(k), m, m) else null }

    private fun parade(dt: Float) {
        val t = route
        if (t != null) {
            // Il attend que les voitures engagees soient passees, mais pas toujours.
            val near = crossed().firstOrNull { o -> if (kind == Trait.LEVIS) q.s in o.lo - 116f..o.lo - 104f else q.s in o.lo - 26f..o.lo - 14f }
            if (near != null && q.halt < 9f && g.cars.any { c -> !c.stopped && c.i + 1 < c.way.size && Cell.key(c.way[c.i], c.way[c.i + 1]) in near.keys && (kind == Trait.LEVIS || net.place(c).first.dist(t.at(near.lo)) < 26f) }) { q.halt += dt; return }
            if (near == null) q.halt = 0f
            q.s += dt * SPEED.getValue(kind); if (q.s > t.length + tail) { q.s = -1f; q.wait = max(9f, 26f - 2f * g.day) * (.8f + s.dice().nextFloat() * .5f) } else return }
        q.wait -= dt; if (q.wait > 0f || g.roads.size < 6) return
        q.wait = 6f; val p = (if (kind == Trait.LEVIS) river() else desert()) ?: return
        q.path = p.flatMap { listOf(it.x, it.y) }; q.s = 0f
        s.events += Event.Passing(kind, p.first().x.coerceIn(0f, WORLD_W))
    }
    /** Du bord de la carte a l'autre, au milieu de la riviere aux ponts les plus nombreux. */
    private fun river(): List<V2>? {
        val r = s.dice(); fun near(p: V2) = p.x in -EDGE..WORLD_W + EDGE && p.y in -EDGE..WORLD_H + EDGE
        val all = s.land.rivers.filter { it.width >= 38f }.mapNotNull { v -> Track(v.pts).samples(14f).let { l -> val i = l.indexOfFirst(::near); val j = l.indexOfLast(::near); if (j - i > 30) l.subList(i, j + 1) else null } }
        val best = all.maxByOrNull { l -> val t = Track(l); bridges(t).size * 1000f + t.length * .1f } ?: return null
        return if (r.nextBoolean()) best else best.reversed()
    }
    /** Une ligne droite dans l'un des huit sens du plan, qui coupe des rues sans marcher sur une maison ni dans l'eau. */
    private fun desert(): List<V2>? {
        val r = s.dice(); var best: List<V2>? = null; var top = 0f
        repeat(50) {
            val k = g.roads.random(r); val (a, b) = Cell.ends(k); val m = (Cell.pos(a) + Cell.pos(b)) * .5f; val d = V2(1f, 0f).rot(r.nextInt(8) * PI.toFloat() / 4)
            fun edge(e: V2): V2 { var p = m; while (p.x in -EDGE..WORLD_W + EDGE && p.y in -EDGE..WORLD_H + EDGE) p += e * 10f; return p }
            val p = edge(d * -1f); val z = edge(d); val t = Track(listOf(p, z))
            val cut = streets(t).size; val bad = t.samples(20f).count { x -> x.x in 0f..WORLD_W && x.y in 0f..WORLD_H && (s.land.water(x, 6f) || s.land.hill(x)) } * .7f +
                g.houses.count { t.at(t.near(it.pos)).dist(it.pos) < 24f } * 6f + g.shops.count { t.at(t.near(it.body)).dist(it.body) < 58f } * 9f
            val v = min(cut, 5) * 2f - max(0, cut - 6) * 1.5f - bad
            if (v > top) { top = v; best = listOf(p, z) }
        }
        return best
    }
    /** Longueur de ce qui passe, derriere sa tete. */
    val tail get() = if (kind == Trait.LEVIS) 34f else PACE * (CAMELS - 1)
    /** Ce pont est leve de tant, de 0 a 1. */
    fun raised(o: Span): Float { if (kind != Trait.LEVIS || q.s < 0f) return 0f
        fun soft(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        return min(soft((q.s - o.lo + 104f) / 38f), 1f - soft((q.s - o.hi - 46f) / 38f)) }
    /** Ses barrieres sont baissees. */
    fun barred(o: Span) = q.s >= 0f && closed(o)
    /** Navire en route : ou il est, et son cap, lisse. */
    fun sail(): Pair<V2, V2>? { val t = route ?: return null; if (kind != Trait.LEVIS) return null; return t.at(q.s) to (t.at(min(t.length, q.s + 24f)) - t.at(max(0f, q.s - 24f))).unit() }
    private fun closed(o: Span) = if (kind == Trait.LEVIS) q.s > o.lo - 108f - o.early && q.s < o.hi + 80f else q.s > o.lo - 30f && q.s - tail < o.hi + 12f
    override fun shut(a: Int, b: Int): Boolean { if (q.s < 0f || kind != Trait.LEVIS && kind != Trait.CARAVANE) return false; val k = Cell.key(a, b); for (o in crossed()) if (k in o.keys && closed(o)) return true; return false }

    // ---------------------------------------------------------------- betes
    /** Les chats : plus nombreux, moins longtemps, et aussi aux carrefours tranquilles. */
    private val feline get() = kind == Trait.CHAT
    private val nap get() = if (feline) DOZE else REST
    private fun herd(dt: Float) {
        for (b in q.beasts) { // Elle laisse sortir les voitures deja sur le carrefour.
            if (b.up < 0f && b.t < WALK && beast(b).first.dist(Cell.pos(b.node)) in 24f..40f && g.cars.any { !it.stopped && net.place(it).first.dist(Cell.pos(b.node)) < 17f }) continue
            b.t += dt; if (b.up < 0f && (b.t > WALK + nap || !net.touches(b.node))) b.up = b.t }
        q.beasts.removeAll { it.up >= 0f && it.t - it.up > WALK * min(1f, (if (it.back) it.up / WALK else 1f)) }
        q.wait -= dt; if (q.wait > 0f || q.beasts.size >= min(3, 1 + g.day / 4) + (if (feline) 1 else 0)) return
        val r = s.dice(); val load = HashMap<Int, Int>()
        for (c in g.cars) if (!c.stopped && !c.bike) for (i in c.i + 1 until c.way.size - 1) load.merge(c.way[i], 1, Int::plus)
        val spot = load.entries.filter { (c, _) -> net.meets(c) && c !in net.dead && !net.landing(c) && !net.round(c) && net.around(c).none { Cell.key(c, it) in net.wet || Cell.key(c, it) in net.dug } && q.beasts.none { it.node == c } }
            .sortedByDescending { it.value }.take(if (feline) 9 else 4).ifEmpty { q.wait = 3f; return }.random(r).key
        // Elle arrive par un cote sans rue.
        val o = Cell.pos(spot); val way = (0..7).map { it * PI.toFloat() / 4 + .39f }.maxBy { a -> val d = V2(1f, 0f).rot(a); (if (s.land.water(o + d * 90f, 4f)) -4f else 0f) - net.around(spot).maxOf { n -> net.lead(spot, n).let { it.x * d.x + it.y * d.y } } + r.nextFloat() * .3f }
        q.beasts += Beast(g.nextId++, spot, way); q.wait = max(10f, 24f - g.day) * (.8f + r.nextFloat() * .5f) * (if (feline) .55f else 1f)
        s.events += Event.Passing(kind, o.x)
    }
    /** Ou est la bete, son cap, et a quel point elle est couchee. */
    fun beast(b: Beast): Triple<V2, V2, Float> {
        val o = Cell.pos(b.node); val d = V2(1f, 0f).rot(b.from)
        if (b.up < 0f) { val k = (b.t / WALK).coerceIn(0f, 1f); return Triple(o + d * (FAR * (1f - k)), d * -1f, ((b.t - WALK) / .6f).coerceIn(0f, 1f)) }
        // Chassee en chemin, elle fait demi-tour ; sinon elle continue tout droit.
        val k = (b.t - b.up) / WALK; val at = 1f - min(1f, b.up / WALK)
        return if (b.back) Triple(o + d * (FAR * (at + k)), d, 0f) else Triple(o - d * (FAR * k * 1.15f), d * -1f, (1f - k * WALK / .5f).coerceIn(0f, 1f))
    }
    /** Les voitures s'arretent des qu'elle approche ; celles deja engagees ont le temps de sortir. */
    override fun held(c: Int): Boolean { for (b in q.beasts) if (b.node == c && beast(b).first.dist(Cell.pos(c)) < (if (b.up < 0f) 46f else 20f)) return true; return false }
    /** On la touche : elle se releve et s'en va. */
    fun shoo(p: V2, reach: Float): Boolean {
        val b = q.beasts.filter { it.up < 0f }.minByOrNull { beast(it).first.dist(p) }?.takeIf { beast(it).first.dist(p) < reach } ?: return false
        b.up = b.t; b.back = b.t < WALK; s.events += Event.Shooed(kind, beast(b).first.x, b.id); return true
    }

    companion object {
        /** Allures d'une rue en pente, enneigee, inondee. */
        const val STEEP = .5f; const val SNOWED = .42f; const val FLOODED = .38f
        /** Secondes pour qu'une rue vide s'enneige, puis fonde. */
        const val FILL = 11f; const val MELT = 16f
        /** Distance a l'eau des rues inondables. */ const val SHORE = 62f
        const val SNOWFALL = .55f; val RAIN = .28f..(.6f); const val DUSK = .5f; val MORNING = .08f..(.34f); val EVENING = .58f..(.84f)
        /** Marche d'une bete jusqu'a son carrefour, sa sieste, et la distance qu'elle parcourt. */
        const val WALK = 4.5f; const val REST = 24f; const val DOZE = 9f; const val FAR = 105f
        const val CAMELS = 5; /** D'un chameau au suivant. */ const val PACE = 23f; private const val EDGE = 160f
        private val SPEED = mapOf(Trait.LEVIS to 46f, Trait.CARAVANE to 34f)
    }
}
