package id.studio3d.app.ui

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Channel
import id.studio3d.app.core.Rival
import id.studio3d.app.core.args
import id.studio3d.app.media.Web
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement

/** Meja riset satu channel: ide yang menunggu dibuat, dan akun contoh yang videonya dipelajari tim. */
@Composable
fun IdeaDesk(app: StudioApp?, ch: Channel) = Section("Ide di meja riset") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable(ch.platform) { mutableStateOf("") }
    var fresh by rememberSaveable { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Rival?>(null) }
    Panel {
        Text("Tiru akun yang ramai", style = MaterialTheme.typography.titleMedium)
        Body("Tempel tautan akun YouTube, TikTok, Instagram, atau Facebook. Tim mencari videonya yang tayangannya paling besar, mempelajari polanya, lalu membuat ide versi kita sendiri.", color = Muted)
        key(fresh) { Field("Tautan akun", url) { url = it.trim() } }
        Button({
            scope.launch {
                message = try {
                    val r: Rival = AppJson.decodeFromJsonElement(app!!.core.call("addRival", args("platform" to ch.platform, "url" to url)))
                    url = ""; fresh++; if (r.window) open = r else CompanyWorker.runNow(context); null
                } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Tautannya tidak bisa dipakai" }
            }
        }, enabled = url.isNotEmpty() && ch.settings.enabled) { Text(if (ch.settings.enabled) "Pelajari akun ini" else "Kantor mati") }
        message?.let { Body(it, color = Danger) }
    }
    if (ch.rivals.isNotEmpty()) Frame(300.dp) { for (r in ch.rivals) RivalRow(r, { open = r }, { app?.core?.send("retryRival", args("platform" to ch.platform, "id" to r.id)); CompanyWorker.runNow(context) }) { app?.core?.send("removeRival", args("platform" to ch.platform, "id" to r.id)) } }
    if (ch.ideas.isEmpty()) Panel { Body("Belum ada ide. Tim menulisnya sendiri begitu ada tren baru.", color = Muted) }
    else Frame(360.dp) {
        if (ch.researchedAt > 0) Note("Diriset ${ch.researchedAt.at("d MMM HH.mm")}. Diganti sendiri begitu trennya berubah.", Modifier.padding(horizontal = 8.dp))
        for (i in ch.ideas) Column(Modifier.padding(horizontal = 8.dp)) {
            Text(i.title, style = MaterialTheme.typography.titleMedium); Body(i.whyNow); Note("Potensi menurut tim ${i.potential}. Sumber: ${i.source}")
            TextButton({ app?.core?.send("dropIdea", args("platform" to ch.platform, "title" to i.title)) }, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus ide") }
        }
    }
    val r = open
    if (r != null && app != null) RivalWindow(app, ch, r) { open = null }
}

@Composable
private fun RivalRow(r: Rival, onOpen: () -> Unit, onRetry: () -> Unit, onDrop: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Text(r.name, style = MaterialTheme.typography.titleMedium)
        when {
            r.window -> Note("Halamannya perlu dibuka sebentar supaya jumlah tayangannya terbaca.")
            r.error.isNotEmpty() -> Body(r.error, color = Danger)
            r.learnedAt < r.readAt || r.readAt == 0L -> Note("Sedang dipelajari tim")
        }
        if (r.pattern.isNotEmpty()) Body(r.pattern)
        for (h in r.top.take(3)) Column(Modifier.fillMaxWidth().clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.url))) } }) { Note("${h.views.compact()} tayangan: ${h.title.ifEmpty { "video tanpa judul" }}") }
        if (r.readAt > 0) Note("Dibaca ${r.readAt.at("d MMM HH.mm")}. Rata-rata ${r.usual.compact()} tayangan per video.")
        Row {
            if (r.window) TextButton(onOpen) { Text("Buka halamannya") } else if (r.error.isNotEmpty()) TextButton(onRetry) { Text("Coba lagi") }
            TextButton(onDrop, colors = ButtonDefaults.textButtonColors(contentColor = Danger)) { Text("Hapus akun") }
        }
    }
}

/** Halaman akun contoh di dalam aplikasi. Video dan tayangannya dibaca selama halamannya digulir; login dan verifikasi dikerjakan pemilik. */
@Composable
private fun RivalWindow(app: StudioApp, ch: Channel, r: Rival, onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var rows by remember { mutableStateOf(JsonArray(emptyList())) }
    var note by remember { mutableStateOf("Membuka halaman ${r.name}. Bila diminta login atau verifikasi, selesaikan di sini.") }
    val scope = rememberCoroutineScope()
    suspend fun use() {
        try { app.core.call("rivalPage", args("platform" to ch.platform, "id" to r.id, "rows" to rows)); CookieManager.getInstance().flush(); CompanyWorker.runNow(app); onClose() }
        catch (e: CancellationException) { throw e } catch (e: Exception) { note = e.message ?: "Belum terbaca" }
    }
    LaunchedEffect(web) {
        val v = web ?: return@LaunchedEffect
        val script = withContext(Dispatchers.IO) { app.assets.open("akun.js").use { it.readBytes().decodeToString() } }
        v.loadUrl(r.url); var still = 0
        while (true) {
            delay(1_800)
            // Setelah login pemilik sering mendarat di beranda, bukan di akun yang dituju.
            val got = runCatching { AppJson.parseToJsonElement(AppJson.decodeFromString<String>(Web.ask(v, script))) as JsonArray }.getOrNull() ?: continue
            still = if (got.size > rows.size) 0 else still + 1; if (got.size >= rows.size) rows = got
            if (rows.isNotEmpty()) note = "${rows.size} video terbaca. Masih menggulir halamannya."
            if (rows.size >= 60 || rows.size >= 3 && still >= 5) { use(); return@LaunchedEffect }
        }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Note(note, Modifier.weight(1f).padding(vertical = 8.dp))
                if (rows.isEmpty()) TextButton({ web?.loadUrl(r.url) }) { Text("Ke akunnya") } else TextButton({ scope.launch { use() } }) { Text("Pakai") }
                TextButton(onClose) { Text("Tutup") }
            }
            AndroidView({ c ->
                Web.view(c, null, null, { note = "Halamannya tertutup sendiri. Tutup jendela ini lalu buka lagi." }) { _, _ -> }.also { it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); web = it }
            }, Modifier.weight(1f).fillMaxWidth().background(Color.White), onRelease = { it.stopLoading(); it.destroy() })
        }
    }
}
