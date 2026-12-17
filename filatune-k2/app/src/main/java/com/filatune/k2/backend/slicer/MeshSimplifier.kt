package com.filatune.k2.backend.slicer

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Penerima segitiga dari pembaca model: 9 float (x, y, z tiga titik) di [t]; [t] dipakai ulang pemanggil.
 * [material] = kunci warna mentah ([MaterialTable]), 0 = tanpa warna.
 */
internal fun interface TriangleSink {
    fun add(t: FloatArray, material: Int)
}

/** Ringkasan mesh tanpa menyimpan segitiganya: jumlah, kotak pembatas, dan luas permukaan. */
internal class MeshStats : TriangleSink {
    var count = 0L
        private set
    var area = 0.0
        private set
    private var minX = Double.MAX_VALUE; private var minY = Double.MAX_VALUE; private var minZ = Double.MAX_VALUE
    private var maxX = -Double.MAX_VALUE; private var maxY = -Double.MAX_VALUE; private var maxZ = -Double.MAX_VALUE

    override fun add(t: FloatArray, material: Int) {
        for (j in 0..2) {
            val x = t[j * 3].toDouble(); val y = t[j * 3 + 1].toDouble(); val z = t[j * 3 + 2].toDouble()
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) throw MeshFormatException("Model berisi koordinat tidak valid (NaN/tak hingga).")
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }
        area += triangleArea(t)
        count++
    }

    /** Gabungkan kotak & luas yang dihitung terpisah (mis. salinan objek 3MF). */
    fun include(b: Bounds, triangles: Long, area: Double) {
        if (triangles <= 0) return
        minX = min(minX, b.minX); minY = min(minY, b.minY); minZ = min(minZ, b.minZ)
        maxX = max(maxX, b.maxX); maxY = max(maxY, b.maxY); maxZ = max(maxZ, b.maxZ)
        count += triangles
        this.area += area
    }

    val bounds: Bounds
        get() = if (count == 0L) Bounds(0.0, 0.0, 0.0, 0.0, 0.0, 0.0) else Bounds(minX, minY, minZ, maxX, maxY, maxZ)

    companion object {
        fun triangleArea(t: FloatArray): Double {
            val ux = (t[3] - t[0]).toDouble(); val uy = (t[4] - t[1]).toDouble(); val uz = (t[5] - t[2]).toDouble()
            val vx = (t[6] - t[0]).toDouble(); val vy = (t[7] - t[1]).toDouble(); val vz = (t[8] - t[2]).toDouble()
            val cx = uy * vz - uz * vy; val cy = uz * vx - ux * vz; val cz = ux * vy - uy * vx
            return sqrt(cx * cx + cy * cy + cz * cz) / 2
        }
    }
}

/**
 * Penyederhanaan dengan vertex clustering (Rossignac & Borrel), satu lintasan seperti "out-of-core simplification"
 * (Lindstrom 2000): ruang dibagi kubus berukuran [cell]; semua titik di satu kubus digabung menjadi satu titik.
 * Posisinya meminimalkan jarak kuadrat ke bidang semua segitiga di kubus itu (quadric error), sehingga sudut dan tepi
 * tajam tetap tajam; di permukaan datar/lengkung titik tetap dekat rata-rata posisinya. Titik selalu dijaga di dalam
 * kubusnya, jadi setiap titik bergeser paling jauh satu diagonal kubus ([diagonal] ≤ cell × √3).
 * Pada sumbu yang ukuran modelnya kecil (pelat tipis, lithophane) kubus dipipihkan menjadi paling besar 1/[MIN_ACROSS]
 * ukuran itu, sehingga sisi atas dan bawah pelat tidak pernah jatuh di kubus yang sama.
 * Segitiga yang dua titiknya jatuh di kubus yang sama hilang, segitiga ganda dibuang, dan pasangan yang saling
 * berhadapan (dua sisi dinding yang lebih tipis dari [cell]) dihapus keduanya. Memori sebanding dengan hasil, bukan
 * dengan mesh asli, sehingga model sebesar apa pun bisa disederhanakan sambil dibaca.
 *
 * Dengan [cancelOpposite] = false (tampilan) pasangan berhadapan dipertahankan agar dinding tipis tetap terlihat.
 *
 * Melempar [TooDetailed] bila hasil melebihi [maxTriangles]; pemanggil mengulang dengan kubus lebih besar.
 */
