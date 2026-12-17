package com.filatune.k2.backend.cloud

import com.filatune.k2.backend.history.PrintHistory
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hasil satu kali sinkron riwayat dengan akun. */
data class SyncReport(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val deletedHere: Int = 0,
    val deletedInCloud: Int = 0,
    /** Entri yang gagal (pesan), dicoba lagi pada sinkron berikutnya. */
    val failures: List<String> = emptyList(),
) {
    val changedHere: Boolean get() = downloaded > 0 || deletedHere > 0
}

/** Progres sinkron untuk ditampilkan: [done] dari [total] langkah, [label] = yang sedang dikerjakan. */
data class SyncProgress(val label: String, val done: Int, val total: Int, val fraction: Float = 0f)

/**
 * Sinkron dua arah riwayat cetak ([PrintHistory]) dengan folder data aplikasi di Google Drive: satu bundel zip per
 * entri bernama `h-<id>.zip`. Entri baru diunggah, entri dari ponsel lain diunduh lengkap (model, parameter,
 * G-code), dan penghapusan menyebar ke dua arah. Hanya daftar Drive yang berhasil dibaca utuh yang dipakai untuk
 * menyimpulkan penghapusan.
 */
class HistorySync(
    private val history: PrintHistory,
    private val drive: DriveStore,
    /** Folder kerja untuk zip sementara (cache). */
    private val work: File,
) {
    suspend fun sync(progress: (SyncProgress) -> Unit = {}): SyncReport {
        val failures = ArrayList<String>()
        var deletedInCloud = 0
        // 1. Penghapusan di ponsel ini yang belum sampai ke Drive.
        for ((id, fileId) in history.remoteDeletes()) {
            try {
                drive.delete(fileId)
                history.clearRemoteDelete(id)
                deletedInCloud++
            } catch (e: IOException) {
                failures += "Hapus $id di akun: ${e.message}"
            }
        }
        // 2. Isi akun; gagal dibaca = tidak ada yang disimpulkan (dilempar ke pemanggil).
        val remote = HashMap<String, DriveFile>()
        for (f in drive.list()) {
            val id = entryId(f.name) ?: continue
            remote.putIfAbsent(id, f)
        }
        val pendingDeletes = history.remoteDeletes().keys
        val local = withContext(Dispatchers.IO) { history.list() }
        val localIds = local.map { it.id }.toHashSet()
        val toUpload = ArrayList<String>()
        var deletedHere = 0
        for (e in local) {
            val marker = history.cloudFileId(e.id)
            val r = remote[e.id]
            when {
                // Sudah pernah di akun lalu hilang dari sana: dihapus di ponsel lain.
                marker != null && r == null -> if (withContext(Dispatchers.IO) { history.delete(e.id, propagate = false) }) deletedHere++
                r != null -> if (marker != r.id) history.markUploaded(e.id, r.id)
                else -> toUpload += e.id
            }
        }
        val toDownload = remote.values.filter { f -> entryId(f.name).let { it != null && it !in localIds && it !in pendingDeletes } }
        val total = toUpload.size + toDownload.size
        var step = 0
        var uploaded = 0
        var downloaded = 0
        work.mkdirs()
        for (id in toUpload) {
            val label = "Mengunggah riwayat ${step + 1}/$total"
            progress(SyncProgress(label, step, total))
            val zip = File(work, "up-$id.zip")
            try {
                withContext(Dispatchers.IO) { history.writeBundle(id, zip) }
                val fileId = drive.upload(name(id), zip) { f -> progress(SyncProgress(label, step, total, f)) }
                // Dihapus selama diunggah: salinan di akun ikut dibuang agar tidak muncul lagi.
                if (history.markUploaded(id, fileId)) uploaded++ else drive.delete(fileId)
            } catch (e: IOException) {
                failures += "Unggah $id: ${e.message}"
            } finally {
                zip.delete()
            }
            step++
        }
        for (f in toDownload) {
            val id = entryId(f.name) ?: continue
            val label = "Mengunduh riwayat ${step + 1}/$total"
            progress(SyncProgress(label, step, total))
            val zip = File(work, "down-$id.zip")
            try {
                drive.download(f.id, zip) { p -> progress(SyncProgress(label, step, total, p)) }
                withContext(Dispatchers.IO) { history.installBundle(id, zip, f.id) }
                downloaded++
            } catch (e: IOException) {
                failures += "Unduh $id: ${e.message}"
            } finally {
                zip.delete()
            }
            step++
        }
        progress(SyncProgress("Selesai", total, total, 1f))
        return SyncReport(uploaded, downloaded, deletedHere, deletedInCloud, failures)
    }

    companion object {
        private const val PREFIX = "h-"
        private const val SUFFIX = ".zip"

        fun name(entryId: String) = "$PREFIX$entryId$SUFFIX"

        /** Id entri dari nama file Drive, null = bukan bundel riwayat. */
        fun entryId(name: String): String? =
            name.takeIf { it.startsWith(PREFIX) && it.endsWith(SUFFIX) }
                ?.substring(PREFIX.length, name.length - SUFFIX.length)
                ?.takeIf { it.isNotBlank() && !it.contains('/') && !it.startsWith(".") }
    }
}
