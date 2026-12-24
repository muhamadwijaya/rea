package com.filatune.k2.backend.engine

import com.filatune.k2.backend.model.Abrasive
import com.filatune.k2.backend.model.Accels
import com.filatune.k2.backend.model.Advice
import com.filatune.k2.backend.model.CfsSupport
import com.filatune.k2.backend.model.Cooling
import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.ExhaustFan
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.Ironing
import com.filatune.k2.backend.model.Jerks
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.LineWidths
import com.filatune.k2.backend.model.OverhangSpeeds
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.Severity
import com.filatune.k2.backend.model.Speeds
import com.filatune.k2.backend.model.SupportSettings
import com.filatune.k2.backend.model.SupportStatus
import com.filatune.k2.backend.model.TempOverride
import com.filatune.k2.backend.model.TempSet
import com.filatune.k2.backend.model.WallGenerator
import com.filatune.k2.backend.model.WallOrder
import com.filatune.k2.backend.model.nozzleLabel
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Menghitung lembar parameter lengkap untuk satu filamen × nozzle × opsi hasil.
 *
 * Aturan inti:
 * - Nilai dasar filamen (suhu, PA, MVS, flow, kipas, retraksi) dipakai apa adanya untuk Standar @ 0.4 mm.
 * - Kecepatan tiap fitur dibatasi MVS: v ≤ MVS / (tinggi layer × lebar garis); dinding luar & permukaan atas
 *   hanya memakai 80% MVS demi kualitas permukaan.
 * - Semua hasil dijepit ke batas K2 Pro (nozzle 300 °C, bed 110 °C, chamber 60 °C, 600 mm/s, 20.000 mm/s²)
 *   dan ke rentang suhu material.
 */
object ProfileEngine {

    /** Bagian MVS untuk dinding luar & permukaan atas (kualitas permukaan). */
    const val QUALITY_SHARE = 0.8

    /**
     * Kecepatan fitur (mm/s): [target] dibatasi aliran `mvs × share / (lebar × tinggi)`, batas material [cap], dan
     * kecepatan maksimum K2 Pro, dibulatkan ke bawah per 5 mm/s. Satu aturan untuk profil dan kecepatan pilihan pengguna.
     */
    fun capSpeed(target: Double, mvs: Double, share: Double, width: Double, height: Double, cap: Int? = null): Int {
        val byFlow = mvs * share / (width * height)
        val ceiling = min(byFlow, (cap ?: K2Pro.MAX_SPEED).toDouble())
        return max(5, floor5(min(target, min(ceiling, K2Pro.MAX_SPEED.toDouble()))))
    }

    /** Batas kecepatan material (mis. TPU) untuk nozzle [nozzle], null = tanpa batas. */
    fun materialSpeedCap(f: Filament, nozzle: Double): Int? = f.traits.speedCap?.let { (it * nozzle / 0.4).roundToInt() }

    private data class SpeedTargets(
        val outer: Int, val inner: Int, val top: Int, val sparse: Int, val solid: Int,
        val support: Int, val bridge: Int, val first: Int, val firstInfill: Int, val travel: Int,
    )

    private fun speedTargets(option: ResultOption) = when (option) {
        ResultOption.ULTRA_DETAIL -> SpeedTargets(60, 120, 80, 200, 150, 80, 30, 40, 60, 400)
        ResultOption.FINE -> SpeedTargets(120, 200, 120, 270, 200, 120, 40, 50, 80, 500)
        ResultOption.STANDARD -> SpeedTargets(200, 300, 200, 300, 250, 150, 50, 50, 80, 500)
        ResultOption.DRAFT -> SpeedTargets(250, 350, 220, 400, 300, 200, 50, 60, 100, 600)
        ResultOption.STRONG -> SpeedTargets(120, 200, 150, 200, 180, 120, 40, 50, 80, 500)
        ResultOption.SURFACE -> SpeedTargets(80, 200, 100, 250, 200, 120, 40, 50, 80, 500)
        ResultOption.VASE -> SpeedTargets(120, 120, 120, 200, 150, 120, 40, 40, 60, 400)
    }

