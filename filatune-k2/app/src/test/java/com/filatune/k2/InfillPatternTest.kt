package com.filatune.k2

import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.slicer.Geo
import com.filatune.k2.backend.slicer.Infill
import com.filatune.k2.backend.slicer.IroningPattern
import com.filatune.k2.backend.slicer.PatternSampler
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry

/** Mesin pola bersama: kepadatan, batas area, perubahan per layer, zona atap, dan sampel animasi. */
class InfillPatternTest {
    private val geo = Geo()

    private fun rect(x0: Double, y0: Double, x1: Double, y1: Double): Geometry = geo.gf.createPolygon(
        arrayOf(Coordinate(x0, y0), Coordinate(x1, y0), Coordinate(x1, y1), Coordinate(x0, y1), Coordinate(x0, y0)),
    )

    private fun length(lines: List<DoubleArray>) = lines.sumOf { l -> (1 until l.size / 2).sumOf { k -> hypot(l[2 * k] - l[2 * k - 2], l[2 * k + 1] - l[2 * k - 1]) } }

    private fun assertInside(p: Any, lines: List<DoubleArray>, x0: Double, y0: Double, x1: Double, y1: Double) {
        for (l in lines) for (k in 0 until l.size / 2) {
            val x = l[2 * k]; val y = l[2 * k + 1]
            assertTrue("$p titik ($x,$y) di luar area", x in x0 - 0.06..x1 + 0.06 && y in y0 - 0.06..y1 + 0.06)
        }
    }

    @Test
    fun everySparsePatternMatchesDensityInsideRegion() {
        val region = rect(100.0, 100.0, 140.0, 140.0)
        val w = 0.45
        for (density in listOf(0.15, 0.3)) {
            val expected = 1600.0 * density / w
            for (p in InfillPattern.sparsePatterns) {
                if (Infill.usesZone(p)) continue
                var total = 0.0
                val layers = 12
                for (i in 0 until layers) {
                    val z = 0.2 + i * 0.37
                    val lines = Infill.sparse(geo, p, region, i, z, w, density)
                    assertInside(p, lines, 100.0, 100.0, 140.0, 140.0)
                    total += length(lines)
                }
                val ratio = total / layers / expected
                val range = if (p == InfillPattern.LOCKED_ZAG) 1.0..1.8 else 0.85..1.2
                assertTrue("$p @${density}: rasio panjang garis $ratio", ratio in range)
            }
        }
    }

    @Test
    fun patterns3DChangeBetweenLayersAnd2DPatternsRepeat() {
        // Pola 3D berubah sepanjang satu periode (dibandingkan awal vs tengah periode sampel).
        for (p in InfillPattern.sparsePatterns.filter { it.threeD }) {
            val n = PatternSampler.steps(p, 20)
            val a = PatternSampler.layer(p, 20, 0)
            val b = PatternSampler.layer(p, 20, n / 2)
            val same = a.size == b.size && a.zip(b).all { (x, y) -> x.contentEquals(y) }
            assertTrue("$p harus berubah antar layer", !same)
        }
        // Pola 2D (Grid) identik di layer genap.
        val region = rect(0.0, 0.0, 30.0, 30.0)
        val g0 = Infill.sparse(geo, InfillPattern.GRID, region, 0, 0.3, 0.45, 0.2)
        val g2 = Infill.sparse(geo, InfillPattern.GRID, region, 2, 0.7, 0.45, 0.2)
        assertEquals(length(g0), length(g2), 1e-6)
    }

    @Test
    fun surfacePatternsCoverTheArea() {
        val region = rect(0.0, 0.0, 20.0, 20.0)
        val spacing = 0.42
        for (p in InfillPattern.surfacePatterns) {
            val lines = Infill.solid(geo, p, region, 45.0, spacing)
            assertInside(p, lines, 0.0, 0.0, 20.0, 20.0)
            val covered = length(lines) * spacing / 400.0
            assertTrue("$p menutup $covered dari luas", covered in 0.8..1.25)
        }
        // Monotonic & Monotonic line: garis berurutan dari satu sisi (y tidak pernah mundur) dan disambung di tepi
        // dinding seperti Creality Print, jadi satu area = satu jalur, tanpa ujung garis lepas di setiap baris.
        for (p in listOf(InfillPattern.MONOTONIC, InfillPattern.MONOTONIC_LINE)) {
            val mono = Infill.solid(geo, p, region, 0.0, spacing)
            assertTrue("$p ${mono.size} potongan", mono.size <= 2)
            val ys = mono.flatMap { l -> (1 until l.size step 2).map { l[it] } }
            assertTrue(ys.zipWithNext().all { (a, b) -> b >= a - 1e-6 })
        }
        // Ironing konsentris & rectilinear sama-sama menutup area dengan jarak rapat.
        for (ip in IroningPattern.entries) {
            val iron = Infill.ironing(geo, ip, region, 135.0, 0.1)
            assertTrue("$ip ${length(iron) * 0.1 / 400}", length(iron) * 0.1 / 400.0 in 0.8..1.2)
        }
    }

