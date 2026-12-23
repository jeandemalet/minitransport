package com.demalet.minitransport.core

import kotlin.math.abs

/** Les quatre jeux, de haut en bas dans l'accueil. need : voyageurs transportes, tous records additionnes, pour l'ouvrir. */
enum class Game(val need: Int) { RAIL(0), ROAD(60), PORT(200), GRID(400) }

/** Voyageurs pour chacune des trois etoiles d'une ville : les villes difficiles en demandent moins. */
fun goals(game: Game, city: String): List<Int> {
    val k = 1f - .4f * cities(game).indexOfFirst { it.id == city }.coerceAtLeast(0) / CITIES.lastIndex
    return when (game) { Game.RAIL -> listOf(120, 340, 780); Game.ROAD -> listOf(150, 420, 950); Game.PORT -> listOf(100, 280, 580); Game.GRID -> listOf(180, 550, 1400) }.map { (it * k / 10).toInt() * 10 }
}
fun stars(game: Game, city: String, best: Int) = goals(game, city).count { best >= it }

/**
 * Coins du haut de l'ecran, sous le compteur et sous les boutons : rien n'y pousse. d : ecart au centre, r : part de la
 * carte montree. La camera recule quand la ville grandit, donc un point libre aujourd'hui le reste.
 */
fun masked(d: V2, r: Float): Boolean {
    val k = 840f * r + 70f; val top = -k / 2
    return d.y < top + .2f * k && d.x > .52f * k || d.y < top + .29f * k && d.x < -.78f * k
}

/** Rive droite par paliers : les quais s'y posent. sea : 1 si l'eau est dessous, -1 dessus. */
class Shore(/** Debut, fin et hauteur de chaque palier. */ val flats: List<Triple<Float, Float, Float>>, val sea: Int) {
    /** Chenal des navires, au large de tous les paliers. */
    val lane = flats.maxOf { it.third * sea } * sea + sea * 122f
    /** Phares : sur les caps, entre deux paliers, la ou aucun quai ne se pose. */
    fun lights(land: Terrain): List<V2> {
        val caps = flats.zipWithNext { (_, b, y), (a, _, z) -> V2((a + b) / 2, (y + z) / 2 - sea * 24f) }.filter { it.x in 60f..WORLD_W - 60f && !land.water(it, 12f) }
        return if (caps.size < 2) caps else listOf(caps.first(), caps.last())
    }
    fun edge(x: Float) = flats.minBy { (a, b, _) -> if (x in a..b) 0f else minOf(abs(x - a), abs(x - b)) }.third
}
