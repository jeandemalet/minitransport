package com.demalet.minitransport.stage

import com.demalet.minitransport.core.V2
import com.demalet.minitransport.stage.Kit.INK
import com.demalet.minitransport.stage.Kit.PAPER
import com.demalet.minitransport.stage.Kit.STONE
import com.demalet.minitransport.stage.Kit.WINDOW
import com.demalet.minitransport.stage.Kit.WOOD
import com.demalet.minitransport.stage.Kit.own
import com.demalet.minitransport.stage.Kit.tone
import kotlin.math.*

/** Pieces des villes d'eau. x va vers l'eau pour un palais, un ponton ou un portail ; il s'en eloigne pour un lieu. */
object Venice {
    private val CREAM = own(0xF1E7D3); private val BRICK = own(0xB4705A); private val DEEP = own(0x15161B); private val HULL = own(0x2C3946); private val DECK = own(0xC59B68); private val GOLD = own(0xE2AB3C)
    /** Fenetre a arc, tournee vers x (s = 1 ou -1) ou vers z. */
    private fun Mesh.window(x: Float, z: Float, y: Float, h: Float, s: Int, side: Boolean = false, w: Float = 1.5f) {
        if (side) { box(x - w, x + w, z - .3f, z + .3f, y, y + h, 0f, WINDOW); box(x - w - .5f, x + w + .5f, z - .5f, z + .5f, y - .7f, y, .1f, STONE) }
        else { box(x - .3f, x + .3f, z - w, z + w, y, y + h, 0f, WINDOW); box(x - .5f, x + .6f * s.coerceAtLeast(0) + .5f, z - w - .5f, z + w + .5f, y - .7f, y, .1f, STONE) }
    }
    /** Toit a quatre pans, faitage le long de z. */
    private fun Mesh.hip(x: Float, z: Float, w: Float, d: Float, y: Float, rise: Float, col: Int = tone(1f)) {
        val t = y + rise; val g = max(0f, d - w)
        slope(col, x + w, y, z - d, x + w, y, z + d, x, t, z + g, x, t, z - g); slope(col, x - w, y, z + d, x - w, y, z - d, x, t, z - g, x, t, z + g)
        slope(col, x + w, y, z + d, x - w, y, z + d, x, t, z + g); slope(col, x - w, y, z - d, x + w, y, z - d, x, t, z - g)
        face(tone(.6f), x - w, y, z - d, x - w, y, z + d, x + w, y, z + d, x + w, y, z - d)
    }
    private fun Mesh.gable(x0: Float, x1: Float, z0: Float, z1: Float, h: Float, rise: Float, along: Boolean) {
        box(x0, x1, z0, z1, -4f, h, .2f, CREAM); val e = 1.2f; val t = h + rise; val y = h - .4f
        if (along) { val m = (z0 + z1) / 2; slope(tone(1f), x0 - e, y, z0 - e, x0 - e, t, m, x1 + e, t, m, x1 + e, y, z0 - e); slope(tone(1f), x0 - e, y, z1 + e, x1 + e, y, z1 + e, x1 + e, t, m, x0 - e, t, m)
            face(CREAM, x0, h, z0, x0, h, z1, x0, t - .8f, m); face(CREAM, x1, h, z1, x1, h, z0, x1, t - .8f, m) }
        else { val m = (x0 + x1) / 2; slope(tone(1f), x0 - e, y, z1 + e, m, t, z1 + e, m, t, z0 - e, x0 - e, y, z0 - e); slope(tone(1f), x1 + e, y, z0 - e, m, t, z0 - e, m, t, z1 + e, x1 + e, y, z1 + e)
            face(CREAM, x1, h, z0, x0, h, z0, m, t - .8f, z0); face(CREAM, x0, h, z1, x1, h, z1, m, t - .8f, z1) }
    }

