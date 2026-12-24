package com.filatune.k2.ui.visual

import com.filatune.k2.ui.components.loopPhase
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.engine.fmt
import com.filatune.k2.backend.model.FanKind
import com.filatune.k2.backend.model.HeatTarget
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.SeamMode
import com.filatune.k2.backend.model.SpeedLine
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.backend.model.WallOrder
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Coral
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Navy600
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.Mint
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Satu putaran animasi. */
private const val PERIOD_MS = 4200

/**
 * Fase awal animasi. Di tes, animasi tak berujung dihentikan sehingga gambar tetap di fase ini;
 * fase 0.42 dipilih karena setiap ilustrasi sudah menunjukkan sebagian besar isinya.
 */
private const val START = 0.42f

/** Ilustrasi animasi untuk satu pengaturan; nilai pengaturan ikut tergambar. */
@Composable
fun SettingVisual(visual: Visual, description: String, modifier: Modifier = Modifier, height: Dp = 170.dp) {
    // Animasi hanya berjalan saat terlihat di layar: daftar parameter panjang tetap ringan walau tiap baris punya animasi.
    var onScreen by remember { mutableStateOf(true) }
    val phase: State<Float> = if (onScreen) loopPhase(START, START + 1f, PERIOD_MS, label = "visual") else remember { mutableFloatStateOf(START) }
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val painter = remember(measurer) { VisualPainter(measurer) }
    if (visual is Visual.Infill && PatternSamples.morphs(visual.pattern)) {
        // Pola 3D: semua layer contoh dihitung di latar; sementara itu gambar memakai layer yang sudah ada.
        LaunchedEffect(visual) { withContext(Dispatchers.Default) { PatternSamples.warm(visual.pattern, visual.density) } }
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(Navy950)
            .onGloballyPositioned { c -> onScreen = c.boundsInWindow().let { it.width > 0f && it.height > 0f } }
            .semantics { contentDescription = description },
    ) {
        val raw = phase.value
        val t = raw - floor(raw)
        with(painter) { draw(visual, t) }
    }
}

private val Brass = Color(0xFFD6A84E)
private val Metal = Color(0xFF8A97A8)
private val BedColor = Color(0xFF3B4A5E)
private val SupportGray = Color(0xFFB8C2D0)

private enum class Align { Start, Center, End }

private fun f2(x: Double) = String.format(Locale.US, "%.2f", x)
private fun pingPong(t: Float) = 1f - abs(2f * t - 1f)

internal class VisualPainter(private val tm: TextMeasurer) {

    fun DrawScope.draw(v: Visual, t: Float) = when (v) {
        is Visual.Layers -> layers(t, v)
        is Visual.LineWidth -> lineWidth(t, v)
        is Visual.Seam -> seam(t, v)
        is Visual.Walls -> walls(t, v)
        is Visual.WallGen -> wallGen(t, v)
        is Visual.Shells -> shells(t, v)
        is Visual.Infill -> infill(t, v.pattern, v.density)
        is Visual.Speed -> if (v.line == SpeedLine.GENERIC) speed(t, v.mmPerSec) else speedLine(t, v)
        is Visual.Acceleration -> acceleration(t, v)
        is Visual.Jerk -> jerk(t, v.mmPerSec, v.corner)
        is Visual.LayerTime -> layerTime(t, v)
        is Visual.WallOverlap -> wallOverlap(t, v.percent)
        is Visual.Temperature -> temperature(t, v)
        is Visual.Fan -> fan(t, v)
        is Visual.Retraction -> retraction(t, v)
        is Visual.Flow -> flow(t, v.ratio)
        is Visual.PressureAdvance -> pressureAdvance(t, v.k)
        is Visual.VolumetricSpeed -> volumetric(t, v.mm3)
        is Visual.Overhang -> overhang(t, v.angleFromVertical)
        is Visual.Support -> support(t, v)
        is Visual.Brim -> brim(t, v)
        is Visual.ElephantFoot -> elephantFoot(t, v.mm)
        is Visual.Travel -> travel(t, v.avoidWalls)
        is Visual.Sequence -> sequence(t, v.byObject)
        is Visual.Spool -> spool(t, v)
        Visual.Bridge -> bridge(t)
        Visual.Ironing -> ironing(t)
        Visual.HoleCompensation -> holes(t)
        Visual.Resolution -> resolution(t)
        Visual.PrimeTower -> primeTower(t)
        Visual.Flush -> flush(t)
        Visual.FuzzySkin -> fuzzy(t)
        Visual.Vase -> vase(t)
        Visual.Raft -> raft(t)
        Visual.GCode -> gcode(t)
        Visual.Interlocking -> interlocking(t)
        Visual.Timelapse -> timelapse(t)
    }

    // ---------- bantuan umum ----------

    private val DrawScope.pad get() = 12.dp.toPx()

    private fun DrawScope.text(
        s: String, x: Float, y: Float, color: Color = TextMid, size: TextUnit = 11.sp,
        align: Align = Align.Start, bold: Boolean = false, mono: Boolean = false,
    ) {
        val layout = tm.measure(
            s,
            TextStyle(
                color = color,
                fontSize = size,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            ),
        )
        val dx = when (align) {
            Align.Start -> 0f
            Align.Center -> -layout.size.width / 2f
            Align.End -> -layout.size.width.toFloat()
        }
        drawText(layout, topLeft = Offset(x + dx, y))
    }

    /** Hotend dilihat dari samping; [tip] = ujung nozzle. Tinggi total ≈ 27.6 dp × scale. */
    private fun DrawScope.nozzle(tip: Offset, scale: Float = 1f, alpha: Float = 1f) {
        val u = 6.dp.toPx() * scale
        drawRoundRect(Metal.copy(alpha = alpha), Offset(tip.x - 2.2f * u, tip.y - 4.6f * u), Size(4.4f * u, 2.2f * u), CornerRadius(0.4f * u))
        val cone = Path().apply {
            moveTo(tip.x - 1.3f * u, tip.y - 2.4f * u)
            lineTo(tip.x + 1.3f * u, tip.y - 2.4f * u)
            lineTo(tip.x + 0.35f * u, tip.y)
            lineTo(tip.x - 0.35f * u, tip.y)
            close()
        }
        drawPath(cone, Brass.copy(alpha = alpha))
    }

    private fun DrawScope.bed(y: Float, x0: Float = pad, x1: Float = size.width - pad) {
        drawRoundRect(BedColor, Offset(x0, y), Size(x1 - x0, 6.dp.toPx()), CornerRadius(2.dp.toPx()))
    }

    /** Kurung ukur vertikal dengan ujung pendek. */
    private fun DrawScope.bracket(x: Float, top: Float, bottom: Float, color: Color) {
        val tick = 4.dp.toPx()
        val w = 1.5.dp.toPx()
        drawLine(color, Offset(x, top), Offset(x, bottom), w)
        drawLine(color, Offset(x - tick, top), Offset(x + tick, top), w)
        drawLine(color, Offset(x - tick, bottom), Offset(x + tick, bottom), w)
    }

    private fun DrawScope.ratingDots(x: Float, y: Float, value: Int, color: Color) {
        val r = 3.5.dp.toPx()
        repeat(5) { i ->
            drawCircle(if (i < value) color else Navy600, r, Offset(x + r + i * 3.2f * r, y + r))
        }
    }

    private fun DrawScope.polylines(
        lines: List<List<Offset>>, map: (Offset) -> Offset, color: Color, width: Float,
    ) {
        val path = Path()
        for (l in lines) {
            if (l.size < 2) continue
            val p0 = map(l[0])
            path.moveTo(p0.x, p0.y)
            for (i in 1 until l.size) {
                val p = map(l[i])
                path.lineTo(p.x, p.y)
            }
        }
        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    /** Menggambar [lines] hanya sampai [fraction] panjang total; mengembalikan posisi ujungnya. */
    private fun DrawScope.tracedPolylines(
        lines: List<List<Offset>>, map: (Offset) -> Offset, fraction: Float, color: Color, width: Float,
    ): Offset? {
        var total = 0f
        for (l in lines) for (i in 1 until l.size) total += (map(l[i]) - map(l[i - 1])).getDistance()
        var remain = total * fraction
        val path = Path()
        var head: Offset? = null
        outer@ for (l in lines) {
            if (l.size < 2) continue
            val p0 = map(l[0])
            path.moveTo(p0.x, p0.y)
            head = p0
            for (i in 1 until l.size) {
                val a = map(l[i - 1])
                val b = map(l[i])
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
            }
        }
        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        return head
    }

    private fun DrawScope.heatWaves(x: Float, yBottom: Float, height: Float, t: Float, alpha: Float, count: Int = 3) {
        val step = 3.dp.toPx()
        val gap = 14.dp.toPx()
        repeat(count) { k ->
            val path = Path()
            var y = yBottom
            var first = true
            while (y > yBottom - height) {
                val px = x + k * gap + 3.dp.toPx() * sin(y / 8.dp.toPx() + t * 2f * PI.toFloat() * 2f + k)
                if (first) path.moveTo(px, y) else path.lineTo(px, y)
                first = false
                y -= step
            }
            drawPath(path, Coral.copy(alpha = alpha), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }

    private fun DrawScope.fanRotor(c: Offset, r: Float, angle: Float, color: Color = TextMid) {
        drawCircle(Navy700, r, c)
        drawCircle(Navy600, r, c, style = Stroke(2.dp.toPx()))
        repeat(4) { k ->
            rotate(angle + k * 90f, pivot = c) {
                drawOval(color.copy(alpha = 0.85f), Offset(c.x - r * 0.2f, c.y - r * 0.9f), Size(r * 0.4f, r * 0.78f))
            }
        }
        drawCircle(Navy600, r * 0.22f, c)
    }

    // ---------- Quality ----------

    private fun DrawScope.layers(t: Float, v: Visual.Layers) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY)
        val left = pad + 8 * d
        val right = size.width * 0.56f
        val stackMm = 2.0
        val pxPerMm = ((bedY - pad - 34 * d) / stackMm).toFloat()
        val n = 1 + floor((stackMm - v.firstLayer) / v.layer).toInt().coerceAtLeast(0)
        val progress = t * n
        val done = floor(progress).toInt()
        val frac = progress - done
        var y = bedY
        var tip: Offset? = null
        for (i in 0 until n) {
            if (i > done) break
            val h = ((if (i == 0) v.firstLayer else v.layer) * pxPerMm).toFloat()
            val top = y - h
            val color = when {
                i == 0 -> if (v.focusFirst) Amber else Cyan.copy(alpha = 0.9f)
                i % 2 == 0 -> Cyan.copy(alpha = 0.78f)
                else -> Cyan.copy(alpha = 0.55f)
            }
            val width = if (i < done) right - left else (right - left) * frac
            if (width > 0f) {
                drawRoundRect(color, Offset(left, top + 0.6f * d), Size(width, max(1f, h - 1.2f * d)), CornerRadius(min(h / 2f, 6 * d)))
            }
            if (i == done) tip = Offset(left + width, top)
            y = top
        }
        tip?.let { nozzle(it) }
        val firstPx = (v.firstLayer * pxPerMm).toFloat()
        bracket(right + 8 * d, bedY - firstPx, bedY, Amber)
        if (n > 1) bracket(right + 8 * d, bedY - firstPx - (v.layer * pxPerMm).toFloat(), bedY - firstPx, Cyan)
        val x = right + 20 * d
        text("Layer height", x, pad)
        text("${f2(v.layer)} mm", x, pad + 13 * d, Cyan, 17.sp, bold = true)
        text("Initial layer", x, pad + 42 * d)
        text("${f2(v.firstLayer)} mm", x, pad + 55 * d, Amber, 15.sp, bold = true)
        text("$n layer per 2 mm", x, pad + 82 * d, TextLow)
    }

    private fun DrawScope.lineWidth(t: Float, v: Visual.LineWidth) {
        val d = density
        val top = pad + 4 * d
        val n = v.nozzle
        // Skala tetap terhadap nozzle (maks. 150% lebar) agar garis lebar benar-benar tampak lebih lebar.
        val px = ((size.height - 6 * d - top) / (2.34 * 1.5 * n + 0.95 * n)).toFloat()
        val lw = (v.width * px).toFloat()
        val spacing = lw * 0.92f
        val ringR = (0.95 * n * px).toFloat()
        val x0 = pad + ringR
        val x1 = size.width * 0.55f
        var head = Offset.Zero
        for (i in 0..2) {
            val y = top + lw / 2 + i * spacing
            val end = if (i < 2) x1 else x0 + (x1 - x0) * t
            drawLine(Cyan.copy(alpha = 0.5f + 0.18f * i), Offset(x0, y), Offset(end, y), lw, StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.16f), Offset(x0, y - lw * 0.2f), Offset(end, y - lw * 0.2f), lw * 0.16f, StrokeCap.Round)
            if (i == 2) head = Offset(end, y)
        }
        // Nozzle dilihat dari atas: lubang (kuning) = diameter nozzle, garis keluar lebih lebar dari lubang.
        val nr = (n / 2 * px).toFloat()
        drawCircle(Brass.copy(alpha = 0.9f), nr * 1.6f, head, style = Stroke(nr * 0.6f))
        drawCircle(Navy950, nr, head)
        drawCircle(Amber, nr, head, style = Stroke(1.5f * d))
        val y0 = top + lw / 2
        bracket(x1 + lw / 2 + 5 * d, y0 - lw / 2, y0 + lw / 2, Cyan)
        val x = x1 + (0.75 * n * px).toFloat() + 14 * d
        text("Line width", x, pad)
        text("${f2(v.width)} mm", x, pad + 13 * d, Cyan, 17.sp, bold = true)
        text("Nozzle ${fmt(v.nozzle)} mm", x, pad + 42 * d, Amber)
        text("${(v.width / v.nozzle * 100).roundToInt()}% dari nozzle", x, pad + 58 * d, TextMid)
        text("garis menempel", x, pad + 84 * d, TextLow)
        text("& sedikit menumpuk", x, pad + 98 * d, TextLow)
    }

