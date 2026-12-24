package com.filatune.k2.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.filatune.k2.backend.diag.Diagnostics
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.ui.components.FullscreenIcon
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextMid
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Status kamera & interaksi satu viewer; dibagi antara tampilan biasa dan layar penuh.
 * Kamera adalah state Compose, tetapi hanya dibaca di snapshotFlow → menggeser model
 * tidak merekomposisi layar.
 */
@Stable
class ViewerController {
    var camera by mutableStateOf(OrbitCamera())
    var interacting by mutableStateOf(false)
        private set
    var autoRotate by mutableStateOf(false)
    /** Petunjuk gestur disembunyikan setelah pengguna pertama kali menyentuh. */
    var touched by mutableStateOf(false)
        private set
    var fullscreen by mutableStateOf(false)
    /** GPU gagal (shader/memori) → pakai renderer cadangan. */
    var gpuFailed by mutableStateOf<String?>(null)
    /** FPS terukur selama animasi live/simulasi; null = sedang diam (menggambar hanya saat berubah). */
    var fps by mutableStateOf<Float?>(null)
        internal set

    internal var aspect = 1.4f
    private var home = camera
    private var homeKey: Any? = null
    private var userMoved = false
    private var box = floatArrayOf(140f, 140f, 0f, 160f, 160f, 20f)
    private var inertia: Job? = null
    private var gen = 0

    /**
     * Atur bingkai awal untuk objek [key] dengan kotak dunia [minX]..[maxZ].
     * Objek baru → kamera langsung pindah; objek sama → hanya bila pengguna belum memutar.
     */
    fun frame(key: Any?, minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float) {
        box = floatArrayOf(minX, minY, minZ, maxX, maxY, maxZ)
        if (key != homeKey) {
            homeKey = key
            userMoved = false
            stopInertia()
            home = OrbitCamera.framing(minX, minY, minZ, maxX, maxY, maxZ, aspect = aspect)
        } else {
            home = OrbitCamera.framing(minX, minY, minZ, maxX, maxY, maxZ, home.azimuth, home.elevation, aspect)
        }
        if (!userMoved) camera = home
    }

    /** Ukuran layar berubah (mis. layar penuh) → hitung ulang jarak bila belum diubah pengguna. */
    internal fun updateAspect(a: Float) {
        if (a <= 0f || kotlin.math.abs(a - aspect) < 0.01f) return
        aspect = a
        home = OrbitCamera.framing(box[0], box[1], box[2], box[3], box[4], box[5], home.azimuth, home.elevation, aspect)
        if (!userMoved) camera = home
    }

    fun reset() {
        stopInertia()
        home = OrbitCamera.framing(box[0], box[1], box[2], box[3], box[4], box[5], aspect = aspect)
        camera = home
        userMoved = false
    }

    fun preset(p: ViewPreset) {
        stopInertia()
        camera = OrbitCamera.framing(box[0], box[1], box[2], box[3], box[4], box[5], p.azimuth, p.elevation, aspect)
        userMoved = true
    }

    /** Tampilkan seluruh plat 300 × 300 mm untuk melihat posisi model. */
    fun showPlate() {
        stopInertia()
        camera = OrbitCamera.framing(0f, 0f, 0f, K2Pro.BUILD_X.toFloat(), K2Pro.BUILD_Y.toFloat(), 30f, camera.azimuth, max(camera.elevation, 30f), aspect)
        userMoved = true
    }

    internal fun begin() {
        stopInertia()
        autoRotate = false
        touched = true
        interacting = true
    }

    internal fun end() {
        interacting = false
    }

    internal fun orbitBy(dx: Float, dy: Float, width: Float) {
        camera = camera.orbit(dx, dy, width)
        userMoved = true
    }

    internal fun panBy(dx: Float, dy: Float, height: Float) {
        camera = camera.pan(dx, dy, height)
        userMoved = true
    }

    internal fun zoomBy(f: Float) {
        camera = camera.zoom(f)
        userMoved = true
    }

    /** Lanjutkan putaran setelah jari dilepas, melambat secara halus. */
    internal fun fling(scope: CoroutineScope, vx: Float, vy: Float, width: Float) {
        stopInertia()
        if (hypot(vx, vy) < 250f) { interacting = false; return }
        val my = ++gen
        interacting = true
        inertia = scope.launch {
            var x = vx; var y = vy
            var last = withFrameNanos { it }
            try {
                while (hypot(x, y) > 40f) {
                    val now = withFrameNanos { it }
                    val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                    last = now
                    orbitBy(x * dt, y * dt, width)
                    val d = exp(-3.2f * dt)
                    x *= d; y *= d
                }
            } finally {
                if (my == gen) interacting = false
            }
        }
    }

    private fun stopInertia() {
        gen++
        inertia?.cancel()
        inertia = null
    }
}

/**
 * Viewer 3D: GPU (OpenGL ES 2.0) bila ada, selain itu renderer perangkat lunak.
 * Satu jari = putar 360°, dua jari = geser, cubit = zoom, ketuk dua kali = reset.
 * [frame] dibaca di snapshotFlow; state yang dibacanya memicu gambar ulang tanpa rekomposisi.
 */
