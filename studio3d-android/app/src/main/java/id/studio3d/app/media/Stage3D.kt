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
import com.google.android.filament.ToneMapper
import com.google.android.filament.TextureSampler
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.MaterialInstance
import com.google.android.filament.gltfio.FilamentInstance
import id.studio3d.app.core.Action
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Effect
import id.studio3d.app.core.Presenter
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.Native
import id.studio3d.app.core.Play
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Cahaya satu tempat. [fog] warna udara di kejauhan, [haze] kepekatannya, [fill] terangnya bagian yang tidak kena matahari. */
private class Look(val top: Int, val bottom: Int, val sun: Int, val lux: Float, val fog: Int, val haze: Float, val fill: Float = 0.4f)

/**
 * Mesin gambar dengan antrean perintah yang lapang. Antrean bawaannya kecil, dan bila meluap Filament langsung mematikan prosesnya
 * tanpa bisa ditangkap; memuat adegan yang ramai menulis jauh lebih banyak perintah daripada satu gambar biasa.
 */
internal fun roomy(): Engine = Engine.Builder().config(Engine.Config().apply { minCommandBufferSizeMB = 8; commandBufferSizeMB = 24 }).build()

/** Panggung 3D di atas Filament (mesin render PBR Google). Semua fungsi harus dipanggil dari satu thread yang sama. */
class Stage3D(surface: Surface, private val width: Int, private val height: Int, robotGlb: ByteArray, private val accent: Int, private val photo: Bitmap? = null, mascot: ByteArray? = null, size: Float = 1f, private val gentle: Boolean = false, private val neon: Boolean = false, /** Kartun 2D: warna rata, garis tepi, dan kamera yang nyaris lurus. */ private val flat: Boolean = false) {
    /** Benda yang sedang dijelaskan. [size] menyamakan ukuran semua benda, [rank] nomor kembarannya dalam barisan. */
    private class Star(val root: Int, val size: Float, val center: FloatArray, val half: Float, val floats: Boolean, val rank: Int, val stretch: Float = 1f, val wide: Float = 0.7f)
    private class Grains(val asset: FilamentAsset, val each: Array<FilamentInstance?>, val effect: Effect, val size: Float)

    /** Benda tambahan yang muncul di detik [cue] pada tempatnya sendiri. */
    private class Guest(val asset: FilamentAsset, val x: Float, val z: Float, val size: Float, val center: FloatArray, val high: Float, val wide: Float, val cue: Float, val moves: List<Int>, val y: Float = 0f)

    /** [center] titik tengah model asli yang diletakkan di (x, y, z). */
    private class Placed(
        val asset: FilamentAsset, val x: Float, val y: Float, val z: Float, val size: Float, val floats: Boolean, val delay: Float,
        val center: FloatArray = FloatArray(3), val orbit: Float = -1f, val lively: Boolean = false,
    )

    private val engine = roomy()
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
    private val grading = ColorGrading.Builder().run { if (flat) toneMapper(ToneMapper.Linear()) else saturation(1.22f).contrast(1.06f) }.build(engine)
    private var ambient: IndirectLight? = null
    private val textures = mutableListOf<Texture>()

    /** Pemandu pilihan pemilik; bila berkasnya tidak bisa dibuka, robot bawaan yang tampil. */
    private val guest = mascot?.let { runCatching { load(it, LINE) }.getOrNull() }
    private val puppet = guest?.let { Puppet.of(engine, loader, resources, scene, it) }
    private val motions = guest?.let(::Motions)
    private val machine = Native.steady(robotGlb)
    private val robot = guest ?: load(machine, LINE)
    private val animator = robot.instance.animator
    private val clips = (0 until animator.animationCount).associateBy(animator::getAnimationName)
    private val robotScale: Float
    private val backdrop = load(Native.mesh("quad", 0, 0))
    private val overlay = load(Native.mesh("quad", 1, 0))
    // Lapisan teks dirender tanpa pascaproses, jadi warnanya diteruskan apa adanya tanpa konversi sRGB.
    private val overlayTexture = texture(width, height, Texture.InternalFormat.RGBA8)
    private val skyTexture = texture(4, 256, Texture.InternalFormat.SRGB8_A8)
    private var world = listOf<Placed>()
    private var stars = listOf<Star>()
    private var grains = listOf<Grains>()
    /** Gambar partikel milik pemilik menurut nama efeknya. */
    var sprites = emptyMap<String, String>()
    private var camYaw = 0f
    private var camPitch = 0f
    private var guests = listOf<Guest?>()
    private var cuts = listOf<Angle>()
    private var seconds = 4f
    /** Setengah lebar dan tinggi benda utama, untuk membingkainya. */
    private var heroWide = 0.7f
    private var heroHigh = 0.8f
    private var reflections: Texture? = null
    private val m = FloatArray(16)
    /** Model bengkel di adegan ini; animasi dari Blender ikut diputar. */
    private var hero: FilamentAsset? = null
    private var shot: Shot? = null
    private val photoTexture = photo?.let { p -> texture(p.width, p.height, Texture.InternalFormat.SRGB8_A8).also { TextureHelper.setBitmap(engine, it, 0, p.copy(Bitmap.Config.ARGB_8888, false)) } }

