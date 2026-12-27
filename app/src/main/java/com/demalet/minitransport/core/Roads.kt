package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlin.math.*

/** Trame des routes : un carreau tous les 40, relie a ses huit voisins. */
object Cell {
    const val SIZE = 40f
    private const val W = 64
    fun of(p: V2) = (p.y / SIZE).roundToInt() * W + (p.x / SIZE).roundToInt()
    /** Centres des carreaux, poses une fois pour toutes. */
    private val centres = Array(W * W) { V2((it % W) * SIZE, (it / W) * SIZE) }
    fun pos(c: Int) = if (c in 0 until W * W) centres[c] else V2((c % W) * SIZE, (c / W) * SIZE)
    /** Carreau voisin de a en direction de b. */
    fun toward(a: Int, b: Int) = a + (b % W - a % W).sign + (b / W - a / W).sign * W
    fun next(a: Int, b: Int) = a != b && abs(a % W - b % W) <= 1 && abs(a / W - b / W) <= 1
    /** Sur la carte, bords exclus. */
    fun inside(c: Int) = c % W in 1..39 && c / W in 1..21
    fun key(a: Int, b: Int) = min(a, b) * 4096 + max(a, b)
    fun ends(k: Int) = k / 4096 to k % 4096
}

/** Maison : deux voitures de sa couleur, qui servent les batiments de la meme couleur. */
@Serializable
class House(val id: Int, val color: Int, val cell: Int, val born: Float) { val pos get() = Cell.pos(cell) }

/** Batiment : on y entre par cell ; il s'etend dans la direction dir. pins : demandes en attente. */
@Serializable
class Shop(
    val id: Int, val color: Int, val cell: Int, val dir: Int, val born: Float,
    var pins: Int = 0, var next: Float = 6f, var overload: Float = 0f,
) {
    val pos get() = Cell.pos(cell)
    val way get() = DIRS[dir]
    val body get() = pos + way * 60f
    /** Carreaux couverts : aucune route n'y passe. */
    val covers get() = listOf(40f, 80f).flatMap { a -> listOf(-40f, 0f, 40f).map { b -> Cell.of(pos + way * a + way.perp() * b) } }
    /** Villes d'eau : place du passant i sur le parvis, face a l'eau. */
    fun wait(i: Int) = pos + way * (31.5f + (i / 8) * 10.5f) + way.perp() * ((i % 8 - 3.5f) * 10.5f)
    companion object { val DIRS = listOf(V2(1f, 0f), V2(0f, 1f), V2(-1f, 0f), V2(0f, -1f))
        /** Milieu d'une place, devant la facade : l'arriere de la voiture laisse passer la rue. */ const val BAY = 19.5f }
}

/** Voiture d'une maison : elle va chercher une demande au batiment de sa couleur, puis rentre. */
@Serializable
class Car(
    val id: Int, val home: Int, var to: Int = -1, var loaded: Boolean = false,
    /** Carreaux a suivre, rang du carreau quitte, distance parcourue depuis. */
    var way: List<Int> = emptyList(), var i: Int = 0, var s: Float = 0f, var v: Float = 0f,
    var stopped: Boolean = true, var timer: Float = 0f, var stuck: Float = 0f,
    /** Un velo : il roule au bord de la chaussee, sans gener personne. */
    val bike: Boolean = false,
) {
    /** Trace pour lequel ce trajet a ete verifie, et distance jusqu'au prochain carreau. */
    @kotlinx.serialization.Transient internal var seen = -1
    @kotlinx.serialization.Transient internal var seenWay: List<Int>? = null
    @kotlinx.serialization.Transient internal var rest = 0f
    /** Derniere fois qu'une barriere l'a retenue, elle ou celle qui la precede : on attend, on ne force pas. */
    @kotlinx.serialization.Transient internal var bar = -9f
    /** Place de stationnement, gardee jusqu'au depart. */
    @kotlinx.serialization.Transient internal var slot = -1
}
private val NEAREST = compareBy<Car> { it.rest }

