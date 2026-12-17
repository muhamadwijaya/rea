package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.ProfileValues
import java.io.File

/** Jenis jalur; [comment] mengikuti nama ;TYPE: di G-code Creality Print/Orca agar pratinjau printer mengenalinya. */
enum class Feature(val label: String, val comment: String) {
    SKIRT("Skirt", "Skirt"),
    BRIM("Brim", "Brim"),
    OUTER_WALL("Dinding luar", "Outer wall"),
    INNER_WALL("Dinding dalam", "Inner wall"),
    OVERHANG_WALL("Dinding overhang", "Overhang wall"),
    SPARSE("Infill", "Sparse infill"),
    SOLID("Infill padat", "Internal solid infill"),
    TOP("Permukaan atas", "Top surface"),
    BOTTOM("Permukaan bawah", "Bottom surface"),
    BRIDGE("Jembatan", "Bridge"),
    SUPPORT("Support", "Support"),
    SUPPORT_INTERFACE("Antarmuka support", "Support interface"),
    IRONING("Ironing", "Ironing"),
    PRIME_TOWER("Prime tower", "Prime tower"),
}

/** Support type (Creality Print/Orca). Mode manual (lukis support) tidak tersedia di ponsel. */
enum class SupportType(val label: String, val gcodeName: String) {
    OFF("Tanpa support", "none"),
    NORMAL("Normal (auto)", "normal(auto)"),
    TREE("Tree (auto)", "tree(auto)"),
}

/** Ukuran cabang tree support. */
data class TreeOptions(
    /** Sudut cabang maksimum dari vertikal (°): makin besar, cabang makin cepat menyatu. */
    val branchAngle: Int = 40,
    /** Jarak antar ujung cabang di bawah overhang (mm). */
    val branchDistance: Double = 5.0,
    /** Diameter cabang setelah ujung (mm). */
    val branchDiameter: Double = 5.0,
    /** Diameter ujung cabang yang menyentuh model (mm). */
    val tipDiameter: Double = 0.8,
)

/** Support style: setiap gaya mengubah bentuk support secara nyata di slicer internal. */
enum class SupportStyle(
    val label: String,
    val type: SupportType,
    val note: String,
    val wallLoops: Int,
    val tree: TreeOptions? = null,
) {
    GRID("Grid", SupportType.NORMAL, "Kolom kotak rapi (cembung) di bawah tiap overhang: kokoh dan lepas utuh.", 0),
    SNUG("Snug", SupportType.NORMAL, "Mengikuti bentuk overhang persis: hemat filamen, rapat ke model.", 0),
    PILLAR(
        "Pillar", SupportType.NORMAL,
        "Tiang-tiang tegak berjarak teratur dengan atap rapat di bawah overhang: hemat & mudah dicabut satu per satu (gaya FilaTune).", 1,
        TreeOptions(branchAngle = 0, branchDistance = 6.0, branchDiameter = 3.0, tipDiameter = 3.0),
    ),
    TREE_SLIM(
        "Tree Slim", SupportType.TREE, "Cabang ramping yang cepat menyatu: paling hemat, cocok untuk figur & detail kecil.", 1,
        TreeOptions(branchAngle = 45, branchDistance = 5.0, branchDiameter = 3.0, tipDiameter = 0.8),
    ),
    TREE_STRONG(
        "Tree Strong", SupportType.TREE, "Cabang tebal berdinding ganda: stabil untuk model tinggi atau berat.", 2,
        TreeOptions(branchAngle = 35, branchDistance = 4.0, branchDiameter = 6.0, tipDiameter = 1.2),
    ),
    TREE_HYBRID(
        "Tree Hybrid", SupportType.TREE, "Overhang datar yang luas memakai support normal, ujung & titik kecil memakai cabang tree.", 1,
        TreeOptions(branchAngle = 40, branchDistance = 5.0, branchDiameter = 5.0, tipDiameter = 0.8),
    ),
    ORGANIC(
        "Organic", SupportType.TREE, "Cabang halus yang cepat menebal dan saling menyatu menjadi batang besar: kuat untuk figur, bekas kecil.", 1,
        TreeOptions(branchAngle = 50, branchDistance = 4.0, branchDiameter = 4.0, tipDiameter = 1.0),
    ),
    ;

    /** Gaya yang memakai simpul cabang/tiang (tree & pillar). */
    val usesNodes: Boolean get() = type == SupportType.TREE || this == PILLAR

    companion object {
        fun of(type: SupportType) = entries.filter { it.type == type }
    }
}

