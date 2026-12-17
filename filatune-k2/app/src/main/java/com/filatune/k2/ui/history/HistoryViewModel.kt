package com.filatune.k2.ui.history

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.filatune.k2.backend.history.HistoryEntry
import com.filatune.k2.backend.history.HistorySummary
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.slicer.Mesh
import com.filatune.k2.backend.slicer.SliceParams
import com.filatune.k2.ui.viewer.MeshGeometry
import com.filatune.k2.ui.viewer.MeshPlacement
import com.filatune.k2.ui.viewer.OrbitCamera
import com.filatune.k2.ui.viewer.SoftwareRenderer
import com.filatune.k2.ui.viewer.ViewerFrame
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Data satu hasil slice yang akan disimpan ke riwayat (diambil saat tombol ditekan). */
class HistoryDraft(
    val mesh: Mesh,
    val geometry: MeshGeometry,
    val placement: MeshPlacement,
    /** Kotak dunia model terpasang: minX, minY, maxX, maxY, maxZ. */
    val bounds: FloatArray,
    val params: SliceParams,
    val summary: HistorySummary,
    val gcode: File,
    val gcodeName: String,
)

/** Riwayat cetak: daftar, simpan (dengan gambar kecil 3D), tandai dicetak, dan hapus. */
class HistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val store = PrintHistory(File(app.filesDir, "history"))

    var entries by mutableStateOf<List<HistoryEntry>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    /** Pesan terakhir (berhasil/gagal) untuk ditampilkan sekali. */
    var message by mutableStateOf<String?>(null)

    /** G-code terakhir yang disimpan → entri (agar "Unggah & cetak" tidak menyimpan dua kali). */
    private val savedByGcode = HashMap<String, String>()

    private val cloud = com.filatune.k2.ui.account.CloudAccount.get(app)

    init {
        refresh()
        // Sinkron akun mengubah riwayat (entri dari HP lain masuk/terhapus) → muat ulang daftar.
        viewModelScope.launch { cloud.historyVersion.drop(1).collect { refresh() } }
    }

    fun refresh() {
        viewModelScope.launch {
            entries = withContext(Dispatchers.IO) { store.list() }
            loaded = true
        }
    }

    fun entry(id: String): HistoryEntry? = entries.firstOrNull { it.id == id }

    /** Id entri yang sudah menyimpan G-code [gcode] ini, bila ada. */
    fun savedIdFor(gcode: File): String? = savedByGcode[gcode.absolutePath + ":" + gcode.lastModified()]?.takeIf { id -> entries.any { it.id == id } }

    /**
     * Simpan [d] ke riwayat. Bila G-code yang sama sudah tersimpan, entri itu hanya ditandai dicetak
     * (saat [printed]) sehingga tidak ada duplikat.
     */
    fun save(d: HistoryDraft, printed: Boolean, onDone: (HistoryEntry?) -> Unit = {}) {
        val key = d.gcode.absolutePath + ":" + d.gcode.lastModified()
        savedIdFor(d.gcode)?.let { id ->
            if (printed) markPrinted(id)
            onDone(entry(id))
            return
        }
        saving = true
        viewModelScope.launch {
            try {
                val e = withContext(Dispatchers.Default) {
                    val png = runCatching { thumbnail(d) }.getOrNull()
                    withContext(Dispatchers.IO) { store.save(d.mesh, d.params, d.summary, d.gcode, d.gcodeName, png, printed) }
                }
                savedByGcode[key] = e.id
                entries = listOf(e) + entries
                cloud.requestSync(SYNC_DELAY_MS)
                message = if (printed) "Model & parameter disimpan ke Riwayat cetak." else "Disimpan ke Riwayat cetak."
                onDone(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                message = "Gagal menyimpan riwayat: ${e.message}"
                onDone(null)
            } catch (e: OutOfMemoryError) {
                message = "Memori tidak cukup untuk menyimpan model ini ke riwayat."
                onDone(null)
            } finally {
                saving = false
            }
        }
    }

    fun markPrinted(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.markPrinted(id) }
            entries = withContext(Dispatchers.IO) { store.list() }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val (ok, left) = withContext(Dispatchers.IO) { store.delete(id) to store.list() }
            savedByGcode.values.remove(id)
            cloud.requestSync(SYNC_DELAY_MS)
            // Bila sebagian file gagal dihapus, entri tetap tampil agar bisa dicoba hapus lagi.
            entries = left
            message = if (ok) "Riwayat dihapus." else "Sebagian file riwayat tidak bisa dihapus. Coba lagi."
        }
    }

    /** Baca model tersimpan (thread latar). */
    suspend fun loadMesh(e: HistoryEntry): Mesh = withContext(Dispatchers.IO) { store.loadMesh(e) }

    /** Gambar kecil 3D model di plat (renderer perangkat lunak, tanpa GPU). */
    private fun thumbnail(d: HistoryDraft): ByteArray {
        val w = 360; val h = 270
        val b = d.bounds
        val cam = OrbitCamera.framing(b[0], b[1], 0f, b[2], b[3], b[4], aspect = w.toFloat() / h)
        val px = SoftwareRenderer().render(ViewerFrame(cam, mesh = d.geometry, placement = d.placement, showOverhang = false), w, h, lod = false)
        val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private companion object {
        /** Tunggu sebentar setelah simpan/hapus agar beberapa perubahan beruntun disinkronkan sekali. */
        const val SYNC_DELAY_MS = 3_000L
    }
}
