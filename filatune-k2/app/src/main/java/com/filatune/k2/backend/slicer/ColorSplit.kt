package com.filatune.k2.backend.slicer

import org.locationtech.jts.algorithm.construct.MaximumInscribedCircle
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.prep.PreparedGeometry
import org.locationtech.jts.geom.prep.PreparedGeometryFactory
import org.locationtech.jts.operation.union.UnaryUnionOp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Cara menyambung bagian warna yang dicetak terpisah. */
enum class SplitJoint(val label: String, val detail: String) {
    PUZZLE(
        "Puzzle pasak",
        "Pasak & lubang presisi dibuat otomatis di bidang sambungan. Bagian tinggal ditekan lalu dilem, dan posisinya pasti pas.",
    ),
    FLAT("Rata (lem saja)", "Tanpa pasak: bidang sambungan dibiarkan rata dan cukup dilem."),
}

/** Opsi pisah per warna: setiap warna dicetak sendiri (satu filamen, tanpa purge) lalu dirakit. */
data class SplitOptions(
    val enabled: Boolean = false,
    val joint: SplitJoint = SplitJoint.PUZZLE,
    /** Diameter pasak (mm); lebar kunci samping sama. */
    val pegDiameter: Double = 5.0,
    /** Panjang pasak yang masuk ke bagian pasangannya (mm). */
    val pegDepth: Double = 4.0,
    /** Celah per sisi antara pasak dan lubang (mm). */
    val clearance: Double = 0.15,
    /** Tebal minimal bagian warna yang dilukis di permukaan model (mm). */
    val shell: Double = 2.0,
    /** Permukaan luar bagian ditarik ke permukaan model asli (tanpa tangga per layer). */
    val smooth: Boolean = true,
    /** Tata letak cetak otomatis: tiap bagian direbahkan ke posisi dengan support paling sedikit. */
    val autoLayout: Boolean = true,
) {
    fun normalized() = copy(
        pegDiameter = pegDiameter.coerceIn(MIN_PEG, MAX_PEG),
        pegDepth = pegDepth.coerceIn(MIN_DEPTH, MAX_DEPTH),
        clearance = clearance.coerceIn(0.0, MAX_CLEARANCE),
        shell = shell.coerceIn(MIN_SHELL, MAX_SHELL),
    )

    companion object {
        const val MIN_PEG = 2.0
        const val MAX_PEG = 10.0
        const val MIN_DEPTH = 2.0
        const val MAX_DEPTH = 10.0
        const val MAX_CLEARANCE = 0.5
        const val MIN_SHELL = 1.0
        const val MAX_SHELL = 6.0
    }
}

/** Satu bagian warna: dicetak sendiri dengan filamen alat [tool]. */
class SplitPart(
    val tool: Int,
    /** Segitiga di posisi aslinya di plat (mm). */
    val tris: FloatArray,
    /** Volume (mm³). */
    val volume: Double,
    /** Pasak/kunci yang menonjol dari bagian ini. */
    val pegs: Int,
    /** Lubang/kantong untuk pasak bagian lain. */
    val sockets: Int,
    /** minX, minY, minZ, maxX, maxY, maxZ. */
    val bounds: FloatArray,
    /** Posisi rebah dengan luas overhang terkecil (tata letak cetak otomatis). */
    val best: Orientation = Orientation.NONE,
    /** Luas overhang (mm², perlu support) pada [best] dan pada posisi aslinya. */
    val overhang: Double = 0.0,
    val overhangUpright: Double = 0.0,
    /** Jalan masuk ke rakitan; null = alas (dirakit pertama). */
    val entry: SplitEntry? = null,
)

/** Satu sambungan: [peg] = bagian yang membawa pasak, [socket] = bagian yang berlubang. */
class SplitJointInfo(val peg: Int, val socket: Int, val x: Double, val y: Double, val z: Double, val side: Boolean)

/** Ringkasan sambungan antar dua bagian yang bersentuhan. */
class SplitPair(val a: Int, val b: Int, val pegs: Int, val keys: Int)

class SplitResult(
    val parts: List<SplitPart>,
    val joints: List<SplitJointInfo>,
    /** Pasangan bagian yang bersentuhan; pasangan tanpa pasak dan kunci cukup dilem rata. */
    val pairs: List<SplitPair>,
    val layerHeight: Double,
    /** Layer yang warnanya disederhanakan karena geometri warna terlalu rumit. */
    val fallbackLayers: Int,
    /** Alat bagian alas (dirakit pertama); −1 = tidak diketahui. */
    val baseTool: Int = -1,
)

/**
 * Memisah model multi-warna menjadi bagian per filamen yang dicetak terpisah (tanpa ganti filamen, tanpa purge).
 *
 * Bagian dihitung per layer dengan aturan warna yang sama seperti slicing multi-warna, dengan warna yang dilukis
 * dibuat setebal [SplitOptions.shell]. Sambungan puzzle dibuat otomatis:
 * - **pasak tegak**, dari bagian bawah ke bagian di atasnya, untuk bidang sambungan yang (hampir) datar;
 * - **kunci samping berprofil wajik** (overhang 45°, tanpa support) untuk bidang sambungan tegak.
 * Lubang/kantong dibuat lebih besar sebesar celah per sisi, dan ujung pasak diberi chamfer agar mudah masuk.
 */
