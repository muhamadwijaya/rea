package id.studio3d.app.media

import android.content.Context
import android.opengl.Matrix
import android.view.Surface
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import id.studio3d.app.core.Native
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Karakter yang dijejerkan: berkas kosong berarti robot bawaan, [size] tingginya terhadap robot itu. */
data class Peer(val name: String, val file: String, val size: Float)

/**
 * Karakter baru berdiri di sebelah karakter yang sudah ada sebelum ukurannya ditetapkan: di lantai kantor dengan meja kerja dan tiang
 * ukur, atau di panggung video dengan kamera dan bingkai yang sama seperti videonya. Semua fungsi dipanggil dari thread utama.
 */
class Fitting3D(context: Context, private val office: Boolean, accent: Int, peers: List<Peer>) {
    private val engine = roomy()
    private val entities = EntityManager.get()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val cameraEntity = entities.create()
    private val camera = engine.createCamera(cameraEntity)
    private val materials = UbershaderProvider(engine)
    private val loader = AssetLoader(engine, materials, entities)
    private val resources = ResourceLoader(engine, true)
    private val sun = entities.create()
    private val grading = ColorGrading.Builder().saturation(1.25f).contrast(1.08f).build(engine)
    private val light = IndirectLight.Builder().irradiance(2, floatArrayOf(0.86f, 0.88f, 0.94f, 0.16f, 0.17f, 0.2f, 0.05f, 0.05f, 0.05f, 0.08f, 0.07f, 0.05f)).intensity(21_000f).build(engine)
    private val floor = load(Native.mesh("fitting", if (office) 1 else 0, accent))

    private inner class Guest(peer: Peer, val x: Float, context: Context) {
        val asset: FilamentAsset = load(Office3D.plain(if (peer.file.isEmpty()) Native.steady(context.assets.open("robot.glb").use { it.readBytes() }) else java.io.File(peer.file).readBytes()))
        val puppet = Puppet.of(engine, loader, resources, scene, asset)
        val motions = Motions(asset)
        val tall = puppet?.tall ?: if (peer.file.isEmpty()) motions.half[1] * 2 else motions.tall
        var size = peer.size
    }
    private val guests: List<Guest>
    private var swapChain: SwapChain? = null
    private var width = 1
    private var height = 1
    private var closed = false
    private var clock = 0f
    private val m = FloatArray(16)
    private val project = FloatArray(16)

    /** Putaran semua karakter dalam derajat, supaya bisa dilihat dari segala sisi. */
    var spin = 0f
    /** Ukuran karakter yang sedang ditetapkan, yaitu yang pertama dalam daftar. */
    var size
        get() = guests[0].size
        set(v) { guests[0].size = v }

    init {
        val places = if (office) listOf(0f, -1.1f, 1.1f) else listOf(-0.58f, 0.58f)
        guests = peers.take(places.size).mapIndexed { i, p -> Guest(p, places[i], context) }
        for ((g, p) in guests.zip(peers)) if (p.file.isEmpty()) { val c = linear(accent); g.asset.instance.materialInstances.filter { it.name == "Main" }.forEach { it.setParameter("baseColorFactor", c[0], c[1], c[2], 1f) } }
        val c = linear(0xFFF3DD)
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(c[0], c[1], c[2]).intensity(62_000f).direction(-0.55f, -1f, -0.6f).castShadows(true).build(engine, sun)
        scene.addEntity(sun); scene.indirectLight = light
        view.scene = scene; view.camera = camera; view.colorGrading = grading
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        val back = linear(if (office) 0x1B2440 else 0xDCE6F5)
        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = floatArrayOf(back[0], back[1], back[2], 1f) }
    }

    private fun load(glb: ByteArray): FilamentAsset {
        val a = checkNotNull(loader.createAsset(ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() })) { "Model tidak bisa dimuat" }
        resources.loadResources(a); a.releaseSourceData(); scene.addEntities(a.entities)
        return a
    }

    fun surface(s: Surface?) {
        if (closed) return
        swapChain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
        swapChain = s?.let { engine.createSwapChain(it) }
    }
    fun resize(w: Int, h: Int) { width = w.coerceAtLeast(1); height = h.coerceAtLeast(1); if (!closed) view.viewport = Viewport(0, 0, width, height) }

    fun frame(dt: Float, nanos: Long) {
        val s = swapChain ?: return
        clock += dt
        for ((i, g) in guests.withIndex()) {
            val k = unit(office) * g.size / g.tall
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, g.x, if (office) 0f else 0.02f, 0f); Matrix.rotateM(m, 0, spin, 0f, 1f, 0f); Matrix.scaleM(m, 0, k, k, k)
            if (g.puppet != null) g.puppet.show(m, "Idle", clock + i, clock + i)
            else { g.motions.play(g.motions.still, clock + i); g.motions.run { Matrix.translateM(m, 0, -center[0], half[1] - center[1], -center[2]) }; engine.transformManager.run { setTransform(getInstance(g.asset.root), m) } }
        }
        // Bidikan video sama dengan awal gerak MENDEKAT di Stage3D.
        val fov = if (office) 30.0 else Stage3D.FOV; val eye = if (office) floatArrayOf(0f, 1.7f, 7.6f) else floatArrayOf(0f, 1.5f, 6f); val ty = if (office) 1.05f else 0.8f
        val aspect = width.toDouble() / height
        camera.setProjection(fov, aspect, 0.1, 60.0, Camera.Fov.VERTICAL)
        camera.lookAt(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(), 0.0, ty.toDouble(), 0.0, 0.0, 1.0, 0.0)
        camera.setExposure(16f, 1f / 125f, 100f)
        val v = FloatArray(16); val p = FloatArray(16)
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ty, 0f, 0f, 1f, 0f); Matrix.perspectiveM(p, 0, fov.toFloat(), aspect.toFloat(), 0.1f, 60f); Matrix.multiplyMM(project, 0, p, 0, v, 0)
        if (renderer.beginFrame(s, nanos)) { renderer.render(view); renderer.endFrame() } else engine.flush()
    }

    /** Titik di atas kepala karakter ke-[i], 0..1 layar. */
    fun head(i: Int, out: FloatArray) {
        val r = FloatArray(4); Matrix.multiplyMV(r, 0, project, 0, floatArrayOf(guests[i].x, unit(office) * guests[i].size + 0.08f, 0f, 1f), 0)
        out[0] = (r[0] / r[3] + 1) / 2; out[1] = (1 - r[1] / r[3]) / 2
    }
    val count get() = guests.size

    fun close() {
        if (closed) return
        surface(null); closed = true
        guests.forEach { it.puppet?.destroy(); loader.destroyAsset(it.asset) }; loader.destroyAsset(floor)
        resources.destroy(); loader.destroy(); materials.destroyMaterials(); materials.destroy()
        engine.destroyIndirectLight(light); engine.destroyColorGrading(grading); engine.destroyEntity(sun)
        engine.destroyView(view); engine.destroyScene(scene); engine.destroyRenderer(renderer)
        engine.destroyCameraComponent(cameraEntity); entities.destroy(sun); entities.destroy(cameraEntity)
        engine.destroy()
    }

    companion object {
        init { Filament.init(); Gltfio.init() }
        /** Tinggi robot bawaan dalam meter: di kantor, atau di video saat ia pemandu utama. */
        fun unit(office: Boolean) = if (office) Office3D.HEIGHT else Stage3D.ROBOT_HEIGHT * Stage3D.LEADING
    }
}
