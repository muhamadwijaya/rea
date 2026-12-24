package com.filatune.k2

import com.filatune.k2.backend.slicer.Axis
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.ui.viewer.Mat4
import com.filatune.k2.ui.viewer.MeshPlacement
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Putar X/Y/Z, rebahkan otomatis & balik: slicer dan viewer harus menempatkan model sama persis. */
class OrientationTest {
    private val plate = Mesh("pelat", SampleModels.box(0f, 0f, 0f, 40f, 30f, 4f))

    private fun signedVolume(m: Mesh): Double {
        val t = m.tris
        var v = 0.0
        var o = 0
        while (o < t.size) {
            val ax = t[o].toDouble(); val ay = t[o + 1].toDouble(); val az = t[o + 2].toDouble()
            val bx = t[o + 3].toDouble(); val by = t[o + 4].toDouble(); val bz = t[o + 5].toDouble()
            val cx = t[o + 6].toDouble(); val cy = t[o + 7].toDouble(); val cz = t[o + 8].toDouble()
            v += (ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx)) / 6
            o += 9
        }
        return v
    }

    private fun assertMatrix(expected: DoubleArray, actual: DoubleArray, tol: Double = 1e-3) {
        for (i in 0..8) assertEquals("elemen $i", expected[i], actual[i], tol)
    }

    @Test
    fun axisButtonsAddToTheShownAngle() {
        var o = Orientation.NONE
        o = o.rotated(Axis.X, 90.0).rotated(Axis.X, 90.0).rotated(Axis.X, 90.0)
        assertEquals(-90.0, o.x, 0.0) // 270° ditampilkan sebagai −90°
        o = o.rotated(Axis.Z, -15.0)
        assertEquals(-15.0, o.z, 0.0)
        assertEquals(180.0, Orientation.norm(-180.0), 0.0)
        assertEquals(0.0, Orientation.norm(-360.0), 0.0)
    }

    @Test
    fun anglesRoundTripThroughMatrix() {
        val r = java.util.Random(7)
        repeat(200) {
            val o = Orientation(r.nextDouble() * 360 - 180, r.nextDouble() * 360 - 180, r.nextDouble() * 360 - 180)
            assertMatrix(o.matrix, Orientation.fromMatrix(o.matrix).matrix)
        }
        // Gimbal lock (Y = ±90°).
        listOf(Orientation(30.0, 90.0, 0.0), Orientation(-40.0, -90.0, 25.0)).forEach {
            assertMatrix(it.matrix, Orientation.fromMatrix(it.matrix).matrix)
        }
    }

    @Test
    fun flipTurnsTheModelUpsideDownOnThePlate() {
        listOf(Orientation.NONE, Orientation(0.0, 0.0, 45.0), Orientation(20.0, -35.0, 110.0)).forEach { o ->
            val f = o.flipped()
            val rx180 = Orientation.matrixOf(180.0, 0.0, 0.0)
            val expected = DoubleArray(9)
            for (i in 0..2) for (k in 0..2) expected[i * 3 + k] = (0..2).sumOf { rx180[i * 3 + it] * o.matrix[it * 3 + k] }
            assertMatrix(expected, f.matrix)
            // Atas jadi bawah: tinggi sama, tetap menempel di plat.
            val m = SampleModels.bridge()
            val a = m.placed(100.0, o, 150.0, 150.0).bounds
            val b = m.placed(100.0, f, 150.0, 150.0).bounds
            assertEquals(a.sizeZ, b.sizeZ, 1e-3)
            assertEquals(0.0, b.minZ, 1e-4)
        }
        assertMatrix(Orientation.NONE.matrix, Orientation.NONE.flipped().flipped().matrix)
    }

    @Test
    fun layFlatPutsTheLargestFaceOnThePlate() {
        // Pelat 40×30×4 diberdirikan / dimiringkan sembarang: rebahkan otomatis harus kembali ke tebal 4 mm.
        listOf(Orientation(90.0, 0.0, 0.0), Orientation(0.0, -90.0, 0.0), Orientation(37.0, -20.0, 64.0), Orientation(180.0, 0.0, 0.0)).forEach { tilt ->
            val tilted = plate.placed(100.0, tilt, 0.0, 0.0)
            val o = Orientation.layFlat(tilted, keepZ = 30.0)
            assertEquals("putaran Z dipertahankan", 30.0, o.z, 1e-9)
            val b = tilted.placed(100.0, o, 150.0, 150.0).bounds
            assertEquals("tebal setelah direbahkan ($tilt → $o)", 4.0, b.sizeZ, 0.02)
        }
        // Jembatan: alas dua pilar (2 × 10×20 mm²) kalah luas dari atas dek (60×20 mm²) → dibalik, dek di plat.
        val bridge = SampleModels.bridge()
        val o = Orientation.layFlat(bridge)
        val laid = bridge.placed(100.0, o, 150.0, 150.0)
        assertEquals(24.0, laid.bounds.sizeZ, 0.02)
        // Dek (setebal 4 mm) kini di bawah: titik-titik dek ada di Z 0..4.
        val zs = laid.tris.filterIndexed { i, _ -> i % 3 == 2 }
        assertTrue(zs.count { it < 4.01f } >= 8)
        assertEquals(-1.0, o.matrix[8], 1e-6) // sumbu Z model menunjuk ke bawah
    }

    @Test
    fun rotationKeepsOutwardNormals() {
        val cube = SampleModels.cube()
        val v0 = signedVolume(cube)
        assertEquals(8000.0, v0, 1e-3)
        listOf(Orientation(90.0, 0.0, 0.0), Orientation(33.0, 71.0, -140.0), Orientation.NONE.flipped()).forEach {
            assertEquals(v0, signedVolume(cube.placed(100.0, it, 150.0, 150.0)), 0.05)
        }
    }

    @Test
    fun viewerPlacementMatchesTheSlicedMesh() {
        val mesh = SampleModels.bridge()
        listOf(Orientation.NONE, Orientation(30.0, -50.0, 120.0), Orientation(0.0, 90.0, 0.0), Orientation.layFlat(mesh)).forEach { o ->
            val sliced = mesh.placed(150.0, o, 150.0, 150.0)
            val p = MeshPlacement.of(mesh.bounds, mesh.orientedBounds(o), o, 1.5, 150.0, 150.0)
            val b = mesh.bounds
            val c0x = ((b.minX + b.maxX) / 2).toFloat(); val c0y = ((b.minY + b.maxY) / 2).toFloat(); val c0z = b.minZ.toFloat()
            val w = FloatArray(4)
            var i = 0
            while (i < mesh.tris.size) {
                // Koordinat lokal viewer = mesh asli dengan pusat XY di 0 dan Z minimum di 0.
                Mat4.transform(p.transform, mesh.tris[i] - c0x, mesh.tris[i + 1] - c0y, mesh.tris[i + 2] - c0z, w)
                for (k in 0..2) assertTrue("vertex ${i / 3} sumbu $k ($o): ${w[k]} vs ${sliced.tris[i + k]}", abs(w[k] - sliced.tris[i + k]) < 1e-3)
                i += 3
            }
            val sb = sliced.bounds
            assertEquals(0.0, sb.minZ, 1e-4)
            assertEquals(150.0, (sb.minX + sb.maxX) / 2, 1e-3)
            assertEquals(150.0, (sb.minY + sb.maxY) / 2, 1e-3)
        }
    }
}
