package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.CalibrationValues
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.model.TempOverride

/**
 * Semua pilihan pengguna yang menentukan G-code selain model itu sendiri: profil (filamen, nozzle,
 * mode, suhu kustom), support, brim, isian, permukaan, penyesuaian, skala, dan orientasi.
 * Dipakai untuk menandai hasil slice yang usang dan disimpan utuh di riwayat cetak agar bisa
 * diterapkan kembali.
 */
data class SliceParams(
    val filamentId: String,
    val nozzle: Double,
    val option: ResultOption,
    val temps: TempOverride = TempOverride.NONE,
    val support: SupportOptions = SupportOptions(),
    val brim: BrimMode = BrimMode.AUTO,
    val infill: InfillPattern? = null,
    val infillPercent: Int? = null,
    val surface: SurfaceOptions = SurfaceOptions(),
    val tune: TuneOptions = TuneOptions(),
    val scalePercent: Double = 100.0,
    val orientation: Orientation = Orientation.NONE,
    /** Hasil kalibrasi yang diterapkan untuk filamen ini (flow, PA, retraksi, MVS, batas kecepatan dinding). */
    val calibration: CalibrationValues = CalibrationValues.NONE,
    /**
     * Multi-warna: slot CFS ("1A".."4D") untuk setiap warna model (urutan palet model). Kosong = cetak satu warna.
     * Warna yang dipetakan ke slot sama dicetak dengan filamen yang sama.
     */
    val colorSlots: List<String> = emptyList(),
    /**
     * Warna filamen pilihan untuk cetak satu warna ("#RRGGBB", null = bebas): warna model di pratinjau dan slot CFS
     * yang diutamakan saat sumber "Otomatis". Tidak mengubah G-code, jadi bukan bagian kunci slice.
     */
    val filamentColor: String? = null,
    /** Letak di plat (geser X/Y) dan jumlah salinan model. */
    val plate: PlateLayout = PlateLayout(),
    /** Potong jadi ruas bersendi (flexi / articulated). */
    val flexi: FlexiOptions = FlexiOptions(),
    /** Hemat filamen: garis purge awal & pembersihan ganti warna. */
    val purge: PurgeOptions = PurgeOptions(),
    /** Support lukis (Edit support), koordinat mesh asli. */
    val supportMarks: List<SupportMark> = emptyList(),
)
