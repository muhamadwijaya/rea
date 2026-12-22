package com.filatune.k2.backend.slicer

import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.locationtech.jts.algorithm.Orientation
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.Location
import org.locationtech.jts.geom.PrecisionModel
import org.locationtech.jts.geom.util.AffineTransformation
import org.locationtech.jts.noding.NodedSegmentString
import org.locationtech.jts.noding.SegmentString
import org.locationtech.jts.noding.snapround.SnapRoundingNoder
import org.locationtech.jts.operation.buffer.BufferOp
import org.locationtech.jts.operation.buffer.BufferParameters
import org.locationtech.jts.operation.polygonize.Polygonizer
import org.locationtech.jts.precision.GeometryPrecisionReducer
import org.locationtech.jts.triangulate.polygon.PolygonTriangulator

/** Satu bagian di layer pratinjau (koordinat plat, mm). */
data class FlexiPart(val rings: List<FloatArray>, val cx: Float, val cy: Float, val area: Float, val index: Int)

/** Penampang tegak satu layer: batang t0..t1 sepanjang garis potong, milik bagian [part]. */
data class FlexiBar(val z: Float, val h: Float, val t0: Float, val t1: Float, val part: Int)

data class FlexiLayerView(val z: Float, val rings: List<FloatArray>)

/** Pratinjau hasil generator pada model pengguna (dibuat dengan mesin yang sama dengan slicer). */
data class FlexiPreview(
    val options: FlexiOptions,
    val ok: Boolean,
    val info: FlexiPlanInfo,
    val joints: List<FlexiJointInfo>,
    val outline: List<FloatArray>,
    val parts: List<FlexiPart>,
    val printLayout: List<FloatArray>,
    val section: List<FlexiBar>,
    /** cx, cy, ax, ay, setengah panjang garis penampang. */
    val sectionLine: FloatArray,
    val layers: List<FlexiLayerView>,
    val repIndex: Int,
    val checks: List<FlexiCheck>,
    val note: String,
    val bounds: FloatArray,
    val zMin: Float,
    val zMax: Float,
)

