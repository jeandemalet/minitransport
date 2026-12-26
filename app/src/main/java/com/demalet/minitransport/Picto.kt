package com.demalet.minitransport

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.demalet.minitransport.core.Gift
import com.demalet.minitransport.core.Trait
import com.demalet.minitransport.core.Feat
import com.demalet.minitransport.core.Water
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class Sign { WALL, PLAY, FILM, CAMERA, IRIS, LENS, TIMER, TINT, BUILD, ERASER, SPROUT, GEAR, HOME, CLOSE, UPDATE, CHECK, SOUND, BUZZ, PEN, AUTO, SUN, MOON, DICE, AGAIN, PAST, LOCK, STAR, DAY, LINE, TRAM, WAGON, HUB, BRIDGE, METRO, PLANE, TERMINAL, ROAD, FERRY, HIGHWAY, ROUND, LIGHT, TUNNEL, CAR, FREE, BULLET, PIER, CANAL, GONDOLA, VAPO, VAULT, CABLE, TAXI, MONO, BLIMP, BALLOON, KITE, TUK, CROWN, TIDE, STREAM, WIND, FROST, LOTUS, POSTER, SHARE, DAILY, FLAME, EYE, BIKE, LIFT, SLOPE, CAMEL, RAIN, PARTY, COW, CAT, PEAK, TRIO, LOOP, ALARM, STOPS }

fun sign(g: Gift) = when (g) {
    Gift.LIGNE -> Sign.LINE; Gift.TRAM -> Sign.TRAM; Gift.WAGON -> Sign.WAGON; Gift.PONT -> Sign.BRIDGE; Gift.POLE -> Sign.HUB; Gift.METRO -> Sign.METRO
    Gift.TERMINAL -> Sign.TERMINAL; Gift.AVION -> Sign.PLANE; Gift.FERRY -> Sign.FERRY
    Gift.ROUTE -> Sign.ROAD; Gift.AUTOROUTE -> Sign.HIGHWAY; Gift.ROND -> Sign.ROUND; Gift.FEU -> Sign.LIGHT; Gift.TUNNEL -> Sign.TUNNEL
    Gift.SHINKANSEN -> Sign.BULLET; Gift.CABLE -> Sign.CABLE
    Gift.TAXI -> Sign.TAXI; Gift.MONORAIL -> Sign.MONO; Gift.DIRIGEABLE -> Sign.BLIMP; Gift.MONTGOLFIERE -> Sign.BALLOON; Gift.CERFVOLANT -> Sign.KITE; Gift.TUKTUK -> Sign.TUK; Gift.PONTON -> Sign.PIER; Gift.VAPORETTO -> Sign.VAPO
}

fun sign(w: Water) = when (w) { Water.MAREE -> Sign.TIDE; Water.FLEUVE -> Sign.STREAM; Water.VENT -> Sign.WIND; Water.GEL -> Sign.FROST; Water.LOTUS -> Sign.LOTUS }
fun sign(t: Trait) = when (t) { Trait.VELO -> Sign.BIKE; Trait.LEVIS -> Sign.LIFT; Trait.PENTE -> Sign.SLOPE; Trait.NEIGE -> Sign.FROST; Trait.CARAVANE -> Sign.CAMEL; Trait.MOUSSON -> Sign.RAIN; Trait.TAXI -> Sign.TAXI; Trait.FETE -> Sign.PARTY; Trait.VACHE -> Sign.COW; Trait.CHAT -> Sign.CAT; Trait.POINTE -> Sign.PEAK }
fun sign(f: Feat) = when (f) { Feat.TRIO -> Sign.TRIO; Feat.LEGER -> Sign.WAGON; Feat.RONDE -> Sign.LOOP; Feat.TERRE -> Sign.PLANE; Feat.RUES -> Sign.HIGHWAY; Feat.FLUIDE -> Sign.LIGHT; Feat.RAMES -> Sign.VAPO; Feat.RIVES -> Sign.PIER; Feat.SEREIN, Feat.CALME, Feat.PAISIBLE -> Sign.ALARM }
/** Dans les villes d'eau, les memes ouvrages changent de nature. */
fun sign(g: Gift, canal: Boolean) = if (!canal) sign(g) else when (g) { Gift.ROUTE -> Sign.CANAL; Gift.AUTOROUTE -> Sign.VAULT; else -> sign(g) }
fun title(g: Gift, canal: Boolean) = if (!canal) g.title else when (g) { Gift.ROUTE -> "Canaux"; Gift.AUTOROUTE -> "Canal couvert"; Gift.ROND -> "Bassin"; else -> g.title }

/** Tous les pictogrammes du jeu et des menus, sur une meme grille de 24 : meme trait, memes angles, vides decoupes. */
object Picto {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
    private fun box(l: Float, t: Float, r: Float, b: Float, k: Float) = p.addRoundRect(l, t, r, b, k, k, Path.Direction.CW)
    private fun dot(x: Float, y: Float, r: Float) = p.addCircle(x, y, r, Path.Direction.CW)
    private fun wave(c: Canvas, y: Float) { for (i in 0..2) c.drawArc(-11.1f + i * 7.4f, y - 1.8f, -3.7f + i * 7.4f, y + 1.8f, if (i % 2 == 0) 180f else 0f, 180f, false, line) }
    private fun poly(vararg v: Float) { p.moveTo(v[0], v[1]); for (i in 2 until v.size step 2) p.lineTo(v[i], v[i + 1]); p.close() }

    /** Silhouette d'avion, nez vers la droite. */
    val PLANE = floatArrayOf(20f, 0f, 16f, -3f, 6f, -3.4f, -3f, -18f, -8f, -18f, -4f, -3.4f, -12f, -3f, -16f, -8f, -19f, -8f, -17f, 0f)

