package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.backend.slicer.SupportMark
import com.filatune.k2.backend.slicer.SupportOptions
import com.filatune.k2.backend.slicer.SupportPreset
import com.filatune.k2.backend.slicer.SupportStyle
import com.filatune.k2.backend.slicer.SupportType
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Edit support: tanda penguat/penghalang yang dilukis benar-benar mengubah support di G-code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SupportMarksTest {
    private val profile = (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values

    /** Tiang 8 mm dengan dek 40 mm di atasnya: dek menjorok 32 mm di atas plat (x 138..170 setelah diletakkan). */
    private val mesh = Mesh("dek", SampleModels.box(0f, 0f, 0f, 8f, 20f, 20f) + SampleModels.box(0f, 0f, 20f, 40f, 20f, 23f))

    private fun slice(so: SupportOptions, marks: List<SupportMark>): SliceResult {
        val placed = SupportMark.place(marks, mesh, 100.0, Orientation.NONE, listOf(doubleArrayOf(150.0, 150.0)))
        return Slicer(SliceSettings(profile, support = so, supportMarks = placed))
            .slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), Files.createTempDirectory("marks").toFile(), {}, { false })
    }

    private fun SliceResult.support() = (stats.featureMm[Feature.SUPPORT] ?: 0.0) + (stats.featureMm[Feature.SUPPORT_INTERFACE] ?: 0.0)

    @Test
    fun marksArePlacedLikeTheMesh() {
        val p = SupportMark.place(listOf(SupportMark(20.0, 10.0, 20.0, 3.0, true)), mesh, 200.0, Orientation.NONE, listOf(doubleArrayOf(150.0, 150.0), doubleArrayOf(60.0, 70.0)))
        assertEquals(2, p.size)
        assertEquals(150.0, p[0].x, 1e-6); assertEquals(150.0, p[0].y, 1e-6); assertEquals(40.0, p[0].z, 1e-6)
        assertEquals(60.0, p[1].x, 1e-6); assertEquals(70.0, p[1].y, 1e-6)
        assertEquals(3.0, p[0].radius, 1e-9)
    }

    @Test
    fun enforcerAddsSupportEvenWhenSupportIsOff() {
        val none = slice(SupportOptions(), emptyList())
        assertEquals(0.0, none.support(), 1e-9)
        val forced = slice(SupportOptions(), listOf(SupportMark(30.0, 10.0, 20.0, 5.0, true)))
        val auto = slice(SupportOptions(type = SupportType.NORMAL), emptyList())
        assertTrue("penguat ${forced.support()}", forced.support() > 50)
        assertTrue("penguat ${forced.support()} < otomatis ${auto.support()}", forced.support() < auto.support() * 0.7)
        assertTrue(forced.warnings.any { it.contains("penguat") })
    }

    @Test
    fun blockersRemoveSupportUnderThePaintedArea() {
        val so = SupportOptions(type = SupportType.NORMAL)
        val auto = slice(so, emptyList())
        val blocked = slice(so, (0..4).map { k -> SupportMark(10.0 + 7.5 * k, 10.0, 20.0, 12.0, false) })
        assertTrue("otomatis ${auto.support()}", auto.support() > 200)
        assertTrue("dicegah ${blocked.support()}", blocked.support() < auto.support() * 0.1)
    }

    @Test
    fun newStylesAndPresetsSlice() {
        val block = slice(SupportOptions().withStyle(SupportStyle.BLOCK), emptyList())
        val snug = slice(SupportOptions().withStyle(SupportStyle.SNUG), emptyList())
        assertTrue("block ${block.support()} > snug ${snug.support()}", block.support() > snug.support())
        val fine = slice(SupportOptions().withStyle(SupportStyle.TREE_FINE), emptyList())
        assertTrue(fine.support() > 20)
        val smooth = SupportPreset.SMOOTH_EASY.applyTo(SupportOptions())
        assertTrue(smooth.enabled)
        assertEquals(0.2, smooth.topZ!!, 1e-9)
        val r = slice(smooth, emptyList())
        assertTrue(r.gcode.readText().substringBefore(";LAYER_CHANGE").contains("support_top_z_distance = 0.2"))
        assertEquals(SupportStyle.TREE_FINE, SupportPreset.MINI.applyTo(SupportOptions()).style)
    }

    @Test
    fun marksSurviveHistoryRoundTrip() {
        val p = SliceParams("hyper-pla", 0.4, ResultOption.STANDARD, supportMarks = listOf(SupportMark(1.0, 2.0, 3.0, 4.0, true), SupportMark(5.0, 6.0, 7.0, 2.0, false)))
        assertEquals(p.supportMarks, PrintHistory.decodeParams(PrintHistory.encode(p)).supportMarks)
    }
}
