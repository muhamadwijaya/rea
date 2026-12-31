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
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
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
import id.studio3d.app.core.Media
import id.studio3d.app.core.SecretKeys
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/** Yang diisikan ke halaman unggah. */
@Serializable data class WebPost(val video: String, val caption: String, val privacy: String = "public", val ai: Boolean = true, val ad: Boolean = false)

/**
 * Halaman unggah satu platform di dalam aplikasi, memakai akun yang dimasuki pemilik sendiri di jendela ini. Kata sandinya diketik di
 * halaman platformnya dan cookie-nya tetap di WebView. Halamannya diisi dan tombol terbitnya ditekan oleh assets/web.js dan skrip
 * platformnya; hanya verifikasi dan login yang dikembalikan ke pemilik.
 */
enum class Site(val media: Media, val secret: String, val home: String, val login: String, val upload: String, private val cookie: String, private val domain: String, private val script: String) {
    TIKTOK(Media.TIKTOK, SecretKeys.TT_WEB, "https://www.tiktok.com", "https://www.tiktok.com/login?lang=en", "https://www.tiktok.com/tiktokstudio/upload?from=webapp&lang=en", "sessionid", ".tiktok.com", "tiktok.js"),
    INSTAGRAM(Media.INSTAGRAM, SecretKeys.IG_WEB, "https://www.instagram.com", "https://www.instagram.com/accounts/login/?hl=en", "https://www.instagram.com/?hl=en", "sessionid", ".instagram.com", "instagram.js"),
    FACEBOOK(Media.FACEBOOK, SecretKeys.FB_WEB, "https://www.facebook.com", "https://www.facebook.com/login/", "https://www.facebook.com/reels/create/", "c_user", ".facebook.com", "facebook.js");

    val label get() = media.label
    private val video get() = "$home/studio3d-video.mp4"

    private fun cookies() = runCatching { CookieManager.getInstance().getCookie(home).orEmpty().split(';').map { it.trim() } }.getOrDefault(emptyList())
    /** Hanya ada atau tidaknya yang diperiksa; isinya tidak dibaca ke mana pun. */
    fun signedIn() = cookies().any { it.startsWith("$cookie=") && it.length > cookie.length + 3 }
    /** Facebook: pemilik sedang memakai Halaman, bukan profil pribadinya. */
    fun asPage() = cookies().any { it.startsWith("i_user=") && it.length > 9 }
    /** Hanya login platform ini yang dilupakan; yang lain tetap masuk. */
    fun forget() {
        val jar = CookieManager.getInstance()
        for (name in cookies().map { it.substringBefore('=') }) for (where in listOf("; Domain=$domain", "; Domain=www$domain", "")) jar.setCookie(home, "$name=; Max-Age=0; Path=/; Secure$where")
        jar.flush(); android.webkit.WebStorage.getInstance().deleteOrigin(home)
    }
    /** Alamat tempat videonya bisa diisikan. */
    fun ready(url: String) = when (this) {
        TIKTOK -> url.contains("/tiktokstudio/upload")
        INSTAGRAM -> url.startsWith(home) && listOf("/accounts/", "/challenge", "/auth_platform").none { it in url }
        FACEBOOK -> url.contains("/reels/create")
    }
    /** Halaman yang hanya bisa diselesaikan pemilik. */
    fun owners(url: String) = listOf("/login", "/challenge", "/checkpoint", "/two_step", "/two_factor", "/auth_platform").any { it in url }
    /** Halamannya sudah berpindah ke daftar video yang terbit. */
    fun landed(url: String?) = this == TIKTOK && url != null && Regex("/tiktokstudio/(content|posts)").containsMatchIn(url)

    fun view(context: Context, video: File?, onDead: () -> Unit = {}, onPage: (WebView, String) -> Unit) = Web.view(context, video, video?.let { this.video }, onDead, onPage)

    /** Menyiapkan skrip pengisi di halaman yang sekarang terbuka lalu mulai mengisi. Aman dipanggil berulang. */
    suspend fun fill(v: WebView, post: WebPost) {
        val arg = buildJsonObject { put("url", video); put("caption", post.caption); put("privacy", if (post.privacy == "private") "private" else "public"); put("ai", post.ai); put("ad", post.ad) }
        val source = withContext(Dispatchers.IO) { listOf("web.js", script).joinToString("\n") { n -> v.context.assets.open(n).use { it.readBytes().decodeToString() } } }
        Web.ask(v, source); Web.ask(v, "studio3d.fill($arg)")
    }
    /** Menekan tombol terbit satu kali lalu menunggu hasilnya: "posted", "untouched" (pasti belum terbit), atau "unsure". */
    suspend fun press(v: WebView, dead: () -> Boolean = { false }): Pair<String, String> {
        Web.ask(v, "studio3d.press()")
        for (n in 0 until 110) {
            delay(1_000)
            if (landed(v.url)) return "posted" to ""
            if (dead()) break
            val now = Web.state(v); if (now.first in setOf("posted", "untouched", "unsure")) return now
        }
        return "unsure" to ""
    }

