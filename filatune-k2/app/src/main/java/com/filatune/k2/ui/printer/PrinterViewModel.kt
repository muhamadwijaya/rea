package com.filatune.k2.ui.printer

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.printer.HostInput
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.printer.PrinterStore
import com.filatune.k2.backend.printer.SavedPrinter
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Perubahan foto printer di dialog tambah/ubah. */
sealed interface PhotoChange {
    data object Keep : PhotoChange
    data object Remove : PhotoChange
    data class New(val uri: Uri) : PhotoChange
}

/**
 * Semua printer di daftar: tambah/ubah/hapus (tersimpan), printer yang detailnya tampil, kotak kamera,
 * printer di Live print 3D, dan kirim G-code ke beberapa printer sekaligus. Satu [PrinterSession] per printer.
 */
class PrinterViewModel(app: Application) : AndroidViewModel(app) {
    private val store = PrinterStore(app)
    private val history = PrintHistory(File(app.filesDir, "history"))

    var printers by mutableStateOf<List<PrinterSession>>(emptyList())
        private set

    var activeId by mutableStateOf<String?>(null)
        private set
    /** Printer yang detailnya (koneksi, status, sumber filamen) tampil di tab Printer. */
    val active: PrinterSession? get() = printers.firstOrNull { it.id == activeId } ?: printers.firstOrNull()

    var cameraLayout by mutableIntStateOf(store.cameraLayout)
        private set
    /** Printer per kotak kamera (selalu 4 elemen; yang dipakai sebanyak [cameraLayout]). */
    var cameraSlots by mutableStateOf<List<String?>>(emptyList())
        private set

    var liveId by mutableStateOf<String?>(null)
        private set
    /** Printer yang tampil di Live print 3D. */
    val liveSession: PrinterSession? get() = printers.firstOrNull { it.id == liveId } ?: printers.firstOrNull()

    /** Printer yang dicentang untuk dicetak (tersimpan; dipakai lagi di dialog kirim berikutnya). */
    var targets by mutableStateOf(store.lastTargets)
        private set

    /** Pesan simpan/hapus printer untuk ditampilkan sekali. */
    var message by mutableStateOf<String?>(null)
    var savingPrinter by mutableStateOf(false)
        private set

    init {
        val list = store.load()
        val live = store.liveId?.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id
        liveId = live
        printers = list.map { session(it, liveShown = it.id == live) }
        activeId = store.activeId?.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id
        cameraSlots = normalizedSlots(store.cameraSlots)
        targets = targets.filter { id -> list.any { it.id == id } }.toSet()
    }

    private fun session(p: SavedPrinter, liveShown: Boolean) = PrinterSession(
        parent = viewModelScope,
        initial = p,
        prefs = store.prefsFor(p.id),
        liveDir = store.liveDir(p.id),
        history = history,
        onSavedChange = { changed -> persist(printers.map { if (it.id == changed.id) changed else it.saved }) },
        liveShown = liveShown,
        cloud = com.filatune.k2.ui.account.CloudAccount.get(getApplication()),
    )

    private fun persist(list: List<SavedPrinter>) = store.save(list)

    fun session(id: String?): PrinterSession? = printers.firstOrNull { it.id == id }

    fun select(id: String) {
        if (printers.none { it.id == id }) return
        activeId = id
        store.activeId = id
    }

    // ------------------------------------------------------------ daftar printer

    /**
     * Periksa isian dialog printer. Mengembalikan pesan kesalahan, atau null bila valid.
     * Alamat yang sama tidak boleh dipakai dua printer (kamera, live, dan cetak akan tertukar).
     */
    fun validate(id: String?, name: String, host: String): String? {
        if (name.isBlank()) return "Isi nama printer."
        val h = HostInput.parse(host) ?: return "Alamat IP tidak valid. Contoh: 192.168.1.50"
        val dup = printers.firstOrNull { it.id != id && HostInput.parse(it.host) == h }
        if (dup != null) return "Alamat ini sudah dipakai ${dup.name}."
        return null
    }

