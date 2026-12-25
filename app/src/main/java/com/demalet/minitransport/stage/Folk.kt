package com.demalet.minitransport.stage

import com.demalet.minitransport.core.V2
import com.demalet.minitransport.stage.Kit.GLASS
import com.demalet.minitransport.stage.Kit.INK
import com.demalet.minitransport.stage.Kit.PAPER
import com.demalet.minitransport.stage.Kit.RUBBER
import com.demalet.minitransport.stage.Kit.STEEL
import com.demalet.minitransport.stage.Kit.WINDOW
import com.demalet.minitransport.stage.Kit.lamp
import com.demalet.minitransport.stage.Kit.own
import com.demalet.minitransport.stage.Kit.tone
import kotlin.math.*

/** Pieces des caracteres de ville : betes, velos, taxis, navire, pont levant, neige. Avant vers +x, pieds sur y = 0. */
object Folk {
    /** Oeuf : une boule etiree selon les trois axes. */
    private fun Mesh.egg(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, col: Int, sides: Int = 14) {
        val rows = sides / 2; var prev = -1
        for (j in 0..rows) { val t = PI.toFloat() * j / rows - PI.toFloat() / 2; val first = count
            for (i in 0..sides) { val a = 2 * PI.toFloat() * i / sides; val nx = cos(t) * cos(a); val nz = cos(t) * sin(a); val ny = sin(t); vertex(x + nx * rx, y + ny * ry, z + nz * rz, nx / rx, ny / ry, nz / rz, col) }
            if (prev >= 0) for (i in 0 until sides) quad(prev + i, prev + i + 1, first + i + 1, first + i)
            prev = first }
    }
    /** Roue debout, son axe en travers. */
    private fun Mesh.wheel(x: Float, y: Float, r: Float, w: Float, col: Int, n: Int = 14) {
        for (s in intArrayOf(-1, 1)) { val o = vertex(x, y, s * w, 0f, 0f, s.toFloat(), col); val f = count; for (i in 0..n) { val a = 2 * PI.toFloat() * i / n; vertex(x + cos(a) * r, y + sin(a) * r, s * w, 0f, 0f, s.toFloat(), col) }; for (i in 0 until n) if (s > 0) tri(o, f + i, f + i + 1) else tri(o, f + i + 1, f + i) }
        val f = count; for (i in 0..n) { val a = 2 * PI.toFloat() * i / n; for (s in intArrayOf(-1, 1)) vertex(x + cos(a) * r, y + sin(a) * r, s * w, cos(a), sin(a), 0f, col) }; for (i in 0 until n) quad(f + 2 * i, f + 2 * i + 2, f + 2 * i + 3, f + 2 * i + 1)
    }

