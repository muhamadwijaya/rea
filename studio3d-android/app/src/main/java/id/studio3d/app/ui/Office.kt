package id.studio3d.app.ui

import id.studio3d.app.core.DailyReport
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import id.studio3d.app.media.Site
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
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

/** Pemilik sudah login akun [p] di jendela aplikasi. Hanya untuk channel pertama tiap platform. */
fun webbed(p: Platform, secrets: Map<String, String>) = p.number == 1 && Site.of(p.media)?.let { it.secret in secrets } == true
fun connected(p: Platform, secrets: Map<String, String>) = webbed(p, secrets) || secrets.containsKey(
    when (p.media) {
        Media.YOUTUBE -> SecretKeys.YT_REFRESH + if (p.number == 1) "" else ".${p.number}"
        Media.TIKTOK -> SecretKeys.TT_REFRESH
        Media.INSTAGRAM -> SecretKeys.META_IG
        Media.FACEBOOK -> SecretKeys.META_PAGE
    },
)

@Composable
fun Office(
    state: AppState, working: Map<String, Working>, secrets: Map<String, String>, workshopReady: Boolean, onNote: (String) -> Unit, onOpen: (String) -> Unit,
    start: Int = 0, visit: Int = 0, onActive: (Boolean) -> Unit = {}, onWorkshop: () -> Unit = {},
) {
    var tab by rememberSaveable(visit) { mutableIntStateOf(start) }; var long by rememberSaveable { mutableStateOf(false) }
    val plan = rememberPlan("kantor"); val scope = rememberCoroutineScope(); val context = LocalContext.current
    val room = if (plan.tabOf("ruang", 0) == tab) rememberRoom("kantor", null, state.staff.filter { it.platform == null || it.role == Role.CHANNEL_HEAD }, working, 0x3B4A6B, state) else null
    val app = context.applicationContext as? StudioApp
    val boss = state.employee(null, Role.DIRECTOR_GENERAL)
    Page(plan, officeTabs, tab, { tab = it }, { Masthead(state, "Kantor", "${state.staff.size} karyawan, ${state.channels.size} channel", boss, state.company.godAmount, state.channels.any { it.settings.enabled }, null, onActive, onOpen) }) {
        tab(0) {
            card("ruang", "Kantor 3D", base = ROOM) { if (room != null) OfficeView(room, working, state, state.company.board, working.size, "${state.staff.size} karyawan di ${state.channels.size} tim.\n${aiNote(state)}") }
            card("catatan", "Catatan untuk Direktur") { NoteBox(state, "", state.company.board, boss, onNote) }
            card("kerja", "Sedang dikerjakan", working.isNotEmpty()) { Desks(state, working, onOpen) }
            val steps = steps(state, secrets, workshopReady); card("siap", "Sebelum tim mulai", steps.isNotEmpty()) { Setup(steps, onOpen) }
            card("resume", "Resume harian", state.report != null) { state.report?.let { Report(it, boss?.name) } }
            card("aktivitas", "Aktivitas") { Activity("Aktivitas", state.log, state) }
        }
        tab(1) {
            card("doa", "Pray for Director", praying(state, null)) { Prayers(state, null) }
            card("tautan", "Minta konten dari tautan") { WishBox(app, state) }
            val jobs = state.jobs.filter { it.shareTo == null }; val mine = jobs.filter { it.long == long }
            card("produksi", "Produksi") { Section("Produksi (${jobs.size})") { Tracks(jobs, long) { long = it } } }
            card("jadwal", "Jadwal tayang") {
                val queue = state.jobs.filter { it.long == long && it.stage.going }.sortedBy { it.slotAt }
                Section("Jadwal tayang", frame = 340.dp) {
                    if (queue.isEmpty()) Body(if (long) "Belum ada film panjang dalam produksi. Pesan dari halaman channel YouTube." else "Belum ada video dalam produksi. Nyalakan channel, atau pesan satu video dari halamannya.", Modifier.padding(8.dp), color = Muted)
                    for (job in queue) Rundown(job, state.called(job.platform)) { onOpen("${job.platform.name}#1") }
                }
            }
            if (app != null) card("video", "Semua video", mine.isNotEmpty()) { Section(if (long) "Semua film panjang (${mine.size})" else "Semua video (${mine.size})") {}; Roll(mine.sortedByDescending { it.slotAt }, { it.id }, 460.dp) { JobCard(app, it, secrets) } }
        }
        tab(2) {
            card("god", "Target GOD") { GodTarget(app, state) }
            card("tayangan", "Tayangan per channel") {
                Section("Tayangan per channel") {
                    Panel {
                        if (state.channels.all { it.snapshots.isEmpty() }) Body("Angka muncul setelah akun terhubung dan video pertama tayang.", color = Muted)
                        else ChannelBars(state.channels.map { it.platform to (it.snapshots.lastOrNull()?.views ?: 0) })
                    }
                }
            }
            for (c in state.channels) card("sebar-${c.platform.name}", "Penyebaran video ${state.called(c.platform)}", state.reach[c.platform]?.blocked == true) { state.reach[c.platform]?.let { Spread(state.called(c.platform), it) } }
        }
        if (app != null) tab(3) { headTeam(app, state, working) }
        if (app != null) tab(4) { companySettings(app, state, secrets, scope, context, onWorkshop) }
    }
}

