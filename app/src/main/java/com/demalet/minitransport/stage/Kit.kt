package com.demalet.minitransport.stage

import com.demalet.minitransport.Glyphs
import com.demalet.minitransport.core.*
import kotlin.math.*

/** Les pieces de la maquette, en unites de carte. Avant vers +x, roues sur y = 0. */
object Kit {
    fun own(c: Int) = c or (255 shl 24)
    /** Fenetre ou lanterne : s'allume la nuit. */
    fun lamp(c: Int) = (c and 0xFFFFFF) or (0x80 shl 24)
    fun tone(k: Float) = Mesh.tone(k)
    val INK = own(0x2B2B30); val PAPER = own(0xF4EFE3); val STEEL = own(0xA9ABB0); val RUBBER = own(0x222226); val WOOD = own(0x8A6A4C); val STONE = own(0xC9C2B4)
    val GLASS = lamp(0x39424E); val WINDOW = lamp(0xFAD488); /** Balise de piste. */ val BEACON = lamp(0xFFDC82)

    val token: Array<Mesh.() -> Unit> = Array(Place.entries.size) { i -> { extrude(Glyphs.of(Place.entries[i]), 0f, .62f, .13f, tone(1f), tone(1f), Place.entries[i] == Place.ROND) } }
    val tokenKey = Array(Place.entries.size) { "token$it" }
    val stationKey = Array(Place.entries.size) { "station$it" }; val plinthKey = Array(Place.entries.size) { "plinth$it" }
    fun station(k: Place): Mesh.() -> Unit = { extrude(Glyphs.of(k).map { it * 22f }, 3f, 15f, 2.6f, tone(.86f), tone(1f), k == Place.ROND) }
    /** La meme piece, allumee de l'interieur. */
    val lanternKey = Array(Place.entries.size) { "lantern$it" }
    fun lantern(k: Place): Mesh.() -> Unit = { lamp(0xFFFFFF).let { extrude(Glyphs.of(k).map { p -> p * 22f }, 3f, 15f, 2.6f, it, it, k == Place.ROND) } }
    fun plinth(k: Place): Mesh.() -> Unit = { extrude(Glyphs.of(k).map { it * 28.5f }, -9f, 4.4f, 1.4f, tone(.9f), tone(1f), k == Place.ROND) }