@Composable
fun Viewer3D(
    controller: ViewerController,
    frame: () -> ViewerFrame?,
    modifier: Modifier = Modifier,
    description: String,
    onFullscreen: (() -> Unit)? = null,
    /** Ketuk sekali di viewer (mis. mode cat): posisi piksel & ukuran viewer. Ketuk dua kali tidak mereset kamera. */
    onTap: ((Offset, IntSize) -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val tap = rememberUpdatedState(onTap)
    val gpu = remember { GlSupport.available(context) }
    val current = rememberUpdatedState(frame)
    val scope = rememberCoroutineScope()

    LaunchedEffect(controller.autoRotate) {
        if (!controller.autoRotate) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now
            val c = controller.camera
            controller.camera = c.copy(azimuth = (c.azimuth + 28f * dt) % 360f)
        }
    }

    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Navy950)
            .onSizeChanged { if (it.height > 0) controller.updateAspect(it.width.toFloat() / it.height) }
            .semantics { contentDescription = description },
    ) {
        if (gpu && controller.gpuFailed == null) {
            GpuLayer(controller, current)
        } else {
            SoftwareLayer(controller, current)
        }
        Box(Modifier.matchParentSize().viewerGestures(controller, scope, tap))
        Toolbar(controller, onFullscreen)
        overlay()
    }
}

@Composable
private fun GpuLayer(controller: ViewerController, frame: androidx.compose.runtime.State<() -> ViewerFrame?>) {
    var view by remember { mutableStateOf<ViewerSurfaceView?>(null) }
    AndroidView(
        factory = { ctx ->
            ViewerSurfaceView(
                ctx,
                onFailure = { msg ->
                    controller.gpuFailed = msg
                    // Renderer cadangan jauh lebih lambat: simpan alasannya di Panduan → Laporan masalah.
                    Diagnostics.record(Diagnostics.Kind.GPU, "Renderer GPU gagal, viewer memakai renderer CPU.\n$msg")
                },
                onFps = { fps -> controller.fps = fps },
            )
                .also { view = it }
        },
        modifier = Modifier.fillMaxSize(),
    )
    val v = view ?: return
    LaunchedEffect(v) {
        snapshotFlow { frame.value() }.collect { f ->
            if (f == null) return@collect
            if (f.live?.animate != true) controller.fps = null
            v.submit(f)
        }
    }
    DisposableEffect(v) { onDispose { controller.fps = null } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, v) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> v.onPause()
                Lifecycle.Event.ON_RESUME -> v.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
}

/**
 * Renderer cadangan: digambar di thread latar ke bitmap (dua buffer bergantian).
 * Selama live/simulasi berjalan, digambar ulang terus (secepat CPU mampu, maks ±30 fps).
 */
@Composable
private fun SoftwareLayer(controller: ViewerController, frame: androidx.compose.runtime.State<() -> ViewerFrame?>) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    val renderer = remember { SoftwareRenderer() }
    LaunchedEffect(size) {
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        val w = min(size.width, 720)
        val h = max(1, size.height * w / size.width)
        val buffers = arrayOf(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
        var next = 0
        snapshotFlow { frame.value() }.conflate().collectLatest { f ->
            if (f == null) return@collectLatest
            val animate = f.live?.animate == true
            if (!animate) controller.fps = null
            var frames = 0
            var since = System.nanoTime()
            do {
                val start = System.nanoTime()
                val px = withContext(Dispatchers.Default) { renderer.render(f, w, h, f.interacting || animate, start) }
                val bmp = buffers[next]
                next = 1 - next
                bmp.setPixels(px, 0, w, 0, 0, w, h)
                image = bmp.asImageBitmap()
                if (!animate) break
                frames++
                val now = System.nanoTime()
                if (now - since >= 1_000_000_000L) {
                    controller.fps = frames * 1e9f / (now - since)
                    frames = 0; since = now
                }
                // Jeda minimal agar UI tetap lancar; dijalankan di Default supaya jam uji Compose tidak ikut maju.
                withContext(Dispatchers.Default) { delay(max(4L, 33L - (now - start) / 1_000_000L)) }
            } while (true)
        }
    }
    DisposableEffect(Unit) { onDispose { controller.fps = null } }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .testTag("viewer-sw")
            .semantics { stateDescription = if (image == null) "memuat" else "siap" },
        contentAlignment = Alignment.Center,
    ) {
        val img = image
        if (img == null) {
            CircularProgressIndicator(color = SharxGreen)
        } else {
            Image(img, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
    }
}

private fun Modifier.viewerGestures(
    controller: ViewerController,
    scope: CoroutineScope,
    tap: androidx.compose.runtime.State<((Offset, IntSize) -> Unit)?>,
): Modifier = this
    .pointerInput(controller) {
        var lastTap = 0L
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            controller.begin()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var pointers = 1
            var multi = false
            var lastCentroid = down.position
            var lastSpan = 0f
            var moved = 0f
            val slop = viewConfiguration.touchSlop
            var upTime = down.uptimeMillis
            while (true) {
                val ev = awaitPointerEvent()
                val pressed = ev.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    upTime = ev.changes.firstOrNull()?.uptimeMillis ?: upTime
                    ev.changes.forEach { it.consume() }
                    break
                }
                var cx = 0f; var cy = 0f
                pressed.forEach { cx += it.position.x; cy += it.position.y }
                val centroid = Offset(cx / pressed.size, cy / pressed.size)
                val span = if (pressed.size > 1) pressed.sumOf { (it.position - centroid).getDistance().toDouble() }.toFloat() / pressed.size else 0f
                if (pressed.size != pointers) {
                    pointers = pressed.size
                    if (pointers > 1) multi = true
                    lastCentroid = centroid
                    lastSpan = span
                    tracker.resetTracking()
                } else {
                    val d = centroid - lastCentroid
                    moved += d.getDistance()
                    if (pointers == 1) {
                        if (moved > slop || multi) controller.orbitBy(d.x, d.y, size.width.toFloat())
                        tracker.addPosition(pressed[0].uptimeMillis, pressed[0].position)
                    } else {
                        controller.panBy(d.x, d.y, size.height.toFloat())
                        if (lastSpan > 1f && span > 1f) controller.zoomBy(span / lastSpan)
                    }
                    lastCentroid = centroid
                    lastSpan = span
                }
                ev.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            when {
                !multi && moved <= slop -> {
                    val onTap = tap.value
                    if (onTap != null) onTap(down.position, size)
                    else if (upTime - lastTap < 320) { controller.reset(); lastTap = 0L } else lastTap = upTime
                    controller.end()
                }
                !multi -> {
                    val v = tracker.calculateVelocity()
                    controller.fling(scope, v.x, v.y, size.width.toFloat())
                }
                else -> controller.end()
            }
        }
    }
    .pointerInput(controller) {
        // Roda mouse / touchpad (Chromebook, emulator) = zoom.
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                if (ev.type == PointerEventType.Scroll) {
                    val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (dy != 0f) controller.zoomBy(if (dy > 0) 0.88f else 1.14f)
                    ev.changes.forEach { it.consume() }
                }
            }
        }
    }

