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
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentInstance
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import id.studio3d.app.core.Native
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Kantor 3D langsung di layar. Inti Rust memutuskan siapa berjalan ke mana; kelas ini hanya menggambarnya.
 * Semua fungsi dipanggil dari thread utama.
 */
class Office3D(context: Context, private val people: Int, accent: Int, night: Boolean) {
    private val sim = Native.officeOpen(people, System.nanoTime())
    private val engine = Engine.create()
    private val entities = EntityManager.get()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val cameraEntity = entities.create()
    private val camera = engine.createCamera(cameraEntity)
    private val materials = UbershaderProvider(engine)
    private val loader = AssetLoader(engine, materials, entities)
    // Bobot tulang tangan robot tidak berjumlah 1; tanpa normalisasi jari-jarinya melar.
    private val resources = ResourceLoader(engine, true)
    private val sun = entities.create()
    private val light: IndirectLight
    private val grading = ColorGrading.Builder().saturation(1.25f).contrast(1.08f).build(engine)
    private val room = checkNotNull(loader.createAsset(direct(Native.officeRoom(sim, accent, if (night) 1 else 0)))) { "Ruangan tidak bisa dimuat" }
    private val robots = arrayOfNulls<FilamentInstance>(people)
    private val team = checkNotNull(loader.createInstancedAsset(direct(context.assets.open("robot.glb").use { it.readBytes() }), robots)) { "Robot tidak bisa dimuat" }
    private val clips: List<Int>
    private val scale: Float
    private var swapChain: SwapChain? = null
    private var width = 1
    private var height = 1

    private val shown = IntArray(people) { -1 }
    private val before = IntArray(people) { -1 }
    private val beforeAt = FloatArray(people)
    private val lastAt = FloatArray(people)
    private var at = Native.officeStep(sim, 0f, BooleanArray(people))
    private val project = FloatArray(16)
    private val m = FloatArray(16)
    private var clock = 0f

    /** Sudut pandang dalam derajat dan jarak relatif; diubah lewat geseran dan cubitan. */
    var turn = 32f
        set(v) { field = v.coerceIn(-12f, 88f) }
    var zoom = 1f
        set(v) { field = v.coerceIn(0.45f, 1.25f) }

