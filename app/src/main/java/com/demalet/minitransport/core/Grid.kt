package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.math.*
import kotlin.random.Random

/** Les deux reseaux du quatrieme jeu : le courant passe au-dessus de l'eau, les tuyaux demandent un pont. */
enum class Flux { POWER, WATER }

/**
 * Noeuds du reseau. give : ce que la source produit ; power et water : ce que l'abonne consomme quand la pression vaut 1.
 * Le soleil ne donne que le jour, le vent varie ; la batterie et le chateau d'eau gardent le surplus.
 * Les deux reseaux se tiennent : la pompe tourne au courant, la centrale se refroidit a l'eau. Une panne passe de l'un a l'autre.
 */
enum class Knot(val give: Float, val power: Float, val water: Float) {
    HOUSE(0f, 1f, 1f), FACTORY(0f, 3f, 1f), FARM(0f, 1f, 3f),
    PLANT(9f, 0f, 1.5f), SOLAR(13f, 0f, 0f), WIND(11f, 0f, 0f), PUMP(9f, 1.5f, 0f),
    BATTERY(6f, 0f, 0f), TOWER(6f, 0f, 0f);
    val client get() = give == 0f
    val store get() = this == BATTERY || this == TOWER
    fun takes(f: Flux) = if (client || needs(f) > 0f) true else (this == PUMP || this == TOWER) == (f == Flux.WATER)
    fun needs(f: Flux) = if (f == Flux.POWER) power else water
}

/** Temps du lendemain, annonce la veille : chacun met un reseau different a l'epreuve. */
enum class Weather(val title: String) { CANICULE("Canicule"), FROID("Grand froid"), GRISAILLE("Grisaille"), ORAGE("Orage") }

@Serializable
class Node(val id: Int, val kind: Knot, val x: Float, val y: Float, val born: Float,
    /** Manque accumule, de 0 a 1 : a 1, la partie s'arrete. */
    var lack: Float = 0f, /** Reserve d'une batterie ou d'un chateau d'eau. */ var stock: Float = 0f,
    /** Un quartier servi grandit : 1, 2, puis 3. */
    var level: Int = 1) {
    val pos get() = V2(x, y)
    /** Part servie de chaque flux, et debit d'une source, au dernier calcul. */
    @Transient val served = floatArrayOf(1f, 1f)
    @Transient var output = 0f
    /** Regime d'une source : une pompe sans courant s'arrete, une centrale sans eau tombe au tiers, le tout en quelques secondes. */
    @Transient var run = 1f
    fun needs(f: Flux) = kind.needs(f) * (if (kind.client) Grid.GROWTH[(level - 1).coerceIn(0, 2)] else 1f)
}

@Serializable
class Wire(val a: Int, val b: Int, val flux: Flux, var twin: Boolean = false,
    /** Echauffement, de 0 a 1 ; a 1 la ligne disjoncte, et reste coupee off secondes. */
    var heat: Float = 0f, var off: Float = 0f, /** Coude : une part droite puis une part en biais, ou l'inverse. */ val bend: Boolean = false) {
    @Transient internal var len = 0
    @Transient internal var over = -1
    /** Debit signe, de a vers b. */
    @Transient var flow = 0f
    val cap get() = if (twin) Grid.CAP * 2.5f else Grid.CAP
    fun other(n: Int) = if (n == a) b else a
}

@Serializable
class GridState(
    val nodes: MutableList<Node> = mutableListOf(), val wires: MutableList<Wire> = mutableListOf(),
    /** Longueur de ligne en reserve, en troncons ; doublages ; ouvrages a poser. */
    var spans: Int = Grid.START, var twins: Int = 0, val spare: MutableList<Knot> = mutableListOf(),
    var nextNode: Float = 10f, var sold: Float = 0f,
    var weather: Weather? = null, /** Secondes avant le prochain eclair. */ var bolt: Float = 12f,
)

