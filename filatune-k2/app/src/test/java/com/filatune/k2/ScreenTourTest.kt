package com.filatune.k2

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
        scrollTo("Suhu")
        shot("06-petg-parameter")
        scrollTo("Bandingkan semua opsi", substring = true)
        shot("07-petg-bandingkan")

        back()
        search("TPU")
        rule.onNodeWithText("HP-TPU").performClick()
        waitFor("Pilih hasil cetak")
        scrollTo("Catatan & peringatan")
        shot("08-tpu-peringatan")
        back()

        search("PAHT")
        rule.onNodeWithText("Generic PAHT-CF").performClick()
        waitFor("Pilih hasil cetak")
        rule.onNodeWithText("0.2 ✕").performClick()
        scrollTo("Kombinasi tidak disarankan")
        shot("09-paht-0.2-diblokir")
        scrollTo("Pilih hasil cetak")
        rule.onNodeWithText("0.6").performClick()
        rule.onNodeWithText("Kuat / Fungsional").performClick()
        scrollTo("Ringkasan setting utama")
        shot("10-paht-0.6-kuat")
        back()

        rule.onNodeWithText("Panduan").performClick()
        waitFor("Alur Kalibrasi")
        shot("11-panduan")
        rule.onNodeWithText("Alur Kalibrasi").performClick()
        waitFor("Urutan kalibrasi")
        shot("12-kalibrasi")
        back()
        rule.onNodeWithText("Tabel Pengeringan Filamen").performClick()
        waitFor("Tabel Pengeringan")
        shot("13-pengeringan")
        back()

        rule.onNodeWithText("Printer").performClick()
        waitFor("Printer K2 Pro")
        shot("14-printer")
    }

    @Test
    fun unsupportedMaterialExplainsWhy() {
        waitFor("FilaTune K2")
        rule.onNodeWithText("Filamen").performClick()
        search("PEEK")
        waitFor("Polyether Ether Ketone")
        rule.onNodeWithText("Polyether Ether Ketone").performClick()
        waitFor("Mengapa tidak didukung")
        shot("15-peek-tidak-didukung")
    }
}
