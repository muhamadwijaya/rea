package id.studio3d.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import id.studio3d.app.StudioApp
import id.studio3d.app.agents.Gemini
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Job
import id.studio3d.app.core.JobKind
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.Schedule
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import id.studio3d.app.social.DeviceCode
import id.studio3d.app.social.MetaPage
import id.studio3d.app.social.TikTokApi
import id.studio3d.app.social.fullCaption
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZoneId

@Composable
fun ChannelPage(app: StudioApp, p: Platform, state: AppState, working: Map<String, Working>, secrets: Map<String, String>) {
    var tab by rememberSaveable(p) { mutableIntStateOf(0) }
    val ch = state.channel(p)
    fun edit(f: (ChannelSettings) -> ChannelSettings) = app.store.update { it.withChannel(p) { c -> c.copy(settings = f(c.settings)) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(p.color).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.label, color = Color.White, style = MaterialTheme.typography.headlineLarge)
                Text(
                    ch.accountName.ifEmpty { if (connected(p, secrets)) "Akun terhubung" else "Akun belum terhubung" } + if (ch.settings.enabled) ", tim aktif" else ", tim libur",
                    color = Color.White, style = MaterialTheme.typography.titleMedium,
                )
            }
            Switch(
                ch.settings.enabled, { on -> edit { it.copy(enabled = on) }; if (on) CompanyWorker.runNow(app) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Ink, checkedThumbColor = Color.White, uncheckedTrackColor = Color.White, uncheckedThumbColor = Muted, uncheckedBorderColor = Color.White,
                ),
            )
        }
        PrimaryTabRow(tab, containerColor = Color.White, indicator = { TabRowDefaults.PrimaryIndicator(Modifier.tabIndicatorOffset(tab), color = p.color) }) {
            listOf("Kantor", "Konten", "Analitik", "Tim", "Atur").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }, selectedContentColor = Ink, unselectedContentColor = Muted) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            when (tab) {
                0 -> office(p.label, p.color, state.staffOf(p), working, state.jobs.filter { it.platform == p && it.shareTo == null }, state.log.filter { it.platform == p }, state)
                1 -> {
                    item {
                        Section("Produksi", action = { TextButton({ app.company.orderNow(p); CompanyWorker.runNow(app) }) { Text("Buat video sekarang") } }) {
                            if (state.jobs.none { it.platform == p && it.shareTo == null }) Panel { Body("Belum ada video. Tim membuatnya otomatis empat jam sebelum tiap jam tayang.", color = Muted) }
                        }
                    }
                    items(state.jobs.filter { it.platform == p && it.shareTo == null }.sortedByDescending { it.slotAt }, key = { it.id }) { JobCard(app, it) }
                    if (ch.ideas.isNotEmpty()) item {
                        Section("Ide di meja riset") {
                            Panel { for (i in ch.ideas) Column { Text(i.title, style = MaterialTheme.typography.titleMedium); Body(i.whyNow); Note("Potensi menurut tim ${i.potential}. Sumber: ${i.source}") } }
                        }
                    }
                }
                2 -> analytics(state, ch)
                3 -> {
                    item { Section("Tim ${p.label}") { Note("Ketuk Ubah untuk menulis ulang job desk; cara kerja karyawan langsung mengikutinya. Spesialis direkrut dan dilepas otomatis oleh Analis Data mengikuti tren.") } }
                    items(state.staffOf(p), key = { it.id }) { EmployeeCard(app, it, working[it.id]) }
                    item { Section("Riwayat perkembangan") { Panel { if (ch.playbook.history.isEmpty()) Body("Playbook pertama ditulis setelah tiga video punya angka performa.", color = Muted) else ch.playbook.history.forEach { Body(it) } } } }
                }
                else -> { item { Account(app, p, secrets) }; item { Settings(p, ch.settings, ::edit) } }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.analytics(state: AppState, ch: Channel) {
    val mine = state.jobs.filter { it.platform == ch.platform }
    val live = mine.filter { it.stage == Stage.LIVE }
    item {
        Section("Ringkasan") {
            Panel {
                Row {
                    @Composable fun stat(label: String, v: String) = Column(Modifier.weight(1f)) { Text(v, style = MaterialTheme.typography.titleLarge); Note(label) }
                    val s = ch.snapshots.lastOrNull()
                    stat("Tayangan", s?.views?.compact() ?: "-"); stat("Suka", s?.likes?.compact() ?: "-")
                    stat("Pengikut", s?.followers?.compact() ?: "-"); stat("Video", live.size.toString())
                }
                if (ch.metricsAt > 0) Note("Diperbarui ${ch.metricsAt.at("d MMM HH.mm")}. Hanya menghitung video yang dibuat aplikasi ini.")
            }
        }
    }
    item { Section("Tayangan kumulatif") { Panel { if (ch.snapshots.isEmpty()) Body("Belum ada data.", color = Muted) else ViewsLine(ch.snapshots, ch.platform.color) } } }
    item {
        Section("Jam FYP") {
            Panel {
                val hours = Schedule.blend(ch.hours, mine, ZoneId.systemDefault())
                if (hours.isEmpty()) Body("Analis jam belum selesai meriset. Sementara ini dipakai pukul 19.00, 12.00, 17.00.", color = Muted)
                else { HourMap(hours, ch.platform.color); Note(ch.hoursNote) }
            }
        }
    }
    item {
        Section("Video terbaik") {
            Panel {
                if (live.isEmpty()) Body("Belum ada video tayang.", color = Muted)
                for (j in live.sortedByDescending { it.metrics.views }.take(10)) Row {
                    Column(Modifier.weight(1f)) { Body(j.script?.title.orEmpty()); Note("${j.metrics.likes.compact()} suka, ${j.metrics.comments.compact()} komentar, tayang ${j.publishedAt.at("d MMM HH.mm")}") }
                    Text(j.metrics.views.compact(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    item {
        Section("Playbook") {
            Panel {
                if (ch.playbook.version == 0) Body("Aturan yang terbukti berhasil akan ditulis di sini.", color = Muted)
                ch.playbook.rules.forEach { Body("Lakukan: $it") }
                ch.playbook.avoid.forEach { Body("Hindari: $it", color = Danger) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JobCard(app: StudioApp, job: Job) {
    val context = LocalContext.current
    Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        Text(job.script?.title ?: job.idea?.title ?: "Video baru", style = MaterialTheme.typography.titleMedium)
        if (job.stage !in setOf(Stage.LIVE, Stage.FAILED, Stage.SHARE)) StageBar(job)
        Note(if (job.stage == Stage.LIVE) "Tayang ${job.publishedAt.at("d MMM HH.mm")}, ${job.metrics.views.compact()} tayangan" else (if (job.kind == JobKind.SHORT) "" else "${job.kind.label} ${job.shareTo ?: job.platform.label}. ") + if (job.shareTo != null) job.stage.label else "${job.stage.label}, slot ${job.slotAt.at("EEE d MMM HH.mm")}")
        job.error?.let { Body(it, color = Danger) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.stage == Stage.APPROVAL) Button({ app.company.approve(job.id); CompanyWorker.runNow(context) }) { Text("Izinkan tayang") }
            if (job.stage == Stage.FAILED) Button({ app.company.retry(job.id); CompanyWorker.runNow(context) }) { Text("Coba lagi") }
            if (job.videoPath != null) {
                OutlinedButton({ openVideo(context, File(job.videoPath)) }) { Text("Putar") }
                if (job.stage == Stage.SHARE) Button({ shareVideo(context, job) }) { Text("Bagikan ke ${job.shareTo}") }
                else OutlinedButton({ shareVideo(context, job) }) { Text("Bagikan") }
            }
            if (!job.url.isNullOrEmpty()) OutlinedButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(job.url))) }) { Text("Buka di ${job.platform.label}") }
            if (job.stage in setOf(Stage.APPROVAL, Stage.FAILED, Stage.READY, Stage.SHARE)) TextButton({ app.company.discard(job.id) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
        }
    }
}

/** Untuk tempat tanpa API unggah: caption disalin ke papan klip, videonya diserahkan ke aplikasi yang dipilih. */
fun shareVideo(context: Context, job: Job) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(job.videoPath!!))
    val caption = job.script?.fullCaption(2200).orEmpty()
    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Caption", caption))
    android.widget.Toast.makeText(context, "Caption disalin, tinggal tempel", android.widget.Toast.LENGTH_LONG).show()
    val intent = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, caption).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("", uri)
    context.startActivity(Intent.createChooser(intent, "Bagikan video"))
}

fun openVideo(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("", uri)
    context.startActivity(Intent.createChooser(intent, "Putar video"))
}

@Composable
private fun EmployeeCard(app: StudioApp, e: Employee, work: Working?) {
    var editing by remember(e.id) { mutableStateOf(false) }
    Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RobotFace(e.platform?.color ?: Ink, work != null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium)
                Note(e.title)
            }
            TextButton({ editing = !editing }) { Text(if (editing) "Selesai" else "Ubah") }
        }
        work?.let { Body("Sekarang: ${it.task}") }
        if (editing) Field("Job desk", e.jobDesk, lines = 3) { v -> app.store.update { s -> s.copy(staff = s.staff.map { if (it.id == e.id) it.copy(jobDesk = v) else it }) } }
        else Body(e.jobDesk, color = Muted)
        if (e.role == Role.SPECIALIST) Note("Direkrut ${e.hiredAt.at("d MMM")}: ${e.hiredBecause}")
    }
}

@Composable
private fun Account(app: StudioApp, p: Platform, secrets: Map<String, String>) {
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
    suspend fun verify() { val a = app.socials.getValue(p).account(); app.store.update { it.withChannel(p) { c -> c.copy(accountName = a.name) } }; message = "Terhubung sebagai ${a.name}" }

    Section("Akun") {
        Panel {
            when (p) {
                Platform.YOUTUBE -> {
                    var code by remember { mutableStateOf<DeviceCode?>(null) }
                    Body("Buat OAuth Client bertipe \"TVs and Limited Input devices\" di Google Cloud Console dan aktifkan YouTube Data API v3.", color = Muted)
                    secret("Client ID", SecretKeys.YT_ID, false); secret("Client secret", SecretKeys.YT_SECRET)
                    code?.let { Text("Kode: ${it.userCode}", style = MaterialTheme.typography.headlineLarge); OutlinedButton({ open(it.url) }) { Text("Buka halaman Google") } }
                    Button({ work { try { app.youtube.startLogin().let { code = it; app.youtube.awaitLogin(it) }; verify() } finally { code = null } } }, enabled = !busy) { Text(if (busy) "Menunggu persetujuan" else "Hubungkan YouTube") }
                }
                Platform.TIKTOK -> {
                    Body("Buat aplikasi di developers.tiktok.com dengan Login Kit (Desktop) dan Content Posting API (Direct Post). Daftarkan redirect URI: ${TikTokApi.REDIRECT}", color = Muted)
                    secret("Client key", SecretKeys.TT_KEY, false); secret("Client secret", SecretKeys.TT_SECRET)
                    Button({ work { app.tiktok.login(::open); verify() } }, enabled = !busy) { Text(if (busy) "Menunggu persetujuan" else "Hubungkan TikTok") }
                }
                else -> {
                    var token by remember { mutableStateOf("") }
                    var pages by remember { mutableStateOf<List<MetaPage>>(emptyList()) }
                    Body(
                        "Instagram dan Facebook memakai satu koneksi. Ambil User Access Token dari Graph API Explorer dengan izin pages_show_list, pages_read_engagement, " +
                            "pages_manage_posts, read_insights, instagram_basic, instagram_content_publish, instagram_manage_insights. Isi App ID dan secret supaya token tidak cepat kedaluwarsa.",
                        color = Muted,
                    )
                    secret("App ID", SecretKeys.META_APP, false); secret("App secret", SecretKeys.META_SECRET)
                    Field("User access token", "", secret = true) { token = it.trim() }
                    Button({ work { pages = app.meta.pages(token); if (pages.isEmpty()) message = "Token ini tidak punya akses ke Halaman mana pun" } }, enabled = !busy && token.isNotEmpty()) { Text("Cari Halaman") }
                    for (page in pages) OutlinedButton({ app.meta.use(page); pages = emptyList(); work { verify() } }) { Text(page.name + (page.igName?.let { " dan @$it" } ?: " (tanpa Instagram)")) }
                    secrets[SecretKeys.META_PAGE_NAME]?.let { Note("Halaman dipakai: $it" + (secrets[SecretKeys.META_IG_NAME]?.let { ig -> ", Instagram @$ig" } ?: "")) }
                }
            }
            message?.let { Body(it) }
            if (connected(p, secrets)) TextButton({
                when (p) {
                    Platform.YOUTUBE -> app.secrets.put(SecretKeys.YT_REFRESH to null)
                    Platform.TIKTOK -> app.secrets.put(SecretKeys.TT_REFRESH to null)
                    else -> app.secrets.put(SecretKeys.META_PAGE to null, SecretKeys.META_PAGE_TOKEN to null, SecretKeys.META_PAGE_NAME to null, SecretKeys.META_IG to null, SecretKeys.META_IG_NAME to null)
                }
                app.store.update { it.withChannel(p) { c -> c.copy(accountName = "") } }
            }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Putuskan akun") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Settings(p: Platform, s: ChannelSettings, edit: ((ChannelSettings) -> ChannelSettings) -> Any) {
    Section("Arah konten") {
        Panel {
            Field("Niche", s.niche, lines = 2) { v -> edit { it.copy(niche = v) } }
            Field("Penonton", s.audience) { v -> edit { it.copy(audience = v) } }
            Field("Gaya bicara", s.tone) { v -> edit { it.copy(tone = v) } }
        }
    }
    Section("Produksi dan tayang") {
        Panel {
            Body("${s.postsPerDay} video per hari")
            Slider(s.postsPerDay.toFloat(), { v -> edit { it.copy(postsPerDay = v.toInt()) } }, valueRange = 1f..5f, steps = 3)
            Body("Durasi sekitar ${s.seconds} detik")
            Slider(s.seconds.toFloat(), { v -> edit { it.copy(seconds = v.toInt() / 5 * 5) } }, valueRange = 15f..p.maxSeconds.toFloat(), steps = 8)
            Body("Suara maskot")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((name, kind) in Gemini.VOICES) FilterChip(s.voice == name, { edit { it.copy(voice = name) } }, { Text("$name, $kind") })
            }
            Toggle("Tayang otomatis", "Bila dimatikan, setiap video menunggu izinmu dulu", s.autoPublish) { v -> edit { it.copy(autoPublish = v) } }
            if (p != Platform.INSTAGRAM) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(s.privacy == "public", { edit { it.copy(privacy = "public") } }, { Text("Publik") })
                FilterChip(s.privacy == "private", { edit { it.copy(privacy = "private") } }, { Text(if (p == Platform.FACEBOOK) "Draf" else "Pribadi") })
            }
        }
    }
}

@Composable
fun Toggle(title: String, why: String, on: Boolean, change: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Note(why) }
    Switch(on, change)
}
