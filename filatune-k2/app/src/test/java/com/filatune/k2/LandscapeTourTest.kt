package com.filatune.k2

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollToIndex
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Slicer di layar landscape: tampilan 3D & hasil di kiri (tanpa gulir), pengaturan di kanan (bisa digulir). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w892dp-h412dp-land-xhdpi")
class LandscapeTourTest {
    val rule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(FreshViewModelFactory).around(rule)

    private object FreshViewModelFactory : ExternalResource() {
        override fun before() {
            ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance")
                .apply { isAccessible = true }.set(null, null)
        }
    }

    private val outDir = File("build/screenshots").apply { mkdirs() }

    private fun waitFor(text: String, timeout: Long = 20_000) {
        rule.waitUntil(timeoutMillis = timeout) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitViewers() {
        rule.waitUntil(timeoutMillis = 30_000) {
            val nodes = rule.onAllNodesWithTag("viewer-sw", useUnmergedTree = true).fetchSemanticsNodes()
            nodes.isNotEmpty() && nodes.all { it.config.getOrNull(SemanticsProperties.StateDescription) == "siap" }
        }
        Thread.sleep(200)
        rule.waitForIdle()
    }

    /** Membaca semantik memompa thread utama, sehingga coroutine ViewModel (Main) ikut berjalan selama menunggu. */
    private fun pump() {
        rule.onAllNodesWithText("Slicer").fetchSemanticsNodes()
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

    @Test
    fun slicerSideBySide() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Belum ada model")
        rule.onNodeWithTag("wide").fetchSemanticsNode()
        rule.onNodeWithTag("list").performScrollToNode(hasText("Kubus kalibrasi 20 mm"))
        rule.onNodeWithText("Kubus kalibrasi 20 mm").performClick()
        waitFor("kubus-20mm")
        waitViewers()
        shot("40-landscape-model")
        // Seluruh plat: pegangan depan dengan watermark SHARX dan penggaris mm.
        rule.onNodeWithText("Plat").performSemanticsAction(SemanticsActions.OnClick)
        waitViewers()
        shot("40b-landscape-plat")
        rule.onNodeWithText("Slice").performClick()
        waitFor("Slice ulang", 120_000)
        waitViewers()
        shot("41-landscape-hasil")
        rule.onNodeWithTag("list").performScrollToNode(hasText("Jenis jalur"))
        rule.waitForIdle()
        shot("42-landscape-pengaturan")
    }

    @Test
    fun supportEditShowsLiveMap() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Belum ada model")
        rule.onNodeWithTag("list").performScrollToNode(hasText("Uji jembatan & overhang"))
        rule.onNodeWithText("Uji jembatan & overhang").performClick()
        waitViewers()
        rule.onNodeWithTag("list").performScrollToNode(hasText("Edit support (lukis di model)"))
        rule.onNodeWithText("Penguat").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(20_000) { rule.onAllNodesWithText("Perkiraan permukaan", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // Dari bawah: ketuk tengah sisi bawah jembatan (overhang) → penguat.
        rule.onNodeWithText("Bawah").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Pratinjau 3D model", substring = true).performTouchInput { click(center) }
        val vm = ViewModelProvider(rule.activity)[com.filatune.k2.ui.slicer.SlicerViewModel::class.java]
        rule.waitUntil(20_000) { pump(); vm.supportMarks.count { it.enforce } == 1 }
        rule.onAllNodesWithText("Penghalang")[0].performSemanticsAction(SemanticsActions.OnClick)
        // Jeda agar ketukan berikutnya tidak terbaca sebagai ketuk-2× (reset kamera).
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithContentDescription("Pratinjau 3D model", substring = true).performTouchInput { click(Offset(width * 0.36f, height * 0.5f)) }
        rule.waitUntil(20_000) { pump(); vm.supportMarks.size == 2 || vm.editNote != null }
        rule.onNodeWithText("Iso").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(20_000) { pump(); (vm.supportMap?.enforcedArea ?: 0.0) > 0 }
        Thread.sleep(500)
        waitViewers()
        shot("43a-landscape-edit-support-iso")
        rule.onNodeWithText("Bawah").performSemanticsAction(SemanticsActions.OnClick)
        waitViewers()
        shot("43-landscape-edit-support")
    }

    @Test
    fun flexiMotionAfterSlice() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Belum ada model")
        val vm = ViewModelProvider(rule.activity)[com.filatune.k2.ui.slicer.SlicerViewModel::class.java]
        // Sama dengan tombol contoh "Batang" di panel Flexi: model ular + Flexi aktif.
        rule.runOnUiThread { vm.loadFlexiSample(com.filatune.k2.backend.slicer.FlexiLayout.CHAIN) }
        rule.waitUntil(90_000) {
            pump()
            vm.flexi.enabled && vm.flexiStudio.preview != null && !vm.flexiStudio.busy
        }
        rule.onNodeWithText("Slice").performClick()
        waitFor("Slice ulang", 180_000)
        rule.onNodeWithTag("list").performScrollToNode(androidx.compose.ui.test.hasTestTag("flexi-motion"))
        rule.waitForIdle()
        shot("44-landscape-flexi-gerak")
        // Geser jari: animasi berhenti dan model ikut tertekuk.
        rule.onNodeWithTag("flexi-motion").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        shot("44b-landscape-flexi-geser")
    }

    @Test
    fun allTabsSideBySide() {
        waitFor("FilaTune K2")
        rule.waitForIdle()
        shot("45-landscape-beranda")
        fun tab(label: String) {
            rule.onAllNodesWithText(label)[0].performSemanticsAction(SemanticsActions.OnClick)
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
        }
        tab("Filamen")
        shot("46-landscape-filamen")
        rule.onAllNodesWithTag("list")[0].performScrollToIndex(0)
        rule.onAllNodesWithText("PLA", substring = true)[1].performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        shot("47-landscape-filamen-detail")
        rule.onNodeWithContentDescription("Kembali").performClick()
        rule.waitForIdle()
        tab("Printer")
        rule.waitForIdle()
        shot("48a-landscape-printer-kosong")
        tab("Panduan")
        shot("49-landscape-panduan")
        tab("Akun")
        shot("50-landscape-akun")
    }

    @Test
    fun printerDesktopFrame() {
        waitFor("FilaTune K2")
        val vm = ViewModelProvider(rule.activity)[com.filatune.k2.ui.printer.PrinterViewModel::class.java]
        rule.runOnUiThread {
            vm.savePrinter(null, "K2 Pro", "127.0.0.1:1", null, com.filatune.k2.ui.printer.PhotoChange.Keep)
            vm.printers.forEach { it.disconnect() }
        }
        rule.waitUntil(30_000) { pump(); vm.printers.isNotEmpty() && vm.printers.none { it.connecting } }
        rule.onAllNodesWithText("Printer")[0].performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        // Kiri satu bingkai tanpa gulir: live print + kamera terlihat bersamaan, tidak ada daftar gulir di kiri.
        rule.onNodeWithTag("printer-stage").assertExists()
        rule.onNodeWithTag("live-print").assertIsDisplayed()
        rule.onNodeWithTag("camera-grid").assertIsDisplayed()
        shot("48-landscape-printer")
        rule.runOnUiThread { vm.chooseCameraLayout(2) }
        rule.waitForIdle()
        shot("48b-landscape-printer-2kamera")
    }

    @Test
    fun multiColourPrintPreviewShowsFilamentColours() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Belum ada model")
        rule.onNodeWithTag("list").performScrollToNode(hasText("Kubus 2 warna"))
        rule.onNodeWithText("Kubus 2 warna").performClick()
        waitFor("kubus-2-warna")
        val vm = ViewModelProvider(rule.activity)[com.filatune.k2.ui.slicer.SlicerViewModel::class.java]
        rule.runOnUiThread {
            if (vm.toolPlan() == null) vm.setMultiColor(true)
            vm.setSplit(false)
        }
        rule.waitForIdle()
        rule.onNodeWithText("Slice").performClick()
        waitFor("Slice ulang", 180_000)
        rule.runOnUiThread { vm.startPrintPreview() }
        rule.waitUntil(60_000) { pump(); vm.sim.scene != null }
        val tl = vm.sim.scene!!.timeline
        assertTrue("timeline berisi dua filamen", tl.multiTool)
        // Berhenti tepat sesudah ganti filamen ke warna atas: jalur bawah & atas tampil dengan warnanya masing-masing.
        val change = (1 until tl.moveCount).first { tl.toolOf(it) != tl.toolOf(it - 1) }
        val after = (change until tl.moveCount).first { tl.isExtrusion(it) }
        rule.runOnUiThread {
            vm.sim.pause()
            vm.sim.seek(tl.startTime(after) + (tl.duration - tl.startTime(after)) * 0.3)
        }
        rule.waitUntil(10_000) { pump(); rule.onAllNodesWithTag("filament-legend").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("filament-legend").assertExists()
        waitViewers()
        shot("49c-print-preview-warna")
    }

    @Test
    fun colorSplitPuzzlePreview() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Slicer").performClick()
        waitFor("Belum ada model")
        rule.onNodeWithTag("list").performScrollToNode(hasText("Kubus 2 warna"))
        rule.onNodeWithText("Kubus 2 warna").performClick()
        waitFor("kubus-2-warna")
        val vm = ViewModelProvider(rule.activity)[com.filatune.k2.ui.slicer.SlicerViewModel::class.java]
        rule.runOnUiThread {
            if (vm.toolPlan() == null) vm.setMultiColor(true)
            vm.setSplit(true)
        }
        // ON: model dipisah otomatis, bagian 1 dimuat ke slicer sebagai cetakan satu warna.
        rule.waitUntil(120_000) { pump(); vm.splitActive == 0 && vm.splitStudio.preview != null }
        val r = vm.splitStudio.result!!
        assertEquals(2, r.parts.size)
        // Bidang 20 × 20 mm: dua pasak agar bagian tidak bisa berputar.
        assertEquals(2, r.joints.size)
        assertTrue(vm.model!!.source.startsWith("Bagian 1"))
        assertTrue(vm.model!!.mesh.colors == null && vm.colorSlots.isEmpty())
        rule.onNodeWithTag("list").performScrollToNode(hasTestTag("split-preview"))
        waitViewers()
        shot("49-split-warna")
        rule.onNodeWithTag("split-part-1").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(30_000) { pump(); vm.splitActive == 1 }
        assertTrue(vm.model!!.source.startsWith("Bagian 2"))
        // Tata letak otomatis: bagian atas (lubang di bawah) dibalik agar lubangnya menghadap ke atas, tanpa support.
        val upper = r.parts[1]
        assertTrue(!upper.best.isNone && upper.overhang < 1.0)
        assertEquals(upper.best, vm.orientation)
        rule.runOnUiThread { vm.splitStudio.layoutView = true }
        rule.waitUntil(30_000) { pump(); (vm.splitStudio.preview?.explode ?: 0f) < 0f }
        rule.onNodeWithTag("list").performScrollToNode(hasTestTag("split-preview"))
        waitViewers()
        shot("49b-split-tata-letak")
        rule.onNodeWithTag("list").performScrollToNode(hasTestTag("split-part-1"))
        rule.waitForIdle()
        shot("49c-split-bagian")
        // Manual: kembali ke posisi asli.
        rule.runOnUiThread { vm.setSplitAutoLayout(false) }
        rule.waitForIdle()
        assertTrue(vm.orientation.isNone)
        rule.runOnUiThread { vm.setSplitAutoLayout(true) }
        // OFF: kembali ke model multi-warna asli.
        rule.runOnUiThread { vm.setSplit(false) }
        rule.waitUntil(30_000) { pump(); vm.model?.mesh?.colors != null }
        assertEquals(null, vm.splitOrigin)
        assertTrue(vm.toolPlan() != null)
    }
}
