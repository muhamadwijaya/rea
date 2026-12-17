package com.filatune.k2.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.Pill
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.visual.SettingVisual
import kotlin.math.roundToInt

const val INFILL_ID = "infill"

private enum class PatternFilter(val label: String, val keep: (InfillPattern) -> Boolean) {
    ALL("Semua", { true }),
    SPARSE("Sparse infill", { it.sparse }),
    SURFACE("Top/bottom surface", { it.surface }),
}

/** Galeri animasi semua pola infill; kepadatan bisa diubah untuk melihat jarak garis. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InfillGalleryScreen(padding: PaddingValues, onBack: () -> Unit) {
    var density by rememberSaveable { mutableFloatStateOf(20f) }
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    val filter = PatternFilter.entries[filterIndex]
    val percent = density.roundToInt()
    val patterns = InfillPattern.entries.filter(filter.keep)
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        DetailHeader("Galeri Pola Infill", onBack)
        LazyColumn(
            modifier = Modifier.testTag("list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Panel(accent = SharxGreen) {
                    Text("Sparse infill density: $percent%", color = TextHigh, style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = density,
                        onValueChange = { density = it },
                        valueRange = 5f..100f,
                        steps = 18,
                        colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
                        modifier = Modifier.semantics { contentDescription = "Kepadatan infill" },
                    )
                    Text(
                        "Geser untuk melihat jarak garis pada kepadatan berbeda. 10–20% untuk display, 25–40% untuk part fungsional. " +
                            "Pola permukaan (Monotonic) selalu 100%. Pola 3D (Gyroid, Cubic, dll.) berubah bentuk setiap layer.",
                        color = TextMid,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PatternFilter.entries.forEachIndexed { i, f ->
                        FilterChip(
                            selected = i == filterIndex,
                            onClick = { filterIndex = i },
                            label = { Text("${f.label} (${InfillPattern.entries.count(f.keep)})") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.2f), selectedLabelColor = SharxGreen),
                        )
                    }
                }
            }
            items(patterns, key = { it.name }) { p ->
                val shown = if (p.sparse) percent else 100
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.label, color = SharxGreen, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (p.sparse) Pill("Sparse", Mint)
                        if (p.surface) {
                            Spacer(Modifier.padding(start = 6.dp))
                            Pill("Surface", Amber)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    SettingVisual(Visual.Infill(p, shown), "Animasi pola ${p.label}", height = 150.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(p.summary, color = TextHigh, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Text(
                    "Nama pola sama persis dengan menu Sparse infill pattern / Top surface pattern di Creality Print. Rating adalah perbandingan relatif.",
                    color = TextLow,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                )
            }
        }
    }
}