/** Base pattern isi support. */
enum class SupportPattern(val label: String) {
    RECTILINEAR("Rectilinear"),
    RECTILINEAR_GRID("Rectilinear grid"),
    ZIGZAG("Zig-zag"),
    GYROID("Gyroid"),
    CONCENTRIC("Concentric"),
    HOLLOW("Hollow (dinding saja)"),
}

/** Pola antarmuka support (lapisan rapat yang menyentuh model). */
enum class InterfacePattern(val label: String) {
    RECTILINEAR("Rectilinear"),
    INTERLACED("Rectilinear interlaced"),
    GRID("Grid"),
    CONCENTRIC("Concentric"),
}

/**
 * Semua pilihan support & raft. Nilai null = ikut profil filamen (jarak Z/XY & jumlah antarmuka
 * dihitung [com.filatune.k2.backend.engine.ProfileEngine] per material).
 */
data class SupportOptions(
    val type: SupportType = SupportType.OFF,
    val style: SupportStyle = SupportStyle.SNUG,
    /** Threshold angle (°) dari bidang datar: overhang yang lebih landai dari ini diberi support. */
    val thresholdAngle: Int = 30,
    /** On build plate only. */
    val onPlateOnly: Boolean = true,
    val removeSmallOverhangs: Boolean = true,
    /** false = "Don't support bridges": jembatan pendek dicetak tanpa support. */
    val supportBridges: Boolean = true,
    val pattern: SupportPattern = SupportPattern.RECTILINEAR,
    /** Base pattern spacing (mm). */
    val patternSpacing: Double = 2.5,
    val patternAngle: Int = 0,
    /** Support wall loops (dinding keliling support). */
    val wallLoops: Int = 0,
    /** Normal support expansion (mm). */
    val expansion: Double = 0.0,
    val topZ: Double? = null,
    val bottomZ: Double? = null,
    val xyDistance: Double? = null,
    val topInterfaceLayers: Int? = null,
    val bottomInterfaceLayers: Int? = null,
    val interfacePattern: InterfacePattern = InterfacePattern.RECTILINEAR,
    /** Top interface spacing (mm); 0 = rapat penuh. */
    val interfaceSpacing: Double = 0.5,
    val tree: TreeOptions = TreeOptions(),
    /** Raft layers (0 = tanpa raft). */
    val raftLayers: Int = 0,
    /** Raft expansion (mm) di luar jejak model. */
    val raftExpansion: Double = 1.5,
    /** Support foot: layer padat tipis di plat di bawah support (0 = mati) agar support mencengkram plat. */
    val footLayers: Int = 0,
    /** Lebar foot di luar jejak support (mm); bentuknya otomatis mengikuti support yang menyentuh plat. */
    val footMargin: Double = 2.0,
    /** Sambungkan foot yang berdekatan (≤ 2 × [FOOT_JOIN] mm) menjadi satu alas agar tidak slip. */
    val footConnect: Boolean = true,
) {
    val enabled: Boolean get() = type != SupportType.OFF

    /** Ganti gaya: tipe, jumlah dinding & ukuran cabang ikut preset gaya. */
    fun withStyle(s: SupportStyle) = copy(type = s.type, style = s, wallLoops = s.wallLoops, tree = s.tree ?: tree)

    /** Ganti tipe: gaya pertama dari tipe itu menjadi bawaan. */
    fun withType(t: SupportType) = if (t == SupportType.OFF) copy(type = t) else if (style.type == t) copy(type = t) else withStyle(SupportStyle.of(t).first())

    companion object {
        val THRESHOLD_RANGE = 10..80
        val SPACING_RANGE = 1.0..6.0
        val TOP_Z_RANGE = 0.0..0.6
        val XY_RANGE = 0.2..2.0
        val EXPANSION_RANGE = 0.0..3.0
        val IFACE_SPACING_RANGE = 0.0..1.5
        val RAFT_RANGE = 0..6
        val FOOT_RANGE = 0..3
        val FOOT_MARGIN_RANGE = 0.0..5.0
        /** Radius penyambung foot: celah ≤ 8 mm antar kaki support ditutup. */
        const val FOOT_JOIN = 4.0
    }
}

enum class BrimMode(val label: String) {
    AUTO("Brim otomatis"),
    OFF("Tanpa brim"),
    ON("Brim 5 mm"),
}