    /** Tambah ([id] null) atau ubah printer. Foto baru diperkecil & disimpan di aplikasi. */
    fun savePrinter(id: String?, name: String, host: String, protocol: PrinterProtocol?, photo: PhotoChange, onSaved: (String) -> Unit = {}) {
        validate(id, name, host)?.let { message = it; return }
        if (savingPrinter) return
        savingPrinter = true
        viewModelScope.launch {
            try {
                val newId = id ?: PrinterStore.newId()
                val old = session(id)?.saved
                val photoName = when (photo) {
                    PhotoChange.Keep -> old?.photo
                    PhotoChange.Remove -> null
                    is PhotoChange.New -> try {
                        importPhoto(getApplication(), photo.uri, newId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = "Foto tidak bisa dibaca; printer disimpan tanpa foto baru."
                        old?.photo
                    } catch (e: OutOfMemoryError) {
                        message = "Foto terlalu besar; printer disimpan tanpa foto baru."
                        old?.photo
                    }
                }
                val p = SavedPrinter(newId, name.trim(), host.trim(), protocol, photoName)
                if (old != null && old.photo != null && old.photo != photoName) {
                    withContext(Dispatchers.IO) { store.photoFile(old.photo).delete() }
                }
                val existing = session(id)
                if (existing != null) {
                    existing.update(p)
                    persist(printers.map { it.saved })
                } else {
                    val first = printers.isEmpty()
                    printers = printers + session(p, liveShown = first)
                    persist(printers.map { it.saved })
                    if (first) {
                        liveId = p.id
                        store.liveId = p.id
                    }
                    if (activeId == null) select(p.id)
                    cameraSlots = normalizedSlots(cameraSlots)
                    store.cameraSlots = cameraSlots
                    // Sesi baru langsung mulai menyambung otomatis (lihat PrinterSession.init).
                }
                onSaved(newId)
            } finally {
                savingPrinter = false
            }
        }
    }

    /** Hapus printer: sambungan, kamera, live, dan file-filenya ikut dihapus. */
    fun deletePrinter(id: String) {
        val s = session(id) ?: return
        s.close()
        printers = printers.filter { it.id != id }
        persist(printers.map { it.saved })
        viewModelScope.launch(Dispatchers.IO) { store.forget(s.saved) }
        if (activeId == id) {
            activeId = printers.firstOrNull()?.id
            store.activeId = activeId
        }
        if (liveId == id) selectLive(printers.firstOrNull()?.id)
        cameraSlots = normalizedSlots(cameraSlots.map { if (it == id) null else it })
        store.cameraSlots = cameraSlots
        targets = targets - id
        store.lastTargets = targets
        message = "${s.name} dihapus dari daftar."
    }

    // ------------------------------------------------------------ kamera & live

    fun chooseCameraLayout(n: Int) {
        cameraLayout = n.coerceIn(1, PrinterStore.MAX_CAMERAS)
        store.cameraLayout = cameraLayout
        cameraSlots = normalizedSlots(cameraSlots)
        store.cameraSlots = cameraSlots
        parkHidden()
    }

    /** Pilih printer untuk kotak kamera [slot]. Printer yang sudah tampil di kotak lain ditukar posisinya. */
    fun setCameraSlot(slot: Int, id: String?) {
        if (slot !in 0 until PrinterStore.MAX_CAMERAS) return
        val list = cameraSlots.toMutableList()
        val other = list.indexOf(id)
        if (id != null && other >= 0 && other != slot) list[other] = list[slot]
        list[slot] = id
        cameraSlots = list
        store.cameraSlots = list
        parkHidden()
    }

    /** Video kamera yang tidak tampil di kotak mana pun dilepas (disambung lagi saat ditampilkan). */
    private fun parkHidden() {
        val shown = cameraSlots.take(cameraLayout).filterNotNull().toSet()
        printers.filter { it.id !in shown }.forEach { it.camera.park() }
    }

    fun selectLive(id: String?) {
        liveId = id
        store.liveId = id
        printers.forEach { it.live.shown = it.id == id }
    }

    /** Kotak kamera tanpa printer yang sudah dihapus/ganda; kotak kosong diisi printer yang belum tampil. */
    private fun normalizedSlots(slots: List<String?>): List<String?> {
        val ids = printers.map { it.id }
        val seen = HashSet<String>()
        val out = MutableList(PrinterStore.MAX_CAMERAS) { i -> slots.getOrNull(i)?.takeIf { it in ids && seen.add(it) } }
        val unused = ids.filter { it !in seen }.iterator()
        for (i in out.indices) if (out[i] == null && unused.hasNext()) out[i] = unused.next()
        return out
    }

    // ------------------------------------------------------------ kirim ke beberapa printer

    fun chooseTargets(ids: Set<String>) {
        targets = ids.filter { id -> printers.any { it.id == id } }.toSet()
        store.lastTargets = targets
    }

    /** Printer yang dicentang, atau printer aktif bila belum ada yang dicentang. */
    fun defaultTargets(): Set<String> = targets.ifEmpty { setOfNotNull(active?.id) }

    /**
     * Kirim [file] ke setiap printer [ids] secara bersamaan. [onStarted] dipanggil per printer yang mulai mencetak.
     */
    fun sendTo(
        ids: Collection<String>,
        file: File,
        name: String,
        print: Boolean,
        filament: Filament?,
        tools: List<com.filatune.k2.backend.slicer.ToolSpec> = emptyList(),
        /** Warna filamen pilihan untuk cetak satu warna ("#RRGGBB"). */
        color: String? = null,
        onStarted: ((PrinterSession) -> Unit)? = null,
    ) {
        chooseTargets(ids.toSet())
        printers.filter { it.id in ids }.forEach { s ->
            s.send(file, name, print, filament, tools, color, onStarted = onStarted?.let { cb -> { cb(s) } })
        }
    }

    /** Ada pengiriman yang sedang berjalan ke salah satu printer. */
    val anyBusy: Boolean get() = printers.any { it.transfer.busy }

    // ------------------------------------------------------------ siklus hidup

    /** Aplikasi terlihat / ke latar belakang (dari activity). */
    fun onAppVisible(visible: Boolean) = printers.forEach { it.onAppVisible(visible) }

    /** Activity ditutup (mis. layar diputar): video kamera tetap jalan, referensi activity lama dilepas. */
    fun onActivityGone(context: Context) = printers.forEach { it.camera.onActivityGone(context) }

    override fun onCleared() {
        printers.forEach { it.close() }
    }

    private suspend fun importPhoto(context: Context, uri: Uri, id: String): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: throw IOException("Foto tidak bisa dibuka")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Bukan file gambar")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PHOTO_PX) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IOException("Foto tidak bisa dibaca")
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        val scale = minOf(1f, PHOTO_PX.toFloat() / maxOf(decoded.width, decoded.height))
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
        val bmp = if (scale < 1f || rotation != 0f) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true) else decoded
        store.photoDir.mkdirs()
        val name = "$id-${System.currentTimeMillis()}.jpg"
        val tmp = File(store.photoDir, ".$name.part")
        try {
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!tmp.renameTo(store.photoFile(name))) throw IOException("Foto tidak bisa disimpan")
        } finally {
            tmp.delete()
            if (bmp !== decoded) bmp.recycle()
            decoded.recycle()
        }
        name
    }

    fun photoFile(p: SavedPrinter): File? = p.photo?.let { store.photoFile(it) }

    private companion object {
        const val PHOTO_PX = 640
    }
}
