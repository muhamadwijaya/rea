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

    var cfsSlot: Int?
        get() = sp.getInt("cfsSlot", -1).takeIf { it in 0..3 }
        set(value) = sp.edit().putInt("cfsSlot", value ?: -1).apply()
}
