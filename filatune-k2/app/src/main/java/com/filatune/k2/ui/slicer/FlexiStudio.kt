package com.filatune.k2.ui.slicer

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.filatune.k2.backend.slicer.FlexiCodec
import com.filatune.k2.backend.slicer.FlexiContext
import com.filatune.k2.backend.slicer.FlexiExport
import com.filatune.k2.backend.slicer.FlexiOptions
import com.filatune.k2.backend.slicer.FlexiPreview
import com.filatune.k2.backend.slicer.FlexiPreviewer
import com.filatune.k2.backend.slicer.Mesh
import java.io.BufferedOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Satu versi parameter Flexi yang disimpan pengguna (bisa dikembalikan). */
data class FlexiVersion(val id: Long, val number: Int, val time: Long, val options: FlexiOptions) {
    val label get() = "v$number · ${options.preset.label} · ${options.joint.label}"
}

/** Masukan pratinjau: model yang sudah diletakkan + opsi + konteks profil. */
data class FlexiInputs(val mesh: Mesh, val scale: Double, val orientation: com.filatune.k2.backend.slicer.Orientation, val options: FlexiOptions, val ctx: FlexiContext, val firstLayer: Double, val name: String)

/** Pratinjau Flexi di latar, versi parameter (simpan/kembalikan), dan ekspor STL/3MF. */
class FlexiStudio(private val app: Application, private val scope: CoroutineScope) {
    var preview by mutableStateOf<FlexiPreview?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        private set
    var versions by mutableStateOf<List<FlexiVersion>>(emptyList())
        private set

    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        versions = readVersions()
    }

    /** Hitung ulang pratinjau setiap kali model/parameter berubah (ditunda sebentar agar slider tetap mulus). */
    fun watch(inputs: () -> FlexiInputs?) {
        scope.launch {
            snapshotFlow(inputs).distinctUntilChanged()
                .collectLatest { k ->
                    if (k == null || !k.options.enabled) {
                        preview = null
                        busy = false
                        return@collectLatest
                    }
                    delay(DEBOUNCE_MS)
                    busy = true
                    try {
                        val p = withContext(Dispatchers.Default) {
                            val ctx = currentCoroutineContext()
                            val placed = com.filatune.k2.backend.slicer.PlateLayout().build(k.mesh, k.scale, k.orientation)
                            FlexiPreviewer.compute(placed, k.options, k.ctx) { !ctx.isActive }
                        }
                        preview = p
                    } catch (e: OutOfMemoryError) {
                        preview = null
                    } finally {
                        busy = false
                    }
                }
        }
    }

    fun export(uri: Uri, format: FlexiExport.Format, k: FlexiInputs, onDone: (String) -> Unit) {
        if (exporting) return
        exporting = true
        scope.launch {
            val msg = withContext(Dispatchers.Default) {
                runCatching {
                    val placed = com.filatune.k2.backend.slicer.PlateLayout().build(k.mesh, k.scale, k.orientation)
                    val tris = FlexiExport.triangles(placed, k.options.copy(enabled = true), k.ctx, k.firstLayer)
                        ?: error("model terlalu sempit/tipis untuk pola ini")
                    val parts = app.contentResolver.openOutputStream(uri)?.use { raw ->
                        BufferedOutputStream(raw, 1 shl 16).use { out ->
                            when (format) {
                                FlexiExport.Format.STL -> { FlexiExport.writeStl(tris, k.name, out); 1 }
                                FlexiExport.Format.THREE_MF -> { FlexiExport.write3mf(tris, k.name, out); 1 }
                                FlexiExport.Format.PARTS_ZIP -> FlexiExport.writePartsZip(tris, k.name, out)
                            }
                        }
                    } ?: error("tidak bisa menulis file")
                    val what = if (format == FlexiExport.Format.PARTS_ZIP) "$parts STL per bagian (ZIP)" else format.ext.uppercase()
                    "Flexi tersimpan sebagai $what · ${tris.size / 9} segitiga."
                }.getOrElse { if (it is OutOfMemoryError) "Memori tidak cukup untuk ekspor. Perkecil model." else "Gagal ekspor: ${it.message}" }
            }
            exporting = false
            onDone(msg)
        }
    }

    fun saveVersion(o: FlexiOptions) {
        val next = (versions.maxOfOrNull { it.number } ?: 0) + 1
        versions = (listOf(FlexiVersion(System.currentTimeMillis(), next, System.currentTimeMillis(), o)) + versions).take(MAX_VERSIONS)
        writeVersions()
    }

    fun deleteVersion(v: FlexiVersion) {
        versions = versions.filterNot { it.id == v.id }
        writeVersions()
    }

    private fun readVersions(): List<FlexiVersion> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            FlexiVersion(j.getLong("id"), j.optInt("n", i + 1), j.optLong("t"), FlexiCodec.decode(j.optJSONObject("o")))
        }
    }.getOrDefault(emptyList())

    private fun writeVersions() {
        val arr = JSONArray()
        versions.forEach { v -> arr.put(JSONObject().put("id", v.id).put("n", v.number).put("t", v.time).put("o", FlexiCodec.encode(v.options))) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val PREFS = "flexi"
        const val KEY = "versions"
        const val MAX_VERSIONS = 10
        const val DEBOUNCE_MS = 300L
    }
}
