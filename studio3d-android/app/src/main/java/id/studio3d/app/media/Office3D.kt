package id.studio3d.app.media

import android.content.Context
import android.graphics.Bitmap
import android.opengl.Matrix
import android.view.Surface
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import id.studio3d.app.core.Drift
import id.studio3d.app.core.Native
import id.studio3d.app.core.Thing
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Kantor 3D langsung di layar. Inti Rust memutuskan siapa berjalan ke mana; kelas ini hanya menggambarnya.
 * Semua fungsi dipanggil dari satu thread milik [LiveOffice].
 */
class Office3D(context: Context, private val sim: Long, private val people: Int, accent: Int, hertz: Float = 60f) {
    // Tiap gambar mengirim 1.376 matriks tulang; antrean bawaan 1 MB penuh bila GPU sempat tertinggal.
    private val engine = roomy()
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
    /** Bagian kapal menurut nomornya di core/src/ship.rs. */
    private val ship = List(PARTS) { checkNotNull(loader.createAsset(direct(Native.officePart(sim, it, accent)))) { "Kapal tidak bisa dimuat" } }
    /** 0..1 seberapa terbuka dinding dan atapnya; yang menghalangi kamera menyusut lalu dikeluarkan dari adegan. */
    private val open = FloatArray(PARTS) { if (it == ROOF) 0f else 1f }
    private val inScene = BooleanArray(PARTS)
    private val robots = arrayOfNulls<FilamentInstance>(people)
    private val team = checkNotNull(loader.createInstancedAsset(direct(plain(Native.steady(context.assets.open("robot.glb").use { it.readBytes() }))), robots)) { "Robot tidak bisa dimuat" }
    private val bodies: List<Body>
    private val clips: List<Int>
    /** Papan tulis, TV, lalu monitor tiap meja. */
    private val places = Native.officeScreens(sim)
    private val panes = arrayOfNulls<FilamentInstance>(places.size / 6)
    private val glass = checkNotNull(loader.createInstancedAsset(direct(Native.mesh("quad", 0, 0)), panes)) { "Layar tidak bisa dimuat" }
    /** Lapisan tembus pandang di depan tiap layar: bilah alamat dan tugas yang diam selagi halamannya bergulir. */
    private val covers = arrayOfNulls<FilamentInstance>(panes.size)
    private val film = checkNotNull(loader.createInstancedAsset(direct(Native.mesh("quad", 1, 0)), covers)) { "Layar tidak bisa dimuat" }
    private val pictures = arrayOfNulls<Texture>(panes.size * 2)
    private val sheets = arrayOfNulls<Sheet>(panes.size)
    private val characters = arrayOfNulls<Character>(people)
    private val sizes = FloatArray(people) { 1f }
    private var closed = false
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
    private var beat = 0

    /** Sudut pandang dalam derajat dan jarak relatif; diubah lewat geseran dan cubitan. */
    var turn = 32f
    var tilt = 33f
        set(v) { field = v.coerceIn(8f, 78f) }
    var zoom = HOME
    /** Dilihat dari luar angkasa: atapnya menutup dan orangnya tidak kelihatan. */
    val outside get() = focus == null && zoom >= OUT
    /** Yang sedang didekati kamera: nomor karyawan, [BOARD], [TV], atau null untuk seluruh ruangan. */
    var focus: Int? = null
    private val eye = FloatArray(3) { Float.NaN }
    private val target = FloatArray(3)
    private var fov = FOV

