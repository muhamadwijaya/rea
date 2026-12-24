package com.filatune.k2.ui.printer

import android.webkit.WebView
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.filatune.k2.backend.printer.camera.CameraEndpoint
import com.filatune.k2.backend.printer.camera.CameraMode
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

/** Panel kamera lengkap satu printer (video + pengaturan). */
@Composable
fun CameraPanel(cam: CameraController, host: String, light: Boolean? = null, onLight: ((Boolean) -> Unit)? = null) {
    Panel(accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(VideoCamIcon, contentDescription = null, tint = SharxGreen, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Kamera printer", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            CameraStatePill(cam)
        }
        Spacer(Modifier.height(8.dp))
        CameraView(cam, host, Modifier.fillMaxWidth())
        CameraControls(cam, host, light, onLight)
    }
}

@Composable
fun CameraStatePill(cam: CameraController) {
    when (cam.state) {
        CameraState.Off -> Pill("Mati", TextLow)
        is CameraState.Probing -> Pill("Mencari", Amber)
        is CameraState.Live -> Pill(if (cam.detail != null) "Live" else "Menyambung", if (cam.detail != null) Mint else Amber)
        is CameraState.Failed -> Pill("Gagal", Coral)
    }
}

/**
 * Kotak video 16:9 satu kamera dengan tombol layar penuh. [compact] = kotak kecil di grid kamera
 * (pesan gagal diringkas, tombol nyalakan di tengah).
 */
@Composable
fun CameraView(cam: CameraController, host: String, modifier: Modifier, title: String? = null, compact: Boolean = false) {
    val state = cam.state
    // WebView tidak dipotong sudut membulat: pada sebagian HP isi WebView yang dipotong tampil hitam.
    val webRtc = state is CameraState.Live && state.endpoint is CameraEndpoint.WebRtc
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .then(if (webRtc) Modifier else Modifier.clip(RoundedCornerShape(12.dp)))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state is CameraState.Live && cam.fullscreen -> Text("Ditampilkan di layar penuh", color = TextMid, fontSize = 12.sp)
            compact && (state == CameraState.Off || state is CameraState.Failed) -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (state is CameraState.Failed) "Kamera gagal" else "Kamera mati", color = if (state is CameraState.Failed) Coral else TextLow, fontSize = 12.sp)
                TextButton(onClick = { cam.start(host) }) { Text(if (state is CameraState.Failed) "Coba lagi" else "Nyalakan", color = SharxGreen, fontSize = 12.sp) }
            }
            else -> CameraSurface(cam, Modifier.fillMaxSize(), detectCompat = true)
        }
        if (state is CameraState.Live) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(if (compact) 30.dp else 36.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))) {
                IconButton(onClick = { cam.fullscreen = true }, modifier = Modifier.fillMaxSize()) {
                    Icon(FullscreenIcon, contentDescription = "Kamera layar penuh${title?.let { " $it" } ?: ""}", tint = TextHigh, modifier = Modifier.size(if (compact) 16.dp else 20.dp))
                }
            }
            val label = if (compact) title else listOfNotNull(state.endpoint.label, cam.detail).joinToString(" · ")
            if (!label.isNullOrEmpty()) {
                Text(
                    label,
                    color = TextHigh,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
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
                    listOfNotNull(title, state.endpoint.label, cam.detail).joinToString(" · "),
                    color = TextHigh,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                )
            }
        }
    }
}

/** Pengaturan satu kamera: lampu, sumber video, nyala/mati, nyala otomatis, mode kompatibilitas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraControls(cam: CameraController, host: String, light: Boolean? = null, onLight: ((Boolean) -> Unit)? = null) {
    val state = cam.state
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

/**
 * Isi kotak video sesuai status. Video sendiri dimiliki [CameraController] dan tetap tersambung walau panel
 * digulir keluar layar atau pindah tab; di sini hanya dipasang/dilepas.
 */
@Composable
private fun CameraSurface(cam: CameraController, modifier: Modifier, detectCompat: Boolean) {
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
            is CameraState.Live -> key(s.session) {
                // Sesi baru = stream baru (yang lama dilepas oleh controller).
                when (val st = remember { cam.streamFor(s) }) {
                    is WebRtcStream -> WebRtcView(st, cam, detectCompat, Modifier.fillMaxSize())
                    is MjpegStream -> MjpegView(st, Modifier.fillMaxSize())
                    null -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = SharxGreen)
                }
            }
        }
    }
}

@Composable
private fun WebRtcView(stream: WebRtcStream, cam: CameraController, detectCompat: Boolean, modifier: Modifier) {
    val hostView = LocalView.current
    val compatOn = cam.compat == true
    LaunchedEffect(stream, compatOn) { stream.setCompat(compatOn) }
    SideEffect { stream.detectCompat = detectCompat }
    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize().onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                stream.bounds = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
            },
            // WebView yang sama dipindah ke sini (video tidak disambung ulang).
            factory = { ctx -> stream.attach(ctx, hostView) },
            // Tampilan dilepas saja; stream tetap hidup sampai controller melepasnya.
            onRelease = {},
        )
        val f = stream.compatFrame
        if (compatOn && f != null) {
            Image(f, contentDescription = "Video kamera printer", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

@Composable
private fun MjpegView(stream: MjpegStream, modifier: Modifier) {
    DisposableEffect(stream) {
        val hide = stream.show()
        onDispose { hide() }
    }
    val f = stream.frame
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
