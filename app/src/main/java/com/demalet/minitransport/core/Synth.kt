package com.demalet.minitransport.core

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

enum class Timbre { BOIS, VERRE, CORDE, FEUTRE, SOUFFLE, NAPPE, CLIC }

/** Synthetiseur temps reel : tout le son du jeu est calcule ici, aucun enregistrement. */
class Synth(private val rate: Int = 48000) {
    private class Voice(val t: Timbre, val f: Float, val vel: Float, val pan: Float, var wait: Int, val dur: Float) {
        var n = 0
        var ph = 0.0
        var ph2 = 0.0
        var lp = 0f
        var string: FloatArray? = null
        var li = 0
    }

    private val voices = ArrayList<Voice>()
    private val pending = ConcurrentLinkedQueue<Voice>()
    @Volatile var volume = 0.8f
    /** 0 = jour, 1 = nuit : le timbre s'assombrit. */
    @Volatile var night = 0f
    /** Secondes entre le calcul d'un son et sa sortie du haut-parleur : l'image attend d'autant. */
    @Volatile var latency = 0f
    private var fl = 0f
    private var fr = 0f
    private val combs = intArrayOf(1687, 1931, 2053, 2251, 2399, 2647).map { FloatArray(it * rate / 48000) }
    private val ci = IntArray(6)
    private val damp = FloatArray(6)
    private val noise = java.util.Random(5)

    fun play(t: Timbre, midi: Float, vel: Float, pan: Float = 0f, delay: Float = 0f, dur: Float = 1f) {
        pending += Voice(t, 440f * 2f.pow((midi - 69) / 12), vel, pan.coerceIn(-1f, 1f), (delay * rate).toInt(), dur)
    }

    private fun sample(v: Voice): Float {
        val x = v.n / rate.toFloat()
        val w = 2 * PI * v.f / rate
        v.ph += w
        val attack = min(1f, x / .004f)
        return when (v.t) {
            Timbre.BOIS -> {
                v.ph2 += w * 3.93
                attack * (sin(v.ph).toFloat() * exp(-x * 6.5f) + .28f * sin(v.ph2).toFloat() * exp(-x * 22f))
            }
            Timbre.VERRE -> {
                v.ph2 += w * 2.76
                attack * .7f * sin(v.ph + 1.1 * exp(-x * 4f) * sin(v.ph2)).toFloat() * exp(-x * 2.4f)
            }
            Timbre.FEUTRE -> {
                v.ph2 += w
                min(1f, x / .012f) * exp(-x * 3f) * sin(v.ph + .9 * exp(-x * 7f) * sin(v.ph2)).toFloat()
            }
            Timbre.CORDE -> {
                val l = v.string ?: FloatArray(max(8, (rate / v.f).toInt())).also { a ->
                    var p = 0f
                    for (i in a.indices) { p += .45f * ((noise.nextFloat() * 2 - 1) - p); a[i] = p }
                    v.string = a
                }
                val a = l[v.li]
                val j = (v.li + 1) % l.size
                l[v.li] = (a + l[j]) * .4975f
                v.li = j
                attack * a * 1.5f
            }
            Timbre.SOUFFLE -> {
                v.lp += .12f * ((noise.nextFloat() * 2 - 1) - v.lp)
                val e = min(1f, x / .09f) * exp(-max(0f, x - .25f) * 4f)
                e * (.75f * sin(v.ph + .12 * sin(2 * PI * 5 * x)).toFloat() + .16f * v.lp)
            }
            Timbre.NAPPE -> {
                v.ph2 += w * 1.004
                val e = min(1f, x / 1.6f) * ((v.dur - x) / 2f).coerceIn(0f, 1f)
                e * .5f * (sin(v.ph) + sin(v.ph2) + .22 * sin(v.ph * 2)).toFloat()
            }
            Timbre.CLIC -> {
                v.lp += .35f * ((noise.nextFloat() * 2 - 1) - v.lp)
                exp(-x * 90f) * (v.lp * .8f + .6f * sin(v.ph).toFloat())
            }
        }
    }

    private fun life(v: Voice) = when (v.t) {
        Timbre.BOIS -> 1.1f; Timbre.VERRE -> 2.6f; Timbre.CORDE -> 2.2f; Timbre.FEUTRE -> 2f
        Timbre.SOUFFLE -> 1.8f; Timbre.NAPPE -> v.dur; Timbre.CLIC -> .09f
    }

