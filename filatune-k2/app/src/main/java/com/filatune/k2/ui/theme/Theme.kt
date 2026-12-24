package com.filatune.k2.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.Origin
import com.filatune.k2.backend.model.Severity

// Warna merek SHARX 3D Printing, diambil langsung dari logo.
val SharxNavy = Color(0xFF04101F)
val SharxGreen = Color(0xFF98F92A)
val SharxGreenDeep = Color(0xFF3C6A10)
val OnSharxGreen = SharxNavy

/** Merah menyala khusus tombol batal/stop, agar aksi menghentikan langsung terbaca. */
val StopRed = Color(0xFFFF1E3C)
val OnStopRed = Color.White

// Permukaan gelap bernuansa navy logo; 950 = latar logo persis.
val Navy950 = SharxNavy
val Navy900 = Color(0xFF07182B)
val Navy850 = Color(0xFF0B1F36)
val Navy800 = Color(0xFF102741)
val Navy700 = Color(0xFF18334F)
val Navy600 = Color(0xFF254665)

// Warna data (kategori, asal nilai, tingkat peringatan, visual setting) — bukan warna tombol.
val Cyan = Color(0xFF22D3EE)
val Amber = Color(0xFFFBBF24)
val Coral = Color(0xFFF87171)
val Mint = Color(0xFF4ADE80)
val Violet = Color(0xFFA78BFA)
val TextHigh = Color(0xFFE6EDF3)
val TextMid = Color(0xFFA3B3C5)
val TextLow = Color(0xFF6E8096)

val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)

fun originColor(origin: Origin) = when (origin) {
    Origin.OFFICIAL -> Mint
    Origin.GENERIC -> Amber
    Origin.DERIVED -> Cyan
    Origin.DEFAULT -> TextMid
}

fun severityColor(severity: Severity) = when (severity) {
    Severity.INFO -> Cyan
    Severity.CAUTION -> Amber
    Severity.DANGER -> Coral
}

fun categoryColor(category: FilamentCategory) = when (category) {
    FilamentCategory.PLA -> Mint
    FilamentCategory.PETG -> Cyan
    FilamentCategory.STYRENIC -> Amber
    FilamentCategory.PC -> Color(0xFF60A5FA)
    FilamentCategory.NYLON -> Color(0xFFF0ABFC)
    FilamentCategory.COMPOSITE -> Color(0xFFCBD5E1)
    FilamentCategory.FLEXIBLE -> Violet
    FilamentCategory.SUPPORT -> Color(0xFF93C5FD)
    FilamentCategory.SPECIAL -> Color(0xFFFDBA74)
    FilamentCategory.HIGH_PERF -> Coral
}

private val Scheme = darkColorScheme(
    primary = SharxGreen,
    onPrimary = OnSharxGreen,
    primaryContainer = SharxGreenDeep,
    onPrimaryContainer = TextHigh,
    secondary = Amber,
    onSecondary = Color(0xFF2A1D00),
    tertiary = Mint,
    error = Coral,
    background = Navy950,
    onBackground = TextHigh,
    surface = Navy900,
    onSurface = TextHigh,
    surfaceVariant = Navy800,
    onSurfaceVariant = TextMid,
    surfaceContainer = Navy850,
    surfaceContainerHigh = Navy800,
    surfaceContainerHighest = Navy700,
    surfaceContainerLow = Navy900,
    surfaceContainerLowest = Navy950,
    outline = Navy600,
    outlineVariant = Navy700,
)

private val Type = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun FilaTuneTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
}