object ColorSplit {
    fun compute(
        mesh: Mesh,
        plan: ToolPlan,
        o: SplitOptions,
        layerHeight: Double,
        firstLayer: Double,
        lineWidth: Double,
        cancelled: () -> Boolean = { false },
        progress: (Float) -> Unit = {},
    ): SplitResult? {
        val opt = o.normalized()
        val b = mesh.bounds
        val tl = DoubleList(); val bl = DoubleList()
        var z = b.minZ + firstLayer
        bl.add(b.minZ); tl.add(z)
        while (z + layerHeight * 0.5 < b.maxZ - 1e-6) {
            bl.add(z)
            z += layerHeight
            tl.add(z)
        }
        val n = tl.size
        val tops = DoubleArray(n) { tl[it] }
        val bottoms = DoubleArray(n) { bl[it] }
        val geo = Geo()
        val toolCount = plan.count
        val cr = ColorRegions(
            mesh, plan, geo, tops, bottoms,
            topShell = opt.shell, bottomShell = opt.shell, band = opt.shell, minWidth = lineWidth, nearest = true,
        )
        val ms = MeshSlicer(mesh)
        val regions = Array(toolCount) { Array(n) { geo.empty } }
        val outlines = arrayOfNulls<Geometry>(n)
        val slices = arrayOfNulls<Geometry>(n)
        val cuts = arrayOfNulls<ToolCut>(n)
        for (i in 0 until n) {
            if (cancelled()) return null
            val cut = ms.sliceTools((bottoms[i] + tops[i]) / 2, cr::toolOfTri, toolCount)
            val slice = geo.clean(PolygonBuilder.build(cut.all, geo.gf, 0.01), minArea = 0.05)
            if (!slice.isEmpty) {
                outlines[i] = slice.boundary
                slices[i] = slice
                cuts[i] = cut.compact(0.01)
            }
            progress(0.15f * (i + 1) / n)
        }
        // Warna bagian dalam dari jarak 3D ke permukaan tiap warna (bidang sambungan halus antar layer).
        val field = runCatching {
            ColorField.build(mesh, cr::toolOfTri, toolCount, FIELD_CELL, slices, cuts, bottoms, tops, geo, cancelled)
        }.getOrNull()
        if (cancelled()) return null
        for (i in 0 until n) {
            if (cancelled()) return null
            val slice = slices[i] ?: continue
            val cut = cuts[i] ?: continue
            val areas = field?.let { f -> runCatching { f.regions(i, (bottoms[i] + tops[i]) / 2, slice, geo) }.getOrNull() }
                ?: cr.regions(i, slice, cut)
            for (t in 0 until toolCount) regions[t][i] = areas[t]
            progress(0.2f + 0.15f * (i + 1) / n)
        }

        // Jalan masuk: tiap keping bisa dimasukkan lurus ke rakitan bagian yang lebih besar.
        val assembly = SplitEntries(geo, regions, tops, bottoms, b, cancelled)
        if (!assembly.run { p -> progress(0.35f + 0.1f * p) }) return null
        val joiner = Joiner(geo, regions, tops, bottoms, opt, lineWidth, assembly, cancelled)
        if (opt.joint == SplitJoint.PUZZLE) {
            if (!joiner.run { p -> progress(0.45f + 0.15f * p) }) return null
        } else {
            joiner.findContacts()
        }
        progress(0.6f)
        val entries = assembly.entries()
        // Celah di bidang sambungan (setengah per bagian): bagian hasil cetak tidak saling menabrak saat dirakit.
        if (!applyGap(geo, regions, opt.clearance / 2, cancelled)) return null
        val parts = ArrayList<SplitPart>()
        val skin = if (opt.smooth) Skin(geo, ms, outlines, tops, bottoms) else null
        val used = (0 until toolCount).filter { t -> regions[t].any { !it.isEmpty } }
        for ((k, t) in used.withIndex()) {
            if (cancelled()) return null
            val layers = regions[t].map { geo.clean(it, minArea = 0.05, tol = 0.02) }
            var volume = 0.0
            for (i in 0 until n) volume += layers[i].area * (tops[i] - bottoms[i])
            if (volume < 1.0) continue
            val stacked = FlexiExport.stack(geo, layers, bottoms, tops, cancelled, delaunay = skin != null) ?: return null
            if (stacked.isEmpty()) continue
            val tris = skin?.smooth(stacked, layers, cancelled) ?: stacked
            if (cancelled()) return null
            val upright = overhangArea(tris, Orientation.NONE)
            val (best, area) = bestOrientation(tris, upright)
            val entry = entries.firstOrNull { it.tool == t }
            parts += SplitPart(t, tris, volume, joiner.pegsOf[t], joiner.socketsOf[t], boundsOf(tris), best, area, upright, entry)
            progress(0.6f + 0.4f * (k + 1) / used.size)
        }
        if (parts.isEmpty()) return null
        return SplitResult(parts, joiner.joints, joiner.pairs(), layerHeight, cr.fallbackLayers, assembly.baseTool)
    }

    /**
     * Kurangi tiap bagian sejauh [gap] dari bagian lain di layer yang sama (bidang sambungan saja; permukaan luar
     * model tidak berubah). Lubang pasak sudah bercelah sendiri yang lebih besar, jadi pasak tidak ikut berubah.
     */
    private fun applyGap(geo: Geo, r: Array<Array<Geometry>>, gap: Double, cancelled: () -> Boolean): Boolean {
        if (gap < 1e-4) return true
        val tools = r.size
        val n = r.firstOrNull()?.size ?: 0
        for (i in 0 until n) {
            if (cancelled()) return false
            val present = (0 until tools).filter { !r[it][i].isEmpty }
            if (present.size < 2) continue
            val before = present.associateWith { r[it][i] }
            for (t in present) {
                val others = present.filter { it != t }.map { before.getValue(it) }
                val near = runCatching { UnaryUnionOp.union(others).buffer(gap, 4) }.getOrNull() ?: continue
                r[t][i] = geo.diff(before.getValue(t), near)
            }
        }
        return true
    }