object FlexiPreviewer {
    /** [mesh] = satu model yang sudah diletakkan di plat. Null bila model terlalu tipis untuk diiris. */
    fun compute(mesh: Mesh, options: FlexiOptions, ctx: FlexiContext, maxLayers: Int = 60, cancelled: () -> Boolean = { false }): FlexiPreview? {
        val o = options.normalized()
        val b = mesh.bounds
        if (b.sizeZ < 0.3 || mesh.triangleCount == 0) return null
        val step = max(ctx.layerHeight, b.sizeZ / maxLayers)
        val count = max(2, floor(b.sizeZ / step).toInt())
        val h = b.sizeZ / count
        val zs = DoubleArray(count) { b.minZ + h * (it + 0.5) }
        val geo = Geo()
        val ms = MeshSlicer(mesh)
        val layers = zs.map { z -> geo.clean(PolygonBuilder.build(ms.slice(z), geo.gf, 0.01), minArea = 0.05) }
        if (cancelled()) return null
        val mid = count / 2
        val maxArea = layers.maxOf { it.area }
        val rep = layers.indices.filter { layers[it].area >= maxArea * 0.98 }.minBy { abs(it - mid) }
        val meshCheck = meshCheck(mesh)
        val cut = FlexiCut.plan(geo, layers, zs, o, ctx)
        val env = org.locationtech.jts.geom.Envelope()
        layers.forEach { l -> if (!l.isEmpty) env.expandToInclude(l.envelopeInternal) }
        val bounds = floatArrayOf(env.minX.toFloat(), env.minY.toFloat(), env.maxX.toFloat(), env.maxY.toFloat())
        if (cut == null) {
            val c = layers[rep].centroid.coordinate
            val fail = FlexiCheck(FlexiCheck.Level.FAIL, "Sendi", "Model terlalu sempit/tipis untuk ${o.layout.label.lowercase()} dengan sendi ${o.joint.label}. Coba preset lain, kurangi jumlah, atau perbesar skala.")
            return FlexiPreview(
                o, false, FlexiPlanInfo(o.layout, c.x, c.y, 1.0, 0.0), emptyList(), rings(geo, layers[rep]),
                parts(geo, layers[rep], 1.0, 0.0), rings(geo, layers[rep]), emptyList(), floatArrayOf(c.x.toFloat(), c.y.toFloat(), 1f, 0f, 1f),
                emptyList(), rep, listOf(meshCheck, fail), fail.detail, bounds, b.minZ.toFloat(), b.maxZ.toFloat(),
            )
        }
        val info = cut.info
        val out = ArrayList<Geometry>(count)
        for (i in 0 until count) {
            if (cancelled()) return null
            out += cut.apply(i, separate = false)
        }
        val printRep = if (o.printMode == FlexiPrintMode.MULTI_PART) cut.apply(rep) else out[rep]
        val partList = parts(geo, out[rep], info.axisX, info.axisY)
        val polys = geo.polygons(out[rep]).sortedBy { (it.centroid.x * info.axisX + it.centroid.y * info.axisY) }

        // Penampang tegak melalui pusat, sepanjang sumbu (rantai/kisi) atau sumbu X (bola, cincin, spiral, kelopak).
        val chainLike = o.layout == FlexiLayout.CHAIN || o.layout == FlexiLayout.GRID
        val ax = if (chainLike) info.axisX else 1.0
        val ay = if (chainLike) info.axisY else 0.0
        val cx = info.centerX
        val cy = info.centerY
        var halfLen = 5.0
        for (l in layers) for (p in l.coordinates) halfLen = max(halfLen, abs((p.x - cx) * ax + (p.y - cy) * ay) + 3)
        val line = geo.gf.createLineString(arrayOf(Coordinate(cx - halfLen * ax, cy - halfLen * ay), Coordinate(cx + halfLen * ax, cy + halfLen * ay)))
        val bars = ArrayList<FlexiBar>()
        for (i in 0 until count) {
            val g = out[i]
            if (g.isEmpty) continue
            val pieces = geo.inter(line, g)
            for (k in 0 until pieces.numGeometries) {
                val ls = pieces.getGeometryN(k) as? LineString ?: continue
                if (ls.length < 0.05) continue
                val a = ls.startPoint.coordinate
                val e = ls.endPoint.coordinate
                var t0 = (a.x - cx) * ax + (a.y - cy) * ay
                var t1 = (e.x - cx) * ax + (e.y - cy) * ay
                if (t0 > t1) { val t = t0; t0 = t1; t1 = t }
                val tm = (t0 + t1) / 2
                val part = if (o.layout == FlexiLayout.BANDS) band(info, abs(tm), zs[i]) else {
                    val pt = geo.gf.createPoint(Coordinate(cx + tm * ax, cy + tm * ay))
                    polys.indexOfFirst { it.contains(pt) }.takeIf { it >= 0 } ?: polys.indices.minByOrNull { polys[it].distance(pt) } ?: 0
                }
                bars += FlexiBar(zs[i].toFloat(), h.toFloat(), t0.toFloat(), t1.toFloat(), part)
            }
        }

        val checks = ArrayList<FlexiCheck>()
        checks += meshCheck
        checks += cut.checks
        val ratio = if (layers[rep].area > 0) out[rep].area / layers[rep].area else 1.0
        checks += if (ratio >= 0.9) FlexiCheck(FlexiCheck.Level.OK, "Bentuk asli", "Siluet terjaga ${pct(ratio)} (luas setelah dipotong dibanding model asli).")
        else FlexiCheck(FlexiCheck.Level.WARN, "Bentuk asli", "Siluet tinggal ${pct(ratio)}: celah terlalu lebar untuk model ini.")
        checks += collision(geo, o, cut.joints, polys)
        val tiny = polys.count { it.area < 4.0 }
        if (tiny > 0) checks += FlexiCheck(FlexiCheck.Level.WARN, "Fitur kecil", "$tiny potongan < 4 mm² (terlalu kecil untuk dicetak rapi).")
        else checks += FlexiCheck(FlexiCheck.Level.OK, "Fitur kecil", "Tidak ada potongan yang terlalu kecil.")

        return FlexiPreview(
            o, true, info, cut.joints, rings(geo, layers[rep]), partList, rings(geo, printRep), bars,
            floatArrayOf(cx.toFloat(), cy.toFloat(), ax.toFloat(), ay.toFloat(), halfLen.toFloat()),
            out.mapIndexed { i, g -> FlexiLayerView(zs[i].toFloat(), rings(geo, g)) }, rep, checks, cut.note, bounds, b.minZ.toFloat(), b.maxZ.toFloat(),
        )
    }

