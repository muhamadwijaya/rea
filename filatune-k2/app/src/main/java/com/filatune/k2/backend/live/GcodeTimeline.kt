package com.filatune.k2.backend.live

import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.Feature
import com.filatune.k2.backend.slicer.GcodeWriter
import java.io.File
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class GcodeException(message: String) : Exception(message)

/**
 * Semua gerakan satu file G-code secara berurutan, dengan perkiraan waktu mulai tiap gerakan.
 * Satu-satunya penafsir G-code untuk tampilan cetak live & simulasi: printer, simulasi, dan renderer
 * memakai indeks gerakan yang sama.
 *
 * Gerakan i berjalan dari titik i ke titik i+1 ([points] berisi xyz per titik, titik 0 = posisi awal).
 */
class GcodeTimeline internal constructor(
    internal val points: FloatArray,
    /** Ordinal [Feature] untuk gerakan ekstrusi, [TRAVEL] untuk gerak tanpa ekstrusi. */
    internal val kinds: ByteArray,
    /** Waktu mulai gerakan i (detik); `times[moveCount]` = durasi total. */
    internal val times: DoubleArray,
    /** Offset byte awal baris G-code gerakan i (untuk posisi baca printer Klipper). */
    internal val offsets: IntArray,
    /** Gerakan pertama tiap layer (layer 0 = layer pertama yang dicetak). */
    internal val layerFirst: IntArray,
    val layerZ: FloatArray,
    val fileSize: Long,
    val extrusionMoves: Int,
    /** Kotak jalur ekstrusi (mm). */
    val minX: Float, val minY: Float, val maxX: Float, val maxY: Float, val maxZ: Float,
    /** Jumlah gerakan di file (sebelum penggabungan). */
    val sourceMoves: Long = 0,
    /**
     * 0 = setiap gerakan file disimpan apa adanya. > 0 = file melebihi kapasitas memori, jadi gerakan berurutan
     * yang hampir segaris (simpangan ≤ nilai ini, mm) digabung menjadi satu untuk tampilan & simulasi.
     */
    val mergeTolerance: Float = 0f,
    /** Gerakan pertama tiap pergantian filamen (`T<n>`), naik; [toolIds] = filamen mulai gerakan itu. */
    internal val toolStart: IntArray = IntArray(0),
    internal val toolIds: ByteArray = ByteArray(0),
    /**
     * Warna filamen per alat dari header slicer ("#RRGGBB"; kunci `filament_colour`, cadangan
     * `default_filament_colour`/`extruder_colour`). Kosong bila file tidak mencantumkannya.
     */
    val filamentColors: List<String> = emptyList(),
) {
    val moveCount: Int get() = kinds.size
    val layerCount: Int get() = layerFirst.size
    val duration: Double get() = times[moveCount]

    fun isExtrusion(i: Int): Boolean = kinds[i] != TRAVEL
    fun feature(i: Int): Feature? = if (kinds[i] == TRAVEL) null else Feature.entries[kinds[i].toInt()]
    fun startTime(i: Int): Double = times[i]
    fun endTime(i: Int): Double = times[i + 1]
    fun offset(i: Int): Int = offsets[i]

    /** true = file berganti filamen (multi-warna). */
    val multiTool: Boolean get() = toolIds.any { it != toolIds[0] }

    /** Filamen yang benar-benar mengekstrusi di file ini, naik (minimal satu: alat 0). */
    val usedTools: IntArray by lazy {
        val used = BooleanArray(16)
        var change = 0
        var tool = 0
        for (i in 0 until moveCount) {
            while (change < toolStart.size && toolStart[change] <= i) { tool = toolIds[change].toInt(); change++ }
            if (kinds[i] != TRAVEL) used[tool] = true
        }
        val out = (0 until 16).filter { used[it] }.toIntArray()
        if (out.isEmpty()) intArrayOf(0) else out
    }

    /** Filamen (indeks alat 0..15) yang dipakai gerakan [i]; 0 sebelum perintah `T` pertama. */
    fun toolOf(i: Int): Int {
        var lo = 0; var hi = toolStart.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (toolStart[mid] <= i) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return if (ans < 0) 0 else toolIds[ans].toInt()
    }

    fun x(p: Int) = points[3 * p]
    fun y(p: Int) = points[3 * p + 1]
    fun z(p: Int) = points[3 * p + 2]

    /** Gerakan yang sedang berjalan pada waktu [t] (dijepit ke gerakan pertama/terakhir). [hint] = tebakan awal. */
    fun moveAt(t: Double, hint: Int = 0): Int {
        val n = moveCount
        if (n == 0) return 0
        if (t <= times[0]) return 0
        if (t >= times[n]) return n - 1
        var i = hint.coerceIn(0, n - 1)
        // Biasanya playhead maju beberapa gerakan per frame: jalan maju dulu, baru biner.
        if (times[i] <= t) {
            var steps = 0
            while (i < n - 1 && times[i + 1] <= t && steps < 64) { i++; steps++ }
            if (times[i + 1] > t) return i
        }
        var lo = 0; var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (times[mid] <= t) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** Bagian gerakan [i] yang sudah dijalani pada waktu [t] (0..1). */
    fun fraction(i: Int, t: Double): Float {
        val d = times[i + 1] - times[i]
        if (d <= 1e-9) return if (t >= times[i + 1]) 1f else 0f
        return ((t - times[i]) / d).coerceIn(0.0, 1.0).toFloat()
    }

    /** Posisi nozzle di gerakan [i] pada bagian [f]; hasil xyz di [out]. */
    fun position(i: Int, f: Float, out: FloatArray) {
        val a = 3 * i; val b = a + 3
        out[0] = points[a] + (points[b] - points[a]) * f
        out[1] = points[a + 1] + (points[b + 1] - points[a + 1]) * f
        out[2] = points[a + 2] + (points[b + 2] - points[a + 2]) * f
    }

    /** Layer (0-based) tempat gerakan [i] berada; -1 = sebelum layer pertama (mis. garis purge). */
    fun layerOf(i: Int): Int {
        var lo = 0; var hi = layerFirst.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (layerFirst[mid] <= i) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    /** Rentang gerakan [first, end) layer [l]. */
    fun layerStart(l: Int): Int = layerFirst[l]
    fun layerEnd(l: Int): Int = if (l + 1 < layerFirst.size) layerFirst[l + 1] else moveCount

    /**
     * Kotak objek [minX, minY, maxX, maxY, maxZ]: ekstrusi mulai layer pertama, tanpa garis purge/prime
     * di header (yang biasanya di tepi plat). Untuk membingkai kamera. Dihitung sekali (O(n)).
     */
    val objectBounds: FloatArray by lazy {
        val from = if (layerCount > 0) layerFirst[0] else 0
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var z1 = 0f
        for (i in from until moveCount) {
            if (kinds[i] == TRAVEL) continue
            for (p in i..i + 1) {
                val x = x(p); val y = y(p)
                if (x < x0) x0 = x; if (x > x1) x1 = x
                if (y < y0) y0 = y; if (y > y1) y1 = y
                if (z(p) > z1) z1 = z(p)
            }
        }
        if (x0 > x1) floatArrayOf(minX, minY, maxX, maxY, maxZ) else floatArrayOf(x0, y0, x1, y1, z1)
    }

    /** Gerakan terakhir yang barisnya dimulai di atau sebelum [offset] byte. */
    fun moveAtOffset(offset: Long): Int {
        if (moveCount == 0) return 0
        var lo = 0; var hi = moveCount - 1; var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (offsets[mid] <= offset) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    companion object {
        const val TRAVEL: Byte = 15
        const val MAX_FILE_BYTES = Int.MAX_VALUE.toLong()
        /** Puncak memori heap per gerakan saat membaca (array tumbuh, perencana waktu, salinan akhir). */
        private const val PEAK_BYTES_PER_MOVE = 80

        /**
         * Gerakan yang disimpan di memori, dari ukuran heap (512 MB → ± 2,7 juta). Tidak ada batas jumlah gerakan
         * file: di atas angka ini gerakan yang hampir segaris digabung (lihat [mergeTolerance]).
         */
        fun memoryBudget(): Int =
            (Runtime.getRuntime().maxMemory() * 0.4 / PEAK_BYTES_PER_MOVE).toLong().coerceIn(500_000L, 12_000_000L).toInt()

        fun parse(
            file: File,
            progress: (Float) -> Unit = {},
            cancelled: () -> Boolean = { false },
            budget: Int = memoryBudget(),
        ): GcodeTimeline {
            if (!file.isFile) throw GcodeException("File G-code tidak ditemukan.")
            val size = file.length()
            return file.inputStream().use { GcodeParser(size, progress, cancelled, budget).run(it) }
        }

        fun parse(
            input: InputStream,
            size: Long,
            progress: (Float) -> Unit = {},
            cancelled: () -> Boolean = { false },
            budget: Int = memoryBudget(),
        ): GcodeTimeline = GcodeParser(size, progress, cancelled, budget).run(input)
    }
}

/** Array primitif yang tumbuh dua kali lipat (tanpa boxing). */
private class FloatList(cap: Int) {
    var a = FloatArray(cap); var size = 0
    fun add(v: Float) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
    fun trimmed() = a.copyOf(size)
}

private class IntList(cap: Int) {
    var a = IntArray(cap); var size = 0
    fun add(v: Int) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
    fun trimmed() = a.copyOf(size)
}

private class ShortList(cap: Int) {
    var a = ShortArray(cap); var size = 0
    fun add(v: Short) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
}

private class ByteList(cap: Int) {
    var a = ByteArray(cap); var size = 0
    fun add(v: Byte) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
    fun trimmed() = a.copyOf(size)
}

/**
 * Pembaca G-code tingkat byte (offset byte tepat, tanpa alokasi per baris).
 * Dikenali: G0/G1/G2/G3 (busur dipecah), G4, G28, G90/G91, G92, M82/M83, M204, M220,
 * SET_VELOCITY_LIMIT ACCEL=, penanda layer ;LAYER_CHANGE / ;LAYER: / SET_PRINT_STATS_INFO CURRENT_LAYER=
 * / ; CHANGE_LAYER, jenis jalur ;TYPE: / ; FEATURE:. Waktu memakai perencana gaya Klipper (akselerasi
 * trapesium + kecepatan tikungan square_corner_velocity).
 */
private class GcodeParser(
    private val fileSize: Long,
    private val progress: (Float) -> Unit,
    private val cancelled: () -> Boolean,
    /** Gerakan maksimum di memori; bila tercapai, gerakan hampir segaris digabung dengan toleransi yang naik. */
    private var budget: Int,
) {
    private val points = FloatList(3 * 4096)
    private val kinds = ByteList(4096)
    private val offsets = IntList(4096)
    private val feeds = FloatList(4096)   // mm/s; < 0 = durasi tetap (detik) untuk gerak diam
    private val accels = FloatList(4096)
    /**
     * Gerakan gabungan: arah (sudut XY ter-kuantisasi) sub-segmen asli pertama & terakhir, agar kecepatan di
     * tikungan antar gerakan dihitung dari jalur asli, bukan dari tali busur. [NO_DIR] = pakai arah gerakan.
     */
    private val dirIn = ShortList(4096)
    private val dirOut = ShortList(4096)
    private val layerFirst = IntList(256)
    private val layerZ = FloatList(256)
    private val zFirst = IntList(256)
    private val zLayerZ = FloatList(256)
    private val toolStart = IntList(16)
    private val toolIds = ByteList(16)
    /** Alat dari `T<n>` yang berlaku mulai gerakan berikutnya; -1 = tidak ada pergantian tertunda. */
    private var pendingTool = -1
    /** Alat terakhir dari `T<n>`; -1 = belum ada. */
    private var currentTool = -1
    private var colors: List<String> = emptyList()
    /** Prioritas kunci warna yang sudah terbaca (2 = filament_colour, 1 = default_filament_colour, 0 = extruder_colour). */
    private var colorRank = -1

    private var x = K2Pro.BUILD_X / 2f
    private var y = K2Pro.BUILD_Y / 2f
    private var z = 10f
    private var e = 0.0
    private var feed = 50f
    private var accel = 5_000f
    private var speedFactor = 1f
    private var absXyz = true
    private var absE = true
    private var feature: Byte = Feature.INNER_WALL.ordinal.toByte()
    private var markers = false
    private var pendingLayer = false
    private var pendingZ = Float.NaN
    private var layerHasZ = false
    private var extrusions = 0
    private var minX = Float.MAX_VALUE; private var minY = Float.MAX_VALUE
    private var maxX = -Float.MAX_VALUE; private var maxY = -Float.MAX_VALUE; private var maxZ = 0f
    private var lineOffset = 0

    // Penggabungan gerakan (hanya bila file melebihi [budget]).
    private var tol = 0f
    private var sourceMoves = 0L
    /** Gerakan terakhir boleh diperpanjang oleh gerakan berikutnya. */
    private var runOpen = false
    /** Titik sudut (x, y) yang sudah ditelan gerakan terakhir; semuanya harus tetap ≤ [tol] dari segmen gabungan. */
    private val runPts = FloatArray(2 * MAX_RUN)
    private var runCount = 0

    // nilai parameter baris yang sedang dibaca
    private val has = BooleanArray(26)
    private val value = DoubleArray(26)

    fun run(input: InputStream): GcodeTimeline {
        if (fileSize > GcodeTimeline.MAX_FILE_BYTES) throw GcodeException("File G-code lebih dari 2 GB.")
        points.add(x); points.add(y); points.add(z)
        val buf = ByteArray(1 shl 16)
        val line = ByteArray(1024)
        var len = 0
        var pos = 0L
        var start = 0L
        var lastReport = -1
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            for (k in 0 until n) {
                val b = buf[k]
                if (b == '\n'.code.toByte()) {
                    lineOffset = start.toInt()
                    process(line, len)
                    len = 0
                    start = pos + 1
                } else if (b != '\r'.code.toByte() && len < line.size) {
                    line[len++] = b
                }
                pos++
            }
            if (cancelled()) throw kotlinx.coroutines.CancellationException("dibatalkan")
            if (fileSize > 0) {
                val pct = (pos * 100 / fileSize).toInt()
                if (pct != lastReport) { lastReport = pct; progress(min(1f, pos.toFloat() / fileSize)) }
            }
        }
        if (len > 0) { lineOffset = start.toInt(); process(line, len) }
        if (kinds.size == 0) throw GcodeException("Tidak ada gerakan G1/G0 di file ini.")
        if (extrusions == 0) throw GcodeException("File ini tidak berisi jalur ekstrusi.")
        val times = plan()
        // Penanda layer dari slicer lebih tepat (sama dengan hitungan layer printer); tanpa penanda, pakai Z.
        val useMarkers = markers && layerFirst.size > 0
        return GcodeTimeline(
            points.trimmed(), kinds.trimmed(), times, offsets.trimmed(),
            if (useMarkers) layerFirst.trimmed() else zFirst.trimmed(),
            if (useMarkers) layerZ.trimmed() else zLayerZ.trimmed(),
            fileSize = if (fileSize > 0) fileSize else pos,
            extrusionMoves = extrusions,
            minX = minX, minY = minY, maxX = maxX, maxY = maxY, maxZ = maxZ,
            sourceMoves = sourceMoves,
            mergeTolerance = tol,
            toolStart = toolStart.trimmed(),
            toolIds = toolIds.trimmed(),
            filamentColors = colors,
        )
    }

    // ---------- baris ----------

    private fun process(l: ByteArray, len: Int) {
        var i = 0
        while (i < len && (l[i] == ' '.code.toByte() || l[i] == '\t'.code.toByte())) i++
        if (i >= len) return
        val c = l[i].toInt().toChar()
        if (c == ';') { comment(l, i + 1, len); return }
        var end = i
        while (end < len && l[end] != ';'.code.toByte()) end++
        when (c) {
            'G', 'g' -> {
                val code = intAt(l, i + 1, end)
                // "G1" harus diikuti bukan-digit (G10, G11, G17 adalah perintah lain).
                when (code) {
                    0, 1 -> move(l, i + 1, end)
                    2, 3 -> arc(l, i + 1, end, clockwise = code == 2)
                    4 -> dwell(l, i + 1, end)
                    28 -> home(l, i + 1, end)
                    90 -> absXyz = true
                    91 -> absXyz = false
                    92 -> setPosition(l, i + 1, end)
                }
            }
            'M', 'm' -> when (intAt(l, i + 1, end)) {
                // Menunggu suhu di tengah cetak (mis. sesudah ganti filamen): printer diam sampai suhu stabil.
                109 -> if (layerFirst.size > 0 || zFirst.size > 0) addMove(x, y, z, GcodeTimeline.TRAVEL, -GcodeWriter.TEMP_SETTLE_SECONDS.toFloat())
                82 -> absE = true
                83 -> absE = false
                204 -> {
                    params(l, i + 1, end)
                    val a = when { has['S' - 'A'] -> value['S' - 'A']; has['P' - 'A'] -> value['P' - 'A']; else -> Double.NaN }
                    if (a.isFinite() && a > 0) accel = a.toFloat()
                }
                220 -> {
                    params(l, i + 1, end)
                    if (has['S' - 'A'] && value['S' - 'A'] > 0) speedFactor = (value['S' - 'A'] / 100.0).toFloat()
                }
            }
            'T', 't' -> {
                val t = intAt(l, i + 1, end)
                if (t >= 0) toolCommand(min(t, MAX_TOOL)) else klipper(l, i, end)
            }
            else -> klipper(l, i, end)
        }
    }

    /**
     * `T<n>`: filamen berikutnya. Pergantian sungguhan (bukan `T` pertama/sama) memakan waktu makro CFS
     * (potong, tarik, muat, buang) sehingga dicatat sebagai jeda diam: playhead live & print preview berhenti
     * selama ganti filamen dan warna baru muncul tepat saat printer mulai mencetaknya.
     */
    private fun toolCommand(t: Int) {
        val changes = currentTool >= 0 && currentTool != t
        currentTool = t
        pendingTool = t
        if (changes) addMove(x, y, z, GcodeTimeline.TRAVEL, -GcodeWriter.TOOL_CHANGE_SECONDS.toFloat())
    }

    /** Perintah gaya Klipper (NAMA PARAM=nilai). */
    private fun klipper(l: ByteArray, from: Int, end: Int) {
        if (startsWith(l, from, end, "SET_VELOCITY_LIMIT")) {
            val v = keyValue(l, from, end, "ACCEL=")
            if (v.isFinite() && v > 0) accel = v.toFloat()
        } else if (startsWith(l, from, end, "SET_PRINT_STATS_INFO")) {
            if (keyValue(l, from, end, "CURRENT_LAYER=").isFinite()) markLayer()
        } else if (startsWith(l, from, end, "BOX_NOZZLE_CLEAN")) {
            // Lap nozzle di sikat silikon (makro firmware K2).
            addMove(x, y, z, GcodeTimeline.TRAVEL, -GcodeWriter.WIPE_SECONDS.toFloat())
        }
    }

    private fun comment(l: ByteArray, from: Int, len: Int) {
        var i = from
        while (i < len && l[i] == ' '.code.toByte()) i++
        when {
            startsWith(l, i, len, "TYPE:") -> feature = featureOf(l, i + 5, len)
            startsWith(l, i, len, "FEATURE:") -> feature = featureOf(l, i + 8, len)
            startsWith(l, i, len, "LAYER_CHANGE") || startsWith(l, i, len, "CHANGE_LAYER") -> markLayer()
            startsWith(l, i, len, "LAYER:") -> markLayer()
            startsWith(l, i, len, "Z:") -> {
                val v = number(l, i + 2, len)
                if (v.isFinite()) { pendingZ = v.toFloat() }
            }
            startsWith(l, i, len, "FILAMENT_COLOUR") -> colorKey(l, i + 15, len, 2)
            startsWith(l, i, len, "DEFAULT_FILAMENT_COLOUR") -> colorKey(l, i + 23, len, 1)
            startsWith(l, i, len, "EXTRUDER_COLOUR") -> colorKey(l, i + 15, len, 0)
        }
    }

    /** `= #RRGGBB;#RRGGBB…` (pemisah `;` atau `,`). Disimpan bila ada warna sah dan kuncinya lebih diutamakan. */
    private fun colorKey(l: ByteArray, from: Int, len: Int, rank: Int) {
        if (rank <= colorRank) return
        var i = from
        while (i < len && l[i] == ' '.code.toByte()) i++
        if (i >= len || l[i] != '='.code.toByte()) return
        val list = String(l, i + 1, len - i - 1, Charsets.US_ASCII).split(';', ',').map { it.trim().trim('"') }
        val hex = Regex("^#?[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")
        if (list.none { hex.matches(it) }) return
        colors = list.map { v -> if (hex.matches(v)) "#" + v.removePrefix("#").take(6).uppercase() else "" }
        colorRank = rank
    }

    private fun markLayer() {
        markers = true
        pendingLayer = true
    }

    private fun featureOf(l: ByteArray, from: Int, len: Int): Byte {
        var i = from
        while (i < len && l[i] == ' '.code.toByte()) i++
        val s = String(l, i, len - i, Charsets.US_ASCII).trim().lowercase()
        val f = when {
            s.startsWith("outer wall") || s == "external perimeter" || s == "wall-outer" -> Feature.OUTER_WALL
            s.startsWith("overhang") -> Feature.OVERHANG_WALL
            s.startsWith("inner wall") || s == "perimeter" || s == "wall-inner" -> Feature.INNER_WALL
            s.startsWith("sparse infill") || s == "internal infill" || s == "fill" -> Feature.SPARSE
            s.startsWith("internal solid") || s == "solid infill" || s.startsWith("gap") || s == "skin" -> Feature.SOLID
            s.startsWith("top") -> Feature.TOP
            s.startsWith("bottom") -> Feature.BOTTOM
            s.contains("bridge") -> Feature.BRIDGE
            s.contains("support") && s.contains("interface") -> Feature.SUPPORT_INTERFACE
            s.contains("support") -> Feature.SUPPORT
            s.contains("prime tower") || s.contains("wipe tower") -> Feature.PRIME_TOWER
            s.startsWith("skirt") || s == "custom" || s.contains("prime") || s.contains("wipe") || s.contains("purge") -> Feature.SKIRT
            s.startsWith("brim") -> Feature.BRIM
            s.startsWith("ironing") -> Feature.IRONING
            else -> Feature.INNER_WALL
        }
        return f.ordinal.toByte()
    }

    // ---------- gerakan ----------

    private fun move(l: ByteArray, from: Int, end: Int) {
        params(l, from, end)
        if (has['F' - 'A']) { val f = value['F' - 'A']; if (f > 0) feed = (f / 60.0).toFloat() }
        var tx = x; var ty = y; var tz = z
        if (has['X' - 'A']) tx = if (absXyz) value['X' - 'A'].toFloat() else x + value['X' - 'A'].toFloat()
        if (has['Y' - 'A']) ty = if (absXyz) value['Y' - 'A'].toFloat() else y + value['Y' - 'A'].toFloat()
        if (has['Z' - 'A']) tz = if (absXyz) value['Z' - 'A'].toFloat() else z + value['Z' - 'A'].toFloat()
        val de = extrudeDelta()
        val moved = tx != x || ty != y || tz != z
        if (!moved) {
            // Retraksi / dorong filamen: gerak diam dengan durasi |E| / F.
            if (de != 0.0) addMove(x, y, z, GcodeTimeline.TRAVEL, -(abs(de) / max(feed * speedFactor, 1f)).toFloat())
            return
        }
        addSegment(tx, ty, tz, de)
    }

    private fun extrudeDelta(): Double {
        if (!has['E' - 'A']) return 0.0
        val v = value['E' - 'A']
        return if (absE && absXyz) {
            val d = v - e; e = v; d
        } else {
            e += v; v
        }
    }

    private fun addSegment(tx: Float, ty: Float, tz: Float, de: Double) {
        val dxy = (tx - x) * (tx - x) + (ty - y) * (ty - y)
        val extruding = de > 1e-6 && dxy > 1e-10
        val kind = if (extruding) feature else GcodeTimeline.TRAVEL
        val px = x; val py = y
        addMove(tx, ty, tz, kind, feed * speedFactor)
        if (extruding) {
            extrusions++
            if (!layerHasZ && layerFirst.size > 0 && pendingZ.isNaN()) {
                layerZ.a[layerZ.size - 1] = tz
                layerHasZ = true
            }
            minX = min(minX, min(px, tx)); maxX = max(maxX, max(px, tx))
            minY = min(minY, min(py, ty)); maxY = max(maxY, max(py, ty))
            maxZ = max(maxZ, tz)
        }
    }

    private fun addMove(tx: Float, ty: Float, tz: Float, kind: Byte, feedOrFixed: Float) {
        sourceMoves++
        val newZLayer = kind != GcodeTimeline.TRAVEL && (zFirst.size == 0 || tz > zLayerZ.a[zLayerZ.size - 1] + 1e-3f)
        if (tol > 0f && !pendingLayer && !newZLayer && pendingTool < 0 && extendLast(tx, ty, tz, kind, feedOrFixed)) {
            x = tx; y = ty; z = tz
            return
        }
        if (kinds.size >= budget) shrink()
        val idx = kinds.size
        if (pendingLayer) {
            pendingLayer = false
            layerFirst.add(idx)
            layerZ.add(if (pendingZ.isNaN()) tz else pendingZ)
            layerHasZ = !pendingZ.isNaN()
            pendingZ = Float.NaN
        }
        if (pendingTool >= 0) {
            if (toolIds.size == 0 || toolIds.a[toolIds.size - 1].toInt() != pendingTool) {
                toolStart.add(idx)
                toolIds.add(pendingTool.toByte())
            }
            pendingTool = -1
        }
        if (newZLayer) {
            // Cadangan untuk file tanpa penanda layer: layer baru saat ekstrusi pertama di Z lebih tinggi.
            zFirst.add(idx)
            zLayerZ.add(tz)
        }
        points.add(tx); points.add(ty); points.add(tz)
        kinds.add(kind)
        offsets.add(lineOffset)
        feeds.add(feedOrFixed)
        accels.add(accel)
        dirIn.add(NO_DIR); dirOut.add(NO_DIR)
        x = tx; y = ty; z = tz
        runOpen = feedOrFixed >= 0f
        runCount = 0
    }

    /** Jarak titik (px, py) ke segmen (ax, ay)–(bx, by) ≤ [t]. */
    private fun near(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float, t: Float): Boolean {
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        val u = if (l2 > 1e-12f) (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f) else 0f
        val ex = ax + u * dx - px; val ey = ay + u * dy - py
        return ex * ex + ey * ey <= t * t
    }

    /**
     * Perpanjang gerakan terakhir sampai (tx, ty) bila jenis, kecepatan, akselerasi & Z sama dan semua sudut yang
     * ditelan tetap ≤ [tol] dari segmen baru. Titik awal & akhir tetap tepat; waktu dihitung ulang oleh perencana.
     */
    private fun extendLast(tx: Float, ty: Float, tz: Float, kind: Byte, f: Float): Boolean {
        val w = kinds.size - 1
        if (!runOpen || w < 0 || f < 0f || runCount >= MAX_RUN) return false
        if (kinds.a[w] != kind || feeds.a[w] != f || accels.a[w] != accel) return false
        val p = points.a
        val s = 3 * w
        if (p[s + 2] != tz || p[s + 5] != tz) return false
        val jx = p[s + 3]; val jy = p[s + 4]
        if (!near(p[s], p[s + 1], tx, ty, jx, jy, tol)) return false
        for (q in 0 until runCount) if (!near(p[s], p[s + 1], tx, ty, runPts[2 * q], runPts[2 * q + 1], tol)) return false
        runPts[2 * runCount] = jx; runPts[2 * runCount + 1] = jy; runCount++
        if (dirIn.a[w] == NO_DIR) dirIn.a[w] = dir(jx - p[s], jy - p[s + 1])
        dirOut.a[w] = dir(tx - jx, ty - jy)
        p[s + 3] = tx; p[s + 4] = ty
        return true
    }

    private fun dir(dx: Float, dy: Float): Short = (atan2(dy, dx) * DIR_SCALE).toInt().coerceIn(-32767, 32767).toShort()

    /**
     * Memori penuh: gabungkan gerakan yang sudah tersimpan dengan toleransi yang dinaikkan (0,02 mm, lalu ×2)
     * sampai tersisa ≤ separuh [budget]. Awal layer tidak pernah digabung sehingga nomor layer tetap tepat.
     */
    private fun shrink() {
        while (kinds.size > budget / 2) {
            tol = if (tol == 0f) FIRST_TOLERANCE else tol * 2f
            compact(tol)
            if (tol >= MAX_TOLERANCE) break
        }
        // Sangat jarang (jalur sangat rapat yang tidak segaris): izinkan tumbuh daripada menolak file.
        if (kinds.size > budget * 3 / 4) budget = kinds.size * 2
        runOpen = false
        runCount = 0
    }

    private fun compact(t: Float) {
        val n = kinds.size
        val p = points.a
        val k = kinds.a; val f = feeds.a; val ac = accels.a; val off = offsets.a
        var li = 0; var zi = 0; var ti = 0
        var w = -1
        var cnt = 0
        for (i in 0 until n) {
            val boundary = (li < layerFirst.size && layerFirst.a[li] == i) || (zi < zFirst.size && zFirst.a[zi] == i) ||
                (ti < toolStart.size && toolStart.a[ti] == i)
            // Titik akhir asli gerakan i dibaca sebelum ada penulisan ke indeks ≥ i + 1.
            val ex = p[3 * i + 3]; val ey = p[3 * i + 4]; val ez = p[3 * i + 5]
            var merged = false
            if (!boundary && w >= 0 && cnt < MAX_RUN && f[i] >= 0f && k[i] == k[w] && f[i] == f[w] && ac[i] == ac[w]) {
                val s = 3 * w
                val jx = p[s + 3]; val jy = p[s + 4]
                if (p[s + 2] == ez && p[s + 5] == ez && near(p[s], p[s + 1], ex, ey, jx, jy, t) &&
                    (0 until cnt).all { q -> near(p[s], p[s + 1], ex, ey, runPts[2 * q], runPts[2 * q + 1], t) }
                ) {
                    runPts[2 * cnt] = jx; runPts[2 * cnt + 1] = jy; cnt++
                    if (dirIn.a[w] == NO_DIR) dirIn.a[w] = dir(jx - p[s], jy - p[s + 1])
                    dirOut.a[w] = if (dirOut.a[i] != NO_DIR) dirOut.a[i] else dir(ex - jx, ey - jy)
                    p[s + 3] = ex; p[s + 4] = ey
                    merged = true
                }
            }
            if (!merged) {
                // Titik awal gerakan baru (indeks w) sudah berisi akhir gerakan sebelumnya = titik awal asli gerakan i.
                w++
                k[w] = k[i]; f[w] = f[i]; ac[w] = ac[i]; off[w] = off[i]
                dirIn.a[w] = dirIn.a[i]; dirOut.a[w] = dirOut.a[i]
                p[3 * w + 3] = ex; p[3 * w + 4] = ey; p[3 * w + 5] = ez
                cnt = 0
            }
            while (li < layerFirst.size && layerFirst.a[li] == i) { layerFirst.a[li] = w; li++ }
            while (zi < zFirst.size && zFirst.a[zi] == i) { zFirst.a[zi] = w; zi++ }
            while (ti < toolStart.size && toolStart.a[ti] == i) { toolStart.a[ti] = w; ti++ }
        }
        val m = w + 1
        kinds.size = m; feeds.size = m; accels.size = m; offsets.size = m; dirIn.size = m; dirOut.size = m
        points.size = 3 * (m + 1)
    }

    /** Busur G2/G3 (format I/J) dipecah menjadi segmen ≤ 1 mm. Format R digambar lurus. */
    private fun arc(l: ByteArray, from: Int, end: Int, clockwise: Boolean) {
        params(l, from, end)
        if (has['F' - 'A']) { val f = value['F' - 'A']; if (f > 0) feed = (f / 60.0).toFloat() }
        val tx = if (has['X' - 'A']) (if (absXyz) value['X' - 'A'].toFloat() else x + value['X' - 'A'].toFloat()) else x
        val ty = if (has['Y' - 'A']) (if (absXyz) value['Y' - 'A'].toFloat() else y + value['Y' - 'A'].toFloat()) else y
        val tz = if (has['Z' - 'A']) (if (absXyz) value['Z' - 'A'].toFloat() else z + value['Z' - 'A'].toFloat()) else z
        val de = extrudeDelta()
        if (!has['I' - 'A'] && !has['J' - 'A']) { addSegment(tx, ty, tz, de); return }
        val cx = x + (if (has['I' - 'A']) value['I' - 'A'] else 0.0).toFloat()
        val cy = y + (if (has['J' - 'A']) value['J' - 'A'] else 0.0).toFloat()
        val r = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
        if (r < 1e-4f) { addSegment(tx, ty, tz, de); return }
        val a0 = atan2((y - cy).toDouble(), (x - cx).toDouble())
        val a1 = atan2((ty - cy).toDouble(), (tx - cx).toDouble())
        var sweep = a1 - a0
        val full = abs(tx - x) < 1e-5f && abs(ty - y) < 1e-5f
        if (clockwise) { if (sweep >= 0 || full) sweep -= 2 * PI } else { if (sweep <= 0 || full) sweep += 2 * PI }
        val n = ceil(abs(sweep) * r).toInt().coerceIn(1, 720)
        val z0 = z
        for (k in 1..n) {
            val f = k.toDouble() / n
            val ang = a0 + sweep * f
            val px = if (k == n) tx else (cx + r * cos(ang)).toFloat()
            val py = if (k == n) ty else (cy + r * sin(ang)).toFloat()
            addSegment(px, py, (z0 + (tz - z0) * f).toFloat(), de / n)
        }
    }

    private fun dwell(l: ByteArray, from: Int, end: Int) {
        params(l, from, end)
        val sec = when { has['S' - 'A'] -> value['S' - 'A']; has['P' - 'A'] -> value['P' - 'A'] / 1000.0; else -> 0.0 }
        if (sec > 0) addMove(x, y, z, GcodeTimeline.TRAVEL, -sec.toFloat())
    }

    private fun home(l: ByteArray, from: Int, end: Int) {
        params(l, from, end)
        val any = has['X' - 'A'] || has['Y' - 'A'] || has['Z' - 'A']
        if (!any || has['X' - 'A']) x = 0f
        if (!any || has['Y' - 'A']) y = 0f
        if (!any || has['Z' - 'A']) z = 0f
    }

    private fun setPosition(l: ByteArray, from: Int, end: Int) {
        params(l, from, end)
        if (has['E' - 'A']) e = value['E' - 'A']
        if (has['X' - 'A']) x = value['X' - 'A'].toFloat()
        if (has['Y' - 'A']) y = value['Y' - 'A'].toFloat()
        if (has['Z' - 'A']) z = value['Z' - 'A'].toFloat()
        if (!has['E' - 'A'] && !has['X' - 'A'] && !has['Y' - 'A'] && !has['Z' - 'A']) e = 0.0
    }

    // ---------- perencana waktu (gaya Klipper) ----------

    private fun plan(): DoubleArray {
        val n = kinds.size
        val p = points.a
        val maxV = K2Pro.MAX_SPEED.toFloat()
        val startMax = FloatArray(n) // v² maksimum di awal gerakan
        val len = FloatArray(n)
        val scv2 = SQUARE_CORNER_V * SQUARE_CORNER_V
        var pdx = 0f; var pdy = 0f; var pdz = 0f; var pLen = 0f; var pV2 = 0f; var pA = 0f; var pStart = 0f
        for (i in 0 until n) {
            val a = 3 * i
            val dx = p[a + 3] - p[a]; val dy = p[a + 4] - p[a + 1]; val dz = p[a + 5] - p[a + 2]
            val d = sqrt(dx * dx + dy * dy + dz * dz)
            len[i] = d
            val fd = feeds.a[i]
            if (d < 1e-6f || fd < 0f) { startMax[i] = 0f; pLen = 0f; continue }
            val v = min(fd, maxV)
            val v2 = v * v
            val acc = max(accels.a[i], 100f)
            var s = 0f
            if (pLen > 0f) {
                val din = dirIn.a[i]
                val ux = if (din == NO_DIR) dx / d else cos(din / DIR_SCALE)
                val uy = if (din == NO_DIR) dy / d else sin(din / DIR_SCALE)
                val uz = if (din == NO_DIR) dz / d else 0f
                val cosT = -(pdx * ux + pdy * uy + pdz * uz)
                if (cosT <= 0.999999f) {
                    val ct = max(cosT, -0.999999f)
                    val sinD2 = sqrt(0.5f * (1f - ct))
                    val rJd = sinD2 / (1f - sinD2)
                    val tanD2 = sinD2 / sqrt(0.5f * (1f + ct))
                    val jd = scv2 * (SQRT2 - 1f) / acc
                    val pJd = scv2 * (SQRT2 - 1f) / pA
                    s = minOf(rJd * jd * acc, rJd * pJd * pA, 0.5f * d * tanD2 * acc, 0.5f * pLen * tanD2 * pA)
                    s = minOf(s, v2, pV2, pStart + 2f * pA * pLen)
                }
            }
            startMax[i] = s
            val dout = dirOut.a[i]
            if (dout == NO_DIR) { pdx = dx / d; pdy = dy / d; pdz = dz / d } else { pdx = cos(dout / DIR_SCALE); pdy = sin(dout / DIR_SCALE); pdz = 0f }
            pLen = d; pV2 = v2; pA = acc; pStart = s
        }
        // Mundur: kecepatan akhir dibatasi kemampuan mengerem ke gerakan berikutnya.
        val endV2 = FloatArray(n)
        var next = 0f
        for (i in n - 1 downTo 0) {
            endV2[i] = next
            val d = len[i]
            val fd = feeds.a[i]
            next = if (d < 1e-6f || fd < 0f) 0f else min(startMax[i], next + 2f * max(accels.a[i], 100f) * d)
            startMax[i] = next
        }
        // Maju: kecepatan awal dibatasi akselerasi dari gerakan sebelumnya; hitung durasi trapesium.
        val times = DoubleArray(n + 1)
        var t = 0.0
        var prevEnd = 0f
        for (i in 0 until n) {
            times[i] = t
            val d = len[i]
            val fd = feeds.a[i]
            if (fd < 0f) { t += -fd; prevEnd = 0f; continue }
            if (d < 1e-6f) { prevEnd = 0f; continue }
            val acc = max(accels.a[i], 100f)
            val v = min(fd, maxV)
            val s = min(startMax[i], prevEnd)
            val e2 = min(endV2[i], s + 2f * acc * d)
            val peak2 = min(v * v, (s + e2 + 2f * acc * d) / 2f)
            val vc = sqrt(max(peak2, 1e-6f))
            val v0 = sqrt(max(s, 0f)); val v1 = sqrt(max(e2, 0f))
            val accD = max(0f, (peak2 - s) / (2f * acc))
            val decD = max(0f, (peak2 - e2) / (2f * acc))
            val cruise = max(0f, d - accD - decD)
            t += ((vc - v0) / acc + (vc - v1) / acc + cruise / vc).toDouble()
            prevEnd = e2
        }
        times[n] = t
        return times
    }

    // ---------- angka ----------

    private fun params(l: ByteArray, from: Int, end: Int) {
        has.fill(false)
        var i = from
        // lewati kode perintah (angka setelah G/M)
        while (i < end && (l[i] in DIGIT_0..DIGIT_9 || l[i] == '.'.code.toByte())) i++
        while (i < end) {
            val b = l[i].toInt()
            val up = if (b in 'a'.code..'z'.code) b - 32 else b
            if (up in 'A'.code..'Z'.code) {
                val j = i + 1
                var k = j
                // Angka berakhir di karakter bukan-angka: "G1X10Y20E.5" tanpa spasi juga terbaca.
                while (k < end && (l[k] in DIGIT_0..DIGIT_9 || l[k] == '.'.code.toByte() || l[k] == '-'.code.toByte() || l[k] == '+'.code.toByte())) k++
                val v = number(l, j, k)
                if (v.isFinite()) { has[up - 'A'.code] = true; value[up - 'A'.code] = v }
                i = k
            } else {
                i++
            }
        }
    }

    private fun intAt(l: ByteArray, from: Int, end: Int): Int {
        var i = from
        var v = 0
        var digits = 0
        while (i < end && l[i] in DIGIT_0..DIGIT_9) { v = v * 10 + (l[i] - DIGIT_0); i++; digits++ }
        if (digits == 0) return -1
        // "G1.5" atau "G1X" tetap G1; "G10" sudah terbaca 10.
        return v
    }

    private fun startsWith(l: ByteArray, from: Int, end: Int, s: String): Boolean {
        if (end - from < s.length) return false
        for (k in s.indices) {
            val b = l[from + k].toInt()
            val up = if (b in 'a'.code..'z'.code) b - 32 else b
            if (up != s[k].code) return false
        }
        return true
    }

    private fun keyValue(l: ByteArray, from: Int, end: Int, key: String): Double {
        var i = from
        while (i + key.length <= end) {
            if (startsWith(l, i, end, key)) {
                var k = i + key.length
                while (k < end && l[k] != ' '.code.toByte()) k++
                return number(l, i + key.length, k)
            }
            i++
        }
        return Double.NaN
    }

    /** Angka desimal sederhana (tanda, digit, titik, eksponen opsional). NaN bila tidak valid. */
    private fun number(l: ByteArray, from: Int, end: Int): Double {
        var i = from
        while (i < end && l[i] == ' '.code.toByte()) i++
        var neg = false
        if (i < end && (l[i] == '-'.code.toByte() || l[i] == '+'.code.toByte())) { neg = l[i] == '-'.code.toByte(); i++ }
        var v = 0.0
        var digits = 0
        while (i < end && l[i] in DIGIT_0..DIGIT_9) { v = v * 10 + (l[i] - DIGIT_0); i++; digits++ }
        if (i < end && l[i] == '.'.code.toByte()) {
            i++
            var scale = 0.1
            while (i < end && l[i] in DIGIT_0..DIGIT_9) { v += (l[i] - DIGIT_0) * scale; scale *= 0.1; i++; digits++ }
        }
        if (digits == 0) return Double.NaN
        if (i < end && (l[i] == 'e'.code.toByte() || l[i] == 'E'.code.toByte())) {
            i++
            var eneg = false
            if (i < end && (l[i] == '-'.code.toByte() || l[i] == '+'.code.toByte())) { eneg = l[i] == '-'.code.toByte(); i++ }
            var ex = 0
            while (i < end && l[i] in DIGIT_0..DIGIT_9) { ex = ex * 10 + (l[i] - DIGIT_0); i++ }
            v *= Math.pow(10.0, (if (eneg) -ex else ex).toDouble())
        }
        return if (neg) -v else v
    }

    companion object {
        /** Sudut yang boleh ditelan satu gerakan gabungan. */
        const val MAX_RUN = 64
        /** Alat tertinggi yang dibedakan (4 bit di buffer tampilan; CFS maksimum 4 × 4 slot). */
        const val MAX_TOOL = 15
        const val FIRST_TOLERANCE = 0.02f
        const val MAX_TOLERANCE = 5f
        const val NO_DIR: Short = Short.MIN_VALUE
        /** Sudut (rad) → short: ±π ≈ ±32767. */
        const val DIR_SCALE = 10430f
        private const val DIGIT_0 = '0'.code.toByte()
        private const val DIGIT_9 = '9'.code.toByte()
        /** square_corner_velocity bawaan Klipper (mm/s). */
        private const val SQUARE_CORNER_V = 5f
        private const val SQRT2 = 1.4142135f
    }
}
