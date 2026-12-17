package com.filatune.k2

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.backend.printer.FilamentSource
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.printer.PrinterStore
import com.filatune.k2.backend.printer.SavedPrinter
import com.filatune.k2.ui.printer.PhotoChange
import com.filatune.k2.ui.printer.PrinterViewModel
import java.io.File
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

/**
 * Daftar printer: tersimpan & dibaca ulang (seperti aplikasi dibuka lagi), alamat ganda ditolak, kotak kamera,
 * printer live, dan tujuan cetak ikut tersimpan, dan menghapus printer membersihkan semua miliknya.
 * Alamat 127.0.0.1:1/2/3 menolak sambungan, jadi tidak ada printer sungguhan yang dihubungi.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrinterFleetTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private fun settle(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            if (cond()) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timeout")
            Thread.sleep(10)
        }
    }

    private fun PrinterViewModel.add(name: String, host: String, protocol: PrinterProtocol? = null): String {
        var id: String? = null
        savePrinter(null, name, host, protocol, PhotoChange.Keep) { id = it }
        settle { id != null }
        return id!!
    }

    @Test
    fun printersAndViewChoicesSurviveRestart() {
        val vm = PrinterViewModel(app)
        assertTrue(vm.printers.isEmpty())
        val a = vm.add("K2 Pro Rumah", "127.0.0.1:1", PrinterProtocol.MOONRAKER)
        val b = vm.add("K2 Pro Studio", "127.0.0.1:2")
        val c = vm.add("K2 Pro Garasi", "127.0.0.1:3")
        // Printer pertama otomatis jadi tampilan live & aktif; kotak kamera terisi berurutan.
        assertEquals(a, vm.liveSession?.id)
        assertEquals(listOf(a, b, c, null), vm.cameraSlots)

        assertEquals("Alamat ini sudah dipakai K2 Pro Rumah.", vm.validate(null, "Lain", " 127.0.0.1:1 "))
        assertNull(vm.validate(a, "K2 Pro Rumah", "127.0.0.1:1"))
        assertEquals("Isi nama printer.", vm.validate(null, " ", "127.0.0.1:9"))

        vm.select(b)
        vm.chooseCameraLayout(2)
        vm.setCameraSlot(0, c) // c sudah di kotak 3 → ditukar dengan a
        vm.selectLive(c)
        vm.chooseTargets(setOf(a, c))
        vm.session(b)!!.chooseSource(FilamentSource.SpoolHolder)
        assertTrue(vm.session(c)!!.live.shown)
        assertFalse(vm.session(a)!!.live.shown)

        val again = PrinterViewModel(app)
        assertEquals(listOf("K2 Pro Rumah", "K2 Pro Studio", "K2 Pro Garasi"), again.printers.map { it.name })
        assertEquals(PrinterProtocol.MOONRAKER, again.session(a)!!.protocolChoice)
        assertEquals(b, again.active?.id)
        assertEquals(2, again.cameraLayout)
        assertEquals(listOf(c, b, a, null), again.cameraSlots)
        assertEquals(c, again.liveSession?.id)
        assertEquals(setOf(a, c), again.defaultTargets())
        assertEquals(FilamentSource.SpoolHolder, again.session(b)!!.source)
        assertEquals(FilamentSource.Auto, again.session(a)!!.source)
        vm.printers.forEach { it.close() }
        again.printers.forEach { it.close() }
    }

    @Test
    fun deletingPrinterRemovesItsFilesAndReferences() {
        val vm = PrinterViewModel(app)
        val a = vm.add("K2 Pro Rumah", "127.0.0.1:1")
        val b = vm.add("K2 Pro Studio", "127.0.0.1:2")
        val store = PrinterStore(app)
        vm.session(b)!!.chooseSource(FilamentSource.SpoolHolder)
        store.liveDir(b).apply { mkdirs() }.resolve("x.gcode").writeText("G1")
        // Foto disimpan sebagai file milik printer (diatur langsung: pemilih foto butuh activity).
        store.photoDir.mkdirs()
        val photo = File(store.photoDir, "$b-1.jpg").apply { writeText("jpg") }
        store.save(vm.printers.map { if (it.id == b) it.saved.copy(photo = photo.name) else it.saved })
        val reloaded = PrinterViewModel(app)
        assertEquals(photo.name, reloaded.session(b)!!.saved.photo)
        reloaded.selectLive(b)
        reloaded.chooseTargets(setOf(a, b))

        reloaded.deletePrinter(b)
        settle { !photo.exists() && !store.liveDir(b).exists() }
        assertEquals(listOf(a), reloaded.printers.map { it.id })
        assertEquals(a, reloaded.liveSession?.id)
        assertEquals(listOf(a, null, null, null), reloaded.cameraSlots)
        assertEquals(setOf(a), reloaded.defaultTargets())
        assertFalse(File(app.dataDir, "shared_prefs/printer-$b.xml").exists())
        assertEquals(listOf(a), PrinterViewModel(app).printers.map { it.id })
        vm.printers.forEach { it.close() }
        reloaded.printers.forEach { it.close() }
    }

    @Test
    fun brokenListEntriesAreSkippedAndEmptyLegacyIsNotMigrated() {
        // Versi lama tanpa alamat: tidak ada printer yang dibuat.
        app.getSharedPreferences("printer", Context.MODE_PRIVATE).edit().putString("host", "  ").commit()
        val store = PrinterStore(app)
        assertTrue(store.load().isEmpty())
        // Entri rusak (tanpa alamat, id berbahaya, foto dengan path) dilewati/dibersihkan.
        app.getSharedPreferences("printers", Context.MODE_PRIVATE).edit().putString(
            "list",
            """[{"id":"p1","name":"A","host":"10.0.0.2","protocol":"CREALITY","photo":"../x.jpg"},""" +
                """{"id":"../p2","name":"B","host":"10.0.0.3"},{"id":"p3","name":"C","host":""},{"id":"p1","name":"dup","host":"10.0.0.4"}]""",
        ).commit()
        val list = store.load()
        assertEquals(listOf(SavedPrinter("p1", "A", "10.0.0.2", PrinterProtocol.CREALITY, null)), list)
        assertNotNull(store.cameraSlots)
        assertEquals(4, store.cameraSlots.size)
    }
}
