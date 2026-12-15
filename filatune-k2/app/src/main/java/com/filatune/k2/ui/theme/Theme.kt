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

val Graphite950 = Color(0xFF0B0F14)
val Graphite900 = Color(0xFF11161D)
val Graphite850 = Color(0xFF161D26)
val Graphite800 = Color(0xFF1C2531)
val Graphite700 = Color(0xFF263241)
val Graphite600 = Color(0xFF334255)
val Cyan = Color(0xFF22D3EE)
val CyanDeep = Color(0xFF0E7490)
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
    primary = Cyan,
    onPrimary = Color(0xFF002A33),
    primaryContainer = CyanDeep,
    onPrimaryContainer = TextHigh,
    secondary = Amber,
    onSecondary = Color(0xFF2A1D00),
    tertiary = Mint,
    error = Coral,
    background = Graphite950,
    onBackground = TextHigh,
    surface = Graphite900,
    onSurface = TextHigh,
    surfaceVariant = Graphite800,
    onSurfaceVariant = TextMid,
    surfaceContainer = Graphite850,
    surfaceContainerHigh = Graphite800,
    surfaceContainerHighest = Graphite700,
    surfaceContainerLow = Graphite900,
    surfaceContainerLowest = Graphite950,
    outline = Graphite600,
    outlineVariant = Graphite700,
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
