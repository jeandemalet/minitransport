package com.demalet.minitransport

import android.graphics.Path
import com.demalet.minitransport.core.*
import java.util.concurrent.Executors

/** Le contour de l'eau (`Shoreline`), calcule a part ; en attendant, le trait neuf est pose par-dessus. */
internal class Shore {
    class Shape(val of: Sim, val roads: Set<Int>, val shops: Set<Int>, val rounds: Set<Int>, val coast: Shoreline.Coast, val water: Path)
    @Volatile private var asked: Any? = null; private var shown: Shape? = null
    @Volatile private var made: Shape? = null
    /** Eau d'avant les travaux, calculee une fois. */
    private var bare: Pair<Sim, Shoreline>? = null

    fun reset() { asked = null; shown = null; made = null }
    fun ready(s: Sim) = shown?.of === s
    fun holds(s: Sim, b: Shop) = ready(s) && b.cell in shown!!.shops
    fun rounds(n: Int) = shown?.let { n in it.rounds } == true
    /** calm : aucun canal n'est en train de s'ouvrir, le nouveau contour peut remplacer l'ancien. */
    fun of(s: Sim, calm: Boolean): Shape? {
        val g = s.state; val key = listOf(s, s.net.version, g.shops.size, g.rounds.size)
        if (key != asked) {
            asked = key; val roads = g.roads.toSet(); val ways = roads.map { Cell.ends(it) }; val shops = g.shops.map { Triple(it.cell, it.pos, it.way) }; val rounds = g.rounds.toSet()
            LINE.execute { if (key === asked) made = draw(s, ways, shops, rounds).let { Shape(s, roads, shops.map { t -> t.first }.toSet(), rounds, it, trace(it)) } }
        }
        val m = made; if (m != null && m.of === s && (calm || shown?.of !== s)) shown = m
        return shown?.takeIf { it.of === s }
    }

    private fun draw(s: Sim, roads: List<Pair<Int, Int>>, shops: List<Triple<Int, V2, V2>>, rounds: Set<Int>): Shoreline.Coast {
        val base = bare?.takeIf { it.first === s }?.second ?: Shoreline(s.land.rivers, s.land.lakes).also { bare = s to it }
        val near = HashMap<Int, ArrayList<Int>>(); for ((a, b) in roads) { near.getOrPut(a) { ArrayList() } += b; near.getOrPut(b) { ArrayList() } += a }
        // Meme trace que le trait : un virage entre deux troncons, toutes les paires a un croisement.
        val dug = ArrayList<List<V2>>()
        for ((n, l) in near) { val p = Cell.pos(n)
            fun mid(m: Int) = (p + Cell.pos(m)) * .5f
            if (l.size != 2) for (m in l) dug += listOf(p, mid(m))
            for (i in l.indices) for (j in i + 1 until l.size) { val u = mid(l[i]); val v = mid(l[j]); dug += (0..6).map { val t = it / 6f; u * ((1 - t) * (1 - t)) + p * (2 * t * (1 - t)) + v * (t * t) } } }
        val docks = ArrayList<List<V2>>()
        for ((c, p, w) in shops) { val n = w.perp() * 25.5f; val a = p - w * 5.5f; val b = p + w * 26f; docks += listOf(a - n, b - n, b + n, a + n)
            for (m in near[c].orEmpty()) dug += listOf(p + w * 6f, p, p + (Cell.pos(m) - p).unit() * 27f) }
        return base.contour(dug, WIDE / 2, docks, rounds.map { Cell.pos(it) to 27.5f })
    }
    private fun trace(c: Shoreline.Coast) = Path().apply { for (l in c.loops) { moveTo(l[0].x, l[0].y); for (i in 1 until l.size) lineTo(l[i].x, l[i].y); close() } }

    companion object {
        const val WIDE = 23f
        private val LINE = Executors.newSingleThreadExecutor { Thread(it, "rive").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    }
}
