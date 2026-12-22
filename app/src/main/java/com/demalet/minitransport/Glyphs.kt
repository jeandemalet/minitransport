package com.demalet.minitransport

import com.demalet.minitransport.core.Place
import com.demalet.minitransport.core.V2
import kotlin.math.*

/** Formes des stations et des voyageurs, d'aire voisine, dans un carre de -1 a 1 environ. */
object Glyphs {
    private fun ring(n: Int, r: Float, from: Float = -90f, k: (Int) -> Float = { 1f }) = (0 until n).map {
        val a = Math.toRadians(from + 360.0 * it / n)
        V2((cos(a) * r * k(it)).toFloat(), (sin(a) * r * k(it)).toFloat())
    }
    private fun p(vararg c: Float) = c.toList().chunked(2).map { V2(it[0], it[1]) }

    private val shapes: Map<Place, List<V2>> = mapOf(
        Place.ROND to ring(48, .94f),
        Place.CARRE to ring(4, 1.2f, -45f),
        Place.TRIANGLE to ring(3, 1.26f).map { V2(it.x, it.y + .2f) },
        Place.LOSANGE to ring(4, 1.2f),
        Place.CROIX to p(-.36f, -1f, .36f, -1f, .36f, -.36f, 1f, -.36f, 1f, .36f, .36f, .36f, .36f, 1f, -.36f, 1f, -.36f, .36f, -1f, .36f, -1f, -.36f, -.36f, -.36f),
        Place.ETOILE to ring(10, 1.22f) { if (it % 2 == 0) 1f else .48f },
        Place.PENTAGONE to ring(5, 1.08f).map { V2(it.x, it.y + .06f) },
        Place.DEMI to (0..24).map { val a = PI * it / 24; V2((cos(a) * 1.1).toFloat(), (sin(a) * 1.1 - .5).toFloat()) },
        Place.QUAI to ring(6, 1.06f, 0f),
    )
    fun of(k: Place) = shapes.getValue(k)
}
