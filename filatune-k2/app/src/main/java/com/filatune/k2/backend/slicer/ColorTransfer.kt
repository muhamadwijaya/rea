package com.filatune.k2.backend.slicer

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Warna model yang diedit di aplikasi lain (mis. Desain 3D/SolidCraft, yang mengekspor STL tanpa warna) dipulihkan
 * dari model berwarna aslinya: tiap segitiga hasil edit mengambil warna permukaan asli terdekat yang menghadap ke
 * arah yang sama. Posisi hasil edit boleh bergeser atau berganti sumbu tegak (Y-up); bentuk tambahan pengguna
 * mengambil warna permukaan terdekat.
 */
object ColorTransfer {
    /** Jumlah titik contoh permukaan asli paling banyak (memori & waktu tetap wajar untuk model besar). */
    private const val MAX_SAMPLES = 400_000
    /** Titik hasil edit yang dipakai menilai kecocokan posisi. */
    private const val PROBES = 600
    private const val MAX_CELLS_PER_AXIS = 64
    /** Hukuman jarak (mm) bila arah permukaan berlawanan: sisi depan/belakang dinding tipis tidak tertukar. */
    private const val FLIP_PENALTY = 1.0
    /** Batas pencarian (cincin sel) saat menilai posisi kandidat. */
    private const val PROBE_RINGS = 4
    private const val REFINE_RINGS = 6
    private const val REFINE_STEPS = 6

    /**
     * [target] dengan warna [source]; null bila [source] tidak berwarna atau bentuknya tidak cocok (bukan hasil
     * edit model itu).
     */
    fun transfer(source: Mesh, target: Mesh, cancelled: () -> Boolean = { false }): Mesh? {
        val colors = source.colors ?: return null
        if (target.tris.isEmpty() || source.tris.isEmpty()) return null
        val index = SampleIndex.of(source, colors)
        val diag = index.diagonal
        // Kandidat posisi: sumbu tegak apa adanya atau Y↔Z (±90° di X); tiap sumbu tanpa geser atau disejajarkan
        // di sisi min, sisi max, atau tengah kotak batas (bentuk tambahan pengguna hanya menggeser satu sisi).
        // Kandidat terbaik lalu disempurnakan dengan menggeser ke titik permukaan terdekat.
        var best: Transform? = null
        var bestScore = Double.MAX_VALUE
        val sb = Transform.bounds(source.tris, null)
        for (rot in ROTATIONS) {
            val rotated = Transform(rot, DoubleArray(3))
            val tb = Transform.bounds(target.tris, rotated)
            val options = Array(3) { a ->
                doubleArrayOf(sb[a] - tb[a], sb[a + 3] - tb[a + 3], (sb[a] + sb[a + 3]) / 2 - (tb[a] + tb[a + 3]) / 2)
            }
            val candidates = ArrayList<DoubleArray>()
            candidates += DoubleArray(3)
            for (x in options[0]) for (y in options[1]) for (z in options[2]) candidates += doubleArrayOf(x, y, z)
            for (t in candidates) {
                if (cancelled()) return null
                val tf = Transform(rot, t)
                val score = index.medianDistance(target, tf)
                if (score < bestScore) { bestScore = score; best = tf }
            }
        }
        best = best?.let { index.refine(target, it) }?.also { bestScore = index.medianDistance(target, it) } ?: best
        val tf = best ?: return null
        if (bestScore > max(2.0, diag * 0.05)) return null
        val n = target.tris.size / 9
        val ids = ByteArray(n)
        val p = DoubleArray(3)
        val nrm = DoubleArray(3)
        for (i in 0 until n) {
            if (i and 0xFFF == 0 && cancelled()) return null
            centroidNormal(target.tris, i, tf, p, nrm)
            ids[i] = colors.ids[index.nearest(p, nrm)]
        }
        return Mesh(target.name, target.tris, MeshColors(ids, colors.palette))
    }

