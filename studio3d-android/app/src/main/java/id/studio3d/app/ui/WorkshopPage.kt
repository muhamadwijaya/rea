package id.studio3d.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewAssetLoader
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Mate
import id.studio3d.app.core.Need
import id.studio3d.app.core.Shop
import id.studio3d.app.core.Tool
import id.studio3d.app.core.args
import id.studio3d.app.work.WorkshopWorker
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkshopPage(app: StudioApp, state: AppState, onBack: () -> Unit, onOpenModel: (String) -> Unit) {
    val shop by app.core.shop.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun ask(n: Need) = WorkshopWorker.run(app, n)
    // Halaman masuk dibuka otomatis satu kali; tombolnya tetap ada bila tertutup.
    LaunchedEffect(shop.loginPage) { if (shop.loginCode == null) shop.loginPage?.let { openPage(context, it) } }
    Page(rememberPlan("bengkel"), emptyList(), 0, {}, { Column {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
            Text("Bengkel 3D", style = MaterialTheme.typography.titleLarge)
        }
        Body(
            "Tempat kerja Claude dan regu AI gratis di ponsel ini, tetap jalan saat aplikasi ditutup. Semuanya memakai login atau tanpa akun, bukan kunci API berbayar.",
            Modifier.padding(horizontal = 16.dp), color = Muted,
        )
        shop.error?.let { Panel(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) { Body(it, color = Danger) } }
    } }) {
        card("pasang", "Pasang") {
            Section("1. Pasang") { Panel { Install(shop, { ask(Need.INSTALL) }, { ask(Need.UPDATE) }, { WorkshopWorker.cancel(app) }) } }
        }
        card("claude", "Masuk ke Claude") {
            Section("2. Masuk ke Claude") {
                Panel {
                    when {
                        shop.waiting("Claude") -> Entering(app, shop, "Setujui di peramban. Setelah itu halaman ini berubah sendiri.", "Hanya bila peramban menampilkan kode untuk disalin")
                        shop.loggedIn == true -> {
                            Body("Sudah masuk. Pemakaian mengurangi jatah langganan Claude-mu, sama seperti memakai Claude Code di komputer.")
                            TextButton({ app.core.send("logOut") }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Keluar dari akun Claude") }
                        }
                        else -> {
                            Body("Halaman masuk resmi Anthropic terbuka di peramban. Aplikasi ini tidak melihat atau menyimpan kata sandi maupun token akunmu; Claude Code menyimpannya sendiri.")
                            Note("Perlu langganan Claude Pro atau Max. Akun Claude gratis tidak mendapat Claude Code dan Opus; tanpa langganan, tim bekerja dengan regu AI gratis di langkah 4.")
                            Button({ ask(Need.LOGIN) }, enabled = shop.installed && shop.doing == null) { Text("Masuk ke Claude") }
                        }
                    }
                }
            }
        }
        card("chatgpt", "ChatGPT Plus") {
            Section("3. ChatGPT Plus") { ChatGpt(app, state, shop) }
        }
        card("gratis", "Regu AI gratis") {
            Section("4. Regu AI gratis") {
                Panel {
                    Text("DeepSeek", style = MaterialTheme.typography.titleMedium)
                    Body("DeepSeek V4.1 Flash lewat OpenCode, gratis tanpa akun dan tanpa kunci. Qwen ikut dipakai otomatis bila OpenCode menggratiskannya.")
                    if (shop.openCode) Body("Terpasang. ${state.ai.crew["OpenCode"].work()}")
                    else Button({ ask(Need.OPENCODE) }, enabled = shop.installed && shop.doing == null) { Text("Pasang DeepSeek (sekitar 220 MB)") }
                    Note("Jatahnya dihitung per jaringan internet dan bisa berubah sewaktu-waktu. Tugas pada model gratis selain DeepSeek boleh dipakai pembuatnya untuk melatih model.")
                }
                Panel {
                    Text("Google Antigravity", style = MaterialTheme.typography.titleMedium)
                    Body("Gemini lewat program resmi Google. Masuk dengan akun Google biasa; jatah gratisnya diperbarui tiap minggu.")
                    when {
                        !shop.antigravity -> Button({ ask(Need.ANTIGRAVITY) }, enabled = shop.installed && shop.doing == null) { Text("Pasang Antigravity (sekitar 380 MB)") }
                        shop.waiting("Google") -> Entering(app, shop, "Masuk di peramban, lalu salin kode yang ditampilkan Google dan tempel di sini.", "Tempel kode dari halaman Google")
                        shop.googleIn == true -> {
                            Body("Sudah masuk. ${state.ai.crew["Antigravity"].work()}")
                            TextButton({ app.core.send("googleOut") }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Keluar dari akun Google") }
                        }
                        else -> Button({ ask(Need.GOOGLE) }, enabled = shop.doing == null) { Text("Masuk dengan Google") }
                    }
                }
                if (!shop.installed) Note("Pasang bengkel di langkah 1 dulu.", Modifier.padding(horizontal = 16.dp))
            }
        }
        card("cara", "Cara Claude dan ChatGPT bekerja") {
            Section("Cara Claude dan ChatGPT bekerja") {
                Panel {
                    Body("Alat membuat benda 3D")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (t in Tool.entries) FilterChip(state.company.tool == t, { app.core.company { it.copy(tool = t) } }, { Text(t.label) })
                    }
                    Note(if (state.company.tool == Tool.BLENDER) "Bentuk halus dan bisa bergerak. Dipakai SolidCraft bila Blender belum terpasang." else "Bentuk padat yang bisa diubah lagi di SolidCraft Web.")
                    Body("Model Claude")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((id, name) in claudeModels) {
                            FilterChip(state.company.claudeModel == id, { app.core.company { it.copy(claudeModel = id) } }, { Text(name) })
                        }
                    }
                    Toggle("Riset web dengan Claude atau ChatGPT", "Tren dan jam tayang dicari langsung di web. Bila mati, tim memakai data tren saja", state.company.claudeResearch) { v -> app.core.company { it.copy(claudeResearch = v) } }
                    Note("Benda dicari dulu di gudang model gratis; Claude atau ChatGPT hanya membuat yang tidak ada di sana, paling banyak dua per video.")
                }
            }
        }
        card("solidcraft", "SolidCraft Web") {
            Section("SolidCraft Web") {
                Panel {
                    Body("Buka dan ubah model buatan tim di dalam aplikasi, tanpa internet setelah diunduh.")
                    if (shop.web) Button({ onOpenModel("") }) { Text("Buka SolidCraft") }
                    else Button({ ask(Need.WEB) }, enabled = shop.doing == null) { Text("Unduh (120 MB)") }
                    Note("Butuh memori besar; ponsel dengan RAM di bawah 6 GB bisa menutup halamannya.")
                }
            }
        }
        val models = state.jobs.sortedByDescending { it.createdAt }.flatMap { j -> j.models.values.map { j to File(it) } }.filter { it.second.exists() }.take(12)
        card("model", "Model terbaru") {
            Section("Model terbaru") {
                if (models.isEmpty()) Panel { Body("Benda 3D untuk videomu akan muncul di sini.", color = Muted) }
                for ((job, file) in models) Panel {
                    val picture = remember(file.path) { listOf(".png", ".webp").firstNotNullOfOrNull { BitmapFactory.decodeFile(file.path.removeSuffix(".glb") + it) }?.asImageBitmap() }
                    picture?.let { Image(it, null, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) }
                    // Kunci mulai seribu adalah benda tambahan di adegan yang sama; lihat slot() di core/src/model.rs.
                    val shot = job.models.entries.first { it.value == file.path }.key
                    val scene = job.storyboard?.shots?.getOrNull(shot % EXTRA)
                    Text((if (shot < EXTRA) scene?.hero else scene?.extras?.getOrNull(shot / EXTRA - 1)?.hero).orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Note("Untuk \"${job.script?.title}\"" + job.credits[shot]?.let { ". Model: $it" }.orEmpty())
                    if (shop.web && File(file.path.removeSuffix(".glb") + ".sc").exists()) OutlinedButton({ onOpenModel("${job.id}/${file.nameWithoutExtension}.sc") }) { Text("Buka di SolidCraft") }
                }
            }
        }
        card("tentang", "Hapus bengkel dan lisensi") {
            Column {
                if (shop.installed) TextButton({ app.core.send("removeWorkshop") }, Modifier.padding(16.dp), enabled = shop.doing == null, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus bengkel dan kosongkan ruang") }
                Note("Memakai Claude Code (Anthropic), Codex (OpenAI, Apache-2.0), OpenCode (MIT), Antigravity (Google), Blender (GPL), SolidCraft (MIT/Apache-2.0), Ubuntu Base, dan PRoot (GPL-2.0). Aplikasi ini tidak berafiliasi dengan pembuatnya.", Modifier.padding(16.dp))
            }
        }
    }
}

private fun Shop.waiting(whose: String) = doing?.let { it.startsWith("Menunggu") && whose in it } == true

private fun Mate?.work() = when {
    this == null -> "Belum ada tugas."
    restUntil > System.currentTimeMillis() -> "Istirahat sampai ${restUntil.at("d MMM HH.mm")}: $note"
    else -> "Hari ini $calls tugas" + if (model.isEmpty()) "." else ", terakhir dengan $model."
}

/** Langganan ChatGPT pemilik lewat Codex: pasang, masuk, dan perannya di samping Claude. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatGpt(app: StudioApp, state: AppState, shop: Shop) {
    Panel {
        when {
            !shop.codex -> {
                Body("Pengganti saat Claude bermasalah atau jatahnya habis. Memakai langganan ChatGPT-mu lewat Codex, program resmi OpenAI, tanpa API.")
                Button({ WorkshopWorker.run(app, Need.CODEX) }, enabled = shop.installed && shop.doing == null) { Text("Pasang ChatGPT (sekitar 165 MB)") }
            }
            shop.waiting("ChatGPT") -> CodeEntry(app, shop)
            shop.gptIn == true -> {
                Body("Sudah masuk. ${state.ai.crew["ChatGPT"].work()}")
                TextButton({ app.core.send("gptOut") }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Keluar dari akun ChatGPT") }
            }
            else -> {
                Body("Sebelum masuk, nyalakan izin login dengan kode perangkat (device code) untuk Codex di ChatGPT: Settings, Security. Aplikasi ini tidak melihat kata sandi maupun token akunmu.")
                Button({ WorkshopWorker.run(app, Need.CHATGPT) }, enabled = shop.doing == null) { Text("Masuk ke ChatGPT") }
            }
        }
        if (shop.codex) {
            Body("Yang didahulukan")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((first, name) in listOf(false to "Claude dulu", true to "ChatGPT dulu")) FilterChip(state.company.gptFirst == first, { app.core.company { it.copy(gptFirst = first) } }, { Text(name) })
            }
            Note("Yang satu lagi mengambil alih otomatis bila yang didahulukan gagal, habis jatah, atau belum masuk.")
            Body("Model ChatGPT")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((id, why) in gptModels + ("" to "Dipilihkan Codex")) {
                    FilterChip(state.company.gptModel == id, { app.core.company { it.copy(gptModel = id) } }, { Text(why) })
                }
            }
            Note("Jatahnya sama dengan jatah Codex di langganan ChatGPT-mu, dihitung per 5 jam. Bila akunmu punya kredit Codex berbayar, kredit itu bisa terpakai setelah jatahnya habis.")
        }
    }
}

/** Codex memberi kode yang diketik pemilik di halaman OpenAI, kebalikan dari [Entering]. */
@Composable
private fun CodeEntry(app: StudioApp, shop: Shop) {
    val context = LocalContext.current
    val code = shop.loginCode; val page = shop.loginPage
    if (code == null || page == null) Body("Meminta kode masuk dari OpenAI")
    else {
        Body("Salin kode ini, buka halaman masuk, lalu tempel kodenya di sana. Berlaku 15 menit.")
        Text(code, style = MaterialTheme.typography.headlineLarge)
        Button({
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Kode ChatGPT", code))
            openPage(context, page)
        }) { Text("Salin kode dan buka halaman") }
        Note("Pastikan alamat halamannya auth.openai.com. Jangan berikan kode ini kepada siapa pun. Setelah disetujui, halaman ini berubah sendiri.")
    }
    TextButton({ WorkshopWorker.cancel(app) }) { Text("Batal") }
}

@Composable
private fun Entering(app: StudioApp, shop: Shop, how: String, hint: String) {
    val context = LocalContext.current
    Body(how)
    shop.loginPage?.let { page -> Button({ openPage(context, page) }) { Text("Buka halaman masuk") } }
    var code by remember { mutableStateOf("") }
    Field("Kode dari peramban", "", hint) { code = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ app.core.send("pasteCode", args("code" to code)) }, enabled = code.isNotBlank()) { Text("Kirim kode") }
        TextButton({ WorkshopWorker.cancel(app) }) { Text("Batal") }
    }
}

