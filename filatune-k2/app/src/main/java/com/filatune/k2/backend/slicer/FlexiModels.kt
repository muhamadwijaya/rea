package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.K2Pro

/** Kategori desain artikulasi (PRD §3). */
enum class FlexiCategory(val label: String, val note: String) {
    TOYS("Mainan", "Hewan & karakter: ruas berantai yang menekuk"),
    SPHERE("Bola", "Benda bulat: pita berputar, cincin, spiral pegas"),
    PANEL("Panel datar", "Lempeng, kartu, gantungan: kisi, lipat, geser"),
    ORGANIC("Organik", "Sisik, gelombang, voronoi, daun"),
    MECHANICAL("Mekanis", "Engsel mikro, ball joint, ratchet, rel, teleskop"),
    KINETIC("Kinetik", "Bunga mekanis, armor, origami, patung kinetik"),
}

/** Cara model dibagi menjadi bagian. */
enum class FlexiLayout(val label: String, val note: String) {
    CHAIN("Ruas berantai", "Dipotong melintang sepanjang sumbu panjang, ruas tersambung berurutan"),
    GRID("Kisi ubin", "Dibagi menjadi ubin; tiap sisi ubin yang bersebelahan diberi sendi"),
    RADIAL("Kelopak radial", "Pusat (hub) + kelopak yang terlipat ke atas seperti bunga"),
    RINGS("Cincin konsentris", "Cincin bertingkat dari pusat; tiap cincin berputar/bergeser terkunci"),
    BANDS("Pita lintang", "Pita mendatar (lintang) yang berputar di sumbu tegak, terkunci pin pusat"),
    SPIRAL("Spiral pegas", "Celah spiral dari pusat: model memanjang/memendek seperti per"),
}

/** Bentuk garis potong antar ruas (tata letak berantai). */
enum class FlexiCutShape(val label: String, val note: String) {
    STRAIGHT("Lurus", "Ruas rata seperti ular/rantai"),
    CHEVRON("Chevron", "Potongan V seperti sisik naga/ikan"),
    WAVE("Gelombang", "Garis potong bergelombang yang organik"),
    ZIGZAG("Zigzag", "Gigi gergaji, cocok buaya/reptil"),
    ARC("Busur sisik", "Potongan melengkung seperti sisik ikan"),
    STEP("Tangga", "Potongan bertingkat (blok/robot), ruas saling mengunci"),
}

/** Bentuk ubin untuk tata letak kisi. */
enum class FlexiTile(val label: String) {
    SQUARE("Kotak"), BRICK("Bata"), HEX("Heksagon"), DIAMOND("Diamond"), TRIANGLE("Segitiga"), VORONOI("Voronoi"),
}

/** Jenis gerak (PRD §7). */
enum class FlexiMotion(val label: String, val note: String) {
    BEND("Tekuk", "Ruas menekuk ke kiri-kanan"),
    WAVE("Gelombang", "Gerak bergelombang berurutan seperti ular berenang"),
    FOLD("Lipat", "Ruas terlipat ke atas/bawah di sumbu datar"),
    ROTATE("Putar", "Bagian berputar di porosnya"),
    TWIST("Pilin", "Pita berputar mengelilingi sumbu tegak"),
    SLIDE("Geser", "Bagian bergeser maju-mundur di jalurnya"),
    EXPAND("Mekar/kempis", "Memanjang & memendek seperti pegas/teleskop"),
    OPEN_CLOSE("Buka/tutup", "Kelopak membuka & menutup"),
    MULTI("Multi-sumbu", "Tekuk ke samping sekaligus naik-turun"),
}

/**
 * Jenis sendi (PRD §4) dengan celah awal per sisi dari tabel PRD §5. Nilai ini titik awal: kalibrasi dengan
 * kupon uji celah karena hasil tiap printer/filamen berbeda.
 */