    init {
        for ((n, p) in ship.withIndex()) {
            resources.loadResources(p); p.releaseSourceData()
            // Langit dan planet jauh sekali; ikut dibayangi, bayangan di kantor jadi kasar.
            if (n >= FLAME) engine.renderableManager.run { for (e in p.renderableEntities) getInstance(e).let { setCastShadows(it, false); if (n in SKY until CINEMA) { setReceiveShadows(it, false); setCulling(it, false) } } }
        }
        resources.loadResources(team)
        val first = robots[0]!!.animator
        val names = (0 until first.animationCount).associateBy(first::getAnimationName)
        clips = CLIPS.map(names::getValue)
        bodies = robots.map { Body(it!!) }
        resources.loadResources(glass); glass.releaseSourceData(); resources.loadResources(film); film.releaseSourceData()
        for (i in panes.indices) hang(i, 1f)
        scale = HEIGHT / (team.boundingBox.halfExtent[1] * 2)
        for (n in ship.indices) show(n, open[n] > 0f)
        scene.addEntities(team.entities); scene.addEntities(glass.entities); scene.addEntities(film.entities)
        val c = linear(0xFFF3DD)
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(c[0], c[1], c[2]).intensity(62_000f).direction(-0.55f, -1f, -0.35f).castShadows(true).shadowOptions(LightManager.ShadowOptions().apply { mapSize = 2048 }).build(engine, sun)
        scene.addEntity(sun)
        light = IndirectLight.Builder().irradiance(2, floatArrayOf(0.86f, 0.88f, 0.94f, 0.16f, 0.17f, 0.2f, 0.05f, 0.05f, 0.05f, 0.08f, 0.07f, 0.05f)).intensity(21_000f).build(engine)
        scene.indirectLight = light
        view.scene = scene; view.camera = camera
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        view.antiAliasing = View.AntiAliasing.NONE
        // Dengan langit sejauh ini, nilai bawaan [bias] menimbulkan bintik di dinding.
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = true; radius = 0.35f; intensity = 1f; bias = 0.02f }
        view.colorGrading = grading
        // Bila GPU tertinggal, resolusinya turun sesaat; gambarnya tetap lancar.
        view.dynamicResolutionOptions = View.DynamicResolutionOptions().apply { enabled = true; homogeneousScaling = true; minScale = 0.6f; maxScale = 1f; quality = View.QualityLevel.MEDIUM }
        view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply { quality = View.QualityLevel.LOW }
        renderer.setDisplayInfo(Renderer.DisplayInfo().apply { refreshRate = minOf(hertz, 90f) })
        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = floatArrayOf(0f, 0f, 0f, 1f) }
    }

    /** 0 mutu penuh; tiap tingkat menghilangkan satu pekerjaan GPU yang paling mahal dan paling sedikit terlihat. */
    var level = 0; private set
    fun quality(n: Int) {
        val to = n.coerceIn(0, 3); if (closed || to == level) return; level = to
        view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply { enabled = to < 1 }
        view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply { enabled = to < 2 }
        view.antiAliasing = if (to < 2) View.AntiAliasing.NONE else View.AntiAliasing.FXAA
        view.dynamicResolutionOptions = view.dynamicResolutionOptions.apply { maxScale = if (to < 3) 1f else 0.75f; minScale = if (to < 3) 0.6f else 0.5f }
    }

    private fun show(n: Int, on: Boolean) { if (inScene[n] != on) { inScene[n] = on; if (on) scene.addEntities(ship[n].entities) else scene.removeEntities(ship[n].entities) } }

    /** Dinding yang membelakangi kamera turun, atap menutup saat kamera menjauh, kipas berputar, dan langit selalu mengelilingi kamera. */
    private fun fly(dt: Float) {
        val tm = engine.transformManager
        show(CINEMA, tvUp > 0f)
        for (n in STERN..ROOF) {
            val c = ship[n].boundingBox.center
            val want = if (n == ROOF) outside else outside || (eye[0] - c[0]) * c[0] + (eye[2] - c[2]) * c[2] < 0f
            open[n] = (open[n] + if (want) dt / FOLD else -dt / FOLD).coerceIn(0f, 1f)
            val k = ease(open[n]).coerceAtLeast(0.001f)
            Matrix.setIdentityM(m, 0); if (n == ROOF) Matrix.scaleM(m, 0, k, 1f, 1f) else Matrix.scaleM(m, 0, 1f, k, 1f)
            tm.setTransform(tm.getInstance(ship[n].root), m); show(n, open[n] > 0f)
        }
        hang(0, ease(open[STERN])); cinema(dt)
        val glow = 0.88f + 0.12f * sin(clock * 37f) * sin(clock * 23f); val end = ship[FLAME].boundingBox.run { center[2] + halfExtent[2] }
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, 0f, 0f, end); Matrix.scaleM(m, 0, 1f, 1f, glow); Matrix.translateM(m, 0, 0f, 0f, -end); tm.setTransform(tm.getInstance(ship[FLAME].root), m)
        for (n in FLAME + 1 until SKY) { val c = ship[n].boundingBox.center; Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, c[0], c[1], c[2]); Matrix.rotateM(m, 0, (clock * 260f) % 360f, 0f, 1f, 0f); Matrix.translateM(m, 0, -c[0], -c[1], -c[2]); tm.setTransform(tm.getInstance(ship[n].root), m) }
        for (n in SKY until CINEMA) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, eye[0], eye[1], eye[2]); tm.setTransform(tm.getInstance(ship[n].root), m) }
    }

    /**
     * Layar besar selalu berada di seberang kamera, di atas dinding belakang atau di atas hidung kapal, dan berputar menghadap pemilik.
     * Saat berpindah sisi atau dilihat dari luar ia melipat dulu.
     */
    private fun cinema(dt: Float) {
        val near = focus == TV; val aft = near || eye[2] > 0f
        if (aft == tvAft && !outside) tvUp = (tvUp + dt / FOLD).coerceAtMost(1f) else { tvUp = (tvUp - dt / FOLD).coerceAtLeast(0f); if (tvUp == 0f && aft != tvAft) { tvAft = aft; tvTurn = 0f } }
        val z = tvDepth(); val s = if (tvAft) 1f else -1f
        val want = if (near) 0f else Math.toDegrees(kotlin.math.atan2(eye[0] * s, (eye[2] - z) * s).toDouble()).toFloat().coerceIn(-SWIVEL, SWIVEL)
        tvTurn += (want - tvTurn) * (1f - kotlin.math.exp(-6f * dt))
        val k = ease(tvUp).coerceAtLeast(0.001f)
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, places[6], if (tvUp > 0f) places[7] else -90_000f, z); Matrix.rotateM(m, 0, tvTurn + if (tvAft) 0f else 180f, 0f, 1f, 0f); Matrix.scaleM(m, 0, k, k, 1f)
        engine.transformManager.run {
            setTransform(getInstance(ship[CINEMA].root), m)
            Matrix.scaleM(m, 0, places[10] / 2, places[11] / 2, 1f); setTransform(getInstance(panes[1]!!.root), m)
            Matrix.translateM(m, 0, 0f, 0f, 0.02f); setTransform(getInstance(covers[1]!!.root), m)
        }
    }
    private fun tvDepth() = if (tvAft) places[8] else at[1] + 2f
    private var tvUp = 1f
    private var tvAft = true
    private var tvTurn = 0f

    /** Satu gambar film di layar besar; lapisan depannya tetap milik lembar terakhir. */
    fun film(bmp: Bitmap) { if (!closed && swapChain != null && sheets[1] != null) upload(1, panes[1]!!, bmp) }

    private fun ease(x: Float) = x * x * (3 - 2 * x)

    /** Menaruh layar [i] di tempatnya; [k] tinggi dinding yang membawanya. */
    private fun hang(i: Int, k: Float) {
        val o = i * 6
        Matrix.setIdentityM(m, 0); Matrix.scaleM(m, 0, 1f, k.coerceAtLeast(0.001f), 1f); Matrix.translateM(m, 0, places[o], if (k > 0f) places[o + 1] else -90_000f, places[o + 2]); Matrix.rotateM(m, 0, places[o + 3], 0f, 1f, 0f)
        Matrix.scaleM(m, 0, places[o + 4] / 2, places[o + 5] / 2, 1f)
        engine.transformManager.run { setTransform(getInstance(panes[i]!!.root), m) }
        Matrix.translateM(m, 0, 0f, 0f, 0.006f)
        engine.transformManager.run { setTransform(getInstance(covers[i]!!.root), m) }
    }

    private fun direct(b: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()).put(b).apply { flip() }

    /** Mengganti isi satu layar. Sesudahnya halaman digulir oleh GPU, jadi gambarnya cukup dikirim sekali. */
    fun picture(i: Int, sheet: Sheet): Boolean {
        if (closed || swapChain == null || i !in panes.indices) return false
        upload(i, panes[i]!!, sheet.page); upload(panes.size + i, covers[i]!!, sheet.cover)
        sheets[i] = sheet
        scroll(i)
        return true
    }

    private fun upload(slot: Int, pane: FilamentInstance, bmp: Bitmap) {
        val old = pictures[slot]
        val t = old?.takeIf { it.getWidth(0) == bmp.width && it.getHeight(0) == bmp.height } ?: Texture.Builder().width(bmp.width).height(bmp.height).levels(4)
            .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8).usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE).build(engine)
        TextureHelper.setBitmap(engine, t, 0, bmp); t.generateMipmaps(engine)
        if (t === old) return
        val smooth = TextureSampler(TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE).apply { anisotropy = 4f }
        pane.materialInstances.forEach { it.setParameter("baseColorMap", t, smooth) }
        old?.let(engine::destroyTexture)
        pictures[slot] = t
    }

    private val uv = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private fun scroll(i: Int) {
        val s = sheets[i] ?: return
        uv[4] = s.seen; uv[5] = s.top(clock + i * 7f)
        for (x in panes[i]!!.materialInstances) x.setParameter("baseColorUvMatrix", MaterialInstance.FloatElement.MAT3, uv, 0, 1)
    }

    /** Memakai karakter 3D pilihan pemilik di kursi [i] setinggi [size] kali robot, atau kembali ke robot bila [file] kosong. false bila modelnya tidak bisa dibuka. */
    fun character(i: Int, file: String, size: Float = 1f): Boolean {
        sizes[i] = if (file.isEmpty()) 1f else size
        if (closed || (characters[i]?.file ?: "") == file) return true
        characters[i]?.let { it.puppet?.destroy(); scene.removeEntities(it.asset.entities); loader.destroyAsset(it.asset) }
        characters[i] = null
        val asset = if (file.isEmpty()) null else runCatching { loader.createAsset(direct(plain(java.io.File(file).readBytes()))) }.getOrNull()
        if (asset != null) { resources.loadResources(asset); asset.releaseSourceData(); scene.addEntities(asset.entities); characters[i] = Character(file, asset) }
        Native.officeWings(sim, i, characters[i]?.puppet?.flies == true)
        return file.isEmpty() || asset != null
    }

    /** Karakter unggahan. Gerak bawaannya dipakai bila namanya dikenali; selain itu badannya digerakkan langsung. */
    private inner class Character(val file: String, val asset: FilamentAsset) {
        val puppet = Puppet.of(engine, loader, resources, scene, asset)
        private val motions = Motions(asset)
        private val own = motions.run { listOf(idle, walk, sit, wave, cheer, nod, shake) }

        /** Gerak dipilih menurut keadaannya: mengetik saat bertugas, terbang di jalan jauh, dan mengeluarkan jurus saat menegur. */
        private fun live(who: Puppet, i: Int, o: Int, clip: Int, t: Float, busy: Boolean) {
            val says = at[o + 7]; val air = at[o + 8]; val angry = bodies[i].angry > 0f && says > 0f; val time = clock + i * 1.7f
            val rage = angry && clip == 6 && who.strikes && t < who.lasts("Power")
            val name = when {
                rage -> "Power"
                clip == 1 -> if (air > 0.25f) "Flying" else "Walking"
                clip == 2 -> if (busy && says == 0f) "Working" else "Seated"
                clip == 3 -> "Wave"; clip == 4 -> "ThumbsUp"
                says > 0f || angry -> "Talking"
                clip == 5 -> "Yes"; clip == 6 -> "No"; else -> "Idle"
            }
            val loops = name in setOf("Talking", "Idle", "Working", "Seated", "Flying")
            val mouth = if (says == 0f || rage) 0f else (0.5f + 0.5f * sin(time * 17f)) * (0.55f + 0.45f * sin(time * 5.3f)).coerceAtLeast(0.1f)
            val k = HEIGHT * sizes[i] / who.tall
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, at[o], LIFT * air + 0.03f * air * sin(time * 2.4f) - (sizes[i] - 1) * CHAIR * at[o + 5], at[o + 1])
            Matrix.rotateM(m, 0, Math.toDegrees(at[o + 2].toDouble()).toFloat(), 0f, 1f, 0f)
            Matrix.scaleM(m, 0, k, k, k)
            who.show(m, name, if (loops) time else t, time, mouth, if (rage) 0f else at[o + 6], air)
        }

        fun live(i: Int, o: Int, clip: Int, t: Float, talking: Boolean, busy: Boolean) {
            if (puppet != null) { live(puppet, i, o, clip, t, busy); return }
            motions.play(own[clip], t)
            val walking = clip == 1 && own[1] == null
            val hop = if (walking) kotlin.math.abs(sin(t * 8f)) * 0.05f else 0f
            val lean = if (walking) sin(t * 8f) * 5f else if (talking) sin(t * 5f) * 3f else sin(clock * 1.6f + o) * 0.8f
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, at[o], SEAT * at[o + 5] + hop, at[o + 1])
            Matrix.rotateM(m, 0, Math.toDegrees(at[o + 2].toDouble()).toFloat(), 0f, 1f, 0f)
            Matrix.rotateM(m, 0, lean, 0f, 0f, 1f)
            val k = HEIGHT * sizes[i] / motions.tall
            Matrix.scaleM(m, 0, k, k, k)
            motions.run { Matrix.translateM(m, 0, -center[0], half[1] - center[1], -center[2]) }
            engine.transformManager.run { setTransform(getInstance(asset.root), m) }
        }
    }

    /** Benda milik pemilik; urutannya sama dengan yang dikirim ke simulasi. */
    private var stuff = emptyList<Item>()
    private inner class Item(val key: String, val asset: FilamentAsset) {
        val motions = Motions(asset); var thing = Thing()
        fun live(x: Float, z: Float, yaw: Float, speed: Float) {
            val moving = speed > 0.05f; val step = clock * 9f
            motions.play(if (moving) motions.walk else null, clock)
            // Yang tidak punya gerak jalan sendiri melangkah kecil dan bergoyang.
            val hop = if (moving && motions.walk == null) kotlin.math.abs(sin(step)) * 0.05f * thing.size.coerceAtMost(1f) else 0f
            val up = if (thing.motion == Drift.MELAYANG) 0.35f + 0.08f * sin(clock * 1.5f + x) else hop
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, up, z)
            Matrix.rotateM(m, 0, Math.toDegrees(yaw.toDouble()).toFloat() + if (thing.motion == Drift.BERPUTAR) (clock * 40f) % 360f else 0f, 0f, 1f, 0f)
            if (hop > 0f) Matrix.rotateM(m, 0, sin(step) * 4f, 0f, 0f, 1f)
            val k = thing.size / motions.tall; Matrix.scaleM(m, 0, k, k, k)
            motions.run { Matrix.translateM(m, 0, -center[0], half[1] - center[1], -center[2]) }
            engine.transformManager.run { setTransform(getInstance(asset.root), m) }
        }
    }

    /** Memasang benda milik pemilik. Mengembalikan nama yang modelnya tidak bisa dibuka. */
    fun furnish(all: List<Thing>): List<String> {
        if (closed) return emptyList()
        val old = stuff.associateBy { it.key }.toMutableMap(); val failed = mutableListOf<String>()
        stuff = all.mapNotNull { t ->
            val key = "${t.id}|${t.file}|${t.color}|${t.glow}"
            val item = old.remove(key) ?: runCatching { loader.createAsset(direct(plain(java.io.File(t.file).readBytes()))) }.getOrNull()?.let { a ->
                resources.loadResources(a); a.releaseSourceData(); dye(a, t); scene.addEntities(a.entities); engine.flush(); Item(key, a)
            }
            if (item == null) failed += t.name else item.thing = t
            item
        }
        for (x in old.values) { scene.removeEntities(x.asset.entities); loader.destroyAsset(x.asset) }
        Native.officeFurnish(sim, stuff.flatMap { x -> x.thing.run { listOf((id.hashCode() and 0x7FFFFF).toFloat(), this.x, z, turn, maxOf(x.motions.half[0], x.motions.half[2]) * size / x.motions.tall, if (motion == Drift.BERKELIARAN) 1f else 0f, if (usable) 1f else 0f) } }.toFloatArray())
        return failed
    }
    /** Warna dan cahaya permintaan pemilik di atas material aslinya. */
    private fun dye(a: FilamentAsset, t: Thing) {
        val c = t.color.removePrefix("#").toIntOrNull(16)?.let(::linear)
        for (x in a.instance.materialInstances) {
            if (c != null && x.material.hasParameter("baseColorFactor")) x.setParameter("baseColorFactor", c[0], c[1], c[2], 1f)
            if (t.glow && x.material.hasParameter("emissiveFactor")) { val g = c ?: floatArrayOf(1f, 1f, 1f); x.setParameter("emissiveFactor", g[0] * 0.8f, g[1] * 0.8f, g[2] * 0.8f) }
        }
    }

    fun surface(s: Surface?) {
        if (closed) return
        swapChain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
        swapChain = s?.let { engine.createSwapChain(it, SwapChainFlags.CONFIG_DEFAULT) }
    }

    fun resize(w: Int, h: Int) { width = w.coerceAtLeast(1); height = h.coerceAtLeast(1); if (!closed) view.viewport = Viewport(0, 0, width, height) }

    fun paint(i: Int, color: Int) {
        val c = linear(color)
        robots[i]!!.materialInstances.filter { it.name == "Main" }.forEach { it.setParameter("baseColorFactor", c[0], c[1], c[2], 1f) }
    }

    fun step(dt: Float, busy: BooleanArray) {
        if (closed) return
        clock += dt
        at = Native.officeStep(sim, dt, busy)
        // Tanpa layar, perintah gambar tidak pernah dikosongkan dan antreannya meluap sampai aplikasi tertutup paksa.
        if (swapChain == null) return
        beat++
        // Yang duduk atau berdiri diam di kejauhan cukup diperbarui tiap gambar kedua; mata tidak melihat bedanya di 120 Hz.
        for (i in 0 until people) if (dt > 0.012f || (i + beat) % 2 == 0 || focus == i || at[2 + i * STRIDE + 3].toInt() == 1) pose(i, busy.getOrElse(i) { false })
        val now = Native.officeStuff(sim); if (now.size == stuff.size * 4) stuff.forEachIndexed { i, x -> x.live(now[i * 4], now[i * 4 + 1], now[i * 4 + 2], now[i * 4 + 3]) }
        for (i in sheets.indices) scroll(i)
        aim(dt); fly(dt)
    }

    /** Ucapan yang sedang dikatakan karyawan [i]: nomor percakapan kali [LINES] ditambah urutannya, negatif bila ia yang didatangi, 0 bila diam. */
    fun says(i: Int) = at[2 + i * STRIDE + 7].toInt()
    fun atDesk(i: Int) = at[2 + i * STRIDE + 5] > 0.9f

    /** Perasaan dari gerak badan: yang marah condong sambil menggeleng, yang ditegur menunduk. */
    fun mood(i: Int, angry: Boolean, sad: Boolean) { bodies[i].angry = if (angry) 0.55f else 0f; bodies[i].sad = if (sad) 0.8f else 0f }

    private fun pose(i: Int, busy: Boolean) {
        val o = 2 + i * STRIDE
        val clip = at[o + 3].toInt(); val t = at[o + 4]; val seat = at[o + 5]
        if (clip != shown[i]) { before[i] = shown[i]; beforeAt[i] = lastAt[i]; shown[i] = clip }
        lastAt[i] = t
        characters[i]?.let { c ->
            c.live(i, o, clip, t, at[o + 7] != 0f, busy)
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, 0f, -50f, 0f); engine.transformManager.run { setTransform(getInstance(robots[i]!!.root), m) }
            return
        }
        val a = robots[i]!!.animator
        // Animasi bawaan tidak menyentuh semua tulang ini. Tanpa dikembalikan dulu, putaran tiap gambar menumpuk di atas yang sebelumnya.
        bodies[i].rest()
        a.applyAnimation(clips[clip], moment(a.getAnimationDuration(clips[clip]), clip, t))
        if (before[i] >= 0 && t < BLEND) a.applyCrossFade(clips[before[i]], moment(a.getAnimationDuration(clips[before[i]]), before[i], beforeAt[i] + t), t / BLEND)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, at[o], SEAT * seat, at[o + 1])
        Matrix.rotateM(m, 0, Math.toDegrees(at[o + 2].toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.scaleM(m, 0, scale, scale, scale)
        engine.transformManager.run { setTransform(getInstance(robots[i]!!.root), m) }
        bodies[i].live(m, clip, seat, at[o + 6], busy && seat > 0.95f && at[o + 7] == 0f, at[o + 7] != 0f, clock + i * 1.7f)
        a.updateBoneMatrices()
    }

    /** Tulang yang digerakkan langsung di atas animasi bawaan: kepala menoleh, tangan mengetik dan menerangkan, badan bernapas. */
    private inner class Body(inst: FilamentInstance) {
        // Beberapa mesh memakai nama yang sama dengan tulangnya; tulangnya yang punya anak.
        private val tm = engine.transformManager
        private val parts = inst.entities.groupBy { team.getName(it) }
        private fun bone(name: String) = parts.getValue(name).map(tm::getInstance).maxBy(tm::getChildCount)
        private val head = bone("Head"); private val torso = bone("Torso")
        private val upper = intArrayOf(bone("UpperArm.L"), bone("UpperArm.R")); private val lower = intArrayOf(bone("LowerArm.L"), bone("LowerArm.R"))
        private val moved = intArrayOf(head, torso, upper[0], upper[1], lower[0], lower[1])
        private val rests = moved.map { b -> FloatArray(16).also { tm.getTransform(b, it) } }
        private var typing = 0f; private var telling = 0f; private var anger = 0f; private var gloom = 0f
        var angry = 0f; var sad = 0f

        fun rest() { for (k in moved.indices) tm.setTransform(moved[k], rests[k]) }

        fun live(root: FloatArray, clip: Int, seat: Float, look: Float, types: Boolean, tells: Boolean, t: Float) {
            typing += ((if (types) 1f else 0f) - typing) * 0.14f; telling += ((if (tells) 1f else 0f) - telling) * 0.14f
            anger += (angry - anger) * 0.1f; gloom += (sad - gloom) * 0.1f
            spin(torso, sin(t * 1.6f) * 1.2f + telling * sin(t * 2.7f) * 1.6f + anger * 12f, 0f)
            val nod = telling * sin(t * 6.3f) * 3.5f + gloom * 14f + if (typing > 0.5f) 6f + sin(t * 0.9f) * 2f else 0f
            spin(head, nod, Math.toDegrees(look.toDouble()).toFloat() + anger * sin(t * 7f) * 7f)
            if (seat > 0.5f) for (k in 0..1) {
                // Siku sedikit terbuka, ujung tangan bergantian menekan papan ketik.
                val s = if (k == 0) 1f else -1f; val tap = maxOf(0f, sin(t * 11f + k * 2.2f)) * maxOf(0f, sin(t * 1.3f)) * 0.05f
                reach(upper[k], root, s * 0.5f, 0.34f, 0.12f, typing * seat); reach(lower[k], root, s * 0.13f + sin(t * 2.3f + k) * 0.03f, 0.53f + tap, 0.46f, typing * seat)
            }
            if (telling > 0.02f && clip != 3 && clip != 4) {
                // Tangan kanan ikut menerangkan.
                val up = 0.72f + sin(t * 3.1f) * 0.13f
                reach(upper[1], root, -0.5f, 0.55f, 0.2f, telling * 0.85f); reach(lower[1], root, -0.34f + sin(t * 2.1f) * 0.12f, up, 0.62f, telling * 0.85f)
            }
        }

        private val a = FloatArray(16); private val b = FloatArray(16); private val c = FloatArray(16); private val r = FloatArray(16)
        private fun spin(bone: Int, pitch: Float, yaw: Float) {
            tm.getTransform(bone, a); Matrix.rotateM(a, 0, yaw, 0f, 1f, 0f); Matrix.rotateM(a, 0, pitch, 1f, 0f, 0f); tm.setTransform(bone, a)
        }

        /** Mengarahkan sumbu tulang ke titik di ruang badan (meter), sebesar [weight]. */
        private fun reach(bone: Int, root: FloatArray, x: Float, y: Float, z: Float, weight: Float) {
            if (weight < 0.02f) return
            tm.getWorldTransform(bone, a)
            val g = floatArrayOf(x / scale, y / scale, z / scale, 1f); val to = FloatArray(4); Matrix.multiplyMV(to, 0, root, 0, g, 0)
            val n = unit(a[4], a[5], a[6]); val d = unit(to[0] - a[12], to[1] - a[13], to[2] - a[14])
            val w = unit(n[0] + (d[0] - n[0]) * weight, n[1] + (d[1] - n[1]) * weight, n[2] + (d[2] - n[2]) * weight)
            val axis = floatArrayOf(n[1] * w[2] - n[2] * w[1], n[2] * w[0] - n[0] * w[2], n[0] * w[1] - n[1] * w[0])
            val angle = Math.toDegrees(kotlin.math.acos((n[0] * w[0] + n[1] * w[1] + n[2] * w[2]).coerceIn(-1f, 1f)).toDouble()).toFloat()
            if (angle < 0.05f || kotlin.math.abs(axis[0]) + kotlin.math.abs(axis[1]) + kotlin.math.abs(axis[2]) < 1e-5f) return
            Matrix.setIdentityM(r, 0); Matrix.translateM(r, 0, a[12], a[13], a[14]); Matrix.rotateM(r, 0, angle, axis[0], axis[1], axis[2]); Matrix.translateM(r, 0, -a[12], -a[13], -a[14])
            Matrix.multiplyMM(b, 0, r, 0, a, 0)
            tm.getWorldTransform(tm.getInstance(tm.getParent(bone)), c)
            if (Matrix.invertM(r, 0, c, 0)) { Matrix.multiplyMM(a, 0, r, 0, b, 0); tm.setTransform(bone, a) }
        }
        private fun unit(x: Float, y: Float, z: Float): FloatArray { val l = kotlin.math.sqrt(x * x + y * y + z * z).coerceAtLeast(1e-9f); return floatArrayOf(x / l, y / l, z / l) }
    }

    /** Gerak berulang diputar terus; gerak sekali jalan berhenti di pose akhirnya. */
    private fun moment(length: Float, clip: Int, t: Float) = if (clip in LOOPS) t % length else t.coerceAtMost(length - 0.01f)

    private val v = FloatArray(16)
    private val p = FloatArray(16)
    private fun aim(dt: Float) {
        val aspect = width.toFloat() / height
        val (e, t, f) = close(aspect) ?: wide(aspect)
        // Kamera meluncur ke tujuan barunya; saat pertama dibuka langsung di tempat.
        val k = if (eye[0].isNaN()) 1f else 1f - kotlin.math.exp(-5f * dt)
        if (k == 1f) e.copyInto(eye)
        for (n in 0..2) { eye[n] += (e[n] - eye[n]) * k; target[n] += (t[n] - target[n]) * k }
        fov += (f - fov) * k
        camera.setProjection(fov, aspect.toDouble(), 0.1, SIGHT.toDouble(), Camera.Fov.VERTICAL)
        camera.lookAt(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(), target[0].toDouble(), target[1].toDouble(), target[2].toDouble(), 0.0, 1.0, 0.0)
        camera.setExposure(16f, 1f / 125f, 100f)
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], target[0], target[1], target[2], 0f, 1f, 0f)
        Matrix.perspectiveM(p, 0, fov.toFloat(), aspect, 0.1f, SIGHT)
        Matrix.multiplyMM(project, 0, p, 0, v, 0)
    }

    /** Mendekat ke papan, TV, atau karyawan. Yang duduk dilihat dari balik bahunya supaya layarnya terbaca. */
    private fun close(aspect: Float): Triple<FloatArray, FloatArray, Double>? {
        val i = focus ?: return null
        if (i < 0) {
            val o = if (i == BOARD) 0 else 6
            val angle = Math.toRadians(places[o + 3].toDouble()).toFloat(); val half = tan(Math.toRadians(NEAR_FOV / 2)).toFloat()
            val far = maxOf(places[o + 4] / 2 / (half * aspect), places[o + 5] / 2 / half) * 1.08f
            return Triple(floatArrayOf(places[o] + sin(angle) * far, places[o + 1] + far * 0.16f, places[o + 2] + cos(angle) * far), floatArrayOf(places[o], places[o + 1], places[o + 2]), NEAR_FOV)
        }
        if (i >= people) return null
        val o = 2 + i * STRIDE
        if (!atDesk(i)) {
            val yaw = Math.toRadians(turn.toDouble()).toFloat()
            return Triple(floatArrayOf(at[o] + sin(yaw) * 3f, 1.9f, at[o + 1] + cos(yaw) * 3f), floatArrayOf(at[o], 0.95f, at[o + 1]), NEAR_FOV)
        }
        val s = if (cos(at[o + 2]) > 0) 1f else -1f; val q = 12 + i * 6
        return Triple(floatArrayOf(at[o] - 0.95f * s, 1.5f, at[o + 1] - 0.8f * s), floatArrayOf(places[q] + 0.16f * s, 0.98f, places[q + 2]), NEAR_FOV)
    }

    private fun wide(aspect: Float): Triple<FloatArray, FloatArray, Double> {
        // Seluruh ruangan harus muat: bola pembungkusnya diukur ke sisi layar yang lebih sempit.
        val (w, d) = at
        val radius = kotlin.math.sqrt(w * w + d * d) * 0.86f
        val half = Math.toRadians(FOV / 2.0).toFloat()
        val narrow = if (aspect < 1) kotlin.math.atan(tan(half) * aspect) else half
        val far = radius / sin(narrow) * zoom
        val yaw = Math.toRadians(turn.toDouble()).toFloat(); val pitch = Math.toRadians(tilt.toDouble()).toFloat()
        val ty = 1.7f
        return Triple(floatArrayOf(sin(yaw) * cos(pitch) * far, ty + sin(pitch) * far, cos(yaw) * cos(pitch) * far), floatArrayOf(0f, ty, 0f), FOV)
    }

    /** Titik di atas kepala karyawan [i]: x dan y dalam 0..1 layar, lalu jaraknya dari kamera. */
    fun head(i: Int, out: FloatArray) {
        val o = 2 + i * STRIDE
        val seat = if (characters[i]?.puppet != null) (SEAT - HEIGHT * 0.08f) - (sizes[i] - 1) * CHAIR else SEAT - HEIGHT * 0.08f
        point(at[o], HEIGHT * sizes[i] + 0.12f + seat * at[o + 5] + LIFT * at[o + 8], at[o + 1], out)
    }

    /** Pusat papan tulis atau TV di layar. */
    fun pane(which: Int, out: FloatArray) {
        if ((if (which == BOARD) open[STERN] else tvUp) < 0.5f) { out.fill(-9f); return }
        if (which == BOARD) point(places[0], places[1], places[2], out) else point(places[6], places[7], tvDepth(), out)
    }

    private fun point(x: Float, y: Float, z: Float, out: FloatArray) {
        val p = floatArrayOf(x, y, z, 1f); val r = FloatArray(4)
        Matrix.multiplyMV(r, 0, project, 0, p, 0)
        out[0] = (r[0] / r[3] + 1) / 2; out[1] = (1 - r[1] / r[3]) / 2; out[2] = r[3]
    }

    /** false bila GPU masih mengerjakan gambar sebelumnya. */
    fun render(nanos: Long): Boolean {
        val s = swapChain ?: return false
        // Gambar yang dilewati karena GPU sibuk tetap harus mengosongkan antreannya.
        if (renderer.beginFrame(s, nanos)) { renderer.render(view); renderer.endFrame(); return true }
        engine.flush(); return false
    }

    private val spot = FloatArray(3)
    fun look() = OfficeLook(
        FloatArray(people * 3).also { for (i in 0 until people) { head(i, spot); spot.copyInto(it, i * 3) } }, IntArray(people, ::says), BooleanArray(people, ::atDesk),
        FloatArray(6).also { pane(BOARD, spot); spot.copyInto(it); pane(TV, spot); spot.copyInto(it, 3) },
    )

    fun close() {
        if (closed) return
        surface(null); closed = true
        ship.forEach(loader::destroyAsset); loader.destroyAsset(team); loader.destroyAsset(glass); loader.destroyAsset(film)
        characters.filterNotNull().forEach { it.puppet?.destroy(); loader.destroyAsset(it.asset) }
        stuff.forEach { loader.destroyAsset(it.asset) }
        pictures.filterNotNull().forEach(engine::destroyTexture)
        resources.destroy(); loader.destroy(); materials.destroyMaterials(); materials.destroy()
        engine.destroyIndirectLight(light); engine.destroyColorGrading(grading); engine.destroyEntity(sun)
        engine.destroyView(view); engine.destroyScene(scene); engine.destroyRenderer(renderer)
        engine.destroyCameraComponent(cameraEntity)
        entities.destroy(sun); entities.destroy(cameraEntity)
        engine.destroy()
    }

    companion object {
        init { Filament.init(); Gltfio.init() }

        /** Nomor bagian kapal: buritan, atap, semburan mesin, awal langit, dan rangka layar besar. */
        private const val STERN = 1
        private const val ROOF = 6
        private const val FLAME = 7
        private const val SKY = 10
        private const val CINEMA = 13
        private const val PARTS = 14
        /** Putaran layar besar ke tiap sisi, dalam derajat. */
        private const val SWIVEL = 50f
        /** Sama dengan LINES di core/src/office.rs. */
        const val LINES = 8
        /** Lama dinding terbuka atau tertutup, dalam detik. */
        private const val FOLD = 0.35f
        /** Langitnya berjarak 150 dari kamera. */
        private const val SIGHT = 400f
        /** Jarak pandang awal, jarak saat atapnya menutup, dan jarak untuk melihat seluruh kapal. */
        const val HOME = 1.15f
        const val OUT = 1.8f
        const val AFAR = 2.5f
        const val BOARD = -1
        const val TV = -2
        private const val STRIDE = 9
        /** Ketinggian terbang di atas lantai. */
        private const val LIFT = 0.75f
        private const val NEAR_FOV = 46.0
        const val FOV = 30.0
        const val HEIGHT = 1.4f
        const val SEAT = 0.2f
        /** Tinggi dudukan kursi, sama dengan CHAIR di core/src/rig.rs. */
        private const val CHAIR = 0.335f
        const val BLEND = 0.35f
        /** Urutannya sama dengan CLIPS di core/src/office.rs. */
        val CLIPS = listOf("Idle", "Walking", "Sitting", "Wave", "ThumbsUp", "Yes", "No")
        val LOOPS = setOf(0, 1)

        /**
         * Karakter tanpa perubahan bentuk wajah (morph). Di sebuah ponsel pemilik, kepala karyawan sesekali membesar menutupi ruangan;
         * hanya kepala yang memakai morph, sedangkan tulangnya terukur tetap.
         */
        fun plain(glb: ByteArray): ByteArray {
            val source = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN); val length = source.getInt(12)
            fun JsonObject.but(vararg keys: String, change: Map<String, JsonElement> = emptyMap()) = JsonObject(filterKeys { it !in keys } + change)
            fun JsonObject.each(key: String, f: (JsonObject) -> JsonObject) = JsonArray(get(key)?.jsonArray.orEmpty().map { f(it.jsonObject) })
            val g = Json.parseToJsonElement(String(glb, 20, length)).jsonObject
            // Nama morph di "extras" ikut dibuang: tanpa morph-nya, Filament menulis nama itu di luar memorinya.
            val out = g.but(change = mapOf(
                "meshes" to g.each("meshes") { m -> m.but("weights", "extras", change = mapOf("primitives" to m.each("primitives") { it.but("targets") })) },
                "nodes" to g.each("nodes") { it.but("weights") },
                "animations" to g.each("animations") { a ->
                    a.but(change = mapOf("channels" to JsonArray(a.getValue("channels").jsonArray.filter { it.jsonObject.getValue("target").jsonObject.getValue("path").jsonPrimitive.content != "weights" })))
                }.let { all -> JsonArray(all.filter { it.jsonObject.getValue("channels").jsonArray.isNotEmpty() }) },
            ).filterKeys(g::containsKey)).toString().toByteArray()
            val json = out + ByteArray((4 - out.size % 4) % 4) { ' '.code.toByte() }; val rest = glb.size - 20 - length
            return ByteBuffer.allocate(20 + json.size + rest).order(ByteOrder.LITTLE_ENDIAN).put(glb, 0, 8).putInt(20 + json.size + rest)
                .putInt(json.size).put(glb, 16, 4).put(json).put(glb, 20 + length, rest).array()
        }
    }
}
