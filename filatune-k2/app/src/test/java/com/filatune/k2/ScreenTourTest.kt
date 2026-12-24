package com.filatune.k2

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.printer.CfsInfo
import com.filatune.k2.backend.printer.FilamentRouting
import com.filatune.k2.backend.printer.FilamentSource
import com.filatune.k2.ui.components.Panel
import com.filatune.k2.ui.printer.CameraController
import com.filatune.k2.ui.printer.CameraPanel
import com.filatune.k2.ui.printer.FilamentSourceContent
import com.filatune.k2.backend.printer.PrinterPrefs
import com.filatune.k2.backend.printer.camera.CameraProbe
import android.graphics.Paint
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import com.filatune.k2.ui.theme.FilaTuneTheme
import com.filatune.k2.ui.theme.Violet
import org.json.JSONObject
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.lifecycle.ViewModelProvider
import com.filatune.k2.backend.slicer.SliceStage
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.ui.slicer.SliceJob
import com.filatune.k2.ui.slicer.SlicerViewModel
import com.filatune.k2.ui.history.HistoryViewModel
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.slicer.SurfaceFinish
import com.filatune.k2.backend.slicer.TuneOptions
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.live.GcodeTimeline
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.ui.printer.LiveSource
import com.filatune.k2.ui.printer.PrinterViewModel
import org.junit.Assert.assertEquals
import com.filatune.k2.ui.printer.CameraState
import androidx.compose.material3.Text
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Menjalankan MainActivity asli di JVM dan menyusuri semua layar utama.
 * Setiap layar disimpan sebagai PNG di app/build/screenshots untuk diperiksa secara visual.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
class ScreenTourTest {
    val rule = createAndroidComposeRule<MainActivity>()

    /**
     * Robolectric memberi tiap tes Application & folder data baru, tetapi AndroidViewModelFactory menyimpan
     * Application pertama secara statis. Tanpa reset, ViewModel tes berikutnya memakai Application (filesDir,
     * prefs) tes sebelumnya dan memulihkan sesi slicer/kalibrasinya. Di aplikasi asli hanya ada satu Application.
     */
    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(FreshViewModelFactory).around(rule)

    private object FreshViewModelFactory : ExternalResource() {
        override fun before() {
            ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance")
                .apply { isAccessible = true }.set(null, null)
        }
    }

    private val outDir = File("build/screenshots").apply { mkdirs() }

