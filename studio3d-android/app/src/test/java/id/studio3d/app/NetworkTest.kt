package id.studio3d.app

import id.studio3d.app.agents.AgentException
import id.studio3d.app.agents.Brief
import id.studio3d.app.agents.FreeBrain
import id.studio3d.app.agents.Gemini
import id.studio3d.app.agents.PausedException
import id.studio3d.app.agents.SpokenWord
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
        val out = api.publish(Post(video(), script, "public")) { committed = true }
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
        val out = TikTokApi(Http(), secrets, url(), 1).publish(Post(video(), script, "public")) {}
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
        val e = runCatching { api.publish(Post(video(), script, "public")) { fail("tidak boleh lanjut") } }.exceptionOrNull() as SocialException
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
        val out = InstagramApi(MetaGraph(Http(), meta, url()), meta, 1).publish(Post(video(), script, "public")) { assertEquals(2, polls) }
        assertEquals("m1", out.id); assertEquals("https://ig/r/1", out.url)
        seen.first { it.first.path == "/rup" }.first.run { assertEquals("1000", getHeader("file_size")); assertEquals("OAuth PT", getHeader("Authorization")) }
    }

    @Test fun `facebook start upload finish`() = runBlocking {
        serve { p, _ -> when {
            p == "/pg/video_reels" -> ok("""{"video_id":"v1","upload_url":"${url("/rup")}","success":true}""")
            p == "/rup" -> ok("""{"success":true}""")
            else -> ok("""{"status":{"video_status":"ready","publishing_phase":{"status":"complete"}}}""")
        } }
        val out = FacebookApi(MetaGraph(Http(), meta, url()), meta, 1).publish(Post(video(), script, "private")) {}
        assertEquals("v1", out.id); assertTrue(seen.any { "upload_phase=finish" in it.second && "video_state=DRAFT" in it.second })
    }

    @Test fun `konten afiliasi diberi label iklan resmi`() = runBlocking {
        serve { p, _ -> when {
            p == "/token" -> ok("""{"access_token":"T","expires_in":3600}""")
            p.startsWith("/upload") -> ok("{}").setHeader("Location", url("/sesi"))
            else -> ok("""{"id":"vid"}""")
        } }
        YouTubeApi(Http(), MemorySecrets(SecretKeys.YT_ID to "i", SecretKeys.YT_SECRET to "s", SecretKeys.YT_REFRESH to "r"), url(), url()).publish(Post(video(), script, "public", ad = true)) {}
        assertTrue(seen[1].first.path!!.contains("paidProductPlacementDetails")); assertTrue("\"hasPaidProductPlacement\":true" in seen[1].second)
    }

    private fun model(id: String, created: Int, extra: String = "", params: String = "\"response_format\"") =
        """{"id":"$id","created":$created,"context_length":131072,"architecture":{"output_modalities":["text"]},"pricing":{"prompt":"0","completion":"0"$extra},"supported_parameters":[$params]}"""
    private val catalog get() = """{"data":[${listOf(
        model("a/lama:free", 1), model("b/baru:free", 9), model("c/skema:free", 2, params = "\"response_format\",\"structured_outputs\""),
        model("d/berbayar:free", 99, ",\"request\":\"0.04\""), model("e/kecil-3b:free", 98), model("~f/alias:free", 97), model("openrouter/free", 96), model("g/tanpa-label", 95),
    ).joinToString()}]}"""
    private fun answer(text: String) = ok("""{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive(text)}},"finish_reason":"stop"}]}""")
    private fun store() = Store(File(tmp.root, "s.json"))
    private fun brain(store: Store) = FreeBrain(Http(), MemorySecrets(SecretKeys.OPENROUTER to "sk-or"), store, url())
    private fun modelsAsked() = seen.filter { "chat" in it.first.path!! }.map { AppJson.parseToJsonElement(it.second)["model"].text }

    @Test fun `hanya model yang benar-benar gratis, yang mendukung skema didahulukan`() {
        assertEquals(listOf("c/skema:free", "b/baru:free", "a/lama:free", "openrouter/free"), FreeBrain.freeModels(AppJson.parseToJsonElement(catalog)).map { it.id })
    }

    @Test fun `model gratis yang gagal diganti berikutnya sampai berhasil`() = runBlocking {
        serve { p, b -> when {
            "models" in p -> ok(catalog)
            "c/skema" in b -> ok("""{"error":{"code":429,"message":"Provider returned error"}}""").setResponseCode(429)
            "b/baru" in b -> ok("""{"choices":[{"error":{"code":502,"message":"mati"},"finish_reason":"error"}]}""")
            "a/lama" in b -> answer("Maaf, saya tidak bisa")
            else -> answer("<think>{x}</think>Ini:\n```json\n{\"ideaNumber\":2,\"brief\":\"b\"}\n```")
        } }
        val s = store(); val b = brain(s)
        assertEquals(Brief(2, "b"), b.decide("sys", "halo", Brief.serializer()))
        assertEquals(listOf("c/skema:free", "b/baru:free", "a/lama:free", "openrouter/free"), modelsAsked())
        assertEquals("json_schema", AppJson.parseToJsonElement(seen[1].second)["response_format"]["type"].text)
        assertEquals("Bearer sk-or", seen[1].first.getHeader("Authorization"))
        assertEquals("openrouter/free", s.state.value.ai.lastModel); assertEquals(3, s.state.value.ai.switches)
        b.decide("sys", "lagi", Brief.serializer())
        assertEquals("model yang baru gagal diistirahatkan", "openrouter/free", modelsAsked().last())
        assertEquals(1, seen.count { "models" in it.first.path!! })
    }

    @Test fun `jawaban yang ditolak pemeriksa memicu model lain`() = runBlocking {
        serve { p, b -> if ("models" in p) ok(catalog) else answer("""{"ideaNumber":${if ("c/skema" in b) 0 else 3},"brief":"b"}""") }
        assertEquals(3, brain(store()).decide("s", "x", Brief.serializer()) { require(it.ideaNumber > 0) }.ideaNumber)
    }

    @Test fun `jatah harian habis ditunda sampai jamnya tanpa mencoba model lain`() = runBlocking {
        val reset = System.currentTimeMillis() + 7_000_000
        serve { p, _ -> if ("models" in p) ok(catalog) else ok("""{"error":{"code":429,"message":"Rate limit exceeded: free-models-per-day","metadata":{"headers":{"X-RateLimit-Reset":"$reset"}}}}""").setResponseCode(429) }
        val s = store(); val b = brain(s)
        assertTrue(runCatching { b.decide("s", "x", Brief.serializer()) }.exceptionOrNull() is PausedException)
        assertEquals(1, modelsAsked().size); assertEquals(reset, s.state.value.ai.blockedUntil); assertFalse(b.available)
    }

    @Test fun `semua model gagal ditunda, kunci salah langsung dijelaskan`() = runBlocking {
        var code = 503
        serve { p, _ -> if ("models" in p) ok(catalog) else ok("""{"error":{"code":$code,"message":"x"}}""").setResponseCode(code) }
        assertTrue(runCatching { brain(store()).decide("s", "x", Brief.serializer()) }.exceptionOrNull() is PausedException)
        code = 401
        val e = runCatching { brain(Store(File(tmp.root, "t.json"))).decide("s", "x", Brief.serializer()) }.exceptionOrNull()
        assertTrue((e as AgentException).message!!.contains("ditolak"))
    }

    @Test fun `suara gemini pindah model saat jatah habis`() = runBlocking {
        val wav = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        serve { _, b ->
            if ("lite" !in b) ok("""{"error":{"code":429,"message":"quota"}}""").setResponseCode(429)
            else ok("""{"steps":[{"type":"thought"},{"type":"model_output","content":[{"type":"audio","data":"$wav"}]}]}""")
        }
        assertArrayEquals(byteArrayOf(1, 2, 3), Gemini(Http(), MemorySecrets(SecretKeys.GEMINI to "g"), url()).speak("halo", "Puck", "ceria"))
        val body = AppJson.parseToJsonElement(seen.last().second)
        assertEquals("Puck", body["generation_config"]["speech_config"][0]["voice"].text); assertEquals("audio", body["response_format"]["type"].text)
        assertEquals("ceria", body["input"][0]["content"][0]["annotations"][0]["style"].text); assertEquals("g", seen.last().first.getHeader("x-goog-api-key"))
    }

    @Test fun `transkrip mengunggah, membaca waktu kata, lalu menghapus berkas`() = runBlocking {
        serve { p, _ -> when {
            p.startsWith("/upload") -> ok("{}").setHeader("X-Goog-Upload-URL", url("/sesi"))
            p == "/sesi" -> ok("""{"file":{"name":"files/abc","uri":"https://g/files/abc"}}""")
            p.endsWith("interactions") -> ok("""{"steps":[{"type":"model_output","content":[{"type":"text","text":"Halo","annotations":[{"type":"word_info","text":"Halo","start_offset":"0.100s","end_offset":"0.400s"}]}]}]}""")
            else -> ok("{}")
        } }
        assertEquals(listOf(SpokenWord("Halo", 0.1, 0.4)), Gemini(Http(), MemorySecrets(SecretKeys.GEMINI to "g"), url()).transcribe(video(), "audio/m4a", listOf("id-ID")))
        assertEquals("DELETE", seen.last().first.method); assertEquals("/v1beta/files/abc", seen.last().first.path)
        assertTrue("https://g/files/abc" in seen[2].second)
    }
}
