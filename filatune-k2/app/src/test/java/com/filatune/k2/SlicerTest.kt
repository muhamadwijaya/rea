package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshFormatException
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceException
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportType
import com.filatune.k2.backend.slicer.SurfaceOptions
import com.filatune.k2.backend.slicer.IroningType
import com.filatune.k2.backend.slicer.IroningPattern
import com.filatune.k2.backend.slicer.TuneOptions
import com.filatune.k2.backend.slicer.SpeedTune
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SlicerTest {

    private val out: File = Files.createTempDirectory("slicer").toFile()

    private fun profile(id: String = "hyper-pla", option: ResultOption = ResultOption.STANDARD, nozzle: Double = 0.4): ProfileValues {
        val r = ProfileEngine.compute(FilamentCatalog.byId(id)!!, nozzle, option)
        return (r as ProfileResult.Ready).values
    }

    private fun slice(mesh: Mesh, settings: SliceSettings): SliceResult =
        Slicer(settings).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out).also { r ->
            System.getenv("SLICER_DUMP")?.let { dir -> r.gcode.copyTo(File(dir, r.fileName), overwrite = true) }
        }

    private class Move(val x: Double?, val y: Double?, val z: Double?, val e: Double?, val f: Double?)

    private fun moves(gcode: String): List<Move> = gcode.lineSequence()
        .filter { it.startsWith("G1 ") }
        .map { line ->
            fun v(c: Char) = line.split(' ').firstOrNull { it.startsWith(c) }?.substring(1)?.toDouble()
            Move(v('X'), v('Y'), v('Z'), v('E'), v('F'))
        }.toList()

    @Test
    fun cubeProducesValidKlipperGcode() {
        val p = profile()
        val r = slice(SampleModels.cube(), SliceSettings(p, appVersion = "test"))
        val g = r.gcode.readText()
        val expectedLayers = 1 + Math.round((20.0 - p.firstLayerHeight) / p.layerHeight).toInt()
        assertTrue("layer ${r.stats.layers} vs ~$expectedLayers", abs(r.stats.layers - expectedLayers) <= 1)
        assertTrue(g.contains("; total layer number: ${r.stats.layers}"))
        assertTrue(g.contains("START_PRINT EXTRUDER_TEMP=${p.nozzleTempFirstLayer} BED_TEMP=${p.bedTempFirstLayer}"))
        assertTrue(g.contains("END_PRINT"))
        assertTrue(g.contains("M83"))
        assertTrue(g.contains(";TYPE:Outer wall") && g.contains(";TYPE:Sparse infill") && g.contains(";TYPE:Top surface"))
        assertTrue(g.indexOf("START_PRINT") < g.indexOf(";LAYER_CHANGE"))

        val ms = moves(g.substringAfter(";LAYER_CHANGE"))
        var maxFeed = 0.0
        for (m in ms) {
            m.x?.let { assertTrue("X $it di luar plat", it in 0.0..K2Pro.BUILD_X.toDouble()) }
            m.y?.let { assertTrue("Y $it di luar plat", it in 0.0..K2Pro.BUILD_Y.toDouble()) }
            m.z?.let { assertTrue("Z $it", it in 0.0..21.5) }
            m.f?.let { maxFeed = maxOf(maxFeed, it / 60) }
        }
        assertTrue("feedrate $maxFeed mm/s melebihi batas", maxFeed <= K2Pro.MAX_SPEED)
        // Retraksi harus seimbang: semua E negatif dikembalikan.
        val eSum = ms.sumOf { it.e ?: 0.0 }
        val printed = r.stats.filamentMm - com.filatune.k2.backend.slicer.StartPurge.ECO.filamentMm
        assertTrue("E total $eSum vs statistik $printed", abs(eSum - printed) < p.retractLength + 0.01)

        // Volume ekstrusi masuk akal: kubus 20 mm dengan dinding + infill 15% -> 1,5..5 cm³.
        val vol = printed * PI * 0.875 * 0.875 / 1000.0
        assertTrue("volume ${"%.2f".format(vol)} cm³", vol in 1.5..5.0)
        assertTrue(r.stats.printSeconds in 300.0..3600.0)
        // Batas termasuk skirt (2 loop, 5 mm dari model).
        assertTrue("minX ${r.stats.minX}", r.stats.minX in 130.0..140.5 && r.stats.maxX in 159.5..170.0)
        assertEquals(r.stats.layers, r.preview.size)
    }

    @Test
    fun partsTouchingAlongAnEdgeStillSlice() {
        // Anak tangga setinggi satu layer yang hanya bersentuhan di tepi: irisan antar-layer
        // (atap/alas) menghasilkan area + garis, yang dulu menggagalkan slicing dengan
        // "Overlay input is mixed-dimension".
        val p = profile()
        val zs = ArrayList<Float>().apply {
            add(0f); add(p.firstLayerHeight.toFloat())
            repeat(8) { add(last() + p.layerHeight.toFloat()) }
        }
        val column = SampleModels.box(0f, 0f, 0f, 4f, 4f, zs.last())
        val steps = (0 until zs.size - 1).map { k -> SampleModels.box(6f + 2 * k, 0f, zs[k], 8f + 2 * k, 4f, zs[k + 1]) }
        val mesh = Mesh("tangga-bersentuhan", steps.fold(column) { acc, b -> acc + b })
        val r = slice(mesh, SliceSettings(p))
        assertEquals(zs.size - 1, r.stats.layers)
        assertTrue(r.gcode.readText().contains(";TYPE:Outer wall"))
    }

    @Test
    fun temperaturesFollowProfileAndPlaFanTurnsOn() {
        val p = profile("hyper-pla")
        val g = slice(SampleModels.cube(), SliceSettings(p)).gcode.readText()
        val layer2 = g.substringAfter("SET_PRINT_STATS_INFO CURRENT_LAYER=2\n").substringBefore(";TYPE")
        if (p.nozzleTemp != p.nozzleTempFirstLayer) assertTrue(layer2.contains("M104 S${p.nozzleTemp}"))
        if (p.bedTemp != p.bedTempFirstLayer) assertTrue(layer2.contains("M140 S${p.bedTemp}"))
        val fans = Regex("M106 S(\\d+)").findAll(g).map { it.groupValues[1].toInt() }.toList()
        assertTrue("kipas PLA harus menyala", fans.any { it > 0 })
        assertTrue(g.contains("SET_PRESSURE_ADVANCE ADVANCE="))
    }

    @Test
    fun startSelectsToolZeroLikeOfficialProfile() {
        val g = slice(SampleModels.cube(), SliceSettings(profile())).gcode.readText()
        // Slot fisik CFS ditentukan saat mulai cetak (colorMatch), G-code selalu memakai T0.
        val afterStart = g.substringAfter("\nSTART_PRINT EXTRUDER_TEMP=")
        assertTrue(afterStart.substringAfter("\n").startsWith("T0\n"))
        assertEquals(1, Regex("\nT\\d").findAll(g).count())
    }

    @Test
    fun vaseModeSpiralsWithoutRetraction() {
        val p = profile("hyper-pla", ResultOption.VASE)
        assertTrue(p.spiralVase)
        val r = slice(SampleModels.cylinder(), SliceSettings(p))
        val body = r.gcode.readText().substringAfter("CURRENT_LAYER=${p.bottomLayers + 3}\n").substringBefore(";TYPE:Custom")
        val ms = moves(body)
        assertTrue(ms.none { (it.e ?: 0.0) < 0 && it.x == null })
        val zs = ms.mapNotNull { it.z }
        assertTrue("Z harus naik bertahap", zs.size > 50 && zs.zipWithNext().all { (a, b) -> b >= a - 1e-6 })
        assertEquals(null, r.infillUsed)
    }

    @Test
    fun supportIsGeneratedUnderBridgeDeck() {
        val p = profile()
        val mesh = SampleModels.bridge()
        val without = slice(mesh, SliceSettings(p))
        val with = slice(mesh, SliceSettings(p, support = SupportOptions(type = SupportType.NORMAL)))
        assertEquals(0.0, without.stats.featureMm[Feature.SUPPORT] ?: 0.0, 1e-9)
        assertTrue((with.stats.featureMm[Feature.SUPPORT] ?: 0.0) > 100)
        assertTrue((with.stats.featureMm[Feature.SUPPORT_INTERFACE] ?: 0.0) > 50)
        assertTrue((without.stats.featureMm[Feature.BRIDGE] ?: 0.0) > 50)
    }

    @Test
    fun everyInfillPatternSlicesForReal() {
        val p = profile()
        val reference = slice(SampleModels.cube(), SliceSettings(p, infillOverride = InfillPattern.RECTILINEAR, infillPercentOverride = 20))
        val refMm = reference.stats.featureMm[Feature.SPARSE] ?: 0.0
        assertTrue(refMm > 500)
        for (pattern in InfillPattern.sparsePatterns) {
            val r = slice(SampleModels.cube(), SliceSettings(p, infillOverride = pattern, infillPercentOverride = 20))
            assertEquals(pattern, r.infillUsed)
            assertTrue("pola $pattern tidak boleh dipetakan ke pola lain", r.warnings.none { it.contains("belum didukung") })
            assertTrue(r.gcode.readText().contains("; sparse_infill_pattern = ${pattern.label}"))
            val mm = r.stats.featureMm[Feature.SPARSE] ?: 0.0
            when (pattern) {
                // Hanya kerucut di bawah atap: jauh lebih sedikit dari pola biasa.
                InfillPattern.LIGHTNING -> assertTrue("$pattern $mm", mm in 30.0..refMm * 0.8)
                InfillPattern.SUPPORT_CUBIC -> assertTrue("$pattern $mm", mm in refMm * 0.2..refMm * 1.1)
                InfillPattern.LOCKED_ZAG -> assertTrue("$pattern $mm", mm in refMm * 0.9..refMm * 3.5)
                else -> assertTrue("$pattern $mm vs $refMm", mm in refMm * 0.55..refMm * 1.7)
            }
        }
    }

    @Test
    fun surfacePatternsAndIroningChangeTopLayers() {
        val p = profile()
        val plain = slice(SampleModels.cube(), SliceSettings(p, surface = SurfaceOptions(ironing = IroningType.OFF)))
        assertEquals(0.0, plain.stats.featureMm[Feature.IRONING] ?: 0.0, 1e-9)
        val topMm = plain.stats.featureMm[Feature.TOP] ?: 0.0
        for (pattern in InfillPattern.surfacePatterns) {
            val r = slice(SampleModels.cube(), SliceSettings(p, surface = SurfaceOptions(top = pattern, bottom = pattern, ironing = IroningType.OFF)))
            val g = r.gcode.readText()
            assertTrue(g.contains("; top_surface_pattern = ${pattern.label}") && g.contains("; bottom_surface_pattern = ${pattern.label}"))
            val mm = r.stats.featureMm[Feature.TOP] ?: 0.0
            // Permukaan tertutup penuh: panjang garis ≈ luas / jarak, untuk pola apa pun.
            assertTrue("$pattern top $mm vs $topMm", mm in topMm * 0.75..topMm * 1.3)
        }
        val ironTop = slice(SampleModels.cube(), SliceSettings(p, surface = SurfaceOptions(ironing = IroningType.TOP)))
        // File G-code ditimpa slice berikutnya (nama sama): baca header sekarang.
        assertTrue(ironTop.gcode.readText().contains("; ironing_type = Top surfaces"))
        val ironAll = slice(SampleModels.cube(), SliceSettings(p, surface = SurfaceOptions(ironing = IroningType.ALL_SOLID, ironingPattern = IroningPattern.CONCENTRIC)))
        val a = ironTop.stats.featureMm[Feature.IRONING] ?: 0.0
        val b = ironAll.stats.featureMm[Feature.IRONING] ?: 0.0
        assertTrue("ironing atas $a", a > 500)
        assertTrue("ironing semua layer padat $b > $a", b > a * 2)
    }

    @Test
    fun tuneOverridesReachGcode() {
        val p = profile()
        val tune = TuneOptions(layerHeight = 0.28, walls = 4, topLayers = 6, bottomLayers = 5, speedPercent = 80)
        val tuned = tune.applyTo(p)
        assertEquals(0.28, tuned.layerHeight, 1e-9)
        assertEquals(4, tuned.walls)
        // Layer lebih tebal → batas aliran lebih rendah; pengali 80% berlaku di atasnya. Layer pertama tetap.
        assertTrue(tuned.speeds.outerWall < p.speeds.outerWall * 0.8)
        assertTrue(tuned.speeds.outerWall * tuned.widths.outerWall * 0.28 <= tuned.maxVolumetricSpeed * 0.8 + 1e-9)
        assertEquals(p.speeds.firstLayer, tuned.speeds.firstLayer)
        val r = slice(SampleModels.cube(), SliceSettings(tuned, tune = tune))
        val g = r.gcode.readText()
        assertTrue(g.contains("; layer_height = 0.28\n") && g.contains("; wall_loops = 4") && g.contains("; top_shell_layers = 6"))
        assertTrue(g.contains("; print_speed_factor = 80%"))
        val base = slice(SampleModels.cube(), SliceSettings(p))
        assertTrue("layer lebih tebal → layer lebih sedikit", r.stats.layers < base.stats.layers)
        // Batas tinggi layer mengikuti nozzle (25–75%).
        assertEquals(0.3, TuneOptions(layerHeight = 0.5).applyTo(p).layerHeight, 1e-9)
    }

    /** Kecepatan F (mm/s) terbesar per (layer, jenis garis) dari gerakan ekstrusi G-code. */
    private fun extrusionFeeds(g: String): Map<Pair<Int, String>, Double> {
        val out = HashMap<Pair<Int, String>, Double>()
        var layer = -1
        var type = ""
        var feed = 0.0
        for (line in g.lineSequence()) {
            when {
                line.startsWith(";LAYER_CHANGE") -> layer++
                line.startsWith(";TYPE:") -> type = line.substring(6)
                line.startsWith("G1 ") || line.startsWith("G1\t") -> {
                    val w = line.substringBefore(';').split(' ')
                    w.firstOrNull { it.startsWith("F") }?.let { feed = it.substring(1).toDouble() / 60 }
                    val e = w.firstOrNull { it.startsWith("E") }?.substring(1)?.toDoubleOrNull() ?: 0.0
                    val moves = w.any { it.startsWith("X") || it.startsWith("Y") }
                    if (layer >= 0 && e > 0 && moves) out.merge(layer to type, feed, ::maxOf)
                }
            }
        }
        return out
    }

    /** Akselerasi, perlambatan, dan kecepatan belok pojok yang berlaku saat garis tiap jenis diekstrusi (layer ≥ [from]). */
    private fun motionByType(g: String, from: Int): Map<String, Set<Triple<Int, Int, Int>>> {
        val out = HashMap<String, MutableSet<Triple<Int, Int, Int>>>()
        var layer = -1
        var type = ""
        var accel = -1; var decel = -1; var scv = -1
        for (line in g.lineSequence()) {
            when {
                line.startsWith(";LAYER_CHANGE") -> layer++
                line.startsWith(";TYPE:") -> type = line.substring(6)
                line.startsWith("M204 S") -> accel = line.substring(6).substringBefore(' ').toDouble().toInt()
                line.startsWith("SET_VELOCITY_LIMIT") -> {
                    decel = Regex("ACCEL_TO_DECEL=(\\d+)").find(line)!!.groupValues[1].toInt()
                    scv = Regex("SQUARE_CORNER_VELOCITY=(\\d+)").find(line)!!.groupValues[1].toInt()
                }
                line.startsWith("G1 ") && layer >= from && " E" in line && ("X" in line || "Y" in line) && !line.contains(" E-") ->
                    out.getOrPut(type) { HashSet() } += Triple(accel, decel, scv)
            }
        }
        return out
    }

    /** Ujung setiap rangkaian ekstrusi per (layer, jenis) dan jarak garis dinding dalam dari tepi, memakai [dist] = jarak ke tepi model. */
    private class Runs(val ends: Map<Pair<Int, String>, List<Double>>, val runs: Map<Pair<Int, String>, Int>, val innerWall: Map<Int, Double>)

    private fun runEnds(g: String, dist: (Double, Double) -> Double): Runs {
        val ends = HashMap<Pair<Int, String>, MutableList<Double>>()
        val runs = HashMap<Pair<Int, String>, Int>()
        val inner = HashMap<Int, Double>()
        var layer = -1; var type = ""
        var x = 0.0; var y = 0.0
        var open = false
        var last: Pair<Double, Double>? = null
        fun close(key: Pair<Int, String>) {
            last?.let { ends.getOrPut(key) { ArrayList() } += dist(it.first, it.second) }
            last = null; open = false
        }
        for (line in g.lineSequence()) {
            val key = layer to type
            when {
                line.startsWith(";LAYER_CHANGE") -> { close(key); layer++ }
                line.startsWith(";TYPE:") -> { close(key); type = line.substring(6) }
                line.startsWith("G1 ") -> {
                    val parts = line.split(' ')
                    val nx = parts.firstOrNull { it.startsWith("X") }?.substring(1)?.toDouble() ?: x
                    val ny = parts.firstOrNull { it.startsWith("Y") }?.substring(1)?.toDouble() ?: y
                    val e = parts.firstOrNull { it.startsWith("E") }?.substring(1)?.toDouble() ?: 0.0
                    val xy = nx != x || ny != y
                    if (e > 0 && xy) {
                        if (!open) { ends.getOrPut(key) { ArrayList() } += dist(x, y); runs[key] = (runs[key] ?: 0) + 1; open = true }
                        last = nx to ny
                        if (type == "Inner wall") inner[layer] = min(inner[layer] ?: Double.MAX_VALUE, dist(nx, ny))
                    } else if (xy) close(key)
                    x = nx; y = ny
                }
            }
        }
        close(layer to type)
        return Runs(ends, runs, inner)
    }

    @Test
    fun infillLinesRunIntoTheWallsInsteadOfStoppingShort() {
        val p = profile()
        assertEquals(25, p.infillWallOverlap)
        assertEquals(40, TuneOptions(speed = SpeedTune(infillWallOverlap = 40)).applyTo(p).infillWallOverlap)
        // Garis luar dulu (Outer/Inner): di setiap layer dinding luar dicetak sebelum dinding dalam.
        val outerFirst = TuneOptions(wallOrder = com.filatune.k2.backend.model.WallOrder.OUTER_INNER)
        val go = slice(SampleModels.cube(), SliceSettings(outerFirst.applyTo(p), tune = outerFirst)).gcode.readText()
        for (layer in go.split(";LAYER_CHANGE").drop(2)) {
            assertTrue(layer.indexOf(";TYPE:Outer wall") in 0 until layer.indexOf(";TYPE:Inner wall"))
        }
        val cube = slice(SampleModels.cube(), SliceSettings(p)).gcode.readText()
        val cyl = slice(SampleModels.cylinder(15f, 10f), SliceSettings(p)).gcode.readText()
        for ((g, dist) in listOf<Pair<String, (Double, Double) -> Double>>(
            cube to { x, y -> minOf(x - 140, 160 - x, y - 140, 160 - y) },
            cyl to { x, y -> 15 - hypot(x - 150, y - 150) },
        )) {
            val r = runEnds(g, dist)
            for ((key, ends) in r.ends) {
                val (layer, type) = key
                if (type !in setOf("Internal solid infill", "Sparse infill", "Top surface", "Bottom surface")) continue
                val w = if (layer == 0) p.widths.firstLayer else p.widths.innerWall
                val h = if (layer == 0) p.firstLayerHeight else p.layerHeight
                // Tepi dalam dinding dalam: garis tengahnya + setengah jarak garis.
                val wallEdge = r.innerWall.getValue(layer) + (w - h * (1 - PI / 4)) / 2
                for (d in ends) assertTrue("$type layer $layer: ujung garis $d mm dari tepi, dinding sampai $wallEdge", d < wallEdge - 0.03)
            }
            // Seam dinding dalam digeser dari seam dinding luar: dinding dalam melewati pojok tanpa berhenti, dan nozzle
            // tetap tidak perlu tarik filamen tambahan sebelum dinding luar (± satu tarikan per layer seperti sebelumnya).
            if (g === cube) {
                val starts = Regex("G1 X([\\d.]+) Y([\\d.]+)[^\n]*\n(?:G1 Z[^\n]*\n)?(?:G1 E[\\d.]+ F\\d+\n)?;TYPE:Inner wall").findAll(g)
                    .map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList().drop(1)
                assertTrue(starts.size > 50)
                for ((x, y) in starts) {
                    val atCorner = abs(abs(x - 150) - abs(y - 150)) < 0.05
                    assertFalse("seam dinding dalam di pojok ($x, $y)", atCorner)
                }
                val layers = Regex(";LAYER_CHANGE").findAll(g).count()
                assertTrue(Regex("\nG1 E-").findAll(g).count() <= layers * 1.1)
            }
            // Permukaan bawah Monotonic disambung di tepi dinding (bukan garis lepas satu per satu).
            assertTrue("bawah ${r.runs[0 to "Bottom surface"]} rangkaian", r.runs.getValue(0 to "Bottom surface") <= 8)
        }
    }

    @Test
    fun cornersStayFilledAtHighSpeedWithSmoothDecelAndCornerVelocity() {
        val p = profile()
        // Akselerasi global tidak lagi menaikkan akselerasi dinding luar.
        assertEquals(p.accels.outerWall, TuneOptions(speed = SpeedTune(accel = 20000)).applyTo(p).accels.outerWall)
        val tune = TuneOptions(speed = SpeedTune(outerWall = 300, sparseInfill = 400, maxFlow = 40.0, accel = 20000, outerAccel = 4000, cornerSpeed = 5))
        val v = tune.applyTo(p)
        assertEquals(4000, v.accels.outerWall)
        assertEquals(20000, v.accels.normal)
        assertEquals(5, v.jerks.outerWall)
        assertEquals(50, v.decelPercent)
        val g = slice(SampleModels.cube(), SliceSettings(v, tune = tune)).gcode.readText()
        val m = motionByType(g, 1)
        // Dinding luar: akselerasi 4000, perlambatan 2000 (50 %), belok pojok 5 mm/s; kecepatan garis tetap 300 mm/s.
        assertEquals(setOf(Triple(4000, 2000, 5)), m["Outer wall"])
        for ((type, set) in m) for ((a, d, c) in set) {
            assertEquals("$type perlambatan $d untuk akselerasi $a", (a * 0.5).toInt(), d)
            assertTrue("$type belok pojok $c", c in 1..20)
        }
        assertEquals(300.0, extrusionFeeds(g).filterKeys { it.first >= v.slowLayers && it.second == "Outer wall" }.values.max(), 0.5)
        // Nilai bawaan firmware dipasang lagi di akhir cetak.
        assertTrue(g.substringAfterLast(";TYPE:Custom").contains("SET_VELOCITY_LIMIT ACCEL_TO_DECEL=20000 SQUARE_CORNER_VELOCITY=10"))
        // Perlambatan 100 % = perilaku firmware lama.
        val hard = TuneOptions(speed = SpeedTune(decelPercent = 100))
        val gh = slice(SampleModels.cube(), SliceSettings(hard.applyTo(p), tune = hard)).gcode.readText()
        for ((_, set) in motionByType(gh, 1)) for ((a, d, _) in set) assertEquals(a, d)
    }

    @Test
    fun speedOverridesInMmPerSecondReachGcode() {
        val p = profile()
        assertEquals(p, TuneOptions().applyTo(p))
        // Tanpa menaikkan aliran: infill 600 mm/s tetap dibatasi MVS filamen 23 mm³/s → 255 mm/s, dan ditandai.
        val capped = TuneOptions(speed = SpeedTune(sparseInfill = 600)).applyTo(p)
        assertEquals(23.0, p.maxVolumetricSpeed, 1e-9)
        assertEquals(255, capped.speeds.sparseInfill)
        assertTrue(capped.limitedFeatures.toString(), "infill" in capped.limitedFeatures)

        val speed = SpeedTune(
            outerWall = 300, innerWall = 450, sparseInfill = 600, solidInfill = 400, firstLayer = 120, firstLayerInfill = 200,
            maxFlow = 40.0, accel = 20000, firstLayerAccel = 2000, minLayerTime = 0,
        )
        val tune = TuneOptions(speed = speed)
        val v = tune.applyTo(p)
        assertEquals(300, v.speeds.outerWall) // aliran 40 × 0.8 / (0.42 × 0.2) = 380 mm/s
        assertEquals(440, v.speeds.innerWall) // 40 / (0.45 × 0.2) = 444 mm/s
        assertEquals(440, v.speeds.sparseInfill)
        assertEquals(400, v.speeds.solidInfill)
        assertEquals(120, v.speeds.firstLayer)
        assertEquals(200, v.speeds.firstLayerInfill)
        assertEquals(20000, v.accels.normal)
        assertEquals(2000, v.accels.firstLayer)
        assertEquals(0, v.minLayerTime)

        val r = slice(SampleModels.cube(), SliceSettings(v, tune = tune))
        val g = r.gcode.readText()
        assertTrue(g.contains("; outer_wall_speed = 300") && g.contains("; sparse_infill_speed = 440"))
        val feeds = extrusionFeeds(g)
        fun maxAbove(type: String) = feeds.filterKeys { it.first >= v.slowLayers && it.second == type }.values.maxOrNull() ?: 0.0
        assertEquals(300.0, maxAbove("Outer wall"), 0.5)
        assertEquals(440.0, maxAbove("Inner wall"), 0.5)
        assertEquals(440.0, maxAbove("Sparse infill"), 0.5)
        assertEquals(120.0, feeds[0 to "Outer wall"] ?: 0.0, 0.5)
        assertEquals(200.0, feeds[0 to "Bottom surface"] ?: 0.0, 0.5)
        assertEquals(0, r.warnings.count { "diperlambat" in it })
        val base = slice(SampleModels.cube(), SliceSettings(p))
        assertTrue("lebih cepat: ${r.stats.printSeconds} vs ${base.stats.printSeconds}", r.stats.printSeconds < base.stats.printSeconds * 0.85)
    }

    /** Bola UV (permukaan lengkung, overhang di bawah) untuk menguji support, overhang, dan gyroid sekaligus. */
    private fun sphere(r: Float = 25f, seg: Int = 64, rings: Int = 32): Mesh {
        val out = ArrayList<Float>()
        fun p(i: Int, j: Int): FloatArray {
            val th = Math.PI * j / rings; val ph = 2 * Math.PI * i / seg
            return floatArrayOf((r * Math.sin(th) * Math.cos(ph)).toFloat(), (r * Math.sin(th) * Math.sin(ph)).toFloat(), (r - r * Math.cos(th)).toFloat())
        }
        fun tri(a: FloatArray, b: FloatArray, c: FloatArray) { out.addAll(a.toList()); out.addAll(b.toList()); out.addAll(c.toList()) }
        for (j in 0 until rings) for (i in 0 until seg) {
            val a = p(i, j); val b = p(i + 1, j); val c = p(i + 1, j + 1); val d = p(i, j + 1)
            if (j > 0) tri(a, c, b)
            if (j < rings - 1) tri(a, d, c)
        }
        return Mesh("bola", out.toFloatArray())
    }

    @Test
    fun sphereWithSupportAndGyroid() {
        val p = profile("hyper-pla", ResultOption.FINE)
        val t0 = System.nanoTime()
        val r = slice(sphere(), SliceSettings(p, support = SupportOptions(type = SupportType.NORMAL), infillOverride = InfillPattern.GYROID))
        val sec = (System.nanoTime() - t0) / 1e9
        assertTrue("slicing bola ${"%.1f".format(sec)} s", sec < 60)
        // Ambang 30°: hanya ±3 mm terbawah bola yang butuh support, sebagian besar berupa lapisan antarmuka.
        val support = (r.stats.featureMm[Feature.SUPPORT] ?: 0.0) + (r.stats.featureMm[Feature.SUPPORT_INTERFACE] ?: 0.0)
        assertTrue("support $support mm", support > 100)
        assertTrue((r.stats.featureMm[Feature.OVERHANG_WALL] ?: 0.0) > 20)
        assertTrue((r.stats.featureMm[Feature.SPARSE] ?: 0.0) > 500)
        assertEquals(50.0, r.stats.maxZ, 0.2)
    }

    @Test
    fun oversizedModelIsRejected() {
        try {
            Slicer(SliceSettings(profile())).slice(SampleModels.cube().placed(1600.0, Orientation.NONE, 150.0, 150.0), out)
            fail("harus ditolak")
        } catch (e: SliceException) {
            assertTrue(e.message!!.contains("melebihi"))
        }
    }

    // ---------- pembaca file ----------

    private fun binaryStl(mesh: Mesh): ByteArray {
        val n = mesh.triangleCount
        val bb = ByteBuffer.allocate(84 + 50 * n).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(ByteArray(80)); bb.putInt(n)
        for (t in 0 until n) {
            repeat(3) { bb.putFloat(0f) }
            for (k in 0 until 9) bb.putFloat(mesh.tris[t * 9 + k])
            bb.putShort(0)
        }
        return bb.array()
    }

    @Test
    fun readsStlObjAnd3mf() {
        val cube = SampleModels.cube()
        val bin = MeshReader.read("cube.stl", binaryStl(cube))
        assertEquals(cube.triangleCount, bin.triangleCount)
        assertEquals(20.0, bin.bounds.sizeX, 1e-4)

        val ascii = buildString {
            append("solid t\n")
            for (t in 0 until cube.triangleCount) {
                append(" facet normal 0 0 0\n  outer loop\n")
                for (k in 0 until 3) append("   vertex ${cube.tris[t * 9 + k * 3]} ${cube.tris[t * 9 + k * 3 + 1]} ${cube.tris[t * 9 + k * 3 + 2]}\n")
                append("  endloop\n endfacet\n")
            }
            append("endsolid t\n")
        }
        assertEquals(cube.triangleCount, MeshReader.read("a.stl", ascii.toByteArray()).triangleCount)

        val obj = "v 0 0 0\nv 10 0 0\nv 10 10 0\nv 0 10 0\nv 0 0 10\nf 1 2 3 4\nf -4 -3 -2\n"
        val o = MeshReader.read("q.obj", obj.toByteArray())
        assertEquals(3, o.triangleCount)

        val model = """<?xml version="1.0" encoding="UTF-8"?>
            <model unit="centimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">
             <resources><object id="1" type="model"><mesh>
              <vertices><vertex x="0" y="0" z="0"/><vertex x="1" y="0" z="0"/><vertex x="0" y="1" z="0"/><vertex x="0" y="0" z="1"/></vertices>
              <triangles><triangle v1="0" v2="2" v3="1"/><triangle v1="0" v2="1" v3="3"/><triangle v1="1" v2="2" v3="3"/><triangle v1="0" v2="3" v3="2"/></triangles>
             </mesh></object></resources>
             <build><item objectid="1" transform="1 0 0 0 1 0 0 0 1 5 0 0"/></build>
            </model>"""
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            z.putNextEntry(ZipEntry("3D/3dmodel.model")); z.write(model.toByteArray()); z.closeEntry()
        }
        val m = MeshReader.read("t.3mf", zip.toByteArray())
        assertEquals(4, m.triangleCount)
        assertEquals(10.0, m.bounds.sizeX, 1e-4) // 1 cm -> 10 mm
        assertEquals(50.0, m.bounds.minX, 1e-4) // translasi 5 cm

        try {
            MeshReader.read("x.stl", "bukan model".toByteArray()); fail()
        } catch (_: MeshFormatException) {
        }
    }
}