@Composable
private fun Install(shop: Shop, install: () -> Unit, update: () -> Unit, cancel: () -> Unit) {
    val waiting = shop.doing?.startsWith("Menunggu") == true
    if (shop.doing != null && !waiting) {
        Body("${shop.doing}${if (shop.percent in 1..99) " ${shop.percent}%" else ""}")
        LinearProgressIndicator({ shop.percent / 100f }, Modifier.fillMaxWidth())
        Note("Boleh pindah aplikasi. Unduhan yang terputus dilanjutkan, bukan diulang.")
        TextButton(cancel) { Text("Hentikan") }
    } else if (shop.installed) {
        Body("Terpasang. Claude Code ${shop.version}, SolidCraft 0.72.0${if (shop.blender) ", Blender 4.0" else ""}.")
        if (!shop.blender) { Body("Blender belum ada di bengkel ini."); Button(install) { Text("Tambah Blender") } }
        OutlinedButton(update, enabled = shop.doing == null) { Text("Perbarui Claude Code") }
    } else {
        Body("Mengunduh sekitar 500 MB dan memakai ruang sekitar 2 GB. Sebaiknya memakai Wi-Fi.")
        Button(install) { Text("Pasang bengkel") }
    }
}

private fun openPage(context: android.content.Context, url: String) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private const val HOST = "appassets.androidplatform.net"