    /** Nomor pita untuk titik di jari-jari [rho] & tinggi [z] (aturan yang sama dengan generator). */
    fun band(info: FlexiPlanInfo, rho: Double, z: Double): Int {
        val l = info.cones.size
        val i = info.cones.count { z > it - rho }
        return if (i < l) i else l + info.bowls.count { z > it + rho }
    }

    private fun pct(r: Double) = String.format(Locale.US, "%.1f%%", r * 100).replace('.', ',')

    private fun rings(geo: Geo, g: Geometry): List<FloatArray> = geo.rings(g).map { xy -> FloatArray(xy.size) { xy[it].toFloat() } }

    private fun parts(geo: Geo, g: Geometry, ax: Double, ay: Double): List<FlexiPart> =
        geo.polygons(g).sortedBy { it.centroid.x * ax + it.centroid.y * ay }.mapIndexed { i, p ->
            val c = p.centroid.coordinate
            FlexiPart(rings(geo, p), c.x.toFloat(), c.y.toFloat(), p.area.toFloat(), i)
        }

    /** Simulasi tekuk sendi rantai ±setengah rentang pada layer wakil. */
    private fun collision(geo: Geo, o: FlexiOptions, joints: List<FlexiJointInfo>, polys: List<Polygon>): FlexiCheck {
        val yaw = o.layout == FlexiLayout.CHAIN && o.motion in setOf(FlexiMotion.BEND, FlexiMotion.WAVE, FlexiMotion.MULTI, FlexiMotion.ROTATE, FlexiMotion.SLIDE)
        if (!yaw) {
            val d = when (o.layout) {
                FlexiLayout.RINGS, FlexiLayout.BANDS -> "Permukaan putar: berputar 360° tanpa tabrakan."
                FlexiLayout.SPIRAL -> "Pegas spiral: memanjang mengikuti kelenturan material."
                FlexiLayout.RADIAL -> "Kelopak terlipat di sumbu masing-masing; celah radial mencegah tabrakan."
                FlexiLayout.GRID -> "Ubin bergerak sebatas celah sendi (fleksibel, bukan engsel penuh)."
                FlexiLayout.CHAIN -> "Engsel lipat: ruas bebas terlipat ±90° ke atas."
            }
            return FlexiCheck(FlexiCheck.Level.OK, "Tabrakan gerak", d)
        }
        val half = Math.toRadians(o.flexAngle / 2)
        var hits = 0
        var tested = 0
        for (j in joints.filter { it.island == 0 }) {
            if (j.joint == FlexiJoint.HINGE || j.joint == FlexiJoint.LIVING) continue
            val off = j.radius + j.clearance + 4
            val pa = geo.gf.createPoint(Coordinate(j.x - j.ux * off, j.y - j.uy * off))
            val pb = geo.gf.createPoint(Coordinate(j.x + j.ux * off, j.y + j.uy * off))
            val a = polys.firstOrNull { it.contains(pa) } ?: continue
            val bp = polys.firstOrNull { it.contains(pb) } ?: continue
            if (a === bp) continue
            tested++
            val keep = geo.gf.createPoint(Coordinate(j.x, j.y)).buffer(j.radius + j.clearance + 2.5, 8)
            val hit = listOf(half, -half).any { ang ->
                val rot = AffineTransformation.rotationInstance(ang, j.x, j.y).transform(bp)
                geo.diff(geo.inter(rot, a), keep).area > 0.5
            }
            if (hit) hits++
        }
        val deg = (o.flexAngle / 2).toInt()
        return when {
            tested == 0 -> FlexiCheck(FlexiCheck.Level.OK, "Tabrakan gerak", "Tidak ada sendi tekuk untuk diuji.")
            hits == 0 -> FlexiCheck(FlexiCheck.Level.OK, "Tabrakan gerak", "$tested sendi ditekuk ±$deg°: tidak ada ruas yang bertabrakan.")
            else -> FlexiCheck(FlexiCheck.Level.WARN, "Tabrakan gerak", "$hits dari $tested sendi bertabrakan sebelum ±$deg°: kecilkan rentang tekuk atau pakai pola potong lain.")
        }
    }