    // ---------------------------------------------------------------- palais
    /** Trois palais : la porte d'eau, un etage de fenetres a arc, un balcon, et le toit a la couleur de la maison. */
    fun palace(v: Int): Mesh.() -> Unit = {
        val h = 17f + v * 3f; val wall = if (v == 1) own(0xE9C9A6) else if (v == 2) own(0xE6BDA6) else CREAM
        box(-22f, -3f, -18f, 18f, -9f, h, .3f, wall); box(-22.4f, -2.6f, -18.4f, 18.4f, -9f, 2f, .3f, STONE)
        hip(-12.5f, 0f, 11.2f, 19.6f, h, 8.5f)
        box(-3f, -2.4f, -3f, 3f, -4f, 7.4f, .2f, DEEP); for (z in listOf(-11.5f, 11.5f)) window(-2.9f, z, 3.4f, 4f, 1)
        for (i in -2..2) window(-2.9f, i * 4.6f, h - 8f, 5.2f, 1, w = 1.35f); window(-2.9f, -14.4f, h - 8f, 4.4f, 1); window(-2.9f, 14.4f, h - 8f, 4.4f, 1)
        box(-3f, -.6f, -11.4f, 11.4f, h - 9.6f, h - 8.8f, .2f, STONE); for (i in -5..5) box(-1.2f, -.8f, i * 2.2f - .3f, i * 2.2f + .3f, h - 8.8f, h - 6.6f, 0f, STONE); box(-1.4f, -.6f, -11.4f, 11.4f, h - 6.8f, h - 6.2f, .1f, STONE)
        for (s in intArrayOf(-1, 1)) for (x in listOf(-17f, -8f)) { window(x, s * 18f, 4f, 4f, 0, true); window(x, s * 18f, h - 8f, 4.6f, 0, true) }
        for (s in intArrayOf(-1, 1)) { box(-18.4f, -15.4f, s * 9f - 1.5f, s * 9f + 1.5f, h + 2f, h + 11f, .2f, BRICK); box(-19.2f, -14.6f, s * 9f - 2.3f, s * 9f + 2.3f, h + 10.4f, h + 12.4f, .4f, STONE) }
    }
    /** Pieu d'amarrage raye. */
    val post: Mesh.() -> Unit = { for (i in 0..6) lathe(0f, 0f, listOf(1.5f to -9f + i * 3f, 1.5f to -6f + i * 3f), 9) { if (i % 2 == 0) PAPER else tone(1f) }; ball(0f, 12.6f, 0f, 1.9f, GOLD, 1f, 8) }

    /** Quai d'un palais, au bord de l'eau, ou simple cour quand l'eau n'y vient pas encore. */
    val quay: Mesh.() -> Unit = { box(-4f, 27f, -16.6f, 16.6f, -9f, 1.7f, .5f, STONE, own(0xEDE4D2)); box(25.4f, 27.6f, -16.8f, 16.8f, -9f, 2.1f, .3f, STONE, PAPER) }
    val yard: Mesh.() -> Unit = { box(-4f, 21f, -16.6f, 16.6f, -3f, .9f, .4f, STONE, own(0xE2D8C4)) }
    /** Fil de l'eau : un chevron pose dessus, un souffle de vent, la vase de deux berges, une feuille et sa fleur. */
    val chevron: Mesh.() -> Unit = { for (s in intArrayOf(-1, 1)) beam(3.4f, 0f, 0f, -1.8f, 0f, s * 5f, .85f, tone(1f)) }
    val gust: Mesh.() -> Unit = { beam(-13f, 0f, 0f, 13f, 0f, 0f, .7f, tone(1f)) }
    val silt: Mesh.() -> Unit = { for (s in intArrayOf(-1, 1)) extrude(listOf(V2(-20.6f, s * 7f - 4.4f), V2(20.6f, s * 7f - 4.4f), V2(20.6f, s * 7f + 4.4f), V2(-20.6f, s * 7f + 4.4f)), -4f, 1f, 2.6f, tone(.86f), tone(1f)) }
    val lily: Mesh.() -> Unit = { extrude(listOf(V2(0f, 0f)) + (0..14).map { val a = .35f + it / 14f * 5.6f; V2(4f * cos(a), 4f * sin(a)) }, -.4f, .5f, .15f, tone(.8f), tone(1f)) }
    val bloom: Mesh.() -> Unit = { for (i in 0..5) { val a = i * 1.047f; ball(1.7f * cos(a), 1f, 1.7f * sin(a), 1.35f, own(0xE3A3B6), .8f, 7) }; ball(0f, 1.8f, 0f, 1.1f, GOLD, 1f, 7) }

