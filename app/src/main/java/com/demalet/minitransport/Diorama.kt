package com.demalet.minitransport

import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.*
import kotlin.math.*
import kotlin.random.Random

/** Met la partie en scene : lit l'etat et les animations de la vue de jeu, et pose chaque piece de la maquette. */
internal class Diorama(private val g: GameView, val stage: Stage) {
    private val names = HashSet<String>()
    private var land: Terrain? = null
    private var made = 0
    private var sea = 0
    private var plantKey: Any? = null
    private class Plant(val p: V2, val kind: Int, val k: Float, val a: Float, val id: Int, val r: Float) { var y = 0f }
    /** Tout ce qui depend du terrain seul, prepare a l'ecart. */
    private class Scenery(val id: Int, val relief: Relief, val patches: List<Relief.Patch>, val plants: List<Plant>, val mills: List<V2>, val huts: Mesh.() -> Unit, val woods: Mesh.() -> Unit, val towns: Mesh.() -> Unit)
    @Volatile private var sown: Scenery? = null
    private var here: Scenery? = null
    private fun smooth(x: Float) = Relief.smooth(x)
    private val lift: (Float, Float) -> Float = { x, z -> here?.relief?.lift(x, z) ?: 0f }
    /** Pente du sol dans une direction. */
    private fun slope(p: V2, d: V2) = atan((lift(p.x + d.x * 8f, p.y + d.y * 8f) - lift(p.x - d.x * 8f, p.y - d.y * 8f)) / 16f)

    private fun fix(n: String, key: Any, tint: Int = -1, rough: Float = .8f, glow: Float = 0f, cast: Boolean = true, make: Mesh.() -> Unit) { names += n; stage.fix(n, key to made, tint, rough, glow, cast, make = make) }
    /** Cap de la carte a partir d'un angle d'ecran. */
    private fun yaw(a: Float) = a + g.cam.angle
    private fun V2.yaw() = atan2(y, x)

    fun show(s: Sim) {
        val n = g.night; names.clear(); stage.clock = g.clock
        sea = g.mix(g.mix(g.waterNow, 0xFF4F9DB4.toInt(), .7f), 0xFF2F5872.toInt(), n)
        cutsNow = if (s.state.road) mouths(s) else emptyList()
        if (s.state.canal) plumb(s) else if (trenches.isNotEmpty()) trenches = emptyList()
        sky(s, n); country(n); scatter(s, n)
        if (s.grid != null) mains(s, n) else if (s.state.canal) canals(s, n) else if (s.state.road) town(s, n) else { rails(s, n); cruise(s, n) }
        glows(s, n); balloons(s, n); air(s, n)
        stage.keep("", names); stage.end()
    }

    // ================================================================ lumiere
    /** Le soleil fait sa course en un jour de jeu : aube, midi, heure doree. La nuit, la lune prend sa place. */
    private fun sky(s: Sim, n: Float) {
        val day = s.dayPart; val turn = if (g.cam.upright) -PI.toFloat() / 2 else 0f; val pi = PI.toFloat()
        val sun = if (g.dark) 0f else g.ease(.955f, 1f, day) + 1f - g.ease(.68f, .77f, day)
        val haze: Int; val az: Float; val el: Float; val power: Float; val warm: Float
        if (sun > 0f) {
            val t = if (day > .9f) 0f else day / .77f; val high = sin(pi * (.12f + .8f * t))
            warm = 1f - smooth((high - .3f) / .5f); az = pi + .3f + (pi - .55f) * t; el = .3f + .72f * high; power = 2.5f * min(1f, sun)
        } else {
            val t = if (g.dark) day else ((day - .77f) / .185f).coerceIn(0f, 1f); warm = 0f
            az = pi + .5f + (pi - 1f) * t; el = .62f + .3f * sin(pi * t); power = 1.7f * smooth(min(t, 1f - t) * 12f)
        }
        haze = g.mix(g.mix(0xFFCADCE2.toInt(), 0xFFEBC6A0.toInt(), warm), 0xFF26303F.toInt(), n)
        val dim = if (s.grid != null) 1f - .5f * g.mains.gloom else 1f
        stage.light(n, az + turn, el, power * dim, warm * (1f - n), haze, g.cam.far * 1.2f, g.cam.far * 1.7f)
    }
    /** Flaques de lumiere aux stations et le long des rues, et phares des vehicules. */
    private fun glows(s: Sim, n: Float) {
        if (n < .05f) return
        val spots = s.state.stations.map { it.pos } + s.grid?.state?.nodes.orEmpty().map { it.pos } + if (s.state.road && !s.state.canal) s.net.nodes.filter { (it % 64 + it / 64) % 2 == 0 && !s.land.hill(Cell.pos(it)) && slopes(Cell.pos(it)) == 0f }.map { Cell.pos(it) } else emptyList()
        val rail = !s.state.road; names += "halo"
        stage.fix("halo", listOf(made, spots.size, s.net.version, rail), LAMP, 0f, n * (if (rail) .42f else .3f), cast = false, light = true) { with(Kit) { for (p in spots) pool(p.x, p.y, if (rail) 62f else 40f, 3.4f) } }
    }
    private fun lamp(p: V2, a: Float, h: Float, d: V2, n: Float) { if (n > .05f) stage.shine("beams", p.x, p.y, h + 1f, a, slope(p, d), LAMP, n * .5f, Kit.beams) }

