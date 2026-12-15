package com.filatune.k2.backend.printer

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/**
 * Protokol LAN bawaan printer Creality berbasis Klipper (K1/K2), sama dengan yang dipakai slicer PC:
 * - unggah: POST http://ip/upload/<nama>.gcode (multipart, field "file")
 * - perintah & status: WebSocket ws://ip:9999/ dengan JSON {"method":"get|set","params":{…}}
 * Printer tidak membalas perintah "set"; hasilnya terlihat dari status yang dikirim berkala.
 */
class CrealityLink(
    override val host: String,
    private val client: OkHttpClient,
    private val httpPort: Int = 80,
    private val wsPort: Int = 9999,
    /** Batas diam sebelum koneksi dianggap putus dan disambung ulang. */
    private val silenceMs: Long = 20_000,
) : PrinterLink {
    override val protocol = PrinterProtocol.CREALITY

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(PrinterStatus())
    override val status: StateFlow<PrinterStatus> = _status.asStateFlow()

    private val merged = HashMap<String, Any?>()
    private val fileList = MutableStateFlow<Pair<Long, Any?>?>(null)
    @Volatile private var ws: WebSocket? = null
    @Volatile private var lastMessage = 0L
    @Volatile private var closed = false
    private var watchdog: Job? = null

    private fun httpBase() = if (httpPort == 80) "http://$host" else "http://$host:$httpPort"

    override suspend fun connect() {
        _status.value = _status.value.copy(state = PrintState.CONNECTING, message = null)
        open()
        watchdog?.cancel()
        watchdog = scope.launch {
            while (isActive && !closed) {
                delay(5_000)
                val socket = ws
                if (System.currentTimeMillis() - lastMessage > silenceMs) {
                    socket?.cancel()
                    ws = null
                    _status.value = _status.value.copy(state = PrintState.CONNECTING, message = "Menyambung ulang…")
                    runCatching { open() }.onFailure {
                        _status.value = _status.value.copy(state = PrintState.OFFLINE, message = it.message)
                    }
                } else if (System.currentTimeMillis() - lastMessage > 8_000) {
                    socket?.send(heartbeat())
                }
            }
        }
    }

    private fun heartbeat(): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return "{\"ModeCode\":\"heart_beat\",\"msg\":${jsonString(now)}}"
    }

    private suspend fun open() {
        val opened = CompletableDeferred<Unit>()
        val req = Request.Builder().url("http://$host:$wsPort/").build()
        val socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                lastMessage = System.currentTimeMillis()
                opened.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                lastMessage = System.currentTimeMillis()
                if (text.contains("heart_beat")) {
                    webSocket.send("ok")
                    return
                }
                handle(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!opened.isCompleted) opened.completeExceptionally(t)
                if (ws === webSocket) {
                    ws = null
                    if (!closed) _status.value = _status.value.copy(state = PrintState.OFFLINE, message = "Koneksi terputus: ${t.message ?: t.javaClass.simpleName}")
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (ws === webSocket) {
                    ws = null
                    if (!closed) _status.value = _status.value.copy(state = PrintState.OFFLINE, message = "Printer menutup koneksi.")
                }
            }
        })
        ws = socket
        val ok = withTimeoutOrNull(6_000) { runCatching { opened.await() } }
        if (ok == null || ok.isFailure) {
            socket.cancel()
            ws = null
            val cause = ok?.exceptionOrNull()
            _status.value = PrinterStatus(state = PrintState.OFFLINE, message = "Tidak bisa membuka port $wsPort")
            throw PrinterException(
                "Tidak ada jawaban di port $wsPort (${cause?.message ?: "waktu habis"}). " +
                    "Pastikan printer menyala, satu jaringan Wi-Fi, dan alamat IP benar.",
                cause,
            )
        }
        synchronized(merged) { if (merged.isEmpty()) _status.value = PrinterStatus(state = PrintState.UNKNOWN, message = "Terhubung, menunggu status…") }
    }

    /** JSON ringkas seperti klien resmi; garis miring tidak di-escape (org.json Android menulis "\/"). */
    private fun cmd(method: String, key: String, value: Any): String {
        val v = if (value is Number) value.toString() else jsonString(value.toString())
        return "{\"method\":\"$method\",\"params\":{\"$key\":$v}}"
    }

    internal fun handle(text: String) {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return
        for (key in arrayOf("retGcodeFileInfo2", "retGcodeFileInfo")) {
            if (o.has(key)) fileList.value = System.nanoTime() to o.get(key)
        }
        synchronized(merged) {
            mergeInto(o)
            (o.opt("params") as? JSONObject)?.let { mergeInto(it) }
            _status.value = toStatus()
        }
    }

    private fun mergeInto(o: JSONObject) {
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (k == "method" || k == "params" || k == "ModeCode") continue
            merged[k] = o.opt(k)
        }
    }

    private fun num(key: String): Double? = when (val v = merged[key]) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() }

    private fun toStatus(): PrinterStatus {
        val state = when (num("state")?.toInt()) {
            0 -> PrintState.IDLE
            1 -> PrintState.PRINTING
            2 -> PrintState.FINISHED
            3 -> PrintState.ERROR
            4 -> PrintState.STOPPED
            5 -> PrintState.PAUSED
            7 -> PrintState.BUSY
            9 -> PrintState.STARTING
            null -> if (merged.isEmpty()) PrintState.UNKNOWN else PrintState.IDLE
            else -> PrintState.UNKNOWN
        }
        val err = merged["err"] as? JSONObject
        val errCode = err?.optInt("errcode", 0) ?: 0
        val file = (merged["printFileName"] as? String)?.takeIf { it.isNotBlank() }
        return PrinterStatus(
            state = state,
            fileName = file?.substringAfterLast('/'),
            progress = (num("printProgress") ?: num("dProgress"))?.toInt()?.coerceIn(0, 100),
            layer = num("layer")?.toInt(),
            totalLayers = num("TotalLayer")?.toInt(),
            nozzle = num("nozzleTemp"), nozzleTarget = num("targetNozzleTemp"),
            bed = num("bedTemp0"), bedTarget = num("targetBedTemp0"),
            elapsedSec = num("printJobTime")?.toLong(),
            remainingSec = num("printLeftTime")?.toLong(),
            model = (merged["model"] as? String) ?: (merged["modelVersion"] as? String),
            message = if (errCode != 0) "Kode error printer: $errCode" else null,
        )
    }

    override suspend fun upload(file: File, remoteName: String, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        val name = remoteGcodeName(remoteName)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", name, ProgressFileBody(file, onProgress = onProgress))
            .build()
        val req = Request.Builder().url("${httpBase()}/upload/$name").post(body).build()
        try {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw PrinterException("Unggah ditolak printer (HTTP ${r.code}).")
            }
        } catch (e: IOException) {
            throw PrinterException("Unggah gagal: ${e.message}. Cek koneksi Wi-Fi printer.", e)
        }
        name
    }

    /** Lokasi lengkap file di printer: dari daftar file printer bila ada, bila tidak tebakan folder standar K2. */
    internal suspend fun resolvePath(name: String): String {
        val socket = ws ?: throw PrinterException("Belum terhubung ke printer.")
        val before = System.nanoTime()
        socket.send(cmd("get", "reqGcodeFile", 1))
        val listing = withTimeoutOrNull(4_000) { fileList.first { it != null && it.first >= before } }
        listing?.second?.let { findPath(it, name) }?.let { return it }
        val model = (_status.value.model ?: "").uppercase(Locale.ROOT)
        val dir = if (model.startsWith("K1") || model.contains("CR-K1")) K1_DIR else K2_DIR
        return dir + name
    }

    override suspend fun startPrint(remoteName: String): StartResult {
        val name = remoteGcodeName(remoteName)
        val path = resolvePath(name)
        val socket = ws ?: throw PrinterException("Belum terhubung ke printer.")
        if (_status.value.active) throw PrinterException("Printer sedang mencetak. Hentikan atau tunggu selesai dulu.")
        socket.send(cmd("set", "opGcodeFile", "printprt:$path"))
        val confirmed = withTimeoutOrNull(20_000) {
            status.first { s -> s.state == PrintState.PRINTING || s.state == PrintState.STARTING }
        } != null
        return StartResult(path, confirmed)
    }

    private fun set(key: String, value: Int) {
        val socket = ws ?: throw PrinterException("Belum terhubung ke printer.")
        socket.send(cmd("set", key, value))
    }

    override suspend fun pause() = set("pause", 1)
    override suspend fun resume() = set("pause", 0)
    override suspend fun stop() = set("stop", 1)

    override fun close() {
        closed = true
        watchdog?.cancel()
        ws?.close(1000, null)
        ws = null
        scope.cancel()
        _status.value = PrinterStatus(state = PrintState.OFFLINE)
    }

    companion object {
        internal fun jsonString(s: String): String = buildString {
            append('"')
            for (c in s) when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }

        const val K2_DIR = "/mnt/UDISK/printer_data/gcodes/"
        const val K1_DIR = "/usr/data/printer_data/gcodes/"

        /**
         * Mencari path lengkap [name] dalam balasan daftar file. Bentuk yang dikenal:
         * {"fileInfo":"path:name:size:layers:time:length:thumb;…"} atau array/objek dengan kunci path/name.
         */
        internal fun findPath(listing: Any?, name: String): String? {
            when (listing) {
                is JSONObject -> {
                    (listing.opt("fileInfo") as? String)?.let { s -> findInFileInfo(s, name)?.let { return it } }
                    val path = listing.optString("path", "")
                    val n = listing.optString("name", listing.optString("file", ""))
                    if (path.isNotEmpty()) {
                        if (path.endsWith("/$name")) return path
                        if (n == name) return path.trimEnd('/') + "/" + name
                    }
                    val keys = listing.keys()
                    while (keys.hasNext()) findPath(listing.opt(keys.next()), name)?.let { return it }
                }
                is JSONArray -> for (i in 0 until listing.length()) findPath(listing.opt(i), name)?.let { return it }
                is String -> return findInFileInfo(listing, name)
            }
            return null
        }

        private fun findInFileInfo(s: String, name: String): String? {
            for (entry in s.split(';')) {
                val parts = entry.split(':')
                if (parts.isEmpty()) continue
                val first = parts[0].trim()
                if (first.endsWith("/$name")) return first
                if (parts.size >= 2 && parts[1].trim() == name && first.startsWith("/")) {
                    return first.trimEnd('/') + "/" + name
                }
            }
            return null
        }
    }
}