    /** Cek mesh tertutup: setiap tepi segitiga harus dipakai tepat dua segitiga. */
    fun meshCheck(mesh: Mesh): FlexiCheck {
        val n = mesh.triangleCount
        if (n > 600_000) return FlexiCheck(FlexiCheck.Level.OK, "Mesh", "Model besar ($n segitiga): cek watertight dilewati agar cepat.")
        val t = mesh.tris
        val ids = LongIntMap(n * 2)
        var next = 0
        fun vid(i: Int): Int {
            val k = pack(t[i].toDouble(), t[i + 1].toDouble(), t[i + 2].toDouble())
            val v = ids.putIfAbsent(k, next)
            if (v == next) next++
            return v
        }
        val edges = LongIntMap(n * 3)
        for (tri in 0 until n) {
            val b = tri * 9
            val v = intArrayOf(vid(b), vid(b + 3), vid(b + 6))
            for (e in 0..2) {
                val a = v[e]
                val c = v[(e + 1) % 3]
                if (a == c) continue
                val key = min(a, c).toLong() shl 32 or max(a, c).toLong()
                edges.put(key, edges.get(key, 0) + 1)
            }
        }
        val bad = edges.countValues { it != 2 }
        return if (bad == 0) FlexiCheck(FlexiCheck.Level.OK, "Mesh", "Mesh tertutup (watertight, manifold).")
        else FlexiCheck(FlexiCheck.Level.WARN, "Mesh", "$bad tepi mesh terbuka/non-manifold: potongan bisa berlubang. Perbaiki model bila hasil aneh.")
    }

    internal fun pack(x: Double, y: Double, z: Double): Long {
        fun q(v: Double) = (Math.round((v + 50) * 1000).coerceIn(0, (1L shl 20) - 1))
        return (q(x) shl 40) or (q(y) shl 20) or q(z)
    }
}

/** Ekspor hasil artikulasi sebagai mesh bertingkat per layer (STL biner / 3MF). */
object FlexiExport {
    enum class Format(val ext: String, val mime: String, val label: String) {
        STL("stl", "model/stl", "STL gabungan"),
        THREE_MF("3mf", "model/3mf", "3MF"),
        PARTS_ZIP("zip", "application/zip", "STL per bagian (ZIP)"),
    }

    /** Iris [mesh] dengan tinggi layer nyata, terapkan flexi, lalu ubah ke segitiga (9 float per segitiga). */
    fun triangles(mesh: Mesh, options: FlexiOptions, ctx: FlexiContext, firstLayer: Double, cancelled: () -> Boolean = { false }): FloatArray? {
        val b = mesh.bounds
        val tops = ArrayList<Double>()
        var z = b.minZ + firstLayer
        tops += z
        while (z + ctx.layerHeight * 0.5 < b.maxZ - 1e-6) { z += ctx.layerHeight; tops += z }
        val bottoms = DoubleArray(tops.size) { if (it == 0) b.minZ else tops[it - 1] }
        val planes = DoubleArray(tops.size) { (bottoms[it] + tops[it]) / 2 }
        val geo = Geo()
        val ms = MeshSlicer(mesh)
        val layers = planes.map { geo.clean(PolygonBuilder.build(ms.slice(it), geo.gf, 0.01), minArea = 0.05) }
        val cut = FlexiCut.plan(geo, layers, planes, options, ctx) ?: return null
        val out = ArrayList<Geometry>(layers.size)
        for (i in layers.indices) {
            if (cancelled()) return null
            out += geo.clean(cut.apply(i), minArea = 0.05, tol = 0.02)
        }
        return stack(geo, out, bottoms, tops.toDoubleArray(), cancelled)
    }

    /** Grid 0,001 mm: semua titik antar-layer disnap ke grid yang sama agar dinding & tutup berbagi verteks (mesh tertutup). */
    private val pm = PrecisionModel(1000.0)
    private val sharp = BufferParameters(1, BufferParameters.CAP_FLAT, BufferParameters.JOIN_MITRE, 5.0)

    private class Slab(val g: Geometry, val rings: List<Array<Coordinate>>)