/** Moteur du jeu de l'eau et de l'electricite. Il ne connait ni les lignes ni les trains : seulement un terrain, une horloge et un etat. */
class Grid(val state: GridState, val land: Terrain, private val rng: () -> Random) {
    fun node(id: Int) = state.nodes.first { it.id == id }
    fun wire(a: Int, b: Int, f: Flux) = state.wires.firstOrNull { it.flux == f && (it.a == a && it.b == b || it.a == b && it.b == a) }
    fun line(w: Wire) = path(node(w.a).pos, node(w.b).pos, w.bend)
    fun spansUsed() = state.wires.sumOf { w -> if (w.len == 0) w.len = cost(node(w.a).pos, node(w.b).pos); w.len }
    fun spansFree() = state.spans - spansUsed()
    fun twinsFree() = state.twins - state.wires.count { it.twin }
    fun bridgesUsed() = state.wires.count { it.flux == Flux.WATER && wet(it) }
    private fun wet(w: Wire): Boolean { if (w.over < 0) w.over = if (wet(line(w))) 1 else 0; return w.over == 1 }
    private fun wet(p: List<V2>) = Track(p).samples(8f).any { land.water(it) }
    /** Aucun des deux coudes n'evite l'eau. */
    fun wet(a: V2, b: V2) = wet(path(a, b, false)) && wet(path(a, b, true))
    /** Le coude qui contourne les autres noeuds et, pour un tuyau, celui qui reste au sec. Un cable et un tuyau entre les memes noeuds vont cote a cote. */
    fun bend(a: Node, b: Node, f: Flux): Boolean {
        val dry = { k: Boolean -> f == Flux.POWER || !wet(path(a.pos, b.pos, k)) }
        wire(a.id, b.id, if (f == Flux.POWER) Flux.WATER else Flux.POWER)?.let { val k = if (it.a == a.id) it.bend else !it.bend; if (dry(k) || !dry(!k)) return k }
        fun room(k: Boolean): Float { val t = Track(path(a.pos, b.pos, k)); var d = 46f; for (n in state.nodes) if (n !== a && n !== b) d = min(d, t.dist(n.pos)); return d - if (dry(k)) 0f else 40f }
        return room(true) > room(false) + .5f
    }
    /** Branchements d'un noeud sur un reseau : trois pour un quartier, deux pour un ouvrage. C'est ce qui oblige a tracer. */
    fun ports(n: Node, f: Flux) = state.wires.count { it.flux == f && (it.a == n.id || it.b == n.id) }
    fun room(n: Node) = if (n.kind.client) PORTS else PORTS - 1
    private fun full(n: Node, f: Flux) = ports(n, f) >= room(n)

    /** Pourquoi ces deux noeuds ne peuvent pas etre relies ; null si tout va bien. */
    fun refusal(a: Node, b: Node, f: Flux, bridges: Int): String? = when {
        a.id == b.id || wire(a.id, b.id, f) != null -> ""
        !a.kind.takes(f) || !b.kind.takes(f) -> if (f == Flux.POWER) "Pas de courant ici" else "Pas d'eau ici"
        full(a, f) || full(b, f) -> "Plus de place"
        a.pos.dist(b.pos) > REACH -> "Trop loin"
        cost(a.pos, b.pos) > spansFree() -> "Plus de ligne"
        f == Flux.WATER && bridgesUsed() >= bridges && wet(path(a.pos, b.pos, bend(a, b, f))) -> "Plus de pont"
        else -> null
    }
    fun link(a: Int, b: Int, f: Flux, bridges: Int): Boolean {
        val p = node(a); val q = node(b); if (refusal(p, q, f, bridges) != null) return false
        state.wires += Wire(a, b, f, bend = bend(p, q, f)); solve(); return true
    }
    fun cut(w: Wire) { state.wires -= w; solve() }
    fun double(w: Wire): Boolean { if (w.twin || twinsFree() <= 0) return false; w.twin = true; solve(); return true }

    /** Un ouvrage se pose au sec et a l'ecart ; la pompe, elle, au bord de l'eau. */
    fun fits(k: Knot, q: V2): Boolean = q.x in 70f..WORLD_W - 70f && q.y in 70f..WORLD_H - 80f && !land.water(q, 26f) &&
        state.nodes.none { it.pos.dist(q) < GAP } && (k != Knot.PUMP || land.water(q, SHORE))
    fun place(k: Knot, q: V2, id: Int, time: Float): Node? {
        if (k !in state.spare || !fits(k, q)) return null
        state.spare -= k
        return Node(id, k, q.x, q.y, time).also { state.nodes += it }
    }

