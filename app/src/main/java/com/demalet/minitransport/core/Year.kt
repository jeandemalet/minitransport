package com.demalet.minitransport.core

/** Saison d'une ville. snow : neige au sol ; gold : feuilles d'automne ; bloom : fleurs de printemps ; chacune de 0 a 1. */
data class Season(val snow: Float, val gold: Float, val bloom: Float) {
    fun scaled(s: Float, g: Float, b: Float) = Season(snow * s, gold * g, bloom * b)
    companion object { val NONE = Season(0f, 0f, 0f) }
}

/** Villes de l'autre hemisphere : les saisons y sont a l'envers. */
val AUSTRAL = setOf("sydney")

/** L'annee avance avec la partie : une saison tous les deux jours et demi de jeu, a partir de celle du calendrier. */
object Year {
    private const val SPAN = 2.5f * Sim.DAY
    /** Saison en cours, de 0 a 4 : l'hiver tient de 0 a 1, puis le printemps, l'ete, l'automne. Une partie s'ouvre au debut de la sienne. */
    fun phase(month: Int, time: Float) = (month % 12 / 3 + .2f + time / SPAN).mod(4f)
    private fun ease(a: Float, b: Float, x: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    /** Monte de a a b, tient, puis redescend de c a d, sur une annee de quatre saisons. */
    private fun swell(p: Float, a: Float, b: Float, c: Float, d: Float) = maxOf(ease(a, b, p) - ease(c, d, p), ease(a, b, p + 4f) - ease(c, d, p + 4f), 0f)
    fun at(phase: Float) = Season(swell(phase, 3.86f, 4.14f, 4.86f, 5.1f), swell(phase, 2.9f, 3.34f, 3.84f, 4.08f), swell(phase, .98f, 1.26f, 1.76f, 2.06f))
}
