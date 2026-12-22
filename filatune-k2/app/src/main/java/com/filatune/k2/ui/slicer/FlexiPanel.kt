package com.filatune.k2.ui.slicer

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.FlexiAxis
import com.filatune.k2.backend.slicer.FlexiCategory
import com.filatune.k2.backend.slicer.FlexiCheck
import com.filatune.k2.backend.slicer.FlexiCutShape
import com.filatune.k2.backend.slicer.FlexiDistribution
import com.filatune.k2.backend.slicer.FlexiExport
import com.filatune.k2.backend.slicer.FlexiJoint
import com.filatune.k2.backend.slicer.FlexiLayout
import com.filatune.k2.backend.slicer.FlexiMotion
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPreset
import com.filatune.k2.backend.slicer.FlexiPreview
import com.filatune.k2.backend.slicer.FlexiPrintMode
import com.filatune.k2.backend.slicer.FlexiSurface
import com.filatune.k2.backend.slicer.FlexiTile
import com.filatune.k2.backend.slicer.densityLabel
import com.filatune.k2.backend.slicer.densityRange
import com.filatune.k2.backend.slicer.joints
import com.filatune.k2.backend.slicer.motions
import com.filatune.k2.backend.slicer.multiPartPossible
import com.filatune.k2.backend.slicer.segmentLabel
import com.filatune.k2.backend.slicer.segmentRange
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import kotlin.math.PI

/** Mode pratinjau model (PRD §10). */
enum class FlexiView(val label: String, val note: String) {
    SOLID("Solid", "bentuk asli sebelum dipotong"),
    SEGMENTED("Segmen", "tiap warna = satu bagian"),
    JOINT("Sendi", "letak & ukuran sendi + celah"),
    EXPLODED("Exploded", "bagian direnggangkan"),
    MOTION("Gerak", "simulasi gerak sesuai parameter"),
    PRINT("Cetak", "susunan di plat saat dicetak"),
    SECTION("Penampang", "potongan tegak + layer pilihan"),
}

/** Tabel celah PRD §5 (mm per sisi). */
private val ClearanceTable = listOf(
    Triple("Geser rapat", 0.15, 0.20),
    Triple("Geser bebas", 0.20, 0.30),
    Triple("Rotasi", 0.25, 0.35),
    Triple("Engsel print-in-place", 0.30, 0.40),
    Triple("Ball-and-socket", 0.30, 0.40),
    Triple("Gerak bebas", 0.40, 0.50),
    Triple("Garis potong visual", 0.20, 0.35),
)

private fun num1(v: Double) = String.format(Locale.US, "%.1f", v).replace('.', ',')

