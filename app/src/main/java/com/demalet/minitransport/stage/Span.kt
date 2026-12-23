package com.demalet.minitransport.stage

import com.demalet.minitransport.core.*
import kotlin.math.*

/** Profil d'une voie dans la maquette : elle s'eleve a l'approche de l'eau et passe assez haut pour les bateaux. */
class Span(val way: Track, land: Terrain) {
    /** Traversees : debut et fin de l'eau, debut et fin des rampes, hauteur. */
    class Leap(val a: Float, val b: Float, val from: Float, val to: Float, val top: Float) {
        private val up = a + min((b - a) * .34f, 34f); private val down = b - min((b - a) * .34f, 34f)
        fun y(s: Float) = if (s <= from || s >= to) 0f else top * min(Relief.smooth((s - from) / (up - from)), Relief.smooth((to - s) / (to - down)))
        /** Partie de la traversee ou l'ouvrage doit etre au plus haut. */
        fun crest(s: Float) = s in up..down
        /** Dessous de l'ouvrage : plein sur la terre, en arches sur l'eau. */
        fun foot(s: Float, y: Float = y(s)): Float {
            if (s <= a || s >= b) return -9f
            val n = if (b - a < 118f) 1 else ((b - a) / 84f).roundToInt().let { it + 1 - it % 2 }; val w = (b - a) / n; val u = ((s - a) % w) / w * 2 - 1; val k = abs(u) * (w / 2) / (w / 2 - 3.4f)
            return if (k >= 1f) -27f else min(y - 2.6f, -9f + (y + 6.4f) * sqrt(1 - k * k))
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
    fun foot(s: Float) = y(s).let { y -> min(leaps.firstOrNull { s > it.a && s < it.b }?.foot(s, y) ?: -9f, y) }
    private val pts by lazy { way.samples(6f) }
    private val frame by lazy { Frame(way.pts) }
    /** Hauteur sous un vehicule, et son ecart a la voie. */
    fun near(p: V2): Pair<Float, Float> {
        if (!raised || !frame.near(p, 20f)) return 0f to 1e9f
        var best = 1e9f; var s = 0f; val step = way.length / (pts.size - 1)
        for (i in 1 until pts.size) { val a = pts[i - 1]; val d = pts[i] - a; val t = (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / (d.x * d.x + d.y * d.y).coerceAtLeast(1e-4f)).coerceIn(0f, 1f); val e = p.dist(a + d * t); if (e < best) { best = e; s = (i - 1 + t) * step } }
        return y(s) to best
    }
    companion object { const val HIGH = 25f }
}

/**
 * Ouvrages d'un reseau de rails : deux ponts qui se croisent se rejoignent. La hauteur ne depend que de la distance a l'eau et
 * aux stations, comptee le long des voies ; un croisement est un palier commun, ou l'on passe d'une voie a l'autre.
 */
class Decks(private val parts: List<Part>, private val land: Terrain) {
    /** half : demi-largeur du tablier. */
    class Part(val span: Span, val half: Float)
    /** Rond de pierre sous un croisement en hauteur. */
    class Joint(val p: V2, val y: Float, val r: Float, val wet: Boolean)
    val joints = ArrayList<Joint>()
    private val n = parts.map { max(4, ceil(it.span.way.length / STEP).toInt()) + 1 }
    private val first = n.runningFold(0) { a, b -> a + b }; private val total = first.last()
    private val at = Array(total) { V2(0f, 0f) }; private val dir = Array(total) { V2(1f, 0f) }; private val owner = IntArray(total)
    init { if (parts.any { it.span.leaps.isNotEmpty() }) solve() else for (p in parts) p.span.run { ys = null; open = emptyList(); mark = 0 } }