    private fun accelTargets(option: ResultOption) = when (option) {
        ResultOption.ULTRA_DETAIL -> Accels(5000, 2000, 4000, 2000, 8000, 10000, 500, 1500)
        ResultOption.FINE -> Accels(8000, 3000, 6000, 3000, 10000, 12000, 500, 1500)
        ResultOption.STANDARD -> Accels(10000, 5000, 8000, 5000, 12000, 15000, 500, 2000)
        ResultOption.DRAFT -> Accels(15000, 8000, 12000, 8000, 20000, 20000, 800, 3000)
        ResultOption.STRONG -> Accels(8000, 4000, 6000, 4000, 10000, 12000, 500, 1500)
        ResultOption.SURFACE -> Accels(6000, 2500, 5000, 2500, 10000, 12000, 500, 1500)
        ResultOption.VASE -> Accels(3000, 3000, 3000, 3000, 5000, 10000, 500, 1500)
    }

    /** Jerk XY: rendah untuk opsi kualitas (sudut rapi), lebih tinggi untuk opsi cepat. */
    private fun jerkTargets(option: ResultOption) = when (option) {
        ResultOption.ULTRA_DETAIL, ResultOption.FINE, ResultOption.SURFACE -> Jerks(9, 7, 7, 9, 7, 7, 9)
        ResultOption.STANDARD, ResultOption.STRONG, ResultOption.VASE -> Jerks(9, 9, 9, 12, 9, 7, 12)
        ResultOption.DRAFT -> Jerks(12, 9, 12, 12, 9, 7, 12)
    }

    /** MVS untuk diameter nozzle lain diturunkan dari nilai 0.4 mm dan dibatasi laju alir hotend seri K2. */
    fun effectiveMvs(base: Double, nozzle: Double): Double {
        val scaled = when {
            nozzle <= 0.2 -> max(1.0, base * 0.15)
            nozzle <= 0.4 -> base
            nozzle <= 0.6 -> base * 1.15
            else -> base * 1.3
        }
        return round1(min(scaled, K2Pro.HOTEND_MAX_FLOW))
    }

    /** Pressure advance turun untuk nozzle besar dan naik untuk nozzle kecil; titik awal sebelum kalibrasi. */
    fun scaledPressureAdvance(base: Double, nozzle: Double): Double = round3(
        when {
            nozzle <= 0.2 -> base * 1.4
            nozzle <= 0.4 -> base
            nozzle <= 0.6 -> base * 0.7
            else -> base * 0.5
        },
    )

