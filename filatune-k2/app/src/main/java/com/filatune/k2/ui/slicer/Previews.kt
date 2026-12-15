package com.filatune.k2.ui.slicer

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.PreviewLayer
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.ui.theme.Cyan
import com.filatune.k2.ui.theme.Graphite950
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Warna fitur, mengikuti kebiasaan pratinjau slicer (dinding luar oranye, infill merah, support hijau…). */
fun featureColor(f: Feature): Color = when (f) {
    Feature.SKIRT, Feature.BRIM -> Color(0xFF2DD4BF)
    Feature.OUTER_WALL -> Color(0xFFFF9F1C)
    Feature.INNER_WALL -> Color(0xFFFDE68A)
    Feature.OVERHANG_WALL -> Color(0xFF60A5FA)
    Feature.SPARSE -> Color(0xFFE11D48)
    Feature.SOLID -> Color(0xFFA855F7)
    Feature.TOP -> Color(0xFFF87171)
    Feature.BOTTOM -> Color(0xFF4ADE80)
    Feature.BRIDGE -> Color(0xFF38BDF8)
    Feature.SUPPORT -> Color(0xFF34D399)
    Feature.SUPPORT_INTERFACE -> Color(0xFF059669)
    Feature.IRONING -> Color(0xFFF9A8D4)
}

/** Proyeksi isometrik: putar di Z lalu miringkan kamera; y layar ke atas. */
private class Iso(azimuthDeg: Double = -35.0, elevationDeg: Double = 28.0) {
    private val ca = cos(azimuthDeg * PI / 180); private val sa = sin(azimuthDeg * PI / 180)
    private val ce = cos(elevationDeg * PI / 180); private val se = sin(elevationDeg * PI / 180)
    fun sx(x: Double, y: Double) = x * ca - y * sa
    fun sy(x: Double, y: Double, z: Double): Double { val y1 = x * sa + y * ca; return z * ce + y1 * se }
    fun depth(x: Double, y: Double, z: Double): Double { val y1 = x * sa + y * ca; return y1 * ce - z * se }
}

private class MeshScene(
    val verts: FloatArray,
    val colors: IntArray,
    val bed: FloatArray,
    val minX: Float, val minY: Float, val maxX: Float, val maxY: Float,
)

private const val MAX_PREVIEW_TRIS = 60_000

private fun buildMeshScene(mesh: Mesh): MeshScene {
    val iso = Iso()
    val cx = K2Pro.BUILD_X / 2.0; val cy = K2Pro.BUILD_Y / 2.0
    val n = mesh.triangleCount
    val step = max(1, (n + MAX_PREVIEW_TRIS - 1) / MAX_PREVIEW_TRIS)
    val count = (n + step - 1) / step
    val depth = DoubleArray(count)
    val shade = FloatArray(count)
    val proj = FloatArray(count * 6)
    val t = mesh.tris
    val lx = -0.45; val ly = -0.55; val lz = 0.70
    val ll = sqrt(lx * lx + ly * ly + lz * lz)
    var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    var k = 0
    var tri = 0
    while (tri < n && k < count) {
        val o = tri * 9
        val ax = t[o] - cx; val ay = t[o + 1] - cy; val az = t[o + 2].toDouble()
        val bx = t[o + 3] - cx; val by = t[o + 4] - cy; val bz = t[o + 5].toDouble()
        val qx = t[o + 6] - cx; val qy = t[o + 7] - cy; val qz = t[o + 8].toDouble()
        val ux = bx - ax; val uy = by - ay; val uz = bz - az
        val vx = qx - ax; val vy = qy - ay; val vz = qz - az
        val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
        val nl = sqrt(nx * nx + ny * ny + nz * nz)
        val lambert = if (nl > 0) abs(nx * lx + ny * ly + nz * lz) / (nl * ll) else 0.5
        shade[k] = (0.32 + 0.68 * lambert).toFloat()
        depth[k] = (iso.depth(ax, ay, az) + iso.depth(bx, by, bz) + iso.depth(qx, qy, qz)) / 3
        val pts = doubleArrayOf(ax, ay, az, bx, by, bz, qx, qy, qz)
        for (j in 0..2) {
            val px = iso.sx(pts[j * 3], pts[j * 3 + 1]).toFloat()
            val py = (-iso.sy(pts[j * 3], pts[j * 3 + 1], pts[j * 3 + 2])).toFloat()
            proj[k * 6 + j * 2] = px; proj[k * 6 + j * 2 + 1] = py
            minX = min(minX, px); maxX = max(maxX, px); minY = min(minY, py); maxY = max(maxY, py)
        }
        k++
        tri += step
    }
    // Gambar dari yang terjauh (painter's algorithm).
    val order = (0 until k).sortedByDescending { depth[it] }
    val verts = FloatArray(k * 6)
    val colors = IntArray(k * 3)
    val base = Cyan
    order.forEachIndexed { idx, src ->
        System.arraycopy(proj, src * 6, verts, idx * 6, 6)
        val s = shade[src]
        val c = Color(base.red * s, base.green * s, base.blue * s).toArgb()
        colors[idx * 3] = c; colors[idx * 3 + 1] = c; colors[idx * 3 + 2] = c
    }
    // Garis kisi plat setiap 25 mm di sekitar model.
    val bed = ArrayList<Float>()
    val bx0 = -cx; val bx1 = K2Pro.BUILD_X - cx; val by0 = -cy; val by1 = K2Pro.BUILD_Y - cy
    var g = 0.0
    while (g <= K2Pro.BUILD_X + 1e-6) {
        val x = g - cx
        bed += iso.sx(x, by0).toFloat(); bed += (-iso.sy(x, by0, 0.0)).toFloat()
        bed += iso.sx(x, by1).toFloat(); bed += (-iso.sy(x, by1, 0.0)).toFloat()
        val y = g - cy
        bed += iso.sx(bx0, y).toFloat(); bed += (-iso.sy(bx0, y, 0.0)).toFloat()
        bed += iso.sx(bx1, y).toFloat(); bed += (-iso.sy(bx1, y, 0.0)).toFloat()
        g += 25.0
    }
    return MeshScene(verts, colors, bed.toFloatArray(), minX, minY, maxX, maxY)
}

