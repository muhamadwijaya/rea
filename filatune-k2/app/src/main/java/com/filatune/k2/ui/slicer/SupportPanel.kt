package com.filatune.k2.ui.slicer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import com.filatune.k2.ui.components.loopPhase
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
import com.filatune.k2.backend.slicer.SupportPreset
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
 * Setiap perubahan memunculkan ilustrasi animasi tepat di bawah pengaturan yang diubah.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportPanel(options: SupportOptions, profile: SupportSettings?, onChange: (SupportOptions) -> Unit) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    var focus by rememberSaveable { mutableStateOf(SupportFocus.STYLE) }
    val o = options
    fun set(f: SupportFocus, next: SupportOptions) { focus = f; onChange(next) }
    @Composable
    fun Visual(f: SupportFocus) {
        AnimatedVisibility(focus == f) {
            SupportVisual(o, profile, f, Modifier.fillMaxWidth().height(190.dp).padding(vertical = 6.dp))
        }
    }
    Text("Support", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Label("Preset support (permukaan rata & mudah dilepas)")
    var preset by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SupportPreset.entries.forEach { p ->
            FilterChip(
                selected = preset == p.name && p.applyTo(o) == o,
                onClick = {
                    preset = p.name
                    set(SupportFocus.TOP_Z, p.applyTo(o))
                },
                label = { Text(p.label) },
                colors = chipColors(Mint),
            )
        }
    }
    SupportPreset.entries.firstOrNull { it.name == preset && it.applyTo(o) == o }?.let { Note(it.note) }
    Visual(SupportFocus.TOP_Z)
    Label("Type")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SupportType.entries.forEach { t ->
            FilterChip(selected = o.type == t, onClick = { set(SupportFocus.STYLE, o.withType(t)) }, label = { Text(t.label) }, colors = chipColors(Mint))
        }
    }
    if (!o.enabled) Visual(SupportFocus.STYLE)
    if (o.enabled) {
        Label("Style")
        StyleCards(o) { set(SupportFocus.STYLE, o.withStyle(it)) }
        Note(o.style.note)
        Visual(SupportFocus.STYLE)
        SwitchRow("On build plate only", "Support hanya berdiri di plat, tidak di atas permukaan model.", o.onPlateOnly) {
            set(SupportFocus.PLATE, o.copy(onPlateOnly = it))
        }
        Visual(SupportFocus.PLATE)
        SliderRow(
            label = "Threshold angle",
            value = o.thresholdAngle.toDouble(),
            range = SupportOptions.THRESHOLD_RANGE.first.toDouble()..SupportOptions.THRESHOLD_RANGE.last.toDouble(),
            step = 5.0,
            text = "${o.thresholdAngle}°",
            note = "Overhang yang lebih landai dari sudut ini (diukur dari bidang datar) diberi support. Makin besar, makin banyak support.",
        ) { set(SupportFocus.THRESHOLD, o.copy(thresholdAngle = it.roundToInt())) }
        Visual(SupportFocus.THRESHOLD)

        Label("Support foot (alas support)")
        StepperRow(
            "Support foot layers", o.footLayers, SupportOptions.FOOT_RANGE,
            "Layer padat tipis di plat di bawah support. Lebarnya otomatis mengikuti kaki support yang menyentuh plat, " +
                "jadi support mencengkram plat dan tidak slip/terlepas (penting untuk PETG). 0 = mati.",
        ) { set(SupportFocus.FOOT, o.copy(footLayers = it)) }
        if (o.footLayers > 0) {
            SliderRow(
                "Foot margin", o.footMargin, SupportOptions.FOOT_MARGIN_RANGE, 0.5, "${f1(o.footMargin)} mm",
                "Lebar foot di luar jejak support. Lebih lebar = cengkraman lebih kuat.",
            ) { set(SupportFocus.FOOT, o.copy(footMargin = it)) }
            SwitchRow(
                "Connect feet", "Kaki support yang berdekatan (celah ≤ ${(2 * SupportOptions.FOOT_JOIN).roundToInt()} mm) disambung menjadi satu alas agar tidak bergeser.",
                o.footConnect,
            ) { set(SupportFocus.FOOT, o.copy(footConnect = it)) }
            if (o.raftLayers > 0) Note("Raft aktif: raft sudah menjadi alas, jadi foot tidak dicetak.")
        }
        Visual(SupportFocus.FOOT)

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
                    set(SupportFocus.SMALL, o.copy(removeSmallOverhangs = it))
                }
                SwitchRow("Don't support bridges", "Jembatan pendek (≤ 10 mm, bertumpu dua sisi) dicetak tanpa support.", !o.supportBridges) {
                    set(SupportFocus.BRIDGES, o.copy(supportBridges = !it))
                }

                Label("Base pattern")
                PatternCards(o) { set(SupportFocus.PATTERN, o.copy(pattern = it)) }
                Visual(SupportFocus.PATTERN)
                if (o.pattern != SupportPattern.HOLLOW) {
                    SliderRow(
                        "Base pattern spacing", o.patternSpacing, SupportOptions.SPACING_RANGE, 0.5, "${f1(o.patternSpacing)} mm",
                        "Jarak antar garis isi support. Lebih rapat = lebih kokoh tapi lebih sulit dilepas.",
                    ) { set(SupportFocus.SPACING, o.copy(patternSpacing = it)) }
                    Visual(SupportFocus.SPACING)
                }
                Label("Pattern angle")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 30, 45, 60, 90).forEach { a ->
                        FilterChip(
                            selected = o.patternAngle == a, onClick = { set(SupportFocus.ANGLE, o.copy(patternAngle = a)) },
                            label = { Text("$a°") }, colors = chipColors(Violet),
                        )
                    }
                }
                Visual(SupportFocus.ANGLE)
                StepperRow("Support wall loops", o.wallLoops, 0..3, "Dinding keliling tiap kolom/cabang support.") { set(SupportFocus.WALLS, o.copy(wallLoops = it)) }
                Visual(SupportFocus.WALLS)
                if (o.type == SupportType.NORMAL && o.style != SupportStyle.PILLAR || o.style == SupportStyle.TREE_HYBRID) {
                    SliderRow(
                        "Normal support expansion", o.expansion, SupportOptions.EXPANSION_RANGE, 0.5, "${f1(o.expansion)} mm",
                        "Lebarkan area support normal ke samping agar kolom lebih stabil.",
                    ) { set(SupportFocus.EXPANSION, o.copy(expansion = it)) }
                    Visual(SupportFocus.EXPANSION)
                }

                Label("Jarak ke model")
                val topZ = o.topZ ?: profile?.topZ ?: 0.2
                SliderRow(
                    "Top Z distance", topZ, SupportOptions.TOP_Z_RANGE, 0.02, "${f2(topZ)} mm" + if (o.topZ == null) " (profil)" else "",
                    "Celah antara atap support dan model. Lebih besar = mudah dilepas, permukaan bawah model lebih kasar.",
                ) { set(SupportFocus.TOP_Z, o.copy(topZ = it)) }
                Visual(SupportFocus.TOP_Z)
                val bottomZ = o.bottomZ ?: topZ
                SliderRow(
                    "Bottom Z distance", bottomZ, SupportOptions.TOP_Z_RANGE, 0.02, "${f2(bottomZ)} mm" + if (o.bottomZ == null) " (= top)" else "",
                    "Celah saat support berdiri di atas model (hanya bila On build plate only mati).",
                ) { set(SupportFocus.BOTTOM_Z, o.copy(bottomZ = it)) }
                Visual(SupportFocus.BOTTOM_Z)
                val xy = o.xyDistance ?: profile?.xyDistance ?: 0.35
                SliderRow(
                    "Support/object XY distance", xy, SupportOptions.XY_RANGE, 0.05, "${f2(xy)} mm" + if (o.xyDistance == null) " (profil)" else "",
                    "Jarak samping support dari dinding model.",
                ) { set(SupportFocus.XY, o.copy(xyDistance = it)) }
                Visual(SupportFocus.XY)

                Label("Interface (lapisan rapat yang menyentuh model)")
                val ti = o.topInterfaceLayers ?: profile?.topInterfaceLayers ?: 2
                StepperRow("Top interface layers", ti, 0..6, if (o.topInterfaceLayers == null) "Ikut profil filamen." else null) {
                    set(SupportFocus.TOP_IFACE, o.copy(topInterfaceLayers = it))
                }
                Visual(SupportFocus.TOP_IFACE)
                val bi = o.bottomInterfaceLayers ?: profile?.bottomInterfaceLayers ?: 0
                StepperRow("Bottom interface layers", bi, 0..6, if (o.bottomInterfaceLayers == null) "Ikut profil filamen." else null) {
                    set(SupportFocus.BOTTOM_IFACE, o.copy(bottomInterfaceLayers = it))
                }
                Visual(SupportFocus.BOTTOM_IFACE)
                InterfaceCards(o) { set(SupportFocus.IFACE_PATTERN, o.copy(interfacePattern = it)) }
                Visual(SupportFocus.IFACE_PATTERN)
                SliderRow(
                    "Top interface spacing", o.interfaceSpacing, SupportOptions.IFACE_SPACING_RANGE, 0.1, "${f1(o.interfaceSpacing)} mm",
                    "Celah antar garis antarmuka; 0 = rapat penuh (permukaan bawah model paling halus).",
                ) { set(SupportFocus.IFACE_SPACING, o.copy(interfaceSpacing = it)) }
                Visual(SupportFocus.IFACE_SPACING)

                val t = o.tree
                if (o.style == SupportStyle.PILLAR) {
                    Label("Pillar")
                    SliderRow("Pillar diameter", t.branchDiameter, 2.0..8.0, 0.5, "${f1(t.branchDiameter)} mm", "Tebal tiap tiang.") {
                        set(SupportFocus.TREE_DIAMETER, o.copy(tree = t.copy(branchDiameter = it, tipDiameter = it)))
                    }
                    Visual(SupportFocus.TREE_DIAMETER)
                    SliderRow("Pillar spacing", t.branchDistance, 3.0..12.0, 0.5, "${f1(t.branchDistance)} mm", "Jarak antar tiang di bawah overhang.") {
                        set(SupportFocus.TREE_DISTANCE, o.copy(tree = t.copy(branchDistance = it)))
                    }
                    Visual(SupportFocus.TREE_DISTANCE)
                }
                if (o.type == SupportType.TREE) {
                    Label("Tree support")
                    SliderRow("Branch angle", t.branchAngle.toDouble(), 20.0..70.0, 5.0, "${t.branchAngle}°", "Kemiringan maksimum cabang; besar = cabang cepat menyatu.") {
                        set(SupportFocus.TREE_ANGLE, o.copy(tree = t.copy(branchAngle = it.roundToInt())))
                    }
                    Visual(SupportFocus.TREE_ANGLE)
                    SliderRow("Branch distance", t.branchDistance, 2.0..10.0, 0.5, "${f1(t.branchDistance)} mm", "Jarak antar ujung cabang di bawah overhang.") {
                        set(SupportFocus.TREE_DISTANCE, o.copy(tree = t.copy(branchDistance = it)))
                    }
                    Visual(SupportFocus.TREE_DISTANCE)
                    SliderRow("Branch diameter", t.branchDiameter, 2.0..10.0, 0.5, "${f1(t.branchDiameter)} mm", "Tebal cabang; batang bawah tumbuh hingga 2,5×.") {
                        set(SupportFocus.TREE_DIAMETER, o.copy(tree = t.copy(branchDiameter = it.coerceAtLeast(t.tipDiameter))))
                    }
                    Visual(SupportFocus.TREE_DIAMETER)
                    SliderRow("Tip diameter", t.tipDiameter, 0.4..3.0, 0.1, "${f1(t.tipDiameter)} mm", "Ujung cabang yang menyentuh model: kecil = bekas lebih halus.") {
                        set(SupportFocus.TREE_TIP, o.copy(tree = t.copy(tipDiameter = it.coerceAtMost(t.branchDiameter))))
                    }
                    Visual(SupportFocus.TREE_TIP)
                }
                TextButton(onClick = {
                    set(
                        SupportFocus.STYLE,
                        SupportOptions(type = o.type, raftLayers = o.raftLayers, raftExpansion = o.raftExpansion, footLayers = o.footLayers)
                            .withStyle(SupportStyle.of(o.type).first()),
                    )
                }) {
                    Text("Kembalikan support ke bawaan", color = TextMid)
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Text("Raft", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    StepperRow("Raft layers", o.raftLayers, SupportOptions.RAFT_RANGE, "Alas tipis di bawah model: menahan warping (ABS/ASA/PA) & model berkaki kecil.") {
        set(SupportFocus.RAFT, o.copy(raftLayers = it))
    }
    if (o.raftLayers > 0) {
        SliderRow("Raft expansion", o.raftExpansion, 0.0..5.0, 0.5, "${f1(o.raftExpansion)} mm", "Lebar raft di luar jejak model.") {
            set(SupportFocus.RAFT, o.copy(raftExpansion = it))
        }
    }
    Visual(SupportFocus.RAFT)
}

/** Kartu gaya support bergambar (tampak samping beranimasi kecil). */
@Composable
private fun StyleCards(o: SupportOptions, onPick: (SupportStyle) -> Unit) {
    val phase by loopPhase(0f, 1f, 3600, label = "styles")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SupportStyle.of(o.type).forEach { st ->
            val preview = o.withStyle(st)
            Card(st.label, selected = o.style == st, onClick = { onPick(st) }) {
                Canvas(Modifier.fillMaxSize()) { drawSupportSide(preview, (phase * 1.6f).coerceAtMost(1f), size) }
            }
        }
    }
}

