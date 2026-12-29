package id.studio3d.app.media

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import id.studio3d.app.StudioApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import id.studio3d.app.core.AppJson
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/** Yang diisikan ke halaman unggah TikTok. */
@Serializable data class WebPost(val video: String, val caption: String, val privacy: String = "public", val ai: Boolean = true, val ad: Boolean = false)

/**
 * TikTok di dalam aplikasi, memakai akun yang dimasuki pemilik sendiri di jendela ini. Kata sandinya diketik di halaman TikTok dan
 * cookie-nya tetap di WebView. Halamannya diisi dan Post ditekan oleh assets/tiktok.js; hanya verifikasi dan login yang dikembalikan ke pemilik.
 */
object TikTok {
    const val LOGIN = "https://www.tiktok.com/login?lang=en"
    const val UPLOAD = "https://www.tiktok.com/tiktokstudio/upload?from=webapp&lang=en"
    private const val HOME = "https://www.tiktok.com"
    private const val VIDEO = "https://www.tiktok.com/studio3d-video.mp4"

    /** Pengganti jaringan untuk pengujian di build debug. */
    @Volatile internal var stand: ((String) -> WebResourceResponse?)? = null

    /** Hanya ada atau tidaknya yang diperiksa; isinya tidak dibaca ke mana pun. */
    fun signedIn() = runCatching { CookieManager.getInstance().getCookie(HOME).orEmpty().split(';').any { it.trim().startsWith("sessionid=") && it.trim().length > 12 } }.getOrDefault(false)
    fun forget() { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); android.webkit.WebStorage.getInstance().deleteOrigin(HOME) }

    /** WebView untuk TikTok. [video] dilayani hanya ke halaman ini, dan otomatis terpilih saat halamannya meminta berkas. */
    @SuppressLint("SetJavaScriptEnabled")
    fun view(context: Context, video: File?, onDead: () -> Unit = {}, onPage: (WebView, String) -> Unit) = WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = true; useWideViewPort = true; loadWithOverviewMode = true
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false; mediaPlaybackRequiresUserGesture = true
            // Halaman unggah hanya ada di versi desktop, sama seperti pilihan "Situs desktop" di Chrome.
            val chrome = Regex("Chrome/[\\d.]+").find(WebSettings.getDefaultUserAgent(context))?.value ?: "Chrome/120.0.0.0"
            userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https"
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                if (video != null && r.url.toString() == VIDEO) WebResourceResponse("video/mp4", null, 200, "OK", mapOf("Content-Length" to "${video.length()}", "Cache-Control" to "no-store"), video.inputStream()) else stand?.invoke(r.url.toString())
            override fun onPageFinished(v: WebView, url: String) = onPage(v, url)
            override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) { if (!reload) onPage(v, url) }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { onDead(); return true }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(v: WebView, done: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                done.onReceiveValue(video?.let { arrayOf(FileProvider.getUriForFile(context, "${context.packageName}.files", it)) } ?: emptyArray()); return true
            }
        }
    }

    suspend fun ask(v: WebView, js: String): String = suspendCancellableCoroutine { c -> v.evaluateJavascript(js) { if (c.isActive) c.resume(it ?: "null") } }
    /** Menyiapkan skrip pengisi di halaman yang sekarang terbuka lalu mulai mengisi. Aman dipanggil berulang. */
    suspend fun fill(v: WebView, post: WebPost) {
        val arg = buildJsonObject { put("url", VIDEO); put("caption", post.caption); put("privacy", if (post.privacy == "private") "private" else "public"); put("ai", post.ai); put("ad", post.ad) }
        val script = withContext(Dispatchers.IO) { v.context.assets.open("tiktok.js").use { it.readBytes().decodeToString() } }
        ask(v, script); ask(v, "studio3d.fill($arg)")
    }
    /** Menekan Post satu kali lalu menunggu hasilnya: "posted", "untouched" (pasti belum terbit), atau "unsure". */
    suspend fun press(v: WebView, dead: () -> Boolean = { false }): Pair<String, String> {
        ask(v, "studio3d.press()")
        for (n in 0 until 110) {
            delay(1_000)
            if (landed(v.url)) return "posted" to ""
            if (dead()) break
            val now = state(v); if (now.first in setOf("posted", "untouched", "unsure")) return now
        }
        return "unsure" to ""
    }
    /** Keadaan pengisian dan catatannya. Kosong bila halamannya sudah berganti. */
    suspend fun state(v: WebView): Pair<String, String> = runCatching { JSONObject(ask(v, "window.studio3d ? studio3d.job : null")).let { it.optString("state") to it.optString("note") } }.getOrDefault("" to "")
    fun landed(url: String?) = url != null && Regex("/tiktokstudio/(content|posts)").containsMatchIn(url)
}