    // ---------------------------------------------------------------- lieux
    val plaza: Mesh.() -> Unit = { box(24f, 98f, -50f, 50f, -9f, 1.9f, .4f, STONE, own(0xEDE4D2)); for (i in intArrayOf(-3, -1, 1, 3)) lathe(24.6f, i * 8.3f, listOf(1.2f to 1.6f, 1f to 4f, 1.7f to 4.6f, 0f to 5.6f), 8) { INK } }
    /** Marche : une halle de toile rayee sur ses poteaux, les etals dessous. */
    private val market: Mesh.() -> Unit = {
        for (i in 0..6) { val z = -42f + i * 12f; val c = if (i % 2 == 0) tone(1f) else PAPER
            for (s in intArrayOf(-1, 1)) { val a = floatArrayOf(s * 20f, 12f, z, 0f, 23f, z, 0f, 23f, z + 12f, s * 20f, 12f, z + 12f); val b = FloatArray(12) { a[(3 - it / 3) * 3 + it % 3] }; slope(c, *(if (s < 0) b else a)); face(tone(.7f), *(if (s < 0) a else b)); box(s * 20f - .5f, s * 20f + .5f, z + .2f, z + 11.8f, 8.6f, 12.4f, .2f, c) } }
        for (i in 0..7) for (s in intArrayOf(-1, 1)) box(s * 19f - .7f, s * 19f + .7f, -42.6f + i * 12f, -41.4f + i * 12f, 1f, 12f, 0f, INK)
        for (i in 0..6) for (s in intArrayOf(-1, 1)) { val z = -36f + i * 12f; box(s * 10f - 4f, s * 10f + 4f, z - 4f, z + 4f, 1f, 5.4f, .4f, WOOD); for (q in 0..2) ball(s * 10f - 2.4f + q * 2.4f, 6f, z + (q % 2) * 2.4f - 1f, 1.5f, own(intArrayOf(0xD0573F, 0xE2AB3C, 0x7FA06B)[(i + q) % 3]), 1f, 6) }
    }
    /** Gare : deux nefs de verre et la tour de l'horloge, face a l'eau. */
    private val station: Mesh.() -> Unit = {
        box(-20f, 20f, -44f, 44f, -2f, 8f, .4f, CREAM); for (i in 0..8) { val z = -38f + i * 9.5f; if (abs(z) > 7f) window(-20f, z, 2.6f, 4.2f, -1); window(20f, z, 2.6f, 4.2f, 1) }
        for (x in floatArrayOf(-9.6f, 9.6f)) for (k in 0..6) { val a = PI.toFloat() * k / 7; val b = PI.toFloat() * (k + 1) / 7; val c = if (k in 2..4) Kit.GLASS else tone(1f)
            slope(c, x + 9.6f * cos(a), 8f + 10f * sin(a), -44f, x + 9.6f * cos(a), 8f + 10f * sin(a), 44f, x + 9.6f * cos(b), 8f + 10f * sin(b), 44f, x + 9.6f * cos(b), 8f + 10f * sin(b), -44f)
            for (z in floatArrayOf(-44f, 44f)) { val p = floatArrayOf(x, 8f, z, x + 9.6f * cos(a), 8f + 10f * sin(a), z, x + 9.6f * cos(b), 8f + 10f * sin(b), z); if (z > 0) face(Kit.GLASS, *p) else face(Kit.GLASS, p[6], p[7], p[8], p[3], p[4], p[5], p[0], p[1], p[2]) } }
        for (i in 0..6) for (x in floatArrayOf(-9.6f, 9.6f)) for (k in 0..6) { val a = PI.toFloat() * k / 7; val b = PI.toFloat() * (k + 1) / 7; val z = -42f + i * 14f; beam(x + 9.7f * cos(a), 8f + 10.1f * sin(a), z, x + 9.7f * cos(b), 8f + 10.1f * sin(b), z, .9f, PAPER) }
        box(-25f, -16f, -5.4f, 5.4f, -2f, 33f, .5f, CREAM); box(-26f, -15f, -6.4f, 6.4f, 21f, 22.2f, .3f, STONE); hip(-20.5f, 0f, 5.6f, 6.4f, 33f, 10f)
        beam(-24.6f, 27.4f, 0f, -26f, 27.4f, 0f, 7.6f, INK); beam(-24.6f, 27.4f, 0f, -26.3f, 27.4f, 0f, 6.2f, WINDOW); beam(-26.6f, 27.4f, 0f, -26.6f, 30.2f, 0f, .6f, INK); beam(-26.6f, 27.4f, 0f, -26.6f, 27.4f, 1.9f, .6f, INK)
    }
    /** Eglise : nef et transept en croix, dome sur son tambour, et le campanile a part. */
    private val church: Mesh.() -> Unit = {
        gable(-22f, 21f, -10f, 10f, 14f, 7f, true); gable(-9f, 11f, -27f, 27f, 13f, 7f, false)
        box(-22.8f, -22f, -2.6f, 2.6f, 1f, 8f, .1f, DEEP); beam(-22f, 12.6f, 0f, -22.8f, 12.6f, 0f, 4.2f, WINDOW); for (s in intArrayOf(-1, 1)) for (x in listOf(-17f, 16f)) window(x, s * 10f, 5f, 5f, 0, true)
        lathe(1f, 0f, listOf(12.4f to 14f, 12.4f to 25f, 13.4f to 25f, 13.4f to 26.2f), 26) { if (it >= 1) STONE else CREAM }; for (i in 0..9) { val a = i * .6283f; box(1f + cos(a) * 12.2f - .8f, 1f + cos(a) * 12.2f + .8f, sin(a) * 12.2f - .8f, sin(a) * 12.2f + .8f, 18f, 23f, 0f, WINDOW) }
        lathe(1f, 0f, (0..8).map { val t = it / 8f * PI.toFloat() / 2; 12.6f * cos(t) to 26f + 13.4f * sin(t) }, 26) { tone(1f) }
        lathe(1f, 0f, listOf(2.6f to 39f, 2.6f to 43f, 3.2f to 43f, 0f to 47f), 12) { if (it == 0) PAPER else tone(1f) }; beam(1f, 46f, 0f, 1f, 51f, 0f, .7f, GOLD); beam(1f, 49f, -1.6f, 1f, 49f, 1.6f, .7f, GOLD)
        box(6.6f, 19.4f, 30.6f, 43.4f, -4f, 44f, .3f, BRICK); box(5.6f, 20.4f, 29.6f, 44.4f, 44f, 45.6f, .3f, STONE); box(7.4f, 18.6f, 31.4f, 42.6f, 45.6f, 54f, .2f, CREAM); for (q in intArrayOf(-1, 1)) { box(13f + q * 5.7f - .2f, 13f + q * 5.7f + .2f, 34f, 40f, 47f, 52.4f, 0f, DEEP); box(10f, 16f, 37f + q * 5.7f - .2f, 37f + q * 5.7f + .2f, 47f, 52.4f, 0f, DEEP) }
        hip(13f, 37f, 6.6f, 6.6f, 54f, 15f)
    }
    /** Jardin : pelouse, allees, arbres et kiosque. */
    private val garden: Mesh.() -> Unit = {
        pill(-20f, 20f, -44f, 44f, 5f, 1f, 3f, .4f, tone(.82f), tone(.96f)); for (s in intArrayOf(-1, 1)) { ribbon(listOf(V2(0f, s * 8f), V2(0f, s * 43f)), 5f, .3f, PAPER, ends = false) { 3.2f }; ribbon(listOf(V2(s * 8f, 0f), V2(s * 19f, 0f)), 5f, .3f, PAPER, ends = false) { 3.2f } }
        val tree = Mesh().apply(Kit.tree); for ((i, p) in listOf(V2(-12f, -34f), V2(10f, -36f), V2(-10f, -18f), V2(12f, -20f), V2(-12f, 16f), V2(11f, 19f), V2(-11f, 34f), V2(12f, 35f)).withIndex()) stamp(tree, p.x, 2.6f, p.y, .95f + i % 3 * .16f, i * 1.1f)
        disc(V2(0f, 0f), 10.6f, 4.6f, 2f, STONE, n = 8); for (i in 0..7) { val a = i * .7854f; beam(cos(a) * 8.6f, 4f, sin(a) * 8.6f, cos(a) * 8.6f, 15f, sin(a) * 8.6f, .9f, PAPER) }
        lathe(0f, 0f, listOf(11f to 15f, 11f to 16.2f, 0f to 23f), 8) { if (it == 0) PAPER else tone(1f) }; ball(0f, 23.4f, 0f, 1.4f, GOLD, 1f, 8)
    }
    /** Theatre : gradins en demi-cercle qui montent vers la ville, la scene tournee vers l'eau. */
    private val theatre: Mesh.() -> Unit = {
        fun arc(r: Float) = (0..18).map { val a = -PI.toFloat() / 2 + PI.toFloat() * it / 18; V2(-20f + r * cos(a), r * sin(a)) }
        for (i in 0..3) { val r = 17.5f + i * 7f; ribbon(arc(r), 7.2f, 22f, if (i % 2 == 0) tone(1f) else PAPER, CREAM) { 5f + i * 5f } }
        ribbon(arc(41f), 2.4f, 26f, STONE, CREAM) { 24f }; for (i in 1..17) { val a = -PI.toFloat() / 2 + PI.toFloat() * i / 18; val p = V2(-20f + 42.2f * cos(a), 42.2f * sin(a)); box(p.x - .9f, p.x + .9f, p.y - .9f, p.y + .9f, 6f, 13f, 0f, WINDOW) }
        extrude((0..14).map { val a = -PI.toFloat() / 2 + PI.toFloat() * it / 14; V2(-20f + 13.6f * cos(a), 13.6f * sin(a)) }, -2f, 3.2f, .2f, WOOD); box(-25f, -19.4f, -14f, 14f, -2f, 4.6f, .3f, WOOD)
        for (s in intArrayOf(-1, 1)) { box(-25f, -21f, s * 15f - 2f, s * 15f + 2f, -2f, 19f, .3f, STONE) }; box(-25.4f, -20.6f, -18f, 18f, 19f, 22.4f, .5f, tone(1f))
    }
    fun landmark(k: Int) = when (k) { 0 -> market; 1 -> station; 2 -> church; 4 -> theatre; else -> garden }

