package com.demalet.minitransport

import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Les caracteres de ville dans la maquette : ce que Habits dessine en plan, pose ici en volume. high : hauteur des rues. */
internal class Customs(private val g: GameView, private val stage: Stage, private val high: (V2) -> Float) {
    private val soft = { x: Float -> x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) } }
    private fun V2.yaw() = atan2(y, x)
    /** Neige au sol de la ville, de 0 a 1 ; ciel couvert de la mousson. */
    var frost = 0f; private set
    var gloom = 0f; private set
    private var at = -1f; private var of: Sim? = null

    /** Ponts leves du moment : leur tablier manque aux rues. */
    fun open(s: Sim): List<Manners.Span> { val m = s.manners ?: return emptyList(); if (!m.awake || m.kind != Trait.LEVIS) return emptyList(); return m.crossed().filter { m.raised(it) > .004f } }

    fun show(s: Sim, n: Float) {
        val m = s.manners?.takeIf { it.awake }; val q = m?.q; val dt = if (of === s && at >= 0f) (g.clock - at).coerceIn(0f, .2f) else 9f; at = g.clock; of = s
        val white = if (m?.kind == Trait.NEIGE) max(q!!.fall, if (q.cover.isEmpty()) 0f else min(1f, 2f * q.cover.values.sum() / max(1, s.state.roads.size))) else 0f
        frost += (white - frost) * min(1f, dt * .35f)
        gloom += ((if (m?.kind == Trait.MOUSSON) q!!.fall else 0f) - gloom) * min(1f, dt)
        if (m == null || q == null) return
        when (m.kind) {
            Trait.LEVIS -> harbour(s, m, n)
            Trait.CARAVANE -> m.route?.let { t -> for (i in 0 until Manners.CAMELS) { val x = q.s - Manners.PACE * i; if (x > 0f && x < t.length) camel(t.at(x), t.dir(x), i, q.halt > 0f, min(1f, min(x, t.length - x) / 30f), n) } }
            Trait.VACHE, Trait.CHAT -> for (b in q.beasts) beast(m, b, n)
            Trait.FETE -> for (b in s.state.shops) { val z = g.habits.lively(m, b); if (z > .02f) for (i in 0 until 20) { val p = b.body + g.habits.around(i / 20f, 33.4f); val lit = (i + (g.clock * 5f).toInt()) % 3 == 0
                stage.put("lampion", p.x, p.y, 30.6f, 0f, z * if (lit) 1.15f else .85f, Habits.BULB, if (lit) 1.6f + n else .25f, .4f, make = Folk.lampion) } }
            else -> Unit
        }
    }
    /** Ce qui couvre les rues : couleur, rudesse, densite par troncon arrondie au dixieme. */
    class Coat(val color: Int, val rough: Float, val dense: Map<Int, Int>)
    fun coat(s: Sim, n: Float): Coat? { val m = s.manners ?: return null; if (!m.awake) return null
        return when (m.kind) {
            Trait.NEIGE -> Coat(g.mix(0xFFFBFCFF.toInt(), 0xFFAEBBD0.toInt(), n), .85f, m.q.cover.mapValues { (it.value * 10f).roundToInt() }.filterValues { it > 0 })
            Trait.MOUSSON -> (m.q.flood * 10f).roundToInt().let { v -> Coat(g.mix(0xFF6FA9BC.toInt(), 0xFF35596F.toInt(), n), .06f, if (v == 0) emptyMap() else m.low.associateWith { v }) }
            else -> null
        }?.takeIf { it.dense.isNotEmpty() }
    }
    /** Pellicule sur les rues : sa couleur se fond dans celle de la chaussee selon la densite autour de chaque point. */
    fun film(o: Coat, all: List<Int>, lines: List<List<V2>>, drives: List<List<V2>>, under: Int, y: (V2) -> Float, grain: (Float, Float) -> Float): Mesh.() -> Unit = {
        class Bit(val a: V2, val b: V2, val v: Float)
        val bits = all.map { k -> val (i, j) = Cell.ends(k); Bit(Cell.pos(i), Cell.pos(j), (o.dense[k] ?: 0) / 10f) }
        fun lay(w: List<V2>, half: Float) {
            val t = Track(w); val p = t.samples(7f); if (p.size < 2) return
            val near = bits.filter { b -> p.any { distToSegment(it, b.a, b.b) < 34f } }; if (near.none { it.v > 0f }) return
            fun dense(q: V2): Float { var a = 0f; var c = 1e-4f; for (b in near) { val e = max(0f, 1f - distToSegment(q, b.a, b.b) / 32f); a += e * e * e * b.v; c += e * e * e }; return soft(((a / c) * 1.5f - .5f * grain(q.x / 11f, q.y / 11f)).coerceIn(0f, 1f)) }
            var last = IntArray(0)
            for (i in p.indices) {
                val d = (p[min(i + 1, p.size - 1)] - p[max(0, i - 1)]).unit().perp()
                val row = IntArray(5) { c -> val q = p[i] + d * ((c - 2) * half / 2f); val v = dense(q); vertex(q.x, y(p[i]) + 1.93f + .38f * v, q.y, 0f, 1f, 0f, g.mix(under, o.color, v)) }
                if (last.isNotEmpty()) for (c in 0..3) quad(last[c], last[c + 1], row[c + 1], row[c])
                last = row
            }
        }
        for (w in lines) lay(w, 11.4f); for (w in drives) lay(w, 7.4f)
    }
    private fun harbour(s: Sim, m: Manners, n: Float) {
        val tar = g.mix(0xFF8B8C90.toInt(), 0xFF7E818C.toInt(), n)
        for (o in m.crossed()) {
            val z = m.raised(o)
            if (z > .004f) for (e in intArrayOf(-1, 1)) { val foot = o.mid + o.way * (e * o.half); val l = o.half.toInt().toFloat(); stage.put("leaf$l", foot.x, foot.y, high(o.mid + o.way * (e * (o.half + 2f))) + 1.95f, (o.way * -e.toFloat()).yaw(), 1f, tar, 0f, .9f, kx = o.half / l, pitch = z * 1.2f, make = Folk.leaf(l)) }
            val k = g.habits.gate(m, o)
            if (k > .02f) for ((c, x) in g.habits.posts(s, o)) { val d = s.net.lead(c, x); val e = d.perp() * s.net.hand; val p = Cell.pos(c) + d * 16f + e * 14f; val y = high(Cell.pos(c) + d * 16f)
                stage.put("stand", p.x, p.y, y, d.yaw(), min(1f, k * 3f), make = Folk.stand); stage.put("boom", p.x, p.y, y + 7.4f, (e * -1f).yaw(), 1f, glow = 1f + n, pitch = (1f - k) * 1.35f, make = Folk.boom) }
        }
        val t = m.route ?: return; val (p, d) = m.sail() ?: return; val z = min(1f, min(m.q.s, t.length + m.tail - m.q.s) / 40f)
        stage.put("steamer", p.x, p.y, -5f + .5f * sin(g.clock * 1.5f), d.yaw(), z, -1, .1f + n * 1.6f, .5f, pitch = .01f * sin(g.clock * 1.1f), make = Folk.steamer)
        // Vagues d'etrave et panache.
        for (i in 0..3) { val u = (g.clock * .3f + i / 4f) % 1f; for (e in intArrayOf(-1, 1)) { val w = p - d * (22f + 40f * u) + d.perp() * (e * (8f + 14f * u)); stage.put("wake", w.x, w.y, -5.6f, (d.rot(-e * .32f)).yaw(), z * (1f - u), g.mix(-1, 0xFFB9CBD6.toInt(), n), .1f, .4f, ky = .3f, kx = z * (.5f + .6f * u), make = WAKE) } }
        for (i in 0..5) { val u = (g.clock * .34f + i / 6f) % 1f; val w = p - d * (7f + 34f * u); stage.put("puff", w.x, w.y, 25f + 24f * u, 0f, z * (1.6f + 5f * u) * soft((1f - u) * 2.4f), g.mix(0xFFEDEAE2.toInt(), 0xFF6B7180.toInt(), n), .05f, 1f, make = PUFF) }
    }
    private fun leg(p: V2, d: V2, x: Float, z: Float, top: Float, long: Float, thick: Float, swing: Float, tint: Int) { val o = p + d * x + d.perp() * z; stage.put("limb", o.x, o.y, top, d.yaw(), thick, tint, 0f, .9f, ky = long, pitch = swing, make = Folk.limb) }
    private fun swing(w: Float, front: Int, side: Int) = sin(w + (if (front > 0) 0f else PI.toFloat()) + (if (side > 0) 0f else PI.toFloat()))
    private fun camel(p: V2, d: V2, i: Int, still: Boolean, z: Float, n: Float) {
        val w = if (still) i * 1.7f else g.clock * 5f + i * 1.7f; val h = high(p) + .5f * abs(sin(w)); val dim = g.mix(-1, 0xFF9A9CA8.toInt(), n)
        stage.put("camel", p.x, p.y, h, d.yaw(), .92f * z, g.mix(LINE_COLORS[intArrayOf(0, 1, 4)[i % 3]], Kit.INK, .1f * n), n * .1f, .9f, pitch = .03f * sin(w * 2f), roll = .05f * sin(w), make = Folk.camel)
        for (f in intArrayOf(-1, 1)) for (e in intArrayOf(-1, 1)) leg(p, d, f * 5f * z, e * 2.2f, h + 9.2f * z, 9.2f * z, .92f * z, if (still) 0f else .42f * swing(w, f, e), g.mix(0xFFB08A56.toInt(), dim, .1f * n))
    }
    private fun beast(m: Manners, b: Beast, n: Float) {
        val (p, d, low) = m.beast(b); val y = high(p); val w = g.clock * 7f + b.id; val cow = m.kind == Trait.VACHE
        val far = if (b.up < 0f) b.t / 1.2f else (Manners.WALK - (b.t - b.up)) / 1.2f; val z = min(1f, max(0f, far)); val breath = 1f + .025f * sin(g.clock * 2f) * low
        if (cow) {
            val long = lerp(6.4f, 1.2f, soft(low)); val coat = g.mix(0xFFF1EADC.toInt(), 0xFFA9ABB6.toInt(), n)
            stage.put("cow", p.x, p.y, y + long + .35f * abs(sin(w)) * (1f - low), d.yaw(), 1.15f * z, coat, n * .05f, .9f, ky = 1.15f * z * breath, make = Folk.cow)
            for (f in intArrayOf(-1, 1)) for (e in intArrayOf(-1, 1)) leg(p, d, f * 7f * z, e * 3.2f * z * (1f + .5f * low), y + long + 2.6f, long + 2.6f, 1.2f * z, .4f * swing(w, f, e) * (1f - low), coat)
        } else {
            val coat = g.mix(g.habits.coat(b), 0xFF6B6E7C.toInt(), .3f * n)
            if (low > .5f) stage.put("nap", p.x, p.y, y + 1.6f, d.yaw(), 1.35f * soft((low - .5f) * 2f), coat, n * .05f, .95f, ky = 1.35f * breath, make = Folk.nap)
            else { val u = 1.35f * z * (1f - low); stage.put("cat", p.x, p.y, y + .3f * abs(sin(w)), d.yaw(), u, coat, n * .05f, .95f, make = Folk.cat); for (f in intArrayOf(-1, 1)) for (e in intArrayOf(-1, 1)) leg(p, d, f * 4.4f * u, e * 1.5f * u, y + 4.4f * u, 4.4f * u, .75f * u, .5f * swing(w * 1.4f, f, e), coat) }
        }
    }
    internal companion object {
        val WAKE: Mesh.() -> Unit = { pill(-9f, 9f, -1.3f, 1.3f, 1.3f, 0f, 1f, .4f, Kit.PAPER) }
        val PUFF: Mesh.() -> Unit = { ball(0f, 0f, 0f, 1f, Kit.tone(1f), .9f, 10) }
    }
}
