package com.filatune.k2.backend.slicer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Kotak pembatas model dalam mm. */
data class Bounds(
    val minX: Double, val minY: Double, val minZ: Double,
    val maxX: Double, val maxY: Double, val maxZ: Double,
) {
    val sizeX get() = maxX - minX
    val sizeY get() = maxY - minY
    val sizeZ get() = maxZ - minZ
}

/**
 * Mesh segitiga: setiap segitiga memakai 9 float berurutan (x, y, z untuk tiga titik).
 * Arah titik mengikuti normal luar (aturan tangan kanan), seperti STL yang benar.
 * [colors] = warna per segitiga untuk model multi-warna (null = satu warna).
 */
class Mesh(val name: String, val tris: FloatArray, val colors: MeshColors? = null) {
    init {
        require(tris.size % 9 == 0) { "Data segitiga tidak lengkap" }
        require(colors == null || colors.ids.size == tris.size / 9) { "Jumlah warna tidak sama dengan jumlah segitiga" }
    }

    /** Mesh yang sama tanpa warna. */
    fun withoutColors(): Mesh = if (colors == null) this else Mesh(name, tris)

    val triangleCount get() = tris.size / 9

    val bounds: Bounds by lazy {
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        var i = 0
        while (i < tris.size) {
            val x = tris[i].toDouble(); val y = tris[i + 1].toDouble(); val z = tris[i + 2].toDouble()
            minX = min(minX, x); maxX = max(maxX, x)
            minY = min(minY, y); maxY = max(maxY, y)
            minZ = min(minZ, z); maxZ = max(maxZ, z)
            i += 3
        }
        if (tris.isEmpty()) Bounds(0.0, 0.0, 0.0, 0.0, 0.0, 0.0) else Bounds(minX, minY, minZ, maxX, maxY, maxZ)
    }

    /** Kotak pembatas setelah diputar [o] (belum diskalakan/digeser). */
    fun orientedBounds(o: Orientation): Bounds {
        if (o.isNone) return bounds
        val m = o.matrix
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        var i = 0
        while (i < tris.size) {
            val x = tris[i].toDouble(); val y = tris[i + 1].toDouble(); val z = tris[i + 2].toDouble()
            val rx = m[0] * x + m[1] * y + m[2] * z
            val ry = m[3] * x + m[4] * y + m[5] * z
            val rz = m[6] * x + m[7] * y + m[8] * z
            minX = min(minX, rx); maxX = max(maxX, rx)
            minY = min(minY, ry); maxY = max(maxY, ry)
            minZ = min(minZ, rz); maxZ = max(maxZ, rz)
            i += 3
        }
        return if (tris.isEmpty()) Bounds(0.0, 0.0, 0.0, 0.0, 0.0, 0.0) else Bounds(minX, minY, minZ, maxX, maxY, maxZ)
    }

    /**
     * Putar [o], skala (persen), letakkan di atas plat (Z min = 0) dan pusatkan di [centerX], [centerY].
     * Putaran murni tidak membalik arah segitiga, jadi normal luar tetap benar.
     */
    fun placed(scalePercent: Double, o: Orientation, centerX: Double, centerY: Double): Mesh {
        val s = scalePercent / 100.0
        val m = o.matrix
        val out = FloatArray(tris.size)
        var i = 0
        while (i < tris.size) {
            val x = tris[i].toDouble(); val y = tris[i + 1].toDouble(); val z = tris[i + 2].toDouble()
            out[i] = ((m[0] * x + m[1] * y + m[2] * z) * s).toFloat()
            out[i + 1] = ((m[3] * x + m[4] * y + m[5] * z) * s).toFloat()
            out[i + 2] = ((m[6] * x + m[7] * y + m[8] * z) * s).toFloat()
            i += 3
        }
        val b = Mesh(name, out).bounds
        val dx = centerX - (b.minX + b.maxX) / 2
        val dy = centerY - (b.minY + b.maxY) / 2
        val dz = -b.minZ
        i = 0
        while (i < out.size) {
            out[i] = (out[i] + dx).toFloat()
            out[i + 1] = (out[i + 1] + dy).toFloat()
            out[i + 2] = (out[i + 2] + dz).toFloat()
            i += 3
        }
        return Mesh(name, out, colors)
    }
}

/** Model contoh bawaan agar slicer bisa dicoba tanpa file. */
object SampleModels {
    data class Sample(val id: String, val label: String, val note: String, val build: () -> Mesh)

    val all = listOf(
        Sample("cube", "Kubus kalibrasi 20 mm", "Cek dimensi, dinding & permukaan atas") { cube() },
        Sample("vase", "Silinder Ø40 × 60 mm", "Cocok untuk mode vas (spiral)") { cylinder() },
        Sample("bridge", "Uji jembatan & overhang", "Dua pilar dengan jembatan 40 mm") { bridge() },
        Sample("two-color", "Kubus 2 warna", "Coba cetak multi-warna CFS: bawah putih, atas merah") { twoColorCube() },
        Sample("flexi", "Ular flexi 100 mm", "Coba Flexi di Opsi slicing: lempeng dipotong jadi ruas bersendi") { flexiSnake() },
        Sample("flexi-sphere", "Bola flexi Ø50 mm", "Untuk preset kategori Bola: pita putar, cincin, spiral") { flexiSphere() },
        Sample("flexi-panel", "Panel flexi 80 × 80 mm", "Untuk preset Panel: kisi ubin, kelopak radial") { flexiPanel() },
        Sample("flexi-coupon", "Kupon uji celah Flexi", "Batang 120 mm, 6 sendi dengan celah 0,20 → 0,45 mm: cetak, lalu pilih celah termulus") { flexiCoupon() },
    )

