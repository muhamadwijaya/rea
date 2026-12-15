package com.filatune.k2.ui.slicer

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.SliceStage
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.components.StopButton
import com.filatune.k2.ui.viewer.BuildView
import com.filatune.k2.ui.viewer.Viewer3D
import com.filatune.k2.ui.viewer.ViewerController
import com.filatune.k2.ui.viewer.ViewerFrame
import com.filatune.k2.ui.theme.Navy700
import com.filatune.k2.ui.theme.Navy800
import com.filatune.k2.ui.theme.Navy950
import com.filatune.k2.ui.theme.SharxGreen
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.theme.TextLow
import com.filatune.k2.ui.theme.TextMid
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Tahap yang ditampilkan sebagai langkah (PREPARE hanya sesaat, jadi tidak diberi langkah sendiri). */
private val STEPS = listOf(SliceStage.CONTOURS, SliceStage.WALLS, SliceStage.SUPPORT, SliceStage.PATHS, SliceStage.PREVIEW)

/**
 * Kartu progres slicing: viewer 3D (bisa diputar 360°) yang membangun model secara realtime — kontur
 * tiap layer saat dipotong, lalu jalur nyata (dinding, isian, support) layer demi layer dengan printhead
 * di ujung jalur terakhir — plus langkah tahap, persen, waktu, dan tombol batal.
 * Viewer hanya digambar ulang saat [SliceProgressState.version] naik, tanpa menyusun ulang layar.
 */
@Composable
fun SliceProgressCard(state: SliceProgressState, controller: ViewerController, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier = modifier, accent = SharxGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Membangun slice…", color = SharxGreen, style = MaterialTheme.typography.titleSmall)
                StageText(state)
            }
            PercentText(state)
        }
        Spacer(Modifier.height(8.dp))
        Viewer3D(
            controller = controller,
            frame = {
                state.version
                ViewerFrame(controller.camera, build = BuildView(state.build), interacting = controller.interacting)
            },
            modifier = Modifier.fillMaxWidth().height(260.dp),
            description = "Build slice 3D realtime",
            overlay = { BuildCaption(state) },
        )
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
private fun BoxScope.BuildCaption(state: SliceProgressState) {
    val head = state.build.head
    state.version
    val text = when {
        head != null -> "Layer ${head.layers} · Z ${"%.2f".format(java.util.Locale.US, head.z)} mm"
        state.stage == SliceStage.CONTOURS -> "Memotong kontur ${state.layer}/${state.layers}"
        else -> state.stage.label
    }
    Text(
        text,
        color = TextHigh,
        fontSize = 11.sp,
        // Di atas baris preset tampilan (Iso/Depan/…) di bagian bawah viewer.
        modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 46.dp).clip(RoundedCornerShape(6.dp)).background(Navy950.copy(alpha = 0.75f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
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
