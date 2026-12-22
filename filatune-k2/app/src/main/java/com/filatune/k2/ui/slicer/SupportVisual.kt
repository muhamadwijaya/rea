package com.filatune.k2.ui.slicer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.model.SupportSettings
import com.filatune.k2.backend.slicer.InterfacePattern
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportPattern
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.backend.slicer.SupportType
import com.filatune.k2.ui.components.loopPhase
import com.filatune.k2.ui.theme.Amber
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** Bagian support yang sedang diubah pengguna: ilustrasi menyorot & memberi ukuran pada bagian ini. */
enum class SupportFocus(val caption: String) {
    STYLE("Gaya support"),
    THRESHOLD("Threshold angle"),
    PLATE("On build plate only"),
    SMALL("Remove small overhangs"),
    BRIDGES("Don't support bridges"),
    PATTERN("Base pattern"),
    SPACING("Base pattern spacing"),
    ANGLE("Pattern angle"),
    WALLS("Support wall loops"),
    EXPANSION("Normal support expansion"),
    TOP_Z("Top Z distance"),
    BOTTOM_Z("Bottom Z distance"),
    XY("Support/object XY distance"),
    TOP_IFACE("Top interface layers"),
    BOTTOM_IFACE("Bottom interface layers"),
    IFACE_PATTERN("Interface pattern"),
    IFACE_SPACING("Top interface spacing"),
    TREE_ANGLE("Branch angle"),
    TREE_DISTANCE("Branch distance"),
    TREE_DIAMETER("Branch diameter"),
    TREE_TIP("Tip diameter"),
    FOOT("Support foot"),
    RAFT("Raft"),
}

private val ModelColor = Color(0xFF8DA2BB)
private val Iface = Amber
private val FootColor = Color(0xFF5AD1C9)
private val Hi = Color(0xFFFFE066)

/** Nilai yang dipakai gambar (pilihan pengguna atau profil filamen), dianimasikan saat berubah. */
private class Shown(
    val topZ: Float, val bottomZ: Float, val xy: Float, val spacing: Float, val angle: Float, val expansion: Float,
    val topIface: Float, val bottomIface: Float, val ifaceSpacing: Float, val branchAngle: Float, val branchDistance: Float,
    val branchDiameter: Float, val tip: Float, val threshold: Float, val raft: Float, val foot: Float, val footMargin: Float,
)

@Composable
private fun a(v: Double): Float = animateFloatAsState(v.toFloat(), tween(450), label = "v").value

@Composable
private fun shown(o: SupportOptions, profile: SupportSettings?): Shown {
    val topZ = o.topZ ?: profile?.topZ ?: 0.2
    return Shown(
        topZ = a(topZ), bottomZ = a(o.bottomZ ?: topZ), xy = a(o.xyDistance ?: profile?.xyDistance ?: 0.35),
        spacing = a(o.patternSpacing), angle = a(o.patternAngle.toDouble()), expansion = a(o.expansion),
        topIface = a((o.topInterfaceLayers ?: profile?.topInterfaceLayers ?: 2).toDouble()),
        bottomIface = a((o.bottomInterfaceLayers ?: profile?.bottomInterfaceLayers ?: 0).toDouble()),
        ifaceSpacing = a(o.interfaceSpacing), branchAngle = a(o.tree.branchAngle.toDouble()),
        branchDistance = a(o.tree.branchDistance), branchDiameter = a(o.tree.branchDiameter), tip = a(o.tree.tipDiameter),
        threshold = a(o.thresholdAngle.toDouble()), raft = a(o.raftLayers.toDouble()),
        foot = a(if (o.raftLayers > 0) 0.0 else o.footLayers.toDouble()), footMargin = a(o.footMargin),
    )
}

/**
 * Ilustrasi animasi support & raft: kiri = tampak samping (support tumbuh dari plat ke overhang),
 * kanan = tampak atas bagian yang sedang diubah (pola, antarmuka, ujung cabang, foot).
 * Setiap perubahan nilai langsung menggeser gambar, dan bagian [focus] disorot beserta ukurannya.
 */
@Composable
fun SupportVisual(o: SupportOptions, profile: SupportSettings?, focus: SupportFocus, modifier: Modifier = Modifier) {
    val s = shown(o, profile)
    val phase by loopPhase(0f, 1f, 4200, label = "support")
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val desc = "Animasi support: ${focus.caption} · " + supportSummary(o)
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Navy950).semantics { contentDescription = desc }) {
            val split = size.width * 0.64f
            clipRect(0f, 0f, split, size.height) { drawSide(o, s, focus, phase, measurer, Size(split, size.height)) }
            drawLine(TextLow.copy(alpha = 0.4f), Offset(split, 8f), Offset(split, size.height - 8f), strokeWidth = 1f)
            val inset = Rect(split + 8f, 22f, size.width - 8f, size.height - 8f)
            clipRect(inset.left, 0f, inset.right, size.height) { drawTop(o, s, focus, phase, measurer, inset) }
            label(measurer, focus.caption, Offset(10f, 6f), Hi)
    }
}

