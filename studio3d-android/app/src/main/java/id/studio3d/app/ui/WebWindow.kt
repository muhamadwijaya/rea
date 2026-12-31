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
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import id.studio3d.app.core.args
import id.studio3d.app.media.Site
import id.studio3d.app.media.Web
import id.studio3d.app.media.WebPost
import id.studio3d.app.core.Platform
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File

/**
 * Jendela login dan unggah satu platform di dalam aplikasi. Tanpa [job] hanya untuk login. Dengan [job] pemilik menyelesaikan login atau verifikasinya, lalu
 * videonya diisi dan diterbitkan sendiri.
 */
@Composable
fun WebWindow(app: StudioApp, site: Site, job: Job?, onClose: (Boolean) -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var url by remember { mutableStateOf("") }
    var note by remember { mutableStateOf(if (job == null) when (site) {
        Site.TIKTOK -> "Masuk dengan email, nomor telepon, nama pengguna, atau kode QR. Tombol Google dan Facebook biasanya ditolak di jendela aplikasi."
        Site.INSTAGRAM -> "Masuk dengan nama pengguna dan kata sandi Instagram. Kode verifikasinya diisi di halaman ini juga."
        Site.FACEBOOK -> "Masuk ke Facebook. Untuk menerbitkan sebagai Halaman, ketuk foto profil di kanan atas lalu pilih Halamanmu, baru tekan Selesai."
    } else "Menyiapkan video") }
    var ended by remember { mutableStateOf(false) }
    fun finish(ok: Boolean) { if (!ended) { ended = true; CookieManager.getInstance().flush(); onClose(ok) } }

    // Video lain yang tertahan di login atau verifikasi yang sama ikut berangkat.
    suspend fun resume() { runCatching { app.core.call("resume", args("platform" to Platform(site.media))) }; CompanyWorker.runNow(app) }

    var signed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun enter() { app.secrets.put(site.secret to "1"); scope.launch { resume(); finish(true) } }

    LaunchedEffect(web) {
        val v = web ?: return@LaunchedEffect
        if (job == null) {
            v.loadUrl(site.login)
            while (!site.signedIn() || site.owners(v.url ?: "")) delay(1_000)
            // Di Facebook pemilik masih harus memilih profil atau Halaman, jadi ditutupnya dengan tombol Selesai.
            if (site == Site.FACEBOOK) { signed = true; while (true) { delay(1_000); note = if (site.asPage()) "Video akan terbit di Halaman yang sedang kamu pakai. Tekan Selesai." else "Sekarang memakai profil pribadi. Ketuk foto profil di kanan atas, pilih Halamanmu, lalu tekan Selesai. Kalau memang mau di profil, langsung tekan Selesai." } }
            enter(); return@LaunchedEffect
        }
        val p = runCatching { AppJson.decodeFromJsonElement<WebPost>(app.core.call("webPost", args("id" to job.id))) }.getOrElse { note = it.message ?: "Videonya tidak bisa dibuka"; return@LaunchedEffect }
        var pressed = false; v.loadUrl(site.upload)
        while (true) {
            delay(1_000)
            if (site.landed(url) || site.landed(v.url)) { app.core.send("posted", args("id" to job.id)); resume(); finish(true); return@LaunchedEffect }
            if (pressed) continue
            if (!site.ready(v.url ?: "")) { note = "Selesaikan login dulu, lalu halaman unggahnya terbuka."; if (site.signedIn() && !site.owners(v.url ?: "")) v.loadUrl(site.upload).also { delay(8_000) }; continue }
            val (state, why) = Web.state(v)
            when (state) {
                "", "idle" -> if (v.progress == 100) site.fill(v, p)
                "busy" -> note = "Video dan keterangan sedang diisi. Tunggu sebentar."
                "ready" -> {
                    note = "Sudah terisi. Sedang diterbitkan."; app.secrets.put(site.secret to "1")
                    // Dicatat dulu, baru ditekan, supaya video yang mungkin sudah terbit tidak pernah dikirim dua kali.
                    try { app.core.call("pressing", args("id" to job.id)) } catch (e: CancellationException) { throw e } catch (e: Exception) { note = e.message ?: "Belum bisa diterbitkan"; return@LaunchedEffect }
                    pressed = true
                    when (site.press(v).first) {
                        "posted" -> { app.core.send("posted", args("id" to job.id)); resume(); finish(true); return@LaunchedEffect }
                        "untouched" -> { app.core.send("unpressed", args("id" to job.id)); pressed = false; delay(3_000) }
                        else -> note = "${site.label} belum memastikan videonya terbit. Lihat di halaman ini atau di akunmu, jangan terbitkan dua kali."
                    }
                }
                "login", "check" -> { note = "$why. Setelah itu videonya terbit sendiri."; Web.ask(v, "studio3d.again()") }
                else -> note = "$why. Lengkapi di halaman ini, lalu terbitkan. Kalau sudah terbit, tutup jendela ini dan tekan Sudah kuterbitkan."
            }
        }
    }

    Dialog({ finish(false) }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Note(note, Modifier.weight(1f).padding(vertical = 8.dp))
                if (signed) Button({ enter() }) { Text("Selesai") }
                TextButton({ finish(false) }) { Text("Tutup") }
            }
            val video = remember(job?.id) { job?.videoPath?.let(::File) }
            AndroidView({ c ->
                site.view(c, video, { note = "Halaman ${site.label} tertutup sendiri. Tutup jendela ini lalu buka lagi." }) { _, u -> url = u }.also { it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); web = it }
            }, Modifier.weight(1f).fillMaxWidth().background(Color.White), onRelease = { it.stopLoading(); it.destroy() })
        }
    }
}
