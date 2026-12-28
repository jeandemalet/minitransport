package com.demalet.minitransport

import com.demalet.minitransport.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Nouveautes apres une mise a jour : une version sautee, plusieurs, installation neuve, premiere version avec la fenetre. */
class NewsTest {
    private val all = News.read(File("src/main/assets/nouveautes.json").readText())
    private fun texts(from: String?, to: String) = News.digest(all, from, to).flatMap { it.second }.map { it.texte }

    @Test fun whenToShow() {
        assertNull(News.due(null, "11.17.0", true)); assertEquals("", News.due(null, "11.17.0", false))
        assertEquals("11.16.2", News.due("11.16.2", "11.17.0", false)); assertNull(News.due("11.17.0", "11.17.0", false))
        assertNull(News.due("11.18.0", "11.17.0", false)); assertEquals("9.13.0", News.due("9.13.0", "11.2.0", false))
    }
    @Test fun oneVersion() {
        assertEquals(1, texts("11.16.2", "11.17.0").size); assertEquals(texts("11.16.2", "11.17.0"), texts("", "11.17.0"))
        assertTrue(texts("11.17.0", "11.17.0").isEmpty())
    }
    @Test fun manyVersions() {
        val d = News.digest(all, "9.13.0", "11.17.0"); val l = d.flatMap { it.second }
        assertEquals(News.MOST, l.size); assertTrue(l.any { it.force == 3 })
        assertEquals(listOf("Nouveau", "Amélioré", "Corrigé").filter { n -> d.any { it.first == n } }, d.map { it.first })
        // Rome, Sydney et Rio, annoncees deux fois, ne se disent qu'une ; les villes d'eau retirees, jamais.
        assertEquals(1, l.count { "Sydney" in it.texte }); assertTrue(News.span(all, "9.13.0", "11.17.0").none { e -> e.lignes.any { "Rotterdam" in it.texte } })
        assertTrue(News.span(all, "9.13.0", "10.0.0").any { e -> e.lignes.any { "Rotterdam" in it.texte } })
    }
    @Test fun subjects() { for (f in all) { val s = News.digest(all, f.version, "11.17.0").flatMap { it.second }.mapNotNull { it.sujet }; assertEquals(s.distinct(), s) } }
    @Test fun historyIsSound() {
        assertEquals(all.map { it.version }.distinct().size, all.size)
        all.zipWithNext { a, b -> assertTrue("${a.version} ${b.version}", News.compare(a.version, b.version) > 0 && a.date >= b.date) }
        for (e in all) { assertTrue(e.version, e.lignes.isNotEmpty()); for (l in e.lignes) { assertTrue(l.texte, l.type in News.TYPES.map { it.first } && l.force in 1..3 && l.texte.length <= 135 && l.texte.last() == '.' && '—' !in l.texte)
            l.fin?.let { v -> assertTrue(v, all.any { it.version == v }) } } }
    }
    /** Aucune version ne part sans ses nouveautes. */
    @Test fun thisVersionIsTold() = assertTrue(BuildConfig.VERSION_NAME, all.any { it.version == BuildConfig.VERSION_NAME })
}
