package com.demalet.minitransport.core

/**
 * Partie libre : le joueur pose et retire lui-meme les stations, les maisons et les immeubles. Rien ici ne murerait la ville a sa place :
 * il voit ce qu'il fait, et la gomme defait tout.
 */
class Mason(private val s: Sim) {
    private val g get() = s.state

    // ---------------------------------------------------------------- ou
    /** Point de la trame le plus proche du doigt ou une station tient ; nul s'il n'y en a pas a portee. */
    fun plot(p: V2): V2? = around(2).map { (x, y) -> s.snap(p + V2(x * Sim.GRID, y * Sim.GRID)) }.filter(s::free).minByOrNull { it.dist(p) }
    /** Carreau ou une maison tient. */
    fun yard(p: V2): Int? = Cell.of(p).let { c -> around(1).map { (x, y) -> c + x + 64 * y } }.filter(s::vacant).minByOrNull { Cell.pos(it).dist(p) }
    /** Immeuble qui tiendrait sous le doigt, tourne pour que son entree donne sur du libre et, si possible, vers le milieu de la ville. */
    fun lot(color: Int, p: V2): Shop? {
        val c = Cell.of(p); val o = (s.land.center - p).unit(); var best: Shop? = null; var top = 1e9f
        for ((x, y) in around(3)) for (d in 0..3) {
            val b = Shop(0, color, c + x + 64 * y, d, g.time); val far = b.body.dist(p); if (far > 64f || far > top + 60f) continue
            if (!s.vacant(b.cell) || !b.covers.all(s::vacant) || g.shops.any { it.body.dist(b.body) < 84f }) continue
            // La porte regarde a l'oppose du corps.
            val out = b.way * -1f; val open = s.vacant(Cell.of(b.pos + out * Cell.SIZE))
            val worth = far + (if (open) 0f else 70f) - 9f * (out.x * o.x + out.y * o.y)
            if (worth < top) { top = worth; best = b }
        }
        return best
    }
    private fun around(n: Int) = (-n..n).flatMap { y -> (-n..n).map { x -> x to y } }
    /** Pourquoi rien ne tient ici. */
    private fun amiss(p: V2): String = if (s.off(p)) "Hors de la ville" else if (s.land.water(p, 20f)) "Trop près de l'eau" else if (s.land.hill(p, 20f)) "Sur une colline"
        else if (g.stations.any { it.pos.dist(p) < 104f }) "Trop près d'une autre station" else "Pas de place ici"

    // ---------------------------------------------------------------- poser
    fun found(kind: Place, p: V2): Station? {
        if (g.stations.size >= Sim.MAX_STATIONS) { s.refuse("${Sim.MAX_STATIONS} stations au plus"); return null }
        val q = plot(p) ?: run { s.refuse(amiss(p)); return null }
        if (!s.settle(kind, q)) { s.refuse("La ligne ne peut pas s'arrêter ici"); return null }
        g.craft = true
        return g.stations.last()
    }
    fun house(color: Int, p: V2): House? {
        if (g.houses.size >= Sim.MAX_HOUSES) { s.refuse("${Sim.MAX_HOUSES} maisons au plus"); return null }
        val c = yard(p) ?: run { s.refuse(amiss(p)); return null }
        g.craft = true
        return s.dwell(color, c).also { s.net.renew() }
    }
    fun shop(color: Int, p: V2): Shop? {
        if (g.shops.size >= Sim.MAX_SHOPS) { s.refuse("${Sim.MAX_SHOPS} immeubles au plus"); return null }
        val b = lot(color, p) ?: run { s.refuse(amiss(p)); return null }
        g.craft = true
        return s.trader(b).also { s.net.renew() }
    }

    // ---------------------------------------------------------------- retirer
    /** La station quitte ses lignes, qui se referment sur elle ; ceux qui y allaient ou y attendaient s'en vont avec. */
    fun raze(x: Station): Boolean {
        while (true) if (!s.strip(x, s.gear(x) ?: break)) break
        // Un fil trop long ou des gares trop proches : la ligne ne tient plus sans elle.
        fun whole(l: Line): Boolean { val left = l.stops - x.id; return left.size > 1 && (left.zipWithNext() + if (l.loop && left.size > 2) listOf(left.last() to left.first()) else emptyList()).all { (a, b) -> s.fits(l.id, a, b) } }
        for (l in g.network.filter { x.id in it.stops && !whole(it) }) if (!s.close(l)) return false
        val lost = g.fleet.filter { it.from == x.id || it.to == x.id }.map { it to s.car(it, 0).first }
        for (l in g.network) if (x.id in l.stops) { l.stops -= x.id; l.loop = l.loop && l.stops.size > 2 }
        g.stations -= x; g.craft = true
        // Une forme que plus rien n'offre ne se demande plus.
        if (g.stations.none { it.kind == x.kind }) { for (o in g.stations) o.waiting.removeAll { it == x.kind }; for (t in g.fleet) t.riders.removeAll { it == x.kind } }
        s.mend(lost); s.events += Event.Unlinked
        return true
    }
    fun raze(h: House): Boolean {
        g.houses -= h; g.cars.removeAll { it.home == h.id }; g.craft = true
        g.walkers.removeAll { it.pier >= 0 && it.shop == h.id }
        s.replan(); s.net.renew(); s.events += Event.Unlinked
        return true
    }
    /** Ses voitures rentrent d'elles-memes ; ses bateaux vont a un autre lieu de sa couleur, ou disparaissent avec lui. */
    fun raze(b: Shop): Boolean {
        val kin = g.shops.filter { it !== b && it.color == b.color }.minByOrNull { it.body.dist(b.body) }
        s.lagoon?.let { l -> for (v in g.vapos.filter { it.at == b.id }) if (kin != null && v.big) { v.at = kin.id } else l.recall(v) }
        g.shops -= b; g.craft = true
        if (kin == null) { for (h in g.houses) if (h.color == b.color) h.pins = 0; for (p in g.piers) p.waiting.removeAll { it == b.color }; g.walkers.removeAll { it.pier >= 0 && it.color == b.color } }
        s.manners?.q?.let { if (it.shop == b.id) it.shop = -1 }
        s.replan(); s.net.renew(); s.events += Event.Unlinked
        return true
    }
}
