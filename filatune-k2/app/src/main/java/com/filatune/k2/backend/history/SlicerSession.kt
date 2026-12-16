package com.filatune.k2.backend.history

import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.MeshReader
import com.filatune.k2.backend.slicer.SliceParams
import java.io.File
import java.io.IOException
import org.json.JSONObject

/**
 * Sesi slicer terakhir yang disimpan otomatis: model yang terbuka, semua parameter slicing, apakah hasil slice
 * masih sesuai, dan pilihan tampilan. Aplikasi yang ditutup lalu dibuka lagi kembali ke keadaan yang sama.
 *
 * Model ditulis sebagai STL biner dengan nama unik; state JSON baru menunjuk file itu setelah selesai ditulis,
 * jadi model dan state tidak pernah tertukar walau aplikasi mati di tengah penyimpanan. Semua pemanggilan
 * harus berurutan (satu thread/dispatcher).
 */
class SlicerSession(private val dir: File) {
    /** File model sesi; [meshName] menjadi nama file G-code, [source] label yang ditampilkan. */
    class ModelRef(val file: String, val meshName: String, val source: String)

    class Saved(val params: SliceParams, val model: ModelRef?, val sliced: Boolean, val view: JSONObject)

    private var counter = 0

    /** Sesi tersimpan, atau null bila belum ada / rusak / format lama. Model yang filenya hilang diabaikan. */
    fun read(): Saved? = try {
        val f = File(dir, STATE)
        if (!f.isFile) {
            null
        } else {
            val j = JSONObject(f.readText())
            if (j.optInt("format") != FORMAT) {
                null
            } else {
                val model = j.optJSONObject("model")?.let {
                    ModelRef(it.getString("file"), it.optString("meshName", "model"), it.optString("source", ""))
                }?.takeIf { isModelFile(it.file) && File(dir, it.file).isFile }
                Saved(
                    params = PrintHistory.decodeParams(j.getJSONObject("params")),
                    model = model,
                    sliced = model != null && j.optBoolean("sliced"),
                    view = j.optJSONObject("view") ?: JSONObject(),
                )
            }
        }
    } catch (e: Exception) {
        null
    }

    fun readMesh(m: ModelRef): Mesh = MeshReader.read("${m.meshName}.stl", File(dir, m.file).readBytes())

    /** Tulis [mesh] ke file model baru. File lama dihapus oleh [write] berikutnya yang tidak lagi menunjuknya. */
    fun writeMesh(mesh: Mesh, source: String): ModelRef {
        dir.mkdirs()
        val name = "model-${System.currentTimeMillis()}-${counter++}.stl"
        val tmp = File(dir, "$name.tmp")
        try {
            PrintHistory.writeStl(mesh, tmp)
            if (!tmp.renameTo(File(dir, name))) throw IOException("Gagal menyimpan model sesi.")
        } finally {
            tmp.delete()
        }
        return ModelRef(name, mesh.name, source)
    }

    /** Simpan state sesi (ditulis ke file sementara lalu diganti sekaligus) dan buang file model yang tidak dipakai. */
    fun write(params: SliceParams, model: ModelRef?, sliced: Boolean, view: JSONObject) {
        dir.mkdirs()
        val j = JSONObject()
            .put("format", FORMAT)
            .put("params", PrintHistory.encode(params))
            .put("sliced", sliced && model != null)
            .put("view", view)
        model?.let { j.put("model", JSONObject().put("file", it.file).put("meshName", it.meshName).put("source", it.source)) }
        val tmp = File(dir, "$STATE.tmp")
        tmp.writeText(j.toString())
        if (!tmp.renameTo(File(dir, STATE))) {
            tmp.delete()
            throw IOException("Gagal menyimpan sesi slicer.")
        }
        dir.listFiles()?.forEach { if (isModelFile(it.name) && it.name != model?.file) it.delete() }
    }

    private fun isModelFile(name: String) = name.startsWith("model-") && name.endsWith(".stl") && '/' !in name

    companion object {
        const val FORMAT = 1
        const val STATE = "session.json"
    }
}
