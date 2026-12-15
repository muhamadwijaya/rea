package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.Bounds
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.SliceResult
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val Q = 32767f

/**
 * Mesh siap GPU, disiapkan sekali di thread latar.
 * Koordinat lokal: pusat kotak XY di 0, dasar Z = 0, skala 100 %. Skala/rotasi pengguna
 * diterapkan lewat matriks model sehingga slider tidak membangun ulang data.
 *
 * Per vertex 12 byte: x,y,z short (+2 byte pengisi) lalu normal x,y,z byte (+1 pengisi).
 */
class MeshGeometry internal constructor(
    val data: ByteBuffer,
    val vertexCount: Int,
    /** Kuantisasi → mm lokal. */
    val dequant: FloatArray,
    val sizeX: Float,
    val sizeY: Float,
    val sizeZ: Float,
    val sourceTriangles: Int,
) {
    val shownTriangles get() = vertexCount / 3
    val decimated get() = shownTriangles < sourceTriangles
}

/** Jalur satu fitur, urut per layer; [layerEnd]`[i]` = jumlah vertex sampai akhir layer i. */
class FeatureLines internal constructor(val feature: Feature, val data: ByteBuffer, val layerEnd: IntArray) {
    val vertexCount get() = if (layerEnd.isEmpty()) 0 else layerEnd.last()
    fun endOf(layer: Int) = if (layer < 0) 0 else layerEnd[min(layer, layerEnd.lastIndex)]
}

/**
 * Jalur hasil slicing siap GPU. Per vertex 8 byte: x,y,z short + arah segmen (sudut) short,
 * dipakai shader untuk pencahayaan garis.
 */
class ToolpathGeometry internal constructor(
    val features: List<FeatureLines>,
    val layerZ: FloatArray,
    /** Kuantisasi → mm dunia. */
    val dequant: FloatArray,
    val minX: Float, val minY: Float, val maxX: Float, val maxY: Float, val maxZ: Float,
) {
    val layerCount get() = layerZ.size
    val totalVertices = features.sumOf { it.vertexCount }

    /** Z ter-kuantisasi (untuk gradasi tinggi di shader). */
    fun quantZ(z: Float): Float = (z - dequant[14]) / dequant[10]
}

/** Plat & volume cetak K2 Pro sebagai garis/segitiga float (mm dunia). */
class BedGeometry internal constructor(
    val lines: ByteBuffer,
    val minorFirst: Int, val minorCount: Int,
    val majorFirst: Int, val majorCount: Int,
    val frameFirst: Int, val frameCount: Int,
    val frontFirst: Int, val frontCount: Int,
    val volumeFirst: Int, val volumeCount: Int,
    val plate: ByteBuffer,
    val plateCount: Int,
) {
    /** Salinan float untuk renderer perangkat lunak. */
    fun lineFloats(first: Int, count: Int): FloatArray {
        val out = FloatArray(count * 3)
        val fb = lines.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()
        (fb as Buffer).position(first * 3)
        fb.get(out)
        return out
    }
}

object Geometry {
    const val MESH_STRIDE = 12
    const val PATH_STRIDE = 8
    /** Batas segitiga yang dikirim ke GPU; mesh lebih besar disederhanakan (vertex clustering). */
    const val MESH_GPU_MAX_TRIS = 400_000

    private fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    /** flip() lewat tipe Buffer: ByteBuffer.flip() kovarian tidak ada di Android lama. */
    private fun ByteBuffer.ready(): ByteBuffer = also { (it as Buffer).flip() }

