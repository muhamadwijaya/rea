package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.FlexiCut
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPattern
import com.filatune.k2.backend.slicer.Geo
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshBlocks
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.PlateDrop
import com.filatune.k2.backend.slicer.PlateLayout
import com.filatune.k2.backend.slicer.SampleModels.box
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.Polygon

class PlateToolsTest {

    @Test
    fun blocksSplitSeparatePartsAndFlatFaces() {
        val two = Mesh("dua", box(0f, 0f, 0f, 10f, 10f, 10f) + box(20f, 0f, 0f, 30f, 10f, 5f))
        val parts = MeshBlocks.parts(two)
        assertEquals(2, parts.count)
        assertEquals(listOf(12, 12), parts.sizes().toList())
        // Satu kotak: 6 sisi datar = 6 area permukaan.
        assertEquals(6, MeshBlocks.surfaces(Mesh("kotak", box(0f, 0f, 0f, 10f, 10f, 10f))).count)
    }

    @Test
    fun floatingPartsDropToThePlateOrOntoThePartBelow() {
        val base = box(0f, 0f, 0f, 20f, 20f, 10f)
        // Melayang 5 mm di atas plat, di samping kotak dasar.
        val beside = box(30f, 0f, 5f, 40f, 10f, 15f)
        // Melayang 3 mm di atas kotak dasar.
        val above = box(5f, 5f, 13f, 15f, 15f, 18f)
        // Di dalam kotak dasar (mis. mata di kepala): tidak dipindah.
        val inside = box(5f, 5f, 4f, 8f, 8f, 6f)
        // Celah kecil 0,5 mm (print-in-place): tidak dipindah.
        val near = box(50f, 0f, 0.5f, 60f, 10f, 4f)
        val mesh = Mesh("melayang", base + beside + above + inside + near)
        val blocks = MeshBlocks.parts(mesh)
        assertEquals(5, blocks.count)
        val drops = PlateDrop.find(mesh, blocks, minGap = 1.0)
        val byStart = drops.associate { d -> blocks.label.indexOfFirst { it == d.block } / 12 to d.dz }
        assertEquals(setOf(1, 2), byStart.keys)
        assertEquals(5.0, byStart.getValue(1), 0.01)
        assertEquals(3.0, byStart.getValue(2), 0.01)
        val fixed = PlateDrop.apply(mesh, blocks, drops)
        fun minZ(m: Mesh, part: Int) = (0 until 36).minOf { m.tris[part * 108 + it * 3 + 2] }
        assertEquals(0f, minZ(fixed, 1), 1e-4f)
        assertEquals(10f, minZ(fixed, 2), 1e-4f)
        assertEquals(4f, minZ(fixed, 3), 1e-4f)
        assertEquals(0.5f, minZ(fixed, 4), 1e-4f)
    }

    @Test
    fun copiesStayOnThePlateWithoutOverlapping() {
        val mesh = Mesh("kubus", box(0f, 0f, 0f, 20f, 20f, 10f))
        val max = PlateLayout.maxCopies(20.0, 20.0)
        assertEquals(PlateLayout.MAX_COPIES, max)
        val layout = PlateLayout(offsetX = 500.0, offsetY = -500.0, copies = 7).clamped(20.0, 20.0)
        val built = layout.build(mesh, 100.0, Orientation.NONE)
        assertEquals(7 * mesh.triangleCount, built.triangleCount)
        val b = built.bounds
        assertTrue(b.minX >= 2 - 1e-3 && b.maxX <= K2Pro.BUILD_X - 2 + 1e-3)
        assertTrue(b.minY >= 2 - 1e-3 && b.maxY <= K2Pro.BUILD_Y - 2 + 1e-3)
        val centers = layout.centers(20.0, 20.0)
        for (i in centers.indices) for (j in i + 1 until centers.size) {
            val dx = kotlin.math.abs(centers[i][0] - centers[j][0]); val dy = kotlin.math.abs(centers[i][1] - centers[j][1])
            assertTrue("salinan $i & $j bertumpuk", dx >= 20 + PlateLayout.GAP - 1e-6 || dy >= 20 + PlateLayout.GAP - 1e-6)
        }
        // Model besar: hanya satu salinan muat.
        assertEquals(1, PlateLayout.maxCopies(200.0, 200.0))
    }