internal class VertexClusterer(
    bounds: Bounds,
    val cell: Double,
    private val maxTriangles: Int,
    private val cancelOpposite: Boolean = true,
    /** Simpan warna per segitiga hasil (warna segitiga asli pertama yang menghasilkannya). */
    private val keepMaterials: Boolean = false,
) : TriangleSink {
    /** Hasil melebihi batas segitiga/titik untuk ukuran kubus ini. */
    class TooDetailed : RuntimeException("mesh terlalu detail untuk ukuran sel ini", null, false, false)

    private val ox = bounds.minX
    private val oy = bounds.minY
    private val oz = bounds.minZ
    private val cx = axisCell(bounds.sizeX)
    private val cy = axisCell(bounds.sizeY)
    private val cz = axisCell(bounds.sizeZ)
    private val ix = 1.0 / cx
    private val iy = 1.0 / cy
    private val iz = 1.0 / cz

    /** Pergeseran titik terbesar: diagonal satu kubus. */
    val diagonal = sqrt(cx * cx + cy * cy + cz * cz)

    private fun axisCell(size: Double) = if (size > 0) min(cell, size / MIN_ACROSS) else cell
    private val cells = LongIntMap(1 shl 16)
    private var sum = DoubleArray(3 shl 14)
    private var hits = IntArray(1 shl 14)

    /**
     * Quadric per titik, relatif ke titik awal kubus pembatas: A (xx, xy, xz, yy, yz, zz), b (3), c = Σw·d², dan
     * W = Σw (luas). Jarak kuadrat rata-rata titik x ke bidang segitiga aslinya = (xᵀAx − 2b·x + c) / W.
     */
    private var quad = DoubleArray(Q shl 14)
    private var vertices = 0
    private var tri = IntArray(3 shl 14)
    private var mat = if (keepMaterials) IntArray(1 shl 14) else IntArray(0)
    private var tris = 0
    private var removed = 0
    private val seen = LongIntMap(1 shl 16)
    private val ids = IntArray(3)

    val triangleCount get() = tris - removed

    override fun add(t: FloatArray, material: Int) {
        for (j in 0..2) ids[j] = vertex(t[j * 3].toDouble(), t[j * 3 + 1].toDouble(), t[j * 3 + 2].toDouble())
        val a = ids[0]; val b = ids[1]; val c = ids[2]
        addQuadric(t, a, b, c) // juga untuk segitiga yang runtuh: bidangnya tetap menentukan posisi titik
        if (a == b || b == c || a == c) return
        // Kunci tanpa arah (titik terurut) + arah putaran (positif bila urutan siklik sama dengan urutan naik).
        val p: Int; val q: Int; val r: Int
        when {
            a < b && a < c -> { p = a; q = b; r = c }
            b < c -> { p = b; q = c; r = a }
            else -> { p = c; q = a; r = b }
        }
        val positive = q < r
        val key = p.toLong() or (min(q, r).toLong() shl 21) or (max(q, r).toLong() shl 42)
        val prev = seen.get(key)
        if (prev >= 0) {
            if ((prev and 1 == 1) == positive) return // segitiga ganda
            if (cancelOpposite) {
                // Dua permukaan berhadapan menyatu: keduanya dibuang (salinan berikutnya mulai lagi dari awal).
                // Setiap tepi kedua segitiga tetap berpasangan dengan tetangganya, jadi mesh tertutup tetap tertutup.
                tri[(prev ushr 1) * 3] = -1
                removed++
                seen.put(key, CANCELLED)
                return
            }
        }
        if (tris >= maxTriangles) throw TooDetailed()
        if (tris * 3 + 3 > tri.size) tri = tri.copyOf(min(tri.size * 2, maxTriangles * 3 + 3).coerceAtLeast(tris * 3 + 3))
        tri[tris * 3] = a; tri[tris * 3 + 1] = b; tri[tris * 3 + 2] = c
        if (keepMaterials) {
            if (tris >= mat.size) mat = mat.copyOf(min(mat.size * 2, maxTriangles + 1).coerceAtLeast(tris + 1))
            mat[tris] = material
        }
        if (prev < 0) seen.put(key, (tris shl 1) or (if (positive) 1 else 0))
        tris++
    }

    private fun vertex(x: Double, y: Double, z: Double): Int {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) throw MeshFormatException("Model berisi koordinat tidak valid (NaN/tak hingga).")
        val key = index(x, ox, ix).toLong() or (index(y, oy, iy).toLong() shl 21) or (index(z, oz, iz).toLong() shl 42)
        var id = cells.get(key)
        if (id < 0) {
            if (vertices >= MAX_VERTICES) throw TooDetailed()
            id = vertices++
            if (id >= hits.size) {
                hits = hits.copyOf(hits.size * 2)
                sum = sum.copyOf(hits.size * 3)
                quad = quad.copyOf(hits.size * Q)
            }
            cells.put(key, id)
        }
        sum[id * 3] += x; sum[id * 3 + 1] += y; sum[id * 3 + 2] += z
        hits[id]++
        return id
    }

    private fun index(v: Double, o: Double, inv: Double): Int = floor((v - o) * inv).toInt().coerceIn(0, MAX_INDEX)

    /** Tambahkan bidang segitiga (dibobot luasnya) ke quadric titik-titik kubusnya. */
    private fun addQuadric(t: FloatArray, a: Int, b: Int, c: Int) {
        val px = t[0] - ox; val py = t[1] - oy; val pz = t[2] - oz
        val ux = t[3] - t[0].toDouble(); val uy = t[4] - t[1].toDouble(); val uz = t[5] - t[2].toDouble()
        val vx = t[6] - t[0].toDouble(); val vy = t[7] - t[1].toDouble(); val vz = t[8] - t[2].toDouble()
        val kx = uy * vz - uz * vy; val ky = uz * vx - ux * vz; val kz = ux * vy - uy * vx
        val len = sqrt(kx * kx + ky * ky + kz * kz)
        if (len < 1e-30) return
        // Bidang n·x + d = 0 dengan |n| = 1, bobot = luas: A += w·n·nᵀ, b -= w·d·n.
        val nx = kx / len; val ny = ky / len; val nz = kz / len
        val d = -(nx * px + ny * py + nz * pz)
        val w = len / 2
        accumulate(a, w, nx, ny, nz, d)
        if (b != a) accumulate(b, w, nx, ny, nz, d)
        if (c != a && c != b) accumulate(c, w, nx, ny, nz, d)
    }

    private fun accumulate(v: Int, w: Double, nx: Double, ny: Double, nz: Double, d: Double) {
        val q = v * Q
        quad[q] += w * nx * nx; quad[q + 1] += w * nx * ny; quad[q + 2] += w * nx * nz
        quad[q + 3] += w * ny * ny; quad[q + 4] += w * ny * nz; quad[q + 5] += w * nz * nz
        quad[q + 6] -= w * d * nx; quad[q + 7] -= w * d * ny; quad[q + 8] -= w * d * nz
        quad[q + 9] += w * d * d; quad[q + 10] += w
    }

    /**
     * Titik wakil kubus [v]: minimum quadric dengan pseudo-invers relatif ke rata-rata posisi (arah yang tidak
     * ditentukan bidang, mis. sepanjang permukaan datar, tetap di rata-rata), lalu dijaga di dalam kubusnya.
     */
    private fun representative(v: Int, out: FloatArray, o: Int, eig: DoubleArray, vec: DoubleArray) {
        val n = hits[v].toDouble()
        val mx = sum[v * 3] / n - ox; val my = sum[v * 3 + 1] / n - oy; val mz = sum[v * 3 + 2] / n - oz
        val q = v * Q
        val axx = quad[q]; val axy = quad[q + 1]; val axz = quad[q + 2]
        val ayy = quad[q + 3]; val ayz = quad[q + 4]; val azz = quad[q + 5]
        var x = mx; var y = my; var z = mz
        if (axx + ayy + azz > 0) {
            // r = b − A·m; y = V·Λ⁺·Vᵀ·r
            val rx = quad[q + 6] - (axx * mx + axy * my + axz * mz)
            val ry = quad[q + 7] - (axy * mx + ayy * my + ayz * mz)
            val rz = quad[q + 8] - (axz * mx + ayz * my + azz * mz)
            eigen3(axx, axy, axz, ayy, ayz, azz, eig, vec)
            val top = max(eig[0], max(eig[1], eig[2]))
            for (k in 0..2) {
                val l = eig[k]
                if (l <= top * EIGEN_CUTOFF) continue
                val ex = vec[k * 3]; val ey = vec[k * 3 + 1]; val ez = vec[k * 3 + 2]
                val f = (ex * rx + ey * ry + ez * rz) / l
                x += f * ex; y += f * ey; z += f * ez
            }
            // Dalam kubus rata-rata (semua titik aslinya ada di kubus yang sama).
            x = clampCell(x, mx, cx, ix); y = clampCell(y, my, cy, iy); z = clampCell(z, mz, cz, iz)
            val weight = quad[q + 10]
            if (weight > 0) {
                val e = x * (axx * x + axy * y + axz * z) + y * (axy * x + ayy * y + ayz * z) + z * (axz * x + ayz * y + azz * z) -
                    2 * (quad[q + 6] * x + quad[q + 7] * y + quad[q + 8] * z) + quad[q + 9]
                errorSum += sqrt(max(e, 0.0) / weight)
                errorCount++
            }
        }
        out[o] = (x + ox).toFloat(); out[o + 1] = (y + oy).toFloat(); out[o + 2] = (z + oz).toFloat()
    }

    private fun clampCell(v: Double, mean: Double, size: Double, inv: Double): Double {
        val lo = floor(mean * inv).coerceIn(0.0, MAX_INDEX.toDouble()) * size
        return v.coerceIn(lo, lo + size)
    }
    private var errorSum = 0.0
    private var errorCount = 0

    /** Jarak rata-rata titik hasil ke bidang segitiga aslinya (mm), tersedia setelah [toArray]. */
    val meanError: Double get() = if (errorCount > 0) errorSum / errorCount else 0.0

    /** Warna segitiga hasil (urutan sama dengan [toArray]); null bila tidak disimpan. */
    fun materials(): IntArray? {
        if (!keepMaterials) return null
        val out = IntArray(triangleCount)
        var o = 0
        for (k in 0 until tris) if (tri[k * 3] >= 0) out[o++] = mat[k]
        return out
    }

    /** Segitiga hasil (9 float per segitiga); titik = wakil kubusnya (lihat [representative]). */
    fun toArray(): FloatArray {
        val pos = FloatArray(vertices * 3)
        val eig = DoubleArray(3)
        val vec = DoubleArray(9)
        for (v in 0 until vertices) representative(v, pos, v * 3, eig, vec)
        val out = FloatArray(triangleCount * 9)
        var o = 0
        for (k in 0 until tris) {
            if (tri[k * 3] < 0) continue
            for (j in 0..2) {
                val v = tri[k * 3 + j]
                out[o++] = pos[v * 3]; out[o++] = pos[v * 3 + 1]; out[o++] = pos[v * 3 + 2]
            }
        }
        return out
    }

    companion object {
        /** Kubus paling besar 1/MIN_ACROSS ukuran model di setiap sumbu. */
        const val MIN_ACROSS = 8
        private const val Q = 11
        /** Nilai eigen di bawah bagian ini dari yang terbesar dianggap nol (arah tak ditentukan bidang). */
        private const val EIGEN_CUTOFF = 1e-3
        private const val MAX_INDEX = (1 shl 21) - 1
        private const val MAX_VERTICES = (1 shl 21) - 1
        private const val CANCELLED = -2
    }
}

