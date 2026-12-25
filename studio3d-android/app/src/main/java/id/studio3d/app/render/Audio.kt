package id.studio3d.app.render

import id.studio3d.app.core.MusicMood
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

const val SAMPLE_RATE = 48_000

/** Suara satu shot. [voiced] false berarti TTS tidak tersedia dan durasinya hanya perkiraan. */
class VoiceClip(val samples: FloatArray, val voiced: Boolean) { val seconds get() = samples.size / SAMPLE_RATE.toFloat() }

object Audio {
    fun readWav(file: File) = readWav(file.readBytes())

    fun readWav(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(b.limit() > 44 && b.getInt(0) == 0x46464952) { "Bukan berkas WAV" }
        var channels = 1; var rate = 0; var bits = 16; var pos = 12
        while (pos + 8 <= b.limit()) {
            val id = b.getInt(pos)
            // Sebagian mesin TTS menulis ukuran 0 atau -1 saat streaming; baca sampai akhir berkas.
            val left = b.limit() - pos - 8
            val size = b.getInt(pos + 4).let { if (it < 0 || it > left) left else it }
            when (id) {
                0x20746D66 -> { channels = b.getShort(pos + 10).toInt(); rate = b.getInt(pos + 12); bits = b.getShort(pos + 22).toInt() }
                0x61746164 -> {
                    require(bits == 16 && rate > 0 && channels > 0) { "Format WAV tidak didukung" }
                    val n = (if (size == 0) left else size) / 2 / channels
                    val mono = FloatArray(n) { i -> var s = 0f; for (c in 0 until channels) s += b.getShort(pos + 8 + (i * channels + c) * 2) / 32768f; s / channels }
                    return resample(mono, rate)
                }
            }
            pos += 8 + size + (size and 1)
        }
        error("Berkas WAV tidak berisi data")
    }

    /**
     * Memotong satu rekaman menjadi baris-barisnya. Batas dicari pada jeda hening yang paling panjang dan paling dekat
     * dengan posisi yang diperkirakan dari panjang teks; bila jedanya kurang, dipotong menurut perkiraan itu.
     */
    fun split(x: FloatArray, lines: List<String>): List<FloatArray> {
        val hop = SAMPLE_RATE / 100
        val level = FloatArray(x.size / hop) { i -> var s = 0f; for (k in i * hop until (i + 1) * hop) s += abs(x[k]); s / hop }
        val floor = (level.maxOrNull() ?: 0f) * 0.035f
        fun quiet(i: Int) = level[i] <= floor
        val first = level.indices.firstOrNull { !quiet(it) } ?: return lines.map { FloatArray(SAMPLE_RATE) }
        val last = level.indices.last { !quiet(it) }
        val pauses = mutableListOf<IntRange>()
        var i = first
        while (i <= last) {
            if (!quiet(i)) { i++; continue }
            val from = i
            while (quiet(i)) i++
            if (i - from >= 12) pauses += from until i
        }
        val weights = lines.map { it.length + 6f }
        val expected = weights.dropLast(1).runningFold(0f) { a, w -> a + w }.drop(1).map { first + (last - first) * it / weights.sum() }
        val span = (last - first).toFloat().coerceAtLeast(1f)
        fun cost(p: IntRange, at: Float) = abs((p.first + p.last) / 2f - at) / span * 6 - minOf(p.count(), 120) / 100f
        val cuts: List<IntRange> = if (pauses.size < expected.size) expected.map { it.toInt()..it.toInt() } else {
            // Pemrograman dinamis: pilih jeda berurutan dengan total biaya terkecil.
            val best = Array(expected.size) { FloatArray(pauses.size) { Float.MAX_VALUE } }
            val from = Array(expected.size) { IntArray(pauses.size) { -1 } }
            for (c in expected.indices) for (p in c until pauses.size) {
                val before = if (c == 0) 0f else { val k = (c - 1 until p).minBy { best[c - 1][it] }; from[c][p] = k; best[c - 1][k] }
                best[c][p] = before + cost(pauses[p], expected[c])
            }
            val out = mutableListOf<IntRange>()
            var p = if (expected.isEmpty()) -1 else pauses.indices.minBy { best.last()[it] }
            for (c in expected.indices.reversed()) { out += pauses[p]; p = from[c][p] }
            out.reversed()
        }
        val pad = 4
        return lines.indices.map { n ->
            val a = if (n == 0) first else cuts[n - 1].last + 1
            val b = if (n == cuts.size) last + 1 else cuts[n].first
            x.copyOfRange(((a - pad).coerceAtLeast(0)) * hop, ((b + pad).coerceAtMost(level.size) * hop).coerceAtLeast((a + 1) * hop))
        }
    }

    /** Nada sinus meluruh. Memakai osilator rekursif supaya tidak ada sin/exp per sampel. */
    private fun FloatArray.tone(at: Int, len: Int, hz: Double, amp: Double, decay: Double, attack: Double = 0.0) {
        val w = 2 * PI * hz / SAMPLE_RATE
        val k = 2 * cos(w)
        var y = 0.0; var before = -sin(w)
        var env = amp; val fall = exp(-decay / SAMPLE_RATE)
        val rise = if (attack > 0) (attack * SAMPLE_RATE).toInt() else 0
        for (i in 0 until minOf(len, size - at)) {
            this[at + i] += (y * if (i < rise) env * i / rise else env).toFloat()
            val next = k * y - before
            before = y; y = next; env *= fall
        }
    }

