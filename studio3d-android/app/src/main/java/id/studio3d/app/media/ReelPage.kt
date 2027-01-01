package id.studio3d.app.media

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.os.HandlerThread
import android.util.Base64
import android.util.Log
import android.webkit.WebMessage
import android.webkit.WebMessagePort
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
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Percobaan film buatan Claude: gambar pada detik [times] disimpan di [dir]. [html]: animasi HTML milik pemilik, yang ditanyakan lamanya saja. */
@Serializable class Trial(val dir: String, val width: Int, val height: Int, val times: List<Float> = emptyList(), val html: Boolean = false)

/** Batas tunggu dalam detik: menyiapkan halaman, dan menggambar satu gambar. */
internal const val LOAD = 60L
internal const val FRAME = 30L

/** Pemberi gambar video selain Filament: tiap gambar ditulis ke penampung RGBA. [hands]: juru gambar yang benar-benar bekerja. */
interface Frames : AutoCloseable { val hands: Int; fun next(f: Int, into: ByteBuffer) }

/** WebView tak terlihat. Dipanggil dari thread selain utama, dan tidak pernah ditunggu selamanya. */
abstract class HiddenWeb : AutoCloseable {
    protected val main = Handler(Looper.getMainLooper())
    protected val gone = CompletableFuture<Unit>()
    protected lateinit var web: WebView

    /** Dua proses tidak boleh berbagi folder data WebView. */
    protected fun settle() {
        if (!named && Build.VERSION.SDK_INT >= 28) { named = true; Application.getProcessName().substringAfter(':', "").takeIf { it.isNotEmpty() }?.let { WebView.setDataDirectorySuffix(it) } }
    }

    protected fun <T> onMain(make: () -> T): T {
        val done = CompletableFuture<T>()
        main.post { try { done.complete(make()) } catch (e: Throwable) { done.completeExceptionally(e) } }
        return try { done.get(LOAD, TimeUnit.SECONDS) } catch (e: ExecutionException) { throw IOException("WebView ponsel tidak bisa dipakai: ${e.cause?.message}", e.cause) } catch (e: TimeoutException) { throw IOException("WebView ponsel tidak menjawab", e) }
    }

    /** [end]: halaman yang macet dihentikan. Juru gambar yang macet cukup dibubarkan, sebab halamannya masih bisa menggambar sendiri. */
    internal fun <T> wait(done: CompletableFuture<T>, seconds: Long, end: Boolean = true): T {
        try { CompletableFuture.anyOf(done, gone).get(seconds, TimeUnit.SECONDS) } catch (e: TimeoutException) {
            if (end && Build.VERSION.SDK_INT >= 29) main.post { web.webViewRenderProcess?.terminate() }
            throw IOException("Kode filmnya macet lebih dari $seconds detik", e)
        }
        if (!done.isDone) throw IOException("Mesin gambar halaman berhenti, kemungkinan memorinya habis")
        return done.get()
    }

    protected fun ask(code: String): JsonElement {
        val done = CompletableFuture<String>()
        main.post { web.evaluateJavascript(code) { done.complete(it ?: "null") } }
        return AppJson.parseToJsonElement(wait(done, FRAME))
    }

    private companion object { var named = false }
}

/**
 * Halaman film buatan Claude (lihat core/src/reel.rs) di WebView tak terlihat. Kodenya tidak dipercaya: yang bisa dibacanya
 * hanya berkas filmnya sendiri, internet tertutup, dan kode yang macet dihentikan. Dipanggil dari thread selain utama.
 */
class ReelPage(context: Context, private val dir: File) : HiddenWeb() {
    init {
        val ready = CompletableFuture<Unit>()
        web = onMain { open(context, ready) }
        try { wait(ready, LOAD) } catch (e: Throwable) { close(); throw e }
    }

    @SuppressLint("SetJavaScriptEnabled") // Halamannya milik aplikasi ini sendiri dan terkurung seperti dijelaskan di atas.
    private fun open(context: Context, ready: CompletableFuture<Unit>): WebView {
        settle()
        return WebView(context).apply {
            settings.apply { javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false; setGeolocationEnabled(false) }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val name = request.url.takeIf { it.host == HOST }?.path?.removePrefix("/")
                    // Galat di sini mematikan seluruh proses, jadi berkas yang gagal dibuka dijawab seperti yang tidak ada.
                    val file = name?.takeIf { it in KINDS }?.let { runCatching { if (it == ENGINE) context.assets.open(it) else File(dir, it).inputStream() }.getOrNull() } ?: return WebResourceResponse("text/plain", "utf-8", 403, "Ditutup", emptyMap(), "".byteInputStream())
                    // Juru gambar tidak mewarisi larangan halamannya, jadi larangannya ikut di tiap berkas.
                    return WebResourceResponse(KINDS[name], "utf-8", 200, "OK", mapOf("Content-Security-Policy" to LOCK), file)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) { ready.complete(Unit) }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { gone.complete(Unit); return true }
            }
            loadUrl("https://$HOST/index.html")
        }
    }

    /** Gambar pada detik [at] sebagai JPEG. */
    fun shot(at: Float, quality: Float = 0.92f): ByteArray {
        val url = (ask("shot($at, $quality)") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw IOException("Halaman filmnya tidak memberi gambar")
        return Base64.decode(url.substringAfter(','), Base64.DEFAULT)
    }

    fun report(): JsonObject = ask("report()") as? JsonObject ?: throw IOException("Halaman filmnya tidak bisa dijalankan")

    /** Memanggil regu juru gambar (core/src/reel/regu.js) dan mengembalikan saluran untuk memesan gambarnya. [heard] dipanggil di [desk]. */
    internal fun hire(hands: Int, fps: Int, desk: Handler, heard: (String) -> Unit): WebMessagePort = onMain {
        val (mine, theirs) = web.createWebMessageChannel()
        mine.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() { override fun onMessage(port: WebMessagePort, message: WebMessage) { message.data?.let(heard) } }, desk)
        web.postWebMessage(WebMessage("regu:$hands:$fps:0.92", arrayOf(theirs)), Uri.parse("https://$HOST"))
        mine
    }
    internal fun tell(port: WebMessagePort, text: String) { main.post { runCatching { port.postMessage(WebMessage(text)) } } }

    override fun close() { main.post { web.destroy() } }

    companion object {
        private const val HOST = "film.studio3d.invalid"
        private const val LOCK = "default-src 'none'; script-src 'self'; img-src 'self' data:; connect-src 'none'"
        /** Three.js, dari aset aplikasi; lihat FetchThree di build.gradle.kts. */
        private const val ENGINE = "three.js"
        private val KINDS = mapOf("index.html" to "text/html", "kit.js" to "text/javascript", "regu.js" to "text/javascript", "juru.js" to "text/javascript", "data.js" to "text/javascript", "film.js" to "text/javascript", "ruang.js" to "text/javascript", ENGINE to "text/javascript", "foto" to "image/*")

        fun attempt(context: Context, plan: Trial, stopped: () -> Boolean): JsonElement = ReelPage(context, File(plan.dir)).use { page ->
            val stills = plan.times.mapIndexed { i, at ->
                if (stopped()) throw IOException("Pratinjau dihentikan")
                JsonPrimitive(File(plan.dir, "$i.jpg").apply { writeBytes(page.shot(at, 0.88f)) }.path)
            }
            JsonObject(page.report().jsonObject + ("stills" to kotlinx.serialization.json.JsonArray(stills)))
        }
    }
}