    private fun waitFor(text: String, substring: Boolean = false) {
        try {
            rule.waitUntil(timeoutMillis = 20_000) {
                rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            // Teks yang sedang tersusun membantu melihat layar saat gagal.
            val shown = rule.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .flatMap { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty() }
                .map { it.text }
            throw AssertionError("Teks \"$text\" tidak muncul. Terlihat: ${shown.take(80)}", e)
        }
    }

    /** Gulir sampai node teks benar-benar terlihat (juga di dalam item daftar yang panjang). */
    private fun scrollInto(text: String, substring: Boolean = false) {
        scrollTo(text, substring)
        rule.onNodeWithText(text, substring = substring).performScrollTo()
        rule.waitForIdle()
    }

    private fun scrollTo(text: String, substring: Boolean = false) {
        rule.onNodeWithTag("list").performScrollToNode(hasText(text, substring = substring))
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** Renderer cadangan (Robolectric tanpa GPU) menggambar di thread latar: tunggu sampai semua viewer siap. */
    private fun waitViewers() {
        rule.waitUntil(timeoutMillis = 30_000) {
            val nodes = rule.onAllNodesWithTag("viewer-sw", useUnmergedTree = true).fetchSemanticsNodes()
            nodes.isNotEmpty() && nodes.all { it.config.getOrNull(SemanticsProperties.StateDescription) == "siap" }
        }
        Thread.sleep(200)
        rule.waitForIdle()
    }

    /** Seperti [waitViewers], tetapi lolos bila tidak ada viewer di layar (sudah digulir lewat). */
    private fun waitVisibleViewers() {
        rule.waitUntil(timeoutMillis = 30_000) {
            rule.onAllNodesWithTag("viewer-sw", useUnmergedTree = true).fetchSemanticsNodes()
                .all { it.config.getOrNull(SemanticsProperties.StateDescription) == "siap" }
        }
        Thread.sleep(200)
        rule.waitForIdle()
    }

    /** Animasi dampak 3D (kotak contoh yang di-slice) dihitung di latar: tunggu sampai semua yang tampil siap. */
    private fun waitImpact() {
        rule.waitUntil(timeoutMillis = 60_000) {
            rule.onAllNodesWithContentDescription("Animasi dampak parameter ke hasil slice 3D").fetchSemanticsNodes()
                .all { it.config.getOrNull(SemanticsProperties.StateDescription) == "siap" }
        }
        Thread.sleep(300)
        rule.waitForIdle()
    }

    private fun scrollToTag(tag: String) {
        rule.onNodeWithTag("list").performScrollToNode(androidx.compose.ui.test.hasTestTag(tag))
        rule.waitForIdle()
    }

    private fun tap(description: String) {
        rule.onNodeWithContentDescription(description).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun search(text: String) {
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.waitForIdle()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun tourOfMainScreens() {
        waitFor("FilaTune K2")
        shot("01-beranda")
        scrollTo("Opsi hasil cetak")
        shot("02-beranda-opsi")
        scrollTo("Buka Galeri Pola Infill →")
        shot("02b-beranda-infill")

        rule.onNodeWithText("Filamen").performClick()
        waitFor("Cari filamen", substring = true)
        shot("03-daftar-filamen")

        search("PETG")
        waitFor("Hyper PETG")
        rule.onNodeWithText("Hyper PETG").performClick()
        waitFor("Pilih hasil cetak")
        shot("04-detail-petg")
        scrollTo("Catatan & peringatan")
        shot("05-petg-ringkasan")
        scrollTo("Setting lengkap Creality Print")
        shot("06-petg-setting-quality")
        scrollTo("Seam position")
        rule.onNodeWithText("Seam position").performClick()
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Animasi Seam position"))
        shot("07-petg-animasi-seam")

        scrollTo("Strength ·", substring = true)
        rule.onNodeWithText("Strength ·", substring = true).performClick()
        scrollTo("Sparse infill pattern")
        rule.onNodeWithText("Sparse infill pattern").performClick()
        rule.onNodeWithTag("list").performScrollToNode(hasText("Buka galeri semua pola infill →"))
        shot("08-petg-animasi-infill")

        scrollTo("Speed ·", substring = true)
        rule.onNodeWithText("Speed ·", substring = true).performClick()
        scrollTo("Outer wall")
        rule.onAllNodesWithText("Outer wall").onFirst().performClick()
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Animasi Outer wall"))
        shot("09-petg-animasi-speed")

        scrollTo("Setting lengkap Creality Print")
        search("retraction")
        waitFor("setting cocok", substring = true)
        scrollTo("setting cocok", substring = true)
        shot("10-petg-cari-setting")
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.waitForIdle()
        scrollTo("Bandingkan semua opsi", substring = true)
        shot("11-petg-bandingkan")

        scrollTo("Strength ·", substring = true)
        rule.onNodeWithText("Strength ·", substring = true).performClick()
        scrollTo("Sparse infill pattern")
        rule.onNodeWithText("Sparse infill pattern").performClick()
        rule.onNodeWithTag("list").performScrollToNode(hasText("Buka galeri semua pola infill →"))
        rule.onNodeWithText("Buka galeri semua pola infill →").performClick()
        waitFor("Galeri Pola Infill")
        shot("12-galeri-infill")
        scrollTo("Honeycomb")
        shot("13-galeri-infill-2")
        back()

        back()
        search("TPU")
        rule.onNodeWithText("HP-TPU").performClick()
        waitFor("Pilih hasil cetak")
        scrollTo("Catatan & peringatan")
        shot("14-tpu-peringatan")
        back()

        search("PAHT")
        rule.onNodeWithText("Generic PAHT-CF").performClick()
        waitFor("Pilih hasil cetak")
        rule.onNodeWithText("0.2 ✕").performClick()
        scrollTo("Kombinasi tidak disarankan")
        shot("15-paht-0.2-diblokir")
        scrollTo("Pilih hasil cetak")
        rule.onNodeWithText("0.6").performClick()
        rule.onNodeWithText("Kuat / Fungsional").performClick()
        scrollTo("Ringkasan setting utama")
        shot("16-paht-0.6-kuat")
        back()

        // Akun: ikon foto profil di kanan Panduan membuka halaman Kelola akun (Beranda tidak lagi memuat kartu akun).
        rule.onNodeWithText("Akun").performClick()
        waitFor("Kelola akun")
        waitFor("Data & privasi")
        shot("16b-akun")

        rule.onNodeWithText("Panduan").performClick()
        waitFor("Alur Kalibrasi")
        shot("17-panduan")
        rule.onNodeWithText("Alur Kalibrasi").performClick()
        waitFor("Urutan kalibrasi")
        shot("18-kalibrasi")
        back()
        rule.onNodeWithText("Tabel Pengeringan Filamen").performClick()
        waitFor("Tabel Pengeringan")
        shot("19-pengeringan")
        back()
        // Referensi printer (keamanan koneksi, spesifikasi) sekarang di tab Panduan.
        scrollTo("Keamanan koneksi")
        shot("19b-panduan-keamanan-koneksi")
        scrollTo("Sumber data")
        shot("19c-panduan-spesifikasi")

        rule.onNodeWithText("Printer").performClick()
        waitFor("Daftar printer")
        shot("20-printer")
        scrollToTag("calibration-entry")
        shot("20a-printer-kalibrasi")

        // Tab web (halaman situs tidak dimuat di JVM; yang dipotret bilah & petunjuknya).
        rule.onNodeWithText("Desain 3D").performClick()
        waitFor("Desain 3D · SolidCraft")
        waitFor("Export STL/3MF/OBJ", substring = true)
        shot("20b-desain-3d")
        // Layar penuh: bilah info & menu tab hilang sendiri, lalu muncul lagi dengan geser ke atas dari tepi bawah.
        waitGone("Desain 3D · SolidCraft")
        shot("20d-desain-3d-layar-penuh")
        rule.onNodeWithTag("web-reveal").performTouchInput { swipeUp() }
        waitFor("Desain 3D · SolidCraft")
        waitFor("3D Models")
        rule.onNodeWithText("3D Models").performClick()
        waitFor("3D Models · Printables")
        waitFor("Tekan Download", substring = true)
        shot("20c-3d-models")
    }

    @Test
    fun slicerFromProfileToPreview() {
        waitFor("FilaTune K2")
        // Dari detail filamen: profil yang dipilih dibawa ke slicer.
        rule.onNodeWithText("Filamen").performClick()
        search("PETG")
        waitFor("Hyper PETG")
        rule.onNodeWithText("Hyper PETG").performClick()
        waitFor("Pilih hasil cetak")
        // Suhu bisa diatur sendiri di atas preset: nozzle +5 °C, bed −5 °C.
        scrollTo("Suhu (bisa diatur sendiri)")
        tap("Nozzle +5 °C")
        tap("Bed −5 °C")
        waitFor("Kustom")
        waitFor("Kembalikan semua suhu ke preset")
        scrollTo("Kembalikan semua suhu ke preset")
        shot("21b-suhu-kustom")
        scrollTo("Slice model dengan profil ini")
        rule.onNodeWithText("Slice model dengan profil ini").performClick()
        waitFor("Slicer K2 Pro")
        shot("22-slicer")
        // Ringkasan profil ada di bawah daftar (LazyColumn hanya menyusun baris yang terlihat).
        scrollTo("Suhu (kustom)")
        scrollTo("Kubus kalibrasi 20 mm")

        rule.onNodeWithText("Kubus kalibrasi 20 mm").performClick()
        waitFor("kubus-20mm")
        scrollTo("Putar Z")
        waitViewers()
        shot("23-slicer-model")
        // Gestur: geser satu jari memutar kamera 360°, preset "Atas" mengganti sudut pandang.
        rule.onNodeWithContentDescription("Pratinjau 3D model", substring = true)
            .performTouchInput { swipe(center, center + Offset(-260f, 90f), 400) }
        rule.waitForIdle()
        waitViewers()
        shot("23b-slicer-model-orbit")
        rule.onNodeWithText("Bawah").performClick()
        waitViewers()
        shot("23c-slicer-model-bawah")
        rule.onNodeWithText("Iso").performClick()
        waitViewers()
        // Rebahkan / balik: putar X 90° lalu Y −15°, nilai sudut tampil dan model tetap menempel di plat.
        // Klik lewat aksi semantik: tombol bisa berada di bawah bilah navigasi pada layar uji.
        tap("Putar X +90°")
        tap("Putar Y −15°")
        waitFor("90°")
        waitFor("-15°")
        waitViewers()
        shot("23d-slicer-putar-xy")
        rule.onNodeWithText("Reset").performClick()
        waitViewers()
        // Warna filamen: pilih merah → model di pratinjau ikut merah dan pilihan masuk parameter (riwayat & cetak).
        scrollToTag("filament-color")
        tap("Merah")
        waitFor("Warna filamen: Merah")
        assertEquals("#E02424", ViewModelProvider(rule.activity)[SlicerViewModel::class.java].filamentColor)
        shot("23e-slicer-warna-filamen")
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D model", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("23f-slicer-model-merah")
        // Posisi & salinan: 4 kubus sekaligus, digeser ke kanan → viewer menggambar semua salinan.
        val pvm = ViewModelProvider(rule.activity)[SlicerViewModel::class.java]
        scrollTo("Posisi di plat & salinan")
        repeat(3) { tap("Tambah salinan") }
        repeat(2) { tap("Geser ke kanan") }
        waitFor("4 model yang sama dicetak sekaligus", substring = true)
        assertEquals(4, pvm.effectivePlate().copies)
        scrollTo("Gabung model lain…")
        shot("23g-slicer-posisi-salinan")
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D model", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("23h-slicer-salinan-3d")
        repeat(3) { tap("Kurangi salinan") }
        tap("Letakkan di tengah plat")
        // Cat warna: mode per permukaan, warna putih, ketuk model di viewer → sisi yang kena jadi putih.
        scrollTo("Cat warna model")
        tapText("Per permukaan")
        tap("Warna Putih")
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D model", substring = true))
        rule.waitForIdle()
        waitViewers()
        rule.onNodeWithContentDescription("Pratinjau 3D model", substring = true).performTouchInput { click(center) }
        rule.waitUntil(timeoutMillis = 30_000) {
            rule.onAllNodesWithText("Cat warna model", substring = true).fetchSemanticsNodes()
            pvm.editing == null && pvm.model?.mesh?.colors != null
        }
        waitViewers()
        shot("23i-slicer-cat-warna")
        scrollTo("Hapus semua warna")
        shot("23j-slicer-cat-panel")
        rule.runOnUiThread {
            pvm.paintMode = null
            pvm.undoEdit()
        }
        rule.waitUntil(timeoutMillis = 30_000) {
            rule.onAllNodesWithText("Cat warna model", substring = true).fetchSemanticsNodes()
            pvm.editing == null && pvm.model?.mesh?.colors == null
        }
        // Flexi: preset Flexi Dragon pada batang contoh → pratinjau model, segmentasi, sendi, celah, validasi.
        rule.runOnUiThread {
            pvm.loadSample("flexi")
            pvm.flexi = com.filatune.k2.backend.slicer.FlexiOptions(enabled = true).withPreset(com.filatune.k2.backend.slicer.FlexiPreset.DRAGON)
        }
        rule.waitUntil(timeoutMillis = 90_000) {
            rule.onAllNodesWithText("Flexi · model bersendi").fetchSemanticsNodes()
            pvm.flexiStudio.preview != null && !pvm.flexiStudio.busy
        }
        scrollInto("Flexi Dragon")
        shot("23k-flexi-preset")
        scrollInto("sendi · tiap warna", substring = true)
        shot("23l-flexi-pratinjau")
        tapText("Exploded")
        scrollInto("sendi · bagian direnggangkan", substring = true)
        shot("23m-flexi-exploded")
        tapText("Penampang")
        scrollInto("Layer")
        shot("23n-flexi-penampang")
        scrollInto("Sebaran ruas")
        shot("23o-flexi-segmentasi")
        scrollInto("Celah & toleransi")
        shot("23p-flexi-sendi")
        scrollInto("Tabel celah PRD (mm per sisi)")
        shot("23q-flexi-celah")
        scrollInto("Rakit (multi-part)")
        shot("23r-flexi-gerak")
        scrollInto("Simpan versi")
        shot("23s-flexi-validasi")
        rule.runOnUiThread {
            pvm.flexi = pvm.flexi.copy(enabled = false)
            pvm.loadSample("cube")
        }
        rule.waitForIdle()
        scrollTo("Setting yang dipakai slicer")
        shot("24-slicer-profil")
        // Sparse infill: profil PETG memakai Gyroid; pilih TPMS-D dari deretan pola (gulir horizontal)
        // → animasi pola & dampak 3D ikut berubah.
        scrollTo("Sparse infill (isian dalam)")
        waitFor("Ikut profil: Gyroid")
        rule.onNodeWithContentDescription("Pilihan pola infill").performScrollToNode(hasContentDescription("Pola TPMS-D"))
        tap("Pola TPMS-D")
        waitFor("Dipilih: TPMS-D")
        scrollTo("Sparse infill density")
        shot("25-slicer-infill")
        scrollToTag("impact-infill")
        waitImpact()
        shot("25-slicer-infill-dampak")
        // Permukaan atas/bawah: preset "Smooth" (monotonic + ironing).
        scrollTo("Permukaan atas & bawah (Top/Bottom surface)")
        tapText("Smooth (paling halus)")
        scrollTo("Internal solid infill pattern")
        shot("25-slicer-permukaan")
        scrollTo("Ironing (menyetrika permukaan atas)")
        scrollToTag("impact-surface")
        waitImpact()
        shot("25-slicer-permukaan-ironing")
        // Parameter kustom: dinding +1 → kotak contoh di-slice ulang dengan 1 dinding lebih banyak.
        val tvm = ViewModelProvider(rule.activity)[SlicerViewModel::class.java]
        scrollTo("Parameter kustom & dampaknya")
        tap("Wall loops +1")
        rule.waitForIdle()
        scrollToTag("impact-tune")
        waitImpact()
        shot("25-slicer-parameter-kustom")
        assertTrue("wall loops tidak berubah: ${tvm.tune}", tvm.tune.walls != null)
        // Kecepatan mm/s per garis: infill 600 mm/s dibatasi aliran filamen, nilai nyata tampil di baris.
        rule.runOnUiThread { tvm.tune = tvm.tune.copy(speed = com.filatune.k2.backend.slicer.SpeedTune(outerWall = 300, sparseInfill = 600)) }
        rule.waitForIdle()
        scrollTo("Kecepatan (mm/s)")
        shot("25b-slicer-kecepatan")
        scrollTo("Infill (Sparse infill)")
        shot("25c-slicer-kecepatan-baris")
        // Tiap baris kecepatan punya animasi jenis garisnya sendiri (nilai nyata setelah batas aliran).
        for (line in com.filatune.k2.backend.model.SpeedLine.entries.filter { it != com.filatune.k2.backend.model.SpeedLine.GENERIC }) {
            rule.onNodeWithTag("speed-anim-${line.name.lowercase()}", useUnmergedTree = true).assertExists()
        }
        rule.onNodeWithContentDescription("Animasi kecepatan infill 600 mm/s", substring = true).assertDoesNotExist()
        scrollTo("Belok pojok dinding luar (Square corner velocity)")
        shot("25d-slicer-kecepatan-pojok")
        scrollTo("Waktu layer minimum")
        shot("25e-slicer-kecepatan-animasi")
        rule.runOnUiThread { tvm.tune = tvm.tune.copy(speed = com.filatune.k2.backend.slicer.SpeedTune()) }
        rule.waitForIdle()

        scrollTo("Slice sekarang")
        // Aksi semantik: tombol bisa berada di bawah bilah navigasi pada layar uji; panel hasil bisa
        // berada di luar layar (belum tersusun), jadi tunggu slicing selesai lalu gulir ke sana.
        rule.onNodeWithText("Slice sekarang").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitUntil(timeoutMillis = 120_000) {
            rule.onAllNodesWithText("Slice ulang").fetchSemanticsNodes() // menyinkronkan UI (looper utama)
            tvm.job is com.filatune.k2.ui.slicer.SliceJob.Done
        }
        scrollTo("Hasil slicing")
        shot("26-slicer-hasil")
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D jalur", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("27-pratinjau-3d")
        rule.onNodeWithContentDescription("Pratinjau 3D jalur", substring = true)
            .performTouchInput { pinch(center - Offset(60f, 0f), center - Offset(150f, 0f), center + Offset(60f, 0f), center + Offset(150f, 0f), 300) }
        rule.waitForIdle()
        waitViewers()
        shot("27b-pratinjau-3d-zoom")
        tapText("Per layer")
        shot("28-pratinjau-layer")
        // Print preview: tombol di panel hasil membuka simulasi & langsung memutar; untuk foto dijeda di 45%.
        val svm = ViewModelProvider(rule.activity)[SlicerViewModel::class.java]
        scrollTo("Print preview (simulasi cetak 3D)")
        tapText("Print preview (simulasi cetak 3D)")
        waitMain({ "simulasi belum siap: mode=${svm.previewMode} loading=${svm.sim.loading} error=${svm.sim.error}" }) { svm.sim.scene != null }
        waitMain({ "print preview tidak otomatis berjalan" }) { svm.sim.playing }
        rule.runOnUiThread {
            svm.sim.chooseSpeed(50)
            svm.sim.pause()
            svm.sim.seek(svm.sim.scene!!.timeline.duration * 0.45)
        }
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Print preview 3D", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("28b-simulasi-cetak")
        // Gulir sampai baris terakhir kontrol agar tombol Putar tidak tertutup bilah navigasi.
        scrollTo("Sisa model samar")
        waitFor("Waktu dari perencana gerak", substring = true)
        shot("28c-simulasi-kontrol")
        tapText("Per layer")
        // Gulir sampai teks di bawah tombol agar tombol tidak tertutup bilah navigasi.
        scrollTo("Ukuran G-code", substring = true)
        shot("29-simpan-kirim")
        val printerVm = ViewModelProvider(rule.activity)[PrinterViewModel::class.java]
        assertTrue("daftar printer awal tidak kosong", printerVm.printers.isEmpty())
        rule.onNodeWithText("Kirim ke printer").performClick()
        // Belum ada printer: dialog mengarahkan ke tab Printer (dialog = jendela terpisah, tidak ikut screenshot).
        waitFor("Buka tab Printer")
        rule.onNodeWithText("Buka tab Printer").performClick()
        waitFor("Daftar printer")
        shot("30-printer-daftar-kosong")
        // Tambah printer (alamat lokal yang menolak sambungan, jadi tidak ada printer sungguhan yang dihubungi).
        // Form tambah/ubah sendiri diuji di printerEditFormValidatesAndSaves (dialog berkolom teks tidak bisa idle di Robolectric).
        addPrinter(printerVm, "K2 Pro Rumah", "127.0.0.1:1")
        addPrinter(printerVm, "K2 Pro Studio", "127.0.0.1:2")
        addPrinter(printerVm, "K2 Pro Lama", "127.0.0.1:3")
        waitFor("Koneksi LAN · K2 Pro Rumah")
        // Ketuk kartu: dipilih + menu Edit/Hapus. Hapus minta konfirmasi dulu.
        scrollToTag("printer-list")
        tap("Printer K2 Pro Lama")
        waitFor("Edit")
        rule.onNodeWithText("Hapus").performClick()
        waitFor("Hapus K2 Pro Lama?")
        rule.onAllNodesWithText("Hapus").onLast().performClick()
        waitMain({ "printer belum terhapus: ${printerVm.printers.map { it.name }}" }) { printerVm.printers.size == 2 }
        // Ubah nama lewat kartu → Edit sama dengan menyimpan form dengan id printer itu.
        val rumah = printerVm.printers.first { it.name == "K2 Pro Rumah" }
        rule.runOnUiThread {
            printerVm.savePrinter(rumah.id, "K2 Pro Garasi", rumah.host, rumah.protocolChoice, com.filatune.k2.ui.printer.PhotoChange.Keep)
        }
        waitMain({ "nama tidak berubah: ${printerVm.printers.map { it.name }}" }) { printerVm.printers.any { it.name == "K2 Pro Garasi" } }
        rule.runOnUiThread { printerVm.select(printerVm.printers.first { it.name == "K2 Pro Studio" }.id) }
        waitFor("Koneksi LAN · K2 Pro Studio")
        scrollToTag("printer-list")
        shot("30-printer-lan")
        scrollToTag("camera-grid")
        tap("Tampilan 2 kamera")
        waitFor("2 · K2 Pro Studio ▾")
        shot("30b-kamera-grid-2")
        scrollTo("Sumber filamen · CFS")
        shot("31-printer-cfs-belum-tersambung")

        // Kembali ke slicer: dialog kirim menampilkan kedua printer untuk dipilih (multi-print).
        rule.onNodeWithText("Slicer").performClick()
        scrollTo("Ukuran G-code", substring = true)
        rule.onNodeWithText("Kirim ke printer").performClick()
        waitFor("Pilih printer (bisa lebih dari satu)")
        rule.onNodeWithContentDescription("Cetak di K2 Pro Studio").assertExists()
        rule.onNodeWithContentDescription("Cetak di K2 Pro Garasi").assertExists()
        rule.onNodeWithText("Batal").performClick()
        rule.waitForIdle()
    }

    /**
     * Tambah printer seperti tombol Simpan di form. Printer baru langsung mencoba menyambung (spinner berputar
     * sehingga Compose tidak idle); di tes sambungan otomatis dihentikan.
     */
    private fun addPrinter(vm: PrinterViewModel, name: String, host: String) {
        val before = vm.printers.size
        rule.runOnUiThread {
            vm.savePrinter(null, name, host, null, com.filatune.k2.ui.printer.PhotoChange.Keep)
            vm.printers.forEach { it.disconnect() }
        }
        val end = System.currentTimeMillis() + 30_000
        while (vm.printers.size == before || vm.printers.any { it.connecting }) {
            if (System.currentTimeMillis() > end) throw AssertionError("printer belum siap: ${vm.printers.map { it.name to it.connecting }}")
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        rule.waitForIdle()
    }

    /** Tunggu teks hilang (mis. bilah yang menyembunyikan diri); penunda di LaunchedEffect memakai jam uji Compose. */
    private fun waitGone(text: String) {
        repeat(80) {
            if (rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()) return
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
        throw AssertionError("\"$text\" tidak hilang")
    }

    /**
     * Form tambah/ubah printer (isi dialog "Tambah printer"/"Ubah …"): validasi nama, alamat, dan alamat ganda,
     * simpan printer baru dengan mode pilihan, lalu ubah namanya. Dipasang langsung tanpa jendela dialog karena
     * di Robolectric dialog berkolom teks tidak pernah idle.
     */
    @Test
    fun printerEditFormValidatesAndSaves() {
        waitFor("FilaTune K2")
        val vm = ViewModelProvider(rule.activity)[PrinterViewModel::class.java]
        var editId by mutableStateOf<String?>(null)
        var saves by mutableStateOf(0)
        rule.runOnUiThread {
            rule.activity.setContent {
                FilaTuneTheme {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                        androidx.compose.runtime.key(editId, saves) {
                            val editor = com.filatune.k2.ui.printer.rememberPrinterEditor(vm, editId)
                            Text(editor.title, color = MaterialTheme.colorScheme.onBackground)
                            com.filatune.k2.ui.printer.PrinterEditFields(vm, editor)
                            androidx.compose.material3.Button(onClick = { if (editor.submit()) saves++ }) { Text("Simpan") }
                        }
                    }
                }
            }
        }
        waitFor("Tambah printer")
        rule.onNodeWithTag("printer-name").assertTextContains("K2 Pro")
        rule.onNodeWithTag("printer-host").performTextInput("192.168.1.50:70000")
        rule.onNodeWithText("Simpan").performClick()
        waitFor("Alamat IP tidak valid. Contoh: 192.168.1.50")
        shot("30a-printer-form-salah")
        assertTrue(vm.printers.isEmpty())

        rule.onNodeWithTag("printer-host").performTextClearance()
        rule.onNodeWithTag("printer-host").performTextInput("127.0.0.1:5")
        assertTrue("pesan salah tidak hilang saat diketik", rule.onAllNodesWithText("Alamat IP tidak valid", substring = true).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Moonraker", substring = true).performClick()
        rule.onNodeWithText("Simpan").performClick()
        waitMain({ "printer belum tersimpan" }) { vm.printers.size == 1 }
        val first = vm.printers.single()
        rule.runOnUiThread { first.disconnect() }
        assertEquals("K2 Pro", first.name)
        assertEquals("127.0.0.1:5", first.host)
        assertEquals(PrinterProtocol.MOONRAKER, first.protocolChoice)

        // Form baru: nama default bernomor; alamat yang sama ditolak; nama kosong ditolak.
        waitFor("Tambah printer")
        rule.onNodeWithTag("printer-name").assertTextContains("K2 Pro 2")
        rule.onNodeWithTag("printer-host").performTextInput("127.0.0.1:5")
        rule.onNodeWithText("Simpan").performClick()
        waitFor("Alamat ini sudah dipakai K2 Pro.")
        rule.onNodeWithTag("printer-name").performTextClearance()
        rule.onNodeWithText("Simpan").performClick()
        waitFor("Isi nama printer.")
        assertEquals(1, vm.printers.size)

        // Ubah: isi form diambil dari printer tersimpan; nama baru disimpan, alamat & mode tetap.
        rule.runOnUiThread { editId = first.id }
        waitFor("Ubah K2 Pro")
        rule.onNodeWithTag("printer-host").assertTextContains("127.0.0.1:5")
        rule.onNodeWithTag("printer-name").performTextClearance()
        rule.onNodeWithTag("printer-name").performTextInput("K2 Pro Rumah")
        rule.onNodeWithText("Simpan").performClick()
        waitMain({ "nama belum berubah: ${vm.printers.map { it.name }}" }) { vm.printers.single().name == "K2 Pro Rumah" }
        assertEquals("127.0.0.1:5", vm.printers.single().host)
        assertEquals(PrinterProtocol.MOONRAKER, vm.printers.single().protocolChoice)
        assertEquals(first.id, vm.active?.id)
    }

    /** Panel kamera menampilkan stream MJPEG simulasi (frame JPEG asli dari Bitmap.compress) lewat MockWebServer. */
    @Test
    fun cameraPanelShowsMjpegStream() {
        waitFor("FilaTune K2")
        val frames = Buffer()
        val boundary = "boundarydonotcross"
        for (n in 0 until 120) {
            val i = n % 40
            val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                drawColor(android.graphics.Color.rgb(18, 24, 32))
                val p = Paint().apply { isAntiAlias = true }
                p.color = android.graphics.Color.rgb(60, 70, 85)
                drawRect(40f, 290f, 600f, 320f, p) // plat
                p.color = android.graphics.Color.rgb(34, 211, 238)
                drawRect(250f, 290f - i * 3f, 390f, 290f, p) // cetakan tumbuh per frame
                p.color = android.graphics.Color.rgb(250, 204, 21)
                drawRect(300f + (i % 10) * 8f, 150f - i * 3f, 330f + (i % 10) * 8f, 180f - i * 3f, p) // kepala cetak
                p.color = android.graphics.Color.WHITE
                p.textSize = 22f
                drawText("SIMULASI · frame ${i + 1}", 24f, 36f, p)
            }
            val jpg = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
            frames.writeUtf8("--$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpg.size}\r\n\r\n").write(jpg).writeUtf8("\r\n")
        }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/?action=snapshot" -> MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(byteArrayOf(-1, -40, -1, -39)))
                "/?action=stream" -> MockResponse()
                    .setHeader("Content-Type", "multipart/x-mixed-replace;boundary=$boundary")
                    .setBody(frames.clone())
                    .throttleBody(frames.size / 120, 120, java.util.concurrent.TimeUnit.MILLISECONDS)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val closed = MockWebServer().run { start(); val p = port; shutdown(); p }
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        val cam = CameraController(scope, PrinterPrefs(rule.activity), okhttp3.OkHttpClient()) { c, h ->
            CameraProbe(c, h, webrtcPort = closed, mjpegPort = server.port, moonrakerPort = closed, frontendPorts = listOf(closed))
        }
        rule.runOnUiThread {
            rule.activity.setContent {
                FilaTuneTheme {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                        CameraPanel(cam, "127.0.0.1")
                    }
                }
            }
        }
        waitFor("Nyalakan kamera")
        rule.onNodeWithText("Nyalakan kamera").performClick()
        val end = System.currentTimeMillis() + 20_000
        while (cam.detail?.contains("fps") != true) {
            if (System.currentTimeMillis() > end) throw AssertionError("kamera belum tampil: state=${cam.state} detail=${cam.detail}")
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            rule.waitForIdle()
            Thread.sleep(50)
        }
        rule.waitForIdle()
        shot("33-kamera-mjpeg")

        // Panel kamera tidak terlihat (pindah tab / digulir) lalu dibuka lagi: video tidak disambung ulang.
        val live = cam.state as CameraState.Live
        val streamRequests = server.requestCount
        rule.runOnUiThread { rule.activity.setContent { FilaTuneTheme { Text("Tab lain") } } }
        waitFor("Tab lain")
        repeat(10) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertEquals(live, cam.state)
        rule.runOnUiThread {
            rule.activity.setContent {
                FilaTuneTheme {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                        CameraPanel(cam, "127.0.0.1")
                    }
                }
            }
        }
        rule.waitUntil(timeoutMillis = 10_000) { rule.onAllNodesWithContentDescription("Video kamera printer").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("sesi kamera sama (tidak menyambung ulang)", live, cam.state)
        assertEquals("tidak ada permintaan stream baru", streamRequests, server.requestCount)
        rule.runOnUiThread { cam.stop() }
        scope.cancel()
        server.shutdown()
    }

    /** Panel CFS dengan isi simulasi (format boxsInfo seperti klien Creality), tanpa printer asli. */
    @Test
    fun cfsPanelWithLoadedSlots() {
        waitFor("FilaTune K2")
        val info = CfsInfo.parse(
            JSONObject(
                """{"boxsInfo":{"materialBoxs":[
                {"id":0,"state":1,"type":1,"materials":[{"id":0,"state":0,"vendor":"","type":"","name":"","color":""}]},
                {"id":1,"state":1,"type":0,"materials":[
                 {"id":0,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0F5F5F5","percent":72},
                 {"id":1,"state":1,"vendor":"Creality","type":"PETG","name":"Hyper PETG","color":"#0E4572E","percent":40},
                 {"id":2,"state":1,"vendor":"Generic","type":"PLA-CF","name":"","color":"#0262626"},
                 {"id":3,"state":0,"vendor":"","type":"","name":"","color":""}]}]}}""",
            ),
        )!!
        val petg = FilamentCatalog.byId("hyper-petg")!!
        val abs = FilamentCatalog.byId("hyper-abs")!!
        rule.runOnUiThread {
            rule.activity.setContent {
                FilaTuneTheme {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                        Panel(accent = Violet) {
                            FilamentSourceContent(
                                connected = true, moonraker = false, info = info, refreshing = false,
                                source = FilamentSource.Auto, plan = FilamentRouting.plan(FilamentSource.Auto, info, petg),
                                filament = petg, onChoose = {}, onRefresh = {},
                            )
                        }
                    }
                }
            }
        }
        waitFor("Otomatis: slot CFS 1B", substring = true)
        waitFor("Spool holder")
        shot("32-cfs-slot-otomatis")

        // Printer belum tersambung: pilihan tetap bisa diketuk (spool holder / slot manual).
        var chosen by mutableStateOf<FilamentSource>(FilamentSource.SpoolHolder)
        rule.runOnUiThread {
            rule.activity.setContent {
                FilaTuneTheme {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                        Panel(accent = Violet) {
                            FilamentSourceContent(
                                connected = false, moonraker = false, info = null, refreshing = false,
                                source = chosen, plan = FilamentRouting.plan(chosen, null, abs),
                                filament = abs, onChoose = { chosen = it }, onRefresh = {},
                            )
                        }
                    }
                }
            }
        }
        waitFor("Spool holder (dipilih manual).", substring = true)
        rule.onNodeWithContentDescription("Slot 1C, isi belum terbaca", substring = true).performClick()
        waitFor("Slot CFS 1C (dipilih manual).", substring = true)
        assertEquals(FilamentSource.Slot(1, 2), chosen)
        rule.onNodeWithText("Spool holder").performClick()
        waitFor("Spool holder (dipilih manual).", substring = true)
        shot("34-sumber-filamen-pilihan")
    }

    @Test
    fun unsupportedMaterialExplainsWhy() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Filamen").performClick()
        search("PEEK")
        waitFor("Polyether Ether Ketone")
        rule.onNodeWithText("Polyether Ether Ketone").performClick()
        waitFor("Mengapa tidak didukung")
        shot("21-peek-tidak-didukung")
    }

    @Test
    fun slicerSupportOptionsAndBuildProgress() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Slicer K2 Pro")
        rule.onNodeWithText("Uji jembatan & overhang").performClick()
        waitFor("uji-jembatan")
        // Support: pilih Tree (auto), gaya Tree Strong, lalu buka pengaturan lanjutan.
        scrollTo("Tree (auto)")
        tapText("Tree (auto)")
        waitFor("Tree Strong")
        tapText("Tree Strong")
        scrollTo("Pengaturan lanjutan support")
        tapText("Pengaturan lanjutan support")
        waitFor("Branch angle")
        scrollTo("Threshold angle")
        waitVisibleViewers()
        shot("25a-slicer-support-tree")
        scrollTo("Base pattern")
        shot("25b-slicer-support-pola")
        scrollTo("Branch angle")
        shot("25c-slicer-support-tree-lanjutan")
        tap("Raft layers +1")
        tap("Raft layers +1")
        scrollTo("Raft expansion")
        shot("25d-slicer-raft")

        // Tahan thread slicing di tengah tahap G-code untuk memotret animasi progres.
        val vm = ViewModelProvider(rule.activity)[SlicerViewModel::class.java]
        assertEquals(SupportStyle.TREE_STRONG, vm.support.style)
        assertEquals(2, vm.support.raftLayers)
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        vm.progressProbe = { p ->
            if (p.stage == SliceStage.PATHS && p.layer * 2 >= p.layers && reached.count > 0) {
                reached.countDown()
                release.await(60, TimeUnit.SECONDS)
            }
        }
        scrollTo("Slice sekarang")
        tapText("Slice sekarang")
        assertTrue("slicing tidak mencapai tahap G-code", reached.await(120, TimeUnit.SECONDS))
        waitFor("Membangun slice…")
        waitFor("Jalur & G-code", substring = true)
        scrollTo("Membangun slice…")
        shot("25e-slicer-progres")
        vm.progressProbe = null
        release.countDown()
        rule.waitUntil(timeoutMillis = 120_000) {
            rule.onAllNodesWithText("Hasil slicing").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D jalur", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("25f-slicer-tree-pratinjau")
    }

    /** Multi-warna: warna model terdeteksi, dipetakan ke slot CFS, disorot di 3D, lalu di-slice dengan ganti filamen. */
    @Test
    fun multiColorMappingHighlightAndSlice() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Slicer K2 Pro")
        rule.onNodeWithText("Kubus 2 warna").performClick()
        waitFor("kubus-2-warna")
        val vm = ViewModelProvider(rule.activity)[SlicerViewModel::class.java]
        val cfs = CfsInfo.parse(
            JSONObject(
                """{"boxsInfo":{"materialBoxs":[{"id":1,"state":1,"type":0,"materials":[
                 {"id":0,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0E53935","percent":80},
                 {"id":1,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#0F5F5F5","percent":64},
                 {"id":2,"state":1,"vendor":"Creality","type":"PLA","name":"Hyper PLA","color":"#01E88E5"},
                 {"id":3,"state":0,"vendor":"","type":"","name":"","color":""}]}]}}""",
            ),
        )
        rule.runOnUiThread { vm.updateCfs(cfs) }
        waitFor("Warna model · 2 warna terdeteksi")
        // Putih → 1B (putih), merah → 1A (merah) dari isi CFS.
        rule.waitUntil(timeoutMillis = 10_000) { vm.colorSlots == listOf("1B", "1A") }
        scrollToTag("color-mapping")
        waitVisibleViewers()
        shot("40a-multiwarna-pemetaan")
        rule.onNodeWithText("Merah").performClick()
        rule.waitForIdle()
        assertEquals(1, vm.selectedColor)
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D model", substring = true))
        rule.waitForIdle()
        waitVisibleViewers()
        shot("40b-multiwarna-sorot-merah")
        scrollTo("Slice sekarang")
        tapText("Slice sekarang")
        rule.waitUntil(timeoutMillis = 120_000) {
            rule.onAllNodesWithText("Hasil slicing").fetchSemanticsNodes().isNotEmpty()
        }
        val done = vm.job as SliceJob.Done
        assertEquals(listOf("1A", "1B"), done.result.tools.map { it.slot })
        assertEquals(1, done.result.stats.toolChanges)
        waitFor("Multi-warna 2 filamen", substring = true)
        scrollTo("Termasuk filamen yang dibuang", substring = true)
        shot("40c-multiwarna-hasil")
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D jalur", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("40d-multiwarna-pratinjau-filamen")
    }

