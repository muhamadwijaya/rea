package com.filatune.k2

import com.filatune.k2.backend.history.HistorySummary
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.InterfacePattern
import com.filatune.k2.backend.slicer.IroningPattern
import com.filatune.k2.backend.slicer.IroningType
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportPattern
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.backend.slicer.SupportType
import com.filatune.k2.backend.slicer.SurfaceOptions
import com.filatune.k2.backend.slicer.TreeOptions
import com.filatune.k2.backend.slicer.TuneOptions
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Riwayat cetak: model + semua parameter tersimpan utuh, bisa dibaca ulang, dan bisa dihapus. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrintHistoryTest {
    private val summary = HistorySummary("Hyper PLA", "Standard", 3725.0, 12.4, 100, 0.2, "15% Gyroid", 20.0, 20.0, 20.0)

    private val params = SliceParams(
        filamentId = "hyper-petg",
        nozzle = 0.6,
        option = ResultOption.STRONG,
        temps = TempOverride(nozzle = 245, bed = 75, chamber = 40),
        support = SupportOptions(
            type = SupportType.TREE,
            style = SupportStyle.TREE_STRONG,
            thresholdAngle = 45,
            onPlateOnly = false,
            supportBridges = false,
            pattern = SupportPattern.GYROID,
            patternSpacing = 3.5,
            wallLoops = 2,
            topZ = 0.15,
            xyDistance = 0.6,
            topInterfaceLayers = 3,
            interfacePattern = InterfacePattern.CONCENTRIC,
            tree = TreeOptions(branchAngle = 55, branchDistance = 3.0, branchDiameter = 4.0, tipDiameter = 1.2),
            raftLayers = 2,
        ),
        brim = BrimMode.ON,
        infill = InfillPattern.TPMS_D,
        infillPercent = 35,
        surface = SurfaceOptions(
            top = InfillPattern.HILBERT,
            bottom = InfillPattern.CONCENTRIC,
            internal = InfillPattern.MONOTONIC,
            ironing = IroningType.TOPMOST,
            ironingPattern = IroningPattern.CONCENTRIC,
            ironingFlow = 18,
            ironingSpacing = 0.12,
        ),
        tune = TuneOptions(
            layerHeight = 0.28, walls = 4, topLayers = 6, bottomLayers = 5, speedPercent = 80,
            wallOrder = com.filatune.k2.backend.model.WallOrder.OUTER_INNER,
            speed = com.filatune.k2.backend.slicer.SpeedTune(
                outerWall = 300, sparseInfill = 600, firstLayer = 120, maxFlow = 32.5, accel = 20000, firstLayerAccel = 2000, minLayerTime = 0,
                outerAccel = 4000, cornerSpeed = 5, decelPercent = 40, infillWallOverlap = 35,
            ),
        ),
        scalePercent = 150.0,
        orientation = Orientation(90.0, 0.0, 45.0),
    )

    private fun tempDir(): File = Files.createTempDirectory("history").toFile()

    @Test
    fun savedEntryKeepsModelParamsAndGcode() {
        val root = tempDir()
        val store = PrintHistory(root)
        val mesh = SampleModels.cube()
        val gcode = File(tempDir(), "a.gcode").apply { writeText("; test\nG1 X1\n") }
        val saved = store.save(mesh, params, summary, gcode, "kubus.gcode", byteArrayOf(1, 2, 3), printed = true, now = 1_000L)

        val list = store.list()
        assertEquals(1, list.size)
        val e = list.single()
        assertEquals(saved.id, e.id)
        assertEquals(params, e.params)
        assertEquals(summary, e.summary)
        assertEquals("kubus.gcode", e.gcodeName)
        assertTrue(e.printed)
        assertEquals(gcode.readText(), e.gcodeFile.readText())
        assertArrayEquals(byteArrayOf(1, 2, 3), e.thumbFile.readBytes())

        // Model tersimpan sebagai STL dan terbaca kembali dengan segitiga yang sama.
        val back = store.loadMesh(e)
        assertEquals(mesh.triangleCount, back.triangleCount)
        assertEquals(mesh.bounds.sizeX, back.bounds.sizeX, 1e-4)
        assertEquals(mesh.bounds.sizeZ, back.bounds.sizeZ, 1e-4)

        // Tidak ada folder sementara yang tertinggal.
        assertTrue(root.listFiles()!!.none { it.name.startsWith(".") })
    }

    @Test
    fun listIsNewestFirstAndSkipsBrokenEntries() {
        val root = tempDir()
        val store = PrintHistory(root)
        val mesh = SampleModels.cube()
        val old = store.save(mesh, SliceParams("hyper-pla", 0.4, ResultOption.STANDARD), summary, null, "a.gcode", null, printed = false, now = 1_000L)
        val new = store.save(mesh, params, summary, null, "b.gcode", null, printed = false, now = 2_000L)
        File(root, "rusak").apply { mkdirs(); File(this, PrintHistory.ENTRY).writeText("{bukan json") }
        File(root, "kosong").mkdirs()

        val ids = store.list().map { it.id }
        assertEquals(listOf(new.id, old.id), ids)
        assertFalse(old.gcodeFile.exists())

        // Entri rusak tetap bisa dihapus; id yang keluar dari folder riwayat ditolak.
        assertTrue(store.delete("rusak"))
        assertFalse(File(root, "rusak").exists())
        assertFalse(store.delete("../luar"))
        assertFalse(store.delete(".x.tmp"))
        assertFalse(store.delete(""))
    }

    @Test
    fun markPrintedAndDelete() {
        val store = PrintHistory(tempDir())
        val e = store.save(SampleModels.cube(), params, summary, null, "c.gcode", null, printed = false)
        assertFalse(store.get(e.id)!!.printed)
        store.markPrinted(e.id)
        assertTrue(store.get(e.id)!!.printed)
        assertNotNull(store.get(e.id))
        assertTrue(store.delete(e.id))
        assertEquals(null, store.get(e.id))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun unknownEnumValuesFallBackToDefaults() {
        // Riwayat dari versi lain (nama pola yang tidak dikenal) tetap terbaca dengan nilai bawaan.
        val json = PrintHistory.encode(params)
            .put("option", "TIDAK_ADA")
            .put("infill", "POLA_BARU")
        val p = PrintHistory.decodeParams(json)
        assertEquals(SliceParams("x", 0.4, ResultOption.STANDARD).option, p.option)
        assertEquals(null, p.infill)
        assertEquals(params.surface, p.surface)
        assertEquals(params.support, p.support)
    }
}
