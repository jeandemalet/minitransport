package com.demalet.minitransport.stage

import com.demalet.minitransport.core.V2
import com.demalet.minitransport.stage.Kit.Built
import com.demalet.minitransport.stage.Kit.own
import kotlin.math.*

/** Un monument par ville, au bord de la carte : on sait ou l'on est sans rien lire. */
object Landmarks {
    /** Rang du monument d'une ville dans la liste, ou -1. */
    fun of(city: String): Int = NAMES.indexOf(city)
    /** Le jet d'eau est le seul a vouloir de l'eau sous lui. */
    fun wet(city: String) = city == "geneve"
    /** Ceux qui ont leur ile. */
    fun isle(city: String) = city == "newyork"
    /** Plus grands que nature, pour se lire depuis la vue d'ouverture. */
    fun scale(city: String, r: Float) = if (city == "lecaire") 2f else min(1.7f, 76f / r)
    private val NAMES = listOf("paris", "bordeaux", "londres", "lyon", "geneve", "budapest", "montreal", "berlin", "newyork", "lasvegas", "lecaire", "jaipur", "sanfrancisco", "bangkok", "osaka", "petersbourg", "istanbul", "tokyo", "hongkong",
        "rome", "sydney", "rio")
    val count = NAMES.size
    /** Cap de pose : la facade regarde la camera, telephone debout comme couche. */
    const val TURN = .6f

    private const val PI_ = PI.toFloat(); private val SIDES = intArrayOf(-1, 1)
    private fun Mesh.tube(x: Float, z: Float, r0: Float, y0: Float, r1: Float, y1: Float, col: Int, n: Int = 14) = lathe(x, z, listOf(r0 to y0, r1 to y1), n) { col }
    private fun Mesh.dome(x: Float, z: Float, r: Float, y: Float, col: Int, k: Float = 1f, n: Int = 20) = lathe(x, z, (0..7).map { val a = it / 7f * PI_ / 2; r * cos(a) to y + r * k * sin(a) }, n) { col }
    private fun Mesh.onion(x: Float, z: Float, r: Float, y: Float, col: Int, tip: Int) { lathe(x, z, listOf(r * .62f to y, r * .95f to y + r * .4f, r to y + r * .8f, r * .8f to y + r * 1.3f, r * .4f to y + r * 1.8f, r * .12f to y + r * 2.3f, 0f to y + r * 2.5f), 14) { col }; beam(x, y + r * 2.3f, z, x, y + r * 3.2f, z, .7f, tip) }
    private fun Mesh.spire(x: Float, z: Float, r: Float, y: Float, h: Float, col: Int, n: Int = 8) = if (n == 4) tier(x, z, listOf(r * 1.3f to y, 0f to y + h)) { col } else lathe(x, z, listOf(r to y, 0f to y + h), n) { col }
    /** Volume carre a pans plats : profil (demi-diagonale, hauteur) de bas en haut. */
    private fun Mesh.tier(x: Float, z: Float, profile: List<Pair<Float, Float>>, col: (Int) -> Int) {
        for (k in 0 until profile.size - 1) { val a = profile[k].first * .7071f; val y = profile[k].second; val b = profile[k + 1].first * .7071f; val h = profile[k + 1].second; val nx = h - y; val ny = a - b; val c = col(k)
            for (s in SIDES) { val i = vertex(x + s * a, y, z - a, s * nx, ny, 0f, c); vertex(x + s * a, y, z + a, s * nx, ny, 0f, c); vertex(x + s * b, h, z + b, s * nx, ny, 0f, c); vertex(x + s * b, h, z - b, s * nx, ny, 0f, c); quad(i, i + 1, i + 2, i + 3)
                val j = vertex(x - a, y, z + s * a, 0f, ny, s * nx, c); vertex(x + a, y, z + s * a, 0f, ny, s * nx, c); vertex(x + b, h, z + s * b, 0f, ny, s * nx, c); vertex(x - b, h, z + s * b, 0f, ny, s * nx, c); quad(j, j + 1, j + 2, j + 3) } }
    }
    private fun Mesh.block(x: Float, z: Float, w: Float, d: Float, y0: Float, y1: Float, col: Int) = box(x - w, x + w, z - d, z + d, y0, y1, .3f, col)
    /** Pylone en treillis : quatre montants, des croix sur chaque face a partir du rang free. */
    private fun Mesh.lattice(ys: List<Pair<Float, Float>>, thick: Float, free: Int, col: (Int) -> Int) {
        for (i in 0 until ys.size - 1) { val (y0, p) = ys[i]; val (y1, q) = ys[i + 1]; val c = col(i); val t = max(1f, thick * (.35f + .65f * p / ys[0].second))
            for (a in SIDES) for (b in SIDES) beam(a * p, y0, b * p, a * q, y1, b * q, t, c)
            if (i >= free) for (s in SIDES) { beam(-p, y0, s * p, q, y1, s * q, t * .42f, c); beam(p, y0, s * p, -q, y1, s * q, t * .42f, c); beam(s * p, y0, -p, s * q, y1, q, t * .42f, c); beam(s * p, y0, p, s * q, y1, -q, t * .42f, c) } }
    }

