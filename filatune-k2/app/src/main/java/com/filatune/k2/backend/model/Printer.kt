package com.filatune.k2.backend.model

/**
 * Batas fisik printer yang menjadi pagar semua perhitungan profil.
 * Sumber: halaman produk K2 Pro (store.creality.com) dan wiki Creality K2 Pro.
 */
object K2Pro {
    const val NAME = "K2 Pro"
    const val BUILD_X = 300
    const val BUILD_Y = 300
    const val BUILD_Z = 300
    const val MAX_NOZZLE_TEMP = 300
    const val MAX_BED_TEMP = 110
    const val MAX_CHAMBER_TEMP = 60

    /** 0 < T ≤ 40 °C hanya kipas chamber; 40 < T ≤ 60 °C pemanas aktif (wiki K2 Pro chamber temp). */
    const val CHAMBER_FAN_ONLY_MAX = 40
    const val MAX_SPEED = 600
    const val MAX_ACCEL = 20_000

    /**
     * Nilai gerak bawaan firmware K2 Pro (printer.cfg F012 di k2_series_klipper): perlambatan sama dengan akselerasi
     * dan kecepatan belok pojok 10 mm/s. Dipasang lagi di akhir cetak setelah slicer mengubahnya.
     */
    const val FIRMWARE_ACCEL_TO_DECEL = 20_000
    const val FIRMWARE_CORNER_VELOCITY = 10
    /** Batas kecepatan belok pojok yang bisa dipilih (mm/s). */
    val CORNER_RANGE = 1..20

    /** Laju alir hotend seri K2 (diuji Creality dengan ABS 280 °C). */
    const val HOTEND_MAX_FLOW = 40.0
    const val MIN_LAYER = 0.05
    const val FILAMENT_DIAMETER = 1.75

    /** Rentang spool yang diterima CFS 2 (wiki CFS 2). */
    const val CFS_SPOOL_DIAMETER = "197–202 mm"
    const val CFS_SPOOL_WIDTH = "50–68 mm"

    val nozzles = listOf(0.2, 0.4, 0.6, 0.8)
    const val DEFAULT_NOZZLE = 0.4

    data class Spec(val group: String, val label: String, val value: String)

    val specs = listOf(
        Spec("Umum", "Teknologi", "FDM / FFF, CoreXY"),
        Spec("Umum", "Volume cetak", "$BUILD_X × $BUILD_Y × $BUILD_Z mm"),
        Spec("Umum", "Diameter filamen", "1.75 mm"),
        Spec("Umum", "Slicer", "Creality Print 6.0 ke atas (berbasis Orca/Bambu)"),
        Spec("Suhu", "Nozzle maksimum", "$MAX_NOZZLE_TEMP °C"),
        Spec("Suhu", "Bed maksimum", "$MAX_BED_TEMP °C"),
        Spec("Suhu", "Chamber aktif maksimum", "$MAX_CHAMBER_TEMP °C (pemanas aktif di atas $CHAMBER_FAN_ONLY_MAX °C)"),
        Spec("Gerak", "Kecepatan maksimum", "$MAX_SPEED mm/s (tipikal 300 mm/s)"),
        Spec("Gerak", "Akselerasi maksimum", "20.000 mm/s²"),
        Spec("Gerak", "Tinggi layer", "0.05–0.3 mm (nozzle 0.4)"),
        Spec("Gerak", "Akurasi", "100 ± 0.1 mm"),
        Spec("Ekstrusi", "Ekstruder", "Direct drive dual-gear, motor step-servo"),
        Spec("Ekstrusi", "Nozzle bawaan", "0.4 mm (tersedia 0.2 / 0.6 / 0.8 sebagai aksesori)"),
        Spec("Ekstrusi", "Laju alir hotend seri K2", "hingga 40 mm³/s (ABS @280 °C)"),
        Spec("Ekstrusi", "Daya hotend", "70 W"),
        Spec("Plat", "Permukaan", "Plat fleksibel PEI"),
        Spec("Plat", "Leveling", "Otomatis penuh (sensor strain gauge)"),
        Spec("Pendinginan", "Kipas", "Kipas part + 1 kipas bantu (auxiliary) + kipas chamber"),
        Spec("Pendinginan", "Filter udara", "1 filter udara"),
        Spec("Cerdas", "Kamera", "Kamera nozzle AI (kalibrasi aliran otomatis) + kamera chamber 720P"),
        Spec("Cerdas", "RFID", "Pembaca RFID filamen"),
        Spec("Multi-warna", "CFS", "Hingga 4 unit CFS (16 warna)"),
        Spec("Konektivitas", "Koneksi", "Wi-Fi 2.4 GHz, Ethernet RJ45, USB, port 485"),
        Spec("Konektivitas", "Penyimpanan", "eMMC 32 GB"),
        Spec("Listrik", "Daya nominal", "1300 W"),
        Spec("Fisik", "Berat", "± 23.7 kg"),
    )
}

/** Diameter nozzle dalam format tampilan yang konsisten, mis. "0.4". */
fun nozzleLabel(d: Double): String = "%.1f".format(java.util.Locale.US, d)
