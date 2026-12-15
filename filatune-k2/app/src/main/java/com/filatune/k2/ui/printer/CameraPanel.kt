package com.filatune.k2.ui.printer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.PixelCopy
import android.view.View
import android.view.Window
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.filatune.k2.backend.printer.camera.CameraEndpoint
import com.filatune.k2.backend.printer.camera.CameraException
import com.filatune.k2.backend.printer.camera.CameraMode
import com.filatune.k2.backend.printer.camera.CrealityWebRtcSignaling
import com.filatune.k2.backend.printer.camera.MjpegReader
import com.filatune.k2.backend.printer.camera.openMjpeg
import com.filatune.k2.ui.components.FullscreenIcon
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.StopButton
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.VideoCamIcon
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Panel kamera di tab Printer: memakai alamat printer dan kontrol lampu dari [vm]. */
@Composable
fun CameraPanel(vm: PrinterViewModel) {
    val status by vm.status.collectAsState()
    CameraPanel(
        cam = vm.camera,
        host = vm.link?.host ?: vm.host,
        light = status.light.takeIf { status.connected },
        onLight = { vm.setLight(it) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraPanel(cam: CameraController, host: String, light: Boolean? = null, onLight: ((Boolean) -> Unit)? = null) {
    val state = cam.state
    Panel(accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(VideoCamIcon, contentDescription = null, tint = SharxGreen, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Kamera printer", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            when (state) {
                CameraState.Off -> Pill("Mati", TextLow)
                is CameraState.Probing -> Pill("Mencari", Amber)
                is CameraState.Live -> Pill(if (cam.detail != null) "Live" else "Menyambung", if (cam.detail != null) Mint else Amber)
                is CameraState.Failed -> Pill("Gagal", Coral)
            }
        }
        Spacer(Modifier.height(8.dp))
        // WebView tidak dipotong sudut membulat: pada sebagian HP isi WebView yang dipotong tampil hitam.
        val webRtc = state is CameraState.Live && state.endpoint is CameraEndpoint.WebRtc
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .then(if (webRtc) Modifier else Modifier.clip(RoundedCornerShape(12.dp)))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state is CameraState.Live && cam.fullscreen -> Text("Ditampilkan di layar penuh", color = TextMid, fontSize = 13.sp)
                else -> CameraSurface(cam, Modifier.fillMaxSize(), detectCompat = true)
            }
            if (state is CameraState.Live) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))) {
                    IconButton(onClick = { cam.fullscreen = true }, modifier = Modifier.fillMaxSize()) {
                        Icon(FullscreenIcon, contentDescription = "Kamera layar penuh", tint = TextHigh, modifier = Modifier.size(20.dp))
                    }
                }
                Text(
                    listOfNotNull(state.endpoint.label, cam.detail).joinToString(" · "),
                    color = TextHigh,
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        val dark = state is CameraState.Live && (cam.luma ?: 255) < DARK_LUMA
        if (dark) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Gambar dari kamera sangat gelap (kecerahan ${cam.luma}/255). Lampu ruang printer kemungkinan mati.",
                color = Amber,
                fontSize = 12.sp,
            )
            if (onLight != null && light == false) {
                OutlinedButton(onClick = { onLight(true) }, modifier = Modifier.fillMaxWidth()) { Text("Nyalakan lampu printer") }
            }
        }
        if (light != null && onLight != null) {
            SwitchRow("Lampu printer", if (light) "Menyala" else "Mati", light) { onLight(it) }
        }
        Spacer(Modifier.height(6.dp))
        Text("Sumber video", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh)
            CameraMode.entries.forEach { m ->
                FilterChip(selected = cam.mode == m, onClick = { cam.chooseMode(m, host) }, label = { Text(m.label) }, colors = colors)
            }
        }
        Text(cam.mode.detail, color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        if (state == CameraState.Off || state is CameraState.Failed) {
            Button(onClick = { cam.start(host) }, modifier = Modifier.fillMaxWidth()) {
                Icon(VideoCamIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state is CameraState.Failed) "Coba lagi" else "Nyalakan kamera")
            }
        } else {
            StopButton("Matikan kamera", onClick = { cam.stop() }, modifier = Modifier.fillMaxWidth())
        }
        SwitchRow("Nyala otomatis", "Kamera langsung menyala saat printer tersambung", cam.autoStart) { cam.chooseAutoStart(it) }
        SwitchRow(
            "Mode kompatibilitas video",
            when (cam.compat) {
                null -> "Otomatis: aktif sendiri bila video WebRTC tampil hitam"
                true -> "Aktif: gambar digambar langsung oleh aplikasi (sedikit lebih berat)"
                false -> "Mati"
            },
            cam.compat == true,
        ) { cam.chooseCompat(if (it) true else null) }
        Spacer(Modifier.height(4.dp))
        Text(
            "Video hanya mengalir di jaringan lokal (tanpa server luar). Kamera K2 memakai WebRTC di port 8000; " +
                "beberapa versi firmware menutup port ini. Bila gagal, aktifkan stream MJPEG (port 8080) atau webcam Moonraker.",
            color = TextLow,
            fontSize = 11.sp,
        )
    }
    if (cam.fullscreen && state is CameraState.Live) {
        Dialog(onDismissRequest = { cam.fullscreen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                CameraSurface(cam, Modifier.fillMaxSize(), detectCompat = false)
                IconButton(
                    onClick = { cam.fullscreen = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f)),
                ) { Icon(Icons.Filled.Close, contentDescription = "Tutup layar penuh", tint = TextHigh) }
                Text(
                    listOfNotNull(state.endpoint.label, cam.detail).joinToString(" · "),
                    color = TextHigh,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                )
            }
        }
    }
}

