package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.engine.ProfileSheet
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.Severity
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.backend.slicer.Orientation
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Suhu yang diatur pengguna di atas preset filamen. */
class TemperatureOverrideTest {
    private val pla = FilamentCatalog.byId("hyper-pla")!!

    private fun ready(o: TempOverride, option: ResultOption = ResultOption.STANDARD): ProfileResult.Ready =
        ProfileEngine.compute(pla, 0.4, option, o) as ProfileResult.Ready

    private val preset: ProfileValues get() = ready(TempOverride.NONE).values

    @Test
    fun presetIsUnchangedWithoutOverride() {
        val v = preset
        assertFalse(v.customTemps)
        assertEquals(v.presetTemps, v.temps)
        assertTrue(ready(TempOverride.NONE).advice.none { it.text.startsWith("Suhu kustom") })
    }

    @Test
    fun mainTemperatureShiftsFirstLayerByThePresetGap() {
        val p = preset.presetTemps
        val r = ready(TempOverride(nozzle = 212, bed = 58))
        val v = r.values
        assertEquals(212, v.nozzleTemp)
        assertEquals(212 + (p.nozzleFirst - p.nozzle), v.nozzleTempFirstLayer)
        assertEquals(58, v.bedTemp)
        assertEquals(58 + (p.bedFirst - p.bed), v.bedTempFirstLayer)
        assertEquals(p.chamber, v.chamberTemp)
        assertEquals("preset tetap tersimpan", p, v.presetTemps)
        assertTrue(v.customTemps)
        assertTrue(r.advice.any { it.text.startsWith("Suhu kustom aktif") && it.text.contains("Preset: ${p.nozzle}") })
        // Layer awal diatur sendiri.
        assertEquals(230, ready(TempOverride(nozzle = 212, nozzleFirst = 230)).values.nozzleTempFirstLayer)
        // Berlaku di semua opsi hasil (nilai mutlak).
        ResultOption.entries.forEach { o ->
            val res = ProfileEngine.compute(pla, 0.4, o, TempOverride(nozzle = 205))
            if (res is ProfileResult.Ready) assertEquals(o.name, 205, res.values.nozzleTemp)
        }
        // Lembar setting Creality Print ikut menampilkan nilai kustom.
        val sheet = ProfileSheet.build(v).flatMap { tab -> tab.groups.flatMap { it.rows } }
        assertTrue(sheet.any { it.value.contains("212") })
    }

    @Test
    fun valuesOutsideTheMaterialRangeAreWarned() {
        val hot = ready(TempOverride(nozzle = 250)).advice
        assertTrue(hot.any { it.severity == Severity.CAUTION && it.text.contains("di atas rentang anjuran") })
        val cold = ready(TempOverride(nozzle = 175)).advice
        assertTrue(cold.any { it.severity == Severity.CAUTION && it.text.contains("di bawah rentang anjuran") })
        val chamber = ready(TempOverride(chamber = 55)).advice
        assertTrue("PLA di chamber panas = bahaya sumbatan", chamber.any { it.severity == Severity.DANGER && it.text.contains("heat creep") })
        val bed = ready(TempOverride(bed = 100)).advice
        assertTrue(bed.any { it.text.contains("Bed 100 °C di atas anjuran") })
        // Nilai sama dengan preset tidak memicu peringatan.
        assertTrue(ready(TempOverride(bed = 58)).advice.none { it.text.contains("Nozzle") && it.severity == Severity.CAUTION })
    }

    @Test
    fun encodingRoundTripsAndRejectsGarbage() {
        val o = TempOverride(nozzle = 215, bedFirst = 65, chamber = 0)
        assertEquals(o, TempOverride.decode(o.encode()))
        assertEquals(TempOverride.NONE, TempOverride.decode(null))
        assertEquals(TempOverride.NONE, TempOverride.decode("abc"))
        // Di luar batas mesin K2 Pro (nozzle 300, bed 110, chamber 60) → diabaikan, ikut preset.
        assertEquals(TempOverride(bed = 60), TempOverride.decode("400,,60,,99"))
    }

    @Test
    fun gcodeUsesTheCustomTemperatures() {
        val v = ready(TempOverride(nozzle = 214, bed = 62, chamber = 30)).values
        val out = Files.createTempDirectory("temps").toFile()
        val r = Slicer(SliceSettings(v, appVersion = "test")).slice(SampleModels.cube(10f).placed(100.0, Orientation.NONE, 150.0, 150.0), out)
        val g = r.gcode.readText()
        assertTrue(g.contains("START_PRINT EXTRUDER_TEMP=${v.nozzleTempFirstLayer} BED_TEMP=${v.bedTempFirstLayer} CHAMBER_TEMP=30"))
        if (v.nozzleTemp != v.nozzleTempFirstLayer) assertTrue(g.contains("M104 S214"))
        if (v.bedTemp != v.bedTempFirstLayer) assertTrue(g.contains("M140 S62"))
        out.deleteRecursively()
    }
}
