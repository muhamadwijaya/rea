package id.studio3d.app.media

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Satu halaman yang sudah difoto dari peramban, lebih tinggi dari layarnya supaya bisa digulir. */
class Page(val url: String, val image: Bitmap, val at: Long) { /** Teks yang terbaca di halaman, kosong bila belum diambil. */ var text = "" }

/**
 * Peramban sungguhan di balik layar-layar kantor. Halamannya dibuka satu per satu lalu difoto, jadi hanya ada satu WebView
 * yang bekerja. Hanya untuk dilihat: tidak ada ketukan atau isian yang diteruskan ke halaman.
 */
@SuppressLint("SetJavaScriptEnabled")
class Browser(context: Context) {
    private var opened: CompletableDeferred<Boolean>? = null
    val view = WebView(context).apply {
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false; mediaPlaybackRequiresUserGesture = true }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https"
            override fun onPageFinished(v: WebView, url: String) { opened?.complete(true) }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) { if (r.isForMainFrame) opened?.complete(false) }
            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceResponse) { if (r.isForMainFrame) opened?.complete(false) }
            // Halaman berat bisa menjatuhkan mesin perambannya; aplikasi tidak boleh ikut jatuh.
            override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean { dead = true; opened?.complete(false); return true }
        }
    }
    private var dead = false
    private val pages: MutableMap<String, Page> = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Page>(16, 0.75f, true) { override fun removeEldestEntry(e: Map.Entry<String, Page>) = size > 14 })

    fun page(url: String): Page? = pages[url]

    /** Membuka alamat yang belum ada atau sudah lama, satu tiap panggilan. */
    suspend fun visit(urls: List<String>) {
        val now = System.currentTimeMillis()
        // Setelah pemilik login, layar kantor tidak menjelajahi TikTok memakai akunnya.
        val own = Site.TIKTOK.signedIn()
        val url = urls.firstOrNull { u -> !(own && "tiktok.com" in u) && pages[u].let { it == null || now - it.at > FRESH } && now - (failed[u] ?: 0) > RETRY } ?: return
        if (dead || view.width == 0) return
        // Hampir tembus pandang, bukan nol: tampilan yang tidak digambar membuat skrip halaman ikut berhenti.
        view.alpha = 0.01f
        try { shoot(url) } finally { view.alpha = 0f }
    }

    private suspend fun shoot(url: String) {
        val wait = CompletableDeferred<Boolean>(); opened = wait
        view.loadUrl(url)
        val ok = withTimeoutOrNull(25_000) { wait.await() } != false
        // Isi halaman modern baru muncul setelah skripnya selesai, dan gambarnya menyusul; foto kedua melengkapi yang pertama.
        var good = 0
        for (n in 1..8) {
            delay(4_000)
            if (!ok || dead) break
            val bmp = Bitmap.createBitmap(view.width / 2, view.height / 2, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp).apply { drawColor(android.graphics.Color.WHITE); scale(0.5f, 0.5f) })
            if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { empty(bmp) }) { bmp.recycle(); continue }
            val page = Page(url, bmp, System.currentTimeMillis()); pages[url] = page
            view.evaluateJavascript("document.body.innerText.slice(0,4000)") { t -> page.text = runCatching { org.json.JSONArray("[$t]").optString(0) }.getOrDefault("").replace(Regex("\\s*\n\\s*"), "\n") }
            if (++good == 2) break
        }
        if (good == 0) failed[url] = System.currentTimeMillis()
    }

    /** Halaman yang baru menampilkan kerangkanya hampir seluruhnya satu warna. */
    private fun empty(b: Bitmap): Boolean {
        val seen = HashMap<Int, Int>(); var n = 0
        for (y in 4 until b.height step 6) for (x in 4 until b.width step 6) { seen.merge(b.getPixel(x, y), 1, Int::plus); n++ }
        return seen.values.max() > n * 0.9
    }
    private val failed = HashMap<String, Long>()

    fun close() { view.stopLoading(); view.destroy() }

    private companion object { const val FRESH = 15 * 60_000L; const val RETRY = 3 * 60_000L }
}
