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
    ;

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
    }
}

enum class BrimMode(val label: String) {
    AUTO("Brim otomatis"),
    OFF("Tanpa brim"),
    ON("Brim 5 mm"),
}

/** Pilihan slicing di luar profil filamen. */
data class SliceSettings(
    val profile: ProfileValues,
    val support: SupportOptions = SupportOptions(),
    val brim: BrimMode = BrimMode.AUTO,
    val infillOverride: InfillPattern? = null,
    val infillPercentOverride: Int? = null,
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
 * sehingga UI bisa menggambar tumpukan layer tanpa membebani memori.
 */
class SliceProgress(
    val fraction: Float,
    val stage: SliceStage,
    val layer: Int = 0,
    val layers: Int = 0,
    val outline: LayerOutline? = null,
) {
    val text: String
        get() = if (layers > 0) "${stage.label} ${layer.coerceIn(0, layers)}/$layers" else stage.label
}
