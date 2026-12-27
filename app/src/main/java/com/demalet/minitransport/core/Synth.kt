package com.demalet.minitransport.core

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

enum class Timbre { BOIS, VERRE, CORDE, FEUTRE, SOUFFLE, NAPPE, CLIC }

/**
 * Synthetiseur temps reel : tout le son du jeu est calcule ici, aucun enregistrement.
 * Il tourne sans arret pendant une partie : une table remplace les sinus, un produit remplace les exponentielles, et chaque voix
 * remplit son bloc d'un trait. Le telephone n'a presque rien a faire, et ne chauffe pas pour lui.
 */
class Synth(private val rate: Int = 48000) {
    private class Voice(val t: Timbre, val f: Float, val vel: Float, val pan: Float, var wait: Int, val dur: Float) {
        var n = 0
        /** Phases, en tours. */
        var ph = 0f
        var ph2 = 0f
        /** Enveloppes qui s'eteignent. */
        var e1 = 1f
        var e2 = 1f
        var e3 = 1f
        var lp = 0f
        var string: FloatArray? = null
        var li = 0
        /** Reste de periode : la corde est accordee entre deux echantillons. */
        var fine = 0f
        var x1 = 0f
        var y1 = 0f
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
    private val combs = intArrayOf(1687, 1931, 2053, 2251, 2399, 2647).map { FloatArray(it * rate / 48000) }.toTypedArray()
    private val ci = IntArray(6)
    private val damp = FloatArray(6)
    /** Diffusion : la salle devient un souffle, sans echo distinct. */
    private val smear = intArrayOf(556, 441, 341, 579, 464, 364).map { FloatArray(it * rate / 48000) }.toTypedArray()
    private val si = IntArray(6)
    private fun diffuse(x: Float, from: Int): Float { var a = x
        for (k in from until from + 3) { val b = smear[k]; val i = si[k]; val o = b[i]; val u = a + .5f * o; b[i] = u; si[k] = if (i + 1 == b.size) 0 else i + 1; a = o - .5f * u }
        return a }
    /** Niveau moyen : quand tout joue a la fois, l'ensemble baisse au lieu de saturer. */
    private var level = 0f
    /** Secondes de silence : la salle s'est tue, plus rien a calculer. */
    private var quiet = 0
    private var left = FloatArray(0)
    private var right = FloatArray(0)
    private var seed = 5
    private fun noise(): Float { seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5); return seed * 4.656613e-10f }

    /** Sortie fermee : un son demande maintenant ne doit pas surgir plus tard. */
    @Volatile var live = true
    /** Rien ne sonne et rien n'attend, ou le son est coupe : la sortie peut se reposer. */
    val idle get() = pending.isEmpty() && voices.isEmpty() && quiet > rate * 4 || volume == 0f && gain < .0005f
    private var gain = -1f
    /** Tout oublier avant de rouvrir la sortie. */
    fun reset() { pending.clear(); voices.clear(); for (b in combs) b.fill(0f); for (b in smear) b.fill(0f); damp.fill(0f); fl = 0f; fr = 0f; level = 0f; gain = 0f }
    /** Son coupe : les demandes se perdent, au lieu de s'entasser. */
    fun hush() { if (volume == 0f) { pending.clear(); voices.clear() } }

    fun play(t: Timbre, midi: Float, vel: Float, pan: Float = 0f, delay: Float = 0f, dur: Float = 1f) {
        if (!live) return
        pending += Voice(t, 440f * 2f.pow((midi - 69) / 12), vel, pan.coerceIn(-1f, 1f), (delay * rate).toInt(), dur)
    }

