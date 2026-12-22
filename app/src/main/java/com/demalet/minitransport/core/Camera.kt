package com.demalet.minitransport.core

import kotlin.math.cos
import kotlin.math.sin

/**
 * Vue de dessus : un centre et une echelle en pixels par unite de monde.
 * Telephone debout, la carte pivote d'un quart de tour : la meme partie remplit les deux formats.
 */
class Camera {
    var cx = 800f
    var cy = 450f
    var scale = 1f
    var w = 1f
    var h = 1f
    /** Decalage vertical en pixels, pour centrer la carte entre l'en-tete et la legende. */
    var oy = 0f
    var upright = false
    /** Inclinaison de la prise de vue : 0 a la verticale, le plan ; TILT, la maquette. */
    var tilt = 0f
    /** Recul, en unites de carte : une longue focale, comme sur les photos de maquettes. */
    val far get() = 2.3f * h / scale
    private fun across(p: V2) = if (upright) cy - p.y else p.x - cx
    private fun toward(p: V2) = if (upright) p.x - cx else p.y - cy
    /** Agrandissement en un point du sol : plus fort pres de l'objectif. */
    private fun near(b: Float) = if (tilt == 0f) scale else scale * far / (far - b * sin(tilt))
    fun sx(p: V2) = w / 2 + across(p) * near(toward(p))
    fun sy(p: V2) = toward(p).let { b -> h / 2 + oy + b * cos(tilt) * near(b) }
    fun world(px: Float, py: Float): V2 {
        val y = py - h / 2 - oy; val f = scale * far
        val b = if (tilt == 0f) y / scale else y * far / (f * cos(tilt) + y * sin(tilt)).coerceAtLeast(f * .2f)
        val a = (px - w / 2) / near(b)
        return if (upright) V2(cx + b, cy - a) else V2(cx + a, cy + b)
    }
    /** Direction du monde vue a l'ecran. */
    fun turn(d: V2) = if (upright) V2(-d.y, d.x) else d
    companion object { const val TILT = .72f }
}
