package com.filatune.k2.ui.slicer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.SupportSettings
import com.filatune.k2.backend.slicer.InterfacePattern
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportPattern
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.backend.slicer.SupportType
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Semua pilihan support & raft untuk slicer internal. Label mengikuti Creality Print (Inggris),
 * penjelasan dalam bahasa Indonesia. [profile] = nilai bawaan filamen untuk jarak & antarmuka.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportPanel(options: SupportOptions, profile: SupportSettings?, onChange: (SupportOptions) -> Unit) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    val o = options
    Text("Support", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    SupportDiagram(o, Modifier.fillMaxWidth().height(96.dp).padding(vertical = 4.dp))
    Label("Type")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SupportType.entries.forEach { t ->
            FilterChip(selected = o.type == t, onClick = { onChange(o.withType(t)) }, label = { Text(t.label) }, colors = chipColors(Mint))
        }
    }
    if (o.enabled) {
        Label("Style")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SupportStyle.of(o.type).forEach { s ->
                FilterChip(selected = o.style == s, onClick = { onChange(o.withStyle(s)) }, label = { Text(s.label) }, colors = chipColors(Mint))
            }
        }
        Note(o.style.note)
        SwitchRow("On build plate only", "Support hanya berdiri di plat, tidak di atas permukaan model.", o.onPlateOnly) {
            onChange(o.copy(onPlateOnly = it))
        }
        SliderRow(
            label = "Threshold angle",
            value = o.thresholdAngle.toDouble(),
            range = SupportOptions.THRESHOLD_RANGE.first.toDouble()..SupportOptions.THRESHOLD_RANGE.last.toDouble(),
            step = 5.0,
            text = "${o.thresholdAngle}°",
            note = "Overhang yang lebih landai dari sudut ini (diukur dari bidang datar) diberi support. Makin besar, makin banyak support.",
        ) { onChange(o.copy(thresholdAngle = it.roundToInt())) }

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { advanced = !advanced }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Pengaturan lanjutan support", color = SharxGreen, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Icon(if (advanced) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = SharxGreen)
        }
        AnimatedVisibility(advanced) {
            Column {
                SwitchRow("Remove small overhangs", "Abaikan overhang kecil (< 1,5 mm²) yang biasanya tercetak tanpa support.", o.removeSmallOverhangs) {
                    onChange(o.copy(removeSmallOverhangs = it))
                }
                SwitchRow("Don't support bridges", "Jembatan pendek (≤ 10 mm, bertumpu dua sisi) dicetak tanpa support.", !o.supportBridges) {
                    onChange(o.copy(supportBridges = !it))
                }

                Label("Base pattern")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SupportPattern.entries.forEach { p ->
                        FilterChip(selected = o.pattern == p, onClick = { onChange(o.copy(pattern = p)) }, label = { Text(p.label) }, colors = chipColors(Violet))
                    }
                }
                if (o.pattern != SupportPattern.HOLLOW) {
                    SliderRow(
                        "Base pattern spacing", o.patternSpacing, SupportOptions.SPACING_RANGE, 0.5, "${f1(o.patternSpacing)} mm",
                        "Jarak antar garis isi support. Lebih rapat = lebih kokoh tapi lebih sulit dilepas.",
                    ) { onChange(o.copy(patternSpacing = it)) }
                }
                Label("Pattern angle")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 30, 45, 60, 90).forEach { a ->
                        FilterChip(selected = o.patternAngle == a, onClick = { onChange(o.copy(patternAngle = a)) }, label = { Text("$a°") }, colors = chipColors(Violet))
                    }
                }
                StepperRow("Support wall loops", o.wallLoops, 0..3, "Dinding keliling tiap kolom/cabang support.") { onChange(o.copy(wallLoops = it)) }
                if (o.type == SupportType.NORMAL || o.style == SupportStyle.TREE_HYBRID) {
                    SliderRow(
                        "Normal support expansion", o.expansion, SupportOptions.EXPANSION_RANGE, 0.5, "${f1(o.expansion)} mm",
                        "Lebarkan area support normal ke samping agar kolom lebih stabil.",
                    ) { onChange(o.copy(expansion = it)) }
                }

                Label("Jarak ke model")
                val topZ = o.topZ ?: profile?.topZ ?: 0.2
                SliderRow(
                    "Top Z distance", topZ, SupportOptions.TOP_Z_RANGE, 0.02, "${f2(topZ)} mm" + if (o.topZ == null) " (profil)" else "",
                    "Celah antara atap support dan model. Lebih besar = mudah dilepas, permukaan bawah model lebih kasar.",
                ) { onChange(o.copy(topZ = it)) }
                val bottomZ = o.bottomZ ?: topZ
                SliderRow(
                    "Bottom Z distance", bottomZ, SupportOptions.TOP_Z_RANGE, 0.02, "${f2(bottomZ)} mm" + if (o.bottomZ == null) " (= top)" else "",
                    "Celah saat support berdiri di atas model (hanya bila On build plate only mati).",
                ) { onChange(o.copy(bottomZ = it)) }
                val xy = o.xyDistance ?: profile?.xyDistance ?: 0.35
                SliderRow(
                    "Support/object XY distance", xy, SupportOptions.XY_RANGE, 0.05, "${f2(xy)} mm" + if (o.xyDistance == null) " (profil)" else "",
                    "Jarak samping support dari dinding model.",
                ) { onChange(o.copy(xyDistance = it)) }

                Label("Interface (lapisan rapat yang menyentuh model)")
                val ti = o.topInterfaceLayers ?: profile?.topInterfaceLayers ?: 2
                StepperRow("Top interface layers", ti, 0..6, if (o.topInterfaceLayers == null) "Ikut profil filamen." else null) {
                    onChange(o.copy(topInterfaceLayers = it))
                }
                val bi = o.bottomInterfaceLayers ?: profile?.bottomInterfaceLayers ?: 0
                StepperRow("Bottom interface layers", bi, 0..6, if (o.bottomInterfaceLayers == null) "Ikut profil filamen." else null) {
                    onChange(o.copy(bottomInterfaceLayers = it))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InterfacePattern.entries.forEach { p ->
                        FilterChip(selected = o.interfacePattern == p, onClick = { onChange(o.copy(interfacePattern = p)) }, label = { Text(p.label) }, colors = chipColors(Amber))
                    }
                }
                SliderRow(
                    "Top interface spacing", o.interfaceSpacing, SupportOptions.IFACE_SPACING_RANGE, 0.1, "${f1(o.interfaceSpacing)} mm",
                    "Celah antar garis antarmuka; 0 = rapat penuh (permukaan bawah model paling halus).",
                ) { onChange(o.copy(interfaceSpacing = it)) }

                if (o.type == SupportType.TREE) {
                    Label("Tree support")
                    val t = o.tree
                    SliderRow("Branch angle", t.branchAngle.toDouble(), 20.0..70.0, 5.0, "${t.branchAngle}°", "Kemiringan maksimum cabang; besar = cabang cepat menyatu.") {
                        onChange(o.copy(tree = t.copy(branchAngle = it.roundToInt())))
                    }
                    SliderRow("Branch distance", t.branchDistance, 2.0..10.0, 0.5, "${f1(t.branchDistance)} mm", "Jarak antar ujung cabang di bawah overhang.") {
                        onChange(o.copy(tree = t.copy(branchDistance = it)))
                    }
                    SliderRow("Branch diameter", t.branchDiameter, 2.0..10.0, 0.5, "${f1(t.branchDiameter)} mm", "Tebal cabang; batang bawah tumbuh hingga 2,5×.") {
                        onChange(o.copy(tree = t.copy(branchDiameter = it.coerceAtLeast(t.tipDiameter))))
                    }
                    SliderRow("Tip diameter", t.tipDiameter, 0.4..3.0, 0.1, "${f1(t.tipDiameter)} mm", "Ujung cabang yang menyentuh model: kecil = bekas lebih halus.") {
                        onChange(o.copy(tree = t.copy(tipDiameter = it.coerceAtMost(t.branchDiameter))))
                    }
                }
                TextButton(onClick = { onChange(SupportOptions(type = o.type, raftLayers = o.raftLayers, raftExpansion = o.raftExpansion).withStyle(SupportStyle.of(o.type).first())) }) {
                    Text("Kembalikan support ke bawaan", color = TextMid)
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Text("Raft", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    StepperRow("Raft layers", o.raftLayers, SupportOptions.RAFT_RANGE, "Alas tipis di bawah model: menahan warping (ABS/ASA/PA) & model berkaki kecil.") {
        onChange(o.copy(raftLayers = it))
    }
    if (o.raftLayers > 0) {
        SliderRow("Raft expansion", o.raftExpansion, 0.0..5.0, 0.5, "${f1(o.raftExpansion)} mm", "Lebar raft di luar jejak model.") {
            onChange(o.copy(raftExpansion = it))
        }
    }
}

/** Ringkasan satu baris untuk judul panel. */
fun supportSummary(o: SupportOptions): String = buildString {
    append(if (o.enabled) "${o.style.label} · ${o.thresholdAngle}°" else "Tanpa support")
    if (o.enabled && o.onPlateOnly) append(" · plat")
    if (o.raftLayers > 0) append(" · raft ${o.raftLayers}")
}

@Composable
internal fun Label(text: String) {
    Text(text, color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
internal fun Note(text: String) {
    Text(text, color = TextLow, fontSize = 11.sp, lineHeight = 14.sp)
}

@Composable
internal fun SwitchRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHigh, fontSize = 14.sp)
            Note(note)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Mint, checkedTrackColor = Mint.copy(alpha = 0.4f)),
        )
    }
}