// --------------------------------------------------------------------- Tampak samping

/** Gambar samping lengkap; juga dipakai kartu gaya (tanpa teks & sorotan). */
internal fun DrawScope.drawSupportSide(o: SupportOptions, phase: Float, area: Size) {
    drawSide(o, staticShown(o), null, phase, null, area)
}

private fun staticShown(o: SupportOptions) = Shown(
    topZ = (o.topZ ?: 0.2).toFloat(), bottomZ = (o.bottomZ ?: o.topZ ?: 0.2).toFloat(), xy = (o.xyDistance ?: 0.35).toFloat(),
    spacing = o.patternSpacing.toFloat(), angle = o.patternAngle.toFloat(), expansion = o.expansion.toFloat(),
    topIface = (o.topInterfaceLayers ?: 2).toFloat(), bottomIface = (o.bottomInterfaceLayers ?: 0).toFloat(),
    ifaceSpacing = o.interfaceSpacing.toFloat(), branchAngle = o.tree.branchAngle.toFloat(), branchDistance = o.tree.branchDistance.toFloat(),
    branchDiameter = o.tree.branchDiameter.toFloat(), tip = o.tree.tipDiameter.toFloat(), threshold = o.thresholdAngle.toFloat(),
    raft = o.raftLayers.toFloat(), foot = if (o.raftLayers > 0) 0f else o.footLayers.toFloat(), footMargin = o.footMargin.toFloat(),
)

