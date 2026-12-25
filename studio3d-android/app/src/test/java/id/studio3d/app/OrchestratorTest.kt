package id.studio3d.app

import id.studio3d.app.agents.*
import id.studio3d.app.clip.*
import id.studio3d.app.core.*
import id.studio3d.app.social.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset

class OrchestratorTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_798_185_600_000L // 25 Des 2026 08.00 UTC
    private lateinit var store: Store
    private var verdicts = ArrayDeque<Verdict>()
    private var publishes = 0
    private val posts = mutableListOf<Post>()
    private var hero = ""
    private var built: Map<Int, String> = emptyMap()
    // 120 kata, satu kata per detik, kalimat tiap 10 kata.
    private val words = List(120) { SpokenWord(if (it % 10 == 9) "titik$it." else "kata$it", it.toDouble(), it + 0.8) }
    private val clips = FakeClips(words)
    private var onPublish: (() -> Unit) -> Published = { commit -> commit(); Published("id$publishes", "https://x/$publishes") }
    private val yt = Platform.YOUTUBE

    private val brain = FakeBrain { type, _ ->
        when (type) {
            "IdeaList" -> IdeaList(listOf(idea("A", 50), idea("B", 90)))
            "HourPlan" -> HourPlan((1..7).map { HourScore(it, 10, 90) }, "uji")
            "Brief" -> Brief(1, "brief")
            "Script" -> Script("Judul", "Caption", listOf("fakta"), listOf("Satu", "Dua"))
            "Storyboard" -> Storyboard(MusicMood.CERIA, List(2) { Shot("diubah", "", Setting3D.STUDIO, Move.DIAM, Mood.NETRAL, CameraMove.ORBIT, emptyList(), hero) })
            "Verdict" -> verdicts.removeFirstOrNull() ?: Verdict(true, "")
            "Learning" -> Learning(listOf("hook tanya"), emptyList(), "belajar", listOf(Hire("Gita", "Spesialis Meme", "meme", "tren meme")), emptyList())
            "Advice" -> Advice(listOf("pakai meme"))
            "Moments" -> Moments(listOf(Moment(1, 3, "Lemah", "c", listOf("a"), "", 40), Moment(5, 7, "Kuat", "c", listOf("a"), "", 90), Moment(6, 8, "Tumpang tindih", "c", listOf("a"), "", 80)))
            "ReportDraft" -> ReportDraft("Baik", listOf("a"), "b")
            else -> error(type)
        }
    }

    private fun idea(t: String, p: Int) = Idea(t, "", "", "", "", p)

    private val social = object : SocialApi {
        override val connected = true
        override suspend fun publish(post: Post, beforeCommit: () -> Unit): Published { publishes++; posts += post; return onPublish(beforeCommit) }
        override suspend fun metrics(jobs: List<Job>) = jobs.associate { it.remoteId!! to Metrics(100, 5, 1, 0, now) }
        override suspend fun account() = Account("Robo", 7)
    }

    private fun company() = Orchestrator(
        store, brain, { "tren" }, Platform.entries.associateWith { social },
        { job, _, _ -> File(tmp.root, job.id + ".mp4").apply { writeText("v") } }, clips, modeler = { built }, clock = { now }, zone = { ZoneOffset.UTC },
    )

    @Before fun setUp() { store = Store(File(tmp.root, "s.json")) { now } }
    private fun enable() = store.update { it.withChannel(yt) { c -> c.copy(settings = c.settings.copy(enabled = true)) } }
    private fun jobs() = store.state.value.jobs

    @Test fun `dari ide sampai tayang tepat di slotnya`() = runBlocking {
        enable()
        company().tick()
        val job = jobs().single()
        assertEquals(Stage.READY, job.stage)
        assertEquals("B", job.idea?.title)
        assertEquals("narasi mengikuti naskah", listOf("Satu", "Dua"), job.storyboard!!.shots.map { it.narration })
        assertEquals(0, publishes)
        now = job.slotAt
        company().tick()
        assertEquals(Stage.LIVE, jobs().first { it.id == job.id }.stage)
        assertEquals(1, publishes)
        assertNotNull(store.state.value.report)
        assertTrue(store.working.value.isEmpty())
    }

    @Test fun `channel mati tidak mengerjakan apa pun`() = runBlocking { company().tick(); assertTrue(jobs().isEmpty()); assertTrue(brain.prompts.isEmpty()) }

    @Test fun `editor meminta revisi lalu menyetujui`() = runBlocking {
        verdicts = ArrayDeque(listOf(Verdict(false, "hook lemah")))
        company().run { orderNow(yt); tick() }
        assertEquals(Stage.LIVE, jobs().single().stage)
        assertTrue(brain.prompts.any { "Catatan revisi dari editor: hook lemah" in it })
    }

    @Test fun `ditolak terus berakhir gagal tanpa tayang`() = runBlocking {
        verdicts = ArrayDeque(List(5) { Verdict(false, "salah") })
        company().run { orderNow(yt); tick() }
        assertEquals(Stage.FAILED, jobs().single().stage); assertEquals(0, publishes)
    }

    @Test fun `unggahan yang nasibnya tidak jelas tidak diulang otomatis`() = runBlocking {
        onPublish = { commit -> commit(); throw SocialException("putus", definite = false) }
        val c = company(); c.orderNow(yt); c.tick(); c.tick()
        assertEquals(1, publishes); assertEquals(Stage.FAILED, jobs().single().stage)
        assertTrue(jobs().single().error!!.contains("Cek akunmu"))
    }

    @Test fun `gagal sebelum unggah dicoba lagi sampai tiga kali`() = runBlocking {
        onPublish = { throw SocialException("token") }
        val c = company(); c.orderNow(yt); repeat(5) { c.tick() }
        assertEquals(3, publishes); assertEquals(Stage.READY, jobs().single().failedStage)
        onPublish = { Published("ok", "") }
        c.retry(jobs().single().id); c.tick()
        assertEquals(Stage.LIVE, jobs().single().stage)
    }

    @Test fun `proses mati saat mengunggah tidak menggandakan video`() = runBlocking {
        store.update { it.copy(jobs = listOf(Job("j", yt, now, now, Stage.UPLOADING))) }
        company().tick()
        assertEquals(0, publishes); assertEquals(Stage.FAILED, jobs().single().stage)
    }

    @Test fun `tanpa tayang otomatis menunggu izin pemilik`() = runBlocking {
        store.update { it.withChannel(yt) { c -> c.copy(settings = c.settings.copy(autoPublish = false)) } }
        val c = company(); c.orderNow(yt); c.tick()
        assertEquals(Stage.APPROVAL, jobs().single().stage); assertEquals(0, publishes)
        c.approve(jobs().single().id); c.tick()
        assertEquals(Stage.LIVE, jobs().single().stage)
    }

    @Test fun `tim belajar dan merekrut spesialis yang ikut memberi masukan`() = runBlocking {
        enable()
        store.update { it.copy(jobs = List(3) { i -> Job("l$i", yt, i.toLong(), 0, Stage.LIVE, remoteId = "r$i", publishedAt = now, metrics = Metrics(10, at = now)) }) }
        company().tick()
        val s = store.state.value
        assertEquals(1, s.channel(yt).playbook.version)
        assertEquals("Gita", s.staffOf(yt).single { it.role == Role.SPECIALIST }.name)
        assertEquals(7, s.channel(yt).snapshots.single().followers)
        company().run { orderNow(yt); tick() }
        assertTrue(brain.prompts.any { "Spesialis Meme: pakai meme" in it })
        assertTrue(brain.prompts.any { "hook tanya" in it })
    }

    @Test fun `jatah AI habis menunda, bukan menggagalkan`() = runBlocking {
        val broke = object : Brain {
            override val ready = true
            override var available = true
            override suspend fun research(system: String, prompt: String): String { available = false; throw PausedException("jatah") }
            override suspend fun <T> decide(system: String, prompt: String, out: kotlinx.serialization.KSerializer<T>, check: (T) -> Unit): T = throw PausedException("jatah")
        }
        Orchestrator(store, broke, { "" }, Platform.entries.associateWith { social }, { _, _, _ -> error("x") }, clips, clock = { now }, zone = { ZoneOffset.UTC }).run { orderNow(yt); repeat(4) { tick() } }
        assertEquals(Stage.IDEA, jobs().single().stage)
        assertEquals(1, store.state.value.log.count { it.text == "jatah" })
    }

    @Test fun `benda utama dimodelkan dulu, dan video tetap jadi bila bengkel tidak siap`() = runBlocking {
        hero = "roket merah"; built = mapOf(0 to "/x/model1.glb")
        company().run { orderNow(yt); tick() }
        assertEquals(built, jobs().single().models)
        assertTrue(store.state.value.log.any { it.employeeId == "YOUTUBE-MODELER" && "roket merah" in it.text })
        built = emptyMap()
        company().run { orderNow(yt); tick() }
        assertTrue(jobs().all { it.stage == Stage.LIVE })
    }

    @Test fun `video panjang jadi klip tanpa tumpang tindih di tiap platform`() = runBlocking {
        val c = company()
        c.addSource(ClipSource("s", "Podcast", "https://x/v.mp4", now, listOf(yt, Platform.TIKTOK), count = 3, seconds = 30, credit = "Budi", stage = SourceStage.DOWNLOAD))
        c.tick()
        assertEquals(SourceStage.DONE, store.state.value.sources.single().stage)
        val mine = jobs().filter { it.platform == yt }
        assertEquals(4, jobs().size); assertEquals(listOf("Kuat", "Lemah"), mine.map { it.script!!.title })
        assertEquals(39.85, mine[0].clip!!.start, 0.01); assertEquals(70.15, mine[0].clip!!.end, 0.01)
        assertTrue(mine[0].script!!.caption.contains("Sumber: Budi"))
        assertEquals("tiap klip punya jam tayang sendiri", 2, mine.map { it.slotAt }.toSet().size)
        assertTrue("klip langsung dipotong pada putaran yang sama", jobs().all { it.stage == Stage.READY && it.videoPath != null })
        now = mine.maxOf { it.slotAt }; c.tick()
        assertFalse(posts.first().ai); assertFalse(posts.first().ad)
    }

    @Test fun `video afiliasi memuat tautan dan label iklan, versi Shopee menunggu dibagikan`() = runBlocking {
        store.update { it.copy(products = listOf(Product("p", "Blender Mini", AffiliateStore.SHOPEE, "https://shope.ee/x", "baterai 2000 mAh", platforms = listOf(yt), daily = true))) }
        val c = company()
        c.orderAffiliate("p", "Shopee Video"); c.tick()
        assertEquals(1, jobs().count { it.shareTo == null })
        c.tick()
        assertEquals("satu kali per hari", 1, jobs().count { it.shareTo == null })
        assertEquals(Stage.SHARE, jobs().single { it.shareTo != null }.stage)
        val mine = jobs().single { it.shareTo == null }
        assertTrue(mine.script!!.caption.contains("https://shope.ee/x") && mine.script!!.caption.contains("afiliasi"))
        assertTrue(brain.prompts.any { "baterai 2000 mAh" in it && "Jangan mengaku pernah memakai" in it })
        assertEquals(0, publishes)
        now = mine.slotAt; c.tick()
        assertTrue(posts.single { it.script.caption.contains("shope") }.ad)
    }
}
