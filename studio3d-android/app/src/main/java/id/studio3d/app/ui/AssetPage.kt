package id.studio3d.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Asset
import id.studio3d.app.core.AssetStage
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.args
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val AssetColor = Color(0xFF0E7C86)

private const val LIMIT = 150L * 1024 * 1024
/** Sumber gratis. Yang [page]-nya benar dibuka di peramban, karena isinya dipilih pemilik satu per satu. */
private class Source(val name: String, val why: String, val url: String, val page: Boolean)
private val sources = listOf(
    Source("Khronos glTF Sample Assets", "Repo GitHub, sekitar seratus model contoh. Lisensi tiap model berbeda, lihat di repositorinya", "https://github.com/KhronosGroup/glTF-Sample-Assets", false),
    Source("Poly Haven", "Model dan material realistis, bebas dipakai (CC0). Buka satu aset lalu salin tautannya", "https://polyhaven.com/models", true),
    Source("ambientCG", "Material realistis, bebas dipakai (CC0). Buka satu material lalu salin tautannya", "https://ambientcg.com/list?type=material", true),
    Source("Kenney", "Paket model dan partikel, bebas dipakai (CC0). Unduh ZIP-nya di peramban, lalu Tambah berkas", "https://kenney.nl/assets", true),
)

/** Gudang aset milik tim 3D: tautan, repositori, dan berkas dari pemilik. */
@Composable
fun AssetPage(app: StudioApp, state: AppState) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }; var note by rememberSaveable { mutableStateOf("") }; var fresh by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }; var message by remember { mutableStateOf<String?>(null) }
    fun add(work: suspend () -> Unit) = scope.launch {
        busy = true; message = null
        message = try { work(); url = ""; note = ""; fresh++; "Sudah masuk gudang. Tim 3D memakainya mulai video berikutnya." } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message } finally { busy = false }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) add {
            val name = title(app, u) ?: "aset.glb"
            val file = withContext(Dispatchers.IO) { copy(app, u, "aset", LIMIT) }
            app.core.call("addAsset", args("file" to file.path, "name" to name, "note" to note))
        }
    }
    fun browse(link: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Text("Aset 3D", style = MaterialTheme.typography.headlineLarge)
                val done = state.assets.filter { it.stage == AssetStage.DONE }
                Note(if (done.isEmpty()) "Tim gudang sedang mendaftar pustaka model gratis. Kamu juga bisa menambah sendiri." else "${done.sumOf { it.models }} model, ${done.sumOf { it.materials }} material, ${done.sumOf { it.particles }} partikel siap dipakai tim", Modifier.padding(top = 6.dp))
            }
        }
        item {
            Section("Tambah aset") {
                Panel {
                    Body("Tempel tautan repo GitHub, halaman unduhan, atau berkas GLB, glTF, USDZ, ZIP, dan PNG.", color = Muted)
                    key(fresh) { Field("Tautan aset atau repo", url) { url = it.trim() }; Field("Catatan untuk tim 3D", note, "Boleh dikosongkan, misalnya: untuk video dapur") { note = it } }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ add { app.core.call("addAsset", args("url" to url, "note" to note)) } }, enabled = url.isNotEmpty() && !busy) { Text("Tambahkan tautan") }
                        OutlinedButton({ pick.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Tambah berkas") }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AssetColor, trackColor = Line)
                    message?.let { Body(it, color = if (it.startsWith("Sudah masuk")) Ink else Danger) }
                }
            }
        }
        item {
            Section("Tim gudang") {
                Panel {
                    for (e in state.staff.filter { it.role == Role.SCOUT }) Body("${e.name}, ${e.title}. ${e.skills.size} skill")
                    Toggle("Cari model sendiri di GitHub", "Pustaka model gratis didaftar dan diperbarui otomatis, dan repositori baru dicari tiap hari. Hanya yang lisensinya bebas dipakai", state.company.scouting) { v ->
                        app.core.company { it.copy(scouting = v) }
                    }
                    Note("Desainer model wajib bertanya ke tim ini dulu. Model baru hanya dibuat bila gudang dan GitHub tidak punya. Yang sudah pernah dipakai disimpan dan langsung dipakai lagi.")
                }
            }
        }
        item { Section("Isi gudang") { if (state.assets.isEmpty()) Panel { Body("Belum ada. Tim gudang mengisinya pada putaran kerja berikutnya.", color = Muted) } } }
        items(state.assets, key = { it.id }) { AssetCard(app, it) { link -> browse(link) } }
        item {
            Section("Sumber gratis") {
                Panel {
                    for (s in sources) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(s.name, style = MaterialTheme.typography.titleMedium); Note(s.why) }
                        if (s.page) TextButton({ browse(s.url) }) { Text("Buka") }
                        else TextButton({ add { app.core.call("addAsset", args("url" to s.url, "note" to "")) } }, enabled = !busy && state.assets.none { it.url == s.url }) { Text("Tambahkan") }
                    }
                }
            }
        }
        item {
            Section("Yang memakainya") {
                Panel {
                    for (p in state.platforms) { val team = listOfNotNull(state.employee(p, Role.DIRECTOR), state.employee(p, Role.MODELER) ?: state.employee(null, Role.MODELER)); if (team.isNotEmpty()) Body("${p.label}: ${team.joinToString { "${it.name} (${it.title})" }}") }
                    Note("Saat naskah menyebut sebuah benda, tim mencari di gudang ini dulu, lalu gudang gratis lain dan GitHub, dan terakhir baru membuat sendiri. Nama berkas berbahasa Inggris paling mudah ditemukan.")
                }
            }
        }
    }
}