    private fun FloatArray.stamp(at: Int, hit: FloatArray) { for (i in 0 until minOf(hit.size, size - at)) this[at + i] += hit[i] }

    private fun resample(x: FloatArray, rate: Int): FloatArray {
        if (rate == SAMPLE_RATE || x.isEmpty()) return x
        val n = (x.size.toLong() * SAMPLE_RATE / rate).toInt()
        return FloatArray(n) { i ->
            val p = i.toDouble() * rate / SAMPLE_RATE
            val k = p.toInt().coerceAtMost(x.size - 1)
            val f = (p - k).toFloat()
            x[k] * (1 - f) + x[(k + 1).coerceAtMost(x.size - 1)] * f
        }
    }

    /** Musik latar disintesis di ponsel, jadi bebas klaim hak cipta. */
    fun music(mood: MusicMood, samples: Int, seed: Int): FloatArray {
        val (bpm, root, prog) = when (mood) {
            MusicMood.CERIA -> Triple(116, 60, listOf(intArrayOf(0, 4, 7), intArrayOf(7, 11, 14), intArrayOf(9, 12, 16), intArrayOf(5, 9, 12)))
            MusicMood.TEGANG -> Triple(96, 57, listOf(intArrayOf(0, 3, 7), intArrayOf(-4, 0, 3), intArrayOf(5, 8, 12), intArrayOf(7, 11, 14)))
            MusicMood.SANTAI -> Triple(82, 60, listOf(intArrayOf(0, 4, 11), intArrayOf(9, 12, 19), intArrayOf(2, 5, 12), intArrayOf(7, 11, 17)))
            MusicMood.EPIK -> Triple(104, 55, listOf(intArrayOf(0, 3, 7), intArrayOf(-4, 0, 3), intArrayOf(3, 7, 10), intArrayOf(-2, 2, 5)))
        }
        val out = FloatArray(samples)
        val rnd = Random(seed)
        val step = SAMPLE_RATE * 60 / bpm / 4
        fun hz(note: Int) = 440.0 * 2.0.pow((note - 69) / 12.0)
        fun hit(len: Int, f: (Double) -> Double) = FloatArray(len) { f(it / SAMPLE_RATE.toDouble()).toFloat() }
        val kick = hit(SAMPLE_RATE / 5) { t -> 0.42 * exp(-t * 16) * sin(2 * PI * (48 * t + 5 * (1 - exp(-t * 32)))) }
        val snare = hit(SAMPLE_RATE / 7) { t -> 0.13 * exp(-t * 24) * (rnd.nextDouble() * 2 - 1) }
        val hat = hit(SAMPLE_RATE / 28) { t -> 0.045 * exp(-t * 110) * (rnd.nextDouble() * 2 - 1) }
        var s = 0
        while (s * step < samples) {
            val at = s * step
            val chord = prog[(s / 16) % prog.size]
            if (s % 16 == 0) for (n in chord) hz(root + n).let { f ->
                out.tone(at, step * 16, f, 0.05, 0.5, 0.25)
                out.tone(at, step * 16, f * 2, 0.015, 0.5, 0.25)
            }
            if (s % 2 == 0) out.tone(at, step * 3, hz(root + 12 + chord[rnd.nextInt(chord.size)]), 0.09, 9.0)
            if (s % 4 == 0 || (mood != MusicMood.SANTAI && s % 16 == 10)) out.tone(at, step * 3, hz(root - 24 + chord[0]), 0.16, 5.0)
            if (s % 8 == 0) out.stamp(at, kick)
            if (s % 8 == 4) out.stamp(at, snare)
            if (s % 2 == 0) out.stamp(at, hat)
            s++
        }
        return out
    }

    /** Musik otomatis mengecil saat maskot bicara. */
    fun mix(voice: FloatArray, music: FloatArray): FloatArray {
        val peak = voice.maxOfOrNull { abs(it) } ?: 0f
        val gain = if (peak > 0.01f) 0.85f / peak else 1f
        val fade = SAMPLE_RATE / 2
        var env = 0f
        return FloatArray(voice.size) { i ->
            val v = voice[i] * gain
            env += (abs(v) - env) * if (abs(v) > env) 0.01f else 0.00006f
            val tail = ((voice.size - i).toFloat() / fade).coerceAtMost(1f)
            tanh(v + music[i] * (0.9f - 0.55f * (env * 3).coerceAtMost(1f)) * tail)
        }
    }

    /** Kekerasan suara 0..1 di sekitar detik [t], untuk menggerakkan wajah maskot. */
    fun loudness(x: FloatArray, t: Float): Float {
        val c = (t * SAMPLE_RATE).toInt()
        var sum = 0f; var n = 0
        for (i in (c - 1200).coerceAtLeast(0) until (c + 1200).coerceAtMost(x.size) step 8) { sum += abs(x[i]); n++ }
        return if (n == 0) 0f else (sum / n * 6).coerceAtMost(1f)
    }
}