/** Flexi / articulated generator: preset, pratinjau model, parameter beranimasi, validasi, versi & ekspor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlexiSection(vm: SlicerViewModel) {
    val f = vm.flexi
    val phase = flexiPhase()
    fun set(o: FlexiOptions) { vm.flexi = o.normalized() }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Flexi · model bersendi", color = TextHigh, fontWeight = FontWeight.SemiBold)
            Text(
                "Model dipotong menjadi bagian yang tetap menyatu lewat sendi mekanis (print-in-place atau rakit): bisa ditekuk, diputar, dilipat, digeser.",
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
    if (!f.enabled) {
        SegmentDiagram(f, phase, Modifier.fillMaxWidth().height(90.dp).padding(vertical = 4.dp))
        return
    }

    // 1 · Kategori & preset
    SectionTitle("Desain (${FlexiPreset.entries.size} preset)")
    var category by rememberSaveable { mutableStateOf(f.preset.category) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FlexiCategory.entries.forEach { c ->
            FilterChip(selected = category == c, onClick = { category = c }, label = { Text("${c.label} ${FlexiPreset.of(c).size}") }, colors = chipColors(SharxGreen))
        }
    }
    Text(category.note, color = TextLow, fontSize = 11.sp)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(FlexiPreset.of(category), key = { it.name }) { p ->
            PresetCard(p, selected = f.preset == p, phase) { set(f.withPreset(p)) }
        }
    }

    // 2 · Pratinjau model
    FlexiPreviewCard(vm, phase)

    // 3 · Segmentasi
    SectionTitle("Segmentasi")
    ChipRow(FlexiLayout.entries, f.layout, { it.label }) { l ->
        val n = f.copy(layout = l).normalized()
        set(if (n.joint != f.joint) n.copy(clearance = n.joint.clearance) else n)
    }
    FxNote(f.layout.note)
    SegmentDiagram(f, phase, Modifier.fillMaxWidth().height(120.dp).padding(vertical = 4.dp))
    if (f.layout == FlexiLayout.CHAIN) {
        FxLabel("Pola potongan")
        ChipRow(FlexiCutShape.entries, f.cut, { it.label }) { set(f.copy(cut = it)) }
        FxNote(f.cut.note + if (f.joint == FlexiJoint.HINGE) " (engsel lipat selalu memakai potongan lurus)" else "")
    }
    if (f.layout == FlexiLayout.GRID) {
        FxLabel("Bentuk ubin")
        ChipRow(FlexiTile.entries, f.tile, { it.label }) { set(f.copy(tile = it)) }
    }
    val sr = f.layout.segmentRange()
    FlexiSlider(f.layout.segmentLabel(), "${f.segments}", f.segments.toFloat(), sr.first.toFloat()..sr.last.toFloat(), sr.last - sr.first - 1) {
        set(f.copy(segments = it.roundToInt()))
    }
    f.layout.densityRange()?.let { dr ->
        FlexiSlider(f.layout.densityLabel(), "${f.density}", f.density.toFloat(), dr.first.toFloat()..dr.last.toFloat(), dr.last - dr.first - 1) {
            set(f.copy(density = it.roundToInt()))
        }
    }
    if (f.layout == FlexiLayout.CHAIN) {
        FxLabel("Sebaran ruas")
        ChipRow(FlexiDistribution.entries, f.distribution, { it.label }) { set(f.copy(distribution = it)) }
    }
    if (f.layout == FlexiLayout.CHAIN || f.layout == FlexiLayout.GRID) {
        FxLabel("Arah")
        ChipRow(FlexiAxis.entries, f.axis, { it.label }) { set(f.copy(axis = it)) }
    }

    // 4 · Sendi
    SectionTitle("Sendi")
    ChipRow(f.layout.joints, f.joint, { it.label }) { j -> set(f.copy(joint = j, clearance = j.clearance)) }
    FxNote(f.joint.note)
    JointDiagram(f, phase, Modifier.fillMaxWidth().height(150.dp).padding(vertical = 4.dp))

    // 5 · Celah & toleransi
    SectionTitle("Celah & toleransi")
    val ctx = vm.flexiContext()
    val inRange = f.clearance in f.joint.range
    FlexiSlider("Celah mekanis", "${mm2(f.clearance)} mm", f.clearance.toFloat(), 0.10f..0.60f, 49, if (inRange) TextHigh else Amber) {
        set(f.copy(clearance = (it * 100).roundToInt() / 100.0))
    }
    FlexiSlider("Celah visual", "${mm2(f.visualGap)} mm", f.visualGap.toFloat(), 0.20f..1.00f, 15) {
        set(f.copy(visualGap = (it * 20).roundToInt() / 20.0))
    }
    FlexiSlider("Retensi", num1(f.retention), f.retention.toFloat(), 0.4f..2.0f, 15) {
        set(f.copy(retention = (it * 10).roundToInt() / 10.0))
    }
    ClearanceDiagram(f, ctx.lineWidth, ctx.layerHeight, Modifier.fillMaxWidth().height(140.dp).padding(vertical = 4.dp))
    FxNote(
        "Celah visual = lebar garis potong di permukaan. Celah mekanis = jarak pin ↔ lubang di sendi (harus lebih besar dari " +
            "akurasi printer). Retensi = dalamnya penahan kerucut/bibir; makin besar makin sulit lepas.",
    )
    ClearanceTableView(f.joint)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Uji celah (kalibrasi)", color = TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("Tiap sendi memakai celah berbeda: 0,20 · 0,25 · … mm. Cetak, tekuk, pilih yang paling mulus.", color = TextLow, fontSize = 11.sp)
        }
        Switch(
            checked = f.calibration,
            enabled = f.layout == FlexiLayout.CHAIN,
            onCheckedChange = { set(f.copy(calibration = it)) },
            colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
        )
    }
    OutlinedButton(onClick = { vm.loadFlexiCoupon() }) { Text("Muat kupon uji celah (batang 120 mm)") }

    // 6 · Gerak
    SectionTitle("Gerak")
    ChipRow(f.layout.motions(f.joint), f.motion, { it.label }) { set(f.copy(motion = it)) }
    FxNote(f.motion.note)
    val angleLabel = when (f.motion) {
        FlexiMotion.FOLD -> "Sudut lipat"
        FlexiMotion.OPEN_CLOSE -> "Sudut buka"
        FlexiMotion.ROTATE, FlexiMotion.TWIST -> "Sudut putar"
        else -> "Rentang tekuk"
    }
    FlexiSlider(angleLabel, "${f.flexAngle.roundToInt()}°", f.flexAngle.toFloat(), 10f..90f, 15) { set(f.copy(flexAngle = (it / 5).roundToInt() * 5.0)) }
    if (f.joint == FlexiJoint.BALL || f.joint == FlexiJoint.UNIVERSAL || f.motion == FlexiMotion.MULTI) {
        FlexiSlider("Angguk (naik-turun)", "${f.tiltAngle.roundToInt()}°", f.tiltAngle.toFloat(), 0f..40f, 7) { set(f.copy(tiltAngle = (it / 5).roundToInt() * 5.0)) }
    }
    if (f.joint == FlexiJoint.SLIDE || f.motion == FlexiMotion.SLIDE || f.motion == FlexiMotion.EXPAND) {
        FlexiSlider("Jarak geser", "${num1(f.travel)} mm", f.travel.toFloat(), 1f..10f, 17) { set(f.copy(travel = (it * 2).roundToInt() / 2.0)) }
    }
    MotionDiagram(f, phase, Modifier.fillMaxWidth().height(130.dp).padding(vertical = 4.dp))

    // 7 · Mode cetak
    SectionTitle("Mode cetak")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FlexiPrintMode.entries.forEach { m ->
            val possible = m == FlexiPrintMode.IN_PLACE || f.copy(printMode = m).multiPartPossible()
            FilterChip(selected = f.printMode == m, enabled = possible, onClick = { set(f.copy(printMode = m)) }, label = { Text(m.label) }, colors = chipColors(SharxGreen))
        }
    }
    FxNote(f.printMode.note + if (!f.multiPartPossible()) " · Mode rakit hanya untuk ruas, kisi & kelopak (bukan living hinge)." else "")
    PrintModeDiagram(f, phase, Modifier.fillMaxWidth().height(90.dp).padding(vertical = 4.dp))

    // 8 · Permukaan
    SectionTitle("Garis potong permukaan")
    ChipRow(FlexiSurface.entries, f.surface, { it.label }) { set(f.copy(surface = it)) }
    if (f.surface != FlexiSurface.NONE) {
        FlexiSlider("Kedalaman alur", "${num1(f.surfaceDepth)} mm", f.surfaceDepth.toFloat(), 0.3f..1.5f, 11) { set(f.copy(surfaceDepth = (it * 10).roundToInt() / 10.0)) }
    }
    SurfaceDiagram(f, phase, Modifier.fillMaxWidth().height(110.dp).padding(vertical = 4.dp))
    FxNote("Alur dangkal hanya di kulit luar (sisik, heksagon, lintang …) untuk tampilan; tidak menembus sendi.")

    // 9 · Validasi
    SectionTitle("Validasi")
    ValidationList(vm)

    // 10 · Versi & ekspor
    SectionTitle("Versi & ekspor")
    VersionsAndExport(vm)
}

// ------------------------------------------------------------------ bagian-bagian

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = SharxGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

@Composable
private fun FxLabel(text: String) = Text(text, color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun FxNote(text: String) = Text(text, color = TextLow, fontSize = 11.sp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { v -> FilterChip(selected = v == selected, onClick = { onPick(v) }, label = { Text(label(v)) }, colors = chipColors(SharxGreen)) }
    }
}

@Composable
private fun FlexiSlider(
    label: String,
    value: String,
    v: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueColor: Color = TextHigh,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMid, fontSize = 12.sp, modifier = Modifier.width(104.dp))
        Slider(
            value = v.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            steps = steps.coerceAtLeast(0),
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = SharxGreen, activeTrackColor = SharxGreen),
        )
        Text(value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun PresetCard(p: FlexiPreset, selected: Boolean, phase: State<Float>, onClick: () -> Unit) {
    Column(
        Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Navy700 else Navy900)
            .border(if (selected) 2.dp else 1.dp, if (selected) SharxGreen else Navy600, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
    ) {
        PresetThumb(p, phase, Modifier.fillMaxWidth().height(64.dp))
        Text(p.label, color = TextHigh, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text("${p.layout.label} · ${p.joint.label}", color = TextLow, fontSize = 9.sp, maxLines = 2, lineHeight = 11.sp)
    }
}

@Composable
private fun ClearanceTableView(joint: FlexiJoint) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).background(Navy900).padding(6.dp)) {
        Text("Tabel celah PRD (mm per sisi)", color = TextMid, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        ClearanceTable.forEach { (name, lo, hi) ->
            val active = name == joint.table
            Row(Modifier.fillMaxWidth().background(if (active) SharxGreen.copy(alpha = 0.15f) else Color.Transparent).padding(horizontal = 4.dp, vertical = 1.dp)) {
                Text(name, color = if (active) SharxGreen else TextLow, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text("${mm2(lo)} – ${mm2(hi)}", color = if (active) SharxGreen else TextLow, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ValidationList(vm: SlicerViewModel) {
    val st = vm.flexiStudio
    val p = st.preview
    when {
        vm.model == null -> FxNote("Buka model (atau model contoh) untuk validasi.")
        p == null && st.busy -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SharxGreen)
            Spacer(Modifier.width(8.dp))
            FxNote("Memeriksa mesh, sendi, celah & tabrakan…")
        }
        p == null -> FxNote("Belum ada hasil.")
        else -> Column {
            val fails = p.checks.count { it.level == FlexiCheck.Level.FAIL }
            val warns = p.checks.count { it.level == FlexiCheck.Level.WARN }
            Text(
                when {
                    fails > 0 -> "$fails masalah harus diperbaiki sebelum dicetak."
                    warns > 0 -> "Bisa dicetak, $warns catatan perlu diperhatikan."
                    else -> "Semua pemeriksaan lolos."
                },
                color = if (fails > 0) Coral else if (warns > 0) Amber else Mint,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            p.checks.forEach { c ->
                Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                    val col = when (c.level) { FlexiCheck.Level.OK -> Mint; FlexiCheck.Level.WARN -> Amber; FlexiCheck.Level.FAIL -> Coral }
                    Box(Modifier.padding(top = 4.dp).size(8.dp).clip(CircleShape).background(col))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(c.title, color = TextHigh, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(c.detail, color = TextLow, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionsAndExport(vm: SlicerViewModel) {
    val st = vm.flexiStudio
    val context = LocalContext.current
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    val launchers = FlexiExport.Format.entries.associateWith { fmt ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(fmt.mime)) { uri -> if (uri != null) vm.exportFlexi(uri, fmt, toast) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { st.saveVersion(vm.flexi); toast("Versi parameter disimpan.") }) { Text("Simpan versi") }
        FlexiExport.Format.entries.forEach { fmt ->
            OutlinedButton(enabled = vm.model != null && !st.exporting, onClick = { launchers.getValue(fmt).launch(vm.flexiFileName(fmt)) }) { Text(fmt.label) }
        }
    }
    if (st.exporting) Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SharxGreen)
        Spacer(Modifier.width(8.dp))
        FxNote("Mengekspor mesh bersendi (tinggi layer asli)…")
    }
    FxNote("Ekspor = mesh bertingkat per layer yang sudah berisi sendi, bisa dibuka di slicer lain. Mode rakit: bagian sudah direnggangkan di plat.")
    if (st.versions.isEmpty()) {
        FxNote("Belum ada versi tersimpan. Simpan versi sebelum bereksperimen agar bisa kembali.")
    } else {
        val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
        st.versions.forEach { v ->
            val current = v.options == vm.flexi
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp)).background(if (current) Navy700 else Navy900).padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(v.label, color = TextHigh, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${fmt.format(Date(v.time))} · ${v.options.segments} bagian · celah ${mm2(v.options.clearance)}", color = TextLow, fontSize = 10.sp)
                }
                TextButton(enabled = !current, onClick = { vm.flexi = v.options.copy(enabled = true); toast("Kembali ke ${v.label}.") }) { Text(if (current) "Aktif" else "Pakai") }
                IconButton(onClick = { st.deleteVersion(v) }) { Icon(Icons.Default.Delete, contentDescription = "Hapus ${v.label}", tint = TextLow) }
            }
        }
    }
}

// ------------------------------------------------------------------ pratinjau model

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlexiPreviewCard(vm: SlicerViewModel, phase: State<Float>) {
    val st = vm.flexiStudio
    val p = st.preview
    var view by rememberSaveable { mutableStateOf(FlexiView.SEGMENTED) }
    var layer by remember(p) { mutableIntStateOf(p?.repIndex ?: 0) }
    SectionTitle("Pratinjau model")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FlexiView.entries.forEach { v -> FilterChip(selected = view == v, onClick = { view = v }, label = { Text(v.label) }, colors = chipColors(Cyan)) }
    }
    Box(
        Modifier.fillMaxWidth().height(240.dp).padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(Navy900),
        contentAlignment = Alignment.Center,
    ) {
        when {
            vm.model == null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                Text("Belum ada model. Buka file 3D, atau coba model contoh:", color = TextMid, fontSize = 12.sp, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { vm.loadFlexiSample(FlexiLayout.CHAIN) }) { Text("Batang") }
                    TextButton(onClick = { vm.loadFlexiSample(FlexiLayout.BANDS) }) { Text("Bola") }
                    TextButton(onClick = { vm.loadFlexiSample(FlexiLayout.GRID) }) { Text("Panel") }
                }
            }
            p == null -> if (st.busy) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = SharxGreen)
                Spacer(Modifier.width(8.dp))
                Text("Memotong model…", color = TextMid, fontSize = 12.sp)
            } else Text("Pratinjau tidak tersedia untuk model ini.", color = TextLow, fontSize = 12.sp)
            else -> Crossfade(targetState = p, animationSpec = tween(350), label = "flexi-preview") { shown ->
                FlexiModelView(shown, view, layer.coerceIn(0, (shown.layers.size - 1).coerceAtLeast(0)), phase, Modifier.fillMaxSize())
            }
        }
        if (st.busy && p != null) {
            CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp), strokeWidth = 2.dp, color = SharxGreen)
        }
    }
    if (p != null) {
        Text(
            "${p.parts.size} bagian · ${p.joints.size} sendi · ${view.note}",
            color = TextMid,
            fontSize = 11.sp,
        )
        if (view == FlexiView.SECTION && p.layers.isNotEmpty()) {
            val z = p.layers[layer.coerceIn(0, p.layers.size - 1)].z
            FlexiSlider("Layer", "Z ${num1(z.toDouble())}", layer.toFloat(), 0f..(p.layers.size - 1).coerceAtLeast(1).toFloat(), (p.layers.size - 2).coerceAtLeast(0)) {
                layer = it.roundToInt()
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { vm.loadFlexiSample(p.options.layout) }) { Text("Ganti ke model contoh ${p.options.layout.label.lowercase()}", fontSize = 11.sp) }
        }
    }
}

/**
 * Setelah slice (Flexi aktif): animasi artikulasi hasil potongan — memperlihatkan bagaimana model bergerak
 * setelah dicetak. Berputar otomatis, atau geser jari / slider untuk menggerakkannya sendiri.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlexiMotionCard(vm: SlicerViewModel, height: androidx.compose.ui.unit.Dp = 250.dp) {
    if (!vm.flexi.enabled) return
    val p = vm.flexiStudio.preview ?: return
    var playing by rememberSaveable { mutableStateOf(true) }
    var view by rememberSaveable { mutableStateOf(FlexiView.MOTION) }
    val auto = flexiPhase()
    // Posisi manual: sin(t) = -1..1 (tekuk penuh ke satu sisi .. sisi lain).
    val manual = remember { androidx.compose.runtime.mutableFloatStateOf((PI / 2).toFloat()) }
    val phase: State<Float> = if (playing) auto else manual
    com.filatune.k2.ui.components.Panel(accent = Cyan) {
        Text("Animasi artikulasi", color = Cyan, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
        Text(
            "Begini ${p.parts.size} bagian & ${p.joints.size} sendi hasil slice bergerak setelah dicetak " +
                "(${p.options.motion.label.lowercase()}, ±${p.options.flexAngle / 2}°). Geser gambar untuk menggerakkan.",
            color = TextMid,
            fontSize = 11.sp,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(FlexiView.MOTION, FlexiView.EXPLODED, FlexiView.JOINT, FlexiView.PRINT).forEach { v ->
                FilterChip(selected = view == v, onClick = { view = v }, label = { Text(v.label) }, colors = chipColors(Cyan))
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Navy900)
                .testTag("flexi-motion")
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, dx ->
                        change.consume()
                        playing = false
                        manual.floatValue = (manual.floatValue + dx / size.width * PI.toFloat()).coerceIn((-PI / 2).toFloat(), (PI / 2).toFloat())
                    }
                },
        ) {
            FlexiModelView(p, view, 0, phase, Modifier.fillMaxSize())
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { playing = !playing }) { Text(if (playing) "Jeda" else "Putar otomatis") }
            Slider(
                value = sin(phase.value),
                onValueChange = { playing = false; manual.floatValue = kotlin.math.asin(it.coerceIn(-1f, 1f)) },
                valueRange = -1f..1f,
                colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan),
                modifier = Modifier.weight(1f),
            )
        }
        if (vm.flexi != p.options) Text("Pengaturan Flexi berubah sejak pratinjau ini; slice ulang untuk hasil terbaru.", color = TextLow, fontSize = 11.sp)
    }
}

/** Data gambar yang dihitung sekali per pratinjau. */
private class ModelCache(val p: FlexiPreview) {
    val parts: List<Path> = p.parts.map { ringsPath(it.rings) }
    val outline: Path = ringsPath(p.outline)
    val print: Path = ringsPath(p.printLayout)
    val printBounds: FloatArray = boundsOf(p.printLayout) ?: p.bounds
    val ax = p.info.axisX.toFloat()
    val ay = p.info.axisY.toFloat()
    val cx = p.info.centerX.toFloat()
    val cy = p.info.centerY.toFloat()

