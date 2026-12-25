package id.studio3d.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.Matrix
import android.view.Surface
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.Native
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private class Look(val top: Int, val bottom: Int, val ground: Int, val sun: Int, val lux: Float, val scenery: List<Prop>)

/** Panggung 3D di atas Filament (mesin render PBR Google). Semua fungsi harus dipanggil dari satu thread yang sama. */
class Stage3D(surface: Surface, private val width: Int, private val height: Int, robotGlb: ByteArray, private val accent: Int, private val photo: Bitmap? = null) {
    /** [center] titik tengah model asli yang diletakkan di (x, y, z); [spin] membuatnya berputar pelan. */
    private class Placed(
        val asset: FilamentAsset, val x: Float, val y: Float, val z: Float, val size: Float, val floats: Boolean, val delay: Float,
        val center: FloatArray = FloatArray(3), val spin: Boolean = false, val stretch: Float = 1f, val swing: Float = 24f,
    )

    private val engine = Engine.create()
    private val entities = EntityManager.get()
    private val swapChain = engine.createSwapChain(surface)
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val overlayScene = engine.createScene()
    private val view = engine.createView()
    private val overlayView = engine.createView()
    private val cameraEntity = entities.create()
    private val overlayCameraEntity = entities.create()
    private val camera = engine.createCamera(cameraEntity)
    private val overlayCamera = engine.createCamera(overlayCameraEntity)
    private val materials = UbershaderProvider(engine)
    private val loader = AssetLoader(engine, materials, entities)
    // Bobot tulang tangan robot tidak berjumlah 1; tanpa normalisasi jari-jarinya melar.
    private val resources = ResourceLoader(engine, true)
    private val sun = entities.create()
    private val grading = ColorGrading.Builder().saturation(1.22f).contrast(1.06f).build(engine)
    private var ambient: IndirectLight? = null
    private val textures = mutableListOf<Texture>()

    private val robot = load(robotGlb)
    private val animator = robot.instance.animator
    private val clips = (0 until animator.animationCount).associateBy(animator::getAnimationName)
    private val robotScale: Float
    private val backdrop = load(Native.mesh("quad", 0, 0))
    private val overlay = load(Native.mesh("quad", 1, 0))
    // Lapisan teks dirender tanpa pascaproses, jadi warnanya diteruskan apa adanya tanpa konversi sRGB.
    private val overlayTexture = texture(width, height, Texture.InternalFormat.RGBA8)
    private val skyTexture = texture(4, 256, Texture.InternalFormat.SRGB8_A8)
    private var world = listOf<Placed>()
    /** Model bengkel di adegan ini; animasi dari Blender ikut diputar. */
    private var hero: FilamentAsset? = null
    private var shot: Shot? = null
    private val photoTexture = photo?.let { p -> texture(p.width, p.height, Texture.InternalFormat.SRGB8_A8).also { TextureHelper.setBitmap(engine, it, 0, p.copy(Bitmap.Config.ARGB_8888, false)) } }

    init {
        for (v in listOf(view, overlayView)) v.viewport = Viewport(0, 0, width, height)
        view.scene = scene
        view.camera = camera
        view.antiAliasing = View.AntiAliasing.FXAA
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        view.bloomOptions = View.BloomOptions().apply { enabled = true; strength = 0.08f }
        view.colorGrading = grading
        overlayView.scene = overlayScene
        overlayView.camera = overlayCamera
        overlayView.blendMode = View.BlendMode.TRANSLUCENT
        overlayView.isPostProcessingEnabled = false
        overlayView.setShadowingEnabled(false)
        overlayCamera.setProjection(Camera.Projection.ORTHO, -1.0, 1.0, -1.0, 1.0, 0.0, 10.0)
        overlayCamera.lookAt(0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)

        val box = robot.boundingBox
        robotScale = ROBOT_HEIGHT / (box.halfExtent[1] * 2)
        scene.addEntities(robot.entities)
        scene.addEntities(backdrop.entities)
        overlayScene.addEntities(overlay.entities)
        val rgb = linear(accent)
        robot.instance.materialInstances.filter { it.name == "Main" }.forEach { it.setParameter("baseColorFactor", rgb[0], rgb[1], rgb[2], 1f) }
        bind(overlay, overlayTexture)
        bind(backdrop, skyTexture)
        for (e in backdrop.renderableEntities + overlay.renderableEntities) engine.renderableManager.run {
            val i = getInstance(e)
            setCastShadows(i, false); setReceiveShadows(i, false); setCulling(i, false)
        }
        scene.addEntity(sun)
    }