    private fun DrawScope.seam(t: Float, v: Visual.Seam) {
        val d = density
        val n = 11
        val cw = size.width * 0.4f
        val r = cw / 2
        val cx = pad + r + 4 * d
        val top = pad + 6 * d
        val bottom = size.height - pad - 6 * d
        bed(bottom, pad, cx + r + 10 * d)
        val bandH = (bottom - top) / n
        val progress = t * n
        val done = floor(progress).toInt()
        val frac = progress - done
        val brush = Brush.horizontalGradient(listOf(Cyan.copy(alpha = 0.3f), Cyan.copy(alpha = 0.9f), Cyan.copy(alpha = 0.3f)), cx - r, cx + r)
        val nearest = floatArrayOf(0f, 0.12f, -0.06f, 0.18f, 0.04f, -0.1f, 0.14f, -0.02f, 0.08f, -0.12f, 0.1f)
        fun seamX(i: Int): Float? = when (v.mode) {
            SeamMode.ALIGNED -> cx + 0.42f * r
            SeamMode.NEAREST -> cx + (0.42f + nearest[i % nearest.size]) * r
            SeamMode.RANDOM -> cx + (((i * 7919 + 13) % 97) / 97f * 1.7f - 0.85f) * r
            SeamMode.BACK -> null
        }
        for (i in 0 until n) {
            if (i > done) break
            val yb = bottom - i * bandH
            val yt = yb - bandH
            val width = if (i < done) 2 * r else 2 * r * frac
            drawRoundRect(brush, Offset(cx - r, yt + 0.5f * d), Size(width, bandH - d), CornerRadius(bandH / 2))
            // Scarf selalu diperlihatkan dari depan agar bentuk sambungan miringnya terlihat.
            val sx = seamX(i) ?: if (v.scarf) cx + 0.42f * r else null
            if (sx != null && (i < done || cx - r + width > sx)) {
                if (v.scarf) {
                    drawLine(Amber.copy(alpha = 0.9f), Offset(sx - 0.3f * r, yb - d), Offset(sx + 0.3f * r, yt + d), 2 * d, StrokeCap.Round)
                } else {
                    drawCircle(Amber, bandH * 0.34f, Offset(sx, yt + bandH / 2))
                }
            }
            if (i == done) nozzle(Offset(cx - r + width, yt), 0.8f)
        }
        // Tampak atas: posisi seam pada putaran luar dan dalam.
        val ir = 30 * d
        val ic = Offset(size.width * 0.78f, pad + 18 * d + ir)
        drawCircle(Cyan, ir, ic, style = Stroke(4 * d))
        drawCircle(Cyan.copy(alpha = 0.45f), ir - 7 * d, ic, style = Stroke(3 * d))
        drawCircle(Cyan.copy(alpha = 0.3f), ir - 13 * d, ic, style = Stroke(3 * d))
        val base = when (v.mode) {
            SeamMode.ALIGNED -> 35f
            SeamMode.BACK -> -90f
            SeamMode.NEAREST -> listOf(35f, 60f, 10f)[(t * 6).toInt() % 3]
            SeamMode.RANDOM -> ((t * 8).toInt() * 137f) % 360f
        }
        fun at(radius: Float, deg: Float) = Offset(ic.x + radius * cos(deg * PI.toFloat() / 180f), ic.y + radius * sin(deg * PI.toFloat() / 180f))
        drawCircle(Amber, 4.5f * d, at(ir, base))
        val innerShift = if (v.staggered) 28f else 0f
        drawCircle(Mint, 3.5f * d, at(ir - 7 * d, base + innerShift))
        drawCircle(Mint, 3.5f * d, at(ir - 13 * d, base + 2 * innerShift))
        text("belakang", ic.x, ic.y - ir - 15 * d, TextLow, 10.sp, Align.Center)
        text("depan", ic.x, ic.y + ir + 3 * d, TextLow, 10.sp, Align.Center)
        val label = if (v.scarf) "Scarf seam" else "Seam: ${v.mode.label}"
        text(label, ic.x, ic.y + ir + 20 * d, Amber, 13.sp, Align.Center, bold = true)
        if (v.staggered) text("seam dalam digeser", ic.x, ic.y + ir + 37 * d, Mint, 10.sp, Align.Center)
    }

    private fun DrawScope.walls(t: Float, v: Visual.Walls) {
        val d = density
        val s = min(size.height - 2 * pad, size.width * 0.46f)
        val left = pad
        val top = (size.height - s) / 2
        val c = v.count.coerceIn(1, 6)
        val lw = s * 0.055f
        val corner = s * 0.16f
        fun loop(i: Int): Path {
            val inset = lw * (0.5f + i)
            return Path().apply {
                addRoundRect(RoundRect(left + inset, top + inset, left + s - inset, top + s - inset, CornerRadius(max(0f, corner - inset))))
            }
        }
        val wallOrder = when (v.order) {
            WallOrder.INNER_OUTER -> (c - 1 downTo 0).toList()
            WallOrder.OUTER_INNER -> (0 until c).toList()
            WallOrder.INNER_OUTER_INNER -> if (c >= 3) listOf(1, 0) + (2 until c) else (c - 1 downTo 0).toList()
        }
        val steps = if (v.infillFirst) listOf(-1) + wallOrder else wallOrder + listOf(-1)
        val p = t * steps.size
        val cur = floor(p).toInt()
        val frac = p - cur
        for (i in 0 until c) drawPath(loop(i), Navy700, style = Stroke(lw * 0.9f))
        val inner = lw * c
        steps.forEachIndexed { si, step ->
            if (si > cur) return@forEachIndexed
            val amount = if (si < cur) 1f else frac
            if (step < 0) {
                clipRect(left + inner, top + inner, left + s - inner, top + s - inner) {
                    val gap = 10 * d
                    val count = ((2 * s) / gap).toInt()
                    for (k in 0 until (count * amount).toInt()) {
                        val o = k * gap
                        drawLine(Cyan.copy(alpha = 0.45f), Offset(left + o, top), Offset(left + o - s, top + s), lw * 0.45f)
                    }
                }
            } else {
                val pm = PathMeasure()
                pm.setPath(loop(step), false)
                val seg = Path()
                pm.getSegment(0f, pm.length * amount, seg, true)
                drawPath(seg, if (step == 0) Amber else Cyan, style = Stroke(lw * 0.9f, cap = StrokeCap.Round))
                if (si == cur) drawCircle(TextHigh, 3.5f * d, pm.getPosition(pm.length * amount))
            }
        }
        val x = left + s + 16 * d
        text("Wall loops: $c", x, pad, TextMid)
        text(v.order.label, x, pad + 14 * d, Cyan, 14.sp, bold = true)
        steps.forEachIndexed { si, step ->
            val name = when {
                step < 0 -> "Infill"
                step == 0 -> "Outer wall"
                else -> "Inner wall $step"
            }
            val color = when {
                si == cur -> TextHigh
                si < cur -> if (step == 0) Amber else Cyan
                else -> TextLow
            }
            if (pad + 40 * d + si * 15 * d < size.height - pad) text("${si + 1}. $name", x, pad + 38 * d + si * 15 * d, color, 11.sp, bold = si == cur)
        }
    }

    private fun DrawScope.wallGen(t: Float, v: Visual.WallGen) {
        val d = density
        val pw = (size.width - 3 * pad) / 2
        val ph = size.height - 2 * pad - 34 * d
        val y0 = pad + 18 * d
        listOf(false, true).forEachIndexed { i, arachne ->
            val x0 = pad + i * (pw + pad)
            val selected = arachne == v.arachne
            drawRoundRect(if (selected) Amber else Navy600, Offset(x0, y0), Size(pw, ph), CornerRadius(10 * d), style = Stroke(if (selected) 2 * d else d))
            text((if (selected) "✓ " else "") + if (arachne) "Arachne" else "Classic", x0 + 4 * d, pad - 2 * d, if (selected) Amber else TextLow, 12.sp, bold = selected)
            val xa = x0 + 10 * d
            val xb = x0 + pw - 10 * d
            val cy = y0 + ph / 2
            fun hh(x: Float) = ph * 0.38f + (ph * 0.04f - ph * 0.38f) * ((x - xa) / (xb - xa))
            val wedge = Path().apply {
                moveTo(xa, cy - hh(xa)); lineTo(xb, cy - hh(xb)); lineTo(xb, cy + hh(xb)); lineTo(xa, cy + hh(xa)); close()
            }
            drawPath(wedge, Navy800)
            val lw = ph * 0.14f
            val xr = xa + (xb - xa) * t
            val step = 2.5f * d
            var x = xa
            while (x < xr) {
                val h = hh(x)
                if (arachne) {
                    val k = (2 * h / lw).roundToInt().coerceIn(1, 4)
                    val wEach = 2 * h / k
                    for (j in 0 until k) {
                        val yy = cy - h + wEach * (j + 0.5f)
                        drawLine(Cyan.copy(alpha = 0.85f), Offset(x, yy), Offset(x + step, yy), wEach * 0.86f)
                    }
                } else {
                    var filled = 0f
                    for (j in 0 until 2) {
                        val off = lw * (0.5f + j)
                        if (h - off >= lw * 0.5f) {
                            drawLine(Cyan.copy(alpha = 0.85f), Offset(x, cy - h + off), Offset(x + step, cy - h + off), lw * 0.86f)
                            drawLine(Cyan.copy(alpha = 0.85f), Offset(x, cy + h - off), Offset(x + step, cy + h - off), lw * 0.86f)
                            filled = off + lw * 0.5f
                        }
                    }
                    val gap = h - filled
                    if (gap > lw * 0.15f) drawLine(Coral.copy(alpha = 0.7f), Offset(x, cy - gap + d), Offset(x, cy + gap - d), d)
                }
                x += step
            }
        }
        text("Garis merah = celah yang harus diisi gap fill (Classic)", pad, y0 + ph + 3 * d, TextLow, 10.sp)
    }

    // ---------- Strength ----------

    private fun DrawScope.shells(t: Float, v: Visual.Shells) {
        val d = density
        val top = v.top.coerceIn(0, 10)
        val bottomN = v.bottom.coerceIn(1, 10)
        val mid = max(4, 14 - top - bottomN)
        val n = top + bottomN + mid
        val x0 = pad + 4 * d
        val w = size.width * 0.5f
        val yTop = pad + 2 * d
        val yBot = size.height - pad - 6 * d
        bed(yBot, pad, x0 + w + 6 * d)
        val bandH = (yBot - yTop) / n
        val ww = w * 0.07f
        val progress = t * n
        val done = floor(progress).toInt()
        val frac = progress - done
        for (i in 0 until n) {
            if (i > done) break
            val yb = yBot - i * bandH
            val yt = yb - bandH
            val width = if (i < done) w else w * frac
            when {
                i < bottomN -> drawRect(Cyan.copy(alpha = 0.85f), Offset(x0, yt + 0.5f * d), Size(width, bandH - d))
                i >= n - top -> drawRect(Amber.copy(alpha = 0.85f), Offset(x0, yt + 0.5f * d), Size(width, bandH - d))
                else -> {
                    drawRect(Cyan.copy(alpha = 0.85f), Offset(x0, yt + 0.5f * d), Size(min(ww, width), bandH - d))
                    if (width > w - ww) drawRect(Cyan.copy(alpha = 0.85f), Offset(x0 + w - ww, yt + 0.5f * d), Size(width - (w - ww), bandH - d))
                    clipRect(x0 + ww, yt, x0 + min(width, w - ww), yb) {
                        val gap = 16 * d
                        var xx = x0 + ww - bandH
                        val dir = if (i % 2 == 0) 1f else -1f
                        while (xx < x0 + w) {
                            drawLine(Cyan.copy(alpha = 0.45f), Offset(xx, yb), Offset(xx + dir * bandH, yt), 1.6f * d)
                            xx += gap
                        }
                    }
                }
            }
        }
        val bx = x0 + w + 12 * d
        if (top > 0) bracket(bx, yBot - n * bandH, yBot - (n - top) * bandH, Amber)
        bracket(bx, yBot - bottomN * bandH, yBot, Cyan)
        val x = bx + 14 * d
        text("Top shell layers", x, pad, TextMid)
        text(if (top > 0) "$top" else "0 (vase)", x, pad + 13 * d, Amber, 17.sp, bold = true)
        text("Sparse infill", x, size.height / 2 - 8 * d, TextLow)
        text("Bottom shell layers", x, size.height - pad - 42 * d, TextMid)
        text("$bottomN", x, size.height - pad - 29 * d, Cyan, 17.sp, bold = true)
    }

