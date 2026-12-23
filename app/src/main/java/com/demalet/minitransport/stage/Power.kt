package com.demalet.minitransport.stage

import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.Kit.INK
import com.demalet.minitransport.stage.Kit.PAPER
import com.demalet.minitransport.stage.Kit.STEEL
import com.demalet.minitransport.stage.Kit.STONE
import com.demalet.minitransport.stage.Kit.lamp
import com.demalet.minitransport.stage.Kit.own
import com.demalet.minitransport.stage.Kit.tone
import kotlin.math.*

/** Pieces de la maquette du jeu de l'eau et de l'electricite. Face vers +z. */
object Power {
    private val WINDOW = lamp(0xF2CE84); private val CONCRETE = own(0xDDD6C8)
    private fun Mesh.roof(x0: Float, x1: Float, z: Float, h: Float, rise: Float, tile: Int, wall: Int) {
        val e = 1.2f
        slope(tile, x0 - e, h - .4f, -z - e, x0 - e, h + rise, 0f, x1 + e, h + rise, 0f, x1 + e, h - .4f, -z - e); slope(tile, x0 - e, h - .4f, z + e, x1 + e, h - .4f, z + e, x1 + e, h + rise, 0f, x0 - e, h + rise, 0f)
        face(wall, x1, h, z, x1, h, -z, x1, h + rise, 0f); face(wall, x0, h, -z, x0, h, z, x0, h + rise, 0f)
    }
    private fun Mesh.panes(x0: Float, x1: Float, z: Float, y: Float, h: Float, n: Int) { val w = (x1 - x0) / n; for (i in 0 until n) box(x0 + w * i + w * .2f, x0 + w * (i + 1) - w * .2f, z - .3f, z + .4f, y, y + h, 0f, WINDOW) }
    /** Socle rond ; sa couronne porte les jauges. */
    val base: Mesh.() -> Unit = { disc(V2(0f, 0f), 33f, 1.8f, 11f, own(0xEDE6D8), own(0xCFC7B8), 44); disc(V2(0f, 0f), 23f, 2.5f, 2f, own(0xB9C08C), n = 36) }
    val slab: Mesh.() -> Unit = { disc(V2(0f, 0f), 33f, 1.8f, 11f, own(0xEDE6D8), own(0xCFC7B8), 44); disc(V2(0f, 0f), 23f, 2.5f, 2f, own(0xBEB8AC), n = 36) }
    /** Part de couronne, d'un angle a l'autre, en degres. */
    fun arc(from: Float, sweep: Float): Mesh.() -> Unit = { val n = max(2, (abs(sweep) / 8f).toInt()); val c = (0..n).map { val a = Math.toRadians((from + sweep * it / n).toDouble()).toFloat(); V2(cos(a) * 28f, sin(a) * 28f) }; ribbon(c, 5f, 1.4f, (tone(1f) and 0xFFFFFF) or (0x80 shl 24), ends = false) { 2.9f } }
    val factory: Mesh.() -> Unit = {
        box(-17f, 17f, -11f, 11f, 2f, 13f, .6f, PAPER); panes(-15f, 15f, 11f, 6f, 3.6f, 5)
        // Toits en dents de scie.
        for (i in 0..2) { val x = -17f + i * 11.33f; slope(tone(1f), x, 13f, 11f, x + 11.3f, 13f, 11f, x + 11.3f, 13f, -11f, x, 19f, -11f); face(tone(.8f), x, 13f, -11f, x, 13f, 11f, x, 19f, 11f, x, 19f, -11f); slope(tone(1f), x, 19f, 11f, x + 11.3f, 13f, 11f, x + 11.3f, 13f, -11f, x, 19f, -11f); face(PAPER, x, 13f, 11f, x + 11.3f, 13f, 11f, x, 19f, 11f); face(PAPER, x + 11.3f, 13f, -11f, x, 13f, -11f, x, 19f, -11f) }
        lathe(11f, -15f, listOf(3f to 0f, 2.3f to 30f, 2.8f to 30.5f, 2.8f to 32f, 1.8f to 32f, 1.7f to 28f), 14) { if (it == 1) tone(1f) else PAPER }
    }
    val farm: Mesh.() -> Unit = {
        box(-15f, 7f, -8f, 8f, 2f, 11f, .4f, PAPER); roof(-15f, 7f, 8f, 11f, 8f, tone(1f), PAPER); box(-8f, 0f, 7.8f, 8.5f, 2f, 8.6f, .2f, own(0x8A4F3E)); panes(1.5f, 6f, 8f, 5f, 3f, 1)
        lathe(14f, -2f, listOf(5.4f to 0f, 5.4f to 20f, 4.2f to 23.4f, 1.6f to 25.4f, 0f to 25.8f), 16) { if (it == 0) STEEL else tone(.86f) }
    }
    val plant: Mesh.() -> Unit = {
        for (x in listOf(-10f, 9f)) lathe(x, -6f, listOf(10f to 0f, 7.4f to 15f, 6.8f to 22f, 7.8f to 30f, 6.6f to 30f, 5.8f to 22f, 5.8f to 18f), 22) { if (it >= 3) own(0x8D887E) else CONCRETE }
        box(-16f, 15f, 6f, 17f, 2f, 11f, .8f, PAPER); panes(-14f, 13f, 17f, 5.4f, 3f, 6); box(-16f, 15f, 5.8f, 17.2f, 11f, 12.6f, .5f, tone(1f))
    }
    val solar: Mesh.() -> Unit = {
        for (r in -1..1) { val z = r * 13f; for (x in listOf(-13f, 13f)) beam(x, 1f, z, x, 8f, z, 1.4f, STEEL)
            val y0 = 4.4f; val y1 = 12f; val a = z + 5.4f; val b = z - 4.4f
            slope(own(0x2C4766), -19f, y0, a, 19f, y0, a, 19f, y1, b, -19f, y1, b); slope(STEEL, -19f, y1 - .5f, b, 19f, y1 - .5f, b, 19f, y0 - .5f, a, -19f, y0 - .5f, a)
            for (i in -2..2) { val x = i * 7.6f; beam(x, y0 + .3f, a, x, y1 + .3f, b, .7f, own(0xC9D4DC)) }; beam(-19f, y0 + .1f, a, 19f, y0 + .1f, a, 1f, tone(1f)); beam(-19f, y1 + .1f, b, 19f, y1 + .1f, b, 1f, tone(1f)) }
    }
    const val HUB = 47f
    val mast: Mesh.() -> Unit = { lathe(0f, 0f, listOf(4.4f to 0f, 3.6f to 3f, 1.7f to HUB), 16) { PAPER }; box(-2.4f, 2.4f, -4f, 5f, HUB - 2f, HUB + 2.6f, 1f, PAPER); disc(V2(0f, 0f), 8f, 3.4f, 2f, tone(1f)) }
    val rotor: Mesh.() -> Unit = { ball(0f, 0f, 0f, 2.6f, tone(1f), 1f, 10); for (i in 0..2) { val a = i * 2.0944f; val c = cos(a); val s = sin(a); for (sg in intArrayOf(1, -1)) { val q = floatArrayOf(c * 1.5f + s * 1.2f, s * 1.5f - c * 1.2f, .3f * sg, c * 9f + s * 2.4f, s * 9f - c * 2.4f, .3f * sg, c * 27f, s * 27f, .3f * sg, c * 1.5f - s * 1.4f, s * 1.5f + c * 1.4f, .3f * sg)
        if (sg > 0) face(PAPER, *q) else face(PAPER, q[9], q[10], q[11], q[6], q[7], q[8], q[3], q[4], q[5], q[0], q[1], q[2]) } } }
    val pump: Mesh.() -> Unit = {
        lathe(-4f, -2f, listOf(13f to 0f, 13f to 12f, 13.8f to 12f, 13.8f to 14f, 9f to 18.6f, 0f to 21f), 24) { if (it == 0) PAPER else tone(1f) }
        for (i in 0..4) { val a = .3f + i * .62f; val x = -4f + cos(a) * 13f; val z = -2f + sin(a) * 13f; beam(x, 5f, z, x, 9f, z, 2.6f, WINDOW) }
        for (z in listOf(4f, 11f)) { beam(8f, 6f, z, 20f, 6f, z, 5f, tone(.9f)); beam(20f, 0f, z, 20f, 8f, z, 5f, tone(.9f)) }
    }
    val battery: Mesh.() -> Unit = { for (r in -1..1) { val z = r * 11.5f; box(-18f, 18f, z - 4.4f, z + 4.4f, 2f, 13f, .9f, PAPER); box(-18.3f, 18.3f, z - 4.6f, z + 4.6f, 11f, 13.6f, .7f, tone(1f)); for (i in 0..5) box(-15.4f + i * 5.4f, -12f + i * 5.4f, z + 4.2f, z + 4.7f, 4.4f, 9f, 0f, lamp(0xF2CE84)) } }
    val tower: Mesh.() -> Unit = {
        for (i in 0..3) { val a = .785f + i * 1.571f; beam(cos(a) * 12f, 0f, sin(a) * 12f, cos(a) * 9f, 25f, sin(a) * 9f, 2.4f, STEEL) }; beam(0f, 0f, 0f, 0f, 24f, 0f, 4f, tone(.8f))
        lathe(0f, 0f, listOf(3f to 20f, 14f to 26f, 14.6f to 28f), 24) { STONE }; lathe(0f, 0f, listOf(14.6f to 28f, 14.6f to 40f, 15.6f to 40f, 10f to 45f, 0f to 48f), 24) { if (it == 0) tone(1f) else PAPER }
    }
    val pole: Mesh.() -> Unit = { lathe(0f, 0f, listOf(4f to -3f, 3.4f to 1.4f, 1.5f to 1.6f, 1.1f to 27f), 10) { if (it < 2) STONE else own(0x6B5847) }; box(-1.1f, 1.1f, -8f, 8f, 23f, 25f, .3f, own(0x6B5847)); for (z in listOf(-7f, 7f)) lathe(0f, z, listOf(1.3f to 25f, 1.3f to 27.4f, 0f to 28f), 8) { PAPER } }
    val pulse: Mesh.() -> Unit = { pill(-5f, 5f, -1.7f, 1.7f, 1.6f, 0f, 1f, .3f, (tone(1f) and 0xFFFFFF) or (0x80 shl 24)) }
    val puff: Mesh.() -> Unit = { ball(0f, 0f, 0f, 6f, tone(1f), .85f, 10) }
}
