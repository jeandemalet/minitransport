package com.demalet.minitransport.core

/** Les quatre jeux, de haut en bas dans l'accueil. need : voyageurs transportes, tous records additionnes, pour l'ouvrir. */
enum class Game(val need: Int) { RAIL(0), ROAD(60), PORT(200) }

/** Voyageurs pour chacune des trois etoiles d'une ville : les villes difficiles en demandent moins. */
fun goals(game: Game, city: String, twist: Twist? = null): List<Int> {
    val k = (1f - .4f * cities(game).indexOfFirst { it.id == city }.coerceAtLeast(0) / CITIES.lastIndex) * (twist?.reach ?: 1f)
    return when (game) { Game.RAIL -> listOf(120, 340, 780); Game.ROAD -> listOf(150, 420, 950); Game.PORT -> listOf(180, 500, 1100) }.map { (it * k / 10).toInt() * 10 }
}
fun stars(game: Game, city: String, best: Int, twist: Twist? = null) = goals(game, city, twist).count { best >= it }

/**
 * Coins du haut de l'ecran, sous le compteur et sous les boutons : rien n'y pousse. d : ecart au centre, r : part de la
 * carte montree. La camera recule quand la ville grandit, donc un point libre aujourd'hui le reste.
 */
fun masked(d: V2, r: Float): Boolean {
    val k = 840f * r + 70f; val top = -k / 2
    return d.y < top + .2f * k && d.x > .52f * k || d.y < top + .29f * k && d.x < -.78f * k
}