    /** Un quartier de plus, dans la partie ouverte de la carte et a portee du reseau. */
    fun grow(kind: Knot, id: Int, time: Float, open: Float, bridges: Int = 99, near: V2? = null, span: Float = 260f): Node? {
        val r = rng(); val laid = state.wires.map { Track(line(it)) }
        repeat(400) { n ->
            val c = near ?: land.center
            val q = if (near != null) c + V2(1f, 0f).rot(r.nextFloat() * 6.283f) * (GAP + r.nextFloat() * (span + n * .4f))
                else V2(c.x + (r.nextFloat() * 2 - 1) * 760f * open, c.y + (r.nextFloat() * 2 - 1) * 400f * open)
            val s = V2((q.x / STEP).roundToInt() * STEP, (q.y / STEP).roundToInt() * STEP)
            // Coins du haut : compteur et boutons.
            if (s.y < 170f && (s.x < 330f || s.x > 1180f)) return@repeat
            // Jamais sous une ligne deja posee, tant qu'il reste de la place ailleurs.
            if (n < 260 && laid.any { it.dist(s) < 40f }) return@repeat
            if (fits(kind, s) && (near != null || reachable(s, bridges))) return Node(id, kind, s.x, s.y, time).also { state.nodes += it }
        }
        return null
    }

    /** Un nouveau quartier est toujours a portee de ligne, et sans pont quand il n'en reste plus. */
    private fun reachable(q: V2, bridges: Int): Boolean {
        val near = state.nodes.filter { it.pos.dist(q) < REACH * .9f }
        return near.any { it.kind.takes(Flux.POWER) && !full(it, Flux.POWER) } && near.any { it.kind.takes(Flux.WATER) && !full(it, Flux.WATER) && (bridgesUsed() < bridges || !wet(it.pos, q)) }
    }

    /** Production d'une source a cette heure, avant le reseau. part : heure du jour, de 0 a 1. */
    fun supply(n: Node, time: Float, part: Float): Float = when (n.kind) {
        Knot.SOLAR -> n.kind.give * (if (state.weather == Weather.GRISAILLE) .3f else 1f) * max(0f, sin(((part - .05f) / .6f).coerceIn(0f, 1f) * PI.toFloat()))
        Knot.WIND -> n.kind.give * (if (state.weather == Weather.GRISAILLE) .45f else 1f) * (.62f + .38f * sin(time * .11f + n.id * 1.7f))
        else -> n.kind.give * n.run
    }
    /** Ce que le temps ajoute a la demande : la canicule tire l'eau, le froid tire le courant. */
    private fun sky(f: Flux) = if (state.weather == Weather.CANICULE && f == Flux.WATER || state.weather == Weather.FROID && f == Flux.POWER) 1.4f else 1f
    private fun want(n: Node, f: Flux) = if (n.kind.client) n.needs(f) * pressure * rush(f, part) * sky(f) else n.needs(f)
    /** Le matin on chauffe, le soir on allume ; l'eau coule surtout le matin. */
    fun rush(f: Flux, part: Float) = if (f == Flux.POWER) .8f + .4f * bump(part, .7f, .16f) + .15f * bump(part, .15f, .1f) else .85f + .35f * bump(part, .16f, .12f)
    private fun bump(x: Float, at: Float, w: Float) = exp(-((x - at) / w).pow(2))

    private var since = 1f; private var time = 0f; private var part = 0f; private var pressure = 1f
    /** Un pas : debits, reserves, manques. Rend l'energie et l'eau livrees, ou le noeud qui a cede. */
    fun step(dt: Float, now: Float, dayPart: Float, press: Float, free: Boolean): Node? {
        time = now; part = dayPart; pressure = press
        // Les debits changent lentement : dix calculs par seconde suffisent.
        since += dt; if (since >= .0999f) { since = 0f; solve() }; tripped.clear(); struck = null
        for (n in state.nodes) if (!n.kind.client && !n.kind.store) {
            val goal = if (n.kind == Knot.PUMP) n.served[0] else if (n.kind == Knot.PLANT) DRY + (1f - DRY) * n.served[1] else 1f
            n.run += (goal - n.run).coerceIn(-dt / LAG, dt / LAG)
        }
        if (!free) wear(dt)
        for (n in state.nodes) {
            if (n.kind.store) { n.stock = (n.stock - n.output * dt).coerceIn(0f, STOCK); continue }
            if (!n.kind.client) continue
            for (f in Flux.entries) state.sold += n.served[f.ordinal] * n.needs(f) * pressure * dt
            // Un nouvel abonne laisse le temps de le raccorder.
            if (free || now - n.born < GRACE) { n.lack = 0f; continue }
            val worst = min(n.served[0], n.served[1])
            n.lack = if (worst < .97f) n.lack + dt / (Sim.PATIENCE * 1.35f) * (1f - .55f * worst) else max(0f, n.lack - dt / (Sim.PATIENCE * .5f))
            if (n.lack >= 1f) { n.lack = 1f; return n }
        }
        return null
    }

