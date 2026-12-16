package com.filatune.k2.backend.calibration

import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.slicer.BrimMode
import com.filatune.k2.backend.slicer.CalibrationPlan
import com.filatune.k2.backend.slicer.ExtrusionPath
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.PathLayer
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceException
import com.filatune.k2.backend.slicer.SliceProgress
import com.filatune.k2.backend.slicer.SliceResult
import com.filatune.k2.backend.slicer.SliceSettings
import com.filatune.k2.backend.slicer.Slicer
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Uji kalibrasi seperti menu Calibration di Creality Print. Semuanya opsional. */
enum class CalibrationTest(val label: String, val group: String, val summary: String, val unit: String) {
    TEMPERATURE("Temperature tower", "Temperature", "Menara blok; suhu nozzle turun tiap blok 10 mm.", "°C"),
    FLOW_COARSE("Flow rate · Coarse", "Flow rate", "Petak-petak dengan flow berbeda (langkah besar).", "%"),
    FLOW_FINE("Flow rate · Fine", "Flow rate", "Petak dengan langkah 1% setelah hasil Coarse diterapkan.", "%"),
    PA_TOWER("Pressure advance · Tower", "Pressure advance", "Menara dinding tipis; PA naik tiap 1 mm.", ""),
    PA_LINE("Pressure advance · Line", "Pressure advance", "Garis lambat–cepat–lambat; PA berbeda tiap garis.", ""),
    RETRACTION("Retraction test", "Retraction", "Dua pilar; panjang retraksi naik tiap 1 mm.", "mm"),
    MAX_FLOW("Max volumetric speed", "Max flowrate", "Vas spiral; laju volume naik tiap 1 mm tinggi.", "mm³/s"),
    VFA("VFA speed tower", "VFA", "Menara; kecepatan dinding naik tiap blok 5 mm.", "mm/s"),
}

/** Rentang nilai uji: dari [start] ke [end] dengan langkah [step] (naik atau turun). */
data class CalibrationRange(val start: Double, val end: Double, val step: Double) {
    val count: Int get() = if (step <= 0) 1 else floor(abs(end - start) / step + 1e-6).toInt() + 1

    fun value(k: Int): Double {
        val raw = start + (if (end >= start) 1 else -1) * step * k.coerceIn(0, count - 1)
        return Math.round(raw * 10_000) / 10_000.0
    }
}

/** Satu nilai yang diuji dan di mana letaknya di hasil cetak. */
data class CalibrationBand(val index: Int, val value: Double, val where: String)

class CalibrationPrint(
    val test: CalibrationTest,
    val range: CalibrationRange,
    val result: SliceResult,
    val bands: List<CalibrationBand>,
    val notes: List<String>,
)

object Calibration {
    /** Batas input per uji: nilai minimum, maksimum, langkah UI, langkah terkecil, dan jumlah nilai maksimum. */
    data class Limits(val min: Double, val max: Double, val increment: Double, val minStep: Double, val maxCount: Int, val decimals: Int)

    fun limits(t: CalibrationTest): Limits = when (t) {
        CalibrationTest.TEMPERATURE -> Limits(150.0, 350.0, 5.0, 1.0, 15, 0)
        CalibrationTest.FLOW_COARSE, CalibrationTest.FLOW_FINE -> Limits(-30.0, 30.0, 1.0, 1.0, 15, 0)
        CalibrationTest.PA_TOWER, CalibrationTest.PA_LINE -> Limits(0.0, 0.3, 0.001, 0.001, 60, 3)
        CalibrationTest.RETRACTION -> Limits(0.0, 6.0, 0.1, 0.05, 40, 2)
        CalibrationTest.MAX_FLOW -> Limits(1.0, 60.0, 0.5, 0.5, 60, 1)
        CalibrationTest.VFA -> Limits(20.0, 500.0, 10.0, 5.0, 20, 0)
    }

