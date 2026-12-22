package com.filatune.k2.ui.calibration

import com.filatune.k2.ui.components.AdaptiveList
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.calibration.Calibration
import com.filatune.k2.backend.calibration.CalibrationRange
import com.filatune.k2.backend.calibration.CalibrationTest
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.components.loopPhase
import com.filatune.k2.ui.printer.PrintTargetsDialog
import com.filatune.k2.ui.printer.PrinterViewModel
import com.filatune.k2.ui.printer.TransferSummary
import com.filatune.k2.ui.printer.Transfer
import com.filatune.k2.ui.printer.busy
import com.filatune.k2.ui.settings.UserCalibration
import com.filatune.k2.ui.slicer.SlicerViewModel
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy900
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import com.filatune.k2.ui.viewer.ViewerFrame
import com.filatune.k2.ui.viewer.Viewer3D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Menu kalibrasi ala Creality Print. Opsional: slicer baru memakai hasilnya setelah "Terapkan". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalibrationScreen(
    padding: PaddingValues,
    vm: CalibrationViewModel,
    slicer: SlicerViewModel,
    printer: PrinterViewModel,
    onBack: () -> Unit,
    onOpenPrinter: () -> Unit,
) {
    val profile = slicer.profile
    val values = (profile as? ProfileResult.Ready)?.values
    val test = vm.test
    BackHandler(enabled = test != null) { vm.select(null, null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-gcode")) { uri -> uri?.let { vm.saveGcode(it) } }
    AdaptiveList(
        Modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        spacing = 12.dp,
    ) {
        item(side = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (test != null) vm.select(null, null) else onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = TextHigh)
                }
                Column(Modifier.weight(1f)) {
                    Text(test?.label ?: "Kalibrasi", style = MaterialTheme.typography.headlineSmall, color = TextHigh)
                    Text(if (test == null) "Opsional · hanya dipakai bila hasilnya diterapkan" else test.group, color = TextMid, fontSize = 12.sp)
                }
            }
        }
        item(side = true) { FilamentCard(vm, slicer) }
        if (values == null) {
            item { Text("Profil filamen ini belum bisa dipakai untuk mencetak. Pilih filamen lain di tab Slicer.", color = Coral) }
            return@AdaptiveList
        }
        if (test == null) {
            val groups = CalibrationTest.entries.groupBy { it.group }
            val half = (groups.size + 1) / 2
            groups.entries.forEachIndexed { gi, (group, tests) ->
                item(key = group, side = gi < half) {
                    Text(group, color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tests.forEach { t -> TestCard(t) { vm.select(t, values) } }
                    }
                }
            }
            item {
                Text(
                    "Urutan yang disarankan: Temperature → Flow rate (Coarse lalu Fine) → Pressure advance → Retraction → Max volumetric speed → VFA. " +
                        "Setiap uji memakai filamen, nozzle & mode yang sedang dipilih di Slicer.",
                    color = TextLow,
                    fontSize = 12.sp,
                )
            }
            return@AdaptiveList
        }
        item(side = true) {
            Panel(accent = SharxGreen) {
                CalibrationVisual(test, Modifier.fillMaxWidth().height(170.dp))
                Spacer(Modifier.height(8.dp))
                Text(test.summary, color = TextMid, fontSize = 13.sp)
            }
        }
        item { RangePanel(vm, test, values) }
        item {
            val job = vm.job
            Panel {
                when (job) {
                    CalibrationJob.Running -> {
                        Text("Membuat G-code kalibrasi… ${(vm.progress * 100).roundToInt()}%", color = TextMid)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth(), color = SharxGreen)
                    }
                    else -> {
                        Button(onClick = { vm.generate(slicer.filamentId, values) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (job is CalibrationJob.Done) "Buat ulang G-code kalibrasi" else "Buat G-code kalibrasi")
                        }
                        if (job is CalibrationJob.Failed) {
                            Spacer(Modifier.height(6.dp))
                            Text(job.message, color = Coral, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        val done = vm.job as? CalibrationJob.Done
        if (done != null) {
            item { ResultPanel(vm, done, printer, onOpenPrinter, onSave = { save.launch(done.print.result.fileName) }) }
            item { GuidePanel(test) }
            item { ApplyPanel(vm, done) }
        }
    }
}

@Composable
private fun FilamentCard(vm: CalibrationViewModel, slicer: SlicerViewModel) {
    val applied = UserCalibration.of(slicer.filamentId)
    val temps = slicer.temps
    Panel {
        Text("${slicer.filament.name} · nozzle ${slicer.nozzle} mm · ${slicer.option.label}", color = TextHigh, fontWeight = FontWeight.SemiBold)
        Text("Ganti filamen, nozzle, atau mode di tab Slicer.", color = TextLow, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        if (applied.isEmpty && temps.nozzle == null) {
            Text("Belum ada hasil kalibrasi: slicer memakai profil filamen apa adanya.", color = TextMid, fontSize = 12.sp)
        } else {
            val parts = listOfNotNull(temps.nozzle?.let { "suhu nozzle $it°C" }, applied.summary.takeIf { it.isNotEmpty() })
            Text("Dipakai slicer: ${parts.joinToString(" · ")}", color = Mint, fontSize = 12.sp, modifier = Modifier.testTag("calibration-applied"))
            if (!applied.isEmpty) {
                OutlinedButton(onClick = { vm.clearCalibration(slicer.filamentId) }) { Text("Hapus hasil kalibrasi") }
            }
        }
        vm.message?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = SharxGreen, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TestCard(t: CalibrationTest, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Navy800)
            .border(1.dp, Navy700, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CalibrationVisual(t, Modifier.size(width = 92.dp, height = 64.dp), compact = true)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(t.label, color = TextHigh, fontWeight = FontWeight.SemiBold)
            Text(t.summary, color = TextMid, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RangePanel(vm: CalibrationViewModel, t: CalibrationTest, values: com.filatune.k2.backend.model.ProfileValues) {
    val r = vm.range ?: return
    val l = Calibration.limits(t)
    val unit = t.unit.let { if (it.isEmpty()) "" else " $it" }
    Panel {
        Text("Rentang uji", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        fun set(nr: CalibrationRange) {
            vm.range = nr
        }
        ValueRow("Start", r.start, l.decimals, unit) { d -> set(r.copy(start = clampTo(r.start + d * l.increment, l))) }
        ValueRow("End", r.end, l.decimals, unit) { d -> set(r.copy(end = clampTo(r.end + d * l.increment, l))) }
        ValueRow("Step", r.step, l.decimals, unit) { d -> set(r.copy(step = (r.step + d * l.increment).coerceIn(l.minStep, l.max - l.min).let { round(it, l.decimals) })) }
        val err = Calibration.validate(t, r)
        Text(
            if (err != null) err else "${r.count} nilai: ${Calibration.fmt(r.value(0), l.decimals)} → ${Calibration.fmt(r.value(r.count - 1), l.decimals)}$unit",
            color = if (err != null) Coral else TextMid,
            fontSize = 12.sp,
        )
        OutlinedButton(onClick = { vm.resetRange(values) }) { Text("Kembalikan rentang awal") }
    }
}

private fun clampTo(x: Double, l: Calibration.Limits) = round(x.coerceIn(l.min, l.max), l.decimals)

private fun round(x: Double, decimals: Int): Double {
    var f = 1.0
    repeat(decimals) { f *= 10 }
    return Math.round(x * f) / f
}

@Composable
private fun ValueRow(label: String, value: Double, decimals: Int, unit: String, onStep: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = TextMid, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onStep(-1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)) { Text("−") }
        Text(
            Calibration.fmt(value, decimals) + unit,
            color = TextHigh,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(104.dp).semantics { contentDescription = "$label ${Calibration.fmt(value, decimals)}" },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        OutlinedButton(onClick = { onStep(1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)) { Text("+") }
    }
}

@Composable
private fun ResultPanel(vm: CalibrationViewModel, done: CalibrationJob.Done, printer: PrinterViewModel, onOpenPrinter: () -> Unit, onSave: () -> Unit) {
    val r = done.print.result
    val st = r.stats
    var choose by remember { mutableStateOf(false) }
    Panel(accent = SharxGreen) {
        Text("G-code kalibrasi siap", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Text(
            "${r.fileName} · ${st.layers} layer · ${duration(st.printSeconds)} · ${"%.1f".format(java.util.Locale.US, st.filamentGrams)} g",
            color = TextMid,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        val paths = done.paths
        Viewer3D(
            vm.view,
            frame = { ViewerFrame(camera = vm.view.camera, paths = paths, layer = Int.MAX_VALUE, interacting = vm.view.interacting) },
            modifier = Modifier.fillMaxWidth().height(260.dp),
            description = "Pratinjau 3D G-code kalibrasi ${done.print.test.label}, bisa diputar 360 derajat",
        )
        done.print.notes.forEach {
            Spacer(Modifier.height(4.dp))
            Text(it, color = Amber, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { choose = true }, modifier = Modifier.fillMaxWidth()) { Text("Kirim & cetak…") }
        OutlinedButton(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("Simpan G-code") }
        TransferSummary(printer)
    }
    if (choose) {
        PrintTargetsDialog(
            vm = printer,
            title = "Cetak ${done.print.test.label}",
            fileName = r.fileName,
            filament = done.values.filament,
            onDismiss = { choose = false },
            onOpenPrinter = { choose = false; onOpenPrinter() },
            allowUploadOnly = false,
            onSend = { ids, _ ->
                val once = java.util.concurrent.atomic.AtomicBoolean(false)
                printer.sendTo(ids, r.gcode, r.fileName, print = true, filament = done.values.filament) {
                    if (once.compareAndSet(false, true)) onOpenPrinter()
                }
            },
        )
    }
}

@Composable
private fun GuidePanel(t: CalibrationTest) {
    Panel {
        Text("Cara membaca hasil", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
        Calibration.guide(t).forEachIndexed { i, s ->
            Row(Modifier.padding(top = 4.dp)) {
                Text("${i + 1}.", color = SharxGreen, modifier = Modifier.width(20.dp))
                Text(s, color = TextMid, fontSize = 13.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApplyPanel(vm: CalibrationViewModel, done: CalibrationJob.Done) {
    val p = done.print
    val l = Calibration.limits(p.test)
    Panel(accent = Mint) {
        Text("Pilih hasil terbaik", color = Mint, style = MaterialTheme.typography.titleSmall)
        Text("Ketuk nilai yang hasil cetaknya paling bagus:", color = TextMid, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            p.bands.forEach { b ->
                FilterChip(
                    selected = vm.chosen == b.index,
                    onClick = { vm.chosen = b.index },
                    label = { Text(Calibration.fmt(b.value, l.decimals)) },
                    colors = chipColors(Mint),
                )
            }
        }
        val k = vm.chosen
        if (k != null) {
            val b = p.bands[k]
            Text(b.where, color = TextLow, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text(Calibration.describeApply(p.test, b.value, done.values), color = TextHigh, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Button(onClick = { vm.apply() }, modifier = Modifier.fillMaxWidth()) { Text("Terapkan ke ${done.values.filament.name}") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Tabel nilai", color = TextMid, fontSize = 12.sp)
        p.bands.forEach { b ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text("${Calibration.fmt(b.value, l.decimals)} ${p.test.unit}", color = TextHigh, fontSize = 12.sp, modifier = Modifier.width(96.dp))
                Text(b.where, color = TextLow, fontSize = 12.sp)
            }
        }
    }
}

private fun duration(sec: Double): String {
    val m = (sec / 60).roundToInt()
    return if (m >= 60) "${m / 60} j ${m % 60} m" else "$m m"
}

// ---------------------------------------------------------------- visual

/** Gambar animasi tiap uji: apa yang dicetak dan nilai apa yang berubah. */
@Composable
fun CalibrationVisual(t: CalibrationTest, modifier: Modifier, compact: Boolean = false) {
    val phase by loopPhase(0f, 1f, 4200, "calibration-${t.name}")
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Navy900).semantics { contentDescription = "Visual ${t.label}" }) {
        val w = size.width; val h = size.height
        val plateY = h * 0.88f
        drawLine(Color(0xFF3A4C63), Offset(w * 0.06f, plateY), Offset(w * 0.94f, plateY), strokeWidth = h * 0.03f)
        when (t) {
            CalibrationTest.TEMPERATURE -> temperatureTower(phase, plateY, compact)
            CalibrationTest.FLOW_COARSE, CalibrationTest.FLOW_FINE -> flowPatches(phase, t == CalibrationTest.FLOW_FINE)
            CalibrationTest.PA_TOWER -> paTower(phase, plateY)
            CalibrationTest.PA_LINE -> paLines(phase)
            CalibrationTest.RETRACTION -> retractionPillars(phase, plateY)
            CalibrationTest.MAX_FLOW -> maxFlowVase(phase, plateY)
            CalibrationTest.VFA -> vfaTower(phase, plateY)
        }
    }
}

private fun hot(f: Float) = lerp(Coral, Cyan, f.coerceIn(0f, 1f))

private fun DrawScope.temperatureTower(phase: Float, plateY: Float, compact: Boolean) {
    val w = size.width; val h = size.height
    val bands = 6
    val bh = (plateY - h * 0.08f) / bands
    val x0 = w * 0.32f; val bw = w * 0.26f
    val shown = phase * bands
    fun block(yb: Float, yt: Float) = Path().apply {
        moveTo(x0, yb); lineTo(x0 + bw, yb); lineTo(x0 + bw + (yb - yt) * 0.9f, yt); lineTo(x0, yt); close()
    }
    for (k in 0 until bands) {
        val yb = plateY - k * bh
        val col = hot(k / (bands - 1f))
        // Bayangan menara utuh selalu tampak; bagian yang sudah "dicetak" terisi penuh.
        drawPath(block(yb, yb - bh), col.copy(alpha = 0.18f))
        val frac = (shown - k).coerceIn(0f, 1f)
        if (frac > 0f) drawPath(block(yb, yb - bh * frac), col)
        drawLine(Navy900, Offset(x0, yb), Offset(x0 + bw, yb), strokeWidth = 1.5f)
        if (!compact) {
            drawContext.canvas.nativeCanvas.drawText("${230 - k * 5}°", x0 - w * 0.17f, yb - bh * 0.35f, label(h))
        }
    }
    val k = shown.toInt().coerceAtMost(bands - 1)
    val y = plateY - k * bh - bh * (shown - k).coerceIn(0f, 1f)
    drawRect(Amber, Offset(x0 + bw * 0.4f, y - h * 0.06f), Size(w * 0.05f, h * 0.05f))
}

private fun DrawScope.flowPatches(phase: Float, fine: Boolean) {
    val w = size.width; val h = size.height
    val cols = if (fine) 5 else 3; val rows = if (fine) 2 else 3
    val gap = w * 0.02f
    val side = minOf((w * 0.8f - gap * (cols - 1)) / cols, (h * 0.75f - gap * (rows - 1)) / rows)
    val ox = (w - cols * side - (cols - 1) * gap) / 2; val oy = (h * 0.85f - rows * side - (rows - 1) * gap) / 2 + h * 0.03f
    val n = cols * rows
    val active = (phase * n).toInt().coerceAtMost(n - 1)
    for (k in 0 until n) {
        val c = k % cols; val r = rows - 1 - k / cols
        val x = ox + c * (side + gap); val y = oy + r * (side + gap)
        val flow = k / (n - 1f) // rendah → tinggi
        drawRoundRect(if (k == active) Navy700 else Navy800, Offset(x, y), Size(side, side), CornerRadius(4f))
        // Garis permukaan: flow rendah = celah, tinggi = garis tebal menumpuk.
        val lines = 6
        val stroke = side / lines * (0.35f + flow * 0.75f)
        for (i in 0 until lines) {
            val yy = y + side * (i + 0.5f) / lines
            drawLine(if (abs(flow - 0.5f) < 0.12f) Mint else if (flow < 0.5f) Amber else Coral, Offset(x + side * 0.1f, yy), Offset(x + side * 0.9f, yy), strokeWidth = stroke.coerceAtMost(side / lines))
        }
        if (k == 0) drawLine(SharxGreen, Offset(x, y + side * 0.75f), Offset(x + side * 0.25f, y + side), strokeWidth = 3f)
    }
}

private fun DrawScope.paTower(phase: Float, plateY: Float) {
    val w = size.width; val h = size.height
    val x0 = w * 0.3f; val tw = w * 0.4f; val top = h * 0.1f
    val layers = 18
    val lh = (plateY - top) / layers
    for (i in 0 until layers) {
        val y = plateY - (i + 0.5f) * lh
        val pa = i / (layers - 1f)
        // Sudut menggembung saat PA terlalu rendah, berlubang saat terlalu tinggi; tengah = rapi.
        val bulge = (0.45f - pa) * w * 0.05f
        val col = if (abs(pa - 0.45f) < 0.1f) Mint else Violet
        drawLine(col, Offset(x0 - bulge.coerceAtLeast(0f), y), Offset(x0 + tw + bulge.coerceAtLeast(0f), y), strokeWidth = lh * 0.7f)
        if (bulge < 0) {
            drawLine(Navy900, Offset(x0 + tw * 0.06f, y), Offset(x0 + tw * 0.06f - bulge * 2, y), strokeWidth = lh * 0.7f)
        }
    }
    val y = plateY - phase * (plateY - top)
    drawRect(Amber, Offset(x0 + tw * phase * 0.9f, y - h * 0.06f), Size(w * 0.05f, h * 0.05f))
}

private fun DrawScope.paLines(phase: Float) {
    val w = size.width; val h = size.height
    val n = 7
    for (k in 0 until n) {
        val y = h * 0.14f + k * h * 0.11f
        val x0 = w * 0.1f; val x1 = w * 0.9f
        val a = x0 + (x1 - x0) * 0.25f; val b = x0 + (x1 - x0) * 0.75f
        val pa = k / (n - 1f)
        val good = abs(pa - 0.5f) < 0.1f
        val col = if (good) Mint else Violet
        drawLine(col, Offset(x0, y), Offset(a, y), strokeWidth = 4f)
        drawLine(col, Offset(b, y), Offset(x1, y), strokeWidth = 4f)
        // Bagian cepat: PA rendah → tipis di awal & tebal di akhir; PA tinggi → sebaliknya.
        val start = 4f * (1f + (pa - 0.5f) * 1.2f); val end = 4f * (1f - (pa - 0.5f) * 1.2f)
        val steps = 12
        for (s in 0 until steps) {
            val f = s / steps.toFloat()
            drawLine(col, Offset(a + (b - a) * f, y), Offset(a + (b - a) * (f + 1f / steps), y), strokeWidth = (start + (end - start) * f).coerceAtLeast(1f))
        }
    }
    drawLine(TextLow, Offset(w * 0.3f, h * 0.08f), Offset(w * 0.3f, h * 0.86f), strokeWidth = 1f)
    drawLine(TextLow, Offset(w * 0.7f, h * 0.08f), Offset(w * 0.7f, h * 0.86f), strokeWidth = 1f)
    drawCircle(Amber, h * 0.03f, Offset(w * (0.1f + 0.8f * phase), h * 0.14f + ((phase * 7).toInt() % 7) * h * 0.11f))
}

private fun DrawScope.retractionPillars(phase: Float, plateY: Float) {
    val w = size.width; val h = size.height
    val top = h * 0.1f
    val pw = w * 0.12f
    val ax = w * 0.22f; val bx = w * 0.66f
    drawRect(Violet, Offset(ax - w * 0.04f, plateY - h * 0.05f), Size(bx + pw + w * 0.08f - ax, h * 0.05f))
    drawRect(Violet, Offset(ax, top), Size(pw, plateY - top))
    drawRect(Violet, Offset(bx, top), Size(pw, plateY - top))
    // Serat (stringing) makin sedikit ke atas karena retraksi makin panjang.
    for (i in 0 until 9) {
        val y = plateY - h * 0.1f - i * (plateY - top - h * 0.12f) / 9
        val strength = 1f - i / 8f
        if (strength <= 0.15f) continue
        val sag = h * 0.04f * strength * (1 + 0.2f * sin((phase * 2 * PI + i).toFloat()))
        val p = Path().apply { moveTo(ax + pw, y); quadraticTo((ax + pw + bx) / 2, y + sag, bx, y) }
        drawPath(p, Color.White.copy(alpha = 0.25f + 0.5f * strength), style = Stroke(width = 1.2f + strength * 1.5f))
    }
}

private fun DrawScope.maxFlowVase(phase: Float, plateY: Float) {
    val w = size.width; val h = size.height
    val top = h * 0.1f
    val cx = w * 0.5f; val rw = w * 0.2f
    val rows = 22
    val rh = (plateY - top) / rows
    for (i in 0 until rows) {
        val f = i / (rows - 1f)
        val y = plateY - (i + 0.5f) * rh
        val rough = if (f > 0.65f) (f - 0.65f) * 3f else 0f
        val col = lerp(Mint, Coral, (f - 0.5f).coerceIn(0f, 0.5f) * 2)
        val jitter = rough * w * 0.02f * sin((i * 1.7f + phase * 6.28f))
        drawLine(col, Offset(cx - rw + jitter, y), Offset(cx + rw - jitter, y), strokeWidth = rh * (0.75f - rough * 0.35f))
    }
    val y = plateY - phase * (plateY - top)
    drawRect(Amber, Offset(cx + rw * (2 * ((phase * 9) % 1f) - 1), y - h * 0.06f), Size(w * 0.04f, h * 0.05f))
}

private fun DrawScope.vfaTower(phase: Float, plateY: Float) {
    val w = size.width; val h = size.height
    val top = h * 0.1f
    val x0 = w * 0.32f; val tw = w * 0.36f
    drawRect(Navy700, Offset(x0, top), Size(tw, plateY - top))
    val bands = 6
    val bh = (plateY - top) / bands
    for (k in 0 until bands) {
        val y0 = plateY - (k + 1) * bh
        // Pola garis vertikal (VFA) paling kuat di salah satu kecepatan.
        val strength = (1f - abs(k - 3) / 2.5f).coerceIn(0f, 1f)
        val lines = 14
        for (i in 0 until lines) {
            val x = x0 + tw * (i + 0.5f) / lines
            drawLine(Color.White.copy(alpha = 0.08f + 0.4f * strength), Offset(x, y0 + 2), Offset(x, y0 + bh - 2), strokeWidth = 1f + strength * 1.5f)
        }
        drawLine(Navy900, Offset(x0, y0), Offset(x0 + tw, y0), strokeWidth = 1.5f)
    }
    val k = (phase * bands).toInt().coerceAtMost(bands - 1)
    drawRect(Amber.copy(alpha = 0.35f), Offset(x0 - 4, plateY - (k + 1) * bh), Size(tw + 8, bh))
}

private fun label(h: Float) = android.graphics.Paint().apply {
    color = android.graphics.Color.argb(255, 163, 179, 197)
    textSize = h * 0.075f
    isAntiAlias = true
}
