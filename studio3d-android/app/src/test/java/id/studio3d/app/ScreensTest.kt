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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import id.studio3d.app.core.*
import id.studio3d.app.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

class QuietApp : StudioApp() { override fun startHeartbeat() = Unit }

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

    private fun show(content: @Composable () -> Unit) = rule.setContent { StudioTheme { Surface(color = Paper) { content() } } }

    private fun sample(): AppState {
        val script = Script("Kenapa sehari di Venus lebih lama dari setahun?", "Kamu mau tinggal di sana?", listOf("fakta"), listOf("a"))
        return AppState(
            staff = staff,
            channels = Platform.entries.mapIndexed { i, p -> Channel(
                p, ChannelSettings(enabled = i < 3), accountName = "@robofakta",
                snapshots = (0..13L).map { d -> Snapshot(LocalDate.now().minusDays(13 - d).toString(), (d * d * 160 + d * 900) / (i + 1), d * 80, 400 + d * 31) },
                hours = (1..7).flatMap { d -> listOf(7, 12, 17, 19, 21).map { h -> HourScore(d, h, (h * 7 + d * 11) % 70 + 25) } }, hoursNote = "Contoh catatan analis.",
                metricsAt = now, playbook = Playbook(listOf("Hook berupa pertanyaan"), listOf("Intro lebih dari 2 detik"), 1, now, listOf("v1: Hook pertanyaan lebih kuat")),
            ) },
            jobs = listOf(
                Job("1", Platform.YOUTUBE, now + 3_600_000, now, Stage.RENDER, script = script),
                Job("2", Platform.TIKTOK, now + 7_200_000, now, Stage.SCRIPT, idea = Idea("Lebah bisa mengenali wajah manusia", "", "", "", "", 80)),
                Job("3", Platform.YOUTUBE, now - 90_000_000, now, Stage.LIVE, script = script, url = "https://x", publishedAt = now - 90_000_000, metrics = Metrics(12_400, 830, 41, 0, now)),
                Job("4", Platform.YOUTUBE, now - 9_000_000, now, Stage.FAILED, script = script, error = "Akun YouTube belum terhubung", failedStage = Stage.READY),
            ),
            log = listOf(LogEntry(now, "YOUTUBE-RENDER", Platform.YOUTUBE, "Merender video"), LogEntry(now, null, Platform.TIKTOK, "Koneksi terputus", true)),
            report = DailyReport(now, "YouTube memimpin, TikTok perlu hook lebih cepat", listOf("Tayangan YouTube naik", "Facebook belum aktif"), "Uji hook di bawah 2 detik di TikTok"),
        )
    }

    @Test fun `kantor menampilkan siapa yang sedang bekerja`() {
        val s = sample()
        val live = mapOf("YOUTUBE-RENDER" to Working("Merender \"Kenapa sehari di Venus lebih lama dari setahun?\"", now - 75_000), "TIKTOK-WRITER" to Working("Menulis naskah", now - 12_000))
        show { Office(s, live, mapOf(SecretKeys.OPENROUTER to "x", SecretKeys.GEMINI to "x"), true, {}, {}) }
        rule.onNodeWithText("2 orang sedang bekerja").assertIsDisplayed()
        shot("kantor")
    }

    @Test fun `kantor kosong menuntun pemasangan`() {
        var opened = ""
        show { Office(AppState(staff = staff), emptyMap(), emptyMap(), false, {}) { opened = it } }
        rule.onNodeWithText("Isi kunci OpenRouter").performClick()
        assertEquals("pengaturan", opened)
        shot("kantor-kosong")
    }

    private fun channel(tab: String, name: String) {
        show { ChannelPage(app, Platform.YOUTUBE, sample(), mapOf("YOUTUBE-WRITER" to Working("Menulis naskah", now)), emptyMap()) }
        rule.onNodeWithText(tab).performClick()
        shot(name)
    }

    @Test fun `halaman konten`() = channel("Konten", "channel-konten")
    @Test fun `halaman analitik`() = channel("Analitik", "channel-analitik")
    @Test fun `halaman tim`() = channel("Tim", "channel-tim")
    @Test fun `halaman atur`() = channel("Atur", "channel-atur")
    @Test fun `halaman kantor channel`() = channel("Kantor", "channel-kantor")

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

    @Test fun `bengkel dan pengaturan`() {
        val page = androidx.compose.runtime.mutableStateOf(0)
        show { if (page.value == 0) WorkshopPage(app, sample(), {}, {}) else CompanySettingsPage(app, sample(), emptyMap(), {}, {}) }
        shot("bengkel"); page.value = 1; shot("pengaturan")
    }

    @Test fun `bilah bawah memuat semua tab`() { rule.setContent { StudioUi(app) }; rule.onNodeWithText("Clipper").assertIsDisplayed(); shot("utama") }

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

    @Test fun `karyawan yang bekerja selalu mendapat meja`() {
        val first = seat(emptyList(), staff, emptyMap(), 16)
        assertEquals(16, first.map { it.id }.distinct().size)
        val outside = staff.first { e -> first.none { it.id == e.id } }
        val next = seat(first, staff, mapOf(outside.id to Working("x", now)), 16)
        assertEquals(15, next.count { it in first }); assertEquals(1, next.count { it.id == outside.id })
    }
}
