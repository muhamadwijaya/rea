package id.studio3d.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Job
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Prayer
import id.studio3d.app.core.PrayerStage
import id.studio3d.app.core.Role
import id.studio3d.app.core.args
import id.studio3d.app.work.CompanyWorker

/** Permohonan anggota baru dari direktur. [only] null berarti semua channel. */
fun LazyListScope.prayers(state: AppState, only: Platform?) {
    val mine = state.prayers.filter { only == null || it.platform == only }
    val waiting = mine.filter { it.stage == PrayerStage.ASKED }; val past = mine.filter { it.stage != PrayerStage.ASKED }.take(4)
    if (waiting.isEmpty() && (only == null || past.isEmpty())) return
    item(key = "doa") { Section("Pray for Director") { if (waiting.isEmpty()) Note("Tidak ada permohonan yang menunggu.") } }
    items(waiting, key = { "doa-" + it.id }) { PrayerCard(it, state) }
    if (only != null && past.isNotEmpty()) item(key = "doa-lalu") {
        Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
            for (x in past) Note(if (x.stage == PrayerStage.GRANTED) "${x.title} dikabulkan: ${x.name} sudah di tim" else "${x.title} belum dikabulkan" + if (x.answer.isEmpty()) "" else ". Pesanmu: ${x.answer}")
        }
    }
}

@Composable
private fun PrayerCard(x: Prayer, state: AppState) {
    val app = LocalContext.current.applicationContext as? StudioApp
    var note by rememberSaveable(x.id) { mutableStateOf("") }
    fun answer(yes: Boolean) {
        app?.core?.send("answer", args("id" to x.id, "yes" to yes, "note" to note)) { s -> s.copy(prayers = s.prayers.map { if (it.id == x.id) it.copy(stage = if (yes) PrayerStage.GRANTED else PrayerStage.REFUSED) else it }) }
        if (yes) app?.let { CompanyWorker.runNow(it) }
    }
    Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RobotFace(x.platform?.color ?: Ink, true)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("Butuh ${x.title}", style = MaterialTheme.typography.titleMedium)
                val boss = state.staff.firstOrNull { it.id == x.by } ?: state.employee(x.platform, Role.CHANNEL_HEAD)
                Note("${boss?.name ?: "Direktur"}, direktur ${x.platform?.label ?: "kantor"}, ${x.at.at("d MMM HH.mm")}")
            }
        }
        Body(x.why)
        if (x.desk.isNotEmpty()) Note("Tugasnya: ${x.desk}")
        state.jobs.firstOrNull { it.id == x.job }?.let { j -> Note("Untuk video \"${j.script?.title ?: j.idea?.title ?: "baru"}\", langkah ${x.step.label}") }
        Field("Pesan untuk direktur", note, "Boleh dikosongkan") { note = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ answer(true) }) { Text("Kabulkan") }
            OutlinedButton({ answer(false) }) { Text("Tolak") }
        }
    }
}

/** Anggota proyek satu video dan sampai di mana pekerjaannya. */
@Composable
fun Members(job: Job) {
    var open by rememberSaveable(job.id) { mutableStateOf(false) }
    val people = job.crew.distinctBy { it.who }
    if (!open) {
        Note("Tim proyek: ${people.joinToString { it.name }}")
        TextButton({ open = true }) { Text("Lihat pembagian tugas") }; return
    }
    if (job.plan.isNotEmpty()) Body(job.plan)
    for (d in job.crew) Row(Modifier.fillMaxWidth()) {
        Box(Modifier.padding(top = 6.dp).size(9.dp).clip(CircleShape).background(if (d.done > 0) job.platform.color else Line))
        Column(Modifier.padding(start = 10.dp)) {
            Text("${d.step.label.replaceFirstChar { it.uppercase() }}: ${d.name}", style = MaterialTheme.typography.titleMedium)
            Note("${d.title}. ${if (d.lead) d.task else "Memberi masukan. ${d.task}"}" + if (d.done > 0) ". Selesai ${d.done.at("d MMM HH.mm")}" else "")
            if (d.note.isNotEmpty()) Body("\"${d.note}\"", Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).background(Paper).padding(10.dp), color = Color(0xFF3A4356))
        }
    }
    TextButton({ open = false }) { Text("Tutup") }
}
