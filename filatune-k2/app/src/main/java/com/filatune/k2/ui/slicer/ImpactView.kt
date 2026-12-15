package com.filatune.k2.ui.slicer

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.ImpactInput
import com.filatune.k2.backend.slicer.ImpactKind
import com.filatune.k2.backend.slicer.ImpactLayer
import com.filatune.k2.backend.slicer.ImpactModel
import com.filatune.k2.backend.slicer.ImpactSample
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import com.filatune.k2.ui.theme.Violet
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Warna bagian kotak contoh, sama dengan warna fitur di pratinjau jalur. */
private val WallColor = Cyan
private val ShellColor = Amber
private val InfillColor = Violet
private val IronColor = Color.White
private val VoidColor = Color(0xFF0A1A2C)

/** Tinggi digambar lebih tegas agar garis layer terlihat (1.6× skala XY). */
private const val Z_SCALE = 1.6f

/**
 * Animasi dampak parameter ke hasil slice 3D: kotak contoh yang benar-benar di-slice dengan pola
 * slicer ([ImpactModel]), dibangun layer demi layer lalu permukaan atasnya dilewati nozzle (dan ironing).
 * Seperempat depan dipotong sehingga dinding, alas/atap padat, dan isian di dalam terlihat.
 * [speedPercent] mempercepat/memperlambat nozzle seperti pengali kecepatan cetak.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SliceImpactView(input: ImpactInput, highlight: String?, speedPercent: Int, modifier: Modifier = Modifier, height: Dp = 250.dp) {
    val sample by produceState<ImpactSample?>(null, input) {
        // Tunda sebentar: saat slider digeser, hanya nilai terakhir yang dihitung.
        if (value != null) delay(120)
        value = withContext(Dispatchers.Default) { ImpactModel.build(input) }
    }
    val periodMs = (7600 * 100 / speedPercent.coerceIn(30, 300)).coerceIn(2500, 20000)
    val transition = rememberInfiniteTransition(label = "impact")
    val phase = transition.animateFloat(0.62f, 1.62f, infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(12.dp))
                .background(Navy950)
                .semantics {
                    contentDescription = "Animasi dampak parameter ke hasil slice 3D"
                    stateDescription = if (sample == null) "menghitung" else "siap"
                },
        ) {
            val s = sample
            if (s == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = SharxGreen, strokeWidth = 2.dp)
            } else {
                Box(Modifier.matchParentSize().impactDrawing(s) { phase.value - floor(phase.value) })
            }
            if (highlight != null) {
                Text(
                    highlight,
                    color = Navy950,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(SharxGreen).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            sample?.let { s ->
                val layers = s.layers.size
                Text(
                    "$layers layer · tinggi ${"%.1f".format(java.util.Locale.US, ImpactModel.HEIGHT)} mm",
                    color = TextMid,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                )
            }
        }
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Legend(WallColor, "Dinding")
            Legend(ShellColor, "Atap / alas padat")
            Legend(InfillColor, "Isian")
            if (input.ironing != com.filatune.k2.backend.slicer.IroningType.OFF) Legend(IronColor, "Ironing")
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(" $label", color = TextLow, fontSize = 11.sp)
    }
}

/** Proyeksi isometrik: x ke kanan-bawah, y ke kiri-bawah, z ke atas. */
private class Iso(val k: Float, val ox: Float, val oy: Float) {
    fun x(x: Double, y: Double) = ox + ((x - y) * 0.8660254).toFloat() * k
    fun y(x: Double, y: Double, z: Double) = oy + ((x + y) * 0.5).toFloat() * k - (z * Z_SCALE).toFloat() * k

    companion object {
        fun fit(w: Float, h: Float, pad: Float, brim: Double): Iso {
            val s = ImpactModel.SIZE + 2 * brim
            val spanX = (2 * s * 0.8660254).toFloat()
            val spanY = (s + ImpactModel.HEIGHT * Z_SCALE).toFloat()
            val k = min((w - 2 * pad) / spanX, (h - 2 * pad) / spanY)
            // Titik (−brim, −brim, 0) … pusat gambar.
            val cx = w / 2f
            val top = (h - spanY * k) / 2f
            val ox = cx
            val oy = top + (ImpactModel.HEIGHT * Z_SCALE).toFloat() * k + (brim * k).toFloat()
            return Iso(k, ox, oy)
        }
    }
}

/** Path per layer (dibangun sekali per ukuran & sampel); per frame hanya memilih yang tampil. */
private class LayerPaths(val outer: Path, val voids: Path, val wall: Path, val solid: Path, val infill: Path)

