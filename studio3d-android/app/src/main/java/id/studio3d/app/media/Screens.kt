package id.studio3d.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Employee
import id.studio3d.app.core.Job
import id.studio3d.app.core.JobKind
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Role
import id.studio3d.app.core.Stage
import id.studio3d.app.core.Working
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Menggambar isi papan tulis, TV, dan monitor dari data perusahaan yang sebenarnya dan halaman web yang benar-benar dibuka. */
class Screens(private val progress: () -> Int) {
    private val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val hand = Typeface.create("casual", Typeface.BOLD)
    private val sans = Typeface.SANS_SERIF
    private val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    /** Alamat yang relevan dengan tugas seseorang, atau null bila layarnya berisi pekerjaannya sendiri. */
    fun address(e: Employee, s: AppState): String? {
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

    fun tvAddress(platform: Platform?, s: AppState): String {
        val ch = platform?.let(s::channel) ?: s.channels.firstOrNull { it.settings.enabled } ?: s.channels.first()
        return youtube((ch.ideas.firstOrNull()?.title ?: ch.settings.niche) + " shorts")
    }
    private fun youtube(q: String) = "https://m.youtube.com/results?search_query=${Uri.encode(q)}"
    private fun current(platform: Platform?, s: AppState): Job? = s.jobs.filter { (platform == null || it.platform == platform) && it.stage !in setOf(Stage.LIVE, Stage.SHARE) && it.kind != JobKind.CLIP }.minByOrNull { it.slotAt }

    fun monitor(e: Employee, work: Working?, s: AppState, here: Boolean, web: (String) -> Page?, tick: Float): Bitmap = draw(576, 348) { c ->
        val w = 576f; val h = 348f
        if (!here) { lock(c, w, h, e.name); return@draw }
        val url = address(e, s); val page = url?.let(web)
        val color = 0xFF shl 24 or (e.platform?.accent ?: 0x3B4A6B)
        if (page != null) browser(c, page, w, h, tick)
        else { c.drawColor(0xFFF7F8FB.toInt()); box(c, 0f, 0f, w, 44f, color); line(c, e.title, 16f, 30f, 22f, WHITE, bold, w - 120); line(c, clock(System.currentTimeMillis()), w - 74, 30f, 20f, WHITE, sans, 70f); desk(c, e, s, w, h, color, tick, url != null) }
        if (work != null) { box(c, 0f, h - 40, w, 40f, INK); line(c, "● ${work.task}", 14f, h - 13, 20f, SUN, bold, w - 28) }
    }

    fun tv(platform: Platform?, s: AppState, web: (String) -> Page?, tick: Float): Bitmap = draw(960, 540) { c ->
        val page = web(tvAddress(platform, s))
        if (page != null) browser(c, page, 960f, 540f, tick)
        else {
            c.drawColor(INK); line(c, if (s.company.liveScreens) "Menyambung ke YouTube…" else "Studio 3D", 48f, 100f, 46f, WHITE, bold, 860f)
            text(c, s.log.take(5).joinToString("\n") { "${clock(it.at)}  ${it.text}" }, 48f, 150f, 860f, 30f, 0xFFD5DBE6.toInt(), sans, 9)
        }
    }

    private fun browser(c: Canvas, page: Page, w: Float, h: Float, tick: Float) {
        c.drawColor(WHITE)
        val bar = h * 0.11f; val f = w / page.image.width; val seen = (h - bar) / f
        // Digulir pelan ke bawah lalu kembali, seperti orang membaca.
        val span = (page.image.height - seen).coerceAtLeast(0f); val turn = (tick / 46f) % 2f; val at = if (turn < 1) turn else 2 - turn
        val top = (at * at * (3 - 2 * at) * span).toInt()
        c.drawBitmap(page.image, Rect(0, top, page.image.width, (top + seen).toInt().coerceAtMost(page.image.height)), RectF(0f, bar, w, h), smooth)
        box(c, 0f, 0f, w, bar, 0xFFE3E7EE.toInt())
        for ((i, k) in intArrayOf(0xFFE8605A.toInt(), 0xFFF2B93B.toInt(), 0xFF4DB560.toInt()).withIndex()) { p.color = k; c.drawCircle(bar * (0.4f + i * 0.42f), bar / 2, bar * 0.13f, p) }
        p.color = WHITE; c.drawRoundRect(RectF(bar * 1.7f, bar * 0.18f, w - bar * 0.4f, bar * 0.82f), bar / 3, bar / 3, p)
        line(c, page.url.removePrefix("https://"), bar * 2f, bar * 0.65f, bar * 0.42f, 0xFF4A5468.toInt(), sans, w - bar * 2.8f)
    }

    /** Dokumen kerja menurut jabatannya. */
    private fun desk(c: Canvas, e: Employee, s: AppState, w: Float, h: Float, color: Int, tick: Float, loading: Boolean) {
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
                val busy = job?.stage == Stage.RENDER; val n = progress()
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
            Role.AFFILIATE -> { head("Produk"); body(s.products.joinToString("\n") { "${it.name}  ${it.price}" }.ifEmpty { "Belum ada produk" }) }
            Role.DIRECTOR_GENERAL -> { head(s.report?.headline ?: "Resume harian"); body(s.report?.points?.joinToString("\n") { "• $it" } ?: "Resume pertama ditulis setelah tim punya pekerjaan.") }
            else -> {
                head(if (loading && s.company.liveScreens) "Membuka halaman…" else "Catatan riset")
                body(e.platform?.let { x -> if (e.role == Role.TIMING) s.channel(x).hoursNote else s.channel(x).ideas.joinToString("\n") { "• ${it.title}" } }.orEmpty())
            }
        }
        // Kursor berkedip di dokumen yang sedang diketik.
        if (e.role == Role.WRITER && (tick % 1f) < 0.5f) box(c, 18f, h - 62, 3f, 20f, INK)
    }

