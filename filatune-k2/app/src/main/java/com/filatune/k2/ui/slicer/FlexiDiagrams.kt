package com.filatune.k2.ui.slicer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.filatune.k2.backend.slicer.FlexiCutShape
import com.filatune.k2.backend.slicer.FlexiDistribution
import com.filatune.k2.backend.slicer.FlexiJoint
import com.filatune.k2.backend.slicer.FlexiLayout
import com.filatune.k2.backend.slicer.FlexiMotion
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPreset
import com.filatune.k2.backend.slicer.FlexiPrintMode
import com.filatune.k2.backend.slicer.FlexiSurface
import com.filatune.k2.backend.slicer.FlexiTile
import com.filatune.k2.ui.components.loopPhase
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
import com.filatune.k2.ui.theme.Violet
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Warna bagian (ruas/ubin/cincin) bergiliran. */
internal val PartColors = listOf(SharxGreen, Cyan, Amber, Violet, Coral, Mint, Color(0xFF7DD3FC), Color(0xFFFDE68A))

internal fun partColor(i: Int) = PartColors[((i % PartColors.size) + PartColors.size) % PartColors.size]

internal fun jointColor(j: FlexiJoint) = when (j) {
    FlexiJoint.PIN -> Amber
    FlexiJoint.BALL -> Coral
    FlexiJoint.HINGE -> Cyan
    FlexiJoint.SLIDE -> Violet
    FlexiJoint.RING -> Mint
    FlexiJoint.RATCHET -> Color(0xFFFB923C)
    FlexiJoint.UNIVERSAL -> Color(0xFF7DD3FC)
    FlexiJoint.LIVING -> Color(0xFFFDE68A)
    FlexiJoint.SNAP -> Color(0xFFF472B6)
}

internal fun mm2(v: Double) = String.format(Locale.US, "%.2f", v).replace('.', ',')

private const val TAU = (2 * PI).toFloat()

/** Fase bersama 0..2π untuk semua animasi Flexi. */
@Composable
internal fun flexiPhase(): State<Float> = loopPhase(0f, TAU, 3200, "flexi")

/** Kanvas latar diagram dengan sudut membulat. */
@Composable
private fun DiagramCanvas(modifier: Modifier, description: String, draw: DrawScope.() -> Unit) {
    Canvas(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Navy800)
            .semantics { contentDescription = description },
        onDraw = draw,
    )
}

// ------------------------------------------------------------------ skema tata letak

/** Parameter gambar skema (dipakai kartu preset & diagram segmentasi). */
internal data class Schematic(
    val layout: FlexiLayout,
    val segments: Int,
    val density: Int,
    val cut: FlexiCutShape,
    val tile: FlexiTile,
    val joint: FlexiJoint,
    val motion: FlexiMotion,
    val distribution: FlexiDistribution,
    val angle: Float,
    val gap: Float,
    val surface: FlexiSurface = FlexiSurface.NONE,
)

internal fun FlexiOptions.schematic(gap: Float = visualGap.toFloat()) =
    Schematic(layout, segments, density, cut, tile, joint, motion, distribution, flexAngle.toFloat(), gap, surface)

internal fun FlexiPreset.schematic() =
    Schematic(layout, segments, if (density > 0) density else 4, cut, tile, joint, motion, distribution, 40f, 0.3f, surface)

/** Profil garis potong: geser-x untuk y ∈ [-1, 1]. */
private fun cutProfile(c: FlexiCutShape, y: Float): Float = when (c) {
    FlexiCutShape.STRAIGHT -> 0f
    FlexiCutShape.CHEVRON -> 1f - abs(y)
    FlexiCutShape.WAVE -> 0.6f * sin(y * PI.toFloat() * 1.5f)
    FlexiCutShape.ZIGZAG -> { val t = ((y + 1f) * 1.5f) % 1f; if (t < 0.5f) t * 2f - 0.5f else 1.5f - t * 2f }
    FlexiCutShape.ARC -> 1f - y * y
    FlexiCutShape.STEP -> if (y < 0f) 0.6f else -0.6f
}

private fun lengths(n: Int, d: FlexiDistribution): FloatArray {
    val w = FloatArray(n) { k ->
        val t = if (n == 1) 0f else k / (n - 1f)
        when (d) {
            FlexiDistribution.EVEN -> 1f
            FlexiDistribution.TAPER -> 1.3f - 0.7f * t
            FlexiDistribution.CENTER -> 0.65f + 0.7f * abs(t - 0.5f) * 2f
        }
    }
    val s = w.sum()
    return FloatArray(n) { w[it] / s }
}

/** Gambar skema tata letak di kotak [size] dengan fase [t] (0..2π) dan kekuatan gerak [amount] (0..1). */
internal fun DrawScope.drawSchematic(s: Schematic, t: Float, amount: Float = 1f, gapPx: Float = 3f) {
    when (s.layout) {
        FlexiLayout.CHAIN -> drawChain(s, t, amount, gapPx)
        FlexiLayout.GRID -> drawGrid(s, t, amount, gapPx)
        FlexiLayout.RADIAL -> drawRadial(s, t, amount, gapPx)
        FlexiLayout.RINGS -> drawRings(s, t, amount, gapPx)
        FlexiLayout.BANDS -> drawBands(s, t, amount, gapPx)
        FlexiLayout.SPIRAL -> drawSpiral(s, t, amount, gapPx)
    }
}

