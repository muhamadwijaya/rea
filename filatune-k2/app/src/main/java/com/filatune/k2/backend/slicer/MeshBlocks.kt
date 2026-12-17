package com.filatune.k2.backend.slicer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pembagian segitiga mesh menjadi blok: [label]`[t]` = nomor blok segitiga t (0 until [count]).
 * - [parts]: bagian terpisah (segitiga yang berbagi titik), mis. badan, mata, gantungan.
 * - [surfaces]: area permukaan yang dibatasi tepi tajam (sudut antar segitiga > batas), mis. sisi kotak, atap,
 *   pelat nama; untuk mewarnai sebagian dari satu bagian.
 */
class MeshBlocks private constructor(val label: IntArray, val count: Int) {
    /** Jumlah segitiga per blok. */
    fun sizes(): IntArray = IntArray(count).also { s -> label.forEach { s[it]++ } }

    companion object {
        /** Bagian terpisah: segitiga yang berbagi titik (setelah titik kembar disatukan) masuk blok yang sama. */
        fun parts(mesh: Mesh): MeshBlocks {
            val t = mesh.triangleCount
            val vid = weld(mesh)
            val uf = UnionFind(vid.max + 1)
            for (k in 0 until t) {
                uf.union(vid.ids[3 * k], vid.ids[3 * k + 1])
                uf.union(vid.ids[3 * k], vid.ids[3 * k + 2])
            }
            return compact(IntArray(t) { uf.find(vid.ids[3 * it]) })
        }

        /**
         * Area permukaan: dua segitiga yang berbagi tepi masuk area yang sama bila sudut normalnya ≤ [maxAngleDeg].
         * Segitiga hampir tanpa luas ikut tetangganya.
         */
        fun surfaces(mesh: Mesh, maxAngleDeg: Double = 30.0): MeshBlocks {
            val t = mesh.triangleCount
            val vid = weld(mesh)
            val n = normals(mesh.tris)
            val minDot = cos(Math.toRadians(maxAngleDeg))
            val uf = UnionFind(t)
            val edges = LongIntMap(3 * t)
            for (k in 0 until t) {
                for (e in 0..2) {
                    val a = vid.ids[3 * k + e]; val b = vid.ids[3 * k + (e + 1) % 3]
                    if (a == b) continue
                    val key = (min(a, b).toLong() shl 32) or max(a, b).toLong()
                    val other = edges.putIfAbsent(key, k)
                    if (other == k) continue
                    val degenerate = n[3 * k] == 0f && n[3 * k + 1] == 0f && n[3 * k + 2] == 0f ||
                        n[3 * other] == 0f && n[3 * other + 1] == 0f && n[3 * other + 2] == 0f
                    val dot = n[3 * k] * n[3 * other] + n[3 * k + 1] * n[3 * other + 1] + n[3 * k + 2] * n[3 * other + 2]
                    if (degenerate || dot >= minDot) uf.union(k, other)
                }
            }
            return compact(IntArray(t) { uf.find(it) })
        }

        private fun compact(root: IntArray): MeshBlocks {
            val map = HashMap<Int, Int>()
            val label = IntArray(root.size) { map.getOrPut(root[it]) { map.size } }
            return MeshBlocks(label, map.size)
        }

        private fun normals(tris: FloatArray): FloatArray {
            val out = FloatArray(tris.size / 3)
            var o = 0
            while (o < tris.size) {
                val ux = tris[o + 3] - tris[o]; val uy = tris[o + 4] - tris[o + 1]; val uz = tris[o + 5] - tris[o + 2]
                val vx = tris[o + 6] - tris[o]; val vy = tris[o + 7] - tris[o + 1]; val vz = tris[o + 8] - tris[o + 2]
                val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
                val l = sqrt(nx * nx + ny * ny + nz * nz)
                val k = o / 3
                if (l > 1e-12f) { out[k] = nx / l; out[k + 1] = ny / l; out[k + 2] = nz / l }
                o += 9
            }
            return out
        }

        private class Welded(val ids: IntArray, val max: Int)

        /** Nomor titik unik per sudut segitiga; titik berjarak < ±0,001 mm dianggap sama. */
        private fun weld(mesh: Mesh): Welded {
            val b = mesh.bounds
            val size = max(b.sizeX, max(b.sizeY, b.sizeZ))
            val step = max(0.001, size / ((1 shl 21) - 2))
            val tris = mesh.tris
            val map = LongIntMap(tris.size / 3)
            var next = 0
            val ids = IntArray(tris.size / 3)
            for (c in ids.indices) {
                val qx = ((tris[3 * c] - b.minX) / step + 0.5).toLong()
                val qy = ((tris[3 * c + 1] - b.minY) / step + 0.5).toLong()
                val qz = ((tris[3 * c + 2] - b.minZ) / step + 0.5).toLong()
                val key = (qx shl 42) or (qy shl 21) or qz
                val id = map.putIfAbsent(key, next)
                if (id == next) next++
                ids[c] = id
            }
            return Welded(ids, next - 1)
        }
    }
}