@Composable
private fun Report(r: DailyReport, boss: String?) = Section("Resume harian") {
    Panel {
        Text(r.headline, style = MaterialTheme.typography.titleLarge)
        for (point in r.points) Body(point, color = Color(0xFFD5DBE6))
        Body("Fokus berikutnya: ${r.nextFocus}", color = Sun)
        Note("${boss ?: "Direktur"}, ${r.at.at("d MMM HH.mm")}")
    }
}

/** Karyawan kantor pusat dan spesialis yang membantu semua channel. */
private fun Cards.headTeam(app: StudioApp, state: AppState, working: Map<String, Working>) {
    val (guests, core) = state.staff.filter { it.platform == null }.partition { it.role == Role.SPECIALIST }
    card("pusat", "Kantor pusat") { Section("Kantor pusat (${core.size})") { Note("Direktur utama memimpin keempat direktur channel.") }; Roll(core, { it.id }) { EmployeeCard(app, it, working[it.id], state.figures[it.character]) } }
    card("spesialis", "Spesialis untuk semua channel") {
        Section("Spesialis untuk semua channel") { Note("Spesialis yang direkrut di sini memberi masukan bergiliran untuk video di keempat platform, paling banyak tiga orang per video.") }
        Roll(guests, { it.id }) { EmployeeCard(app, it, working[it.id], state.figures[it.character]) }
    }
    card("rekrut", "Rekrut karyawan") { Recruit(app, state, null) }
    card("pelajaran", "Pelajaran tim") { Lessons(state, null) }
}

/** Catatan kegiatan dalam bingkai yang digulir sendiri. */
@Composable
fun Activity(title: String, log: List<LogEntry>, state: AppState) {
    Section(title) { if (log.isEmpty()) Panel { Body("Setiap langkah tim akan tercatat di sini.", color = Muted) } }
    Roll(log.take(120), max = 320.dp) { LogRow(it, state) }
}

@Composable
fun Lessons(state: AppState, p: Platform?) {
    val known = state.lessons.filter { p == null || it.platform == null || it.platform == p }
    Section("Pelajaran tim", frame = 300.dp) {
        if (known.isEmpty()) Body("Setiap teguran, hasil, dan keputusanmu disimpan, lalu diringkas jadi pelajaran yang dibaca tim sebelum bekerja.", Modifier.padding(8.dp), color = Muted)
        for (x in known) Column(Modifier.padding(horizontal = 8.dp)) { Body(x.text); x.role?.let { r -> Note("Untuk ${r.title}") } }
    }
}