private fun DrawScope.drawChain(s: Schematic, t: Float, amount: Float, gapPx: Float) {
    val n = s.segments.coerceIn(2, 24)
    val total = size.width * 0.84f
    val ls = lengths(n, s.distribution).map { it * total }
    val h0 = min(size.height * 0.34f, total / n * 1.6f + 10f)
    val amp = Math.toRadians(s.angle / 2.0).toFloat() * amount
    val e = h0 * 0.28f
    // Kinematika maju: sudut tiap sendi mengikuti gerak (gelombang / tekuk serentak / bertahap).
    val angles = FloatArray(n) { k ->
        if (k == 0) 0f else when (s.motion) {
            FlexiMotion.BEND -> amp * 0.6f * sin(t)
            FlexiMotion.ROTATE -> amp * 0.6f * (floor(sin(t) * 3f + 0.5f) / 3f)
            FlexiMotion.FOLD, FlexiMotion.EXPAND, FlexiMotion.SLIDE -> 0f
            else -> amp * 0.7f * sin(t - k * 0.9f)
        }
    }
    val slide = if (s.motion == FlexiMotion.SLIDE) gapPx * 1.5f * (0.5f + 0.5f * sin(t)) * amount else 0f
    val fold = if (s.motion == FlexiMotion.FOLD) (0.5f + 0.5f * sin(t)) * amount else 0f
    var x = 0f
    var y = 0f
    var a = 0f
    val frames = ArrayList<FloatArray>(n)
    for (k in 0 until n) {
        a += angles[k]
        frames += floatArrayOf(x, y, a)
        val len = ls[k] * (1f - 0.35f * fold * (k % 2)) + slide
        x += len * cos(a)
        y += len * sin(a)
    }
    val minX = min(frames.minOf { it[0] }, x)
    val maxX = max(frames.maxOf { it[0] }, x)
    val minY = min(frames.minOf { it[1] }, y)
    val maxY = max(frames.maxOf { it[1] }, y)
    val ox = (size.width - (maxX - minX)) / 2 - minX
    val oy = size.height / 2 - (minY + maxY) / 2
    for (k in 0 until n) {
        val f = frames[k]
        val len = ls[k] * (1f - 0.35f * fold * (k % 2))
        val taper = if (s.distribution == FlexiDistribution.TAPER) 1f - 0.45f * k / n else 1f
        val h = h0 * taper
        translate(ox + f[0], oy + f[1]) {
            rotate(Math.toDegrees(f[2].toDouble()).toFloat(), pivot = Offset.Zero) {
                val p = Path()
                val steps = 12
                for (i in 0..steps) {
                    val yy = -1f + 2f * i / steps
                    val px = if (k == 0) -h * 0.25f * (1f - yy * yy) else gapPx / 2 + e * cutProfile(s.cut, yy)
                    if (i == 0) p.moveTo(px, yy * h / 2) else p.lineTo(px, yy * h / 2)
                }
                for (i in steps downTo 0) {
                    val yy = -1f + 2f * i / steps
                    val px = if (k == n - 1) len + h * 0.3f * (1f - yy * yy) else len - gapPx / 2 + e * cutProfile(s.cut, yy)
                    p.lineTo(px, yy * h / 2)
                }
                p.close()
                val c = partColor(k)
                drawPath(p, c.copy(alpha = 0.85f))
                drawPath(p, Color.Black.copy(alpha = 0.3f), style = Stroke(1.2f))
                if (s.surface != FlexiSurface.NONE) {
                    for (i in 1..2) drawLine(Color.Black.copy(alpha = 0.25f), Offset(len * i / 3f, -h / 2.6f), Offset(len * i / 3f + e * 0.6f, 0f), 1f)
                }
                if (k > 0) drawJointMark(s.joint, Offset(e * cutProfile(s.cut, 0f), 0f), h, t)
            }
        }
    }
}

/** Penanda sendi pada skema (pin, bola, engsel, alur, ratchet, snap, living). */
private fun DrawScope.drawJointMark(j: FlexiJoint, c: Offset, h: Float, t: Float) {
    val col = jointColor(j)
    val r = h * 0.16f
    when (j) {
        FlexiJoint.HINGE -> drawRect(col, Offset(c.x - r * 0.6f, c.y - h * 0.42f), Size(r * 1.2f, h * 0.84f), style = Stroke(1.5f))
        FlexiJoint.LIVING -> drawLine(col, Offset(c.x, c.y + h * 0.42f), Offset(c.x, c.y + h * 0.5f), 3f, StrokeCap.Round)
        FlexiJoint.SLIDE -> {
            drawRoundRect(col, Offset(c.x - r * 1.8f, c.y - r), Size(r * 3.6f, r * 2f), androidx.compose.ui.geometry.CornerRadius(r), style = Stroke(1.5f))
            drawCircle(col, r * 0.6f, Offset(c.x + r * 0.8f * sin(t), c.y))
        }
        FlexiJoint.BALL -> { drawCircle(col, r * 1.2f, c, style = Stroke(1.5f)); drawCircle(col, r * 0.8f, c) }
        FlexiJoint.RATCHET -> {
            drawCircle(col, r * 1.2f, c, style = Stroke(1.5f))
            for (i in 0 until 8) {
                val a = TAU * i / 8 + t * 0.3f
                drawLine(col, c + Offset(cos(a) * r * 0.6f, sin(a) * r * 0.6f), c + Offset(cos(a) * r * 1.1f, sin(a) * r * 1.1f), 1.5f)
            }
        }
        FlexiJoint.SNAP -> { drawCircle(col, r * 1.1f, c, style = Stroke(1.5f)); drawCircle(col, r * 0.5f, c) }
        FlexiJoint.UNIVERSAL -> { drawCircle(col, r, c, style = Stroke(1.5f)); drawLine(col, c - Offset(0f, r * 1.6f), c + Offset(0f, r * 1.6f), 1.5f) }
        else -> { drawCircle(col, r * 1.1f, c, style = Stroke(1.5f)); drawCircle(col, r * 0.5f, c) }
    }
}

