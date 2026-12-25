package id.studio3d.app.clip

import id.studio3d.app.agents.SpokenWord
import id.studio3d.app.render.WordTime
import kotlinx.serialization.Serializable

@Serializable data class Moment(val fromLine: Int, val toLine: Int, val title: String, val caption: String, val hashtags: List<String>, val reason: String, val score: Int)
@Serializable data class Moments(val clips: List<Moment>)

/** Satu kalimat transkrip dengan waktunya. */
class Spoken(val words: List<SpokenWord>) {
    val start get() = words.first().start
    val end get() = words.last().end
    val text get() = words.joinToString(" ") { it.text }
}

/** Potongan terpilih beserta teks siap tayang. */
class Pick(val start: Double, val end: Double, val moment: Moment)

object Transcript {
    fun lines(words: List<SpokenWord>): List<Spoken> {
        val out = mutableListOf<Spoken>()
        var now = mutableListOf<SpokenWord>()
        words.forEachIndexed { i, w ->
            now += w
            val gap = words.getOrNull(i + 1)?.let { it.start - w.end } ?: 9.0
            if (gap > 0.7 || (w.text.last() in ".!?" && now.size >= 3) || now.size >= 18) { out += Spoken(now); now = mutableListOf() }
        }
        return out
    }

    /** Model gratis punya konteks terbatas, jadi video panjang dibaca per bagian. */
    fun windows(lines: List<Spoken>, minutes: Int = 20): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var from = 0
        for (i in lines.indices) if (lines[i].end - lines[from].start > minutes * 60 || i == lines.lastIndex) { out += from..i; from = i + 1 }
        return out
    }

    fun print(lines: List<Spoken>, range: IntRange) = range.joinToString("\n") { "${it + 1} [${lines[it].start.toInt()}s] ${lines[it].text}" }

    /** Mengubah nomor baris menjadi waktu, membuang yang tumpang tindih, dan menjaga panjangnya di sekitar target. */
    fun choose(lines: List<Spoken>, moments: List<Moment>, count: Int, seconds: Int): List<Pick> {
        val out = mutableListOf<Pick>()
        for (m in moments.sortedByDescending { it.score }) {
            if (out.size == count) break
            val a = (minOf(m.fromLine, m.toLine) - 1).coerceIn(lines.indices)
            var b = (maxOf(m.fromLine, m.toLine) - 1).coerceIn(lines.indices)
            while (b > a && lines[b].end - lines[a].start > seconds * 1.6) b--
            while (b < lines.lastIndex && lines[b].end - lines[a].start < seconds * 0.5 && lines[b + 1].end - lines[a].start <= seconds * 1.6) b++
            val start = (lines[a].start - 0.15).coerceAtLeast(0.0)
            // Satu baris bisa lebih panjang dari batas bila transkripnya tanpa tanda baca.
            val end = minOf(lines[b].end + 0.35, start + seconds * 1.6)
            if (end - start < 5 || out.any { start < it.end && end > it.start }) continue
            out += Pick(start, end, m)
        }
        return out
    }

    /** Kata-kata di dalam potongan, dengan waktu relatif terhadap awal potongan. */
    fun captions(words: List<SpokenWord>, start: Double, end: Double): List<WordTime> {
        val inside = words.filter { it.end > start && it.start < end }
        return inside.mapIndexed { i, w ->
            val next = inside.getOrNull(i + 1)?.start ?: w.end
            WordTime(w.text, (w.start - start).toFloat().coerceAtLeast(0f), ((if (next - w.end < 0.8) maxOf(next, w.end) else w.end) - start).toFloat())
        }
    }
}
