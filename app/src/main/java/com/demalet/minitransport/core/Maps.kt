package com.demalet.minitransport.core

class River(points: List<V2>, val width: Float) { val pts = rounded(points, false, 60f) }

/** Villes imaginaires, dessinees comme un plan : pans a 0, 45 et 90 degres. Couleurs : jour puis nuit. */
class CityMap(
    val id: String, val name: String,
    /** Voyageurs a transporter dans la ville precedente pour ouvrir celle-ci. */
    val unlock: Int,
    val groundDay: Int, val groundNight: Int, val waterDay: Int, val waterNight: Int,
    val center: V2,
    val rivers: List<River>, lakes: List<List<V2>>,
    val bridges: Int, val demand: Float,
) {
    val lakes = lakes.map { rounded(it, true, 60f) }
    fun water(p: V2, margin: Float = 0f): Boolean =
        rivers.any { r -> (1 until r.pts.size).any { distToSegment(p, r.pts[it - 1], r.pts[it]) < r.width / 2 + margin } } ||
            lakes.any { l -> inside(p, l) || (margin > 0 && l.indices.any { distToSegment(p, l[it], l[(it + 1) % l.size]) < margin }) }
}

const val WORLD_W = 1600f
const val WORLD_H = 900f

private fun p(vararg c: Int) = c.toList().chunked(2).map { V2(it[0].toFloat(), it[1].toFloat()) }

val CITIES = listOf(
    CityMap("brisemer", "Brisemer", 0,
        0xFFF6F8FB.toInt(), 0xFF121A33.toInt(), 0xFFCFE2F0.toInt(), 0xFF1D2B50.toInt(), V2(760f, 400f),
        listOf(River(p(460, -900, 460, 180, 600, 320, 600, 520, 760, 680, 760, 1500), 58f)),
        listOf(p(-900, 700, 240, 700, 330, 790, 1080, 790, 1130, 740, 1500, 740, 1560, 800, 2500, 800, 2500, 1600, -900, 1600)),
        3, 1f),
    CityMap("valcombe", "Valcombe", 250,
        0xFFF7F6FA.toInt(), 0xFF1C1733.toInt(), 0xFFD9D8EF.toInt(), 0xFF2D2752.toInt(), V2(800f, 450f),
        listOf(River(p(-900, 220, 340, 220, 460, 340, 720, 340), 42f), River(p(940, 560, 1120, 560, 1220, 660, 2500, 660), 42f)),
        listOf(p(700, 260, 920, 260, 1020, 360, 1020, 520, 920, 620, 780, 620, 660, 500, 660, 300)),
        3, 1.04f),
    CityMap("troisrives", "Trois-Rives", 350,
        0xFFFAF7F6.toInt(), 0xFF241A24.toInt(), 0xFFD0E5E4.toInt(), 0xFF243A42.toInt(), V2(780f, 440f),
        listOf(River(p(-900, 440, 220, 440, 300, 520, 620, 520, 700, 440, 800, 440), 48f), River(p(800, 440, 920, 320, 920, -900), 48f),
            River(p(800, 440, 940, 580, 1240, 580, 1320, 660, 2500, 660), 54f)),
        listOf(), 4, 1.08f),
    CityMap("hautelune", "Hautelune", 450,
        0xFFF4F5F7.toInt(), 0xFF11141D.toInt(), 0xFFCDD7E2.toInt(), 0xFF222B3D.toInt(), V2(800f, 450f),
        listOf(River(p(580, -900, 580, 260, 500, 340, 500, 480, 600, 580, 600, 1500), 74f), River(p(1040, -900, 1040, 220, 1120, 300, 1120, 560, 1040, 640, 1040, 1500), 74f),
            River(p(600, 590, 1080, 590), 44f)),
        listOf(), 5, 1.12f),
)

fun city(id: String) = CITIES.first { it.id == id }