    private fun nose(m: Float): List<V2> { val h = 10.6f + m; val out = ArrayList<V2>()
        out += V2(-18.5f - m, h - 2f); out += V2(-18.5f - m, -h + 2f); out += V2(-16.5f - m, -h)
        for (i in 0..12) { val t = i / 12f * PI.toFloat() / 2; out += V2(8f + (15f + m) * sin(t), -h * max(0f, cos(t)).pow(.72f)) }
        for (i in 11 downTo 0) { val t = i / 12f * PI.toFloat() / 2; out += V2(8f + (15f + m) * sin(t), h * max(0f, cos(t)).pow(.72f)) }
        out += V2(-16.5f - m, h); return out }
    private fun Mesh.bogies(vararg at: Float) { for (x in at) { box(x - 5f, x + 5f, -7.4f, 7.4f, .4f, 3.6f, .5f, RUBBER); for (s in intArrayOf(-1, 1)) for (q in intArrayOf(-3, 3)) beam(x + q, 2f, s * 7f, x + q, 2f, s * 8.6f, 3.4f, STEEL) } }
    val loco: Mesh.() -> Unit = {
        bogies(-11f, 9f)
        extrude(nose(0f), 3f, 9.4f, .8f, tone(.8f), tone(.8f), true)
        extrude(nose(-.5f), 9.4f, 14f, 2.6f, tone(1f), tone(1f), true)
        // Pare-brise et vitres laterales.
        extrude(nose(-.2f).map { V2(max(it.x, 9f), it.y) }, 9.2f, 12.2f, .5f, GLASS, GLASS, true)
        for (s in intArrayOf(-1, 1)) for (x in listOf(-14f, -7f, 0f)) box(x, x + 5f, s * 10.2f - .35f, s * 10.2f + .35f, 8.6f, 12f, 0f, WINDOW)
        pill(-15.5f, 7.6f, -7.4f, 7.4f, 2f, 13.6f, 14.8f, .5f, tone(.72f))
        for (s in intArrayOf(-1, 1)) ball(21.6f, 6.4f, s * 4.4f, 1.25f, WINDOW, 1f, 8)
    }
    val wagon: Mesh.() -> Unit = {
        bogies(-10f, 10f); box(-24f, 24f, -1.2f, 1.2f, 2.6f, 4.4f, .3f, INK)
        pill(-18.5f, 18.5f, -10.6f, 10.6f, 2.4f, 3f, 9f, .6f, tone(1f))
        pill(-18f, 18f, -10.1f, 10.1f, 2.4f, 9f, 12.4f, .4f, PAPER)
        for (s in intArrayOf(-1, 1)) for (i in 0..3) box(-15f + i * 8f, -9.5f + i * 8f, s * 10.1f - .35f, s * 10.1f + .35f, 8.9f, 11.8f, 0f, WINDOW)
        pill(-18.6f, 18.6f, -10.7f, 10.7f, 2.6f, 12.4f, 14.4f, 1f, tone(1f)); pill(-15.6f, 15.6f, -7.9f, 7.9f, 1.4f, 14.2f, 14.8f, .2f, PAPER)
    }
    val bullet: Mesh.() -> Unit = {
        val h = 10.4f; val p = ArrayList<V2>(); p += V2(-20f, h); p += V2(-20f, -h)
        for (i in 0..12) { val t = i / 12f; p += V2(6f + 28f * t, -h * max(0f, 1f - t * t).pow(.62f)) }; for (i in 11 downTo 0) { val t = i / 12f; p += V2(6f + 28f * t, h * max(0f, 1f - t * t).pow(.62f)) }
        bogies(-12f, 6f); extrude(p, 2.4f, 7f, .6f, tone(1f), tone(1f), true); extrude(p.map { it * .985f }, 7f, 14.4f, 4.6f, PAPER, PAPER, true)
        extrude(listOf(V2(12f, -5.6f), V2(19f, -4f), V2(20.5f, 0f), V2(19f, 4f), V2(12f, 5.6f)).reversed(), 13.4f, 14.9f, .4f, GLASS, GLASS, true)
        for (s in intArrayOf(-1, 1)) for (i in 0..4) box(-17f + i * 5f, -13.6f + i * 5f, s * 10.2f - .3f, s * 10.2f + .3f, 8.2f, 10.8f, 0f, WINDOW)
    }
    val coach: Mesh.() -> Unit = {
        bogies(-12f, 12f); pill(-21f, 21f, -10.4f, 10.4f, 1.4f, 2.4f, 7f, .6f, tone(1f)); pill(-21f, 21f, -10.2f, 10.2f, 1.4f, 7f, 14.4f, 3.4f, PAPER)
        for (s in intArrayOf(-1, 1)) for (i in 0..6) box(-17.5f + i * 5f, -14f + i * 5f, s * 10.2f - .3f, s * 10.2f + .3f, 8f, 10.6f, 0f, WINDOW)
    }
    val cabin: Mesh.() -> Unit = {
        pill(-12f, 12f, -11f, 11f, 5f, -15f, -9f, 1.6f, tone(1f)); pill(-11.4f, 11.4f, -10.4f, 10.4f, 5f, -9f, -2f, .4f, GLASS); pill(-12f, 12f, -11f, 11f, 5f, -2f, 1.4f, 1.6f, PAPER)
        beam(0f, 1f, 0f, 0f, 9f, 0f, 2.4f, INK); box(-6f, 6f, -1.8f, 1.8f, 8f, 11f, .6f, INK)
    }
    private fun Mesh.wheels(x: Float, z: Float, r: Float) { for (s in intArrayOf(-1, 1)) beam(x, r, s * (z - 1.6f), x, r, s * z, r * 1.75f, RUBBER) }
    val auto: Mesh.() -> Unit = {
        wheels(-6.2f, 6.2f, 2f); wheels(6.2f, 6.2f, 2f)
        pill(-10.6f, 10.6f, -5.6f, 5.6f, 3f, 1.6f, 5.8f, 1.5f, tone(1f))
        pill(-7.2f, 4.6f, -4.7f, 4.7f, 2.2f, 5.4f, 8.6f, 1.6f, GLASS, tone(1f)); pill(-5.6f, 2.6f, -3.6f, 3.6f, 1.6f, 8.2f, 9f, .3f, tone(1f))
        for (s in intArrayOf(-1, 1)) { ball(10.2f, 3.9f, s * 3.5f, 1f, lamp(0xFFF0C8), 1f, 6); ball(-10.3f, 3.9f, s * 3.5f, .8f, lamp(0xD9604C), 1f, 6) }
    }
    /** Taxi : grande berline au toit clair ou s'assoient trois voyageurs, lanterne allumee. */
    val taxi: Mesh.() -> Unit = {
        wheels(-10.5f, 8.6f, 2.7f); wheels(10.5f, 8.6f, 2.7f)
        pill(-17.6f, 17.6f, -8f, 8f, 4f, 2f, 7f, 1.8f, tone(1f)); pill(-14.4f, 12.4f, -7f, 7f, 3f, 6.6f, 10.4f, 1.6f, GLASS); pill(-14f, 11.6f, -6.8f, 6.8f, 3f, 10f, 11.4f, .6f, PAPER)
        box(12f, 15f, -4.2f, 4.2f, 7f, 10.2f, .6f, lamp(0xFFC94A))
        for (s in intArrayOf(-1, 1)) { ball(17.2f, 4.6f, s * 5.2f, 1.3f, lamp(0xFFF0C8), 1f, 6); ball(-17.3f, 4.6f, s * 5.2f, 1.1f, lamp(0xD9604C), 1f, 6) }
    }
    /** Monorail : la caisse chevauche sa poutre, deux jupes descendent de part et d'autre. */
    private fun Mesh.saddle() { for (s in intArrayOf(-1, 1)) box(-19f, 14f, s * 8.6f - 1.4f, s * 8.6f + 1.4f, -7f, 2f, .6f, tone(.82f)) }
    val mono: Mesh.() -> Unit = {
        val p = ArrayList<V2>(); p += V2(-20.5f, 10.6f); p += V2(-20.5f, -10.6f)
        for (i in 0..12) { val t = i / 12f * PI.toFloat() / 2; p += V2(10f + 17f * sin(t), -10.6f * max(0f, cos(t)).pow(.8f)) }; for (i in 11 downTo 0) { val t = i / 12f * PI.toFloat() / 2; p += V2(10f + 17f * sin(t), 10.6f * max(0f, cos(t)).pow(.8f)) }
        saddle(); extrude(p, 1f, 6.4f, .8f, tone(1f), tone(1f), true); extrude(p.map { it * .975f }, 6.4f, 11.4f, .3f, GLASS, GLASS, true); extrude(p.map { it * .985f }, 11.4f, 14.7f, 2.4f, PAPER, PAPER, true)
        for (s in intArrayOf(-1, 1)) { for (i in 0..3) box(-17f + i * 6.4f, -12.4f + i * 6.4f, s * 10.3f - .3f, s * 10.3f + .3f, 7f, 10.8f, 0f, WINDOW); ball(24.6f, 4.4f, s * 4.6f, 1.2f, WINDOW, 1f, 8) }
    }
    val monocoach: Mesh.() -> Unit = {
        saddle(); pill(-20.5f, 20.5f, -10.6f, 10.6f, 1f, 1f, 6.4f, .8f, tone(1f)); pill(-20.2f, 20.2f, -10.3f, 10.3f, 1f, 6.4f, 11.4f, .2f, GLASS); pill(-20.5f, 20.5f, -10.5f, 10.5f, 1f, 11.4f, 14.7f, 1.8f, PAPER)
        for (s in intArrayOf(-1, 1)) for (i in 0..5) box(-18.4f + i * 6.4f, -13.8f + i * 6.4f, s * 10.3f - .3f, s * 10.3f + .3f, 7f, 10.8f, 0f, WINDOW)
    }
    /** Dirigeable : enveloppe a fuseaux alternes, empennage en croix, nacelle vitree et ses deux moteurs. */
    val blimp: Mesh.() -> Unit = {
        val n = 24; var o = -1
        val st = (0..18).map { i -> val t = i / 18f; (-45f + 86f * t) to 17.5f * (if (t < .6f) sin(PI.toFloat() / 2 * (t / .6f)).pow(.8f) else sqrt(max(0f, 1f - ((t - .6f) / .4f).pow(2)))) }
        for ((x, r) in st) { val f = count; for (i in 0..n) { val a = 2 * PI.toFloat() * i / n; vertex(x, sin(a) * r, cos(a) * r, (x + 6f) * .012f, sin(a), cos(a), if (i % 6 < 3) tone(1f) else PAPER) }; if (o >= 0) for (i in 0 until n) quad(o + i, o + i + 1, f + i + 1, f + i); o = f }
        for (s in intArrayOf(-1, 1)) {
            extrude(listOf(V2(-24f, s * 8f), V2(-37f, s * 23f), V2(-46f, s * 23f), V2(-42f, s * 2f)), -.7f, .7f, .2f, tone(.8f))
            face(tone(.8f), -24f, s * 8f, .7f, -37f, s * 23f, .7f, -46f, s * 23f, .7f, -42f, s * 2f, .7f); face(tone(.8f), -42f, s * 2f, -.7f, -46f, s * 23f, -.7f, -37f, s * 23f, -.7f, -24f, s * 8f, -.7f)
            beam(-9f, -17f, s * 9f, -1f, -17f, s * 9f, 3.4f, STEEL); beam(-5f, -17f, s * 4f, -5f, -17f, s * 9f, 1.2f, STEEL)
        }
        pill(-24f, 28f, -13.6f, 13.6f, 6f, 13f, 17.6f, 1f, PAPER)
        pill(-13f, 15f, -5f, 5f, 4f, -24f, -15f, 1.4f, tone(1f)); pill(-12.8f, 14.8f, -5.2f, 5.2f, 4f, -20.6f, -17.6f, .1f, WINDOW)
    }
    /** Montgolfiere de ligne : la meme, avec une couronne claire ou se tiennent les voyageurs. */
    val aerostat: Mesh.() -> Unit = { balloon(); disc(V2(0f, 0f), 18.5f, 74f, 6f, PAPER, tone(1f), n = 28) }
    /** Aire d'envol : un cercle clair cerne de la couleur de la ligne. */
    val pad: Mesh.() -> Unit = { disc(V2(0f, 0f), 17f, 1.2f, 2f, tone(1f), n = 30); disc(V2(0f, 0f), 13.4f, 1.6f, 1f, PAPER, n = 30); disc(V2(0f, 0f), 6f, 2f, 1f, tone(1f), n = 20) }
    /** Manche a air, tendue vers x : elle dit le vent du jour. */
    val sock: Mesh.() -> Unit = {
        lathe(0f, 0f, listOf(2.6f to 0f, .9f to 1.4f, .8f to 40f, 0f to 40.6f), 10) { STEEL }
        for (i in 0..3) { val a = i * 5.6f; beam(a, 37.6f - i * .7f, 0f, a + 5.7f, 36.9f - i * .7f, 0f, 6f - i * .9f, if (i % 2 == 0) tone(1f) else PAPER) }
    }
    /** Cerf-volant : losange bombe de deux toiles, ses baguettes, une queue a noeuds. */
    val kite: Mesh.() -> Unit = {
        extrude(listOf(V2(17f, 0f), V2(3f, 16f), V2(-19f, 0f), V2(3f, -16f)).reversed(), 0f, 1.3f, .3f, tone(1f)); extrude(listOf(V2(13f, 0f), V2(3f, 12f), V2(-5f, 6.6f), V2(-5f, -6.6f), V2(3f, -12f)).reversed(), 1.2f, 2f, .1f, PAPER)
        beam(-18f, -.8f, 0f, 16f, -.8f, 0f, 1f, WOOD); beam(3f, -.8f, -15f, 3f, -.8f, 15f, 1f, WOOD); beam(3f, -1f, 0f, 0f, -9f, 0f, .6f, INK)
        for (i in 0..5) { val x = -19f - i * 5f; val z = 2.6f * sin(i * 1.2f); val e = 2.6f * sin((i + 1) * 1.2f); beam(x, .4f - i * .8f, z, x - 5f, -.4f - i * .8f, e, .7f, INK); beam(x - 4f, -.2f - i * .8f, e - 3f, x - 4f, -.2f - i * .8f, e + 3f, 1.6f, if (i % 2 == 0) tone(1f) else PAPER) }
    }
    /** Tuk-tuk : une roue devant, deux derriere, l'auvent sur quatre montants. */
    val tuk: Mesh.() -> Unit = {
        wheels(-8.6f, 7.6f, 2.6f); beam(11.6f, 2.4f, -1f, 11.6f, 2.4f, 1f, 4.4f, RUBBER)
        extrude(listOf(V2(-14.6f, -7.6f), V2(5f, -7.6f), V2(14.8f, -3f), V2(14.8f, 3f), V2(5f, 7.6f), V2(-14.6f, 7.6f)), 2f, 6.4f, .7f, tone(1f)); box(-12f, -3f, -6f, 6f, 6f, 8.4f, .8f, own(0x8A5A3C)); box(5.4f, 7f, -5.4f, 5.4f, 6f, 12.6f, .2f, GLASS)
        for (s in intArrayOf(-1, 1)) for (x in floatArrayOf(-13f, 6f)) beam(x, 6f, s * 6.4f, x, 14f, s * 6.4f, .9f, STEEL)
        pill(-15f, 8.6f, -8.2f, 8.2f, 2f, 13.6f, 15.4f, .6f, PAPER, PAPER); for (i in 0..5) for (s in intArrayOf(-1, 1)) box(-14f + i * 4f, -12f + i * 4f, s * 8.1f - .3f, s * 8.1f + .3f, 12.2f, 14f, 0f, tone(1f))
        ball(14.6f, 5.6f, 0f, 1.4f, lamp(0xFFF0C8), 1f, 8); for (s in intArrayOf(-1, 1)) ball(-14.6f, 4.6f, s * 5f, 1f, lamp(0xD9604C), 1f, 6)
    }
    /** Mat d'amarrage : quatre jambes, une plate-forme, un feu. */
    val mast: Mesh.() -> Unit = {
        disc(V2(0f, 0f), 13f, 1.6f, 3f, STONE, n = 24)
        for (a in 0..3) { val q = V2(8f, 0f).rot(.785f + a * 1.5708f); val z = V2(8f, 0f).rot(.785f + (a + 1) * 1.5708f); beam(q.x, 1f, q.y, q.x * .2f, 14f, q.y * .2f, 1.5f, STEEL)
            for (i in 0..1) { val k = 1f - i * .4f; val h = 1f + i * 6.5f; beam(q.x * k, h, q.y * k, z.x * (k - .4f), h + 6.5f, z.y * (k - .4f), .8f, STEEL) } }
        disc(V2(0f, 0f), 6f, 15f, 1.6f, tone(1f), n = 18); ball(0f, 16f, 0f, 1.7f, lamp(0xFFDC82), 1f, 8)
    }
    val ferry: Mesh.() -> Unit = {
        val o = ArrayList<V2>(); o += V2(-32f, 11f); o += V2(-32f, -11f); for (i in 0..10) { val t = i / 10f * PI.toFloat() / 2; o += V2(12f + 27f * sin(t), -14f * max(0f, cos(t)).pow(.8f)) }; for (i in 9 downTo 0) { val t = i / 10f * PI.toFloat() / 2; o += V2(12f + 27f * sin(t), 14f * max(0f, cos(t)).pow(.8f)) }
        extrude(o, -6f, 6f, 1f, tone(1f), own(0xB9A98C), true); pill(19f, 27f, -7f, 7f, 2f, 6f, 15f, 1f, PAPER); box(26.4f, 27.4f, -5f, 5f, 10f, 13f, 0f, WINDOW)
        lathe(22f, 0f, listOf(2.2f to 15f, 2f to 20f, 0f to 20f), 10) { if (it == 0) own(0xE2AB3C) else INK }
    }
    val plane: Mesh.() -> Unit = {
        fun ring(x: Float, r: Float, y: Float) = Triple(x, r, y)
        val st = listOf(ring(-30f, .4f, 7.5f), ring(-24f, 2.6f, 6.6f), ring(-12f, 4.8f, 6f), ring(12f, 5f, 6f), ring(20f, 4.2f, 5.6f), ring(26f, 2.2f, 5.1f), ring(28f, .2f, 4.9f)); var o = -1
        for ((x, r, y) in st) { val f = count; for (i in 0..14) { val a = 2 * PI.toFloat() * i / 14; vertex(x, y + sin(a) * r, cos(a) * r, 0f, sin(a), cos(a), if (sin(a) > -.35f) PAPER else tone(1f)) }; if (o >= 0) for (i in 0 until 14) quad(o + i, o + i + 1, f + i + 1, f + i); o = f }
        for (s in intArrayOf(-1, 1)) { extrude(listOf(V2(8f, s * 3f), V2(-2f, s * 34f), V2(-8f, s * 34f), V2(-7f, s * 3f)), 4.4f, 5.6f, .4f, tone(1f)); extrude(listOf(V2(-21f, s * 1f), V2(-27f, s * 12f), V2(-31f, s * 12f), V2(-29f, s * 1f)), 7f, 8f, .3f, tone(1f))
            lathe(0f, 0f, listOf(0f to 0f), 3) { INK }; beam(6f, 3.2f, s * 13f, -3f, 3.2f, s * 13f, 4f, STEEL) }
        face(tone(1f), -20f, 9f, .7f, -27f, 20f, .7f, -31f, 20f, .7f, -29f, 7f, .7f); face(tone(1f), -29f, 7f, -.7f, -31f, 20f, -.7f, -27f, 20f, -.7f, -20f, 9f, -.7f)
        box(21f, 23.6f, -2.8f, 2.8f, 7f, 8.8f, .4f, GLASS)
    }

