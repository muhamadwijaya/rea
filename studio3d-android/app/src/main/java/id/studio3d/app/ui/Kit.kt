package id.studio3d.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
import id.studio3d.app.core.Platform
import id.studio3d.app.render.accent
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val Ink = Color(0xFF1B2130)
val Muted = Color(0xFF5B6475)
val Paper = Color(0xFFEDF0F5)
val Line = Color(0xFFD9DEE7)
val Danger = Color(0xFFB42B2C)
val Sun = Color(0xFFFFC928)
val Platform.color get() = Color(accent() or (0xFF shl 24))

private val indonesian = Locale("id", "ID")
fun Long.compact(): String = when {
    this >= 1_000_000 -> String.format(indonesian, "%.1f jt", this / 1e6)
    this >= 10_000 -> String.format(indonesian, "%.1f rb", this / 1e3)
    else -> NumberFormat.getIntegerInstance(indonesian).format(this)
}
fun Long.at(pattern: String): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, indonesian))

@Composable
fun StudioTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = Ink, onPrimary = Color.White, background = Paper, onBackground = Ink, surface = Color.White, onSurface = Ink,
        onSurfaceVariant = Muted, surfaceVariant = Paper, outline = Color(0xFF8A93A3), outlineVariant = Line, error = Danger,
        secondaryContainer = Color(0xFFDFE4EC), onSecondaryContainer = Ink, surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    ),
    typography = Typography().run {
        copy(
            headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Black, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp),
            titleLarge = titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
            titleMedium = titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            bodyMedium = bodyMedium.copy(letterSpacing = 0.sp, lineHeight = 21.sp),
        )
    },
    content = content,
)

@Composable
fun Section(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            action()
        }
        content()
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
)

@Composable fun Body(text: String, modifier: Modifier = Modifier, color: Color = Ink, style: TextStyle = MaterialTheme.typography.bodyMedium) = Text(text, modifier, color = color, style = style)
@Composable fun Note(text: String, modifier: Modifier = Modifier, color: Color = Muted) = Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall)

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
        box(9f, 16f, 26f, 16f, 5f, Ink)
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