    // ---------------------------------------------------------------- vehicules : une seule silhouette, fondue puis percee
    private val shapes = HashMap<Sign, Path>()
    private fun one(body: Path.() -> Unit, holes: Path.() -> Unit): Path {
        val a = Path().apply(body); val b = Path().apply(holes); val out = Path()
        // Les morceaux se fondent un a un : aucun joint, aucun recouvrement.
        out.op(a, Path(), Path.Op.UNION); out.op(b, Path.Op.DIFFERENCE); return out
    }
    private fun Path.round(l: Float, t: Float, r: Float, b: Float, k: Float) = addRoundRect(l, t, r, b, k, k, Path.Direction.CW)
    private fun Path.wheel(x: Float, y: Float, r: Float) = addCircle(x, y, r, Path.Direction.CW)
    private fun Path.shape(vararg v: Float) { moveTo(v[0], v[1]); for (i in 2 until v.size step 2) lineTo(v[i], v[i + 1]); close() }
    private fun vehicle(s: Sign) = shapes.getOrPut(s) { when (s) {
        // Locomotive a vapeur : le toit deborde, la chaudiere porte dome et cheminee, le chasse-pierres ferme l'avant.
        Sign.TRAM -> one({
            moveTo(-11.2f, 5.4f); lineTo(-11.2f, -7.4f); lineTo(-12.2f, -7.4f); lineTo(-12.2f, -8.6f); quadTo(-7f, -11.4f, -1.4f, -8.6f); lineTo(-1.4f, -7.4f); lineTo(-2.4f, -7.4f); lineTo(-2.4f, -3.6f)
            lineTo(-.4f, -3.6f); quadTo(-.2f, -6.2f, 1.6f, -6.2f); quadTo(3.4f, -6.2f, 3.6f, -3.6f); lineTo(5.2f, -3.6f); lineTo(4.4f, -9.8f); lineTo(9.4f, -9.8f); lineTo(8.6f, -3.6f)
            quadTo(11.4f, -3.2f, 11.4f, -.2f); lineTo(11.4f, 3.4f); lineTo(12.4f, 8.6f); lineTo(9.6f, 8.6f); lineTo(7.4f, 5.4f); close()
            wheel(-6.8f, 6.2f, 3.9f); wheel(1.4f, 6.2f, 3.9f); wheel(7.4f, 7.5f, 2.6f)
        }, { round(-9f, -6.2f, -4.6f, -1.8f, .8f); wheel(-6.8f, 6.2f, 1.4f); wheel(1.4f, 6.2f, 1.4f); wheel(7.4f, 7.5f, .9f) })
        // Voiture de voyageurs : toit a lanterneau qui deborde, fenetres, deux bogies et un attelage a chaque bout.
        Sign.WAGON -> one({
            shape(-10.8f, 4.4f, -10.8f, -4.8f, -11.8f, -4.8f, -11.8f, -6.6f, -9.4f, -7.8f, -7.6f, -7.8f, -7.6f, -9.8f, 7.6f, -9.8f, 7.6f, -7.8f, 9.4f, -7.8f, 11.8f, -6.6f, 11.8f, -4.8f, 10.8f, -4.8f, 10.8f, 4.4f)
            round(-12.8f, 1.8f, 12.8f, 4.4f, .8f); for (s in intArrayOf(-1, 1)) { shape(s * 9.6f, 4f, s * 8.6f, 6.6f, s * 3f, 6.6f, s * 2f, 4f); wheel(s * 8f, 6.6f, 2.3f); wheel(s * 3.6f, 6.6f, 2.3f) }
        }, { for (i in 0..3) round(-8.9f + i * 4.7f, -4.2f, -5.3f + i * 4.7f, -.2f, .5f); for (x in floatArrayOf(-8f, -3.6f, 3.6f, 8f)) wheel(x, 6.6f, .8f) })
        // Ferry : etrave elancee, deux ponts et la cheminee d'un seul tenant.
        Sign.FERRY -> one({
            moveTo(-11.6f, 1f); lineTo(-7.4f, 1f); lineTo(-7.4f, -3.8f); lineTo(-3.8f, -3.8f); lineTo(-3.8f, -9.6f); lineTo(.4f, -9.6f); lineTo(.4f, -3.8f); lineTo(4f, -3.8f); quadTo(6.2f, -3.6f, 6.6f, 1f); lineTo(12.4f, 0f)
            quadTo(11f, 6f, 7.6f, 8.8f); lineTo(-8.6f, 8.8f); quadTo(-11f, 6f, -11.6f, 1f); close()
        }, { for (i in 0..3) wheel(-5f + i * 3.1f, -1f, 1f); round(-3.8f, -7.4f, .4f, -6.2f, 0f) })
        // Taxi : berline ronde, sa lanterne sur le toit.
        Sign.TAXI -> one({
            moveTo(-12f, 5.6f); lineTo(-12f, .6f); quadTo(-11.6f, -1.6f, -8.2f, -1.8f); lineTo(-5.4f, -6.4f); quadTo(-4.8f, -7.2f, -3.6f, -7.2f); lineTo(3.2f, -7.2f); quadTo(4.4f, -7.2f, 5.2f, -6.2f); lineTo(8.2f, -1.8f); quadTo(12f, -1.4f, 12f, 1.4f); lineTo(12f, 5.6f); close()
            round(-3.2f, -10.6f, 3.2f, -6.8f, .9f); wheel(-6.6f, 5.8f, 3.1f); wheel(6.6f, 5.8f, 3.1f)
        }, { shape(-5.8f, -1.8f, -3.4f, -5.4f, -.8f, -5.4f, -.8f, -1.8f); shape(.8f, -1.8f, .8f, -5.4f, 3.2f, -5.4f, 5.8f, -1.8f); wheel(-6.6f, 5.8f, 1.2f); wheel(6.6f, 5.8f, 1.2f) })
        // Monorail : une rame a nez rond, a cheval sur sa poutre et son pilier.
        Sign.MONO -> one({
            moveTo(-12.4f, 1.8f); lineTo(-12.4f, -8.6f); lineTo(3.4f, -8.6f); quadTo(12.4f, -8f, 12.4f, 1.8f); close(); round(-12.4f, 3.6f, 12.4f, 6.4f, .4f); shape(-2.2f, 6f, 2.2f, 6f, 3.4f, 11.4f, -3.4f, 11.4f)
        }, { for (i in 0..2) round(-10.4f + i * 4.4f, -6f, -7.2f + i * 4.4f, -2.2f, .5f); shape(4f, -6f, 6f, -5.6f, 8.8f, -2.2f, 4f, -2.2f) })
        // Dirigeable : l'enveloppe, l'empennage et la nacelle.
        Sign.BLIMP -> one({
            moveTo(-12f, -1.6f); quadTo(-6f, -8.4f, 2.4f, -8.4f); quadTo(12.4f, -7.6f, 12.4f, -1.6f); quadTo(12.4f, 4.4f, 2.4f, 5.2f); quadTo(-6f, 5.2f, -12f, -1.6f); close()
            shape(-12.6f, -8f, -8.6f, -8f, -5f, -3f, -9f, -1.6f); shape(-12.6f, 4.8f, -8.6f, 4.8f, -5f, -.2f, -9f, -1.6f); shape(-2.6f, 4f, 6.2f, 4f, 4.8f, 9f, -1.2f, 9f)
        }, { for (i in 0..1) round(-.4f + i * 2.8f, 5.8f, 1.4f + i * 2.8f, 7.4f, .3f); round(-6f, -2.3f, 9.6f, -.9f, .4f) })
        // Montgolfiere : un ballon a trois fuseaux et sa nacelle.
        Sign.BALLOON -> one({
            moveTo(0f, -12f); cubicTo(6.4f, -12f, 9.6f, -7.6f, 9.6f, -3.6f); cubicTo(9.6f, 1f, 5.4f, 3.4f, 3.2f, 6f); lineTo(-3.2f, 6f); cubicTo(-5.4f, 3.4f, -9.6f, 1f, -9.6f, -3.6f); cubicTo(-9.6f, -7.6f, -6.4f, -12f, 0f, -12f); close(); round(-3.2f, 7.4f, 3.2f, 12f, .9f)
        }, { moveTo(-2f, -10.6f); quadTo(-6.4f, -3f, -2.6f, 4.4f); lineTo(-1.5f, 4.4f); quadTo(-4.4f, -3f, -.7f, -10.6f); close(); moveTo(2f, -10.6f); quadTo(6.4f, -3f, 2.6f, 4.4f); lineTo(1.5f, 4.4f); quadTo(4.4f, -3f, .7f, -10.6f); close() })
        // Cerf-volant : le losange, ses baguettes, sa queue a noeuds.
        Sign.KITE -> one({
            shape(5.4f, -12f, 11.4f, -1.8f, -3.4f, 5.4f, -5.4f, -6f); shape(-4.6f, 4.4f, -2.8f, 5.6f, -7.4f, 9.4f, -11f, 9.4f, -11f, 7.8f, -8f, 7.8f); shape(-9.4f, 4.4f, -5.6f, 7.6f, -4.4f, 11.8f, -8.2f, 9.2f)
        }, { shape(4.6f, -10.4f, 5.6f, -10.2f, -2.4f, 3.6f, -3f, 3f); shape(-4.4f, -5.6f, -4.1f, -4.6f, 9.6f, -1.6f, 9.8f, -2.6f) })
        // Tuk-tuk : l'auvent sur ses montants, le tablier incline, trois roues.
        Sign.TUK -> one({
            moveTo(-11.4f, -9.4f); lineTo(6f, -9.4f); quadTo(8.4f, -9.2f, 9f, -6.6f); lineTo(7.4f, -6.6f); lineTo(10.4f, 1f); quadTo(12f, 2f, 12f, 5f); lineTo(-11.4f, 5f); close(); wheel(-6.4f, 5.8f, 3.2f); wheel(8.4f, 6.2f, 2.8f)
        }, { shape(-9.4f, -6.6f, -1f, -6.6f, -1f, -.4f, -9.4f, -.4f); shape(.8f, -6.6f, 5.6f, -6.6f, 8f, -.4f, 4.4f, -.4f, 3.2f, 2.6f, .8f, 2.6f); wheel(-6.4f, 5.8f, 1.2f); wheel(8.4f, 6.2f, 1f) })
        // Porte-conteneurs : chateau, pile et coque fondus ; de fins joints separent les conteneurs.
        else -> one({
            moveTo(-11.4f, 2.4f); lineTo(-11.4f, -9.6f); lineTo(-6.8f, -9.6f); lineTo(-6.8f, -6.4f); lineTo(4.6f, -6.4f); lineTo(4.6f, -2f); lineTo(9.4f, -2f); lineTo(9.4f, 2.4f); lineTo(12.4f, 2.4f); quadTo(11.4f, 7.6f, 8.4f, 9.6f); lineTo(-9.6f, 9.6f); quadTo(-11.6f, 7f, -11.4f, 2.4f); close()
        }, { round(-10f, -7.8f, -8.2f, -6f, .3f); for (x in floatArrayOf(-6.9f, -1.3f, 4.1f)) round(x, if (x > 4f) -2.1f else -6.5f, x + .9f, 2f, 0f); round(-6.9f, -2.4f, 4.7f, -1.5f, 0f); round(-6.9f, 1.6f, 9.4f, 2.5f, 0f) })
    } }