    // ================================================================ ville
    fun house(v: Int): Mesh.() -> Unit = {
        val y = 10f + v * 2f
        pill(-14f, 14f, -17f, 17f, 2f, -6f, 1f, .4f, own(0xB9BE93)); box(-10f, 10f, -13f, 13f, 0f, y, .3f, PAPER)
        val e = 12f; val w = 15f; val t = y + 10f; val g = 5f
        slope(tone(1f), e, y, -w, e, y, w, 0f, t, g, 0f, t, -g); slope(tone(1f), -e, y, w, -e, y, -w, 0f, t, -g, 0f, t, g)
        slope(tone(1f), e, y, w, -e, y, w, 0f, t, g); slope(tone(1f), -e, y, -w, e, y, -w, 0f, t, -g)
        face(tone(.6f), -e, y, -w, -e, y, w, e, y, w, e, y, -w)
        box(-6f, -2.6f, 4f, 7.4f, y + 2f, t + 3f, .3f, own(0xA8705A)); box(9.6f, 10.5f, -2.4f, 2.4f, 0f, 6.6f, .1f, own(0x6A4A3A))
        for (z in listOf(-8.4f, 8.4f)) box(9.7f, 10.4f, z - 2f, z + 2f, 4f, 8f, 0f, WINDOW); for (s in intArrayOf(-1, 1)) for (x in listOf(-5f, 4f)) box(x - 1.8f, x + 1.8f, s * 13f - .35f, s * 13f + .35f, 4f, 8f, 0f, WINDOW)
    }
    /** Trois batiments, un meme toit plat ou attendent les demandes. */
    fun shop(v: Int): Mesh.() -> Unit = {
        pill(-36f, 36f, -36f, 36f, 6f, -9f, 1.4f, .5f, STONE); val wall = if (v == 2) own(0xD9C3A5) else PAPER
        pill(-29f, 29f, -29f, 29f, 4f, 1f, 22f, .8f, wall)
        if (v == 1) { pill(-29.6f, 29.6f, -29.6f, 29.6f, 4f, 1.4f, 9f, .2f, GLASS); for (i in -3..3) for (s in intArrayOf(-1, 1)) { box(i * 8f - .6f, i * 8f + .6f, s * 29.8f - .5f, s * 29.8f + .5f, 1.4f, 9f, 0f, wall); box(s * 29.8f - .5f, s * 29.8f + .5f, i * 8f - .6f, i * 8f + .6f, 1.4f, 9f, 0f, wall) }; pill(-33f, 33f, -33f, 33f, 5f, 9f, 10.6f, .5f, tone(1f)) }
        for (r in (if (v == 1) 1 else 0)..1) for (i in 0..5) for (s in intArrayOf(-1, 1)) { val p = -22f + i * 8.8f; val y = 5f + r * 8f; box(p - 2.6f, p + 2.6f, s * 29f - .4f, s * 29f + .4f, y, y + 5f, 0f, WINDOW); box(s * 29f - .4f, s * 29f + .4f, p - 2.6f, p + 2.6f, y, y + 5f, 0f, WINDOW) }
        pill(-31f, 31f, -31f, 31f, 5f, 22f, 28f, 1.6f, tone(1f)); pill(-26f, 26f, -26f, 26f, 3f, 27.6f, 28.4f, .2f, tone(.84f))
        if (v == 2) for (q in 0..1) { val x = -25f + q * 9f; lathe(x, -26f, listOf(3.4f to 26f, 2.5f to 50f), 14) { own(0xB5705A) }; lathe(x, -26f, listOf(3f to 47f, 3f to 50f, 0f to 50f), 14) { PAPER } }
        if (v == 1) { lathe(25f, -25f, listOf(8f to 1f, 8f to 40f), 20) { GLASS }; for (y in 0..5) lathe(25f, -25f, listOf(8.6f to 5f + y * 7f, 8.6f to 6.6f + y * 7f), 20) { PAPER }; lathe(25f, -25f, listOf(8.8f to 40f, 7f to 43f, 0f to 44f), 20) { tone(1f) } }
    }
    /** Bouffee d'une cheminee. */
    val puff: Mesh.() -> Unit = { ball(0f, 0f, 0f, 1f, tone(1f), 1f, 8) }
    val pin: Mesh.() -> Unit = { lathe(0f, 0f, listOf(.7f to 0f, .7f to 5f), 8) { STEEL }; ball(0f, 8.6f, 0f, 4.6f, tone(1f), 1f, 14) }
    val signal: Mesh.() -> Unit = { lathe(0f, 0f, listOf(2f to 0f, 1f to 1.6f, .9f to 20f), 10) { INK }; pill(-3f, 3f, -3f, 3f, 1.6f, 19f, 29f, 1f, INK) }
    val bulb: Mesh.() -> Unit = { ball(0f, 30f, 0f, 3.6f, (tone(1f) and 0xFFFFFF) or (0x80 shl 24), 1f, 10) }
    val rim: Mesh.() -> Unit = { disc(V2(0f, 0f), 30f, 1.52f, 4f, tone(1f), tone(.86f), 48) }
    val ring: Mesh.() -> Unit = { disc(V2(0f, 0f), 27.5f, 1.94f, 1f, tone(1f), n = 48) }
    val island: Mesh.() -> Unit = { disc(V2(0f, 0f), 11.5f, 4f, 3f, STONE, n = 28); disc(V2(0f, 0f), 9.4f, 5f, 3f, own(0x6F9A6A), n = 28); stamp(Mesh().apply(tree), 0f, 4.5f, 0f, .8f, 0f) }
    /** Ilot d'un bassin : un jardin rond et son arbre. */
    val islet: Mesh.() -> Unit = { disc(V2(0f, 0f), 11.5f, 2f, 9f, STONE, n = 28); disc(V2(0f, 0f), 9.6f, 3f, 3f, own(0x6F9A6A), n = 28); stamp(Mesh().apply(tree), 0f, 2.5f, 0f, .8f, 0f) }
    /** Portail : arc de pierre, mur de soutenement en gradins, et la voute sombre derriere. x : vers la sortie. */
    val portal: Mesh.() -> Unit = {
        for (s in intArrayOf(-1, 1)) { box(-6f, 5f, s * 18f - 3.6f, s * 18f + 3.6f, -4f, 21f, .8f, STONE); for (i in 0..2) { val z = s * (25.4f + i * 7.4f); box(-6f, 3f, z - 4f, z + 4f, -4f, 29f - i * 3.4f, .8f, STONE) } }
        box(-6f, 4f, -22f, 22f, 20.5f, 29f, 1f, STONE); box(-7f, 6f, -24f, 24f, 29f, 32f, 1f, PAPER)
        for (i in 0..8) { val a = PI.toFloat() * (i + .5f) / 9; val y = 9f + 11.6f * sin(a); val z = 14.6f * cos(a); box(3.6f, 6f, z - 1.9f, z + 1.9f, y - 1.6f, y + 1.8f, .4f, if (i == 4) PAPER else own(0xB7AFA2)) }
        // Interieur : deux parois et un fond, presque noirs.
        val dark = own(0x1C1B20); face(dark, -5f, 0f, -14.6f, 4f, 0f, -14.6f, 4f, 21f, -14.6f, -5f, 21f, -14.6f); face(dark, 4f, 0f, 14.6f, -5f, 0f, 14.6f, -5f, 21f, 14.6f, 4f, 21f, 14.6f); box(-6f, -4.6f, -15f, 15f, 0f, 21f, 0f, own(0x0E0E11))
    }
    // ---------------------------------------------------------------- bateaux de passage
    private fun Mesh.hull(l: Float, b: Float, y0: Float, y1: Float, col: Int, top: Int, sharp: Float = .55f) {
        val n = l * sharp; val o = ArrayList<V2>(); o += V2(-l, b * .8f); o += V2(-l, -b * .8f)
        for (i in 0..8) { val t = i / 8f * PI.toFloat() / 2; o += V2(l - n + n * sin(t), -b * max(0f, cos(t)).pow(.8f)) }; for (i in 7 downTo 0) { val t = i / 8f * PI.toFloat() / 2; o += V2(l - n + n * sin(t), b * max(0f, cos(t)).pow(.8f)) }
        extrude(o, y0, y1, .6f, col, top, true)
    }
    val barge: Mesh.() -> Unit = { hull(27f, 6.6f, -5f, 3f, own(0x3D4A57), own(0xB9A98C), .3f); box(-12f, 17f, -4.6f, 4.6f, 2.6f, 5.4f, .8f, own(0xA9583F)); box(-23f, -15f, -4f, 4f, 2.6f, 8.4f, .7f, PAPER); box(-15.4f, -14.8f, -3f, 3f, 5f, 7.4f, 0f, WINDOW) }
    val launch: Mesh.() -> Unit = { hull(13f, 4.6f, -5f, 2.4f, PAPER, own(0xC79A62)); box(-6f, 1.6f, -2.8f, 2.8f, 2f, 6.4f, .8f, PAPER); box(1.4f, 2.2f, -2.2f, 2.2f, 3.6f, 5.6f, 0f, WINDOW) }
    val sail: Mesh.() -> Unit = { hull(12f, 4f, -5f, 1.8f, PAPER, own(0xC79A62)); beam(1f, 1f, 0f, 1f, 29f, 0f, .7f, WOOD)
        for (s in intArrayOf(-1, 1)) { val z = s * .12f; val p = floatArrayOf(.2f, 5f, z, -9.5f, 5.6f, z, .4f, 28f, z); val q = floatArrayOf(2f, 4f, z, 11f, 3.4f, z, 1.6f, 25f, z); for (u in listOf(p, q)) if (s > 0) face(PAPER, *u) else face(PAPER, u[6], u[7], u[8], u[3], u[4], u[5], u[0], u[1], u[2]) } }
    val tree: Mesh.() -> Unit = { lathe(0f, 0f, listOf(1.7f to -4f, 1.1f to 7f), 7) { WOOD }; ball(0f, 11.5f, 0f, 6.6f, tone(1f), 1.05f, 8); ball(3.4f, 9.4f, 2.6f, 4.4f, tone(.9f), 1f, 7); ball(-3.4f, 10f, -1.8f, 4.6f, tone(.94f), 1f, 7) }
    val pine: Mesh.() -> Unit = { lathe(0f, 0f, listOf(1.5f to -4f, 1f to 5f), 6) { WOOD }; for (i in 0..2) lathe(0f, 0f, listOf(6.4f - i * 1.5f to 4f + i * 4.6f, 0f to 12f + i * 4.6f), 8) { tone(.78f + .1f * i) } }
    // ---------------------------------------------------------------- la ville autour du reseau
    internal fun Mesh.pane(x: Float, z: Float, y: Float, h: Float, nx: Int, nz: Int, a: Float = 1.1f) { if (nz != 0) face(WINDOW, x - a * nz, y, z, x + a * nz, y, z, x + a * nz, y + h, z, x - a * nz, y + h, z) else face(WINDOW, x, y, z + a * nx, x, y, z - a * nx, x, y + h, z - a * nx, x, y + h, z + a * nx) }
    /** Corps d'immeuble : murs perces de fenetres, certaines eteintes. */
    internal fun Mesh.walls(cx: Float, cz: Float, w: Float, d: Float, y0: Float, y1: Float, col: Int, row: Float = 5.4f, step: Float = 4.4f, high: Float = 2.6f) {
        box(cx - w, cx + w, cz - d, cz + d, if (y0 == 0f) -6f else y0, y1, .5f, col); var y = y0 + 2f; var r = 0
        while (y + high < y1 - .8f) {
            var x = -w + 2.8f; while (x < w - 2f) { if ((x * 7 + r * 13 + y1).toInt() % 3 != 0) for (s in intArrayOf(-1, 1)) pane(cx + x, cz + s * (d + .2f), y, high, 0, s); x += step }
            var z = -d + 2.8f; while (z < d - 2f) { if ((z * 5 + r * 11 + w).toInt() % 3 != 0) for (s in intArrayOf(-1, 1)) pane(cx + s * (w + .2f), cz + z, y, high, s, 0); z += step }
            y += row; r++ }
    }
    internal fun Mesh.gable(cx: Float, cz: Float, w: Float, d: Float, h: Float, tile: Int, wall: Int, rise: Float = .72f) {
        box(cx - w, cx + w, cz - d, cz + d, -6f, h, 0f, wall); val e = 1.4f; val y = h - .6f; val p = h + d * rise
        slope(tile, cx - w - e, y, cz - d - e, cx - w - e, p, cz, cx + w + e, p, cz, cx + w + e, y, cz - d - e); slope(tile, cx - w - e, y, cz + d + e, cx + w + e, y, cz + d + e, cx + w + e, p, cz, cx - w - e, p, cz)
        for (s in intArrayOf(-1, 1)) face(wall, cx + s * w, h, cz + d * s, cx + s * w, h, cz - d * s, cx + s * w, p - 1f, cz)
        for (s in intArrayOf(-1, 1)) { var x = -w + 3f; while (x < w - 2.4f) { var q = 3f; while (q < h - 3.6f) { pane(cx + x, cz + s * (d + .2f), q, 3f, 0, s); q += 6.4f }; x += 5f } }
    }
    /** Toit a quatre pans, faitage dans la longueur. */
    internal fun Mesh.hip(cx: Float, cz: Float, w: Float, d: Float, y: Float, h: Float, col: Int, e: Float = 1.6f) {
        val x = w + e; val z = d + e; val u = max(0f, w - d); val v = max(0f, d - w)
        for (s in intArrayOf(-1, 1)) {
            slope(col, cx - x, y, cz + s * z, cx + x, y, cz + s * z, cx + u, y + h, cz + s * v, cx - u, y + h, cz + s * v)
            slope(col, cx + s * x, y, cz - z, cx + s * x, y, cz + z, cx + s * u, y + h, cz + v, cx + s * u, y + h, cz - v)
        }
    }
    class Built(val r: Float, val make: Mesh.() -> Unit)
    private val CREAM = own(0xEFE7D6); private val OCHRE = own(0xE0C08E); private val ROSE = own(0xD8A692); private val BRICK = own(0xB4705A); private val SLATE = own(0xB7C2CA); private val SAGE = own(0xB9C4A6)
    private val BRASS = own(0xD9A94A)
    /** Une quarantaine de batiments differents ; les pays (Clime) y puisent par leur rang. dim : assombrit les toits la nuit, pour que le reseau reste devant. */
    fun city(dim: (Int) -> Int): List<Built> {
        val tile = own(dim(0xB9694B)); val clay = own(dim(0xC67B57)); val slate = own(dim(0x737A84)); val rust = own(dim(0xA95C46)); val green = own(dim(0x7F9F68)); val zinc = own(dim(0xA9B0B5)); val flat = own(dim(0xD9D2C4))
        fun house(w: Float, d: Float, h: Float, t: Int, c: Int) = Built(hypot(w, d)) { gable(0f, 0f, w, d, h, t, c); box(w * .4f, w * .4f + 2.6f, -d * .5f - 1.3f, -d * .5f + 1.3f, h, h + d * .72f + 2f, 0f, BRICK) }
        fun slab(w: Float, d: Float, h: Float, c: Int) = Built(hypot(w, d)) { walls(0f, 0f, w, d, 0f, h, c); box(-w + 1f, w - 1f, -d + 1f, d - 1f, h - .4f, h + .2f, 0f, flat); box(-w * .3f, w * .2f, -d * .3f, d * .3f, h, h + 2.6f, .3f, CREAM) }
        return listOf(
            house(13f, 8.5f, 13f, tile, CREAM), house(11f, 9f, 17f, clay, OCHRE), house(17f, 8f, 11f, slate, CREAM), house(10f, 8f, 13f, rust, ROSE), house(14f, 9f, 16f, tile, SAGE), house(12f, 8f, 10f, clay, CREAM),
            slab(15f, 11f, 22f, CREAM), slab(11f, 11f, 34f, SLATE), slab(11f, 15f, 27f, OCHRE), slab(17f, 8f, 19f, ROSE), slab(12f, 9f, 25f, BRICK),
            // Tour a gradins, avec sa fleche.
            Built(15f) { walls(0f, 0f, 11.5f, 11.5f, 0f, 24f, CREAM); walls(0f, 0f, 8.4f, 8.4f, 24f, 38f, CREAM); walls(0f, 0f, 5.4f, 5.4f, 38f, 48f, CREAM); lathe(0f, 0f, listOf(4f to 48f, 1f to 55f, .4f to 64f, 0f to 64f), 8) { zinc } },
            // Tour ronde de verre.
            Built(13f) { lathe(0f, 0f, listOf(11f to -6f, 11f to 38f), 24) { GLASS }; for (y in 0..7) lathe(0f, 0f, listOf(11.7f to 1f + y * 5f, 11.7f to 2.8f + y * 5f, 11f to 2.8f + y * 5f), 24) { CREAM }; lathe(0f, 0f, listOf(11.8f to 37f, 11.8f to 39f, 0f to 39.6f), 24) { flat }; lathe(3f, 2f, listOf(3f to 39f, 3f to 42f, 0f to 42f), 12) { CREAM } },
            // Tour de bureaux, vitree d'un bloc.
            Built(14f) { box(-9f, 9f, -9f, 9f, -6f, 44f, .6f, SLATE); for (y in 0..7) for (s in intArrayOf(-1, 1)) { val q = 2f + y * 5.2f; for (i in -2..2) { pane(i * 3.4f, s * 9.2f, q, 3.8f, 0, s, 1.45f); pane(s * 9.2f, i * 3.4f, q, 3.8f, s, 0, 1.45f) } }; box(-5f, 5f, -5f, 5f, 44f, 47f, .4f, flat) },
            // Immeuble en L et sa cour plantee.
            Built(20f) { walls(-9f, 0f, 6f, 15f, 0f, 20f, CREAM); walls(6f, -9f, 9f, 6f, 0f, 20f, CREAM); box(-14.4f, -3.6f, -14.4f, 14.4f, 19.8f, 20.4f, 0f, green); box(-3.6f, 14.4f, -14.4f, -3.6f, 19.8f, 20.4f, 0f, green); for (p in listOf(V2(4f, 4f), V2(10f, 9f))) ball(p.x, 4f, p.y, 4.4f, green, 1.1f, 8) },
            // Eglise.
            Built(20f) { gable(4f, 0f, 14f, 7.4f, 13f, slate, CREAM, 1.05f); walls(-13f, 0f, 5f, 5f, 0f, 28f, CREAM, 9f, 5f, 4.6f); lathe(-13f, 0f, listOf(7f to 28f, 0f to 46f), 4) { slate }; beam(-13f, 45f, 0f, -13f, 51f, 0f, .7f, INK); beam(-13f, 48.6f, -1.8f, -13f, 48.6f, 1.8f, .7f, INK) },
            // Atelier a sheds.
            Built(21f) { box(-17f, 17f, -11f, 11f, -6f, 9f, 0f, BRICK); for (i in 0..3) { val x = -17f + i * 8.5f; slope(zinc, x, 15f, -11f, x + 8.5f, 9f, -11f, x + 8.5f, 9f, 11f, x, 15f, 11f); face(WINDOW, x, 9f, 11f, x, 15f, 11f, x, 15f, -11f, x, 9f, -11f); for (s in intArrayOf(-1, 1)) face(BRICK, *(if (s > 0) floatArrayOf(x, 9f, 11f, x + 8.5f, 9f, 11f, x, 15f, 11f) else floatArrayOf(x, 15f, -11f, x + 8.5f, 9f, -11f, x, 9f, -11f))) }; lathe(13f, -7f, listOf(2.2f to 8f, 1.7f to 30f, 0f to 30f), 12) { BRICK } },
            // Halle a coupole.
            Built(17f) { box(-13f, 13f, -13f, 13f, -6f, 9f, .4f, CREAM); for (i in -2..2) for (s in intArrayOf(-1, 1)) { pane(i * 4.8f, s * 13.2f, 1.4f, 5.4f, 0, s, 1.5f); pane(s * 13.2f, i * 4.8f, 1.4f, 5.4f, s, 0, 1.5f) }; lathe(0f, 0f, listOf(10.4f to 9f, 10.4f to 12f), 22) { CREAM }; lathe(0f, 0f, (0..6).map { val a = it / 6f * PI.toFloat() / 2; 10f * cos(a) to 12f + 9f * sin(a) }, 22) { own(dim(0x7FA79B)) }; lathe(0f, 0f, listOf(1.6f to 20.6f, 1.6f to 24f, 0f to 26f), 10) { CREAM } },
            // Rangee de maisons de ville, chacune sa couleur.
            Built(19f) { for ((i, c) in listOf(ROSE, CREAM, OCHRE, SLATE).withIndex()) { val x = -13.5f + i * 9f; val h = 14f + (i * 5 % 3) * 2.4f; walls(x, 0f, 4.4f, 7f, 0f, h, c, 5f, 3.4f); slope(if (i % 2 == 0) tile else slate, x - 4.4f, h, -7.6f, x - 4.4f, h + 5f, 0f, x + 4.4f, h + 5f, 0f, x + 4.4f, h, -7.6f); slope(if (i % 2 == 0) tile else slate, x - 4.4f, h, 7.6f, x + 4.4f, h, 7.6f, x + 4.4f, h + 5f, 0f, x - 4.4f, h + 5f, 0f); for (s in intArrayOf(-1, 1)) face(c, *(if (s > 0) floatArrayOf(x + 4.4f, h, 7f, x + 4.4f, h, -7f, x + 4.4f, h + 5f, 0f) else floatArrayOf(x - 4.4f, h, -7f, x - 4.4f, h, 7f, x - 4.4f, h + 5f, 0f))) } },
            // Chateau d'eau.
            Built(9f) { lathe(0f, 0f, listOf(3.4f to -6f, 2.4f to 20f, 8.4f to 27f, 8.4f to 34f, 0f to 37f), 18) { if (it < 2) CREAM else if (it == 2) own(dim(0xC4705A)) else zinc } },
            // Corps de ferme : longere et grange.
            Built(23f) { gable(-6f, 5f, 15f, 7f, 10f, tile, CREAM); gable(9f, -7f, 11f, 7.6f, 12f, rust, own(0xA8785A), .62f); box(4f, 14f, .7f, 1.1f, 0f, 8f, 0f, WOOD) },
            // Silos.
            Built(13f) { for ((x, z) in listOf(-6f to 0f, 6f to -2f)) { lathe(x, z, listOf(5.4f to -6f, 5.4f to 22f, 0f to 27f), 14) { if (it == 0) CREAM else zinc }; lathe(x, z, listOf(5.7f to 9f, 5.7f to 10.4f), 14) { zinc } }; beam(-6f, 27f, 0f, 6f, 27f, -2f, 1.3f, STEEL); box(-2.4f, 2.4f, 4f, 9f, -6f, 7f, 0f, BRICK) },
            // Serres.
            Built(21f) { val v = lamp(0xC6DCD2); for (s in -1..1) { val z = s * 9.4f; box(-17f, 17f, z - 4.2f, z + 4.2f, -6f, 5f, 0f, v); slope(v, -17f, 5f, z - 4.2f, -17f, 8.4f, z, 17f, 8.4f, z, 17f, 5f, z - 4.2f); slope(v, -17f, 5f, z + 4.2f, 17f, 5f, z + 4.2f, 17f, 8.4f, z, -17f, 8.4f, z); for (x in -2..2) beam(x * 8.4f, 5f, z - 4.3f, x * 8.4f, 8.6f, z, .6f, PAPER) } },
            // Entrepot : toit plat, lanterneaux, quais.
            Built(25f) { box(-21f, 21f, -12f, 12f, -6f, 11f, .5f, SLATE, flat); box(-21.3f, 21.3f, -12.3f, 12.3f, 8f, 9.6f, 0f, own(0x5F86A0)); for (x in -2..2) { box(x * 8f - 2.4f, x * 8f + 2.4f, -8f, 8f, 11f, 12f, 0f, WINDOW); box(x * 8f - 2.6f, x * 8f + 2.6f, 12f, 12.8f, -2f, 6f, 0f, own(0x70777E)) } },
            // Usine a cheminees.
            Built(22f) { walls(-3f, 0f, 15f, 10f, 0f, 14f, BRICK, 6.4f, 5f, 3.6f); box(-17f, 11f, -9f, 9f, 13.6f, 14.4f, 0f, flat); for (z in intArrayOf(-6, 5)) { lathe(16f, z.toFloat(), listOf(3f to -6f, 2.2f to 34f), 12) { BRICK }; for (y in listOf(25f, 30f)) lathe(16f, z.toFloat(), listOf(2.7f to y, 2.6f to y + 2.6f), 12) { PAPER } } },
            // Cuves.
            Built(20f) { for ((x, z) in listOf(-8f to -7f, 8.5f to -6f, 0f to 8.4f)) { lathe(x, z, listOf(7.2f to -6f, 7.2f to 11f, 0f to 13.4f), 18) { if (it == 0) PAPER else zinc }; lathe(x, z, listOf(7.4f to 3f, 7.4f to 4.6f), 18) { own(0xC4705A) } }; beam(-8f, 13f, -7f, 8.5f, 13f, -6f, 1f, STEEL) },
            // Mairie et son horloge.
            Built(19f) { walls(0f, 0f, 16f, 8f, 0f, 15f, CREAM, 6f, 4.6f, 3.4f); hip(0f, 0f, 16f, 8f, 15f, 6f, slate); walls(0f, 0f, 4.4f, 8.8f, 0f, 24f, CREAM, 6f, 4.6f, 3.4f); hip(0f, 0f, 4.4f, 4.4f, 24f, 8f, slate); box(-4.4f, 4.4f, -4.4f, 4.4f, 20f, 24f, 0f, CREAM); for (s in intArrayOf(-1, 1)) box(-2.2f, 2.2f, s * 8.8f - .2f, s * 8.8f + .2f, 17f, 21.4f, 0f, WINDOW) },
            // Immeuble de pierre, comble a brisis.
            Built(19f) { walls(0f, 0f, 15f, 11f, 0f, 21f, CREAM, 5f, 4f, 3f); box(-15.6f, 15.6f, -11.6f, 11.6f, 20.4f, 21.6f, 0f, STONE); box(-14f, 14f, -10f, 10f, 21f, 27f, 3.6f, slate, zinc); for (x in -2..2) for (s in intArrayOf(-1, 1)) box(x * 5.4f - 1.2f, x * 5.4f + 1.2f, s * 9.6f - .9f, s * 9.6f + .9f, 21.6f, 25f, 0f, WINDOW); for (x in intArrayOf(-9, 8)) box(x - 1.6f, x + 1.6f, -2f, 2f, 26f, 30f, 0f, BRICK) },
            // Tour moderne en trois corps.
            Built(15f) { walls(-3f, -2f, 7f, 8f, 0f, 46f, SLATE, 4.6f, 3.6f, 3f); walls(5f, 2f, 5f, 7f, 0f, 34f, PAPER, 4.6f, 3.6f, 3f); walls(-2f, 7f, 5f, 4f, 0f, 22f, SLATE, 4.6f, 3.6f, 3f); beam(-3f, 46f, -2f, -3f, 57f, -2f, .8f, STEEL) },
            // Residence a balcons.
            Built(16f) { walls(0f, 0f, 10f, 9f, 0f, 36f, PAPER, 5f, 4.2f, 3f); for (y in 1..6) for (s in intArrayOf(-1, 1)) box(-10.6f, 10.6f, s * 10.4f - 1.4f, s * 10.4f + 1.4f, y * 5f - .2f, y * 5f + 1.2f, 0f, ROSE); box(-4f, 4f, -4f, 4f, 36f, 39f, 0f, flat) },
            // Maison rouge du Nord.
            Built(15f) { gable(0f, 0f, 12f, 8f, 11f, slate, own(0xA2503F), .9f); for (s in intArrayOf(-1, 1)) for (q in intArrayOf(-1, 1)) box(s * 12f - .5f, s * 12f + .5f, q * 8f - .5f, q * 8f + .5f, -6f, 11f, 0f, PAPER); box(3f, 5.6f, -1.3f, 1.3f, 12f, 21f, 0f, BRICK) },
            // Ecole : deux ailes et un preau.
            Built(22f) { walls(-8f, 0f, 6f, 15f, 0f, 13f, OCHRE, 5.6f, 4.4f, 3.4f); hip(-8f, 0f, 6f, 15f, 13f, 5f, tile); walls(7f, -9f, 9f, 6f, 0f, 13f, OCHRE, 5.6f, 4.4f, 3.4f); hip(7f, -9f, 9f, 6f, 13f, 5f, tile) },
            // Maison de terre, terrasse et coupole.
            Built(16f) { val c = own(0xE3CBA0); walls(-3f, 0f, 9f, 9f, 0f, 14f, c, 7f, 6f, 3f); walls(8f, 3f, 5f, 6f, 0f, 9f, own(0xD6B98A), 7f, 5f, 3f); for (s in intArrayOf(-1, 1)) { box(-12f, 6f, s * 8.5f - .5f, s * 8.5f + .5f, 14f, 16f, 0f, c); box(-3f + s * 8.5f - .5f, -3f + s * 8.5f + .5f, -9f, 9f, 14f, 16f, 0f, c) }; ball(-5f, 13.6f, -2f, 4.6f, PAPER, 1f, 12) },
            // Mosquee : coupole et minaret.
            Built(19f) { val c = own(0xEAD9B6); walls(0f, 0f, 12f, 12f, 0f, 13f, c, 8f, 6f, 5f); lathe(0f, 0f, listOf(9f to 13f, 9f to 16f), 20) { c }; lathe(0f, 0f, (0..6).map { val a = it / 6f * PI.toFloat() / 2; 9f * cos(a) to 16f + 9.6f * sin(a) }, 20) { own(dim(0x7FA79B)) }; beam(0f, 25f, 0f, 0f, 29f, 0f, .7f, BRASS); lathe(13f, 13f, listOf(2.4f to -6f, 2f to 30f, 3.2f to 31f, 3.2f to 32.4f, 1.6f to 32.4f, 1.6f to 38f, 0f to 43f), 12) { if (it == 5) own(dim(0x7FA79B)) else c } },
            // Pagode.
            Built(16f) { for (i in 0..3) { val w = 9.6f - i * 1.7f; val y = i * 9f; walls(0f, 0f, w, w, y, y + 8f, own(0xB65A45), 7f, 4.4f, 3.6f); hip(0f, 0f, w, w, y + 7f, 4.6f, slate, 3.6f) }; beam(0f, 38f, 0f, 0f, 47f, 0f, .9f, BRASS) },
            // Maison de bois a toit sombre.
            Built(16f) { box(-13f, 13f, -8.6f, 8.6f, -6f, 8f, 0f, own(0xC9B08C)); for (x in -2..2) for (s in intArrayOf(-1, 1)) pane(x * 5f, s * 8.8f, 2f, 4f, 0, s, 1.7f); hip(0f, 0f, 13f, 8.6f, 7.6f, 6f, slate, 3f); box(-7f, 7f, -4.4f, 4.4f, 10f, 15f, 0f, PAPER); hip(0f, 0f, 7f, 4.4f, 14.6f, 4.4f, slate, 2f) },
            // Maison sur pilotis, toit de palme.
            Built(15f) { for (x in intArrayOf(-9, 0, 9)) for (z in intArrayOf(-5, 5)) beam(x.toFloat(), -6f, z.toFloat(), x.toFloat(), 5f, z.toFloat(), 1.4f, WOOD); box(-12f, 12f, -7.4f, 7.4f, 4.4f, 5.6f, 0f, WOOD); box(-9.6f, 9.6f, -5.6f, 5.6f, 5.6f, 12f, 0f, own(0xD0A878)); for (x in -1..1) for (s in intArrayOf(-1, 1)) pane(x * 6f, s * 5.8f, 7f, 3.4f, 0, s, 1.5f); hip(0f, 0f, 9.6f, 5.6f, 11.6f, 8f, own(dim(0xC2A062)), 3.4f) },
        )
    }
    /** Maison lointaine, en quelques faces. */
    val hut: Mesh.() -> Unit = { val c = own(0xEFE7D6); box(-8f, 8f, -6f, 6f, -8f, 9f, 0f, c); slope(tone(1f), -9f, 8.6f, -7f, -9f, 14f, 0f, 9f, 14f, 0f, 9f, 8.6f, -7f); slope(tone(1f), -9f, 8.6f, 7f, 9f, 8.6f, 7f, 9f, 14f, 0f, -9f, 14f, 0f); for (s in intArrayOf(-1, 1)) { face(c, s * 8f, 9f, 6f * s, s * 8f, 9f, -6f * s, s * 8f, 13.4f, 0f); for (x in intArrayOf(-4, 3)) pane(x.toFloat(), s * 6.2f, 3f, 3f, 0, s, 1.3f) } }
    val bush: Mesh.() -> Unit = { lathe(0f, 0f, listOf(4f to -4f, 7f to 5f, 5.4f to 12f, 0f to 16f), 6) { tone(1f - it * .04f) } }
    val fir: Mesh.() -> Unit = { lathe(0f, 0f, listOf(6.6f to -3f, 2.4f to 11f), 6) { tone(.86f) }; lathe(0f, 0f, listOf(4.8f to 9f, 0f to 23f), 6) { tone(1f) } }

