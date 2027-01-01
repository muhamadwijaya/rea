package id.studio3d.app.ui

import androidx.compose.foundation.layout.size
import id.studio3d.app.media.Site
import androidx.compose.foundation.clickable
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import id.studio3d.app.StudioApp
import id.studio3d.app.core.Figure
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Job
import id.studio3d.app.core.JobKind
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.TaleMode
import id.studio3d.app.core.DeviceCode
import id.studio3d.app.core.MetaPage
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.args
import kotlin.math.roundToInt
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ChannelPage(app: StudioApp, p: Platform, state: AppState, working: Map<String, Working>, secrets: Map<String, String>, start: Int = 0, visit: Int = 0, onOpen: (String) -> Unit = {}) {
    var tab by rememberSaveable(p, visit) { mutableIntStateOf(start) }
    val ch = state.channel(p)
    fun edit(f: (ChannelSettings) -> ChannelSettings) = app.core.channel(p, f)
    val jobs = state.jobs.filter { it.platform == p && it.shareTo == null }; val staff = state.staffOf(p)
    val plan = rememberPlan(p.name); val tall = p.media == Media.YOUTUBE; var picked by rememberSaveable(p) { mutableStateOf(false) }; val long = tall && picked
    val room = if (plan.tabOf("ruang", 0) == tab) rememberRoom(p.name, p, staff, working, p.accent, state) else null
    val team = if (ch.accountName.isNotEmpty()) "${ch.accountName} Creative Team" else run { listOf(ch.title, if (connected(p, secrets)) "Akun terhubung" else "Akun belum terhubung").filter { it.isNotEmpty() }.joinToString(", ") }
    val goal = state.strategy?.orders?.firstOrNull { it.platform == p }?.goal ?: 0
    Page(plan, officeTabs, tab, { tab = it }, {
        Masthead(state, p.media.label, team, state.employee(p, Role.CHANNEL_HEAD), if (state.company.godAmount > 0) goal else 0, ch.settings.enabled, p, { on -> edit { it.copy(enabled = on) }; if (on) CompanyWorker.runNow(app) }, onOpen)
        if (p.media == Media.YOUTUBE) ChannelSwitch(app, state, p) { onOpen(it.name) }
    }, state.platforms.filter { it != p }.map { it.name }) {
        tab(0) { office(room, p.label, staff, working, jobs, state.log.filter { it.platform == p }, state, ch.settings.board, p, onOpen) { t -> edit { it.copy(board = t) } } }
        tab(1) {
            card("doa", "Pray for Director", praying(state, p)) { Prayers(state, p) }
            card("tautan", "Minta konten dari tautan") { WishBox(app, state, p) }
            card("produksi", "Produksi") { Production(app, ch, jobs, secrets, long, { picked = it }) { tab = plan.tabOf("film", 4).takeIf { it >= 0 } ?: 4 } }
            card("html", "Video dari animasi HTML") { HtmlVideo(app, ch, long) }
            card("naik", "Sedang naik sekarang") { Rising(app, ch) }
            card("ide", "Ide di meja riset") { IdeaDesk(app, ch) }
        }
        tab(2) { analytics(state, ch) }
        tab(3) {
            card("tim", "Tim ${p.label}") {
                Section("Tim ${p.label} (${staff.size})") { Note("Ketuk Ubah untuk mengganti nama, job desk, atau karakter 3D-nya, dan untuk memecat. Analis Data merekrut dan melepas spesialis mengikuti tren, dan kamu bisa merekrut sendiri.") }
                Roll(staff, { it.id }, 520.dp) { EmployeeCard(app, it, working[it.id], state.figures[it.character]) }
            }
            card("rekrut", "Rekrut karyawan") { Recruit(app, state, p) }
            card("pelajaran", "Pelajaran tim") { Lessons(state, p) }
            card("riwayat", "Riwayat perkembangan") { Section("Riwayat perkembangan", frame = 260.dp) { if (ch.playbook.history.isEmpty()) Body("Playbook pertama ditulis setelah tiga video punya angka performa.", Modifier.padding(8.dp), color = Muted) else ch.playbook.history.forEach { Body(it, Modifier.padding(horizontal = 8.dp)) } } }
        }
        tab(4) {
            card("akun", "Akun") { Account(app, p, ch.settings, secrets, ::edit) }
            if (tall) card("film", "Video panjang YouTube") { LongVideo(app, ch, edit = ::edit) }
            card("suara", "Suara narator") { VoiceSettings(app, p, ch.settings, ::edit) }
            card("musik", "Musik dan bunyi") { Section(if (tall) "Musik dan bunyi Shorts" else "Musik dan bunyi") { Panel { MusicSettings(app, ch.settings.tune, false) { f -> edit { it.copy(tune = f(it.tune)) } } } } }
            card("jenis", "Jenis channel") { ChannelKind(app, ch, ::edit) }
            card("gaya", "Gaya gambar video") { StyleGallery(app, ch, ::edit) }
            card("ukuran", "Ukuran video") { VideoSize(ch, state.company.fullHd, ::edit) }
            card("arah", "Arah konten") { Direction(ch.settings, ::edit) }
            card("tayang", "Produksi dan tayang") { Schedule(p, ch.settings, !webbed(p, secrets), ::edit) }
            card("pemandu", "Karakter di dalam video") {
                Section("Karakter di dalam video") { Panel {
                    val own = state.mascots[p.name].orEmpty()
                    Body("Pemandu di video ${p.label}. Bila kosong, dipakai karakter dari Pengaturan perusahaan.")
                    ModelPicker(app, "pemandu", p.name, own, state.figures[own], "mascot", args("platform" to p), false, p.accent) { s -> guides(s, p) }
                } }
            }
            card("pemain", "Pemain tambahan") { Section("Pemain tambahan") { Panel { Actors(app, state, p); Crowd(ch.settings.crowd) { v -> edit { it.copy(crowd = v) } } } } }
            card("logo", "Logo di video") { Section("Logo di video") { Panel { Badge(app, ch, ::edit) } } }
            if (p.number > 1) card("lepas", "Lepas channel") { DropChannel(app, state, p) { onOpen(Platform.YOUTUBE.name) } }
        }
    }
}

