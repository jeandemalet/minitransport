package com.demalet.minitransport.core

/** Plans d'eau du jeu de canaux : la mer au niveau 0, les fleuves au niveau 1, les lacs au niveau 2. Entre deux niveaux, il faut une ecluse. */
class Basins(private val land: Terrain) {
    /** Contours et niveau : 0 mer, 2 lac. */
    val lakes = land.lakes.withIndex().map { (i, l) -> Triple(l, land.frames[i], if (land.raw[i].any { it.x < 0f || it.y < 0f || it.x > WORLD_W || it.y > WORLD_H }) 0 else 2) }.sortedBy { it.third }
    /** Niveau de l'eau en ce point, -1 a terre. */
    fun level(p: V2): Int = lakes.firstOrNull { (l, f, _) -> f.near(p, 1f) && inside(p, l) }?.third ?: if (land.rivers.any { it.near(p, it.width / 2) }) 1 else -1
    /** Carreaux d'eau et leur niveau. */
    val cells: Map<Int, Int> = (0..22).flatMap { y -> (0..40).map { x -> y * 64 + x } }.mapNotNull { c -> level(Cell.pos(c)).takeIf { it >= 0 }?.let { c to it } }.toMap()
    /** Eau la plus proche : distance et niveau. */
    fun shore(p: V2): Pair<Float, Int> = cells.minByOrNull { Cell.pos(it.key).dist(p) }?.let { Cell.pos(it.key).dist(p) to it.value } ?: (1e4f to -1)
    /** Passages naturels : deux carreaux voisins de meme niveau, sans terre entre eux. */
    val lanes: Set<Int> = cells.keys.flatMapTo(HashSet()) { a -> listOf(a + 1, a + 63, a + 64, a + 65).filter { b -> cells[b] == cells[a] && Cell.next(a, b) && (1..3).all { level(Cell.pos(a) + (Cell.pos(b) - Cell.pos(a)) * (it / 4f)) == cells[a] } }.map { Cell.key(a, it) } }
    /** Seuils naturels : la ou deux eaux se touchent sans etre au meme niveau. Rien n'y passe sans ecluse. */
    val weirs: List<Pair<Int, Int>> = cells.keys.flatMap { a -> listOf(a + 1, a + 64).filter { b -> cells[b] != null && cells[b] != cells[a] }.map { a to it } }.let { l ->
        // En biais, seulement la ou aucun seuil droit ne ferme deja le passage.
        val held = l.flatMapTo(HashSet()) { listOf(it.first, it.second) }
        l + cells.keys.flatMap { a -> listOf(a + 63, a + 65).filter { b -> cells[b] != null && cells[b] != cells[a] && Cell.next(a, b) && a !in held && b !in held }.map { a to it } }
    }
}