    private fun solve() {
        for ((k, p) in parts.withIndex()) for (i in 0 until n[k]) { val s = p.span.way.length * i / (n[k] - 1); val q = first[k] + i; at[q] = p.span.way.at(s); dir[q] = p.span.way.dir(s); owner[q] = k }
        val grid = HashMap<Int, ArrayList<Int>>(); fun cell(v: Float) = floor(v / 24f).toInt()
        for (q in 0 until total) grid.getOrPut(cell(at[q].y) * 4096 + cell(at[q].x)) { ArrayList() } += q
        // Voisins sur les autres voies. De biais : meme palier ; cote a cote : on compte le chemin fait dans le sens de la voie.
        val links = arrayOfNulls<ArrayList<Pair<Int, Float>>>(total); val level = BooleanArray(total)
        for (q in 0 until total) for (b in -1..1) for (a in -1..1) for (o in grid[(cell(at[q].y) + b) * 4096 + cell(at[q].x) + a] ?: continue) {
            if (owner[o] == owner[q]) continue; val d = at[o] - at[q]; if (d.len > max(parts[owner[o]].half, parts[owner[q]].half) + 3f) continue
            val across = abs(dir[q].x * dir[o].y - dir[q].y * dir[o].x) > .4f
            if (across) level[q] = true
            (links[q] ?: ArrayList<Pair<Int, Float>>().also { links[q] = it }) += o to if (across) 0f else abs(d.x * dir[q].x + d.y * dir[q].y)
        }
        fun spread(from: List<Pair<Int, Float>>, most: Float, stop: FloatArray?): FloatArray {
            val d = FloatArray(total) { 1e6f }; val todo = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second })
            for ((q, x) in from) if (x < d[q]) { d[q] = x; todo += q to x }
            while (todo.isNotEmpty()) {
                val (q, x) = todo.poll()!!; if (x > d[q] || stop != null && stop[q] <= DOOR) continue
                fun go(o: Int, e: Float) { val v = x + e; if (v < d[o] && v < most) { d[o] = v; todo += o to v } }
                val k = owner[q]; val step = parts[k].span.way.length / (n[k] - 1)
                for (o in intArrayOf(q - 1, q + 1)) if (o >= first[k] && o < first[k + 1]) go(o, if (level[q] && level[o]) 0f else step)
                links[q]?.forEach { (o, e) -> go(o, e) }
            }
            return d
        }
        val doors = spread(parts.indices.flatMap { listOf(first[it] to 0f, first[it + 1] - 1 to 0f) }, 260f, null)
        val h = FloatArray(total)
        for (top in parts.flatMap { p -> p.span.leaps.map { it.top } }.toSet()) {
            val wet = spread((0 until total).filter { q -> val sp = parts[owner[q]].span; val s = sp.way.length * (q - first[owner[q]]) / (n[owner[q]] - 1); sp.leaps.any { it.top == top && it.crest(s) } }.map { it to 0f }, 110f, doors)
            for (q in 0 until total) { if (wet[q] > 110f) continue; val e = max(0f, doors[q] - DOOR); if (e <= 0f) continue
                val y = top * Relief.smooth(min(1f - wet[q] / 108f, e / (e + wet[q]))); val cap = e * .8f
                h[q] = max(h[q], if (y < .01f) 0f else ((1 / y).pow(4) + (1 / cap).pow(4)).pow(-.25f)) }
        }
        // Les ruptures de pente s'arrondissent, sans toucher aux paliers.
        repeat(3) { val o = h.copyOf(); for (q in 1 until total - 1) if (!level[q] && owner[q - 1] == owner[q] && owner[q + 1] == owner[q]) h[q] = o[q] * .5f + (o[q - 1] + o[q + 1]) * .25f }
        for ((k, p) in parts.withIndex()) {
            p.span.ys = h.copyOfRange(first[k], first[k + 1])
        }
        for ((k, p) in parts.withIndex()) {
            val sp = p.span; if (!sp.raised) { sp.open = emptyList(); sp.mark = 0; continue }
            val near = parts.filterIndexed { j, _ -> j != k }
            sp.open = listOf(-1f, 1f).map { side -> BooleanArray(n[k]) { i -> val q = first[k] + i; h[q] > .3f && (at[q] + dir[q].perp() * (side * (p.half - .8f))).let { e -> near.any { o -> val (y, d) = o.span.near(e); d < o.half - .6f && abs(y - h[q]) < 5f } } } }
            sp.mark = 31 * sp.ys!!.fold(7) { a, y -> a * 31 + (y * 20).roundToInt() } + sp.open.fold(3) { a, l -> a * 31 + l.contentHashCode() }
        }
        // Croisements francs, en hauteur.
        for (q in 0 until total - 1) { if (!level[q] || h[q] < 2.5f || owner[q + 1] != owner[q]) continue
            for ((o, _) in links[q].orEmpty()) { if (o <= q || o + 1 >= total || owner[o + 1] != owner[o]) continue
                val a = at[q + 1] - at[q]; val b = at[o + 1] - at[o]; val c = a.x * b.y - a.y * b.x; if (abs(c) < .3f * a.len * b.len) continue
                val w = at[o] - at[q]; val t = (w.x * b.y - w.y * b.x) / c; val u = (w.x * a.y - w.y * a.x) / c; if (t !in 0f..1f || u !in 0f..1f) continue
                val x = at[q] + a * t; val r = max(parts[owner[q]].half, parts[owner[o]].half) * 1.32f
                if (joints.none { it.p.dist(x) < 9f }) joints += Joint(x, h[q], r, land.water(x, -2f)) } }
    }
    companion object { private const val STEP = 4f; private const val DOOR = 13f }
}

