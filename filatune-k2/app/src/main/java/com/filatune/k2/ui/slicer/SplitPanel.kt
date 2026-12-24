package com.filatune.k2.ui.slicer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.printer.FilamentColors
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SplitJoint
import com.filatune.k2.backend.slicer.SplitOptions
import com.filatune.k2.backend.slicer.SplitPart
import com.filatune.k2.backend.slicer.SplitResult
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.viewer.MeshPlacement
import com.filatune.k2.ui.viewer.Viewer3D
import com.filatune.k2.ui.viewer.ViewerFrame
import java.util.Locale


private fun mm(v: Double, digits: Int = 2) = String.format(Locale.ROOT, "%.${digits}f", v).replace('.', ',')

/**
 * Pisah per warna (ON/OFF). ON: setiap filamen jadi bagian sendiri yang dicetak satu warna (tanpa ganti filamen &
 * tanpa purge), dengan pasak/kunci puzzle presisi untuk dirakit lalu dilem. OFF: cetak multi-warna langsung.
 */
@Composable
fun SplitSection(vm: SlicerViewModel) {
    val studio = vm.splitStudio
    val o = studio.options
    val origin = vm.splitOrigin
    // Muncul untuk model multi-warna yang dipetakan ke ≥ 2 filamen, atau selama bagiannya sedang dimuat.
    if (origin == null && vm.toolPlan() == null) return
    Spacer(Modifier.height(8.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Navy900).padding(10.dp).testTag("color-split"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pisah per warna (puzzle)", color = TextHigh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    if (o.enabled) "ON · setiap warna dicetak sendiri dengan satu filamen: tanpa ganti filamen dan tanpa sisa purge. Bagian dirakit lagi dengan lem."
                    else "OFF · model dicetak multi-warna langsung (printer ganti filamen di tiap layer, ada sisa purge).",
                    color = TextMid,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = o.enabled,
                onCheckedChange = vm::setSplit,
                modifier = Modifier.semantics { contentDescription = "Pisah per warna" },
                colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
            )
        }
        if (!o.enabled) return@Column
        if (studio.busy) {
            Spacer(Modifier.height(6.dp))
            Text("Memisah warna & membuat sambungan… ${(studio.progress * 100).toInt()}%", color = TextHigh, fontSize = 12.sp)
            LinearProgressIndicator(progress = { studio.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = SharxGreen, trackColor = Navy700)
        }
        studio.error?.let { Text(it, color = Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        val r = studio.result
        if (r != null) {
            SplitPreviewView(studio)
            PartsList(vm, r, studio.colors)
            PairNotes(r, studio.colors)
        }
        SplitOptionsEditor(o, onChange = vm::updateSplit, onLayout = vm::setSplitAutoLayout)
        if (r != null) ExportRow(vm)
    }
}

@Composable
private fun SplitPreviewView(studio: SplitStudio) {
    val p = studio.preview ?: return
    val view = studio.view
    LaunchedEffect(p.result) {
        val b = p.bounds
        view.frame(p.result, b[0], b[1], b[2], b[3], b[4], b[5])
    }
    LaunchedEffect(p.bounds[5]) {
        val b = p.bounds
        view.frame(p.result, b[0], b[1], b[2], b[3], b[4], b[5])
    }
    // Geometri viewer berpusat di titik asal (alas di z = 0): letakkan di pusat bagian-bagian di plat.
    val place = remember(p) {
        MeshPlacement.of(null, null, Orientation.NONE, 1.0, ((p.bounds[0] + p.bounds[3]) / 2).toDouble(), ((p.bounds[1] + p.bounds[4]) / 2).toDouble())
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to "Terurai", true to "Tata letak cetak").forEach { (layout, label) ->
            FilterChip(
                selected = studio.layoutView == layout,
                onClick = { studio.layoutView = layout },
                label = { Text(label, fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh),
            )
        }
    }
    Viewer3D(
        view,
        { ViewerFrame(camera = view.camera, mesh = p.geometry, placement = place, meshColors = true, showOverhang = false, interacting = view.interacting) },
        Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(10.dp)).testTag("split-preview"),
        description = "Pratinjau 3D bagian per warna terurai, lengkap dengan pasak dan lubang, bisa diputar 360 derajat",
    )
    if (studio.layoutView) {
        Text("Tiap bagian di posisi cetaknya, rebah di plat. Bagian tetap dicetak satu per satu (satu filamen per cetakan).", color = TextLow, fontSize = 11.sp)
        return
    }
    SliderRow(
        label = "Urai bagian",
        value = studio.explode.toDouble(),
        range = 0.0..1.0,
        step = 0.05,
        text = if (studio.explode < 0.03f) "Terpasang" else "${(studio.explode * 100).toInt()}%",
    ) { studio.explode = it.toFloat() }
}

@Composable
private fun PartsList(vm: SlicerViewModel, r: SplitResult, colors: List<Int>) {
    val plan = vm.splitOrigin?.plan
    Text(
        "${r.parts.size} bagian · ketuk bagian untuk memuatnya di slicer, lalu Slice & cetak satu per satu.",
        color = TextMid,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
    r.parts.forEachIndexed { i, p ->
        val active = vm.splitActive == i
        val argb = colors.getOrElse(p.tool) { 0xFFD9DDE1.toInt() }
        val name = FilamentColors.name("#%06X".format(argb and 0xFFFFFF))
        val slot = plan?.tools?.getOrNull(p.tool)?.slot
        Row(
            Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(8.dp))
                .background(if (active) SharxGreen.copy(alpha = 0.14f) else Color.Transparent)
                .border(1.dp, if (active) SharxGreen else Navy700, RoundedCornerShape(8.dp))
                .clickable { vm.loadSplitPart(i) }
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("split-part-$i"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(argb)).border(1.dp, TextLow, CircleShape))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Bagian ${i + 1} · $name", color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                val joints = buildList {
                    if (p.pegs > 0) add("${p.pegs} pasak")
                    if (p.sockets > 0) add("${p.sockets} lubang")
                }.ifEmpty { listOf("rata") }.joinToString(" · ")
                val size = "${mm((p.bounds[3] - p.bounds[0]).toDouble(), 0)}×${mm((p.bounds[4] - p.bounds[1]).toDouble(), 0)}×${mm((p.bounds[5] - p.bounds[2]).toDouble(), 0)} mm"
                Text(
                    listOfNotNull(slot?.let { "Slot $it" }, "${mm(p.volume / 1000, 1)} cm³", size, joints).joinToString(" · "),
                    color = TextLow,
                    fontSize = 11.sp,
                )
                Text(
                    entryText(p, r.baseTool),
                    color = if (p.entry?.moved?.let { it > 0.5 } == true) Amber else TextMid,
                    fontSize = 11.sp,
                )
                val pose = vm.splitPose(i)
                val now = if (pose == p.best) p.overhang else if (pose.isNone) p.overhangUpright else null
                Text(
                    when {
                        now == null -> "Posisi diatur manual"
                        !pose.isNone && p.overhang < 5 -> "Rebah otomatis · tanpa support (posisi asli ±${mm(p.overhangUpright / 100, 1)} cm²)"
                        !pose.isNone -> "Rebah otomatis · area support ${mm(p.overhangUpright / 100, 1)} → ${mm(p.overhang / 100, 1)} cm²"
                        p.overhangUpright < 50 -> "Posisi asli · hampir tanpa support"
                        p.overhang < p.overhangUpright - 50 -> "Posisi asli · area support ±${mm(p.overhangUpright / 100, 1)} cm² (otomatis: ${mm(p.overhang / 100, 1)} cm²)"
                        else -> "Posisi asli · area support ±${mm(p.overhangUpright / 100, 1)} cm²"
                    },
                    color = if (now != null && now < 50) SharxGreen else TextMid,
                    fontSize = 11.sp,
                )
            }
            Text(
                if (active) "Di slicer" else "Muat",
                color = if (active) SharxGreen else TextMid,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Cara merakit bagian: alas, atau arah memasukkannya ke rakitan. */
private fun entryText(p: SplitPart, baseTool: Int): String {
    val e = p.entry ?: return if (p.tool == baseTool) "Alas rakitan · dirakit pertama" else "Rakit bebas"
    val others = if (e.otherDirs.isNotEmpty()) " (keping lain: ${e.otherDirs.joinToString { it.label }})" else ""
    val from = if (e.base) "Alas rakitan · keping lainnya masuk dari ${e.dir.label}$others" else "Masuk dari ${e.dir.label}$others"
    val fix = when {
        e.moved < 0.5 -> "lurus tanpa terhalang"
        e.visible < 1.0 -> "jalan masuk dibuat ${mm(e.moved / 1000, 2)} cm³ di bagian dalam (tampak luar tetap)"
        else -> "jalan masuk dibuat; warna luar berubah ±${mm(e.visible, 0)} mm²"
    }
    return "$from · $fix"
}

@Composable
private fun PairNotes(r: SplitResult, colors: List<Int>) {
    fun name(tool: Int) = FilamentColors.name("#%06X".format(colors.getOrElse(tool) { 0xD9DDE1 } and 0xFFFFFF))
    val lines = r.pairs.map { p ->
        val what = when {
            p.pegs > 0 -> "${p.pegs} pasak tegak (rakit tegak)"
            p.keys > 0 -> "${p.keys} kunci samping wajik (rakit dari samping)"
            else -> "dilem pada bidang sambungan (terlalu tipis/sempit atau miring untuk pasak)"
        }
        "${name(p.a)} – ${name(p.b)}: $what"
    }
    lines.forEach { Text("• $it", color = TextMid, fontSize = 11.sp) }
    if (r.fallbackLayers > 0) {
        Text("${r.fallbackLayers} layer memakai satu warna karena batas warnanya terlalu rumit.", color = Amber, fontSize = 11.sp)
    }
}

@Composable
private fun SplitOptionsEditor(o: SplitOptions, onChange: (SplitOptions) -> Unit, onLayout: (Boolean) -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text("Sambungan", color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SplitJoint.entries.forEach { j ->
            FilterChip(
                selected = o.joint == j,
                onClick = { onChange(o.copy(joint = j)) },
                label = { Text(j.label, fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh),
            )
        }
    }
    Text(o.joint.detail, color = TextLow, fontSize = 11.sp)
    if (o.joint == SplitJoint.PUZZLE) {
        JointDiagram(o)
        SliderRow("Diameter pasak", o.pegDiameter, SplitOptions.MIN_PEG..SplitOptions.MAX_PEG, 0.5, "${mm(o.pegDiameter, 1)} mm") {
            onChange(o.copy(pegDiameter = it))
        }
        SliderRow("Panjang pasak", o.pegDepth, SplitOptions.MIN_DEPTH..SplitOptions.MAX_DEPTH, 0.5, "${mm(o.pegDepth, 1)} mm") {
            onChange(o.copy(pegDepth = it))
        }
        SliderRow(
            "Celah per sisi (toleransi)", o.clearance, 0.0..SplitOptions.MAX_CLEARANCE, 0.05, "${mm(o.clearance)} mm",
            note = null,
        ) { onChange(o.copy(clearance = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Ketat" to 0.10, "Standar" to 0.15, "Longgar" to 0.25).forEach { (label, v) ->
                FilterChip(
                    selected = kotlin.math.abs(o.clearance - v) < 0.001,
                    onClick = { onChange(o.copy(clearance = v)) },
                    label = { Text("$label ${mm(v)}", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextMid),
                )
            }
        }
        Text("PLA biasanya pas di 0,10–0,15 mm; PETG/TPU lebih aman 0,20–0,25 mm.", color = TextLow, fontSize = 11.sp)
    }
    Spacer(Modifier.height(6.dp))
    Text("Tata letak cetak", color = TextHigh, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(true to "Otomatis (minim support)", false to "Manual").forEach { (auto, label) ->
            FilterChip(
                selected = o.autoLayout == auto,
                onClick = { onLayout(auto) },
                label = { Text(label, fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SharxGreen.copy(alpha = 0.22f), selectedLabelColor = SharxGreen, labelColor = TextHigh),
            )
        }
    }
    Text(
        if (o.autoLayout) "Tiap bagian diletakkan rebah lurus di plat (putaran kelipatan 90°, tidak miring) dengan bidang datar terlebar di bawah dan support paling sedikit; bagian yang tadinya berdiri di atas bagian lain ikut menempel di plat. Masih bisa diputar manual; posisinya diingat per bagian."
        else "Bagian dimuat di posisi aslinya. Putar atau rebahkan bagian yang dimuat dengan kontrol Rotasi di atas; posisinya diingat per bagian.",
        color = TextLow,
        fontSize = 11.sp,
    )
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Haluskan permukaan", color = TextHigh, fontSize = 13.sp)
            Text("Permukaan luar mengikuti model asli, tanpa anak tangga per layer.", color = TextLow, fontSize = 11.sp)
        }
        Switch(
            checked = o.smooth,
            onCheckedChange = { onChange(o.copy(smooth = it)) },
            modifier = Modifier.semantics { contentDescription = "Haluskan permukaan" },
            colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
        )
    }
    SliderRow("Tebal bagian warna", o.shell, SplitOptions.MIN_SHELL..SplitOptions.MAX_SHELL, 0.5, "${mm(o.shell, 1)} mm") {
        onChange(o.copy(shell = it))
    }
    Text("Warna yang dilukis di permukaan dibuat setebal ini agar bagiannya cukup kuat untuk dicetak dan dilem.", color = TextLow, fontSize = 11.sp)
    SurfaceDiagram(o.smooth, o.shell)
}

/**
 * Penampang permukaan bagian warna: lengkung halus (Haluskan permukaan) atau anak tangga per layer, dan lapisan warna
 * setebal "Tebal bagian warna" di atas bagian dasar. Cahaya menyapu permukaan agar beda halus/bergerigi terlihat.
 */
@Composable
private fun SurfaceDiagram(smooth: Boolean, shell: Double) {
    val phase = com.filatune.k2.ui.components.loopPhase(0f, 1f, 3600, "split-surface")
    val desc = "Animasi permukaan ${if (smooth) "halus" else "bertingkat per layer"}, tebal bagian warna ${mm(shell, 1)} mm"
    Canvas(
        Modifier.fillMaxWidth().height(110.dp).padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF0B1424))
            .semantics { contentDescription = desc },
    ) {
        val t = phase.value
        val d = density
        val pad = 10 * d
        val w = size.width - 2 * pad
        val base = size.height - pad
        val scale = (size.height - 2 * pad) / 14f
        fun surf(x: Float): Float = base - scale * (3f + 6f * kotlin.math.sin((x / w) * kotlin.math.PI.toFloat()))
        val step = 0.2f * scale * 3f
        fun shape(x: Float): Float = if (smooth) surf(x) else kotlin.math.floor((surf(x) - base) / step) * step + base
        val shellPx = shell.toFloat() * scale
        val lower = Color(0xFF5B8DEF)
        val upper = Color(0xFFE0A33A)
        val n = 120
        val body = androidx.compose.ui.graphics.Path()
        val skin = androidx.compose.ui.graphics.Path()
        body.moveTo(pad, base)
        for (i in 0..n) {
            val x = w * i / n
            body.lineTo(pad + x, shape(x))
        }
        body.lineTo(pad + w, base); body.close()
        for (i in 0..n) {
            val x = w * i / n
            val y = shape(x) - shellPx
            if (i == 0) skin.moveTo(pad + x, y) else skin.lineTo(pad + x, y)
        }
        for (i in n downTo 0) {
            val x = w * i / n
            skin.lineTo(pad + x, shape(x))
        }
        skin.close()
        drawPath(body, lower.copy(alpha = 0.55f))
        drawPath(skin, upper)
        // Cahaya menyapu: tepi bergerigi memantulkan kilau putus-putus, tepi halus kilaunya menerus.
        val sx = pad + w * t
        val y = shape(sx - pad) - shellPx
        drawCircle(Color.White.copy(alpha = 0.8f), 3.5f * d, Offset(sx, y))
        drawLine(Color.White.copy(alpha = 0.25f), Offset(sx, pad), Offset(sx, y), 1f * d)
        drawLine(Color.White.copy(alpha = 0.7f), Offset(pad + 4 * d, base - 3 * scale), Offset(pad + 4 * d, base - 3 * scale - shellPx), 2f * d)
    }
}

/** Penampang pasak di lubang: diameter, panjang, celah, dan chamfer ujung berubah mengikuti slider. */
@Composable
private fun JointDiagram(o: SplitOptions) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 120.dp, height = 96.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B1424))) {
            val scale = size.height / 16f
            val cx = size.width / 2
            val base = size.height * 0.78f
            val r = (o.pegDiameter / 2).toFloat() * scale
            val gap = (o.clearance.toFloat() * scale * 4).coerceAtLeast(1.5f)
            val depth = o.pegDepth.toFloat() * scale
            val upper = Color(0xFF5B8DEF)
            val lower = Color(0xFFE0A33A)
            // Bagian atas (berlubang).
            drawRect(upper.copy(alpha = 0.55f), Offset(0f, 0f), Size(size.width, base))
            drawRect(Color(0xFF0B1424), Offset(cx - r - gap, base - depth - gap * 1.5f), Size(2 * (r + gap), depth + gap * 1.5f))
            // Bagian bawah + pasak.
            drawRect(lower.copy(alpha = 0.75f), Offset(0f, base), Size(size.width, size.height - base))
            drawRect(lower, Offset(cx - r, base - depth + 3f), Size(2 * r, depth - 3f))
            drawRect(lower, Offset(cx - r + 3f, base - depth), Size(2 * r - 6f, 3f))
            drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, base), Offset(size.width, base), 1f)
            drawRect(Color.White.copy(alpha = 0.25f), Offset(cx - r - gap, base - depth - gap * 1.5f), Size(2 * (r + gap), depth + gap * 1.5f), style = Stroke(1f))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Pasak Ø${mm(o.pegDiameter, 1)} × ${mm(o.pegDepth, 1)} mm", color = TextHigh, fontSize = 12.sp)
            Text("Lubang Ø${mm(o.pegDiameter + 2 * o.clearance)} mm (celah ${mm(o.clearance)} mm per sisi)", color = TextMid, fontSize = 11.sp)
            Text("Ujung pasak di-chamfer agar mudah masuk; lubang 1 layer lebih dalam agar bidang lem rapat.", color = TextLow, fontSize = 11.sp)
            Text("Bidang tegak memakai kunci wajik 45° (tanpa support).", color = TextLow, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ExportRow(vm: SlicerViewModel) {
    val studio = vm.splitStudio
    var note by remember { mutableStateOf<String?>(null) }
    val base = vm.splitOrigin?.model?.mesh?.name?.substringBeforeLast('.')?.ifBlank { null } ?: "model"
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) studio.exportZip(uri, base) { note = it }
    }
    Spacer(Modifier.height(6.dp))
    OutlinedButton(onClick = { launcher.launch("$base-pisah-warna.zip") }, enabled = !studio.exporting) {
        Text(if (studio.exporting) "Menyimpan…" else "Ekspor semua bagian (ZIP STL)", fontSize = 13.sp)
    }
    note?.let { Text(it, color = TextMid, fontSize = 11.sp) }
}
