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
import com.google.android.filament.MaterialInstance
import com.google.android.filament.gltfio.FilamentInstance
import id.studio3d.app.core.Action
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Effect
import id.studio3d.app.core.Presenter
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
class Stage3D(surface: Surface, private val width: Int, private val height: Int, robotGlb: ByteArray, private val accent: Int, private val photo: Bitmap? = null, mascot: ByteArray? = null, size: Float = 1f) {
    /** Benda yang sedang dijelaskan. [size] menyamakan ukuran semua benda, [rank] nomor kembarannya dalam barisan. */
    private class Star(val asset: FilamentAsset, val size: Float, val center: FloatArray, val half: Float, val floats: Boolean, val rank: Int, val stretch: Float = 1f)
    private class Grains(val asset: FilamentAsset, val each: Array<FilamentInstance?>, val effect: Effect, val size: Float)

    /** [center] titik tengah model asli yang diletakkan di (x, y, z). */
    private class Placed(
        val asset: FilamentAsset, val x: Float, val y: Float, val z: Float, val size: Float, val floats: Boolean, val delay: Float,
        val center: FloatArray = FloatArray(3), val orbit: Float = -1f, val lively: Boolean = false,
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

    /** Pemandu pilihan pemilik; bila berkasnya tidak bisa dibuka, robot bawaan yang tampil. */
    private val guest = mascot?.let { runCatching { load(it) }.getOrNull() }
    private val puppet = guest?.let { Puppet.of(engine, loader, resources, scene, it) }
    private val motions = guest?.let(::Motions)
    private val robot = guest ?: load(robotGlb)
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
        if (it.material.hasParameter("baseColorUvMatrix")) it.setParameter("baseColorUvMatrix", MaterialInstance.FloatElement.MAT3, floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0, 1)
        it.setParameter("baseColorMap", texture, TextureSampler(TextureSampler.MinFilter.LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE))
    }

    fun setOverlay(bitmap: Bitmap) = TextureHelper.setBitmap(engine, overlayTexture, 0, bitmap)

    /** [file] GLB khusus untuk shot ini. Mengembalikan false bila berkasnya tidak bisa dimuat. */
    fun begin(next: Shot, index: Int, file: ByteArray?): Boolean {
        shot = next; puppet?.reset()
        return build(next, index, file)
    }

    /** Menyingkirkan benda lain dan mendudukkan kamera di depan pemandunya. */
    fun alone() { for (x in stars) scene.removeEntities(x.asset.entities); lead = 0f }

