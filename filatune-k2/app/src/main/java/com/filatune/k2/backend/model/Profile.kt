package com.filatune.k2.backend.model

/**
 * Opsi hasil cetak. Angka target adalah titik awal sebelum dibatasi MVS, batas material, dan batas K2 Pro.
 * Tinggi layer per nozzle mengikuti pola profil Creality Print (mis. 0.20 Standard / 0.12 Fine / 0.28 Draft untuk 0.4).
 */
enum class ResultOption(
    val label: String,
    val tagline: String,
    val whenToUse: String,
    val layerByNozzle: Map<Double, Double>,
    val wallTargetMm: Double,
    val minWalls: Int,
    val topMm: Double,
    val bottomMm: Double,
    val infill: Int,
    /** Null untuk mode vas (tanpa infill). */
    val infillPattern: InfillPattern?,
    val seam: SeamMode,
) {
    ULTRA_DETAIL(
        "Detail Ultra",
        "Miniatur & detail sangat halus",
        "Miniatur, figur, perhiasan, teks kecil. Garis layer hampir tak terlihat; waktu cetak paling lama.",
        mapOf(0.2 to 0.05, 0.4 to 0.08, 0.6 to 0.15, 0.8 to 0.20),
        1.2, 3, 0.8, 0.6, 15, InfillPattern.GYROID, SeamMode.ALIGNED,
    ),
    FINE(
        "Kualitas Tinggi",
        "Halus, untuk produk display",
        "Model display, prototipe presentasi, permukaan lengkung. Setara profil Fine Creality.",
        mapOf(0.2 to 0.06, 0.4 to 0.12, 0.6 to 0.18, 0.8 to 0.24),
        1.2, 3, 0.9, 0.6, 15, InfillPattern.GYROID, SeamMode.ALIGNED,
    ),
    STANDARD(
        "Standar",
        "Seimbang kualitas & kecepatan",
        "Pilihan harian untuk sebagian besar model. Setara profil Standard Creality (0.20 mm untuk nozzle 0.4).",
        mapOf(0.2 to 0.10, 0.4 to 0.20, 0.6 to 0.30, 0.8 to 0.40),
        0.85, 2, 1.0, 0.6, 15, InfillPattern.GRID, SeamMode.ALIGNED,
    ),
    DRAFT(
        "Cepat / Draft",
        "Prototipe cepat, hemat waktu",
        "Uji ukuran, jig sementara, prototipe kasar. Garis layer terlihat jelas.",
        mapOf(0.2 to 0.14, 0.4 to 0.28, 0.6 to 0.42, 0.8 to 0.56),
        0.85, 2, 0.8, 0.6, 10, InfillPattern.GRID, SeamMode.NEAREST,
    ),
    STRONG(
        "Kuat / Fungsional",
        "Part mekanis tahan beban",
        "Bracket, gear, mount, part fungsional. Dinding tebal, infill 40%, suhu lebih tinggi untuk ikatan antar-layer.",
        mapOf(0.2 to 0.12, 0.4 to 0.24, 0.6 to 0.36, 0.8 to 0.48),
        1.8, 3, 1.2, 1.0, 40, InfillPattern.GYROID, SeamMode.ALIGNED,
    ),
    SURFACE(
        "Permukaan Halus",
        "Estetika, ironing di permukaan atas",
        "Produk jadi, casing, papan nama. Dinding luar lambat, ironing permukaan atas, seam di belakang.",
        mapOf(0.2 to 0.08, 0.4 to 0.16, 0.6 to 0.24, 0.8 to 0.32),
        1.2, 3, 1.2, 0.8, 15, InfillPattern.GYROID, SeamMode.BACK,
    ),
    VASE(
        "Mode Vas (Spiral)",
        "Satu dinding spiral tanpa seam",
        "Vas, kap lampu, wadah dekoratif. Satu dinding kontinu tanpa infill dan tanpa atap.",
        mapOf(0.2 to 0.10, 0.4 to 0.20, 0.6 to 0.30, 0.8 to 0.40),
        0.0, 1, 0.0, 0.8, 0, null, SeamMode.ALIGNED,
    ),
}

/** Asal satu nilai di lembar parameter. */
enum class Origin(val label: String, val legend: String) {
    OFFICIAL("Resmi", "Resmi Creality"),
    GENERIC("Umum", "Rekomendasi umum"),
    DERIVED("Turunan", "Turunan aplikasi"),
    DEFAULT("Bawaan", "Biarkan bawaan"),
}

/** Posisi seam dengan nama persis seperti di slicer. */
enum class SeamMode(val label: String) {
    ALIGNED("Aligned"),
    BACK("Back"),
    NEAREST("Nearest"),
    RANDOM("Random"),
}

enum class WallOrder(val label: String) {
    INNER_OUTER("Inner/Outer"),
    OUTER_INNER("Outer/Inner"),
    INNER_OUTER_INNER("Inner/Outer/Inner"),
}