    private val ROTATIONS = listOf(
        doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0),
        // Y-up → Z-up (x, y, z) → (x, -z, y) dan sebaliknya.
        doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, -1.0, 0.0, 1.0, 0.0),
        doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0),
    )

    /** p_asli = R · p_edit + t. */
    private class Transform(val r: DoubleArray, val t: DoubleArray) {
        fun apply(x: Double, y: Double, z: Double, out: DoubleArray) {
            out[0] = r[0] * x + r[1] * y + r[2] * z + t[0]
            out[1] = r[3] * x + r[4] * y + r[5] * z + t[1]
            out[2] = r[6] * x + r[7] * y + r[8] * z + t[2]
        }

        fun rotate(x: Double, y: Double, z: Double, out: DoubleArray) {
            out[0] = r[0] * x + r[1] * y + r[2] * z
            out[1] = r[3] * x + r[4] * y + r[5] * z
            out[2] = r[6] * x + r[7] * y + r[8] * z
        }

        companion object {
            /** Kotak batas [min xyz, max xyz] titik [tris] setelah [tf] (null = apa adanya). */
            fun bounds(tris: FloatArray, tf: Transform?): DoubleArray {
                val b = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
                val p = DoubleArray(3)
                var k = 0
                while (k < tris.size) {
                    if (tf != null) tf.apply(tris[k].toDouble(), tris[k + 1].toDouble(), tris[k + 2].toDouble(), p)
                    else { p[0] = tris[k].toDouble(); p[1] = tris[k + 1].toDouble(); p[2] = tris[k + 2].toDouble() }
                    for (a in 0..2) { b[a] = min(b[a], p[a]); b[a + 3] = max(b[a + 3], p[a]) }
                    k += 3
                }
                return b
            }
        }
    }

    /** Titik tengah & normal satuan segitiga [i] setelah [tf]. */
    private fun centroidNormal(tris: FloatArray, i: Int, tf: Transform, p: DoubleArray, n: DoubleArray) {
        val o = i * 9
        val ax = tris[o].toDouble(); val ay = tris[o + 1].toDouble(); val az = tris[o + 2].toDouble()
        val bx = tris[o + 3].toDouble(); val by = tris[o + 4].toDouble(); val bz = tris[o + 5].toDouble()
        val cx = tris[o + 6].toDouble(); val cy = tris[o + 7].toDouble(); val cz = tris[o + 8].toDouble()
        tf.apply((ax + bx + cx) / 3, (ay + by + cy) / 3, (az + bz + cz) / 3, p)
        val ux = bx - ax; val uy = by - ay; val uz = bz - az
        val vx = cx - ax; val vy = cy - ay; val vz = cz - az
        tf.rotate(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx, n)
        val len = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
        if (len > 1e-12) { n[0] /= len; n[1] /= len; n[2] /= len }
    }

    /** Titik contoh permukaan asli (titik tengah + titik dalam segitiga besar) dalam kisi seragam. */
    private class SampleIndex(
        private val xyz: FloatArray,
        private val nrm: FloatArray,
        private val tri: IntArray,
        private val cell: Double,
        private val origin: DoubleArray,
        private val dims: IntArray,
        private val start: IntArray,
        private val order: IntArray,
        val diagonal: Double,
    ) {
        /** Median jarak titik tengah segitiga [target] (sebagian) ke permukaan asli setelah [tf]. */
        fun medianDistance(target: Mesh, tf: Transform): Double {
            val n = target.tris.size / 9
            val step = max(1, n / PROBES)
            val d = ArrayList<Double>()
            val p = DoubleArray(3); val nr = DoubleArray(3)
            var i = 0
            while (i < n) {
                centroidNormal(target.tris, i, tf, p, nr)
                d += distance(p, nr)
                i += step
            }
            d.sort()
            return d[d.size / 2]
        }

        fun nearest(p: DoubleArray, n: DoubleArray): Int = tri[search(p, n, Int.MAX_VALUE).coerceAtLeast(0)]

        /**
         * Geser [tf] beberapa kali sebesar rata-rata selisih ke titik contoh terdekat, memakai separuh titik uji
         * yang paling dekat (bentuk tambahan pengguna tidak ikut menarik).
         */
        fun refine(target: Mesh, tf: Transform): Transform {
            var cur = tf
            val n = target.tris.size / 9
            val step = max(1, n / PROBES)
            val p = DoubleArray(3); val nr = DoubleArray(3)
            repeat(REFINE_STEPS) {
                val res = ArrayList<DoubleArray>()
                var i = 0
                while (i < n) {
                    centroidNormal(target.tris, i, cur, p, nr)
                    val s = search(p, nr, REFINE_RINGS)
                    if (s >= 0) {
                        val d = doubleArrayOf(xyz[3 * s] - p[0], xyz[3 * s + 1] - p[1], xyz[3 * s + 2] - p[2])
                        res += doubleArrayOf(d[0], d[1], d[2], sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]))
                    }
                    i += step
                }
                if (res.size < 8) return cur
                res.sortBy { it[3] }
                val keep = res.subList(0, res.size / 2)
                val shift = DoubleArray(3) { a -> keep.sumOf { it[a] } / keep.size }
                if (shift[0] * shift[0] + shift[1] * shift[1] + shift[2] * shift[2] < 1e-6) return cur
                cur = Transform(cur.r, DoubleArray(3) { cur.t[it] + shift[it] })
            }
            return cur
        }

        /** Jarak ke titik contoh terdekat; posisi yang jauh dari permukaan asli cukup dinilai "jauh" (dibatasi). */
        private fun distance(p: DoubleArray, n: DoubleArray): Double {
            val s = search(p, n, PROBE_RINGS)
            if (s < 0) return PROBE_RINGS * cell
            val dx = xyz[3 * s] - p[0]; val dy = xyz[3 * s + 1] - p[1]; val dz = xyz[3 * s + 2] - p[2]
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        /**
         * Indeks titik contoh dengan jarak (+ hukuman arah berlawanan) terkecil, -1 bila tidak ada dalam [maxRing]
         * cincin sel. Pencarian melebar per kulit kubus sel di sekitar p.
         */
        private fun search(p: DoubleArray, n: DoubleArray, maxRing: Int): Int {
            val cx = cellOf(p[0], 0); val cy = cellOf(p[1], 1); val cz = cellOf(p[2], 2)
            var best = -1
            var bestD = Double.MAX_VALUE
            val limit = min(maxRing, max(dims[0], max(dims[1], dims[2])))
            fun visit(x: Int, y: Int, z: Int) {
                if (z < 0 || z >= dims[2]) return
                val c = (x * dims[1] + y) * dims[2] + z
                for (k in start[c] until start[c + 1]) {
                    val s = order[k]
                    val dx = xyz[3 * s] - p[0]; val dy = xyz[3 * s + 1] - p[1]; val dz = xyz[3 * s + 2] - p[2]
                    var d = sqrt(dx * dx + dy * dy + dz * dz)
                    if (nrm[3 * s] * n[0] + nrm[3 * s + 1] * n[1] + nrm[3 * s + 2] * n[2] < 0) d += FLIP_PENALTY
                    if (d < bestD) { bestD = d; best = s }
                }
            }
            var ring = 0
            while (ring <= limit) {
                // Titik di kulit ini paling dekat (ring - 1) sel dari p.
                if (best >= 0 && (ring - 1) * cell > bestD) break
                for (x in max(0, cx - ring)..min(dims[0] - 1, cx + ring)) {
                    val edgeX = x == cx - ring || x == cx + ring
                    for (y in max(0, cy - ring)..min(dims[1] - 1, cy + ring)) {
                        if (edgeX || y == cy - ring || y == cy + ring) {
                            for (z in cz - ring..cz + ring) visit(x, y, z)
                        } else {
                            visit(x, y, cz - ring)
                            if (ring > 0) visit(x, y, cz + ring)
                        }
                    }
                }
                ring++
            }
            return best
        }

        private fun cellOf(v: Double, axis: Int) = floor((v - origin[axis]) / cell).toInt().coerceIn(0, dims[axis] - 1)

        companion object {
            fun of(m: Mesh, colors: MeshColors): SampleIndex {
                val tris = m.tris
                val n = tris.size / 9
                var area = 0.0
                val lo = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE)
                val hi = doubleArrayOf(-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
                for (k in 0 until tris.size / 3) for (a in 0..2) {
                    val v = tris[3 * k + a].toDouble()
                    lo[a] = min(lo[a], v); hi[a] = max(hi[a], v)
                }
                for (i in 0 until n) area += triArea(tris, i)
                // Jarak antar titik contoh: cukup rapat untuk detail, tetapi jumlahnya dibatasi.
                val spacing = max(0.5, sqrt(area / MAX_SAMPLES) * 1.5)
                val xs = FloatList(); val ns = FloatList(); val ts = IntList()
                for (i in 0 until n) {
                    val o = i * 9
                    val ux = tris[o + 3] - tris[o]; val uy = tris[o + 4] - tris[o + 1]; val uz = tris[o + 5] - tris[o + 2]
                    val vx = tris[o + 6] - tris[o]; val vy = tris[o + 7] - tris[o + 1]; val vz = tris[o + 8] - tris[o + 2]
                    var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
                    val len = sqrt(nx * nx + ny * ny + nz * nz)
                    if (len > 1e-12f) { nx /= len; ny /= len; nz /= len }
                    val edge = sqrt(max(ux * ux + uy * uy + uz * uz, vx * vx + vy * vy + vz * vz).toDouble())
                    val k = if (ts.size >= MAX_SAMPLES) 1 else ceil(edge / spacing).toInt().coerceIn(1, 12)
                    // Titik barisentrik (a, b) di grid k: semua titik dalam segitiga, termasuk titik tengah bila k = 1.
                    for (a in 0 until k) for (b in 0 until k - a) {
                        val fa = (a + 1.0 / 3) / k; val fb = (b + 1.0 / 3) / k
                        xs.add((tris[o] + fa * ux + fb * vx).toFloat())
                        xs.add((tris[o + 1] + fa * uy + fb * vy).toFloat())
                        xs.add((tris[o + 2] + fa * uz + fb * vz).toFloat())
                        ns.add(nx); ns.add(ny); ns.add(nz)
                        ts.add(i)
                    }
                }
                val count = ts.size
                val ext = DoubleArray(3) { hi[it] - lo[it] }
                val diag = sqrt(ext[0] * ext[0] + ext[1] * ext[1] + ext[2] * ext[2])
                // Sekitar 4 titik per sel.
                val vol = max(1e-9, (ext[0] + spacing) * (ext[1] + spacing) * (ext[2] + spacing))
                val cell = max(spacing, Math.cbrt(vol * 4 / max(1, count)))
                val dims = IntArray(3) { max(1, ceil((ext[it] + 1e-6) / cell).toInt()).coerceAtMost(MAX_CELLS_PER_AXIS) }
                val cellSize = maxOf(cell, ext[0] / dims[0], maxOf(ext[1] / dims[1], ext[2] / dims[2]))
                val xyz = xs.toArray()
                val cellOfSample = IntArray(count)
                val counts = IntArray(dims[0] * dims[1] * dims[2] + 1)
                for (s in 0 until count) {
                    val x = floor((xyz[3 * s] - lo[0]) / cellSize).toInt().coerceIn(0, dims[0] - 1)
                    val y = floor((xyz[3 * s + 1] - lo[1]) / cellSize).toInt().coerceIn(0, dims[1] - 1)
                    val z = floor((xyz[3 * s + 2] - lo[2]) / cellSize).toInt().coerceIn(0, dims[2] - 1)
                    val c = (x * dims[1] + y) * dims[2] + z
                    cellOfSample[s] = c
                    counts[c + 1]++
                }
                for (c in 1 until counts.size) counts[c] += counts[c - 1]
                val fill = counts.copyOf()
                val order = IntArray(count)
                for (s in 0 until count) order[fill[cellOfSample[s]]++] = s
                return SampleIndex(xyz, ns.toArray(), ts.toArray(), cellSize, lo, dims, counts, order, diag)
            }

            private fun triArea(t: FloatArray, i: Int): Double {
                val o = i * 9
                val ux = (t[o + 3] - t[o]).toDouble(); val uy = (t[o + 4] - t[o + 1]).toDouble(); val uz = (t[o + 5] - t[o + 2]).toDouble()
                val vx = (t[o + 6] - t[o]).toDouble(); val vy = (t[o + 7] - t[o + 1]).toDouble(); val vz = (t[o + 8] - t[o + 2]).toDouble()
                val cx = uy * vz - uz * vy; val cy = uz * vx - ux * vz; val cz = ux * vy - uy * vx
                return sqrt(cx * cx + cy * cy + cz * cz) / 2
            }
        }
    }

    private class FloatList {
        private var data = FloatArray(1024)
        var size = 0; private set
        fun add(v: Float) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
        fun toArray(): FloatArray = data.copyOf(size)
    }

    private class IntList {
        private var data = IntArray(1024)
        var size = 0; private set
        fun add(v: Int) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = v }
        fun toArray(): IntArray = data.copyOf(size)
    }
}
