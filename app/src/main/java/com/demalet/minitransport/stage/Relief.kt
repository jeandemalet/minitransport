package com.demalet.minitransport.stage

import com.demalet.minitransport.core.*
import kotlin.math.*

/**
 * Le terrain de la maquette. Au centre, la carte du jeu ; autour, le pays continue a perte de vue : les fleuves font des meandres,
 * la cote se prolonge, des champs puis des montagnes se levent. Tout est calcule depuis la carte et son tirage, rien n'est enregistre.
 */
class Relief(private val t: Terrain, seed: Long, private val sky: Skyline = Skyline(1f), /** Collines douces : les rues les grimpent. */ private val mild: Boolean = false) {
    private val s = (seed and 0xFFFF).toInt()
    private fun hash(x: Int, y: Int): Float { var h = x * 374761393 + y * 668265263 + s * 1274126177; h = (h xor (h ushr 13)) * 1103515245; return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216f }
    /** Bruit doux entre 0 et 1. */
    fun noise(x: Float, y: Float): Float { val i = floor(x); val j = floor(y); val u = smooth(x - i); val v = smooth(y - j); val a = i.toInt(); val b = j.toInt()
        return lerp(lerp(hash(a, b), hash(a + 1, b), u), lerp(hash(a, b + 1), hash(a + 1, b + 1), u), v) }

    // Les eaux s'arretent peu apres la carte : on les etire jusqu'a l'horizon.
    private fun far(p: V2) = beyond(p, 34f)
    /** Un trace d'eau, coupe en troncons de quelques points : loin d'un troncon, on ne mesure rien. */
    private class Water(val pts: List<V2>, val half: Float) { val frame = Frame(pts)
        private val ring = if (half == 0f) pts + pts.first() else pts
        private val runs = ring.indices.step(8).map { ring.subList(it, min(ring.size, it + 9)) }.filter { it.size > 1 }.map { it to Frame(it) }
        fun dist(p: V2, range: Float): Float { var d = 1e9f; for ((l, f) in runs) if (f.near(p, min(d, range + half))) for (i in 1 until l.size) d = min(d, distToSegment(p, l[i - 1], l[i])); return d }
    }
    private val rivers = t.rivers.map { Water(it.pts.map(::far), it.width / 2) }
    private val pools = t.lakes.map { Water(it.map(::far), 0f) }
    /** Distance au rectangle de jeu. */
    fun outside(p: V2) = hypot(max(0f, abs(p.x - 800f) - 940f), max(0f, abs(p.y - 450f) - 590f))
    private fun warp(p: V2): V2 { val k = smooth(outside(p) / 520f) * 190f; return if (k == 0f) p else V2(p.x + k * (noise(p.x / 330f, p.y / 330f + 9f) * 2 - 1), p.y + k * (noise(p.x / 330f + 5f, p.y / 330f) * 2 - 1)) }

