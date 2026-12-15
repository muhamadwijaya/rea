package com.filatune.k2

import com.filatune.k2.backend.data.FilamentCatalog
import com.filatune.k2.backend.data.Guides
import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.engine.ProfileSheet
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.Abrasive
import com.filatune.k2.backend.model.CfsSupport
import com.filatune.k2.backend.model.Cooling
import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.Origin
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.Severity
import com.filatune.k2.backend.model.SupportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileEngineTest {

    private val eps = 1e-6

    private fun ready(id: String, nozzle: Double = 0.4, option: ResultOption = ResultOption.STANDARD): ProfileResult.Ready {
        val f = requireNotNull(FilamentCatalog.byId(id)) { "filamen $id tidak ada" }
        val r = ProfileEngine.compute(f, nozzle, option)
        assertTrue("$id $nozzle $option seharusnya Ready, bukan $r", r is ProfileResult.Ready)
        return r as ProfileResult.Ready
    }

    @Test
    fun catalogIsConsistent() {
        val ids = FilamentCatalog.all.map { it.id }
        assertEquals("id filamen harus unik", ids.size, ids.toSet().size)
        assertEquals("tabel resmi Creality berisi 37 baris", 37, FilamentCatalog.official.size)
        assertTrue(FilamentCatalog.official.all { it.source == DataSource.OFFICIAL })
        assertTrue(FilamentCatalog.generic.all { it.source == DataSource.GENERIC })
        FilamentCatalog.quickPicks.forEach { assertTrue(it, FilamentCatalog.byId(it)?.printable == true) }
        // Status pengeringan "Must" pada tabel pengeringan Creality.
        mapOf("generic-pc" to true, "hp-tpu" to true, "generic-paht-cf" to true, "generic-pva" to true, "generic-bvoh" to true,
            "generic-support-pa" to true, "generic-support-pla" to false, "hyper-pla" to false, "hyper-petg" to false, "generic-abs" to false,
        ).forEach { (id, must) -> assertEquals(id, must, FilamentCatalog.byId(id)!!.traits.drying.mandatory) }
        for (f in FilamentCatalog.all) {
            assertTrue("${f.name}: status selain didukung wajib punya catatan", f.status == SupportStatus.SUPPORTED || f.statusNote.isNotBlank())
            val d = f.traits.drying
            assertTrue("${f.name}: pengeringan", d.tempMin in 40..150 && d.tempMin <= d.tempMax && d.hoursMin in 1..24 && d.hoursMin <= d.hoursMax)
            if (f.traits.abrasive == Abrasive.HIGH) assertTrue("${f.name}: abrasif wajib nozzle ≥ 0.4", f.traits.minNozzle >= 0.4)
            if (f.traits.flexible) assertEquals("${f.name}: TPU tidak boleh lewat CFS", CfsSupport.NO, f.cfs)
        }
    }

    @Test
    fun officialValuesMatchCrealityTable() {
        // Sampel yang dicocokkan manual dengan spreadsheet resmi.
        val pla = FilamentCatalog.byId("hyper-pla")!!.base!!
        assertEquals(220, pla.nozzleTemp); assertEquals(50, pla.bedTemp); assertEquals(35, pla.chamberTemp)
        assertEquals(0.04, pla.pressureAdvance, eps); assertEquals(23.0, pla.maxVolumetricSpeed, eps)
        assertEquals(100, pla.fanMinLayerTime); assertEquals(4, pla.slowDownLayerTime); assertEquals(80, pla.auxFan)
        val crTpu = FilamentCatalog.byId("cr-tpu")!!.base!!
        assertEquals(0.34, crTpu.pressureAdvance, eps); assertEquals(1.02, crTpu.flowRatio, eps); assertEquals(30, crTpu.retractSpeed)
        val asa = FilamentCatalog.byId("generic-asa")!!.base!!
        assertEquals(10, asa.fanMin); assertEquals(80, asa.fanMax); assertEquals(40, asa.fanMinLayerTime); assertEquals(5, asa.slowDownLayerTime)
        val paht = FilamentCatalog.byId("generic-paht-cf")!!.base!!
        assertEquals(300, paht.nozzleTemp); assertEquals(0.036, paht.pressureAdvance, eps); assertEquals(0.93, paht.flowRatio, eps)
        val supPa = FilamentCatalog.byId("generic-support-pa")!!.base!!
        assertEquals(1.5, supPa.retractLength, eps); assertEquals(0, supPa.overhangThreshold)

        // Standar @ 0.4 mm harus memakai nilai resmi tanpa perubahan.
        for (f in FilamentCatalog.official.filter { it.printable }) {
            val v = ready(f.id).values
            val b = f.base!!
            assertEquals(f.name, b.nozzleTemp, v.nozzleTemp)
            assertEquals(f.name, b.bedTemp, v.bedTemp)
            assertEquals(f.name, b.chamberTemp, v.chamberTemp)
            assertEquals(f.name, b.pressureAdvance, v.pressureAdvance, eps)
            assertEquals(f.name, b.maxVolumetricSpeed, v.maxVolumetricSpeed, eps)
            assertEquals(f.name, b.flowRatio, v.flowRatio, eps)
            assertEquals(f.name, b.fanMin, v.fanMin); assertEquals(f.name, b.fanMax, v.fanMax)
            assertEquals(f.name, b.auxFan, v.auxFan)
            assertEquals(f.name, b.retractLength, v.retractLength, eps); assertEquals(f.name, b.retractSpeed, v.retractSpeed)
            assertEquals(f.name, 0.2, v.layerHeight, eps)
            val temp = ProfileSheet.build(v).last().groups.flatMap { it.rows }.first { it.name == "Nozzle — Other layers" }
            assertEquals(f.name, Origin.OFFICIAL, temp.origin)
        }
    }

    @Test
    fun everyProfileStaysWithinK2ProAndMaterialLimits() {
        var ready = 0
        for (f in FilamentCatalog.all.filter { it.printable }) for (n in K2Pro.nozzles) for (o in ResultOption.entries) {
            val r = ProfileEngine.compute(f, n, o)
            if (r !is ProfileResult.Ready) continue
            ready++
            val v = r.values
            val b = f.base!!
            val tag = "${f.name} @$n ${o.name}"
            val floor = minOf(f.traits.nozzleRange.first, b.nozzleTemp)
            assertTrue("$tag suhu nozzle ${v.nozzleTemp}", v.nozzleTemp in floor..K2Pro.MAX_NOZZLE_TEMP)
            assertTrue("$tag suhu layer pertama", v.nozzleTempFirstLayer in v.nozzleTemp..K2Pro.MAX_NOZZLE_TEMP)
            assertTrue("$tag bed", v.bedTemp in 0..K2Pro.MAX_BED_TEMP)
            assertTrue("$tag chamber", v.chamberTemp in 0..K2Pro.MAX_CHAMBER_TEMP)
            if (f.traits.cooling == Cooling.HIGH) assertTrue("$tag chamber material suhu rendah ≤ 35", v.chamberTemp <= 35)

            assertTrue("$tag layer ${v.layerHeight}", v.layerHeight >= K2Pro.MIN_LAYER - eps && v.layerHeight <= 0.75 * n + eps)
            v.widths.all().forEach { assertTrue("$tag lebar $it", it >= n - eps && it <= 1.5 * n + eps) }
            assertTrue("$tag dinding", v.walls >= 1)
            assertTrue("$tag infill", v.infillPercent in 0..100)

            v.speeds.all().forEach { assertTrue("$tag kecepatan $it", it in 5..K2Pro.MAX_SPEED) }
            val mvs = v.maxVolumetricSpeed
            assertTrue("$tag MVS ≤ hotend", mvs <= K2Pro.HOTEND_MAX_FLOW + eps)
            fun flow(speed: Int, width: Double, h: Double) = speed * width * h
            val slack = 5 * v.widths.innerWall * v.layerHeight // pembulatan ke 5 mm/s tidak pernah menaikkan, tapi minimum 5 mm/s bisa
            assertTrue("$tag dinding luar ≤ 80% MVS", flow(v.speeds.outerWall, v.widths.outerWall, v.layerHeight) <= mvs * 0.8 + slack)
            assertTrue("$tag dinding dalam ≤ MVS", flow(v.speeds.innerWall, v.widths.innerWall, v.layerHeight) <= mvs + slack)
            assertTrue("$tag infill ≤ MVS", flow(v.speeds.sparseInfill, v.widths.sparseInfill, v.layerHeight) <= mvs + slack)
            assertTrue("$tag infill padat ≤ MVS", flow(v.speeds.solidInfill, v.widths.solidInfill, v.layerHeight) <= mvs + slack)
            assertTrue("$tag atas ≤ 80% MVS", flow(v.speeds.topSurface, v.widths.topSurface, v.layerHeight) <= mvs * 0.8 + slack)
            assertTrue("$tag layer pertama ≤ MVS", flow(v.speeds.firstLayer, v.widths.firstLayer, v.firstLayerHeight) <= mvs + slack)
            f.traits.speedCap?.let { cap -> assertTrue("$tag batas material", v.speeds.innerWall <= cap * n / 0.4 + eps) }

            v.accels.all().forEach { assertTrue("$tag akselerasi $it", it in 300..K2Pro.MAX_ACCEL) }
            assertTrue("$tag kipas", v.fanMin in 0..100 && v.fanMax in 0..100 && v.fanMin <= v.fanMax)
            assertTrue("$tag kipas bantu", v.auxFan in 0..100 && v.overhangFan in 0..100)
            assertTrue("$tag retraksi", v.retractLength in 0.0..2.0 && v.retractSpeed in 20..60)
            assertTrue("$tag PA", v.pressureAdvance > 0 && v.pressureAdvance < 1)
            if (o == ResultOption.VASE) {
                assertEquals(tag, 1, v.walls); assertEquals(tag, 0, v.infillPercent); assertTrue(v.spiralVase)
            }
            val sheet = ProfileSheet.build(v)
            assertTrue("$tag lembar parameter", sheet.sumOf { it.rowCount } > 250)
            assertTrue("$tag tab kosong", sheet.all { t -> t.groups.isNotEmpty() && t.groups.all { it.rows.isNotEmpty() } })
        }
        assertTrue("harus ada ratusan kombinasi siap pakai, dapat $ready", ready > 900)
    }

    @Test
    fun unsafeCombinationsAreBlocked() {
        fun blocked(id: String, nozzle: Double, option: ResultOption) =
            ProfileEngine.compute(FilamentCatalog.byId(id)!!, nozzle, option) is ProfileResult.Blocked
        assertTrue("CF di nozzle 0.2", blocked("generic-paht-cf", 0.2, ResultOption.STANDARD))
        assertTrue("PLA-CF di nozzle 0.2", blocked("hyper-pla-cf", 0.2, ResultOption.FINE))
        assertTrue("TPU di nozzle 0.2", blocked("hp-tpu", 0.2, ResultOption.STANDARD))
        assertTrue("PVA mode vas", blocked("generic-pva", 0.4, ResultOption.VASE))
        assertTrue("PET-CF mode vas", blocked("generic-pet-cf", 0.6, ResultOption.VASE))
        assertTrue("PPS-CF melebihi 300 °C", blocked("generic-pps-cf", 0.6, ResultOption.STANDARD))
        FilamentCatalog.beyondLimits.forEach { assertTrue(it.name, blocked(it.id, 0.4, ResultOption.STANDARD)) }
        assertTrue("PLA di nozzle 0.2 tetap boleh", !blocked("hyper-pla", 0.2, ResultOption.ULTRA_DETAIL))
    }

    @Test
    fun optionsChangeTheProfileInTheExpectedDirection() {
        val std = ready("hyper-pla").values
        val fine = ready("hyper-pla", option = ResultOption.FINE).values
        val draft = ready("hyper-pla", option = ResultOption.DRAFT).values
        val strong = ready("hyper-pla", option = ResultOption.STRONG).values
        val surface = ready("hyper-pla", option = ResultOption.SURFACE).values
        assertTrue(fine.layerHeight < std.layerHeight && std.layerHeight < draft.layerHeight)
        assertTrue(strong.walls > std.walls && strong.infillPercent > std.infillPercent)
        assertTrue(strong.nozzleTemp > std.nozzleTemp && strong.fanMax < std.fanMax)
        assertTrue(surface.ironing != null && std.ironing == null)
        // Hyper PLA sudah mencapai MVS di Standar; Draft lebih cepat karena layer tebal & infill lebih sedikit, bukan laju alir.
        assertTrue(draft.infillFlow >= std.infillFlow * 0.95 && draft.infillPercent < std.infillPercent)
        assertTrue("Standar harus dibatasi MVS untuk PLA cepat", "infill" in std.limitedFeatures)
        val fineSlow = ready("generic-pla", option = ResultOption.ULTRA_DETAIL).values
        assertTrue("detail ultra tidak dibatasi MVS", fineSlow.limitedFeatures.isEmpty())

        // Perkiraan waktu kubus uji harus berurutan sesuai opsi.
        val ultra = ready("hyper-pla", option = ResultOption.ULTRA_DETAIL).values
        val minutes = listOf(ultra, fine, std, draft).map { ProfileEngine.estimateCubeMinutes(it) }
        assertTrue("urutan waktu $minutes", minutes.zipWithNext().all { (a, b) -> a > b })
        assertTrue("kubus 40 mm Standar wajar: ${minutes[2]} menit", minutes[2] in 15.0..120.0)

        val absStd = ready("generic-abs").values
        val absStrong = ready("generic-abs", option = ResultOption.STRONG).values
        assertEquals(60, absStrong.chamberTemp)
        assertTrue(absStrong.chamberTemp > absStd.chamberTemp)

        val big = ready("hyper-pla", nozzle = 0.8).values
        assertTrue(big.maxVolumetricSpeed > std.maxVolumetricSpeed && big.pressureAdvance < std.pressureAdvance)

        val paht = ready("generic-paht-cf", option = ResultOption.STRONG).values
        assertEquals("tidak boleh melewati 300 °C", 300, paht.nozzleTemp)
        assertTrue("CF dibatasi ±100 mm/s di nozzle 0.4", paht.speeds.innerWall <= 100)
    }

    @Test
    fun adviceCoversCriticalWarnings() {
        val tpu = ready("hp-tpu")
        assertTrue(tpu.advice.any { "CFS" in it.text })
        assertTrue(tpu.advice.any { "Auto PA Calibration" in it.text })
        val cf = ready("generic-paht-cf", nozzle = 0.6)
        assertTrue(cf.advice.any { it.severity == Severity.DANGER && "nozzle keras" in it.text })
        assertTrue(cf.advice.any { "300 °C" in it.text })
        val abs = ready("cr-abs")
        assertTrue(abs.advice.any { "tutup" in it.text.lowercase() })
        val generic = ready("pctg")
        assertTrue(generic.advice.any { "bukan nilai resmi" in it.text })
        val text = ProfileSheet.shareText(ready("hyper-petg"))
        assertTrue("Hyper PETG" in text && "Tidak berafiliasi dengan Creality" in text && "Max volumetric speed" in text)
    }

    @Test
    fun settingsTreeMatchesCrealityPrintLayout() {
        val v = ready("hyper-petg", option = ResultOption.SURFACE).values
        val sheet = ProfileSheet.build(v)
        assertEquals(
            listOf("Quality", "Strength", "Speed", "Support", "Multifilament", "Others", "Filament"),
            sheet.map { it.title },
        )
        val rows = sheet.flatMap { t -> t.groups.flatMap { it.rows } }
        val names = rows.map { it.name }.toSet()
        listOf(
            "Layer height", "Seam position", "Scarf joint seam", "Wall generator", "Bridge flow ratio",
            "Sparse infill density", "Sparse infill pattern", "Top surface pattern", "Ironing type",
            "Top Z distance", "Prime volume", "Fuzzy skin", "Spiral vase", "Exclude objects",
            "Max volumetric speed", "Pressure advance", "Elephant foot compensation",
        ).forEach { assertTrue("setting \"$it\" harus ada", it in names) }
        sheet.forEach { t ->
            t.groups.forEach { g ->
                assertEquals("nama ganda di ${t.title}/${g.title}", g.rows.size, g.rows.map { it.name }.toSet().size)
            }
        }
        rows.forEach { r ->
            assertTrue("${r.name} perlu penjelasan: ${r.desc}", r.desc.length >= 28)
            assertTrue("${r.name} perlu nilai", r.value.isNotBlank())
        }
        // PETG lengket: ironing dimatikan walau opsi Permukaan Halus, Top Z dinaikkan.
        assertEquals(null, v.ironing)
        val petgStd = ready("hyper-petg").values
        val fine = ready("hyper-petg", option = ResultOption.FINE).values
        assertTrue("Top Z PETG ≥ 1.5 × layer", fine.support.topZ >= fine.layerHeight * 1.5 - eps)
        assertEquals(InfillPattern.GYROID, petgStd.infillPattern)
        assertEquals(null, ready("hyper-pla", option = ResultOption.VASE).values.infillPattern)
        assertTrue(InfillPattern.sparsePatterns.size >= 15 && InfillPattern.surfacePatterns.isNotEmpty())
    }

    @Test
    fun guidesAreComplete() {
        assertTrue(Guides.all.size >= 12)
        Guides.all.forEach { g -> assertTrue(g.title, g.sections.isNotEmpty() && g.sections.all { it.items.isNotEmpty() }) }
        assertEquals(Guides.all.size, Guides.all.map { it.id }.toSet().size)
        assertTrue(Guides.sources.all { it.url.startsWith("https://") })
    }
}
