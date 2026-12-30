package id.studio3d.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Genre
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Style
import id.studio3d.app.core.Viewer
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive

/** Pemindah channel YouTube. Tiap channel punya tim, akun, dan kantornya sendiri. */
@Composable
fun ChannelSwitch(app: StudioApp, state: AppState, p: Platform, onOpen: (Platform) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
      Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in state.channels.filter { it.platform.media == Media.YOUTUBE })
            FilterChip(c.platform == p && !adding, { adding = false; onOpen(c.platform) }, { Text(state.called(c.platform) + if (c.settings.enabled) "" else " (mati)") })
      }
      androidx.compose.material3.IconButton({ adding = !adding }) { Icon(Icons.Filled.Add, "Tambah channel") }
    }
    if (adding) NewChannel(app) { adding = false; onOpen(it) }
}

@Composable
private fun NewChannel(app: StudioApp, done: (Platform) -> Unit) {
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf("") }
    var niche by rememberSaveable { mutableStateOf("") }
    var viewers by remember { mutableStateOf(emptyList<Viewer>()) }
    var genre by rememberSaveable { mutableStateOf(Genre.OTOMATIS) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Panel(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Field("Nama channel", title) { title = it }
        Field("Isi channel", niche, "Boleh kosong. Setelah akunnya terhubung, tim membaca isi channel itu sendiri.") { niche = it }
        Body("Penonton, boleh lebih dari satu"); Viewers(viewers) { viewers = it }
        Body("Tipe konten"); Choices(Genre.entries, genre, { it.label }) { genre = it }
        Button({
            busy = true
            scope.launch {
                try { done(Platform.parse(app.core.call("addChannel", args("title" to title.trim(), "niche" to niche.trim(), "viewers" to viewers.map { it.name }, "genre" to genre)).jsonPrimitive.content)!!) }
                catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message } finally { busy = false }
            }
        }, enabled = title.isNotBlank() && !busy) { Text("Tambah channel") }
        error?.let { Body(it, color = Danger) }
        Note("Channel ini mendapat tim lengkap sendiri. Kantornya mati sampai kamu menghubungkan akunnya di tab Atur lalu menyalakannya.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(all: List<T>, now: T, label: (T) -> String, pick: (T) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in all) FilterChip(x == now, { pick(x) }, { Text(label(x)) }) }

/** Beberapa penonton sekaligus. Otomatis berarti tidak ada yang dipilih. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Viewers(now: List<Viewer>, change: (List<Viewer>) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (x in Viewer.entries) FilterChip(if (x == Viewer.OTOMATIS) now.isEmpty() else x in now, { change(if (x == Viewer.OTOMATIS) emptyList() else if (x in now) now - x else now + x) }, { Text(x.label) })
}

/** Jenis channel: menentukan topik, bahasa, tampilan, dan apakah tautan belanja boleh masuk. */
@Composable
fun ChannelKind(app: StudioApp, ch: Channel, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    val s = ch.settings; val n = ch.nature
    Section("Jenis channel", action = { TextButton({ app.core.send("learnKind", args("platform" to ch.platform)); CompanyWorker.runNow(app) }) { Text("Kenali ulang") } }) {
        Panel {
            Body("Penonton, boleh lebih dari satu"); Viewers(s.viewers) { v -> edit { it.copy(viewers = v) } }
            Body("Tipe konten"); Choices(Genre.entries, s.genre, { it.label }) { v -> edit { it.copy(genre = v) } }
            if (n.viewer != Viewer.OTOMATIS || n.kids) Note("Menurut tim: untuk ${(if (n.kids) Viewer.ANAK else n.viewer).label.lowercase()}, isinya ${n.genre.label.lowercase()}. ${n.why}")
            else Note("Yang \"Otomatis\" dikenali tim dari isi channel-nya saat kantor menyala.")
            Body("Gaya video"); Choices(Style.entries, s.style, { it.label }) { v -> edit { it.copy(style = v) } }
            Note("Otomatis dan Digambar AI: gambarnya dibuat khusus mengikuti kalimat narasinya. Pilihan gaya gambarnya ada di bagian Gaya gambar video di bawah.")
            Note("Film ninja 2D: tempatnya luas dan berganti-ganti, kameranya mengikuti pemain, dan bendanya digambar sesuai naskah. Tokohnya asli buatan studio ini. Karakter 3D unggahanmu hanya tampil di tiga gaya terakhir.")
            if (Viewer.ANAK in s.viewers || (s.viewers.isEmpty() && n.kids)) Note("Video channel anak ditandai \"dibuat untuk anak-anak\" dan tidak memuat tautan belanja" + if (s.viewers.size > 1) ", walau penonton lainnya bukan anak-anak." else ".")
        }
    }
}

/** Melepas channel tambahan. Kantornya harus mati dulu supaya tidak ada unggahan yang terputus. */
@Composable
fun DropChannel(app: StudioApp, state: AppState, p: Platform, gone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var sure by remember(p) { mutableStateOf(false) }
    var error by remember(p) { mutableStateOf<String?>(null) }
    Section("Lepas channel") {
        Panel {
            Body("Tim, antrean video, dan catatan ${state.called(p)} dihapus dari aplikasi. Video yang sudah tayang tetap ada di YouTube.", color = Muted)
            if (state.channel(p).settings.enabled) Note("Matikan kantornya dulu lewat tombol di atas.")
            else if (!sure) TextButton({ sure = true }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Lepas ${state.called(p)}") }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ scope.launch { try { app.core.call("removeChannel", args("platform" to p)); gone() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message; sure = false } } }, colors = ButtonDefaults.buttonColors(containerColor = Danger)) { Text("Ya, lepas") }
                OutlinedButton({ sure = false }) { Text("Batal") }
            }
            error?.let { Body(it, color = Danger) }
        }
    }
}