    /** Rentang awal dari profil filamen yang dipilih. */
    fun defaults(t: CalibrationTest, v: ProfileValues): CalibrationRange = when (t) {
        CalibrationTest.TEMPERATURE -> {
            val r = v.filament.traits.nozzleRange
            val hi = min(r.last, round5(v.nozzleTemp + 15)).toDouble()
            val lo = max(r.first, round5(v.nozzleTemp - 15)).toDouble()
            CalibrationRange(hi, min(lo, hi), 5.0)
        }
        CalibrationTest.FLOW_COARSE -> CalibrationRange(-20.0, 20.0, 5.0)
        CalibrationTest.FLOW_FINE -> CalibrationRange(-5.0, 4.0, 1.0)
        CalibrationTest.PA_TOWER -> CalibrationRange(0.0, 0.08, 0.002)
        CalibrationTest.PA_LINE -> CalibrationRange(0.0, 0.1, 0.005)
        CalibrationTest.RETRACTION -> CalibrationRange(0.0, 2.0, 0.1)
        CalibrationTest.MAX_FLOW -> {
            val m = v.maxVolumetricSpeed
            CalibrationRange(max(2.0, floor(m * 0.6)), floor(m * 1.6), 1.0)
        }
        CalibrationTest.VFA -> CalibrationRange(40.0, 200.0, 20.0)
    }

    /** Masalah pada rentang (null = boleh dicetak). */
    fun validate(t: CalibrationTest, r: CalibrationRange): String? {
        val l = limits(t)
        return when {
            r.step < l.minStep - 1e-9 -> "Langkah minimal ${fmt(l.minStep, l.decimals)}."
            r.start < l.min - 1e-9 || r.start > l.max + 1e-9 || r.end < l.min - 1e-9 || r.end > l.max + 1e-9 ->
                "Nilai harus di antara ${fmt(l.min, l.decimals)} dan ${fmt(l.max, l.decimals)}."
            r.count < 2 -> "Butuh minimal 2 nilai untuk dibandingkan."
            r.count > l.maxCount -> "Terlalu banyak nilai (${r.count}). Maksimal ${l.maxCount}: perbesar langkah atau persempit rentang."
            else -> null
        }
    }

    /** Cara membaca hasil cetak uji. */
    fun guide(t: CalibrationTest): List<String> = when (t) {
        CalibrationTest.TEMPERATURE -> listOf(
            "Blok paling bawah dicetak dengan suhu awal; tiap blok 10 mm di atasnya memakai nilai berikutnya.",
            "Pilih blok dengan permukaan paling rapi, overhang 45° paling bersih, dan stringing paling sedikit.",
            "Masukkan suhu blok itu lalu terapkan sebagai suhu nozzle filamen ini.",
        )
        CalibrationTest.FLOW_COARSE, CalibrationTest.FLOW_FINE -> listOf(
            "Petak pertama memiliki sudut terpotong (pojok kiri depan); nomor petak berurutan ke kanan lalu ke belakang.",
            "Raba permukaan atas: pilih petak yang paling halus tanpa celah antar garis dan tanpa garis menumpuk.",
            "Flow baru = flow sekarang × (1 + persen petak/100). Lakukan Fine setelah hasil Coarse diterapkan.",
        )
        CalibrationTest.PA_TOWER -> listOf(
            "PA naik setiap 1 mm tinggi di atas alas. Ukur tinggi dengan jangka sorong dari plat.",
            "Lihat sudut menara: pilih tinggi dengan sudut paling tajam tanpa menggembung atau celah setelah sudut.",
            "PA = nilai pada tinggi itu (lihat tabel).",
        )
        CalibrationTest.PA_LINE -> listOf(
            "Garis dicetak dari depan ke belakang; garis pertama (paling depan) memakai PA awal. Tanda pendek di kiri setiap 5 garis.",
            "Bagian tengah tiap garis dicetak cepat. Pilih garis yang lebarnya paling rata di perpindahan lambat↔cepat.",
            "PA = nilai garis itu (lihat tabel).",
        )
        CalibrationTest.RETRACTION -> listOf(
            "Panjang retraksi naik setiap 1 mm tinggi pilar di atas alas.",
            "Pilih tinggi terendah di mana serat (stringing) di antara dua pilar hilang.",
            "Panjang retraksi = nilai pada tinggi itu. Jangan terlalu panjang (risiko macet).",
        )
        CalibrationTest.MAX_FLOW -> listOf(
            "Laju volume (mm³/s) naik setiap 1 mm tinggi di atas alas.",
            "Cari tinggi di mana dinding mulai kasar, tipis, atau berlubang (under-extrusion).",
            "Pakai nilai sedikit di bawah titik itu (±10%) sebagai Max volumetric speed.",
        )
        CalibrationTest.VFA -> listOf(
            "Kecepatan dinding naik setiap blok 5 mm di atas alas.",
            "Lihat pola garis vertikal halus (VFA) di dinding: catat blok dengan pola paling jelas.",
            "Hindari kecepatan itu; terapkan batas kecepatan dinding di bawah blok bermasalah.",
        )
    }

