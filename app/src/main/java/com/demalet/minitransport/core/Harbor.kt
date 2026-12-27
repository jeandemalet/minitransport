package com.demalet.minitransport.core

/** Les deux jeux, de haut en bas dans l'accueil. need : voyageurs transportes, tous records additionnes, pour l'ouvrir. */
enum class Game(val need: Int) { RAIL(0), ROAD(60) }

/** Voyageurs pour chacune des trois etoiles d'une ville : les villes difficiles en demandent moins. */
fun goals(game: Game, city: String, twist: Twist? = null, reach: Float = twist?.reach ?: 1f): List<Int> {
    val k = (1f - .4f * rank(city)) * reach
    return when (game) { Game.RAIL -> listOf(120, 340, 780); Game.ROAD -> listOf(150, 420, 950) }.map { (it * k / 10).toInt() * 10 }
}
/** Les paliers de cette partie : un defi passe garde les siens partout, en jeu comme au calendrier. */
fun GameState.goals() = if (daily > 0) Daily.of(daily).aims else goals(game, city, twist)
fun stars(game: Game, city: String, best: Int, twist: Twist? = null) = goals(game, city, twist).count { best >= it }

/**
 * Coins du haut de l'ecran, sous le compteur et sous les boutons : rien n'y pousse. d : ecart au centre, r : part de la
 * carte montree. La camera recule quand la ville grandit, donc un point libre aujourd'hui le reste.
 */
fun masked(d: V2, r: Float): Boolean {
    val k = 840f * r + 70f; val top = -k / 2
    return d.y < top + .2f * k && d.x > .52f * k || d.y < top + .29f * k && d.x < -.78f * k
}