internal class UnionFind(n: Int) {
    private val parent = IntArray(n) { it }

    fun find(x: Int): Int {
        var a = x
        while (parent[a] != a) {
            parent[a] = parent[parent[a]]
            a = parent[a]
        }
        return a
    }

    fun union(a: Int, b: Int) {
        val ra = find(a); val rb = find(b)
        if (ra != rb) parent[max(ra, rb)] = min(ra, rb)
    }
}

/**
 * Auto Z0: bagian (blok) model yang melayang lebih dari [minGap] mm di atas plat atau di atas bagian lain
 * diturunkan sampai menempel. Bagian yang berada di dalam/menembus bagian lain, atau jaraknya kecil (celah
 * print-in-place), dibiarkan.
 */
object PlateDrop {
    /** Blok [block] diturunkan sejauh [dz] mm (koordinat mesh yang diberikan). */
    data class Drop(val block: Int, val dz: Double)

    fun find(mesh: Mesh, blocks: MeshBlocks, minGap: Double = 1.0): List<Drop> {
        if (blocks.count < 1 || mesh.triangleCount == 0) return emptyList()
        val tris = mesh.tris.copyOf()
        val boxes = Array(blocks.count) { doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE) }
        val members = Array(blocks.count) { IntList(8) }
        for (t in 0 until mesh.triangleCount) {
            val bx = boxes[blocks.label[t]]
            members[blocks.label[t]].add(t)
            for (j in 0..2) {
                val o = 9 * t + 3 * j
                for (a in 0..2) {
                    bx[a] = min(bx[a], tris[o + a].toDouble())
                    bx[a + 3] = max(bx[a + 3], tris[o + a].toDouble())
                }
            }
        }
        val floor = mesh.bounds.minZ
        val b = mesh.bounds
        val cell = max(0.5, max(b.sizeX, b.sizeY) / 400)
        val out = ArrayList<Drop>()
        // Dari bawah ke atas: bagian yang sudah turun menjadi alas bagian di atasnya.
        for (k in (0 until blocks.count).sortedBy { boxes[it][2] }) {
            val box = boxes[k]
            val plateGap = box[2] - floor
            if (plateGap <= minGap) continue
            val g = Grid(box[0], box[1], box[3], box[4], cell)
            val bottom = DoubleArray(g.size) { Double.NaN }
            members[k].each { t -> g.rasterize(tris, t) { c, z -> if (bottom[c].isNaN() || z < bottom[c]) bottom[c] = z } }
            val below = DoubleArray(g.size) { Double.NaN }
            val crossings = IntArray(g.size)
            for (o in 0 until blocks.count) {
                if (o == k) continue
                val ob = boxes[o]
                if (ob[3] < box[0] || ob[0] > box[3] || ob[4] < box[1] || ob[1] > box[4] || ob[2] > box[5]) continue
                members[o].each { t ->
                    g.rasterize(tris, t) { c, z ->
                        val zb = bottom[c]
                        if (!zb.isNaN() && z <= zb + 1e-6) {
                            crossings[c]++
                            if (below[c].isNaN() || z > below[c]) below[c] = z
                        }
                    }
                }
            }
            var cells = 0; var inside = 0
            var gap = plateGap
            for (c in 0 until g.size) {
                if (bottom[c].isNaN()) continue
                cells++
                if (crossings[c] % 2 == 1) inside++
                if (!below[c].isNaN()) gap = min(gap, bottom[c] - below[c])
            }
            // Titik bawah berada di dalam bagian lain (mata di kepala, bagian tumpang tindih): bukan melayang.
            if (cells == 0 || inside > cells * 0.3) continue
            if (gap <= minGap) continue
            out += Drop(k, gap)
            members[k].each { t -> for (j in 0..2) tris[9 * t + 3 * j + 2] = (tris[9 * t + 3 * j + 2] - gap).toFloat() }
            box[2] -= gap; box[5] -= gap
        }
        return out
    }

    /** Mesh dengan setiap blok pada [drops] diturunkan; warna per segitiga tetap. */
    fun apply(mesh: Mesh, blocks: MeshBlocks, drops: List<Drop>): Mesh {
        if (drops.isEmpty()) return mesh
        val dz = DoubleArray(blocks.count).also { a -> drops.forEach { a[it.block] += it.dz } }
        val out = mesh.tris.copyOf()
        for (t in 0 until mesh.triangleCount) {
            val d = dz[blocks.label[t]]
            if (d != 0.0) for (j in 0..2) out[9 * t + 3 * j + 2] = (out[9 * t + 3 * j + 2] - d).toFloat()
        }
        return Mesh(mesh.name, out, mesh.colors)
    }

    private inline fun IntList.each(f: (Int) -> Unit) { for (i in 0 until size) f(this[i]) }

    /** Kisi XY; setiap segitiga disampel di titik tengah sel yang tertutup proyeksinya (sinar vertikal). */
    private class Grid(val x0: Double, val y0: Double, x1: Double, y1: Double, val cell: Double) {
        val nx = max(1, ((x1 - x0) / cell).toInt() + 1)
        val ny = max(1, ((y1 - y0) / cell).toInt() + 1)
        val size = nx * ny

        inline fun rasterize(tris: FloatArray, t: Int, hit: (Int, Double) -> Unit) {
            val o = 9 * t
            val ax = tris[o].toDouble(); val ay = tris[o + 1].toDouble(); val az = tris[o + 2].toDouble()
            val bx = tris[o + 3].toDouble(); val by = tris[o + 4].toDouble(); val bz = tris[o + 5].toDouble()
            val cx = tris[o + 6].toDouble(); val cy = tris[o + 7].toDouble(); val cz = tris[o + 8].toDouble()
            val det = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
            if (abs(det) < 1e-12) return
            val i0 = max(0, ((min(ax, min(bx, cx)) - x0) / cell).toInt())
            val i1 = minOf(nx - 1, ((max(ax, max(bx, cx)) - x0) / cell).toInt())
            val j0 = max(0, ((min(ay, min(by, cy)) - y0) / cell).toInt())
            val j1 = minOf(ny - 1, ((max(ay, max(by, cy)) - y0) / cell).toInt())
            for (j in j0..j1) {
                val py = y0 + (j + 0.5) * cell
                for (i in i0..i1) {
                    val px = x0 + (i + 0.5) * cell
                    val l1 = ((by - cy) * (px - cx) + (cx - bx) * (py - cy)) / det
                    val l2 = ((cy - ay) * (px - cx) + (ax - cx) * (py - cy)) / det
                    val l3 = 1 - l1 - l2
                    if (l1 < 0 || l2 < 0 || l3 < 0) continue
                    hit(j * nx + i, l1 * az + l2 * bz + l3 * cz)
                }
            }
        }
    }
}

