package id.studio3d.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import id.studio3d.app.StudioApp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Job
import id.studio3d.app.core.LogEntry
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import kotlinx.coroutines.delay

fun connected(p: Platform, secrets: Map<String, String>) = p.media == Media.TIKTOK && SecretKeys.TT_WEB in secrets || secrets.containsKey(
    when (p.media) {
        Media.YOUTUBE -> SecretKeys.YT_REFRESH + if (p.number == 1) "" else ".${p.number}"
        Media.TIKTOK -> SecretKeys.TT_REFRESH
        Media.INSTAGRAM -> SecretKeys.META_IG
        Media.FACEBOOK -> SecretKeys.META_PAGE
    },
)

@Composable
fun Office(state: AppState, working: Map<String, Working>, secrets: Map<String, String>, workshopReady: Boolean, onNote: (String) -> Unit, onOpen: (String) -> Unit) {
    val room = rememberRoom("kantor", null, state.staff.filter { it.platform == null || it.role == Role.CHANNEL_HEAD }, working, 0x3B4A6B, state)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    val n = working.size
                    Text(if (state.channels.none { it.settings.enabled }) "Kantor sedang mati" else if (n == 0) "Kantor sedang tenang" else "$n orang sedang bekerja", style = MaterialTheme.typography.headlineLarge)
                    Note("${state.staff.size} karyawan di ${state.channels.size} tim. ${aiNote(state)}", Modifier.padding(top = 6.dp))
                }
                IconButton({ onOpen("pengaturan") }) { Icon(Icons.Filled.Settings, "Pengaturan perusahaan") }
            }
        }
        prayers(state, null)
        item { OfficeView(room, working, state, state.company.board) }
        item { Panel(Modifier.padding(horizontal = 16.dp)) { Field("Catatan di papan tulis", state.company.board, "Tampil di papan kantor, dan semua tim mengikutinya", lines = 2, onChange = onNote) } }
        item { Desks(state, working) }
        item { GodTarget(LocalContext.current.applicationContext as? StudioApp, state) }
        item { Setup(state, secrets, workshopReady, onOpen) }
        item { WishBox(LocalContext.current.applicationContext as? StudioApp, state) }
        state.report?.let { r ->
            item {
                Section("Resume harian") {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(r.headline, color = Color.White, style = MaterialTheme.typography.titleLarge)
                        for (point in r.points) Body(point, color = Color(0xFFD5DBE6))
                        Body("Fokus berikutnya: ${r.nextFocus}", color = Sun)
                        Note("${state.employee(null, Role.DIRECTOR_GENERAL)?.name ?: "Direktur"}, ${r.at.at("d MMM HH.mm")}", color = Color(0xFFA9B2C3))
                    }
                }
            }
        }
        item {
            val queue = state.jobs.filter { it.stage !in setOf(Stage.LIVE, Stage.FAILED, Stage.SHARE) }.sortedBy { it.slotAt }
            Section("Jadwal tayang") {
                Panel {
                    if (queue.isEmpty()) Body("Belum ada video dalam produksi. Nyalakan channel, atau pesan satu video dari halamannya.", color = Muted)
                    for (job in queue) Rundown(job, state.called(job.platform)) { onOpen(job.platform.name) }
                }
            }
        }
        item {
            Section("Tayangan per channel") {
                Panel {
                    if (state.channels.all { it.snapshots.isEmpty() }) Body("Angka muncul setelah akun terhubung dan video pertama tayang.", color = Muted)
                    else ChannelBars(state.channels.map { it.platform to (it.snapshots.lastOrNull()?.views ?: 0) })
                }
            }
        }
        item { Section("Aktivitas") { if (state.log.isEmpty()) Panel { Body("Setiap langkah tim akan tercatat di sini.", color = Muted) } } }
        items(state.log.take(80)) { LogRow(it, state) }
    }
}