@Composable
internal fun SliderRow(
    label: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    step: Double,
    text: String,
    note: String? = null,
    onChange: (Double) -> Unit,
) {
    Column(Modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextHigh, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(text, color = SharxGreen, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
        val steps = ((range.endInclusive - range.start) / step).roundToInt() - 1
        Slider(
            value = value.toFloat().coerceIn(range.start.toFloat(), range.endInclusive.toFloat()),
            onValueChange = { raw ->
                val snapped = range.start + ((raw - range.start) / step).roundToInt() * step
                onChange((snapped * 1000).roundToInt() / 1000.0)
            },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat(),
            steps = steps.coerceIn(0, 200),
            modifier = Modifier.fillMaxWidth().height(32.dp).semantics { contentDescription = label },
            colors = SliderDefaults.colors(
                thumbColor = SharxGreen,
                activeTrackColor = SharxGreen,
                inactiveTrackColor = Navy700,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        if (note != null) Note(note)
    }
}

@Composable
internal fun StepperRow(label: String, value: Int, range: IntRange, note: String?, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextHigh, fontSize = 14.sp)
            if (note != null) Note(note)
        }
        IconButton(onClick = { onChange((value - 1).coerceIn(range)) }, enabled = value > range.first) {
            Text("−", color = if (value > range.first) SharxGreen else TextLow, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { contentDescription = "$label −1" })
        }
        Text("$value", color = TextHigh, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        IconButton(onClick = { onChange((value + 1).coerceIn(range)) }, enabled = value < range.last) {
            Text("+", color = if (value < range.last) SharxGreen else TextLow, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { contentDescription = "$label +1" })
        }
    }
}

/** Gambar kecil: model berbentuk T di plat, dengan support/raft sesuai pilihan. */
@Composable
private fun SupportDiagram(o: SupportOptions, modifier: Modifier) {
    val desc = "Gambar support: " + supportSummary(o)
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Navy950).semantics { contentDescription = desc }) {
        val w = size.width; val h = size.height
        val plateY = h - 10f
        drawLine(TextLow, Offset(8f, plateY), Offset(w - 8f, plateY), strokeWidth = 3f)
        val raftH = if (o.raftLayers > 0) 4f + 2f * o.raftLayers else 0f
        val base = plateY - raftH
        val cx = w / 2
        val stemW = w * 0.08f
        val armW = w * 0.46f
        val armTop = h * 0.16f
        val armBottom = h * 0.36f
        if (raftH > 0) {
            drawRect(Amber.copy(alpha = 0.55f), Offset(cx - stemW * 2.2f, base), Size(stemW * 4.4f, raftH))
            if (o.enabled && o.onPlateOnly) drawRect(Amber.copy(alpha = 0.55f), Offset(cx - armW / 2 - 6f, base), Size(armW + 12f, raftH))
        }
        // Model: batang + lengan menjorok (overhang).
        val model = Color(0xFF8DA2BB)
        drawRect(model, Offset(cx - stemW / 2, armBottom), Size(stemW, base - armBottom))
        drawRect(model, Offset(cx - armW / 2, armTop), Size(armW, armBottom - armTop))
        if (!o.enabled) return@Canvas
        val gapPx = 3f
        val top = armBottom + gapPx
        val leftSpan = (cx - armW / 2 + 3f) to (cx - stemW / 2 - 4f)
        val rightSpan = (cx + stemW / 2 + 4f) to (cx + armW / 2 - 3f)
        for ((x0, x1) in listOf(leftSpan, rightSpan)) {
            if (o.type == SupportType.TREE && o.style != SupportStyle.TREE_HYBRID || o.style == SupportStyle.TREE_HYBRID && x0 > cx) {
                drawTree(x0, x1, top, base, o)
            } else {
                drawColumn(x0, x1, top, base, o)
            }
        }
    }
}

