package com.filatune.k2

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import java.io.File
import org.junit.Rule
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
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val outDir = File("build/screenshots").apply { mkdirs() }

    private fun waitFor(text: String, substring: Boolean = false) {
        rule.waitUntil(timeoutMillis = 20_000) {
            rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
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

        rule.onNodeWithText("Printer").performClick()
        waitFor("Printer K2 Pro")
        shot("20-printer")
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
        scrollTo("Slice model dengan profil ini")
        rule.onNodeWithText("Slice model dengan profil ini").performClick()
        waitFor("Slicer K2 Pro")
        shot("22-slicer")

        rule.onNodeWithText("Kubus kalibrasi 20 mm").performClick()
        waitFor("kubus-20mm")
        scrollTo("Putar")
        rule.waitForIdle()
        Thread.sleep(500)
        shot("23-slicer-model")
        scrollTo("Setting yang dipakai slicer")
        shot("24-slicer-profil")
        scrollTo("Sumber filamen")
        shot("25-slicer-opsi")

        scrollTo("Slice sekarang")
        rule.onNodeWithText("Slice sekarang").performClick()
        rule.waitUntil(timeoutMillis = 120_000) {
            rule.onAllNodesWithText("Hasil slicing").fetchSemanticsNodes().isNotEmpty()
        }
        scrollTo("Hasil slicing")
        shot("26-slicer-hasil")
        scrollTo("Pratinjau jalur")
        rule.waitForIdle()
        Thread.sleep(500)
        rule.waitForIdle()
        shot("27-pratinjau-3d")
        rule.onNodeWithText("Per layer").performClick()
        rule.waitForIdle()
        shot("28-pratinjau-layer")
        scrollTo("Kirim ke K2 Pro")
        shot("29-simpan-kirim")
        rule.onNodeWithText("Kirim ke K2 Pro").performClick()
        // Alamat printer belum diisi: dialog mengarahkan ke tab Printer (dialog = jendela terpisah, tidak ikut screenshot).
        waitFor("Buka tab Printer")
        rule.onNodeWithText("Buka tab Printer").performClick()
        waitFor("Koneksi LAN")
        shot("30-printer-lan")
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
}
