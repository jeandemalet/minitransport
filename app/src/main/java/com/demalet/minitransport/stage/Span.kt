package com.demalet.minitransport.stage

import com.demalet.minitransport.core.*
import kotlin.math.*

/** Route d'un bateau, et sa demi-largeur : aucune pile ne s'y dresse. */
class Lane(way: Track, val half: Float) {
    private val pts = way.samples(4f); private val frame = Frame(pts)
    fun passes(p: V2, r: Float) = frame.near(p, r + half) && pts.any { it.dist(p) < r + half }
    /** Points de la route a moins de r de ce cadre. */
    fun within(f: Frame, r: Float) = if (frame.near(f, r)) pts.filter { f.near(it, r) } else emptyList()
}

/** Profil d'une voie dans la maquette : elle s'eleve a l'approche de l'eau et passe assez haut pour les bateaux. */
class Span(val way: Track, land: Terrain) {
    /** Traversees : debut et fin de l'eau, debut et fin des rampes, hauteur. */
    class Leap(val a: Float, val b: Float, val from: Float, val to: Float, val top: Float) {
        private val up = a + min((b - a) * .34f, 34f); private val down = b - min((b - a) * .34f, 34f)
        fun y(s: Float) = if (s <= from || s >= to) 0f else top * min(Relief.smooth((s - from) / (up - from)), Relief.smooth((to - s) / (to - down)))
        /** Partie de la traversee ou l'ouvrage doit etre au plus haut. */
        fun crest(s: Float) = s in up..down
        /** Piles dans l'eau : une tous les quatre-vingts environ, poussee hors de la route des bateaux, ou supprimee : l'arche est alors plus large. */
        private var piles = floatArrayOf()
        /** Culees : reculees sur la berge si un bateau la serre de pres. */
        var lo = a; private set
        var hi = b; private set
        fun arrange(shut: List<FloatArray>) {
            lo = min(a, shut.filter { it[0] < a + PILE && it[1] > a - PILE }.minOfOrNull { it[0] } ?: a); hi = max(b, shut.filter { it[0] < b + PILE && it[1] > b - PILE }.maxOfOrNull { it[1] } ?: b)
            val n = if (b - a < 118f) 1 else ((b - a) / 84f).roundToInt().let { it + 1 - it % 2 }; val w = (b - a) / n; val out = ArrayList<Float>()
            for (i in 1 until n) {
                val c = a + w * i; val r = shut.firstOrNull { c > it[0] && c < it[1] }
                (if (r == null) listOf(c) else r.sortedBy { abs(it - c) }).firstOrNull { it > lo + 24f && it < hi - 24f && abs(it - c) < w * .7f && it - (out.lastOrNull() ?: -1e9f) > 30f }?.let { out += it }
            }
            piles = out.toFloatArray()
        }
        fun mark() = piles.contentHashCode() * 31 + (lo * 8).toInt() * 7 + (hi * 8).toInt()
        init { arrange(emptyList()) }
        /** Dessous de l'ouvrage : plein sur la terre, en arches sur l'eau, cintrees large pour qu'une coque passe pres des piles. */
        fun foot(s: Float, y: Float = y(s)): Float {
            if (s <= lo || s >= hi) return -9f
            val i = piles.count { s > it }; val l = if (i == 0) lo else piles[i - 1]; val r = if (i == piles.size) hi else piles[i]; val k = abs(s - (l + r) / 2) / ((r - l) / 2 - PILE)
            return if (k >= 1f) -27f else min(y - 2.6f, -9f + (y + 6.4f) * (1 - k * k * k).pow(1 / 3f))
        }
    }
    val leaps: List<Leap>
    init {
        val l = way.length; val n = max(2, (l / 4f).toInt()); val runs = ArrayList<FloatArray>()
        for (i in 0..n) { val s = l * i / n; if (land.water(way.at(s), 1f)) { val r = runs.lastOrNull(); if (r != null && s - r[1] < 30f) r[1] = s else runs += floatArrayOf(s, s) } }
        leaps = runs.filter { it[1] - it[0] > 6f }.map { (a, b) -> Leap(a, b, max(min(12f, a), a - 74f), min(max(l - 12f, b), b + 74f), if (b - a < 34f) 15f else HIGH) }
    }
    /** Hauteurs accordees avec les autres voies du reseau, a pas regulier (Decks) ; sans elles, la voie est seule. */
    var ys: FloatArray? = null
    /** Parapets effaces la ou un autre ouvrage prend le relais : a gauche, a droite. */
    var open = emptyList<BooleanArray>()
    /** Change quand la forme change. */
    var mark = 0
    val raised get() = ys?.any { it > .05f } ?: leaps.isNotEmpty()
    fun y(s: Float): Float {
        val h = ys
        if (h != null) { val u = (s / way.length.coerceAtLeast(.01f) * (h.size - 1)).coerceIn(0f, h.size - 1.001f); val i = u.toInt(); return h[i] + (h[i + 1] - h[i]) * (u - i) }
        var o = 0f; for (x in leaps) o = max(o, x.y(s)); return o
    }
    fun foot(s: Float) = y(s).let { y -> min(leaps.firstOrNull { s > it.lo && s < it.hi }?.foot(s, y) ?: -9f, y) }
    private val pts by lazy { way.samples(6f) }
    private val frame by lazy { Frame(way.pts) }
    /** Hauteur sous un vehicule, et son ecart a la voie. */
    fun near(p: V2): Pair<Float, Float> {
        if (!raised || !frame.near(p, 20f)) return 0f to 1e9f
        return along(p).let { (s, e) -> y(s) to e }
    }
    /** Point de la voie le plus proche, et son ecart. */
    private fun along(p: V2): Pair<Float, Float> {
        var best = 1e9f; var s = 0f; val step = way.length / (pts.size - 1)
        for (i in 1 until pts.size) { val a = pts[i - 1]; val d = pts[i] - a; val t = (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / (d.x * d.x + d.y * d.y).coerceAtLeast(1e-4f)).coerceIn(0f, 1f); val e = p.dist(a + d * t); if (e < best) { best = e; s = (i - 1 + t) * step } }
        return s to best
    }
    /** Ecarte les piles de la route des bateaux ; rend les routes qui passent dessous. half : demi-largeur du tablier. */
    fun clear(lanes: List<Lane>, half: Float): List<Lane> {
        if (leaps.isEmpty()) return emptyList()
        val shut = ArrayList<FloatArray>(); val under = lanes.filter { l -> var hit = false
            for (p in l.within(frame, half + l.half + 2f)) { val (s, e) = along(p); if (e < half + l.half + 2f) { hit = true; val r = l.half + PILE + 7f; shut += floatArrayOf(s - r, s + r) } }
            hit }
        shut.sortBy { it[0] }; val one = ArrayList<FloatArray>(); for (x in shut) { val o = one.lastOrNull(); if (o != null && x[0] <= o[1]) o[1] = max(o[1], x[1]) else one += x }
        for (x in leaps) x.arrange(one)
        return under
    }
    companion object { const val HIGH = 25f; /** Demi-epaisseur d'une pile. */ const val PILE = 3.4f }
}

