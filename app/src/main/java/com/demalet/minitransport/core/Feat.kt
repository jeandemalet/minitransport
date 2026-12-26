package com.demalet.minitransport.core

/**
 * Un exploit par ville et par jeu : porter assez de voyageurs en se passant d'une facilite. Il se tente dans une partie
 * ordinaire, sans rien changer aux regles, et laisse un insigne a la ville. Il s'annonce une fois la premiere etoile gagnee.
 * reach : compte a atteindre, en part de la deuxieme etoile ; bare : il faut s'en passer tout a fait.
 */
enum class Feat(val game: Game, val title: String, val reach: Float, val bare: Boolean = true) {
    TRIO(Game.RAIL, "Trois lignes au plus", 1.8f, false),
    LEGER(Game.RAIL, "Sans wagon", 1.8f),
    RONDE(Game.RAIL, "Que des lignes en boucle", 1.6f, false),
    TERRE(Game.RAIL, "Sans avion", 2f),
    SEREIN(Game.RAIL, "Sans une seule alerte", .8f),
    RUES(Game.ROAD, "Sans autoroute", 1.3f),
    FLUIDE(Game.ROAD, "Sans feu ni rond-point", 1.4f),
    CALME(Game.ROAD, "Sans une seule alerte", .9f),
    RAMES(Game.PORT, "Sans vaporetto", .55f),
    PAISIBLE(Game.PORT, "Sans une seule alerte", .4f),
    RIVES(Game.PORT, "Sans ponton", 1.3f);

    /** La facilite est en service en ce moment. */
    fun broken(s: Sim): Boolean = s.state.run {
        when (this@Feat) {
            TRIO -> network.count { it.stops.size > 1 } > 3
            LEGER -> fleet.any { it.wagons > 0 && it.line < TRAMS }
            RONDE -> network.any { it.id < TRAMS && it.stops.size > 2 && !it.loop }
            TERRE -> stations.any { it.air }
            RUES -> highways.isNotEmpty()
            FLUIDE -> lights.isNotEmpty() || rounds.isNotEmpty()
            RAMES -> vapos.any { it.big }
            RIVES -> piers.isNotEmpty()
            SEREIN, CALME, PAISIBLE -> s.danger() > .02f
        }
    }

    companion object {
        /** Secondes de jeu accordees en tout pour se reprendre, avant que l'exploit ne soit perdu. */
        const val GRACE = 5f
        // Le Ring de Berlin, la Circle line, la boucle d'Osaka et la Yamanote tournent vraiment en rond.
        private val RAILS = mapOf("paris" to TRIO, "bordeaux" to LEGER, "lyon" to TERRE, "londres" to RONDE, "geneve" to SEREIN, "budapest" to TRIO, "montreal" to LEGER, "berlin" to RONDE, "lasvegas" to SEREIN,
            "newyork" to TERRE, "jaipur" to RONDE, "lecaire" to TRIO, "bangkok" to LEGER, "sanfrancisco" to TERRE, "osaka" to RONDE, "petersbourg" to SEREIN, "istanbul" to TRIO, "tokyo" to RONDE, "hongkong" to LEGER, "rome" to RONDE, "sydney" to SEREIN, "rio" to TRIO)
        fun of(game: Game, city: String): Feat {
            if (game == Game.RAIL) RAILS[city]?.let { return it }
            val mine = entries.filter { it.game == game }
            if (city in FRESH) return mine[city.sumOf { it.code } % mine.size]
            return mine[cities(game).filter { it.id !in FRESH }.indexOfFirst { it.id == city }.coerceAtLeast(0) % mine.size]
        }
        fun goal(game: Game, city: String) = (goals(game, city)[1] * of(game, city).reach / 10).toInt() * 10
    }
}