enum class FlexiJoint(
    val label: String,
    val note: String,
    val clearance: Double,
    val range: ClosedFloatingPointRange<Double>,
    val table: String,
) {
    PIN("Pin", "Pin kerucut di dalam cincin C bersumbu tegak: berputar satu sumbu, tertahan atas-bawah", 0.30, 0.25..0.35, "Rotasi"),
    BALL("Ball-and-socket", "Bola di dalam soket: tekuk ke samping & naik-turun (multi arah)", 0.35, 0.30..0.40, "Ball-and-socket"),
    HINGE("Engsel lipat", "Engsel print-in-place sumbu datar dengan pin kerucut di antara knuckle", 0.35, 0.30..0.40, "Engsel print-in-place"),
    SLIDE("Geser", "Pin di dalam alur memanjang: maju-mundur sekaligus berputar sedikit", 0.25, 0.20..0.30, "Geser bebas"),
    RING("Cincin captive", "Cincin berputar bebas, terkunci alur V sehingga tidak lepas", 0.30, 0.25..0.35, "Rotasi"),
    RATCHET("Ratchet", "Pin bergigi di cincin bergigi: berputar bertahap (klik)", 0.30, 0.25..0.35, "Rotasi"),
    UNIVERSAL("Universal", "Selang-seling pin tegak & engsel datar: gerak dua sumbu", 0.35, 0.30..0.40, "Engsel print-in-place"),
    LIVING("Living hinge", "Lembar tipis lentur tanpa celah sendi; terbaik untuk TPU/PETG", 0.30, 0.20..0.35, "Garis potong visual"),
    SNAP("Snap-fit", "Kenop bulat dengan tonjolan klik; bisa dirakit/dilepas", 0.18, 0.15..0.20, "Geser rapat"),
}

enum class FlexiDistribution(val label: String) { EVEN("Rata"), TAPER("Mengecil ke ujung"), CENTER("Rapat di tengah") }

enum class FlexiPrintMode(val label: String, val note: String) {
    IN_PLACE("Print-in-Place", "Semua bagian dicetak sudah tersambung; tinggal ditekuk agar lepas"),
    MULTI_PART("Rakit (multi-part)", "Bagian dicetak terpisah di plat lalu dirakit dengan sendi snap"),
}

/** Garis potong visual di permukaan (alur dangkal, bukan sendi). */
enum class FlexiSurface(val label: String) {
    NONE("Tanpa"), SCALE("Sisik"), HEX("Heksagon"), VORONOI("Voronoi"), DIAMOND("Diamond"), WAVE("Gelombang"),
    FEATHER("Bulu"), LATITUDE("Lintang"), LONGITUDE("Meridian"), SPIRAL("Spiral"), GEOMETRIC("Geometris"),
    TRIANGLE("Segitiga"), PUZZLE("Puzzle"),
}

/** Arah memanjang ruas. */
enum class FlexiAxis(val label: String) { AUTO("Otomatis"), X("Sumbu X"), Y("Sumbu Y") }

private typealias L = FlexiLayout
private typealias J = FlexiJoint
private typealias M = FlexiMotion
private typealias C = FlexiCutShape
private typealias T = FlexiTile
private typealias S = FlexiSurface

