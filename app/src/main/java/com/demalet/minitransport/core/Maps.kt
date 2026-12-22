package com.demalet.minitransport.core

import kotlin.math.abs
import kotlin.random.Random

const val WORLD_W = 1600f
const val WORLD_H = 900f

class River(points: List<V2>, val width: Float) { val pts = rounded(points, false, 60f) }

/** Relief d'une partie, dessine comme un plan : pans a 0, 45 et 90 degres. */
class Terrain(val center: V2, val rivers: List<River>, lakes: List<List<V2>>, hills: List<List<V2>> = emptyList()) {
    /** Collines du jeu de routes : on les perce d'un tunnel. */
    val hills = hills.map { rounded(it, true, 60f) }
    fun hill(p: V2, margin: Float = 0f) = hills.any { l -> inside(p, l) || margin > 0 && l.indices.any { distToSegment(p, l[it], l[(it + 1) % l.size]) < margin } }
    val raw = lakes
    val lakes = lakes.map { rounded(it, true, 60f) }
    fun water(p: V2, margin: Float = 0f): Boolean =
        rivers.any { r -> (1 until r.pts.size).any { distToSegment(p, r.pts[it - 1], r.pts[it]) < r.width / 2 + margin } } ||
            lakes.any { l -> inside(p, l) || (margin > 0 && l.indices.any { distToSegment(p, l[it], l[(it + 1) % l.size]) < margin }) }
}

/** Jour puis nuit : fond, eau. */
class Palette(val groundDay: Int, val waterDay: Int, val groundNight: Int, val waterNight: Int)