/**
 * Penerbitan di balik layar. Halamannya digambar ke layar maya milik aplikasi, jadi bekerja seperti jendela biasa walau aplikasinya
 * sedang tidak dibuka. Dipanggil inti Rust dari utas kerja: "fill" lalu "press".
 */
class TikTokDesk(private val app: StudioApp) {
    private var view: WebView? = null; private var screen: VirtualDisplay? = null; private var window: Presentation? = null; private var paper: ImageReader? = null
    private var dead = false

    fun run(act: String, post: JsonElement, stopped: () -> Boolean): JsonElement = runBlocking {
        val (state, note) = withContext(Dispatchers.Main) {
            try { if (act == "fill") fill(AppJson.decodeFromJsonElement(post), stopped) else press() }
            catch (e: Throwable) { close(); throw e }
        }
        if (state != "ready") withContext(Dispatchers.Main) { close() }
        buildJsonObject { put("state", state); put("note", note) }
    }

    private suspend fun fill(post: WebPost, stopped: () -> Boolean): Pair<String, String> {
        close()
        if (!TikTok.signedIn()) return "login" to "Login TikTok di aplikasi sudah habis. Masuk lagi dari tab TikTok"
        var ready = false; dead = false
        val metrics = app.resources.displayMetrics
        val sheet = ImageReader.newInstance(WIDE, TALL, PixelFormat.RGBA_8888, 2).also { r -> r.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, android.os.Handler(android.os.Looper.getMainLooper())) }
        paper = sheet
        val display = app.getSystemService(DisplayManager::class.java).createVirtualDisplay("tiktok", WIDE, TALL, metrics.densityDpi.coerceAtMost(240), sheet.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        screen = display
        window = object : Presentation(app, display.display) {
            override fun onCreate(s: Bundle?) {
                super.onCreate(s)
                val v = TikTok.view(context, File(post.video), { dead = true }) { _, url -> if (url.contains("/tiktokstudio/upload") || url.contains("/login")) ready = true }
                view = v; setContentView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); v.loadUrl(TikTok.UPLOAD)
            }
        }.apply { show() }
        for (n in 0 until 90) { if (ready || dead) break; delay(1_000) }
        val v = view
        if (!ready || dead || v == null) return "slow" to "Halaman unggah TikTok tidak terbuka"
        TikTok.fill(v, post)
        // Batas waktu tiap langkah ada di skripnya; ini batas terakhir bila halamannya berhenti sama sekali.
        for (n in 0 until 780) {
            delay(1_000)
            if (stopped()) return "stopped" to "Penerbitan dihentikan"
            if (dead) return "slow" to "Halaman TikTok tertutup sendiri"
            val now = TikTok.state(v)
            if (now.first.isEmpty()) TikTok.fill(v, post) else if (now.first !in setOf("busy", "idle")) return now
        }
        return "slow" to "Unggahan ke TikTok tidak selesai"
    }

    private suspend fun press(): Pair<String, String> {
        val v = view?.takeIf { !dead } ?: return "untouched" to "Jendela TikTok tertutup sebelum Post ditekan"
        return TikTok.press(v) { dead }
    }

    private fun close() {
        view?.run { stopLoading(); (parent as? ViewGroup)?.removeView(this); destroy() }; view = null
        runCatching { window?.dismiss() }; window = null; screen?.release(); screen = null; paper?.close(); paper = null
        CookieManager.getInstance().flush()
    }
    private companion object { const val WIDE = 1280; const val TALL = 1600 }
}
