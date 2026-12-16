package com.filatune.k2.backend.slicer

import kotlin.math.abs
import kotlin.math.hypot
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.operation.overlayng.OverlayNG
import org.locationtech.jts.operation.overlayng.OverlayNGRobust

/** Satu kontur tertutup hasil potongan: titik xy berurutan (tanpa titik penutup ganda). */
internal class Ring(val xy: DoubleArray) {
    val size get() = xy.size / 2

    /** Luas bertanda (positif = berlawanan jarum jam = kulit luar). */
    val signedArea: Double by lazy {
        var a = 0.0
        val n = size
        for (i in 0 until n) {
            val j = (i + 1) % n
            a += xy[2 * i] * xy[2 * j + 1] - xy[2 * j] * xy[2 * i + 1]
        }
        a / 2
    }
}

/**
 * Memotong mesh menjadi kontur per ketinggian Z. Segitiga diurutkan menurut Z minimum lalu
 * disapu naik, sehingga setiap layer hanya memeriksa segitiga yang benar-benar melintasinya.
 */
internal class MeshSlicer(private val mesh: Mesh) {
    private val tris = mesh.tris
    private val count = mesh.triangleCount
    private val minZ = FloatArray(count)
    private val maxZ = FloatArray(count)
    private val order: IntArray

    init {
        for (t in 0 until count) {
            val b = t * 9
            minZ[t] = minOf(tris[b + 2], tris[b + 5], tris[b + 8])
            maxZ[t] = maxOf(tris[b + 2], tris[b + 5], tris[b + 8])
        }
        // Urut menurut minZ tanpa boxing: kunci = bit float yang bisa diurutkan (32 bit atas) + indeks (32 bit bawah).
        val keys = LongArray(count) { i ->
            val bits = java.lang.Float.floatToIntBits(minZ[i])
            val sortable = bits xor ((bits shr 31) and 0x7fffffff)
            (sortable.toLong() shl 32) or i.toLong()
        }
        keys.sort()
        order = IntArray(count) { keys[it].toInt() }
    }

    private var cursor = 0
    private val active = ArrayList<Int>()

    private fun advance(z: Double) {
        while (cursor < count && minZ[order[cursor]] <= z) active.add(order[cursor++])
        active.removeAll { maxZ[it] < z }
    }

    /** Panggil dengan [z] yang naik terus. */
    fun slice(z: Double): List<Ring> {
        advance(z)
        val segs = ArrayList<DoubleArray>()
        for (t in active) segment(t, z)?.let { segs.add(it) }
        return chain(segs)
    }

    /**
     * Seperti [slice], ditambah kontur per alat (filamen) dari segitiga milik alat itu saja:
     * kontur yang menutup sendiri = penampang bagian (part) berwarna itu, rantai terbuka = tepi area yang dilukis.
     * [toolOf] = alat untuk segitiga t. Panggil dengan [z] yang naik terus.
     */
    fun sliceTools(z: Double, toolOf: (Int) -> Int, toolCount: Int): ToolCut {
        advance(z)
        val segs = ArrayList<DoubleArray>()
        val tools = IntList()
        for (t in active) segment(t, z)?.let { segs.add(it); tools.add(toolOf(t)) }
        val all = chain(segs)
        var single = -1
        var mixed = false
        for (k in 0 until tools.size) {
            val t = tools[k]
            if (single < 0) single = t else if (t != single) { mixed = true; break }
        }
        if (!mixed) return ToolCut(all, single, null)
        val chains = arrayOfNulls<ToolChains>(toolCount)
        for (tool in 0 until toolCount) {
            val own = ArrayList<DoubleArray>()
            for (k in 0 until tools.size) if (tools[k] == tool) own.add(segs[k])
            if (own.isEmpty()) continue
            val (closed, open) = chainParts(own)
            var length = 0.0
            for (s in own) length += hypot(s[2] - s[0], s[3] - s[1])
            chains[tool] = ToolChains(closed, open, length)
        }
        return ToolCut(all, -1, chains)
    }

