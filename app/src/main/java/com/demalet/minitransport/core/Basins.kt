package com.demalet.minitransport.core

/** Eau deja la, dans le jeu de canaux : lagune, fleuves et bras de mer, ou l'on navigue sans rien creuser. */
class Basins(private val land: Terrain) {
    /** Carreaux d'eau. */
    val cells: Set<Int> = (0..22).flatMap { y -> (0..40).map { x -> y * 64 + x } }.filterTo(HashSet()) { land.water(Cell.pos(it)) }
    /** Distance a l'eau la plus proche. */
    fun shore(p: V2) = cells.minOfOrNull { Cell.pos(it).dist(p) } ?: 1e4f
    /** Passages naturels : deux carreaux d'eau voisins, sans terre entre eux. */
    val lanes: Set<Int> = cells.flatMapTo(HashSet()) { a -> listOf(a + 1, a + 63, a + 64, a + 65).filter { b -> b in cells && Cell.next(a, b) && (1..3).all { land.water(Cell.pos(a) + (Cell.pos(b) - Cell.pos(a)) * (it / 4f)) } }.map { Cell.key(a, it) } }
    /** Cote de la terre, en ce carreau d'eau : la ou un ponton s'amarre. Nul au large. */
    fun bank(c: Int, taken: (Int) -> Boolean = { false }): V2? {
        val p = Cell.pos(c); if (c !in cells) return null
        // De face d'abord, puis en biais ; jamais devant un canal qui debouche ici.
        return WINDS.firstOrNull { d -> !land.water(p + d * 34f) && !land.water(p + d * 34f + d.perp() * 12f) && !land.water(p + d * 34f - d.perp() * 12f) && !taken(Cell.of(p + d * if (d.x != 0f && d.y != 0f) 56f else 40f)) }
    }
    private companion object { val WINDS = (listOf(0, 2, 4, 6) + listOf(1, 3, 5, 7)).map { V2(1f, 0f).rot(it * 0.7853982f).let { v -> V2(Math.round(v.x * 1000) / 1000f, Math.round(v.y * 1000) / 1000f) } } }
}