    private var cutsNow = emptyList<com.demalet.minitransport.stage.Relief.Mouth>()
    // ================================================================ pays
    private fun country(n: Float) {
        val e = here ?: return; val gatesNow = cutsNow
        val soil = g.mix(g.mix(g.ground, 0xFFB4BC86.toInt(), .5f), 0xFF5C6A68.toInt(), n)
        for (i in e.patches.indices) { names += "ground$i"; names += "water$i"
            val cut = if (i == 0) gatesNow else emptyList()
            val dig = if (i == 0) trenches else emptyList()
            if (dig.isNotEmpty()) stage.later("ground0", made to dugOf, soil, .92f, kind = 1, make = e.patches[0].dig(dig)) else stage.later("ground$i", if (cut.isEmpty()) made else made to cut, soil, .92f, kind = 1, cast = i < 2, make = if (cut.isEmpty()) e.patches[i].land else { { e.relief.centre(cut).land(this) } })
            stage.later("water$i", made, sea, kind = 2, cast = false, make = e.patches[i].water) }
        names += "huts"; names += "woods"; names += "towns"
        stage.later("huts", made, g.mix(0xFFC4775A.toInt(), 0xFF6B5D62.toInt(), n), .85f, n * 1.6f, 3, false, e.huts)
        stage.later("woods", made, g.mix(0xFF6F9468.toInt(), 0xFF44625A.toInt(), n), .95f, 0f, 3, false, e.woods)
        stage.later("towns", made, g.mix(0xFFFFFFFF.toInt(), 0xFF9A9CA8.toInt(), n), .85f, n * 1.6f, 3, false, e.towns)
        for ((i, p) in e.mills.withIndex()) {
            val y = e.relief.height(p) - lift(p.x, p.y); val a = .5f + i; stage.put("mill", p.x, p.y, y, a, 1.25f, g.mix(-1, 0xFF9A9CA8.toInt(), n), n * 1.5f, make = Kit.mill)
            stage.put("sails", p.x - sin(a) * 10f, p.y + cos(a) * 10f, y + 32.5f, a, 1.25f, pitch = g.clock * .5f + i, make = Kit.sails)
        }
    }
    private fun sow(id: Int, t: Terrain, layout: Long, road: Boolean): Scenery {
        val e = Relief(t, layout); val r = Random(layout + 7); val kept = ArrayList<Plant>(); val sizes = blocks.map { it.r }
        fun free(p: V2, m: Float) = kept.none { it.p.dist(p) < it.r + m }
        fun add(p: V2, kind: Int, k: Float, m: Float) { kept += Plant(p, kind, k, r.nextFloat() * 6.28f, kept.size, m).also { it.y = e.height(p) - e.lift(p.x, p.y) } }
        val lights = t.shores.flatMap { it.lights(t) }
        // La plage : parasols en petits groupes, palmiers au fond, rochers sur les rives nues.
        for (i in 0 until 5200) {
            val p = V2(X0 + 20f + r.nextFloat() * (X1 - X0 - 40f), Z0 + 20f + r.nextFloat() * (Z1 - Z0 - 40f)); val d = e.dry(p); val w = e.strand(p)
            if (d < 7f || d > w + 8f || lights.any { it.dist(p) < 46f }) continue
            if (w > 20f && d < w - 5f) { if (sin(p.x * .021f + layout % 5) + cos(p.y * .024f) > -.1f && free(p, 8f)) add(p, 3 + r.nextInt(4), 1f, 8f) }
            else if (w > 20f && d > w - 2f) { if (i % 3 == 0 && free(p, 10f)) add(p, 7, .85f + r.nextFloat() * .4f, 9f) }
            else if (w < 13f && i % 5 == 0 && free(p, 10f)) add(p, 2, .7f + r.nextFloat() * .7f, 6f)
        }
        for (i in 0 until 3600) {
            val p = V2(X0 + 20f + r.nextFloat() * (X1 - X0 - 40f), Z0 + 20f + r.nextFloat() * (Z1 - Z0 - 40f)); val block = i % 5 < 3
            if (block && road && p.x in 20f..1580f && p.y in 0f..900f) continue
            // Les bosquets se groupent, les immeubles tiennent la ville : hauts au coeur des quartiers, bas a leur bord.
            val v = if (!block) sin(p.x * .013f + layout % 7) + cos(p.y * .017f) + .2f else sin(p.x * .009f + 1.3f) + cos(p.y * .012f + layout % 5) + .5f
            if (v < 0f) continue
            val b = if (!block) 0 else if (r.nextInt(9) == 0) SPECIAL.random(r) else if (v > 1.25f) TALL.random(r) else LOW.random(r)
            val k = if (block) 1f else .95f + r.nextFloat() * .75f; val m = if (block) sizes[b] + 1f else 9f * k * .7f; val d = e.dry(p)
            if (d < max(e.strand(p) + 4f, 14f) + (if (block) sizes[b] else 0f) || !free(p, m) || block && t.hill(p, 26f) || lights.any { it.dist(p) < 30f + m }) continue
            add(p, if (block) 10 + b else r.nextInt(2), k, m)
        }
        // Au loin : villages, faubourgs, bois et moulins.
        val houses = ArrayList<FloatArray>(); val big = ArrayList<FloatArray>(); val trees = ArrayList<FloatArray>(); val mills = ArrayList<V2>()
        fun spot(m: Float): V2 { while (true) { val p = V2(800f + (r.nextFloat() * 2 - 1) * (940f + m), 450f + (r.nextFloat() * 2 - 1) * (590f + m)); if (p.x < X0 - 30f || p.x > X1 + 30f || p.y < Z0 - 30f || p.y > Z1 + 30f) return p } }
        fun clear(p: V2, m: Float) = p.x < X0 - m || p.x > X1 + m || p.y < Z0 - m || p.y > Z1 + m
        for (v in 0 until 46) {
            val c = spot(if (v < 14) 420f else 1500f); val town = v < 14; val n = if (town) 16 else 8 + r.nextInt(16); val a0 = r.nextFloat() * 3f
            for (i in 0 until n) { val a = i * 2.4f; val q = c + V2(cos(a), sin(a)) * ((if (town) 32f else 21f) * sqrt(i + .3f)); if (!clear(q, 25f) || e.shore(q) < 34f) continue
                val y = e.height(q); if (y > 90f) continue
                if (town) big += floatArrayOf(q.x, y, q.y, (if (i < 6) TALL.random(r) else LOW.random(r)).toFloat(), a0) else houses += floatArrayOf(q.x, y, q.y, 0f, a0 + r.nextInt(3) * 1.57f) }
        }
        val built = houses + big
        for (i in 0 until 9000) { if (trees.size > 2600) break; val p = spot(1500f); if (e.noise(p.x / 190f + 8f, p.y / 190f) < .56f || !clear(p, 12f) || e.shore(p) < 26f || built.any { hypot(it[0] - p.x, it[2] - p.y) < 26f }) continue
            val y = e.height(p); if (y < 190f) trees += floatArrayOf(p.x, y, p.y, if (y > 60f || r.nextInt(3) == 0) 1f else 0f, 1f + r.nextFloat() * .9f) }
        for (i in 0 until 60) { if (mills.size == 4) break; val p = spot(260f); if (e.shore(p) > 70f && e.height(p) < 40f && mills.none { it.dist(p) < 500f } && built.none { hypot(it[0] - p.x, it[2] - p.y) < 45f }) mills += p }
        val hut = Mesh().apply(Kit.hut); val bush = Mesh().apply(Kit.bush); val fir = Mesh().apply(Kit.fir)
        val sheets = listOf(e.centre(), e.around(), e.horizon())
        return Scenery(id, e, sheets, kept, mills, { for (h in houses) stamp(hut, h[0], h[1], h[2], 1.1f, h[4]) }, { for (h in trees) stamp(if (h[3] > 0f) fir else bush, h[0], h[1], h[2], h[4], h[0]) }, { for (h in big) stamp(day[h[3].toInt()], h[0], h[1], h[2], 1f, h[4]) })
    }
    /** Distance de chaque case au bord de la voie ou de la rue la plus proche, jusqu'a une soixantaine. */
    private fun ways(s: Sim): FloatArray {
        val out = FloatArray(MW * MH) { 99f }; val r = (66f / CELL).toInt()
        fun mark(p: V2, half: Float) { val i = ((p.x - X0) / CELL).toInt(); val j = ((p.y - Z0) / CELL).toInt()
            for (b in max(0, j - r)..min(MH - 1, j + r)) for (a in max(0, i - r)..min(MW - 1, i + r)) { val k = b * MW + a; out[k] = min(out[k], hypot(X0 + (a + .5f) * CELL - p.x, Z0 + (b + .5f) * CELL - p.y) - half) } }
        fun run(a: V2, b: V2, half: Float) { val n = ceil(a.dist(b) / 7f).toInt(); for (q in 0..n) mark(a + (b - a) * (q / n.toFloat()), half) }
        for (l in s.state.network) if (laid(l.id)) for (t in l.tracks) { val half = if (hauls(l.id)) 14f else 9f; var q = 0f; while (q < t.length + 7f) { mark(t.at(min(q, t.length)), half); q += 7f } }
        for (k in s.state.roads) { val (i, j) = Cell.ends(k); if (s.land.hill(Cell.pos(i), -1f) && s.land.hill(Cell.pos(j), -1f)) continue; run(Cell.pos(i), Cell.pos(j), if (s.state.canal) 30f else 17f) }
        for (c in s.state.rounds) mark(Cell.pos(c), 31f)
        for (w in s.grid?.state?.wires.orEmpty()) for (p in g.mains.way(s, w).track.samples(7f)) mark(p, if (w.flux == Flux.POWER) 8f else 10f)
        for (k in s.state.highways) { val (i, j) = Cell.ends(k); run(Cell.pos(i), Cell.pos(j), 17f) }
        return out
    }
    private fun clearOf(s: Sim, q: Plant): Boolean {
        val p = q.p; val m = q.r + 4f
        for (x in s.state.stations) {
            val d = p - x.pos
            if (d.len < 40f + m || x.air && d.len < 80f + m) return false
            // La file des voyageurs garde sa place.
            if (if (g.cam.upright) d.x in -m..(104f + m) && abs(d.y) < 60f + m else d.x in -m..(145f + m) && abs(d.y) < 42f + m) return false
        }
        if (s.grid?.state?.nodes?.any { it.pos.dist(p) < 40f + m } == true) return false
        return s.state.houses.none { it.pos.dist(p) < 24f + m } && s.state.shops.none { it.body.dist(p) < 52f + m || it.pos.dist(p) < 38f + m }
    }
    /** Le decor de la carte est pret : la camera peut se pencher. */
    fun prepare(s: Sim): Boolean {
        stage.begin()
        if (land !== s.land) {
            land = s.land; made++; plantKey = null; here = null; sown = null; val id = made; val layout = s.state.layout; val road = s.state.road || s.grid != null; val t = s.land
            stage.lift = null; g.cam.rise = null; groves = emptyList(); shownIds.clear(); rising.clear(); grown = -1
            stage.aside { sown = runCatching { sow(id, t, layout, road) }.onFailure { android.util.Log.e("maquette", "decor", it) }.getOrNull() }
        }
        val e = sown ?: return false; if (e.id != made) return false
        if (here !== e) { here = e; stage.lift = lift; g.cam.rise = { p -> lift(p.x, p.y) } }
        if (!stage.has("ground0") { it == made || (it as? Pair<*, *>)?.first == made } || !stage.has("water0", made) || !stage.has("ground1", made) || !stage.has("water1", made)) { country(g.night); if (g.depth > 0f) names.clear(); return false }
        // Premiere image a blanc, sous le plan : la carte graphique prepare ses matieres sans que rien ne noircisse.
        if (!stage.warm()) { show(s); stage.draw(g.cam, System.nanoTime()); return false }
        return true
    }
    /** Plantes et batiments d'un carre de carte, une piece par matiere ; key ne change que si son contenu change. */
    private class Grove(val name: String, val kind: Int, val some: List<Plant>, val ids: List<Int>) { var key = Any(); var late: Boolean? = null }
    private var groves = emptyList<Grove>()
    private var standing = emptyList<Plant>()
    /** Batiments qui sortent de terre, et ceux qui y sont deja. */
    private val rising = HashMap<Plant, Float>()
    private val shownIds = HashSet<Int>()
    private var grown = -1
    private fun scatter(s: Sim, n: Float) {
        val e = here ?: return; val now = g.clock
        // La ville grandit avec les voyageurs transportes.
        val top = if (s.state.free) 900 else goals(s.state.game, s.state.city).last(); val size = (24 * (.4f + .6f * min(1f, s.state.delivered / top.toFloat()))).toInt()
        val done = rising.filter { now - it.value > .9f }.keys; for (p in done) rising.remove(p)
        val key = listOf(made, g.cam.upright, s.net.version, s.state.stations.size, s.state.houses.size, s.state.shops.size, s.state.stations.count { it.air }, s.state.rounds.size, s.state.highways.size, s.grid?.state?.let { it.nodes.size * 1000 + it.wires.sumOf { w -> (w.a * 131 + w.b * 17 + w.flux.ordinal) % 997 } + it.wires.size }, s.state.network.sumOf { System.identityHashCode(it.tracks).toLong() }, size)
        if (key != plantKey || done.isNotEmpty()) {
            val first = grown < 0; grown = size
            // Un batiment qui finit de pousser rejoint les autres ; la carte des voies, elle, ne change qu'avec elles.
            val near = if (plantKey == key) null else ways(s)
            val all = if (near == null) standing else e.plants.filter { q -> (q.kind < 10 || q.id * 7 % 24 < size) && near[((q.p.y - Z0) / CELL).toInt() * MW + ((q.p.x - X0) / CELL).toInt()] > q.r + 4f && clearOf(s, q) }
            if (plantKey != key) for (q in all) if (q.kind >= 10 && shownIds.add(q.id) && !first) rising[q] = now + q.id % 7 * .12f
            standing = all; plantKey = key; val old = groves.associateBy { it.name }
            groves = all.filter { it !in rising }.groupBy { (((it.p.y - Z0) / 340f).toInt() * 8 + ((it.p.x - X0) / 340f).toInt()) * 4 + (if (it.kind >= 10) 3 else if (it.kind == 1) 1 else if (it.kind == 0 || it.kind == 7) 0 else 2) }
                .map { (k, l) -> val ids = l.map { it.id }; old["scene${k / 4}.${k % 4}"]?.takeIf { it.ids == ids } ?: Grove("scene${k / 4}.${k % 4}", k % 4, l, ids) }
        }
        val leaf = g.mix(0xFF7FA06B.toInt(), 0xFF56786A.toInt(), n); val dark = g.mix(0xFF5E8A6C.toInt(), 0xFF3F6457.toInt(), n); val wall = g.mix(0xFFFFFFFF.toInt(), 0xFF9496A2.toInt(), n)
        val late = n > .5f
        for ((q, t0) in rising) stage.put("city${q.kind}$late", q.p.x, q.p.y, q.y, if (q.a > 3.14f) PI.toFloat() / 2 else 0f, 1f, wall, n * 1.5f, .85f, ky = max(.02f, g.spring(((now - t0) / .9f).coerceIn(0f, 1f))), make = blocks[q.kind - 10].let { if (late) blocksNight[q.kind - 10].make else it.make })
        for (q0 in groves) {
            val kind = q0.kind; val some = q0.some; val name = q0.name; names += name
            if (q0.late != (kind == 3 && late)) { q0.late = kind == 3 && late; q0.key = Any() }
            stage.later(name, q0.key, if (kind == 0) leaf else if (kind == 1) dark else wall, if (kind == 3) .85f else .95f, if (kind == 3) n * 1.5f else 0f) {
                for (q in some) when (q.kind) { 0 -> stamp(tree, q.p.x, q.y - .5f, q.p.y, q.k, q.a); 1 -> stamp(pine, q.p.x, q.y - .5f, q.p.y, q.k, q.a); 2 -> stamp(rock, q.p.x, q.y, q.p.y, q.k, q.a); in 3..6 -> stamp(shades[q.kind - 3], q.p.x, q.y, q.p.y, 1f, q.a); 7 -> stamp(palm, q.p.x, q.y, q.p.y, q.k, q.a)
                    else -> stamp((if (late) dusk else day)[q.kind - 10], q.p.x, q.y, q.p.y, 1f, if (q.a > 3.14f) PI.toFloat() / 2 else 0f) }
            }
        }
    }
    private val tree by lazy { Mesh().apply(Kit.tree) }
    private val pine by lazy { Mesh().apply(Kit.pine) }
    private val palm by lazy { Mesh().apply(Kit.palm) }
    private val rock by lazy { Mesh().apply(Kit.rock) }
    private val shades by lazy { List(4) { Mesh().apply(Kit.parasol(it)) } }
    /** La nuit, les toits s'effacent derriere le reseau. */
    private val blocks by lazy { Kit.city { it } }
    private val blocksNight by lazy { Kit.city { g.mix(it, 0x3A4456, .5f) and 0xFFFFFF } }
    private val day by lazy { blocks.map { Mesh().apply(it.make) } }
    private val dusk by lazy { blocksNight.map { Mesh().apply(it.make) } }

