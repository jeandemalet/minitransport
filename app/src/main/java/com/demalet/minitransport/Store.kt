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

    fun best(city: String) = p.getInt("best_$city", 0)
    fun record(city: String, n: Int) { if (n > best(city)) p.edit().putInt("best_$city", n).apply() }
    /** Somme des records : c'est elle qui ouvre les villes. */
    fun total() = CITIES.sumOf { best(it.id) }
    /** 0 suit le telephone, 1 clair, 2 sombre. */
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()

    fun save(s: GameState?) {
        // La partie libre a sa place a elle : elle n'efface pas la partie en cours.
        if (s?.free == true) { p.edit().putString("free_${s.city}", json.encodeToString(s)).apply(); return }
        if (s == null || s.phase == Phase.OVER) p.edit().remove("game").apply()
        else p.edit().putString("game", json.encodeToString(s)).apply()
    }
    fun loadFree(city: String): GameState? = p.getString("free_$city", null)?.let { runCatching { json.decodeFromString<GameState>(it) }.getOrNull() }
    fun load(): GameState? = p.getString("game", null)?.let { runCatching { json.decodeFromString<GameState>(it) }.getOrNull() }

    // Les versions 1.0 a 1.4 demandaient un jeton GitHub : on efface ce qui en resterait.
    init { if (p.contains("token")) p.edit().remove("token").apply() }
}