internal object MeshSimplifier {
    /** Hasil dibidik sekitar bagian ini dari batas, agar perkiraan ukuran sel jarang perlu diulang. */
    private const val AIM = 0.8

    /**
     * Ukuran kubus awal agar hasil ± [target] segitiga. Permukaan seluas A yang dipotong kubus c menyentuh ± 1,5·A/c²
     * kubus (rata-rata proyeksi ke tiga sumbu), dan mesh tertutup punya ± 2 segitiga per titik: T ≈ 3·A/c².
     */
    fun cellFor(stats: MeshStats, target: Int): Double {
        val b = stats.bounds
        val ext = maxOf(b.sizeX, b.sizeY, b.sizeZ, 1e-3)
        val minCell = ext / ((1 shl 21) - 2)
        val est = if (stats.area > 0) sqrt(3.0 * stats.area / (target * AIM)) else ext / 1024
        return max(est, minCell)
    }

    /**
     * Hasil penyederhanaan: segitiga, warna mentahnya (bila diminta), pergeseran titik terbesar (diagonal kubus) &
     * jarak rata-rata ke permukaan asli (mm).
     */
    class Result(val tris: FloatArray, val maxDeviation: Double, val meanError: Double, val materials: IntArray? = null)

    /**
     * Sederhanakan segitiga yang dikirim [emit] menjadi paling banyak [target] segitiga. [emit] bisa dipanggil lebih
     * dari sekali (membaca file lagi) bila perkiraan pertama terlalu halus.
     */
    fun simplify(stats: MeshStats, target: Int, cancelOpposite: Boolean = true, materials: Boolean = false, emit: (TriangleSink) -> Unit): Result {
        var cell = cellFor(stats, target)
        repeat(MAX_TRIES) {
            val c = VertexClusterer(stats.bounds, cell, target, cancelOpposite, materials)
            try {
                emit(c)
                val tris = c.toArray()
                return Result(tris, c.diagonal, c.meanError, c.materials())
            } catch (_: VertexClusterer.TooDetailed) {
                cell *= 1.5
            }
        }
        throw MeshFormatException("Model tidak bisa disederhanakan.")
    }