    fun byId(id: String) = all.firstOrNull { it.id == id }

    fun cube(size: Float = 20f) = Mesh("kubus-20mm", box(0f, 0f, 0f, size, size, size))

    fun cylinder(radius: Float = 20f, height: Float = 60f, segments: Int = 96): Mesh {
        val out = ArrayList<Float>(segments * 36)
        fun add(vararg v: Float) = v.forEach { out.add(it) }
        for (k in 0 until segments) {
            val a0 = 2 * PI * k / segments
            val a1 = 2 * PI * (k + 1) / segments
            val x0 = (radius * cos(a0)).toFloat(); val y0 = (radius * sin(a0)).toFloat()
            val x1 = (radius * cos(a1)).toFloat(); val y1 = (radius * sin(a1)).toFloat()
            // Dinding (dua segitiga, normal keluar).
            add(x0, y0, 0f, x1, y1, 0f, x1, y1, height)
            add(x0, y0, 0f, x1, y1, height, x0, y0, height)
            // Tutup atas (normal +Z) dan bawah (normal −Z).
            add(0f, 0f, height, x0, y0, height, x1, y1, height)
            add(0f, 0f, 0f, x1, y1, 0f, x0, y0, 0f)
        }
        return Mesh("silinder-40x60mm", out.toFloatArray())
    }

    /** Kubus [size] mm: separuh bawah warna 0 (putih), separuh atas warna 1 (merah); satu kali ganti filamen. */
    fun twoColorCube(size: Float = 20f): Mesh {
        val lower = box(0f, 0f, 0f, size, size, size / 2)
        val upper = box(0f, 0f, size / 2, size, size, size)
        val ids = ByteArray((lower.size + upper.size) / 9) { if (it < lower.size / 9) 0 else 1 }
        val palette = listOf(ModelColor(0xFFE6E6E6.toInt(), "Putih"), ModelColor(0xFFE53935.toInt(), "Merah"))
        return Mesh("kubus-2-warna", lower + upper, MeshColors(ids, palette))
    }

    /** Lempeng panjang 100 × 18 × 6 mm untuk mencoba Flexi (ruas bersendi). */
    fun flexiSnake(): Mesh = Mesh("ular-flexi", box(0f, 0f, 0f, 100f, 18f, 6f))

    /** Bola Ø50 mm (di atas plat) untuk preset bola. */
    fun flexiSphere(r: Float = 25f, seg: Int = 72, rings: Int = 36): Mesh {
        val out = FloatArray(seg * rings * 18)
        var n = 0
        fun p(i: Int, j: Int, k: Int) {
            val th = PI * j / rings
            val ph = 2 * PI * i / seg
            out[n++] = (r * sin(th) * cos(ph)).toFloat()
            out[n++] = (r * sin(th) * sin(ph)).toFloat()
            out[n++] = (r - r * cos(th)).toFloat()
        }
        for (j in 0 until rings) for (i in 0 until seg) {
            if (j > 0) { p(i, j, 0); p(i + 1, j + 1, 0); p(i + 1, j, 0) }
            if (j < rings - 1) { p(i, j, 0); p(i, j + 1, 0); p(i + 1, j + 1, 0) }
        }
        return Mesh("bola-flexi", out.copyOf(n))
    }

    /** Panel 80 × 80 × 4 mm untuk preset panel. */
    fun flexiPanel(): Mesh = Mesh("panel-flexi", box(0f, 0f, 0f, 80f, 80f, 4f))

    /** Kupon kalibrasi celah: batang 120 × 18 × 6 mm (aktifkan "Uji celah" di Flexi). */
    fun flexiCoupon(): Mesh = Mesh("kupon-celah-flexi", box(0f, 0f, 0f, 120f, 18f, 6f))

    fun bridge(): Mesh {
        val pillarA = box(0f, 0f, 0f, 10f, 20f, 20f)
        val pillarB = box(50f, 0f, 0f, 60f, 20f, 20f)
        val deck = box(0f, 0f, 20f, 60f, 20f, 24f)
        return Mesh("uji-jembatan", pillarA + pillarB + deck)
    }

    /** Kotak tertutup dengan normal keluar. */
    fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float): FloatArray {
        val p = arrayOf(
            floatArrayOf(x0, y0, z0), floatArrayOf(x1, y0, z0), floatArrayOf(x1, y1, z0), floatArrayOf(x0, y1, z0),
            floatArrayOf(x0, y0, z1), floatArrayOf(x1, y0, z1), floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1),
        )
        val faces = arrayOf(
            intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), // bawah
            intArrayOf(4, 5, 6), intArrayOf(4, 6, 7), // atas
            intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), // depan (y0)
            intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), // belakang (y1)
            intArrayOf(1, 2, 6), intArrayOf(1, 6, 5), // kanan (x1)
            intArrayOf(3, 0, 4), intArrayOf(3, 4, 7), // kiri (x0)
        )
        val out = FloatArray(faces.size * 9)
        var i = 0
        for (f in faces) for (v in f) for (c in 0..2) out[i++] = p[v][c]
        return out
    }
}