    /** [temps] = suhu pilihan pengguna di atas preset (lihat [TempOverride]); kosong = preset. */
    fun compute(filament: Filament, nozzle: Double, option: ResultOption, temps: TempOverride = TempOverride.NONE): ProfileResult {
        val t = filament.traits
        val base = filament.base
        if (!filament.printable || base == null) {
            return ProfileResult.Blocked(
                filament, nozzle, option,
                reason = filament.statusNote.ifEmpty { "Material ini di luar kemampuan K2 Pro." },
                alternative = "Pilih material lain dari kategori yang sama, atau gunakan printer dengan hotend/chamber bersuhu lebih tinggi.",
            )
        }
        if (nozzle + 1e-9 < t.minNozzle) {
            val preferred = t.preferredNozzle ?: t.minNozzle
            return ProfileResult.Blocked(
                filament, nozzle, option,
                reason = "Nozzle ${nozzleLabel(nozzle)} mm berisiko tersumbat oleh material ini " +
                    (if (t.flexible) "(filamen lunak menekuk di jalur sempit)." else "(serat/partikel lebih besar dari lubang nozzle)."),
                alternative = "Gunakan nozzle ≥ ${nozzleLabel(t.minNozzle)} mm; paling disarankan ${nozzleLabel(preferred)} mm.",
            )
        }
        if (option == ResultOption.VASE && !t.vaseFriendly) {
            return ProfileResult.Blocked(
                filament, nozzle, option,
                reason = "Mode vas tidak disarankan untuk material ini: satu dinding komposit/support terlalu rapuh atau mudah bocor.",
                alternative = "Gunakan opsi Standar dengan 2 dinding, atau pilih PLA/PETG/TPU untuk mode vas.",
            )
        }

        val vase = option == ResultOption.VASE
        val limited = mutableListOf<String>()

        // Suhu
        val nozzleBoost = when {
            t.flexible -> 0
            nozzle >= 0.8 -> 10
            nozzle >= 0.6 -> 5
            else -> 0
        }
        val optionTemp = when (option) {
            ResultOption.ULTRA_DETAIL -> -5
            ResultOption.FINE, ResultOption.STANDARD, ResultOption.SURFACE -> 0
            ResultOption.DRAFT -> if (t.cooling == Cooling.HIGH) 10 else 5
            ResultOption.STRONG -> 10
            ResultOption.VASE -> 5
        }
        val tempCeiling = min(t.nozzleRange.last, K2Pro.MAX_NOZZLE_TEMP)
        val tempFloor = min(t.nozzleRange.first, base.nozzleTemp)
        val nozzleTemp = (base.nozzleTemp + nozzleBoost + optionTemp).coerceIn(tempFloor, max(tempCeiling, base.nozzleTemp))
            .coerceAtMost(K2Pro.MAX_NOZZLE_TEMP)
        val nozzleTempFirst = if (t.flexible) nozzleTemp else min(nozzleTemp + 5, max(tempCeiling, nozzleTemp))
        val bedTemp = base.bedTemp.coerceAtMost(K2Pro.MAX_BED_TEMP)
        val chamberBoost = option == ResultOption.STRONG &&
            (t.category == FilamentCategory.STYRENIC || t.category == FilamentCategory.PC)
        val chamberTemp = (if (chamberBoost) max(base.chamberTemp, t.chamberRange.last) else base.chamberTemp)
            .coerceAtMost(K2Pro.MAX_CHAMBER_TEMP)
        val presetTemps = TempSet(nozzleTemp, nozzleTempFirst, bedTemp, bedTemp, chamberTemp)
        val used = temps.apply(presetTemps)

        // Geometri
        val layer = option.layerByNozzle.getValue(nozzle)
        val firstLayer = round2(max(K2Pro.MIN_LAYER, nozzle * 0.5))
        val strong = option == ResultOption.STRONG
        val wide = strong || option == ResultOption.DRAFT
        val widths = LineWidths(
            default = w(nozzle, 1.05),
            outerWall = w(nozzle, if (vase) 1.25 else if (strong) 1.125 else if (option == ResultOption.ULTRA_DETAIL) 1.0 else 1.05),
            innerWall = w(nozzle, if (wide) 1.25 else 1.125),
            topSurface = w(nozzle, if (option == ResultOption.ULTRA_DETAIL) 1.0 else 1.05),
            sparseInfill = w(nozzle, if (wide) 1.25 else 1.125),
            solidInfill = w(nozzle, 1.05),
            support = w(nozzle, 1.05),
            firstLayer = w(nozzle, 1.25),
        )
        val walls = if (vase) 1 else max(option.minWalls, ceil(option.wallTargetMm / widths.innerWall - 1e-6).toInt())
        val topLayers = if (vase) 0 else max(3, ceil(option.topMm / layer - 1e-6).toInt())
        val bottomLayers = max(2, ceil(option.bottomMm / layer - 1e-6).toInt())
        val infill = when {
            vase -> 0
            t.flexible && !strong -> 20
            else -> option.infill
        }
        // Gyroid tidak bersilang dalam satu layer, sehingga nozzle tidak menyeret PETG/TPU yang lengket.
        val pattern = when {
            vase -> null
            t.flexible || t.category == FilamentCategory.PETG -> InfillPattern.GYROID
            else -> option.infillPattern
        }

        // Kecepatan
        val mvs = effectiveMvs(base.maxVolumetricSpeed, nozzle)
        val cap = materialSpeedCap(filament, nozzle)
        val s = speedTargets(option)
        fun speed(name: String, target: Int, width: Double, height: Double, share: Double = 1.0): Int {
            val result = capSpeed(target.toDouble(), mvs, share, width, height, cap)
            if (result < floor5(min(target, K2Pro.MAX_SPEED).toDouble())) limited += name
            return result
        }
        val bridgeArea = PI * nozzle * nozzle / 4
        val outer = speed("dinding luar", s.outer, widths.outerWall, layer, QUALITY_SHARE)
        val inner = speed("dinding dalam", s.inner, widths.innerWall, layer)
        val top = speed("permukaan atas", s.top, widths.topSurface, layer, QUALITY_SHARE)
        val sparse = speed("infill", s.sparse, widths.sparseInfill, layer)
        val solid = speed("infill padat", s.solid, widths.solidInfill, layer)
        val supportSpeed = speed("support", s.support, widths.support, layer)
        val firstLayerSpeed = speed("layer pertama", s.first, widths.firstLayer, firstLayer)
        val speeds = Speeds(
            outerWall = outer,
            innerWall = inner,
            topSurface = top,
            sparseInfill = sparse,
            solidInfill = solid,
            gapFill = max(5, floor5(solid * 0.8)),
            support = supportSpeed,
            supportInterface = max(5, floor5(supportSpeed * 0.6)),
            bridge = max(5, floor5(min(s.bridge.toDouble(), mvs / bridgeArea))),
            firstLayer = firstLayerSpeed,
            firstLayerInfill = speed("infill layer pertama", s.firstInfill, widths.firstLayer, firstLayer),
            skirt = min(firstLayerSpeed, 40),
            travel = min(if (t.flexible) min(s.travel, 400) else s.travel, K2Pro.MAX_SPEED),
        )
        val targets = Speeds(
            outerWall = s.outer, innerWall = s.inner, topSurface = s.top, sparseInfill = s.sparse, solidInfill = s.solid,
            gapFill = max(5, floor5(s.solid * 0.8)), support = s.support, supportInterface = max(5, floor5(s.support * 0.6)),
            bridge = s.bridge, firstLayer = s.first, firstLayerInfill = s.firstInfill, skirt = min(s.first, 40), travel = speeds.travel,
        )
        // Overhang makin lebar → makin lambat agar sempat dingin; tidak pernah lebih cepat dari dinding luar.
        val overhangSpeeds = OverhangSpeeds(min(outer, 60), min(outer, 40), min(outer, 25), min(outer, 10), min(outer, 10))

        // Akselerasi
        val a = accelTargets(option)
        val accelFactor = when {
            t.flexible -> 0.3
            cap != null -> 0.6
            else -> 1.0
        }
        fun acc(v: Int) = (round100(v * accelFactor)).coerceIn(300, K2Pro.MAX_ACCEL)
        val accels = Accels(
            normal = acc(a.normal),
            outerWall = acc(a.outerWall),
            innerWall = acc(a.innerWall),
            topSurface = acc(a.topSurface),
            sparseInfill = acc(a.sparseInfill),
            travel = acc(a.travel),
            firstLayer = if (t.flexible) 300 else a.firstLayer,
            firstLayerTravel = if (t.flexible) 1000 else acc(a.firstLayerTravel),
        )
        val jerks = jerkTargets(option).let { j ->
            if (t.flexible) Jerks(5, 5, 5, 5, 5, 5, 5) else j
        }

        // Pendinginan
        var fanMin = base.fanMin
        var fanMax = base.fanMax
        var auxFan = base.auxFan
        when {
            strong && t.cooling == Cooling.HIGH && !t.flexible -> {
                fanMin = min(fanMin, 60); fanMax = min(fanMax, 80); auxFan = round10(auxFan * 0.5)
            }
            strong && t.cooling == Cooling.MEDIUM -> {
                fanMin = round10(fanMin * 0.5); fanMax = round10(fanMax * 0.6)
            }
            strong && t.cooling == Cooling.LOW -> {
                fanMin = round10(fanMin * 0.5); fanMax = round10(fanMax * 0.5)
            }
            (option == ResultOption.ULTRA_DETAIL || option == ResultOption.FINE) && t.cooling == Cooling.LOW -> {
                fanMax = min(100, round10(fanMax * 1.2))
            }
            else -> Unit
        }
        val noFanLayers = when {
            t.flexible -> 1
            t.cooling == Cooling.HIGH -> 1
            t.cooling == Cooling.MEDIUM -> 2
            else -> 3
        }

        val exhaust = when (t.cooling) {
            Cooling.HIGH -> ExhaustFan(airFiltration = true, duringPrint = 80, completePrint = 0)
            Cooling.MEDIUM -> ExhaustFan(airFiltration = true, duringPrint = 60, completePrint = 0)
            // Material suhu tinggi: tahan panas chamber selama cetak, lalu buang uap (VOC) setelah selesai.
            Cooling.LOW -> ExhaustFan(airFiltration = true, duringPrint = 0, completePrint = 80)
        }

        // Retraksi & lain-lain. PETG mudah menempel di nozzle saat ironing, jadi ironing hanya untuk material lain.
        val sticky = t.category == FilamentCategory.PETG || t.flexible
        val ironing = if (option == ResultOption.SURFACE && !sticky) Ironing(10, round2(0.1 * nozzle / 0.4), 30) else null
        val topZ = round2(max(layer, 0.1) + if (t.flexible) 0.04 else 0.0)
        val support = SupportSettings(
            topZ = if (t.category == FilamentCategory.PETG) round2(max(topZ + 0.04, layer * 1.5)) else topZ,
            xyDistance = if (sticky) 0.5 else 0.35,
            topInterfaceLayers = if (option == ResultOption.DRAFT) 2 else 3,
            bottomInterfaceLayers = if (option == ResultOption.DRAFT) 0 else 2,
        )
        val infillFlow = round1(layer * widths.sparseInfill * speeds.sparseInfill)
        val quality = option == ResultOption.ULTRA_DETAIL || option == ResultOption.FINE || option == ResultOption.SURFACE

        val values = ProfileValues(
            filament = filament,
            nozzle = nozzle,
            option = option,
            nozzleTemp = used.nozzle,
            nozzleTempFirstLayer = used.nozzleFirst,
            bedTemp = used.bed,
            bedTempFirstLayer = used.bedFirst,
            chamberTemp = used.chamber,
            layerHeight = layer,
            firstLayerHeight = firstLayer,
            widths = widths,
            // Arachne mengisi dinding tipis & teks kecil; Classic memberi dinding seragam yang mudah ditebak.
            wallGenerator = if (option == ResultOption.ULTRA_DETAIL || option == ResultOption.FINE) WallGenerator.ARACHNE else WallGenerator.CLASSIC,
            wallOrder = if (option == ResultOption.ULTRA_DETAIL) WallOrder.INNER_OUTER_INNER else WallOrder.INNER_OUTER,
            walls = walls,
            alternateExtraWall = strong,
            seam = option.seam,
            seamGapPercent = if (quality) 5 else 10,
            staggeredSeams = !vase && option != ResultOption.DRAFT,
            topLayers = topLayers,
            bottomLayers = bottomLayers,
            topShellMm = option.topMm,
            bottomShellMm = option.bottomMm,
            infillPercent = infill,
            infillPattern = pattern,
            infillCombination = option == ResultOption.DRAFT,
            ironing = ironing,
            spiralVase = vase,
            speeds = speeds,
            speedTargets = targets,
            overhangSpeeds = overhangSpeeds,
            slowLayers = if (t.cooling == Cooling.LOW || t.flexible) 3 else 2,
            accels = accels,
            jerks = jerks,
            maxVolumetricSpeed = mvs,
            flowRatio = base.flowRatio,
            bridgeFlow = if (t.flexible) 1.0 else 0.95,
            pressureAdvance = scaledPressureAdvance(base.pressureAdvance, nozzle),
            fanMin = fanMin,
            fanMax = fanMax,
            fanMinLayerTime = base.fanMinLayerTime,
            slowDownLayerTime = base.slowDownLayerTime,
            minLayerTime = base.slowDownLayerTime,
            keepFanAlwaysOn = t.cooling == Cooling.HIGH,
            overhangThreshold = base.overhangThreshold,
            overhangFan = base.overhangFan,
            auxFan = auxFan,
            exhaust = exhaust,
            noFanFirstLayers = noFanLayers,
            retractLength = base.retractLength,
            retractSpeed = base.retractSpeed,
            zHop = if (vase) 0.0 else t.zHop,
            wipe = !t.flexible,
            brimMm = t.brimMm,
            brimObjectGap = if (sticky) 0.15 else 0.1,
            elephantFoot = t.elephantFoot,
            support = support,
            infillFlow = infillFlow,
            limitedFeatures = limited.distinct(),
            presetTemps = presetTemps,
        )
        return ProfileResult.Ready(values, advise(values))
    }

