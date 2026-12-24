package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.K2Pro
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.operation.buffer.BufferOp
import org.locationtech.jts.operation.buffer.BufferParameters
import org.locationtech.jts.operation.distance.IndexedFacetDistance
import org.locationtech.jts.operation.union.UnaryUnionOp
import org.locationtech.jts.triangulate.VoronoiDiagramBuilder

/** Satu alat (filamen) cetak multi-warna: [slot] = slot CFS "1A".."4D", [color] = "#RRGGBB". */
data class ToolSpec(val slot: String, val color: String, val type: String)

/**
 * Pemetaan warna model → alat G-code (T0, T1, …). [toolOf]`[i]` = alat untuk warna palet i.
 * Alat berurutan menurut slot CFS; satu slot = satu alat, jadi warna yang dipetakan ke slot sama digabung.
 */
data class ToolPlan(val toolOf: List<Int>, val tools: List<ToolSpec>) {
    val count get() = tools.size

    fun tool(paletteIndex: Int): Int = toolOf.getOrElse(paletteIndex) { 0 }.coerceIn(0, max(0, tools.size - 1))
}

/** Alat multi-warna yang tertulis di header G-code FilaTune (untuk cetak ulang dari riwayat). */
object GcodeTools {
    private const val MAX_LINES = 400

    fun read(file: java.io.File): List<ToolSpec> = runCatching {
        var slots: List<String>? = null
        var colors: List<String>? = null
        var types: List<String>? = null
        file.bufferedReader().useLines { lines ->
            for (line in lines.take(MAX_LINES)) {
                fun value() = line.substringAfter('=').trim().split(';').map { it.trim() }
                when {
                    line.startsWith("; filament_slot =") -> slots = value()
                    line.startsWith("; filament_colour =") -> colors = value()
                    line.startsWith("; filament_type =") -> types = value()
                }
                if (slots != null && colors != null && types != null) break
            }
        }
        val s = slots ?: return@runCatching emptyList()
        if (s.size < 2) return@runCatching emptyList()
        s.mapIndexed { i, slot -> ToolSpec(slot, colors?.getOrNull(i) ?: "#FFFFFF", types?.getOrNull(i) ?: "") }
    }.getOrDefault(emptyList())
}

/** Kontur per alat pada satu layer: [closed] = penampang bagian tertutup, [open] = tepi area yang dilukis. */
internal class ToolChains(val closed: List<Ring>, val open: List<DoubleArray>, val length: Double)

/**
 * Hasil potong satu layer untuk multi-warna. [single] ≥ 0 = semua segmen milik satu alat (tanpa [chains]).
 * [all] = kontur gabungan (sama dengan [MeshSlicer.slice]).
 */
internal class ToolCut(val all: List<Ring>, val single: Int, val chains: Array<ToolChains?>?) {
    /** Salinan ringkas tanpa [all] dan dengan titik yang terlalu rapat dibuang (disimpan untuk semua layer). */
    fun compact(tol: Double): ToolCut = ToolCut(
        emptyList(), single,
        chains?.map { c ->
            c?.let {
                ToolChains(
                    it.closed.map { r -> Ring(PolygonBuilder.simplifyRing(r.xy, tol)) }.filter { r -> r.size >= 3 },
                    it.open.map { o -> Fill.simplifyOpen(o, tol) }.filter { o -> o.size >= 4 },
                    it.length,
                )
            }
        }?.toTypedArray(),
    )
}

/**
 * Membagi penampang tiap layer menjadi area per alat.
 *
 * - Bagian (part) yang tertutup sendiri (3MF multi-part) memakai penampangnya sendiri.
 * - Area yang dilukis (paint) diwarnai sedalam [band] mm dari permukaan sehingga dinding luar & sedikit isi
 *   memakai warna itu; bagian dalam pulau memakai warna yang paling banyak membentuk tepi pulau tersebut.
 * - Permukaan hampir datar (atap/alas) mewarnai layer di bawah/atasnya sedalam tebal shell atas/bawah.
 */