/** Reseau routier trace par le joueur : itineraires, ponts et circulation. */
class Roads(private val edges: MutableList<Int>, private val land: Terrain, private val highways: MutableList<Int> = ArrayList(), private val rounds: MutableList<Int> = ArrayList(), private val lights: MutableList<Int> = ArrayList()) {
    /** Voisins de chaque carreau, lus des milliers de fois par image : un tableau, pas une table. */
    private val near = arrayOfNulls<ArrayList<Int>>(CELLS)
    private val many = BooleanArray(CELLS)
    private fun by(c: Int): List<Int> = near.getOrNull(c) ?: emptyList()
    // Avant init, qui les vide.
    private val flights = HashMap<Int, Track>()
    private val cuts = HashMap<Long, Boolean>()
    private val turns = HashMap<Triple<Int, Int, Int>, Turn>()
    /** Plus courts trajets depuis un carreau : distance et carreau precedent, par rang de carreau relie. */
    private class Tree(val far: FloatArray, val up: IntArray)
    private val trees = HashMap<Int, Tree>()
    private val rank = IntArray(CELLS)
    /** Autoroutes du trace en cours, dans un simple tableau : la question est posee des milliers de fois par image. */
    private var skies = IntArray(0)
    /** Carreaux relies. Declare avant init, qui le remplit des la reprise d'une partie. */
    var nodes: Set<Int> = emptySet(); private set
    private var linked = IntArray(0)
    private val flyover = Flyover { near.getOrNull(it) }
    /** Courbes d'autoroute a garder d'une partie a sa reprise. */
    var bends: MutableMap<Int, List<Float>> by flyover::bends
    /** Maisons : leur allee est etroite, les voitures s'y serrent au milieu. */
    var homes: Set<Int> = emptySet(); set(v) { if (field.isEmpty()) flights.clear(); field = v; flyover.homes.fill(false); for (c in v) if (c in flyover.homes.indices) flyover.homes[c] = true; if (bores >= 0) refresh() }
    /** Milieux des batiments : aucune autoroute ne passe dessus. */
    var bodies: List<V2> = emptyList(); set(v) { if (field.isEmpty()) flights.clear(); field = v; flyover.bodies = v }
    /** Maisons et batiments : on y arrive, on ne les traverse pas. */
    var dead: Set<Int> = emptySet(); set(v) { field = v; trees.clear() }
    var wet: Set<Int> = emptySet(); private set
    /** Un pont par traversee, quelle que soit sa longueur. */
    var bridges = 0; private set
    /** Troncons sous une colline, et nombre de tunnels. */
    var dug: Set<Int> = emptySet(); private set
    var tunnels = 0; private set
    /** Rues en pente : troncons qui grimpent une colline a ciel ouvert, faute de tunnel. */
    var climbs: Set<Int> = emptySet(); private set
    /** Tunnels que l'on possede, dans une ville ou les rues grimpent sans eux ; -1 ailleurs. */
    private var bores = -1
    fun bore(n: Int) { if (n != bores) { bores = n; refresh() } }

    /** Ce qui presse ou freine une rue : pente, neige, pluie. */
    var pull: Pull? = null
    /** Ce qui barre une rue ou un carrefour pour un moment. */
    var gate: Gate? = null
    /** Les allures ont change : les trajets se recalculent. */
    fun stir() = trees.clear()
    var haste = 1f
    /** Cote ou l'on roule : 1 a droite, -1 a gauche. */
    var hand = 1f; set(v) { field = v; turns.clear() }
    private val pace get() = SPEED * haste

    init { refresh() }

