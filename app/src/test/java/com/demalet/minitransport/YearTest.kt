package com.demalet.minitransport

import com.demalet.minitransport.core.Sim
import com.demalet.minitransport.core.Year
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class YearTest {
    /** Une partie s'ouvre dans la saison du calendrier : neige en decembre, fleurs en avril, rien en juillet, feuilles d'or en octobre. */
    @Test fun opensOnTheCalendar() {
        val winter = Year.at(Year.phase(12, 0f)); val spring = Year.at(Year.phase(4, 0f)); val summer = Year.at(Year.phase(7, 0f)); val fall = Year.at(Year.phase(10, 0f))
        assertTrue("$winter", winter.snow > .95f && winter.bloom == 0f && winter.gold < .05f)
        assertTrue("$spring", spring.bloom > .6f && spring.snow < .05f); assertTrue("$summer", summer.snow == 0f && summer.gold == 0f && summer.bloom < .05f)
        assertTrue("$fall", fall.gold > .3f && fall.snow == 0f)
        assertEquals(Year.phase(12, 0f), Year.phase(2, 0f), 1e-4f)
    }
    /** Dix jours font un an, et rien ne saute, pas meme au passage de l'automne a l'hiver. */
    @Test fun turnsWithoutAJump() {
        assertEquals(Year.phase(1, 0f), Year.phase(1, Sim.DAY * 10), 1e-3f)
        var last = Year.at(0f)
        for (i in 1..4000) { val e = Year.at((i / 1000f).mod(4f))
            for ((a, b) in listOf(e.snow to last.snow, e.gold to last.gold, e.bloom to last.bloom)) { assertTrue("saut en $i : $a $b", abs(a - b) < .012f); assertTrue(a in 0f..1f) }
            last = e }
    }
}