    /** Remplit out (stereo entrelacee, de -1 a 1). */
    fun render(out: FloatArray) {
        while (true) { val v = pending.poll() ?: break; if (voices.size < 40) voices += v }
        val cut = .55f - .3f * night
        var i = 0
        while (i < out.size) {
            var l = 0f
            var r = 0f
            for (k in voices.indices) {
                val v = voices[k]
                if (v.wait > 0) { v.wait--; continue }
                val s = sample(v) * v.vel
                v.n++
                l += s * (1 - max(0f, v.pan) * .7f)
                r += s * (1 + min(0f, v.pan) * .7f)
            }
            fl += cut * (l - fl)
            fr += cut * (r - fr)
            val send = (fl + fr) * .5f
            var wl = 0f
            var wr = 0f
            for (c in combs.indices) {
                val b = combs[c]
                val o = b[ci[c]]
                damp[c] += .38f * (o - damp[c])
                b[ci[c]] = send * .22f + damp[c] * .83f
                ci[c] = (ci[c] + 1) % b.size
                if (c % 2 == 0) wl += o else wr += o
            }
            out[i] = tanh((fl + wl * .5f) * volume)
            out[i + 1] = tanh((fr + wr * .5f) * volume)
            i += 2
        }
        voices.removeAll { it.wait <= 0 && it.n > life(it) * rate }
    }
}

/**
 * Transforme la vie du reseau en musique : chaque ligne a son timbre, chaque arret sa hauteur,
 * les notes se posent sur une grille et l'harmonie tourne lentement.
 */
class Conductor(private val synth: Synth) {
    private val harmony = arrayOf(
        intArrayOf(50, 57, 60, 64, 65, 69), intArrayOf(46, 53, 57, 60, 62, 65), intArrayOf(43, 50, 53, 58, 60, 65),
        intArrayOf(48, 55, 58, 62, 64, 67), intArrayOf(50, 57, 59, 64, 66, 69), intArrayOf(45, 52, 55, 60, 62, 64))
    private val voices = arrayOf(Timbre.BOIS, Timbre.FEUTRE, Timbre.CORDE, Timbre.VERRE, Timbre.SOUFFLE, Timbre.BOIS, Timbre.FEUTRE)
    private val octave = intArrayOf(12, 0, 0, 12, 12, 0, 12)
    private var clock = 0f
    private var chord = -1
    private var lastPad = -99f
    private val lastNote = HashMap<Int, Float>()
    /** Temps laisse a l'image avant la note : court pour un pas, long pour une grue. */
    var lead = .11f
    /** Delai d'une grue : le temps d'aller chercher le conteneur. */
    val haul = .5f

    private fun grid(div: Float = GRID): Float { val r = clock % div; return if (r < .012f) 0f else div - r }
    private fun tone(i: Int): Float {
        val c = harmony[max(0, chord)]
        return (c[i.mod(c.size)] + 12 * i.floorDiv(c.size).coerceIn(0, 1)).toFloat()
    }
    private fun pan(x: Float) = (x / WORLD_W * 2 - 1) * .7f

    /** Prochain temps de la grille, au moins min secondes plus tard. */
    private fun soon(div: Float, min: Float): Float { var r = grid(div); while (r < min) r += div; return r }

    /** Intensite du battement d'alerte entendu en ce moment, de 1 (le coup) a 0. */
    fun beat(): Float { val t = (clock - synth.latency).mod(PULSE); return min(1f, t / .03f) * exp(-t * 6f) }
    private var lastPulse = 0

    /** alarm : la station la plus chargee, de 0 a 1. */
    fun tick(dt: Float, lines: Int, playing: Boolean, alarm: Float = 0f) {
        clock += dt
        val n = (clock / PULSE).toInt()
        if (n != lastPulse) {
            lastPulse = n
            if (playing && alarm > 0f) synth.play(Timbre.BOIS, tone(0) - (if (n % 2 == 0) 0 else 5), .07f + .16f * alarm)
        }
        if (playing && clock - lastPad > BAR) {
            lastPad = clock
            chord = (chord + 1) % harmony.size
            val c = harmony[chord]
            fun pad(i: Int, up: Int, vel: Float, pan: Float) = synth.play(Timbre.NAPPE, c[i].toFloat() + up, vel, pan, dur = BAR + 2.5f)
            pad(0, 12, .034f, -.2f)
            pad(1, 0, .034f, .3f)
            if (lines >= 3) pad(3, 0, .035f, -.4f)
            if (lines >= 5) pad(4, 12, .022f, .4f)
        }
    }

