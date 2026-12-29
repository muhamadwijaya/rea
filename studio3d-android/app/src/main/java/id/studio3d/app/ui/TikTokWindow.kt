package id.studio3d.app.ui

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.studio3d.app.StudioApp
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Job
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.args
import id.studio3d.app.media.TikTok
import id.studio3d.app.media.WebPost
import id.studio3d.app.core.Platform
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File

/**
 * Jendela TikTok di dalam aplikasi. Tanpa [job] hanya untuk login. Dengan [job] pemilik menyelesaikan login atau verifikasinya, lalu
 * videonya diisi dan diterbitkan sendiri.
 */
@Composable
fun TikTokWindow(app: StudioApp, job: Job?, onClose: (Boolean) -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var url by remember { mutableStateOf("") }
    var note by remember { mutableStateOf(if (job == null) "Masuk dengan email, nomor telepon, nama pengguna, atau kode QR. Tombol Google dan Facebook biasanya ditolak di jendela aplikasi." else "Menyiapkan video") }
    var ended by remember { mutableStateOf(false) }
    fun finish(ok: Boolean) { if (!ended) { ended = true; CookieManager.getInstance().flush(); onClose(ok) } }

    // Video lain yang tertahan di login atau verifikasi yang sama ikut berangkat.
    suspend fun resume() { runCatching { app.core.call("resume", args("platform" to Platform.TIKTOK)) }; CompanyWorker.runNow(app) }

    LaunchedEffect(web) {
        val v = web ?: return@LaunchedEffect
        if (job == null) {
            v.loadUrl(TikTok.LOGIN)
            while (!TikTok.signedIn()) delay(1_000)
            app.secrets.put(SecretKeys.TT_WEB to "1"); resume(); finish(true); return@LaunchedEffect
        }
        val p = runCatching { AppJson.decodeFromJsonElement<WebPost>(app.core.call("webPost", args("id" to job.id))) }.getOrElse { note = it.message ?: "Videonya tidak bisa dibuka"; return@LaunchedEffect }
        var pressed = false; v.loadUrl(TikTok.UPLOAD)
        while (true) {
            delay(1_000)
            if (TikTok.landed(url) || TikTok.landed(v.url)) { app.core.send("posted", args("id" to job.id)); resume(); finish(true); return@LaunchedEffect }
            if (pressed) continue
            if (!(v.url ?: "").contains("/tiktokstudio/upload")) { note = "Selesaikan login dulu, lalu halaman unggahnya terbuka."; if (TikTok.signedIn() && (v.url ?: "").contains("/login").not()) v.loadUrl(TikTok.UPLOAD).also { delay(8_000) }; continue }
            val (state, why) = TikTok.state(v)
            when (state) {
                "", "idle" -> if (v.progress == 100) TikTok.fill(v, p)
                "busy" -> note = "Video dan keterangan sedang diisi. Tunggu sebentar."
                "ready" -> {
                    note = "Sudah terisi. Sedang diterbitkan."; app.secrets.put(SecretKeys.TT_WEB to "1")
                    // Dicatat dulu, baru ditekan, supaya video yang mungkin sudah terbit tidak pernah dikirim dua kali.
                    try { app.core.call("pressing", args("id" to job.id)) } catch (e: CancellationException) { throw e } catch (e: Exception) { note = e.message ?: "Belum bisa diterbitkan"; return@LaunchedEffect }
                    pressed = true
                    when (TikTok.press(v).first) {
                        "posted" -> { app.core.send("posted", args("id" to job.id)); resume(); finish(true); return@LaunchedEffect }
                        "untouched" -> { app.core.send("unpressed", args("id" to job.id)); pressed = false; delay(3_000) }
                        else -> note = "TikTok belum memastikan videonya terbit. Lihat di halaman ini atau di akunmu, jangan tekan Post dua kali."
                    }
                }
                "login", "check" -> { note = "$why. Setelah itu videonya terbit sendiri."; TikTok.ask(v, "studio3d.again()") }
                else -> note = "$why. Lengkapi di halaman ini, lalu tekan Post."
            }
        }
    }

    Dialog({ finish(false) }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Note(note, Modifier.weight(1f).padding(vertical = 8.dp))
                TextButton({ finish(false) }) { Text("Tutup") }
            }
            val video = remember(job?.id) { job?.videoPath?.let(::File) }
            AndroidView({ c ->
                TikTok.view(c, video, { note = "Halaman TikTok tertutup sendiri. Tutup jendela ini lalu buka lagi." }) { _, u -> url = u }.also { it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); web = it }
            }, Modifier.weight(1f).fillMaxWidth().background(Color.White), onRelease = { it.stopLoading(); it.destroy() })
        }
    }
}