    fun has(a: Int, b: Int): Boolean { val l = near.getOrNull(a) ?: return false; for (i in l.indices) if (l[i] == b) return true; return false }
    fun around(c: Int): List<Int> = by(c)
    fun touches(c: Int) = near.getOrNull(c) != null
    fun meets(c: Int) = c in many.indices && many[c]
    /** Un rond-point laisse entrer plusieurs voitures a la fois. */
    fun crossing(c: Int) = meets(c) && c !in rounds && c !in lights
    fun fast(a: Int, b: Int): Boolean { val l = skies; if (l.isEmpty()) return false; val k = Cell.key(a, b); for (x in l) if (x == k) return true; return false }
    /** Une autoroute se pose sur ce carreau. */
    fun landing(c: Int): Boolean { for (x in skies) if (x / 4096 == c || x % 4096 == c) return true; return false }
    fun addFast(a: Int, b: Int) { highways += Cell.key(a, b); refresh() }
    fun dropFast(k: Int) { highways.remove(k); refresh() }
    /** Rues qui partent de ce carreau, autoroutes a part ; s'il n'y en a pas, les autres autoroutes qui s'y posent. */
    private fun spokes(c: Int, but: Int = -1): List<V2> { val l = around(c); return (l.filter { !fast(c, it) }.ifEmpty { l.filter { it != but } }).map { (Cell.pos(it) - Cell.pos(c)).unit() } }
    /** Trace d'une autoroute, de a vers b : elle sort dans le prolongement de sa rue, vire large et rentre de meme. */
    fun fly(a: Int, b: Int): Track = flights.getOrPut(a * 4096 + b) {
        if (a > b) fly(b, a).reversed()
        else { val k = Cell.key(a, b); flyover.trace(Cell.pos(a), a, spokes(a, b), Cell.pos(b), b, spokes(b, a), highways.takeWhile { it != k }.map(::flight), k) } }
    private fun flight(k: Int) = Cell.ends(k).let { (a, b) -> fly(a, b) }
    /** Trace encore tenu au doigt : to est le carreau vise, s'il y en a un ; but : l'autoroute qu'on deplace. */
    fun fly(a: Int, q: V2, to: Int?, but: Int? = null): Track =
        flyover.trace(Cell.pos(a), a, spokes(a), q, to ?: -1, to?.let { spokes(it) }.orEmpty(), highways.filter { it != but }.map(::flight))
    /** Une autoroute de a vers b n'a pas d'autre passage que sur une maison ou un batiment. */
    fun walled(a: Int, b: Int, t: Track = fly(a, Cell.pos(b), b)) = flyover.hits(t, a, b)
    /** Une autoroute passe a moins de r de ce point. */
    fun under(p: V2, r: Float) = highways.any { flight(it).dist(p) < r }
    /** Etage d'une autoroute : la plus recente passe au-dessus de celles qu'elle croise. */
    fun tier(k: Int): Int { if (highways.size < 2) return 0
        if (tiersOf != version) { tiersOf = version; tiers.clear()
            for (h in highways) { val (a, b) = Cell.ends(h); val t = fly(a, b); val mid = t.samples(14f).filter { it.dist(t.pts.first()) > 70f && it.dist(t.pts.last()) > 70f }
                tiers[h] = tiers.keys.toList().maxOfOrNull { o -> val (x, y) = Cell.ends(o); val q = fly(x, y); if (mid.any { q.dist(it) < 20f }) tiers.getValue(o) + 1 else 0 } ?: 0 } }
        return tiers[k] ?: 0 }
    private val tiers = LinkedHashMap<Int, Int>(); private var tiersOf = -1
    /** Longueur d'un troncon, et le sens dans lequel on quitte a vers b. */
    fun span(a: Int, b: Int) = if (fast(a, b)) fly(a, b).length else Cell.pos(a).dist(Cell.pos(b))
    fun lead(a: Int, b: Int) = if (fast(a, b)) fly(a, b).dir(0f) else (Cell.pos(b) - Cell.pos(a)).unit()
    fun add(a: Int, b: Int) { edges += Cell.key(a, b); refresh() }
    fun drop(a: Int, b: Int) { edges.remove(Cell.key(a, b)); refresh() }

    private fun along(k: Int, test: (V2) -> Boolean): Boolean { val (a, b) = Cell.ends(k); val p = Cell.pos(a); val q = Cell.pos(b); return (0..6).any { test(p + (q - p) * (it / 6f)) } }

    // ---------------------------------------------------------------- feux
    private var clock = 0f
    private fun way(from: Int, to: Int): Int { val d = lead(from, to); return ((atan2(d.y, d.x) / (PI.toFloat() / 4)).roundToInt() + 8) % 8 }
    /** Le feu ouvre tour a tour l'axe principal du carrefour, puis les autres branches ; un court rouge general entre les deux. */
    fun green(node: Int, from: Int): Boolean {
        val l = lamps[node] ?: return true
        return clock >= l.from && main(node, from) == l.main
    }
    /** Feu : l'axe ouvert, et depuis quand (dans un instant, si le rouge general dure encore). */
    private class Lamp(var main: Boolean = true, var from: Float = -9f)
    private val lamps = HashMap<Int, Lamp>()
    private fun main(node: Int, from: Int): Boolean { val dirs = around(node).map { way(node, it) }; val m = (dirs.firstOrNull { (it + 4) % 8 in dirs } ?: dirs.firstOrNull() ?: return true) % 4; return way(node, from) % 4 == m }
    /** Le feu s'ouvre a qui se presente : il ne change que si l'on attend en face, des que son axe se vide, ou au bout de son temps. */
    private fun lamps(run: List<Car>) {
        lamps.keys.retainAll(lights); if (lights.isEmpty()) return
        for (n in lights) { val l = lamps.getOrPut(n) { Lamp() }; if (clock < l.from) continue
            var here = false; var there = false
            for (c in run) if (!c.stopped && c.i + 2 < c.way.size && c.way[c.i + 1] == n) { val r = span(c.way[c.i], n) - c.s; if (main(n, c.way[c.i]) == l.main) { if (r < 46f) here = true } else if (r < LINE + 14f) there = true }
            if (there && (!here || clock - l.from > LIGHT)) { l.main = !l.main; l.from = clock + .6f } }
    }

