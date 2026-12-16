package com.filatune.k2.ui.printer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.filatune.k2.backend.printer.camera.CameraEndpoint
import com.filatune.k2.backend.printer.camera.CameraException
import com.filatune.k2.backend.printer.camera.CrealityWebRtcSignaling
import com.filatune.k2.backend.printer.camera.MjpegReader
import com.filatune.k2.backend.printer.camera.openMjpeg
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Video kamera untuk satu sesi [CameraState.Live], dimiliki [CameraController] (bukan oleh tampilan).
 * Panel kamera yang digulir keluar layar, pindah tab, atau dibuka layar penuh hanya memasang/melepas tampilan;
 * sambungan WebRTC/MJPEG tetap berjalan, jadi melihat kamera lagi tidak perlu menyambung ulang.
 * Dilepas saat sesi berganti, kamera dimatikan, atau aplikasi lama di latar belakang.
 */
internal sealed class CameraStream(val session: Int) {
    /** Hentikan stream dan lepaskan sumber dayanya (aman dipanggil dari thread mana pun, sekali). */
    abstract fun release()

    /** Activity ditutup (mis. layar diputar): lepaskan referensi ke activity tanpa memutus video. */
    open fun detachActivity(app: Context) {}
}

// ---------------------------------------------------------------- WebRTC