    private fun DrawScope.infill(t: Float, pattern: InfillPattern, density: Int) {
        val d = this.density
        val s = min(size.height - 2 * pad, size.width * 0.5f)
        val left = pad
        val top = (size.height - s) / 2
        drawRoundRect(Navy800, Offset(left, top), Size(s, s), CornerRadius(8 * d))
        val wall = 5 * d
        drawRoundRect(Cyan, Offset(left + wall / 2, top + wall / 2), Size(s - wall, s - wall), CornerRadius(7 * d), style = Stroke(wall * 0.8f))
        val inL = left + wall * 1.4f
        val inT = top + wall * 1.4f
        val inS = s - wall * 2.8f
        val map: (Offset) -> Offset = { o -> Offset(inL + o.x * inS, inT + o.y * inS) }
        val lw = max(1.4f * d, PatternSamples.LINE * inS * 0.95f)
        val morph = PatternSamples.morphs(pattern)
        val layer = if (t < 0.5f) 0 else 1
        clipRect(inL, inT, inL + inS, inT + inS) {
            if (morph) {
                polylines(PatternSamples.pathsCached(pattern, density, t), map, Cyan.copy(alpha = 0.92f), lw)
            } else {
                val lines = PatternSamples.paths(pattern, density, layer * 0.5f)
                polylines(lines, map, Cyan.copy(alpha = 0.28f), lw)
                tracedPolylines(lines, map, (t * 2f) % 1f, Cyan, lw)?.let { drawCircle(Amber, max(3 * d, lw), it) }
            }
        }
        val layerText = if (morph) "berubah tiap layer (3D)" else "layer ${layer + 1} dari 2"
        if (morph) {
            val bx = left + s + 8 * d
            drawLine(Navy600, Offset(bx, top + s), Offset(bx, top), 3 * d, StrokeCap.Round)
            drawCircle(Amber, 4 * d, Offset(bx, top + s - s * t))
        }
        val x = left + s + 20 * d
        text(pattern.label, x, pad, Cyan, 15.sp, bold = true)
        text(if (density >= 100) "Solid 100%" else "Density $density%", x, pad + 20 * d, TextHigh, 12.sp)
        text("Kekuatan", x, pad + 44 * d, TextMid, 10.sp)
        ratingDots(x, pad + 58 * d, pattern.strength, Mint)
        text("Kecepatan", x, pad + 72 * d, TextMid, 10.sp)
        ratingDots(x, pad + 86 * d, pattern.speed, Amber)
        text(layerText, x, pad + 102 * d, TextLow, 10.sp)
    }

    // ---------- Speed ----------

    private fun DrawScope.speed(t: Float, mmPerSec: Int) {
        val d = density
        val y = size.height * 0.62f
        val x0 = pad + 10 * d
        val x1 = size.width * 0.55f
        bed(y + 3 * d, x0 - 6 * d, x1 + 6 * d)
        val passes = (mmPerSec / 40f).roundToInt().coerceIn(1, 15)
        val phase = t * passes
        val pass = floor(phase).toInt()
        val local = phase - pass
        val forward = pass % 2 == 0
        val pos = if (forward) x0 + (x1 - x0) * local else x1 - (x1 - x0) * local
        if (pass > 0) drawLine(Cyan.copy(alpha = 0.3f), Offset(x0, y), Offset(x1, y), 5 * d, StrokeCap.Round)
        drawLine(Cyan, Offset(if (forward) x0 else x1, y), Offset(pos, y), 5 * d, StrokeCap.Round)
        val streak = (mmPerSec / 600f).coerceIn(0.05f, 1f) * 40 * d
        val dir = if (forward) -1f else 1f
        for (g in 1..3) {
            drawLine(TextHigh.copy(alpha = 0.22f / g), Offset(pos + dir * streak * g / 3f, y - 22 * d), Offset(pos + dir * streak * g / 3f, y - 6 * d), 2 * d)
        }
        nozzle(Offset(pos, y - 3 * d))
        val r = min(size.width * 0.16f, size.height * 0.36f)
        val g = Offset(size.width * 0.79f, size.height * 0.56f)
        val frac = (mmPerSec / K2Pro.MAX_SPEED.toFloat()).coerceIn(0f, 1f)
        val stroke = Stroke(8 * d, cap = StrokeCap.Round)
        drawArc(Navy600, 180f, 180f, false, Offset(g.x - r, g.y - r), Size(2 * r, 2 * r), style = stroke)
        val color = when {
            frac > 0.66f -> Coral
            frac > 0.33f -> Amber
            else -> Mint
        }
        drawArc(color, 180f, 180f * frac, false, Offset(g.x - r, g.y - r), Size(2 * r, 2 * r), style = stroke)
        val a = PI.toFloat() * (1f + frac)
        drawLine(TextHigh, g, Offset(g.x + cos(a) * (r - 14 * d), g.y + sin(a) * (r - 14 * d)), 2.5f * d, StrokeCap.Round)
        drawCircle(TextHigh, 4 * d, g)
        text("$mmPerSec mm/s", g.x, g.y + 8 * d, color, 16.sp, Align.Center, bold = true)
        text("0", g.x - r, g.y + 8 * d, TextLow, 10.sp, Align.Center)
        text("${K2Pro.MAX_SPEED}", g.x + r, g.y + 8 * d, TextLow, 10.sp, Align.Center)
        text("maks K2 Pro", g.x, g.y + 28 * d, TextLow, 10.sp, Align.Center)
    }

    private fun DrawScope.acceleration(t: Float, v: Visual.Acceleration) {
        val d = density
        val mmPerSec2 = v.mmPerSec2
        val a = max(100, mmPerSec2).toDouble()
        val decel = v.decelPercent.coerceIn(10, 100)
        val ad = a * decel / 100.0
        val length = 100.0
        var vt = 300.0
        var ramp = vt * vt / (2 * a)
        var rampDown = vt * vt / (2 * ad)
        if (ramp + rampDown > length) {
            vt = sqrt(2 * length * a * ad / (a + ad))
            ramp = vt * vt / (2 * a)
            rampDown = vt * vt / (2 * ad)
        }
        val gl = pad + 6 * d
        val gr = size.width - pad
        val gb = size.height - pad - 16 * d
        val gt = pad + 46 * d
        fun gx(sv: Double) = (gl + sv / length * (gr - gl)).toFloat()
        fun gy(v: Double) = (gb - v / 300.0 * (gb - gt)).toFloat()
        val curve = Path().apply {
            moveTo(gx(0.0), gy(0.0)); lineTo(gx(ramp), gy(vt)); lineTo(gx(length - rampDown), gy(vt)); lineTo(gx(length), gy(0.0))
        }
        val fill = Path().apply { addPath(curve); close() }
        drawPath(fill, Cyan.copy(alpha = 0.14f))
        drawPath(curve, Cyan, style = Stroke(2.5f * d, join = StrokeJoin.Round))
        drawLine(Navy600, Offset(gl, gb), Offset(gr, gb), 1.5f * d)
        val tAcc = vt / a
        val tDec = vt / ad
        val tCruise = (length - ramp - rampDown) / vt
        val total = tAcc + tCruise + tDec
        val tau = t * total
        val (sPos, vel) = when {
            tau < tAcc -> 0.5 * a * tau * tau to a * tau
            tau < tAcc + tCruise -> ramp + vt * (tau - tAcc) to vt
            else -> {
                val t2 = (tau - tAcc - tCruise).coerceAtMost(tDec)
                length - rampDown + vt * t2 - 0.5 * ad * t2 * t2 to (vt - ad * t2).coerceAtLeast(0.0)
            }
        }
        if (decel < 100) {
            // Bagian rem (lebih landai) ditandai: tekanan lelehan turun pelan sehingga pojok tetap terisi.
            drawLine(Amber, Offset(gx(length - rampDown), gy(vt)), Offset(gx(length), gy(0.0)), 3 * d, StrokeCap.Round)
        }
        drawCircle(Amber, 5 * d, Offset(gx(sPos), gy(vel)))
        val trackY = pad + 36 * d
        drawLine(Navy600, Offset(gl, trackY + 2 * d), Offset(gr, trackY + 2 * d), 2 * d)
        nozzle(Offset(gx(sPos), trackY), 0.55f)
        text("$mmPerSec2 mm/s²", gl, pad - 2 * d, Cyan, 15.sp, bold = true)
        text("kecepatan ${vel.roundToInt()} mm/s", gr, pad, TextMid, 11.sp, Align.End)
        val who = v.label?.let { "$it: " } ?: ""
        val reach = "${fmt((ramp * 10).roundToInt() / 10.0)} mm"
        val line = if (decel < 100) "$who$reach naik ke ${vt.roundToInt()} mm/s · rem $decel%: ${fmt((rampDown * 10).roundToInt() / 10.0)} mm"
        else "$who$reach untuk mencapai ${vt.roundToInt()} mm/s"
        text(line, gl, gb + 2 * d, if (decel < 100) Amber else TextLow, 10.sp)
    }

    private fun DrawScope.jerk(t: Float, mmPerSec: Int, corner: Boolean = false) {
        val d = density
        val x0 = pad + 10 * d
        val yb = size.height - pad - 16 * d
        val xc = size.width * 0.46f
        val yt = pad + 14 * d
        val path = Path().apply { moveTo(x0, yb); lineTo(xc, yb); lineTo(xc, yt) }
        drawPath(path, Navy700, style = Stroke(6 * d, join = StrokeJoin.Round))
        val vmax = if (corner) 60f else 200f
        val k = (mmPerSec / vmax).coerceIn(0.02f, 1f)
        val l1 = xc - x0
        val l2 = yb - yt
        fun s1(p: Float) = (p - (1 - k) * p * p / 2) / ((1 + k) / 2)
        fun s2(q: Float) = (k * q + (1 - k) * q * q / 2) / ((1 + k) / 2)
        val first = t < 0.5f
        val pos = if (first) Offset(x0 + l1 * s1(t * 2), yb) else Offset(xc, yb - l2 * s2(t * 2 - 1))
        drawLine(Cyan, Offset(x0, yb), if (first) pos else Offset(xc, yb), 4 * d, StrokeCap.Round)
        if (!first) {
            val amp = (mmPerSec / 20f).coerceIn(0.1f, 1.2f) * 5 * d
            val ripple = Path()
            var y = yb
            ripple.moveTo(xc, yb)
            while (y > pos.y) {
                val dist = yb - y
                ripple.lineTo(xc + amp * sin(dist / (3.5f * d)) * exp(-dist / (45 * d)), y)
                y -= 1.5f * d
            }
            drawPath(ripple, Cyan, style = Stroke(4 * d, cap = StrokeCap.Round))
        }
        drawCircle(Amber, 6 * d, pos)
        val vf = if (first) 1 - (1 - k) * t * 2 else k + (1 - k) * (t * 2 - 1)
        val bx = size.width * 0.58f
        val bw = size.width - pad - bx
        text(if (corner) "Belok $mmPerSec mm/s" else "Jerk $mmPerSec mm/s", bx, pad, Cyan, 15.sp, bold = true)
        text(if (corner) "pojok 90° dinding luar" else "kecepatan di sudut", bx, pad + 20 * d, TextMid, 10.sp)
        text("Kecepatan saat ini", bx, size.height * 0.5f, TextLow, 10.sp)
        drawRoundRect(Navy700, Offset(bx, size.height * 0.5f + 16 * d), Size(bw, 10 * d), CornerRadius(5 * d))
        drawRoundRect(Amber, Offset(bx, size.height * 0.5f + 16 * d), Size(bw * vf, 10 * d), CornerRadius(5 * d))
        text("${(vf * vmax).roundToInt()} mm/s", bx, size.height * 0.5f + 30 * d, TextHigh, 11.sp)
        text("gelombang = ringing", bx, size.height - pad - 14 * d, TextLow, 10.sp)
    }

    // ---------- Kecepatan per jenis garis ----------

    private val scenes = HashMap<SpeedLine, Pair<List<List<Offset>>, List<List<Offset>>>>()

    private fun square(i: Float) = listOf(Offset(i, i), Offset(1 - i, i), Offset(1 - i, 1 - i), Offset(i, 1 - i), Offset(i, i))

    /** Zig-zag [n] garis: horizontal (x0..x1, baris y0..y1) atau vertikal bila [vertical]. */
    private fun zig(x0: Float, x1: Float, y0: Float, y1: Float, n: Int, vertical: Boolean = false): List<Offset> {
        val out = ArrayList<Offset>(2 * n)
        for (k in 0 until n) {
            val c = y0 + (y1 - y0) * k / (n - 1).coerceAtLeast(1)
            val (a, b) = if (k % 2 == 0) x0 to x1 else x1 to x0
            if (vertical) {
                out += Offset(c, a); out += Offset(c, b)
            } else {
                out += Offset(a, c); out += Offset(b, c)
            }
        }
        return out
    }

