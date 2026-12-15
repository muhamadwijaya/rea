package com.filatune.k2.ui.slicer

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.LayerOutline
import com.filatune.k2.backend.slicer.SliceStage
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.StopButton
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Tahap yang ditampilkan sebagai langkah (PREPARE hanya sesaat, jadi tidak diberi langkah sendiri). */
private val STEPS = listOf(SliceStage.CONTOURS, SliceStage.WALLS, SliceStage.SUPPORT, SliceStage.PATHS, SliceStage.PREVIEW)

/**
 * Kartu progres slicing: model digambar bertumpuk layer demi layer saat dipotong, lalu garis pindai
 * dan "nozzle" bergerak di layer yang sedang diproses, plus langkah tahap, persen, waktu, dan tombol batal.
 * Semua animasi berjalan di fase gambar (drawWithCache), jadi tidak memicu penyusunan ulang layar.
 */
@Composable
fun SliceProgressCard(state: SliceProgressState, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier = modifier, accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Membangun slice…", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                StageText(state)
            }
            PercentText(state)
        }
        Spacer(Modifier.height(8.dp))
        BuildAnimation(state, Modifier.fillMaxWidth().height(190.dp))
        Spacer(Modifier.height(10.dp))
        StageSteps(state)
        Spacer(Modifier.height(8.dp))
        SmoothProgressBar(state)
        Spacer(Modifier.height(6.dp))
        TimeText(state)
        Spacer(Modifier.height(10.dp))
        StopButton("Batalkan slicing", onClick = onCancel, modifier = Modifier.fillMaxWidth(), icon = Icons.Filled.Close)
    }
}

@Composable
private fun StageText(state: SliceProgressState) {
    Text(state.text, color = TextMid, fontSize = 12.sp, modifier = Modifier.semantics { contentDescription = "Tahap slicing" })
}

@Composable
private fun PercentText(state: SliceProgressState) {
    val pct by animateFloatAsState(state.fraction * 100f, tween(300), label = "percent")
    Text("${pct.roundToInt()}%", color = TextHigh, fontSize = 26.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun SmoothProgressBar(state: SliceProgressState) {
    val p by animateFloatAsState(state.fraction, tween(300, easing = LinearEasing), label = "bar")
    LinearProgressIndicator(
        progress = { p },
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
        color = SharxGreen,
        trackColor = Navy700,
        drawStopIndicator = {},
    )
}

@Composable
private fun TimeText(state: SliceProgressState) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    val elapsed = ((now - state.startedAtMs) / 1000).coerceAtLeast(0)
    val f = state.fraction
    val remain = if (f in 0.08f..0.99f) ((elapsed / f) * (1 - f)).roundToInt() else null
    Text(
        "Berjalan ${clock(elapsed)}" + (remain?.let { " · sisa ±${clock(it.toLong())}" } ?: "") +
            " · HP tetap bisa dipakai, slicing berjalan di latar",
        color = TextLow,
        fontSize = 11.sp,
    )
}

private fun clock(sec: Long) = "%d:%02d".format(sec / 60, sec % 60)

@Composable
private fun StageSteps(state: SliceProgressState) {
    val pulse = rememberInfiniteTransition(label = "steps").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse",
    )
    val current = state.stage
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        STEPS.forEachIndexed { k, stage ->
            val done = current.ordinal > stage.ordinal
            val active = current == stage
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Box(
                    Modifier.size(22.dp)
                        .alpha(if (active) pulse.value else 1f)
                        .clip(CircleShape)
                        .background(if (done) SharxGreen else if (active) SharxGreen.copy(alpha = 0.25f) else Navy800)
                        .border(2.dp, if (done || active) SharxGreen else Navy700, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (done) "✓" else "${k + 1}", color = if (done) Navy950 else if (active) SharxGreen else TextLow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    stage.label,
                    color = if (active) TextHigh else if (done) TextMid else TextLow,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Tumpukan layer isometrik. Path hanya dibangun ulang saat ada kontur baru; garis pindai, kilau, dan
 * titik nozzle dibaca dari state animasi di dalam lambda gambar sehingga cukup menggambar ulang.
 */
@Composable
private fun BuildAnimation(state: SliceProgressState, modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "build")
    val travel: State<Float> = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "nozzle")
    val glow: State<Float> = transition.animateFloat(0.4f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "glow")
    val sweep: State<Float> = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "sweep")
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Navy950)
            .semantics { contentDescription = "Animasi model sedang di-slice" }
            .drawWithCache {
                val outlines = state.outlines
                val proj = IsoProjection.fit(outlines, size.width, size.height, 14.dp.toPx())
                val paths = outlines.map { o -> proj.path(o) }
                val plate = proj.platePath()
                val gridColor = Navy700
                onDrawBehind {
                    drawPath(plate, gridColor, style = Stroke(1.dp.toPx()))
                    val n = paths.size
                    if (n == 0) {
                        // Belum ada kontur: nozzle berdenyut di tengah plat.
                        val c = proj.center()
                        drawCircle(SharxGreen.copy(alpha = 0.25f * glow.value), 22.dp.toPx() * glow.value, c)
                        drawCircle(SharxGreen, 4.dp.toPx(), c)
                        return@onDrawBehind
                    }
                    val stage = state.stage
                    val stageFrac = if (state.layers > 0) state.layer.toFloat() / state.layers else 0f
                    // Indeks layer yang sedang diproses di tahap ini.
                    val scan = when (stage) {
                        SliceStage.PREPARE -> -1
                        SliceStage.CONTOURS -> n - 1
                        SliceStage.SUPPORT -> ((1f - stageFrac) * (n - 1)).roundToInt()
                        SliceStage.PREVIEW -> (sweep.value * (n - 1)).roundToInt()
                        else -> (stageFrac * (n - 1)).roundToInt()
                    }.coerceIn(-1, n - 1)
                    val thin = 1.2.dp.toPx()
                    for (k in 0 until n) {
                        val processed = when (stage) {
                            SliceStage.CONTOURS, SliceStage.PREVIEW -> true
                            SliceStage.SUPPORT -> k >= scan
                            else -> k <= scan
                        }
                        val heightTint = 0.45f + 0.55f * k / max(1, n - 1)
                        val color = if (processed) SharxGreen.copy(alpha = 0.35f + 0.45f * heightTint) else Color(0xFF5B7390).copy(alpha = 0.35f)
                        drawPath(paths[k], color, style = Stroke(thin))
                    }
                    if (scan >= 0) {
                        val p = paths[scan]
                        drawPath(p, SharxGreen.copy(alpha = 0.25f * glow.value), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
                        drawPath(p, Color.White.copy(alpha = 0.55f + 0.45f * glow.value), style = Stroke(1.8.dp.toPx()))
                        proj.pointOn(outlines[scan], travel.value)?.let { pt ->
                            drawLine(TextLow, Offset(pt.x, pt.y - 26.dp.toPx()), Offset(pt.x, pt.y - 6.dp.toPx()), strokeWidth = 3.dp.toPx())
                            drawCircle(SharxGreen.copy(alpha = 0.35f), 7.dp.toPx() * glow.value, pt)
                            drawCircle(Color.White, 2.5.dp.toPx(), pt)
                        }
                    }
                }
            },
    )
}

