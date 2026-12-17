package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshSimplifier
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceResult
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val Q = 32767f

/**
 * Mesh siap GPU, disiapkan sekali di thread latar.
 * Koordinat lokal: pusat kotak XY di 0, dasar Z = 0, skala 100 %. Skala/rotasi pengguna
 * diterapkan lewat matriks model sehingga slider tidak membangun ulang data.
 *
 * Per vertex 12 byte: x,y,z short (+2 byte pengisi), normal x,y,z byte, lalu indeks warna model (byte tanpa tanda).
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
    /** RGB 0..1 per warna model (3 float per indeks), null bila model satu warna. */
    val palette: FloatArray? = null,
) {
    val shownTriangles get() = vertexCount / 3
    val decimated get() = shownTriangles < sourceTriangles
}

/**
 * Jalur satu fitur (dan satu filamen [tool] pada cetak multi-warna), urut per layer;
 * [layerEnd]`[i]` = jumlah vertex sampai akhir layer i.
 */
class FeatureLines internal constructor(val feature: Feature, val data: ByteBuffer, val layerEnd: IntArray, val tool: Int = 0) {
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

/**
 * Semua gerakan file G-code dalam urutan cetak untuk tampilan live: gerakan i = vertex 2i dan 2i+1,
 * sehingga "sudah dicetak" cukup satu drawArrays(0, 2i). Per vertex 8 byte: x,y,z short + meta
 * (unsigned short: jenis × 4096 + arah segmen 0..4095). Travel (jenis 15) dibuang di vertex shader.
 */
class LiveGeometry internal constructor(
    val timeline: GcodeTimeline,
    val data: ByteBuffer,
    /** Kuantisasi → mm dunia. */
    val dequant: FloatArray,
) {
    val vertexCount get() = timeline.moveCount * 2

    fun quantX(x: Float) = (x - dequant[12]) / dequant[0]
    fun quantY(y: Float) = (y - dequant[13]) / dequant[5]
    fun quantZ(z: Float) = (z - dequant[14]) / dequant[10]

    /** Meta (jenis + arah) gerakan [move] seperti tersimpan di buffer. */
    fun meta(move: Int): Short = data.getShort(move * 2 * Geometry.PATH_STRIDE + 6)
}

/** Satu bagian printhead (mesh lokal: dasar di Z = 0, pusat XY = 0) yang digeser ke posisi nozzle. */
class HeadPart internal constructor(val geometry: MeshGeometry, val color: Rgba, val baseZ: Float)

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
        val colors = mesh.colors
        // Dinding tipis dipertahankan di tampilan (cancelOpposite = false); slicing tetap memakai mesh asli.
        val (src, ids) = if (mesh.triangleCount > maxTris) {
            MeshSimplifier.simplify(mesh.tris, colors?.ids, maxTris, cancelOpposite = false)
        } else {
            mesh.tris to colors?.ids
        }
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
            val mat: Byte = ids?.get(o / 9) ?: 0
            for (j in 0..2) {
                val p = o + j * 3
                buf.putShort(quant(src[p], cx, hx))
                buf.putShort(quant(src[p + 1], cy, hy))
                buf.putShort(quant(src[p + 2], cz, hz))
                buf.putShort(0)
                buf.put(bnx); buf.put(bny); buf.put(bnz); buf.put(mat)
            }
            o += 9
        }
        buf.ready()
        val dequant = Mat4.mul(Mat4.translation(0f, 0f, hz), scale3(hx / Q, hy / Q, hz / Q))
        val palette = if (ids == null) null else colors?.palette?.let { p ->
            FloatArray(p.size * 3) { k -> ((p[k / 3].argb shr (16 - 8 * (k % 3))) and 0xFF) / 255f }
        }
        return MeshGeometry(buf, n * 3, dequant, 2 * hx, 2 * hy, 2 * hz, mesh.triangleCount, palette)
    }

    /**
     * Tampilan [g] dengan warna baru dari [mesh] (segitiga sama, hanya warna yang berubah, mis. setelah dicat): buffer
     * disalin dan indeks warnanya diganti, jauh lebih cepat daripada [mesh]. Null bila tampilan disederhanakan
     * (segitiga tampilan ≠ segitiga mesh), jadi harus dibangun ulang.
     */
    fun recolor(g: MeshGeometry, mesh: Mesh): MeshGeometry? {
        if (g.decimated || g.shownTriangles != mesh.triangleCount) return null
        val buf = direct(g.vertexCount * MESH_STRIDE)
        buf.put(g.data.duplicate().also { (it as Buffer).rewind() })
        val ids = mesh.colors?.ids
        for (t in 0 until mesh.triangleCount) {
            val m: Byte = ids?.get(t) ?: 0
            for (j in 0..2) buf.put((t * 3 + j) * MESH_STRIDE + 11, m)
        }
        buf.ready()
        val palette = mesh.colors?.palette?.let { p ->
            FloatArray(p.size * 3) { k -> ((p[k / 3].argb shr (16 - 8 * (k % 3))) and 0xFF) / 255f }
        }
        return MeshGeometry(buf, g.vertexCount, g.dequant, g.sizeX, g.sizeY, g.sizeZ, g.sourceTriangles, palette)
    }

    fun toolpaths(r: SliceResult): ToolpathGeometry {
        val layers = r.preview
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        // Kelompok = fitur × filamen (alat); cetak satu warna hanya memakai alat 0.
        val toolCount = r.tools.size.coerceAtLeast(1)
        val counts = IntArray(Feature.entries.size * toolCount)
        for (l in layers) for ((f, a) in l.lines) {
            val tools = l.tools?.get(f)
            for (seg in 0 until a.size / 4) counts[f.ordinal * toolCount + segmentTool(tools, seg, toolCount)] += 2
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
        val groups = Feature.entries.flatMap { f -> (0 until toolCount).map { t -> f to t } }
            .filter { (f, t) -> counts[f.ordinal * toolCount + t] > 0 }
        val features = groups.map { (f, tool) ->
            val buf = direct(counts[f.ordinal * toolCount + tool] * PATH_STRIDE)
            val ends = IntArray(layers.size)
            var written = 0
            layers.forEachIndexed { i, l ->
                val a = l.lines[f]
                if (a != null) {
                    val qz = quant(l.z.toFloat(), cz, hz)
                    val tools = l.tools?.get(f)
                    var k = 0
                    while (k + 3 < a.size) {
                        if (segmentTool(tools, k / 4, toolCount) != tool) { k += 4; continue }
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
            FeatureLines(f, buf, ends, tool)
        }
        val dequant = Mat4.mul(Mat4.translation(cx, cy, cz), scale3(hx / Q, hy / Q, hz / Q))
        val layerZ = FloatArray(layers.size) { layers[it].z.toFloat() }
        return ToolpathGeometry(features, layerZ, dequant, minX, minY, maxX, maxY, maxZ)
    }

    /** Alat segmen ke-[seg] dari [PreviewLayer.tools] (0 bila tidak ada atau di luar rentang). */
    private fun segmentTool(tools: ByteArray?, seg: Int, toolCount: Int): Int =
        if (tools == null || seg >= tools.size) 0 else (tools[seg].toInt() and 0xFF).coerceAtMost(toolCount - 1)

    /** Jalur urutan cetak untuk tampilan live (dibangun di thread latar). */
    fun live(t: GcodeTimeline): LiveGeometry {
        val n = t.moveCount
        val minX = t.minX - 2f; val maxX = t.maxX + 2f; val minY = t.minY - 2f; val maxY = t.maxY + 2f
        val maxZ = max(t.maxZ + 1f, 1f)
        val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2; val cz = maxZ / 2
        val hx = max((maxX - minX) / 2, 1e-3f); val hy = max((maxY - minY) / 2, 1e-3f); val hz = max(maxZ / 2, 1e-3f)
        val buf = direct(n * 2 * PATH_STRIDE)
        val p = t.points
        for (i in 0 until n) {
            val a = 3 * i
            val ax = p[a]; val ay = p[a + 1]; val az = p[a + 2]
            val bx = p[a + 3]; val by = p[a + 4]; val bz = p[a + 5]
            val ang = ((atan2((by - ay).toDouble(), (bx - ax).toDouble()) + PI) / (2 * PI) * 4096).toInt() and 4095
            val meta = ((t.kinds[i].toInt() shl 12) or ang).toShort()
            buf.putShort(quant(ax, cx, hx)); buf.putShort(quant(ay, cy, hy)); buf.putShort(quant(az, cz, hz)); buf.putShort(meta)
            buf.putShort(quant(bx, cx, hx)); buf.putShort(quant(by, cy, hy)); buf.putShort(quant(bz, cz, hz)); buf.putShort(meta)
        }
        buf.ready()
        val dequant = Mat4.mul(Mat4.translation(cx, cy, cz), scale3(hx / Q, hy / Q, hz / Q))
        return LiveGeometry(t, buf, dequant)
    }

    /**
     * Printhead sederhana (ukuran mm mendekati hotend nyata): nozzle kuningan, blok pemanas,
     * badan toolhead navy dengan garis hijau. Ujung nozzle tepat di titik cetak.
     */
    val printhead: List<HeadPart> by lazy {
        fun part(tris: FloatArray, color: Long, baseZ: Float) = HeadPart(mesh(Mesh("printhead", tris)), Rgba.of(color), baseZ)
        listOf(
            part(nozzle(), 0xFFD9A441, 0f),
            part(SampleModels.box(-8f, -8f, 5f, 8f, 8f, 14f), 0xFFB8C2CC, 5f),
            part(SampleModels.box(-17f, -15f, 16f, 17f, 15f, 38f), 0xFF1E3A5F, 16f),
            part(SampleModels.box(-17.4f, -15.4f, 33f, 17.4f, 15.4f, 34.6f), 0xFF98F92A, 33f),
        )
    }

    /** Kerucut nozzle (ujung Ø0.9 → Ø4.8) + mur heksagonal. */
    private fun nozzle(): FloatArray {
        val out = ArrayList<Float>(600)
        fun tri(vararg v: Float) = v.forEach { out.add(it) }
        fun ring(r0: Float, z0: Float, r1: Float, z1: Float, seg: Int, caps: Boolean) {
            for (k in 0 until seg) {
                val a0 = 2 * PI * k / seg; val a1 = 2 * PI * (k + 1) / seg
                val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat(); val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
                tri(r0 * c0, r0 * s0, z0, r0 * c1, r0 * s1, z0, r1 * c1, r1 * s1, z1)
                tri(r0 * c0, r0 * s0, z0, r1 * c1, r1 * s1, z1, r1 * c0, r1 * s0, z1)
                if (caps) {
                    tri(0f, 0f, z0, r0 * c1, r0 * s1, z0, r0 * c0, r0 * s0, z0)
                    tri(0f, 0f, z1, r1 * c0, r1 * s0, z1, r1 * c1, r1 * s1, z1)
                }
            }
        }
        ring(0.45f, 0f, 2.4f, 3.2f, 20, caps = true)
        ring(4f, 3.2f, 4f, 5f, 6, caps = true)
        return out.toFloatArray()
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
}