    private fun slab(geo: Geo, g: Geometry): Slab {
        // Opening kecil (erosi lalu dilatasi bersudut tajam) membuang serpih & titik sentuh yang membuat tepi non-manifold.
        val r = if (g.isEmpty) g else GeometryPrecisionReducer.reduce(BufferOp.bufferOp(BufferOp.bufferOp(g, -0.004, sharp), 0.004, sharp), pm)
        val rings = ArrayList<Array<Coordinate>>()
        for (p in geo.polygons(r)) {
            for (k in 0..p.numInteriorRing) {
                val cs = if (k == 0) p.exteriorRing.coordinates else p.getInteriorRingN(k - 1).coordinates
                if (cs.size < 4) continue
                rings += if (Orientation.isCCW(cs) == (k == 0)) cs else cs.reversedArray()
            }
        }
        return Slab(r, rings)
    }

    private fun key(c: Coordinate) = FlexiPreviewer.pack(c.x, c.y, 0.0)

    private data class Seg(val a: Long, val b: Long)

    /**
     * Antarmuka di tinggi [z] antara layer bawah [a] dan layer atas [b]: noding snap-rounding kontur keduanya,
     * tutup atas (a − b) & tutup bawah (b − a) dari muka graf planar. Mengembalikan kontur bernoda (a, b).
     */
    private fun iface(a: Slab?, b: Slab?, z: Double, delaunay: Boolean, tri: (Coordinate, Coordinate, Coordinate, Double, Double, Double) -> Unit): Pair<List<Array<Coordinate>>?, List<Array<Coordinate>>?> {
        if (a != null && b != null && a.g.equalsExact(b.g)) return a.rings to b.rings
        val strings = ArrayList<NodedSegmentString>()
        a?.rings?.forEachIndexed { r, cs -> strings += NodedSegmentString(cs.map { Coordinate(it) }.toTypedArray(), intArrayOf(0, r)) }
        b?.rings?.forEachIndexed { r, cs -> strings += NodedSegmentString(cs.map { Coordinate(it) }.toTypedArray(), intArrayOf(1, r)) }
        if (strings.isEmpty()) return null to null
        val noder = SnapRoundingNoder(pm)
        noder.computeNodes(strings)
        @Suppress("UNCHECKED_CAST")
        val subs = noder.nodedSubstrings as Collection<SegmentString>
        val noded = arrayOf(arrayOfNulls<ArrayList<Coordinate>>(a?.rings?.size ?: 0), arrayOfNulls<ArrayList<Coordinate>>(b?.rings?.size ?: 0))
        for (sub in subs) {
            val d = sub.data as IntArray
            val cs = sub.coordinates
            val list = noded[d[0]][d[1]] ?: ArrayList<Coordinate>().also { noded[d[0]][d[1]] = it }
            for (k in cs.indices) if (list.isEmpty() || k > 0) list += cs[k]
        }
        // Snap-rounding bisa membuat duri bolak-balik (p, q, p): buang agar dinding sama dengan muka planar (duri = tepi menggantung).
        for (side in 0..1) for (r in noded[side].indices) noded[side][r] = noded[side][r]?.let(::despike)
        val dirs = arrayOf(HashSet<Seg>(), HashSet<Seg>())
        val undirected = LinkedHashMap<Seg, Pair<Coordinate, Coordinate>>()
        for (side in 0..1) for (cs in noded[side]) {
            if (cs == null) continue
            for (k in 0 until cs.size - 1) {
                val p = key(cs[k])
                val q = key(cs[k + 1])
                if (p == q) continue
                dirs[side] += Seg(p, q)
                undirected.putIfAbsent(if (p < q) Seg(p, q) else Seg(q, p), cs[k] to cs[k + 1])
            }
        }
        val poly = Polygonizer()
        val gf = GeometryFactory()
        for ((p, q) in undirected.values) poly.add(gf.createLineString(arrayOf(p, q)))
        @Suppress("UNCHECKED_CAST")
        val faces = poly.polygons as Collection<Polygon>
        val locA = a?.let { IndexedPointInAreaLocator(it.g) }
        val locB = b?.let { IndexedPointInAreaLocator(it.g) }
        for (face in faces) {
            if (face.area < 1e-9) continue
            val inA = side(face, dirs[0], locA)
            val inB = side(face, dirs[1], locB)
            if (inA == inB) continue
            // Delaunay: segitiga lokal (tanpa segitiga panjang melintang), perlu untuk penghalusan anak tangga.
            val t = (if (delaunay) runCatching { org.locationtech.jts.triangulate.polygon.ConstrainedDelaunayTriangulator.triangulate(face) }.getOrNull() else null)
                ?: runCatching { PolygonTriangulator.triangulate(face) }.getOrNull() ?: continue
            for (k in 0 until t.numGeometries) {
                val cs = t.getGeometryN(k).coordinates
                if (cs.size < 3) continue
                val p0 = cs[0]
                var p1 = cs[1]
                var p2 = cs[2]
                val ccw = (p1.x - p0.x) * (p2.y - p0.y) - (p1.y - p0.y) * (p2.x - p0.x) > 0
                if (ccw != inA) { val sw = p1; p1 = p2; p2 = sw }
                tri(p0, p1, p2, z, z, z)
            }
        }
        fun rings(side: Int, src: Slab?) = src?.rings?.mapIndexed { r, cs -> noded[side][r]?.toTypedArray() ?: cs }
        return rings(0, a) to rings(1, b)
    }

