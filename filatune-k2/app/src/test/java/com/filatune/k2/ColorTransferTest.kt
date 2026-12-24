package com.filatune.k2

import com.filatune.k2.backend.slicer.ColorTransfer
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.SampleModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Warna model dipulihkan setelah diedit di Desain 3D (STL tanpa warna). */
class ColorTransferTest {
    private val source: Mesh = SampleModels.byId("two-color")!!.build()

    /** Salinan tanpa warna, digeser & (opsional) diputar Z-up → Y-up seperti editor web. */
    private fun edited(dx: Float, dy: Float, dz: Float, yUp: Boolean, extra: FloatArray = FloatArray(0)): Mesh {
        val t = source.tris.copyOf()
        for (k in 0 until t.size / 3) {
            val x = t[3 * k]; val y = t[3 * k + 1]; val z = t[3 * k + 2]
            if (yUp) { t[3 * k] = x + dx; t[3 * k + 1] = z + dy; t[3 * k + 2] = -y + dz } else { t[3 * k] = x + dx; t[3 * k + 1] = y + dy; t[3 * k + 2] = z + dz }
        }
        return Mesh("edit.stl", t + extra)
    }

    private fun agreement(a: Mesh, b: Mesh): Double {
        val n = source.tris.size / 9
        var same = 0
        for (i in 0 until n) if (a.colors!!.id(i) == b.colors!!.id(i)) same++
        return same.toDouble() / n
    }

    @Test
    fun coloursSurviveAShiftedExport() {
        assertNotNull(source.colors)
        val back = ColorTransfer.transfer(source, edited(40f, -25f, 0f, yUp = false))!!
        assertEquals(source.colors!!.palette, back.colors!!.palette)
        assertTrue("cocok ${agreement(source, back)}", agreement(source, back) > 0.98)
    }

    @Test
    fun coloursSurviveAYUpExportWithAddedGeometry() {
        // Pengguna menambah kotak baru di samping: bentuk lama tetap berwarna sama.
        val box = SampleModels.box(60f, 0f, 0f, 70f, 10f, 10f)
        val back = ColorTransfer.transfer(source, edited(5f, 3f, -7f, yUp = true, extra = box))!!
        assertTrue("cocok ${agreement(source, back)}", agreement(source, back) > 0.97)
        assertEquals(back.tris.size / 9, back.colors!!.ids.size)
    }

    @Test
    fun anUnrelatedShapeIsNotRecoloured() {
        val other = Mesh("lain.stl", SampleModels.box(0f, 0f, 0f, 120f, 4f, 60f))
        assertNull(ColorTransfer.transfer(source, other))
    }
}