/** Sinar ke mesh (ketuk untuk memilih bagian). */
object MeshRay {
    /** Segitiga pertama yang dikenai sinar [o] + t·[d] (t > 0): (indeks, t), atau null. Sisi depan & belakang. */
    fun first(tris: FloatArray, o: DoubleArray, d: DoubleArray): Pair<Int, Double>? {
        var best = -1
        var bestT = Double.MAX_VALUE
        var k = 0
        val n = tris.size / 9
        while (k < n) {
            val b = 9 * k
            val ax = tris[b].toDouble(); val ay = tris[b + 1].toDouble(); val az = tris[b + 2].toDouble()
            val e1x = tris[b + 3] - ax; val e1y = tris[b + 4] - ay; val e1z = tris[b + 5] - az
            val e2x = tris[b + 6] - ax; val e2y = tris[b + 7] - ay; val e2z = tris[b + 8] - az
            val px = d[1] * e2z - d[2] * e2y; val py = d[2] * e2x - d[0] * e2z; val pz = d[0] * e2y - d[1] * e2x
            val det = e1x * px + e1y * py + e1z * pz
            if (abs(det) > 1e-12) {
                val inv = 1 / det
                val tx = o[0] - ax; val ty = o[1] - ay; val tz = o[2] - az
                val u = (tx * px + ty * py + tz * pz) * inv
                if (u >= 0 && u <= 1) {
                    val qx = ty * e1z - tz * e1y; val qy = tz * e1x - tx * e1z; val qz = tx * e1y - ty * e1x
                    val v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv
                    if (v >= 0 && u + v <= 1) {
                        val t = (e2x * qx + e2y * qy + e2z * qz) * inv
                        if (t > 1e-9 && t < bestT) { bestT = t; best = k }
                    }
                }
            }
            k++
        }
        return if (best < 0) null else best to bestT
    }
}
