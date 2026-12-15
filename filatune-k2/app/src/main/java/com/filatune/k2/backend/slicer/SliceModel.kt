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
}

enum class SupportMode(val label: String) {
    OFF("Tanpa support"),
    NORMAL("Support normal (otomatis)"),
}

enum class BrimMode(val label: String) {
    AUTO("Brim otomatis"),
    OFF("Tanpa brim"),
    ON("Brim 5 mm"),
}

/** Pilihan slicing di luar profil filamen. */
data class SliceSettings(
    val profile: ProfileValues,
    val support: SupportMode = SupportMode.OFF,
    val supportOnPlateOnly: Boolean = true,
    val brim: BrimMode = BrimMode.AUTO,
    val infillOverride: InfillPattern? = null,
    val infillPercentOverride: Int? = null,
    /** Null = pakai filamen yang sedang terpasang di ekstruder (tanpa perintah T). 0..3 = slot CFS 1A..1D. */
    val cfsSlot: Int? = null,
    val appVersion: String = "",
)

/** Satu jalur ekstrusi: titik xy berurutan (mm). */
class ExtrusionPath(
    val feature: Feature,
    val xy: DoubleArray,
    val width: Double,
    /** Z naik bertahap sepanjang jalur (mode vas). */
    val spiral: Boolean = false,
)

data class SliceStats(
    val layers: Int,
    val printSeconds: Double,
    val filamentMm: Double,
    val filamentGrams: Double,
    val minX: Double, val minY: Double, val maxX: Double, val maxY: Double, val maxZ: Double,
    /** Total panjang ekstrusi per fitur (mm) untuk ringkasan. */
    val featureMm: Map<Feature, Double>,
)

/** Data pratinjau ringan: per layer, segmen garis (x1,y1,x2,y2,...) per fitur. */
class PreviewLayer(val z: Double, val height: Double, val lines: Map<Feature, FloatArray>)

class SliceResult(
    val gcode: File,
    val fileName: String,
    val stats: SliceStats,
    val preview: List<PreviewLayer>,
    val warnings: List<String>,
    /** Pola infill yang benar-benar dipakai. */
    val infillUsed: InfillPattern?,
)

class SliceException(message: String) : Exception(message)
