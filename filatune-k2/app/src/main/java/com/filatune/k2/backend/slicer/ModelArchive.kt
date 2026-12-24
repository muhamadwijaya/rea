package com.filatune.k2.backend.slicer

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.FilterInputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * File unduhan/impor sebelum dibaca [MeshReader]: satu file model, atau arsip ZIP (mis. "Download all"
 * Printables) yang berisi beberapa STL/3MF/OBJ. File 3MF juga berbentuk ZIP, jadi dikenali dari isinya
 * (ada `3D/3dmodel.model`) dan diteruskan utuh. Arsip dibaca dari disk (daftar isi zip), jadi ukurannya tidak dibatasi.
 */
object ModelArchive {
    /** Model yang bisa dibuka; [zipName] = nama entri di arsip, null bila file itu sendiri modelnya. */
    class Entry(val name: String, val size: Long, val zipName: String?)

    private val MODEL_EXT = setOf("stl", "3mf", "obj")
    private const val MAX_MODELS = 2000

    /** Ruang kosong yang disisakan setelah mengekstrak (cache sistem & file lain aplikasi). */
    private const val SPARE_BYTES = 32L shl 20

    fun isZip(file: File): Boolean {
        val head = ByteArray(4)
        val n = file.inputStream().use { input -> input.read(head) }
        return n == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() &&
            head[2].toInt() in 1..8 && head[3].toInt() in 2..8
    }

    /** Model yang bisa dibuka dari [file] bernama [fileName]; kosong bila arsip tidak berisi STL/3MF/OBJ. */
    fun models(file: File, fileName: String): List<Entry> {
        if (!isZip(file)) return listOf(Entry(fileName, file.length(), null))
        val out = ArrayList<Entry>()
        try {
            ZipFile(file).use { zip ->
                for (e in zip.entries()) {
                    if (e.isDirectory) continue
                    // Arsip ini sendiri file 3MF (proyek/model), bukan kumpulan file.
                    if (e.name.trimStart('/').equals("3D/3dmodel.model", ignoreCase = true)) {
                        return listOf(Entry(threeMfName(fileName), file.length(), null))
                    }
                    val ext = e.name.substringAfterLast('.', "").lowercase()
                    if (ext !in MODEL_EXT || e.name.split('/').any { it.startsWith("__MACOSX") || it.startsWith(".") }) continue
                    if (out.size >= MAX_MODELS) throw MeshFormatException("Arsip berisi lebih dari $MAX_MODELS model.")
                    out += Entry(e.name.substringAfterLast('/'), e.size, e.name)
                }
            }
        } catch (e: ZipException) {
            throw MeshFormatException("Arsip ZIP rusak: ${e.message}")
        }
        return out.sortedBy { it.name.lowercase() }
    }

    /** Salin [entry] dari arsip [archive] ke [dest] (yang dipanggil memilih nama). Model biasa: [archive] sendiri. */
    fun extract(archive: File, entry: Entry, dest: File, onProgress: (Float) -> Unit = {}): File {
        val name = entry.zipName ?: return archive
        dest.parentFile?.mkdirs()
        ZipFile(archive).use { zip ->
            val e = zip.getEntry(name) ?: throw MeshFormatException("${entry.name} tidak ada di arsip.")
            val free = (dest.parentFile ?: dest).usableSpace
            if (e.size > 0 && free < e.size + SPARE_BYTES) throw MeshFormatException(noSpace(e.size, free))
            try {
                zip.getInputStream(e).use { input ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(256 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (e.size > 0) onProgress((done.toDouble() / e.size).toFloat().coerceIn(0f, 1f))
                        }
                    }
                }
            } catch (x: IOException) {
                dest.delete()
                throw x
            }
        }
        return dest
    }

    /**
     * File pendamping [entry] di arsip (mis. .mtl untuk OBJ) menurut nama, dicari di folder yang sama dengan entri
     * (huruf besar/kecil diabaikan). Stream yang dikembalikan menutup arsipnya saat ditutup.
     */
    fun resource(archive: File, entry: Entry): (String) -> InputStream? = resolver@{ name ->
        val zipName = entry.zipName ?: return@resolver null
        val dir = zipName.substringBeforeLast('/', "")
        val base = name.replace('\\', '/').trim()
        val wanted = (if (dir.isEmpty()) base else "$dir/$base").lowercase()
        val zip = try { ZipFile(archive) } catch (_: IOException) { return@resolver null }
        val e = zip.entries().asSequence().firstOrNull { !it.isDirectory && (it.name.lowercase() == wanted || it.name.lowercase() == base.lowercase()) }
        if (e == null) {
            zip.close()
            return@resolver null
        }
        object : FilterInputStream(zip.getInputStream(e)) {
            override fun close() {
                try { super.close() } finally { zip.close() }
            }
        }
    }

    /** Pesan ruang penyimpanan tidak cukup untuk menyalin [need] byte. */
    fun noSpace(need: Long, free: Long) =
        "Ruang penyimpanan ponsel tidak cukup: perlu ${mb(need)} MB, tersisa ${mb(free)} MB. Kosongkan sebagian penyimpanan lalu coba lagi."

    private fun mb(b: Long) = (b + (1 shl 20) - 1) shr 20

    private fun threeMfName(fileName: String) =
        if (fileName.lowercase().endsWith(".3mf")) fileName else fileName.substringBeforeLast('.') + ".3mf"
}
