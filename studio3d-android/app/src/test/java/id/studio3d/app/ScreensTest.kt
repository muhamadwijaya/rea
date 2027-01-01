package id.studio3d.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import id.studio3d.app.core.args
import id.studio3d.app.core.*
import id.studio3d.app.media.Cinema
import id.studio3d.app.media.Page
import id.studio3d.app.media.Show
import id.studio3d.app.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

class QuietApp : StudioApp() {
    /** Tugas latar belakang diterima tetapi tidak pernah dijalankan. */
    override fun startHeartbeat() { runCatching { androidx.work.WorkManager.initialize(this, androidx.work.Configuration.Builder().setExecutor { }.setTaskExecutor { }.build()) } }
}

/** Memeriksa layar dengan data contoh dan menyimpan gambarnya di build/screens untuk ditinjau mata. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = QuietApp::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val now = System.currentTimeMillis()
    private val app get() = rule.activity.application as StudioApp
    /** Karyawan asli dari inti Rust, sama seperti saat aplikasi pertama dibuka. */
    private val staff get() = app.core.state.value.staff

    private fun shot(name: String) {
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Halaman yang digulir ke bawah; galeri di dalamnya digulir ke samping. */
    /** Halamannya sendiri; bingkai di dalamnya juga bisa digulir. */
    private val sheet = androidx.compose.ui.test.hasTestTag("halaman")
    private fun show(content: @Composable () -> Unit) = rule.setContent { StudioTheme { Surface(color = Paper) { content() } } }

    private fun sample(): AppState {
        val script = Script("Kenapa sehari di Venus lebih lama dari setahun?", "Kamu mau tinggal di sana?", listOf("fakta"), listOf("a"))
        return AppState(
            staff = staff,
            channels = Platform.entries.mapIndexed { i, p -> Channel(
                p, ChannelSettings(enabled = i < 3), accountName = "@robofakta",
                snapshots = (0..13L).map { d -> Snapshot(LocalDate.now().minusDays(13 - d).toString(), (d * d * 160 + d * 900) / (i + 1), d * 80, 400 + d * 31) },
                hours = (1..7).flatMap { d -> listOf(7, 12, 17, 19, 21).map { h -> HourScore(d, h, (h * 7 + d * 11) % 70 + 25) } }, hoursNote = "Contoh catatan analis.", researchedAt = now - 3_600_000, trendsAt = now - 1_800_000,
                trends = listOf(Hot("Kenapa kucing takut timun?", "Shorts sebidang", "https://www.youtube.com/shorts/a", 180_000, 9_400, now), Hot("Gerhana matahari cincin", "Google", views = 20_000, news = "Kapan gerhana matahari cincin terlihat dari Indonesia?")),
                metricsAt = now, playbook = Playbook(listOf("Hook berupa pertanyaan"), listOf("Intro lebih dari 2 detik"), 1, now, listOf("v1: Hook pertanyaan lebih kuat")),
            ) },
            jobs = listOf(
                Job("1", Platform.YOUTUBE, now + 3_600_000, now, Stage.RENDER, script = script),
                Job("2", Platform.TIKTOK, now + 7_200_000, now, Stage.SCRIPT, idea = Idea("Lebah bisa mengenali wajah manusia", "", "", "", "", 80)),
                Job("3", Platform.YOUTUBE, now - 90_000_000, now, Stage.LIVE, script = script, url = "https://x", publishedAt = now - 90_000_000, metrics = Metrics(12_400, 830, 41, 0, now)),
                Job("4", Platform.YOUTUBE, now - 9_000_000, now, Stage.FAILED, script = script, error = "Akun YouTube belum terhubung", failedStage = Stage.READY),
            ),
            log = listOf(LogEntry(now, "YOUTUBE-RENDER", Platform.YOUTUBE, "Merender video"), LogEntry(now, null, Platform.TIKTOK, "Koneksi terputus", true)),
            fypNotes = mapOf(Platform.YOUTUBE to "Dihitung dari 84 Shorts yang sedang naik di negara penontonmu. Ini jam yang peluangnya paling besar, bukan jaminan masuk FYP."),
            report = DailyReport(now, "YouTube memimpin, TikTok perlu hook lebih cepat", listOf("Tayangan YouTube naik", "Facebook belum aktif"), "Uji hook di bawah 2 detik di TikTok"),
            company = CompanySettings(godAmount = 10_000_000, godPeriod = Period.BULAN), earnedAll = 1_250_000, earned = mapOf(Platform.YOUTUBE to 1_250_000L),
            incomes = listOf(Income("i", now, Platform.YOUTUBE, 1_250_000)),
            strategy = Strategy(now, 10_000_000, Period.BULAN, true, "Fokus fakta teknologi yang dicari pembeli gawai", "Berat bila pengikut masih di bawah 1.000", listOf("Daftar program afiliasi"),
                listOf(Order(Platform.YOUTUBE, 6_000_000, "Fakta gawai sehari-hari", listOf("a", "b", "c")), Order(Platform.TIKTOK, 4_000_000, "Produk rumah unik", listOf("a")))),
            wishes = listOf(Wish("w", now, "https://youtu.be/x", platforms = listOf(Platform.YOUTUBE), stage = WishStage.DONE, title = "Kenapa laut asin?", understood = "Pemilik ingin penjelasan asal garam laut")),
            lessons = listOf(Lesson(now, null, Role.WRITER, "Pakai kalimat pendek")),
            desks = mapOf("YOUTUBE-WRITER" to Desk(now, "Naskah", (1..40).joinToString("\n") { "Baris naskah ke-$it" })),
        )
    }

    @Test fun `kantor menampilkan siapa yang sedang bekerja`() {
        val s = sample()
        val live = mapOf("YOUTUBE-RENDER" to Working("Merender \"Kenapa sehari di Venus lebih lama dari setahun?\"", now - 75_000), "TIKTOK-WRITER" to Working("Menulis naskah", now - 12_000))
        show { Office(s, live, mapOf(SecretKeys.OPENROUTER to "x", SecretKeys.GEMINI to "x"), true, {}, {}) }
        rule.onNodeWithText("2 Orang\nSedang Bekerja").assertIsDisplayed(); shot("kantor")
        rule.onNode(sheet).performScrollToNode(hasText("Resume harian")); shot("kantor-bawah")
        for (t in listOf("Konten", "Analitik", "Tim")) { rule.onNodeWithText(t).performClick(); shot("kantor-" + t.lowercase()) }
        rule.onNodeWithText("Analitik").performClick(); rule.onNode(sheet).performScrollToNode(hasText("Target GOD")); rule.onAllNodesWithText("Rp10.000.000")[0].assertExists()
    }

    @Test fun `kantor kosong menuntun pemasangan`() {
        var opened = ""
        show { Office(AppState(staff = staff), emptyMap(), emptyMap(), false, {}, { opened = it }) }
        rule.onNode(sheet).performScrollToNode(hasText("Masuk ke OpenRouter"))
        rule.onNodeWithText("Masuk ke OpenRouter").performClick()
        assertEquals("kantor#4", opened)
        shot("kantor-kosong")
    }

    private fun channel(tab: String, name: String) {
        show { ChannelPage(app, Platform.YOUTUBE, sample(), mapOf("YOUTUBE-WRITER" to Working("Menulis naskah", now)), emptyMap()) }
        rule.onNodeWithText(tab).performClick()
        shot(name)
    }

    @Test fun `halaman konten`() {
        channel("Konten", "channel-konten")
        rule.onNode(sheet).performScrollToNode(hasText("Kenapa kucing takut timun?"))
        rule.onNodeWithText("9.400 tayangan per jam", substring = true).assertExists()
        shot("channel-tren")
    }

    @Test fun `meja riset memperlihatkan akun contoh dan tombol hapus`() {
        val ch = sample().channels.first().copy(rivals = listOf(
            Rival("a", "https://www.youtube.com/@kokbisa", "Kok Bisa", 410_000, listOf(Hot("Kenapa kita menguap?", "Akun contoh", "https://www.youtube.com/shorts/a", 2_300_000)), "Judul tanya tentang hal sehari-hari.", readAt = now, learnedAt = now),
            Rival("b", "https://www.tiktok.com/@ramai", "@ramai", window = true)),
            ideas = listOf(Idea("Kenapa kucing takut air?", "", "", "Contohnya ramai karena judul tanya", "Akun Kok Bisa, \"Kenapa kita menguap?\" ditonton 2300000 kali", 82)))
        show { IdeaDesk(app, ch) }
        rule.onNodeWithText("2,3 jt tayangan: Kenapa kita menguap?").assertExists()
        rule.onNodeWithText("Buka halamannya").assertExists()
        rule.onNodeWithText("Hapus ide").assertExists()
        shot("meja-riset")
    }

    @Test fun `catatan pemilik memperlihatkan jawaban direktur`() {
        val note = "Buat video soal kopi"; var typed = ""
        val answered = AppState(staff = staff, notes = mapOf("" to Heed(note, now, "Siap, saya buatkan sekarang", listOf("Video \"Kenapa kopi pahit\" dikerjakan sekarang"))))
        show { NoteBox(answered, "", note, staff.first { it.platform == null && it.role == Role.DIRECTOR_GENERAL }) { typed = it } }
        rule.onNodeWithText("Siap, saya buatkan sekarang", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Kerjakan sekarang").assertDoesNotExist()
        shot("catatan")
    }

    @Test fun `coba lagi tampil sampai unggahannya berhasil`() {
        val job = androidx.compose.runtime.mutableStateOf(sample().jobs.first { it.stage == Stage.LIVE }.copy(stage = Stage.READY, error = "YouTube menolak: token kedaluwarsa", lookName = "Cetak biru", solid = true, tokens = 48_200, freeTokens = 9_100))
        show { Column { JobCard(app, job.value, emptyMap()) } }
        rule.onNodeWithText("Coba lagi").assertIsDisplayed(); rule.onNodeWithText("Gaya gambar: Cetak biru, 3D").assertIsDisplayed(); rule.onNodeWithText("Token terpakai: 48,2 rb dari langganan, 9.100 dari AI gratis").assertIsDisplayed(); shot("upload-gagal")
        job.value = job.value.copy(error = null, again = true); rule.onNodeWithText("Coba lagi").assertIsDisplayed(); shot("upload-diulang")
        job.value = job.value.copy(error = "Unggahan terputus", again = false, stage = Stage.FAILED); rule.onNodeWithText("Coba lagi").assertIsDisplayed()
        job.value = job.value.copy(error = null, stage = Stage.LIVE); rule.onNodeWithText("Coba lagi").assertDoesNotExist()
    }

    @Test fun `video yang dihapus tidak lagi dihitung tayang`() {
        val j = sample().jobs.first { it.stage == Stage.LIVE }
        show { Column { JobCard(app, j.copy(stage = Stage.REMOVED), emptyMap()); JobCard(app, j.copy(id = "9", stage = Stage.IDEA, standsIn = "Judul lama"), emptyMap()) } }
        rule.onNodeWithText("Sudah dihapus dari YouTube", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Pengganti \"Judul lama\"", substring = true).assertIsDisplayed()
    }
    @Test fun `halaman analitik`() = channel("Analitik", "channel-analitik")
    @Test fun `halaman tim`() = channel("Tim", "channel-tim")
    @Test fun `halaman atur`() = channel("Atur", "channel-atur")
    @Test fun `halaman kantor channel`() = channel("Kantor", "channel-kantor")

    @Test fun `tiktok yang login di aplikasi tidak menunggu ditekan pemilik`() {
        fun wait(id: String, halt: String, error: String? = null) = Job(id, Platform.TIKTOK, now, now, Stage.SHARE, videoPath = "/x.mp4", halt = halt, error = error, script = Script("Video $id", "", emptyList(), emptyList()))
        fun page(vararg jobs: Job) = sample().copy(jobs = jobs.toList())
        show { ChannelPage(app, Platform.TIKTOK, page(wait("a", "TikTok meminta verifikasi")), emptyMap(), mapOf(SecretKeys.TT_WEB to "1")) }
        rule.onNodeWithText("Konten").performClick()
        rule.onNode(sheet).performScrollToNode(hasText("sesudah itu videonya terbit sendiri", substring = true)); rule.onNodeWithText("Buka TikTok").assertExists(); shot("tiktok-verifikasi")
        rule.onNodeWithText("Atur").performClick()
        rule.onNode(sheet).performScrollToNode(hasText("Tayang otomatis")); rule.onNodeWithText("Draf").assertDoesNotExist()
    }

    @Test fun `draf tiktok diterbitkan pemilik dari kartunya`() {
        fun wait(id: String, title: String, remote: String?) = Job(id, Platform.TIKTOK, now, now, Stage.SHARE, videoPath = "/x.mp4", remoteId = remote, script = Script(title, "", emptyList(), emptyList()))
        val s = sample().run { copy(channels = channels.map { if (it.platform == Platform.TIKTOK) it.copy(settings = it.settings.copy(privacy = "draft")) else it }, jobs = listOf(wait("a", "Lampu konser", "p1"), wait("b", "Kembang api", null))) }
        show { ChannelPage(app, Platform.TIKTOK, s, emptyMap(), emptyMap()) }
        rule.onNodeWithText("Konten").performClick()
        rule.onNodeWithText("Drafnya sudah dikirim ke kotak masuk TikTok", substring = true).assertExists()
        rule.onNode(sheet).performScrollToNode(hasText("Tekan Bagikan ke TikTok", substring = true)); shot("tiktok-draf")
        assertTrue(rule.onAllNodesWithText("Sudah kuterbitkan").fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithText("Atur").performClick()
        rule.onNode(sheet).performScrollToNode(hasText("Login TikTok")); rule.onNodeWithText("bukan jalur resmi", substring = true).assertExists(); shot("tiktok-login")
        assertTrue("jalur API tersembunyi dulu", rule.onAllNodesWithText("Client key").fetchSemanticsNodes().isEmpty()); rule.onNodeWithText("Pakai API resmi").performScrollTo().performClick(); rule.onNodeWithText("Hubungkan TikTok").assertExists()
        rule.onNode(sheet).performScrollToNode(hasText("Tidak perlu audit", substring = true)); shot("tiktok-atur")
    }

    private fun clipper(tab: String) {
        val s = sample().run { copy(
            sources = listOf(ClipSource("s", "Podcast bareng founder kopi", "x", now, listOf(Platform.TIKTOK), stage = SourceStage.DONE, ratePerMille = 20_000)),
            products = listOf(Product("p", "Blender Mini Portabel", AffiliateStore.SHOPEE, "https://x", "f", platforms = listOf(Platform.TIKTOK), daily = true)),
            jobs = jobs + Job("c", Platform.TIKTOK, now, now, Stage.LIVE, kind = JobKind.CLIP, clip = ClipCut("s", 1.0, 30.0), script = Script("Modal 5 juta jadi 40 cabang", "", emptyList(), emptyList()), publishedAt = now, metrics = Metrics(48_200)) +
                Job("a", Platform.TIKTOK, now, now, Stage.SHARE, kind = JobKind.AFFILIATE, productId = "p", shareTo = "Shopee Video", videoPath = "/x.mp4", script = Script("Jus segar tanpa colokan", "", emptyList(), emptyList())),
        ) }
        show { ClipperPage(app, s, mapOf("clipper" to Working("Memilih momen terbaik", now))) }
        rule.onNodeWithText(tab).performClick()
        shot("clipper-" + tab.lowercase())
    }

    @Test fun `clipper klip`() = clipper("Klip")
    @Test fun `clipper afiliasi`() = clipper("Afiliasi")
    @Test fun `clipper hasil`() = clipper("Hasil")
    @Test fun `clipper kantor`() = clipper("Kantor")

    @Test fun `chatgpt menampilkan kode masuk lalu pilihan perannya`() {
        val shop = androidx.compose.runtime.mutableStateOf(id.studio3d.app.core.Shop(supported = true, installed = true, codex = true, doing = "Menunggu kamu masuk ke akun ChatGPT", loginPage = "https://auth.openai.com/codex/device", loginCode = "CONT-0H123"))
        show { id.studio3d.app.ui.ChatGpt(app, sample(), shop.value) }
        rule.onNodeWithText("CONT-0H123").assertExists(); shot("chatgpt-kode")
        shop.value = shop.value.copy(doing = null, loginPage = null, loginCode = null, gptIn = true)
        rule.onNodeWithText("ChatGPT dulu").assertExists(); rule.onNodeWithText("Keluar dari akun ChatGPT").assertExists(); shot("chatgpt-masuk")
    }

    private fun handle(title: String) = rule.onNodeWithContentDescription("Geser $title", useUnmergedTree = true)
    private fun saved(page: String) = id.studio3d.app.ui.Plan(app.getSharedPreferences("tampilan", 0), page).spots
    private fun order(page: String, tab: Int) = saved(page).filter { it.tab == tab && !it.off }.map { it.key }
    private fun tidy(page: String) { rule.runOnUiThread { id.studio3d.app.ui.Tidy.page = page }; rule.waitForIdle() }
    /** Jari menahan gagang kartu, bergerak bertahap ke [to], lalu lepas. Titiknya menurut layar. */
    private fun pull(title: String, to: androidx.compose.ui.geometry.Offset, before: () -> Unit = {}) {
        val b = handle(title).fetchSemanticsNode().boundsInRoot; val from = androidx.compose.ui.geometry.Offset(b.left + 30, b.center.y); val page = rule.onRoot()
        page.performTouchInput { down(from); for (i in 1..10) { moveTo(from + (to - from) * (i / 10f)); advanceEventTime(30) } }; rule.waitForIdle(); before()
        page.performTouchInput { moveTo(to); up() }; rule.waitForIdle()
    }

    @Test fun `kartu dipindah diubah ukurannya dan disembunyikan`() {
        val s = sample(); val page = androidx.compose.runtime.mutableStateOf(0)
        show { androidx.compose.runtime.key(page.value) { ChannelPage(app, Platform.YOUTUBE, s, emptyMap(), emptyMap(), 2) } }
        rule.onNode(sheet).performScrollToNode(hasText("Tata tampilan")); rule.onNodeWithText("Tata tampilan").performClick()
        rule.onNode(sheet).performScrollToIndex(0); rule.onNodeWithText("Selesai").assertIsDisplayed(); shot("tata")
        // Digeser ke bawah kartu berikutnya di jendela yang sama.
        val start = handle("Ringkasan").fetchSemanticsNode().boundsInRoot.center
        pull("Ringkasan", start.copy(y = start.y + 70 * rule.density.density)) { rule.onNodeWithTag("digeser").assertExists(); shot("tata-geser") }
        assertEquals(listOf("sebar", "ringkasan", "kumulatif", "jam", "terbaik", "playbook"), order("YOUTUBE", 2))
        // Dijatuhkan di atas nama tab: pindah jendela dan jendelanya terbuka.
        rule.onNode(sheet).performScrollToNode(hasContentDescription("Geser Ringkasan"))
        val door = rule.onNodeWithText("Tim").fetchSemanticsNode().boundsInRoot.center
        pull("Ringkasan", door)
        assertEquals("ringkasan", order("YOUTUBE", 3).first()); handle("Tim YouTube").assertExists()
        // Ukuran: setengah lebar berpasangan, tinggi ditarik dari garis bawah.
        rule.onNodeWithContentDescription("Setengah lebar Ringkasan").performClick(); rule.onNodeWithContentDescription("Setengah lebar Tim YouTube").performClick()
        val a = handle("Ringkasan").fetchSemanticsNode().boundsInRoot; val b = handle("Tim YouTube").fetchSemanticsNode().boundsInRoot
        assertEquals(a.top, b.top, 1f); assert(b.left > a.right)
        rule.onNodeWithContentDescription("Ubah tinggi Ringkasan").performTouchInput { down(center); for (i in 1..10) moveBy(androidx.compose.ui.geometry.Offset(0f, 12f * density)); up() }; rule.waitForIdle()
        assert(saved("YOUTUBE").first { it.key == "ringkasan" }.tall in 150..500) { saved("YOUTUBE") }; shot("tata-ukuran")
        // Disembunyikan, diurungkan, lalu disembunyikan lagi dan ditampilkan.
        rule.onNodeWithContentDescription("Pilihan Ringkasan").performClick(); rule.onNodeWithText("Sembunyikan").performClick(); assert(saved("YOUTUBE").first { it.key == "ringkasan" }.off)
        rule.onNodeWithText("Urungkan").performClick(); assert(!saved("YOUTUBE").first { it.key == "ringkasan" }.off)
        rule.onNodeWithContentDescription("Pilihan Ringkasan").performClick(); rule.onNodeWithText("Sembunyikan").performClick()
        rule.onNode(sheet).performScrollToNode(hasText("Tampilkan di sini")); shot("tata-sembunyi"); rule.onNodeWithText("Tampilkan di sini").performClick(); assertEquals("ringkasan", order("YOUTUBE", 3).last())
        // Susunannya tetap ada saat halaman dibuka lagi, dan bisa dipakai channel lain.
        rule.onNode(sheet).performScrollToIndex(0); rule.onNodeWithText("Pakai susunan ini di semua channel").performClick(); assertEquals(saved("YOUTUBE"), saved("TIKTOK"))
        rule.onNodeWithText("Selesai").performClick(); page.value = 1; rule.onNodeWithText("Tim").performClick()
        rule.onNode(sheet).performScrollToNode(hasText("Ringkasan")); shot("tata-jadi")
        tidy("YOUTUBE"); rule.onNodeWithText("Susunan awal").performClick(); assertEquals(emptyList<id.studio3d.app.ui.Spot>(), saved("YOUTUBE"))
    }

    @Test fun `menahan kartu di atas tab membuka jendelanya untuk memilih letak`() {
        val s = sample(); show { ChannelPage(app, Platform.YOUTUBE, s, emptyMap(), emptyMap(), 2) }; tidy("YOUTUBE")
        val door = rule.onNodeWithText("Tim").fetchSemanticsNode().boundsInRoot; val d = rule.density.density
        val b = handle("Ringkasan").fetchSemanticsNode().boundsInRoot; val from = androidx.compose.ui.geometry.Offset(b.left + 30, b.center.y)
        rule.onRoot().performTouchInput { down(from); moveTo(from + androidx.compose.ui.geometry.Offset(0f, 60f)); moveTo(door.center) }
        rule.mainClock.advanceTimeBy(700); rule.waitForIdle()
        rule.onRoot().performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(200f, door.bottom + 54 * d * 2.5f + 10 * d)) }; rule.waitForIdle(); shot("tata-jendela")
        rule.onRoot().performTouchInput { up() }; rule.waitForIdle()
        assertEquals(listOf("tim", "rekrut", "ringkasan", "pelajaran", "riwayat"), order("YOUTUBE", 3))
    }

    @Test fun `semua halaman bisa ditata`() {
        val s = sample(); val at = androidx.compose.runtime.mutableStateOf("kantor" to 0)
        show { androidx.compose.runtime.key(at.value) { when (at.value.first) {
            "kantor" -> Office(s, emptyMap(), emptyMap(), false, {}, {}, start = at.value.second); "clipper" -> ClipperPage(app, s, emptyMap(), at.value.second)
            "aset" -> AssetPage(app, s); "bengkel" -> WorkshopPage(app, s, {}, {}); else -> ChannelPage(app, Platform.YOUTUBE, s, emptyMap(), emptyMap(), at.value.second)
        } } }
        for ((page, tabs) in listOf("kantor" to 5, "YOUTUBE" to 5, "clipper" to 4, "aset" to 1, "bengkel" to 1)) for (t in 0 until tabs) {
            at.value = page to t; rule.waitForIdle(); tidy(page)
            assert(rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("gagang") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.any { it.startsWith("Geser ") } == true }, true).fetchSemanticsNodes().isNotEmpty()) { "$page#$t" }
            shot("tata-$page-$t"); tidy("")
        }
    }

    @Test fun `bengkel dan pengaturan`() {
        val page = androidx.compose.runtime.mutableStateOf(0)
        val state = sample().copy(ai = id.studio3d.app.core.FreeAi(crew = mapOf(
            "OpenRouter" to id.studio3d.app.core.Mate(14, "contoh:free"), "OpenCode" to id.studio3d.app.core.Mate(6, "opencode/contoh-free", now + 3_000_000, "Jatah gratis habis"),
        )))
        show { if (page.value == 0) WorkshopPage(app, state, {}, {}) else Office(state, emptyMap(), emptyMap(), true, {}, {}, start = 4) }
        shot("bengkel")
        rule.onNode(sheet).performScrollToNode(hasText("Pasang DeepSeek", substring = true))
        shot("bengkel-regu"); page.value = 1; shot("pengaturan")
        rule.onNodeWithText("Masuk dengan OpenRouter").assertExists()
        rule.onNodeWithText("OpenCode: 6 tugas hari ini", substring = true).assertExists()
    }

    @Test fun `doa direktur dikabulkan pemilik`() {
        val s = sample(); val pray = Prayer("d", now, Platform.YOUTUBE, "YOUTUBE-CHANNEL_HEAD", "Animator Air", "Membuat gerak air dan cairan", "Adegan lautnya butuh air yang mengalir nyata", Step.ADEGAN, job = "1")
        val crew = listOf(Duty("YOUTUBE-WRITER", "Sari", "Penulis Naskah", Step.NASKAH, "Tulis soal putaran", true, now), Duty("x", "Bayu", "Technical Artist", Step.ADEGAN, "Usulkan cahaya", false, now, "Pakai cahaya senja"), Duty("YOUTUBE-RENDER", "Dewi", "Teknisi Render", Step.RENDER, "Render videonya", true))
        val state = s.copy(prayers = listOf(pray), jobs = s.jobs.map { if (it.id == "1") it.copy(crew = crew, plan = "Perlihatkan putaran Venus dari dekat.") else it })
        val page = androidx.compose.runtime.mutableStateOf(0)
        show { if (page.value == 0) Office(state, emptyMap(), emptyMap(), true, {}, {}) else JobCard(app, state.jobs[0]) }
        rule.onNodeWithText("Direktur butuh Animator Air").assertDoesNotExist(); rule.onNodeWithText("Konten").performClick(); rule.onNodeWithText("Butuh Animator Air").assertIsDisplayed(); rule.onNodeWithText("Kabulkan").assertExists(); shot("doa")
        page.value = 1; rule.onNodeWithText("Tim proyek: Sari, Bayu, Dewi").assertExists(); rule.onNodeWithText("Lihat pembagian tugas").performClick()
        rule.onNodeWithText("Pakai cahaya senja", substring = true).assertExists(); shot("proyek")
    }

    @Test fun `channel youtube kedua punya halaman dan jenisnya sendiri`() {
        val second = Platform.parse(kotlinx.coroutines.runBlocking { app.core.call("addChannel", args("title" to "Dongeng Kancil", "niche" to "dongeng hewan", "viewers" to listOf("ANAK", "KELUARGA"), "genre" to "CERITA")) }.jsonPrimitive.content)!!
        assertEquals("YOUTUBE_2", second.name)
        val open = androidx.compose.runtime.mutableStateOf(Platform.YOUTUBE)
        show { val s by app.core.state.collectAsState(); if (s.has(open.value)) ChannelPage(app, open.value, s, emptyMap(), emptyMap()) { open.value = Platform.parse(it)!! } }
        rule.waitUntil(10_000) { app.core.state.value.has(second) }
        rule.onNodeWithText("Dongeng Kancil", substring = true).performClick(); rule.waitForIdle(); assertEquals(second, open.value)
        rule.onNodeWithText("Atur").performClick(); shot("channel-kedua")
        rule.onNode(sheet).performScrollToNode(hasText("Gaya video")); rule.onNodeWithText("tidak memuat tautan belanja", substring = true).assertExists(); shot("channel-jenis")
    }

    @Test fun `tautan dari sheet tampil menurut keadaannya`() {
        fun item(id: String, name: String, state: id.studio3d.app.core.LinkState, sold: Long, why: String, target: String = "") = Product(id, name, AffiliateStore.SHOPEE, "https://s.shopee.co.id/$id", "f", price = "Rp89.000", sheet = true, state = state, sold = sold, why = why, target = target, rounds = if (target.isEmpty()) 0 else 1)
        val s = sample().run { copy(company = company.copy(sheet = "https://docs.google.com/spreadsheets/d/abc/edit"), sheet = id.studio3d.app.core.SheetState(at = now, rows = 3), products = listOf(
            item("a", "Lampu Tidur Proyektor", id.studio3d.app.core.LinkState.BARU, -1, ""), item("b", "Botol Minum Lipat", id.studio3d.app.core.LinkState.DIREKONSTRUKSI, 0, "Ditonton 4.200 kali tetapi belum ada yang membeli", "pendaki pemula yang tasnya sempit"),
            item("c", "Rak Bumbu Putar", id.studio3d.app.core.LinkState.TAYANG, 18, "Laku"))) }
        show { ClipperPage(app, s, emptyMap()) }
        rule.onNodeWithText("Afiliasi").performClick(); shot("sheet")
        rule.onNode(sheet).performScrollToNode(hasText("Botol Minum Lipat")); shot("sheet-tautan")
        rule.onNodeWithText("pendaki pemula", substring = true).assertExists()
    }

    @Test fun `tim gudang terlihat beserta pustakanya`() {
        val e = staff.first { it.id == "scout" }; val a = Asset("a", now, "https://github.com/x/y", "Kenney", models = 7710, used = 3, auto = true, license = "CC0-1.0")
        val s = AppState(staff = staff, assets = listOf(a), skills = listOf(Skill("a/b", "https://github.com/a/b", "Blender", license = "MIT", notes = mapOf(e.title to Study("satu\ndua")), used = 5, usedAt = now)))
        show { AssetPage(app, s) }
        rule.onNode(sheet).performScrollToNode(hasText("Cari model sendiri di GitHub")); rule.onNodeWithText("Pemburu Aset GitHub", substring = true).assertExists(); shot("gudang")
        rule.onNode(sheet).performScrollToNode(hasText("Ditambahkan tim gudang"))
    }

    @Test fun `aset 3d dari ponsel masuk gudang tim`() {
        val f = File(app.filesDir, "pilih.unduh").apply { writeBytes(Native.mesh("KUCING", 0, 0)) }
        show { val s by app.core.state.collectAsState(); AssetPage(app, s) }
        kotlinx.coroutines.runBlocking { app.core.call("addAsset", args("file" to f.path, "name" to "OrangeCat.glb", "note" to "untuk video hewan")) }
        rule.waitUntil(10_000) { app.core.state.value.assets.any { it.title == "orange cat" && it.models == 1 } }
        rule.onNode(sheet).performScrollToNode(hasText("Catatanmu: untuk video hewan")); shot("aset")
        rule.onNodeWithText("Hapus").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitUntil(10_000) { app.core.state.value.assets.isEmpty() }
    }

    @Test fun `benda kantor dipindah dan dihapus pemilik`() {
        val f = File(app.filesDir, "kantor").apply { mkdirs() }.resolve("k.unggahan").apply { writeBytes(Native.mesh("KUCING", 0, 0)) }
        // Tanpa AI bendanya tetap masuk, hanya belum dikenali.
        val said = kotlinx.coroutines.runBlocking { runCatching { app.core.call("addThing", args("room" to "YOUTUBE", "file" to f.path, "title" to "kucing_oren.glb", "hint" to "")) }.exceptionOrNull()?.message.orEmpty() }
        assertTrue(said, "Kenali lagi" in said); rule.waitUntil(10_000) { app.core.state.value.things.any { it.name == "kucing oren" && !it.known } }
        show { val s by app.core.state.collectAsState(); Column(Modifier.verticalScroll(rememberScrollState())) { Things("YOUTUBE", s, emptyList()) } }
        rule.onNodeWithText("Atur Benda di Ruangan Ini").performClick(); rule.onNodeWithText("Pindahkan").performClick(); shot("benda")
        rule.onNodeWithText("TikTok").performScrollTo().performClick(); rule.waitUntil(10_000) { app.core.state.value.things.single().room == "TIKTOK" }
        app.core.send("placeThing", args("id" to app.core.state.value.things.single().id, "room" to "YOUTUBE", "x" to 0, "z" to 0, "turn" to 0, "size" to 0.5)); rule.waitUntil(10_000) { app.core.state.value.things.single().room == "YOUTUBE" }
        rule.onNodeWithText("Hapus").performScrollTo().performClick(); rule.onNodeWithText("Ya, hapus").performScrollTo().performClick()
        rule.waitUntil(10_000) { app.core.state.value.things.isEmpty() && File(app.filesDir, "kantor").list().orEmpty().isEmpty() }
    }

    @Test fun `bilah bawah memuat semua tab`() { rule.setContent { StudioUi(app) }; rule.onNodeWithText("Clipper").assertIsDisplayed(); shot("utama")
        rule.onNodeWithContentDescription("Buat baru").performClick(); rule.onNodeWithText("Konten dari tautan").performClick(); rule.onNodeWithText("Minta konten dari tautan").assertExists(); shot("utama-konten")
        rule.onAllNodesWithText("TikTok").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick(); rule.onAllNodesWithText("Kantor")[0].assertExists(); shot("utama-tiktok") }

    @Test fun `produksi memisahkan short dan film panjang`() {
        val s = sample().run { val j = jobs.first { it.stage == Stage.LIVE }; fun one(id: String, title: String, k: JobKind, at: Stage) = j.copy(id = id, kind = k, stage = at, url = null, script = Script(title, "", emptyList(), listOf("Satu kalimat.")))
            copy(jobs = listOf(one("a", "Kucing kilat", JobKind.SHORT, Stage.RENDER), one("b", "Kucing tidur", JobKind.SHORT, Stage.LIVE), one("c", "Rumah tua di bukit", JobKind.LONG, Stage.MODEL))) }
        app.core.channel(Platform.YOUTUBE) { it.copy(long = it.long.copy(enabled = false)) }
        show { ChannelPage(app, Platform.YOUTUBE, s, emptyMap(), emptyMap(), 1) }
        rule.onNode(sheet).performScrollToNode(hasText("Short (2)")); rule.onAllNodesWithText("1 sedang berjalan").assertCountEquals(2); rule.onNodeWithText("Kucing kilat").assertExists(); rule.onNodeWithText("Rumah tua di bukit").assertDoesNotExist(); shot("produksi-short")
        rule.onNodeWithText("Film panjang (1)").performClick(); rule.onNodeWithText("Rumah tua di bukit").assertExists(); rule.onNodeWithText("Kucing kilat").assertDoesNotExist(); rule.onNodeWithText("Atur film panjang").assertExists(); shot("produksi-film")
        rule.onNode(sheet).performScrollToNode(hasText("Video dari animasi HTML")); rule.onNodeWithText("Buka").performClick(); rule.onNodeWithText("Atau tempel kodenya").performScrollTo().performTextInput("<p>halo</p>"); shot("produksi-html")
    }

    @Test fun `kantor memisahkan jadwal short dan film panjang`() {
        val s = sample().run { val j = jobs.first(); copy(jobs = listOf(j.copy(id = "a", kind = JobKind.SHORT, stage = Stage.RENDER, script = Script("Kucing kilat", "", emptyList(), emptyList())), j.copy(id = "c", kind = JobKind.LONG, stage = Stage.MODEL, script = Script("Rumah tua", "", emptyList(), emptyList())))) }
        show { Office(s, emptyMap(), emptyMap(), false, {}, {}, 1) }
        rule.onNode(sheet).performScrollToNode(hasText("Semua video (1)")); rule.onAllNodesWithText("Rumah tua").assertCountEquals(0)
        rule.onNode(sheet).performScrollToNode(hasText("Film panjang (1)")); rule.onNodeWithText("Film panjang (1)").performClick(); rule.onNode(sheet).performScrollToNode(hasText("Semua film panjang (1)")); rule.onAllNodesWithText("Kucing kilat").assertCountEquals(0); shot("kantor-film")
    }

    @Test fun `bingkai menahan panjang halaman dan isinya tetap bisa digulir`() {
        val s = sample().run { val j = jobs.first { it.stage == Stage.LIVE }; copy(jobs = (1..60).map { j.copy(id = "v$it", slotAt = now - it, script = Script("Video nomor $it", "", emptyList(), emptyList())) }) }
        show { ChannelPage(app, Platform.YOUTUBE, s, emptyMap(), emptyMap(), 1) }
        rule.onNode(sheet).performScrollToNode(hasText("Produksi (60)")); rule.onNodeWithText("Video nomor 1").assertExists(); rule.onNodeWithText("Video nomor 60").assertDoesNotExist()
        rule.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Video nomor", substring = true)) and !sheet).performScrollToNode(hasText("Video nomor 60")); rule.onNodeWithText("Video nomor 60").assertExists(); shot("bingkai")
        rule.onNode(sheet).performScrollToNode(hasText("Sedang naik sekarang"))
    }

    @Test fun `penyebaran yang tertahan dijelaskan dan instagram bisa login tanpa api`() {
        val hours = (1..7).flatMap { d -> (0..23).map { h -> HourScore(d, h, if (h == 19 && d == 6) 100 else (100 - kotlin.math.abs(h - 19) * 9).coerceAtLeast(0) * 9 / 10) } }
        val r = Reach(0, 300, 9, 10, true, listOf(Way("Lewat login di aplikasi ini", 10, 0), Way("Dibagikan sendiri dari ponsel", 4, 320)), "9 dari 10 video terakhir mendapat kurang dari 10 tayangan.", listOf("Buka TikTok Studio", "Terbitkan lewat aplikasi TikTok"))
        val s = sample().copy(fyp = mapOf(Platform.TIKTOK to hours), reach = mapOf(Platform.TIKTOK to r)); val p = androidx.compose.runtime.mutableStateOf(Platform.TIKTOK); val tab = androidx.compose.runtime.mutableStateOf(2)
        show { ChannelPage(app, p.value, s, emptyMap(), mapOf(SecretKeys.IG_WEB to "1"), tab.value, tab.value) }
        rule.onNode(sheet).performScrollToNode(hasText("Penyebaran video")); shot("penyebaran")
        rule.onNode(sheet).performScrollToNode(hasText("Jam FYP")); rule.onNodeWithText("Paling bagus Sab 19.00").assertExists(); shot("jam-fyp")
        tab.value = 4; p.value = Platform.INSTAGRAM; rule.onNode(sheet).performScrollToNode(hasText("Terbitkan lewat aplikasi Instagram")); rule.onNodeWithText("tanpa API", substring = true).assertExists(); shot("instagram-login")
        p.value = Platform.FACEBOOK; rule.onNodeWithText("Login Facebook").assertExists(); rule.onNodeWithText("App ID").assertDoesNotExist()
    }

    @Test fun `merekrut dari katalog The Agency`() {
        show { Column(Modifier.verticalScroll(rememberScrollState())) { val s by app.core.state.collectAsState(); Recruit(app, s, Platform.TIKTOK) } }
        rule.onNodeWithText("Rekrut dari The Agency").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Rekrut").fetchSemanticsNodes().isNotEmpty() }
        shot("rekrut")
        rule.onAllNodesWithText("Rekrut")[0].performClick()
        rule.waitUntil(10_000) { app.core.state.value.staff.any { it.platform == Platform.TIKTOK && it.role == Role.SPECIALIST } }
        assertTrue(rule.onAllNodesWithText("Sudah di tim").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `pengaturan tersimpan di inti dan terbaca lagi`() {
        app.core.channel(Platform.YOUTUBE) { it.copy(niche = "Uji niche") }
        app.core.company { it.copy(tool = Tool.SOLIDCRAFT) }
        val file = File(app.filesDir, "perusahaan.json")
        rule.waitUntil(10_000) { file.exists() && "Uji niche" in file.readText() && "\"tool\":\"SOLIDCRAFT\"" in file.readText() }
    }

    @Test fun `suara dicoba dulu baru dipakai`() {
        fun voice() = app.core.state.value.channel(Platform.YOUTUBE).settings.voice
        show { val s by app.core.state.collectAsState(); Column(Modifier.verticalScroll(rememberScrollState())) { VoiceSettings(app, Platform.YOUTUBE, s.channel(Platform.YOUTUBE).settings) { app.core.channel(Platform.YOUTUBE, it) } } }
        rule.onNodeWithText("Pakai suara ini").assertDoesNotExist()
        rule.onNodeWithText("Kore, tegas").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Isi kunci Google AI Studio", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("mendengar saja belum mengganti", "Puck", voice()); shot("suara")
        rule.onNodeWithText("Pakai suara ini").performScrollTo().performClick(); rule.waitUntil(10_000) { voice() == "Kore" }
        rule.onNodeWithText("Tunggu").performScrollTo().performClick()
        rule.waitUntil(10_000) { app.core.state.value.channel(Platform.YOUTUBE).settings.voiceSpare == VoiceSpare.TUNGGU }
    }

    @Test fun `target pemilik tersimpan dan uang masuk dihitung`() {
        show { Column(Modifier.verticalScroll(rememberScrollState())) { val s by app.core.state.collectAsState(); GodTarget(app, s) } }
        rule.onNodeWithText("Nominal target").performTextInput("5000000x"); rule.onNodeWithText("Per tahun").performClick(); rule.onNodeWithText("Tetapkan target").performClick()
        rule.waitUntil(10_000) { app.core.state.value.company.let { it.godAmount == 5_000_000L && it.godPeriod == Period.TAHUN } }
        app.core.send("income", args("amount" to 750_000, "platform" to Platform.YOUTUBE))
        rule.waitUntil(10_000) { app.core.state.value.run { earnedAll == 750_000L && earned[Platform.YOUTUBE] == 750_000L } }
        shot("target")
    }

    @Test fun `karyawan diganti nama lalu dipecat`() {
        val id = "YOUTUBE-WRITER"; val old = app.core.state.value.staff.first { it.id == id }
        show { val s by app.core.state.collectAsState(); Column(Modifier.verticalScroll(rememberScrollState())) { EmployeeCard(app, s.staff.first { it.id == id }, null, null) } }
        rule.onNodeWithText("Ubah").performClick(); shot("karyawan")
        rule.onNodeWithText("Pecat ${old.name}").performScrollTo().performClick(); rule.onNodeWithText("Ya, pecat").performScrollTo().performClick()
        rule.waitUntil(10_000) { app.core.state.value.staff.first { it.id == id }.name != old.name }
        rule.onNodeWithText("Menggantikan ${old.name}", substring = true).assertExists()
    }

    @Test fun `otak dan skill karyawan dipilih pemilik`() {
        val id = "YOUTUBE-DIRECTOR"; fun me() = app.core.state.value.staff.first { it.id == id }
        fun brains() = app.core.state.value.staff.filter { it.title == me().title }.map { it.brain }
        show { val s by app.core.state.collectAsState(); Column(Modifier.verticalScroll(rememberScrollState())) { EmployeeCard(app, s.staff.first { it.id == id }, null, null) } }
        rule.onNodeWithText("Ubah").performClick()
        rule.onNodeWithText("Claude").performScrollTo().performClick(); rule.onNodeWithText("Opus, paling teliti").performScrollTo().performClick(); rule.waitUntil(10_000) { me().brain == "Claude:opus" }
        assertEquals("hanya dia yang berubah", 1, brains().count { it.isNotEmpty() })
        rule.onNodeWithText("Pasang Bengkel 3D dulu", substring = true).assertExists(); shot("otak")
        rule.onNodeWithText("Berlaku untuk semua", substring = true).assertExists(); rule.onAllNodes(androidx.compose.ui.test.isToggleable())[0].performScrollTo().performClick()
        rule.onNodeWithText("Sonnet, seimbang").performScrollTo().performClick(); rule.waitUntil(10_000) { brains().all { it == "Claude:sonnet" } }
        rule.onNodeWithText("Disarankan untuk Sutradara").performScrollTo(); rule.onNodeWithText("Vincentwei1021/video-shotcraft").assertExists(); shot("saran")
        rule.onNodeWithText("Tambahkan repo").performScrollTo(); shot("skill")
        rule.onNodeWithText("Atau tempel tautan repo").performTextInput("https://gitlab.com/a/b"); rule.onNodeWithText("Tambahkan repo").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Baru tautan github.com", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Selesai").performScrollTo().performClick(); rule.onNodeWithText("Otak: Claude Sonnet").assertExists()
    }

    @Test fun `satu otak dan modelnya diterapkan ke semua tim`() {
        show { Column(Modifier.verticalScroll(rememberScrollState())) { id.studio3d.app.ui.Panel { id.studio3d.app.ui.EveryMind(app) } } }
        rule.onNodeWithText("ChatGPT").performClick(); rule.onNodeWithText("6.2 Sol, seimbang").performClick(); shot("otak-semua")
        rule.onNodeWithText("Terapkan ke semua tim").performScrollTo().performClick()
        fun crew() = app.core.state.value.staff.filter { it.role != Role.RENDER && it.role != Role.PUBLISHER }
        rule.waitUntil(10_000) { crew().all { it.brain == "ChatGPT:gpt-6.2-sol" } }; rule.onNodeWithText("Sekarang semua memakai ChatGPT 6.2 Sol.").assertExists()
    }

    @Test fun `penonton target dan tayang langsung diatur di tab atur`() {
        app.core.channel(Platform.YOUTUBE) { it.copy(viewers = listOf(id.studio3d.app.core.Viewer.REMAJA, id.studio3d.app.core.Viewer.PEKERJA), postsPerDay = 10) }
        show { val s by app.core.state.collectAsState(); ChannelPage(app, Platform.YOUTUBE, s, emptyMap(), emptyMap()) }
        rule.onNodeWithText("Atur").performClick(); rule.onNode(sheet).performScrollToNode(hasText("Gaya video")); shot("penonton")
        rule.onNodeWithText("Lansia").performClick(); rule.waitUntil(10_000) { app.core.state.value.channel(Platform.YOUTUBE).settings.viewers.size == 3 }
        rule.onNode(sheet).performScrollToNode(hasText("Langsung tayang begitu selesai")); rule.onNodeWithText("10 video per hari").assertExists(); shot("target-harian")
    }

    @Test fun `gaya gambar dan ukuran video dipilih di tab atur`() {
        val s = sample(); var ch by mutableStateOf(s.channels.first { it.platform == Platform.YOUTUBE }.let { it.copy(settings = it.settings.copy(style = id.studio3d.app.core.Style.ANIME, looks = emptyList())) })
        val edit = { f: (ChannelSettings) -> ChannelSettings -> ch = ch.copy(settings = f(ch.settings)) }
        show { Column(Modifier.verticalScroll(rememberScrollState())) { StyleGallery(app, ch, edit); VideoSize(ch, true, edit) } }
        rule.waitUntil(20_000) { rule.onAllNodesWithText("Ketuk beberapa gaya supaya bergantian", substring = true).fetchSemanticsNodes().isNotEmpty() && rule.onAllNodesWithText("Sketsa dan papan").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Sketsa dan papan").performScrollTo().performClick(); rule.onNodeWithText("Papan tulis putih").performClick(); rule.onNodeWithText("Papan kapur").performClick()
        assertEquals(listOf("whiteboard", "chalkboard"), ch.settings.looks); assertEquals("memilih gaya memindahkan channel ke film Claude", id.studio3d.app.core.Style.CLAUDE, ch.settings.style)
        rule.onNodeWithText("3D").performScrollTo().performClick(); assertTrue(ch.settings.solid); assertEquals("gaya tetap bisa dipilih di 3D", listOf("whiteboard", "chalkboard"), ch.settings.looks); rule.onNodeWithText("Dibuat dengan Three.js", substring = true).assertExists(); shot("channel-3d")
        rule.onNodeWithText("2D").performScrollTo().performClick(); assertTrue(!ch.settings.solid)
        shot("channel-gaya")
        rule.onNodeWithText("Semua").performScrollTo().performClick(); rule.onNodeWithText("Dipilih tim").performClick(); assertTrue(ch.settings.looks.isEmpty())
        rule.onNodeWithText("16:9 lebar").performScrollTo().performClick(); rule.onNodeWithText("540p, paling cepat").performScrollTo().performClick(); rule.onNodeWithText("Video berikutnya 960 x 540 piksel.").performScrollTo().assertIsDisplayed(); shot("channel-ukuran")
    }

    private val looks = Looks(1L, listOf(Look("manga", "Manga hitam", "Komik"), Look("cat-air", "Cat air", "Lukisan")))
    private val songs = Songs(1L, listOf(Song("Dewdrop Fantasy", 185, 0, listOf(MusicMood.EDUKASI, MusicMood.HARU)), Song("Unseen Horrors", 241, 0, listOf(MusicMood.HOROR)), Song("Carefree", 205, System.currentTimeMillis(), listOf(MusicMood.CERIA))))
    private fun plan() = app.core.state.value.channel(Platform.YOUTUBE).settings.long

    @Test fun `setelan yang diubah beruntun tidak saling menghapus`() {
        val p = Platform.TIKTOK
        repeat(60) { i ->
            app.core.channel(p) { it.copy(enabled = i % 2 == 0) }; Thread.sleep(i % 7L)
            app.core.channel(p) { it.copy(long = it.long.copy(wish = "ke-$i")) }; Thread.sleep(i % 5L)
            val now = app.core.state.value.channel(p).settings; assertEquals("putaran $i", (i % 2 == 0) to "ke-$i", now.enabled to now.long.wish)
        }
    }

    @Test fun `musik dipilih sendiri, disaring menurut suasana, dan diatur kerasnya`() {
        var tune by mutableStateOf(Tune()); show { Column(Modifier.verticalScroll(rememberScrollState())) { id.studio3d.app.ui.Panel { id.studio3d.app.ui.MusicSettings(app, tune, false, songs) { f -> tune = f(tune) } } } }; shot("musik-otomatis")
        rule.onNodeWithText("Cari judul lagu").assertDoesNotExist(); rule.onNodeWithText("Pilih sendiri").performClick(); rule.onNodeWithText("Dewdrop Fantasy").assertExists(); rule.onNodeWithText("Baru: Carefree").assertExists()
        rule.onNodeWithText("Horor").performScrollTo().performClick(); rule.onNodeWithText("Dewdrop Fantasy").assertDoesNotExist(); rule.onNodeWithText("Unseen Horrors").performClick(); assertEquals(listOf("Unseen Horrors"), tune.picked)
        rule.onNodeWithText("Semua lagu").performScrollTo().performClick(); rule.onNodeWithText("Cari judul lagu").performTextInput("dew"); rule.onNodeWithText("Unseen Horrors").assertDoesNotExist(); rule.onNodeWithText("Dewdrop Fantasy").performClick(); rule.onNodeWithText("2 lagu dipakai bergantian.").assertExists(); shot("musik-pilih")
        rule.onNode(isToggleable() and !hasText("lagu", true) and !hasText("Dewdrop", true)).performScrollTo().performClick(); assertTrue(!tune.effects); rule.onNodeWithText("Tanpa musik").performScrollTo().performClick(); rule.onNodeWithText("Keras musik", substring = true).assertDoesNotExist(); rule.onNodeWithText("CC BY 4.0", substring = true).assertDoesNotExist()
    }

    @Test fun `video panjang punya kartu sendiri di tab atur`() {
        val yt = Platform.YOUTUBE; app.core.channel(yt) { it.copy(enabled = true) }
        show { val s by app.core.state.collectAsState(); Column(Modifier.verticalScroll(rememberScrollState())) { LongVideo(app, s.channel(yt), looks, songs) { f -> app.core.channel(yt, f) } } }
        rule.onNodeWithText("Durasi", substring = true).assertDoesNotExist(); rule.onNode(isToggleable()).performClick(); rule.waitUntil(5_000) { plan().enabled }
        rule.onNodeWithText("Durasi sekitar 10 menit").assertExists()
        fun slide(to: Float) = rule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo(plan().minutes.toFloat(), 5f..20f, 14)))[0].performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
        slide(99f); rule.waitUntil(5_000) { plan().minutes == 20 }; slide(0f); rule.waitUntil(5_000) { plan().minutes == 5 }; shot("panjang-durasi")
        rule.onNodeWithText("Tambah tokoh").performScrollTo().performClick(); rule.onNodeWithText("Nama tokoh 1").performScrollTo().performTextInput("Raka"); rule.waitUntil(5_000) { plan().people.single().name == "Raka" }; assertTrue("suara bawaan mengikuti tema", plan().narrators.isEmpty())
        rule.onNodeWithText("Perempuan").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().people.single().sex == Sex.WANITA }; rule.onNodeWithText("Suara otomatis").performScrollTo().performClick(); rule.onNodeWithText("Fenrir, semangat (Pria)").assertDoesNotExist(); rule.onNodeWithText("Despina, mulus (Wanita)").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().people.single().voice == "Despina" }; rule.onNodeWithText("Dengar Despina").assertExists(); shot("panjang-tokoh")
        rule.onNodeWithText("Laki-laki").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().people.single().let { it.sex == Sex.PRIA && it.voice.isEmpty() } }
        // Anak laki-laki boleh bersuara tinggi; begitu dewasa, suara itu dilepas.
        rule.onNodeWithText("Anak").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().people.single().age == Age.ANAK }; rule.onNodeWithText("Suara otomatis").performScrollTo().performClick(); rule.onNodeWithText("Leda, muda (Wanita)").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().people.single().voice == "Leda" }; shot("panjang-umur")
        rule.onNodeWithText("Dewasa").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().people.single().let { it.age == Age.DEWASA && it.voice.isEmpty() } }
        rule.onNodeWithText("Ikut ceritanya").assertExists(); rule.onAllNodesWithText("Komedi")[0].performScrollTo().performClick(); rule.waitUntil(10_000) { rule.onAllNodesWithText("jenaka dan ceria", substring = true).fetchSemanticsNodes().isNotEmpty() }; shot("panjang-tema")
        rule.onNodeWithText("Musik dan bunyi film").performScrollTo(); shot("panjang-musik"); rule.onAllNodesWithText("Sejarah")[0].performScrollTo().performClick(); rule.waitUntil(10_000) { rule.onAllNodesWithText("narator dokumenter", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Charon").performScrollTo().performClick(); rule.onNodeWithText("Sadaltager, berwibawa (Pria)").performClick(); rule.waitUntil(5_000) { plan().narrators.firstOrNull()?.voice == "Sadaltager" }; assertEquals(4, plan().narrators.size); rule.onNodeWithText("Ikuti tema lagi").assertExists()
        rule.onNodeWithText("Memikat").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().manner == Manner.MEMIKAT }; rule.onNodeWithText("Seperti membocorkan rahasia besar sedikit demi sedikit.").assertExists()
        rule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(100f, 80f..125f, 8))).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(110f) }; rule.waitUntil(5_000) { plan().tempo == 110 }; rule.onNodeWithText("Tempo bicara 110%").assertExists(); shot("panjang-pencerita")
        rule.onNodeWithText("Manga hitam").performScrollTo().performSemanticsAction(SemanticsActions.OnClick); rule.waitUntil(5_000) { plan().looks == listOf("manga") }; shot("panjang-gaya")
        rule.onNodeWithText("3D").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().solid }; assertEquals(listOf("manga"), plan().looks); shot("panjang-3d")
        rule.onNodeWithText("Cerita film").performScrollTo().performClick(); rule.waitUntil(5_000) { plan().mode == TaleMode.FILM }; rule.onNodeWithText("3D").assertDoesNotExist(); rule.onNodeWithText("Tambah tokoh").assertDoesNotExist(); rule.onNodeWithText("Pilih film dari ponsel").assertExists()
        rule.onNodeWithText("Editing cerita film").assertExists(); rule.onNodeWithText("Gaya Opuscar untuk teks dan halaman panel").performScrollTo(); rule.onNodeWithText("Cat air").performScrollTo().performSemanticsAction(SemanticsActions.OnClick); rule.waitUntil(5_000) { "cat-air" in plan().looks }; shot("panjang-film-gaya")
        rule.onNodeWithText("Atau tautan film").performScrollTo().performTextInput("https://contoh.id/filmku.mp4"); rule.waitForIdle(); rule.onNodeWithText("Atau tautan film").assertExists(); shot("panjang-film")
        rule.onNodeWithText("Buat satu sekarang").performScrollTo().performClick(); rule.waitUntil(10_000) { rule.onAllNodesWithText("Centang dulu", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10_000) { app.core.state.value.channel(yt).settings.long.filmUri.isNotEmpty() }
    }

    @Test fun `video panjang memperlihatkan kemajuan bab dan meja editornya`() {
        val lines = listOf(Speech(1, "Malam itu lampu rumah di ujung jalan menyala lagi, padahal pemiliknya sudah lama pergi."), Speech(1, "Siapa di sana? Tolong jangan bercanda.", name = "Dewi"))
        val tale = Tale(minutes = 5, people = listOf(Hero("Raka", "jaket biru", Sex.PRIA, Age.ANAK, "Leda"), Hero("Dewi", "gaun putih", Sex.WANITA, Age.TUA, "Gacrux")), narrators = plan().narrators, chapters = listOf(Chapter("Lampu yang menyala", lines = lines, reel = "x"), Chapter("Langkah kaki", lines = lines), Chapter("Pintu terakhir", lines = lines)))
        val job = Job(id = "p1", platform = Platform.YOUTUBE, createdAt = now, slotAt = now, stage = Stage.MODEL, kind = JobKind.LONG, tale = tale, script = Script("Rahasia Rumah di Ujung Jalan", "", emptyList(), emptyList()))
        app.core.channel(Platform.YOUTUBE) { it.copy(long = it.long.copy(enabled = true)) }
        show { Column(Modifier.verticalScroll(rememberScrollState())) { JobCard(app, job); JobCard(app, job.copy(id = "p2", tale = tale.copy(mode = TaleMode.FILM, movie = Movie("Film Lama (1940)", "https://archive.org/details/x", "Domain publik")))) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Berhenti, karena", substring = true).fetchSemanticsNodes().size == 1 }
        rule.onAllNodesWithText("1 dari 3 bab sudah digambar")[0].assertExists(); rule.onNodeWithText("Berhenti, karena", substring = true).assertExists()
        rule.onAllNodesWithText("Sunting video")[0].performScrollTo().performClick(); rule.onNodeWithText("Bab 2").performScrollTo().performClick(); rule.onNodeWithText("Langkah kaki").assertExists(); shot("panjang-editor")
        rule.onAllNodesWithText("Ubah")[1].performSemanticsAction(SemanticsActions.OnClick); rule.onNodeWithText("Bab 2 baris 2").assertExists(); rule.onNodeWithText("Yang mengucapkan").assertExists(); rule.onNodeWithText("Jadikan perempuan").assertExists(); rule.onNodeWithText("Jadikan laki-laki").assertExists(); rule.onNodeWithText("Laki-laki, anak").assertExists(); rule.onNodeWithText("Perempuan, lansia").assertExists(); rule.onNodeWithText("Yang mengucapkan").performScrollTo(); shot("panjang-pembicara")
        rule.onNodeWithText("Minta ubahan ke AI").performScrollTo().performTextInput("lebih tegang"); rule.onNodeWithText("Kerjakan").performScrollTo().performClick(); rule.waitUntil(10_000) { rule.onAllNodesWithText("Video itu sudah dihapus").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `logo berpindah tanpa menutupi teks dan tombol`() {
        val icon = File(app.filesDir, "ikon.png").apply { outputStream().use { Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, it) } }.path
        for ((w, h) in listOf(720 to 1280, 720 to 900, 720 to 720, 1280 to 720)) for (seed in 1..20) {
            val o = id.studio3d.app.media.Overlay(w, h, -1, logo = icon, roam = seed * 37); val side = minOf(w.toFloat(), h * 0.75f) * 0.12f; val all = (0..1800).map { o.badgeAt(it / 30f) }
            assertTrue(all.all { (x, y) -> x >= 0 && x + side <= w && y >= 0 && y + side < h * 0.6f }); assertTrue("tidak melompat", all.zipWithNext().all { (a, b) -> kotlin.math.hypot(a.first - b.first, a.second - b.second) < w * 0.16f })
            val stops = (0..12).map { o.badgeAt(it * 4.5f + 2f) }; assertTrue(stops.zipWithNext().all { (a, b) -> a != b } && stops.toSet().size >= 4)
            if (h == 1280) assertTrue("di atas tombol aplikasi", stops.all { (x, y) -> x < 360 || y + side < 560 })
        }
        val still = id.studio3d.app.media.Overlay(1280, 720, -1, logo = icon); assertEquals(1, (0..60).map { still.badgeAt(it * 1f) }.toSet().size)
        val o = id.studio3d.app.media.Overlay(720, 1280, -1, logo = icon, roam = 5); assertTrue(o.draw(emptyList(), 0f, "", 0, 0f)); assertTrue("diam tidak digambar ulang", !o.draw(emptyList(), 0f, "", 0, 1f)); assertTrue(o.draw(emptyList(), 0f, "", 0, 4.7f))
    }

    @Test fun `teks manga tetap di kiri tengah dan muat di layar`() {
        for (t in listOf("Lari!", "Ia tidak sadar pintunya sudah terkunci rapat", "Mempertanggungjawabkan ketidakbertanggungjawaban")) {
            val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888); id.studio3d.app.media.mangaNote(android.graphics.Canvas(b), 1280, 720, t)
            val px = IntArray(1280 * 720); b.getPixels(px, 0, 1280, 0, 0, 1280, 720); val on = px.indices.filter { px[it] != 0 }; val x = on.map { it % 1280 }; val y = on.map { it / 1280 }
            assertTrue("$t ${x.min()}..${x.max()} ${y.min()}..${y.max()}", x.min() > 20 && x.max() < 640 && kotlin.math.abs((y.min() + y.max()) / 2 - 360) < 30 && y.max() - y.min() < 300)
            if (t.startsWith("Ia")) File("build/screens").apply { mkdirs() }.resolve("teks-manga.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `ukuran karakter dibandingkan dulu sebelum dipakai`() {
        val id = "YOUTUBE-WRITER"; val raw = File(app.filesDir, "uji.unggahan").apply { writeBytes(Native.mesh("KUCING", 0, 0)) }
        fun me() = app.core.state.value.staff.first { it.id == id }
        val file = kotlinx.coroutines.runBlocking { (app.core.call("prepare", args("file" to raw.path, "title" to "kucing.glb")) as kotlinx.serialization.json.JsonObject).getValue("file").let { (it as kotlinx.serialization.json.JsonPrimitive).content } }
        assertEquals("belum dipakai siapa pun", "", me().character)
        app.core.send("character", args("id" to id, "file" to file, "size" to 0.8)); rule.waitUntil(10_000) { me().character == file && app.core.state.value.figures[file]?.size == 0.8f }
        val peers = colleagues(app.core.state.value, me()); assertTrue(peers.first().file.isEmpty() && peers.none { it.file == file })
        assertTrue(compare(1.4f, peers.first(), true).startsWith("40% lebih tinggi daripada ${peers.first().name}"))
        assertEquals(listOf("Robot bawaan"), guides(app.core.state.value, Platform.YOUTUBE).map { it.name })
        show { val s by app.core.state.collectAsState(); Column(Modifier.verticalScroll(rememberScrollState())) { val e = s.staff.first { it.id == id }; EmployeeCard(app, e, null, s.figures[e.character]) } }
        rule.onNodeWithText("Ubah").performClick(); rule.onNodeWithText("Ubah ukuran").performScrollTo().performClick()
        rule.onNodeWithText("Tinggi 112 cm").assertExists(); rule.onNodeWithText("Besar").performScrollTo().performClick(); rule.onNodeWithText("Tinggi 182 cm").assertExists()
        assertEquals("menggeser saja belum mengubah apa pun", 0.8f, app.core.state.value.figures[file]!!.size, 0f)
        rule.onNodeWithText("Simpan ukuran").performScrollTo().performClick(); rule.waitUntil(10_000) { app.core.state.value.figures[file]?.size == 1.3f }
    }

    @Test fun `layar monitor berisi hasil kerja dan hanya dibuat ulang bila berubah`() {
        val s = sample(); val screens = id.studio3d.app.media.Screens { 0 }; val e = staff.first { it.id == "YOUTUBE-WRITER" }
        val a = screens.monitor(e, null, s, true, { null }, null)
        assertTrue(a.seen < 0.5f); assertEquals(0f, a.top(0f), 0f)
        assertTrue((0..2000).map { a.top(it * 0.1f) }.let { t -> t.max() + a.seen <= 1.001f && t.min() >= 0f && t.zipWithNext().all { (x, y) -> kotlin.math.abs(x - y) < 0.02f } })
        val b = screens.monitor(e, Working("Menulis naskah", now), s, true, { null }, a); assertTrue(a !== b)
        for ((n, x) in listOf("monitor" to a.page, "papan" to screens.board(null, "Papan Produksi Kantor", "Catatan", s, null).page, "papan-yt" to screens.board(Platform.YOUTUBE, "Papan Produksi YouTube", "", s, null).page))
            File("build/screens").apply { mkdirs() }.resolve("$n.png").outputStream().use { x.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `layar besar memilih isinya dan tidak mencampur tim`() {
        val s = sample(); val screens = id.studio3d.app.media.Screens { 0 }; val min = 60_000L; val yt = Platform.YOUTUBE
        assertEquals(Show.SURVEI, screens.show(true, true, null, 9 * min)); assertEquals(Show.FILM, screens.show(false, true, null, 9 * min)); assertEquals(Show.INFO, screens.show(false, true, null, 2 * min))
        assertEquals("tanpa film tetap ada isinya", Show.INFO, screens.show(false, false, Show.FILM)); assertEquals(Show.FILM, screens.show(true, true, Show.FILM))
        for (p in Platform.entries) assertEquals(setOf(p), screens.news(p, s).map { it.first }.toSet())
        assertEquals(Platform.entries.take(3).toSet(), screens.news(null, s).map { it.first }.toSet())
        val live = mapOf("YOUTUBE-TREND" to Working("Meriset tren dan ide konten", now - 75_000), "YOUTUBE-WRITER" to Working("Menulis naskah", now - 12_000), "TIKTOK-WRITER" to Working("Menulis naskah", now))
        val page = Page(screens.address(staff.first { it.id == "YOUTUBE-TREND" }, s)!!, Bitmap.createBitmap(206, 550, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF88AACC.toInt()) }, now)
        val team = staff.filter { it.platform == yt }
        val survey = screens.tv(Show.SURVEI, yt, team, live, null, s, { u -> page.takeIf { it.url == u } }, null)
        val all = screens.tv(Show.SURVEI, null, staff, live, null, s, { null }, null)
        val film = screens.tv(Show.FILM, yt, team, live, Cinema.FILMS[0], s, { null }, null)
        assertTrue(survey.key.startsWith("survei") && film.key.startsWith("film")); assertEquals(Cinema.WIDE, film.page.width)
        for ((n, x) in listOf("tv-survei" to survey.page, "tv-kantor" to all.page, "tv-film" to film.cover, "tv-info" to screens.tv(Show.INFO, yt, team, live, null, s, { null }, null).page))
            File("build/screens").apply { mkdirs() }.resolve("$n.png").outputStream().use { x.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `percakapan dibaca bergantian`() {
        val t = Talk(now, "a", "b", "satu", "dua", true, listOf("tiga", "empat")); assertEquals(listOf("satu", "dua", "tiga", "empat"), t.lines); assertEquals(listOf("satu"), t.copy(reply = "", more = emptyList()).lines)
    }

    @Test fun `karyawan yang bekerja selalu mendapat meja`() {
        val first = seat(emptyList(), staff, emptyMap(), 16)
        assertEquals(16, first.map { it.id }.distinct().size)
        val outside = staff.first { e -> first.none { it.id == e.id } }
        val next = seat(first, staff, mapOf(outside.id to Working("x", now)), 16)
        assertEquals(15, next.count { it in first }); assertEquals(1, next.count { it.id == outside.id })
    }
}