    /** Sederhanakan segitiga di memori (mis. untuk tampilan GPU). */
    fun simplify(tris: FloatArray, target: Int, cancelOpposite: Boolean = true): FloatArray = simplify(tris, null, target, cancelOpposite).first

    /** Seperti [simplify], dengan warna per segitiga [ids] (indeks palet) yang ikut ke hasil. */
    fun simplify(tris: FloatArray, ids: ByteArray?, target: Int, cancelOpposite: Boolean): Pair<FloatArray, ByteArray?> {
        val stats = MeshStats()
        val t = FloatArray(9)
        var i = 0
        while (i < tris.size) {
            System.arraycopy(tris, i, t, 0, 9)
            stats.add(t, 0)
            i += 9
        }
        val r = simplify(stats, target, cancelOpposite, materials = ids != null) { sink ->
            var k = 0
            while (k < tris.size) {
                System.arraycopy(tris, k, t, 0, 9)
                sink.add(t, if (ids != null) ids[k / 9].toInt() and 0xFF else 0)
                k += 9
            }
        }
        return r.tris to r.materials?.let { m -> ByteArray(m.size) { m[it].toByte() } }
    }

    private const val MAX_TRIES = 12
}

/**
 * Nilai & vektor eigen matriks simetris 3×3 (Jacobi). [eig] = 3 nilai, [vec] = 3 vektor satuan (vektor k di
 * vec[k*3 .. k*3+2]).
 */
