package id.studio3d.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Job
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.MusicMood
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import id.studio3d.app.core.Storyboard
import id.studio3d.app.render.Extras
import id.studio3d.app.render.RenderSpec
import id.studio3d.app.render.Samples
import id.studio3d.app.render.timeWords
import id.studio3d.app.workshop.Need
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** Hanya di build debug, dijalankan lewat adb: render semua adegan, potong klip, atau coba bengkel terhadap server tiruan. */
class RenderTestActivity : Activity() {
    private val app get() = application as StudioApp
    private val dir get() = getExternalFilesDir(null)!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val spec = RenderSpec(intent.getIntExtra("w", 360), intent.getIntExtra("h", 640), intent.getIntExtra("fps", 2), 1_500_000)
        CoroutineScope(Dispatchers.Default).launch {
            val start = System.currentTimeMillis()
            try {
                when (intent.getStringExtra("uji")) {
                    "bengkel" -> workshop(intent.getStringExtra("url")!!)
                    "klip" -> app.clipper.cut(File(dir, "sumber.mp4").toURI().toString(), 2.0, 8.0, timeWords("Ini teks uji untuk potongan klip vertikal", 6f), intent.getBooleanExtra("crop", true), spec, 0x6A4BD8, File(dir, "klip.mp4")) { }
                    "contoh" -> app.video.render(Samples.demo, 0xEC4647, ChannelSettings(), spec, File(dir, "uji.mp4")) { Log.i("UJI", "progres $it") }
                    "khusus" -> app.video.render(
                        Samples.demo.copy(shots = Samples.demo.shots.take(2)), 0xEC4647, ChannelSettings(), spec, File(dir, "khusus.mp4"),
                        if (intent.getBooleanExtra("foto", false)) Extras(photo = photo()) else Extras(mapOf(0 to File(dir, "model.glb"), 1 to File(dir, "model.glb"))),
                    ) { }
                    else -> app.video.render(scenes(), 0xEC4647, ChannelSettings(), spec, File(dir, "uji.mp4")) { Log.i("UJI", "progres $it") }
                }
                Log.i("UJI", "SELESAI dalam ${System.currentTimeMillis() - start} ms")
            } catch (e: Throwable) {
                Log.e("UJI", "GAGAL", e)
            }
        }
    }

    private fun scenes(): Storyboard {
        val props = Prop.entries.chunked(3)
        return Storyboard(MusicMood.CERIA, Setting3D.entries.mapIndexed { i, s ->
            Shot("Adegan ${s.name.lowercase()} diuji", s.name.replace('_', ' '), s, Move.entries[i], Mood.entries[i % 4], CameraMove.entries[i % 7], props[i % props.size])
        })
    }

    private fun photo() = Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888).also {
        Canvas(it).run { drawColor(Color.WHITE); drawText("PRODUK", 40f, 270f, Paint().apply { textSize = 80f; color = Color.rgb(220, 60, 20); isFakeBoldText = true }) }
    }

    /** Pemasangan, Claude Code, MCP SolidCraft, dan ekspor GLB sungguhan; hanya jawaban modelnya yang tiruan. */
    private suspend fun workshop(url: String) {
        val shop = app.workshop
        shop.extraEnv = mapOf("ANTHROPIC_BASE_URL" to url, "ANTHROPIC_API_KEY" to "sk-uji")
        val watch = CoroutineScope(Dispatchers.Default).launch { shop.state.collect { Log.i("UJI", "bengkel $it") } }
        if (!shop.state.value.installed) shop.setUp(Need.INSTALL)
        check(shop.state.value.installed) { "Tidak terpasang: ${shop.state.value.error}" }
        val board = Samples.demo.copy(shots = Samples.demo.shots.mapIndexed { i, s -> if (i == 0) s.copy(hero = "planet jingga bercincin") else s })
        val made = shop.build(Job("uji", Platform.YOUTUBE, 0, 0, storyboard = board))
        watch.cancel()
        Log.i("UJI", "MODEL $made, galat ${shop.state.value.error}")
        made.values.firstOrNull()?.let { File(it).copyTo(File(dir, "model.glb"), overwrite = true) }
    }
}
