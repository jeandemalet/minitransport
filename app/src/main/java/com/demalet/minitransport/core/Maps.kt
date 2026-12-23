package com.demalet.minitransport.core

import kotlin.math.*
import kotlin.random.Random

const val WORLD_W = 1600f
const val WORLD_H = 900f

class River(private val points: List<V2>, val width: Float) {
    fun atLeast(w: Float) = if (width < w) River(points, w) else this
    val pts = rounded(points, false, 60f)
    val frame = Frame(pts)
    fun near(p: V2, m: Float): Boolean { if (!frame.near(p, m)) return false; for (i in 1 until pts.size) if (distToSegment(p, pts[i - 1], pts[i]) < m) return true; return false }
}

/** Relief d'une partie, dessine comme un plan : pans a 0, 45 et 90 degres. */
class Terrain(val center: V2, val rivers: List<River>, lakes: List<List<V2>>, hills: List<List<V2>> = emptyList(), val shores: List<Shore> = emptyList()) {
    /** Collines du jeu de routes : on les perce d'un tunnel. */
    val hills = hills.map { rounded(it, true, 60f) }
    fun hill(p: V2, margin: Float = 0f) = hills.any { l -> inside(p, l) || margin > 0 && l.indices.any { distToSegment(p, l[it], l[(it + 1) % l.size]) < margin } }
    val raw = lakes
    val lakes = lakes.map { rounded(it, true, 60f) }
    val frames = this.lakes.map(::Frame)
    val brows = this.hills.map(::Frame)
    fun water(p: V2, margin: Float = 0f): Boolean {
        for (r in rivers) if (r.near(p, r.width / 2 + margin)) return true
        for ((i, l) in lakes.withIndex()) if (frames[i].near(p, margin.coerceAtLeast(0f) + 1f) && (inside(p, l) || margin > 0 && l.indices.any { distToSegment(p, l[it], l[(it + 1) % l.size]) < margin })) return true
        return false
    }
}

/** Jour puis nuit : fond, eau. */
class Palette(val groundDay: Int, val waterDay: Int, val groundNight: Int, val waterNight: Int)

/**
 * Ville ou port reel : ses eaux, relevees sur l'image satellite (ESA WorldCover 2021) puis dessinees comme un plan.
 * shores : rives a quais du jeu du port.
 */
