package com.filatune.k2

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.backend.history.SlicerSession
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.Axis
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.backend.slicer.SupportType
import com.filatune.k2.ui.slicer.PreviewMode
import com.filatune.k2.ui.slicer.SliceJob
import com.filatune.k2.ui.slicer.SlicerViewModel
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
class SlicerSessionTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private fun waitFor(timeoutMs: Long = 60_000, what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            Snapshot.sendApplyNotifications()
            // Looper Robolectric memakai jam simulasi: majukan agar jeda simpan (debounce) berjalan.
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            if (cond()) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timeout: $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun storeKeepsModelAndStateConsistent() {
        val dir = Files.createTempDirectory("session").toFile()
        val store = SlicerSession(dir)
        assertNull(store.read())

        val mesh = SampleModels.byId("cube")!!.build()
        val p = SliceParams(
            "hyper-pla", 0.4, ResultOption.STANDARD, com.filatune.k2.backend.model.TempOverride.NONE,
            com.filatune.k2.backend.slicer.SupportOptions(footLayers = 2), com.filatune.k2.backend.slicer.BrimMode.ON,
            null, 30, com.filatune.k2.backend.slicer.SurfaceOptions(), com.filatune.k2.backend.slicer.TuneOptions(),
            80.0, com.filatune.k2.backend.slicer.Orientation.NONE.rotated(Axis.Z, 90.0),
        )
        val ref = store.writeMesh(mesh, "Contoh: Kubus")
        store.write(p, ref, sliced = true, view = JSONObject().put("previewMode", "LAYER"))

        val saved = store.read()!!
        assertEquals(p, saved.params)
        assertTrue(saved.sliced)
        assertEquals("LAYER", saved.view.getString("previewMode"))
        assertEquals("Contoh: Kubus", saved.model!!.source)
        val back = store.readMesh(saved.model!!)
        assertEquals(mesh.name, back.name)
        assertArrayEquals(mesh.tris, back.tris, 0f)

        // Model baru: file lama dibuang setelah state menunjuk file baru.
        val ref2 = store.writeMesh(SampleModels.byId("vase")!!.build(), "Contoh: Silinder")
        assertEquals(2, dir.list()!!.count { it.endsWith(".stl") })
        store.write(p, ref2, sliced = false, view = JSONObject())
        assertEquals(listOf(ref2.file), dir.list()!!.filter { it.endsWith(".stl") })

        // Tanpa model: hasil slice tidak dianggap berlaku; file model dibuang.
        store.write(p, null, sliced = true, view = JSONObject())
        assertNull(store.read()!!.model)
        assertTrue(!store.read()!!.sliced)
        assertTrue(dir.list()!!.none { it.endsWith(".stl") })

        // State rusak tidak membuat aplikasi gagal dibuka.
        File(dir, SlicerSession.STATE).writeText("{bukan json")
        assertNull(store.read())
        dir.deleteRecursively()
    }

    @Test
    fun reopenedSlicerRestoresModelParametersAndResult() {
        val a = SlicerViewModel(app)
        waitFor(what = "sesi awal") { !a.loadingModel }
        assertNull(a.model)

        a.loadSample("bridge")
        a.filamentId = "hyper-petg"
        a.option = ResultOption.entries.last()
        a.support = a.support.copy(type = SupportType.NORMAL, style = SupportStyle.PILLAR, footLayers = 2)
        a.infillPercent = 35
        a.scalePercent = 80.0
        a.rotate(Axis.Z, 90.0)
        a.previewMode = PreviewMode.LAYER
        a.slice()
        waitFor(what = "slice pertama") { a.job is SliceJob.Done }
        val first = (a.job as SliceJob.Done).result.stats
        val sessionFile = File(app.filesDir, "slicer-session/${SlicerSession.STATE}")
        waitFor(what = "sesi tersimpan") {
            sessionFile.isFile && JSONObject(sessionFile.readText()).let { it.optBoolean("sliced") && it.has("model") }
        }

        // "Aplikasi dibuka lagi": ViewModel baru di proses yang sama membaca sesi dari disk.
        val b = SlicerViewModel(app)
        waitFor(what = "model dipulihkan") { b.model != null }
        assertEquals(a.params, b.params)
        assertEquals(a.model!!.source, b.model!!.source)
        assertEquals(a.model!!.mesh.triangleCount, b.model!!.mesh.triangleCount)
        assertEquals(PreviewMode.LAYER, b.previewMode)
        // Hasil slice terakhir masih berlaku → di-slice ulang otomatis saat tab Slicer dibuka, dengan hasil yang sama.
        // Sebelum itu tidak ada slicing di latar (tab lain seperti SolidCraft tidak berebut CPU), dan sesi tetap "sliced".
        repeat(5) { waitFor(what = "idle") { true } }
        assertTrue(b.job is SliceJob.Idle)
        assertTrue(JSONObject(sessionFile.readText()).optBoolean("sliced"))
        b.onScreenShown()
        waitFor(what = "slice ulang otomatis") { b.job is SliceJob.Done }
        val again = (b.job as SliceJob.Done).result.stats
        assertEquals(first.layers, again.layers)
        assertEquals(first.filamentMm, again.filamentMm, 1e-6)

        // Parameter berubah → hasil lama tidak lagi berlaku dan tidak di-slice ulang saat dibuka.
        b.infillPercent = 15
        waitFor(what = "sesi diperbarui") { JSONObject(sessionFile.readText()).let { !it.optBoolean("sliced") } }
        val c = SlicerViewModel(app)
        waitFor(what = "model dipulihkan lagi") { c.model != null }
        assertEquals(15, c.infillPercent)
        c.onScreenShown()
        repeat(10) { waitFor(what = "idle") { true } }
        assertTrue(c.job is SliceJob.Idle)
        assertNotNull(c.model)
    }
}
