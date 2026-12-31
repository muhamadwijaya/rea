package id.studio3d.app

import androidx.activity.compose.setContent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Action
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Effect
import id.studio3d.app.core.Presenter
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.MusicMood
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import id.studio3d.app.core.Storyboard
import id.studio3d.app.core.WordTime
import id.studio3d.app.core.args
import id.studio3d.app.media.Clipper
import id.studio3d.app.media.Cut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** Hanya di build debug, dijalankan lewat adb: render semua adegan, potong klip, atau coba bengkel terhadap server tiruan. */
class RenderTestActivity : androidx.activity.ComponentActivity() {
    private val app get() = application as StudioApp
    private val dir get() = getExternalFilesDir(null)!!

    /** Menerbitkan ke halaman tiruan lewat jendela maya yang sama dengan yang dipakai di ponsel. */
    private suspend fun tiktok() {
        val page = File(dir, "tiktok.html").readBytes(); val video = File(dir, "video.mp4").apply { writeBytes(ByteArray(300_000)) }
        id.studio3d.app.media.Web.stand = { u -> if (u.startsWith("https://www.tiktok.com/tiktokstudio")) android.webkit.WebResourceResponse("text/html", "utf-8", page.inputStream()) else null }
        kotlinx.coroutines.withContext(Dispatchers.Main) { android.webkit.CookieManager.getInstance().run { setCookie("https://www.tiktok.com", "sessionid=0123456789abcdef; path=/; secure"); flush() } }
        val desk = id.studio3d.app.media.WebDesk(app, id.studio3d.app.media.Site.TIKTOK); val post = AppJson.encodeToJsonElement(id.studio3d.app.media.WebPost(video.path, "Kenapa laut asin?\n\n#laut", "private", true, false))
        Log.i("UJI", "isi ${desk.run("fill", post) { false }}"); Log.i("UJI", "tekan ${desk.run("press", kotlinx.serialization.json.JsonNull) { false }}")
    }