private fun aiNote(s: AppState) = when {
    s.ai.blockedUntil > System.currentTimeMillis() -> "${s.ai.note} (sampai ${s.ai.blockedUntil.at("d MMM HH.mm")})."
    s.ai.lastModel == "Claude" || s.ai.lastModel == "ChatGPT" -> "Jatah AI gratis habis.\n${s.ai.lastModel} mengambil alih lewat akunmu."
    s.ai.lastModel.isEmpty() -> "Berpikir memakai model AI gratis."
    else -> "Berpikir dengan ${s.ai.lastModel.substringAfter('/')}, gratis."
}

/** Siapa sedang mengerjakan apa, dengan cuplikan videonya bila sudah ada. */
@Composable
fun Desks(state: AppState, working: Map<String, Working>, onOpen: (String) -> Unit) {
    val busy = state.staff.filter { it.id in working }; if (busy.isEmpty()) return
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        @Composable fun rows() {
            for (e in busy) {
                val w = working.getValue(e.id); val sec = ((now - w.since) / 1000).coerceAtLeast(0)
                val job = state.jobs.firstOrNull { j -> (j.script?.title ?: j.idea?.title)?.let { it.isNotEmpty() && it in w.task } == true }
                val film = job?.videoPath
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF071C41)).border(1.dp, Rim, RoundedCornerShape(16.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(96.dp).height(54.dp)) {
                        Thumb(film, Modifier.fillMaxSize()) { RobotFace(e.platform?.color ?: Sky, awake = true, size = 38.dp) }
                        Text("%d:%02d".format(sec / 60, sec % 60), Modifier.align(Alignment.BottomEnd).padding(3.dp).background(Color(0xD9020A1E), RoundedCornerShape(7.dp)).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(w.task, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Person, null, Modifier.size(12.dp), tint = Color.White)
                            Text("${e.name}, ${e.title}${e.platform?.let { " ${it.label}" } ?: ""}", Modifier.padding(start = 5.dp), color = Color(0xFFD5DFF3), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    PlayRing(if (film != null) "Putar" else "Lihat pekerjaannya") { if (film != null) openVideo(context, File(film)) else onOpen("${(e.platform ?: job?.platform)?.name ?: "kantor"}#1") }
                }
            }
        }
        if (busy.size > 4) Frame(320.dp) { rows() } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { rows() }
    }
}

/** Yang belum disiapkan pemilik: judul, alasan, dan halaman tempat menyelesaikannya. */
private fun steps(state: AppState, secrets: Map<String, String>, workshopReady: Boolean) = buildList {
    if (!secrets.containsKey(SecretKeys.OPENROUTER)) add(Triple("Masuk ke OpenRouter", "Otak karyawan, memakai model gratis", "kantor#4"))
    if (!secrets.containsKey(SecretKeys.GEMINI)) add(Triple("Isi kunci Google AI Studio", "Suara narator, transkrip, dan mata untuk mencocokkan gambar dengan naskah", "kantor#4"))
    if (!workshopReady) add(Triple("Siapkan Bengkel 3D", "Claude dan ChatGPT dengan akun langgananmu, ditambah DeepSeek dan Google gratis", "bengkel"))
    for (p in state.platforms) if (!connected(p, secrets)) add(Triple("Hubungkan ${state.called(p)}", "Supaya video bisa tayang dan angkanya terbaca", "${p.name}#4"))
    if (state.channels.none { it.settings.enabled }) add(Triple("Nyalakan satu channel", "Tim mulai bekerja otomatis setelah dinyalakan", Platform.YOUTUBE.name))
}

@Composable
private fun Setup(steps: List<Triple<String, String, String>>, onOpen: (String) -> Unit) {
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
private fun Rundown(job: Job, called: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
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
fun LogRow(e: LogEntry, state: AppState) = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)) {
    Note(e.at.at("HH.mm"), Modifier.width(44.dp).padding(top = 1.dp))
    Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(e.platform?.color ?: Sky))
    Column(Modifier.padding(start = 10.dp)) {
        Body(if (e.isError) "Kendala: ${e.text}" else e.text, color = if (e.isError) Danger else Ink)
        val who = state.staff.firstOrNull { it.id == e.employeeId }
        Note(listOfNotNull(who?.name, e.platform?.let(state::called)).joinToString(", ").ifEmpty { "Kantor" })
    }
}
