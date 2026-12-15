package com.filatune.k2.ui.slicer

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.PreviewLayer
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.ui.theme.Graphite950
import com.filatune.k2.ui.theme.TextHigh
import com.filatune.k2.ui.viewer.ViewerColors
import kotlin.math.max
import kotlin.math.min

/** Warna fitur untuk legenda; sumbernya sama dengan renderer 3D. */
fun featureColor(f: Feature): Color = ViewerColors.feature(f).let { Color(it.r, it.g, it.b, it.a) }

/**
 * Tampak atas satu layer (layer di bawahnya samar). Cubit untuk zoom, geser untuk pindah,
 * ketuk dua kali untuk kembali. Transformasi memakai graphicsLayer: tidak ada gambar ulang saat digeser.
 */
@Composable
fun LayerView2D(result: SliceResult, layer: Int, hidden: Set<Feature>, modifier: Modifier = Modifier) {
    var zoom by remember(result) { mutableFloatStateOf(1f) }
    var offset by remember(result) { mutableStateOf(Offset.Zero) }
    val paints = remember {
        Feature.entries.associateWith { f ->
            Paint().apply {
                color = featureColor(f).toArgb(); isAntiAlias = true; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE; strokeWidth = 0.42f
            }
        }
    }
    val ghost = remember { Paint().apply { color = 0x55A3B3C5; isAntiAlias = true; strokeCap = Paint.Cap.ROUND; strokeWidth = 0.42f } }
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Graphite950)
            .semantics { contentDescription = "Tampak atas layer ${layer + 1}" }
            .pointerInput(result) {
                detectTransformGestures { _, pan, z, _ ->
                    zoom = (zoom * z).coerceIn(1f, 30f)
                    offset = if (zoom <= 1f) Offset.Zero else offset + pan
                }
            }
            .pointerInput(result) { detectTapGestures(onDoubleTap = { zoom = 1f; offset = Offset.Zero }) },
    ) {
        if (result.preview.isEmpty()) return@Box
        val idx = layer.coerceIn(0, result.preview.lastIndex)
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom; scaleY = zoom
                    translationX = offset.x; translationY = offset.y
                },
        ) {
            val st = result.stats
            val w = max(st.maxX - st.minX, 10.0).toFloat(); val h = max(st.maxY - st.minY, 10.0).toFloat()
            val s = min(size.width / (w * 1.12f), size.height / (h * 1.12f))
            val cx = ((st.minX + st.maxX) / 2).toFloat(); val cy = ((st.minY + st.maxY) / 2).toFloat()
            val nc = drawContext.canvas.nativeCanvas
            nc.save()
            nc.translate(size.width / 2 - cx * s, size.height / 2 + cy * s)
            nc.scale(s, -s) // y printer ke atas
            if (idx > 0) drawLayer(nc, result.preview[idx - 1], ghost, null, hidden)
            drawLayer(nc, result.preview[idx], null, paints, hidden)
            nc.restore()
        }
        if (zoom > 1.01f) {
            Text(
                "${"%.1f".format(java.util.Locale.US, zoom)}×",
                color = TextHigh,
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            )
        }
    }
}

private fun drawLayer(nc: android.graphics.Canvas, layer: PreviewLayer, single: Paint?, paints: Map<Feature, Paint>?, hidden: Set<Feature>) {
    for ((f, a) in layer.lines) {
        if (f in hidden || a.isEmpty()) continue
        nc.drawLines(a, single ?: paints!!.getValue(f))
    }
}
