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
 * (unsigned short, [Geometry.liveMeta]: jenis, filamen, arah). Travel (jenis 15) dibuang di vertex shader.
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
    /** Penggaris mm di tepi depan & kiri plat (garis skala + angka tiap 50 mm). */
    val rulerFirst: Int = 0, val rulerCount: Int = 0,
    /** Segitiga pegangan depan plat lalu watermark logo SHARX (hijau, putih), xyz float. */
    val decal: ByteBuffer? = null,
    val handleCount: Int = 0,
    val greenCount: Int = 0,
    val whiteCount: Int = 0,
) {
    /** Salinan float segitiga decal mulai vertex [first] sebanyak [count]. */
    fun decalFloats(first: Int, count: Int): FloatArray {
        val out = FloatArray(count * 3)
        val d = decal ?: return out
        val fb = d.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()
        (fb as Buffer).position(first * 3)
        fb.get(out)
        return out
    }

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
        var change = 0
        var tool = 0
        for (i in 0 until n) {
            while (change < t.toolStart.size && t.toolStart[change] <= i) { tool = t.toolIds[change].toInt(); change++ }
            val a = 3 * i
            val ax = p[a]; val ay = p[a + 1]; val az = p[a + 2]
            val bx = p[a + 3]; val by = p[a + 4]; val bz = p[a + 5]
            val meta = liveMeta(t.kinds[i].toInt(), tool, ax, ay, bx, by)
            buf.putShort(quant(ax, cx, hx)); buf.putShort(quant(ay, cy, hy)); buf.putShort(quant(az, cz, hz)); buf.putShort(meta)
            buf.putShort(quant(bx, cx, hx)); buf.putShort(quant(by, cy, hy)); buf.putShort(quant(bz, cz, hz)); buf.putShort(meta)
        }
        buf.ready()
        val dequant = Mat4.mul(Mat4.translation(cx, cy, cz), scale3(hx / Q, hy / Q, hz / Q))
        return LiveGeometry(t, buf, dequant)
    }

    /**
     * Meta vertex jalur live/build: jenis (4 bit) × 4096 + filamen (4 bit) × 256 + arah segmen (8 bit).
     * Dibaca [Shaders.LIVE_VS] dan renderer perangkat lunak lewat [metaKind], [metaTool], [metaAngle].
     */
    fun liveMeta(kind: Int, tool: Int, ax: Float, ay: Float, bx: Float, by: Float): Short {
        val ang = ((atan2((by - ay).toDouble(), (bx - ax).toDouble()) + PI) / (2 * PI) * 256).toInt() and 255
        return ((kind shl 12) or ((tool and 15) shl 8) or ang).toShort()
    }

    fun metaKind(meta: Int): Int = (meta and 0xFFFF) shr 12
    fun metaTool(meta: Int): Int = (meta shr 8) and 15
    /** Arah segmen (radian, -π..π) dari meta. */
    fun metaAngle(meta: Int): Float = ((meta and 255) + 0.5f) * (2 * PI.toFloat() / 256f) - PI.toFloat()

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
        val ruler = ArrayList<Float>()
        rulerLines(ruler, z)
        val all = minor + major + frame + front + vol + ruler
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
        val (tf, tc) = range(front); val (vf, vc) = range(vol); val (rf, rc) = range(ruler)
        // Pegangan depan + watermark logo.
        val handle = handleTriangles(pz)
        val green = decalTriangles(SharxDecal.GREEN, -0.045f)
        val white = decalTriangles(SharxDecal.WHITE, -0.04f)
        val decal = direct((handle.size + green.size + white.size) * 4)
        handle.forEach { decal.putFloat(it) }; green.forEach { decal.putFloat(it) }; white.forEach { decal.putFloat(it) }
        decal.ready()
        return BedGeometry(
            lines, mf, mc, jf, jc, ff, fc, tf, tc, vf, vc, plate, 6, rf, rc,
            decal, handle.size / 3, green.size / 3, white.size / 3,
        )
    }

    /** Pegangan di depan plat (mm): lebar [HANDLE_W], menjorok [HANDLE_D], sudut depan membulat. */
    const val HANDLE_W = 112f
    const val HANDLE_D = 26f
    /** Logo watermark: lebar (mm) dan pusat Y di pegangan. */
    private const val LOGO_W = 72f
    private const val LOGO_CY = -14.5f

    private fun handleTriangles(z: Float): FloatArray {
        val cx = K2Pro.BUILD_X.toFloat() / 2
        val x0 = cx - HANDLE_W / 2; val x1 = cx + HANDLE_W / 2
        val r = 7f
        // Kontur searah jarum jam dari kiri-belakang: sisi belakang menempel ke tepi depan plat (y = 0).
        val pts = ArrayList<Float>()
        pts += x0; pts += 0f
        for (k in 0..6) { val a = Math.PI + k / 6.0 * Math.PI / 2; pts += (x0 + r + r * cos(a)).toFloat(); pts += (-HANDLE_D + r + r * sin(a)).toFloat() }
        for (k in 0..6) { val a = 1.5 * Math.PI + k / 6.0 * Math.PI / 2; pts += (x1 - r + r * cos(a)).toFloat(); pts += (-HANDLE_D + r + r * sin(a)).toFloat() }
        pts += x1; pts += 0f
        // Kipas dari titik tengah (bentuknya cembung).
        val mx = cx; val my = -HANDLE_D / 2
        val n = pts.size / 2
        val out = FloatArray(n * 9)
        for (i in 0 until n) {
            val j = (i + 1) % n
            val o = i * 9
            out[o] = mx; out[o + 1] = my; out[o + 2] = z
            out[o + 3] = pts[2 * i]; out[o + 4] = pts[2 * i + 1]; out[o + 5] = z
            out[o + 6] = pts[2 * j]; out[o + 7] = pts[2 * j + 1]; out[o + 8] = z
        }
        return out
    }

    /** Rentang sel logo → persegi panjang (2 segitiga) di pegangan; baris atas logo ke arah belakang plat. */
    private fun decalTriangles(runs: ShortArray, z: Float): FloatArray {
        val cell = LOGO_W / SharxDecal.COLUMNS
        val left = K2Pro.BUILD_X.toFloat() / 2 - LOGO_W / 2
        val top = LOGO_CY + SharxDecal.ROWS * cell / 2
        val out = FloatArray(runs.size / 3 * 18)
        var o = 0
        for (k in 0 until runs.size / 3) {
            val row = runs[3 * k]; val c0 = runs[3 * k + 1]; val c1 = runs[3 * k + 2]
            val xa = left + c0 * cell; val xb = left + c1 * cell
            val ya = top - (row + 1) * cell; val yb = top - row * cell
            for (v in floatArrayOf(xa, ya, xb, ya, xb, yb, xa, ya, xb, yb, xa, yb).toList().chunked(2)) {
                out[o++] = v[0]; out[o++] = v[1]; out[o++] = z
            }
        }
        return out
    }

    /**
     * Penggaris: garis skala tiap 10 mm (panjang tiap 50 mm) di luar tepi depan & kiri plat, dan angka 7-segmen
     * tiap 50 mm (angka depan di bawah pegangan dilewati agar tidak menimpa logo).
     */
    private fun rulerLines(out: MutableList<Float>, z: Float) {
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) { out += x1; out += y1; out += z; out += x2; out += y2; out += z }
        val bx = K2Pro.BUILD_X.toFloat(); val by = K2Pro.BUILD_Y.toFloat()
        val hx0 = bx / 2 - HANDLE_W / 2; val hx1 = bx / 2 + HANDLE_W / 2
        var g = 0
        while (g <= K2Pro.BUILD_X) {
            val len = if (g % 50 == 0) 4f else 2f
            line(g.toFloat(), 0f, g.toFloat(), -len)
            if (g % 50 == 0 && (g < hx0 - 8 || g > hx1 + 8)) digits(out, g, g.toFloat(), -6f, z, center = true)
            g += 10
        }
        g = 0
        while (g <= K2Pro.BUILD_Y) {
            val len = if (g % 50 == 0) 4f else 2f
            line(0f, g.toFloat(), -len, g.toFloat())
            if (g % 50 == 0 && g > 0) digits(out, g, -6f, g.toFloat() + 1.6f, z, center = false)
            g += 10
        }
        line(0f, -0.01f, 0f, by)
    }

    /** Angka 7-segmen tinggi [DIGIT_H] mm; [center] = tengah di x, selain itu rata kanan di x; y = sisi atas. */
    private fun digits(out: MutableList<Float>, value: Int, x: Float, yTop: Float, z: Float, center: Boolean) {
        val text = value.toString()
        val w = DIGIT_W; val gap = 1.2f
        val total = text.length * w + (text.length - 1) * gap
        var left = if (center) x - total / 2 else x - total
        for (ch in text) {
            val segs = SEGMENTS[ch - '0']
            val l = left; val r = left + w; val t = yTop; val m = yTop - DIGIT_H / 2; val b = yTop - DIGIT_H
            fun seg(x1: Float, y1: Float, x2: Float, y2: Float) { out += x1; out += y1; out += z; out += x2; out += y2; out += z }
            if ('a' in segs) seg(l, t, r, t)
            if ('b' in segs) seg(r, t, r, m)
            if ('c' in segs) seg(r, m, r, b)
            if ('d' in segs) seg(l, b, r, b)
            if ('e' in segs) seg(l, m, l, b)
            if ('f' in segs) seg(l, t, l, m)
            if ('g' in segs) seg(l, m, r, m)
            left += w + gap
        }
    }

    private const val DIGIT_W = 2.4f
    private const val DIGIT_H = 4.2f
    private val SEGMENTS = listOf("abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg")

    private fun quant(v: Float, c: Float, h: Float): Short =
        ((v - c) / h * Q).roundToInt().coerceIn(-32767, 32767).toShort()

    private fun scale3(x: Float, y: Float, z: Float) = Mat4.identity().also { it[0] = x; it[5] = y; it[10] = z }
}