    /** Sudut overhang yang masih tercetak tanpa support (dari tegak). */
    private const val OVERHANG_DEG = 50.0
    /** Sel kisi medan warna 3D paling halus (mm). */
    private const val FIELD_CELL = 0.4

    /** Alas paling sempit (bagian dari alas terluas di antara posisi lurus) yang masih dianggap rebah datar. */
    private const val MIN_BASE_SHARE = 0.35

    /** Luas overhang (mm², perlu support) setelah diputar [o] dan diletakkan di plat. */
    fun overhangArea(tris: FloatArray, o: Orientation): Double = poseStats(tris, o)[0]

    /**
     * [overhang, alas]: luas permukaan menghadap ke bawah yang lebih landai dari [OVERHANG_DEG] (perlu support;
     * bidang yang menempel di plat tidak dihitung) dan luas bidang yang menempel di plat (kestabilan & daya rekat).
     */
    private fun poseStats(tris: FloatArray, o: Orientation): DoubleArray {
        val m = o.matrix
        var minZ = Double.MAX_VALUE
        var k = 0
        while (k < tris.size) {
            val z = m[6] * tris[k] + m[7] * tris[k + 1] + m[8] * tris[k + 2]
            if (z < minZ) minZ = z
            k += 3
        }
        val limit = -kotlin.math.sin(Math.toRadians(90.0 - OVERHANG_DEG))
        val onPlate = minZ + 0.3
        var area = 0.0
        var base = 0.0
        val p = DoubleArray(9)
        k = 0
        while (k < tris.size) {
            for (v in 0..2) {
                val x = tris[k + 3 * v].toDouble(); val y = tris[k + 3 * v + 1].toDouble(); val z = tris[k + 3 * v + 2].toDouble()
                p[3 * v] = m[0] * x + m[1] * y + m[2] * z
                p[3 * v + 1] = m[3] * x + m[4] * y + m[5] * z
                p[3 * v + 2] = m[6] * x + m[7] * y + m[8] * z
            }
            k += 9
            val ux = p[3] - p[0]; val uy = p[4] - p[1]; val uz = p[5] - p[2]
            val vx = p[6] - p[0]; val vy = p[7] - p[1]; val vz = p[8] - p[2]
            val cx = uy * vz - uz * vy; val cy = uz * vx - ux * vz; val cz = ux * vy - uy * vx
            val len = sqrt(cx * cx + cy * cy + cz * cz)
            if (len < 1e-12) continue
            if (p[2] < onPlate && p[5] < onPlate && p[8] < onPlate) {
                if (cz / len < -0.99) base += len / 2
                continue
            }
            if (cz / len < limit) area += len / 2
        }
        return doubleArrayOf(area, base)
    }

    /**
     * Posisi cetak dengan support paling sedikit, selalu rebah lurus di plat (putaran kelipatan 90°, tidak miring).
     * Kandidat: 6 sisi kotak (tegak, terbalik, 4 rebah). Posisi yang bidang alasnya jauh lebih sempit daripada alas
     * terluas (berdiri di ujung atau tepi) dibuang dulu; dari sisanya yang support-nya hampir sama, dipilih alas
     * paling luas, lalu yang paling rendah; posisi asli dipertahankan bila sama baiknya.
     */
    fun bestOrientation(tris: FloatArray, upright: Double = overhangArea(tris, Orientation.NONE)): Pair<Orientation, Double> {
        val candidates = linkedSetOf(
            Orientation.NONE,
            Orientation(180.0, 0.0, 0.0), Orientation(90.0, 0.0, 0.0), Orientation(-90.0, 0.0, 0.0),
            Orientation(0.0, 90.0, 0.0), Orientation(0.0, -90.0, 0.0),
        )
        val bounds = boundsOf(tris)
        class Pose(val o: Orientation, val overhang: Double, val base: Double, val height: Double)
        val all = candidates.map { o ->
            val st = if (o.isNone) doubleArrayOf(upright, poseStats(tris, o)[1]) else poseStats(tris, o)
            Pose(o, st[0], st[1], heightOf(bounds, o))
        }
        val flattest = all.maxOf { it.base }
        val poses = all.filter { it.base >= flattest * MIN_BASE_SHARE }
        val least = poses.minOf { it.overhang }
        val fine = poses.filter { it.overhang <= least + max(10.0, 0.1 * upright) }
        val widest = fine.maxOf { it.base }
        val stable = fine.filter { it.base >= widest * 0.8 - 1.0 }
        val pick = stable.firstOrNull { it.o.isNone } ?: stable.minBy { it.height }
        return pick.o to pick.overhang
    }

    private fun heightOf(b: FloatArray, o: Orientation): Double {
        val m = o.matrix
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        for (cx in 0..1) for (cy in 0..1) for (cz in 0..1) {
            val x = b[cx * 3].toDouble(); val y = b[1 + cy * 3].toDouble(); val z = b[2 + cz * 3].toDouble()
            val zz = m[6] * x + m[7] * y + m[8] * z
            lo = min(lo, zz); hi = max(hi, zz)
        }
        return hi - lo
    }