    /**
     * Riwayat cetak: hasil slice disimpan (model + parameter), terlihat di daftar & detail 3D,
     * parameternya diterapkan kembali ke slicer, lalu dihapus.
     */
    @Test
    fun printHistorySaveApplyDelete() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Slicer K2 Pro")
        val vm = ViewModelProvider(rule.activity)[SlicerViewModel::class.java]
        val history = ViewModelProvider(rule.activity)[HistoryViewModel::class.java]
        waitMain({ "riwayat belum terbaca" }) { history.loaded }
        assertTrue("riwayat awal tidak kosong: ${history.entries.size}", history.entries.isEmpty())
        rule.onNodeWithText("Kubus kalibrasi 20 mm").performClick()
        waitFor("kubus-20mm")
        rule.runOnUiThread {
            vm.infillOverride = InfillPattern.GYROID
            vm.infillPercent = 25
            vm.surface = SurfaceFinish.SMOOTH.options
            vm.tune = TuneOptions(walls = 4, speedPercent = 80)
            vm.scalePercent = 150.0
        }
        rule.waitForIdle()
        val saved = vm.params
        scrollTo("Slice sekarang")
        tapText("Slice sekarang")
        rule.waitUntil(timeoutMillis = 120_000) { rule.onAllNodesWithText("Hasil slicing").fetchSemanticsNodes().isNotEmpty() }
        scrollTo("Simpan model & parameter ke riwayat")
        tapText("Simpan model & parameter ke riwayat")
        waitMain({ "riwayat tidak tersimpan: ${history.entries.size} saving=${history.saving}" }) { history.entries.size == 1 && !history.saving }
        waitFor("Tersimpan di riwayat · lihat")
        scrollTo("Ukuran G-code", substring = true)
        shot("36-riwayat-tersimpan")
        assertEquals(saved, history.entries.single().params)