class City(
    val id: String, val name: String,
    /** Voyageurs transportes, tous records additionnes, pour ouvrir la ville. */
    val unlock: Int,
    val colors: Palette, val bridges: Int, val shores: List<Shore> = emptyList(),
    private val draw: Pen.() -> Unit,
) {
    /** Les eaux ne changent pas : seules les collines du jeu de routes sont tirees au sort. */
    fun terrain(layout: Long, hills: Int = 0, peaks: Int = 0): Terrain = Pen().apply(draw).done(shores).let { t ->
        if (peaks > 0) return Terrain(t.center, t.rivers, t.raw, ranges(t, layout, peaks))
        if (hills == 0) return t
        val r = Random(layout * 17 + 5); val out = ArrayList<List<V2>>(); val at = ArrayList<V2>()
        repeat(120) {
            val c = V2(260f + r.nextInt(54) * 20, 200f + r.nextInt(26) * 20); val w = 70f + r.nextInt(4) * 20; val h = 60f + r.nextInt(3) * 20
            // Au sec, loin du centre et des autres collines.
            if (out.size >= hills || c.dist(t.center) < 230f || at.any { it.dist(c) < 330f } || (0..15).any { a -> t.water(c + V2(w + 40f, 0f).rot(a * .3927f)) } || t.water(c)) return@repeat
            at += c; val k = 40f
            out += listOf(V2(-w + k, -h), V2(w - k, -h), V2(w, -h + k), V2(w, h - k), V2(w - k, h), V2(-w + k, h), V2(-w, h - k), V2(-w, -h + k)).map { c + it }
        }
        Terrain(t.center, t.rivers, t.raw, out)
    }
    /** Chaines de montagnes : de longues cretes en travers des sorties du centre, qu'il faut contourner ou percer. */
    private fun ranges(t: Terrain, layout: Long, peaks: Int): List<List<V2>> {
        val r = Random(layout * 31 + 11); val out = ArrayList<List<V2>>(); val spine = ArrayList<List<V2>>(); val turn = PI.toFloat() / 4
        repeat(1400) {
            if (out.size >= peaks * 2) return@repeat
            val a = r.nextFloat() * 6.2832f; val far = 215f + r.nextFloat() * 330f
            val c = V2(((t.center.x + cos(a) * far * 1.45f) / 20).roundToInt() * 20f, ((t.center.y + sin(a) * far * .85f) / 20).roundToInt() * 20f)
            val o = turn * if (r.nextInt(4) == 0) r.nextInt(4) else ((a + PI.toFloat() / 2) / turn).roundToInt()
            val long = 90f + r.nextInt(3 + peaks * 2) * 20f; val w = 50f + r.nextInt(2 + peaks) * 10f; val e = w * .45f; val k = w * .6f; val q = lerp(k + 10f - long, long - k - 2 * e - 10f, r.nextFloat())
            val shape = listOf(V2(-long + k, -w), V2(q, -w), V2(q + e, -w + e), V2(long - k * .7f, -w + e), V2(long, -w + e + k * .7f), V2(long, w - k), V2(long - k, w), V2(q + e * 2, w), V2(q + e, w - e), V2(-long + k * .7f, w - e), V2(-long, w - e - k * .7f), V2(-long, -w + k)).map { c + it.rot(o) }
            val line = (-4..4).map { c + V2((long - w) * it / 4f, 0f).rot(o) }
            // Au sec, dans la carte, loin du premier quartier ; un couloir reste entre deux cretes.
            if (shape.any { it.x !in 90f..1510f || it.y !in 130f..790f } || line.any { it.dist(t.center) < w + 135f || t.water(it, w + 26f) } || spine.any { s -> s.any { x -> line.any { it.dist(x) < 2 * w + 62f } } }) return@repeat
            out += shape; spine += line
        }
        return out
    }
}

/** Trace des eaux, en pans a 0, 45 et 90 degres. */
class Pen {
    private val rivers = ArrayList<River>()
    private val lakes = ArrayList<List<V2>>()
    var middle = V2(800f, 450f)
    private fun p(vararg c: Int) = c.toList().chunked(2).map { V2(it[0].toFloat(), it[1].toFloat()) }

    fun river(w: Int, vararg c: Int) { rivers += River(p(*c), w.toFloat()) }
    fun sea(vararg c: Int) { lakes += p(*c) }
    fun lake(x: Int, y: Int, w: Int, h: Int) {
        val c = minOf(w, h) / 40 * 20
        lakes += p(x - w + c, y - h, x + w - c, y - h, x + w, y - h + c, x + w, y + h - c, x + w - c, y + h, x - w + c, y + h, x - w, y + h - c, x - w, y - h + c)
    }

    fun done(shores: List<Shore>): Terrain {
        val north = shores.firstOrNull { it.sea > 0 }; val south = shores.firstOrNull { it.sea < 0 }
        fun line(s: Shore) = s.flats.flatMap { (a, b, y) -> listOf(V2(a, y), V2(b, y)) }.let { l -> listOf(V2(-1200f, l[0].y)) + l.drop(1).dropLast(1) + V2(2800f, l.last().y) }
        val strait = north != null && south != null && north.flats[0].third < south.flats[0].third
        // Un fleuve entre ses deux rives, ou une mer devant chacune.
        val seas = if (strait) listOf(line(north!!) + line(south!!).reversed())
            else shores.map { s -> val far = if (s.sea > 0) 1900f else -900f; line(s) + listOf(V2(2800f, far), V2(-1200f, far)) }
        val at = if (shores.isEmpty()) middle else V2(800f, if (strait) 480f else if (north == null) 500f else if (south == null) 470f else 430f)
        // Aux ports, un fleuve couvre toujours les carreaux qu'il traverse : tout canal qui le croise le rejoint.
        return Terrain(at, if (shores.isEmpty()) rivers else rivers.map { it.atLeast(46f) }, lakes + seas, shores = shores)
    }
}
/** Rive a quais : hauteurs des paliers de gauche a droite, puis abscisses des marches ; chaque marche descend a 45 degres. */
private fun shore(sea: Int, first: Int, vararg steps: Pair<Int, Int>): Shore {
    val flats = ArrayList<Triple<Float, Float, Float>>(); var x = -400f; var y = first.toFloat()
    for ((at, to) in steps) { flats += Triple(x, at.toFloat(), y); x = at + abs(to - y); y = to.toFloat() }
    flats += Triple(x, 2000f, y)
    return Shore(flats, sea)
}

