package com.filatune.k2.ui.printer

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.components.VideoCamIcon
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraPanel(cam: CameraController, host: String) {
    val state = cam.state
    Panel(accent = Cyan) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(VideoCamIcon, contentDescription = null, tint = Cyan, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Kamera printer", color = Cyan, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            when (state) {
                CameraState.Off -> Pill("Mati", TextLow)
                is CameraState.Probing -> Pill("Mencari", Amber)
                is CameraState.Live -> Pill(if (cam.detail != null) "Live" else "Menyambung", if (cam.detail != null) Mint else Amber)
                is CameraState.Failed -> Pill("Gagal", Coral)
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state is CameraState.Live && cam.fullscreen -> Text("Ditampilkan di layar penuh", color = TextMid, fontSize = 13.sp)
                else -> CameraSurface(cam, Modifier.fillMaxSize())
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
        Spacer(Modifier.height(8.dp))
        Text("Sumber video", color = TextMid, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Cyan.copy(alpha = 0.22f), selectedLabelColor = Cyan, labelColor = TextHigh)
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
            OutlinedButton(onClick = { cam.stop() }, modifier = Modifier.fillMaxWidth()) { Text("Matikan kamera") }
        }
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
                CameraSurface(cam, Modifier.fillMaxSize())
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

/** Isi kotak video sesuai status; stream hanya berjalan saat aplikasi terlihat. */
@Composable
private fun CameraSurface(cam: CameraController, modifier: Modifier) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    Box(modifier.testTag("camera-surface"), contentAlignment = Alignment.Center) {
        when (val s = cam.state) {
            CameraState.Off -> Text("Kamera mati", color = TextLow, fontSize = 13.sp)
            is CameraState.Probing -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = Cyan)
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
                    is CameraEndpoint.WebRtc -> WebRtcView(e, cam.client, Modifier.fillMaxSize(), onDetail = { cam.detail = it }) { cam.streamFailed(s.session, it) }
                    is CameraEndpoint.Mjpeg -> MjpegView(e, cam.client, Modifier.fillMaxSize(), onDetail = { cam.detail = it }) { cam.streamFailed(s.session, it) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- WebRTC

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebRtcView(endpoint: CameraEndpoint.WebRtc, client: OkHttpClient, modifier: Modifier, onDetail: (String?) -> Unit, onFailed: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val failed by rememberUpdatedState(onFailed)
    val detail by rememberUpdatedState(onDetail)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false // aset aplikasi (file:///android_asset) tetap bisa dibuka
                settings.allowContentAccess = false
                settings.setGeolocationEnabled(false)
                webViewClient = object : WebViewClient() {
                    // Halaman lokal tidak boleh berpindah ke alamat lain.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                }
                webChromeClient = WebChromeClient()
                val view = this
                addJavascriptInterface(
                    WebRtcBridge(
                        onOffer = { sdp ->
                            scope.launch {
                                try {
                                    val answer = CrealityWebRtcSignaling.exchange(client, endpoint.signalUrl, sdp)
                                    view.evaluateJavascript("window.onAnswer(${JSONObject.quote(answer)})", null)
                                } catch (e: CameraException) {
                                    view.evaluateJavascript("window.onSignalError(${JSONObject.quote(e.message ?: "gagal")})", null)
                                }
                            }
                        },
                        onState = { s ->
                            scope.launch {
                                when {
                                    s.startsWith("playing:") -> detail(s.removePrefix("playing:").replace('x', '×'))
                                    s.startsWith("failed:") -> failed(s.removePrefix("failed:"))
                                }
                            }
                        },
                    ),
                    "Android",
                )
                loadUrl("file:///android_asset/camera/webrtc.html")
            }
        },
        onRelease = { w ->
            w.removeJavascriptInterface("Android")
            w.loadUrl("about:blank")
            w.destroy()
        },
    )
}

/** Jembatan JS → Kotlin untuk halaman aset `camera/webrtc.html` (dipanggil di thread JavaBridge). */
private class WebRtcBridge(private val onOffer: (String) -> Unit, private val onState: (String) -> Unit) {
    @JavascriptInterface
    fun offer(sdp: String) = onOffer(sdp)

    @JavascriptInterface
    fun state(s: String) = onState(s)
}

// ---------------------------------------------------------------- MJPEG

private class Frame(val bitmap: Bitmap, val seq: Long)

@Composable
private fun MjpegView(endpoint: CameraEndpoint.Mjpeg, client: OkHttpClient, modifier: Modifier, onDetail: (String?) -> Unit, onFailed: (String) -> Unit) {
    var frame by remember(endpoint) { mutableStateOf<Frame?>(null) }
    val failed by rememberUpdatedState(onFailed)
    val detail by rememberUpdatedState(onDetail)
    LaunchedEffect(endpoint) {
        val error = withContext(Dispatchers.IO) {
            try {
                openMjpeg(client, endpoint.streamUrl).use { r ->
                    val reader = MjpegReader(r.body!!.byteStream(), r.header("Content-Type"))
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
                        windowFrames++
                        val now = SystemClock.elapsedRealtime()
                        if (now - windowStart >= 1000) {
                            val fps = windowFrames * 1000.0 / (now - windowStart)
                            detail("${bmp.width}×${bmp.height} · ${"%.0f".format(java.util.Locale.US, fps)} fps")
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
            }
        }
        if (error != null) failed(error)
    }
    DisposableEffect(endpoint) { onDispose { frame = null } }
    val f = frame
    if (f == null) {
        Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = Cyan)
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