/** Preset desain dari PRD §3: titik awal parameter yang tetap bisa diubah. */
enum class FlexiPreset(
    val category: FlexiCategory,
    val label: String,
    val layout: FlexiLayout,
    val joint: FlexiJoint,
    val motion: FlexiMotion,
    val segments: Int,
    val density: Int = 0,
    val cut: FlexiCutShape = C.STRAIGHT,
    val tile: FlexiTile = T.SQUARE,
    val surface: FlexiSurface = S.NONE,
    val distribution: FlexiDistribution = FlexiDistribution.EVEN,
    val retention: Double = 1.0,
) {
    // 3.1 Articulated toys
    DRAGON(FlexiCategory.TOYS, "Flexi Dragon", L.CHAIN, J.BALL, M.MULTI, 10, cut = C.CHEVRON, surface = S.SCALE, distribution = FlexiDistribution.TAPER),
    SNAKE(FlexiCategory.TOYS, "Flexi Snake", L.CHAIN, J.PIN, M.WAVE, 8),
    DINOSAUR(FlexiCategory.TOYS, "Dinosaurus", L.CHAIN, J.PIN, M.BEND, 7, cut = C.CHEVRON),
    LIZARD(FlexiCategory.TOYS, "Kadal", L.CHAIN, J.PIN, M.WAVE, 9, cut = C.CHEVRON, distribution = FlexiDistribution.TAPER),
    OCTOPUS(FlexiCategory.TOYS, "Gurita", L.RADIAL, J.HINGE, M.OPEN_CLOSE, 2, density = 8),
    AXOLOTL(FlexiCategory.TOYS, "Axolotl", L.CHAIN, J.PIN, M.WAVE, 7, cut = C.WAVE),
    SHARK(FlexiCategory.TOYS, "Hiu", L.CHAIN, J.BALL, M.MULTI, 6, cut = C.CHEVRON),
    FISH(FlexiCategory.TOYS, "Ikan", L.CHAIN, J.PIN, M.WAVE, 6, cut = C.ARC, surface = S.SCALE),
    CROCODILE(FlexiCategory.TOYS, "Buaya", L.CHAIN, J.PIN, M.BEND, 10, cut = C.ZIGZAG, distribution = FlexiDistribution.TAPER),
    INSECT(FlexiCategory.TOYS, "Serangga", L.CHAIN, J.BALL, M.MULTI, 5),
    TURTLE(FlexiCategory.TOYS, "Kura-kura", L.RADIAL, J.HINGE, M.OPEN_CLOSE, 1, density = 6, surface = S.HEX),
    CAT(FlexiCategory.TOYS, "Kucing", L.CHAIN, J.BALL, M.MULTI, 6),
    ROBOT(FlexiCategory.TOYS, "Robot", L.CHAIN, J.PIN, M.BEND, 5, cut = C.STEP),
    WORM(FlexiCategory.TOYS, "Cacing", L.CHAIN, J.SLIDE, M.WAVE, 12, cut = C.WAVE),
    CATERPILLAR(FlexiCategory.TOYS, "Ulat", L.CHAIN, J.PIN, M.WAVE, 12, cut = C.ARC),

    // 3.2 Spheres
    SPIRAL_SPHERE(FlexiCategory.SPHERE, "Spiral Sphere", L.SPIRAL, J.LIVING, M.EXPAND, 5, density = 1),
    GEOMETRIC_SPHERE(FlexiCategory.SPHERE, "Geometric Sphere", L.BANDS, J.RING, M.TWIST, 4, surface = S.GEOMETRIC),
    LATITUDE_SPHERE(FlexiCategory.SPHERE, "Latitude Sphere", L.BANDS, J.RING, M.TWIST, 5),
    PUZZLE_SPHERE(FlexiCategory.SPHERE, "Puzzle Sphere", L.BANDS, J.RING, M.TWIST, 4, surface = S.PUZZLE),
    RING_SPHERE(FlexiCategory.SPHERE, "Ring Sphere", L.RINGS, J.RING, M.ROTATE, 3),
    TRIANGLE_SPHERE(FlexiCategory.SPHERE, "Triangle Sphere", L.BANDS, J.RING, M.TWIST, 4, surface = S.TRIANGLE),
    FLEXI_BALL(FlexiCategory.SPHERE, "Flexi Ball", L.SPIRAL, J.LIVING, M.EXPAND, 6, density = 2),
    SLIDING_SPHERE(FlexiCategory.SPHERE, "Sliding Sphere", L.BANDS, J.RING, M.TWIST, 6, surface = S.LONGITUDE),
    ORBITAL_SPHERE(FlexiCategory.SPHERE, "Orbital Sphere", L.RINGS, J.RING, M.ROTATE, 4),
    SCALE_SPHERE(FlexiCategory.SPHERE, "Scale Sphere", L.BANDS, J.RING, M.TWIST, 4, surface = S.SCALE),
    RADIAL_SPHERE(FlexiCategory.SPHERE, "Radial Sphere", L.BANDS, J.RING, M.TWIST, 3, surface = S.LONGITUDE),
    MULTI_LAYER_SPHERE(FlexiCategory.SPHERE, "Multi-Layer Sphere", L.RINGS, J.SLIDE, M.EXPAND, 4),

    // 3.3 Flat / panels
    MICRO_GRID(FlexiCategory.PANEL, "Micro Grid", L.GRID, J.PIN, M.WAVE, 8, density = 5),
    HONEYCOMB(FlexiCategory.PANEL, "Honeycomb", L.GRID, J.PIN, M.WAVE, 6, density = 4, tile = T.HEX),
    CONCENTRIC(FlexiCategory.PANEL, "Concentric", L.RINGS, J.RING, M.ROTATE, 4),
    ZIGZAG_PANEL(FlexiCategory.PANEL, "Zigzag", L.CHAIN, J.HINGE, M.FOLD, 6),
    DIAMOND_PANEL(FlexiCategory.PANEL, "Diamond", L.GRID, J.PIN, M.WAVE, 6, density = 4, tile = T.DIAMOND),
    RADIAL_PANEL(FlexiCategory.PANEL, "Radial", L.RADIAL, J.HINGE, M.OPEN_CLOSE, 1, density = 8),
    SLIDING_PANEL(FlexiCategory.PANEL, "Sliding Panel", L.CHAIN, J.SLIDE, M.SLIDE, 4),
    ACCORDION_PANEL(FlexiCategory.PANEL, "Accordion", L.CHAIN, J.HINGE, M.FOLD, 8),
    ORIGAMI_PANEL(FlexiCategory.PANEL, "Origami Panel", L.GRID, J.LIVING, M.FOLD, 4, density = 3, tile = T.TRIANGLE),
    FLEXIBLE_MESH(FlexiCategory.PANEL, "Flexible Mesh", L.GRID, J.SLIDE, M.WAVE, 8, density = 5, tile = T.BRICK),
    SEGMENTED_DISC(FlexiCategory.PANEL, "Segmented Disc", L.RINGS, J.RING, M.ROTATE, 3, surface = S.LONGITUDE),
    INTERLOCKING_TILES(FlexiCategory.PANEL, "Interlocking Tiles", L.GRID, J.SNAP, M.WAVE, 5, density = 4),

    // 3.4 Organic / surface
    SCALE_SKIN(FlexiCategory.ORGANIC, "Scale Skin", L.CHAIN, J.PIN, M.WAVE, 10, cut = C.ARC, surface = S.SCALE),
    WAVE_CUT(FlexiCategory.ORGANIC, "Wave Cut", L.CHAIN, J.PIN, M.WAVE, 8, cut = C.WAVE, surface = S.WAVE),
    SNAKE_PATTERN(FlexiCategory.ORGANIC, "Snake Pattern", L.CHAIN, J.PIN, M.WAVE, 12, cut = C.ZIGZAG, surface = S.DIAMOND),
    VORONOI(FlexiCategory.ORGANIC, "Voronoi", L.GRID, J.PIN, M.WAVE, 6, density = 4, tile = T.VORONOI),
    FEATHER(FlexiCategory.ORGANIC, "Feather", L.CHAIN, J.LIVING, M.BEND, 10, cut = C.CHEVRON, surface = S.FEATHER),
    CELLULAR(FlexiCategory.ORGANIC, "Cellular", L.GRID, J.LIVING, M.WAVE, 7, density = 5, tile = T.HEX),
    ORGANIC_SPIRAL(FlexiCategory.ORGANIC, "Organic Spiral", L.SPIRAL, J.LIVING, M.EXPAND, 6, density = 1, surface = S.WAVE),
    FISH_SCALE(FlexiCategory.ORGANIC, "Fish Scale", L.CHAIN, J.BALL, M.MULTI, 8, cut = C.ARC, surface = S.SCALE),
    LEAF_SEGMENTS(FlexiCategory.ORGANIC, "Leaf Segments", L.RADIAL, J.LIVING, M.OPEN_CLOSE, 2, density = 6, surface = S.FEATHER),
    ORGANIC_MESH(FlexiCategory.ORGANIC, "Organic Mesh", L.GRID, J.LIVING, M.WAVE, 6, density = 5, tile = T.VORONOI),

    // 3.5 Mechanical
    GEAR_SEGMENTS(FlexiCategory.MECHANICAL, "Gear Segments", L.CHAIN, J.RATCHET, M.ROTATE, 6, cut = C.STEP),
    SLIDING_PANELS(FlexiCategory.MECHANICAL, "Sliding Panels", L.CHAIN, J.SLIDE, M.SLIDE, 5),
    MICRO_HINGES(FlexiCategory.MECHANICAL, "Micro Hinges", L.CHAIN, J.HINGE, M.FOLD, 10),
    INTERLOCKING_RINGS(FlexiCategory.MECHANICAL, "Interlocking Rings", L.RINGS, J.RING, M.ROTATE, 5),
    CHAIN_SURFACE(FlexiCategory.MECHANICAL, "Chain Surface", L.GRID, J.SLIDE, M.WAVE, 8, density = 6),
    IRIS(FlexiCategory.MECHANICAL, "Iris", L.RADIAL, J.HINGE, M.OPEN_CLOSE, 1, density = 8),
    BALL_JOINT(FlexiCategory.MECHANICAL, "Ball Joint", L.CHAIN, J.BALL, M.MULTI, 4),
    SOCKET_JOINT(FlexiCategory.MECHANICAL, "Socket Joint", L.CHAIN, J.BALL, M.MULTI, 3, retention = 1.3),
    RATCHET(FlexiCategory.MECHANICAL, "Ratchet", L.CHAIN, J.RATCHET, M.ROTATE, 4),
    SLIDING_RAIL(FlexiCategory.MECHANICAL, "Sliding Rail", L.CHAIN, J.SLIDE, M.SLIDE, 3),
    TELESCOPIC(FlexiCategory.MECHANICAL, "Telescopic", L.RINGS, J.SLIDE, M.EXPAND, 4),
    CAM(FlexiCategory.MECHANICAL, "Cam", L.RINGS, J.RING, M.ROTATE, 2),
    CAPTIVE_BEARING(FlexiCategory.MECHANICAL, "Captive Bearing", L.RINGS, J.RING, M.ROTATE, 3, retention = 1.3),
    MECHANICAL_LATTICE(FlexiCategory.MECHANICAL, "Mechanical Lattice", L.GRID, J.PIN, M.WAVE, 8, density = 5, tile = T.DIAMOND),
    FOLDING_MECHANISM(FlexiCategory.MECHANICAL, "Folding Mechanism", L.CHAIN, J.HINGE, M.FOLD, 4),

    // 3.6 Kinetic / experimental
    MOBIUS_SEGMENTS(FlexiCategory.KINETIC, "Möbius Segments", L.CHAIN, J.UNIVERSAL, M.MULTI, 12),
    SLIDING_PUZZLE(FlexiCategory.KINETIC, "Sliding Puzzle", L.GRID, J.SNAP, M.SLIDE, 4, density = 4),
    ACCORDION(FlexiCategory.KINETIC, "Accordion", L.CHAIN, J.HINGE, M.FOLD, 10),
    ORIGAMI_FOLD(FlexiCategory.KINETIC, "Origami Fold", L.GRID, J.LIVING, M.FOLD, 4, density = 3, tile = T.TRIANGLE),
    RADIAL_SPIRAL(FlexiCategory.KINETIC, "Radial Spiral", L.SPIRAL, J.LIVING, M.EXPAND, 4, density = 3),
    INTERLOCKING_TILES_K(FlexiCategory.KINETIC, "Interlocking Tiles", L.GRID, J.SNAP, M.WAVE, 5, density = 4, tile = T.HEX),
    ELASTIC_LATTICE(FlexiCategory.KINETIC, "Elastic Lattice", L.GRID, J.LIVING, M.EXPAND, 8, density = 5, tile = T.DIAMOND),
    WAVE_MESH(FlexiCategory.KINETIC, "Wave Mesh", L.GRID, J.PIN, M.WAVE, 10, density = 5, surface = S.WAVE),
    CIRCULAR_PETALS(FlexiCategory.KINETIC, "Circular Petals", L.RADIAL, J.HINGE, M.OPEN_CLOSE, 1, density = 10),
    NESTED_SHELL(FlexiCategory.KINETIC, "Nested Shell", L.RINGS, J.RING, M.ROTATE, 4),
    HINGED_CUBES(FlexiCategory.KINETIC, "Hinged Cubes", L.CHAIN, J.HINGE, M.FOLD, 4),
    SEGMENTED_DISC_K(FlexiCategory.KINETIC, "Segmented Disc", L.RINGS, J.RING, M.ROTATE, 3, surface = S.LONGITUDE),
    FLEXIBLE_ARMOR(FlexiCategory.KINETIC, "Flexible Armor", L.GRID, J.PIN, M.WAVE, 6, density = 4, tile = T.BRICK, surface = S.SCALE),
    SLIDING_SCALE(FlexiCategory.KINETIC, "Sliding Scale", L.CHAIN, J.SLIDE, M.SLIDE, 8, cut = C.ARC, surface = S.SCALE),
    MECHANICAL_FLOWER(FlexiCategory.KINETIC, "Mechanical Flower", L.RADIAL, J.HINGE, M.OPEN_CLOSE, 2, density = 6),
    KINETIC_SCULPTURE(FlexiCategory.KINETIC, "Kinetic Sculpture", L.BANDS, J.RING, M.TWIST, 6, surface = S.SPIRAL),
    ;

    companion object {
        fun of(c: FlexiCategory) = entries.filter { it.category == c }
    }
}

