package com.demalet.minitransport.core

/** Vue de dessus : un centre et une echelle en pixels par unite de monde. */
class Camera {
    var cx = 800f
    var cy = 450f
    var scale = 1f
    var w = 1f
    var h = 1f
    fun sx(x: Float) = w / 2 + (x - cx) * scale
    fun sy(y: Float) = h / 2 + (y - cy) * scale
    fun world(px: Float, py: Float) = V2(cx + (px - w / 2) / scale, cy + (py - h / 2) / scale)
}