    /** Apakah muka berada di dalam layer: dari arah tepi kontur layer pada batas muka (muka selalu di kiri batasnya). */
    private fun side(face: Polygon, dirs: Set<Seg>, loc: IndexedPointInAreaLocator?): Boolean {
        if (loc == null) return false
        for (k in 0..face.numInteriorRing) {
            val raw = if (k == 0) face.exteriorRing.coordinates else face.getInteriorRingN(k - 1).coordinates
            val cs = if (Orientation.isCCW(raw) == (k == 0)) raw else raw.reversedArray()
            for (i in 0 until cs.size - 1) {
                val p = key(cs[i])
                val q = key(cs[i + 1])
                if (Seg(p, q) in dirs) return true
                if (Seg(q, p) in dirs) return false
            }
        }
        return loc.locate(face.interiorPoint.coordinate) == Location.INTERIOR
    }

    private fun despike(list: List<Coordinate>): ArrayList<Coordinate> {
        val out = ArrayList<Coordinate>(list.size)
        for (c in list) {
            when {
                out.isNotEmpty() && out.last().equals2D(c) -> {}
                out.size > 2 && out[out.size - 2].equals2D(c) -> out.removeAt(out.size - 1)
                else -> out += c
            }
        }
        return out
    }

    /** Dinding satu kontur: noda bawah & atas dijahit berurutan menurut panjang busur di kontur asli. */
    private fun wall(ring: Array<Coordinate>, lo: Array<Coordinate>, hi: Array<Coordinate>, z0: Double, z1: Double, tri: (Coordinate, Coordinate, Coordinate, Double, Double, Double) -> Unit) {
        val sb = arc(ring, lo)
        val st = arc(ring, hi)
        val bs = if (sb != null && st != null) lo else ring
        val ts = if (sb != null && st != null) hi else ring
        val pb = if (sb != null && st != null) sb else arc(ring, ring)!!
        val pt = if (sb != null && st != null) st else pb
        var i = 0
        var j = 0
        while (i < bs.size - 1 || j < ts.size - 1) {
            val stepBottom = j >= ts.size - 1 || (i < bs.size - 1 && pb[i + 1] <= pt[j + 1])
            if (stepBottom) { tri(bs[i], bs[i + 1], ts[j], z0, z0, z1); i++ } else { tri(bs[i], ts[j + 1], ts[j], z0, z1, z1); j++ }
        }
    }

    /** Parameter panjang busur titik-titik [pts] (berurutan, dekat kontur) di sepanjang [ring]; null bila awal/akhir tidak cocok. */
    private fun arc(ring: Array<Coordinate>, pts: Array<Coordinate>): DoubleArray? {
        val n = ring.size - 1
        if (pts.size < 2 || !pts[0].equals2D(ring[0]) || !pts.last().equals2D(ring[0])) return null
        val cum = DoubleArray(n + 1)
        for (e in 0 until n) cum[e + 1] = cum[e] + ring[e].distance(ring[e + 1])
        fun dist(p: Coordinate, e: Int) = org.locationtech.jts.algorithm.Distance.pointToSegment(p, ring[e], ring[e + 1])
        val out = DoubleArray(pts.size)
        out[pts.size - 1] = cum[n]
        var e = 0
        for (k in 1 until pts.size - 1) {
            val p = pts[k]
            while (e < n - 1 && dist(p, e + 1) < dist(p, e) - 1e-12) e++
            val a = ring[e]
            val c = ring[e + 1]
            val len = cum[e + 1] - cum[e]
            val t = if (len < 1e-12) 0.0 else (((p.x - a.x) * (c.x - a.x) + (p.y - a.y) * (c.y - a.y)) / (len * len)).coerceIn(0.0, 1.0)
            out[k] = max(out[k - 1], cum[e] + t * len)
        }
        return out
    }