    /** Hasil yang bisa diterapkan dari nilai [chosen] (persen flow, suhu, PA, mm, mm³/s, atau mm/s). */
    fun describeApply(t: CalibrationTest, chosen: Double, v: ProfileValues): String = when (t) {
        CalibrationTest.TEMPERATURE -> "Suhu nozzle ${chosen.roundToInt()}°C"
        CalibrationTest.FLOW_COARSE, CalibrationTest.FLOW_FINE ->
            "Flow ratio ${fmt(v.flowRatio, 3)} × (1 ${if (chosen < 0) "−" else "+"} ${fmt(abs(chosen), 0)}%) = ${fmt(flowFrom(v, chosen), 3)}"
        CalibrationTest.PA_TOWER, CalibrationTest.PA_LINE -> "Pressure advance ${fmt(chosen, 3)}"
        CalibrationTest.RETRACTION -> "Retraksi ${fmt(chosen, 2)} mm"
        CalibrationTest.MAX_FLOW -> "Max volumetric speed ${fmt(chosen * 0.9, 1)} mm³/s (90% dari ${fmt(chosen, 1)})"
        CalibrationTest.VFA -> "Batas kecepatan dinding ${chosen.roundToInt()} mm/s"
    }

    fun flowFrom(v: ProfileValues, percent: Double) = Math.round(v.flowRatio * (1 + percent / 100) * 1000) / 1000.0

    // ---------------------------------------------------------------- pembuatan G-code

    private const val CX = K2Pro.BUILD_X / 2.0
    private const val CY = K2Pro.BUILD_Y / 2.0