internal class ColorRegions(
    private val mesh: Mesh,
    private val plan: ToolPlan,
    private val geo: Geo,
    /** Z atas & bawah setiap layer model (mm, sebelum digeser raft). */
    private val tops: DoubleArray,
    private val bottoms: DoubleArray,
    private val topShell: Double,
    private val bottomShell: Double,
    private val band: Double,
    /** Lebar garis: area alat yang lebih sempit dari ini tidak bisa diberi dinding sendiri. */
    private val minWidth: Double,
    /**
     * true (pisah per warna): bagian dalam mengikuti warna tepi terdekat sampai sumbu tengah penampang, bukan pita
     * setebal [band]; bagian jadi tebal dengan bidang sambungan halus, tanpa kulit tipis dan anak tangga mendadak.
     */
    private val nearest: Boolean = false,
) {
    private val colors = requireNotNull(mesh.colors) { "Mesh tanpa warna" }
    private val tris = mesh.tris
    val toolCount = plan.count

    fun toolOfTri(t: Int): Int = plan.tool(colors.id(t))

    /** Segitiga hampir datar per layer: t ≥ 0 = menghadap atas, −(t+1) = menghadap bawah. */
    private val flat: Array<IntList?> = arrayOfNulls(tops.size)

    init {
        val n = tops.size
        for (t in 0 until mesh.triangleCount) {
            val b = t * 9
            val ux = tris[b + 3] - tris[b]; val uy = tris[b + 4] - tris[b + 1]; val uz = tris[b + 5] - tris[b + 2]
            val vx = tris[b + 6] - tris[b]; val vy = tris[b + 7] - tris[b + 1]; val vz = tris[b + 8] - tris[b + 2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-9f) continue
            val cz = nz / len
            if (abs(cz) < FLAT_NZ) continue
            val tmin = min(tris[b + 2], min(tris[b + 5], tris[b + 8])).toDouble()
            val tmax = max(tris[b + 2], max(tris[b + 5], tris[b + 8])).toDouble()
            val up = cz > 0
            val i0: Int
            val i1: Int
            if (up) {
                i0 = firstAtLeast(tops, tmin - topShell)
                i1 = lastBelow(bottoms, tmax)
            } else {
                i0 = firstAbove(tops, tmin)
                i1 = lastBelow(bottoms, tmax + bottomShell + 1e-9)
            }
            for (i in max(0, i0)..min(n - 1, i1)) {
                val list = flat[i] ?: IntList(16).also { flat[i] = it }
                list.add(if (up) t else -(t + 1))
            }
        }
    }

    /**
     * Area per alat untuk layer [i] dengan penampang [slice] dan hasil potong [cut].
     * Hasil: array sepanjang jumlah alat; area kosong untuk alat yang tidak dipakai di layer ini.
     */
    fun regions(i: Int, slice: Geometry, cut: ToolCut): Array<Geometry> = try {
        exactRegions(i, slice, cut)
    } catch (e: RuntimeException) {
        // Geometri warna yang rumit (tepi hampir berimpit) bisa ditolak JTS: layer ini memakai satu warna saja
        // daripada seluruh slicing gagal.
        fallbackLayers++
        Array(toolCount) { geo.empty }.also { it[layerDominant(cut, BooleanArray(toolCount) { true })] = slice }
    }

    /** Jumlah layer yang warnanya disederhanakan karena geometri warna gagal dihitung. */
    @Volatile
    var fallbackLayers = 0
        private set

    private fun unionAll(list: List<Geometry>): Geometry = when (list.size) {
        0 -> geo.empty
        1 -> list[0]
        else -> try {
            UnaryUnionOp.union(list)
        } catch (e: RuntimeException) {
            list.fold(geo.empty) { acc, g -> geo.union(acc, g) }
        }
    }

    private fun exactRegions(i: Int, slice: Geometry, cut: ToolCut): Array<Geometry> {
        val out = Array(toolCount) { geo.empty }
        if (slice.isEmpty) return out
        val present = BooleanArray(toolCount)
        if (cut.single >= 0) present[cut.single] = true
        cut.chains?.forEachIndexed { t, c -> if (c != null) present[t] = true }
        val footprints = arrayOfNulls<ArrayList<Geometry>>(toolCount)
        flat[i]?.let { list ->
            for (k in 0 until list.size) {
                val e = list[k]
                val up = e >= 0
                val t = if (up) e else -e - 1
                val lo = if (up) bottoms[i] else bottoms[i] - bottomShell
                val hi = if (up) tops[i] + topShell else tops[i]
                val poly = clipFootprint(t, lo, hi) ?: continue
                val tool = toolOfTri(t)
                (footprints[tool] ?: ArrayList<Geometry>().also { footprints[tool] = it }).add(poly)
                present[tool] = true
            }
        }
        val used = present.count { it }
        if (used <= 1) {
            out[present.indexOfFirst { it }.coerceAtLeast(0)] = slice
            return out
        }
        val parts = Array(toolCount) { ArrayList<Geometry>() }
        var claimed: Geometry = geo.empty
        fun claim(tool: Int, g: Geometry) {
            val r = geo.diff(g, claimed)
            if (r.isEmpty) return
            parts[tool] += r
            claimed = geo.union(claimed, r)
        }
        val islands = geo.polygons(slice)
        val dominant = dominantTools(islands, slice, cut, present)
        val fallback = layerDominant(cut, present)
        // 1. Atap/alas berwarna lain dari warna utama pulaunya (atap/alas berwarna utama tidak menimpa sisi yang dilukis).
        footprints.mapIndexedNotNull { tool, list ->
            list?.let {
                val mask = islands.filterIndexed { k, _ -> dominant[k] != tool }
                if (mask.isEmpty()) null else tool to geo.inter(unionAll(it), if (mask.size == islands.size) slice else unionAll(mask))
            }
        }
            .filter { !it.second.isEmpty }
            .sortedBy { it.second.area }
            .forEach { (tool, g) -> claim(tool, g) }
        val chains = cut.chains
        if (chains != null) {
            // 2. Tepi area yang dilukis (detail kecil lebih dulu).
            if (!nearest) chains.mapIndexedNotNull { tool, c -> c?.takeIf { it.open.isNotEmpty() }?.let { tool to it } }
                .sortedBy { it.second.length }
                .forEach { (tool, c) ->
                    val lines = geo.gf.createMultiLineString(c.open.map { geo.line(it) }.toTypedArray<LineString>())
                    claim(tool, geo.inter(BufferOp.bufferOp(lines, band, flatCap), slice))
                }
            // 3. Bagian tertutup (bagian kecil lebih dulu, mis. huruf timbul di atas alas).
            chains.mapIndexedNotNull { tool, c ->
                c?.takeIf { it.closed.isNotEmpty() }?.let { tool to geo.inter(PolygonBuilder.build(it.closed, geo.gf, 0.0), slice) }
            }
                .filter { !it.second.isEmpty }
                .sortedBy { it.second.area }
                .forEach { (tool, g) -> claim(tool, g) }
        }
        // 4. Sisa: warna tepi terdekat (pisah per warna) atau warna yang paling banyak membentuk tepi pulau.
        val rest = geo.diff(slice, claimed)
        val byNearest = nearest && chains != null && !rest.isEmpty && nearestFill(rest, slice, chains, parts)
        if (!byNearest) for (c in geo.polygons(rest)) {
            val k = islandOf(islands, c)
            parts[if (k >= 0) dominant[k] else fallback] += c
        }
        // 5. Area yang terlalu sempit untuk dinding sendiri digabung ke warna utama pulaunya (bukan dibuang jadi lubang).
        val merged = Array(toolCount) { ArrayList<Geometry>() }
        for (tool in 0 until toolCount) {
            if (parts[tool].isEmpty()) continue
            val g = unionAll(parts[tool])
            for (p in geo.polygons(g)) {
                val k = islandOf(islands, p)
                val home = if (k >= 0) dominant[k] else fallback
                val thin = home != tool && (p.area < MIN_AREA || BufferOp.bufferOp(p, -minWidth / 2).isEmpty)
                merged[if (thin) home else tool] += p
            }
        }
        for (tool in 0 until toolCount) {
            if (merged[tool].isEmpty()) continue
            val g = unionAll(merged[tool])
            out[tool] = geo.clean(g, minArea = 0.02)
        }
        return out
    }

    /**
     * Bagi [rest] menurut warna tepi model terdekat: diagram Voronoi titik-titik tepi berwarna (rapat [SITE_STEP]).
     * Batas dua warna tumbuh dari titik pertemuan warnanya di permukaan, tegak lurus ke dalam, sampai sumbu tengah
     * penampang. Titik terdekat di tepi selalu "terlihat" dari dalam penampang, jadi jarak lurus sudah benar walau
     * penampangnya cekung. False bila tidak bisa dihitung (pemanggil memakai warna utama pulau).
     */
    private fun nearestFill(rest: Geometry, slice: Geometry, chains: Array<ToolChains?>, parts: Array<ArrayList<Geometry>>): Boolean = try {
        val outline = IndexedFacetDistance(slice.boundary)
        val toolAt = HashMap<Coordinate, Int>()
        val sites = ArrayList<Coordinate>()
        // Jangkauan ke dalam tiap warna: busur warna di tepi hanya menjangkau sedalam ~lebar busurnya, jadi fitur kecil
        // (mata, kancing) tidak menjadi baji panjang sampai ke tengah model. Tepi tertutup satu warna tidak dibatasi.
        val reach = Array(toolCount) { ArrayList<Geometry>() }
        val unlimited = BooleanArray(toolCount)
        fun site(x: Double, y: Double, tool: Int, run: ArrayList<Coordinate>): Boolean {
            val c = Coordinate(x, y)
            if (outline.distance(geo.gf.createPoint(c)) > ON_OUTLINE) return false
            if (toolAt.putIfAbsent(c, tool) == null) sites += c
            run += c
            return true
        }
        fun polyline(xy: DoubleArray, closed: Boolean, tool: Int) {
            val n = xy.size / 2
            if (n < 2) return
            val run = ArrayList<Coordinate>()
            var all = true
            fun flush() {
                if (run.size >= 2) {
                    val chord = run.first().distance(run.last())
                    val depth = max(MIN_REACH, REACH * chord)
                    reach[tool] += geo.gf.createLineString(run.toTypedArray()).buffer(depth, 4)
                } else if (run.size == 1) {
                    reach[tool] += geo.gf.createPoint(run[0]).buffer(MIN_REACH, 4)
                }
                run.clear()
            }
            for (k in 0 until if (closed) n else n - 1) {
                val ax = xy[2 * k]; val ay = xy[2 * k + 1]
                val b = (k + 1) % n
                val bx = xy[2 * b]; val by = xy[2 * b + 1]
                val steps = max(1, ceil(hypot(bx - ax, by - ay) / SITE_STEP).toInt())
                for (q in 0 until steps) {
                    if (!site(ax + (bx - ax) * q / steps, ay + (by - ay) * q / steps, tool, run)) { all = false; flush() }
                }
            }
            if (!closed && !site(xy[2 * n - 2], xy[2 * n - 1], tool, run)) all = false
            if (closed && all) { unlimited[tool] = true; run.clear() } else flush()
        }
        for ((tool, c) in chains.withIndex()) {
            if (c == null) continue
            for (o in c.open) polyline(o, false, tool)
            for (r in c.closed) polyline(r.xy, true, tool)
        }
        val used = toolAt.values.toSortedSet()
        when {
            used.isEmpty() -> false
            used.size == 1 -> { parts[used.first()] += rest; true }
            else -> {
                val vb = VoronoiDiagramBuilder()
                vb.setSites(sites)
                vb.setTolerance(1e-7)
                vb.setClipEnvelope(Envelope(slice.envelopeInternal).apply { expandBy(1.0) })
                val diagram = vb.getDiagram(geo.gf)
                val cells = Array(toolCount) { ArrayList<Geometry>() }
                for (g in 0 until diagram.numGeometries) {
                    val cell = diagram.getGeometryN(g)
                    val tool = (cell.userData as? Coordinate)?.let { toolAt[it] } ?: continue
                    cells[tool] += cell
                }
                // Warna dengan sel terbanyak mengambil sisanya (satu gabungan lebih sedikit, tanpa celah antar sel).
                val biggest = used.maxBy { cells[it].size }
                var taken: Geometry = geo.empty
                // Sel Voronoi titik tepi meruncing ke dalam (sumbu tengah): baji setipis < 2×THIN dibuang dari isi,
                // kecuali yang menempel di permukaan (warna yang tampak tetap persis).
                val skin by lazy { slice.boundary.buffer(THIN, 4) }
                for (tool in used) {
                    if (tool == biggest || cells[tool].isEmpty()) continue
                    var g = geo.diff(geo.inter(unionAll(cells[tool]), rest), taken)
                    if (!unlimited[tool] && reach[tool].isNotEmpty()) g = geo.inter(g, unionAll(reach[tool]))
                    if (g.isEmpty) continue
                    val opened = g.buffer(-THIN, 4).buffer(THIN, 4)
                    g = geo.inter(g, geo.union(opened, geo.inter(g, skin)))
                    if (g.isEmpty) continue
                    parts[tool] += g
                    taken = geo.union(taken, g)
                }
                val left = geo.diff(rest, taken)
                if (!left.isEmpty) parts[biggest] += left
                true
            }
        }
    } catch (e: RuntimeException) {
        false
    }

    /**
     * Alat dengan tepi terpanjang per pulau (rantai terbuka & tertutup). Hanya ruas yang benar-benar di tepi penampang
     * [slice] yang dihitung: kontur bagian yang tertanam di dalam bagian lain (mis. huruf yang masuk ke pelat) bukan
     * permukaan luar, jadi tidak boleh membuat warnanya menjadi warna utama seluruh pelat.
     */
    private fun dominantTools(islands: List<Polygon>, slice: Geometry, cut: ToolCut, present: BooleanArray): IntArray {
        val fallback = layerDominant(cut, present)
        val out = IntArray(islands.size) { fallback }
        val chains = cut.chains ?: return out.also { if (cut.single >= 0) it.fill(cut.single) }
        val outline = IndexedFacetDistance(slice.boundary)
        val score = Array(islands.size) { DoubleArray(toolCount) }
        for ((tool, c) in chains.withIndex()) {
            if (c == null) continue
            for (o in c.open) addLength(islands, outline, score, tool, o, closed = false)
            for (r in c.closed) addLength(islands, outline, score, tool, r.xy, closed = true)
        }
        for (k in islands.indices) {
            var best = -1
            var bestLen = 0.0
            for (t in 0 until toolCount) if (score[k][t] > bestLen) { bestLen = score[k][t]; best = t }
            if (best >= 0) out[k] = best
        }
        return out
    }

    /** Tambahkan panjang ruas [xy] yang terletak di tepi penampang ([outline]) ke skor pulau tempatnya. */
    private fun addLength(islands: List<Polygon>, outline: IndexedFacetDistance, score: Array<DoubleArray>, tool: Int, xy: DoubleArray, closed: Boolean) {
        val n = xy.size / 2
        if (n < 2) return
        var island = -1
        val segs = if (closed) n else n - 1
        for (k in 0 until segs) {
            val j = (k + 1) % n
            val len = hypot(xy[2 * j] - xy[2 * k], xy[2 * j + 1] - xy[2 * k + 1])
            if (len <= 0.0) continue
            val mx = (xy[2 * k] + xy[2 * j]) / 2
            val my = (xy[2 * k + 1] + xy[2 * j + 1]) / 2
            val m = geo.gf.createPoint(Coordinate(mx, my))
            if (outline.distance(m) > ON_OUTLINE) continue
            if (island < 0) island = islandAt(islands, m)
            if (island < 0) return
            score[island][tool] += len
        }
    }

    private fun islandAt(islands: List<Polygon>, p: org.locationtech.jts.geom.Point): Int {
        var best = -1
        var bestD = ISLAND_TOLERANCE
        val x = p.x; val y = p.y
        for ((k, isl) in islands.withIndex()) {
            val env = isl.envelopeInternal
            if (x < env.minX - bestD || x > env.maxX + bestD || y < env.minY - bestD || y > env.maxY + bestD) continue
            val d = isl.distance(p)
            if (d <= bestD) { bestD = d; best = k }
        }
        return best
    }

    /** Alat dengan tepi terpanjang di seluruh layer (atau satu-satunya alat). */
    private fun layerDominant(cut: ToolCut, present: BooleanArray): Int {
        if (cut.single >= 0) return cut.single
        var best = present.indexOfFirst { it }.coerceAtLeast(0)
        var bestLen = -1.0
        cut.chains?.forEachIndexed { t, c -> if (c != null && c.length > bestLen) { bestLen = c.length; best = t } }
        return best
    }

    private fun islandOf(islands: List<Polygon>, g: Geometry): Int {
        if (islands.size == 1) return 0
        val pt = g.interiorPoint
        for ((k, isl) in islands.withIndex()) {
            if (!isl.envelopeInternal.covers(pt.coordinate)) continue
            if (isl.covers(pt)) return k
        }
        var best = -1
        var bestD = ISLAND_TOLERANCE
        for ((k, isl) in islands.withIndex()) {
            val d = isl.distance(pt)
            if (d <= bestD) { bestD = d; best = k }
        }
        return best
    }

    /** Proyeksi bagian segitiga [t] dengan z di [lo, hi] ke bidang XY; null bila kosong/terlalu kecil. */
    private fun clipFootprint(t: Int, lo: Double, hi: Double): Polygon? {
        val b = t * 9
        var pts = ArrayList<DoubleArray>(5)
        for (k in 0..2) pts += doubleArrayOf(tris[b + 3 * k].toDouble(), tris[b + 3 * k + 1].toDouble(), tris[b + 3 * k + 2].toDouble())
        pts = clip(pts, lo, keepAbove = true)
        if (pts.size < 3) return null
        pts = clip(pts, hi, keepAbove = false)
        if (pts.size < 3) return null
        var area = 0.0
        for (k in pts.indices) {
            val a = pts[k]; val c = pts[(k + 1) % pts.size]
            area += a[0] * c[1] - c[0] * a[1]
        }
        if (abs(area) / 2 < 1e-4) return null
        val cs = Array(pts.size + 1) { k -> val p = pts[k % pts.size]; Coordinate(p[0], p[1]) }
        return runCatching { geo.gf.createPolygon(cs) }.getOrNull()?.takeIf { it.isValid }
    }

    /** Sutherland–Hodgman terhadap bidang z = [c]; titik potong dihitung dari ujung yang diurutkan agar tetangga identik. */
    private fun clip(pts: List<DoubleArray>, c: Double, keepAbove: Boolean): ArrayList<DoubleArray> {
        val out = ArrayList<DoubleArray>(pts.size + 2)
        fun inside(p: DoubleArray) = if (keepAbove) p[2] >= c else p[2] <= c
        for (k in pts.indices) {
            val a = pts[k]
            val e = pts[(k + 1) % pts.size]
            val ai = inside(a); val ei = inside(e)
            if (ai) out += a
            if (ai != ei) {
                val swap = a[0] > e[0] || a[0] == e[0] && (a[1] > e[1] || a[1] == e[1] && a[2] > e[2])
                val p = if (swap) e else a
                val q = if (swap) a else e
                val f = (c - p[2]) / (q[2] - p[2])
                out += doubleArrayOf(p[0] + (q[0] - p[0]) * f, p[1] + (q[1] - p[1]) * f, c)
            }
        }
        return out
    }

    companion object {
        /** |normal z| minimum untuk permukaan "datar" (≈ 25° dari bidang datar). */
        const val FLAT_NZ = 0.9f
        private const val MIN_AREA = 0.3
        private const val ISLAND_TOLERANCE = 0.5
        /** Jarak titik tepi untuk diagram warna terdekat (mm). */
        private const val SITE_STEP = 0.4
        /** Titik rantai warna yang lebih jauh dari tepi penampang = permukaan dalam (objek bertumpuk), diabaikan. */
        private const val ON_OUTLINE = 0.05
        /** Separuh tebal isi warna tersempit (mm) saat bagian dalam mengikuti warna permukaan terdekat. */
        private const val THIN = 0.8
        /** Kedalaman isi warna dari busurnya di tepi: × panjang tali busur, paling sedikit [MIN_REACH] mm. */
        private const val REACH = 0.75
        private const val MIN_REACH = 2.0
        private val flatCap = BufferParameters().apply {
            endCapStyle = BufferParameters.CAP_FLAT
            joinStyle = BufferParameters.JOIN_ROUND
            quadrantSegments = 4
        }

        private fun firstAtLeast(a: DoubleArray, v: Double): Int {
            var lo = 0; var hi = a.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] >= v) hi = m else lo = m + 1 }
            return lo
        }

        private fun firstAbove(a: DoubleArray, v: Double): Int {
            var lo = 0; var hi = a.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] > v) hi = m else lo = m + 1 }
            return lo
        }

        /** Indeks terakhir dengan a[i] < v (−1 bila tidak ada). */
        private fun lastBelow(a: DoubleArray, v: Double): Int = firstAtLeast(a, v) - 1
    }
}

