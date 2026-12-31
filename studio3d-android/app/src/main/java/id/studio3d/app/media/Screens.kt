package id.studio3d.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Desk
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Job
import id.studio3d.app.core.JobKind
import id.studio3d.app.core.LogEntry
import id.studio3d.app.core.Media
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Isi satu layar: [page] boleh lebih tinggi dari layarnya, [cover] lapisan diam di depannya. [key] sama berarti isinya sama,
 * sehingga tidak perlu digambar atau dikirim ulang.
 */
class Sheet(val key: String, val page: Bitmap, val cover: Bitmap, aspect: Float) {
    /** Bagian halaman yang terlihat sekaligus, 0..1. */
    val seen = (page.width / aspect / page.height).coerceAtMost(1f)
    /** Lama membaca dari atas ke bawah dalam detik, sebanding dengan panjangnya. */
    private val span = page.height * (1 - seen) / page.width * 9f
    /** Digulir pelan ke bawah lalu kembali, seperti orang membaca. */
    fun top(t: Float): Float {
        if (seen >= 0.999f) return 0f
        val turn = t / (span + 3f) % 2f; val at = if (turn < 1) turn else 2 - turn
        return at * at * (3 - 2 * at) * (1 - seen)
    }
}

/** Yang tampil di layar besar: pekerjaan tim saat ini, info terbaru untuk tim itu, atau tontonan. */
enum class Show(val label: String) { SURVEI("Aktivitas tim"), INFO("Info terbaru"), FILM("Film") }

/** Menggambar isi papan tulis, TV, dan monitor dari data perusahaan yang sebenarnya dan halaman web yang benar-benar dibuka. */
class Screens(private val progress: (Boolean) -> Int) {
    private val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val hand = Typeface.create("casual", Typeface.BOLD)
    private val sans = Typeface.SANS_SERIF
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    /** Alamat yang relevan dengan tugas seseorang, atau null bila layarnya berisi pekerjaannya sendiri. */
    fun address(e: Employee, s: AppState): String? {
        // Halaman yang benar-benar dibaca atau ditayangkan karyawan itu didahulukan.
        s.desks[e.id]?.let { d -> if (d.url.startsWith("https://")) return d.url; if (d.text.isNotBlank() && e.role !in WATCHERS) return null }
        val job = current(e.platform, s)
        val topic = job?.idea?.title ?: e.platform?.let { s.channel(it).ideas.firstOrNull()?.title ?: s.channel(it).settings.niche } ?: s.channels.firstOrNull { it.settings.enabled }?.settings?.niche ?: "video pendek"
        return when (e.role) {
            Role.TREND, Role.SPECIALIST -> youtube(topic)
            Role.TIMING -> "https://trends.google.com/trending?geo=${s.company.country}"
            Role.WRITER -> if (job?.script == null) "https://id.m.wikipedia.org/w/index.php?search=${Uri.encode(topic)}" else null
            Role.AFFILIATE -> s.products.lastOrNull()?.link?.takeIf { it.startsWith("https://") }
            Role.PUBLISHER -> s.jobs.filter { it.platform == e.platform && it.stage == Stage.LIVE }.maxByOrNull { it.publishedAt }?.url?.takeIf { it.startsWith("https://") }
            else -> null
        }
    }

    /**
     * Sumber info terbaru untuk layar besar beserta tim yang membacanya. Tiap tim hanya membuka sumber untuk platform dan niche-nya
     * sendiri; di kantor pusat keempatnya bergiliran.
     */
    fun news(platform: Platform?, s: AppState): List<Pair<Platform, String>> {
        val channels = s.channels.filter { if (platform == null) it.settings.enabled else it.platform == platform }.ifEmpty { s.channels.take(1) }
        val each = channels.map { ch ->
            val topic = ch.ideas.firstOrNull()?.title ?: ch.settings.niche; val c = s.company.country
            val own = when (ch.platform.media) {
                Media.YOUTUBE -> youtube("$topic shorts")
                Media.TIKTOK -> "https://www.tiktok.com/tag/${Uri.encode(ch.settings.niche.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 3 }.take(1).joinToString("").ifEmpty { "faktaunik" })}"
                Media.INSTAGRAM -> google("tren reels instagram $topic")
                Media.FACEBOOK -> google("reels facebook viral $topic")
            }
            listOf(own, "https://news.google.com/search?q=${Uri.encode(ch.settings.niche)}&hl=id&gl=$c&ceid=$c:id", "https://trends.google.com/trending?geo=$c").map { ch.platform to it }
        }
        return (0..2).flatMap { i -> each.map { it[i] } }.distinctBy { it.second }
    }
    private fun google(q: String) = "https://www.google.com/search?q=${Uri.encode(q)}"

