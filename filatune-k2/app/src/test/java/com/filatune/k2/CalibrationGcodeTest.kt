package com.filatune.k2

import com.filatune.k2.backend.calibration.Calibration
import com.filatune.k2.backend.calibration.CalibrationRange
import com.filatune.k2.backend.calibration.CalibrationTest
import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import java.io.File
import java.nio.file.Files
import kotlin.math.hypot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G-code uji kalibrasi: nilai yang diuji benar-benar berubah di tempat yang dijanjikan tabel. */
class CalibrationGcodeTest {
    private val dir: File = Files.createTempDirectory("calib").toFile()
    private val v: ProfileValues =
        (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun gen(t: CalibrationTest, r: CalibrationRange = Calibration.defaults(t, v)) =
        Calibration.generate(t, r, v, dir, "test").also { assertEquals(r.count, it.bands.size) }

    /** Baris isi G-code (setelah header & purge, mulai layer pertama). */
    private fun lines(f: File) = f.readLines().dropWhile { !it.startsWith(";LAYER_CHANGE") }

    /** Nilai perintah [prefix] berurutan, beserta Z layer saat itu. */
    private fun values(f: File, prefix: String): List<Pair<Double, Double>> {
        var z = 0.0
        val out = ArrayList<Pair<Double, Double>>()
        for (l in lines(f)) {
            if (l.startsWith(";Z:")) z = l.substring(3).toDouble()
            if (l.startsWith(prefix)) out += z to l.removePrefix(prefix).substringBefore(' ').toDouble()
        }
        return out
    }

    @Test
    fun temperatureTowerStepsDownPerBlock() {
        val p = gen(CalibrationTest.TEMPERATURE, CalibrationRange(230.0, 210.0, 5.0))
        val g = p.result.gcode.readText()
        assertTrue(g.contains("START_PRINT EXTRUDER_TEMP=230"))
        val temps = values(p.result.gcode, "M104 S").filter { it.second > 0 }
        assertEquals(listOf(225.0, 220.0, 215.0, 210.0), temps.map { it.second })
        // Suhu berganti di awal blok 10 mm berikutnya.
        assertEquals(listOf(10.2, 20.2, 30.2, 40.2), temps.map { Math.round(it.first * 10) / 10.0 })
        assertTrue(p.result.stats.maxZ > 49.9)
    }

    @Test
    fun paTowerRaisesAdvanceEveryMillimetre() {
        val r = CalibrationRange(0.0, 0.04, 0.002)
        val p = gen(CalibrationTest.PA_TOWER, r)
        val pa = values(p.result.gcode, "SET_PRESSURE_ADVANCE ADVANCE=")
        assertEquals(r.count, pa.size)
        assertEquals(0.0, pa.first().second, 1e-9)
        assertEquals(0.04, pa.last().second, 1e-9)
        // Nilai ke-k mulai di tinggi 1 + k mm.
        pa.forEachIndexed { k, (z, value) ->
            assertEquals(r.value(k), value, 1e-9)
            if (k > 0) assertTrue("PA $value di Z $z", z > 1.0 + k - 1e-6 && z <= 1.0 + k + 0.25)
        }
    }

    @Test
    fun paLineUsesOneAdvancePerLineAndTwoSpeeds() {
        val r = CalibrationRange(0.0, 0.05, 0.005)
        val p = gen(CalibrationTest.PA_LINE, r)
        val pa = values(p.result.gcode, "SET_PRESSURE_ADVANCE ADVANCE=").map { it.second }.distinct()
        assertEquals((0 until r.count).map { r.value(it) }, pa)
        val feeds = lines(p.result.gcode).filter { it.startsWith("G1 X") && " E" in it && " F" in it }
            .map { it.substringAfter(" F").toInt() }.toSet()
        assertTrue("kecepatan lambat & cepat: $feeds", feeds.size >= 2 && feeds.max() >= 3 * feeds.min())
        assertEquals(1, p.result.stats.layers)
    }

    @Test
    fun retractionGrowsWithPillarHeight() {
        val r = CalibrationRange(0.2, 1.0, 0.2)
        val p = gen(CalibrationTest.RETRACTION, r)
        val ret = values(p.result.gcode, "G1 E-").filter { it.first > 0.8 + 1e-6 }
        val byBand = ret.groupBy { kotlin.math.floor(it.first - 0.8 - 1e-6).toInt() }.mapValues { e -> e.value.map { it.second }.distinct() }
        for (k in 0 until r.count) assertEquals("retraksi pita $k", listOf(r.value(k)), byBand[k])
    }

    @Test
    fun maxFlowSpeedsRiseWithHeight() {
        val r = CalibrationRange(8.0, 12.0, 1.0)
        val p = gen(CalibrationTest.MAX_FLOW, r)
        var z = 0.0
        val feedByBand = HashMap<Int, MutableSet<Int>>()
        for (l in lines(p.result.gcode)) {
            if (l.startsWith(";Z:")) z = l.substring(3).toDouble()
            if (z > 1.2 && l.startsWith("G1 X") && " E" in l && " F" in l) {
                feedByBand.getOrPut(kotlin.math.floor(z - 1.0 - 1e-6).toInt()) { HashSet() } += l.substringAfter(" F").toInt()
            }
        }
        val lw = v.widths.outerWall; val h = v.layerHeight
        for (k in 0 until r.count) {
            val expect = r.value(k) / (lw * h * v.flowRatio) * 60
            assertEquals("pita $k", expect, feedByBand[k]!!.single().toDouble(), 1.0)
        }
    }

    @Test
    fun flowPatchesExtrudeDifferentAmounts() {
        val p = gen(CalibrationTest.FLOW_COARSE)
        // E per mm di petak pertama (−20%) vs terakhir (+20%) pada layer atas yang sama.
        var z = 0.0
        var x = 0.0; var y = 0.0
        val perMm = HashMap<Int, Pair<Double, Double>>()
        for (l in lines(p.result.gcode)) {
            if (l.startsWith(";Z:")) z = l.substring(3).toDouble()
            if (!l.startsWith("G1 X") || " Y" !in l) continue
            val nx = l.substringAfter("X").substringBefore(' ').toDouble()
            val ny = l.substringAfter("Y").substringBefore(' ').toDouble()
            if (" E" in l && z > 2.0) {
                val e = l.substringAfter(" E").substringBefore(' ').toDouble()
                val len = hypot(nx - x, ny - y)
                val k = if (nx < 120 && ny < 120) 0 else if (nx > 180 && ny > 180) 8 else -1
                if (k >= 0 && len > 2) perMm[k] = (perMm[k]?.first ?: 0.0) + e to (perMm[k]?.second ?: 0.0) + len
            }
            x = nx; y = ny
        }
        val low = perMm[0]!!.let { it.first / it.second }
        val high = perMm[8]!!.let { it.first / it.second }
        assertEquals(0.8 / 1.2, low / high, 0.03)
    }

    @Test
    fun vfaTowerStepsSpeedPerBlock() {
        val r = CalibrationRange(40.0, 100.0, 20.0)
        val p = gen(CalibrationTest.VFA, r)
        val feeds = lines(p.result.gcode).filter { it.startsWith("G1 X") && " E" in it && " F" in it }.map { it.substringAfter(" F").toInt() / 60 }.toSet()
        for (k in 0 until r.count) assertTrue("kecepatan ${r.value(k)} ada: $feeds", r.value(k).toInt() in feeds)
    }

    @Test
    fun rangesAreValidated() {
        assertNull(Calibration.validate(CalibrationTest.TEMPERATURE, Calibration.defaults(CalibrationTest.TEMPERATURE, v)))
        assertNotNull(Calibration.validate(CalibrationTest.PA_TOWER, CalibrationRange(0.0, 0.3, 0.001)))
        assertNotNull(Calibration.validate(CalibrationTest.FLOW_COARSE, CalibrationRange(5.0, 5.0, 1.0)))
        for (t in CalibrationTest.entries) assertNull(t.name, Calibration.validate(t, Calibration.defaults(t, v)))
    }
}
