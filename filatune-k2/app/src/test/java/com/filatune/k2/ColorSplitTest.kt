package com.filatune.k2

import com.filatune.k2.backend.slicer.ColorSplit
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SplitJoint
import com.filatune.k2.backend.slicer.SplitOptions
import com.filatune.k2.backend.slicer.SplitResult
import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.backend.slicer.ToolSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorSplitTest {
    private val red = ModelColor(0xFFE53935.toInt(), "Merah")
    private val blue = ModelColor(0xFF1E88E5.toInt(), "Biru")
    private val two = ToolPlan(listOf(0, 1), listOf(ToolSpec("1A", "#E53935", "PLA"), ToolSpec("1B", "#1E88E5", "PLA")))

    private fun colored(tris: FloatArray, firstCount: Int) =
        Mesh("uji", tris, MeshColors(ByteArray(tris.size / 9) { if (it < firstCount) 0 else 1 }, listOf(red, blue)))

    private fun split(mesh: Mesh, o: SplitOptions = SplitOptions(enabled = true)): SplitResult =
        requireNotNull(ColorSplit.compute(mesh, two, o, layerHeight = 0.2, firstLayer = 0.2, lineWidth = 0.42))

    @Test
    fun stackedPartsGetVerticalPegsWithClearance() {
        val bottom = SampleModels.box(100f, 100f, 0f, 130f, 130f, 10f)
        val top = SampleModels.box(100f, 100f, 10f, 130f, 130f, 20f)
        val r = split(colored(bottom + top, 12))
        assertEquals(2, r.parts.size)
        assertTrue("ada pasak tegak", r.joints.isNotEmpty() && r.joints.none { it.side })
        assertTrue(r.joints.all { it.peg == 0 && it.socket == 1 })
        val lower = r.parts.first { it.tool == 0 }
        val upper = r.parts.first { it.tool == 1 }
        // Pasak menonjol dari bagian bawah ke atas bidang sambungan (z = 10), sedalam ±4 mm.
        assertTrue("puncak pasak ${lower.bounds[5]}", lower.bounds[5] in 13.5f..14.8f)
        assertTrue(lower.volume > 30.0 * 30 * 10)
        // Lubang di bagian atas sedikit lebih besar daripada pasak (celah per sisi).
        val pegVol = lower.volume - 30.0 * 30 * 10
        val holeVol = 30.0 * 30 * 10 - upper.volume
        assertTrue("lubang $holeVol > pasak $pegVol", holeVol > pegVol)
        assertEquals(1, r.pairs.size)
        assertTrue(r.pairs[0].pegs >= 2)
    }

    @Test
    fun sideBySidePartsGetDiamondKeys() {
        val left = SampleModels.box(100f, 100f, 0f, 120f, 130f, 20f)
        val right = SampleModels.box(120f, 100f, 0f, 140f, 130f, 20f)
        val r = split(colored(left + right, 12))
        assertEquals(2, r.parts.size)
        assertTrue("ada kunci samping", r.joints.isNotEmpty() && r.joints.all { it.side })
        val keyed = r.parts.first { it.pegs > 0 }
        val other = r.parts.first { it.sockets > 0 }
        assertTrue(keyed.tool != other.tool)
        // Kunci menonjol melewati bidang sambungan x = 120.
        if (keyed.tool == 0) assertTrue(keyed.bounds[3] > 121f) else assertTrue(keyed.bounds[0] < 119f)
    }

    @Test
    fun flatJointKeepsPartsExact() {
        val bottom = SampleModels.box(100f, 100f, 0f, 130f, 130f, 10f)
        val top = SampleModels.box(100f, 100f, 10f, 130f, 130f, 20f)
        val r = split(colored(bottom + top, 12), SplitOptions(enabled = true, joint = SplitJoint.FLAT))
        assertTrue(r.joints.isEmpty())
        assertEquals(1, r.pairs.size)
        // Tanpa pasak: volume total sama dengan model; bidang sambungan bisa bergeser paling banyak satu layer.
        assertTrue(abs(r.parts.sumOf { it.volume } - 18000.0) < 1.0)
        for (p in r.parts) assertTrue("volume ${p.volume}", abs(p.volume - 9000.0) <= 30.0 * 30 * 0.2 + 1)
    }

    @Test
    fun twoColourSampleSplitsIntoTwoPrintableParts() {
        val mesh = SampleModels.byId("two-color")!!.build().placed(100.0, com.filatune.k2.backend.slicer.Orientation.NONE, 175.0, 175.0)
        val r = split(mesh)
        assertEquals(2, r.parts.size)
        assertTrue(r.parts.all { it.tris.isNotEmpty() && it.tris.size % 9 == 0 })
        assertTrue(r.joints.isNotEmpty())
    }
}
