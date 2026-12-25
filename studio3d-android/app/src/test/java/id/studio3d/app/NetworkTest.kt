package id.studio3d.app

import id.studio3d.app.agents.AgentException
import id.studio3d.app.agents.Brief
import id.studio3d.app.agents.BudgetException
import id.studio3d.app.agents.ClaudeBrain
import id.studio3d.app.core.*
import id.studio3d.app.social.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Klien asli melawan server tiruan: memeriksa bentuk permintaan yang benar-benar terkirim. */
class NetworkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val seen = mutableListOf<Pair<RecordedRequest, String>>()
    private val script = Script("Judul", "Halo", listOf("fakta", "#3d"), listOf("a"))
    private fun video() = tmp.newFile().apply { writeBytes(ByteArray(1000)) }

    private fun serve(reply: (String, String) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                synchronized(seen) { seen += request to body }
                return reply(request.path!!, body)
            }
        }
        server.start()
    }
    private fun ok(json: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(json)
    private fun url(path: String = "") = server.url("/").toString().trimEnd('/') + path
    @After fun stop() = server.shutdown()

    @Test fun `youtube mengunggah bertahap dan melaporkan privasi yang dipaksa`() = runBlocking {
        serve { p, _ -> when {
            p == "/token" -> ok("""{"access_token":"T","expires_in":3600}""")
            p.startsWith("/upload") -> ok("{}").setHeader("Location", url("/sesi"))
            else -> ok("""{"id":"vid","status":{"privacyStatus":"private"}}""")
        } }
        var committed = false
        val api = YouTubeApi(Http(), MemorySecrets(SecretKeys.YT_ID to "i", SecretKeys.YT_SECRET to "s", SecretKeys.YT_REFRESH to "r"), url(), url())
        val out = api.publish(video(), script, "public") { committed = true }
        assertEquals("vid", out.id); assertTrue(out.note!!.contains("private")); assertTrue(committed)
        assertTrue(seen[1].second.contains("\"privacyStatus\":\"public\"")); assertEquals("PUT", seen[2].first.method); assertEquals("Bearer T", seen[2].first.getHeader("Authorization"))
    }

    @Test fun `tiktok menyimpan refresh token baru dan mengambil id publik`() = runBlocking {
        serve { p, _ -> when {
            p.startsWith("/v2/oauth") -> ok("""{"access_token":"T","refresh_token":"baru","expires_in":86400}""")
            p.contains("creator_info") -> ok("""{"data":{"creator_username":"robo","privacy_level_options":["PUBLIC_TO_EVERYONE","SELF_ONLY"]},"error":{"code":"ok"}}""")
            p.contains("video/init") -> ok("""{"data":{"publish_id":"p1","upload_url":"${url("/up")}"},"error":{"code":"ok"}}""")
            p == "/up" -> MockResponse().setResponseCode(201)
            else -> ok("""{"data":{"status":"PUBLISH_COMPLETE","publicaly_available_post_id":[7123]},"error":{"code":"ok"}}""")
        } }
        val secrets = MemorySecrets(SecretKeys.TT_KEY to "k", SecretKeys.TT_SECRET to "s", SecretKeys.TT_REFRESH to "lama")
        val out = TikTokApi(Http(), secrets, url(), 1).publish(video(), script, "public") {}
        assertEquals("https://www.tiktok.com/@robo/video/7123", out.url); assertEquals("baru", secrets[SecretKeys.TT_REFRESH])
        assertEquals("bytes 0-999/1000", seen.first { it.first.path == "/up" }.first.getHeader("Content-Range"))
    }

    @Test fun `tiktok belum diaudit memberi petunjuk sebelum mengunggah`() = runBlocking {
        serve { p, _ -> when {
            p.startsWith("/v2/oauth") -> ok("""{"access_token":"T","expires_in":86400}""")
            p.contains("creator_info") -> ok("""{"data":{"privacy_level_options":["PUBLIC_TO_EVERYONE"]},"error":{"code":"ok"}}""")
            else -> ok("""{"error":{"code":"unaudited_client_can_only_post_to_private_accounts","message":"x"}}""").setResponseCode(403)
        } }
        val api = TikTokApi(Http(), MemorySecrets(SecretKeys.TT_KEY to "k", SecretKeys.TT_SECRET to "s", SecretKeys.TT_REFRESH to "r"), url(), 1)
        val e = runCatching { api.publish(video(), script, "public") { fail("tidak boleh lanjut") } }.exceptionOrNull() as SocialException
        assertTrue(e.message!!.contains("audit")); assertTrue(e.definite)
    }

    private val meta = MemorySecrets(SecretKeys.META_PAGE to "pg", SecretKeys.META_PAGE_TOKEN to "PT", SecretKeys.META_IG to "ig")

    @Test fun `instagram menunggu siap lalu menerbitkan`() = runBlocking {
        var polls = 0
        serve { p, _ -> when {
            p == "/ig/media" -> ok("""{"id":"c1","uri":"${url("/rup")}"}""")
            p == "/rup" -> ok("""{"success":true}""")
            p.startsWith("/c1") -> ok("""{"status_code":"${if (polls++ == 0) "IN_PROGRESS" else "FINISHED"}"}""")
            p == "/ig/media_publish" -> ok("""{"id":"m1"}""")
            else -> ok("""{"permalink":"https://ig/r/1"}""")
        } }
        val out = InstagramApi(MetaGraph(Http(), meta, url()), meta, 1).publish(video(), script, "public") { assertEquals(2, polls) }
        assertEquals("m1", out.id); assertEquals("https://ig/r/1", out.url)
        seen.first { it.first.path == "/rup" }.first.run { assertEquals("1000", getHeader("file_size")); assertEquals("OAuth PT", getHeader("Authorization")) }
    }

    @Test fun `facebook start upload finish`() = runBlocking {
        serve { p, _ -> when {
            p == "/pg/video_reels" -> ok("""{"video_id":"v1","upload_url":"${url("/rup")}","success":true}""")
            p == "/rup" -> ok("""{"success":true}""")
            else -> ok("""{"status":{"video_status":"ready","publishing_phase":{"status":"complete"}}}""")
        } }
        val out = FacebookApi(MetaGraph(Http(), meta, url()), meta, 1).publish(video(), script, "private") {}
        assertEquals("v1", out.id); assertTrue(seen.any { "upload_phase=finish" in it.second && "video_state=DRAFT" in it.second })
    }

    private fun claude(content: String, stop: String = "end_turn") = ok(
        """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","content":[$content],"stop_reason":"$stop","stop_sequence":null,"usage":{"input_tokens":1000,"output_tokens":500}}""",
    )
    private fun brain(store: Store) = ClaudeBrain(MemorySecrets(SecretKeys.CLAUDE to "sk-uji"), store, url())
    private fun store() = Store(File(tmp.root, "s.json"))

    @Test fun `claude mengirim skema dan mencatat biaya`() = runBlocking {
        serve { _, _ -> claude("""{"type":"text","text":"{\"ideaNumber\":2,\"brief\":\"b\"}"}""") }
        val s = store()
        assertEquals(Brief(2, "b"), brain(s).decide("sys", "halo", Brief.serializer()))
        val body = AppJson.parseToJsonElement(seen.single().second)
        assertEquals("claude-opus-5-6", body["model"].text); assertEquals("default", body["fallbacks"].text)
        assertEquals("json_schema", body["output_config"]["format"]["type"].text)
        assertEquals("integer", body["output_config"]["format"]["schema"]["properties"]["ideaNumber"]["type"].text)
        assertTrue("kunci aplikasi yang harus terkirim", seen.single().first.getHeader("Authorization") == "Bearer sk-uji")
        assertEquals(0.014, s.state.value.spend.usd, 1e-9)
    }

    @Test fun `riset web melanjutkan giliran yang dijeda`() = runBlocking {
        var n = 0
        serve { _, _ -> if (n++ == 0) claude("""{"type":"text","text":"setengah"}""", "pause_turn") else claude("""{"type":"text","text":"selesai"}""") }
        assertEquals("selesai", brain(store()).research("sys", "cari"))
        val second = AppJson.parseToJsonElement(seen[1].second)
        assertEquals("assistant", second["messages"][1]["role"].text)
        assertEquals("web_search_20260318", second["tools"][0]["type"].text)
    }

    @Test fun `penolakan, kunci salah, dan pagu biaya dijelaskan`() = runBlocking {
        serve { _, b -> if ("tolak" in b) claude("", "refusal") else ok("""{"type":"error","error":{"type":"authentication_error","message":"x"}}""").setResponseCode(401) }
        val s = store(); val b = brain(s)
        assertTrue((runCatching { b.decide("s", "tolak", Brief.serializer()) }.exceptionOrNull() as AgentException).message!!.contains("menolak"))
        assertTrue((runCatching { b.decide("s", "x", Brief.serializer()) }.exceptionOrNull() as AgentException).message!!.contains("Kunci API"))
        s.update { it.copy(company = it.company.copy(dailyBudgetUsd = 0.001)) }
        assertTrue(runCatching { b.decide("s", "x", Brief.serializer()) }.exceptionOrNull() is BudgetException)
    }
}