private fun DrawScope.drawSide(o: SupportOptions, s: Shown, focus: SupportFocus?, phase: Float, tm: TextMeasurer?, area: Size) {
    val w = area.width; val h = area.height
    val small = tm == null
    val pulse = 0.55f + 0.45f * sin(phase * 2 * PI.toFloat() * 2)
    fun hi(f: SupportFocus) = focus == f
    val plateY = h - if (small) 6f else 12f
    drawLine(TextLow, Offset(4f, plateY), Offset(w - 4f, plateY), strokeWidth = 3f)
    val unit = if (small) 2f else 3f
    val raftH = if (s.raft > 0.01f) unit * (1.2f + s.raft) else 0f
    val footH = if (s.foot > 0.01f && o.enabled) unit * 0.9f * s.foot else 0f
    val base = plateY - raftH
    // Model: batang tengah + lengan kiri datar + lengan kanan bersudut 45° di bawahnya.
    val cx = w * 0.5f
    val stemW = w * 0.10f
    val armTop = h * if (small) 0.14f else 0.2f
    val armBottom = h * if (small) 0.32f else 0.38f
    val leftX = w * 0.08f
    val rightX = w * 0.92f
    val stemL = cx - stemW / 2; val stemR = cx + stemW / 2
    val model = Path().apply {
        moveTo(leftX, armTop); lineTo(rightX, armTop); lineTo(rightX, armBottom)
        // Bawah lengan kanan miring 45° turun ke batang.
        val slopeDrop = min(rightX - stemR, base - armBottom) * 0.55f
        lineTo(stemR + slopeDrop, armBottom); lineTo(stemR, armBottom + slopeDrop)
        lineTo(stemR, base); lineTo(stemL, base); lineTo(stemL, armBottom); lineTo(leftX, armBottom); close()
    }
    if (raftH > 0) {
        val rx0 = (if (o.enabled) leftX else stemL) - unit * 2; val rx1 = (if (o.enabled) rightX else stemR) + unit * 2
        drawRect(Iface.copy(alpha = if (hi(SupportFocus.RAFT)) 0.5f + 0.4f * pulse else 0.6f), Offset(rx0, base), Size(rx1 - rx0, raftH))
        var y = base + unit
        while (y < plateY) { drawLine(Iface, Offset(rx0, y), Offset(rx1, y), strokeWidth = 1f); y += unit }
        if (tm != null && hi(SupportFocus.RAFT)) dim(tm, Offset(rx1 + 2f, base), Offset(rx1 + 2f, plateY), "${o.raftLayers} layer", vertical = true)
    }
    drawPath(model, ModelColor)
    if (!o.enabled) {
        if (tm != null) label(tm, "Tanpa support: lengan model jatuh/melendut", Offset(leftX, armBottom + 8f), TextLow)
        return
    }
    // Pertumbuhan: support tumbuh dari plat ke atas selama 60% siklus, lalu ditahan.
    val grow = if (focus == null) 1f else min(1f, phase / 0.6f)
    val zPx = (if (small) 14f else 30f)
    val gapTop = armBottom + s.topZ * zPx
    val xyPx = s.xy * (if (small) 8f else 14f)
    val expand = s.expansion * (if (small) 3f else 6f)
    val colL = leftX - if (o.type == SupportType.NORMAL) expand else 0f
    val colR = stemL - xyPx
    val bottomY = base - footH
    val visibleTop = bottomY - (bottomY - gapTop) * grow
    val support: DrawScope.() -> Unit = {
        // Kiri: di bawah lengan datar.
        drawStyle(o, s, colL, colR, gapTop, bottomY, unit, small, focus, pulse)
        // Kanan: lereng 45° hanya disupport bila threshold > 45°.
        if (s.threshold > 45f) {
            val a = ((s.threshold - 45f) / 35f).coerceIn(0f, 1f)
            val x0 = stemR + xyPx; val x1 = rightX
            if (o.style.usesNodes && o.type == SupportType.TREE) {
                drawTree(o, s, x0 + (x1 - x0) * 0.35f, x1, gapTop, bottomY, small, focus, pulse, alpha = a)
            } else {
                drawColumn(o, s, x0 + (x1 - x0) * 0.45f, x1, gapTop, bottomY, unit, small, focus, pulse, alpha = a)
            }
        }
        if (footH > 0) drawFoot(o, s, colL, colR, stemR + xyPx, rightX, bottomY, footH, unit, hi(SupportFocus.FOOT), pulse)
    }
    // Bentuk akhir tampak samar selama support "tumbuh", jadi awal siklus animasi tidak kosong.
    if (grow < 1f) faded(GHOST_ALPHA) { clipRect(0f, 0f, w, visibleTop) { support() } }
    clipRect(0f, visibleTop, w, h) { support() }
    if (tm == null) return
    // Ukuran & sorotan sesuai bagian yang diubah.
    when (focus) {
        SupportFocus.TOP_Z -> {
            drawRect(Hi.copy(alpha = 0.35f * pulse), Offset(colL, armBottom), Size(colR - colL, gapTop - armBottom + 1f))
            dim(tm, Offset(colL - 4f, armBottom), Offset(colL - 4f, gapTop), "${f2(o.topZ ?: (s.topZ.toDouble()))} mm", vertical = true)
        }
        SupportFocus.XY -> {
            drawRect(Hi.copy(alpha = 0.35f * pulse), Offset(colR, gapTop), Size(stemL - colR, bottomY - gapTop))
            dim(tm, Offset(colR, (gapTop + bottomY) / 2), Offset(stemL, (gapTop + bottomY) / 2), "${f2(s.xy.toDouble())} mm", vertical = false)
        }
        SupportFocus.THRESHOLD -> {
            // Busur sudut di lereng: overhang lebih landai dari sudut ini → disupport.
            val pivot = Offset(stemR, armBottom + min(rightX - stemR, base - armBottom) * 0.55f)
            val r = 34f
            drawArc(Hi, 0f, -s.threshold, false, Offset(pivot.x - r, pivot.y - r), Size(2 * r, 2 * r), style = Stroke(2f))
            val rad = s.threshold * PI / 180
            drawLine(Hi, pivot, Offset(pivot.x + (r + 10f) * cos(rad).toFloat(), pivot.y - (r + 10f) * sin(rad).toFloat()), strokeWidth = 2f)
            drawLine(Hi.copy(alpha = 0.6f), pivot, Offset(pivot.x + r + 12f, pivot.y), strokeWidth = 1f)
            label(tm, "${o.thresholdAngle}° " + if (o.thresholdAngle > 45) "→ lereng 45° disupport" else "→ lereng 45° tanpa support", Offset(stemR + 6f, plateY - 16f), Hi)
        }
        SupportFocus.EXPANSION -> if (o.type == SupportType.NORMAL && expand > 0.5f) {
            drawRect(Hi.copy(alpha = 0.35f * pulse), Offset(colL, gapTop), Size(expand, bottomY - gapTop))
            dim(tm, Offset(colL, gapTop - 6f), Offset(leftX, gapTop - 6f), "${f1(o.expansion)} mm", vertical = false)
        }
        SupportFocus.TOP_IFACE -> label(tm, "${s.topIface.roundToInt()} layer rapat di bawah model", Offset(colL, plateY - 16f), Hi)
        SupportFocus.FOOT -> label(
            tm,
            if (o.raftLayers > 0) "Raft aktif: foot tidak dipakai" else if (o.footLayers == 0) "Foot mati" else "${o.footLayers} layer padat di plat",
            Offset(colL, plateY - 16f), Hi,
        )
        SupportFocus.PLATE -> label(tm, if (o.onPlateOnly) "Hanya berdiri di plat" else "Boleh berdiri di atas model", Offset(colL, plateY - 16f), Hi)
        SupportFocus.BOTTOM_Z, SupportFocus.BOTTOM_IFACE -> label(
            tm, if (o.onPlateOnly) "Berlaku saat support berdiri di atas model" else "Celah ${f2(s.bottomZ.toDouble())} mm + ${s.bottomIface.roundToInt()} layer alas",
            Offset(colL, plateY - 16f), Hi,
        )
        else -> {}
    }
}