    /** Yang pantas tampil di layar besar: pekerjaan yang sedang berjalan, lalu bergantian info terbaru dan tontonan. */
    fun show(busy: Boolean, reels: Boolean, wish: Show?, now: Long = System.currentTimeMillis()): Show = when {
        wish != null -> if (wish == Show.FILM && !reels) Show.INFO else wish
        busy -> Show.SURVEI
        reels && now / 60_000 % 20 >= 5 -> Show.FILM
        else -> Show.INFO
    }

    private fun youtube(q: String) = "https://m.youtube.com/results?search_query=${Uri.encode(q)}"
    private fun current(platform: Platform?, s: AppState): Job? = s.jobs.filter { (platform == null || it.platform == platform) && it.stage !in setOf(Stage.LIVE, Stage.SHARE, Stage.REMOVED) && it.kind != JobKind.CLIP }.minByOrNull { it.slotAt }

    fun monitor(e: Employee, work: Working?, s: AppState, here: Boolean, web: (String) -> Page?, old: Sheet?): Sheet {
        val minute = System.currentTimeMillis() / 60_000
        val url = address(e, s); val page = url?.let(web); val desk = s.desks[e.id]
        val key = when {
            !here -> "pergi ${e.name} $minute"
            page != null -> "web ${page.url} ${page.at} ${work?.task}"
            desk != null -> "hasil ${desk.at} ${work?.task} $minute"
            else -> "meja ${e.name} ${work?.task} $minute ${progress(current(e.platform, s)?.kind == JobKind.LONG)} ${current(e.platform, s).hashCode()} ${s.channels.hashCode()} ${s.jobs.size}"
        }
        if (key == old?.key) return old
        val w = 576f; val h = 348f; val color = 0xFF shl 24 or (e.platform?.accent ?: 0x3B4A6B)
        fun status(c: Canvas) { if (work != null) { box(c, 0f, h - 40, w, 40f, INK); line(c, "● ${work.task}", 14f, h - 13, 20f, SUN, bold, w - 28) } }
        fun top(c: Canvas) { box(c, 0f, 0f, w, 44f, color); line(c, "${e.name}, ${e.title}", 16f, 30f, 22f, WHITE, bold, w - 120); line(c, clock(System.currentTimeMillis()), w - 74, 30f, 20f, WHITE, sans, 70f) }
        val body = when {
            !here -> draw(576, 348) { c -> lock(c, w, h, e.name) }
            page != null -> tall(page, w, h, 38f, if (work != null) 40f else 0f)
            desk != null -> paper(desk, w, h)
            else -> draw(576, 348) { c -> c.drawColor(0xFFF7F8FB.toInt()); desk(c, e, s, w, h, color, url != null) }
        }
        return Sheet(key, body, draw(576, 348) { c -> if (here) { if (page != null) bar(c, page.url, w, 38f) else top(c); status(c) } }, w / h)
    }

