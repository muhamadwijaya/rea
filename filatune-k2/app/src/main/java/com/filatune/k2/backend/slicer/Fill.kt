package com.filatune.k2.backend.slicer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.geom.Polygonal
import org.locationtech.jts.geom.prep.PreparedGeometryFactory
import org.locationtech.jts.operation.buffer.BufferOp
import org.locationtech.jts.operation.buffer.BufferParameters
import org.locationtech.jts.operation.overlayng.OverlayNG
import org.locationtech.jts.operation.overlayng.OverlayNGRobust
import org.locationtech.jts.geom.util.PolygonExtracter
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier

/**
 * Satu-satunya pintu overlay JTS di slicer. OverlayNG (mode non-strict) mengembalikan garis/titik
 * bila dua area hanya bersentuhan di tepi/sudut atau runtuh saat snapping, mis. irisan dua bagian
 * yang menempel = area + garis. Koleksi campuran itu ditolak overlay berikutnya ("Overlay input is
 * mixed-dimension"). Bila kedua masukan area, hasilnya juga area murni; memotong garis dengan area
 * tetap menghasilkan garis.
 */
internal fun overlay(a: Geometry, b: Geometry, op: Int): Geometry {
    val r = OverlayNGRobust.overlay(a, b, op)
    if (r is Polygonal || a !is Polygonal || b !is Polygonal) return r
    val polys = PolygonExtracter.getPolygons(r).filterIsInstance<Polygon>().filter { !it.isEmpty }
    return when (polys.size) {
        0 -> a.factory.createPolygon()
        1 -> polys[0]
        else -> a.factory.createMultiPolygon(polys.toTypedArray())
    }
}

/** Operasi geometri bidang (mm) di atas JTS. */
internal class Geo(val gf: GeometryFactory = GeometryFactory()) {
    private val mitre = BufferParameters().apply {
        joinStyle = BufferParameters.JOIN_MITRE
        mitreLimit = 3.0
        quadrantSegments = 4
    }
    private val round = BufferParameters().apply {
        joinStyle = BufferParameters.JOIN_ROUND
        quadrantSegments = 6
    }

    val empty: Geometry get() = gf.createPolygon()

    /** Offset dengan sudut tajam dipertahankan (dinding). Negatif = ke dalam. */
    fun offset(g: Geometry, d: Double): Geometry =
        if (g.isEmpty) g else clean(BufferOp.bufferOp(g, d, mitre))

    /** Offset dengan sudut membulat (brim, skirt, jarak support). */
    fun offsetRound(g: Geometry, d: Double): Geometry =
        if (g.isEmpty) g else clean(BufferOp.bufferOp(g, d, round))

    fun union(a: Geometry, b: Geometry): Geometry = when {
        a.isEmpty -> b
        b.isEmpty -> a
        else -> overlay(a, b, OverlayNG.UNION)
    }

    // Kotak pembatas yang tidak bersentuhan → hasil sudah pasti, overlay (mahal) dilewati.
    fun diff(a: Geometry, b: Geometry): Geometry = when {
        a.isEmpty || b.isEmpty -> a
        !a.envelopeInternal.intersects(b.envelopeInternal) -> a
        else -> overlay(a, b, OverlayNG.DIFFERENCE)
    }

    fun inter(a: Geometry, b: Geometry): Geometry = when {
        a.isEmpty || b.isEmpty -> empty
        !a.envelopeInternal.intersects(b.envelopeInternal) -> empty
        else -> overlay(a, b, OverlayNG.INTERSECTION)
    }

    /** Buang serpihan lebih kecil dari [minArea] mm² dan sederhanakan titik yang terlalu rapat. */
    fun clean(g: Geometry, minArea: Double = 0.01, tol: Double = 0.005): Geometry {
        if (g.isEmpty) return g
        val polys = polygons(g).filter { it.area >= minArea }
        if (polys.isEmpty()) return empty
        val merged: Geometry = if (polys.size == 1) polys[0] else gf.createMultiPolygon(polys.toTypedArray())
        return if (tol > 0) DouglasPeuckerSimplifier.simplify(merged, tol) else merged
    }

    fun polygons(g: Geometry): List<Polygon> {
        val out = ArrayList<Polygon>()
        fun walk(x: Geometry) {
            if (x is Polygon) {
                if (!x.isEmpty) out.add(x)
                return
            }
            for (i in 0 until x.numGeometries) {
                val part = x.getGeometryN(i)
                if (part !== x) walk(part)
            }
        }
        walk(g)
        return out
    }