private fun Modifier.impactDrawing(sample: ImpactSample, time: () -> Float): Modifier = drawWithCache {
    val brim = sample.input.brimMm
    val iso = Iso.fit(size.width, size.height, 14.dp.toPx(), brim)
    val S = ImpactModel.SIZE
    val h = S / 2
    val layers = sample.layers
    fun quad(p: Path, x0: Double, y0: Double, x1: Double, y1: Double, zb: Double, zt: Double) {
        p.moveTo(iso.x(x0, y0), iso.y(x0, y0, zb))
        p.lineTo(iso.x(x1, y1), iso.y(x1, y1, zb))
        p.lineTo(iso.x(x1, y1), iso.y(x1, y1, zt))
        p.lineTo(iso.x(x0, y0), iso.y(x0, y0, zt))
        p.close()
    }
    val built = layers.map { l ->
        val zb = l.z - l.height; val zt = l.z
        val outer = Path().apply {
            quad(this, S, 0.0, S, h, zb, zt)
            quad(this, 0.0, S, h, S, zb, zt)
        }
        val voids = Path().apply {
            quad(this, h, h, h, S, zb, zt)
            quad(this, h, h, S, h, zb, zt)
        }
        val wall = Path(); val solid = Path(); val infill = Path()
        fun cuts(c: DoubleArray, alongY: Boolean) {
            var k = 0
            while (k + 2 < c.size) {
                val target = when (c[k + 2].toInt()) { 0 -> wall; 1 -> solid; else -> infill }
                if (alongY) quad(target, h, c[k], h, c[k + 1], zb, zt) else quad(target, c[k], h, c[k + 1], h, zb, zt)
                k += 3
            }
        }
        cuts(l.cutA, true)
        cuts(l.cutB, false)
        LayerPaths(outer, voids, wall, solid, infill)
    }
    val plate = Path().apply {
        val m = brim + 6
        moveTo(iso.x(-m, -m), iso.y(-m, -m, 0.0))
        lineTo(iso.x(S + m, -m), iso.y(S + m, -m, 0.0))
        lineTo(iso.x(S + m, S + m), iso.y(S + m, S + m, 0.0))
        lineTo(iso.x(-m, S + m), iso.y(-m, S + m, 0.0))
        close()
    }
    val brimPath = polylinePath(sample.brim, iso, 0.0)
    val topFaces = layers.map { l ->
        Path().apply {
            val z = l.z
            moveTo(iso.x(0.0, 0.0), iso.y(0.0, 0.0, z))
            lineTo(iso.x(S, 0.0), iso.y(S, 0.0, z))
            lineTo(iso.x(S, h), iso.y(S, h, z))
            lineTo(iso.x(h, h), iso.y(h, h, z))
            lineTo(iso.x(h, S), iso.y(h, S, z))
            lineTo(iso.x(0.0, S), iso.y(0.0, S, z))
            close()
        }
    }
    val lineW = max(1f, (sample.input.lineWidth * iso.k).toFloat() * 0.9f)
    val stroke = Stroke(lineW, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val thin = Stroke(max(1f, lineW * 0.6f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val outerEven = WallColor.copy(alpha = 0.92f)
    val outerOdd = Color(0xFF1AA8C0)
    // Jalur tampak atas per layer, dibuat saat pertama kali layer itu jadi layer teratas.
    val topCache = HashMap<Int, Pair<List<FloatArray>, Float>>()
    fun topOf(i: Int): Pair<List<FloatArray>, Float> = topCache.getOrPut(i) {
        val l = layers[i]
        val pts = (l.walls + l.paths).map { project(it, iso, l.z) }
        pts to pts.sumOf { lengthOf(it).toDouble() }.toFloat()
    }
    val ironCache = HashMap<Int, Pair<List<FloatArray>, Float>>()
    fun ironOf(i: Int) = ironCache.getOrPut(i) {
        val pts = layers[i].ironing.map { project(it, iso, layers[i].z) }
        pts to pts.sumOf { lengthOf(it).toDouble() }.toFloat()
    }
    onDrawBehind {
        drawPath(plate, Navy800)
        if (brimPath != null) drawPath(brimPath, WallColor.copy(alpha = 0.8f), style = thin)
        val n = layers.size
        if (n == 0) return@onDrawBehind
        val t = time()
        // 0..0.72: dibangun layer demi layer; 0.72..1: permukaan atas dilewati nozzle (lalu ironing).
        val buildEnd = 0.72f
        val progress = if (t < buildEnd) t / buildEnd * n else n.toFloat()
        val top = min(n - 1, floor(progress).toInt())
        val within = if (t < buildEnd) progress - top else 1f
        for (i in 0..top) {
            val p = built[i]
            drawPath(p.outer, if (i % 2 == 0) outerEven else outerOdd)
            drawPath(p.voids, VoidColor)
            drawPath(p.infill, InfillColor)
            drawPath(p.solid, ShellColor)
            drawPath(p.wall, WallColor)
        }
        val layer = layers[top]
        drawPath(topFaces[top], VoidColor)
        val (lines, total) = topOf(top)
        val kindColor = if (layer.kind == ImpactKind.SPARSE) InfillColor else ShellColor
        val iron = layer.ironing.isNotEmpty() && t >= buildEnd
        val traceEnd = if (iron) 0.86f else 1f
        val f = when {
            t < buildEnd -> within
            else -> ((t - buildEnd) / (traceEnd - buildEnd)).coerceIn(0f, 1f)
        }
        val wallsCount = layer.walls.size
        // Dinding dulu (warna dinding), lalu isian/padat.
        val head = traced(lines, total * f, wallsCount, WallColor, kindColor, stroke)
        var nozzle = head
        if (iron) {
            val (il, itotal) = ironOf(top)
            val fi = ((t - traceEnd) / (1f - traceEnd)).coerceIn(0f, 1f)
            val ih = traced(il, itotal * fi, 0, IronColor.copy(alpha = 0.55f), IronColor.copy(alpha = 0.55f), thin)
            if (fi > 0f) nozzle = ih
        }
        nozzle?.let { drawNozzle(it, iso.k) }
    }
}

private fun lengthOf(pts: FloatArray): Float {
    var s = 0f
    for (k in 1 until pts.size / 2) {
        val dx = pts[2 * k] - pts[2 * k - 2]; val dy = pts[2 * k + 1] - pts[2 * k - 1]
        s += kotlin.math.sqrt(dx * dx + dy * dy)
    }
    return s
}

private fun project(xy: DoubleArray, iso: Iso, z: Double): FloatArray {
    val out = FloatArray(xy.size)
    for (k in 0 until xy.size / 2) {
        out[2 * k] = iso.x(xy[2 * k], xy[2 * k + 1])
        out[2 * k + 1] = iso.y(xy[2 * k], xy[2 * k + 1], z)
    }
    return out
}

private fun polylinePath(lines: List<DoubleArray>, iso: Iso, z: Double): Path? {
    if (lines.isEmpty()) return null
    val p = Path()
    for (l in lines) {
        if (l.size < 4) continue
        p.moveTo(iso.x(l[0], l[1]), iso.y(l[0], l[1], z))
        for (k in 1 until l.size / 2) p.lineTo(iso.x(l[2 * k], l[2 * k + 1]), iso.y(l[2 * k], l[2 * k + 1], z))
    }
    return p
}

/**
 * Gambar [lines] sampai panjang [upTo] (px); [firstCount] polyline pertama memakai [first], sisanya [rest].
 * Mengembalikan posisi ujung (nozzle).
 */
private fun DrawScope.traced(lines: List<FloatArray>, upTo: Float, firstCount: Int, first: Color, rest: Color, stroke: Stroke): Offset? {
    var remain = upTo
    val a = Path(); val b = Path()
    var head: Offset? = null
    outer@ for ((idx, l) in lines.withIndex()) {
        if (l.size < 4) continue
        val p = if (idx < firstCount) a else b
        p.moveTo(l[0], l[1])
        head = Offset(l[0], l[1])
        for (k in 1 until l.size / 2) {
            val x0 = l[2 * k - 2]; val y0 = l[2 * k - 1]; val x1 = l[2 * k]; val y1 = l[2 * k + 1]
            val len = kotlin.math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
            if (remain <= len) {
                val f = if (len > 0f) remain / len else 0f
                val x = x0 + (x1 - x0) * f; val y = y0 + (y1 - y0) * f
                p.lineTo(x, y)
                head = Offset(x, y)
                break@outer
            }
            p.lineTo(x1, y1)
            head = Offset(x1, y1)
            remain -= len
        }
    }
    drawPath(a, first, style = stroke)
    drawPath(b, rest, style = stroke)
    return head
}

/** Nozzle kecil (kerucut kuningan + blok) di titik cetak. */
private fun DrawScope.drawNozzle(tip: Offset, k: Float) {
    val u = max(4f, k * 1.1f)
    val cone = Path().apply {
        moveTo(tip.x - 0.9f * u, tip.y - 1.8f * u)
        lineTo(tip.x + 0.9f * u, tip.y - 1.8f * u)
        lineTo(tip.x + 0.25f * u, tip.y)
        lineTo(tip.x - 0.25f * u, tip.y)
        close()
    }
    drawRect(Color(0xFF8A97A8), Offset(tip.x - 1.6f * u, tip.y - 3.4f * u), androidx.compose.ui.geometry.Size(3.2f * u, 1.6f * u))
    drawPath(cone, Color(0xFFD6A84E))
    drawCircle(SharxGreen.copy(alpha = 0.35f), 0.9f * u, tip)
}