    // ================================================================ ciel
    /** Nuages autour de la carte, jamais entre elle et la camera, et un vol d'oiseaux le jour. */
    private fun air(s: Sim, n: Float) {
        val a = g.cam.angle; val b = V2(-sin(a), cos(a)); val now = g.clock; val tint = g.mix(0xFFFFFFFF.toInt(), 0xFF5C6678.toInt(), n); val mid = V2(800f, 450f)
        for (i in 0 until 16) {
            val t = i * .3927f + now * .004f; val d = 1250f + (i * 37 % 11) * 95f; val p = mid + V2(cos(t) * d * 1.15f, sin(t) * d)
            val front = (p - V2(g.cam.cx, g.cam.cy)).let { it.x * b.x + it.y * b.y }; val k = smooth((250f - front) / 350f) * (.9f + i % 4 * .22f)
            if (k > .02f) stage.put("cloud${i % 4}", p.x, p.y, 300f + (i * 5 % 7) * 26f, i * 1.3f, k, tint, 0f, 1f, make = Kit.cloud(i % 4))
        }
        if (n < .6f) for (i in 0 until 9) {
            val t = now * .09f; val c = mid + V2(cos(t) * 760f, sin(t * 1.3f) * 430f); val v = V2(-sin(t) * 760f, 1.3f * cos(t * 1.3f) * 430f).unit(); val row = (i + 1) / 2; val q = c - v * (row * 17f) + v.perp() * (row * 14f * if (i % 2 == 0) 1 else -1)
            stage.put("bird", q.x, q.y, 95f + 4f * sin(now + i), v.yaw(), 1.1f * (1f - n), 0xFF4A4C55.toInt(), rough = .9f, ky = .15f + 1.1f * abs(sin(now * 5f + i * .7f)), make = Kit.bird)
        }
        // Feu d'artifice a chaque etoile.
        for (i in 0..2) if (risen[i] >= 0f && now - risen[i] < 4.2f) for (w in 0..4) {
            val age = now - risen[i] - w * .55f; if (age < 0f || age > 1.7f) continue
            val o = V2(800f + (w * 7 % 5 - 2) * 230f, 450f + (w * 3 % 5 - 2) * 110f); val col = LINE_COLORS[(w * 2 + i) % 5]; val f = 1f - age / 1.7f
            for (j in 0 until 34) { val y = 1f - 2f * (j + .5f) / 34; val r = sqrt(1 - y * y); val h = j * 2.4f; val u = 105f * (1f - exp(-age * 3.2f)); stage.put("spark", o.x + cos(h) * r * u, o.y + sin(h) * r * u, 190f + y * u - 34f * age * age, 0f, 1.5f * f, col, 5f, make = Kit.spark) }
        }
    }

    /** Chaque etoile gagnee lache une montgolfiere au-dessus de la ville, jusqu'a la fin de la partie. */
    private val risen = FloatArray(3)
    private var risenOf: Sim? = null
    private fun balloons(s: Sim, n: Float) {
        val won = if (s.state.free) 0 else stars(s.state.game, s.state.city, s.state.delivered); val now = g.clock
        if (risenOf !== s) { risenOf = s; posts.fill(null); spots.fill(null); look.fill(0f); for (i in 0..2) risen[i] = if (i < won) now - 60f else -1f }
        val a = g.cam.angle; val drift = V2(-sin(a), cos(a)) * (175f * tan(g.cam.tilt))
        for (i in 0 until min(3, won)) {
            if (risen[i] < 0f) risen[i] = now
            // Elle se poste au-dessus d'un coin vide, vu de la camera, et s'ecarte si la ville y pousse.
            val post = posts[i]
            if (post == null || now > look[i]) { look[i] = now + 3f + i; if (post == null || room(s, post, i) < 75f) posts[i] = (0 until 135).map { V2(100f + it % 15 * 100f, 60f + it / 15 * 97f) }.maxByOrNull { min(room(s, it, i), 140f) - it.dist(V2(800f, 450f)) * .04f } }
            val to = posts[i]!!; val was = spots[i] ?: to; val gap = to - was
            val at = if (gap.len < 1f) to else was + gap.unit() * min(gap.len, 40f * frame(now)); spots[i] = at
            val u = smooth((now - risen[i]) / 9f); val sway = V2(9f * sin(now * .31f + i * 2f), 7f * cos(now * .23f + i)); val p = at + sway + drift
            stage.put("balloon", p.x, p.y, 175f * u + 5f * sin(now * .7f + i), now * .05f + i, .4f + .7f * u, LINE_COLORS[intArrayOf(2, 0, 4)[i]], .3f + n * (2.4f + sin(now * 3f + i)), .7f, make = Kit.balloon)
        }
        last = now
    }
    private val posts = arrayOfNulls<V2>(3); private val spots = arrayOfNulls<V2>(3); private val look = FloatArray(3); private var last = 0f
    private fun frame(now: Float) = (now - last).coerceIn(0f, .05f)
    /** Place libre autour d'un point : stations, maisons, batiments, rues, et les autres montgolfieres. */
    private fun room(s: Sim, p: V2, me: Int): Float {
        var r = 1e9f
        for (x in s.state.stations) r = min(r, x.pos.dist(p)); for (x in s.state.houses) r = min(r, x.pos.dist(p)); for (x in s.state.shops) r = min(r, x.body.dist(p) - 20f); for (c in s.net.nodes) r = min(r, Cell.pos(c).dist(p))
        for (i in posts.indices) if (i != me) posts[i]?.let { r = min(r, it.dist(p) * .3f) }
        return r
    }

    /** Peniches, vedettes et voiliers de passage, avec leur sillage. */
    private fun cruise(s: Sim, n: Float) {
        for ((i, b) in g.cruise(s).boats.withIndex()) {
            val (p, d, k) = s.let { g.cruise(it).at(b, g.clock) }; if (k <= 0f) continue; val z = (if (b.kind == 0) 1.1f else 1.25f) * k; val y = -4.6f + .5f * sin(g.clock * 1.5f + i)
            stage.put("cruise${b.kind}", p.x, p.y, y, d.yaw(), z, g.mix(-1, 0xFFB4B6C2.toInt(), n), n * 1.5f, .5f, pitch = .015f * sin(g.clock * 1.2f + i), make = when (b.kind) { 0 -> Kit.barge; 1 -> Kit.launch; else -> Kit.sail })
        }
    }

