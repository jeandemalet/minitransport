package com.demalet.minitransport.core

import kotlin.math.*
import kotlin.random.Random

const val WORLD_W = 1600f
const val WORLD_H = 900f

/** Les eaux s'arretent peu apres la carte : ceci les etire vers l'horizon, k fois plus loin. */
fun beyond(p: V2, k: Float) = V2(beyond(p.x, -700f, 2300f, k), beyond(p.y, -700f, 1600f, k))
private fun beyond(v: Float, lo: Float, hi: Float, k: Float) = if (v < lo) v + (v - lo) * k else if (v > hi) v + (v - hi) * k else v

class River(private val points: List<V2>, val width: Float) {
    fun atLeast(w: Float) = if (width < w) River(points, w) else this
    val pts = rounded(points, false, 60f)
    /** A dessiner : le meme cours, prolonge. */
    val open = pts.map { beyond(it, 4f) }
    val frame = Frame(pts)
    fun near(p: V2, m: Float): Boolean { if (!frame.near(p, m)) return false; for (i in 1 until pts.size) if (distToSegment(p, pts[i - 1], pts[i]) < m) return true; return false }
}

/** Relief d'une partie, dessine comme un plan : pans a 0, 45 et 90 degres. */
class Terrain(val center: V2, val rivers: List<River>, lakes: List<List<V2>>, hills: List<List<V2>> = emptyList(), /** Phares, au bord de la mer. */ val lights: List<V2> = emptyList()) {
    /** Collines : on les perce d'un tunnel. */
    val hills = hills.map { rounded(it, true, 60f) }
    fun hill(p: V2, margin: Float = 0f): Boolean { for ((i, l) in hills.withIndex()) if (brows[i].near(p, margin.coerceAtLeast(0f) + 1f) && (inside(p, l) || margin > 0 && l.indices.any { distToSegment(p, l[it], l[(it + 1) % l.size]) < margin })) return true; return false }
    val raw = lakes
    val lakes = lakes.map { rounded(it, true, 60f) }
    val open = this.lakes.map { l -> l.map { beyond(it, 4f) } }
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
 * Ville reelle : ses eaux, relevees sur l'image satellite (ESA WorldCover 2021) puis dessinees comme un plan.
 * waters : ville du jeu de canaux, ou chaque bras d'eau se navigue.
 */
class City(
    val id: String, val name: String,
    /** Voyageurs transportes, tous records additionnes, pour ouvrir la ville. */
    val unlock: Int,
    val colors: Palette, val bridges: Int, private val waters: Boolean = false,
    private val draw: Pen.() -> Unit,
) {
    /** Les eaux ne changent pas : seules les collines sont tirees au sort. */
    fun terrain(layout: Long, hills: Int = 0, peaks: Int = 0): Terrain = Pen().apply(draw).done(waters).let { t ->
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
    private val lights = ArrayList<V2>()
    var middle = V2(800f, 450f)
    private fun p(vararg c: Int) = c.toList().chunked(2).map { V2(it[0].toFloat(), it[1].toFloat()) }

    fun river(w: Int, vararg c: Int) { rivers += River(p(*c), w.toFloat()) }
    fun sea(vararg c: Int) { lakes += p(*c) }
    fun beacon(x: Int, y: Int) { lights += V2(x.toFloat(), y.toFloat()) }
    fun lake(x: Int, y: Int, w: Int, h: Int) {
        val c = minOf(w, h) / 40 * 20
        lakes += p(x - w + c, y - h, x + w - c, y - h, x + w, y - h + c, x + w, y + h - c, x + w - c, y + h, x - w + c, y + h, x - w, y + h - c, x - w, y - h + c)
    }

    /** Aux villes d'eau, un bras couvre toujours les carreaux qu'il traverse : tout canal qui le croise le rejoint. */
    fun done(waters: Boolean) = Terrain(middle, if (waters) rivers.map { it.atLeast(46f) } else rivers, lakes, lights = lights)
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
    City("rome", "Rome", 650, ROSE, 3) {
        river(46, 620, -900, 620, 20, 500, 140, 500, 220, 580, 300, 680, 300, 740, 360, 740, 420, 640, 520, 640, 580, 760, 700, 760, 760, 660, 860, 660, 1800)
        river(28, 2500, 100, 1240, 100, 1120, -20, 620, -20)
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
        river(34, 440, 300, 480, 340, 700, 340, 760, 400, 1060, 400, 1240, 590, 1320, 680, 1420, 680, 1460, 720, 1460, 1800); lake(1600, 740, 80, 60)
    },
    City("sydney", "Sydney", 1550, AZUR, 4) {
        sea(2500, -900, 1440, -900, 1440, 80, 1360, 160, 1240, 160, 1180, 100, 1180, -40, 1100, -40, 1100, 100, 1040, 160, 880, 160, 840, 120, 780, 120, 740, 160, 600, 160, 600, 260, 700, 260, 740, 300, 740, 360, 800, 360, 800, 260,
            880, 260, 880, 300, 940, 300, 940, 260, 1000, 260, 1040, 300, 1040, 340, 1100, 340, 1100, 300, 1140, 260, 1220, 260, 1280, 320, 1360, 320, 1400, 280, 1400, 240, 1440, 240, 1500, 300, 1500, 760, 1420, 840, 1420, 1900, 2500, 1900)
        river(60, 620, 210, 420, 210, 340, 130, 200, 130, 120, 210, -900, 210); river(28, 440, 210, 440, 60, 380, 0, 380, -900)
        sea(760, 1900, 760, 860, 820, 800, 1100, 800, 1160, 860, 1160, 1900); river(28, 860, 840, 700, 840, 600, 740, 380, 740, 300, 820, -900, 820)
    },
    City("newyork", "New York", 1700, GLACE, 5) {
        river(96, 740, -900, 740, 20, 560, 200, 560, 640)
        sea(510, 580, 610, 580, 610, 680, 550, 740, 550, 1900, 180, 1900, 180, 840, 320, 700, 460, 700, 510, 650)
        river(56, 1000, 80, 900, 190, 760, 340, 760, 560, 700, 620, 560, 620); river(28, 960, -900, 960, 120)
        river(76, 980, 90, 1120, 90, 1160, 50, 2500, 50); lake(1280, 180, 60, 100)
        river(46, 220, -900, 220, 420, 90, 550, 90, 660, -40, 790, -40, 1800)
    },
    City("lasvegas", "Las Vegas", 1850, ROSE, 2) {
        lake(700, 560, 60, 40); lake(1180, 300, 60, 60)
    },
    City("lecaire", "Le Caire", 2000, ROSE, 3) {
        river(60, 800, -900, 800, 40, 760, 80, 760, 300, 800, 340, 800, 460, 710, 550, 710, 1800)
        river(30, 760, 100, 660, 200, 660, 450, 735, 525); river(26, 770, 490, 810, 530, 810, 740, 710, 840)
    },
    City("jaipur", "Jaipur", 2150, ROSE, 2) {
        lake(1120, 220, 80, 60); river(30, 1120, 160, 1120, -900); river(30, 1200, 220, 1400, 420, 2500, 420)
    },
    City("sanfrancisco", "San Francisco", 2300, LAGON, 3) {
        sea(-900, 1900, 340, 1900, 340, 560, 300, 520, 300, 480, 400, 380, 640, 380, 720, 460, 720, 620, 800, 700, 800, 720, 700, 820, 700, 1900, 1400, 1900, 1400, 900, 1140, 640, 1240, 640, 1120, 520, 900, 520, 900, 420,
            1000, 320, 1000, -900, 340, -900, 340, 120, 400, 180, 400, 300, 240, 300, 40, 100, -900, 100)
    },
    City("bangkok", "Bangkok", 2450, LAGON, 4) {
        river(66, 800, -900, 800, 0, 680, 120, 680, 240, 840, 400, 960, 400, 1040, 480, 1040, 680, 840, 880, 840, 1800); river(30, 680, 200, 440, 200, 320, 320, 320, 640, 200, 760, -900, 760)
    },
    City("osaka", "Osaka", 2600, MAUVE, 4) {
        sea(-900, 240, 40, 240, 200, 400, 360, 400, 440, 480, 440, 600, 540, 700, 640, 700, 640, 1900, -900, 1900)
        river(60, 2500, 20, 1180, 20, 1080, 120, 960, 120, 760, 320, 580, 320, 420, 480)
        river(32, 1080, 120, 1120, 160, 1120, 280, 1080, 320, 940, 320, 740, 520, 600, 520, 540, 580, 420, 580)
        river(28, 860, 400, 860, 740, 800, 800, 600, 800); river(32, 660, -900, 660, 160, 580, 240, 440, 240, 380, 300, 380, 440)
    },
    City("rio", "Rio de Janeiro", 2750, LAGON, 4) {
        sea(860, -900, 860, 60, 940, 140, 940, 260, 880, 320, 880, 400, 940, 460, 1020, 460, 1060, 500, 1060, 540, 1000, 600, 1000, 680, 920, 760, 640, 760, 580, 820, 320, 820, 240, 900, 240, 1900, 2500, 1900, 2500, 700, 1360, 700, 1280, 620, 1280, 480,
            1200, 400, 1200, 240, 1260, 180, 1260, 60, 1180, -20, 1180, -900)
        lake(740, 640, 60, 40); river(30, 880, 0, 700, 0, 580, 120, 340, 120, 260, 200, -900, 200)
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

/**
 * Villes d'eau du troisieme jeu, dans leur ordre d'ouverture : lagunes, fleuves et canaux sont l'ossature, les iles restent a ouvrir.
 * Un phare la ou la mer est au bout.
 */
val PORTS = listOf(
    City("v_venise", "Venise", 0, LAGON, 4, waters = true) {
        sea(-900, -900, 2500, -900, 2500, 1900, 1540, 1900, 1540, 500, 1460, 420, 1240, 420, 1020, 200, 940, 200, 820, 80, 520, 80, 380, 220, 380, 320, 220, 480, 220, 1900, -900, 1900)
        sea(-900, 840, 1000, 840, 1100, 740, 1100, 660, 1020, 580, 1100, 500, 1220, 500, 1480, 760, 2500, 760, 2500, 1900, -900, 1900)
        river(80, -900, 640, 640, 640, 700, 700, 980, 700, 1100, 580); river(46, 360, 640, 360, 900); river(46, 760, 700, 760, 900)
        river(46, 360, 240, 480, 360, 600, 240, 840, 240, 960, 360, 960, 400, 920, 440, 760, 440, 680, 520, 720, 560, 1080, 560)
        lake(1280, 460, 40, 60); river(46, 1280, 480, 1280, 640); river(46, 1400, 400, 1400, 740); river(46, 600, 240, 600, 60)
        beacon(1140, 380)
    },
    City("v_amsterdam", "Amsterdam", 0, ROSE, 4, waters = true) {
        river(110, 640, -900, 640, 120, 780, 260, 2500, 260)
        river(46, 560, 120, 480, 200, 480, 440, 600, 560, 800, 560, 920, 440, 920, 260); river(46, 480, 160, 320, 320, 320, 560, 480, 720, 880, 720, 1080, 520, 1080, 260)
        river(50, 760, 560, 760, 760, 840, 840, 840, 1800); river(46, 320, 320, 200, 200, -900, 200); river(46, 320, 480, 240, 480, 80, 640, 80, 1800)
        river(60, 1480, 260, 1480, 1800); river(46, 1080, 440, 1480, 440); river(46, 1000, 600, 1480, 600)
    },
    City("v_copenhague", "Copenhague", 0, AZUR, 3, waters = true) {
        river(70, 880, -900, 880, 200, 800, 280, 800, 360, 440, 720, 440, 1800)
        river(50, 880, 200, 960, 200, 1040, 280, 1040, 440, 880, 600, 560, 600); river(46, 800, 320, 880, 320, 920, 360, 920, 400, 840, 480, 680, 480)
        river(46, 800, 320, 720, 320, 600, 440, 600, 560); river(60, 600, -900, 600, 40, 400, 240, 400, 440)
        river(60, 1200, -900, 1200, 80, 1160, 120, 1160, 400, 1240, 480, 1240, 680, 1320, 760, 1320, 1800); river(46, 1240, -900, 1240, 60)
        sea(2500, -900, 1240, -900, 1240, 100, 1360, 220, 1360, 480, 1440, 560, 1440, 1900, 2500, 1900)
        beacon(1320, 260)
    },
    City("v_sete", "Sète", 250, AZUR, 2, waters = true) {
        sea(-900, -900, 1000, -900, 1000, 80, 780, 300, 480, 300, 400, 220, 400, 140, 460, 80, 460, 40, 380, 40, 100, 320, 180, 400, -60, 640, -900, 640)
        sea(-900, 880, 740, 880, 820, 800, 900, 800, 900, 720, 1100, 720, 1200, 620, 1200, 520, 1280, 440, 1360, 440, 1360, 320, 1420, 320, 1620, 120, 2500, 120, 2500, 1900, -900, 1900)
        river(46, 720, 280, 800, 360, 800, 880); river(46, 760, 320, 1080, 320, 1320, 80); river(46, 960, 320, 960, 760); river(46, 800, 520, 960, 520); river(46, 960, 560, 1080, 560, 1080, 760); river(46, 960, 80, 1640, 80)
        beacon(880, 760)
    },
    City("v_stockholm", "Stockholm", 500, GLACE, 4, waters = true) {
        river(96, -900, 480, 680, 480); river(50, 640, 440, 720, 360, 840, 360, 920, 440, 920, 560); river(50, 640, 520, 680, 560, 920, 560); river(110, 900, 560, 2500, 560)
        river(56, 920, 480, 920, 360, 960, 320, 1360, 320, 1480, 440, 1600, 440); sea(2500, -900, 1240, -900, 1240, 20, 1440, 220, 1440, 260, 1540, 360, 1540, 520, 2500, 520)
        river(60, 360, 480, 360, 640, 480, 760, 1000, 760, 1080, 680, 1080, 560); river(80, -900, 120, 160, 120, 160, 480); river(46, 160, 200, 520, 200, 680, 360)
        beacon(1080, 440)
    },
    City("v_rotterdam", "Rotterdam", 650, ACIER, 4, waters = true) {
        river(120, -900, 440, 240, 440, 400, 600, 960, 600, 1120, 440, 2500, 440); river(60, 400, 600, 560, 760, 800, 760, 960, 600)
        river(46, 400, 600, 400, 320, 320, 240, 320, -900); river(46, 960, 600, 960, 280, 1040, 200, 1040, -900); river(46, 400, 360, 560, 200, 880, 200, 960, 280); river(46, 680, 600, 680, 200)
        river(46, 560, 760, 320, 760, 240, 840, 240, 1800); river(60, 160, 440, 160, 640); lake(160, 660, 80, 60); river(46, 1120, 440, 1120, 720, 1200, 800, 1200, 1800); river(46, 800, 760, 1160, 760); river(50, 1360, 440, 1360, -900)
    },
    City("v_hambourg", "Hambourg", 800, ACIER, 4, waters = true) {
        sea(760, -900, 760, 60, 700, 120, 700, 260, 720, 280, 820, 280, 940, 160, 940, 60, 880, 0, 880, -900); river(46, 720, 260, 720, 320); lake(680, 340, 60, 40); river(46, 680, 360, 680, 440, 560, 560, 560, 640)
        river(100, -900, 620, 440, 620, 560, 740, 880, 740, 1040, 900, 1040, 1800); river(46, 480, 640, 560, 560, 680, 560, 720, 520, 800, 520, 920, 640, 1080, 640, 1120, 680, 1120, 1800); river(46, 760, 520, 760, 740)
        river(56, 0, 640, 280, 920, 280, 1800); river(50, 400, 640, 400, 1800); river(46, 1080, 640, 1160, 560, 1160, 440, 1080, 360, 1080, 280); river(46, 1160, 560, 1440, 560, 1600, 720, 2500, 720); river(46, 1160, 440, 1200, 400, 2500, 400); river(46, 1080, 880, 1080, 1800)
        river(46, 920, 120, 1120, 120, 1240, 0, 1240, -900)
        beacon(200, 520)
    },
    City("v_suzhou", "Suzhou", 1100, LAGON, 3, waters = true) {
        river(50, 520, 160, 960, 160, 1000, 200, 1000, 680, 960, 720, 600, 720, 520, 640, 520, 160); river(46, 760, 160, 760, 720); river(46, 520, 440, 1000, 440)
        river(60, -900, 360, 0, 360, 200, 560, 200, 1800); river(46, 200, 760, 400, 760, 520, 640); river(46, 280, -900, 280, 40, 400, 160, 520, 160); river(46, 1000, 200, 1040, 160, 1240, 160, 1320, 80, 2500, 80); river(46, 1000, 600, 1240, 600, 1360, 720, 1480, 720)
        sea(2500, 180, 1540, 180, 1460, 260, 1460, 1900, 2500, 1900); river(46, 1520, 80, 1520, 240)
    },
    City("v_recife", "Recife", 1400, ROSE, 3, waters = true) {
        sea(2500, -900, 1280, -900, 1280, 80, 1240, 120, 1240, 360, 1100, 500, 1100, 580, 1000, 680, 880, 680, 760, 800, 760, 1900, 2500, 1900)
        river(50, 440, -900, 440, 280, 520, 360, 520, 520, 560, 560, 680, 560, 760, 640, 800, 640, 840, 600, 840, 520, 880, 480, 960, 480, 1120, 320, 1120, -900); river(50, 1040, 400, 1040, 480, 1120, 560)
        river(50, 520, 520, 440, 600, 440, 720, 520, 800, 520, 1800); river(46, 800, 640, 880, 720); river(46, 520, 360, 760, 360, 880, 240, 1120, 240)
        beacon(1200, 160)
    },
    City("v_aveiro", "Aveiro", 1550, AZUR, 3, waters = true) {
        sea(-900, -900, 240, -900, 240, 80, 320, 160, 320, 400, 240, 480, 240, 1900, -900, 1900)
        river(60, 300, 320, 640, 320); river(50, 640, 320, 960, 320, 1040, 400, 1040, 640, 960, 720, 960, 1800); lake(1080, 520, 60, 60)
        river(46, 640, 320, 640, 160, 720, 80, 1120, 80, 1200, 160, 2500, 160); river(46, 640, 320, 640, 560, 560, 640, 240, 640); river(46, 560, 640, 560, 1800); river(60, 800, 80, 800, -900)
        river(70, 2500, 480, 1480, 480, 1360, 600, 1360, 1800); river(46, 1040, 560, 1400, 560)
        beacon(300, 520)
    },
    City("v_bruges", "Bruges", 1700, MAUVE, 3, waters = true) {
        river(50, 560, 120, 960, 120, 1120, 280, 1120, 520, 880, 760, 640, 760, 480, 600, 480, 200, 560, 120)
        river(46, 840, 120, 840, 320, 720, 440, 720, 520, 640, 600, 640, 760); river(46, 800, 360, 960, 360, 1040, 440, 1120, 440)
        river(56, -900, 200, 480, 200); river(56, 880, 760, 880, 1800); river(46, 960, 120, 960, -900); river(46, 1120, 280, 1280, 120, 2500, 120)
    },
    City("v_giethoorn", "Giethoorn", 1850, LAGON, 3, waters = true) {
        sea(2500, -900, 1200, -900, 1200, 120, 1120, 200, 1120, 640, 1200, 720, 1200, 1900, 2500, 1900)
        river(50, 760, -900, 760, 160, 720, 200, 720, 560, 800, 640, 800, 1800); river(46, 720, 320, 1120, 320); river(46, 800, 680, 1160, 680)
        river(46, 760, 120, 520, 120, 440, 200, 440, 480); river(46, 720, 480, 440, 480, 360, 560, 360, 1800); river(46, 920, 320, 920, 680)
    },
    City("v_lauderdale", "Fort Lauderdale", 2000, GLACE, 2, waters = true) {
        sea(2500, -900, 1140, -900, 1140, 200, 1100, 240, 1100, 680, 1100, 1900, 2500, 1900)
        river(70, 1000, -900, 1000, 80, 1040, 120, 1040, 240, 1000, 280, 1000, 560); river(70, 840, 400, 840, 1800); river(70, 840, 720, 2500, 720)
        river(46, -900, 680, 160, 680, 200, 640, 200, 440, 320, 320, 640, 320, 720, 400, 1000, 400)
        river(46, 1040, 120, 640, 120); river(46, 640, 120, 640, 240); river(46, 760, 120, 760, 280); river(46, 880, 120, 880, 280)
        river(46, 840, 520, 640, 520); river(46, 840, 640, 640, 640); river(46, 840, 760, 640, 760)
        beacon(1060, 640)
    },
    City("v_srinagar", "Srinagar", 2150, GLACE, 3, waters = true) {
        sea(1160, 160, 1400, 160, 1480, 240, 1480, 640, 1400, 720, 1160, 720, 1080, 640, 1080, 240)
        river(60, -900, 520, 480, 520, 600, 640, 840, 640, 960, 520, 1080, 520); river(46, 600, 640, 600, 320, 720, 200, 1160, 200); river(46, 840, 640, 840, 1800); river(46, 720, 200, 720, -900); river(46, 480, 520, 480, 280, 600, 280)
    },
    City("v_bangkok", "Bangkok", 2300, ROSE, 3, waters = true) {
        river(84, 800, -900, 800, 0, 680, 120, 680, 240, 840, 400, 960, 400, 1040, 480, 1040, 680, 840, 880, 840, 1800)
        river(46, 720, 80, 520, 80, 520, -900); river(46, 520, 80, 520, 280, 600, 360, 760, 360); river(46, 680, 360, 640, 400, 640, 560, 560, 640, -900, 640)
        river(46, 760, 40, 840, 40, 960, 160, 960, 400); river(46, 960, 200, 1160, 200, 1240, 280, 2500, 280); river(46, 1040, 560, 1320, 560, 1320, 280)
    },
    City("v_annecy", "Annecy", 2450, AZUR, 3, waters = true) {
        sea(2500, 560, 1040, 560, 960, 640, 960, 1900, 2500, 1900)
        river(50, 960, 720, 720, 720, 600, 600, 600, 360, 720, 240, 1000, 240, 1080, 320, 1080, 560); river(46, 600, 480, 1080, 480); river(50, 720, 240, 720, -900); river(46, 600, 600, 360, 600, 360, -900); river(46, 720, 720, 720, 1800)
    },
    City("v_strasbourg", "Strasbourg", 2600, ACIER, 3, waters = true) {
        river(46, 560, 280, 840, 280, 920, 360, 920, 440, 840, 520, 560, 520, 480, 440, 480, 360, 560, 280)
        river(50, 920, 360, 1000, 280, 1000, 160, 1080, 80, 1080, -900); river(50, 520, 480, 520, 720, 480, 760, 480, 1800); river(46, 520, 640, 1200, 640)
        river(54, 1080, 80, 1240, 240, 1400, 240); river(60, 1400, 160, 1400, 360, 1320, 440, 1320, 760, 1440, 880, 1440, 1800); river(50, 1320, 520, 1200, 640, 1240, 680)
        river(56, 2500, 200, 1560, 200, 1480, 280, 1480, 560); river(56, 1400, 240, 1520, 240); river(46, 1440, 240, 1440, 340); river(46, 520, 680, 360, 680, 280, 760, 160, 760, 160, 1800)
    },
    City("v_xochimilco", "Xochimilco", 2750, LAGON, 3, waters = true) {
        river(50, -900, 200, 400, 200, 480, 280, 1120, 280, 1200, 200, 2500, 200); river(50, 480, 280, 480, 640, 560, 720, 1040, 720, 1120, 640, 1120, 280)
        river(46, 640, 280, 640, 480); river(46, 960, 720, 960, 520); river(46, 800, 280, 800, -900); river(50, 560, 720, 480, 800, 480, 1800); river(50, 1040, 720, 1120, 800, 2500, 800)
        river(46, 480, 480, 240, 480, 160, 560, 160, 1800); river(46, 240, 480, 240, 200); river(46, 1120, 480, 1360, 480, 1360, 200); river(46, 1360, 480, 1440, 560, 1440, 800); lake(1280, 640, 60, 40)
    },
    City("v_cantho", "Can Tho", 2900, LAGON, 2, waters = true) {
        river(150, 860, -900, 860, 0, 1420, 560, 1420, 1800); river(80, 920, 160, 920, 440, 1240, 760, 1380, 900)
        river(56, -900, 840, 480, 840, 640, 680, 640, 640, 680, 600, 800, 600, 880, 520, 880, 440); river(46, 560, -900, 560, 40, 760, 240, 880, 240); river(46, 440, 520, 600, 360, 800, 360, 880, 440)
        river(46, 1040, 160, 1040, 80, 1160, 80, 1200, 120, 1360, -40, 1360, 160, 1440, 240, 1440, 480, 1600, 640, 2500, 640); river(46, 120, 840, 120, 640, 280, 480, 440, 480)
    },
    City("v_tigre", "Tigre", 3200, MAUVE, 3, waters = true) {
        river(60, 120, -900, 120, 0, 200, 80, 280, 80, 480, 280, 560, 280, 720, 440, 880, 440, 1120, 680, 1320, 680); river(70, 2500, 200, 1600, 200, 1320, 480, 1320, 1800)
        river(50, 840, -900, 840, 240, 880, 280, 880, 440); river(46, 560, -900, 560, 80, 520, 120, 520, 280); river(46, 120, 40, 120, 480, 480, 840, 480, 1800)
        river(46, 720, 440, 720, 560, 600, 680); river(46, 1040, 600, 1040, 720, 960, 800); river(46, 1120, 680, 1120, 440, 1000, 320, 1000, -900); river(46, 1240, -900, 1240, 360, 1360, 480)
    },
    City("v_alappuzha", "Alappuzha", 3500, LAGON, 2, waters = true) {
        sea(-900, -900, 160, -900, 160, 200, 240, 280, 240, 560, 320, 640, 320, 1900, -900, 1900); sea(720, -900, 720, 40, 780, 100, 780, 160, 960, 160, 1020, 220, 1100, 220, 1100, -900)
        river(50, 760, 120, 760, 200, 720, 240, 720, 560, 880, 560); river(46, 360, 360, 720, 360); river(46, 400, 520, 720, 520); river(50, 1040, 200, 920, 320, 920, 400, 880, 440, 880, 1800)
        river(50, 1080, 160, 1080, 400, 1120, 440, 1120, 680, 1160, 720, 1160, 1800); river(50, 1080, 120, 2500, 120); river(50, 1400, -900, 1400, 1800); river(60, 1080, 320, 1400, 320); lake(980, 540, 40, 60)
        beacon(280, 440)
    },
    City("v_chioggia", "Chioggia", 3800, AZUR, 3, waters = true) {
        sea(-900, -900, 960, -900, 960, 60, 900, 120, 440, 120, 440, 480, 320, 600, 320, 1900, -900, 1900); sea(2500, -900, 1240, -900, 1240, 80, 1160, 160, 1160, 640, 1240, 720, 1240, 1900, 2500, 1900)
        river(80, 880, 80, 880, 480, 800, 560, 800, 840, 760, 880, 760, 1800); river(60, 420, 480, 880, 480); river(46, 600, 100, 600, 480); river(46, 720, 100, 720, 480); river(46, 560, 480, 560, 680, 640, 760, 800, 760); river(46, 880, 400, 1040, 400, 1040, 720, 960, 800, 800, 800)
        beacon(1100, 160)
    },
)
/** Ports d'avant la 6.0, dans l'ordre : leurs records passent a la ville d'eau de meme rang. */
val DOCKS = listOf("rotterdam", "goteborg", "hambourg", "kobe", "lehavre", "marseille", "hongkong", "tanger", "panama", "singapour", "zeebruges", "genes", "losangeles", "busan", "gdansk", "alexandrie").map { "p_$it" }

/** Relief des villes, de 1 (une colline ou deux) a 3 (des montagnes de tous cotes). PEAKS_6 : parties commencees avant la 7.0. */
val PEAKS = mapOf("londres" to 1, "lyon" to 2, "geneve" to 3, "rome" to 2, "sydney" to 1, "rio" to 3, "budapest" to 2, "montreal" to 2, "newyork" to 1, "lasvegas" to 2, "lecaire" to 1, "jaipur" to 2, "sanfrancisco" to 3, "osaka" to 2, "istanbul" to 2, "tokyo" to 2, "hongkong" to 3)
val PEAKS_6 = mapOf("lyon" to 2, "geneve" to 3, "budapest" to 1, "montreal" to 1, "newyork" to 1, "lecaire" to 1, "sanfrancisco" to 3, "osaka" to 1, "istanbul" to 2, "tokyo" to 1, "hongkong" to 3)
/** Le moyen de transport propre a chaque ville, en plus du tram et de l'avion : un seul, pour que la carte reste lisible. */
val SPECIAL = mapOf("paris" to Gift.TAXI, "bordeaux" to Gift.FERRY, "londres" to Gift.METRO, "lyon" to Gift.CABLE, "geneve" to Gift.FERRY, "budapest" to Gift.METRO, "montreal" to Gift.METRO,
    "berlin" to Gift.DIRIGEABLE, "newyork" to Gift.TAXI, "lasvegas" to Gift.MONORAIL, "lecaire" to Gift.MONTGOLFIERE, "jaipur" to Gift.CERFVOLANT, "bangkok" to Gift.TUKTUK, "sanfrancisco" to Gift.CABLE, "osaka" to Gift.SHINKANSEN, "petersbourg" to Gift.FERRY,
    "rome" to Gift.METRO, "sydney" to Gift.FERRY, "rio" to Gift.CABLE, "istanbul" to Gift.FERRY, "tokyo" to Gift.SHINKANSEN, "hongkong" to Gift.CABLE)

/** Villes arrivees avec la 7.0, hors des anciennes listes de records. */
val ADDED = setOf("lasvegas", "jaipur", "bangkok", "v_giethoorn", "v_srinagar", "v_annecy", "rome", "sydney", "rio", "v_rotterdam", "v_aveiro", "v_xochimilco")
/** Villes arrivees avec la 10.0 : elles se glissent entre les autres sans rien changer a leur difficulte ni a leurs etoiles. */
val FRESH = setOf("rome", "sydney", "rio", "v_rotterdam", "v_aveiro", "v_xochimilco")
/** Difficulte d'une ville, de 0 pour la premiere a 1 pour la derniere : son rang parmi les villes d'origine, ou entre deux d'entre elles. */
fun rank(g: Game, id: String): Float { val l = cities(g); val i = l.indexOfFirst { it.id == id }.coerceAtLeast(0); return (l.take(i).count { it.id !in FRESH } - if (id in FRESH) .5f else 0f) / (l.count { it.id !in FRESH } - 1f) }

fun cities(g: Game) = if (g == Game.PORT) PORTS else CITIES
fun city(id: String) = CITIES.firstOrNull { it.id == id } ?: PORTS.first { it.id == id }
/** Villes imaginaires d'avant la 2.0, dans l'ordre : leurs records passent a la ville reelle de meme rang. */
val FORMER = listOf("brisemer", "rocval", "valcombe", "troisrives", "portcendre", "lisiere", "lislet", "cinqlacs", "hautelune", "grandanse", "passevive", "vannebourg", "deltarive", "deuxmers", "grandplaine", "quatrevents")