/** Sendi yang bisa dibuat untuk tiap tata letak. */
val FlexiLayout.joints: List<FlexiJoint>
    get() = when (this) {
        FlexiLayout.CHAIN -> listOf(J.PIN, J.BALL, J.HINGE, J.SLIDE, J.RATCHET, J.UNIVERSAL, J.LIVING, J.SNAP)
        FlexiLayout.GRID -> listOf(J.PIN, J.SLIDE, J.LIVING, J.SNAP)
        FlexiLayout.RADIAL -> listOf(J.HINGE, J.LIVING, J.SNAP)
        FlexiLayout.RINGS -> listOf(J.RING, J.SLIDE)
        FlexiLayout.BANDS -> listOf(J.RING)
        FlexiLayout.SPIRAL -> listOf(J.LIVING)
    }

/** Gerak yang masuk akal untuk kombinasi tata letak & sendi (urutan pertama = bawaan). */
fun FlexiLayout.motions(j: FlexiJoint): List<FlexiMotion> = when (this) {
    FlexiLayout.CHAIN -> when (j) {
        J.BALL, J.UNIVERSAL -> listOf(M.MULTI, M.BEND, M.WAVE)
        J.HINGE -> listOf(M.FOLD, M.WAVE)
        J.SLIDE -> listOf(M.SLIDE, M.BEND, M.WAVE)
        J.RATCHET -> listOf(M.ROTATE, M.BEND)
        J.LIVING -> listOf(M.FOLD, M.BEND, M.WAVE)
        else -> listOf(M.BEND, M.WAVE)
    }
    FlexiLayout.GRID -> if (j == J.SNAP) listOf(M.WAVE, M.SLIDE) else if (j == J.LIVING) listOf(M.WAVE, M.FOLD, M.EXPAND) else listOf(M.WAVE, M.EXPAND)
    FlexiLayout.RADIAL -> listOf(M.OPEN_CLOSE)
    FlexiLayout.RINGS -> if (j == J.SLIDE) listOf(M.EXPAND) else listOf(M.ROTATE)
    FlexiLayout.BANDS -> listOf(M.TWIST)
    FlexiLayout.SPIRAL -> listOf(M.EXPAND)
}