private fun tilePolys(tile: FlexiTile, cols: Int, rows: Int, w: Float, h: Float): List<List<Offset>> {
    val cw = w / cols
    val ch = h / rows
    val out = ArrayList<List<Offset>>()
    fun jitter(i: Int, j: Int): Offset {
        if (i <= 0 || j <= 0 || i >= cols || j >= rows) return Offset(i * cw, j * ch)
        val r = ((i * 73856093) xor (j * 19349663)) and 0xffff
        return Offset(i * cw + (r % 100 - 50) / 100f * cw * 0.5f, j * ch + ((r / 100) % 100 - 50) / 100f * ch * 0.5f)
    }
    when (tile) {
        FlexiTile.SQUARE -> for (j in 0 until rows) for (i in 0 until cols) out += listOf(Offset(i * cw, j * ch), Offset((i + 1) * cw, j * ch), Offset((i + 1) * cw, (j + 1) * ch), Offset(i * cw, (j + 1) * ch))
        FlexiTile.BRICK -> for (j in 0 until rows) {
            val off = if (j % 2 == 1) cw / 2 else 0f
            for (i in -1 until cols) {
                val x0 = max(0f, i * cw + off)
                val x1 = min(w, (i + 1) * cw + off)
                if (x1 - x0 > 1f) out += listOf(Offset(x0, j * ch), Offset(x1, j * ch), Offset(x1, (j + 1) * ch), Offset(x0, (j + 1) * ch))
            }
        }
        FlexiTile.HEX -> {
            val r = min(cw, ch) * 0.62f
            val dx = r * sqrt(3f)
            val dy = r * 1.5f
            var j = 0
            var y = r
            while (y < h + r * 0.5f) {
                var x = if (j % 2 == 1) dx else dx / 2
                while (x < w + dx * 0.5f) {
                    out += List(6) { k -> val a = PI.toFloat() / 6 + k * PI.toFloat() / 3; Offset(x + r * cos(a), y + r * sin(a)) }
                    x += dx
                }
                y += dy
                j++
            }
        }
        FlexiTile.DIAMOND -> for (j in 0..rows) for (i in 0..cols) {
            val cx = i * cw + if (j % 2 == 1) cw / 2 else 0f
            val cy = j * ch
            out += listOf(Offset(cx, cy - ch / 2), Offset(cx + cw / 2, cy), Offset(cx, cy + ch / 2), Offset(cx - cw / 2, cy))
        }
        FlexiTile.TRIANGLE -> for (j in 0 until rows) for (i in 0 until cols) {
            val a = Offset(i * cw, j * ch); val b = Offset((i + 1) * cw, j * ch); val c = Offset((i + 1) * cw, (j + 1) * ch); val d = Offset(i * cw, (j + 1) * ch)
            if ((i + j) % 2 == 0) { out += listOf(a, b, c); out += listOf(a, c, d) } else { out += listOf(a, b, d); out += listOf(b, c, d) }
        }
        FlexiTile.VORONOI -> for (j in 0 until rows) for (i in 0 until cols) out += listOf(jitter(i, j), jitter(i + 1, j), jitter(i + 1, j + 1), jitter(i, j + 1))
    }
    return out
}

private fun inset(poly: List<Offset>, d: Float): List<Offset> {
    val cx = poly.sumOf { it.x.toDouble() }.toFloat() / poly.size
    val cy = poly.sumOf { it.y.toDouble() }.toFloat() / poly.size
    return poly.map { p ->
        val v = p - Offset(cx, cy)
        val l = v.getDistance().coerceAtLeast(1e-3f)
        Offset(cx, cy) + v * ((l - d).coerceAtLeast(l * 0.3f) / l)
    }
}

private fun DrawScope.drawGrid(s: Schematic, t: Float, amount: Float, gapPx: Float) {
    val cols = s.segments.coerceIn(2, 12)
    val rows = s.density.coerceIn(1, 8)
    val w = size.width * 0.84f
    val h = min(size.height * 0.84f, w * rows / cols * 1.1f)
    val ox = (size.width - w) / 2
    val oy = (size.height - h) / 2
    val clip = Rect(ox, oy, ox + w, oy + h)
    val amp = s.angle / 8f * amount
    val polys = tilePolys(s.tile, cols, rows, w, h)
    polys.forEachIndexed { idx, poly ->
        val q = inset(poly, gapPx / 2).map { it + Offset(ox, oy) }
        val c = Offset(q.sumOf { it.x.toDouble() }.toFloat() / q.size, q.sumOf { it.y.toDouble() }.toFloat() / q.size)
        if (!clip.contains(c)) return@forEachIndexed
        val wave = sin(t - (c.x + c.y) / size.width * 6f)
        val lift = when (s.motion) {
            FlexiMotion.EXPAND -> 1f + 0.06f * wave * amount
            else -> 1f
        }
        rotate(amp * wave, pivot = c) {
            val p = Path()
            q.forEachIndexed { i, pt ->
                val v = c + (pt - c) * lift
                val cl = Offset(v.x.coerceIn(clip.left, clip.right), v.y.coerceIn(clip.top, clip.bottom))
                if (i == 0) p.moveTo(cl.x, cl.y) else p.lineTo(cl.x, cl.y)
            }
            p.close()
            drawPath(p, partColor(idx).copy(alpha = 0.8f))
            drawPath(p, Color.Black.copy(alpha = 0.3f), style = Stroke(1f))
        }
    }
    // Sendi di beberapa sisi bersama (titik kecil).
    val cw = w / cols
    val ch = h / rows
    for (j in 0 until rows) for (i in 1 until cols) drawCircle(jointColor(s.joint), 2.2f, Offset(ox + i * cw, oy + (j + 0.5f) * ch))
}

private fun DrawScope.drawRadial(s: Schematic, t: Float, amount: Float, gapPx: Float) {
    val c = center
    val R = min(size.width, size.height) * 0.46f
    val hub = R * 0.34f
    val petals = s.density.coerceIn(3, 16)
    val rows = s.segments.coerceIn(1, 4)
    val a = Math.toRadians(s.angle.toDouble()).toFloat() * (0.5f + 0.5f * sin(t)) * amount
    val k = 1f - 0.5f * (1f - cos(a))
    // Hub n-gon.
    val hp = Path()
    for (i in 0..petals) {
        val ang = TAU * i / petals - PI.toFloat() / 2
        val p = c + Offset(cos(ang), sin(ang)) * hub
        if (i == 0) hp.moveTo(p.x, p.y) else hp.lineTo(p.x, p.y)
    }
    hp.close()
    drawPath(hp, partColor(0).copy(alpha = 0.85f))
    val half = PI.toFloat() / petals
    for (i in 0 until petals) {
        val ang = TAU * i / petals - PI.toFloat() / 2 + half
        for (r in 0 until rows) {
            val r0 = hub + gapPx + (R - hub) * r / rows
            val r1 = hub + (R - hub) * (r + 1) / rows - gapPx
            val f = k * (1f - 0.12f * r)
            val p = Path()
            val spread = half - gapPx / max(r0, 1f)
            val pts = listOf(
                ang - spread to r0, ang + spread to r0, ang + spread * 0.7f to r1, ang - spread * 0.7f to r1,
            )
            pts.forEachIndexed { idx, (an, rr) ->
                val rad = hub + (rr - hub) * f
                val q = c + Offset(cos(an), sin(an)) * rad
                if (idx == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y)
            }
            p.close()
            drawPath(p, partColor(1 + i % 6 + r).copy(alpha = 0.8f))
            drawPath(p, Color.Black.copy(alpha = 0.3f), style = Stroke(1f))
        }
        drawCircle(jointColor(s.joint), 2.2f, c + Offset(cos(ang), sin(ang)) * hub)
    }
}