/** Tren terukur yang dipakai periset, dengan angka dari sumbernya. */
@Composable
private fun Rising(app: StudioApp, ch: Channel) {
    val context = LocalContext.current
    Section("Sedang naik sekarang", action = { TextButton({ app.core.send("scout", args("platform" to ch.platform)); CompanyWorker.runNow(context) }, enabled = ch.settings.enabled) { Text("Riset sekarang") } }, frame = 300.dp) {
        if (ch.trendsAt > 0) Note("Dipantau ${ch.trendsAt.at("d MMM HH.mm")}, tanpa token AI", Modifier.padding(horizontal = 8.dp))
        if (ch.trends.isEmpty()) Body("Belum ada data tren. Tim memantaunya sendiri beberapa kali sehari selama kantor menyala.", Modifier.padding(8.dp), color = Muted)
        val (google, shorts) = ch.trends.partition { it.url.isEmpty() }
        for (h in shorts + google) Column(Modifier.fillMaxWidth().then(if (h.url.isEmpty()) Modifier else Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.url))) }).padding(horizontal = 8.dp)) {
            Body(h.title); Note(if (h.url.isEmpty()) "Google, dicari ${h.views.compact()}+ kali" + (if (h.news.isEmpty()) "" else ". ${h.news}") else "${h.origin}, ${h.rate.compact()} tayangan per jam")
        }
        if (ch.trouble.isNotEmpty()) Note(ch.trouble, Modifier.padding(horizontal = 8.dp), color = Danger)
    }
}

