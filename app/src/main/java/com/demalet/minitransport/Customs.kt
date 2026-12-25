package com.demalet.minitransport

import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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
        frost += (white - frost) * min(1f, dt * .35f); gloom += ((if (m?.kind == Trait.MOUSSON) q!!.fall else 0f) - gloom) * min(1f, dt)
        if (m == null || q == null) return
        when (m.kind) {
            Trait.NEIGE -> for ((k, v) in q.cover) if (v > .04f) sheet(s, k, soft(v), g.mix(-1, 0xFFAEBBD0.toInt(), n), .85f, .35f + 1.25f * soft(v), .35f + .62f * soft(v))
            Trait.MOUSSON -> if (q.flood > .04f) for (k in m.low) sheet(s, k, 1f, g.mix(0xFF6FA9BC.toInt(), 0xFF35596F.toInt(), n), .06f, .15f + 1.1f * soft(q.flood), .5f + .62f * soft(q.flood))
            Trait.LEVIS -> harbour(s, m, n)
            Trait.CARAVANE -> m.route?.let { t -> for (i in 0 until Manners.CAMELS) { val x = q.s - 17f * i; if (x > 0f && x < t.length) camel(t.at(x), t.dir(x), i, q.halt > 0f, min(1f, min(x, t.length - x) / 30f), n) } }
            Trait.VACHE, Trait.CHAT -> for (b in q.beasts) beast(m, b, n)
            Trait.FETE -> for (b in s.state.shops) { val z = g.habits.lively(m, b); if (z > .02f) for (i in 0 until 20) { val p = b.body + g.habits.around(i / 20f, 33.4f); val lit = (i + (g.clock * 5f).toInt()) % 3 == 0
                stage.put("lampion", p.x, p.y, 30.6f, 0f, z * if (lit) 1.15f else .85f, Habits.BULB, if (lit) 1.6f + n else .25f, .4f, make = Folk.lampion) } }
            else -> Unit
        }
    }
    /** Nappe sur tout un troncon, posee sur la chaussee. */
    private fun sheet(s: Sim, k: Int, z: Float, tint: Int, rough: Float, tall: Float, wide: Float) {
        val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val m = (a + b) * .5f; val l = a.dist(b); val ha = high(a); val hb = high(b); val h = max(high(m), (ha + hb) / 2)
        val home = i in s.net.homes || j in s.net.homes
        stage.put(if (l > 60f) "driftlong" else "drift", m.x, m.y, h + 1.75f, (b - a).yaw(), wide * if (home) .9f else 1.12f, tint, 0f, rough, ky = tall, kx = .8f + .2f * z, pitch = if (ha == hb) 0f else atan((hb - ha) / l), make = Folk.drift(if (l > 60f) 70.7f else 50f))
    }
    private fun harbour(s: Sim, m: Manners, n: Float) {
        val tar = g.mix(0xFF8B8C90.toInt(), 0xFF7E818C.toInt(), n)
        for (o in m.crossed()) {
            val z = m.raised(o)
            if (z > .004f) for (e in intArrayOf(-1, 1)) { val foot = o.mid + o.way * (e * o.half); val l = o.half.toInt().toFloat(); stage.put("leaf$l", foot.x, foot.y, high(o.mid + o.way * (e * (o.half + 2f))) + 1.95f, (o.way * -e.toFloat()).yaw(), 1f, tar, 0f, .9f, kx = o.half / l, pitch = z * 1.2f, make = Folk.leaf(l)) }
            val k = g.habits.gate(m, o)
            if (k > .02f) for ((c, x) in g.habits.posts(s, o)) { val d = s.net.lead(c, x); val e = d.perp(); val p = Cell.pos(c) + d * 16f + e * 14f; val y = high(Cell.pos(c) + d * 16f)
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
        stage.put("camel", p.x, p.y, h, d.yaw(), 1.05f * z, g.mix(LINE_COLORS[intArrayOf(0, 1, 4)[i % 3]], Kit.INK, .1f * n), n * .1f, .9f, pitch = .03f * sin(w * 2f), roll = .05f * sin(w), make = Folk.camel)
        for (f in intArrayOf(-1, 1)) for (e in intArrayOf(-1, 1)) leg(p, d, f * 5.4f * z, e * 2.4f, h + 10f * z, 10f * z, 1f * z, if (still) 0f else .42f * swing(w, f, e), g.mix(0xFFB08A56.toInt(), dim, .1f * n))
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
    private companion object {
        val WAKE: Mesh.() -> Unit = { pill(-9f, 9f, -1.3f, 1.3f, 1.3f, 0f, 1f, .4f, Kit.PAPER) }
        val PUFF: Mesh.() -> Unit = { ball(0f, 0f, 0f, 1f, Kit.tone(1f), .9f, 10) }
    }
}