internal class WebRtcStream(
    private val endpoint: CameraEndpoint.WebRtc,
    private val cam: CameraController,
    session: Int,
    private val scope: CoroutineScope,
) : CameraStream(session) {
    private var context: MutableContextWrapper? = null
    /** WebView video, atau tampilan kosong bila WebView sistem tidak tersedia. */
    private var root: View? = null
    @Volatile private var view: WebView? = null
    @Volatile private var destroyed = false
    @Volatile var playing = false
        private set
    @Volatile private var compatOn = false
    /** Frame dari mode kompatibilitas (digambar aplikasi di atas WebView). */
    var compatFrame by mutableStateOf<ImageBitmap?>(null)
        private set
    /** Posisi tampilan di jendela & tampilan induk, untuk cek layar hitam (PixelCopy). */
    var bounds: android.graphics.Rect? = null
    private var hostView: View? = null
    /** Hanya panel biasa yang memeriksa layar hitam (bukan layar penuh). */
    @Volatile var detectCompat = false
    private var checked = false

    private fun js(code: String) {
        val v = view ?: return
        if (destroyed) return
        v.post { if (!destroyed) v.evaluateJavascript(code, null) }
    }

    fun setCompat(on: Boolean) {
        compatOn = on
        js("window.setCompat && window.setCompat($on)")
        if (!on) compatFrame = null
    }

    /** Tampilan video untuk konteks [ctx]; dibuat sekali, lalu dipindah antar-tempat (panel ↔ layar penuh). */
    fun attach(ctx: Context, host: View): View {
        hostView = host
        val wrapper = context ?: MutableContextWrapper(ctx).also { context = it }
        wrapper.baseContext = ctx
        val v = root ?: create(wrapper).also { root = it }
        (v.parent as? ViewGroup)?.removeView(v)
        return v
    }

    override fun detachActivity(app: Context) = onMain {
        hostView = null
        root?.let { (it.parent as? ViewGroup)?.removeView(it) }
        context?.baseContext = app.applicationContext
    }

    private fun fail(reason: String) {
        scope.launch(Dispatchers.Main) { cam.streamFailed(session, reason, wasPlaying = playing) }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun create(ctx: Context): View {
        val web = try {
            WebView(ctx)
        } catch (e: Exception) {
            // WebView sistem tidak ada / sedang diperbarui: jangan sampai aplikasi tertutup.
            Handler(Looper.getMainLooper()).post { fail("WebView sistem tidak tersedia (${e.javaClass.simpleName}). Perbarui Android System WebView.") }
            return FrameLayout(ctx)
        }
        view = web
        web.setBackgroundColor(android.graphics.Color.BLACK)
        web.settings.javaScriptEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = false // aset aplikasi (file:///android_asset) tetap bisa dibuka
        web.settings.allowContentAccess = false
        web.settings.setGeolocationEnabled(false)
        web.webViewClient = object : WebViewClient() {
            // Halaman lokal tidak boleh berpindah ke alamat lain.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView, url: String?) {
                js("window.setCompat && window.setCompat($compatOn)")
            }

            // Renderer WebView mati (crash/memori): tangani sendiri agar aplikasi tidak ikut ditutup sistem.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                destroyed = true
                fail(if (detail.didCrash()) "renderer WebView crash" else "renderer WebView dihentikan sistem (memori)")
                return true
            }
        }
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(
            WebRtcBridge(
                onOffer = { sdp ->
                    scope.launch(Dispatchers.Main) {
                        try {
                            val answer = CrealityWebRtcSignaling.exchange(cam.client, endpoint.signalUrl, sdp)
                            js("window.onAnswer(${JSONObject.quote(answer)})")
                        } catch (e: CameraException) {
                            js("window.onSignalError(${JSONObject.quote(e.message ?: "gagal")})")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            js("window.onSignalError(${JSONObject.quote(e.message ?: e.javaClass.simpleName)})")
                        }
                    }
                },
                onState = { s ->
                    scope.launch(Dispatchers.Main) {
                        when {
                            s.startsWith("playing:") -> {
                                playing = true
                                if ((cam.state as? CameraState.Live)?.session == session) cam.detail = s.removePrefix("playing:").replace('x', '×')
                            }
                            s.startsWith("luma:") -> {
                                val l = s.removePrefix("luma:").toIntOrNull() ?: return@launch
                                if ((cam.state as? CameraState.Live)?.session == session) cam.luma = l
                                if (detectCompat && l >= CONTENT_LUMA) checkBlank()
                            }
                            s.startsWith("failed:") -> fail(s.removePrefix("failed:"))
                        }
                    }
                },
                onFrame = { b64 ->
                    // Dipanggil di thread JavaBridge: dekode di sini, bukan di thread utama.
                    val bytes = try { Base64.decode(b64, Base64.DEFAULT) } catch (_: IllegalArgumentException) { null }
                    val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bmp != null && compatOn && !destroyed) compatFrame = bmp.asImageBitmap()
                },
            ),
            "Android",
        )
        web.loadUrl("file:///android_asset/camera/webrtc.html")
        return web
    }

    /** Frame video berisi gambar: cek apakah layar benar-benar menampilkannya; bila hitam, pakai mode kompatibilitas. */
    private suspend fun checkBlank() {
        if (checked || cam.compat != null) return
        checked = true
        delay(1_500)
        val rect = bounds ?: return
        val window = hostView?.context?.findWindow() ?: return
        if (rect.width() < 8 || rect.height() < 8 || destroyed) return
        val mean = pixelMean(window, rect) ?: return
        if (mean < BLANK_LUMA) cam.compatDetected()
    }

    override fun release() = onMain {
        val w = view
        view = null
        val gone = destroyed
        destroyed = true
        root?.let { (it.parent as? ViewGroup)?.removeView(it) }
        root = null
        hostView = null
        compatFrame = null
        if (w != null) {
            runCatching {
                w.removeJavascriptInterface("Android")
                if (!gone) w.loadUrl("about:blank")
                w.destroy()
            }
        }
        context?.let { it.baseContext = it.applicationContext }
        context = null
    }
}

/** Jembatan JS → Kotlin untuk halaman aset `camera/webrtc.html` (dipanggil di thread JavaBridge). */
private class WebRtcBridge(
    private val onOffer: (String) -> Unit,
    private val onState: (String) -> Unit,
    private val onFrame: (String) -> Unit,
) {
    @JavascriptInterface
    fun offer(sdp: String) = onOffer(sdp)

    @JavascriptInterface
    fun state(s: String) = onState(s)

    @JavascriptInterface
    fun frame(jpegBase64: String) = onFrame(jpegBase64)
}

private const val CONTENT_LUMA = 25
private const val BLANK_LUMA = 6

private fun Context.findWindow(): Window? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c.window
        c = c.baseContext
    }
    return null
}