/** Ironing type (nama persis Creality Print/Orca). */
enum class IroningType(val label: String, val note: String) {
    OFF("No ironing", "Tanpa ironing: permukaan atas apa adanya dari pola atas."),
    TOP("Top surfaces", "Semua permukaan atas yang datar dilewati nozzle panas sekali lagi."),
    TOPMOST("Topmost surface", "Hanya permukaan paling atas model; permukaan atas di tengah model dibiarkan."),
    ALL_SOLID("All solid layer", "Semua layer padat (atas & isian padat) diratakan; paling halus tetapi paling lama."),
}

/** Ironing pattern. */
enum class IroningPattern(val label: String) {
    RECTILINEAR("Rectilinear"),
    CONCENTRIC("Concentric"),
}

/**
 * Pola permukaan atas/bawah, isian padat dalam, dan ironing.
 * [ironing] null = ikut profil (Top surfaces bila profil filamen memakai ironing).
 */
data class SurfaceOptions(
    val top: InfillPattern = InfillPattern.MONOTONIC_LINE,
    val bottom: InfillPattern = InfillPattern.MONOTONIC,
    val internal: InfillPattern = InfillPattern.RECTILINEAR,
    val ironing: IroningType? = null,
    val ironingPattern: IroningPattern = IroningPattern.RECTILINEAR,
    /** Persen aliran ironing; null = profil (10%). */
    val ironingFlow: Int? = null,
    /** Jarak garis ironing (mm); null = profil. */
    val ironingSpacing: Double? = null,
) {
    fun ironingType(v: ProfileValues): IroningType = ironing ?: if (v.ironing != null) IroningType.TOP else IroningType.OFF

    companion object {
        val FLOW_RANGE = 5..30
        val SPACING_RANGE = 0.05..0.30
    }
}

