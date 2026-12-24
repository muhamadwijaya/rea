package com.filatune.k2

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.history.SlicerSession
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SurfaceOptions
import com.filatune.k2.backend.slicer.TuneOptions
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.ui.slicer.SlicerViewModel
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Membuka model dari unduhan web, arsip ZIP, dan pemilih file: lewat file di disk, tanpa batas ukuran. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelImportTest {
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

    private fun stl(mesh: Mesh, f: File): File {
        PrintHistory.writeStl(mesh, f)
        return f
    }

    private fun params() = SliceParams(
        "hyper-pla", 0.4, ResultOption.STANDARD, TempOverride.NONE, SupportOptions(), BrimMode.ON,
        null, 20, SurfaceOptions(), TuneOptions(), 100.0, Orientation.NONE,
    )

    /** File sementara yang masih tertinggal di folder impor aplikasi. */
    private fun leftovers() = File(app.cacheDir, "import").walk().filter { it.isFile }.toList()

    private fun idleVm(): SlicerViewModel = SlicerViewModel(app).also { vm -> waitFor(what = "sesi awal") { !vm.loadingModel } }

    @Test
    fun downloadedBinFileOpensWithModelExtensionAndIsCleanedUp() {
        val vm = idleVm()
        // Printables kadang mengirim application/octet-stream → nama tebakan berakhiran .bin.
        val dl = stl(SampleModels.byId("cube")!!.build(), File(app.cacheDir, "web-models/d1.part").apply { parentFile!!.mkdirs() })
        vm.loadDownloaded("folding_box.bin", dl)
        waitFor(what = "model terbuka") { vm.model != null && !vm.loadingModel }
        assertNull(vm.modelError)
        assertEquals("folding_box.stl", vm.model!!.source)
        assertEquals("folding_box", vm.model!!.mesh.name)
        assertFalse(vm.model!!.simplified)
        assertEquals(12L, vm.model!!.sourceTriangles)
        assertNull(vm.loadProgress)
        assertFalse("file unduhan dihapus setelah dibaca", dl.exists())
        assertEquals(emptyList<File>(), leftovers())
    }

    @Test
    fun zipWithSeveralModelsAsksThenOpensTheChosenOne() {
        val vm = idleVm()
        val tmp = Files.createTempDirectory("zip").toFile()
        val zip = File(app.cacheDir, "web-models/d2.part").apply { parentFile!!.mkdirs() }
        ZipOutputStream(FileOutputStream(zip)).use { z ->
            for ((name, id) in listOf("parts/kubus.stl" to "cube", "parts/vas.stl" to "vase")) {
                z.putNextEntry(ZipEntry(name))
                z.write(stl(SampleModels.byId(id)!!.build(), File(tmp, "$id.stl")).readBytes())
                z.closeEntry()
            }
            z.putNextEntry(ZipEntry("foto.jpg")); z.write(ByteArray(10)); z.closeEntry()
        }
        val zipBytes = zip.readBytes()
        vm.loadDownloaded("model_files.zip", zip)
        waitFor(what = "pilihan arsip") { vm.archiveChoices != null }
        val choices = vm.archiveChoices!!
        assertEquals(listOf("kubus.stl", "vas.stl"), choices.map { it.name })
        assertEquals("arsip disimpan selama pilihan terbuka", 1, leftovers().size)

        vm.chooseArchiveEntry(choices[1])
        waitFor(what = "model dari arsip") { vm.model != null && !vm.loadingModel }
        assertEquals("vas.stl", vm.model!!.source)
        assertEquals(SampleModels.byId("vase")!!.build().triangleCount, vm.model!!.mesh.triangleCount)
        waitFor(what = "file sementara dihapus") { leftovers().isEmpty() }

        // Batal memilih: arsip langsung dibuang.
        val zip2 = File(app.cacheDir, "web-models/d3.part").apply { writeBytes(zipBytes) }
        vm.loadDownloaded("lagi.zip", zip2)
        waitFor(what = "pilihan arsip 2") { vm.archiveChoices != null }
        vm.chooseArchiveEntry(null)
        waitFor(what = "arsip dibatalkan dihapus") { leftovers().isEmpty() }
        assertNull(vm.archiveChoices)
        tmp.deleteRecursively()
    }

    @Test
    fun pickedFileIsCopiedThenReadAndBrokenFileReportsError() {
        val vm = idleVm()
        val src = stl(SampleModels.byId("vase")!!.build(), File(Files.createTempDirectory("pick").toFile(), "vas_besar.stl"))
        vm.loadFile(Uri.fromFile(src))
        waitFor(what = "model dari pemilih file") { vm.model != null && !vm.loadingModel }
        assertEquals("vas_besar.stl", vm.model!!.source)
        assertTrue("file asli pengguna tidak disentuh", src.isFile)
        assertEquals(emptyList<File>(), leftovers())

        val bad = File(src.parentFile, "rusak.3mf").apply { writeText("bukan zip") }
        vm.loadFile(Uri.fromFile(bad))
        waitFor(what = "pesan galat") { vm.modelError != null && !vm.loadingModel }
        assertTrue(vm.modelError!!, vm.modelError!!.contains("3MF"))
        assertEquals("model lama tetap terbuka", "vas_besar.stl", vm.model!!.source)
        assertEquals(emptyList<File>(), leftovers())
        src.parentFile!!.deleteRecursively()
    }

    @Test
    fun sessionKeepsSimplificationInfo() {
        val dir = Files.createTempDirectory("session").toFile()
        val store = SlicerSession(dir)
        val mesh = SampleModels.byId("cube")!!.build()
        val ref = store.writeMesh(mesh, "patung.stl", sourceTriangles = 5_000_000, deviation = 0.18)
        store.write(params(), ref, sliced = false, view = JSONObject())
        val back = store.read()!!.model!!
        assertEquals(5_000_000L, back.sourceTriangles)
        assertEquals(0.18, back.deviation!!, 1e-9)
        assertEquals("patung.stl", back.withSource("patung.stl").source)

        // Model utuh: tanpa info penyederhanaan.
        val plain = store.writeMesh(mesh, "kubus.stl")
        store.write(params(), plain, sliced = false, view = JSONObject())
        assertNull(store.read()!!.model!!.deviation)
        dir.deleteRecursively()
    }
}