/** Rentang "jumlah" per tata letak: ruas / kolom / tingkat kelopak / cincin / pita / putaran spiral. */
fun FlexiLayout.segmentRange(): IntRange = when (this) {
    FlexiLayout.CHAIN -> 2..24
    FlexiLayout.GRID -> 2..16
    FlexiLayout.RADIAL -> 1..4
    FlexiLayout.RINGS -> 2..8
    FlexiLayout.BANDS -> 2..10
    FlexiLayout.SPIRAL -> 2..12
}

fun FlexiLayout.segmentLabel(): String = when (this) {
    FlexiLayout.CHAIN -> "Jumlah ruas"
    FlexiLayout.GRID -> "Kolom ubin"
    FlexiLayout.RADIAL -> "Ruas kelopak"
    FlexiLayout.RINGS -> "Jumlah cincin"
    FlexiLayout.BANDS -> "Jumlah pita"
    FlexiLayout.SPIRAL -> "Putaran spiral"
}

/** Rentang kerapatan kedua: baris ubin / jumlah kelopak / lengan spiral; null bila tidak dipakai. */
fun FlexiLayout.densityRange(): IntRange? = when (this) {
    FlexiLayout.GRID -> 1..12
    FlexiLayout.RADIAL -> 3..16
    FlexiLayout.SPIRAL -> 1..3
    else -> null
}