/** Preset hasil permukaan: kombinasi pola atas/bawah + ironing yang umum dipakai. */
enum class SurfaceFinish(val label: String, val note: String, val options: SurfaceOptions) {
    SMOOTH(
        "Smooth (paling halus)", "Monotonic + ironing: permukaan atas rata dan mengilap seragam. Paling lama.",
        SurfaceOptions(InfillPattern.MONOTONIC, InfillPattern.MONOTONIC, InfillPattern.RECTILINEAR, IroningType.TOP),
    ),
    STANDARD(
        "Standar", "Monotonic line di atas, Monotonic di bawah: rapi tanpa tambahan waktu ironing.",
        SurfaceOptions(InfillPattern.MONOTONIC_LINE, InfillPattern.MONOTONIC, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    FAST(
        "Cepat", "Rectilinear zig-zag: paling sedikit perpindahan, garis kadang tampak beda arah.",
        SurfaceOptions(InfillPattern.RECTILINEAR, InfillPattern.RECTILINEAR, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    ALIGNED(
        "Searah", "Aligned Rectilinear: semua garis atas & bawah satu arah, kesan sikat (brushed).",
        SurfaceOptions(InfillPattern.ALIGNED_RECTILINEAR, InfillPattern.ALIGNED_RECTILINEAR, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    CONCENTRIC(
        "Konsentris", "Garis mengikuti kontur ke dalam: cocok untuk tutup bulat dan TPU.",
        SurfaceOptions(InfillPattern.CONCENTRIC, InfillPattern.CONCENTRIC, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    HILBERT(
        "Dekoratif Hilbert", "Kurva Hilbert berliku: tekstur labirin di atas & alas. Lambat.",
        SurfaceOptions(InfillPattern.HILBERT, InfillPattern.HILBERT, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    SPIRAL(
        "Dekoratif spiral", "Archimedean Chords: spiral dari tengah, cantik untuk alas bulat.",
        SurfaceOptions(InfillPattern.ARCHIMEDEAN, InfillPattern.ARCHIMEDEAN, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    STAR(
        "Dekoratif bintang", "Octagram Spiral: spiral bintang delapan sudut.",
        SurfaceOptions(InfillPattern.OCTAGRAM, InfillPattern.OCTAGRAM, InfillPattern.RECTILINEAR, IroningType.OFF),
    ),
    ;

    companion object {
        /** Preset yang cocok dengan pilihan (abaikan nilai flow/spacing ironing). */
        fun of(o: SurfaceOptions): SurfaceFinish? = entries.firstOrNull {
            it.options.top == o.top && it.options.bottom == o.bottom && it.options.internal == o.internal &&
                it.options.ironing == o.ironing && (o.ironing == IroningType.OFF || o.ironing == null || it.options.ironingPattern == o.ironingPattern)
        }
    }
}

/**
 * Penyesuaian pengguna di atas profil (null = ikut profil). Diterapkan sekali ke [ProfileValues]
 * sebelum slicing, sehingga slicer, G-code, dan ringkasan memakai nilai yang sama.
 */
data class TuneOptions(
    val layerHeight: Double? = null,
    val walls: Int? = null,
    val topLayers: Int? = null,
    val bottomLayers: Int? = null,
    /** Pengali kecepatan cetak (dinding, isian, permukaan, support); layer pertama & travel tetap. */
    val speedPercent: Int = 100,
) {
    val isDefault get() = this == TuneOptions()

    fun applyTo(v: ProfileValues): ProfileValues {
        if (v.spiralVase) return v
        var r = v
        layerHeight?.let { r = r.copy(layerHeight = round2(it.coerceIn(layerRange(v.nozzle)))) }
        walls?.let { r = r.copy(walls = it.coerceIn(WALL_RANGE)) }
        topLayers?.let { r = r.copy(topLayers = it.coerceIn(SHELL_RANGE), topShellMm = 0.0) }
        bottomLayers?.let { r = r.copy(bottomLayers = it.coerceIn(SHELL_RANGE), bottomShellMm = 0.0) }
        val k = speedPercent.coerceIn(SPEED_RANGE)
        if (k != 100) {
            fun f(x: Int) = (x * k / 100.0).toInt().coerceAtLeast(5)
            val sp = r.speeds
            r = r.copy(
                speeds = sp.copy(
                    outerWall = f(sp.outerWall), innerWall = f(sp.innerWall), topSurface = f(sp.topSurface),
                    sparseInfill = f(sp.sparseInfill), solidInfill = f(sp.solidInfill), gapFill = f(sp.gapFill),
                    support = f(sp.support), supportInterface = f(sp.supportInterface),
                ),
            )
        }
        return r
    }

    companion object {
        val WALL_RANGE = 1..10
        val SHELL_RANGE = 0..20
        val SPEED_RANGE = 50..150
        /** Tinggi layer praktis: 25–75% diameter nozzle. */
        fun layerRange(nozzle: Double) = round2(nozzle * 0.25)..round2(nozzle * 0.75)
        private fun round2(x: Double) = Math.round(x * 100) / 100.0
    }
}

/** Jumlah layer atap padat: maksimum dari jumlah layer dan tebal minimum (mm) profil. */
fun ProfileValues.topShellCount(): Int = kotlin.math.max(topLayers, kotlin.math.ceil(topShellMm / layerHeight - 1e-6).toInt())

/** Jumlah layer alas padat: maksimum dari jumlah layer dan tebal minimum (mm) profil. */
fun ProfileValues.bottomShellCount(): Int = kotlin.math.max(bottomLayers, kotlin.math.ceil(bottomShellMm / layerHeight - 1e-6).toInt())

/** Pilihan slicing di luar profil filamen. [profile] sudah memuat [tune]. */
data class SliceSettings(
    val profile: ProfileValues,
    val support: SupportOptions = SupportOptions(),
    val brim: BrimMode = BrimMode.AUTO,
    val infillOverride: InfillPattern? = null,
    val infillPercentOverride: Int? = null,
    val surface: SurfaceOptions = SurfaceOptions(),
    val tune: TuneOptions = TuneOptions(),
    val appVersion: String = "",
    /** Uji kalibrasi: nilai yang berubah selama cetakan (null = cetakan biasa). */
    val calibration: CalibrationPlan? = null,
    /** Cetak multi-warna: warna model → alat T0..Tn (null atau satu alat = satu warna). */
    val tools: ToolPlan? = null,
    /** Potong model menjadi ruas bersendi (flexi); null/nonaktif = model utuh. */
    val flexi: FlexiOptions? = null,
)

/**
 * Nilai yang berubah selama satu cetakan uji kalibrasi (menara suhu, flow per petak, PA per tinggi, dst.).
 * [z] = tinggi atas layer di atas plat (mm); [x]/[y] = titik awal jalur. Fungsi null = nilai profil.
 */
class CalibrationPlan(
    val temperatureAt: ((z: Double) -> Int)? = null,
    val pressureAdvanceAt: ((x: Double, y: Double, z: Double) -> Double)? = null,
    val retractionAt: ((z: Double) -> Double)? = null,
    /** Kecepatan semua garis (mm/s) mulai layer kedua; perlambatan waktu-layer diabaikan agar ujinya bermakna. */
    val speedAt: ((x: Double, y: Double, z: Double) -> Double)? = null,
    /** Pengali flow per titik (1.0 = profil). */
    val flowAt: ((x: Double, y: Double) -> Double)? = null,
    /** Baris tambahan di header G-code. */
    val header: List<String> = emptyList(),
)

/** Satu jalur ekstrusi: titik xy berurutan (mm). */
class ExtrusionPath(
    val feature: Feature,
    val xy: DoubleArray,
    val width: Double,
    /** Z naik bertahap sepanjang jalur (mode vas). */
    val spiral: Boolean = false,
    /** Kecepatan tetap (mm/s) untuk jalur ini, mis. garis uji PA; null = dihitung dari profil. */
    val speed: Double? = null,
    /** Pressure advance untuk jalur ini (uji PA garis); null = profil/rencana kalibrasi. */
    val pressureAdvance: Double? = null,
    /** Alat (filamen) G-code: 0 = T0. Berbeda dari alat sebelumnya → ganti filamen sebelum jalur ini. */
    val tool: Int = 0,
) {
    fun withTool(t: Int): ExtrusionPath = if (t == tool) this else ExtrusionPath(feature, xy, width, spiral, speed, pressureAdvance, t)
}

/** Satu layer jalur yang sudah jadi (untuk G-code yang tidak berasal dari mesh). */
class PathLayer(val z: Double, val h: Double, val paths: List<ExtrusionPath>)

data class SliceStats(
    val layers: Int,
    val printSeconds: Double,
    val filamentMm: Double,
    val filamentGrams: Double,
    val minX: Double, val minY: Double, val maxX: Double, val maxY: Double, val maxZ: Double,
    /** Total panjang ekstrusi per fitur (mm) untuk ringkasan. */
    val featureMm: Map<Feature, Double>,
    /** Multi-warna: filamen per alat (mm, urut T0..Tn); kosong untuk cetak satu warna. */
    val toolFilamentMm: List<Double> = emptyList(),
    /** Multi-warna: filamen per alat (gram). */
    val toolFilamentGrams: List<Double> = emptyList(),
    /** Jumlah ganti filamen selama cetak. */
    val toolChanges: Int = 0,
)

/**
 * Data pratinjau ringan: per layer, segmen garis (x1,y1,x2,y2,...) per fitur.
 * [tools] (multi-warna) = alat untuk setiap segmen di [lines] (satu byte per 4 float).
 */
class PreviewLayer(val z: Double, val height: Double, val lines: Map<Feature, FloatArray>, val tools: Map<Feature, ByteArray>? = null)

class SliceResult(
    val gcode: File,
    val fileName: String,
    val stats: SliceStats,
    val preview: List<PreviewLayer>,
    val warnings: List<String>,
    /** Pola infill yang benar-benar dipakai. */
    val infillUsed: InfillPattern?,
    /** Alat multi-warna yang dipakai G-code (T0..Tn); kosong untuk satu warna. */
    val tools: List<ToolSpec> = emptyList(),
)

class SliceException(message: String) : Exception(message)

/** Tahap slicing, berurutan; dipakai UI untuk animasi langkah. */
enum class SliceStage(val label: String) {
    PREPARE("Menyiapkan model"),
    CONTOURS("Memotong layer"),
    WALLS("Dinding & isian"),
    SUPPORT("Support & raft"),
    PATHS("Jalur & G-code"),
    PREVIEW("Pratinjau 3D"),
}

/** Kontur satu layer sampel (xy per ring, mm) untuk animasi "model sedang dibangun". */
class LayerOutline(val z: Float, val rings: List<FloatArray>)

/**
 * Laporan progres slicing. [outline] hanya terisi untuk layer sampel (≤ [Slicer.OUTLINE_SAMPLES]),
 * sehingga UI bisa menggambar tumpukan layer tanpa membebani memori. [built] dikirim untuk setiap
 * layer jalur dan tidak boleh dibuang oleh pembatas laju UI.
 */
class SliceProgress(
    val fraction: Float,
    val stage: SliceStage,
    val layer: Int = 0,
    val layers: Int = 0,
    val outline: LayerOutline? = null,
    /** Tahap jalur: layer yang baru selesai (untuk tampilan build 3D realtime) + posisi nozzle terakhir. */
    val built: PreviewLayer? = null,
    val headX: Float = 0f,
    val headY: Float = 0f,
) {
    val text: String
        get() = if (layers > 0) "${stage.label} ${layer.coerceIn(0, layers)}/$layers" else stage.label
}
