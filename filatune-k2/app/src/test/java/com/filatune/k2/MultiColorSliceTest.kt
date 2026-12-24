package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.PurgeLevel
import com.filatune.k2.backend.slicer.PurgeOptions
import com.filatune.k2.backend.slicer.StartPurge
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.backend.slicer.ToolSpec
import com.filatune.k2.backend.slicer.TuneOptions
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiColorSliceTest {
    private val out: File = Files.createTempDirectory("multicolor").toFile()

    private val settings: SliceSettings by lazy {
        val r = ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD)
        SliceSettings((r as ProfileResult.Ready).values)
    }

    private val red = ModelColor(0xFFE53935.toInt(), "Merah")
    private val blue = ModelColor(0xFF1E88E5.toInt(), "Biru")
    private val two = ToolPlan(listOf(0, 1), listOf(ToolSpec("1A", "#E53935", "PLA"), ToolSpec("1B", "#1E88E5", "PLA")))

    private fun colored(name: String, tris: FloatArray, ids: ByteArray) = Mesh(name, tris, MeshColors(ids, listOf(red, blue)))

    private fun slice(mesh: Mesh, plan: ToolPlan? = two): SliceResult =
        Slicer(settings.copy(tools = plan)).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out)

    /** Alat setiap segmen pratinjau, dengan koordinat x tengah segmen. */
    private fun segments(r: SliceResult, feature: Feature, layer: Int): List<Pair<Int, Float>> {
        val l = r.preview[layer]
        val xy = l.lines[feature] ?: return emptyList()
        val tools = l.tools!![feature]!!
        return tools.indices.map { k -> tools[k].toInt() to (xy[4 * k] + xy[4 * k + 2]) / 2 }
    }

    @Test
    fun startPurgeLineIsShortByDefaultAndStandardOnRequest() {
        val cube = Mesh("kubus", SampleModels.box(0f, 0f, 0f, 10f, 10f, 2f))
        val eco = Slicer(settings).slice(cube.placed(100.0, Orientation.NONE, 150.0, 150.0), out).gcode.readText()
        assertTrue(eco.contains("G1 X0 Y0 E6 F3000\n"))
        assertFalse(eco.contains("E15 F6000"))
        val std = Slicer(settings.copy(purge = PurgeOptions(start = StartPurge.STANDARD))).slice(cube.placed(100.0, Orientation.NONE, 150.0, 150.0), out).gcode.readText()
        assertTrue(std.contains("G1 X0 Y0 E15 F6000\nG1 X150 Y0 E15 F6000\n"))
        val off = Slicer(settings.copy(purge = PurgeOptions(start = StartPurge.OFF))).slice(cube.placed(100.0, Orientation.NONE, 150.0, 150.0), out)
        assertFalse(off.gcode.readText().contains("G1 X0 Y0 E"))
    }

    /** Matriks `flush_volumes_matrix` yang dibaca firmware K2. */
    private fun matrix(g: String) = Regex("flush_volumes_matrix\\s*=\\s*([^;]+)").find(g)!!.groupValues[1].trim().split(',').map { it.toInt() }

    /** Filamen terbuang (mm³): prime tower + saluran belakang printer. */
    private fun waste(r: SliceResult): Double {
        val w = settings.profile.widths.innerWall
        return (r.stats.featureMm[Feature.PRIME_TOWER] ?: 0.0) * w * settings.profile.layerHeight + r.stats.chuteFilamentMm * Math.PI * 0.875 * 0.875
    }

    @Test
    fun flushIntoInfillAndColourAwarePurgeCutWaste() {
        val a = SampleModels.box(0f, 0f, 0f, 50f, 50f, 12f)
        val b = SampleModels.box(56f, 0f, 0f, 106f, 50f, 12f)
        val mesh = colored("infill", a + b, ByteArray(24) { if (it < 12) 0 else 1 })
        // File G-code bernama sama ditimpa slice berikutnya, jadi matriks dibaca langsung.
        fun run(p: PurgeOptions) = Slicer(settings.copy(tools = two, purge = p)).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out)
            .let { it to matrix(it.gcode.readText()) }
        val (standard, standardMatrix) = run(PurgeOptions(level = PurgeLevel.STANDARD, intoInfill = false))
        val (infill, infillMatrix) = run(PurgeOptions(level = PurgeLevel.STANDARD, intoInfill = true))
        val auto = run(PurgeOptions(level = PurgeLevel.AUTO, intoInfill = true)).first
        assertEquals(standard.stats.toolChanges, infill.stats.toolChanges)
        // Tanpa buang ke infill: saluran membuang sisa nozzle + minimum Creality Print di setiap ganti.
        assertEquals(listOf(0, 243, 243, 0), standardMatrix)
        // Buang ke model: bagian dalam cukup luas, jadi saluran hanya diberi buangan minimum; sisa nozzle masuk ke model.
        assertEquals(listOf(0, 1, 1, 0), infillMatrix)
        assertTrue(infill.warnings.any { it.contains("dialihkan ke infill") })
        assertTrue("infill menyerap sisa warna: ${waste(infill)} < ${waste(standard)}", waste(infill) < waste(standard) * 0.6)
        assertTrue("otomatis per warna (merah ↔ biru) lebih hemat: ${waste(auto)} <= ${waste(infill)}", waste(auto) <= waste(infill) + 1e-6)
        assertEquals(0.0, run(PurgeOptions(tower = false)).first.stats.featureMm[Feature.PRIME_TOWER] ?: 0.0, 0.0)
        // Gelap → terang butuh pembersihan lebih banyak daripada terang → gelap.
        val p = PurgeOptions()
        assertTrue(p.volume("#000000", "#FFFFFF") > 2 * p.volume("#FFFFFF", "#000000"))
        assertEquals(PurgeOptions.AUTO_MIN, p.volume("#FF0000", "#FF0000"), 1e-9)
        // Total per ganti tetap sama: saluran + yang dicetak slicer = volume nozzle + minimum + pembersihan warna.
        for (q in listOf(p, p.copy(intoInfill = false))) {
            assertEquals(243 + p.volume("#000000", "#FFFFFF"), q.chuteBase + q.slicerVolume("#000000", "#FFFFFF"), 1e-9)
        }
        assertEquals(PurgeOptions.CHUTE_FLOOR, p.chuteBase, 0.0)
    }

    @Test
    fun nozzleIsWipedAfterEveryFilamentChangeUnlessTurnedOff() {
        val a = SampleModels.box(0f, 0f, 0f, 15f, 15f, 3f)
        val b = SampleModels.box(20f, 0f, 0f, 35f, 15f, 3f)
        val mesh = colored("lap", a + b, ByteArray(24) { if (it < 12) 0 else 1 })
        fun run(p: PurgeOptions) = Slicer(settings.copy(tools = two, purge = p)).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out)
        val on = run(PurgeOptions(wipe = true))
        val g = on.gcode.readText()
        val target = settings.profile.nozzleTemp
        // Sesudah T: target suhu awal dipasang lagi tanpa menunggu, filamen langsung ditarik, lalu ke posisi saluran dan
        // lap di sikat silikon (urutan makro firmware sendiri).
        val wiped = Regex(
            "\nT\\d\nM104 S(\\d+)[^\n]*\nM83\nG1 E-[\\d.]+ F\\d+\n; WIPE_NOZZLE\nG90\nG1 Z[\\d.]+ F600\nBOX_GO_TO_EXTRUDE_POS\nBOX_NOZZLE_CLEAN\nG90\nM83\n",
        ).findAll(g).toList()
        assertEquals(on.stats.toolChanges, wiped.size)
        // Ganti pertama bisa terjadi di layer pertama (target layer pertama); sesudahnya selalu target cetak.
        assertTrue("suhu tidak diubah: selalu target awal", wiped.drop(1).all { it.groupValues[1].toInt() == target })
        // Tidak ada perubahan suhu lain dan tidak pernah menunggu suhu (nozzle diam) selama cetak.
        val body = g.substringAfter(";LAYER_CHANGE")
        val fromLayer2 = body.substringAfter(";LAYER_CHANGE")
        assertTrue(Regex("\nM104 S(\\d+)").findAll(fromLayer2).all { it.groupValues[1].toInt() == target })
        assertFalse(body.contains("\nM109"))
        // Bawaan: tanpa lap sesudah ganti filamen (paling cepat); lap hanya sekali di awal cetak.
        val off = run(PurgeOptions())
        val og = off.gcode.readText()
        assertFalse(og.substringAfter(";LAYER_CHANGE").contains("BOX_NOZZLE_CLEAN"))
        // Tanpa lap pun filamen langsung ditarik sesudah tiap ganti filamen.
        assertEquals(off.stats.toolChanges, Regex("\nT\\d\nM104 S\\d+[^\n]*\nM83\nG1 E-").findAll(og.substringAfter(";LAYER_CHANGE")).count())
        assertTrue(on.stats.printSeconds > off.stats.printSeconds)
    }

    @Test
    fun partsSideBySideAlternateToolsEveryLayerWithPrimeTower() {
        val a = SampleModels.box(0f, 0f, 0f, 15f, 15f, 6f)
        val b = SampleModels.box(20f, 0f, 0f, 35f, 15f, 6f)
        val mesh = colored("dua-kotak", a + b, ByteArray(24) { if (it < 12) 0 else 1 })
        val r = slice(mesh)
        val g = r.gcode.readText()
        assertTrue(g.contains("\nT0\n") || g.contains("\nT1\n"))
        assertTrue("ganti filamen K2", g.contains("G1 X0 Y160 F30000\n"))
        assertTrue(g.contains(";TYPE:Prime tower"))
        assertTrue(g.contains("; filament_colour = #E53935;#1E88E5"))
        // Firmware K2 (metadata.py Klipper K2) membaca warna & matriks buangan ini saat menjalankan T0/T1.
        assertTrue(g.contains("; default_filament_colour = #E53935;#1E88E5\n"))
        assertTrue(Regex("flush_multiplier\\s*=\\s*([\\d.]+)").containsMatchIn(g))
        // Model kecil: isian jarang tidak cukup untuk semua sisa warna, sisanya ke prime tower atau saluran.
        val m = matrix(g)
        assertEquals(0, m[0]); assertEquals(0, m[3])
        assertTrue("saluran paling sedikit buangan minimum: $m", m[1] >= PurgeOptions.CHUTE_FLOOR && m[2] >= PurgeOptions.CHUTE_FLOOR)
        val changes01 = Regex("\nT1\n").findAll(g).count()
        val changes10 = r.stats.toolChanges - changes01
        assertEquals((changes01 * m[1] + changes10 * m[2]) / (Math.PI * 0.875 * 0.875), r.stats.chuteFilamentMm, 1e-6)
        // Tiap layer memakai kedua warna; urutan berselang agar satu ganti per layer.
        assertEquals(r.stats.layers, r.stats.toolChanges)
        assertEquals(2, r.stats.toolFilamentMm.size)
        assertTrue(r.stats.toolFilamentMm.all { it > 100 })
        assertEquals(2, r.tools.size)
        // Dinding luar alat 0 hanya di kotak kiri, alat 1 hanya di kotak kanan (model dipusatkan di X 150).
        val mid = 150f
        for ((tool, x) in segments(r, Feature.OUTER_WALL, 5)) {
            if (tool == 0) assertTrue("alat 0 di kiri: $x", x < mid) else assertTrue("alat 1 di kanan: $x", x > mid)
        }
        // Prime tower tidak bertumpuk dengan model.
        val tower = r.preview[5].lines[Feature.PRIME_TOWER]!!
        val minTowerX = (0 until tower.size / 2).minOf { tower[2 * it] }
        val maxTowerX = (0 until tower.size / 2).maxOf { tower[2 * it] }
        assertTrue(maxTowerX < 150 - 17.5 - 5 || minTowerX > 150 + 17.5 + 5)
    }

    @Test
    fun stackedPartsChangeFilamentOnceAndTowerStopsAfterIt() {
        val bottom = SampleModels.box(0f, 0f, 0f, 20f, 20f, 4f)
        val top = SampleModels.box(0f, 0f, 4f, 20f, 20f, 8f)
        val r = slice(colored("tumpuk", bottom + top, ByteArray(24) { if (it < 12) 0 else 1 }))
        val g = r.gcode.readText()
        assertEquals(1, r.stats.toolChanges)
        assertEquals(1, Regex("\nT1\n").findAll(g).count())
        assertTrue(g.indexOf("\nT0\n") < g.indexOf("\nT1\n"))
        val lastTowerLayer = r.preview.indexOfLast { it.lines.containsKey(Feature.PRIME_TOWER) }
        val changeLayer = r.preview.indexOfFirst { l -> l.tools!!.values.any { t -> t.any { it.toInt() == 1 } } }
        assertEquals(changeLayer, lastTowerLayer)
        assertFalse(r.preview.last().lines.containsKey(Feature.PRIME_TOWER))
        // Pratinjau 3D: jalur dikelompokkan per fitur × filamen tanpa kehilangan segmen.
        val paths = com.filatune.k2.ui.viewer.Geometry.toolpaths(r)
        assertEquals(setOf(0, 1), paths.features.map { it.tool }.toSet())
        val segments = r.preview.sumOf { l -> l.lines.values.sumOf { it.size / 4 } }
        assertEquals(segments * 2, paths.totalVertices)
        val outerTop = paths.features.first { it.feature == Feature.OUTER_WALL && it.tool == 1 }
        assertEquals(0, outerTop.endOf(changeLayer - 1))
        assertTrue(outerTop.endOf(changeLayer) > 0)
    }

    /** Prisma tegak dari poligon cembung [xy] (berlawanan jarum jam) antara z0 dan z1, normal keluar. */
    private fun prism(xy: List<Pair<Float, Float>>, z0: Float, z1: Float): FloatArray {
        val t = ArrayList<Float>()
        val n = xy.size
        fun p(i: Int, z: Float) = listOf(xy[i % n].first, xy[i % n].second, z)
        for (i in 1 until n - 1) { t += p(0, z1) + p(i, z1) + p(i + 1, z1); t += p(0, z0) + p(i + 1, z0) + p(i, z0) }
        for (i in 0 until n) { t += p(i, z0) + p(i + 1, z0) + p(i + 1, z1); t += p(i, z0) + p(i + 1, z1) + p(i, z1) }
        return t.toFloatArray()
    }

    @Test
    fun embeddedTextKeepsItsOutlineFromTheFirstLayerAtAnyLayerHeight() {
        // Pelat 60 × 30 × 2 mm dengan tulisan (goresan miring) berwarna lain yang tertanam 0,6 mm dari muka bawah,
        // seperti teks Creality Print. Total keliling tulisan > keliling pelat: dulu warna tulisan dianggap warna utama
        // pelat sehingga warna pelat menimpa tulisan di layer alas, tergantung tinggi layer.
        val widths = listOf(0.45f, 0.7f, 0.9f, 1.2f, 1.5f)
        val strokes = widths.mapIndexed { k, w -> val x = 6f + 10.5f * k; listOf(x to 5f, x + w to 5f, x + 6f + w to 25f, x + 6f to 25f) }
        val plate = SampleModels.box(0f, 0f, 0f, 60f, 30f, 2f)
        val tris = strokes.fold(plate) { acc, st -> acc + prism(st, 0f, 0.6f) }
        val mesh = colored("teks", tris, ByteArray(tris.size / 9) { if (it < 12) 0 else 1 })
        for (lh in listOf(0.1, 0.14)) {
            val tune = TuneOptions(layerHeight = lh)
            val r = Slicer(SliceSettings(tune.applyTo(settings.profile), tools = two, tune = tune))
                .slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out)
            val textLayers = r.preview.indices.filter { r.preview[it].z <= 0.6 + 1e-6 }
            assertTrue(textLayers.size >= 3)
            for (l in textLayers) {
                val blue = segments(r, Feature.OUTER_WALL, l).filter { it.first == 1 }.map { it.second }
                // Model dipusatkan di X 150: pelat 120..180, goresan k di 126 + 10,5k .. 132 + 10,5k + lebar.
                widths.forEachIndexed { k, w ->
                    val x0 = 126 + 10.5f * k; val x1 = 132 + 10.5f * k + w
                    assertTrue("garis tepi tulisan $k (lebar $w) di layer $l, tinggi layer $lh", blue.any { it > x0 - 0.5f && it < x1 + 0.5f })
                }
            }
            // Di atas tulisan pelat kembali satu warna.
            assertTrue(segments(r, Feature.OUTER_WALL, r.preview.size - 1).all { it.first == 0 })
        }
    }

    @Test
    fun paintedSideFaceColoursOnlyABandAlongThatFace() {
        val tris = SampleModels.box(0f, 0f, 0f, 20f, 20f, 10f)
        // Sisi kanan (x = 20, segitiga 8 & 9) dilukis biru.
        val ids = ByteArray(12) { if (it == 8 || it == 9) 1 else 0 }
        val r = slice(colored("sisi-biru", tris, ids))
        val layer = r.preview.size / 2
        val walls = segments(r, Feature.OUTER_WALL, layer) + segments(r, Feature.INNER_WALL, layer)
        val blue = walls.filter { it.first == 1 }
        assertTrue("ada dinding biru", blue.isNotEmpty())
        // Model 150 ± 10: area biru hanya pita dekat sisi kanan (x = 160).
        assertTrue(blue.all { it.second > 160 - 3.0 })
        assertTrue(walls.any { it.first == 0 && it.second < 150 })
        assertTrue(r.stats.toolChanges > 0)
        // Sisi biru utuh dari layer pertama sampai teratas (atap/alas warna dasar tidak menimpanya).
        for (l in listOf(0, 1, r.preview.size - 2, r.preview.size - 1)) {
            val w = segments(r, Feature.OUTER_WALL, l) + segments(r, Feature.BOTTOM, l) + segments(r, Feature.TOP, l)
            assertTrue("biru di layer $l", w.any { it.first == 1 && it.second > 160 - 3.0 })
        }
    }

    @Test
    fun paintedTopFaceColoursTheTopShell() {
        val tris = SampleModels.box(0f, 0f, 0f, 20f, 20f, 6f)
        val ids = ByteArray(12) { if (it == 2 || it == 3) 1 else 0 }
        val r = slice(colored("atap-biru", tris, ids))
        val last = r.preview.last()
        val topTools = last.tools!![Feature.TOP]!!
        assertTrue(topTools.isNotEmpty() && topTools.all { it.toInt() == 1 })
        // Layer bawah tidak memakai biru.
        assertTrue(r.preview[2].tools!!.values.all { t -> t.all { it.toInt() == 0 } })
    }

    /** Bola UV (normal keluar) dengan pita & tutup atas dilukis biru. */
    private fun paintedSphere(r: Float, rings: Int, segs: Int): Mesh {
        val tris = ArrayList<Float>()
        val ids = ArrayList<Byte>()
        fun p(i: Int, j: Int): FloatArray {
            val th = Math.PI * i / rings
            val ph = 2 * Math.PI * j / segs
            return floatArrayOf((r * Math.sin(th) * Math.cos(ph)).toFloat(), (r * Math.sin(th) * Math.sin(ph)).toFloat(), (r - r * Math.cos(th)).toFloat())
        }
        for (i in 0 until rings) for (j in 0 until segs) {
            val a = p(i, j); val b = p(i + 1, j); val c = p(i + 1, j + 1); val d = p(i, j + 1)
            val blue = i > rings * 0.85 || (i in rings * 2 / 5..rings / 2 && j % 12 < 5)
            for (t in listOf(arrayOf(a, d, c), arrayOf(a, c, b))) {
                if (t[0].contentEquals(t[1]) || t[1].contentEquals(t[2]) || t[0].contentEquals(t[2])) continue
                t.forEach { v -> v.forEach { tris += it } }
                ids += if (blue) 1 else 0
            }
        }
        return colored("bola", tris.toFloatArray(), ids.toByteArray())
    }

    @Test
    fun paintedSphereSlicesInReasonableTime() {
        val mesh = paintedSphere(15f, 120, 160)
        val t0 = System.nanoTime()
        val plain = slice(mesh.withoutColors(), plan = null)
        val t1 = System.nanoTime()
        val multi = slice(mesh)
        val t2 = System.nanoTime()
        println("bola ${mesh.triangleCount} segitiga: satu warna ${(t1 - t0) / 1_000_000} ms, dua warna ${(t2 - t1) / 1_000_000} ms, ganti ${multi.stats.toolChanges}")
        assertTrue(multi.stats.toolChanges > 10)
        assertTrue(multi.stats.toolFilamentMm[1] > 50)
        assertTrue(plain.stats.filamentMm > 0)
    }

    @Test
    fun singleSlotMappingSlicesAsOneColour() {
        val a = SampleModels.box(0f, 0f, 0f, 15f, 15f, 5f)
        val b = SampleModels.box(20f, 0f, 0f, 35f, 15f, 5f)
        val mesh = colored("dua-kotak", a + b, ByteArray(24) { if (it < 12) 0 else 1 })
        val r = slice(mesh, plan = null)
        val g = r.gcode.readText()
        assertEquals(0, r.stats.toolChanges)
        assertFalse(g.contains(";TYPE:Prime tower"))
        assertFalse(g.contains("\nT1\n"))
        assertTrue(r.tools.isEmpty())
        assertTrue(r.preview.all { it.tools == null })
    }
}
