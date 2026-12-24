package com.filatune.k2.ui.slicer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.PurgeLevel
import com.filatune.k2.backend.slicer.GcodeWriter
import com.filatune.k2.backend.slicer.PurgeOptions
import com.filatune.k2.backend.slicer.StartPurge
import com.filatune.k2.ui.components.chipColors
import com.filatune.k2.ui.components.loopPhase
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid

/**
 * Hemat filamen: garis purge di awal cetak dan pembersihan saat ganti warna (multi-warna CFS).
 * Animasi menunjukkan panjang garis awal, kepadatan slot prime tower, dan infill yang menyerap sisa warna.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PurgeSection(vm: SlicerViewModel) {
    val p = vm.purge
    val multi = vm.toolPlan() != null
    Label("Hemat filamen")
    Text("Garis purge awal cetak", color = TextMid, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StartPurge.entries.forEach { s ->
            FilterChip(selected = p.start == s, onClick = { vm.purge = p.copy(start = s) }, label = { Text(s.label) }, colors = chipColors(Mint))
        }
    }
    Note(p.start.note)
    if (multi) {
        Text("Pembersihan saat ganti warna", color = TextMid, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PurgeLevel.entries.forEach { l ->
                FilterChip(selected = p.level == l, onClick = { vm.purge = p.copy(level = l) }, label = { Text(l.label) }, colors = chipColors(Mint))
            }
        }
        Note(p.level.note)
        SwitchRow("Buang sisa warna ke infill & dinding dalam", p.intoInfill) { vm.purge = p.copy(intoInfill = it) }
        Note(
            if (p.intoInfill) "Sisa filamen lama di nozzle dan transisi warna dicetak ke dalam model: infill dulu (dipadatkan seperlunya, jadi lebih kokoh), lalu infill padat dalam dan dinding dalam, sebelum dinding luar. Tidak terbuang. Saluran belakang printer hanya diberi buangan minimum (${PurgeOptions.CHUTE_FLOOR.toInt()} mm³); prime tower atau saluran menampung sisanya bila bagian dalam di layer itu kurang (mis. layer alas & atap). Dinding luar warna sangat terang di atas dinding dalam bekas warna gelap bisa sedikit tembus warna."
            else "Mati: printer membuang seluruh sisa filamen lama di saluran belakang di setiap ganti warna.",
        )
        SwitchRow("Lap nozzle setelah ganti warna", p.wipe) { vm.purge = p.copy(wipe = it) }
        Note(
            if (p.wipe) "Nozzle digosok di sikat silikon belakang printer (makro lap bawaan K2) sebelum kembali ke model. Tambah ± ${GcodeWriter.WIPE_SECONDS.toInt()} detik per ganti."
            else "Mati (bawaan, paling cepat): begitu printer selesai ganti filamen, filamen langsung ditarik dan cetak lanjut ke infill, jadi tetesan masuk ke dalam model.",
        )
        SwitchRow("Prime tower", p.tower) { vm.purge = p.copy(tower = it) }
        if (!p.tower) Note("Tanpa prime tower: paling hemat. Sisa warna yang tidak muat di bagian dalam model dibuang makro printer di saluran belakang.")
    }
    PurgeDiagram(p, multi, vm.toolPlan()?.tools?.map { it.color }, Modifier.fillMaxWidth().height(130.dp).padding(top = 6.dp))
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = TextHigh, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = SharxGreen, checkedTrackColor = SharxGreen.copy(alpha = 0.4f)),
        )
    }
}

@Composable
private fun PurgeDiagram(p: PurgeOptions, multi: Boolean, colors: List<String>?, modifier: Modifier) {
    val t by loopPhase(0f, 1f, 3600, "purge")
    val startLen by animateFloatAsState((p.start.filamentMm / 30.0).toFloat(), label = "startLen")
    val a = colors?.getOrNull(0)
    val b = colors?.getOrNull(1)
    val vol = if (multi) (if (p.tower) p.volume(a, b) else 0.0) else 0.0
    val towerFill by animateFloatAsState((vol / PurgeOptions.AUTO_MAX).toFloat().coerceIn(0f, 1f), label = "tower")
    val infill by animateFloatAsState(if (multi && p.intoInfill) 1f else 0f, label = "infill")
    val measurer = rememberTextMeasurer()
    val colA = a?.let { hex(it) } ?: Amber
    val colB = b?.let { hex(it) } ?: Mint
    Canvas(
        modifier.clip(RoundedCornerShape(12.dp)).background(Navy800).semantics {
            contentDescription = "Animasi buangan filamen: garis awal ${p.start.filamentMm.toInt()} mm" + if (multi) ", pembersihan ${vol.toInt()} mm³ per ganti warna" else ""
        },
    ) {
        val w = size.width
        val h = size.height
        val pad = 10.dp.toPx()
        // Plat dari atas: garis awal di tepi kiri & depan.
        val plate = Size(h - 2 * pad, h - 2 * pad)
        drawRoundRect(Navy700, Offset(pad, pad), plate, CornerRadius(8f))
        val s = plate.width / 300f
        val prog = (t * 1.4f).coerceAtMost(1f)
        val leftLen = when (p.start) {
            StartPurge.STANDARD -> 150f
            StartPurge.ECO -> 60f
            StartPurge.OFF -> 0f
        }
        val frontLen = when (p.start) {
            StartPurge.STANDARD -> 150f
            StartPurge.ECO -> 20f
            StartPurge.OFF -> 0f
        }
        val x0 = pad + 4f
        val yb = pad + plate.height - 4f
        val total = leftLen + frontLen
        if (total > 0) {
            val done = total * prog
            val l1 = done.coerceAtMost(leftLen)
            drawLine(Amber, Offset(x0, yb - leftLen * s), Offset(x0, yb - leftLen * s + l1 * s), 3.dp.toPx(), StrokeCap.Round)
            if (done > leftLen) drawLine(Amber, Offset(x0, yb), Offset(x0 + (done - leftLen) * s, yb), 3.dp.toPx(), StrokeCap.Round)
        }
        drawText(measurer, "${(startLen * 30).toInt()} mm", Offset(pad + 10f, pad + 6f), TextStyle(color = TextHigh, fontSize = 11.sp))
        // Model di tengah plat.
        drawRoundRect(colB.copy(alpha = 0.85f), Offset(pad + plate.width * 0.42f, pad + plate.height * 0.38f), Size(plate.width * 0.3f, plate.height * 0.3f), CornerRadius(6f))
        if (!multi) {
            drawText(measurer, "Garis purge sebelum mencetak", Offset(h + pad, pad + 4f), TextStyle(color = TextMid, fontSize = 11.sp))
            drawText(measurer, "Standar 30 mm · Hemat 8 mm · Mati 0", Offset(h + pad, pad + 24f), TextStyle(color = TextLow, fontSize = 11.sp))
            return@Canvas
        }
        // Kanan: satu ganti warna. Infill dulu (menyerap sisa warna) lalu slot menara.
        val bx = h + pad
        val bw = (w - bx - pad) * 0.48f
        val boxH = h - 2 * pad - 16f
        // Infill model: gradasi warna lama → baru.
        drawRoundRect(Navy700, Offset(bx, pad + 16f), Size(bw, boxH), CornerRadius(6f))
        drawText(measurer, "Infill", Offset(bx, pad - 2f), TextStyle(color = TextMid, fontSize = 10.sp))
        val lines = 7
        // Lap nozzle: sikat di bawah kotak infill, nozzle digosok dulu sebelum kembali mencetak.
        val brushH = if (p.wipe) 16.dp.toPx() else 0f
        val wipeEnd = if (p.wipe) 0.25f else 0f
        if (p.wipe) {
            val bx0 = bx + 6f
            val bx1 = bx + bw - 6f
            val by = pad + 16f + boxH - 7.dp.toPx()
            drawRoundRect(Color(0xFF8A97A8), Offset(bx0, by), Size(bx1 - bx0, 5.dp.toPx()), CornerRadius(3f))
            for (k in 0..10) {
                val x = bx0 + (bx1 - bx0) * k / 10f
                drawLine(Color(0xFFB8C2D0), Offset(x, by), Offset(x, by - 4.dp.toPx()), 1.dp.toPx())
            }
            if (t < wipeEnd) {
                val q = (t / wipeEnd * 4f) % 2f
                val xn = bx0 + (bx1 - bx0) * (if (q < 1f) q else 2f - q)
                drawCircle(Amber, 3.5f.dp.toPx(), Offset(xn, by - 5.dp.toPx()))
            }
        }
        for (k in 0 until lines) {
            val f = (k + 1f) / lines
            val shown = ((t - wipeEnd) / (1f - wipeEnd) * 1.2f * lines - k).coerceIn(0f, 1f)
            if (shown <= 0f) continue
            val mix = if (infill > 0.5f) (f * 1.6f).coerceAtMost(1f) else 1f
            val c = lerp(colA, colB, mix)
            val y = pad + 16f + (boxH - brushH) * (k + 0.5f) / lines
            drawLine(c, Offset(bx + 6f, y), Offset(bx + 6f + (bw - 12f) * shown, y), 3.dp.toPx(), StrokeCap.Round)
        }
        if (infill < 0.5f) drawText(measurer, "mati", Offset(bx + 6f, pad + 18f), TextStyle(color = TextLow, fontSize = 10.sp))
        // Prime tower: kepadatan slot sebanding volume pembersihan.
        val tx = bx + bw + 10f
        val tw = w - tx - pad
        drawRoundRect(Navy700, Offset(tx, pad + 16f), Size(tw, boxH), CornerRadius(6f), style = Stroke(1.5f))
        drawText(measurer, if (p.tower) "Prime tower ${vol.toInt()} mm³" else "Tanpa tower", Offset(tx, pad - 2f), TextStyle(color = if (p.tower) TextMid else Coral, fontSize = 10.sp))
        if (p.tower && towerFill > 0f) {
            val n = (4 + towerFill * 14).toInt()
            for (k in 0 until n) {
                val y = pad + 20f + (boxH - 8f) * (k + 0.5f) / n
                val shown = (t * 1.2f * n - k).coerceIn(0f, 1f)
                val c = lerp(colA, colB, (k.toFloat() / n * 1.3f).coerceAtMost(1f))
                drawLine(c, Offset(tx + 4f, y), Offset(tx + 4f + (tw - 8f) * shown, y), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

private fun hex(s: String): Color = runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(Mint)

private fun lerp(a: Color, b: Color, f: Float) = Color(
    a.red + (b.red - a.red) * f,
    a.green + (b.green - a.green) * f,
    a.blue + (b.blue - a.blue) * f,
    1f,
)
