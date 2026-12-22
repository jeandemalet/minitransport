package com.demalet.minitransport.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Vue de dessus : un centre et une echelle en pixels par unite de monde.
 * Telephone debout, la carte pivote d'un quart de tour : la meme partie remplit les deux formats.
 * En maquette, la camera se penche (tilt) et tourne (yaw) autour du centre ; le sol peut avoir du relief (rise).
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
    /** Rotation autour de la verticale, en radians. */
    var yaw = 0f
    /** Hauteur du sol, en unites de carte ; absente sur le plan. */
    var rise: ((V2) -> Float)? = null
    /** Recul, en unites de carte : une longue focale, comme sur les photos de maquettes. */
    val far get() = 2.3f * h / scale
    /** Direction de la carte qui part vers la droite de l'ecran, et celle qui vient vers le bas. */
    val angle get() = yaw - if (upright) PI.toFloat() / 2 else 0f
    private fun height(p: V2) = if (tilt == 0f) 0f else rise?.invoke(p) ?: 0f
    /** Agrandissement en un point : plus fort pres de l'objectif. */
    private fun near(b: Float, y: Float) = if (tilt == 0f) scale else scale * far / (far - b * sin(tilt) - y * cos(tilt))
    fun sx(p: V2): Float { val a = turn(V2(p.x - cx, p.y - cy)); return w / 2 + a.x * near(a.y, height(p)) }
    fun sy(p: V2): Float { val b = turn(V2(p.x - cx, p.y - cy)).y; val y = height(p); return h / 2 + oy + (b * cos(tilt) - y * sin(tilt)) * near(b, y) }
    /** Point de la carte sous un point de l'ecran. */
    fun world(px: Float, py: Float): V2 {
        var p = level(px, py, 0f)
        if (tilt != 0f && rise != null) repeat(9) { p = level(px, py, height(p)) }
        return p
    }
    private fun level(px: Float, py: Float, y: Float): V2 {
        val v = py - h / 2 - oy; val f = scale * far
        val b = if (tilt == 0f) v / scale else (v * (far - y * cos(tilt)) + f * y * sin(tilt)) / (f * cos(tilt) + v * sin(tilt)).coerceAtLeast(f * .12f)
        val a = (px - w / 2) / near(b, y)
        val c = cos(angle); val s = sin(angle)
        return V2(cx + a * c - b * s, cy + a * s + b * c)
    }
    /** Direction du monde vue a l'ecran. */
    fun turn(d: V2): V2 {
        if (yaw == 0f) return if (upright) V2(-d.y, d.x) else d
        val c = cos(angle); val s = sin(angle)
        return V2(d.x * c + d.y * s, -d.x * s + d.y * c)
    }
    companion object { const val TILT = .72f; const val LEAST = .12f; const val MOST = 1.06f }
}