    /** Sinus d'un angle en tours, positif. */
    private fun wave(turn: Float): Float { val q = (turn - turn.toInt()) * TABLE; val i = q.toInt(); val a = SINE[i]; return a + (SINE[i + 1] - a) * (q - i) }
    /** Ce qui reste d'une enveloppe d'un echantillon a l'autre. */
    private fun fade(k: Float) = exp(-k / rate)
    private fun pluck(v: Voice): FloatArray { val d = rate / v.f - .5f; var n = d.toInt(); var q = d - n; if (q < .2f) { n--; q += 1f }
        v.fine = (1 - q) / (1 + q)
        return FloatArray(max(8, n)).also { a -> var p = 0f; repeat(2) { for (i in a.indices) { p += .26f * (noise() - p); a[i] = p } }; val m = a.average().toFloat(); for (i in a.indices) a[i] -= m; v.string = a } }

    /** Ajoute une voix au bloc, de l'echantillon from au dernier. */
    private fun sound(v: Voice, from: Int, size: Int) {
        val gl = v.vel * (1 - max(0f, v.pan) * .7f); val gr = v.vel * (1 + min(0f, v.pan) * .7f)
        val inv = 1f / rate; val step = v.f / rate; var n = v.n; var p = v.ph; var e1 = v.e1; var e2 = v.e2; var e3 = v.e3; val l = left; val r = right
        // Des partiels entiers, une attaque ronde : rien ne frotte, rien ne claque.
        when (v.t) {
            Timbre.BOIS -> { val d1 = fade(5f); val d2 = fade(26f)
                for (i in from until size) { p += step; if (p >= 1f) p -= 1f; val s = min(1f, n * inv / .007f) * (wave(p) * e1 + .13f * wave(p * 4) * e2); e1 *= d1; e2 *= d2; n++; l[i] += s * gl; r[i] += s * gr } }
            Timbre.VERRE -> { val d1 = fade(2f); val d2 = fade(5f); val d3 = fade(9f)
                for (i in from until size) { p += step; if (p >= 1f) p -= 1f; val s = min(1f, n * inv / .01f) * .8f * (wave(p) * e1 + .16f * wave(p * 2) * e2 + .06f * wave(p * 3) * e3); e1 *= d1; e2 *= d2; e3 *= d3; n++; l[i] += s * gl; r[i] += s * gr } }
            Timbre.FEUTRE -> { val d1 = fade(2.6f); val d2 = fade(6f); val bend = .55f / TURN
                for (i in from until size) { p += step; if (p >= 1f) p -= 1f; val s = min(1f, n * inv / .022f) * e1 * wave(p + 1f + bend * e2 * wave(p)); e1 *= d1; e2 *= d2; n++; l[i] += s * gl; r[i] += s * gr } }
            Timbre.CORDE -> { val b = v.string ?: pluck(v); var k = v.li; val m = b.size; val fine = v.fine; var lp = v.lp; var x1 = v.x1; var y1 = v.y1
                for (i in from until size) { val a = b[k]; val u = (a + lp) * .4982f; lp = a; y1 = fine * u + x1 - fine * y1; x1 = u; b[k] = y1; if (++k == m) k = 0
                    val x = n * inv; val s = min(1f, x / .006f) * ((PLUCK - x) / .4f).coerceIn(0f, 1f) * a * 1.9f; n++; l[i] += s * gl; r[i] += s * gr }
                v.li = k; v.lp = lp; v.x1 = x1; v.y1 = y1 }
            Timbre.SOUFFLE -> { var lp = v.lp; val d1 = fade(3f); val sway = .06f / TURN
                for (i in from until size) { val x = n * inv; p += step; if (p >= 1f) p -= 1f; lp += .08f * (noise() - lp); if (x > .3f) e1 *= d1
                    val s = min(1f, x / .16f) * e1 * (.75f * wave(p + 1f + sway * wave(4 * x)) + .08f * lp); n++; l[i] += s * gl; r[i] += s * gr }
                v.lp = lp }
            Timbre.NAPPE -> { var q = v.ph2; val near = step * 1.0022f
                for (i in from until size) { val x = n * inv; p += step; if (p >= 1f) p -= 1f; q += near; if (q >= 1f) q -= 1f
                    val e = min(1f, x / 2.8f) * ((v.dur - x) / 3.4f).coerceIn(0f, 1f)
                    val s = e * e * (3 - 2 * e) * .5f * (wave(p) + wave(q) + .3f * wave(p * 2) + .16f * wave(q * 3) + .07f * wave(p * 4)); n++; l[i] += s * gl; r[i] += s * gr }
                v.ph2 = q }
            Timbre.CLIC -> { var lp = v.lp; val d1 = fade(60f)
                for (i in from until size) { p += step; if (p >= 1f) p -= 1f; lp += .35f * (noise() - lp); val s = min(1f, n * inv / .002f) * e1 * (lp * .3f + .7f * wave(p)); e1 *= d1; n++; l[i] += s * gl; r[i] += s * gr }
                v.lp = lp }
        }
        v.n = n; v.ph = p; v.e1 = e1; v.e2 = e2; v.e3 = e3
    }

