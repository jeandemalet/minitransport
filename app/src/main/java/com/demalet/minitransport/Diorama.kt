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
    private var plantKey: Any? = null; private var plantAt = -9f
    /** Tout ce qui depend du terrain seul, prepare a l'ecart. */
    private class Scenery(val id: Int, val relief: Relief, val patches: List<Relief.Patch>, val plants: List<Plant>, val mills: List<V2>, val huts: Mesh.() -> Unit, val woods: Mesh.() -> Unit, val towns: Mesh.() -> Unit, val fields: Mesh.(Map<Int, Mesh>) -> Unit, val clime: Clime) { /** Sol sous chaque moulin. */ val tall by lazy { mills.map { relief.height(it) } } }
    @Volatile private var sown: Scenery? = null
    private var here: Scenery? = null
    private fun smooth(x: Float) = Relief.smooth(x)
    private val lift: (Float, Float) -> Float = { x, z -> here?.relief?.lift(x, z) ?: 0f }
    /** Pente du sol dans une direction. */
    private fun slope(p: V2, d: V2) = atan((lift(p.x + d.x * 8f, p.y + d.y * 8f) - lift(p.x - d.x * 8f, p.y - d.y * 8f)) / 16f)

    private fun fix(n: String, key: Any, tint: Int = -1, rough: Float = .8f, glow: Float = 0f, cast: Boolean = true, make: Mesh.() -> Unit) { names += n; stage.fix(n, key to made, tint, rough, glow, cast, make = make) }
    /** Rues : la premiere image les attend, les suivantes se refont a cote sans jamais arreter le trait. */
    private var paved: Any? = null
    private fun pave(n: String, key: Any, tint: Int = -1, rough: Float = .8f, cast: Boolean = true, make: Mesh.() -> Unit) { names += n; if (paved != made) stage.fix(n, key to made, tint, rough, 0f, cast, make = make).also { stage.settled(n, key to made) } else stage.later(n, key to made, tint, rough, cast = cast, leafy = Float.NaN, live = true, make = make) }
    /** Cap de la carte a partir d'un angle d'ecran. */
    private fun yaw(a: Float) = a + g.cam.angle
    private fun V2.yaw() = atan2(y, x)

    private val customs = Customs(g, stage, ::slopes)
    /** Rues en pente et maisons perchees du moment : le terrain s'y met de niveau. */
    private var ramps = emptyList<Pair<V2, V2>>(); private var rampsOf = -1; private var rampsFor = -1
    private fun terraces(s: Sim) { val e = here ?: return; if (s.manners?.climbs != true) { ramps = emptyList(); return }; val v = s.net.version * 1000 + s.state.houses.size; if (v == rampsOf && made == rampsFor) return; rampsOf = v; rampsFor = made
        ramps = s.net.climbs.sorted().map { k -> Cell.ends(k).let { (a, b) -> Cell.pos(a) to Cell.pos(b) } } + s.state.houses.filter { h -> e.relief.hill(h.pos) > 0f && s.net.around(h.cell).none { Cell.key(h.cell, it) in s.net.climbs } }.map { it.pos to it.pos } }
    private fun perch(p: V2) = if (ramps.isEmpty()) 0f else here?.relief?.hill(p) ?: 0f
    fun show(s: Sim) {
        // Par petits paliers : le soir, les pieces ne sont pas repeintes a chaque image.
        val n = Math.round(g.night * 64f) / 64f; names.clear(); loft.clear(); stage.clock = g.clock
        sea = g.mix(g.mix(g.waterNow, 0xFF4F9DB4.toInt(), .7f), 0xFF2F5872.toInt(), n)
        cutsNow = if (s.state.road) mouths(s) else bores(s); terraces(s)
        stage.year.let { y -> val e = g.season(s); y[0] = max(e.snow, if (s.state.road) customs.frost * .9f else 0f); y[1] = e.gold; y[2] = e.bloom; y[3] = n }
        sky(s, n); country(n); scatter(s, n)
        if (s.state.road) town(s, n) else { rails(s, n); cruise(s, n) }
        glows(s, n); balloons(s, n); air(s, n)
        stage.keep("", names); stage.end()
    }

    // ================================================================ lumiere
    /** Le soleil fait sa course en un jour de jeu : aube, midi, heure doree. La nuit, la lune prend sa place. */
    private fun sky(s: Sim, n: Float) {
        val day = g.finder.hour(s); val dark = g.dark && !g.finder.free; val turn = if (g.cam.upright) -PI.toFloat() / 2 else 0f; val pi = PI.toFloat()
        val sun = if (dark) 0f else g.ease(.955f, 1f, day) + 1f - g.ease(.68f, .77f, day)
        val haze: Int; val az: Float; val el: Float; val power: Float; val warm: Float
        if (sun > 0f) {
            val t = if (day > .9f) 0f else day / .77f; val high = sin(pi * (.12f + .8f * t))
            warm = 1f - smooth((high - .3f) / .5f); az = pi + .3f + (pi - .55f) * t; el = .3f + .72f * high; power = 2.5f * min(1f, sun)
        } else {
            val t = if (dark) day else ((day - .77f) / .185f).coerceIn(0f, 1f); warm = 0f
            az = pi + .5f + (pi - 1f) * t; el = .62f + .3f * sin(pi * t); power = 1.7f * smooth(min(t, 1f - t) * 12f)
        }
        haze = g.mix(g.mix(0xFFCADCE2.toInt(), 0xFFEBC6A0.toInt(), warm), 0xFF26303F.toInt(), n)
        // L'air voile le lointain de la meme facon quelle que soit la focale.
        val far = g.cam.far; val usual = far * Camera.REACH / g.cam.reach
        stage.light(n, az + turn, el, power, warm * (1f - n), haze, far + usual * .2f, usual * 1.7f)
        stage.look = g.finder.look; stage.blur = g.finder.blur; if (stage.blur > 0f) stage.sharp = g.finder.distance()
    }
    /** Flaques de lumiere aux stations et le long des rues, et phares des vehicules. */
    private fun glows(s: Sim, n: Float) {
        if (n < .05f) return
        val seen = listOf(made, s.net.version, s.state.stations.size, s.state.road, hillOf); if (seen != lampsFor) { lampsFor = seen; lampsAt = s.state.stations.map { it.pos } + if (s.state.road) s.net.nodes.filter { (it % 64 + it / 64) % 2 == 0 && !s.land.hill(Cell.pos(it)) && slopes(Cell.pos(it)) == 0f }.map { Cell.pos(it) } else emptyList() }
        val rail = !s.state.road; names += "halo"
        stage.fix("halo", listOf(made, lampsAt.size, s.net.version, rail), LAMP, 0f, n * (if (rail) .42f else .3f), cast = false, light = true) { with(Kit) { for (p in lampsAt) pool(p.x, p.y, if (rail) 62f else 40f, 3.4f) } }
    }
    private var lampsAt = emptyList<V2>(); private var lampsFor: List<Any?>? = null
    private fun lamp(p: V2, a: Float, h: Float, d: V2, n: Float) { if (n > .05f) stage.shine("beams", p.x, p.y, h + 1f, a, slope(p, d), LAMP, n * .5f, Kit.beams) }

    private var cutsNow = emptyList<com.demalet.minitransport.stage.Relief.Mouth>()
    // ================================================================ pays
    private fun country(n: Float) {
        val e = here ?: return; val gatesNow = cutsNow
        val c = e.clime; val soil = g.mix(g.mix(g.ground, c.soil or (255 shl 24), if (c == Clime.DESERT) .8f else .5f), 0xFF5C6A68.toInt(), n).let { g.mix(it, 0xFF4F6660.toInt(), .28f * customs.gloom) }
        stage.arid = if (c == Clime.DESERT) 1f else 0f
        for (i in e.patches.indices) { names += "ground$i"; names += "water$i"
            val cut = if (i == 0) gatesNow else emptyList()
            run { val up = if (i == 0) ramps else emptyList(); val plain = cut.isEmpty() && up.isEmpty(); stage.later("ground$i", if (plain) made else made to (cut to up), soil, .92f, kind = 1, cast = i < 2, make = if (plain) e.patches[i].land else { { e.relief.centre(cut, up).land(this) } }) }
            stage.later("water$i", made, sea, kind = 2, cast = false, make = e.patches[i].water) }
        names += "huts"; names += "woods"; names += "towns"; names += "fields"
        stage.later("huts", made, g.mix(when (c) { Clime.NORD -> 0xFF7D848D; Clime.JAPON -> 0xFF6E747C; Clime.DESERT -> 0xFFD6BC90; Clime.TROPIQUE -> 0xFFBE9C60; else -> 0xFFC4775A }.toInt(), 0xFF6B5D62.toInt(), n), .85f, n * 1.6f, 3, false, make = e.huts)
        stage.later("woods", made, dusky(g.mix(c.leaf, c.dark, .5f), n), .95f, 0f, 3, false, .7f, make = e.woods)
        (n > .5f).let { late -> stage.later("fields", made to late, -1, .95f, 0f, 3, false, 1f) { e.fields(this, if (late) floraLate else flora) } }
        stage.later("towns", made, g.mix(0xFFFFFFFF.toInt(), 0xFF9A9CA8.toInt(), n), .85f, n * 1.6f, 3, false, make = e.towns)
        for ((i, p) in e.mills.withIndex()) {
            val y = e.tall[i] - lift(p.x, p.y); val a = .5f + i; stage.put("mill", p.x, p.y, y, a, 1.25f, g.mix(-1, 0xFF9A9CA8.toInt(), n), n * 1.5f, make = Kit.mill)
            stage.put("sails", p.x - sin(a) * 10f, p.y + cos(a) * 10f, y + 32.5f, a, 1.25f, pitch = g.clock * .5f + i, make = Kit.sails)
        }
    }
    /** Feuillage d'un pays, bleui par la nuit. */
    private fun dusky(c: Int, n: Float) = (c or (255 shl 24)).let { g.mix(it, g.mix(it, 0xFF2E5160.toInt(), .5f), n) }
    private fun sow(id: Int, t: Terrain, layout: Long, road: Boolean, city: String, clime: Clime, sky: Skyline): Scenery {
        val e = Relief(t, layout, sky, road && TRAITS[city] == Trait.PENTE); val r = Random(layout + 11); val kept = Country(e, t, layout, road, clime, blocks.map { it.r }, city, X0, X1, Z0, Z1).grow().plants
        // Au loin : bourgs et leurs faubourgs, villages au milieu de leurs champs, bois et moulins.
        val houses = ArrayList<FloatArray>(); val big = ArrayList<FloatArray>(); val trees = ArrayList<FloatArray>(); val crops = ArrayList<FloatArray>(); val mills = ArrayList<V2>()
        fun spot(m: Float): V2 { while (true) { val p = V2(800f + (r.nextFloat() * 2 - 1) * (940f + m), 450f + (r.nextFloat() * 2 - 1) * (590f + m)); if (p.x < X0 - 30f || p.x > X1 + 30f || p.y < Z0 - 30f || p.y > Z1 + 30f) return p } }
        fun clear(p: V2, m: Float) = p.x < X0 - m || p.x > X1 + m || p.y < Z0 - m || p.y > Z1 + m
        for (v in 0 until 46) {
            val town = v < 12; val c = spot(if (town) 420f else 1500f); val a0 = r.nextFloat() * 3f; val u = V2(cos(a0), sin(a0)); val w = u.perp(); val home = clime.homes[r.nextInt(clime.homes.size)]
            fun ok(q: V2, m: Float): Float? { if (!clear(q, 25f) || e.shore(q) < 14f + m) return null; return e.height(q).takeIf { it < 90f } }
            if (town) for (j in -3..3) for (i in -3..3) { val q = c + u * (i * 37f) + w * (j * 37f); val d = q.dist(c); if (i == 1 || d > 125f + 25f * r.nextFloat()) continue
                val y = ok(q, 20f) ?: continue; val set = if (d < 60f) clime.flats else if (d < 95f && r.nextInt(2) == 0) clime.flats else clime.homes
                big += floatArrayOf(q.x, y, q.y, (if (i == 0 && j == 0) clime.marks[0] else set[r.nextInt(set.size)]).toFloat(), a0 + r.nextInt(4) * 1.5708f) }
            else {
                ok(c, 20f)?.let { big += floatArrayOf(c.x, it, c.y, clime.marks[0].toFloat(), a0) }
                for (i in 0 until 9 + r.nextInt(10)) { val a = i * 2.4f; val q = c + V2(cos(a), sin(a)) * (30f + 15f * sqrt(i.toFloat())); val y = ok(q, 20f) ?: continue
                    if (i < 5) big += floatArrayOf(q.x, y, q.y, home.toFloat(), a + 1.57f) else houses += floatArrayOf(q.x, y, q.y, 0f, a + 1.57f) }
                // Champs du village, en damier de parcelles.
                for (k in 0..4) { val o = c + V2(cos(k * 1.257f + a0), sin(k * 1.257f + a0)) * (125f + 20f * r.nextFloat()); val crop = clime.crops[r.nextInt(clime.crops.size)].toFloat(); if (o.dist(V2(800f, 450f)) > 2300f) continue
                    for (j in -1..1) for (i in -1..1) { val q = o + u * (i * 25.2f) + w * (j * 25.2f); val y = ok(q, 14f) ?: continue; if (y < 46f && abs(e.height(q + u * 12f) - y) < 4f) crops += floatArrayOf(q.x, y, q.y, crop, a0) } }
            }
        }
        val taken = HashSet<Int>(); fun cell(x: Float, z: Float) = floor(z / 24f).toInt() * 4096 + floor(x / 24f).toInt()
        for (l in listOf(houses, big, crops)) for (h in l) for (j in -1..1) for (i in -1..1) taken += cell(h[0] + i * 20f, h[2] + j * 20f)
        for (i in 0 until 9000) { if (trees.size > 2600) break; val p = spot(1500f); if (e.noise(p.x / 190f + 8f, p.y / 190f) < .56f || !clear(p, 12f) || cell(p.x, p.y) in taken || e.shore(p) < 26f) continue
            // Au desert, rien ne pousse loin de l'eau ; sous les tropiques, pas de sapins.
            if (clime == Clime.DESERT && e.shore(p, 240f) > 60f + 150f * r.nextFloat()) continue
            val y = e.height(p); if (y < 190f) trees += floatArrayOf(p.x, y, p.y, if (clime != Clime.DESERT && clime != Clime.TROPIQUE && clime != Clime.LATIN && (y > 60f || r.nextInt(3) == 0)) 1f else 0f, 1f + r.nextFloat() * .9f) }
        for (i in 0 until 60) { if (mills.size == 4) break; val p = spot(260f); if (e.shore(p) > 70f && e.height(p) < 40f && mills.none { it.dist(p) < 500f } && cell(p.x, p.y) !in taken && clime.ordinal < 4) mills += p }
        // Les iles du large : un bouquet d'arbres, parfois trois maisons de pecheurs.
        for (l in e.islets()) { val n = (l.r / 9f).toInt()
            for (i in 0 until n) { val a = r.nextFloat() * 6.28f; val p = l.c + V2(cos(a), sin(a)) * (l.r * sqrt(r.nextFloat())); if (e.shore(p) > 20f) trees += floatArrayOf(p.x, e.height(p), p.y, if (clime == Clime.NORD || clime == Clime.JAPON) 1f else 0f, 1f + r.nextFloat() * .9f) }
            if (r.nextInt(2) == 0) for (i in 0..2) { val p = l.c + V2((i - 1) * 27f, 9f * r.nextFloat()); if (e.shore(p) > 24f) houses += floatArrayOf(p.x, e.height(p), p.y, 0f, .3f * r.nextFloat()) } }
        val hut = Mesh().apply(Kit.hut); val bush = Mesh().apply(Kit.bush); val fir = Mesh().apply(Kit.fir)
        val sheets = listOf(e.centre(), e.around(), e.horizon())
        return Scenery(id, e, sheets, kept, mills, { for (h in houses) stamp(hut, h[0], h[1], h[2], 1.1f, h[4]) }, { for (h in trees) stamp(if (h[3] > 0f) fir else bush, h[0], h[1], h[2], h[4], h[0]) }, { for (h in big) stamp(day[h[3].toInt()], h[0], h[1], h[2], 1f, h[4]) }, { m -> for (h in crops) stamp(m[h[3].toInt()]!!, h[0], h[1], h[2], 1.7f, h[4]) }, clime)
    }
    /** Distance de chaque case au bord de la voie ou de la rue la plus proche, jusqu'a une soixantaine. */
    private fun ways(s: Sim): FloatArray {
        val out = FloatArray(MW * MH) { 99f }; val r = (66f / CELL).toInt()
        // Distance au segment, case par case dans sa boite.
        fun run(a: V2, b: V2, half: Float) {
            val ax = a.x; val ay = a.y; val dx = b.x - ax; val dy = b.y - ay; val n = dx * dx + dy * dy
            val i0 = max(0, ((min(ax, b.x) - X0) / CELL).toInt() - r); val i1 = min(MW - 1, ((max(ax, b.x) - X0) / CELL).toInt() + r); val j0 = max(0, ((min(ay, b.y) - Z0) / CELL).toInt() - r); val j1 = min(MH - 1, ((max(ay, b.y) - Z0) / CELL).toInt() + r)
            for (j in j0..j1) { val y = Z0 + (j + .5f) * CELL - ay; for (i in i0..i1) { val x = X0 + (i + .5f) * CELL - ax; val t = if (n < 1e-6f) 0f else ((x * dx + y * dy) / n).coerceIn(0f, 1f); val ex = x - dx * t; val ey = y - dy * t; val k = j * MW + i; val o = out[k] + half; if (o <= 0f) continue; val v = ex * ex + ey * ey; if (v < o * o) out[k] = sqrt(v) - half } }
        }
        fun mark(p: V2, half: Float) = run(p, p, half)
        for (l in s.state.network) if (laid(l.id)) for (t in l.tracks) { val half = if (hauls(l.id)) 14f else 9f; if (drifts(l.id) || l.id == KITE) continue; var q = 0f; while (q < t.length + 7f) { val p = t.at(min(q, t.length)); if (lofty(l.id) || !s.land.hill(p, -1f)) mark(p, half); q += 7f } }
        for (k in s.state.roads) { val (i, j) = Cell.ends(k); if (k in s.net.dug && s.land.hill(Cell.pos(i), -1f) && s.land.hill(Cell.pos(j), -1f)) continue; run(Cell.pos(i), Cell.pos(j), 17f) }
        for (c in s.state.rounds) mark(Cell.pos(c), 31f)
        for (k in s.state.highways) { val (i, j) = Cell.ends(k); val p = s.net.fly(i, j).samples(12f); for (m in 1 until p.size) run(p[m - 1], p[m], 17f) }
        for (x in s.state.stations) if (x.port) s.shore(x)?.let { b -> val e = (b - x.pos).unit(); run(x.pos, b, 9f); if (b.dist(x.pos) > g.PATH) mark(b - e * 14f + e.perp() * 17f, 13f) }
        return out
    }
    private fun clearOf(s: Sim, q: Plant): Boolean {
        val p = q.p; val m = q.r + 4f
        for (x in s.state.stations) {
            val d = p - x.pos
            if (d.len < 40f + m) return false
            if (x.air) s.field(x).let { f -> if (distToSegment(p, f.mid - f.axis * 88f, f.mid + f.axis * 88f) < 20f + m || distToSegment(p, f.hall - f.axis * 26f, f.hall + f.axis * 26f) < 14f + m) return false }
            // La file des voyageurs garde sa place.
            if (g.queues.near(x, d, m)) return false
        }
        return s.state.houses.none { it.pos.dist(p) < 24f + m } && s.state.shops.none { it.body.dist(p) < (52f) + m || it.pos.dist(p) < 38f + m }
    }
    /** Le decor de la carte est pret : la camera peut se pencher. */
    fun prepare(s: Sim): Boolean {
        stage.begin()
        if (land !== s.land) {
            land = s.land; made++; plantKey = null; here = null; sown = null; val id = made; val city = s.state.city; val clime = Clime.of(city); val sky = Skyline.of(s.state.city); val layout = s.state.layout; val road = s.state.road; val t = s.land
            stage.cool(); stage.lift = null; g.cam.rise = null; groves = emptyList(); shownIds.clear(); rising.clear(); relay.clear(); grown = -1
            stage.aside { sown = runCatching { sow(id, t, layout, road, city, clime, sky) }.onFailure { android.util.Log.e("maquette", "decor", it) }.getOrNull() }
        }
        val e = sown ?: return false; if (e.id != made) return false
        if (here !== e) { here = e; stage.lift = lift; g.cam.rise = { p -> lift(p.x, p.y) } }
        if (!stage.has("ground0") { it == made || (it as? Pair<*, *>)?.first == made } || !stage.has("water0", made) || !stage.has("ground1", made) || !stage.has("water1", made)) { country(g.night); if (g.depth > 0f) names.clear(); return false }
        // Premiere image a blanc, sous le plan : la carte graphique prepare ses matieres sans que rien ne noircisse.
        if (!stage.warm()) { if (!stage.warming) { show(s); stage.draw(g.cam, System.nanoTime()) }; return false }
        return true
    }
    /** Plantes et batiments d'un carre de carte, une piece par matiere ; key ne change que si son contenu change. */
    private class Grove(val name: String, val kind: Int, val some: List<Plant>, val ids: List<Int>) { var key = Any(); var late: Boolean? = null }
    private var groves = emptyList<Grove>()
    private var standing = emptyList<Plant>()
    /** Batiments qui sortent de terre, et ceux qui y sont deja. */
    private val rising = HashMap<Plant, Float>()
    private val shownIds = HashSet<Int>()
    /** Debout, mais pas encore dans la piece de leur quartier, qui se batit a cote : ils restent poses a la main d'ici la. */
    private val relay = ArrayList<Plant>()
    private var grown = -1
    private fun scatter(s: Sim, n: Float) {
        val e = here ?: return; val now = g.clock
        // La ville grandit avec les voyageurs transportes.
        val top = if (s.state.free) 900 else s.aims.last(); val size = (24 * (.4f + .6f * min(1f, s.state.delivered / top.toFloat()))).toInt()
        // Sous la neige, personne n'ouvre de parasol.
        val cold = g.season(s).snow > .3f
        // Toute la vague rejoint les autres d'un seul coup.
        val done = if (rising.isNotEmpty() && rising.values.all { now - it > .9f }) rising.keys.toList() else emptyList(); done.forEach(rising::remove); relay += done
        val key = listOf(made, g.cam.upright, s.net.version, s.state.stations.size, g.queues.key(), s.state.houses.size, s.state.shops.size, s.state.stations.sumOf { (if (it.air) 100 + it.strip else 0) + if (it.port) 7 * it.id + 1000 else 0 }, s.state.rounds.size, s.state.highways.size, s.state.network.sumOf { System.identityHashCode(it.tracks).toLong() }, size, cold)
        // Pendant qu'on trace, les arbres s'ecartent quelques fois par seconde, pas a chaque carreau.
        if (done.isNotEmpty() || key != plantKey && (g.drag == null || plantKey == null || now - plantAt !in 0f..0.15f)) { plantAt = now
            val first = grown < 0; grown = size
            // Un batiment qui finit de pousser rejoint les autres ; la carte des voies, elle, ne change qu'avec elles.
            val near = if (plantKey == key) null else ways(s)
            val all = if (near == null) standing else e.plants.filter { q -> (q.kind < CITY || q.rank < size) && !(cold && q.kind in 3..6) && near[((q.p.y - Z0) / CELL).toInt() * MW + ((q.p.x - X0) / CELL).toInt()] > min(q.r + 4f, 60f) && clearOf(s, q) }
            if (plantKey != key) for (q in all) if (q.kind >= CITY && shownIds.add(q.id) && !first) rising[q] = now + q.id % 7 * .12f
            standing = all; plantKey = key; val old = groves.associateBy { it.name }
            groves = all.filter { it !in rising }.groupBy { (((it.p.y - Z0) / 340f).toInt() * 8 + ((it.p.x - X0) / 340f).toInt()) * 4 + (if (it.kind >= CITY) 3 else if (it.kind in DARK) 1 else if (it.kind in LEAF) 0 else 2) }
                .map { (k, l) -> val ids = l.map { it.id }; old["scene${k / 4}.${k % 4}"]?.takeIf { it.ids == ids } ?: Grove("scene${k / 4}.${k % 4}", k % 4, l, ids) }
        }
        val leaf = dusky(e.clime.leaf, n); val dark = dusky(e.clime.dark, n); val wall = g.mix(0xFFFFFFFF.toInt(), 0xFF9496A2.toInt(), n)
        val late = n > .5f
        fun rise(q: Plant, ky: Float) = stage.put("city${q.kind}$late", q.p.x, q.p.y, q.y, q.a, 1f, wall, n * 1.5f, .85f, ky = ky, leafy = 0f, make = (if (late) blocksNight else blocks)[q.kind - CITY].make)
        for ((q, t0) in rising) rise(q, max(.02f, g.spring(((now - t0) / .9f).coerceIn(0f, 1f))))
        if (relay.isNotEmpty()) { relay.removeAll { q -> groves.firstOrNull { it.kind == 3 && q in it.some }?.let { stage.has(it.name, it.key) } != false }; for (q in relay) rise(q, 1f) }
        for (q0 in groves) {
            val kind = q0.kind; val some = q0.some; val name = q0.name; names += name
            if (q0.late != (kind > 1 && late)) { q0.late = kind > 1 && late; q0.key = Any() }
            stage.later(name, q0.key, if (kind == 0) leaf else if (kind == 1) dark else wall, if (kind == 3) .85f else .95f, if (kind == 3) n * 1.5f else 0f, leafy = if (kind == 0 || kind == 2) 1f else 0f) {
                for (q in some) when (q.kind) { 0 -> stamp(tree, q.p.x, q.y - .5f, q.p.y, q.k, q.a); 1 -> stamp(pine, q.p.x, q.y - .5f, q.p.y, q.k, q.a); 2 -> stamp(rock, q.p.x, q.y, q.p.y, q.k, q.a); in 3..6 -> stamp(shades[q.kind - 3], q.p.x, q.y, q.p.y, 1f, q.a); 7 -> stamp(palm, q.p.x, q.y, q.p.y, q.k, q.a); in 8 until CITY -> stamp((if (late) floraLate else flora)[q.kind]!!, q.p.x, q.y, q.p.y, q.k, q.a)
                    else -> { if (q.paved) stamp(plate, q.p.x, q.y, q.p.y, 1f, q.a); stamp((if (late) dusk else day)[q.kind - CITY], q.p.x, q.y, q.p.y, q.k, q.a) } }
            }
        }
    }
    private val tree by lazy { Mesh().apply(Kit.tree) }
    private val pine by lazy { Mesh().apply(Kit.pine) }
    private val palm by lazy { Mesh().apply(Kit.palm) }
    private val flora by lazy { Kit.flora.mapValues { Mesh().apply(it.value) } }
    /** La nuit, champs et vergers s'eteignent comme les toits. */
    private val floraLate by lazy { Kit.flora.mapValues { (_, make) -> Mesh().apply(make).apply { for (i in 0 until count) if (c[i] ushr 24 == 255) c[i] = g.mix(c[i], 0xFF24424C.toInt(), .5f) } } }
    private val plate by lazy { Mesh().apply(Kit.plate) }
    private val rock by lazy { Mesh().apply(Kit.rock) }
    private val shades by lazy { List(4) { Mesh().apply(Kit.parasol(it)) } }
    /** La nuit, les toits s'effacent derriere le reseau. */
    private val blocks by lazy { Kit.city { it } + Landmarks.all { it } }
    /** Le monument s'eteint moins que les toits : on le reconnait encore. */
    private val blocksNight by lazy { Kit.city { g.mix(it, 0x3A4456, .5f) and 0xFFFFFF } + Landmarks.all { g.mix(it, 0x3A4456, .22f) and 0xFFFFFF } }
    /** Chaque volume se construit a sa premiere pose. */
    private class Shelf(some: List<Kit.Built>) { private val made = some.map { lazy { Mesh().apply(it.make) } }; operator fun get(i: Int) = made[i].value }
    private val day by lazy { Shelf(blocks) }
    private val dusk by lazy { Shelf(blocksNight) }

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
            stage.put("bird", q.x, q.y, 95f + 4f * sin(now + i), v.yaw(), 1.1f * (1f - n), 0xFF4A4C55.toInt(), rough = .9f, ky = .15f + 1.1f * abs(sin(now * 5f + i * .7f)), cast = false, make = Kit.bird)
        }
        // Nuit du Nouvel An : les salves montent derriere la ville.
        if (g.gala && n > .4f) g.salvo { u, v, col, age -> val f = 1f - age / 1.8f; val o = mid - b * (180f + 420f * v) + V2(cos(a), sin(a)) * ((u - .5f) * 1100f); val w = 1f - exp(-age * 3f)
            for (j in 0 until 40) { val y = 1f - 2f * (j + .5f) / 40; val r = sqrt(1 - y * y); val h = j * 2.4f; val q = 125f * w; stage.put("spark", o.x + cos(h) * r * q, o.y + sin(h) * r * q, 235f + y * q - 30f * age * age, 0f, 1.7f * f, col, 5f, cast = false, make = Kit.spark) } }
        // Feu d'artifice a chaque etoile.
        for (i in 0..2) if (now - risen[i] < 4.2f) for (w in 0..4) {
            val age = now - risen[i] - w * .55f; if (age < 0f || age > 1.7f) continue
            val o = V2(800f + (w * 7 % 5 - 2) * 230f, 450f + (w * 3 % 5 - 2) * 110f); val col = LINE_COLORS[(w * 2 + i) % 5]; val f = 1f - age / 1.7f
            for (j in 0 until 34) { val y = 1f - 2f * (j + .5f) / 34; val r = sqrt(1 - y * y); val h = j * 2.4f; val u = 105f * (1f - exp(-age * 3.2f)); stage.put("spark", o.x + cos(h) * r * u, o.y + sin(h) * r * u, 190f + y * u - 34f * age * age, 0f, 1.5f * f, col, 5f, cast = false, make = Kit.spark) }
        }
    }

    /** Chaque etoile gagnee lache une montgolfiere au-dessus de la ville, jusqu'a la fin de la partie. */
    private val risen = FloatArray(3) { Float.NaN }
    private var risenOf: Sim? = null
    private fun balloons(s: Sim, n: Float) {
        val won = if (s.state.free) 0 else stars(s.state.game, s.state.city, s.state.delivered, s.state.twist); val now = g.clock
        if (risenOf !== s) { risenOf = s; posts.fill(null); spots.fill(null); look.fill(0f); for (i in 0..2) risen[i] = if (i < won) now - 60f else Float.NaN }
        val a = g.cam.angle; val drift = V2(-sin(a), cos(a)) * (175f * tan(g.cam.tilt))
        for (i in 0 until min(3, won)) {
            if (risen[i].isNaN()) risen[i] = now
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

    /** Deux vagues qui s'ouvrent derriere une coque et s'effacent. */
    private fun wake(p: V2, d: V2, back: Float, wide: Float, z: Float, n: Float) { if (z > .05f) for (i in 0..2) { val u = (g.clock * .3f + i / 3f) % 1f; for (e in intArrayOf(-1, 1)) { val w = p - d * (back + 34f * u) + d.perp() * (e * (wide + 11f * u)); stage.put("wake", w.x, w.y, -5.6f, d.rot(-e * .32f).yaw(), z * (1f - u), g.mix(-1, 0xFFB9CBD6.toInt(), n), .1f, .4f, ky = .3f, kx = z * (.4f + .5f * u), cast = false, make = Customs.WAKE) } } }
    /** Peniches, vedettes et voiliers de passage, avec leur sillage. */
    private fun cruise(s: Sim, n: Float) {
        for ((i, b) in g.cruise(s).boats.withIndex()) {
            val (p, d, k) = s.let { g.cruise(it).at(b, g.clock) }; if (k <= 0f) continue; val z = (if (b.kind == 0) 1.1f else 1.25f) * k; val y = -4.6f + .5f * sin(g.clock * 1.5f + i)
            // Sous un pont, un mat ne passe pas : le voilier devient vedette.
            val kind = if (b.kind == 2 && decks?.under?.contains(lanes.getOrNull(i)) == true) 1 else b.kind
            wake(p, d, if (b.kind == 0) 20f else 11f, if (b.kind == 0) 6f else 3.5f, .7f * k, n)
            stage.put("cruise$kind", p.x, p.y, y, d.yaw(), z, g.mix(-1, 0xFFB4B6C2.toInt(), n), n * 1.5f, .5f, pitch = .015f * sin(g.clock * 1.2f + i), make = when (kind) { 0 -> Kit.barge; 1 -> Kit.launch; else -> Kit.sail })
        }
    }

    // ================================================================ rails
    private val spans = java.util.WeakHashMap<Track, Span>()
    private fun span(t: Track) = spans.getOrPut(t) { Span(t, land!!) }
    /** Hauteur de la voie d'une ligne sous un vehicule. */
    /** Profil d'une ligne aerienne : elle franchit le relief sans jamais le toucher. */
    private val airs = java.util.WeakHashMap<Track, Any>()
    private fun sky(l: Line, t: Track): Span { val v = span(t); val e = here ?: return v; if (airs[t] === e) return v; airs[t] = e
        val n = max(4, (t.length / 6f).toInt()); val st = t.length / n; val gap = when (l.id) { BLIMP -> 52f; BALLOON -> 34f; KITE -> 12f; MONO -> 14f; else -> 0f }
        val h = FloatArray(n + 1) { e.relief.hill(t.at(st * it)).let { y -> if (y > 0f) y + gap else 0f } }
        // Pente bornee : la voie commence a monter avant le pied de la colline.
        for (i in 1..n) h[i] = max(h[i], h[i - 1] - st * .7f); for (i in n - 1 downTo 0) h[i] = max(h[i], h[i + 1] - st * .7f)
        for (i in 0..n) { val s = st * i; h[i] = max(h[i], if (l.id == BLIMP) lerp(42f, 104f, smooth(min(s, t.length - s) / 170f)) else if (l.id == BALLOON) lerp(1.5f, 78f, smooth(min(s, t.length - s) / 130f)) else if (l.id == KITE) lerp(30f, 54f, smooth(min(s, t.length - s) / 80f)) else if (l.id == MONO) 24f else 0f) }
        val ys = FloatArray(n + 1) { i -> var k = 0f; for (j in -2..2) k += h[(i + j).coerceIn(0, n)]; max(k / 5f, h[i] - 3f) }
        v.ys = ys; v.mark = ys.contentHashCode(); return v }
    private fun rise(l: Line?, p: V2): Float { if (l == null) return 0f; var h = 0f; var d = 16f; for (t in l.tracks) { val (y, e) = (if (lofty(l.id)) sky(l, t) else span(t)).near(p); if (e < d) { d = e; h = y } }; return h }
    /** Pont de pierre : rampes pleines sur la berge, arches sur l'eau, parapets, sauf la ou un autre tablier le rejoint. */
    private fun Mesh.viaduct(v: Span, w: Float) {
        val l = v.way.length; val n = max(4, (l / 4f).toInt()); var i = 0
        fun s(i: Int) = l * i / n
        while (i <= n) {
            if (v.y(s(i)) < .05f) { i++; continue }
            val i0 = max(0, i - 1); while (i <= n && v.y(s(i)) >= .05f) i++; val i1 = min(n, i); if (i1 - i0 < 2) continue
            ribbon((i0..i1).map { v.way.at(s(it)) }, w, 4f, Kit.STONE, Kit.own(0xB7AFA2), ends = false, foot = { v.foot(s(i0) + it) }) { v.y(s(i0) + it) + 1.6f }
            for (side in 0..1) { val hid = v.open.getOrNull(side)
                fun off(j: Int) = hid != null && hid[(j * (hid.size - 1f) / n).roundToInt()]
                var j = i0
                while (j < i1) { if (off(j)) { j++; continue }; val j0 = j; while (j < i1 && !off(j + 1)) j++; val j1 = j; j++; if (j1 - j0 < 2) continue
                    ribbon((j0..j1).map { v.way.at(s(it)) }, 1.6f, 4f, Kit.own(0xDCD6C8), off = (w / 2 - .8f) * (side * 2 - 1), ends = false) { v.y(s(j0) + it).let { y -> y + 1f + 3.4f * min(1f, y / 3f) } } } }
        }
    }
    private var lanes = emptyList<Lane>(); private var lanesOf: Any? = null; private var lanesAt: Any? = null
    /** Routes des bateaux : ceux de passage, dans leur ordre, puis le ferry. */
    private fun lanes(s: Sim): List<Lane> {
        val sea = s.line(SEA)?.tracks.orEmpty(); val boats = g.cruise(s).boats; val key = listOf(System.identityHashCode(boats)) + sea.map { System.identityHashCode(it) }
        if (key != lanesOf) { lanesOf = key; lanesAt = boats.map { it.way.pts } + sea.map { it.pts }; lanes = boats.map { Lane(it.way, it.half) } + sea.map { Lane(it, 14f) } }
        return lanes
    }
    private fun breadth(l: Line) = if (l.id == TUK) LINE * 1.6f + 8f else if (hauls(l.id)) LINE * 2f + 8f else LINE + 10f
    private var decks: Decks? = null; private var decksOf: Any? = null
    /** Tous les ouvrages ensemble : ceux qui se croisent partagent un palier. */
    private fun decks(s: Sim) {
        val all = s.state.network.filter { laid(it.id) && !lofty(it.id) }; var sum = 7L; for (l in all) for (t in l.tracks) sum = sum * 1000003 + System.identityHashCode(t); for (t in s.line(SEA)?.tracks.orEmpty()) sum = sum * 1000003 + System.identityHashCode(t); val key = made to sum
        // Chaque modification du reseau refait ses voies : seules restent celles qui servent encore.
        if (key != decksOf) { val on = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>()); for (l in s.state.network) on.addAll(l.tracks); spans.keys.retainAll(on); airs.keys.retainAll(on)
            decksOf = key; decks = Decks(all.flatMap { l -> l.tracks.map { Decks.Part(span(it), breadth(l) / 2) } }, land!!, lanes(s)) }
        for (l in all) for ((i, t) in l.tracks.withIndex()) { val v = span(t); if (v.raised) fix("wet${l.id}.$i", listOf(t.pts, v.mark, made), rough = .8f) { viaduct(v, breadth(l)) } }
        val joints = decks?.joints.orEmpty()
        if (joints.isNotEmpty()) fix("joints", key.second to joints.size, rough = .8f) { for (j in joints) {
            disc(j.p, j.r, j.y + 1.5f, 4f, Kit.STONE, Kit.own(0xB7AFA2), 26)
            if (!j.pile) { lathe(j.p.x, j.p.y, listOf(j.r * .4f to j.y - 7f, j.r - .6f to j.y - 2f), 22) { Kit.own(0xB7AFA2) }; continue }
            val r = if (j.wet) j.r * .66f else j.r - .6f; lathe(j.p.x, j.p.y, listOf(r to (if (j.wet) -27f else -9f), r to j.y - 6f, j.r - .6f to j.y - 2f), 22) { Kit.own(0xB7AFA2) } } }
    }
    private fun rails(s: Sim, n: Float) {
        decks(s)
        for (l in s.state.network) {
            if (!laid(l.id) || drifts(l.id)) continue
            val k = g.skins[l.id] ?: continue; val live = g.clock - k.t0 < .36f; val swell = g.swell[l.id]
            for (i in k.keys.indices) {
                // Le troncon qu'on ecarte reste en filigrane a son ancienne place.
                val held = g.held(l, k.keys[i])
                val pts = g.shown(k, i)
                val key: Any = if (live && k.from[i] != null) g.clock else listOf(k.src[i].pts, made, held, (swell * 20).toInt(), l.tracks.getOrNull(i)?.let { (if (lofty(l.id)) sky(l, it) else span(it)).mark }, if (lofty(l.id)) lanesAt else null)
                // Hauteurs a peine differentes : deux voies qui se croisent ne se disputent pas la meme surface.
                // Sans tram, la voie est eteinte.
                fix("line${l.id}.$i", key, if (held) g.mix(g.tint(l.id), g.ground, .72f) else if (s.bare(l)) g.mix(g.tint(l.id), g.ground, .62f) else g.tint(l.id), .5f, make = way(l, l.tracks.getOrNull(i), pts, LINE * (if (held) .5f else 1f + .55f * swell), 2.6f + (l.id % 7) * .09f))
            }
            // Une onde parcourt le troncon neuf, comme sur le plan.
            val x = (g.clock - k.t0 - .08f) / .42f
            if (x in 0f..1f) for (i in k.keys.indices) if (k.fresh[i]) { val t = k.src[i]; val v = if (lofty(l.id)) sky(l, t) else span(t); val w = 46f * sin(PI.toFloat() * x); val c = g.mix(com.demalet.minitransport.core.LINE_COLORS[l.id], Kit.PAPER, .45f)
                for (j in 0..18) { val at = (t.length * x + w * (j / 9f - 1f)).coerceIn(0f, t.length); val p = t.at(at); stage.put("spark", p.x, p.y, v.y(at) + 6f, 0f, LINE * .11f, c, .5f, make = Kit.spark) } }
        }
        // Trajets des avions et des bateaux : un pointille discret, au sol ou sur l'eau.
        for (l in s.state.network) if (flies(l.id) || l.id == SEA || drifts(l.id)) for ((i, t) in l.tracks.withIndex()) {
            val air = l.id != SEA; val a = t.pts.first(); val b = t.pts.last()
            fix("trace${l.id}.$i", listOf(a, b, t.length), if (air) g.mix(g.tint(l.id), g.ink, .12f) else g.mix(g.ground, g.ink, .12f), .9f, cast = false) {
                var m = if (air) 46f else 22f; while (m < t.length - if (air) 46f else 10f) { val q = t.at(m); disc(q, if (air) 3.1f else 2.3f, if (s.land.water(q, 1f)) -4.9f else 1.1f, .5f, Kit.tone(1f), n = 9); m += if (air) 15f else 16f }
            }
        }
        for (l in s.state.network) for (end in listOf(false, true)) {
            val h = g.grips[l.id * 2 + if (end) 1 else 0] ?: continue; if (s.handle(l, end) == null) continue
            val a = s.station(if (end) l.stops.last() else l.stops.first()).pos; if (a.dist(h) < 12f) continue
            val c = (h - a).unit(); val y = 2.6f + (l.id % 7) * .09f
            fix("end${l.id}.$end", listOf((h.x * 2).toInt(), (h.y * 2).toInt(), a), g.tint(l.id), .5f) { ribbon(listOf(a, h), LINE, 3.4f, Kit.tone(1f), Kit.tone(.8f), ends = false) { y }; ribbon(listOf(h - c.perp() * 12f, h + c.perp() * 12f), LINE, 8f, Kit.tone(1f), Kit.tone(.8f)) { y + 4.6f } }
        }
        s.line(BLIMP)?.tracks?.firstOrNull()?.let { t -> for (q in listOf(t.pts.first(), t.pts.last())) stage.put("mast", q.x, q.y, 0f, 0f, 1f, g.tint(BLIMP), .3f + n, .5f, make = Kit.mast) }
        s.line(BALLOON)?.tracks?.firstOrNull()?.let { t -> val w = s.wind(); for (q in listOf(t.pts.first(), t.pts.last())) { stage.put("pad", q.x, q.y, 0f, 0f, 1.4f, g.tint(BALLOON), 0f, .7f, make = Kit.pad); val e = q + t.dir(0f).perp() * 30f; stage.put("sock", e.x, e.y, 0f, w.yaw() + .12f * sin(g.clock * 2.1f), 1f, g.tint(BALLOON), 0f, .7f, make = Kit.sock) } }
        if (gates.isNotEmpty()) fix("portals", gates.map { it.m }, rough = .8f) { val gate = Mesh().apply(Kit.portal); for (m in gates) (m.m + m.dir * m.d).let { stamp(gate, it.x, 0f, it.y, 1f, (m.dir * -1f).yaw()) } }
        for (x in s.state.stations) station(s, x, n)
        for (t in s.state.fleet) if (t.line == BLIMP) airship(s, t, n) else if (t.line == BALLOON) aerostat(s, t, n) else if (flies(t.line)) plane(s, t, n) else if (t.line == SEA) ferry(s, t, n) else train(s, t, n)
        walkers(s)
    }
    /** Pylones du cable, tous les 95 environ : sur la terre si possible, jamais sur la route d'un bateau. */
    private fun pylons(t: Track): List<Float> { val m = (t.length / 95f).toInt(); val out = ArrayList<Float>()
        for (j in 1..m) { val c = t.length * j / (m + 1f); val free = (0..14).map { c + (it + 1) / 2 * (if (it % 2 == 0) 6f else -6f) }.filter { q -> q > 24f && q < t.length - 24f && q - (out.lastOrNull() ?: 0f) > 30f && lanes.none { it.passes(t.at(q), 9f) } }
            (free.firstOrNull { !land!!.water(t.at(it), 8f) } ?: free.firstOrNull())?.let { out += it } }
        return out }
    /** laid : la voie posee, dont la hauteur est accordee aux autres ; pendant qu'un trace glisse, pts s'en ecarte un instant. */
    private fun way(l: Line, laid: Track?, pts: List<V2>, w: Float, h: Float): Mesh.() -> Unit = {
        val id = l.id; val t = Track(pts); val base = laid?.let { span(it) }; val v = Span(t, land!!); val same = base != null && abs(base.way.length - t.length) < .5f && base.way.at(t.length / 2).dist(t.at(t.length / 2)) < .5f
        fun y(s: Float) = h + if (same) base!!.y(s) else base?.near(t.at(s))?.takeIf { it.second < 12f }?.first ?: v.y(s)
        if (id == KITE) {
            // Un fil, quelques fanions.
            val m = max(2, (t.length / 12f).toInt()); fun at(i: Int) = (t.length * i / m).let { s -> t.at(s) to y(s) - 7f }
            for (i in 1..m) { val (p, a) = at(i - 1); val (q, b) = at(i); beam(p.x, a, p.y, q.x, b, q.y, 1.1f, Kit.INK)
                if (i % 3 == 0) { val e = q - p; val u = p + e * .1f; val v = p + e * .7f; val c = p + e * .4f; face(Kit.tone(1f), u.x, a, u.y, v.x, a, v.y, c.x, a - 8f, c.y); face(Kit.tone(1f), v.x, a, v.y, u.x, a, u.y, c.x, a - 8f, c.y) } }
        } else if (id == MONO) {
            // Poutre pleine sur ses piliers en T.
            ribbon(pts, w * .62f, 7f, Kit.tone(1f), Kit.tone(.8f)) { y(it) }; ribbon(pts, w * .2f, .4f, Kit.PAPER, ends = false) { y(it) + .3f }
            val e = here?.relief
            for (q in pylons(t)) { val a = t.at(q); val c = t.dir(q).perp() * 7f; val top = y(q) - 7f; val foot = if (land!!.water(a, 6f)) -27f else (e?.hill(a) ?: 0f) - 2f
                beam(a.x, foot, a.y, a.x, top, a.y, 5f, Kit.STONE); beam(a.x - c.x, top, a.y - c.y, a.x + c.x, top, a.y + c.y, 3.4f, Kit.STONE)
                if (foot < -20f) lathe(a.x, a.y, listOf(6f to -27f, 6f to .2f, 0f to .2f), 14) { Kit.STONE } }
        } else if (hangs(id)) {
            val py = Mesh().apply(Kit.pylon); val at = pylons(t); val all = listOf(0f) + at + t.length; val e = here?.relief; fun up(s: Float) = y(s) - h
            for (j in 1 until all.size) { val a = all[j - 1]; val b = all[j]; val m = max(2, ((b - a) / 14f).toInt())
                fun rope(i: Int): Pair<V2, Float> { val s = lerp(a, b, i / m.toFloat()); return t.at(s) to 40f + up(s) - 2f * sin(PI.toFloat() * i / m) }
                for (i in 1..m) { val (p, u) = rope(i - 1); val (q, z) = rope(i); beam(p.x, u, p.y, q.x, z, q.y, 1.3f, Kit.INK) } }
            for (q in at) { val a = t.at(q); val z = up(q); val foot = e?.hill(a) ?: 0f; stamp(py, a.x, z, a.y, 1.18f, t.dir(q).yaw()); if (z > foot + 1f) beam(a.x, foot - 3f, a.y, a.x, z + 1f, a.y, 4.2f, Kit.STEEL)
                if (land!!.water(a, 6f)) lathe(a.x, a.y, listOf(6f to -27f, 6f to .2f, 0f to .2f), 14) { Kit.STONE } }
        } else if (hauls(id)) {
            val fine = if (id == TUK) .78f else 1f; ribbon(pts, w * 2f * fine, 9f, Kit.tone(1f), Kit.tone(.8f)) { y(it) - 1f }; ribbon(pts, w * 1.55f * fine, 1f, Kit.own(0x6E7076)) { y(it) - .5f }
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
        // La forme reste droite pour l'oeil, comme sur le plan et comme ses voyageurs.
        // Memes elans qu'en plan : le socle jaillit, la station visee gonfle.
        val h = if (g.hover == x.id) max(g.crowned(x), g.glow[x.id] ?: 0f) else g.crowned(x); val w = (1f + .16f * h) * (1f + .16f * (g.glow[x.id] ?: 0f)); val i = x.kind.ordinal; val y = 0f; val turn = g.cam.angle
        if (h > .02f) stage.put(Kit.plinthKey[i], x.x, x.y, 0f, turn, k * w * (.86f + .28f * h), g.ink, ky = k * .7f, make = Kit.plinth(x.kind))
        stage.put(Kit.plinthKey[i], x.x, x.y, y, turn, k * w, g.mix(0xFFFAF6EC.toInt(), g.ground, n), make = Kit.plinth(x.kind))
        // Trop de monde : la piece vire au rouge et bat.
        val over = x.overload.coerceIn(0f, 1f)
        val hue = g.mix(g.lantern, 0xFFD23A28.toInt(), if (over > 0f) .3f + .7f * over else 0f)
        if (n > .5f) stage.put(Kit.lanternKey[i], x.x, x.y, y, turn, k * w, hue, glow = 1.5f * smooth((n - .5f) * 2f) * (.94f + .06f * sin(g.clock * 1.3f + x.id * 1.9f)), rough = .34f, ky = k, make = Kit.lantern(x.kind))
        else stage.put(Kit.stationKey[i], x.x, x.y, y, turn, k * w, hue, rough = .34f, ky = k, make = Kit.station(x.kind))
        if (x.air) {
            // La piste se deroule, et glisse a sa nouvelle place avec son aerogare.
            val f = g.field(s, x); val at = f.hall; val k = g.landed(x).coerceIn(.04f, 1f)
            fix("runway${x.id}", listOf(x.pos, x.strip, (k * 24).toInt(), f.mid, f.axis), glow = n * 2f, make = Kit.runway(f.mid, f.axis * k, x.strip >= 8))
            stage.put("terminal", at.x, at.y, 0f, f.axis.yaw(), g.landed(x).coerceAtLeast(.02f), glow = .1f + n * 1.4f, make = Kit.terminal)
        }
        if (x.port) s.quay(x)?.let { q -> val b = s.shore(x)!!; val d = (q - x.pos).unit(); val far = b.dist(x.pos) > g.PATH; val r = if (far) b - d * 14f else x.pos + d * 20f; val l = q.dist(r)
            val z = g.docked(x).coerceAtLeast(.08f); val k = z.coerceAtMost(1f); val step = listOf(x.pos, (k * 24).toInt())
            // Loin de l'eau, un chemin de terre mene au port et a sa cabane, sur la berge.
            if (far) {
                val a = x.pos + d * 18f; val m = max(1, ceil(a.dist(r) / 12f).toInt())
                fix("lane${x.id}", step, rough = .96f, cast = false) { ribbon((0..m).map { a + (r - a) * (k * it / m) }, 9f, 1.4f, Kit.own(0xD6C4A0), ends = false) { 1.2f }
                    for (i in 1 until m) if (i % 3 == 0 && i <= m * k) for (e in intArrayOf(-1, 1)) (a + (r - a) * (i / m.toFloat()) + d.perp() * (e * 6.4f)).let { ball(it.x, .8f, it.y, 1.5f, Kit.own(0xB9AE98), .8f, 7) } }
                val h = r + d.perp() * 17f; stage.put("harbor", h.x, h.y, 0f, d.yaw(), z, 0xFF4F86A6.toInt(), glow = n * .5f, make = Kit.hut)
            }
            // Embarcadere : un plancher de bois sur ses pieux, jusqu'a l'eau.
            fix("quay${x.id}", step, rough = .8f) { ribbon(listOf(r, r + (q + d * 5f - r) * k), 13f, 2.2f, Kit.WOOD, ends = false) { 1.9f }; var m = 6f; while (m < (l + 5f) * k) { val o = r + d * m; beam(o.x - d.y * 6.3f, 2f, o.y + d.x * 6.3f, o.x + d.y * 6.3f, 2f, o.y - d.x * 6.3f, .7f, Kit.own(0x6E5439)); m += 6f }
                for (o in listOf(q + d * 4f, r + d * ((l + 4f) / 2)).filter { it.dist(r) <= (l + 5f) * k }) for (e in intArrayOf(-1, 1)) (o + d.perp() * (e * 7f)).let { lathe(it.x, it.y, listOf(1.5f to -16f, 1.5f to 6f, 0f to 7.4f), 8) { Kit.own(0x6E5439) } } } }
        val ample = s.ample(x); val size = x.waiting.size; val landing = g.walks.count { it.way == 0 && it.station == x.id }; val pop = g.spawns[x.id]?.let { (g.clock - it) / .3f } ?: 1f
        for (j in 0 until min(size - landing, 24)) {
            var p = slot(x, j, size)
            for (d in g.slides) if (d.station == x.id && g.clock - d.t0 < .22f) p += (slot(x, if (j >= d.slot) j + 1 else j, size + 1) - slot(x, j, size)) * (1f - smooth((g.clock - d.t0) / .22f))
            if (pop < 1f && j < size - 1) p += (slot(x, j, size - 1) - slot(x, j, size)) * (1f - smooth(pop.coerceAtLeast(0f)))
            val z = if (j == size - 1 && pop < 1f) (if (pop < 0f) 0f else g.spring(pop)) else 1f
            token(x.waiting[j], p, .2f + 9f * (1f - z.coerceIn(0f, 1f)), 7.6f * z, if (j >= ample) GameView.ALERT else g.ink)
        }
    }
    /** Place dans la file, sur la carte : meme rangement que le plan. */
    private fun slot(x: Station, i: Int, n: Int) = x.pos + g.queues.world(g.queues.at(x, i, n, if (x.hub) 44f else 34f))
    private fun token(k: Place, p: V2, h: Float, r: Float, tint: Int = g.ink, tall: Float = min(r, 7f) * .8f) {
        if (r > 0f) stage.put(Kit.tokenKey[k.ordinal], p.x, p.y, h, g.cam.angle, r, tint, rough = .36f, ky = tall, make = Kit.token[k.ordinal])
    }

    /** Hauteur de chaque vehicule, pour la camera qui le suit. */
    val loft = HashMap<Int, Float>()
    private fun born(id: Int) = g.cars[id]?.let { g.spring((g.clock - it) / .4f) } ?: 1f
    private fun train(s: Sim, t: Tram, n: Float) {
        // La rame soulevee laisse son ombre pale sur la voie.
        val hang = hangs(t.line); val ghost = g.dragTram == t.id && g.moved; if (ghost && hang) return; val haul = hauls(t.line); val air = if (hang) 34f else if (haul) 2.2f else 3.3f
        val line = s.line(t.line); val high = FloatArray(t.cars)
        for (k in 0 until t.cars) {
            val (p, d) = g.carAt(s, t, k); val e = t.engine(k); high[k] = rise(line, p)
            val hop = g.bounce(g.clock - (g.hops[t.id] ?: -9f) - k * .07f); val z = born(t.id * 8 + k)
            val (key, make) = when { hang -> "cabin" to Kit.cabin; t.line == TUK -> "tuk" to Kit.tuk; haul -> "taxi" to Kit.taxi; t.line == KITE -> "kite" to Kit.kite; t.line == MONO -> if (e) "mono" to Kit.mono else "monocoach" to Kit.monocoach; t.line == BULLET -> if (e) "bullet" to Kit.bullet else "coach" to Kit.coach; e -> "loco" to Kit.loco; else -> "wagon" to Kit.wagon }
            val back = k > 0 && e; val tip = slope(p, d) + if (high[k] > 0f) atan((rise(line, p + d * 7f) - rise(line, p - d * 7f)) / 14f) else 0f
            stage.put(key, p.x, p.y, air + high[k] + 9f * max(0f, hop), d.yaw() + (if (back) PI.toFloat() else 0f), z * (1f + .12f * hop), if (ghost) g.mix(g.tint(t.line), g.ground, .72f) else g.tint(t.line), .12f + n * 1.6f, .32f, pitch = if (hang) 0f else if (back) -tip else tip, make = make)
            if (k == 0 && (lofty(t.line) || !s.land.hill(p))) loft[t.id] = air + high[k]
        }
        if (ghost) return
        val top = air + if (hang) 1.6f else if (t.line == TUK) 15.6f else if (haul) 11.6f else if (t.line == KITE) 5.6f else 14.7f
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) {
            val dark = t.engine(j / Tram.SEATS) && !haul && !hang && t.line < BULLET
            token(r, g.seat(s, t, j), top + high[(j / Tram.SEATS).coerceAtMost(t.cars - 1)], 4.5f, if (dark) Kit.PAPER else Kit.INK)
        }
        // Un point par place libre : on voit d'un coup d'oeil ce que la rame peut encore prendre.
        for (j in t.riders.size until t.capacity) free(g.seat(s, t, j), top + high[(j / Tram.SEATS).coerceAtMost(t.cars - 1)], t.engine(j / Tram.SEATS) && !haul && !hang && t.line < BULLET)
    }
    private fun free(p: V2, h: Float, dark: Boolean = false) = stage.put(if (dark) "free1" else "free0", p.x, p.y, h + .4f, 0f, 1f, if (dark) Kit.PAPER else Kit.INK, cast = false, make = FREE)
    private fun aerostat(s: Sim, t: Tram, n: Float) {
        val (p, _) = g.carAt(s, t, 0); val h = rise(s.line(BALLOON), p) + 1.5f + (if (t.stopped) 0f else 1.2f * sin(g.clock * .9f + t.id)); loft[t.id] = h + 40f
        stage.put("aerostat", p.x, p.y, h, g.clock * .06f + t.id, 1.1f * born(t.id * 8), g.tint(BALLOON), .15f + n * (2.2f + .3f * sin(g.clock * 3f + t.id)), .7f, make = Kit.aerostat)
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) token(r, g.seat(s, t, j), h + 81.6f, 4.3f, Kit.INK)
        for (j in t.riders.size until t.capacity) free(g.seat(s, t, j), h + 81.6f)
    }
    private fun airship(s: Sim, t: Tram, n: Float) {
        val (p, _) = g.carAt(s, t, 0); val a = yaw(g.turns[t.id] ?: 0f); val h = rise(s.line(BLIMP), p).let { if (it == 0f) 42f else it } + 1.4f * sin(g.clock * 1.1f + t.id); loft[t.id] = h
        stage.put("blimp", p.x, p.y, h, a, born(t.id * 8), g.tint(BLIMP), .12f + n * 1.5f, .45f, pitch = .025f * sin(g.clock * .8f + t.id), make = Kit.blimp)
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) token(r, g.seat(s, t, j), h + 17.8f, 4.3f, Kit.INK)
        for (j in t.riders.size until t.capacity) free(g.seat(s, t, j), h + 17.8f)
    }
    private fun ferry(s: Sim, t: Tram, n: Float) {
        if (g.dragTram == t.id && g.moved) return
        val (p, _) = g.carAt(s, t, 0); val a = yaw(g.turns[t.id] ?: 0f); val h = -5f + .7f * sin(g.clock * 1.7f + t.id)
        stage.put("ferry", p.x, p.y, h, a, born(t.id * 8), g.mix(LINE_COLORS[SEA], Kit.INK, .2f), .1f + n * 1.6f, .4f, pitch = .012f * sin(g.clock * 1.3f), make = Kit.ferry); loft[t.id] = 0f
        if (!t.stopped) wake(p, V2(1f, 0f).rot(a), 28f, 8f, t.v / Mode.FERRY.speed, n)
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) token(r, p + g.boatSeat(j).rot(a), h + 6f, 3.8f, Kit.INK)
    }
    private fun plane(s: Sim, t: Tram, n: Float) {
        if ((g.drag as? GameView.Drag.Plane)?.id == t.id && g.moved) return
        val (p, _) = g.plane(s, t); val a = yaw(g.turns[t.id] ?: 0f)
        // Il s'arrache de la piste, vire sur l'aile, puis descend et se pose le nez releve.
        val high = g.height(t); val way = t.path; val up = if (way == null || t.stopped || t.aloft) 0f else sin(PI.toFloat() * ((t.s - 14f) / 200f).coerceIn(0f, 1f))
        val down = if (way == null || t.stopped) 1f else ((way.length - t.s - 10f) / 200f).coerceIn(0f, 1f)
        val nose = .3f * up - .17f * sin(PI.toFloat() * down) + if (t.stopped) 0f else .15f * (1f - down)
        loft[t.id] = 1.4f + 120f * high
        stage.put("plane", p.x, p.y, 1.4f + 120f * high, a, 1.2f * born(t.id * 8), g.tint(t.line), .2f + n * 1.4f, .35f, pitch = nose, roll = g.bank(t), make = Kit.plane)
        // Ses voyageurs, sur le dos du fuselage.
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) token(r, p + V2(8f - (j / 2) * 10f, if (j % 2 == 0) -3.4f else 3.4f).rot(a), 15f + 120f * high, 4.2f, Kit.INK)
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
            token(w.kind, q + (a - q) * k, lerp(if (w.way < 0) 15f else .4f, 17f + (if (t != null && lofty(t.line)) rise(s.line(t.line), a) + (if (hangs(t.line)) 18f else if (t.line == BALLOON) 66f else 0f) else 0f), k) + 26f * sin(PI.toFloat() * k), lerp(7.4f, 4.6f, k))
        }
    }

    // ================================================================ routes
    /** Hauteur d'une autoroute : elle monte, court, redescend ; chaque etage passe au-dessus des autres. */
    private fun rise(m: Float, l: Float, tier: Int = 0) = (min(34f, 16f + g.slant(l) * .2f) + 17f * tier) * g.high(m, l)
    /** Le meme dessin que sur le plan. */
    private fun streets(s: Sim): Streets { val v = s.net.version; val h = s.state.houses.size + 1000 * s.state.shops.size
        plan?.let { if (planOf == v && planFor == h && planAt == made) return it }
        fun low(c: Int) = slopes(Cell.pos(c)) < .05f
        planOf = v; planFor = h; planAt = made
        return Streets(s.state.roads.map { val (a, b) = Cell.ends(it); Streets.Edge(a, b) } + s.state.highways.map { val (a, b) = Cell.ends(it); Streets.Edge(a, b, fast = true, ends = (if (low(a)) 1 else 0) + (if (low(b)) 2 else 0)) },
            s.net.homes, s.state.shops.associate { it.cell to it.way }, s.net::lead).also { plan = it } }
    private var fastOf = -1
    /** Ce qu'une autoroute doit au reste de la ville : ses piles et la hauteur de ses deux bouts. Elle n'est refaite que si cela change. */
    private class Footing(val pts: List<V2>, val tier: Int, val of: Int, val piles: List<Float>, val a: Float, val b: Float) { val key = listOf(piles, a, b) }
    private val footings = HashMap<Int, Footing>()
    private fun footing(s: Sim, k: Int, t: Track, tier: Int) = footings[k]?.takeIf { it.pts === t.pts && it.tier == tier && it.of == fastOf } ?: Footing(t.pts, tier, fastOf, piles(s, t, tier), slopes(t.pts.first()), slopes(t.pts.last())).also { footings[k] = it }
    /** Hauteurs d'un trace au-dessus du sol, point par point, quand il court sur une autoroute, un pont ou une voie aerienne ; rien s'il est au sol. */
    private val lofts = java.util.IdentityHashMap<List<V2>, FloatArray?>(); private var loftsAt = -9f
    fun loft(s: Sim, pts: List<V2>): FloatArray? {
        if (pts.size < 2 || land == null || here == null) return null
        if (g.clock - loftsAt !in 0f..1f || lofts.size > 300) { lofts.clear(); loftsAt = g.clock }
        if (lofts.containsKey(pts)) return lofts[pts]
        val p = pts.first(); val q = pts.last()
        val out = if (s.state.road) s.state.highways.firstOrNull { k -> val t = g.flown(s, k).pts; val u = t.first(); val v = t.last(); u.dist(p) < 1f && v.dist(q) < 1f || u.dist(q) < 1f && v.dist(p) < 1f }?.let { k ->
                val l = Track(pts).length; var m = 0f; val tier = s.net.tier(k); FloatArray(pts.size) { i -> if (i > 0) m += pts[i].dist(pts[i - 1]); deckAt(m, l, tier, 1f, p, q) } }
            else { val mid = pts[pts.size / 2]; s.state.network.firstOrNull { l -> laid(l.id) && l.tracks.any { t -> t.dist(mid) < 2f && t.dist(p) < 2f && t.dist(q) < 2f } }?.let { l ->
                val t = l.tracks.first { t -> t.dist(mid) < 2f && t.dist(p) < 2f && t.dist(q) < 2f }; val v = if (lofty(l.id)) sky(l, t) else span(t); FloatArray(pts.size) { v.near(pts[it]).first } } }?.takeIf { h -> h.any { it > .5f } }
        lofts[pts] = out; return out
    }
    private var plan: Streets? = null; private var planOf = -1; private var planFor = -1; private var planAt = -1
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
    /** Les memes bouches pour les voies ferrees, a chaque bout de leurs passages enfouis. */
    private fun bores(s: Sim): List<com.demalet.minitransport.stage.Relief.Mouth> {
        val e = here ?: return emptyList(); if (s.land.hills.isEmpty()) { gates = emptyList(); return gates }
        val ends = ArrayList<Pair<V2, V2>>()
        for (l in s.state.network) for ((i, runs) in l.dug.withIndex()) { val t = l.tracks.getOrNull(i) ?: continue; for ((a, b) in runs) { if (a > 2f) ends += t.at(a) to t.dir(a); if (b < t.length - 2f) ends += t.at(b) to t.dir(b) * -1f } }
        // Deux voies cote a cote partagent leur bouche.
        val one = ArrayList<Pair<V2, V2>>(); for (x in ends) if (one.none { it.first.dist(x.first) < 6f }) one += x
        val key = one.hashCode(); if (key != gatesOf || gatesFor != made) { gatesOf = key; gatesFor = made; gates = one.map { (m, u) -> e.relief.mouth(m, u) } }
        return gates
    }
    private fun buried(s: Sim, p: V2) = s.land.hill(p) && gates.none { m -> val v = p - m.m; v.x * m.dir.x + v.y * m.dir.y < m.d && abs(v.x * m.dir.y - v.y * m.dir.x) < 20f }
    /** Carrefour ou bout de rue pose a plat : ses rues partent toutes a la meme hauteur. */
    private fun level(net: Map<Int, List<Int>>, up: Slopes, o: V2): Boolean { val c = Cell.of(o); if (Cell.pos(c).dist(o) > 1f) return false; val y = up.y(o); return net[c].orEmpty().all { abs(up.y(o + (Cell.pos(it) - o).unit() * 14f) - y) < .25f } }
    /** Rues du moment, coupees aux ponts leves. */
    private var coatKey: Pair<Any, Any>? = null; private var coatAt = -9f; private var nodes = emptySet<Int>()
    private var parts = emptyList<List<V2>>() to emptyList<List<V2>>(); private var partFor: Any? = null; private var partAt = -1
    /** Le reseau tel que le voit le fil des maillages, et les troncons que montrait chaque version. */
    private var web = emptyMap<Int, List<Int>>(); private val past = ArrayDeque<Pair<Any, Set<Int>>>()
    private fun town(s: Sim, n: Float) {
        val q = s.state; val v = s.net.version
        val asphalt = g.mix(0xFF8B8C90.toInt(), 0xFF7E818C.toInt(), n); val edge = g.mix(0xFFE9E2D3.toInt(), 0xFF7C7D86.toInt(), n)
        if (hillOf != v || hillFor != made) { hillOf = v; hillFor = made; hills = Slopes(s.net, s.land) { p -> here?.relief?.hill(p) ?: 0f } }
        val up = hills!!; val gaps = customs.open(s)
        fun gone(p: V2) = gaps.any { o -> val e = p - o.mid; abs(e.x * o.way.x + e.y * o.way.y) < o.half && abs(e.x * o.way.y - e.y * o.way.x) < 22f }
        /** Une rue s'interrompt la ou son pont est leve. */
        fun parted(w: List<V2>): List<List<V2>> {
            if (gaps.isEmpty()) return listOf(w); val p = Track(w).samples(2f); if (p.none(::gone)) return listOf(w)
            val out = ArrayList<List<V2>>(); var run = ArrayList<V2>(); for (x in p) if (gone(x)) { if (run.size > 1) out += run; run = ArrayList() } else run += x; if (run.size > 1) out += run; return out
        }
        // Une rue effacee porte encore les voitures qui l'avaient prise.
        val worn = q.cars.filter { !it.stopped && it.i + 1 < it.way.size && Cell.next(it.way[it.i], it.way[it.i + 1]) && !s.net.has(it.way[it.i], it.way[it.i + 1]) }.map { Cell.key(it.way[it.i], it.way[it.i + 1]) }.distinct()
        if (worn.isNotEmpty()) fix("worn", worn, g.mix(g.ground, asphalt, .4f), .9f, cast = false) { for (k in worn) Cell.ends(k).let { (a, b) -> ribbon(listOf(Cell.pos(a), Cell.pos(b)), 23f, 1f, Kit.tone(1f)) { 1.5f } } }
        val plan = streets(s); val key = listOf(v, planFor, gaps.map { it.mid })
        if (key != partFor || planAt != partAt) { partFor = key; partAt = planAt; parts = plan.lines.flatMap(::parted) to plan.drives.flatMap(::parted); web = s.net.nodes.associateWith { s.net.around(it).toList() }; nodes = web.filter { it.value.size != 2 }.keys; past += (key to made) to q.roads.toSet(); while (past.size > 40) past.removeFirst() }
        val (lines, drives) = parts; val web = web
        fun lay(m: Mesh, w: List<V2>, wide: Float, thick: Float, col: Int, side: Int, y: Float) {
            if (up.level || w.none { up.y(it) > 0f }) { m.ribbon(w, wide, thick, col, side) { y }; return }
            m.sheet(Track(w).samples(4f), wide, thick, col, side) { y + up.y(it) }
            // Un bout rond : d'un bloc a plat, drape en pente.
            for (o in listOf(w.first(), w.last())) if (level(web, up, o)) m.disc(o, wide / 2, y + up.y(o), thick, col, side) else m.drape(o, wide / 2, col) { y + up.y(it) }
        }
        // Conges : a plat ils se posent d'un bloc, en pente ils epousent les deux rues.
        fun gores(m: Mesh, e: Float, y: Float, thick: Float) { for (q in plan.gores) { val z = q.at(e).take(3).map { up.y(it) }; q.shape(e, 8)?.let { if (z.max() < .05f) m.extrude(it, y - thick, y, 0f, Kit.tone(1f)) else m.fan(it, thick, Kit.tone(1f)) { y + up.y(it) } } }
            for (q in plan.flares) { val o = q.shape(e); if (o.maxOf { up.y(it) } < .05f) m.extrude(o, y - thick, y, 0f, Kit.tone(1f)) else m.fan(o, thick, Kit.tone(1f)) { y + up.y(it) } } }
        pave("kerb", key, edge) { for (w in lines) lay(this, w, 28f, 5f, Kit.tone(1f), Kit.tone(.86f), 1.5f); for (w in drives) lay(this, w, 20f, 5f, Kit.tone(1f), Kit.tone(.86f), 1.48f); gores(this, 2.5f, 1.49f, 3f) }
        pave("road", key, asphalt, .9f) { for (w in lines) lay(this, w, 23f, 1f, Kit.tone(1f), Kit.tone(1f), 1.9f); for (w in drives) lay(this, w, 15f, 1f, Kit.tone(1f), Kit.tone(1f), 1.89f); gores(this, 0f, 1.88f, .8f) }
        customs.coat(s, n)?.let { o -> val grain = here!!.relief::noise; val all = q.roads.toList(); names += "coat"
            // La neige s'use a chaque voiture : la couche suit quatre fois par seconde, et une version a peine depassee se montre.
            val want = listOf(key, o.dense, (n * 12).toInt()) to made; if (coatKey?.second != made || g.clock - coatAt !in 0f..0.25f) { coatKey = want; coatAt = g.clock }
            stage.later("coat", coatKey!!, -1, o.rough, cast = false, leafy = Float.NaN, live = true, make = customs.film(o, all, lines, drives, asphalt, { p -> up.y(p) }, grain)) }
        pave("chalk", key, g.mix(0xFFFDFBF6.toInt(), 0xFFB9BBC2.toInt(), n), .8f, cast = false) { for (w in plan.dashes) if (!gone(w.first()) && !gone(w.last())) ribbon(w, 1.5f, .3f, Kit.tone(1f), ends = false) { m -> 2.1f + if (up.level) 0f else up.y(w.first() + (w.last() - w.first()) * (m / w.first().dist(w.last())).coerceIn(0f, 1f)) } }
        // Le carreau qui vient d'etre pose se montre aussitot, en attendant que la rue entiere le reprenne.
        val seen = stage.shown("road"); if (seen != key to made) past.lastOrNull { it.first == seen }?.second?.let { o -> val new = q.roads.filter { it !in o }
            if (new.isNotEmpty()) fix("fresh", new to v, asphalt, .9f, cast = false) { for (k in new) { val (i, j) = Cell.ends(k); val w = listOf(Cell.pos(i), Cell.pos(j)); if (up.level) ribbon(w, 23f, 1f, Kit.tone(1f)) { 1.94f } else sheet(Track(w).samples(9f), 23f, 1f, Kit.tone(1f)) { 1.94f + up.y(it) } } } }
        val lots = q.shops.map { it.pos to it.way }
        val fast = if (stage.shown("piers") == key to made) emptyList() else q.highways.flatMap { k -> val t = s.net.fly(Cell.ends(k).first, Cell.ends(k).second); listOf((0..5).map { t.at(it * 8f) }, (0..5).map { t.at(t.length - it * 8f) }) }
        val broad = lines.size
        pave("piers", key, rough = .8f) {
            if (up.pieces.isEmpty()) return@pave
            val ways = lines + drives; val lines = ways.map { Track(it) }
            fun top(p: V2) = up.deck(p).let { it - .6f + 1.5f * min(1f, it / .4f) }
            fun foot(p: V2, y: Float) = min(up.foot(p, y), y - 1f)
            // Garde-corps, ouverts la ou une autre rue debouche ou donne sur un parking ; un bout libre s'abaisse. shut : 0 pose, 1 ouvert, 2 repris par un autre.
            fun rail(w: List<V2>, shut: (V2) -> Int) {
                val run = ArrayList<V2>(); val high = ArrayList<Float>(); var bare = false
                fun end(free: Boolean) { if (run.size > 1 && Track(run).length > 6f) { val at = Track(run.toList()); val hs = high.toFloatArray(); val l = at.length; val e = l / (hs.size - 1); val from = bare
                    ribbon(at.samples(3f), 1.8f, 4.4f, Kit.PAPER, ends = false) { m -> val f = (m / e).coerceIn(0f, hs.size - 1f); val i = min(f.toInt(), hs.size - 2); val z = lerp(hs[i], hs[i + 1], f - i)
                        z + .9f + 4.1f * min(1f, z / 4f) * min(if (from) smooth(.1f + m / 11f) else 1f, if (free) smooth(.1f + (l - m) / 11f) else 1f) } }; run.clear(); high.clear() }
                for (x in w) { val z = up.deck(x)
                    val no = if (z <= .4f || fast.any { o -> o.any { it.dist(x) < 15f } } || lots.any { (c, d) -> val v = x - c; v.x * d.x + v.y * d.y in -17f..34f && abs(v.x * d.y - v.y * d.x) < 27f }) 1 else shut(x)
                    if (no == 0) { run += x; high += z } else { end(no == 1); bare = no == 1 } }
                end(false)
            }
            val round = plan.gores.filter { o -> o.at(0f).take(3).any { up.deck(it) > .05f } }
            val wide = ways.indices.map { if (it < broad) Streets.WIDE else Streets.DRIVE }
            /** Une autre rue passe la, ou la longe de trop pres pour deux garde-corps. */
            fun beside(o: Int, x: V2): Boolean { if (ways[o].none { it.dist(x) < 60f }) return false; val d = lines[o].dist(x); return d < wide[o] + 4.4f || d < wide[o] + 9.5f && x.dist(ways[o].first()) > d + .15f && x.dist(ways[o].last()) > d + .15f }
            for ((k, t) in lines.withIndex()) {
                val p = t.samples(4f).toMutableList(); if (p.size < 2) continue
                // Les morceaux se chevauchent d'un rien : aucun jour a leur jonction.
                p[0] = p[0] + (p[0] - p[1]).unit(); p[p.lastIndex] = p.last() + (p.last() - p[p.size - 2]).unit(); if (p.all { up.deck(it) <= .05f }) continue
                sheet(p, 2 * wide[k] + 11f, 4f, Kit.STONE, Kit.own(0xB7AFA2), ::foot, ::top)
                for (e in intArrayOf(-1, 1)) rail(p.indices.map { i -> p[i] + (p[min(i + 1, p.size - 1)] - p[max(0, i - 1)]).unit().perp() * (e * (wide[k] + 4.9f)) }) { x ->
                    if (round.any { o -> o.r > 5.4f && x.dist(o.k) < 90f && o.at(4.9f).let { (_, a, b, _) -> listOf(a to o.d1, b to o.d2).any { (z, d) -> val v = x - z; abs(v.x * d.y - v.y * d.x) < 2f && v.x * d.x + v.y * d.y in -40f..0f } } }) 2 else if (lines.indices.any { o -> o != k && beside(o, x) }) 1 else 0 }
            }
            // Un conge a son propre talus, et son garde-corps suit l'arc.
            for (o in round) { o.shape(5.5f, 8)?.let { fan(it, 4f, Kit.STONE, Kit.own(0xB7AFA2), ::foot, ::top) }
                if (o.r > 5.4f) o.shape(4.9f, 8)?.drop(1)?.let { a -> rail(listOf(a.first() + o.d1 * 3f) + a + (a.last() + o.d2 * 3f)) { 0 } } }
            for (c in nodes) { val o = Cell.pos(c); val y = up.deck(o); if (y > .05f) { if (level(web, up, o)) lathe(o.x, o.y, listOf(17f to min(-9f, up.foot(o, y)), 17f to y + .9f, 0f to y + .9f), 18) { Kit.STONE }
                // En pente, le massif epouse les rues : aucun vide dans le coin exterieur du carrefour.
                else drape(o, 17f, Kit.STONE, 24, Kit.own(0xB7AFA2), ::foot, ::top) } }
        }
        paved = made
        val gates = mouths(s)
        if (gates.isNotEmpty()) fix("portals", listOf(v, gates.size), rough = .8f) { val gate = Mesh().apply(Kit.portal); for (m in gates) (m.m + m.dir * m.d).let { stamp(gate, it.x, 0f, it.y, 1f, (m.dir * -1f).yaw()) } }
        // Une rue tracee au loin ne refait pas les autoroutes a chaque carreau : leurs piles se reposent quand le doigt se leve. Leur courbe, elle, suit toujours.
        if (!(g.drag is GameView.Drag.Road || g.drag is GameView.Drag.Dig)) fastOf = v
        footings.keys.retainAll(q.highways.toSet())
        for (k in q.highways) {
            if ((g.drag as? GameView.Drag.Way)?.old == k && g.moved) continue
            val z = g.ease(0f, .45f, g.clock - (g.wayAt[k] ?: -9f)); val t = g.flown(s, k); val tier = s.net.tier(k); val foot = footing(s, k, t, tier)
            if (z > 0f) fix("way$k", listOf((z * 24).toInt(), t.pts, tier, foot.key), LINE_COLORS[2], .6f, make = highway(t, z, tier, foot.piles))
            // La rue prend peu a peu la couleur de l'autoroute.
            if (z > 0f) for (e in 0..1) { val a = t.pts.first(); val b = t.pts.last(); val o = if (e == 0) a else b; val hung = slopes(o) >= .05f
                fix("melt$k-$e", listOf((z * 24).toInt(), t.pts, tier, foot.a, foot.b, (n * 20).toInt()), rough = .8f) {
                    val l = t.length; val m0 = if (hung) 9f else GameView.SEAM - .5f; val m1 = (if (hung) 3f else GameView.SEAM) + MELT + 2.4f; val gold = LINE_COLORS[2]; val brim = g.mix(gold, 0xFF000000.toInt(), .2f)
                    fun strip(from: Float, w: Float, drop: Float, c0: Int, c1: Int) = ribbon((0..14).map { i -> lerp(from, m1, i / 14f).let { t.at(if (e == 0) it else l - it) } }, w, 4f, c1, ends = false,
                        hue = { Kit.own(g.mix(c0, c1, smooth((from + it - m0 - if (hung) 5f else 0f) / (m1 - m0 - 3f - if (hung) 5f else 0f)))) }) { deckAt(if (e == 0) from + it else l - from - it, l, tier, z, a, b) - drop }
                    strip(if (hung) 14f else m0, 29f, .03f, edge, brim); strip(m0 - if (hung) 0f else 2f, 24f, -.47f, asphalt, gold) }
                // Sur une rue en pente, la chaussee s'arrondit sous le depart.
                if (hung) fix("knot$k-$e", v, asphalt, .9f, cast = false) { drape(o, 11.6f, Kit.tone(1f)) { 1.93f + slopes(it) } } }
        }
        for (e in g.lost) { val z = e.left(g.clock); if (z > .02f) fix("lost${e.key}", listOf((z * 40).toInt(), e.t.pts, e.tier, v), LINE_COLORS[2], .6f, make = { highway(e.t, z, e.tier, piles(s, e.t, e.tier))(this) }) }
        for (c in q.rounds) Cell.pos(c).let { val z = g.spring((g.clock - (g.roundAt[c] ?: -9f)) / .4f); val h = slopes(it)
            stage.put("rim", it.x, it.y, h, 0f, z, edge, rough = .85f, make = Kit.rim); stage.put("ring", it.x, it.y, h, 0f, z, asphalt, rough = .9f, make = Kit.ring); stage.put("island", it.x, it.y, .4f + h, 0f, z, dusky(0x7FA06B, n), leafy = 1f, make = Kit.island) }
        for (c in q.lights) {
            val p = Cell.pos(c); val z = g.spring((g.clock - (g.roundAt[-c] ?: -9f)) / .4f)
            for (m in s.net.around(c)) {
                val d = s.net.lead(c, m); val o = p + d * 21f - d.perp() * (17f * s.net.hand); stage.put("signal", o.x, o.y, slopes(p), 0f, z, make = Kit.signal)
                stage.put("bulb", o.x, o.y, slopes(p), 0f, z, if (s.net.green(c, m)) 0xFF5FC48C.toInt() else 0xFFE2503E.toInt(), 1.8f, cast = false, make = Kit.bulb)
            }
        }
        for (h in q.houses) (h.id % 3).let { val a = yaw(Math.toRadians((g.facing[h.id] ?: 0f).toDouble()).toFloat()); val y = perch(h.pos); val z = pop(h.id, .5f) * .92f; stage.put("house$it", h.pos.x, h.pos.y, y, a, z, g.townColor(h.color), .08f + n * 1.7f, .6f, leafy = -1f, make = Kit.house(it)); if (h.color == CAB) stage.put("depot$it", h.pos.x, h.pos.y, y, a, z, glow = .3f + n * 1.6f, make = Folk.depot(it)) }
        // L'hiver, une maison sur quatre chauffe : un panache gris, jamais des boules blanches, qu'on prendrait pour des voyageurs.
        val cold = stage.year[0]
        if (cold > .3f) { val w = s.wind(); val grey = dusky(0xC2C8D4, n); for (h in q.houses) if (h.id / 3 % 4 == 0 && pop(h.id, .5f) > .99f) { val c = h.pos + V2(-4.3f, 5.7f).rot(yaw(Math.toRadians((g.facing[h.id] ?: 0f).toDouble()).toFloat())) * .92f; val top = perch(h.pos) + (h.id % 3 * 2f + 24f) * .92f
            for (i in 0..5) { val t = (g.clock * .16f + i / 6f + h.id * .37f).mod(1f); val p = c + w * (t * (1f + 2f * t) * 6f) + V2(sin(t * 7f + h.id) * t * 1.3f, 0f); val r = (1.15f + 1.5f * t) * min(1f, t * 9f) * min(1f, (1f - t) * 3f) * min(1f, cold * 1.4f); stage.put("puff", p.x, p.y, top - 1f + t * 15f, 0f, r, grey, rough = 1f, ky = r * .82f, cast = false, make = Kit.puff) } } }
        for (b in q.shops) shop(s, b, pop(b.id, .55f), asphalt, n)
        // Garees de part et d'autre de la porte.
        val side = HashMap<Int, Int>()
        for (k in q.cars) {
            if (!k.bike) { val i = side.merge(k.home, 1, Int::plus)!!; val b = if (i > 2) 0f else g.berth(s, k); if (b > .02f) s.house(k.home)?.let { o -> val a = yaw(Math.toRadians((g.facing[o.id] ?: 0f).toDouble()).toFloat()); val p = o.pos + V2(17f, if (i == 1) -12.6f else 12.6f).rot(a); stage.put("auto", p.x, p.y, perch(o.pos) + .9f, a, .62f * b * pop(o.id, .5f), g.townColor(o.color), .1f + n * .6f, .28f, make = Kit.auto) } }
            if (s.atHome(k)) continue
            val p = g.poses[k.id] ?: continue; val up = !k.stopped && k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1])
            val long = if (up) s.net.span(k.way[k.i], k.way[k.i + 1]) else 0f; val tier = if (up) s.net.tier(Cell.key(k.way[k.i], k.way[k.i + 1])) else 0
            fun over(m: Float) = rise(m, long, tier) + sill(Cell.pos(k.way[k.i]), Cell.pos(k.way[k.i + 1]), m, long)
            if (!up && !(k.i + 1 < k.way.size && Cell.key(k.way[k.i], k.way[k.i + 1]) in s.net.climbs) && buried(s, p)) continue
            val ramp = if (up) 0f else slopes(p); val cap = yaw(g.turns[k.id] ?: 0f).let { V2(cos(it), sin(it)) }
            val z = .98f * (if (k.stopped || k.i > 0 || k.loaded) 1f else min(1f, .35f + k.s / 22f)); val on = s.net.seen(k); val h = 1.9f + if (up) over(on) else ramp
            loft[k.id] = h
            val hue = s.house(k.home)?.color ?: continue; val tip = slope(p, cap) + if (up) atan((over(on + 5f) - over(on - 5f)) / 10f) else if (ramp > 0f) atan((slopes(p + cap * 7f) - slopes(p - cap * 7f)) / 14f) else 0f
            if (k.bike) { stage.put("bike", p.x, p.y, h, yaw(g.turns[k.id] ?: 0f), 1.1f, g.townColor(hue), .05f + n * .5f, .6f, pitch = tip, roll = if (k.stopped) .2f else .06f * sin(g.clock * 9f + k.id), make = Folk.bike); if (k.loaded && g.pinFlies.none { it.car == k.id }) (p - cap * 6f).let { stage.put("load", it.x, it.y, h + 6.4f, 0f, .56f, Kit.PAPER, rough = .25f, cast = false, make = LOAD) }; continue }
            stage.put("auto", p.x, p.y, h, yaw(g.turns[k.id] ?: 0f), z, g.townColor(hue), .15f + n * 2.2f, .28f, pitch = tip, make = Kit.auto)
            if (hue == CAB) stage.put("livery", p.x, p.y, h, yaw(g.turns[k.id] ?: 0f), z, glow = .6f + n * 1.8f, rough = .4f, pitch = tip, cast = false, make = Folk.livery)
            if (!k.stopped) yaw(g.turns[k.id] ?: 0f).let { lamp(p, it, h + .6f, V2(cos(it), sin(it)), n) }
            if (k.loaded && g.pinFlies.none { it.car == k.id }) stage.put("load", p.x, p.y, h + 9.6f * z, 0f, .74f, Kit.PAPER, rough = .25f, cast = false, make = LOAD)
        }
        customs.show(s, n); flying(s)
    }
    private fun flying(s: Sim) {
        for (f in g.pinFlies) {
            val b = s.shop(f.shop) ?: continue; val c = g.poses[f.car] ?: continue; val e = smooth((g.clock - f.t0) / (f.t1 - f.t0)); val p = pin(b, b.pins).let { it + (c - it) * e }
            stage.put("load", p.x, p.y, lerp(34f, 11f, e) + 34f * sin(PI.toFloat() * e), 0f, .9f, Kit.PAPER, rough = .25f, cast = false, make = LOAD)
        }
    }
    private fun pop(id: Int, d: Float): Float { var z = g.births[id]?.let { g.spring((g.clock - it) / d) } ?: 1f; for (e in g.hits) if (e.station == id) z *= 1f + e.amp * g.bounce(g.clock - e.t0); return max(0f, z) }
    private fun slopes(p: V2) = hills?.y(p) ?: 0f
    /** Une bretelle posee sur une rue en pente part de sa hauteur. */
    private fun sill(a: V2, b: V2, m: Float, l: Float) = slopes(a).let { if (it > 0f) it * (1f - smooth(m / g.slant(l))) else 0f } + slopes(b).let { if (it > 0f) it * (1f - smooth((l - m) / g.slant(l))) else 0f }
    /** Dessus d'une autoroute a la distance x de son depart. */
    private fun deckAt(x: Float, l: Float, tier: Int, z: Float, a: V2, b: V2) = 2.1f + rise(x, l, tier) * z + sill(a, b, x, l)
    private fun highway(t: Track, z: Float, tier: Int, piles: List<Float>): Mesh.() -> Unit = {
        val l = t.length; val a = t.pts.first(); val b = t.pts.last(); val from = if (slopes(a) < .05f) GameView.SEAM else 3f; val to = l - if (slopes(b) < .05f) GameView.SEAM else 3f
        fun y(x: Float) = deckAt(x, l, tier, z, a, b)
        fun part(u: Float, v: Float) = max(4, ((v - u) / 6f).toInt()).let { n -> (0..n).map { t.at(lerp(u, v, it / n.toFloat())) } }
        // Les bouts sont faits a part, de la couleur de la rue a celle de l'autoroute.
        val f0 = from + MELT - .6f; val f1 = to - MELT + .6f
        val p = part(f0, f1); ribbon(p, 29f, 4f, Kit.tone(.8f), ends = false) { y(f0 + it) }; ribbon(p, 24f, 1f, Kit.tone(1f), ends = false) { y(f0 + it) + .5f }
        val r0 = if (slopes(a) < .05f) from + 8f else 17f; val r1 = if (slopes(b) < .05f) to - 8f else l - 17f
        val rail = part(r0, r1); for (o in listOf(-14f, 14f)) ribbon(rail, 1.8f, 4f, Kit.PAPER, off = o, ends = false) { m -> y(r0 + m) + .6f + 2.6f * min(1f, min(m, r1 - r0 - m) / 26f) }
        var x = max(from + 9f, r0); while (x < min(to, r1 + 8f) - 11f) { val x0 = x; ribbon(listOf(t.at(x), t.at(x + 5f), t.at(x + 10f)), 1.6f, .5f, Kit.PAPER, ends = false) { y(x0 + it) + .9f }; x += 22f }
        for (at in piles) if (y(at) > 11f) t.at(at).let { c -> lathe(c.x, c.y, listOf(5f to -20f, 4f to y(at) - 3f, 9f to y(at) - 1.4f), 12) { Kit.STONE } }
    }
    /** Piles : jamais sur une rue, une maison ou un batiment. */
    private fun piles(s: Sim, t: Track, tier: Int): List<Float> { val l = t.length; val out = ArrayList<Float>()
        fun free(c: V2) = s.net.nodes.none { n -> val o = Cell.pos(n); o.dist(c) < 60f && s.net.around(n).any { m -> !s.net.fast(n, m) && distToSegment(c, o, Cell.pos(m)) < 21f } } && s.state.houses.none { it.pos.dist(c) < 24f } && s.state.shops.none { it.body.dist(c) < 44f || it.pos.dist(c) < 34f } && s.state.highways.none { k -> val (i, j) = Cell.ends(k); val o = g.flown(s, k); o.pts != t.pts && s.net.tier(k) < tier && s.net.fly(i, j).dist(c) < 24f }
        var x = 60f; while (x < l - 44f) { intArrayOf(0, 9, -9, 18, -18, 27, -27).map { x + it }.firstOrNull { it in 40f..l - 40f && free(t.at(it)) }?.let { out += it }; x += 66f }
        return out
    }
    private fun shop(s: Sim, b: Shop, z: Float, asphalt: Int, n: Float) {
        val w = b.way.perp()
        // Le parking pousse avec son batiment.
        val k = (g.births[b.id]?.let { g.spring((g.clock - it) / .55f) } ?: 1f).coerceIn(0f, 1f); if (k < .05f) return; val step = (k * 16).toInt()
        // Parking devant la facade, de la largeur du batiment ; la rue s'y raccorde en courbe.
        fun pad(e: Float): List<V2> { val a = b.pos - (b.way * (Streets.WIDE + e) + w * (Streets.LOT + e)) * k; val c = b.pos + (b.way * 31f + w * (Streets.LOT + e)) * k; return com.demalet.minitransport.stage.Mesh.round(min(a.x, c.x), max(a.x, c.x), min(a.y, c.y), max(a.y, c.y), (Streets.ROUND + e) * k) }
        fix("rim${b.id}", step, g.mix(0xFFE9E2D3.toInt(), 0xFF7C7D86.toInt(), n)) { extrude(pad(2.5f), -3f, 1.52f, 0f, Kit.tone(1f)) }
        fix("park${b.id}", step, asphalt, .9f) { extrude(pad(0f), 1f, 1.93f, 0f, Kit.tone(1f)) }
        if (k > .9f) fix("bays${b.id}", 0, g.mix(0xFFFDFBF6.toInt(), 0xFFB9BBC2.toInt(), n), .8f, cast = false) { for (i in -1..1) { val o = b.pos + w * (i * 12.4f); ribbon(listOf(o + b.way * 11f, o + b.way * 29f), 1.4f, .3f, Kit.tone(1f), ends = false) { 2.15f } } }
        works(s, b, z, n)
    }
    /** Le batiment et ses demandes. */
    private fun works(s: Sim, b: Shop, z: Float, n: Float) {
        // Le batiment rougit au battement quand il deborde ; entre deux, sa couleur reste lisible.
        val col = g.mix(g.townColor(b.color), 0xFFD23A28.toInt(), b.overload.coerceIn(0f, 1f) * .4f * g.beat())
        (b.id % 3).let { stage.put("shop$it", b.body.x, b.body.y, 0f, 0f, z, col, .1f + n * 1.6f, .55f, make = Kit.shop(it)) }
        for (i in 0 until min(16, b.pins)) {
            val u = if (i == b.pins - 1) g.spring((g.clock - (g.pinAt[b.id] ?: -9f)) / .35f) else 1f; val p = pin(b, i)
            stage.put("pin", p.x, p.y, 28.2f * z, 0f, u, if (i >= Sim.SHOP_ROOM) Kit.INK else Kit.PAPER, rough = .25f, cast = false, make = Kit.pin)
        }
    }
    private fun pin(b: Shop, i: Int): V2 { val a = (i % 4 - 1.5f) * 12.5f; val c = -14f + (i / 4) * 12.5f; return b.body + if (g.cam.upright) V2(c, -a) else V2(a, c) }

    companion object {
        /** Longueur du raccord entre une rue et son autoroute. */ private const val MELT = 33f
        const val X0 = -260f; const val X1 = 1860f; const val Z0 = -220f; const val Z1 = 1120f
        private const val CELL = 10f; private const val MW = 213; private const val MH = 135
        private const val LINE = 11f
        private val FREE: Mesh.() -> Unit = { disc(V2(0f, 0f), 1.5f, .3f, .3f, Kit.tone(1f), n = 10) }
        private val LOAD: Mesh.() -> Unit = { ball(0f, 4.4f, 0f, 4.6f, Kit.tone(1f), 1f, 14) }
        /** Especes teintees par le feuillage clair ou sombre du pays ; les autres ont leurs couleurs. */
        private val LEAF = setOf(TREE, DATE, POPLAR, BIRCH, FRUIT); private val DARK = setOf(PINE, CYPRESS, PARASOL_PINE, HEDGE)
        private val LAMP = 0xFFFFDC96.toInt()
    }
}
