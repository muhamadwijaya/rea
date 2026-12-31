package id.studio3d.app.ui

import androidx.compose.foundation.layout.height
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Tulisan utama di atas latar gelap. */
val Ink = Color(0xFFF2F5FF)
val Muted = Color(0xFFA6B5D3)
val Paper = Color(0xFF020A1E)
val Line = Color(0xFF1B3260)
val Danger = Color(0xFFFF7F88)
val Sun = Color(0xFFFFD21F)
val Neon = Color(0xFFFF1F3D)
val Rim = Color(0xFF24508F)
val Sky = Color(0xFF8AB8FF)
/** Tulisan gelap di atas kuning atau putih. */
val Coal = Color(0xFF0B1220)
/** Warna tiap platform yang tetap terbaca di latar gelap; ruang 3D memakai [Platform.accent]. */
val Platform.color get() = when (media) { Media.INSTAGRAM -> Color(0xFFD070E8); Media.FACEBOOK -> Color(0xFF5B9BFF); else -> Color(accent or (0xFF shl 24)) }

private val indonesian = Locale("id", "ID")
fun Long.compact(): String = when {
    this >= 1_000_000 -> String.format(indonesian, "%.1f jt", this / 1e6)
    this >= 10_000 -> String.format(indonesian, "%.1f rb", this / 1e3)
    else -> NumberFormat.getIntegerInstance(indonesian).format(this)
}
fun Long.at(pattern: String): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, indonesian))

@Composable
fun StudioTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Neon, onPrimary = Color.White, background = Paper, onBackground = Ink, surface = Color(0xFF071635), onSurface = Ink,
        onSurfaceVariant = Muted, surfaceVariant = Color(0xFF12264C), outline = Color(0xFF5872A3), outlineVariant = Line, error = Danger, onError = Coal,
        secondaryContainer = Sun, onSecondaryContainer = Coal, surfaceContainer = Color(0xFF071635), surfaceContainerHigh = Color(0xFF0B1D42), surfaceContainerHighest = Color(0xFF16294F), surfaceContainerLow = Color(0xFF071635),
    ),
    typography = Typography().run {
        copy(
            headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Black, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp),
            titleLarge = titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
            titleMedium = titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            bodyMedium = bodyMedium.copy(letterSpacing = 0.sp, lineHeight = 21.sp),
        )
    },
) { CompositionLocalProvider(LocalContentColor provides Ink, content) } // Latarnya digambar sendiri, jadi warna teks tidak bisa ditebak dari Surface.

/** Isi yang terus bertambah diberi [frame]: tingginya tetap dan digulir di dalamnya, supaya halamannya tidak ikut memanjang. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}, frame: Dp? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            val arrange = LocalArrange.current
            Text(title, Modifier.weight(1f).then(if (arrange == null) Modifier else Modifier.pointerInput(arrange) { detectTapGestures(onLongPress = { arrange() }) }), style = MaterialTheme.typography.titleLarge)
            action()
        }
        if (frame == null) content() else Frame(frame, content = content)
    }
}

private val Round = RoundedCornerShape(18.dp)
private val Deep = Brush.verticalGradient(listOf(Color(0xFF0A2149), Color(0xFF04122E)))
private val Edge = Brush.verticalGradient(listOf(Color(0xFF2C5DA6), Color(0xFF15305F)))

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().heightIn(min = LocalFill.current ?: 0.dp).clip(Round).background(Deep).border(1.dp, Edge, Round).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) { CompositionLocalProvider(LocalFill provides null) { content() } }

/** Jarak kartu di dalam [Roll]. */
fun Modifier.card() = padding(horizontal = 8.dp, vertical = 4.dp)

/** Tinggi bingkai: ukuran pilihan pemilik mengalahkan [max] bawaannya. */
@Composable private fun Modifier.framed(max: Dp) = fillMaxWidth().then(LocalTall.current?.let { Modifier.height((it - 62.dp).coerceAtLeast(96.dp)) } ?: Modifier.heightIn(max = max)).clip(Round).background(Color(0x66030C22)).border(1.dp, Edge, Round)
/** Batang gulir di tepi kanan; [part] mengembalikan awal dan panjang bagian yang tampak, 0..1. */
private fun Modifier.bar(part: () -> Pair<Float, Float>) = drawWithContent {
    drawContent(); val (from, long) = part(); if (long >= 0.999f) return@drawWithContent
    val w = 3.dp.toPx(); val room = size.height - 16.dp.toPx(); val h = (room * long).coerceAtLeast(24.dp.toPx())
    drawRoundRect(Rim, Offset(size.width - w - 3.dp.toPx(), 8.dp.toPx()), Size(w, room), CornerRadius(w)); drawRoundRect(Sun, Offset(size.width - w - 3.dp.toPx(), 8.dp.toPx() + (room - h) * from.coerceIn(0f, 1f)), Size(w, h), CornerRadius(w))
}

internal fun Modifier.bar(s: ScrollState) = bar { val all = s.maxValue + s.viewportSize; if (s.maxValue in 1 until Int.MAX_VALUE) s.value.toFloat() / s.maxValue to s.viewportSize.toFloat() / all else 0f to 1f }

