package com.filatune.k2

import com.filatune.k2.backend.printer.CrealityLink
import com.filatune.k2.backend.printer.HostInput
import com.filatune.k2.backend.printer.MoonrakerLink
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterException
import com.filatune.k2.backend.printer.PrinterLinks
import com.filatune.k2.backend.printer.PrinterProtocol
import com.filatune.k2.backend.printer.remoteGcodeName
import java.io.File
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Simulasi printer di MockWebServer: memeriksa bentuk pesan yang dikirim aplikasi. Bukan bukti perilaku printer asli. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrinterLinkTest {

    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
    private val wsIn = LinkedBlockingQueue<String>()
    private val uploads = LinkedBlockingQueue<RecordedRequest>()
    @Volatile private var printerSocket: WebSocket? = null

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.getHeader("Upgrade") == "websocket" -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            printerSocket = webSocket
                            webSocket.send("""{"state":0,"nozzleTemp":"24.5","bedTemp0":"23.0","model":"K2 Pro"}""")
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            wsIn.add(text)
                            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                            val p = o.optJSONObject("params") ?: return
                            if (p.has("reqGcodeFile")) {
                                webSocket.send(
                                    """{"retGcodeFileInfo":{"fileInfo":"/mnt/UDISK/printer_data/gcodes/lama.gcode:lama.gcode:10:5:60:100:;""" +
                                        """/mnt/UDISK/printer_data/gcodes/kubus.gcode:kubus.gcode:20:100:300:1000:"}}""",
                                )
                            }
                            if (p.has("opGcodeFile")) {
                                webSocket.send("""{"state":1,"printFileName":"/mnt/UDISK/printer_data/gcodes/kubus.gcode","printProgress":0,"layer":1,"TotalLayer":100}""")
                            }
                        }
                    })
                    path.startsWith("/upload/") -> { uploads.add(request); MockResponse().setBody("""{"code":0}""") }
                    path == "/server/info" -> MockResponse().setBody("""{"result":{"klippy_state":"ready","moonraker_version":"v0.9"}}""")
                    path.startsWith("/printer/objects/query") -> MockResponse().setBody(
                        """{"result":{"status":{"print_stats":{"state":"printing","filename":"kubus.gcode","print_duration":100.0,"info":{"current_layer":10,"total_layer":100}},""" +
                            """"extruder":{"temperature":219.6,"target":220.0},"heater_bed":{"temperature":50.1,"target":50.0},"display_status":{"progress":0.25}}}}""",
                    )
                    path == "/server/files/upload" -> { uploads.add(request); MockResponse().setBody("""{"result":{"item":{"path":"kubus.gcode"}}}""") }
                    path.startsWith("/printer/print/") -> { uploads.add(request); MockResponse().setBody("""{"result":"ok"}""") }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun gcode(): File = Files.createTempFile("kubus", ".gcode").toFile().apply { writeText(";test\nG1 X1 Y1\n") }

    @Test
    fun crealityUploadStartAndControl() = runBlocking {
        val link = CrealityLink("127.0.0.1", client, httpPort = server.port, wsPort = server.port)
        link.connect()
        val st = withTimeout(5_000) { link.status.first { it.state == PrintState.IDLE } }
        assertEquals(24.5, st.nozzle!!, 1e-9)
        assertEquals("K2 Pro", st.model)

        var last = 0f
        val name = link.upload(gcode(), "kubus", onProgress = { last = it })
        assertEquals("kubus.gcode", name)
        assertEquals(1f, last, 1e-6f)
        val up = uploads.poll(5, TimeUnit.SECONDS)!!
        assertEquals("/upload/kubus.gcode", up.path)
        val body = up.body.readUtf8()
        assertTrue(body.contains("name=\"file\"; filename=\"kubus.gcode\"") && body.contains("G1 X1 Y1"))

        val res = link.startPrint(name)
        assertEquals("/mnt/UDISK/printer_data/gcodes/kubus.gcode", res.remotePath)
        assertTrue(res.confirmed)
        val sent = generateSequence { wsIn.poll() }.toList()
        assertTrue(sent.contains("""{"method":"get","params":{"reqGcodeFile":1}}"""))
        assertTrue(sent.contains("""{"method":"set","params":{"opGcodeFile":"printprt:/mnt/UDISK/printer_data/gcodes/kubus.gcode"}}"""))
        assertEquals("kubus.gcode", link.status.value.fileName)

        link.pause(); link.resume(); link.stop()
        val ctl = (1..3).map { wsIn.poll(5, TimeUnit.SECONDS) }
        assertEquals(
            listOf("""{"method":"set","params":{"pause":1}}""", """{"method":"set","params":{"pause":0}}""", """{"method":"set","params":{"stop":1}}"""),
            ctl,
        )

        // Detak jantung printer dijawab "ok".
        printerSocket!!.send("""{"ModeCode":"heart_beat","msg":"2026-12-15 10:00:00"}""")
        assertEquals("ok", wsIn.poll(5, TimeUnit.SECONDS))
        link.close()
        assertEquals(PrintState.OFFLINE, link.status.value.state)
    }

    @Test
    fun crealityFindsPathOrFallsBack() {
        val listing = JSONObject("""{"fileInfo":"/usr/data/printer_data/gcodes:a.gcode:1:2:3:4:;/x/y/b.gcode:b.gcode:1"}""")
        assertEquals("/usr/data/printer_data/gcodes/a.gcode", CrealityLink.findPath(listing, "a.gcode"))
        assertEquals("/x/y/b.gcode", CrealityLink.findPath(listing, "b.gcode"))
        assertNull(CrealityLink.findPath(listing, "c.gcode"))
    }

    @Test
    fun moonrakerFlow() = runBlocking {
        val link = MoonrakerLink("127.0.0.1", client, port = server.port, pollMs = 60_000)
        link.connect()
        val st = link.status.value
        assertEquals(PrintState.PRINTING, st.state)
        assertEquals(25, st.progress)
        assertEquals(10, st.layer)
        assertEquals(300L, st.remainingSec)
        assertEquals(220.0, st.nozzleTarget!!, 1e-9)

        link.upload(gcode(), "kubus.gcode")
        val up = uploads.poll(5, TimeUnit.SECONDS)!!
        val body = up.body.readUtf8()
        assertTrue(body.contains("name=\"root\"") && body.contains("gcodes") && body.contains("filename=\"kubus.gcode\""))
        link.stop()
        assertEquals("/printer/print/cancel", uploads.poll(5, TimeUnit.SECONDS)!!.path)
        link.close()
    }

    @Test
    fun detectPrefersCrealityThenMoonraker() = runBlocking {
        val creality = PrinterLinks.detect("127.0.0.1:${server.port}", client)
        // Port khusus diteruskan ke HTTP; WebSocket tetap 9999 sehingga Creality gagal di sini dan Moonraker yang menjawab.
        assertEquals(PrinterProtocol.MOONRAKER, creality.protocol)
        creality.close()
        try {
            PrinterLinks.detect("127.0.0.1:1", client); throw AssertionError("harus gagal")
        } catch (e: PrinterException) {
            assertTrue(e.message!!.contains("tidak ditemukan"))
        }
    }

    @Test
    fun hostAndFileNamesAreSanitized() {
        assertEquals(HostInput("192.168.1.50", null), HostInput.parse(" http://192.168.1.50/ "))
        assertEquals(HostInput("k2pro.local", 8080), HostInput.parse("k2pro.local:8080"))
        assertNull(HostInput.parse("192.168.1.50:99999"))
        assertNull(HostInput.parse("bad host"))
        assertNull(HostInput.parse(""))
        assertEquals("Kubus_kalibrasi_v2.gcode", remoteGcodeName("Kubus kalibrasi (v2)"))
        assertEquals("a.b.gcode", remoteGcodeName("../a.b.gcode"))
        assertEquals("filatune.gcode", remoteGcodeName("***"))
    }
}
