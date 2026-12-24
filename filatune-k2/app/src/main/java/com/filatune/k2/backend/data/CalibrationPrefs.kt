package com.filatune.k2.backend.data

import android.content.Context
import com.filatune.k2.backend.model.CalibrationValues
import org.json.JSONObject

/** Hasil kalibrasi yang diterapkan per filamen (id katalog), tersimpan di perangkat. */
class CalibrationPrefs(context: Context) {
    private val sp = context.getSharedPreferences("calibration", Context.MODE_PRIVATE)

    fun all(): Map<String, CalibrationValues> = sp.all.mapNotNull { (id, v) ->
        val c = runCatching { CalibrationValues.fromJson(JSONObject(v as String)) }.getOrNull()
        if (c == null || c.isEmpty || FilamentCatalog.byId(id) == null) null else id to c
    }.toMap()

    fun save(id: String, c: CalibrationValues) {
        val e = sp.edit()
        if (c.isEmpty) e.remove(id) else e.putString(id, c.toJson().toString())
        e.apply()
    }
}