private fun DrawScope.drawStyle(
    o: SupportOptions, s: Shown, x0: Float, x1: Float, top: Float, bottom: Float, unit: Float, small: Boolean,
    focus: SupportFocus?, pulse: Float,
) {
    when {
        o.type == SupportType.TREE && o.style == SupportStyle.TREE_HYBRID -> {
            val mid = (x0 + x1) / 2
            drawColumn(o, s, x0, mid - 3f, top, bottom, unit, small, focus, pulse)
            drawTree(o, s, mid + 3f, x1, top, bottom, small, focus, pulse)
        }
        o.type == SupportType.TREE -> drawTree(o, s, x0, x1, top, bottom, small, focus, pulse)
        o.style == SupportStyle.PILLAR -> drawPillars(o, s, x0, x1, top, bottom, unit, small, focus, pulse)
        else -> drawColumn(o, s, x0, x1, top, bottom, unit, small, focus, pulse)
    }
}

private fun DrawScope.ifaceBand(o: SupportOptions, s: Shown, x0: Float, x1: Float, top: Float, unit: Float, focus: SupportFocus?, pulse: Float): Float {
    val ih = unit * 0.9f * s.topIface
    if (ih <= 0.2f) return top
    val on = focus == SupportFocus.TOP_IFACE || focus == SupportFocus.IFACE_SPACING || focus == SupportFocus.IFACE_PATTERN
    drawRect(Iface.copy(alpha = if (on) 0.55f + 0.45f * pulse else 0.85f), Offset(x0, top), Size(x1 - x0, ih))
    // Celah antarmuka terlihat sebagai garis gelap.
    if (s.ifaceSpacing > 0.05f) {
        var x = x0 + 2f
        val pitch = 3f + s.ifaceSpacing * 4f
        while (x < x1) { drawLine(Navy950.copy(alpha = 0.6f), Offset(x, top), Offset(x, top + ih), strokeWidth = 1f); x += pitch }
    }
    return top + ih
}

private fun DrawScope.drawColumn(
    o: SupportOptions, s: Shown, x0: Float, x1: Float, top: Float, bottom: Float, unit: Float, small: Boolean,
    focus: SupportFocus?, pulse: Float, alpha: Float = 1f,
) {
    if (x1 - x0 < 2f || bottom - top < 2f) return
    val g = SharxGreen.copy(alpha = alpha)
    val grid = o.style == SupportStyle.GRID || o.style == SupportStyle.BLOCK
    val l = if (grid) x0 - 2f else x0; val r = if (grid) x1 + 2f else x1
    val bodyTop = ifaceBand(o, s, l, r, top, unit, focus, pulse)
    val walls = if (o.pattern == SupportPattern.HOLLOW) max(1, o.wallLoops) else o.wallLoops
    val wallHi = focus == SupportFocus.WALLS
    for (k in 0 until walls) {
        val inset = k * 2.5f
        drawRect(
            (if (wallHi) Hi.copy(alpha = pulse) else g), Offset(l + inset, bodyTop + inset),
            Size(r - l - 2 * inset, bottom - bodyTop - inset), style = Stroke(1.4f),
        )
    }
    if (o.pattern == SupportPattern.HOLLOW) return
    val patHi = focus == SupportFocus.SPACING || focus == SupportFocus.PATTERN
    val c = if (patHi) Hi.copy(alpha = 0.5f + 0.5f * pulse) else g.copy(alpha = 0.8f * alpha)
    val pitch = s.spacing * (if (small) 2.2f else 4f)
    when (o.pattern) {
        SupportPattern.ZIGZAG -> {
            val p = Path(); var x = l + pitch / 2; var up = true
            p.moveTo(x, bottom)
            while (x < r) { p.lineTo(x, if (up) bodyTop else bottom); x += pitch; p.lineTo(min(x, r), if (up) bodyTop else bottom); up = !up }
            drawPath(p, c, style = Stroke(1.3f))
        }
        SupportPattern.GYROID -> {
            var x = l + pitch / 2
            while (x < r) {
                val p = Path(); p.moveTo(x, bodyTop)
                var y = bodyTop
                while (y < bottom) { y += 2f; p.lineTo(x + sin((y - bodyTop) / pitch * 2f) * pitch * 0.3f, y) }
                drawPath(p, c, style = Stroke(1.3f)); x += pitch
            }
        }
        SupportPattern.CONCENTRIC -> {
            var inset = 2f
            while (inset < (r - l) / 2) {
                drawRect(c, Offset(l + inset, bodyTop + inset), Size(r - l - 2 * inset, bottom - bodyTop - inset), style = Stroke(1.1f))
                inset += pitch * 0.7f
            }
        }
        else -> {
            var x = l + pitch / 2
            while (x < r) { drawLine(c, Offset(x, bodyTop), Offset(x, bottom), strokeWidth = 1.4f); x += pitch }
            if (o.pattern == SupportPattern.RECTILINEAR_GRID) {
                var y = bodyTop + pitch / 2
                while (y < bottom) { drawLine(c.copy(alpha = c.alpha * 0.6f), Offset(l, y), Offset(r, y), strokeWidth = 1f); y += pitch }
            }
        }
    }
}