    /** Layar besar. [staff] orang-orang yang pekerjaannya ditampilkan, [reel] tontonan yang sedang diputar. */
    fun tv(show: Show, platform: Platform?, staff: List<Employee>, working: Map<String, Working>, reel: Reel?, s: AppState, web: (String) -> Page?, old: Sheet?): Sheet {
        val now = System.currentTimeMillis(); val busy = staff.filter { it.id in working }.sortedBy { working.getValue(it.id).since }
        val ids = staff.map { it.id }.toSet(); val feed = s.log.filter { if (platform == null) it.employeeId == null || it.employeeId in ids else it.platform == platform }
        val news = if (show == Show.INFO) news(platform, s) else emptyList()
        // Halaman berganti tiap tiga menit; yang belum terbuka dilewati.
        val page = if (news.isEmpty()) null else (now / 180_000).toInt().let { n -> news.indices.firstNotNullOfOrNull { web(news[(n + it) % news.size].second) } }
        val survey = show == Show.SURVEI && busy.isNotEmpty(); val film = show == Show.FILM && reel != null
        val key = when { film -> "film ${reel!!.source}"; survey -> "survei ${now / 1500}"; page != null -> "web ${page.url} ${page.at}"; else -> "log $show ${feed.firstOrNull()?.at} ${s.company.liveScreens}" }
        if (key == old?.key) return old
        val w = 960f; val h = 540f
        return when {
            film -> Sheet(key, draw(Cinema.WIDE, Cinema.HIGH) { c -> c.drawColor(0xFF000000.toInt()) }, draw(960, 540) { c -> box(c, 0f, h - 40, w, 40f, 0x99000000.toInt()); line(c, "▶ ${reel!!.title}  ·  ${reel.credit}", 18f, h - 13, 22f, WHITE, sans, w - 36) }, w / h)
            survey -> Sheet(key, survey(platform, busy, working, feed, s, web, now), EMPTY, w / h)
            page != null -> Sheet(key, tall(page, w, h, 60f, 0f), draw(960, 540) { c -> bar(c, page.url, w, 60f) }, w / h)
            else -> Sheet(key, draw(960, 540 + feed.take(14).size * 44) { c ->
                c.drawColor(INK); line(c, if (show == Show.INFO && s.company.liveScreens) "Membuka info terbaru…" else "Aktivitas terakhir ${platform?.label?.let { "tim $it" } ?: "kantor"}", 48f, 100f, 46f, WHITE, bold, 860f)
                text(c, feed.take(14).joinToString("\n") { "${clock(it.at)}  ${it.text}" }.ifEmpty { "Belum ada kegiatan." }, 48f, 150f, 860f, 30f, 0xFFD5DBE6.toInt(), sans, 24)
            }, EMPTY, w / h)
        }
    }

    /** Dinding pantau: satu kotak untuk tiap orang yang sedang bekerja, berisi halaman yang ia baca atau hasil yang ia tulis. */
    private fun survey(platform: Platform?, busy: List<Employee>, working: Map<String, Working>, feed: List<LogEntry>, s: AppState, web: (String) -> Page?, now: Long) = draw(960, 540) { c ->
        c.drawColor(0xFF0D1220.toInt())
        p.color = if (now / 1500 % 2 == 0L) 0xFFFF4B3E.toInt() else 0xFF8E2A24.toInt(); c.drawCircle(30f, 30f, 9f, p)
        line(c, "LANGSUNG  ${platform?.label?.let { "Tim $it" } ?: "Semua tim"}, ${busy.size} orang bekerja", 50f, 40f, 27f, WHITE, bold, 760f); line(c, day(now, "HH.mm.ss"), 850f, 39f, 24f, 0xFFB8C2D6.toInt(), sans, 100f)
        val some = busy.take(6); val cols = if (some.size == 1) 1 else if (some.size <= 4) 2 else 3; val rows = (some.size + cols - 1) / cols
        val bw = (960f - 12f * (cols + 1)) / cols; val bh = (430f - 12f * (rows - 1)) / rows
        for ((i, e) in some.withIndex()) {
            val x = 12f + (i % cols) * (bw + 12); val y = 56f + (i / cols) * (bh + 12); val work = working.getValue(e.id); val page = address(e, s)?.let(web); val desk = s.desks[e.id]
            c.save(); c.clipRect(x, y, x + bw, y + bh); box(c, x, y, bw, bh, 0xFFF7F8FB.toInt())
            val high = bh - 58
            if (page != null) {
                // Halamannya ikut bergulir seperti di meja orangnya.
                val seen = (high / bw * page.image.width).coerceAtMost(page.image.height.toFloat()); val rest = page.image.height - seen
                val at = rest * (0.5f - 0.5f * kotlin.math.cos((now - work.since) / 45_000f))
                c.drawBitmap(page.image, android.graphics.Rect(0, at.toInt(), page.image.width, (at + seen).toInt()), RectF(x, y + 58, x + bw, y + bh), smooth)
            } else text(c, desk?.takeIf { it.text.isNotBlank() }?.let { "Hasil terakhir ${clock(it.at)}: ${it.text}" } ?: "Tugasnya: ${e.jobDesk}", x + 14, y + 68, bw - 28, if (cols == 3) 17f else 21f, 0xFF3A4457.toInt(), sans, (high / if (cols == 3) 21 else 26).toInt().coerceAtLeast(1))
            box(c, x, y, bw, 58f, 0xFF shl 24 or (e.platform?.accent ?: 0x3B4A6B))
            val sec = (now - work.since).coerceAtLeast(0) / 1000; line(c, "%d:%02d".format(sec / 60, sec % 60), x + bw - 66, y + 24, 19f, WHITE, bold, 60f)
            line(c, "${e.name}, ${e.title}${if (platform == null) e.platform?.let { " ${it.label}" }.orEmpty() else ""}", x + 12, y + 24, 20f, WHITE, bold, bw - 84); line(c, work.task, x + 12, y + 48, 18f, 0xFFFFF1C4.toInt(), sans, bw - 24)
            c.restore()
        }
        feed.firstOrNull()?.let { line(c, "${clock(it.at)}  ${it.text}", 14f, 522f, 22f, SUN, sans, 930f) }
    }

