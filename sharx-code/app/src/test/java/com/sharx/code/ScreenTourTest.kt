package com.sharx.code

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Menjalankan aplikasi asli (SharxApp + MainActivity) di JVM dan menyusuri layar utama.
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

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun tourOfMainScreens() {
        waitFor("UI (7)")
        shot("01-beranda-ui")

        rule.onNodeWithText("Backend (16)").performClick()
        waitFor("Python")
        shot("02-beranda-backend")

        rule.onNodeWithText("Python").performClick()
        waitFor("Mulai Belajar")
        shot("03-bahasa-python")

        rule.onNodeWithText("Mulai Belajar").performClick()
        waitFor("Output terverifikasi", substring = true)
        shot("04-materi-python")
        rule.onNodeWithText("Output terverifikasi", substring = true).performScrollTo()
        shot("05-materi-python-output")

        back()
        back()
        rule.onNodeWithText("UI (7)").performClick()
        waitFor("HTML")
        rule.onNodeWithText("HTML").performClick()
        waitFor("Mulai Belajar")
        rule.onNodeWithText("Mulai Belajar").performClick()
        waitFor("Jalankan", substring = true)
        shot("06-materi-html")

        back()
        back()
        rule.onNodeWithText("Playground").performClick()
        shot("07-playground")
        rule.onNodeWithText("Library").performClick()
        shot("08-library")
        rule.onNodeWithText("Pengaturan").performClick()
        shot("09-pengaturan")
    }
}
