package com.demalet.minitransport

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import com.demalet.minitransport.core.*

/** Appui long sur l'icone du jeu : reprendre la derniere partie, ou jouer le defi du jour. */
internal object Shortcuts {
    const val GO = "va"; const val DAILY = "defi"; const val RESUME = "partie"

    fun refresh(c: Context, store: Store) { runCatching {
        val m = c.getSystemService(ShortcutManager::class.java) ?: return; val g = store.game; val id = store.last(g); val all = ArrayList<ShortcutInfo>()
        if (id != null && store.has(g, id, store.hard(g, id))) cities(g).firstOrNull { it.id == id }?.let { all += one(c, RESUME, "Reprendre ${it.name}", it.name, when (g) { Game.RAIL -> Sign.TRAM; Game.ROAD -> Sign.CAR; Game.PORT -> Sign.GONDOLA }, LINE_COLORS[0], CREAM) }
        all += one(c, DAILY, "Défi du jour", "Défi du jour", Sign.DAILY, LINE_COLORS[2], DARK)
        m.dynamicShortcuts = all
    } }
    private fun one(c: Context, id: String, long: String, short: String, s: Sign, paper: Int, ink: Int): ShortcutInfo {
        val n = 324; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val k = Canvas(b); k.drawColor(paper); Picto.draw(k, s, n / 2f, n / 2f, n * .36f, ink)
        return ShortcutInfo.Builder(c, id).setShortLabel(short).setLongLabel(long).setIcon(Icon.createWithAdaptiveBitmap(b))
            .setIntent(Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(GO, id)).build()
    }
    private const val CREAM = 0xFFF8F4EA.toInt(); private const val DARK = 0xFF2B2B30.toInt()
}
