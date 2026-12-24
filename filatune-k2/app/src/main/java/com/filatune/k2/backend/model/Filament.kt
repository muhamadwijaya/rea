package com.filatune.k2.backend.model

enum class FilamentCategory(val label: String, val short: String) {
    PLA("PLA & turunannya", "PLA"),
    PETG("PETG / PET / PCTG", "PETG"),
    STYRENIC("ABS / ASA / HIPS", "ABS/ASA"),
    PC("PC & campuran PC", "PC"),
    NYLON("Nylon (PA)", "Nylon"),
    COMPOSITE("Komposit serat CF / GF", "CF/GF"),
    FLEXIBLE("Fleksibel (TPU)", "TPU"),
    SUPPORT("Support & larut air", "Support"),
    SPECIAL("Khusus (PP, PVB, LW-PLA)", "Khusus"),
    HIGH_PERF("Super-engineering", "PEEK dll."),
}

/** Asal nilai dasar filamen: penting agar pengguna tahu mana angka resmi dan mana rekomendasi. */
enum class DataSource(val label: String, val detail: String) {
    OFFICIAL(
        "Resmi Creality",
        "Nilai dasar dari tabel parameter filamen resmi Creality untuk seri K2 (K2 Plus), diterapkan dalam batas K2 Pro.",
    ),
    GENERIC(
        "Rekomendasi umum",
        "Bukan nilai resmi Creality: rentang umum dari lembar data produsen dan praktik cetak. Kalibrasi sebelum produksi.",
    ),
}

enum class SupportStatus(val label: String) {
    SUPPORTED("Didukung"),
    LIMITED("Terbatas"),
    NOT_SUPPORTED("Tidak didukung"),
}

/** Kompatibilitas pemberian filamen lewat CFS 2 menurut tabel Creality (kolom K2 Pro). */
enum class CfsSupport(val label: String) {
    YES("CFS: Ya"),
    DRY_FIRST("CFS: Ya, wajib kering"),
    PENDING("CFS: parameter belum dirilis"),
    NO("CFS: Tidak"),
    NOT_LISTED("CFS: tidak tercantum"),
}

/** Seberapa banyak material mengandalkan kipas part; menentukan cara opsi hasil mengubah kipas & chamber. */
enum class Cooling { HIGH, MEDIUM, LOW }

enum class Abrasive(val label: String) {
    NONE("Tidak abrasif"),
    MILD("Sedikit abrasif"),
    HIGH("Abrasif: wajib nozzle keras"),
}

data class Drying(
    val tempMin: Int,
    val tempMax: Int,
    val hoursMin: Int,
    val hoursMax: Int,
    val mandatory: Boolean,
    val note: String = "",
) {
    val tempLabel get() = if (tempMin == tempMax) "$tempMin °C" else "$tempMin–$tempMax °C"
    val hoursLabel get() = if (hoursMin == hoursMax) "$hoursMin jam" else "$hoursMin–$hoursMax jam"
}

/**
 * Nilai dasar untuk nozzle 0.4 mm. Untuk filamen resmi, urutan kolom sama persis dengan tabel Creality:
 * hotend | bed | chamber | PA | MVS | flow | kipas min/maks | waktu layer min/maks | ambang overhang |
 * kipas overhang | kipas bantu | panjang retraksi | kecepatan retraksi.
 */
data class BaseParams(
    val nozzleTemp: Int,
    val bedTemp: Int,
    val chamberTemp: Int,
    val pressureAdvance: Double,
    val maxVolumetricSpeed: Double,
    val flowRatio: Double,
    val fanMin: Int,
    val fanMax: Int,
    /** Kipas pada [fanMin] bila waktu layer lebih lama dari nilai ini (detik). */
    val fanMinLayerTime: Int,
    /** Kipas pada [fanMax] bila waktu layer lebih singkat dari nilai ini; juga batas perlambatan layer (detik). */
    val slowDownLayerTime: Int,
    val overhangThreshold: Int,
    val overhangFan: Int,
    val auxFan: Int,
    val retractLength: Double,
    val retractSpeed: Int,
) {
    companion object {
        /** Mengurai satu baris tabel Creality persis seperti tertulis, mis. "220|50|35|0.04|23|0.95|100/100|100/4|50|100|80|0.8|40". */
        fun parse(row: String): BaseParams {
            val c = row.split('|').map(String::trim)
            require(c.size == 13) { "Baris parameter harus 13 kolom: $row" }
            val (fanMin, fanMax) = c[6].split('/').map(String::toInt)
            val (ltMin, ltMax) = c[7].split('/').map(String::toInt)
            return BaseParams(
                nozzleTemp = c[0].toInt(),
                bedTemp = c[1].toInt(),
                chamberTemp = c[2].toInt(),
                pressureAdvance = c[3].toDouble(),
                maxVolumetricSpeed = c[4].toDouble(),
                flowRatio = c[5].toDouble(),
                fanMin = fanMin,
                fanMax = fanMax,
                fanMinLayerTime = ltMin,
                slowDownLayerTime = ltMax,
                overhangThreshold = c[8].toInt(),
                overhangFan = c[9].toInt(),
                auxFan = c[10].toInt(),
                retractLength = c[11].toDouble(),
                retractSpeed = c[12].toInt(),
            )
        }
    }
}

/** Karakter material yang dipakai bersama oleh satu keluarga filamen. */
data class Traits(
    val category: FilamentCategory,
    val polymer: String,
    val nozzleRange: IntRange,
    val bedRange: IntRange,
    val chamberRange: IntRange,
    val cooling: Cooling,
    val drying: Drying,
    val cfs: CfsSupport,
    val plate: String,
    val enclosure: String,
    val supportPairing: String,
    val strength: Int,
    val heatResistance: Int,
    val easeOfPrint: Int,
    val heatNote: String,
    val uses: String,
    val abrasive: Abrasive = Abrasive.NONE,
    val flexible: Boolean = false,
    val minNozzle: Double = 0.2,
    val preferredNozzle: Double? = null,
    /** Batas kecepatan material (mm/s) di luar batas MVS, mis. ±100 mm/s untuk CF teknik. */
    val speedCap: Int? = null,
    val brimMm: Int = 0,
    val zHop: Double = 0.4,
    val elephantFoot: Double = 0.1,
    val vaseFriendly: Boolean = true,
    val density: Double = 1.24,
    val tips: List<String> = emptyList(),
)

data class Filament(
    val id: String,
    val name: String,
    val brand: String,
    val source: DataSource,
    val status: SupportStatus,
    val traits: Traits,
    val base: BaseParams?,
    val cfsOverride: CfsSupport? = null,
    val statusNote: String = "",
    val extraTips: List<String> = emptyList(),
) {
    val category get() = traits.category
    val cfs get() = cfsOverride ?: traits.cfs
    val tips get() = extraTips + traits.tips
    val printable get() = status != SupportStatus.NOT_SUPPORTED && base != null
}