    /** (latar, lintasan) dalam kotak satuan untuk tiap jenis garis, tampak atas. */
    private fun scene(line: SpeedLine): Pair<List<List<Offset>>, List<List<Offset>>> {
        val walls = listOf(square(0.06f), square(0.16f))
        return when (line) {
            SpeedLine.OUTER_WALL -> listOf(square(0.16f), square(0.26f)) to listOf(square(0.06f))
            SpeedLine.INNER_WALL -> listOf(square(0.06f), square(0.26f)) to listOf(square(0.16f))
            SpeedLine.SPARSE_INFILL -> walls to listOf(zig(0.24f, 0.76f, 0.26f, 0.74f, 5), zig(0.24f, 0.76f, 0.26f, 0.74f, 5, vertical = true))
            SpeedLine.SOLID_INFILL, SpeedLine.TOP_SURFACE -> walls to listOf(zig(0.23f, 0.77f, 0.25f, 0.75f, 10))
            SpeedLine.SUPPORT -> listOf(square(0.06f)) to listOf(zig(0.1f, 0.9f, 0.14f, 0.86f, 6, vertical = true))
            SpeedLine.SUPPORT_INTERFACE -> listOf(zig(0.1f, 0.9f, 0.14f, 0.86f, 6, vertical = true)) to listOf(zig(0.1f, 0.9f, 0.12f, 0.88f, 13))
            SpeedLine.FIRST_LAYER -> emptyList<List<Offset>>() to walls
            SpeedLine.FIRST_LAYER_INFILL -> walls to listOf(zig(0.24f, 0.76f, 0.26f, 0.74f, 8))
            SpeedLine.TRAVEL -> emptyList<List<Offset>>() to listOf(
                listOf(Offset(0.2f, 0.78f), Offset(0.8f, 0.22f), Offset(0.8f, 0.78f), Offset(0.2f, 0.22f), Offset(0.2f, 0.78f)),
            )
            SpeedLine.GENERIC -> emptyList<List<Offset>>() to listOf(listOf(Offset(0.1f, 0.5f), Offset(0.9f, 0.5f)))
        }
    }