private fun DrawScope.drawPillars(
    o: SupportOptions, s: Shown, x0: Float, x1: Float, top: Float, bottom: Float, unit: Float, small: Boolean,
    focus: SupportFocus?, pulse: Float,
) {
    val bodyTop = ifaceBand(o, s, x0, x1, top, unit, focus, pulse)
    val pitch = s.branchDistance * (if (small) 2.4f else 4.2f)
    val dia = s.branchDiameter * (if (small) 1.6f else 2.6f)
    val c = if (focus == SupportFocus.TREE_DIAMETER || focus == SupportFocus.TREE_DISTANCE) Hi.copy(alpha = 0.5f + 0.5f * pulse) else SharxGreen
    var x = x0 + dia / 2
    while (x <= x1 - dia / 2 + 0.1f) {
        drawRect(c, Offset(x - dia / 2, bodyTop), Size(dia, bottom - bodyTop))
        x += max(pitch, dia + 2f)
    }
}

private fun DrawScope.drawTree(
    o: SupportOptions, s: Shown, x0: Float, x1: Float, top: Float, bottom: Float, small: Boolean,
    focus: SupportFocus?, pulse: Float, alpha: Float = 1f,
) {
    if (x1 - x0 < 4f) return
    val organic = o.style == SupportStyle.ORGANIC
    val k = if (small) 1f else 1.6f
    val tip = (s.tip * 1.4f * k).coerceIn(1.2f, 7f)
    val trunk = (s.branchDiameter * (if (organic) 2.0f else 1.5f) * k).coerceIn(2.5f, 18f)
    val trunkX = (x0 + x1) / 2
    // Sudut cabang besar → cabang lebih cepat menyatu (titik temu lebih tinggi).
    val reach = (x1 - x0) / 2
    val drop = (reach / tan(s.branchAngle.coerceIn(15f, 75f) * PI.toFloat() / 180f)).coerceIn(6f, (bottom - top) * 0.85f)
    val mergeY = top + drop
    val tips = ((x1 - x0) / (s.branchDistance * (if (small) 2.4f else 4f))).roundToInt().coerceIn(2, 7)
    val hiAngle = focus == SupportFocus.TREE_ANGLE
    val hiTip = focus == SupportFocus.TREE_TIP || focus == SupportFocus.TREE_DISTANCE
    val g = SharxGreen.copy(alpha = alpha)
    for (i in 0 until tips) {
        val tx = x0 + (x1 - x0) * (i + 0.5f) / tips
        val col = if (hiAngle) Hi.copy(alpha = (0.5f + 0.5f * pulse) * alpha) else g
        if (organic) {
            val p = Path().apply { moveTo(tx, top); quadraticTo(tx, (top + mergeY) / 2, trunkX, mergeY) }
            drawPath(p, col, style = Stroke((tip + trunk) / 2.4f, cap = StrokeCap.Round))
        } else {
            drawLine(col, Offset(tx, top), Offset(trunkX, mergeY), strokeWidth = tip, cap = StrokeCap.Round)
        }
        if (hiTip) drawCircle(Hi.copy(alpha = pulse * alpha), tip * 0.9f + 1f, Offset(tx, top))
    }
    val trunkCol = if (focus == SupportFocus.TREE_DIAMETER) Hi.copy(alpha = (0.5f + 0.5f * pulse) * alpha) else g
    if (organic) {
        val p = Path().apply {
            moveTo(trunkX - trunk * 0.35f, mergeY); lineTo(trunkX + trunk * 0.35f, mergeY)
            lineTo(trunkX + trunk * 0.6f, bottom); lineTo(trunkX - trunk * 0.6f, bottom); close()
        }
        drawPath(p, trunkCol)
    } else {
        drawLine(trunkCol, Offset(trunkX, mergeY), Offset(trunkX, bottom), strokeWidth = trunk)
    }
}

