package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.K2Pro
import java.io.Writer
import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Menulis G-code Klipper untuk K2 Pro (koordinat absolut, E relatif/M83).
 * Urutan awal mengikuti profil mesin Creality Print K2 Pro: makro START_PRINT, lalu garis purge di tepi depan plat.
 */
internal class GcodeWriter(
    private val s: SliceSettings,
    private val totalLayers: Int,
    /** Alat pertama (multi-warna); dipakai START_PRINT dan garis purge. */
    private val initialTool: Int = 0,
    /** Pemetaan alat multi-warna yang benar-benar dipakai (null = satu warna). */
    private val toolPlan: ToolPlan? = null,
    /**
     * Multi-warna: volume buangan (mm³) makro ganti filamen printer, baris = alat lama, kolom = alat baru
     * (`flush_volumes_matrix` Creality Print), dihitung [Slicer] dari [PurgeOptions.chuteBase] dan kekurangan
     * kapasitas infill/prime tower.
     */
    flushMatrix: IntArray? = null,
) {
    private val v = s.profile
    private val toolCount = toolPlan?.count?.takeIf { it > 1 } ?: 1
    private var tool = initialTool
    private val startPurge = s.purge.start
    private val wipe = s.purge.wipe
    private val toolFilament = DoubleArray(toolCount).also { it[initialTool.coerceIn(0, toolCount - 1)] = startPurge.filamentMm }
    private var toolChanges = 0
    private val flushMatrix: IntArray? = flushMatrix?.takeIf { toolCount > 1 && it.size == toolCount * toolCount }
    /** Total volume (mm³) yang dibuang makro printer di saluran belakang. */
    private var chuteMm3 = 0.0
    /** Posisi nozzle tidak pasti setelah makro ganti filamen: travel berikutnya selalu angkat Z. */
    private var afterChange = false
    private lateinit var out: Writer

    private val filamentArea = PI * (K2Pro.FILAMENT_DIAMETER / 2) * (K2Pro.FILAMENT_DIAMETER / 2)
    private var x = 150.0
    private var y = 0.0
    private var z = 1.0
    private var layerZ = 0.0
    /** Retraksi sebelum menunggu suhu di awal cetak (dikembalikan di garis purge atau jalur pertama). */
    private val startRetract = v.retractLength.coerceAtLeast(0.0)
    /** Tanpa garis purge awal, cetak dimulai dalam keadaan tertarik (dari header). */
    private var retracted = startPurge == StartPurge.OFF && startRetract > 0
    private val plan = s.calibration
    /** Panjang retraksi saat ini (bisa berubah per layer pada uji retraksi) & yang sedang ditarik. */
    private var retractLen = v.retractLength
    private var retractedBy = if (retracted) startRetract else 0.0
    /**
     * Jalur ekstrusi yang baru selesai dan nozzle masih di ujungnya: retraksi berikutnya menyapu balik di atasnya
     * (wipe) sehingga sisa lelehan tertinggal di garis itu, bukan menetes di tempat lain. Null = sudah berpindah.
     */
    private var wipeFrom: DoubleArray? = null
    private var nozzleTemp = v.nozzleTempFirstLayer
    /** PA terakhir yang dikirim lewat jalur/rencana kalibrasi (NaN = belum; nilai pertama selalu ditulis). */
    private var pressureAdvance = Double.NaN
    private var hopped = false
    private var fan = -1
    private var accel = -1
    /** ACCEL_TO_DECEL & SQUARE_CORNER_VELOCITY yang terakhir dikirim (-1 = belum/tidak diketahui). */
    private var decel = -1
    private var corner = -1
    private var feature: Feature? = null
    private var time = 0.0
    private var filament = startPurge.filamentMm
    private val featureMm = EnumMap<Feature, Double>(Feature::class.java)
    private var minX = Double.MAX_VALUE; private var minY = Double.MAX_VALUE
    private var maxX = -Double.MAX_VALUE; private var maxY = -Double.MAX_VALUE
    var slowedLayers = 0
    /** Layer yang lebih cepat dari waktu dingin profil karena waktu layer minimum diturunkan pengguna. */
    var hotLayers = 0
        private set

    fun attach(w: Writer) { out = w }

    // ---------- kecepatan & akselerasi ----------

    private fun normalSpeed(f: Feature, overhang: Int): Double = with(v.speeds) {
        when (f) {
            Feature.OUTER_WALL -> outerWall
            Feature.INNER_WALL -> innerWall
            Feature.OVERHANG_WALL -> min(outerWall, overhangSpeed(overhang))
            Feature.SPARSE -> sparseInfill
            Feature.SOLID, Feature.BOTTOM -> solidInfill
            Feature.TOP -> topSurface
            Feature.BRIDGE -> bridge
            Feature.SUPPORT -> support
            Feature.SUPPORT_INTERFACE -> supportInterface
            Feature.SKIRT, Feature.BRIM -> skirt
            Feature.IRONING -> v.ironing?.speed ?: IRONING_SPEED
            Feature.PRIME_TOWER -> min(innerWall, PRIME_TOWER_SPEED)
        }.toDouble()
    }

    private fun firstLayerSpeed(f: Feature): Double = with(v.speeds) {
        when (f) {
            Feature.SPARSE, Feature.SOLID, Feature.BOTTOM, Feature.TOP, Feature.BRIDGE -> firstLayerInfill
            Feature.SKIRT, Feature.BRIM -> min(skirt, firstLayer)
            else -> firstLayer
        }.toDouble()
    }

    /**
     * Kecepatan overhang bertingkat (Overhang speed di profil): 1 = 10–25 %, 2 = 25–50 %, 3 = 50–75 %, 4 = > 75 %
     * lebar garis menggantung. 0 = tingkat tidak diketahui (jalur lama/impor) → 50–75 %. Nilai 0 di profil = tanpa
     * perlambatan, seperti Creality Print.
     */
    private fun overhangSpeed(degree: Int): Int = with(v.overhangSpeeds) {
        val sp = when (degree) {
            1 -> from10to25
            2 -> from25to50
            3, 0 -> from50to75
            else -> from75to100
        }
        if (sp <= 0) v.speeds.outerWall else sp
    }

    /** Kecepatan (mm/s) untuk fitur di layer [i], dibatasi MVS dan batas mesin. [overhang] = tingkat gantung dinding. */
    fun speed(f: Feature, i: Int, w: Double, h: Double, overhang: Int = 0): Double {
        val normal = normalSpeed(f, overhang)
        var sp = when {
            i == 0 -> firstLayerSpeed(f)
            i < v.slowLayers -> {
                val t = i.toDouble() / v.slowLayers
                firstLayerSpeed(f) + (max(normal, firstLayerSpeed(f)) - firstLayerSpeed(f)) * t
            }
            else -> normal
        }
        val share = if (f == Feature.OUTER_WALL || f == Feature.TOP) 0.8 else 1.0
        val cap = v.maxVolumetricSpeed * share / (area(w, h) * flowFor(f))
        sp = min(sp, cap)
        return sp.coerceIn(5.0, K2Pro.MAX_SPEED.toDouble())
    }

    private fun accelFor(f: Feature?, i: Int): Int = with(v.accels) {
        if (i == 0) return if (f == null) firstLayerTravel else firstLayer
        when (f) {
            null -> travel
            Feature.OUTER_WALL, Feature.OVERHANG_WALL -> outerWall
            Feature.INNER_WALL -> innerWall
            Feature.TOP, Feature.IRONING -> topSurface
            Feature.SPARSE -> sparseInfill
            else -> normal
        }
    }

    private fun travelSpeed(i: Int) = if (i == 0) min(v.speeds.travel, 250).toDouble() else v.speeds.travel.toDouble()

    private fun flowFor(f: Feature) = v.flowRatio * when (f) {
        Feature.BRIDGE -> v.bridgeFlow
        Feature.IRONING -> (s.surface.ironingFlow ?: v.ironing?.flowPercent ?: 10).coerceIn(SurfaceOptions.FLOW_RANGE) / 100.0
        else -> 1.0
    }

    /** Luas penampang garis (persegi panjang bersisi bulat). */
    private fun area(w: Double, h: Double) = if (w <= h) PI * w * w / 4 else (w - h) * h + PI * h * h / 4

    // ---------- estimasi waktu ----------

    /** Pengali waktu percepatan + perlambatan terhadap simetris: (1/a + 1/(a·r)) / (2/a), r = perlambatan/akselerasi. */
    private val rampFactor = 0.5 + 0.5 * 100.0 / v.decelPercent.coerceIn(1, 100)

    private fun moveTime(d: Double, speed: Double, a: Int): Double {
        val acc = max(a, 100).toDouble()
        return if (d >= speed * speed / acc * rampFactor) d / speed + speed / acc * rampFactor else 2 * sqrt(d * rampFactor / acc)
    }

    private fun pathTime(p: ExtrusionPath, speed: Double, a: Int): Double {
        var len = 0.0
        var corners = 0
        val n = p.xy.size / 2
        for (k in 1 until n) {
            len += hypot(p.xy[2 * k] - p.xy[2 * k - 2], p.xy[2 * k + 1] - p.xy[2 * k - 1])
            if (k >= 2) {
                val ax = p.xy[2 * k - 2] - p.xy[2 * k - 4]; val ay = p.xy[2 * k - 1] - p.xy[2 * k - 3]
                val bx = p.xy[2 * k] - p.xy[2 * k - 2]; val by = p.xy[2 * k + 1] - p.xy[2 * k - 1]
                val la = hypot(ax, ay); val lb = hypot(bx, by)
                if (la > 1e-6 && lb > 1e-6) {
                    val cos = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1.0, 1.0)
                    if (acos(cos) > PI / 4) corners++
                }
            }
        }
        val acc = max(a, 100).toDouble()
        return len / speed + speed / acc * rampFactor * (1 + 0.5 * corners)
    }

    /** Perkiraan waktu layer pada kecepatan penuh (dipakai untuk kipas & perlambatan). */
    private fun estimateLayer(i: Int, h: Double, paths: List<ExtrusionPath>): Double {
        var t = 0.0
        var px = x; var py = y
        for (p in paths) {
            t += moveTime(hypot(p.xy[0] - px, p.xy[1] - py), travelSpeed(i), accelFor(null, i))
            t += pathTime(p, speed(p.feature, i, p.width, h, p.overhang), accelFor(p.feature, i))
            px = p.xy[p.xy.size - 2]; py = p.xy[p.xy.size - 1]
        }
        return t
    }

    private fun fanFor(i: Int, layerTime: Double): Int = when {
        i < v.noFanFirstLayers -> 0
        layerTime <= v.slowDownLayerTime -> v.fanMax
        layerTime > v.fanMinLayerTime -> if (v.keepFanAlwaysOn) v.fanMin else 0
        else -> {
            val span = (v.fanMinLayerTime - v.slowDownLayerTime).coerceAtLeast(1)
            val f = (layerTime - v.slowDownLayerTime) / span
            (v.fanMax + (v.fanMin - v.fanMax) * f).roundToInt()
        }
    }.coerceIn(0, 100)

    // ---------- penulisan ----------

    fun writeLayer(i: Int, layerTop: Double, h: Double, paths: List<ExtrusionPath>, safe: TravelGuard?) {
        val base = estimateLayer(i, h, paths)
        if (i > 0 && plan?.speedAt == null && v.minLayerTime < v.slowDownLayerTime && base > 0 && base < v.slowDownLayerTime) hotLayers++
        val factor = if (base > 0 && base < v.minLayerTime && i > 0 && plan?.speedAt == null) {
            slowedLayers++
            max(base / v.minLayerTime, 0.15)
        } else 1.0
        val sb = StringBuilder(64 * 1024)
        sb.append(";LAYER_CHANGE\n;Z:").append(num(layerTop, 3)).append("\n;HEIGHT:").append(num(h, 3)).append('\n')
        sb.append("SET_PRINT_STATS_INFO CURRENT_LAYER=").append(i + 1).append('\n')
        if (i == 1) {
            if (v.nozzleTemp != v.nozzleTempFirstLayer) sb.append("M104 S").append(v.nozzleTemp).append('\n')
            if (v.bedTemp != v.bedTempFirstLayer) sb.append("M140 S").append(v.bedTemp).append('\n')
            nozzleTemp = v.nozzleTemp
        }
        if (plan != null) {
            plan.temperatureAt?.let { f ->
                val t = f(layerTop)
                if (i > 0 && t != nozzleTemp) {
                    sb.append("M104 S").append(t).append(" ; calibration\n")
                    nozzleTemp = t
                }
            }
            plan.retractionAt?.let { retractLen = it(layerTop).coerceAtLeast(0.0) }
        }
        if (i == v.noFanFirstLayers && v.auxFan > 0) sb.append("M106 P2 S").append(pwm(v.auxFan)).append(" ; auxiliary fan\n")
        setFan(sb, fanFor(i, base))
        layerZ = layerTop
        var firstMove = true
        val layerFan = fan
        for (p in paths) {
            val sx = p.xy[0]; val sy = p.xy[1]
            if (p.tool != tool && toolCount > 1) toolChange(sb, p.tool, layerTop)
            if (p.spiral) {
                // Mode vas: tanpa retraksi; mulai dari Z layer sebelumnya lalu naik sepanjang kontur.
                val startZ = layerTop - h
                if (firstMove && abs(z - startZ) > 1e-6) {
                    unretractIfNeeded(sb)
                    sb.append("G1 Z").append(num(startZ, 3)).append(" F600\n"); z = startZ
                }
                if (hypot(sx - x, sy - y) > 2.0) travel(sb, sx, sy, i, null, force = true) else if (hypot(sx - x, sy - y) > 1e-4) {
                    sb.append("G1 X").append(num(sx, 3)).append(" Y").append(num(sy, 3)).append('\n'); x = sx; y = sy
                }
            } else if (firstMove) {
                retract(sb)
                val hop = v.zHop
                sb.append("G1 Z").append(num(layerTop + hop, 3)).append(" F600\n")
                z = layerTop + hop
                hopped = hop > 0
                travel(sb, sx, sy, i, null, force = true)
            } else {
                // Menuju awal dinding luar: selalu tarik filamen dulu (kecuali dinding yang bersebelahan), supaya lelehan
                // selama perjalanan tidak menempel di permukaan luar sebagai gumpalan seam.
                val toOuter = (p.feature == Feature.OUTER_WALL || p.feature == Feature.OVERHANG_WALL) && hypot(sx - x, sy - y) > OUTER_RETRACT_TRAVEL
                travel(sb, sx, sy, i, safe, force = afterChange || toOuter)
            }
            afterChange = false
            firstMove = false
            if (hopped || abs(z - layerTop) > 1e-6 && !p.spiral) {
                sb.append("G1 Z").append(num(layerTop, 3)).append(" F600\n"); z = layerTop; hopped = false
            }
            unretractIfNeeded(sb)
            if (feature != p.feature) {
                sb.append(";TYPE:").append(p.feature.comment).append('\n')
                feature = p.feature
            }
            sb.append(";WIDTH:").append(num(p.width, 3)).append('\n')
            setMotion(sb, accelFor(p.feature, i), cornerFor(p.feature, i))
            val boost = (p.feature == Feature.OVERHANG_WALL || p.feature == Feature.BRIDGE) && i >= v.noFanFirstLayers
            if (boost && v.overhangFan > layerFan) setFan(sb, v.overhangFan) else if (fan != layerFan) setFan(sb, layerFan)
            val pa = p.pressureAdvance ?: plan?.pressureAdvanceAt?.invoke(sx, sy, layerTop)
            if (pa != null && (pressureAdvance.isNaN() || abs(pa - pressureAdvance) > 1e-9)) {
                sb.append("SET_PRESSURE_ADVANCE ADVANCE=").append(num(pa, 4)).append('\n')
                pressureAdvance = pa
            }
            val forced = p.speed ?: if (i > 0) plan?.speedAt?.invoke(sx, sy, layerTop) else null
            val sp = forced?.coerceIn(5.0, K2Pro.MAX_SPEED.toDouble()) ?: max(speed(p.feature, i, p.width, h, p.overhang) * factor, if (factor < 1) 10.0 else 5.0)
            extrude(sb, p, h, sp, layerTop)
            time += pathTime(p, sp, accelFor(p.feature, i))
        }
        if (fan != layerFan) setFan(sb, layerFan)
        out.write(sb.toString())
    }

    private fun travel(sb: StringBuilder, tx: Double, ty: Double, i: Int, safe: TravelGuard?, force: Boolean) {
        val d = hypot(tx - x, ty - y)
        if (d < 1e-4) return
        val inside = !force && (d <= 1.0 || safe != null && safe.inside(x, y, tx, ty))
        if (!inside) {
            retract(sb)
            if (!hopped && v.zHop > 0) {
                sb.append("G1 Z").append(num(layerZ + v.zHop, 3)).append(" F600\n"); z = layerZ + v.zHop; hopped = true
            }
        }
        setMotion(sb, accelFor(null, i), cornerFor(null, i))
        val sp = travelSpeed(i)
        val from = hypot(tx - x, ty - y)
        sb.append("G1 X").append(num(tx, 3)).append(" Y").append(num(ty, 3)).append(" F").append((sp * 60).roundToInt()).append('\n')
        time += moveTime(from, sp, accelFor(null, i))
        x = tx; y = ty
        wipeFrom = null
    }

    private fun extrude(sb: StringBuilder, p: ExtrusionPath, h: Double, sp: Double, layerTop: Double) {
        val perMm = area(p.width, h) * flowFor(p.feature) / filamentArea
        val flowAt = plan?.flowAt
        val n = p.xy.size / 2
        var total = 0.0
        if (p.spiral) for (k in 1 until n) total += hypot(p.xy[2 * k] - p.xy[2 * k - 2], p.xy[2 * k + 1] - p.xy[2 * k - 1])
        var run = 0.0
        val f = (sp * 60).roundToInt()
        var first = true
        for (k in 1 until n) {
            val nx = p.xy[2 * k]; val ny = p.xy[2 * k + 1]
            val len = hypot(nx - x, ny - y)
            if (len < 1e-4) continue
            val e = len * perMm * (flowAt?.invoke((x + nx) / 2, (y + ny) / 2) ?: 1.0)
            sb.append("G1 X").append(num(nx, 3)).append(" Y").append(num(ny, 3))
            if (p.spiral && total > 0) {
                run += len
                z = layerTop - h + h * (run / total)
                sb.append(" Z").append(num(z, 3))
            }
            sb.append(" E").append(num(e, 5))
            if (first) { sb.append(" F").append(f); first = false }
            sb.append('\n')
            x = nx; y = ny
            filament += e
            toolFilament[tool] += e
            featureMm[p.feature] = (featureMm[p.feature] ?: 0.0) + len
            minX = min(minX, nx); maxX = max(maxX, nx); minY = min(minY, ny); maxY = max(maxY, ny)
        }
        // Uji kalibrasi retraksi: tanpa wipe agar tiap pita hanya berbeda panjang retraksinya.
        wipeFrom = if (v.wipe && !p.spiral && p.xy.size >= 4 && plan?.retractionAt == null) p.xy else null
    }

    /**
     * Ganti filamen K2 (change_filament_gcode profil K2 Creality Print/OrcaSlicer) lalu `T<n>`:
     * makro firmware memotong filamen, menarik, memuat slot CFS baru, dan membuang sisa lewat saluran belakang.
     */
    private fun toolChange(sb: StringBuilder, to: Int, layerTop: Double) {
        retract(sb)
        sb.append("; CHANGE_FILAMENT T").append(tool).append(" -> T").append(to).append('\n')
        sb.append("G2 Z").append(num(layerTop + 0.4, 3)).append(" I0.86 J0.86 P1 F10000 ; spiral lift a little from second lift\n")
        sb.append("G1 X0 Y160 F30000\n")
        sb.append("G1 Z").append(num(layerTop, 3)).append(" F600\n")
        sb.append('T').append(to).append('\n')
        x = 0.0; y = 160.0; z = layerTop
        hopped = false
        // Firmware membuang filamen pada suhu maksimum material lalu memasang lagi target lama (M104, tanpa menunggu).
        // Slicer tidak pernah mengubah suhu: target awal dipasang lagi tanpa menunggu (M109 membuat nozzle diam
        // sementara lelehan keluar sendiri). Filamen langsung ditarik sehingga tidak ada yang menetes selama lap &
        // perjalanan ke model; cetak langsung lanjut, dimulai dari infill/dinding dalam yang menyerap sisa warna lama
        // dan sisa panas.
        sb.append("M104 S").append(nozzleTemp).append(" ; tetap di suhu target awal\nM83\n")
        retracted = false
        retractedBy = 0.0
        retract(sb)
        if (wipe) {
            // Urutan makro firmware K2 sendiri (RESUME): ke posisi saluran, lalu lap di sikat silikon.
            // Z diangkat dulu agar tidak menyeret model.
            sb.append("; WIPE_NOZZLE\nG90\nG1 Z").append(num(layerTop + WIPE_LIFT, 3)).append(" F600\n")
            sb.append("BOX_GO_TO_EXTRUDE_POS\nBOX_NOZZLE_CLEAN\nG90\nM83\n")
            x = WIPE_EXIT[0]; y = WIPE_EXIT[1]; z = layerTop + WIPE_LIFT
            hopped = true
            time += WIPE_SECONDS
        }
        feature = null
        fan = -1
        accel = -1
        decel = -1
        corner = -1
        afterChange = true
        time += TOOL_CHANGE_SECONDS
        toolChanges++
        chuteMm3 += flushMatrix?.getOrNull(tool * toolCount + to) ?: 0
        tool = to
    }

    /**
     * Tarik filamen sebelum nozzle berhenti/pindah agar tidak ada lelehan yang keluar dan terbawa ke dinding.
     * Bila nozzle masih di ujung jalur ekstrusi: wipe while retracting (profil: 70 % ditarik di tempat, 30 % sambil
     * menyapu balik [WIPE_DISTANCE] mm di atas garis yang baru dicetak).
     */
    private fun retract(sb: StringBuilder) {
        val path = wipeFrom
        wipeFrom = null
        if (retracted || retractLen <= 0) return
        val route = path?.let { wipeRoute(it) }
        if (route == null) {
            sb.append("G1 E-").append(num(retractLen, 3)).append(" F").append(v.retractSpeed * 60).append('\n')
            time += retractLen / v.retractSpeed
        } else {
            val before = retractLen * RETRACT_BEFORE_WIPE
            val during = retractLen - before
            val total = route.last()
            sb.append("; WIPE_START\nG1 E-").append(num(before, 3)).append(" F").append(v.retractSpeed * 60).append('\n')
            // Laju tarik selama wipe tidak melebihi kecepatan retraksi.
            val sp = min(v.speeds.travel * 0.8, total * v.retractSpeed / max(during, 1e-6)).coerceAtLeast(10.0)
            val f = (sp * 60).roundToInt()
            var walked = 0.0
            for (k in 0 until (route.size - 1) / 3) {
                val nx = route[3 * k]; val ny = route[3 * k + 1]; val at = route[3 * k + 2]
                val e = during * (at - walked) / total
                walked = at
                sb.append("G1 X").append(num(nx, 3)).append(" Y").append(num(ny, 3)).append(" E-").append(num(e, 5))
                if (k == 0) sb.append(" F").append(f)
                sb.append('\n')
                x = nx; y = ny
            }
            sb.append("; WIPE_END\n")
            time += before / v.retractSpeed + total / sp
        }
        retracted = true
        retractedBy = retractLen
    }

    /**
     * Titik-titik wipe: mundur menyusuri [path] dari ujungnya (posisi nozzle) sejauh [WIPE_DISTANCE] mm.
     * Hasil: x, y, jarak kumulatif per titik, lalu total jarak di elemen terakhir. Null bila nozzle tidak di ujung jalur.
     */
    private fun wipeRoute(path: DoubleArray): DoubleArray? {
        var k = path.size / 2 - 1
        if (k < 1 || hypot(path[2 * k] - x, path[2 * k + 1] - y) > 0.01) return null
        val out = DoubleList()
        var cx = x; var cy = y
        var walked = 0.0
        while (k > 0 && walked < WIPE_DISTANCE - 1e-6) {
            val ax = path[2 * k - 2]; val ay = path[2 * k - 1]
            val seg = hypot(ax - cx, ay - cy)
            if (seg < 1e-6) { k--; continue }
            val rest = WIPE_DISTANCE - walked
            if (seg >= rest) {
                cx += (ax - cx) * rest / seg; cy += (ay - cy) * rest / seg
                walked = WIPE_DISTANCE
            } else {
                cx = ax; cy = ay
                walked += seg
                k--
            }
            out.add(cx); out.add(cy); out.add(walked)
        }
        if (walked < WIPE_MIN) return null
        out.add(walked)
        return out.toArray()
    }

    private fun unretractIfNeeded(sb: StringBuilder) {
        if (!retracted) return
        sb.append("G1 E").append(num(retractedBy, 3)).append(" F").append(v.retractSpeed * 60).append('\n')
        time += retractedBy / v.retractSpeed
        retracted = false
    }

    private fun setFan(sb: StringBuilder, percent: Int) {
        if (percent == fan) return
        fan = percent
        sb.append("M106 S").append(pwm(percent)).append('\n')
    }

    /**
     * Akselerasi (M204), lalu perlambatan & kecepatan belok pojok (SET_VELOCITY_LIMIT firmware K2). M204 menghitung
     * ulang ACCEL_TO_DECEL di firmware, jadi keduanya dikirim lagi setiap kali akselerasi berubah. Perlambatan lebih
     * halus dari akselerasi membuat tekanan lelehan tidak anjlok saat mengerem ke pojok, sehingga pojok & ujung garis
     * tetap terisi pada kecepatan tinggi; kecepatan garis lurus tidak berubah.
     */
    private fun setMotion(sb: StringBuilder, a: Int, scv: Int) {
        val clamped = a.coerceIn(100, K2Pro.MAX_ACCEL)
        val changed = clamped != accel
        if (changed) {
            accel = clamped
            sb.append("M204 S").append(clamped).append('\n')
        }
        val d = max(100, (clamped * v.decelPercent / 100.0).roundToInt())
        val c = scv.coerceIn(K2Pro.CORNER_RANGE)
        if (changed || d != decel || c != corner) {
            decel = d
            corner = c
            sb.append("SET_VELOCITY_LIMIT ACCEL_TO_DECEL=").append(d).append(" SQUARE_CORNER_VELOCITY=").append(c).append('\n')
        }
    }

    private fun cornerFor(f: Feature?, i: Int): Int = with(v.jerks) {
        if (i == 0) return firstLayer
        when (f) {
            null -> travel
            Feature.OUTER_WALL, Feature.OVERHANG_WALL -> outerWall
            Feature.INNER_WALL -> innerWall
            Feature.TOP, Feature.IRONING -> topSurface
            Feature.SPARSE, Feature.SOLID, Feature.BOTTOM -> infill
            else -> default
        }
    }

    private fun pwm(percent: Int) = (percent.coerceIn(0, 100) * 255 / 100.0).roundToInt()

    // ---------- header & footer ----------

    fun stats(): SliceStats {
        val mm = filament
        val gramsPerMm = filamentArea * s.profile.filament.traits.density / 1000.0
        val grams = mm * gramsPerMm
        val multi = toolCount > 1
        return SliceStats(
            layers = totalLayers,
            printSeconds = time + startPurge.seconds,
            filamentMm = mm,
            filamentGrams = grams,
            minX = minX, minY = minY, maxX = maxX, maxY = maxY, maxZ = layerZ,
            featureMm = featureMm.toMap(),
            toolFilamentMm = if (multi) toolFilament.toList() else emptyList(),
            toolFilamentGrams = if (multi) toolFilament.map { it * gramsPerMm } else emptyList(),
            toolChanges = toolChanges,
            chuteFilamentMm = chuteMm3 / filamentArea,
        )
    }

    /** "a, b, c" per alat bila multi-warna, selain itu satu angka. */
    private fun perTool(st: SliceStats, grams: Boolean): String {
        val list = if (grams) st.toolFilamentGrams else st.toolFilamentMm
        return if (list.size > 1) list.joinToString(", ") { num(it, 2) } else num(if (grams) st.filamentGrams else st.filamentMm, 2)
    }

    fun header(st: SliceStats, firstLayer: DoubleArray, model: String, extra: List<String> = emptyList()): String {
        val p = s.profile
        val chamberHeat = p.chamberTemp > K2Pro.CHAMBER_FAN_ONLY_MAX
        return buildString {
            append("; HEADER_BLOCK_START\n")
            append("; generated by FilaTune K2 ").append(s.appVersion).append(" (slicer internal, tidak berafiliasi dengan Creality)\n")
            append("; total layer number: ").append(st.layers).append('\n')
            append("; estimated printing time (normal mode) = ").append(duration(st.printSeconds)).append('\n')
            append("; filament used [mm] = ").append(perTool(st, grams = false)).append('\n')
            append("; filament used [g] = ").append(perTool(st, grams = true)).append('\n')
            if (toolCount > 1) {
                append("; total filament used [g] = ").append(num(st.filamentGrams, 2)).append('\n')
                append("; total filament change = ").append(st.toolChanges).append('\n')
            }
            append("; HEADER_BLOCK_END\n\n")
            append("; model = ").append(model.replace('\n', ' ')).append('\n')
            append("; filament = ").append(p.filament.name).append(" (").append(p.filament.category.name).append(")\n")
            append("; nozzle_diameter = ").append(num(p.nozzle, 2)).append('\n')
            append("; quality = ").append(p.option.label).append('\n')
            append("; layer_height = ").append(num(p.layerHeight, 3)).append('\n')
            append("; initial_layer_height = ").append(num(p.firstLayerHeight, 3)).append('\n')
            append("; sparse_infill_density = ").append(s.infillPercentOverride ?: p.infillPercent).append("%\n")
            toolPlan?.takeIf { it.count > 1 }?.let { tp ->
                // Kunci yang sama dengan blok konfigurasi Creality Print. Firmware K2 membaca warna, matriks
                // buangan, dan kecepatan buang dari file ini saat menjalankan T0..Tn (ganti filamen lewat CFS).
                fun clean(v: String) = v.filterNot { it.isWhitespace() || it == ';' || it == ',' }
                val colours = tp.tools.joinToString(";") { clean(it.color) }
                val perTool = { v: Any -> List(tp.count) { v.toString() }.joinToString(",") }
                append("; printer_model = Creality K2 Pro\n")
                append("; default_filament_colour = ").append(colours).append('\n')
                append("; filament_colour = ").append(colours).append('\n')
                append("; filament_type = ").append(tp.tools.joinToString(";") { clean(it.type).ifBlank { "PLA" } }).append('\n')
                append("; filament_slot = ").append(tp.tools.joinToString(";") { it.slot }).append('\n')
                append("; nozzle_temperature = ").append(perTool(p.nozzleTemp)).append('\n')
                append("; nozzle_temperature_initial_layer = ").append(perTool(p.nozzleTempFirstLayer)).append('\n')
                append("; filament_max_volumetric_speed = ").append(perTool(num(p.maxVolumetricSpeed, 1))).append('\n')
                append("; nozzle_volume = ").append(PurgeOptions.NOZZLE_VOLUME.roundToInt()).append('\n')
                append("; flush_multiplier = 1\n")
                // Firmware mengambil teks sesudah '=' sampai ';' berikutnya: baris setelahnya harus komentar.
                append("; flush_volumes_matrix = ").append(flushMatrix?.joinToString(",") ?: "0").append('\n')
            }
            for (line in extra) append("; ").append(line).append('\n')
            append("; SET PRINT AREA MIN AND MAX COORDINATES TO ENABLE ADAPTIVE PROBING\n")
            if (firstLayer[0] <= firstLayer[2]) {
                append("; MINX = ").append(num(firstLayer[0], 2)).append('\n')
                append("; MINY = ").append(num(firstLayer[1], 2)).append('\n')
                append("; MAXX = ").append(num(firstLayer[2], 2)).append('\n')
                append("; MAXY = ").append(num(firstLayer[3], 2)).append('\n')
            }
            append("M140 S0\nM104 S0\n")
            if (chamberHeat) append("M141 S").append(p.chamberTemp).append(" ; chamber heater\n")
            append("START_PRINT EXTRUDER_TEMP=").append(p.nozzleTempFirstLayer)
                .append(" BED_TEMP=").append(p.bedTempFirstLayer)
                .append(" CHAMBER_TEMP=").append(p.chamberTemp).append('\n')
            // Seperti profil resmi K2: G-code memakai alat T0..Tn (filamen proyek; satu warna = T0). Slot CFS
            // fisik dipetakan saat mulai cetak (colorMatch) atau dipakai spool holder.
            append('T').append(initialTool).append('\n')
            // Menunggu suhu: filamen ditarik dulu dan nozzle menunggu di atas saluran buangan (urutan START_PRINT),
            // lalu dilap, sehingga lelehan yang keluar selama menunggu tidak jatuh di plat atau terbawa ke model.
            append("M83\n")
            if (startRetract > 0) append("G1 E-").append(num(startRetract, 3)).append(" F").append(v.retractSpeed * 60).append(" ; tarik sebelum menunggu suhu\n")
            append("BOX_GO_TO_EXTRUDE_POS\n")
            append("M109 S").append(p.nozzleTempFirstLayer).append('\n')
            append("BOX_NOZZLE_CLEAN\n")
            append("M204 S2000\n")
            append("G1 Z3 F600\n")
            append("G90\nM83\n")
            val unretract = if (startRetract > 0) "G1 E" + num(startRetract, 3) + " F" + v.retractSpeed * 60 + "\n" else ""
            when (startPurge) {
                // Garis purge di tepi kiri & depan plat (sama dengan profil mesin K2 Pro).
                StartPurge.STANDARD -> {
                    append("G1 Y150 F12000\nG1 X0 F12000\nG1 Z0.2 F600\nG1 X0 Y150 F6000\n").append(unretract)
                    append("G1 X0 Y0 E15 F6000\nG1 X150 Y0 E15 F6000\nG92 E0\nG1 Z1 F600\n")
                }
                // Hemat: satu garis 60 mm di tepi kiri + ekor pendek di tepi depan (±8 mm filamen).
                StartPurge.ECO -> {
                    append("G1 Y60 F12000\nG1 X0 F12000\nG1 Z0.2 F600\n").append(unretract)
                    append("G1 X0 Y0 E6 F3000\nG1 X20 Y0 E2 F3000\nG1 X40 Y0 F6000\nG92 E0\nG1 Z1 F600\n")
                }
                // Tanpa garis: tetap tertarik; didorong kembali di awal jalur pertama model.
                StartPurge.OFF -> append("G92 E0\n")
            }
            if (p.pressureAdvance > 0) append("SET_PRESSURE_ADVANCE ADVANCE=").append(num(p.pressureAdvance, 4)).append('\n')
            append("M106 S0\n")
            append("SET_PRINT_STATS_INFO TOTAL_LAYER=").append(st.layers).append('\n')
        }
    }

    fun footer(st: SliceStats): String = buildString {
        append(";TYPE:Custom\n")
        if (!retracted && retractLen > 0) append("G1 E-").append(num(retractLen, 3)).append(" F").append(v.retractSpeed * 60).append('\n')
        append("M106 S0\n")
        append("SET_VELOCITY_LIMIT ACCEL_TO_DECEL=").append(K2Pro.FIRMWARE_ACCEL_TO_DECEL)
            .append(" SQUARE_CORNER_VELOCITY=").append(K2Pro.FIRMWARE_CORNER_VELOCITY).append(" ; nilai bawaan printer\n")
        append("END_PRINT\n")
        append("; filament used [mm] = ").append(perTool(st, grams = false)).append('\n')
        append("; filament used [g] = ").append(perTool(st, grams = true)).append('\n')
        append("; total filament used [g] = ").append(num(st.filamentGrams, 2)).append('\n')
        append("; estimated printing time (normal mode) = ").append(duration(st.printSeconds)).append('\n')
    }

    companion object {
        /** Kecepatan ironing bila profil filamen tidak memakai ironing tetapi pengguna menyalakannya (mm/s). */
        const val IRONING_SPEED = 30
        /** Kecepatan maksimum prime tower (mm/s). */
        const val PRIME_TOWER_SPEED = 120
        /** Perkiraan lama satu ganti filamen CFS (potong, tarik, muat, buang sisa), detik. */
        const val TOOL_CHANGE_SECONDS = 86.0
        /** Wipe while retracting: jarak sapu balik (mm) & bagian retraksi sebelum wipe (profil "Wipe distance 1 mm", 70 %). */
        const val WIPE_DISTANCE = 1.0
        const val RETRACT_BEFORE_WIPE = 0.7
        /** Jalur lebih pendek dari ini tidak di-wipe (cukup retraksi biasa). */
        private const val WIPE_MIN = 0.2
        /** Travel ke awal dinding luar lebih jauh dari ini selalu dengan retraksi (mm). */
        private const val OUTER_RETRACT_TRAVEL = 1.0
        /** Perkiraan lama lap nozzle setelah ganti filamen (detik). */
        const val WIPE_SECONDS = 12.0
        private const val WIPE_LIFT = 0.4
        /** Perkiraan posisi nozzle sesudah lap (sikat silikon belakang K2 Pro). */
        val WIPE_EXIT = doubleArrayOf(162.0, 327.0)

        /** Perkiraan posisi nozzle sesudah ganti filamen (titik awal jalur berikutnya). */
        fun afterChange(wipe: Boolean): DoubleArray = if (wipe) WIPE_EXIT.copyOf() else doubleArrayOf(0.0, 160.0)

        fun duration(sec: Double): String {
            val t = sec.roundToInt()
            val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
            return if (h > 0) "${h}h ${m}m ${s}s" else "${m}m ${s}s"
        }

        /** Format angka cepat tanpa String.format; nol di belakang koma dibuang. */
        fun num(x: Double, decimals: Int): String {
            if (!x.isFinite()) return "0"
            val scale = POW[decimals]
            val r = Math.round(abs(x) * scale)
            val neg = x < 0 && r != 0L
            val ip = r / scale
            var fp = r % scale
            val sb = StringBuilder(16)
            if (neg) sb.append('-')
            sb.append(ip)
            if (fp != 0L) {
                var d = decimals
                while (fp % 10 == 0L) { fp /= 10; d-- }
                sb.append('.')
                val digits = fp.toString()
                repeat(d - digits.length) { sb.append('0') }
                sb.append(digits)
            }
            return sb.toString()
        }

        private val POW = longArrayOf(1, 10, 100, 1000, 10_000, 100_000, 1_000_000)
    }
}