private fun DrawScope.drawRings(s: Schematic, t: Float, amount: Float, gapPx: Float) {
    val n = s.segments.coerceIn(2, 8)
    if (s.joint == FlexiJoint.SLIDE) {
        // Teleskop dari samping: tabung bertingkat yang memanjang.
        val baseW = size.width * 0.6f
        val hh = size.height * 0.8f / n
        val ext = (0.5f + 0.5f * sin(t)) * amount
        for (k in 0 until n) {
            val w = baseW * (1f - k.toFloat() / (n + 1))
            val y = size.height * 0.9f - hh * (k + 1) - ext * hh * 0.7f * k
            drawRect(partColor(k).copy(alpha = 0.85f), Offset((size.width - w) / 2, y), Size(w, hh + if (k == 0) 0f else hh * 0.6f))
            drawRect(Color.Black.copy(alpha = 0.3f), Offset((size.width - w) / 2, y), Size(w, hh), style = Stroke(1f))
        }
        return
    }
    val R = min(size.width, size.height) * 0.45f
    for (k in n - 1 downTo 0) {
        val r1 = R * (k + 1) / n
        val r0 = if (k == 0) 0f else R * k / n + gapPx
        val rot = 40f * sin(t + k) * amount * if (k % 2 == 0) 1f else -1f
        rotate(rot, pivot = center) {
            drawCircle(partColor(k).copy(alpha = 0.85f), r1, center)
            if (r0 > 0) drawCircle(Navy800, r0 - 0.01f, center)
            drawCircle(Navy900, 2.5f, center + Offset(r1 - (r1 - r0) / 2, 0f))
        }
        if (k > 0) drawCircle(jointColor(s.joint), R * k / n + gapPx / 2, center, style = Stroke(1f))
    }
}

private fun DrawScope.drawBands(s: Schematic, t: Float, amount: Float, gapPx: Float) {
    val n = s.segments.coerceIn(2, 10)
    val R = min(size.width, size.height) * 0.45f
    val c = center
    drawCircle(Navy700, R, c)
    for (k in 0 until n) {
        val y0 = -R + 2 * R * k / n
        val y1 = -R + 2 * R * (k + 1) / n
        val ym = (y0 + y1) / 2
        val rw = sqrt(max(0f, R * R - ym * ym))
        val p = Path()
        val steps = 16
        for (i in 0..steps) {
            val yy = y0 + (y1 - y0) * i / steps + if (i == 0) gapPx / 2 else 0f
            val xx = sqrt(max(0f, R * R - yy * yy))
            if (i == 0) p.moveTo(c.x - xx, c.y + yy) else p.lineTo(c.x - xx, c.y + yy)
        }
        for (i in steps downTo 0) {
            val yy = y0 + (y1 - y0) * i / steps - if (i == steps) gapPx / 2 else 0f
            val xx = sqrt(max(0f, R * R - yy * yy))
            p.lineTo(c.x + xx, c.y + yy)
        }
        p.close()
        drawPath(p, partColor(k).copy(alpha = 0.8f))
        // Penanda putar pita: bergerak mengelilingi sumbu tegak.
        val th = t * (if (k % 2 == 0) 1f else -1f) * amount + k
        val alpha = if (cos(th) > 0) 0.9f else 0.25f
        drawLine(Navy900.copy(alpha = alpha), Offset(c.x + rw * sin(th), c.y + y0 + gapPx), Offset(c.x + rw * sin(th), c.y + y1 - gapPx), 2.5f)
        if (k > 0) drawLine(jointColor(s.joint).copy(alpha = 0.7f), Offset(c.x - sqrt(max(0f, R * R - y0 * y0)), c.y + y0), Offset(c.x + sqrt(max(0f, R * R - y0 * y0)), c.y + y0), 1f)
    }
    drawLine(Amber, Offset(c.x, c.y - R * 0.9f), Offset(c.x, c.y + R * 0.9f), 2f)
}

private fun DrawScope.drawSpiral(s: Schematic, t: Float, amount: Float, gapPx: Float) {
    val c = center
    val R = min(size.width, size.height) * 0.45f
    val breathe = 1f + 0.06f * sin(t) * amount
    drawCircle(partColor(0).copy(alpha = 0.85f), R, c)
    val turns = s.segments.coerceIn(2, 12)
    val arms = s.density.coerceIn(1, 3)
    val r0 = R * 0.12f
    for (a in 0 until arms) {
        val p = Path()
        val steps = 160
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val th = u * turns * TAU + a * TAU / arms + t * 0.25f * amount
            val r = (r0 + (R - r0) * u) * breathe
            val q = c + Offset(cos(th), sin(th)) * min(r, R)
            if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y)
        }
        drawPath(p, Navy800, style = Stroke(gapPx.coerceAtLeast(1.5f) * 1.4f, cap = StrokeCap.Round))
    }
    drawCircle(jointColor(s.joint), 2.5f, c)
}

// ------------------------------------------------------------------ kartu preset

@Composable
internal fun PresetThumb(p: FlexiPreset, phase: State<Float>, modifier: Modifier) {
    val s = p.schematic()
    DiagramCanvas(modifier, "Pratinjau preset ${p.label}") { drawSchematic(s, phase.value, 0.8f, 2f) }
}

/** Skema segmentasi yang mengikuti pilihan (tata letak, jumlah, pola, ubin, sebaran, celah visual). */
@Composable
internal fun SegmentDiagram(o: FlexiOptions, phase: State<Float>, modifier: Modifier) {
    val gap by animateFloatAsState(o.visualGap.toFloat(), tween(400), label = "gap")
    val angle by animateFloatAsState(o.flexAngle.toFloat(), tween(400), label = "angle")
    val s = o.schematic().copy(angle = angle)
    DiagramCanvas(modifier, "Skema ${o.layout.label}: ${o.segments} bagian") {
        drawSchematic(s, phase.value, 0.6f, 2f + gap * 6f)
    }
}

