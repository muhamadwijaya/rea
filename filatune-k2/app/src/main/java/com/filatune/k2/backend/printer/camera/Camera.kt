package com.filatune.k2.backend.printer.camera

import android.util.Base64
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CameraException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Pilihan pengguna. Otomatis = WebRTC bawaan K2 dulu, lalu MJPEG (port 8080 atau webcam Moonraker). */
enum class CameraMode(val label: String, val detail: String) {
    AUTO("Otomatis", "Coba WebRTC bawaan K2 (port 8000), lalu stream MJPEG (port 8080 / webcam Moonraker)."),
    WEBRTC("WebRTC", "Kamera bawaan firmware K2 di port 8000 (sinyal lewat HTTP, video lewat WebRTC di LAN)."),
    MJPEG("MJPEG", "Stream MJPEG mis. mjpg-streamer di port 8080 atau webcam yang terdaftar di Moonraker."),
    ;

    companion object {
        fun decode(s: String?) = entries.firstOrNull { it.name == s } ?: AUTO
    }
}

/** Sumber video yang ditemukan. */
sealed interface CameraEndpoint {
    val label: String

    data class WebRtc(val signalUrl: String) : CameraEndpoint {
        override val label get() = "WebRTC · port ${signalUrl.toHttpUrlOrNull()?.port ?: 8000}"
    }

    data class Mjpeg(val streamUrl: String, val snapshotUrl: String?, val origin: String) : CameraEndpoint {
        override val label get() = "MJPEG · $origin"
    }
}

/** Hasil pencarian kamera: kandidat berurutan (dicoba satu per satu) dan alasan yang gagal. */
data class CameraProbeResult(val endpoints: List<CameraEndpoint>, val notes: List<String>)

/**
 * Mencari kamera printer di LAN.
 * - WebRTC K2: `POST http://IP:8000/call/webrtc_local` (seperti go2rtc `creality://`). Port diperiksa terbuka saja;
 *   apakah video benar keluar baru diketahui saat negosiasi.
 * - MJPEG: `http://IP:8080/?action=snapshot` harus menjawab gambar.
 * - Moonraker: `GET /server/webcams/list` → stream_url (relatif terhadap antarmuka web, mis. port 4408/80).
 */
