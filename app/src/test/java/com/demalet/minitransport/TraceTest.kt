package com.demalet.minitransport

import com.demalet.minitransport.core.*
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Outil : ecrit le dessin des rues des villes jouees, a regarder sans emulateur. TRACE=motif. */
class TraceTest {
    @Test fun streets() {
        val pick = System.getenv("TRACE"); assumeTrue(pick != null); val json = Json { ignoreUnknownKeys = true }; File("build/trace").mkdirs()
        fun List<V2>.out() = joinToString(",", "[", "]") { "[${it.x},${it.y}]" }
        fun List<List<V2>>.all() = joinToString(",", "[", "]") { it.out() }
        for (f in File("build/atlas").listFiles()!!.filter { it.name.startsWith("road_") && Regex(pick!!) in it.name }) {
            val s = Sim(json.decodeFromString<GameState>(f.readText()))
            val w = Streets(s.state.roads.map { val (a, b) = Cell.ends(it); Streets.Edge(a, b) } + s.state.highways.map { val (a, b) = Cell.ends(it); Streets.Edge(a, b, fast = true) }, s.net.homes, s.state.shops.associate { it.cell to it.way }, s.net::lead)
            File("build/trace/${f.name}").writeText("""{"lines":${w.lines.all()},"drives":${w.drives.all()},"kerb":${(w.gores.mapNotNull { it.shape(2.5f, 8) } + w.flares.map { it.shape(2.5f) }).all()},"road":${(w.gores.mapNotNull { it.shape(0f, 8) } + w.flares.map { it.shape(0f) }).all()},"flares":${w.flares.map { listOf(it.o, it.d, it.u) }.all()},"homes":${s.state.houses.map { it.pos }.out()},"mid":[${s.land.center.x},${s.land.center.y}]}""")
        }
    }
}