private fun Cards.analytics(state: AppState, ch: Channel) {
    val mine = state.jobs.filter { it.platform == ch.platform }
    val live = mine.filter { it.stage == Stage.LIVE }
    card("ringkasan", "Ringkasan") {
        Section("Ringkasan") {
            Panel {
                val s = ch.snapshots.lastOrNull()
                Stats("Tayangan" to (s?.views?.compact() ?: "-"), "Suka" to (s?.likes?.compact() ?: "-"), "Pengikut" to (s?.followers?.compact() ?: "-"), "Video" to live.size.toString())
                if (ch.metricsAt > 0) Note("Diperbarui ${ch.metricsAt.at("d MMM HH.mm")}. Hanya menghitung video yang dibuat aplikasi ini.")
            }
        }
    }
    val reach = state.reach[ch.platform]; card("sebar", "Penyebaran video", reach != null) { if (reach != null) Spread("", reach) }
    card("kumulatif", "Tayangan kumulatif") { Section("Tayangan kumulatif") { Panel { if (ch.snapshots.isEmpty()) Body("Belum ada data.", color = Muted) else ViewsLine(ch.snapshots, ch.platform.color) } } }
    card("jam", "Jam FYP") {
        Section("Jam FYP") {
            Panel {
                val hours = state.fyp[ch.platform] ?: ch.hours
                if (hours.isEmpty()) Body("Analis jam belum selesai meriset. Sementara ini dipakai pukul 19.00, 12.00, 17.00.", color = Muted)
                else { HourMap(hours, ch.platform.color); Note(state.fypNotes[ch.platform] ?: ch.hoursNote); if (ch.trendsAt > 0) Note("Datanya diperbarui ${ch.trendsAt.at("d MMM HH.mm")}") }
            }
        }
    }
    card("terbaik", "Video terbaik") {
        Section("Video terbaik", frame = 320.dp) {
            if (live.isEmpty()) Body("Belum ada video tayang.", Modifier.padding(8.dp), color = Muted)
            for (j in live.sortedByDescending { it.metrics.views }.take(30)) Row(Modifier.padding(horizontal = 8.dp)) {
                Column(Modifier.weight(1f)) { Body(j.script?.title.orEmpty()); Note("${j.metrics.likes.compact()} suka, ${j.metrics.comments.compact()} komentar, tayang ${j.publishedAt.at("d MMM HH.mm")}") }
                Text(j.metrics.views.compact(), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    card("playbook", "Playbook") {
        Section("Playbook", frame = 320.dp) {
            if (ch.playbook.version == 0) Body("Aturan yang terbukti berhasil akan ditulis di sini.", Modifier.padding(8.dp), color = Muted)
            ch.playbook.rules.forEach { Body("Lakukan: $it", Modifier.padding(horizontal = 8.dp)) }
            ch.playbook.avoid.forEach { Body("Hindari: $it", Modifier.padding(horizontal = 8.dp), color = Danger) }
        }
    }
}

/** Penayangannya pernah gagal dan belum berhasil. Tombol Coba lagi tampil selama ini benar. */
internal val Job.stuck get() = stage == Stage.FAILED || again && stage != Stage.LIVE && stage != Stage.REMOVED || error != null && (stage == Stage.READY || stage == Stage.SHARE)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JobCard(app: StudioApp, job: Job, secrets: Map<String, String> = app.secrets.values.collectAsStateWithLifecycle().value) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val channels by app.core.state.collectAsStateWithLifecycle()
    val byApp = channels.channel(job.platform).settings.byApp
    val site = Site.of(job.platform.media); val inside = job.shareTo == null && site != null && webbed(job.platform, secrets) && !byApp
    var window by remember(job.id) { mutableStateOf(false) }
    if (window && site != null) WebWindow(app, site, job) { window = false }
    fun share() = scope.launch { shareVideo(context, job, runCatching { app.core.call("caption", args("id" to job.id)).jsonPrimitive.contentOrNull }.getOrNull().orEmpty()) }
    Panel(Modifier.card()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (job.videoPath != null) Thumb(job.videoPath, Modifier.padding(end = 10.dp).size(76.dp, 48.dp)) { RobotFace(job.platform.color, false, 30.dp) }
            Text(job.script?.title ?: job.idea?.title ?: "Video baru", style = MaterialTheme.typography.titleMedium)
        }
        if (job.stage.going) StageBar(job)
        if (job.standsIn.isNotEmpty()) Note("Pengganti \"${job.standsIn}\" yang kamu hapus")
        Note(if (job.stage == Stage.REMOVED) "Sudah dihapus dari ${job.platform.label}, terakhir ${job.metrics.views.compact()} tayangan" else if (job.stage == Stage.LIVE) "Tayang ${job.publishedAt.at("d MMM HH.mm")}, ${job.metrics.views.compact()} tayangan" else (if (job.kind == JobKind.SHORT) "" else "${job.kind.label} ${job.shareTo ?: job.platform.label}. ") + if (job.shareTo != null) job.stage.label else "${job.stage.label}, slot ${job.slotAt.at("EEE d MMM HH.mm")}")
        job.tale?.let { t -> val plan = channels.channel(job.platform).settings.long; TaleProgress(job, t, job.stage in setOf(Stage.IDEA, Stage.SCRIPT, Stage.MODEL, Stage.RENDER) && (!plan.enabled || plan.mode != t.mode)) }
        if (job.lookName.isNotEmpty()) Note("Gaya gambar: ${job.lookName}${if (job.solid) ", 3D" else ""}")
        tokensOf(job)?.let { Note(it) }
        if (job.voice.isNotEmpty()) Note("Suara: ${job.voice}")
        if (job.sources.isNotEmpty()) Note("Sumber benda: " + job.sources.toSortedMap().values.distinct().joinToString("; "))
        job.error?.let { Body(it, color = Danger) }
        if (job.stage == Stage.SHARE && job.shareTo == null) Body(
            if (job.remoteId != null) "Drafnya sudah dikirim ke kotak masuk ${job.platform.label}. Buka ${job.platform.label}, ketuk pemberitahuannya, tempel caption, lalu terbitkan."
            else if (inside && job.error != null) "Kalau videonya sudah ada di ${job.platform.label}, tekan Sudah kuterbitkan. Kalau belum, tekan Coba lagi."
            else if (inside && job.halt.isEmpty()) "Diterbitkan sendiri oleh tim pada putaran berikutnya."
            else if (inside) "${job.halt}. Buka ${job.platform.label} dan selesaikan; sesudah itu videonya terbit sendiri."
            else if (byApp) "Videonya siap. Tekan tombol di bawah: ${job.platform.label} terbuka dengan videonya, tempel caption lalu terbitkan di sana."
            else "Tekan Bagikan ke ${job.platform.label}. Caption ikut tersalin, tinggal tempel lalu terbitkan.", color = Muted)
        if (job.again && job.stuck) {
            when {
                job.stage == Stage.UPLOADING -> Note("Sedang diunggah lagi")
                !channels.channel(job.platform).settings.enabled -> Body("Kantor ${job.platform.label} sedang mati. Nyalakan sakelarnya supaya videonya diunggah.", color = Danger)
                !connected(job.platform, secrets) -> Body("Akun ${job.platform.label} belum terhubung. Hubungkan dulu di tab Atur.", color = Danger)
                else -> Note("Percobaan ulang sedang berjalan. Tombolnya hilang sendiri setelah videonya tayang.")
            }
        }
        if (job.crew.isNotEmpty()) Members(job)
        var cutting by rememberSaveable(job.id) { mutableStateOf(false) }
        val cuttable = job.tale?.takeIf { t -> t.chapters.any { it.lines.isNotEmpty() } && job.stage !in setOf(Stage.UPLOADING, Stage.LIVE, Stage.REMOVED) }
        if (cutting && cuttable != null) TaleEditor(app, job, cuttable)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cuttable != null) OutlinedButton({ cutting = !cutting }) { Text(if (cutting) "Tutup editor" else "Sunting video") }
            if (job.stage == Stage.APPROVAL) Button({ app.core.send("approve", args("id" to job.id)); CompanyWorker.runNow(context) }) { Text("Izinkan tayang") }
            if (job.stuck) Button({ app.core.send("retry", args("id" to job.id)); CompanyWorker.runNow(context) }, enabled = job.stage != Stage.UPLOADING) { Text(if (job.stage == Stage.UPLOADING) "Mengunggah" else "Coba lagi") }
            if (job.videoPath != null) {
                OutlinedButton({ openVideo(context, File(job.videoPath)) }) { Text("Putar") }
                if (job.stage == Stage.SHARE && inside && job.error == null && job.halt.isNotEmpty()) Button({ window = true }) { Text("Buka ${job.platform.label}") }
                if (job.stage == Stage.SHARE && !inside) Button({ share() }) { Text("Bagikan ke ${job.shareTo ?: job.platform.label}") }
                else OutlinedButton({ share() }) { Text("Bagikan") }
            }
            if (job.stage == Stage.SHARE && job.shareTo == null) OutlinedButton({ app.core.send("posted", args("id" to job.id)) }) { Text("Sudah kuterbitkan") }
            if (job.kind != JobKind.CLIP && !job.ready && job.stage in setOf(Stage.APPROVAL, Stage.READY, Stage.SHARE)) OutlinedButton({ app.core.send("revoice", args("id" to job.id)); CompanyWorker.runNow(context) }) { Text("Ganti suara") }
            if (job.kind != JobKind.CLIP && !job.ready && job.script != null && job.stage in setOf(Stage.APPROVAL, Stage.READY, Stage.SHARE)) OutlinedButton({ app.core.send("redraw", args("id" to job.id)); CompanyWorker.runNow(context) }) { Text(if (job.tale?.mode == TaleMode.FILM) "Potong ulang semua" else "Gambar ulang") }
            if (!job.url.isNullOrEmpty()) OutlinedButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(job.url))) }) { Text("Buka di ${job.platform.label}") }
            if (job.stage == Stage.LIVE) {
                var sure by remember(job.id) { mutableStateOf(false) }
                TextButton({ if (sure) { app.core.send("removed", args("id" to job.id)); CompanyWorker.runNow(context) } else sure = true }) { Text(if (sure) "Ya, sudah kuhapus. Buat pengganti" else "Sudah kuhapus") }
            }
            if (job.stage in setOf(Stage.APPROVAL, Stage.FAILED, Stage.READY, Stage.SHARE, Stage.REMOVED)) TextButton({ app.core.send("discard", args("id" to job.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
        }
    }
}

/** Aplikasi tiap platform; TikTok di Indonesia memakai nama paket yang berbeda. */
private val Media.packages get() = when (this) { Media.TIKTOK -> listOf("com.ss.android.ugc.trill", "com.zhiliaoapp.musically"); Media.INSTAGRAM -> listOf("com.instagram.android"); Media.FACEBOOK -> listOf("com.facebook.katana", "com.facebook.lite"); Media.YOUTUBE -> listOf("com.google.android.youtube") }

/** Caption disalin ke papan klip, lalu videonya langsung dibuka di aplikasi platformnya. Bila tidak terpasang, pemilik memilih aplikasinya. */
private fun shareVideo(context: Context, job: Job, caption: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(job.videoPath!!))
    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Caption", caption))
    android.widget.Toast.makeText(context, "Caption disalin, tinggal tempel", android.widget.Toast.LENGTH_LONG).show()
    val intent = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, caption).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("", uri)
    if (job.shareTo == null && job.stage == Stage.SHARE) for (name in job.platform.media.packages) try { context.startActivity(Intent(intent).setPackage(name)); return } catch (_: android.content.ActivityNotFoundException) { }
    context.startActivity(Intent.createChooser(intent, "Bagikan video"))
}