    /**
     * Perkiraan kasar waktu cetak kubus uji (menit), hanya untuk membandingkan opsi hasil satu sama lain.
     * Menghitung dinding, infill, atap/alas, ironing, profil percepatan trapesium per segmen,
     * waktu layer minimum, dan ±1.5 detik overhead ganti layer. Travel & retraksi diabaikan.
     */
    fun estimateCubeMinutes(v: ProfileValues, side: Double = 40.0): Double {
        fun seg(len: Double, speed: Int, accel: Int): Double {
            val vel = speed.toDouble()
            val a = accel.toDouble()
            return if (len >= vel * vel / a) len / vel + vel / a else 2 * sqrt(len / a)
        }
        val layers = ceil((side - v.firstLayerHeight) / v.layerHeight - 1e-9).toInt() + 1
        val core = max(0.0, side - 2 * v.walls * v.widths.innerWall)
        fun fill(width: Double, density: Double, speed: Int, accel: Int): Double {
            if (core <= 0.0 || density <= 0.0) return 0.0
            val lines = core * density / width
            return lines * seg(core, speed, accel)
        }
        var total = 0.0
        for (i in 0 until layers) {
            val first = i == 0
            val a = v.accels
            val s = v.speeds
            var t = 4 * seg(side, if (first) s.firstLayer else s.outerWall, if (first) a.firstLayer else a.outerWall)
            t += (v.walls - 1) * 4 * seg(side, if (first) s.firstLayer else s.innerWall, if (first) a.firstLayer else a.innerWall)
            val top = !v.spiralVase && i >= layers - v.topLayers
            t += when {
                first -> fill(v.widths.firstLayer, 1.0, s.firstLayerInfill, a.firstLayer)
                i < v.bottomLayers -> fill(v.widths.solidInfill, 1.0, s.solidInfill, a.normal)
                top -> fill(v.widths.topSurface, 1.0, s.topSurface, a.topSurface)
                v.spiralVase -> 0.0
                else -> fill(v.widths.sparseInfill, v.infillPercent / 100.0, s.sparseInfill, a.sparseInfill)
            }
            if (i == layers - 1) v.ironing?.let { t += fill(it.spacing, 1.0, it.speed, a.topSurface) }
            total += max(t, v.minLayerTime.toDouble()) + 1.5
        }
        return total / 60.0
    }

