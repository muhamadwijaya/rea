package com.filatune.k2

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.engine.ProfileSheet
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.Visual
import com.filatune.k2.ui.theme.Graphite950
import com.filatune.k2.ui.visual.VisualPainter
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Menggambar setiap jenis animasi setting pada tiga fase (awal, tengah, akhir) agar semua ilustrasi
 * bisa diperiksa secara visual tanpa menunggu animasi berjalan. Hasil: app/build/screenshots/visual-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1050dp-h1700dp-mdpi")
class VisualCatalogTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val outDir = File("build/screenshots").apply { mkdirs() }

    private fun visuals(): List<Pair<String, Visual>> {
        fun sheet(id: String, option: ResultOption) =
            (ProfileEngine.compute(FilamentCatalog.byId(id)!!, 0.4, option) as ProfileResult.Ready).values.let(ProfileSheet::build)
        val rows = listOf(
            sheet("hyper-petg", ResultOption.STANDARD),
            sheet("hyper-pla", ResultOption.SURFACE),
            sheet("hyper-pla", ResultOption.ULTRA_DETAIL),
            sheet("generic-abs", ResultOption.STRONG),
        ).flatten().flatMap { t -> t.groups.flatMap { g -> g.rows.map { "${t.title} › ${g.title} › ${it.name}" to it.visual } } }
        fun kind(v: Visual): String = when (v) {
            is Visual.Fan -> "Fan/${v.kind}"
            is Visual.Temperature -> "Temperature/${v.target}"
            is Visual.Seam -> "Seam/${v.mode}/${v.scarf}"
            is Visual.Walls -> "Walls/${v.order}/${v.infillFirst}"
            is Visual.WallGen -> "WallGen/${v.arachne}"
            is Visual.Support -> "Support/${v.tree}"
            is Visual.Brim -> "Brim/${v.skirt}"
            is Visual.Layers -> "Layers/${v.focusFirst}"
            is Visual.Infill -> "Infill"
            else -> v::class.simpleName.orEmpty()
        }
        val fromSheet = rows.distinctBy { kind(it.second) }
        val patterns = InfillPattern.entries.map { "Infill pattern › ${it.label}" to Visual.Infill(it, if (it.sparse) 20 else 100) }
        return fromSheet.filter { it.second !is Visual.Infill } + patterns
    }

    @Test
    fun renderEveryVisualAtThreePhases() {
        val all = visuals()
        all.chunked(8).forEachIndexed { page, chunk ->
            rule.runOnUiThread {
                rule.activity.setContent {
                    val measurer = rememberTextMeasurer()
                    val painter = remember(measurer) { VisualPainter(measurer) }
                    Column(
                        Modifier.fillMaxSize().background(Color(0xFF1A2230)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        chunk.forEach { (label, v) ->
                            Text(label, color = Color.White, fontSize = 11.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0.1f, 0.42f, 0.8f).forEach { t ->
                                    Canvas(Modifier.size(336.dp, 170.dp).background(Graphite950)) {
                                        with(painter) { draw(v, t) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            rule.waitForIdle()
            rule.runOnUiThread {
                val view = rule.activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(AndroidCanvas(bitmap))
                File(outDir, "visual-%02d.png".format(page + 1)).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assert(all.size > 40) { "jumlah ilustrasi ${all.size}" }
    }
}