private fun c(v: Long) = v.toInt()
private val AZUR = Palette(c(0xFFF3EFE5), c(0xFFC9D6D8), c(0xFF23262D), c(0xFF323B45))
private val MAUVE = Palette(c(0xFFF2EDE6), c(0xFFD3CDD6), c(0xFF26242C), c(0xFF3A3642))
private val LAGON = Palette(c(0xFFF1EFE4), c(0xFFC3D5CD), c(0xFF212829), c(0xFF30403F))
private val ACIER = Palette(c(0xFFF0EEE8), c(0xFFCBCFD1), c(0xFF222428), c(0xFF33383E))
private val ROSE = Palette(c(0xFFF5EDE4), c(0xFFE2CFC6), c(0xFF2A2424), c(0xFF41363A))
private val GLACE = Palette(c(0xFFEFF0EA), c(0xFFC4D7DC), c(0xFF20272C), c(0xFF2F3F48))

val CITIES = listOf(
    City("paris", "Paris", 0, AZUR, 2) {
        river(50, 160, 1800, 160, 800, 530, 430, 680, 430, 830, 580, 960, 580, 1240, 860, 1240, 1800)
        river(26, 760, 510, 800, 470, 940, 470, 1030, 560, 1030, 650)
        river(40, -900, 380, -20, 380, 360, 0, 360, -900)
    },
    City("bordeaux", "Bordeaux", 0, ROSE, 2) {
        river(76, 980, -900, 980, 200, 860, 320, 780, 320, 680, 420, 680, 560, 1000, 880, 1000, 1800); lake(590, 0, 60, 60)
    },
    City("londres", "Londres", 0, ACIER, 3) {
        river(54, -900, 560, 20, 560, 80, 620, 80, 720, 140, 780, 240, 780, 320, 700, 320, 660, 380, 600, 540, 600, 600, 540, 600, 460, 640, 420, 800, 420, 860, 480, 920, 480, 980, 420, 1020, 420, 1060, 460, 1060, 560,
            1120, 620, 1160, 620, 1200, 580, 1200, 480, 1240, 440, 1260, 440, 1340, 520, 1540, 520, 1580, 480, 2500, 480)
    },
    City("lyon", "Lyon", 250, MAUVE, 3) {
        river(40, 540, -900, 540, 40, 480, 100, 480, 180, 540, 240, 640, 240, 700, 300, 700, 360, 520, 540, 520, 700, 600, 780)
        river(60, 880, -900, 880, 0, 790, 90, 790, 420, 600, 610, 600, 1800)
        river(34, 1280, -900, 1280, 100, 1400, 220, 2500, 220)
    },
    City("geneve", "Genève", 500, GLACE, 3) {
        sea(780, -900, 1100, -900, 1100, 220, 780, 540)
        river(38, 800, 520, 740, 580, 480, 580, 360, 700, 280, 700, 280, 540, 240, 540, 100, 680, -900, 680)
        river(30, 540, 580, 700, 740, 940, 740, 1060, 860, 1240, 860, 1320, 780, 1360, 780, 1460, 880, 1460, 1800)
    },
    City("budapest", "Budapest", 800, LAGON, 2) {
        river(64, 840, -900, 840, 140, 710, 270, 710, 500, 900, 690, 900, 780, 860, 820, 860, 1800)
        river(36, 840, 20, 680, 180, 680, 240, 710, 270)
    },
    City("montreal", "Montréal", 1100, AZUR, 3) {
        river(90, 1160, -900, 1160, 160, 1020, 300, 1020, 420, 1060, 460, 1060, 700, 960, 800, 660, 800)
        sea(-900, 820, 100, 820, 240, 680, 560, 680, 680, 800, 680, 840, 620, 900, 620, 1900, -900, 1900)
        river(42, 800, -900, 800, 20, 740, 80, 740, 220, 620, 340, 560, 340, 440, 460, 300, 460, 260, 420, -900, 420)
        river(28, 380, -900, 380, 40, 140, 280, 140, 420)
    },
    City("berlin", "Berlin", 1400, ACIER, 3) {
        river(54, 460, -900, 460, 40, 520, 100, 520, 220, 410, 330, 410, 640, 340, 710, 240, 710, 80, 870, 80, 1800); lake(600, 90, 60, 50)
        river(34, 440, 300, 480, 340, 700, 340, 760, 400, 1060, 400, 1240, 580, 1240, 600, 1320, 680, 1420, 680, 1460, 720, 1460, 1800); lake(1600, 740, 80, 60)
    },
    City("newyork", "New York", 1700, GLACE, 5) {
        river(96, 740, -900, 740, 20, 560, 200, 560, 640)
        sea(510, 580, 610, 580, 610, 680, 550, 740, 550, 1900, 180, 1900, 180, 840, 320, 700, 460, 700, 510, 650)
        river(56, 1000, 80, 900, 180, 900, 200, 760, 340, 760, 560, 700, 620, 560, 620); river(28, 960, -900, 960, 120)
        river(76, 980, 90, 1120, 90, 1160, 50, 2500, 50); lake(1280, 180, 60, 100)
        river(46, 220, -900, 220, 420, 90, 550, 90, 660, -40, 790, -40, 1800)
    },
    City("lecaire", "Le Caire", 2000, ROSE, 3) {
        river(60, 800, -900, 800, 40, 760, 80, 760, 300, 800, 340, 800, 460, 710, 550, 710, 1800)
        river(30, 760, 100, 660, 200, 660, 450, 735, 525); river(26, 770, 490, 810, 530, 810, 740, 710, 840)
    },
    City("sanfrancisco", "San Francisco", 2300, LAGON, 3) {
        sea(-900, 1900, 340, 1900, 340, 560, 300, 520, 300, 480, 400, 380, 640, 380, 720, 460, 720, 620, 800, 700, 800, 720, 700, 820, 700, 1900, 1400, 1900, 1400, 900, 1140, 640, 1240, 640, 1120, 520, 900, 520, 900, 420,
            1000, 320, 1000, -900, 340, -900, 340, 120, 400, 180, 400, 300, 240, 300, 40, 100, -900, 100)
    },
    City("osaka", "Osaka", 2600, MAUVE, 4) {
        sea(-900, 240, 40, 240, 200, 400, 360, 400, 440, 480, 440, 600, 540, 700, 640, 700, 640, 1900, -900, 1900)
        river(60, 2500, 20, 1180, 20, 1080, 120, 960, 120, 760, 320, 580, 320, 420, 480)
        river(32, 1080, 120, 1120, 160, 1120, 280, 1080, 320, 940, 320, 740, 520, 600, 520, 540, 580, 420, 580)
        river(28, 860, 400, 860, 740, 800, 800, 600, 800); river(32, 660, -900, 660, 160, 580, 240, 440, 240, 380, 300, 380, 440)
    },
    City("petersbourg", "Saint-Pétersbourg", 2900, GLACE, 4) {
        sea(-900, -900, 360, -900, 360, 220, 220, 360, 220, 440, 380, 600, 500, 600, 560, 660, 620, 660, 620, 680, 400, 900, 400, 1900, -900, 1900)
        river(60, 1520, 1800, 1520, 880, 1260, 620, 1260, 520, 1320, 460, 1320, 320, 1280, 280, 1220, 280, 1160, 340, 900, 340, 590, 650)
        river(44, 1000, 340, 1000, 160, 900, 60, 340, 60); river(38, 840, 400, 740, 400, 580, 240, 340, 240)
    },
    City("istanbul", "Istanbul", 3200, AZUR, 3) {
        sea(80, 1900, 80, 900, 300, 680, 660, 680, 720, 620, 720, 560, 680, 520, 680, 500, 780, 400, 880, 400, 1080, 200, 1080, -900, 1200, -900, 1200, 60, 1120, 140, 1120, 280, 860, 540, 860, 660, 940, 740, 940, 1900)
        river(38, 720, 520, 640, 520, 440, 320, 440, 220, 480, 180, 480, 60)
    },
    City("tokyo", "Tokyo", 3500, MAUVE, 4) {
        sea(600, 440, 600, 700, 560, 740, 560, 1900, 2500, 1900, 2500, 340, 1560, 340, 1440, 460, 1500, 520, 1500, 540, 1340, 700, 1240, 700, 1180, 640, 1180, 560, 980, 560, 980, 700, 860, 700, 860, 580, 720, 580, 640, 500, 640, 440)
        river(34, 860, -900, 860, 80, 740, 200, 740, 340, 620, 460); river(56, 1000, -900, 1000, 20, 1100, 120, 1100, 260, 1040, 320, 1040, 600); river(34, 1240, -900, 1240, 720)
    },
    City("hongkong", "Hong Kong", 3800, ACIER, 7) {
        sea(-900, 100, 400, 100, 440, 140, 440, 340, 500, 400, 700, 400, 700, 540, 760, 600, 860, 600, 940, 520, 940, 440, 980, 400, 1020, 400, 1220, 600, 1260, 640, 1300, 640, 1400, 540, 1400, -900, 2500, -900, 2500, 1900,
            1360, 1900, 1360, 880, 1200, 720, 600, 720, 480, 840, 480, 1900, -900, 1900)
    },
)

