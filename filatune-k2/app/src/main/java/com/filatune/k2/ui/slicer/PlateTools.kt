package com.filatune.k2.ui.slicer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.FlexiAxis
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPattern
import com.filatune.k2.backend.slicer.PaintMode
import com.filatune.k2.backend.slicer.PlateLayout
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.components.loopPhase
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private fun mm(v: Double) = (if (v > 0.05) "+" else if (v < -0.05) "−" else "") + String.format(Locale.US, "%.1f", abs(v)).replace('.', ',')

// ---------------------------------------------------------------- Posisi, salinan, Auto Z0, gabung

/** Auto Z0, geser kiri/kanan/maju/mundur, jumlah salinan, dan gabung model lain. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlateSection(vm: SlicerViewModel, onCombine: () -> Unit) {
    val busy = vm.editing != null
    Spacer(Modifier.height(8.dp))
    Text("Posisi di plat & salinan", color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = vm::dropFloating, enabled = !busy, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            Text("Auto Z0 · tempel ke plat", fontSize = 13.sp)
        }
        if (vm.canUndo) {
            TextButton(onClick = vm::undoEdit, enabled = !busy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Text("↶ Urungkan", fontSize = 13.sp)
            }
        }
    }
    if (vm.floatingParts > 0) {
        Text(
            "${vm.floatingParts} bagian model melayang di udara. Tekan Auto Z0 agar menempel ke plat / ke bagian di bawahnya.",
            color = Amber,
            fontSize = 11.sp,
        )
    } else {
        Text(
            "Model selalu diletakkan menempel ke plat (Z = 0). Auto Z0 juga menurunkan bagian terpisah yang melayang.",
            color = TextLow,
            fontSize = 11.sp,
        )
    }

    var step by rememberSaveable { mutableDoubleStateOf(5.0) }
    val lay = vm.effectivePlate()
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ArrowKey("↑", "Geser ke belakang") { vm.moveBy(0.0, step) }
            Row {
                ArrowKey("←", "Geser ke kiri") { vm.moveBy(-step, 0.0) }
                ArrowKey("•", "Letakkan di tengah plat", accent = Amber) { vm.centerOnPlate() }
                ArrowKey("→", "Geser ke kanan") { vm.moveBy(step, 0.0) }
            }
            ArrowKey("↓", "Geser ke depan") { vm.moveBy(0.0, -step) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("X ${mm(lay.offsetX)} · Y ${mm(lay.offsetY)} mm", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("dari tengah plat (X kanan +, Y belakang +)", color = TextLow, fontSize = 11.sp)
            Spacer(Modifier.height(4.dp))
            Text("Langkah geser", color = TextMid, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(1.0, 5.0, 10.0).forEach { s ->
                    FilterChip(selected = step == s, onClick = { step = s }, label = { Text("${s.toInt()} mm", fontSize = 12.sp) }, colors = chipColors(SharxGreen))
                }
            }
        }
    }

    val max = vm.maxCopies()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Text("Salinan", color = TextMid, modifier = Modifier.width(64.dp))
        ArrowKey("−", "Kurangi salinan", enabled = lay.copies > 1) { vm.setCopies(lay.copies - 1) }
        Text("${lay.copies}", color = TextHigh, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.width(40.dp))
        ArrowKey("+", "Tambah salinan", enabled = lay.copies < max) { vm.setCopies(lay.copies + 1) }
        Spacer(Modifier.width(8.dp))
        Text("maks. $max di plat", color = TextLow, fontSize = 12.sp)
    }
    Text(
        if (lay.copies > 1) "${lay.copies} model yang sama dicetak sekaligus, berjarak ${PlateLayout.GAP.toInt()} mm."
        else "Tambah salinan untuk mencetak banyak model yang sama sekaligus.",
        color = if (lay.copies > 1) Mint else TextLow,
        fontSize = 11.sp,
    )
    Spacer(Modifier.height(6.dp))
    OutlinedButton(onClick = onCombine, enabled = !busy && !vm.loadingModel, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Gabung model lain…", fontSize = 13.sp)
    }
    Text(
        "Model lain (STL/3MF/OBJ) diletakkan di samping model ini, jadi beberapa model berbeda dicetak sekali jalan.",
        color = TextLow,
        fontSize = 11.sp,
    )
    EditStatus(vm)
}

/** Progres & hasil edit model (Auto Z0, gabung, cat). */
@Composable
fun EditStatus(vm: SlicerViewModel) {
    val editing = vm.editing
    if (editing != null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = SharxGreen)
            Spacer(Modifier.width(6.dp))
            Text(editing, color = TextMid, fontSize = 12.sp)
        }
    } else {
        vm.editNote?.let { Text(it, color = Mint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
private fun ArrowKey(text: String, description: String, accent: Color = SharxGreen, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(2.dp)
            .size(width = 44.dp, height = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = if (enabled) 0.16f else 0.05f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) accent else TextLow, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

// ---------------------------------------------------------------- Cat warna

/** Mode cat: pilih per bagian / per permukaan, pilih warna, lalu ketuk model di viewer 3D. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaintSection(vm: SlicerViewModel) {
    Spacer(Modifier.height(8.dp))
    Text("Cat warna model", color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = vm.paintMode == null, onClick = { vm.paintMode = null }, label = { Text("Mati") }, colors = chipColors(SharxGreen))
        PaintMode.entries.forEach { m ->
            FilterChip(selected = vm.paintMode == m, onClick = { vm.paintMode = m }, label = { Text(m.label) }, colors = chipColors(Cyan))
        }
    }
    val mode = vm.paintMode
    if (mode == null) {
        Text(
            "Nyalakan untuk mewarnai: ketuk bagian model di tampilan 3D, area terdeteksi otomatis per blok.",
            color = TextLow,
            fontSize = 11.sp,
        )
        return
    }
    Text("${mode.note} Ketuk model di tampilan 3D di atas.", color = Cyan, fontSize = 11.sp)
    Spacer(Modifier.height(4.dp))
    val swatches = vm.paintSwatches()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(swatches, key = { it.argb }) { c ->
            val selected = (c.argb and 0xFFFFFF) == (vm.paintColor.argb and 0xFFFFFF)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(c.argb))
                        .border(if (selected) 3.dp else 1.dp, if (selected) SharxGreen else Navy600, CircleShape)
                        .clickable(role = Role.RadioButton) { vm.paintColor = c }
                        .semantics { contentDescription = "Warna ${c.name}" },
                )
                Text(c.name, color = if (selected) TextHigh else TextLow, fontSize = 10.sp, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Warna: ${vm.paintColor.name}", color = TextHigh, fontSize = 12.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = vm::clearPaint, enabled = vm.model?.mesh?.colors != null && vm.editing == null) {
            Text("Hapus semua warna", color = Coral, fontSize = 12.sp)
        }
    }
    Text(
        "Warna yang dicat otomatis dipetakan ke slot CFS di bagian multi-warna di bawah (bisa diubah). Maks. 16 warna.",
        color = TextLow,
        fontSize = 11.sp,
    )
}

// ---------------------------------------------------------------- Flexi

/** Flexi cutter: model dipotong menjadi ruas bersendi print-in-place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlexiSection(vm: SlicerViewModel) {
    val f = vm.flexi
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Flexi · ruas bersendi", color = TextHigh, fontWeight = FontWeight.SemiBold)
            Text(
                "Karakter dipotong menjadi ruas yang tetap menyatu lewat sendi print-in-place, jadi bisa ditekuk seperti mainan flexi / gantungan kunci.",
                color = TextLow,
                fontSize = 11.sp,
            )
        }
        Switch(
            checked = f.enabled,
            onCheckedChange = { vm.flexi = f.copy(enabled = it) },
            colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
        )
    }
    FlexiDiagram(f, Modifier.fillMaxWidth().height(96.dp).padding(vertical = 4.dp))
    if (!f.enabled) return
    Text("Pola potongan", color = TextMid, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FlexiPattern.entries.forEach { p ->
            FilterChip(selected = f.pattern == p, onClick = { vm.flexi = f.copy(pattern = p) }, label = { Text(p.label) }, colors = chipColors(SharxGreen))
        }
    }
    Text(f.pattern.note, color = TextLow, fontSize = 11.sp)
    LabeledSlider("Jumlah ruas", "${f.segments}", f.segments.toFloat(), 2f..16f, steps = 13) {
        vm.flexi = f.copy(segments = it.roundToInt())
    }
    Text("Arah ruas", color = TextMid, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FlexiAxis.entries.forEach { a ->
            FilterChip(selected = f.axis == a, onClick = { vm.flexi = f.copy(axis = a) }, label = { Text(a.label) }, colors = chipColors(SharxGreen))
        }
    }
    LabeledSlider("Celah sendi", String.format(Locale.US, "%.2f mm", f.clearance).replace('.', ','), f.clearance.toFloat(), 0.25f..0.6f, steps = 6) {
        vm.flexi = f.copy(clearance = (it * 20).roundToInt() / 20.0)
    }
    LabeledSlider("Rentang tekuk", "±${(f.flexAngle / 2).roundToInt()}°", f.flexAngle.toFloat(), 20f..60f, steps = 7) {
        vm.flexi = f.copy(flexAngle = (it / 5).roundToInt() * 5.0)
    }
    Text(
        "Tips: cetak tanpa support, PLA/PETG, layer ≤ 0,2 mm. Tiap garis potong butuh model ±10 mm lebar & 3 mm tebal. " +
            "Celah lebih besar = sendi lebih longgar & mudah lepas dari plat; lebih kecil = lebih rapat tapi bisa menyatu.",
        color = TextLow,
        fontSize = 11.sp,
    )
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMid, fontSize = 12.sp, modifier = Modifier.width(96.dp))
        Slider(
            value = v,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
        )
        Text(value, color = TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp), textAlign = TextAlign.End)
    }
}

/** Gambaran ruas & sendi yang bergoyang (pola, jumlah ruas & rentang tekuk mengikuti pilihan). */
@Composable
private fun FlexiDiagram(f: FlexiOptions, modifier: Modifier) {
    val phase by loopPhase(0f, (2 * PI).toFloat(), 2600, "flexi")
    Canvas(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Navy800)
            .semantics { contentDescription = "Gambaran model flexi: ${f.segments} ruas, pola ${f.pattern.label}" },
    ) {
        val n = f.segments.coerceIn(FlexiOptions.SEGMENT_RANGE)
        val h = size.height * 0.36f
        val len = (size.width * 0.86f) / n
        val gap = len * 0.08f
        val bend = if (f.pattern == FlexiPattern.CHEVRON) tan(PI / 6).toFloat() * 0.6f else 0f
        val amp = if (f.enabled) (f.flexAngle / 2 * PI / 180).toFloat() * 0.8f else 0f
        val body = if (f.enabled) SharxGreen else Navy600
        val joint = if (f.enabled) Amber else TextLow
        // Rantai ruas bergelombang seperti ular: arah tiap ruas mengikuti gelombang, beda antar ruas = tekukan sendi.
        var x = 0f; var y = 0f
        val pts = ArrayList<Triple<Float, Float, Float>>()
        for (k in 0 until n) {
            val a = amp * 0.5f * sin(phase - k * 1.1f)
            pts += Triple(x, y, a)
            x += len * cos(a); y += len * sin(a)
        }
        val minX = minOf(0f, pts.minOf { it.first }, x); val maxX = maxOf(pts.maxOf { it.first }, x)
        val minY = minOf(pts.minOf { it.second }, y); val maxY = maxOf(pts.maxOf { it.second }, y)
        val ox = (size.width - (maxX - minX)) / 2 - minX
        val oy = size.height / 2 - (minY + maxY) / 2
        for ((k, p) in pts.withIndex()) {
            translate(ox + p.first, oy + p.second) {
                rotate(Math.toDegrees(p.third.toDouble()).toFloat(), pivot = Offset.Zero) {
                    val e = h / 2 * bend
                    val path = Path().apply {
                        moveTo(if (k == 0) 0f else e, -h / 2)
                        lineTo(if (k == 0) 0f else gap / 2, 0f)
                        lineTo(if (k == 0) 0f else e, h / 2)
                        lineTo(len - gap / 2 + if (k == n - 1) 0f else e, h / 2)
                        lineTo(len - gap / 2 + if (k == n - 1) 0f else 0f, 0f)
                        lineTo(len - gap / 2 + if (k == n - 1) 0f else e, -h / 2)
                        close()
                    }
                    drawPath(path, body.copy(alpha = 0.85f))
                    drawPath(path, Color.Black.copy(alpha = 0.25f), style = Stroke(1.5f))
                    if (k > 0) {
                        drawCircle(joint, radius = h * 0.22f, center = Offset(0f, 0f), style = Stroke(h * 0.08f))
                        drawCircle(joint, radius = h * 0.1f, center = Offset(0f, 0f))
                    }
                }
            }
        }
    }
}