private const val DARK_LUMA = 18

@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TextLow, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
        )
    }
}

/** Isi kotak video sesuai status; stream hanya berjalan saat aplikasi terlihat. */
@Composable
private fun CameraSurface(cam: CameraController, modifier: Modifier, detectCompat: Boolean) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    Box(modifier.testTag("camera-surface"), contentAlignment = Alignment.Center) {
        when (val s = cam.state) {
            CameraState.Off -> Text("Kamera mati", color = TextLow, fontSize = 13.sp)
            is CameraState.Probing -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = SharxGreen)
                Spacer(Modifier.height(8.dp))
                Text(s.message, color = TextMid, fontSize = 12.sp)
            }
            is CameraState.Failed -> Text(
                s.message,
                color = Coral,
                fontSize = 12.sp,
                textAlign = TextAlign.Start,
                modifier = Modifier.padding(12.dp),
            )
            is CameraState.Live -> if (!visible) {
                Text("Dijeda saat aplikasi di latar belakang", color = TextLow, fontSize = 12.sp)
            } else key(s.session) {
                // Sesi baru = tampilan baru (WebView/stream lama dilepas).
                when (val e = s.endpoint) {
                    is CameraEndpoint.WebRtc -> WebRtcView(e, cam, s.session, detectCompat, Modifier.fillMaxSize())
                    is CameraEndpoint.Mjpeg -> MjpegView(e, cam, s.session, Modifier.fillMaxSize())
                }
            }
        }
    }
}

// ---------------------------------------------------------------- WebRTC

/** Status satu WebView kamera; diakses dari thread utama dan thread JavaBridge. */
private class WebRtcHolder {
    @Volatile var view: WebView? = null
    @Volatile var destroyed = false
    @Volatile var playing = false
    var bounds: android.graphics.Rect? = null
    var checked = false