/** Proyeksi isometrik (putar 45°, lalu pipihkan) yang di-skala agar seluruh tumpukan muat di kanvas. */
private class IsoProjection(
    private val scale: Float,
    private val ox: Float,
    private val oy: Float,
    private val minX: Float,
    private val minY: Float,
    private val maxX: Float,
    private val maxY: Float,
) {
    fun project(x: Float, y: Float, z: Float): Offset {
        val u = (x - y) * 0.7071f
        val v = (x + y) * 0.7071f * 0.5f - z
        return Offset(ox + u * scale, oy + v * scale)
    }

    fun path(o: LayerOutline): Path = Path().apply {
        for (r in o.rings) {
            val m = r.size / 2
            if (m < 2) continue
            val s = project(r[0], r[1], o.z)
            moveTo(s.x, s.y)
            for (k in 1 until m) {
                val p = project(r[2 * k], r[2 * k + 1], o.z)
                lineTo(p.x, p.y)
            }
            close()
        }
    }

    fun platePath(): Path = Path().apply {
        val pad = max(maxX - minX, maxY - minY) * 0.12f + 2f
        val a = project(minX - pad, minY - pad, 0f)
        val b = project(maxX + pad, minY - pad, 0f)
        val c = project(maxX + pad, maxY + pad, 0f)
        val d = project(minX - pad, maxY + pad, 0f)
        moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y); close()
    }

    fun center(): Offset = project((minX + maxX) / 2, (minY + maxY) / 2, 0f)

    /** Titik di kontur pertama layer [o] pada posisi relatif [t] (0..1) sepanjang titik-titiknya. */
    fun pointOn(o: LayerOutline, t: Float): Offset? {
        val r = o.rings.maxByOrNull { it.size } ?: return null
        val m = r.size / 2
        if (m < 2) return null
        val f = t * m
        val i = f.toInt().coerceIn(0, m - 1)
        val j = (i + 1) % m
        val w = f - i
        return project(r[2 * i] + (r[2 * j] - r[2 * i]) * w, r[2 * i + 1] + (r[2 * j + 1] - r[2 * i + 1]) * w, o.z)
    }

    companion object {
        fun fit(outlines: List<LayerOutline>, width: Float, height: Float, pad: Float): IsoProjection {
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            var maxZ = 0f
            for (o in outlines) {
                maxZ = max(maxZ, o.z)
                for (r in o.rings) for (k in 0 until r.size / 2) {
                    minX = min(minX, r[2 * k]); maxX = max(maxX, r[2 * k])
                    minY = min(minY, r[2 * k + 1]); maxY = max(maxY, r[2 * k + 1])
                }
            }
            if (minX > maxX) { minX = 140f; maxX = 160f; minY = 140f; maxY = 160f; maxZ = 10f }
            // Batas proyeksi di unit model, termasuk plat dan puncak tumpukan.
            val padM = max(maxX - minX, maxY - minY) * 0.12f + 2f
            val corners = listOf(
                floatArrayOf(minX - padM, minY - padM, 0f), floatArrayOf(maxX + padM, minY - padM, 0f),
                floatArrayOf(maxX + padM, maxY + padM, 0f), floatArrayOf(minX - padM, maxY + padM, 0f),
                floatArrayOf(minX, minY, maxZ), floatArrayOf(maxX, maxY, maxZ), floatArrayOf(maxX, minY, maxZ), floatArrayOf(minX, maxY, maxZ),
            )
            var u0 = Float.MAX_VALUE; var u1 = -Float.MAX_VALUE; var v0 = Float.MAX_VALUE; var v1 = -Float.MAX_VALUE
            for (c in corners) {
                val u = (c[0] - c[1]) * 0.7071f
                val v = (c[0] + c[1]) * 0.7071f * 0.5f - c[2]
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            val s = min((width - 2 * pad) / max(u1 - u0, 1e-3f), (height - 2 * pad) / max(v1 - v0, 1e-3f))
            val ox = (width - (u1 - u0) * s) / 2 - u0 * s
            val oy = (height - (v1 - v0) * s) / 2 - v0 * s
            return IsoProjection(s, ox, oy, minX, minY, maxX, maxY)
        }
    }
}