fun openVideo(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("", uri)
    context.startActivity(Intent.createChooser(intent, "Putar video"))
}

@Composable
fun EmployeeCard(app: StudioApp, e: Employee, work: Working?, figure: Figure?) {
    var editing by remember(e.id) { mutableStateOf(false) }
    Panel(Modifier.card()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RobotFace(e.platform?.color ?: Sky, work != null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium)
                Note(e.title)
            }
            TextButton({ editing = !editing }) { Text(if (editing) "Selesai" else "Ubah") }
        }
        work?.let { Body("Sekarang: ${it.task}") }
        if (e.done + e.faults > 0) Note("${e.done} tugas selesai, ${e.faults} dikembalikan atau gagal")
        if (editing) {
            Field("Nama", e.name) { v -> if (v.isNotBlank()) app.core.send("rename", args("id" to e.id, "name" to v)) { s -> s.copy(staff = s.staff.map { if (it.id == e.id) it.copy(name = v) else it }) } }
            Field("Job desk", e.jobDesk, lines = 3) { v ->
                app.core.send("jobDesk", args("id" to e.id, "text" to v)) { s -> s.copy(staff = s.staff.map { if (it.id == e.id) it.copy(jobDesk = v) else it }) }
            }
            if (e.role != Role.RENDER && e.role != Role.PUBLISHER) Mind(app, e)
            ModelPicker(app, "karakter", e.id, e.character, figure, "character", args("id" to e.id), true, e.platform?.accent ?: 0x5B6CFF) { s -> colleagues(s, e) }
            var sure by remember(e.id) { mutableStateOf(false) }
            if (!sure) TextButton({ sure = true }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Pecat ${e.name}") }
            else {
                Body(if (e.role == Role.SPECIALIST) "${e.name} dilepas dari tim." else "${e.name} diberhentikan dan langsung digantikan ${e.title} baru, supaya produksi tidak berhenti.", color = Danger)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ app.core.send("dismiss", args("id" to e.id)); sure = false; editing = false }, colors = ButtonDefaults.buttonColors(containerColor = Danger)) { Text("Ya, pecat") }
                    TextButton({ sure = false }) { Text("Batal") }
                }
            }
        }
        else { Body(e.jobDesk, color = Muted); MindLine(app, e) }
        if (e.role == Role.SPECIALIST || e.hiredBecause.startsWith("Menggantikan")) Note("Bergabung ${e.hiredAt.at("d MMM")}: ${e.hiredBecause}")
        else if (e.skill.isNotEmpty()) Note("Memakai panduan kerja The Agency")
    }
}

