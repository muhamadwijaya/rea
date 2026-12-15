package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.SeamMode
import com.filatune.k2.backend.model.WallOrder
import java.io.File
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlin.random.Random
import org.locationtech.jts.algorithm.MinimumDiameter
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.prep.PreparedGeometry
import org.locationtech.jts.geom.prep.PreparedGeometryFactory

/**
 * Slicer internal FilaTune: mesh → kontur per layer → dinding, isian, support → G-code Klipper K2 Pro.
 * Semua parameter berasal dari [SliceSettings.profile] (filamen × nozzle × opsi hasil di aplikasi).
 */
class Slicer(private val settings: SliceSettings) {
    private val v = settings.profile
    private val geo = Geo()
    private val warnings = ArrayList<String>()

    /** Lebar jarak antar garis untuk lebar [w] dan tinggi layer [h] (rumus Slic3r). */
    private fun spacing(w: Double, h: Double) = w - h * (1 - PI / 4)

    private class Island(val loops: List<List<DoubleArray>>, val infill: Geometry)

    private class LayerGeom(
        val z: Double,
        val h: Double,
        val slice: Geometry,
        val islands: List<Island>,
        val infill: Geometry,
    )

    private val requestedPattern: InfillPattern? = when {
        v.spiralVase -> null
        else -> settings.infillOverride ?: v.infillPattern ?: InfillPattern.GRID
    }

    /** Pola yang didukung slicer internal; sisanya dipetakan ke pola terdekat. */
    val infillPattern: InfillPattern? = requestedPattern?.let { mapPattern(it) }

    private val density: Double = ((settings.infillPercentOverride ?: v.infillPercent).coerceIn(0, 100)) / 100.0