    @Test
    fun combineKeepsBothModelsApartAndMergesColors() {
        val red = ModelColor(0xFFE53935.toInt(), "Merah")
        val blue = ModelColor(0xFF1E88E5.toInt(), "Biru")
        val a = Mesh("a", box(100f, 100f, 0f, 130f, 120f, 10f))
        val tri = box(0f, 0f, 5f, 10f, 10f, 15f)
        val b = Mesh("b", tri, MeshColors(ByteArray(12) { if (it < 6) 0 else 1 }, listOf(red, blue)))
        val c = PlateLayout.combine(a, b, "gabungan")
        assertEquals(24, c.triangleCount)
        val colors = c.colors!!
        assertEquals(3, colors.palette.size)
        assertEquals(0, colors.id(0))
        assertEquals(1, colors.id(12))
        assertEquals(2, colors.id(23))
        val second = (12 * 9 until 24 * 9 step 3).map { c.tris[it] }
        assertTrue(second.min() >= 130f + PlateLayout.GAP.toFloat() - 1e-3f)
        assertEquals(0f, (12 * 9 + 2 until 24 * 9 step 3).minOf { c.tris[it] }, 1e-4f)
        assertNull(PlateLayout.combine(a, a, "x").colors)
    }

    /** Lempeng 80 × 16 mm setinggi 6 mm, layer 0,2 mm. */
    private fun slab(geo: Geo): Pair<List<Geometry>, DoubleArray> {
        val zs = DoubleArray(30) { 0.1 + 0.2 * it }
        val rect = geo.gf.createPolygon(
            arrayOf(Coordinate(110.0, 142.0), Coordinate(190.0, 142.0), Coordinate(190.0, 158.0), Coordinate(110.0, 158.0), Coordinate(110.0, 142.0)),
        )
        return List(zs.size) { rect } to zs
    }

    private fun polygons(g: Geometry): List<Polygon> = (0 until g.numGeometries).map { g.getGeometryN(it) as Polygon }

    @Test
    fun flexiCutsSeparateSegmentsHeldByPinsThatCannotLiftOut() {
        val geo = Geo()
        val (layers, zs) = slab(geo)
        for (pattern in FlexiPattern.entries) {
            val cut = FlexiCut.plan(geo, layers, zs, FlexiOptions(enabled = true, segments = 5, pattern = pattern))
            assertNotNull(cut)
            cut!!
            assertEquals(4, cut.jointCount)
            val mid = polygons(cut.apply(layers[15], zs[15]))
            val bottom = polygons(cut.apply(layers[0], zs[0]))
            // Setiap ruas satu bagian utuh (pin menyatu ke ruasnya lewat leher), tidak menempel ke ruas lain.
            assertEquals("$pattern", 5, mid.size)
            assertEquals("$pattern", 5, bottom.size)
            for (i in mid.indices) for (j in i + 1 until mid.size) {
                assertTrue("$pattern ruas $i & $j terlalu dekat: ${mid[i].distance(mid[j])}", mid[i].distance(mid[j]) >= 0.3)
            }
            // Pin di tengah tinggi menutupi cincin ruas lain di layer bawah: pin tertahan, tidak bisa diangkat keluar.
            fun same(p: Polygon) = mid.indices.maxBy { mid[it].intersection(p).area }
            var locks = 0
            for (pb in bottom) {
                val owner = same(pb)
                if (mid.indices.any { it != owner && mid[it].intersection(pb).area > 0.3 }) locks++
            }
            assertTrue("$pattern: hanya $locks sendi terkunci", locks >= 4)
        }
    }