/** Isi bingkai memakai ukurannya sendiri, bukan ukuran kartu yang memuatnya. */
@Composable private fun Inner(content: @Composable () -> Unit) = CompositionLocalProvider(LocalTall provides null, LocalFill provides null, content = content)

/** Bingkai setinggi [max] yang isinya digulir sendiri. */
@Composable
fun Frame(max: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val s = rememberScrollState()
    Column(
        modifier.framed(max).bar(s).verticalScroll(s).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { Inner { content() } }
}

/** Seperti [Frame] untuk daftar panjang: hanya yang tampak yang digambar. Kosong bila tidak ada isinya. */
@Composable
fun <T> Roll(all: List<T>, key: ((T) -> Any)? = null, max: Dp = 440.dp, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    if (all.isEmpty()) return
    val s = rememberLazyListState()
    LazyColumn(
        modifier.padding(horizontal = 16.dp).padding(top = 10.dp).framed(max).bar {
            val seen = s.layoutInfo.visibleItemsInfo; val n = s.layoutInfo.totalItemsCount
            if (n == 0 || seen.isEmpty() || !s.canScrollForward && !s.canScrollBackward) 0f to 1f else {
                val whole = seen.size.toFloat().coerceAtLeast(1f); val at = s.firstVisibleItemIndex + s.firstVisibleItemScrollOffset / seen.first().size.coerceAtLeast(1).toFloat()
                (if (!s.canScrollForward) 1f else at / (n - whole + 1).coerceAtLeast(1f)) to (whole / n).coerceAtMost(0.95f)
            }
        }, s, contentPadding = PaddingValues(vertical = 4.dp),
    ) { items(all, key) { Inner { row(it) } } }
}

@Composable
fun Slider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, onValueChangeFinished: (() -> Unit)? = null) = androidx.compose.material3.Slider(
    value, onValueChange, modifier, valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished,
    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Neon, activeTickColor = Color(0x99FFFFFF), inactiveTrackColor = Color(0xFF1D3767), inactiveTickColor = Color(0xFF6F8BC2)),
)

/** Tombol teks biru dan tombol bergaris; warna merah hanya untuk tindakan utama dan yang berbahaya. */
@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.textButtonColors(contentColor = Sky), content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.TextButton(onClick, modifier, enabled, colors = colors, content = content)
@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.OutlinedButton(onClick, modifier, enabled, colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink), border = BorderStroke(1.dp, if (enabled) Color(0xFF3F6DB5) else Line), content = content)

@Composable fun Body(text: String, modifier: Modifier = Modifier, color: Color = Ink, style: TextStyle = MaterialTheme.typography.bodyMedium) = Text(text, modifier, color = color, style = style)
@Composable fun Note(text: String, modifier: Modifier = Modifier, color: Color = Muted) = Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall)

/** Angka-angka ringkas sebaris; di kartu setengah lebar menjadi dua per baris. */
@Composable
fun Stats(vararg all: Pair<String, String>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (row in all.toList().chunked(if (LocalNarrow.current) 2 else 4)) Row { for ((label, v) in row) Column(Modifier.weight(1f)) { Text(v, style = MaterialTheme.typography.titleLarge); Note(label) } }
}

/** Wajah karyawan: mata terbuka dan berkedip saat bekerja, terpejam saat menunggu tugas. */
@Composable
fun RobotFace(color: Color, awake: Boolean, size: Dp = 44.dp) {
    val blink by if (awake) rememberInfiniteTransition(label = "kedip").animateFloat(
        1f, 1f, infiniteRepeatable(keyframes { durationMillis = 3200; 1f at 0; 1f at 2900; 0.1f at 3020; 1f at 3140 }, RepeatMode.Restart), label = "kedip",
    ) else remember { mutableStateOf(0f) }
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 44
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) = drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
        box(20.5f, 3f, 3f, 8f, 1f, color)
        drawCircle(if (awake) Sun else color, 3.6f * u, Offset(22 * u, 4.5f * u))
        box(1f, 19f, 5f, 11f, 2f, color); box(38f, 19f, 5f, 11f, 2f, color)
        box(4f, 9f, 36f, 32f, 9f, color)
        box(9f, 16f, 26f, 16f, 5f, Coal)
        val h = if (awake) 8f * blink else 1.8f
        box(13f, 24f - h / 2, 6f, h.coerceAtLeast(1f), 3f, Color.White); box(25f, 24f - h / 2, 6f, h.coerceAtLeast(1f), 3f, Color.White)
    }
}

@Composable
fun Field(label: String, value: String, hint: String = "", secret: Boolean = false, lines: Int = 1, onChange: (String) -> Unit) {
    // Teks dipegang lokal supaya kursor tidak melompat ketika state ditulis ke disk.
    var text by remember(label) { mutableStateOf(value) }
    OutlinedTextField(
        text, { text = it; onChange(it) }, Modifier.fillMaxWidth(), label = { Text(label) },
        supportingText = if (hint.isEmpty()) null else ({ Text(hint) }), singleLine = lines == 1, minLines = lines,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, shape = RoundedCornerShape(12.dp),
    )
}
