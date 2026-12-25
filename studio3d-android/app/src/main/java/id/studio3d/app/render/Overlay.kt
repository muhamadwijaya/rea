package id.studio3d.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

data class WordTime(val word: String, val start: Float, val end: Float)

/** Membagi durasi baris ke tiap kata menurut panjangnya, untuk teks yang menyala mengikuti suara. */
fun timeWords(line: String, seconds: Float): List<WordTime> {
    val words = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val weights = words.map { it.length + 2f + if (it.last() in ".,!?") 3f else 0f }
    val total = weights.sum()
    var t = 0f
    return words.mapIndexed { i, w -> val d = seconds * weights[i] / total; WordTime(w, t, t + d).also { t += d } }
}

/** Menggambar teks dan headline; hanya menggambar ulang bila isinya berubah. */
class Overlay(val width: Int, val height: Int, private val accent: Int) {
    val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private var last: Any? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(words: List<WordTime>, t: Float, headline: String): Boolean {
        val active = words.indexOfFirst { t < it.end }.let { if (it < 0) words.lastIndex else it }
        val key = Triple(words, active, headline)
        if (key == last) return false
        last = key
        bitmap.eraseColor(0)
        if (headline.isNotBlank()) headline(headline.uppercase())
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

    private fun text(s: String, x: Float, y: Float, fill: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = paint.textSize * 0.2f
        paint.color = Color.BLACK
        canvas.drawText(s, x, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawText(s, x, y, paint)
    }

    /** Tinggi 70% layar: di atas tombol dan caption bawaan keempat platform. */
    private fun caption(words: List<String>, active: Int) {
        fit(words.joinToString(" "), width * 0.095f, width * 0.86f)
        val space = paint.measureText(" ")
        var x = (width - paint.measureText(words.joinToString(" "))) / 2
        words.forEachIndexed { i, w ->
            text(w, x, height * 0.72f, if (i == active) 0xFFFFD84A.toInt() else Color.WHITE)
            x += paint.measureText(w) + space
        }
    }

    private fun headline(s: String) {
        fit(s, width * 0.13f, width * 0.76f)
        val w = paint.measureText(s)
        val y = height * 0.17f
        val pad = paint.textSize * 0.35f
        paint.style = Paint.Style.FILL
        paint.color = accent
        val left = (width - w) / 2
        canvas.drawRoundRect(left - pad, y - paint.textSize - pad * 0.4f, left + w + pad, y + pad * 0.9f, pad, pad, paint)
        paint.color = Color.WHITE
        canvas.drawText(s, left, y - pad * 0.1f, paint)
    }
}
