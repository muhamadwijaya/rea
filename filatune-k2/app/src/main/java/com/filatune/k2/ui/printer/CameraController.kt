package com.filatune.k2.ui.printer

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.filatune.k2.backend.printer.HostInput
import com.filatune.k2.backend.printer.PrinterPrefs
import com.filatune.k2.backend.printer.camera.CameraEndpoint
import com.filatune.k2.backend.printer.camera.CameraMode
import com.filatune.k2.backend.printer.camera.CameraProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

sealed interface CameraState {
    data object Off : CameraState
    data class Probing(val message: String) : CameraState
    /** [session] naik setiap kali sumber berganti, sehingga laporan dari tampilan lama diabaikan. */
    data class Live(val endpoint: CameraEndpoint, val session: Int) : CameraState
    data class Failed(val message: String) : CameraState
}

/**
 * Status kamera printer: mencari sumber, lalu mencoba kandidat satu per satu.
 * Bila tampilan melaporkan gagal (mis. WebRTC tanpa video), kandidat berikutnya dipakai;
 * video yang sudah tampil lalu putus disambung ulang beberapa kali.
 */
@Stable
class CameraController(
    private val scope: CoroutineScope,
    private val prefs: PrinterPrefs,
    val client: OkHttpClient,
    private val probeFactory: (OkHttpClient, String) -> CameraProbe = { c, h -> CameraProbe(c, h) },
) {
    var mode by mutableStateOf(CameraMode.decode(prefs.cameraMode))
        private set
    private var current by mutableStateOf<CameraState>(CameraState.Off)
    var state: CameraState
        get() = current
        private set(value) {
            current = value
            // Stream video milik sesi lama dilepas begitu sesi berganti / kamera mati.
            val s = stream
            if (s != null && (value as? CameraState.Live)?.session != s.session) {
                stream = null
                s.release()
            }
        }
    /** Keterangan tampilan aktif, mis. "1280×720 · 15 fps". */
    var detail by mutableStateOf<String?>(null)
    var fullscreen by mutableStateOf(false)
    /** Kecerahan rata-rata frame WebRTC (0..255), untuk petunjuk "lampu mati". */
    var luma by mutableStateOf<Int?>(null)
    /** Mode kompatibilitas: frame dikirim ke aplikasi dan digambar langsung (bila WebView menampilkan hitam). */
    var compat by mutableStateOf(prefs.cameraCompat)
        private set
    var autoStart by mutableStateOf(prefs.cameraAuto)
        private set

    private var queue: List<CameraEndpoint> = emptyList()
    private val failures = ArrayList<String>()
    private var job: Job? = null
    private var session = 0
    private var lastHost = ""
    private var reconnects = 0
    private var manuallyStopped = false
    /** Video sesi Live saat ini; dibuat saat pertama kali ditampilkan, lalu tetap hidup walau tidak terlihat. */
    private var stream: CameraStream? = null
    private var backgroundJob: Job? = null
    private var releasedInBackground = false

    /** Stream untuk sesi [live] (dibuat sekali per sesi; tampilan hanya memasang/melepasnya). */
    internal fun streamFor(live: CameraState.Live): CameraStream? {
        if ((state as? CameraState.Live)?.session != live.session) return null
        stream?.let { if (it.session == live.session) return it }
        val s = when (val e = live.endpoint) {
            is CameraEndpoint.WebRtc -> WebRtcStream(e, this, live.session, scope)
            is CameraEndpoint.Mjpeg -> MjpegStream(e, this, live.session, scope)
        }
        stream = s
        return s
    }

    /**
     * Aplikasi terlihat / ke latar belakang. Video tetap tersambung saat di latar sebentar (pindah aplikasi),
     * dan baru dilepas setelah [BACKGROUND_KEEP_MS] agar baterai & data tidak terkuras; kembali ke aplikasi
     * setelahnya menyambung ulang otomatis.
     */
    fun onAppVisible(visible: Boolean) {
        if (!visible) {
            if (backgroundJob?.isActive == true) return
            backgroundJob = scope.launch {
                delay(BACKGROUND_KEEP_MS)
                val s = stream ?: return@launch
                stream = null
                s.release()
                releasedInBackground = true
            }
        } else {
            backgroundJob?.cancel()
            backgroundJob = null
            if (releasedInBackground) {
                releasedInBackground = false
                val live = state as? CameraState.Live ?: return
                detail = null
                state = CameraState.Live(live.endpoint, ++session)
            }
        }
    }

    /**
     * Kamera tidak lagi tampil di kotak kamera mana pun: video dilepas (hemat data & baterai) dan sesi baru
     * disiapkan, sehingga video disambung lagi begitu kamera ini ditampilkan kembali.
     */
    fun park() {
        val live = state as? CameraState.Live ?: return
        if (stream == null) return
        detail = null
        state = CameraState.Live(live.endpoint, ++session)
    }

    /** Activity ditutup (mis. layar diputar): video tetap jalan, hanya referensi ke activity lama dilepas. */
    fun onActivityGone(app: android.content.Context) {
        stream?.detachActivity(app)
    }

    fun chooseMode(m: CameraMode, host: String) {
        if (m == mode) return
        mode = m
        prefs.cameraMode = m.name
        if (state != CameraState.Off) start(host)
    }

    fun chooseAutoStart(on: Boolean) {
        autoStart = on
        prefs.cameraAuto = on
    }

    fun chooseCompat(on: Boolean?) {
        compat = on
        prefs.cameraCompat = on
    }

    /** Dipanggil tampilan WebRTC bila video ada isinya tetapi layar WebView tetap hitam. */
    fun compatDetected() {
        if (compat == null) chooseCompat(true)
    }

    /** Printer baru tersambung: nyalakan kamera bila diizinkan dan belum dimatikan pengguna. */
    fun onPrinterConnected(host: String) {
        if (!autoStart || manuallyStopped) return
        if (state is CameraState.Live || state is CameraState.Probing) return
        start(host)
    }

    /** Printer diputus pengguna: izinkan nyala otomatis lagi pada sambungan berikutnya. */
    fun onPrinterDisconnected() {
        manuallyStopped = false
    }

    fun start(host: String) {
        job?.cancel()
        failures.clear()
        queue = emptyList()
        detail = null
        luma = null
        reconnects = 0
        manuallyStopped = false
        lastHost = host
        val h = HostInput.parse(host)
        if (h == null) {
            state = CameraState.Failed("Isi alamat IP printer di panel Koneksi LAN dulu.")
            return
        }
        state = CameraState.Probing("Mencari kamera di ${h.host}…")
        val m = mode
        job = scope.launch {
            try {
                val r = probeFactory(client, h.host).probe(m)
                failures += r.notes
                queue = r.endpoints
                advance()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Apa pun yang gagal di sini tidak boleh menutup aplikasi.
                state = CameraState.Failed("Kamera gagal dibuka: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun retry() = start(lastHost)

    private fun advance() {
        val next = queue.firstOrNull()
        detail = null
        luma = null
        if (next == null) {
            state = CameraState.Failed(failureMessage())
            return
        }
        queue = queue.drop(1)
        state = CameraState.Live(next, ++session)
    }

    /**
     * Dipanggil tampilan video bila sumbernya gagal; diabaikan bila sesi sudah berganti.
     * [wasPlaying] = video sempat tampil, jadi sumbernya benar dan cukup disambung ulang.
     */
    fun streamFailed(session: Int, reason: String, wasPlaying: Boolean = false) {
        val s = state as? CameraState.Live ?: return
        if (s.session != session) return
        if (wasPlaying && reconnects < MAX_RECONNECTS) {
            reconnects++
            detail = "menyambung ulang ($reconnects/$MAX_RECONNECTS)…"
            val endpoint = s.endpoint
            job?.cancel()
            job = scope.launch {
                delay(1_500)
                if ((state as? CameraState.Live)?.session == session) state = CameraState.Live(endpoint, ++this@CameraController.session)
            }
            return
        }
        failures += "${s.endpoint.label}: $reason"
        advance()
    }

    fun stop() {
        job?.cancel()
        queue = emptyList()
        detail = null
        luma = null
        fullscreen = false
        manuallyStopped = true
        state = CameraState.Off
    }

    private fun failureMessage(): String {
        val head = when (mode) {
            CameraMode.AUTO -> "Kamera tidak ditemukan."
            CameraMode.WEBRTC -> "Kamera WebRTC (port 8000) tidak bisa dibuka."
            CameraMode.MJPEG -> "Stream MJPEG tidak ditemukan. Kamera bawaan K2 memakai WebRTC: pilih Otomatis atau WebRTC."
        }
        return (listOf(head) + failures.distinct()).joinToString("\n• ")
    }

    companion object {
        const val MAX_RECONNECTS = 3
        /** Lama video dipertahankan saat aplikasi di latar belakang. */
        const val BACKGROUND_KEEP_MS = 3 * 60_000L
    }
}