private fun DrawScope.drawFoot(
    o: SupportOptions, s: Shown, lx0: Float, lx1: Float, rx0: Float, rx1: Float, y: Float, hgt: Float, unit: Float,
    highlight: Boolean, pulse: Float,
) {
    val m = s.footMargin * 2f
    val c = if (highlight) FootColor.copy(alpha = 0.55f + 0.45f * pulse) else FootColor.copy(alpha = 0.85f)
    val rightUsed = s.threshold > 45f
    if (o.footConnect && rightUsed) {
        drawRect(c, Offset(lx0 - m, y), Size(rx1 + m - (lx0 - m), hgt))
    } else {
        drawRect(c, Offset(lx0 - m, y), Size(lx1 - lx0 + 2 * m, hgt))
        if (rightUsed) drawRect(c, Offset(rx0 + (rx1 - rx0) * 0.35f - m, y), Size((rx1 - rx0) * 0.65f + 2 * m, hgt))
    }
    var yy = y + unit * 0.9f
    while (yy < y + hgt - 0.5f) { drawLine(Navy950.copy(alpha = 0.5f), Offset(lx0 - m, yy), Offset(rx1 + m, yy), strokeWidth = 0.8f); yy += unit * 0.9f }
}

// --------------------------------------------------------------------- Tampak atas