    private fun life(v: Voice) = when (v.t) {
        Timbre.BOIS -> 1.1f; Timbre.VERRE -> 2.6f; Timbre.CORDE -> PLUCK; Timbre.FEUTRE -> 2f
        Timbre.SOUFFLE -> 1.8f; Timbre.NAPPE -> v.dur; Timbre.CLIC -> .12f
    }

    /** Tangente hyperbolique, a un dix-millieme pres : la saturation douce de la sortie. */
    private fun soft(x: Float): Float { if (x > 4.9f) return 1f; if (x < -4.9f) return -1f; val s = x * x
        return (x * (135135f + s * (17325f + s * (378f + s))) / (135135f + s * (62370f + s * (3150f + s * 28f)))).coerceIn(-1f, 1f) }

    /** Remplit out (stereo entrelacee, de -1 a 1). */
    fun render(out: FloatArray) {
        while (true) { val v = pending.poll() ?: break; if (voices.size < 28) voices += v }
        val size = out.size / 2
        if (voices.isNotEmpty()) quiet = 0 else if (quiet > rate * 4) { out.fill(0f); return }
        if (left.size != size) { left = FloatArray(size); right = FloatArray(size) } else { left.fill(0f); right.fill(0f) }
        for (k in voices.indices) { val v = voices[k]; if (v.wait >= size) { v.wait -= size; continue }; val from = v.wait; v.wait = 0; sound(v, from, size) }
        val cut = .42f - .2f * night; val vol = volume; if (gain < 0f) gain = vol; var gain = gain; var fl = fl; var fr = fr; var level = level
        for (i in 0 until size) {
            fl += cut * (left[i] - fl)
            fr += cut * (right[i] - fr)
            val send = (fl + fr) * .1f
            var wl = 0f
            var wr = 0f
            for (c in 0..5) {
                val b = combs[c]; val j = ci[c]; val o = b[j]; val d = damp[c] + .3f * (o - damp[c])
                damp[c] = d; b[j] = send + d * .87f; ci[c] = if (j + 1 == b.size) 0 else j + 1
                if (c and 1 == 0) wl += o else wr += o
            }
            val a = fl * .85f + diffuse(wl, 0) * .5f; val b = fr * .85f + diffuse(wr, 3) * .5f; val m = max(abs(a), abs(b))
            level += (if (m > level) .004f else .00003f) * (m - level)
            gain += .002f * (vol - gain)
            val g = gain * 1.3f * if (level > .2f) sqrt(.2f / level) else 1f
            out[2 * i] = soft(a * g)
            out[2 * i + 1] = soft(b * g)
            if (m < 1e-5f) quiet++ else quiet = 0
        }
        this.fl = fl; this.fr = fr; this.level = level; this.gain = gain
        voices.removeAll { it.wait <= 0 && it.n > life(it) * rate }
    }
    private companion object { const val PLUCK = 2.2f; const val TABLE = 4096; const val TURN = 6.2831855f; val SINE = FloatArray(TABLE + 2) { sin(2 * PI * it / TABLE).toFloat() } }
}

