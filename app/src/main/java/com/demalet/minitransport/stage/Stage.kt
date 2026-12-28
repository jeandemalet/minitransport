package com.demalet.minitransport.stage

import android.annotation.SuppressLint
import android.content.Context
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.View
import com.demalet.minitransport.core.Camera
import com.google.android.filament.*
import com.google.android.filament.android.UiHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * La maquette : le meme jeu, rendu en volume par Filament sous la vue de jeu. La vue de jeu garde les regles, les gestes,
 * les animations et le tableau de bord ; a chaque image elle pose ici ses objets, puis demande le rendu.
 * Repere : x et z suivent la carte, y monte, cent unites de carte font une unite de scene.
 */
@SuppressLint("ViewConstructor")
class Stage(context: Context) : SurfaceView(context) {
    /** Modele charge sur la carte graphique. */
    class Model(val vb: VertexBuffer, val ib: IndexBuffer, val size: Int, val box: Box)
    private class Node(val entity: Int, val paint: MaterialInstance) { var model: Model? = null; var shown = false; var tint = 0; var glow = -1f; var rough = -1f; var fade = -1f
        /** Saison posee sur la piece, et la part de feuilles qui tombent. */
        val year = FloatArray(4) { -1f }; var leafy = Float.NaN
        /** Derniere pose : une piece immobile n'est pas replacee. */
        private val pose = FloatArray(9) { Float.NaN }
        fun moved(x: Float, z: Float, h: Float, a: Float, k: Float, ky: Float, kx: Float, pitch: Float, roll: Float): Boolean {
            val p = pose; if (p[0] == x && p[1] == z && p[2] == h && p[3] == a && p[4] == k && p[5] == ky && p[6] == kx && p[7] == pitch && p[8] == roll) return false
            p[0] = x; p[1] = z; p[2] = h; p[3] = a; p[4] = k; p[5] = ky; p[6] = kx; p[7] = pitch; p[8] = roll; return true
        }
    }
    private class Pool { val nodes = ArrayList<Node>(); var used = 0 }