    // ---------------------------------------------------------------- plage
    /** Parasol raye, sa serviette et son ballon. */
    fun parasol(v: Int): Mesh.() -> Unit = {
        val c = own(intArrayOf(0xC4452F, 0x2F6FA8, 0xE2AB3C, 0x3F8F7A)[v]); beam(0f, -3f, 0f, .8f, 10f, 0f, .7f, PAPER)
        for (i in 0..9) { val a = 2 * PI.toFloat() * i / 10; val b = 2 * PI.toFloat() * (i + 1) / 10; slope(if (i % 2 == 0) c else PAPER, .8f, 11.6f, 0f, .8f + 6.6f * cos(a), 8f, 6.6f * sin(a), .8f + 6.6f * cos(b), 8f, 6.6f * sin(b)) }
        box(3f, 6.4f, -1f, 6f, -2f, .7f, .1f, own(intArrayOf(0x4E93B8, 0xE8C25A, 0xD9705C, 0xF0E6D2)[v])); if (v == 1) ball(-5f, 1.4f, 4f, 1.6f, own(0xD9604C), 1f, 8)
    }
    val palm: Mesh.() -> Unit = {
        for (i in 0..4) { val a = i * 1.1f; val b = (i + 1) * 1.1f; beam(a * a * .12f, i * 4f - 2f, 0f, b * b * .12f, i * 4f + 2.2f, 0f, 1.5f - i * .12f, WOOD) }
        for (i in 0..6) { val a = i * .9f; val c = cos(a); val s = sin(a); val x = 3.4f; for (q in intArrayOf(-1, 1)) { slope(tone(.95f), x, 18.6f, 0f, x + c * 6f - s * 1.6f * q, 19.6f, s * 6f + c * 1.6f * q, x + c * 6f, 20.4f, s * 6f); slope(tone(.95f), x + c * 6f - s * 1.6f * q, 19.6f, s * 6f + c * 1.6f * q, x + c * 11f, 15f, s * 11f, x + c * 6f, 20.4f, s * 6f) } }
    }
    // ---------------------------------------------------------------- arbres et cultures des pays
    private fun Mesh.trunk(r: Float, h: Float, col: Int = WOOD) = lathe(0f, 0f, listOf(r to -4f, r * .7f to h), 6) { col }
    /** Pieces du decor par espece, celles qui ne sont pas deja plus haut. */
    val flora: Map<Int, Mesh.() -> Unit> = mapOf(
        POPLAR to { trunk(1.3f, 6f); ball(0f, 15f, 0f, 3.9f, tone(.96f), 2.9f, 8) },
        CYPRESS to { lathe(0f, 0f, listOf(1f to -2f, 3.1f to 5f, 2.5f to 15f, 0f to 27f), 8) { tone(.84f + .06f * it) } },
        BIRCH to { trunk(1.1f, 12f, PAPER); ball(0f, 14f, 0f, 4.7f, tone(1f), 1.35f, 8); ball(2f, 10.6f, 1.6f, 3f, tone(.92f), 1.1f, 6) },
        FRUIT to { trunk(1.2f, 5f); ball(0f, 9f, 0f, 5f, tone(.94f), .95f, 8); for ((x, y, z) in listOf(Triple(4f, 9f, 1.6f), Triple(-2.6f, 11.6f, 3f), Triple(-3f, 9f, -3.4f), Triple(2f, 12.4f, -2.6f))) ball(x, y, z, 1.05f, own(0xD9694C), 1f, 4) },
        CHERRY to { trunk(1.4f, 7f, own(0x6E5148)); ball(0f, 11f, 0f, 6f, own(0xE8B4BC), .92f, 8); ball(3.6f, 9.4f, 2.4f, 4.2f, own(0xF0C8CC), .9f, 7); ball(-3.4f, 10f, -2f, 4.2f, own(0xDFA3AF), .9f, 7) },
        OLIVE to { trunk(1.6f, 5f, own(0x7D6A55)); ball(-1.6f, 8.6f, 0f, 4.4f, own(0x9DAA88), .8f, 7); ball(2.6f, 8f, 1.4f, 3.8f, own(0x8C9B7A), .8f, 7) },
        PARASOL_PINE to { trunk(1.3f, 17f, own(0x93694E)); ball(0f, 18f, 0f, 7.6f, tone(1f), .42f, 9); ball(2.4f, 20f, 1.4f, 4.6f, tone(.92f), .5f, 7) },
        HEDGE to { box(-7.6f, 7.6f, -1.9f, 1.9f, -4f, 4.6f, .7f, tone(.96f)) },
        WHEAT to { val a = own(0xDDBB66); val b = own(0xD0AC58); for (i in -1..1) box(-7.4f, 7.4f, i * 4.94f - 2.47f, i * 4.94f + 2.47f, -4f, if (i == 0) 2.2f else 2.7f, 0f, if (i == 0) b else a) },
        VINES to { box(-7.4f, 7.4f, -7.4f, 7.4f, -4f, .7f, 0f, own(0xB79A72)); for (i in intArrayOf(-1, 1)) box(-7.4f, 7.4f, i * 3.7f - 1.35f, i * 3.7f + 1.35f, 0f, 4.4f, 0f, own(if (i < 0) 0x86A266 else 0x91AC70)) },
        LAVENDER to { box(-7.4f, 7.4f, -7.4f, 7.4f, -4f, .7f, 0f, own(0xB7A184)); for (i in -1..1) box(-7.4f, 7.4f, i * 4.94f - 1.5f, i * 4.94f + 1.5f, 0f, 2.8f, 0f, own(0x9A86B8)) },
        RICE to { box(-7.4f, 7.4f, -7.4f, 7.4f, -4f, 1.6f, 0f, own(0x9FB277)); box(-6.7f, 6.7f, -6.7f, 6.7f, 0f, 1.8f, 0f, own(0x86B3B0)); for (i in -1..1) box(-6.2f, 6.2f, i * 4f - .7f, i * 4f + .7f, 0f, 3.3f, 0f, own(0x8DB56A)) },
        GREENS to { box(-7.4f, 7.4f, -7.4f, 7.4f, -4f, .7f, 0f, own(0x9C7E5E)); for (i in 0..3) box(-7f, 7f, i * 3.7f - 6.6f, i * 3.7f - 4.5f, 0f, 2f, 0f, own(if (i % 2 == 0) 0x86A85E else 0x9DBB70)) },
        RAPE to { val a = own(0xDDCB7A); for (i in -1..1) box(-7.4f, 7.4f, i * 4.94f - 2.47f, i * 4.94f + 2.47f, -4f, if (i == 0) 2.8f else 3.2f, 0f, if (i == 0) own(0xCFBE70) else a) },
        HAY to { lathe(0f, 0f, listOf(3.4f to -2f, 3.4f to 4.2f, 0f to 4.8f), 10) { own(if (it == 0) 0xD2AE62 else 0xE0C07C) } },
        SHEEP to { ball(0f, 3f, 0f, 2.3f, PAPER, .85f, 6); ball(2.5f, 3.5f, 0f, 1.1f, INK, 1f, 5) },
        // Ilot de pierre au ras de l'eau, sous un monument.
        QUAY to { disc(V2(0f, 0f), 20f, 1.4f, 12f, STONE, n = 28); disc(V2(0f, 0f), 18.4f, 2f, 1f, own(0xDCD5C4), n = 28) },
        POND to { disc(V2(0f, 0f), 17.5f, 1.3f, 5f, STONE, n = 22); disc(V2(0f, 0f), 15.4f, 1.7f, 2f, own(0x6FA9BE), n = 22); ball(4f, 2f, 3f, 1.4f, PAPER, .8f, 6) },
    )
    /** Ilot de ville, sous un batiment. */
    val plate: Mesh.() -> Unit = { box(-16.4f, 16.4f, -16.4f, 16.4f, -5f, 1.3f, 0f, own(0xCFC8B8)) }
    val rock: Mesh.() -> Unit = { ball(0f, .6f, 0f, 4f, STONE, .7f, 6); ball(4f, 0f, 2f, 2.6f, own(0xB5AEA0), .7f, 6) }