private fun aiNote(s: AppState) = when {
    s.ai.blockedUntil > System.currentTimeMillis() -> "${s.ai.note} (sampai ${s.ai.blockedUntil.at("d MMM HH.mm")})."
    s.ai.lastModel == "Claude" -> "Jatah AI gratis habis, Claude mengambil alih lewat akunmu."
    s.ai.lastModel.isEmpty() -> "Berpikir memakai model AI gratis."
    else -> "Berpikir dengan ${s.ai.lastModel.substringAfter('/')}, gratis."
}

@Composable
private fun Desks(state: AppState, working: Map<String, Working>) {
    if (working.isEmpty()) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (e in state.staff.filter { it.id in working }) {
            val w = working.getValue(e.id)
            val sec = ((now - w.since) / 1000).coerceAtLeast(0)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RobotFace(e.platform?.color ?: Ink, awake = true)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(w.task, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Note("${e.name}, ${e.title}${e.platform?.let { " ${it.label}" } ?: ""}")
                }
                Text("%d:%02d".format(sec / 60, sec % 60), color = Muted, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Setup(state: AppState, secrets: Map<String, String>, workshopReady: Boolean, onOpen: (String) -> Unit) {
    val steps = buildList {
        if (!secrets.containsKey(SecretKeys.OPENROUTER)) add(Triple("Masuk ke OpenRouter", "Otak karyawan, memakai model gratis", "pengaturan"))
        if (!secrets.containsKey(SecretKeys.GEMINI)) add(Triple("Isi kunci Google AI Studio", "Suara narator, transkrip, dan mata untuk mencocokkan gambar dengan naskah", "pengaturan"))
        if (!workshopReady) add(Triple("Siapkan Bengkel 3D", "Claude dengan akun langgananmu, ditambah DeepSeek dan Google gratis", "bengkel"))
        for (p in state.platforms) if (!connected(p, secrets)) add(Triple("Hubungkan ${state.called(p)}", "Supaya video bisa tayang dan angkanya terbaca", p.name))
        if (state.channels.none { it.settings.enabled }) add(Triple("Nyalakan satu channel", "Tim mulai bekerja otomatis setelah dinyalakan", Platform.YOUTUBE.name))
    }
    if (steps.isEmpty()) return
    Section("Sebelum tim mulai") {
        Panel {
            for ((title, why, to) in steps) Row(Modifier.fillMaxWidth().clickable { onOpen(to) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Note(why) }
                Icon(Icons.Filled.ChevronRight, null, tint = Muted)
            }
        }
    }
}

private val pipeline = listOf(Stage.IDEA, Stage.SCRIPT, Stage.STORYBOARD, Stage.QC, Stage.MODEL, Stage.RENDER, Stage.READY, Stage.UPLOADING)

@Composable
fun StageBar(job: Job) {
    val done = pipeline.indexOf(if (job.stage == Stage.APPROVAL) Stage.READY else job.stage)
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in pipeline.indices) Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (job.stage == Stage.LIVE || i <= done) job.platform.color else Line))
    }
}

@Composable
private fun Rundown(job: Job, called: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
    Column(Modifier.width(62.dp)) {
        Text(job.slotAt.at("HH.mm"), style = MaterialTheme.typography.titleLarge)
        Note(job.slotAt.at("d MMM"))
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(job.script?.title ?: job.idea?.title ?: "Video baru", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        StageBar(job)
        Note("${called}: ${job.stage.label}")
    }
}

@Composable
fun LogRow(e: LogEntry, state: AppState) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
    Note(e.at.at("HH.mm"), Modifier.width(44.dp).padding(top = 1.dp))
    Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(e.platform?.color ?: Ink))
    Column(Modifier.padding(start = 10.dp)) {
        Body(if (e.isError) "Kendala: ${e.text}" else e.text, color = if (e.isError) Danger else Ink)
        val who = state.staff.firstOrNull { it.id == e.employeeId }
        Note(listOfNotNull(who?.name, e.platform?.let(state::called)).joinToString(", ").ifEmpty { "Kantor" })
    }
}