    fun mesh(mesh: Mesh, maxTris: Int = MESH_GPU_MAX_TRIS): MeshGeometry {
        val b = mesh.bounds
        val src = if (mesh.triangleCount > maxTris) clusterDecimate(mesh.tris, b, maxTris) else mesh.tris
        val n = src.size / 9
        val cx = ((b.minX + b.maxX) / 2).toFloat()
        val cy = ((b.minY + b.maxY) / 2).toFloat()
        val cz = ((b.minZ + b.maxZ) / 2).toFloat()
        val hx = max((b.sizeX / 2).toFloat(), 1e-4f)
        val hy = max((b.sizeY / 2).toFloat(), 1e-4f)
        val hz = max((b.sizeZ / 2).toFloat(), 1e-4f)
        val buf = direct(n * 3 * MESH_STRIDE)
        var o = 0
        while (o < src.size) {
            val ax = src[o]; val ay = src[o + 1]; val az = src[o + 2]
            val ux = src[o + 3] - ax; val uy = src[o + 4] - ay; val uz = src[o + 5] - az
            val vx = src[o + 6] - ax; val vy = src[o + 7] - ay; val vz = src[o + 8] - az
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val nl = sqrt(nx * nx + ny * ny + nz * nz)
            if (nl > 1e-12f) { nx /= nl; ny /= nl; nz /= nl } else { nx = 0f; ny = 0f; nz = 1f }
            val bnx = (nx * 127f).roundToInt().toByte()
            val bny = (ny * 127f).roundToInt().toByte()
            val bnz = (nz * 127f).roundToInt().toByte()
            for (j in 0..2) {
                val p = o + j * 3
                buf.putShort(quant(src[p], cx, hx))
                buf.putShort(quant(src[p + 1], cy, hy))
                buf.putShort(quant(src[p + 2], cz, hz))
                buf.putShort(0)
                buf.put(bnx); buf.put(bny); buf.put(bnz); buf.put(0)
            }
            o += 9
        }
        buf.ready()
        val dequant = Mat4.mul(Mat4.translation(0f, 0f, hz), scale3(hx / Q, hy / Q, hz / Q))
        return MeshGeometry(buf, n * 3, dequant, 2 * hx, 2 * hy, 2 * hz, mesh.triangleCount)
    }

    fun toolpaths(r: SliceResult): ToolpathGeometry {
        val layers = r.preview
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        val counts = IntArray(Feature.entries.size)
        for (l in layers) for ((f, a) in l.lines) {
            counts[f.ordinal] += a.size / 2
            var k = 0
            while (k + 1 < a.size) {
                val x = a[k]; val y = a[k + 1]
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                k += 2
            }
        }
        if (minX > maxX) { minX = 140f; maxX = 160f; minY = 140f; maxY = 160f }
        val maxZ = max(layers.maxOfOrNull { it.z.toFloat() } ?: 1f, 0.2f)
        val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2; val cz = maxZ / 2
        val hx = max((maxX - minX) / 2, 1e-3f); val hy = max((maxY - minY) / 2, 1e-3f); val hz = max(maxZ / 2, 1e-3f)
        val features = Feature.entries.filter { counts[it.ordinal] > 0 }.map { f ->
            val buf = direct(counts[f.ordinal] * PATH_STRIDE)
            val ends = IntArray(layers.size)
            var written = 0
            layers.forEachIndexed { i, l ->
                val a = l.lines[f]
                if (a != null) {
                    val qz = quant(l.z.toFloat(), cz, hz)
                    var k = 0
                    while (k + 3 < a.size) {
                        val x1 = a[k]; val y1 = a[k + 1]; val x2 = a[k + 2]; val y2 = a[k + 3]
                        val ang = (atan2((y2 - y1).toDouble(), (x2 - x1).toDouble()) / PI * Q).roundToInt().toShort()
                        buf.putShort(quant(x1, cx, hx)); buf.putShort(quant(y1, cy, hy)); buf.putShort(qz); buf.putShort(ang)
                        buf.putShort(quant(x2, cx, hx)); buf.putShort(quant(y2, cy, hy)); buf.putShort(qz); buf.putShort(ang)
                        written += 2
                        k += 4
                    }
                }
                ends[i] = written
            }
            buf.ready()
            FeatureLines(f, buf, ends)
        }
        val dequant = Mat4.mul(Mat4.translation(cx, cy, cz), scale3(hx / Q, hy / Q, hz / Q))
        val layerZ = FloatArray(layers.size) { layers[it].z.toFloat() }
        return ToolpathGeometry(features, layerZ, dequant, minX, minY, maxX, maxY, maxZ)
    }