internal fun eigen3(axx: Double, axy: Double, axz: Double, ayy: Double, ayz: Double, azz: Double, eig: DoubleArray, vec: DoubleArray) {
    val a = doubleArrayOf(axx, axy, axz, axy, ayy, ayz, axz, ayz, azz)
    // v: kolom = vektor eigen
    val v = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
    for (sweep in 0 until 32) {
        val off = a[1] * a[1] + a[2] * a[2] + a[5] * a[5]
        val diag = a[0] * a[0] + a[4] * a[4] + a[8] * a[8]
        if (off <= 1e-30 * diag || off == 0.0) break
        for ((p, q) in PAIRS) {
            val apq = a[p * 3 + q]
            if (apq == 0.0) continue
            val app = a[p * 3 + p]; val aqq = a[q * 3 + q]
            val theta = (aqq - app) / (2 * apq)
            val t = (if (theta >= 0) 1.0 else -1.0) / (kotlin.math.abs(theta) + sqrt(theta * theta + 1))
            val c = 1 / sqrt(t * t + 1)
            val s = t * c
            for (k in 0..2) {
                val akp = a[k * 3 + p]; val akq = a[k * 3 + q]
                a[k * 3 + p] = c * akp - s * akq
                a[k * 3 + q] = s * akp + c * akq
            }
            for (k in 0..2) {
                val apk = a[p * 3 + k]; val aqk = a[q * 3 + k]
                a[p * 3 + k] = c * apk - s * aqk
                a[q * 3 + k] = s * apk + c * aqk
            }
            for (k in 0..2) {
                val vkp = v[k * 3 + p]; val vkq = v[k * 3 + q]
                v[k * 3 + p] = c * vkp - s * vkq
                v[k * 3 + q] = s * vkp + c * vkq
            }
        }
    }
    for (k in 0..2) {
        eig[k] = a[k * 3 + k]
        vec[k * 3] = v[k]; vec[k * 3 + 1] = v[3 + k]; vec[k * 3 + 2] = v[6 + k]
    }
}

private val PAIRS = arrayOf(0 to 1, 0 to 2, 1 to 2)
