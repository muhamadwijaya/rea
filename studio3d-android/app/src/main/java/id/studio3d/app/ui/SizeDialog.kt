package id.studio3d.app.ui

import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Platform
import id.studio3d.app.media.Fitting3D
import id.studio3d.app.media.Office3D
import id.studio3d.app.media.Peer
import id.studio3d.app.media.Stage3D
import kotlin.math.roundToInt
import kotlin.math.tan

/** Batas yang sama dengan SMALLEST dan LARGEST di core/src/company.rs. */
private const val SMALLEST = 0.4f
private const val LARGEST = 1.6f

/** Rekan satu tim untuk pembanding; yang punya karakter sendiri didahulukan, tetapi satu robot selalu ikut sebagai patokan. */
internal fun colleagues(s: AppState, e: Employee): List<Peer> {
    val team = s.staff.filter { it.id != e.id && it.platform == e.platform }
    fun peer(x: Employee) = Peer(x.name, x.character, s.figures[x.character]?.size ?: 1f)
    val own = team.filter { it.character.isNotEmpty() }.distinctBy { it.character }.map(::peer)
    val robots = team.filter { it.character.isEmpty() }.map(::peer)
    return (robots.take(1) + own + robots.drop(1)).ifEmpty { listOf(Peer("Robot bawaan", "", 1f)) }
}

/** Pemandu yang sekarang tampil di video, lalu robot bawaan. */
internal fun guides(s: AppState, p: Platform?): List<Peer> {
    val now = p?.let { s.mascots[it.name] } ?: s.mascots[""]
    return listOfNotNull(now?.takeIf(String::isNotEmpty)?.let { Peer("Yang sekarang", it, s.figures[it]?.size ?: 1f) }, Peer("Robot bawaan", "", 1f))
}

/** Menimbang ukuran [subject] di sebelah [others]; tidak ada yang berubah sebelum [onUse] dipanggil. */
@Composable
internal fun SizeDialog(office: Boolean, accent: Int, subject: Peer, others: List<Peer>, fresh: Boolean, onCancel: () -> Unit, onUse: (Float) -> Unit) {
    var size by remember(subject) { mutableFloatStateOf(subject.size) }
    val cm = (unit(office) * size * 100).roundToInt()
    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (office) "Ukuran di kantor" else "Ukuran di video", style = MaterialTheme.typography.titleLarge)
            Preview(office, accent, subject, others, size)
            Text(if (office) "Tinggi $cm cm" else "Tinggi ${(share(size) * 100).roundToInt()}% layar video", style = MaterialTheme.typography.titleMedium)
            Body(compare(size, others.firstOrNull(), office), color = Muted)
            Slider(size, { size = (it * 20).roundToInt() / 20f }, Modifier.fillMaxWidth().semantics { contentDescription = "Ukuran karakter" }, valueRange = SMALLEST..LARGEST)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, v) in listOf("Kecil" to 0.7f, "Sama tinggi" to (others.firstOrNull()?.size ?: 1f), "Besar" to 1.3f)) FilterChip(size == v, { size = v }, { Text(label) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onCancel) { Text("Batal") }
                Button({ onUse(size) }) { Text(if (fresh) "Pakai ukuran ini" else "Simpan ukuran") }
            }
        }
    }
}

private fun unit(office: Boolean) = if (office) Office3D.HEIGHT else Stage3D.ROBOT_HEIGHT * Stage3D.LEADING