/**
 * Ouvrages d'un reseau de rails : deux ponts qui se croisent se rejoignent. La hauteur ne depend que de la distance a l'eau et
 * aux stations, comptee le long des voies ; un croisement est un palier commun, ou l'on passe d'une voie a l'autre.
 */
class Decks(private val parts: List<Part>, private val land: Terrain, private val lanes: List<Lane> = emptyList()) {
    /** half : demi-largeur du tablier. */
    class Part(val span: Span, val half: Float)
    /** Rond de pierre sous un croisement en hauteur ; sans pile la ou passe un bateau. */
    class Joint(val p: V2, val y: Float, val r: Float, val wet: Boolean, val pile: Boolean)
    /** Routes de bateaux qui passent sous un pont : pas de voile haute la-dessous. */
    val under = HashSet<Lane>()
    val joints = ArrayList<Joint>()
    private val n = parts.map { max(4, ceil(it.span.way.length / STEP).toInt()) + 1 }
    private val first = n.runningFold(0) { a, b -> a + b }; private val total = first.last()
    private val at = Array(total) { V2(0f, 0f) }; private val dir = Array(total) { V2(1f, 0f) }; private val owner = IntArray(total)
    init { for (p in parts) under += p.span.clear(lanes, p.half); if (parts.any { it.span.leaps.isNotEmpty() }) solve() else for (p in parts) p.span.run { ys = null; open = emptyList(); mark = 0 } }