    @Test
    fun zigZagLinksFollowTheEdgeIntoCornersAndAroundConcaveCorners() {
        // Sambungan menyusuri tepi: di pojok kotak jalur ikut berbelok sampai titik pojok (pojok tidak terpotong).
        val square = Infill.solid(geo, InfillPattern.RECTILINEAR, rect(0.0, 0.0, 20.0, 20.0), 45.0, 0.42)
        val points = square.flatMap { l -> (0 until l.size / 2).map { l[2 * it] to l[2 * it + 1] } }
        for ((cx, cy) in listOf(0.0 to 0.0, 20.0 to 20.0)) {
            assertTrue("pojok ($cx, $cy) dilewati", points.any { (x, y) -> hypot(x - cx, y - cy) < 1e-6 })
        }
        // Bentuk L (sudut cekung): garis tetap tersambung lewat tepi, tidak putus menjadi banyak potongan.
        val l = geo.gf.createPolygon(
            arrayOf(
                Coordinate(0.0, 0.0), Coordinate(20.0, 0.0), Coordinate(20.0, 8.0), Coordinate(8.0, 8.0),
                Coordinate(8.0, 20.0), Coordinate(0.0, 20.0), Coordinate(0.0, 0.0),
            ),
        )
        for (p in listOf(InfillPattern.RECTILINEAR, InfillPattern.MONOTONIC)) {
            val lines = Infill.solid(geo, p, l, 0.0, 0.42)
            assertTrue("$p bentuk L: ${lines.size} potongan", lines.size <= 3)
            assertInside(p, lines, 0.0, 0.0, 20.0, 20.0)
        }
    }

    @Test
    fun zonesFormConeUnderTopSurface() {
        // Kolom 20×20 mm setinggi 40 layer dengan atap penuh: zona menyempit 45° ke bawah.
        val slices = List(40) { rect(0.0, 0.0, 20.0, 20.0) }
        val zones = Infill.Zones(geo).build(slices, DoubleArray(40) { 0.2 })
        assertTrue(zones[38].area > 390)
        assertTrue(zones[30].area < zones[38].area && zones[30].area > 0)
        assertTrue(zones[0].area < zones[30].area)
        val lightning = Infill.sparse(geo, InfillPattern.LIGHTNING, slices[30], 30, 6.2, 0.45, 0.2, zones[30])
        assertTrue(lightning.isNotEmpty())
        val env = zones[30].envelopeInternal
        assertInside("lightning", lightning, env.minX, env.minY, env.maxX, env.maxY)
        assertTrue(Infill.sparse(geo, InfillPattern.LIGHTNING, slices[30], 30, 6.2, 0.45, 0.2, null).isEmpty())
    }

    @Test
    fun samplerGivesEveryPatternAnimatedLayers() {
        for (p in InfillPattern.entries) {
            val density = if (p.sparse) 20 else 100
            val n = PatternSampler.steps(p, density)
            assertTrue("$p langkah $n", n in 1..48)
            if (p.threeD) assertTrue("$p perlu beberapa layer contoh", n >= 4)
            for (k in listOf(0, n / 2, n - 1)) {
                val lines = PatternSampler.layer(p, density, k)
                assertInside(p, lines, 0.0, 0.0, PatternSampler.SIZE, PatternSampler.SIZE)
                if (p != InfillPattern.LIGHTNING && p != InfillPattern.SUPPORT_CUBIC) assertTrue("$p layer $k kosong", lines.isNotEmpty())
            }
        }
        assertTrue(PatternSampler.layer(InfillPattern.LIGHTNING, 20, PatternSampler.steps(InfillPattern.LIGHTNING, 20) - 1).isNotEmpty())
    }
}