class CameraProbe(
    private val client: OkHttpClient,
    private val host: String,
    private val webrtcPort: Int = 8000,
    private val mjpegPort: Int = 8080,
    private val moonrakerPort: Int = 7125,
    private val frontendPorts: List<Int> = listOf(4408, 80),
) {
    private val quick = client.newBuilder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun url(port: Int, path: String) = "http://${hostPart()}:$port$path"
    private fun hostPart() = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    /** Semua akses jaringan di thread IO: membaca body di thread utama membuat Android menutup aplikasi. */
    suspend fun probe(mode: CameraMode): CameraProbeResult = withContext(Dispatchers.IO) { probeAll(mode) }

    private suspend fun probeAll(mode: CameraMode): CameraProbeResult = coroutineScope {
        val notes = ArrayList<String>()
        val rtc = if (mode != CameraMode.MJPEG) async { probeWebRtc() } else null
        val mjpeg = if (mode != CameraMode.WEBRTC) async { probeMjpeg() } else null
        val moon = if (mode != CameraMode.WEBRTC) async { probeMoonraker() } else null
        val out = ArrayList<CameraEndpoint>()
        rtc?.await()?.let { (e, note) -> e?.let(out::add); note?.let(notes::add) }
        mjpeg?.await()?.let { (e, note) -> e?.let(out::add); note?.let(notes::add) }
        moon?.await()?.let { (list, note) -> list.filter { m -> out.none { it is CameraEndpoint.Mjpeg && it.streamUrl == m.streamUrl } }.forEach(out::add); note?.let(notes::add) }
        CameraProbeResult(out, notes)
    }

    private suspend fun probeWebRtc(): Pair<CameraEndpoint?, String?> {
        val signal = url(webrtcPort, "/call/webrtc_local")
        return try {
            // Respons apa pun (termasuk 404/405) berarti layanan di port itu hidup.
            quick.newCall(Request.Builder().url(url(webrtcPort, "/")).get().build()).await().close()
            CameraEndpoint.WebRtc(signal) to null
        } catch (e: IOException) {
            null to "WebRTC port $webrtcPort tertutup (${reason(e)}). Pastikan printer menyala dan alamat IP benar; beberapa firmware K2 mematikan video di port ini."
        } catch (e: RuntimeException) {
            null to "WebRTC port $webrtcPort: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private suspend fun probeMjpeg(): Pair<CameraEndpoint?, String?> {
        val snap = url(mjpegPort, "/?action=snapshot")
        return if (isImage(snap)) {
            CameraEndpoint.Mjpeg(url(mjpegPort, "/?action=stream"), snap, "port $mjpegPort") to null
        } else {
            null to "Tidak ada MJPEG di port $mjpegPort."
        }
    }

    private suspend fun probeMoonraker(): Pair<List<CameraEndpoint.Mjpeg>, String?> {
        val body = try {
            quick.newCall(Request.Builder().url(url(moonrakerPort, "/server/webcams/list")).build()).await().use { r ->
                if (!r.isSuccessful) return emptyList<CameraEndpoint.Mjpeg>() to null
                r.body?.string().orEmpty()
            }
        } catch (_: IOException) {
            return emptyList<CameraEndpoint.Mjpeg>() to null
        } catch (_: RuntimeException) {
            return emptyList<CameraEndpoint.Mjpeg>() to null
        }
        val cams = parseMoonrakerWebcams(body)
        val out = ArrayList<CameraEndpoint.Mjpeg>()
        for (c in cams) {
            if (!c.service.contains("mjpeg", ignoreCase = true) && c.service.isNotBlank()) continue
            val bases = if (c.stream.toHttpUrlOrNull() != null) listOf<HttpUrl?>(null) else frontendPorts.map { url(it, "/").toHttpUrlOrNull() }
            for (base in bases) {
                val stream = resolve(base, c.stream) ?: continue
                val snap = c.snapshot?.let { resolve(base, it) }
                val ok = if (snap != null) isImage(snap) else isMedia(stream)
                if (!ok) continue
                out += CameraEndpoint.Mjpeg(stream, snap, "Moonraker · ${c.name}")
                break
            }
        }
        return out to if (cams.isNotEmpty() && out.isEmpty()) "Webcam Moonraker terdaftar tetapi tidak menjawab." else null
    }

    private fun resolve(base: HttpUrl?, ref: String): String? =
        ref.toHttpUrlOrNull()?.toString() ?: base?.resolve(ref)?.toString()

    private suspend fun isImage(u: String) = contentTypeOf(u) == "image"

    /** Stream MJPEG menjawab multipart/x-mixed-replace (atau gambar tunggal); body tidak dibaca. */
    private suspend fun isMedia(u: String) = contentTypeOf(u).let { it == "image" || it == "multipart" }

    private suspend fun contentTypeOf(u: String): String? = try {
        quick.newCall(Request.Builder().url(u).build()).await().use { r ->
            if (r.isSuccessful) r.body?.contentType()?.type else null
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    data class MoonrakerCam(val name: String, val service: String, val stream: String, val snapshot: String?)

    companion object {
        /** `{"result":{"webcams":[{"name","service","stream_url","snapshot_url","enabled"}]}}`. */
        fun parseMoonrakerWebcams(body: String): List<MoonrakerCam> {
            val arr = runCatching { JSONObject(body).optJSONObject("result")?.optJSONArray("webcams") }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                if (!o.optBoolean("enabled", true)) return@mapNotNull null
                val stream = o.optString("stream_url", "").trim()
                if (stream.isEmpty()) return@mapNotNull null
                MoonrakerCam(
                    name = o.optString("name", "webcam").ifBlank { "webcam" },
                    service = o.optString("service", ""),
                    stream = stream,
                    snapshot = o.optString("snapshot_url", "").trim().ifEmpty { null },
                )
            }
        }

        internal fun reason(e: IOException) = when {
            e.message?.contains("refused", ignoreCase = true) == true -> "koneksi ditolak"
            e is java.net.SocketTimeoutException || e.message?.contains("timeout", ignoreCase = true) == true -> "waktu habis"
            else -> e.message ?: e.javaClass.simpleName
        }
    }
}

/**
 * Sinyal WebRTC kamera K2 (seperti go2rtc `client_creality.go`): offer SDP dikirim sebagai base64 dari
 * `{"type":"offer","sdp":…}` dengan Content-Type `plain/text`; jawaban juga base64 JSON `{"type":"answer","sdp":…}`.
 * ICE tidak di-trickle: offer dikirim setelah pengumpulan kandidat selesai.
 */
object CrealityWebRtcSignaling {
    private val PLAIN = "plain/text".toMediaType()

    fun encodeOffer(sdp: String): String {
        val json = JSONObject().put("type", "offer").put("sdp", sdp).toString()
        return Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    /** Membaca jawaban printer; menerima base64 JSON (format K2) atau JSON polos. */
    fun decodeAnswer(body: String): String {
        val t = body.trim()
        if (t.isEmpty()) throw CameraException("Printer tidak mengirim jawaban WebRTC (kosong).")
        val json = if (t.startsWith("{")) t else try {
            String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            throw CameraException("Jawaban WebRTC bukan base64 yang valid.", e)
        }
        val o = try {
            JSONObject(json)
        } catch (e: org.json.JSONException) {
            throw CameraException("Jawaban WebRTC bukan JSON yang valid.", e)
        }
        val type = o.optString("type", "")
        val sdp = o.optString("sdp", "")
        if (type != "answer" || !sdp.startsWith("v=")) throw CameraException("Jawaban WebRTC tidak berisi SDP answer.")
        return sdp
    }

    suspend fun exchange(client: OkHttpClient, signalUrl: String, offerSdp: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(signalUrl)
            // Sebagai byte agar OkHttp tidak menambah "; charset=utf-8" (klien go2rtc mengirim tepat "plain/text").
            .post(encodeOffer(offerSdp).toByteArray(Charsets.US_ASCII).toRequestBody(PLAIN))
            .build()
        val body = try {
            client.newCall(req).await().use { r ->
                if (!r.isSuccessful) throw CameraException("Printer menolak permintaan video (HTTP ${r.code}).")
                r.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            throw CameraException("Tidak bisa menghubungi kamera di $signalUrl (${CameraProbe.reason(e)}).", e)
        }
        decodeAnswer(body)
    }
}

/** Panggilan OkHttp yang bisa dibatalkan coroutine. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}

/** Membuka stream MJPEG (di thread IO); pemanggil wajib menutup respons. */
suspend fun openMjpeg(client: OkHttpClient, url: String): Response = withContext(Dispatchers.IO) {
    val streaming = client.newBuilder().readTimeout(10, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    val r = try {
        streaming.newCall(Request.Builder().url(url).build()).await()
    } catch (e: IOException) {
        throw CameraException("Stream MJPEG tidak bisa dibuka (${CameraProbe.reason(e)}).", e)
    }
    if (!r.isSuccessful) {
        r.close()
        throw CameraException("Stream MJPEG menjawab HTTP ${r.code}.")
    }
    r
}