/**
 * Transforme la vie du reseau en musique calme. Toutes les notes viennent d'une gamme de cinq sons qui s'accordent
 * entre eux ; la basse tourne lentement dessous, et la tonalite glisse d'une seule note a la fois.
 * Plus la ville est grande, plus chacun attend son tour et joue doucement : jamais plus de notes, seulement d'autres.
 */
class Conductor(private val synth: Synth) {
    /** Couleur d'une region : sa gamme et sa suite d'accords, basse et quinte. Cinq notes et jamais de demi-ton : rien ne frotte, quoi que joue la ville. */
    enum class Mood(val degrees: IntArray, val roots: IntArray) {
        CLAIR(intArrayOf(0, 2, 4, 7, 9), intArrayOf(0, 9, 5, 2)),
        NORD(intArrayOf(0, 3, 5, 7, 10), intArrayOf(0, 8, 3, 10)),
        SABLE(intArrayOf(0, 2, 5, 7, 10), intArrayOf(0, 10, 5, 7)),
        ORIENT(intArrayOf(0, 2, 5, 7, 9), intArrayOf(0, 5, 7, 2)),
        SUD(intArrayOf(0, 2, 4, 7, 9), intArrayOf(9, 2, 5, 0));
        companion object {
            private val nord = setOf("berlin", "newyork", "lasvegas", "sanfrancisco", "petersbourg", "budapest", "montreal")
            private val sable = setOf("lecaire", "istanbul", "jaipur")
            private val orient = setOf("tokyo", "osaka", "hongkong", "bangkok")
            private val sud = setOf("rome", "rio")
            internal val named = nord + sable + orient + sud
            fun of(city: String) = when (city) { in nord -> NORD; in sable -> SABLE; in orient -> ORIENT; in sud -> SUD; else -> CLAIR }
        }
    }
    private var mood = Mood.CLAIR
    /** Tonalites voisines : quatre notes sur cinq restent. */
    private val keys = intArrayOf(2, 7, 0, 7, 2, 9, 4, 9)
    /** Deux villes voisines ne partent ni du meme ton, ni de la meme place dans la gamme. */
    private var first = 0; private var shift = 0
    fun tune(city: String) { mood = Mood.of(city); val h = city.sumOf { it.code }; first = h % keys.size; shift = h / 8 % 3; bar = -1; lastPad = -99f; pool = scale(keys[first]) }
    private var pool = scale(keys[0])
    private var root = 50
    /** Les menus sonnent dans le ton de la musique qui s'eteint : la note demandee glisse au degre le plus proche. */
    fun menu(t: Timbre, midi: Float, vel: Float) = synth.play(t, near(midi.roundToInt())?.toFloat() ?: midi, vel)
    internal fun near(m: Int) = listOf(0, -1, 1, -2, 2).map { m + it }.firstOrNull { n -> pool.any { (it.toInt() - n).mod(12) == 0 } }
    /** La voix d'une ligne : sa petite phrase, celle que jouent ses arrets. */
    fun voice(line: Int) { val k = line.mod(voices.size); for (i in phrase.indices) synth.play(voices[k], tone(home[k] + shift + phrase[i]), .12f, delay = i * GRID) }
    /** Fin de partie : une etoile gagnee, un verre ; la derniere pose l'accord. */
    fun star(i: Int, last: Boolean) { synth.play(Timbre.VERRE, tone(2 + 2 * i), .11f); if (last) for (k in 0..2) synth.play(Timbre.CORDE, tone(2 * k), .12f, delay = GRID) }
    /** Fin de la fete en cours : le soir attend qu'elle soit passee. */
    private var feast = -9f
    private var tapped = -9f
    private fun scale(key: Int) = (57..81).filter { (it - key).mod(12) in mood.degrees }.map { it.toFloat() }
    private val voices = arrayOf(Timbre.FEUTRE, Timbre.BOIS, Timbre.CORDE, Timbre.VERRE, Timbre.FEUTRE, Timbre.BOIS, Timbre.CORDE)
    /** Place de chaque ligne dans la gamme, et la petite phrase de ses arrets. */
    private val home = intArrayOf(3, 0, 4, 6, 1, 5, 2)
    private val phrase = intArrayOf(0, 2, 1, 3)
    private var clock = 0f
    private var bar = -1
    private var lastPad = -99f
    private var busy = 0f
    private var busyAt = 0f
    private val turn = HashMap<Int, Float>()
    private val struck = ArrayDeque<Pair<Float, Float>>()

