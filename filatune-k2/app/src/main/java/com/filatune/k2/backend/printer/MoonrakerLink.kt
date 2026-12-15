package com.filatune.k2.backend.printer

import java.io.File
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Moonraker HTTP API (printer yang sudah di-root / memakai Fluidd). Status dibaca berkala: tiap 2 detik
 * saat siaga, tiap 400 ms saat mencetak (posisi nozzle & posisi baca file untuk tampilan live).
 */
class MoonrakerLink(
    override val host: String,
    private val client: OkHttpClient,
    /** Null = coba 4408 (Fluidd/nginx) lalu 7125 (Moonraker langsung). */
    private val port: Int? = null,
    private val pollMs: Long = 2_000,
    private val activePollMs: Long = 400,
) : PrinterLink {
    override val protocol = PrinterProtocol.MOONRAKER

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(PrinterStatus())
    override val status: StateFlow<PrinterStatus> = _status.asStateFlow()
    private val _motion = MutableStateFlow<MotionSample?>(null)
    override val motion: StateFlow<MotionSample?> = _motion.asStateFlow()

    /** Moonraker tidak memberi data CFS; pemilihan slot dilakukan di layar printer. */
    override val cfs: StateFlow<CfsInfo?> = MutableStateFlow<CfsInfo?>(null).asStateFlow()

    override suspend fun refreshCfs(): CfsInfo? = null
    private var base: String? = null
    private var poller: Job? = null
    private var failures = 0

    private fun get(url: String): JSONObject = request(Request.Builder().url(url).get().build())

    private fun post(url: String, body: okhttp3.RequestBody = ByteArray(0).toRequestBody()): JSONObject =
        request(Request.Builder().url(url).post(body).build())

    private fun request(req: Request): JSONObject {
        try {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val msg = runCatching { JSONObject(text).getJSONObject("error").optString("message") }.getOrNull()
                    throw PrinterException("Moonraker menolak (HTTP ${r.code})${if (msg.isNullOrBlank()) "" else ": $msg"}")
                }
                return runCatching { JSONObject(text) }.getOrElse { throw PrinterException("Balasan Moonraker bukan JSON.") }
            }
        } catch (e: IOException) {
            throw PrinterException("Tidak bisa menghubungi Moonraker: ${e.message}", e)
        }
    }

    private fun url(path: String) = (base ?: throw PrinterException("Belum terhubung ke printer.")) + path

    override suspend fun connect() = withContext(Dispatchers.IO) {
        _status.value = PrinterStatus(state = PrintState.CONNECTING)
        val candidates = port?.let { listOf(it) } ?: listOf(4408, 7125)
        var last: Exception? = null
        for (p in candidates) {
            val b = "http://$host:$p"
            try {
                val info = get("$b/server/info").getJSONObject("result")
                base = b
                val state = info.optString("klippy_state")
                _status.value = PrinterStatus(state = PrintState.UNKNOWN, message = "Moonraker ${info.optString("moonraker_version")} · Klipper $state")
                break
            } catch (e: Exception) {
                last = e
            }
        }
        if (base == null) {
            _status.value = PrinterStatus(state = PrintState.OFFLINE)
            throw PrinterException("Moonraker tidak menjawab di port ${candidates.joinToString(" / ")} (${last?.message}).", last)
        }
        poll()
        poller?.cancel()
        poller = scope.launch {
            while (isActive) {
                delay(if (_status.value.active) activePollMs else pollMs)
                runCatching { poll() }.onFailure { e ->
                    failures++
                    if (failures >= 3) _status.value = _status.value.copy(state = PrintState.OFFLINE, message = e.message)
                }
            }
        }
    }

    private fun poll() {
        val res = get(url("/printer/objects/query?print_stats&extruder&heater_bed&display_status&virtual_sdcard&motion_report"))
        failures = 0
        _status.value = parse(res)
        parseMotion(res, System.nanoTime())?.let { _motion.value = it }
    }

    override suspend fun upload(file: File, remoteName: String, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        val name = remoteGcodeName(remoteName)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("root", "gcodes")
            .addFormDataPart("file", name, ProgressFileBody(file, onProgress = onProgress))
            .build()
        post(url("/server/files/upload"), body)
        name
    }

    override suspend fun startPrint(remoteName: String, feed: FeedTarget): StartResult = withContext(Dispatchers.IO) {
        val name = remoteGcodeName(remoteName)
        if (_status.value.active) throw PrinterException("Printer sedang mencetak. Hentikan atau tunggu selesai dulu.")
        post(url("/printer/print/start?filename=" + URLEncoder.encode(name, "UTF-8")))
        runCatching { poll() }
        StartResult(name, confirmed = true)
    }

    override suspend fun pause() = withContext(Dispatchers.IO) { post(url("/printer/print/pause")); Unit }
    override suspend fun resume() = withContext(Dispatchers.IO) { post(url("/printer/print/resume")); Unit }
    override suspend fun stop() = withContext(Dispatchers.IO) { post(url("/printer/print/cancel")); Unit }

    override suspend fun downloadGcode(remoteName: String, dest: File, maxBytes: Long, onProgress: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val path = remoteName.trim('/').split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val req = Request.Builder().url(url("/server/files/gcodes/$path")).get().build()
        val tmp = File(dest.parentFile, dest.name + ".part")
        try {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw PrinterException("Moonraker tidak memberi file $remoteName (HTTP ${r.code}).")
                val body = r.body ?: throw PrinterException("Balasan kosong.")
                val total = body.contentLength()
                if (total > maxBytes) throw PrinterException("File G-code terlalu besar (${total shr 20} MB).")
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var sent = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            sent += n
                            if (sent > maxBytes) throw PrinterException("File G-code terlalu besar.")
                            out.write(buf, 0, n)
                            if (total > 0) onProgress(sent.toFloat() / total)
                        }
                    }
                }
                if (!tmp.renameTo(dest)) throw PrinterException("Tidak bisa menyimpan G-code.")
            }
        } catch (e: IOException) {
            throw PrinterException("Unduh G-code gagal: ${e.message}", e)
        } finally {
            // Gagal/dibatalkan → jangan tinggalkan file setengah jadi.
            if (tmp.exists()) tmp.delete()
        }
        true
    }

    override fun close() {
        poller?.cancel()
        scope.cancel()
        _status.value = PrinterStatus(state = PrintState.OFFLINE)
        _motion.value = null
    }

    companion object {
        /** motion_report.live_position [x,y,z,e] + virtual_sdcard.file_position; null bila keduanya tidak ada. */
        internal fun parseMotion(res: JSONObject, atNanos: Long): MotionSample? {
            val st = res.optJSONObject("result")?.optJSONObject("status") ?: return null
            val mr = st.optJSONObject("motion_report")
            val pos = mr?.optJSONArray("live_position")
            fun axis(i: Int) = pos?.optDouble(i)?.takeIf { it.isFinite() }
            val fp = st.optJSONObject("virtual_sdcard")?.optLong("file_position", -1L)?.takeIf { it >= 0 }
            if (pos == null && fp == null) return null
            return MotionSample(
                atNanos,
                axis(0), axis(1), axis(2),
                speed = mr?.optDouble("live_velocity")?.takeIf { it.isFinite() },
                filePosition = fp,
            )
        }

        internal fun parse(res: JSONObject): PrinterStatus {
            val st = res.optJSONObject("result")?.optJSONObject("status") ?: JSONObject()
            val ps = st.optJSONObject("print_stats") ?: JSONObject()
            val ex = st.optJSONObject("extruder")
            val bed = st.optJSONObject("heater_bed")
            val progress = st.optJSONObject("display_status")?.optDouble("progress")?.takeIf { it.isFinite() }
                ?: st.optJSONObject("virtual_sdcard")?.optDouble("progress")?.takeIf { it.isFinite() }
            val state = when (ps.optString("state")) {
                "standby" -> PrintState.IDLE
                "printing" -> PrintState.PRINTING
                "paused" -> PrintState.PAUSED
                "complete" -> PrintState.FINISHED
                "cancelled" -> PrintState.STOPPED
                "error" -> PrintState.ERROR
                else -> PrintState.UNKNOWN
            }
            val duration = ps.optDouble("print_duration").takeIf { it.isFinite() }
            val remaining = if (duration != null && progress != null && progress > 0.01 && state == PrintState.PRINTING) {
                (duration / progress - duration).toLong()
            } else null
            val info = ps.optJSONObject("info")
            fun d(o: JSONObject?, k: String) = o?.optDouble(k)?.takeIf { it.isFinite() }
            fun i(o: JSONObject?, k: String) = o?.optInt(k, -1)?.takeIf { it >= 0 }
            return PrinterStatus(
                state = state,
                fileName = ps.optString("filename").ifBlank { null },
                progress = progress?.let { (it * 100).toInt().coerceIn(0, 100) },
                layer = i(info, "current_layer"),
                totalLayers = i(info, "total_layer"),
                nozzle = d(ex, "temperature"), nozzleTarget = d(ex, "target"),
                bed = d(bed, "temperature"), bedTarget = d(bed, "target"),
                elapsedSec = duration?.toLong(),
                remainingSec = remaining,
                message = ps.optString("message").ifBlank { null },
            )
        }
    }
}
