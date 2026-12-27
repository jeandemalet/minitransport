package com.demalet.minitransport.core

import java.time.DayOfWeek
import java.time.LocalDate

/** La regle d'un defi : une seule par partie. gift : ce qu'elle met en avant ; bonus : ce qu'elle offre chaque soir ; reach : paliers des etoiles, plus hauts quand la foule est plus dense. */
enum class Twist(val game: Game, val title: String, val boon: String, val gift: Gift, val bonus: Gift? = null, val reach: Float = 1f, /** Paliers des defis d'avant le 28 decembre 2026 : une etoile gagnee le reste. */ val was: Float = reach) {
    EXPRESS(Game.RAIL, "Grande vitesse", "Des rames bien plus rapides, et bien plus de monde", Gift.SHINKANSEN, reach = 1.3f),
    QUATRE(Game.RAIL, "Quatre lignes", "Jamais une de plus, mais deux locomotives chaque soir", Gift.LIGNE, reach = 2.9f),
    GARES(Game.RAIL, "Grandes gares", "Une grande gare chaque soir, et la foule qui va avec", Gift.POLE, Gift.POLE, reach = 1.35f, was = 1f),
    MOSAIQUE(Game.RAIL, "Mosaïque", "Les formes rares arrivent dès le premier jour", Gift.TERMINAL, reach = 1.6f, was = 1.2f),
    AFFLUENCE(Game.RAIL, "Heure de pointe", "Elle dure toute la journée ; un wagon chaque soir", Gift.WAGON, Gift.WAGON, reach = 1.6f),
    VIADUCS(Game.ROAD, "Tout autoroute", "Une autoroute chaque soir, deux fois moins de rues", Gift.AUTOROUTE, Gift.AUTOROUTE, reach = .97f, was = .72f),
    BOLIDES(Game.ROAD, "Bolides", "Des voitures bien plus rapides, et bien plus de commandes", Gift.ROUTE, reach = 1.35f, was = .9f),
    MANEGE(Game.ROAD, "Manège", "Un rond-point chaque soir", Gift.ROND, Gift.ROND, reach = 1.42f, was = 1.2f),
    PALETTE(Game.ROAD, "Cinq quartiers", "Toutes les couleurs arrivent le premier jour", Gift.ROUTE, reach = 1.14f, was = .9f),
}

/** Defi d'un jour : la date donne le jeu, la ville, la carte et la regle, les memes pour tout le monde. */
class Daily(val date: LocalDate) {
    private val n = date.toEpochDay().toInt()
    /** aaaammjj, pour les sauvegardes. */
    val id = date.year * 10000 + date.monthValue * 100 + date.dayOfMonth
    /** Les deux jeux alternent. Les defis passes gardent le leur ; ceux du jeu des villes d'eau, retire en 11.0, sont devenus l'un des deux autres. */
    private val old = n < TEN
    val game = if (old && n.mod(3) < 2) Game.entries[n.mod(3)] else Game.entries[(if (old) n / 3 else n).mod(2)]
    private val turn = if (old) n / 3 else n / 2
    // Sept est premier avec vingt-deux : toutes les villes passent avant qu'une revienne. Les defis d'avant la 10.0 gardent leur ville.
    // Les routes ont onze villes d'avance sur les rails : jamais la meme deux jours de suite.
    private val away = !old && game == Game.ROAD
    val city = if (old) CITIES.filter { it.id !in FRESH }.let { it[(n * 7).mod(it.size)].id } else CITIES[(turn * 7 + if (away) 11 else 0).mod(CITIES.size)].id
    // Quatre regles pour vingt-deux villes : un cran de plus a chaque tour, sinon une ville n'en verrait que deux.
    val twist = Twist.entries.filter { it.game == game }.let { it[(turn + if (away) turn / CITIES.size else 0).mod(it.size)] }
    val aims get() = goals(game, city, twist, if (old) twist.was else twist.reach)
    fun stars(total: Int) = aims.count { total >= it }
    private val seed = (n * 982_451_653L + 57_885_161L).mod(1_000_000_007L)
    fun start() = Sim.of(game, city, seed, daily = id, twist = twist)

    companion object {
        private val TEN = LocalDate.of(2026, 12, 28).toEpochDay().toInt()
        fun of(id: Int) = Daily(LocalDate.of(id / 10000, id / 100 % 100, id % 100))
        /** Cinq semaines, du lundi au dimanche, la derniere etant celle de ce jour. */
        fun weeks(today: LocalDate): List<LocalDate> = today.with(DayOfWeek.MONDAY).minusWeeks(4).let { m -> List(35) { m.plusDays(it.toLong()) } }
    }
}