    /** Joue l'evenement et rend le delai avant sa note : l'animation frappe au meme instant. */
    fun on(e: Event): Float {
        when (e) {
            is Event.Arrive -> {
                val d = grid()
                val at = clock + d
                if ((lastNote[e.line] ?: -1f) >= at - .01f) return d
                lastNote[e.line] = at
                val k = e.line % voices.size
                synth.play(voices[k], tone(e.stop + 1) + octave[k], .21f, pan(e.x), d)
                return d
            }
            is Event.Board -> {
                // Chaque voyageur qui monte ajoute un degre.
                val d = soon(GRID / 2, lead)
                synth.play(Timbre.CLIC, tone(e.seat % 6) + 24, .06f, pan(e.x), d)
                synth.play(Timbre.BOIS, tone(e.seat % 6) + 24, .035f, pan(e.x), d)
                return d
            }
            is Event.Delivered -> {
                val d = soon(GRID / 2, lead)
                synth.play(Timbre.VERRE, tone(2 + e.kind.ordinal % 4) + 24, .085f, pan(e.x), d)
                return d
            }
            is Event.Change -> {
                val d = soon(GRID / 2, lead)
                synth.play(Timbre.CLIC, tone(1) + 12, .05f, pan(e.x), d)
                return d
            }
            is Event.Spawn -> {
                val d = grid(GRID / 2)
                synth.play(Timbre.CLIC, tone(3) + 24, .022f, pan(e.x), d)
                return d
            }
            is Event.NewStation -> {
                // Plusieurs stations d'un coup : elles se posent l'une apres l'autre.
                val d = max(soon(GRID, 0f), nextStation - clock)
                nextStation = clock + d + GRID * 2
                synth.play(Timbre.FEUTRE, tone(1) + 12, .13f, delay = d)
                synth.play(Timbre.FEUTRE, tone(4) + 12, .13f, delay = d + GRID)
                return d
            }
            is Event.Linked -> {
                synth.play(Timbre.CORDE, tone(e.count) + 12, .26f)
                // Boucle fermee : une note par arret, le long de la ligne.
                if (e.loop) for (i in 1..min(8, e.count)) synth.play(Timbre.CORDE, tone(e.count + i) + 12, .15f, delay = i * GRID / 2)
            }
            is Event.TakeOff -> {
                val d = grid()
                for (i in 0..3) synth.play(Timbre.SOUFFLE, tone(i) + 12, .07f, pan(e.x), d + i * GRID / 2)
                return d
            }
            is Event.Unlocked -> for (i in 0..7) synth.play(Timbre.VERRE, tone(i) + 12, .12f, delay = i * GRID / 2)
            // Etoile : arpege qui monte d'autant plus haut que le rang, puis l'accord tenu.
            is Event.Medal -> { for (i in 0..5 + e.rank) synth.play(Timbre.VERRE, tone(i) + 12, .12f, delay = i * GRID / 2); for (i in 0..2) synth.play(Timbre.CORDE, tone(2 * i), .2f, delay = (6 + e.rank) * GRID / 2) }
            is Event.Milestone -> for (i in 0..5) synth.play(Timbre.CORDE, tone(i) + 12, .16f, delay = i * GRID / 2)
            is Event.Pin -> { val d = grid(GRID / 2); synth.play(Timbre.CLIC, tone(5) + 12, .03f, pan(e.x), d); return d }
            is Event.Picked -> { val d = soon(GRID / 2, lead); synth.play(Timbre.CORDE, tone(3) + 24, .07f, pan(e.x), d); return d }
            is Event.NewHouse -> { val d = grid(GRID / 2); synth.play(Timbre.BOIS, tone(2) + 12, .11f, pan(e.x), d); return d }
            is Event.NewShop -> { val d = grid(); for (i in 0..2) synth.play(Timbre.FEUTRE, tone(i * 2) + 12, .12f, pan(e.x), d + i * GRID / 2); return d }
            // Corne de brume : deux notes graves tenues.
            // Carillon de quai, tres discret.
            is Event.Chime -> { val d = grid(GRID / 2); for (i in 0..2) synth.play(Timbre.VERRE, tone(4 - 2 * i) + 12, .05f, pan(e.x), d + i * GRID / 2); return d }
            is Event.Horn -> { val d = grid(); for (i in 0..1) synth.play(Timbre.FEUTRE, tone(0) - 12 + 7 * i, .16f, pan(e.x), d + i * .05f, 2.2f); return d }
            // Ouvrage pose : accord grave pour le courant, goutte pour l'eau ; un abonne, deux notes de bois.
            is Event.NewNode -> { val d = max(soon(GRID, 0f), nextStation - clock); nextStation = clock + d + GRID
                val v = if (e.kind.client) Timbre.BOIS else if (e.kind.takes(Flux.WATER)) Timbre.VERRE else Timbre.CORDE
                for (i in 0..1) synth.play(v, tone(1 + 3 * i) + 12, .13f, pan(e.x), d + i * GRID / 2); return d }
            is Event.Wired -> for (i in 0..2) synth.play(if (e.flux == Flux.POWER) Timbre.CORDE else Timbre.VERRE, tone(i + 1) + 12, if (e.flux == Flux.POWER) .19f else .13f, pan(e.x), i * GRID / 2)
            is Event.Unwired -> for (i in 0..1) synth.play(Timbre.CORDE, tone(3 - 3 * i), .16f, pan(e.x), i * .09f)
            is Event.Tripped -> { val d = grid(GRID / 2); for (i in 0..2) synth.play(if (e.flux == Flux.POWER) Timbre.BOIS else Timbre.SOUFFLE, tone(4 - 2 * i), .2f, pan(e.x), d + i * GRID / 2); return d }
            is Event.Reset -> for (i in 0..2) synth.play(Timbre.CORDE, tone(2 * i) + 12, .2f, pan(e.x), i * GRID / 2)
            is Event.Doubled -> for (i in 0..1) synth.play(Timbre.CORDE, tone(2 + 2 * i) + 12, .2f, pan(e.x), i * GRID / 2)
            is Event.Bell -> for (i in 0..1) synth.play(Timbre.VERRE, tone(4 - i) + 24, .15f, pan(e.x), i * .13f)
            is Event.Tap -> synth.play(Timbre.CLIC, tone(e.note) + 24, .09f)
            is Event.Grab -> synth.play(Timbre.BOIS, tone(0) + 24, .06f, pan(e.x))
            is Event.Placed -> {
                synth.play(Timbre.CORDE, tone(1) + 12, .2f, pan(e.x))
                synth.play(Timbre.CORDE, tone(3) + 12, .2f, pan(e.x), GRID / 2)
            }
            Event.Back -> synth.play(Timbre.FEUTRE, tone(0) + 12, .09f)
            Event.Unlinked -> {
                synth.play(Timbre.CORDE, tone(3), .18f)
                synth.play(Timbre.CORDE, tone(0), .18f, delay = .09f)
            }
            // Les portes, puis l'eau qui monte ou descend.
            is Event.Sluice -> { val d = grid(GRID / 2); synth.play(Timbre.BOIS, tone(0) - 5, .07f, pan(e.x), d); for (i in 0..2) synth.play(Timbre.FEUTRE, tone(if (e.up) i else 2 - i), .055f, pan(e.x), d + (i + 1) * GRID / 2); return d }
            is Event.Refused -> {
                synth.play(Timbre.BOIS, 46f, .24f)
                synth.play(Timbre.BOIS, 45f, .24f, delay = .1f)
            }
            is Event.Alarm -> {
                val d = grid()
                repeat(3) { synth.play(Timbre.BOIS, tone(5) + 12, .16f, delay = d + it * GRID) }
                return d
            }
            Event.DayEnd -> for (i in 0..4) synth.play(Timbre.VERRE, tone(i) + 12, .11f, delay = i * GRID)
            Event.GiftTaken -> {
                synth.play(Timbre.CORDE, tone(2) + 12, .2f)
                synth.play(Timbre.CORDE, tone(4) + 12, .2f, delay = GRID / 2)
            }
            Event.Over -> for (i in 0..5) synth.play(Timbre.FEUTRE, tone(5 - i), .18f, delay = i * GRID * 2)
        }
        return 0f
    }
    private var nextStation = 0f

    companion object {
        const val GRID = .1786f
        const val BAR = GRID * 48
        /** Battement d'alerte. */
        const val PULSE = GRID * 4
    }
}