    /**
     * Penghalus permukaan: bagian dibangun per layer (dinding tegak + anak tangga). Titik yang berada di permukaan
     * luar model ditarik ke kontur model asli tepat di tinggi titik itu, sehingga dinding mengikuti kemiringan
     * aslinya dan anak tangga menyusut menjadi nol. Titik di bidang sambungan, pasak & lubang tidak diubah.
     * Irisan di tengah layer tetap sama, jadi hasil slicing posisi tegak tidak berubah.
     */
    private class Skin(
        private val geo: Geo,
        private val ms: MeshSlicer,
        private val outlines: Array<Geometry?>,
        tops: DoubleArray,
        bottoms: DoubleArray,
    ) {
        private val n = tops.size
        private val levels = FloatArray(n + 1) { k -> (if (k < n) bottoms[k] else tops[n - 1]).toFloat() }
        private val levelsD = DoubleArray(n + 1) { k -> if (k < n) bottoms[k] else tops[n - 1] }
        private val maxMove = TREAD / 2
        private val outlineIndex = arrayOfNulls<org.locationtech.jts.operation.distance.IndexedFacetDistance>(n)
        private val contour = HashMap<Int, org.locationtech.jts.operation.distance.IndexedFacetDistance?>()

        private fun outline(i: Int) = outlines[i]?.let { g ->
            outlineIndex[i] ?: org.locationtech.jts.operation.distance.IndexedFacetDistance(g).also { outlineIndex[i] = it }
        }

        /** Kontur model asli sedikit di bawah (side = 0) atau di atas (side = 1) batas layer ke-[k]. */
        private fun contourAt(k: Int, side: Int) = contour.getOrPut(k * 2 + side) {
            val z = levelsD[k] + if (side == 0) -EPS else EPS
            val rings = ms.slice(z)
            if (rings.isEmpty()) null else {
                val lines = rings.mapNotNull { r ->
                    if (r.xy.size < 4) null else {
                        val cs = Array(r.xy.size / 2 + 1) { j -> val q = (j % (r.xy.size / 2)) * 2; Coordinate(r.xy[q], r.xy[q + 1]) }
                        geo.gf.createLineString(cs)
                    }
                }
                if (lines.isEmpty()) null else org.locationtech.jts.operation.distance.IndexedFacetDistance(geo.gf.createMultiLineString(lines.toTypedArray()))
            }
        }

        private fun level(z: Float): Int {
            var lo = 0; var hi = n
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val v = levels[mid]
                if (abs(v - z) < 1e-4f) return mid
                if (v < z) lo = mid + 1 else hi = mid - 1
            }
            return -1
        }

        private fun project(k: Int, side: Int, p: Geometry): Coordinate? {
            val idx = contourAt(k, side) ?: return null
            val pts = idx.nearestPoints(p) ?: return null
            val q = pts[0]
            val c = p.coordinate
            return if (hypot(q.x - c.x, q.y - c.y) <= maxMove) q else null
        }

        /** Bagian yang sedang dihaluskan: penampang per layer dan indeks tepinya (dibuat saat dibutuhkan). */
        private var part: List<Geometry> = emptyList()
        private val partEdge = HashMap<Int, org.locationtech.jts.operation.distance.IndexedFacetDistance?>()

        private fun edge(i: Int) = partEdge.getOrPut(i) {
            part.getOrNull(i)?.takeIf { !it.isEmpty }?.let { org.locationtech.jts.operation.distance.IndexedFacetDistance(it.boundary) }
        }

        /**
         * Geser titik kulit luar; semua segitiga dipertahankan (mesh tetap tertutup rapat). Anak tangga yang
         * ditriangulasi Delaunay menyusut menjadi irisan setipis-tipisnya di permukaan, tanpa lipatan melintang.
         * Bidang sambungan ([layers] = penampang bagian ini) dihaluskan dengan cara yang sama: titik di batas layer
         * digeser ke tengah antara tepi sambungan layer bawah dan atasnya, jadi bidang miring tidak bertangga. Dua
         * bagian yang bersentuhan memakai tepi sambungan yang sama (berjarak celah), jadi tetap pas satu sama lain.
         */
        fun smooth(tris: FloatArray, layers: List<Geometry>, cancelled: () -> Boolean): FloatArray? {
            part = layers
            partEdge.clear()
            val cache = HashMap<Long, Moved>()
            val out = tris.copyOf()
            var k = 0
            var count = 0
            while (k < tris.size) {
                if ((++count and 0xFFFF) == 0 && cancelled()) return null
                val x = tris[k]; val y = tris[k + 1]; val z = tris[k + 2]
                val key = (java.lang.Float.floatToIntBits(x).toLong() shl 32) xor
                    (java.lang.Float.floatToIntBits(y).toLong() * 31L) xor java.lang.Float.floatToIntBits(z).toLong()
                var m = cache[key]
                if (m == null || m.x != x || m.y != y || m.z != z) {
                    m = target(x, y, z)
                    cache[key] = m
                }
                out[k] = m.nx
                out[k + 1] = m.ny
                k += 3
            }
            return out
        }

        private class Moved(val x: Float, val y: Float, val z: Float, val nx: Float, val ny: Float)

        private fun target(x: Float, y: Float, z: Float): Moved {
            val lv = level(z)
            if (lv < 0) return Moved(x, y, z, x, y)
            val p = geo.gf.createPoint(Coordinate(x.toDouble(), y.toDouble()))
            val onBelow = lv - 1 >= 0 && outline(lv - 1)?.isWithinDistance(p, ON_SKIN) == true
            val onAbove = lv < n && outline(lv)?.isWithinDistance(p, ON_SKIN) == true
            if (!onBelow && !onAbove) return joint(lv, p, z) ?: Moved(x, y, z, x, y)
            val a = if (onBelow) project(lv, 0, p) else null
            val b = if (onAbove) project(lv, 1, p) else null
            val q = when {
                a != null && b != null -> Coordinate((a.x + b.x) / 2, (a.y + b.y) / 2)
                else -> a ?: b
            } ?: return Moved(x, y, z, x, y)
            return Moved(x, y, z, q.x.toFloat(), q.y.toFloat())
        }