// ------------------------------------------------------------------ sendi

/** Potongan sendi terpilih: celah mekanis & retensi beranimasi saat nilainya diubah, bagian bergerak sesuai sendi. */
@Composable
internal fun JointDiagram(o: FlexiOptions, phase: State<Float>, modifier: Modifier) {
    val c by animateFloatAsState(o.clearance.toFloat(), tween(450), label = "clear")
    val ret by animateFloatAsState(o.retention.toFloat(), tween(450), label = "ret")
    val ang by animateFloatAsState(o.flexAngle.toFloat(), tween(450), label = "ang")
    val travel by animateFloatAsState(o.travel.toFloat(), tween(450), label = "travel")
    val tm = rememberTextMeasurer(cacheSize = 16)
    DiagramCanvas(modifier, "Sendi ${o.joint.label}, celah ${mm2(o.clearance)} mm") {
        val t = phase.value
        val u = min(size.width / 2f, size.height) / 15f // px per mm (diperbesar)
        val gap = c * u * 3f
        val outer = SharxGreen.copy(alpha = 0.85f)
        val inner = Cyan.copy(alpha = 0.9f)
        val jc = jointColor(o.joint)
        // Kiri: tampak atas (gerak); kanan: penampang samping (penahan).
        val left = Offset(size.width * 0.27f, size.height * 0.52f)
        val right = Offset(size.width * 0.74f, size.height * 0.52f)
        val rp = u * 2.2f
        val swing = Math.toRadians(ang / 2.0).toFloat() * sin(t)
        when (o.joint) {
            FlexiJoint.PIN, FlexiJoint.RATCHET, FlexiJoint.SNAP, FlexiJoint.UNIVERSAL -> {
                drawRect(outer, Offset(left.x - rp * 2.6f, left.y - rp * 1.6f), Size(rp * 2.6f, rp * 3.2f))
                drawCircle(outer, rp + gap + u * 0.8f, left)
                drawCircle(Navy800, rp + gap, left)
                rotate(Math.toDegrees(swing.toDouble()).toFloat(), pivot = left) {
                    drawRect(inner, Offset(left.x, left.y - rp * 0.8f), Size(rp * 2.8f, rp * 1.6f))
                    if (o.joint == FlexiJoint.RATCHET) {
                        for (i in 0 until 10) {
                            val a = TAU * i / 10
                            drawLine(inner, left + Offset(cos(a), sin(a)) * rp * 0.7f, left + Offset(cos(a), sin(a)) * (rp + gap * 0.3f), 3f)
                        }
                        drawCircle(inner, rp * 0.8f, left)
                    } else drawCircle(inner, rp, left)
                    if (o.joint == FlexiJoint.SNAP) drawCircle(Amber, rp * 0.35f, left)
                }
                // Penampang pin kerucut ganda (atau pin lurus + tonjolan snap).
                val h = rp * 2.6f
                drawRect(outer, Offset(right.x - rp * 2.2f, right.y - h), Size(rp * 4.4f, h * 2))
                val p = Path()
                val bulge = if (o.joint == FlexiJoint.SNAP) gap * 0.8f else 0f
                val cone = if (o.joint == FlexiJoint.SNAP) 0f else rp * 0.5f * ret
                p.moveTo(right.x - rp * 0.6f - cone, right.y - h)
                p.lineTo(right.x - rp * 0.6f, right.y - h * 0.15f)
                p.lineTo(right.x - rp * 0.6f - bulge, right.y)
                p.lineTo(right.x - rp * 0.6f, right.y + h * 0.15f)
                p.lineTo(right.x - rp * 0.6f - cone, right.y + h)
                p.lineTo(right.x + rp * 0.6f + cone, right.y + h)
                p.lineTo(right.x + rp * 0.6f, right.y + h * 0.15f)
                p.lineTo(right.x + rp * 0.6f + bulge, right.y)
                p.lineTo(right.x + rp * 0.6f, right.y - h * 0.15f)
                p.lineTo(right.x + rp * 0.6f + cone, right.y - h)
                p.close()
                drawPath(p, Navy800, style = Stroke(gap * 2f + 2f))
                drawPath(p, inner)
            }
            FlexiJoint.BALL -> {
                drawCircle(outer, rp * 1.4f + gap + u, left)
                drawCircle(Navy800, rp * 1.4f + gap, left)
                rotate(Math.toDegrees(swing.toDouble()).toFloat(), pivot = left) {
                    drawRect(inner, Offset(left.x, left.y - rp * 0.5f), Size(rp * 3f, rp))
                    drawCircle(inner, rp * 1.4f, left)
                }
                val tilt = Math.toRadians(o.tiltAngle / 2.0).toFloat() * sin(t * 1.3f)
                drawCircle(outer, rp * 1.4f + gap + u, right)
                drawCircle(Navy800, rp * 1.4f + gap, right)
                drawRect(Navy800, Offset(right.x + rp * 0.4f, right.y - rp * 0.9f), Size(rp * 3f, rp * 1.8f))
                rotate(Math.toDegrees(tilt.toDouble()).toFloat(), pivot = right) {
                    drawRect(inner, Offset(right.x, right.y - rp * 0.5f), Size(rp * 3f, rp))
                    drawCircle(inner, rp * 1.4f, right)
                }
                // Atap kerucut 45° (tanpa overhang datar).
                val roof = Path().apply { moveTo(right.x - rp * 1.4f, right.y - rp * 0.6f); lineTo(right.x, right.y - rp * 2f - gap); lineTo(right.x + rp * 0.2f, right.y - rp * 2f - gap) }
                drawPath(roof, jc, style = Stroke(2f))
            }
            FlexiJoint.HINGE, FlexiJoint.LIVING -> {
                val base = Offset(size.width * 0.5f, size.height * 0.7f)
                val w = size.width * 0.3f
                val th = u * 2.4f
                drawRect(outer, Offset(base.x - w - gap / 2, base.y - th), Size(w, th))
                val fold = Math.toRadians(ang.toDouble()).toFloat() * (0.5f + 0.5f * sin(t))
                val pivot = if (o.joint == FlexiJoint.LIVING) Offset(base.x, base.y) else Offset(base.x, base.y - th / 2)
                rotate(-Math.toDegrees(fold.toDouble()).toFloat(), pivot = pivot) {
                    drawRect(inner, Offset(base.x + gap / 2, base.y - th), Size(w, th))
                }
                if (o.joint == FlexiJoint.LIVING) {
                    drawLine(jc, Offset(base.x - gap, base.y - u * 0.3f), Offset(base.x + gap, base.y - u * 0.3f), u * 0.6f)
                } else {
                    drawCircle(Navy800, th / 2 + gap, pivot)
                    drawCircle(jc, th / 2, pivot)
                    drawCircle(Navy800, th * 0.18f, pivot)
                }
            }
            FlexiJoint.SLIDE -> {
                val slot = rp * 2f + travel * u * 0.6f
                drawRect(outer, Offset(left.x - slot - rp, left.y - rp * 2f), Size(slot * 2 + rp * 2, rp * 4f))
                drawRoundRect(Navy800, Offset(left.x - slot - gap, left.y - rp - gap), Size(slot * 2 + gap * 2, rp * 2 + gap * 2), androidx.compose.ui.geometry.CornerRadius(rp + gap))
                val px = left.x + (slot - rp) * sin(t)
                drawRect(inner, Offset(px, left.y - rp * 0.6f), Size(size.width * 0.18f, rp * 1.2f))
                drawCircle(inner, rp, Offset(px, left.y))
                drawLine(jc, Offset(left.x - slot + rp, left.y + rp * 2.6f), Offset(left.x + slot - rp, left.y + rp * 2.6f), 2f)
                label(tm, "geser ±${mm2(o.travel)} mm", Offset(left.x - slot, left.y + rp * 2.8f), TextMid)
                drawRect(outer, Offset(right.x - rp * 2f, right.y - rp * 2f), Size(rp * 4f, rp * 4f))
                drawCircle(Navy800, rp + gap, right)
                drawCircle(inner, rp, right)
            }
            FlexiJoint.RING -> {
                val R = min(size.width * 0.2f, size.height * 0.42f)
                rotate(Math.toDegrees(t.toDouble()).toFloat() * 0.25f, pivot = left) {
                    drawCircle(outer, R, left)
                    drawCircle(Navy800, R * 0.6f + gap, left)
                    drawCircle(inner, R * 0.6f, left)
                    drawCircle(Navy900, 3f, left + Offset(R * 0.8f, 0f))
                }
                // Penampang alur V yang mengunci cincin.
                val h = R
                drawRect(outer, Offset(right.x, right.y - h), Size(rp * 2.5f, h * 2))
                val v = rp * 0.8f * ret
                val p = Path().apply {
                    moveTo(right.x - rp * 2.5f, right.y - h)
                    lineTo(right.x, right.y - h); lineTo(right.x, right.y - v); lineTo(right.x + v, right.y); lineTo(right.x, right.y + v)
                    lineTo(right.x, right.y + h); lineTo(right.x - rp * 2.5f, right.y + h); close()
                }
                translate(-gap, 0f) { drawPath(p, inner) }
            }
        }
        label(tm, "celah ${mm2(o.clearance)} mm/sisi · retensi ${String.format(Locale.US, "%.1f", o.retention).replace('.', ',')}", Offset(8f, 6f), TextHigh)
        val range = o.joint.range
        val ok = o.clearance in range
        label(tm, "PRD ${mm2(range.start)}–${mm2(range.endInclusive)} mm", Offset(8f, size.height - 18f), if (ok) Mint else Amber)
    }
}

