package com.filatune.k2.backend.printer

import android.content.Context

/**
 * Pengaturan satu printer di perangkat (tidak dikirim ke mana pun): sumber filamen, sambung otomatis, dan kamera.
 * Nama, alamat, dan mode printer dimiliki [PrinterStore].
 */
class PrinterPrefs(context: Context, file: String = "printer") {
    private val sp = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    /** Asal filamen saat mulai cetak: otomatis (CFS bila terdeteksi), spool holder, atau slot tertentu. */
    var source: FilamentSource
        get() = FilamentSource.decode(sp.getString("source", null))
        set(value) = sp.edit().putString("source", value.encode()).remove("cfsSlot").apply()

    /**
     * Sambung otomatis ke printer ini saat aplikasi dibuka (benar setelah pengguna menekan Hubungkan,
     * salah setelah menekan Putuskan).
     */
    var autoConnect: Boolean
        get() = sp.getBoolean("autoConnect", true)
        set(value) = sp.edit().putBoolean("autoConnect", value).apply()

    /** Mode kamera terakhir yang berhasil (lihat CameraMode); null = coba otomatis. */
    var cameraMode: String?
        get() = sp.getString("cameraMode", null)
        set(value) = sp.edit().putString("cameraMode", value).apply()

    /** Kamera menyala sendiri saat printer tersambung. */
    var cameraAuto: Boolean
        get() = sp.getBoolean("cameraAuto", true)
        set(value) = sp.edit().putBoolean("cameraAuto", value).apply()

    /** Mode kompatibilitas video WebRTC: null = otomatis (dideteksi), true = selalu, false = tidak. */
    var cameraCompat: Boolean?
        get() = if (sp.contains("cameraCompat")) sp.getBoolean("cameraCompat", false) else null
        set(value) = sp.edit().apply { if (value == null) remove("cameraCompat") else putBoolean("cameraCompat", value) }.apply()
}