    /** Change a chaque modification du trace. */
    var version = 0; private set
    /** Une maison ou un immeuble a disparu : chemins et caches se refont. */
    fun renew() = refresh()
    private fun refresh() {
        version++; skies = highways.toIntArray()
        near.fill(null); trees.clear(); turns.clear(); flights.clear(); cuts.clear()
        val all = HashSet<Int>()
        fun tie(a: Int, b: Int) { (near[a] ?: ArrayList<Int>(4).also { near[a] = it; all += a }) += b }
        for (k in edges + highways) { val (a, b) = Cell.ends(k); tie(a, b); tie(b, a) }
        flyover.keep(highways); nodes = all; linked = all.toIntArray(); rank.fill(-1); for (i in linked.indices) { val c = linked[i]; rank[c] = i }
        for (c in many.indices) many[c] = (near[c]?.size ?: 0) >= 3
        wet = edges.filterTo(HashSet()) { k -> along(k) { land.water(it, 3f) } }
        val holes = if (land.hills.isEmpty()) emptySet() else edges.filterTo(LinkedHashSet()) { k -> along(k) { land.hill(it) } }
        bridges = runs(wet).size
        // Les premieres rues tracees prennent les tunnels ; les suivantes grimpent.
        if (bores < 0) { dug = holes; tunnels = runs(dug).size; climbs = emptySet() }
        // Une rue qui mene a une maison perchee ne passe jamais dessous.
        else { val list = runs(holes); val under = list.filter { r -> r.none { k -> Cell.ends(k).toList().any { it in homes && land.hill(Cell.pos(it)) } } }.take(bores); dug = under.flatMapTo(HashSet()) { it }; tunnels = under.size; climbs = holes.filterTo(HashSet()) { it !in dug } }
    }
    /** Tout l'ouvrage, pont ou tunnel, dont ce troncon fait partie. */
    fun work(k: Int) = (runs(wet) + runs(dug)).firstOrNull { k in it } ?: listOf(k)
    /** Ouvrages distincts : des troncons qui se suivent n'en font qu'un. */
    private fun runs(set: Set<Int>): List<List<Int>> {
        val left = LinkedHashSet(set); val out = ArrayList<List<Int>>()
        while (left.isNotEmpty()) {
            val run = arrayListOf(left.first().also { left -= it }); var i = 0
            while (i < run.size) for (c in Cell.ends(run[i++]).toList()) for (n in by(c)) Cell.key(c, n).let { if (left.remove(it)) run += it }
            out += run
        }
        return out
    }

    private fun tree(from: Int) = trees.getOrPut(from) { grow(from) }
    /** Distance de a jusqu'a b, contre-courants compris, lue depuis b : un seul calcul pour toutes les questions sur un meme lieu. */
    fun rest(a: Int, b: Int): Float { pull?.ready(); return if (a == b) 0f else if (a !in rank.indices || rank[a] < 0) 1e9f else trees.getOrPut(-b - 1) { grow(b, true) }.far[rank[a]] }
    private fun back(t: Tree, b: Int): List<Int> { val out = ArrayList<Int>(); var c = b; while (c >= 0) { out += c; c = t.up[rank[c]] }; out.reverse(); return out }
    /** Tas binaire en tableaux : carreaux a visiter, le plus proche d'abord. */
    private var heapAt = FloatArray(256)
    private var heapOf = IntArray(256)
    private var heaped = 0
    private fun push(c: Int, l: Float) {
        if (heaped == heapOf.size) { heapAt = heapAt.copyOf(heaped * 2); heapOf = heapOf.copyOf(heaped * 2) }
        var i = heaped++
        while (i > 0) { val p = (i - 1) / 2; if (heapAt[p] <= l) break; heapAt[i] = heapAt[p]; heapOf[i] = heapOf[p]; i = p }
        heapAt[i] = l; heapOf[i] = c
    }
    private fun pop() {
        val l = heapAt[--heaped]; val c = heapOf[heaped]; var i = 0
        while (true) { var k = 2 * i + 1; if (k >= heaped) break; if (k + 1 < heaped && heapAt[k + 1] < heapAt[k]) k++; if (heapAt[k] >= l) break; heapAt[i] = heapAt[k]; heapOf[i] = heapOf[k]; i = k }
        if (heaped > 0) { heapAt[i] = l; heapOf[i] = c }
    }
    private fun grow(from: Int, back: Boolean = false): Tree {
        val t = Tree(FloatArray(linked.size) { 1e9f }, IntArray(linked.size) { -1 })
        if (from !in rank.indices || rank[from] < 0) return t
        t.far[rank[from]] = 0f; heaped = 0; push(from, 0f)
        while (heaped > 0) {
            val c = heapOf[0]; val l = heapAt[0]; pop()
            if (l > t.far[rank[c]] || c != from && c in dead) continue
            val to = near[c] ?: continue
            for (i in to.indices) {
                val n = to[i]
                val m = l + if (highways.isNotEmpty() && fast(c, n)) span(c, n) / FAST else Cell.pos(c).dist(Cell.pos(n)) / (pull?.let { if (back) it.at(n, c) else it.at(c, n) } ?: 1f)
                val r = rank[n]; if (m < t.far[r]) { t.far[r] = m; t.up[r] = c; push(n, m) }
            }
        }
        return t
    }
    fun length(a: Int, b: Int): Float = if (a == b) 0f else { pull?.ready(); far(a, b) }
    private fun far(a: Int, b: Int): Float = if (a == b) 0f else if (b !in rank.indices || rank[b] < 0) 1e9f else tree(a).far[rank[b]]
    fun path(a: Int, b: Int): List<Int>? = if (a == b || length(a, b) >= 1e9f) null else back(tree(a), b)

