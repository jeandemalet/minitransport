package com.demalet.minitransport.stage

import com.demalet.minitransport.core.V2
import kotlin.math.*

/** Sommets d'un modele : position, normale, couleur. alpha 1 : couleur propre ; alpha 0 : multiple de la teinte du moment. */
class Mesh {
    var v = FloatArray(1024); var n = FloatArray(1024); var c = IntArray(342); var count = 0; private set
    var idx = IntArray(1024); var size = 0; private set

    /** Relief sous la piece : chaque sommet monte avec le sol. */
    var lift: ((Float, Float) -> Float)? = null

    fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, col: Int): Int {
        if (count * 3 + 3 > v.size) { v = v.copyOf(v.size * 2); n = n.copyOf(n.size * 2); c = c.copyOf(v.size / 3 + 1) }
        val i = count * 3
        v[i] = x; v[i + 1] = y + (lift?.invoke(x, z) ?: 0f); v[i + 2] = z
        val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        n[i] = nx / l; n[i + 1] = ny / l; n[i + 2] = nz / l; c[count] = col
        return count++
    }
    fun tri(a: Int, b: Int, d: Int) {
        if (size + 3 > idx.size) idx = idx.copyOf(idx.size * 2)
        // La face regarde du cote de ses normales : l'ordre des sommets n'a pas a etre pense.
        val ux = v[b * 3] - v[a * 3]; val uy = v[b * 3 + 1] - v[a * 3 + 1]; val uz = v[b * 3 + 2] - v[a * 3 + 2]
        val wx = v[d * 3] - v[a * 3]; val wy = v[d * 3 + 1] - v[a * 3 + 1]; val wz = v[d * 3 + 2] - v[a * 3 + 2]
        val gx = uy * wz - uz * wy; val gy = uz * wx - ux * wz; val gz = ux * wy - uy * wx
        val s = gx * (n[a * 3] + n[b * 3] + n[d * 3]) + gy * (n[a * 3 + 1] + n[b * 3 + 1] + n[d * 3 + 1]) + gz * (n[a * 3 + 2] + n[b * 3 + 2] + n[d * 3 + 2])
        idx[size++] = a; if (s >= 0) { idx[size++] = b; idx[size++] = d } else { idx[size++] = d; idx[size++] = b }
    }
    fun quad(a: Int, b: Int, d: Int, e: Int) { tri(a, b, d); tri(a, d, e) }
    /** Face d'un sol : tournee vers le ciel, meme dans une paroi ou les normales des sommets s'y trompent. */
    private fun turf(a: Int, b: Int, d: Int) {
        val ny = (v[b * 3 + 2] - v[a * 3 + 2]) * (v[d * 3] - v[a * 3]) - (v[b * 3] - v[a * 3]) * (v[d * 3 + 2] - v[a * 3 + 2])
        if (size + 3 > idx.size) idx = idx.copyOf(idx.size * 2)
        idx[size++] = a; if (ny >= 0) { idx[size++] = b; idx[size++] = d } else { idx[size++] = d; idx[size++] = b }
    }
    fun ground(a: Int, b: Int, d: Int, e: Int) { turf(a, b, d); turf(a, d, e) }

    /** Facette plane : ses normales sont les siennes. */
    fun face(col: Int, vararg p: Float) {
        val m = p.size / 3
        val ux = p[3] - p[0]; val uy = p[4] - p[1]; val uz = p[5] - p[2]; val wx = p[6] - p[0]; val wy = p[7] - p[1]; val wz = p[8] - p[2]
        val nx = uy * wz - uz * wy; val ny = uz * wx - ux * wz; val nz = ux * wy - uy * wx
        val first = count
        for (i in 0 until m) vertex(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], nx, ny, nz, col)
        for (i in 1 until m - 1) tri(first, first + i, first + i + 1)
    }

    /** Pan de toit : toujours tourne vers le ciel, quel que soit l'ordre des points. */
    fun slope(col: Int, vararg p: Float) {
        val ny = (p[5] - p[2]) * (p[6] - p[0]) - (p[3] - p[0]) * (p[8] - p[2])
        if (ny >= 0f) face(col, *p) else face(col, *FloatArray(p.size) { p[(p.size / 3 - 1 - it / 3) * 3 + it % 3] })
    }

    /** Contour (plan du sol) monte de y0 a y1, arete du haut arrondie de b. Le contour peut etre creux, comme une etoile. */
    fun extrude(poly: List<V2>, y0: Float, y1: Float, b: Float, col: Int, top: Int = col, smooth: Boolean = false) {
        val area = poly.indices.sumOf { i -> val p = poly[i]; val q = poly[(i + 1) % poly.size]; (p.x * q.y - q.x * p.y).toDouble() }
        val p = if (area < 0) poly.reversed() else poly
        val m = p.size
        // Sens direct dans le repere x, z : la normale sortante d'une arete est (dz, -dx).
        val e = List(m) { i -> (p[(i + 1) % m] - p[i]).unit().let { V2(it.y, -it.x) } }
        fun inset(i: Int, d: Float): V2 { val a = e[(i + m - 1) % m]; val z = e[i]; return p[i] - (a + z) * (d / max(.35f, 1 + a.x * z.x + a.y * z.y)) }
        val steps = if (b > 0f) 3 else 0
        val rings = ArrayList<Triple<Float, Float, Float>>()   // retrait, hauteur, inclinaison de la normale
        rings += Triple(0f, y0, 0f); rings += Triple(0f, y1 - b, 0f)
        for (k in 1..steps) { val t = PI.toFloat() / 2 * k / steps; rings += Triple(b * (1 - cos(t)), y1 - b + b * sin(t), t) }
        for (i in 0 until m) {
            val j = (i + 1) % m
            var pa = -1; var pb = -1
            for ((d, y, t) in rings) {
                val na = if (smooth) (e[(i + m - 1) % m] + e[i]).unit() else e[i]; val nb = if (smooth) (e[i] + e[j]).unit() else e[i]
                val a = inset(i, d); val q = inset(j, d); val h = cos(t); val up = sin(t)
                val ia = vertex(a.x, y, a.y, na.x * h, up, na.y * h, col); val ib = vertex(q.x, y, q.y, nb.x * h, up, nb.y * h, col)
                if (pa >= 0) quad(pa, pb, ib, ia)
                pa = ia; pb = ib
            }
        }
        cap(List(m) { inset(it, if (b > 0f) b else 0f) }, y1, top)
    }
    /** Dessus plat, decoupe en oreilles. */
    fun cap(p: List<V2>, y: Float, col: Int, up: Float = 1f) {
        val first = count
        for (q in p) vertex(q.x, y, q.y, 0f, up, 0f, col)
        val left = p.indices.toMutableList()
        fun cross(a: V2, b: V2, c: V2) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        var guard = 0
        while (left.size > 3 && guard++ < 2000) {
            val k = left.indices.firstOrNull { i ->
                val a = p[left[(i + left.size - 1) % left.size]]; val b = p[left[i]]; val c = p[left[(i + 1) % left.size]]
                cross(a, b, c) > 1e-7f && left.none { o -> val q = p[o]; q != a && q != b && q != c && cross(a, b, q) >= 0 && cross(b, c, q) >= 0 && cross(c, a, q) >= 0 }
            } ?: break
            tri(first + left[(k + left.size - 1) % left.size], first + left[k], first + left[(k + 1) % left.size]); left.removeAt(k)
        }
        for (i in 1 until left.size - 1) tri(first + left[0], first + left[i], first + left[i + 1])
    }
    fun box(x0: Float, x1: Float, z0: Float, z1: Float, y0: Float, y1: Float, b: Float, col: Int, top: Int = col) = extrude(listOf(V2(x0, z0), V2(x1, z0), V2(x1, z1), V2(x0, z1)), y0, y1, b, col, top)
    fun pill(x0: Float, x1: Float, z0: Float, z1: Float, r: Float, y0: Float, y1: Float, b: Float, col: Int, top: Int = col) = extrude(round(x0, x1, z0, z1, r), y0, y1, b, col, top, true)

    /** Volume de revolution, axe vertical : profil (rayon, hauteur) de bas en haut. */
    fun lathe(x: Float, z: Float, profile: List<Pair<Float, Float>>, sides: Int, col: (Int) -> Int) {
        for (k in 0 until profile.size - 1) {
            val (r0, y0) = profile[k]; val (r1, y1) = profile[k + 1]; val ny = r0 - r1; val nr = y1 - y0
            var a0 = -1; var a1 = -1
            for (i in 0..sides) { val a = 2 * PI.toFloat() * i / sides; val ca = cos(a); val sa = sin(a)
                val i0 = vertex(x + ca * r0, y0, z + sa * r0, ca * nr, ny, sa * nr, col(k)); val i1 = vertex(x + ca * r1, y1, z + sa * r1, ca * nr, ny, sa * nr, col(k))
                if (a0 >= 0) quad(a0, i0, i1, a1); a0 = i0; a1 = i1 }
        }
    }
    fun ball(x: Float, y: Float, z: Float, r: Float, col: Int, squash: Float = 1f, sides: Int = 12) {
        val rows = sides / 2; var prev = -1
        for (j in 0..rows) { val t = PI.toFloat() * j / rows - PI.toFloat() / 2; val first = count
            for (i in 0..sides) { val a = 2 * PI.toFloat() * i / sides; val nx = cos(t) * cos(a); val nz = cos(t) * sin(a); val ny = sin(t)
                vertex(x + nx * r, y + ny * r * squash, z + nz * r, nx, ny / squash, nz, col) }
            if (prev >= 0) for (i in 0 until sides) quad(prev + i, prev + i + 1, first + i + 1, first + i)
            prev = first }
    }
    /** foot : hauteur du dessous, pour une arche ou un remblai ; sinon l'epaisseur est constante. */
    /** Ruban le long d'un trace, a section trapezoidale. y : hauteur du dessus en fonction de la distance parcourue. */
    fun ribbon(pts: List<V2>, w: Float, thick: Float, col: Int, side: Int = col, off: Float = 0f, ends: Boolean = true, foot: ((Float) -> Float)? = null, /** Couleur au fil du ruban. */ hue: ((Float) -> Int)? = null, y: (Float) -> Float) {
        var p = pts.filterIndexed { i, q -> i == 0 || q.dist(pts[i - 1]) > .05f }
        // Sur un sol vallonne, un long segment se coupe en petits pour epouser le relief.
        if (lift != null) { val o = ArrayList<V2>(); for (i in p.indices) { if (i > 0) { val a = p[i - 1]; val k = ceil(a.dist(p[i]) / 14f).toInt(); for (j in 1 until k) o += a + (p[i] - a) * (j / k.toFloat()) }; o += p[i] }; p = o }
        if (p.size < 2) return
        val h = w / 2; val chamfer = min(1f, thick * .35f); var s = 0f; var last: IntArray? = null
        for (i in p.indices) {
            if (i > 0) s += p[i].dist(p[i - 1])
            val col = hue?.invoke(s) ?: col; val side = if (hue == null) side else col
            val a = if (i > 0) (p[i] - p[i - 1]).unit() else (p[1] - p[0]).unit(); val b = if (i < p.size - 1) (p[i + 1] - p[i]).unit() else a
            val m = a.perp() + b.perp(); val t = m.unit(); val k = 1f / max(.4f, t.x * a.perp().x + t.y * a.perp().y); val yy = y(s)
            val low = foot?.invoke(s) ?: (yy - thick)
            fun at(d: Float) = p[i] + t * ((d + off) * k)
            val l = at(-h); val li = at(-h + chamfer); val ri = at(h - chamfer); val r = at(h)
            val row = intArrayOf(vertex(l.x, low, l.y, -t.x, 0f, -t.y, side), vertex(l.x, yy - chamfer, l.y, -t.x, .3f, -t.y, side), vertex(l.x, yy - chamfer, l.y, -t.x, 1.4f, -t.y, col), vertex(li.x, yy, li.y, 0f, 1f, 0f, col),
                vertex(ri.x, yy, ri.y, 0f, 1f, 0f, col), vertex(r.x, yy - chamfer, r.y, t.x, 1.4f, t.y, col), vertex(r.x, yy - chamfer, r.y, t.x, .3f, t.y, side), vertex(r.x, low, r.y, t.x, 0f, t.y, side))
            last?.let { o -> for (j in intArrayOf(0, 2, 3, 4, 6)) quad(o[j], o[j + 1], row[j + 1], row[j]) }
            last = row
        }
        if (ends) for ((q, z) in listOf(p.first() to y(0f), p.last() to y(s))) disc(q + (if (off == 0f) V2(0f, 0f) else V2(0f, 0f)), h, z, thick, col, side)
    }
    fun disc(q: V2, r: Float, y: Float, thick: Float, col: Int, side: Int = col, n: Int = 20) = extrude((0 until n).map { val a = 2 * PI.toFloat() * it / n; V2(q.x + cos(a) * r, q.y + sin(a) * r) }, y - thick, y, min(1f, thick * .35f), side, col, true)
    /** Ruban drape : d'un bord a l'autre, chaque point prend la hauteur du sol sous lui. Deux rues qui se rejoignent en pente n'ont plus de marche. */
    fun sheet(pts: List<V2>, w: Float, thick: Float, col: Int, side: Int = col, foot: ((V2, Float) -> Float)? = null, y: (V2) -> Float) {
        val p = pts.filterIndexed { i, q -> i == 0 || q.dist(pts[i - 1]) > .05f }; if (p.size < 2) return
        val rows = max(2, (w / 5f).roundToInt()); var last: IntArray? = null
        for (i in p.indices) {
            val a = if (i > 0) (p[i] - p[i - 1]).unit() else (p[1] - p[0]).unit(); val b = if (i < p.size - 1) (p[i + 1] - p[i]).unit() else a
            val m = a.perp() + b.perp(); val t = m.unit(); val k = w / 2 / max(.4f, t.x * a.perp().x + t.y * a.perp().y)
            val row = IntArray(rows + 5)
            for (j in 0..rows) { val q = p[i] + t * (k * (2f * j / rows - 1)); val h = y(q); row[j + 2] = vertex(q.x, h, q.y, 0f, 1f, 0f, col)
                if (j == 0 || j == rows) { val e = if (j == 0) -1f else 1f; val low = vertex(q.x, foot?.invoke(q, h) ?: (h - thick), q.y, t.x * e, 0f, t.y * e, side); val top = vertex(q.x, h, q.y, t.x * e, 0f, t.y * e, side)
                    if (j == 0) { row[0] = low; row[1] = top } else { row[rows + 3] = top; row[rows + 4] = low } } }
            last?.let { o -> for (j in 0..rows + 3) if (j != 1 && j != rows + 2) quad(o[j], o[j + 1], row[j + 1], row[j]) }
            last = row
        }
    }
    /** Eventail drape, du coin poly[0] a l'arc qui le suit, avec sa jupe le long de l'arc. */
    fun fan(poly: List<V2>, thick: Float, col: Int, side: Int = col, foot: ((V2, Float) -> Float)? = null, y: (V2) -> Float) {
        val c = poly[0]; val arc = poly.drop(1); if (arc.size < 2) return
        fun put(p: V2) = vertex(p.x, y(p), p.y, 0f, 1f, 0f, col)
        val o = put(c); val rings = floatArrayOf(.34f, .67f, 1f).map { k -> arc.map { put(c + (it - c) * k) } }
        for (i in 0 until arc.size - 1) { tri(o, rings[0][i], rings[0][i + 1]); for (k in 1..2) quad(rings[k - 1][i], rings[k - 1][i + 1], rings[k][i + 1], rings[k][i]) }
        val mid = c + (arc.first() + arc.last() - c * 2f) * .5f; var pa = -1; var pb = -1
        for ((i, q) in arc.withIndex()) { val e = (arc[min(i + 1, arc.lastIndex)] - arc[max(0, i - 1)]).unit().perp().let { if (it.x * (mid.x - c.x) + it.y * (mid.y - c.y) < 0) it * -1f else it }; val h = y(q)
            val a = vertex(q.x, foot?.invoke(q, h) ?: (h - thick), q.y, e.x, 0f, e.y, side); val b = vertex(q.x, h, q.y, e.x, 0f, e.y, side); if (pa >= 0) quad(pa, pb, b, a); pa = a; pb = b }
    }
    /** Pastille posee sur une surface en pente : chaque point prend sa hauteur. foot : dessous de sa jupe, si elle en a une. */
    fun drape(q: V2, r: Float, col: Int, n: Int = 24, side: Int = col, foot: ((V2, Float) -> Float)? = null, y: (V2) -> Float) {
        // Eclairee comme le ruban qu'elle recouvre : normales vers le ciel.
        fun put(p: V2) = vertex(p.x, y(p), p.y, 0f, 1f, 0f, col)
        val o = put(q); val rings = floatArrayOf(.35f, .7f, 1f).map { k -> (0 until n).map { val a = 2 * PI.toFloat() * it / n; put(V2(q.x + cos(a) * r * k, q.y + sin(a) * r * k)) } }
        for (i in 0 until n) { val j = (i + 1) % n; tri(o, rings[0][i], rings[0][j]); for (k in 1 until rings.size) quad(rings[k - 1][i], rings[k - 1][j], rings[k][j], rings[k][i]) }
        if (foot == null) return
        var pa = -1; var pb = -1
        for (i in 0..n) { val a = 2 * PI.toFloat() * i / n; val x = cos(a); val z = sin(a); val p = V2(q.x + x * r, q.y + z * r); val h = y(p); val low = vertex(p.x, foot(p, h), p.y, x, 0f, z, side); val top = vertex(p.x, h, p.y, x, 0f, z, side); if (pa >= 0) quad(pa, pb, top, low); pa = low; pb = top }
    }
    fun beam(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, w: Float, col: Int) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az; val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        // Deux axes perpendiculaires a la poutre.
        var ux = -dz; var uz = dx; val ul = sqrt(ux * ux + uz * uz); if (ul < 1e-4f) { ux = 1f; uz = 0f } else { ux /= ul; uz /= ul }
        val vx = (dy * uz) / l; val vy = (dz * ux - dx * uz) / l; val vz = (-dy * ux) / l; val h = w / 2
        // Des milliers de traverses par voie : ni liste ni tableau par poutre.
        fun corner(end: Boolean, k: Int, nx: Float, ny: Float, nz: Float): Int { val i = TURN_I[k]; val j = TURN_J[k]
            return vertex((if (end) bx else ax) + (ux * i + vx * j) * h, (if (end) by else ay) + vy * j * h, (if (end) bz else az) + (uz * i + vz * j) * h, nx, ny, nz, col) }
        for (k in 0..3) { val q = (k + 1) % 4; val i = TURN_I[k] + TURN_I[q]; val j = TURN_J[k] + TURN_J[q]; val nx = ux * i + vx * j; val ny = vy * j; val nz = uz * i + vz * j
            val a = corner(false, k, nx, ny, nz); val b = corner(false, q, nx, ny, nz); val c = corner(true, q, nx, ny, nz); quad(a, b, c, corner(true, k, nx, ny, nz)) }
        for (e in 0..1) { val g = if (e == 0) -1f else 1f; val a = corner(e == 1, 0, dx * g, dy * g, dz * g); val b = corner(e == 1, 1, dx * g, dy * g, dz * g); val c = corner(e == 1, 2, dx * g, dy * g, dz * g); quad(a, b, c, corner(e == 1, 3, dx * g, dy * g, dz * g)) }
    }
    /** Recopie un modele a sa place : foret, rangee de lampadaires. */
    fun stamp(o: Mesh, x: Float, y: Float, z: Float, k: Float, a: Float) {
        val base = count; val ca = cos(a); val sa = sin(a)
        for (i in 0 until o.count) { val j = i * 3; vertex(x + (o.v[j] * ca - o.v[j + 2] * sa) * k, y + o.v[j + 1] * k, z + (o.v[j] * sa + o.v[j + 2] * ca) * k, o.n[j] * ca - o.n[j + 2] * sa, o.n[j + 1], o.n[j] * sa + o.n[j + 2] * ca, o.c[i]) }
        for (i in 0 until o.size step 3) tri(base + o.idx[i], base + o.idx[i + 1], base + o.idx[i + 2])
    }

    companion object {
        private val TURN_I = intArrayOf(1, -1, -1, 1); private val TURN_J = intArrayOf(1, 1, -1, -1)
        fun round(x0: Float, x1: Float, z0: Float, z1: Float, r: Float, n: Int = 5): List<V2> {
            val out = ArrayList<V2>()
            for ((q, c) in listOf(V2(x1 - r, z1 - r), V2(x0 + r, z1 - r), V2(x0 + r, z0 + r), V2(x1 - r, z0 + r)).withIndex()) for (i in 0..n) { val a = PI.toFloat() / 2 * (q + i / n.toFloat()); out += V2(c.x + cos(a) * r, c.y + sin(a) * r) }
            return out
        }
        /** Multiple de la teinte : 1 la teinte meme, .7 plus sombre. */
        fun tone(k: Float): Int { val g = (k.coerceIn(0f, 1f) * 255).toInt(); return (g shl 16) or (g shl 8) or g }
    }
}