    private fun lock(c: Canvas, w: Float, h: Float, name: String) {
        c.drawColor(0xFF161C2B.toInt()); val t = clock(System.currentTimeMillis())
        p.typeface = bold; p.textSize = 84f; p.color = 0xFFE9EDF5.toInt(); c.drawText(t, (w - p.measureText(t)) / 2, h * 0.5f, p)
        val n = "$name sedang tidak di meja"; p.typeface = sans; p.textSize = 26f; p.color = 0xFF9AA5BA.toInt(); c.drawText(n, (w - p.measureText(n)) / 2, h * 0.68f, p)
    }

    /** Papan tulis: target, video dalam pengerjaan, jam tayang, dan catatan pemilik, semuanya dari data yang dipakai tim. */
    fun board(platform: Platform?, title: String, note: String, s: AppState): Bitmap = draw(1280, 606) { c ->
        c.drawColor(0xFFFCFDFD.toInt())
        // Bekas hapusan samar.
        for (i in 0..5) { p.color = 0x0A5B6475; c.drawRoundRect(RectF(120f + i * 190, 210f + i % 3 * 90, 420f + i * 190, 236f + i % 3 * 90), 14f, 14f, p) }
        line(c, title, 36f, 66f, 50f, 0xFF1B4FA8.toInt(), hand, 780f); line(c, day(System.currentTimeMillis(), "EEEE, d MMM HH.mm"), 860f, 60f, 32f, 0xFF5B6475.toInt(), hand, 390f)
        box(c, 34f, 82f, 780f, 4f, 0xFF1B4FA8.toInt())
        var y = 128f
        if (platform == null) for (ch in s.channels) {
            val mine = s.jobs.filter { it.platform == ch.platform && it.shareTo == null }
            line(c, ch.platform.label, 40f, y, 36f, 0xFF shl 24 or ch.platform.accent, hand, 190f)
            line(c, if (!ch.settings.enabled) "dimatikan" else "target ${ch.settings.postsPerDay}/hari, siap ${mine.count { it.stage in ready }}, tayang ${mine.count { it.stage == Stage.LIVE }}, gagal ${mine.count { it.stage == Stage.FAILED }}", 235f, y, 32f, INK, hand, 580f)
            y += 56
        } else {
            val ch = s.channel(platform); val soon = queue(platform, s)
            line(c, "Target ${ch.settings.postsPerDay} video/hari, ${soon.count { it.stage in ready }} siap", 40f, y, 36f, 0xFFB42B2C.toInt(), hand, 780f); y += 50
            for (j in soon.take(4)) { line(c, "${day(j.slotAt)}  ${name(j)}", 40f, y, 31f, INK, hand, 560f); line(c, j.stage.label, 615f, y, 29f, if (j.stage in ready) 0xFF1E8A4C.toInt() else 0xFFC46A00.toInt(), hand, 205f); y += 46 }
            if (soon.isEmpty()) { line(c, "Belum ada video. Nyalakan channel ini.", 40f, y, 32f, 0xFF5B6475.toInt(), hand, 780f); y += 46 }
            val today = java.time.LocalDate.now().dayOfWeek.value; val hours = (s.fyp[platform] ?: ch.hours).filter { it.day == today }.sortedByDescending { it.score }.take(4).sortedBy { it.hour }
            line(c, if (hours.isEmpty()) "Jam FYP: masih diriset, pakai jam umum dulu" else "Jam FYP hari ini: " + hours.joinToString("  ") { "%02d.00".format(it.hour) }, 40f, 392f, 33f, 0xFF7B2FA8.toInt(), hand, 780f)
        }
        if (platform == null) text(c, s.report?.let { "Fokus: ${it.nextFocus}" } ?: "", 40f, y, 760f, 32f, 0xFF7B2FA8.toInt(), hand, 4)
        else text(c, (s.channel(platform).playbook.rules.take(3).ifEmpty { s.channel(platform).ideas.take(3).map { "Ide: ${it.title}" } }).joinToString("\n") { "- $it" }, 40f, 412f, 770f, 29f, INK, hand, 5)
        // Kertas tempel berisi catatan pemilik.
        c.save(); c.rotate(1.6f, 1050f, 340f); box(c, 868f, 108f, 372f, 450f, 0x22000000); box(c, 860f, 100f, 372f, 450f, 0xFFFFE46B.toInt()); box(c, 990f, 84f, 110f, 34f, 0x99D9DEE7.toInt())
        line(c, "Catatan pemilik", 884f, 156f, 32f, 0xFFB42B2C.toInt(), hand, 330f)
        text(c, note.ifBlank { "Kosong. Tulis catatanmu di bawah kantor, tim akan membacanya." }, 884f, 172f, 326f, 31f, if (note.isBlank()) 0xFF8A7A2A.toInt() else INK, hand, 10); c.restore()
    }

    private val ready = setOf(Stage.READY, Stage.APPROVAL, Stage.UPLOADING)
    private fun queue(platform: Platform?, s: AppState) = s.jobs.filter { (platform == null || it.platform == platform) && it.shareTo == null && it.stage !in setOf(Stage.LIVE, Stage.SHARE) }.sortedBy { it.slotAt }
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
    private val id = Locale.forLanguageTag("id-ID")
    private fun day(at: Long, pattern: String = "EEE HH.mm") = DateTimeFormatter.ofPattern(pattern, id).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
    private fun clock(at: Long) = day(at, "HH.mm")

    private companion object {
        const val WHITE = -1; const val INK = 0xFF1B2130.toInt(); const val SUN = 0xFFFFC928.toInt()
        val SKY = intArrayOf(0xFF7C8FB8.toInt(), 0xFF5FB878.toInt(), 0xFF6E8FC9.toInt(), 0xFF2B2F63.toInt(), 0xFFE0A860.toInt(), 0xFFA9CFE8.toInt(), 0xFF3A2A66.toInt(), 0xFFB5476B.toInt())
    }
}
