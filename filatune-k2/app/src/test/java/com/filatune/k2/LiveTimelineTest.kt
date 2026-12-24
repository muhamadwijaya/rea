package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.live.GcodeException
import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.backend.live.LiveCursor
import com.filatune.k2.backend.live.LiveObservation
import com.filatune.k2.backend.live.LiveTracker
import com.filatune.k2.backend.live.Playhead
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.GcodeWriter
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.ui.live.toolColorHex
import com.filatune.k2.ui.viewer.Geometry
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Timeline G-code (parser + perencana waktu) dan pelacak live yang menggerakkan playhead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveTimelineTest {

    private fun parse(text: String): GcodeTimeline {
        val bytes = text.toByteArray()
        return GcodeTimeline.parse(bytes.inputStream(), bytes.size.toLong())
    }

    @Test
    fun slicedCubeMatchesSlicerLayersOffsetsAndTime() {
        val p = (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values
        val out = Files.createTempDirectory("live").toFile()
        val r = Slicer(SliceSettings(p, appVersion = "test")).slice(SampleModels.cube().placed(100.0, Orientation.NONE, 150.0, 150.0), out)
        val tl = GcodeTimeline.parse(r.gcode)
        val bytes = r.gcode.readBytes()

        assertEquals("jumlah layer sama dengan slicer", r.stats.layers, tl.layerCount)
        for (l in 0 until tl.layerCount) {
            assertEquals("Z layer ${l + 1}", r.preview[l].z, tl.layerZ[l].toDouble(), 1e-3)
        }
        // Setiap gerakan menunjuk awal baris G0/G1 aslinya di file (dipakai sinkron posisi baca Klipper).
        for (i in 0 until tl.moveCount step 37) {
            val o = tl.offset(i)
            assertTrue("offset $i di awal baris", o == 0 || bytes[o - 1] == '\n'.code.toByte())
            val head = String(bytes, o, 3, Charsets.US_ASCII)
            assertTrue("baris gerakan: '$head'", head.startsWith("G1") || head.startsWith("G0") || head.startsWith("G2") || head.startsWith("G3"))
        }
        // Jenis jalur dari komentar ;TYPE: sama dengan ringkasan slicer.
        val seen = (0 until tl.moveCount).mapNotNull { tl.feature(it) }.toSet()
        val expected = r.stats.featureMm.filterValues { it > 0 }.keys
        assertTrue("fitur $expected ⊆ $seen", seen.containsAll(expected))
        // Perencana gerak vs perkiraan slicer: urutan besar yang sama.
        val ratio = tl.duration / r.stats.printSeconds
        assertTrue("durasi ${tl.duration} vs slicer ${r.stats.printSeconds}", ratio in 0.6..1.6)
        // Waktu naik monoton, posisi di dalam plat.
        for (i in 0 until tl.moveCount) assertTrue(tl.endTime(i) >= tl.startTime(i))
        assertTrue(tl.minX >= 0f && tl.maxX <= 300f && tl.minY >= 0f && tl.maxY <= 300f)
        assertEquals(20.0, tl.maxZ.toDouble(), 0.5)
        // Kotak objek tanpa garis purge: sama dengan batas hasil slicer.
        val b = tl.objectBounds
        assertEquals(r.stats.minX, b[0].toDouble(), 0.6); assertEquals(r.stats.maxX, b[2].toDouble(), 0.6)
        assertEquals(r.stats.minY, b[1].toDouble(), 0.6); assertEquals(r.stats.maxY, b[3].toDouble(), 0.6)
        assertTrue("purge di luar objek", tl.minX < b[0] - 5f || tl.minY < b[1] - 5f)
        out.deleteRecursively()
    }

    @Test
    fun parsesArcsRelativeModesCompactFormAndRetracts() {
        val g = """
            G28
            G90
            M82
            G92 E0
            M204 S5000
            ;LAYER_CHANGE
            ;Z:0.2
            G1 Z0.2 F600
            G1X20Y20F6000
            ;TYPE:Outer wall
            G1 X20 Y20 E0.5 F1200
            G3 X30 Y10 I10 J0 E2.0
            G1 E1.2 ; retract (E absolut turun)
            M83
            G91
            G1 X5 Y0 E0.3
            G90
            ;LAYER_CHANGE
            ;Z:0.4
            G1 Z0.4
            ;TYPE:Sparse infill
            G1 X10 Y10 E0.5
        """.trimIndent() + "\n"
        val tl = parse(g)
        assertEquals(2, tl.layerCount)
        assertEquals(0.2f, tl.layerZ[0], 1e-6f)
        assertEquals(0.4f, tl.layerZ[1], 1e-6f)

        // Busur G3 (I/J) dipecah jadi segmen ≤ 1 mm yang semuanya di lingkaran r = 10 sekitar (30, 20).
        val arc = (1..tl.moveCount).filter { p ->
            val i = p - 1
            tl.feature(i) == Feature.OUTER_WALL && tl.x(p) > 20.001f && tl.y(p) < 19.999f && abs(tl.z(p) - 0.2f) < 1e-4f && tl.x(p) <= 30.001f
        }
        assertTrue("busur ${arc.size} segmen", arc.size >= 15)
        for (p in arc) assertEquals(10.0, hypot(tl.x(p) - 30.0, tl.y(p) - 20.0), 0.01)
        val last = arc.last()
        assertEquals(30f, tl.x(last), 1e-3f); assertEquals(10f, tl.y(last), 1e-3f)

        // Retraksi (E turun, tanpa XY) = gerak diam bukan ekstrusi; G91 relatif → X naik 5 mm; M83 E positif = ekstrusi.
        val retract = last // gerakan berikutnya
        assertFalse(tl.isExtrusion(retract))
        assertEquals(tl.x(retract), tl.x(retract + 1), 1e-6f)
        assertTrue(tl.endTime(retract) > tl.startTime(retract))
        val rel = retract + 1
        assertTrue(tl.isExtrusion(rel))
        assertEquals(35f, tl.x(rel + 1), 1e-3f)
        assertEquals(10f, tl.y(rel + 1), 1e-3f)
        // Layer 2: jenis jalur dari ;TYPE:, gerakan terakhir ke (10, 10, 0.4).
        val n = tl.moveCount
        assertEquals(Feature.SPARSE, tl.feature(n - 1))
        assertEquals(10f, tl.x(n), 1e-4f); assertEquals(0.4f, tl.z(n), 1e-4f)
        assertEquals(1, tl.layerOf(n - 1))
        assertEquals(0, tl.layerOf(rel))

        // Offset byte: bentuk ringkas "G1X20Y20F6000" juga terbaca dan offset-nya tepat.
        val compact = (0 until n).first { tl.x(it + 1) == 20f && tl.y(it + 1) == 20f }
        assertTrue(g.substring(tl.offset(compact)).startsWith("G1X20Y20F6000"))
        assertEquals(compact, tl.moveAtOffset(tl.offset(compact).toLong()))
    }

    @Test
    fun trapezoidTimeForStraightMove() {
        // 100 mm @ 100 mm/s, a = 5000 mm/s²: 2·(v/a) + (d − v²/a)/v = 0.04 + 0.98 = 1.02 s.
        val tl = parse("G90\nM83\nM204 S5000\nG1 X0 Y150 Z0.2 F600\nG1 X100 Y150 E3 F6000\n")
        val i = tl.moveCount - 1
        assertEquals(1.02, tl.endTime(i) - tl.startTime(i), 0.01)
    }

    @Test
    fun rejectsFilesWithoutExtrusion() {
        try {
            parse("G28\nG1 X10 Y10 F3000\nG1 X20 Y20\n")
            fail("harus menolak file tanpa ekstrusi")
        } catch (e: GcodeException) {
            assertTrue(e.message!!.contains("ekstrusi"))
        }
    }

    @Test
    fun liveGeometryKeepsPrintOrderAndCullsTravel() {
        val tl = parse("G90\nM83\n;LAYER_CHANGE\n;Z:0.2\nG1 Z0.2 F600\nG1 X10 Y10 F6000\n;TYPE:Outer wall\nG1 X20 Y10 E1 F1200\nG1 X30 Y30 F6000\nG1 X30 Y40 E1\n")
        val g = Geometry.live(tl)
        assertEquals(tl.moveCount * 2, g.vertexCount)
        val buf = g.data.duplicate().order(ByteOrder.nativeOrder())
        for (i in 0 until tl.moveCount) {
            val meta = buf.getShort((2 * i) * Geometry.PATH_STRIDE + 6).toInt() and 0xFFFF
            val kind = meta shr 12
            if (tl.isExtrusion(i)) assertEquals(tl.feature(i)!!.ordinal, kind) else assertEquals(GcodeTimeline.TRAVEL.toInt(), kind)
            assertEquals(meta, g.meta(i).toInt() and 0xFFFF)
        }
    }

    @Test
    fun filamentChangesAndHeaderColoursColourTheLivePaths() {
        val tl = parse(
            "; filament_colour = #e53935;#1E88E5\n; default_filament_colour = \"\";\"\"\nG90\nM83\nT0\n" +
                ";LAYER_CHANGE\n;Z:0.2\nG1 Z0.2 F600\nG1 X10 Y10 F6000\n;TYPE:Outer wall\nG1 X20 Y10 E1 F1200\n" +
                "T1\nBOX_NOZZLE_CLEAN\nG1 X30 Y30 F6000\nG1 X30 Y40 E1\nTIMELAPSE_TAKE_FRAME\nG1 X40 Y40 E1\n",
        )
        assertEquals(listOf("#E53935", "#1E88E5"), tl.filamentColors)
        assertTrue(tl.multiTool)
        assertEquals(listOf(0, 1), tl.usedTools.toList())
        val first = (0 until tl.moveCount).first { tl.isExtrusion(it) }
        val last = (0 until tl.moveCount).last { tl.isExtrusion(it) }
        assertEquals(0, tl.toolOf(first))
        assertEquals(1, tl.toolOf(last))
        // Ganti filamen & lap nozzle memakan waktu (playhead berhenti di saluran, warna baru muncul sesudahnya).
        assertTrue("durasi termasuk ganti filamen: ${tl.duration}", tl.duration > GcodeWriter.TOOL_CHANGE_SECONDS + GcodeWriter.WIPE_SECONDS)
        val g = Geometry.live(tl)
        for (i in 0 until tl.moveCount) {
            val meta = g.meta(i).toInt() and 0xFFFF
            assertEquals(tl.toolOf(i), Geometry.metaTool(meta))
            if (tl.isExtrusion(i)) assertEquals(tl.feature(i)!!.ordinal, Geometry.metaKind(meta))
        }
        // Tanpa header warna & tanpa T: satu filamen, warna dari pilihan aplikasi.
        val plain = parse("G90\nM83\nG1 X10 Y10 F6000\nG1 X20 Y10 E1 F1200\n")
        assertTrue(plain.filamentColors.isEmpty())
        assertEquals(listOf("#123456"), plain.toolColorHex("#123456"))
        assertEquals(listOf("#E53935", "#1E88E5"), tl.toolColorHex("#123456"))
    }

    @Test
    fun multiColourSliceShowsEachFilamentColourInPrintPreview() {
        val p = (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values
        val out = Files.createTempDirectory("live-mc").toFile()
        val a = SampleModels.box(0f, 0f, 0f, 20f, 20f, 4f)
        val b = SampleModels.box(26f, 0f, 0f, 46f, 20f, 4f)
        val colors = com.filatune.k2.backend.slicer.MeshColors(
            ByteArray(24) { if (it < 12) 0 else 1 },
            listOf(com.filatune.k2.backend.slicer.ModelColor(0xFFE53935.toInt(), "Merah"), com.filatune.k2.backend.slicer.ModelColor(0xFF1E88E5.toInt(), "Biru")),
        )
        val model = com.filatune.k2.backend.slicer.Mesh("dua-warna", a + b, colors).placed(100.0, Orientation.NONE, 150.0, 150.0)
        val plan = com.filatune.k2.backend.slicer.ToolPlan(
            listOf(0, 1),
            listOf(com.filatune.k2.backend.slicer.ToolSpec("1A", "#E53935", "PLA"), com.filatune.k2.backend.slicer.ToolSpec("1B", "#1E88E5", "PLA")),
        )
        val r = Slicer(SliceSettings(p, appVersion = "test", tools = plan)).slice(model, out)
        val tl = GcodeTimeline.parse(r.gcode)
        assertEquals(listOf("#E53935", "#1E88E5"), tl.filamentColors)
        assertEquals(listOf(0, 1), tl.usedTools.toList())
        // Setiap pergantian alat di timeline = satu ganti filamen di G-code.
        val switches = (1 until tl.moveCount).count { tl.toolOf(it) != tl.toolOf(it - 1) }
        assertEquals(r.stats.toolChanges, switches)
    }

    // ---------- pelacak live ----------

    /** 60 layer × persegi 40 mm, ~1,7 s per layer. */
    private fun squares(layers: Int = 60): GcodeTimeline {
        val sb = StringBuilder("G90\nM83\nM204 S5000\n")
        for (l in 1..layers) {
            val z = 0.2 * l
            sb.append(";LAYER_CHANGE\n;Z:${"%.1f".format(java.util.Locale.US, z)}\nG1 Z${"%.1f".format(java.util.Locale.US, z)} F600\nG1 X100 Y100 F12000\n;TYPE:Outer wall\n")
            sb.append("G1 X140 Y100 E1 F6000\nG1 X140 Y140 E1\nG1 X100 Y140 E1\nG1 X100 Y100 E1\n")
        }
        return parse(sb.toString())
    }

    private fun positionAt(tl: GcodeTimeline, t: Double): FloatArray {
        val i = tl.moveAt(t)
        val out = FloatArray(3)
        tl.position(i, tl.fraction(i, t), out)
        return out
    }

    private fun obs(tl: GcodeTimeline, at: Long, t: Double, state: PrintState = PrintState.PRINTING): LiveObservation {
        val p = positionAt(tl, t)
        return LiveObservation(at, state, layer = tl.layerOf(tl.moveAt(t)) + 1, x = p[0].toDouble(), y = p[1].toDouble(), z = p[2].toDouble())
    }

    @Test
    fun trackerLocksOntoNozzlePositionAndNeverRunsBackwards() {
        val tl = squares()
        val tracker = LiveTracker(tl)
        val cursor = LiveCursor()
        val s = 1_000_000_000L
        var last = -1.0
        // Printer sedikit tidak teratur: laporan tiap 0,4–0,6 s dengan waktu nyata = waktu G-code.
        var wall = 0L
        var k = 0
        while (wall < 40 * s) {
            val t = wall / 1e9 + 3.0
            tracker.observe(obs(tl, wall, t))
            val m = tracker.lastMeasure
            assertNotNull(m)
            assertTrue("sinkron posisi", m!!.precise)
            assertEquals("waktu cocok di t=$t", t, m.time, 0.08)
            // Renderer mengambil sampel 120 Hz di antara laporan: tidak pernah mundur.
            val step = if (k % 2 == 0) 400_000_000L else 600_000_000L
            var f = wall
            while (f < wall + step) {
                cursor.update(tl, tracker.playhead, f)
                assertTrue("mundur ${cursor.time} < $last", cursor.time >= last - 1e-9)
                last = cursor.time
                f += s / 120
            }
            wall += step
            k++
        }
        // Setelah terkunci, perkiraan di antara laporan tetap dekat dengan waktu nyata.
        assertEquals(wall / 1e9 + 3.0, tracker.playhead.sample(wall), 0.3)
    }

    @Test
    fun trackerPausesJumpsFinishesAndCalibratesRate() {
        val tl = squares(120)
        val s = 1_000_000_000L
        val tracker = LiveTracker(tl)
        // Printer berjalan 0,8× perkiraan G-code selama 150 s.
        var wall = 0L
        while (wall <= 150 * s) {
            tracker.observe(obs(tl, wall, 0.8 * wall / 1e9))
            wall += s / 2
        }
        assertEquals(0.8, tracker.rate, 0.08)

        // Jeda: playhead berhenti di posisi terakhir.
        val pausedAt = 0.8 * 150
        tracker.observe(obs(tl, wall, pausedAt, PrintState.PAUSED))
        assertEquals(0.0, tracker.playhead.anchor.rate, 0.0)
        val p0 = tracker.playhead.sample(wall + 5 * s)
        val p1 = tracker.playhead.sample(wall + 30 * s)
        assertEquals(p0, p1, 0.01)
        assertEquals(pausedAt, p1, 0.1)

        // Loncatan besar (mis. aplikasi dibuka di tengah cetak): playhead pindah langsung, generasi naik.
        val gen = tracker.playhead.anchor.gen
        wall += 60 * s
        tracker.observe(obs(tl, wall, 70.0))
        assertTrue(tracker.playhead.anchor.gen > gen)
        assertEquals(70.0, tracker.playhead.sample(wall), 0.1)

        // Hanya layer (tanpa posisi): perkiraan dijepit ke rentang waktu layer itu.
        val onlyLayer = LiveObservation(wall + s, PrintState.PRINTING, layer = 50)
        val m = tracker.measure(onlyLayer, tracker.playhead.sample(wall + s))!!
        val l = 49
        assertTrue(m.time >= tl.startTime(tl.layerStart(l)) - 1e-9 && m.time <= tl.endTime(tl.layerEnd(l) - 1) + 1e-9)
        assertFalse(m.precise)

        // Selesai: semua jalur tampil.
        tracker.observe(LiveObservation(wall + 2 * s, PrintState.FINISHED))
        assertEquals(tl.duration, tracker.playhead.sample(wall + 3 * s), 1e-9)
    }

    @Test
    fun trackerLeavesWrongLayerLock() {
        // Dinding yang sama berulang tiap layer: laporan layer yang tertinggal membuat pelacak terkunci
        // satu layer di belakang; setelah layer printer konsisten berbeda > 8 s, kunci dilepas.
        val tl = squares(120)
        val s = 1_000_000_000L
        val tracker = LiveTracker(tl)
        val t0 = 30.0
        val true0 = tl.layerOf(tl.moveAt(t0)) + 1
        val first = obs(tl, 0L, t0)
        // Playhead sudah dekat (tanpa loncatan), laporan layer printer tertinggal satu.
        val layerTime = tl.startTime(tl.layerStart(true0 - 1)) - tl.startTime(tl.layerStart(true0 - 2))
        tracker.playhead.jump(0L, t0 - layerTime, 1.0)
        tracker.observe(LiveObservation(0L, PrintState.PRINTING, layer = true0 - 1, x = first.x, y = first.y, z = first.z))
        assertTrue("terkunci di layer bawah", tracker.lastMeasure!!.time < t0 - 1.0)
        var wall = 0L
        while (wall < 7 * s) {
            wall += s / 2
            tracker.observe(obs(tl, wall, t0 + wall / 1e9))
        }
        assertTrue("masih mengikuti kunci lama", tracker.lastMeasure!!.time < t0 + wall / 1e9 - 1.0)
        while (wall < 12 * s) {
            wall += s / 2
            tracker.observe(obs(tl, wall, t0 + wall / 1e9))
        }
        assertEquals(t0 + wall / 1e9, tracker.lastMeasure!!.time, 0.08)
        // Laporan pertama tanpa kunci memakai layer printer, bukan perkiraan waktu yang jauh.
        val fresh = LiveTracker(tl)
        fresh.observe(obs(tl, 0L, 50.0))
        assertEquals(50.0, fresh.lastMeasure!!.time, 0.08)
    }

    @Test
    fun playheadSteersSmoothlyAndJumpResetsCursor() {
        val p = Playhead(100.0)
        val s = 1_000_000_000L
        p.setRate(0L, 1.0)
        assertEquals(10.0, p.sample(10 * s), 1e-9)
        // Koreksi +2 s: nilai yang tampil tidak meloncat, lalu meluruh ke garis baru.
        p.steer(10 * s, 12.0, 1.0)
        assertEquals(10.0, p.sample(10 * s), 1e-9)
        assertEquals(17.0, p.sample(15 * s), 0.01)
        val tl = squares(5)
        val c = LiveCursor()
        val pl = Playhead(tl.duration)
        pl.jump(0L, tl.duration * 0.8, 0.0)
        c.update(tl, pl, s)
        val far = c.time
        pl.jump(s, 1.0, 0.0)
        c.update(tl, pl, 2 * s)
        assertTrue("jump boleh mundur", c.time < far)
        assertEquals(1.0, c.time, 1e-9)
    }

    @Test
    fun printerPositionParsers() {
        val c = com.filatune.k2.backend.printer.CrealityLink.parsePosition("X:120.50 Y:98.10 Z:2.40")!!
        assertEquals(120.5, c[0], 1e-9); assertEquals(98.1, c[1], 1e-9); assertEquals(2.4, c[2], 1e-9)
        assertNull(com.filatune.k2.backend.printer.CrealityLink.parsePosition("X:1 Y:2"))
        assertNull(com.filatune.k2.backend.printer.CrealityLink.parsePosition("garbage"))
        val res = org.json.JSONObject(
            """{"result":{"status":{"motion_report":{"live_position":[10.5,20.25,0.6,123.4],"live_velocity":150.0},
               "virtual_sdcard":{"file_position":4096,"file_size":10000}}}}""",
        )
        val m = com.filatune.k2.backend.printer.MoonrakerLink.parseMotion(res, 42L)!!
        assertEquals(42L, m.atNanos)
        assertEquals(10.5, m.x!!, 1e-9); assertEquals(20.25, m.y!!, 1e-9); assertEquals(0.6, m.z!!, 1e-9)
        assertEquals(150.0, m.speed!!, 1e-9)
        assertEquals(4096L, m.filePosition)
        assertNull(com.filatune.k2.backend.printer.MoonrakerLink.parseMotion(org.json.JSONObject("""{"result":{"status":{}}}"""), 0L))
    }
}