    fun js(code: String) {
        val v = view ?: return
        if (destroyed) return
        v.post { if (!destroyed) v.evaluateJavascript(code, null) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebRtcView(endpoint: CameraEndpoint.WebRtc, cam: CameraController, session: Int, detectCompat: Boolean, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val holder = remember { WebRtcHolder() }
    var compatFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    val hostView = LocalView.current
    val compatOn = cam.compat == true
    val compatNow by rememberUpdatedState(compatOn)

    fun fail(reason: String) = scope.launch { cam.streamFailed(session, reason, wasPlaying = holder.playing) }

    LaunchedEffect(compatOn) {
        holder.js("window.setCompat && window.setCompat(${compatOn})")
        if (!compatOn) compatFrame = null
    }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize().onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                holder.bounds = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
            },
            factory = { ctx ->
                val web = try {
                    WebView(ctx)
                } catch (e: Exception) {
                    // WebView sistem tidak ada / sedang diperbarui: jangan sampai aplikasi tertutup.
                    Handler(Looper.getMainLooper()).post { fail("WebView sistem tidak tersedia (${e.javaClass.simpleName}). Perbarui Android System WebView.") }
                    return@AndroidView FrameLayout(ctx)
                }
                holder.view = web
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
                        holder.js("window.setCompat && window.setCompat(${compatNow})")
                    }

                    // Renderer WebView mati (crash/memori): tangani sendiri agar aplikasi tidak ikut ditutup sistem.
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        holder.destroyed = true
                        fail(if (detail.didCrash()) "renderer WebView crash" else "renderer WebView dihentikan sistem (memori)")
                        return true
                    }
                }
                web.webChromeClient = WebChromeClient()
                web.addJavascriptInterface(
                    WebRtcBridge(
                        onOffer = { sdp ->
                            scope.launch {
                                try {
                                    val answer = CrealityWebRtcSignaling.exchange(cam.client, endpoint.signalUrl, sdp)
                                    holder.js("window.onAnswer(${JSONObject.quote(answer)})")
                                } catch (e: CameraException) {
                                    holder.js("window.onSignalError(${JSONObject.quote(e.message ?: "gagal")})")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    holder.js("window.onSignalError(${JSONObject.quote(e.message ?: e.javaClass.simpleName)})")
                                }
                            }
                        },
                        onState = { s ->
                            scope.launch {
                                when {
                                    s.startsWith("playing:") -> {
                                        holder.playing = true
                                        cam.detail = s.removePrefix("playing:").replace('x', '×')
                                    }
                                    s.startsWith("luma:") -> {
                                        val l = s.removePrefix("luma:").toIntOrNull() ?: return@launch
                                        cam.luma = l
                                        if (detectCompat && l >= CONTENT_LUMA) checkBlank(holder, hostView, cam)
                                    }
                                    s.startsWith("failed:") -> fail(s.removePrefix("failed:"))
                                }
                            }
                        },
                        onFrame = { b64 ->
                            // Dipanggil di thread JavaBridge: dekode di sini, bukan di thread utama.
                            val bytes = try { Base64.decode(b64, Base64.DEFAULT) } catch (_: IllegalArgumentException) { null }
                            val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                            if (bmp != null && compatNow) compatFrame = bmp.asImageBitmap()
                        },
                    ),
                    "Android",
                )
                web.loadUrl("file:///android_asset/camera/webrtc.html")
                web
            },
            onRelease = { v ->
                val w = v as? WebView ?: return@AndroidView
                holder.view = null
                val gone = holder.destroyed
                holder.destroyed = true
                runCatching {
                    w.removeJavascriptInterface("Android")
                    if (!gone) w.loadUrl("about:blank")
                    w.destroy()
                }
            },
        )
        val f = compatFrame
        if (compatOn && f != null) {
            Image(f, contentDescription = "Video kamera printer", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

/** Frame video berisi gambar: cek apakah layar benar-benar menampilkannya; bila hitam, pakai mode kompatibilitas. */
private suspend fun checkBlank(holder: WebRtcHolder, hostView: View, cam: CameraController) {
    if (holder.checked || cam.compat != null) return
    holder.checked = true
    delay(1_500)
    val rect = holder.bounds ?: return
    val window = hostView.context.findWindow() ?: return
    if (rect.width() < 8 || rect.height() < 8 || holder.destroyed) return
    val mean = pixelMean(window, rect) ?: return
    if (mean < BLANK_LUMA) {
        cam.compatDetected()
    }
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

// ---------------------------------------------------------------- MJPEG

private class Frame(val bitmap: Bitmap, val seq: Long)

@Composable
private fun MjpegView(endpoint: CameraEndpoint.Mjpeg, cam: CameraController, session: Int, modifier: Modifier) {
    var frame by remember(endpoint) { mutableStateOf<Frame?>(null) }
    LaunchedEffect(endpoint) {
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
        if (error != null) cam.streamFailed(session, error, wasPlaying = shown)
    }
    DisposableEffect(endpoint) { onDispose { frame = null } }
    val f = frame
    if (f == null) {
        Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = SharxGreen)
        }
    } else {
        // seq dibaca agar setiap frame baru menggambar ulang walau objek bitmap dipakai ulang.
        val image = remember(f.seq) { f.bitmap.asImageBitmap() }
        Image(image, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier.semantics { contentDescription = "Video kamera printer" })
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
