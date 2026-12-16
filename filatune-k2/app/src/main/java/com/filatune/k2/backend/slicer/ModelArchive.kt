package com.filatune.k2.backend.slicer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * File unduhan/impor sebelum dibaca [MeshReader]: satu file model, atau arsip ZIP (mis. "Download all"
 * Printables) yang berisi beberapa STL/3MF/OBJ. File 3MF juga berbentuk ZIP, jadi dikenali dari isinya
 * (ada `3D/3dmodel.model`) dan diteruskan utuh.
 */
object ModelArchive {
    class Entry(val name: String, val bytes: ByteArray)

    private val MODEL_EXT = setOf("stl", "3mf", "obj")
    private const val MAX_ENTRIES = 500
    private const val MAX_TOTAL = 300L shl 20

    fun isZip(bytes: ByteArray) = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
        bytes[2].toInt() in 1..8 && bytes[3].toInt() in 2..8

    /** Model yang bisa dibuka dari [bytes]; kosong bila tidak ada STL/3MF/OBJ. */
    fun models(fileName: String, bytes: ByteArray): List<Entry> {
        if (!isZip(bytes)) return listOf(Entry(fileName, bytes))
        val names = ArrayList<String>()
        val out = ArrayList<Entry>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            while (true) {
                val e = zip.nextEntry ?: break
                if (++count > MAX_ENTRIES) throw MeshFormatException("Arsip berisi terlalu banyak file.")
                if (e.isDirectory) continue
                names += e.name
                val ext = e.name.substringAfterLast('.', "").lowercase()
                if (ext !in MODEL_EXT || e.name.split('/').any { it.startsWith("__MACOSX") || it.startsWith(".") }) continue
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val n = zip.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > MAX_TOTAL) throw MeshFormatException("Isi arsip terlalu besar (> ${MAX_TOTAL shr 20} MB).")
                    buf.write(chunk, 0, n)
                }
                out += Entry(e.name.substringAfterLast('/'), buf.toByteArray())
            }
        }
        // Arsip ini sendiri file 3MF (proyek/model), bukan kumpulan file.
        if (names.any { it.equals("3D/3dmodel.model", ignoreCase = true) }) return listOf(Entry(threeMfName(fileName), bytes))
        return out.sortedBy { it.name.lowercase() }
    }

    private fun threeMfName(fileName: String) =
        if (fileName.lowercase().endsWith(".3mf")) fileName else fileName.substringBeforeLast('.') + ".3mf"
}
