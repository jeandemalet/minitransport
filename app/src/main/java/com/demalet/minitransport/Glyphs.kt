package com.demalet.minitransport

import com.demalet.minitransport.core.Place
import com.demalet.minitransport.core.V2
import kotlin.math.*

/** Silhouettes des lieux, dans un carre de -1 a 1 : vues sur le toit du batiment et portees par les voyageurs. */
object Glyphs {
    private fun p(vararg c: Float) = c.toList().chunked(2).map { V2(it[0], it[1]) }

    private val shapes: Map<Place, List<V2>> = mapOf(
        Place.MAISON to p(-.95f, -.05f, 0f, -.9f, .38f, -.56f, .38f, -.88f, .64f, -.88f, .64f, -.33f, .95f, -.05f, .7f, -.05f, .7f, .85f, -.7f, .85f, -.7f, -.05f),
        Place.BUREAU to p(-.62f, .92f, -.62f, -.3f, -.12f, -.3f, -.12f, -.95f, .62f, -.72f, .62f, .92f),
        Place.MARCHE to awning(),
        Place.PARC to tree(),
        Place.ECOLE to bell(),
        Place.SOINS to p(-.32f, -.92f, .32f, -.92f, .32f, -.32f, .92f, -.32f, .92f, .32f, .32f, .32f, .32f, .92f, -.32f, .92f, -.32f, .32f, -.92f, .32f, -.92f, -.32f, -.32f, -.32f),
        Place.THEATRE to p(-.95f, -.3f, 0f, -.92f, .95f, -.3f, .95f, -.08f, .7f, -.08f, .7f, .55f, .95f, .55f, .95f, .85f, -.95f, .85f, -.95f, .55f, -.7f, .55f, -.7f, -.08f, -.95f, -.08f),
        Place.STADE to stadium(),
    )

    fun of(k: Place) = shapes.getValue(k)

    /** Boutique : store a festons au-dessus d'une facade percee d'une porte. */
    private fun awning(): List<V2> {
        val out = p(-.78f, -.85f, .78f, -.85f, 1f, -.2f).toMutableList()
        for (i in 1..4) out += V2(1f - .1f * (1 - cos(PI.toFloat() * i / 4)), -.2f + .2f * sin(PI.toFloat() * i / 4))
        out += p(.8f, .88f, .24f, .88f, .24f, .28f, -.24f, .28f, -.24f, .88f, -.8f, .88f, -.8f, -.2f)
        for (i in 1..4) out += V2(-.8f - .1f * (1 - cos(PI.toFloat() * i / 4)), -.2f + .2f * sin(PI.toFloat() * i / 4))
        return out
    }

    private fun tree(): List<V2> {
        val out = ArrayList<V2>()
        for (i in 0..30) {
            val a = 1.85f + (2 * PI.toFloat() - .56f) * i / 30
            val r = .64f + .08f * cos(a * 6)
            out += V2(cos(a) * r, -.28f + sin(a) * r)
        }
        out += V2(.15f, .92f); out += V2(-.15f, .92f)
        return out
    }

    private fun bell(): List<V2> = p(-.14f, -.95f, .14f, -.95f, .14f, -.76f, .46f, -.55f, .58f, -.1f, .62f, .3f, .9f, .6f, .22f, .6f, .16f, .84f, -.16f, .84f, -.22f, .6f, -.9f, .6f, -.62f, .3f, -.58f, -.1f, -.46f, -.55f, -.14f, -.76f)

    private fun stadium(): List<V2> {
        val out = ArrayList<V2>()
        for (i in 0..12) { val a = PI.toFloat() * i / 12; out += V2(.95f * cos(a), .2f + .6f * sin(a)) }
        out += p(-.95f, -.35f, -.8f, -.35f, -.8f, -.85f, -.4f, -.68f, -.7f, -.5f, -.7f, -.1f, .7f, -.1f, .7f, -.85f, 1f, -.68f, .8f, -.5f, .95f, -.35f)
        return out
    }
}
