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
    /** Teintes ecartees, pour les yeux daltoniens. */
    var apart: Boolean get() = p.getBoolean("apart", false); set(v) = p.edit().putBoolean("apart", v).apply()
    /** Derniere version dont les nouveautes ont ete vues ; null avant la 11.17. */
    var news: String? get() = p.getString("news", null); set(v) = p.edit().putString("news", v).apply()
    var lessons: Int get() = p.getInt("lessons", 0); set(v) = p.edit().putInt("lessons", v).apply()

    /** Moyens de transport deja apprivoises, un bit chacun. */
    var tips: Int get() = p.getInt("tips", 0); set(v) { if (v != tips) p.edit().putInt("tips", v).apply() }

    /** Dernier jeu ouvert a l'accueil. Chacun a ses records et sa partie en cours. */
    var game: Game get() = Game.entries.getOrElse(p.getInt("mode", if (p.getBoolean("road", false)) 1 else 0)) { Game.RAIL }; set(v) = p.edit().putInt("mode", v.ordinal).apply()
    private fun key(g: Game) = when (g) { Game.RAIL -> ""; Game.ROAD -> "road_" }
    fun best(city: String, g: Game, hard: Boolean = false) = p.getInt("best_${if (hard) "expert_" else ""}${key(g)}$city", 0)
    /** Mode expert : ouvert dans une ville par sa deuxieme etoile, et retenu ville par ville. */
    fun expert(g: Game, city: String) = stars(g, city, best(city, g)) >= 2
    fun hard(g: Game, city: String) = expert(g, city) && p.getBoolean("expert_${g.name}_$city", false)
    fun hard(g: Game, city: String, on: Boolean) = p.edit().putBoolean("expert_${g.name}_$city", on).apply()
    /** Exploit d'une ville : annonce des la premiere etoile, et l'insigne une fois gagne. */
    fun badge(g: Game, city: String) = p.getBoolean("badge_${g.name}_$city", false)
    fun honor(g: Game, city: String) = p.edit().putBoolean("badge_${g.name}_$city", true).apply()
    fun dared(g: Game, city: String) = badge(g, city) || max(best(city, g), best(city, g, true)) >= goals(g, city)[0]
    /** Le mode expert a deja ete annonce. */
    var expertSeen: Boolean get() = p.getBoolean("expertSeen", false); set(v) = p.edit().putBoolean("expertSeen", v).apply()
    /** Defi d'un jour : son meilleur compte, ou -1 s'il n'a jamais ete joue. */
    fun best(day: Daily) = p.getInt("day_${day.id}", -1)
    fun best(s: GameState) = if (s.daily > 0) best(Daily.of(s.daily)) else best(s.city, s.game, s.hard)
    /** Jours de defi joues de suite, jusqu'a aujourd'hui ou hier. */
    fun streak(today: java.time.LocalDate): Int { var d = today; if (best(Daily(d)) < 0) d = d.minusDays(1); var n = 0; while (best(Daily(d)) >= 0) { n++; d = d.minusDays(1) }; return n }
    fun record(s: GameState) { if (s.daily > 0) { if (s.delivered > max(0, best(s))) p.edit().putInt("day_${s.daily}", s.delivered).apply() } else if (!s.free && s.delivered > best(s)) p.edit().putInt("best_${if (s.hard) "expert_" else ""}${key(s.game)}${s.city}", s.delivered).apply() }
    /** Somme des records de tous les jeux : c'est elle qui ouvre les villes, puis les jeux. Ceux des jeux retires, l'eau et l'electricite (6.1) puis les villes d'eau (11.0), comptent encore. */
    fun total() = Game.entries.sumOf { g -> CITIES.sumOf { best(it.id, g) } } + gone
    private val gone by lazy { p.all.entries.sumOf { (k, v) -> if (k.startsWith("best_grid_") || k.startsWith("best_port_")) v as? Int ?: 0 else 0 } }
    /** Un jeu deja joue reste ouvert, meme si la regle change. */
    /** Tout premiers pas : l'accueil ne montre que la ville et « Jouer ». */
    val novice get() = total() < 60 && !opened(Game.ROAD)
    fun opened(g: Game) = total() >= g.need || last(g) != null || CITIES.any { best(it.id, g) > 0 }
    /** Ville arrivee avec une mise a jour, ouverte et jamais jouee : une pastille doree la signale. */
    fun fresh(g: Game, city: String) = city in FRESH && best(city, g) == 0 && !has(g, city) && opened(g) && total() >= CITIES.first { it.id == city }.unlock
    /** Total des records deja annonce : ce qu'il a ouvert depuis se dit en fin de partie. */
    var told: Int get() = p.getInt("told", -1); set(v) = p.edit().putInt("told", v).apply()
    /** Dernier jeu dont l'ouverture a ete annoncee. */
    /** Materiel deja choisi un soir : il ne s'explique plus. */
    var met: Int get() = p.getInt("met", 0); set(v) = p.edit().putInt("met", v).apply()
    var seen: Int get() = p.getInt("seen", 0); set(v) = p.edit().putInt("seen", v).apply()
    /** Partie vue en maquette. */
    /** Maquette a l'ecran : reste vrai si l'application est morte avec elle. */
    var deep: Boolean get() = p.getBoolean("deep", false); set(v) = p.edit().putBoolean("deep", v).apply()
    var solid: Boolean get() = p.getBoolean("solid", false); set(v) = p.edit().putBoolean("solid", v).apply()
    /** 0 suit le telephone, 1 clair, 2 sombre. */
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()

    /** Une partie par ville et par jeu, chacune dans son fichier ; a part, la partie libre et celle du record. */
    private val dir = java.io.File(context.filesDir, "parties").apply { mkdirs() }
    private fun file(g: Game, city: String, tag: String = "") = java.io.File(dir, "${g.name.lowercase()}_$city$tag.json")
    private fun write(f: java.io.File, s: GameState) = write(f, json.encodeToString(s))
    /** Appele une fois si le telephone n'a plus la place d'ecrire. */
    @Volatile var full: (() -> Unit)? = null
    private fun write(f: java.io.File, text: String): Boolean { val ok = runCatching { val t = java.io.File(dir, f.name + ".tmp"); java.io.FileOutputStream(t).use { o -> o.write(text.toByteArray()); o.fd.sync() }; t.renameTo(f) }.getOrDefault(false); if (!ok) full?.let { full = null; it() }; return ok }
    private fun place(s: GameState) = if (s.daily > 0) challenge(s.daily) else file(s.game, s.city, if (s.free) FREE else if (s.hard) HARD else "")
    private val lock = Any(); @Volatile private var turn = 0
    /** Sauvegarde en cours de partie, ecrite hors du fil de l'image ; une sauvegarde plus recente l'annule. */
    fun jot(s: GameState) { val f = place(s); val text = json.encodeToString(s); val mine = synchronized(lock) { ++turn }; val eve = s.day.takeIf { s.phase == Phase.CHOICE && lucky(s) }; scribe.execute { synchronized(lock) { if (turn == mine) { if (write(f, text) && lucky(s)) lost(f).delete() }; eve?.let { dusk(f, it, text) } } }
        if (!s.free && s.daily == 0 && last(s.game) != s.city) p.edit().putString("last_${s.game.name}", s.city).apply() }
    /** Vrai si la partie est bien sur le disque. */
    fun save(s: GameState): Boolean {
        val f = place(s); var kept = false
        synchronized(lock) { turn++; if (s.phase == Phase.OVER) { if (past(s) == null || write(lost(f), s)) kept = f.delete() } else { val text = json.encodeToString(s); kept = write(f, text); if (kept && s.daily == 0 && !s.free && !s.hard) lost(f).delete(); if (s.phase == Phase.CHOICE && lucky(s)) dusk(f, s.day, text) } }
        if (!s.free && s.daily == 0) p.edit().putString("last_${s.game.name}", s.city).apply()
        return kept
    }
    // Seconde chance : les quatre derniers soirs d'une partie restent, une seule fois, pour repartir de l'un d'eux.
    private fun lucky(s: GameState) = !s.free && !s.hard && !s.again && s.daily == 0
    private fun lost(game: java.io.File) = java.io.File(dir, game.nameWithoutExtension + LOST + ".json")
    /** Derniere partie perdue dans cette ville, tant qu'aucune autre n'y a commence : elle peut encore repartir d'un soir. */
    fun lost(g: Game, city: String): Pair<GameState, Int>? = lost(file(g, city)).takeIf { it.exists() }?.let(::read)?.let { s -> past(s)?.let { s to it } }
    private fun dusks(game: java.io.File): Map<Int, java.io.File> { val head = game.nameWithoutExtension + DUSK; return dir.listFiles { f -> f.name.startsWith(head) && f.name.endsWith(".json") }?.associateBy { it.nameWithoutExtension.removePrefix(head).toIntOrNull() ?: -1 }.orEmpty() }
    private fun dusk(game: java.io.File, day: Int, text: String) { for ((d, f) in dusks(game)) if (d !in day - 3..day) f.delete(); write(java.io.File(dir, game.nameWithoutExtension + DUSK + day + ".json"), text) }
    /** Soir d'ou repartir apres une defaite : le dernier qui laisse le temps de corriger ce qui a manque. */
    fun past(s: GameState): Int? {
        if (!lucky(s)) return null
        val left = dusks(place(s)).keys.filter { it in 1..s.day }.associateWith { s.time / Sim.DAY - it }
        return left.filter { it.value >= .7f }.keys.maxOrNull() ?: left.filter { it.value >= .3f }.keys.maxOrNull()
    }
    fun rewind(s: GameState, day: Int): GameState? {
        // Un soir illisible laisse sa place au precedent ; rien ne s'efface avant que la reprise soit ecrite.
        val all = dusks(place(s)); var kept = true; val old = eve(place(s), day)?.also { it.again = true; it.omen = s.fatal; kept = save(it) }
        if (kept) all.values.forEach { it.delete() }; if (old == null) lost(place(s)).delete()
        return old
    }
    /** Le soir lisible le plus recent, jusqu'au jour dit. */
    private fun eve(game: java.io.File, day: Int = Int.MAX_VALUE) = dusks(game).filterKeys { it in 1..day }.toSortedMap(reverseOrder()).values.firstNotNullOfOrNull(::read)
    /** Fin de partie : si c'est la meilleure de cette ville, on garde de quoi la revoir. */
    fun keep(s: GameState) { if (!s.free && s.delivered > 0 && s.delivered >= best(s)) write(if (s.daily > 0) challenge(s.daily, TOP) else file(s.game, s.city, if (s.hard) HARD + TOP else TOP), s) }
    private fun challenge(day: Int, tag: String = "") = java.io.File(dir, "defi_$day$tag.json")
    // Un defi commence avant que son jour ne change de ville ou de regle ne se reprend pas.
    private fun same(d: Daily, s: GameState) = s.city == d.city && s.twist == d.twist
    fun load(d: Daily) = read(challenge(d.id))?.takeIf { same(d, it) }
    fun has(d: Daily) = challenge(d.id).exists() && load(d) != null
    fun top(d: Daily) = read(challenge(d.id, TOP))?.takeIf { same(d, it) }
    fun hasTop(d: Daily) = challenge(d.id, TOP).exists()
    /** Les defis de plus de cinq semaines ne se rejouent plus : leurs parties s'effacent, leurs scores restent. */
    fun tidy(today: java.time.LocalDate) { val old = Daily(today.minusDays(35)).id; dir.listFiles { f -> f.name.startsWith("defi_") }?.forEach { f -> if ((f.name.removePrefix("defi_").take(8).toIntOrNull() ?: 0) < old) f.delete() } }
    // Le bus a disparu avec la 1.8 : un soir ou il etait propose se rouvre avec un wagon.
    private fun read(t: String?): GameState? = t?.let { runCatching { json.decodeFromString<GameState>(it.replace("\"BUS\"", "\"WAGON\"")) }.getOrNull() }
        // Les parties d'un jeu retire ne se reprennent pas.
        ?.takeIf { CITIES.any { c -> c.id == it.city } }
    private fun read(f: java.io.File) = if (f.exists()) runCatching { f.readText() }.getOrNull()?.let { t -> read(t).also { if (it == null) f.renameTo(java.io.File(dir, f.name + ".abime")) } } else null
    fun freed(s: GameState) = runCatching { Sim.freed(s, json) }.getOrNull()
    fun hasFree(city: String, g: Game) = file(g, city, FREE).exists()
    fun loadFree(city: String, g: Game) = read(file(g, city, FREE))
    private fun tag(hard: Boolean) = if (hard) HARD else ""
    fun load(g: Game, city: String, hard: Boolean = false): GameState? { val f = file(g, city, tag(hard)); val had = f.exists(); return read(f) ?: if (!had) null else eve(f)?.also { s -> synchronized(lock) { if (!f.exists()) write(f, s) } } }
    /** Change des qu'une des parties que montre le fond d'ecran est ecrite. */
    fun stamp(g: Game, city: String, hard: Boolean) = listOf(tag(hard), FREE, tag(hard) + TOP).joinToString("|", "$g $city $hard ") { t -> file(g, city, t).let { "${it.lastModified()} ${it.length()}" } }
    fun has(g: Game, city: String, hard: Boolean = false) = file(g, city, tag(hard)).exists()
    fun top(g: Game, city: String, hard: Boolean = false) = read(file(g, city, tag(hard) + TOP))
    fun hasTop(g: Game, city: String, hard: Boolean = false) = file(g, city, tag(hard) + TOP).exists()
    /** La partie a battre : la meilleure deja finie dans cette ville, ou ce jour de defi. */
    fun rival(s: GameState) = if (s.free) null else (if (s.daily > 0) top(Daily.of(s.daily)) else top(s.game, s.city, s.hard))?.takeIf { it.delivered >= best(s) }?.let(::Rival)
    /** Derniere ville jouee de ce jeu. */
    fun last(g: Game): String? = p.getString("last_${g.name}", null)

    // Les versions 1.0 a 1.4 demandaient un jeton GitHub : on efface ce qui en resterait.
    init {
        if (p.contains("token")) p.edit().remove("token").apply()
        // Jeu des villes d'eau, retire en 11.0 : ses parties s'effacent, defis compris.
        if (!p.getBoolean("dry", false)) { dir.listFiles()?.forEach { f -> if (f.name.startsWith("port_") || f.name.startsWith("defi_") && read(f) == null) f.delete() }; p.edit().putBoolean("dry", true).remove("last_PORT").remove("tips_port").apply() }
        val first = CITIES.filter { it.id !in ADDED }
        // Avant la 2.0, les villes etaient imaginaires : records reportes, y compris celui des parties en cours.
        if (FORMER.any { p.contains("best_$it") || p.contains("best_road_$it") } || listOf("game", "road_game").any { k -> p.getString(k, "")!!.let { g -> FORMER.any { "\"$it\"" in g } } }) p.edit().apply {
            for (g in listOf(Game.RAIL, Game.ROAD)) {
                val now = read(p.getString("${key(g)}game", null))
                FORMER.forEachIndexed { i, old ->
                    val was = max(best(old, g), if (now?.city == old && !now.free) now.delivered else 0)
                    if (was > best(first[i].id, g)) putInt("best_${key(g)}${first[i].id}", was)
                    remove("best_${key(g)}$old"); remove("free_${key(g)}$old")
                    if (now?.city == old) remove("${key(g)}game")
                }
            }
        }.apply()
        // Avant la 8.1, une seule partie par jeu, dans les reglages.
        for ((k, v) in p.all) if (v is String && (k.endsWith("game") || "free_" in k)) { if ("grid_" !in k) read(v)?.let(::save); p.edit().remove(k).apply() }
    }
    private companion object { const val FREE = "_libre"; const val HARD = "_expert"; const val TOP = "_record"; const val DUSK = "_soir"; const val LOST = "_perdu"; val scribe: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "sauvegarde").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } } }
}