    // ---------------------------------------------------------------- ronds-points
    /** Passage d'une branche a une autre par l'anneau, toujours dans le meme sens. w : longueurs nominales avant et apres le centre. */
    private class Turn(val track: Track, val before: Float, val after: Float) { val rate = (before + after) / track.length }
    fun round(c: Int) = c in rounds && meets(c)
    private fun half(x: V2, y: V2) = min(x.dist(y), 57f) / 2
    private fun turn(z: Int, a: Int, b: Int) = turns.getOrPut(Triple(z, a, b)) {
        val o = Cell.pos(a); val u = lead(a, z); val v = lead(a, b); val before = half(Cell.pos(z), o); val after = half(o, Cell.pos(b))
        val from = atan2(u.y, u.x); val pi2 = 2 * PI.toFloat(); val sweep = (hand * (from - atan2(v.y, v.x))).mod(pi2).let { if (it < .05f) pi2 else it }
        val phi = min(.7f, sweep * .4f); val out = ArrayList<V2>()
        fun on(t: Float) = o + V2(cos(t), sin(t)) * RING
        fun bend(p: V2, q: V2, e: V2) { for (i in 0..5) { val t = i / 5f; out += p * ((1 - t) * (1 - t)) + q * (2 * t * (1 - t)) + e * (t * t) } }
        val side = u.perp() * (-LANE * hand); bend(o + u * before + side, o + u * min(before - 2f, RING * .94f) + side, on(from - hand * phi))
        val n = max(2, ((sweep - 2 * phi) / .16f).toInt()); for (i in 1 until n) out += on(from - hand * (phi + (sweep - 2 * phi) * i / n))
        val far = v.perp() * (LANE * hand); bend(on(from - hand * (sweep - phi)), o + v * min(after - 2f, RING * .94f) + far, o + v * after + far)
        Turn(Track(out), before, after)
    }
    /** Voiture engagee dans un anneau : son centre, le virage, et la distance deja faite dedans. */
    private fun ring(c: Car, i: Int = c.i, on: Float = c.s): Triple<Int, Turn, Float>? {
        val w = c.way; if (rounds.isEmpty() || i + 1 >= w.size) return null
        if (i > 0 && round(w[i])) turn(w[i - 1], w[i], w[i + 1]).let { if (on < it.after) return Triple(w[i], it, (it.before + on) / it.rate) }
        if (i + 2 < w.size && round(w[i + 1])) turn(w[i], w[i + 1], w[i + 2]).let { val s = on - (span(w[i], w[i + 1]) - it.before); if (s > 0f) return Triple(w[i + 1], it, s / it.rate) }
        return null
    }

    /** Secondes ecoulees depuis le dernier pas : a l'image, les vehicules avancent d'autant, sinon ils tremblent sur un ecran rapide. */
    var ahead = 0f
    /** Distance parcourue sur le carreau en cours, telle qu'on la voit. */
    fun seen(c: Car) = if (c.stopped || c.i + 1 >= c.way.size) c.s else min(span(c.way[c.i], c.way[c.i + 1]), c.s + c.v * ahead)