    /** Patte, du haut vers le bas, longue de 1. */
    val limb: Mesh.() -> Unit = { box(-.95f, .95f, -.95f, .95f, -1f, .08f, .02f, tone(1f)) }
    val camel: Mesh.() -> Unit = {
        val coat = own(0xC59C63); val dark = own(0xA57F4C)
        egg(0f, 12.6f, 0f, 9.2f, 4.6f, 4.3f, coat); egg(-.4f, 17f, 0f, 4.4f, 4f, 3.2f, dark)
        beam(7.4f, 12.8f, 0f, 11.4f, 14.6f, 0f, 3.4f, coat); beam(11f, 14f, 0f, 13f, 21f, 0f, 2.7f, coat); egg(15f, 21.6f, 0f, 3.6f, 1.8f, 1.8f, coat); egg(17.4f, 21f, 0f, 1.6f, 1.3f, 1.4f, dark)
        for (s in intArrayOf(-1, 1)) beam(12.8f, 22.4f, s * 1.2f, 12.2f, 24.2f, s * 1.9f, .8f, dark); beam(-9f, 13.6f, 0f, -11.4f, 9f, 0f, 1f, dark)
        // Tapis de selle a pompons, une charge de chaque cote.
        pill(-5f, 4.6f, -4.9f, 4.9f, 1.4f, 11f, 16f, 1.2f, tone(1f)); pill(-5.2f, 4.8f, -5.05f, 5.05f, 1.4f, 12.6f, 13.7f, .1f, PAPER)
        for (s in intArrayOf(-1, 1)) { egg(-.2f, 11.8f, s * 6f, 3.6f, 2.6f, 1.9f, own(0x8A5A3C)); for (x in floatArrayOf(-4.4f, 4f)) ball(x, 10.4f, s * 4.9f, .8f, own(0xE2AB3C), 1f, 8) }
    }
    val cow: Mesh.() -> Unit = {
        val hide = own(0x9A7455); val horn = own(0x4A4038)
        egg(0f, 5.4f, 0f, 11f, 5.2f, 5.4f, tone(1f)); egg(5.4f, 9.4f, 0f, 3.6f, 2.8f, 2.6f, tone(1f)); egg(-4.6f, 7.4f, 2.4f, 3.8f, 3.2f, 3.2f, hide); egg(2f, 6.4f, -3.2f, 3.2f, 3.2f, 2.6f, hide)
        egg(11.4f, 8.6f, 0f, 3.4f, 3f, 2.7f, tone(1f)); egg(14.6f, 8.8f, 0f, 3.4f, 2.4f, 2.3f, tone(1f)); egg(17f, 8f, 0f, 1.7f, 1.7f, 2f, own(0xD9A79C))
        for (s in intArrayOf(-1, 1)) { beam(13.2f, 10.4f, s * 1.8f, 13f, 12.2f, s * 4.2f, 1.1f, horn); beam(13f, 12f, s * 4.1f, 13.6f, 15f, s * 4.4f, .9f, horn); egg(12.6f, 9.6f, s * 4f, .9f, .8f, 1.9f, hide, 8); ball(16.4f, 9.9f, s * 1.6f, .5f, INK, 1f, 6) }
        beam(-10.6f, 7f, 0f, -12.6f, 2f, 1f, 1f, hide); ball(-12.7f, 1.6f, 1.1f, 1.1f, horn, 1f, 8)
        // Guirlande d'oeillets.
        for (i in 0 until 14) { val a = 2 * PI.toFloat() * i / 14; ball(9.2f + .9f * sin(a), 7.6f + 4.5f * sin(a), 4f * cos(a), 1.25f, if (i % 2 == 0) own(0xE08A2A) else own(0xC4452F), 1f, 8) }
    }
    private fun Mesh.mug(x: Float, y: Float, z: Float) { ball(x, y, z, 3.1f, tone(1f), .94f, 12); for (s in intArrayOf(-1, 1)) { beam(x - .4f, y + 1.8f, z + s * 1.7f, x - .2f, y + 4.4f, z + s * 2.1f, 1.7f, tone(.75f)); ball(x + 2.6f, y + .7f, z + s * 1.2f, .5f, INK, 1f, 6) }; ball(x + 3f, y - .5f, z, .55f, own(0xC98A80), 1f, 6) }
    val cat: Mesh.() -> Unit = {
        egg(0f, 5.6f, 0f, 7f, 2.9f, 2.7f, tone(1f)); for (i in -1..1) egg(i * 3f, 5.9f, 0f, .8f, 2.75f, 2.65f, tone(.72f), 10); mug(8f, 8f, 0f)
        beam(-6.4f, 6.4f, 0f, -9.4f, 9.4f, 0f, 1.5f, tone(.85f)); beam(-9.2f, 9f, 0f, -9f, 14.4f, 0f, 1.4f, tone(.72f))
    }
    /** Le meme, roule en boule. */
    val nap: Mesh.() -> Unit = {
        egg(0f, 3.4f, 0f, 7.2f, 3.7f, 6.2f, tone(1f)); for (i in -1..1) egg(-1f + i * 2.8f, 3.8f, -.6f, .7f, 3.6f, 5.4f, tone(.72f), 10); mug(4.6f, 4.2f, 3.4f)
        for (i in 0..6) { val a = 2.5f + i * .42f; val b = a + .42f; beam(cos(a) * 7.2f, 1.4f, sin(a) * 6.4f, cos(b) * 7.2f, 1.4f, sin(b) * 6.4f, 2f, tone(.8f)) }
    }
    val bike: Mesh.() -> Unit = {
        for (x in floatArrayOf(-5.6f, 5.6f)) { wheel(x, 3.1f, 3.1f, .45f, RUBBER); wheel(x, 3.1f, 2.3f, .5f, PAPER) }
        beam(-5.6f, 3.1f, 0f, -1.4f, 7f, 0f, .8f, INK); beam(-1.4f, 6.6f, 0f, 4.2f, 7f, 0f, .8f, INK); beam(-.4f, 3f, 0f, 4.2f, 7f, 0f, .8f, INK); beam(5.6f, 3.1f, 0f, 4f, 9.2f, 0f, .8f, INK); beam(4f, 9.2f, -2.4f, 4f, 9.2f, 2.4f, .8f, INK)
        // Cycliste : pantalon sombre, veste et casque de la couleur de sa maison.
        for (s in intArrayOf(-1, 1)) { beam(-1.6f, 8f, s * 1f, 1.8f, 5.6f + s * .8f, s * 1.3f, 1.5f, own(0x3B4654)); beam(1.6f, 5.8f + s * .8f, s * 1.3f, .2f, 2.4f + s * .8f, s * 1.3f, 1.2f, own(0x3B4654)); beam(-.2f, 12.2f, s * 1.9f, 3.9f, 9.4f, s * 2.1f, 1.1f, tone(.9f)) }
        egg(-.8f, 10.6f, 0f, 2.1f, 3.4f, 2.4f, tone(1f)); ball(.9f, 15.2f, 0f, 1.9f, own(0xD9A98A), 1f, 10); egg(.6f, 16.1f, 0f, 2.4f, 1.6f, 2.1f, tone(1f))
    }
    /** Damier et lanterne d'un taxi, a poser sur la voiture. */
    val livery: Mesh.() -> Unit = {
        for (s in intArrayOf(-1, 1)) for (i in 0..9) for (j in 0..1) if ((i + j) % 2 == 0) { val x = -8.5f + i * 1.7f; box(x, x + 1.7f, s * 5.62f - .12f, s * 5.62f + .12f, 3f + j * 1.2f, 4.2f + j * 1.2f, 0f, INK) }
        box(-2.8f, .4f, -2f, 2f, 8.9f, 9.5f, .1f, INK); box(-2.6f, .2f, -1.8f, 1.8f, 9.4f, 11.2f, .3f, lamp(0xFFD061))
    }
    /** Damier sur les deux pans d'un garage, et son enseigne au faitage. */
    fun depot(v: Int): Mesh.() -> Unit = {
        val y = 10f + v * 2f; val t = y + 10f
        fun at(s: Int, u: Float, k: Float) = floatArrayOf(s * 12f * (1f - k), y + 10f * k + .2f, u * s * (15f - 10f * k))
        for (s in intArrayOf(-1, 1)) for (r in 0..3) for (c in 0..5) if ((r + c) % 2 == 0) { val a = -1f + c / 3f; val b = a + 1f / 3f; val k = r / 4f; slope(INK, *at(s, a, k), *at(s, b, k), *at(s, b, k + .25f), *at(s, a, k + .25f)) }
        for (s in intArrayOf(-1, 1)) beam(0f, t, s * 3f, 0f, t + 2.6f, s * 3f, .7f, INK); box(-1.4f, 1.4f, -5.4f, 5.4f, t + 2.4f, t + 7f, .5f, INK); box(-1.6f, 1.6f, -4.6f, 4.6f, t + 3.2f, t + 6.2f, .1f, lamp(0xFFD061))
    }
    private fun hull(l: Float, w: Float): List<V2> { val o = ArrayList<V2>(); for (i in 0..5) { val a = PI.toFloat() * (1.5f - i / 5f); o += V2(-l + 7f + 7f * cos(a), w * sin(a)) }
        for (i in 0..10) { val t = i / 10f; o += V2(l * .1f + l * .9f * t, w * (1f - t * t)) }; for (i in 9 downTo 0) { val t = i / 10f; o += V2(l * .1f + l * .9f * t, -w * (1f - t * t)) }; return o }
    /** Petit vapeur : coque sombre, deux ponts clairs, passerelle, cheminee cerclee, deux mats. */
    val steamer: Mesh.() -> Unit = {
        val o = hull(35f, 9.6f); var turn = 0f
        for (i in o.indices) { val a = o[i]; val b = o[(i + 1) % o.size]; turn += a.x * b.y - b.x * a.y }
        val h = if (turn > 0f) o else o.reversed()
        extrude(h, -6f, 6.4f, .6f, own(0x35475C), own(0xB9A07C), true); extrude(h.map { it * 1.012f }, -1.2f, .4f, 0f, own(0xB4402E), own(0xB4402E), true); extrude(h.map { it * 1.01f }, 5.2f, 6.2f, .1f, PAPER, PAPER, true)
        pill(-24f, 14f, -6.4f, 6.4f, 3f, 6f, 12f, .6f, PAPER); pill(-20f, 8f, -5.4f, 5.4f, 2.6f, 12f, 17f, .6f, PAPER); pill(2f, 9f, -6.8f, 6.8f, 1.6f, 17f, 22f, .7f, PAPER); box(8.7f, 9.3f, -5.6f, 5.6f, 18.4f, 20.8f, 0f, WINDOW)
        for (s in intArrayOf(-1, 1)) { for (i in 0..7) box(-21f + i * 4.2f, -18.6f + i * 4.2f, s * 6.4f - .2f, s * 6.4f + .2f, 8f, 10.4f, 0f, WINDOW); for (i in 0..5) box(-17f + i * 4.2f, -14.6f + i * 4.2f, s * 5.4f - .2f, s * 5.4f + .2f, 13.4f, 15.6f, 0f, WINDOW) }
        lathe(-7f, 0f, listOf(3.1f to 17f, 3.1f to 24f, 3.1f to 27f, 3.1f to 29f, 2.4f to 29f, 2.4f to 27f), 16) { if (it == 1) PAPER else if (it >= 2) INK else own(0xB4402E) }
        for (x in floatArrayOf(-25f, 19f)) { beam(x, 6f, 0f, x, 33f, 0f, .9f, own(0x8A6A4C)); ball(x, 33.4f, 0f, .9f, lamp(0xFFDC82), 1f, 8) }
    }
    /** Volee d'un pont levant, longue de l, charniere en x = 0, chaussee en y = 0. */
    fun leaf(l: Float): Mesh.() -> Unit = {
        box(-1f, l, -14f, 14f, -4f, -.4f, .3f, own(0xE4DCCB)); box(-1f, l, -11.5f, 11.5f, -.6f, 0f, .1f, tone(1f)); for (s in intArrayOf(-1, 1)) box(0f, l, s * 13.6f - .9f, s * 13.6f + .9f, -.6f, 3.6f, .2f, STEEL)
        for (i in 0 until 7) box(l - .6f, l + .5f, -14f + i * 4f, -10f + i * 4f, -4f, -.2f, .05f, if (i % 2 == 0) own(0xC4452F) else PAPER)
        var x = 6f; while (x < l - 7f) { box(x, x + 6f, -.7f, .7f, 0f, .2f, 0f, PAPER); x += 14f }
    }
    /** Lisse d'une barriere, longue de 24, et son poteau. */
    val boom: Mesh.() -> Unit = { for (i in 0..5) box(i * 4f, i * 4f + 4f, -.7f, .7f, -.7f, .7f, .1f, if (i % 2 == 0) own(0xC4452F) else PAPER); ball(24f, 0f, 0f, 1f, lamp(0xFF6A4A), 1f, 8); box(-4f, -.4f, -1.2f, 1.2f, -1.4f, 1.4f, .2f, INK) }
    val stand: Mesh.() -> Unit = { box(-1.5f, 1.5f, -1.5f, 1.5f, 0f, 8f, .3f, PAPER); box(-1.8f, 1.8f, -1.8f, 1.8f, -2f, 1.4f, .3f, INK) }
    val lampion: Mesh.() -> Unit = { ball(0f, 0f, 0f, 2f, lamp(0xFFFFFF), 1f, 10) }
}