    fun generate(
        t: CalibrationTest,
        r: CalibrationRange,
        base: ProfileValues,
        outDir: File,
        appVersion: String,
        progress: (SliceProgress) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): CalibrationPrint {
        validate(t, r)?.let { throw SliceException(it) }
        val n = r.count
        val notes = ArrayList<String>()
        val head = listOf("calibration = ${t.name.lowercase()} ${fmt(r.start, 4)}..${fmt(r.end, 4)} step ${fmt(r.step, 4)}")
        fun settings(v: ProfileValues, plan: CalibrationPlan, brim: BrimMode = BrimMode.AUTO) =
            SliceSettings(profile = v, brim = brim, appVersion = appVersion, calibration = CalibrationPlan(
                temperatureAt = plan.temperatureAt, pressureAdvanceAt = plan.pressureAdvanceAt, retractionAt = plan.retractionAt,
                speedAt = plan.speedAt, flowAt = plan.flowAt, header = head,
            ))
        fun slice(name: String, mesh: FloatArray, s: SliceSettings): SliceResult =
            Slicer(s).slice(Mesh(name, mesh), outDir, progress, cancelled)

        return when (t) {
            CalibrationTest.TEMPERATURE -> {
                val bandH = 10.0
                val mesh = FloatList()
                for (k in 0 until n) {
                    val z0 = (k * bandH).toFloat(); val z1 = z0 + bandH.toFloat()
                    // Blok dengan sisi kanan miring 45° (overhang) agar perbedaan suhu terlihat.
                    mesh += prismXZ(listOf(0f to z0, 24f to z0, 34f to z1, 0f to z1), 0f, 10f)
                }
                val first = r.value(0).roundToInt()
                val v = base.copy(nozzleTemp = first, nozzleTempFirstLayer = first, walls = 2, infillPercent = 15, spiralVase = false)
                val plan = CalibrationPlan(temperatureAt = { z -> r.value(floor((z - 1e-6) / bandH).toInt()).roundToInt() })
                val res = slice("temp-tower", translate(mesh.toArray(), CX - 17, CY - 5, 0f), settings(v, plan))
                CalibrationPrint(t, r, res, (0 until n).map { CalibrationBand(it, r.value(it), "Blok ${it + 1} dari bawah · Z ${fmt(it * bandH, 0)}–${fmt((it + 1) * bandH, 0)} mm") }, notes)
            }
            CalibrationTest.FLOW_COARSE, CalibrationTest.FLOW_FINE -> {
                val cols = if (n <= 9) 3 else 5
                val size = 20.0; val gap = 5.0; val height = 2.4f
                val rows = (n + cols - 1) / cols
                val x0 = CX - (cols * size + (cols - 1) * gap) / 2
                val y0 = CY - (rows * size + (rows - 1) * gap) / 2
                val rects = (0 until n).map { k ->
                    val c = k % cols; val rr = k / cols
                    val px = x0 + c * (size + gap); val py = y0 + rr * (size + gap)
                    doubleArrayOf(px, py, px + size, py + size)
                }
                val mesh = FloatList()
                rects.forEachIndexed { k, q ->
                    val a = q.map { it.toFloat() }
                    val poly = if (k == 0) {
                        // Petak pertama: sudut kiri depan terpotong sebagai penanda urutan.
                        listOf(a[0] + 5f to a[1], a[2] to a[1], a[2] to a[3], a[0] to a[3], a[0] to a[1] + 5f)
                    } else listOf(a[0] to a[1], a[2] to a[1], a[2] to a[3], a[0] to a[3])
                    mesh += prismXY(poly, 0f, height)
                }
                val v = base.copy(walls = 2, topLayers = max(base.topLayers, 5), spiralVase = false, infillPercent = max(base.infillPercent, 15))
                val plan = CalibrationPlan(flowAt = { x, y ->
                    val k = rects.indexOfFirst { q -> x >= q[0] - 1 && x <= q[2] + 1 && y >= q[1] - 1 && y <= q[3] + 1 }
                    if (k < 0) 1.0 else 1 + r.value(k) / 100
                })
                val res = slice(if (t == CalibrationTest.FLOW_COARSE) "flow-coarse" else "flow-fine", mesh.toArray(), settings(v, plan, BrimMode.OFF))
                CalibrationPrint(t, r, res, (0 until n).map { k ->
                    CalibrationBand(k, r.value(k), "Petak ${k + 1} · baris ${k / cols + 1} dari depan, kolom ${k % cols + 1} dari kiri")
                }, notes)
            }
            CalibrationTest.PA_TOWER -> {
                val baseH = 1.0
                val height = (baseH + n * 1.0).toFloat()
                val v = base.copy(walls = 2, infillPercent = 0, topLayers = 0, topShellMm = 0.0, bottomLayers = max(base.bottomLayers, 3), spiralVase = false)
                val plan = CalibrationPlan(pressureAdvanceAt = { _, _, z -> r.value(floor(z - baseH - 1e-6).toInt()) })
                val res = slice("pa-tower", SampleModels.box((CX - 20).toFloat(), (CY - 20).toFloat(), 0f, (CX + 20).toFloat(), (CY + 20).toFloat(), height), settings(v, plan))
                CalibrationPrint(t, r, res, (0 until n).map { CalibrationBand(it, r.value(it), "Tinggi ${fmt(baseH + it, 0)}–${fmt(baseH + it + 1, 0)} mm dari plat") }, notes)
            }
            CalibrationTest.PA_LINE -> {
                val w = base.widths.firstLayer
                val h = base.firstLayerHeight
                val fast = min(200.0, base.maxVolumetricSpeed / (w * h) * 0.9)
                val slow = max(15.0, fast * 0.2)
                val spacing = 4.0
                val left = CX - 50; val slowLen = 20.0; val fastLen = 60.0
                val y0 = CY - (n - 1) * spacing / 2
                val paths = ArrayList<ExtrusionPath>()
                val frameY0 = y0 - 3; val frameY1 = y0 + (n - 1) * spacing + 3
                // Garis bantu vertikal di batas bagian cepat, dan tanda setiap 5 garis.
                for (gx in listOf(left + slowLen, left + slowLen + fastLen)) {
                    paths += ExtrusionPath(Feature.OUTER_WALL, doubleArrayOf(gx, frameY0, gx, frameY1), w, speed = slow, pressureAdvance = r.value(0))
                }
                for (k in 0 until n step 5) {
                    val y = y0 + k * spacing
                    paths += ExtrusionPath(Feature.OUTER_WALL, doubleArrayOf(left - 8, y, left - 3, y), w, speed = slow, pressureAdvance = r.value(0))
                }
                for (k in 0 until n) {
                    val y = y0 + k * spacing
                    val pa = r.value(k)
                    val a = left; val b = left + slowLen; val c = b + fastLen; val d = c + slowLen
                    paths += ExtrusionPath(Feature.OUTER_WALL, doubleArrayOf(a, y, b, y), w, speed = slow, pressureAdvance = pa)
                    paths += ExtrusionPath(Feature.OUTER_WALL, doubleArrayOf(b, y, c, y), w, speed = fast, pressureAdvance = pa)
                    paths += ExtrusionPath(Feature.OUTER_WALL, doubleArrayOf(c, y, d, y), w, speed = slow, pressureAdvance = pa)
                }
                notes += "Kecepatan lambat ${slow.roundToInt()} mm/s, cepat ${fast.roundToInt()} mm/s (dibatasi max volumetric speed)."
                val s = settings(base, CalibrationPlan())
                val res = Slicer(s).writePaths("pa-line", listOf(PathLayer(h, h, paths)), outDir)
                CalibrationPrint(t, r, res, (0 until n).map { CalibrationBand(it, r.value(it), "Garis ${it + 1} dari depan") }, notes)
            }
            CalibrationTest.RETRACTION -> {
                val baseH = 0.8f
                val height = baseH + n.toFloat()
                val mesh = FloatList()
                mesh += SampleModels.box(0f, 0f, 0f, 50f, 10f, baseH)
                mesh += SampleModels.box(1f, 1f, baseH, 9f, 9f, height)
                mesh += SampleModels.box(41f, 1f, baseH, 49f, 9f, height)
                val v = base.copy(walls = 2, infillPercent = 15, spiralVase = false)
                val plan = CalibrationPlan(retractionAt = { z -> if (z <= baseH + 1e-6) base.retractLength else r.value(floor(z - baseH - 1e-6).toInt()) })
                val res = slice("retraction-test", translate(mesh.toArray(), CX - 25, CY - 5, 0f), settings(v, plan))
                CalibrationPrint(t, r, res, (0 until n).map { CalibrationBand(it, r.value(it), "Tinggi pilar ${it}–${it + 1} mm di atas alas") }, notes)
            }
            CalibrationTest.MAX_FLOW -> {
                val baseH = 1.0
                val height = (baseH + n * 1.0).toFloat()
                val v = base.copy(spiralVase = true, walls = 1, bottomLayers = max(base.bottomLayers, 3))
                val lw = v.widths.outerWall
                val plan = CalibrationPlan(speedAt = { _, _, z ->
                    val mvs = r.value(floor(z - baseH - 1e-6).toInt())
                    mvs / (lw * v.layerHeight * v.flowRatio)
                })
                val top = r.value(n - 1) / (lw * v.layerHeight * v.flowRatio)
                if (top > K2Pro.MAX_SPEED) notes += "Nilai di atas ${fmt(K2Pro.MAX_SPEED * lw * v.layerHeight, 1)} mm³/s melebihi kecepatan maksimum mesin; bagian atas memakai ${K2Pro.MAX_SPEED} mm/s."
                val cyl = SampleModels.cylinder(radius = 20f, height = height).tris
                val res = slice("max-flow", translate(cyl, CX.toFloat(), CY.toFloat(), 0f), settings(v, plan))
                CalibrationPrint(t, r, res, (0 until n).map { CalibrationBand(it, r.value(it), "Tinggi ${fmt(baseH + it, 0)}–${fmt(baseH + it + 1, 0)} mm dari plat") }, notes)
            }
            CalibrationTest.VFA -> {
                val baseH = 1.0
                val bandH = 5.0
                val height = (baseH + n * bandH).toFloat()
                val v = base.copy(walls = 2, infillPercent = 0, topLayers = 0, topShellMm = 0.0, bottomLayers = max(base.bottomLayers, 3), spiralVase = false)
                val cap = v.maxVolumetricSpeed / (v.widths.outerWall * v.layerHeight * v.flowRatio)
                if (r.value(n - 1) > cap) notes += "Kecepatan di atas ${cap.roundToInt()} mm/s melebihi max volumetric speed filamen ini; dinding bisa kurang ekstrusi di blok tersebut."
                val plan = CalibrationPlan(speedAt = { _, _, z -> r.value(floor((z - baseH - 1e-6) / bandH).toInt()) })
                val res = slice("vfa-tower", SampleModels.box((CX - 15).toFloat(), (CY - 15).toFloat(), 0f, (CX + 15).toFloat(), (CY + 15).toFloat(), height), settings(v, plan))
                CalibrationPrint(t, r, res, (0 until n).map { CalibrationBand(it, r.value(it), "Blok ${it + 1} · tinggi ${fmt(baseH + it * bandH, 0)}–${fmt(baseH + (it + 1) * bandH, 0)} mm") }, notes)
            }
        }
    }

