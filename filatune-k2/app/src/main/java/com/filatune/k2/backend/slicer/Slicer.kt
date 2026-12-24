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
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random
import org.locationtech.jts.algorithm.MinimumDiameter
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.geom.prep.PreparedGeometryFactory
import org.locationtech.jts.operation.distance.DistanceOp
import org.locationtech.jts.operation.union.UnaryUnionOp
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier

/**
 * Slicer internal FilaTune: mesh → kontur per layer → dinding, isian, support → G-code Klipper K2 Pro.
 * Semua parameter berasal dari [SliceSettings.profile] (filamen × nozzle × opsi hasil di aplikasi).
 */
class Slicer(
    private val settings: SliceSettings,
    private val threads: Int = 1,
    private val threadInit: () -> Unit = {},
) {
    private val v = settings.profile
    /** Tanda support yang dilukis pengguna (koordinat plat). */
    private val marks = settings.supportMarks
    /** Support mati tetapi ada penguat yang dilukis: hanya area penguat yang diberi support (Snug, dari mana saja). */
    private val enforcersOnly = !settings.support.enabled && marks.any { it.enforce }
    private val so = if (enforcersOnly) settings.support.withStyle(SupportStyle.SNUG).copy(onPlateOnly = false) else settings.support
    private val geo = Geo()
    private val warnings = ArrayList<String>()

    // Nilai support yang dipakai: pilihan pengguna, atau profil filamen bila kosong.
    private val topZ = (so.topZ ?: v.support.topZ).coerceIn(SupportOptions.TOP_Z_RANGE)
    private val bottomZ = (so.bottomZ ?: topZ).coerceIn(SupportOptions.TOP_Z_RANGE)
    private val xyGap = (so.xyDistance ?: v.support.xyDistance).coerceIn(SupportOptions.XY_RANGE)
    private val topIface = (so.topInterfaceLayers ?: v.support.topInterfaceLayers).coerceIn(0, 6)
    private val bottomIface = (so.bottomInterfaceLayers ?: v.support.bottomInterfaceLayers).coerceIn(0, 6)

    /** Lebar jarak antar garis untuk lebar [w] dan tinggi layer [h] (rumus Slic3r). */
    private fun spacing(w: Double, h: Double) = w - h * (1 - PI / 4)

    /** Satu pulau layer: kontur dinding per kedalaman, area isian, bentuk aslinya ([shape]) dan alatnya. */
    private class Island(
        val loops: List<List<DoubleArray>>, val infill: Geometry, val shape: Geometry, val tool: Int = 0,
        /** Layer pertama dengan garis biasa (bukan garis layer pertama yang lebih lebar): area terlalu sempit untuknya. */
        val narrow: Boolean = false,
    ) {
        val box: Envelope = shape.envelopeInternal
    }

    private class LayerGeom(
        val z: Double,
        val h: Double,
        val slice: Geometry,
        val islands: List<Island>,
        val infill: Geometry,
        /** Multi-warna: area isian per alat (null = satu alat). */
        val toolInfill: Array<Geometry>? = null,
        /** Multi-warna: luas area per alat (mm²). */
        val toolArea: DoubleArray? = null,
        /** Multi-warna: area yang tertutup layer atas & bawah (isian jarang boleh di sini); null = hitung saat isian. */
        val cover: Geometry? = null,
        /** Multi-warna: perkiraan luas isian jarang per alat (mm²), untuk kapasitas buang ke infill. */
        val toolSparse: DoubleArray? = null,
        /** Multi-warna: perkiraan volume dinding dalam per alat (mm³), juga tempat buang sisa warna lama. */
        val toolWalls: DoubleArray? = null,
    ) {
        /** Alat yang dipakai layer ini (urut naik). */
        fun tools(): IntArray {
            val a = toolArea ?: return intArrayOf(0)
            return a.indices.filter { a[it] > 0 }.toIntArray()
        }
    }

    /** Pola isian jarang yang dipakai (semua pola dibuat langsung oleh [Infill]). */
    val infillPattern: InfillPattern? = when {
        v.spiralVase -> null
        else -> settings.infillOverride ?: v.infillPattern ?: InfillPattern.GRID
    }

    private val surf = settings.surface
    private val ironType = surf.ironingType(v)
    private val ironSpacing = (surf.ironingSpacing ?: v.ironing?.spacing ?: (0.1 * v.nozzle / 0.4)).coerceIn(SurfaceOptions.SPACING_RANGE)

    /** Zona di bawah permukaan atas per layer (hanya untuk pola yang memakainya). */
    private var zones: List<Geometry>? = null

    private val density: Double = ((settings.infillPercentOverride ?: v.infillPercent).coerceIn(0, 100)) / 100.0

    fun slice(
        mesh: Mesh,
        outDir: File,
        progress: (SliceProgress) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): SliceResult = Lanes(threads, threadInit).use { lanes -> run(lanes, mesh, outDir, progress, cancelled) }

    private fun run(
        lanes: Lanes,
        mesh: Mesh,
        outDir: File,
        progress: (SliceProgress) -> Unit,
        cancelled: () -> Boolean,
    ): SliceResult {
        val raftCount = so.raftLayers.coerceIn(SupportOptions.RAFT_RANGE)
        val raftHeights = DoubleArray(raftCount) { if (it == 0) v.firstLayerHeight else v.layerHeight }
        val raftTop = raftHeights.sum()
        // Model di atas raft diangkat setinggi raft + jarak kontak (raft contact Z distance).
        val zShift = if (raftCount > 0) raftTop + topZ else 0.0
        val b = mesh.bounds
        if (b.sizeX > K2Pro.BUILD_X - 2 || b.sizeY > K2Pro.BUILD_Y - 2 || b.sizeZ + zShift > K2Pro.BUILD_Z) {
            throw SliceException(
                "Model ${f1(b.sizeX)} × ${f1(b.sizeY)} × ${f1(b.sizeZ + zShift)} mm melebihi volume cetak K2 Pro " +
                    "${K2Pro.BUILD_X} × ${K2Pro.BUILD_Y} × ${K2Pro.BUILD_Z} mm. Perkecil skala.",
            )
        }
        if (b.minX < 0.5 || b.minY < 0.5 || b.maxX > K2Pro.BUILD_X - 0.5 || b.maxY > K2Pro.BUILD_Y - 0.5) {
            throw SliceException("Model berada di luar area plat. Letakkan model di tengah plat.")
        }
        if (b.sizeZ < v.firstLayerHeight) throw SliceException("Model lebih tipis dari satu layer (${f2(v.firstLayerHeight)} mm).")
        progress(SliceProgress(0f, SliceStage.PREPARE))

        // 1. Tinggi layer.
        val zs = DoubleList(); val hs = DoubleList()
        var z = v.firstLayerHeight
        zs.add(z); hs.add(v.firstLayerHeight)
        while (z + v.layerHeight * 0.5 < b.maxZ - 1e-6) {
            z += v.layerHeight
            zs.add(z); hs.add(v.layerHeight)
        }
        val bottomCount = v.bottomShellCount()
        val topCount = v.topShellCount()
        // Multi-warna: warna model → alat. Mode vas hanya satu kontur, jadi selalu satu warna.
        val requested = settings.tools?.takeIf { it.count > 1 && mesh.colors != null }
        if (requested != null && v.spiralVase) warnings += "Mode vas (spiral vase) hanya mencetak satu warna; pemetaan warna diabaikan."
        val plan = requested?.takeIf { !v.spiralVase }
        val toolCount = plan?.count ?: 1
        val colorRegions = plan?.let {
            val tops = DoubleArray(zs.size) { i -> zs[i] }
            val bottoms = DoubleArray(zs.size) { i -> zs[i] - hs[i] }
            val wallBand = v.widths.outerWall + (v.walls - 1).coerceAtLeast(0) * spacing(v.widths.innerWall, v.layerHeight)
            ColorRegions(
                mesh, it, geo, tops, bottoms,
                topShell = topCount * v.layerHeight, bottomShell = bottomCount * v.layerHeight,
                band = wallBand + v.widths.sparseInfill, minWidth = v.widths.outerWall,
            )
        }
        val cuts: Array<ToolCut?>? = colorRegions?.let { arrayOfNulls(zs.size) }

        // 2. Kontur per layer; sebagian layer dikirim ke UI sebagai animasi model yang "dibangun".
        val ms = MeshSlicer(mesh)
        val slices = ArrayList<Geometry>(zs.size)
        val sampleStep = max(1, ceil(zs.size / OUTLINE_SAMPLES.toDouble()).toInt())
        for (i in 0 until zs.size) {
            if (cancelled()) throw CancellationException()
            val rings = if (colorRegions != null) {
                val cut = ms.sliceTools(zs[i] - hs[i] / 2, colorRegions::toolOfTri, toolCount)
                cuts!![i] = cut.compact(0.01)
                cut.all
            } else {
                ms.slice(zs[i] - hs[i] / 2)
            }
            val g = geo.clean(PolygonBuilder.build(rings, geo.gf, 0.01), minArea = 0.05)
            slices.add(g)
            val outline = if (i % sampleStep == 0 || i == zs.size - 1) outlineOf(g, zs[i]) else null
            progress(SliceProgress(0.3f * (i + 1) / zs.size, SliceStage.CONTOURS, i + 1, zs.size, outline))
        }
        var n = slices.size
        while (n > 0 && slices[n - 1].isEmpty) n--
        if (n == 0) throw SliceException("Tidak ada bagian model yang bisa dipotong. Periksa apakah mesh tertutup (watertight).")
        val emptyInside = (0 until n).count { slices[it].isEmpty }
        if (emptyInside > 0) warnings += "$emptyInside layer kosong di tengah model; mesh mungkin rusak atau melayang."

        // 2b. Flexi / artikulasi: potongan, sendi print-in-place/rakit & alur permukaan per layer.
        settings.flexi?.takeIf { it.enabled }?.let { fo ->
            if (v.spiralVase) {
                warnings += "Flexi tidak dipakai dalam mode vas (spiral vase)."
                return@let
            }
            val planes = DoubleArray(n) { zs[it] - hs[it] / 2 }
            val ctx = FlexiContext(
                lineWidth = v.widths.outerWall, layerHeight = v.layerHeight, nozzle = v.nozzle,
                material = v.filament.category, supports = so.type != SupportType.OFF,
            )
            val cut = FlexiCut.plan(geo, slices.subList(0, n), planes, fo, ctx)
            if (cut == null) {
                warnings += "Flexi: model terlalu sempit/tipis untuk ${fo.layout.label.lowercase()} (lihat validasi di panel Flexi)."
                return@let
            }
            for (i in 0 until n) {
                if (cancelled()) throw CancellationException()
                slices[i] = cut.apply(i)
            }
            warnings += cut.note
            cut.checks.filter { it.level == FlexiCheck.Level.FAIL }.forEach { warnings += "Flexi – ${it.title}: ${it.detail}" }
        }

        // 3. Dinding & area isian per layer (multi-warna: per area alat).
        val layers = lanes.map(n, cancelled, onDone = { i -> progress(SliceProgress(0.3f + 0.15f * (i + 1) / n, SliceStage.WALLS, i + 1, n)) }) { i ->
            val h = hs[i]
            val vaseBody = v.spiralVase && i >= bottomCount
            var region = slices[i]
            // Kompensasi elephant foot hanya untuk layer yang menempel langsung di plat (tanpa raft).
            if (i == 0 && raftCount == 0 && v.elephantFoot > 0) region = geo.offset(region, -v.elephantFoot).let { if (it.isEmpty) slices[0] else it }
            val islands = ArrayList<Island>()
            var infill: Geometry = geo.empty
            val wallCount = if (vaseBody) 1 else v.walls + if (v.alternateExtraWall && i % 2 == 1) 1 else 0
            val cut = cuts?.get(i)
            if (colorRegions != null && cut != null) {
                cuts!![i] = null
                val areas = colorRegions.regions(i, slices[i], cut)
                val toolInfill = Array(toolCount) { geo.empty }
                val toolArea = DoubleArray(toolCount)
                val toolWalls = DoubleArray(toolCount)
                for (t in 0 until toolCount) {
                    var a = areas[t]
                    if (a.isEmpty) continue
                    if (region !== slices[i]) a = geo.inter(a, region)
                    for (p in geo.polygons(a)) {
                        val isl = walls(p, i, h, wallCount)
                        if (isl.loops.isEmpty()) continue
                        islands += Island(isl.loops, isl.infill, isl.shape, t, isl.narrow)
                        toolInfill[t] = geo.union(toolInfill[t], isl.infill)
                        toolArea[t] += p.area
                        toolWalls[t] += innerWallVolume(isl, h)
                    }
                }
                for (g in toolInfill) infill = geo.union(infill, g)
                val cover = if (density >= 0.999 || infillPattern == null) geo.empty
                    else geo.inter(coverAbove(slices, i, topCount), coverBelow(slices, i, bottomCount))
                val toolSparse = DoubleArray(toolCount) { t -> if (toolInfill[t].isEmpty || cover.isEmpty) 0.0 else geo.inter(toolInfill[t], cover).area }
                LayerGeom(zs[i], h, slices[i], islands, infill, toolInfill, toolArea, cover, toolSparse, toolWalls)
            } else {
                val polys = geo.polygons(region)
                val vasePolys = if (vaseBody) polys.sortedByDescending { it.area }.take(1) else polys
                for (p in vasePolys) {
                    val isl = walls(p, i, h, wallCount)
                    if (isl.loops.isEmpty()) continue
                    islands += if (vaseBody) Island(listOf(listOf(isl.loops[0][0])), geo.empty, p) else isl
                    if (!vaseBody) infill = geo.union(infill, isl.infill)
                }
                LayerGeom(zs[i], h, slices[i], islands, infill)
            }
        }
        if (v.spiralVase && bottomCount < n && geo.polygons(slices[bottomCount]).size > 1) {
            warnings += "Mode vas hanya mencetak satu kontur; bagian lain diabaikan."
        }

        if (infillPattern != null && Infill.usesZone(infillPattern)) {
            zones = Infill.Zones(geo).build(layers.map { it.slice }, DoubleArray(layers.size) { layers[it].h })
        }

        // 4. Support (normal/tree) dan raft.
        if (so.enabled && v.spiralVase) warnings += "Support tidak dibuat dalam mode vas (spiral vase)."
        val support = if (so.enabled && !v.spiralVase) buildSupport(layers, lanes, progress, cancelled) else null
        val raftArea = if (raftCount > 0) raftArea(layers[0], support) else null

        // Multi-warna: alat pertama = warna terluas di layer pertama; urutan alat per layer & prime tower.
        val initialTool = layers[0].toolArea?.let { a -> a.indices.maxBy { a[it] } } ?: 0
        val schedule = plan?.let { ToolSchedule(layers.map { it.tools() }, initialTool) }
        val purge = settings.purge
        fun colorOf(t: Int) = plan?.tools?.getOrNull(t)?.color
        // Pembersihan yang dicetak slicer di tiap ganti warna dikurangi perkiraan bagian tersembunyi warna baru di layer
        // itu (isian jarang dipadatkan + dinding dalam: buang ke model). Sisanya dibagi antara prime tower dan saluran belakang printer (per pasangan warna)
        // dengan ukuran slot menara yang paling sedikit membuang filamen.
        val k = plan?.count ?: 1
        val flush = if (schedule != null && k > 1) {
            val pairs = DoubleList(); val shorts = DoubleList()
            var cur = initialTool
            for (i in 0 until n) for (t in schedule.order[i]) {
                if (t == cur) continue
                val hidden = if (purge.intoInfill && raftCount + i > 0) {
                    (layers[i].toolSparse?.getOrNull(t) ?: 0.0) * layers[i].h + (layers[i].toolWalls?.getOrNull(t) ?: 0.0)
                } else 0.0
                pairs.add((cur * k + t).toDouble())
                shorts.add((purge.slicerVolume(colorOf(cur), colorOf(t)) - hidden * INFILL_FLUSH_SAFETY).coerceAtLeast(0.0))
                cur = t
            }
            FlushPlan(IntArray(pairs.size) { pairs[it].toInt() }, shorts.toArray(), k * k)
        } else null
        val towerVolume = flush?.towerVolume(
            towerLayers = raftCount + (schedule?.lastChangeLayer ?: 0) + 1, slots = schedule?.maxChanges ?: 1,
            h = v.layerHeight, lineWidth = v.widths.innerWall, minVolume = PurgeOptions.AUTO_MIN, maxVolume = TOWER_VOLUME_MAX,
        ) ?: PrimeTower.PRIME_VOLUME
        val tower = if (schedule != null && schedule.maxChanges > 0 && purge.tower) {
            placeTower(layers, support, raftArea, schedule.maxChanges, towerVolume).also {
                if (it == null) warnings += "Tidak ada tempat kosong untuk prime tower; sisa warna lama hanya dibuang makro ganti filamen printer. Geser model ke tengah atau perkecil skala."
            }
        } else null
        if (schedule != null && schedule.maxChanges > 0 && !purge.tower) warnings += "Prime tower dimatikan: sisa warna lama hanya dibuang makro ganti filamen printer${if (purge.intoInfill) " dan ke infill" else ""}."
        val towerTop = if (tower != null && schedule != null) raftCount + schedule.lastChangeLayer else -1
        if (plan != null) {
            val types = plan.tools.map { it.type.uppercase() }.filter { it.isNotBlank() }.distinct()
            if (types.size > 1) warnings += "Slot berisi jenis filamen berbeda (${types.joinToString()}); semua warna dicetak dengan suhu & kecepatan profil ${v.filament.name}."
            if (schedule != null && schedule.maxChanges == 0) warnings += "Warna model tidak pernah berganti dalam satu tumpukan layer; tidak ada ganti filamen."
        }

        // 5. Jalur per layer + tulis G-code.
        outDir.mkdirs()
        val safeName = safeFileName(mesh.name, v)
        val body = File(outDir, "$safeName.body.tmp")
        val preview = PreviewBuilder(multiTool = plan != null)
        val total = raftCount + n
        // Buangan makro ganti filamen printer per pasangan alat: dasar + kekurangan yang tidak muat di infill & menara.
        val chuteExtra = flush?.chuteExtra(tower?.volume ?: 0.0) ?: DoubleArray(k * k)
        val flushMatrix = if (k > 1) IntArray(k * k) { i -> if (i / k == i % k) 0 else ceil(purge.chuteBase + chuteExtra[i]).toInt() } else null
        val writer = GcodeWriter(settings, total, initialTool, plan, flushMatrix)
        var pos = doubleArrayOf(150.0, 0.0)
        val firstLayerBounds = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        fun trackFirstLayer(paths: List<ExtrusionPath>) {
            for (p in paths) for (k in 0 until p.xy.size / 2) {
                firstLayerBounds[0] = min(firstLayerBounds[0], p.xy[2 * k]); firstLayerBounds[1] = min(firstLayerBounds[1], p.xy[2 * k + 1])
                firstLayerBounds[2] = max(firstLayerBounds[2], p.xy[2 * k]); firstLayerBounds[3] = max(firstLayerBounds[3], p.xy[2 * k + 1])
            }
        }
        var purged = 0.0
        body.bufferedWriter(bufferSize = 1 shl 16).use { out ->
            writer.attach(out)
            var raftZ = 0.0
            val raftGuard = raftArea?.let { TravelGuard(it) }
            for (r in 0 until raftCount) {
                if (cancelled()) throw CancellationException()
                val h = raftHeights[r]
                raftZ += h
                val area = raftArea!!
                val paths = ArrayList<ExtrusionPath>()
                if (r == 0) paths += adhesion(area, h, allowBrim = false)
                paths += raftPaths(area, r, raftCount, h, paths.lastOrNull()?.let { endOf(it) } ?: pos)
                if (initialTool != 0) retag(paths, 0, initialTool)
                if (tower != null && r <= towerTop) paths += tower.visit(h, null, 0 until tower.slots, perimeter = true, first = r == 0, tool = initialTool)
                pos = paths.lastOrNull()?.let { endOf(it) } ?: pos
                if (r == 0) trackFirstLayer(paths)
                writer.writeLayer(r, raftZ, h, paths, raftGuard)
                preview.add(raftZ, h, paths)
                progress(SliceProgress(0.55f + 0.43f * (r + 1) / total, SliceStage.PATHS, r + 1, total, built = preview.layers.last(), headX = pos[0].toFloat(), headY = pos[1].toFloat()))
            }
            // Geometri tiap layer (isian, support, area travel) disiapkan paralel di depan;
            // urutan jalur yang bergantung posisi nozzle tetap ditentukan berurutan di sini.
            val prepared = lanes.stream(n, cancelled) { i -> prepareLayer(layers, i, support, raftCount + i, topCount, bottomCount, slices) }
            var current = initialTool
            for (i in 0 until n) {
                val prep = prepared.next()
                val wi = raftCount + i
                val lg = layers[i]
                val top = lg.z + zShift
                val paths = ArrayList<ExtrusionPath>()
                if (wi == 0) paths += adhesion(lg.slice, lg.h, allowBrim = true, extra = support?.area?.get(0))
                pos = paths.lastOrNull()?.let { endOf(it) } ?: pos
                pos = emitGroups(prep.support, pos, paths)
                if (current != 0) retag(paths, 0, current)
                if (schedule == null) {
                    pos = islandPaths(lg, i, prep, pos, null, paths)
                } else {
                    val order = schedule.order[i]
                    var change = 0
                    var towerDone = false
                    for (t in order) {
                        val changing = t != current
                        val group = ArrayList<ExtrusionPath>()
                        islandPaths(lg, i, prep, if (changing && tower != null) tower.center() else pos, t, group)
                        if (changing) {
                            // Sisa warna lama yang masih harus dibersihkan slicer (sisanya sudah dibuang makro printer).
                            val need = (purge.slicerVolume(colorOf(current), colorOf(t)) - chuteExtra[current * k + t]).coerceAtLeast(0.0)
                            // Buang ke infill: isian tersembunyi warna baru dicetak dulu (dipadatkan seperlunya) sehingga
                            // sisa warna lama masuk ke dalam model; prime tower hanya menampung kekurangannya.
                            val flushPaths = if (purge.intoInfill && wi > 0) {
                                takeFlushInfill(group, prep.sparse.getOrElse(t) { geo.empty }, need, lg.h, i, GcodeWriter.afterChange(purge.wipe))
                            } else emptyList()
                            var absorbed = flushPaths.sumOf { volumeOf(it, lg.h) }
                            if (flushPaths.isNotEmpty()) {
                                paths += flushPaths.map { it.withTool(t) }
                                pos = endOf(flushPaths.last())
                                if (tower == null && group.isNotEmpty()) {
                                    // Urutan pulau dihitung ulang dari ujung isian pembersih.
                                    group.clear()
                                    islandPaths(lg, i, prep, pos, t, group)
                                    group.removeAll { it.feature == Feature.SPARSE }
                                }
                            }
                            // Infill belum cukup: infill padat dalam lalu dinding dalam warna baru dicetak lebih dulu,
                            // sebelum dinding luar, sehingga sisa warna lama tetap di dalam model.
                            if (purge.intoInfill && wi > 0 && absorbed < need) {
                                val hidden = takeHidden(group, need - absorbed, lg.h)
                                if (hidden.isNotEmpty()) {
                                    paths += hidden.map { it.withTool(t) }
                                    absorbed += hidden.sumOf { volumeOf(it, lg.h) }
                                    pos = endOf(hidden.last())
                                }
                            }
                            if (tower != null) {
                                val last = t == order.last()
                                val sparse = if (last && change + 1 < tower.slots) (change + 1) until tower.slots else null
                                paths += tower.visit(lg.h, change..change, sparse, perimeter = !towerDone, first = wi == 0, tool = t, fill = (need - absorbed).coerceAtLeast(0.0) / tower.volume)
                                towerDone = true
                                pos = endOf(paths.last())
                            }
                            purged += absorbed
                            change++
                            current = t
                        }
                        if (group.isNotEmpty()) {
                            retag(group, 0, t)
                            paths += group
                            pos = endOf(group.last())
                        }
                    }
                    if (tower != null && wi <= towerTop && !towerDone) {
                        paths += tower.visit(lg.h, null, 0 until tower.slots, perimeter = true, first = wi == 0, tool = current)
                        pos = endOf(paths.last())
                    }
                }
                if (wi == 0) trackFirstLayer(paths)
                writer.writeLayer(wi, top, lg.h, paths, prep.travel)
                preview.add(top, lg.h, paths)
                progress(SliceProgress(0.55f + 0.43f * (wi + 1) / total, SliceStage.PATHS, wi + 1, total, built = preview.layers.last(), headX = pos[0].toFloat(), headY = pos[1].toFloat()))
            }
        }
        val stats = writer.stats()
        // 6. Gabungkan header (butuh total waktu & filamen) + isi.
        val gcode = File(outDir, "$safeName.gcode")
        gcode.bufferedWriter(bufferSize = 1 shl 16).use { out ->
            val colorHeader = if (plan != null) listOf(
                "single_extruder_multi_material = 1",
                "filament_count = ${plan.count}",
                "enable_prime_tower = ${if (tower != null) 1 else 0}",
                "prime_tower_width = ${f1(PrimeTower.WIDTH)}",
                "prime_volume = ${f1(tower?.volume ?: towerVolume)}",
                "flush_into_infill = ${if (purge.intoInfill) 1 else 0}",
            ) else emptyList()
            out.write(writer.header(stats, firstLayerBounds, mesh.name, supportHeader(raftCount) + colorHeader + settings.calibration?.header.orEmpty()))
            body.bufferedReader(bufferSize = 1 shl 16).use { it.copyTo(out) }
            out.write(writer.footer(stats))
        }
        body.delete()
        progress(SliceProgress(1f, SliceStage.PATHS, total, total))
        if (writer.hotLayers > 0) warnings += "${writer.hotLayers} layer kecil dicetak kurang dari ${v.slowDownLayerTime} s (waktu dingin profil) karena waktu layer minimum diturunkan ke ${v.minLayerTime} s: bagian kecil seperti huruf belum sempat dingin, bisa meleleh dan tepinya tidak rapi."
        if (writer.slowedLayers > 0) warnings += "${writer.slowedLayers} layer diperlambat agar sempat dingin (layer time < ${v.minLayerTime} s)."
        if (v.wallGenerator.name == "ARACHNE") warnings += "Slicer internal memakai wall generator Classic (Arachne hanya di Creality Print)."
        if (plan != null && stats.toolChanges > 0) warnings += "${stats.toolChanges}× ganti filamen${if (purge.wipe) " + lap nozzle" else ""} (± ${(stats.toolChanges * (GcodeWriter.TOOL_CHANGE_SECONDS + if (purge.wipe) GcodeWriter.WIPE_SECONDS else 0.0) / 60).roundToInt()} menit termasuk dalam estimasi waktu). Slicer tidak mengubah suhu nozzle; sesudah ganti, filamen langsung ditarik dan cetak lanjut tanpa menunggu${if (purge.intoInfill) ", dimulai dari infill/dinding dalam yang menyerap sisa warna lama" else ""}."
        colorRegions?.fallbackLayers?.takeIf { it > 0 }?.let { warnings += "$it layer memakai satu warna karena batas warnanya terlalu rumit untuk dipisah." }
        run {
            val gpm = stats.filamentGrams / stats.filamentMm.coerceAtLeast(1e-9)
            val towerMm = (stats.featureMm[Feature.PRIME_TOWER] ?: 0.0)
            val towerG = towerMm * v.widths.innerWall * v.layerHeight / (Math.PI * 0.875 * 0.875) * gpm
            val startG = settings.purge.start.filamentMm * gpm
            val infillG = purged / (Math.PI * 0.875 * 0.875) * gpm
            val chuteG = stats.chuteFilamentMm * gpm
            if (towerG + startG + chuteG + infillG > 0.05) warnings += "Buangan filamen: ± ${f1(towerG + startG + chuteG)} g (garis awal ${settings.purge.start.filamentMm.roundToInt()} mm${if (tower != null) ", prime tower ${f1(towerG)} g" else ""}${if (chuteG > 0.05) ", saluran belakang printer ${f1(chuteG)} g untuk ${stats.toolChanges}× ganti warna" else ""}${if (infillG > 0.05) "; ${f1(infillG)} g pembersihan dialihkan ke infill & dinding dalam, tidak terbuang" else ""})."
        }
        return SliceResult(gcode, gcode.name, stats, preview.layers, warnings.toList(), infillPattern, plan?.tools ?: emptyList())
    }

    /** Ganti alat jalur [paths] mulai indeks [from] menjadi [tool]. */
    private fun retag(paths: MutableList<ExtrusionPath>, from: Int, tool: Int) {
        for (k in from until paths.size) paths[k] = paths[k].withTool(tool)
    }

    /** Prime tower di area kosong plat, di luar model, support, raft, skirt, dan brim. */
    /**
     * Buang ke infill: jalur isian jarang dikeluarkan dari [group] untuk dicetak pertama setelah ganti filamen.
     * Bila volumenya kurang dari [target] mm³, isian di [region] (area isian jarang alat ini) diganti garis yang
     * dipadatkan seperlunya, paling padat 100 %. Hasil: jalur isian pembersih, urut dari [start].
     */
    private fun takeFlushInfill(group: MutableList<ExtrusionPath>, region: Geometry, target: Double, h: Double, layer: Int, start: DoubleArray): List<ExtrusionPath> {
        val sparse = group.filter { it.feature == Feature.SPARSE }
        val current = sparse.sumOf { volumeOf(it, h) }
        val capacity = region.area * h
        group.removeAll { it.feature == Feature.SPARSE }
        if (target <= current || region.isEmpty || capacity <= current * 1.05) return sparse
        val w = v.widths.sparseInfill
        val fill = (target / capacity).coerceAtMost(1.0)
        val lines = Fill.hatch(geo, region, if (layer % 2 == 0) 45.0 else 135.0, spacing(w, h) / fill)
        val out = ArrayList<ExtrusionPath>()
        emit(listOf(Batch(lines, Feature.SPARSE, w)), start, out)
        return if (out.sumOf { volumeOf(it, h) } > current) out else sparse
    }

    /**
     * Ambil dari [group] jalur tersembunyi (infill padat dalam, lalu dinding dalam) secukupnya untuk menyerap
     * [target] mm³ sisa warna lama; urutan aslinya dipertahankan. Dinding luar, atas & bawah tidak pernah diambil.
     */
    private fun takeHidden(group: MutableList<ExtrusionPath>, target: Double, h: Double): List<ExtrusionPath> {
        val out = ArrayList<ExtrusionPath>()
        var got = 0.0
        for (f in HIDDEN_FLUSH) {
            val it = group.iterator()
            while (got < target && it.hasNext()) {
                val p = it.next()
                if (p.feature != f) continue
                out += p
                got += volumeOf(p, h)
                it.remove()
            }
        }
        return out
    }

    /** Perkiraan volume (mm³) dinding dalam satu pulau setinggi [h]. */
    private fun innerWallVolume(island: Island, h: Double): Double {
        var len = 0.0
        for (d in 1 until island.loops.size) for (r in island.loops[d]) {
            val n = r.size / 2
            for (k in 0 until n) {
                val j = (k + 1) % n
                len += hypot(r[2 * j] - r[2 * k], r[2 * j + 1] - r[2 * k + 1])
            }
        }
        return len * spacing(v.widths.innerWall, h) * h
    }

    /** Volume (mm³) satu jalur ekstrusi setinggi [h]. */
    private fun volumeOf(p: ExtrusionPath, h: Double): Double {
        var len = 0.0
        for (k in 1 until p.xy.size / 2) len += hypot(p.xy[2 * k] - p.xy[2 * k - 2], p.xy[2 * k + 1] - p.xy[2 * k - 1])
        return len * spacing(p.width, h) * h
    }

    private fun placeTower(layers: List<LayerGeom>, support: SupportPlan?, raft: Geometry?, slots: Int, volume: Double): PrimeTower? {
        val env = org.locationtech.jts.geom.Envelope()
        for (l in layers) if (!l.slice.isEmpty) env.expandToInclude(l.slice.envelopeInternal)
        support?.area?.forEach { if (!it.isEmpty) env.expandToInclude(it.envelopeInternal) }
        raft?.let { if (!it.isEmpty) env.expandToInclude(it.envelopeInternal) }
        if (env.isNull) return null
        val brimMm = when (settings.brim) {
            BrimMode.OFF -> 0.0
            BrimMode.ON -> 5.0
            else -> v.brimMm.toDouble()
        }
        // Skirt: 5 mm dari model/brim + 2 putaran.
        env.expandBy(brimMm + v.brimObjectGap + 5.0 + 2 * v.widths.firstLayer)
        return PrimeTower.place(env, v.layerHeight, v.widths.innerWall, slots, volume)
    }

    /**
     * G-code dari jalur yang sudah jadi (mis. uji pressure advance garis), dengan awal/akhir cetak,
     * statistik, dan pratinjau yang sama seperti hasil slice mesh.
     */
    fun writePaths(name: String, layers: List<PathLayer>, outDir: File): SliceResult {
        require(layers.isNotEmpty()) { "Tidak ada jalur." }
        outDir.mkdirs()
        val safeName = safeFileName(name, v)
        val body = File(outDir, "$safeName.body.tmp")
        val writer = GcodeWriter(settings, layers.size)
        val preview = PreviewBuilder()
        val first = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        for (p in layers[0].paths) for (k in 0 until p.xy.size / 2) {
            first[0] = min(first[0], p.xy[2 * k]); first[1] = min(first[1], p.xy[2 * k + 1])
            first[2] = max(first[2], p.xy[2 * k]); first[3] = max(first[3], p.xy[2 * k + 1])
        }
        body.bufferedWriter(bufferSize = 1 shl 16).use { out ->
            writer.attach(out)
            layers.forEachIndexed { i, l ->
                writer.writeLayer(i, l.z, l.h, l.paths, null)
                preview.add(l.z, l.h, l.paths)
            }
        }
        val stats = writer.stats()
        val gcode = File(outDir, "$safeName.gcode")
        gcode.bufferedWriter(bufferSize = 1 shl 16).use { out ->
            out.write(writer.header(stats, first, name, settings.calibration?.header.orEmpty()))
            body.bufferedReader(bufferSize = 1 shl 16).use { it.copyTo(out) }
            out.write(writer.footer(stats))
        }
        body.delete()
        return SliceResult(gcode, gcode.name, stats, preview.layers, emptyList(), null)
    }

    /**
     * Garis satu fitur sebelum diurutkan. [order] = urutkan bebas mengikuti posisi nozzle saat ditulis;
     * false = urutannya bagian dari pola (Monotonic/Zig-zag), hanya boleh dijalankan utuh dari depan atau dari belakang.
     */
    private class Batch(val lines: List<DoubleArray>, val feature: Feature, val width: Double, val order: Boolean = true)

    /** Batch milik satu bagian yang dicetak tuntas sebelum pindah (mis. satu kolom support); [box] = batas bagian. */
    private class Group(val batches: List<Batch>, val box: Envelope)

    /**
     * Bagian layer yang tidak bergantung posisi nozzle, jadi bisa dihitung di thread pekerja.
     * [islandInfill] = isian per pulau (indeks [LayerGeom.islands]); [loose] = per alat, garis yang tidak jatuh di pulau mana pun.
     */
    private class LayerPrep(
        val support: List<Group>,
        val lower: OverhangMap?,
        val islandInfill: Array<List<Batch>>,
        val loose: List<List<Batch>>,
        val travel: TravelGuard,
        /** Area isian jarang per alat (buang ke infill). */
        val sparse: List<Geometry>,
    )

    private fun prepareLayer(layers: List<LayerGeom>, i: Int, support: SupportPlan?, wi: Int, topCount: Int, bottomCount: Int, sliceAt: List<Geometry>): LayerPrep {
        val lg = layers[i]
        val supArea = support?.area?.get(i)
        val sup = support?.let { supportBatches(it, i, lg.h, wi, lg.z) } ?: emptyList()
        val supGroups = if (sup.isEmpty() || supArea == null) emptyList() else {
            val parts = geo.polygons(supArea)
            val split = splitByPart(sup, PartFinder(parts))
            split.entries.map { (k, b) -> Group(b, if (k >= 0) parts[k].envelopeInternal else envelopeOf(b)) }
        }
        val lower = if (i > 0) OverhangMap(geo, layers[i - 1].slice) else null
        val fills = if (v.spiralVase && i >= bottomCount) listOf(ToolFill(emptyList(), geo.empty)) else infillBatches(layers, i, topCount, bottomCount, sliceAt)
        val infill = fills.map { it.batches }
        // Isian dibagi per pulau: tiap pulau dicetak tuntas (dinding lalu isian) sebelum nozzle pindah ke pulau lain.
        val islandInfill = Array<List<Batch>>(lg.islands.size) { emptyList() }
        val loose = infill.mapIndexed { t, batches ->
            if (batches.all { it.lines.isEmpty() }) return@mapIndexed emptyList()
            val own = lg.islands.indices.filter { lg.islands[it].tool == t }
            val split = splitByPart(batches, PartFinder(own.map { lg.islands[it].shape }))
            for ((k, b) in split) if (k >= 0) islandInfill[own[k]] = b
            split[-1].orEmpty()
        }
        val travel = TravelGuard(supArea?.let { geo.union(lg.slice, it) } ?: lg.slice)
        return LayerPrep(supGroups, lower, islandInfill, loose, travel, fills.map { it.sparse })
    }

    /**
     * Garis tiap batch dibagi menurut bagian tempatnya (titik tengah segmen pertama); urutan batch dan urutan garis
     * di dalam batch tetap. Kunci = indeks bagian, -1 = di luar semua bagian.
     */
    private fun splitByPart(batches: List<Batch>, finder: PartFinder): Map<Int, List<Batch>> {
        val out = LinkedHashMap<Int, ArrayList<Batch>>()
        for (b in batches) {
            if (b.lines.isEmpty()) continue
            val groups = LinkedHashMap<Int, ArrayList<DoubleArray>>()
            for (l in b.lines) {
                val k = if (l.size < 4) -1 else finder.find((l[0] + l[2]) / 2, (l[1] + l[3]) / 2)
                groups.getOrPut(k) { ArrayList() }.add(l)
            }
            for ((k, lines) in groups) out.getOrPut(k) { ArrayList() }.add(Batch(lines, b.feature, b.width, b.order))
        }
        return out
    }

    private fun envelopeOf(batches: List<Batch>): Envelope {
        val e = Envelope()
        for (b in batches) for (l in b.lines) for (k in 0 until l.size / 2) e.expandToInclude(l[2 * k], l[2 * k + 1])
        return e
    }

    /** Tambahkan [batches] ke [out] berurutan mulai dari [start]; mengembalikan posisi nozzle terakhir. */
    private fun emit(batches: List<Batch>, start: DoubleArray, out: MutableList<ExtrusionPath>): DoubleArray {
        var pos = start
        for (b in batches) {
            if (b.lines.isEmpty()) continue
            var last: ExtrusionPath? = null
            val lines = when {
                b.order -> Fill.orderPolylines(b.lines, pos)
                endNearer(b.lines, pos) -> b.lines.asReversed().map { Fill.reversePath(it) }
                else -> b.lines
            }
            for (l in lines) {
                if (l.size >= 4) last = ExtrusionPath(b.feature, l, b.width).also { out += it }
            }
            if (last != null) pos = endOf(last)
        }
        return pos
    }

    /** Urutan tetap [lines] lebih dekat dimulai dari ujung akhirnya (dijalankan mundur). */
    private fun endNearer(lines: List<DoubleArray>, pos: DoubleArray): Boolean {
        val a = lines.first(); val b = lines.last()
        return hypot(b[b.size - 2] - pos[0], b[b.size - 1] - pos[1]) < hypot(a[0] - pos[0], a[1] - pos[1])
    }

    /** Cetak [groups] satu per satu, bagian terdekat dulu; mengembalikan posisi nozzle terakhir. */
    private fun emitGroups(groups: List<Group>, start: DoubleArray, out: MutableList<ExtrusionPath>): DoubleArray {
        var pos = start
        val remaining = groups.toMutableList()
        while (remaining.isNotEmpty()) {
            var best = 0; var bestD = Double.MAX_VALUE
            for (k in remaining.indices) {
                val g = remaining[k]
                if (boxDist(g.box, pos) >= bestD) continue
                for (b in g.batches) for (l in b.lines) {
                    val d = min(hypot(l[0] - pos[0], l[1] - pos[1]), hypot(l[l.size - 2] - pos[0], l[l.size - 1] - pos[1]))
                    if (d < bestD) { bestD = d; best = k }
                }
            }
            pos = emit(remaining.removeAt(best).batches, pos, out)
        }
        return pos
    }

    private fun boxDist(e: Envelope, p: DoubleArray): Double {
        if (e.isNull) return Double.MAX_VALUE
        return hypot(max(0.0, max(e.minX - p[0], p[0] - e.maxX)), max(0.0, max(e.minY - p[1], p[1] - e.maxY)))
    }

    /** Kontur layer yang disederhanakan untuk animasi progres (jumlah titik dibatasi). */
    private fun outlineOf(g: Geometry, z: Double): LayerOutline {
        if (g.isEmpty) return LayerOutline(z.toFloat(), emptyList())
        var tol = 0.25
        var simple = DouglasPeuckerSimplifier.simplify(g, tol)
        while (simple.numPoints > OUTLINE_POINTS && tol < 16) {
            tol *= 2
            simple = DouglasPeuckerSimplifier.simplify(g, tol)
        }
        return LayerOutline(z.toFloat(), geo.rings(simple).map { r -> FloatArray(r.size) { r[it].toFloat() } })
    }

    // ---------- Dinding ----------

    private fun walls(poly: Geometry, layer: Int, h: Double, count: Int): Island {
        // Layer pertama memakai garis lebih lebar; area yang terlalu sempit untuknya (mis. goresan huruf warna lain yang
        // menghadap plat) tetap diberi dinding dengan garis biasa, bukan dibuang menjadi lubang tanpa garis tepi.
        var narrow = false
        var prev = geo.offset(poly, -(if (layer == 0) v.widths.firstLayer else v.widths.outerWall) / 2)
        if (prev.isEmpty && layer == 0) {
            prev = geo.offset(poly, -v.widths.outerWall / 2)
            narrow = true
        }
        if (prev.isEmpty) return Island(emptyList(), geo.empty, poly)
        val first = layer == 0 && !narrow
        val w0 = if (first) v.widths.firstLayer else v.widths.outerWall
        val wi = if (first) v.widths.firstLayer else v.widths.innerWall
        val wf = if (first) v.widths.firstLayer else v.widths.solidInfill
        val loops = ArrayList<List<DoubleArray>>()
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
        val overlap = v.infillWallOverlap / 100.0 * wf
        val infill = geo.offset(prev, -((spacing(lastW, h) + spacing(wf, h)) / 2 - overlap))
        return Island(loops, infill, poly, narrow = narrow)
    }

    /**
     * Titik awal (seam) kontur. Dinding luar: titik di atas overhang (garis ≥ 25 % menggantung) dihindari, karena
     * gumpalan awal/akhir garis di sana tidak bertumpu dan merusak permukaan yang melebar ke atas.
     */
    private fun seamIndex(ring: DoubleArray, pos: DoubleArray, layer: Int, lower: OverhangMap? = null, width: Double = 0.0): Int {
        val n = ring.size / 2
        fun score(k: Int): Double = when (v.seam) {
            SeamMode.BACK -> ring[2 * k + 1] + 1e-3 * ring[2 * k]
            SeamMode.ALIGNED -> ring[2 * k] + ring[2 * k + 1]
            SeamMode.NEAREST -> -hypot(ring[2 * k] - pos[0], ring[2 * k + 1] - pos[1])
            SeamMode.RANDOM -> 0.0
        }
        val pick = if (v.seam == SeamMode.RANDOM) Random(layer * 7919 + n).nextInt(n) else (0 until n).maxBy { score(it) }
        if (lower == null || lower.degree(ring[2 * pick], ring[2 * pick + 1], width) < SEAM_AVOID_DEGREE) return pick
        // Titik bertumpu terbaik menurut aturan seam yang sama (acak: terdekat dari pilihan acak).
        var best = -1; var bestScore = -Double.MAX_VALUE
        for (k in 0 until n) {
            if (lower.degree(ring[2 * k], ring[2 * k + 1], width) >= SEAM_AVOID_DEGREE) continue
            val sc = if (v.seam == SeamMode.RANDOM) -hypot(ring[2 * k] - ring[2 * pick], ring[2 * k + 1] - ring[2 * pick + 1]) else score(k)
            if (sc > bestScore) { bestScore = sc; best = k }
        }
        return if (best >= 0) best else pick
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

    /**
     * Semua pulau layer, atau hanya pulau alat [tool] (multi-warna), satu per satu mulai dari yang terdekat:
     * dinding lalu isian pulau itu, baru pindah ke pulau berikutnya (nozzle tidak bolak-balik antar pulau per fitur).
     */
    private fun islandPaths(lg: LayerGeom, layer: Int, prep: LayerPrep, start: DoubleArray, tool: Int?, out: MutableList<ExtrusionPath>): DoubleArray {
        var pos = start
        val remaining = lg.islands.indices.filterTo(ArrayList()) { tool == null || lg.islands[it].tool == tool }
        while (remaining.isNotEmpty()) {
            val k = nearestIsland(lg.islands, remaining, pos)
            val idx = remaining.removeAt(k)
            pos = islandWalls(lg.islands[idx], layer, prep.lower, pos, out)
            pos = emit(prep.islandInfill[idx], pos, out)
        }
        return emit(prep.loose.getOrElse(tool ?: 0) { emptyList() }, pos, out)
    }

    /** Indeks (di [candidates]) pulau yang konturnya paling dekat ke [pos]; batas pulau memangkas hitungan. */
    private fun nearestIsland(islands: List<Island>, candidates: List<Int>, pos: DoubleArray): Int {
        var best = 0; var bestD = Double.MAX_VALUE
        for (k in candidates.indices) {
            val isl = islands[candidates[k]]
            if (boxDist(isl.box, pos) >= bestD) continue
            for (r in isl.loops[0]) {
                val d = nearestDist(r, pos)
                if (d < bestD) { bestD = d; best = k }
            }
        }
        return best
    }

    /** Dinding satu pulau ditambahkan ke [out]; mengembalikan posisi nozzle terakhir. */
    private fun islandWalls(island: Island, layer: Int, lower: OverhangMap?, start: DoubleArray, out: MutableList<ExtrusionPath>): DoubleArray {
        var pos = start
        val vase = v.spiralVase && layer >= max(v.bottomLayers, 1)
        val depthOrder: List<Int> = when {
            v.wallOrder == WallOrder.OUTER_INNER -> island.loops.indices.toList()
            v.wallOrder == WallOrder.INNER_OUTER_INNER && island.loops.size >= 3 ->
                (island.loops.size - 1 downTo 2).toList() + listOf(0, 1)
            else -> (island.loops.size - 1 downTo 0).toList()
        }
        for (depth in depthOrder) {
            val feature = if (depth == 0) Feature.OUTER_WALL else Feature.INNER_WALL
            val width = when {
                layer == 0 && !island.narrow -> v.widths.firstLayer
                depth == 0 -> v.widths.outerWall
                else -> v.widths.innerWall
            }
            val rings = island.loops[depth].toMutableList()
            while (rings.isNotEmpty()) {
                val ring = rings.minBy { r -> nearestDist(r, pos) }
                rings.remove(ring)
                val idx = if (vase) nearestIndex(ring, pos) else seamIndex(ring, pos, layer, if (depth == 0) lower else null, width)
                // Seam dinding dalam digeser mundur sesuai kedalamannya (staggered inner seams), jadi awal/akhir garis
                // tidak menumpuk di sudut yang sama dengan seam dinding luar dan sudut tetap padat.
                val (r, k) = if (!vase && depth > 0 && staggerSeams) shiftedStart(ring, idx, depth * INNER_SEAM_SHIFT) else ring to idx
                val closed = if (vase) closedFrom(r, k, 0.0) else closedFrom(r, k, width)
                if (vase) {
                    out += ExtrusionPath(Feature.OUTER_WALL, closed, width, spiral = true)
                } else {
                    out += splitOverhang(closed, feature, width, lower)
                }
                pos = doubleArrayOf(closed[closed.size - 2], closed[closed.size - 1])
            }
        }
        return pos
    }

    /** Seam sejajar di sudut/belakang (Aligned, Back): seam dinding dalam perlu digeser supaya tidak menumpuk. */
    private val staggerSeams = v.seam == SeamMode.ALIGNED || v.seam == SeamMode.BACK

    /**
     * Titik awal kontur [ring] digeser mundur sejauh [shift] mm dari titik [idx] (paling banyak ¼ keliling): bila jatuh
     * di tengah ruas, titik baru disisipkan. Mengembalikan ring (mungkin dengan titik tambahan) dan indeks awal barunya.
     */
    private fun shiftedStart(ring: DoubleArray, idx: Int, shift: Double): Pair<DoubleArray, Int> {
        val n = ring.size / 2
        if (n < 3) return ring to idx
        var perimeter = 0.0
        for (k in 0 until n) perimeter += hypot(ring[2 * ((k + 1) % n)] - ring[2 * k], ring[2 * ((k + 1) % n) + 1] - ring[2 * k + 1])
        var left = min(shift, perimeter / 4)
        var k = idx
        while (true) {
            val p = (k - 1 + n) % n
            val len = hypot(ring[2 * k] - ring[2 * p], ring[2 * k + 1] - ring[2 * p + 1])
            if (len >= left - 1e-9) {
                if (len - left < 0.05) return ring to p
                if (left < 0.05) return ring to k
                // Sisipkan titik di ruas p→k, sejauh [left] sebelum k.
                val f = (len - left) / len
                val x = ring[2 * p] + (ring[2 * k] - ring[2 * p]) * f
                val y = ring[2 * p + 1] + (ring[2 * k + 1] - ring[2 * p + 1]) * f
                val out = DoubleArray(ring.size + 2)
                System.arraycopy(ring, 0, out, 0, 2 * (p + 1))
                out[2 * (p + 1)] = x; out[2 * (p + 1) + 1] = y
                System.arraycopy(ring, 2 * (p + 1), out, 2 * (p + 2), ring.size - 2 * (p + 1))
                return out to p + 1
            }
            left -= len
            k = p
            if (k == idx) return ring to idx
        }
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

    /**
     * Dinding dibagi menurut tingkat gantung terhadap layer bawah ([OverhangMap]): bagian yang ≥ 10 % lebar garisnya
     * menggantung menjadi "Overhang wall" dengan kecepatan bertingkat (makin menggantung makin lambat, kipas penuh).
     * Tingkat dihaluskan di sepanjang garis supaya kecepatan tidak naik-turun tiap milimeter (permukaan yang melebar ke
     * atas tetap rata): nozzle sudah melambat sedikit sebelum masuk overhang, dan potongan pendek ikut tetangganya.
     */
    private fun splitOverhang(path: DoubleArray, feature: Feature, width: Double, lower: OverhangMap?): List<ExtrusionPath> {
        if (lower == null) return listOf(ExtrusionPath(feature, path, width))
        val dense = densify(path, OVERHANG_STEP)
        val n = dense.size / 2
        if (n < 2) return listOf(ExtrusionPath(feature, path, width))
        val raw = IntArray(n - 1) { k ->
            lower.degree((dense[2 * k] + dense[2 * k + 2]) / 2, (dense[2 * k + 1] + dense[2 * k + 3]) / 2, width)
        }
        if (raw.all { it == 0 }) return listOf(ExtrusionPath(feature, path, width))
        val len = DoubleArray(n - 1) { k -> hypot(dense[2 * k + 2] - dense[2 * k], dense[2 * k + 3] - dense[2 * k + 1]) }
        val deg = smoothDegrees(raw, len)
        val runs = ArrayList<ExtrusionPath>()
        val cur = DoubleList(); cur.add(dense[0]); cur.add(dense[1])
        var d = deg[0]
        fun flush() {
            if (cur.size >= 4) runs += ExtrusionPath(if (d == 0) feature else Feature.OVERHANG_WALL, dropCollinear(cur.toArray()), width, overhang = d)
        }
        for (k in 0 until n - 1) {
            if (deg[k] != d) {
                flush()
                cur.clear(); cur.add(dense[2 * k]); cur.add(dense[2 * k + 1])
                d = deg[k]
            }
            cur.add(dense[2 * k + 2]); cur.add(dense[2 * k + 3])
        }
        flush()
        return runs
    }

    /**
     * Penghalusan tingkat overhang per segmen: (1) tiap segmen memakai tingkat tertinggi dalam ±[OVERHANG_LEAD] mm
     * (melambat sebelum overhang, tidak buru-buru cepat sesudahnya); (2) potongan lebih pendek dari [OVERHANG_MIN_RUN]
     * yang lebih cepat dari kedua tetangganya diturunkan ke tetangga yang lebih cepat di antara keduanya.
     */
    private fun smoothDegrees(raw: IntArray, len: DoubleArray): IntArray {
        val m = raw.size
        val out = IntArray(m)
        for (k in 0 until m) {
            var best = raw[k]
            var a = 0.0; var j = k - 1
            while (j >= 0 && a < OVERHANG_LEAD) { best = max(best, raw[j]); a += len[j]; j-- }
            a = 0.0; j = k + 1
            while (j < m && a < OVERHANG_LEAD) { best = max(best, raw[j]); a += len[j]; j++ }
            out[k] = best
        }
        // Potongan pendek di antara dua bagian yang lebih lambat.
        var changed = true
        var guard = 0
        while (changed && guard++ < 8) {
            changed = false
            var k = 0
            while (k < m) {
                var e = k
                var l = 0.0
                while (e < m && out[e] == out[k]) { l += len[e]; e++ }
                if (k > 0 && e < m && l < OVERHANG_MIN_RUN && out[k] < out[k - 1] && out[k] < out[e]) {
                    val to = min(out[k - 1], out[e])
                    for (q in k until e) out[q] = to
                    changed = true
                }
                k = e
            }
        }
        return out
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

    /** Bagian yang tertutup [k] layer di atas [i] ([slices] = penampang tiap layer). */
    private fun coverAbove(slices: List<Geometry>, i: Int, k: Int): Geometry {
        var acc: Geometry? = null
        for (j in i + 1..i + k) {
            if (j >= slices.size) return geo.empty
            acc = if (acc == null) slices[j] else geo.inter(acc, slices[j])
            if (acc.isEmpty) return acc
        }
        return acc ?: geo.empty
    }

    private fun coverBelow(slices: List<Geometry>, i: Int, k: Int): Geometry {
        var acc: Geometry? = null
        for (j in i - 1 downTo i - k) {
            if (j < 0) return geo.empty
            acc = if (acc == null) slices[j] else geo.inter(acc, slices[j])
            if (acc.isEmpty) return acc
        }
        return acc ?: geo.empty
    }

    /** Isian layer [i]: satu daftar batch per alat (satu daftar untuk cetak satu warna). */
    /** Isian satu alat: batch jalur dan area isian jarangnya (tempat sisa warna lama boleh dibuang). */
    private class ToolFill(val batches: List<Batch>, val sparse: Geometry)

    private fun infillBatches(layers: List<LayerGeom>, i: Int, topCount: Int, bottomCount: Int, sliceAt: List<Geometry>): List<ToolFill> {
        val lg = layers[i]
        val areas = lg.toolInfill?.toList() ?: listOf(lg.infill)
        if (areas.all { it.isEmpty }) return areas.map { ToolFill(emptyList(), geo.empty) }
        // Atap/alas dihitung dari penampang gabungan, jadi sama untuk semua warna.
        val cover = lg.cover ?: geo.inter(coverAbove(sliceAt, i, topCount), coverBelow(sliceAt, i, bottomCount))
        return areas.map { a -> if (a.isEmpty) ToolFill(emptyList(), geo.empty) else infillFor(layers, i, a, cover) }
    }

    /** [cover] = bagian yang tertutup layer atas & bawah; di luar itu isian padat (atap/alas). */
    private fun infillFor(layers: List<LayerGeom>, i: Int, a: Geometry, cover: Geometry): ToolFill {
        val lg = layers[i]
        val h = lg.h
        val first = i == 0
        val solidW = if (first) v.widths.firstLayer else v.widths.solidInfill
        val topW = v.widths.topSurface
        val sparseW = if (first) v.widths.firstLayer else v.widths.sparseInfill
        val angle = if (i % 2 == 0) 45.0 else 135.0

        val solid = if (density >= 0.999 || infillPattern == null) a else geo.diff(a, cover)
        val topSurface = if (i + 1 < layers.size) geo.clean(geo.inter(geo.diff(a, layers[i + 1].slice), solid), minArea = 0.5) else solid
        val lower = if (!first) layers[i - 1].slice else null
        val bridgeCore = if (lower != null) geo.clean(geo.diff(geo.inter(geo.diff(a, lower), solid), topSurface), minArea = 1.0) else geo.empty
        // Jembatan diperpanjang ke tumpuan agar ujung garis tertanam (bridge anchor).
        val bridge = if (bridgeCore.isEmpty) bridgeCore else geo.clean(geo.diff(geo.inter(geo.offset(bridgeCore, BRIDGE_ANCHOR), a), topSurface), minArea = 1.0)
        val internal = geo.diff(geo.diff(solid, topSurface), bridge)
        val sparse = geo.clean(geo.diff(geo.diff(a, solid), bridge), minArea = 0.5)

        // Ujung garis isian yang berhenti di dinding diperpanjang masuk ke dinding (lihat Fill.extendEnds).
        val wallEdges = Fill.EdgeIndex(geo.rings(a))
        val outerEdges = HashMap<Double, Fill.EdgeIndex>()
        fun anchored(lines: List<DoubleArray>, w: Double): List<DoubleArray> {
            if (lines.isEmpty()) return lines
            val reach = Fill.END_REACH * spacing(w, h)
            val outer = outerEdges.getOrPut(reach) { Fill.EdgeIndex(geo.rings(geo.offsetRound(a, reach))) }
            return Fill.extendEnds(lines, wallEdges, outer, reach)
        }
        val out = ArrayList<Batch>()
        // Jembatan: garis membentang dari tumpuan ke tumpuan.
        for (p in geo.polygons(bridge)) {
            out += Batch(Fill.hatch(geo, p, bridgeAngle(p, lower!!, angle), spacing(v.nozzle, h)), Feature.BRIDGE, v.nozzle)
        }
        // Layer pertama memakai pola permukaan bawah; layer lain pola isian padat dalam.
        val solidFeature = if (first) Feature.BOTTOM else Feature.SOLID
        val solidPattern = if (first) surf.bottom else surf.internal
        out += Batch(anchored(Infill.solidLines(geo, solidPattern, internal, angle, spacing(solidW, h)), solidW), solidFeature, solidW, Infill.ordersSolid(solidPattern))
        if (!sparse.isEmpty && density > 0.001 && infillPattern != null) {
            out += Batch(
                anchored(Infill.sparseLines(geo, infillPattern, sparse, i, lg.z, sparseW, density, zones?.get(i)), sparseW),
                Feature.SPARSE, sparseW, Infill.ordersSparse(infillPattern),
            )
        }
        val tw = if (first) v.widths.firstLayer else topW
        if (!topSurface.isEmpty) {
            val topPattern = if (first) surf.bottom else surf.top
            out += Batch(anchored(Infill.solidLines(geo, topPattern, topSurface, angle, spacing(tw, h)), tw), if (first) Feature.BOTTOM else Feature.TOP, tw, Infill.ordersSolid(topPattern))
        }
        if (!first) {
            val ironRegion = when (ironType) {
                IroningType.OFF -> geo.empty
                IroningType.TOP -> topSurface
                IroningType.TOPMOST -> if (i == layers.size - 1) topSurface else geo.empty
                IroningType.ALL_SOLID -> geo.union(topSurface, internal)
            }
            if (!ironRegion.isEmpty) {
                out += Batch(Infill.ironing(geo, surf.ironingPattern, geo.offset(ironRegion, -tw * 0.5), angle + 90, ironSpacing), Feature.IRONING, tw)
            }
        }
        return ToolFill(out, if (density > 0.001 && infillPattern != null) sparse else geo.empty)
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

    // ---------- Skirt & brim ----------

    /** Skirt (2 putaran) dan brim di sekeliling [base] pada layer pertama yang dicetak. */
    private fun adhesion(base: Geometry, h: Double, allowBrim: Boolean, extra: Geometry? = null): List<ExtrusionPath> {
        val out = ArrayList<ExtrusionPath>()
        val w = v.widths.firstLayer
        val sp = spacing(w, h)
        // Siluet tanpa lubang.
        val shells = geo.polygons(base).map { geo.gf.createPolygon(it.exteriorRing.coordinates) }
        var footprint: Geometry = shells.fold(geo.empty) { acc, p -> geo.union(acc, p) }
        val brimMm = when {
            !allowBrim -> 0.0
            settings.brim == BrimMode.OFF -> 0.0
            settings.brim == BrimMode.ON -> 5.0
            else -> v.brimMm.toDouble()
        }
        if (!allowBrim && settings.brim == BrimMode.ON) warnings += "Brim dilewati karena raft aktif (raft sudah menahan model)."
        val brimPaths = ArrayList<ExtrusionPath>()
        if (brimMm > 0) {
            val loops = max(1, (brimMm / sp).roundToInt())
            for (k in loops - 1 downTo 0) {
                val g = geo.offsetRound(footprint, v.brimObjectGap + w / 2 + k * sp)
                for (r in geo.rings(g)) brimPaths += ExtrusionPath(Feature.BRIM, r + doubleArrayOf(r[0], r[1]), w)
            }
            footprint = geo.offsetRound(footprint, v.brimObjectGap + loops * sp)
        }
        // Skirt: 2 putaran, 5 mm dari model/brim/raft (sesuai lembar setting), juga mengelilingi support & foot di plat.
        if (extra != null && !extra.isEmpty) footprint = geo.union(footprint, extra)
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

    // ---------- Raft ----------

    /** Area raft: jejak layer pertama model + support di layer itu, diperluas (raft expansion), dibatasi plat. */
    private fun raftArea(first: LayerGeom, support: SupportPlan?): Geometry {
        var base: Geometry = geo.polygons(first.slice).fold(geo.empty) { acc, p -> geo.union(acc, geo.gf.createPolygon(p.exteriorRing.coordinates)) }
        support?.area?.get(0)?.let { base = geo.union(base, it) }
        val grown = geo.offsetRound(base, so.raftExpansion.coerceIn(0.0, 10.0))
        val plate = geo.gf.toGeometry(org.locationtech.jts.geom.Envelope(2.0, K2Pro.BUILD_X - 2.0, 2.0, K2Pro.BUILD_Y - 2.0))
        return geo.clean(geo.inter(grown, plate), minArea = 1.0)
    }

    /** Layer raft: dasar renggang + keliling, tengah bersilang, paling atas rapat sebagai alas model. */
    private fun raftPaths(area: Geometry, r: Int, count: Int, h: Double, start: DoubleArray): List<ExtrusionPath> {
        val out = ArrayList<ExtrusionPath>()
        val w = if (r == 0) v.widths.firstLayer else v.widths.support
        val sp = spacing(w, h)
        if (r == 0) for (ring in geo.rings(geo.offset(area, -w / 2))) out += ExtrusionPath(Feature.SUPPORT, ring + doubleArrayOf(ring[0], ring[1]), w)
        val inner = if (r == 0) geo.offset(area, -w) else area
        val top = r == count - 1
        val angle = if (r % 2 == 0) 45.0 else 135.0
        val pitch = when {
            top -> sp
            r == 0 -> sp * 1.6
            else -> sp * 2.2
        }
        val feature = if (top) Feature.SUPPORT_INTERFACE else Feature.SUPPORT
        val from = out.lastOrNull()?.let { endOf(it) } ?: start
        Fill.orderPolylines(Fill.hatch(geo, inner, angle, pitch), from).forEach { out += ExtrusionPath(feature, it, w) }
        return out
    }

    // ---------- Support ----------

    /** Support per layer model: [area] = seluruh support, dipecah jadi isi [body], atap [roof], alas [floor]. */
    private class SupportPlan(
        val area: List<Geometry>,
        val body: List<Geometry>,
        val roof: List<Geometry>,
        val floor: List<Geometry>,
        /** Support foot per layer (kosong di atas layer foot). */
        val foot: List<Geometry>,
    )

    private class TreeNode(var x: Double, var y: Double, var depth: Double)

    private fun buildSupport(layers: List<LayerGeom>, lanes: Lanes, progress: (SliceProgress) -> Unit, cancelled: () -> Boolean): SupportPlan {
        val n = layers.size
        val lh = v.layerHeight
        val threshold = so.thresholdAngle.coerceIn(SupportOptions.THRESHOLD_RANGE)
        val minOverhang = if (so.removeSmallOverhangs) 1.5 else 0.3
        // Tree & Pillar memakai simpul yang turun ke plat; Pillar = tiang tegak berdiameter tetap.
        val pillar = so.type == SupportType.NORMAL && so.style == SupportStyle.PILLAR
        val treeMode = so.type == SupportType.TREE || pillar
        val hybrid = treeMode && so.style == SupportStyle.TREE_HYBRID
        fun report(f: Float, done: Int) = progress(SliceProgress(0.45f + 0.1f * f, SliceStage.SUPPORT, done, n))

        // 1. Overhang (paralel per layer): bagian layer yang menjorok lebih dari h / tan(threshold) dari layer bawahnya,
        //    langsung dipecah menjadi area support normal dan ujung tree.
        class Over(val any: Boolean, val normal: Geometry, val tree: Geometry, val skippedBridges: Int)
        val none = Over(false, geo.empty, geo.empty, 0)
        val over = lanes.map(n, cancelled, onDone = { if (it % 8 == 0) report(0.3f * it / n, it) }) { i ->
            if (i == 0) return@map none
            val d = layers[i].h / tan(threshold * PI / 180)
            var o = if (enforcersOnly) geo.empty else geo.clean(geo.diff(layers[i].slice, geo.offsetRound(layers[i - 1].slice, d)), minArea = minOverhang)
            var skipped = 0
            if (!so.supportBridges && !o.isEmpty) {
                val parts = geo.polygons(o)
                val kept = parts.filterNot { isShortBridge(it, layers[i - 1].slice, d) }
                skipped = parts.size - kept.size
                o = multi(kept)
            }
            if (marks.isNotEmpty()) {
                // Penguat: semua bagian layer di dalam bola penguat yang tidak tepat di atas layer bawahnya
                // (sudut overhang diabaikan). Penghalang: overhang di dalam bola penghalang dibuang.
                markDisks(layers[i].z, enforce = true)?.let { disk ->
                    val forced = geo.clean(geo.diff(geo.inter(layers[i].slice, disk), geo.offsetRound(layers[i - 1].slice, ENFORCE_TOLERANCE)), minArea = 0.1)
                    if (!forced.isEmpty) o = if (o.isEmpty) forced else geo.union(o, forced)
                }
                if (!o.isEmpty) markDisks(layers[i].z, enforce = false)?.let { disk -> o = geo.clean(geo.diff(o, disk), minArea = 0.1) }
            }
            when {
                o.isEmpty -> Over(false, geo.empty, geo.empty, skipped)
                !treeMode -> Over(true, normalShape(o), geo.empty, skipped)
                !hybrid -> Over(true, geo.empty, o, skipped)
                else -> {
                    // Hybrid: overhang datar yang luas → support normal; sisanya → cabang tree.
                    val (big, small) = geo.polygons(o).partition { it.area >= HYBRID_AREA && MinimumDiameter(it).length >= HYBRID_WIDTH }
                    Over(true, normalShape(multi(big)), multi(small), skipped)
                }
            }
        }
        val bridgesSkipped = over.sumOf { it.skippedBridges }
        // Layer di atas overhang tertinggi tidak pernah butuh support.
        val top = over.indexOfLast { it.any }.coerceAtLeast(0)

        val gap = if (topZ <= 1e-6) 0 else max(1, (topZ / lh).roundToInt())
        val bottomGap = (bottomZ / lh).roundToInt()
        // Jejak model dari bawah ("hanya di plat"): support tidak boleh berdiri di atas model.
        val footprint = if (so.onPlateOnly && top > 0) {
            val acc = ArrayList<Geometry>(top)
            var cur: Geometry = geo.empty
            for (i in 0 until top) {
                cur = geo.clean(geo.union(cur, layers[i].slice), tol = 0.05)
                acc += cur
            }
            acc
        } else null
        // 2. Area terlarang per layer (paralel): model + jarak XY + layer di bawahnya (jarak Z bawah),
        //    atau seluruh bayangan model bila support hanya dari plat.
        val blocked = lanes.map(top, cancelled, onDone = { if (it % 8 == 0) report(0.3f + 0.2f * it / max(1, top), it) }) { j ->
            if (footprint != null) {
                geo.offsetRound(footprint[j], xyGap)
            } else {
                var b = geo.offsetRound(layers[j].slice, xyGap)
                for (m in 1..bottomGap) if (j - m >= 0) b = geo.union(b, layers[j - m].slice)
                b
            }
        }
        fun carve(j: Int, g: Geometry): Geometry = if (g.isEmpty) g else geo.clean(geo.diff(g, blocked[j]), minArea = 0.3, tol = 0.05)
        // Tree: rintangan yang dihindari cabang per layer (paralel), dipakai saat simpul turun satu layer.
        val avoid = if (treeMode) {
            lanes.map(top, cancelled) { j -> Obstacle(footprint?.get(j) ?: layers[j].slice, xyGap + 0.5) }
        } else emptyList()

        // Tree support: simpul cabang turun dari ujung di bawah overhang menuju plat.
        val tree = so.tree
        val tipR = (tree.tipDiameter / 2).coerceIn(0.2, 2.0)
        val branchR = (tree.branchDiameter / 2).coerceIn(tipR, 6.0)
        val maxMove = if (pillar) 0.0 else lh * tan(tree.branchAngle.coerceIn(10, 75) * PI / 180)
        val tipSpacing = tree.branchDistance.coerceIn(1.0, 20.0)
        val rMax = if (pillar) branchR else branchR * 2.5
        val minR = v.widths.support
        // Organic menebal lebih cepat dan menarik cabang dari jarak lebih jauh sehingga menyatu jadi batang besar.
        val growth = if (so.style == SupportStyle.ORGANIC) ORGANIC_GROWTH else TREE_GROWTH
        val attract = when {
            pillar -> 0.0
            so.style == SupportStyle.ORGANIC -> tipSpacing * 5
            else -> tipSpacing * 3
        }
        fun radius(depth: Double) =
            if (pillar) branchR else min(rMax, tipR + (branchR - tipR) * min(1.0, depth / 3.0) + max(0.0, depth - 3.0) * growth)
        var nodes = ArrayList<TreeNode>()
        val pendingTips = HashMap<Int, ArrayList<DoubleArray>>()
        val roofArea = Array(n) { geo.empty }
        var droppedBranches = 0

        // 3. Turun dari atas ke bawah (berurutan, ringan): kolom normal + gerak simpul tree.
        //    Lingkaran cabang tiap layer hanya dicatat; penggabungannya dikerjakan paralel di langkah 4.
        val normal = Array(n) { geo.empty }
        val circles = arrayOfNulls<DoubleArray>(n)
        var normalPrev: Geometry = geo.empty
        for (j in top - 1 downTo 0) {
            if (cancelled()) throw CancellationException()
            val src = j + 1 + gap
            // Normal: kolom turun lurus dari overhang.
            var need = normalPrev
            if (src < n) need = geo.union(need, over[src].normal)
            normalPrev = carve(j, need)
            normal[j] = normalPrev
            if (treeMode) {
                if (src < n && !over[src].tree.isEmpty) {
                    for (p in geo.polygons(over[src].tree)) {
                        for (m in 0 until topIface) if (j - m >= 0) roofArea[j - m] = geo.union(roofArea[j - m], p)
                        val start = j - topIface
                        if (start >= 0) pendingTips.getOrPut(start) { ArrayList() }.addAll(tipPoints(p, tipSpacing, tipR))
                    }
                }
                pendingTips.remove(j)?.let { tips ->
                    for (t in tips) {
                        if (nodes.size >= MAX_TREE_NODES) break
                        val near = nodes.any { hypot(it.x - t[0], it.y - t[1]) < radius(it.depth) + tipSpacing * 0.5 }
                        if (!near) nodes.add(TreeNode(t[0], t[1], 0.0))
                    }
                }
                if (nodes.isNotEmpty()) {
                    circles[j] = DoubleArray(nodes.size * 3).also { c ->
                        nodes.forEachIndexed { k, it -> c[3 * k] = it.x; c[3 * k + 1] = it.y; c[3 * k + 2] = max(radius(it.depth), minR) }
                    }
                }
                if (j > 0) {
                    val stepped = stepTree(nodes, avoid[j - 1], footprint != null, maxMove, attract, rMax, ::radius)
                    droppedBranches += stepped.second
                    nodes = stepped.first
                }
            }
            if (j % 8 == 0) report(0.5f + 0.2f * (top - j) / max(1, top), top - j)
        }

        // 4. Per layer (paralel): gabung cabang tree, lalu pecah jadi atap (top interface), alas (bottom interface) dan isi.
        class Part(val area: Geometry, val body: Geometry, val roof: Geometry, val floor: Geometry)
        val nothing = Part(geo.empty, geo.empty, geo.empty, geo.empty)
        val parts = lanes.map(n, cancelled, onDone = { if (it % 8 == 0) report(0.7f + 0.3f * it / n, it) }) { j ->
            if (j >= top) return@map nothing
            val c = circles[j]
            val treeRegion = if (!treeMode) geo.empty else {
                val branches = if (c == null) geo.empty else UnaryUnionOp.union(List(c.size / 3) { k -> geo.gf.createPoint(Coordinate(c[3 * k], c[3 * k + 1])).buffer(c[3 * k + 2], 3) })
                carve(j, geo.union(branches, roofArea[j]))
            }
            val sup = geo.union(normal[j], treeRegion)
            if (sup.isEmpty) return@map nothing
            var roof: Geometry = geo.empty
            var floor: Geometry = geo.empty
            if (topIface > 0) {
                var above: Geometry = geo.empty
                for (m in 1..topIface) { val k = j + gap + m; if (k < n) above = geo.union(above, layers[k].slice) }
                roof = geo.clean(geo.inter(sup, geo.offsetRound(above, 0.5)), minArea = 0.5)
            }
            if (bottomIface > 0 && !so.onPlateOnly) {
                var below: Geometry = geo.empty
                for (m in 1..bottomIface) { val k = j - bottomGap - m; if (k >= 0) below = geo.union(below, layers[k].slice) }
                if (!below.isEmpty) floor = geo.clean(geo.diff(geo.inter(sup, below), roof), minArea = 0.5)
            }
            Part(sup, geo.clean(geo.diff(geo.diff(sup, roof), floor), minArea = 0.5), roof, floor)
        }
        // 5. Support foot: alas padat tipis di plat di bawah support. Bentuknya dari support yang menyentuh plat,
        //    diperlebar [SupportOptions.footMargin] dan kaki yang berdekatan disambung, tetap berjarak XY dari model.
        val footCount = if (so.raftLayers > 0) 0 else so.footLayers.coerceIn(SupportOptions.FOOT_RANGE).coerceAtMost(top)
        val foot = Array(n) { geo.empty }
        if (footCount > 0 && !parts[0].area.isEmpty) {
            val margin = so.footMargin.coerceIn(SupportOptions.FOOT_MARGIN_RANGE)
            val join = if (so.footConnect) SupportOptions.FOOT_JOIN else 0.0
            val base = parts[0].area
            val pad = if (join > 0) geo.offsetRound(geo.offsetRound(base, join + margin), -join) else geo.offsetRound(base, margin)
            for (j in 0 until footCount) foot[j] = geo.clean(geo.diff(pad, blocked[j]), minArea = 1.0)
        }
        if (so.footLayers > 0 && so.raftLayers > 0) warnings += "Support foot dilewati karena raft aktif (raft sudah menjadi alas)."
        val area = parts.mapIndexed { j, p -> if (foot[j].isEmpty) p.area else geo.union(p.area, foot[j]) }
        val body = parts.mapIndexed { j, p -> if (foot[j].isEmpty) p.body else geo.clean(geo.diff(p.body, foot[j]), minArea = 0.5) }
        when {
            over.none { it.any } -> warnings += "Tidak ada overhang yang lebih landai dari $threshold° yang butuh support."
            so.onPlateOnly && parts.all { it.area.isEmpty } ->
                warnings += "Overhang hanya ada di atas permukaan model, jadi tidak diberi support (On build plate only aktif)."
            so.onPlateOnly -> warnings += "Support hanya dibuat dari plat (On build plate only)."
        }
        if (marks.isNotEmpty()) {
            val e = marks.count { it.enforce }; val b = marks.size - e
            warnings += "Support lukis diterapkan: " + listOfNotNull(
                if (e > 0) "$e titik penguat" else null,
                if (b > 0) "$b titik penghalang" else null,
            ).joinToString(" & ") + if (enforcersOnly) " (support otomatis mati: hanya area penguat yang diberi support)." else "."
        }
        if (bridgesSkipped > 0) warnings += "$bridgesSkipped jembatan ≤ ${MAX_BRIDGE.roundToInt()} mm dicetak tanpa support (Don't support bridges)."
        if (droppedBranches > 0) warnings += "$droppedBranches cabang tree dibuang karena tidak bisa mencapai plat tanpa menabrak model."
        return SupportPlan(area, body, parts.map { it.roof }, parts.map { it.floor }, foot.toList())
    }

    /** Irisan bola tanda support ([enforce] = penguat/penghalang) pada tinggi [z], null bila tidak ada. */
    private fun markDisks(z: Double, enforce: Boolean): Geometry? {
        var out: Geometry? = null
        for (m in marks) {
            if (m.enforce != enforce) continue
            val dz = z - m.z
            if (dz * dz > m.radius * m.radius) continue
            val r = sqrt(m.radius * m.radius - dz * dz).coerceAtLeast(0.5)
            val disk = geo.gf.createPoint(Coordinate(m.x, m.y)).buffer(r, 8)
            out = out?.let { geo.union(it, disk) } ?: disk
        }
        return out
    }

    /** Bentuk support normal: Grid = kolom cembung per pulau, Block = kolom cembung + 1 mm, Snug = persis overhang; lalu horizontal expansion. */
    private fun normalShape(o: Geometry): Geometry {
        if (o.isEmpty) return o
        val hull = so.style == SupportStyle.GRID || so.style == SupportStyle.BLOCK
        var g = if (hull) multi(geo.polygons(o).map { it.convexHull() as? Polygon ?: it }) else o
        if (so.style == SupportStyle.BLOCK) g = geo.offsetRound(g, BLOCK_MARGIN)
        val e = so.expansion.coerceIn(SupportOptions.EXPANSION_RANGE)
        if (e > 0) g = geo.offsetRound(g, e)
        return g
    }

    private fun multi(polys: List<Polygon>): Geometry = when (polys.size) {
        0 -> geo.empty
        1 -> polys[0]
        else -> UnaryUnionOp.union(polys)
    }

    /** Jembatan pendek: overhang bertumpu di ≥ 2 sisi dengan bentang ≤ [MAX_BRIDGE]. */
    private fun isShortBridge(p: Polygon, lower: Geometry, d: Double): Boolean {
        val anchors = geo.polygons(geo.inter(geo.offset(p, d + 1.0), lower)).filter { it.area > 0.2 }.sortedByDescending { it.area }
        if (anchors.size < 2) return false
        return anchors[0].distance(anchors[1]) <= MAX_BRIDGE
    }

    /** Titik ujung cabang: sepanjang tepi overhang + kisi di bagian dalam yang lebar. */
    private fun tipPoints(p: Polygon, spacing: Double, tipR: Double): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        val inset = geo.offset(p, -min(tipR, 0.3)).let { if (it.isEmpty) p else it }
        for (poly in geo.polygons(inset)) {
            val r = geo.coords(poly.exteriorRing.coordinates)
            val m = r.size / 2
            var carry = 0.0
            for (k in 0 until m) {
                val ax = r[2 * k]; val ay = r[2 * k + 1]
                val bx = r[(2 * k + 2) % r.size]; val by = r[(2 * k + 3) % r.size]
                val len = hypot(bx - ax, by - ay)
                var t = carry
                while (t < len) { out += doubleArrayOf(ax + (bx - ax) * t / len, ay + (by - ay) * t / len); t += spacing }
                carry = t - len
            }
        }
        val core = geo.offset(p, -spacing * 0.5)
        if (!core.isEmpty) {
            val prep = PreparedGeometryFactory.prepare(core)
            val env = core.envelopeInternal
            // Kisi global agar ujung dari layer berbeda sejajar dan mudah menyatu.
            var x = floor(env.minX / spacing) * spacing
            while (x <= env.maxX) {
                var y = floor(env.minY / spacing) * spacing
                while (y <= env.maxY) {
                    if (prep.contains(geo.gf.createPoint(Coordinate(x, y)))) out += doubleArrayOf(x, y)
                    y += spacing
                }
                x += spacing
            }
        }
        if (out.isEmpty()) p.interiorPoint.let { out += doubleArrayOf(it.x, it.y) }
        return out
    }

    /**
     * Turunkan simpul tree satu layer: gabungkan yang bersentuhan, tarik ke tetangga terdekat (≤ [maxMove] per layer),
     * dorong keluar dari model. Mengembalikan simpul baru + jumlah cabang yang dibuang.
     */
    /** Area yang harus dihindari cabang tree di satu layer: model (atau bayangannya) diperbesar [band]. */
    private inner class Obstacle(shape: Geometry, val band: Double) {
        private val area: Geometry? = if (shape.isEmpty) null else geo.offsetRound(shape, band)
        val prep = area?.let { PreparedGeometryFactory.prepare(it).also { p -> p.contains(geo.gf.createPoint(Coordinate(0.0, 0.0))) } }
        val edge: Geometry? = area?.boundary
    }

    private fun stepTree(
        nodes: List<TreeNode>,
        obstacle: Obstacle,
        plateOnly: Boolean,
        maxMove: Double,
        attract: Double,
        rMax: Double,
        radius: (Double) -> Double,
    ): Pair<ArrayList<TreeNode>, Int> {
        val lh = v.layerHeight
        // 1. Gabung simpul yang pusatnya masuk ke lingkaran simpul lain.
        val sorted = nodes.sortedBy { it.x }
        val alive = BooleanArray(sorted.size) { true }
        for (a in sorted.indices) {
            if (!alive[a]) continue
            val na = sorted[a]
            for (c in a + 1 until sorted.size) {
                val nc = sorted[c]
                if (nc.x - na.x > rMax) break
                if (!alive[c]) continue
                val reach = max(radius(na.depth), radius(nc.depth))
                if (hypot(nc.x - na.x, nc.y - na.y) <= reach) {
                    val wa = radius(na.depth).let { it * it }; val wc = radius(nc.depth).let { it * it }
                    na.x = (na.x * wa + nc.x * wc) / (wa + wc); na.y = (na.y * wa + nc.y * wc) / (wa + wc)
                    na.depth = max(na.depth, nc.depth)
                    alive[c] = false
                }
            }
        }
        val merged = sorted.filterIndexed { k, _ -> alive[k] }
        // 2. Tarik ke tetangga terdekat (dalam jarak [attract]) agar cabang menyatu menjadi batang.
        val moves = DoubleArray(merged.size * 2)
        val byX = merged.sortedBy { it.x }
        for ((k, node) in byX.withIndex()) {
            var best: TreeNode? = null
            var bestD = attract
            var l = k - 1
            while (l >= 0 && node.x - byX[l].x < bestD) { val d = hypot(byX[l].x - node.x, byX[l].y - node.y); if (d < bestD) { bestD = d; best = byX[l] }; l-- }
            var r = k + 1
            while (r < byX.size && byX[r].x - node.x < bestD) { val d = hypot(byX[r].x - node.x, byX[r].y - node.y); if (d < bestD) { bestD = d; best = byX[r] }; r++ }
            if (best != null && bestD > 1e-6) {
                val step = min(maxMove, bestD / 2)
                moves[2 * k] = (best.x - node.x) / bestD * step
                moves[2 * k + 1] = (best.y - node.y) / bestD * step
            }
        }
        // 3. Hindari model (atau bayangannya bila hanya di plat).
        val band = obstacle.band
        val avoidPrep = obstacle.prep
        val out = ArrayList<TreeNode>(byX.size)
        var dropped = 0
        for ((k, node) in byX.withIndex()) {
            var x = (node.x + moves[2 * k]).coerceIn(2.0, K2Pro.BUILD_X - 2.0)
            var y = (node.y + moves[2 * k + 1]).coerceIn(2.0, K2Pro.BUILD_Y - 2.0)
            if (avoidPrep != null) {
                val pt = geo.gf.createPoint(Coordinate(x, y))
                if (avoidPrep.contains(pt)) {
                    val nearest = DistanceOp.nearestPoints(obstacle.edge!!, pt)[0]
                    val d = hypot(nearest.x - x, nearest.y - y)
                    if (d <= band + maxMove + 1e-6) {
                        // Di pita jarak XY: geser keluar sedikit melewati tepi.
                        val ux = if (d > 1e-9) (nearest.x - x) / d else 1.0
                        val uy = if (d > 1e-9) (nearest.y - y) / d else 0.0
                        x = nearest.x + ux * 0.05; y = nearest.y + uy * 0.05
                    } else {
                        // Tertutup model: cabang bertumpu di model, atau dibuang bila harus sampai plat.
                        if (plateOnly) dropped++
                        continue
                    }
                }
            }
            out += TreeNode(x, y, node.depth + lh)
        }
        return out to dropped
    }

    private fun supportBatches(plan: SupportPlan, j: Int, h: Double, writerIndex: Int, z: Double): List<Batch> {
        val w = if (writerIndex == 0) v.widths.firstLayer else v.widths.support
        val sp = spacing(w, h)
        val out = ArrayList<Batch>()
        fun add(lines: List<DoubleArray>, f: Feature) { out += Batch(lines, f, w) }
        val a = so.patternAngle.toDouble()
        val foot = plan.foot[j]
        if (!foot.isEmpty) {
            // Foot: satu keliling + isi padat bersilang per layer, menempel rapat ke plat.
            add(geo.rings(geo.offset(foot, -w / 2)).map { r -> r + doubleArrayOf(r[0], r[1]) }, Feature.SUPPORT)
            add(Fill.connect(geo, geo.offset(foot, -w), Fill.hatch(geo, geo.offset(foot, -w), if (j % 2 == 0) 45.0 else 135.0, sp), sp * 2.2), Feature.SUPPORT)
        }
        val body = plan.body[j]
        if (!body.isEmpty) {
            val loops = if (so.pattern == SupportPattern.HOLLOW) max(1, so.wallLoops) else so.wallLoops.coerceIn(0, 3)
            var inner = body
            var made = 0
            for (k in 0 until loops) {
                val g = geo.offset(inner, if (k == 0) -w / 2 else -sp)
                if (g.isEmpty) break
                add(geo.rings(g).map { r -> r + doubleArrayOf(r[0], r[1]) }, Feature.SUPPORT)
                inner = g
                made++
            }
            if (so.pattern != SupportPattern.HOLLOW) {
                val region = if (made > 0) geo.offset(inner, -sp * 0.5 + 0.15 * w) else body
                val pitch = so.patternSpacing.coerceIn(SupportOptions.SPACING_RANGE)
                val lines = when (so.pattern) {
                    SupportPattern.RECTILINEAR -> Fill.hatch(geo, region, a, pitch)
                    SupportPattern.RECTILINEAR_GRID -> Fill.hatch(geo, region, a, pitch) + Fill.hatch(geo, region, a + 90, pitch)
                    SupportPattern.ZIGZAG -> Fill.connect(geo, region, Fill.hatch(geo, region, a, pitch, monotonic = true), pitch * 1.8)
                    SupportPattern.GYROID -> Fill.gyroid(geo, region, z, pitch * 2.43)
                    SupportPattern.CONCENTRIC -> Fill.concentric(geo, region, pitch)
                    SupportPattern.HOLLOW -> emptyList()
                }
                add(lines, Feature.SUPPORT)
            }
        }
        val pitch = sp + so.interfaceSpacing.coerceIn(SupportOptions.IFACE_SPACING_RANGE)
        for (g in listOf(plan.roof[j], plan.floor[j])) {
            if (g.isEmpty) continue
            val lines = when (so.interfacePattern) {
                InterfacePattern.RECTILINEAR -> Fill.hatch(geo, g, a + 90, pitch)
                InterfacePattern.INTERLACED -> Fill.hatch(geo, g, if (j % 2 == 0) a else a + 90, pitch)
                InterfacePattern.GRID -> Fill.hatch(geo, g, a, pitch * 2) + Fill.hatch(geo, g, a + 90, pitch * 2)
                InterfacePattern.CONCENTRIC -> Fill.concentric(geo, g, pitch)
            }
            add(lines, Feature.SUPPORT_INTERFACE)
        }
        return out
    }

    /** Ringkasan setting support/raft untuk header G-code (nama kunci mengikuti Creality Print/Orca). */
    private fun supportHeader(raftCount: Int): List<String> = buildList {
        add("enable_support = ${if (so.enabled && !v.spiralVase) 1 else 0}")
        if (so.enabled) {
            add("support_type = ${so.type.gcodeName}")
            add("support_style = ${so.style.name.lowercase()}")
            add("support_threshold_angle = ${so.thresholdAngle}")
            add("support_on_build_plate_only = ${if (so.onPlateOnly) 1 else 0}")
            add("support_remove_small_overhang = ${if (so.removeSmallOverhangs) 1 else 0}")
            add("bridge_no_support = ${if (so.supportBridges) 0 else 1}")
            add("support_base_pattern = ${so.pattern.name.lowercase()}")
            add("support_base_pattern_spacing = ${f2(so.patternSpacing)}")
            add("support_angle = ${so.patternAngle}")
            add("tree_support_wall_count = ${so.wallLoops}")
            add("support_expansion = ${f2(so.expansion)}")
            add("support_top_z_distance = ${f2(topZ)}")
            add("support_bottom_z_distance = ${f2(bottomZ)}")
            add("support_object_xy_distance = ${f2(xyGap)}")
            add("support_interface_top_layers = $topIface")
            add("support_interface_bottom_layers = $bottomIface")
            add("support_interface_pattern = ${so.interfacePattern.name.lowercase()}")
            add("support_interface_spacing = ${f2(so.interfaceSpacing)}")
            if (so.type == SupportType.TREE) {
                add("tree_support_branch_angle = ${so.tree.branchAngle}")
                add("tree_support_branch_distance = ${f2(so.tree.branchDistance)}")
                add("tree_support_branch_diameter = ${f2(so.tree.branchDiameter)}")
                add("tree_support_tip_diameter = ${f2(so.tree.tipDiameter)}")
            }
        }
        add("raft_layers = $raftCount")
        add("sparse_infill_pattern = ${infillPattern?.label ?: "none"}")
        add("top_surface_pattern = ${surf.top.label}")
        add("bottom_surface_pattern = ${surf.bottom.label}")
        add("internal_solid_infill_pattern = ${surf.internal.label}")
        add("ironing_type = ${ironType.label}")
        if (ironType != IroningType.OFF) {
            add("ironing_pattern = ${surf.ironingPattern.label}")
            add("ironing_spacing = ${f2(ironSpacing)}")
        }
        add("wall_loops = ${v.walls}")
        add("top_shell_layers = ${v.topLayers}")
        add("bottom_shell_layers = ${v.bottomLayers}")
        if (settings.tune.speedPercent != 100) add("print_speed_factor = ${settings.tune.speedPercent}%")
        if (!settings.tune.speed.isDefault) {
            val sp = v.speeds
            add("outer_wall_speed = ${sp.outerWall}")
            add("inner_wall_speed = ${sp.innerWall}")
            add("sparse_infill_speed = ${sp.sparseInfill}")
            add("internal_solid_infill_speed = ${sp.solidInfill}")
            add("top_surface_speed = ${sp.topSurface}")
            add("support_speed = ${sp.support}")
            add("support_interface_speed = ${sp.supportInterface}")
            add("initial_layer_speed = ${sp.firstLayer}")
            add("initial_layer_infill_speed = ${sp.firstLayerInfill}")
            add("travel_speed = ${sp.travel}")
            add("default_acceleration = ${v.accels.normal}")
            add("initial_layer_acceleration = ${v.accels.firstLayer}")
            add("slow_down_layer_time = ${v.minLayerTime}")
        }
        if (raftCount > 0) add("raft_expansion = ${f2(so.raftExpansion)}")
        if (so.enabled && raftCount == 0 && so.footLayers > 0) {
            add("support_foot_layers = ${so.footLayers.coerceIn(SupportOptions.FOOT_RANGE)}")
            add("support_foot_margin = ${f2(so.footMargin)}")
            add("support_foot_connect = ${if (so.footConnect) 1 else 0}")
        }
    }

    private fun endOf(p: ExtrusionPath) = doubleArrayOf(p.xy[p.xy.size - 2], p.xy[p.xy.size - 1])

    companion object {
        /** Panjang ujung jembatan yang masuk ke area bertumpu (mm). */
        private const val BRIDGE_ANCHOR = 1.5
        /** Bagian perkiraan isian jarang yang dianggap pasti bisa menampung sisa warna (jembatan, area kecil). */
        private const val INFILL_FLUSH_SAFETY = 0.85
        /** Slot prime tower terbesar (mm³): sisa nozzle + pembersihan warna terbanyak. */
        private const val TOWER_VOLUME_MAX = PurgeOptions.NOZZLE_VOLUME + PurgeOptions.CHUTE_MIN + PurgeOptions.AUTO_MAX
        /** Urutan bagian tersembunyi tempat buang sisa warna lama setelah infill. */
        private val HIDDEN_FLUSH = listOf(Feature.SOLID, Feature.INNER_WALL)

        /** Bentang jembatan terpanjang yang boleh tanpa support saat "Don't support bridges" (mm). */
        const val MAX_BRIDGE = 10.0

        /** Panjang segmen saat menilai overhang sepanjang dinding (mm). */
        private const val OVERHANG_STEP = 1.0
        /** Nozzle sudah memakai kecepatan overhang sejauh ini sebelum/sesudah bagian yang menggantung (mm). */
        private const val OVERHANG_LEAD = 1.5
        /** Potongan dinding lebih cepat yang lebih pendek dari ini (mm) ikut kecepatan tetangganya. */
        private const val OVERHANG_MIN_RUN = 4.0
        /** Seam dinding luar tidak diletakkan di garis yang ≥ 25 % menggantung. */
        private const val SEAM_AVOID_DEGREE = 2
        /** Pergeseran seam dinding dalam per tingkat kedalaman (mm), seperti "staggered inner seams". */
        private const val INNER_SEAM_SHIFT = 0.4
        /** Toleransi penguat (mm): selisih numerik layer di dinding tegak tidak dihitung overhang. */
        private const val ENFORCE_TOLERANCE = 0.03
        /** Gaya Block: kolom diperlebar sejauh ini di luar overhang (mm). */
        private const val BLOCK_MARGIN = 1.0
        /** Hybrid: overhang seluas/selebar ini memakai support normal. */
        private const val HYBRID_AREA = 25.0
        private const val HYBRID_WIDTH = 4.0

        /** Pertambahan jari-jari cabang tree per mm turun (≈ tan 5°). */
        /** Pertambahan radius cabang Organic per mm turun (lebih cepat menebal dari tree biasa). */
        private const val ORGANIC_GROWTH = 0.16
        private const val TREE_GROWTH = 0.0875
        private const val MAX_TREE_NODES = 2500

        /** Jumlah layer sampel & titik per layer untuk animasi progres. */
        const val OUTLINE_SAMPLES = 96
        private const val OUTLINE_POINTS = 400

        fun safeFileName(model: String, v: com.filatune.k2.backend.model.ProfileValues): String {
            val base = "${model}_${v.filament.name}_${v.option.name.lowercase()}_${"%.1f".format(Locale.US, v.nozzle)}"
            return base.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(80).ifBlank { "model" }
        }

        internal fun f1(x: Double) = "%.1f".format(Locale.US, x)
        internal fun f2(x: Double) = "%.2f".format(Locale.US, x)
    }
}

/** Mengumpulkan segmen garis per fitur untuk pratinjau, dengan penyederhanaan & batas memori. */
internal class PreviewBuilder(private val maxFloats: Int = 6_000_000, private val multiTool: Boolean = false) {
    val layers = ArrayList<PreviewLayer>()
    private var total = 0

    fun add(z: Double, h: Double, paths: List<ExtrusionPath>) {
        val byFeature = HashMap<Feature, FloatList>()
        val toolsOf = if (multiTool) HashMap<Feature, java.io.ByteArrayOutputStream>() else null
        val tight = total > maxFloats / 2
        for (p in paths) {
            if (total > maxFloats && p.feature != Feature.OUTER_WALL) continue
            if (tight && p.feature in DETAIL) continue
            val list = byFeature.getOrPut(p.feature) { FloatList(256) }
            val tools = toolsOf?.getOrPut(p.feature) { java.io.ByteArrayOutputStream(64) }
            val n = p.xy.size / 2
            var lx = p.xy[0]; var ly = p.xy[1]
            for (k in 1 until n) {
                val x = p.xy[2 * k]; val y = p.xy[2 * k + 1]
                if (k < n - 1 && hypot(x - lx, y - ly) < 0.4) continue
                list.add(lx.toFloat()); list.add(ly.toFloat()); list.add(x.toFloat()); list.add(y.toFloat())
                tools?.write(p.tool)
                lx = x; ly = y
            }
        }
        val map = byFeature.mapValues { it.value.toArray() }
        total += map.values.sumOf { it.size }
        layers += PreviewLayer(z, h, map, toolsOf?.mapValues { it.value.toByteArray() })
    }

    private companion object {
        val DETAIL = setOf(Feature.SPARSE, Feature.SOLID, Feature.SUPPORT, Feature.IRONING)
    }
}
