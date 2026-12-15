package com.filatune.k2.backend.model

/**
 * Pola infill dengan nama persis seperti di Creality Print / Orca Slicer.
 * [sparse] = tersedia untuk Sparse infill pattern; [surface] = tersedia untuk pola permukaan atas/bawah.
 * Rating 1–5 hanya perbandingan relatif antarpola.
 */
enum class InfillPattern(
    val label: String,
    val strength: Int,
    val speed: Int,
    val sparse: Boolean,
    val surface: Boolean,
    val summary: String,
) {
    GRID(
        "Grid", 3, 4, true, false,
        "Garis dua arah yang saling bersilang di layer yang sama. Cepat dan cukup kuat untuk part harian. Nozzle melintasi garisnya sendiri, " +
            "jadi kurang cocok untuk PETG/TPU yang mudah terseret.",
    ),
    GYROID(
        "Gyroid", 4, 3, true, false,
        "Gelombang 3D yang bergeser setiap layer. Kekuatannya merata ke segala arah dan garisnya tidak bersilang dalam satu layer. " +
            "Pilihan utama untuk part fungsional, PETG, TPU, dan model transparan.",
    ),
    CUBIC(
        "Cubic", 4, 3, true, false,
        "Kubus miring 3D: tiga set garis bergeser setiap layer membentuk sel kubus. Kuat ke segala arah dan lebih cepat daripada Gyroid.",
    ),
    ADAPTIVE_CUBIC(
        "Adaptive Cubic", 3, 4, true, false,
        "Seperti Cubic, tetapi sel di tengah model dibuat makin besar dan rapat di dekat dinding/atap. Hemat filamen dan waktu untuk model besar.",
    ),
    SUPPORT_CUBIC(
        "Support Cubic", 2, 5, true, false,
        "Infill hanya dirapatkan di bawah permukaan atas sebagai penopang atap; bagian lain sangat renggang. Untuk model display, bukan part beban.",
    ),
    LIGHTNING(
        "Lightning", 1, 5, true, false,
        "Cabang seperti petir yang hanya menopang permukaan atas. Paling hemat dan tercepat, tetapi hampir tidak menambah kekuatan.",
    ),
    HONEYCOMB(
        "Honeycomb", 4, 2, true, false,
        "Sarang lebah heksagonal. Kaku dan tahan tekan, tetapi lambat karena banyak sudut dan perubahan arah.",
    ),
    HONEYCOMB_3D(
        "3D Honeycomb", 4, 2, true, false,
        "Sel oktahedron terpotong 3D: bentuk sel berubah setiap layer. Kuat dan sedikit lentur; baik untuk part yang menerima benturan.",
    ),
    TRIANGLES(
        "Triangles", 4, 3, true, false,
        "Tiga arah garis bersilang di satu titik membentuk segitiga. Sangat kaku terhadap gaya samping dalam bidang XY.",
    ),
    TRI_HEXAGON(
        "Tri-hexagon", 4, 3, true, false,
        "Tiga arah garis yang digeser sehingga membentuk segitiga dan segi enam. Kuat dan tidak semua garis bertemu di satu titik.",
    ),
    RECTILINEAR(
        "Rectilinear", 2, 5, true, true,
        "Garis sejajar yang bersambung zig-zag dan berganti arah 90° setiap layer. Sangat cepat dan hemat; kekuatannya sedang.",
    ),
    ALIGNED_RECTILINEAR(
        "Aligned Rectilinear", 2, 5, true, true,
        "Seperti Rectilinear tetapi arah garisnya sama di setiap layer. Cepat; kuat di satu arah saja.",
    ),
    LINE(
        "Line", 2, 5, true, false,
        "Garis sejajar terpisah (tidak tersambung) yang berganti arah setiap layer. Cepat tetapi paling lemah di antara pola garis.",
    ),
    CROSS_HATCH(
        "Cross Hatch", 3, 4, true, false,
        "Garis berganti arah secara bertahap lewat transisi zig-zag sehingga tidak bersilang dalam satu layer. Kuat, stabil, dan minim getaran.",
    ),
    CONCENTRIC(
        "Concentric", 2, 3, true, true,
        "Mengikuti bentuk dinding ke arah dalam. Cocok untuk TPU lentur, model bening, dan permukaan atas bulat.",
    ),
    HILBERT(
        "Hilbert Curve", 2, 2, true, true,
        "Kurva berliku yang mengisi bidang tanpa terputus. Tekstur dekoratif di permukaan atas/bawah; lambat.",
    ),
    ARCHIMEDEAN(
        "Archimedean Chords", 2, 3, true, true,
        "Spiral dari tengah ke luar. Untuk tekstur dekoratif permukaan atas atau alas bulat.",
    ),
    OCTAGRAM(
        "Octagram Spiral", 2, 2, true, true,
        "Spiral berbentuk bintang delapan sudut. Tekstur dekoratif; banyak perubahan arah sehingga lambat.",
    ),
    MONOTONIC(
        "Monotonic", 4, 3, false, true,
        "Garis padat sejajar yang selalu dicetak berurutan ke satu arah. Pantulan cahaya seragam sehingga permukaan atas/bawah tampak rata dan rapi.",
    ),
    MONOTONIC_LINE(
        "Monotonic line", 4, 3, false, true,
        "Monotonic dengan garis yang disambung. Permukaan atas rata seperti Monotonic dengan lebih sedikit start-stop.",
    ),
    ;

    companion object {
        val sparsePatterns = entries.filter { it.sparse }
        val surfacePatterns = entries.filter { it.surface }
    }
}