@Composable
private fun Account(app: StudioApp, p: Platform, s: ChannelSettings, secrets: Map<String, String>, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(p) { mutableStateOf(false) }
    var message by remember(p) { mutableStateOf<String?>(null) }
    fun work(block: suspend () -> Unit) = scope.launch {
        busy = true; message = null
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { message = e.message } finally { busy = false }
    }
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    @Composable fun secret(label: String, key: String, hide: Boolean = true) = Field(label, secrets[key].orEmpty(), secret = hide) { app.secrets.put(key to it.trim()) }
    suspend fun connect(cmd: String, arg: JsonElement = JsonNull) { message = "Terhubung sebagai ${app.core.call(cmd, arg, stop = "stopLogin").jsonPrimitive.contentOrNull}" }

    Section("Akun") {
        Panel {
            when (p.media) {
                Media.YOUTUBE -> {
                    var code by remember(p) { mutableStateOf<DeviceCode?>(null) }
                    if (p.number > 1) Body("Client ID dan secret-nya sama dengan channel pertama. Saat memilih akun di halaman Google, pilih channel yang ini. Jatah unggah API dihitung bersama untuk semua channel yang memakai Client ID yang sama.")
                    else Body("Buat OAuth Client bertipe \"TVs and Limited Input devices\" di Google Cloud Console dan aktifkan YouTube Data API v3.", color = Muted)
                    secret("Client ID", SecretKeys.YT_ID, false); secret("Client secret", SecretKeys.YT_SECRET)
                    code?.let { Text("Kode: ${it.userCode}", style = MaterialTheme.typography.headlineLarge); OutlinedButton({ open(it.url) }) { Text("Buka halaman Google") } }
                    Button({ work { try { val c = app.core.call("youtubeStart", args("platform" to p)); code = AppJson.decodeFromJsonElement(c); connect("youtubeWait", args("platform" to p, "code" to c)) } finally { code = null } } }, enabled = !busy) { Text(if (busy) "Menunggu persetujuan" else "Hubungkan YouTube") }
                }
                Media.TIKTOK -> {
                    var api by remember { mutableStateOf(false) }
                    ByLogin(app, Site.TIKTOK, s, webbed(p, secrets), { message = it }, edit)
                    TextButton({ api = !api }) { Text(if (api) "Tutup jalur API" else "Pakai API resmi") }
                    if (api) {
                    Body(
                        "Di developers.tiktok.com pilih Sandbox, tidak perlu Submit for review. Tambahkan Login Kit (Desktop) dan Content Posting API (nyalakan Direct Post), lalu tambahkan akun TikTok-mu di Target users. " +
                            "Alamat http://127.0.0.1:3455/callback/ diisi di Login Kit, bagian Redirect URI, bukan di Web/Desktop URL. Selama aplikasimu belum lolos audit TikTok, pakai privasi \"Draf\" di bawah untuk video publik. \"Pribadi\" hanya jalan bila akun TikTok-nya juga privat.",
                        color = Muted,
                    )
                    secret("Client key", SecretKeys.TT_KEY, false); secret("Client secret", SecretKeys.TT_SECRET)
                    Button({ work { connect("tiktokLogin") } }, enabled = !busy) { Text(if (busy) "Menunggu persetujuan" else "Hubungkan TikTok") }
                    }
                }
                else -> {
                    var api by remember(p) { mutableStateOf(false) }
                    Site.of(p.media)?.let { ByLogin(app, it, s, webbed(p, secrets), { x -> message = x }, edit) }
                    TextButton({ api = !api }) { Text(if (api) "Tutup jalur API" else "Pakai API resmi") }
                    if (api) {
                    var token by remember { mutableStateOf("") }
                    var pages by remember { mutableStateOf<List<MetaPage>>(emptyList()) }
                    Body(
                        "Instagram dan Facebook memakai satu koneksi. Ambil User Access Token dari Graph API Explorer dengan izin pages_show_list, pages_read_engagement, " +
                            "pages_manage_posts, read_insights, instagram_basic, instagram_content_publish, instagram_manage_insights, business_management. Isi App ID dan secret supaya token tidak cepat kedaluwarsa.",
                        color = Muted,
                    )
                    secret("App ID", SecretKeys.META_APP, false); secret("App secret", SecretKeys.META_SECRET)
                    Field("User access token", "", secret = true) { token = it.trim() }
                    Button({ work { pages = AppJson.decodeFromJsonElement(app.core.call("metaPages", args("token" to token))) } }, enabled = !busy && token.isNotEmpty()) { Text("Cari Halaman") }
                    for (page in pages) OutlinedButton({ pages = emptyList(); work { connect("metaUse", args("page" to AppJson.encodeToJsonElement(page), "platform" to p)) } }) { Text(page.name + (page.igName?.let { " dan @$it" } ?: " (tanpa Instagram)")) }
                    secrets[SecretKeys.META_PAGE_NAME]?.let { Note("Halaman dipakai: $it" + (secrets[SecretKeys.META_IG_NAME]?.let { ig -> ", Instagram @$ig" } ?: "")) }
                    }
                }
            }
            message?.let { Body(it) }
            if (connected(p, secrets)) TextButton({ app.core.send("disconnect", args("platform" to p)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Putuskan akun") }
        }
    }
}

/** Akun yang dimasuki pemilik di dalam aplikasi, atau yang diterbitkan pemilik sendiri lewat aplikasi platformnya. */
@Composable
private fun ByLogin(app: StudioApp, site: Site, s: ChannelSettings, signed: Boolean, say: (String) -> Unit, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    var login by remember(site) { mutableStateOf(false) }; val l = site.label
    if (signed) Body(if (s.byApp) "Sudah masuk, tapi videonya kamu terbitkan sendiri lewat aplikasi $l." else "Sudah masuk. Video diunggah, diisi, dan diterbitkan sendiri oleh tim lewat akun ini, tanpa API.")
    else {
        Body("Masuk ke $l di dalam aplikasi, lalu videonya diterbitkan dari akun itu tanpa API.")
        Button({ login = true }) { Text("Login $l") }
    }
    if (signed) OutlinedButton({ login = true }) { Text(if (site == Site.FACEBOOK) "Ganti profil atau Halaman" else "Masuk ulang") }
    Note("Ini bukan jalur resmi $l. $l melarang akses otomatis tanpa izin dan bisa membatasi akun, jadi pakai akun yang siap kamu tanggung risikonya. Bila diminta verifikasi, videonya menunggu dan kamu yang menyelesaikan.")
    if (login) WebWindow(app, site, null) { ok -> login = false; if (ok) say("Login $l tersimpan. Mulai sekarang video terbit sendiri") }
    Toggle("Terbitkan lewat aplikasi $l", if (s.byApp) "Tim menyiapkan video dan caption, kamu menekan terbit di aplikasi $l" else "Nyalakan bila video otomatismu mendapat 0 penonton tapi yang manual ramai", s.byApp) { v -> edit { it.copy(byApp = v) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Direction(s: ChannelSettings, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    Section("Arah konten") {
        Panel {
            Field("Niche", s.niche, lines = 2) { v -> edit { it.copy(niche = v) } }
            Field("Penonton", s.audience) { v -> edit { it.copy(audience = v) } }
            Field("Gaya bicara", s.tone) { v -> edit { it.copy(tone = v) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Schedule(p: Platform, s: ChannelSettings, drafts: Boolean, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    Section("Produksi dan tayang") {
        Panel {
            Body(if (s.postsPerDay == 0) "Hanya saat kamu pesan" else "${s.postsPerDay} video per hari")
            Slider(s.postsPerDay.toFloat(), { v -> edit { it.copy(postsPerDay = v.toInt()) } }, valueRange = 0f..10f, steps = 9)
            if (s.postsPerDay > 3) Note("Film bergaya gambar AI memakai jatah langganan Claude atau ChatGPT. Bila jatahnya habis, sisanya dilanjutkan begitu jatahnya pulih. YouTube juga punya batas unggah harian per channel.")
            Body("Durasi sekitar ${s.seconds} detik")
            Slider(s.seconds.toFloat(), { v -> edit { it.copy(seconds = (v / 5).roundToInt() * 5) } }, valueRange = 15f..p.maxSeconds.toFloat(), steps = (p.maxSeconds - 15) / 5 - 1)
            Note("Paling panjang ${p.maxSeconds} detik di ${p.label}. Makin panjang videonya, makin lama rendernya.")
            Toggle("Tayang otomatis", "Bila dimatikan, setiap video menunggu izinmu dulu", s.autoPublish) { v -> edit { it.copy(autoPublish = v) } }
            Toggle("Langsung tayang begitu selesai", if (s.instant) "Tidak menunggu jam ramai, paling banyak sejumlah target per hari" else "Video yang sudah jadi menunggu jam ramai penontonnya", s.instant) { v -> edit { it.copy(instant = v) } }
            if (p != Platform.INSTAGRAM) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(s.privacy == "public", { edit { it.copy(privacy = "public") } }, { Text("Publik") })
                FilterChip(s.privacy == "private", { edit { it.copy(privacy = "private") } }, { Text(if (p == Platform.FACEBOOK) "Draf" else "Pribadi") })
                if (p == Platform.TIKTOK && drafts) FilterChip(s.privacy == "draft", { edit { it.copy(privacy = "draft") } }, { Text("Draf") })
            }
            if (p == Platform.TIKTOK) Note(when (s.privacy) {
                "draft" -> "Tidak perlu audit. Saat jadwalnya tiba kamu diberi tahu, lalu tinggal menerbitkan dari TikTok. Supaya drafnya masuk sendiri ke kotak masuk TikTok, tambahkan izin video.upload di developers.tiktok.com lalu hubungkan akunnya lagi."
                "private" -> "Lewat API, akun TikTok-nya harus privat selama aplikasimu belum lolos audit."
                else -> "Lewat login di dalam aplikasi, video terbit untuk semua orang tanpa audit. Lewat API, hanya untuk aplikasi yang sudah lolos audit TikTok."
            })
        }
    }
}

@Composable
fun Toggle(title: String, why: String, on: Boolean, change: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Note(why) }
    Switch(on, change)
}

/** Token yang terpakai untuk satu video; null bila belum ada yang tercatat. */
internal fun tokensOf(job: Job): String? = listOfNotNull(
    job.tokens.takeIf { it > 0 }?.let { "${it.compact()} dari langganan" }, job.freeTokens.takeIf { it > 0 }?.let { "${it.compact()} dari AI gratis" },
).takeIf { it.isNotEmpty() }?.joinToString(prefix = "Token terpakai: ")