/** SolidCraft versi web, dilayani dari penyimpanan ponsel. [model] adalah jalur relatif desain di folder kerja bengkel. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ModelEditor(app: StudioApp, model: String, onBack: () -> Unit) = Column(Modifier.fillMaxSize()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
        Text("SolidCraft", style = MaterialTheme.typography.titleLarge)
    }
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
        fun files(root: File) = WebViewAssetLoader.PathHandler { path ->
            val f = File(root, path.ifEmpty { "index.html" })
            if (!f.canonicalPath.startsWith(root.canonicalPath + "/") || !f.isFile) WebResourceResponse(null, null, 404, "Tidak ada", emptyMap(), null)
            else {
                val type = when (f.extension) { "js" -> "text/javascript"; "wasm" -> "application/wasm"; "webmanifest" -> "application/manifest+json"; else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream" }
                WebResourceResponse(type, if (type.startsWith("text/")) "utf-8" else null, 200, "OK", mapOf("Content-Length" to f.length().toString()), f.inputStream())
            }
        }
        val loader = WebViewAssetLoader.Builder().setDomain(HOST).addPathHandler("/kerja/", files(app.models)).addPathHandler("/", files(File(app.filesDir, "bengkel/web"))).build()
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest) = loader.shouldInterceptRequest(request.url)
        })
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = loader.shouldInterceptRequest(request.url)
                // Tautan keluar dibuka di peramban, bukan di dalam editor.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.host == HOST) return false
                    if (request.isForMainFrame) openPage(context, request.url.toString())
                    return true
                }
                // Tanpa ini, halaman yang kehabisan memori ikut menutup seluruh aplikasi.
                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    android.widget.Toast.makeText(context, "SolidCraft Web kehabisan memori di ponsel ini", android.widget.Toast.LENGTH_LONG).show()
                    onBack()
                    return true
                }
            }
            loadUrl("https://$HOST/?embed=editor" + if (model.isEmpty()) "" else "&open=/kerja/$model")
        }
    }, onRelease = { it.destroy() })
}

private const val EXTRA = 1000