    /** Segmen potongan satu segitiga: (x1, y1, x2, y2) dengan arah sehingga isi model ada di kiri. */
    private fun segment(t: Int, z: Double): DoubleArray? {
        val b = t * 9
        var exit: DoubleArray? = null
        var entry: DoubleArray? = null
        for (e in 0..2) {
            val u = b + e * 3
            val v = b + ((e + 1) % 3) * 3
            val uz = tris[u + 2].toDouble()
            val vz = tris[v + 2].toDouble()
            val uAbove = uz > z
            val vAbove = vz > z
            if (uAbove == vAbove) continue
            val p = intersect(u, v, z)
            if (!uAbove && vAbove) entry = p else exit = p
        }
        val x = exit ?: return null
        val n = entry ?: return null
        if (x[0] == n[0] && x[1] == n[1]) return null
        return doubleArrayOf(x[0], x[1], n[0], n[1])
    }

    /** Titik potong sisi dengan bidang Z; dihitung dari titik yang diurutkan agar segitiga tetangga mendapat hasil identik. */
    private fun intersect(u0: Int, v0: Int, z: Double): DoubleArray {
        val swap = compare(u0, v0) > 0
        val u = if (swap) v0 else u0
        val v = if (swap) u0 else v0
        val uz = tris[u + 2].toDouble(); val vz = tris[v + 2].toDouble()
        val f = (z - uz) / (vz - uz)
        val x = tris[u] + (tris[v] - tris[u]) * f
        val y = tris[u + 1] + (tris[v + 1] - tris[u + 1]) * f
        return doubleArrayOf(x, y)
    }

    private fun compare(a: Int, b: Int): Int {
        for (k in 0..2) {
            val c = tris[a + k].compareTo(tris[b + k])
            if (c != 0) return c
        }
        return 0
    }

    private fun key(x: Double, y: Double): Long {
        val qx = Math.round(x * 1e4)
        val qy = Math.round(y * 1e4)
        return (qx shl 32) xor (qy and 0xFFFFFFFFL)
    }

    /** Merangkai segmen menjadi kontur tertutup; ujung terbuka disambung bila berdekatan. */
    private fun chain(segs: List<DoubleArray>): List<Ring> {
        val (rings, open) = chainParts(segs)
        if (open.isEmpty()) return rings
        return rings + joinOpen(open)
    }

    /** Kontur yang menutup sendiri + rantai terbuka (xy berurutan), tanpa menyambung rantai terbuka. */
    private fun chainParts(segs: List<DoubleArray>): Pair<List<Ring>, MutableList<DoubleArray>> {
        if (segs.isEmpty()) return emptyList<Ring>() to ArrayList()
        val byStart = HashMap<Long, MutableList<Int>>(segs.size * 2)
        segs.forEachIndexed { i, s -> byStart.getOrPut(key(s[0], s[1])) { ArrayList(1) }.add(i) }
        val used = BooleanArray(segs.size)
        val rings = ArrayList<Ring>()
        val open = ArrayList<DoubleArray>()
        for (start in segs.indices) {
            if (used[start]) continue
            used[start] = true
            val pts = DoubleList()
            val first = segs[start]
            pts.add(first[0]); pts.add(first[1])
            var cur = first
            val startKey = key(first[0], first[1])
            var closed = false
            while (true) {
                val endKey = key(cur[2], cur[3])
                if (endKey == startKey) { closed = true; break }
                pts.add(cur[2]); pts.add(cur[3])
                val next = byStart[endKey]?.firstOrNull { !used[it] } ?: break
                used[next] = true
                cur = segs[next]
            }
            if (closed) {
                if (pts.size >= 6) rings.add(Ring(pts.toArray()))
            } else {
                open.add(pts.toArray())
            }
        }
        return rings to open
    }

    /** Mesh yang tidak rapat menghasilkan rantai terbuka; sambung ujung-ujung yang berdekatan (≤ 1 mm). */
    private fun joinOpen(chains: MutableList<DoubleArray>): List<Ring> {
        val out = ArrayList<Ring>()
        val pool = chains.toMutableList()
        while (pool.isNotEmpty()) {
            var cur = pool.removeAt(0)
            while (true) {
                val ex = cur[cur.size - 2]; val ey = cur[cur.size - 1]
                if (hypot(ex - cur[0], ey - cur[1]) <= 1.0 && cur.size >= 6) { out.add(Ring(cur)); break }
                var best = -1
                var bestD = 1.0
                for (i in pool.indices) {
                    val c = pool[i]
                    val d = hypot(c[0] - ex, c[1] - ey)
                    if (d <= bestD) { bestD = d; best = i }
                }
                if (best < 0) break
                cur += pool.removeAt(best)
            }
        }
        return out
    }
}