    fun slice(
        mesh: Mesh,
        outDir: File,
        progress: (Float, String) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false },
    ): SliceResult {
        if (requestedPattern != null && infillPattern != requestedPattern) {
            warnings += "Pola ${requestedPattern.label} belum didukung slicer internal; dipakai ${infillPattern?.label}."
        }
        val b = mesh.bounds
        if (b.sizeX > K2Pro.BUILD_X - 2 || b.sizeY > K2Pro.BUILD_Y - 2 || b.sizeZ > K2Pro.BUILD_Z) {
            throw SliceException(
                "Model ${f1(b.sizeX)} × ${f1(b.sizeY)} × ${f1(b.sizeZ)} mm melebihi volume cetak K2 Pro " +
                    "${K2Pro.BUILD_X} × ${K2Pro.BUILD_Y} × ${K2Pro.BUILD_Z} mm. Perkecil skala.",
            )
        }
        if (b.minX < 0.5 || b.minY < 0.5 || b.maxX > K2Pro.BUILD_X - 0.5 || b.maxY > K2Pro.BUILD_Y - 0.5) {
            throw SliceException("Model berada di luar area plat. Letakkan model di tengah plat.")
        }
        if (b.sizeZ < v.firstLayerHeight) throw SliceException("Model lebih tipis dari satu layer (${f2(v.firstLayerHeight)} mm).")

        // 1. Tinggi layer.
        val zs = DoubleList(); val hs = DoubleList()
        var z = v.firstLayerHeight
        zs.add(z); hs.add(v.firstLayerHeight)
        while (z + v.layerHeight * 0.5 < b.maxZ - 1e-6) {
            z += v.layerHeight
            zs.add(z); hs.add(v.layerHeight)
        }
        // 2. Kontur per layer.
        val ms = MeshSlicer(mesh)
        val slices = ArrayList<Geometry>(zs.size)
        for (i in 0 until zs.size) {
            if (cancelled()) throw CancellationException()
            val rings = ms.slice(zs[i] - hs[i] / 2)
            slices.add(geo.clean(PolygonBuilder.build(rings, geo.gf, 0.01), minArea = 0.05))
            if (i % 8 == 0) progress(0.3f * i / zs.size, "Memotong layer ${i + 1}/${zs.size}")
        }
        var n = slices.size
        while (n > 0 && slices[n - 1].isEmpty) n--
        if (n == 0) throw SliceException("Tidak ada bagian model yang bisa dipotong. Periksa apakah mesh tertutup (watertight).")
        val emptyInside = (0 until n).count { slices[it].isEmpty }
        if (emptyInside > 0) warnings += "$emptyInside layer kosong di tengah model; mesh mungkin rusak atau melayang."

        // 3. Dinding & area isian per layer.
        val bottomCount = max(v.bottomLayers, ceil(v.bottomShellMm / v.layerHeight - 1e-6).toInt())
        val topCount = max(v.topLayers, ceil(v.topShellMm / v.layerHeight - 1e-6).toInt())
        val layers = ArrayList<LayerGeom>(n)
        for (i in 0 until n) {
            if (cancelled()) throw CancellationException()
            val h = hs[i]
            val vaseBody = v.spiralVase && i >= bottomCount
            var region = slices[i]
            if (i == 0 && v.elephantFoot > 0) region = geo.offset(region, -v.elephantFoot).let { if (it.isEmpty) slices[0] else it }
            val islands = ArrayList<Island>()
            var infill: Geometry = geo.empty
            val polys = geo.polygons(region)
            val vasePolys = if (vaseBody) polys.sortedByDescending { it.area }.take(1) else polys
            for (p in vasePolys) {
                val isl = walls(p, i, h, if (vaseBody) 1 else v.walls + if (v.alternateExtraWall && i % 2 == 1) 1 else 0)
                if (isl.loops.isEmpty()) continue
                islands += if (vaseBody) Island(listOf(listOf(isl.loops[0][0])), geo.empty) else isl
                if (!vaseBody) infill = geo.union(infill, isl.infill)
            }
            if (vaseBody && polys.size > 1 && i == bottomCount) warnings += "Mode vas hanya mencetak satu kontur; bagian lain diabaikan."
            layers += LayerGeom(zs[i], h, slices[i], islands, infill)
            if (i % 8 == 0) progress(0.3f + 0.15f * i / n, "Dinding layer ${i + 1}/$n")
        }

        // 4. Support.
        val support = if (settings.support == SupportMode.NORMAL && !v.spiralVase) {
            buildSupport(layers, progress, cancelled)
        } else null

        // 5. Jalur per layer + tulis G-code.
        outDir.mkdirs()
        val safeName = safeFileName(mesh.name, v)
        val body = File(outDir, "$safeName.body.tmp")
        val preview = PreviewBuilder()
        val writer = GcodeWriter(settings, n)
        var pos = doubleArrayOf(150.0, 0.0)
        var firstLayerBounds = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        body.bufferedWriter(bufferSize = 1 shl 16).use { out ->
            writer.attach(out)
            for (i in 0 until n) {
                if (cancelled()) throw CancellationException()
                val lg = layers[i]
                val paths = ArrayList<ExtrusionPath>()
                if (i == 0) paths += adhesion(lg, layers)
                support?.let { paths += supportPaths(it.body[i], it.iface[i], i, lg.h) }
                pos = paths.lastOrNull()?.let { endOf(it) } ?: pos
                val lowerPrep = if (i > 0) PreparedGeometryFactory.prepare(geo.offset(layers[i - 1].slice, v.widths.outerWall * 0.5)) else null
                paths += wallPaths(lg, i, lowerPrep, pos)
                pos = paths.lastOrNull()?.let { endOf(it) } ?: pos
                if (!(v.spiralVase && i >= bottomCount)) paths += infillPaths(layers, i, topCount, bottomCount, pos)
                pos = paths.lastOrNull()?.let { endOf(it) } ?: pos
                if (i == 0) for (p in paths) for (k in 0 until p.xy.size / 2) {
                    firstLayerBounds[0] = min(firstLayerBounds[0], p.xy[2 * k]); firstLayerBounds[1] = min(firstLayerBounds[1], p.xy[2 * k + 1])
                    firstLayerBounds[2] = max(firstLayerBounds[2], p.xy[2 * k]); firstLayerBounds[3] = max(firstLayerBounds[3], p.xy[2 * k + 1])
                }
                val travelSafe = PreparedGeometryFactory.prepare(
                    support?.body?.getOrNull(i)?.let { geo.union(lg.slice, geo.union(it, support.iface[i])) } ?: lg.slice,
                )
                writer.writeLayer(i, lg.z, lg.h, paths, travelSafe)
                preview.add(lg.z, lg.h, paths)
                if (i % 4 == 0) progress(0.55f + 0.43f * i / n, "Jalur & G-code layer ${i + 1}/$n")
            }
        }
        val stats = writer.stats()
        // 6. Gabungkan header (butuh total waktu & filamen) + isi.
        val gcode = File(outDir, "$safeName.gcode")
        gcode.bufferedWriter(bufferSize = 1 shl 16).use { out ->
            out.write(writer.header(stats, firstLayerBounds, mesh.name))
            body.bufferedReader(bufferSize = 1 shl 16).use { it.copyTo(out) }
            out.write(writer.footer(stats))
        }
        body.delete()
        progress(1f, "Selesai")
        if (writer.slowedLayers > 0) warnings += "${writer.slowedLayers} layer diperlambat agar sempat dingin (layer time < ${v.slowDownLayerTime} s)."
        if (v.wallGenerator.name == "ARACHNE") warnings += "Slicer internal memakai wall generator Classic (Arachne hanya di Creality Print)."
        return SliceResult(gcode, gcode.name, stats, preview.layers, warnings.toList(), infillPattern)
    }

    // ---------- Dinding ----------

    private fun walls(poly: Geometry, layer: Int, h: Double, count: Int): Island {
        val w0 = if (layer == 0) v.widths.firstLayer else v.widths.outerWall
        val wi = if (layer == 0) v.widths.firstLayer else v.widths.innerWall
        val wf = if (layer == 0) v.widths.firstLayer else v.widths.solidInfill
        val loops = ArrayList<List<DoubleArray>>()
        var prev = geo.offset(poly, -w0 / 2)
        if (prev.isEmpty) return Island(emptyList(), geo.empty)
        loops += geo.rings(prev)
        var lastW = w0
        for (k in 1 until count) {
            val step = if (k == 1) (spacing(w0, h) + spacing(wi, h)) / 2 else spacing(wi, h)
            val g = geo.offset(prev, -step)
            if (g.isEmpty) break
            loops += geo.rings(g)
            prev = g
            lastW = wi
        }
        val overlap = 0.2 * wf
        val infill = geo.offset(prev, -((spacing(lastW, h) + spacing(wf, h)) / 2 - overlap))
        return Island(loops, infill)
    }

    private fun seamIndex(ring: DoubleArray, pos: DoubleArray, layer: Int): Int {
        val n = ring.size / 2
        var best = 0
        when (v.seam) {
            SeamMode.BACK -> { var m = -Double.MAX_VALUE; for (k in 0 until n) { val s = ring[2 * k + 1] + 1e-3 * ring[2 * k]; if (s > m) { m = s; best = k } } }
            SeamMode.ALIGNED -> { var m = -Double.MAX_VALUE; for (k in 0 until n) { val s = ring[2 * k] + ring[2 * k + 1]; if (s > m) { m = s; best = k } } }
            SeamMode.NEAREST -> { var m = Double.MAX_VALUE; for (k in 0 until n) { val d = hypot(ring[2 * k] - pos[0], ring[2 * k + 1] - pos[1]); if (d < m) { m = d; best = k } } }
            SeamMode.RANDOM -> best = Random(layer * 7919 + n).nextInt(n)
        }
        return best
    }

    /** Kontur tertutup mulai dari seam, ujung dipendekkan sebesar seam gap. */
    private fun closedFrom(ring: DoubleArray, start: Int, width: Double): DoubleArray {
        val n = ring.size / 2
        val out = DoubleArray((n + 1) * 2)
        for (k in 0..n) { val s = (start + k) % n; out[2 * k] = ring[2 * s]; out[2 * k + 1] = ring[2 * s + 1] }
        val gap = v.seamGapPercent / 100.0 * width
        if (gap <= 0) return out
        val lx = out[2 * n - 2]; val ly = out[2 * n - 1]
        val ex = out[2 * n]; val ey = out[2 * n + 1]
        val len = hypot(ex - lx, ey - ly)
        if (len > gap * 1.5) {
            val f = (len - gap) / len
            out[2 * n] = lx + (ex - lx) * f; out[2 * n + 1] = ly + (ey - ly) * f
        }
        return out
    }

    private fun wallPaths(lg: LayerGeom, layer: Int, lower: PreparedGeometry?, start: DoubleArray): List<ExtrusionPath> {
        val out = ArrayList<ExtrusionPath>()
        var pos = start
        val vase = v.spiralVase && layer >= max(v.bottomLayers, 1)
        // Urutan pulau: tetangga terdekat.
        val remaining = lg.islands.toMutableList()
        while (remaining.isNotEmpty()) {
            val island = remaining.minBy { isl -> isl.loops[0].minOf { r -> hypot(r[0] - pos[0], r[1] - pos[1]) } }
            remaining.remove(island)
            val depthOrder: List<Int> = when {
                v.wallOrder == WallOrder.OUTER_INNER -> island.loops.indices.toList()
                v.wallOrder == WallOrder.INNER_OUTER_INNER && island.loops.size >= 3 ->
                    (island.loops.size - 1 downTo 2).toList() + listOf(0, 1)
                else -> (island.loops.size - 1 downTo 0).toList()
            }
            for (depth in depthOrder) {
                val feature = if (depth == 0) Feature.OUTER_WALL else Feature.INNER_WALL
                val width = when {
                    layer == 0 -> v.widths.firstLayer
                    depth == 0 -> v.widths.outerWall
                    else -> v.widths.innerWall
                }
                val rings = island.loops[depth].toMutableList()
                while (rings.isNotEmpty()) {
                    val ring = rings.minBy { r -> nearestDist(r, pos) }
                    rings.remove(ring)
                    val idx = if (vase) nearestIndex(ring, pos) else seamIndex(ring, pos, layer)
                    val closed = if (vase) closedFrom(ring, idx, 0.0) else closedFrom(ring, idx, width)
                    if (vase) {
                        out += ExtrusionPath(Feature.OUTER_WALL, closed, width, spiral = true)
                    } else {
                        out += splitOverhang(closed, feature, width, lower)
                    }
                    pos = doubleArrayOf(closed[closed.size - 2], closed[closed.size - 1])
                }
            }
        }
        return out
    }

    private fun nearestDist(r: DoubleArray, p: DoubleArray): Double {
        var m = Double.MAX_VALUE
        for (k in 0 until r.size / 2) m = min(m, hypot(r[2 * k] - p[0], r[2 * k + 1] - p[1]))
        return m
    }

    private fun nearestIndex(r: DoubleArray, p: DoubleArray): Int {
        var m = Double.MAX_VALUE; var best = 0
        for (k in 0 until r.size / 2) { val d = hypot(r[2 * k] - p[0], r[2 * k + 1] - p[1]); if (d < m) { m = d; best = k } }
        return best
    }

    /** Bagian dinding yang tidak bertumpu pada layer bawah menjadi "Overhang wall" (lebih lambat, kipas penuh). */
    private fun splitOverhang(path: DoubleArray, feature: Feature, width: Double, lower: PreparedGeometry?): List<ExtrusionPath> {
        if (lower == null) return listOf(ExtrusionPath(feature, path, width))
        val dense = densify(path, 1.5)
        val n = dense.size / 2
        val runs = ArrayList<ExtrusionPath>()
        val cur = DoubleList(); cur.add(dense[0]); cur.add(dense[1])
        var curSupported: Boolean? = null
        for (k in 1 until n) {
            val mx = (dense[2 * k - 2] + dense[2 * k]) / 2
            val my = (dense[2 * k - 1] + dense[2 * k + 1]) / 2
            val supported = lower.covers(geo.gf.createPoint(Coordinate(mx, my)))
            if (curSupported != null && supported != curSupported) {
                runs += ExtrusionPath(if (curSupported) feature else Feature.OVERHANG_WALL, dropCollinear(cur.toArray()), width)
                cur.clear(); cur.add(dense[2 * k - 2]); cur.add(dense[2 * k - 1])
            }
            curSupported = supported
            cur.add(dense[2 * k]); cur.add(dense[2 * k + 1])
        }
        if (cur.size >= 4) runs += ExtrusionPath(if (curSupported != false) feature else Feature.OVERHANG_WALL, dropCollinear(cur.toArray()), width)
        return runs
    }

    /** Buang titik tengah yang segaris (hasil densify) agar G-code tidak membengkak. */
    private fun dropCollinear(xy: DoubleArray): DoubleArray {
        val n = xy.size / 2
        if (n <= 2) return xy
        val out = DoubleList(xy.size)
        out.add(xy[0]); out.add(xy[1])
        var ax = xy[0]; var ay = xy[1]
        for (k in 1 until n - 1) {
            val bx = xy[2 * k]; val by = xy[2 * k + 1]
            val cx = xy[2 * k + 2]; val cy = xy[2 * k + 3]
            val acx = cx - ax; val acy = cy - ay
            val len = hypot(acx, acy)
            val dev = if (len < 1e-9) 0.0 else abs((bx - ax) * acy - (by - ay) * acx) / len
            val forward = (bx - ax) * acx + (by - ay) * acy >= 0 && (cx - bx) * acx + (cy - by) * acy >= 0
            if (dev > 0.002 || !forward) {
                out.add(bx); out.add(by); ax = bx; ay = by
            }
        }
        out.add(xy[2 * n - 2]); out.add(xy[2 * n - 1])
        return out.toArray()
    }

    private fun densify(xy: DoubleArray, maxLen: Double): DoubleArray {
        val out = DoubleList(xy.size)
        out.add(xy[0]); out.add(xy[1])
        for (k in 1 until xy.size / 2) {
            val ax = xy[2 * k - 2]; val ay = xy[2 * k - 1]; val bx = xy[2 * k]; val by = xy[2 * k + 1]
            val len = hypot(bx - ax, by - ay)
            val parts = max(1, ceil(len / maxLen).toInt())
            for (s in 1..parts) { out.add(ax + (bx - ax) * s / parts); out.add(ay + (by - ay) * s / parts) }
        }
        return out.toArray()
    }

    // ---------- Isian ----------

    private fun coverAbove(layers: List<LayerGeom>, i: Int, k: Int): Geometry {
        var acc: Geometry? = null
        for (j in i + 1..i + k) {
            if (j >= layers.size) return geo.empty
            acc = if (acc == null) layers[j].slice else geo.inter(acc, layers[j].slice)
            if (acc.isEmpty) return acc
        }
        return acc ?: geo.empty
    }

    private fun coverBelow(layers: List<LayerGeom>, i: Int, k: Int): Geometry {
        var acc: Geometry? = null
        for (j in i - 1 downTo i - k) {
            if (j < 0) return geo.empty
            acc = if (acc == null) layers[j].slice else geo.inter(acc, layers[j].slice)
            if (acc.isEmpty) return acc
        }
        return acc ?: geo.empty
    }

    private fun infillPaths(layers: List<LayerGeom>, i: Int, topCount: Int, bottomCount: Int, start: DoubleArray): List<ExtrusionPath> {
        val lg = layers[i]
        val a = lg.infill
        if (a.isEmpty) return emptyList()
        val h = lg.h
        val first = i == 0
        val solidW = if (first) v.widths.firstLayer else v.widths.solidInfill
        val topW = v.widths.topSurface
        val sparseW = if (first) v.widths.firstLayer else v.widths.sparseInfill
        val angle = if (i % 2 == 0) 45.0 else 135.0

        val top = geo.diff(a, coverAbove(layers, i, topCount))
        val bottom = geo.diff(a, coverBelow(layers, i, bottomCount))
        var solid = geo.union(top, bottom)
        if (density >= 0.999 || infillPattern == null) solid = a
        val topSurface = if (i + 1 < layers.size) geo.clean(geo.inter(geo.diff(a, layers[i + 1].slice), solid), minArea = 0.5) else solid
        val lower = if (!first) layers[i - 1].slice else null
        val bridgeCore = if (lower != null) geo.clean(geo.diff(geo.inter(geo.diff(a, lower), solid), topSurface), minArea = 1.0) else geo.empty
        // Jembatan diperpanjang ke tumpuan agar ujung garis tertanam (bridge anchor).
        val bridge = if (bridgeCore.isEmpty) bridgeCore else geo.clean(geo.diff(geo.inter(geo.offset(bridgeCore, BRIDGE_ANCHOR), a), topSurface), minArea = 1.0)
        val internal = geo.diff(geo.diff(solid, topSurface), bridge)
        val sparse = geo.clean(geo.diff(geo.diff(a, solid), bridge), minArea = 0.5)

        val out = ArrayList<ExtrusionPath>()
        var pos = start
        fun addAll(lines: List<DoubleArray>, f: Feature, w: Double) {
            for (l in lines) if (l.size >= 4) out += ExtrusionPath(f, l, w)
            out.lastOrNull()?.let { pos = endOf(it) }
        }
        // Jembatan: garis membentang dari tumpuan ke tumpuan.
        for (p in geo.polygons(bridge)) {
            addAll(Fill.orderPolylines(Fill.hatch(geo, p, bridgeAngle(p, lower!!, angle), spacing(v.nozzle, h)), pos), Feature.BRIDGE, v.nozzle)
        }
        val solidFeature = if (first) Feature.BOTTOM else Feature.SOLID
        addAll(Fill.orderPolylines(Fill.hatch(geo, internal, angle, spacing(solidW, h)), pos), solidFeature, solidW)
        if (!sparse.isEmpty && density > 0.001 && infillPattern != null) addAll(sparseLines(sparse, i, lg.z, sparseW, pos), Feature.SPARSE, sparseW)
        if (!topSurface.isEmpty) {
            val tw = if (first) v.widths.firstLayer else topW
            addAll(Fill.hatch(geo, topSurface, angle, spacing(tw, h), monotonic = true), if (first) Feature.BOTTOM else Feature.TOP, tw)
            val ir = v.ironing
            if (ir != null && !first) {
                val region = geo.offset(topSurface, -tw * 0.5)
                addAll(Fill.hatch(geo, region, angle + 90, ir.spacing, monotonic = true), Feature.IRONING, tw)
            }
        }
        return out
    }

    /**
     * Arah garis jembatan (derajat): dua tumpuan terbesar -> garis dari pusat tumpuan satu ke yang lain;
     * satu tumpuan (kantilever) -> menjauhi tumpuan; tanpa tumpuan -> lebar terpendek area.
     */
    private fun bridgeAngle(p: Geometry, lower: Geometry, fallback: Double): Double {
        val anchors = geo.polygons(geo.inter(geo.offset(p, BRIDGE_ANCHOR), lower))
            .filter { it.area > 0.2 }
            .sortedByDescending { it.area }
        fun deg(dx: Double, dy: Double) = atan2(dy, dx) * 180 / PI
        if (anchors.size >= 2) {
            val c0 = anchors[0].centroid; val c1 = anchors[1].centroid
            if (hypot(c1.x - c0.x, c1.y - c0.y) > 1.0) return deg(c1.x - c0.x, c1.y - c0.y)
        }
        if (anchors.size == 1) {
            val c0 = anchors[0].centroid; val c1 = p.centroid
            if (hypot(c1.x - c0.x, c1.y - c0.y) > 0.5) return deg(c1.x - c0.x, c1.y - c0.y)
        }
        val dia = MinimumDiameter(p).diameter.coordinates
        return if (dia.size >= 2) deg(dia[1].x - dia[0].x, dia[1].y - dia[0].y) else fallback
    }

    private fun sparseLines(region: Geometry, i: Int, z: Double, w: Double, pos: DoubleArray): List<DoubleArray> {
        val d = density.coerceIn(0.02, 1.0)
        val lines = when (infillPattern) {
            InfillPattern.GYROID -> Fill.gyroid(geo, region, z, 2.43 * w / d)
            InfillPattern.CUBIC -> listOf(0.0, 60.0, 120.0).flatMap { Fill.hatch(geo, region, it, 3 * w / d, phase = z * 1.0) }
            InfillPattern.TRIANGLES -> listOf(0.0, 60.0, 120.0).flatMap { Fill.hatch(geo, region, it, 3 * w / d) }
            InfillPattern.LINE, InfillPattern.RECTILINEAR -> Fill.hatch(geo, region, if (i % 2 == 0) 45.0 else 135.0, w / d)
            InfillPattern.ALIGNED_RECTILINEAR -> Fill.hatch(geo, region, 45.0, w / d)
            InfillPattern.CONCENTRIC -> Fill.concentric(geo, region, w / d)
            else -> listOf(45.0, 135.0).flatMap { Fill.hatch(geo, region, it, 2 * w / d) } // GRID
        }
        return Fill.orderPolylines(lines, pos)
    }

    // ---------- Skirt & brim ----------

    private fun adhesion(lg: LayerGeom, layers: List<LayerGeom>): List<ExtrusionPath> {
        val out = ArrayList<ExtrusionPath>()
        val w = v.widths.firstLayer
        val sp = spacing(w, lg.h)
        // Siluet tanpa lubang dari layer pertama.
        val shells = geo.polygons(lg.slice).map { geo.gf.createPolygon(it.exteriorRing.coordinates) }
        var footprint: Geometry = shells.fold(geo.empty) { acc, p -> geo.union(acc, p) }
        val brimMm = when (settings.brim) {
            BrimMode.OFF -> 0.0
            BrimMode.ON -> 5.0
            BrimMode.AUTO -> v.brimMm.toDouble()
        }
        val brimPaths = ArrayList<ExtrusionPath>()
        if (brimMm > 0) {
            val loops = max(1, (brimMm / sp).roundToInt())
            for (k in loops - 1 downTo 0) {
                val g = geo.offsetRound(footprint, v.brimObjectGap + w / 2 + k * sp)
                for (r in geo.rings(g)) brimPaths += ExtrusionPath(Feature.BRIM, r + doubleArrayOf(r[0], r[1]), w)
            }
            footprint = geo.offsetRound(footprint, v.brimObjectGap + loops * sp)
        }
        // Skirt: 2 putaran, 5 mm dari model/brim (sesuai lembar setting).
        val skirtBase = geo.offsetRound(footprint, 5.0 + w / 2)
        val env = geo.offsetRound(skirtBase, 2 * sp).envelopeInternal
        if (env.minX >= 1 && env.minY >= 1 && env.maxX <= K2Pro.BUILD_X - 1 && env.maxY <= K2Pro.BUILD_Y - 1) {
            for (k in 1 downTo 0) {
                val g = geo.offsetRound(skirtBase, k * sp)
                // Skirt cukup satu kontur luar per putaran.
                geo.polygons(g).forEach { p -> val r = geo.coords(p.exteriorRing.coordinates); out += ExtrusionPath(Feature.SKIRT, r + doubleArrayOf(r[0], r[1]), w) }
            }
        } else {
            warnings += "Skirt dilewati karena terlalu dekat ke tepi plat."
        }
        out += brimPaths
        return out
    }

    // ---------- Support ----------

    private class SupportPlan(val body: List<Geometry>, val iface: List<Geometry>)

    private fun buildSupport(layers: List<LayerGeom>, progress: (Float, String) -> Unit, cancelled: () -> Boolean): SupportPlan {
        val n = layers.size
        val threshold = 30.0 // Threshold angle (°) dari bidang datar, sama dengan lembar setting.
        val overhang = Array(n) { i ->
            if (i == 0) geo.empty else {
                val d = layers[i].h / tan(threshold * PI / 180)
                geo.clean(geo.diff(layers[i].slice, geo.offsetRound(layers[i - 1].slice, d)), minArea = 1.5)
            }
        }
        val gap = max(1, (v.support.topZ / v.layerHeight).roundToInt())
        val xy = v.support.xyDistance
        // Jejak model dari bawah (untuk "hanya di plat").
        val footprint = if (settings.supportOnPlateOnly) {
            val acc = ArrayList<Geometry>(n)
            var cur: Geometry = geo.empty
            for (i in 0 until n) {
                cur = geo.clean(geo.union(cur, layers[i].slice), tol = 0.05)
                acc += cur
            }
            acc
        } else null
        val sup = Array<Geometry>(n) { geo.empty }
        for (j in n - 2 downTo 0) {
            if (cancelled()) throw CancellationException()
            var need = sup[j + 1]
            val src = j + 1 + gap
            if (src < n) need = geo.union(need, overhang[src])
            if (need.isEmpty) continue
            var s = geo.diff(need, geo.offsetRound(layers[j].slice, xy))
            if (footprint != null) s = geo.diff(s, geo.offsetRound(footprint[j], xy))
            sup[j] = geo.clean(s, minArea = 1.0, tol = 0.05)
            if (j % 16 == 0) progress(0.45f + 0.1f * (n - j) / n, "Support layer ${j + 1}")
        }
        val iface = Array<Geometry>(n) { geo.empty }
        val body = Array<Geometry>(n) { geo.empty }
        val ti = max(1, v.support.topInterfaceLayers)
        for (j in 0 until n) {
            if (sup[j].isEmpty) continue
            var above: Geometry = geo.empty
            for (m in 1..ti) { val k = j + gap + m; if (k < n) above = geo.union(above, layers[k].slice) }
            iface[j] = geo.clean(geo.inter(sup[j], geo.offsetRound(above, 0.5)), minArea = 0.5)
            body[j] = geo.clean(geo.diff(sup[j], iface[j]), minArea = 0.5)
        }
        if (sup.all { it.isEmpty }) warnings += "Tidak ada overhang yang butuh support (sudut ≥ 30°)."
        else if (settings.supportOnPlateOnly) warnings += "Support hanya dibuat dari plat (On build plate only)."
        return SupportPlan(body.toList(), iface.toList())
    }

    private fun supportPaths(body: Geometry, iface: Geometry, i: Int, h: Double): List<ExtrusionPath> {
        val w = if (i == 0) v.widths.firstLayer else v.widths.support
        val out = ArrayList<ExtrusionPath>()
        Fill.hatch(geo, body, 0.0, 2.5).forEach { out += ExtrusionPath(Feature.SUPPORT, it, w) }
        Fill.hatch(geo, iface, 90.0, max(spacing(w, h) * 1.25, 0.5)).forEach { out += ExtrusionPath(Feature.SUPPORT_INTERFACE, it, w) }
        return out
    }

    private fun endOf(p: ExtrusionPath) = doubleArrayOf(p.xy[p.xy.size - 2], p.xy[p.xy.size - 1])

    companion object {
        /** Panjang ujung jembatan yang masuk ke area bertumpu (mm). */
        private const val BRIDGE_ANCHOR = 1.5

        fun mapPattern(p: InfillPattern): InfillPattern = when (p) {
            InfillPattern.GRID, InfillPattern.GYROID, InfillPattern.CUBIC, InfillPattern.TRIANGLES,
            InfillPattern.LINE, InfillPattern.RECTILINEAR, InfillPattern.ALIGNED_RECTILINEAR, InfillPattern.CONCENTRIC -> p
            InfillPattern.ADAPTIVE_CUBIC, InfillPattern.SUPPORT_CUBIC -> InfillPattern.CUBIC
            InfillPattern.HONEYCOMB, InfillPattern.HONEYCOMB_3D, InfillPattern.TRI_HEXAGON -> InfillPattern.TRIANGLES
            InfillPattern.CROSS_HATCH, InfillPattern.LIGHTNING -> InfillPattern.GRID
            InfillPattern.MONOTONIC, InfillPattern.MONOTONIC_LINE -> InfillPattern.RECTILINEAR
            InfillPattern.HILBERT, InfillPattern.ARCHIMEDEAN, InfillPattern.OCTAGRAM -> InfillPattern.CONCENTRIC
        }

        /** Pola yang benar-benar dibuat slicer internal (untuk pilihan di UI). */
        val supportedPatterns = listOf(
            InfillPattern.GRID, InfillPattern.GYROID, InfillPattern.CUBIC, InfillPattern.TRIANGLES,
            InfillPattern.LINE, InfillPattern.RECTILINEAR, InfillPattern.ALIGNED_RECTILINEAR, InfillPattern.CONCENTRIC,
        )

        fun safeFileName(model: String, v: com.filatune.k2.backend.model.ProfileValues): String {
            val base = "${model}_${v.filament.name}_${v.option.name.lowercase()}_${"%.1f".format(Locale.US, v.nozzle)}"
            return base.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(80).ifBlank { "model" }
        }

        internal fun f1(x: Double) = "%.1f".format(Locale.US, x)
        internal fun f2(x: Double) = "%.2f".format(Locale.US, x)
    }
}