fun FlexiLayout.densityLabel(): String = when (this) {
    FlexiLayout.GRID -> "Baris ubin"
    FlexiLayout.RADIAL -> "Jumlah kelopak"
    FlexiLayout.SPIRAL -> "Lengan spiral"
    else -> ""
}

/** Mode rakit hanya untuk bagian yang terpisah di bidang datar (bukan pita/cincin/spiral/living hinge). */
fun FlexiOptions.multiPartPossible(): Boolean =
    layout in setOf(FlexiLayout.CHAIN, FlexiLayout.GRID, FlexiLayout.RADIAL) && joint != J.LIVING

/**
 * Flexi / articulated generator (PRD "Articulated 3D Model Generator"). Model dibagi menurut [layout] dan
 * disambung dengan [joint] yang dicetak sekaligus (print-in-place) atau dirakit ([printMode]).
 *
 * Celah dibedakan (PRD §5): [visualGap] = lebar garis potong yang terlihat, [clearance] = celah mekanis per sisi
 * di sendi, [retention] = seberapa dalam geometri penahan (kerucut/bibir) mengunci bagian agar tidak lepas.
 */
data class FlexiOptions(
    val enabled: Boolean = false,
    val preset: FlexiPreset = FlexiPreset.SNAKE,
    val layout: FlexiLayout = FlexiLayout.CHAIN,
    val cut: FlexiCutShape = FlexiCutShape.STRAIGHT,
    val tile: FlexiTile = FlexiTile.SQUARE,
    val joint: FlexiJoint = FlexiJoint.PIN,
    val motion: FlexiMotion = FlexiMotion.WAVE,
    val segments: Int = 6,
    val density: Int = 4,
    val distribution: FlexiDistribution = FlexiDistribution.EVEN,
    val axis: FlexiAxis = FlexiAxis.AUTO,
    val clearance: Double = 0.30,
    val visualGap: Double = 0.30,
    val retention: Double = 1.0,
    val flexAngle: Double = 40.0,
    val tiltAngle: Double = 20.0,
    val travel: Double = 3.0,
    val printMode: FlexiPrintMode = FlexiPrintMode.IN_PLACE,
    val surface: FlexiSurface = FlexiSurface.NONE,
    val surfaceDepth: Double = 0.6,
    /** Kupon kalibrasi: tiap sendi memakai celah berbeda (0,20 → naik 0,05 mm). */
    val calibration: Boolean = false,
) {
    /** Nilai yang konsisten: sendi & gerak cocok dengan tata letak, angka dalam rentang. */
    fun normalized(): FlexiOptions {
        val j = joint.takeIf { it in layout.joints } ?: layout.joints.first()
        val ms = layout.motions(j)
        return copy(
            joint = j,
            motion = motion.takeIf { it in ms } ?: ms.first(),
            segments = segments.coerceIn(layout.segmentRange()),
            density = layout.densityRange()?.let { density.coerceIn(it) } ?: density.coerceIn(1, 16),
            clearance = clearance.coerceIn(CLEARANCE_RANGE),
            visualGap = visualGap.coerceIn(VISUAL_RANGE),
            retention = retention.coerceIn(RETENTION_RANGE),
            flexAngle = flexAngle.coerceIn(ANGLE_RANGE),
            tiltAngle = tiltAngle.coerceIn(TILT_RANGE),
            travel = travel.coerceIn(TRAVEL_RANGE),
            surfaceDepth = surfaceDepth.coerceIn(DEPTH_RANGE),
            printMode = if (multiPartPossible()) printMode else FlexiPrintMode.IN_PLACE,
        )
    }

    /** Terapkan preset: tata letak, sendi, gerak, jumlah & pola; celah = nilai awal tabel PRD untuk sendinya. */
    fun withPreset(p: FlexiPreset): FlexiOptions = copy(
        preset = p,
        layout = p.layout,
        joint = p.joint,
        motion = p.motion,
        segments = p.segments,
        density = if (p.density > 0) p.density else density,
        cut = p.cut,
        tile = p.tile,
        surface = p.surface,
        distribution = p.distribution,
        clearance = p.joint.clearance,
        retention = p.retention,
        calibration = false,
    ).normalized()

    companion object {
        val CLEARANCE_RANGE = 0.10..0.60
        val VISUAL_RANGE = 0.20..1.00
        val RETENTION_RANGE = 0.4..2.0
        val ANGLE_RANGE = 10.0..90.0
        val TILT_RANGE = 0.0..40.0
        val TRAVEL_RANGE = 1.0..10.0
        val DEPTH_RANGE = 0.3..1.5
    }
}