    /** Semua kontur (kulit luar lalu lubang) sebagai xy tertutup tanpa titik penutup ganda. */
    fun rings(g: Geometry): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        for (p in polygons(g)) {
            out.add(coords(p.exteriorRing.coordinates))
            for (h in 0 until p.numInteriorRing) out.add(coords(p.getInteriorRingN(h).coordinates))
        }
        return out.filter { it.size >= 6 }
    }

    fun coords(cs: Array<Coordinate>, dropClosing: Boolean = true): DoubleArray {
        val n = if (dropClosing && cs.size > 1 && cs.first().equals2D(cs.last())) cs.size - 1 else cs.size
        val out = DoubleArray(n * 2)
        for (i in 0 until n) { out[2 * i] = cs[i].x; out[2 * i + 1] = cs[i].y }
        return out
    }

    fun line(xy: DoubleArray): LineString =
        gf.createLineString(Array(xy.size / 2) { Coordinate(xy[2 * it], xy[2 * it + 1]) })
}

/**
 * Pola isian. Semua fungsi mengembalikan polyline terbuka (xy berurutan) yang sudah diurutkan
 * agar perpindahan antar-garis pendek.
 */
internal object Fill {

    /** Garis sejajar bersudut [angleDeg] berjarak [spacing], dipotong ke [region] (scanline). */
    fun hatch(geo: Geo, region: Geometry, angleDeg: Double, spacing: Double, phase: Double = 0.0, monotonic: Boolean = false): List<DoubleArray> {
        if (region.isEmpty || spacing <= 0) return emptyList()
        val a = angleDeg * PI / 180
        val c = cos(a); val s = sin(a)
        // Putar kontur sebesar −a sehingga garis menjadi horizontal.
        val edges = DoubleList(256)
        var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        for (ring in geo.rings(region)) {
            val n = ring.size / 2
            for (i in 0 until n) {
                val j = (i + 1) % n
                val x1 = ring[2 * i] * c + ring[2 * i + 1] * s
                val y1 = -ring[2 * i] * s + ring[2 * i + 1] * c
                val x2 = ring[2 * j] * c + ring[2 * j + 1] * s
                val y2 = -ring[2 * j] * s + ring[2 * j + 1] * c
                edges.add(x1); edges.add(y1); edges.add(x2); edges.add(y2)
                minY = min(minY, min(y1, y2)); maxY = max(maxY, max(y1, y2))
            }
        }
        if (edges.size == 0) return emptyList()
        val e = edges.toArray()
        val ne = e.size / 4
        // Indeks tepi menurut Y agar setiap scanline hanya memeriksa tepi yang relevan.
        val order = (0 until ne).sortedBy { min(e[4 * it + 1], e[4 * it + 3]) }
        val rows = ArrayList<List<DoubleArray>>() // per scanline: segmen (x1, x2, y) dalam ruang putar
        val first = floor((minY - phase) / spacing) * spacing + phase
        var y = first
        if (y <= minY) y += spacing
        val active = ArrayList<Int>()
        var cursor = 0
        val xs = DoubleList(32)
        while (y < maxY) {
            val yy = y + 1e-7 // hindari scanline tepat di titik sudut
            while (cursor < ne && min(e[4 * order[cursor] + 1], e[4 * order[cursor] + 3]) <= yy) active.add(order[cursor++])
            active.removeAll { max(e[4 * it + 1], e[4 * it + 3]) < yy }
            xs.clear()
            for (k in active) {
                val y1 = e[4 * k + 1]; val y2 = e[4 * k + 3]
                if ((y1 <= yy && yy < y2) || (y2 <= yy && yy < y1)) {
                    val t = (yy - y1) / (y2 - y1)
                    xs.add(e[4 * k] + (e[4 * k + 2] - e[4 * k]) * t)
                }
            }
            val sorted = xs.toArray().sortedArray()
            val row = ArrayList<DoubleArray>()
            var k = 0
            while (k + 1 < sorted.size) {
                if (sorted[k + 1] - sorted[k] > spacing * 0.15 + 0.05) row.add(doubleArrayOf(sorted[k], sorted[k + 1], y))
                k += 2
            }
            rows.add(row)
            y += spacing
        }
        fun back(x: Double, yv: Double) = doubleArrayOf(x * c - yv * s, x * s + yv * c)
        fun toPath(seg: DoubleArray, reverse: Boolean): DoubleArray {
            val p1 = back(seg[0], seg[2]); val p2 = back(seg[1], seg[2])
            return if (reverse) doubleArrayOf(p2[0], p2[1], p1[0], p1[1]) else doubleArrayOf(p1[0], p1[1], p2[0], p2[1])
        }
        val out = ArrayList<DoubleArray>()
        if (monotonic) {
            for ((seg, reverse) in monotonicOrder(rows)) out.add(toPath(seg, reverse))
            return out
        }
        // Zigzag: ikuti segmen yang bertumpang-tindih di scanline berikutnya, lalu mulai rantai baru.
        val used = rows.map { BooleanArray(it.size) }
        for (r0 in rows.indices) {
            for (i0 in rows[r0].indices) {
                if (used[r0][i0]) continue
                var r = r0; var i = i0
                var flip = false
                while (true) {
                    used[r][i] = true
                    val seg = rows[r][i]
                    out.add(toPath(seg, flip))
                    flip = !flip
                    val nr = r + 1
                    if (nr >= rows.size) break
                    var best = -1
                    var bestOverlap = 0.0
                    for (j in rows[nr].indices) {
                        if (used[nr][j]) continue
                        val o = min(seg[1], rows[nr][j][1]) - max(seg[0], rows[nr][j][0])
                        if (o > bestOverlap) { bestOverlap = o; best = j }
                    }
                    if (best < 0) break
                    r = nr; i = best
                }
            }
        }
        return out
    }

