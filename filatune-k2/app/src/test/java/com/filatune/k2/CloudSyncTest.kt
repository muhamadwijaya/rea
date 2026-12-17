package com.filatune.k2

import com.filatune.k2.backend.cloud.DriveException
import com.filatune.k2.backend.cloud.DriveFile
import com.filatune.k2.backend.cloud.DriveRest
import com.filatune.k2.backend.cloud.DriveStore
import com.filatune.k2.backend.cloud.HistorySync
import com.filatune.k2.backend.cloud.LiveFeed
import com.filatune.k2.backend.cloud.LivePublishGate
import com.filatune.k2.backend.history.HistorySummary
import com.filatune.k2.backend.history.PrintHistory
import com.filatune.k2.backend.model.ResultOption
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterStatus
import com.filatune.k2.backend.slicer.SampleModels
import com.filatune.k2.backend.slicer.SliceParams
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Riwayat cetak yang sama di dua HP lewat Google Drive akun, dan siaran live ke HP lain. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CloudSyncTest {
    private val tmp: File = Files.createTempDirectory("cloud").toFile()
    private val summary = HistorySummary("Hyper PLA", "Standard", 3725.0, 12.4, 100, 0.2, "15% Gyroid", 20.0, 20.0, 20.0)
    private val params = SliceParams(
        filamentId = "hyper-petg", nozzle = 0.4, option = ResultOption.STANDARD,
        temps = com.filatune.k2.backend.model.TempOverride.NONE, support = com.filatune.k2.backend.slicer.SupportOptions(),
        brim = com.filatune.k2.backend.slicer.BrimMode.ON, infill = null, infillPercent = 20,
        surface = com.filatune.k2.backend.slicer.SurfaceOptions(), tune = com.filatune.k2.backend.slicer.TuneOptions(),
        scalePercent = 100.0, orientation = com.filatune.k2.backend.slicer.Orientation.NONE,
    )

    /** Google Drive di memori (folder data aplikasi satu akun). */
    private class FakeDrive : DriveStore {
        val files = LinkedHashMap<String, Pair<String, ByteArray>>()
        var next = 0
        var failUploads = false
        override suspend fun list() = files.map { (id, f) -> DriveFile(id, f.first, f.second.size.toLong()) }
        override suspend fun upload(name: String, file: File, progress: (Float) -> Unit): String {
            if (failUploads) throw DriveException("offline")
            val id = "f${next++}"
            files[id] = name to file.readBytes()
            return id
        }
        override suspend fun download(id: String, out: File, progress: (Float) -> Unit) {
            out.writeBytes(files[id]?.second ?: throw DriveException("404", 404))
        }
        override suspend fun delete(id: String) { files.remove(id) }
    }

    private fun phone(name: String, drive: DriveStore): Pair<PrintHistory, HistorySync> {
        val h = PrintHistory(File(tmp, "$name/history"))
        return h to HistorySync(h, drive, File(tmp, "$name/work"))
    }

    private fun save(h: PrintHistory, gcodeText: String): String {
        val g = File(tmp, "g-${System.nanoTime()}.gcode").apply { writeText(gcodeText) }
        return h.save(SampleModels.twoColorCube(), params, summary, g, "kubus.gcode", byteArrayOf(1, 2, 3), printed = true).id
    }

    @Test
    fun historyAppearsOnOtherPhoneAndDeletesFollow() = runBlocking {
        val drive = FakeDrive()
        val (a, syncA) = phone("a", drive)
        val (b, syncB) = phone("b", drive)
        val id = save(a, ";FLAVOR:Klipper\nG1 X1 Y1\n".repeat(1000))

        assertEquals(1, syncA.sync().uploaded)
        assertEquals(1, drive.files.size)
        val r = syncB.sync()
        assertEquals(1, r.downloaded)
        val got = b.get(id)!!
        // Parameter, ringkasan, model berwarna, gambar & G-code sama persis.
        assertEquals(PrintHistory.encode(params).toString(), PrintHistory.encode(got.params).toString())
        assertEquals(summary, got.summary)
        assertArrayEquals(a.get(id)!!.gcodeFile.readBytes(), got.gcodeFile.readBytes())
        assertArrayEquals(byteArrayOf(1, 2, 3), got.thumbFile.readBytes())
        assertEquals(2, b.loadMesh(got).colors!!.palette.size)
        // Sinkron ulang tidak mengunggah/mengunduh lagi.
        assertEquals(0, syncA.sync().let { it.uploaded + it.downloaded })
        assertEquals(0, syncB.sync().let { it.uploaded + it.downloaded })

        // Dihapus di HP B → hilang dari akun → hilang di HP A.
        assertTrue(b.delete(id))
        assertEquals(1, syncB.sync().deletedInCloud)
        assertTrue(drive.files.isEmpty())
        assertEquals(1, syncA.sync().deletedHere)
        assertNull(a.get(id))
        assertTrue(syncA.sync().failures.isEmpty())
    }

    @Test
    fun offlineChangesCatchUpAndDeletedEntriesStayDeleted() = runBlocking {
        val drive = FakeDrive()
        val (a, syncA) = phone("a", drive)
        val (b, syncB) = phone("b", drive)
        val keep = save(a, "G1 X1\n")
        val gone = save(a, "G1 X2\n")
        syncA.sync()
        syncB.sync()
        // HP A offline: hapus satu entri, unggahan baru gagal.
        drive.failUploads = true
        assertTrue(a.delete(gone))
        val later = save(a, "G1 X3\n")
        val offline = syncA.sync()
        assertEquals(1, offline.failures.size)
        assertEquals(1, offline.deletedInCloud)
        // Entri yang dihapus tidak diunduh lagi; yang gagal diunggah dicoba lagi.
        drive.failUploads = false
        assertEquals(1, syncA.sync().uploaded)
        assertNull(a.get(gone))
        syncB.sync()
        assertEquals(setOf(keep, later), b.list().map { it.id }.toSet())
    }

    @Test
    fun bundleOnlyAcceptsHistoryFiles() {
        val (h, _) = phone("z", FakeDrive())
        val zip = File(tmp, "evil.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("../../escape.txt")); z.write(1); z.closeEntry()
        }
        assertTrue(runCatching { h.installBundle("x1", zip, "f") }.isFailure)
        assertTrue(File(tmp, "z").walk().none { it.name == "escape.txt" })
        assertTrue(h.list().isEmpty())
        assertNull(HistorySync.entryId("../h-x.zip"))
        assertEquals("1700-5", HistorySync.entryId("h-1700-5.zip"))
    }

    @Test
    fun driveRestUploadsResumableListsDownloadsAndRefreshesToken() = runBlocking {
        val server = MockWebServer()
        val stored = HashMap<String, ByteArray>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (request.getHeader("Authorization") == "Bearer old") return MockResponse().setResponseCode(401)
                return when {
                    request.method == "POST" && path.startsWith("/upload/files?uploadType=resumable") -> {
                        assertTrue(request.body.readUtf8().contains("appDataFolder"))
                        MockResponse().setHeader("Location", server.url("/session/1").toString())
                    }
                    request.method == "PUT" && path == "/session/1" -> {
                        stored["id1"] = request.body.readByteArray()
                        MockResponse().setBody("""{"id":"id1"}""")
                    }
                    request.method == "GET" && path.startsWith("/api/files?") -> {
                        assertTrue(path.contains("spaces=appDataFolder"))
                        MockResponse().setBody("""{"files":[{"id":"id1","name":"h-1.zip","size":"4"}]}""")
                    }
                    request.method == "GET" && path == "/api/files/id1?alt=media" -> MockResponse().setBody(Buffer().write(stored["id1"]!!))
                    request.method == "DELETE" && path == "/api/files/gone" -> MockResponse().setResponseCode(404)
                    else -> MockResponse().setResponseCode(500)
                }
            }
        }
        server.start()
        var refreshed = 0
        val drive = DriveRest(
            OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build(),
            token = { refresh -> if (refresh) { refreshed++; "new" } else "old" },
            api = server.url("/api/"),
            upload = server.url("/upload/"),
        )
        val src = File(tmp, "up.bin").apply { writeBytes(byteArrayOf(9, 8, 7, 6)) }
        assertEquals("id1", drive.upload("h-1.zip", src))
        assertEquals(listOf(DriveFile("id1", "h-1.zip", 4)), drive.list())
        val out = File(tmp, "down.bin")
        drive.download("id1", out)
        assertArrayEquals(byteArrayOf(9, 8, 7, 6), out.readBytes())
        drive.delete("gone") // sudah tidak ada = berhasil
        assertTrue(refreshed > 0)
        server.shutdown()
    }

    @Test
    fun liveFeedRoundTripsAndPublishingIsThrottled() {
        val s = PrinterStatus(PrintState.PRINTING, "kubus.gcode", 42, 17, 120, 220.0, 220.0, 60.0, 60.0, 600, 1200, "K2 Pro")
        val f = LiveFeed("p1", "K2 Rumah", "dev", "Xiaomi", s, 10.0, 20.0, 3.4, 150.0, 123456, "h1", "f1", sentAt = 1000)
        val back = LiveFeed.decode("p1", LiveFeed.encode(f), serverAt = 2000)!!
        assertEquals(f.copy(serverAt = 2000), back)
        assertTrue(back.fresh(2000 + LiveFeed.STALE_MS))
        assertTrue(!back.fresh(2001 + LiveFeed.STALE_MS))
        assertEquals(123456L, back.motion(5)!!.filePosition)
        assertNull(LiveFeed.decode("x", mapOf("state" to "???"), null))

        val gate = LivePublishGate()
        assertTrue(gate.shouldSend(0, s))
        assertTrue(!gate.shouldSend(1000, s))
        assertTrue(gate.shouldSend(LivePublishGate.ACTIVE_MS, s))
        // Layer berubah → langsung dikirim.
        assertTrue(gate.shouldSend(LivePublishGate.ACTIVE_MS + 10, s.copy(layer = 18)))
    }
}