    internal fun stack(geo: Geo, layers: List<Geometry>, bottoms: DoubleArray, tops: DoubleArray, cancelled: () -> Boolean = { false }, delaunay: Boolean = false): FloatArray? {
        val f = FloatChunks()
        fun tri(a: Coordinate, b: Coordinate, c: Coordinate, za: Double, zb: Double, zc: Double) {
            f.add(a.x.toFloat()); f.add(a.y.toFloat()); f.add(za.toFloat())
            f.add(b.x.toFloat()); f.add(b.y.toFloat()); f.add(zb.toFloat())
            f.add(c.x.toFloat()); f.add(c.y.toFloat()); f.add(zc.toFloat())
        }
        val n = layers.size
        val slabs = layers.map { slab(geo, it) }
        val lower = arrayOfNulls<List<Array<Coordinate>>>(n)
        val upper = arrayOfNulls<List<Array<Coordinate>>>(n)
        for (k in 0..n) {
            if (cancelled()) return null
            val a = if (k > 0) slabs[k - 1].takeIf { it.rings.isNotEmpty() } else null
            val b = if (k < n) slabs[k].takeIf { it.rings.isNotEmpty() } else null
            val z = if (k < n) bottoms[k] else tops[n - 1]
            val (na, nb) = iface(a, b, z, delaunay, ::tri)
            if (k > 0) upper[k - 1] = na
            if (k < n) lower[k] = nb
        }
        for (i in 0 until n) {
            val s = slabs[i]
            s.rings.forEachIndexed { r, ring -> wall(ring, lower[i]?.getOrNull(r) ?: ring, upper[i]?.getOrNull(r) ?: ring, bottoms[i], tops[i], ::tri) }
        }
        return f.toArray()
    }