/** Kartu pola isi support (tampak atas). */
@Composable
private fun PatternCards(o: SupportOptions, onPick: (SupportPattern) -> Unit) {
    val phase by loopPhase(0f, 1f, 3200, label = "patterns")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SupportPattern.entries.forEach { p ->
            Card(p.label, selected = o.pattern == p, onClick = { onPick(p) }, width = 92.dp) {
                Canvas(Modifier.fillMaxSize()) {
                    patternTile(p, o.patternSpacing.toFloat(), o.patternAngle.toFloat(), if (p == SupportPattern.HOLLOW) 2 else 1, Rect(6f, 6f, size.width - 6f, size.height - 6f), SharxGreen, phase)
                }
            }
        }
    }
}

/** Kartu pola antarmuka (tampak atas). */
@Composable
private fun InterfaceCards(o: SupportOptions, onPick: (InterfacePattern) -> Unit) {
    val phase by loopPhase(0f, 1f, 3200, label = "iface")
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InterfacePattern.entries.forEach { p ->
            Card(p.label, selected = o.interfacePattern == p, onClick = { onPick(p) }, width = 92.dp) {
                Canvas(Modifier.fillMaxSize()) {
                    interfaceTile(p, o.interfaceSpacing.toFloat(), Rect(6f, 6f, size.width - 6f, size.height - 6f), Amber, phase)
                }
            }
        }
    }
}

@Composable
private fun Card(label: String, selected: Boolean, onClick: () -> Unit, width: Dp = 112.dp, content: @Composable () -> Unit) {
    Column(
        Modifier
            .width(width)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) SharxGreen.copy(alpha = 0.16f) else Navy950)
            .border(if (selected) 2.dp else 1.dp, if (selected) SharxGreen else Navy700, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Pilih $label" }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(70.dp)) { content() }
        Text(label, color = if (selected) SharxGreen else TextHigh, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

/** Ringkasan satu baris untuk judul panel. */
fun supportSummary(o: SupportOptions): String = buildString {
    append(if (o.enabled) "${o.style.label} · ${o.thresholdAngle}°" else "Tanpa support")
    if (o.enabled && o.onPlateOnly) append(" · plat")
    if (o.enabled && o.footLayers > 0 && o.raftLayers == 0) append(" · foot ${o.footLayers}")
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

private fun f1(x: Double) = String.format(Locale.US, "%.1f", x)
private fun f2(x: Double) = String.format(Locale.US, "%.2f", x)
