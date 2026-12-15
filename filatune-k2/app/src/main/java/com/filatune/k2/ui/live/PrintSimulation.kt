package com.filatune.k2.ui.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.filatune.k2.backend.live.GcodeException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Print preview (simulasi cetak) G-code hasil slice: printhead berjalan di sepanjang jalur dengan waktu
 * dari perencana gerak (akselerasi & tikungan), dipercepat [speed]× (lihat [SPEEDS]). Renderer membaca
 * playhead tiap frame.
 */
class PrintSimulation(private val scope: CoroutineScope) {
    var scene by mutableStateOf<LiveScene?>(null)
        private set
    /** 0..1 selama G-code dibaca; null = tidak sedang memuat. */
    var loading by mutableStateOf<Float?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var speed by mutableIntStateOf(10)
        private set
    /** Waktu simulasi (detik) untuk teks & slider; diperbarui ±10×/detik oleh [tick]. */
    var time by mutableDoubleStateOf(0.0)
        private set
    /** Naik setiap lompat/jeda agar tampilan yang sedang diam ikut digambar ulang. */
    var version by mutableIntStateOf(0)
        private set

    private var key: Any? = null
    private var job: Job? = null
    /** Mulai putar otomatis begitu G-code selesai dibaca (tombol "Print preview"). */
    private var playOnReady = false

    /** Putar sekarang bila sudah siap, atau segera setelah selesai disiapkan. */
    fun playWhenReady() {
        if (scene != null) play() else playOnReady = true
    }

    /** Siapkan simulasi untuk [file] (hasil slice [key]); tidak memuat ulang bila sama. */
    fun prepare(key: Any, file: File, name: String) {
        if (this.key == key && (scene != null || loading != null)) return
        this.key = key
        job?.cancel()
        scene = null
        error = null
        playing = false
        time = 0.0
        loading = 0f
        job = scope.launch {
            try {
                val s = withContext(Dispatchers.Default) {
                    val ctx = currentCoroutineContext()
                    var last = -1
                    LiveScene.load(name, file, { p ->
                        val pc = (p * 100).toInt()
                        if (pc != last) { last = pc; loading = p }
                    }, { !ctx.isActive })
                }
                scene = s
                version++
                if (playOnReady) { playOnReady = false; play() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GcodeException) {
                error = e.message
            } catch (e: IOException) {
                error = "G-code tidak bisa dibaca: ${e.message}"
            } catch (e: OutOfMemoryError) {
                error = "Memori tidak cukup untuk simulasi G-code ini."
            } finally {
                if (this@PrintSimulation.key == key) loading = null
            }
        }
    }

    fun play() {
        val s = scene ?: return
        val now = System.nanoTime()
        if (s.playhead.sample(now) >= s.timeline.duration - 1e-6) s.playhead.jump(now, 0.0, 0.0)
        s.playhead.setRate(now, speed.toDouble())
        playing = true
        version++
    }

    fun pause() {
        val s = scene ?: return
        val now = System.nanoTime()
        s.playhead.setRate(now, 0.0)
        time = s.playhead.sample(now)
        playing = false
        version++
    }

    fun chooseSpeed(x: Int) {
        speed = x
        val s = scene ?: return
        if (playing) s.playhead.setRate(System.nanoTime(), x.toDouble())
    }

    /** Lompat ke [t] detik (slider). */
    fun seek(t: Double) {
        val s = scene ?: return
        s.playhead.jump(System.nanoTime(), t, if (playing) speed.toDouble() else 0.0)
        time = t.coerceIn(0.0, s.timeline.duration)
        version++
    }

    /** Dipanggil berkala dari UI selama berjalan: perbarui [time], berhenti di akhir. */
    fun tick() {
        val s = scene ?: return
        val t = s.playhead.sample(System.nanoTime())
        time = t
        if (playing && t >= s.timeline.duration) {
            playing = false
            s.playhead.setRate(System.nanoTime(), 0.0)
            version++
        }
    }

    fun clear() {
        job?.cancel()
        playOnReady = false
        key = null
        scene = null
        loading = null
        error = null
        playing = false
        time = 0.0
    }

    companion object {
        /** Pilihan kecepatan print preview (× waktu cetak nyata). */
        val SPEEDS = listOf(1, 2, 5, 10, 25, 50, 100, 200, 500)
    }
}