    /** Foto halaman web utuh, dengan ruang di atas untuk bilah alamat dan di bawah untuk bilah tugas. */
    private fun tall(page: Page, w: Float, h: Float, top: Float, bottom: Float): Bitmap {
        val high = page.image.height * w / page.image.width
        return draw(w.toInt(), (high + top + bottom).coerceIn(h, 4000f).toInt()) { c -> c.drawColor(WHITE); c.drawBitmap(page.image, null, RectF(0f, top, w, top + high), smooth) }
    }

    /** Hasil kerja karyawan apa adanya: naskah, storyboard, atau laporan yang baru ia tulis. */
    private fun paper(d: Desk, w: Float, h: Float): Bitmap {
        val q = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A4457.toInt(); textSize = 21f; typeface = sans }
        val body = StaticLayout.Builder.obtain(d.text, 0, d.text.length, q, (w - 36).toInt()).setLineSpacing(4f, 1f).build()
        return draw(w.toInt(), (body.height + 190f).coerceIn(h, 4000f).toInt()) { c ->
            c.drawColor(0xFFF7F8FB.toInt()); line(c, d.task, 18f, 84f, 25f, INK, bold, w - 36); line(c, "Selesai ${day(d.at)}", 18f, 112f, 18f, 0xFF7A8496.toInt(), sans, w - 36)
            c.save(); c.translate(18f, 128f); body.draw(c); c.restore()
        }
    }

    private fun bar(c: Canvas, url: String, w: Float, bar: Float) {
        box(c, 0f, 0f, w, bar, 0xFFE3E7EE.toInt())
        for ((i, k) in intArrayOf(0xFFE8605A.toInt(), 0xFFF2B93B.toInt(), 0xFF4DB560.toInt()).withIndex()) { p.color = k; c.drawCircle(bar * (0.4f + i * 0.42f), bar / 2, bar * 0.13f, p) }
        p.color = WHITE; c.drawRoundRect(RectF(bar * 1.7f, bar * 0.18f, w - bar * 0.4f, bar * 0.82f), bar / 3, bar / 3, p)
        line(c, url.removePrefix("https://"), bar * 2f, bar * 0.65f, bar * 0.42f, 0xFF4A5468.toInt(), sans, w - bar * 2.8f)
    }

    /** Dokumen kerja menurut jabatannya. */
    private fun desk(c: Canvas, e: Employee, s: AppState, w: Float, h: Float, color: Int, loading: Boolean) {
        val job = current(e.platform, s); val y = 84f
        fun head(t: String) = line(c, t, 18f, y, 24f, INK, bold, w - 36)
        fun body(t: String, n: Int = 7) = text(c, t, 18f, y + 16, w - 36, 21f, 0xFF3A4457.toInt(), sans, n)
        when (e.role) {
            Role.WRITER -> { head(job?.script?.title ?: job?.idea?.title ?: "Menunggu brief"); body(job?.script?.lines?.joinToString("\n") ?: job?.brief ?: "") }
            Role.DIRECTOR, Role.MODELER -> {
                val shots = job?.storyboard?.shots.orEmpty()
                head(job?.script?.title ?: "Belum ada storyboard")
                for ((i, x) in shots.take(6).withIndex()) {
                    val bx = 18f + (i % 3) * 184f; val by = y + 18 + (i / 3) * 112f
                    box(c, bx, by, 172f, 100f, SKY[x.setting.ordinal % SKY.size]); box(c, bx, by + 72, 172f, 28f, 0x55000000)
                    p.color = 0xFFFFC928.toInt(); c.drawRoundRect(RectF(bx + 68, by + 26, bx + 104, by + 58), 8f, 8f, p); p.color = INK; c.drawCircle(bx + 79, by + 42, 4f, p); c.drawCircle(bx + 93, by + 42, 4f, p)
                    line(c, x.headline.ifEmpty { x.setting.name.lowercase() }, bx + 8, by + 92, 16f, WHITE, bold, 156f)
                }
            }
            Role.QC -> { head("Periksa: ${job?.script?.title ?: "belum ada naskah"}"); body((job?.qcNote?.ifEmpty { null }?.let { "Catatan revisi: $it\n" } ?: "") + job?.script?.lines.orEmpty().joinToString("\n") { "✓ $it" }) }
            Role.RENDER -> {
                val busy = job?.stage == Stage.RENDER; val n = progress(job?.kind == JobKind.LONG)
                head(if (busy) job?.script?.title ?: "Render" else "Antrean render")
                if (busy) { box(c, 18f, y + 30, w - 36, 34f, 0xFFD9DEE7.toInt()); box(c, 18f, y + 30, (w - 36) * n / 100f, 34f, color); line(c, "$n% dirender", 18f, y + 100, 24f, INK, bold, 300f) }
                else body(s.jobs.filter { it.platform == e.platform && it.stage in setOf(Stage.MODEL, Stage.RENDER, Stage.READY) }.joinToString("\n") { "${it.stage.label}: ${it.script?.title ?: ""}" }.ifEmpty { "Tidak ada antrean" })
            }
            Role.PUBLISHER, Role.CHANNEL_HEAD -> { head("Jadwal tayang"); body(queue(e.platform, s).joinToString("\n") { "${day(it.slotAt)}  ${name(it)}  (${it.stage.label})" }.ifEmpty { "Belum ada video" }) }
            Role.ANALYST -> {
                val snaps = e.platform?.let { s.channel(it).snapshots }.orEmpty().takeLast(14); val top = snaps.maxOfOrNull { it.views }?.coerceAtLeast(1) ?: 1
                head(if (snaps.isEmpty()) "Belum ada angka: tunggu video pertama tayang" else "${snaps.last().views} tayangan, ${snaps.last().followers} pengikut")
                for ((i, x) in snaps.withIndex()) { val bh = 170f * x.views / top; box(c, 18f + i * 38f, y + 200 - bh, 28f, bh, color) }
            }
            Role.CLIPPER -> { head("Video sumber"); body(s.sources.takeLast(6).joinToString("\n") { "${it.stage.label}: ${it.title}" }.ifEmpty { "Belum ada video sumber" }) }
            Role.SCOUT -> { head("${s.assets.sumOf { it.models }} model 3D di gudang"); body(s.assets.sortedByDescending { it.used }.joinToString("\n") { "${it.title}: ${it.models} model" + if (it.used > 0) ", dipakai ${it.used} kali" else "" }.ifEmpty { "Sedang mendaftar pustaka gratis" }) }
            Role.AFFILIATE -> { head("Produk"); body(s.products.joinToString("\n") { "${it.name}  ${it.price}" }.ifEmpty { "Belum ada produk" }) }
            Role.DIRECTOR_GENERAL -> { head(s.report?.headline ?: "Resume harian"); body(s.report?.points?.joinToString("\n") { "• $it" } ?: "Resume pertama ditulis setelah tim punya pekerjaan.") }
            else -> {
                head(if (loading && s.company.liveScreens) "Membuka halaman…" else "Catatan riset")
                body(e.platform?.let { x -> if (e.role == Role.TIMING) s.channel(x).hoursNote else s.channel(x).ideas.joinToString("\n") { "• ${it.title}" } }.orEmpty())
            }
        }
    }

    private fun lock(c: Canvas, w: Float, h: Float, name: String) {
        c.drawColor(0xFF161C2B.toInt()); val t = clock(System.currentTimeMillis())
        p.typeface = bold; p.textSize = 84f; p.color = 0xFFE9EDF5.toInt(); c.drawText(t, (w - p.measureText(t)) / 2, h * 0.5f, p)
        val n = "$name sedang tidak di meja"; p.typeface = sans; p.textSize = 26f; p.color = 0xFF9AA5BA.toInt(); c.drawText(n, (w - p.measureText(n)) / 2, h * 0.68f, p)
    }

    /** Papan tulis: target, video dalam pengerjaan, jam tayang, dan catatan pemilik, semuanya dari data yang dipakai tim. */
    fun board(platform: Platform?, title: String, note: String, s: AppState, old: Sheet?): Sheet {
        val key = "papan $title $note ${System.currentTimeMillis() / 60_000} ${s.jobs.hashCode()} ${s.channels.hashCode()} ${s.earnedAll} ${s.strategy?.at} ${s.company.godAmount}"
        return if (key == old?.key) old else Sheet(key, paint(platform, title, note, s), EMPTY, 1280f / 606)
    }

    private fun paint(platform: Platform?, title: String, note: String, s: AppState): Bitmap = draw(1280, 606) { c ->
        c.drawColor(0xFFFCFDFD.toInt())
        // Bekas hapusan samar.
        for (i in 0..5) { p.color = 0x0A5B6475; c.drawRoundRect(RectF(120f + i * 190, 210f + i % 3 * 90, 420f + i * 190, 236f + i % 3 * 90), 14f, 14f, p) }
        line(c, title, 36f, 66f, 50f, 0xFF1B4FA8.toInt(), hand, 780f); line(c, day(System.currentTimeMillis(), "EEEE, d MMM HH.mm"), 860f, 60f, 32f, 0xFF5B6475.toInt(), hand, 390f)
        box(c, 34f, 82f, 780f, 4f, 0xFF1B4FA8.toInt())
        var y = 128f
        if (s.company.godAmount > 0) {
            val goal = platform?.let { x -> s.strategy?.orders?.firstOrNull { it.platform == x }?.goal } ?: s.company.godAmount
            val got = platform?.let { s.earned[it] ?: 0 } ?: s.earnedAll
            line(c, "TARGET GOD ${rupiah(goal)}/${s.company.godPeriod.label}, masuk ${rupiah(got)}", 40f, y, 35f, 0xFFB42B2C.toInt(), hand, 780f); y += 48
        }
        if (platform == null) for (ch in s.channels) {
            val mine = s.jobs.filter { it.platform == ch.platform && it.shareTo == null }
            line(c, ch.platform.label, 40f, y, 36f, 0xFF shl 24 or ch.platform.accent, hand, 190f)
            line(c, if (!ch.settings.enabled) "dimatikan" else "target ${ch.settings.postsPerDay}/hari, siap ${mine.count { it.stage in ready }}, tayang ${mine.count { it.stage == Stage.LIVE }}, gagal ${mine.count { it.stage == Stage.FAILED }}", 235f, y, 32f, INK, hand, 580f)
            y += 50
        } else {
            val ch = s.channel(platform); val soon = queue(platform, s)
            line(c, "Target ${ch.settings.postsPerDay} video/hari, ${soon.count { it.stage in ready }} siap", 40f, y, 36f, 0xFFB42B2C.toInt(), hand, 780f); y += 50
            for (j in soon.take(if (s.company.godAmount > 0) 3 else 4)) { line(c, "${day(j.slotAt)}  ${name(j)}", 40f, y, 31f, INK, hand, 560f); line(c, j.stage.label, 615f, y, 29f, if (j.stage in ready) 0xFF1E8A4C.toInt() else 0xFFC46A00.toInt(), hand, 205f); y += 46 }
            if (soon.isEmpty()) { line(c, "Belum ada video. Nyalakan channel ini.", 40f, y, 32f, 0xFF5B6475.toInt(), hand, 780f); y += 46 }
            val today = java.time.LocalDate.now().dayOfWeek.value; val hours = (s.fyp[platform] ?: ch.hours).filter { it.day == today }.sortedByDescending { it.score }.take(4).sortedBy { it.hour }
            line(c, if (hours.isEmpty()) "Jam FYP: masih diriset, pakai jam umum dulu" else "Jam FYP hari ini: " + hours.joinToString("  ") { "%02d.00".format(it.hour) }, 40f, 392f, 33f, 0xFF7B2FA8.toInt(), hand, 780f)
        }
        if (platform == null) text(c, s.strategy?.summary?.let { "Strategi: $it" } ?: s.report?.let { "Fokus: ${it.nextFocus}" } ?: "", 40f, y, 760f, 32f, 0xFF7B2FA8.toInt(), hand, 4)
        else text(c, (s.strategy?.orders?.firstOrNull { it.platform == platform }?.let { o -> listOf("Arah: ${o.focus}") + o.steps.take(2) } ?: s.channel(platform).playbook.rules.take(3).ifEmpty { s.channel(platform).ideas.take(3).map { "Ide: ${it.title}" } }).joinToString("\n") { "- $it" }, 40f, 412f, 770f, 29f, INK, hand, 5)
        // Kertas tempel berisi catatan pemilik.
        c.save(); c.rotate(1.6f, 1050f, 340f); box(c, 868f, 108f, 372f, 450f, 0x22000000); box(c, 860f, 100f, 372f, 450f, 0xFFFFE46B.toInt()); box(c, 990f, 84f, 110f, 34f, 0x99D9DEE7.toInt())
        line(c, "Catatan pemilik", 884f, 156f, 32f, 0xFFB42B2C.toInt(), hand, 330f)
        text(c, note.ifBlank { "Kosong. Tulis catatanmu di bawah kantor, tim akan membacanya." }, 884f, 172f, 326f, 31f, if (note.isBlank()) 0xFF8A7A2A.toInt() else INK, hand, 10); c.restore()
    }

    private val ready = setOf(Stage.READY, Stage.APPROVAL, Stage.UPLOADING)
    private fun queue(platform: Platform?, s: AppState) = s.jobs.filter { (platform == null || it.platform == platform) && it.shareTo == null && it.stage !in setOf(Stage.LIVE, Stage.SHARE, Stage.REMOVED) }.sortedBy { it.slotAt }
    private fun name(j: Job) = j.script?.title ?: j.idea?.title ?: "Video baru"

    // ------------------------------------------------------------ Alat gambar

    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private fun draw(w: Int, h: Int, f: (Canvas) -> Unit) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { f(Canvas(it)) }
    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) { p.color = color; c.drawRect(x, y, x + w, y + h, p) }
    private fun line(c: Canvas, t: String, x: Float, y: Float, size: Float, color: Int, face: Typeface, max: Float) {
        p.color = color; p.textSize = size; p.typeface = face; c.drawText(TextUtils.ellipsize(t, p, max, TextUtils.TruncateAt.END).toString(), x, y, p)
    }
    private fun text(c: Canvas, t: String, x: Float, y: Float, w: Float, size: Float, color: Int, face: Typeface, lines: Int) {
        if (t.isEmpty()) return
        val q = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size; typeface = face }
        c.save(); c.translate(x, y); StaticLayout.Builder.obtain(t, 0, t.length, q, w.toInt()).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build().draw(c); c.restore()
    }
    private fun rupiah(v: Long) = when { v >= 1_000_000_000 -> "Rp%.1f M".format(v / 1e9); v >= 1_000_000 -> "Rp%.1f jt".format(v / 1e6); v >= 1_000 -> "Rp${v / 1000} rb"; else -> "Rp$v" }.replace(".0 ", " ")
    private val id = Locale.forLanguageTag("id-ID")
    private fun day(at: Long, pattern: String = "EEE HH.mm") = DateTimeFormatter.ofPattern(pattern, id).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
    private fun clock(at: Long) = day(at, "HH.mm")

    private companion object {
        /** Yang pekerjaannya membaca web, jadi layarnya memperlihatkan halamannya. */
        val WATCHERS = setOf(Role.TREND, Role.TIMING)
        val EMPTY: Bitmap by lazy { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888) }
        const val WHITE = -1; const val INK = 0xFF1B2130.toInt(); const val SUN = 0xFFFFC928.toInt()
        val SKY = intArrayOf(0xFF7C8FB8.toInt(), 0xFF5FB878.toInt(), 0xFF6E8FC9.toInt(), 0xFF2B2F63.toInt(), 0xFFE0A860.toInt(), 0xFFA9CFE8.toInt(), 0xFF3A2A66.toInt(), 0xFFB5476B.toInt())
    }
}
