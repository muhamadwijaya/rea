package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.LayerOutline
import com.filatune.k2.backend.slicer.PreviewLayer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt

private const val Q = 32767f

/**
 * Garis yang terus bertambah: ditulis satu thread (slicer), dibaca thread gambar. Data disimpan
 * dalam potongan buffer tetap (tidak pernah dipindah), dan hanya bagian yang sudah diumumkan lewat
 * [published] yang boleh dibaca — penulisan berikutnya selalu di belakangnya.
 */
class GrowingLines internal constructor(private val maxVertices: Int) {
    /** Potongan + jumlah vertex terisi; diganti utuh (volatile) setiap pengumuman. */
    class Published(val chunks: List<ByteBuffer>, val counts: IntArray) {
        val vertexCount = counts.sum()
    }

    @Volatile var published = Published(emptyList(), IntArray(0))
        private set

    private val chunks = ArrayList<ByteBuffer>()
    private var used = 0
    private var total = 0

    val full get() = total >= maxVertices

    /** Tambah satu segmen (koordinat terkuantisasi + meta). Hanya thread penulis. */
    internal fun segment(x1: Short, y1: Short, z: Short, x2: Short, y2: Short, meta: Short): Boolean {
        if (total + 2 > maxVertices) return false
        if (chunks.isEmpty() || used + 2 > CHUNK_VERTICES) {
            chunks += ByteBuffer.allocateDirect(CHUNK_VERTICES * Geometry.PATH_STRIDE).order(ByteOrder.nativeOrder())
            used = 0
        }
        val b = chunks.last()
        var o = used * Geometry.PATH_STRIDE
        b.putShort(o, x1); b.putShort(o + 2, y1); b.putShort(o + 4, z); b.putShort(o + 6, meta)
        o += Geometry.PATH_STRIDE
        b.putShort(o, x2); b.putShort(o + 2, y2); b.putShort(o + 4, z); b.putShort(o + 6, meta)
        used += 2
        total += 2
        return true
    }

    /** Umumkan semua yang sudah ditulis (happens-before lewat volatile). */
    internal fun publish() {
        val n = chunks.size
        if (n == 0) return
        // Segmen selalu 2 vertex dan ukuran potongan genap → potongan selain terakhir selalu penuh.
        published = Published(chunks.toList(), IntArray(n) { if (it < n - 1) CHUNK_VERTICES else used })
    }

    companion object {
        /** 64 Ki vertex (512 KB) per potongan: cukup kecil untuk diunggah ulang saat bertambah. */
        const val CHUNK_VERTICES = 65_536
    }
}

/**
 * Model yang sedang di-slice untuk viewer 3D: kontur sampel (samar, tahap pemotongan) dan jalur
 * setiap layer yang selesai (warna fitur, tahap jalur), plus posisi nozzle terakhir. Kuantisasi
 * tetap dari kotak model sehingga data lama tidak perlu ditulis ulang saat bertambah.
 * Format vertex sama dengan [LiveGeometry] (x,y,z short + jenis × 4096 + arah).
 */
class BuildGeometry(minX: Float, minY: Float, maxX: Float, maxY: Float, maxZ: Float, maxVertices: Int = 3_000_000) {
    // Margin untuk brim/skirt/support di luar model.
    private val x0 = minX - MARGIN
    private val y0 = minY - MARGIN
    private val x1 = maxX + MARGIN
    private val y1 = maxY + MARGIN
    private val z1 = max(maxZ, 1f) + 1f
    private val cx = (x0 + x1) / 2; private val cy = (y0 + y1) / 2; private val cz = z1 / 2
    private val hx = max((x1 - x0) / 2, 1e-3f); private val hy = max((y1 - y0) / 2, 1e-3f); private val hz = max(z1 / 2, 1e-3f)

    /** Kuantisasi → mm dunia. */
    val dequant: FloatArray = Mat4.mul(Mat4.translation(cx, cy, cz), Mat4.identity().also { it[0] = hx / Q; it[5] = hy / Q; it[10] = hz / Q })

    val outlines = GrowingLines(400_000)
    val paths = GrowingLines(maxVertices)

    /** Ujung nozzle terakhir (mm dunia) + tinggi & tebal layer teratas; null = belum ada jalur. */
    class Head(val x: Float, val y: Float, val z: Float, val layerHeight: Float, val layers: Int)

    @Volatile var head: Head? = null
        private set

    val bounds = floatArrayOf(minX, minY, 0f, maxX, maxY, maxZ)

    fun quantZ(z: Float) = (z - cz) / hz * Q
    fun x(q: Short) = cx + q * hx / Q
    fun y(q: Short) = cy + q * hy / Q
    fun z(q: Short) = cz + q * hz / Q

    private fun qx(v: Float) = ((v - cx) / hx * Q).coerceIn(-Q, Q).roundToInt().toShort()
    private fun qy(v: Float) = ((v - cy) / hy * Q).coerceIn(-Q, Q).roundToInt().toShort()
    private fun qz(v: Float) = ((v - cz) / hz * Q).coerceIn(-Q, Q).roundToInt().toShort()

    private fun meta(kind: Int, ax: Float, ay: Float, bx: Float, by: Float): Short {
        val ang = ((atan2((by - ay).toDouble(), (bx - ax).toDouble()) + PI) / (2 * PI) * 4096).toInt() and 4095
        return ((kind shl 12) or ang).toShort()
    }

    /** Kontur sampel tahap pemotongan (thread slicer). */
    fun addOutline(o: LayerOutline) {
        val z = qz(o.z)
        for (r in o.rings) {
            val m = r.size / 2
            if (m < 2) continue
            for (k in 0 until m) {
                val j = (k + 1) % m
                val ax = r[2 * k]; val ay = r[2 * k + 1]; val bx = r[2 * j]; val by = r[2 * j + 1]
                if (!outlines.segment(qx(ax), qy(ay), z, qx(bx), qy(by), meta(Feature.OUTER_WALL.ordinal, ax, ay, bx, by))) break
            }
        }
        outlines.publish()
    }

    /** Satu layer jalur selesai (thread slicer). Fitur detail dilewati bila batas memori hampir habis. */
    fun addLayer(l: PreviewLayer, headX: Float, headY: Float) {
        val z = qz(l.z.toFloat())
        val tight = paths.full
        for ((f, a) in l.lines) {
            if (tight && f != Feature.OUTER_WALL) continue
            var k = 0
            while (k + 3 < a.size) {
                val ax = a[k]; val ay = a[k + 1]; val bx = a[k + 2]; val by = a[k + 3]
                if (!paths.segment(qx(ax), qy(ay), z, qx(bx), qy(by), meta(f.ordinal, ax, ay, bx, by))) break
                k += 4
            }
        }
        paths.publish()
        head = Head(headX, headY, l.z.toFloat(), l.height.toFloat(), (head?.layers ?: 0) + 1)
    }

    private companion object {
        const val MARGIN = 25f
    }
}

/** Keadaan build untuk satu frame: diambil sekali saat frame dibuat agar semua bagian konsisten. */
class BuildView(val geometry: BuildGeometry) {
    val outlines = geometry.outlines.published
    val paths = geometry.paths.published
    val head = geometry.head
}
