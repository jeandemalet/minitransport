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
 */
enum class Knot(val give: Float, val power: Float, val water: Float) {
    HOUSE(0f, 1f, 1f), FACTORY(0f, 3f, 1f), FARM(0f, 1f, 3f),
    PLANT(9f, 0f, 0f), SOLAR(13f, 0f, 0f), WIND(11f, 0f, 0f), PUMP(9f, 0f, 0f),
    BATTERY(6f, 0f, 0f), TOWER(6f, 0f, 0f);
    val client get() = give == 0f
    val store get() = this == BATTERY || this == TOWER
    fun takes(f: Flux) = if (client) true else (this == PUMP || this == TOWER) == (f == Flux.WATER)
    fun needs(f: Flux) = if (f == Flux.POWER) power else water
}

@Serializable
class Node(val id: Int, val kind: Knot, val x: Float, val y: Float, val born: Float,
    /** Manque accumule, de 0 a 1 : a 1, la partie s'arrete. */
    var lack: Float = 0f, /** Reserve d'une batterie ou d'un chateau d'eau. */ var stock: Float = 0f) {
    val pos get() = V2(x, y)
    /** Part servie de chaque flux, et debit d'une source, au dernier calcul. */
    @Transient val served = floatArrayOf(1f, 1f)
    @Transient var output = 0f
}

@Serializable
class Wire(val a: Int, val b: Int, val flux: Flux, var twin: Boolean = false) {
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
)

/** Moteur du jeu de l'eau et de l'electricite. Il ne connait ni les lignes ni les trains : seulement un terrain, une horloge et un etat. */
class Grid(val state: GridState, val land: Terrain, private val rng: () -> Random) {
    fun node(id: Int) = state.nodes.first { it.id == id }
    fun wire(a: Int, b: Int, f: Flux) = state.wires.firstOrNull { it.flux == f && (it.a == a && it.b == b || it.a == b && it.b == a) }
    fun spansUsed() = state.wires.sumOf { cost(node(it.a).pos, node(it.b).pos) }
    fun spansFree() = state.spans - spansUsed()
    fun twinsFree() = state.twins - state.wires.count { it.twin }
    fun bridgesUsed() = state.wires.count { it.flux == Flux.WATER && wet(node(it.a).pos, node(it.b).pos) }
    fun wet(a: V2, b: V2): Boolean { val p = path(a, b, Flux.WATER); val t = Track(p); return t.samples(8f).any { land.water(it) } }

    /** Pourquoi ces deux noeuds ne peuvent pas etre relies ; null si tout va bien. */
    fun refusal(a: Node, b: Node, f: Flux, bridges: Int): String? = when {
        a.id == b.id || wire(a.id, b.id, f) != null -> ""
        !a.kind.takes(f) || !b.kind.takes(f) -> if (f == Flux.POWER) "Pas de courant ici" else "Pas d'eau ici"
        a.pos.dist(b.pos) > REACH -> "Trop loin"
        cost(a.pos, b.pos) > spansFree() -> "Plus de ligne"
        f == Flux.WATER && bridgesUsed() >= bridges && wet(a.pos, b.pos) -> "Plus de pont"
        else -> null
    }
    fun link(a: Int, b: Int, f: Flux, bridges: Int): Boolean {
        if (refusal(node(a), node(b), f, bridges) != null) return false
        state.wires += Wire(a, b, f); solve(); return true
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
        val r = rng()
        repeat(400) { n ->
            val c = near ?: land.center
            val q = if (near != null) c + V2(1f, 0f).rot(r.nextFloat() * 6.283f) * (GAP + r.nextFloat() * (span + n * .4f))
                else V2(c.x + (r.nextFloat() * 2 - 1) * 760f * open, c.y + (r.nextFloat() * 2 - 1) * 400f * open)
            val s = V2((q.x / STEP).roundToInt() * STEP, (q.y / STEP).roundToInt() * STEP)
            // Coins du haut : compteur et boutons.
            if (s.y < 170f && (s.x < 330f || s.x > 1180f)) return@repeat
            if (fits(kind, s) && (near != null || reachable(s, bridges))) return Node(id, kind, s.x, s.y, time).also { state.nodes += it }
        }
        return null
    }

