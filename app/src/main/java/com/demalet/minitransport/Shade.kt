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
        /** Le jet d'eau n'a pas de contour a decouper : une colonne, et sa voile d'embruns qui s'eclaircit sous le vent. */
        private fun plume(): Shade {
            val k = TALL / 138f; val x0 = 9f; val pic = Bitmap.createBitmap((58f * k).toInt(), TALL.toInt(), Bitmap.Config.ALPHA_8); val c = Canvas(pic); c.scale(k, -k); c.translate(x0, -138f)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG)
            pen.shader = LinearGradient(0f, 90f, 44f, 40f, intArrayOf(0xD0000000.toInt(), 0x78000000, 0x30000000), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(Path().apply { moveTo(0f, 112f); cubicTo(0f, 132f, 6f, 138f, 11f, 136f); cubicTo(28f, 130f, 42f, 70f, 47f, 9f); cubicTo(41f, 14f, 38f, 4f, 32f, 12f); cubicTo(28f, 5f, 24f, 16f, 20f, 9f); cubicTo(16f, 40f, 8f, 70f, 1f, 78f); close() }, pen)
            pen.shader = null; pen.color = Color.BLACK
            c.drawPath(Path().apply { moveTo(-1.9f, 0f); cubicTo(-1.8f, 60f, -4f, 100f, -3.4f, 118f); cubicTo(-3f, 131f, 5f, 139f, 11f, 136f); cubicTo(15f, 133f, 10f, 120f, 7f, 108f); cubicTo(3.6f, 90f, 2f, 50f, 1.9f, 0f); close() }, pen)
            c.drawOval(-9f, -4f, 11f, 5f, pen); pic.setHasMipMap(true); val z = 112f / 138f; return Shade(pic, 58f * z, 138f * z)
        }
        private fun cut(i: Int, city: String): Shade {
            if (Landmarks.wet(city)) return plume()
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