private fun DrawScope.label(tm: TextMeasurer, text: String, at: Offset, color: Color) {
    drawText(tm, text, at, TextStyle(color = color, fontSize = 10.sp))
}

// ------------------------------------------------------------------ celah

/**
 * Tiga ukuran yang dibedakan PRD: celah visual (garis potong di permukaan), celah mekanis (pin ↔ lubang) dan
 * retensi (bibir/kerucut penahan). Semua ukuran berubah halus saat slider digeser.
 */
@Composable
internal fun ClearanceDiagram(o: FlexiOptions, line: Double, layer: Double, modifier: Modifier) {
    val c by animateFloatAsState(o.clearance.toFloat(), tween(400), label = "c")
    val v by animateFloatAsState(o.visualGap.toFloat(), tween(400), label = "v")
    val r by animateFloatAsState(o.retention.toFloat(), tween(400), label = "r")
    val tm = rememberTextMeasurer(cacheSize = 16)
    DiagramCanvas(modifier, "Celah visual ${mm2(o.visualGap)} mm, mekanis ${mm2(o.clearance)} mm, retensi ${o.retention}") {
        val u = size.height / 9f // px per mm
        val midX = size.width * 0.5f
        val top = size.height * 0.2f
        val bottom = size.height * 0.92f
        val vg = v * u * 2f
        val cg = c * u * 2f
        // Bagian A (kiri) & B (kanan) dengan garis potong visual di atas.
        drawRect(SharxGreen.copy(alpha = 0.8f), Offset(16f, top), Size(midX - vg / 2 - 16f, bottom - top))
        drawRect(Cyan.copy(alpha = 0.8f), Offset(midX + vg / 2, top), Size(size.width - 16f - midX - vg / 2, bottom - top))
        // Pin B masuk ke lubang A dengan celah mekanis & kerucut penahan sepanjang retensi.
        val pinTop = top + (bottom - top) * 0.32f
        val pinBot = top + (bottom - top) * 0.78f
        val depth = u * (1.5f + r * 1.5f)
        val p = Path().apply {
            moveTo(midX + vg / 2, pinTop)
            lineTo(midX - depth, pinTop + (pinBot - pinTop) * 0.5f - u * 0.8f * r)
            lineTo(midX - depth, pinTop + (pinBot - pinTop) * 0.5f + u * 0.8f * r)
            lineTo(midX + vg / 2, pinBot)
            close()
        }
        drawPath(p, Navy800, style = Stroke(cg * 2f + 1f))
        drawPath(p, Cyan.copy(alpha = 0.9f))
        // Ukuran.
        drawLine(Amber, Offset(midX - vg / 2, top - 4f), Offset(midX + vg / 2, top - 4f), 2f)
        label(tm, "visual ${mm2(o.visualGap)}", Offset(midX - 30f, top - 20f), Amber)
        drawLine(Coral, Offset(midX - depth - cg, pinBot - 4f), Offset(midX - depth, pinBot - 4f), 2f)
        label(tm, "mekanis ${mm2(o.clearance)}", Offset(midX - depth - 80f, pinBot + 2f), Coral)
        drawLine(Violet, Offset(midX + vg / 2, (pinTop + pinBot) / 2), Offset(midX - depth, (pinTop + pinBot) / 2), 1.5f)
        label(tm, "retensi ${String.format(Locale.US, "%.1f", o.retention).replace('.', ',')}", Offset(midX + vg / 2 + 6f, (pinTop + pinBot) / 2 - 7f), Violet)
        // Pembanding: lebar garis & tinggi layer (celah < lebar garis bisa menyatu di slicer).
        drawLine(TextLow, Offset(16f, size.height - 4f), Offset(16f + line.toFloat() * u * 2f, size.height - 4f), 3f)
        label(tm, "garis ${mm2(line)} · layer ${mm2(layer)}", Offset(16f, 2f), TextMid)
    }
}