/**
 * Urutan alat tiap layer: mulai dengan alat yang sedang terpasang (bila dipakai) agar ganti filamen paling sedikit.
 * [tools]`[i]` = alat yang dipakai layer i (urut naik). Hasil: urutan per layer + jumlah ganti per layer.
 */
internal class ToolSchedule(tools: List<IntArray>, initial: Int) {
    val order: List<IntArray>
    val changes: IntArray
    val maxChanges: Int
    /** Layer terakhir (indeks model) yang berisi ganti filamen, −1 bila tidak ada. */
    val lastChangeLayer: Int

    init {
        var current = initial
        val orders = ArrayList<IntArray>(tools.size)
        val ch = IntArray(tools.size)
        for ((i, here) in tools.withIndex()) {
            val o = if (current in here) intArrayOf(current) + here.filter { it != current } else here.copyOf()
            orders += o
            var c = 0
            for (t in o) if (t != current) { c++; current = t }
            ch[i] = c
        }
        order = orders
        changes = ch
        maxChanges = ch.maxOrNull() ?: 0
        lastChangeLayer = ch.indexOfLast { it > 0 }
    }
}

/**
 * Prime tower: setiap ganti filamen membersihkan sisa warna lama di satu slot padat menara; slot yang tidak
 * dipakai di layer itu diisi jarang agar menara tetap tersambung. Layer pertama padat penuh + brim.
 */
