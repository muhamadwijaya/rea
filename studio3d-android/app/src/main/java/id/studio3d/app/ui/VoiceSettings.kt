package id.studio3d.app.ui

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Age
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Sex
import id.studio3d.app.core.VoiceEngine
import id.studio3d.app.core.VoiceSpare
import id.studio3d.app.core.args
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive

/** Memutar satu contoh suara; yang baru menghentikan yang lama. */
internal class Listener {
    private var player: MediaPlayer? = null
    fun play(file: String, done: () -> Unit) {
        stop()
        player = MediaPlayer().apply { setDataSource(file); setOnCompletionListener { done() }; prepare(); start() }
    }
    fun stop() { player?.release(); player = null }
}

/** Contoh satu suara Gemini Live: keterangannya, dan cara memutarnya. Perannya dikirim sebagai "hero" atau "teller", supaya umur dan temponya ikut terdengar. */
@Composable
internal fun rememberHear(app: StudioApp, p: Platform): Pair<String?, (String, Pair<String, Any?>) -> Unit> {
    val scope = rememberCoroutineScope(); val listener = remember { Listener() }; var status by remember { mutableStateOf<String?>(null) }; var work by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { listener.stop() } }
    return status to { voice, role ->
        listener.stop(); work?.cancel(); status = "Menyiapkan contoh $voice"
        work = scope.launch { status = try { listener.play(app.core.call("tryVoice", args("platform" to p, "voice" to voice, "engine" to VoiceEngine.LIVE, role)).jsonPrimitive.content) { status = null }; "Memutar: $voice" } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message } }
    }
}

/** Tombol pemilih suara. [sex] selain Otomatis hanya memperlihatkan suara yang cocok; anak laki-laki juga boleh memakai suara tinggi, karena suaranya belum berubah; [auto]: sebutan untuk pilihan kosong, null bila suaranya wajib. */
@Composable
internal fun VoicePick(now: String, sex: Sex = Sex.OTOMATIS, age: Age = Age.OTOMATIS, auto: String? = null, pick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }) { Text(now.ifEmpty { auto.orEmpty() }) }
    DropdownMenu(open, { open = false }) {
        if (auto != null) DropdownMenuItem({ Text(auto) }, { open = false; pick("") })
        for ((group, all) in VOICES) if (suits(all.keys.first(), sex, age)) for ((voice, kind) in all) DropdownMenuItem({ Text("$voice, $kind ($group)") }, { open = false; pick(voice) })
    }
}
/** Sama dengan suits di core/src/voices.rs. */
internal fun suits(voice: String, sex: Sex, age: Age) = sexOf(voice).let { it != Sex.OTOMATIS && (sex == Sex.OTOMATIS || it == sex || age == Age.ANAK && it == Sex.WANITA) }
internal fun sexOf(voice: String) = when { voice in VOICES[0].second -> Sex.PRIA; voice in VOICES[1].second -> Sex.WANITA; else -> Sex.OTOMATIS }

