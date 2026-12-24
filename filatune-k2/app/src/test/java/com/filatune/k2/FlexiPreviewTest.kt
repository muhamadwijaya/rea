package com.filatune.k2

import com.filatune.k2.backend.slicer.FlexiCheck
import com.filatune.k2.backend.slicer.FlexiContext
import com.filatune.k2.backend.slicer.FlexiExport
import com.filatune.k2.backend.slicer.FlexiJoint
import com.filatune.k2.backend.slicer.FlexiLayout
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPreset
import com.filatune.k2.backend.slicer.FlexiPreviewer
import com.filatune.k2.backend.slicer.FlexiPrintMode
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.SampleModels
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FlexiPreviewTest {
    private val ctx = FlexiContext()
    private val bar = Mesh("bar", SampleModels.box(100f, 140f, 0f, 200f, 158f, 6f))

    @Test
    fun previewShowsPartsSectionAndValidation() {
        val o = FlexiOptions(enabled = true, layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 5).normalized()
        val p = FlexiPreviewer.compute(bar, o, ctx)
        assertNotNull(p)
        p!!
        assertTrue(p.ok)
        assertEquals(5, p.parts.size)
        assertEquals(4, p.joints.size)
        // Bagian urut sepanjang sumbu.
        assertTrue(p.parts.zipWithNext().all { (a, b) -> a.cx < b.cx })
        // Penampang mencakup semua bagian & seluruh tinggi.
        assertEquals(setOf(0, 1, 2, 3, 4), p.section.map { it.part }.toSet())
        assertTrue(p.section.minOf { it.z } < 0.5f && p.section.maxOf { it.z } > 5.5f)
        assertTrue(p.layers.size >= 10)
        val titles = p.checks.map { it.title }
        for (t in listOf("Mesh", "Bentuk asli", "Tabrakan gerak", "Celah mekanis", "Tebal dinding sendi")) assertTrue("cek $t: $titles", t in titles)
        assertTrue(p.checks.first { it.title == "Mesh" }.level == FlexiCheck.Level.OK)
        assertTrue(p.checks.none { it.level == FlexiCheck.Level.FAIL })
    }

    @Test
    fun everyPresetPreviewsOnItsSampleShape() {
        val sphere = SampleModels.flexiSphere()
        val panel = SampleModels.flexiPanel()
        var planned = 0
        for (preset in FlexiPreset.entries) {
            val mesh = when (preset.layout) {
                FlexiLayout.BANDS, FlexiLayout.SPIRAL, FlexiLayout.RINGS -> sphere
                FlexiLayout.GRID, FlexiLayout.RADIAL -> panel
                FlexiLayout.CHAIN -> bar
            }
            val p = FlexiPreviewer.compute(mesh, FlexiOptions(enabled = true).withPreset(preset), ctx, maxLayers = 24)
            assertNotNull(preset.name, p)
            if (p!!.ok) planned++
        }
        assertTrue("hanya $planned preset berhasil", planned >= FlexiPreset.entries.size * 9 / 10)
    }

    @Test
    fun openMeshIsReported() {
        val tris = SampleModels.box(0f, 0f, 0f, 20f, 20f, 20f)
        val open = Mesh("open", tris.copyOf(tris.size - 18))
        assertEquals(FlexiCheck.Level.WARN, FlexiPreviewer.meshCheck(open).level)
        assertEquals(FlexiCheck.Level.OK, FlexiPreviewer.meshCheck(Mesh("box", tris)).level)
    }

    @Test
    fun exportWritesClosedStlAnd3mfThatReadBack() {
        val o = FlexiOptions(enabled = true, layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 4).normalized()
        val tris = FlexiExport.triangles(bar, o, ctx, firstLayer = 0.2)
        assertNotNull(tris)
        tris!!
        assertTrue(tris.size > 9 * 100)
        // Mesh bertingkat harus tertutup agar slicer lain bisa memakainya.
        assertEquals(FlexiCheck.Level.OK, FlexiPreviewer.meshCheck(Mesh("x", tris)).level)
        val stl = ByteArrayOutputStream().also { FlexiExport.writeStl(tris, "ular", it) }.toByteArray()
        assertEquals(84 + 50 * (tris.size / 9), stl.size)
        val back = MeshReader.read("ular.stl", stl)
        assertEquals(tris.size / 9, back.triangleCount)
        val mf = ByteArrayOutputStream().also { FlexiExport.write3mf(tris, "ular", it) }.toByteArray()
        val m3 = MeshReader.read("ular.3mf", mf)
        assertTrue(m3.triangleCount > 0)
        assertEquals(bar.bounds.sizeX, m3.bounds.sizeX, 0.05)
        assertEquals(6.0, m3.bounds.sizeZ, 0.05)
    }

    @Test
    fun exportStaysClosedForCurvedJointsAndSpheres() {
        val cases = listOf(
            bar to FlexiOptions(enabled = true).withPreset(FlexiPreset.DRAGON),
            SampleModels.flexiSphere() to FlexiOptions(enabled = true).withPreset(FlexiPreset.LATITUDE_SPHERE),
            SampleModels.flexiPanel() to FlexiOptions(enabled = true).withPreset(FlexiPreset.MICRO_GRID),
        )
        for ((mesh, o) in cases) {
            val tris = FlexiExport.triangles(mesh, o, ctx, firstLayer = 0.2)
            assertNotNull(o.preset.name, tris)
            val check = FlexiPreviewer.meshCheck(Mesh("x", tris!!))
            assertEquals("${o.preset}: ${check.detail}", FlexiCheck.Level.OK, check.level)
        }
    }

    @Test
    fun multiPartPreviewSpreadsPrintLayout() {
        val o = FlexiOptions(enabled = true, layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 4, printMode = FlexiPrintMode.MULTI_PART).normalized()
        val p = FlexiPreviewer.compute(bar, o, ctx)!!
        val w = p.printLayout.maxOf { r -> (0 until r.size / 2).maxOf { r[2 * it] } } - p.printLayout.minOf { r -> (0 until r.size / 2).minOf { r[2 * it] } }
        assertTrue("lebar tata letak cetak $w", w > 105f)
        assertFalse(p.joints.isEmpty())
    }
}