    @Test
    fun flexiCutsEachModelOnThePlateSeparately() {
        val geo = Geo()
        fun rect(x0: Double, y0: Double, x1: Double, y1: Double) = geo.gf.createPolygon(
            arrayOf(Coordinate(x0, y0), Coordinate(x1, y0), Coordinate(x1, y1), Coordinate(x0, y1), Coordinate(x0, y0)),
        )
        // Dua salinan lempeng (berjarak 6 mm) + kubus kecil yang terlalu pendek untuk dipotong.
        val layer = geo.union(geo.union(rect(100.0, 100.0, 180.0, 116.0), rect(100.0, 122.0, 180.0, 138.0)), rect(190.0, 100.0, 200.0, 110.0))
        val cut = FlexiCut.plan(geo, List(30) { layer }, DoubleArray(30) { 0.1 + 0.2 * it }, FlexiOptions(enabled = true, segments = 4))
        assertNotNull(cut)
        assertEquals(6, cut!!.jointCount)
        assertTrue(cut.note, cut.note.contains("pada 2 model"))
        val mid = polygons(cut.apply(layer, 3.1))
        assertEquals(4 + 4 + 1, mid.size)
    }

    @Test
    fun paintingRecolorsOneBlockAndDropsUnusedColors() {
        val mesh = Mesh("dua", box(0f, 0f, 0f, 10f, 10f, 10f) + box(20f, 0f, 0f, 30f, 10f, 5f))
        val parts = MeshBlocks.parts(mesh)
        val base = ModelColor(0xFFD9DDE1.toInt(), "Warna dasar")
        val red = ModelColor(0xFFE02424.toInt(), "Merah")
        val one = com.filatune.k2.backend.slicer.ModelEdits.paint(mesh, parts.label, parts.label[12], red, base)!!
        assertEquals(listOf(base, red), one.colors!!.palette)
        assertEquals(1, one.colors!!.id(12))
        assertEquals(0, one.colors!!.id(0))
        // Bagian kedua juga merah: warna dasar tidak dipakai lagi → model satu warna.
        val all = com.filatune.k2.backend.slicer.ModelEdits.paint(one, parts.label, parts.label[0], red, base)!!
        assertNull(all.colors)
        assertTrue(all.tris === mesh.tris)
    }

    @Test
    fun flexiSkipsModelsTooNarrowOrThin() {
        val geo = Geo()
        val thin = geo.gf.createPolygon(
            arrayOf(Coordinate(0.0, 0.0), Coordinate(80.0, 0.0), Coordinate(80.0, 6.0), Coordinate(0.0, 6.0), Coordinate(0.0, 0.0)),
        )
        assertNull(FlexiCut.plan(geo, List(20) { thin }, DoubleArray(20) { 0.1 + 0.2 * it }, FlexiOptions(enabled = true)))
        val (layers, zs) = slab(geo)
        // Hanya 1 mm tebal: pin tidak bisa dikunci atas-bawah.
        assertNull(FlexiCut.plan(geo, layers.take(5), zs.copyOf(5), FlexiOptions(enabled = true)))
    }

    @Test
    fun slicerAppliesFlexiAndReportsJoints() {
        val values = (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values
        val mesh = Mesh("naga", box(0f, 0f, 0f, 80f, 16f, 6f)).placed(100.0, Orientation.NONE, 150.0, 150.0)
        val out = Files.createTempDirectory("flexi").toFile()
        val plain = Slicer(SliceSettings(values)).slice(mesh, out)
        val flexi = Slicer(SliceSettings(values, flexi = FlexiOptions(enabled = true, segments = 6))).slice(mesh, out)
        val note = flexi.warnings.firstOrNull { it.startsWith("Flexi:") }
        assertNotNull(flexi.warnings.toString(), note)
        assertTrue(note!!, note.contains("5 sendi"))
        assertTrue(plain.warnings.toString(), plain.warnings.none { it.startsWith("Flexi") })
        assertEquals(plain.stats.layers, flexi.stats.layers)
        // Dinding tambahan di sekeliling setiap ruas & engsel.
        assertTrue("${flexi.stats.printSeconds} vs ${plain.stats.printSeconds}", flexi.stats.printSeconds > plain.stats.printSeconds)
    }
}