    private fun build(s: Shot, index: Int, file: ByteArray?): Boolean {
        val look = looks.getValue(s.setting)
        lead = if (index % 2 == 0) 1f else -1f
        for (a in world.map { it.asset } + stars.map { it.asset } + grains.map { it.asset }) { scene.removeEntities(a.entities); loader.destroyAsset(a) }
        val placed = mutableListOf<Placed>()
        fun put(glb: ByteArray, x: Float, y: Float, z: Float, size: Float, floats: Boolean = false, delay: Float = -1f, orbit: Float = -1f, lively: Boolean = false) {
            val a = load(glb)
            scene.addEntities(a.entities)
            placed += Placed(a, x, y, z, size, floats, delay, orbit = orbit, lively = lively)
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
        val leads = s.robot == Presenter.UTAMA
        val model = file?.let { runCatching { load(it) }.getOrNull() }
        hero = model
        // Hewan dari gudang membawa banyak gerak yang tidak boleh ditumpuk; model buatan sendiri memecah satu gerak ke beberapa animasi.
        moves = model?.instance?.animator?.let { a ->
            val names = List(a.animationCount) { a.getAnimationName(it).lowercase() }
            val best = CALM.firstNotNullOfOrNull { k -> names.indexOfFirst { k in it }.takeIf { it >= 0 } }
            if (best != null) listOf(best) else if (names.any { n -> HARSH.any { it in n } }) emptyList() else names.indices.toList()
        }.orEmpty()
        val cast = mutableListOf<Star>()
        val subject = if (s.subject == Prop.KHUSUS) Prop.BINTANG else s.subject
        fun star(a: FilamentAsset, high: Float, wide: Float, rank: Int, floats: Boolean) {
            scene.addEntities(a.entities)
            val box = a.boundingBox; val half = box.halfExtent
            val size = minOf(high / (half[1] * 2).coerceAtLeast(1e-5f), wide / (maxOf(half[0], half[2] * 0.8f) * 2).coerceAtLeast(1e-5f))
            cast += Star(a, size, box.center.copyOf(), half[1] * size, floats, rank)
        }
        val high = if (leads) 0.85f else 1.6f; val wide = if (leads) 0.8f else 1.5f
        if (photoTexture != null) {
            // Foto produk menjadi benda utamanya.
            val board = load(Native.mesh("quad", 0, 0)); bind(board, photoTexture); scene.addEntities(board.entities)
            val ratio = photo!!.width.toFloat() / photo.height; val tall = minOf(high / 2, wide / 2 / ratio)
            cast += Star(board, tall, FloatArray(3), tall, true, 0, ratio)
        } else if (model != null && s.action == Action.BERBARIS && file.size < 3_000_000 && model.instance.animator.animationCount == 0) {
            star(model, high * 0.5f, wide * 0.42f, 0, false)
            for (k in 1 until 5) star(load(file), high * 0.5f, wide * 0.42f, k, false)
        } else if (model != null) star(model, high, wide, 0, false)
        else if (s.action == Action.BERBARIS) for (k in 0 until 5) star(load(Native.mesh(subject.name, 0, 0)), high * 0.5f, wide * 0.42f, k, false)
        else star(load(Native.mesh(subject.name, 0, 0)), high, wide, 0, subject in FLOATING)
        stars = cast

        // Benda pendukung mengapit benda utama; saat mengorbit mereka mengelilinginya.
        val groundSpots = listOf(-0.92f to -0.8f, 0.92f to -0.8f, -0.66f to 0.95f, 0.66f to 0.95f).let { if (s.robot == Presenter.DI_SAMPING) it.take(2) + (if (index % 2 == 0) it[2] else it[3]) else it }
        val airSpots = listOf(-0.8f to 1.9f, 0.8f to 2f, -0.95f to 1.3f, 0.95f to 1.35f)
        var g = index; var f = index
        val props = s.props.filter { it != Prop.KHUSUS }
        props.forEachIndexed { i, p ->
            val delay = 0.15f + i * 0.18f; val glb = Native.mesh(p.name, 0, 0)
            if (s.action == Action.MENGORBIT) put(glb, 0f, 0.95f, 0f, 0.42f, true, delay, orbit = i.toFloat() / props.size)
            else if (p in FLOATING) airSpots[f++ % 4].let { (x, y) -> put(glb, x, y, -0.45f, 0.5f, true, delay, lively = true) }
            else groundSpots[g++ % groundSpots.size].let { (x, z) -> put(glb, x, 0f, z, if (z > 0) 0.4f else 0.6f, false, delay, lively = true) }
        }
        grains = buildList {
            if (s.effect != Effect.TIDAK_ADA) add(scatter(s.effect, if (s.effect in WEATHER) 90 else 56))
            if (s.effect != Effect.KILAU && s.effect !in WEATHER) add(scatter(Effect.TIDAK_ADA, 26))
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

    private fun scatter(effect: Effect, count: Int): Grains {
        val glb = Native.mesh("bit:${effect.name}", 0, 0); val each = arrayOfNulls<FilamentInstance>(count)
        val asset = checkNotNull(loader.createInstancedAsset(ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder()).put(glb).apply { flip() }, each)) { "Partikel tidak bisa dimuat" }
        resources.loadResources(asset); asset.releaseSourceData(); scene.addEntities(asset.entities)
        val colors = TINTS[effect]
        for ((i, x) in each.withIndex()) {
            if (colors != null) { val c = linear(colors[i % colors.size]); for (mat in x!!.materialInstances) { mat.setParameter("baseColorFactor", c[0], c[1], c[2], 1f); if (effect in BRIGHT) mat.setParameter("emissiveFactor", c[0], c[1], c[2]) } }
        }
        engine.renderableManager.run { for (e in asset.renderableEntities) getInstance(e).let { setCastShadows(it, false); setCulling(it, false) } }
        // Koin dan hati memakai model benda aslinya yang besarnya sekitar satu satuan.
        return Grains(asset, each, effect, box(asset))
    }
    private fun box(a: FilamentAsset) = 1f / (a.boundingBox.halfExtent.max() * 2).coerceAtLeast(1e-5f)

    /** Merender satu frame. [t] detik sejak awal shot, [progress] 0..1, [talk] kekerasan suara. */
    fun frame(t: Float, progress: Float, talk: Float, ptsNanos: Long) {
        val s = shot!!
        pose(s, t, talk)
        for (p in world) {
            val pop = if (p.delay < 0) 1f else popIn((t - p.delay) / 0.38f)
            val bob = if (p.floats) 0.07f * sin(t * 2.3f + p.x * 3) else 0f
            val turn = if (p.floats) 24f * sin(t * 1.5f + p.x) else if (p.lively) 10f * sin(t * 1.9f + p.x * 5) else 0f
            if (p.orbit >= 0) { val a = (p.orbit + t * 0.16f) * 2 * PI.toFloat(); transform(p.asset.root, 0.98f * sin(a), p.y + 0.22f * cos(a), 0.95f * cos(a), p.size * pop.coerceAtLeast(0.001f), t * 60f) }
            // Benda pendukung ikut hidup: sesekali melompat kecil, bergantian.
            else { val hop = if (p.lively && !p.floats) maxOf(0f, sin(t * 3f + p.x * 4 + p.z)).pow(6) * 0.12f else 0f; transform(p.asset.root, p.x, p.y + bob + hop, p.z, p.size * pop.coerceAtLeast(0.001f), turn, p.center) }
        }
        for (x in stars) act(x, s, t, progress)
        for (g in grains) fly(g, t)
        hero?.let { h ->
            val a = h.instance.animator
            for (i in moves) a.applyAnimation(i, t % a.getAnimationDuration(i).coerceAtLeast(0.01f))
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

    /** Gerak benda utama yang menggambarkan kejadian di kalimatnya. */
    private fun act(x: Star, s: Shot, t: Float, p: Float) {
        val ease = p * p * (3 - 2 * p); val pop = popIn((t + 0.12f) / 0.4f).coerceAtLeast(0.001f)
        val leads = s.robot == Presenter.UTAMA
        var px = if (leads) 0.5f * lead else 0f; var py = x.half + 0.06f + if (x.floats) 0.22f else 0f; val pz = if (leads) 0.75f else 0f
        var sx = 1f; var sy = 1f; var turn = 16f * sin(t * 1.3f); var roll = 0f
        if (x.floats) py += 0.05f * sin(t * 2f)
        when (s.action) {
            Action.MUNCUL -> Unit
            Action.BERPUTAR -> if (x.stretch == 1f && photoTexture == null) turn = t * 70f else turn = 28f * sin(t * 1.6f)
            Action.MELAYANG -> { py += 0.2f + 0.16f * sin(t * 2.1f); roll = 6f * sin(t * 1.4f) }
            Action.MEMBESAR -> { sx = 0.42f + 0.68f * ease; sy = sx }
            Action.MENGECIL -> { sx = 1.1f - 0.68f * ease; sy = sx }
            Action.JATUH -> {
                val u = t % 2.6f; val fall = 0.55f
                if (u < fall) { py += 2.4f * (1 - (u / fall) * (u / fall)); roll = 25f * (1 - u / fall) }
                else { val v = u - fall; val hop = maxOf(0f, 0.35f * sin(v * 7f)) * maxOf(0f, 1 - v * 1.4f); py += hop; val hit = maxOf(0f, 1 - v * 6f); sy = 1 - 0.25f * hit; sx = 1 + 0.18f * hit }
            }
            Action.MELUNCUR -> { px += if (t < 0.6f) 0.02f * sin(t * 70f) else 0f; py += 0.95f * ((t - 0.6f) / 1.6f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) } + 0.03f * sin(t * 9f); turn = 8f * sin(t * 1.1f) }
            Action.BERGETAR -> { px += 0.022f * sin(t * 47f); roll = 3f * sin(t * 39f) }
            Action.BERDENYUT -> { val b = maxOf(0f, sin(t * 5.2f)).pow(3); sx = 1 + 0.13f * b; sy = sx }
            Action.MELOMPAT -> { val h = kotlin.math.abs(sin(t * 4.2f)); py += 0.48f * h; val squash = maxOf(0f, 0.25f - h) * 0.7f; sy = 1 - squash; sx = 1 + squash }
            Action.BERAYUN -> roll = 17f * sin(t * 2.6f)
            Action.MELINTAS -> { px = -0.55f + 1.1f * ease; py += 0.05f * kotlin.math.abs(sin(t * 7f)); turn = 28f }
            Action.MELELEH -> { sy = 1 - 0.62f * ease; sx = 1 + 0.38f * ease; turn = 6f * sin(t) }
            Action.BERBARIS -> { val k = x.rank - 2; px += k * 0.5f; py += 0.16f * maxOf(0f, sin(t * 6f - x.rank * 0.9f)); turn = 12f * sin(t * 2f - x.rank) }
            Action.MENGORBIT -> turn = t * 32f
        }
        // Alasnya tetap menempel di panggung saat ukurannya berubah.
        if (!x.floats) py -= x.half * (1 - sy)
        val pops = if (s.action == Action.BERBARIS) popIn((t - x.rank * 0.12f + 0.12f) / 0.35f).coerceAtLeast(0.001f) else pop
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, px, py, pz + if (s.action == Action.BERBARIS) 0.12f * kotlin.math.abs(x.rank - 2) else 0f)
        Matrix.rotateM(m, 0, roll, 0f, 0f, 1f); Matrix.rotateM(m, 0, turn, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, x.size * sx * pops * x.stretch, x.size * sy * pops, x.size * sx * pops)
        Matrix.translateM(m, 0, -x.center[0], -x.center[1], -x.center[2])
        engine.transformManager.run { setTransform(getInstance(x.asset.root), m) }
        middle[0] = px; middle[1] = py
    }
    /** Titik tengah benda utama pada gambar ini; asal percikan, asap, dan api. */
    private val middle = FloatArray(2)

    /** Tiap butir bergerak menurut waktu dan nomornya saja, jadi hasil rendernya selalu sama. */
    private fun fly(g: Grains, t: Float) {
        for (i in g.each.indices) {
            val a = noise(i, 1); val b = noise(i, 2); val c = noise(i, 3); val round = a * 2 * PI.toFloat()
            var x = 0f; var y = 0f; var z = 0f; var size = 0.05f; var turn = 0f; var roll = 0f
            fun down(speed: Float, sway: Float) { x = -1.7f + 3.4f * a + sway * sin(t * 1.6f + b * 9); y = 3.5f - (t * speed * (0.8f + 0.4f * b) + c * 3.9f) % 3.9f; z = -1.9f + 3.4f * b }
            fun up(speed: Float, spread: Float, base: Float): Float { val u = (t * speed * (0.7f + 0.6f * b) + c) % 1f; x = middle[0] + spread * (0.35f + u * 0.8f) * cos(round + t * 0.4f); z = spread * (0.35f + u * 0.8f) * sin(round + t * 0.4f); y = base + u * 1.9f; return u }
            fun burst(period: Float, reach: Float): Float { val u = ((t + c * 0.15f) % period) / period; val far = reach * (1 - (1 - u) * (1 - u)) * (0.5f + 0.5f * b); val lift = (c - 0.25f) * 1.5f; x = middle[0] + far * cos(round); z = far * sin(round) + 0.3f; y = middle[1] + far * lift - u * u * 0.6f; roll = Math.toDegrees(-kotlin.math.atan2(cos(round), lift + 0.3f).toDouble()).toFloat(); return u }
            when (g.effect) {
                Effect.TIDAK_ADA -> { x = -1.6f + 3.2f * a + 0.2f * sin(t * 0.5f + c * 7); y = 0.2f + 2.9f * b + 0.12f * sin(t * 0.8f + a * 9); z = -1.7f + 2.6f * c; size = 0.055f * maxOf(0f, sin(t * 2f + a * 20)).pow(2); roll = t * 40 }
                Effect.KILAU -> { val r = 0.75f + 0.65f * b; x = middle[0] + r * cos(round); y = middle[1] + (c - 0.4f) * 2f; z = r * sin(round); size = 0.17f * maxOf(0f, sin(t * 3.4f + a * 30)).pow(3); roll = t * 50 }
                Effect.HUJAN -> { down(5.2f, 0f); size = 0.11f }
                Effect.SALJU -> { down(0.7f, 0.16f); size = 0.045f + 0.035f * c }
                Effect.DAUN -> { down(0.85f, 0.34f); size = 0.13f; turn = t * 120 + a * 360; roll = 40 * sin(t * 2 + b * 9) }
                Effect.CONFETTI -> { down(1.5f, 0.2f); size = 0.09f; turn = t * 260 + a * 360; roll = t * 190 + b * 360 }
                Effect.KOIN -> { down(1.9f, 0.05f); size = 0.17f; turn = t * 240 + a * 360 }
                Effect.API -> { val u = up(1.05f, 0.62f, 0.05f); y *= 0.75f; size = 0.2f * (1 - u) }
                Effect.ASAP -> { val u = up(0.42f, 0.55f, 0.5f); size = 0.1f + 0.24f * u * (1 - u) * 2 }
                Effect.GELEMBUNG -> { val u = up(0.34f, 1.05f, 0f); y += u * 0.7f; size = (0.06f + 0.09f * c) * minOf(1f, (1 - u) * 8) }
                Effect.HATI -> { val u = up(0.4f, 0.95f, 0.2f); size = 0.17f * minOf(1f, u * 6, (1 - u) * 5); turn = 30 * sin(t * 3 + a * 9) }
                Effect.DEBU -> { x = -1.6f + 3.2f * a + 0.35f * sin(t * 0.4f + c * 9); y = 0.1f + 2.4f * b + 0.15f * sin(t * 0.6f + a * 7); z = -1.4f + 2.6f * c; size = 0.022f + 0.02f * c }
                Effect.LISTRIK -> { val n = (t * 13).toInt() * 97 + i; val q = noise(n, 4) * 2 * PI.toFloat(); val r = 0.55f + 0.5f * noise(n, 5); x = middle[0] + r * cos(q); y = middle[1] + r * sin(q); z = 0.4f * (noise(n, 6) - 0.3f); size = if (noise(n, 7) > 0.5f) 0.17f else 0f; roll = noise(n, 8) * 360 }
                Effect.PERCIKAN -> { val u = burst(1.3f, 1.2f); size = 0.13f * (1 - u) }
                Effect.LEDAKAN -> { val u = burst(2.2f, 1.9f); size = 0.24f * (1 - u) }
            }
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, roll, 0f, 0f, 1f); Matrix.rotateM(m, 0, turn, 0f, 1f, 0f)
            val k = maxOf(size, 0.0005f) * g.size; Matrix.scaleM(m, 0, k, k, k)
            engine.transformManager.run { setTransform(getInstance(g.each[i]!!.root), m) }
        }
    }
    private fun noise(i: Int, salt: Int): Float { var h = i * 374761393 + salt * 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65536f }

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
        camera.setProjection(FOV, width.toDouble() / height, 0.1, 100.0, Camera.Fov.VERTICAL)
        // Tanpa robot besar, kamera maju supaya benda yang dijelaskan memenuhi layar.
        if (shot?.robot != Presenter.UTAMA) for (i in 0..2) eye[i] = eye[i] * 0.88f + if (i == 1) 0.12f else 0f
        camera.lookAt(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(), tx.toDouble(), ty.toDouble(), 0.0, 0.0, 1.0, 0.0)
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
        puppet?.destroy()
        engine.flushAndWait()
        for (a in world.map { it.asset } + stars.map { it.asset } + grains.map { it.asset } + robot + backdrop + overlay) loader.destroyAsset(a)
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

    companion object {
        /** Gerak yang pantas diulang terus, yang paling tenang lebih dulu. */
        val CALM = listOf("idle", "swim", "fly", "walk", "run", "gallop")
        val HARSH = listOf("death", "attack", "hit", "jump")
        val FLOATING = setOf(Prop.KOIN, Prop.HATI, Prop.BINTANG, Prop.PLANET, Prop.AWAN, Prop.LAMPU_IDE, Prop.PETIR, Prop.TANDA_TANYA, Prop.ROKET,
            Prop.MATAHARI, Prop.BULAN, Prop.BUMI, Prop.METEOR, Prop.LUBANG_HITAM, Prop.SATELIT, Prop.BALON, Prop.KEMBANG_API, Prop.PESAWAT, Prop.BURUNG, Prop.LEBAH, Prop.IKAN,
            Prop.VIRUS, Prop.DNA, Prop.ATOM, Prop.PANAH, Prop.CENTANG, Prop.SILANG, Prop.AIR, Prop.LAMPION)
        val WEATHER = setOf(Effect.HUJAN, Effect.SALJU, Effect.DAUN, Effect.CONFETTI, Effect.KOIN)
        val BRIGHT = setOf(Effect.API, Effect.PERCIKAN, Effect.LEDAKAN, Effect.LISTRIK, Effect.KILAU, Effect.TIDAK_ADA)
        val TINTS = mapOf(
            Effect.CONFETTI to intArrayOf(0xFF5A5F, 0xFFC928, 0x3FC97A, 0x3FA9F5, 0xB36BF2, 0xFF8AC2), Effect.DAUN to intArrayOf(0x5FB347, 0xA9C23A, 0xE59A2E, 0xD9622B),
            Effect.API to intArrayOf(0xFF5A1F, 0xFF8A1F, 0xFFC22E), Effect.LEDAKAN to intArrayOf(0xFF5A1F, 0xFFB02E, 0xFFF0B0), Effect.PERCIKAN to intArrayOf(0xFFD54A, 0xFFF3B8), Effect.LISTRIK to intArrayOf(0x8FD8FF, 0xE6F7FF),
            Effect.KILAU to intArrayOf(0xFFF3B8, 0xFFFFFF, 0xFFD54A), Effect.TIDAK_ADA to intArrayOf(0xFFF7DA, 0xFFFFFF), Effect.HUJAN to intArrayOf(0x8CC8F5, 0xBFE2FB), Effect.GELEMBUNG to intArrayOf(0xBFEAFF, 0xE9F8FF, 0x9BD8F8),
            Effect.ASAP to intArrayOf(0xD8DCE3, 0xB9BEC9), Effect.DEBU to intArrayOf(0xF2E2C0, 0xFFFFFF),
        )
        init { Filament.init(); Gltfio.init() }

        const val ROBOT_HEIGHT = 1.9f
        /** Ukuran pemandu saat ia tokoh utama adegan. */
        const val LEADING = 0.88f
        const val FOV = 42.0
        val ORIGIN = FloatArray(3)
        const val OPAQUE = 0xFF shl 24
        val HOLD = setOf(Move.JATUH, Move.DUDUK)
        val ONCE = HOLD + setOf(Move.LOMPAT, Move.MEMUKUL, Move.JEMPOL, Move.MENGANGGUK, Move.MENGGELENG, Move.MELAMBAI)

        private val looks = mapOf(
            Setting3D.STUDIO to Look(0x5BC8F5, 0xE4F6FF, 0xCFEAF7, 0xFFF4E0, 95_000f, listOf(Prop.AWAN, Prop.BINTANG, Prop.AWAN, Prop.BINTANG, Prop.AWAN)),
            Setting3D.TAMAN to Look(0x4DB4F0, 0xD9F3FF, 0x77C95B, 0xFFF1CF, 105_000f, listOf(Prop.POHON, Prop.BUNGA, Prop.AWAN, Prop.POHON, Prop.RUMAH, Prop.AWAN, Prop.POHON, Prop.POHON)),
            Setting3D.KOTA to Look(0xFFA45C, 0xFFE3B8, 0x8C93A3, 0xFFD9A0, 95_000f, listOf(Prop.GEDUNG, Prop.GEDUNG, Prop.GEDUNG, Prop.AWAN, Prop.GEDUNG, Prop.GEDUNG, Prop.GEDUNG)),
            Setting3D.MALAM to Look(0x141A4A, 0x5A3F8F, 0x3A3D73, 0xAFC4FF, 48_000f, listOf(Prop.GEDUNG, Prop.BINTANG, Prop.POHON, Prop.BINTANG, Prop.GEDUNG, Prop.BINTANG, Prop.GEDUNG)),
            Setting3D.PASIR to Look(0x3FC1E8, 0xFFF0CC, 0xF0CD87, 0xFFE9BD, 110_000f, listOf(Prop.GUNUNG, Prop.AWAN, Prop.GUNUNG, Prop.AWAN, Prop.GUNUNG)),
            Setting3D.SALJU to Look(0x86BFE8, 0xF3FAFF, 0xEDF5FB, 0xEAF3FF, 80_000f, listOf(Prop.POHON, Prop.GUNUNG, Prop.AWAN, Prop.GUNUNG, Prop.POHON, Prop.POHON)),
            Setting3D.LUAR_ANGKASA to Look(0x070A1F, 0x2B1B5E, 0x7A7F92, 0xE8EDFF, 70_000f, listOf(Prop.BINTANG, Prop.PLANET, Prop.BINTANG, Prop.METEOR, Prop.BULAN, Prop.BINTANG, Prop.SATELIT, Prop.BINTANG)),
            Setting3D.PANGGUNG to Look(0x6A1B6E, 0xF0567D, 0x3B1748, 0xFFE0F0, 85_000f, listOf(Prop.BINTANG, Prop.LAMPION, Prop.SPEAKER, Prop.BINTANG, Prop.SPEAKER, Prop.LAMPION, Prop.BINTANG)),
        )
    }
}

/** Warna sRGB menjadi nilai linear yang dipakai mesin render. */
fun linear(rgb: Int) = FloatArray(3) { i -> ((rgb shr (16 - i * 8) and 0xFF) / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) } }