    /** Position sur la chaussee : la voiture suit la meme courbe que la route dessinee, sur la voie de droite, ou de gauche dans les villes ou c'est l'usage. */
    fun place(c: Car): Pair<V2, V2> {
        val w = c.way; var at = c.i; var on = c.s
        if (ahead > 0f && at + 1 < w.size) { on += c.v * ahead * (if (rounds.isEmpty()) 1f else ring(c)?.second?.rate ?: 1f); val l = span(w[at], w[at + 1]); if (on >= l) { if (at + 2 < w.size) { on -= l; at++ } else on = l } }
        ring(c, at, on)?.let { (_, t, s) -> return t.track.at(s) to (t.track.at(s + 3f) - t.track.at(max(0f, s - 3f))).unit() }
        val side = (if (c.bike) KERB else LANE) * hand
        val i = w[at]; val j = w[min(at + 1, w.size - 1)]; val a = Cell.pos(i); val b = Cell.pos(j)
        val l = span(i, j); val d = lead(i, j)
        fun arc(p0: V2, p1: V2, p2: V2, t: Float): Pair<V2, V2> {
            val q = p0 * ((1 - t) * (1 - t)) + p1 * (2 * t * (1 - t)) + p2 * (t * t)
            val e = ((p1 - p0) * (1 - t) + (p2 - p1) * t).unit()
            return q + e.perp() * side to e
        }
        if (at > 0 && on < half(a, b)) {
            val z = Cell.pos(w[at - 1])
            return arc(a + lead(i, w[at - 1]) * half(z, a), a, a + d * half(a, b), .5f + .5f * on / half(a, b))
        }
        if (at + 2 < w.size && l - on < half(a, b)) {
            val z = Cell.pos(w[at + 2])
            return arc(b + lead(j, i) * half(a, b), b, b + lead(j, w[at + 2]) * half(b, z), .5f - .5f * (l - on) / half(a, b))
        }
        if (fast(i, j)) fly(i, j).let { t -> val e = (t.at(min(l, on + 5f)) - t.at(max(0f, on - 5f))).unit(); return t.at(on) + e.perp() * side to e }
        val calm = min(if (i in homes) on / max(1f, l - 20f) else 1f, if (j in homes) (l - on) / max(1f, l - 20f) else 1f).coerceIn(0f, 1f)
        return a + d * on + d.perp() * (side * lerp(.25f, 1f, calm)) to d
    }

    /** Deux passages d'un meme carrefour, chacun d'une rue a une autre, se coupent. */
    private fun cuts(z: Int, r: Int, q: Int): Boolean {
        // Negatif : cette voiture est assez loin pour qu'une autre la suive, pas encore pour qu'on lui coupe la route.
        val p = abs(r); if (r < 0 && p % 4096 == q % 4096) return false
        if (p / 4096 == q / 4096) return false
        if (p % 4096 == q % 4096) return true
        val key = min(p, q) * 16777216L + max(p, q)
        return cuts.getOrPut(key + z * 281474976710656L) { val a = bend(z, p); val b = bend(z, q); a.any { x -> b.any { x.dist(it) < 10.5f } } }
    }
    /** Le milieu de la voie que suit une voiture a travers un carrefour. */
    private fun bend(z: Int, p: Int): List<V2> {
        val a = p / 4096; val b = p % 4096; val o = Cell.pos(z); val u = lead(z, a); val v = lead(z, b); val x = half(o, Cell.pos(a)); val y = half(o, Cell.pos(b)); val r = 18f
        return (0..10).map { val t = it / 10f; val e = (u * (-x * (1 - t)) + v * (y * t)).unit(); o + u * (x * (1 - t) * (1 - t)) + v * (y * t * t) + e.perp() * (LANE * hand) }.filter { it.dist(o) < r }
    }

    /** Demi-tour a la sortie d'un rond-point : elle reste dans l'anneau, comme si elle venait de la branche dont la courbe passe la ou elle est. */
    private fun spin(c: Car, a: Int, back: List<Int>): Boolean {
        if (c.i == 0 || a !in rounds || c.s > 40f) return false
        val (p, e) = place(c); val old = Triple(c.way, c.i, c.s); var top = 24f; var best: Triple<List<Int>, Int, Float>? = null
        for (w in around(a)) if (!fast(w, a)) { c.way = listOf(w) + back
            for (i in 0..1) { c.i = i; val m = span(c.way[i], c.way[i + 1]); var s = 0f; while (s < m) { c.s = s; val (q, h) = place(c); val d = q.dist(p); if (d < top && h.x * e.x + h.y * e.y > .2f) { top = d; best = Triple(c.way, i, s) }; s += 2f } } }
        (best ?: old).let { (w, i, s) -> c.way = w; c.i = i; c.s = s }; return best != null
    }

    /** Le trajet est coupe plus loin : la voiture change de route sans quitter sa place, quitte a faire demi-tour ; son autoroute a disparu : elle repart du bout le plus proche. */
    private fun detour(c: Car): Boolean {
        val a = c.way[c.i]; val b = c.way[c.i + 1]; val end = c.way.last()
        if (has(a, b)) {
            val on = path(b, end) ?: return false
            if (on[1] == a && on.size > 2 && spin(c, a, on.drop(1))) return true
            if (on[1] == a) { c.s = max(0f, span(a, b) - c.s); c.way = on; c.i = 0 }
            else if (c.i > 0 && has(c.way[c.i - 1], a)) { c.way = listOf(c.way[c.i - 1], a) + on; c.i = 1 }
            else { c.way = listOf(a) + on; c.i = 0 }
            return true
        }
        // Sa rue vient d'etre effacee sous elle : elle finit de la parcourir, d'un cote ou de l'autre, sans sauter.
        if (Cell.next(a, b)) {
            val l = span(a, b); val fore = path(b, end)?.takeIf { it.size > 1 }; val back = path(a, end)?.takeIf { it.size > 1 }
            if (fore != null && (back == null || c.s > l * .3f)) { c.way = listOf(a) + fore; c.i = 0; return true }
            if (back != null && spin(c, a, back)) return true
            if (back != null) { c.way = listOf(b) + back; c.i = 0; c.s = max(0f, l - c.s); return true }
        }
        val near = if (c.s < Cell.pos(a).dist(Cell.pos(b)) / 2) a else b
        c.way = path(near, end) ?: path(if (near == a) b else a, end) ?: return false
        c.i = 0; c.s = 0f; return true
    }