@Composable
private fun Preview(office: Boolean, accent: Int, subject: Peer, others: List<Peer>, size: Float) {
    val context = LocalContext.current; val owner = LocalLifecycleOwner.current
    // Dibuka sesudah dialognya tampil, karena model besar butuh beberapa detik.
    var scene by remember(subject) { mutableStateOf<Fitting3D?>(null) }
    var failed by remember(subject) { mutableStateOf(false) }
    var frame by remember { mutableLongStateOf(0L) }
    val shown = remember(subject) { listOf(subject) + others.take(if (office) 2 else 1) }
    LaunchedEffect(subject) {
        withFrameNanos { }; withFrameNanos { }
        try { scene = Fitting3D(context, office, accent, shown) } catch (e: Throwable) { android.util.Log.w("Ukuran", "Pratinjau tidak tersedia", e); failed = true }
    }
    DisposableEffect(subject) { onDispose { scene?.close() } }
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        Box((if (office) Modifier.fillMaxWidth().height(330.dp) else Modifier.height(400.dp).aspectRatio(9f / 16f)).clip(shape).background(if (office) Color(0xFF1B2440) else Color(0xFFDCE6F5)), Alignment.Center) {
            val s = scene
            if (s == null) { Body(if (failed) "Pratinjau 3D tidak bisa dibuka di ponsel ini. Ukurannya tetap bisa diatur di bawah." else "Menyiapkan pembanding…", Modifier.padding(20.dp), color = if (office) Color.White else Ink); return@Box }
            LaunchedEffect(s, size) { s.size = size }
            LaunchedEffect(s) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    var last = 0L
                    while (true) withFrameNanos { now -> if (now - last >= 15_000_000) { s.frame(if (last == 0L) 0.03f else ((now - last) / 1e9f).coerceAtMost(0.1f), now); last = now; frame = now } }
                }
            }
            val measure = rememberTextMeasurer()
            val names = remember(s, size) { shown.mapIndexed { i, p -> val k = if (i == 0) size else p.size
                measure.measure("${p.name}\n${if (office) "${(unit(true) * k * 100).roundToInt()} cm" else "${(share(k) * 100).roundToInt()}%"}", TextStyle(color = Ink, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)) } }
            AndroidView(
                { c -> TextureView(c).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(t: android.graphics.SurfaceTexture, w: Int, h: Int) { s.surface(Surface(t)); s.resize(w, h) }
                        override fun onSurfaceTextureSizeChanged(t: android.graphics.SurfaceTexture, w: Int, h: Int) = s.resize(w, h)
                        override fun onSurfaceTextureDestroyed(t: android.graphics.SurfaceTexture): Boolean { s.surface(null); return true }
                        override fun onSurfaceTextureUpdated(t: android.graphics.SurfaceTexture) = Unit
                    }
                } },
                Modifier.fillMaxSize().semantics { contentDescription = "Perbandingan ukuran karakter" }
                    .drawWithContent {
                        drawContent(); if (frame == 0L) return@drawWithContent
                        val at = FloatArray(2); val pad = 6.dp.toPx(); var row = this.size.height
                        for (i in (0 until s.count).reversed()) {
                            s.head(i, at); val t = names[i]; val w = t.size.width + pad * 2; val h = t.size.height + pad
                            val x = (at[0] * this.size.width - w / 2).coerceIn(4f, (this.size.width - w - 4f).coerceAtLeast(4f)); val y = (at[1] * this.size.height - h).coerceIn(4f, row)
                            drawRoundRect(if (i == 0) Sun else Color.White.copy(alpha = 0.9f), Offset(x, y), Size(w, h), CornerRadius(8.dp.toPx())); drawText(t, topLeft = Offset(x + pad, y + pad / 2))
                        }
                    }
                    .pointerInput(s) { detectHorizontalDragGestures { c, dx -> c.consume(); s.spin += dx / this.size.width * 240 } },
            )
        }
    }
    Note("Geser gambarnya untuk memutar karakter.")
}

/** Bagian tinggi bingkai video yang diisi karakter saat ia pemandu utama. */
internal fun share(size: Float) = unit(false) * size / (2 * 6f * tan(Math.toRadians(Stage3D.FOV / 2)).toFloat())

internal fun compare(size: Float, other: Peer?, office: Boolean): String {
    val o = other ?: Peer("Robot bawaan", "", 1f); val gap = ((size / o.size - 1) * 100).roundToInt()
    val than = if (gap == 0) "Sama tinggi dengan ${o.name}" else "${kotlin.math.abs(gap)}% lebih ${if (gap > 0) "tinggi" else "pendek"} daripada ${o.name}"
    return than + when { !office && share(size) > 0.52f -> ". Kepalanya bisa keluar dari bingkai saat kamera mendekat."; office && size > 1.35f -> ". Saat duduk, kakinya bisa menembus lantai."; else -> "." }
}