/** Fit area [minX..maxX]×[minY..maxY] (mm proyeksi) ke kanvas dengan margin; kembalikan (skala, dx, dy). */
private fun DrawScope.fit(minX: Float, minY: Float, maxX: Float, maxY: Float, margin: Float = 0.12f, minSpan: Float = 40f): Triple<Float, Float, Float> {
    val w = max(maxX - minX, minSpan); val h = max(maxY - minY, minSpan)
    val s = min(size.width / (w * (1 + 2 * margin)), size.height / (h * (1 + 2 * margin)))
    val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2
    return Triple(s, size.width / 2 - cx * s, size.height / 2 - cy * s)
}

@Composable
fun MeshPreview(mesh: Mesh, modifier: Modifier = Modifier) {
    val scene by produceState<MeshScene?>(null, mesh) { value = withContext(Dispatchers.Default) { buildMeshScene(mesh) } }
    val gridPaint = remember { Paint().apply { color = 0xFF334255.toInt(); strokeWidth = 0f; isAntiAlias = true } }
    val meshPaint = remember { Paint().apply { isAntiAlias = true } }
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Graphite950).semantics { contentDescription = "Pratinjau 3D model di plat K2 Pro" },
        contentAlignment = Alignment.Center,
    ) {
        val sc = scene
        if (sc == null) {
            CircularProgressIndicator(color = Cyan)
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val (s, dx, dy) = fit(sc.minX, sc.minY, sc.maxX, sc.maxY, margin = 0.22f)
                val nc = drawContext.canvas.nativeCanvas
                nc.save()
                nc.clipRect(0f, 0f, size.width, size.height)
                nc.translate(dx, dy)
                nc.scale(s, s)
                nc.drawLines(sc.bed, gridPaint)
                nc.drawVertices(
                    android.graphics.Canvas.VertexMode.TRIANGLES, sc.verts.size, sc.verts, 0,
                    null, 0, sc.colors, 0, null, 0, 0, meshPaint,
                )
                nc.restore()
            }
        }
    }
}

/** Data 3D jalur yang diproyeksikan sekali: dinding luar semua layer (untuk siluet). */
private class PathScene(val walls: Array<FloatArray>, val minX: Float, val minY: Float, val maxX: Float, val maxY: Float)

private fun buildPathScene(result: SliceResult): PathScene {
    val iso = Iso()
    val cx = (result.stats.minX + result.stats.maxX) / 2
    val cy = (result.stats.minY + result.stats.maxY) / 2
    var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    val walls = Array(result.preview.size) { i ->
        val layer = result.preview[i]
        val src = listOfNotNull(layer.lines[Feature.OUTER_WALL], layer.lines[Feature.OVERHANG_WALL], layer.lines[Feature.SUPPORT])
        val total = src.sumOf { it.size }
        val out = FloatArray(total)
        var o = 0
        val z = layer.z
        for (a in src) {
            var k = 0
            while (k < a.size) {
                val x = a[k] - cx; val y = a[k + 1] - cy
                val px = iso.sx(x, y).toFloat(); val py = (-iso.sy(x, y, z)).toFloat()
                out[o++] = px; out[o++] = py
                minX = min(minX, px); maxX = max(maxX, px); minY = min(minY, py); maxY = max(maxY, py)
                k += 2
            }
        }
        out
    }
    if (minX > maxX) { minX = -10f; maxX = 10f; minY = -10f; maxY = 10f }
    return PathScene(walls, minX, minY, maxX, maxY)
}