enum class WallGenerator(val label: String) {
    CLASSIC("Classic"),
    ARACHNE("Arachne"),
}

data class Speeds(
    val outerWall: Int,
    val innerWall: Int,
    val topSurface: Int,
    val sparseInfill: Int,
    val solidInfill: Int,
    val gapFill: Int,
    val support: Int,
    val supportInterface: Int,
    val bridge: Int,
    val firstLayer: Int,
    val firstLayerInfill: Int,
    val skirt: Int,
    val travel: Int,
) {
    fun all() = listOf(
        outerWall, innerWall, topSurface, sparseInfill, solidInfill, gapFill, support, supportInterface, bridge,
        firstLayer, firstLayerInfill, skirt, travel,
    )
}

/** Kecepatan dinding menurut persentase lebar garis yang menggantung (Overhang speed di slicer). */
data class OverhangSpeeds(val from10to25: Int, val from25to50: Int, val from50to75: Int, val from75to100: Int, val full: Int) {
    fun all() = listOf(from10to25, from25to50, from50to75, from75to100, full)
}

data class Accels(
    val normal: Int,
    val outerWall: Int,
    val innerWall: Int,
    val topSurface: Int,
    val sparseInfill: Int,
    val travel: Int,
    val firstLayer: Int,
    val firstLayerTravel: Int,
) {
    fun all() = listOf(normal, outerWall, innerWall, topSurface, sparseInfill, travel, firstLayer, firstLayerTravel)
}

/** Jerk XY (mm/s); di Klipper setara square corner velocity. */
data class Jerks(
    val default: Int,
    val outerWall: Int,
    val innerWall: Int,
    val infill: Int,
    val topSurface: Int,
    val firstLayer: Int,
    val travel: Int,
) {
    fun all() = listOf(default, outerWall, innerWall, infill, topSurface, firstLayer, travel)
}

data class LineWidths(
    val default: Double,
    val outerWall: Double,
    val innerWall: Double,
    val topSurface: Double,
    val sparseInfill: Double,
    val solidInfill: Double,
    val support: Double,
    val firstLayer: Double,
) {
    fun all() = listOf(default, outerWall, innerWall, topSurface, sparseInfill, solidInfill, support, firstLayer)
}

data class Ironing(val flowPercent: Int, val spacing: Double, val speed: Int)

data class SupportSettings(
    val topZ: Double,
    val xyDistance: Double,
    val topInterfaceLayers: Int,
    val bottomInterfaceLayers: Int,
)

/** Kipas buang chamber di profil filamen (Activate air filtration / During print / Complete print). */
data class ExhaustFan(val airFiltration: Boolean, val duringPrint: Int, val completePrint: Int)

/** Suhu satu profil (°C). */
data class TempSet(val nozzle: Int, val nozzleFirst: Int, val bed: Int, val bedFirst: Int, val chamber: Int)

/**
 * Suhu pilihan pengguna di atas preset filamen; null = ikut preset.
 * Bila hanya suhu utama diubah, suhu layer awal ikut bergeser dengan selisih yang sama seperti preset.
 */
data class TempOverride(
    val nozzle: Int? = null,
    val nozzleFirst: Int? = null,
    val bed: Int? = null,
    val bedFirst: Int? = null,
    val chamber: Int? = null,
) {
    val isEmpty get() = nozzle == null && nozzleFirst == null && bed == null && bedFirst == null && chamber == null

    fun apply(preset: TempSet): TempSet {
        val n = nozzle ?: preset.nozzle
        val b = bed ?: preset.bed
        return TempSet(
            nozzle = n,
            nozzleFirst = (nozzleFirst ?: (n + preset.nozzleFirst - preset.nozzle)).coerceIn(NOZZLE_RANGE),
            bed = b,
            bedFirst = (bedFirst ?: (b + preset.bedFirst - preset.bed)).coerceIn(BED_RANGE),
            chamber = chamber ?: preset.chamber,
        )
    }

    /** "nozzle,nozzleFirst,bed,bedFirst,chamber" dengan kolom kosong untuk null. */
    fun encode(): String = listOf(nozzle, nozzleFirst, bed, bedFirst, chamber).joinToString(",") { it?.toString().orEmpty() }

    companion object {
        val NONE = TempOverride()
        val NOZZLE_RANGE = 150..K2Pro.MAX_NOZZLE_TEMP
        val BED_RANGE = 0..K2Pro.MAX_BED_TEMP
        val CHAMBER_RANGE = 0..K2Pro.MAX_CHAMBER_TEMP

        /** Nilai rusak/di luar batas mesin diabaikan (ikut preset), bukan dipotong diam-diam. */
        fun decode(s: String?): TempOverride {
            val c = s?.split(',') ?: return NONE
            if (c.size != 5) return NONE
            fun at(i: Int, r: IntRange) = c[i].trim().toIntOrNull()?.takeIf { it in r }
            return TempOverride(at(0, NOZZLE_RANGE), at(1, NOZZLE_RANGE), at(2, BED_RANGE), at(3, BED_RANGE), at(4, CHAMBER_RANGE))
        }
    }
}