// ------------------------------------------------------------------ gerak

@Composable
internal fun MotionDiagram(o: FlexiOptions, phase: State<Float>, modifier: Modifier) {
    val ang by animateFloatAsState(o.flexAngle.toFloat(), tween(450), label = "a")
    val tilt by animateFloatAsState(o.tiltAngle.toFloat(), tween(450), label = "t")
    val travel by animateFloatAsState(o.travel.toFloat(), tween(450), label = "tr")
    val tm = rememberTextMeasurer(cacheSize = 16)
    DiagramCanvas(modifier, "Gerak ${o.motion.label}, rentang ${o.flexAngle.roundToInt()} derajat") {
        val t = phase.value
        val s = o.schematic().copy(angle = ang)
        when (o.motion) {
            FlexiMotion.FOLD -> {
                // Tampak samping: ruas terlipat di engsel datar seperti akordeon.
                val n = o.segments.coerceIn(2, 10)
                val len = size.width * 0.8f / n
                val a = Math.toRadians(ang.toDouble()).toFloat() * (0.5f + 0.5f * sin(t))
                var x = size.width * 0.1f
                var y = size.height * 0.7f
                var dir = 0f
                for (k in 0 until n) {
                    val d = if (k == 0) 0f else if (k % 2 == 1) -a else a
                    dir += d
                    val nx = x + len * cos(dir)
                    val ny = y + len * sin(dir)
                    drawLine(partColor(k), Offset(x, y), Offset(nx, ny), size.height * 0.1f, StrokeCap.Butt)
                    if (k > 0) drawCircle(jointColor(o.joint), 3f, Offset(x, y))
                    x = nx; y = ny
                }
            }
            FlexiMotion.MULTI -> {
                // Tekuk samping (atas) + naik-turun (bayangan) sekaligus.
                drawSchematic(s, t, 1f, 3f)
                val dy = Math.toRadians(tilt.toDouble()).toFloat() * size.height * 0.25f * sin(t * 1.3f)
                drawOval(Color.Black.copy(alpha = 0.25f), Offset(size.width * 0.1f, size.height * 0.82f + dy * 0.2f), Size(size.width * 0.8f, 8f + abs(dy) * 0.3f))
                label(tm, "tekuk ±${(ang / 2).roundToInt()}° · angguk ±${(tilt / 2).roundToInt()}°", Offset(8f, 4f), TextHigh)
            }
            FlexiMotion.SLIDE, FlexiMotion.EXPAND -> {
                drawSchematic(s.copy(motion = o.motion), t, 1f, 2f + travel * 1.5f)
                label(tm, "jarak ±${mm2(o.travel)} mm", Offset(8f, 4f), TextHigh)
            }
            else -> drawSchematic(s, t, 1f, 3f)
        }
        // Busur rentang gerak.
        if (o.motion in setOf(FlexiMotion.BEND, FlexiMotion.WAVE, FlexiMotion.ROTATE, FlexiMotion.FOLD, FlexiMotion.OPEN_CLOSE, FlexiMotion.TWIST)) {
            val r = size.height * 0.28f
            val c = Offset(size.width - r - 10f, r + 10f)
            drawArc(Amber.copy(alpha = 0.25f), -90f - ang / 2, ang, true, c - Offset(r, r), Size(r * 2, r * 2))
            val cur = -90f + ang / 2 * sin(t)
            drawLine(Amber, c, c + Offset(cos(Math.toRadians(cur.toDouble()).toFloat()), sin(Math.toRadians(cur.toDouble()).toFloat())) * r, 2f)
            label(tm, "${ang.roundToInt()}°", c + Offset(-10f, r * 0.2f), Amber)
        }
    }
}

// ------------------------------------------------------------------ mode cetak

@Composable
internal fun PrintModeDiagram(o: FlexiOptions, phase: State<Float>, modifier: Modifier) {
    val multi by animateFloatAsState(if (o.printMode == FlexiPrintMode.MULTI_PART) 1f else 0f, tween(600), label = "mp")
    DiagramCanvas(modifier, "Mode cetak ${o.printMode.label}") {
        val t = phase.value
        val plateY = size.height * 0.78f
        drawLine(TextLow, Offset(8f, plateY), Offset(size.width - 8f, plateY), 3f)
        val n = o.segments.coerceIn(3, 6)
        val w = size.width * 0.7f / n
        val h = size.height * 0.22f
        // Multi-part: bagian berjajar terpisah lalu bergerak merapat & terkunci snap; in-place: tercetak menyatu lalu ditekuk.
        val assemble = (0.5f + 0.5f * sin(t)) * multi
        for (k in 0 until n) {
            val spread = w * 0.55f * multi * (1f - assemble)
            val x = (size.width - n * w) / 2 + k * w + (k - (n - 1) / 2f) * spread
            val lift = (1f - multi) * (0.5f + 0.5f * sin(t - k * 0.8f)) * h * 0.6f
            val y = plateY - h - lift
            drawRoundRect(partColor(k).copy(alpha = 0.85f), Offset(x + 1.5f, y), Size(w - 3f, h), androidx.compose.ui.geometry.CornerRadius(4f))
            if (k > 0) {
                val col = if (multi > 0.5f) jointColor(FlexiJoint.SNAP) else jointColor(o.joint)
                drawCircle(col, 3f, Offset(x, y + h / 2))
            }
        }
    }
}