        /** Titik di bidang sambungan pada batas layer [lv]: ke tengah antara tepi bagian di layer bawah & atasnya. */
        private fun joint(lv: Int, p: Geometry, z: Float): Moved? {
            val c = p.coordinate
            val onLow = lv - 1 >= 0 && edge(lv - 1)?.isWithinDistance(p, ON_SKIN) == true
            val onHigh = lv < n && edge(lv)?.isWithinDistance(p, ON_SKIN) == true
            if (onLow == onHigh) return null
            val other = if (onLow) lv else lv - 1
            val idx = edge(other) ?: return null
            val q = idx.nearestPoints(p)?.get(0) ?: return null
            val d = hypot(q.x - c.x, q.y - c.y)
            if (d < 1e-6 || d > TREAD) return null
            // Titik terdekat di permukaan luar model = ujung bidang sambungan; jangan ditarik keluar ke kulit.
            if (outline(other)?.isWithinDistance(geo.gf.createPoint(q), ON_SKIN) == true) return null
            return Moved(c.x.toFloat(), c.y.toFloat(), z, ((c.x + q.x) / 2).toFloat(), ((c.y + q.y) / 2).toFloat())
        }

        private companion object {
            const val EPS = 0.002
            const val ON_SKIN = 0.03
            /**
             * Lebar anak tangga terlebar yang dihaluskan (kemiringan sampai ±80° dari tegak pada layer 0,2 mm).
             * Lebih kecil dari jarak pasak ke tepi bagian (celah + dinding ≥ 1,2 mm) agar bidang sambungan utuh.
             */
            const val TREAD = 1.15
        }
    }

    internal fun boundsOf(tris: FloatArray): FloatArray {
        val out = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var k = 0
        while (k < tris.size) {
            for (a in 0..2) {
                out[a] = min(out[a], tris[k + a])
                out[a + 3] = max(out[a + 3], tris[k + a])
            }
            k += 3
        }
        return out
    }

    /** Pasak tegak: lingkaran r di layer [start]..[pegTop] milik [peg], lubang r+celah di [start]..[holeTop] milik [socket]. */
    private class Peg(val peg: Int, val socket: Int, val x: Double, val y: Double, val start: Int, val pegTop: Int, val holeTop: Int)

    /** Kunci samping wajik di titik ([x],[y]) arah normal ([nx],[ny]) dari [peg] ke [socket], tengahnya di layer [mid]. */
    private class Key(
        val peg: Int, val socket: Int, val x: Double, val y: Double, val nx: Double, val ny: Double, val mid: Int,
        /** Arah lepas bagian yang dirakit belakangan. */
        val dir: EntryDir,
    )

    private class Joiner(
        private val geo: Geo,
        private val r: Array<Array<Geometry>>,
        private val tops: DoubleArray,
        private val bottoms: DoubleArray,
        private val o: SplitOptions,
        lineWidth: Double,
        /** Urutan rakit keping: sambungan harus searah gerak lepas keping yang dirakit belakangan. */
        private val assembly: SplitEntries,
        private val cancelled: () -> Boolean,
    ) {
        private val n = tops.size
        private val toolCount = r.size
        private val h = (tops.last() - bottoms.last()).takeIf { it > 1e-6 } ?: (tops[0] - bottoms[0])
        private val rad = o.pegDiameter / 2
        private val c = o.clearance
        private val wall = max(1.2, 2.5 * lineWidth)
        private val sq2 = sqrt(2.0)
        private val pf = PreparedGeometryFactory()
        private val prepared = HashMap<Int, PreparedGeometry>()
        val pegsOf = IntArray(toolCount)
        val socketsOf = IntArray(toolCount)
        val joints = ArrayList<SplitJointInfo>()
        private val pegCount = HashMap<Long, Int>()
        private val keyCount = HashMap<Long, Int>()
        private val touching = HashSet<Long>()
        /** Daerah terlarang sambungan yang sudah dipakai: x0, y0, x1, y1, layer0, layer1. */
        private val keepOut = ArrayList<DoubleArray>()

        private fun pairKey(a: Int, b: Int) = min(a, b).toLong() * 1000 + max(a, b)

        /** Pasak [p]: bagian bawah di layer start−1, bagian atas di layer holeTop; lepas tegak. */
        private fun pegMotion(p: Peg) =
            assembly.joint(p.peg, p.start - 1, p.x, p.y, p.socket, p.holeTop, p.x, p.y, EntryDir.UP)

        fun pairs(): List<SplitPair> = touching.sorted().map { k ->
            SplitPair((k / 1000).toInt(), (k % 1000).toInt(), pegCount[k] ?: 0, keyCount[k] ?: 0)
        }

        private fun prep(t: Int, i: Int): PreparedGeometry = prepared.getOrPut(t * n + i) { pf.create(r[t][i]) }

        private fun circle(x: Double, y: Double, radius: Double): Geometry =
            geo.gf.createPoint(Coordinate(x, y)).buffer(radius, 8)

        /** Persegi panjang di titik (x, y) sepanjang normal (nx, ny) dari [from] sampai [to], lebar 2·[half]. */
        private fun rect(x: Double, y: Double, nx: Double, ny: Double, from: Double, to: Double, half: Double): Geometry {
            val tx = -ny; val ty = nx
            fun p(a: Double, s: Double) = Coordinate(x + nx * a + tx * s, y + ny * a + ty * s)
            val cs = arrayOf(p(from, -half), p(to, -half), p(to, half), p(from, half), p(from, -half))
            return geo.gf.createPolygon(cs)
        }

        /**
         * [g] berada di alat [t] layer [i]. Batas tiap warna disederhanakan sendiri-sendiri, jadi di antara dua warna
         * bisa ada celah/tumpang setipis ribuan milimeter: sisa di luar warna seluas [SLIVER] masih dianggap di dalam.
         */
        private fun contains(t: Int, i: Int, g: Geometry): Boolean {
            if (g.isEmpty || r[t][i].isEmpty) return false
            val p = prep(t, i)
            if (p.contains(g)) return true
            if (!p.intersects(g)) return false
            return g.area - geo.inter(g, r[t][i]).area < SLIVER
        }

        /** Bagian [g] di luar alat [t] seluruhnya berada di alat [u] (sambungan tidak menembus warna lain/udara). */
        private fun withinPair(t: Int, u: Int, i: Int, g: Geometry): Boolean {
            val rest = if (r[t][i].isEmpty) g else geo.diff(g, r[t][i])
            return rest.isEmpty || rest.area < SLIVER || contains(u, i, rest)
        }

        private fun free(x0: Double, y0: Double, x1: Double, y1: Double, l0: Int, l1: Int): Boolean = keepOut.none { k ->
            x0 < k[2] && x1 > k[0] && y0 < k[3] && y1 > k[1] && l0 <= k[5] && l1 >= k[4]
        }

        /** Catat pasangan yang bersentuhan (tanpa membuat sambungan). */
        fun findContacts() {
            for (t in 0 until toolCount) for (u in t + 1 until toolCount) {
                if (vertical(t, u) != null || vertical(u, t) != null || sideContact(t, u)) touching += pairKey(t, u)
            }
        }

        private fun sideContact(t: Int, u: Int): Boolean = (0 until n).any { i ->
            val a = r[t][i]; val bb = r[u][i]
            !a.isEmpty && !bb.isEmpty && a.envelopeInternal.intersects(bb.envelopeInternal) &&
                geo.inter(a.boundary, bb.buffer(0.05)).length > 1.0
        }

        /** Gabungan bidang sentuh "t di bawah, u di atas" yang diproyeksikan ke plat; null = tidak bersentuhan. */
        private fun vertical(t: Int, u: Int): Geometry? {
            val parts = ArrayList<Geometry>()
            for (i in 0 until n - 1) {
                val a = r[t][i]; val bb = r[u][i + 1]
                if (a.isEmpty || bb.isEmpty || !a.envelopeInternal.intersects(bb.envelopeInternal)) continue
                val x = geo.inter(a, bb)
                if (!x.isEmpty && x.area > 0.05) parts += x
            }
            if (parts.isEmpty()) return null
            return runCatching { UnaryUnionOp.union(parts) }.getOrNull()?.takeIf { !it.isEmpty }
        }

        fun run(progress: (Float) -> Unit): Boolean {
            val pegs = ArrayList<Peg>()
            val keys = ArrayList<Key>()
            val pairsDone = HashSet<Long>()
            val total = toolCount * toolCount
            var step = 0
            // 1. Pasak tegak dari bagian bawah ke bagian atasnya.
            for (t in 0 until toolCount) for (u in 0 until toolCount) {
                step++
                if (t == u) continue
                if (cancelled()) return false
                val contact = vertical(t, u) ?: continue
                touching += pairKey(t, u)
                // Pasak tegak hanya untuk keping yang dirakit naik/turun; yang masuk dari samping memakai kunci samping.
                val found = placePegs(t, u, contact)
                if (found.isNotEmpty()) {
                    pegs += found
                    pairsDone += pairKey(t, u)
                    pegCount[pairKey(t, u)] = (pegCount[pairKey(t, u)] ?: 0) + found.size
                }
                progress(0.6f * step / total)
            }
            // 2. Kunci samping untuk pasangan yang bersentuhan di sisi tegak dan belum punya pasak.
            var pair = 0
            for (t in 0 until toolCount) for (u in t + 1 until toolCount) {
                pair++
                if (cancelled()) return false
                if (pairKey(t, u) in pairsDone) continue
                val found = placeKeys(t, u)
                if (found.isNotEmpty()) {
                    touching += pairKey(t, u)
                    keys += found
                    keyCount[pairKey(t, u)] = found.size
                } else if (sideContact(t, u)) {
                    touching += pairKey(t, u)
                }
                progress(0.6f + 0.4f * pair / max(1, toolCount * (toolCount - 1) / 2))
            }
            // 3. Terapkan: pasak/kunci menempel ke bagian pembawa, lubang/kantong (plus celah) di pasangannya.
            prepared.clear()
            for (p in pegs) applyPeg(p)
            for (k in keys) applyKey(k)
            return true
        }

        private fun placePegs(t: Int, u: Int, contact: Geometry): List<Peg> {
            val inner = geo.offset(contact, -(rad + c + wall))
            if (inner.isEmpty) return emptyList()
            val candidates = ArrayList<DoubleArray>()
            val e = inner.envelopeInternal
            val spacing = max(o.pegDiameter * 1.2, sqrt(inner.area / 48.0))
            val pi = pf.create(inner)
            var y = e.minY + spacing / 2
            while (y <= e.maxY) {
                var x = e.minX + spacing / 2
                while (x <= e.maxX) {
                    if (pi.contains(geo.gf.createPoint(Coordinate(x, y)))) candidates += doubleArrayOf(x, y)
                    x += spacing
                }
                y += spacing
            }
            // Sudut daerah aman: posisi pasak terjauh satu sama lain (dua pasak mengunci putaran di bidang kecil).
            for (poly in geo.polygons(inner)) {
                val ring = poly.exteriorRing.coordinates
                val stepK = max(1, ring.size / 12)
                val c0 = poly.centroid
                for (k in 0 until ring.size - 1 step stepK) {
                    // 0,3 mm ke dalam agar dinding lubang tidak tepat menyentuh tepi bagian.
                    val dx = c0.x - ring[k].x; val dy = c0.y - ring[k].y
                    val len = hypot(dx, dy).takeIf { it > 1e-9 } ?: 1.0
                    candidates += doubleArrayOf(ring[k].x + dx / len * 0.3, ring[k].y + dy / len * 0.3)
                }
            }
            // Titik terdalam bidang sentuh selalu dicoba (bidang kecil yang tidak kena kisi).
            runCatching {
                val mic = MaximumInscribedCircle(contact, 0.05).center.coordinate
                candidates.add(0, doubleArrayOf(mic.x, mic.y))
            }
            val valid = ArrayList<Peg>()
            for (p in candidates.take(80)) {
                if (cancelled()) return emptyList()
                column(t, u, p[0], p[1])?.takeIf { pegMotion(it) != null }?.let { valid += it }
            }
            if (valid.isEmpty()) return emptyList()
            val want = when {
                contact.area < 150 -> 1
                contact.area < 1500 -> 2
                else -> 3
            }
            val chosen = ArrayList<Peg>()
            val reach = rad + c + wall
            val minGap = o.pegDiameter * 2.2
            fun take(p: Peg): Boolean {
                if (!free(p.x - reach, p.y - reach, p.x + reach, p.y + reach, p.start, p.holeTop + 1)) return false
                val (piece, dir) = pegMotion(p) ?: return false
                piece.along = dir
                chosen += p
                keepOut += doubleArrayOf(p.x - reach, p.y - reach, p.x + reach, p.y + reach, p.start.toDouble(), p.holeTop + 1.0)
                return true
            }
            // Dua pasak sejauh mungkin (mengunci putaran), lalu tambahan dengan jarak terjauh dari yang sudah dipilih.
            var best: Pair<Peg, Peg>? = null
            var bestD = minGap
            if (want >= 2) {
                for (i in valid.indices) for (j in i + 1 until valid.size) {
                    val d = hypot(valid[i].x - valid[j].x, valid[i].y - valid[j].y)
                    if (d >= bestD) { bestD = d; best = valid[i] to valid[j] }
                }
            }
            if (best != null) {
                take(best.first)
                take(best.second)
            } else {
                val cx = contact.centroid.x; val cy = contact.centroid.y
                valid.minByOrNull { hypot(it.x - cx, it.y - cy) }?.let { take(it) }
            }
            while (chosen.size in 1 until want) {
                val next = valid.filter { v -> chosen.none { it === v } && chosen.all { hypot(it.x - v.x, it.y - v.y) >= minGap } }
                    .maxByOrNull { v -> chosen.minOf { hypot(it.x - v.x, it.y - v.y) } } ?: break
                if (!take(next)) break
            }
            return chosen
        }

        /** Uji satu kolom pasak di (x, y): tertanam di [t], lalu masuk ke [u] sedalam pasak dengan dinding cukup. */
        private fun column(t: Int, u: Int, x: Double, y: Double): Peg? {
            val dr = circle(x, y, rad)
            val dw = circle(x, y, rad + c + wall)
            val need = max(2, ceil(o.pegDepth / h - 1e-6).toInt())
            val maxTrans = ceil(2 * o.pegDepth / h).toInt() + 2
            var last = -1
            var i = 0
            while (i < n) {
                if (contains(t, i, dr)) {
                    last = i
                    i++
                    continue
                }
                if (last < 0) {
                    i++
                    continue
                }
                var j = i
                var trans = 0
                var ok = true
                while (j < n && !contains(u, j, dw)) {
                    if (!withinPair(t, u, j, dw)) { ok = false; break }
                    if (++trans > maxTrans) { ok = false; break }
                    j++
                }
                if (ok && j < n) {
                    var k = j
                    var count = 0
                    while (k < n && count < need + 1 && contains(u, k, dw)) { count++; k++ }
                    if (count >= need + 1) return Peg(t, u, x, y, last + 1, j + need - 1, j + need)
                }
                last = -1
                i++
            }
            return null
        }

        private fun placeKeys(t: Int, u: Int): List<Key> {
            val depth = (o.pegDepth * 0.75).coerceIn(1.5, 4.0)
            val w = o.pegDiameter
            val half = ceil((depth + c * sq2) / h).toInt()
            val stride = max(1, ceil(depth * 3 / h).toInt())
            val edge = w / 2 + c + wall
            val found = ArrayList<Key>()
            var n0: DoubleArray? = null
            var m = half
            while (m < n - half && found.size < 3) {
                if (cancelled()) return emptyList()
                val a = r[t][m]; val bb = r[u][m]
                if (a.isEmpty || bb.isEmpty || !a.envelopeInternal.intersects(bb.envelopeInternal)) { m += stride; continue }
                val shared = geo.inter(a.boundary, bb.buffer(0.05))
                if (shared.length < 2 * edge) { m += stride; continue }
                for (g in 0 until shared.numGeometries) {
                    val line = shared.getGeometryN(g) as? LineString ?: continue
                    val cs = line.coordinates
                    val total = line.length
                    if (total < 2 * edge) continue
                    var at = edge
                    while (at <= total - edge && found.size < 3) {
                        val (q, d) = pointAt(cs, at)
                        at += 3 * w
                        for (sign in doubleArrayOf(1.0, -1.0)) {
                            // Normal dari t ke u.
                            val nx = -d[1] * sign; val ny = d[0] * sign
                            // Kunci harus searah jalan masuk keping yang dirakit belakangan (sumbu ±x/±y).
                            val axis = EntryDir.values().firstOrNull { d -> !d.vertical && nx * d.dx + ny * d.dy > 0.9 } ?: continue
                            val probe = c + wall
                            val (piece, dir) = assembly.joint(
                                t, m, q[0] - nx * probe, q[1] - ny * probe, u, m, q[0] + nx * probe, q[1] + ny * probe, axis,
                            ) ?: continue
                            if (!prep(u, m).contains(geo.gf.createPoint(Coordinate(q[0] + nx * probe, q[1] + ny * probe)))) continue
                            if (!prep(t, m).contains(geo.gf.createPoint(Coordinate(q[0] - nx * probe, q[1] - ny * probe)))) continue
                            val first = n0
                            if (first != null && first[0] * nx + first[1] * ny < 0.82) continue
                            val reach = depth + c * sq2 + wall + edge
                            if (!free(q[0] - reach, q[1] - reach, q[0] + reach, q[1] + reach, m - half, m + half)) continue
                            if (!keyFits(t, u, q[0], q[1], nx, ny, m, depth, half)) continue
                            found += Key(t, u, q[0], q[1], nx, ny, m, dir)
                            piece.along = dir
                            keepOut += doubleArrayOf(q[0] - reach, q[1] - reach, q[0] + reach, q[1] + reach, (m - half).toDouble(), (m + half).toDouble())
                            if (first == null) n0 = doubleArrayOf(nx, ny)
                            break
                        }
                    }
                }
                m += stride
            }
            return found
        }

        private fun keyFits(t: Int, u: Int, x: Double, y: Double, nx: Double, ny: Double, mid: Int, depth: Double, half: Int): Boolean {
            val back = min(2.0, depth)
            val zm = (bottoms[mid] + tops[mid]) / 2
            val side = o.pegDiameter / 2 + c + wall
            for (j in mid - half..mid + half) {
                val dz = abs((bottoms[j] + tops[j]) / 2 - zm)
                val reach = depth + c * sq2 - dz
                if (reach <= 0) continue
                val full = rect(x, y, nx, ny, -back, reach + wall, side)
                if (!withinPair(t, u, j, full)) return false
                val front = rect(x, y, nx, ny, 0.3, reach + wall, side)
                val inU = if (r[u][j].isEmpty) 0.0 else geo.inter(front, r[u][j]).area
                if (inU < front.area * 0.85) return false
                if (!contains(t, j, rect(x, y, nx, ny, -back, -0.3, o.pegDiameter / 2))) return false
            }
            return true
        }

        private fun pointAt(cs: Array<Coordinate>, dist: Double): Pair<DoubleArray, DoubleArray> {
            var acc = 0.0
            for (k in 1 until cs.size) {
                val dx = cs[k].x - cs[k - 1].x; val dy = cs[k].y - cs[k - 1].y
                val len = hypot(dx, dy)
                if (len < 1e-9) continue
                if (acc + len >= dist || k == cs.size - 1) {
                    val f = ((dist - acc) / len).coerceIn(0.0, 1.0)
                    return doubleArrayOf(cs[k - 1].x + dx * f, cs[k - 1].y + dy * f) to doubleArrayOf(dx / len, dy / len)
                }
                acc += len
            }
            return doubleArrayOf(cs[0].x, cs[0].y) to doubleArrayOf(1.0, 0.0)
        }

        private fun applyPeg(p: Peg) {
            val chamfer = min(0.4, rad * 0.15)
            for (j in p.start..p.holeTop) {
                r[p.socket][j] = geo.diff(r[p.socket][j], circle(p.x, p.y, rad + c))
            }
            for (j in p.start..p.pegTop) {
                r[p.peg][j] = geo.union(r[p.peg][j], circle(p.x, p.y, if (j == p.pegTop) rad - chamfer else rad))
            }
            pegsOf[p.peg]++
            socketsOf[p.socket]++
            joints += SplitJointInfo(p.peg, p.socket, p.x, p.y, tops[p.start], side = false)
        }

        private fun applyKey(k: Key) {
            val depth = (o.pegDepth * 0.75).coerceIn(1.5, 4.0)
            val back = min(2.0, depth)
            val half = ceil((depth + c * sq2) / h).toInt()
            val zm = (bottoms[k.mid] + tops[k.mid]) / 2
            val w2 = o.pegDiameter / 2
            for (j in k.mid - half..k.mid + half) {
                val dz = abs((bottoms[j] + tops[j]) / 2 - zm)
                val pocket = depth + c * sq2 - dz
                if (pocket > 0.05) r[k.socket][j] = geo.diff(r[k.socket][j], rect(k.x, k.y, k.nx, k.ny, -back, pocket, w2 + c))
                val key = depth - dz
                if (key > 0.05) r[k.peg][j] = geo.union(r[k.peg][j], rect(k.x, k.y, k.nx, k.ny, -back, key, w2))
            }
            pegsOf[k.peg]++
            socketsOf[k.socket]++
            joints += SplitJointInfo(k.peg, k.socket, k.x, k.y, zm, side = true)
        }

        @Suppress("unused")
        private fun envelope(g: Geometry): Envelope = g.envelopeInternal

        private companion object {
            /** Luas sisa (mm²) yang dianggap celah pembulatan antar warna, bukan bagian lain. */
            const val SLIVER = 0.05
        }
    }
}