    /**
     * Kecepatan satu jenis garis: kiri, nozzle menyusuri garis itu (tampak atas) secepat nilainya, jadi nilai yang
     * lebih tinggi langsung terlihat lebih cepat; kanan, nilai, batang terhadap batas K2, dan aliran mm³/s.
     */
    private fun DrawScope.speedLine(t: Float, v: Visual.Speed) {
        val d = density
        val line = v.line
        val (back, path) = scenes.getOrPut(line) { scene(line) }
        val s = min(size.height - 2 * pad, size.width * 0.4f)
        val left = pad
        val top = (size.height - s) / 2
        val first = line == SpeedLine.FIRST_LAYER || line == SpeedLine.FIRST_LAYER_INFILL
        drawRoundRect(if (first) BedColor else Navy800, Offset(left, top), Size(s, s), CornerRadius(8 * d))
        val map: (Offset) -> Offset = { o -> Offset(left + o.x * s, top + o.y * s) }
        val lw = s * if (first) 0.055f else 0.04f
        val color = when (line) {
            SpeedLine.OUTER_WALL, SpeedLine.INNER_WALL, SpeedLine.FIRST_LAYER -> Cyan
            SpeedLine.SPARSE_INFILL, SpeedLine.SOLID_INFILL, SpeedLine.FIRST_LAYER_INFILL -> Violet
            SpeedLine.TOP_SURFACE -> Amber
            SpeedLine.SUPPORT, SpeedLine.SUPPORT_INTERFACE -> SupportGray
            SpeedLine.TRAVEL, SpeedLine.GENERIC -> TextMid
        }
        val backColor = if (line == SpeedLine.SUPPORT_INTERFACE) SupportGray.copy(alpha = 0.35f) else Cyan.copy(alpha = 0.3f)
        polylines(back, map, backColor, lw)
        // Panjang lintasan yang ditempuh dalam satu putaran animasi sebanding dengan mm/s (600 mm/s ≈ 16 sisi kotak).
        val unit = path.sumOf { l -> (1 until l.size).sumOf { (l[it] - l[it - 1]).getDistance().toDouble() } }.toFloat()
        val laps = max(0.3f, v.mmPerSec / K2Pro.MAX_SPEED.toFloat() * 16f / unit)
        val f = (t * laps) % 1f
        val head = if (line == SpeedLine.TRAVEL) {
            for (c in listOf(Offset(0.2f, 0.22f), Offset(0.8f, 0.22f), Offset(0.8f, 0.78f), Offset(0.2f, 0.78f))) {
                val o = map(c - Offset(0.1f, 0.1f))
                drawRoundRect(Cyan.copy(alpha = 0.55f), o, Size(0.2f * s, 0.2f * s), CornerRadius(3 * d))
            }
            val dash = PathEffect.dashPathEffect(floatArrayOf(5 * d, 4 * d))
            val ghost = Path().apply { path[0].forEachIndexed { i, o -> val p = map(o); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
            drawPath(ghost, TextLow, style = Stroke(1.5f * d, pathEffect = dash))
            tracedPolylines(path, map, f, Color.Transparent, 1f)
        } else {
            polylines(path, map, color.copy(alpha = 0.18f), lw)
            tracedPolylines(path, map, f, color, lw)
        }
        head?.let {
            drawCircle(Amber, max(3.5f * d, lw * 0.9f), it)
            drawCircle(Navy950, max(1.2f * d, lw * 0.3f), it)
        }
        // --- kanan: nilai
        val x = left + s + 14 * d
        val x1 = size.width - pad
        val frac = (v.mmPerSec / K2Pro.MAX_SPEED.toFloat()).coerceIn(0f, 1f)
        val tone = when {
            frac > 0.66f -> Coral
            frac > 0.33f -> Amber
            else -> Mint
        }
        text(line.label.replaceFirstChar { it.uppercase() }, x, pad - 2 * d, TextMid, 11.sp)
        text("${v.mmPerSec} mm/s", x, pad + 13 * d, tone, 17.sp, bold = true)
        val by = pad + 40 * d
        drawRoundRect(Navy700, Offset(x, by), Size(x1 - x, 8 * d), CornerRadius(4 * d))
        drawRoundRect(tone, Offset(x, by), Size((x1 - x) * frac, 8 * d), CornerRadius(4 * d))
        text("maks ${K2Pro.MAX_SPEED}", x1, by + 10 * d, TextLow, 9.sp, Align.End)
        var y = by + 12 * d
        if (line == SpeedLine.TRAVEL) {
            text("tanpa ekstrusi: makin cepat, makin sedikit netes", x, y, TextLow, 10.sp)
        } else {
            v.requested?.takeIf { it > v.mmPerSec }?.let {
                text("pilihan $it → nyata ${v.mmPerSec} (batas aliran)", x, y, Coral, 10.sp)
                y += 14 * d
            }
            v.flow?.let { text("aliran ${fmt((it * 10).roundToInt() / 10.0)} mm³/s", x, y, TextLow, 10.sp) }
        }
    }

    // ---------- Waktu layer minimum ----------

    /**
     * Bagian kecil (mis. huruf) dicetak berlapis: bila layer selesai sebelum sempat dingin, layer di bawahnya masih panas
     * (merah) dan melebar. Waktu layer minimum memperlambat layer itu sehingga sempat dingin (biru).
     */
    private fun DrawScope.layerTime(t: Float, v: Visual.LayerTime) {
        val d = density
        val natural = 3f
        val layerSec = if (v.seconds > 0) max(natural, v.seconds.toFloat()) else natural
        val cool = max(1, v.coolSeconds).toFloat()
        val hot = (1f - layerSec / cool).coerceIn(0f, 1f)
        val bedY = size.height - pad - 6 * d
        val x0 = pad + 14 * d
        val tw = size.width * 0.22f
        bed(bedY, pad, x0 + tw + 34 * d)
        val n = 7
        val lh = (bedY - pad - 34 * d) / (n + 1)
        for (i in 0 until n) {
            var heat = hot
            repeat(n - 1 - i) { heat *= hot }
            val bulge = heat * 5 * d
            val y = bedY - (i + 1) * lh
            val wob = sin(i * 1.7f + t * 6.283f) * heat * 2.5f * d
            drawRoundRect(lerp(Cyan, Coral, heat), Offset(x0 - bulge + wob, y + 0.5f * d), Size(tw + 2 * bulge, lh - 1f * d), CornerRadius(lh / 2))
        }
        val sweeps = (8f / layerSec).roundToInt().coerceIn(1, 3)
        val phase = t * sweeps
        val p = phase % 1f
        val forward = phase.toInt() % 2 == 0
        val yTop = bedY - (n + 1) * lh
        val xs = if (forward) x0 + tw * p else x0 + tw * (1 - p)
        val bead = lerp(Amber, Coral, hot)
        drawLine(bead, Offset(if (forward) x0 else x0 + tw, yTop + lh / 2), Offset(xs, yTop + lh / 2), lh - 1f * d, StrokeCap.Round)
        nozzle(Offset(xs, yTop), 0.7f)
        // Aliran udara kipas ke arah model.
        repeat(3) { k ->
            val q = (t * 2f + k / 3f) % 1f
            val ax = x0 + tw + 30 * d - q * 22 * d
            val ay = yTop + lh * (1.5f + k)
            drawLine(Cyan.copy(alpha = 0.5f * (1 - q)), Offset(ax, ay), Offset(ax + 8 * d, ay), 1.5f * d, StrokeCap.Round)
        }
        val x = x0 + tw + 44 * d
        text("Waktu layer minimum", x, pad - 2 * d, TextMid, 10.sp)
        text(if (v.seconds == 0) "Mati" else "${v.seconds} s", x, pad + 11 * d, Cyan, 16.sp, bold = true)
        text("layer kecil ±${natural.roundToInt()} s → dicetak ${fmt((layerSec * 10).roundToInt() / 10.0)} s", x, pad + 35 * d, TextHigh, 10.sp)
        text("perlu ±${cool.roundToInt()} s agar dingin", x, pad + 49 * d, TextLow, 10.sp)
        val bx1 = size.width - pad
        val by = pad + 66 * d
        drawRoundRect(Navy700, Offset(x, by), Size(bx1 - x, 8 * d), CornerRadius(4 * d))
        drawRoundRect(lerp(Cyan, Coral, hot), Offset(x, by), Size((bx1 - x) * max(0.06f, hot), 8 * d), CornerRadius(4 * d))
        if (hot > 0.35f) {
            text("masih panas: meleleh, tepi tidak rapi", x, by + 12 * d, Coral, 10.sp)
        } else {
            text("sempat dingin: tepi tajam & rapi", x, by + 12 * d, Mint, 10.sp)
        }
    }

    // ---------- Sambungan isian ke dinding ----------

    /** Tampak atas diperbesar: garis isian zig-zag yang ujungnya masuk ke dinding dalam sejauh [percent] % lebar garis. */
    private fun DrawScope.wallOverlap(t: Float, percent: Int) {
        val d = density
        val w = size.width * 0.56f
        val bw = min((size.height - 2 * pad) / 6.4f, 16 * d)
        val outerX = pad + bw / 2
        val innerX = outerX + bw * 0.92f
        val edge = innerX + bw / 2
        val end = edge - percent / 100f * bw
        val top = pad + bw * 0.5f
        val rows = 5
        val pts = ArrayList<Offset>()
        for (k in 0 until rows) {
            val y = top + k * bw * 1.05f
            if (k % 2 == 0) {
                pts += Offset(w, y); pts += Offset(end, y)
            } else {
                pts += Offset(end, y); pts += Offset(w, y)
            }
        }
        val yb = top + (rows - 1) * bw * 1.05f
        clipRect(pad, pad, w, size.height - pad) {
            // Dua dinding (luar redup, dalam terang) dengan batas dalam dinding ditandai garis putus-putus.
            drawLine(Cyan.copy(alpha = 0.55f), Offset(outerX, pad), Offset(outerX, size.height - pad), bw * 0.9f, StrokeCap.Butt)
            drawLine(Cyan, Offset(innerX, pad), Offset(innerX, size.height - pad), bw * 0.9f, StrokeCap.Butt)
            val bead = bw * 0.86f
            val gap = ((20 - percent) / 10f).coerceIn(0f, 1f)
            val ghost = Path().apply { pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(ghost, Violet.copy(alpha = 0.18f), style = Stroke(bead, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val head = tracedPolylines(listOf(pts.map { Offset(it.x / size.width, it.y / size.height) }), { o -> Offset(o.x * size.width, o.y * size.height) }, t, Violet, bead)
            // Bagian isian yang masuk ke dinding disorot hijau: makin besar overlap, makin lebar.
            val inside = end - bead / 2
            if (edge > inside) drawRect(Mint.copy(alpha = 0.45f), Offset(inside, top - bead / 2), Size(edge - inside, yb - top + bead))
            drawLine(Color.White.copy(alpha = 0.7f), Offset(edge, pad), Offset(edge, size.height - pad), 1.2f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * d, 3 * d)))
            head?.let { drawCircle(Amber, bw * 0.3f, it) }
            if (gap > 0f) {
                // Rongga kecil di antara ujung garis isian dan dinding bila ujungnya kurang masuk.
                for (k in 0 until rows - 1) {
                    val y = top + (k + 0.5f) * bw * 1.05f
                    val r = gap * bw * 0.24f
                    drawCircle(Coral, r, Offset(edge + r * 0.4f, y))
                }
            }
            if (percent > 35) {
                val bump = ((percent - 35) / 15f).coerceIn(0f, 1f) * bw * 0.3f
                for (k in 0 until rows) drawCircle(Amber.copy(alpha = 0.8f), bump, Offset(innerX - bw * 0.2f, top + k * bw * 1.05f))
            }
        }
        val x = w + 12 * d
        text("Infill/Wall overlap", x, pad - 2 * d, TextMid, 10.sp)
        text("$percent%", x, pad + 11 * d, Cyan, 16.sp, bold = true)
        text("ujung isian masuk", x, pad + 35 * d, TextHigh, 10.sp)
        text("${fmt((percent / 100.0 * 0.45 * 100).roundToInt() / 100.0)} mm ke dinding", x, pad + 49 * d, TextHigh, 10.sp)
        when {
            percent < 20 -> text("ada celah kecil", x, pad + 67 * d, Coral, 10.sp)
            percent > 40 -> text("tepi atas bisa menebal", x, pad + 67 * d, Amber, 10.sp)
            else -> text("menyatu tanpa celah", x, pad + 67 * d, Mint, 10.sp)
        }
    }

    // ---------- Suhu, kipas, retraksi, aliran ----------

    private fun DrawScope.temperature(t: Float, v: Visual.Temperature) {
        val d = density
        val max = when (v.target) {
            HeatTarget.NOZZLE -> K2Pro.MAX_NOZZLE_TEMP
            HeatTarget.BED -> K2Pro.MAX_BED_TEMP
            HeatTarget.CHAMBER -> K2Pro.MAX_CHAMBER_TEMP
        }
        val frac = (v.celsius / max.toFloat()).coerceIn(0f, 1f)
        val tx = pad + 14 * d
        val tTop = pad + 6 * d
        val tBot = size.height - pad - 24 * d
        drawRoundRect(Navy700, Offset(tx - 6 * d, tTop), Size(12 * d, tBot - tTop + 8 * d), CornerRadius(6 * d))
        val fillTop = tBot - (tBot - tTop) * frac
        drawRoundRect(Coral, Offset(tx - 3.5f * d, fillTop), Size(7 * d, tBot - fillTop + 8 * d), CornerRadius(3.5f * d))
        drawCircle(Coral, 11 * d, Offset(tx, tBot + 10 * d))
        text("$max", tx + 10 * d, tTop - 4 * d, TextLow, 9.sp)
        val sx = size.width * 0.38f
        val pulse = 0.5f + 0.5f * sin(t * 2f * PI.toFloat() * 2f)
        when (v.target) {
            HeatTarget.NOZZLE -> {
                val tip = Offset(sx, size.height * 0.68f)
                drawCircle(Coral.copy(alpha = (0.18f + 0.2f * pulse) * (0.3f + frac)), 26 * d, tip)
                nozzle(tip, 1.5f)
                drawCircle(Amber, 3.5f * d, Offset(tip.x, tip.y + 4 * d + 6 * d * ((t * 2) % 1f)))
                heatWaves(sx + 30 * d, tip.y - 10 * d, 50 * d, t, 0.25f + 0.5f * frac)
            }
            HeatTarget.BED -> {
                val by = size.height - pad - 20 * d
                val plate = Brush.verticalGradient(listOf(Coral.copy(alpha = 0.25f + 0.6f * frac), BedColor), by, by + 12 * d)
                drawRoundRect(plate, Offset(sx - 60 * d, by), Size(130 * d, 12 * d), CornerRadius(3 * d))
                drawRect(Cyan.copy(alpha = 0.8f), Offset(sx - 10 * d, by - 30 * d), Size(36 * d, 30 * d))
                heatWaves(sx - 50 * d, by - 4 * d, 50 * d, t, 0.2f + 0.5f * frac)
                heatWaves(sx + 36 * d, by - 4 * d, 50 * d, t, 0.2f + 0.5f * frac, count = 2)
            }
            HeatTarget.CHAMBER -> {
                val bx0 = sx - 60 * d
                val bw = 130 * d
                val by0 = pad + 6 * d
                val bh = size.height - 2 * pad - 12 * d
                drawRoundRect(Navy600, Offset(bx0, by0), Size(bw, bh), CornerRadius(8 * d), style = Stroke(2 * d))
                val heater = Path()
                var yy = by0 + 16 * d
                var flip = false
                heater.moveTo(bx0 + 6 * d, yy)
                while (yy < by0 + bh - 16 * d) {
                    yy += 6 * d
                    heater.lineTo(bx0 + if (flip) 6 * d else 14 * d, yy)
                    flip = !flip
                }
                drawPath(heater, Coral.copy(alpha = if (v.celsius > K2Pro.CHAMBER_FAN_ONLY_MAX) 0.9f else 0.25f), style = Stroke(2 * d))
                drawRect(Cyan.copy(alpha = 0.8f), Offset(bx0 + bw / 2 - 14 * d, by0 + bh - 34 * d), Size(28 * d, 30 * d))
                val c = Offset(bx0 + bw / 2, by0 + bh * 0.4f)
                repeat(3) { k ->
                    drawArc(Amber.copy(alpha = 0.2f + 0.6f * frac), t * 360f + k * 120f, 70f, false,
                        Offset(c.x - 30 * d, c.y - 22 * d), Size(60 * d, 44 * d), style = Stroke(2.5f * d, cap = StrokeCap.Round))
                }
            }
        }
        val x = size.width - pad
        text("${v.celsius} °C", x, pad, Coral, 20.sp, Align.End, bold = true)
        text("maks $max °C", x, pad + 28 * d, TextLow, 10.sp, Align.End)
        val label = when (v.target) {
            HeatTarget.NOZZLE -> "Nozzle"
            HeatTarget.BED -> "Bed"
            HeatTarget.CHAMBER -> if (v.celsius > K2Pro.CHAMBER_FAN_ONLY_MAX) "Chamber · heater" else "Chamber · fan mode"
        }
        text(label, x, pad + 44 * d, TextMid, 11.sp, Align.End)
    }

    private fun DrawScope.fan(t: Float, v: Visual.Fan) {
        val d = density
        val pct = v.percent.coerceIn(0, 100)
        val turns = ((pct / 25f).roundToInt() * 2).coerceAtLeast(0)
        val angle = t * 360f * turns
        val flowAlpha = 0.15f + 0.65f * pct / 100f
        val lines = if (pct == 0) 0 else 1 + pct / 25
        val dashLen = 18 * d
        val dash = PathEffect.dashPathEffect(floatArrayOf(10 * d, 8 * d), -(t * dashLen * max(1, turns)))
        val bedY = size.height - pad - 6 * d
        when (v.kind) {
            FanKind.EXHAUST -> {
                val bx0 = pad
                val bw = size.width * 0.56f
                val by0 = pad + 4 * d
                drawRoundRect(Navy600, Offset(bx0, by0), Size(bw, bedY - by0), CornerRadius(8 * d), style = Stroke(2 * d))
                drawRect(Cyan.copy(alpha = 0.8f), Offset(bx0 + bw * 0.35f, bedY - 32 * d), Size(34 * d, 32 * d))
                val fc = Offset(bx0 + bw - 22 * d, by0 + 22 * d)
                fanRotor(fc, 16 * d, angle)
                repeat(lines) { k ->
                    val yy = fc.y - 10 * d + k * 6 * d
                    drawLine(Cyan.copy(alpha = flowAlpha), Offset(fc.x + 18 * d, yy), Offset(size.width * 0.72f, yy), 2 * d, pathEffect = dash)
                }
                if (pct > 0) repeat(5) { k ->
                    val p = (t * max(1, turns) / 2f + k / 5f) % 1f
                    val start = Offset(bx0 + bw * 0.45f, bedY - 40 * d)
                    drawCircle(Coral.copy(alpha = 0.6f), 2.5f * d, start + (fc - start) * p)
                }
            }
            FanKind.AUX -> {
                val fc = Offset(pad + 26 * d, size.height * 0.48f)
                drawRect(Navy700, Offset(pad, pad), Size(8 * d, bedY - pad))
                fanRotor(fc, 24 * d, angle)
                bed(bedY, pad + 8 * d, size.width * 0.66f)
                val part = Offset(size.width * 0.44f, bedY)
                drawRect(lerp(Coral, Cyan, pct / 100f), Offset(part.x, part.y - 40 * d), Size(40 * d, 40 * d))
                repeat(lines) { k ->
                    val yy = fc.y - 16 * d + k * 9 * d
                    drawLine(Cyan.copy(alpha = flowAlpha), Offset(fc.x + 26 * d, yy), Offset(part.x - 4 * d, yy), 2 * d, pathEffect = dash)
                }
            }
            FanKind.PART, FanKind.OVERHANG -> {
                bed(bedY, pad, size.width * 0.66f)
                val px = size.width * 0.3f
                val pw = 46 * d
                val ph = 50 * d
                val cool = lerp(Coral, Cyan, pct / 100f)
                if (v.kind == FanKind.OVERHANG) {
                    drawRect(Cyan.copy(alpha = 0.6f), Offset(px, bedY - ph), Size(pw, ph))
                    val shelf = Path().apply {
                        moveTo(px + pw, bedY - ph); lineTo(px + pw + 38 * d, bedY - ph); lineTo(px + pw + 38 * d, bedY - ph + 8 * d)
                        lineTo(px + pw, bedY - ph + 26 * d); close()
                    }
                    drawPath(shelf, cool)
                } else {
                    drawRect(Cyan.copy(alpha = 0.6f), Offset(px, bedY - ph), Size(pw, ph))
                    drawRect(cool, Offset(px, bedY - ph - 6 * d), Size(pw, 6 * d))
                }
                val tip = Offset(px + pw * 0.5f, bedY - ph - 8 * d)
                nozzle(tip)
                val fc = Offset(tip.x - 46 * d, tip.y - 22 * d)
                fanRotor(fc, 15 * d, angle)
                val target = if (v.kind == FanKind.OVERHANG) Offset(px + pw + 24 * d, bedY - ph + 10 * d) else Offset(tip.x + 6 * d, tip.y)
                repeat(lines) { k ->
                    val off = (k - lines / 2f) * 5 * d
                    drawLine(Cyan.copy(alpha = flowAlpha), Offset(fc.x + 12 * d, fc.y + off), Offset(target.x, target.y + off), 2 * d, pathEffect = dash)
                }
            }
        }
        val x = size.width - pad
        text("$pct%", x, pad, Cyan, 20.sp, Align.End, bold = true)
        val name = when (v.kind) {
            FanKind.PART -> "Part cooling fan"
            FanKind.AUX -> "Auxiliary fan"
            FanKind.OVERHANG -> "Overhang & bridge"
            FanKind.EXHAUST -> "Exhaust fan"
        }
        text(name, x, pad + 28 * d, TextMid, 11.sp, Align.End)
        val hint = when {
            pct == 0 -> "kipas mati"
            v.kind == FanKind.PART -> "lebih dingin = detail lebih tajam"
            v.kind == FanKind.AUX -> "angin samping untuk part besar"
            v.kind == FanKind.OVERHANG -> "bagian menggantung cepat beku"
            else -> "buang udara panas & asap"
        }
        text(hint, x, pad + 44 * d, TextLow, 10.sp, Align.End)
    }

    private fun DrawScope.retraction(t: Float, v: Visual.Retraction) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY)
        val islandH = 26 * d
        val aL = pad + 10 * d
        val aR = size.width * 0.34f
        val bL = size.width * 0.5f
        val bR = size.width * 0.68f
        val topY = bedY - islandH
        drawRect(Cyan.copy(alpha = 0.35f), Offset(aL, topY), Size(aR - aL, islandH))
        drawRect(Cyan.copy(alpha = 0.35f), Offset(bL, topY), Size(bR - bL, islandH))
        val hopPx = (v.zHop * 36 * d).toFloat()
        val retractPx = (v.length * 14 * d).toFloat()
        val wipeBack = if (v.wipe) 14 * d else 0f
        val startA = aL + 8 * d
        val endA = aR - 6 * d
        val startB = bL + 8 * d
        fun seg(a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
        val phase: Int
        val x: Float
        val lift: Float
        val pulled: Float
        when {
            t < 0.35f -> { phase = 0; x = startA + (endA - startA) * seg(0f, 0.35f); lift = 0f; pulled = 0f }
            t < 0.45f -> { phase = 1; val p = seg(0.35f, 0.45f); x = endA - wipeBack * p; lift = 0f; pulled = retractPx * p }
            t < 0.52f -> { phase = 2; x = endA - wipeBack; lift = hopPx * seg(0.45f, 0.52f); pulled = retractPx }
            t < 0.78f -> { phase = 3; x = endA - wipeBack + (startB - endA + wipeBack) * seg(0.52f, 0.78f); lift = hopPx; pulled = retractPx }
            t < 0.85f -> { phase = 4; x = startB; lift = hopPx * (1 - seg(0.78f, 0.85f)); pulled = retractPx * (1 - seg(0.78f, 0.85f)) }
            else -> { phase = 4; x = startB + (bR - 6 * d - startB) * seg(0.85f, 1f); lift = 0f; pulled = 0f }
        }
        val lineY = topY - 2 * d
        drawLine(Amber, Offset(startA, lineY), Offset(if (phase == 0) x else endA, lineY), 4 * d, StrokeCap.Round)
        if (t >= 0.85f) drawLine(Amber, Offset(startB, lineY), Offset(x, lineY), 4 * d, StrokeCap.Round)
        if (phase == 3) {
            drawLine(TextLow, Offset(endA - wipeBack, lineY - hopPx), Offset(x, lineY - hopPx), 1.5f * d,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * d, 4 * d)))
        }
        val tip = Offset(x, topY - 4 * d - lift)
        val scale = 1.3f
        val u = 6 * d * scale
        nozzle(tip, scale, alpha = 0.75f)
        val filTop = tip.y - 4.6f * u - 12 * d
        val filBottom = tip.y - 1.0f * u - pulled
        drawRect(Amber, Offset(tip.x - 2 * d, filTop), Size(4 * d, max(0f, filBottom - filTop)))
        if (pulled > 0) text("−${fmt(v.length)} mm", tip.x + 16 * d, tip.y - 4.6f * u, Amber, 10.sp)
        val steps = listOf("1 Cetak", "2 Retract" + if (v.wipe) " + wipe" else "", "3 Z hop", "4 Travel", "5 Turun & lanjut")
        steps.forEachIndexed { i, s ->
            text(s, pad, pad + i * 13 * d, if (i == phase) TextHigh else TextLow, 10.sp, bold = i == phase)
        }
        val rx = size.width - pad
        text("Retract ${fmt(v.length)} mm", rx, pad, Cyan, 12.sp, Align.End, bold = true)
        text("Z hop ${fmt(v.zHop)} mm", rx, pad + 16 * d, TextMid, 11.sp, Align.End)
        text("Wipe ${if (v.wipe) "On" else "Off"}", rx, pad + 31 * d, TextMid, 11.sp, Align.End)
    }

