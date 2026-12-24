package com.filatune.k2

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.PaintMode
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SampleModels.box
import com.filatune.k2.ui.slicer.SliceJob
import com.filatune.k2.ui.slicer.SlicerViewModel
import com.filatune.k2.ui.viewer.OrbitCamera
import com.filatune.k2.ui.viewer.Picking
import java.nio.file.Files
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlateToolsVmTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private fun waitFor(timeoutMs: Long = 60_000, what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            if (cond()) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timeout: $what")
            Thread.sleep(20)
        }
    }

    private fun fresh(): SlicerViewModel {
        java.io.File(app.filesDir, "slicer-session").deleteRecursively()
        return SlicerViewModel(app).also { vm -> waitFor(what = "sesi awal") { !vm.loadingModel } }
    }

    @Test
    fun copiesAndOffsetsAreSlicedOnThePlateAndRestored() {
        val a = fresh()
        a.loadSample("cube")
        a.setCopies(4)
        a.moveBy(1000.0, -1000.0)
        val lay = a.effectivePlate()
        assertEquals(4, lay.copies)
        assertEquals(4, a.placements().size)
        // Geser dibatasi: kelompok 2×2 kubus 20 mm (46 mm) tetap di plat.
        assertEquals((K2Pro.BUILD_X - 4 - 46) / 2.0, lay.offsetX, 1e-6)
        assertEquals(-(K2Pro.BUILD_Y - 4 - 46) / 2.0, lay.offsetY, 1e-6)
        a.flexi = FlexiOptions(enabled = false, segments = 9)
        a.slice()
        waitFor(what = "slice salinan") { a.job is SliceJob.Done || a.job is SliceJob.Failed }
        val done = a.job as SliceJob.Done
        // Empat kubus: jalur mencapai pojok kanan-depan plat.
        val xs = done.result.preview.flatMap { l -> l.lines.values.flatMap { arr -> (0 until arr.size step 2).map { arr[it] } } }
        assertTrue(xs.max() > K2Pro.BUILD_X - 10)
        // Sesi menyimpan letak, salinan & opsi flexi.
        waitFor(what = "sesi tersimpan") {
            java.io.File(app.filesDir, "slicer-session/session.json").let { it.isFile && it.readText().contains("\"plate\"") }
        }
        val b = SlicerViewModel(app)
        waitFor(what = "model dipulihkan") { b.model != null }
        assertEquals(a.params, b.params)
        assertEquals(9, b.flexi.segments)
    }

    @Test
    fun tapPaintsTheHitPartAndUndoRestoresIt() {
        val vm = fresh()
        vm.loadSample("bridge")
        // Pilar & dek berbagi titik (satu bagian), jadi dipakai mode per permukaan: hanya atap dek yang kena.
        vm.paintMode = PaintMode.SURFACE
        vm.paintColor = com.filatune.k2.backend.slicer.ModelColor(0xFF2563EB.toInt(), "Biru")
        // Sinar dari atas ke tengah plat mengenai atap dek jembatan (segitiga 26 & 27).
        vm.paintAt(doubleArrayOf(150.0, 150.0, 200.0), doubleArrayOf(0.0, 0.0, -1.0))
        waitFor(what = "cat") { vm.editing == null }
        assertNotNull("cat gagal: ${vm.editNote}", vm.model?.mesh?.colors)
        val c = vm.model!!.mesh.colors!!
        assertEquals(2, c.palette.size)
        assertEquals(0xFF2563EB.toInt(), c.palette[1].argb)
        assertEquals(listOf(26, 27), (0 until 36).filter { c.id(it) == 1 })
        assertEquals(2, vm.colorSlots.size)
        assertTrue(vm.canUndo)
        // Sinar meleset: tidak ada perubahan.
        vm.paintAt(doubleArrayOf(0.0, 0.0, 200.0), doubleArrayOf(0.0, 0.0, -1.0))
        waitFor(what = "meleset") { vm.editing == null }
        assertNotNull(vm.editNote)
        vm.undoEdit()
        waitFor(what = "undo") { vm.editing == null && vm.model?.mesh?.colors == null }
        assertTrue(vm.colorSlots.isEmpty())
        assertFalse(vm.canUndo)
    }

    @Test
    fun autoZ0DropsFloatingPartsAndCombineAddsAModel() {
        val vm = fresh()
        val floating = Mesh("melayang", box(0f, 0f, 0f, 20f, 20f, 10f) + box(30f, 0f, 6f, 40f, 10f, 16f))
        vm.applyHistory(floating, "uji", vm.params)
        waitFor(what = "saran Auto Z0") { vm.floatingParts == 1 }
        vm.dropFloating()
        waitFor(what = "Auto Z0") { vm.editing == null && vm.model?.mesh !== floating }
        val dropped = vm.model!!.mesh
        assertEquals(0f, (12 * 9 + 2 until 24 * 9 step 3).minOf { dropped.tris[it] }, 1e-4f)
        assertEquals(10f, dropped.bounds.sizeZ.toFloat(), 1e-4f)

        // Gabung model lain dari file: diletakkan di samping, dicetak sekali jalan.
        val f = Files.createTempFile("kubus", ".stl").toFile()
        PrintHistory.writeStl(SampleModels.cube(), f)
        vm.loadFile(Uri.fromFile(f), combine = true)
        waitFor(what = "gabung") { !vm.loadingModel && vm.model?.mesh?.triangleCount == 36 }
        val merged = vm.model!!.mesh
        assertTrue(merged.bounds.sizeX >= 40 + 6 + 20 - 1e-3)
        assertNull(merged.colors)
        vm.undoEdit()
        waitFor(what = "undo gabung") { vm.editing == null && vm.model?.mesh?.triangleCount == 24 }
    }

    @Test
    fun tapRayGoesThroughTheTappedPoint() {
        val cam = OrbitCamera(azimuth = -60f, elevation = 30f, distance = 200f, tx = 150f, ty = 140f, tz = 10f)
        val (o, d) = Picking.ray(cam, 360f, 240f, 720, 480)
        val e = cam.eye()
        val tx = 150.0 - e[0]; val ty = 140.0 - e[1]; val tz = 10.0 - e[2]
        val lt = sqrt(tx * tx + ty * ty + tz * tz); val ld = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
        assertEquals(e[0].toDouble(), o[0], 1e-4)
        assertEquals(tx / lt, d[0] / ld, 1e-5)
        assertEquals(ty / lt, d[1] / ld, 1e-5)
        assertEquals(tz / lt, d[2] / ld, 1e-5)
        // Ketukan di atas tengah: sinar mengarah lebih ke atas.
        val (_, up) = Picking.ray(cam, 360f, 40f, 720, 480)
        assertTrue(up[2] / sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]) > d[2] / ld)
    }
}
