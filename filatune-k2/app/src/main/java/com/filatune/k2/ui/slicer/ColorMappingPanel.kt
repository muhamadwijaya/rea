package com.filatune.k2.ui.slicer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.printer.CfsSlot
import com.filatune.k2.backend.printer.ColorMapping
import com.filatune.k2.backend.printer.FilamentRouting
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import kotlin.math.roundToInt

/**
 * Warna model → slot CFS (unit 1–4, slot A–D). Ketuk satu warna untuk menyorot bagiannya di tampilan 3D;
 * bagian warna lain diredupkan.
 */
@Composable
fun ColorMappingSection(vm: SlicerViewModel, m: LoadedModel) {
    val palette = m.mesh.colors?.palette ?: return
    val on = vm.colorSlots.size == palette.size
    val cfs = vm.cfsInfo
    Spacer(Modifier.height(8.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Navy900).padding(10.dp).testTag("color-mapping"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Warna model · ${palette.size} warna terdeteksi", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    if (on) "Cetak multi-warna dengan CFS: setiap warna memakai filamen di slot yang dipilih."
                    else "Multi-warna mati: seluruh model dicetak satu warna dengan ${vm.filament.name}.",
                    color = TextMid,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = on,
                onCheckedChange = vm::setMultiColor,
                modifier = Modifier.semantics { contentDescription = "Cetak multi-warna (CFS)" },
                colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
            )
        }
        if (!on) return@Column
        Spacer(Modifier.height(4.dp))
        Text(cfsLine(cfs), color = if (cfs?.detected == true) TextMid else Amber, fontSize = 11.sp)
        Spacer(Modifier.height(4.dp))
        palette.forEachIndexed { i, c ->
            ColorRow(
                color = c,
                share = m.colorShares?.getOrNull(i),
                slot = vm.colorSlots[i],
                cfs = cfs,
                selected = vm.selectedColor == i,
                onSelect = { vm.selectedColor = if (vm.selectedColor == i) null else i },
                onSlot = { vm.setColorSlot(i, it) },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.autoMapColors() }) { Text(if (cfs?.detected == true) "Saran otomatis dari isi CFS" else "Saran otomatis", fontSize = 13.sp) }
            if (vm.selectedColor != null) {
                TextButton(onClick = { vm.selectedColor = null }) { Text("Tampilkan semua warna", fontSize = 13.sp) }
            }
        }
        val used = vm.colorSlots.distinct()
        Text(
            if (used.size < 2) {
                "Semua warna memakai slot ${used.firstOrNull() ?: "-"}: model dicetak satu warna. Pilih slot berbeda untuk warna yang ingin dibedakan."
            } else {
                "${used.size} filamen (${used.sortedBy { ColorMapping.SLOTS.indexOf(it) }.joinToString()}). Printer berganti filamen di layer yang " +
                    "berisi lebih dari satu warna dan membuang sisa warna lama ke menara pembersih (prime tower), jadi waktu cetak bertambah."
            },
            color = if (used.size < 2) Amber else TextLow,
            fontSize = 11.sp,
        )
    }
}

private fun cfsLine(cfs: CfsInfo?): String = when {
    cfs == null -> "Isi CFS belum terbaca (sambungkan printer di tab Printer). Warna slot diambil dari warna model."
    !cfs.detected -> "Printer tidak melaporkan CFS aktif. Cetak multi-warna K2 membutuhkan CFS."
    else -> "CFS terdeteksi: ${cfs.boxCount} unit, ${cfs.loaded.size} slot terisi. Slot dengan warna paling mirip disarankan otomatis."
}

@Composable
private fun ColorRow(
    color: ModelColor,
    share: Double?,
    slot: String,
    cfs: CfsInfo?,
    selected: Boolean,
    onSelect: () -> Unit,
    onSlot: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Navy700 else Color.Transparent)
            .clickable(onClick = onSelect)
            .semantics { this.selected = selected }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Swatch(Color(color.argb), 22, if (selected) SharxGreen else TextLow)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(color.name.ifBlank { color.hex }, color = TextHigh, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val pct = share?.let { s -> if (s < 0.005) "< 1%" else "${(s * 100).roundToInt()}%" }
            Text(
                listOfNotNull(pct?.let { "$it permukaan" }, color.hex, if (selected) "disorot di 3D" else null).joinToString(" · "),
                color = if (selected) SharxGreen else TextMid,
                fontSize = 11.sp,
            )
        }
        SlotPicker(slot, cfs, onSlot)
    }
}

@Composable
private fun Swatch(c: Color, size: Int, ring: Color) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(c).border(1.5.dp, ring, CircleShape))
}

/** Tombol slot (mis. "1A" + warna isi CFS) dengan daftar slot 1A–4D. */
@Composable
private fun SlotPicker(slot: String, cfs: CfsInfo?, onSlot: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val current = cfsSlot(cfs, slot)
        OutlinedButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            modifier = Modifier.semantics { contentDescription = "Slot CFS $slot" },
        ) {
            current?.color?.let { MeshColors.parseHex(it) }?.let { Swatch(Color(it), 14, TextLow); Spacer(Modifier.width(6.dp)) }
            Text(slot, color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = TextMid)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val units = cfs?.boxes?.takeIf { cfs.detected } ?: (1..4).toList()
            ColorMapping.SLOTS.filter { (FilamentRouting.parseSlot(it)?.first ?: 1) in units || it == slot }.forEach { label ->
                val s = cfsSlot(cfs, label)
                DropdownMenuItem(
                    leadingIcon = {
                        val c = s?.takeIf { it.loaded }?.color?.let { MeshColors.parseHex(it) }
                        if (c != null) Swatch(Color(c), 18, TextLow) else Swatch(Color.Transparent, 18, TextLow)
                    },
                    text = {
                        Column {
                            Text(label, color = if (label == slot) SharxGreen else TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                when {
                                    s != null -> s.content
                                    cfs?.detected == true -> "tidak ada"
                                    else -> "isi belum diketahui"
                                },
                                color = TextMid,
                                fontSize = 11.sp,
                            )
                        }
                    },
                    onClick = { open = false; onSlot(label) },
                )
            }
        }
    }
}

private fun cfsSlot(cfs: CfsInfo?, label: String): CfsSlot? {
    val (box, idx) = FilamentRouting.parseSlot(label) ?: return null
    return cfs?.slot(box, idx)
}