// ------------------------------------------------------------------ permukaan

@Composable
internal fun SurfaceDiagram(o: FlexiOptions, phase: State<Float>, modifier: Modifier) {
    val depth by animateFloatAsState(o.surfaceDepth.toFloat(), tween(400), label = "d")
    DiagramCanvas(modifier, "Pola permukaan ${o.surface.label}, kedalaman ${mm2(o.surfaceDepth)} mm") {
        val t = phase.value
        val c = Offset(size.width * 0.36f, size.height / 2)
        val R = size.height * 0.42f
        drawCircle(SharxGreen.copy(alpha = 0.8f), R, c)
        val stroke = Stroke(0.8f + depth * 2.2f)
        val groove = Navy900.copy(alpha = 0.35f + depth * 0.4f)
        clipCircle(c, R) {
            surfacePattern(o.surface, c, R, t, groove, stroke)
        }
        // Penampang: alur hanya di kulit luar, tidak menembus sendi.
        val x0 = size.width * 0.72f
        val wall = size.width * 0.2f
        drawRect(SharxGreen.copy(alpha = 0.6f), Offset(x0, size.height * 0.15f), Size(wall, size.height * 0.7f))
        val dpx = depth * size.height * 0.12f
        for (i in 0 until 4) {
            val y = size.height * (0.25f + i * 0.17f)
            val p = Path().apply { moveTo(x0, y - dpx * 0.6f); lineTo(x0 + dpx, y); lineTo(x0, y + dpx * 0.6f); close() }
            drawPath(p, Navy800)
        }
    }
}

private inline fun DrawScope.clipCircle(c: Offset, r: Float, block: DrawScope.() -> Unit) {
    val p = Path().apply { addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }
    drawContext.canvas.save()
    drawContext.canvas.clipPath(p)
    block()
    drawContext.canvas.restore()
}

private fun DrawScope.surfacePattern(s: FlexiSurface, c: Offset, R: Float, t: Float, col: Color, st: Stroke) {
    val step = R / 3.2f
    when (s) {
        FlexiSurface.NONE -> {}
        FlexiSurface.SCALE, FlexiSurface.FEATHER -> {
            var row = 0
            var y = c.y - R
            while (y < c.y + R + step) {
                var x = c.x - R + if (row % 2 == 1) step / 2 else 0f
                while (x < c.x + R + step) {
                    if (s == FlexiSurface.SCALE) drawArc(col, 0f, 180f, false, Offset(x - step / 2, y - step / 2), Size(step, step), style = st)
                    else { drawLine(col, Offset(x, y), Offset(x + step * 0.4f, y + step * 0.6f), st.width); drawLine(col, Offset(x, y), Offset(x - step * 0.4f, y + step * 0.6f), st.width) }
                    x += step
                }
                y += step * 0.6f
                row++
            }
        }
        FlexiSurface.HEX -> {
            val r = step * 0.55f
            var j = 0
            var y = c.y - R
            while (y < c.y + R + r) {
                var x = c.x - R + if (j % 2 == 1) r * sqrt(3f) / 2 else 0f
                while (x < c.x + R + r) {
                    val p = Path()
                    for (k in 0..6) { val a = PI.toFloat() / 6 + k * PI.toFloat() / 3; val q = Offset(x + r * cos(a), y + r * sin(a)); if (k == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y) }
                    drawPath(p, col, style = st)
                    x += r * sqrt(3f)
                }
                y += r * 1.5f
                j++
            }
        }
        FlexiSurface.VORONOI, FlexiSurface.GEOMETRIC, FlexiSurface.TRIANGLE -> {
            val polys = tilePolys(if (s == FlexiSurface.VORONOI) FlexiTile.VORONOI else FlexiTile.TRIANGLE, 5, 5, R * 2, R * 2)
            for (poly in polys) {
                val p = Path()
                poly.forEachIndexed { i, q -> val v = q + Offset(c.x - R, c.y - R); if (i == 0) p.moveTo(v.x, v.y) else p.lineTo(v.x, v.y) }
                p.close()
                drawPath(p, col, style = st)
            }
        }
        FlexiSurface.DIAMOND -> {
            var k = -6
            while (k <= 6) {
                drawLine(col, Offset(c.x + k * step - R * 2, c.y - R * 2), Offset(c.x + k * step + R * 2, c.y + R * 2), st.width)
                drawLine(col, Offset(c.x + k * step + R * 2, c.y - R * 2), Offset(c.x + k * step - R * 2, c.y + R * 2), st.width)
                k++
            }
        }
        FlexiSurface.WAVE -> for (j in -4..4) {
            val p = Path()
            for (i in 0..40) { val x = c.x - R + 2 * R * i / 40; val y = c.y + j * step * 0.7f + sin(i / 40f * TAU * 1.5f + t) * step * 0.2f; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
            drawPath(p, col, style = st)
        }
        FlexiSurface.LATITUDE -> for (j in -3..3) drawLine(col, Offset(c.x - R, c.y + j * step * 0.9f), Offset(c.x + R, c.y + j * step * 0.9f), st.width)
        FlexiSurface.LONGITUDE -> for (j in 0 until 6) {
            val ph = j * PI.toFloat() / 6 + t * 0.2f
            val w = abs(cos(ph)) * R
            drawOval(col, Offset(c.x - w, c.y - R), Size(w * 2, R * 2), style = st)
        }
        FlexiSurface.SPIRAL -> {
            val p = Path()
            for (i in 0..200) { val u = i / 200f; val a = u * TAU * 4 + t * 0.3f; val q = c + Offset(cos(a), sin(a)) * (R * u); if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y) }
            drawPath(p, col, style = st)
        }
        FlexiSurface.PUZZLE -> {
            for (j in -2..2) for (i in -2..2) {
                val x = c.x + i * step * 1.2f
                val y = c.y + j * step * 1.2f
                drawRect(col, Offset(x - step * 0.6f, y - step * 0.6f), Size(step * 1.2f, step * 1.2f), style = st)
                drawCircle(col, step * 0.18f, Offset(x + step * 0.6f, y), style = st)
            }
        }
    }
}