    private fun DrawScope.flow(t: Float, ratio: Double) {
        val d = density
        val x0 = pad + 6 * d
        val x1 = size.width * 0.66f
        val surface = size.height - pad - 26 * d
        drawRect(Cyan.copy(alpha = 0.3f), Offset(x0, surface), Size(x1 - x0, 18 * d))
        val bw = (x1 - x0) / 5.2f
        val bh = bw * 0.55f
        val k = sqrt(ratio.toFloat())
        val aw = bw * 1.04f * k
        val ah = bh * k
        val progress = t * 5f
        val done = floor(progress).toInt()
        val dash = PathEffect.dashPathEffect(floatArrayOf(3 * d, 3 * d))
        for (i in 0 until 5) {
            val cx = x0 + bw * (i + 0.6f)
            drawOval(TextLow, Offset(cx - bw * 0.52f, surface - bh), Size(bw * 1.04f, bh), style = Stroke(d, pathEffect = dash))
            if (i < done) {
                drawOval(Cyan.copy(alpha = 0.88f), Offset(cx - aw / 2, surface - ah), Size(aw, ah))
            } else if (i == done) {
                val a = progress - done
                drawOval(Cyan.copy(alpha = 0.88f * a), Offset(cx - aw / 2, surface - ah), Size(aw, ah))
                nozzle(Offset(cx, surface - max(ah, bh) - 4 * d), 0.9f)
            }
        }
        val status = when {
            ratio < 0.97 -> "kurang: ada celah" to Coral
            ratio > 1.03 -> "berlebih: menggumpal" to Coral
            else -> "pas: rapat & rata" to Mint
        }
        val x = size.width - pad
        text("Flow ${fmt(ratio)}", x, pad, Cyan, 16.sp, Align.End, bold = true)
        text("${(ratio * 100).roundToInt()}% plastik", x, pad + 22 * d, TextMid, 11.sp, Align.End)
        text(status.first, x, pad + 38 * d, status.second, 11.sp, Align.End)
        text("garis putus = ukuran ideal", pad, pad, TextLow, 10.sp)
    }

    private fun DrawScope.pressureAdvance(t: Float, k: Double) {
        val d = density
        val x0 = pad + 8 * d
        val x1 = size.width - pad - 8 * d
        val xm = x0 + (x1 - x0) * 0.55f
        val reveal = x0 + (x1 - x0) * t
        val w0 = 7 * d
        fun noPa(x: Float): Float = when {
            x - x0 < 30 * d -> w0 * (0.45f + 0.55f * (x - x0) / (30 * d))
            abs(x - xm) < 9 * d -> w0 * 1.7f
            x > xm && x - xm < 34 * d -> w0 * 0.6f
            x1 - x < 10 * d -> w0 * 1.5f
            else -> w0
        }
        val rows = listOf(size.height * 0.38f to false, size.height * 0.78f to true)
        rows.forEach { (y, withPa) ->
            var x = x0
            val step = 2 * d
            while (x < reveal) {
                val w = if (withPa && k > 0) w0 else noPa(x)
                drawLine(if (withPa) Cyan else Cyan.copy(alpha = 0.55f), Offset(x, y), Offset(x + step, y), w)
                x += step
            }
            drawLine(Navy600, Offset(xm, y - 16 * d), Offset(xm, y - 10 * d), 2 * d)
        }
        text("Tanpa PA (K = 0)", x0, rows[0].first - 34 * d, TextLow, 11.sp)
        text("gumpal di sudut", xm - 30 * d, rows[0].first + 10 * d, Coral, 10.sp)
        text("Pressure advance K = ${fmt(k)}", x0, rows[1].first - 34 * d, Cyan, 12.sp, bold = true)
        text("tanda | = sudut/perlambatan", x1, rows[0].first - 34 * d, TextLow, 10.sp, Align.End)
    }

    private fun DrawScope.volumetric(t: Float, mm3: Double) {
        val d = density
        val tx = pad + 30 * d
        val tTop = pad + 4 * d
        val tBot = size.height - pad - 34 * d
        drawRoundRect(Navy700, Offset(tx - 11 * d, tTop), Size(22 * d, tBot - tTop), CornerRadius(4 * d))
        drawRect(Coral.copy(alpha = 0.35f), Offset(tx - 16 * d, tBot - 46 * d), Size(32 * d, 30 * d))
        nozzle(Offset(tx, tBot + 28 * d), 1.2f)
        val speedTurns = max(1, (mm3 / 8).roundToInt())
        repeat(6) { k ->
            val p = (t * speedTurns + k / 6f) % 1f
            val y = tTop + (tBot - tTop) * p
            drawCircle(lerp(Amber, Coral, p), 4 * d, Offset(tx, y))
        }
        val bx0 = size.width * 0.36f
        val bx1 = size.width - pad
        val by = size.height * 0.42f
        val frac = (mm3 / K2Pro.HOTEND_MAX_FLOW).toFloat().coerceIn(0f, 1f)
        drawRoundRect(Navy700, Offset(bx0, by), Size(bx1 - bx0, 12 * d), CornerRadius(6 * d))
        drawRoundRect(Cyan, Offset(bx0, by), Size((bx1 - bx0) * frac, 12 * d), CornerRadius(6 * d))
        text("${fmt(mm3)} mm³/s", bx0, pad, Cyan, 17.sp, bold = true)
        text("Max volumetric speed", bx0, pad + 24 * d, TextMid, 10.sp)
        text("0", bx0, by + 16 * d, TextLow, 10.sp)
        text("hotend ±${fmt(K2Pro.HOTEND_MAX_FLOW)}", bx1, by + 16 * d, TextLow, 10.sp, Align.End)
        val example = (mm3 / (0.2 * 0.42)).roundToInt()
        text("Layer 0.20 × lebar 0.42 mm", bx0, by + 38 * d, TextMid, 10.sp)
        text("→ maks $example mm/s", bx0, by + 52 * d, Amber, 12.sp, bold = true)
    }

