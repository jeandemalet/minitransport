package com.demalet.minitransport

import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.*
import org.junit.Assert.*
import org.junit.Test

class LandmarkTest {
    private val sizes = (Kit.city { it } + Landmarks.all { it }).map { it.r }

    /** Chaque ville pose son monument, hors de la zone ou naissent stations et maisons. */
    @Test fun everyCityHasItsOwn() {
        assertEquals(Landmarks.count, Landmarks.all { it }.size)
        val first = CITY + sizes.size - Landmarks.count
        for ((c, port) in CITIES.map { it to false } + PORTS.map { it to true }) for (road in if (port) listOf(true) else listOf(false, true)) for (k in listOf(1L, 2L, 4L)) {
            val t = c.terrain(k, if (road && !port) 2 else 0, 0); val e = Relief(t, k, Skyline.of(c.id)); val all = Country(e, t, k, road, Clime.of(c.id), sizes, c.id, -260f, 1860f, -220f, 1120f).grow().plants
            val own = all.filter { it.kind >= first }
            if (Landmarks.of(c.id) < 0) { assertTrue(c.id, own.isEmpty()); continue }
            assertEquals(c.id, 1, own.size); val m = own[0]; if (k == 4L) println("MONUMENT ${c.id} ${if (road) "rues" else "rails"} ${m.p.x.toInt()} ${m.p.y.toInt()} centre ${t.center.x.toInt()} ${t.center.y.toInt()}")
            if (!Landmarks.wet(c.id)) assertTrue("${c.id} trop pres", m.p.x < 60f - m.r - 40f || m.p.y < 70f - m.r - 60f)
            assertTrue("${c.id} hors cadre", m.p.y in 0f..460f && m.p.x > -200f)
        }
    }
    /** Aucun volume vide ni point perdu. */
    @Test fun solids() { for ((i, b) in Landmarks.all { it }.withIndex()) { val m = Mesh().apply(b.make); assertTrue("$i vide", m.size > 300); for (k in 0 until m.count * 3) assertTrue("$i point $k", m.v[k].isFinite() && m.n[k].isFinite() && kotlin.math.abs(m.v[k]) < 170f) } }
}