    /** Pivot rantai antar bagian berurutan (koordinat model). */
    val pivots: List<Offset> = run {
        val js = p.joints.filter { it.island == 0 }.sortedBy { (it.x - p.info.centerX) * p.info.axisX + (it.y - p.info.centerY) * p.info.axisY }
        if (js.size == p.parts.size - 1) js.map { Offset(it.x.toFloat(), it.y.toFloat()) }
        else p.parts.zipWithNext { a, b -> Offset((a.cx + b.cx) / 2, (a.cy + b.cy) / 2) }
    }

    /** Bagian pusat (hub) untuk kelopak radial. */
    val hub: Int = p.parts.indices.minByOrNull { hypot(p.parts[it].cx - cx, p.parts[it].cy - cy) } ?: 0

    /** Titik penanda putaran (titik terjauh ke kanan) tiap bagian. */
    val markers: List<Offset> = p.parts.map { part ->
        var best = Offset(part.cx, part.cy)
        for (r in part.rings) for (i in 0 until r.size / 2) if (r[2 * i] > best.x) best = Offset(r[2 * i], r[2 * i + 1])
        best
    }

    /** Per bagian dari penampang: zBawah, zAtas, |t| maks. */
    val partZ: Array<FloatArray> = Array(p.parts.size.coerceAtLeast(1)) { floatArrayOf(Float.MAX_VALUE, -Float.MAX_VALUE, 0f) }.also { arr ->
        for (b in p.section) {
            if (b.part !in arr.indices) continue
            val a = arr[b.part]
            a[0] = min(a[0], b.z - b.h / 2); a[1] = max(a[1], b.z + b.h / 2); a[2] = max(a[2], max(abs(b.t0), abs(b.t1)))
        }
    }

