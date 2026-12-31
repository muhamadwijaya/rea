package id.studio3d.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Thing
import id.studio3d.app.core.args
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

private const val LIMIT = 50L * 1024 * 1024
/** Sama dengan MOST di core/src/company/things.rs. */
private const val MOST = 8

/** Benda pemilik di satu ruangan: menambah, memindah, meminta AI mengubahnya, dan menghapus. */
@Composable
fun Things(room: String, state: AppState, broken: List<String>) {
    val app = LocalContext.current.applicationContext as? StudioApp ?: return
    val all = state.things.filter { it.room == room }
    var open by rememberSaveable(room) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = !open }.padding(horizontal = 6.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.OpenWith, null, Modifier.size(22.dp), tint = Sun)
        Text("Atur Benda di Ruangan Ini", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
        Note(if (all.isEmpty()) "" else "${all.size}", Modifier.weight(1f).padding(start = 8.dp), color = Sun)
        if (!LocalNarrow.current) Orbit()
    }
    if (!open) return
    val scope = rememberCoroutineScope()
    var hint by rememberSaveable(room) { mutableStateOf("") }; var fresh by rememberSaveable(room) { mutableIntStateOf(0) }
    var busy by remember(room) { mutableStateOf(false) }; var message by remember(room) { mutableStateOf<String?>(null) }
    fun ask(work: suspend () -> String?) = scope.launch { busy = true; message = null; message = try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message } finally { busy = false } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) ask {
            val name = title(app, u) ?: "benda.glb"; val file = withContext(Dispatchers.IO) { copy(app, u, "kantor", LIMIT) }
            app.core.call("addThing", args("room" to room, "file" to file.path, "title" to name, "hint" to hint)).jsonPrimitive.content.also { hint = ""; fresh++ }
        }
    }
    Frame(460.dp) {
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Benda di kantor", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); TextButton({ open = false }) { Text("Tutup") } }
            Body("Masukkan model 3D (GLB, USDZ) atau gambar material (PNG, JPG). AI mengenali bendanya dan menentukan apakah tim bisa memakainya.", color = Muted)
            key(fresh) { Field("Ini benda apa?", hint, "Boleh dikosongkan, AI menebaknya sendiri") { hint = it.take(160) } }
            Button({ pick.launch(arrayOf("*/*")) }, enabled = !busy && all.size < MOST) { Text("Pilih berkas") }
            if (all.size >= MOST) Note("Paling banyak $MOST benda per ruangan.")
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon, trackColor = Line)
            message?.let { Body(it) }
            if (broken.isNotEmpty()) Body("Tidak bisa digambar di ponsel ini: ${broken.joinToString()}", color = Danger)
        }
        for (t in all) key(t.id) { ThingCard(app, state, t, busy, ::ask) }
    }
}

/** Tanda bahwa ruangannya bisa diputar penuh. */
@Composable
private fun Orbit() = Box(Modifier.size(46.dp, 26.dp), Alignment.TopCenter) {
    Canvas(Modifier.fillMaxSize()) {
        drawArc(Sun, 150f, -120f, false, Offset(2f, size.height * 0.2f), Size(size.width - 4f, size.height * 0.72f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)); drawArc(Sun, 175f, 20f, false, Offset(2f, size.height * 0.2f), Size(size.width - 4f, size.height * 0.72f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        drawArc(Sun, 5f, -20f, false, Offset(2f, size.height * 0.2f), Size(size.width - 4f, size.height * 0.72f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        val x = size.width * 0.56f; val y = size.height * 0.92f; drawPath(Path().apply { moveTo(x + 7f, y); lineTo(x - 5f, y - 8f); lineTo(x - 5f, y + 8f); close() }, Sun)
    }
    Text("360\u00b0", color = Sun, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun ThingCard(app: StudioApp, state: AppState, t: Thing, busy: Boolean, ask: (suspend () -> String?) -> Unit) = Panel {
    var part by rememberSaveable { mutableStateOf("") }; var want by rememberSaveable { mutableStateOf("") }
    Text(t.name, style = MaterialTheme.typography.titleMedium)
    Note(if (!t.known) "Belum dikenali AI" else "${t.kind.label.replaceFirstChar { it.uppercase() }}, ${t.motion.label}. " + if (t.usable) "Dipakai tim: ${t.how}" else "Hiasan. ${t.how}")
    if (t.note.isNotEmpty()) Body(t.note)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((k, label) in listOf("pindah" to "Pindahkan", "ubah" to "Ubah dengan AI", "hapus" to "Hapus")) FilterChip(part == k, { part = if (part == k) "" else k }, { Text(label) })
    }
    fun place(n: Thing, room: String = "") = app.core.send("placeThing", args("id" to t.id, "room" to room, "x" to n.x, "z" to n.z, "turn" to n.turn, "size" to n.size)) { s -> s.copy(things = s.things.map { if (it.id == t.id) n.copy(room = room.ifEmpty { it.room }) else it }) }
    when (part) {
        "pindah" -> {
            Slide("Kiri ke kanan", t.x, -5.7f..5.7f) { place(t.copy(x = it)) }
            Slide("Belakang ke depan", t.z, -2.9f..1.7f) { place(t.copy(z = it)) }
            Slide("Arah hadap", t.turn, 0f..359f) { place(t.copy(turn = it)) }
            Slide("Tinggi ${(t.size * 100).roundToInt()} cm", t.size, 0.1f..3f) { place(t.copy(size = it)) }
            Note("Pindah ke ruangan lain")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, label) in listOf("kantor" to "Kantor") + state.platforms.map { it.name to state.called(it) } + ("clipper" to "Clipper")) if (k != t.room) OutlinedButton({ place(t, k) }) { Text(label) }
            }
        }
        "ubah" -> {
            Field("Mau diubah jadi apa?", want, "Misalnya: warnai emas, buat menyala, taruh dekat kaca depan, dan jangan jalan-jalan", lines = 2) { want = it.take(400) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ ask { app.core.call("editThing", args("id" to t.id, "want" to want)).jsonPrimitive.content } }, enabled = !busy && want.isNotBlank()) { Text("Minta AI mengubah") }
                OutlinedButton({ ask { app.core.call("knowThing", args("id" to t.id, "hint" to want)).jsonPrimitive.content } }, enabled = !busy) { Text("Kenali lagi") }
                OutlinedButton({ ask { app.core.call("shareThing", args("id" to t.id)); "${t.name} masuk gudang Aset 3D, jadi tim bisa memakainya di video." } }, enabled = !busy) { Text("Pakai juga di video") }
            }
        }
        "hapus" -> {
            Body("Hapus ${t.name} dari kantor? Berkas salinannya ikut dihapus.")
            Button({ app.core.send("removeThing", args("id" to t.id)) { s -> s.copy(things = s.things.filter { it.id != t.id }) } }, colors = ButtonDefaults.buttonColors(containerColor = Danger)) { Text("Ya, hapus") }
        }
    }
}

/** Penggeser yang mengirim nilainya setelah dilepas. */
@Composable
private fun Slide(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Float) -> Unit) {
    var v by remember(value) { mutableStateOf(value) }
    Note(label); Slider(v, { v = it }, Modifier.semantics { contentDescription = label }, valueRange = range, onValueChangeFinished = { onDone(v) })
}
