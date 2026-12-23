package com.filatune.k2.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.viewer.Rgba
import com.filatune.k2.ui.viewer.ViewerColors

/**
 * Warna filamen per alat untuk jalur live/print preview: dari header G-code (`filament_colour`), atau [fallback]
 * (warna filamen pilihan di aplikasi) untuk file satu warna tanpa header. Null = tidak ada warna yang diketahui.
 */
fun GcodeTimeline.toolColorHex(fallback: String?): List<String>? = when {
    filamentColors.any { it.isNotEmpty() } -> filamentColors.map { it.ifEmpty { "#9CA3AF" } }
    fallback != null && !multiTool -> listOf(fallback)
    else -> null
}

fun List<String>.toRgba(): List<Rgba> = map { ViewerColors.hex(it) }

private fun swatch(hex: String): Color = MeshColors.parseHex(hex)?.let { Color(it) } ?: Color(0xFF9CA3AF)

/**
 * Baris filamen yang dipakai file: bulatan warna per alat; filamen yang sedang dicetak ([active]) diberi cincin
 * hijau dan label. [byTool]/[onByTool] = pilihan warna jalur (Filamen/Fitur).
 */
@Composable
fun FilamentLegend(
    timeline: GcodeTimeline,
    colors: List<String>,
    active: Int?,
    byTool: Boolean,
    onByTool: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Tambahan di ujung baris yang sama (mis. sakelar ringkas di tata letak landscape). */
    extra: @Composable RowScope.() -> Unit = {},
) {
    val used = timeline.usedTools
    val now = active?.let { colors.getOrNull(it) }
    Row(
        modifier.horizontalScroll(rememberScrollState()).testTag("filament-legend").semantics {
            contentDescription = if (active != null && now != null) "Sedang dicetak filamen ${active + 1} warna $now" else "Warna filamen"
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(selected = byTool, onClick = { onByTool(true) }, label = { Text("Warna filamen", fontSize = 11.sp) }, colors = chips())
        FilterChip(selected = !byTool, onClick = { onByTool(false) }, label = { Text("Jenis jalur", fontSize = 11.sp) }, colors = chips())
        Spacer(Modifier.width(2.dp))
        for (t in used) {
            val hex = colors.getOrNull(t) ?: continue
            val on = t == active
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) SharxGreen.copy(alpha = 0.18f) else Navy900)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(if (on) 16.dp else 14.dp).clip(CircleShape).background(swatch(hex))
                        .border(if (on) 2.dp else 1.dp, if (on) SharxGreen else TextMid.copy(alpha = 0.5f), CircleShape),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    if (on) "${t + 1} · dicetak" else "${t + 1}",
                    color = if (on) SharxGreen else TextHigh,
                    fontSize = 11.sp,
                )
            }
        }
        extra()
    }
}

@Composable
private fun chips() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = SharxGreen.copy(alpha = 0.22f),
    selectedLabelColor = SharxGreen,
    labelColor = TextMid,
)
