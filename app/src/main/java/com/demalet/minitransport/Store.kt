package com.demalet.minitransport

import android.content.Context
import com.demalet.minitransport.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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

    /** Dernier jeu ouvert a l'accueil : rails ou routes. Chacun a ses records et sa partie en cours. */
    var road: Boolean get() = p.getBoolean("road", false); set(v) = p.edit().putBoolean("road", v).apply()
    private fun key(road: Boolean) = if (road) "road_" else ""
    fun best(city: String, road: Boolean) = p.getInt("best_${key(road)}$city", 0)
    fun record(s: GameState) { if (!s.free && s.delivered > best(s.city, s.road)) p.edit().putInt("best_${key(s.road)}${s.city}", s.delivered).apply() }
    /** Somme des records des deux jeux : c'est elle qui ouvre les villes. */
    fun total() = CITIES.sumOf { best(it.id, false) + best(it.id, true) }
    /** 0 suit le telephone, 1 clair, 2 sombre. */
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()

    fun save(s: GameState) {
        // La partie libre a sa place a elle : elle n'efface pas la partie en cours.
        val k = if (s.free) "free_${key(s.road)}${s.city}" else "${key(s.road)}game"
        if (s.phase == Phase.OVER) p.edit().remove(k).apply() else p.edit().putString(k, json.encodeToString(s)).apply()
    }
    // Le bus a disparu avec la 1.8 : un soir ou il etait propose se rouvre avec un wagon.
    private fun read(k: String): GameState? = p.getString(k, null)?.let { runCatching { json.decodeFromString<GameState>(it.replace("\"BUS\"", "\"WAGON\"")) }.getOrNull() }
    fun loadFree(city: String, road: Boolean) = read("free_${key(road)}$city")
    fun load(road: Boolean) = read("${key(road)}game")

    // Les versions 1.0 a 1.4 demandaient un jeton GitHub : on efface ce qui en resterait.
    init { if (p.contains("token")) p.edit().remove("token").apply() }
}