    /** Fait avancer les voitures : chacune garde ses distances, un carrefour n'en laisse passer qu'une. */
    fun flow(cars: List<Car>, dt: Float, arrive: (Car) -> Unit, lost: (Car) -> Unit) {
        clock += dt
        val run = cars.filter { !it.stopped }
        if (run.isEmpty()) return
        fun lane(a: Int, b: Int) = a * 4096 + b
        val lanes = HashMap<Int, MutableList<Car>>()
        val held = HashMap<Int, ArrayList<Int>>()
        for (c in run) {
            // Le trajet n'est relu que si le trace a change depuis.
            if (c.seen != version || c.seenWay !== c.way) { c.seen = version; c.seenWay = c.way; if ((c.i until c.way.size - 1).any { !has(c.way[it], c.way[it + 1]) }) {
                if (!detour(c)) { lost(c); continue }
                c.seenWay = c.way
            }
                // Une autoroute dont une rue a change de cote n'a plus tout a fait la meme longueur.
                c.s = min(c.s, span(c.way[c.i], c.way[c.i + 1])) }
            lanes.getOrPut(lane(c.way[c.i], c.way[c.i + 1])) { ArrayList() } += c
            if (c.s < CLEAR && meets(c.way[c.i])) { if (c.i > 0 && c.way[c.i] !in rounds) held.getOrPut(c.way[c.i]) { ArrayList() } += lane(c.way[c.i - 1], c.way[c.i + 1]).let { if (c.s < CLEAR / 2) it else -it } }
        }
        // Dans les anneaux : qui y roule, et ou.
        val inside = HashMap<Int, MutableList<Triple<Car, Float, Float>>>()
        val rings = HashMap<Car, Triple<Int, Turn, Float>>()
        fun angle(o: V2, p: V2) = atan2(p.y - o.y, p.x - o.x)
        fun join(c: Car, r: Triple<Int, Turn, Float>) { rings[c] = r; val o = Cell.pos(r.first); val t = r.second.track; inside.getOrPut(r.first) { ArrayList() } += Triple(c, angle(o, t.at(r.third)), (t.length - r.third) / RING) }
        if (rounds.isNotEmpty()) for (c in run) if (!c.stopped) ring(c)?.let { join(c, it) }
        lamps(run)
        val full = 2 * PI.toFloat()
        fun left(c: Car) = span(c.way[c.i], c.way[c.i + 1]) - c.s
        val order = ArrayList<Car>(run.size); for (c in run) if (!c.stopped) { c.rest = left(c); order += c }; order.sortWith(NEAREST)
        for (c in order) {
            val rest = c.rest
            var gap = 1e9f; var lead: Car? = null; lanes[lane(c.way[c.i], c.way[c.i + 1])]?.let { l -> for (o in l) if (o !== c && (o.s > c.s || o.s == c.s && o.id < c.id) && o.s - c.s < gap) { gap = o.s - c.s; lead = o } }
            var tight = gap
            if (c.i + 2 < c.way.size) {
                val next = lanes[lane(c.way[c.i + 1], c.way[c.i + 2])]?.minByOrNull { it.s }; val head = next?.s ?: 1e9f; if (lead == null) lead = next
                if (gap > 1e8f) { gap = rest + head; tight = gap }
                val node = c.way[c.i + 1]
                val bar = gate?.let { rest < STOP + 10f && (it.shut(node, c.way[c.i + 2]) && !it.shut(c.way[c.i], node) || rest > 15f && it.held(node)) } == true
                if (bar) { gap = min(gap, GAP + max(0f, rest - (if (gate!!.held(node)) 25f else 12f)) * .5f); c.bar = clock }
                // Au carrefour, on passe a plusieurs tant que les trajets ne se coupent pas ; sinon on attend a la ligne.
                else if (rest < STOP + LINE - 9f && meets(node) && node !in rounds) {
                    val turn = lane(c.way[c.i], c.way[c.i + 2]); val on = held.getOrPut(node) { ArrayList() }; val past = rest < LINE - 2f
                    if (!past && (head < GAP || node in lights && !green(node, c.way[c.i]) || on.any { cuts(node, it, turn) })) gap = min(gap, GAP + max(0f, rest - LINE) * .5f) else on += turn
                }
            }
            val here = rings[c]
            if (here != null) {
                // Dans l'anneau, on suit la voiture de devant.
                val mine = inside.getValue(here.first).first { it.first === c }
                for ((o, a, _) in inside.getValue(here.first)) if (o !== c) { val d = (hand * (mine.second - a)).mod(full); if (d < min(mine.third + .5f, 2.6f)) gap = min(gap, d * RING * 1.15f) }
            } else if (c.i + 2 < c.way.size && round(c.way[c.i + 1])) {
                // A l'entree, priorite a ceux qui tournent deja.
                val node = c.way[c.i + 1]; val t = turn(c.way[c.i], node, c.way[c.i + 2])
                if (rest < t.before + 9f) {
                    val gate = lead(node, c.way[c.i]).let { atan2(it.y, it.x) } - .5f * hand
                    if (inside[node].orEmpty().any { (_, a, more) -> val come = (hand * (a - gate)).mod(full); val gone = (hand * (gate - a)).mod(full); come < 1.45f && more > come || gone < 1.15f }) gap = min(gap, GAP + max(0f, rest - t.before - 1f) * .5f)
                    else if (rest < t.before + 2f) join(c, Triple(node, t, 0f))
                }
            }
            // La file derriere une barriere attend avec elle ; l'heure se transmet sans se rafraichir, donc un vrai noeud finit par se defaire.
            lead?.let { if (it.bar > c.bar && gap < 2 * GAP) c.bar = it.bar }; if (clock - c.bar < 1.2f) c.stuck = min(c.stuck, 3f)
            // Bouchon noue : au bout d'un moment on force le passage en se serrant, pare-chocs contre pare-chocs ; en dernier recours on passe quand meme.
            if (c.stuck > 7f) gap = if (c.stuck > LAST) 1e9f else tight + GAP - TIGHT
            val want = ((gap - GAP) * 4f).coerceIn(0f, if (fast(c.way[c.i], c.way[c.i + 1])) pace * FAST else pace * (pull?.at(c.way[c.i], c.way[c.i + 1]) ?: 1f))
            c.v = if (want < c.v) (if (pull != null && gap > 2 * GAP) max(want, c.v - 150f * dt) else want) else min(want, c.v + 150f * dt)
            val was = c.stuck
            c.stuck = if (c.v < 4f || was > LAST) was + dt else if (was <= 7f) 0f else if (was < 8.5f) (was + dt).let { if (it >= 8.5f) 0f else it } else 7.01f
            if (c.stuck > LAST + 1.5f) c.stuck = 0f
            val go = c.v * dt * (here?.second?.rate ?: 1f)
            c.s += go
            if (go >= rest - .01f) {
                if (c.i + 2 < c.way.size) { c.i++; c.s = max(0f, go - rest) } else { c.stopped = true; c.v = 0f; arrive(c) }
            }
        }
    }