    // ================================================================ rails
    private val spans = java.util.WeakHashMap<Track, Span>()
    private fun span(t: Track) = spans.getOrPut(t) { Span(t, land!!) }
    /** Hauteur de la voie d'une ligne sous un vehicule. */
    private fun rise(l: Line?, p: V2): Float { if (l == null || hangs(l.id)) return 0f; var h = 0f; var d = 16f; for (t in l.tracks) { val (y, e) = span(t).near(p); if (e < d) { d = e; h = y } }; return h }
    /** Pont de pierre : rampes pleines sur la berge, arches sur l'eau, parapets. */
    private fun Mesh.viaduct(v: Span, w: Float) {
        for (x in v.leaps) {
            val n = max(4, ((x.to - x.from) / 4f).toInt()); val pts = (0..n).map { v.way.at(x.from + (x.to - x.from) * it / n) }
            ribbon(pts, w, 4f, Kit.STONE, Kit.own(0xB7AFA2), ends = false, foot = { min(x.foot(x.from + it), x.y(x.from + it)) }) { x.y(x.from + it) + 1.6f }
            for (o in listOf(-w / 2 + .8f, w / 2 - .8f)) ribbon(pts, 1.6f, 4f, Kit.own(0xDCD6C8), off = o, ends = false) { x.y(x.from + it).let { y -> y + 1f + 3.4f * min(1f, y / 3f) } }
        }
    }
    private fun deck(l: Line, w: Float) {
        if (hangs(l.id)) return
        for ((i, t) in l.tracks.withIndex()) { val v = span(t); if (v.leaps.isNotEmpty()) fix("wet${l.id}.$i", System.identityHashCode(t), rough = .8f) { viaduct(v, w) } }
    }
    private fun rails(s: Sim, n: Float) {
        for (l in s.state.network) {
            if (!laid(l.id)) continue
            deck(l, if (hauls(l.id)) LINE * 2f + 8f else LINE + 10f)
            val k = g.skins[l.id] ?: continue; val live = g.clock - k.t0 < .36f; val swell = g.swell[l.id]
            for (i in k.keys.indices) {
                if (g.held(l, k.keys[i])) continue
                val pts = g.shown(k, i)
                val key: Any = if (live && k.from[i] != null) g.clock else System.identityHashCode(k.src[i]) * 100L + (swell * 20).toInt()
                // Hauteurs a peine differentes : deux voies qui se croisent ne se disputent pas la meme surface.
                // Sans tram, la voie est eteinte.
                fix("line${l.id}.$i", key, if (s.bare(l)) g.mix(g.tint(l.id), g.ground, .62f) else g.tint(l.id), .5f, make = way(l.id, pts, LINE * (1f + .55f * swell), 2.6f + (l.id % 7) * .09f))
            }
        }
        for (l in s.state.network) for (end in listOf(false, true)) {
            val h = g.grips[l.id * 2 + if (end) 1 else 0] ?: continue; if (s.handle(l, end) == null) continue
            val a = s.station(if (end) l.stops.last() else l.stops.first()).pos; if (a.dist(h) < 12f) continue
            val c = (h - a).unit(); val y = 2.6f + (l.id % 7) * .09f
            fix("end${l.id}.$end", listOf((h.x * 2).toInt(), (h.y * 2).toInt(), a), g.tint(l.id), .5f) { ribbon(listOf(a, h), LINE, 3.4f, Kit.tone(1f), Kit.tone(.8f), ends = false) { y }; ribbon(listOf(h - c.perp() * 12f, h + c.perp() * 12f), LINE, 8f, Kit.tone(1f), Kit.tone(.8f)) { y + 4.6f } }
        }
        for (x in s.state.stations) station(s, x, n)
        for (t in s.state.fleet) if (flies(t.line)) plane(s, t, n) else if (t.line == SEA) ferry(s, t, n) else train(s, t, n)
        walkers(s)
    }
    private fun way(id: Int, pts: List<V2>, w: Float, h: Float): Mesh.() -> Unit = {
        val t = Track(pts); val v = Span(t, land!!); fun y(s: Float) = h + v.y(s)
        if (hangs(id)) {
            val m = (t.length / 95f).toInt(); val py = Mesh().apply(Kit.pylon)
            for (j in 0..m) {
                val a = t.at(t.length * j / (m + 1f)); val b = t.at(t.length * (j + 1) / (m + 1f)); val c = (a + b) * .5f
                beam(a.x, 40f, a.y, c.x, 38f, c.y, 1.3f, Kit.INK); beam(c.x, 38f, c.y, b.x, 40f, b.y, 1.3f, Kit.INK)
            }
            for (j in 1..m) { val q = t.length * j / (m + 1f); val a = t.at(q); stamp(py, a.x, 0f, a.y, 1.18f, t.dir(q).yaw()) }
        } else if (hauls(id)) {
            ribbon(pts, w * 2f, 9f, Kit.tone(1f), Kit.tone(.8f)) { y(it) - 1f }; ribbon(pts, w * 1.55f, 1f, Kit.own(0x6E7076)) { y(it) - .5f }
            var m = 8f
            while (m < t.length - 7f) { val m0 = m; ribbon(listOf(t.at(m), t.at(m + 3.5f), t.at(m + 7f)), 1.5f, .4f, Kit.PAPER, ends = false) { y(m0 + it) - .3f }; m += 15f }
        } else {
            // Ballast de la couleur de la ligne, traverses et deux rails.
            ribbon(pts, w * (if (id >= TRAMS) 1.2f else 1f), 9f, Kit.tone(1f), Kit.tone(.8f)) { y(it) }
            var m = 4f
            while (m < t.length) { val a = t.at(m); val d = t.dir(m).perp() * (w * .36f); beam(a.x - d.x, y(m) + .05f, a.y - d.y, a.x + d.x, y(m) + .05f, a.y + d.y, .9f, Kit.tone(.74f)); m += 6f }
            for (o in listOf(-2.7f, 2.7f)) ribbon(pts, .9f, 1f, Kit.own(if (id == BULLET) 0xF4EFE3 else 0xD5D3CE), off = o, ends = false) { y(it) + .75f }
        }
    }

    private fun station(s: Sim, x: Station, n: Float) {
        val k = g.size(x); if (k <= 0f) return
        val w = if (x.hub) 1.16f else 1f; val i = x.kind.ordinal; val y = 0f
        if (x.hub) stage.put(Kit.plinthKey[i], x.x, x.y, 0f, 0f, k * 1.32f, g.ink, ky = k * .7f, make = Kit.plinth(x.kind))
        stage.put(Kit.plinthKey[i], x.x, x.y, y, 0f, k * w, g.mix(0xFFFAF6EC.toInt(), g.ground, n), make = Kit.plinth(x.kind))
        // Trop de monde : la piece vire au rouge et bat.
        val over = x.overload.coerceIn(0f, 1f)
        stage.put(Kit.stationKey[i], x.x, x.y, y, 0f, k * w, g.mix(g.ink, 0xFFD23A28.toInt(), if (over > 0f) .3f + .7f * over else 0f), rough = .34f, ky = k, make = Kit.station(x.kind))
        if (x.air) {
            val a = -PI.toFloat() / 4; fix("runway${x.id}", x.pos, glow = n * 2f, make = Kit.runway(x.pos, V2(.7071f, -.7071f)))
            val m = x.pos - V2(.7071f, -.7071f).perp() * 43f; stage.put("terminal", m.x, m.y, 0f, a, 1f, glow = .1f + n * 1.4f, make = Kit.terminal)
        }
        val size = x.waiting.size; val landing = g.walks.count { it.way == 0 && it.station == x.id }; val pop = g.spawns[x.id]?.let { (g.clock - it) / .3f } ?: 1f
        for (j in 0 until min(size - landing, 24)) {
            var p = slot(x, j, size)
            for (d in g.slides) if (d.station == x.id && g.clock - d.t0 < .22f && j >= d.slot) p += (slot(x, j + 1, size + 1) - slot(x, j, size)) * (1f - smooth((g.clock - d.t0) / .22f))
            val z = if (j == size - 1 && pop < 1f) (if (pop < 0f) 0f else g.spring(pop)) else 1f
            token(x.waiting[j], p, .2f + 9f * (1f - z.coerceIn(0f, 1f)), 7.6f * z)
        }
    }
    /** Place dans la file, sur la carte : meme rangement que le plan. */
    private fun slot(x: Station, i: Int, n: Int): V2 {
        val cols = if (n > 8) 6 else 4; val far = if (x.hub) 44f else 34f; val up = g.cam.upright
        val a = (if (up) -min(n, cols) * 9.75f else far) + (i % cols + .5f) * 19.5f; val b = (if (up) far else -21f) + (i / cols + .5f) * 19.5f
        return x.pos + if (up) V2(b, -a) else V2(a, b)
    }
    private fun token(k: Place, p: V2, h: Float, r: Float, tint: Int = g.ink, tall: Float = min(r, 7f) * .8f) {
        if (r > 0f) stage.put(Kit.tokenKey[k.ordinal], p.x, p.y, h, g.cam.angle, r, tint, rough = .36f, ky = tall, make = Kit.token[k.ordinal])
    }

