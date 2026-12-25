package com.demalet.minitransport

import android.graphics.*
import com.demalet.minitransport.core.*
import com.demalet.minitransport.stage.Landmarks
import com.demalet.minitransport.stage.Mesh
import kotlin.math.*

/** Silhouette du monument d'une ville, decoupee dans son modele 3D : la meme sur le plan, l'accueil et l'affiche. */
internal class Shade(val pic: Bitmap, /** Largeur et hauteur en unites de monde, pied au milieu du bas. */ val w: Float, val h: Float) {
    companion object {
        private const val TALL = 420f
        private val made = java.util.concurrent.ConcurrentHashMap<Int, Shade>(); private val asked = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        /** La silhouette si elle est prete ; sinon elle se decoupe a cote. now : tout de suite, pour une image a partager. */
        fun of(city: String, now: Boolean = false): Shade? {
            val i = Landmarks.of(city); if (i < 0) return null
            made[i]?.let { return it }
            if (now) return cut(i, city).also { made[i] = it }
            if (asked.add(i)) kotlin.concurrent.thread(name = "shade", priority = Thread.MIN_PRIORITY) { runCatching { made[i] = cut(i, city) } }
            return null
        }
        /** Profil le plus parlant de chacun. */
        private fun side(city: String) = Math.toRadians(when (city.removePrefix("v_")) { "newyork", "jaipur", "recife", "bruges", "sanfrancisco" -> 90.0; "istanbul" -> 35.0; "hongkong" -> -35.0; else -> 0.0 }).toFloat()
        private fun cut(i: Int, city: String): Shade {
            val m = Mesh().apply(Landmarks.all { it }[i].make); val a = side(city); val u = cos(a); val v = sin(a)
            val x = FloatArray(m.count) { m.v[3 * it] * u - m.v[3 * it + 2] * v }; val y = FloatArray(m.count) { max(m.v[3 * it + 1], 0f) }
            var lo = 1e9f; var hi = -1e9f; val high = y.max(); val faces = ArrayList<Int>()
            for (t in 0 until m.size step 3) if ((0..2).any { y[m.idx[t + it]] > 1.6f }) { faces += t; for (k in 0..2) x[m.idx[t + k]].let { lo = min(lo, it); hi = max(hi, it) } }
            val k = TALL / max(high, hi - lo); val p = Path()
            for (t in faces) { val (b, c, d) = List(3) { m.idx[t + it] }; val turn = (x[c] - x[b]) * (y[d] - y[b]) - (x[d] - x[b]) * (y[c] - y[b]); if (abs(turn) < 1e-3f) continue
                // Toutes les faces dans le meme sens : l'ombre est d'un seul tenant, sans couture.
                val (e, f) = if (turn > 0) c to d else d to c
                p.moveTo((x[b] - lo) * k, (high - y[b]) * k); p.lineTo((x[e] - lo) * k, (high - y[e]) * k); p.lineTo((x[f] - lo) * k, (high - y[f]) * k); p.close() }
            val pic = Bitmap.createBitmap(ceil((hi - lo) * k).toInt().coerceAtLeast(1), ceil(high * k).toInt(), Bitmap.Config.ALPHA_8)
            Canvas(pic).drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG)); pic.setHasMipMap(true)
            // Les petits monuments sont un peu grandis, les grands un peu tasses.
            val z = 112f * (max(high, (hi - lo) * .8f) / 142f).pow(.42f) / max(high, (hi - lo) * .8f)
            return Shade(pic, (hi - lo) * z, high * z)
        }
    }
}