    /**
     * Une note de la ville. rank : 0 detail, 1 passage, 2 arrivee a bon port. who : celui qui la joue, gap : son repos.
     * Elle se tait s'il a joue trop recemment, si deux autres sonnent au meme instant ou si l'air est deja plein.
     */
    private fun sing(rank: Int, who: Int, gap: Float, t: Timbre, midi: Float, vel: Float, x: Float, d: Float) {
        busy *= exp((busyAt - clock) / 2f); busyAt = clock
        if (busy > FULL[rank]) return
        val at = clock + d
        if (at - (turn[who] ?: -9f) < gap * (1f + .3f * busy)) return
        while (struck.isNotEmpty() && struck.first().first < clock - .2f) struck.removeFirst()
        if (struck.count { abs(it.first - at) < .05f } >= 2 || struck.any { it.second == midi && abs(it.first - at) < .3f }) return
        turn[who] = at; struck += at to midi; busy += 1f
        synth.play(t, midi, vel / (1f + .09f * busy), pan(x), d)
    }
    /** Temps laisse a l'image avant la note : court pour un pas, long pour une grue. */
    var lead = .11f
    /** Delai d'une grue : le temps d'aller chercher le conteneur. */
    val haul = .5f

    private fun grid(div: Float = GRID): Float { val r = clock % div; return if (r < .012f) 0f else div - r }
    /** Degre i de la gamme, du grave a l'aigu ; au-dela, on redescend. */
    private fun tone(i: Int): Float { val n = pool.size - 1; val k = i.mod(2 * n); return pool[if (k > n) 2 * n - k else k] }
    private fun pan(x: Float) = (x / WORLD_W * 2 - 1) * .7f

    /** Prochain temps de la grille, au moins min secondes plus tard. */
    private fun soon(div: Float, min: Float): Float { var r = grid(div); while (r < min) r += div; return r }

    /** Intensite du battement d'alerte entendu en ce moment, de 1 (le coup) a 0. */
    fun beat(): Float { val t = (clock - synth.latency).mod(PULSE); return min(1f, t / .03f) * exp(-t * 6f) }
    private var lastPulse = 0
    private var calm = 1f

    /** alarm : la station la plus chargee, de 0 a 1. */
    fun tick(dt: Float, lines: Int, playing: Boolean, alarm: Float = 0f) {
        clock += dt
        // Pres de la defaite, la musique se retire : il ne reste que le battement.
        calm += (1f - .8f * ((alarm - .55f) / .3f).coerceIn(0f, 1f) - calm) * min(1f, dt * 2f)
        val n = (clock / PULSE).toInt()
        if (n != lastPulse) {
            lastPulse = n
            if (playing && alarm > 0f) synth.play(Timbre.FEUTRE, root + (if (n % 2 == 0) 0f else 7f), .05f + .11f * alarm)
        }
        if (playing && clock - lastPad > BAR) {
            lastPad = clock
            bar++
            val key = keys[(bar / 4 + first) % keys.size]
            pool = scale(key); root = 50 + (key + mood.roots[bar % 4] - 50).mod(12)
            fun pad(midi: Float, vel: Float, pan: Float) = synth.play(Timbre.NAPPE, midi, vel * calm, pan, dur = BAR + 3.4f)
            pad(root.toFloat(), .042f, -.2f)
            pad(root + 7f, .03f, .3f)
            if (lines >= 3) pad(tone(3 + bar % 2), .02f, -.4f)
            if (lines >= 5) pad(tone(6 - bar % 3), .013f, .4f)
        }
    }