/** Mencoba suara narator dulu, baru memakainya. Menyentuh satu nama hanya memutar contohnya. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettings(app: StudioApp, p: Platform, s: ChannelSettings, edit: ((ChannelSettings) -> ChannelSettings) -> Any) = Section("Suara narator") {
    val scope = rememberCoroutineScope()
    val listener = remember { Listener() }
    DisposableEffect(p) { onDispose { listener.stop() } }
    var pick by remember(p) { mutableStateOf(s.voice) }
    var engine by remember(p) { mutableStateOf(s.voiceEngine) }
    var all by remember(p) { mutableStateOf(false) }
    var status by remember(p) { mutableStateOf<String?>(null) }
    var work by remember(p) { mutableStateOf<Job?>(null) }
    val loading = work?.isActive == true && status == null
    fun named(voice: String, by: VoiceEngine) = if (by == VoiceEngine.PONSEL) by.label else "$voice, ${by.label}"
    fun hear(voice: String, by: VoiceEngine) {
        pick = voice; engine = by; status = null
        listener.stop(); work?.cancel()
        work = scope.launch {
            status = try {
                val file = app.core.call("tryVoice", args("platform" to p, "voice" to voice, "engine" to by)).jsonPrimitive.content
                listener.play(file) { status = "Sudah diputar: ${named(voice, by)}" }
                "Memutar: ${named(voice, by)}"
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Contoh suara gagal dibuat" }
        }
    }
    Panel {
        Text("Dipakai sekarang: ${named(s.voice, s.voiceEngine)}", style = MaterialTheme.typography.titleMedium)
        Body("Sentuh nama atau mesin untuk mendengar contohnya dengan gaya bicara channel ini.", color = Muted)
        for ((group, voices) in VOICES) {
            Note(group)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((name, kind) in voices.entries.filterIndexed { i, v -> all || i < FEW || v.key == s.voice || v.key == pick }) {
                    FilterChip(pick == name, { hear(name, if (engine == VoiceEngine.PONSEL) VoiceEngine.STUDIO else engine) }, { Text("$name, $kind") })
                }
            }
        }
        if (!all) TextButton({ all = true }) { Text("Lihat semua suara") }
        Note("Mesin suara")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (e in VoiceEngine.entries) FilterChip(engine == e, { hear(pick, e) }, { Text(e.label) })
        }
        Note(when (engine) {
            VoiceEngine.STUDIO -> "Dibuat khusus untuk membaca naskah, tetapi jatah gratis hariannya terbatas."
            VoiceEngine.LIVE -> "Mesin percakapan suara Gemini. Jatahnya terpisah dari TTS. Tiap baris dicocokkan dengan naskahnya."
            VoiceEngine.RINGAN -> "Versi TTS yang lebih sederhana, dengan jatah sendiri."
            VoiceEngine.PONSEL -> "Suara bawaan Android. Tidak memakai internet atau jatah, tetapi terdengar seperti robot."
        })
        if (loading) { Note("Menyiapkan contoh ${named(pick, engine)}"); LinearProgressIndicator() }
        status?.let { Body(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pick != s.voice || engine != s.voiceEngine) Button({ edit { it.copy(voice = pick, voiceEngine = engine) } }) { Text("Pakai suara ini") }
            OutlinedButton({ hear(pick, engine) }, enabled = !loading) { Text("Putar lagi") }
        }
        Note("Contoh yang sudah pernah dibuat disimpan, jadi mendengarnya lagi tidak memakan jatah.")
    }
    Panel {
        Text("Bila mesin itu tidak bisa dipakai", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (x in VoiceSpare.entries) FilterChip(s.voiceSpare == x, { edit { it.copy(voiceSpare = x) } }, { Text(x.label) })
        }
        Note(when (s.voiceSpare) {
            VoiceSpare.AI -> "Tetap memakai suara ${s.voice} dari mesin Gemini lain. Bila semuanya habis, video menunggu."
            VoiceSpare.TUNGGU -> "Mesinnya selalu sama. Video menunggu sampai jatahnya pulih, jadi bisa terlambat dari jadwal."
            VoiceSpare.PONSEL -> "Video tidak pernah menunggu, tetapi sebagian bisa bersuara robot."
        })
    }
}

private const val FEW = 5

/** Suara bawaan Gemini dan sifatnya, jenis kelaminnya sama dengan core/src/voices.rs; lima pertama tiap kelompok paling cocok untuk video pendek. */
internal val VOICES = listOf(
    "Pria" to linkedMapOf(
        "Puck" to "ceria", "Sadaltager" to "berwibawa", "Fenrir" to "semangat", "Charon" to "informatif", "Achird" to "ramah", "Sadachbia" to "lincah", "Zubenelgenubi" to "santai", "Umbriel" to "tenang",
        "Algieba" to "halus", "Iapetus" to "jelas", "Rasalgethi" to "penjelas", "Orus" to "mantap", "Alnilam" to "tegas", "Schedar" to "datar", "Enceladus" to "berbisik", "Algenib" to "serak",
    ),
    "Wanita" to linkedMapOf(
        "Leda" to "muda", "Zephyr" to "cerah", "Kore" to "tegas", "Aoede" to "ringan", "Sulafat" to "hangat", "Laomedeia" to "riang", "Autonoe" to "terang", "Callirrhoe" to "luwes",
        "Despina" to "mulus", "Erinome" to "jernih", "Gacrux" to "matang", "Pulcherrima" to "lugas", "Vindemiatrix" to "lembut", "Achernar" to "lirih",
    ),
)
