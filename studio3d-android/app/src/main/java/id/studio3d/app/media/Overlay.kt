package id.studio3d.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import id.studio3d.app.core.WordTime

/** Menggambar teks dan headline; hanya menggambar ulang bila isinya berubah. */
class Overlay(val width: Int, val height: Int, private val accent: Int, private val neon: Boolean = false, private val brand: String = "", private val total: Int = 0, /** Berkas ikon channel, tampil dari awal sampai akhir. */ logo: String? = null, /** Ikonnya berpindah tempat; angkanya menentukan urutannya. Null: diam di pojok kanan atas. */ private val roam: Int? = null) {
    val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private var last: Any? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        strokeJoin = Paint.Join.ROUND
    }

    /** Satuan huruf. Di layar kotak dan lebar hurufnya mengikuti tinggi, supaya tidak menutupi gambar. */
    private val unit = minOf(width.toFloat(), height * 0.75f)

    /** Ikonnya dipotong bulat dengan tepi putih tipis, seperti foto profil. */
    private val badge: Bitmap? = logo?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }?.let { raw ->
        val side = (unit * LOGO).toInt(); val ring = side * 0.05f; val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = Canvas(out); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = Color.WHITE; c.drawCircle(side / 2f, side / 2f, side / 2f, p)
        val least = minOf(raw.width, raw.height).toFloat(); val k = (side - ring * 2) / least
        p.shader = BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((side - raw.width * k) / 2, (side - raw.height * k) / 2) }) }
        c.drawCircle(side / 2f, side / 2f, side / 2f - ring, p); out
    }
    private val right = width * 0.045f
    /** Garis dasar teks narasi; di video tegak lebih tinggi karena bawahnya tertutup tombol aplikasi. Sama dengan zones() di core/src/reel.rs. */
    private val line = height * if (height > width * 1.5f) 0.72f else 0.88f

    /** Tempat singgah ikon: tepi kiri atau kanan dan bagian tinggi layar. Semuanya di atas teks narasi, dan yang kanan di atas tombol aplikasi. */
    private val spots = listOf(false to 0.04f, true to 0.34f, false to 0.30f, true to 0.49f) + if (neon) emptyList() else listOf(true to 0.04f)
    /** Urutannya diacak per putaran: semua tempat disinggahi, dan yang baru ditinggalkan tidak langsung diulang. */
    private val route = ArrayList<Int>().apply { add(0) }
    private fun spot(n: Int): Int {
        while (route.size <= n) { val r = java.util.Random((roam ?: 0) * 31L + route.size); route += spots.indices.shuffled(r).let { if (it[0] == route.last()) it.drop(1) + it[0] else it } }
        return route[n]
    }
    /** Letak kiri atas ikon pada detik [at]. Ia menetap beberapa detik lalu meluncur ke tempat berikutnya, jadi tidak pernah hilang. */
    fun badgeAt(at: Float): Pair<Float, Float> {
        val side = badge?.width ?: 0; fun of(i: Int) = spots[i].let { (left, y) -> (if (left) right else width - right - side) to height * y }
        if (roam == null) return of(0)
        val n = (at / STAY).toInt(); val since = at - n * STAY; val (x, y) = of(spot(n)); if (n == 0 || since >= GLIDE) return x to y
        val (a, b) = of(spot(n - 1)); val k = since / GLIDE; val e = k * k * (3 - 2 * k); return a + (x - a) * e to b + (y - b) * e
    }

    /** [t]: detik sejak adegannya mulai. [at]: detik sejak videonya mulai. */
    fun draw(words: List<WordTime>, t: Float, headline: String, index: Int = 0, at: Float = 0f): Boolean {
        val active = words.indexOfFirst { t < it.end }.let { if (it < 0) words.lastIndex else it }
        // Judul neon datang dalam beberapa gambar pertama; sesudahnya hanya digambar ulang saat katanya berganti.
        val enter = if (neon) (t / 0.4f).coerceIn(0f, 1f) else 1f
        val place = if (badge == null) null else badgeAt(at)
        val key = listOf(System.identityHashCode(words), active, headline, enter, place)
        if (key == last) return false
        last = key
        bitmap.eraseColor(0)
        if (badge != null && place != null) canvas.drawBitmap(badge, place.first, place.second, null)
        if (neon) title(headline.trim().uppercase(), index, enter) else if (headline.isNotBlank()) headline(headline.uppercase())
        if (active >= 0) {
            val from = active / 3 * 3
            caption(words.subList(from, minOf(from + 3, words.size)).map { it.word }, active - from)
        }
        return true
    }

    private fun fit(text: String, size: Float, max: Float) {
        paint.textSize = size
        val w = paint.measureText(text)
        if (w > max) paint.textSize = size * max / w
    }

    private fun text(s: String, x: Float, y: Float, fill: Int, shader: Shader? = null) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = paint.textSize * 0.2f
        paint.color = Color.BLACK
        canvas.drawText(s, x, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = fill; paint.shader = shader
        canvas.drawText(s, x, y, paint)
        paint.shader = null
    }

    /** Di video tegak tingginya sekitar 70% layar: di atas tombol dan caption bawaan keempat platform. */
    private fun caption(words: List<String>, active: Int) {
        fit(words.joinToString(" "), unit * 0.095f, width * 0.86f)
        if (neon) paint.textSize = minOf(paint.textSize, unit * 0.082f)
        val space = paint.measureText(" ")
        var x = (width - paint.measureText(words.joinToString(" "))) / 2
        words.forEachIndexed { i, w ->
            if (neon && i == active) {
                paint.setShadowLayer(width * 0.03f, 0f, 0f, 0xFF1E8BFF.toInt())
                text(w, x, line, Color.WHITE, LinearGradient(x, 0f, x + paint.measureText(w), 0f, 0xFF3FE0FF.toInt(), 0xFF4C7DFF.toInt(), Shader.TileMode.CLAMP)); paint.clearShadowLayer()
            } else text(w, x, line, if (i == active) 0xFFFFD84A.toInt() else Color.WHITE)
            x += paint.measureText(w) + space
        }
    }

    /** Nomor adegan, judul dua baris di kiri atas, dan nama channel di kanan atas. */
    private fun title(s: String, index: Int, enter: Float) {
        val left = width * 0.065f; val slide = (1 - enter) * (1 - enter) * width * 0.35f; val alpha = (enter * 2).coerceIn(0f, 1f)
        val warm = index % 2 == 0; val hot = if (warm) 0xFFFF9A3D.toInt() else 0xFF35D6FF.toInt(); val deep = if (warm) 0xFFFF5A2E.toInt() else 0xFF3F7BFF.toInt()
        paint.style = Paint.Style.FILL; paint.letterSpacing = 0.22f; paint.textSize = unit * 0.031f; paint.color = 0xFFFF9A3D.toInt()
        val y = height * 0.105f; canvas.drawText(if (total > 0) "%02d / %02d".format(index + 1, total) else "%02d".format(index + 1), left, y, paint); paint.letterSpacing = 0f
        if (brand.isNotBlank()) { paint.textSize = unit * 0.032f; paint.color = 0xCCFFFFFF.toInt(); val b = brand.take(24); canvas.drawText(b, (if (badge != null) width - right - badge.width - width * 0.02f else width - left) - paint.measureText(b), if (badge != null) height * 0.04f + badge.height / 2f + paint.textSize * 0.35f else y, paint) }
        if (s.isEmpty()) return
        // Dibagi di jarak antarkata yang paling mendekati tengah.
        val words = s.split(Regex("\\s+")); val cut = (1 until words.size).minByOrNull { k -> kotlin.math.abs(words.take(k).sumOf { it.length + 1 } - s.length / 2) } ?: 0
        val lines = listOf(words.take(cut).joinToString(" "), words.drop(cut).joinToString(" ")).filter { it.isNotEmpty() }
        var at = y
        for ((k, line) in lines.withIndex()) {
            fit(line, unit * 0.115f, width * 0.84f); at += paint.textSize * 1.06f; val x = left - slide * if (k == 0) 1f else 1.5f
            // Warna terbelah sekejap saat judulnya datang.
            if (enter < 1f) { val gap = (1 - enter) * width * 0.02f; paint.color = 0xFFFF3355.toInt(); paint.alpha = (150 * alpha).toInt(); canvas.drawText(line, x - gap, at, paint); paint.color = 0xFF22E0FF.toInt(); paint.alpha = (150 * alpha).toInt(); canvas.drawText(line, x + gap, at, paint) }
            paint.color = Color.WHITE; paint.alpha = (255 * alpha).toInt(); paint.setShadowLayer(width * 0.02f, 0f, 0f, 0xAA000000.toInt())
            if (k == lines.lastIndex) paint.shader = LinearGradient(x, 0f, x + paint.measureText(line), 0f, hot, deep, Shader.TileMode.CLAMP)
            canvas.drawText(line, x, at, paint); paint.shader = null; paint.clearShadowLayer(); paint.alpha = 255
        }
    }

    private fun headline(s: String) {
        fit(s, unit * 0.13f, width * 0.76f)
        val w = paint.measureText(s)
        val y = height * if (badge != null) 0.2f else 0.17f
        val pad = paint.textSize * 0.35f
        paint.style = Paint.Style.FILL
        paint.color = accent
        val left = (width - w) / 2
        canvas.drawRoundRect(left - pad, y - paint.textSize - pad * 0.4f, left + w + pad, y + pad * 0.9f, pad, pad, paint)
        paint.color = Color.WHITE
        canvas.drawText(s, left, y - pad * 0.1f, paint)
    }

    private companion object { /** Bagian dari lebar video. */ const val LOGO = 0.12f; /** Lamanya di satu tempat dan lamanya berpindah, detik. */ const val STAY = 4.5f; const val GLIDE = 0.5f }
}
