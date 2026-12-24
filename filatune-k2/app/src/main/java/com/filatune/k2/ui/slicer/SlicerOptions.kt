package com.filatune.k2.ui.slicer

import com.filatune.k2.ui.components.loopPhase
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.SpeedTune
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.SpeedLine
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.backend.model.WallOrder
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.IroningPattern
import com.filatune.k2.backend.slicer.IroningType
import com.filatune.k2.backend.slicer.PatternSampler
import com.filatune.k2.backend.slicer.SurfaceFinish
import com.filatune.k2.backend.slicer.SurfaceOptions
import com.filatune.k2.backend.slicer.TuneOptions
import com.filatune.k2.backend.slicer.bottomShellCount
import com.filatune.k2.backend.slicer.topShellCount
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import com.filatune.k2.ui.visual.PatternSamples
import com.filatune.k2.ui.visual.SettingVisual
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun f2(x: Double) = String.format(Locale.US, "%.2f", x)
private fun f1(x: Double) = String.format(Locale.US, "%.1f", x)

/** Teks sorotan untuk parameter yang terakhir diubah. */
fun focusText(f: ParamFocus?, vm: SlicerViewModel, v: ProfileValues): String? = when (f) {
    null -> null
    ParamFocus.INFILL -> "Pola isian: ${(vm.infillOverride ?: v.infillPattern)?.label ?: "—"}"
    ParamFocus.DENSITY -> "Kepadatan isian ${vm.infillPercent ?: v.infillPercent}%"
    ParamFocus.SURFACE -> "Atas ${vm.surface.top.label} · bawah ${vm.surface.bottom.label}"
    ParamFocus.IRONING -> "Ironing: ${vm.surface.ironingType(v).label}"
    ParamFocus.LAYER -> "Layer height ${f2(v.layerHeight)} mm"
    ParamFocus.WALLS -> "Wall loops ${v.walls}"
    ParamFocus.SHELLS -> "Atap ${v.topShellCount()} · alas ${v.bottomShellCount()} layer"
    ParamFocus.SPEED -> "Dinding luar ${v.speeds.outerWall} · infill ${v.speeds.sparseInfill} mm/s"
    ParamFocus.BRIM -> "Brim: ${vm.brim.label}"
}

// ---------------------------------------------------------------- Tile pola

/** Fase animasi bersama untuk satu baris tile (satu transisi, bukan satu per tile). */
@Composable
private fun rowPhase(periodMs: Int = 3200): State<Float> =
    loopPhase(0.35f, 1.35f, periodMs, label = "tiles")

/** Layer contoh untuk tile: pola 3D 8 layer sepanjang periode, pola 2D dua layer berselang. */
private const val SURFACE_TILE_SPACING = 4.0

private fun tileLayers(p: InfillPattern, density: Int, surface: Boolean): List<List<List<Offset>>> {
    // Permukaan padat asli (jarak = lebar garis) menyatu jadi blok penuh di tile kecil; tile memakai jarak
    // 4× agar arah & bentuk pola terlihat. Kerapatan asli tampil di animasi dampak 3D.
    if (surface) return listOf(45.0, 135.0).map { PatternSamples.unit(PatternSampler.surface(p, it, PatternSampler.LINE * SURFACE_TILE_SPACING)) }
    val n = PatternSampler.steps(p, density)
    val ks = if (p.threeD) (0 until 8).map { it * n / 8 }.distinct() else listOf(0, min(1, n - 1)).distinct()
    return ks.map { PatternSamples.layer(p, density, it) }
}

/**
 * Baris tile pola yang bisa digulir; tiap tile menganimasikan pola nyata dari mesin slicer
 * (pola 3D berubah antar layer, pola 2D digambar nozzle). [surface] = contoh permukaan padat.
 */
@Composable
fun PatternRow(
    patterns: List<InfillPattern>,
    selected: InfillPattern?,
    density: Int,
    surface: Boolean,
    accent: Color,
    label: String,
    onPick: (InfillPattern) -> Unit,
) {
    val phase = rowPhase()
    val state = rememberLazyListState()
    LaunchedEffect(Unit) {
        val i = patterns.indexOf(selected)
        if (i > 0) state.scrollToItem(max(0, i - 1))
    }
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        items(patterns, key = { it.name }) { p ->
            PatternTile(p, density, surface, p == selected, accent, phase) { onPick(p) }
        }
    }
}

