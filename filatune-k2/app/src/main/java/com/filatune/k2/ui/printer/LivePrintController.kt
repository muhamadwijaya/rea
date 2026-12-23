package com.filatune.k2.ui.printer

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.filatune.k2.backend.live.GcodeException
import com.filatune.k2.backend.live.LiveObservation
import com.filatune.k2.backend.printer.MotionSample
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterException
import com.filatune.k2.backend.printer.PrinterLink
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.ui.live.LiveScene
import com.filatune.k2.ui.viewer.ViewerController
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dari mana tampilan live mendapat G-code yang sedang dicetak printer. */
sealed interface LiveSource {
    data object Idle : LiveSource
    data class Loading(val name: String, val stage: String, val progress: Float) : LiveSource
    class Ready(val scene: LiveScene) : LiveSource
    /** Printer mencetak [name], tetapi file-nya tidak ada di aplikasi dan tidak bisa diunduh. */
    data class Missing(val name: String) : LiveSource
    data class Failed(val name: String, val message: String) : LiveSource
}

/** Ringkasan untuk teks di bawah viewer (diperbarui ±4× per detik, bukan tiap frame). */
data class LiveReadout(
    val state: PrintState,
    val layer: Int?,
    val totalLayers: Int?,
    val progress: Int?,
    val x: Double?,
    val y: Double?,
    val z: Double?,
    /** mm/s dari printer. */
    val speed: Double?,
    /** Jarak posisi printer ke jalur G-code (mm); null = disinkronkan dari layer/persen saja. */
    val matchMm: Double?,
    /** Laju printer dibanding perkiraan waktu G-code. */
    val rate: Double,
)

/**
 * Pemilik tampilan cetak live: mencari G-code file yang sedang dicetak (cache file yang dikirim
 * aplikasi → unduh dari printer bila bisa → muat manual), menyiapkan [LiveScene], lalu menyuapkan
 * laporan printer ke pelacak. Renderer membaca playhead langsung tiap frame.
 */