    /** Appareil photo : 0 sorti, 1 range, 2 et 3 reglages, 4 le rideau s'ouvre, 5 il se ferme. */
    fun snap(k: Int) { when (k) {
        0 -> { synth.play(Timbre.CLIC, 74f, .16f); synth.play(Timbre.CORDE, tone(4), .1f, delay = .05f) }
        1 -> { synth.play(Timbre.CLIC, 69f, .16f); synth.play(Timbre.CORDE, tone(1), .09f, delay = .05f) }
        2, 3 -> synth.play(Timbre.CLIC, tone(k + 3), .1f)
        // Le miroir se leve, le rideau file, le miroir retombe.
        4 -> { synth.play(Timbre.CLIC, 91f, .3f); synth.play(Timbre.BOIS, 62f, .09f); synth.play(Timbre.CLIC, 84f, .24f, delay = .07f) }
        else -> { synth.play(Timbre.CLIC, 86f, .26f); synth.play(Timbre.BOIS, 57f, .1f, delay = .03f) } } }

    /** Un jour de plus dans le film d'une partie : un degre plus haut ; le dernier pose l'accord. */
    fun day(d: Int, last: Boolean) { if (last) for (i in 0..3) synth.play(Timbre.CORDE, tone(2 * i), .16f, delay = i * GRID / 3) else if (d > 0) synth.play(Timbre.CORDE, tone(d + 1), .11f) }

