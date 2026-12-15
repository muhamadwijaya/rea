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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
 * Bila tampilan melaporkan gagal (mis. WebRTC tanpa video), kandidat berikutnya dipakai.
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
    var state by mutableStateOf<CameraState>(CameraState.Off)
        private set
    /** Keterangan tampilan aktif, mis. "1280×720 · 15 fps". */
    var detail by mutableStateOf<String?>(null)
    var fullscreen by mutableStateOf(false)

    private var queue: List<CameraEndpoint> = emptyList()
    private val failures = ArrayList<String>()
    private var job: Job? = null
    private var session = 0
    private var lastHost = ""

    fun chooseMode(m: CameraMode, host: String) {
        if (m == mode) return
        mode = m
        prefs.cameraMode = m.name
        if (state != CameraState.Off) start(host)
    }

    fun start(host: String) {
        job?.cancel()
        failures.clear()
        queue = emptyList()
        detail = null
        lastHost = host
        val h = HostInput.parse(host)
        if (h == null) {
            state = CameraState.Failed("Isi alamat IP printer di panel Koneksi LAN dulu.")
            return
        }
        state = CameraState.Probing("Mencari kamera di ${h.host}…")
        val m = mode
        job = scope.launch {
            val r = probeFactory(client, h.host).probe(m)
            failures += r.notes
            queue = r.endpoints
            advance()
        }
    }

    fun retry() = start(lastHost)

    private fun advance() {
        val next = queue.firstOrNull()
        detail = null
        if (next == null) {
            state = CameraState.Failed(failureMessage())
            return
        }
        queue = queue.drop(1)
        state = CameraState.Live(next, ++session)
    }

    /** Dipanggil tampilan video bila sumbernya gagal; diabaikan bila sesi sudah berganti. */
    fun streamFailed(session: Int, reason: String) {
        val s = state as? CameraState.Live ?: return
        if (s.session != session) return
        failures += "${s.endpoint.label}: $reason"
        advance()
    }

    fun stop() {
        job?.cancel()
        queue = emptyList()
        detail = null
        fullscreen = false
        state = CameraState.Off
    }

    private fun failureMessage(): String {
        val head = when (mode) {
            CameraMode.AUTO -> "Kamera tidak ditemukan."
            CameraMode.WEBRTC -> "Kamera WebRTC (port 8000) tidak bisa dibuka."
            CameraMode.MJPEG -> "Stream MJPEG tidak ditemukan."
        }
        return (listOf(head) + failures.distinct()).joinToString("\n• ")
    }
}