    private fun DrawScope.overhang(t: Float, angle: Int) {
        val d = density
        val a = angle.coerceIn(0, 80)
        val n = 12
        val bedY = size.height - pad - 4 * d
        bed(bedY, pad, size.width * 0.62f)
        val lh = (bedY - pad - 8 * d) / n
        val x0 = pad + 24 * d
        val cw = 64 * d
        val shift = lh * tan(a * PI.toFloat() / 180f)
        val pct = (tan(a * PI / 180) / 2.1 * 100).roundToInt()
        val color = lerp(Cyan, Coral, ((pct - 25) / 75f).coerceIn(0f, 1f))
        val progress = t * n
        val done = floor(progress).toInt()
        for (i in 0 until n) {
            if (i > done) break
            val off = max(0, i - 2) * shift
            val y = bedY - (i + 1) * lh
            val width = if (i < done) cw else cw * (progress - done)
            drawRoundRect(if (i < 3) Cyan.copy(alpha = 0.7f) else color, Offset(x0 + off, y + 0.5f * d), Size(width, lh - d), CornerRadius(lh / 2))
            if (i == done) nozzle(Offset(x0 + off + width, y), 0.7f)
        }
        val pivot = Offset(x0 + cw, bedY - 3 * lh)
        drawLine(TextLow, pivot, Offset(pivot.x, pad), 1.2f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * d, 4 * d)))
        val r = 40 * d
        drawArc(Amber, -90f, a.toFloat(), false, Offset(pivot.x - r, pivot.y - r), Size(2 * r, 2 * r), style = Stroke(2 * d))
        val x = size.width - pad
        text("$a°", x, pad, Amber, 20.sp, Align.End, bold = true)
        text("dari vertikal", x, pad + 28 * d, TextMid, 10.sp, Align.End)
        text("±$pct% garis menggantung", x, pad + 46 * d, color, 11.sp, Align.End)
        text(if (pct > 60) "butuh support / kipas" else "masih bisa tanpa support", x, pad + 62 * d, TextLow, 10.sp, Align.End)
    }

    // ---------- Support & adhesi ----------

    private fun DrawScope.support(t: Float, v: Visual.Support) {
        val d = density
        val bedY = size.height - pad - 4 * d
        bed(bedY, pad, size.width * 0.7f)
        val pillarL = pad + 14 * d
        val pillarR = pillarL + 28 * d
        val armTop = pad + 22 * d
        val armBot = armTop + 20 * d
        val armR = size.width * 0.62f
        val gap = max(4 * d, (v.gapMm * 40 * d).toFloat())
        val supTop = armBot + gap
        drawRect(Cyan.copy(alpha = 0.8f), Offset(pillarL, armTop), Size(pillarR - pillarL, bedY - armTop))
        val grow = (t * 1.3f).coerceAtMost(1f)
        val reveal = bedY - (bedY - supTop) * grow
        val sx0 = pillarR + 8 * d
        val sx1 = armR - 4 * d
        clipRect(0f, reveal, size.width, bedY) {
            if (v.tree) {
                val cx = (sx0 + sx1) / 2
                val split = (bedY + supTop) / 2
                drawLine(Amber.copy(alpha = 0.85f), Offset(cx, bedY), Offset(cx, split), 9 * d)
                listOf(0.15f, 0.5f, 0.85f).forEach { f ->
                    val tx = sx0 + (sx1 - sx0) * f
                    drawLine(Amber.copy(alpha = 0.85f), Offset(cx, split), Offset(tx, supTop), 5 * d, StrokeCap.Round)
                }
            } else {
                var x = sx0
                while (x <= sx1) {
                    drawLine(Amber.copy(alpha = 0.75f), Offset(x, bedY), Offset(x, supTop + 6 * d), 2.5f * d)
                    x += 8 * d
                }
                repeat(3) { k -> drawLine(Amber, Offset(sx0, supTop + k * 2.5f * d), Offset(sx1, supTop + k * 2.5f * d), 2 * d) }
            }
        }
        val armDone = ((t - 0.75f) / 0.25f).coerceIn(0f, 1f)
        drawRect(Cyan.copy(alpha = 0.3f), Offset(pillarR, armTop), Size(armR - pillarR, armBot - armTop))
        if (armDone > 0f) drawRect(Cyan.copy(alpha = 0.85f), Offset(pillarR, armTop), Size((armR - pillarR) * armDone, armBot - armTop))
        bracket(armR + 10 * d, armBot, supTop, Coral)
        val x = size.width - pad
        text(if (v.tree) "Tree support" else "Normal support", x, pad, Amber, 13.sp, Align.End, bold = true)
        text("Top Z ${f2(v.gapMm)} mm", x, armBot - 4 * d, Coral, 11.sp, Align.End)
        text("celah = mudah dilepas", x, armBot + 12 * d, TextLow, 10.sp, Align.End)
    }

    private fun DrawScope.brim(t: Float, v: Visual.Brim) {
        val d = density
        val c = Offset(size.width * 0.3f, size.height / 2)
        val ow = 66 * d
        val oh = 46 * d
        val spacing = 2.6f * d
        val loops = if (v.skirt) 2 else (v.widthMm / 0.45f).roundToInt().coerceIn(2, 12)
        val offset0 = if (v.skirt) v.widthMm * 4 * d else 2 * d
        val progress = t * (loops + 1)
        for (i in 0 until loops) {
            val o = offset0 + spacing * (loops - 1 - i) + spacing
            val amount = (progress - i).coerceIn(0f, 1f)
            if (amount <= 0f) continue
            val path = Path().apply {
                addRoundRect(RoundRect(c.x - ow / 2 - o, c.y - oh / 2 - o, c.x + ow / 2 + o, c.y + oh / 2 + o, CornerRadius(6 * d + o)))
            }
            val pm = PathMeasure()
            pm.setPath(path, false)
            val seg = Path()
            pm.getSegment(0f, pm.length * amount, seg, true)
            drawPath(seg, Amber.copy(alpha = 0.9f), style = Stroke(spacing * 0.85f))
        }
        val objectDone = (progress - loops).coerceIn(0f, 1f)
        drawRoundRect(Cyan.copy(alpha = 0.25f + 0.6f * objectDone), Offset(c.x - ow / 2, c.y - oh / 2), Size(ow, oh), CornerRadius(6 * d))
        val x = size.width * 0.62f
        if (v.skirt) {
            text("Skirt", x, pad, Amber, 15.sp, bold = true)
            text("Distance ${v.widthMm} mm", x, pad + 22 * d, TextMid)
            text("tidak menempel ke model,", x, pad + 44 * d, TextLow, 10.sp)
            text("memancing aliran plastik", x, pad + 58 * d, TextLow, 10.sp)
        } else {
            text("Brim ${v.widthMm} mm", x, pad, Amber, 15.sp, bold = true)
            text("$loops garis", x, pad + 22 * d, TextMid)
            text("menempel di dasar model,", x, pad + 44 * d, TextLow, 10.sp)
            text("mencegah warping", x, pad + 58 * d, TextLow, 10.sp)
        }
    }

    private fun DrawScope.raft(t: Float) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY, pad, size.width * 0.66f)
        val x0 = pad + 16 * d
        val w = size.width * 0.5f
        val layersSpec = listOf(Navy600 to 8f, Navy600 to 8f, Amber.copy(alpha = 0.8f) to 5f, Amber.copy(alpha = 0.8f) to 5f)
        val total = layersSpec.size + 1
        val progress = t * total
        var y = bedY
        layersSpec.forEachIndexed { i, (color, h) ->
            val hh = h * d
            val amount = (progress - i).coerceIn(0f, 1f)
            if (amount > 0f) drawRect(color, Offset(x0 - 10 * d, y - hh), Size((w + 20 * d) * amount, hh - 0.8f * d))
            y -= hh
        }
        val gap = 4 * d
        val objAmount = (progress - layersSpec.size).coerceIn(0f, 1f)
        drawRect(Cyan.copy(alpha = 0.25f + 0.6f * objAmount), Offset(x0 + w * 0.2f, y - gap - 50 * d), Size(w * 0.6f, 50 * d))
        val x = size.width - pad
        text("Raft", x, pad, Amber, 15.sp, Align.End, bold = true)
        text("alas rakit di bawah model", x, pad + 22 * d, TextMid, 10.sp, Align.End)
        text("abu-abu = base, kuning = interface", x, pad + 38 * d, TextLow, 10.sp, Align.End)
    }

    private fun DrawScope.elephantFoot(t: Float, mm: Double) {
        val d = density
        val bedY = size.height - pad - 22 * d
        bed(bedY)
        val lh = 9 * d
        val w = 62 * d
        val bulge = 6 * d
        val pulse = pingPong(t)
        listOf(false, true).forEachIndexed { i, comp ->
            val x0 = pad + 24 * d + i * size.width * 0.46f
            for (k in 0 until 8) {
                val y = bedY - (k + 1) * lh
                val extra = if (k == 0 && !comp) bulge else 0f
                drawRoundRect(if (k == 0) (if (comp) Mint else Coral) else Cyan.copy(alpha = 0.7f), Offset(x0 - extra, y + 0.5f * d), Size(w + 2 * extra, lh - d), CornerRadius(lh / 2))
            }
            if (!comp) {
                drawLine(Coral, Offset(x0 - bulge - 10 * d - 4 * d * pulse, bedY - lh / 2), Offset(x0 - bulge - 2 * d, bedY - lh / 2), 2 * d, StrokeCap.Round)
                text("Tanpa kompensasi", x0 + w / 2, bedY + 8 * d, Coral, 10.sp, Align.Center)
            } else {
                val inset = (mm * 30 * d).toFloat() * pulse
                drawRect(Mint, Offset(x0 + inset, bedY - lh - 6 * d), Size(w - 2 * inset, lh + 4 * d), style = Stroke(1.2f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * d, 3 * d))))
                text("Dengan ${f2(mm)} mm", x0 + w / 2, bedY + 8 * d, Mint, 10.sp, Align.Center)
            }
        }
    }

    // ---------- Precision ----------

    private fun DrawScope.holes(t: Float) {
        val d = density
        val c = Offset(size.width * 0.3f, size.height / 2)
        val r = min(size.height * 0.3f, 40 * d)
        drawRoundRect(Cyan.copy(alpha = 0.55f), Offset(c.x - r * 1.9f, c.y - r * 1.6f), Size(r * 3.8f, r * 3.2f), CornerRadius(8 * d))
        val printed = r * (0.84f + 0.16f * pingPong(t))
        drawCircle(Navy950, printed, c)
        drawCircle(TextHigh, r, c, style = Stroke(1.5f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * d, 4 * d))))
        repeat(4) { k ->
            val a = k * PI.toFloat() / 2 + PI.toFloat() / 4
            val dir = Offset(cos(a), sin(a))
            drawLine(Amber, c + dir * (printed - 10 * d), c + dir * (printed - 2 * d), 2 * d, StrokeCap.Round)
        }
        val x = size.width * 0.62f
        text("Hole compensation", x, pad, Amber, 13.sp, bold = true)
        text("garis putus = ukuran desain", x, pad + 22 * d, TextMid, 10.sp)
        text("lubang cetak biasanya", x, pad + 44 * d, TextLow, 10.sp)
        text("sedikit lebih kecil", x, pad + 58 * d, TextLow, 10.sp)
        text("+ nilai = lubang membesar", x, pad + 80 * d, Mint, 10.sp)
    }

    private fun DrawScope.resolution(t: Float) {
        val d = density
        val c = Offset(size.width * 0.3f, size.height / 2)
        val r = min(size.height * 0.38f, 60 * d)
        drawCircle(TextLow, r, c, style = Stroke(1.2f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * d, 4 * d))))
        val n = 6 + (pingPong(t) * 42).toInt()
        val path = Path()
        for (i in 0..n) {
            val a = 2 * PI.toFloat() * i / n
            val p = Offset(c.x + r * cos(a), c.y + r * sin(a))
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, Cyan, style = Stroke(2.5f * d, join = StrokeJoin.Round))
        for (i in 0 until n) {
            val a = 2 * PI.toFloat() * i / n
            drawCircle(Amber, 2.2f * d, Offset(c.x + r * cos(a), c.y + r * sin(a)))
        }
        val x = size.width * 0.6f
        text("$n segmen", x, pad, Cyan, 15.sp, bold = true)
        text("titik terlalu rapat digabung", x, pad + 24 * d, TextMid, 10.sp)
        text("bentuk tetap, G-code", x, pad + 46 * d, TextLow, 10.sp)
        text("lebih ringan", x, pad + 60 * d, TextLow, 10.sp)
    }

    private fun DrawScope.ironing(t: Float) {
        val d = density
        val x0 = pad + 6 * d
        val x1 = size.width - pad - 6 * d
        val top = size.height * 0.6f
        drawRect(Cyan.copy(alpha = 0.35f), Offset(x0, top), Size(x1 - x0, size.height - pad - top))
        val nx = x0 + (x1 - x0) * t
        val smooth = Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.55f), Cyan.copy(alpha = 0.9f)), x0, max(x0 + 1, nx))
        drawRect(smooth, Offset(x0, top - 5 * d), Size(nx - x0, 5 * d))
        val rough = Path()
        var x = nx
        rough.moveTo(nx, top)
        while (x < x1) {
            rough.lineTo(x, top - 3 * d - 2.5f * d * sin((x - x0) / (5 * d)))
            x += 2 * d
        }
        rough.lineTo(x1, top)
        rough.close()
        drawPath(rough, Cyan.copy(alpha = 0.9f))
        repeat(4) { k ->
            val sx = x0 + (nx - x0) * (k + 0.5f) / 4f
            drawCircle(Color.White.copy(alpha = 0.3f + 0.4f * pingPong((t * 3 + k * 0.3f) % 1f)), 2 * d, Offset(sx, top - 3 * d))
        }
        nozzle(Offset(nx, top - 6 * d))
        text("Ironing", pad, pad, Amber, 15.sp, bold = true)
        text("flow ±10% · garis rapat 0.10 mm", pad, pad + 22 * d, TextMid, 10.sp)
        text("halus ← nozzle → kasar", size.width - pad, pad + 4 * d, TextLow, 10.sp, Align.End)
    }

    // ---------- Multifilament ----------

    private fun DrawScope.primeTower(t: Float) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY)
        val ox = pad + 20 * d
        val ow = 84 * d
        val tx = size.width * 0.6f
        val tw = 34 * d
        val n = 10
        val lh = (bedY - pad - 36 * d) / n
        val progress = t * n
        val done = floor(progress).toInt()
        val frac = progress - done
        fun color(i: Int) = if ((i / 2) % 2 == 0) Cyan else Amber
        var nozzleAt = Offset.Zero
        for (i in 0..min(done, n - 1)) {
            val y = bedY - (i + 1) * lh
            val change = i > 0 && i % 2 == 0
            val full = i < done
            val purgeShare = if (change) 0.45f else 0.2f
            val towerAmount = if (full) 1f else (frac / purgeShare).coerceIn(0f, 1f)
            val objAmount = if (full) 1f else ((frac - purgeShare) / (1 - purgeShare)).coerceIn(0f, 1f)
            val towerColor = if (change) Brush.horizontalGradient(listOf(color(i - 1), color(i)), tx, tx + tw) else Brush.linearGradient(listOf(color(i), color(i)))
            if (towerAmount > 0f) drawRect(towerColor, Offset(tx, y + 0.5f * d), Size(tw * towerAmount, lh - d))
            if (objAmount > 0f) drawRect(color(i).copy(alpha = 0.85f), Offset(ox, y + 0.5f * d), Size(ow * objAmount, lh - d))
            if (!full) nozzleAt = if (towerAmount < 1f) Offset(tx + tw * towerAmount, y) else Offset(ox + ow * objAmount, y)
        }
        if (nozzleAt != Offset.Zero) nozzle(nozzleAt, 0.8f)
        text("Model", ox + ow / 2, bedY + 8 * d, TextLow, 10.sp, Align.Center)
        text("Prime tower", tx + tw / 2, bedY + 8 * d, TextLow, 10.sp, Align.Center)
        val x = size.width - pad
        text("Ganti warna", x, pad, Amber, 13.sp, Align.End, bold = true)
        text("sisa warna lama", x, pad + 20 * d, TextMid, 10.sp, Align.End)
        text("dibuang ke menara", x, pad + 34 * d, TextMid, 10.sp, Align.End)
    }

    private fun DrawScope.flush(t: Float) {
        val d = density
        val s = min(size.height - 2 * pad, size.width * 0.46f)
        val left = pad
        val top = (size.height - s) / 2
        drawRoundRect(Amber, Offset(left + 3 * d, top + 3 * d), Size(s - 6 * d, s - 6 * d), CornerRadius(10 * d), style = Stroke(6 * d))
        val inner = 12 * d
        clipRect(left + inner, top + inner, left + s - inner, top + s - inner) {
            val gap = 9 * d
            val count = (2 * s / gap).toInt()
            val shown = (count * t).toInt()
            for (k in 0 until shown) {
                val o = k * gap
                drawLine(lerp(Cyan, Amber, k / count.toFloat()), Offset(left + o, top), Offset(left + o - s, top + s), 3.5f * d)
            }
        }
        val x = left + s + 16 * d
        text("Flush into infill", x, pad, Amber, 13.sp, bold = true)
        text("purge warna lama dicetak", x, pad + 22 * d, TextMid, 10.sp)
        text("sebagai infill (tidak terlihat)", x, pad + 36 * d, TextMid, 10.sp)
        text("biru → kuning = transisi warna", x, pad + 60 * d, TextLow, 10.sp)
    }

    private fun DrawScope.interlocking(t: Float) {
        val d = density
        val cx = size.width * 0.33f
        val top = pad + 10 * d
        val bottom = size.height - pad - 10 * d
        val w = 70 * d
        drawRect(Cyan.copy(alpha = 0.85f), Offset(cx - w, top), Size(w, bottom - top))
        drawRect(Amber.copy(alpha = 0.85f), Offset(cx, top), Size(w, bottom - top))
        val teeth = 6
        val th = (bottom - top) / teeth
        val depth = 22 * d * (t * 1.4f).coerceAtMost(1f)
        for (k in 0 until teeth) {
            val y = top + k * th
            if (k % 2 == 0) drawRect(Cyan, Offset(cx, y + 2 * d), Size(depth, th - 4 * d)) else drawRect(Amber, Offset(cx - depth, y + 2 * d), Size(depth, th - 4 * d))
        }
        val x = size.width * 0.62f
        text("Beam interlocking", x, pad, Amber, 13.sp, bold = true)
        text("dua material saling", x, pad + 22 * d, TextMid, 10.sp)
        text("mengunci di batasnya", x, pad + 36 * d, TextMid, 10.sp)
    }

    // ---------- Others ----------

    private fun DrawScope.fuzzy(t: Float) {
        val d = density
        val r = min(size.height * 0.36f, 54 * d)
        val seed = floor(t * 6).toInt()
        listOf(true, false).forEachIndexed { i, rough ->
            val c = Offset(pad + r + 8 * d + i * (2 * r + 40 * d), size.height / 2)
            drawCircle(Cyan.copy(alpha = 0.35f), r - 8 * d, c, style = Stroke(3 * d))
            val path = Path()
            val n = 120
            for (k in 0..n) {
                val a = 2 * PI.toFloat() * k / n
                val noise = if (rough) sin(k * 12.9898f + seed * 78.233f) * 43758.5453f % 1f else 0f
                val rr = r + 4 * d * noise
                val p = Offset(c.x + rr * cos(a), c.y + rr * sin(a))
                if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(path, Cyan, style = Stroke(2.5f * d, join = StrokeJoin.Round))
            text(if (rough) "Fuzzy skin" else "None", c.x, c.y + r + 4 * d, if (rough) Amber else TextLow, 10.sp, Align.Center)
        }
    }

    private fun DrawScope.vase(t: Float) {
        val d = density
        val cx = size.width * 0.3f
        val rx = 46 * d
        val ry = 10 * d
        val yBottom = size.height - pad - 12 * d
        val yTop = pad + 14 * d
        val turns = 9f
        val hp = (yBottom - yTop) / turns
        drawOval(BedColor, Offset(cx - rx - 8 * d, yBottom - ry), Size(2 * rx + 16 * d, 2 * ry + 6 * d))
        val total = t * turns
        var s = 0f
        var prev: Offset? = null
        var head = Offset(cx, yBottom)
        while (s < total) {
            val a = 2 * PI.toFloat() * s
            val p = Offset(cx + rx * cos(a), yBottom - s * hp + ry * sin(a))
            prev?.let {
                val front = sin(a) > 0
                drawLine(if (front) Cyan else Cyan.copy(alpha = 0.3f), it, p, if (front) 3 * d else 2 * d, StrokeCap.Round)
            }
            prev = p
            head = p
            s += 1f / 48f
        }
        nozzle(head, 0.7f)
        val x = size.width * 0.6f
        text("Spiral vase", x, pad, Amber, 15.sp, bold = true)
        text("1 dinding, tanpa seam", x, pad + 22 * d, TextMid, 11.sp)
        text("Z naik terus sambil", x, pad + 44 * d, TextLow, 10.sp)
        text("berputar", x, pad + 58 * d, TextLow, 10.sp)
    }

    private fun DrawScope.sequence(t: Float, byObject: Boolean) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY, pad, size.width * 0.62f)
        val maxH = bedY - pad - 34 * d
        val xs = listOf(pad + 20 * d, pad + 96 * d)
        val w = 52 * d
        val hA = if (byObject) min(1f, 2 * t) else t
        val hB = if (byObject) max(0f, 2 * t - 1) else t
        listOf(hA, hB).forEachIndexed { i, h ->
            drawRect(Cyan.copy(alpha = 0.2f), Offset(xs[i], bedY - maxH), Size(w, maxH))
            drawRect(if (i == 0) Cyan else Amber, Offset(xs[i], bedY - maxH * h), Size(w, maxH * h))
        }
        val active = if (byObject) (if (t < 0.5f) 0 else 1) else (floor(t * 24).toInt() % 2)
        val h = if (active == 0) hA else hB
        nozzle(Offset(xs[active] + w / 2, bedY - maxH * h), 0.8f)
        val x = size.width - pad
        text(if (byObject) "By object" else "By layer", x, pad, Amber, 15.sp, Align.End, bold = true)
        text(if (byObject) "satu objek selesai dulu" else "semua objek naik bersama", x, pad + 22 * d, TextMid, 10.sp, Align.End)
    }

    private fun DrawScope.timelapse(t: Float) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY, pad, size.width * 0.7f)
        val steps = 10
        val layer = floor(t * steps).toInt()
        val local = (t * steps) % 1f
        val lh = 8 * d
        val ox = pad + 30 * d
        val ow = 70 * d
        for (i in 0..layer) drawRect(Cyan.copy(alpha = 0.8f), Offset(ox, bedY - (i + 1) * lh + 0.5f * d), Size(ow, lh - d))
        val parked = local > 0.72f
        val tipX = if (parked) size.width * 0.6f else ox + ow * (local / 0.72f)
        nozzle(Offset(tipX, if (parked) pad + 40 * d else bedY - (layer + 1) * lh - 2 * d), 0.8f)
        val cam = Offset(size.width - pad - 22 * d, pad + 16 * d)
        drawRoundRect(Navy600, Offset(cam.x - 18 * d, cam.y - 12 * d), Size(36 * d, 24 * d), CornerRadius(4 * d))
        drawCircle(TextMid, 7 * d, cam)
        if (parked) drawCircle(Color.White.copy(alpha = 0.6f * (1 - (local - 0.72f) / 0.28f)), 26 * d, cam)
        text("Timelapse", size.width - pad, pad + 34 * d, Amber, 13.sp, Align.End, bold = true)
        text("foto setiap layer", size.width - pad, pad + 52 * d, TextMid, 10.sp, Align.End)
    }

    private fun DrawScope.gcode(t: Float) {
        val d = density
        val lines = listOf(
            ";LAYER_CHANGE", ";Z:2.4", "G1 Z2.4 F900", ";TYPE:Outer wall", "G1 X120.42 Y88.17 E0.0521 F4800",
            "G1 X121.90 Y88.17 E0.0486", ";TYPE:Sparse infill", "M106 S153", "G1 X125.11 Y92.30 E0.1180 F15000",
            "EXCLUDE_OBJECT_START NAME=part_1", "G1 E-0.8 F2400", "G1 Z2.8 F9000", "EXCLUDE_OBJECT_END NAME=part_1",
            "SET_PRINT_STATS_INFO CURRENT_LAYER=13",
        )
        val lh = 14 * d
        val offset = t * lines.size * lh
        val center = size.height / 2
        clipRect(pad, pad, size.width - pad, size.height - pad) {
            for (rep in 0..1) lines.forEachIndexed { i, s ->
                val y = pad + (i + rep * lines.size) * lh - offset
                if (y < -lh || y > size.height) return@forEachIndexed
                val focus = abs(y + lh / 2 - center) < lh / 2
                if (focus) drawRect(Cyan.copy(alpha = 0.12f), Offset(pad, y), Size(size.width - 2 * pad, lh))
                val color = when {
                    s.startsWith(";") -> TextLow
                    s.startsWith("EXCLUDE") || s.startsWith("SET_") -> Amber
                    else -> if (focus) TextHigh else TextMid
                }
                text(s, pad + 6 * d, y, color, 10.sp, mono = true)
            }
        }
    }

    private fun DrawScope.travel(t: Float, avoid: Boolean) {
        val d = density
        val left = pad + 6 * d
        val right = size.width * 0.66f
        val top = pad + 10 * d
        val bottom = size.height - pad - 10 * d
        drawRoundRect(Cyan.copy(alpha = 0.22f), Offset(left, top), Size(right - left, bottom - top), CornerRadius(10 * d))
        drawRoundRect(Cyan, Offset(left, top), Size(right - left, bottom - top), CornerRadius(10 * d), style = Stroke(3 * d))
        val hc = Offset((left + right) / 2, (top + bottom) / 2 - 8 * d)
        val hr = (bottom - top) * 0.26f
        drawCircle(Navy950, hr, hc)
        drawCircle(Cyan, hr, hc, style = Stroke(3 * d))
        val a = Offset(left + 18 * d, hc.y)
        val b = Offset(right - 18 * d, hc.y)
        val route = if (avoid) {
            listOf(a, Offset(hc.x - hr - 10 * d, hc.y + hr + 12 * d), Offset(hc.x + hr + 10 * d, hc.y + hr + 12 * d), b)
        } else {
            listOf(a, b)
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(5 * d, 4 * d))
        if (avoid) drawLine(Coral.copy(alpha = 0.5f), a, b, 1.5f * d, pathEffect = dash)
        val path = Path().apply { moveTo(a.x, a.y); route.drop(1).forEach { lineTo(it.x, it.y) } }
        drawPath(path, Amber.copy(alpha = 0.6f), style = Stroke(2 * d, pathEffect = dash))
        val lengths = route.zipWithNext { p, q -> (q - p).getDistance() }
        var remain = lengths.sum() * t
        var pos = a
        for ((i, len) in lengths.withIndex()) {
            if (remain <= len) {
                pos = route[i] + (route[i + 1] - route[i]) * (remain / len)
                break
            }
            remain -= len
            pos = route[i + 1]
        }
        drawCircle(Amber, 6 * d, pos)
        drawCircle(Mint, 4 * d, a)
        drawCircle(Mint, 4 * d, b)
        val x = size.width - pad
        text(if (avoid) "Memutar" else "Lurus", x, pad, Amber, 15.sp, Align.End, bold = true)
        text(if (avoid) "tidak melintasi" else "melintasi lubang", x, pad + 22 * d, TextMid, 10.sp, Align.End)
        text(if (avoid) "dinding luar" else "→ stringing", x, pad + 36 * d, TextMid, 10.sp, Align.End)
        text("garis merah = rute lurus", x, size.height - pad - 14 * d, TextLow, 10.sp, Align.End)
    }

    private fun DrawScope.bridge(t: Float) {
        val d = density
        val bedY = size.height - pad - 6 * d
        bed(bedY, pad, size.width * 0.7f)
        val l0 = pad + 18 * d
        val pw = 30 * d
        val r0 = size.width * 0.52f
        val topY = size.height * 0.46f
        drawRect(Cyan.copy(alpha = 0.7f), Offset(l0, topY), Size(pw, bedY - topY))
        drawRect(Cyan.copy(alpha = 0.7f), Offset(r0, topY), Size(pw, bedY - topY))
        val xs = l0 + pw / 2
        val xe = r0 + pw / 2
        val xr = xs + (xe - xs) * t
        val sag = 4 * d
        val path = Path()
        var x = xs
        path.moveTo(xs, topY - 3 * d)
        while (x < xr) {
            val f = (x - xs) / (xe - xs)
            path.lineTo(x, topY - 3 * d + sag * 4 * f * (1 - f))
            x += 2 * d
        }
        drawPath(path, Amber, style = Stroke(5 * d, cap = StrokeCap.Round))
        nozzle(Offset(xr, topY - 6 * d))
        val dash = PathEffect.dashPathEffect(floatArrayOf(8 * d, 6 * d), -(t * 14 * d * 6))
        repeat(3) { k ->
            drawLine(Cyan.copy(alpha = 0.6f), Offset(xr - 40 * d, topY - 40 * d + k * 6 * d), Offset(xr - 6 * d, topY - 12 * d + k * 2 * d), 1.5f * d, pathEffect = dash)
        }
        val x2 = size.width - pad
        text("Bridge", x2, pad, Amber, 15.sp, Align.End, bold = true)
        text("lambat + kipas penuh", x2, pad + 22 * d, TextMid, 10.sp, Align.End)
        text("flow < 1 → garis kencang", x2, pad + 36 * d, TextMid, 10.sp, Align.End)
    }

    private fun DrawScope.spool(t: Float, v: Visual.Spool) {
        val d = density
        val c = Offset(pad + 52 * d, size.height / 2)
        val r = min(size.height * 0.38f, 52 * d)
        drawCircle(Navy700, r, c)
        drawCircle(Cyan.copy(alpha = 0.85f), r * 0.82f, c, style = Stroke(r * 0.42f))
        drawCircle(Navy950, r * 0.32f, c)
        repeat(3) { k ->
            rotate(t * 360f * 2 + k * 120f, pivot = c) {
                drawLine(TextMid, c, Offset(c.x, c.y - r * 0.32f), 3 * d)
            }
        }
        val start = Offset(c.x + r * 0.2f, c.y - r)
        val ex = size.width * 0.62f
        drawLine(Cyan, start, Offset(ex, c.y - r * 0.4f), 3 * d)
        drawRoundRect(Navy600, Offset(ex, c.y - r * 0.7f), Size(30 * d, 40 * d), CornerRadius(5 * d))
        rotate(-t * 360f * 4, pivot = Offset(ex + 15 * d, c.y - r * 0.4f)) {
            repeat(6) { k ->
                rotate(k * 60f, pivot = Offset(ex + 15 * d, c.y - r * 0.4f)) {
                    drawLine(Amber, Offset(ex + 15 * d, c.y - r * 0.4f), Offset(ex + 15 * d, c.y - r * 0.4f - 9 * d), 2.5f * d)
                }
            }
        }
        val x = size.width - pad
        text("Ø ${fmt(v.diameter)} mm", x, pad, Cyan, 15.sp, Align.End, bold = true)
        text("${fmt(v.density)} g/cm³", x, pad + 22 * d, TextMid, 11.sp, Align.End)
    }
}