    val bed: BedGeometry by lazy { buildBed() }

    private fun buildBed(): BedGeometry {
        val bx = K2Pro.BUILD_X.toFloat(); val by = K2Pro.BUILD_Y.toFloat(); val bz = K2Pro.BUILD_Z.toFloat()
        val z = -0.03f
        val minor = ArrayList<Float>(); val major = ArrayList<Float>()
        // Garis panjang dipecah per 10 mm: garis yang lewat di dekat kamera tidak menghasilkan
        // koordinat layar ekstrem (beberapa GPU/rasterizer salah menggambarnya).
        fun seg(list: MutableList<Float>, x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float) {
            val len = sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1) + (z2 - z1) * (z2 - z1))
            val n = max(1, (len / 10f).roundToInt())
            for (k in 0 until n) {
                val a = k.toFloat() / n; val b = (k + 1).toFloat() / n
                list += x1 + (x2 - x1) * a; list += y1 + (y2 - y1) * a; list += z1 + (z2 - z1) * a
                list += x1 + (x2 - x1) * b; list += y1 + (y2 - y1) * b; list += z1 + (z2 - z1) * b
            }
        }
        var g = 10
        while (g < K2Pro.BUILD_X) {
            val target = if (g % 50 == 0) major else minor
            seg(target, g.toFloat(), 0f, z, g.toFloat(), by, z)
            g += 10
        }
        g = 10
        while (g < K2Pro.BUILD_Y) {
            val target = if (g % 50 == 0) major else minor
            seg(target, 0f, g.toFloat(), z, bx, g.toFloat(), z)
            g += 10
        }
        val frame = ArrayList<Float>()
        seg(frame, bx, 0f, z, bx, by, z); seg(frame, bx, by, z, 0f, by, z); seg(frame, 0f, by, z, 0f, 0f, z)
        val front = ArrayList<Float>()
        seg(front, 0f, 0f, z, bx, 0f, z)
        val vol = ArrayList<Float>()
        for ((x, y) in listOf(0f to 0f, bx to 0f, bx to by, 0f to by)) seg(vol, x, y, 0f, x, y, bz)
        seg(vol, 0f, 0f, bz, bx, 0f, bz); seg(vol, bx, 0f, bz, bx, by, bz); seg(vol, bx, by, bz, 0f, by, bz); seg(vol, 0f, by, bz, 0f, 0f, bz)
        val all = minor + major + frame + front + vol
        val lines = direct(all.size * 4)
        all.forEach { lines.putFloat(it) }
        lines.ready()
        val pz = -0.06f
        val plateV = floatArrayOf(0f, 0f, pz, bx, 0f, pz, bx, by, pz, 0f, 0f, pz, bx, by, pz, 0f, by, pz)
        val plate = direct(plateV.size * 4)
        plateV.forEach { plate.putFloat(it) }
        plate.ready()
        var first = 0
        fun range(list: List<Float>): Pair<Int, Int> = (first to list.size / 3).also { first += list.size / 3 }
        val (mf, mc) = range(minor); val (jf, jc) = range(major); val (ff, fc) = range(frame)
        val (tf, tc) = range(front); val (vf, vc) = range(vol)
        return BedGeometry(lines, mf, mc, jf, jc, ff, fc, tf, tc, vf, vc, plate, 6)
    }

    private fun quant(v: Float, c: Float, h: Float): Short =
        ((v - c) / h * Q).roundToInt().coerceIn(-32767, 32767).toShort()

    private fun scale3(x: Float, y: Float, z: Float) = Mat4.identity().also { it[0] = x; it[5] = y; it[10] = z }

    /**
     * Penyederhanaan vertex clustering: titik di sel grid yang sama digabung ke rata-rata posisinya,
     * segitiga yang runtuh dibuang. Resolusi grid diturunkan sampai jumlah segitiga ≤ [target].
     */
    internal fun clusterDecimate(t: FloatArray, b: Bounds, target: Int): FloatArray {
        val ext = maxOf(b.sizeX, b.sizeY, b.sizeZ, 1e-3)
        var res = 2048
        var cell = ext / res
        var survivors = countSurvivors(t, b, cell)
        var tries = 0
        while (survivors > target && tries < 10) {
            res = max(4, (res * sqrt(target.toDouble() / survivors) * 0.96).toInt())
            cell = ext / res
            survivors = countSurvivors(t, b, cell)
            tries++
        }
        val keep = min(survivors, target)
        // Kunci sel tiap vertex segitiga yang bertahan.
        val keys = LongArray(keep * 3)
        val src = IntArray(keep) // indeks segitiga asal
        val c = IntArray(9)
        var k = 0
        var i = 0
        while (i < t.size && k < keep) {
            cells(t, i, b, cell, c)
            if (distinct(c)) {
                for (j in 0..2) keys[k * 3 + j] = key(c[j * 3], c[j * 3 + 1], c[j * 3 + 2])
                src[k] = i
                k++
            }
            i += 9
        }
        // Sel unik (urut) → rata-rata posisi vertex di dalamnya.
        val sorted = keys.copyOf()
        sorted.sort()
        var u = 0
        for (x in sorted.indices) if (x == 0 || sorted[x] != sorted[x - 1]) sorted[u++] = sorted[x]
        val sum = FloatArray(u * 3)
        val cnt = IntArray(u)
        val slot = IntArray(keys.size)
        for (v in keys.indices) {
            val s = java.util.Arrays.binarySearch(sorted, 0, u, keys[v])
            slot[v] = s
            val o = src[v / 3] + (v % 3) * 3
            sum[s * 3] += t[o]; sum[s * 3 + 1] += t[o + 1]; sum[s * 3 + 2] += t[o + 2]
            cnt[s]++
        }
        val out = FloatArray(keep * 9)
        for (v in keys.indices) {
            val s = slot[v]
            val n = cnt[s].toFloat()
            out[v * 3] = sum[s * 3] / n; out[v * 3 + 1] = sum[s * 3 + 1] / n; out[v * 3 + 2] = sum[s * 3 + 2] / n
        }
        return out
    }

    private fun key(x: Int, y: Int, z: Int): Long =
        (x.toLong() and 0x1FFFFF) or ((y.toLong() and 0x1FFFFF) shl 21) or ((z.toLong() and 0x1FFFFF) shl 42)

    private fun cells(t: FloatArray, i: Int, b: Bounds, cell: Double, c: IntArray) {
        for (j in 0..2) {
            c[j * 3] = cellOf(t[i + j * 3], b.minX, cell)
            c[j * 3 + 1] = cellOf(t[i + j * 3 + 1], b.minY, cell)
            c[j * 3 + 2] = cellOf(t[i + j * 3 + 2], b.minZ, cell)
        }
    }

    private fun cellOf(v: Float, min: Double, cell: Double) = floor((v - min) / cell).toInt()

    private fun distinct(c: IntArray): Boolean {
        val a = c[0] == c[3] && c[1] == c[4] && c[2] == c[5]
        val b = c[0] == c[6] && c[1] == c[7] && c[2] == c[8]
        val d = c[3] == c[6] && c[4] == c[7] && c[5] == c[8]
        return !a && !b && !d
    }

    private fun countSurvivors(t: FloatArray, b: Bounds, cell: Double): Int {
        var n = 0
        val c = IntArray(9)
        var i = 0
        while (i < t.size) {
            cells(t, i, b, cell, c)
            if (distinct(c)) n++
            i += 9
        }
        return n
    }
}