    fun all(dim: (Int) -> Int): List<Built> {
        fun c(v: Int) = own(dim(v))
        val stone = c(0xEDE3CE); val sand = c(0xD9AE70); val slate = c(0x737A84); val gold = c(0xDDAE4C); val copper = c(0x86B5A2); val brick = c(0xB1654F); val white = c(0xF6F1E6); val dark = c(0x3B3F48); val red = c(0xC8492F); val rose = c(0xD59F88)
        return listOf(
            // Paris : la tour Eiffel.
            Built(30f) { val iron = c(0x9A7758)
                for (a in SIDES) for (b in SIDES) box(a * 25f - 6f, a * 25f + 6f, b * 25f - 6f, b * 25f + 6f, -8f, 3f, .6f, stone)
                lattice(listOf(0f to 25f, 12f to 20.4f, 24f to 16.4f, 38f to 11.6f, 50f to 8.4f, 66f to 5.6f, 84f to 3.7f, 104f to 2.2f, 124f to 1.2f), 6.4f, 2) { iron }
                for (s in SIDES) for (i in 0 until 8) { val a = PI_ * i / 8; val b = PI_ * (i + 1) / 8; beam(-17f * cos(a), 4f + 17f * sin(a), s * 20f, -17f * cos(b), 4f + 17f * sin(b), s * 20f, 1.6f, iron); beam(s * 20f, 4f + 17f * sin(a), -17f * cos(a), s * 20f, 4f + 17f * sin(b), -17f * cos(b), 1.6f, iron) }
                block(0f, 0f, 18.6f, 18.6f, 24f, 27.4f, iron); block(0f, 0f, 17.4f, 17.4f, 27.4f, 29f, Kit.WINDOW); block(0f, 0f, 10.6f, 10.6f, 50f, 53f, iron); block(0f, 0f, 9.4f, 9.4f, 53f, 54.4f, Kit.WINDOW)
                block(0f, 0f, 3f, 3f, 123f, 127f, iron); beam(0f, 127f, 0f, 0f, 142f, 0f, 1f, iron) },
            // Bordeaux : la Cite du vin, une carafe qui tourne.
            Built(34f) { lathe(0f, 0f, listOf(30f to -6f, 33f to 6f, 31f to 15f, 24f to 20f, 12f to 21f), 30) { if (it % 2 == 0) gold else c(0xE6C67E) }; for (i in 0 until 26) { val a = i * 2 * PI_ / 26; beam(cos(a) * 31.4f, 2f, sin(a) * 31.4f, cos(a + .5f) * 31.6f, 12f, sin(a + .5f) * 31.6f, 1.4f, Kit.WINDOW) }
                val st = (0..12).map { i -> val t = i / 12f; Triple(20f + 48f * t, 15f - 7.6f * sin(t * PI_ * .8f) - 3f * t, 9f * sin(t * PI_ * 1.1f)) }
                for (i in 0 until 12) { val (y0, r0, x0) = st[i]; val (y1, r1, x1) = st[i + 1]; val f = count; for (j in 0..18) { val a = 2 * PI_ * j / 18; vertex(x0 + cos(a) * r0, y0, sin(a) * r0, cos(a), .25f, sin(a), if (i % 2 == 0) gold else c(0xE6C67E)); vertex(x1 + cos(a) * r1, y1, sin(a) * r1, cos(a), .25f, sin(a), if (i % 2 == 0) gold else c(0xE6C67E)) }; for (j in 0 until 18) quad(f + j * 2, f + j * 2 + 2, f + j * 2 + 3, f + j * 2 + 1) }
                val (y, r, x) = st.last(); disc(V2(x, 0f), r + .6f, y + 5f, 5f, Kit.WINDOW, n = 18); disc(V2(x, 0f), r + 1f, y + 7f, 2f, gold, n = 18) },
            // Londres : l'horloge de Westminster et son palais.
            Built(36f) { val s0 = c(0xD9BC86)
                with(Kit) { walls(14f, 0f, 20f, 8f, 0f, 20f, s0, 6f, 4f, 3.4f); hip(14f, 0f, 20f, 8f, 20f, 7f, slate) }; for (i in 0..6) for (s in SIDES) spire(-6f + i * 6.6f, s * 8.4f, 1.3f, 20f, 8f, s0, 4)
                block(-17f, 0f, 7f, 7f, -6f, 66f, s0); for (i in -1..1) for (s in SIDES) { block(-17f + i * 4.4f, s * 7.2f, .6f, .4f, 4f, 62f, c(0xBFA06A)); block(-17f + s * 7.2f, i * 4.4f, .4f, .6f, 4f, 62f, c(0xBFA06A)) }
                block(-17f, 0f, 8.4f, 8.4f, 64f, 84f, s0); for (s in SIDES) { run { for (i in 0 until 16) { val a = 2 * PI_ * i / 16; val b = 2 * PI_ * (i + 1) / 16; face(Kit.WINDOW, -17f, 74f, s * 8.7f, -17f + 6f * cos(a), 74f + 6f * sin(a), s * 8.7f, -17f + 6f * cos(b), 74f + 6f * sin(b), s * 8.7f); face(Kit.WINDOW, -17f + s * 8.7f, 74f, 0f, -17f + s * 8.7f, 74f + 6f * sin(a), 6f * cos(a), -17f + s * 8.7f, 74f + 6f * sin(b), 6f * cos(b)) } }
                    beam(-17f, 74f, s * 9f, -17f, 78.6f, s * 9f, .9f, dark); beam(-17f, 74f, s * 9f, -14f, 75.4f, s * 9f, .9f, dark); beam(-17f + s * 9f, 74f, 0f, -17f + s * 9f, 78.6f, 0f, .9f, dark); beam(-17f + s * 9f, 74f, 0f, -17f + s * 9f, 75.4f, 3f, .9f, dark) }
                tier(-17f, 0f, listOf(12.4f to 84f, 7f to 92f, 7f to 96f, 7.8f to 96f, 0f to 116f)) { if (it == 1) gold else slate }; beam(-17f, 114f, 0f, -17f, 121f, 0f, .8f, gold) },
            // Lyon : la basilique de Fourviere et ses quatre tours.
            Built(28f) { with(Kit) { walls(0f, 0f, 20f, 10f, 0f, 24f, white, 11f, 5f, 7f); gable(0f, 0f, 19f, 9f, 24f, slate, white, .6f) }; for (a in SIDES) for (b in SIDES) { tube(a * 21f, b * 11f, 5.4f, -6f, 4.8f, 40f, white, 8); tube(a * 21f, b * 11f, 6f, 40f, 6.4f, 44f, stone, 8); for (i in 0 until 8) { val t = 2 * PI_ * i / 8; beam(a * 21f + 5.6f * cos(t), 44f, b * 11f + 5.6f * sin(t), a * 21f + 5.6f * cos(t), 48f, b * 11f + 5.6f * sin(t), 1.4f, white) }; disc(V2(a * 21f, b * 11f), 5f, 44.6f, 1f, stone, n = 8) }
                tube(0f, 0f, 3.6f, 26f, 2.8f, 39f, white, 8); dome(0f, 0f, 3.2f, 39f, gold); beam(0f, 41f, 0f, 0f, 48f, 0f, 1.2f, gold) },
            // Geneve : le jet d'eau.
            Built(26f) { val w = c(0xF4FAFB); lathe(0f, 0f, listOf(2.6f to -10f, 1.7f to 14f, 2.2f to 60f, 3.6f to 104f, 4.6f to 120f, 3.6f to 128f, 0f to 133f), 12) { w }
                // Chaque filet monte encore un peu, s'incline et retombe en s'amincissant.
                for (k in 0 until 15) { val a = k * 2.4f; val far = 7f + 17f * (.5f + .5f * cos(a)) + k % 3 * 2f; val side = 5f * sin(a); val low = 122f - 16f * (k % 4); val n = 9
                    fun at(t: Float) = floatArrayOf(far * t.pow(.75f), low + 9f * t - (low * (.62f + .1f * (k % 4))) * t * t, side * t)
                    for (i in 0 until n) { val p = at(i / n.toFloat()); val q = at((i + 1) / n.toFloat()); beam(p[0], p[1], p[2], q[0], q[1], q[2], 7.4f * (1f - i / (n + .6f)), w) } }
                for (i in 0 until 7) { val a = i * .9f; ball(4f + 5f * cos(a), 0f, 5f * sin(a), 2.8f, w, .5f, 7) } },
            // Budapest : le Parlement au bord du Danube.
            Built(42f) { val tile = c(0xA4553F); with(Kit) { walls(0f, 0f, 38f, 9f, 0f, 19f, stone, 6.4f, 4.4f, 3.8f); hip(0f, 0f, 38f, 9f, 19f, 9f, tile); walls(0f, 0f, 10f, 14f, 0f, 27f, stone, 7f, 4.4f, 4.4f); hip(0f, 0f, 10f, 14f, 27f, 8f, tile) }
                tube(0f, 0f, 9.4f, 27f, 9.4f, 42f, stone, 16); for (i in 0 until 16) { val a = 2 * PI_ * i / 16; spire(10f * cos(a), 10f * sin(a), 1f, 38f, 10f, stone, 4) }; dome(0f, 0f, 9f, 42f, tile, 1.25f); tube(0f, 0f, 1.8f, 52f, 1.6f, 59f, stone, 8); spire(0f, 0f, 2f, 59f, 14f, tile)
                for (a in SIDES) for (b in SIDES) { block(a * 14f, b * 12f, 2.4f, 2.4f, -6f, 40f, stone); spire(a * 14f, b * 12f, 3.2f, 40f, 15f, tile, 4) }; for (a in SIDES) for (b in SIDES) spire(a * 38f, b * 9f, 2.2f, 19f, 18f, stone, 6); for (i in -8..8) for (s in SIDES) if (abs(i) > 3) spire(i * 4.4f, s * 9.6f, .9f, 18f, 8f, stone, 4) },
            // Montreal : la Biosphere, un globe de mailles.
            Built(36f) { val r = 35f; fun q(i: Int, j: Int): FloatArray { val t = -.5f + (PI_ / 2 + .5f) * j / 7; val a = 2 * PI_ * (i + .5f * (j % 2)) / 16; return floatArrayOf(r * cos(t) * cos(a), 18f + r * sin(t), r * cos(t) * sin(a)) }
                for (j in 0 until 7) for (i in 0 until 16) { val a = q(i, j); val b = q(i + 1, j); val d = q(if (j % 2 == 0) i else i + 1, j + 1); val e = q(if (j % 2 == 0) i - 1 else i, j + 1); for ((m, n) in listOf(a to b, a to d, a to e)) beam(m[0], m[1], m[2], n[0], n[1], n[2], 1.1f, white) }
                ball(0f, 18f, 0f, 24f, Kit.GLASS, 1f, 16); block(0f, 0f, 14f, 9f, -6f, 26f, stone); block(6f, 4f, 9f, 12f, -6f, 16f, slate) },
            // Berlin : la tour de la television.
            Built(18f) { lathe(0f, 0f, listOf(15f to -6f, 13f to 4f, 6f to 7f, 4.4f to 30f, 3f to 84f), 18) { if (it < 2) stone else c(0xD8D6D0) }; ball(0f, 92f, 0f, 11.4f, c(0xB9C0C6), 1f, 18); lathe(0f, 0f, listOf(11.7f to 90f, 11.7f to 94f), 24) { Kit.WINDOW }; tube(0f, 0f, 2.6f, 102f, 2.2f, 112f, c(0xD8D6D0))
                for (i in 0..5) tube(0f, 0f, 1.7f - .2f * i, 112f + i * 6f, 1.5f - .2f * i, 118f + i * 6f, if (i % 2 == 0) red else white, 8) },
            // New York : la statue de la Liberte.
            Built(27f) { val g = c(0x8FBBA6); extrude((0 until 22).map { val a = 2 * PI_ * it / 22; val r = if (it % 2 == 0) 27f else 20f; V2(r * cos(a), r * sin(a)) }, -7f, 6f, .6f, stone); block(0f, 0f, 11f, 11f, 6f, 14f, stone); tier(0f, 0f, listOf(11.6f to 14f, 9f to 40f, 10.4f to 42f, 10.4f to 45f, 0f to 45f)) { stone }
                lathe(0f, 0f, listOf(7f to 45f, 6.4f to 54f, 5f to 68f, 5.4f to 74f, 4f to 80f, 1.8f to 82f), 12) { g }; for (i in 0 until 9) { val a = 2 * PI_ * i / 9; beam(cos(a) * 6.8f, 45f, sin(a) * 6.8f, cos(a) * 4.8f, 71f, sin(a) * 4.8f, 1.4f, c(0x7EAB97)) }; ball(0f, 86f, 0f, 3.6f, g, 1.15f, 10)
                for (i in 0..6) { val a = PI_ * (i / 6f); beam(1f, 88f, 0f, 1f + 1.6f * sin(a), 88f + 7f * sin(a) + 1f, 7f * cos(a), .8f, g) }; tube(0f, 0f, 4.2f, 87f, 4.4f, 88.6f, g, 10)
                beam(0f, 77f, -4f, 2f, 98f, -8.4f, 3f, g); tube(2f, -8.4f, 1.4f, 97f, 2.8f, 101f, g, 8); ball(2f, 104f, -8.4f, 2.8f, Kit.WINDOW, 1.5f, 8); block(4f, 5f, 1.2f, 3.4f, 62f, 72f, g); beam(0f, 77f, 4f, 4f, 67f, 5.4f, 2.8f, g) },
            // Las Vegas : la grande roue, au pied d'une pyramide noire.
            Built(40f) { val r = 40f; val h = 50f; for (s in SIDES) { for (i in 0 until 28) { val a = 2 * PI_ * i / 28; val b = 2 * PI_ * (i + 1) / 28; beam(-8f + r * cos(a), h + r * sin(a), s * 2.4f, -8f + r * cos(b), h + r * sin(b), s * 2.4f, 1.3f, white); if (i % 2 == 0) beam(-8f, h, s * 2f, -8f + r * cos(a), h + r * sin(a), s * 2.2f, .5f, white) }; for (q in SIDES) beam(-8f + q * 20f, -6f, s * 14f, -8f, h, s * 3f, 2.4f, white) }
                for (i in 0 until 14) { val a = 2 * PI_ * i / 14; ball(-8f + (r + 3.6f) * cos(a), h + (r + 3.6f) * sin(a), 0f, 3.2f, if (i % 2 == 0) Kit.lamp(0xF0B24A) else Kit.lamp(0xD9694E), 1f, 8) }; beam(-8f, h, -4f, -8f, h, 4f, 5f, red)
                tier(24f, 0f, listOf(27f to -6f, 0f to 34f)) { dark }; tier(24f, 0f, listOf(2.6f to 31.4f, 0f to 34.6f)) { Kit.WINDOW } },
            // Le Caire : les trois pyramides et le Sphinx.
            Built(52f) { fun pyr(x: Float, z: Float, r: Float, h: Float) { val n = (h / 2.6f).toInt(); for (i in 0 until n) { val a = r * (1 - i / n.toFloat()); block(x, z, a, a, if (i == 0) -8f else h * i / n - .5f, h * (i + 1) / n, if (i % 2 == 0) sand else c(0xCDA064)) } }
                pyr(-20f, -14f, 30f, 47f); tier(-20f, -14f, listOf(6.4f to 41f, 0f to 51f)) { white }; pyr(27f, 14f, 21f, 32f); pyr(28f, -28f, 12f, 18f); box(-8f, 12f, 32f, 40f, -6f, 7f, 1.6f, sand); box(10f, 24f, 32f, 35f, -6f, 3f, 1f, sand); box(10f, 24f, 37f, 40f, -6f, 3f, 1f, sand); lathe(9f, 36f, listOf(6f to 6f, 5f to 12f, 2.6f to 17f, 0f to 17.6f), 8) { sand } },
            // Jaipur : le palais des vents, tout en alcoves roses.
            Built(32f) { val p = c(0xDB8A70); val q = c(0xE7A58A); for ((i, w) in listOf(30f, 30f, 24f, 16f, 9f).withIndex()) { val y = i * 11f; block(0f, 0f, 6f - i * .6f, w, if (i == 0) -6f else y, y + 11f, p); var z = -w + 3.4f; while (z < w - 2f) { for (s in SIDES) { tube(s * (6f - i * .6f), z, 2.7f, y + 1f, 2.7f, y + 8.4f, q, 8); dome(s * (6f - i * .6f), z, 3f, y + 8.4f, white, .8f, 8); block(s * (8.2f - i * .6f), z, .7f, 1f, y + 3f, y + 6.6f, Kit.WINDOW) }; z += 6.6f } }
                for (z in listOf(-6f, 0f, 6f)) onion(0f, z, 2.6f, 55f, white, gold) },
            // San Francisco : la pyramide de la Transamerica.
            Built(20f) { tier(0f, 0f, listOf(19f to -6f, 17f to 8f, 0f to 128f)) { white }; for (i in 0..17) { val y = 10f + i * 5.4f; val r = 17f * (128f - y) / 120f + .25f; tier(0f, 0f, listOf(r to y, r - .28f to y + 2.4f)) { Kit.WINDOW } }; for (s in SIDES) box(-1.6f, 1.6f, s * 6f - 2.4f, s * 6f + 2.4f, 60f, 92f, .4f, white); tier(0f, 0f, listOf(3.2f to 106f, 0f to 129f)) { c(0xC9CDD0) } },
            // Bangkok : le Wat Arun, un prang et ses quatre gardiens.
            Built(31f) { fun prang(x: Float, z: Float, k: Float) { val st = listOf(15f to -6f, 15f to 6f, 12f to 8f, 12f to 16f, 9f to 19f, 9f to 27f, 6.4f to 32f, 5.4f to 46f, 5.8f to 56f, 4.6f to 68f, 2f to 76f, 0f to 80f).map { (r, y) -> r * k to y * k }; lathe(x, z, st, 8) { when (it % 4) { 0 -> white; 1 -> gold; 2 -> c(0xE6D9C2); else -> copper } }; beam(x, 78f * k, z, x, 90f * k, z, 1f, gold) }
                block(0f, 0f, 29f, 29f, -8f, 4f, stone); prang(0f, 0f, 1.12f); for (a in SIDES) for (b in SIDES) prang(a * 21f, b * 21f, .46f) },
            // Osaka : le chateau, blanc, vert et or, sur son socle de pierre.
            Built(32f) { val g = c(0x6FA08C); tier(0f, 0f, listOf(44f to -8f, 36f to 6f, 32f to 18f, 0f to 18f)) { c(0xB3AC9E) }; with(Kit) { for ((i, w) in listOf(19f, 15.6f, 12f, 8.6f).withIndex()) { val y = 18f + i * 12f; walls(0f, 0f, w, w * .86f, y, y + 9f, white, 8f, 4.4f, 3.6f); hip(0f, 0f, w, w * .86f, y + 8f, if (i == 3) 9f else 5.4f, g, 3.6f); if (i < 3) for (s in SIDES) slope(g, -5f, y + 9f, s * (w * .86f + 3f), 5f, y + 9f, s * (w * .86f + 3f), 0f, y + 14f, s * (w * .5f)) } }
                block(0f, 0f, 8.8f, 7.6f, 58f, 59.4f, gold); for (s in SIDES) beam(s * 1.6f, 69f, 0f, s * 3f, 74f, 0f, 1.4f, gold) },
            // Saint-Petersbourg : le Sauveur-sur-le-Sang-Verse.
            Built(27f) { with(Kit) { walls(0f, 0f, 18f, 13f, 0f, 26f, brick, 12f, 6f, 8f) }; for (s in SIDES) { block(0f, s * 13.4f, 6f, .5f, 4f, 22f, white); block(s * 18.4f, 0f, .5f, 6f, 4f, 22f, white) }; block(0f, 0f, 18.6f, 13.6f, 24f, 26.6f, white)
                tube(0f, 0f, 6f, 26f, 5f, 44f, white, 8); spire(0f, 0f, 6f, 44f, 18f, c(0xD99A4A)); onion(0f, 0f, 3f, 60f, c(0x4F8F7A), gold); for ((i, p) in listOf(V2(-11f, -7f), V2(-11f, 7f), V2(11f, -7f), V2(11f, 7f)).withIndex()) { tube(p.x, p.y, 4f, 26f, 4f, 38f, white, 10); onion(p.x, p.y, 5f, 38f, listOf(c(0x3F78A6), c(0x5E9A6A), c(0xE0AE48), c(0xC9583F))[i], gold) }
                block(-24f, 0f, 6f, 6f, -6f, 46f, brick); block(-24f, 0f, 6.6f, 6.6f, 32f, 35f, white); onion(-24f, 0f, 6.4f, 46f, gold, gold) },
            // Istanbul : la mosquee bleue, ses demi-coupoles et ses six minarets.
            Built(40f) { val lead = c(0x8FA6B4); with(Kit) { walls(0f, 0f, 22f, 22f, 0f, 18f, stone, 8f, 6f, 5f) }; for (a in SIDES) { dome(a * 14f, 0f, 12f, 20f, lead, .8f); dome(0f, a * 14f, 12f, 20f, lead, .8f); for (b in SIDES) { tube(a * 16f, b * 16f, 5f, 18f, 5f, 22f, stone); dome(a * 16f, b * 16f, 5f, 22f, lead) } }; tube(0f, 0f, 14f, 18f, 14f, 32f, stone, 24); for (i in 0 until 16) { val t = 2 * PI_ * i / 16; block(14f * cos(t), 14f * sin(t), .9f, .9f, 26f, 30f, Kit.WINDOW) }; dome(0f, 0f, 14.4f, 32f, lead, .82f, 28); beam(0f, 43f, 0f, 0f, 50f, 0f, 1f, gold)
                for ((x, z) in listOf(-29f to -29f, -29f to 29f, 29f to -29f, 29f to 29f, 0f to -34f, 0f to 34f)) { lathe(x, z, listOf(3f to -6f, 2.4f to 30f, 3.4f to 31f, 3.4f to 33f, 2f to 33f, 1.8f to 46f, 2.8f to 47f, 2.8f to 49f, 1.6f to 49f, 1.5f to 58f, 2.2f to 58f, 0f to 70f), 10) { if (it == 10) lead else stone } } },
            // Tokyo : la tour rouge et blanche.
            Built(26f) { lattice(listOf(0f to 21f, 12f to 16f, 24f to 12.4f, 38f to 9.4f, 52f to 7f, 66f to 5.2f, 80f to 3.7f, 94f to 2.5f, 108f to 1.4f), 5.4f, 1) { if (it % 2 == 0 && it > 1) white else red }; block(0f, 0f, 14f, 14f, -6f, 9f, white); block(0f, 0f, 9.6f, 9.6f, 50f, 58f, white); block(0f, 0f, 9.8f, 9.8f, 52f, 55.4f, Kit.WINDOW); block(0f, 0f, 4.2f, 4.2f, 86f, 91f, white); block(0f, 0f, 4.4f, 4.4f, 87.4f, 89.6f, Kit.WINDOW); for (i in 0..3) beam(0f, 108f + i * 8f, 0f, 0f, 116f + i * 8f, 0f, 1.5f - .25f * i, if (i % 2 == 0) white else red) },
            // Hong Kong : la tour de la Bank of China, quatre prismes de verre.
            Built(20f) { val gl = c(0x9FBCC9); for ((i, p) in listOf(V2(0f, -1f) to 48f, V2(1f, 0f) to 74f, V2(0f, 1f) to 100f, V2(-1f, 0f) to 126f).withIndex()) { val (d, h) = p; val u = d * 14f + d.perp() * 14f; val v = d * 14f - d.perp() * 14f; extrude(listOf(V2(0f, 0f), u, v), -6f, h, 0f, if (i % 2 == 0) gl else c(0x8FAEBD)); slope(c(0xB9D0DA), 0f, h + 14f, 0f, u.x, h, u.y, v.x, h, v.y); face(gl, 0f, h, 0f, 0f, h + 14f, 0f, u.x, h, u.y); face(gl, 0f, h, 0f, v.x, h, v.y, 0f, h + 14f, 0f)
                    var y = 0f; while (y + 26f <= h + 1f) { val e = d * 14.3f; val a = e + d.perp() * 14f; val b = e - d.perp() * 14f; beam(a.x, y, a.y, b.x, y + 26f, b.y, 1f, white); beam(b.x, y, b.y, a.x, y + 26f, a.y, 1f, white); beam(a.x, y, a.y, b.x, y, b.y, 1f, white); y += 26f }; beam(u.x, 0f, u.y, u.x, h, u.y, 1.2f, white); beam(v.x, 0f, v.y, v.x, h, v.y, 1.2f, white) }
                for (z in SIDES) beam(-3f, 130f, z * 2.4f, -3f, 158f, z * 2.4f, 1f, white) },
            // Rome : le Colisee, son grand mur creve et ses arcades.
            Built(42f) { val t = c(0xDCC49A); val u = c(0xC9AE82); val n = 40; val ax = 41f; val az = 34f
                fun p(i: Int, k: Float, y: Float): FloatArray { val a = 2 * PI_ * i / n; return floatArrayOf(ax * k * cos(a), y, az * k * sin(a)) }
                fun wall(i: Int, k: Float, y0: Float, y1: Float, col: Int, out: Boolean) { val a = p(if (out) i + 1 else i, k, y0); val b = p(if (out) i else i + 1, k, y0); face(col, a[0], y0, a[2], b[0], y0, b[2], b[0], y1, b[2], a[0], y1, a[2]) }
                fun top(i: Int, k: Float, q: Float, y: Float, z: Float, col: Int) { val a = p(i, k, y); val b = p(i + 1, k, y); val d = p(i + 1, q, z); val e = p(i, q, z); slope(col, a[0], y, a[2], b[0], y, b[2], d[0], z, d[2], e[0], z, e[2]) }
                // Une travee percee d'un arc : la nuit, chaque arc s'allume.
                fun arch(i: Int, k: Float, y: Float) { val a = 2 * PI_ * (i + .5f) / n; val cx = ax * k * cos(a); val cz = az * k * sin(a); val w = p(i, k, 0f); val v = p(i + 1, k, 0f); val l = hypot(w[0] - v[0], w[2] - v[2]); val dx = (w[0] - v[0]) / l; val dz = (w[2] - v[2]) / l; val nx = -dz * -.25f; val nz = dx * -.25f; val s = if (nx * cx + nz * cz > 0) 1f else -1f
                    val r = 1.7f; val pts = ArrayList<Float>(); fun at(x: Float, h: Float) { pts += cx + dx * x + nx * s; pts += y + h; pts += cz + dz * x + nz * s }; at(-r, 0f); at(r, 0f); for (j in 0..6) { val b = PI_ * j / 6; at(r * cos(b), 5f + r * sin(b)) }; face(Kit.WINDOW, *pts.toFloatArray()) }
                disc(V2(0f, 0f), 49f, 1f, 8f, stone, n = 32)
                for (i in 0 until n) { val high = when (i) { in 6..28 -> 4; 5, 29 -> 3; else -> 2 }; val h = high * 11f + if (high == 4) 2f else 0f
                    wall(i, 1f, -4f, h, t, true); wall(i, .86f, -4f, h, u, false); top(i, 1f, .86f, h, h, t)
                    for (q in 1..high) { wall(i, 1.016f, q * 11f - 1.2f, q * 11f, u, true); top(i, 1.016f, 1f, q * 11f, q * 11f, u) }
                    for (q in 0 until min(3, high)) arch(i, 1.002f, q * 11f + 1.4f); if (high == 4 && i % 2 == 0) { val a = 2 * PI_ * (i + .5f) / n; block(ax * 1.004f * cos(a), az * 1.004f * sin(a), 1f, 1f, 37f, 40f, dark) }
                    // La breche : les bords du grand mur se voient en tranche.
                    val near = when (i) { in 6..28 -> 4; 5, 29 -> 3; else -> 2 }; for ((j, e) in listOf(i - 1 to i, i + 1 to i + 1)) { val o = when ((j + n) % n) { in 6..28 -> 46f; 5, 29 -> 33f; else -> 22f }; if (o < near * 11f) { val a = p(e, 1f, 0f); val b = p(e, .86f, 0f); for (z in 0..1) { val x = if (z == 0) a else b; val y = if (z == 0) b else a; face(u, x[0], o, x[2], y[0], o, y[2], y[0], h, y[2], x[0], h, x[2]) } } }
                    for (q in 0..3) { val k = .8f - q * .1f; val y = 17f - q * 4.6f; top(i, k + .06f, k - .04f, y, y, if (q % 2 == 0) u else t); wall(i, k - .04f, y - 4.6f, y, t, false) }; top(i, .46f, .01f, 1.4f, 1.4f, sand) }
                for (k in -3..3) block(0f, k * 3.4f, 15f - abs(k) * 1.6f, .5f, 1f, 4f, u) },
            // Sydney : l'Opera, ses voiles blanches sur leur socle.
            Built(44f) { val base = c(0xCFAF98); val sail = c(0xFAF7EF); val rib = c(0xE4DFD2); val glass = c(0x6F8792); val mullion = c(0x8FA3AB)
                extrude(listOf(V2(-44f, -20f), V2(26f, -26f), V2(46f, -12f), V2(46f, 14f), V2(26f, 26f), V2(-44f, 20f)), -8f, 7f, .8f, base); for (i in 0..4) box(-50f + i * 1.6f, -43f, -15f, 15f, -8f, i * 1.6f, 0f, base)
                /** Une voile : deux quartiers de sphere qui se rejoignent sur l'arete, et la verriere dans sa bouche. d : sens ou elle regarde. */
                fun shell(x: Float, z: Float, l: Float, w: Float, h: Float, d: Float) { val m = 9; val q = 6
                    fun ridge(t: Float) = floatArrayOf(x + d * l * (t.pow(1.25f) - .5f), 7f + h * sin(t * PI_ / 2).pow(.85f), z)
                    for (s in SIDES) { fun at(i: Int, j: Int): FloatArray { val r = ridge(i / m.toFloat()); val v = j / q.toFloat(); val fx = x + d * l * (-.18f + .3f * i / m); val b = sin(PI_ * v)
                            return floatArrayOf(fx + (r[0] - fx) * v, 7f + (r[1] - 7f) * v + b * h * .1f * i / m, z + s * (w * (1f - v) + b * w * .34f) * (.35f + .65f * sin(PI_ / 2 * min(1f, i / m.toFloat() * 1.6f)))) }
                        for (i in 0 until m) for (j in 0 until q) { val a = at(i, j); val b = at(i + 1, j); val e = at(i + 1, j + 1); val g = at(i, j + 1); val col = if (i == m - 1) rib else sail
                            face(col, a[0], a[1], a[2], b[0], b[1], b[2], e[0], e[1], e[2], g[0], g[1], g[2]); face(col, g[0], g[1], g[2], e[0], e[1], e[2], b[0], b[1], b[2], a[0], a[1], a[2]) }
                        // La verriere, un peu en retrait.
                        val o = floatArrayOf(x + d * l * .08f, 7f, z); for (j in 0 until q) { val a = at(m - 1, j); val b = at(m - 1, j + 1); val pane = if (j == 0) Kit.WINDOW else if (j % 2 == 1) glass else mullion; face(pane, o[0], o[1], o[2], a[0], a[1], a[2], b[0], b[1], b[2]); face(pane, b[0], b[1], b[2], a[0], a[1], a[2], o[0], o[1], o[2]) } } }
                shell(-17f, -9f, 24f, 10f, 30f, 1f); shell(2f, -9f, 30f, 12f, 46f, 1f); shell(23f, -9f, 26f, 10f, 32f, 1f); shell(-32f, -9f, 18f, 9f, 20f, -1f)
                shell(-13f, 13f, 19f, 7.6f, 22f, 1f); shell(2f, 13f, 24f, 9f, 33f, 1f); shell(19f, 13f, 20f, 7.6f, 23f, 1f); shell(-25f, 13f, 14f, 7f, 15f, -1f); shell(-37f, 17f, 9f, 4.6f, 11f, 1f) },
            // Rio : le Christ redempteur, bras ouverts sur son rocher.
            Built(38f) { val rock = c(0x9A9488); val moss = c(0x74946A); val soap = c(0xEFEBE0)
                // Le rocher, en facettes : la foret monte plus ou moins haut selon le versant, la pierre nue tient le sommet.
                val n = 30; val rings = listOf(40f to -8f, 38f to 3f, 34f to 11f, 29.5f to 19f, 25f to 27f, 20.5f to 35f, 16f to 43f, 12f to 50f, 8f to 56f)
                fun at(k: Int, i: Int): FloatArray { val (r, y) = rings[k]; val a = 2 * PI_ * (i + k * .5f) / n; val z = if (k == rings.lastIndex) 1f else 1f + .11f * sin(a * 3f + k * .4f) + .05f * sin(a * 7f + k); return floatArrayOf(r * z * cos(a), y + if (k in 1..6) 2.2f * sin(a * 5f + k * 2f) else 0f, r * z * .84f * sin(a)) }
                fun facet(p: FloatArray, q: FloatArray, r: FloatArray) { val x = (p[0] + q[0] + r[0]) / 3; val y = (p[1] + q[1] + r[1]) / 3; val a = atan2((p[2] + q[2] + r[2]) / 3, x); val wood = 21f + 9f * sin(a * 2f + 1f) + 6f * sin(a * 5f); face(if (y < wood) moss else if (y < wood + 5f) c(0x87957A) else rock, p[0], p[1], p[2], q[0], q[1], q[2], r[0], r[1], r[2]) }
                for (k in 0 until rings.size - 1) for (i in 0 until n) { facet(at(k, i), at(k + 1, i), at(k, i + 1)); facet(at(k, i + 1), at(k + 1, i), at(k + 1, i + 1)) }
                disc(V2(0f, 0f), 8f, 57f, 3f, stone, n = 12); tier(0f, 0f, listOf(5.4f to 57f, 4.8f to 66f, 5.4f to 66f, 5.4f to 67.4f, 0f to 67.4f)) { stone }
                lathe(0f, 0f, listOf(3.9f to 67f, 3.2f to 74f, 3f to 84f, 3.7f to 92f, 3.2f to 96f, 1.5f to 98f), 12) { soap }; for (i in 0 until 8) { val a = 2 * PI_ * i / 8; beam(3.8f * cos(a), 67f, 3.8f * sin(a), 3.2f * cos(a), 88f, 3.2f * sin(a), .9f, c(0xDDD7C8)) }
                for (s in SIDES) { val z = s * 17f; face(soap, -1.9f, 95.6f, 0f, -1.4f, 95f, z, -1.4f, 92f, z, -2.2f, 86f, s * 2f); box(-1.7f, 1.7f, min(0f, s * 15f), max(0f, s * 15f), 91.4f, 95.4f, .9f, soap); box(-1.5f, 1.5f, min(s * 6f, s * 14f), max(s * 6f, s * 14f), 88.6f, 92f, .6f, soap); box(-1.1f, 1.1f, min(s * 15f, s * 19f), max(s * 15f, s * 19f), 92.2f, 94.6f, .8f, soap) }
                ball(0f, 100.6f, 0f, 2.7f, soap, 1.2f, 12) },
        )
    }
}