    private val engine = Engine.Builder().backend(Engine.Backend.OPENGL).build()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val lens = engine.createCamera(engine.entityManager.create())
    private var chain: SwapChain? = null
    private val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private fun load(name: String) = context.assets.open("$name.filamat").use { it.readBytes() }.let { b -> val q = ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()); q.put(b).flip(); Material.Builder().payload(q, q.remaining()).build(engine) }
    private val solid = load("solid"); private val clear = load("clear"); private val wave = load("water"); private val soil = load("land")
    /** Relief du sol : chaque piece posee le suit. */
    var lift: ((Float, Float) -> Float)? = null
    private val models = HashMap<Any, Model>()
    private val pools = HashMap<Any, Pool>()
    private val fixed = HashMap<String, Pair<Node, Any>>()
    /** Pieces construites mais vides (une ville sans fleuve n'a pas d'eau autour d'elle) : pretes quand meme. */
    private val blank = HashMap<String, Any>()
    private val sun = engine.entityManager.create()
    private var sky: IndirectLight? = null
    private var skyOf = -1
    private var lamp = -1
    var ready = false; private set
    private val m = FloatArray(16)
    private val base = 1.0f
    private val looks = HashMap<Look, ColorGrading>()

    // Avant l'init, qui regle deja la finesse : declares plus bas, ils seraient remis a zero apres elle.
    /** Part de la definition de l'ecran. Pleine d'ordinaire ; un cran plus bas seulement si le telephone ne suit plus. */
    private var grain = 0f
    /** Un ecran tres dense ne coute pas plus cher qu'un autre : au-dela, l'oeil ne voit plus rien et le telephone chauffe. */
    private var top = 1f

    init {
        helper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(s: Surface) { chain?.let { engine.destroySwapChain(it) }; chain = engine.createSwapChain(s, helper.swapChainFlags or SwapChainFlags.CONFIG_READABLE); ready = true }
            override fun onDetachedFromSurface() { ready = false; chain?.let { engine.destroySwapChain(it); engine.flushAndWait(); chain = null } }
            override fun onResized(w: Int, h: Int) { view.viewport = Viewport(0, 0, w, h); val t = min(1f, WIDE / min(w, h).coerceAtLeast(1)); if (t != top) { top = t; val k = grain; grain = 0f; fine(k) } }
        }
        helper.attachTo(this)
        view.scene = scene; view.camera = lens
        view.setShadowingEnabled(true); view.setShadowType(View.ShadowType.PCF)
        view.softShadowOptions = View.SoftShadowOptions().apply { penumbraScale = 1.4f }
        view.antiAliasing = View.AntiAliasing.NONE
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        shade(true)
        fine(1f)
        view.bloomOptions = View.BloomOptions().apply { enabled = true; strength = .14f; threshold = true }
        view.vignetteOptions = View.VignetteOptions().apply { enabled = true; midPoint = .74f; roundness = .4f; feather = .9f; color = floatArrayOf(.09f, .08f, .11f, 1f) }
        view.colorGrading = grade(Look.NATUREL)
        lens.setExposure(1f)
        light(2048)
        scene.addEntity(sun)
    }
    /** Le soleil et la finesse de ses ombres ; elle se fixe a la creation, il est donc refait quand elle change. */
    private var crisp = 0
    private fun light(size: Int) { if (size == crisp) return; if (crisp > 0) engine.lightManager.destroy(sun); crisp = size
        LightManager.Builder(LightManager.Type.SUN).color(1f, .95f, .86f).intensity(2.6f).direction(.62f, -.78f, .36f).castShadows(true)
            .shadowOptions(LightManager.ShadowOptions().apply { mapSize = size; shadowCascades = 1; stable = true; screenSpaceContactShadows = false; shadowBulbRadius = .06f; constantBias = .012f; normalBias = 2.2f }).build(engine, sun)
    }

    // ================================================================ appareil photo
    /** Rendu de la photo, comme on choisit sa pellicule. */
    var look = Look.NATUREL; set(v) { if (field == v) return; field = v; view.colorGrading = grade(v) }
    private fun grade(l: Look) = looks.getOrPut(l) { ColorGrading.Builder().toneMapper(ToneMapper.PBRNeutralToneMapper()).also(l.grade).build(engine) }
    /** Flou a l'infini, en part de la hauteur de l'image, et distance ou tout est net, en unites de carte. */
    var blur = 0f; var sharp = 0f; private var fuzzy = false
    private fun soften(c: Camera) {
        if (blur < .0004f) { if (fuzzy) { fuzzy = false; view.depthOfFieldOptions = View.DepthOfFieldOptions().apply { enabled = false } }; return }
        fuzzy = true; val z = max(.5f, sharp * U); val f = .024f * c.reach
        lens.focusDistance = z
        view.depthOfFieldOptions = View.DepthOfFieldOptions().apply { enabled = true; cocScale = blur * .024f * (z - f) / (f * f); filter = View.DepthOfFieldOptions.Filter.MEDIAN }
    }
    /** Image rendue a relire : a part et plus fine que l'ecran, ou l'ecran lui-meme. */
    private class Grab(val w: Int, val h: Int, val apart: Boolean, val into: ByteBuffer, val done: () -> Unit)
    private val grabs = ArrayDeque<Grab>(); private val hand = android.os.Handler(android.os.Looper.getMainLooper())
    fun grab(w: Int, h: Int, apart: Boolean, into: ByteBuffer, done: () -> Unit) { into.clear(); grabs += Grab(w, h, apart, into, done) }
    private fun tray(q: Grab, end: () -> Unit) = Texture.PixelBufferDescriptor(q.into, Texture.Format.RGBA, Texture.Type.UBYTE, 1, 0, 0, 0, hand) { if (!gone) { end(); q.done() } }
    private fun print(q: Grab) {
        val t = Texture.Builder().width(q.w).height(q.h).levels(1).sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.RGBA8).usage(Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.SAMPLEABLE or Texture.Usage.BLIT_SRC).build(engine)
        val r = RenderTarget.Builder().texture(RenderTarget.AttachmentPoint.COLOR, t).build(engine); val was = view.viewport; val k = grain
        val wide = top; top = 1f; grain = 0f; fine(1f); top = wide; grain = 0f; view.renderTarget = r; view.viewport = Viewport(0, 0, q.w, q.h); renderer.render(view)
        renderer.readPixels(r, 0, 0, q.w, q.h, tray(q) { engine.destroyRenderTarget(r); engine.destroyTexture(t) })
        view.renderTarget = null; view.viewport = was; fine(k)
    }

    // ================================================================ finesse
    private fun fine(q: Float) { if (q == grain) return; grain = q; val k = q * top
        view.dynamicResolutionOptions = View.DynamicResolutionOptions().apply { enabled = k < 1f; homogeneousScaling = true; minScale = k; maxScale = k; sharpness = .6f; quality = View.QualityLevel.HIGH } }
    private var seen = 0L; private var slow = 0f; private var count = 0
    /** Essais : definition fixe, meme sur une machine lente. */
    var steady = false
    /** Images vraiment rendues : une carte graphique en retard en saute. */
    @Volatile var painted = 0; private set
    /** Cadence visee, en images par seconde. */
    var rate = 60; set(v) { field = v; count = 0; slow = 0f }
    private var warmth = 0
    /** Remontees de nettete encore permises : un appareil trop lent ne fait pas le va-et-vient. */
    private var climbs = 2
    private fun pace(ns: Long) {
        if (steady) return
        val d = (ns - seen) / 1e6f; seen = ns; if (d > 200f) return
        slow += ((if (d > 1250f / rate) 1f else 0f) - slow) * .02f; count++
        if (count > 240 && slow > .45f && grain > .75f) { fine(if (grain > .9f) .86f else .74f); count = 0; slow = 0f }
        // Un ralentissement passager : la nettete revient apres une vingtaine de secondes fluides.
        else if (count > 20 * rate && slow < .05f && warmth < 2 && grain < 1f && climbs > 0) { climbs--; fine(if (grain < .8f) .86f else 1f); count = 0; slow = 0f }
    }
    /** Telephone chaud : moins de points a calculer et plus d'ombre de contact ; tout revient quand il refroidit. */
    fun ease(heat: Int) { if (steady || heat == warmth) return; warmth = heat; climbs = 2; count = 0; slow = 0f
        light(if (heat < 2) 2048 else 1024); shade(heat < 2); fine(if (heat < 2) 1f else if (heat == 2) .82f else .7f) }
    private fun shade(on: Boolean) { view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = on; radius = .28f; power = 1.3f; intensity = 1.25f; quality = View.QualityLevel.MEDIUM; lowPassFilter = View.QualityLevel.MEDIUM; upsampling = View.QualityLevel.HIGH } }

    // ================================================================ modeles
    /** Maillage mis en forme pour la carte graphique : ce travail se fait hors du fil de l'image quand la piece vient d'a cote. */
    private class Pack(val count: Int, val size: Int, val points: ByteBuffer, val faces: ByteBuffer, val box: Box)
    private fun pack(g: Mesh): Pack {
        val q = ByteBuffer.allocateDirect(g.count * 24).order(ByteOrder.nativeOrder())
        var ax = 1e9f; var ay = 1e9f; var az = 1e9f; var bx = -1e9f; var by = -1e9f; var bz = -1e9f
        for (i in 0 until g.count) { val j = i * 3
            val x = g.v[j] * U; val y = g.v[j + 1] * U; val z = g.v[j + 2] * U
            q.putFloat(x).putFloat(y).putFloat(z)
            ax = min(ax, x); ay = min(ay, y); az = min(az, z); bx = max(bx, x); by = max(by, y); bz = max(bz, z)
            // Quaternion qui amene l'axe z sur la normale.
            val nx = g.n[j]; val ny = g.n[j + 1]; val nz = g.n[j + 2]
            var qx = -ny; var qy = nx; var qw = 1f + nz
            if (qw < 1e-4f) { qx = 1f; qy = 0f; qw = 1e-4f }
            val l = sqrt(qx * qx + qy * qy + qw * qw)
            q.putShort((qx / l * 32767).toInt().toShort()).putShort((qy / l * 32767).toInt().toShort()).putShort(0).putShort(max(1, (qw / l * 32767).toInt()).toShort())
            val c = g.c[i]; q.put((c shr 16).toByte()).put((c shr 8).toByte()).put(c.toByte()).put((c ushr 24).toByte())
        }
        q.flip()
        val t = ByteBuffer.allocateDirect(g.size * 4).order(ByteOrder.nativeOrder()); t.asIntBuffer().put(g.idx, 0, g.size)
        return Pack(g.count, g.size, q, t, Box((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2, max(.001f, (bx - ax) / 2), max(.001f, (by - ay) / 2), max(.001f, (bz - az) / 2)))
    }
    private fun upload(g: Mesh) = upload(pack(g))
    private fun upload(g: Pack): Model {
        val vb = VertexBuffer.Builder().vertexCount(g.count).bufferCount(1)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 24)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.SHORT4, 12, 24).normalized(VertexBuffer.VertexAttribute.TANGENTS)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.UBYTE4, 20, 24).normalized(VertexBuffer.VertexAttribute.COLOR).build(engine)
        vb.setBufferAt(engine, 0, g.points)
        val ib = IndexBuffer.Builder().indexCount(g.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine); ib.setBuffer(engine, g.faces)
        return Model(vb, ib, g.size, g.box)
    }
    private fun drop(x: Model) { engine.destroyVertexBuffer(x.vb); engine.destroyIndexBuffer(x.ib) }
    private fun node(x: Model, mat: Material, cast: Boolean): Node {
        val e = engine.entityManager.create(); val p = mat.createInstance()
        RenderableManager.Builder(1).boundingBox(x.box).geometry(0, RenderableManager.PrimitiveType.TRIANGLES, x.vb, x.ib, 0, x.size).material(0, p).castShadows(cast).receiveShadows(mat !== clear).culling(true).build(engine, e)
        return Node(e, p).also { it.model = x }
    }
    private fun free(n: Node) { scene.removeEntity(n.entity); engine.destroyEntity(n.entity); engine.entityManager.destroy(n.entity); engine.destroyMaterialInstance(n.paint) }

    // ================================================================ mise en scene
    fun begin() {
        for (p in pools.values) p.used = 0; for (p in shines.values) p.used = 0
        // Le decor fini arrive par portions : jamais tout sur la meme image.
        var left = SHARE; while (left > 0) { val d = done.poll() ?: break; val ask = wanted[d.name] ?: continue; if (ask != d.key && !(d.live && (ask as? Pair<*, *>)?.second == (d.key as? Pair<*, *>)?.second)) continue
            left -= d.pack?.count ?: 0
            fixed.remove(d.name)?.let { free(it.first); drop(it.first.model!!) }
            if (d.pack == null) blank[d.name] = d.key else blank.remove(d.name)
            if (d.pack != null) fixed[d.name] = node(upload(d.pack), if (d.kind == 1) soil else if (d.kind == 2) wave else solid, d.cast) to d.key }
    }
    // Les grands decors se construisent a cote, pour que l'image ne s'arrete jamais ; l'ancien reste en place d'ici la.
    private class Built(val name: String, val key: Any, val pack: Pack?, val kind: Int, val cast: Boolean, val live: Boolean)
    private val done = java.util.concurrent.ConcurrentLinkedQueue<Built>()
    private val wanted = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val works = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "maquette").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    fun aside(work: () -> Unit) { works.execute(work) }
    fun later(name: String, key: Any, tint: Int = -1, rough: Float = .85f, glow: Float = 0f, kind: Int = 0, cast: Boolean = true, leafy: Float = 0f, live: Boolean = false, make: Mesh.() -> Unit) {
        // live : une version deja depassee se montre quand meme, si elle est du meme pays ; un trait continu ne fige pas les rues.
        // kind : 0 piece posee sur le relief, 1 terrain, 2 eau, 3 decor deja a sa hauteur. leafy : part de feuillage caduc ; NaN : chaussee, que la neige de saison ne couvre jamais.
                if (wanted[name] != key) { wanted[name] = key; val f = if (kind == 0) lift else null; works.execute { if (wanted[name] == key) done += Built(name, key, Mesh().also { it.lift = f }.apply(make).let { if (it.size > 0) pack(it) else null }, kind, cast, live) } }
        fixed[name]?.let { if (kind == 2) sea(it.first, tint) else { dress(it.first, tint, glow, rough, if (kind == 1) 1f - arid else 1f); if (!leafy.isNaN()) turn(it.first, leafy, kind != 1) } }
    }
    /** Cette piece vient d'etre posee sur place : celle qui se batissait a cote est perimee. */
    fun settled(name: String, key: Any) { wanted[name] = key }
    fun shown(name: String) = fixed[name]?.second ?: blank[name]
    fun has(name: String, key: Any) = (fixed[name]?.second ?: blank[name]) == key
    fun has(name: String, test: (Any) -> Boolean) = (fixed[name]?.second ?: blank[name])?.let(test) == true
    private var fence: Fence? = null; private var sent = 0L
    private var warm = false
    /** L'image a blanc est partie : rien d'autre a envoyer tant qu'elle n'est pas sortie. */
    val warming get() = fence != null
    /** Une image complete est sortie de la carte graphique. */
    /** Autre ville : l'image d'avant ne doit plus paraitre, on attend la premiere de celle-ci. */
    fun cool() { warm = false; fence?.let(engine::destroyFence); fence = null }
    fun warm(): Boolean {
        val f = fence ?: return warm
        // Un pilote qui ne repond jamais ne retient pas la maquette pour toujours.
        if (f.wait(Fence.Mode.FLUSH, 0) == Fence.FenceStatus.CONDITION_SATISFIED || System.nanoTime() - sent > 8_000_000_000L) { engine.destroyFence(f); fence = null; warm = true }
        return warm
    }
    /** Pose un exemplaire de modele. h : hauteur, a : cap en radians, k : echelle, ky : echelle en hauteur. */
    fun put(key: Any, x: Float, z: Float, h: Float = 0f, a: Float = 0f, k: Float = 1f, tint: Int = -1, glow: Float = 0f, rough: Float = .62f, ky: Float = k, kx: Float = k, pitch: Float = 0f, roll: Float = 0f, leafy: Float = Float.NaN, cast: Boolean = true, make: Mesh.() -> Unit) {
        if (k <= .001f) return
        val x0 = models.getOrPut(key) { upload(Mesh().apply(make)) }
        val pool = pools.getOrPut(key) { Pool() }
        if (pool.used == pool.nodes.size) pool.nodes += node(x0, solid, cast)
        val n = pool.nodes[pool.used++]
        val y = h + (lift?.invoke(x, z) ?: 0f); if (!leafy.isNaN()) turn(n, leafy, true)
        if (!n.moved(x, z, y, a, k, ky, kx, pitch, roll)) { dress(n, tint, glow, rough); return }
        val c = cos(a); val s = sin(a); val cp = cos(pitch); val sp = sin(pitch)
        // Cap autour de y, puis assiette : le nez se leve.
        m[0] = c * cp * kx; m[1] = sp * kx; m[2] = s * cp * kx; m[3] = 0f
        m[4] = -c * sp * ky; m[5] = cp * ky; m[6] = -s * sp * ky; m[7] = 0f
        m[8] = -s * k; m[9] = 0f; m[10] = c * k; m[11] = 0f
        // Puis sur l'aile : positif, l'aile droite s'abaisse.
        if (roll != 0f) { val cr = cos(roll); val sr = sin(roll) * k / ky; val q = sin(roll) * ky / k
            for (i in 4..6) { val u = m[i]; val v = m[i + 4]; m[i] = u * cr + v * q; m[i + 4] = v * cr - u * sr } }
        m[12] = x * U; m[13] = y * U; m[14] = z * U; m[15] = 1f
        engine.transformManager.let { it.setTransform(it.getInstance(n.entity), m) }
        dress(n, tint, glow, rough)
    }
    /** Saison du pays : neige, automne, printemps, et la nuit qui l'assombrit. Le materiel et les rues n'en portent rien. leafy negatif : seule l'herbe de la piece la suit. */
    val year = FloatArray(4)
    private fun turn(n: Node, leafy: Float, solid: Boolean) {
        val y = n.year; if (y[0] != year[0] || y[1] != year[1] || y[2] != year[2] || y[3] != year[3]) { year.copyInto(y); n.paint.setParameter("year", y[0], y[1], y[2], y[3]) }
        if (solid && n.leafy != leafy) { n.leafy = leafy; n.paint.setParameter("leafy", leafy) }
    }
    /** Pays aride, de 0 a 1 : la terre y perd son herbe, ses champs et sa neige. */
    var arid = 0f
    private fun dress(n: Node, tint: Int, glow: Float, rough: Float, a: Float = 1f) {
        if (n.tint != tint || n.fade < 0f) { n.tint = tint; n.fade = 1f; n.paint.setParameter("tint", lin(tint shr 16), lin(tint shr 8), lin(tint), a) }
        if (n.glow != glow) { n.glow = glow; n.paint.setParameter("glow", glow) }
        if (n.rough != rough) { n.rough = rough; n.paint.setParameter("rough", rough) }
        if (!n.shown) { n.shown = true; scene.addEntity(n.entity) }
    }
    /** Grande piece unique, refaite seulement quand key change : terrain, voies, routes, foret. */
    fun fix(name: String, key: Any, tint: Int = -1, rough: Float = .85f, glow: Float = 0f, cast: Boolean = true, light: Boolean = false, make: Mesh.() -> Unit) {
        val old = fixed[name]; if (old == null && blank[name] == key) return
        val n = if (old == null || old.second != key) {
            old?.let { free(it.first); drop(it.first.model!!) }
            val g = Mesh().also { it.lift = lift }.apply(make)
            if (g.size == 0) { fixed.remove(name); blank[name] = key; return }
            node(upload(g), if (light) clear else solid, cast && !light).also { fixed[name] = it to key }
        } else old.first
        // Lumiere posee au sol : glow est sa force.
        if (light) { n.paint.setParameter("tint", lin(tint shr 16), lin(tint shr 8), lin(tint), glow); if (!n.shown) { n.shown = true; scene.addEntity(n.entity) } }
        else dress(n, tint, glow, rough)
    }
    fun unfix(name: String) { wanted.remove(name); blank.remove(name); fixed.remove(name)?.let { free(it.first); drop(it.first.model!!) } }
    /** Tout ce qui n'a pas ete reaffirme cette image, et dont le nom commence ainsi, disparait. */
    fun keep(prefix: String, names: Set<String>) { for (k in fixed.keys.filter { it.startsWith(prefix) && it !in names }) unfix(k) }

    var clock = 0f
    private fun sea(n: Node, tint: Int) {
        n.paint.setParameter("tint", lin(tint shr 16), lin(tint shr 8), lin(tint), 1f); n.paint.setParameter("clock", clock)
        if (!n.shown) { n.shown = true; scene.addEntity(n.entity) }
    }
    /** Lumiere projetee au sol par une piece mobile : phares d'une voiture. */
    private val shines = HashMap<Any, Pool>()
    fun shine(key: String, x: Float, z: Float, h: Float, a: Float, pitch: Float, color: Int, power: Float, make: Mesh.() -> Unit) {
        val pool = shines.getOrPut(key) { Pool() }
        if (pool.used == pool.nodes.size) pool.nodes += node(models.getOrPut(key) { upload(Mesh().apply(make)) }, clear, false)
        val n = pool.nodes[pool.used++]; val c = cos(a); val s = sin(a); val cp = cos(pitch); val sp = sin(pitch)
        android.opengl.Matrix.setIdentityM(m, 0); m[0] = c * cp; m[1] = sp; m[2] = s * cp; m[4] = -c * sp; m[5] = cp; m[6] = -s * sp; m[8] = -s; m[10] = c
        m[12] = x * U; m[13] = (h + (lift?.invoke(x, z) ?: 0f)) * U; m[14] = z * U
        engine.transformManager.let { it.setTransform(it.getInstance(n.entity), m) }
        n.paint.setParameter("tint", lin(color shr 16), lin(color shr 8), lin(color), power)
        if (!n.shown) { n.shown = true; scene.addEntity(n.entity) }
    }
    fun end() {
        for (p in pools.values + shines.values) for (i in p.used until p.nodes.size) p.nodes[i].let { if (it.shown) { it.shown = false; scene.removeEntity(it.entity) } }
    }

    // ================================================================ lumiere et prise de vue
    private val eye = DoubleArray(16)
    /**
     * Astre du moment. az, el : cap et hauteur en radians ; power : force ; warm : 0 plein jour, 1 soleil rasant ; night : 1 clair de lune.
     * haze : couleur de l'air au loin, ou le pays se perd.
     */
    fun light(night: Float, az: Float, el: Float, power: Float, warm: Float, haze: Int, start: Float, depth: Float) {
        engine.lightManager.let { l -> val i = l.getInstance(sun); l.setIntensity(i, power); l.setDirection(i, cos(az) * cos(el), -sin(el), sin(az) * cos(el))
            fun c(day: Float, low: Float, moon: Float) = (day + (low - day) * warm).let { it + (moon - it) * night }
            l.setColor(i, c(1f, 1f, .72f), c(.95f, .7f, .8f), c(.86f, .4f, 1f)) }
        val key = (night * 60).toInt() * 100 + (warm * 60).toInt()
        if (key != skyOf) {
            skyOf = key; sky?.let { engine.destroyIndirectLight(it) }
            // Ciel doux : bleute d'en haut, dore au couchant, bleu profond la nuit.
            val e = .5f + .12f * (1f - night)
            fun k(day: Float, low: Float, dark: Float) = ((day + (low - day) * warm).let { it + (dark - it) * night }) * e
            sky = IndirectLight.Builder().irradiance(2, floatArrayOf(k(.92f, 1.02f, .78f), k(.96f, .88f, .92f), k(1.06f, .92f, 1.12f), .16f * e, .19f * e, .26f * e, 0f, 0f, 0f, 0f, 0f, 0f)).intensity(1f).build(engine)
            scene.indirectLight = sky
        }
        val h = floatArrayOf(lin(haze shr 16), lin(haze shr 8), lin(haze))
        view.fogOptions = View.FogOptions().apply { enabled = true; distance = start * U; density = 2.4f / (depth * U); maximumOpacity = 1f; heightFalloff = 0f; height = 0f; color = h; fogColorFromIbl = false }
        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = floatArrayOf(h[0], h[1], h[2], 1f) }
    }

    fun draw(c: Camera, ns: Long) {
        val sc = chain ?: return
        if (!helper.isReadyToRender) return
        val t = c.tilt; val d = c.far * U; val ct = cos(t); val st = sin(t)
        val f = (c.scale * c.far).toDouble(); val near = d * .3; val far = d * (cos(t) / cos(min(1.42f, t + atan(.5f / c.reach) + .076f))) * 1.06 + 3.0
        val p = DoubleArray(16)
        p[0] = 2 * f / c.w; p[5] = 2 * f / c.h; p[9] = 2.0 * c.oy / c.h; p[10] = -(far + near) / (far - near); p[11] = -1.0; p[14] = -2 * far * near / (far - near)
        // Le flou se calcule sur une profondeur sans fin : la projection oublie alors son plan lointain, qui ne sert plus qu'a trier les pieces.
        if (blur < .0004f) lens.setCustomProjection(p, near, far) else lens.setCustomProjection(p.copyOf().also { it[10] = -1.0; it[14] = -2 * near }, p, near, far)
        // Axes sur la carte : vers la droite de l'ecran, et vers son bas.
        val ca = cos(c.angle); val sa = sin(c.angle); val r = floatArrayOf(ca, 0f, sa); val b = floatArrayOf(-sa, 0f, ca)
        val k = floatArrayOf(r[0], r[1], r[2], 0f, -b[0] * ct, st, -b[2] * ct, 0f, b[0] * st, ct, b[2] * st, 0f, c.cx * U + b[0] * st * d, ct * d, c.cy * U + b[2] * st * d, 1f)
        lens.setModelMatrix(k)
        soften(c); pace(ns)
        if (renderer.beginFrame(sc, ns)) {
            grabs.firstOrNull()?.takeIf { it.apart }?.let { grabs.removeFirst(); print(it) }
            renderer.render(view)
            grabs.firstOrNull()?.takeIf { !it.apart }?.let { q -> grabs.removeFirst(); renderer.readPixels(0, 0, q.w, q.h, tray(q) {}) }
            renderer.endFrame(); painted++; if (!warm && fence == null) { fence = engine.createFence(); sent = System.nanoTime() } }
    }
    private var gone = false
    fun close() {
        gone = true
        works.shutdownNow(); helper.detach()
        for (p in pools.values + shines.values) p.nodes.forEach(::free)
        fixed.values.forEach { free(it.first); drop(it.first.model!!) }
        models.values.forEach(::drop); engine.destroy()
    }

    companion object {
        /** Petit cote au-dela duquel la definition ne monte plus. */ private const val WIDE = 1240f
        const val U = .01f
        init { Filament.init() }
        /** Sommets envoyes au plus par image, a une piece pres. */
        private const val SHARE = 60000
        private fun lin(c: Int): Float { val s = (c and 255) / 255f; return if (s <= .04045f) s / 12.92f else ((s + .055f) / 1.055f).pow(2.4f) }
    }
}

/** Pellicules de l'appareil photo ; grain : force du grain, en tons sur 255. */
enum class Look(val title: String, val grain: Float, internal val grade: (ColorGrading.Builder) -> Unit) {
    NATUREL("Naturel", 0f, { it.contrast(1.05f).saturation(1.08f) }),
    ARGENTIQUE("Argentique", 13f, { it.whiteBalance(.09f, .03f).contrast(.94f).saturation(.88f).shadowsMidtonesHighlights(floatArrayOf(.95f, 1.03f, 1.05f, .012f), floatArrayOf(1.02f, 1f, .97f, 0f), floatArrayOf(1.03f, 1f, .93f, 0f), floatArrayOf(0f, .33f, .55f, 1f)) }),
    DIAPOSITIVE("Diapositive", 0f, { it.contrast(1.2f).vibrance(1.15f).saturation(1.25f) }),
    NOIR("Noir et blanc", 18f, { it.channelMixer(floatArrayOf(.46f, .42f, .12f), floatArrayOf(.46f, .42f, .12f), floatArrayOf(.46f, .42f, .12f)).contrast(1.2f) }),
}
