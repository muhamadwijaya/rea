package id.studio3d.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.view.Surface
import android.view.TextureView
import id.studio3d.app.core.AppState
import id.studio3d.app.core.Platform

/** Satu tontonan: video buatan tim sendiri di ponsel, atau film berlisensi bebas di internet. */
data class Reel(val title: String, val source: String, val credit: String)

/**
 * Pemutar di balik layar besar kantor. Videonya benar-benar diputar di [view], lalu gambarnya disalin ke layar 3D.
 * Semua fungsi dipanggil dari thread utama.
 */
class Cinema(private val context: Context) {
    val view = TextureView(context).apply { alpha = 0.01f; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
    var now: Reel? = null; private set
    private var player: MediaPlayer? = null
    private var ready = false
    private var surface: Surface? = null
    private var turn = 0
    private val broken = mutableSetOf<String>()
    // Bergiliran, karena GPU masih membaca gambar sebelumnya.
    private val frames = List(3) { Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888) }

    /** Film dari internet hanya lewat Wi-Fi supaya kuota pemilik tidak habis. */
    fun reels(platform: Platform?, s: AppState): List<Reel> {
        val own = s.jobs.filter { (platform == null || it.platform == platform) && it.videoPath?.let { f -> java.io.File(f).exists() } == true }.sortedByDescending { it.slotAt }.take(4)
            .map { Reel(it.script?.title ?: it.idea?.title ?: "Video tim", it.videoPath!!, "Karya tim ${it.platform.label}") }
        val net = context.getSystemService(ConnectivityManager::class.java)
        val films = if (net?.activeNetwork == null || net.isActiveNetworkMetered) emptyList() else FILMS
        // Berselang-seling: satu karya sendiri untuk dipelajari, satu film untuk hiburan.
        return (0 until maxOf(own.size, films.size)).flatMap { listOfNotNull(own.getOrNull(it), films.getOrNull(it)) }.filter { it.source !in broken }
    }

    /** Memutar atau melanjutkan salah satu [reels]; [loud] menyalakan suaranya. */
    fun play(reels: List<Reel>, loud: Boolean) {
        val p = player
        if (p != null) { if (ready) { val v = if (loud) 1f else 0f; p.setVolume(v, v); if (!p.isPlaying) p.start() }; return }
        val texture = view.surfaceTexture ?: return
        val reel = reels.getOrNull(turn++ % reels.size.coerceAtLeast(1)) ?: return
        now = reel
        player = MediaPlayer().apply {
            setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) fit(w, h) }
            setOnPreparedListener { ready = true }
            setOnCompletionListener { stop() }
            setOnErrorListener { _, _, _ -> broken += reel.source; stop(); true }
        }
        runCatching { player!!.run { setDataSource(reel.source); setSurface(Surface(texture).also { surface = it }); prepareAsync() } }.onFailure { broken += reel.source; stop() }
    }

    fun pause() { if (ready && player?.isPlaying == true) player?.pause() }

    /** Gambar yang sedang tampil, atau null bila belum ada. Video tegak tetap utuh, dengan bidang hitam di kiri dan kanannya. */
    fun frame(): Bitmap? {
        val raw = raw ?: return null
        if (!ready || !view.isAvailable) return null
        view.getBitmap(raw)
        return frames[drawn++ % frames.size].also { Canvas(it).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(raw, (WIDE - raw.width) / 2f, (HIGH - raw.height) / 2f, null) } }
    }
    private var drawn = 0
    private var raw: Bitmap? = null

    private fun fit(w: Int, h: Int) { val k = minOf(WIDE.toFloat() / w, HIGH.toFloat() / h); raw = Bitmap.createBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888) }

    private fun stop() { ready = false; now = null; raw = null; player?.release(); player = null; surface?.release(); surface = null }
    fun close() = stop()

    companion object {
        const val WIDE = 640; const val HIGH = 360
        private const val ARCHIVE = "https://archive.org/download"
        /** Film terbuka Blender Foundation; lisensinya mengizinkan diputar bebas dengan menyebut pembuatnya. */
        val FILMS = listOf(
            Reel("Big Buck Bunny", "$ARCHIVE/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4", "Blender Foundation, CC BY 3.0"),
            Reel("Tears of Steel", "$ARCHIVE/Tears-of-Steel/tears_of_steel_720p.mp4", "Blender Foundation, CC BY 3.0"),
            Reel("Sintel", "$ARCHIVE/Sintel/sintel-2048-stereo_512kb.mp4", "Blender Foundation, CC BY 3.0"),
            Reel("Elephants Dream", "$ARCHIVE/ElephantsDream/ed_1024.mp4", "Orange Open Movie Project, CC BY 3.0"),
        )
    }
}