/** Mengumpulkan segmen garis per fitur untuk pratinjau, dengan penyederhanaan & batas memori. */
internal class PreviewBuilder(private val maxFloats: Int = 6_000_000) {
    val layers = ArrayList<PreviewLayer>()
    private var total = 0

    fun add(z: Double, h: Double, paths: List<ExtrusionPath>) {
        val byFeature = HashMap<Feature, FloatList>()
        val tight = total > maxFloats / 2
        for (p in paths) {
            if (total > maxFloats && p.feature != Feature.OUTER_WALL) continue
            if (tight && p.feature in DETAIL) continue
            val list = byFeature.getOrPut(p.feature) { FloatList(256) }
            val n = p.xy.size / 2
            var lx = p.xy[0]; var ly = p.xy[1]
            for (k in 1 until n) {
                val x = p.xy[2 * k]; val y = p.xy[2 * k + 1]
                if (k < n - 1 && hypot(x - lx, y - ly) < 0.4) continue
                list.add(lx.toFloat()); list.add(ly.toFloat()); list.add(x.toFloat()); list.add(y.toFloat())
                lx = x; ly = y
            }
        }
        val map = byFeature.mapValues { it.value.toArray() }
        total += map.values.sumOf { it.size }
        layers += PreviewLayer(z, h, map)
    }

    private companion object {
        val DETAIL = setOf(Feature.SPARSE, Feature.SOLID, Feature.SUPPORT, Feature.IRONING)
    }
}