private fun DrawScope.drawTop(o: SupportOptions, s: Shown, focus: SupportFocus, phase: Float, tm: TextMeasurer, r: Rect) {
    val title: String
    val pulse = 0.55f + 0.45f * sin(phase * 2 * PI.toFloat() * 2)
    val box = Rect(r.left + 6f, r.top + 4f, r.right - 6f, r.bottom - 20f)
    drawRoundRect(TextLow.copy(alpha = 0.18f), box.topLeft, box.size, CornerRadius(8f))
    if (!o.enabled) {
        label(tm, "Tampak atas", Offset(r.left, r.bottom - 16f), TextLow)
        return
    }
    when (focus) {
        SupportFocus.IFACE_PATTERN, SupportFocus.IFACE_SPACING, SupportFocus.TOP_IFACE -> {
            title = "Antarmuka: ${o.interfacePattern.label}"
            interfaceTile(o.interfacePattern, s.ifaceSpacing, box, Iface, phase)
        }
        SupportFocus.TREE_DISTANCE, SupportFocus.TREE_TIP, SupportFocus.TREE_DIAMETER, SupportFocus.TREE_ANGLE -> {
            title = if (o.style == SupportStyle.PILLAR) "Tiang tiap ${f1(s.branchDistance.toDouble())} mm" else "Ujung tiap ${f1(s.branchDistance.toDouble())} mm"
            val pitch = s.branchDistance * 4f
            val dot = (if (o.style == SupportStyle.PILLAR) s.branchDiameter else s.tip) * 2.2f
            drawRoundRect(ModelColor.copy(alpha = 0.35f), box.topLeft, box.size, CornerRadius(6f))
            var x = box.left + pitch / 2
            while (x < box.right) {
                var y = box.top + pitch / 2
                while (y < box.bottom) { drawCircle(SharxGreen.copy(alpha = 0.6f + 0.4f * pulse), dot.coerceIn(1.5f, 14f), Offset(x, y)); y += pitch }
                x += pitch
            }
        }
        SupportFocus.FOOT -> {
            title = if (o.footConnect) "Foot tersambung" else "Foot terpisah"
            // Tiga kaki support (titik hijau) dan alas foot di bawahnya; tersambung = satu alas.
            val feet = listOf(Offset(box.left + box.width * 0.25f, box.top + box.height * 0.3f), Offset(box.left + box.width * 0.7f, box.top + box.height * 0.35f), Offset(box.left + box.width * 0.45f, box.top + box.height * 0.75f))
            val rad = 7f + s.footMargin * 3f
            val footOn = o.footLayers > 0 && o.raftLayers == 0
            if (footOn) {
                if (o.footConnect) {
                    val p = Path().apply { moveTo(feet[0].x, feet[0].y); lineTo(feet[1].x, feet[1].y); lineTo(feet[2].x, feet[2].y); close() }
                    drawPath(p, FootColor.copy(alpha = 0.75f))
                    drawPath(p, FootColor.copy(alpha = 0.75f), style = Stroke(rad * 2, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                } else {
                    feet.forEach { drawCircle(FootColor.copy(alpha = 0.75f), rad, it) }
                }
            }
            feet.forEach { drawCircle(SharxGreen, 5f, it) }
        }
        SupportFocus.XY -> {
            title = "Jarak XY ${f2(s.xy.toDouble())} mm"
            val model = Rect(box.center.x - box.width * 0.18f, box.top + 8f, box.center.x + box.width * 0.18f, box.bottom - 8f)
            val gap = s.xy * 14f
            drawRect(SharxGreen.copy(alpha = 0.7f), box.topLeft + Offset(4f, 4f), Size(box.width - 8f, box.height - 8f))
            drawRect(Navy950, Offset(model.left - gap, model.top - gap), Size(model.width + 2 * gap, model.height + 2 * gap))
            drawRect(Hi.copy(alpha = 0.3f * pulse), Offset(model.left - gap, model.top - gap), Size(model.width + 2 * gap, model.height + 2 * gap))
            drawRect(ModelColor, model.topLeft, model.size)
        }
        else -> {
            title = "${o.pattern.label} · ${o.patternAngle}°"
            patternTile(o.pattern, s.spacing, s.angle, o.wallLoops, box, if (focus == SupportFocus.PATTERN || focus == SupportFocus.SPACING || focus == SupportFocus.ANGLE) Hi else SharxGreen, phase)
        }
    }
    label(tm, title, Offset(r.left, r.bottom - 16f), TextHigh)
}

/** Tile tampak atas pola isi support; dipakai juga oleh kartu pola. */
internal fun DrawScope.patternTile(p: SupportPattern, spacing: Float, angleDeg: Float, walls: Int, box: Rect, color: Color, phase: Float) {
    clipRect(box.left, box.top, box.right, box.bottom) {
        val pitch = spacing * (box.width / 22f).coerceIn(2.2f, 6f)
        val loops = if (p == SupportPattern.HOLLOW) max(1, walls) else walls
        for (k in 0 until loops) drawRect(color, box.topLeft + Offset(2f + k * 3f, 2f + k * 3f), Size(box.width - 4f - 6f * k, box.height - 4f - 6f * k), style = Stroke(1.5f))
        val inner = Rect(box.left + 3f * loops + 2f, box.top + 3f * loops + 2f, box.right - 3f * loops - 2f, box.bottom - 3f * loops - 2f)
        // Garis digambar bertahap (seperti nozzle lewat) mengikuti fase, di atas pola utuh yang samar.
        val reveal = (phase * 1.4f).coerceAtMost(1f)
        fun lines(c: Color, r: Float) = when (p) {
            SupportPattern.HOLLOW -> {}
            SupportPattern.CONCENTRIC -> {
                var inset = 0f
                while (inset < min(inner.width, inner.height) / 2) {
                    drawRect(c.copy(alpha = c.alpha * 0.85f), inner.topLeft + Offset(inset, inset), Size(inner.width - 2 * inset, inner.height - 2 * inset), style = Stroke(1.3f))
                    inset += pitch
                }
            }
            SupportPattern.GYROID -> hatchLines(inner, angleDeg, pitch, c, r, wave = true)
            SupportPattern.RECTILINEAR_GRID -> {
                hatchLines(inner, angleDeg, pitch, c, r)
                hatchLines(inner, angleDeg + 90f, pitch, c.copy(alpha = c.alpha * 0.7f), r)
            }
            SupportPattern.ZIGZAG -> hatchLines(inner, angleDeg, pitch, c, r, zig = true)
            SupportPattern.RECTILINEAR -> hatchLines(inner, angleDeg, pitch, c, r)
        }
        if (reveal < 1f) lines(color.copy(alpha = GHOST_ALPHA), 1f)
        lines(color, reveal)
    }
}

/** Tile tampak atas pola antarmuka. */
internal fun DrawScope.interfaceTile(p: InterfacePattern, spacing: Float, box: Rect, color: Color, phase: Float) {
    clipRect(box.left, box.top, box.right, box.bottom) {
        val pitch = 3f + spacing * 5f
        val reveal = (phase * 1.4f).coerceAtMost(1f)
        when (p) {
            InterfacePattern.RECTILINEAR -> {
                if (reveal < 1f) hatchLines(box, 90f, pitch, color.copy(alpha = GHOST_ALPHA), 1f)
                hatchLines(box, 90f, pitch, color, reveal)
            }
            InterfacePattern.INTERLACED -> hatchLines(box, if (phase % 0.5f < 0.25f) 0f else 90f, pitch, color, 1f)
            InterfacePattern.GRID -> {
                if (reveal < 1f) {
                    hatchLines(box, 0f, pitch * 2, color.copy(alpha = GHOST_ALPHA), 1f)
                    hatchLines(box, 90f, pitch * 2, color.copy(alpha = GHOST_ALPHA), 1f)
                }
                hatchLines(box, 0f, pitch * 2, color, reveal); hatchLines(box, 90f, pitch * 2, color, reveal)
            }
            InterfacePattern.CONCENTRIC -> {
                var inset = 2f
                while (inset < min(box.width, box.height) / 2) {
                    drawRect(color, box.topLeft + Offset(inset, inset), Size(box.width - 2 * inset, box.height - 2 * inset), style = Stroke(1.3f))
                    inset += pitch
                }
            }
        }
    }
}

private fun DrawScope.hatchLines(box: Rect, angleDeg: Float, pitch: Float, color: Color, reveal: Float, wave: Boolean = false, zig: Boolean = false) {
    val a = angleDeg * PI.toFloat() / 180f
    val dx = cos(a); val dy = sin(a)
    val nx = -dy; val ny = dx
    val c = box.center
    val half = (box.width + box.height)
    var d = -half
    var index = 0
    var prevEnd: Offset? = null
    val count = (2 * half / pitch).toInt().coerceAtLeast(1)
    while (d <= half) {
        if (index > count * reveal) break
        val o = Offset(c.x + nx * d, c.y + ny * d)
        val flip = zig && index % 2 == 1
        val p0 = Offset(o.x - dx * half, o.y - dy * half)
        val p1 = Offset(o.x + dx * half, o.y + dy * half)
        val (s0, s1) = if (flip) p1 to p0 else p0 to p1
        if (wave) {
            val path = Path(); var t = 0f; var first = true
            while (t <= 1f) {
                val bx = s0.x + (s1.x - s0.x) * t; val by = s0.y + (s1.y - s0.y) * t
                val w = sin(t * 2 * half / pitch * 1.2f) * pitch * 0.35f
                if (first) { path.moveTo(bx + nx * w, by + ny * w); first = false } else path.lineTo(bx + nx * w, by + ny * w)
                t += 0.01f
            }
            drawPath(path, color.copy(alpha = 0.85f), style = Stroke(1.3f))
        } else {
            drawLine(color.copy(alpha = 0.85f), s0, s1, strokeWidth = 1.3f)
        }
        if (zig) prevEnd?.let { drawLine(color.copy(alpha = 0.6f), it, s0, strokeWidth = 1.1f) }
        prevEnd = s1
        d += pitch; index++
    }
}

/** Kekuatan bayangan bentuk akhir yang tampak selama animasi "tumbuh". */
private const val GHOST_ALPHA = 0.22f

/** Gambar [block] dengan transparansi [alpha] sebagai satu lapisan (tumpang tindih tidak menebal). */
private inline fun DrawScope.faded(alpha: Float, block: DrawScope.() -> Unit) {
    val canvas = drawContext.canvas
    canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { this.alpha = alpha })
    try { block() } finally { canvas.restore() }
}

// --------------------------------------------------------------------- Teks & ukuran

private fun DrawScope.label(tm: TextMeasurer, text: String, at: Offset, color: Color) {
    drawText(tm, text, at, TextStyle(color = color, fontSize = 10.sp))
}

private fun DrawScope.dim(tm: TextMeasurer, a: Offset, b: Offset, text: String, vertical: Boolean) {
    drawLine(Hi, a, b, strokeWidth = 1.5f)
    val tick = 4f
    if (vertical) {
        drawLine(Hi, Offset(a.x - tick, a.y), Offset(a.x + tick, a.y), strokeWidth = 1.5f)
        drawLine(Hi, Offset(b.x - tick, b.y), Offset(b.x + tick, b.y), strokeWidth = 1.5f)
        label(tm, text, Offset(a.x + 6f, (a.y + b.y) / 2 - 6f), Hi)
    } else {
        drawLine(Hi, Offset(a.x, a.y - tick), Offset(a.x, a.y + tick), strokeWidth = 1.5f)
        drawLine(Hi, Offset(b.x, b.y - tick), Offset(b.x, b.y + tick), strokeWidth = 1.5f)
        label(tm, text, Offset(min(a.x, b.x), a.y - 16f), Hi)
    }
}

private fun f1(x: Double) = String.format(Locale.US, "%.1f", x)
private fun f2(x: Double) = String.format(Locale.US, "%.2f", x)