/** Kecerahan rata-rata area jendela (PixelCopy), atau null bila tidak bisa dibaca. */
private suspend fun pixelMean(window: Window, rect: android.graphics.Rect): Int? = suspendCancellableCoroutine { cont ->
    val bmp = Bitmap.createBitmap(48, 27, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(window, rect, bmp, { result ->
            if (result != PixelCopy.SUCCESS) {
                if (cont.isActive) cont.resume(null)
                return@request
            }
            var sum = 0L
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            for (p in px) {
                val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
                sum += (299 * r + 587 * g + 114 * b) / 1000
            }
            if (cont.isActive) cont.resume((sum / px.size).toInt())
        }, Handler(Looper.getMainLooper()))
    } catch (e: IllegalArgumentException) {
        if (cont.isActive) cont.resume(null)
    }
}

// ---------------------------------------------------------------- MJPEG

internal class Frame(val bitmap: Bitmap, val seq: Long)

internal class MjpegStream(
    endpoint: CameraEndpoint.Mjpeg,
    cam: CameraController,
    session: Int,
    scope: CoroutineScope,
) : CameraStream(session) {
    var frame by mutableStateOf<Frame?>(null)
        private set
    /** Jumlah tampilan yang sedang memperlihatkan stream; 0 = frame tetap dibaca (sambungan hidup) tetapi tidak didekode. */
    private val viewers = AtomicInteger(0)

    /** Tampilkan stream; panggil fungsi yang dikembalikan saat tampilan dilepas. */
    fun show(): () -> Unit {
        viewers.incrementAndGet()
        return { viewers.decrementAndGet() }
    }

    private val job = scope.launch {
        var shown = false
        val error = withContext(Dispatchers.IO) {
            try {
                openMjpeg(cam.client, endpoint.streamUrl).use { r ->
                    val body = r.body ?: return@withContext "Stream tanpa isi."
                    val reader = MjpegReader(body.byteStream(), r.header("Content-Type"))
                    // Tiga bitmap bergantian: yang sedang digambar tidak ditimpa decoder.
                    val pool = arrayOfNulls<Bitmap>(3)
                    var seq = 0L
                    var bad = 0
                    var windowStart = SystemClock.elapsedRealtime()
                    var windowFrames = 0
                    while (isActive) {
                        val bytes = reader.next() ?: return@withContext "Stream berakhir."
                        // Tidak ada yang melihat: frame dibaca saja agar sambungan tetap hidup, tanpa biaya dekode.
                        if (viewers.get() == 0 && shown) continue
                        val slot = (seq % 3).toInt()
                        val bmp = decode(bytes, pool[slot])
                        if (bmp == null) {
                            if (++bad > 20) return@withContext "Frame tidak bisa dibaca sebagai JPEG."
                            continue
                        }
                        bad = 0
                        pool[slot] = bmp
                        frame = Frame(bmp, ++seq)
                        shown = true
                        windowFrames++
                        val now = SystemClock.elapsedRealtime()
                        if (now - windowStart >= 1000) {
                            val fps = windowFrames * 1000.0 / (now - windowStart)
                            cam.detail = "${bmp.width}×${bmp.height} · ${"%.0f".format(java.util.Locale.US, fps)} fps"
                            windowStart = now
                            windowFrames = 0
                        }
                    }
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CameraException) {
                e.message
            } catch (e: IOException) {
                "Stream terputus (${e.message ?: e.javaClass.simpleName})."
            } catch (e: OutOfMemoryError) {
                "Memori tidak cukup untuk frame kamera."
            } catch (e: RuntimeException) {
                "Stream gagal (${e.message ?: e.javaClass.simpleName})."
            }
        }
        if (error != null) withContext(Dispatchers.Main) { cam.streamFailed(session, error, wasPlaying = shown) }
    }

    override fun release() {
        job.cancel()
        frame = null
    }
}

private fun decode(bytes: ByteArray, reuse: Bitmap?): Bitmap? {
    val opts = BitmapFactory.Options().apply {
        inMutable = true
        inPreferredConfig = Bitmap.Config.ARGB_8888
        if (reuse != null && !reuse.isRecycled) inBitmap = reuse
    }
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    } catch (_: IllegalArgumentException) {
        // Ukuran frame berubah: bitmap lama tidak bisa dipakai ulang.
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inMutable = true })
    }
}

private fun onMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else Handler(Looper.getMainLooper()).post(block)
}