    // ---------------------------------------------------------------- bateaux, passants et pontons
    private fun lens(l: Float, w: Float, bow: Float = 1f) = (0..10).map { val t = -1f + it / 5f; V2(l * t * if (t > 0) bow else 1f, -w * (1f - t * t).coerceAtLeast(0f).pow(.7f)) } + (9 downTo 1).map { val t = -1f + it / 5f; V2(l * t * if (t > 0) bow else 1f, w * (1f - t * t).coerceAtLeast(0f).pow(.7f)) }
    /** Barque effilee, sa proue relevee, une petite cabine claire. */
    val skiff: Mesh.() -> Unit = { extrude(lens(14f, 4.9f), -2f, 2.6f, .5f, tone(.7f), tone(1f), true); extrude(lens(10f, 3.2f), 2.4f, 2.9f, .1f, DECK, DECK, true); beam(12.4f, 2f, 0f, 15f, 6.4f, 0f, 1f, tone(.7f)); beam(-12.4f, 2f, 0f, -14.6f, 4.8f, 0f, .9f, tone(.7f)); box(-8.4f, -2.6f, -2.7f, 2.7f, 2.6f, 6.6f, .6f, PAPER); box(-2.7f, -2.4f, -2f, 2f, 4f, 5.8f, 0f, WINDOW) }
    /** Vaporetto : coque sombre, pont de bois ouvert ou l'on voit les passants, passerelle vitree a l'avant. */
    val liner: Mesh.() -> Unit = {
        val o = listOf(V2(-25f, 5f), V2(-25f, -5f), V2(-22f, -7.8f)) + (0..8).map { val t = it / 8f * PI.toFloat() / 2; V2(8f + 19f * sin(t), -7.8f * cos(t).coerceAtLeast(0f).pow(.7f)) } + (7 downTo 0).map { val t = it / 8f * PI.toFloat() / 2; V2(8f + 19f * sin(t), 7.8f * cos(t).coerceAtLeast(0f).pow(.7f)) } + V2(-22f, 7.8f)
        extrude(o, -3f, 2f, .4f, HULL, HULL, true); extrude(o.map { it * .985f }, 2f, 5f, .5f, tone(1f), DECK, true)
        box(10.4f, 17f, -5.2f, 5.2f, 4.6f, 12.6f, .8f, PAPER); box(16.6f, 17.4f, -4.2f, 4.2f, 8.2f, 11.4f, 0f, WINDOW); for (s in intArrayOf(-1, 1)) box(11.6f, 15.6f, s * 5.2f - .3f, s * 5.2f + .3f, 8.2f, 11.4f, 0f, WINDOW); box(9.6f, 18f, -6f, 6f, 12.6f, 13.6f, .3f, GOLD)
        for (s in intArrayOf(-1, 1)) { beam(-22f, 8.6f, s * 7f, 10f, 8.6f, s * 7f, .7f, STONE); for (i in 0..4) beam(-22f + i * 8f, 5f, s * 7f, -22f + i * 8f, 8.6f, s * 7f, .6f, STONE) }
    }
    /** Passant : une silhouette simple, teintee comme sa maison. */
    val folk: Mesh.() -> Unit = { lathe(0f, 0f, listOf(2.6f to 0f, 2.3f to 3f, 1.5f to 6.6f, 0f to 7.2f), 9) { tone(1f) }; ball(0f, 8.6f, 0f, 2.2f, own(0xE8C9A8), 1f, 9) }
    /** Ponton flottant : plancher, bandes jaunes, passerelle vers la rive. */
    val pier: Mesh.() -> Unit = {
        box(11f, 31f, -23f, 23f, -8f, -1.6f, .4f, HULL); box(11f, 31f, -23f, 23f, -1.6f, .6f, .3f, PAPER, DECK); for (s in intArrayOf(-1, 1)) { box(12f, 30f, s * 20.6f - 1.6f, s * 20.6f + 1.6f, .4f, 9f, .4f, GOLD); lathe(9f, s * 21f, listOf(1.7f to -9f, 1.7f to 14f, 0f to 16f), 9) { if (it == 0) WOOD else GOLD } }
        box(29f, 44f, -4.6f, 4.6f, .2f, 1.6f, .2f, WOOD); for (s in intArrayOf(-1, 1)) beam(30f, 5f, s * 4.4f, 43f, 5f, s * 4.4f, .7f, PAPER)
    }
    /** Passerelle en dos d'ane, dans le sens de x. */
    const val ARCH = 7.5f
    val span: Mesh.() -> Unit = { val p = (0..12).map { V2(-23f + 46f * it / 12f, 0f) }; val y = { d: Float -> 1.6f + ARCH * (1f - (d / 23f - 1f).pow(2)) }; ribbon(p, 10f, 2.6f, own(0xE9DFCC), STONE) { y(it) }; for (s in floatArrayOf(-4.6f, 4.6f)) ribbon(p, 1.2f, 3f, STONE, off = s) { y(it) + 3f } }
    /** Tete d'un canal couvert : un mur bas, une voute sombre. x vers la ville. */
    val mouth: Mesh.() -> Unit = { box(9f, 24f, -20f, 20f, -9f, 7f, .6f, STONE, own(0xEDE4D2)); for (i in 0..8) { val a = PI.toFloat() * (i + .5f) / 9; val z = 11.6f * cos(a); val y = -5f + 9f * sin(a); box(7.8f, 9.4f, z - 1.5f, z + 1.5f, y - 1.2f, y + 1.4f, .2f, if (i == 4) PAPER else own(0xC9BFAD)) }; box(8.6f, 9.2f, -10.4f, 10.4f, -9f, 2.4f, 0f, DEEP); box(8.4f, 24.6f, -20.6f, 20.6f, 6.6f, 8f, .3f, PAPER) }
    /** Puits de lumiere au-dessus de la voute. */
    val well: Mesh.() -> Unit = { lathe(0f, 0f, listOf(7.6f to -4f, 7.6f to 3f, 5.4f to 3.4f, 5.4f to 1.8f), 18) { STONE }; disc(V2(0f, 0f), 5.5f, 2f, 1f, own(0x2F6A7C), n = 16) }
}