    /** Rangees calculees sur tous les coeurs. */
    private fun rows(n: Int, f: (Int) -> Unit) = java.util.stream.IntStream.range(0, n).parallel().forEach { f(it) }
    /** Distance a la rive, negative dans l'eau, exacte jusqu'a range. */
    fun shore(at: V2, range: Float = 140f): Float {
        val o = outside(at); val p = warp(at)
        // Au loin, un fleuve s'elargit : la grille y est grossiere, et un filet d'eau s'y briserait en flaques.
        // La ou les meandres resserrent le pays, il s'elargit d'autant.
        val far = smooth((o - 260f) / 900f); val tight = if (far == 0f) 1f else { val a = warp(at + V2(12f, 0f)) - p; val b = warp(at + V2(0f, 12f)) - p; max(1f, max(a.len, b.len) / 12f) }
        val d = main(p, range, 62f * far * tight); return if (d < -50f && o > 130f) max(d, islet(p)) else d
    }
    private fun main(p: V2, range: Float, wide: Float): Float {
        var d = 1e9f
        for (r in rivers) { val h = r.half + wide; if (r.frame.near(p, h + range)) d = min(d, r.dist(p, range + wide) - h) }
        for (l in pools) { if (!l.frame.near(p, range)) continue
            var e = l.dist(p, range); if (inside(p, l.pts)) e = -e
            d = min(d, e) }
        return d
    }
    /** Iles du large : l'horizon d'une ville de mer n'est jamais nu. */
    class Isle(val c: V2, val r: Float)
    private val none = Isle(V2(0f, 0f), 0f); private val isles = java.util.concurrent.ConcurrentHashMap<Int, Isle>()
    private fun isle(i: Int, j: Int): Isle = isles.computeIfAbsent(j * 4096 + i) {
        val c = V2((i + .2f + .6f * hash(i + 71, j)) * 520f, (j + .2f + .6f * hash(i, j + 53)) * 520f); val o = outside(c); val r = (if (o > 1000f) 150f else 52f) + 95f * hash(i + 17, j + 29)
        if (o < 170f + r || hash(i + 5, j + 91) > .62f || main(c, r + 150f, 62f) > -(r + 95f)) none else Isle(c, r)
    }
    private fun islet(p: V2): Float {
        val a = floor(p.x / 520f).toInt(); val b = floor(p.y / 520f).toInt(); var d = -1e9f
        for (j in b - 1..b + 1) for (i in a - 1..a + 1) isle(i, j).let { if (it.r > 0f && it.c.dist(p) < it.r + 340f) d = max(d, it.r * (.55f + .8f * noise(p.x / 74f + i, p.y / 74f + j)) - it.c.dist(p)) }
        return d
    }
    /** Toutes les iles autour de la carte, pour y planter des arbres et des maisons. */
    fun islets(): List<Isle> = (-4..7).flatMap { j -> (-4..8).map { i -> isle(i, j) } }.filter { it.r > 0f }

    /** Largeur de la plage : large par endroits au bord de la mer, un simple lisere le long des fleuves. d : distance a la rive. */
    fun beach(p: V2, d: Float): Float { if (d > 45f || d < -30f) return 12f
        val q = warp(p); val fresh = rivers.any { it.frame.near(q, it.half + 60f) && it.dist(q, 60f) - it.half < d + .5f }; val k = smooth((noise(p.x / 210f + 3f, p.y / 210f) - .34f) / .3f); return if (fresh) 6f + 9f * k else 9f + 27f * k }

