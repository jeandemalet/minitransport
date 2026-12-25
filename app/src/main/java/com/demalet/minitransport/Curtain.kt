package com.demalet.minitransport

import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils.blendARGB
import kotlin.math.hypot

/** Suite de l'ouverture : ses lignes rentrent, l'accueil apparait par les bords, et la station va se poser sur l'arret « Jouer ». */
class Curtain(c: Context, private val from: RectF, private val paper: Int, private val ink: Int, private val heart: Int, private val goal: () -> Pair<RectF, Int>?) : View(c) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    /** Les deux lignes, dans le carre de 108 de l'icone, chacune d'un bout a l'autre par la station. */
    private val red = PathMeasure(Path().apply { moveTo(25.5f, 69f); lineTo(34.5f, 69f); quadTo(38.5f, 69f, 41.5f, 66.5f); lineTo(66.5f, 41.5f); quadTo(69.5f, 39f, 73.5f, 39f); lineTo(82.5f, 39f) }, false)
    private val yellow = PathMeasure(Path().apply { moveTo(22f, 54f); lineTo(86f, 54f) }, false)
    private val part = Path()
    private val glide = PathInterpolator(.5f, 0f, .15f, 1f)
    private var t = 0f
    private val clock = android.animation.ValueAnimator.ofFloat(0f, LAST).apply { duration = LAST.toLong(); interpolator = null; addUpdateListener { t = it.animatedValue as Float; invalidate() }
        addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { onEnd?.let { onEnd = null; post(it) } } }) }
    var onDrawn: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    override fun onDraw(c: Canvas) {
        fun span(a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
        val u = from.width() / 108; val to = goal()
        val cut = span(0f, 190f).let { it * it }; val k = glide.getInterpolation(span(130f, 640f))
        val x = from.centerX() + ((to?.first?.centerX() ?: from.centerX()) - from.centerX()) * k; val y = from.centerY() + ((to?.first?.centerY() ?: from.centerY()) - from.centerY()) * k
        val end = to?.let { it.first.width() / 2 } ?: 0f; val r = 16 * u + (end - 16 * u) * k; val rim = 4.2f * u + (end * .17f - 4.2f * u) * k
        fill.color = paper; c.drawCircle(x, y, hypot(width.toFloat(), height.toFloat()) * (1 - k) + r * k, fill)
        if (cut < 1f) { c.save(); c.translate(from.left, from.top); c.scale(u, u); line.strokeWidth = 6.6f
            for ((m, hue) in listOf(red to 0xFFC4452F.toInt(), yellow to 0xFFE2AB3C.toInt())) { part.rewind(); m.getSegment(m.length * .5f * cut, m.length * (1 - .5f * cut), part, true); line.color = hue; c.drawPath(part, line) }
            c.restore() }
        if (r > 0f) { fill.color = ink; c.drawCircle(x, y, r, fill); fill.color = if (to == null) heart else blendARGB(heart, to.second, span(330f, 600f)); c.drawCircle(x, y, (r - rim).coerceAtLeast(0f), fill)
            if (to != null) span(420f, 640f).let { if (it > 0f) Picto.draw(c, Sign.PLAY, x, y, r * .92f * it, 0xFFF8F4EA.toInt()) } }
        // Le rideau est en place : l'ouverture du telephone peut partir, et la scene commencer.
        onDrawn?.let { onDrawn = null; post { it(); clock.start() } }
    }

    private companion object { const val LAST = 640f }
}
