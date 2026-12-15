package com.filatune.k2.ui.settings

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.filatune.k2.backend.data.TempPrefs
import com.filatune.k2.backend.model.TempOverride

/**
 * Suhu kustom pengguna per filamen, dibagi layar detail filamen dan slicer.
 * Nilai dibaca Compose sebagai state, jadi perubahan di satu layar langsung terlihat di layar lain.
 */
object UserTemps {
    private var owner: Context? = null
    private var prefs: TempPrefs? = null
    private val map = mutableStateMapOf<String, TempOverride>()

    /** Dipanggil saat aplikasi mulai; aplikasi baru (mis. setelah proses dibuat ulang) memuat ulang data. */
    fun attach(context: Context) {
        val app = context.applicationContext
        if (owner === app) return
        owner = app
        val p = TempPrefs(app)
        prefs = p
        map.clear()
        map.putAll(p.all())
    }

    fun of(filamentId: String): TempOverride = map[filamentId] ?: TempOverride.NONE

    fun set(filamentId: String, o: TempOverride) {
        if (o.isEmpty) map.remove(filamentId) else map[filamentId] = o
        prefs?.save(filamentId, o)
    }
}