    /** Noeuds que les sources d'un reseau atteignent. */
    fun reached(f: Flux): Set<Int> { val out = state.nodes.filter { !it.kind.client && it.kind.takes(f) && it.needs(f) == 0f }.map { it.id }.toHashSet(); val all = state.wires.filter { it.flux == f }
        var n = -1; while (n != out.size) { n = out.size; for (w in all) if (w.a in out || w.b in out) { out += w.a; out += w.b } }; return out.filter { id -> all.any { it.a == id || it.b == id } }.toSet() }
    /** Lignes qui viennent de sauter, a ce pas. */
    val tripped = ArrayList<Wire>()
    /** Celle que la foudre a frappee. */
    var struck: Wire? = null; private set
    /** Une ligne pleine chauffe et finit par disjoncter : sa charge se reporte sur les autres, qui chauffent a leur tour. L'orage en frappe au hasard. */
    private fun wear(dt: Float) {
        for (w in state.wires) {
            if (w.off > 0f) { w.off -= dt; if (w.off <= 0f) { w.off = 0f; w.heat = .3f }; continue }
            w.heat = if (abs(w.flow) > w.cap * HOT) w.heat + dt / HEAT else max(0f, w.heat - dt / COOL)
            if (w.heat >= 1f) trip(w, OFF)
        }
        if (state.weather == Weather.ORAGE) { state.bolt -= dt; if (state.bolt <= 0f) { state.bolt = 9f + rng().nextFloat() * 8f; state.wires.filter { it.flux == Flux.POWER && !it.twin && it.off <= 0f }.randomOrNull(rng())?.let { trip(it, OFF * .7f); struck = it } } }
        if (tripped.isNotEmpty()) solve()
    }
    private fun trip(w: Wire, time: Float) { w.heat = 1f; w.off = time; tripped += w }
    /** Le joueur reenclenche une ligne sautee : elle repart, encore chaude. */
    fun reset(w: Wire) { if (w.off > 0f) { w.off = 0f; w.heat = .45f; solve() } }