/** Kondisi cetak untuk validasi sendi (lebar garis, tinggi layer, material, support). */
data class FlexiContext(
    val lineWidth: Double = 0.45,
    val layerHeight: Double = 0.2,
    val nozzle: Double = 0.4,
    val material: FilamentCategory? = null,
    val supports: Boolean = false,
    val buildX: Double = K2Pro.BUILD_X.toDouble(),
    val buildY: Double = K2Pro.BUILD_Y.toDouble(),
)

/** Satu hasil pemeriksaan validasi (PRD §10). */
data class FlexiCheck(val level: Level, val title: String, val detail: String) {
    enum class Level { OK, WARN, FAIL }
}

/** Simpan/baca [FlexiOptions] sebagai JSON (riwayat cetak, sesi, versi parameter). Kompatibel dengan data 2.3.x. */
object FlexiCodec {
    fun encode(f: FlexiOptions): org.json.JSONObject = org.json.JSONObject()
        .put("enabled", f.enabled).put("preset", f.preset.name).put("layout", f.layout.name).put("cut", f.cut.name)
        .put("tile", f.tile.name).put("joint", f.joint.name).put("motion", f.motion.name)
        .put("segments", f.segments).put("density", f.density).put("distribution", f.distribution.name).put("axis", f.axis.name)
        .put("clearance", f.clearance).put("visualGap", f.visualGap).put("retention", f.retention)
        .put("flexAngle", f.flexAngle).put("tiltAngle", f.tiltAngle).put("travel", f.travel)
        .put("printMode", f.printMode.name).put("surface", f.surface.name).put("surfaceDepth", f.surfaceDepth)
        .put("calibration", f.calibration)

