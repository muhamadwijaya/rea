package com.sharx.code.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sharx.code.backend.model.LanguageGroup

// Palet SHARX CODE: biru navy + kuning muda + merah muda
val Navy950 = Color(0xFF081325)
val Navy900 = Color(0xFF0B1D3A)
val Navy850 = Color(0xFF0F2446)
val Navy800 = Color(0xFF12294F)
val Navy700 = Color(0xFF1B3A6B)
val Navy600 = Color(0xFF27508F)
val Navy400 = Color(0xFF7D8FB3)
val Ink = Color(0xFFE8EEF9)
val InkMuted = Color(0xFFB8C4DE)
val YellowLight = Color(0xFFFFE58F)
val YellowSoft = Color(0xFFFFF3C4)
val RedLight = Color(0xFFFF9B9B)
val RedSoft = Color(0xFFFFD6D6)
val BlueLight = Color(0xFF9CC3FF)
val EditorBg = Color(0xFF071022)

/** Warna aksen per kelompok: UI = kuning muda, Backend = merah muda. */
fun LanguageGroup.accent(): Color = when (this) {
    LanguageGroup.UI -> YellowLight
    LanguageGroup.BACKEND -> RedLight
}

fun parseHex(hex: String, fallback: Color = YellowLight): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)

private val SharxColors = darkColorScheme(
    primary = YellowLight,
    onPrimary = Navy900,
    primaryContainer = Navy700,
    onPrimaryContainer = YellowLight,
    secondary = RedLight,
    onSecondary = Navy900,
    secondaryContainer = Color(0xFF4A2638),
    onSecondaryContainer = RedSoft,
    tertiary = BlueLight,
    onTertiary = Navy900,
    background = Navy950,
    onBackground = Ink,
    surface = Navy900,
    onSurface = Ink,
    surfaceVariant = Navy800,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Navy950,
    surfaceContainerLow = Navy900,
    surfaceContainer = Navy850,
    surfaceContainerHigh = Navy800,
    surfaceContainerHighest = Navy700,
    outline = Navy600,
    outlineVariant = Navy700,
    error = RedLight,
    onError = Navy900,
    inverseSurface = YellowSoft,
    inverseOnSurface = Navy900,
)

val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp, color = Ink)

private val base = Typography()
private val SharxTypography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold),
)

private val SharxShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun SharxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SharxColors, typography = SharxTypography, shapes = SharxShapes, content = content)
}