    /** Urutan bagian dari dalam ke luar (cincin/teleskop). */
    val rank: IntArray = run {
        val order = p.parts.indices.sortedBy { partZ.getOrNull(it)?.get(2) ?: 0f }
        IntArray(p.parts.size).also { r -> order.forEachIndexed { i, k -> r[k] = i } }
    }

    /** Posisi sendi di garis penampang (t) untuk lipat tampak samping. */
    val pivotT: List<Float> = pivots.map { (it.x - p.sectionLine[0]) * p.sectionLine[2] + (it.y - p.sectionLine[1]) * p.sectionLine[3] }

    private val layerPaths = HashMap<Int, Path>()
    fun layer(i: Int): Path = layerPaths.getOrPut(i) { ringsPath(p.layers[i].rings) }

    companion object {
        fun ringsPath(rings: List<FloatArray>): Path = Path().apply {
            fillType = PathFillType.EvenOdd
            for (r in rings) {
                if (r.size < 6) continue
                moveTo(r[0], r[1])
                for (i in 1 until r.size / 2) lineTo(r[2 * i], r[2 * i + 1])
                close()
            }
        }

        fun boundsOf(rings: List<FloatArray>): FloatArray? {
            if (rings.isEmpty()) return null
            val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (r in rings) for (i in 0 until r.size / 2) {
                b[0] = min(b[0], r[2 * i]); b[1] = min(b[1], r[2 * i + 1]); b[2] = max(b[2], r[2 * i]); b[3] = max(b[3], r[2 * i + 1])
            }
            return b
        }
    }
}