@Composable
private fun BoxScope.Toolbar(controller: ViewerController, onFullscreen: (() -> Unit)?) {
    controller.fps?.let { fps ->
        Text(
            "LIVE · ${fps.roundToInt()} fps",
            color = SharxGreen,
            fontSize = 10.sp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xCC0B0F14))
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .semantics { contentDescription = "Kecepatan gambar ${fps.roundToInt()} frame per detik" },
        )
    }
    if (!controller.touched) {
        Text(
            "1 jari: putar 360° · 2 jari: geser\ncubit: zoom · ketuk 2×: reset",
            color = TextHigh,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 8.dp, top = 8.dp, end = 48.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xAA0B0F14))
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
    Column(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
        ToolButton(onClick = { controller.autoRotate = !controller.autoRotate }, active = controller.autoRotate, label = "Putar otomatis") {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        ToolButton(onClick = { controller.reset() }, label = "Reset tampilan") {
            Icon(Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        if (onFullscreen != null) {
            ToolButton(onClick = onFullscreen, label = "Layar penuh") {
                Icon(FullscreenIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
    Row(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ViewPreset.entries.forEach { p -> PresetPill(p.label) { controller.preset(p) } }
        PresetPill("Plat") { controller.showPlate() }
    }
}

@Composable
private fun ToolButton(onClick: () -> Unit, label: String, active: Boolean = false, icon: @Composable () -> Unit) {
    Box(
        Modifier
            .padding(2.dp)
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) SharxGreen.copy(alpha = 0.35f) else Color(0xAA161D26))
            .clickable(onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides if (active) SharxGreen else TextHigh) { icon() }
    }
}

@Composable
private fun PresetPill(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = TextHigh,
        fontSize = 11.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xAA161D26))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

/**
 * Viewer layar penuh (dialog): kamera yang sama dengan tampilan biasa, ditambah kontrol di bawah.
 */
@Composable
fun FullscreenViewer(
    controller: ViewerController,
    title: String,
    frame: () -> ViewerFrame?,
    description: String,
    onTap: ((Offset, IntSize) -> Unit)? = null,
    controls: @Composable ColumnScope.() -> Unit = {},
) {
    Dialog(
        onDismissRequest = { controller.fullscreen = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(Navy950).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = TextHigh, modifier = Modifier.weight(1f).padding(start = 8.dp), fontSize = 16.sp)
                IconButton(onClick = { controller.fullscreen = false }) {
                    Icon(Icons.Filled.Close, contentDescription = "Tutup layar penuh", tint = TextMid)
                }
            }
            Viewer3D(controller, frame, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp), description, onTap = onTap)
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), content = controls)
        }
    }
}

/** Pengganti viewer biasa saat layar penuh terbuka (hemat memori GPU: satu konteks saja). */
@Composable
fun ViewerPlaceholder(modifier: Modifier, onClose: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Navy950).clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Text("Sedang dibuka di layar penuh", color = TextMid, fontSize = 12.sp)
    }
}
