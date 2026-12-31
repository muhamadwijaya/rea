package id.studio3d.app.media

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import kotlin.math.roundToInt

/**
 * Merekam animasi HTML milik pemilik di layar maya pribadi, yang tidak butuh aplikasinya terbuka dan tidak merekam layar ponsel.
 * Waktunya digerakkan core/src/reel/jam.js. Halamannya hanya bisa membaca dirinya sendiri dan pustaka animasi di [LIBRARIES].
 */
class HtmlStage(context: Context, private val dir: File, private val width: Int, private val height: Int, private val fps: Int) : HiddenWeb(), Frames {
    override val hands = 1
    /** Halamannya selalu disusun dengan sisi pendek 1080, lalu gambarnya disesuaikan dengan ukuran videonya. */
    private val scale = minOf(width, height) / 1080f
    private val wide = (width / scale).roundToInt(); private val tall = (height / scale).roundToInt()
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).apply { scale(scale, scale) }
    private var sink: ImageReader? = null; private var display: VirtualDisplay? = null; private var window: Presentation? = null
    /** Lama animasinya dalam detik menurut halamannya; nol bila tidak diketahui. */
    val seconds: Float

    init {
        try {
            val ready = CompletableFuture<Unit>()
            onMain { open(context, ready) }
            wait(ready, LOAD)
            val until = System.currentTimeMillis() + LOAD * 1000
            // Gambar atau huruf yang tidak kunjung datang tidak menahan rekaman selamanya.
            while ((ask("!!window.jam && jam.siap()") as? JsonPrimitive)?.booleanOrNull != true && System.currentTimeMillis() < until) Thread.sleep(100)
            if ((ask("!!window.jam") as? JsonPrimitive)?.booleanOrNull != true) throw IOException("Animasi HTML-nya tidak bisa dijalankan")
            // Tanpa ini animasi CSS berjalan menurut jam ponsel, jadi videonya meloncat-loncat.
            if ((ask("!!document.getAnimations") as? JsonPrimitive)?.booleanOrNull != true) throw IOException("Android System WebView di ponsel ini terlalu lama. Perbarui dari Play Store, lalu coba lagi")
            Thread.sleep(300)
            seconds = (ask("jam.lama()") as? JsonPrimitive)?.floatOrNull ?: 0f
        } catch (e: Throwable) { close(); throw e }
    }

    @SuppressLint("SetJavaScriptEnabled") // Berkasnya dipilih pemilik sendiri dan terkurung seperti dijelaskan di atas.
    private fun open(context: Context, ready: CompletableFuture<Unit>) {
        settle()
        val reader = ImageReader.newInstance(wide, tall, PixelFormat.RGBA_8888, 2).also { sink = it }
        reader.setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, main)
        val screen = context.getSystemService(DisplayManager::class.java).createVirtualDisplay("studio3d-html", wide, tall, 160, reader.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
            ?: throw IOException("Layar maya tidak bisa dibuat"); display = screen
        val stage = Presentation(context, screen.display, android.R.style.Theme_Black_NoTitleBar_Fullscreen).also { window = it }
        stage.window!!.setType(WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION)
        web = WebView(stage.context).apply {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null); setBackgroundColor(Color.WHITE); isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            settings.apply { javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false; useWideViewPort = true; loadWithOverviewMode = true; textZoom = 100; setGeolocationEnabled(false) }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url; if (u.scheme == "https" && u.host in LIBRARIES) return null
                    val name = u.takeIf { it.host == HOST }?.path?.removePrefix("/")
                    val file = name?.takeIf { it in KINDS }?.let { runCatching { File(dir, it).inputStream() }.getOrNull() } ?: return WebResourceResponse("text/plain", "utf-8", 403, "Ditutup", emptyMap(), "".byteInputStream())
                    return WebResourceResponse(KINDS[name], "utf-8", 200, "OK", mapOf("Content-Security-Policy" to LOCK), file)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) { ready.complete(Unit) }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { gone.complete(Unit); return true }
            }
            loadUrl("https://$HOST/animasi.html")
        }
        stage.setContentView(web, ViewGroup.LayoutParams(wide, tall)); stage.show(); stage.window!!.setLayout(wide, tall)
    }

    override fun next(f: Int, into: ByteBuffer) {
        val done = CompletableFuture<Unit>()
        main.post {
            web.evaluateJavascript("jam.maju(${f / fps.toDouble()})") {
                // Dipanggil setelah perubahan tadi benar-benar siap digambar.
                web.postVisualStateCallback(f.toLong(), object : WebView.VisualStateCallback() {
                    override fun onComplete(id: Long) { try { canvas.drawColor(Color.WHITE); web.draw(canvas); done.complete(Unit) } catch (e: Throwable) { done.completeExceptionally(e) } }
                })
            }
        }
        wait(done, FRAME); into.position(0); bitmap.copyPixelsToBuffer(into)
    }

    override fun close() {
        main.post { runCatching { web.destroy() }; runCatching { window?.dismiss() }; runCatching { display?.release() }; runCatching { sink?.close() } }
    }

    private companion object {
        const val HOST = "html.studio3d.invalid"
        val KINDS = mapOf("animasi.html" to "text/html", "jam.js" to "text/javascript")
        /** Tempat pustaka animasi dan huruf yang lazim disebut di HTML buatan AI. */
        val LIBRARIES = setOf("cdnjs.cloudflare.com", "cdn.jsdelivr.net", "unpkg.com", "fonts.googleapis.com", "fonts.gstatic.com")
        val LOCK = LIBRARIES.joinToString(" ") { "https://$it" }.let { "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob: $it; form-action 'none'; frame-src 'none'" }
    }
}
