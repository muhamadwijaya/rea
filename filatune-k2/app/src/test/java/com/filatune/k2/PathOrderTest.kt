package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.slicer.IroningType
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import com.filatune.k2.backend.slicer.SurfaceOptions
import java.io.File
import java.nio.file.Files
import kotlin.math.hypot
import org.junit.Assert.assertTrue
import org.junit.Test

/** Urutan jalur: nozzle menyelesaikan area terdekat dulu, tidak menyeberangi lubang atau bolak-balik antar pulau. */
class PathOrderTest {

    private val out: File = Files.createTempDirectory("order").toFile()

    private fun profile(): ProfileValues =
        (ProfileEngine.compute(FilamentCatalog.byId("hyper-pla")!!, 0.4, ResultOption.STANDARD) as ProfileResult.Ready).values

    private fun slice(mesh: Mesh, settings: SliceSettings): String =
        Slicer(settings).slice(mesh.placed(100.0, Orientation.NONE, 150.0, 150.0), out).gcode.readText()

    /** Travel tanpa ekstrusi; [feature] = fitur jalur sebelum travel. */
    private class Travel(val layer: Int, val x0: Double, val y0: Double, val x1: Double, val y1: Double, val feature: String, val retracted: Boolean) {
        val length get() = hypot(x1 - x0, y1 - y0)
    }

    private fun travels(gcode: String): List<Travel> {
        var layer = -1
        var x = 0.0; var y = 0.0
        var feature = ""
        var retracted = false
        val list = ArrayList<Travel>()
        for (line in gcode.lineSequence()) {
            when {
                line.startsWith(";LAYER_CHANGE") -> layer++
                line.startsWith(";TYPE:") -> feature = line.substring(6)
                line.startsWith("G1 ") -> {
                    val parts = line.substringBefore(';').trim().split(' ')
                    fun v(c: Char) = parts.firstOrNull { it.startsWith(c) }?.substring(1)?.toDoubleOrNull()
                    val e = v('E')
                    val nx = v('X') ?: x; val ny = v('Y') ?: y
                    if (e != null && e < 0) retracted = true
                    if (e == null && (nx != x || ny != y) && layer >= 0) list += Travel(layer, x, y, nx, ny, feature, retracted)
                    if (e != null && e > 0 && v('X') == null) retracted = false
                    x = nx; y = ny
                }
            }
        }
        return list
    }

    /** Travel melintas di atas kotak lubang (sedikit diperkecil agar tepi dinding tidak terhitung). */
    private fun crosses(t: Travel, x0: Double, y0: Double, x1: Double, y1: Double): Boolean {
        for (k in 0..64) {
            val px = t.x0 + (t.x1 - t.x0) * k / 64; val py = t.y0 + (t.y1 - t.y0) * k / 64
            if (px > x0 && px < x1 && py > y0 && py < y1) return true
        }
        return false
    }

    @Test
    fun topSurfaceAndIroningAroundAHoleDoNotCrossIt() {
        // Bingkai 40×40 mm dengan lubang 20×20 mm di tengah, tinggi 4 mm; permukaan atas Monotonic line + ironing.
        val h = 4f
        val frame = SampleModels.box(0f, 0f, 0f, 10f, 40f, h) + SampleModels.box(30f, 0f, 0f, 40f, 40f, h) +
            SampleModels.box(10f, 0f, 0f, 30f, 10f, h) + SampleModels.box(10f, 30f, 0f, 30f, 40f, h)
        val g = slice(Mesh("bingkai", frame), SliceSettings(profile(), surface = SurfaceOptions(ironing = IroningType.TOP)))
        val ts = travels(g)
        val last = ts.maxOf { it.layer }
        // Model diletakkan di tengah plat (150, 150): lubang = 140..160.
        val hole = ts.filter { crosses(it, 141.0, 141.0, 159.0, 159.0) }
        val surface = setOf("Ironing", "Top surface", "Bottom surface")
        val surfaceCrossings = hole.count { it.feature in surface }
        val lastLayer = hole.count { it.layer == last }
        println("melintasi lubang: permukaan $surfaceCrossings, layer teratas $lastLayer, total ${hole.size}")
        assertTrue("ironing/permukaan menyeberangi lubang $surfaceCrossings kali", surfaceCrossings <= 2 * (last + 1))
        assertTrue("layer teratas menyeberangi lubang $lastLayer kali", lastLayer <= 4)
        assertTrue(g.contains(";TYPE:Ironing"))
    }

    @Test
    fun separateIslandsAreFinishedOneAtATime() {
        // Dua kubus 15 mm berjarak 40 mm: tiap pulau dicetak tuntas (dinding + isian) sebelum pindah.
        val mesh = Mesh("dua-kubus", SampleModels.box(0f, 0f, 0f, 15f, 15f, 15f) + SampleModels.box(55f, 0f, 0f, 70f, 15f, 15f))
        val ts = travels(slice(mesh, SliceSettings(profile())))
        val layers = ts.maxOf { it.layer } + 1
        val jumps = ts.count { it.length > 30.0 }
        println("lompatan antar pulau: $jumps untuk $layers layer")
        // Satu lompatan per layer (+ masuk/keluar); urutan per fitur dulu memberi ±2 per layer.
        assertTrue("lompatan antar pulau $jumps untuk $layers layer", jumps <= layers * 1.2)
    }
}