    /** Jendela TikTok yang terlihat: verifikasi di halaman tiruan hilang sendiri, lalu videonya harus terbit tanpa disentuh. */
    private suspend fun tiktokWindow() {
        val page = File(dir, "tiktok.html").readBytes()
        id.studio3d.app.media.Web.stand = { u -> if (u.startsWith("https://www.tiktok.com/tiktokstudio")) android.webkit.WebResourceResponse("text/html", "utf-8", page.inputStream()) else null }
        val job = app.core.state.value.jobs.first { it.stage == id.studio3d.app.core.Stage.SHARE }
        kotlinx.coroutines.withContext(Dispatchers.Main) { setContent { id.studio3d.app.ui.WebWindow(app, id.studio3d.app.media.Site.TIKTOK, job) { Log.i("UJI", "jendela selesai $it") } } }
        repeat(60) { delay(2_000); app.core.state.value.jobs.first { it.id == job.id }.let { Log.i("UJI", "pekerjaan ${it.stage} ${it.error}"); if (it.stage == id.studio3d.app.core.Stage.LIVE) return } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoroutineScope(Dispatchers.Default).launch {
            val start = System.currentTimeMillis()
            try {
                when (intent.getStringExtra("uji")) {
                    "antrean" -> runOnUiThread { bare() }
                    "kantor" -> runOnUiThread { hiddenOffice() }
                    "tulang" -> kotlinx.coroutines.withContext(Dispatchers.Main) { bones(true); bones(false) }
                    "layar" -> kotlinx.coroutines.withContext(Dispatchers.Main) { screens() }
                    "bengkel" -> workshop(intent.getStringExtra("url")!!)
                    "klip" -> Clipper(app).cut(
                        Cut(File(dir, "sumber.mp4").toURI().toString(), 2.0, 8.0, "Ini teks uji untuk potongan klip".split(" ").mapIndexed { i, w -> WordTime(w, i * 1f, i + 1f) }, true, 360, 640, 1_500_000, 0x6A4BD8, File(dir, "klip.mp4").path),
                    ) { false }
                    "film" -> weave()
                    "model" -> shoot(scenes().run { copy(shots = shots.take(2)) }, mapOf("0" to File(dir, "model.glb").path, "1" to File(dir, "model.glb").path))
                    "foto" -> shoot(scenes().run { copy(shots = shots.take(2)) }, photo = File(cacheDir, "foto.png").also { f -> f.outputStream().use { photo().compress(Bitmap.CompressFormat.PNG, 100, it) } }.path)
                    "diam" -> stills()
                    "halaman" -> page()
                    "tiktok" -> tiktok()
                    "jendela" -> tiktokWindow()
                    "gudang" -> shelf()
                    "tokoh" -> java.util.concurrent.Executors.newSingleThreadExecutor().let { x -> kotlinx.coroutines.withContext(x.asCoroutineDispatcher()) { figures() } }
                    "ruang" -> kotlinx.coroutines.withContext(Dispatchers.Main) { room() }
                    "kapal" -> java.util.concurrent.Executors.newSingleThreadExecutor().let { x -> kotlinx.coroutines.withContext(x.asCoroutineDispatcher()) { ship() } }
                    "ukuran" -> java.util.concurrent.Executors.newSingleThreadExecutor().let { x -> kotlinx.coroutines.withContext(x.asCoroutineDispatcher()) { sizes() } }
                    "dialog" -> kotlinx.coroutines.withContext(Dispatchers.Main) {
                        val files = File(dir, "tokoh").listFiles()!!.sorted().map { it.path }; val office = intent.getStringExtra("kantor") != "0"
                        val others = listOf(id.studio3d.app.media.Peer("Dina", "", 1f), id.studio3d.app.media.Peer("Raka", files[1], 0.9f))
                        setContent { id.studio3d.app.ui.StudioTheme { id.studio3d.app.ui.SizeDialog(office, 0xEC4647, id.studio3d.app.media.Peer("Karakter ini", files[0], 1.25f), others, true, {}, {}) } }; delay(40_000)
                    }
                    "bioskop" -> kotlinx.coroutines.withContext(Dispatchers.Main) { movie() }
                    "lantai" -> kotlinx.coroutines.withContext(Dispatchers.Main) { floor() }
                    "contoh" -> app.core.call("sample", args("out" to File(dir, "uji.mp4").path))
                    else -> shoot(scenes())
                }
                Log.i("UJI", "SELESAI dalam ${System.currentTimeMillis() - start} ms")
            } catch (e: Throwable) {
                Log.e("UJI", "GAGAL", e)
            }
        }
    }

    /** Cerita film: baca bingkai dan wajah dari film.mp4, rangkai dua bab beserta halaman komik dan sensornya, lalu satukan. */
    private fun weave() {
        val w = id.studio3d.app.media.Weaver(app); val film = File(dir, "film.mp4").toURI().toString(); val out = File(dir, "bingkai").apply { mkdirs() }
        val seen = w.frames(id.studio3d.app.media.Shots(film, listOf(1.0, 8.0, 15.0), 384, true, out.path)) { false }; Log.i("UJI", "film ${seen.seconds} detik, ${seen.files}, wajah ${seen.face}")
        val sound = File(dir, "narasi.wav"); val page = seen.files[0]
        fun chapter(n: Int, from: Long) = File(dir, "bab-$n.mp4").also { f ->
            val items = listOf(id.studio3d.app.media.Piece(ms = 700, image = page), id.studio3d.app.media.Piece(ms = 800, image = seen.files[1]), id.studio3d.app.media.Piece(from, 2_500), id.studio3d.app.media.Piece(from + 5_000, 2_000, true))
            val texts = listOf(id.studio3d.app.media.Note("Ia tidak sadar pintunya terkunci", 0f, 2.5f), id.studio3d.app.media.Note("Lari!", 3f, 5f))
            w.weave(id.studio3d.app.media.Weave(film, items, texts, sound.path, 640, 360, 1_200_000, null, f.path)) { false }; Log.i("UJI", "bab $n ${f.length()}")
        }
        val a = chapter(1, 2_000); val b = chapter(2, 9_000)
        w.join(id.studio3d.app.media.Join(listOf(a.path, b.path), File(dir, "utuh.mp4").path, 640, 360, 1_200_000)) { false }
        Log.i("UJI", "utuh ${w.frames(id.studio3d.app.media.Shots(File(dir, "utuh.mp4").toURI().toString(), emptyList(), 0, false, "")) { false }.seconds} detik")
    }

    private fun bare() {
        com.google.android.filament.gltfio.Gltfio.init()
        val e = com.google.android.filament.Engine.create(); val b = assets.open("robot.glb").use { it.readBytes() }
        val l = com.google.android.filament.gltfio.AssetLoader(e, com.google.android.filament.gltfio.UbershaderProvider(e), com.google.android.filament.EntityManager.get())
        val r = arrayOfNulls<com.google.android.filament.gltfio.FilamentInstance>(16)
        val a = l.createInstancedAsset(java.nio.ByteBuffer.allocateDirect(b.size).put(b).apply { flip() }, r)!!; com.google.android.filament.gltfio.ResourceLoader(e, true).loadResources(a); e.flushAndWait()
        for (n in 1..200) { r.forEach { it!!.animator.updateBoneMatrices() }; Log.i("UJI", "putaran $n") }
    }

    /** Karakter bersendi dari folder tokoh: di adegan video, lalu di kantor saat bekerja, terbang, dan menegur. */
    private suspend fun figures() {
        val files = File(dir, "tokoh").listFiles()!!.sorted(); val board = scenes().shots
        val moves = listOf(Move.LARI to Mood.NETRAL, Move.DIAM to Mood.MARAH, Move.JALAN to Mood.NETRAL, Move.MELAMBAI to Mood.NETRAL)
        for ((n, f) in files.withIndex()) if (intent.getStringExtra("ke")?.contains("$n") != false) {
            val shots = moves.mapIndexed { i, (m, d) -> id.studio3d.app.media.FilmShot(board[i].copy(move = m, mood = d, camera = CameraMove.RENDAH, robot = if (i == 3) Presenter.DI_SAMPING else Presenter.UTAMA), 0f, 4f, emptyList()) }
            val to = File(dir, "hasil-$n").apply { mkdirs() }
            id.studio3d.app.media.Filmer(this).stills(id.studio3d.app.media.Stills(shots, 0xEC4647, f.path, dir = to.path)) { false }
            id.studio3d.app.media.Filmer(this).stills(id.studio3d.app.media.Stills(shots.takeLast(1).map { id.studio3d.app.media.FilmShot(it.shot.copy(move = Move.DIAM, robot = Presenter.UTAMA), 0f, 4f, emptyList()) }, 0xEC4647, f.path, dir = File(to, "potret").apply { mkdirs() }.path, alone = true)) { false }
            Log.i("UJI", "adegan ${f.name}")
        }
        val w = 540; val h = 420; val n = 12; val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3)
        val sim = id.studio3d.app.core.Native.officeOpen(n, 3); val o = id.studio3d.app.media.Office3D(this, sim, n, 0xEC4647)
        o.surface(reader.surface); o.resize(w, h)
        for ((i, f) in files.withIndex()) Log.i("UJI", "kantor ${f.name} ${o.character(i, f.path)}")
        o.mood(0, true, false); o.mood(11, false, true); o.focus = 0
        val sheet = Bitmap.createBitmap(w * 3, h * 3, Bitmap.Config.ARGB_8888); var k = 0
        suspend fun snap() {
            o.render(System.nanoTime()); delay(900)
            reader.acquireLatestImage()?.use { img -> val p = img.planes[0]; val b = Bitmap.createBitmap(p.rowStride / 4, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }; Canvas(sheet).drawBitmap(b, (k % 3) * w * 1f, (k / 3) * h * 1f, null) }; k++
        }
        val busy = BooleanArray(n) { true }; val engine = o.javaClass.getDeclaredField("engine").apply { isAccessible = true }.get(o) as com.google.android.filament.Engine
        // Di aplikasi tiap langkah diikuti satu gambar yang mengosongkan antrean; di sini antreannya dikosongkan sendiri.
        fun run(s: Float) { var t = 0f; var n = 0; while (t < s) { o.step(0.05f, busy); t += 0.05f; if (++n % 5 == 0 || s < 0.1f) engine.flushAndWait() } }
        run(6f); snap(); o.focus = 1; run(2f); snap()
        busy[0] = false; o.focus = 0; id.studio3d.app.core.Native.officeTalk(sim, 0, 11, floatArrayOf(9f, 2f), true)
        val at = o.javaClass.getDeclaredField("at").apply { isAccessible = true }; fun of(x: Int) = (at.get(o) as FloatArray)[2 + x]
        var guard = 0; while (of(8) < 0.95f && guard++ < 400) run(0.05f); run(0.4f); snap(); o.focus = null; snap(); o.focus = 0
        guard = 0; while (of(7) <= 0f && guard++ < 900) run(0.05f); run(1.0f); snap(); run(0.4f); snap(); run(1.6f); snap(); o.focus = null; run(1f); snap(); o.focus = 2; run(1f); snap()
        File(dir, "kantor.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        o.close(); Log.i("UJI", "kantor selesai $k gambar")
    }

    /** Kantor dari dekat dan jauh, dengan satu karakter unggahan. */
    private suspend fun room() {
        val w = 540; val h = 420; val n = 14; val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3)
        val o = id.studio3d.app.media.Office3D(this, id.studio3d.app.core.Native.officeOpen(n, 1), n, 0xEC4647)
        o.surface(reader.surface); o.resize(w, h)
        val own = File(filesDir, "uji-karakter.glb").apply { writeBytes(id.studio3d.app.core.Native.mesh("KUCING", 0, 0)) }
        Log.i("UJI", "karakter ${o.character(2, own.path)}, berkas rusak ${o.character(3, "/tidak/ada")}")
        o.mood(0, true, false); o.mood(1, false, true)
        val sheet = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
        val ink = android.graphics.Paint().apply { textSize = 60f }
        val page = Bitmap.createBitmap(640, 1440, Bitmap.Config.ARGB_8888).apply { eraseColor(-1); Canvas(this).run { for (y in 1..18) drawText("Baris $y dari 18", 40f, y * 78f, ink) } }
        val cover = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { Canvas(this).run { drawColor(0); drawRect(0f, 0f, 640f, 50f, ink.apply { color = 0xFFEC4647.toInt() }) } }
        val tv = id.studio3d.app.media.Sheet("uji", page, cover, 16 / 9f)
        for (i in 1..6) o.picture(i, tv); for (i in 0 until n) o.paint(i, 0xEC4647)
        for ((k, z) in listOf(1f, 0.5f, 1f, 1f).withIndex()) {
            o.zoom = z; if (k >= 2) o.focus = id.studio3d.app.media.Office3D.TV
            for (s in 1..45) { o.step(0.05f, BooleanArray(n) { it % 2 == 0 }); if (k == 0 && s > 25 || s > 42) o.render(System.nanoTime()) else if (s % 10 == 0) delay(1) }
            delay(1500)
            reader.acquireLatestImage()?.use { img ->
                val p = img.planes[0]; val b = Bitmap.createBitmap(p.rowStride / 4, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }
                Canvas(sheet).drawBitmap(b, (k % 2) * w * 1f, (k / 2) * h * 1f, null)
            }
        }
        File(dir, "ruang.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        o.close()
    }

    private fun engineOf(o: Any) = o.javaClass.getDeclaredField("engine").apply { isAccessible = true }.get(o) as com.google.android.filament.Engine
    private suspend fun snap(reader: android.media.ImageReader, to: Canvas, x: Int, y: Int, e: com.google.android.filament.Engine) {
        e.flushAndWait(); delay(1_500)
        reader.acquireLatestImage()?.use { img -> val p = img.planes[0]; to.drawBitmap(Bitmap.createBitmap(p.rowStride / 4, img.height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }, x * 1f, y * 1f, null) } ?: Log.i("UJI", "gambar kosong di $x,$y")
    }

    /** Kapal dari segala arah, dari dalam dan dari luar. Karakter dari folder tokoh dipakai dengan ukuran berbeda. */
    private suspend fun ship() {
        val w = 540; val h = 560; val n = intent.getStringExtra("orang")?.toInt() ?: 12; val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3)
        val o = id.studio3d.app.media.Office3D(this, id.studio3d.app.core.Native.officeOpen(n, 1), n, 0xEC4647); val e = engineOf(o)
        o.surface(reader.surface); o.resize(w, h)
        File(dir, "tokoh").listFiles()?.sorted()?.forEachIndexed { i, f -> Log.i("UJI", "karakter ${f.name} ${o.character(i, f.path, listOf(1.3f, 0.7f, 1f, 1.5f)[i % 4])}") }
        val board = Bitmap.createBitmap(640, 303, Bitmap.Config.ARGB_8888).apply { eraseColor(-1); Canvas(this).drawText("Papan tulis", 60f, 160f, android.graphics.Paint().apply { textSize = 80f }) }
        o.picture(0, id.studio3d.app.media.Sheet("uji", board, Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888), 1f))
        val state = app.core.state.value; val team = state.staff.filter { it.platform == id.studio3d.app.core.Platform.YOUTUBE }; val now = System.currentTimeMillis()
        val jobs = listOf("Meriset tren dan ide konten", "Meriset jam FYP", "Menulis naskah", "Menyusun adegan").mapIndexed { i, t -> team[i + 1].id to id.studio3d.app.core.Working(t, now - 40_000L * i) }.toMap()
        o.picture(1, id.studio3d.app.media.Screens { 0 }.tv(id.studio3d.app.media.Show.SURVEI, id.studio3d.app.core.Platform.YOUTUBE, team, jobs, null, state, { null }, null))
        for (i in 0 until n) o.paint(i, 0xEC4647)
        val views = listOf(Triple(32f, 33f, 1.15f), Triple(122f, 33f, 1.15f), Triple(212f, 33f, 1.15f), Triple(302f, 33f, 1.15f), Triple(32f, 25f, 2.5f), Triple(150f, 25f, 2.5f), Triple(215f, 18f, 2.5f), Triple(32f, 12f, 0.6f))
        val sheet = Bitmap.createBitmap(w * 4, h * 2, Bitmap.Config.ARGB_8888); val c = Canvas(sheet)
        for ((k, v) in views.withIndex()) {
            o.turn = v.first; o.tilt = v.second; o.zoom = v.third
            for (s in 1..60) { o.step(0.05f, BooleanArray(n) { it % 2 == 0 }); if (s % 5 == 0) e.flushAndWait() }
            o.render(System.nanoTime()); snap(reader, c, (k % 4) * w, (k / 4) * h, e); Log.i("UJI", "sudut $k")
        }
        File(dir, "kapal.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }; o.close()
    }