    fun decode(j: org.json.JSONObject?): FlexiOptions {
        if (j == null) return FlexiOptions()
        val d = FlexiOptions()
        fun num(key: String, def: Double) = j.optDouble(key, def).takeIf { it.isFinite() } ?: def
        val layout = enumOf(j.optString("layout"), FlexiLayout.CHAIN)
        return FlexiOptions(
            enabled = j.optBoolean("enabled", false),
            preset = enumOf(j.optString("preset"), d.preset),
            layout = layout,
            // 2.3.x menyimpan bentuk potong sebagai "pattern" (STRAIGHT/CHEVRON).
            cut = enumOf(j.optString("cut").ifEmpty { j.optString("pattern") }, d.cut),
            tile = enumOf(j.optString("tile"), d.tile),
            joint = enumOf(j.optString("joint"), FlexiJoint.PIN),
            motion = enumOf(j.optString("motion"), FlexiMotion.BEND),
            segments = j.optInt("segments", d.segments),
            density = j.optInt("density", d.density),
            distribution = enumOf(j.optString("distribution"), d.distribution),
            axis = enumOf(j.optString("axis"), d.axis),
            clearance = num("clearance", 0.35),
            visualGap = num("visualGap", d.visualGap),
            retention = num("retention", d.retention),
            flexAngle = num("flexAngle", d.flexAngle),
            tiltAngle = num("tiltAngle", d.tiltAngle),
            travel = num("travel", d.travel),
            printMode = enumOf(j.optString("printMode"), d.printMode),
            surface = enumOf(j.optString("surface"), d.surface),
            surfaceDepth = num("surfaceDepth", d.surfaceDepth),
            calibration = j.optBoolean("calibration", false),
        ).normalized()
    }

    private inline fun <reified E : Enum<E>> enumOf(name: String?, def: E): E =
        if (name.isNullOrEmpty()) def else runCatching { enumValueOf<E>(name) }.getOrDefault(def)
}
