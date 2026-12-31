package id.studio3d.app.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Channel
import id.studio3d.app.core.Job
import id.studio3d.app.core.JobKind
import id.studio3d.app.core.Media
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

val Job.long get() = kind == JobKind.LONG
/** Animasi HTML milik pemilik: tidak ada narasi atau gambar yang bisa dibuat ulang. */
val Job.ready get() = kind != JobKind.CLIP && tale == null && script?.lines?.isEmpty() == true

/** Dua jalur produksi yang berjalan sendiri-sendiri: video pendek dan film panjang. */
@Composable
fun Tracks(jobs: List<Job>, long: Boolean, pick: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (l in listOf(false, true)) {
        val mine = jobs.filter { it.long == l }; val busy = mine.count { it.stage.going }; val stuck = mine.count { it.stuck }; val shape = RoundedCornerShape(14.dp); val on = l == long
        Column(
            Modifier.weight(1f).clip(shape).background(if (on) Color(0xFF1C4FB8) else Color(0xFF0B1F45)).glow(14.dp).selectable(on, role = Role.Tab) { pick(l) }.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text("${if (l) "Film panjang" else "Short"} (${mine.size})", color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(if (stuck > 0) "$stuck butuh perhatian" else if (busy > 0) "$busy sedang berjalan" else "Tidak ada yang berjalan", color = if (stuck > 0) Color(0xFFFFB4AB) else Color(0xFFC5D4F2), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

/** Produksi satu channel. Film panjang hanya ada di YouTube, jadi channel lain tidak memakai tab. */
@Composable
fun Production(app: StudioApp, ch: Channel, jobs: List<Job>, secrets: Map<String, String>, settings: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val both = ch.platform.media == Media.YOUTUBE; val on = ch.settings.enabled
    var picked by rememberSaveable(ch.platform) { mutableStateOf(false) }; val long = both && picked
    var said by remember(ch.platform, long) { mutableStateOf<String?>(null) }
    val mine = if (both) jobs.filter { it.long == long } else jobs
    fun order() { scope.launch { said = try { app.core.call(if (long) "orderLong" else "order", args("platform" to ch.platform)); CompanyWorker.runNow(context); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message } } }
    Section(if (jobs.isEmpty()) "Produksi" else "Produksi (${jobs.size})", action = { if (!long || ch.settings.long.enabled) TextButton(::order, enabled = on) { Text(if (!on) "Kantor mati" else if (long) "Buat film sekarang" else "Buat video sekarang") } }) {
        if (both) Tracks(jobs, long) { picked = it }
        said?.let { Body(it, Modifier.padding(horizontal = 16.dp), color = Danger) }
        if (long && !ch.settings.long.enabled) Panel { Body("Film panjang belum dinyalakan di channel ini.", color = Muted); OutlinedButton(settings) { Text("Atur film panjang") } }
        else if (mine.isEmpty()) Panel { Body(if (long) "Belum ada film panjang. Short tetap berjalan selagi filmnya dikerjakan." else "Belum ada video. Nyalakan channel ini dan tim langsung mengerjakan target 24 jam ke depan.", color = Muted) }
    }
    Roll(mine.sortedWith(compareByDescending<Job> { it.stuck }.thenByDescending { it.slotAt }), { it.id }, 460.dp) { JobCard(app, it, secrets) }
    HtmlVideo(app, ch, long)
}

/** Animasi HTML milik pemilik direkam menjadi video di ponsel, tanpa token AI. */
@Composable
private fun HtmlVideo(app: StudioApp, ch: Channel, long: Boolean) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var open by rememberSaveable(ch.platform) { mutableStateOf(false) }
    var title by rememberSaveable(ch.platform) { mutableStateOf("") }; var code by remember(ch.platform) { mutableStateOf("") }; var file by remember(ch.platform) { mutableStateOf<Uri?>(null) }
    var seconds by rememberSaveable(ch.platform, long) { mutableStateOf(0) }
    var said by remember(ch.platform) { mutableStateOf<String?>(null) }; var bad by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { file = u; said = null } }
    Section("Video dari animasi HTML", action = { TextButton({ open = !open }) { Text(if (open) "Tutup" else "Buka") } }) {
        if (open) Panel {
            Body("Punya animasi HTML sendiri, misalnya dari chat AI? Ponsel merekamnya menjadi video, memberi musik, lalu tim menayangkannya. Tidak memakai token AI.", color = Muted)
            OutlinedButton({ pick.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain", "application/octet-stream")) }) { Text(if (file != null) "Ganti berkas HTML" else "Pilih berkas HTML") }
            if (file != null) Note("Berkas sudah dipilih") else Field("Atau tempel kodenya", code, lines = 4) { code = it }
            Field("Judul video, boleh kosong", title) { title = it }
            Body("Lama video")
            Choices(if (long) listOf(0, 120, 300, 600, 1200) else listOf(0, 15, 30, 60, 90), seconds, { if (it == 0) "Ikut animasinya" else if (it < 120) "$it detik" else "${it / 60} menit" }) { seconds = it }
            Note("Yang jalan: CSS, SVG, Canvas, GSAP, dan Lottie. Animasi 3D (WebGL), video di dalam halaman, dan suaranya tidak ikut terekam. Pakai hanya animasi buatanmu atau yang boleh kamu pakai.")
            Button({
                busy = true
                scope.launch {
                    try {
                        val html = file?.let { withContext(Dispatchers.IO) { read(context, it) } } ?: code
                        app.core.call("importHtml", args("platform" to ch.platform, "html" to html, "title" to title, "seconds" to seconds, "long" to long)); CompanyWorker.runNow(context)
                        file = null; code = ""; title = ""; bad = false; said = "Masuk antrean render."
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { bad = true; said = e.message ?: "Berkasnya tidak bisa dibaca" } finally { busy = false }
                }
            }, enabled = !busy && ch.settings.enabled && (file != null || code.isNotBlank())) { Text(if (ch.settings.enabled) "Jadikan video" else "Kantor mati") }
            said?.let { Body(it, color = if (bad) Danger else Ink) }
        }
    }
}

private fun read(context: Context, u: Uri): String {
    val all = context.contentResolver.openInputStream(u)?.use { s -> s.readNBytesCompat(MOST + 1) } ?: throw IOException("Berkasnya tidak bisa dibuka")
    if (all.size > MOST) throw IOException("HTML-nya lebih dari 10 MB"); return all.decodeToString()
}
private fun java.io.InputStream.readNBytesCompat(most: Int): ByteArray { val out = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); while (out.size() < most) { val n = read(b, 0, minOf(b.size, most - out.size())); if (n < 0) break; out.write(b, 0, n) }; return out.toByteArray() }
private const val MOST = 10 shl 20