    /**
     * Urutan monotonic per area untuk segmen scanline [rows] (x1, x2, y; x naik per baris).
     *
     * Baris yang tersambung satu-satu (tanpa cabang di sekitar lubang) membentuk satu area yang dikerjakan
     * bolak-balik sampai habis, jadi nozzle tidak menyeberangi lubang di setiap baris. Area di bawah cabang
     * baru dikerjakan setelah semua area di atasnya yang bersentuhan selesai (garis tetap searah, sifat
     * monotonic), dan di antara area yang sudah boleh dikerjakan dipilih yang ujungnya paling dekat.
     * Hasil: (segmen, dibalik?) berurutan.
     */
    private fun monotonicOrder(rows: List<List<DoubleArray>>): List<Pair<DoubleArray, Boolean>> {
        val nRows = rows.size
        val area = Array(nRows) { IntArray(rows[it].size) { -1 } }
        val downCount = Array(nRows) { IntArray(rows[it].size) }
        val downOnly = Array(nRows) { IntArray(rows[it].size) { -1 } }
        val upCount = Array(nRows) { IntArray(rows[it].size) }
        val links = ArrayList<IntArray>() // (baris r, segmen i, segmen j di baris r+1) yang bertumpang-tindih
        for (r in 0 until nRows - 1) {
            val a = rows[r]; val b = rows[r + 1]
            var i = 0; var j = 0
            while (i < a.size && j < b.size) {
                if (min(a[i][1], b[j][1]) - max(a[i][0], b[j][0]) > 0) {
                    links += intArrayOf(r, i, j)
                    downCount[r][i]++; downOnly[r][i] = j; upCount[r + 1][j]++
                }
                if (a[i][1] < b[j][1]) i++ else j++
            }
        }
        val chains = ArrayList<IntArray>() // per area: (baris, segmen) berurutan
        val cells = ArrayList<Int>()
        for (r in 0 until nRows) for (i in rows[r].indices) {
            if (area[r][i] >= 0) continue
            val id = chains.size
            cells.clear()
            var cr = r; var ci = i
            while (true) {
                area[cr][ci] = id; cells += cr; cells += ci
                if (cr + 1 >= nRows || downCount[cr][ci] != 1) break
                val nj = downOnly[cr][ci]
                if (upCount[cr + 1][nj] != 1) break
                cr++; ci = nj
            }
            chains += cells.toIntArray()
        }
        val waiting = IntArray(chains.size)
        val next = Array(chains.size) { ArrayList<Int>(2) }
        for (l in links) {
            val a = area[l[0]][l[1]]; val b = area[l[0] + 1][l[2]]
            if (a != b) { next[a] += b; waiting[b]++ }
        }
        val ready = ArrayList<Int>()
        for (k in chains.indices) if (waiting[k] == 0) ready += k
        val out = ArrayList<Pair<DoubleArray, Boolean>>()
        var px = Double.NaN; var py = 0.0
        while (ready.isNotEmpty()) {
            var best = 0; var bestRev = false
            if (!px.isNaN()) {
                var bestD = Double.MAX_VALUE
                for (k in ready.indices) {
                    val c = chains[ready[k]]
                    val s = rows[c[0]][c[1]]
                    val d1 = hypot(s[0] - px, s[2] - py); val d2 = hypot(s[1] - px, s[2] - py)
                    if (d1 < bestD) { bestD = d1; best = k; bestRev = false }
                    if (d2 < bestD) { bestD = d2; best = k; bestRev = true }
                }
            }
            val id = ready[best]
            ready[best] = ready[ready.size - 1]; ready.removeAt(ready.size - 1)
            val c = chains[id]
            var rev = bestRev
            for (m in 0 until c.size / 2) {
                val s = rows[c[2 * m]][c[2 * m + 1]]
                out += s to rev
                px = if (rev) s[0] else s[1]; py = s[2]
                rev = !rev
            }
            for (n in next[id]) if (--waiting[n] == 0) ready += n
        }
        return out
    }

