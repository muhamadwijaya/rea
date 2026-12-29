package id.studio3d.app.media

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import id.studio3d.app.core.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Percobaan film buatan Claude: gambar pada detik [times] disimpan di [dir]. */
@Serializable class Trial(val dir: String, val width: Int, val height: Int, val times: List<Float> = emptyList())

/**
 * Halaman film buatan Claude (lihat core/src/reel.rs) di WebView tak terlihat. Kodenya tidak dipercaya: yang bisa dibacanya
 * hanya berkas filmnya sendiri, internet tertutup, dan kode yang macet dihentikan. Dipanggil dari thread selain utama.
 */
class ReelPage(context: Context, private val dir: File) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val gone = CompletableFuture<Unit>()
    private val web: WebView

    init {
        val ready = CompletableFuture<Unit>()
        web = onMain { open(context, ready) }
        try { wait(ready, LOAD) } catch (e: Throwable) { close(); throw e }
    }

    @SuppressLint("SetJavaScriptEnabled") // Halamannya milik aplikasi ini sendiri dan terkurung seperti dijelaskan di atas.
    private fun open(context: Context, ready: CompletableFuture<Unit>): WebView {
        // Dua proses tidak boleh berbagi folder data WebView.
        if (!named && Build.VERSION.SDK_INT >= 28) { named = true; Application.getProcessName().substringAfter(':', "").takeIf { it.isNotEmpty() }?.let { WebView.setDataDirectorySuffix(it) } }
        return WebView(context).apply {
            settings.apply { javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false; setGeolocationEnabled(false) }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val name = request.url.takeIf { it.host == HOST }?.path?.removePrefix("/")
                    // Galat di sini mematikan seluruh proses, jadi berkas yang gagal dibuka dijawab seperti yang tidak ada.
                    val file = name?.takeIf { it in KINDS }?.let { runCatching { File(dir, it).inputStream() }.getOrNull() } ?: return WebResourceResponse("text/plain", "utf-8", 403, "Ditutup", emptyMap(), "".byteInputStream())
                    return WebResourceResponse(KINDS[name], "utf-8", file)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) { ready.complete(Unit) }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { gone.complete(Unit); return true }
            }
            loadUrl("https://$HOST/index.html")
        }
    }

    private fun <T> onMain(make: () -> T): T {
        val done = CompletableFuture<T>()
        main.post { try { done.complete(make()) } catch (e: Throwable) { done.completeExceptionally(e) } }
        return try { done.get(LOAD, TimeUnit.SECONDS) } catch (e: ExecutionException) { throw IOException("WebView ponsel tidak bisa dipakai: ${e.cause?.message}", e.cause) } catch (e: TimeoutException) { throw IOException("WebView ponsel tidak menjawab", e) }
    }

    private fun <T> wait(done: CompletableFuture<T>, seconds: Long): T {
        try { CompletableFuture.anyOf(done, gone).get(seconds, TimeUnit.SECONDS) } catch (e: TimeoutException) {
            if (Build.VERSION.SDK_INT >= 29) main.post { web.webViewRenderProcess?.terminate() }
            throw IOException("Kode filmnya macet lebih dari $seconds detik", e)
        }
        if (!done.isDone) throw IOException("Mesin gambar halaman berhenti, kemungkinan memorinya habis")
        return done.get()
    }

    private fun ask(code: String): JsonElement {
        val done = CompletableFuture<String>()
        main.post { web.evaluateJavascript(code) { done.complete(it ?: "null") } }
        return AppJson.parseToJsonElement(wait(done, FRAME))
    }

    /** Gambar pada detik [at] sebagai JPEG. */
    fun shot(at: Float, quality: Float = 0.92f): ByteArray {
        val url = (ask("shot($at, $quality)") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw IOException("Halaman filmnya tidak memberi gambar")
        return Base64.decode(url.substringAfter(','), Base64.DEFAULT)
    }

    fun report(): JsonObject = ask("report()") as? JsonObject ?: throw IOException("Halaman filmnya tidak bisa dijalankan")

    override fun close() { main.post { web.destroy() } }

    companion object {
        private const val HOST = "film.studio3d.invalid"
        private const val LOAD = 60L
        private const val FRAME = 30L
        private val KINDS = mapOf("index.html" to "text/html", "kit.js" to "text/javascript", "data.js" to "text/javascript", "film.js" to "text/javascript", "foto" to "image/*")
        private var named = false

        fun attempt(context: Context, plan: Trial, stopped: () -> Boolean): JsonElement = ReelPage(context, File(plan.dir)).use { page ->
            val stills = plan.times.mapIndexed { i, at ->
                if (stopped()) throw IOException("Pratinjau dihentikan")
                JsonPrimitive(File(plan.dir, "$i.jpg").apply { writeBytes(page.shot(at, 0.88f)) }.path)
            }
            JsonObject(page.report().jsonObject + ("stills" to kotlinx.serialization.json.JsonArray(stills)))
        }
    }
}

/** Sumber gambar yang bukan Filament: tiap gambar ditulis ke penampung RGBA. */
class PageFrames(context: Context, dir: String, private val width: Int, private val height: Int, private val fps: Int) : AutoCloseable {
    private val page = ReelPage(context, File(dir))
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val how = BitmapFactory.Options().apply { inBitmap = bitmap; inMutable = true; inSampleSize = 1 }

    fun next(f: Int, into: ByteBuffer) {
        val jpeg = page.shot(f / fps.toFloat())
        val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, how)
        check(b != null && b.width == width && b.height == height) { "Ukuran gambar filmnya salah" }
        into.position(0); b.copyPixelsToBuffer(into)
    }
    override fun close() = page.close()
}