    // ---------------------------------------------------------------- campagne et ciel
    val mill: Mesh.() -> Unit = { lathe(0f, 0f, listOf(7f to -8f, 4.6f to 26f), 14) { PAPER }; lathe(0f, 0f, listOf(5.4f to 26f, 0f to 34f), 14) { own(0x8A4F3E) }; for (y in listOf(5f, 14f)) box(-1.2f, 1.2f, 5.4f - y * .05f, 6.4f - y * .05f, y, y + 3f, 0f, WINDOW); beam(0f, 26f, 3f, 0f, 26f, 8f, 1.4f, WOOD) }
    /** Ailes : elles tournent dans leur plan. */
    val sails: Mesh.() -> Unit = { for (i in 0..3) { val a = i * PI.toFloat() / 2; val c = cos(a); val s = sin(a); beam(0f, 0f, 0f, c * 22f, s * 22f, 0f, .9f, WOOD); for (sg in intArrayOf(1, -1)) { val q = floatArrayOf(c * 5f, s * 5f, .2f * sg, c * 21f, s * 21f, .2f * sg, c * 21f - s * 5f, s * 21f + c * 5f, .2f * sg, c * 5f - s * 5f, s * 5f + c * 5f, .2f * sg); if (sg > 0) face(PAPER, *q) else face(PAPER, *FloatArray(12) { q[(3 - it / 3) * 3 + it % 3] }) } } }
    fun cloud(v: Int): Mesh.() -> Unit = { val r = java.util.Random(v * 31L + 7); ball(0f, 0f, 0f, 52f, tone(1f), .62f, 16); for (i in 0..6) { val a = i * .9f + r.nextFloat(); val d = 34f + r.nextFloat() * 44f; ball(cos(a) * d * 1.7f, r.nextFloat() * 16f - 10f, sin(a) * d * .8f, 26f + r.nextFloat() * 20f, tone(1f), .62f, 14) } }
    /** Oiseau : deux ailes ; il bat en changeant d'echelle en hauteur. */
    val bird: Mesh.() -> Unit = { for (s in intArrayOf(-1, 1)) for (u in intArrayOf(-1, 1)) { val q = floatArrayOf(2.4f, 0f, 0f, -.6f, 2.6f, s * 7f, -2f, 0f, 0f); if (s * u > 0) face(tone(1f), *q) else face(tone(1f), q[6], q[7], q[8], q[3], q[4], q[5], q[0], q[1], q[2]) } }
    val spark: Mesh.() -> Unit = { ball(0f, 0f, 0f, 2.6f, (tone(1f) and 0xFFFFFF) or (0x80 shl 24), 1f, 6) }
    /** Nappe de lumiere au sol : blanche au centre, rien au bord. */
    fun Mesh.pool(x: Float, z: Float, r: Float, y: Float) { val c = vertex(x, y, z, 0f, 1f, 0f, -1); var p = -1; var q = -1
        for (i in 0..18) { val a = 2 * PI.toFloat() * i / 18; val m = vertex(x + cos(a) * r * .5f, y, z + sin(a) * r * .5f, 0f, 1f, 0f, (0x88 shl 24) or 0xFFFFFF); val o = vertex(x + cos(a) * r, y, z + sin(a) * r, 0f, 1f, 0f, 0xFFFFFF); if (p >= 0) { tri(c, p, m); quad(p, q, o, m) }; p = m; q = o } }
    /** Phares : un eventail devant la voiture. */
    val beams: Mesh.() -> Unit = { val a = vertex(9f, 0f, -2f, 0f, 1f, 0f, -1); val b = vertex(9f, 0f, 2f, 0f, 1f, 0f, -1); val c = vertex(28f, 0f, 9f, 0f, 1f, 0f, (0x80 shl 24) or 0xFFFFFF); val d = vertex(28f, 0f, -9f, 0f, 1f, 0f, (0x80 shl 24) or 0xFFFFFF); quad(a, b, c, d); val e = vertex(54f, 0f, 15f, 0f, 1f, 0f, 0xFFFFFF); val f = vertex(54f, 0f, -15f, 0f, 1f, 0f, 0xFFFFFF); quad(d, c, e, f) }

