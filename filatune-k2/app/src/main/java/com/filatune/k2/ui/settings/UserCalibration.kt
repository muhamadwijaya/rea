package com.filatune.k2.ui.settings

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.filatune.k2.backend.data.CalibrationPrefs
import com.filatune.k2.backend.model.CalibrationValues

/**
 * Hasil kalibrasi yang diterapkan pengguna per filamen, dibagi layar kalibrasi dan slicer.
 * Kosong (default) = slicer memakai profil filamen apa adanya; kalibrasi hanya berlaku bila diterapkan.
 */
object UserCalibration {
    private var owner: Context? = null
    private var prefs: CalibrationPrefs? = null
    private val map = mutableStateMapOf<String, CalibrationValues>()

    fun attach(context: Context) {
        val app = context.applicationContext
        if (owner === app) return
        owner = app
        val p = CalibrationPrefs(app)
        prefs = p
        map.clear()
        map.putAll(p.all())
    }

    fun of(filamentId: String): CalibrationValues = map[filamentId] ?: CalibrationValues.NONE

    fun set(filamentId: String, c: CalibrationValues) {
        if (c.isEmpty) map.remove(filamentId) else map[filamentId] = c
        prefs?.save(filamentId, c)
    }
}