    /** Repartit les deux flux : chaque reseau est un flot maximal, servi d'abord au plus pres. */
    fun solve() { for (f in Flux.entries) solve(f) }
    private fun solve(f: Flux) {
        val all = state.nodes.filter { it.kind.takes(f) }; val n = all.size
        val at = HashMap<Int, Int>(); all.forEachIndexed { i, x -> at[x.id] = i }
        for (w in state.wires) if (w.flux == f) w.flow = 0f
        val wires = state.wires.filter { it.flux == f && it.off <= 0f && it.a in at && it.b in at }
        val links = Array(n) { ArrayList<Wire>(4) }; for (w in wires) { links[at.getValue(w.a)] += w; links[at.getValue(w.b)] += w }
        val left = FloatArray(n) { i -> all[i].let { if (it.kind.client || it.kind.store) 0f else supply(it, time, part) } }
        val want = FloatArray(n) { i -> want(all[i], f) }
        // D'abord sans remplir aucune ligne a ras bord ; le reste passe ensuite, et chauffe.
        var ease = EASE
        val got = FloatArray(n); val out = FloatArray(n)
        val from = arrayOfNulls<Wire>(n); val seen = IntArray(n); var mark = 0; val queue = IntArray(n)
        /** Pousse du debit de la source s vers ce qui manque encore ; rend faux quand plus rien ne passe. */
        fun push(s: Int, need: (Int) -> Float, take: (Int, Float) -> Unit, avail: Float): Float {
            mark++; var h = 0; var t = 0; queue[t++] = s; seen[s] = mark; from[s] = null
            while (h < t) {
                val i = queue[h++]
                if (i != s && need(i) > EPS) {
                    var q = min(avail, need(i)); var k = i
                    while (k != s) { val w = from[k]!!; val dir = if (at[w.b] == k) 1f else -1f; q = min(q, w.cap * ease - w.flow * dir); k = at.getValue(w.other(all[k].id)) }
                    k = i; while (k != s) { val w = from[k]!!; w.flow += if (at[w.b] == k) q else -q; k = at.getValue(w.other(all[k].id)) }
                    take(i, q); return q
                }
                for (w in links[i]) { val j = at.getValue(w.other(all[i].id)); if (seen[j] != mark && w.cap * ease - w.flow * (if (at[w.b] == j) 1f else -1f) > EPS) { seen[j] = mark; from[j] = w; queue[t++] = j } }
            }
            return 0f
        }
        fun drain(pool: FloatArray, need: (Int) -> Float, take: (Int, Float) -> Unit) {
            // Les sources servent a tour de role, par petites parts : aucune ne s'epuise pour les autres.
            var live = true
            while (live) { live = false; for (s in 0 until n) if (pool[s] > EPS) { val q = push(s, need, take, min(pool[s], SLICE)); if (q > 0f) { pool[s] -= q; out[s] += q; live = true } } }
        }
        val short = { i: Int -> want[i] - got[i] }; val fill = { i: Int, q: Float -> got[i] += q }
        drain(left, short, fill); ease = 1f; drain(left, short, fill); ease = EASE
        // Ce qui manque encore vient des reserves ; ce qui reste les remplit.
        val held = FloatArray(n) { i -> all[i].let { if (it.kind.store && it.stock > .5f) it.kind.give else 0f } }
        drain(held, short, fill); ease = 1f; drain(held, short, fill); ease = EASE
        val room = FloatArray(n) { i -> all[i].let { if (it.kind.store && out[i] <= 0f && it.stock < STOCK - .5f) it.kind.give else 0f } }
        drain(left, { room[it] }, { i, q -> room[i] -= q; out[i] -= q })
        for (i in 0 until n) { if (!all[i].kind.client && (all[i].kind.needs(f) == 0f)) all[i].output = out[i]; all[i].served[f.ordinal] = if (want[i] < EPS) 1f else (got[i] / want[i]).coerceIn(0f, 1f) }
    }

    companion object {
        /** Debit d'une ligne simple, portee d'une ligne, longueur d'un troncon, reserve de depart. */
        const val CAP = 7f
        const val REACH = 380f
        const val SPAN = 60f
        const val START = 44
        /** Longueur recue chaque soir, dans la premiere ville et dans la derniere ; et celle du renfort. */
        const val DAILY = 26
        const val DAILY_HARD = 21
        const val BONUS = 20
        const val PORTS = 3
        const val GAP = 92f
        const val STEP = 20f
        const val SHORE = 72f
        const val STOCK = 160f
        const val GRACE = 24f
        const val MAX = 34
        /** Unites livrees pour un point au compteur. */
        const val POINT = 26f
        /** Une source sans son autre reseau : ce qu'il lui reste, et le temps qu'elle met a changer de regime. */
        const val DRY = .35f
        const val LAG = 5f
        /** Part du debit que l'on remplit d'abord ; au-dela de HOT la ligne chauffe, en HEAT secondes ; coupee OFF secondes. */
        const val EASE = .86f
        const val HOT = .9f
        const val HEAT = 16f
        const val COOL = 10f
        const val OFF = 14f
        val GROWTH = floatArrayOf(1f, 1.6f, 2.3f)
        private const val EPS = .01f
        private const val SLICE = 1.5f
        fun cost(a: V2, b: V2): Int { val x = abs(a.x - b.x); val y = abs(a.y - b.y); return max(1, ceil((max(x, y) - min(x, y) + min(x, y) * 1.4142f) / SPAN - .05f).toInt()) }
        /** Trace du plan : une part droite, une part a 45 degres ; bend les echange. */
        fun path(a: V2, b: V2, bend: Boolean = false): List<V2> {
            val d = b - a; val k = min(abs(d.x), abs(d.y)); if (k < 1f || abs(abs(d.x) - abs(d.y)) < 1f) return listOf(a, b)
            val slant = V2(k * sign(d.x), k * sign(d.y))
            return listOf(a, if (bend) a + slant else b - slant, b)
        }
    }
}