    /** Medan permukaan minimal periodik (TPMS) yang kontur nolnya menjadi pola isian. */
    enum class Field { GYROID, TPMS_D, TPMS_FK }

    /** Gyroid: kontur nol dari sin x·cos y + sin y·cos z + sin z·cos x pada ketinggian [z]. */
    fun gyroid(geo: Geo, region: Geometry, z: Double, period: Double): List<DoubleArray> = implicit(geo, region, z, period, Field.GYROID)

    /**
     * Kontur nol medan [field] berperiode [period] pada ketinggian [z], diambil dengan marching squares
     * lalu dipotong ke [region]. Suku trigonometri dihitung per sumbu sekali (medan dapat dipisah).
     */
    fun implicit(geo: Geo, region: Geometry, z: Double, period: Double, field: Field): List<DoubleArray> {
        if (region.isEmpty) return emptyList()
        val env = region.envelopeInternal
        val cell = if (field == Field.TPMS_FK) min(period / 22.0, 0.45) else min(period / 14.0, 0.6)
        val x0 = env.minX - cell; val y0 = env.minY - cell
        val nx = max(1, ceil((env.width + 2 * cell) / cell).toInt())
        val ny = max(1, ceil((env.height + 2 * cell) / cell).toInt())
        if (nx.toLong() * ny > 4_000_000L) return hatch(geo, region, 45.0, period / 2.4)
        val k = 2 * PI / period
        val sx = DoubleArray(nx + 1) { sin(k * (x0 + it * cell)) }
        val cx = DoubleArray(nx + 1) { cos(k * (x0 + it * cell)) }
        val sy = DoubleArray(ny + 1) { sin(k * (y0 + it * cell)) }
        val cy = DoubleArray(ny + 1) { cos(k * (y0 + it * cell)) }
        val sz = sin(k * z); val cz = cos(k * z)
        val w = nx + 1
        val f = DoubleArray(w * (ny + 1))
        when (field) {
            Field.GYROID -> for (j in 0..ny) for (i in 0..nx) f[j * w + i] = sx[i] * cy[j] + sy[j] * cz + sz * cx[i]
            Field.TPMS_D -> for (j in 0..ny) for (i in 0..nx) {
                f[j * w + i] = sx[i] * sy[j] * sz + sx[i] * cy[j] * cz + cx[i] * sy[j] * cz + cx[i] * cy[j] * sz
            }
            Field.TPMS_FK -> {
                val c2x = DoubleArray(nx + 1) { cos(2 * k * (x0 + it * cell)) }
                val c2y = DoubleArray(ny + 1) { cos(2 * k * (y0 + it * cell)) }
                val c2z = cos(2 * k * z)
                for (j in 0..ny) for (i in 0..nx) f[j * w + i] = c2x[i] * sy[j] * cz + cx[i] * c2y[j] * sz + sx[i] * cy[j] * c2z
            }
        }
        for (q in f.indices) if (f[q] == 0.0) f[q] = 1e-12
        val hCount = nx * (ny + 1)
        fun hEdge(i: Int, j: Int) = j * nx + i
        fun vEdge(i: Int, j: Int) = hCount + j * w + i
        val edgeCount = hCount + w * ny
        val seg1 = IntArray(edgeCount) { -1 }
        val seg2 = IntArray(edgeCount) { -1 }
        val segA = IntList(4096); val segB = IntList(4096)
        fun addSeg(a: Int, b: Int) {
            val id = segA.size
            segA.add(a); segB.add(b)
            if (seg1[a] < 0) seg1[a] = id else seg2[a] = id
            if (seg1[b] < 0) seg1[b] = id else seg2[b] = id
        }
        for (j in 0 until ny) for (i in 0 until nx) {
            val f00 = f[j * w + i]; val f10 = f[j * w + i + 1]
            val f11 = f[(j + 1) * w + i + 1]; val f01 = f[(j + 1) * w + i]
            val idx = (if (f00 > 0) 1 else 0) or (if (f10 > 0) 2 else 0) or (if (f11 > 0) 4 else 0) or (if (f01 > 0) 8 else 0)
            if (idx == 0 || idx == 15) continue
            val b = hEdge(i, j); val t = hEdge(i, j + 1); val l = vEdge(i, j); val r = vEdge(i + 1, j)
            when (idx) {
                1, 14 -> addSeg(l, b)
                2, 13 -> addSeg(b, r)
                3, 12 -> addSeg(l, r)
                4, 11 -> addSeg(r, t)
                6, 9 -> addSeg(b, t)
                7, 8 -> addSeg(l, t)
                5, 10 -> {
                    val center = (f00 + f10 + f11 + f01) / 4
                    val joinLeftBottom = (center > 0) == (idx == 10)
                    if (joinLeftBottom) { addSeg(l, b); addSeg(r, t) } else { addSeg(l, t); addSeg(b, r) }
                }
            }
        }
        fun point(edge: Int, out: DoubleList) {
            if (edge < hCount) {
                val j = edge / nx; val i = edge % nx
                val fa = f[j * w + i]; val fb = f[j * w + i + 1]
                val t = fa / (fa - fb)
                out.add(x0 + (i + t) * cell); out.add(y0 + j * cell)
            } else {
                val e = edge - hCount
                val j = e / w; val i = e % w
                val fa = f[j * w + i]; val fb = f[(j + 1) * w + i]
                val t = fa / (fa - fb)
                out.add(x0 + i * cell); out.add(y0 + (j + t) * cell)
            }
        }
        val usedSeg = BooleanArray(segA.size)
        val lines = ArrayList<LineString>()
        for (s0 in 0 until segA.size) {
            if (usedSeg[s0]) continue
            usedSeg[s0] = true
            // Telusuri ke dua arah dari segmen awal.
            val forward = ArrayList<Int>(); val backward = ArrayList<Int>()
            fun walk(startEdge: Int, list: ArrayList<Int>) {
                var edge = startEdge
                while (true) {
                    list.add(edge)
                    val next = if (seg1[edge] >= 0 && !usedSeg[seg1[edge]]) seg1[edge] else if (seg2[edge] >= 0 && !usedSeg[seg2[edge]]) seg2[edge] else -1
                    if (next < 0) break
                    usedSeg[next] = true
                    edge = if (segA[next] == edge) segB[next] else segA[next]
                }
            }
            walk(segB[s0], forward)
            walk(segA[s0], backward)
            val pts = DoubleList(64)
            for (idx in backward.indices.reversed()) point(backward[idx], pts)
            for (e in forward) point(e, pts)
            if (pts.size >= 4) {
                val simplified = simplifyOpen(pts.toArray(), 0.02)
                lines.add(geo.line(simplified))
            }
        }
        if (lines.isEmpty()) return emptyList()
        val clipped = geo.inter(geo.gf.createMultiLineString(lines.toTypedArray()), region)
        return orderPolylines(linesOf(geo, clipped), null)
    }