    fun writeStl(tris: FloatArray, name: String, out: OutputStream) {
        val n = tris.size / 9
        val head = ByteArray(80)
        val label = "FilaTune K2 flexi: $name".toByteArray().copyOf(80)
        System.arraycopy(label, 0, head, 0, 80)
        out.write(head)
        val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        out.write(bb.putInt(n).array())
        val rec = ByteBuffer.allocate(50 * 1024).order(ByteOrder.LITTLE_ENDIAN)
        for (t in 0 until n) {
            val o = t * 9
            val ux = tris[o + 3] - tris[o]; val uy = tris[o + 4] - tris[o + 1]; val uz = tris[o + 5] - tris[o + 2]
            val vx = tris[o + 6] - tris[o]; val vy = tris[o + 7] - tris[o + 1]; val vz = tris[o + 8] - tris[o + 2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val l = sqrt(nx * nx + ny * ny + nz * nz)
            if (l > 0) { nx /= l; ny /= l; nz /= l }
            rec.putFloat(nx).putFloat(ny).putFloat(nz)
            for (k in 0 until 9) rec.putFloat(tris[o + k])
            rec.putShort(0)
            if (!rec.hasRemaining() || rec.remaining() < 50) { out.write(rec.array(), 0, rec.position()); rec.clear() }
        }
        if (rec.position() > 0) out.write(rec.array(), 0, rec.position())
        out.flush()
    }

    fun write3mf(tris: FloatArray, name: String, out: OutputStream) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry("[Content_Types].xml"))
        zip.write(
            ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"model\" ContentType=\"application/vnd.ms-package.3dmanufacturing-3dmodel+xml\"/></Types>").toByteArray(),
        )
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("_rels/.rels"))
        zip.write(
            ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Target=\"/3D/3dmodel.model\" Id=\"rel0\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\"/></Relationships>").toByteArray(),
        )
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("3D/3dmodel.model"))
        val w = BufferedWriter(OutputStreamWriter(zip, Charsets.UTF_8), 1 shl 16)
        val n = tris.size / 9
        val ids = LongIntMap(n * 2)
        val index = IntArray(n * 3)
        val verts = FloatChunks()
        var next = 0
        for (k in 0 until n * 3) {
            val x = tris[k * 3]; val y = tris[k * 3 + 1]; val z = tris[k * 3 + 2]
            val id = ids.putIfAbsent(FlexiPreviewer.pack(x.toDouble(), y.toDouble(), z.toDouble()), next)
            if (id == next) { verts.add(x); verts.add(y); verts.add(z); next++ }
            index[k] = id
        }
        val safe = name.replace(Regex("[<>&\"]"), "")
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<model unit=\"millimeter\" xml:lang=\"en-US\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n")
        w.write("<metadata name=\"Title\">$safe</metadata>\n<metadata name=\"Application\">FilaTune K2</metadata>\n")
        w.write("<resources><object id=\"1\" type=\"model\" name=\"$safe\"><mesh><vertices>\n")
        for (i in 0 until next) {
            w.write("<vertex x=\"${f4(verts[i * 3])}\" y=\"${f4(verts[i * 3 + 1])}\" z=\"${f4(verts[i * 3 + 2])}\"/>\n")
        }
        w.write("</vertices><triangles>\n")
        for (t in 0 until n) {
            val a = index[t * 3]; val b = index[t * 3 + 1]; val c = index[t * 3 + 2]
            if (a == b || b == c || a == c) continue
            w.write("<triangle v1=\"$a\" v2=\"$b\" v3=\"$c\"/>\n")
        }
        w.write("</triangles></mesh></object></resources><build><item objectid=\"1\"/></build></model>\n")
        w.flush()
        zip.closeEntry()
        zip.finish()
        out.flush()
    }

    /** Pisahkan mesh menjadi bagian yang tidak saling terhubung (ruas/sendi lepas = bagian sendiri). */
    fun parts(tris: FloatArray): List<FloatArray> {
        val n = tris.size / 9
        val ids = LongIntMap(n * 2)
        var next = 0
        val vid = IntArray(n * 3)
        for (k in 0 until n * 3) {
            val id = ids.putIfAbsent(FlexiPreviewer.pack(tris[k * 3].toDouble(), tris[k * 3 + 1].toDouble(), tris[k * 3 + 2].toDouble()), next)
            if (id == next) next++
            vid[k] = id
        }
        val uf = UnionFind(next)
        for (t in 0 until n) { uf.union(vid[t * 3], vid[t * 3 + 1]); uf.union(vid[t * 3], vid[t * 3 + 2]) }
        val groups = LinkedHashMap<Int, IntList>()
        for (t in 0 until n) groups.getOrPut(uf.find(vid[t * 3])) { IntList(64) }.add(t)
        return groups.values.map { g ->
            val out = FloatArray(g.size * 9)
            for (i in 0 until g.size) System.arraycopy(tris, g[i] * 9, out, i * 9, 9)
            out
        }.sortedWith(compareBy({ minX(it) }, { minY(it) }))
    }

    private fun minX(t: FloatArray): Float { var m = Float.MAX_VALUE; var i = 0; while (i < t.size) { m = min(m, t[i]); i += 3 }; return m }
    private fun minY(t: FloatArray): Float { var m = Float.MAX_VALUE; var i = 1; while (i < t.size) { m = min(m, t[i]); i += 3 }; return m }

    /** ZIP berisi satu STL per bagian. Mengembalikan jumlah bagian. */
    fun writePartsZip(tris: FloatArray, name: String, out: OutputStream): Int {
        val ps = parts(tris)
        val zip = ZipOutputStream(out)
        val base = name.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "flexi" }
        ps.forEachIndexed { i, p ->
            zip.putNextEntry(ZipEntry(String.format(Locale.US, "%s_bagian_%02d.stl", base, i + 1)))
            writeStl(p, "$name bagian ${i + 1}", zip)
            zip.closeEntry()
        }
        zip.finish()
        out.flush()
        return ps.size
    }

    private fun f4(v: Float) = String.format(Locale.US, "%.4f", v)
}