/** Lembar parameter hasil perhitungan untuk satu filamen × nozzle × opsi hasil. */
data class ProfileValues(
    val filament: Filament,
    val nozzle: Double,
    val option: ResultOption,
    val nozzleTemp: Int,
    val nozzleTempFirstLayer: Int,
    val bedTemp: Int,
    val bedTempFirstLayer: Int,
    val chamberTemp: Int,
    val layerHeight: Double,
    val firstLayerHeight: Double,
    val widths: LineWidths,
    val wallGenerator: WallGenerator,
    val wallOrder: WallOrder,
    val walls: Int,
    val alternateExtraWall: Boolean,
    val seam: SeamMode,
    val seamGapPercent: Int,
    val staggeredSeams: Boolean,
    val topLayers: Int,
    val bottomLayers: Int,
    val topShellMm: Double,
    val bottomShellMm: Double,
    val infillPercent: Int,
    /** Null bila mode vas (tanpa infill). */
    val infillPattern: InfillPattern?,
    val infillCombination: Boolean,
    val ironing: Ironing?,
    val spiralVase: Boolean,
    /** Kecepatan yang dikirim ke printer: target dibatasi aliran (MVS), batas material, dan kalibrasi. */
    val speeds: Speeds,
    /** Target kecepatan opsi hasil sebelum dibatasi aliran; dasar saat pengguna menaikkan aliran maksimum. */
    val speedTargets: Speeds,
    val overhangSpeeds: OverhangSpeeds,
    val slowLayers: Int,
    val accels: Accels,
    /** Kecepatan belok pojok per fitur (Klipper SQUARE_CORNER_VELOCITY, "jerk" di Creality Print), mm/s. */
    val jerks: Jerks,
    /** Perlambatan sebagai persen akselerasi (Klipper ACCEL_TO_DECEL); lebih kecil = pengereman ke pojok lebih halus. */
    val decelPercent: Int = DEFAULT_DECEL_PERCENT,
    /** Tumpang-tindih area isian dengan dinding dalam, persen lebar garis isian padat (Infill/Wall overlap). */
    val infillWallOverlap: Int = DEFAULT_INFILL_WALL_OVERLAP,
    val maxVolumetricSpeed: Double,
    val flowRatio: Double,
    val bridgeFlow: Double,
    val pressureAdvance: Double,
    val fanMin: Int,
    val fanMax: Int,
    val fanMinLayerTime: Int,
    val slowDownLayerTime: Int,
    /** Layer yang lebih cepat dari ini (detik) diperlambat agar sempat dingin; 0 = tidak pernah. */
    val minLayerTime: Int,
    val keepFanAlwaysOn: Boolean,
    val overhangThreshold: Int,
    val overhangFan: Int,
    val auxFan: Int,
    val exhaust: ExhaustFan,
    val noFanFirstLayers: Int,
    val retractLength: Double,
    val retractSpeed: Int,
    val zHop: Double,
    val wipe: Boolean,
    val brimMm: Int,
    val brimObjectGap: Double,
    val elephantFoot: Double,
    val support: SupportSettings,
    /** Laju alir infill jarang yang benar-benar dipakai (mm³/s) setelah semua batas. */
    val infillFlow: Double,
    /** Fitur yang kecepatannya diturunkan oleh batas MVS atau batas material. */
    val limitedFeatures: List<String>,
    /** Suhu preset (sebelum diubah pengguna). */
    val presetTemps: TempSet,
    /** Batas kecepatan dinding dari kalibrasi VFA (mm/s), null = tanpa batas. */
    val wallSpeedCap: Int? = null,
) {
    val temps get() = TempSet(nozzleTemp, nozzleTempFirstLayer, bedTemp, bedTempFirstLayer, chamberTemp)
    val customTemps get() = temps != presetTemps
}

/** Perlambatan bawaan slicer (Klipper/OrcaSlicer "accel_to_decel" 50 %). */
const val DEFAULT_DECEL_PERCENT = 50

/** Tumpang-tindih isian–dinding bawaan (Creality Print "Top/Bottom solid infill/wall overlap" 25 %). */
const val DEFAULT_INFILL_WALL_OVERLAP = 25

enum class Severity { INFO, CAUTION, DANGER }

data class Advice(val severity: Severity, val text: String)

sealed interface ProfileResult {
    val filament: Filament
    val nozzle: Double
    val option: ResultOption

    data class Ready(val values: ProfileValues, val advice: List<Advice>) : ProfileResult {
        override val filament get() = values.filament
        override val nozzle get() = values.nozzle
        override val option get() = values.option
    }

    data class Blocked(
        override val filament: Filament,
        override val nozzle: Double,
        override val option: ResultOption,
        val reason: String,
        val alternative: String,
    ) : ProfileResult
}
