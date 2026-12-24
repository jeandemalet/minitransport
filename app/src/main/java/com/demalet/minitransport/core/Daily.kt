package com.demalet.minitransport.core

import java.time.DayOfWeek
import java.time.LocalDate

/** La regle d'un defi : une seule par partie. gift : ce qu'elle met en avant ; bonus : ce qu'elle offre chaque soir. */
enum class Twist(val game: Game, val title: String, val boon: String, val gift: Gift, val bonus: Gift? = null) {
    EXPRESS(Game.RAIL, "Grande vitesse", "Des rames bien plus rapides, et bien plus de monde", Gift.SHINKANSEN),
    QUATRE(Game.RAIL, "Quatre lignes", "Jamais une de plus, mais deux locomotives chaque soir", Gift.LIGNE),
    GARES(Game.RAIL, "Grandes gares", "Une grande gare chaque soir, et la foule qui va avec", Gift.POLE, Gift.POLE),
    MOSAIQUE(Game.RAIL, "Mosaïque", "Les formes rares arrivent dès le premier jour", Gift.TERMINAL),
    AFFLUENCE(Game.RAIL, "Heure de pointe", "Elle dure toute la journée ; un wagon chaque soir", Gift.WAGON, Gift.WAGON),
    VIADUCS(Game.ROAD, "Tout autoroute", "Une autoroute chaque soir, deux fois moins de rues", Gift.AUTOROUTE, Gift.AUTOROUTE),
    BOLIDES(Game.ROAD, "Bolides", "Des voitures bien plus rapides, et bien plus de commandes", Gift.ROUTE),
    MANEGE(Game.ROAD, "Manège", "Un rond-point chaque soir, jamais de feu", Gift.ROND, Gift.ROND),
    PALETTE(Game.ROAD, "Cinq quartiers", "Toutes les couleurs arrivent le premier jour", Gift.FEU),
    TORRENT(Game.PORT, "Grandes eaux", "L'eau qui court porte bien plus fort", Gift.ROUTE),
    ABORD(Game.PORT, "Tous à bord", "Un vaporetto chaque soir, deux fois moins de canaux", Gift.VAPORETTO, Gift.VAPORETTO),
    CARNAVAL(Game.PORT, "Carnaval", "La fête revient deux fois plus vite", Gift.PONTON),
}

/** Defi d'un jour : la date donne le jeu, la ville, la carte et la regle, les memes pour tout le monde. */
class Daily(val date: LocalDate) {
    private val n = date.toEpochDay().toInt()
    /** aaaammjj, pour les sauvegardes. */
    val id = date.year * 10000 + date.monthValue * 100 + date.dayOfMonth
    val game = Game.entries[n.mod(3)]
    // Sept est premier avec dix-neuf : toutes les villes passent avant qu'une revienne.
    val city = cities(game).let { it[(n * 7).mod(it.size)].id }
    val twist = Twist.entries.filter { it.game == game }.let { it[(n / 3).mod(it.size)] }
    private val seed = (n * 982_451_653L + 57_885_161L).mod(1_000_000_007L)
    fun start() = Sim.of(game, city, seed, daily = id, twist = twist)

    companion object {
        fun of(id: Int) = Daily(LocalDate.of(id / 10000, id / 100 % 100, id % 100))
        /** Cinq semaines, du lundi au dimanche, la derniere etant celle de ce jour. */
        fun weeks(today: LocalDate): List<LocalDate> = today.with(DayOfWeek.MONDAY).minusWeeks(4).let { m -> List(35) { m.plusDays(it.toLong()) } }
    }
}
