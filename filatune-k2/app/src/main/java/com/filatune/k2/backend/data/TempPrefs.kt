package com.filatune.k2.backend.data

import android.content.Context
import com.filatune.k2.backend.model.TempOverride

/** Suhu kustom per filamen (id katalog), tersimpan di perangkat. */
class TempPrefs(context: Context) {
    private val sp = context.getSharedPreferences("temps", Context.MODE_PRIVATE)

    fun all(): Map<String, TempOverride> = sp.all.mapNotNull { (id, v) ->
        val o = TempOverride.decode(v as? String)
        if (o.isEmpty || FilamentCatalog.byId(id) == null) null else id to o
    }.toMap()

    fun save(id: String, o: TempOverride) {
        val e = sp.edit()
        if (o.isEmpty) e.remove(id) else e.putString(id, o.encode())
        e.apply()
    }
}