    /** Saran untuk suhu yang diubah pengguna: dibandingkan dengan preset dan rentang anjuran material. */
    private fun customTempAdvice(v: ProfileValues): List<Advice> {
        val t = v.filament.traits
        val p = v.presetTemps
        val out = mutableListOf<Advice>()
        out += Advice(
            Severity.INFO,
            "Suhu kustom aktif: nozzle ${v.nozzleTemp} (awal ${v.nozzleTempFirstLayer}) / bed ${v.bedTemp} (awal ${v.bedTempFirstLayer}) / chamber ${v.chamberTemp} °C. " +
                "Preset: ${p.nozzle} (${p.nozzleFirst}) / ${p.bed} (${p.bedFirst}) / ${p.chamber} °C.",
        )
        fun range(r: IntRange) = "${r.first}–${r.last} °C"
        val n = minOf(v.nozzleTemp, v.nozzleTempFirstLayer)
        val nMax = maxOf(v.nozzleTemp, v.nozzleTempFirstLayer)
        val nozzleChanged = v.nozzleTemp != p.nozzle || v.nozzleTempFirstLayer != p.nozzleFirst
        val bedChanged = v.bedTemp != p.bed || v.bedTempFirstLayer != p.bedFirst
        if (!nozzleChanged) {
            // Hanya suhu yang diubah pengguna yang dinilai.
        } else if (n < t.nozzleRange.first) {
            out += Advice(Severity.CAUTION, "Nozzle $n °C di bawah rentang anjuran ${t.polymer} (${range(t.nozzleRange)}): risiko kurang ekstrusi, ikatan layer lemah, nozzle tersumbat. Turunkan kecepatan bila tetap dipakai.")
        } else if (nMax > t.nozzleRange.last) {
            out += Advice(Severity.CAUTION, "Nozzle $nMax °C di atas rentang anjuran ${t.polymer} (${range(t.nozzleRange)}): risiko stringing, gelembung, warna berubah, dan material terdegradasi.")
        } else if (v.nozzleTemp <= p.nozzle - 10) {
            out += Advice(Severity.INFO, "Nozzle ${p.nozzle - v.nozzleTemp} °C lebih dingin dari preset: kecepatan & MVS tidak diubah. Bila dinding kasar/kurang isi, turunkan kecepatan.")
        }
        val b = minOf(v.bedTemp, v.bedTempFirstLayer)
        val bMax = maxOf(v.bedTemp, v.bedTempFirstLayer)
        if (!bedChanged) {
            // tidak diubah
        } else if (b < t.bedRange.first) {
            out += Advice(Severity.CAUTION, "Bed $b °C di bawah anjuran (${range(t.bedRange)}): layer awal bisa lepas / melengkung.")
        } else if (bMax > t.bedRange.last) {
            out += Advice(Severity.CAUTION, "Bed $bMax °C di atas anjuran (${range(t.bedRange)}): kaki gajah (elephant foot) & bagian bawah melunak.")
        }
        if (v.chamberTemp == p.chamber) {
            // tidak diubah
        } else if (v.chamberTemp > t.chamberRange.last) {
            out += Advice(
                if (t.cooling == Cooling.HIGH) Severity.DANGER else Severity.CAUTION,
                "Chamber ${v.chamberTemp} °C di atas anjuran ${t.polymer} (${range(t.chamberRange)})" +
                    (if (t.cooling == Cooling.HIGH) ": material suhu rendah bisa melunak di ekstruder (heat creep) dan menyumbat." else "."),
            )
        } else if (v.chamberTemp < t.chamberRange.first) {
            out += Advice(Severity.CAUTION, "Chamber ${v.chamberTemp} °C di bawah anjuran (${range(t.chamberRange)}): risiko warping & retak antar-layer.")
        }
        return out
    }