    private fun born(id: Int) = g.cars[id]?.let { g.spring((g.clock - it) / .4f) } ?: 1f
    private fun train(s: Sim, t: Tram, n: Float) {
        if (g.dragTram == t.id && g.moved) return
        val hang = hangs(t.line); val haul = hauls(t.line); val air = if (hang) 34f else if (haul) 2.2f else 3.3f
        val line = s.line(t.line); val high = FloatArray(t.cars)
        for (k in 0 until t.cars) {
            val (p, d) = g.carAt(s, t, k); val e = t.engine(k); high[k] = rise(line, p)
            val hop = g.bounce(g.clock - (g.hops[t.id] ?: -9f) - k * .07f); val z = born(t.id * 8 + k)
            val (key, make) = when { hang -> "cabin" to Kit.cabin; haul -> "truck" to Kit.truck; t.line == BULLET -> if (e) "bullet" to Kit.bullet else "coach" to Kit.coach; e -> "loco" to Kit.loco; else -> "wagon" to Kit.wagon }
            val back = k > 0 && e; val tip = slope(p, d) + if (high[k] > 0f) atan((rise(line, p + d * 7f) - rise(line, p - d * 7f)) / 14f) else 0f
            stage.put(key, p.x, p.y, air + high[k] + 9f * max(0f, hop), d.yaw() + (if (back) PI.toFloat() else 0f), z * (1f + .12f * hop), g.tint(t.line), .12f + n * 1.6f, .32f, pitch = if (hang) 0f else if (back) -tip else tip, make = make)
            if (k == 0 && !hang) lamp(p, d.yaw(), 3.4f + high[k], d, n)
        }
        val top = air + if (hang) 1.6f else if (haul) 7.4f else 14.7f
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) {
            val dark = t.engine(j / Tram.SEATS) && !haul && !hang && t.line != BULLET
            token(r, g.seat(s, t, j), top + high[(j / Tram.SEATS).coerceAtMost(t.cars - 1)], 4.5f, if (dark) Kit.PAPER else Kit.INK)
        }
    }
    private fun ferry(s: Sim, t: Tram, n: Float) {
        if (g.dragTram == t.id && g.moved) return
        val (p, _) = g.carAt(s, t, 0); val a = yaw(g.turns[t.id] ?: 0f); val h = -5f + .7f * sin(g.clock * 1.7f + t.id)
        stage.put("ferry", p.x, p.y, h, a, born(t.id * 8), g.mix(LINE_COLORS[SEA], Kit.INK, .2f), .1f + n * 1.6f, .4f, pitch = .012f * sin(g.clock * 1.3f), make = Kit.ferry)
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) token(r, p + g.boatSeat(j).rot(a), h + 6f, 3.8f, Kit.INK)
    }
    private fun plane(s: Sim, t: Tram, n: Float) {
        if ((g.drag as? GameView.Drag.Plane)?.id == t.id && g.moved) return
        val (p, _) = g.plane(s, t); val a = yaw(g.turns[t.id] ?: 0f)
        val x = if (t.stopped) 0f else t.path?.let { (t.s / it.length).coerceIn(0f, 1f) } ?: 0f
        // Il decolle, plane, puis se pose le nez leve.
        val high = smooth(min(x, 1f - x) / .3f); val nose = if (x > 0f && x < .3f) .26f * sin(PI.toFloat() * x / .3f) else if (x > .72f) .07f else 0f
        stage.put("plane", p.x, p.y, 1.4f + 120f * high, a, 1.2f * born(t.id * 8), g.tint(t.line), .2f + n * 1.4f, .35f, pitch = nose, make = Kit.plane)
    }
    private fun walkers(s: Sim) {
        for (w in g.walks) {
            val x = s.state.stations.firstOrNull { it.id == w.station } ?: continue; val t = s.state.fleet.firstOrNull { it.id == w.tram }
            val a = when {
                t == null -> g.poses[w.tram] ?: continue
                flies(t.line) -> g.plane(s, t).first
                t.line == SEA -> (g.poses[t.id] ?: continue) + g.boatSeat(w.seat).rot(yaw(g.turns[t.id] ?: 0f))
                else -> g.seat(s, t, w.seat)
            }
            val q = if (w.way < 0) x.pos else slot(x, if (w.way == 1) w.slot else x.waiting.size - 1, max(1, x.waiting.size))
            val e = smooth((g.clock - w.t0) / (w.t1 - w.t0)); val k = if (w.way == 1) e else 1f - e
            // Chaque voyageur saute dans la rame, en cloche.
            token(w.kind, q + (a - q) * k, lerp(if (w.way < 0) 15f else .4f, 17f, k) + 26f * sin(PI.toFloat() * k), lerp(7.4f, 4.6f, k))
        }
    }

    // ================================================================ routes
    /** Hauteur d'une autoroute : elle monte, court, redescend. */
    private fun rise(m: Float, l: Float) = 34f * smooth(min(m, l - m) / min(80f, l * .45f))
    private fun over(s: Sim, p: V2): Float {
        for (k in s.state.highways) { val (a, b) = Cell.ends(k); val u = Cell.pos(a); val v = Cell.pos(b); if (distToSegment(p, u, v) < 14f) return rise(p.dist(u), u.dist(v)) }
        return 0f
    }
    private fun curves(s: Sim): List<List<V2>> {
        val ways = ArrayList<List<V2>>()
        for (c in s.net.nodes) {
            val p = Cell.pos(c); val near = s.net.around(c).filter { !s.net.fast(c, it) }
            fun mid(m: Int) = p + (Cell.pos(m) - p) * .5f
            if (near.size == 1 || near.size > 2) for (m in near) ways += listOf(p, mid(m))
            for (i in near.indices) for (j in i + 1 until near.size) { val a = mid(near[i]); val b = mid(near[j]); ways += (0..8).map { val t = it / 8f; a * ((1 - t) * (1 - t)) + p * (2 * t * (1 - t)) + b * (t * t) } }
        }
        return ways
    }
    private var hills: Slopes? = null; private var hillOf = -1; private var hillFor = -1
    /** Bouches des tunnels du moment ; le terrain se creuse avec elles. */
    private var gates = emptyList<com.demalet.minitransport.stage.Relief.Mouth>(); private var gatesOf = -1; private var gatesFor = -1
    private fun mouths(s: Sim): List<com.demalet.minitransport.stage.Relief.Mouth> {
        val e = here ?: return emptyList(); if (gatesOf == s.net.version && gatesFor == made) return gates
        gatesOf = s.net.version; gatesFor = made
        gates = s.net.dug.sorted().mapNotNull { k ->
            val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val ha = s.land.hill(a); if (ha == s.land.hill(b)) return@mapNotNull null
            val o = if (ha) b else a; val u = if (ha) a else b; val m = (0..24).map { o + (u - o) * (it / 24f) }.firstOrNull { s.land.hill(it) } ?: return@mapNotNull null
            e.relief.mouth(m, (u - o).unit())
        }
        return gates
    }
    private fun buried(s: Sim, p: V2) = s.land.hill(p) && gates.none { m -> val v = p - m.m; v.x * m.dir.x + v.y * m.dir.y < m.d && abs(v.x * m.dir.y - v.y * m.dir.x) < 20f }
    /** Carrefour ou bout de rue pose a plat : ses rues partent toutes a la meme hauteur. */
    private fun level(s: Sim, up: Slopes, o: V2): Boolean { val c = Cell.of(o); if (Cell.pos(c).dist(o) > 1f) return false; val y = up.y(o); return s.net.around(c).all { abs(up.y(o + (Cell.pos(it) - o).unit() * 14f) - y) < .25f } }
    private fun town(s: Sim, n: Float) {
        val q = s.state; val v = s.net.version
        val asphalt = g.mix(0xFF8B8C90.toInt(), 0xFF7E818C.toInt(), n); val edge = g.mix(0xFFE9E2D3.toInt(), 0xFF7C7D86.toInt(), n)
        if (hillOf != v || hillFor != made) { hillOf = v; hillFor = made; hills = Slopes(s.net, s.land) }
        val up = hills!!
        fun lay(m: Mesh, w: List<V2>, wide: Float, thick: Float, col: Int, side: Int, y: Float) {
            if (up.pieces.isEmpty() || w.none { up.y(it) > 0f }) { m.ribbon(w, wide, thick, col, side) { y }; return }
            val t = Track(w); val p = t.samples(4f); val h = p.map { up.y(it) }; val step = t.length / (p.size - 1)
            // En pente, un bout rond resterait horizontal et percerait la chaussee voisine : seuls les culs-de-sac a plat en ont un.
            m.ribbon(p, wide, thick, col, side, ends = false) { val f = (it / step).coerceIn(0f, p.size - 1f); val i = min(f.toInt(), p.size - 2); y + lerp(h[i], h[i + 1], f - i) }
            for (o in listOf(w.first(), w.last())) if (level(s, up, o)) m.disc(o, wide / 2, y + up.y(o), thick, col, side)
        }
        fix("kerb", v, edge) { for (w in curves(s)) lay(this, w, 28f, 5f, Kit.tone(1f), Kit.tone(.86f), 1.5f) }
        fix("road", v, asphalt, .9f) { for (w in curves(s)) lay(this, w, 23f, 1f, Kit.tone(1f), Kit.tone(1f), 1.9f) }
        fix("piers", v, rough = .8f) {
            if (up.pieces.isEmpty()) return@fix
            val ways = curves(s); val lines = ways.map { Track(it) }
            for ((k, t) in lines.withIndex()) {
                val p = t.samples(4f).toMutableList(); if (p.size < 2) continue; val h = p.map { up.y(it) }
                // Les morceaux se chevauchent d'un rien : aucun jour a leur jonction.
                p[0] = p[0] + (p[0] - p[1]).unit(); p[p.lastIndex] = p.last() + (p.last() - p[p.size - 2]).unit(); if (h.all { it <= .05f }) continue
                val step = t.length / (p.size - 1); fun y(m: Float): Float { val f = (m / step).coerceIn(0f, p.size - 1f); val i = min(f.toInt(), p.size - 2); return lerp(h[i], h[i + 1], f - i) }
                ribbon(p, 34f, 4f, Kit.STONE, Kit.own(0xB7AFA2), ends = false, foot = { min(up.foot(t.at(it), y(it)), y(it) - 1f) }) { y(it) + if (y(it) > .05f) .9f else -.6f }
                // Garde-corps le long de la courbe, ouverts la ou une autre rue debouche.
                for (e in intArrayOf(-1, 1)) {
                    var run = ArrayList<V2>(); var high = ArrayList<Float>()
                    fun end() { if (run.size > 1) { val r = Track(run); val hs = high; val q = r.length / (run.size - 1); ribbon(run, 1.8f, 4.4f, Kit.PAPER, ends = false) { m -> val f = (m / q).coerceIn(0f, hs.size - 1f); val i = min(f.toInt(), hs.size - 2); val z = lerp(hs[i], hs[i + 1], f - i); z + .9f + 4.1f * min(1f, z / 4f) } }; run = ArrayList(); high = ArrayList() }
                    for (i in p.indices) {
                        val q = p[i] + (p[min(i + 1, p.size - 1)] - p[max(0, i - 1)]).unit().perp() * (e * 16.4f)
                        if (h[i] > .4f && lines.indices.none { o -> o != k && ways[o].any { it.dist(q) < 60f } && lines[o].dist(q) < 14.5f }) { run += q; high += h[i] } else end()
                    }
                    end()
                }
            }
            for (c in s.net.nodes) { val o = Cell.pos(c); if (s.net.around(c).size == 2) continue; val y = up.y(o); if (y > .05f && level(s, up, o)) lathe(o.x, o.y, listOf(17f to min(-9f, up.foot(o, y)), 17f to y + .9f, 0f to y + .9f), 18) { Kit.STONE } }
        }
        val gates = mouths(s)
        fix("portals", listOf(v, gates.size), rough = .8f) { val gate = Mesh().apply(Kit.portal); for (m in gates) (m.m + m.dir * m.d).let { stamp(gate, it.x, 0f, it.y, 1f, (m.dir * -1f).yaw()) } }
        for (k in q.highways) {
            val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val z = g.ease(0f, .45f, g.clock - (g.wayAt[k] ?: -9f))
            if (z > 0f) fix("way$k", (z * 40).toInt(), LINE_COLORS[2], .6f, make = highway(a, b, z, if (q.canal) sea and 0xFFFFFF else -1))
        }
        for (c in q.rounds) Cell.pos(c).let { stage.put("island", it.x, it.y, .4f + slopes(it), 0f, g.spring((g.clock - (g.roundAt[c] ?: -9f)) / .4f), 0xFF7FA06B.toInt(), make = Kit.island) }
        for (c in q.lights) {
            val p = Cell.pos(c); val z = g.spring((g.clock - (g.roundAt[-c] ?: -9f)) / .4f)
            for (m in s.net.around(c)) {
                val d = (Cell.pos(m) - p).unit(); val o = p + d * 21f - d.perp() * 17f; stage.put("signal", o.x, o.y, slopes(p), 0f, z, make = Kit.signal)
                stage.put("bulb", o.x, o.y, slopes(p), 0f, z, if (s.net.green(c, m)) 0xFF5FC48C.toInt() else 0xFFE2503E.toInt(), 1.8f, make = Kit.bulb)
            }
        }
        for (h in q.houses) (h.id % 3).let { stage.put("house$it", h.pos.x, h.pos.y, 0f, yaw(Math.toRadians((g.facing[h.id] ?: 0f).toDouble()).toFloat()), pop(h.id, .5f), g.townColor(h.color), .08f + n * 1.7f, .6f, make = Kit.house(it)) }
        for (b in q.shops) shop(s, b, pop(b.id, .55f), asphalt, n)
        for (k in q.cars) {
            if (s.atHome(k)) continue
            val p = g.poses[k.id] ?: continue; val up = !k.stopped && k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1])
            if (!up && buried(s, p)) continue
            val ramp = if (up) 0f else slopes(p); val cap = yaw(g.turns[k.id] ?: 0f).let { V2(cos(it), sin(it)) }
            val z = 1.12f * (if (k.stopped || k.i > 0) 1f else min(1f, .35f + k.s / 22f)); val h = 1.9f + if (up) over(s, p) else ramp
            stage.put("auto", p.x, p.y, h, yaw(g.turns[k.id] ?: 0f), z, g.townColor(s.house(k.home)?.color ?: continue), .15f + n * 2.2f, .28f, pitch = slope(p, cap) + if (ramp > 0f) atan((slopes(p + cap * 7f) - slopes(p - cap * 7f)) / 14f) else 0f, make = Kit.auto)
            if (!k.stopped) yaw(g.turns[k.id] ?: 0f).let { lamp(p, it, h + .6f, V2(cos(it), sin(it)), n) }
            if (k.loaded && g.pinFlies.none { it.car == k.id }) stage.put("load", p.x, p.y, h + 9.6f * z, 0f, .74f, Kit.PAPER, rough = .25f, make = LOAD)
        }
        flying(s)
    }
    private fun flying(s: Sim) {
        for (f in g.pinFlies) {
            val b = s.shop(f.shop) ?: continue; val c = g.poses[f.car] ?: continue; val e = smooth((g.clock - f.t0) / (f.t1 - f.t0)); val p = pin(b, b.pins).let { it + (c - it) * e }
            stage.put("load", p.x, p.y, lerp(34f, 11f, e) + 34f * sin(PI.toFloat() * e), 0f, .9f, Kit.PAPER, rough = .25f, make = LOAD)
        }
    }
    // ================================================================ canaux
    /** Lits a creuser, axes des canaux et darses, recalcules quand le trace change. */
    private var trenches = emptyList<com.demalet.minitransport.stage.Relief.Trench>()
    private var axes = emptyList<List<V2>>(); private var dugOf: Any = 0; private var dugMade = -1
    private fun plumb(s: Sim) {
        val of: Any = listOf(s.net.version, s.state.shops.size); if (of == dugOf && dugMade == made) return; dugOf = of; dugMade = made
        val roads = s.state.roads.toHashSet(); val homes = s.state.houses.mapTo(HashSet()) { it.cell }; val out = ArrayList<List<V2>>()
        for (c in s.net.nodes) {
            val p = Cell.pos(c); val near = s.net.around(c).filter { Cell.key(c, it) in roads }
            fun mid(m: Int) = p + (Cell.pos(m) - p) * .5f
            // Au chantier, l'eau s'arrete devant la cale.
            if (near.size == 1 || near.size > 2) for (m in near) out += listOf(if (c in homes) p + (Cell.pos(m) - p).unit() * 13f else p, mid(m))
            for (i in near.indices) for (j in i + 1 until near.size) { val a = mid(near[i]); val b = mid(near[j]); out += (0..8).map { val t = it / 8f; a * ((1 - t) * (1 - t)) + p * (2 * t * (1 - t)) + b * (t * t) } }
        }
        axes = out
        trenches = out.flatMap { l -> l.zipWithNext().map { (a, b) -> com.demalet.minitransport.stage.Relief.Trench(a, b, 11.5f) } } +
            s.state.shops.map { com.demalet.minitransport.stage.Relief.Trench(it.pos + it.way * 19f, it.pos + it.way * 20f, 21f) } + s.state.rounds.map { com.demalet.minitransport.stage.Relief.Trench(Cell.pos(it), Cell.pos(it) + V2(1f, 0f), 27f) }
    }
    /** Morceaux d'un bord qui ne coupent aucune autre eau. */
    private fun clear(s: Sim, l: List<V2>, m: Float): List<List<V2>> {
        val e = here!!.relief; val out = ArrayList<List<V2>>(); var run = ArrayList<V2>()
        for (p in Track(l).samples(3f)) {
            val ok = e.dry(p) > -3f && trenches.none { t -> abs(t.a.x - p.x) < 70f && abs(t.a.y - p.y) < 70f && distToSegment(p, t.a, t.b) < t.half + m } && s.state.rounds.none { Cell.pos(it).dist(p) < 28f + m }
            if (ok) run += p else { if (run.size > 1) out += run; run = ArrayList() }
        }
        if (run.size > 1) out += run
        return out
    }
    private fun basin(b: Shop): List<V2> { val w = b.way.perp() * 25.5f; return listOf(b.pos - b.way * 4f + w, b.pos + b.way * 44f + w, b.pos + b.way * 44f - w, b.pos - b.way * 4f - w) }
    private fun canals(s: Sim, n: Float) {
        val q = s.state; val e = here?.relief ?: return; val v = s.net.version; val stone = g.mix(0xFFE2DACA.toInt(), 0xFF7C7D86.toInt(), n); val key = listOf(v, q.shops.size, q.rounds.size)
        val lines = axes; val rel = e
        fix("quays", key, stone) {
            fun rim(l: List<V2>) { for (r in clear(s, l, 3.4f)) ribbon(r, 7.5f, 15f, Kit.tone(1f), Kit.tone(.8f)) { 1.7f } }
            for (l in lines) { val t = Track(l); val p = t.samples(4f); if (p.size < 2) continue; val o = p.indices.map { (p[min(it + 1, p.size - 1)] - p[max(0, it - 1)]).unit().perp() * 15.4f }; rim(p.mapIndexed { i, x -> x + o[i] }); rim(p.mapIndexed { i, x -> x - o[i] }) }
            for (b in q.shops) rim(basin(b))
            for (c in q.rounds) { val o = Cell.pos(c); rim((0..36).map { o + V2(cos(it * .1745f), sin(it * .1745f)) * 31.8f }) }
        }
        // L'eau du canal, au ras du quai ; une darse que rien ne relie reste a sec.
        val full = q.shops.filter { s.net.touches(it.cell) }; val rounds = q.rounds.toList()
        names += "canal"
        stage.later("canal", made to key, sea, kind = 2, cast = false) {
            fun pour(l: List<V2>, w: Float) { val t = Track(l); if (t.length < 1f) return; val p = t.samples(6f); var run = ArrayList<V2>()
                fun end() { if (run.size > 1) { val r = run; val u = Track(r); ribbon(r, w, .2f, 0x660000, ends = false) { d -> u.at(d).let { rel.lift(it.x, it.y) } - 6.1f } }; run = ArrayList() }
                for (x in p) if (rel.dry(x) > -6f) run += x else end(); end() }
            for (l in lines) pour(l, 23.6f)
            for (b in full) pour(listOf(b.pos - b.way * 4f, b.pos + b.way * 42f), 45f)
            for (c in rounds) { val o = Cell.pos(c); pour(listOf(o - V2(20f, 0f), o + V2(20f, 0f)), 40f); pour((0..24).map { o + V2(cos(it * .2618f), sin(it * .2618f)) * 20f }, 18f) }
        }
        for (k in q.highways) {
            val (i, j) = Cell.ends(k); val z = g.ease(0f, .45f, g.clock - (g.wayAt[k] ?: -9f))
            if (z > 0f) fix("way$k", (z * 40).toInt() to (n * 8).toInt(), LINE_COLORS[2], .6f, make = highway(Cell.pos(i), Cell.pos(j), z, sea and 0xFFFFFF))
        }
        for (c in q.rounds) Cell.pos(c).let { stage.put("island", it.x, it.y, -1f, 0f, .8f * g.spring((g.clock - (g.roundAt[c] ?: -9f)) / .4f), 0xFF7FA06B.toInt(), make = Kit.island) }
        // Ecluses : deux paires de portes et la maison de l'eclusier.
        g.locks(s)
        for (k in q.locks) {
            val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val d = (b - a).unit(); val m = (a + b) * .5f; val w = d.perp(); val sas = g.sluices[k] ?: continue; val up = if ((s.net.levels[j] ?: 0) >= (s.net.levels[i] ?: 0)) 1f else -1f
            for ((o, open) in listOf(m - d * 15f to sas.first, m + d * 15f to sas.second)) for (z in intArrayOf(-1, 1)) { val h = o + w * (z * 11.4f); val t = lerp(.42f, 1.5f, open); val u = w * (-z * cos(t)) + d * (up * sin(t)); stage.put("leaf", h.x, h.y, 0f, u.yaw(), 1f, make = Kit.leaf) }
            for (z in intArrayOf(-1, 1)) { val r = listOf(m - d * 19f + w * (z * 15.4f), m + d * 19f + w * (z * 15.4f)); fix("bajoyer$k$z", v, stone) { ribbon(r, 7.5f, 17f, Kit.PAPER, Kit.tone(.8f)) { 2.3f } } }
            val spot = listOf(1, -1).map { m + w * (it * 28f) }.firstOrNull { p -> trenches.none { distToSegment(p, it.a, it.b) < it.half + 12f } && q.houses.none { it.pos.dist(p) < 28f } && q.shops.none { it.body.dist(p) < 50f } && e.dry(p) > 12f }
            if (spot != null) stage.put("keeper", spot.x, spot.y, 0f, d.yaw(), 1f, glow = n * 1.6f, make = Kit.keeper)
        }
        s.basins?.let { b -> for ((i, j) in b.weirs) if (!s.net.lock(i, j)) { val a = Cell.pos(i); val c = Cell.pos(j); val m = (a + c) * .5f; if (e.dry(m) < 0f) stage.put("weir", m.x, m.y, 0f, (c - a).yaw(), 1f, make = Kit.weir) } }
        for (h in q.houses) (h.id % 3).let { stage.put("house$it", h.pos.x, h.pos.y, 0f, yaw(Math.toRadians((g.facing[h.id] ?: 0f).toDouble()).toFloat()), pop(h.id, .5f), g.townColor(h.color), .08f + n * 1.7f, .6f, make = Kit.house(it)) }
        for (b in q.shops) works(s, b, pop(b.id, .55f), n)
        for (k in q.cars) {
            if (s.atHome(k)) continue
            val p = g.poses[k.id] ?: continue; val up = !k.stopped && k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1])
            if (!up && s.land.hill(p)) continue
            val a = yaw(g.turns[k.id] ?: 0f); val cap = V2(cos(a), sin(a)); val z = if (k.stopped || k.i > 0) 1f else min(1f, .35f + k.s / 22f)
            // Au bout d'un pont-canal, l'ecart entre le tablier et l'eau se rattrape en douceur.
            val h = if (up) max(-5.2f, over(s, p) + 2.4f) else -5.2f + .35f * sin(g.clock * 1.8f + k.id)
            stage.put("lighter", p.x, p.y, h, a, z, g.townColor(s.house(k.home)?.color ?: continue), .12f + n * 1.8f, .36f, make = Kit.lighter)
            if (!k.stopped) lamp(p, a, h + 3f, cap, n)
            if (k.loaded && g.pinFlies.none { it.car == k.id }) stage.put("load", p.x + cap.x * .6f, p.y + cap.y * .6f, h + 5.2f * z, 0f, .74f, Kit.PAPER, rough = .25f, make = LOAD)
        }
        flying(s)
        for ((i, p) in g.lamps(s).withIndex()) {
            stage.put("tower", p.x, p.y, 0f, 0f, 1f, glow = 1f + 3f * n, make = Kit.lighthouse)
            val a = g.sweepAt() * (if (i % 2 == 0) 1 else -1) + Math.toRadians(i * 67.0).toFloat()
            for (z in 0..1) stage.beam(i * 2 + z, p.x, p.y, 54f, a + z * PI.toFloat(), 0xFFF6E3A6.toInt(), .16f + .34f * n)
        }
    }
    // ================================================================ eau et electricite
    /** Maquette des deux reseaux : pylones et cables, tuyaux sur ponts de pierre, quartiers et ouvrages sur leurs socles. */
    private fun mains(s: Sim, n: Float) {
        val m = g.mains; m.tick(s); val st = s.grid!!.state; val turn = yaw(0f)
        val amber = g.hueOf(2); val blue = g.mix(g.hueOf(1), 0xFF5FA3CC.toInt(), .4f)
        for (w in st.wires) {
            val power = w.flux == Flux.POWER; val z = m.laying(w); if (z <= 0f) continue; val v = m.way(s, w); val t = v.track; val l = t.length * z
            val id = "${w.flux.name[0]}${w.a}.${w.b}"; val key = listOf(System.identityHashCode(v), (z * 30).toInt(), w.twin); val live = abs(w.flow) > .05f; val out = w.off > 0f
            val col = if (out) 0xFF8D8A84.toInt() else if (w.heat > .02f) g.mix(if (power) amber else blue, GameView.ALERT, w.heat * (.7f + .3f * g.beat())) else g.mix(if (power) amber else blue, 0xFF9A968F.toInt(), if (live) 0f else .45f)
            if (power) {
                // Poteaux reguliers, cables qui pendent un peu entre eux.
                val c = max(1, (t.length / 74f).roundToInt()); val at = (0..c).map { 25f + (t.length - 50f) * it / c }.filterIndexed { i, q -> i == 0 || i == c || !s.land.water(t.at(q), 6f) }
                for ((i, q) in at.withIndex()) if (q <= l) { val p = t.at(q); stage.put("pole", p.x, p.y, 0f, t.dir(q).yaw(), if (z < 1f) g.spring(((l - q) / 60f).coerceIn(0f, 1f)) else 1f, make = Power.pole) }
                fix("cable$id", key, col, .5f, .25f + n * 1.2f) {
                    for (i in 0 until at.lastIndex) for (o in if (w.twin) listOf(-7f, -2.4f, 2.4f, 7f) else listOf(-7f, 7f)) { var a = V2(0f, 0f); var h = 0f
                        for (j in 0..5) { val q = at[i] + (at[i + 1] - at[i]) * j / 5; if (q > l) break; val p = t.at(q) + t.dir(q).perp() * o; val y = 27.4f - 5f * (1f - (j / 2.5f - 1f).pow(2)); if (j > 0) beam(a.x, h, a.y, p.x, y, p.y, if (w.twin) 1.7f else 1.5f, Kit.tone(1f)); a = p; h = y } }
                }
                if (live && z >= 1f) { val gap = 62f; var q = m.drift(w).mod(gap); while (q < t.length - 25f) { if (q > 25f) { val k = at.indexOfLast { it <= q }.coerceIn(0, at.size - 2); val f = (q - at[k]) / (at[k + 1] - at[k]); val y = 27.6f - 5f * (1f - (f * 2f - 1f).pow(2)); val p = t.at(q); val d = t.dir(q).perp() * 7f
                    for (e in intArrayOf(-1, 1)) stage.put("spark", p.x + d.x * e, p.y + d.y * e, y, 0f, .85f, 0xFFFFF1C4.toInt(), 1.6f + 2f * n, make = Kit.spark) }; q += gap } }
            } else {
                val u = span(t); val wide = if (w.twin) 15f else 9f
                if (u.leaps.isNotEmpty() && z >= 1f) fix("arch$id", System.identityHashCode(v) to w.twin, rough = .8f) { viaduct(u, wide + 9f) }
                fix("pipe$id", key, col, .4f, .05f + n * .35f) { val p = if (z >= 1f) v.pts else { val k = max(2, (l / 8f).toInt()); (0..k).map { t.at(l * it / k) } }
                    if (Track(p).length > 2f) for (o in if (w.twin) listOf(-4f, 4f) else listOf(0f)) { ribbon(p, 8.4f, 4.6f, Kit.tone(.82f), Kit.tone(.68f), off = o) { u.y(it) + 5.2f }; ribbon(p, 5.4f, 1.2f, Kit.tone(1f), Kit.tone(.92f), off = o) { u.y(it) + 6.1f } }
                    // Colliers.
                    var q = 34f; while (q < l - 24f) { val c = t.at(q); val d = t.dir(q); ribbon(listOf(c - d * 1.3f, c + d * 1.3f), wide + 1.4f, 6.6f, Kit.tone(.6f)) { u.y(q) + 6.7f }; q += 46f } }
                if (live && z >= 1f) { val gap = 46f; var q = m.drift(w).mod(gap); while (q < t.length - 26f) { if (q > 26f) { val p = t.at(q); val d = t.dir(q); val y = u.y(q); val tilt = atan((u.y(min(t.length, q + 5f)) - u.y(max(0f, q - 5f))) / 10f)
                    for (o in if (w.twin) listOf(-4f, 4f) else listOf(0f)) { val e = p + d.perp() * o; stage.put("pulse", e.x, e.y, y + 6f, d.yaw(), 1f, 0xFFE8F4FA.toInt(), .3f + 1.2f * n, make = Power.pulse, pitch = slope(p, d) + tilt) } }; q += gap } }
            }
        }
        for (x in st.nodes) {
            val z = m.size(x); if (z <= 0f) continue; val p = x.pos; val client = x.kind.client
            stage.put(if (client) "base" else "slab", p.x, p.y, 0f, 0f, z, make = if (client) Power.base else Power.slab)
            fun gauge(name: String, from: Float, sweep: Float, v: Float, col: Int) { val k = (v.coerceIn(0f, 1f) * 12).roundToInt()
                stage.put("dim$name", p.x, p.y, -.5f, turn, z, g.mix(0xFFEDE6D8.toInt(), col, .3f), 0f, make = Power.arc(from, sweep)); if (k > 0) stage.put("lit$name$k", p.x, p.y, 0f, turn, z, col, .3f + n * 1.2f, make = Power.arc(from, sweep * k / 12f)) }
            if (client) {
                val on = min(m.level(x, Flux.POWER), 1f); val glow = .05f + n * 1.7f * on
                gauge("P", 97f, 166f, m.level(x, Flux.POWER), amber); gauge("W", 83f, -166f, m.level(x, Flux.WATER), blue)
                when (x.kind) {
                    Knot.FACTORY -> stage.put("works", p.x, p.y, 0f, turn, z * (.88f + .12f * x.level), 0xFF6E7F8C.toInt(), glow, .7f, make = Power.factory)
                    Knot.FARM -> stage.put("farm", p.x, p.y, 0f, turn, z * (.88f + .12f * x.level), 0xFF7B9A5E.toInt(), glow, .7f, make = Power.farm)
                    else -> if (x.level > 1) { val b = if (x.level == 2) intArrayOf(10, 9, 18)[x.id % 3] else intArrayOf(11, 13, 12)[x.id % 3]; val late = n > .5f
                        stage.put("city${10 + b}$late", p.x, p.y, 1.6f, turn, z, g.mix(-1, 0xFF9496A2.toInt(), n), glow, .8f, make = (if (late) blocksNight else blocks)[b].make) }
                    else (x.id % 3).let { stage.put("house$it", p.x, p.y, 2f, turn + PI.toFloat() / 2, z * 1.05f, HOMES[x.id % HOMES.size], glow, .6f, make = Kit.house(it)) }
                }
                if (x.kind == Knot.FACTORY && on > .5f) puffs(p + V2(11f, -15f).rot(turn), 33f, x.id, .55f)
                continue
            }
            val col = if (x.kind.takes(Flux.WATER)) blue else amber; val give = if (x.kind.store) x.stock / Grid.STOCK else (x.output / x.kind.give).coerceIn(0f, 1f)
            gauge("S", -90f, 360f, give, col)
            val (name, make) = when (x.kind) { Knot.PLANT -> "plant" to Power.plant; Knot.SOLAR -> "solar" to Power.solar; Knot.WIND -> "mast" to Power.mast; Knot.PUMP -> "pump" to Power.pump; Knot.BATTERY -> "battery" to Power.battery; else -> "reserve" to Power.tower }
            stage.put(name, p.x, p.y, 0f, turn, z, col, .05f + n * 1.4f, .6f, make = make)
            if (x.kind == Knot.WIND) stage.put("rotor", p.x - sin(turn) * 6f, p.y + cos(turn) * 6f, Power.HUB * z, turn, z, amber, pitch = -m.turning(x), make = Power.rotor)
            if (x.kind == Knot.PLANT && x.output > .1f) for (e in listOf(-10f, 9f)) puffs(p + V2(e, -6f).rot(turn), 31f, x.id + e.toInt(), .5f + .5f * give)
        }
    }
    /** Volutes : trois boules qui montent, gonflent et s'effacent. */
    private fun puffs(p: V2, h: Float, seed: Int, k: Float) { for (i in 0..2) { val t = (g.clock * .24f + i / 3f + seed * .17f).mod(1f); val z = k * sin(PI.toFloat() * min(1f, t * 1.05f)).coerceAtLeast(.02f) * (.7f + t); stage.put("puff", p.x + t * 13f, p.y - t * 5f, h + t * 34f, 0f, z, make = Power.puff) } }
    private val HOMES = intArrayOf(0xFFC4775A.toInt(), 0xFFB5654A.toInt(), 0xFFA9583F.toInt(), 0xFF8C6A5B.toInt())
    private fun pop(id: Int, d: Float): Float { var z = g.births[id]?.let { g.spring((g.clock - it) / d) } ?: 1f; for (e in g.hits) if (e.station == id) z *= 1f + e.amp * g.bounce(g.clock - e.t0); return max(0f, z) }
    private fun slopes(p: V2) = hills?.y(p) ?: 0f
    private fun highway(a: V2, b: V2, z: Float, water: Int = -1): Mesh.() -> Unit = {
        val l = a.dist(b); val d = (b - a).unit(); val m = max(6, (l / 9f).toInt()); val p = (0..m).map { a + (b - a) * (it / m.toFloat()) }
        fun y(x: Float) = 2.4f + rise(x, l) * z
        ribbon(p, 30f, 4f, Kit.tone(.8f)) { y(it) }; ribbon(p, 24f, 1f, if (water >= 0) Kit.own(water) else Kit.tone(1f)) { y(it) + .5f }
        for (o in listOf(-14.2f, 14.2f)) ribbon(p, 1.8f, 4f, Kit.PAPER, off = o, ends = false) { y(it) + 3f }
        var x = 14f; if (water < 0) while (x < l - 20f) { val x0 = x; ribbon(listOf(a + d * x, a + d * (x + 10f)), 1.6f, .5f, Kit.PAPER, ends = false) { y(x0 + it) + .9f }; x += 24f }
        x = 46f; while (x < l - 40f) { val c = a + d * x; if (y(x) > 12f) lathe(c.x, c.y, listOf(5f to -20f, 4f to y(x) - 3f, 9f to y(x) - 1.4f), 12) { Kit.STONE }; x += 64f }
    }
    private fun shop(s: Sim, b: Shop, z: Float, asphalt: Int, n: Float) {
        val m = b.pos + b.way * 13f; val w = b.way.perp()
        fix("rim${b.id}", 0, g.mix(0xFFE9E2D3.toInt(), 0xFF7C7D86.toInt(), n)) { ribbon(listOf(b.pos + b.way * -6f, b.pos + b.way * 30f), 51f, 9f, Kit.tone(1f), ends = false) { 1.7f } }
        fix("park${b.id}", 0, asphalt, .9f) {
            ribbon(listOf(b.pos + b.way * -3.4f, b.pos + b.way * 30f), 47.6f, 2.4f, Kit.tone(1f), ends = false) { 2f }
            for (i in -1..1) { val o = m + w * (i * 12.4f); ribbon(listOf(o + b.way * 1f, o + b.way * 12f), 1.2f, .4f, Kit.PAPER, ends = false) { 2.3f } }
        }
        // Relie : la route entre franchement, un seuil a la couleur du magasin. Sinon le trottoir reste ferme.
        val to = s.net.around(b.cell).firstOrNull()?.let { (Cell.pos(it) - b.pos).unit() }
        if (to != null) {
            fix("mouth${b.id}", to, asphalt, .9f) { ribbon(listOf(b.pos + b.way * 4f, b.pos, b.pos + to * 27f), 23f, 1f, Kit.tone(1f), ends = false) { 2.05f } }
            fix("sill${b.id}", to, g.townColor(b.color), .6f, .15f + n) { val c = b.pos + to * 25f; for (i in 0..1) { val o = c - to * (i * 8f); ribbon(listOf(o + to.perp() * 7f, o - to * 5f, o - to.perp() * 7f), 3f, .6f, Kit.tone(1f), ends = false) { 2.5f } } }
        }
        works(s, b, z, n)
    }
    /** Le batiment et ses demandes. */
    private fun works(s: Sim, b: Shop, z: Float, n: Float) {
        // Le batiment rougit au battement quand il deborde ; entre deux, sa couleur reste lisible.
        val col = g.mix(g.townColor(b.color), 0xFFD23A28.toInt(), b.overload.coerceIn(0f, 1f) * .4f * g.beat())
        (b.id % 3).let { stage.put("shop$it", b.body.x, b.body.y, 0f, 0f, z, col, .1f + n * 1.6f, .55f, make = Kit.shop(it)) }
        for (i in 0 until min(12, b.pins)) {
            val u = if (i == b.pins - 1) g.spring((g.clock - (g.pinAt[b.id] ?: -9f)) / .35f) else 1f; val p = pin(b, i)
            stage.put("pin", p.x, p.y, 28.2f * z, 0f, u, if (i >= Sim.SHOP_ROOM) Kit.INK else Kit.PAPER, rough = .25f, make = Kit.pin)
        }
    }
    private fun pin(b: Shop, i: Int): V2 { val a = (i % 4 - 1.5f) * 12.5f; val c = -14f + (i / 4) * 12.5f; return b.body + if (g.cam.upright) V2(c, -a) else V2(a, c) }

    companion object {
        const val X0 = -260f; const val X1 = 1860f; const val Z0 = -220f; const val Z1 = 1120f
        private const val CELL = 10f; private const val MW = 213; private const val MH = 135
        private const val LINE = 11f
        private val LOAD: Mesh.() -> Unit = { ball(0f, 4.4f, 0f, 4.6f, Kit.tone(1f), 1f, 14) }
        /** Rangs dans Kit.city : maisons, immeubles, batiments singuliers. */
        private val LOW = listOf(0, 1, 2, 3, 4, 5, 18, 8); private val TALL = listOf(6, 7, 8, 9, 10, 11, 12, 13, 14); private val SPECIAL = listOf(15, 16, 17, 19)
        private val LAMP = 0xFFFFDFA0.toInt()
    }
}