    /** Joue l'evenement et rend le delai avant sa note : l'animation frappe au meme instant. */
    fun on(e: Event): Float {
        when (e) {
            is Event.Arrive -> {
                val d = grid(); val k = e.line % voices.size
                sing(1, e.line, .5f, voices[k], tone(home[k] + shift + phrase[e.stop.mod(4)]), .12f, e.x, d)
                return d
            }
            // Les voyageurs ne font qu'effleurer la musique des lignes.
            is Event.Board -> { val d = soon(GRID / 2, lead); sing(0, 100 + e.station, .7f, Timbre.BOIS, tone(5 + e.seat % 4), .035f, e.x, d); return d }
            is Event.Delivered -> { val d = soon(GRID / 2, lead); sing(2, 200 + e.kind.ordinal, .5f, Timbre.VERRE, tone(6 + e.kind.ordinal % 4), .06f, e.x, d); return d }
            is Event.Change -> { val d = soon(GRID / 2, lead); sing(0, 300, .9f, Timbre.FEUTRE, tone(3), .03f, e.x, d); return d }
            is Event.Spawn -> { val d = grid(GRID / 2); sing(0, 301, 1.6f, Timbre.BOIS, tone(8), .014f, e.x, d); return d }
            is Event.NewStation -> {
                // Plusieurs stations d'un coup : elles se posent l'une apres l'autre.
                val d = max(soon(GRID, 0f), nextStation - clock)
                nextStation = clock + d + GRID * 2
                synth.play(Timbre.FEUTRE, tone(3), .1f, delay = d)
                synth.play(Timbre.FEUTRE, tone(6), .1f, delay = d + GRID)
                return d
            }
            is Event.Linked -> {
                synth.play(Timbre.CORDE, tone(e.count + 2), .2f)
                // Boucle fermee : une note par arret, le long de la ligne.
                if (e.loop) for (i in 1..min(6, e.count)) synth.play(Timbre.CORDE, tone(e.count + 2 + i), .11f, delay = i * GRID)
            }
            is Event.TakeOff -> { val d = grid(); sing(1, 400, 3f, Timbre.SOUFFLE, tone(4), .05f, e.x, d); sing(1, 401, 3f, Timbre.SOUFFLE, tone(7), .04f, e.x, d + GRID); return d }
            is Event.Unlocked -> for (i in 0..5) synth.play(Timbre.VERRE, tone(i + 2), .08f, delay = i * GRID)
            // Etoile : arpege qui monte d'autant plus haut que le rang, puis l'accord tenu.
            is Event.Medal -> { feast = clock + FEAST; for (i in 0..3 + e.rank) synth.play(Timbre.VERRE, tone(i + 2), .08f, delay = i * GRID); for (i in 0..2) synth.play(Timbre.CORDE, tone(2 * i), .14f, delay = (4 + e.rank) * GRID) }
            // Record : le verre monte a deux voix, puis l'accord s'ouvre.
            is Event.Record -> { feast = clock + FEAST; for (i in 0..5) { synth.play(Timbre.VERRE, tone(i + 3), .08f, delay = i * GRID); if (i % 2 == 0) synth.play(Timbre.CORDE, tone(i), .1f, delay = i * GRID) }; for (i in 0..3) synth.play(Timbre.CORDE, tone(1 + 2 * i), .12f, delay = 6 * GRID) }
            // Exploit : les cordes montent par quintes, puis le verre repond. Perdu : deux notes qui descendent.
            is Event.Feat -> if (e.won) { feast = clock + FEAST; for (i in 0..4) synth.play(Timbre.CORDE, tone(3 * i), .16f, delay = i * GRID); for (i in 0..3) synth.play(Timbre.VERRE, tone(8 + 2 * i), .085f, delay = (5 + i) * GRID) } else for (i in 0..1) synth.play(Timbre.CORDE, tone(1 - i), .09f, delay = i * GRID)
            is Event.Milestone -> for (i in 0..3) synth.play(Timbre.CORDE, tone(2 * i), .1f, delay = i * GRID)
            is Event.Pin -> { val d = grid(GRID / 2); sing(0, 301, 1.6f, Timbre.BOIS, tone(8), .014f, e.x, d); return d }
            is Event.Picked -> { val d = soon(GRID / 2, lead); sing(1, 500 + e.shop % 7, .8f, if (e.shop % 2 == 0) Timbre.CORDE else Timbre.VERRE, tone(home[e.shop % 7] + phrase[e.car.mod(4)]), .07f, e.x, d); return d }
            is Event.NewHouse -> { val d = grid(GRID / 2); sing(2, 501, .3f, Timbre.BOIS, tone(4), .08f, e.x, d); return d }
            is Event.NewShop -> { val d = grid(); for (i in 0..2) synth.play(Timbre.FEUTRE, tone(2 + i * 2), .09f, pan(e.x), d + i * GRID); return d }
            // Corne de brume : deux notes graves tenues.
            // Carillon de quai, tres discret.
            is Event.Chime -> { val d = grid(GRID / 2); for (i in 0..1) sing(1, 402 + i, 4f, Timbre.VERRE, tone(6 - 2 * i), .035f, e.x, d + i * GRID); return d }
            is Event.Horn -> { val d = grid(); for (i in 0..1) sing(1, 404 + i, 6f, Timbre.FEUTRE, root - 5f + 12 * i - 7 * i, .09f, e.x, d + i * .06f); return d }
            // Ouvrage pose : accord grave pour le courant, goutte pour l'eau ; un abonne, deux notes de bois.
            is Event.Bell -> for (i in 0..1) synth.play(Timbre.VERRE, tone(8 - 2 * i), .09f, pan(e.x), i * GRID)
            // Un geste vif franchit plusieurs carreaux par image : un seul clic a la fois.
            is Event.Tap -> if (clock - tapped >= .05f || clock < tapped) { tapped = clock; synth.play(Timbre.CLIC, tone(e.note + 3), .1f) }
            is Event.Grab -> synth.play(Timbre.BOIS, tone(5), .05f, pan(e.x))
            is Event.Placed -> {
                synth.play(Timbre.CORDE, tone(3), .15f, pan(e.x))
                synth.play(Timbre.CORDE, tone(5), .15f, pan(e.x), GRID / 2)
            }
            Event.Back -> synth.play(Timbre.FEUTRE, tone(2), .08f)
            Event.Unlinked -> {
                synth.play(Timbre.CORDE, tone(3), .13f)
                synth.play(Timbre.CORDE, tone(0), .13f, delay = GRID / 2)
            }
            // Caracteres de ville : la fete monte, l'heure de pointe frappe deux fois, le navire corne, les grelots passent.
            is Event.Festive -> { val d = grid(); for (i in 0..3) synth.play(Timbre.VERRE, tone(3 + i), .06f, pan(e.x), d + i * GRID / 2); synth.play(Timbre.CORDE, tone(2), .1f, pan(e.x), d); return d }
            is Event.Peak -> { val d = grid(); for (i in 0..1) synth.play(Timbre.CORDE, tone(home[e.color % 7]), .11f, delay = d + i * GRID); synth.play(Timbre.CORDE, tone(home[e.color % 7] + 2), .11f, delay = d + 2 * GRID); return d }
            is Event.Passing -> { val d = grid()
                when (e.kind) {
                    Trait.LEVIS -> for (i in 0..1) synth.play(Timbre.FEUTRE, root - 5f + 5 * i, .13f, pan(e.x), d + i * .06f)
                    Trait.CARAVANE -> for (i in 0..4) synth.play(Timbre.VERRE, tone(5 + i % 2), .035f, pan(e.x), d + i * GRID * 1.5f)
                    Trait.VACHE -> for (i in 0..1) synth.play(Timbre.VERRE, tone(1 + i), .07f, pan(e.x), d + i * GRID * 2)
                    else -> { synth.play(Timbre.CORDE, tone(7), .07f, pan(e.x), d); synth.play(Timbre.CORDE, tone(5), .07f, pan(e.x), d + GRID) }
                }
                return d }
            is Event.Shooed -> for (i in 0..2) synth.play(if (e.kind == Trait.VACHE) Timbre.VERRE else Timbre.BOIS, tone(2 + 2 * i), .1f, pan(e.x), i * GRID / 2)
            is Event.Refused -> {
                // Deux coups de bois qui descendent, assez haut pour sortir d'un telephone.
                synth.play(Timbre.BOIS, tone(3), .16f)
                synth.play(Timbre.BOIS, tone(1), .18f, delay = .1f)
            }
            // Sauve de justesse : la reponse de l'alerte, deux notes qui montent.
            is Event.Saved -> { val d = grid(); for (i in 0..1) synth.play(Timbre.CORDE, tone(2 + 2 * i), .13f, pan(e.x), d + i * GRID); return d }
            is Event.Dire -> Unit
            is Event.Alarm -> {
                val d = grid()
                repeat(2) { synth.play(Timbre.FEUTRE, tone(4 - 2 * it), .12f, delay = d + it * GRID * 2) }
                return d
            }
            Event.DayEnd -> { val d = max(0f, feast - clock); for (i in 0..3) synth.play(Timbre.VERRE, tone(2 * i + 1), .075f, delay = d + (if (i < 2) i else i + 1) * GRID * 2) }
            Event.GiftTaken -> {
                synth.play(Timbre.CORDE, tone(3), .14f)
                synth.play(Timbre.CORDE, tone(5), .14f, delay = GRID / 2)
            }
            Event.Over -> for (i in 0..5) synth.play(Timbre.FEUTRE, tone(5 - i), .13f, delay = i * GRID * 2)
        }
        return 0f
    }
    private var nextStation = 0f

    companion object {
        const val GRID = .1786f
        /** Duree d'une fete a l'ecran : etoile, record, exploit. */
        const val FEAST = 2.4f
        /** Densite au-dela de laquelle un detail, un passage, une arrivee se taisent : environ une, deux et demie, trois notes par seconde. */
        private val FULL = floatArrayOf(2.2f, 5f, 6f)
        const val BAR = GRID * 48
        /** Battement d'alerte. */
        const val PULSE = GRID * 4
    }
}
