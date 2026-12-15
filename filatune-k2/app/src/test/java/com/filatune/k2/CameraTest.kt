package com.filatune.k2

import android.util.Base64
import androidx.compose.runtime.snapshots.Snapshot
import com.filatune.k2.backend.printer.PrinterPrefs
import com.filatune.k2.backend.printer.camera.CameraEndpoint
import com.filatune.k2.backend.printer.camera.CameraException
import com.filatune.k2.backend.printer.camera.CameraMode
import com.filatune.k2.backend.printer.camera.CameraProbe
import com.filatune.k2.backend.printer.camera.CrealityWebRtcSignaling
import com.filatune.k2.backend.printer.camera.MjpegReader
import com.filatune.k2.ui.printer.CameraController
import com.filatune.k2.ui.printer.CameraState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Kamera disimulasikan dengan MockWebServer; format mengikuti go2rtc (`creality://`) dan mjpg-streamer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CameraTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
    private val answerSdp = "v=0\r\no=- 1 1 IN IP4 192.168.1.50\r\ns=-\r\nt=0 0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\n"
    @Volatile private var webcams = """{"result":{"webcams":[]}}"""
    @Volatile private var signalCode = 200

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/call/webrtc_local" -> {
                        if (signalCode != 200) return MockResponse().setResponseCode(signalCode)
                        val offer = JSONObject(String(Base64.decode(request.body.readUtf8(), Base64.DEFAULT)))
                        assertEquals("offer", offer.getString("type"))
                        val answer = JSONObject().put("type", "answer").put("sdp", answerSdp).toString()
                        MockResponse().setBody(Base64.encodeToString(answer.toByteArray(), Base64.NO_WRAP))
                    }
                    path == "/?action=snapshot" || path == "/webcam/?action=snapshot" ->
                        MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(jpeg(1)))
                    path == "/server/webcams/list" -> MockResponse().setBody(webcams)
                    path == "/" -> MockResponse().setResponseCode(404)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    /** JPEG mini (SOI … EOI) dengan FFD9 palsu di dalam data, seperti thumbnail EXIF. */
    private fun jpeg(id: Int) = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), id.toByte(),
        0xFF.toByte(), 0xD9.toByte(), 0x11, 0x22, // EOI palsu (thumbnail)
        0xFF.toByte(), 0xDA.toByte(), 0x33, 0x44, id.toByte(),
        0xFF.toByte(), 0xD9.toByte(),
    )

    private fun stream(withLength: Boolean, boundary: String = "boundarydonotcross", frames: Int = 3): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("\r\n".toByteArray())
        for (i in 1..frames) {
            val j = jpeg(i)
            out.write("--$boundary\r\nContent-Type: image/jpeg\r\n".toByteArray())
            if (withLength) out.write("Content-Length: ${j.size}\r\nX-Timestamp: 1.0\r\n".toByteArray())
            out.write("\r\n".toByteArray())
            out.write(j)
            out.write("\r\n".toByteArray())
        }
        out.write("--$boundary--\r\n".toByteArray())
        return out.toByteArray()
    }

    @Test
    fun webRtcSignalingMatchesCrealityFormat() = runBlocking {
        val sdp = "v=0\r\no=- 2 2 IN IP4 127.0.0.1\r\n"
        val encoded = CrealityWebRtcSignaling.encodeOffer(sdp)
        val decoded = JSONObject(String(Base64.decode(encoded, Base64.DEFAULT)))
        assertEquals("offer", decoded.getString("type"))
        assertEquals(sdp, decoded.getString("sdp"))
        assertTrue("tanpa baris baru (NO_WRAP)", !encoded.contains('\n'))

        val answer = CrealityWebRtcSignaling.exchange(client, server.url("/call/webrtc_local").toString(), sdp)
        assertEquals(answerSdp, answer)
        val req = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", req.method)
        assertEquals("plain/text", req.getHeader("Content-Type"))

        signalCode = 503
        try {
            CrealityWebRtcSignaling.exchange(client, server.url("/call/webrtc_local").toString(), sdp)
            fail("HTTP 503 harus gagal")
        } catch (e: CameraException) {
            assertTrue(e.message!!.contains("503"))
        }
    }

    @Test
    fun answerDecodingRejectsGarbage() {
        val plain = JSONObject().put("type", "answer").put("sdp", answerSdp).toString()
        assertEquals(answerSdp, CrealityWebRtcSignaling.decodeAnswer(plain))
        for (bad in listOf("", "%%%", Base64.encodeToString("{\"type\":\"offer\",\"sdp\":\"v=0\"}".toByteArray(), Base64.NO_WRAP), Base64.encodeToString("bukan json".toByteArray(), Base64.NO_WRAP))) {
            try {
                CrealityWebRtcSignaling.decodeAnswer(bad)
                fail("harus ditolak: $bad")
            } catch (_: CameraException) {
            }
        }
    }

    @Test
    fun mjpegFramesWithContentLength() {
        val r = MjpegReader(ByteArrayInputStream(stream(withLength = true)), "multipart/x-mixed-replace;boundary=boundarydonotcross")
        assertArrayEquals(jpeg(1), r.next())
        assertArrayEquals(jpeg(2), r.next())
        assertArrayEquals(jpeg(3), r.next())
        assertNull(r.next())
    }

    @Test
    fun mjpegFramesWithoutLengthSkipEmbeddedEoi() {
        val r = MjpegReader(ByteArrayInputStream(stream(withLength = false, boundary = "frame")), "multipart/x-mixed-replace; boundary=\"--frame\"")
        assertArrayEquals(jpeg(1), r.next())
        assertArrayEquals(jpeg(2), r.next())
        assertArrayEquals(jpeg(3), r.next())
        assertNull(r.next())
        assertEquals("frame", MjpegReader.boundaryOf("multipart/x-mixed-replace;boundary=--frame"))
        assertNull(MjpegReader.boundaryOf("image/jpeg"))
    }

    @Test
    fun mjpegTruncatedAndOversizedFramesFail() {
        val full = stream(withLength = true, frames = 1)
        val tail = "\r\n--boundarydonotcross--\r\n".length
        val cut = full.copyOf(full.size - tail - 4) // 4 byte terakhir JPEG hilang
        try {
            MjpegReader(ByteArrayInputStream(cut), "multipart/x-mixed-replace;boundary=boundarydonotcross").next()
            fail("frame terpotong harus gagal")
        } catch (_: EOFException) {
        }
        val huge = "--b\r\nContent-Type: image/jpeg\r\nContent-Length: 999999999\r\n\r\n".toByteArray()
        try {
            MjpegReader(ByteArrayInputStream(huge), "multipart/x-mixed-replace;boundary=b").next()
            fail("frame raksasa harus ditolak")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("terlalu besar"))
        }
    }

    private fun probe(webrtcPort: Int = server.port) =
        CameraProbe(client, "127.0.0.1", webrtcPort = webrtcPort, mjpegPort = server.port, moonrakerPort = server.port, frontendPorts = listOf(server.port))

    private fun closedPort(): Int = MockWebServer().run { start(); val p = port; shutdown(); p }

    @Test
    fun probeFindsWebRtcMjpegAndMoonrakerWebcam() = runBlocking {
        webcams = """{"result":{"webcams":[
            {"name":"nozzle","enabled":true,"service":"mjpegstreamer-adaptive","stream_url":"/webcam/?action=stream","snapshot_url":"/webcam/?action=snapshot"},
            {"name":"mati","enabled":false,"service":"mjpegstreamer","stream_url":"/off/?action=stream"},
            {"name":"rtc","enabled":true,"service":"webrtc-camerastreamer","stream_url":"/webcam/webrtc"}]}}"""
        val r = probe().probe(CameraMode.AUTO)
        val base = "http://127.0.0.1:${server.port}"
        assertEquals(
            listOf<CameraEndpoint>(
                CameraEndpoint.WebRtc("$base/call/webrtc_local"),
                CameraEndpoint.Mjpeg("$base/?action=stream", "$base/?action=snapshot", "port ${server.port}"),
                CameraEndpoint.Mjpeg("$base/webcam/?action=stream", "$base/webcam/?action=snapshot", "Moonraker · nozzle"),
            ),
            r.endpoints,
        )
        assertEquals(listOf(CameraEndpoint.WebRtc("$base/call/webrtc_local")), probe().probe(CameraMode.WEBRTC).endpoints)
        assertTrue(probe().probe(CameraMode.MJPEG).endpoints.none { it is CameraEndpoint.WebRtc })
    }

    @Test
    fun closedWebRtcPortIsExplained() = runBlocking {
        val r = probe(webrtcPort = closedPort()).probe(CameraMode.WEBRTC)
        assertTrue(r.endpoints.isEmpty())
        assertTrue(r.notes.single().contains("tertutup"))
    }

    @Test
    fun controllerFallsBackThroughCandidates() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val prefs = PrinterPrefs(RuntimeEnvironment.getApplication())
        val cam = CameraController(scope, prefs, client) { c, h ->
            CameraProbe(c, h, webrtcPort = server.port, mjpegPort = server.port, moonrakerPort = server.port, frontendPorts = listOf(server.port))
        }
        fun waitState(pred: (CameraState) -> Boolean): CameraState {
            val end = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < end) {
                Snapshot.sendApplyNotifications()
                val s = cam.state
                if (pred(s)) return s
                Thread.sleep(20)
            }
            fail("status kamera tidak berubah: ${cam.state}")
            error("unreachable")
        }
        cam.start("bukan alamat!")
        assertTrue(cam.state is CameraState.Failed)

        cam.start("127.0.0.1")
        val first = waitState { it is CameraState.Live } as CameraState.Live
        assertTrue(first.endpoint is CameraEndpoint.WebRtc)
        cam.streamFailed(first.session - 1, "laporan lama") // diabaikan
        assertEquals(first, cam.state)
        cam.streamFailed(first.session, "tidak ada video dalam 15 detik")
        val second = cam.state as CameraState.Live
        assertTrue(second.endpoint is CameraEndpoint.Mjpeg)
        cam.streamFailed(second.session, "Stream berakhir.")
        val failed = cam.state as CameraState.Failed
        assertTrue(failed.message.contains("tidak ada video dalam 15 detik"))
        assertTrue(failed.message.contains("Stream berakhir."))

        cam.chooseMode(CameraMode.MJPEG, "127.0.0.1")
        assertEquals("MJPEG", prefs.cameraMode)
        val mj = waitState { it is CameraState.Live } as CameraState.Live
        assertTrue(mj.endpoint is CameraEndpoint.Mjpeg)
        cam.stop()
        assertEquals(CameraState.Off, cam.state)
        scope.cancel()
    }

    /** Penyebab force close 1.3.0: isi respons dibaca di thread pemanggil (thread utama). */
    @Test
    fun probeAndSignalingReadResponsesOffTheCallingThread() = runBlocking {
        val readers = java.util.Collections.synchronizedList(ArrayList<String>())
        val watched = client.newBuilder().eventListener(object : EventListener() {
            override fun responseBodyEnd(call: Call, byteCount: Long) {
                readers += Thread.currentThread().name
            }
        }).build()
        webcams = """{"result":{"webcams":[{"name":"nozzle","enabled":true,"service":"mjpegstreamer","stream_url":"/webcam/?action=stream","snapshot_url":"/webcam/?action=snapshot"}]}}"""
        val caller = Thread.currentThread().name
        val r = CameraProbe(watched, "127.0.0.1", webrtcPort = server.port, mjpegPort = server.port, moonrakerPort = server.port, frontendPorts = listOf(server.port))
            .probe(CameraMode.AUTO)
        assertTrue(r.endpoints.any { it is CameraEndpoint.Mjpeg && it.label.contains("nozzle") })
        CrealityWebRtcSignaling.exchange(watched, server.url("/call/webrtc_local").toString(), "v=0\r\n")
        assertTrue("respons harus terbaca", readers.size >= 2)
        assertTrue("dibaca di $readers, pemanggil $caller", readers.none { it == caller })
    }

    private fun controller(): Pair<CameraController, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val prefs = PrinterPrefs(RuntimeEnvironment.getApplication())
        val cam = CameraController(scope, prefs, client) { c, h ->
            CameraProbe(c, h, webrtcPort = server.port, mjpegPort = server.port, moonrakerPort = server.port, frontendPorts = listOf(server.port))
        }
        return cam to scope
    }

    private fun CameraController.await(pred: (CameraState) -> Boolean): CameraState {
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) {
            Snapshot.sendApplyNotifications()
            if (pred(state)) return state
            Thread.sleep(20)
        }
        fail("status kamera tidak berubah: $state")
        error("unreachable")
    }

    @Test
    fun playingStreamIsReconnectedBeforeFallingBack() {
        val (cam, scope) = controller()
        cam.start("127.0.0.1")
        var live = cam.await { it is CameraState.Live } as CameraState.Live
        val endpoint = live.endpoint
        repeat(CameraController.MAX_RECONNECTS) { n ->
            cam.streamFailed(live.session, "video terputus", wasPlaying = true)
            assertTrue(cam.detail!!.contains("${n + 1}/${CameraController.MAX_RECONNECTS}"))
            val prev = live.session
            live = cam.await { it is CameraState.Live && it.session != prev } as CameraState.Live
            assertEquals("sumber yang sama disambung ulang", endpoint, live.endpoint)
        }
        cam.streamFailed(live.session, "video terputus", wasPlaying = true)
        val next = cam.state
        assertTrue("setelah batas, pindah ke kandidat berikutnya: $next", next !is CameraState.Live || next.endpoint != endpoint)
        cam.stop()
        scope.cancel()
    }

    @Test
    fun cameraStartsWhenPrinterConnectsUnlessTurnedOff() {
        val (cam, scope) = controller()
        cam.chooseAutoStart(false)
        cam.onPrinterConnected("127.0.0.1")
        assertEquals(CameraState.Off, cam.state)

        cam.chooseAutoStart(true)
        cam.onPrinterConnected("127.0.0.1")
        cam.await { it is CameraState.Live }

        cam.stop() // pengguna mematikan kamera: sambungan ulang printer tidak menyalakannya lagi
        cam.onPrinterConnected("127.0.0.1")
        assertEquals(CameraState.Off, cam.state)

        cam.onPrinterDisconnected() // putus lalu sambung lagi: nyala otomatis berlaku lagi
        cam.onPrinterConnected("127.0.0.1")
        cam.await { it is CameraState.Live }
        cam.stop()

        val prefs = PrinterPrefs(RuntimeEnvironment.getApplication())
        assertTrue(prefs.cameraAuto)
        assertNull(cam.compat)
        cam.compatDetected()
        assertEquals(true, cam.compat)
        assertEquals(true, prefs.cameraCompat)
        cam.chooseCompat(false)
        cam.compatDetected() // pilihan pengguna "mati" tidak ditimpa deteksi
        assertEquals(false, cam.compat)
        cam.chooseCompat(null)
        assertNull(PrinterPrefs(RuntimeEnvironment.getApplication()).cameraCompat)
        assertFalse(cam.fullscreen)
        scope.cancel()
    }
}