    private fun advise(v: ProfileValues): List<com.filatune.k2.backend.model.Advice> {
        val f = v.filament
        val t = f.traits
        val out = mutableListOf<Advice>()
        fun add(sev: Severity, text: String) = out.add(Advice(sev, text))

        if (f.status == SupportStatus.LIMITED) add(Severity.CAUTION, f.statusNote)
        when (t.abrasive) {
            Abrasive.HIGH -> add(Severity.DANGER, "Material abrasif: wajib nozzle keras (hardened steel / tungsten carbide / silicon carbide). Nozzle kuningan akan cepat aus.")
            Abrasive.MILD -> add(Severity.CAUTION, "Sedikit abrasif: nozzle keras disarankan untuk pemakaian rutin.")
            Abrasive.NONE -> Unit
        }
        t.preferredNozzle?.let { pref ->
            if (v.nozzle + 1e-9 < pref) add(Severity.INFO, "Nozzle ${nozzleLabel(pref)} mm paling disarankan untuk material ini (risiko sumbatan lebih kecil).")
        }
        when (f.cfs) {
            CfsSupport.NO -> add(Severity.CAUTION, "Jangan dimuat di CFS: gunakan spool holder eksternal.")
            CfsSupport.DRY_FIRST -> add(Severity.INFO, "Boleh lewat CFS hanya bila filamen benar-benar kering.")
            CfsSupport.PENDING -> add(Severity.INFO, "Creality belum merilis parameter CFS 2 untuk material ini di K2 Pro: uji dulu atau pakai spool eksternal.")
            CfsSupport.NOT_LISTED -> add(Severity.INFO, "Tidak tercantum di tabel kompatibilitas CFS 2: lebih aman dari spool eksternal.")
            CfsSupport.YES -> Unit
        }
        if (t.flexible) {
            add(Severity.CAUTION, "Matikan \"Auto PA Calibration\" dan \"Flow Ratio Calibration\" di Print Settings; umpankan TPU langsung ke ekstruder (tanpa PTFE).")
        }
        if (v.customTemps) customTempAdvice(v).forEach(out::add)
        if (v.nozzleTemp >= K2Pro.MAX_NOZZLE_TEMP) {
            add(Severity.CAUTION, "Suhu nozzle berada di batas maksimum hotend K2 Pro (300 °C): tidak ada ruang untuk menaikkan suhu lagi.")
        }
        if (t.cooling == Cooling.LOW) {
            add(Severity.CAUTION, t.enclosure)
        } else if (v.chamberTemp <= 35) {
            add(Severity.INFO, "Chamber ${v.chamberTemp} °C (mode kipas chamber). Jangan memanaskan chamber untuk material suhu rendah; buka tutup atas bila ruangan panas.")
        }
        if (v.chamberTemp > K2Pro.CHAMBER_FAN_ONLY_MAX) {
            add(Severity.INFO, "Chamber > 40 °C memakai pemanas aktif. Di ruangan < 15 °C dengan listrik 110 V, 60 °C mungkin tidak tercapai: tambahkan insulasi.")
        }
        when (v.option) {
            ResultOption.ULTRA_DETAIL -> if (v.nozzle >= 0.6) add(Severity.CAUTION, "Detail ultra paling efektif dengan nozzle 0.2/0.4 mm; nozzle besar tidak bisa membentuk detail kecil.")
            ResultOption.FINE -> add(Severity.INFO, "Creality: profil halus tidak disarankan untuk model multi-warna berukuran besar (waktu & purge sangat besar).")
            ResultOption.DRAFT -> if (v.nozzle <= 0.2) add(Severity.INFO, "Nozzle 0.2 mm tidak cocok untuk cetak cepat; gunakan 0.4–0.8 mm.")
            ResultOption.STRONG -> add(
                Severity.INFO,
                "Part terlemah di arah Z (antar-layer): orientasikan beban sejajar layer." +
                    if (v.chamberTemp > (f.base?.chamberTemp ?: 0)) " Chamber dinaikkan ke ${v.chamberTemp} °C untuk ikatan layer." else "",
            )
            ResultOption.SURFACE -> add(
                Severity.INFO,
                if (v.ironing != null) "Ironing hanya di permukaan atas datar; nonaktifkan untuk model tanpa permukaan atas datar."
                else "Ironing dimatikan: ${if (t.flexible) "material fleksibel" else "PETG"} mudah menempel di nozzle saat ironing. Coba \"Topmost surface\" setelah cetak uji bila atasnya datar.",
            )
            ResultOption.VASE -> add(Severity.INFO, "Aktifkan \"Spiral vase\" di slicer; model harus satu badan tertutup tanpa atap. Retraksi & z-hop tidak dipakai.")
            ResultOption.STANDARD -> Unit
        }
        if (f.category == FilamentCategory.SUPPORT) {
            add(Severity.INFO, "Material support: biasanya dipakai sebagai filamen support/antarmuka; pengaturan model mengikuti filamen utama.")
        }
        if (v.limitedFeatures.isNotEmpty()) {
            add(Severity.INFO, "Kecepatan ${v.limitedFeatures.joinToString()} diturunkan oleh MVS ${fmt(v.maxVolumetricSpeed)} mm³/s" +
                (t.speedCap?.let { " / batas material ±$it mm/s" } ?: "") + ".")
        }
        if (f.source == DataSource.GENERIC) {
            add(Severity.INFO, "Nilai dasar adalah rekomendasi umum (bukan nilai resmi Creality). Lakukan uji suhu & flow untuk merek Anda.")
        }
        if (v.nozzle != 0.4) {
            add(Severity.INFO, "PA dan MVS untuk nozzle ${nozzleLabel(v.nozzle)} mm diturunkan dari nilai 0.4 mm: jalankan kalibrasi PA & flow.")
        }
        return out
    }

    private fun w(nozzle: Double, factor: Double) = round2(nozzle * factor)
}

internal fun round1(x: Double) = (x * 10).roundToInt() / 10.0
internal fun round2(x: Double) = (x * 100).roundToInt() / 100.0
internal fun round3(x: Double) = (x * 1000).roundToInt() / 1000.0
private fun floor5(x: Double) = max(5, (floor(x / 5.0) * 5).toInt())
private fun floor5(x: Int) = floor5(x.toDouble())
private fun round10(x: Double) = ((x / 10.0).roundToInt() * 10)
private fun round10(x: Int) = round10(x.toDouble())
private fun round100(x: Double) = ((x / 100.0).roundToInt() * 100)

/** Format angka tanpa nol berlebih: 0.80 → "0.8", 23.0 → "23". */
fun fmt(x: Double): String {
    val s = "%.3f".format(java.util.Locale.US, x).trimEnd('0').trimEnd('.')
    return if (s == "-0") "0" else s
}
