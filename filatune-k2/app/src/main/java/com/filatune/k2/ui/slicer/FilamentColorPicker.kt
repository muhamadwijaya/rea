package com.filatune.k2.ui.slicer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.printer.FilamentColors
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

/**
 * Pilihan warna filamen untuk cetak satu warna: warna slot CFS printer (bila terbaca) dan palet umum.
 * Warna dipakai di pratinjau model/jalur dan untuk memilih slot CFS saat sumber "Otomatis".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilamentColorPicker(vm: SlicerViewModel) {
    val chosen = vm.filamentColor
    Column(Modifier.testTag("filament-color")) {
        Text(
            "Warna filamen: " + (chosen?.let { FilamentColors.name(it) } ?: "bebas"),
            color = TextMid,
            fontSize = 12.sp,
        )
        if (vm.colorSlots.isNotEmpty()) {
            Text("Model multi-warna: warna tiap bagian diatur di \"Pemetaan warna\".", color = TextLow, fontSize = 11.sp)
            return@Column
        }
        Spacer(Modifier.height(4.dp))
        val cfs = vm.cfsInfo?.takeIf { it.detected }?.loaded.orEmpty()
            .mapNotNull { s -> FilamentColors.normalize(s.color)?.let { s.label to it } }
        if (cfs.isNotEmpty()) {
            Text("Isi CFS printer", color = TextLow, fontSize = 11.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cfs.forEach { (label, hex) ->
                    Swatch(hex, "Slot $label ${FilamentColors.name(hex)}", selected = chosen == hex, label = label) { vm.filamentColor = hex }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Swatch(null, "Warna bebas", selected = chosen == null) { vm.filamentColor = null }
            FilamentColors.palette.forEach { s ->
                Swatch(s.hex, s.name, selected = chosen == s.hex) { vm.filamentColor = s.hex }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Model & jalur di pratinjau memakai warna ini. Saat cetak dengan sumber CFS \"Otomatis\", slot berisi warna ini diutamakan.",
            color = TextLow,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun Swatch(hex: String?, name: String, selected: Boolean, label: String? = null, onClick: () -> Unit) {
    val color = hex?.let { MeshColors.parseHex(it) }?.let { Color(it) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(color ?: Navy800)
                .border(if (selected) 3.dp else 1.dp, if (selected) SharxGreen else Color.White.copy(alpha = 0.3f), CircleShape)
                .semantics { contentDescription = name; this.selected = selected }
                .clickable(role = Role.RadioButton, onClickLabel = "Pilih $name", onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = if (color != null && color.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(16.dp),
                )
                color == null -> Text("—", color = TextMid, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (label != null) Text(label, color = TextHigh, fontSize = 10.sp)
    }
}