/** Mengubah kontur menjadi poligon JTS dengan aturan winding (kulit +, lubang −). */
internal object PolygonBuilder {
    fun build(rings: List<Ring>, gf: GeometryFactory, simplifyTol: Double): Geometry {
        val cleaned = rings.mapNotNull { r ->
            val s = simplifyRing(r.xy, simplifyTol)
            if (s.size >= 6) Ring(s) else null
        }.filter { abs(it.signedArea) > 1e-4 }
        if (cleaned.isEmpty()) return gf.createPolygon()
        // Mesh dengan normal terbalik semua: kontur terbesar searah jarum jam → balik tanda.
        val largest = cleaned.maxBy { abs(it.signedArea) }
        val flip = largest.signedArea < 0
        var acc: Geometry = gf.createPolygon()
        for (r in cleaned.sortedByDescending { abs(it.signedArea) }) {
            val poly = toPolygon(r.xy, gf) ?: continue
            val positive = (r.signedArea > 0) != flip
            acc = if (acc.isEmpty) {
                if (positive) poly else acc
            } else {
                OverlayNGRobust.overlay(acc, poly, if (positive) OverlayNG.UNION else OverlayNG.DIFFERENCE)
            }
        }
        return acc
    }

    /** Poligon valid dari kontur; kontur yang memotong dirinya sendiri diperbaiki dengan buffer(0). */
    fun toPolygon(xy: DoubleArray, gf: GeometryFactory): Geometry? {
        val n = xy.size / 2
        if (n < 3) return null
        val cs = Array(n + 1) { i -> val k = i % n; Coordinate(xy[2 * k], xy[2 * k + 1]) }
        val poly: Polygon = gf.createPolygon(gf.createLinearRing(cs))
        if (poly.isValid) return poly
        val fixed = poly.buffer(0.0)
        return if (fixed.isEmpty) null else fixed
    }

    /** Ramer–Douglas–Peucker untuk kontur tertutup. */
    fun simplifyRing(xy: DoubleArray, tol: Double): DoubleArray {
        val n = xy.size / 2
        if (n <= 4 || tol <= 0) return xy
        // Mulai dari titik terjauh dari titik 0 agar ujung pemotongan stabil.
        var far = 0
        var farD = -1.0
        for (i in 1 until n) {
            val d = hypot(xy[2 * i] - xy[0], xy[2 * i + 1] - xy[1])
            if (d > farD) { farD = d; far = i }
        }
        val keep = BooleanArray(n)
        keep[0] = true; keep[far] = true
        rdp(xy, 0, far, tol, keep, n)
        rdp(xy, far, n, tol, keep, n)
        val out = DoubleList()
        for (i in 0 until n) if (keep[i]) { out.add(xy[2 * i]); out.add(xy[2 * i + 1]) }
        return out.toArray()
    }

    private fun rdp(xy: DoubleArray, a: Int, bRaw: Int, tol: Double, keep: BooleanArray, n: Int) {
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(a, bRaw))
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeLast()
            if (e - s < 2) continue
            val bi = e % n
            val ax = xy[2 * s]; val ay = xy[2 * s + 1]
            val bx = xy[2 * bi]; val by = xy[2 * bi + 1]
            val dx = bx - ax; val dy = by - ay
            val len = hypot(dx, dy)
            var maxD = -1.0
            var idx = -1
            for (i in s + 1 until e) {
                val px = xy[2 * i]; val py = xy[2 * i + 1]
                val d = if (len < 1e-12) hypot(px - ax, py - ay) else abs(dy * px - dx * py + bx * ay - by * ax) / len
                if (d > maxD) { maxD = d; idx = i }
            }
            if (maxD > tol) {
                keep[idx] = true
                stack.addLast(intArrayOf(s, idx))
                stack.addLast(intArrayOf(idx, e))
            }
        }
    }
}

internal class DoubleList(capacity: Int = 64) {
    private var data = DoubleArray(capacity)
    var size = 0
        private set

    fun add(v: Double) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int) = data[i]
    fun toArray(): DoubleArray = data.copyOf(size)
    fun clear() { size = 0 }
}