/** Ports du troisieme jeu, dans le meme ordre d'ouverture. */
val PORTS = listOf(
    City("p_rotterdam", "Rotterdam", 0, AZUR, 4, listOf(shore(1, 250, 360 to 330, 900 to 290), shore(-1, 670, 640 to 710))) {
        river(48, 620, 620, 620, 740, 780, 900, 780, 1800); river(28, 1120, -900, 1120, 80, 1200, 160, 1200, 340)
    },
    City("p_goteborg", "Göteborg", 0, MAUVE, 3, listOf(shore(1, 330, 760 to 290, 1160 to 210), shore(-1, 750, 440 to 670))) { river(26, 1080, -900, 1080, 340) },
    City("p_hambourg", "Hambourg", 0, ACIER, 5, listOf(shore(1, 250, 300 to 290, 1080 to 330), shore(-1, 670, 700 to 710))) {
        lake(1300, 60, 60, 70); river(28, 1260, 120, 1240, 140, 1240, 360); river(54, 860, 640, 860, 820, 960, 920, 960, 1800); river(32, 1120, 640, 1120, 1800)
    },
    City("p_kobe", "Kobe", 250, AZUR, 2, listOf(shore(1, 690, 360 to 570, 760 to 530, 1080 to 450))) {},
    City("p_lehavre", "Le Havre", 500, ACIER, 3, listOf(shore(1, 570, 440 to 650, 860 to 690, 1200 to 730))) {
        sea(-900, -900, 140, -900, 140, 200, 300, 360, 300, 1900, -900, 1900); river(34, 2500, 380, 1120, 380, 1020, 280, 960, 280, 820, 420, 280, 420)
    },
    City("p_marseille", "Marseille-Fos", 800, AZUR, 3, listOf(shore(1, 690, 480 to 570, 840 to 490, 1180 to 610))) {
        river(50, -900, 480, 40, 480, 340, 780); river(26, -900, 400, 20, 400, 340, 80, 400, 80, 640, 320, 640, 640); lake(1200, 110, 60, 80); lake(1240, 280, 40, 40)
    },
    City("p_hongkong", "Hong Kong", 1100, ROSE, 5, listOf(shore(1, 250, 440 to 330, 960 to 250), shore(-1, 710, 560 to 670, 1080 to 710))) { river(56, 480, -900, 480, 330); river(34, 1000, -900, 1000, 330) },
    City("p_tanger", "Tanger Med", 1400, ROSE, 2, listOf(shore(-1, 390, 440 to 270, 860 to 190))) { lake(1060, 640, 60, 100) },
    City("p_panama", "Panama", 1700, LAGON, 4, listOf(shore(1, 690, 900 to 650), shore(-1, 230, 300 to 150))) {
        lake(420, 330, 120, 80); river(52, 420, 60, 420, 330, 640, 330, 1100, 790); river(28, 1240, 280, 1140, 280, 1000, 420, 730, 420); lake(1260, 290, 60, 50)
    },
    City("p_singapour", "Singapour", 2000, GLACE, 3, listOf(shore(1, 450, 360 to 570, 780 to 650, 1180 to 490))) {
        river(34, 300, -900, 300, 160, 240, 220, 240, 560); river(34, 1280, -900, 1280, 100, 1320, 140, 1320, 640)
    },
    City("p_zeebruges", "Zeebruges", 2300, GLACE, 3, listOf(shore(-1, 390, 360 to 270, 820 to 190))) {
        river(44, 880, 120, 880, 520, 1080, 720, 1080, 1800); river(28, 700, 200, 700, 700, 760, 760, 760, 1800)
    },
    City("p_genes", "Gênes", 2600, LAGON, 2, listOf(shore(1, 450, 300 to 570, 760 to 650, 1160 to 690))) { river(38, 1080, -900, 1080, 60, 1010, 130, 1010, 420, 900, 530, 900, 760) },
    City("p_losangeles", "Los Angeles", 2900, ROSE, 3, listOf(shore(1, 690, 480 to 570, 860 to 650, 1200 to 490))) {
        river(40, 920, -900, 920, 760); river(36, 740, -900, 740, 40, 500, 280, 500, 340, 380, 460, 380, 780)
    },
    City("p_busan", "Busan", 3200, MAUVE, 4, listOf(shore(1, 690, 360 to 570, 760 to 410, 1380 to 490))) {
        river(76, 120, -900, 120, 300, 80, 340, 80, 560, 140, 620, 140, 900); river(28, 860, -900, 860, 480); river(38, 1420, -900, 1420, 560)
    },
    City("p_gdansk", "Gdansk", 3500, ACIER, 3, listOf(shore(-1, 190, 480 to 270, 840 to 390, 1240 to 470))) { river(38, 660, 120, 660, 240, 800, 380, 800, 400, 580, 620, 580, 720, 700, 840, 2500, 840) },
    City("p_alexandrie", "Alexandrie", 3800, LAGON, 3, listOf(shore(-1, 390, 440 to 270, 880 to 190))) {
        lake(980, 640, 180, 100); river(28, 2500, 640, 1160, 640); river(28, 640, 200, 640, 520, 760, 640, 820, 640)
    },
)

/** Relief des villes du jeu de routes, de 1 (une colline ou deux) a 3 (des montagnes de tous cotes). */
val PEAKS = mapOf("lyon" to 2, "geneve" to 3, "budapest" to 1, "montreal" to 1, "newyork" to 1, "lecaire" to 1, "sanfrancisco" to 3, "osaka" to 1, "istanbul" to 2, "tokyo" to 1, "hongkong" to 3)

fun cities(g: Game) = if (g == Game.PORT) PORTS else CITIES
fun city(id: String) = CITIES.firstOrNull { it.id == id } ?: PORTS.first { it.id == id }
/** Villes imaginaires d'avant la 2.0, dans l'ordre : leurs records passent a la ville reelle de meme rang. */
val FORMER = listOf("brisemer", "rocval", "valcombe", "troisrives", "portcendre", "lisiere", "lislet", "cinqlacs", "hautelune", "grandanse", "passevive", "vannebourg", "deltarive", "deuxmers", "grandplaine", "quatrevents")