internal class PrimeTower(
    val x0: Double,
    val y0: Double,
    val width: Double,
    val slotDepth: Double,
    val slots: Int,
    private val lineWidth: Double,
    /** Volume pembersihan (mm³) satu slot padat penuh. */
    val volume: Double = PRIME_VOLUME,
) {
    val depth get() = slotDepth * slots

    /** Titik tengah menara (perkiraan posisi nozzle setelah membersihkan). */
    fun center() = doubleArrayOf(x0 + width / 2, y0 + depth / 2)

    /** Kotak menara (+ brim) untuk pemeriksaan area & travel. */
    fun envelope(margin: Double = 0.0) = Envelope(x0 - margin, x0 + width + margin, y0 - margin, y0 + depth + margin)

    /**
     * Jalur satu kunjungan. [dense] = slot yang dipadatkan (purge), [sparse] = slot yang diisi jarang,
     * [perimeter] = keliling menara (sekali per layer), [first] = layer pertama (padat + brim).
     * [fill] = bagian slot padat yang dibersihkan (0..1): pembersihan lebih sedikit = garis lebih renggang.
     */
    fun visit(h: Double, dense: IntRange?, sparse: IntRange?, perimeter: Boolean, first: Boolean, tool: Int, fill: Double = 1.0): List<ExtrusionPath> {
        val w = lineWidth
        val sp = w - h * (1 - Math.PI / 4)
        val out = ArrayList<ExtrusionPath>()
        val ix0 = x0 + w; val ix1 = x0 + width - w
        fun slotLines(range: IntRange, pitch: Double, alongX: Boolean) {
            val ya = y0 + range.first * slotDepth + w
            val yb = y0 + (range.last + 1) * slotDepth - w
            if (yb <= ya) return
            val pts = DoubleList()
            if (alongX) {
                var y = ya + pitch / 2
                var forward = true
                while (y <= yb - pitch / 2 + 1e-6) {
                    if (forward) { pts.add(ix0); pts.add(y); pts.add(ix1); pts.add(y) } else { pts.add(ix1); pts.add(y); pts.add(ix0); pts.add(y) }
                    forward = !forward
                    y += pitch
                }
            } else {
                var x = ix0 + pitch / 2
                var forward = true
                while (x <= ix1 - pitch / 2 + 1e-6) {
                    if (forward) { pts.add(x); pts.add(ya); pts.add(x); pts.add(yb) } else { pts.add(x); pts.add(yb); pts.add(x); pts.add(ya) }
                    forward = !forward
                    x += pitch
                }
            }
            if (pts.size >= 4) out += ExtrusionPath(Feature.PRIME_TOWER, pts.toArray(), w, tool = tool)
        }
        if (first && perimeter) {
            for (k in BRIM_LOOPS downTo 1) out += ExtrusionPath(Feature.BRIM, rect(w / 2 - k * sp, w), w, tool = tool)
        }
        if (dense != null) {
            when {
                first || fill >= 0.999 -> slotLines(dense, sp, alongX = true)
                fill <= MIN_FILL -> slotLines(dense, SPARSE_PITCH, alongX = false)
                else -> slotLines(dense, (sp / fill).coerceAtMost(SPARSE_PITCH), alongX = true)
            }
        }
        if (sparse != null) {
            if (first) slotLines(sparse, sp, alongX = true) else slotLines(sparse, SPARSE_PITCH, alongX = false)
        }
        if (perimeter) out += ExtrusionPath(Feature.PRIME_TOWER, rect(w / 2, w), w, tool = tool)
        return out
    }

    /** Persegi tertutup [inset] mm ke dalam dari tepi menara (negatif = ke luar). */
    private fun rect(inset: Double, w: Double): DoubleArray {
        val a = x0 + inset; val b = y0 + inset; val c = x0 + width - inset; val d = y0 + depth - inset
        return doubleArrayOf(a, b, c, b, c, d, a, d, a, b + w * 0.2)
    }

    companion object {
        const val WIDTH = 35.0
        /** Volume pembersihan per ganti filamen (mm³), sama dengan profil K2 Creality Print. */
        const val PRIME_VOLUME = 45.0
        private const val SPARSE_PITCH = 3.0
        private const val MIN_FILL = 0.12
        private const val BRIM_LOOPS = 3
        /** Jarak menara dari model/skirt (mm). */
        const val GAP = 12.0

        /**
         * Letak menara di area kosong plat: kiri model (dekat posisi ganti filamen X0), lalu belakang, kanan, depan.
         * [model] = kotak semua jalur model (termasuk support, skirt & brim). null bila tidak ada tempat.
         */
        fun place(model: Envelope, layerHeight: Double, lineWidth: Double, slots: Int, volume: Double = PRIME_VOLUME): PrimeTower? {
            val sp = lineWidth - layerHeight * (1 - Math.PI / 4)
            val inner = WIDTH - 2 * lineWidth
            val raw = volume / (inner * layerHeight)
            val slotDepth = max(ceil(raw / sp) * sp + 2 * lineWidth, 3 * sp + 2 * lineWidth)
            val depth = slotDepth * slots
            val margin = 4.0 // brim menara
            val lo = 6.0 + margin
            val hiX = K2Pro.BUILD_X - 6.0 - margin
            val hiY = K2Pro.BUILD_Y - 6.0 - margin
            val cy = ((model.minY + model.maxY) / 2 - depth / 2).coerceIn(lo, hiY - depth)
            val cx = ((model.minX + model.maxX) / 2 - WIDTH / 2).coerceIn(lo, hiX - WIDTH)
            val candidates = listOf(
                doubleArrayOf(model.minX - GAP - WIDTH, cy),
                doubleArrayOf(cx, model.maxY + GAP),
                doubleArrayOf(model.maxX + GAP, cy),
                doubleArrayOf(cx, model.minY - GAP - depth),
            )
            for (c in candidates) {
                val x = c[0]; val y = c[1]
                if (x < lo || y < lo || x + WIDTH > hiX || y + depth > hiY) continue
                val env = Envelope(x - margin, x + WIDTH + margin, y - margin, y + depth + margin)
                if (env.intersects(model)) continue
                return PrimeTower(x, y, WIDTH, slotDepth, slots, lineWidth, volume)
            }
            return null
        }
    }
}