    private fun load(glb: ByteArray): FilamentAsset {
        val buffer = ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() }
        val asset = checkNotNull(loader.createAsset(buffer)) { "Model 3D tidak bisa dimuat" }
        resources.loadResources(asset)
        asset.releaseSourceData()
        return asset
    }

    private fun texture(w: Int, h: Int, format: Texture.InternalFormat) = Texture.Builder().width(w).height(h).levels(1).sampler(Texture.Sampler.SAMPLER_2D)
        .format(format).build(engine).also { textures += it }

    private fun bind(asset: FilamentAsset, texture: Texture) = asset.instance.materialInstances.forEach {
        it.setParameter("baseColorMap", texture, TextureSampler(TextureSampler.MinFilter.LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE))
    }

    fun setOverlay(bitmap: Bitmap) = TextureHelper.setBitmap(engine, overlayTexture, 0, bitmap)

    /** [file] GLB khusus untuk shot ini. Mengembalikan false bila berkasnya tidak bisa dimuat. */
    fun begin(next: Shot, index: Int, file: ByteArray?): Boolean {
        val previous = shot
        shot = next
        if (previous != null && previous.setting == next.setting && previous.props == next.props && file == null && !hadHero) return true
        hadHero = file != null
        return build(next, index, file)
    }

    private var hadHero = false

    private fun build(s: Shot, index: Int, file: ByteArray?): Boolean {
        val look = looks.getValue(s.setting)
        for (p in world) { scene.removeEntities(p.asset.entities); loader.destroyAsset(p.asset) }
        val placed = mutableListOf<Placed>()
        fun put(glb: ByteArray, x: Float, y: Float, z: Float, size: Float, floats: Boolean = false, delay: Float = -1f) {
            val a = load(glb)
            scene.addEntities(a.entities)
            placed += Placed(a, x, y, z, size, floats, delay)
        }
        put(Native.mesh("ground", look.ground, 0), 0f, -0.2f, 0f, 1f)
        put(Native.mesh("stage", 0xFFFFFF, accent), 0f, 0f, 0f, 1f)
        look.scenery.forEachIndexed { i, p ->
            // Pemandangan membentuk busur di belakang maskot.
            val a = PI.toFloat() * (0.06f + 0.88f * i / (look.scenery.size - 1).coerceAtLeast(1))
            val r = 7f + (i * 37 % 5) * 0.7f
            val lift = if (p in FLOATING) 3.2f + (i * 53 % 7) * 0.5f else -0.2f
            put(Native.mesh(p.name, 0, 0), r * cos(a), lift, -r * sin(a) * 0.8f, 1.5f + (i * 29 % 4) * 0.35f, p in FLOATING)
        }
        val groundSpots = listOf(-0.85f to 0.45f, 0.85f to 0.45f, -1.05f to -1.1f, 1.05f to -1.1f)
        val airSpots = listOf(-0.75f to 1.75f, 0.75f to 1.8f, -0.95f to 1.2f, 0.95f to 1.25f)
        var g = index; var f = index
        val model = file?.let { runCatching { load(it) }.getOrNull() }
        hero = model
        if (model != null) {
            val box = model.boundingBox
            val scale = HERO_SIZE / (box.halfExtent.max() * 2).coerceAtLeast(1e-6f)
            scene.addEntities(model.entities)
            // Berdiri di depan samping maskot, bergantian kiri dan kanan.
            val side = if (index % 2 == 0) 0.5f else -0.5f
            placed += Placed(model, side, box.halfExtent[1] * scale + 0.12f, 0.75f, scale, true, 0.1f, box.center.copyOf(), spin = true)
        }
        photoTexture?.let { texture ->
            val board = load(Native.mesh("quad", 0, 0))
            bind(board, texture)
            scene.addEntities(board.entities)
            val ratio = photo!!.width.toFloat() / photo.height
            // Tetap di dalam bingkai pada bidikan terdekat dan tidak menutupi wajah maskot.
            val high = minOf(0.42f, 0.34f / ratio)
            placed += Placed(board, if (index % 2 == 0) 0.36f else -0.36f, 0.82f, 0.8f, high, true, 0.1f, stretch = ratio, swing = 9f)
        }
        // Benda utama harus jelas terlihat, jadi properti kecilnya dikurangi.
        val props = if (model != null || photoTexture != null) s.props.take(1) else s.props
        props.forEachIndexed { i, p ->
            val delay = 0.12f + i * 0.16f
            if (p in FLOATING) airSpots[f++ % 4].let { (x, y) -> put(Native.mesh(p.name, 0, 0), x, y, -0.25f, 0.6f, true, delay) }
            else groundSpots[g++ % 4].let { (x, z) -> put(Native.mesh(p.name, 0, 0), x, 0f, z, 0.62f, false, delay) }
        }
        world = placed

        val sky = Bitmap.createBitmap(4, 256, Bitmap.Config.ARGB_8888)
        Canvas(sky).drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 256f, look.top or OPAQUE, look.bottom or OPAQUE, Shader.TileMode.CLAMP)
        })
        TextureHelper.setBitmap(engine, skyTexture, 0, sky)

        val sunRgb = linear(look.sun)
        engine.lightManager.destroy(sun)
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(sunRgb[0], sunRgb[1], sunRgb[2]).intensity(look.lux)
            .direction(-0.45f, -1f, -0.65f).castShadows(true).build(engine, sun)
        ambient?.let(engine::destroyIndirectLight)
        val up = linear(look.top); val down = linear(look.bottom)
        // Dua pita spherical harmonics: cahaya langit dari atas, pantulan tanah dari bawah.
        val sh = FloatArray(12)
        for (c in 0..2) { sh[c] = 0.35f + (up[c] + down[c]) * 0.35f; sh[3 + c] = 0.12f + (up[c] - down[c]) * 0.1f }
        ambient = IndirectLight.Builder().irradiance(2, sh).intensity(look.lux * 0.34f).build(engine)
        scene.indirectLight = ambient
        return file == null || model != null
    }

    /** Merender satu frame. [t] detik sejak awal shot, [progress] 0..1, [talk] kekerasan suara. */
    fun frame(t: Float, progress: Float, talk: Float, ptsNanos: Long) {
        val s = shot!!
        pose(s, t, talk)
        for (p in world) {
            val pop = if (p.delay < 0) 1f else popIn((t - p.delay) / 0.38f)
            val bob = if (p.floats) 0.07f * sin(t * 2.3f + p.x * 3) else 0f
            val turn = when { p.spin -> t * 55f - 25f; p.floats -> p.swing * sin(t * 1.5f + p.x); else -> 0f }
            transform(p.asset.root, p.x, p.y + bob, p.z, p.size * pop.coerceAtLeast(0.001f), turn, p.center, p.stretch)
        }
        hero?.let { h ->
            val a = h.instance.animator
            for (i in 0 until a.animationCount) a.applyAnimation(i, t % a.getAnimationDuration(i).coerceAtLeast(0.01f))
            if (a.animationCount > 0) a.updateBoneMatrices()
        }
        aim(s.camera, progress)
        renderer.beginFrame(swapChain, ptsNanos)
        renderer.setPresentationTime(ptsNanos)
        renderer.render(view)
        renderer.render(overlayView)
        renderer.endFrame()
        engine.flushAndWait()
    }

    private fun pose(s: Shot, t: Float, talk: Float) {
        val clip = clips.getValue(s.move.clip)
        val length = animator.getAnimationDuration(clip)
        if (s.move in ONCE && t >= length) {
            // Gerak sekali jalan ditutup dengan berdiri santai, kecuali yang memang berakhir di pose itu.
            if (s.move in HOLD) animator.applyAnimation(clip, length - 0.01f)
            else {
                val idle = clips.getValue(Move.DIAM.clip)
                animator.applyAnimation(idle, (t - length) % animator.getAnimationDuration(idle))
                if (t - length < 0.3f) animator.applyCrossFade(clip, length - 0.01f, (t - length) / 0.3f)
            }
        } else animator.applyAnimation(clip, t % length)
        animator.updateBoneMatrices()
        val face = floatArrayOf(
            if (s.mood == Mood.MARAH) 0.85f else 0f,
            (if (s.mood == Mood.KAGET) 0.75f else 0f) + talk * 0.35f,
            if (s.mood == Mood.SEDIH) 0.85f else 0f,
        )
        engine.renderableManager.run {
            for (e in robot.renderableEntities) getInstance(e).let { if (getMorphTargetCount(it) == 3) setMorphWeights(it, face, 0) }
        }
        transform(robot.root, 0f, 0.02f, 0f, robotScale * popIn((t + 0.3f) / 0.45f), 0f)
    }

    private fun aim(move: CameraMove, p: Float) {
        val e = p * p * (3 - 2 * p)
        fun mix(a: Float, b: Float) = a + (b - a) * e
        // Bidikan sengaja di bawah dada supaya maskot berada di atas teks.
        var tx = 0f; var ty = 0.7f
        val eye = when (move) {
            CameraMove.ORBIT -> { val a = mix(-0.5f, 0.5f); floatArrayOf(6f * sin(a), 1.6f, 6f * cos(a)) }
            CameraMove.MENDEKAT -> { ty = mix(0.7f, 0.95f); floatArrayOf(0.3f, 1.5f, mix(7f, 4.9f)) }
            CameraMove.MENJAUH -> { ty = mix(0.95f, 0.7f); floatArrayOf(-0.3f, 1.5f, mix(4.8f, 7.2f)) }
            CameraMove.RENDAH -> floatArrayOf(mix(-1.2f, 1.2f), 0.4f, 5.9f)
            CameraMove.TURUN_DARI_ATAS -> floatArrayOf(0.5f, mix(5f, 1.5f), mix(5.2f, 6f))
            CameraMove.CLOSE_UP -> { ty = 1.05f; floatArrayOf(mix(-0.35f, 0.35f), 1.55f, mix(4.4f, 4f)) }
            CameraMove.GESER_SAMPING -> { tx = mix(-0.25f, 0.25f); floatArrayOf(mix(-1.6f, 1.6f), 1.5f, 5.9f) }
        }
        camera.setProjection(42.0, width.toDouble() / height, 0.1, 100.0, Camera.Fov.VERTICAL)
        camera.lookAt(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(), tx.toDouble(), ty.toDouble(), 0.0, 0.0, 1.0, 0.0)
        camera.setExposure(16f, 1f / 125f, 100f)
        // Latar gradasi menempel di belakang pandangan kamera.
        val m = FloatArray(16)
        camera.getModelMatrix(m)
        Matrix.translateM(m, 0, 0f, 0f, -60f)
        Matrix.scaleM(m, 0, 25f, 25f, 1f)
        engine.transformManager.run { setTransform(getInstance(backdrop.root), m) }
    }

    private fun transform(entity: Int, x: Float, y: Float, z: Float, scale: Float, turn: Float, center: FloatArray = ORIGIN, stretch: Float = 1f) {
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, turn, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, scale * stretch, scale, scale)
        Matrix.translateM(m, 0, -center[0], -center[1], -center[2])
        engine.transformManager.run { setTransform(getInstance(entity), m) }
    }

    private fun popIn(x: Float): Float {
        if (x >= 1) return 1f
        if (x <= 0) return 0f
        val u = x - 1
        return 1 + 2.7f * u * u * u + 1.7f * u * u
    }

    fun close() {
        engine.flushAndWait()
        for (a in world.map { it.asset } + robot + backdrop + overlay) loader.destroyAsset(a)
        ambient?.let(engine::destroyIndirectLight)
        resources.destroy(); loader.destroy(); materials.destroyMaterials(); materials.destroy()
        textures.forEach(engine::destroyTexture)
        engine.destroyColorGrading(grading)
        engine.destroyEntity(sun)
        engine.destroyView(view); engine.destroyView(overlayView)
        engine.destroyScene(scene); engine.destroyScene(overlayScene)
        engine.destroyCameraComponent(cameraEntity); engine.destroyCameraComponent(overlayCameraEntity)
        engine.destroyRenderer(renderer); engine.destroySwapChain(swapChain)
        for (e in listOf(sun, cameraEntity, overlayCameraEntity)) entities.destroy(e)
        engine.destroy()
    }

    private companion object {
        val FLOATING = setOf(Prop.KOIN, Prop.HATI, Prop.BINTANG, Prop.PLANET, Prop.AWAN, Prop.LAMPU_IDE, Prop.PETIR, Prop.TANDA_TANYA, Prop.PONSEL, Prop.ROKET)
        init { Filament.init(); Gltfio.init() }

        const val ROBOT_HEIGHT = 1.9f
        const val HERO_SIZE = 0.95f
        val ORIGIN = FloatArray(3)
        const val OPAQUE = 0xFF shl 24
        val HOLD = setOf(Move.JATUH, Move.DUDUK)
        val ONCE = HOLD + setOf(Move.LOMPAT, Move.MEMUKUL, Move.JEMPOL, Move.MENGANGGUK, Move.MENGGELENG, Move.MELAMBAI)

        val looks = mapOf(
            Setting3D.STUDIO to Look(0x5BC8F5, 0xE4F6FF, 0xCFEAF7, 0xFFF4E0, 95_000f, listOf(Prop.AWAN, Prop.BINTANG, Prop.AWAN, Prop.BINTANG, Prop.AWAN)),
            Setting3D.TAMAN to Look(0x4DB4F0, 0xD9F3FF, 0x77C95B, 0xFFF1CF, 105_000f, listOf(Prop.POHON, Prop.POHON, Prop.AWAN, Prop.POHON, Prop.RUMAH, Prop.AWAN, Prop.POHON, Prop.POHON)),
            Setting3D.KOTA to Look(0xFFA45C, 0xFFE3B8, 0x8C93A3, 0xFFD9A0, 95_000f, listOf(Prop.GEDUNG, Prop.GEDUNG, Prop.GEDUNG, Prop.AWAN, Prop.GEDUNG, Prop.GEDUNG, Prop.GEDUNG)),
            Setting3D.MALAM to Look(0x141A4A, 0x5A3F8F, 0x3A3D73, 0xAFC4FF, 48_000f, listOf(Prop.GEDUNG, Prop.BINTANG, Prop.POHON, Prop.BINTANG, Prop.GEDUNG, Prop.BINTANG, Prop.GEDUNG)),
            Setting3D.PASIR to Look(0x3FC1E8, 0xFFF0CC, 0xF0CD87, 0xFFE9BD, 110_000f, listOf(Prop.GUNUNG, Prop.AWAN, Prop.GUNUNG, Prop.AWAN, Prop.GUNUNG)),
            Setting3D.SALJU to Look(0x86BFE8, 0xF3FAFF, 0xEDF5FB, 0xEAF3FF, 80_000f, listOf(Prop.POHON, Prop.GUNUNG, Prop.AWAN, Prop.GUNUNG, Prop.POHON, Prop.POHON)),
            Setting3D.LUAR_ANGKASA to Look(0x070A1F, 0x2B1B5E, 0x7A7F92, 0xE8EDFF, 70_000f, listOf(Prop.BINTANG, Prop.PLANET, Prop.BINTANG, Prop.BINTANG, Prop.PLANET, Prop.BINTANG)),
            Setting3D.PANGGUNG to Look(0x6A1B6E, 0xF0567D, 0x3B1748, 0xFFE0F0, 85_000f, listOf(Prop.BINTANG, Prop.BINTANG, Prop.BINTANG, Prop.BINTANG, Prop.BINTANG)),
        )
    }
}

/** Warna sRGB menjadi nilai linear yang dipakai mesin render. */
fun linear(rgb: Int) = FloatArray(3) { i -> ((rgb shr (16 - i * 8) and 0xFF) / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) } }