/**
 * Rues en pente : les ponts du reseau routier et leurs rampes. La hauteur ne depend que de la distance a l'eau, comptee
 * le long des rues : une seule pente reguliere, continue a chaque carrefour, et a plat aux portes des maisons.
 */
class Slopes(private val net: Roads, private val land: Terrain) {
    /** wet : bouts du troncon au-dessus de l'eau, de 0 a 1 ; null sur la terre ferme. */
    inner class Piece(val i: Int, val j: Int, val wet: ClosedFloatingPointRange<Float>?, private val top: Float) {
        val a = Cell.pos(i); val b = Cell.pos(j); private val full = a.dist(b); private val l = ramp(i, j); private val pad = pad(i)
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
    /** Un carrefour est un palier : la pente ne reprend qu'apres lui, et sa longueur ne compte pas dans la rampe. */
    private fun pad(c: Int) = if (net.around(c).count { !net.fast(c, it) } > 2) 15f else 0f
    private fun ramp(i: Int, j: Int) = Cell.pos(i).dist(Cell.pos(j)) - pad(i) - pad(j)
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
            for ((k, r) in spans) if (tops[k] == top) { val (a, b) = Cell.ends(k); val l = Cell.pos(a).dist(Cell.pos(b)); val e = ramp(a, b); val pa = pad(a)
                val from = (r.start * l - pa).coerceIn(0f, e); val to = (r.endInclusive * l - pa).coerceIn(0f, e)
                o[a] = min(o[a] ?: 1e6f, from); o[b] = min(o[b] ?: 1e6f, e - to) }
            return o }
        high = reach(banks(TOP), TOP * RUN); low = reach(banks(LOW), LOW * RUN)
        flat = if (net.wet.isEmpty()) emptyMap() else reach(net.dead.filter { net.around(it).isNotEmpty() }.associateWith { 0f }, 160f)
        val near = net.wet + (high.keys + low.keys).flatMap { c -> net.around(c).filter { !net.fast(c, it) }.map { Cell.key(c, it) } }
        pieces = near.toSet().map { k -> val (i, j) = Cell.ends(k); Piece(i, j, spans[k], tops[k] ?: 0f) }
    }
    /** Troncon sous ce point, et la part parcourue. */
    fun at(p: V2): Pair<Piece, Float>? {
        var best = 15f; var o: Pair<Piece, Float>? = null
        for (q in pieces) { val d = q.b - q.a; val t = (((p.x - q.a.x) * d.x + (p.y - q.a.y) * d.y) / (d.x * d.x + d.y * d.y)).coerceIn(0f, 1f); val e = p.dist(q.a + d * t); if (e < best) { best = e; o = q to t } }
        return o
    }
    fun y(p: V2) = at(p)?.let { (q, t) -> q.y(t) } ?: 0f
    /** Dessous de l'ouvrage : plein sur la terre, une arche au-dessus de chaque bras d'eau. */
    fun foot(p: V2, y: Float): Float {
        val (q, t) = at(p) ?: return -9f; val w = q.wet; if (w == null || t !in w) return -9f
        // Une pile tous les troncons ; le haut de l'arche suit le tablier.
        val u = abs((t - w.start) / (w.endInclusive - w.start).coerceAtLeast(.01f) * 2 - 1) * 1.14f
        return if (u >= 1f) -27f else min(y - 2.6f, -9f + (y + 6.4f) * sqrt(1 - u * u))
    }
    companion object { /** Hauteur d'un pont, et longueur de rampe par unite de hauteur. */ const val TOP = 19f; const val LOW = 2.5f; const val RUN = 5f }
}
