package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.GcodeWriter
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.PurgeOptions
import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.backend.slicer.ToolSpec
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dinding rapi: overhang yang melebar ke atas tanpa support dicetak dengan kecepatan bertingkat yang stabil,
 * dan nozzle tidak mengeluarkan lelehan saat berhenti/berpindah (wipe + retraksi seimbang).
 */
class WallQualityTest {
    private val out: File = Files.createTempDirectory("walls").toFile()
    private val profile: ProfileValues by lazy {
        (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values
    }

    /** Kerucut terbalik: jari-jari [r0] di bawah melebar ke [r1] di tinggi [h] (tanpa support). */
    private fun flare(r0: Float, r1: Float, h: Float, seg: Int = 120): Mesh {
        val t = ArrayList<Float>()
        fun add(vararg v: Float) = v.forEach { t.add(it) }
        for (k in 0 until seg) {
            val a0 = 2 * PI * k / seg; val a1 = 2 * PI * (k + 1) / seg
            val bx0 = (r0 * cos(a0)).toFloat(); val by0 = (r0 * sin(a0)).toFloat()
            val bx1 = (r0 * cos(a1)).toFloat(); val by1 = (r0 * sin(a1)).toFloat()
            val tx0 = (r1 * cos(a0)).toFloat(); val ty0 = (r1 * sin(a0)).toFloat()
            val tx1 = (r1 * cos(a1)).toFloat(); val ty1 = (r1 * sin(a1)).toFloat()
            add(bx0, by0, 0f, bx1, by1, 0f, tx1, ty1, h)
            add(bx0, by0, 0f, tx1, ty1, h, tx0, ty0, h)
            add(0f, 0f, h, tx0, ty0, h, tx1, ty1, h)
            add(0f, 0f, 0f, bx1, by1, 0f, bx0, by0, 0f)
        }
        return Mesh("flare", t.toFloatArray())
    }

    private fun slice(mesh: Mesh): String =
        Slicer(SliceSettings(profile, appVersion = "test")).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out).gcode.readText()

    /** Per layer: daftar (jenis, kecepatan mm/s) tiap blok ekstrusi berurutan. */
    private fun layers(g: String): List<List<Pair<String, Int>>> {
        val res = ArrayList<MutableList<Pair<String, Int>>>()
        var type = ""
        var f = 0
        var last: Pair<String, Int>? = null
        for (line in g.lineSequence()) {
            when {
                line.startsWith(";LAYER_CHANGE") -> { res.add(ArrayList()); last = null }
                line.startsWith(";TYPE:") -> type = line.removePrefix(";TYPE:")
                line.startsWith("G1 ") -> {
                    Regex(" F(\\d+)").find(line)?.let { f = it.groupValues[1].toInt() / 60 }
                    val extrudes = Regex(" E(\\d[\\d.]*)").containsMatchIn(line) && Regex(" [XY]").containsMatchIn(line)
                    if (extrudes && res.isNotEmpty()) {
                        val cur = type to f
                        if (cur != last) { res.last().add(cur); last = cur }
                    }
                }
                else -> if (!line.startsWith(";WIDTH")) Unit
            }
        }
        return res
    }

    @Test
    fun flaredWallsSlowDownByOverhangDegreeWithoutFlicker() {
        val h = profile.layerHeight
        val w = profile.widths.outerWall
        val o = profile.overhangSpeeds
        // 45°: tiap layer melebar 0,2 mm → ±48 % lebar garis menggantung (tingkat 25–50 %).
        val g45 = layers(slice(flare(10f, 20f, 10f)))
        // 60°: melebar 0,35 mm per layer → > 75 % menggantung.
        val g60 = layers(slice(flare(10f, (10 + 10 * tan(PI / 3)).toFloat(), 10f)))
        val q45 = h / w
        assertTrue("uji 45° ada di tingkat 25–50 % (q=$q45)", q45 in 0.25..0.5)
        for ((g, limit) in listOf(g45 to o.from25to50, g60 to o.from75to100)) {
            val mid = g.subList(g.size / 3, g.size * 2 / 3)
            for (layer in mid) {
                val outer = layer.filter { it.first == "Overhang wall" || it.first == "Outer wall" }
                assertTrue("dinding luar bertanda overhang: $layer", outer.isNotEmpty() && outer.all { it.first == "Overhang wall" })
                // Kecepatan rata sepanjang keliling (tidak naik-turun) dan sesuai tingkat gantungnya.
                assertEquals("satu kecepatan dinding luar per layer: $outer", 1, outer.map { it.second }.distinct().size)
                assertTrue("kecepatan ${outer[0].second} ≤ $limit", outer[0].second <= limit)
            }
        }
        // Dinding tegak: tidak ada overhang sama sekali.
        val straight = slice(SampleModels.cylinder(15f, 10f))
        assertTrue(!straight.contains(";TYPE:Overhang wall"))
    }

    @Test
    fun nozzleNeverOozesWhileStoppedOrTravellingToOuterWall() {
        val g = slice(SampleModels.bridge())
        val wipes = Regex("; WIPE_START\nG1 E-([\\d.]+) F\\d+\n((?:G1 X[\\d.]+ Y[\\d.]+ E-[\\d.]+(?: F\\d+)?\n)+); WIPE_END").findAll(g).toList()
        assertTrue("wipe while retracting dipakai", wipes.size > 20)
        for (m in wipes) {
            val before = m.groupValues[1].toDouble()
            val moves = m.groupValues[2].trim().lines()
            val during = moves.sumOf { Regex("E-([\\d.]+)").find(it)!!.groupValues[1].toDouble() }
            assertEquals("70 % retraksi sebelum wipe", profile.retractLength * GcodeWriter.RETRACT_BEFORE_WIPE, before, 0.002)
            assertEquals("retraksi total = panjang retraksi profil", profile.retractLength, before + during, 0.003)
        }
        assertNoOoze(g)
    }

