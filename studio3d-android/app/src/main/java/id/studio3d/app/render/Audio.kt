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
    fun readWav(file: File): FloatArray {
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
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
