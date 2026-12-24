package com.demalet.minitransport.core

import kotlin.math.*

/** Voies d'eau : trame de 20 sur les fleuves et les lacs, bassins separes, itineraires des bateaux. */
class Sea(private val land: Terrain) {
    private val w = (WORLD_W / STEP).toInt() + 1
    private val h = (WORLD_H / STEP).toInt() + 1
    private fun at(i: Int) = V2((i % w) * STEP, (i / w) * STEP)
    private val wet = BooleanArray(w * h) { land.water(at(it), -5f) }
    /** Au large, loin des berges : le bateau prefere y passer. */
    private val deep = BooleanArray(w * h) { i -> wet[i] && (0..7).all { val a = it * PI.toFloat() / 4; land.water(at(i) + V2(cos(a), sin(a)) * 22f) } }
    private val zone = IntArray(w * h) { -1 }
    private val known = HashMap<Pair<Int, Int>, Track>()

    init {
        for (i in wet.indices) if (wet[i] && zone[i] < 0) {
            val todo = arrayListOf(i); zone[i] = i
            while (todo.isNotEmpty()) for (n in around(todo.removeAt(todo.size - 1))) if (zone[n] < 0) { zone[n] = i; todo += n }
        }
    }

    private fun around(i: Int): List<Int> {
        val x = i % w; val y = i / w
        return (-1..1).flatMap { b -> (-1..1).map { a -> x + a to y + b } }.filter { (a, b) -> (a != x || b != y) && a in 0 until w && b in 0 until h }.map { (a, b) -> b * w + a }.filter { wet[it] }
    }
    private fun index(p: V2) = (p.y / STEP).roundToInt() * w + (p.x / STEP).roundToInt()

    private val quays = HashMap<V2, V2?>()
    fun quay(p: V2): V2? = if (p in quays) quays[p] else find(p).also { quays[p] = it }
    private fun find(p: V2): V2? = wet.indices.filter { wet[it] && at(it).dist(p) < REACH }.minByOrNull { at(it).dist(p) + if (deep[it]) 0f else 6f }?.let(::at)
    fun basin(q: V2) = zone[index(q)]
    /** Bord de l'eau, sur le chemin qui va d'une station a son embarcadere. */
    fun shore(p: V2, q: V2): V2 = shores.getOrPut(p) {
        val l = p.dist(q); val u = (q - p).unit(); var d = 0f
        while (d < l && !land.water(p + u * d, 0f)) d += 4f
        p + u * min(d, l)
    }
    private val shores = HashMap<V2, V2>()

    fun route(a: V2, b: V2): Track = known.getOrPut(index(a) to index(b)) {
        val from = index(a); val to = index(b)
        val d = FloatArray(w * h) { 1e9f }; val up = IntArray(w * h) { -1 }
        val q = java.util.PriorityQueue<Pair<Int, Float>>(compareBy { it.second })
        d[from] = 0f; q += from to 0f
        while (q.isNotEmpty()) {
            val (c, l) = q.poll()!!
            if (c == to) break
            if (l > d[c]) continue
            for (n in around(c)) { val m = l + at(c).dist(at(n)) * if (deep[n]) 1f else 1.8f; if (m < d[n]) { d[n] = m; up[n] = c; q += n to m } }
        }
        val pts = generateSequence(to) { i -> up[i].takeIf { it >= 0 } }.map(::at).toList().reversed()
        if (pts.size < 2) return@getOrPut Track(listOf(a, b + V2(.1f, 0f)))
        // On tend la corde : les marches de la trame deviennent de longues courbes.
        fun clear(p: V2, r: V2): Boolean { val n = max(1, (p.dist(r) / 8f).toInt()); return (0..n).all { land.water(p + (r - p) * (it / n.toFloat()), -5f) } }
        val out = arrayListOf(pts[0]); var i = 0
        while (i < pts.size - 1) { var j = min(pts.size - 1, i + 14); while (j > i + 1 && !clear(pts[i], pts[j])) j--; out += pts[j]; i = j }
        // Virages amples tant qu'ils ne mordent pas sur la berge.
        if (out.size == 2) Track(out) else floatArrayOf(46f, 24f, 10f).map { lane(out, 0f, it) }.firstOrNull { t -> t.samples(6f).all { land.water(it, 6f) } } ?: Track(out)
    }

    companion object { const val STEP = 20f; /** Au-dela, la ville est trop loin de l'eau pour avoir un port. */ const val REACH = 280f }
}