@Composable
private fun AssetCard(app: StudioApp, a: Asset, open: (String) -> Unit) = Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
    Text(a.title.ifEmpty { a.url.removePrefix("https://") }, style = MaterialTheme.typography.titleMedium)
    when (a.stage) {
        AssetStage.READ -> Note("Sedang dibaca")
        AssetStage.FAILED -> Body(a.error, color = Danger)
        AssetStage.DONE -> {
            Note(listOfNotNull("${a.models} model".takeIf { a.models > 0 }, "${a.materials} material".takeIf { a.materials > 0 }, "${a.particles} partikel".takeIf { a.particles > 0 }, "dipakai ${a.used} kali".takeIf { a.used > 0 }).joinToString())
            if (a.some.isNotEmpty()) Body("Contoh: ${a.some.take(8).joinToString()}")
            Note(if (a.license.isNotEmpty()) "Lisensi ${a.license}" else "Lisensinya tidak tertulis. Pastikan boleh dipakai di video yang menghasilkan uang.")
        }
    }
    if (a.auto) Note("Ditambahkan tim gudang" + if (a.note.isEmpty()) "" else ". ${a.note}") else if (a.note.isNotEmpty()) Note("Catatanmu: ${a.note}")
    Row {
        if (a.url.isNotEmpty()) TextButton({ open(a.url) }) { Text("Buka sumber") }
        if (a.stage == AssetStage.DONE && a.models == 1) TextButton({ app.core.send("addThing", args("asset" to a.id, "folder" to File(app.filesDir, "kantor").path, "room" to "kantor", "title" to a.title)) }) { Text("Taruh di kantor") }
        if (a.stage == AssetStage.FAILED && a.url.isNotEmpty()) TextButton({ app.core.send("retryAsset", args("id" to a.id)) }) { Text("Coba lagi") }
        TextButton({ app.core.send("removeAsset", args("id" to a.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
    }
}

/** Nama berkas pilihan pemilik. */
internal fun title(app: StudioApp, u: Uri) = runCatching { app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
/** Menyalin berkas pilihan pemilik ke [folder] di dalam aplikasi, paling besar [limit] byte. */
internal fun copy(app: StudioApp, from: Uri, folder: String, limit: Long): File {
    val to = File(app.filesDir, folder).apply { mkdirs() }.resolve("${System.currentTimeMillis()}.unduh")
    try {
        checkNotNull(app.contentResolver.openInputStream(from)) { "Berkas tidak bisa dibuka" }.use { i -> to.outputStream().use { o ->
            val part = ByteArray(1 shl 16); var total = 0L
            while (true) { val n = i.read(part); if (n < 0) break; total += n; check(total <= limit) { "Berkas ini lebih dari ${limit shr 20} MB" }; o.write(part, 0, n) }
        } }
    } catch (x: Exception) { to.delete(); throw x }
    return to
}