/**
 * Pembagian sisa warna lama per ganti filamen antara prime tower dan saluran belakang printer.
 * [pair] = indeks pasangan (alat lama × jumlah alat + alat baru) tiap ganti, [short] = volume (mm³) yang masih
 * harus dibersihkan setelah buang ke infill. Saluran hanya bisa diatur per pasangan warna (`flush_volumes_matrix`
 * dibaca firmware sekali), sedangkan menara bisa berbeda tiap ganti tetapi mencetak slot jarang di setiap layer.
 */
internal class FlushPlan(private val pair: IntArray, private val short: DoubleArray, private val pairs: Int) {
    init { require(pair.size == short.size) }

    val isEmpty get() = pair.isEmpty()

    /** Tambahan buangan saluran per pasangan bila slot menara menampung [towerVolume] mm³. */
    fun chuteExtra(towerVolume: Double): DoubleArray {
        val out = DoubleArray(pairs)
        for (e in pair.indices) out[pair[e]] = max(out[pair[e]], short[e] - towerVolume)
        return out
    }

    /**
     * Volume slot menara (mm³) dengan perkiraan buangan total terkecil: saluran + isi menara + slot jarang
     * [towerLayers] layer setinggi [h] dengan [slots] slot. Hasil di antara [minVolume] dan [maxVolume].
     */
    fun towerVolume(towerLayers: Int, slots: Int, h: Double, lineWidth: Double, minVolume: Double, maxVolume: Double): Double {
        if (isEmpty) return minVolume
        val sorted = short.copyOf().also { it.sort() }
        val candidates = (0..CANDIDATES).map { sorted[((sorted.size - 1) * it) / CANDIDATES].coerceIn(minVolume, maxVolume) }.distinct()
        val sp = lineWidth - h * (1 - Math.PI / 4)
        val inner = PrimeTower.WIDTH - 2 * lineWidth
        return candidates.minBy { v -> waste(v) + towerLayers * overhead(v, slots, h, sp, inner) }
    }

    /** Buangan saluran + isi menara (tanpa slot jarang) untuk slot [towerVolume]. */
    fun waste(towerVolume: Double): Double {
        val extra = chuteExtra(towerVolume)
        var sum = 0.0
        for (e in pair.indices) sum += max(extra[pair[e]], short[e])
        return sum
    }

    private fun overhead(v: Double, slots: Int, h: Double, sp: Double, inner: Double): Double {
        val depth = v / (inner * h)
        val sparse = slots * (inner / SPARSE_PITCH) * depth * sp * h
        val perimeter = 2 * (PrimeTower.WIDTH + slots * depth) * sp * h
        return sparse + perimeter
    }

    private companion object {
        const val CANDIDATES = 16
        const val SPARSE_PITCH = 3.0
    }
}