private fun DrawScope.drawColumn(x0: Float, x1: Float, top: Float, bottom: Float, o: SupportOptions) {
    val green = SharxGreen
    val left = if (o.style == SupportStyle.GRID) x0 - 2f else x0
    val right = if (o.style == SupportStyle.GRID) x1 + 2f else x1
    val ifaceH = 2.5f * (o.topInterfaceLayers ?: 2).coerceAtMost(4)
    if (ifaceH > 0) drawRect(Amber, Offset(left, top), Size(right - left, ifaceH))
    val bodyTop = top + ifaceH
    if (o.wallLoops > 0 || o.pattern == SupportPattern.HOLLOW) {
        drawRect(green, Offset(left, bodyTop), Size(right - left, bottom - bodyTop), style = Stroke(1.5f + o.wallLoops.coerceAtMost(2)))
    }
    if (o.pattern == SupportPattern.HOLLOW) return
    val pitch = (o.patternSpacing * 3).toFloat()
    var x = left + pitch / 2
    while (x < right) {
        drawLine(green.copy(alpha = 0.8f), Offset(x, bodyTop), Offset(x, bottom), strokeWidth = 1.5f)
        x += pitch
    }
    if (o.pattern == SupportPattern.RECTILINEAR_GRID || o.pattern == SupportPattern.GYROID) {
        var y = bodyTop + pitch / 2
        while (y < bottom) {
            drawLine(green.copy(alpha = 0.5f), Offset(left, y), Offset(right, y), strokeWidth = 1f)
            y += pitch
        }
    }
}

private fun DrawScope.drawTree(x0: Float, x1: Float, top: Float, bottom: Float, o: SupportOptions) {
    val green = SharxGreen
    val tip = (o.tree.tipDiameter * 2).toFloat().coerceIn(1.5f, 6f)
    val trunk = (o.tree.branchDiameter * 1.6).toFloat().coerceIn(3f, 14f)
    val trunkX = (x0 + x1) / 2
    val mergeY = top + (bottom - top) * (0.25f + 0.25f * (70 - o.tree.branchAngle) / 50f)
    val tips = ((x1 - x0) / (o.tree.branchDistance * 4).toFloat()).roundToInt().coerceIn(2, 5)
    for (k in 0 until tips) {
        val tx = x0 + (x1 - x0) * (k + 0.5f) / tips
        drawLine(green, Offset(tx, top), Offset(trunkX, mergeY), strokeWidth = tip)
    }
    drawLine(green, Offset(trunkX, mergeY), Offset(trunkX, bottom), strokeWidth = trunk)
}

private fun f1(x: Double) = String.format(Locale.US, "%.1f", x)
private fun f2(x: Double) = String.format(Locale.US, "%.2f", x)
