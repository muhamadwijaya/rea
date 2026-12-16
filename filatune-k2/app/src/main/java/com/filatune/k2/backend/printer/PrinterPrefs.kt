package com.filatune.k2.backend.printer

import android.content.Context

/** Menyimpan alamat dan mode printer terakhir di perangkat (tidak dikirim ke mana pun). */
class PrinterPrefs(context: Context) {
    private val sp = context.getSharedPreferences("printer", Context.MODE_PRIVATE)

    var host: String
        get() = sp.getString("host", "").orEmpty()
        set(value) = sp.edit().putString("host", value.trim()).apply()

    /** Null = deteksi otomatis. */
    var protocol: PrinterProtocol?
        get() = sp.getString("protocol", null)?.let { n -> PrinterProtocol.entries.firstOrNull { it.name == n } }
        set(value) = sp.edit().putString("protocol", value?.name).apply()

    /** Asal filamen saat mulai cetak: otomatis (CFS bila terdeteksi), spool holder, atau slot tertentu. */
    var source: FilamentSource
        get() = FilamentSource.decode(sp.getString("source", null))
        set(value) = sp.edit().putString("source", value.encode()).remove("cfsSlot").apply()

    /**
     * Sambung otomatis ke [host] saat aplikasi dibuka (benar setelah pengguna menekan Hubungkan,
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
