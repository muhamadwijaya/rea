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
    val infillPattern: String,
    val seam: String,
) {
    ULTRA_DETAIL(
        "Detail Ultra",
        "Miniatur & detail sangat halus",
        "Miniatur, figur, perhiasan, teks kecil. Garis layer hampir tak terlihat; waktu cetak paling lama.",
        mapOf(0.2 to 0.05, 0.4 to 0.08, 0.6 to 0.15, 0.8 to 0.20),
        1.2, 3, 0.8, 0.6, 15, "Gyroid", "Aligned (sembunyikan di sudut)",
    ),
    FINE(
        "Kualitas Tinggi",
        "Halus, untuk produk display",
        "Model display, prototipe presentasi, permukaan lengkung. Setara profil Fine Creality.",
        mapOf(0.2 to 0.06, 0.4 to 0.12, 0.6 to 0.18, 0.8 to 0.24),
        1.2, 3, 0.9, 0.6, 15, "Gyroid", "Aligned",
    ),
    STANDARD(
        "Standar",
        "Seimbang kualitas & kecepatan",
        "Pilihan harian untuk sebagian besar model. Setara profil Standard Creality (0.20 mm untuk nozzle 0.4).",
        mapOf(0.2 to 0.10, 0.4 to 0.20, 0.6 to 0.30, 0.8 to 0.40),
        0.85, 2, 1.0, 0.6, 15, "Grid", "Aligned",
    ),
    DRAFT(
        "Cepat / Draft",
        "Prototipe cepat, hemat waktu",
        "Uji ukuran, jig sementara, prototipe kasar. Garis layer terlihat jelas.",
        mapOf(0.2 to 0.14, 0.4 to 0.28, 0.6 to 0.42, 0.8 to 0.56),
        0.85, 2, 0.8, 0.6, 10, "Grid", "Nearest",
    ),
    STRONG(
        "Kuat / Fungsional",
        "Part mekanis tahan beban",
        "Bracket, gear, mount, part fungsional. Dinding tebal, infill 40%, suhu lebih tinggi untuk ikatan antar-layer.",
        mapOf(0.2 to 0.12, 0.4 to 0.24, 0.6 to 0.36, 0.8 to 0.48),
        1.8, 3, 1.2, 1.0, 40, "Gyroid", "Aligned",
    ),
    SURFACE(
        "Permukaan Halus",
        "Estetika, ironing di permukaan atas",
        "Produk jadi, casing, papan nama. Dinding luar lambat, ironing permukaan atas, seam di belakang.",
        mapOf(0.2 to 0.08, 0.4 to 0.16, 0.6 to 0.24, 0.8 to 0.32),
        1.2, 3, 1.2, 0.8, 15, "Gyroid", "Back (belakang model)",
    ),
    VASE(
        "Mode Vas (Spiral)",
        "Satu dinding spiral tanpa seam",
        "Vas, kap lampu, wadah dekoratif. Satu dinding kontinu tanpa infill dan tanpa atap.",
        mapOf(0.2 to 0.10, 0.4 to 0.20, 0.6 to 0.30, 0.8 to 0.40),
        0.0, 1, 0.0, 0.8, 0, "—", "Tanpa seam (spiral)",
    ),
}

/** Asal satu nilai di lembar parameter. */
enum class Origin(val label: String) {
    OFFICIAL("Resmi"),
    GENERIC("Umum"),
    DERIVED("Turunan"),
}

data class Speeds(
    val outerWall: Int,
    val innerWall: Int,
    val topSurface: Int,
    val sparseInfill: Int,
    val solidInfill: Int,
    val gapFill: Int,
    val support: Int,
    val bridge: Int,
    val firstLayer: Int,
    val firstLayerInfill: Int,
    val travel: Int,
) {
    fun all() = listOf(outerWall, innerWall, topSurface, sparseInfill, solidInfill, gapFill, support, bridge, firstLayer, firstLayerInfill, travel)
}

data class Accels(
    val normal: Int,
    val outerWall: Int,
    val innerWall: Int,
    val topSurface: Int,
    val sparseInfill: Int,
    val travel: Int,
    val firstLayer: Int,
) {
    fun all() = listOf(normal, outerWall, innerWall, topSurface, sparseInfill, travel, firstLayer)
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
    val walls: Int,
    val topLayers: Int,
    val bottomLayers: Int,
    val infillPercent: Int,
    val infillPattern: String,
    val topPattern: String,
    val seam: String,
    val ironing: Ironing?,
    val spiralVase: Boolean,
    val speeds: Speeds,
    val accels: Accels,
    val maxVolumetricSpeed: Double,
    val flowRatio: Double,
    val pressureAdvance: Double,
    val fanMin: Int,
    val fanMax: Int,
    val fanMinLayerTime: Int,
    val slowDownLayerTime: Int,
    val overhangThreshold: Int,
    val overhangFan: Int,
    val auxFan: Int,
    val noFanFirstLayers: Int,
    val retractLength: Double,
    val retractSpeed: Int,
    val zHop: Double,
    val wipe: Boolean,
    val brimMm: Int,
    val elephantFoot: Double,
    val supportTopZ: Double,
    /** Laju alir infill jarang yang benar-benar dipakai (mm³/s) setelah semua batas. */
    val infillFlow: Double,
    /** Fitur yang kecepatannya diturunkan oleh batas MVS atau batas material. */
    val limitedFeatures: List<String>,
)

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
