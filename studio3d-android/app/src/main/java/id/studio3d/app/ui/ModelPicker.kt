package id.studio3d.app.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Figure
import id.studio3d.app.core.args
import id.studio3d.app.media.Peer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

private const val LIMIT = 50L * 1024 * 1024

/** Model yang ukurannya sedang ditimbang. [fresh] bila baru diunggah dan belum dipakai. */
private class Fit(val file: String, val title: String, val limbs: String, val size: Float, val fresh: Boolean)

/**
 * Karakter 3D sendiri: berkasnya disalin ke [folder] dan disiapkan inti, lalu ditimbang ukurannya di sebelah [peers], dan baru dipakai
 * lewat perintah [command] setelah pemilik setuju. [office] untuk karyawan, selain itu pemandu video.
 */
@Composable
fun ModelPicker(app: StudioApp, folder: String, key: String, current: String, figure: Figure?, command: String, target: JsonObject, office: Boolean, accent: Int, peers: (AppState) -> List<Peer>) {
    var fit by remember(key) { mutableStateOf<Fit?>(null) }
    val scope = rememberCoroutineScope()
    var message by remember(key) { mutableStateOf<String?>(null) }
    var busy by remember(key) { mutableStateOf(false) }
    var hint by remember(key) { mutableStateOf("") }
    suspend fun meet(file: String, title: String, limbs: String): String {
        if (limbs.isEmpty()) return "Karakter dipakai, tetapi bentuknya tidak seperti orang. Ia bergerak sebagai satu badan."
        message = "Sendi $limbs sudah bekerja. AI sedang mengenali siapa tokohnya…"
        return "Sendi $limbs sudah bekerja. " + try { app.core.call("recognize", args("file" to file, "hint" to title)).jsonPrimitive.content + "." }
            catch (x: CancellationException) { throw x } catch (x: Exception) { x.message.orEmpty() }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            busy = true; message = "Menyiapkan model. Berkas besar butuh sampai satu menit."
            message = try {
                val file = withContext(Dispatchers.IO) {
                    val to = File(app.filesDir, folder).apply { mkdirs() }.resolve("${key.ifEmpty { "semua" }}-${System.currentTimeMillis()}.unggahan")
                    try {
                        checkNotNull(app.contentResolver.openInputStream(u)) { "Berkas tidak bisa dibuka" }.use { i -> to.outputStream().use { o ->
                            val part = ByteArray(1 shl 16); var total = 0L
                            while (true) { val n = i.read(part); if (n < 0) break; total += n; check(total <= LIMIT) { "Berkas ini lebih dari 50 MB" }; o.write(part, 0, n) }
                        } }
                    } catch (x: Exception) { to.delete(); throw x }
                    to
                }
                val title = runCatching { app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
                val got = app.core.call("prepare", args("file" to file.path, "title" to title)).jsonObject
                fit = Fit(got.getValue("file").jsonPrimitive.content, title, got.getValue("limbs").jsonPrimitive.content, 1f, true)
                "Atur ukurannya dulu. Karakter baru dipakai setelah kamu menekan Pakai ukuran ini."
            } catch (x: CancellationException) { throw x } catch (x: Exception) { x.message } finally { busy = false }
        }
    }
    fit?.let { f ->
        val others = remember(f) { peers(app.core.state.value).filter { it.file != f.file } }
        SizeDialog(office, accent, Peer("Karakter ini", f.file, f.size), others, f.fresh, { fit = null; message = if (f.fresh) "Batal dipakai." else null; if (f.fresh) app.core.send("forget", args("file" to f.file)) }) { size ->
            fit = null
            scope.launch {
                busy = true
                message = try {
                    app.core.call(command, JsonObject(target + ("file" to JsonPrimitive(f.file)) + ("size" to JsonPrimitive(size))))
                    if (f.fresh) meet(f.file, "", f.limbs) else null
                } catch (x: CancellationException) { throw x } catch (x: Exception) { x.message } finally { busy = false }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ pick.launch(arrayOf("*/*")) }, enabled = !busy) { Text(if (current.isEmpty()) "Unggah karakter 3D" else "Ganti karakter 3D") }
        if (current.isNotEmpty() && figure != null) OutlinedButton({ message = null; fit = Fit(current, figure.title, figure.limbs, figure.size, false) }, enabled = !busy) { Text("Ubah ukuran") }
        if (current.isNotEmpty()) TextButton({ message = null; app.core.send(command, JsonObject(target + ("file" to JsonPrimitive("")))) }, enabled = !busy) { Text("Pakai bawaan") }
    }
    val who = figure?.persona?.takeIf { it.name.isNotEmpty() }
    Note(message ?: if (current.isEmpty() || figure == null) "Berkas .usdz atau .glb sampai 50 MB. Karakter bertubuh orang otomatis bisa berjalan, duduk, dan berbicara, lalu AI menyesuaikan geraknya dengan tokoh aslinya."
        else if (figure.limbs.isEmpty()) "Karakter ini bergerak sebagai satu badan karena bentuknya tidak seperti orang."
        else if (who == null) "Tokohnya belum dikenali. AI mencobanya lagi otomatis, atau tulis namanya di bawah."
        else "${who.name}: ${who.can}. ${who.note}")
    if (current.isNotEmpty() && figure?.limbs?.isNotEmpty() == true) {
        OutlinedTextField(hint, { hint = it.take(120) }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("Ini siapa? Misalnya: robot terbang, menembak plasma dari tangan") })
        TextButton({ scope.launch { busy = true; message = try { meet(current, hint, figure.limbs) } finally { busy = false } } }, enabled = !busy) { Text(if (hint.isBlank()) "Kenali lagi dengan AI" else "Sesuaikan geraknya") }
    }
}