    /** Un jour du calendrier : rond, triangle, carre ou etoile selon les etoiles gagnees, dans un filet du fond. */
    fun station(c: Canvas, n: Int, x: Float, y: Float, r: Float, color: Int, paper: Int) {
        c.save(); c.translate(x, y)
        for (k in 0..1) { val q = r * (if (k == 0) 1.32f else 1f); fill.color = if (k == 0) paper else color; p.rewind(); p.fillType = Path.FillType.WINDING
            when (n) {
                0 -> p.addCircle(0f, 0f, q * .86f, Path.Direction.CW)
                1 -> { val h = q * (if (k == 0) 1.1f else 1.06f); poly(0f, -h, h * .98f, h * .74f, -h * .98f, h * .74f) }
                2 -> p.addRect(-q * .82f, -q * .82f, q * .82f, q * .82f, Path.Direction.CW)
                else -> for (i in 0..9) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val z = q * (if (i % 2 == 0) 1.24f else .56f); if (i == 0) p.moveTo(cos(a) * z, sin(a) * z) else p.lineTo(cos(a) * z, sin(a) * z) }
            }
            p.close(); c.drawPath(p, fill) }
        c.restore()
    }

    /** size : cote de la grille en pixels. */
    /** Insigne d'un exploit : la facilite dans son disque, barree s'il faut s'en passer. */
    fun badge(c: Canvas, f: Feat, x: Float, y: Float, size: Float, disc: Int, ink: Int) {
        fill.color = disc; c.drawCircle(x, y, size / 2, fill); draw(c, sign(f), x, y, size * .66f, ink); if (!f.bare) return
        val d = size * .3f; line.strokeWidth = size * .125f; line.color = disc; c.drawLine(x - d, y - d, x + d, y + d, line)
        line.strokeWidth = size * .058f; line.color = ink; c.drawLine(x - d, y - d, x + d, y + d, line); line.strokeWidth = 2.2f
    }
    fun draw(c: Canvas, s: Sign, x: Float, y: Float, size: Float, color: Int) {
        fill.color = color; line.color = color
        p.rewind(); p.fillType = Path.FillType.EVEN_ODD
        c.save(); c.translate(x, y); c.scale(size / 24f, size / 24f)
        when (s) {
            Sign.TRAM, Sign.WAGON, Sign.FERRY, Sign.TAXI, Sign.MONO, Sign.BLIMP, Sign.BALLOON, Sign.KITE, Sign.TUK -> c.drawPath(vehicle(s), fill)
            // Autoroute : deux voies qui filent, doubles chevrons.
            Sign.HIGHWAY -> { c.drawLine(-10f, 10f, -5f, -10f, line); c.drawLine(10f, 10f, 5f, -10f, line); for (y in intArrayOf(-5, 2)) { c.drawLine(-3f, y + 3f, 0f, y.toFloat(), line); c.drawLine(3f, y + 3f, 0f, y.toFloat(), line) } }
            Sign.ROUND -> { for (i in 0..2) { c.save(); c.rotate(i * 120f); c.drawArc(-8.6f, -8.6f, 8.6f, 8.6f, -80f, 78f, false, line); poly(5.2f, -1.4f, 12f, -1.4f, 8.6f, 3.4f); c.drawPath(p, fill); p.rewind(); c.restore() }; dot(0f, 0f, 3f) }
            // Shinkansen de profil : long nez effile, bandeau de fenetres, voie.
            Sign.BULLET -> { p.moveTo(-12f, -5.6f); p.lineTo(-1f, -5.6f); p.quadTo(5.6f, -5.2f, 9f, -.6f); p.quadTo(12.4f, 2.4f, 12f, 4.6f); p.lineTo(-12f, 4.6f); p.close(); for (i in 0..2) box(-10.4f + i * 3.8f, -3f, -7.8f + i * 3.8f, -.4f, .5f); poly(1.6f, -3.2f, 4.6f, -.4f, 1.6f, -.4f); c.drawLine(-11f, 8.4f, 11f, 8.4f, line) }
            // Cabine suspendue a son cable.
            Sign.CABLE -> { c.drawLine(-11f, -7f, 11f, -10.4f, line); c.drawLine(0f, -8.6f, 0f, -3f, line); box(-8f, -3.4f, 8f, 9.6f, 2.8f); box(-5.8f, -.8f, -.9f, 3.8f, .8f); box(.9f, -.8f, 5.8f, 3.8f, .8f) }
            Sign.FREE -> { c.drawCircle(-5.2f, 0f, 4.8f, line); c.drawCircle(5.2f, 0f, 4.8f, line) }
            // Aerogare : un toit en aile, trois portes, la tour.
            Sign.TERMINAL -> { poly(-11.5f, 1f, 6f, -4.4f, 6f, 9f, -11.5f, 9f); for (i in 0..2) box(-9.4f + i * 5f, 4f, -6.4f + i * 5f, 9f, .4f); box(8f, -4f, 11f, 9f, .4f); poly(6.6f, -10f, 12.4f, -10f, 11.2f, -4f, 7.8f, -4f); box(6f, 6.4f, 8f, 9f, 0f) }
            Sign.LIGHT -> { box(-5f, -11f, 5f, 8f, 3f); dot(0f, -6.4f, 2.3f); dot(0f, -.8f, 2.3f); dot(0f, 4.6f, 2.3f); c.drawLine(0f, 8.4f, 0f, 11f, line) }
            // Tunnel : une voute sombre dans la colline.
            Sign.TUNNEL -> { p.moveTo(-12f, 9f); p.quadTo(-8f, -10f, 0f, -10f); p.quadTo(8f, -10f, 12f, 9f); p.close(); p.moveTo(-5.4f, 9f); p.lineTo(-5.4f, 2f); p.arcTo(-5.4f, -3.4f, 5.4f, 7.4f, 180f, 180f, false); p.lineTo(5.4f, 9f); p.close(); box(-.8f, 3f, .8f, 6f, .3f) }
            // Ecluse vue d'en haut : deux quais, deux portes en chevron.
            // Ponton : son auvent sur deux pieux, et l'eau dessous.
            Sign.PIER -> { poly(-12f, -4.6f, -9f, -10f, 9f, -10f, 12f, -4.6f); box(-9.6f, -4.8f, -7f, 8f, .4f); box(7f, -4.8f, 9.6f, 8f, .4f); box(-12f, 2.6f, 12f, 5.8f, .8f); dot(-2.6f, -1.2f, 2f); dot(3.2f, -1.2f, 2f); wave(c, 10f) }
            // Canal vu d'en haut : deux berges, l'eau entre elles. Peniche : coque pointue et ses cales.
            Sign.CANAL -> { box(-11f, -10f, 11f, -6.8f, .6f); box(-11f, 6.8f, 11f, 10f, .6f); for (y in floatArrayOf(-2.6f, 2.6f)) { c.drawArc(-10f, y - 2f, -3.3f, y + 2f, 180f, 180f, false, line); c.drawArc(-3.3f, y - 2f, 3.3f, y + 2f, 0f, 180f, false, line); c.drawArc(3.3f, y - 2f, 10f, y + 2f, 180f, 180f, false, line) } }
            // Gondole : proue relevee et ferree, felze au milieu.
            Sign.GONDOLA -> { p.moveTo(-12.6f, -8.4f); p.lineTo(-9.8f, -8.4f); p.quadTo(-9.6f, .2f, -3f, .8f); p.lineTo(4f, .8f); p.quadTo(9.6f, .2f, 10.6f, -5.6f); p.lineTo(12.6f, -5.2f); p.quadTo(11.8f, 6.4f, 3f, 6.4f); p.lineTo(-3.4f, 6.4f); p.quadTo(-12f, 6f, -12.6f, -8.4f); p.close(); box(-3f, -4.6f, 3.4f, .4f, 1.4f); wave(c, 10.4f) }
            // Vaporetto : un pont, une cabine vitree, une cheminee.
            Sign.VAPO -> { p.moveTo(-12f, 1.4f); p.lineTo(12.4f, 1.4f); p.quadTo(11.4f, 7.2f, 7f, 7.2f); p.lineTo(-8.6f, 7.2f); p.quadTo(-11.6f, 6.6f, -12f, 1.4f); p.close(); box(-10f, -6f, 7.4f, .4f, 1f); for (i in 0..2) box(-8f + i * 4.8f, -4.2f, -4.8f + i * 4.8f, -1.2f, .4f); box(-11f, -8.4f, 8.6f, -6.8f, .6f); box(1.4f, -11.6f, 4.6f, -9f, .4f); wave(c, 10.6f) }
            // Canal couvert : une voute de pierre, l'eau qui y entre.
            Sign.VAULT -> { p.moveTo(-12f, 8f); p.lineTo(-12f, -2f); p.quadTo(-12f, -11f, 0f, -11f); p.quadTo(12f, -11f, 12f, -2f); p.lineTo(12f, 8f); p.lineTo(8f, 8f); p.lineTo(8f, -.6f); p.quadTo(8f, -6.6f, 0f, -6.6f); p.quadTo(-8f, -6.6f, -8f, -.6f); p.lineTo(-8f, 8f); p.close(); for (y in floatArrayOf(2f, 6.8f)) { c.drawArc(-5.4f, y - 1.8f, 0f, y + 1.8f, 180f, 180f, false, line); c.drawArc(0f, y - 1.8f, 5.4f, y + 1.8f, 0f, 180f, false, line) } }
            // Maree : l'eau et la fleche qui la fait monter et descendre.
            Sign.TIDE -> { c.drawLine(0f, -10.6f, 0f, 1.4f, line); c.drawLine(-3.6f, -7f, 0f, -10.6f, line); c.drawLine(3.6f, -7f, 0f, -10.6f, line); c.drawLine(-3.6f, -2.2f, 0f, 1.4f, line); c.drawLine(3.6f, -2.2f, 0f, 1.4f, line); wave(c, 5.4f); wave(c, 10.2f) }
            // Fleuve : trois chevrons entre deux berges.
            Sign.STREAM -> { box(-11f, -10f, 11f, -7.2f, .6f); box(-11f, 7.2f, 11f, 10f, .6f); for (x in floatArrayOf(-7.4f, -.6f, 6.2f)) { c.drawLine(x - 2f, -4f, x + 2f, 0f, line); c.drawLine(x - 2f, 4f, x + 2f, 0f, line) } }
            // Vent : trois souffles, le plus long file vers la droite.
            Sign.WIND -> { c.drawLine(-11f, 0f, 10.6f, 0f, line); c.drawLine(6.6f, -4f, 10.6f, 0f, line); c.drawLine(6.6f, 4f, 10.6f, 0f, line); c.drawLine(-8f, -6.4f, 2.4f, -6.4f, line); c.drawLine(-6f, 6.4f, 2.4f, 6.4f, line) }
            Sign.FROST -> for (i in 0..5) { c.save(); c.rotate(i * 60f); c.drawLine(0f, 0f, 0f, -10.6f, line); c.drawLine(0f, -6.6f, -2.9f, -9.2f, line); c.drawLine(0f, -6.6f, 2.9f, -9.2f, line); c.restore() }
            // Nenuphar : une feuille echancree et sa fleur.
            Sign.LOTUS -> { p.arcTo(-11.4f, -5f, 7f, 10.4f, -20f, 310f, true); p.lineTo(-2.2f, 2.7f); p.close(); for (i in 0..4) { val a = i * 1.2566f - 1.57f; dot(7f + 2.9f * cos(a), -6.6f + 2.9f * sin(a), 1.7f) } }
            // Velo : deux roues, le cadre, la selle et le guidon.
            Sign.BIKE -> { c.drawCircle(-6.8f, 4.2f, 4.4f, line); c.drawCircle(6.8f, 4.2f, 4.4f, line); c.drawLine(-6.8f, 4.2f, -2.6f, -3.4f, line); c.drawLine(-2.6f, -3.4f, 4.6f, -3.4f, line); c.drawLine(4.6f, -3.4f, 0f, 4.2f, line); c.drawLine(0f, 4.2f, -6.8f, 4.2f, line); c.drawLine(-3.4f, -5f, 0f, 4.2f, line); c.drawLine(-5.6f, -6f, -1.4f, -6f, line); c.drawLine(6.8f, 4.2f, 3.6f, -7.4f, line); c.drawLine(3.6f, -7.4f, 7f, -7.4f, line) }
            // Pont ouvert : ses deux volees dressees au-dessus de l'eau.
            Sign.LIFT -> { for (e in intArrayOf(-1, 1)) { poly(e * 12f, 2f, e * 7.4f, 2f, e * 7.4f, 7f, e * 12f, 7f); c.drawLine(e * 8.6f, 1.6f, e * 3.2f, -9.4f, line) }; wave(c, 10.4f) }
            // Rue en lacets sur une colline.
            Sign.SLOPE -> { p.moveTo(-12f, 10f); p.quadTo(-6.4f, -10.6f, 0f, -10.6f); p.quadTo(6.4f, -10.6f, 12f, 10f); p.close(); poly(-6.8f, 10f, .6f, 5f, -4.2f, .6f, .2f, -6.6f, 2.4f, -5.8f, -.6f, 0f, 5.2f, 5.2f, -2.4f, 10f) }
            // Chameau de profil, sa bosse et son cou.
            Sign.CAMEL -> { p.moveTo(-10.4f, 1.6f); p.quadTo(-10.6f, -3.4f, -6.6f, -3.8f); p.quadTo(-2.6f, -13f, 1.4f, -3.8f); p.quadTo(5.8f, -2.4f, 6f, -8.6f); p.quadTo(6.4f, -11.2f, 8.8f, -11f); p.lineTo(12.4f, -9.4f); p.lineTo(12f, -7.2f); p.lineTo(9f, -6.8f); p.quadTo(9.4f, 1.6f, 5f, 2.6f); p.lineTo(-9.8f, 2.6f); p.close(); for (x in floatArrayOf(-9.6f, -6f, 1f, 4f)) { p.addRect(x, 2.6f, x + 1.9f, 11f, Path.Direction.CW) } }
            // Nuage et trois gouttes.
            Sign.RAIN -> { p.moveTo(-7.4f, 2.4f); p.cubicTo(-13f, 2.2f, -12.6f, -5f, -7.2f, -4.8f); p.cubicTo(-6.6f, -11.6f, 3f, -12.4f, 4.6f, -6.2f); p.cubicTo(12.6f, -7f, 13f, 2.4f, 7f, 2.4f); p.close(); for (i in -1..1) c.drawLine(i * 5f + .6f, 6f, i * 5f - 1f, 10.4f, line) }
            // Guirlande de fanions.
            Sign.PARTY -> { c.drawArc(-13f, -24f, 13f, .4f, 25f, 130f, false, line); poly(-10.4f, -4f, -5.2f, -1.2f, -9.4f, 5f); poly(-2.8f, .2f, 2.8f, .2f, 0f, 7f); poly(10.4f, -4f, 5.2f, -1.2f, 9.4f, 5f); dot(-5.6f, 9.4f, 1.2f); dot(5.6f, 9.4f, 1.2f) }
            // Tete de vache : cornes, oreilles, mufle.
            Sign.COW -> { p.moveTo(-5.2f, -5.4f); p.lineTo(5.2f, -5.4f); p.lineTo(4.6f, 4f); p.quadTo(4.8f, 10.4f, 0f, 10.4f); p.quadTo(-4.8f, 10.4f, -4.6f, 4f); p.close(); poly(-6.2f, -4.6f, -12f, -4.4f, -8.8f, -.6f, -5.9f, -1f); poly(6.2f, -4.6f, 12f, -4.4f, 8.8f, -.6f, 5.9f, -1f); dot(-2.4f, -1.2f, 1.1f); dot(2.4f, -1.2f, 1.1f); dot(-1.8f, 6.8f, .9f); dot(1.8f, 6.8f, .9f)
                for (e in intArrayOf(-1, 1)) { c.drawLine(e * 4.2f, -7.4f, e * 7.2f, -8.4f, line); c.drawLine(e * 7.2f, -8.4f, e * 7f, -11f, line) } }
            // Tete de chat.
            Sign.CAT -> { p.moveTo(-9f, -10.4f); p.lineTo(-3.6f, -6.8f); p.lineTo(3.6f, -6.8f); p.lineTo(9f, -10.4f); p.lineTo(9.4f, .6f); p.quadTo(9.2f, 9.4f, 0f, 9.4f); p.quadTo(-9.2f, 9.4f, -9.4f, .6f); p.close(); dot(-3.9f, .2f, 1.5f); dot(3.9f, .2f, 1.5f); poly(-1.5f, 3.4f, 1.5f, 3.4f, 0f, 5.2f) }
            // Reveil : l'heure de pointe.
            Sign.PEAK -> { c.drawCircle(0f, 1.4f, 8.2f, line); c.drawLine(0f, -3f, 0f, 1.4f, line); c.drawLine(0f, 1.4f, 3f, 3.2f, line); c.drawLine(-10f, -6.6f, -6.4f, -10.2f, line); c.drawLine(10f, -6.6f, 6.4f, -10.2f, line) }
            // Voiture de face.
            Sign.CAR -> { poly(-6.4f, -8f, 6.4f, -8f, 9f, -1.4f, -9f, -1.4f); poly(-4.6f, -5.8f, 4.6f, -5.8f, 5.9f, -2.2f, -5.9f, -2.2f); box(-10f, -1.4f, 10f, 6.4f, 2f); dot(-6.2f, 2.2f, 1.7f); dot(6.2f, 2.2f, 1.7f); box(-9f, 6.4f, -5f, 9.6f, 1f); box(5f, 6.4f, 9f, 9.6f, 1f) }
            Sign.PLANE -> { c.rotate(-45f); for (i in 0 until 20) { val j = if (i < 10) i else 19 - i; val a = PLANE[2 * j] * .58f; val b = PLANE[2 * j + 1] * .58f * if (i < 10) 1 else -1; if (i == 0) p.moveTo(a, b) else p.lineTo(a, b) }; p.close() }
            Sign.METRO -> { c.drawCircle(0f, 0f, 9.6f, line); c.drawCircle(0f, 0f, 4.6f, line) }
            Sign.HUB -> { c.drawCircle(0f, 0f, 9.6f, line); dot(0f, 0f, 5.4f) }
            Sign.BRIDGE -> { c.drawLine(-11f, -3f, 11f, -3f, line); c.drawArc(-8f, 0f, 8f, 16f, 180f, 180f, false, line); c.drawLine(-11f, -3f, -11f, 8f, line); c.drawLine(11f, -3f, 11f, 8f, line) }
            // Route en perspective, ligne blanche decoupee.
            Sign.ROAD -> { poly(-4.4f, -10f, 4.4f, -10f, 10f, 10f, -10f, 10f); box(-.9f, -7.6f, .9f, -4.4f, .3f); box(-1.1f, -1.8f, 1.1f, 1.8f, .3f); box(-1.4f, 4.6f, 1.4f, 8.4f, .3f) }
            Sign.LINE -> dot(0f, 0f, 10f)
            // Plan de ligne : trois arrets l'un sous l'autre, leur nom a cote.
            Sign.STOPS -> { c.drawLine(-7f, -8f, -7f, 8f, line); for (i in -1..1) { dot(-7f, i * 8f, 3.4f); c.drawLine(.4f, i * 8f, if (i == 0) 7f else 10f, i * 8f, line) } }
            // Un trois ; une ligne qui tourne en rond avec ses arrets ; une station cernee par son alerte.
            Sign.TRIO -> { line.strokeWidth = 3.8f; c.drawArc(-5.4f, -10.4f, 4.6f, -.4f, 205f, 245f, false, line); c.drawArc(-6.6f, -.6f, 5.4f, 11.2f, -90f, 245f, false, line); c.drawLine(-1.6f, -.5f, -.4f, -.5f, line); line.strokeWidth = 2.2f }
            Sign.LOOP -> { c.drawCircle(0f, 0f, 8.8f, line); for (i in 0..2) { val a = (i * 120 - 90) * PI.toFloat() / 180; dot(8.8f * cos(a), 8.8f * sin(a), 3f) } }
            Sign.ALARM -> { dot(0f, 0f, 5.6f); line.strokeWidth = 2.8f; c.drawArc(-10.2f, -10.2f, 10.2f, 10.2f, -90f, 285f, false, line); line.strokeWidth = 2.2f }
            // Eau et electricite.
            // Commandes.
            Sign.PLAY -> poly(-6f, -8.5f, 9f, 0f, -6f, 8.5f)
            Sign.CLOSE -> { c.drawLine(-6.5f, -6.5f, 6.5f, 6.5f, line); c.drawLine(6.5f, -6.5f, -6.5f, 6.5f, line) }
            Sign.CHECK -> { c.drawLine(-7.5f, .5f, -2.5f, 5.5f, line); c.drawLine(-2.5f, 5.5f, 7.5f, -5.5f, line) }
            Sign.UPDATE -> { c.drawLine(0f, -9f, 0f, 4f, line); c.drawLine(-5f, -1f, 0f, 4f, line); c.drawLine(5f, -1f, 0f, 4f, line); c.drawLine(-8f, 9f, 8f, 9f, line) }
            Sign.HOME -> { poly(0f, -10f, 11f, -.5f, 8f, -.5f, 8f, 9f, -8f, 9f, -8f, -.5f, -11f, -.5f); box(-2.4f, 2.6f, 2.4f, 9f, .4f) }
            Sign.GEAR -> {
                for (i in 0 until 32) {
                    val a = (i + .5f) * 2 * PI.toFloat() / 32; val r = if (i % 4 < 2) 10.4f else 7.6f
                    if (i == 0) p.moveTo(cos(a) * r, sin(a) * r) else p.lineTo(cos(a) * r, sin(a) * r)
                }
                p.close(); dot(0f, 0f, 3.6f)
            }
            Sign.AGAIN -> { c.drawArc(-8f, -8f, 8f, 8f, -50f, 290f, false, line); poly(1.4f, -10.6f, 9.4f, -8.6f, 3.6f, -2.6f) }
            // Remonter le temps : une horloge que sa fleche entoure a rebours.
            Sign.PAST -> { c.drawArc(-9f, -9f, 9f, 9f, -128f, 298f, false, line); poly(-1.8f, -11.8f, -10.4f, -9.4f, -4.2f, -3.2f); c.drawLine(0f, -4.8f, 0f, .4f, line); c.drawLine(0f, .4f, 3.8f, 2.8f, line) }
            Sign.DICE -> { box(-9f, -9f, 9f, 9f, 4f); for (i in -1..1) dot(i * 4.6f, i * 4.6f, 1.7f); dot(4.6f, -4.6f, 1.7f); dot(-4.6f, 4.6f, 1.7f) }
            // Reglages et etats.
            Sign.SOUND -> { poly(-10f, -3.5f, -6f, -3.5f, 0f, -8.5f, 0f, 8.5f, -6f, 3.5f, -10f, 3.5f); c.drawArc(-4f, -4.5f, 5f, 4.5f, -45f, 90f, false, line); c.drawArc(-7f, -9f, 10f, 9f, -45f, 90f, false, line) }
            Sign.BUZZ -> { box(-4.5f, -9f, 4.5f, 9f, 2f); box(-2.3f, -6.4f, 2.3f, 4.4f, .6f); for (k in intArrayOf(-1, 1)) { c.drawLine(k * 7.6f, -4f, k * 7.6f, 4f, line); c.drawLine(k * 10.8f, -2f, k * 10.8f, 2f, line) } }
            // Un telephone, une ligne et ses deux arrets a l'ecran.
            Sign.WALL -> { box(-7f, -11.4f, 7f, 11.4f, 3f); box(-4.8f, -8.8f, 4.8f, 8.8f, 1f); c.drawLine(-2f, 4.4f, -2f, 0f, line); c.drawLine(-2f, 0f, 2f, -4.2f, line); dot(-2f, 4.6f, 2.3f); dot(2f, -4.4f, 2.3f) }
            // Oeil : une amande, l'iris, un reflet.
            Sign.EYE -> { p.moveTo(-12f, 0f); p.quadTo(-6f, -8.4f, 0f, -8.4f); p.quadTo(6f, -8.4f, 12f, 0f); p.quadTo(6f, 8.4f, 0f, 8.4f); p.quadTo(-6f, 8.4f, -12f, 0f); p.close(); dot(0f, 0f, 5.4f); dot(0f, 0f, 2.6f) }
            Sign.PEN -> { c.rotate(45f); poly(-2.6f, -10f, 2.6f, -10f, 2.6f, 4f, 0f, 10f, -2.6f, 4f); box(-2.6f, -7.4f, 2.6f, -5.8f, 0f) }
            Sign.AUTO -> { c.drawCircle(0f, 0f, 8.6f, line); p.addArc(-8.6f, -8.6f, 8.6f, 8.6f, 90f, 180f) }
            Sign.SUN -> { dot(0f, 0f, 4.6f); for (i in 0..7) { val a = i * PI.toFloat() / 4; c.drawLine(cos(a) * 7.8f, sin(a) * 7.8f, cos(a) * 10.2f, sin(a) * 10.2f, line) } }
            Sign.MOON -> { p.addArc(-9f, -9f, 9f, 9f, 40f, 250f); p.arcTo(-4.6f, -11.4f, 10.6f, 3.8f, 230f, -160f, false); p.close() }
            Sign.LOCK -> { box(-7f, -1f, 7f, 9.6f, 2.2f); dot(0f, 4.2f, 1.7f); c.drawArc(-4.4f, -9f, 4.4f, 1f, 180f, 180f, false, line); c.drawLine(-4.4f, -4f, -4.4f, -1f, line); c.drawLine(4.4f, -4f, 4.4f, -1f, line) }
            // Flamme : une langue haute, une petite a cote, et le coeur evide.
            Sign.FLAME -> { p.moveTo(1.2f, -12f); p.cubicTo(2.2f, -7.2f, 9f, -3.6f, 9f, 3.4f); p.cubicTo(9f, 8.4f, 5f, 11.6f, 0f, 11.6f); p.cubicTo(-5f, 11.6f, -9f, 8.4f, -9f, 3.4f); p.cubicTo(-9f, -.2f, -7.4f, -3f, -5.2f, -5f); p.cubicTo(-5f, -2.8f, -4f, -1.4f, -2.6f, -.6f); p.cubicTo(-3f, -5f, -1.6f, -9.4f, 1.2f, -12f); p.close()
                p.moveTo(.4f, 2f); p.cubicTo(1.2f, 4f, 3.8f, 4.8f, 3.8f, 7f); p.cubicTo(3.8f, 8.8f, 2.2f, 9.8f, 0f, 9.8f); p.cubicTo(-2.2f, 9.8f, -3.8f, 8.8f, -3.8f, 7f); p.cubicTo(-3.8f, 5f, -.6f, 4.2f, .4f, 2f); p.close() }
            Sign.CROWN -> { poly(-10f, 8f, -11f, -5f, -5f, 0f, 0f, -9f, 5f, 0f, 11f, -5f, 10f, 8f) }
            Sign.STAR -> { for (i in 0 until 10) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val r = if (i % 2 == 0) 10f else 4.4f; if (i == 0) p.moveTo(cos(a) * r, sin(a) * r) else p.lineTo(cos(a) * r, sin(a) * r) }; p.close() }
            // Calendrier : deux anneaux, un bandeau, et le jour marque d'une etoile.
            Sign.DAILY -> { box(-10.4f, -9f, 10.4f, 11f, 2.6f); box(-8f, -3.6f, 8f, 8.6f, .8f); box(-6.6f, -12f, -4f, -6.6f, 1.2f); box(4f, -12f, 6.6f, -6.6f, 1.2f); dot(0f, 2.5f, 3.3f) }
            // Affiche : un plan dans son cadre. Partage : trois stations reliees.
            Sign.POSTER -> { box(-9f, -11.4f, 9f, 11.4f, 2f); box(-6.8f, -9.2f, 6.8f, 9.2f, .8f); c.drawLine(-3f, -5f, -3f, 1.4f, line); c.drawLine(-3f, 1.4f, 3f, 5f, line); dot(-3f, -5f, 2.6f); dot(3f, 5f, 2.6f) }
            // Batir : un marteau, tete pleine et manche. La gomme et son ruban. Une pousse, deux feuilles.
            Sign.BUILD -> { c.rotate(45f); poly(-8.6f, -9.4f, 5.4f, -9.4f, 9f, -5.4f, 9f, -3f, -8.6f, -3f); box(-2.1f, -1.2f, 2.1f, 11.6f, 1.4f) }
            Sign.ERASER -> { c.drawLine(-1f, 10.4f, 10.4f, 10.4f, line); c.rotate(-45f); box(-10.6f, -5.4f, 9.4f, 5.4f, 2f); box(-3.4f, -5.4f, -1.4f, 5.4f, 0f) }
            Sign.SPROUT -> { c.drawLine(0f, 11f, 0f, 0f, line); p.moveTo(0f, 2.4f); p.cubicTo(-9f, 2.8f, -11.4f, -2.4f, -11f, -7.6f); p.cubicTo(-4.4f, -8.4f, .4f, -4.8f, 0f, 2.4f); p.close()
                p.moveTo(0f, -1.6f); p.cubicTo(.2f, -8.6f, 4.8f, -11.6f, 11.2f, -10.8f); p.cubicTo(11.4f, -4.4f, 7.8f, -.8f, 0f, -1.6f); p.close() }
            Sign.CAMERA -> { box(-11.4f, -6.4f, 11.4f, 9f, 2.6f); dot(0f, 1.4f, 5.4f); dot(0f, 1.4f, 2.6f); c.drawPath(p, fill); p.rewind(); poly(-5f, -6f, -3.2f, -9.6f, 3.2f, -9.6f, 5f, -6f) }
            // Diaphragme : six lames autour d'une ouverture.
            Sign.IRIS -> { c.drawCircle(0f, 0f, 10f, line); for (i in 0..5) { val a = i * PI.toFloat() / 3; c.drawLine(cos(a) * 10f, sin(a) * 10f, cos(a + 1.75f) * 5f, sin(a + 1.75f) * 5f, line) } }
            // Focale : deux regards qui s'ouvrent depuis le meme oeil.
            Sign.LENS -> { c.drawLine(-10.4f, 0f, 9f, -9.6f, line); c.drawLine(-10.4f, 0f, 9f, 9.6f, line); c.drawArc(-1f, -9.4f, 11f, 9.4f, -62f, 124f, false, line); dot(1.6f, 0f, 2.7f) }
            Sign.TIMER -> { c.drawCircle(0f, 1.6f, 8.8f, line); c.drawLine(0f, 1.6f, 3.6f, -2.6f, line); c.drawLine(-2.8f, -10.8f, 2.8f, -10.8f, line); c.drawLine(7.4f, -7.6f, 8.8f, -6.2f, line) }
            Sign.TINT -> { dot(0f, 0f, 10.6f); p.moveTo(0f, -8f); p.arcTo(-8f, -8f, 8f, 8f, -90f, 180f, false); p.close() }
            Sign.FILM -> { box(-11f, -8.6f, 11f, 8.6f, 2.4f); poly(-3.4f, -4.8f, 5f, 0f, -3.4f, 4.8f) }
            Sign.SHARE -> { c.drawLine(-6.4f, 0f, 6.4f, -6.8f, line); c.drawLine(-6.4f, 0f, 6.4f, 6.8f, line); dot(-6.8f, 0f, 3.6f); dot(6.8f, -7f, 3.6f); dot(6.8f, 7f, 3.6f) }
            Sign.DAY -> { c.drawCircle(0f, 0f, 8.6f, line); c.drawLine(0f, -4.6f, 0f, 0f, line); c.drawLine(0f, 0f, 3.4f, 2f, line) }
        }
        if (!p.isEmpty) c.drawPath(p, fill)
        c.restore()
    }
}
