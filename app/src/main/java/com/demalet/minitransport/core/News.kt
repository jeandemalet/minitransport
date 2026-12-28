package com.demalet.minitransport.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Ce qu'une version a change. fin : version ou cette ligne n'est plus vraie ; sujet : un resume n'en garde qu'une par sujet, la plus importante puis la plus recente. */
@Serializable data class NewsLine(val type: String, val force: Int, val texte: String, val sujet: String? = null, val fin: String? = null)
@Serializable data class NewsEdition(val version: String, val date: String, val lignes: List<NewsLine>)

/** Nouveautes entre deux versions : un resume fondu, et le detail version par version. */
object News {
    const val MOST = 8
    val TYPES = listOf("nouveau" to "Nouveau", "ameliore" to "Amélioré", "corrige" to "Corrigé")

    private val json = Json { ignoreUnknownKeys = true }
    fun read(text: String): List<NewsEdition> = json.decodeFromString(text)

    fun compare(a: String, b: String): Int {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }; val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d }
        return 0
    }

    /**
     * Ce qu'il faut montrer au lancement : null, rien ; sinon la version d'avant, vide si on l'ignore.
     * neuf : jamais mise a jour depuis son installation.
     */
    fun due(seen: String?, now: String, neuf: Boolean): String? = when { neuf -> null; seen == null -> ""; compare(seen, now) < 0 -> seen; else -> null }

    /** Versions apres from, jusqu'a to comprise, la plus recente d'abord, sans ce qui n'est plus vrai. from vide : la version installee seule ; null : toutes. */
    fun span(all: List<NewsEdition>, from: String?, to: String): List<NewsEdition> = all
        .filter { compare(it.version, to) <= 0 && when (from) { null -> true; "" -> compare(it.version, to) == 0; else -> compare(it.version, from) > 0 } }
        .sortedWith { a, b -> compare(b.version, a.version) }
        .map { e -> e.copy(lignes = e.lignes.filter { it.fin == null || compare(it.fin, to) > 0 }) }.filter { it.lignes.isNotEmpty() }

    /** Les lignes qui comptent le plus, les plus recentes a importance egale, rangees par type. */
    fun digest(all: List<NewsEdition>, from: String?, to: String, most: Int = MOST): List<Pair<String, List<NewsLine>>> {
        val told = HashSet<String>()
        val best = span(all, from, to).flatMap { it.lignes }.sortedByDescending { it.force }.filter { it.sujet == null || told.add(it.sujet) }.take(most)
        return TYPES.mapNotNull { (k, name) -> best.filter { it.type == k }.takeIf { it.isNotEmpty() }?.let { name to it } }
    }
}
