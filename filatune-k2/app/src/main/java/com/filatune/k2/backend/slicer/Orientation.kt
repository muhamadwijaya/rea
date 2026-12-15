package com.filatune.k2.backend.slicer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class Axis { X, Y, Z }

/**
 * Orientasi model di plat: putar di sumbu X, lalu Y, lalu Z (derajat, terhadap sumbu plat).
 * Matriks R = Rz·Ry·Rx sehingga putaran Z selalu memutar model di atas plat tanpa membuatnya terguling.
 * Dipakai bersama oleh slicer (mesh yang dipotong) dan viewer (yang terlihat), jadi keduanya sama.
 */
data class Orientation(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    val isNone get() = x == 0.0 && y == 0.0 && z == 0.0

    /** 3×3 baris-mayor. */
    val matrix: DoubleArray by lazy { matrixOf(x, y, z) }

    /** Tambah sudut satu sumbu (nilai yang tampil di layar ikut berubah persis sebesar [deg]). */
    fun rotated(axis: Axis, deg: Double): Orientation = when (axis) {
        Axis.X -> copy(x = norm(x + deg))
        Axis.Y -> copy(y = norm(y + deg))
        Axis.Z -> copy(z = norm(z + deg))
    }

    fun angle(axis: Axis) = when (axis) {
        Axis.X -> x
        Axis.Y -> y
        Axis.Z -> z
    }

    /** Model dibalik (atas jadi bawah) dengan putaran 180° di sumbu X plat. */
    fun flipped(): Orientation {
        // Rx(180)·R, dinyatakan ulang sebagai sudut X/Y/Z.
        val f = doubleArrayOf(1.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0)
        return fromMatrix(mul(f, matrix))
    }

    companion object {
        val NONE = Orientation()

        /** Sudut ke (-180, 180], dibulatkan 0,01° agar tampilan dan kunci cache stabil. */
        fun norm(deg: Double): Double {
            var d = deg % 360.0
            if (d <= -180.0) d += 360.0
            if (d > 180.0) d -= 360.0
            val r = Math.round(d * 100.0) / 100.0
            return if (r == -180.0) 180.0 else r + 0.0 // + 0.0: -0.0 → 0.0
        }

        fun matrixOf(xDeg: Double, yDeg: Double, zDeg: Double): DoubleArray {
            val a = xDeg * PI / 180; val b = yDeg * PI / 180; val c = zDeg * PI / 180
            val ca = cos(a); val sa = sin(a); val cb = cos(b); val sb = sin(b); val cc = cos(c); val sc = sin(c)
            // Rz·Ry·Rx
            return doubleArrayOf(
                cc * cb, cc * sb * sa - sc * ca, cc * sb * ca + sc * sa,
                sc * cb, sc * sb * sa + cc * ca, sc * sb * ca - cc * sa,
                -sb, cb * sa, cb * ca,
            )
        }

        /** Kebalikan [matrixOf] untuk matriks rotasi murni. */
        fun fromMatrix(m: DoubleArray): Orientation {
            val sb = (-m[6]).coerceIn(-1.0, 1.0)
            val b = kotlin.math.asin(sb)
            val a: Double
            val c: Double
            if (abs(sb) < 0.999999) {
                a = atan2(m[7], m[8])
                c = atan2(m[3], m[0])
            } else {
                // Gimbal lock (Y = ±90°): sudut Z dilebur ke X.
                c = 0.0
                a = if (sb > 0) atan2(m[1], m[4]) else atan2(-m[1], m[4])
            }
            return Orientation(norm(a * 180 / PI), norm(b * 180 / PI), norm(c * 180 / PI))
        }

        internal fun mul(p: DoubleArray, q: DoubleArray): DoubleArray {
            val o = DoubleArray(9)
            for (r in 0..2) for (k in 0..2) o[r * 3 + k] = p[r * 3] * q[k] + p[r * 3 + 1] * q[3 + k] + p[r * 3 + 2] * q[6 + k]
            return o
        }

        /**
         * Orientasi yang merebahkan sisi datar terluas ke plat (seperti "Lay on face" di slicer desktop).
         * Kandidat = arah normal dengan luas segitiga terbesar; dipilih yang bidangnya benar-benar
         * menyentuh plat (paling luar di arah itu) dengan luas kontak terbesar. Putaran Z dipertahankan.
         */
        fun layFlat(mesh: Mesh, keepZ: Double = 0.0): Orientation {
            val dir = flattestFace(mesh) ?: return Orientation(0.0, 0.0, keepZ)
            val (nx, ny, nz) = dir
            // Rx membawa normal ke bidang XZ, lalu Ry membawanya ke −Z.
            val a = atan2(ny, nz)
            val w = sqrt(ny * ny + nz * nz)
            val phi = atan2(nx, w)
            val b = PI - phi
            return Orientation(norm(a * 180 / PI), norm(b * 180 / PI), norm(keepZ))
        }

        /** Normal luar (satuan) dari sisi datar dengan luas kontak terbesar, atau null bila mesh kosong. */
        internal fun flattestFace(mesh: Mesh, maxCandidates: Int = 24): Triple<Double, Double, Double>? {
            val t = mesh.tris
            if (t.isEmpty()) return null
            // Kelompokkan segitiga per arah normal (dibulatkan ~1°).
            class Group(var area: Double, var nx: Double, var ny: Double, var nz: Double)
            val groups = HashMap<Long, Group>()
            var o = 0
            while (o < t.size) {
                val ux = (t[o + 3] - t[o]).toDouble(); val uy = (t[o + 4] - t[o + 1]).toDouble(); val uz = (t[o + 5] - t[o + 2]).toDouble()
                val vx = (t[o + 6] - t[o]).toDouble(); val vy = (t[o + 7] - t[o + 1]).toDouble(); val vz = (t[o + 8] - t[o + 2]).toDouble()
                val cx = uy * vz - uz * vy; val cy = uz * vx - ux * vz; val cz = ux * vy - uy * vx
                val len = sqrt(cx * cx + cy * cy + cz * cz)
                o += 9
                if (len < 1e-12) continue
                val nx = cx / len; val ny = cy / len; val nz = cz / len
                val key = (Math.round(nx * 60) + 64) * 16384L + (Math.round(ny * 60) + 64) * 128L + (Math.round(nz * 60) + 64)
                val g = groups.getOrPut(key) { Group(0.0, 0.0, 0.0, 0.0) }
                val area = len / 2
                g.area += area; g.nx += nx * area; g.ny += ny * area; g.nz += nz * area
            }
            if (groups.isEmpty()) return null
            val candidates = groups.values.sortedByDescending { it.area }.take(maxCandidates).map {
                val l = sqrt(it.nx * it.nx + it.ny * it.ny + it.nz * it.nz)
                Triple(it.nx / l, it.ny / l, it.nz / l)
            }
            val b = mesh.bounds
            val tol = max(1e-3, 1e-4 * max(b.sizeX, max(b.sizeY, b.sizeZ)))
            var best: Triple<Double, Double, Double>? = null
            var bestArea = -1.0
            for (c in candidates) {
                val (nx, ny, nz) = c
                // Bidang terluar di arah normal (permukaan yang akan menempel di plat).
                var extreme = -Double.MAX_VALUE
                var i = 0
                while (i < t.size) {
                    extreme = max(extreme, t[i] * nx + t[i + 1] * ny + t[i + 2] * nz)
                    i += 3
                }
                var contact = 0.0
                o = 0
                while (o < t.size) {
                    val d0 = t[o] * nx + t[o + 1] * ny + t[o + 2] * nz
                    val d1 = t[o + 3] * nx + t[o + 4] * ny + t[o + 5] * nz
                    val d2 = t[o + 6] * nx + t[o + 7] * ny + t[o + 8] * nz
                    if (extreme - min(d0, min(d1, d2)) < tol) {
                        val ux = (t[o + 3] - t[o]).toDouble(); val uy = (t[o + 4] - t[o + 1]).toDouble(); val uz = (t[o + 5] - t[o + 2]).toDouble()
                        val vx = (t[o + 6] - t[o]).toDouble(); val vy = (t[o + 7] - t[o + 1]).toDouble(); val vz = (t[o + 8] - t[o + 2]).toDouble()
                        val cx = uy * vz - uz * vy; val cy = uz * vx - ux * vz; val cz = ux * vy - uy * vx
                        // Hanya bagian luas yang menghadap ke luar searah normal.
                        contact += max(0.0, (cx * nx + cy * ny + cz * nz) / 2)
                    }
                    o += 9
                }
                if (contact > bestArea + 1e-9) {
                    bestArea = contact
                    best = c
                }
            }
            return best
        }
    }
}