    /** Les velos vont a leur allure au bord de la chaussee, sans attendre personne ; seul un pont leve les arrete. */
    fun pedal(bikes: List<Car>, dt: Float, arrive: (Car) -> Unit, lost: (Car) -> Unit) {
        for (c in bikes) {
            if (c.stopped) continue
            if (c.seen != version || c.seenWay !== c.way) { c.seen = version; if ((c.i until c.way.size - 1).any { !has(c.way[it], c.way[it + 1]) } && !detour(c)) { lost(c); continue }; c.seenWay = c.way }
            val l = span(c.way[c.i], c.way[c.i + 1]); c.v = min(BIKE, c.v + 60f * dt); c.s += c.v * dt
            if (c.s >= l) { if (c.i + 2 < c.way.size) { c.s -= l; c.i++ } else { c.s = l; c.stopped = true; c.v = 0f; arrive(c) } }
        }
    }

    companion object {
        /** Allure d'un velo, et sa place au bord de la chaussee. */ const val BIKE = 46f; const val KERB = 9.6f
        /** Partie droite d'une bretelle : les rues s'y raccordent. */ const val RAMP = 30f
        private const val CELLS = 64 * 64; const val LANE = 6f; /** Rayon du milieu de l'anneau. */ const val RING = 18.5f; const val SPEED = 88f; const val FAST = 2.4f; const val GAP = 23f; /** Ecart quand on se serre, et attente avant de passer coute que coute. */ const val TIGHT = 21f; const val LAST = 14f; const val CLEAR = 15f; const val STOP = 24f; /** Ligne d'arret, avant le milieu du carrefour. */ const val LINE = 16f; /** Duree d'une phase de feu. */ const val LIGHT = 3.4f
    }
}
