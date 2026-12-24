package com.filatune.k2.backend.model

/**
 * Deskripsi ilustrasi animasi untuk satu pengaturan. Backend hanya menentukan jenis dan nilainya;
 * lapisan UI yang menggambar, sehingga nilai yang dipilih ikut tergambar (mis. tebal layer, pola infill).
 */
sealed interface Visual {
    data class Layers(val layer: Double, val firstLayer: Double, val focusFirst: Boolean = false) : Visual
    data class LineWidth(val width: Double, val nozzle: Double) : Visual
    data class Seam(val mode: SeamMode, val scarf: Boolean = false, val staggered: Boolean = false) : Visual
    data class Walls(val count: Int, val order: WallOrder, val infillFirst: Boolean = false) : Visual
    data class WallGen(val arachne: Boolean) : Visual
    data class Shells(val top: Int, val bottom: Int) : Visual
    data class Infill(val pattern: InfillPattern, val density: Int) : Visual
    /**
     * Kecepatan [mmPerSec] (nyata, setelah batas aliran) untuk jenis garis [line]: nozzle menyusuri garis itu
     * secepat nilainya. [requested] = pilihan pengguna bila dipotong batas aliran; [flow] = aliran mm³/s di kecepatan itu.
     */
    data class Speed(val mmPerSec: Int, val line: SpeedLine = SpeedLine.GENERIC, val requested: Int? = null, val flow: Double? = null) : Visual
    /** Akselerasi; [decelPercent] < 100 = pengereman lebih halus (accel_to_decel). [label] = jenis gerak. */
    data class Acceleration(val mmPerSec2: Int, val decelPercent: Int = 100, val label: String? = null) : Visual
    /** Jerk / square corner velocity; [corner] = tampilkan sebagai kecepatan belok pojok K2 (1–20 mm/s). */
    data class Jerk(val mmPerSec: Int, val corner: Boolean = false) : Visual
    /** Waktu layer minimum [seconds] (0 = mati) dibanding waktu dingin profil [coolSeconds] untuk bagian kecil. */
    data class LayerTime(val seconds: Int, val coolSeconds: Int) : Visual
    /** Ujung garis isian masuk ke dinding sejauh [percent] % lebar garis. */
    data class WallOverlap(val percent: Int) : Visual
    data class Temperature(val target: HeatTarget, val celsius: Int) : Visual
    data class Fan(val percent: Int, val kind: FanKind) : Visual
    data class Retraction(val length: Double, val zHop: Double, val wipe: Boolean) : Visual
    data class Flow(val ratio: Double) : Visual
    data class PressureAdvance(val k: Double) : Visual
    data class VolumetricSpeed(val mm3: Double) : Visual
    /** Sudut dinding menggantung diukur dari garis vertikal. */
    data class Overhang(val angleFromVertical: Int) : Visual
    data class Support(val tree: Boolean, val gapMm: Double) : Visual
    data class Brim(val widthMm: Int, val skirt: Boolean = false) : Visual
    data class ElephantFoot(val mm: Double) : Visual
    data class Travel(val avoidWalls: Boolean) : Visual
    data class Sequence(val byObject: Boolean) : Visual
    data class Spool(val diameter: Double, val density: Double) : Visual
    data object Bridge : Visual
    data object Ironing : Visual
    data object HoleCompensation : Visual
    data object Resolution : Visual
    data object PrimeTower : Visual
    data object Flush : Visual
    data object FuzzySkin : Visual
    data object Vase : Visual
    data object Raft : Visual
    data object GCode : Visual
    data object Interlocking : Visual
    data object Timelapse : Visual
}

enum class HeatTarget { NOZZLE, BED, CHAMBER }

/** Jenis garis yang digambar animasi kecepatan. */
enum class SpeedLine(val label: String) {
    GENERIC("garis"),
    OUTER_WALL("dinding luar"),
    INNER_WALL("dinding dalam"),
    SPARSE_INFILL("infill"),
    SOLID_INFILL("infill padat"),
    TOP_SURFACE("permukaan atas"),
    SUPPORT("support"),
    SUPPORT_INTERFACE("interface support"),
    FIRST_LAYER("layer pertama"),
    FIRST_LAYER_INFILL("infill layer pertama"),
    TRAVEL("travel"),
}

enum class FanKind { PART, AUX, OVERHANG, EXHAUST }
