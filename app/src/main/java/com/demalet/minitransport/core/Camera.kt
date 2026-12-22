package com.demalet.minitransport.core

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
    fun sx(p: V2) = w / 2 + (if (upright) cy - p.y else p.x - cx) * scale
    fun sy(p: V2) = h / 2 + oy + (if (upright) p.x - cx else p.y - cy) * scale
    fun world(px: Float, py: Float): V2 {
        val a = (px - w / 2) / scale; val b = (py - h / 2 - oy) / scale
        return if (upright) V2(cx + b, cy - a) else V2(cx + a, cy + b)
    }
    /** Direction du monde vue a l'ecran. */
    fun turn(d: V2) = if (upright) V2(-d.y, d.x) else d
}
