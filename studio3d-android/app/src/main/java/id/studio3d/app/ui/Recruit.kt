package id.studio3d.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Talent
import id.studio3d.app.core.args
import kotlinx.serialization.json.decodeFromJsonElement

/** Merekrut spesialis dari katalog The Agency. [platform] null: memberi masukan ke semua channel. */
@Composable
fun Recruit(app: StudioApp, state: AppState, platform: Platform?) {
    var open by rememberSaveable(platform) { mutableStateOf(false) }
    if (!open) {
        OutlinedButton({ open = true }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Rekrut dari The Agency") }
        return
    }
    val all by produceState(emptyList<Talent>()) { value = AppJson.decodeFromJsonElement(app.core.call("agency")) }
    var query by rememberSaveable(platform) { mutableStateOf("") }
    var division by rememberSaveable(platform) { mutableStateOf<String?>("Marketing") }
    var limit by remember(query, division) { mutableIntStateOf(12) }
    val hired = state.staff.filter { it.platform == platform }.map { it.skill }.toSet()
    val found = all.filter { t ->
        (division == null || t.division == division) && query.trim().split(' ').all { w -> t.name.contains(w, true) || t.about.contains(w, true) || t.division.contains(w, true) }
    }
    Panel(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Rekrut dari The Agency", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton({ open = false }) { Text("Tutup") }
        }
        Note("${all.size} spesialis dengan panduan kerja masing-masing, dalam bahasa Inggris. Semuanya memakai model AI gratis.")
        Field("Cari keahlian", "", "Misalnya: tiktok, seo, story, growth") { query = it }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (d in all.map { it.division }.distinct().sortedByDescending { it == "Marketing" }) FilterChip(division == d, { division = if (division == d) null else d }, { Text(d) })
        }
        if (all.isNotEmpty() && found.isEmpty()) Body("Tidak ada yang cocok. Coba kata kunci lain.", color = Muted)
        for (t in found.take(limit)) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) { Text(t.name, style = MaterialTheme.typography.titleMedium); Note("${t.division}. ${t.about}") }
            if (t.id in hired) Note("Sudah di tim") else OutlinedButton({ app.core.send("recruit", args("id" to t.id, "platform" to platform)) }) { Text("Rekrut") }
        }
        if (found.size > limit) TextButton({ limit += 20 }) { Text("Tampilkan lagi (${found.size - limit})") }
    }
}