    /** Lingkaran konsentris ke dalam dengan jarak [spacing]. */
    fun concentric(geo: Geo, region: Geometry, spacing: Double): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        var g = geo.offset(region, -spacing / 2)
        var guard = 0
        while (!g.isEmpty && guard++ < 2000) {
            for (r in geo.rings(g)) out.add(r + doubleArrayOf(r[0], r[1]))
            g = geo.offset(g, -spacing)
        }
        return out
    }

    /**
     * Zig-zag: sambungkan garis berurutan bila ujung satu dan awal berikutnya berjarak ≤ [maxGap]
     * dan sambungannya tetap di dalam [region] (jalur jadi menerus, retraksi berkurang).
     */
    fun connect(geo: Geo, region: Geometry, lines: List<DoubleArray>, maxGap: Double): List<DoubleArray> {
        if (lines.size < 2) return lines
        val inside = PreparedGeometryFactory.prepare(geo.offset(region, 0.05))
        val out = ArrayList<DoubleArray>()
        var cur = DoubleList(lines[0].size * 4)
        lines[0].forEach { cur.add(it) }
        for (k in 1 until lines.size) {
            val l = lines[k]
            val ex = cur[cur.size - 2]; val ey = cur[cur.size - 1]
            val bridge = geo.gf.createLineString(arrayOf(Coordinate(ex, ey), Coordinate(l[0], l[1])))
            if (hypot(l[0] - ex, l[1] - ey) <= maxGap && inside.covers(bridge)) {
                l.forEach { cur.add(it) }
            } else {
                out += cur.toArray()
                cur = DoubleList(l.size * 4)
                l.forEach { cur.add(it) }
            }
        }
        out += cur.toArray()
        return out
    }

    fun linesOf(geo: Geo, g: Geometry): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        for (i in 0 until g.numGeometries) {
            val part = g.getGeometryN(i)
            if (part is LineString && part.numPoints >= 2 && part.length > 0.2) out.add(geo.coords(part.coordinates, dropClosing = false))
        }
        return out
    }

    /** Urutan tetangga terdekat untuk polyline; boleh dibalik. */
    fun orderPolylines(lines: List<DoubleArray>, start: DoubleArray?): List<DoubleArray> {
        if (lines.size <= 1) return lines
        val remaining = lines.toMutableList()
        val out = ArrayList<DoubleArray>(lines.size)
        var px = start?.get(0) ?: remaining[0][0]
        var py = start?.get(1) ?: remaining[0][1]
        while (remaining.isNotEmpty()) {
            var best = 0; var bestD = Double.MAX_VALUE; var rev = false
            for (i in remaining.indices) {
                val l = remaining[i]
                val d1 = hypot(l[0] - px, l[1] - py)
                val d2 = hypot(l[l.size - 2] - px, l[l.size - 1] - py)
                if (d1 < bestD) { bestD = d1; best = i; rev = false }
                if (d2 < bestD) { bestD = d2; best = i; rev = true }
            }
            val l = remaining.removeAt(best)
            val chosen = if (rev) reversePath(l) else l
            out.add(chosen)
            px = chosen[chosen.size - 2]; py = chosen[chosen.size - 1]
        }
        return out
    }

    fun reversePath(xy: DoubleArray): DoubleArray {
        val n = xy.size / 2
        return DoubleArray(xy.size) { i -> val k = n - 1 - i / 2; xy[2 * k + i % 2] }
    }

    fun simplifyOpen(xy: DoubleArray, tol: Double): DoubleArray {
        val n = xy.size / 2
        if (n <= 2) return xy
        val keep = BooleanArray(n)
        keep[0] = true; keep[n - 1] = true
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, n - 1))
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeLast()
            if (e - s < 2) continue
            val ax = xy[2 * s]; val ay = xy[2 * s + 1]; val bx = xy[2 * e]; val by = xy[2 * e + 1]
            val dx = bx - ax; val dy = by - ay
            val len = hypot(dx, dy)
            var maxD = -1.0; var idx = -1
            for (i in s + 1 until e) {
                val px = xy[2 * i]; val py = xy[2 * i + 1]
                val d = if (len < 1e-12) hypot(px - ax, py - ay) else abs(dy * px - dx * py + bx * ay - by * ax) / len
                if (d > maxD) { maxD = d; idx = i }
            }
            if (maxD > tol) { keep[idx] = true; stack.addLast(intArrayOf(s, idx)); stack.addLast(intArrayOf(idx, e)) }
        }
        val out = DoubleList(n * 2)
        for (i in 0 until n) if (keep[i]) { out.add(xy[2 * i]); out.add(xy[2 * i + 1]) }
        return out.toArray()
    }
}