    companion object { fun of(m: Media) = entries.firstOrNull { it.media == m } }
}

/** WebView dengan ciri peramban desktop, sama seperti pilihan "Situs desktop" di Chrome: halaman unggahnya hanya ada di versi itu. */
object Web {
    /** Pengganti jaringan untuk pengujian di build debug. */
    @Volatile internal var stand: ((String) -> WebResourceResponse?)? = null

    /** [video] dilayani hanya di alamat [at] milik halaman ini, dan otomatis terpilih saat halamannya meminta berkas. */
    @SuppressLint("SetJavaScriptEnabled")
    fun view(context: Context, video: File?, at: String?, onDead: () -> Unit = {}, onPage: (WebView, String) -> Unit) = WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = true; useWideViewPort = true; loadWithOverviewMode = true
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false; mediaPlaybackRequiresUserGesture = true
            val chrome = Regex("Chrome/[\\d.]+").find(WebSettings.getDefaultUserAgent(context))?.value ?: "Chrome/120.0.0.0"
            userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        fun serve(url: String): WebResourceResponse? =
            if (video != null && url == at) WebResourceResponse("video/mp4", null, 200, "OK", mapOf("Content-Length" to "${video.length()}", "Cache-Control" to "no-store"), video.inputStream()) else stand?.invoke(url)
        // Instagram dan Facebook memasang pekerja latar yang bisa menjawab permintaan halamannya lebih dulu.
        if (video != null) runCatching { ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() { override fun shouldInterceptRequest(r: WebResourceRequest) = serve(r.url.toString()) }) }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https"
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = serve(r.url.toString())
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
    /** Keadaan pengisian dan catatannya. Kosong bila halamannya sudah berganti. */
    suspend fun state(v: WebView): Pair<String, String> = runCatching { JSONObject(ask(v, "window.studio3d ? studio3d.job : null")).let { it.optString("state") to it.optString("note") } }.getOrDefault("" to "")
}

/**
 * Penerbitan di balik layar. Halamannya digambar ke layar maya milik aplikasi, jadi bekerja seperti jendela biasa walau aplikasinya
 * sedang tidak dibuka. Dipanggil inti Rust dari utas kerja: "fill" lalu "press".
 */
class WebDesk(private val app: StudioApp, private val site: Site) {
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
        if (!site.signedIn()) return "login" to "Login ${site.label} di aplikasi sudah habis. Masuk lagi dari tab ${site.label}"
        var ready = false; dead = false
        val metrics = app.resources.displayMetrics
        val sheet = ImageReader.newInstance(WIDE, TALL, PixelFormat.RGBA_8888, 2).also { r -> r.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, android.os.Handler(android.os.Looper.getMainLooper())) }
        paper = sheet
        val display = app.getSystemService(DisplayManager::class.java).createVirtualDisplay(site.name.lowercase(), WIDE, TALL, metrics.densityDpi.coerceAtMost(240), sheet.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        screen = display
        window = object : Presentation(app, display.display) {
            override fun onCreate(s: Bundle?) {
                super.onCreate(s)
                val v = site.view(context, File(post.video), { dead = true }) { _, url -> if (site.ready(url) || site.owners(url)) ready = true }
                view = v; setContentView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); v.loadUrl(site.upload)
            }
        }.apply { show() }
        for (n in 0 until 90) { if (ready || dead) break; delay(1_000) }
        val v = view
        if (!ready || dead || v == null) return "slow" to "Halaman unggah ${site.label} tidak terbuka"
        site.fill(v, post)
        // Batas waktu tiap langkah ada di skripnya; ini batas terakhir bila halamannya berhenti sama sekali.
        for (n in 0 until 780) {
            delay(1_000)
            if (stopped()) return "stopped" to "Penerbitan dihentikan"
            if (dead) return "slow" to "Halaman ${site.label} tertutup sendiri"
            val now = Web.state(v)
            if (now.first.isEmpty()) site.fill(v, post) else if (now.first !in setOf("busy", "idle")) return now
        }
        return "slow" to "Unggahan ke ${site.label} tidak selesai"
    }

    private suspend fun press(): Pair<String, String> {
        val v = view?.takeIf { !dead } ?: return "untouched" to "Jendela ${site.label} tertutup sebelum videonya terbit"
        return site.press(v) { dead }
    }

    private fun close() {
        view?.run { stopLoading(); (parent as? ViewGroup)?.removeView(this); destroy() }; view = null
        runCatching { window?.dismiss() }; window = null; screen?.release(); screen = null; paper?.close(); paper = null
        CookieManager.getInstance().flush()
    }
    private companion object { const val WIDE = 1280; const val TALL = 1600 }
}