    /** Pembanding ukuran di kantor dan di video. */
    private suspend fun sizes() {
        val files = File(dir, "tokoh").listFiles()!!.sorted().map { it.path }; val sheet = Bitmap.createBitmap(540 * 2 + 360 * 2, 640, Bitmap.Config.ARGB_8888); val c = Canvas(sheet)
        for ((k, s) in listOf(1f, 1.4f, 1f, 1.4f).withIndex()) {
            val office = k < 2; val w = if (office) 540 else 360; val h = if (office) 500 else 640
            val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3)
            val f = id.studio3d.app.media.Fitting3D(this, office, 0xEC4647, listOf(id.studio3d.app.media.Peer("baru", files[0], 1f), id.studio3d.app.media.Peer("robot", "", 1f), id.studio3d.app.media.Peer("lain", files[1], 0.8f)))
            f.surface(reader.surface); f.resize(w, h); f.size = s; f.spin = if (k == 1) 40f else 0f
            f.frame(0.03f, System.nanoTime()); snap(reader, c, if (office) k * 540 else 1080 + (k - 2) * 360, 0, engineOf(f)); f.close(); Log.i("UJI", "ukuran $k")
        }
        File(dir, "ukuran.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Kantor yang belum punya layar tidak boleh menumpuk perintah gambar. */
    private fun hiddenOffice() {
        val sim = id.studio3d.app.core.Native.officeOpen(16, 1); val o = id.studio3d.app.media.Office3D(this, sim, 16, 0xEC4647)
        repeat(600) { o.step(0.033f, BooleanArray(16)); o.render(System.nanoTime()) }
        o.close(); o.step(0.033f, BooleanArray(16)); Log.i("UJI", "KANTOR 600 langkah tanpa layar aman")
    }

    /** Ukuran tulang tiap 100 langkah; tanpa [rest] sebagai pembanding (cara v3.1). */
    private suspend fun bones(rest: Boolean) {
        val n = 3; val sim = id.studio3d.app.core.Native.officeOpen(n, 1); val o = id.studio3d.app.media.Office3D(this, sim, n, 0xEC4647)
        fun <T> peek(name: String): T { @Suppress("UNCHECKED_CAST") return o.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(o) as T }
        val e = peek<com.google.android.filament.Engine>("engine"); val robots = peek<Array<com.google.android.filament.gltfio.FilamentInstance>>("robots"); val team = peek<com.google.android.filament.gltfio.FilamentAsset>("team"); val m = FloatArray(16)
        o.surface(android.view.Surface(android.graphics.SurfaceTexture(false))); o.resize(64, 64)
        if (!rest) for (b in peek<List<Any>>("bodies")) b.javaClass.getDeclaredField("moved").apply { isAccessible = true }.set(b, IntArray(0))
        for (k in 1..600) {
            o.step(0.033f, BooleanArray(n) { (k / 150 + it) % 3 == 0 }); e.flush(); if (k % 50 == 0) { e.flushAndWait(); delay(1) }
            if (k % 100 != 0) continue
            var worst = 0f; var where = ""
            robots.forEachIndexed { i, r -> for (x in r.entities) { e.transformManager.run { getTransform(getInstance(x), m) }; val name = team.getName(x); for (c in 0..2) { val l = kotlin.math.sqrt(m[c * 4] * m[c * 4] + m[c * 4 + 1] * m[c * 4 + 1] + m[c * 4 + 2] * m[c * 4 + 2]); if (name in BONES && l > worst) { worst = l; where = "$i $name" } } } }
            Log.i("UJI", "rest=$rest langkah $k skala terbesar $worst di $where")
        }
        o.close()
    }

    /** Film sungguhan di pemutar layar besar: tiga gambar berjarak dua detik. */
    private suspend fun movie() {
        val x = id.studio3d.app.media.Cinema(this); setContentView(android.widget.FrameLayout(this).apply { addView(x.view, 640, 360) }); delay(3_000)
        val local = File(dir, "film.mp4"); val reels = if (local.exists()) listOf(id.studio3d.app.media.Reel("lokal", local.path, "uji")) else id.studio3d.app.media.Cinema.FILMS
        val sheet = Bitmap.createBitmap(640 * 3, 360, Bitmap.Config.ARGB_8888); var n = 0
        for (i in 1..60) { x.play(reels, false); delay(1_000); if (i % 3 == 0) x.frame()?.let { Canvas(sheet).drawBitmap(it, n++ * 640f, 0f, null) }; Log.i("UJI", "detik $i ${x.now?.title} gambar $n"); if (n == 3) break }
        File(dir, "bioskop.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }; x.close()
    }

    /** Ruang kantor seperti di aplikasinya, dengan pekerjaan dan percakapan contoh. */
    private suspend fun floor() {
        val s = app.core.state.value; val yt = id.studio3d.app.core.Platform.YOUTUBE; val team = s.staff.filter { it.platform == yt }; val now = System.currentTimeMillis()
        val jobs = listOf("Meriset tren dan ide konten", "Meriset jam FYP", "Menulis naskah").mapIndexed { i, t -> team[i + 1].id to id.studio3d.app.core.Working(t, now - 40_000L * i) }.toMap()
        val drift = id.studio3d.app.core.Drift.entries
        fun thing(i: Int, prop: Prop, x: Float, z: Float, size: Float, how: id.studio3d.app.core.Drift, color: String = "", glow: Boolean = false) = File(cacheDir, "benda-$prop.glb").let { f -> f.writeBytes(id.studio3d.app.core.Native.mesh(prop.name, 0, 0)); id.studio3d.app.core.Thing("b$i", room = "uji", file = f.path, name = prop.name, motion = how, usable = i > 0, size = size, x = x, z = z, color = color, glow = glow) }
        val things = listOf(thing(0, Prop.KUCING, -1.3f, 0.9f, 0.45f, drift[1]), thing(1, Prop.ROKET, 1.3f, 0.9f, 1.2f, drift[2]), thing(2, Prop.MOBIL, 2.9f, 0.9f, 0.7f, drift[3], "#FFC83D"), thing(3, Prop.APEL, 0f, 1.5f, 0.5f, drift[0], "#3DFF8A", true))
        val state = s.copy(things = things, talks = listOf(id.studio3d.app.core.Talk(now, team[0].id, team[5].id, "Catatanmu soal Venus kemarin bagus, tapi kok mejamu sepi?", "Saya menunggu naskah barunya. Boleh saya bantu cek faktanya dulu?", true, listOf("Boleh, mulai dari angka suhunya.", "Oke, saya cocokkan dengan sumbernya."))))
        setContent { id.studio3d.app.ui.StudioTheme { val room = id.studio3d.app.ui.rememberRoom("uji", yt, team, if (intent.getStringExtra("kantor") == "0") emptyMap() else jobs, yt.accent, state); id.studio3d.app.ui.OfficeView(room, if (intent.getStringExtra("kantor") == "0") emptyMap() else jobs, state, "Catatan uji", 3, "Uji") } }
        delay(100_000)
    }

    /** Halaman sungguhan yang tampil di TV dan monitor kantor. */
    private suspend fun screens() {
        val b = id.studio3d.app.media.Browser(this); val d = resources.displayMetrics.density
        setContentView(android.widget.FrameLayout(this).apply { addView(b.view, (412 * d).toInt(), (1100 * d).toInt()) }); delay(3_000)
        val s = id.studio3d.app.media.Screens { 0 }; val state = app.core.state.value; val yt = id.studio3d.app.core.Platform.YOUTUBE
        fun save(name: String, x: Bitmap) = File(dir, "$name.png").outputStream().use { x.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for ((name, url) in s.news(yt, state).mapIndexed { i, x -> "info$i" to x.second } + state.staff.filter { it.platform == yt }.mapNotNull { e -> s.address(e, state)?.let { e.role.name to it } }.distinctBy { it.second }) {
            b.visit(listOf(url)); val page = b.page(url); Log.i("UJI", "$name ${if (page == null) "kosong" else "terisi"} $url"); page?.let { save(name, it.image) }
        }
        s.tv(id.studio3d.app.media.Show.INFO, yt, state.staff, emptyMap(), null, state, b::page, null).let { save("tv", it.page); save("tv-depan", it.cover) }; b.close()
    }

    /** Beberapa saat dari tiap adegan sebagai gambar kecil; jauh lebih cepat daripada merekam video di emulator. */
    private fun stills() {
        val w = 360; val h = 640; val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 3)
        val stage = id.studio3d.app.media.Stage3D(reader.surface, w, h, assets.open("robot.glb").use { it.readBytes() }, 0xEC4647)
        stage.setOverlay(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)); var n = 0L
        scenes().shots.forEachIndexed { i, s ->
            stage.begin(s, i, null)
            val sheet = Bitmap.createBitmap(w * 3, h, Bitmap.Config.ARGB_8888)
            for ((k, t) in listOf(0.5f, 1.7f, 3.4f).withIndex()) {
                n++; stage.frame(t, t / 4f, 0.3f, n * 40_000_000); Thread.sleep(60)
                reader.acquireLatestImage()?.use { img ->
                    val p = img.planes[0]; val b = Bitmap.createBitmap(p.rowStride / 4, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }
                    Canvas(sheet).drawBitmap(b, w * k * 1f, 0f, null)
                }
            }
            File(dir, "adegan-$i.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Log.i("UJI", "adegan $i ${s.subject} ${s.action} ${s.effect}")
        }
        stage.close(); reader.close()
    }

    /** Tiap model di folder gudang tampil di adegannya sendiri, lewat jalur pratinjau yang sama dengan produksi. */
    private fun shelf() {
        val files = File(dir, "gudang").listFiles()!!.filter { it.extension == "glb" }.sorted()
        val board = scenes().shots
        val shots = files.mapIndexed { i, f -> id.studio3d.app.media.FilmShot(board[i % board.size].copy(subject = Prop.KHUSUS, effect = Effect.KILAU, robot = Presenter.entries[i % 2], action = if (i == 0) Action.BERBARIS else Action.MUNCUL), 0f, 4f, emptyList(), f.path) }
        val made = id.studio3d.app.media.Filmer(this).stills(id.studio3d.app.media.Stills(shots, 0xEC4647, dir = dir.path)) { false }
        Log.i("UJI", "gambar $made untuk ${files.map { it.name }}")
    }

    /** Film buatan Claude di WebView proses render: tiga gambar, satu detik video, lalu halaman yang mencoba keluar dan yang macet. */
    private fun page() {
        val home = File(dir, "film"); val run = { cmd: String, arg: kotlinx.serialization.json.JsonElement -> id.studio3d.app.media.Renderer(this).run(cmd, arg, { false }) }
        fun attempt(d: File) = run("page", args("dir" to d.path, "width" to 360, "height" to 640, "times" to kotlinx.serialization.json.JsonArray(listOf(1f, 8f, 16f).map { kotlinx.serialization.json.JsonPrimitive(it) })))
        Log.i("UJI", "percobaan ${attempt(home)}")
        for ((name, code) in listOf(
            "keluar" to "let r = 'belum'; fetch('https://example.com/').then(() => r = 'TEMBUS', () => r = 'ditolak'); const im = new Image(); im.onload = () => r = 'TEMBUS GAMBAR'; im.src = 'https://example.com/a.png'; let f = 'belum'; const x = new XMLHttpRequest(); try { x.open('GET', 'film.js', false); x.send(); f = 'TEMBUS XHR'; } catch (e) { f = 'ditolak'; } for (let i = 0; i < 4; i++) scene(i, c => { c.fillStyle = '#f00'; c.fillRect(0, 0, W, H); if (i === 3) throw 'internet ' + r + ', xhr ' + f; });",
            "macet" to "for (let i = 0; i < 4; i++) scene(i, () => { while (true); });",
        )) {
            val d = File(dir, name).apply { mkdirs() }; for (f in listOf("index.html", "kit.js", "regu.js", "juru.js", "data.js")) File(home, f).copyTo(File(d, f), true); File(d, "film.js").writeText(code)
            Log.i("UJI", "$name: ${runCatching { attempt(d) }.fold({ it.toString() }, { "ditolak: ${it.message}" })}")
        }
        fun play(from: File, name: String, frames: Int, vararg more: Pair<String, Any?>) {
            val sound = File(dir, "hening-$name.wav").apply { writeBytes(ByteArray(44 + 48_000 * 2 * frames / 30)) }; val start = System.currentTimeMillis(); val out = File(dir, "$name.mp4")
            val made = id.studio3d.app.media.Renderer(this, more.any { it.first == "long" }).run("film", args("shots" to AppJson.encodeToJsonElement(listOf(id.studio3d.app.media.FilmShot(scenes().shots[0].copy(headline = ""), 0f, frames / 30f, emptyList()))), "talk" to AppJson.encodeToJsonElement(List(frames) { 0f }),
                "sound" to sound.path, "fps" to 30, "width" to 360, "height" to 640, "bitrate" to 1_500_000, "accent" to 0xEC4647, "page" to from.path, "out" to out.path, *more), { false })
            Log.i("UJI", "$name: $frames gambar dalam ${System.currentTimeMillis() - start} ms, ${out.length()} bita, $made")
        }
        val alone = File(dir, "urut").apply { mkdirs() }; for (f in home.listFiles()!!) f.copyTo(File(alone, f.name), true); File(alone, "film.js").run { writeText("document.title;" + readText()) }
        val stuck = File(dir, "tersendat").apply { mkdirs() }; for (f in listOf("index.html", "kit.js", "regu.js", "juru.js", "data.js")) File(home, f).copyTo(File(stuck, f), true)
        // Juru gambarnya macet di tengah jalan, halamannya tidak: videonya tetap harus jadi.
        File(stuck, "film.js").writeText("let n = 0; for (let i = 0; i < 9; i++) scene(i, (c, t) => { if (!self.document && ++n > 8) while (true); c.fillStyle = 'hsl(' + t * 90 + ',80%,50%)'; c.fillRect(0, 0, W, H); });")
        play(stuck, "tersendat", 24)
        val html = File(dir, "html")
        Log.i("UJI", "lama html ${runCatching { run("page", args("dir" to html.path, "width" to 720, "height" to 1280, "html" to true)) }}")
        play(alone, "berurutan", 24); play(home, "regu", 24); runCatching { play(html, "html", 24, "html" to true) }
        val a = Thread { play(home, "pendek", 24) }; val b = Thread { play(home, "panjang", 24, "long" to true) }; a.start(); b.start(); a.join(); b.join()
    }

    private suspend fun shoot(board: Storyboard, models: Map<String, String> = emptyMap(), photo: String? = null) =
        app.core.call("shoot", args("board" to AppJson.encodeToJsonElement(board), "models" to args(*models.toList().toTypedArray()), "photo" to photo, "out" to File(dir, "uji.mp4").path))

    private fun scenes(): Storyboard {
        // Tiap adegan memakai gerak dan partikel lain; "ke" memilih kelompok bendanya.
        val from = intent.getStringExtra("ke")?.toInt() ?: 0; val props = Prop.entries.filter { it != Prop.KHUSUS }
        fun at(n: Int) = props[(from * 32 + n) % props.size]
        return Storyboard(MusicMood.CERIA, Setting3D.entries.mapIndexed { i, s ->
            Shot("Adegan ${s.name.lowercase()} diuji", s.name.replace('_', ' '), s, Move.entries[i % Move.entries.size], Mood.entries[i % 4], CameraMove.entries[(i + from) % 7], listOf(at(i * 4 + 1), at(i * 4 + 2), at(i * 4 + 3)), subject = at(i * 4),
                action = Action.entries[(from * 8 + i) % Action.entries.size], effect = Effect.entries[1 + (from * 8 + i) % (Effect.entries.size - 1)], robot = Presenter.entries[i % 3])
        })
    }

    private fun photo() = Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888).also {
        Canvas(it).run { drawColor(Color.WHITE); drawText("PRODUK", 40f, 270f, Paint().apply { textSize = 80f; color = Color.rgb(220, 60, 20); isFakeBoldText = true }) }
    }

    /** Pemasangan, Claude Code, MCP, dan ekspor GLB sungguhan; hanya jawaban modelnya yang tiruan. */
    private suspend fun workshop(url: String) {
        val core = app.core
        val watch = CoroutineScope(Dispatchers.Default).launch { core.shop.collect { Log.i("UJI", "bengkel $it") } }
        if (!core.shop.value.blender) { core.call("setUp", args("need" to "INSTALL")); delay(1000); check(core.shop.value.blender) { "Pemasangan gagal: ${core.shop.value.error}" } }
        val board = scenes().run { copy(shots = shots.take(1).map { it.copy(hero = "planet jingga bercincin") }) }
        val made = core.call("tryWorkshop", args("env" to args("ANTHROPIC_BASE_URL" to url, "ANTHROPIC_API_KEY" to "sk-uji"), "board" to AppJson.encodeToJsonElement(board)))
        delay(1000); watch.cancel()
        Log.i("UJI", "MODEL $made, galat ${core.shop.value.error}")
        made.jsonObject.values.firstOrNull()?.let { File(it.jsonPrimitive.content).copyTo(File(dir, "model.glb"), overwrite = true) }
    }

    private companion object { val BONES = setOf("Head", "Torso", "UpperArm.L", "UpperArm.R", "LowerArm.L", "LowerArm.R") }
}