    private fun solve() {
        for ((k, p) in parts.withIndex()) for (i in 0 until n[k]) { val s = p.span.way.length * i / (n[k] - 1); val q = first[k] + i; at[q] = p.span.way.at(s); dir[q] = p.span.way.dir(s); owner[q] = k }
        // Casiers de 24 : chaque point pointe vers le suivant du meme casier. Tout se refait a chaque voie posee : ni boite ni liste ici.
        val head = IntArray(128 * 128) { -1 }; val then = IntArray(total)
        fun cell(p: V2, a: Int = 0, b: Int = 0) = ((floor(p.y / 24f).toInt() + b) and 127) * 128 + ((floor(p.x / 24f).toInt() + a) and 127)
        for (q in 0 until total) { val c = cell(at[q]); then[q] = head[c]; head[c] = q }
        // Voisins sur les autres voies. De biais : meme palier ; cote a cote : on compte le chemin fait dans le sens de la voie.
        val from = IntArray(total + 1); var to = IntArray(total * 4); var cost = FloatArray(total * 4); var m = 0; val level = BooleanArray(total)
        for (q in 0 until total) { from[q] = m; val p = at[q]; val e = dir[q]; val w = parts[owner[q]].half
            for (b in -1..1) for (a in -1..1) { var o = head[cell(p, a, b)]
                while (o >= 0) { if (owner[o] != owner[q]) { val x = at[o].x - p.x; val y = at[o].y - p.y; val r = max(parts[owner[o]].half, w) + 3f
                        if (x * x + y * y <= r * r) { val across = abs(e.x * dir[o].y - e.y * dir[o].x) > .4f; if (across) level[q] = true
                            if (m == to.size) { to = to.copyOf(m * 2); cost = cost.copyOf(m * 2) }
                            to[m] = o; cost[m++] = if (across) 0f else abs(x * e.x + y * e.y) } }
                    o = then[o] } } }
        from[total] = m
        /** Plus courts chemins par paliers d'une unite. */
        fun spread(most: Int, stop: FloatArray?, seeds: (Int) -> Boolean): FloatArray { val flat = stop != null // Vers l'eau, un croisement ne compte pas ; vers la station, on compte tout.
            val d = FloatArray(total) { 1e6f }; val top = IntArray(most + 1) { -1 }; var node = IntArray(total * 2); var under = IntArray(total * 2); var u = 0
            fun go(o: Int, v: Float) { if (v >= d[o] || v >= most) return; d[o] = v; if (u == node.size) { node = node.copyOf(u * 2); under = under.copyOf(u * 2) }; val b = v.toInt(); node[u] = o; under[u] = top[b]; top[b] = u++ }
            for (q in 0 until total) if (seeds(q)) go(q, 0f)
            for (b in 0..most) while (top[b] >= 0) {
                val q = node[top[b]]; top[b] = under[top[b]]; val x = d[q]; if (x.toInt() < b || stop != null && stop[q] <= DOOR) continue
                val k = owner[q]; val step = parts[k].span.way.length / (n[k] - 1)
                if (q > first[k]) go(q - 1, x + if (flat && level[q] && level[q - 1]) 0f else step)
                if (q + 1 < first[k + 1]) go(q + 1, x + if (flat && level[q] && level[q + 1]) 0f else step)
                for (l in from[q] until from[q + 1]) go(to[l], x + if (cost[l] > 0f || flat) cost[l] else at[q].dist(at[to[l]]))
            }
            return d
        }
        val doors = spread(260, null) { q -> q == first[owner[q]] || q == first[owner[q] + 1] - 1 }
        val h = FloatArray(total)
        for (top in parts.flatMap { p -> p.span.leaps.map { it.top } }.toSet()) {
            val wet = spread(110, doors) { q -> val k = owner[q]; val sp = parts[k].span; val s = sp.way.length * (q - first[k]) / (n[k] - 1); sp.leaps.any { it.top == top && it.crest(s) } }
            for (q in 0 until total) { if (wet[q] > 110f) continue; val e = max(0f, doors[q] - DOOR); if (e <= 0f) continue
                val y = top * Relief.smooth(min(1f - wet[q] / 108f, e / (e + wet[q]))); val cap = e * .8f
                h[q] = max(h[q], if (y < .01f) 0f else ((1 / y).pow(4) + (1 / cap).pow(4)).pow(-.25f)) }
        }
        // Un palier est commun aux deux voies, puis les ruptures de pente s'arrondissent.
        repeat(4) { val o = h.copyOf(); for (q in 0 until total) if (level[q] && doors[q] > DOOR) { var sum = o[q] * 2; var w = 2; for (l in from[q] until from[q + 1]) if (cost[l] == 0f) { sum += o[to[l]]; w++ }; h[q] = min(sum / w, (doors[q] - DOOR) * .8f) } }
        repeat(3) { val o = h.copyOf(); for (q in 1 until total - 1) if (!level[q] && owner[q - 1] == owner[q] && owner[q + 1] == owner[q]) h[q] = o[q] * .5f + (o[q - 1] + o[q + 1]) * .25f }
        for ((k, p) in parts.withIndex()) {
            p.span.ys = h.copyOfRange(first[k], first[k + 1])
        }
        for ((k, p) in parts.withIndex()) {
            val sp = p.span; if (!sp.raised) { sp.open = emptyList(); sp.mark = 0; continue }
            fun met(q: Int, e: V2): Boolean {
                for (b in -1..1) for (a in -1..1) { var o = head[cell(e, a, b)]
                    while (o >= 0) { if (owner[o] != k && abs(h[o] - h[q]) < 5f) { val x = e.x - at[o].x; val y = e.y - at[o].y; val w = dir[o]; if (abs(x * w.x + y * w.y) < STEP && abs(x * w.y - y * w.x) < parts[owner[o]].half - .6f) return true }; o = then[o] } }
                return false
            }
            sp.open = listOf(-1f, 1f).map { side -> BooleanArray(n[k]) { i -> val q = first[k] + i; h[q] > .3f && met(q, at[q] + dir[q].perp() * (side * (p.half - .8f))) } }
            sp.mark = sp.leaps.fold(1) { a, x -> a * 31 + x.mark() } + 31 * sp.ys!!.fold(7) { a, y -> a * 31 + (y * 20).roundToInt() } + sp.open.fold(3) { a, l -> a * 31 + l.contentHashCode() }
        }
        // Croisements francs, en hauteur.
        for (q in 0 until total - 1) { if (!level[q] || h[q] < 2.5f || owner[q + 1] != owner[q]) continue
            for (l in from[q] until from[q + 1]) { val o = to[l]; if (o <= q || o + 1 >= total || owner[o + 1] != owner[o]) continue
                val a = at[q + 1] - at[q]; val b = at[o + 1] - at[o]; val c = a.x * b.y - a.y * b.x; if (abs(c) < .3f * a.len * b.len) continue
                val w = at[o] - at[q]; val t = (w.x * b.y - w.y * b.x) / c; val u = (w.x * a.y - w.y * a.x) / c; if (t !in 0f..1f || u !in 0f..1f) continue
                val x = at[q] + a * t; val r = max(parts[owner[q]].half, parts[owner[o]].half) * 1.32f
                if (joints.none { it.p.dist(x) < 9f }) land.water(x, -2f).let { wet -> joints += Joint(x, h[q], r, wet, !wet || lanes.none { it.passes(x, r * .66f + 3f) }) } } }
    }
    companion object { private const val STEP = 4f; private const val DOOR = 13f }
}