    init {
        resources.loadResources(room); room.releaseSourceData()
        resources.loadResources(team)
        val first = robots[0]!!.animator
        val names = (0 until first.animationCount).associateBy(first::getAnimationName)
        clips = CLIPS.map(names::getValue)
        scale = HEIGHT / (team.boundingBox.halfExtent[1] * 2)
        scene.addEntities(room.entities); scene.addEntities(team.entities)
        val night1 = if (night) 0.62f else 1f
        val c = linear(if (night) 0xFFE2BD else 0xFFF3DD)
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(c[0], c[1], c[2]).intensity(62_000f * night1).direction(-0.55f, -1f, -0.35f).castShadows(true).build(engine, sun)
        scene.addEntity(sun)
        light = IndirectLight.Builder().irradiance(2, floatArrayOf(0.86f, 0.88f, 0.94f, 0.16f, 0.17f, 0.2f, 0.05f, 0.05f, 0.05f, 0.08f, 0.07f, 0.05f)).intensity(21_000f * night1).build(engine)
        scene.indirectLight = light
        view.scene = scene; view.camera = camera
        view.blendMode = View.BlendMode.TRANSLUCENT
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        view.antiAliasing = View.AntiAliasing.NONE
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = true; radius = 0.35f; intensity = 1f }
        view.colorGrading = grading
        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = FloatArray(4) }
    }

    private fun direct(b: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()).put(b).apply { flip() }

    fun surface(s: Surface?) {
        swapChain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
        swapChain = s?.let { engine.createSwapChain(it, SwapChainFlags.CONFIG_TRANSPARENT) }
    }

    fun resize(w: Int, h: Int) { width = w.coerceAtLeast(1); height = h.coerceAtLeast(1); view.viewport = Viewport(0, 0, width, height) }

    fun paint(i: Int, color: Int) {
        val c = linear(color)
        robots[i]!!.materialInstances.filter { it.name == "Main" }.forEach { it.setParameter("baseColorFactor", c[0], c[1], c[2], 1f) }
    }

    fun step(dt: Float, busy: BooleanArray) {
        clock += dt
        at = Native.officeStep(sim, dt, busy)
        for (i in 0 until people) pose(i, busy[i])
        aim()
    }

    private fun pose(i: Int, busy: Boolean) {
        val o = 2 + i * 6
        val clip = at[o + 3].toInt(); val t = at[o + 4]; val sits = at[o + 5] > 0.5f
        if (clip != shown[i]) { before[i] = shown[i]; beforeAt[i] = lastAt[i]; shown[i] = clip }
        lastAt[i] = t
        val a = robots[i]!!.animator
        a.applyAnimation(clips[clip], moment(a.getAnimationDuration(clips[clip]), clip, t))
        if (before[i] >= 0 && t < BLEND) a.applyCrossFade(clips[before[i]], moment(a.getAnimationDuration(clips[before[i]]), before[i], beforeAt[i] + t), t / BLEND)
        a.updateBoneMatrices()
        // Duduk perlahan, dan sedikit bergoyang saat mengetik supaya terlihat hidup.
        val seat = if (sits) (t / BLEND).coerceAtMost(1f) else 0f
        val sway = if (sits && busy) sin(clock * 5.2f + i) * 2.4f else 0f
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, at[o], SEAT * seat, at[o + 1] + SEAT_Z * seat)
        Matrix.rotateM(m, 0, Math.toDegrees(at[o + 2].toDouble()).toFloat() + sway, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, scale, scale, scale)
        engine.transformManager.run { setTransform(getInstance(robots[i]!!.root), m) }
    }

    /** Gerak berulang diputar terus; gerak sekali jalan berhenti di pose akhirnya. */
    private fun moment(length: Float, clip: Int, t: Float) = if (clip in LOOPS) t % length else t.coerceAtMost(length - 0.01f)

    private fun aim() {
        val aspect = width.toFloat() / height
        // Seluruh ruangan harus muat: bola pembungkusnya diukur ke sisi layar yang lebih sempit.
        val (w, d) = at
        val radius = kotlin.math.sqrt(w * w + d * d) * 0.76f
        val half = Math.toRadians(FOV / 2.0).toFloat()
        val narrow = if (aspect < 1) kotlin.math.atan(tan(half) * aspect) else half
        val far = radius / sin(narrow) * zoom
        val yaw = Math.toRadians(turn.toDouble()).toFloat(); val pitch = Math.toRadians(33.0).toFloat()
        val ty = 0.55f
        val eye = floatArrayOf(sin(yaw) * cos(pitch) * far, ty + sin(pitch) * far, cos(yaw) * cos(pitch) * far)
        camera.setProjection(FOV, aspect.toDouble(), 0.5, 120.0, Camera.Fov.VERTICAL)
        camera.lookAt(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(), 0.0, ty.toDouble(), 0.0, 0.0, 1.0, 0.0)
        camera.setExposure(16f, 1f / 125f, 100f)
        val v = FloatArray(16); val p = FloatArray(16)
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, ty, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(p, 0, FOV.toFloat(), aspect, 0.5f, 120f)
        Matrix.multiplyMM(project, 0, p, 0, v, 0)
    }

    /** Titik di atas kepala karyawan [i]: x dan y dalam 0..1 layar, lalu jaraknya dari kamera. */
    fun head(i: Int, out: FloatArray) {
        val o = 2 + i * 6
        val sits = at[o + 5] > 0.5f
        val p = floatArrayOf(at[o], (if (sits) SEAT + HEIGHT * 0.92f else HEIGHT) + 0.12f, at[o + 1], 1f); val r = FloatArray(4)
        Matrix.multiplyMV(r, 0, project, 0, p, 0)
        out[0] = (r[0] / r[3] + 1) / 2; out[1] = (1 - r[1] / r[3]) / 2; out[2] = r[3]
    }

    fun render(nanos: Long) {
        val s = swapChain ?: return
        if (renderer.beginFrame(s, nanos)) { renderer.render(view); renderer.endFrame() }
    }

    fun close() {
        surface(null)
        Native.officeClose(sim)
        loader.destroyAsset(room); loader.destroyAsset(team)
        resources.destroy(); loader.destroy(); materials.destroyMaterials(); materials.destroy()
        engine.destroyIndirectLight(light); engine.destroyColorGrading(grading); engine.destroyEntity(sun)
        engine.destroyView(view); engine.destroyScene(scene); engine.destroyRenderer(renderer)
        engine.destroyCameraComponent(cameraEntity)
        entities.destroy(sun); entities.destroy(cameraEntity)
        engine.destroy()
    }

    private companion object {
        init { Filament.init(); Gltfio.init() }

        const val FOV = 30.0
        const val HEIGHT = 1.4f
        const val SEAT = 0.2f
        const val SEAT_Z = 0f
        const val BLEND = 0.25f
        /** Urutannya sama dengan CLIPS di core/src/office.rs. */
        val CLIPS = listOf("Idle", "Walking", "Sitting", "Wave", "ThumbsUp", "Yes", "Dance", "Jump")
        val LOOPS = setOf(0, 1, 6)
    }
}