/**
 * Beberapa juru gambar mengerjakan gambar yang berbeda pada saat yang sama, masing-masing di inti prosesor sendiri, dan JPEG-nya
 * dibuka lebih dulu selagi encoder bekerja. Regunya sudah membuktikan bahwa gambarnya tidak bergantung pada urutan sebelum mulai.
 */
private class Crew(private val page: ReelPage, private val hands: Int, fps: Int, private val total: Int, width: Int, height: Int) : AutoCloseable {
    private val thread = HandlerThread("juru-gambar").apply { start() }
    private val open = Executors.newFixedThreadPool(2)
    private val ready = CompletableFuture<Unit>()
    private val made = ConcurrentHashMap<Int, CompletableFuture<Bitmap>>()
    private val ahead = hands + 2
    private val spare = ArrayBlockingQueue<Bitmap>(ahead + 1).apply { repeat(ahead + 1) { add(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)) } }
    @Volatile private var why: String? = null
    private var asked = 0
    private val port = page.hire(hands, fps, Handler(thread.looper), ::heard)

    init { try { page.wait(ready, LOAD, end = false) } catch (e: Throwable) { close(); throw e } }

    private fun heard(text: String) {
        when {
            text == "siap" -> ready.complete(Unit)
            text.startsWith("gagal:") -> { why = text.substringAfter(':'); val e = IOException(why); ready.completeExceptionally(e); made.values.forEach { it.completeExceptionally(e) } }
            else -> text.substringBefore(':').toIntOrNull()?.let(made::get)?.let { done -> open.execute { try { done.complete(read(text)) } catch (e: Throwable) { done.completeExceptionally(e) } } }
        }
    }
    private fun read(text: String): Bitmap {
        val jpeg = Base64.decode(text.substring(text.indexOf(',') + 1), Base64.DEFAULT); val into = spare.take()
        val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inBitmap = into; inMutable = true; inSampleSize = 1 })
        check(b === into) { "Ukuran gambar filmnya salah" }; return b
    }
    fun next(f: Int, into: ByteBuffer) {
        while (asked < minOf(f + ahead, total)) { made[asked] = CompletableFuture(); why?.let { throw IOException(it) }; page.tell(port, "$asked"); asked++ }
        val b = try { page.wait(made.getValue(f), FRAME, end = false) } catch (e: ExecutionException) { throw IOException(e.cause?.message, e.cause) }
        made.remove(f); into.position(0); b.copyPixelsToBuffer(into); spare.put(b)
    }
    override fun close() { page.tell(port, "bubar"); open.shutdownNow(); thread.quitSafely() }
}

/** Film buatan Claude. [hands]: juru gambar yang boleh dipakai; satu berarti berurutan. */
class PageFrames(context: Context, dir: String, private val width: Int, private val height: Int, private val fps: Int, hands: Int = 1, total: Int = 0) : Frames {
    private val page = ReelPage(context, File(dir))
    private var crew: Crew? = if (hands > 1 && total > 0) try { Crew(page, hands, fps, total, width, height) } catch (e: Throwable) { alone(e) } else null
    private val bitmap by lazy { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    private val how by lazy { BitmapFactory.Options().apply { inBitmap = bitmap; inMutable = true; inSampleSize = 1 } }
    override var hands = if (crew == null) 1 else hands; private set

    private fun alone(e: Throwable): Crew? { Log.i("Studio3D", "Film digambar berurutan: ${e.message ?: e.cause?.message}"); return null }

    override fun next(f: Int, into: ByteBuffer) {
        crew?.let { c -> try { return c.next(f, into) } catch (e: IOException) { alone(e); c.close(); crew = null; hands = 1 } }
        val jpeg = page.shot(f / fps.toFloat())
        val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, how)
        check(b != null && b.width == width && b.height == height) { "Ukuran gambar filmnya salah" }
        into.position(0); b.copyPixelsToBuffer(into)
    }
    override fun close() { crew?.close(); page.close() }
}
