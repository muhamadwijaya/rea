package id.studio3d.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AffiliateStore
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.AppState
import id.studio3d.app.core.args
import kotlinx.serialization.json.encodeToJsonElement
import id.studio3d.app.core.ClipSource
import id.studio3d.app.core.JobKind
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Product
import id.studio3d.app.core.Role
import id.studio3d.app.core.SourceStage
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import id.studio3d.app.work.CompanyWorker
import java.io.File
import java.util.UUID

val ClipperColor = Color(0xFF6A4BD8)

@Composable
fun ClipperPage(app: StudioApp, state: AppState, working: Map<String, Working>) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val clips = state.jobs.filter { it.kind == JobKind.CLIP }
    val offers = state.jobs.filter { it.kind == JobKind.AFFILIATE }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().background(ClipperColor).padding(16.dp)) {
            Text("Clipper", color = Color.White, style = MaterialTheme.typography.headlineLarge)
            Text("${clips.size} klip, ${offers.size} video afiliasi", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        PrimaryTabRow(tab, containerColor = Color.White, indicator = { TabRowDefaults.PrimaryIndicator(Modifier.tabIndicatorOffset(tab), color = ClipperColor) }) {
            listOf("Klip", "Afiliasi", "Hasil", "Kantor").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }, selectedContentColor = Ink, unselectedContentColor = Muted) }
        }
        val crew = state.staff.filter { it.id == "ceo" || it.id == "clipper" || it.id == "affiliate" || it.id == "rebuilder" } + state.staff.filter { it.role == Role.PUBLISHER }
        val room = if (tab == 3) rememberRoom("clipper", null, crew, working, 0x6A4BD8, state) else null
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            when (tab) {
                0 -> {
                    item { NewSource(app, state) }
                    items(state.sources.sortedByDescending { it.createdAt }, key = { it.id }) { SourceCard(app, state, it) }
                    if (clips.isNotEmpty()) item { Section("Klip") {} }
                    items(clips.sortedByDescending { it.createdAt }, key = { it.id }) { JobCard(app, it) }
                }
                1 -> {
                    item { SheetBox(app, state) }
                    links(app, state)
                    item { NewProduct(app, state) }
                    items(state.products.filter { !it.sheet }, key = { it.id }) { ProductCard(app, state, it) }
                    if (offers.isNotEmpty()) item { Section("Video afiliasi") {} }
                    items(offers.sortedByDescending { it.createdAt }, key = { it.id }) { JobCard(app, it) }
                }
                2 -> item { Results(state) }
                else -> {
                    val ids = setOf("clipper", "affiliate", "rebuilder")
                    office(room, "Clipper", crew, working, clips + offers, state.log.filter { it.employeeId in ids }, state, state.company.board) { t -> app.core.company { it.copy(board = t) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Platforms(state: AppState, chosen: Set<Platform>, change: (Set<Platform>) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (p in state.platforms) FilterChip(p in chosen, { change(if (p in chosen) chosen - p else chosen + p) }, { Text(state.called(p)) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewSource(app: StudioApp, state: AppState) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    key(round) {
        var uri by rememberSaveable { mutableStateOf("") }
        var title by rememberSaveable { mutableStateOf("") }
        var more by rememberSaveable { mutableStateOf(false) }
        var credit by rememberSaveable { mutableStateOf("") }
        var rules by rememberSaveable { mutableStateOf("") }
        var rate by rememberSaveable { mutableStateOf("") }
        var product by rememberSaveable { mutableStateOf<String?>(null) }
        var platforms by remember { mutableStateOf(setOf(Platform.TIKTOK, Platform.YOUTUBE)) }
        var count by rememberSaveable { mutableIntStateOf(3) }
        var seconds by rememberSaveable { mutableIntStateOf(35) }
        var crop by rememberSaveable { mutableStateOf(true) }
        var allowed by rememberSaveable { mutableStateOf(false) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
            if (u != null) {
                // Izin permanen supaya tim masih bisa membaca videonya setelah ponsel dinyalakan ulang.
                context.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                uri = u.toString()
                title = context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0).substringBeforeLast('.') else null } ?: "Video"
            }
        }
        val link = uri.startsWith("http")
        Section("Video panjang jadi klip") {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button({ pick.launch(arrayOf("video/*")) }) { Text("Pilih video dari ponsel") }
                }
                if (uri.isNotEmpty() && !link) Body(title)
                else Field("Atau tautan langsung ke berkas video", uri, "Tautan yang berakhir di .mp4. Halaman YouTube atau TikTok tidak bisa dipakai") { uri = it.trim() }
                Body("Tayangkan di")
                Platforms(state, platforms) { platforms = it }
                Body("$count klip")
                Slider(count.toFloat(), { count = it.toInt() }, valueRange = 1f..10f, steps = 8)
                Body("Masing-masing sekitar $seconds detik")
                Slider(seconds.toFloat(), { seconds = it.toInt() / 5 * 5 }, valueRange = 15f..60f, steps = 8)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(crop, { crop = true }, { Text("Penuhi layar") }); FilterChip(!crop, { crop = false }, { Text("Gambar utuh") })
                }
                if (!more) TextButton({ more = true }) { Text("Kredit, aturan kampanye, dan produk") }
                else {
                    Field("Kredit pemilik video", credit, "Ditulis di caption") { credit = it }
                    Field("Aturan kampanye clipper", rules, lines = 2) { rules = it }
                    Field("Bayaran per 1.000 tayangan (Rp)", rate) { rate = it.filter(Char::isDigit) }
                    if (state.products.isNotEmpty()) {
                        Body("Sisipkan tautan afiliasi")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (p in state.products) FilterChip(product == p.id, { product = if (product == p.id) null else p.id }, { Text(p.name) }) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(allowed, { allowed = it }); Body("Video ini milikku, atau aku punya izin memotong dan mengunggahnya") }
                Button({
                    app.core.send("addSource", AppJson.encodeToJsonElement(ClipSource(
                        UUID.randomUUID().toString(), if (link) Uri.parse(uri).lastPathSegment ?: "Video" else title, uri, System.currentTimeMillis(), platforms.toList(), count, seconds, crop,
                        credit.trim(), rules.trim(), rate.toLongOrNull() ?: 0, product, if (link) SourceStage.DOWNLOAD else SourceStage.LISTEN,
                    )))
                    CompanyWorker.runNow(context); round++
                }, enabled = allowed && uri.isNotEmpty() && platforms.isNotEmpty()) { Text("Buat klip") }
            }
        }
    }
}

@Composable
private fun SourceCard(app: StudioApp, state: AppState, s: ClipSource) = Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
    val context = LocalContext.current
    Text(s.title, style = MaterialTheme.typography.titleMedium)
    val made = state.jobs.filter { it.clip?.sourceId == s.id }
    Note(if (s.stage == SourceStage.DONE) "${made.distinctBy { it.clip }.size} klip untuk ${s.platforms.joinToString { it.label }}" else s.stage.label)
    s.error?.let { Body(it, color = Danger) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.stage == SourceStage.FAILED) Button({ app.core.send("retrySource", args("id" to s.id)); CompanyWorker.runNow(context) }) { Text("Coba lagi") }
        TextButton({ app.core.send("removeSource", args("id" to s.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewProduct(app: StudioApp, state: AppState) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    key(round) {
        val id = rememberSaveable { UUID.randomUUID().toString() }
        var name by rememberSaveable { mutableStateOf("") }
        var link by rememberSaveable { mutableStateOf("") }
        var facts by rememberSaveable { mutableStateOf("") }
        var price by rememberSaveable { mutableStateOf("") }
        var photo by rememberSaveable { mutableStateOf<String?>(null) }
        var store by rememberSaveable { mutableStateOf(AffiliateStore.SHOPEE) }
        var platforms by remember { mutableStateOf(setOf(Platform.TIKTOK, Platform.YOUTUBE)) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
            if (u != null) {
                val f = File(app.filesDir, "produk/$id").apply { parentFile?.mkdirs() }
                context.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use(i::copyTo) }
                photo = f.path
            }
        }
        Section("Produk afiliasi") {
            Panel {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (s in AffiliateStore.entries) FilterChip(store == s, { store = s }, { Text(s.label) }) }
                Field("Nama produk", name) { name = it }
                Field("Tautan afiliasi", link, "Salin dari program afiliasi ${store.label}") { link = it.trim() }
                Field("Fakta produk", facts, "Naskah hanya memakai fakta yang kamu tulis di sini", lines = 3) { facts = it }
                Field("Harga (boleh kosong)", price) { price = it }
                OutlinedButton({ pick.launch(arrayOf("image/*")) }) { Text(if (photo == null) "Tambah foto produk" else "Ganti foto produk") }
                Body("Tayangkan di")
                Platforms(state, platforms) { platforms = it }
                Button({
                    app.core.send("addProduct", AppJson.encodeToJsonElement(Product(id, name.trim(), store, link, facts.trim(), price.trim(), photo, platforms.toList())))
                    round++
                }, enabled = name.isNotBlank() && link.startsWith("http") && facts.isNotBlank()) { Text("Simpan produk") }
                Note("Setiap video otomatis diberi keterangan iklan dan tautan afiliasi di caption.")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductCard(app: StudioApp, state: AppState, p: Product) = Panel(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
    val context = LocalContext.current
    Text(p.name, style = MaterialTheme.typography.titleMedium)
    Note("${p.store.label}, ${state.jobs.count { it.productId == p.id }} video, ${state.jobs.filter { it.productId == p.id }.sumOf { it.metrics.views }.compact()} tayangan")
    Toggle("Satu video per hari", "Untuk ${p.platforms.joinToString { it.label }.ifEmpty { "belum ada platform" }}", p.daily) { v ->
        app.core.send("daily", args("id" to p.id, "on" to v)) { s -> s.copy(products = s.products.map { if (it.id == p.id) it.copy(daily = v) else it }) }
        if (v) CompanyWorker.runNow(context)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (p.platforms.isNotEmpty()) Button({ app.core.send("affiliate", args("id" to p.id)); CompanyWorker.runNow(context) }) { Text("Buat video") }
        OutlinedButton({ app.core.send("affiliate", args("id" to p.id, "shareTo" to "Shopee Video")); CompanyWorker.runNow(context) }) { Text("Untuk Shopee Video") }
        TextButton({ app.core.send("removeProduct", args("id" to p.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus") }
    }
}

@Composable
private fun Results(state: AppState) {
    val live = state.jobs.filter { it.kind != JobKind.SHORT && it.stage == Stage.LIVE }
    Section("Ringkasan") {
        Panel {
            Row {
                @Composable fun stat(label: String, v: String) = Column(Modifier.weight(1f)) { Text(v, style = MaterialTheme.typography.titleLarge); Note(label) }
                stat("Tayangan klip", live.filter { it.kind == JobKind.CLIP }.sumOf { it.metrics.views }.compact())
                stat("Tayangan afiliasi", live.filter { it.kind == JobKind.AFFILIATE }.sumOf { it.metrics.views }.compact())
                stat("Video tayang", live.size.toString())
            }
            Note("Komisi penjualan hanya terlihat di aplikasi afiliasi masing-masing marketplace.")
        }
    }
    val paid = state.sources.filter { it.ratePerMille > 0 }
    if (paid.isNotEmpty()) Section("Perkiraan bayaran kampanye") {
        Panel {
            for (s in paid) Row {
                val views = live.filter { it.clip?.sourceId == s.id }.sumOf { it.metrics.views }
                Column(Modifier.weight(1f)) { Body(s.title); Note("${views.compact()} tayangan x Rp${s.ratePerMille.compact()} per 1.000") }
                Text("Rp${(views * s.ratePerMille / 1000).compact()}", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    Section("Video terbaik") {
        Panel {
            if (live.isEmpty()) Body("Angka muncul setelah klip atau video afiliasi pertama tayang.", color = Muted)
            for (j in live.sortedByDescending { it.metrics.views }.take(10)) Row {
                Column(Modifier.weight(1f)) { Body(j.script?.title.orEmpty()); Note("${j.kind.label}, ${j.platform.label}") }
                Text(j.metrics.views.compact(), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