    fun hill(p: V2): Float {
        var h = 0f
        for ((k, l) in t.hills.withIndex()) if (t.brows[k].near(p, 0f) && inside(p, l)) {
            var e = 1e9f; for (i in l.indices) e = min(e, distToSegment(p, l[i], l[(i + 1) % l.size]))
            if (mild) { h = max(h, 42f * smooth(e / 72f)); continue }
            // Un pied raide, puis une croupe qui monte encore au coeur du massif.
            h = max(h, (30f * smooth(e / 24f) + 30f * smooth((e - 14f) / 50f) + 34f * smooth((e - 46f) / 40f)) * (1f + .12f * sin(p.x * .09f) * cos(p.y * .11f)))
        }
        return h
    }
    /** Bouche de tunnel : au pied de la colline, vers l'interieur, avec la longueur de la tranchee jusqu'au portail. */
    data class Mouth(val m: V2, val dir: V2, val d: Float)
    fun mouth(m: V2, dir: V2): Mouth { var d = 6f; while (d < 40f && hill(m + dir * d) < 25f) d += 2f; return Mouth(m, dir, d) }
    /** La colline s'ouvre en tranchee jusqu'au portail ; au-dela, elle recouvre la route. */
    private fun cut(h: Float, p: V2, cuts: List<Mouth>): Float {
        var o = h
        for (c in cuts) { val v = p - c.m; val along = v.x * c.dir.x + v.y * c.dir.y; val lat = abs(v.x * c.dir.y - v.y * c.dir.x); if (along !in -30f..c.d + 40f || lat > 60f) continue
            o = if (along < c.d) min(o, max(0f, (lat - 19f) * 1.7f)) else max(o, 28f * (1f - smooth((lat - 24f) / 26f)) * (1f - smooth((along - c.d - 22f) / 18f))) }
        return o
    }
    /** Une rue qui grimpe, ou une maison perchee, est de niveau en travers : le talus la rejoint de part et d'autre. */
    private fun terrace(h: Float, p: V2, ramps: List<Pair<V2, V2>>): Float {
        var best = 40f; var q = p
        for ((a, b) in ramps) { val d = b - a; val l = d.x * d.x + d.y * d.y; val t = if (l < 1f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / l).coerceIn(0f, 1f); val o = a + d * t; val e = p.dist(o); if (e < best) { best = e; q = o } }
        return if (best >= 40f) h else lerp(hill(q), h, smooth((best - 17f) / 23f))
    }
    private fun roll(p: V2, d: Float) = (36f * (noise(p.x / 430f, p.y / 430f) * 2 - 1) + 9f * (noise(p.x / 190f, p.y / 190f) * 2 - 1)) * smooth((d - 16f) / 150f) * sky.roll
    /** Le volcan se leve au fond du premier regard, telephone debout, la ou les eaux lui laissent de la place. */
    private val fuji by lazy { (0..5).flatMap { i -> (0..5).map { j -> V2(-1700f + i * 110f, -500f + j * 130f) } }.maxBy { shore(it, 900f).coerceAtMost(700f) - it.dist(V2(-1350f, -120f)) * .5f } }
    /** Monts de l'horizon, de plus en plus hauts en s'eloignant : cretes, plateaux a falaises, dunes, ou un volcan seul sur sa plaine. */
    private fun peak(p: V2, d: Float): Float {
        val o = outside(p); if (o < 40f) return 0f
        val r = 1f - abs(2 * noise(p.x / 620f + 2f, p.y / 620f) - 1f); val q = 1f - abs(2 * noise(p.x / 240f, p.y / 240f + 4f) - 1f)
        val chain = (30f + 430f * r * r * (.65f + .35f * q) + 40f * q) * sky.peak; val dry = smooth((d - 20f) / 260f); val rise = smooth((o - 40f) / 1250f) * dry
        return when (sky.shape) {
            Skyline.Shape.CHAINE -> rise * chain
            // Des marches de gres : replats larges, parois droites.
            Skyline.Shape.MESAS -> { val s = rise * chain / 62f; val k = floor(s); (k + smooth((s - k - .55f) / .3f)) * 62f + 6f * (s - k) }
            // Un versant long au vent, un versant court a l'abri.
            Skyline.Shape.DUNES -> { val s = p.x / 310f + .35f * p.y / 310f + 1.6f * noise(p.x / 700f, p.y / 420f); val f = s - floor(s); smooth((o - 20f) / 420f) * dry * sky.peak * (18f + 74f * smooth(if (f < .72f) f / .72f else (1f - f) / .28f) * (.35f + .65f * noise(p.x / 380f + 6f, p.y / 380f))) }
            Skyline.Shape.VOLCAN -> { val v = p - fuji; val a = max(v.len, 62f); val k = 1f - a / 1350f; rise * chain + if (k <= 0f) 0f else dry * smooth((o - 40f) / 420f) * 820f * k.pow(2.3f) * (1f + .05f * (1f - k) * sin(atan2(v.y, v.x) * 11f + 2f * noise(p.x / 200f, p.y / 200f))) }
        }
    }
    private fun bank(d: Float, w: Float) = if (d <= EDGE) -26f * smooth((9f - d) / 22f) else if (d >= w) 0f else SEA * (1f - (d - EDGE) / (w - EDGE)).pow(1.7f)
    /** Sol nu en un point quelconque : couteux, pour les constructions lointaines. */
    fun height(p: V2): Float { val d = shore(p, 290f); return seam(p, d) { roll(p, d) + hill(p) + peak(p, d) + bank(d, beach(p, d)) } }
    /** Grille de l'horizon, une maille tous les cent metres, calculee une fois : la nappe lointaine, et ce qu'on y pose. */
    private val broad by lazy { val a = FloatArray(BX * BZ); rows(BZ) { j -> for (i in 0 until BX) { val p = V2(-5300f + i * 100f, -5250f + j * 100f); if (inner(p) < 320f) { val d = shore(p, 290f); a[j * BX + i] = roll(p, d) + hill(p) + peak(p, d) + bank(d, beach(p, d)) } } }; a }
    private fun wide(p: V2): Float { val u = ((p.x + 5300f) / 100f).coerceIn(0f, BX - 1.001f); val v = ((p.y + 5250f) / 100f).coerceIn(0f, BZ - 1.001f); val i = u.toInt(); val j = v.toInt(); val k = j * BX + i
        return lerp(lerp(broad[k], broad[k + 1], u - i), lerp(broad[k + BX], broad[k + BX + 1], u - i), v - j) }
    /** Distance au bord de la nappe moyenne, positive dedans. */
    private fun inner(p: V2) = minOf(p.x + 1300f, 2900f - p.x, p.y + 1250f, 2150f - p.y)
    /** Pres de son bord, la nappe moyenne epouse la nappe lointaine, bien plus grossiere : sans cela, un jour s'ouvre entre les deux dans les montagnes. */
    private inline fun seam(p: V2, d: Float, own: () -> Float): Float { val e = 1f - smooth(inner(p) / 220f); if (e <= 0f) return own()
        // Les rives gardent leur dessin tant que l'ecart tient sous la jupe des nappes.
        val b = wide(p); if (e >= 1f && d >= 120f) return b; val a = own(); return lerp(a, b, e * max(smooth((d - 30f) / 90f), smooth((abs(a - b) - 14f) / 20f) * smooth((d - 4f) / 22f))) }