    @Test
    fun filamentChangesNeverWaitOrOozeAndOldColourGoesIntoTheModel() {
        val mesh = SampleModels.twoColorCube()
        val plan = ToolPlan(listOf(0, 1), listOf(ToolSpec("1A", "#FFFFFF", "PLA"), ToolSpec("1B", "#E53935", "PLA")))
        for (purge in listOf(PurgeOptions(), PurgeOptions(tower = false), PurgeOptions(wipe = true))) {
            val r = Slicer(SliceSettings(profile, tools = plan, purge = purge, appVersion = "test")).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out)
            val g = r.gcode.readText()
            assertTrue(r.stats.toolChanges >= 1)
            assertNoOoze(g)
            // Awal cetak: tarik, tunggu suhu di atas saluran, lalu lap (urutan START_PRINT), apa pun pilihan lap.
            assertTrue(Regex("\nT\\d\nM83\nG1 E-[\\d.]+ F\\d+[^\n]*\nBOX_GO_TO_EXTRUDE_POS\nM109 S\\d+\nBOX_NOZZLE_CLEAN\n").containsMatchIn(g))
            // Ganti filamen: lap hanya bila dipilih; bawaan langsung lanjut.
            assertEquals(if (purge.wipe) r.stats.toolChanges else 0, Regex("BOX_NOZZLE_CLEAN").findAll(g.substringAfter(";LAYER_CHANGE")).count())
            // Sesudah ganti: yang pertama dicetak warna baru adalah bagian dalam model (infill, infill padat dalam,
            // dinding dalam) sebelum dinding luar; infill kubus 20 mm tidak cukup, jadi dinding dalam ikut dipakai.
            for (after in g.split(Regex("\nT\\d\n")).drop(2)) {
                val types = Regex(";TYPE:(.+)").findAll(after.substringBefore(";TYPE:Outer wall")).map { it.groupValues[1] }.toList()
                assertTrue("bagian dalam dulu: $types", types.isNotEmpty() && types.all { it in setOf("Sparse infill", "Internal solid infill", "Inner wall", "Prime tower") })
                assertTrue("dinding dalam menyerap sisa warna: $types", "Inner wall" in types)
            }
            // Saluran belakang: dengan prime tower hanya buangan minimum; tanpa tower ditambah kekurangan yang tidak muat.
            val m = Regex("flush_volumes_matrix\\s*=\\s*([^;]+)").find(g)!!.groupValues[1].trim().split(',').map { it.trim().toInt() }
            if (purge.tower) assertEquals(listOf(0, 1, 1, 0), m) else assertTrue("$m", m[1] >= 1 && m[2] >= 1)
        }
    }

    /**
     * Simulasi ekstruder sejak START_PRINT: nozzle selalu tertarik saat menunggu suhu (M109) dan saat travel ke awal
     * dinding luar > 1 mm; dorongan di tempat (tanpa gerak XY) hanya mengembalikan retraksi sebelumnya; setiap jalur
     * dicetak tanpa sisa retraksi. Makro `T` menukar filamen, jadi hitungan retraksi mulai dari nol sesudahnya.
     */
    private fun assertNoOoze(g: String) {
        var retracted = 0.0
        var x = 0.0; var y = 0.0
        var type = ""
        var travel = 0.0
        var travelRetracted = true
        var started = false
        var waits = 0
        for (line in g.lineSequence()) {
            if (line.startsWith("START_PRINT")) started = true
            if (!started) continue
            if (line.startsWith(";TYPE:")) type = line.removePrefix(";TYPE:")
            if (Regex("^T\\d+$").matches(line)) retracted = 0.0
            if (line.startsWith("M109")) {
                waits++
                assertTrue("menunggu suhu dalam keadaan tertarik: $line", retracted > 1e-6)
            }
            if (!line.startsWith("G1 ")) continue
            val nx = Regex(" X(-?[\\d.]+)").find(line)?.groupValues?.get(1)?.toDouble()
            val ny = Regex(" Y(-?[\\d.]+)").find(line)?.groupValues?.get(1)?.toDouble()
            val e = Regex(" E(-?[\\d.]+)").find(line)?.groupValues?.get(1)?.toDouble()
            val moves = nx != null || ny != null
            val d = if (moves) hypot((nx ?: x) - x, (ny ?: y) - y) else 0.0
            when {
                e == null && moves -> { travel += d; if (retracted <= 1e-9 && d > 1e-3) travelRetracted = false }
                e != null && e < 0 -> retracted += -e
                e != null && !moves -> {
                    assertTrue("dorongan di tempat $e tidak melebihi retraksi $retracted", e <= retracted + 1e-4)
                    retracted -= e
                }
                e != null && moves -> {
                    assertTrue("mencetak tanpa sisa retraksi ($retracted): $line", abs(retracted) < 1e-4)
                    if (travel > 1.0 && type == "Outer wall") assertTrue("travel ${"%.1f".format(travel)} mm ke dinding luar tanpa retraksi", travelRetracted)
                    travel = 0.0
                    travelRetracted = true
                }
            }
            if (nx != null) x = nx
            if (ny != null) y = ny
        }
        assertEquals("hanya satu kali menunggu suhu (awal cetak)", 1, waits)
    }
}