/** Ville imaginaire : une geographie reconnaissable, retiree au sort a chaque partie. */
class City(
    val id: String, val name: String,
    /** Voyageurs transportes, tous records additionnes, pour ouvrir la ville. */
    val unlock: Int,
    val colors: Palette, val bridges: Int,
    private val draw: Pen.() -> Unit,
) {
    fun terrain(layout: Long, hills: Int = 0): Terrain = Pen(Random(layout * 31 + id.hashCode())).apply(draw).done().let { t ->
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
}

/** Trace des rives sur une trame de 20 unites. */
class Pen(val r: Random) {
    private val rivers = ArrayList<Pair<List<V2>, Float>>()
    private val lakes = ArrayList<List<V2>>()

    fun g(from: Int, to: Int) = (from / 20 + r.nextInt(to / 20 - from / 20 + 1)) * 20
    private fun p(vararg c: Int) = c.toList().chunked(2).map { V2(it[0].toFloat(), it[1].toFloat()) }

    /** Cours d'eau de long en long, qui serpente autour de sa position de depart. */
    private fun walk(at: Int, sway: Int, size: Int, step: IntRange): List<V2> {
        var x = at
        var y = g(40, 200)
        val out = p(at, -900, at, y).toMutableList()
        while (y < size - 40) {
            val left = if (abs(x - at) >= sway) x > at else r.nextBoolean()
            val d = g(step.first, step.last)
            x += if (left) -d else d; y += d
            out += p(x, y)
            y += g(80, 220)
            out += p(x, y)
        }
        out += p(x, size + 900)
        return out
    }
    private fun turn(l: List<V2>) = l.map { V2(it.y, it.x) }

    fun vertical(x: Int, w: Int, sway: Int = 100, step: IntRange = 60..140) { rivers += walk(x, sway, 900, step) to w.toFloat() }
    fun horizontal(y: Int, w: Int, sway: Int = 60, step: IntRange = 40..120) { rivers += turn(walk(y, sway, 1600, step)) to w.toFloat() }
    fun river(w: Int, vararg c: Int) { rivers += p(*c) to w.toFloat() }
    fun coast(y: Int, sway: Int = 40) { lakes += turn(walk(y, sway, 1600, 40..80)) + p(2500, 1900, -900, 1900) }
    fun northCoast(y: Int, sway: Int = 40) { lakes += turn(walk(y, sway, 1600, 40..80)) + p(2500, -900, -900, -900) }
    fun land(vararg c: Int) { lakes += p(*c) }
    fun lake(x: Int, y: Int, w: Int, h: Int) {
        val c = minOf(w, h) / 40 * 20
        lakes += p(x - w + c, y - h, x + w - c, y - h, x + w, y - h + c, x + w, y + h - c, x + w - c, y + h, x - w + c, y + h, x - w, y + h - c, x - w, y - h + c)
    }

    /** Une partie sur deux, la carte est retournee dans chaque sens. */
    fun done(): Terrain {
        val fx = r.nextBoolean(); val fy = r.nextBoolean()
        fun f(q: V2) = V2(if (fx) WORLD_W - q.x else q.x, if (fy) WORLD_H - q.y else q.y)
        return Terrain(V2(g(740, 860).toFloat(), g(420, 480).toFloat()), rivers.map { (l, w) -> River(l.map(::f), w) }, lakes.map { it.map(::f) })
    }
}

private fun c(v: Long) = v.toInt()
private val AZUR = Palette(c(0xFFF3EFE5), c(0xFFC9D6D8), c(0xFF23262D), c(0xFF323B45))
private val MAUVE = Palette(c(0xFFF2EDE6), c(0xFFD3CDD6), c(0xFF26242C), c(0xFF3A3642))
private val LAGON = Palette(c(0xFFF1EFE4), c(0xFFC3D5CD), c(0xFF212829), c(0xFF30403F))
private val ACIER = Palette(c(0xFFF0EEE8), c(0xFFCBCFD1), c(0xFF222428), c(0xFF33383E))
private val ROSE = Palette(c(0xFFF5EDE4), c(0xFFE2CFC6), c(0xFF2A2424), c(0xFF41363A))
private val GLACE = Palette(c(0xFFEFF0EA), c(0xFFC4D7DC), c(0xFF20272C), c(0xFF2F3F48))

val CITIES = listOf(
    City("brisemer", "Brisemer", 0, AZUR, 2) { coast(g(740, 800)); vertical(g(480, 680), 56) },
    City("rocval", "Rocval", 0, ACIER, 2) { vertical(g(700, 900), 62, 160, 80..180) },
    City("valcombe", "Valcombe", 0, MAUVE, 2) {
        val x = g(720, 880); val y = g(400, 500); val w = g(120, 180); val h = g(100, 160)
        lake(x, y, w, h)
        val a = g(60, 140); val b = g(60, 140)
        river(42, -900, y - a, x - w - a, y - a, x - w, y, x, y)
        river(42, x, y, x + w, y, x + w + b, y + b, 2500, y + b)
    },
    City("troisrives", "Trois-Rives", 250, LAGON, 3) {
        val x = g(700, 900); val y = g(380, 480); val a = g(120, 220); val b = g(120, 220); val d = g(60, 180)
        river(46, x + a, -900, x + a, y - a, x, y)
        river(46, -900, y - b, x - b, y - b, x, y)
        river(54, x, y, x, y + 100, x + d, y + 100 + d, x + d, 1800)
    },
    City("portcendre", "Port-Cendre", 500, ROSE, 2) {
        val x = g(200, 300); val k = g(60, 100)
        land(-900, -900, x, -900, x, 200, x + k, 200 + k, x + k, 560, x, 560 + k, x, 1900, -900, 1900)
        horizontal(g(380, 520), 52)
    },
    City("lisiere", "Lisière", 800, GLACE, 2) {
        val x = g(320, 520); val d = g(500, 660); val y = g(80, 180)
        river(60, x, -900, x, y, x + d, y + d, x + d, 1800)
    },
    City("lislet", "L'Islet", 1100, AZUR, 3) {
        val x = g(720, 880); val y = g(420, 480); val w = g(140, 200); val h = g(60, 120)
        river(50, x, -900, x, y - h - w, x - w, y - h, x - w, y + h, x, y + h + w, x, 1800)
        river(50, x, y - h - w, x + w, y - h, x + w, y + h, x, y + h + w)
    },
    City("cinqlacs", "Cinq-Lacs", 1400, MAUVE, 2) {
        for ((x, y) in listOf(300 to 220, 1260 to 240, 420 to 660, 1160 to 660, 780 to 200)) lake(x + g(0, 80) - 40, y + g(0, 80) - 40, g(80, 140), g(60, 100))
    },
    City("hautelune", "Hautelune", 1700, ACIER, 4) { vertical(g(480, 600), 72, 60); vertical(g(1000, 1120), 72, 60) },
    City("grandanse", "Grande-Anse", 2000, LAGON, 2) {
        val x = g(640, 960); val w = g(80, 160); val d = g(180, 240); val y = g(740, 800)
        land(-900, y, x - w - d, y, x - w, y - d, x + w, y - d, x + w + d, y, 2500, y, 2500, 1900, -900, 1900)
    },
    City("passevive", "Passe-Vive", 2300, GLACE, 3) { horizontal(g(400, 500), g(100, 140), 60) },
    City("vannebourg", "Vannebourg", 2600, ROSE, 5) { vertical(g(500, 580), 34, 40, 40..80); vertical(g(1020, 1100), 34, 40, 40..80); horizontal(g(400, 500), 34, 40, 40..80) },
    City("deltarive", "Deltarive", 2900, AZUR, 4) {
        val x = g(720, 880); val y = g(320, 420); val a = g(140, 220); val b = g(140, 220)
        coast(g(760, 800), 20)
        river(56, x, -900, x, 1200)
        river(44, x, y, x - a, y + a, x - a, 1200)
        river(44, x, y, x + b, y + b, x + b, 1200)
    },
    City("deuxmers", "Deux-Mers", 3200, LAGON, 3) { coast(g(740, 780), 20); northCoast(g(120, 160), 20); vertical(g(560, 1040), 50, 80) },
    City("grandplaine", "Grand-Plaine", 3500, MAUVE, 2) { lake(g(400, 1200), g(180, 700), g(80, 140), g(80, 120)) },
    City("quatrevents", "Quatre-Vents", 3800, ACIER, 5) { vertical(g(700, 900), 84, 60); horizontal(g(400, 500), 84, 40) },
)

fun city(id: String) = CITIES.first { it.id == id }