    // ---------------------------------------------------------------- grille du centre, calculee une fois
    private val nx = ((X1 - X0) / G).toInt(); private val nz = ((Z1 - Z0) / G).toInt()
    private val near = FloatArray((nx + 1) * (nz + 1)); private val sand = FloatArray(near.size); private val level = FloatArray(near.size)
    init { rows(nz + 1) { j -> for (i in 0..nx) { val p = V2(X0 + i * G, Z0 + j * G); val k = j * (nx + 1) + i; val d = shore(p, 290f); near[k] = min(d, 400f); sand[k] = beach(p, d); level[k] = roll(p, d) } } }
    private fun read(a: FloatArray, x: Float, z: Float): Float {
        val u = ((x - X0) / G).coerceIn(0f, nx - .001f); val v = ((z - Z0) / G).coerceIn(0f, nz - .001f); val i = u.toInt(); val j = v.toInt(); val k = j * (nx + 1) + i
        return lerp(lerp(a[k], a[k + 1], u - i), lerp(a[k + nx + 1], a[k + nx + 2], u - i), v - j)
    }
    /** Niveau du sol sous les voies et les rues : les collines a percer n'en sont pas. */
    fun lift(x: Float, z: Float) = read(level, x, z)
    fun dry(p: V2) = read(near, p.x, p.y)
    fun strand(p: V2) = read(sand, p.x, p.y)

