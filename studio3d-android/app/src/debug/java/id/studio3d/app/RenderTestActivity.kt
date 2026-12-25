package id.studio3d.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.CameraMove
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** Hanya di build debug, dijalankan lewat adb: render semua adegan, potong klip, atau coba bengkel terhadap server tiruan. */
class RenderTestActivity : Activity() {
    private val app get() = application as StudioApp
    private val dir get() = getExternalFilesDir(null)!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoroutineScope(Dispatchers.Default).launch {
            val start = System.currentTimeMillis()
            try {
                when (intent.getStringExtra("uji")) {
                    "antrean" -> runOnUiThread { bare() }
                    "kantor" -> runOnUiThread { hiddenOffice() }
                    "layar" -> kotlinx.coroutines.withContext(Dispatchers.Main) { screens() }
                    "bengkel" -> workshop(intent.getStringExtra("url")!!)
                    "klip" -> Clipper(app).cut(
                        Cut(File(dir, "sumber.mp4").toURI().toString(), 2.0, 8.0, "Ini teks uji untuk potongan klip".split(" ").mapIndexed { i, w -> WordTime(w, i * 1f, i + 1f) }, true, 360, 640, 1_500_000, 0x6A4BD8, File(dir, "klip.mp4").path),
                    ) { false }
                    "model" -> shoot(scenes().run { copy(shots = shots.take(2)) }, mapOf("0" to File(dir, "model.glb").path, "1" to File(dir, "model.glb").path))
                    "foto" -> shoot(scenes().run { copy(shots = shots.take(2)) }, photo = File(cacheDir, "foto.png").also { f -> f.outputStream().use { photo().compress(Bitmap.CompressFormat.PNG, 100, it) } }.path)
                    "contoh" -> app.core.call("sample", args("out" to File(dir, "uji.mp4").path))
                    else -> shoot(scenes())
                }
                Log.i("UJI", "SELESAI dalam ${System.currentTimeMillis() - start} ms")
            } catch (e: Throwable) {
                Log.e("UJI", "GAGAL", e)
            }
        }
    }

    private fun bare() {
        com.google.android.filament.gltfio.Gltfio.init()
        val e = com.google.android.filament.Engine.create(); val b = assets.open("robot.glb").use { it.readBytes() }
        val l = com.google.android.filament.gltfio.AssetLoader(e, com.google.android.filament.gltfio.UbershaderProvider(e), com.google.android.filament.EntityManager.get())
        val r = arrayOfNulls<com.google.android.filament.gltfio.FilamentInstance>(16)
        val a = l.createInstancedAsset(java.nio.ByteBuffer.allocateDirect(b.size).put(b).apply { flip() }, r)!!; com.google.android.filament.gltfio.ResourceLoader(e, true).loadResources(a); e.flushAndWait()
        for (n in 1..200) { r.forEach { it!!.animator.updateBoneMatrices() }; Log.i("UJI", "putaran $n") }
    }

    /** Kantor yang belum punya layar tidak boleh menumpuk perintah gambar. */
    private fun hiddenOffice() {
        val sim = id.studio3d.app.core.Native.officeOpen(16, 1); val o = id.studio3d.app.media.Office3D(this, sim, 16, 0xEC4647, false)
        repeat(600) { o.step(0.033f, BooleanArray(16)); o.render(System.nanoTime()) }
        o.close(); o.step(0.033f, BooleanArray(16)); Log.i("UJI", "KANTOR 600 langkah tanpa layar aman")
    }

    /** Halaman sungguhan yang tampil di TV dan monitor kantor. */
    private suspend fun screens() {
        val b = id.studio3d.app.media.Browser(this); val d = resources.displayMetrics.density
        setContentView(android.widget.FrameLayout(this).apply { addView(b.view, (412 * d).toInt(), (1100 * d).toInt()) }); delay(3_000)
        val s = id.studio3d.app.media.Screens { 0 }; val state = app.core.state.value; val yt = id.studio3d.app.core.Platform.YOUTUBE
        fun save(name: String, x: Bitmap) = File(dir, "$name.png").outputStream().use { x.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for ((name, url) in listOf("youtube" to s.tvAddress(yt, state)) + state.staff.filter { it.platform == yt }.mapNotNull { e -> s.address(e, state)?.let { e.role.name to it } }.distinctBy { it.second }) {
            b.visit(listOf(url)); val page = b.page(url); Log.i("UJI", "$name ${if (page == null) "kosong" else "terisi"} $url"); page?.let { save(name, it.image) }
        }
        save("tv", s.tv(yt, state, b::page, 0f)); b.close()
    }

    private suspend fun shoot(board: Storyboard, models: Map<String, String> = emptyMap(), photo: String? = null) =
        app.core.call("shoot", args("board" to AppJson.encodeToJsonElement(board), "models" to args(*models.toList().toTypedArray()), "photo" to photo, "out" to File(dir, "uji.mp4").path))

    private fun scenes(): Storyboard {
        val props = Prop.entries.chunked(3)
        return Storyboard(MusicMood.CERIA, Setting3D.entries.mapIndexed { i, s ->
            Shot("Adegan ${s.name.lowercase()} diuji", s.name.replace('_', ' '), s, Move.entries[i], Mood.entries[i % 4], CameraMove.entries[i % 7], props[i % props.size])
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
}
