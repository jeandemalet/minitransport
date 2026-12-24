package com.demalet.minitransport

import android.content.Context
import com.demalet.minitransport.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max

/** Reglages, records et partie en cours, sur le telephone seulement. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("mini", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var volume: Float get() = p.getFloat("volume", .8f); set(v) = p.edit().putFloat("volume", v).apply()
    var haptics: Boolean get() = p.getBoolean("haptics", true); set(v) = p.edit().putBoolean("haptics", v).apply()
    /** Le doigt deplace la carte, seul le S Pen trace. */
    var penOnly: Boolean get() = p.getBoolean("penOnly", false); set(v) = p.edit().putBoolean("penOnly", v).apply()
    var lessons: Int get() = p.getInt("lessons", 0); set(v) = p.edit().putInt("lessons", v).apply()

    /** Moyens de transport deja apprivoises, un bit chacun. */
    var tips: Int get() = p.getInt("tips", 0); set(v) { if (v != tips) p.edit().putInt("tips", v).apply() }

    /** Dernier jeu ouvert a l'accueil. Chacun a ses records et sa partie en cours. */
    var game: Game get() = Game.entries.getOrElse(p.getInt("mode", if (p.getBoolean("road", false)) 1 else 0)) { Game.RAIL }; set(v) = p.edit().putInt("mode", v.ordinal).apply()
    private fun key(g: Game) = when (g) { Game.RAIL -> ""; Game.ROAD -> "road_"; Game.PORT -> "port_" }
    fun best(city: String, g: Game) = p.getInt("best_${key(g)}$city", 0)
    fun record(s: GameState) { if (!s.free && s.delivered > best(s.city, s.game)) p.edit().putInt("best_${key(s.game)}${s.city}", s.delivered).apply() }
    /** Somme des records de tous les jeux : c'est elle qui ouvre les villes, puis les jeux. Ceux de l'eau et de l'electricite, retires en 6.1, comptent encore. */
    fun total() = Game.entries.sumOf { g -> cities(g).sumOf { best(it.id, g) } } + CITIES.sumOf { p.getInt("best_grid_${it.id}", 0) }
    /** Un jeu deja joue reste ouvert, meme si la regle change. */
    fun opened(g: Game) = total() >= g.need || p.contains("${key(g)}game") || cities(g).any { best(it.id, g) > 0 }
    /** Dernier jeu dont l'ouverture a ete annoncee. */
    var seen: Int get() = p.getInt("seen", 0); set(v) = p.edit().putInt("seen", v).apply()
    /** Partie vue en maquette. */
    var solid: Boolean get() = p.getBoolean("solid", false); set(v) = p.edit().putBoolean("solid", v).apply()
    /** 0 suit le telephone, 1 clair, 2 sombre. */
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()

    fun save(s: GameState) {
        // La partie libre a sa place a elle : elle n'efface pas la partie en cours.
        val k = if (s.free) "free_${key(s.game)}${s.city}" else "${key(s.game)}game"
        if (s.phase == Phase.OVER) p.edit().remove(k).apply() else p.edit().putString(k, json.encodeToString(s)).apply()
    }
    // Le bus a disparu avec la 1.8 : un soir ou il etait propose se rouvre avec un wagon.
    private fun read(k: String): GameState? = p.getString(k, null)?.let { runCatching { json.decodeFromString<GameState>(it.replace("\"BUS\"", "\"WAGON\"")) }.getOrNull() }
        // Avant la 4.0, le port etait un jeu de trains : ses parties ne se reprennent pas, ses records restent.
        // Avant la 6.0, il se jouait avec des ecluses : ses villes ont change.
        ?.takeIf { !it.port && (!it.canal || PORTS.any { c -> c.id == it.city }) }
    fun loadFree(city: String, g: Game) = read("free_${key(g)}$city")
    fun load(g: Game) = read("${key(g)}game")

    // Les versions 1.0 a 1.4 demandaient un jeton GitHub : on efface ce qui en resterait.
    init {
        if (p.contains("token")) p.edit().remove("token").apply()
        // Avant la 6.0, le port avait ses seize villes : leurs records passent aux villes d'eau, rang pour rang.
        val first = CITIES.filter { it.id !in ADDED }; val wet = PORTS.filter { it.id !in ADDED }
        if (DOCKS.any { p.contains("best_port_$it") || p.contains("free_port_$it") }) p.edit().apply {
            DOCKS.forEachIndexed { i, old -> val was = best(old, Game.PORT); if (was > best(wet[i].id, Game.PORT)) putInt("best_port_${wet[i].id}", was); remove("best_port_$old"); remove("free_port_$old") }
        }.apply()
        // Avant la 2.0, les villes etaient imaginaires : records reportes, y compris celui des parties en cours.
        if (FORMER.any { p.contains("best_$it") || p.contains("best_road_$it") } || listOf("game", "road_game").any { k -> p.getString(k, "")!!.let { g -> FORMER.any { "\"$it\"" in g } } }) p.edit().apply {
            for (g in listOf(Game.RAIL, Game.ROAD)) {
                val now = read("${key(g)}game")
                FORMER.forEachIndexed { i, old ->
                    val was = max(best(old, g), if (now?.city == old && !now.free) now.delivered else 0)
                    if (was > best(first[i].id, g)) putInt("best_${key(g)}${first[i].id}", was)
                    remove("best_${key(g)}$old"); remove("free_${key(g)}$old")
                    if (now?.city == old) remove("${key(g)}game")
                }
            }
        }.apply()
    }
}
