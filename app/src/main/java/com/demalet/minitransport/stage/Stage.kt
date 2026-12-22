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
    private class Node(val entity: Int, val paint: MaterialInstance) { var model: Model? = null; var shown = false; var tint = 0; var glow = -1f; var rough = -1f; var fade = -1f }
    private class Pool { val nodes = ArrayList<Node>(); var used = 0 }

    private val engine = Engine.Builder().backend(Engine.Backend.OPENGL).build()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val lens = engine.createCamera(engine.entityManager.create())
    private var chain: SwapChain? = null
    private val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private fun load(name: String) = context.assets.open("$name.filamat").use { it.readBytes() }.let { b -> val q = ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()); q.put(b).flip(); Material.Builder().payload(q, q.remaining()).build(engine) }
    private val solid = load("solid"); private val clear = load("clear"); private val wave = load("water")
    private val models = HashMap<Any, Model>()
    private val pools = HashMap<Any, Pool>()
    private val fixed = HashMap<String, Pair<Node, Any>>()
    private val sun = engine.entityManager.create()
    private var sky: IndirectLight? = null
    private var skyOf = -1
    private var lamp = -1
    var ready = false; private set
    private val m = FloatArray(16)
    private val base = 1.0f

    init {
        helper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(s: Surface) { chain?.let { engine.destroySwapChain(it) }; chain = engine.createSwapChain(s, helper.swapChainFlags); ready = true }
            override fun onDetachedFromSurface() { ready = false; chain?.let { engine.destroySwapChain(it); engine.flushAndWait(); chain = null } }
            override fun onResized(w: Int, h: Int) { view.viewport = Viewport(0, 0, w, h) }
        }
        helper.attachTo(this)
        view.scene = scene; view.camera = lens
        view.setShadowingEnabled(true); view.setShadowType(View.ShadowType.PCSS)
        view.softShadowOptions = View.SoftShadowOptions().apply { penumbraScale = 1.6f }
        view.antiAliasing = View.AntiAliasing.FXAA
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = true; radius = .28f; power = 1.3f; intensity = 1.25f; quality = View.QualityLevel.MEDIUM; upsampling = View.QualityLevel.HIGH }
        // Le telephone garde sa cadence : la definition s'ajuste si une image tarde.
        view.dynamicResolutionOptions = View.DynamicResolutionOptions().apply { enabled = true; homogeneousScaling = true; minScale = .6f; maxScale = 1f; quality = View.QualityLevel.HIGH }
        view.bloomOptions = View.BloomOptions().apply { enabled = true; strength = .1f; threshold = true }
        view.vignetteOptions = View.VignetteOptions().apply { enabled = true; midPoint = .62f; roundness = .4f; feather = .85f; color = floatArrayOf(.09f, .08f, .11f, 1f) }
        view.colorGrading = ColorGrading.Builder().toneMapper(ToneMapper.PBRNeutralToneMapper()).contrast(1.05f).saturation(1.08f).build(engine)
        lens.setExposure(1f)
        LightManager.Builder(LightManager.Type.SUN).color(1f, .95f, .86f).intensity(2.6f).direction(.62f, -.78f, .36f).castShadows(true)
            .shadowOptions(LightManager.ShadowOptions().apply { mapSize = 4096; shadowCascades = 1; stable = false; screenSpaceContactShadows = false; shadowBulbRadius = .06f; constantBias = .012f; normalBias = 2.2f }).build(engine, sun)
        scene.addEntity(sun)
    }

    // ================================================================ modeles
    private fun upload(g: Mesh): Model {
        val vb = VertexBuffer.Builder().vertexCount(g.count).bufferCount(1)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 24)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.SHORT4, 12, 24).normalized(VertexBuffer.VertexAttribute.TANGENTS)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.UBYTE4, 20, 24).normalized(VertexBuffer.VertexAttribute.COLOR).build(engine)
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
        q.flip(); vb.setBufferAt(engine, 0, q)
        val ib = IndexBuffer.Builder().indexCount(g.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        val t = ByteBuffer.allocateDirect(g.size * 4).order(ByteOrder.nativeOrder()); t.asIntBuffer().put(g.idx, 0, g.size); ib.setBuffer(engine, t)
        return Model(vb, ib, g.size, Box((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2, max(.001f, (bx - ax) / 2), max(.001f, (by - ay) / 2), max(.001f, (bz - az) / 2)))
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
        for (p in pools.values) p.used = 0
        while (true) { val d = done.poll() ?: break; if (wanted[d.name] != d.key) continue
            fixed.remove(d.name)?.let { free(it.first); drop(it.first.model!!) }
            if (d.mesh.size > 0) fixed[d.name] = node(upload(d.mesh), solid, true) to d.key }
    }
    // Les grands decors se construisent a cote, pour que l'image ne s'arrete jamais ; l'ancien reste en place d'ici la.
    private class Built(val name: String, val key: Any, val mesh: Mesh)
    private val done = java.util.concurrent.ConcurrentLinkedQueue<Built>()
    private val wanted = HashMap<String, Any>()
    private val works = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "maquette").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    fun aside(work: () -> Unit) { works.execute(work) }
    fun later(name: String, key: Any, tint: Int = -1, rough: Float = .85f, glow: Float = 0f, make: Mesh.() -> Unit) {
        if (wanted[name] != key) { wanted[name] = key; works.execute { done += Built(name, key, Mesh().apply(make)) } }
        fixed[name]?.let { dress(it.first, tint, glow, rough) }
    }
    fun has(name: String) = name in fixed
    private var fence: Fence? = null
    private var warm = false
    /** Une image complete est sortie de la carte graphique. */
    fun warm(): Boolean {
        val f = fence ?: return warm
        if (f.wait(Fence.Mode.FLUSH, 0) == Fence.FenceStatus.CONDITION_SATISFIED) { engine.destroyFence(f); fence = null; warm = true }
        return warm
    }
    /** Pose un exemplaire de modele. h : hauteur, a : cap en radians, k : echelle, ky : echelle en hauteur. */
    fun put(key: Any, x: Float, z: Float, h: Float = 0f, a: Float = 0f, k: Float = 1f, tint: Int = -1, glow: Float = 0f, rough: Float = .62f, ky: Float = k, kx: Float = k, pitch: Float = 0f, make: Mesh.() -> Unit) {
        if (k <= .001f) return
        val x0 = models.getOrPut(key) { upload(Mesh().apply(make)) }
        val pool = pools.getOrPut(key) { Pool() }
        if (pool.used == pool.nodes.size) pool.nodes += node(x0, solid, true)
        val n = pool.nodes[pool.used++]
        val c = cos(a); val s = sin(a); val cp = cos(pitch); val sp = sin(pitch)
        // Cap autour de y, puis assiette : le nez se leve.
        m[0] = c * cp * kx; m[1] = sp * kx; m[2] = s * cp * kx; m[3] = 0f
        m[4] = -c * sp * ky; m[5] = cp * ky; m[6] = -s * sp * ky; m[7] = 0f
        m[8] = -s * k; m[9] = 0f; m[10] = c * k; m[11] = 0f
        m[12] = x * U; m[13] = h * U; m[14] = z * U; m[15] = 1f
        engine.transformManager.let { it.setTransform(it.getInstance(n.entity), m) }
        dress(n, tint, glow, rough)
    }
    private fun dress(n: Node, tint: Int, glow: Float, rough: Float) {
        if (n.tint != tint || n.fade < 0f) { n.tint = tint; n.fade = 1f; n.paint.setParameter("tint", lin(tint shr 16), lin(tint shr 8), lin(tint), 1f) }
        if (n.glow != glow) { n.glow = glow; n.paint.setParameter("glow", glow) }
        if (n.rough != rough) { n.rough = rough; n.paint.setParameter("rough", rough) }
        if (!n.shown) { n.shown = true; scene.addEntity(n.entity) }
    }
    /** Grande piece unique, refaite seulement quand key change : terrain, voies, routes, foret. */
    fun fix(name: String, key: Any, tint: Int = -1, rough: Float = .85f, glow: Float = 0f, cast: Boolean = true, make: Mesh.() -> Unit) {
        val old = fixed[name]
        val n = if (old == null || old.second != key) {
            old?.let { free(it.first); drop(it.first.model!!) }
            val g = Mesh().apply(make)
            if (g.size == 0) { fixed.remove(name); return }
            node(upload(g), solid, cast).also { fixed[name] = it to key }
        } else old.first
        dress(n, tint, glow, rough)
    }
    fun unfix(name: String) { wanted.remove(name); fixed.remove(name)?.let { free(it.first); drop(it.first.model!!) } }
    /** Tout ce qui n'a pas ete reaffirme cette image, et dont le nom commence ainsi, disparait. */
    fun keep(prefix: String, names: Set<String>) { for (k in fixed.keys.filter { it.startsWith(prefix) && it !in names }) unfix(k) }

    private var sea: Node? = null
    fun water(y: Float, tint: Int, clock: Float, x0: Float, x1: Float, z0: Float, z1: Float, base: Float) {
        val n = sea ?: node(upload(Mesh().apply {
            // Marge d'un cheveu : la tranche de l'eau ne se confond pas avec celle du socle.
            val a = x0 + .3f; val b = x1 - .3f; val c = z0 + .3f; val d = z1 - .3f
            val q = intArrayOf(vertex(a, y, c, 0f, 1f, 0f, -1), vertex(a, y, d, 0f, 1f, 0f, -1), vertex(b, y, d, 0f, 1f, 0f, -1), vertex(b, y, c, 0f, 1f, 0f, -1)); quad(q[0], q[1], q[2], q[3])
            fun side(px: Float, pz: Float, qx: Float, qz: Float, nx: Float, nz: Float) {
                val e = intArrayOf(vertex(px, y, pz, nx, 0f, nz, -1), vertex(qx, y, qz, nx, 0f, nz, -1), vertex(qx, base, qz, nx, 0f, nz, -1), vertex(px, base, pz, nx, 0f, nz, -1)); quad(e[0], e[1], e[2], e[3])
            }
            side(a, c, b, c, 0f, -1f); side(a, d, b, d, 0f, 1f); side(a, c, a, d, -1f, 0f); side(b, c, b, d, 1f, 0f)
        }), wave, false).also { sea = it; scene.addEntity(it.entity) }
        n.paint.setParameter("tint", lin(tint shr 16), lin(tint shr 8), lin(tint), 1f); n.paint.setParameter("clock", clock)
    }
    /** Piece qui bascule autour de son pied : la fleche d'une grue. up : angle au-dessus de l'horizontale. */
    fun swing(key: String, x: Float, z: Float, h: Float, a: Float, up: Float, k: Float, tint: Int, make: Mesh.() -> Unit) {
        put(key, x, z, h, a, k, tint, make = make)
        val n = pools.getValue(key).let { it.nodes[it.used - 1] }; val c = cos(a); val cu = cos(up); val su = sin(up)
        android.opengl.Matrix.setIdentityM(m, 0)
        m[0] = c * k; m[5] = cu * k; m[6] = -su * c * k; m[9] = su * k; m[10] = cu * c * k; m[12] = x * U; m[13] = h * U; m[14] = z * U
        engine.transformManager.let { it.setTransform(it.getInstance(n.entity), m) }
    }
    /** Faisceau de lumiere, sans matiere. */
    private val rays = Pool()
    fun beam(i: Int, x: Float, z: Float, h: Float, a: Float, color: Int, power: Float) {
        while (rays.nodes.size <= i) rays.nodes += node(models.getOrPut("ray") { upload(Mesh().apply {
            for (sd in 0..11) { val t0 = 2 * PI.toFloat() * sd / 12; val t1 = 2 * PI.toFloat() * (sd + 1) / 12
                val q = intArrayOf(vertex(4f, 0f, 0f, 0f, cos(t0), sin(t0), -1), vertex(4f, 0f, 0f, 0f, cos(t1), sin(t1), -1), vertex(420f, -20f + 34f * cos(t1), 60f * sin(t1), 0f, cos(t1), sin(t1), 0xFFFFFF), vertex(420f, -20f + 34f * cos(t0), 60f * sin(t0), 0f, cos(t0), sin(t0), 0xFFFFFF)); quad(q[0], q[1], q[2], q[3]) } }) }, clear, false)
        val n = rays.nodes[i]; val c = cos(a); val s = sin(a)
        android.opengl.Matrix.setIdentityM(m, 0); m[0] = c; m[2] = s; m[8] = -s; m[10] = c; m[12] = x * U; m[13] = h * U; m[14] = z * U
        engine.transformManager.let { it.setTransform(it.getInstance(n.entity), m) }
        n.paint.setParameter("tint", lin(color shr 16), lin(color shr 8), lin(color), power)
        if (!n.shown) { n.shown = true; scene.addEntity(n.entity) }
        rays.used = max(rays.used, i + 1)
    }
    fun end() {
        for (p in pools.values) for (i in p.used until p.nodes.size) p.nodes[i].let { if (it.shown) { it.shown = false; scene.removeEntity(it.entity) } }
        for (i in rays.used until rays.nodes.size) rays.nodes[i].let { if (it.shown) { it.shown = false; scene.removeEntity(it.entity) } }
        rays.used = 0
    }

    // ================================================================ lumiere et prise de vue
    private val eye = DoubleArray(16)
    fun light(night: Float, blur: Float) {
        val key = (night * 60).toInt()
        if (key != skyOf) {
            skyOf = key; val d = 1f - night
            engine.lightManager.let { l -> val i = l.getInstance(sun); l.setIntensity(i, .95f + 1.35f * d); l.setColor(i, .62f + .38f * d, .72f + .23f * d, 1f - .16f * d) }
            sky?.let { engine.destroyIndirectLight(it) }
            // Ciel doux : bleute d'en haut, chaud par le reflet du sol.
            val e = .3f + .28f * d
            sky = IndirectLight.Builder().irradiance(2, floatArrayOf(.92f * e, .96f * e, 1.06f * e, .16f * e, .19f * e, .26f * e, 0f, 0f, 0f, 0f, 0f, 0f)).intensity(1f).build(engine)
            scene.indirectLight = sky
        }
        view.depthOfFieldOptions = View.DepthOfFieldOptions().apply { enabled = blur > .02f; cocScale = blur; maxApertureDiameter = .12f }
    }
    fun back(color: Int) { renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = floatArrayOf(lin(color shr 16), lin(color shr 8), lin(color), 1f) } }

    fun draw(c: Camera, ns: Long) {
        val sc = chain ?: return
        if (!helper.isReadyToRender) return
        val t = c.tilt; val d = c.far * U; val ct = cos(t); val st = sin(t)
        val f = (c.scale * c.far).toDouble(); val near = d * .25; val far = d * 4.0
        val p = DoubleArray(16)
        p[0] = 2 * f / c.w; p[5] = 2 * f / c.h; p[9] = 2.0 * c.oy / c.h; p[10] = -(far + near) / (far - near); p[11] = -1.0; p[14] = -2 * far * near / (far - near)
        lens.setCustomProjection(p, near, far)
        // Axes : droite, haut, arriere. En portrait la carte est couchee d'un quart de tour.
        val r = if (c.upright) floatArrayOf(0f, 0f, -1f) else floatArrayOf(1f, 0f, 0f); val b = if (c.upright) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 0f, 1f)
        val k = floatArrayOf(r[0], r[1], r[2], 0f, -b[0] * ct, st, -b[2] * ct, 0f, b[0] * st, ct, b[2] * st, 0f, c.cx * U + b[0] * st * d, ct * d, c.cy * U + b[2] * st * d, 1f)
        lens.setModelMatrix(k); lens.setFocusDistance(d)
        if (renderer.beginFrame(sc, ns)) { renderer.render(view); renderer.endFrame(); if (!warm && fence == null) fence = engine.createFence() }
    }
    fun close() {
        works.shutdownNow(); helper.detach()
        for (p in pools.values) p.nodes.forEach(::free)
        fixed.values.forEach { free(it.first); drop(it.first.model!!) }; sea?.let(::free); rays.nodes.forEach(::free)
        models.values.forEach(::drop); engine.destroy()
    }

    companion object {
        const val U = .01f
        init { Filament.init() }
        private fun lin(c: Int): Float { val s = (c and 255) / 255f; return if (s <= .04045f) s / 12.92f else ((s + .055f) / 1.055f).pow(2.4f) }
    }
}
