package com.filatune.k2

import com.filatune.k2.backend.slicer.FlexiCheck
import com.filatune.k2.backend.slicer.FlexiCodec
import com.filatune.k2.backend.slicer.FlexiCut
import com.filatune.k2.backend.slicer.FlexiJoint
import com.filatune.k2.backend.slicer.FlexiLayout
import com.filatune.k2.backend.slicer.FlexiMotion
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPreset
import com.filatune.k2.backend.slicer.FlexiPrintMode
import com.filatune.k2.backend.slicer.FlexiSurface
import com.filatune.k2.backend.slicer.FlexiTile
import com.filatune.k2.backend.slicer.Geo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.Polygon
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FlexiGeneratorTest {
    private val geo = Geo()

    private fun rect(x0: Double, y0: Double, x1: Double, y1: Double): Polygon = geo.gf.createPolygon(
        arrayOf(Coordinate(x0, y0), Coordinate(x1, y0), Coordinate(x1, y1), Coordinate(x0, y1), Coordinate(x0, y0)),
    )

    private fun disk(cx: Double, cy: Double, r: Double): Polygon =
        geo.gf.createPolygon(Array(97) { i -> val a = 2 * PI * (i % 96) / 96; Coordinate(cx + r * cos(a), cy + r * sin(a)) })

    private fun prism(shape: Geometry, height: Double): Pair<List<Geometry>, DoubleArray> {
        val count = (height / 0.2).toInt()
        return List(count) { shape } to DoubleArray(count) { 0.1 + 0.2 * it }
    }

    private fun parts(g: Geometry): List<Polygon> = geo.polygons(g)

    private fun plan(layers: List<Geometry>, zs: DoubleArray, o: FlexiOptions): FlexiCut {
        val cut = FlexiCut.plan(geo, layers, zs, o.copy(enabled = true))
        assertNotNull("${o.layout}/${o.joint}: tidak ada rencana", cut)
        return cut!!
    }

    private fun assertSeparated(label: String, ps: List<Polygon>, min: Double) {
        for (i in ps.indices) for (j in i + 1 until ps.size) {
            val d = ps[i].distance(ps[j])
            assertTrue("$label: bagian $i & $j hanya berjarak $d", d >= min - 1e-6)
        }
    }

    @Test
    fun chainJointsKeepSegmentsSeparateAtEveryHeight() {
        val (layers, zs) = prism(rect(100.0, 140.0, 200.0, 160.0), 6.0)
        for (joint in listOf(FlexiJoint.PIN, FlexiJoint.BALL, FlexiJoint.SLIDE, FlexiJoint.RATCHET, FlexiJoint.SNAP, FlexiJoint.HINGE, FlexiJoint.UNIVERSAL)) {
            val o = FlexiOptions(layout = FlexiLayout.CHAIN, joint = joint, segments = 5, clearance = joint.clearance).normalized()
            val cut = plan(layers, zs, o)
            assertEquals("$joint sendi", 4, cut.jointCount)
            for (i in listOf(2, zs.size / 2, zs.size - 3)) {
                val ps = parts(cut.apply(i))
                assertEquals("$joint layer $i", 5, ps.size)
                assertSeparated("$joint layer $i", ps, 0.15)
            }
            assertTrue("$joint: ${cut.checks}", cut.checks.none { it.level == FlexiCheck.Level.FAIL })
        }
    }

    @Test
    fun ballSocketHoldsTheBallAboveAndBelow() {
        val (layers, zs) = prism(rect(100.0, 140.0, 200.0, 162.0), 8.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.CHAIN, joint = FlexiJoint.BALL, segments = 3, clearance = 0.35))
        val mid = parts(cut.apply(zs.size / 2))
        val top = parts(cut.apply(zs.size - 1))
        // Bola (milik ruas A) di tengah lebih lebar dari bukaan soket di layer teratas: tidak bisa keluar ke atas.
        fun owner(p: Polygon) = mid.indices.maxBy { mid[it].intersection(p).area }
        var held = 0
        for (pt in top) { val o = owner(pt); if (mid.indices.any { it != o && mid[it].intersection(pt).area > 0.3 }) held++ }
        assertTrue("hanya $held soket menahan", held >= 2)
    }

    @Test
    fun livingHingeKeepsAThinWebAtTheBottom() {
        val (layers, zs) = prism(rect(100.0, 140.0, 200.0, 160.0), 5.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.CHAIN, joint = FlexiJoint.LIVING, motion = FlexiMotion.FOLD, segments = 4))
        assertEquals(1, parts(cut.apply(0)).size)
        assertEquals(4, parts(cut.apply(zs.size / 2)).size)
    }

    @Test
    fun gridTilesGetAJointOnEverySharedSide() {
        val (layers, zs) = prism(rect(100.0, 100.0, 180.0, 160.0), 5.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.GRID, tile = FlexiTile.SQUARE, joint = FlexiJoint.PIN, segments = 4, density = 3))
        assertEquals(17, cut.jointCount)
        val ps = parts(cut.apply(zs.size / 2))
        assertEquals(12, ps.size)
        assertSeparated("kisi", ps, 0.15)
        for (tile in FlexiTile.entries) {
            val c = plan(layers, zs, FlexiOptions(layout = FlexiLayout.GRID, tile = tile, joint = FlexiJoint.PIN, segments = 4, density = 3))
            assertTrue("$tile: ${c.jointCount}", c.jointCount >= 3)
            assertTrue("$tile bagian", parts(c.apply(zs.size / 2)).size >= 4)
        }
    }

    @Test
    fun radialPetalsFoldOnHingesAroundTheHub() {
        val (layers, zs) = prism(disk(150.0, 150.0, 45.0), 6.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.RADIAL, joint = FlexiJoint.HINGE, segments = 1, density = 6))
        assertEquals(6, cut.jointCount)
        assertEquals(7, parts(cut.apply(zs.size / 2)).size)
        val living = plan(layers, zs, FlexiOptions(layout = FlexiLayout.RADIAL, joint = FlexiJoint.LIVING, segments = 1, density = 6))
        assertEquals(1, parts(living.apply(0)).size)
    }

    @Test
    fun concentricRingsAreCaptiveButSeparate() {
        val (layers, zs) = prism(disk(150.0, 150.0, 30.0), 12.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.RINGS, joint = FlexiJoint.RING, segments = 3))
        assertEquals(2, cut.jointCount)
        val mid = parts(cut.apply(zs.size / 2))
        val low = parts(cut.apply(3))
        assertEquals(3, mid.size)
        assertEquals(3, low.size)
        // Rusuk cincin dalam di tengah tinggi menutupi cincin luar di bawahnya: tidak bisa lepas ke atas/bawah.
        val innerMid = mid.minBy { it.envelopeInternal.width }
        val innerLow = low.minBy { it.envelopeInternal.width }
        assertTrue(innerMid.area > innerLow.area + 1.0)
    }

    @Test
    fun sphereBandsTwistAroundALockedCore() {
        val r = 25.0
        val zs = DoubleArray(250) { 0.1 + 0.2 * it }
        val layers = zs.map { z -> val rr = sqrt((r * r - (z - r) * (z - r)).coerceAtLeast(0.0)); if (rr < 0.5) geo.empty else disk(150.0, 150.0, rr) }
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.BANDS, joint = FlexiJoint.RING, segments = 4))
        assertEquals(3, cut.jointCount)
        assertTrue(parts(cut.apply(125)).size >= 2)
        assertTrue(cut.checks.toString(), cut.checks.none { it.level == FlexiCheck.Level.FAIL })
        val spiral = plan(layers, zs, FlexiOptions(layout = FlexiLayout.SPIRAL, joint = FlexiJoint.LIVING, segments = 5, density = 1))
        val eq = spiral.apply(125)
        assertTrue(eq.area < layers[125].area - 20)
    }

    @Test
    fun surfacePatternOnlyCutsNearTheSurface() {
        val (layers, zs) = prism(rect(100.0, 140.0, 200.0, 160.0), 6.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 3, surface = FlexiSurface.SCALE, surfaceDepth = 0.6))
        val plain = plan(layers, zs, FlexiOptions(layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 3))
        val top = zs.size - 1
        assertTrue(cut.apply(top).area < plain.apply(top).area - 5)
        // Di tengah tinggi hanya dinding samping yang beralur (sedikit).
        val mid = zs.size / 2
        assertTrue(plain.apply(mid).area - cut.apply(mid).area < 20)
    }

    @Test
    fun multiPartSpreadsPartsApartOnThePlate() {
        val (layers, zs) = prism(rect(100.0, 140.0, 200.0, 160.0), 6.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 4, printMode = FlexiPrintMode.MULTI_PART))
        val ps = parts(cut.apply(zs.size / 2))
        assertEquals(4, ps.size)
        assertTrue(cut.joints.all { it.joint == FlexiJoint.SNAP })
        assertSeparated("rakit", ps, 2.0)
        val env = geo.gf.buildGeometry(ps).envelopeInternal
        assertTrue(env.width > 110)
    }

    @Test
    fun calibrationCouponStepsTheClearance() {
        val (layers, zs) = prism(rect(100.0, 140.0, 220.0, 158.0), 6.0)
        val cut = plan(layers, zs, FlexiOptions(layout = FlexiLayout.CHAIN, joint = FlexiJoint.PIN, segments = 7, calibration = true))
        val cs = cut.joints.map { it.clearance }
        assertEquals(listOf(0.20, 0.25, 0.30, 0.35, 0.40, 0.45), cs.map { Math.round(it * 100) / 100.0 })
    }

    @Test
    fun everyPresetIsConsistentAndCodecRoundTrips() {
        assertEquals(80, FlexiPreset.entries.size)
        for (p in FlexiPreset.entries) {
            val o = FlexiOptions(enabled = true).withPreset(p)
            assertEquals(p.layout, o.layout)
            assertEquals(p.joint, o.joint)
            assertEquals(o, FlexiCodec.decode(FlexiCodec.encode(o)))
        }
        // Data 2.3.x: "pattern" CHEVRON dibaca sebagai bentuk potong.
        val old = FlexiCodec.decode(JSONObject("""{"enabled":true,"segments":9,"pattern":"CHEVRON","axis":"X","clearance":0.4,"flexAngle":50}"""))
        assertEquals(FlexiLayout.CHAIN, old.layout)
        assertEquals(9, old.segments)
        assertEquals(com.filatune.k2.backend.slicer.FlexiCutShape.CHEVRON, old.cut)
        assertEquals(0.4, old.clearance, 1e-9)
    }
}
