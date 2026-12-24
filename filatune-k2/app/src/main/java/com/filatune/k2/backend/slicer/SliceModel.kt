package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.engine.ProfileEngine
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.WallOrder
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
    BLOCK(
        "Block", SupportType.NORMAL,
        "Balok kotak penuh selebar overhang + 1 mm di tiap sisi, berdinding: paling kokoh untuk overhang lebar & berat.", 1,
    ),
    TREE_FINE(
        "Tree Fine", SupportType.TREE, "Ujung cabang sangat kecil (0,6 mm) dan rapat: bekas paling halus untuk miniatur & wajah figur.", 1,
        TreeOptions(branchAngle = 50, branchDistance = 3.0, branchDiameter = 2.4, tipDiameter = 0.6),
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

/**
 * Tanda support yang dilukis pengguna (Edit support): bola berjari-jari [radius] mm di titik ([x], [y], [z]).
 * [enforce] true = wajib diberi support (penguat), false = dilarang (penghalang). Di parameter slicer koordinatnya
 * koordinat mesh asli; di [SliceSettings.supportMarks] sudah koordinat plat (setelah putar, skala & letak).
 */
data class SupportMark(val x: Double, val y: Double, val z: Double, val radius: Double, val enforce: Boolean) {
    companion object {
        val RADIUS_RANGE = 1.0..15.0
        const val MAX_MARKS = 400

        /**
         * Tanda di koordinat mesh asli → koordinat plat untuk tiap salinan, persis seperti [Mesh.placed] dan
         * [PlateLayout.build]: putar [o], skala, lalu geser pusat kotak ke [centers] dan Z minimum ke 0.
         */
        fun place(marks: List<SupportMark>, mesh: Mesh, scalePercent: Double, o: Orientation, centers: List<DoubleArray>): List<SupportMark> {
            if (marks.isEmpty()) return emptyList()
            val s = scalePercent / 100.0
            val r = o.matrix
            val b = mesh.orientedBounds(o)
            return centers.flatMap { c ->
                val dx = c[0] - s * (b.minX + b.maxX) / 2
                val dy = c[1] - s * (b.minY + b.maxY) / 2
                val dz = -s * b.minZ
                marks.map { m ->
                    SupportMark(
                        s * (r[0] * m.x + r[1] * m.y + r[2] * m.z) + dx,
                        s * (r[3] * m.x + r[4] * m.y + r[5] * m.z) + dy,
                        s * (r[6] * m.x + r[7] * m.y + r[8] * m.z) + dz,
                        m.radius,
                        m.enforce,
                    )
                }
            }
        }
    }
}

/**
 * Preset support siap pakai: jarak Z/XY, lapisan antarmuka & pola diatur sekaligus untuk tujuan tertentu
 * (permukaan bawah rata, mudah dilepas, kokoh, hemat). Gaya & tipe support tidak diubah kecuali [style] diisi.
 */
enum class SupportPreset(val label: String, val note: String, val style: SupportStyle? = null, val apply: (SupportOptions) -> SupportOptions) {
    SMOOTH_EASY(
        "Rata & mudah lepas", "Seimbang (disarankan): atap antarmuka 3 lapis rapat bersilang, jarak Z 0,2 mm — bawah model rata, support tetap mudah dicabut.",
        apply = { it.copy(topZ = 0.2, xyDistance = 0.7, topInterfaceLayers = 3, bottomInterfaceLayers = 2, interfacePattern = InterfacePattern.INTERLACED, interfaceSpacing = 0.3) },
    ),
    SMOOTH(
        "Permukaan bawah halus", "Atap 4 lapis sangat rapat (0,15 mm) dan jarak Z 0,16 mm: permukaan di atas support paling rata, sedikit lebih susah dilepas.",
        apply = { it.copy(topZ = 0.16, xyDistance = 0.6, topInterfaceLayers = 4, bottomInterfaceLayers = 2, interfacePattern = InterfacePattern.INTERLACED, interfaceSpacing = 0.15) },
    ),
    EASY(
        "Paling mudah dilepas", "Jarak Z 0,28 mm, jarak XY 0,9 mm, atap 2 lapis renggang, tanpa dinding: support terlepas dengan jari, bawah sedikit bergaris.",
        apply = { it.copy(topZ = 0.28, xyDistance = 0.9, topInterfaceLayers = 2, bottomInterfaceLayers = 0, interfacePattern = InterfacePattern.RECTILINEAR, interfaceSpacing = 0.6, wallLoops = 0, patternSpacing = 3.0) },
    ),
    PETG(
        "PETG / TPU anti-lengket", "PETG & TPU menempel kuat ke support: jarak Z 0,3 mm dan XY 1 mm, atap konsentris 2 lapis agar tidak menyatu.",
        apply = { it.copy(topZ = 0.3, xyDistance = 1.0, topInterfaceLayers = 2, bottomInterfaceLayers = 0, interfacePattern = InterfacePattern.CONCENTRIC, interfaceSpacing = 0.4) },
    ),
    STURDY(
        "Kokoh (model tinggi)", "Isi kisi 2 mm berdinding, foot 2 lapis di plat: support tidak goyang/roboh pada model tinggi & berat.",
        apply = { it.copy(pattern = SupportPattern.RECTILINEAR_GRID, patternSpacing = 2.0, wallLoops = 1, footLayers = 2, topInterfaceLayers = 3, interfaceSpacing = 0.3) },
    ),
    SAVER(
        "Hemat filamen", "Tree Slim dengan isi renggang 4 mm dan atap 2 lapis: filamen & waktu paling sedikit.",
        style = SupportStyle.TREE_SLIM,
        apply = { it.copy(patternSpacing = 4.0, topInterfaceLayers = 2, interfaceSpacing = 0.5, wallLoops = 0) },
    ),
    MINI(
        "Miniatur & figur", "Tree Fine: ujung cabang 0,6 mm, jarak Z 0,18 mm — bekas sentuh paling kecil di wajah & detail halus.",
        style = SupportStyle.TREE_FINE,
        apply = { it.copy(topZ = 0.18, xyDistance = 0.6, topInterfaceLayers = 2, interfaceSpacing = 0.25, interfacePattern = InterfacePattern.CONCENTRIC) },
    ),
    ;

    /** Terapkan ke [o]; bila support mati, gaya preset (atau Snug) diaktifkan. */
    fun applyTo(o: SupportOptions): SupportOptions {
        val styled = when {
            style != null -> o.withStyle(style)
            !o.enabled -> o.withStyle(SupportStyle.SNUG)
            else -> o
        }
        return apply(styled)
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
    /** Urutan dinding (Wall sequence); null = profil. Outer/Inner: garis luar dicetak dulu sebagai patokan bentuk. */
    val wallOrder: WallOrder? = null,
    /** Pengali kecepatan lama (riwayat sebelum 2.10): dinding, isian, permukaan, support; layer pertama & travel tetap. */
    val speedPercent: Int = 100,
    /** Kecepatan (mm/s), aliran, akselerasi, dan waktu layer pilihan pengguna. */
    val speed: SpeedTune = SpeedTune(),
) {
    val isDefault get() = this == TuneOptions()

    fun applyTo(v: ProfileValues): ProfileValues {
        var r = v
        if (!v.spiralVase) {
            layerHeight?.let { r = r.copy(layerHeight = round2(it.coerceIn(layerRange(v.nozzle)))) }
            walls?.let { r = r.copy(walls = it.coerceIn(WALL_RANGE)) }
            topLayers?.let { r = r.copy(topLayers = it.coerceIn(SHELL_RANGE), topShellMm = 0.0) }
            bottomLayers?.let { r = r.copy(bottomLayers = it.coerceIn(SHELL_RANGE), bottomShellMm = 0.0) }
            wallOrder?.let { r = r.copy(wallOrder = it) }
        }
        val k = speedPercent.coerceIn(SPEED_RANGE)
        // Tinggi layer baru mengubah batas aliran, jadi kecepatan dihitung ulang dari target bila layer berubah.
        if (k != 100 || !speed.isDefault || r.layerHeight != v.layerHeight) r = speed.applyTo(r, k)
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

/**
 * Kecepatan pilihan pengguna dalam mm/s per jenis garis (null = profil), seperti tab Speed di Creality Print.
 * Kecepatan yang benar-benar dicetak tetap dibatasi aliran maksimum hotend ([maxFlow] atau MVS filamen):
 * nozzle tidak bisa melelehkan filamen lebih cepat dari itu, dan garis yang lebih cepat akan kurang isi.
 */
data class SpeedTune(
    val outerWall: Int? = null,
    val innerWall: Int? = null,
    val sparseInfill: Int? = null,
    /** Infill padat dan alas (layer bawah setelah layer pertama). */
    val solidInfill: Int? = null,
    val topSurface: Int? = null,
    val support: Int? = null,
    val supportInterface: Int? = null,
    /** Dinding & garis lain di layer pertama. */
    val firstLayer: Int? = null,
    /** Isi alas di layer pertama. */
    val firstLayerInfill: Int? = null,
    val travel: Int? = null,
    /** Aliran maksimum (MVS, mm³/s). */
    val maxFlow: Double? = null,
    /** Akselerasi cetak (mm/s²) untuk dinding dalam, isian, support, dan travel (mengikuti perbandingan profil). */
    val accel: Int? = null,
    /** Akselerasi dinding luar & permukaan atas (mm/s²): terpisah supaya permukaan luar tetap presisi. */
    val outerAccel: Int? = null,
    val firstLayerAccel: Int? = null,
    /** Kecepatan belok pojok dinding luar & permukaan atas (mm/s, SQUARE_CORNER_VELOCITY). */
    val cornerSpeed: Int? = null,
    /** Perlambatan sebagai persen akselerasi (ACCEL_TO_DECEL). */
    val decelPercent: Int? = null,
    /** Tumpang-tindih isian dengan dinding (persen lebar garis isian). */
    val infillWallOverlap: Int? = null,
    /** Waktu layer minimum (detik); 0 = layer kecil tidak diperlambat. */
    val minLayerTime: Int? = null,
) {
    val isDefault get() = this == SpeedTune()

    /** Ringkasan pilihan pengguna untuk riwayat, mis. "dinding luar 300 · infill 600 mm/s · aliran 32 mm³/s". */
    val summary: String
        get() {
            val mm = listOfNotNull(
                outerWall?.let { "dinding luar $it" }, innerWall?.let { "dinding dalam $it" }, sparseInfill?.let { "infill $it" },
                solidInfill?.let { "padat/alas $it" }, topSurface?.let { "atas $it" }, support?.let { "support $it" },
                supportInterface?.let { "atap support $it" }, firstLayer?.let { "layer pertama $it" },
                firstLayerInfill?.let { "infill layer pertama $it" }, travel?.let { "travel $it" },
            )
            return (listOfNotNull(mm.takeIf { it.isNotEmpty() }?.joinToString(" · ", postfix = " mm/s")) + listOfNotNull(
                maxFlow?.let { "aliran ${java.lang.String.format(java.util.Locale.US, "%.1f", it)} mm³/s" },
                accel?.let { "akselerasi $it" }, outerAccel?.let { "akselerasi dinding luar $it" },
                firstLayerAccel?.let { "akselerasi layer pertama $it" }, cornerSpeed?.let { "belok pojok $it mm/s" },
                decelPercent?.let { "perlambatan $it%" }, infillWallOverlap?.let { "isian–dinding $it%" },
                minLayerTime?.let { "layer min $it s" },
            )).joinToString(" · ").ifEmpty { "Profil" }
        }

    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        outerWall?.let { put("outerWall", it) }
        innerWall?.let { put("innerWall", it) }
        sparseInfill?.let { put("sparseInfill", it) }
        solidInfill?.let { put("solidInfill", it) }
        topSurface?.let { put("topSurface", it) }
        support?.let { put("support", it) }
        supportInterface?.let { put("supportInterface", it) }
        firstLayer?.let { put("firstLayer", it) }
        firstLayerInfill?.let { put("firstLayerInfill", it) }
        travel?.let { put("travel", it) }
        maxFlow?.let { put("maxFlow", it) }
        accel?.let { put("accel", it) }
        outerAccel?.let { put("outerAccel", it) }
        firstLayerAccel?.let { put("firstLayerAccel", it) }
        cornerSpeed?.let { put("cornerSpeed", it) }
        decelPercent?.let { put("decelPercent", it) }
        infillWallOverlap?.let { put("infillWallOverlap", it) }
        minLayerTime?.let { put("minLayerTime", it) }
    }

    /** [percent] = pengali lama untuk garis yang tidak diatur sendiri (layer pertama & travel tidak ikut). */
    fun applyTo(v: ProfileValues, percent: Int = 100): ProfileValues {
        val mvs = maxFlow?.coerceIn(FLOW_RANGE) ?: v.maxVolumetricSpeed
        val material = ProfileEngine.materialSpeedCap(v.filament, v.nozzle)
        val k = percent / 100.0
        val t = v.speedTargets
        val w = v.widths
        val limited = mutableListOf<String>()
        fun sp(name: String, own: Int?, target: Int, w: Double, h: Double, share: Double = 1.0, scaled: Boolean = true, wallCap: Int? = null): Int {
            val result = if (own != null) {
                val want = own.coerceIn(SPEED_RANGE)
                ProfileEngine.capSpeed(want.toDouble(), mvs, share, w, h).also { if (it < want) limited += name }
            } else {
                val cap = listOfNotNull(material, wallCap).minOrNull()
                val base = ProfileEngine.capSpeed(target.toDouble(), mvs, share, w, h, cap)
                if (base < target) limited += name
                if (scaled && percent != 100) ProfileEngine.capSpeed(base * k, mvs, share, w, h) else base
            }
            return result
        }
        val h = v.layerHeight
        val h0 = v.firstLayerHeight
        val q = ProfileEngine.QUALITY_SHARE
        val solid = sp("infill padat", solidInfill, t.solidInfill, w.solidInfill, h)
        val supportSpeed = sp("support", support, t.support, w.support, h)
        val first = sp("layer pertama", firstLayer, t.firstLayer, w.firstLayer, h0, scaled = false)
        val speeds = v.speeds.copy(
            outerWall = sp("dinding luar", outerWall, t.outerWall, w.outerWall, h, q, wallCap = v.wallSpeedCap),
            innerWall = sp("dinding dalam", innerWall, t.innerWall, w.innerWall, h, wallCap = v.wallSpeedCap),
            topSurface = sp("permukaan atas", topSurface, t.topSurface, w.topSurface, h, q),
            sparseInfill = sp("infill", sparseInfill, t.sparseInfill, w.sparseInfill, h),
            solidInfill = solid,
            gapFill = max(5, (solid * 0.8 / 5).toInt() * 5),
            support = supportSpeed,
            supportInterface = supportInterface?.let { sp("atap support", it, it, w.support, h) } ?: max(5, (supportSpeed * 0.6 / 5).toInt() * 5),
            firstLayer = first,
            firstLayerInfill = sp("infill layer pertama", firstLayerInfill, t.firstLayerInfill, w.firstLayer, h0, scaled = false),
            skirt = min(v.speeds.skirt, first),
            travel = travel?.coerceIn(SPEED_RANGE) ?: v.speeds.travel,
        )
        var accels = v.accels
        accel?.let { a ->
            val f = a.coerceIn(ACCEL_RANGE).toDouble() / max(1, v.accels.normal)
            fun scale(x: Int) = ((x * f / 100).roundToInt() * 100).coerceIn(300, K2Pro.MAX_ACCEL)
            // Dinding luar & permukaan atas tidak ikut: akselerasinya diatur sendiri ([outerAccel]).
            accels = accels.copy(
                normal = a.coerceIn(ACCEL_RANGE), innerWall = scale(v.accels.innerWall),
                sparseInfill = scale(v.accels.sparseInfill), travel = scale(v.accels.travel),
            )
        }
        outerAccel?.let { a ->
            val oa = a.coerceIn(OUTER_ACCEL_RANGE)
            accels = accels.copy(outerWall = oa, topSurface = oa)
        }
        firstLayerAccel?.let { a ->
            val fa = a.coerceIn(FIRST_ACCEL_RANGE)
            accels = accels.copy(firstLayer = fa, firstLayerTravel = max(v.accels.firstLayerTravel, fa))
        }
        val jerks = cornerSpeed?.coerceIn(K2Pro.CORNER_RANGE)?.let { c -> v.jerks.copy(outerWall = c, topSurface = c) } ?: v.jerks
        return v.copy(
            speeds = speeds,
            accels = accels,
            jerks = jerks,
            decelPercent = decelPercent?.coerceIn(DECEL_RANGE) ?: v.decelPercent,
            infillWallOverlap = infillWallOverlap?.coerceIn(OVERLAP_RANGE) ?: v.infillWallOverlap,
            maxVolumetricSpeed = mvs,
            minLayerTime = minLayerTime?.coerceIn(LAYER_TIME_RANGE) ?: v.minLayerTime,
            infillFlow = Math.round(h * w.sparseInfill * speeds.sparseInfill * 10) / 10.0,
            limitedFeatures = limited,
        )
    }

    companion object {
        /** Kecepatan garis yang bisa dipilih (mm/s); 600 = batas gerak K2 Pro. */
        val SPEED_RANGE = 10..K2Pro.MAX_SPEED
        /** Aliran maksimum yang bisa dipilih (mm³/s); 40 = batas hotend seri K2. */
        val FLOW_RANGE = 2.0..K2Pro.HOTEND_MAX_FLOW
        val ACCEL_RANGE = 1000..K2Pro.MAX_ACCEL
        val OUTER_ACCEL_RANGE = 500..K2Pro.MAX_ACCEL
        val DECEL_RANGE = 25..100
        val OVERLAP_RANGE = 10..50
        val FIRST_ACCEL_RANGE = 300..10_000
        val LAYER_TIME_RANGE = 0..30

        fun fromJson(j: org.json.JSONObject?): SpeedTune {
            if (j == null) return SpeedTune()
            fun i(k: String) = if (j.has(k)) j.optInt(k) else null
            return SpeedTune(
                outerWall = i("outerWall")?.coerceIn(SPEED_RANGE), innerWall = i("innerWall")?.coerceIn(SPEED_RANGE),
                sparseInfill = i("sparseInfill")?.coerceIn(SPEED_RANGE), solidInfill = i("solidInfill")?.coerceIn(SPEED_RANGE),
                topSurface = i("topSurface")?.coerceIn(SPEED_RANGE), support = i("support")?.coerceIn(SPEED_RANGE),
                supportInterface = i("supportInterface")?.coerceIn(SPEED_RANGE), firstLayer = i("firstLayer")?.coerceIn(SPEED_RANGE),
                firstLayerInfill = i("firstLayerInfill")?.coerceIn(SPEED_RANGE), travel = i("travel")?.coerceIn(SPEED_RANGE),
                maxFlow = if (j.has("maxFlow")) j.optDouble("maxFlow").takeIf { it.isFinite() }?.coerceIn(FLOW_RANGE) else null,
                accel = i("accel")?.coerceIn(ACCEL_RANGE), outerAccel = i("outerAccel")?.coerceIn(OUTER_ACCEL_RANGE),
                firstLayerAccel = i("firstLayerAccel")?.coerceIn(FIRST_ACCEL_RANGE),
                cornerSpeed = i("cornerSpeed")?.coerceIn(K2Pro.CORNER_RANGE), decelPercent = i("decelPercent")?.coerceIn(DECEL_RANGE),
                infillWallOverlap = i("infillWallOverlap")?.coerceIn(OVERLAP_RANGE),
                minLayerTime = i("minLayerTime")?.coerceIn(LAYER_TIME_RANGE),
            )
        }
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
    /** Hemat filamen: garis purge awal & pembersihan saat ganti warna. */
    val purge: PurgeOptions = PurgeOptions(),
    /** Tanda support yang dilukis (koordinat plat, sudah termasuk semua salinan). */
    val supportMarks: List<SupportMark> = emptyList(),
)

/** Garis pembersih nozzle di awal cetak (setelah START_PRINT). [filamentMm] = panjang filamen yang dibuang. */
enum class StartPurge(val label: String, val note: String, val filamentMm: Double, val seconds: Double) {
    ECO("Hemat", "Satu garis pendek 60 mm di tepi kiri plat (±8 mm filamen). Nozzle tetap terisi sebelum skirt/model.", 8.0, 5.0),
    STANDARD("Standar K2", "Dua garis 150 mm seperti profil resmi K2 Pro (±30 mm filamen).", 30.0, 12.0),
    OFF("Mati", "Tanpa garis: nozzle diisi oleh skirt/brim. Paling hemat, tetapi garis pertama model bisa tipis.", 0.0, 0.0),
}

/** Banyaknya pembersihan (purge) di prime tower setiap ganti warna. */
enum class PurgeLevel(val label: String, val note: String, val volume: Double) {
    AUTO("Otomatis per warna", "Dihitung dari pasangan warna: gelap → terang butuh lebih banyak, terang → gelap sedikit.", 0.0),
    LOW("Hemat", "15 mm³ per ganti: paling sedikit buangan, sisa warna lama bisa terlihat tipis.", 15.0),
    STANDARD("Standar", "45 mm³ per ganti seperti profil K2 Creality Print.", 45.0),
    HIGH("Bersih", "75 mm³ per ganti: warna paling bersih untuk transisi gelap ke terang.", 75.0),
}

/**
 * Pengaturan hemat filamen. [intoInfill] = setelah ganti warna, sisa filamen lama di nozzle dan transisi warna
 * dicetak ke bagian tersembunyi model (infill yang dipadatkan seperlunya, infill padat dalam, lalu dinding dalam)
 * alih-alih dibuang; makro printer hanya membuang [CHUTE_FLOOR]. Prime tower hanya menampung sisa yang tidak muat. [wipe] = setelah ganti filamen, nozzle dilap di sikat
 * silikon belakang K2 sebelum kembali ke model.
 */
data class PurgeOptions(
    val start: StartPurge = StartPurge.ECO,
    val level: PurgeLevel = PurgeLevel.AUTO,
    val intoInfill: Boolean = true,
    /** false = tanpa prime tower (sisa warna hanya dibuang makro ganti filamen printer). */
    val tower: Boolean = true,
    /** Lap nozzle di sikat silikon sesudah tiap ganti filamen (± [GcodeWriter.WIPE_SECONDS] s); bawaan mati = langsung lanjut. */
    val wipe: Boolean = false,
) {
    /** Volume pembersihan (mm³) saat ganti dari warna [from] ke [to] ("#RRGGBB"). */
    fun volume(from: String?, to: String?): Double {
        if (level != PurgeLevel.AUTO) return level.volume
        val a = MeshColors.parseHex(from ?: "") ?: return PurgeLevel.STANDARD.volume
        val b = MeshColors.parseHex(to ?: "") ?: return PurgeLevel.STANDARD.volume
        fun lum(c: Int): Double {
            fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.04045) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(c shr 16 and 255) + 0.7152 * ch(c shr 8 and 255) + 0.0722 * ch(c and 255)
        }
        val lighter = (lum(b) - lum(a)).coerceAtLeast(0.0)
        val diff = (MeshColors.distance(a, b) / 765.0).coerceIn(0.0, 1.0)
        return (AUTO_MIN + 55 * Math.sqrt(lighter) + 25 * diff).coerceIn(AUTO_MIN, AUTO_MAX)
    }

    /**
     * Buangan tetap (mm³) makro ganti filamen printer di saluran belakang per ganti; firmware K2 membacanya dari
     * `flush_volumes_matrix` di G-code. Dengan [intoInfill] hanya [CHUTE_FLOOR]; tanpanya sisa filamen lama
     * di nozzle ([NOZZLE_VOLUME]) + [CHUTE_MIN], seperti batas bawah Creality Print.
     */
    val chuteBase: Double get() = if (intoInfill) CHUTE_FLOOR else NOZZLE_VOLUME + CHUTE_MIN

    /**
     * Pembersihan (mm³) yang dicetak slicer sendiri setelah makro printer: ke model bila [intoInfill], sisanya ke
     * prime tower. Total per ganti selalu [chuteBase] + nilai ini = volume nozzle + [CHUTE_MIN] + [volume].
     */
    fun slicerVolume(from: String?, to: String?): Double =
        volume(from, to) + if (intoInfill) NOZZLE_VOLUME + CHUTE_MIN - CHUTE_FLOOR else 0.0

    companion object {
        const val AUTO_MIN = 12.0
        const val AUTO_MAX = 85.0
        /** `nozzle_volume` profil mesin K2 Pro Creality Print (mm³): sisa filamen lama antara pisau dan ujung nozzle. */
        const val NOZZLE_VOLUME = 183.0
        /** Pembersihan warna minimum di atas volume nozzle (mm³), seperti FlushVolCalc Creality Print. */
        const val CHUTE_MIN = 60.0
        /**
         * Buangan saluran belakang per ganti saat sisa dicetak ke model (mm³). Bukan nol: nilai 0 di
         * `flush_volumes_matrix` bisa dibaca firmware sebagai "tanpa data" dan diganti buangan bawaannya.
         */
        const val CHUTE_FLOOR = 1.0
        /** Kepadatan maksimum isian pembersih (1 = padat penuh). */
        const val FLUSH_DENSITY_MAX = 1.0
    }
}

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
    /** Dinding overhang: tingkat gantung 1..4 (10–25 %, 25–50 %, 50–75 %, > 75 % lebar garis), menentukan kecepatan. */
    val overhang: Int = 0,
) {
    fun withTool(t: Int): ExtrusionPath = if (t == tool) this else ExtrusionPath(feature, xy, width, spiral, speed, pressureAdvance, t, overhang)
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
    /** Filamen (mm) yang dibuang makro ganti filamen printer di saluran belakang (dari `flush_volumes_matrix`). */
    val chuteFilamentMm: Double = 0.0,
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