/**
 * Rues en pente : les ponts du reseau routier et leurs rampes. La hauteur ne depend que de la distance a l'eau, comptee
 * le long des rues : une seule pente reguliere, continue a chaque carrefour, et a plat aux portes des maisons.
 */
class Slopes(private val net: Roads, private val land: Terrain, /** Hauteur d'une colline que les rues grimpent. */ private val brow: (V2) -> Float = { 0f }) {
    /** wet : bouts du troncon au-dessus de l'eau, de 0 a 1 ; null sur la terre ferme. */
    inner class Piece(val i: Int, val j: Int, val wet: ClosedFloatingPointRange<Float>?, private val top: Float) {
        val a = Cell.pos(i); val b = Cell.pos(j); private val full = a.dist(b); private val l = ramp(i, j); private val pad = pad(i, j)
        private fun run(t: Float) = (t * full - pad).coerceIn(0f, l)
        private val w0 = wet?.let { run(it.start) } ?: 0f; private val w1 = wet?.let { run(it.endInclusive) } ?: 0f
        fun y(t: Float): Float {
            val x = run(t)
            var h = 0f
            for ((best, far) in listOf(TOP to high, LOW to low)) {
                var d = min((far[i] ?: 1e6f) + x, (far[j] ?: 1e6f) + l - x)
                if (wet != null && top == best) d = min(d, if (x in w0..w1) 0f else min(abs(x - w0), abs(x - w1)))
                h = max(h, best * Relief.smooth(1f - d / (best * RUN)))
            }
            // Au seuil d'une maison ou d'un batiment, la rue est au sol.
            val door = min((flat[i] ?: 1e6f) + x, (flat[j] ?: 1e6f) + l - x) - 8f
            return h * Relief.smooth(door / (h * RUN * .8f).coerceAtLeast(12f))
        }
    }
    /** Un carrefour est un palier : la pente ne reprend qu'apres lui, et sa longueur ne compte pas dans la rampe. Deux rues en angle aigu se separent plus loin. */
    private fun pad(c: Int, n: Int): Float { val w = net.around(c).filter { !net.fast(c, it) }; if (w.size <= 2) return 0f
        val o = Cell.pos(c); val d = (Cell.pos(n) - o).unit(); return if (w.any { m -> m != n && (Cell.pos(m) - o).unit().let { it.x * d.x + it.y * d.y } > .6f }) min(26f, o.dist(Cell.pos(n)) * .5f - 4f) else 15f }
    private fun ramp(i: Int, j: Int) = Cell.pos(i).dist(Cell.pos(j)) - pad(i, j) - pad(j, i)
    private val high: Map<Int, Float>; private val low: Map<Int, Float>; private val flat: Map<Int, Float>
    val pieces: List<Piece>
    init {
        // Un pont est une suite de troncons mouilles ; une rue qui ne fait que longer la rive reste au ras de l'eau.
        val left = net.wet.toMutableSet(); val tops = HashMap<Int, Float>(); val spans = HashMap<Int, ClosedFloatingPointRange<Float>>()
        for (k in net.wet) { val (a, b) = Cell.ends(k); val p = Cell.pos(a); val q = Cell.pos(b); val w = (0..40).filter { land.water(p + (q - p) * (it / 40f), 1f) }; if (w.isNotEmpty()) spans[k] = w.first() / 40f..w.last() / 40f }
        while (left.isNotEmpty()) {
            val run = arrayListOf(left.first().also { left -= it }); var i = 0; var wide = 0f
            while (i < run.size) { val k = run[i++]; val (a, b) = Cell.ends(k); spans[k]?.let { wide += (it.endInclusive - it.start) * Cell.pos(a).dist(Cell.pos(b)) }
                for (c in intArrayOf(a, b)) for (n in net.around(c)) Cell.key(c, n).let { if (left.remove(it)) run += it } }
            for (k in run) tops[k] = if (wide < 26f) LOW else TOP
        }
        fun reach(from: Map<Int, Float>, most: Float): Map<Int, Float> {
            val d = HashMap(from); val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second }); for ((c, x) in from) q += c to x
            while (q.isNotEmpty()) { val (c, x) = q.poll()!!; if (x > d.getValue(c)) continue
                for (n in net.around(c)) { if (net.fast(c, n)) continue; val e = x + ramp(c, n); if (e < most && e < (d[n] ?: 1e6f)) { d[n] = e; q += n to e } } }
            return d
        }
        fun banks(top: Float): Map<Int, Float> { val o = HashMap<Int, Float>()
            for ((k, r) in spans) if (tops[k] == top) { val (a, b) = Cell.ends(k); val l = Cell.pos(a).dist(Cell.pos(b)); val e = ramp(a, b); val pa = pad(a, b)
                val from = (r.start * l - pa).coerceIn(0f, e); val to = (r.endInclusive * l - pa).coerceIn(0f, e)
                o[a] = min(o[a] ?: 1e6f, from); o[b] = min(o[b] ?: 1e6f, e - to) }
            return o }
        high = reach(banks(TOP), TOP * RUN); low = reach(banks(LOW), LOW * RUN)
        flat = if (net.wet.isEmpty()) emptyMap() else reach(net.dead.filter { net.around(it).isNotEmpty() }.associateWith { if (it in net.homes) 0f else -LOT }, 160f)
        val near = net.wet + (high.keys + low.keys).flatMap { c -> net.around(c).filter { !net.fast(c, it) }.map { Cell.key(c, it) } }
        pieces = near.toSet().map { k -> val (i, j) = Cell.ends(k); Piece(i, j, spans[k], tops[k] ?: 0f) }
    }
    /** Troncon sous ce point, et la part parcourue. */
    fun at(p: V2): Pair<Piece, Float>? {
        var best = 20f; var o: Pair<Piece, Float>? = null
        for (q in pieces) { val d = q.b - q.a; val t = (((p.x - q.a.x) * d.x + (p.y - q.a.y) * d.y) / (d.x * d.x + d.y * d.y)).coerceIn(0f, 1f); val e = p.dist(q.a + d * t); if (e < best) { best = e; o = q to t } }
        return o
    }
    /** Rues autour des ponts, celles qui restent au sol comprises. */
    private inner class Bit(val i: Int, val j: Int, val q: Piece?) { val a = Cell.pos(i); private val b = Cell.pos(j); private val d = b - a; private val n = d.x * d.x + d.y * d.y; var t = 0f; var e = 0f
        fun meet(p: V2) { t = (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / n).coerceIn(0f, 1f); e = p.dist(a + d * t) } }
    private val bits = if (pieces.isEmpty()) emptyList() else { val on = pieces.mapTo(HashSet()) { Cell.key(it.i, it.j) }
        val by = net.nodes.filter { c -> val p = Cell.pos(c); pieces.any { distToSegment(p, it.a, it.b) < 70f } }
        pieces.map { Bit(it.i, it.j, it) } + by.flatMap { c -> net.around(c).filter { !net.fast(c, it) }.map { Cell.key(c, it) } }.distinct().filter { it !in on }.map { k -> Cell.ends(k).let { (i, j) -> Bit(i, j, null) } } }
    private val around = HashMap<Int, List<Bit>>()
    /** Hauteur d'un pont et de ses rampes. Pres d'un carrefour, les rues qui s'y rejoignent se fondent selon leur distance : la surface reste d'un seul tenant. */
    /** Appele a la fois par l'image et par le fil des maillages. */
    @Synchronized fun deck(p: V2): Float {
        if (bits.isEmpty()) return 0f
        // Seules comptent les rues voisines : elles sont rangees une fois pour toutes par carre de quarante.
        val gx = kotlin.math.floor(p.x / 40f).toInt(); val gy = kotlin.math.floor(p.y / 40f).toInt()
        val here = around.getOrPut(gx * 4096 + gy) { val mx = gx * 40f + 20f; val my = gy * 40f + 20f; bits.filter { abs(it.a.x - mx) <= 111f && abs(it.a.y - my) <= 111f } }
        var best: Bit? = null; for (x in here) { if (abs(x.a.x - p.x) > 90f || abs(x.a.y - p.y) > 90f) { x.e = 1e9f; continue }; x.meet(p); if (x.e < (best?.e ?: EDGE)) best = x }
        val o = best ?: return 0f; var sum = 0f; var all = 0f
        for (x in here) if (x.e < REACH && (x.i == o.i || x.j == o.j || x.i == o.j || x.j == o.i)) { val w = ((1f - x.e / REACH) / (x.e + 2f)).let { it * it }; all += w; x.q?.let { sum += w * it.y(x.t) } }
        return sum / all
    }
    private val up = net.climbs.map { k -> Cell.ends(k).let { (a, b) -> Cell.pos(a) to Cell.pos(b) } }
    /** Rien ne quitte le sol. */
    val level get() = pieces.isEmpty() && up.isEmpty()
    fun y(p: V2): Float { val d = if (pieces.isEmpty()) 0f else deck(p); return if (up.isEmpty() || up.none { (a, b) -> distToSegment(p, a, b) < 20f }) d else max(d, brow(p)) }
    /** Dessous de l'ouvrage : plein sur la terre, une arche au-dessus de chaque bras d'eau. */
    fun foot(p: V2, y: Float): Float {
        val (q, t) = at(p) ?: return -9f; val w = q.wet; if (w == null || t !in w) return -9f
        // Une pile tous les troncons ; le haut de l'arche suit le tablier.
        val u = abs((t - w.start) / (w.endInclusive - w.start).coerceAtLeast(.01f) * 2 - 1) * 1.14f
        return if (u >= 1f) -27f else min(y - 2.6f, -9f + (y + 6.4f) * sqrt(1 - u * u))
    }
    companion object { /** Hauteur d'un pont, et longueur de rampe par unite de hauteur. */ const val TOP = 19f; const val LOW = 2.5f; const val RUN = 5f; /** Un parking est a plat jusqu'a son bord. */ private const val LOT = 18f; /** Portee du fondu entre deux rues, et limite de la chaussee et de ses conges. */ private const val REACH = 28f; private const val EDGE = 27f }
}
