package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.math.abs

/** Les quatre jeux, de haut en bas dans l'accueil. need : voyageurs transportes, tous records additionnes, pour l'ouvrir. */
enum class Game(val need: Int) { RAIL(0), ROAD(60), PORT(200), GRID(400) }

/** Voyageurs pour chacune des trois etoiles d'une ville : les villes difficiles en demandent moins. */
fun goals(game: Game, city: String): List<Int> {
    val k = 1f - .4f * cities(game).indexOfFirst { it.id == city }.coerceAtLeast(0) / CITIES.lastIndex
    return when (game) { Game.RAIL -> listOf(120, 320, 650); Game.ROAD -> listOf(150, 420, 950); Game.PORT -> listOf(100, 260, 480); Game.GRID -> listOf(120, 320, 650) }.map { (it * k / 10).toInt() * 10 }
}
fun stars(game: Game, city: String, best: Int) = goals(game, city).count { best >= it }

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

/**
 * Navire : il entre par le chenal, accoste, la grue le vide puis le charge, et il repart.
 * phase : 0 arrive, 1 a quai, 2 repart.
 */
@Serializable
class Ship(
    val id: Int, val dock: Int, val big: Boolean, val cargo: MutableList<Place>, val want: Int,
    var phase: Int = 0, var s: Float = 0f, var v: Float = 0f, var timer: Float = 0f,
    /** Conteneurs d'export deja a bord, et temps passe devant un quai plein. */
    var loaded: Int = 0, var held: Float = 0f,
) {
    @Transient var path: Track? = null
    val half get() = if (big) 88f else 50f
    val beam get() = if (big) 25f else 15f
    /** Place i sur le pont, dans le repere du navire, proue vers +x. */
    fun slot(i: Int): V2 { val rows = if (big) 3 else 2; return V2((if (big) 40f else 16f) - (i / rows) * 19f, (i % rows - (rows - 1) / 2f) * 14.5f) }
    companion object { const val SPEED = 74f; const val ACCEL = 26f }
}