    /** Une nappe de terrain et son eau. hole : partie deja couverte par une nappe plus fine. */
    inner class Patch(private val x0: Float, private val x1: Float, private val z0: Float, private val z1: Float, private val g: Float, private val hole: FloatArray? = null, private val cuts: List<Mouth> = emptyList(), private val ramps: List<Pair<V2, V2>> = emptyList()) {
        private val w = ((x1 - x0) / g).roundToInt(); private val h = ((z1 - z0) / g).roundToInt(); private val total = (w + 1) * (h + 1)
        private val px = FloatArray(total); private val pz = FloatArray(total); private val y = FloatArray(total); private val d = FloatArray(total); private val b = FloatArray(total); private val e = FloatArray(total)
        private fun gap(i: Int, j: Int) = hole != null && x0 + i * g >= hole[0] - .1f && x0 + (i + 1) * g <= hole[1] + .1f && z0 + j * g >= hole[2] - .1f && z0 + (j + 1) * g <= hole[3] + .1f
        private val used = BooleanArray(total)
        init {
            for (j in 0 until h) for (i in 0 until w) if (!gap(i, j)) { val a = j * (w + 1) + i; used[a] = true; used[a + 1] = true; used[a + w + 1] = true; used[a + w + 2] = true }
            val same = g == G && x0 == X0 && z0 == Z0; val still = BooleanArray(total) { true }
            rows(h + 1) { j -> for (i in 0..w) { val k = j * (w + 1) + i; if (!used[k]) continue; px[k] = x0 + i * g; pz[k] = z0 + j * g; d[k] = if (same) near[k] else shore(V2(px[k], pz[k]), 290f) } }
            // Les sommets proches de la rive se posent dessus : le bord de l'eau est une courbe nette, pas un escalier.
            for (j in 1 until h) for (i in 1 until w) { val k = j * (w + 1) + i; if (!used[k] || !used[k - 1] || !used[k + 1] || !used[k - w - 1] || !used[k + w + 1] || abs(d[k] - EDGE) > g * .5f || (g > 50f && d[k] < EDGE - g * .1f) || gap(i - 1, j - 1) || gap(i, j - 1) || gap(i - 1, j) || gap(i, j)) continue
                val gx = d[k + 1] - d[k - 1]; val gz = d[k + w + 1] - d[k - w - 1]; val l = hypot(gx, gz); if (l < g * .6f) continue
                val m = (EDGE - d[k]).coerceIn(-g * .48f, g * .48f); px[k] += gx / l * m; pz[k] += gz / l * m; still[k] = false }
            rows(h + 1) { j -> for (k in j * (w + 1)..j * (w + 1) + w) if (used[k]) { val p = V2(px[k], pz[k]); d[k] = (if (still[k]) d[k] else shore(p, 290f)).let { if (abs(it - EDGE) < .8f) EDGE else it }; b[k] = beach(p, d[k]); e[k] = hill(p).let { if (ramps.isEmpty() || it == 0f) it else terrace(it, p, ramps) }.let { if (cuts.isEmpty()) it else cut(it, p, cuts) }; y[k] = if (same) roll(p, d[k]) + e[k] + peak(p, d[k]) + bank(d[k], b[k]) else seam(p, d[k]) { roll(p, d[k]) + e[k] + peak(p, d[k]) + bank(d[k], b[k]) } } }
        }
        val land: Mesh.() -> Unit get() = shape(y)
        /** Le meme terrain, creuse le long des canaux ; les sommets voisins se rangent sous le quai, et l'herbe le longe d'un trait net. */
        fun dig(c: Shoreline.Coast): Mesh.() -> Unit = {
            val low = y.copyOf(); val qx = px.copyOf(); val qz = pz.copyOf()
            rows(h + 1) { j -> for (k in j * (w + 1)..j * (w + 1) + w) if (used[k]) { val p = V2(px[k], pz[k]); val e = c.dug(p); if (e >= 11f) continue
                if (e < 1f) low[k] = min(low[k], lift(p.x, p.y) - 26f)
                else { val v = V2(c.at(p + V2(2f, 0f)) - c.at(p - V2(2f, 0f)), c.at(p + V2(0f, 2f)) - c.at(p - V2(0f, 2f))); if (hypot(v.x, v.y) > 1f) { val m = v.unit() * (6f - e).coerceIn(-5f, 5f); qx[k] += m.x; qz[k] += m.y }
                    // Un sommet reste coince dans un angle : au fond.
                    if (c.at(V2(qx[k], qz[k])) < 4f) low[k] = min(low[k], lift(p.x, p.y) - 26f) } } }
            shape(low, qx, qz)()
        }
        private fun shape(y: FloatArray, px: FloatArray = this.px, pz: FloatArray = this.pz): Mesh.() -> Unit = {
            val at = IntArray(total) { -1 }
            for (j in 0..h) for (i in 0..w) { val k = j * (w + 1) + i; if (!used[k]) continue
                fun near(q: Int, inside: Boolean) = if (inside && used[q]) q else k
                val l = near(k - 1, i > 0); val r = near(k + 1, i < w); val u = near(k - w - 1, j > 0); val o = near(k + w + 1, j < h)
                val ax = (y[l] - y[r]) / max(1f, px[r] - px[l]); val az = (y[u] - y[o]) / max(1f, pz[o] - pz[u])
                val v = .5f + .25f * (sin(px[k] * .011f + 2f * sin(pz[k] * .006f)) + sin(pz[k] * .013f + 1.7f * sin(px[k] * .007f)))
                val wood = max(smooth(e[k] / 14f), smooth((y[k] - 34f) / 50f) * .8f); val beach = .5f - (d[k] - b[k] + 2f) / 30f
                fun q(x: Float) = (255 * x).toInt().coerceIn(0, 255)
                at[k] = vertex(px[k], y[k], pz[k], ax * 1.7f, 1f, az * 1.7f, (q(v) shl 16) or (q(wood) shl 8) or q(beach)) }
            for (j in 0 until h) for (i in 0 until w) if (!gap(i, j)) { val k = j * (w + 1) + i
                // Diagonale choisie le long de la rive.
                if (abs(d[k] - d[k + w + 2]) < abs(d[k + 1] - d[k + w + 1])) ground(at[k], at[k + 1], at[k + w + 2], at[k + w + 1]) else ground(at[k + 1], at[k + w + 2], at[k + w + 1], at[k]) }
            // Jupe : aucun jour entre deux nappes.
            fun skirt(k: Int, m: Int) { val c = 0x808000; quad(vertex(px[k], y[k], pz[k], 0f, 1f, 0f, c), vertex(px[m], y[m], pz[m], 0f, 1f, 0f, c), vertex(px[m], y[m] - 40f, pz[m], 0f, 1f, 0f, c), vertex(px[k], y[k] - 40f, pz[k], 0f, 1f, 0f, c)) }
            for (i in 0 until w) for (j in intArrayOf(0, h)) skirt(j * (w + 1) + i, j * (w + 1) + i + 1)
            for (j in 0 until h) for (i in intArrayOf(0, w)) skirt(j * (w + 1) + i, (j + 1) * (w + 1) + i)
        }
        val water: Mesh.() -> Unit = {
            val at = IntArray(total) { -1 }
            // Au milieu d'une eau etroite, la seconde lisiere d'ecume dessinerait des losanges : le vert l'eteint.
            val wide = max(2, (30f / g).toInt())
            fun thin(k: Int): Float { val i = k % (w + 1); val j = k / (w + 1); var m = 0f; for (b in max(0, j - wide)..min(h, j + wide)) for (a in max(0, i - wide)..min(w, i + wide)) { val q = b * (w + 1) + a; if (used[q]) m = max(m, EDGE - d[q]) }; return 1f - smooth((m - 19f) / 10f) }
            fun v(k: Int): Int { if (at[k] < 0) at[k] = vertex(px[k], SEA, pz[k], 0f, 1f, 0f, ((255 * (.15f + .85f * (EDGE - d[k]) / 70f).coerceIn(0f, 1f)).toInt() shl 16) or ((255 * thin(k)).toInt() shl 8)); return at[k] }
            for (j in 0 until h) for (i in 0 until w) if (!gap(i, j)) { val k = j * (w + 1) + i; if (minOf(d[k], d[k + 1], d[k + w + 1], d[k + w + 2]) < EDGE + .5f) quad(v(k), v(k + 1), v(k + w + 2), v(k + w + 1)) }
        }
    }
    fun centre(cuts: List<Mouth> = emptyList(), ramps: List<Pair<V2, V2>> = emptyList()) = Patch(X0, X1, Z0, Z1, G, null, cuts, ramps)
    fun around() = Patch(-1300f, 2900f, -1250f, 2150f, 20f, floatArrayOf(X0, X1, Z0, Z1))
    fun horizon() = Patch(-5300f, 6900f, -5250f, 6150f, 100f, floatArrayOf(-1300f, 2900f, -1250f, 2150f))

    companion object {
        const val X0 = -500f; const val X1 = 2100f; const val Z0 = -450f; const val Z1 = 1350f; const val G = 10f
        private const val BX = 123; private const val BZ = 115
        /** Niveau de l'eau, et distance ou le sol le croise. */
        const val SEA = -6.5f; const val EDGE = 1.83f
        fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    }
}