    // ---------------------------------------------------------------- geometri

    /** Prisma dari poligon cembung di bidang XZ (urutan berlawanan jarum jam dilihat dari −Y), tebal Y [y0]..[y1]. */
    internal fun prismXZ(poly: List<Pair<Float, Float>>, y0: Float, y1: Float): FloatArray {
        val out = FloatList()
        val n = poly.size
        // Tutup depan (y0, normal −Y) dan belakang (y1, normal +Y): kipas dari titik 0.
        for (k in 1 until n - 1) {
            val a = poly[0]; val b = poly[k]; val c = poly[k + 1]
            out.add(a.first, y0, a.second, b.first, y0, b.second, c.first, y0, c.second)
            out.add(a.first, y1, a.second, c.first, y1, c.second, b.first, y1, b.second)
        }
        for (k in 0 until n) {
            val a = poly[k]; val b = poly[(k + 1) % n]
            out.add(a.first, y0, a.second, a.first, y1, a.second, b.first, y1, b.second)
            out.add(a.first, y0, a.second, b.first, y1, b.second, b.first, y0, b.second)
        }
        return out.toArray()
    }

    /** Prisma dari poligon cembung di bidang XY (berlawanan jarum jam dilihat dari atas), tinggi [z0]..[z1]. */
    internal fun prismXY(poly: List<Pair<Float, Float>>, z0: Float, z1: Float): FloatArray {
        val out = FloatList()
        val n = poly.size
        for (k in 1 until n - 1) {
            val a = poly[0]; val b = poly[k]; val c = poly[k + 1]
            out.add(a.first, a.second, z1, b.first, b.second, z1, c.first, c.second, z1)
            out.add(a.first, a.second, z0, c.first, c.second, z0, b.first, b.second, z0)
        }
        for (k in 0 until n) {
            val a = poly[k]; val b = poly[(k + 1) % n]
            out.add(a.first, a.second, z0, b.first, b.second, z0, b.first, b.second, z1)
            out.add(a.first, a.second, z0, b.first, b.second, z1, a.first, a.second, z1)
        }
        return out.toArray()
    }

    private fun translate(tris: FloatArray, dx: Double, dy: Double, dz: Float) = translate(tris, dx.toFloat(), dy.toFloat(), dz)

    private fun translate(tris: FloatArray, dx: Float, dy: Float, dz: Float): FloatArray {
        val out = tris.copyOf()
        var i = 0
        while (i < out.size) {
            out[i] += dx; out[i + 1] += dy; out[i + 2] += dz
            i += 3
        }
        return out
    }

    private fun round5(t: Int) = (t / 5.0).roundToInt() * 5

    fun fmt(x: Double, decimals: Int): String =
        if (decimals == 0) x.roundToInt().toString() else String.format(java.util.Locale.US, "%.${decimals}f", x)

    private class FloatList {
        private var a = FloatArray(1024)
        private var n = 0
        fun add(vararg v: Float) {
            if (n + v.size > a.size) a = a.copyOf(max(a.size * 2, n + v.size))
            v.copyInto(a, n)
            n += v.size
        }
        operator fun plusAssign(v: FloatArray) = add(*v)
        fun toArray() = a.copyOf(n)
    }
}