    /** Montgolfiere : une etoile gagnee. */
    val balloon: Mesh.() -> Unit = {
        val p = (0..14).map { val t = it / 14f * PI.toFloat(); 23f * sin(t).coerceAtLeast(0f).pow(.86f) * (.62f + .38f * (1f - cos(t)) / 2f) + (if (it == 0) 4f else 0f) to 22f + 27f * (1f - cos(t)) }
        lathe(0f, 0f, p, 24) { if (it in 6..8) PAPER else tone(1f) }
        for (a in 0..3) { val x = if (a < 2) -1 else 1; val z = if (a % 2 == 0) -1 else 1; beam(x * 3.6f, 7f, z * 3.6f, x * 4f, 24f, z * 4f, .6f, INK) }
        box(-4.4f, 4.4f, -4.4f, 4.4f, 0f, 7f, .8f, own(0xA9774C)); ball(0f, 13f, 0f, 1.8f, lamp(0xFFC46A), 1.5f, 8)
    }

    // ================================================================ port et aeroport
    val lighthouse: Mesh.() -> Unit = {
        disc(V2(0f, 0f), 19f, 3f, 5f, STONE, n = 24)
        val red = own(0xC4452F); for (i in 0..4) { lathe(0f, 0f, listOf(9.6f - i * .92f to 3f + i * 9.4f, 8.68f - i * .92f to 3f + (i + 1) * 9.4f), 24) { if (i % 2 == 0) PAPER else red } }
        disc(V2(0f, 0f), 7.6f, 51.4f, 1.8f, INK, n = 20); lathe(0f, 0f, listOf(4f to 51f, 4f to 58f), 14) { lamp(0xFFE9A8) }; lathe(0f, 0f, listOf(6f to 58f, 5f to 60.5f, 0f to 65f), 16) { red }; ball(0f, 65.4f, 0f, 1f, INK, 1f, 6)
    }
    fun runway(p: V2, d: V2, whole: Boolean): Mesh.() -> Unit = { ribbon(listOf(p - d * 86f, p + d * 86f), 24f, 3f, own(0x5E6066), ends = false) { 1.8f }; for (i in if (whole) intArrayOf(-4, -3, -2, -1, 0, 1, 2, 3, 4) else intArrayOf(-4, -3, -2, 2, 3, 4)) ribbon(listOf(p + d * (i * 17f - 4f), p + d * (i * 17f + 4f)), 2.8f, .5f, PAPER, ends = false) { 2.1f }; for (i in -4..4) for (s in intArrayOf(-1, 1)) (p + d * (i * 15f) + d.perp() * (s * 13.4f)).let { ball(it.x, 2.2f, it.y, 1.25f, BEACON, 1f, 6) } }
    val terminal: Mesh.() -> Unit = { pill(-26f, 26f, -9f, 9f, 4f, 0f, 9f, .6f, GLASS); pill(-28f, 28f, -11f, 11f, 5f, 9f, 12.6f, 1.6f, PAPER); lathe(19f, 0f, listOf(3f to 12f, 2.4f to 30f, 5f to 32f, 5.4f to 37f, 0f to 39f), 14) { if (it == 2) GLASS else PAPER } }
    val pylon: Mesh.() -> Unit = { beam(0f, 0f, 0f, 0f, 34f, 0f, 3.6f, STEEL); beam(0f, 34f, -8f, 0f, 34f, 8f, 2.6f, tone(1f)); disc(V2(0f, 0f), 5f, 1.6f, 2f, STONE) }
}