    init {
        for (v in listOf(view, overlayView)) v.viewport = Viewport(0, 0, width, height)
        view.scene = scene
        view.camera = camera
        view.antiAliasing = View.AntiAliasing.FXAA
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = !gentle; sampleCount = 4 }
        view.bloomOptions = View.BloomOptions().apply { enabled = !flat; strength = if (neon) 0.2f else 0.07f }
        // Sudut dan celah menggelap seperti aslinya; tanpa ini benda tampak mengambang.
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = !gentle && !flat; radius = 0.45f; intensity = 1.3f; power = 1.2f; resolution = 0.5f; quality = View.QualityLevel.MEDIUM; lowPassFilter = View.QualityLevel.MEDIUM; upsampling = View.QualityLevel.HIGH }
        view.setShadowType(if (gentle) View.ShadowType.PCF else View.ShadowType.DPCF)
        view.vignetteOptions = View.VignetteOptions().apply { enabled = !flat; midPoint = 0.62f; roundness = 0.4f; feather = 0.75f; color = floatArrayOf(0f, 0f, 0f, 0.55f) }
        view.colorGrading = grading
        overlayView.scene = overlayScene
        overlayView.camera = overlayCamera
        overlayView.blendMode = View.BlendMode.TRANSLUCENT
        overlayView.isPostProcessingEnabled = false
        overlayView.setShadowingEnabled(false)
        overlayCamera.setProjection(Camera.Projection.ORTHO, -1.0, 1.0, -1.0, 1.0, 0.0, 10.0)
        overlayCamera.lookAt(0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)

        val box = robot.boundingBox
        robotScale = ROBOT_HEIGHT * size / (puppet?.tall ?: motions?.tall ?: (box.halfExtent[1] * 2))
        scene.addEntities(robot.entities)
        scene.addEntities(backdrop.entities)
        overlayScene.addEntities(overlay.entities)
        val rgb = linear(accent)
        if (guest == null) robot.instance.materialInstances.filter { it.name == "Main" }.forEach { it.setParameter("baseColorFactor", rgb[0], rgb[1], rgb[2], 1f) }
        bind(overlay, overlayTexture)
        bind(backdrop, skyTexture)
        for (e in backdrop.renderableEntities + overlay.renderableEntities) engine.renderableManager.run {
            val i = getInstance(e)
            setCastShadows(i, false); setReceiveShadows(i, false); setCulling(i, false)
        }
        scene.addEntity(sun)
    }

    /** Bentuk kartun sebuah benda; [line] tebal garisnya, null untuk yang memang sudah berupa gambar. */
    private fun dress(glb: ByteArray, line: Float?) = if (flat && line != null) Native.toon(glb, line) else glb

    private fun load(source: ByteArray, line: Float? = null): FilamentAsset {
        val glb = dress(source, line); val buffer = ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() }
        val asset = checkNotNull(loader.createAsset(buffer)) { "Model 3D tidak bisa dimuat" }
        resources.loadResources(asset)
        asset.releaseSourceData()
        // Dikosongkan per benda, bukan ditumpuk sampai gambar pertama.
        engine.flush()
        return asset
    }

    private fun texture(w: Int, h: Int, format: Texture.InternalFormat) = Texture.Builder().width(w).height(h).levels(1).sampler(Texture.Sampler.SAMPLER_2D)
        .format(format).build(engine).also { textures += it }

    private fun bind(asset: FilamentAsset, texture: Texture) = bind(asset.instance.materialInstances, texture)
    private fun bind(all: Array<MaterialInstance>, texture: Texture) = all.forEach {
        if (it.material.hasParameter("baseColorUvMatrix")) it.setParameter("baseColorUvMatrix", MaterialInstance.FloatElement.MAT3, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0, 1)
        it.setParameter("baseColorMap", texture, TextureSampler(TextureSampler.MinFilter.LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE))
    }

    fun setOverlay(bitmap: Bitmap) = TextureHelper.setBitmap(engine, overlayTexture, 0, bitmap)

    /** [file] GLB khusus untuk shot ini. Mengembalikan false bila berkasnya tidak bisa dimuat. */
    fun begin(next: Shot, index: Int, file: ByteArray?, plan: FilmShot? = null, last: Boolean = false): Boolean {
        this.last = last; number = index; action = next.action; apart = false
        shot = next; puppet?.reset(); seconds = plan?.seconds ?: 4f
        cuts = plan?.cuts?.ifEmpty { null } ?: listOf(Angle(0f, next.camera, -1))
        gather(plan?.cast.orEmpty()); val fine = build(next, index, file, plan?.files().orEmpty(), plan?.cues.orEmpty()); equip(next, file)
        return fine
    }

    // ------------------------------------------------------------ Rombongan karakter

    /** Semua pemain film ini, diisi sebelum adegan pertama. */
    var players = emptyList<Player>()
    private val faces = mutableListOf<FilamentAsset>()
    /** Dimuat sekali untuk seluruh film, saat adegan ramai pertama datang. */
    private val actors: List<Actor> by lazy {
        val own = players.map { p -> p.file?.let { f -> runCatching { load(java.io.File(f).readBytes(), LINE) }.getOrNull() }?.let { a -> faces += a
            val puppet = Puppet.of(engine, loader, resources, scene, a)
            if (puppet != null) PuppetActor(puppet, a.entities, ROBOT_HEIGHT * p.size / puppet.tall, true) else Motions(a).let { BodyActor(engine, a.root, it, a.entities, ROBOT_HEIGHT * p.size / it.tall) } } }
        // Dimuat satu per satu: kembaran dari satu berkas berbagi data ekspresi wajah yang rusak, sehingga kepalanya terlempar saat marah atau bicara.
        val skin by lazy { dress(machine, LINE) }
        own.mapIndexed { i, a -> a ?: load(skin).let { f -> faces += f; val x = f.instance; val unit = ROBOT_HEIGHT / (f.boundingBox.halfExtent[1] * 2)
            val c = linear(players[i].color); x.materialInstances.filter { it.name == "Main" }.forEach { it.setParameter("baseColorFactor", c[0], c[1], c[2], 1f) }
            RobotActor(engine, f.root, f.entities, x.animator, unit * players[i].size)
        } }
    }
    private val leader: Actor by lazy {
        val k = robotScale / grown * grown.coerceIn(0.75f, 1.3f)
        if (puppet != null) PuppetActor(puppet, IntArray(0), k, false) else if (motions != null) BodyActor(engine, robot.root, motions, IntArray(0), k) else RobotActor(engine, robot.root, robot.entities, animator, k)
    }
    private val grown = size
    /** Pemain adegan ini, urut nomornya di koreografi. */
    private var crew = emptyList<Actor>()
    private var held: Items? = null
    private var flashes: Items? = null
    /** Geseran, kenaikan, dan ukuran benda utama serta setengah lebar panggung selama rombongan bermain. */
    private var floor = floatArrayOf(0f, 0f, 1f, 0f)

    private fun copies(source: ByteArray, into: Array<FilamentInstance?>, line: Float? = null): FilamentAsset? {
        val glb = dress(source, line); val a = runCatching { loader.createInstancedAsset(ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() }, into) }.getOrNull() ?: return null
        resources.loadResources(a); a.releaseSourceData(); engine.flush(); return a
    }

    /** Yang tidak bermain di adegan ini dikeluarkan dari panggung, jadi tidak ikut membebani gambarnya. */
    private fun gather(who: List<Int>) {
        for (a in crew) if (a !== leader) scene.removeEntities(a.entities)
        floor = floatArrayOf(0f, 0f, 1f, 0f); val most = if (gentle) 6 else 13
        crew = if (who.isEmpty()) emptyList() else who.take(most).mapNotNull { if (it < 0) leader else actors.getOrNull(it) }
        for (a in crew) { a.reset(); if (a !== leader) scene.addEntities(a.entities) }
    }

    /** Tiruan kecil benda utamanya untuk dipegang, dan kilatan untuk perkelahian. */
    private fun equip(s: Shot, file: ByteArray?) {
        for (x in listOfNotNull(held, flashes)) { scene.removeEntities(x.asset.entities); loader.destroyAsset(x.asset) }
        held = null; flashes = null; if (crew.isEmpty()) return
        val many = when (s.play) { Play.MEMEGANG, Play.BERBARIS -> crew.size; Play.MENYERAHKAN, Play.MENGEJAR -> 1; else -> 0 }
        if (many > 0) {
            // Model yang berat cukup dipegang beberapa orang saja.
            val heavy = photoTexture == null && file != null && file.size > 3_000_000; val kin = arrayOfNulls<FilamentInstance>(if (heavy) minOf(many, 3) else many)
            val glb = if (photoTexture != null) Native.mesh("quad", 0, 0) else file?.takeIf { it.size < 24_000_000 } ?: Native.mesh((if (s.subject == Prop.KHUSUS) Prop.BINTANG else s.subject).name, 0, 0)
            copies(glb, kin, if (photoTexture != null) null else LINE)?.let { a ->
                if (photoTexture != null) for (x in kin) bind(x!!.materialInstances, photoTexture)
                scene.addEntities(a.entities); held = Items(engine, a, kin, if (photo != null) photo.width.toFloat() / photo.height else 1f)
            }
        }
        if (s.play == Play.BERTARUNG) { val kin = arrayOfNulls<FilamentInstance>(crew.size / 2 + 1); copies(Native.mesh("bit:LEDAKAN|", 0, 0), kin)?.let { a ->
            for (x in kin) for (m in x!!.materialInstances) m.setParameter("baseColorFactor", 3.2f, 2.1f, 0.6f, 0.95f)
            engine.renderableManager.run { for (e in a.renderableEntities) getInstance(e).let { setCastShadows(it, false); setCulling(it, false) } }
            scene.addEntities(a.entities); flashes = Items(engine, a, kin)
        } }
    }

    private val sparks = mutableListOf<FloatArray>()
    private fun direct(s: Shot, t: Float, talk: Float) {
        val q = Native.motion(3, s.play.name, floatArrayOf(crew.size.toFloat(), t, seconds)); q.copyInto(floor, 0, 0, 4); held?.start(); sparks.clear()
        for ((i, a) in crew.withIndex()) {
            val o = 4 + i * 13; val k = (a.unit * q[o + 5]).coerceAtLeast(1e-5f); val clip = CLIPS[q[o + 6].toInt()]
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, q[o], q[o + 1] + 0.02f, q[o + 2]); Matrix.rotateM(m, 0, q[o + 3], 0f, 1f, 0f); Matrix.rotateM(m, 0, q[o + 4], 0f, 0f, 1f); Matrix.scaleM(m, 0, k, k, k)
            val mouth = if (a === leader) talk else if (clip == "Talking") 0.5f + 0.5f * sin(t * 13f + i) else 0f
            a.show(m.copyOf(), clip, q[o + 7], t, mouth, floatArrayOf(if (s.play == Play.BERTARUNG || s.mood == Mood.MARAH) 0.8f else 0f, if (s.play == Play.TERKEJUT || clip == "Death") 0.8f else 0f, if (s.mood == Mood.SEDIH) 0.8f else 0f))
            if (q[o + 12] == 1f) held?.put(q[o + 8], q[o + 9], q[o + 10], q[o + 11], q[o + 3]) else if (q[o + 12] == 2f) sparks += q.copyOfRange(o + 8, o + 12)
        }
        held?.finish()
    }

    /** Menyingkirkan benda lain dan mendudukkan kamera di depan pemandunya. */
    fun alone() { for (x in bodies) scene.removeEntities(x.entities); lead = 0f; heroWide = 0.6f; heroHigh = ROBOT_HEIGHT / 2 }

    private fun build(s: Shot, index: Int, file: ByteArray?, more: List<ByteArray?>, cues: List<Float>): Boolean {
        val look = looks.getValue(s.setting)
        lead = if (index % 2 == 0) 1f else -1f
        for (a in world.map { it.asset } + bodies + grains.map { it.asset } + guests.mapNotNull { it?.asset } + listOfNotNull(halo)) { scene.removeEntities(a.entities); loader.destroyAsset(a) }
        for (p in pills.filterNotNull()) { overlayScene.removeEntities(p.quad.entities); loader.destroyAsset(p.quad); engine.destroyTexture(p.picture) }
        pieces = emptyList()
        val placed = mutableListOf<Placed>()
        fun put(glb: ByteArray, x: Float, y: Float, z: Float, size: Float, floats: Boolean = false, delay: Float = -1f, orbit: Float = -1f, lively: Boolean = false, line: Float = LINE) {
            val a = load(glb, line)
            scene.addEntities(a.entities)
            placed += Placed(a, x, y, z, size, floats, delay, orbit = orbit, lively = lively)
        }
        put(Native.mesh("place:${s.setting.name}", accent, index), 0f, 0f, 0f, 1f, line = PLACE_LINE)
        val leads = s.robot == Presenter.UTAMA
        // Barisan, tumpukan, dan pilinan memakai satu model yang digambar berkali-kali, jadi memorinya tidak berlipat.
        val copies = if (photoTexture != null) 1 else COPIES[s.action] ?: 1
        val kin = arrayOfNulls<FilamentInstance>(copies)
        fun many(glb: ByteArray): FilamentAsset? {
            if (copies == 1) return runCatching { load(glb, LINE) }.getOrNull()
            return copies(glb, kin, LINE)
        }
        val model = file?.let(::many)
        hero = model
        // Hewan dari gudang membawa banyak gerak yang tidak boleh ditumpuk; model buatan sendiri memecah satu gerak ke beberapa animasi.
        moves = model?.let(::calm).orEmpty()
        val cast = mutableListOf<Star>(); val held = mutableListOf<FilamentAsset>()
        val subject = if (s.subject == Prop.KHUSUS) Prop.BINTANG else s.subject
        fun star(a: FilamentAsset, high: Float, wide: Float, floats: Boolean) {
            scene.addEntities(a.entities); held += a
            val box = a.boundingBox; val half = box.halfExtent
            val size = minOf(high / (half[1] * 2).coerceAtLeast(1e-5f), wide / (maxOf(half[0], half[2] * 0.8f) * 2).coerceAtLeast(1e-5f))
            for (rank in 0 until copies) cast += Star(if (copies == 1) a.root else kin[rank]!!.root, size, box.center.copyOf(), half[1] * size, floats, rank, wide = maxOf(half[0], half[2] * 0.8f) * size)
        }
        val busy = crew.isNotEmpty(); val crowd = busy || more.any { it != null }; val high = if (leads) 0.85f else if (crowd) 1.5f else 1.7f; val wide = if (leads) 0.8f else if (crowd) 1.35f else 1.6f
        if (photoTexture != null) {
            // Foto produk menjadi benda utamanya.
            val board = load(Native.mesh("quad", 0, 0)); bind(board, photoTexture); scene.addEntities(board.entities); held += board
            val ratio = photo!!.width.toFloat() / photo.height; val tall = minOf(high / 2, wide / 2 / ratio)
            cast += Star(board.root, tall, FloatArray(3), tall, true, 0, ratio, tall * ratio)
        } else {
            val (h, w) = when (s.action) { Action.BERBARIS -> 0.5f to 0.42f; Action.TUMPUK -> 0.27f to 0.6f; Action.SPIRAL -> 0.3f to 0.3f; else -> 1f to 1f }
            val body = model ?: checkNotNull(many(Native.mesh((if (copies == 1) "split:" else "") + subject.name, 0, 0)))
            star(body, high * h, wide * w, model == null && copies == 1 && subject in FLOATING)
            if (copies == 1) take(body)
        }
        stars = cast; bodies = held
        heroHigh = when (s.action) { Action.TUMPUK -> cast[0].half * 4; Action.SPIRAL -> 1f; else -> cast.maxOf { it.half } }
        heroWide = when (s.action) { Action.BERBARIS -> 1.3f; Action.SPIRAL -> 1f; else -> cast.maxOf { it.wide } }
        halo = if (!neon) null else load(Native.mesh("halo", PILLS[index % PILLS.size], 0)).also { h -> scene.addEntities(h.entities); engine.renderableManager.run { for (e in h.renderableEntities) getInstance(e).let { setCastShadows(it, false); setCulling(it, false) } } }
        // Benda tambahan mengapit benda utama; sisi pemandunya dikosongkan.
        val free = if (busy) listOf(-lead to -1f, lead to -1f) else when (s.robot) { Presenter.TIDAK_ADA -> listOf(-lead to 1f, lead to 1f, -lead to -1f); Presenter.DI_SAMPING -> listOf(-lead to 1f, lead to -1f, -lead to -1f); Presenter.UTAMA -> listOf(lead to -1f) }
        guests = more.take(free.size).mapIndexed { k, b ->
            val a = b?.let { runCatching { load(it, LINE) }.getOrNull() } ?: return@mapIndexed null
            val (x, z) = free[k]; val front = z > 0; val box = a.boundingBox; val half = box.halfExtent
            val size = minOf((if (front) 0.8f else 1.15f) / (half[1] * 2).coerceAtLeast(1e-5f), (if (front) 0.72f else 1f) / (maxOf(half[0], half[2]) * 2).coerceAtLeast(1e-5f))
            scene.addEntities(a.entities)
            Guest(a, x * (if (front || busy) 0.86f else 1.12f), if (front) 0.95f else -1.15f, size, box.center.copyOf(), half[1] * size, maxOf(half[0], half[2]) * size, cues.getOrElse(k) { 0.15f + k * 0.2f }, calm(a), if (busy) 1.35f else 0f)
        }

        pills = if (!neon) emptyList() else guests.mapIndexed { k, g -> s.extras.getOrNull(k)?.say?.trim()?.takeIf { g != null && it.isNotEmpty() }?.let { pill(it, k) } }

        // Benda pendukung mengapit benda utama; saat mengorbit mereka mengelilinginya.
        val groundSpots = if (crowd) listOf(-1.75f to -1.9f, 1.75f to -1.9f) else listOf(-0.92f to -0.8f, 0.92f to -0.8f, -0.66f to 0.95f, 0.66f to 0.95f).let { if (s.robot == Presenter.DI_SAMPING) it.take(2) + (if (index % 2 == 0) it[2] else it[3]) else it }
        val airSpots = listOf(-0.8f to 1.9f, 0.8f to 2f, -0.95f to 1.3f, 0.95f to 1.35f)
        var g = index; var f = index
        val props = s.props.filter { it != Prop.KHUSUS }.take(if (crowd) 2 else 4)
        props.forEachIndexed { i, p ->
            val delay = 0.15f + i * 0.18f; val glb = Native.mesh(p.name, 0, 0)
            if (s.action == Action.MENGORBIT) put(glb, 0f, 0.95f, 0f, 0.42f, true, delay, orbit = i.toFloat() / props.size)
            else if (p in FLOATING) airSpots[f++ % 4].let { (x, y) -> put(glb, x, y, -0.45f, 0.5f, true, delay, lively = true) }
            else groundSpots[g++ % groundSpots.size].let { (x, z) -> put(glb, x, 0f, z, if (z > 0) 0.4f else 0.6f, false, delay, lively = true) }
        }
        grains = buildList {
            if (s.effect != Effect.TIDAK_ADA) add(scatter(s.effect, COUNTS[s.effect] ?: 56))
            // Api dan ledakan yang nyata selalu berasap dan melempar bara.
            if (s.effect == Effect.API || s.effect == Effect.LEDAKAN) { add(scatter(Effect.ASAP, 14)); add(scatter(Effect.PERCIKAN, 26)) }
            else if (s.effect !in WEATHER && s.effect !in CALMING) add(scatter(Effect.TIDAK_ADA, 22))
        }
        world = placed

        val sky = Bitmap.createBitmap(4, 256, Bitmap.Config.ARGB_8888)
        Canvas(sky).drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 170f, look.top or OPAQUE, look.bottom or OPAQUE, Shader.TileMode.CLAMP)
        })
        TextureHelper.setBitmap(engine, skyTexture, 0, sky)

        val sunRgb = linear(look.sun)
        engine.lightManager.destroy(sun)
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(sunRgb[0], sunRgb[1], sunRgb[2]).intensity(look.lux)
            .direction(-0.45f, -1f, -0.65f).castShadows(true)
            .shadowOptions(LightManager.ShadowOptions().apply { mapSize = if (gentle) 1024 else 2048; shadowFar = 22f; shadowBulbRadius = 0.09f; stable = true }).build(engine, sun)
        ambient?.let(engine::destroyIndirectLight)
        val up = linear(look.top); val down = linear(look.bottom)
        // Dua pita spherical harmonics: cahaya langit dari atas, pantulan tanah dari bawah.
        val sh = FloatArray(12)
        for (c in 0..2) { sh[c] = 0.35f + (up[c] + down[c]) * 0.35f; sh[3 + c] = 0.12f + (up[c] - down[c]) * 0.1f }
        val old = reflections; reflections = mirror(look)
        ambient = IndirectLight.Builder().reflections(reflections!!).irradiance(2, sh).intensity(look.lux * look.fill).build(engine)
        old?.let(engine::destroyTexture)
        // Mesin rendernya sendiri yang mengalikan warna ini dengan terangnya lingkungan.
        view.fogOptions = View.FogOptions().apply { enabled = look.haze > 0f && !flat; distance = 9f; cutOffDistance = 58f; maximumOpacity = 0.85f; density = look.haze; heightFalloff = 0.02f; color = linear(look.fog); fogColorFromIbl = false }
        scene.indirectLight = ambient
        return file == null || model != null
    }

    /** Lingkungan yang terpantul di benda, enam sisi kubus dari core/src/place.rs. */
    private fun mirror(look: Look): Texture {
        val all = ByteBuffer.wrap(Native.mesh("light", look.top, look.bottom)); val levels = 7
        val t = Texture.Builder().width(1 shl (levels - 1)).height(1 shl (levels - 1)).levels(levels).sampler(Texture.Sampler.SAMPLER_CUBEMAP).format(Texture.InternalFormat.RGBA16F).build(engine)
        var at = 0
        for (level in 0 until levels) {
            val side = 1 shl (levels - 1 - level); val face = side * side * 8; val part = ByteBuffer.allocateDirect(face * 6).order(ByteOrder.nativeOrder())
            all.position(at).limit(at + face * 6); part.put(all).flip(); all.clear(); at += face * 6
            // Bukan versi 3D-nya: JNI Filament 1.66 membagi tinggi dua kali di tingkat selain nol, lalu berhenti mendadak.
            @Suppress("DEPRECATION") t.setImage(engine, level, Texture.PixelBufferDescriptor(part, Texture.Format.RGBA, Texture.Type.HALF), IntArray(6) { it * face })
        }
        return t
    }

    /** Gerak yang pantas diulang terus dari sebuah model. */
    private fun calm(model: FilamentAsset): List<Int> {
        val a = model.instance.animator; val names = List(a.animationCount) { a.getAnimationName(it).lowercase() }
        val best = CALM.firstNotNullOfOrNull { k -> names.indexOfFirst { k in it }.takeIf { it >= 0 } }
        return if (best != null) listOf(best) else if (names.any { n -> HARSH.any { it in n } }) emptyList() else names.indices.toList()
    }
    private fun play(asset: FilamentAsset, which: List<Int>, t: Float) {
        val a = asset.instance.animator
        for (i in which) a.applyAnimation(i, t % a.getAnimationDuration(i).coerceAtLeast(0.01f))
        if (a.animationCount > 0) a.updateBoneMatrices()
    }

    private fun scatter(effect: Effect, count: Int): Grains {
        val glb = dress(Native.mesh("bit:${effect.name}|${sprites[effect.name].orEmpty()}", 0, 0), if (effect in SOLID) 0f else null); val each = arrayOfNulls<FilamentInstance>(count)
        val asset = checkNotNull(loader.createInstancedAsset(ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() }, each)) { "Partikel tidak bisa dimuat" }
        resources.loadResources(asset); asset.releaseSourceData(); scene.addEntities(asset.entities)
        val colors = TINTS[effect]
        if (effect in SOLID && colors != null) for ((i, x) in each.withIndex()) { val c = linear(colors[i % colors.size]); for (mat in x!!.materialInstances) mat.setParameter("baseColorFactor", c[0], c[1], c[2], 1f) }
        engine.renderableManager.run { for (e in asset.renderableEntities) getInstance(e).let { setCastShadows(it, false); setCulling(it, false) } }
        // Koin dan hati memakai model benda aslinya yang besarnya sekitar satu satuan.
        return Grains(asset, each, effect, box(asset))
    }
    private fun box(a: FilamentAsset) = 1f / (a.boundingBox.halfExtent.max() * 2).coerceAtLeast(1e-5f)

    /** Merender satu frame. [t] detik sejak awal shot, [progress] 0..1, [talk] kekerasan suara. */
    fun frame(t: Float, progress: Float, talk: Float, ptsNanos: Long) {
        val s = shot!!
        // Gambar kartun biasa digerakkan 12 gambar per detik, jadi badannya ikut melangkah begitu.
        val beat = if (flat) kotlin.math.floor(t * 12f) / 12f else t
        if (crew.isNotEmpty()) direct(s, beat, talk)
        if (leader !in crew) pose(s, beat, talk)
        for (p in world) {
            val pop = if (p.delay < 0) 1f else popIn((t - p.delay) / 0.38f)
            val bob = if (p.floats) 0.07f * sin(t * 2.3f + p.x * 3) else 0f
            val turn = if (p.floats) 24f * sin(t * 1.5f + p.x) else if (p.lively) 10f * sin(t * 1.9f + p.x * 5) else 0f
            if (p.orbit >= 0) { val a = (p.orbit + t * 0.16f) * 2 * PI.toFloat(); transform(p.asset.root, 0.98f * sin(a), p.y + 0.22f * cos(a), 0.95f * cos(a), p.size * pop.coerceAtLeast(0.001f), t * 60f) }
            // Benda pendukung ikut hidup: sesekali melompat kecil, bergantian.
            else { val hop = if (p.lively && !p.floats) maxOf(0f, sin(t * 3f + p.x * 4 + p.z)).pow(6) * 0.12f else 0f; transform(p.asset.root, p.x, p.y + bob + hop, p.z, p.size * pop.coerceAtLeast(0.001f), turn, p.center) }
        }
        middle.fill(0f)
        for (x in stars) act(x, t)
        val split = stars.size == 1 && divide(t, bodies[0].boundingBox.halfExtent[1])
        if (!split) hero?.takeIf { stars.size == 1 }?.let { play(it, moves, t) }
        halo?.let { val u = (t / 0.95f).coerceIn(0f, 1f); val r = if (u >= 1f) 1e-4f else 0.3f + 7f * (1 - (1 - u) * (1 - u)); transform(it.root, 0f, 0.03f, 0f, r, 0f) }
        for (g in guests) if (g != null) {
            // Muncul saat disebut, melompat kecil sekali, lalu bergoyang pelan.
            val u = t - g.cue; val pop = popIn((u + 0.05f) / 0.4f).coerceAtLeast(0.001f); val hop = if (u in 0.35f..0.95f) 0.22f * sin((u - 0.35f) / 0.6f * PI.toFloat()) else 0f
            transform(g.asset.root, g.x, g.y + g.high * pop + 0.01f + hop, g.z, g.size * pop, 14f * sin(t * 1.2f + g.x * 3), g.center)
            play(g.asset, g.moves, t)
        }
        aim(t); label(t)
        // Setelah kameranya diam di tempat, karena gambar partikel harus menghadap ke sana.
        for (g in grains) fly(g, t)
        flashes?.let { f -> f.start(); for (x in sparks) f.put(x[0], x[1], x[2], x[3], camYaw, -camPitch, false); f.finish() }
        renderer.beginFrame(swapChain, ptsNanos)
        renderer.setPresentationTime(ptsNanos)
        renderer.render(view)
        renderer.render(overlayView)
        renderer.endFrame()
        engine.flushAndWait()
    }

    private fun pose(s: Shot, t: Float, talk: Float) {
        if (puppet != null) { perform(puppet, s, t, talk); return }
        if (motions != null) { invite(motions, s, t, talk); return }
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
        val pop = popIn((t + 0.3f) / 0.45f)
        when (s.robot) {
            Presenter.UTAMA -> transform(robot.root, -0.32f * lead, 0.02f, 0f, robotScale * 0.88f * pop, 0f)
            // Pemandu kecil di depan samping, menghadap serong ke benda yang dijelaskan.
            Presenter.DI_SAMPING -> transform(robot.root, 0.62f * lead, 0.02f, 0.9f, robotScale * 0.38f * pop, -35f * lead)
            Presenter.TIDAK_ADA -> transform(robot.root, 0f, -30f, 0f, robotScale, 0f)
        }
    }

    /** Pemandu bersendi: geraknya mengikuti naskah, terbang bila bisa, dan mengeluarkan jurusnya di adegan marah. */
    private fun perform(who: Puppet, s: Shot, t: Float, talk: Float) {
        val lasts = who.lasts("Power"); val cycle = lasts + 1.1f
        var air = 0f; var lift = 0f; var twist = 0f; var at = t
        val rest = if (talk > 0.04f || s.robot != Presenter.TIDAK_ADA) "Talking" else "Idle"
        fun once(name: String): String { val end = who.lasts(name); return if (t < end) name else { at = t - end; rest } }
        val name = if ((s.mood == Mood.MARAH || s.move == Move.MEMUKUL) && who.strikes) { at = t % cycle; if (at < lasts) { twist = 38f * lead; "Power" } else { at = t; rest } }
        else when (s.move) {
            Move.DIAM -> rest
            Move.JALAN -> "Walking"
            Move.LARI -> if (who.flies) { air = 1f; twist = 52f * lead; "Flying" } else "Running"
            Move.LOMPAT -> if (who.flies) { air = 1f; "Hovering" } else once("Jump")
            Move.JOGET -> "Dance"; Move.DUDUK -> "Sitting"; Move.JATUH -> "Death"; Move.MEMUKUL -> once("Punch")
            Move.MELAMBAI -> once("Wave"); Move.MENGANGGUK -> once("Yes"); Move.MENGGELENG -> once("No"); Move.JEMPOL -> once("ThumbsUp")
        }
        if (air > 0f) { val u = (t / 0.8f).coerceIn(0f, 1f); lift = u * u * (3 - 2 * u) * 0.42f + 0.05f * sin(t * 2.2f) * u }
        val (x, z, size) = when (s.robot) {
            Presenter.UTAMA -> Triple(-0.32f * lead, 0f, LEADING)
            Presenter.DI_SAMPING -> { twist -= 35f * lead; Triple(0.62f * lead, 0.9f, 0.38f) }
            Presenter.TIDAK_ADA -> Triple(0f, 0f, 0f)
        }
        val k = (robotScale * size * popIn((t + 0.3f) / 0.45f)).coerceAtLeast(1e-5f)
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, if (size == 0f) -30f else 0.02f + lift * size, z)
        Matrix.rotateM(m, 0, twist, 0f, 1f, 0f); Matrix.scaleM(m, 0, k, k, k)
        who.show(m.copyOf(), name, at, t, talk * 1.2f + if (s.mood == Mood.KAGET) 0.5f else 0f, 0f, if (size == 0f) 0f else air)
    }

    /** Pemandu unggahan jarang punya semua gerak robot, jadi yang tidak ada diwakili gerak badannya. */
    private fun invite(who: Motions, s: Shot, t: Float, talk: Float) {
        val own = when (s.move) {
            Move.DIAM -> who.idle; Move.JALAN -> who.walk; Move.LARI -> who.find("run") ?: who.walk; Move.DUDUK -> who.sit; Move.MELAMBAI -> who.wave
            Move.MENGANGGUK -> who.nod; Move.MENGGELENG -> who.shake; Move.JEMPOL -> who.cheer; Move.JOGET -> who.find("dance"); Move.LOMPAT -> who.find("jump")
            Move.MEMUKUL -> who.find("punch", "attack"); Move.JATUH -> who.find("death", "fall")
        }
        who.play(own, t)
        var hop = 0f; var lean = 1.5f * sin(t * 2f) + 5f * talk * sin(t * 9f); var twist = 6f * sin(t * 1.1f)
        if (own == null) when (s.move) {
            Move.JALAN, Move.LARI -> { hop = 0.07f * kotlin.math.abs(sin(t * 8f)); lean = 5f * sin(t * 8f) }
            Move.JOGET -> { hop = 0.08f * kotlin.math.abs(sin(t * 6f)); lean = 9f * sin(t * 6f); twist = 25f * sin(t * 3f) }
            Move.LOMPAT -> hop = 0.4f * maxOf(0f, sin(t * 4.2f))
            Move.MENGGELENG -> twist = 18f * sin(t * 6f)
            else -> Unit
        }
        val pop = popIn((t + 0.3f) / 0.45f).coerceAtLeast(0.001f)
        val (x, z, size) = when (s.robot) {
            Presenter.UTAMA -> Triple(-0.32f * lead, 0f, LEADING)
            Presenter.DI_SAMPING -> { twist -= 35f * lead; Triple(0.62f * lead, 0.9f, 0.38f) }
            Presenter.TIDAK_ADA -> Triple(0f, 0f, 0f)
        }
        val k = robotScale * size * pop
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, x, if (size == 0f) -30f else 0.02f + hop * size, z)
        Matrix.rotateM(m, 0, twist, 0f, 1f, 0f); Matrix.rotateM(m, 0, lean, 0f, 0f, 1f)
        Matrix.scaleM(m, 0, k.coerceAtLeast(1e-5f), k.coerceAtLeast(1e-5f) * (1 + 0.05f * talk), k.coerceAtLeast(1e-5f))
        Matrix.translateM(m, 0, -who.center[0], who.half[1] - who.center[1], -who.center[2])
        engine.transformManager.run { setTransform(getInstance(robot.root), m) }
    }

    /** Animasi model yang dimainkan. */
    private var moves = emptyList<Int>()

    /** 1 atau -1: sisi tempat robot berdiri, berganti tiap adegan. */
    private var lead = 1f

    /** Gerak benda utama yang menggambarkan kejadian di kalimatnya; koreografinya dihitung inti Rust. */
    private fun act(x: Star, t: Float) {
        val q = Native.motion(0, action.name, floatArrayOf(t, seconds, number.toFloat(), x.rank.toFloat(), x.half, x.wide, lead, if (shot!!.robot == Presenter.UTAMA) 1f else 0f, if (x.floats) 1f else 0f, if (x.stretch != 1f || photoTexture != null || flat) 1f else 0f, if (last) 1f else 0f))
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, q[0] + floor[0], q[1] * floor[2] + floor[1], q[2])
        Matrix.scaleM(m, 0, floor[2], floor[2], floor[2]); Matrix.rotateM(m, 0, q[6], 0f, 0f, 1f); Matrix.rotateM(m, 0, q[7], 1f, 0f, 0f); Matrix.rotateM(m, 0, q[5], 0f, 1f, 0f)
        Matrix.scaleM(m, 0, x.size * q[3] * x.stretch, x.size * q[4], x.size * q[3])
        Matrix.translateM(m, 0, -x.center[0], -x.center[1], -x.center[2])
        engine.transformManager.run { setTransform(getInstance(x.root), m) }
        // Kamera dan partikel mengikuti bendanya, tetapi tidak ikut keluar panggung saat ia datang dan pergi.
        middle[0] += q[0].coerceIn(-0.7f, 0.7f) / stars.size; middle[1] += floor[1] / stars.size + q[1].coerceIn(x.half * 0.5f, x.half + 1f) / stars.size
    }

    /** Satu bagian benda: letak aslinya, letak induknya yang dibalik, dan titik tengahnya, semuanya di ruang model. */
    private class Piece(val at: Int, val rest: FloatArray, val home: FloatArray, val up: FloatArray, val center: FloatArray)
    private var pieces = emptyList<Piece>()
    private var pieceIn = FloatArray(3)

    /** Bagian yang bisa dilepas satu per satu. Model berkulit satu kesatuan, jadi tidak dipecah. */
    private fun take(asset: FilamentAsset) {
        pieces = emptyList(); val tm = engine.transformManager; val box = asset.boundingBox; val half = box.halfExtent[1].coerceAtLeast(1e-5f)
        if (asset.instance.skinCount > 0) return
        Matrix.setIdentityM(m, 0); tm.setTransform(tm.getInstance(asset.root), m)
        val all = asset.renderableEntities.toSet()
        fun inside(e: Int): Boolean { var up = tm.getParent(tm.getInstance(e)); while (up != 0 && up != asset.root) { if (up in all) return true; up = tm.getParent(tm.getInstance(up)) }; return false }
        val own = all.filterNot(::inside); if (own.size !in 3..60) return
        val aabb = com.google.android.filament.Box()
        val list = own.map { e ->
            val i = tm.getInstance(e); val rest = tm.getTransform(i, FloatArray(16)); val home = tm.getWorldTransform(i, FloatArray(16)); val up = FloatArray(16); val inverse = FloatArray(16)
            tm.getWorldTransform(tm.getInstance(tm.getParent(i)), up); if (!Matrix.invertM(inverse, 0, up, 0)) return
            engine.renderableManager.run { getAxisAlignedBoundingBox(getInstance(e), aabb) }
            val c = FloatArray(4); Matrix.multiplyMV(c, 0, home, 0, floatArrayOf(aabb.center[0], aabb.center[1], aabb.center[2], 1f), 0)
            Piece(e, rest, home, inverse, c)
        }
        pieceIn = floatArrayOf(0f, 0f, number.toFloat()) + list.flatMap { p -> List(3) { (p.center[it] - box.center[it]) / half } }.toFloatArray()
        pieces = list
    }

    /** Memasang atau menguraikan bagian-bagian benda. false bila bendanya sedang utuh. */
    private fun divide(t: Float, half: Float): Boolean {
        if (pieces.isEmpty()) return false
        pieceIn[0] = t; pieceIn[1] = seconds
        val v = Native.motion(1, action.name, pieceIn); val tm = engine.transformManager
        val whole = v.size != pieces.size * 5 || pieces.indices.all { i -> v[i * 5 + 3] > 0.999f && (0..2).all { kotlin.math.abs(v[i * 5 + it]) < 1e-3f } }
        if (whole) { if (apart) { for (p in pieces) tm.setTransform(tm.getInstance(p.at), p.rest); apart = false }; return false }
        apart = true
        for ((i, p) in pieces.withIndex()) {
            val o = i * 5; val k = v[o + 3].coerceAtLeast(1e-3f)
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, p.center[0] + v[o] * half, p.center[1] + v[o + 1] * half, p.center[2] + v[o + 2] * half)
            Matrix.rotateM(m, 0, v[o + 4], 0.3f, 1f, 0.2f); Matrix.scaleM(m, 0, k, k, k); Matrix.translateM(m, 0, -p.center[0], -p.center[1], -p.center[2])
            Matrix.multiplyMM(one, 0, m, 0, p.home, 0); Matrix.multiplyMM(two, 0, p.up, 0, one, 0); tm.setTransform(tm.getInstance(p.at), two)
        }
        return true
    }
    private val one = FloatArray(16)
    private val two = FloatArray(16)
    private var apart = false
    private var action = Action.MUNCUL
    private var number = 0
    private var last = false
    /** Aset pemilik [stars]; kembarannya berbagi satu aset. */
    private var bodies = listOf<FilamentAsset>()
    private var halo: FilamentAsset? = null

    /** Label bercahaya di atas benda tambahan saat namanya disebut. */
    private class Pill(val quad: FilamentAsset, val picture: Texture, val ratio: Float)
    private var pills = listOf<Pill?>()
    private fun pill(word: String, k: Int): Pill {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD); textSize = 58f }
        val s = word.uppercase(); val w = (paint.measureText(s) + 128).toInt().coerceIn(180, 900); val b = Bitmap.createBitmap(w, 148, Bitmap.Config.ARGB_8888); val c = Canvas(b); val color = PILLS[(k + number) % PILLS.size] or OPAQUE
        paint.color = color; paint.setShadowLayer(26f, 0f, 0f, color); c.drawRoundRect(30f, 30f, w - 30f, 118f, 44f, 44f, paint); paint.clearShadowLayer()
        paint.color = 0xFF06101F.toInt(); paint.textAlign = Paint.Align.CENTER; paint.textScaleX = minOf(1f, (w - 90) / paint.measureText(s)); c.drawText(s, w / 2f, 95f, paint)
        val quad = load(Native.mesh("quad", 1, 0)); val t = Texture.Builder().width(w).height(148).levels(1).sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.RGBA8).build(engine)
        TextureHelper.setBitmap(engine, t, 0, b); bind(quad, t); overlayScene.addEntities(quad.entities)
        engine.renderableManager.run { for (e in quad.renderableEntities) getInstance(e).let { setCastShadows(it, false); setCulling(it, false); setPriority(it, 6) } }
        return Pill(quad, t, w / 148f)
    }
    private fun label(t: Float) {
        for ((k, p) in pills.withIndex()) {
            val g = guests.getOrNull(k); if (p == null || g == null) continue
            val pop = popIn((t - g.cue - 0.12f) / 0.3f); val at = floatArrayOf(g.x, g.y + g.high * 2 + 0.16f, g.z, 1f); val r = FloatArray(4); Matrix.multiplyMV(r, 0, project, 0, at, 0)
            val on = pop > 0.01f && r[3] > 0.2f && (t < seconds - 0.25f || last); val high = 0.046f * pop
            // Lebar layar lebih sempit daripada tingginya, jadi lebarnya dikoreksi supaya tulisannya tidak gepeng.
            val wide = high * p.ratio * height / width; val x = (r[0] / r[3]).coerceIn(-0.96f + wide, maxOf(-0.96f + wide, 0.96f - wide)); val y = (r[1] / r[3]).coerceIn(-0.3f, 0.5f)
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, if (on) x else 9f, y, 0.2f); Matrix.scaleM(m, 0, wide.coerceAtLeast(1e-4f), high.coerceAtLeast(1e-4f), 1f)
            engine.transformManager.run { setTransform(getInstance(p.quad.root), m) }
        }
    }
    private val project = FloatArray(16)
    /** Titik tengah benda utama pada gambar ini; asal percikan, asap, dan api. */
    private val middle = FloatArray(2)

    /** Tiap butir bergerak menurut waktu dan nomornya saja, jadi hasil rendernya selalu sama. */
    private fun fly(g: Grains, t: Float) {
        val solid = g.effect in SOLID; val colors = TINTS[g.effect]?.map(::linear) ?: listOf(floatArrayOf(1f, 1f, 1f)); val top = middle[1] + heroHigh
        for (i in g.each.indices) {
            val a = noise(i, 1); val b = noise(i, 2); val c = noise(i, 3); val round = a * 2 * PI.toFloat()
            var x = 0f; var y = 0f; var z = 0f; var size = 0.05f; var turn = 0f; var roll = 0f
            // Bidang bergambar juga punya lebar, kepekatan, dan panas; tebal 1 berarti sepekat gambarnya.
            var slim = 1f; var alpha = 1f; var heat = 1f; var stands = false; var color = colors[i % colors.size]
            fun down(speed: Float, sway: Float) { x = -1.9f + 3.8f * a + sway * sin(t * 1.6f + b * 9); y = 3.5f - (t * speed * (0.8f + 0.4f * b) + c * 3.9f) % 3.9f; z = -2.2f + 3.8f * b }
            fun up(speed: Float, spread: Float, base: Float, rise: Float = 1.9f): Float { val u = (t * speed * (0.7f + 0.6f * b) + c) % 1f; x = middle[0] + spread * (0.35f + u * 0.8f) * cos(round + t * 0.4f); z = spread * (0.35f + u * 0.8f) * sin(round + t * 0.4f); y = base + u * rise; return u }
            fun burst(period: Float, reach: Float): Float { val u = ((t + c * 0.15f) % period) / period; val far = reach * (1 - (1 - u) * (1 - u)) * (0.5f + 0.5f * b); val lift = (c - 0.25f) * 1.5f; x = middle[0] + far * cos(round); z = far * sin(round) + 0.3f; y = middle[1] + far * lift - u * u * 0.6f; roll = Math.toDegrees(-kotlin.math.atan2(cos(round), lift + 0.3f).toDouble()).toFloat(); return u }
            fun fade(u: Float, enter: Float = 0.15f, leave: Float = 0.45f) = minOf(1f, u / enter) * minOf(1f, (1 - u) / leave)
            fun blend(p: FloatArray, q: FloatArray, k: Float) = FloatArray(3) { p[it] + (q[it] - p[it]) * k.coerceIn(0f, 1f) }
            when (g.effect) {
                Effect.TIDAK_ADA -> { x = -1.6f + 3.2f * a + 0.2f * sin(t * 0.5f + c * 7); y = 0.2f + 2.9f * b + 0.12f * sin(t * 0.8f + a * 9); z = -1.7f + 2.6f * c; size = 0.13f; alpha = maxOf(0f, sin(t * 2f + a * 20)).pow(2) * 0.8f; heat = 1.6f }
                Effect.KILAU -> { val r = 0.75f + 0.65f * b; x = middle[0] + r * cos(round); y = middle[1] + (c - 0.4f) * 2f; z = r * sin(round); val k = maxOf(0f, sin(t * 3.4f + a * 30)).pow(3); size = 0.42f * k + 0.02f; roll = t * 50; heat = 2.4f; alpha = k }
                Effect.HUJAN -> { down(5.6f, 0f); size = 0.42f; slim = 0.35f; roll = 3f; alpha = 0.7f }
                Effect.SALJU -> { down(0.7f, 0.2f); size = 0.06f + 0.07f * c * c; alpha = 0.95f; heat = 1.1f }
                Effect.DAUN -> { down(0.85f, 0.34f); size = 0.13f; turn = t * 120 + a * 360; roll = 40 * sin(t * 2 + b * 9) }
                Effect.CONFETTI -> { down(1.5f, 0.2f); size = 0.09f; turn = t * 260 + a * 360; roll = t * 190 + b * 360 }
                Effect.KOIN -> { down(1.9f, 0.05f); size = 0.17f; turn = t * 240 + a * 360 }
                // Lidah api memanas di pangkal, memerah dan mengecil ke atas, dan bergoyang sendiri-sendiri.
                Effect.API -> { val u = up(1.15f, 0.5f, -0.02f, 1.35f); size = (0.62f + 0.3f * c) * (1 - 0.62f * u); slim = 0.8f; roll = 9 * sin(t * 7 + a * 20); alpha = fade(u, 0.12f, 0.6f); color = if (u < 0.35f) blend(colors[2], colors[1], u / 0.35f) else blend(colors[1], colors[0], (u - 0.35f) / 0.5f); heat = 3.2f - 1.8f * u; y += size * 0.45f }
                Effect.ASAP -> { val u = up(0.3f, 0.5f, 0.35f, 2.3f); size = 0.45f + 1.1f * u; roll = a * 360 + t * (12 + 16 * b) * (if (i % 2 == 0) 1 else -1); alpha = fade(u, 0.2f, 0.7f) * 0.7f }
                Effect.KABUT -> { x = -2.6f + (a * 5.2f + t * (0.1f + 0.1f * b)) % 5.2f; y = 0.12f + 0.5f * b; z = -2.4f + 3.4f * c; size = 1.5f + 0.9f * c; roll = a * 360 + t * 4 * (b - 0.5f); alpha = 0.42f * fade((x + 2.6f) / 5.2f, 0.2f, 0.2f) }
                Effect.UAP -> { val u = up(0.42f, 0.2f, top * 0.92f, 1.1f); size = 0.18f + 0.5f * u; roll = a * 360 + t * 20 * (b - 0.5f); alpha = fade(u, 0.2f, 0.7f) * 0.6f }
                Effect.GELEMBUNG -> { val u = up(0.34f, 1.05f, 0f); y += u * 0.7f; size = (0.09f + 0.2f * c * c) * minOf(1f, (1 - u) * 8); alpha = minOf(1f, u * 6) }
                Effect.HATI -> { val u = up(0.4f, 0.95f, 0.2f); size = 0.17f * minOf(1f, u * 6, (1 - u) * 5); turn = 30 * sin(t * 3 + a * 9) }
                Effect.DEBU -> { x = -1.6f + 3.2f * a + 0.35f * sin(t * 0.4f + c * 9); y = 0.1f + 2.4f * b + 0.15f * sin(t * 0.6f + a * 7); z = -1.4f + 2.6f * c; size = 0.03f + 0.05f * c * c; alpha = 0.55f + 0.35f * sin(t + a * 20); heat = 1.3f }
                Effect.LISTRIK -> { val n = (t * 13).toInt() * 97 + i; val q = noise(n, 4) * 2 * PI.toFloat(); val r = 0.45f + 0.45f * noise(n, 5); x = middle[0] + r * cos(q); y = middle[1] + r * sin(q); z = 0.4f * (noise(n, 6) - 0.3f); size = 0.5f + 0.6f * noise(n, 7); slim = 0.7f; roll = Math.toDegrees(q.toDouble()).toFloat() - 90 + 50 * (noise(n, 8) - 0.5f); alpha = if (noise(n, 9) > 0.45f) 1f else 0f; heat = 4f }
                Effect.PERCIKAN -> { val u = burst(1.3f, 1.3f); size = 0.3f * (1 - u * 0.7f); slim = 0.55f; alpha = fade(u, 0.05f, 0.5f); heat = 4f - 2f * u }
                Effect.LEDAKAN -> { val u = burst(2.2f, 1.35f); size = 0.35f + 1.0f * u.pow(0.5f); roll = a * 360 + t * 30 * (b - 0.5f); alpha = fade(u, 0.04f, 0.75f); color = blend(colors[2], colors[0], u * 1.8f); heat = 3.6f * (1 - u).pow(2) + 0.5f }
                // Tirai cahaya berdiri melingkari benda dan berputar pelan.
                Effect.AURA -> { val q = i * 2 * PI.toFloat() / g.each.size + t * 0.5f; val r = maxOf(heroWide, 0.5f) * 1.25f; x = middle[0] + r * cos(q); z = r * sin(q); size = 1.25f + 0.45f * sin(t * 2.4f + a * 20); y = 0.02f + size / 2; slim = 0.42f; stands = true; turn = 90 - Math.toDegrees(q.toDouble()).toFloat(); alpha = 0.65f; heat = 2.2f }
                Effect.KUNANG_KUNANG -> { x = -1.7f + 3.4f * a + 0.4f * sin(t * 0.6f + b * 20); y = 0.25f + 2.2f * b + 0.3f * sin(t * 0.8f + c * 20); z = -1.8f + 2.8f * c + 0.3f * cos(t * 0.5f + a * 20); size = 0.13f + 0.06f * b; alpha = (0.5f + 0.5f * sin(t * (1.5f + b) + a * 40)).pow(2); heat = 3f }
                // Butir air terlempar ke atas lalu jatuh, memanjang searah geraknya.
                Effect.CIPRATAN -> { val u = (t * 0.9f + c * 0.35f) % 1f; val out = 0.25f + 0.75f * b; val rise = 2.6f + 1.5f * a; x = middle[0] + out * u * 1.5f * cos(round); z = out * u * 1.5f * sin(round) + 0.2f; y = 0.15f + rise * u - 3.6f * u * u; size = 0.1f + 0.12f * c; slim = 0.6f; roll = Math.toDegrees(-kotlin.math.atan2(out * 1.5f * cos(round), rise - 7.2f * u).toDouble()).toFloat(); alpha = if (y > 0.02f) fade(u, 0.05f, 0.2f) else 0f; heat = 1.15f }
            }
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z)
            val k = maxOf(size, 0.0005f) * g.size
            if (solid) { Matrix.rotateM(m, 0, roll, 0f, 0f, 1f); Matrix.rotateM(m, 0, turn, 0f, 1f, 0f); Matrix.scaleM(m, 0, k, k, k) }
            else {
                if (stands) Matrix.rotateM(m, 0, turn, 0f, 1f, 0f) else { Matrix.rotateM(m, 0, camYaw, 0f, 1f, 0f); Matrix.rotateM(m, 0, -camPitch, 1f, 0f, 0f); Matrix.rotateM(m, 0, roll, 0f, 0f, 1f) }
                Matrix.scaleM(m, 0, k * slim, k, k)
                // Gambar berwarna milik pemilik tidak diwarnai ulang, hanya diatur terang dan pekatnya.
                for (mat in g.each[i]!!.materialInstances) { val c3 = if (mat.name == "warna") floatArrayOf(1f, 1f, 1f) else color; val h = if (mat.name == "warna") minOf(heat, 1.6f) else heat; mat.setParameter("baseColorFactor", c3[0] * h, c3[1] * h, c3[2] * h, alpha.coerceIn(0f, 1f)) }
            }
            engine.transformManager.run { setTransform(getInstance(g.each[i]!!.root), m) }
        }
    }
    private fun noise(i: Int, salt: Int): Float { var h = i * 374761393 + salt * 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65536f }

    /** Kamera pada detik [t]: potongan yang sedang berjalan membingkai sasarannya, sambil terus bergerak pelan. */
    private fun aim(t: Float) {
        val k = cuts.indexOfLast { it.at <= t }.coerceAtLeast(0); val cut = cuts[k]; val end = cuts.getOrNull(k + 1)?.at ?: seconds
        val p = ((t - cut.at) / (end - cut.at).coerceAtLeast(0.1f)).coerceIn(0f, 1f); val e = p * p * (3 - 2 * p) * 0.6f + p * 0.4f
        fun mix(a: Float, b: Float) = a + (b - a) * e
        val leads = shot?.robot == Presenter.UTAMA; val guest = guests.getOrNull(cut.on - 1).takeIf { cut.on > 0 }
        // Sasaran beserta setengah lebar dan setengah tingginya.
        var tx = 0f; var ty = 0f; var tz = 0f; var wide = 0f; var high = 0f
        if (guest != null) { tx = guest.x; tz = guest.z; ty = guest.y + guest.high; wide = guest.wide * 1.25f; high = guest.high * 1.2f }
        else if (crew.isNotEmpty()) { wide = floor[3] * if (cut.on == 0) 0.72f else 0.9f; high = maxOf(heroHigh * floor[2] + floor[1] / 2, 0.85f); ty = high * 0.92f }
        else if (cut.on == 0 && !leads) { tx = middle[0]; ty = middle[1]; wide = heroWide; high = heroHigh }
        else if (leads) { ty = 0.9f; wide = 0.85f; high = 1.0f }
        else { val beside = guests.any { it != null } || shot?.robot == Presenter.DI_SAMPING; ty = maxOf(heroHigh, middle[1] * 0.9f); wide = if (beside) maxOf(heroWide, 1.12f) else heroWide * 1.12f; high = heroHigh * 1.15f }
        var yaw = 0f; var pitch = 11f; var far = 1f
        when (cut.view) {
            CameraMove.ORBIT -> { yaw = mix(-26f, 24f); pitch = 12f; far = 1.05f }
            CameraMove.MENDEKAT -> { yaw = mix(9f, 3f); far = mix(1.3f, 0.92f) }
            CameraMove.MENJAUH -> { yaw = mix(-4f, -10f); far = mix(0.9f, 1.4f) }
            CameraMove.RENDAH -> { yaw = mix(-20f, 14f); pitch = 1.5f; far = 1.05f }
            CameraMove.TURUN_DARI_ATAS -> { yaw = mix(16f, 4f); pitch = mix(46f, 13f); far = mix(1.25f, 1.05f) }
            CameraMove.CLOSE_UP -> { yaw = mix(-12f, 10f); pitch = 8f; far = mix(0.84f, 0.76f) }
            CameraMove.GESER_SAMPING -> { yaw = mix(-15f, 15f); pitch = 9f; tx += mix(-0.14f, 0.14f) }
        }
        // Sedikit dari atas, supaya barisan belakang rombongan tetap terlihat.
        if (crew.isNotEmpty() && guest == null) { pitch = maxOf(pitch, 13f); if (cut.view == CameraMove.CLOSE_UP) far *= 1.15f }
        // Benda di belakang disorot dari sisi luar, supaya pemandu dan benda di depannya tidak menghalangi.
        if (guest != null && guest.z < 0) yaw = yaw * 0.4f + if (guest.x > 0) 22f else -22f
        // Kedatangan dan kepergian kamera menyambung satu adegan ke adegan berikutnya.
        val move = Native.motion(2, "", floatArrayOf(number.toFloat(), t, seconds, if (neon) 1f else 0f, if (last) 1f else 0f)); yaw += move[0]; far *= move[1]
        if (flat) { yaw *= 0.14f; pitch = 3.5f + pitch * 0.25f }
        camYaw = yaw; camPitch = pitch; val fov = if (flat) FLAT_FOV else FOV
        val slope = kotlin.math.tan(Math.toRadians(fov / 2)).toFloat()
        val away = maxOf(wide / (slope * width / height), high / slope).coerceAtLeast(1.5f) * 1.08f * far + wide * 0.6f
        val a = Math.toRadians(yaw.toDouble()).toFloat(); val b = Math.toRadians(pitch.toDouble()).toFloat()
        // Sasaran diletakkan sedikit di atas tengah layar supaya tidak tertutup teks.
        ty -= away * slope * 0.1f; val lean = Math.toRadians(move[3].toDouble())
        val ex = tx + away * sin(a) * cos(b); val ey = (ty + away * sin(b)).coerceAtLeast(0.18f) + move[2]; val ez = tz + away * cos(a) * cos(b)
        // Dari jauh dengan lensa sempit kedalamannya hilang; yang berada di depan panggung sudah dibuang di core/src/toon.rs.
        val near = 0.1f
        camera.setProjection(fov, width.toDouble() / height, near.toDouble(), 100.0, Camera.Fov.VERTICAL)
        camera.lookAt(ex.toDouble(), ey.toDouble(), ez.toDouble(), tx.toDouble(), (ty + move[2]).toDouble(), tz.toDouble(), kotlin.math.sin(lean) * cos(a), kotlin.math.cos(lean), -kotlin.math.sin(lean) * sin(a))
        Matrix.setLookAtM(one, 0, ex, ey, ez, tx, ty + move[2], tz, kotlin.math.sin(lean).toFloat() * cos(a), kotlin.math.cos(lean).toFloat(), -kotlin.math.sin(lean).toFloat() * sin(a)); Matrix.perspectiveM(two, 0, fov.toFloat(), width.toFloat() / height, near, 100f); Matrix.multiplyMM(project, 0, two, 0, one, 0)
        // Latar mengabur lembut di belakang sasaran, lebih terasa saat kamera dekat.
        view.depthOfFieldOptions = View.DepthOfFieldOptions().apply { enabled = !gentle && !flat; cocScale = if (cut.on >= 0) BLUR * 1.6f else BLUR; maxApertureDiameter = 0.1f; maxBackgroundCOC = 20; maxForegroundCOC = 8 }
        camera.focusDistance = away
        camera.setExposure(16f, 1f / 125f, 100f)
        // Latar gradasi menempel di belakang pandangan kamera.
        val m = FloatArray(16)
        camera.getModelMatrix(m)
        Matrix.translateM(m, 0, 0f, 0f, -60f)
        Matrix.scaleM(m, 0, 25f, 25f, 1f)
        engine.transformManager.run { setTransform(getInstance(backdrop.root), m) }
    }

    private fun transform(entity: Int, x: Float, y: Float, z: Float, scale: Float, turn: Float, center: FloatArray = ORIGIN) {
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, turn, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, scale, scale, scale)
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
        puppet?.destroy(); if (crew.isNotEmpty() || faces.isNotEmpty()) for (a in actors) a.destroy()
        engine.flushAndWait()
        for (a in world.map { it.asset } + bodies + grains.map { it.asset } + guests.mapNotNull { it?.asset } + listOfNotNull(halo, held?.asset, flashes?.asset) + faces + pills.filterNotNull().map { it.quad } + robot + backdrop + overlay) loader.destroyAsset(a)
        for (p in pills.filterNotNull()) engine.destroyTexture(p.picture)
        ambient?.let(engine::destroyIndirectLight); reflections?.let(engine::destroyTexture)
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

    companion object {
        /** Gerak yang pantas diulang terus, yang paling tenang lebih dulu. */
        val CALM = listOf("idle", "swim", "fly", "walk", "run", "gallop")
        val HARSH = listOf("death", "attack", "hit", "jump")
        val FLOATING = setOf(Prop.KOIN, Prop.HATI, Prop.BINTANG, Prop.PLANET, Prop.AWAN, Prop.LAMPU_IDE, Prop.PETIR, Prop.TANDA_TANYA, Prop.ROKET,
            Prop.MATAHARI, Prop.BULAN, Prop.BUMI, Prop.METEOR, Prop.LUBANG_HITAM, Prop.SATELIT, Prop.BALON, Prop.KEMBANG_API, Prop.PESAWAT, Prop.BURUNG, Prop.LEBAH, Prop.IKAN,
            Prop.VIRUS, Prop.DNA, Prop.ATOM, Prop.PANAH, Prop.CENTANG, Prop.SILANG, Prop.AIR, Prop.LAMPION)
        val WEATHER = setOf(Effect.HUJAN, Effect.SALJU, Effect.DAUN, Effect.CONFETTI, Effect.KOIN)
        /** Butir yang tetap berbentuk benda; sisanya gambar lembut yang menghadap kamera. */
        val SOLID = setOf(Effect.CONFETTI, Effect.DAUN, Effect.KOIN, Effect.HATI)
        /** Efek yang sudah mengisi udara, jadi tidak ditambahi kilau. */
        val CALMING = setOf(Effect.KILAU, Effect.KABUT, Effect.KUNANG_KUNANG, Effect.DEBU, Effect.ASAP)
        val COUNTS = mapOf(Effect.HUJAN to 140, Effect.SALJU to 130, Effect.DAUN to 60, Effect.CONFETTI to 90, Effect.KOIN to 60, Effect.API to 44, Effect.ASAP to 26, Effect.KABUT to 26, Effect.UAP to 16, Effect.AURA to 14, Effect.LEDAKAN to 34, Effect.LISTRIK to 14, Effect.KUNANG_KUNANG to 40, Effect.CIPRATAN to 60, Effect.HATI to 40)
        val TINTS = mapOf(
            Effect.CONFETTI to intArrayOf(0xFF5A5F, 0xFFC928, 0x3FC97A, 0x3FA9F5, 0xB36BF2, 0xFF8AC2), Effect.DAUN to intArrayOf(0x5FB347, 0xA9C23A, 0xE59A2E, 0xD9622B),
            Effect.API to intArrayOf(0xFF5A1F, 0xFF8A1F, 0xFFC22E), Effect.LEDAKAN to intArrayOf(0xFF5A1F, 0xFFB02E, 0xFFF0B0), Effect.PERCIKAN to intArrayOf(0xFFD54A, 0xFFF3B8), Effect.LISTRIK to intArrayOf(0x8FD8FF, 0xE6F7FF),
            Effect.KILAU to intArrayOf(0xFFF3B8, 0xFFFFFF, 0xFFD54A), Effect.TIDAK_ADA to intArrayOf(0xFFF7DA, 0xFFFFFF), Effect.HUJAN to intArrayOf(0x8CC8F5, 0xBFE2FB), Effect.GELEMBUNG to intArrayOf(0xBFEAFF, 0xE9F8FF, 0x9BD8F8),
            Effect.ASAP to intArrayOf(0xD8DCE3, 0xB9BEC9), Effect.DEBU to intArrayOf(0xF2E2C0, 0xFFFFFF), Effect.SALJU to intArrayOf(0xFFFFFF),
            Effect.KABUT to intArrayOf(0xE6EDF5, 0xCFDAE6), Effect.UAP to intArrayOf(0xFFFFFF), Effect.AURA to intArrayOf(0x5AD1FF, 0x8F7BFF), Effect.KUNANG_KUNANG to intArrayOf(0xD8FF6B, 0xFFE66B), Effect.CIPRATAN to intArrayOf(0x9AD9FF, 0xDFF4FF),
        )
        init { Filament.init(); Gltfio.init() }

        const val ROBOT_HEIGHT = 1.9f
        /** Ukuran pemandu saat ia tokoh utama adegan. */
        const val LEADING = 0.88f
        const val FOV = 42.0
        const val FLAT_FOV = 14.0
        /** Tebal garis kartun: bagian dari ukuran benda, dan untuk tempatnya satuan panggung. */
        const val LINE = 0.011f
        const val PLACE_LINE = -0.014f
        /** Kekuatan kabur latar; lensa pada pencahayaan ini hampir tidak mengaburkan apa pun. */
        const val BLUR = 14f
        val ORIGIN = FloatArray(3)
        /** Banyaknya kembaran; sama dengan copies() di core/src/motion.rs. */
        val COPIES = mapOf(Action.BERBARIS to 5, Action.TUMPUK to 4, Action.SPIRAL to 7)
        /** Sama dengan NEON di core/src/place.rs. */
        val PILLS = intArrayOf(0xFF8A2B, 0x2BD4FF, 0x9B5CFF, 0x35E08A, 0xFF4D6D, 0x21C7B7, 0xFFC83D, 0xFF5FC4)
        const val OPAQUE = 0xFF shl 24
        val HOLD = setOf(Move.JATUH, Move.DUDUK)
        val ONCE = HOLD + setOf(Move.LOMPAT, Move.MEMUKUL, Move.JEMPOL, Move.MENGANGGUK, Move.MENGGELENG, Move.MELAMBAI)

        private val looks = mapOf(
            Setting3D.STUDIO to Look(0xA9D8F5, 0xF3F8FC, 0xFFF4E4, 88_000f, 0xE6F1FA, 0.012f, 0.42f),
            Setting3D.TAMAN to Look(0x4DB4F0, 0xDDF3FF, 0xFFF1CF, 105_000f, 0xCFEBFA, 0.016f),
            Setting3D.KOTA to Look(0x5DB6F0, 0xFFF0DA, 0xFFE9C4, 100_000f, 0xE6EDF2, 0.02f),
            Setting3D.MALAM to Look(0x0E1440, 0x4B3A86, 0xB4C6FF, 42_000f, 0x2E2C66, 0.022f, 0.6f),
            Setting3D.PASIR to Look(0x2FB4E8, 0xE8F7FC, 0xFFEBC2, 110_000f, 0xD6F0F8, 0.01f),
            Setting3D.SALJU to Look(0x8CC4EC, 0xF3FAFF, 0xFFF6EA, 78_000f, 0xE6F2FA, 0.022f),
            Setting3D.LUAR_ANGKASA to Look(0x05071A, 0x2B1B5E, 0xF3F1FF, 84_000f, 0x1B1640, 0.004f, 0.36f),
            Setting3D.PANGGUNG to Look(0x1C0B33, 0x5E1F6B, 0xFFE6F4, 74_000f, 0x3A1650, 0.012f, 0.55f),
            Setting3D.RUANG_TAMU to Look(0xF2DDB8, 0xFFF1DA, 0xFFE8C4, 86_000f, 0xFFF1DA, 0f, 0.5f),
            Setting3D.DAPUR to Look(0xE9EFEA, 0xFFF6E6, 0xFFF0D4, 86_000f, 0xFFF6E6, 0f, 0.5f),
            Setting3D.KAMAR_MANDI to Look(0xDDEFE4, 0xFFF3DC, 0xFFECCB, 86_000f, 0xFFF3DC, 0f, 0.5f),
            Setting3D.LABORATORIUM to Look(0xD3E6F2, 0xF4F9FC, 0xF7FAFF, 84_000f, 0xEAF3F9, 0f, 0.52f),
            Setting3D.BENGKEL to Look(0xC9B79C, 0xF0E0C6, 0xFFE2B4, 84_000f, 0xE6D6BC, 0f, 0.48f),
            Setting3D.HUTAN to Look(0x7CC9D6, 0xD8F0D2, 0xFFF2C4, 100_000f, 0xBFE3C4, 0.045f, 0.5f),
            Setting3D.BAWAH_LAUT to Look(0x3AA8D8, 0x0E5E8F, 0xCDF3FF, 72_000f, 0x1F7FB0, 0.06f, 0.6f),
            Setting3D.BAWAH_TANAH to Look(0x6CC0EE, 0xE2F4FC, 0xFFE9C8, 88_000f, 0xC99B6E, 0f, 0.5f),
            Setting3D.MENARA_NEON to Look(0x04060E, 0x0B1E44, 0xCFE0FF, 60_000f, 0x081428, 0.012f, 0.62f),
            Setting3D.DALAM_TUBUH to Look(0xB33A48, 0xF08A8A, 0xFFE4DC, 78_000f, 0xD9606C, 0.03f, 0.55f),
        )
    }
}

/** Warna sRGB menjadi nilai linear yang dipakai mesin render. */
fun linear(rgb: Int) = FloatArray(3) { i -> ((rgb shr (16 - i * 8) and 0xFF) / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) } }