@Composable
private fun PatternTile(p: InfillPattern, density: Int, surface: Boolean, selected: Boolean, accent: Color, phase: State<Float>, onClick: () -> Unit) {
    val layers by produceState<List<List<List<Offset>>>?>(null, p, density, surface) {
        value = withContext(Dispatchers.Default) { tileLayers(p, density, surface) }
    }
    Column(
        Modifier
            .width(92.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Navy800)
            .border(if (selected) 2.dp else 1.dp, if (selected) accent else Navy600, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                this.selected = selected
                contentDescription = "Pola ${p.label}"
            }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(78.dp).clip(RoundedCornerShape(8.dp)).background(Navy950).clipToBounds()) {
            val ls = layers ?: return@Canvas
            if (ls.isEmpty()) return@Canvas
            val t = phase.value - floor(phase.value)
            // Perbesar bagian tengah agar garis tetap terlihat di tile kecil.
            val zoom = 1.7f
            val s = size.width * zoom
            val o = (size.width - s) / 2f
            val map: (Offset) -> Offset = { u -> Offset(o + u.x * s, o + u.y * s) }
            val lw = max(1.2f, PatternSamples.LINE * s * 0.9f)
            val color = if (selected) accent else Cyan
            if (p.threeD && !surface) {
                val k = floor(t * ls.size).toInt().coerceIn(0, ls.lastIndex)
                drawLines(ls[k], map, color, lw)
                // Penanda tinggi z (pola 3D berubah tiap layer).
                drawLine(Navy600, Offset(size.width - 4f, size.height - 3f), Offset(size.width - 4f, 3f), 3f)
                drawCircle(Amber, 3.5f, Offset(size.width - 4f, size.height - 3f - (size.height - 6f) * (k + 0.5f) / ls.size))
            } else {
                val k = if (t < 0.5f || ls.size < 2) 0 else 1
                drawLines(ls[k], map, color.copy(alpha = if (surface) 0.45f else 0.25f), lw)
                traceLines(ls[k], map, (t * 2f) % 1f, color, lw)?.let { drawCircle(Amber, max(3f, lw), it) }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            p.label,
            color = if (selected) accent else TextHigh,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 2,
            textAlign = TextAlign.Center,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
        if (p.threeD && !surface) Text("3D", color = Amber, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

private fun DrawScope.drawLines(lines: List<List<Offset>>, map: (Offset) -> Offset, color: Color, width: Float) {
    val path = Path()
    for (l in lines) {
        if (l.size < 2) continue
        val a = map(l[0]); path.moveTo(a.x, a.y)
        for (i in 1 until l.size) { val b = map(l[i]); path.lineTo(b.x, b.y) }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Hanya bagian yang terlihat di tile (titik di luar kotak dilewati dalam hitungan panjang). */
private fun DrawScope.traceLines(lines: List<List<Offset>>, map: (Offset) -> Offset, fraction: Float, color: Color, width: Float): Offset? {
    fun inside(p: Offset) = p.x >= -2 && p.y >= -2 && p.x <= size.width + 2 && p.y <= size.height + 2
    var total = 0f
    for (l in lines) for (i in 1 until l.size) {
        val a = map(l[i - 1]); val b = map(l[i])
        if (inside(a) || inside(b)) total += (b - a).getDistance()
    }
    var remain = total * fraction
    val path = Path()
    var head: Offset? = null
    outer@ for (l in lines) {
        if (l.size < 2) continue
        var a = map(l[0])
        path.moveTo(a.x, a.y)
        for (i in 1 until l.size) {
            val b = map(l[i])
            if (!inside(a) && !inside(b)) { path.moveTo(b.x, b.y); a = b; continue }
            val len = (b - a).getDistance()
            if (remain <= len) {
                val p = a + (b - a) * (if (len > 0f) remain / len else 0f)
                path.lineTo(p.x, p.y)
                head = p
                break@outer
            }
            path.lineTo(b.x, b.y)
            head = b
            remain -= len
            a = b
        }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    return head
}

// ---------------------------------------------------------------- Infill

@Composable
fun InfillSection(vm: SlicerViewModel, v: ProfileValues) {
    Panel(accent = Violet) {
        Text("Sparse infill (isian dalam)", color = Violet, style = MaterialTheme.typography.titleSmall)
        if (v.spiralVase) {
            Text("Mode vas: tanpa isian dan atap.", color = TextMid, fontSize = 12.sp)
            return@Panel
        }
        val pattern = vm.infillOverride ?: v.infillPattern ?: InfillPattern.GRID
        val pct = vm.infillPercent ?: v.infillPercent
        Text(
            "Semua ${InfillPattern.sparsePatterns.size} pola Creality Print/Orca, dihitung oleh slicer ini. Ketuk untuk memilih.",
            color = TextLow,
            fontSize = 11.sp,
        )
        PatternRow(InfillPattern.sparsePatterns, pattern, pct.coerceIn(5, 100), surface = false, accent = Violet, label = "Pilihan pola infill") {
            vm.infillOverride = if (it == v.infillPattern) null else it
            vm.focus = ParamFocus.INFILL
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (vm.infillOverride == null) "Ikut profil: ${v.infillPattern?.label ?: "—"}" else "Dipilih: ${pattern.label}", color = TextMid, fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (vm.infillOverride != null) TextButton(onClick = { vm.infillOverride = null; vm.focus = ParamFocus.INFILL }) { Text("Ikut profil") }
        }
        SliderRow(
            label = "Sparse infill density",
            value = pct.toDouble(),
            range = 0.0..100.0,
            step = 5.0,
            text = "$pct%",
            note = if (vm.infillPercent == null) "Ikut profil (${v.infillPercent}%)" else "Profil ${v.infillPercent}%",
        ) {
            vm.infillPercent = it.roundToInt()
            vm.focus = ParamFocus.DENSITY
        }
        if (vm.infillPercent != null) TextButton(onClick = { vm.infillPercent = null }) { Text("Kembalikan ke profil (${v.infillPercent}%)") }
        Spacer(Modifier.height(4.dp))
        SettingVisual(Visual.Infill(pattern, pct.coerceIn(5, 100)), "Animasi pola ${pattern.label} $pct%", height = 150.dp)
        Text(pattern.summary, color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(8.dp))
        Text("Dampak ke model 3D", color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        SliceImpactView(vm.impactInput(v), focusText(vm.focus.takeIf { it == ParamFocus.INFILL || it == ParamFocus.DENSITY } ?: ParamFocus.INFILL, vm, v), vm.impactSpeedPercent, Modifier.testTag("impact-infill"), height = 220.dp)
    }
}

// ---------------------------------------------------------------- Permukaan & ironing

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SurfaceSection(vm: SlicerViewModel, v: ProfileValues) {
    val s = vm.surface
    fun set(o: SurfaceOptions, f: ParamFocus) { vm.surface = o; vm.focus = f }
    Panel(accent = Amber) {
        Text("Permukaan atas & bawah (Top/Bottom surface)", color = Amber, style = MaterialTheme.typography.titleSmall)
        Text("Pilih hasil akhir, atau atur pola atas, alas, isian padat, dan ironing satu per satu.", color = TextLow, fontSize = 11.sp)
        Label("Hasil permukaan")
        val finish = SurfaceFinish.of(s)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SurfaceFinish.entries.forEach { f ->
                FilterChip(
                    selected = finish == f,
                    onClick = { set(f.options.copy(ironingFlow = s.ironingFlow, ironingSpacing = s.ironingSpacing), ParamFocus.SURFACE) },
                    label = { Text(f.label) },
                    colors = chipColors(Amber),
                )
            }
        }
        Note(finish?.note ?: "Kombinasi kustom.")
        Label("Top surface pattern")
        PatternRow(InfillPattern.surfacePatterns, s.top, 100, surface = true, accent = Amber, label = "Pola permukaan atas") { set(s.copy(top = it), ParamFocus.SURFACE) }
        Label("Bottom surface pattern")
        PatternRow(InfillPattern.surfacePatterns, s.bottom, 100, surface = true, accent = Amber, label = "Pola permukaan bawah") { set(s.copy(bottom = it), ParamFocus.SURFACE) }
        Label("Internal solid infill pattern")
        PatternRow(InfillPattern.surfacePatterns, s.internal, 100, surface = true, accent = Amber, label = "Pola isian padat dalam") { set(s.copy(internal = it), ParamFocus.SURFACE) }
        Spacer(Modifier.height(6.dp))
        SettingVisual(Visual.Infill(s.top, 100), "Animasi permukaan atas ${s.top.label}", height = 140.dp)
        Text(s.top.summary, color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))

        Label("Ironing (menyetrika permukaan atas)")
        val type = s.ironingType(v)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IroningType.entries.forEach { t ->
                FilterChip(selected = type == t, onClick = { set(s.copy(ironing = t), ParamFocus.IRONING) }, label = { Text(t.label) }, colors = chipColors(Amber))
            }
        }
        Note(type.note + if (s.ironing == null) " (ikut profil filamen)" else "")
        if (type != IroningType.OFF) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IroningPattern.entries.forEach { p ->
                    FilterChip(selected = s.ironingPattern == p, onClick = { set(s.copy(ironingPattern = p), ParamFocus.IRONING) }, label = { Text("Pattern: ${p.label}") }, colors = chipColors(Amber))
                }
            }
            val flow = s.ironingFlow ?: v.ironing?.flowPercent ?: 10
            SliderRow("Ironing flow", flow.toDouble(), SurfaceOptions.FLOW_RANGE.first.toDouble()..SurfaceOptions.FLOW_RANGE.last.toDouble(), 1.0, "$flow%", "Aliran kecil untuk mengisi celah antar garis atas. Terlalu besar → menumpuk.") {
                set(s.copy(ironingFlow = it.roundToInt()), ParamFocus.IRONING)
            }
            val spacing = s.ironingSpacing ?: v.ironing?.spacing ?: 0.1
            SliderRow("Ironing line spacing", spacing, SurfaceOptions.SPACING_RANGE, 0.01, "${f2(spacing)} mm", "Makin rapat makin halus, tetapi makin lama.") {
                set(s.copy(ironingSpacing = it), ParamFocus.IRONING)
            }
        }
        IroningDiagram(
            type, s.ironingPattern, s.ironingSpacing ?: v.ironing?.spacing ?: 0.1, s.ironingFlow ?: v.ironing?.flowPercent ?: 10,
            Modifier.fillMaxWidth().height(150.dp).padding(top = 6.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text("Dampak ke model 3D", color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        SliceImpactView(vm.impactInput(v), focusText(vm.focus.takeIf { it == ParamFocus.SURFACE || it == ParamFocus.IRONING } ?: ParamFocus.SURFACE, vm, v), vm.impactSpeedPercent, Modifier.testTag("impact-surface"), height = 220.dp)
    }
}

/**
 * Ironing: kiri tampak samping model bertingkat (permukaan yang disetrika menurut tipe ironing),
 * kanan tampak atas lintasan ironing (pola & jarak) yang dilewati nozzle.
 */
@Composable
private fun IroningDiagram(type: IroningType, pattern: IroningPattern, spacing: Double, flow: Int, modifier: Modifier) {
    val phase = rowPhase(4200)
    val lines by produceState<List<List<Offset>>?>(null, pattern, spacing) {
        value = withContext(Dispatchers.Default) { PatternSamples.unit(PatternSampler.ironing(pattern, (spacing * 4).coerceAtLeast(0.3))) }
    }
    val desc = "Animasi ironing ${type.label}, pola ${pattern.label}, jarak ${f2(spacing)} mm, flow $flow%"
    // Flow ironing: garis setrika makin tebal; di atas ±25% lelehan berlebih menumpuk di ujung lintasan.
    val thick = (0.5f + flow / 15f).coerceIn(0.6f, 2.6f)
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Navy950).semantics { contentDescription = desc }) {
        val t = phase.value - floor(phase.value)
        val d = density
        val pad = 10 * d
        // --- Tampak samping: alas, tingkat bawah (atap di tengah model), tingkat atas.
        val w = size.width * 0.52f
        val bedY = size.height - pad
        drawRect(Color(0xFF3B4A5E), Offset(pad, bedY), androidx.compose.ui.geometry.Size(w - pad, 4 * d))
        val bandH = (bedY - pad - 18 * d) / 12f
        val lowX1 = pad + (w - pad) * 0.55f
        // Tingkat rendah: 6 layer (x pad..w), tingkat tinggi: 12 layer (x pad..lowX1).
        for (i in 0 until 12) {
            val yb = bedY - i * bandH
            val right = if (i < 6) w else lowX1
            val shell = i < 2 || i in 4..5 || i >= 10
            val ironed = when (type) {
                IroningType.OFF -> false
                IroningType.TOP -> i == 5 || i == 11
                IroningType.TOPMOST -> i == 11
                IroningType.ALL_SOLID -> shell
            }
            drawRect(if (shell) Amber.copy(alpha = 0.85f) else Violet.copy(alpha = 0.55f), Offset(pad, yb - bandH + 0.6f * d), androidx.compose.ui.geometry.Size(right - pad, bandH - 1.2f * d))
            if (ironed) {
                val sweep = ((t * 1.25f) % 1f)
                val x1 = pad + (right - pad) * sweep
                drawRect(Color.White.copy(alpha = 0.75f), Offset(pad, yb - bandH - (thick - 1f) * d), androidx.compose.ui.geometry.Size(x1 - pad, 1.4f * thick * d))
                if (flow > 25) drawCircle(Coral, (flow - 20) / 10f * d, Offset(x1, yb - bandH - thick * d))
                drawCircle(SharxGreen, 3 * d, Offset(x1, yb - bandH - 2 * d))
            }
        }
        // --- Tampak atas: lintasan ironing digambar mengikuti waktu.
        val ls = lines
        val box = min(size.height - 2 * pad, size.width - w - 3 * pad)
        val bx = size.width - pad - box
        val by = (size.height - box) / 2
        drawRect(Amber.copy(alpha = 0.35f), Offset(bx, by), androidx.compose.ui.geometry.Size(box, box))
        if (ls != null && type != IroningType.OFF) {
            clipRect(bx, by, bx + box, by + box) {
                val zoom = 2.2f
                val s = box * zoom
                val o = Offset(bx + (box - s) / 2, by + (box - s) / 2)
                val map: (Offset) -> Offset = { u -> Offset(o.x + u.x * s, o.y + u.y * s) }
                val head = traceLines(ls, map, t, Color.White.copy(alpha = 0.8f), max(1f, thick * d))
                head?.let { drawCircle(SharxGreen, 3 * d, it) }
            }
        }
    }
}

// ---------------------------------------------------------------- Brim

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrimSection(vm: SlicerViewModel, v: ProfileValues?) {
    Label("Brim")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BrimMode.entries.forEach { b ->
            FilterChip(selected = vm.brim == b, onClick = { vm.brim = b; vm.focus = ParamFocus.BRIM }, label = { Text(b.label) }, colors = chipColors(Mint))
        }
    }
    val mm = when (vm.brim) {
        BrimMode.OFF -> 0
        BrimMode.ON -> 5
        BrimMode.AUTO -> v?.brimMm ?: 0
    }
    SettingVisual(Visual.Brim(mm), "Animasi brim $mm mm", height = 120.dp)
}

// ---------------------------------------------------------------- Parameter kustom

/** Layer, dinding, atap/alas, dan kecepatan: tiap baris punya animasi; kotak 3D menunjukkan dampaknya. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TuneSection(vm: SlicerViewModel, base: ProfileValues, tuned: ProfileValues) {
    val tune = vm.tune
    fun set(t: TuneOptions, f: ParamFocus) { vm.tune = t; vm.focus = f }
    Panel(accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Parameter kustom & dampaknya", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            val geometry = TuneOptions(speedPercent = tune.speedPercent, speed = tune.speed)
            if (tune != geometry) TextButton(onClick = { set(geometry, ParamFocus.LAYER) }) { Text("Reset") }
        }
        Text("Ubah nilai di atas profil filamen; kotak contoh di bawah di-slice ulang dengan nilai yang sama seperti slicer.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        SliceImpactView(vm.impactInput(tuned), focusText(vm.focus ?: ParamFocus.LAYER, vm, tuned), vm.impactSpeedPercent, Modifier.testTag("impact-tune"), height = 240.dp)
        if (tuned.spiralVase) {
            Note("Mode vas memakai satu dinding spiral; layer, dinding, dan atap tidak bisa diubah di sini.")
            return@Panel
        }

        val range = TuneOptions.layerRange(base.nozzle)
        SliderRow(
            "Layer height", tuned.layerHeight, range, 0.02, "${f2(tuned.layerHeight)} mm",
            "Profil ${f2(base.layerHeight)} mm. Lebih tipis = garis layer halus tetapi lebih lama.",
        ) { set(tune.copy(layerHeight = it), ParamFocus.LAYER) }
        SettingVisual(Visual.Layers(tuned.layerHeight, tuned.firstLayerHeight), "Animasi layer height ${f2(tuned.layerHeight)} mm", height = 120.dp)

        StepperRow("Wall loops", tuned.walls, TuneOptions.WALL_RANGE, "Profil ${base.walls}. Dinding lebih banyak = lebih kuat & kedap.") {
            set(tune.copy(walls = it), ParamFocus.WALLS)
        }
        Label("Urutan dinding (Wall sequence)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WallOrder.entries.forEach { o ->
                FilterChip(
                    selected = tuned.wallOrder == o, onClick = { set(tune.copy(wallOrder = o), ParamFocus.WALLS) },
                    label = { Text(o.label) }, colors = chipColors(Mint),
                )
            }
        }
        Note(
            when (tuned.wallOrder) {
                WallOrder.OUTER_INNER -> "Garis luar dicetak dulu sebagai patokan bentuk, baru dinding dalam dan isian. Tepi huruf & detail kecil paling tajam dan ukurannya pas."
                WallOrder.INNER_OUTER -> "Dinding dalam dulu, garis luar terakhir. Permukaan samping paling mulus; tepi detail kecil bisa sedikit melebar."
                WallOrder.INNER_OUTER_INNER -> "Dinding dalam ketiga dulu, lalu garis luar, lalu dinding dalam lain. Kompromi tepi tajam & permukaan mulus (perlu ≥ 3 dinding)."
            } + if (tune.wallOrder == null) " (ikut profil)" else "",
        )
        SettingVisual(Visual.Walls(tuned.walls, tuned.wallOrder), "Animasi ${tuned.walls} dinding", height = 120.dp)

        StepperRow("Top shell layers", tuned.topShellCount(), TuneOptions.SHELL_RANGE, "Profil ${base.topShellCount()}. Atap tebal menutup isian tanpa celah.") {
            set(tune.copy(topLayers = it), ParamFocus.SHELLS)
        }
        StepperRow("Bottom shell layers", tuned.bottomShellCount(), TuneOptions.SHELL_RANGE, "Profil ${base.bottomShellCount()}. Alas tebal = dasar rata & kuat.") {
            set(tune.copy(bottomLayers = it), ParamFocus.SHELLS)
        }
        SettingVisual(Visual.Shells(tuned.topShellCount(), tuned.bottomShellCount()), "Animasi atap ${tuned.topShellCount()} dan alas ${tuned.bottomShellCount()} layer", height = 120.dp)
    }
}

// ---------------------------------------------------------------- Kecepatan

/**
 * Kecepatan tiap jenis garis dalam mm/s (sampai 600 mm/s, batas gerak K2 Pro), aliran maksimum, akselerasi, dan
 * waktu layer minimum. Tiap baris menampilkan kecepatan nyata yang dicetak setelah batas aliran.
 */
@Composable
fun SpeedSection(vm: SlicerViewModel, base: ProfileValues, tuned: ProfileValues) {
    val tune = vm.tune
    val sp = tune.speed
    fun set(s: SpeedTune) { vm.tune = vm.tune.copy(speed = s); vm.focus = ParamFocus.SPEED }
    val mvs = tuned.maxVolumetricSpeed
    Panel(accent = SharxGreen, modifier = Modifier.testTag("speed-section")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kecepatan (mm/s)", color = SharxGreen, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (!sp.isDefault || tune.speedPercent != 100) {
                TextButton(onClick = { vm.tune = vm.tune.copy(speed = SpeedTune(), speedPercent = 100); vm.focus = ParamFocus.SPEED }) { Text("Reset") }
            }
        }
        Text(
            "Atur sendiri kecepatan tiap garis sampai ${K2Pro.MAX_SPEED} mm/s. Kecepatan nyata tetap dibatasi aliran maksimum: " +
                "hotend hanya bisa melelehkan filamen sebanyak itu per detik, jadi garis yang lebih cepat akan kurang isi.",
            color = TextLow, fontSize = 11.sp, lineHeight = 15.sp,
        )
        if (tune.speedPercent != 100) Note("Pengali kecepatan lama ${tune.speedPercent}% dari riwayat masih berlaku untuk garis yang tidak diatur di sini.")
        if (tuned.limitedFeatures.isNotEmpty()) {
            Note("Dibatasi aliran ${f1(mvs)} mm³/s: ${tuned.limitedFeatures.joinToString()}. Naikkan Aliran maksimum (filamen high-speed/suhu lebih panas) atau tipiskan layer.")
        }

        val rated = vm.calibration.maxVolumetricSpeed ?: base.maxVolumetricSpeed
        if (mvs > rated + 1e-6) {
            Note(
                "Aliran ${f1(mvs)} mm³/s di atas nilai uji filamen ini (${f1(rated)} mm³/s). Di atas itu nozzle tidak sempat " +
                    "melelehkan filamen saat mempercepat keluar dari pojok dan di awal garis, jadi bagian itu kurang isi. " +
                    "Ukur aliran nyata dengan Kalibrasi → Max volumetric speed (bisa setelah menaikkan suhu nozzle), atau turunkan aliran.",
            )
        }
        SliderRow(
            "Aliran maksimum (MVS)", mvs, SpeedTune.FLOW_RANGE, 0.5, "${f1(mvs)} mm³/s",
            "Profil filamen ${f1(base.maxVolumetricSpeed)} mm³/s, batas hotend K2 ${f1(K2Pro.HOTEND_MAX_FLOW)} mm³/s. Di atas nilai filamen " +
                "perlu filamen high-speed dan suhu lebih panas; kalau garis tipis/berlubang, turunkan lagi.",
        ) { set(sp.copy(maxFlow = it)) }
        SettingVisual(Visual.VolumetricSpeed(mvs), "Animasi aliran maksimum ${f1(mvs)} mm³/s", height = 120.dp)

        val s = tuned.speeds
        val b = base.speeds
        val w = tuned.widths
        val h = tuned.layerHeight
        val h0 = tuned.firstLayerHeight
        @Composable
        fun row(label: String, own: Int?, actual: Int, profile: Int, line: SpeedLine, width: Double, layer: Double, extra: String? = null, onChange: (Int) -> Unit) {
            SpeedRow(label, own, actual, profile, extra, onChange)
            val flow = if (line == SpeedLine.TRAVEL) null else actual * width * layer
            SettingVisual(
                Visual.Speed(actual, line, own, flow),
                "Animasi kecepatan ${line.label} $actual mm/s",
                Modifier.testTag("speed-anim-${line.name.lowercase()}"),
                height = 110.dp,
            )
        }
        row("Dinding luar (Outer wall)", sp.outerWall, s.outerWall, b.outerWall, SpeedLine.OUTER_WALL, w.outerWall, h) { set(sp.copy(outerWall = it)) }
        row("Dinding dalam (Inner wall)", sp.innerWall, s.innerWall, b.innerWall, SpeedLine.INNER_WALL, w.innerWall, h) { set(sp.copy(innerWall = it)) }
        row("Infill (Sparse infill)", sp.sparseInfill, s.sparseInfill, b.sparseInfill, SpeedLine.SPARSE_INFILL, w.sparseInfill, h) { set(sp.copy(sparseInfill = it)) }
        row("Infill padat & alas (Solid infill)", sp.solidInfill, s.solidInfill, b.solidInfill, SpeedLine.SOLID_INFILL, w.solidInfill, h) { set(sp.copy(solidInfill = it)) }
        row("Permukaan atas (Top surface)", sp.topSurface, s.topSurface, b.topSurface, SpeedLine.TOP_SURFACE, w.topSurface, h) { set(sp.copy(topSurface = it)) }
        row("Support", sp.support, s.support, b.support, SpeedLine.SUPPORT, w.support, h) { set(sp.copy(support = it)) }
        row("Atap & alas support (Support interface)", sp.supportInterface, s.supportInterface, b.supportInterface, SpeedLine.SUPPORT_INTERFACE, w.support, h) {
            set(sp.copy(supportInterface = it))
        }
        row("Layer pertama (Initial layer)", sp.firstLayer, s.firstLayer, b.firstLayer, SpeedLine.FIRST_LAYER, w.firstLayer, h0, "Layer pertama lebih cepat bisa kurang menempel di plat.") {
            set(sp.copy(firstLayer = it))
        }
        row("Infill layer pertama (Initial layer infill)", sp.firstLayerInfill, s.firstLayerInfill, b.firstLayerInfill, SpeedLine.FIRST_LAYER_INFILL, w.firstLayer, h0) {
            set(sp.copy(firstLayerInfill = it))
        }
        row("Travel", sp.travel, s.travel, b.travel, SpeedLine.TRAVEL, 0.0, 0.0) { set(sp.copy(travel = it)) }

        val a = tuned.accels
        Text("Rapi di kecepatan tinggi", color = SharxGreen, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        Text(
            "Pengaturan di bawah ini tidak mengubah kecepatan garis lurus. Yang diatur hanya cara printer mengerem, berbelok, dan mempercepat, " +
                "supaya pojok dan ujung garis tetap terisi dan presisi.",
            color = TextLow, fontSize = 11.sp, lineHeight = 15.sp,
        )
        SliderRow(
            "Perlambatan halus (Accel to decel)", tuned.decelPercent.toDouble(),
            SpeedTune.DECEL_RANGE.first.toDouble()..SpeedTune.DECEL_RANGE.last.toDouble(), 5.0, "${tuned.decelPercent}%",
            "Profil ${base.decelPercent}% (seperti OrcaSlicer). Printer mengerem ke pojok dengan ${tuned.decelPercent}% akselerasi, " +
                "jadi tekanan lelehan tidak anjlok mendadak. 100% = bawaan firmware K2 (pengereman paling keras, pojok bisa kurang isi).",
        ) { set(sp.copy(decelPercent = it.roundToInt())) }
        SettingVisual(Visual.Acceleration(a.outerWall, tuned.decelPercent, "dinding luar"), "Animasi perlambatan ${tuned.decelPercent}%", height = 120.dp)
        SliderRow(
            "Sambungan isian ke dinding (Infill/Wall overlap)", tuned.infillWallOverlap.toDouble(),
            SpeedTune.OVERLAP_RANGE.first.toDouble()..SpeedTune.OVERLAP_RANGE.last.toDouble(), 5.0, "${tuned.infillWallOverlap}%",
            "Profil ${base.infillWallOverlap}% (Creality Print 25%). Ujung garis isian selalu diteruskan masuk ke dinding, dan " +
                "garis disambung di tepi dinding, jadi isian menyatu dengan dinding walau cepat. Naikkan bila masih ada celah " +
                "antara isian dan dinding; terlalu tinggi membuat tepi permukaan atas sedikit menebal.",
        ) { set(sp.copy(infillWallOverlap = it.roundToInt())) }
        SettingVisual(Visual.WallOverlap(tuned.infillWallOverlap), "Animasi sambungan isian ke dinding ${tuned.infillWallOverlap}%", height = 120.dp)
        SliderRow(
            "Belok pojok dinding luar (Square corner velocity)", tuned.jerks.outerWall.toDouble(),
            K2Pro.CORNER_RANGE.first.toDouble()..K2Pro.CORNER_RANGE.last.toDouble(), 1.0, "${tuned.jerks.outerWall} mm/s",
            "Profil ${base.jerks.outerWall} mm/s, bawaan firmware K2 ${K2Pro.FIRMWARE_CORNER_VELOCITY} mm/s. Kecepatan saat berbelok 90° " +
                "di dinding luar & permukaan atas. Lebih kecil = pojok lebih tajam dan terisi.",
        ) { set(sp.copy(cornerSpeed = it.roundToInt())) }
        SettingVisual(Visual.Jerk(tuned.jerks.outerWall, corner = true), "Animasi belok pojok ${tuned.jerks.outerWall} mm/s", height = 150.dp)
        SliderRow(
            "Akselerasi dinding luar & atas", a.outerWall.toDouble(),
            SpeedTune.OUTER_ACCEL_RANGE.first.toDouble()..SpeedTune.OUTER_ACCEL_RANGE.last.toDouble(), 500.0, "${a.outerWall} mm/s²",
            "Profil ${base.accels.outerWall} mm/s². Terpisah dari akselerasi lain: lebih rendah = dinding luar lebih presisi " +
                "(pojok tidak bergelombang); kecepatan garis lurus tetap.",
        ) { set(sp.copy(outerAccel = it.roundToInt())) }
        SettingVisual(Visual.Acceleration(a.outerWall, tuned.decelPercent, "dinding luar"), "Animasi akselerasi dinding luar ${a.outerWall} mm/s²", height = 120.dp)
        SliderRow(
            "Akselerasi (dinding dalam, infill, travel)", a.normal.toDouble(), SpeedTune.ACCEL_RANGE.first.toDouble()..SpeedTune.ACCEL_RANGE.last.toDouble(), 500.0,
            "${a.normal} mm/s²",
            "Profil ${base.accels.normal}. Dinding dalam ${a.innerWall} · infill ${a.sparseInfill} · travel ${a.travel} mm/s². " +
                "Garis pendek hanya mencapai kecepatan penuh bila akselerasinya tinggi.",
        ) { set(sp.copy(accel = it.roundToInt())) }
        SettingVisual(Visual.Acceleration(a.normal, tuned.decelPercent, "normal"), "Animasi akselerasi ${a.normal} mm/s²", height = 120.dp)
        SliderRow(
            "Akselerasi layer pertama", a.firstLayer.toDouble(), SpeedTune.FIRST_ACCEL_RANGE.first.toDouble()..SpeedTune.FIRST_ACCEL_RANGE.last.toDouble(), 100.0,
            "${a.firstLayer} mm/s²",
            "Profil ${base.accels.firstLayer} mm/s². Rendah = layer pertama lebih menempel tetapi lebih lama.",
        ) { set(sp.copy(firstLayerAccel = it.roundToInt())) }
        SettingVisual(Visual.Acceleration(a.firstLayer, tuned.decelPercent, "layer pertama"), "Animasi akselerasi layer pertama ${a.firstLayer} mm/s²", height = 120.dp)
        SliderRow(
            "Waktu layer minimum", tuned.minLayerTime.toDouble(), SpeedTune.LAYER_TIME_RANGE.first.toDouble()..SpeedTune.LAYER_TIME_RANGE.last.toDouble(), 1.0,
            if (tuned.minLayerTime == 0) "Mati" else "${tuned.minLayerTime} s",
            "Profil ${base.minLayerTime} s. Layer kecil yang selesai lebih cepat dari ini diperlambat agar sempat dingin. " +
                "0 = tidak pernah diperlambat; model kecil bisa meleleh atau melengkung.",
        ) { set(sp.copy(minLayerTime = it.roundToInt())) }
        SettingVisual(Visual.LayerTime(tuned.minLayerTime, tuned.slowDownLayerTime), "Animasi waktu layer minimum ${tuned.minLayerTime} s", height = 130.dp)
    }
}

/** Satu baris kecepatan: nilai pilihan (atau profil) dan kecepatan nyata setelah batas aliran. */
@Composable
private fun SpeedRow(label: String, own: Int?, actual: Int, profile: Int, extra: String? = null, onChange: (Int) -> Unit) {
    val shown = own ?: actual
    val note = buildString {
        append(if (own == null) "Profil $profile mm/s" else "Profil $profile mm/s · pilihan $own mm/s")
        if (own != null && actual < own) append(" → nyata $actual mm/s (batas aliran)")
        extra?.let { append(". ").append(it) }
    }
    SliderRow(
        label, shown.toDouble(), SpeedTune.SPEED_RANGE.first.toDouble()..SpeedTune.SPEED_RANGE.last.toDouble(), 5.0,
        if (own != null && actual < own) "$actual / $own mm/s" else "$shown mm/s", note,
    ) { onChange(it.roundToInt()) }
}