        // Ubah pilihan di slicer, lalu buka riwayat & terapkan kembali.
        rule.runOnUiThread {
            vm.infillOverride = null
            vm.infillPercent = null
            vm.tune = TuneOptions()
            vm.scalePercent = 100.0
        }
        rule.waitForIdle()
        // Riwayat tampil sebagai kartu bergambar 3D di bawah hasil slice.
        scrollToTag("history-strip")
        Thread.sleep(300)
        rule.waitForIdle()
        shot("37-riwayat-strip")
        tapText("Lihat semua (1)")
        waitFor("1 model · ketuk untuk melihat & menerapkan ulang")
        Thread.sleep(300)
        rule.waitForIdle()
        shot("37b-riwayat-daftar")
        back()
        // Daftar slicer kembali di posisi gulir sebelumnya (strip riwayat), judul bisa di luar layar.
        waitFor("Lihat semua (1)")
        scrollToTag("history-strip")
        tap("Riwayat kubus-20mm")
        waitFor("Lihat")
        rule.onNodeWithText("Lihat").performClick()
        waitFor("Parameter tersimpan")
        waitViewers()
        shot("38-riwayat-detail")
        // Hasil slice tersimpan (jalur G-code) juga bisa dilihat 3D.
        tapText("Hasil slice")
        rule.waitUntil(timeoutMillis = 60_000) {
            rule.onAllNodesWithContentDescription("Hasil slice tersimpan", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        waitViewers()
        shot("38a-riwayat-hasil-slice")
        scrollTo("Orientation")
        shot("38b-riwayat-parameter")
        scrollToTag("history-actions")
        scrollTo("Hapus dari riwayat")
        shot("38c-riwayat-aksi")
        // Restore: preset dipakai untuk model yang sedang dibuka (skala & orientasinya tetap).
        tapText("Restore · pakai preset ini di Slicer")
        // Kembali ke slicer di posisi gulir sebelumnya; judul di atas digulir kembali ke layar.
        waitGone("Parameter tersimpan")
        assertEquals(saved.copy(scalePercent = 100.0), vm.params)
        scrollTo("Slicer K2 Pro")
        waitVisibleViewers()
        shot("39-riwayat-restore")
        // Buka model + parameter: semuanya sama persis dengan saat disimpan.
        scrollToTag("history-strip")
        tap("Riwayat kubus-20mm")
        rule.onNodeWithText("Lihat").performClick()
        waitFor("Parameter tersimpan")
        scrollTo("Buka model ini + parameternya di Slicer")
        tapText("Buka model ini + parameternya di Slicer")
        waitGone("Parameter tersimpan")
        assertEquals(saved, vm.params)
        scrollTo("Slicer K2 Pro")
        assertEquals("kubus-20mm", vm.model?.mesh?.name)
        waitVisibleViewers()

        // Hapus dari kartu: konfirmasi dulu, lalu riwayat kosong.
        scrollToTag("history-strip")
        tap("Riwayat kubus-20mm")
        waitFor("Hapus")
        rule.onNodeWithText("Hapus").performClick()
        waitFor("Hapus dari riwayat?")
        rule.onNodeWithText("Hapus").performClick()
        waitMain({ "riwayat belum terhapus" }) { history.entries.isEmpty() }
        waitFor("Model yang dicetak (atau disimpan) beserta parameternya muncul di sini.")
        shot("40-riwayat-kosong")
    }

    /**
     * Cetak live 3D lewat jalur aplikasi asli: Moonraker simulasi melaporkan sedang mencetak kubus.gcode
     * beserta posisi nozzle; aplikasi mengunduh G-code itu, lalu menampilkan jalur sampai posisi nozzle
     * dan printhead 3D. Hanya simulasi: bukan bukti perilaku printer asli.
     */
    @Test
    fun livePrintFollowsPrinterPosition() {
        waitFor("FilaTune K2")
        val p = (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values
        val dir = java.nio.file.Files.createTempDirectory("live-tour").toFile()
        val r = Slicer(SliceSettings(p, appVersion = "test")).slice(SampleModels.cube().placed(100.0, Orientation.NONE, 150.0, 150.0), dir)
        val bytes = r.gcode.readBytes()
        val tl = GcodeTimeline.parse(r.gcode)
        val t = tl.duration * 0.42
        val move = tl.moveAt(t)
        val pos = FloatArray(3).also { tl.position(move, tl.fraction(move, t), it) }
        val layer = tl.layerOf(move) + 1
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/server/info" -> MockResponse().setBody("""{"result":{"klippy_state":"ready","moonraker_version":"v0.9"}}""")
                    path.startsWith("/printer/objects/query") -> MockResponse().setBody(
                        """{"result":{"status":{"print_stats":{"state":"printing","filename":"kubus.gcode","print_duration":600.0,""" +
                            """"info":{"current_layer":$layer,"total_layer":${tl.layerCount}}},""" +
                            """"extruder":{"temperature":219.6,"target":220.0},"heater_bed":{"temperature":60.1,"target":60.0},""" +
                            """"display_status":{"progress":0.42},"virtual_sdcard":{"file_size":${bytes.size}},""" +
                            """"motion_report":{"live_position":[${pos[0]},${pos[1]},${pos[2]},0],"live_velocity":187.5}}}}""",
                    )
                    path == "/server/files/gcodes/kubus.gcode" -> MockResponse().setBody(Buffer().write(bytes))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val fleet = ViewModelProvider(rule.activity)[PrinterViewModel::class.java]
        rule.onNodeWithText("Printer").performClick()
        waitFor("Daftar printer")
        rule.runOnUiThread {
            fleet.savePrinter(null, "K2 Pro", "127.0.0.1:${server.port}", PrinterProtocol.MOONRAKER, com.filatune.k2.ui.printer.PhotoChange.Keep)
        }
        waitMain({ "printer belum ditambahkan" }) { fleet.printers.size == 1 }
        val pvm = fleet.printers.single()
        waitMain({ "live belum siap: source=${pvm.live.source} status=${pvm.status.value} error=${pvm.error}" }) {
            pvm.live.source is LiveSource.Ready
        }
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Cetak live 3D", substring = true))
        rule.waitForIdle()
        waitFor("Layer $layer / ${tl.layerCount}", substring = true)
        waitFor("Sinkron ke posisi nozzle", substring = true)
        waitVisibleViewers()
        Thread.sleep(500)
        shot("35-live-print-3d")
        // Printhead di posisi laporan printer (playhead terkunci ke posisi nozzle).
        val scene = (pvm.live.source as LiveSource.Ready).scene
        val measured = scene.tracker.lastMeasure!!
        assertTrue("sinkron posisi", measured.precise)
        assertEquals(t, measured.time, 0.5)
        rule.onNodeWithTag("list").performScrollToNode(hasText("Ikuti layer"))
        rule.waitForIdle()
        shot("35b-live-print-kontrol")
        rule.runOnUiThread { pvm.disconnect() }
        waitMain({ "live belum kosong: ${pvm.live.source}" }, 10_000) { pvm.live.source is LiveSource.Idle }
        server.shutdown()
        dir.deleteRecursively()
    }

    /**
     * Menu kalibrasi opsional: daftar uji bergambar, menara Temperature, lalu Pressure advance tower dibuat,
     * dipratinjau 3D, dan nilai terbaik diterapkan ke filamen (slicer menampilkan hasil yang dipakai).
     */
    @Test
    fun calibrationMenuGeneratesAndApplies() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Printer").performClick()
        waitFor("Daftar printer")
        scrollToTag("calibration-entry")
        tapText("Buka kalibrasi")
        waitFor("Temperature tower")
        Thread.sleep(300)
        shot("50a-kalibrasi-menu")
        scrollTo("VFA speed tower")
        shot("50b-kalibrasi-menu-bawah")
        scrollTo("Temperature tower")
        tapText("Temperature tower")
        waitFor("Rentang uji")
        shot("51a-kalibrasi-temperature")
        rule.onNodeWithContentDescription("Kembali").performClick()
        waitFor("Pressure advance · Tower")
        scrollTo("Pressure advance · Tower")
        tapText("Pressure advance · Tower")
        waitFor("Rentang uji")
        shot("51b-kalibrasi-pa-tower")
        scrollTo("Buat G-code kalibrasi")
        tapText("Buat G-code kalibrasi")
        rule.waitUntil(timeoutMillis = 120_000) { rule.onAllNodesWithText("G-code kalibrasi siap").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("list").performScrollToNode(hasContentDescription("Pratinjau 3D G-code kalibrasi", substring = true))
        rule.waitForIdle()
        waitViewers()
        shot("52-kalibrasi-pa-hasil")
        scrollTo("Pilih hasil terbaik")
        rule.onAllNodesWithText("0.040").onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        scrollTo("Terapkan ke", substring = true)
        shot("53a-kalibrasi-pilih")
        rule.onNodeWithText("Terapkan ke", substring = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(0.04, com.filatune.k2.ui.settings.UserCalibration.of("hyper-pla").pressureAdvance!!, 1e-9)
        rule.onNodeWithTag("list").performScrollToNode(androidx.compose.ui.test.hasTestTag("calibration-applied"))
        shot("53b-kalibrasi-diterapkan")
        rule.onNodeWithContentDescription("Kembali").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Kembali").performClick()
        waitFor("Daftar printer")
        scrollToTag("calibration-entry")
        waitFor("Hasil kalibrasi dipakai", substring = true)
        shot("54-printer-kalibrasi-dipakai")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Hasil kalibrasi dipakai", substring = true)
        shot("54b-slicer-kalibrasi-dipakai")
    }

    /** Tunggu kerja latar yang melanjutkan di thread utama (looper Robolectric dijalankan manual). */
    private fun waitMain(message: () -> String, timeoutMs: Long = 60_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError(message())
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            rule.waitForIdle()
            Thread.sleep(50)
        }
    }

    private fun tapText(text: String) {
        rule.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

}
