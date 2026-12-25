package id.studio3d.app

import android.app.Activity
import android.os.Bundle
import android.util.Log
import id.studio3d.app.agents.Brief
import id.studio3d.app.agents.ClaudeBrain
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.KeystoreSecrets
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import id.studio3d.app.core.Store
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.MusicMood
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import id.studio3d.app.core.Storyboard
import id.studio3d.app.render.RenderSpec
import id.studio3d.app.render.Samples
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Hanya di build debug: merender semua latar, gerak, kamera, dan properti dengan ukuran kecil untuk diperiksa dari adb. */
class RenderTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as StudioApp
        val spec = RenderSpec(intent.getIntExtra("w", 360), intent.getIntExtra("h", 640), intent.getIntExtra("fps", 2), 1_500_000)
        val props = Prop.entries.chunked(3)
        val board = Storyboard(MusicMood.CERIA, Setting3D.entries.mapIndexed { i, s ->
            Shot("Adegan ${s.name.lowercase()} diuji", s.name.replace('_', ' '), s, Move.entries[i], Mood.entries[i % 4], CameraMove.entries[i % 7], props[i % props.size])
        })
        CoroutineScope(Dispatchers.Default).launch {
            intent.getStringExtra("claude")?.let { checkClaude(app, it); return@launch }
            val start = System.currentTimeMillis()
            try {
                val out = File(getExternalFilesDir(null), "uji.mp4")
                app.video.render(if (intent.getBooleanExtra("demo", false)) Samples.demo else board, 0xEC4647, 1.1f, spec, out) { Log.i("UJI", "progres $it") }
                Log.i("UJI", "SELESAI ${out.length()} byte dalam ${System.currentTimeMillis() - start} ms")
            } catch (e: Throwable) {
                Log.e("UJI", "GAGAL", e)
            }
        }
    }

    /** Memastikan SDK Claude dan Android Keystore berfungsi di runtime Android, terhadap server tiruan. */
    private suspend fun checkClaude(app: StudioApp, url: String) {
        try {
            val secrets = KeystoreSecrets(app)
            val before = secrets.values.value
            secrets.put("uji" to "nilai")
            check(KeystoreSecrets(app)["uji"] == "nilai") { "Keystore tidak menyimpan" }
            secrets.put("uji" to null)
            check(KeystoreSecrets(app).values.value == before)
            val store = Store(File(cacheDir, "uji.json"))
            val memory = object : Secrets {
                override val values = MutableStateFlow(mapOf(SecretKeys.CLAUDE to "sk-uji"))
                override fun put(vararg pairs: Pair<String, String?>) = Unit
            }
            val out = ClaudeBrain(memory, store, url).decide("sistem", "halo", Brief.serializer())
            Log.i("UJI", "CLAUDE SELESAI $out biaya ${store.state.value.spend.usd}")
        } catch (e: Throwable) {
            Log.e("UJI", "GAGAL", e)
        }
    }
}
