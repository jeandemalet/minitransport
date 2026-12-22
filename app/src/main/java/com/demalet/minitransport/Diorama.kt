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
    private var plants = emptyList<Plant>()
    private var plantKey: Any? = null
    private class Plant(val p: V2, val kind: Int, val k: Float, val a: Float, val id: Int) { var y = 0f }

    /** Distance a la rive, negative dans l'eau ; sans interet au-dela de quarante. */
    private fun shore(t: Terrain, p: V2): Float {
        var d = 1e9f
        for (r in t.rivers) if (r.frame.near(p, r.width / 2 + 40f)) for (i in 1 until r.pts.size) d = min(d, distToSegment(p, r.pts[i - 1], r.pts[i]) - r.width / 2)
        for ((k, l) in t.lakes.withIndex()) {
            if (!t.frames[k].near(p, 40f)) continue
            var e = 1e9f
            for (i in l.indices) e = min(e, distToSegment(p, l[i], l[(i + 1) % l.size]))
            d = min(d, if (inside(p, l)) -e else e)
        }
        return d
    }
    private fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    /** Hauteur d'une colline. */
    private fun hill(t: Terrain, p: V2): Float {
        var h = 0f
        for ((k, l) in t.hills.withIndex()) if (t.brows[k].near(p, 0f) && inside(p, l)) {
            var e = 1e9f
            for (i in l.indices) e = min(e, distToSegment(p, l[i], l[(i + 1) % l.size]))
            h = max(h, 52f * smooth(e / 62f) * (1f + .1f * sin(p.x * .09f) * cos(p.y * .11f)))
        }
        return h
    }
    private fun ground(t: Terrain): Mesh.() -> Unit = {
        val nx = ((X1 - X0) / GRID).toInt(); val nz = ((Z1 - Z0) / GRID).toInt()
        val h = FloatArray((nx + 1) * (nz + 1)); val far = FloatArray(h.size)
        for (j in 0..nz) for (i in 0..nx) {
            val p = V2(X0 + i * GRID, Z0 + j * GRID); val d = shore(t, p)
            far[j * (nx + 1) + i] = d; h[j * (nx + 1) + i] = -26f * smooth((9f - d) / 22f) + hill(t, p)
        }
        fun at(i: Int, j: Int) = h[j.coerceIn(0, nz) * (nx + 1) + i.coerceIn(0, nx)]
        for (j in 0..nz) for (i in 0..nx) {
            val y = at(i, j); val d = far[j * (nx + 1) + i]
            val px = X0 + i * GRID; val pz = Z0 + j * GRID
            val v = .5f + .25f * (sin(px * .011f + 2f * sin(pz * .006f)) + sin(pz * .013f + 1.7f * sin(px * .007f))) + .1f * (sin(px * .7f + pz * 1.3f) * cos(pz * .9f - px * .4f))
            // Le vert des collines monte en fondu, en multiple du sol : il suit donc la nuit.
            val e = smooth(y / 16f); val b = if (d < 7f) .8f else .88f + .12f * v
            fun q(k: Float) = (255 * b * lerp(1f, k, e)).toInt().coerceIn(0, 255)
            val c = (q(.66f) shl 16) or (q(.8f) shl 8) or q(.6f)
            vertex(X0 + i * GRID, y, Z0 + j * GRID, at(i - 1, j) - at(i + 1, j), 2 * GRID, at(i, j - 1) - at(i, j + 1), c)
        }
        for (j in 0 until nz) for (i in 0 until nx) { val a = j * (nx + 1) + i; quad(a, a + 1, a + nx + 2, a + nx + 1) }
        // Tranche du socle.
        val earth = Kit.own(0x9C7F62)
        fun wall(x: Float, z: Float, y0: Float, u: Float, w: Float, y1: Float, ax: Float, az: Float) {
            val a = vertex(x, y0, z, ax, 0f, az, earth); val b = vertex(u, y1, w, ax, 0f, az, earth)
            val c = vertex(u, BASE, w, ax, 0f, az, earth); val d = vertex(x, BASE, z, ax, 0f, az, earth); quad(a, b, c, d)
        }
        for (i in 0 until nx) for (j in intArrayOf(0, nz)) wall(X0 + i * GRID, Z0 + j * GRID, at(i, j), X0 + (i + 1) * GRID, Z0 + j * GRID, at(i + 1, j), 0f, if (j == 0) -1f else 1f)
        for (j in 0 until nz) for (i in intArrayOf(0, nx)) wall(X0 + i * GRID, Z0 + j * GRID, at(i, j), X0 + i * GRID, Z0 + (j + 1) * GRID, at(i, j + 1), if (i == 0) -1f else 1f, 0f)
    }

    private fun fix(n: String, key: Any, tint: Int = -1, rough: Float = .8f, glow: Float = 0f, cast: Boolean = true, make: Mesh.() -> Unit) { names += n; stage.fix(n, key, tint, rough, glow, cast, make) }
    /** Cap de la carte a partir d'un angle d'ecran. */
    private fun yaw(a: Float) = if (g.cam.upright) a - PI.toFloat() / 2 else a
    private fun V2.yaw() = atan2(y, x)

    fun show(s: Sim) {
        val n = g.night; names.clear(); names += "ground"
        sea = g.mix(g.mix(g.waterNow, 0xFF6FA3B4.toInt(), .72f), 0xFF4C7F9C.toInt(), n)
        val warm = g.mix(0xFFB08D66.toInt(), 0xFF3A3138.toInt(), n)
        stage.light(n, .55f); stage.back(warm)
        fix("table", 0, warm, .7f, cast = false) { face(Kit.tone(1f), -2600f, BASE, -2400f, -2600f, BASE, 3400f, 4200f, BASE, 3400f, 4200f, BASE, -2400f) }
        stage.water(-6.5f, sea, g.clock, X0, X1, Z0, Z1, BASE)
        scatter(s, n)
        if (s.state.road) town(s, n) else rails(s, n)
        if (s.state.port) harbour(s, n)
        balloons(s, n)
        stage.keep("", names); stage.end()
    }

    // ================================================================ decor
    /** Tout ce que le terrain pourrait porter, tire une fois par carte ; le reseau y fait ensuite sa place. */
    private fun sow(t: Terrain, layout: Long, road: Boolean): List<Plant> {
        val r = Random(layout + 7); val kept = ArrayList<Plant>()
        for (i in 0 until 2600) {
            val p = V2(X0 + 20f + r.nextFloat() * (X1 - X0 - 40f), Z0 + 20f + r.nextFloat() * (Z1 - Z0 - 40f)); val block = i % 5 < 3 && !road
            val q = Plant(p, if (block) 10 + r.nextInt(BLOCKS.size) else r.nextInt(2), .95f + r.nextFloat() * .75f, r.nextFloat() * 6.28f, i)
            // Les bosquets se groupent, les immeubles tiennent la ville.
            if (if (!block) sin(p.x * .013f + layout % 7) + cos(p.y * .017f) < -.2f else sin(p.x * .009f + 1.3f) + cos(p.y * .012f + layout % 5) < -.5f) continue
            if (kept.any { it.p.dist(p) < if (it.kind >= 10 && block) 37f else if (it.kind >= 10 || block) 28f else 11f }) continue
            if (shore(t, p) < (if (block) 24f else 13f) + 6f || block && t.hill(p, 26f) || t.shores.any { x -> x.lights(t).any { it.dist(p) < 46f } }) continue
            q.y = hill(t, p); kept += q
        }
        return kept
    }
    /** Cases prises par les voies ou les rues : m, la distance a garder. */
    private fun taken(s: Sim, m: Float): BooleanArray {
        val out = BooleanArray(MW * MH); val r = (m / CELL).toInt() + 1
        fun mark(p: V2) { val i = ((p.x - X0) / CELL).toInt(); val j = ((p.y - Z0) / CELL).toInt()
            for (b in max(0, j - r)..min(MH - 1, j + r)) for (a in max(0, i - r)..min(MW - 1, i + r)) if (hypot(X0 + (a + .5f) * CELL - p.x, Z0 + (b + .5f) * CELL - p.y) < m) out[b * MW + a] = true }
        for (l in s.state.network) if (laid(l.id)) for (t in l.tracks) { var q = 0f; while (q < t.length + 8f) { mark(t.at(min(q, t.length))); q += 8f } }
        for (c in s.net.nodes) mark(Cell.pos(c))
        for (k in s.state.highways) { val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); for (q in 0..40) mark(a + (b - a) * (q / 40f)) }
        return out
    }
    private fun clearOf(s: Sim, q: Plant): Boolean {
        val p = q.p; val m = if (q.kind >= 10) 24f else 13f
        for (x in s.state.stations) {
            val d = p - x.pos
            if (x.kind == Place.QUAI && abs(d.x) < 112f && abs(d.y) < 62f || d.len < 42f + m || x.air && d.len < 86f) return false
            // La file des voyageurs garde sa place.
            if (if (g.cam.upright) d.x in 0f..110f && abs(d.y) < 66f else d.x in 0f..150f && abs(d.y) < 48f) return false
        }
        return s.state.houses.none { it.pos.dist(p) < 36f } && s.state.shops.none { it.body.dist(p) < 66f || it.pos.dist(p) < 50f }
    }
    /** Le decor de la carte est pret : la camera peut se pencher. */
    fun prepare(s: Sim): Boolean {
        stage.begin()
        if (land !== s.land) {
            land = s.land; made++; plantKey = null; plants = emptyList(); sown = null; val id = made; val layout = s.state.layout; val road = s.state.road; val t = s.land
            stage.aside { val l = sow(t, layout, road); sown = id to l }
        }
        stage.later("ground", made, g.mix(g.mix(g.ground, 0xFFB4BC86.toInt(), .5f), 0xFF46535A.toInt(), g.night), .92f, make = ground(s.land))
        sown?.let { if (it.first == made && plants !== it.second) { plants = it.second; plantKey = null } }
        if (!stage.has("ground") || plants !== sown?.second) return false
        // Premiere image a blanc, sous le plan : la carte graphique prepare ses matieres sans que rien ne noircisse.
        if (!stage.warm()) { show(s); stage.draw(g.cam, System.nanoTime()); return false }
        return true
    }
    @Volatile private var sown: Pair<Int, List<Plant>>? = null
    private var tiles = emptyMap<Int, List<Plant>>()
    private fun scatter(s: Sim, n: Float) {
        val key = listOf(made, g.cam.upright, s.net.version, s.state.stations.size, s.state.houses.size, s.state.shops.size, s.state.stations.count { it.air }, s.state.network.sumOf { System.identityHashCode(it.tracks).toLong() })
        if (key != plantKey) {
            plantKey = key; val near = taken(s, 25f); val wide = taken(s, 38f)
            tiles = plants.filter { q -> val c = ((q.p.y - Z0) / CELL).toInt() * MW + ((q.p.x - X0) / CELL).toInt(); !(if (q.kind >= 10) wide else near)[c] && clearOf(s, q) }.groupBy { ((it.p.y - Z0) / 340f).toInt() * 8 + ((it.p.x - X0) / 340f).toInt() }
        }
        val leaf = g.mix(0xFF7FA06B.toInt(), 0xFF56786A.toInt(), n); val dark = g.mix(0xFF5E8A6C.toInt(), 0xFF3F6457.toInt(), n); val wall = g.mix(0xFFEDE6D8.toInt(), 0xFF7A7B84.toInt(), n)
        for ((i, l) in tiles) for (kind in 0..2) {
            val some = l.filter { min(it.kind, 2) == kind }; if (some.isEmpty()) continue
            val name = "scene$i.$kind"; names += name
            stage.later(name, listOf(some.map { it.id }, made, kind == 2 && n > .5f), if (kind == 0) leaf else if (kind == 1) dark else wall, if (kind == 2) .85f else .95f, if (kind == 2) n * 1.5f else 0f) {
                for (q in some) if (kind == 2) stamp((if (n > .5f) dusk else day)[q.kind - 10], q.p.x, 0f, q.p.y, 1f, if (q.a > 3.14f) PI.toFloat() / 2 else 0f) else stamp(if (kind == 0) tree else pine, q.p.x, q.y - .5f, q.p.y, q.k, q.a)
            }
        }
    }
    private val tree by lazy { Mesh().apply(Kit.tree) }
    private val pine by lazy { Mesh().apply(Kit.pine) }
    /** La nuit, les toits s'effacent derriere le reseau. */
    private val day by lazy { blocks(0f) }; private val dusk by lazy { blocks(.62f) }
    private fun blocks(n: Float) = BLOCKS.mapIndexed { i, (w, d, h) -> Mesh().apply(if (i < 3) Kit.block(w, d, h) else Kit.roofed(w, d, h, g.mix(ROOFS[i % ROOFS.size], 0x3A4456, n) and 0xFFFFFF)) }

    /** Chaque etoile gagnee lache une montgolfiere au-dessus de la ville, jusqu'a la fin de la partie. */
    private val risen = FloatArray(3)
    private var risenOf: Sim? = null
    private fun balloons(s: Sim, n: Float) {
        val won = if (s.state.free) 0 else stars(s.state.game, s.state.city, s.state.delivered); val now = g.clock
        if (risenOf !== s) { risenOf = s; posts.fill(null); spots.fill(null); look.fill(0f); for (i in 0..2) risen[i] = if (i < won) now - 60f else -1f }
        val up = g.cam.upright; val drift = 175f * tan(Camera.TILT)
        for (i in 0 until min(3, won)) {
            if (risen[i] < 0f) risen[i] = now
            // Elle se poste au-dessus d'un coin vide, vu de la camera, et s'ecarte si la ville y pousse.
            val post = posts[i]
            if (post == null || now > look[i]) { look[i] = now + 3f + i; if (post == null || room(s, post, i) < 75f) posts[i] = (0 until 135).map { V2(100f + it % 15 * 100f, 60f + it / 15 * 97f) }.maxByOrNull { min(room(s, it, i), 140f) - it.dist(V2(800f, 450f)) * .04f } }
            val to = posts[i]!!; val was = spots[i] ?: to; val gap = to - was
            val at = if (gap.len < 1f) to else was + gap.unit() * min(gap.len, 40f * frame(now)); spots[i] = at
            val u = smooth((now - risen[i]) / 9f); val sway = V2(9f * sin(now * .31f + i * 2f), 7f * cos(now * .23f + i)); val p = at + sway + if (up) V2(drift, 0f) else V2(0f, drift)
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

    // ================================================================ rails
    private fun deck(l: Line, w: Float) {
        for ((i, p) in l.wet.withIndex()) fix("wet${l.id}.$i", System.identityHashCode(l.wet), rough = .8f) {
            ribbon(p, w, 4f, Kit.STONE, ends = false) { 1.6f }
            for (q in listOf(-w / 2 + .8f, w / 2 - .8f)) ribbon(p, 1.6f, 4f, Kit.own(0xDCD6C8), off = q, ends = false) { 4.6f }
            val t = Track(p); var m = 18f
            while (m < t.length - 8f) { val q = t.at(m); box(q.x - 4f, q.x + 4f, q.y - 4f, q.y + 4f, -27f, -1.5f, .5f, Kit.STONE); m += 46f }
        }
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
                fix("line${l.id}.$i", key, g.tint(l.id), .5f, make = way(l.id, pts, LINE * (1f + .55f * swell), 2.6f + (l.id % 7) * .09f))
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
    private fun way(id: Int, pts: List<V2>, w: Float, y: Float): Mesh.() -> Unit = {
        val t = Track(pts)
        if (hangs(id)) {
            val m = (t.length / 95f).toInt(); val py = Mesh().apply(Kit.pylon)
            for (j in 0..m) {
                val a = t.at(t.length * j / (m + 1f)); val b = t.at(t.length * (j + 1) / (m + 1f)); val c = (a + b) * .5f
                beam(a.x, 40f, a.y, c.x, 38f, c.y, 1.3f, Kit.INK); beam(c.x, 38f, c.y, b.x, 40f, b.y, 1.3f, Kit.INK)
            }
            for (j in 1..m) { val q = t.length * j / (m + 1f); val a = t.at(q); stamp(py, a.x, 0f, a.y, 1.18f, t.dir(q).yaw()) }
        } else if (hauls(id)) {
            ribbon(pts, w * 2f, 3f, Kit.tone(1f)) { y - 1f }; ribbon(pts, w * 1.55f, 1f, Kit.own(0x6E7076)) { y - .5f }
            var m = 8f
            while (m < t.length - 7f) { ribbon(listOf(t.at(m), t.at(m + 3.5f), t.at(m + 7f)), 1.5f, .4f, Kit.PAPER, ends = false) { y - .3f }; m += 15f }
        } else {
            // Ballast de la couleur de la ligne, traverses et deux rails.
            ribbon(pts, w * (if (id >= TRAMS) 1.2f else 1f), 3.4f, Kit.tone(1f), Kit.tone(.8f)) { y }
            var m = 4f
            while (m < t.length) { val a = t.at(m); val d = t.dir(m).perp() * (w * .36f); beam(a.x - d.x, y + .05f, a.y - d.y, a.x + d.x, y + .05f, a.y + d.y, .9f, Kit.tone(.74f)); m += 6f }
            for (o in listOf(-2.7f, 2.7f)) ribbon(pts, .9f, 1f, Kit.own(if (id == BULLET) 0xF4EFE3 else 0xD5D3CE), off = o, ends = false) { y + .75f }
        }
    }

    private fun station(s: Sim, x: Station, n: Float) {
        val k = g.size(x); if (k <= 0f) return
        val w = if (x.hub) 1.16f else 1f; val i = x.kind.ordinal; val y = if (x.kind == Place.QUAI) 1.6f else 0f
        if (x.kind != Place.QUAI && x.hub) stage.put(Kit.plinthKey[i], x.x, x.y, 0f, 0f, k * 1.32f, g.ink, ky = k * .7f, make = Kit.plinth(x.kind))
        stage.put(Kit.plinthKey[i], x.x, x.y, y, 0f, k * w, g.mix(0xFFFAF6EC.toInt(), g.ground, n), make = Kit.plinth(x.kind))
        // Trop de monde : la piece vire au rouge et bat.
        val over = x.overload.coerceIn(0f, 1f)
        stage.put(Kit.stationKey[i], x.x, x.y, y, 0f, k * w, g.mix(g.ink, 0xFFD23A28.toInt(), if (over > 0f) .3f + .7f * over else 0f), rough = .34f, ky = k, make = Kit.station(x.kind))
        if (x.air) {
            val a = -PI.toFloat() / 4; stage.put("runway", x.x, x.y, 0f, a, 1f, glow = n * 2f, make = Kit.runway)
            val m = x.pos - V2(.7071f, -.7071f).perp() * 43f; stage.put("terminal", m.x, m.y, 0f, a, 1f, glow = .1f + n * 1.4f, make = Kit.terminal)
        }
        if (x.kind == Place.QUAI) return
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
        if (x.kind == Place.QUAI) g.cranes?.let { return it.yard(x, i) }
        val cols = if (n > 8) 6 else 4; val far = if (x.hub) 44f else 34f; val up = g.cam.upright
        val a = (if (up) -min(n, cols) * 9.75f else far) + (i % cols + .5f) * 19.5f; val b = (if (up) far else -21f) + (i / cols + .5f) * 19.5f
        return x.pos + if (up) V2(b, -a) else V2(a, b)
    }
    private fun token(k: Place, p: V2, h: Float, r: Float, tint: Int = g.ink, tall: Float = min(r, 7f) * .8f) {
        if (r > 0f) stage.put(Kit.tokenKey[k.ordinal], p.x, p.y, h, if (g.cam.upright) -PI.toFloat() / 2 else 0f, r, tint, rough = .36f, ky = tall, make = Kit.token[k.ordinal])
    }

    private fun born(id: Int) = g.cars[id]?.let { g.spring((g.clock - it) / .4f) } ?: 1f
    private fun train(s: Sim, t: Tram, n: Float) {
        if (g.dragTram == t.id && g.moved) return
        val hang = hangs(t.line); val haul = hauls(t.line); val air = if (hang) 34f else if (haul) 2.2f else 3.3f
        for (k in 0 until t.cars) {
            val (p, d) = g.carAt(s, t, k); val e = t.engine(k)
            val hop = g.bounce(g.clock - (g.hops[t.id] ?: -9f) - k * .07f); val z = born(t.id * 8 + k)
            val (key, make) = when { hang -> "cabin" to Kit.cabin; haul -> "truck" to Kit.truck; t.line == BULLET -> if (e) "bullet" to Kit.bullet else "coach" to Kit.coach; e -> "loco" to Kit.loco; else -> "wagon" to Kit.wagon }
            stage.put(key, p.x, p.y, air + 9f * max(0f, hop), d.yaw() + (if (k > 0 && e) PI.toFloat() else 0f), z * (1f + .12f * hop), g.tint(t.line), .12f + n * 1.6f, .32f, make = make)
        }
        val top = air + if (hang) 1.6f else if (haul) 7.4f else 14.7f
        for ((j, r) in t.riders.withIndex()) if (g.walks.none { it.way == 1 && it.tram == t.id && it.seat == j }) {
            val dark = t.engine(j / Tram.SEATS) && !haul && !hang && t.line != BULLET
            token(r, g.seat(s, t, j), top, 4.5f, if (dark) Kit.PAPER else Kit.INK)
        }
    }
    private fun ferry(s: Sim, t: Tram, n: Float) {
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
            val q = if (w.way < 0) (if (x.kind == Place.QUAI) g.cranes?.stock(x, x.stock - 1) else null) ?: x.pos else slot(x, if (w.way == 1) w.slot else x.waiting.size - 1, max(1, x.waiting.size))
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
    private fun town(s: Sim, n: Float) {
        val q = s.state; val v = s.net.version
        val asphalt = g.mix(0xFF8B8C90.toInt(), 0xFF7E818C.toInt(), n); val edge = g.mix(0xFFE9E2D3.toInt(), 0xFF7C7D86.toInt(), n)
        fix("kerb", v, edge) { for (w in curves(s)) ribbon(w, 28f, 2.4f, Kit.tone(1f)) { 1.5f } }
        fix("road", v, asphalt, .9f) { for (w in curves(s)) ribbon(w, 23f, 1f, Kit.tone(1f)) { 1.9f } }
        fix("piers", v, rough = .8f) {
            for (k in s.net.wet) {
                val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val m = (a + b) * .5f; val d = (b - a).unit()
                ribbon(listOf(a - d * 4f, b + d * 4f), 36f, 4f, Kit.STONE, ends = false) { .9f }
                for (o in listOf(-16.6f, 16.6f)) ribbon(listOf(a, b), 2f, 4.6f, Kit.PAPER, off = o, ends = false) { 5.4f }
                for (o in listOf(-11f, 11f)) (m + d.perp() * o).let { lathe(it.x, it.y, listOf(3.4f to -27f, 3.4f to -2f), 10) { Kit.STONE } }
            }
        }
        fix("portals", v, rough = .8f) {
            val gate = Mesh().apply(Kit.portal)
            for (k in s.net.dug) {
                val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val ha = s.land.hill(a); if (ha == s.land.hill(b)) continue
                val m = (0..12).map { a + (b - a) * (it / 12f) }.firstOrNull { s.land.hill(it) != ha } ?: continue
                stamp(gate, m.x, 0f, m.y, 1f, (if (ha) b - a else a - b).yaw())
            }
        }
        for (k in q.highways) {
            val (i, j) = Cell.ends(k); val a = Cell.pos(i); val b = Cell.pos(j); val z = g.ease(0f, .45f, g.clock - (g.wayAt[k] ?: -9f))
            if (z > 0f) fix("way$k", (z * 40).toInt(), LINE_COLORS[2], .6f, make = highway(a, b, z))
        }
        for (c in q.rounds) Cell.pos(c).let { stage.put("island", it.x, it.y, .4f, 0f, g.spring((g.clock - (g.roundAt[c] ?: -9f)) / .4f), 0xFF7FA06B.toInt(), make = Kit.island) }
        for (c in q.lights) {
            val p = Cell.pos(c); val z = g.spring((g.clock - (g.roundAt[-c] ?: -9f)) / .4f)
            for (m in s.net.around(c)) {
                val d = (Cell.pos(m) - p).unit(); val o = p + d * 21f - d.perp() * 17f; stage.put("signal", o.x, o.y, 0f, 0f, z, make = Kit.signal)
                stage.put("bulb", o.x, o.y, 0f, 0f, z, if (s.net.green(c, m)) 0xFF5FC48C.toInt() else 0xFFE2503E.toInt(), 1.8f, make = Kit.bulb)
            }
        }
        fun pop(id: Int, d: Float): Float { var z = g.births[id]?.let { g.spring((g.clock - it) / d) } ?: 1f; for (e in g.hits) if (e.station == id) z *= 1f + e.amp * g.bounce(g.clock - e.t0); return max(0f, z) }
        for (h in q.houses) (h.id % 3).let { stage.put("house$it", h.pos.x, h.pos.y, 0f, yaw(Math.toRadians((g.facing[h.id] ?: 0f).toDouble()).toFloat()), pop(h.id, .5f), g.townColor(h.color), .08f + n * 1.7f, .6f, make = Kit.house(it)) }
        for (b in q.shops) shop(b, pop(b.id, .55f), asphalt, n)
        for (k in q.cars) {
            if (s.atHome(k)) continue
            val p = g.poses[k.id] ?: continue; val up = !k.stopped && k.i + 1 < k.way.size && s.net.fast(k.way[k.i], k.way[k.i + 1])
            if (!up && s.land.hill(p)) continue
            val z = 1.12f * (if (k.stopped || k.i > 0) 1f else min(1f, .35f + k.s / 22f)); val h = 1.9f + if (up) over(s, p) else 0f
            stage.put("auto", p.x, p.y, h, yaw(g.turns[k.id] ?: 0f), z, g.townColor(s.house(k.home)?.color ?: continue), .15f + n * 2.2f, .28f, make = Kit.auto)
            if (k.loaded && g.pinFlies.none { it.car == k.id }) stage.put("load", p.x, p.y, h + 9.6f * z, 0f, .74f, Kit.PAPER, rough = .25f, make = LOAD)
        }
        for (f in g.pinFlies) {
            val b = s.shop(f.shop) ?: continue; val c = g.poses[f.car] ?: continue; val e = smooth((g.clock - f.t0) / (f.t1 - f.t0)); val p = pin(b, b.pins).let { it + (c - it) * e }
            stage.put("load", p.x, p.y, lerp(34f, 11f, e) + 34f * sin(PI.toFloat() * e), 0f, .9f, Kit.PAPER, rough = .25f, make = LOAD)
        }
    }
    private fun highway(a: V2, b: V2, z: Float): Mesh.() -> Unit = {
        val l = a.dist(b); val d = (b - a).unit(); val m = max(6, (l / 9f).toInt()); val p = (0..m).map { a + (b - a) * (it / m.toFloat()) }
        fun y(x: Float) = 2.4f + rise(x, l) * z
        ribbon(p, 30f, 4f, Kit.tone(.8f)) { y(it) }; ribbon(p, 24f, 1f, Kit.tone(1f)) { y(it) + .5f }
        for (o in listOf(-14.2f, 14.2f)) ribbon(p, 1.8f, 4f, Kit.PAPER, off = o, ends = false) { y(it) + 3f }
        var x = 14f; while (x < l - 20f) { val x0 = x; ribbon(listOf(a + d * x, a + d * (x + 10f)), 1.6f, .5f, Kit.PAPER, ends = false) { y(x0 + it) + .9f }; x += 24f }
        x = 46f; while (x < l - 40f) { val c = a + d * x; if (y(x) > 12f) lathe(c.x, c.y, listOf(5f to -20f, 4f to y(x) - 3f, 9f to y(x) - 1.4f), 12) { Kit.STONE }; x += 64f }
    }
    private fun shop(b: Shop, z: Float, asphalt: Int, n: Float) {
        val m = b.pos + b.way * 13f; val w = b.way.perp()
        fix("park${b.id}", 0, asphalt, .9f) {
            ribbon(listOf(m - w * 36f, m + w * 36f), 27f, 2.4f, Kit.tone(1f), ends = false) { 1.8f }
            for (i in -2..3) { val o = m + w * ((i - .5f) * 13f); ribbon(listOf(o + b.way * 1f, o + b.way * 12f), 1.2f, .4f, Kit.PAPER, ends = false) { 2.1f } }
        }
        // Le batiment rougit au battement quand il deborde ; entre deux, sa couleur reste lisible.
        val col = g.mix(g.townColor(b.color), 0xFFD23A28.toInt(), b.overload.coerceIn(0f, 1f) * .4f * g.beat())
        stage.put("shop", b.body.x, b.body.y, 0f, 0f, z, col, .1f + n * 1.6f, .55f, make = Kit.shop)
        for (i in 0 until min(12, b.pins)) {
            val u = if (i == b.pins - 1) g.spring((g.clock - (g.pinAt[b.id] ?: -9f)) / .35f) else 1f; val p = pin(b, i)
            stage.put("pin", p.x, p.y, 28.2f * z, 0f, u, if (i >= Sim.SHOP_ROOM) Kit.INK else Kit.PAPER, rough = .25f, make = Kit.pin)
        }
    }
    private fun pin(b: Shop, i: Int): V2 { val a = (i % 4 - 1.5f) * 12.5f; val c = -14f + (i / 4) * 12.5f; return b.body + if (g.cam.upright) V2(c, -a) else V2(a, c) }

    // ================================================================ port
    private fun crate(k: Place, p: V2, h: Float, a: Float = 0f) {
        stage.put("crate", p.x, p.y, h, a, 1f, g.goods(k), rough = .5f, make = Kit.container)
        token(k, p, h + 7.4f, 3.5f, Kit.PAPER, 1f)
    }
    private fun harbour(s: Sim, n: Float) {
        val c = g.cranes ?: return; val now = g.clock
        for (x in s.docks()) {
            val sea = s.shore(x).sea; val edge = s.shore(x).edge(x.x)
            stage.put("quay", x.x, edge - sea * 30f, 0f, if (sea > 0) 0f else PI.toFloat(), min(1f, g.size(x)), make = Kit.quay)
            val m = x.waiting.size - c.flying(x, Crane.Goal.YARD) - g.walks.count { it.way == 0 && it.station == x.id }
            for (i in 0 until min(24, m)) crate(x.waiting[i], c.yard(x, i), 1.6f + (i / 12) * 7.8f)
            for (i in 0 until min(12, x.stock - g.walks.count { it.way == -1 && it.station == x.id })) crate(Place.QUAI, c.stock(x, i), 1.6f)
            for (k in c.list) if (k.station === x && k.load == null) k.jobs.firstOrNull()?.takeIf { it.goal == Crane.Goal.SHIP }?.let { crate(it.kind, it.from(), 1.6f) }
        }
        for (v in s.state.ships) ship(s, c, v, n)
        for (k in c.list) {
            val x = k.station; val sea = s.shore(x).sea; val edge = s.shore(x).edge(x.x); val z = min(1f, g.size(x)); if (z <= 0f) continue
            val h = k.head; val foot = edge - sea * 21f; val a = if (sea > 0) 0f else PI.toFloat()
            stage.put("gantry", h.x, foot, 1.6f, a, z, LINE_COLORS[2], rough = .45f, make = Kit.gantry)
            // La fleche s'abaisse sur le navire.
            stage.swing("boom", h.x, foot + sea * 18f, 50.6f, a, (1f - k.boom) * 1.15f, z, LINE_COLORS[2], Kit.boom)
            val low = if ((h.y - edge) * sea > 0) 4.9f else 1.6f; val hy = low + k.high * (32f - low)
            stage.put("trolley", h.x, h.y, 48f, 0f, z, make = Kit.trolley); stage.put("spreader", h.x, h.y, hy, 0f, z, make = Kit.spreader)
            stage.put("cable", h.x, h.y, hy + 9.4f, 0f, 1f, ky = max(.1f, 36.6f - hy), make = Kit.cable)
            k.load?.let { crate(it, h, hy) }
        }
        // Phares : la lanterne tourne au pas de la musique.
        for ((i, p) in g.lamps.withIndex()) {
            stage.put("tower", p.x, p.y, 0f, 0f, 1f, glow = 1f + 3f * n, make = Kit.lighthouse)
            val a = g.sweepAt() * (if (i % 2 == 0) 1 else -1) + Math.toRadians(i * 67.0).toFloat()
            for (q in 0..1) stage.beam(i * 2 + q, p.x, p.y, 54f, a + q * PI.toFloat(), 0xFFF6E3A6.toInt(), .16f + .34f * n)
        }
    }
    private fun ship(s: Sim, c: Cranes, v: Ship, n: Float) {
        val (p, d) = s.shipPos(v); val x = s.station(v.dock); val now = g.clock; val a = d.yaw()
        val h = -6.5f + .6f * sin(now * 1.1f + v.id) - 1.6f * if (v.phase == 1) g.bounce(now - c.shocks(x)) else 0f
        stage.put(if (v.big) "shipB" else "shipS", p.x, p.y, h, a, 1f, g.mix(Kit.INK, LINE_COLORS[SEA], if (v.big) .3f else .75f), .1f + n * 1.8f, .42f, pitch = .006f * sin(now * .9f + v.id), make = Kit.ship(v.big))
        fun at(i: Int) = v.slot(i).let { p + d * it.x + d.perp() * it.y }
        for (i in v.cargo.indices) crate(v.cargo[i], at(i), h + 11.4f, a)
        for (i in 0 until v.loaded - c.flying(x, Crane.Goal.SHIP)) crate(Place.QUAI, at(i), h + 11.4f, a)
        for (k in c.list) if (k.station === x && k.load == null) k.jobs.firstOrNull()?.takeIf { it.goal == Crane.Goal.YARD }?.let { crate(it.kind, it.from(), h + 11.4f, a) }
        // Ecume du sillage.
        val go = v.v / Ship.SPEED
        if (go > .05f) for (i in 0..4) for (q in intArrayOf(-1, 1)) {
            val u = (now * .6f + i / 5f) % 1f; val o = p - d * (v.half + u * 60f) + d.perp() * (q * (v.beam * .6f + 14f * u))
            stage.put("foam", o.x, o.y, -6.3f, a, (5f + 5f * u) * go, g.mix(Kit.PAPER, sea, u), ky = .5f * (1f - u) + .01f) { ball(0f, 0f, 0f, 1f, Kit.tone(1f), 1f, 8) }
        }
    }

    companion object {
        const val X0 = -260f; const val X1 = 1860f; const val Z0 = -220f; const val Z1 = 1120f; const val GRID = 10f; const val BASE = -62f
        private const val CELL = 10f; private const val MW = 213; private const val MH = 135
        private const val LINE = 11f
        private val LOAD: Mesh.() -> Unit = { ball(0f, 4.4f, 0f, 4.6f, Kit.tone(1f), 1f, 14) }
        private val BLOCKS = listOf(Triple(15f, 11f, 22f), Triple(11f, 11f, 34f), Triple(11f, 15f, 27f), Triple(13f, 8.5f, 13f), Triple(11f, 9f, 17f), Triple(17f, 8f, 11f), Triple(10f, 8f, 13f), Triple(14f, 9f, 16f), Triple(12f, 8f, 10f))
        private val ROOFS = intArrayOf(0xB9694B, 0xC67B57, 0x737A84, 0xA95C46)
    }
}