class LivePrintController(
    private val scope: CoroutineScope,
    private val dir: File,
    private val status: StateFlow<PrinterStatus>,
    private val motion: StateFlow<MotionSample?>,
    private val link: () -> PrinterLink?,
    /** G-code yang tersimpan di aplikasi untuk nama file di printer (mis. dari riwayat cetak), bila ada. */
    private val local: (name: String) -> File? = { null },
    shown: Boolean = true,
) {
    private val enabled = MutableStateFlow(shown)

    /**
     * Tampilan ini sedang dipilih untuk dilihat. Hanya printer yang ditampilkan memuat & melacak G-code-nya,
     * sehingga beberapa printer yang mencetak bersamaan tidak memenuhi memori.
     */
    var shown: Boolean
        get() = enabled.value
        set(value) { enabled.value = value }

    var source by mutableStateOf<LiveSource>(LiveSource.Idle)
        private set
    var readout by mutableStateOf<LiveReadout?>(null)
        private set
    var ghost by mutableStateOf(true)
    var followLayer by mutableStateOf(false)
    /** Jalur diwarnai menurut filamen (dari header G-code) alih-alih jenis jalur. */
    var byTool by mutableStateOf(true)
    val viewer = ViewerController()

    private var loadJob: Job? = null
    private var trackJob: Job? = null
    /** File yang sedang ditangani (agar status berulang tidak memuat ulang). */
    private var wanted: String? = null

    private sealed interface Key {
        data object Offline : Key
        data object Other : Key
        data class Printing(val name: String) : Key
    }

    init {
        scope.launch {
            combine(status.map(::keyOf).distinctUntilChanged(), enabled) { k, on -> if (on) k else null }.distinctUntilChanged().collect { k ->
                when (k) {
                    null, Key.Offline -> clear()
                    Key.Other -> Unit // tetap tampilkan cetakan terakhir
                    is Key.Printing -> ensure(k.name, force = false)
                }
            }
        }
    }

    private fun keyOf(s: PrinterStatus): Key = when {
        !s.connected -> Key.Offline
        (s.active || s.state == PrintState.FINISHED) && !s.fileName.isNullOrBlank() -> Key.Printing(s.fileName)
        else -> Key.Other
    }

    /** Simpan salinan G-code yang baru dikirim agar tampilan live langsung tersedia saat printer mulai. */
    suspend fun remember(file: File, remoteName: String) {
        try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                file.copyTo(cached(remoteName), overwrite = true)
                prune(keep = cached(remoteName))
            }
        } catch (e: IOException) {
            return // tampilan live opsional: pengiriman tetap berjalan
        }
        if (!enabled.value) return
        if (wanted == remoteName) ensure(remoteName, force = true)
        else (keyOf(status.value) as? Key.Printing)?.let { ensure(it.name, force = false) }
    }

    /** Muat G-code dari penyimpanan (mis. file yang dikirim dari PC) untuk cetakan yang sedang berjalan. */
    fun loadUri(resolver: ContentResolver, uri: Uri) {
        val printing = (keyOf(status.value) as? Key.Printing)?.name
        loadJob?.cancel()
        trackJob?.cancel()
        loadJob = scope.launch {
            val name = printing ?: displayName(resolver, uri) ?: "file.gcode"
            wanted = name
            source = LiveSource.Loading(name, "Menyalin file…", 0f)
            val dest = cached(name)
            try {
                withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    val tmp = File(dir, dest.name + ".part")
                    try {
                        val input = resolver.openInputStream(uri) ?: throw IOException("File tidak bisa dibuka.")
                        input.use { inp ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n < 0) break
                                    total += n
                                    if (total > MAX_BYTES) throw IOException("File lebih dari ${MAX_BYTES shr 20} MB.")
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                        if (!tmp.renameTo(dest)) throw IOException("Tidak bisa menyimpan salinan.")
                    } finally {
                        if (tmp.exists()) tmp.delete()
                    }
                    prune(keep = dest)
                }
            } catch (e: IOException) {
                source = LiveSource.Failed(name, e.message ?: "File tidak bisa dibaca.")
                return@launch
            } catch (e: SecurityException) {
                source = LiveSource.Failed(name, "Izin membaca file ditolak.")
                return@launch
            }
            load(name, dest)
        }
    }

    /** Coba lagi (mis. setelah gagal unduh). */
    fun retry() {
        if (!enabled.value) return
        val name = wanted ?: (keyOf(status.value) as? Key.Printing)?.name ?: return
        ensure(name, force = true)
    }

    private fun ensure(name: String, force: Boolean) {
        if (!force && wanted == name && source !is LiveSource.Idle) return
        wanted = name
        loadJob?.cancel()
        trackJob?.cancel()
        loadJob = scope.launch {
            val file = cached(name)
            if (file.isFile) {
                load(name, file)
                return@launch
            }
            // Aplikasi dibuka ulang & cache tidak ada: pakai G-code dari riwayat cetak (disalin, riwayat tidak diubah).
            val saved = withContext(Dispatchers.IO) {
                try {
                    local(name)?.takeIf { it.isFile }?.let { src ->
                        dir.mkdirs()
                        val tmp = File(dir, file.name + ".part")
                        try {
                            src.copyTo(tmp, overwrite = true)
                            if (!tmp.renameTo(file)) null else file.also { prune(keep = it) }
                        } finally {
                            if (tmp.exists()) tmp.delete()
                        }
                    }
                } catch (e: IOException) {
                    null
                }
            }
            if (saved != null) {
                load(name, saved)
                return@launch
            }
            val l = link()
            if (l != null) {
                source = LiveSource.Loading(name, "Mengunduh G-code dari printer…", 0f)
                val ok = try {
                    dir.mkdirs()
                    var last = -1
                    l.downloadGcode(name, file, MAX_BYTES) { p ->
                        val pc = (p * 100).toInt()
                        if (pc != last) { last = pc; source = LiveSource.Loading(name, "Mengunduh G-code dari printer…", p) }
                    }
                } catch (e: PrinterException) {
                    source = LiveSource.Failed(name, e.message ?: "Unduh gagal.")
                    return@launch
                }
                if (ok && file.isFile) {
                    load(name, file)
                    return@launch
                }
            }
            source = LiveSource.Missing(name)
        }
    }

    private suspend fun load(name: String, file: File) {
        source = LiveSource.Loading(name, "Membaca jalur G-code…", 0f)
        file.setLastModified(System.currentTimeMillis())
        val scene = try {
            withContext(Dispatchers.Default) {
                val ctx = currentCoroutineContext()
                var last = -1
                LiveScene.load(
                    name, file,
                    progress = { p ->
                        val pc = (p * 100).toInt()
                        if (pc != last) { last = pc; source = LiveSource.Loading(name, "Membaca jalur G-code…", p) }
                    },
                    cancelled = { !ctx.isActive },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GcodeException) {
            source = LiveSource.Failed(name, e.message ?: "G-code tidak bisa dibaca.")
            return
        } catch (e: IOException) {
            source = LiveSource.Failed(name, "G-code tidak bisa dibaca: ${e.message}")
            return
        } catch (e: OutOfMemoryError) {
            source = LiveSource.Failed(name, "Memori tidak cukup untuk G-code sebesar ini.")
            return
        }
        // Kamera dibingkai ke objek (bukan seluruh plat) agar layer terlihat jelas.
        val b = scene.timeline.objectBounds
        viewer.frame(scene, b[0], b[1], 0f, b[2], b[3], b[4])
        source = LiveSource.Ready(scene)
        track(scene)
    }

    /** Suapkan laporan printer ke pelacak beberapa kali per detik (di luar thread UI). */
    private fun track(scene: LiveScene) {
        trackJob?.cancel()
        trackJob = scope.launch(Dispatchers.Default) {
            var lastStatus: PrinterStatus? = null
            var lastMotion: MotionSample? = null
            while (isActive) {
                val s = status.value
                val m = motion.value
                val now = System.nanoTime()
                val fresh = m != null && now - m.atNanos < STALE_NANOS
                if (s !== lastStatus || m !== lastMotion) {
                    lastStatus = s; lastMotion = m
                    scene.tracker.observe(
                        LiveObservation(
                            atNanos = if (fresh) m!!.atNanos else now,
                            state = s.state,
                            layer = s.layer,
                            progress = s.progress,
                            x = m?.x?.takeIf { fresh },
                            y = m?.y?.takeIf { fresh },
                            z = m?.z?.takeIf { fresh },
                            filePosition = m?.filePosition?.takeIf { fresh },
                            totalLayers = s.totalLayers,
                        ),
                    )
                }
                val tl = scene.timeline
                val modelLayer = tl.layerOf(tl.moveAt(scene.playhead.sample(now))) + 1
                val meas = scene.tracker.lastMeasure
                readout = LiveReadout(
                    state = s.state,
                    layer = s.layer ?: modelLayer.takeIf { tl.layerCount > 0 },
                    totalLayers = s.totalLayers ?: tl.layerCount.takeIf { it > 0 },
                    progress = s.progress,
                    x = m?.x, y = m?.y, z = m?.z,
                    speed = m?.speed?.takeIf { fresh },
                    matchMm = meas?.distanceMm?.takeIf { meas.precise },
                    rate = scene.tracker.rate,
                )
                delay(OBSERVE_MS)
            }
        }
    }

    private fun clear() {
        loadJob?.cancel()
        trackJob?.cancel()
        wanted = null
        source = LiveSource.Idle
        readout = null
    }

    private fun cached(name: String) = File(dir, cacheName(name))

    /** Simpan beberapa G-code terbaru saja. */
    private fun prune(keep: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        files.filter { it.name.endsWith(".part") }.forEach { it.delete() }
        files.filter { !it.name.endsWith(".part") && it != keep }
            .sortedByDescending { it.lastModified() }
            .drop(KEEP_FILES - 1)
            .forEach { it.delete() }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    companion object {
        const val MAX_BYTES = 256L shl 20
        private const val KEEP_FILES = 4
        private const val OBSERVE_MS = 200L
        private const val STALE_NANOS = 5_000_000_000L

        /** Nama file cache dari nama di printer (Moonraker bisa memakai sub-folder). */
        fun cacheName(name: String): String =
            name.trim('/').replace(Regex("[^A-Za-z0-9._-]+"), "_").take(150).ifEmpty { "printing.gcode" }
    }
}