@Composable
private fun FlexiModelView(p: FlexiPreview, view: FlexiView, layer: Int, phase: State<Float>, modifier: Modifier) {
    val cache = remember(p) { ModelCache(p) }
    Canvas(modifier.semantics { contentDescription = "Pratinjau Flexi ${view.label}: ${p.parts.size} bagian, ${p.joints.size} sendi" }) {
        val t = phase.value
        when (view) {
            FlexiView.SOLID -> top(cache, p.bounds) { s ->
                drawPath(cache.outline, SharxGreen.copy(alpha = 0.75f))
                drawPath(cache.outline, Color.Black.copy(alpha = 0.4f), style = Stroke(1.2f / s))
            }
            FlexiView.SEGMENTED -> top(cache, p.bounds) { s -> drawParts(cache, s) }
            FlexiView.JOINT -> top(cache, p.bounds) { s ->
                cache.parts.forEach { drawPath(it, Navy600.copy(alpha = 0.7f)) }
                val pulse = 0.5f + 0.5f * sin(t * 2f)
                for (j in p.joints) {
                    val c = Offset(j.x.toFloat(), j.y.toFloat())
                    val col = jointColor(j.joint)
                    drawCircle(col.copy(alpha = 0.35f), (j.radius + j.clearance).toFloat() + pulse * 1.2f, c)
                    drawCircle(col, j.radius.toFloat(), c)
                    drawCircle(Navy900, (j.radius + j.clearance).toFloat(), c, style = Stroke(1f / s))
                }
            }
            FlexiView.EXPLODED -> {
                val chain = p.options.layout == FlexiLayout.CHAIN || p.options.layout == FlexiLayout.GRID
                val dim = max(p.bounds[2] - p.bounds[0], p.bounds[3] - p.bounds[1])
                val spread = max(3f, dim * 0.08f) * (0.55f + 0.45f * sin(t))
                val n = p.parts.size
                val grow = if (chain) spread * (n - 1) / 2f + 2f else spread * 1.4f + 2f
                val b = floatArrayOf(p.bounds[0] - grow, p.bounds[1] - grow, p.bounds[2] + grow, p.bounds[3] + grow)
                top(cache, b) { s ->
                    p.parts.forEachIndexed { k, part ->
                        val off = if (p.options.layout == FlexiLayout.CHAIN) {
                            Offset(cache.ax, cache.ay) * ((k - (n - 1) / 2f) * spread)
                        } else {
                            val d = Offset(part.cx - cache.cx, part.cy - cache.cy)
                            val l = d.getDistance()
                            if (l < 1e-3f) Offset.Zero else d * (spread / l * (1f + cache.rank[k] * 0.3f))
                        }
                        translate(off.x, off.y) {
                            drawPath(cache.parts[k], partColor(k).copy(alpha = 0.85f))
                            drawPath(cache.parts[k], Color.Black.copy(alpha = 0.35f), style = Stroke(1f / s))
                        }
                    }
                }
            }
            FlexiView.MOTION -> drawMotion(cache, t)
            FlexiView.PRINT -> {
                val b = cache.printBounds
                top(cache, floatArrayOf(b[0] - 4f, b[1] - 4f, b[2] + 4f, b[3] + 4f)) { s ->
                    var g = (b[0] / 10f).toInt() * 10f
                    while (g < b[2] + 4f) { drawLine(Navy700, Offset(g, b[1] - 4f), Offset(g, b[3] + 4f), 1f / s); g += 10f }
                    g = (b[1] / 10f).toInt() * 10f
                    while (g < b[3] + 4f) { drawLine(Navy700, Offset(b[0] - 4f, g), Offset(b[2] + 4f, g), 1f / s); g += 10f }
                    drawPath(cache.print, SharxGreen.copy(alpha = 0.8f))
                    drawPath(cache.print, Color.Black.copy(alpha = 0.4f), style = Stroke(1f / s))
                }
            }
            FlexiView.SECTION -> {
                val sideArea = Rect(8f, 8f, size.width - 8f, size.height * 0.55f)
                side(cache, sideArea) { x, y, sx, sz ->
                    for (b in p.section) drawRect(partColor(b.part).copy(alpha = 0.85f), Offset(x(b.t0), y(b.z + b.h / 2)), Size((b.t1 - b.t0) * sx, max(1f, b.h * sz)))
                    if (layer in p.layers.indices) {
                        val ly = y(p.layers[layer].z)
                        drawLine(Coral, Offset(sideArea.left, ly), Offset(sideArea.right, ly), 2f)
                    }
                }
                if (layer in p.layers.indices) {
                    val area = Size(size.width, size.height * 0.42f)
                    translate(0f, size.height * 0.58f) {
                        topIn(area, p.bounds) { s ->
                            drawPath(cache.layer(layer), Cyan.copy(alpha = 0.8f))
                            drawPath(cache.layer(layer), Color.Black.copy(alpha = 0.4f), style = Stroke(1f / s))
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawParts(cache: ModelCache, s: Float) {
    cache.parts.forEachIndexed { k, path ->
        drawPath(path, partColor(k).copy(alpha = 0.85f))
        drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(1f / s))
    }
}

/** Tampak atas dengan sumbu Y model ke atas. */
private inline fun DrawScope.top(cache: ModelCache, b: FloatArray, block: DrawScope.(Float) -> Unit) = topIn(size, b, block)

private inline fun DrawScope.topIn(area: Size, b: FloatArray, block: DrawScope.(Float) -> Unit) {
    val pad = 10f
    val w = max(b[2] - b[0], 1e-3f)
    val h = max(b[3] - b[1], 1e-3f)
    val s = min((area.width - 2 * pad) / w, (area.height - 2 * pad) / h)
    val ox = (area.width - w * s) / 2
    val oy = (area.height + h * s) / 2
    withTransform({
        translate(ox, oy)
        scale(s, -s, Offset.Zero)
        translate(-b[0], -b[1])
    }) { block(s) }
}

/** Tampak samping (penampang): t mendatar, z tegak; model pipih diperbesar tegak maks 4×. */
private inline fun DrawScope.side(
    cache: ModelCache,
    area: Rect,
    block: DrawScope.(x: (Float) -> Float, y: (Float) -> Float, sx: Float, sz: Float) -> Unit,
) {
    val p = cache.p
    val half = p.sectionLine[4]
    val zh = max(p.zMax - p.zMin, 0.5f)
    val sx = area.width / (2 * half)
    val sz = min(sx * 4f, area.height / zh)
    val left = area.left
    val bottom = area.top + (area.height + zh * sz) / 2
    block({ (it + half) * sx + left }, { bottom - (it - p.zMin) * sz }, sx, sz)
}

/** Simulasi gerak: rantai menekuk/bergelombang, engsel melipat, kelopak membuka, cincin & pita berputar, spiral memanjang. */
private fun DrawScope.drawMotion(cache: ModelCache, t: Float) {
    val p = cache.p
    val o = p.options
    val amp = o.flexAngle.toFloat() / 2f
    val sideMotion = o.motion == FlexiMotion.FOLD || o.motion == FlexiMotion.EXPAND || o.layout == FlexiLayout.BANDS || o.layout == FlexiLayout.SPIRAL
    if (sideMotion) {
        val area = Rect(8f, 8f, size.width - 8f, size.height - 8f)
        side(cache, area) { x, y, sx, sz ->
            val stretch = if (o.layout == FlexiLayout.SPIRAL) 1f + 0.25f * (0.5f + 0.5f * sin(t)) else 1f
            for (b in p.section) {
                val col = partColor(b.part).copy(alpha = 0.85f)
                when {
                    o.motion == FlexiMotion.FOLD -> {
                        // Lipat berurutan di tiap sendi (pivot di tengah tinggi untuk engsel, di dasar untuk living hinge).
                        val k = b.part
                        val zp = if (o.joint == FlexiJoint.LIVING) p.zMin else (p.zMin + p.zMax) / 2
                        val a = amp * 2f * (0.5f + 0.5f * sin(t))
                        foldNested(cache, k, 0, x, y, zp, a) {
                            drawRect(col, Offset(x(b.t0), y(b.z + b.h / 2)), Size((b.t1 - b.t0) * sx, max(1f, b.h * sz)))
                        }
                    }
                    o.layout == FlexiLayout.RINGS -> {
                        val lift = o.travel.toFloat() * cache.rank.getOrElse(b.part) { 0 } * (0.5f + 0.5f * sin(t))
                        drawRect(col, Offset(x(b.t0), y(b.z + b.h / 2 + lift)), Size((b.t1 - b.t0) * sx, max(1f, b.h * sz)))
                    }
                    else -> {
                        val z = p.zMin + (b.z - p.zMin) * stretch
                        drawRect(col, Offset(x(b.t0), y(z + b.h * stretch / 2)), Size((b.t1 - b.t0) * sx, max(1f, b.h * sz * stretch)))
                    }
                }
            }
            if (o.layout == FlexiLayout.BANDS) {
                // Penanda pita berputar mengelilingi sumbu tegak.
                cache.partZ.forEachIndexed { k, z ->
                    if (z[1] < z[0]) return@forEachIndexed
                    val th = (t + k) * (if (k % 2 == 0) 1f else -1f)
                    val r = z[2] * 0.9f
                    val alpha = if (cos(th) > 0) 1f else 0.3f
                    drawLine(Navy900.copy(alpha = alpha), Offset(x(r * sin(th)), y(z[0] + 0.3f)), Offset(x(r * sin(th)), y(z[1] - 0.3f)), 3f)
                }
                drawLine(Amber, Offset(x(0f), y(p.zMin)), Offset(x(0f), y(p.zMax)), 2f)
            }
        }
        return
    }
    val dim = max(p.bounds[2] - p.bounds[0], p.bounds[3] - p.bounds[1])
    val grow = dim * 0.2f
    val b = floatArrayOf(p.bounds[0] - grow, p.bounds[1] - grow, p.bounds[2] + grow, p.bounds[3] + grow)
    top(cache, b) { s ->
        p.parts.forEachIndexed { k, part ->
            val col = partColor(k).copy(alpha = 0.85f)
            val draw: DrawScope.() -> Unit = {
                drawPath(cache.parts[k], col)
                drawPath(cache.parts[k], Color.Black.copy(alpha = 0.35f), style = Stroke(1f / s))
            }
            when (o.layout) {
                FlexiLayout.CHAIN -> {
                    if (o.motion == FlexiMotion.SLIDE) {
                        var d = 0f
                        for (j in 0 until min(k, cache.pivots.size)) d += o.travel.toFloat() * 0.5f * (0.5f + 0.5f * sin(t - j * 0.8f))
                        translate(cache.ax * d, cache.ay * d) { draw() }
                    } else yawNested(cache, k, 0, t, amp, o.motion, draw)
                }
                FlexiLayout.RADIAL -> {
                    if (k == cache.hub) draw() else {
                        val a = Math.toRadians(o.flexAngle).toFloat() * (0.5f + 0.5f * sin(t))
                        val f = 1f - 0.5f * (1f - cos(a))
                        scale(f, f, Offset(cache.cx, cache.cy)) { draw() }
                    }
                }
                FlexiLayout.RINGS -> {
                    val rot = amp * sin(t + k) * if (cache.rank[k] % 2 == 0) 1f else -1f
                    rotate(rot, Offset(cache.cx, cache.cy)) {
                        draw()
                        drawCircle(Navy900, max(0.8f, dim * 0.015f), cache.markers[k])
                    }
                }
                else -> {
                    val w = sin(t - (part.cx + part.cy) / max(dim, 1f) * 6f)
                    rotate(amp / 4f * w, Offset(part.cx, part.cy)) { draw() }
                }
            }
        }
    }
}

/** Kinematika maju tampak atas: bagian k diputar di semua sendi sebelum dirinya. */
private fun DrawScope.yawNested(cache: ModelCache, k: Int, j: Int, t: Float, amp: Float, m: FlexiMotion, draw: DrawScope.() -> Unit) {
    if (j >= k || j >= cache.pivots.size) { draw(); return }
    val a = when (m) {
        FlexiMotion.BEND -> amp * 0.6f * sin(t)
        FlexiMotion.ROTATE -> amp * 0.6f * (kotlin.math.floor(sin(t) * 3f + 0.5f) / 3f)
        else -> amp * 0.7f * sin(t - j * 0.9f)
    }
    rotate(a, cache.pivots[j]) { yawNested(cache, k, j + 1, t, amp, m, draw) }
}

/** Lipat tampak samping: bagian k diputar di sendi-sendi sebelumnya (akordeon). */
private fun DrawScope.foldNested(cache: ModelCache, k: Int, j: Int, x: (Float) -> Float, y: (Float) -> Float, zp: Float, a: Float, draw: DrawScope.() -> Unit) {
    if (j >= k || j >= cache.pivotT.size) { draw(); return }
    val sign = if (j % 2 == 0) -1f else 1f
    rotate(sign * a, Offset(x(cache.pivotT[j]), y(zp))) { foldNested(cache, k, j + 1, x, y, zp, a, draw) }
}