/**
 * Pratinjau jalur: [layer] = indeks layer teratas yang ditampilkan.
 * 2D = tampak atas layer itu (layer bawahnya samar); 3D = siluet dinding semua layer + detail layer aktif.
 */
@Composable
fun ToolpathPreview(result: SliceResult, layer: Int, threeD: Boolean, hidden: Set<Feature>, modifier: Modifier = Modifier) {
    val scene by produceState<PathScene?>(null, result) { value = withContext(Dispatchers.Default) { buildPathScene(result) } }
    val paints = remember {
        Feature.entries.associateWith { f ->
            Paint().apply {
                color = featureColor(f).toArgb(); isAntiAlias = true; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE
            }
        }
    }
    val ghost = remember { Paint().apply { color = 0x55A3B3C5; isAntiAlias = true; strokeCap = Paint.Cap.ROUND } }
    val wallGhost = remember { Paint().apply { color = 0xFFB45309.toInt(); isAntiAlias = true; strokeCap = Paint.Cap.ROUND } }
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Graphite950).semantics { contentDescription = "Pratinjau jalur cetak layer ${layer + 1}" },
        contentAlignment = Alignment.Center,
    ) {
        val idx = layer.coerceIn(0, result.preview.lastIndex.coerceAtLeast(0))
        if (result.preview.isEmpty()) return@Box
        Canvas(Modifier.fillMaxSize()) {
            val nc = drawContext.canvas.nativeCanvas
            nc.save()
            nc.clipRect(0f, 0f, size.width, size.height)
            if (!threeD) {
                val st = result.stats
                val (s, dx, dy) = fit(st.minX.toFloat(), (-st.maxY).toFloat(), st.maxX.toFloat(), (-st.minY).toFloat(), margin = 0.06f, minSpan = 10f)
                nc.translate(dx, dy)
                nc.scale(s, -s) // y printer ke atas
                if (idx > 0) {
                    ghost.strokeWidth = 0.42f
                    drawLayer(nc, result.preview[idx - 1], ghost, null, hidden)
                }
                drawLayer(nc, result.preview[idx], null, paints, hidden)
            } else {
                val sc = scene
                if (sc != null) {
                    val (s, dx, dy) = fit(sc.minX, sc.minY, sc.maxX, sc.maxY, margin = 0.08f, minSpan = 10f)
                    nc.translate(dx, dy)
                    nc.scale(s, s)
                    wallGhost.strokeWidth = 0.5f
                    for (i in 0 until idx) {
                        val a = sc.walls[i]
                        if (a.isEmpty()) continue
                        // Makin tinggi makin terang agar bentuk 3D terbaca.
                        val t = 0.35f + 0.65f * (i + 1) / (idx + 1)
                        wallGhost.color = Color(0.70f * t + 0.12f, 0.42f * t + 0.05f, 0.10f * t, 1f).toArgb()
                        nc.drawLines(a, wallGhost)
                    }
                    // Layer aktif penuh, diproyeksikan saat menggambar.
                    val iso = Iso()
                    val cx = (result.stats.minX + result.stats.maxX) / 2
                    val cy = (result.stats.minY + result.stats.maxY) / 2
                    val pl = result.preview[idx]
                    for ((f, a) in pl.lines) {
                        if (f in hidden) continue
                        val out = FloatArray(a.size)
                        var k = 0
                        while (k < a.size) {
                            val x = a[k] - cx; val y = a[k + 1] - cy
                            out[k] = iso.sx(x, y).toFloat(); out[k + 1] = (-iso.sy(x, y, pl.z)).toFloat()
                            k += 2
                        }
                        val p = paints.getValue(f)
                        p.strokeWidth = 0.45f
                        nc.drawLines(out, p)
                    }
                }
            }
            nc.restore()
        }
    }
}

private fun drawLayer(nc: android.graphics.Canvas, layer: PreviewLayer, single: Paint?, paints: Map<Feature, Paint>?, hidden: Set<Feature>) {
    for ((f, a) in layer.lines) {
        if (f in hidden || a.isEmpty()) continue
        val p = single ?: paints!!.getValue(f).also { it.strokeWidth = 0.42f }
        nc.drawLines(a, p)
    }
}