    /** Un nouveau quartier est toujours a portee de ligne, et sans pont quand il n'en reste plus. */
    private fun reachable(q: V2, bridges: Int): Boolean { val near = state.nodes.filter { it.pos.dist(q) < REACH * .9f }; return near.isNotEmpty() && (bridgesUsed() < bridges || near.any { it.kind.takes(Flux.WATER) && !wet(it.pos, q) }) }

    /** Production d'une source a cette heure, avant le reseau. part : heure du jour, de 0 a 1. */
    fun supply(n: Node, time: Float, part: Float): Float = when (n.kind) {
        Knot.SOLAR -> n.kind.give * max(0f, sin(((part - .05f) / .6f).coerceIn(0f, 1f) * PI.toFloat()))
        Knot.WIND -> n.kind.give * (.62f + .38f * sin(time * .11f + n.id * 1.7f))
        else -> n.kind.give
    }
    /** Le matin on chauffe, le soir on allume ; l'eau coule surtout le matin. */
    fun rush(f: Flux, part: Float) = if (f == Flux.POWER) .8f + .4f * bump(part, .7f, .16f) + .15f * bump(part, .15f, .1f) else .85f + .35f * bump(part, .16f, .12f)
    private fun bump(x: Float, at: Float, w: Float) = exp(-((x - at) / w).pow(2))

    private var time = 0f; private var part = 0f; private var pressure = 1f
    /** Un pas : debits, reserves, manques. Rend l'energie et l'eau livrees, ou le noeud qui a cede. */
    fun step(dt: Float, now: Float, dayPart: Float, press: Float, free: Boolean): Node? {
        time = now; part = dayPart; pressure = press
        solve()
        for (n in state.nodes) {
            if (n.kind.store) { n.stock = (n.stock - n.output * dt).coerceIn(0f, STOCK); continue }
            if (!n.kind.client) continue
            for (f in Flux.entries) state.sold += n.served[f.ordinal] * n.kind.needs(f) * pressure * dt
            // Un nouvel abonne laisse le temps de le raccorder.
            if (free || now - n.born < GRACE) { n.lack = 0f; continue }
            val worst = min(n.served[0], n.served[1])
            n.lack = if (worst < .97f) n.lack + dt / (Sim.PATIENCE * 1.35f) * (1f - .55f * worst) else max(0f, n.lack - dt / (Sim.PATIENCE * .5f))
            if (n.lack >= 1f) { n.lack = 1f; return n }
        }
        return null
    }

