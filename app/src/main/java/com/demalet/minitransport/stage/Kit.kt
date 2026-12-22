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
    private val GLASS = lamp(0x39424E); private val WINDOW = lamp(0xF2CE84)

    val token: Array<Mesh.() -> Unit> = Array(Place.entries.size) { i -> { extrude(Glyphs.of(Place.entries[i]), 0f, .62f, .13f, tone(1f), tone(1f), Place.entries[i] == Place.ROND) } }
    val tokenKey = Array(Place.entries.size) { "token$it" }
    val stationKey = Array(Place.entries.size) { "station$it" }; val plinthKey = Array(Place.entries.size) { "plinth$it" }
    fun station(k: Place): Mesh.() -> Unit = { extrude(Glyphs.of(k).map { it * 22f }, 3f, 15f, 2.6f, tone(.86f), tone(1f), k == Place.ROND) }
    fun plinth(k: Place): Mesh.() -> Unit = { extrude(Glyphs.of(k).map { it * 28.5f }, -1f, 4.4f, 1.4f, tone(.9f), tone(1f), k == Place.ROND) }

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
    val truck: Mesh.() -> Unit = {
        wheels(-15f, 7f, 2.6f); wheels(-6f, 7f, 2.6f); wheels(18f, 7f, 2.6f)
        box(-24f, 26f, -4.4f, 4.4f, 2.6f, 5f, .4f, INK); pill(-24f, 14f, -7f, 7f, 1.4f, 4.6f, 7f, .5f, tone(1f)); pill(-22.6f, 12.6f, -5.7f, 5.7f, 1f, 6.8f, 7.4f, .1f, PAPER)
        pill(15.4f, 26f, -6.8f, 6.8f, 2f, 3.6f, 13f, 1.6f, tone(1f)); box(25.4f, 26.4f, -5.4f, 5.4f, 8f, 11.6f, .1f, GLASS)
        for (s in intArrayOf(-1, 1)) ball(26f, 5.4f, s * 4.6f, 1.1f, WINDOW, 1f, 6)
    }
    fun ship(big: Boolean): Mesh.() -> Unit = {
        val l = if (big) 88f else 50f; val b = if (big) 25f else 15f; val n = l * .62f
        fun hull(k: Float): List<V2> { val o = ArrayList<V2>(); o += V2(-l + 5f, b - k); o += V2(-l, b * .55f); o += V2(-l, -b * .55f); o += V2(-l + 5f, -b + k)
            for (i in 0..12) { val t = i / 12f; o += V2(n - k + (l - n) * sin(t * PI.toFloat() / 2), (-b + k) * max(0f, cos(t * PI.toFloat() / 2)).pow(.8f)) }
            for (i in 11 downTo 0) { val t = i / 12f; o += V2(n - k + (l - n) * sin(t * PI.toFloat() / 2), (b - k) * max(0f, cos(t * PI.toFloat() / 2)).pow(.8f)) }
            return o }
        extrude(hull(1f), -9f, 1.5f, 0f, own(0x8A3D30), own(0x8A3D30), true); extrude(hull(0f), 1.5f, 11f, 1f, tone(1f), tone(1.0f), true)
        extrude(hull(2.2f), 10.6f, 11.6f, .2f, own(0xB9A98C), own(0xB9A98C), true)
        val x = -l + if (big) 20f else 12f
        box(x - 6f, x + 5f, -b + 4f, b - 4f, 11f, if (big) 30f else 22f, 1f, PAPER); val y = if (big) 25f else 17.4f
        box(x + 4.6f, x + 5.4f, -b + 6f, b - 6f, y, y + 3f, 0f, WINDOW); box(x - 7f, x + 6.4f, -b + 2.6f, b - 2.6f, y + 4.6f, y + 5.8f, .3f, PAPER)
        lathe(x - 1f, 0f, listOf(3f to y + 5f, 2.6f to y + 13f, 0f to y + 13f), 12) { if (it == 0) own(0xC4452F) else INK }
        ball(l - 6f, 13f, 0f, 1.2f, WINDOW, 1f, 6)
    }
    val ferry: Mesh.() -> Unit = {
        val o = ArrayList<V2>(); o += V2(-32f, 11f); o += V2(-32f, -11f); for (i in 0..10) { val t = i / 10f * PI.toFloat() / 2; o += V2(12f + 27f * sin(t), -14f * max(0f, cos(t)).pow(.8f)) }; for (i in 9 downTo 0) { val t = i / 10f * PI.toFloat() / 2; o += V2(12f + 27f * sin(t), 14f * max(0f, cos(t)).pow(.8f)) }
        extrude(o, -6f, 6f, 1f, tone(1f), own(0xB9A98C), true); pill(19f, 27f, -7f, 7f, 2f, 6f, 15f, 1f, PAPER); box(26.4f, 27.4f, -5f, 5f, 10f, 13f, 0f, WINDOW)
        lathe(22f, 0f, listOf(2.2f to 15f, 2f to 20f, 0f to 20f), 10) { if (it == 0) own(0xE2AB3C) else INK }
    }
    val container: Mesh.() -> Unit = {
        box(-7.75f, 7.75f, -5.5f, 5.5f, 0f, 7.6f, .5f, tone(1f)); for (s in intArrayOf(-1, 1)) for (i in 0..6) box(-6.6f + i * 2f, -5.6f + i * 2f, s * 5.5f - .3f, s * 5.5f + .3f, .8f, 6.8f, 0f, tone(.8f))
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
        pill(-14f, 14f, -17f, 17f, 2f, -1f, 1f, .4f, own(0xB9BE93)); box(-10f, 10f, -13f, 13f, 0f, y, .3f, PAPER)
        val e = 12f; val w = 15f; val t = y + 10f; val g = 5f
        slope(tone(1f), e, y, -w, e, y, w, 0f, t, g, 0f, t, -g); slope(tone(1f), -e, y, w, -e, y, -w, 0f, t, -g, 0f, t, g)
        slope(tone(1f), e, y, w, -e, y, w, 0f, t, g); slope(tone(1f), -e, y, -w, e, y, -w, 0f, t, -g)
        face(tone(.6f), -e, y, -w, -e, y, w, e, y, w, e, y, -w)
        box(-6f, -2.6f, 4f, 7.4f, y + 2f, t + 3f, .3f, own(0xA8705A)); box(9.6f, 10.5f, -2.4f, 2.4f, 0f, 6.6f, .1f, own(0x6A4A3A))
        for (z in listOf(-8.4f, 8.4f)) box(9.7f, 10.4f, z - 2f, z + 2f, 4f, 8f, 0f, WINDOW); for (s in intArrayOf(-1, 1)) for (x in listOf(-5f, 4f)) box(x - 1.8f, x + 1.8f, s * 13f - .35f, s * 13f + .35f, 4f, 8f, 0f, WINDOW)
    }
    val shop: Mesh.() -> Unit = {
        pill(-36f, 36f, -36f, 36f, 6f, -1f, 1.4f, .5f, STONE); pill(-29f, 29f, -29f, 29f, 4f, 1f, 22f, .8f, PAPER)
        for (r in 0..1) for (i in 0..5) for (s in intArrayOf(-1, 1)) { val p = -22f + i * 8.8f; val y = 5f + r * 8f; box(p - 2.6f, p + 2.6f, s * 29f - .4f, s * 29f + .4f, y, y + 5f, 0f, WINDOW); box(s * 29f - .4f, s * 29f + .4f, p - 2.6f, p + 2.6f, y, y + 5f, 0f, WINDOW) }
        pill(-31f, 31f, -31f, 31f, 5f, 22f, 28f, 1.6f, tone(1f)); pill(-26f, 26f, -26f, 26f, 3f, 27.6f, 28.4f, .2f, tone(.84f))
    }
    val pin: Mesh.() -> Unit = { lathe(0f, 0f, listOf(.7f to 0f, .7f to 5f), 8) { STEEL }; ball(0f, 8.6f, 0f, 4.6f, tone(1f), 1f, 14) }
    val signal: Mesh.() -> Unit = { lathe(0f, 0f, listOf(2f to 0f, 1f to 1.6f, .9f to 20f), 10) { INK }; pill(-3f, 3f, -3f, 3f, 1.6f, 19f, 29f, 1f, INK) }
    val bulb: Mesh.() -> Unit = { ball(0f, 30f, 0f, 3.6f, (tone(1f) and 0xFFFFFF) or (0x80 shl 24), 1f, 10) }
    val island: Mesh.() -> Unit = { disc(V2(0f, 0f), 30f, 1.7f, 2f, own(0x8F8C84), n = 40); disc(V2(0f, 0f), 27.5f, 2f, 2f, own(0x6A6B70), n = 40); disc(V2(0f, 0f), 11.5f, 4f, 3f, STONE, n = 28); disc(V2(0f, 0f), 9.4f, 5f, 3f, own(0x6F9A6A), n = 28); stamp(Mesh().apply(tree), 0f, 4.5f, 0f, .8f, 0f) }
    val portal: Mesh.() -> Unit = {
        for (s in intArrayOf(-1, 1)) box(-7f, 5f, s * 17f - 4f, s * 17f + 4f, 0f, 24f, .8f, STONE); box(-7f, 5f, -21f, 21f, 22f, 32f, 1.4f, STONE); box(-1f, 1f, -14f, 14f, 1.2f, 23f, 0f, own(0x17171A))
    }
    val tree: Mesh.() -> Unit = { lathe(0f, 0f, listOf(1.5f to 0f, 1.1f to 7f), 7) { WOOD }; ball(0f, 11.5f, 0f, 6.6f, tone(1f), 1.05f, 8); ball(3.4f, 9.4f, 2.6f, 4.4f, tone(.9f), 1f, 7); ball(-3.4f, 10f, -1.8f, 4.6f, tone(.94f), 1f, 7) }
    val pine: Mesh.() -> Unit = { lathe(0f, 0f, listOf(1.3f to 0f, 1f to 5f), 6) { WOOD }; for (i in 0..2) lathe(0f, 0f, listOf(6.4f - i * 1.5f to 4f + i * 4.6f, 0f to 12f + i * 4.6f), 8) { tone(.78f + .1f * i) } }
    /** Immeuble de carton clair, comme sur une maquette d'architecte. */
    /** Petit immeuble a toit en pente : tuile ou ardoise. */
    private fun Mesh.pane(x: Float, z: Float, y: Float, h: Float, nx: Int, nz: Int) { val a = 1.1f; if (nz != 0) face(WINDOW, x - a * nz, y, z, x + a * nz, y, z, x + a * nz, y + h, z, x - a * nz, y + h, z) else face(WINDOW, x, y, z + a * nx, x, y, z - a * nx, x, y + h, z - a * nx, x, y + h, z + a * nx) }
    fun roofed(w: Float, d: Float, h: Float, tile: Int): Mesh.() -> Unit = {
        box(-w, w, -d, d, -3f, h, 0f, tone(1f)); val e = 1.6f; val y = h - .6f; val p = h + d * .72f; val c = own(tile)
        slope(c, -w - e, y, -d - e, -w - e, p, 0f, w + e, p, 0f, w + e, y, -d - e); slope(c, -w - e, y, d + e, w + e, y, d + e, w + e, p, 0f, -w - e, p, 0f)
        for (s in intArrayOf(-1, 1)) face(tone(.96f), s * w, h, d * s, s * w, h, -d * s, s * w, p - 1f, 0f)
        box(w * .4f, w * .4f + 3f, -d * .5f - 1.5f, -d * .5f + 1.5f, h, p + 2f, 0f, own(0xA9705A))
        for (s in intArrayOf(-1, 1)) { var x = -w + 3.4f; while (x < w - 3f) { var q = 3f; while (q < h - 4f) { pane(x, s * (d + .2f), q, 3.4f, 0, s); q += 7f }; x += 5.4f } }
    }
    fun block(w: Float, d: Float, h: Float): Mesh.() -> Unit = {
        box(-w, w, -d, d, 0f, h, .5f, tone(.97f), tone(1f)); val n = (h / 5.4f).toInt()
        for (r in 0 until n) { val y = 2f + r * 5.4f
            var x = -w + 3.4f; while (x < w - 2f) { if ((x * 7 + r * 13 + h).toInt() % 3 != 0) for (s in intArrayOf(-1, 1)) pane(x, s * (d + .2f), y, 2.6f, 0, s); x += 4.4f }
            var z = -d + 3.4f; while (z < d - 2f) { if ((z * 5 + r * 11 + w).toInt() % 3 != 0) for (s in intArrayOf(-1, 1)) pane(s * (w + .2f), z, y, 2.6f, s, 0); z += 4.4f } }
        box(-w * .3f, w * .2f, -d * .3f, d * .3f, h, h + 2.4f, .3f, tone(.88f))
    }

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
    /** Portique : pieds sur le rail, poutre ; la fleche se leve a part. */
    val gantry: Mesh.() -> Unit = {
        for (x in intArrayOf(-13, 13)) { for (z in intArrayOf(-17, 17)) { beam(x.toFloat(), 0f, z.toFloat(), x.toFloat(), 46f, z.toFloat(), 3.4f, tone(1f)); box(x - 4f, x + 4f, z - 2.4f, z + 2.4f, 0f, 3f, .4f, INK) }; beam(x.toFloat(), 14f, -17f, x.toFloat(), 44f, 17f, 1.6f, tone(.86f)); beam(x.toFloat(), 46f, -19f, x.toFloat(), 46f, 19f, 3.2f, tone(1f)) }
        for (z in intArrayOf(-17, 17)) beam(-13f, 46f, z.toFloat(), 13f, 46f, z.toFloat(), 3.2f, tone(1f))
        for (x in intArrayOf(-3, 3)) beam(x.toFloat(), 49f, -44f, x.toFloat(), 49f, 20f, 2.4f, tone(1f)); beam(0f, 46f, 14f, 0f, 68f, 14f, 3f, tone(1f)); beam(0f, 68f, 14f, 0f, 50f, -42f, 1f, INK); pill(-6f, 6f, -44f, -32f, 1f, 50f, 58f, .8f, PAPER)
    }
    val boom: Mesh.() -> Unit = { for (x in intArrayOf(-3, 3)) beam(x.toFloat(), 0f, 0f, x.toFloat(), 0f, 66f, 2.2f, tone(1f)); for (i in 0..5) beam(-3f, 0f, i * 13f, 3f, 0f, i * 13f, 1.4f, tone(.9f)); beam(0f, 19f, -6f, 0f, 1f, 56f, .9f, INK) }
    val trolley: Mesh.() -> Unit = { box(-5f, 5f, -4f, 4f, -3f, 1f, .5f, INK) }
    val spreader: Mesh.() -> Unit = { box(-8f, 8f, -5.6f, -4.2f, 7.8f, 9.4f, .2f, INK); box(-8f, 8f, 4.2f, 5.6f, 7.8f, 9.4f, .2f, INK); box(-2f, 2f, -5.6f, 5.6f, 7.8f, 10f, .2f, own(0xE2AB3C)) }
    val cable: Mesh.() -> Unit = { for (x in intArrayOf(-3, 3)) beam(x.toFloat(), 0f, 0f, x.toFloat(), 1f, 0f, .55f, INK) }
    val quay: Mesh.() -> Unit = { box(-94f, 94f, -37f, 29f, -24f, 1.6f, 1f, STONE); box(-94f, 94f, 26f, 30f, -20f, 2.6f, .5f, own(0x8C867B)); for (z in listOf(8f, 5f)) box(-90f, 90f, z - .5f, z + .5f, 1.4f, 2.4f, 0f, STEEL); for (i in -4..4) lathe(i * 21f, 24f, listOf(1.6f to 1.6f, 1.2f to 4f, 2f to 4.6f, 0f to 5.2f), 8) { INK } }
    val runway: Mesh.() -> Unit = { ribbon(listOf(V2(-64f, 0f), V2(64f, 0f)), 24f, 1.6f, own(0x5E6066), ends = false) { 1.2f }; for (i in intArrayOf(-3, -2, 2, 3)) box(i * 17f - 4f, i * 17f + 4f, -1.4f, 1.4f, 1f, 1.5f, 0f, PAPER); for (i in -4..4) for (s in intArrayOf(-1, 1)) ball(i * 15f, 1.6f, s * 13.4f, .8f, WINDOW, 1f, 6) }
    val terminal: Mesh.() -> Unit = { pill(-26f, 26f, -9f, 9f, 4f, 0f, 9f, .6f, GLASS); pill(-28f, 28f, -11f, 11f, 5f, 9f, 12.6f, 1.6f, PAPER); lathe(19f, 0f, listOf(3f to 12f, 2.4f to 30f, 5f to 32f, 5.4f to 37f, 0f to 39f), 14) { if (it == 2) GLASS else PAPER } }
    val pylon: Mesh.() -> Unit = { beam(0f, 0f, 0f, 0f, 34f, 0f, 3.6f, STEEL); beam(0f, 34f, -8f, 0f, 34f, 8f, 2.6f, tone(1f)); disc(V2(0f, 0f), 5f, 1.6f, 2f, STONE) }
}
