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
    var upright = false; set(v) { if (field != v) { field = v; aim() } }
    /** Inclinaison de la prise de vue : 0 a la verticale, le plan ; TILT, la maquette. */
    var tilt = 0f
    /** Rotation autour de la verticale, en radians. */
    var yaw = 0f; set(v) { if (field != v) { field = v; aim() } }
    /** Cosinus et sinus du cap : chaque point projete s'en sert, ils ne sont refaits que si la vue tourne. */
    private var ca = 1f; private var sa = 0f
    private fun aim() { if (yaw == 0f) { ca = if (upright) 0f else 1f; sa = if (upright) -1f else 0f } else { ca = cos(angle); sa = sin(angle) } }
    /** Hauteur du sol, en unites de carte ; absente sur le plan. */
    var rise: ((V2) -> Float)? = null
    /** Recul, en unites de carte : une longue focale, comme sur les photos de maquettes. */
    var reach = REACH
    val far get() = reach * h / scale
    /** Direction de la carte qui part vers la droite de l'ecran, et celle qui vient vers le bas. */
    val angle get() = yaw - if (upright) PI.toFloat() / 2 else 0f
    private fun height(p: V2) = if (tilt == 0f) 0f else rise?.invoke(p) ?: 0f
    /** Agrandissement en un point : plus fort pres de l'objectif. */
    private fun near(b: Float, y: Float) = if (tilt == 0f) scale else scale * far / (far - b * sin(tilt) - y * cos(tilt))
    /** up : hauteur au-dessus du sol, pour ce qui court sur un ouvrage. */
    fun sx(p: V2, up: Float = 0f): Float { val x = p.x - cx; val y = p.y - cy; val a = x * ca + y * sa; return w / 2 + a * (if (tilt == 0f) scale else near(-x * sa + y * ca, height(p) + up)) }
    fun sy(p: V2, up: Float = 0f): Float {
        val b = -(p.x - cx) * sa + (p.y - cy) * ca; if (tilt == 0f) return h / 2 + oy + b * scale
        val y = height(p) + up; return h / 2 + oy + (b * cos(tilt) - y * sin(tilt)) * near(b, y)
    }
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
    /** Devant l'objectif ; de tres pres, un point passe derriere lui. */
    fun ahead(p: V2) = tilt == 0f || far - (-(p.x - cx) * sa + (p.y - cy) * ca) * sin(tilt) - height(p) * cos(tilt) > far * .12f
    /** Direction du monde vue a l'ecran. */
    fun turn(d: V2) = V2(d.x * ca + d.y * sa, -d.x * sa + d.y * ca)
    /** Plus forte inclinaison d'ou l'on voit encore le centre de la carte : la camera passe au-dessus des montagnes. */
    fun over(): Float {
        val r = rise ?: return MOST; var t = MOST; val dx = -sin(angle); val dy = cos(angle)
        while (t > TILT) {
            val a = far * sin(t); val b = far * cos(t)
            if ((1..6).none { val k = it / 6f; r(V2(cx + dx * a * k, cy + dy * a * k)) > b * k - 12f }) break
            t -= .03f
        }
        return t
    }
    companion object { const val REACH = 2.3f; const val TILT = .72f; const val LEAST = .12f; const val MOST = 1.22f }
}