    /** Repartit les deux flux : chaque reseau est un flot maximal, servi d'abord au plus pres. */
    fun solve() { for (f in Flux.entries) solve(f) }
    private fun solve(f: Flux) {
        val all = state.nodes.filter { it.kind.takes(f) }; val n = all.size
        val at = HashMap<Int, Int>(); all.forEachIndexed { i, x -> at[x.id] = i }
        val wires = state.wires.filter { it.flux == f && it.a in at && it.b in at }
        for (w in wires) w.flow = 0f
        val links = Array(n) { ArrayList<Wire>(4) }; for (w in wires) { links[at.getValue(w.a)] += w; links[at.getValue(w.b)] += w }
        val left = FloatArray(n) { i -> all[i].let { if (it.kind.client || it.kind.store) 0f else supply(it, time, part) } }
        val want = FloatArray(n) { i -> all[i].kind.needs(f) * pressure * rush(f, part) }
        val got = FloatArray(n); val out = FloatArray(n)
        val from = arrayOfNulls<Wire>(n); val seen = IntArray(n); var mark = 0; val queue = IntArray(n)
        /** Pousse du debit de la source s vers ce qui manque encore ; rend faux quand plus rien ne passe. */
        fun push(s: Int, need: (Int) -> Float, take: (Int, Float) -> Unit, avail: Float): Float {
            mark++; var h = 0; var t = 0; queue[t++] = s; seen[s] = mark; from[s] = null
            while (h < t) {
                val i = queue[h++]
                if (i != s && need(i) > EPS) {
                    var q = min(avail, need(i)); var k = i
                    while (k != s) { val w = from[k]!!; val dir = if (at[w.b] == k) 1f else -1f; q = min(q, w.cap - w.flow * dir); k = at.getValue(w.other(all[k].id)) }
                    k = i; while (k != s) { val w = from[k]!!; w.flow += if (at[w.b] == k) q else -q; k = at.getValue(w.other(all[k].id)) }
                    take(i, q); return q
                }
                for (w in links[i]) { val j = at.getValue(w.other(all[i].id)); if (seen[j] != mark && w.cap - w.flow * (if (at[w.b] == j) 1f else -1f) > EPS) { seen[j] = mark; from[j] = w; queue[t++] = j } }
            }
            return 0f
        }
        fun drain(pool: FloatArray, need: (Int) -> Float, take: (Int, Float) -> Unit) {
            // Les sources servent a tour de role, par petites parts : aucune ne s'epuise pour les autres.
            var live = true
            while (live) { live = false; for (s in 0 until n) if (pool[s] > EPS) { val q = push(s, need, take, min(pool[s], SLICE)); if (q > 0f) { pool[s] -= q; out[s] += q; live = true } } }
        }
        val short = { i: Int -> want[i] - got[i] }; val fill = { i: Int, q: Float -> got[i] += q }
        drain(left, short, fill)
        // Ce qui manque encore vient des reserves ; ce qui reste les remplit.
        val held = FloatArray(n) { i -> all[i].let { if (it.kind.store && it.stock > .5f) it.kind.give else 0f } }
        drain(held, short, fill)
        val room = FloatArray(n) { i -> all[i].let { if (it.kind.store && out[i] <= 0f && it.stock < STOCK - .5f) it.kind.give else 0f } }
        drain(left, { room[it] }, { i, q -> room[i] -= q; out[i] -= q })
        for (i in 0 until n) { all[i].output = out[i]; if (all[i].kind.client) all[i].served[f.ordinal] = if (want[i] < EPS) 1f else (got[i] / want[i]).coerceIn(0f, 1f) }
    }

    companion object {
        /** Debit d'une ligne simple, portee d'une ligne, longueur d'un troncon, reserve de depart. */
        const val CAP = 7f
        const val REACH = 380f
        const val SPAN = 60f
        const val START = 44
        /** Longueur recue chaque soir, dans la premiere ville et dans la derniere ; et celle du renfort. */
        const val DAILY = 40
        const val DAILY_HARD = 36
        const val BONUS = 18
        const val GAP = 92f
        const val STEP = 20f
        const val SHORE = 72f
        const val STOCK = 160f
        const val GRACE = 24f
        const val MAX = 34
        /** Unites livrees pour un point au compteur. */
        const val POINT = 26f
        private const val EPS = .01f
        private const val SLICE = 1.5f
        fun cost(a: V2, b: V2) = max(1, ceil(Track(path(a, b, Flux.POWER)).length / SPAN - .05f).toInt())
        /** Trace du plan : une part droite, une part a 45 degres. Le courant part droit, l'eau part en biais : cote a cote, ils ne se couvrent pas. */
        fun path(a: V2, b: V2, f: Flux): List<V2> {
            val d = b - a; val k = min(abs(d.x), abs(d.y)); if (k < 1f || abs(abs(d.x) - abs(d.y)) < 1f) return listOf(a, b)
            val slant = V2(k * sign(d.x), k * sign(d.y))
            return listOf(a, if (f == Flux.POWER) b - slant else a + slant, b)
        }
    }
}
