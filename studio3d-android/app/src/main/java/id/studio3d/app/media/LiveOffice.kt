package id.studio3d.app.media

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import id.studio3d.app.core.Thing
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Hasil satu gambar yang dibaca tampilan: letak kepala, ucapan, dan papan. Tidak pernah diubah sesudah diterbitkan. */
class OfficeLook(val heads: FloatArray, val says: IntArray, val desk: BooleanArray, val panes: FloatArray)

/**
 * Kantor 3D di thread-nya sendiri. Simulasi, pose, dan penggambaran tidak pernah memakai thread tampilan, jadi menggulir halaman
 * tidak menunggu 3D dan sebaliknya. Mutunya turun sendiri bila GPU tidak sanggup mencapai [GOAL] gambar per detik.
 */
@Stable
class LiveOffice(
    context: Context, sim: Long, private val people: Int, accent: Int,
    /** Memanggil balik pada gambar berikutnya; layar yang menentukan iramanya. */ private val beat: (Choreographer.FrameCallback) -> Unit = { Choreographer.getInstance().postFrameCallback(it) },
    /** Laju layar saat ini; ponsel bisa menurunkannya sendiri. */ private val hertz: () -> Float,
) {
    private var scene: Office3D? = null
    var ready by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    /** Gambar per detik yang benar-benar sampai ke layar. */
    var fps by mutableIntStateOf(0); private set
    /** Berubah tiap gambar, supaya papan nama ikut digambar ulang. */
    var frame by mutableLongStateOf(0L); private set
    @Volatile var look: OfficeLook? = null; private set

    @Volatile var turn = 32f
    @Volatile var tilt = 33f
        set(v) { field = v.coerceIn(8f, 78f) }
    private var reach by mutableFloatStateOf(Office3D.HOME)
    var zoom get() = reach; set(v) { reach = v.coerceIn(0.45f, 3f) }
    @Volatile var focus: Int? = null
    val outside get() = focus == null && zoom >= Office3D.OUT
    @Volatile var busy = BooleanArray(people)

    private val post = Handler(thread.looper)
    private val own = post.asCoroutineDispatcher()
    private var running = false
    private var closed = false

    init {
        val app = context.applicationContext
        post.post {
            if (closed) return@post
            try { scene = Office3D(app, sim, people, accent, hertz()); ready = true } catch (e: Throwable) { android.util.Log.w("Kantor", "Mesin 3D tidak tersedia", e); failed = true }
        }
    }

    private val tick = object : Choreographer.FrameCallback {
        private var last = 0L; private var count = 0; private var since = 0L; private var low = 0; private var high = 0; private var odd = false
        fun reset() { last = 0; count = 0; since = 0; low = 0 }
        override fun doFrame(now: Long) {
            if (!running || closed) return
            beat(this)
            val s = scene ?: return
            val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.1f); last = now
            s.turn = turn; s.tilt = tilt; s.zoom = reach; s.focus = focus
            // Saat jumlah mejanya berubah, simulasi lama ditutup lebih dulu daripada ruangannya.
            try { s.step(dt, busy) } catch (e: IllegalStateException) { running = false; return }
            if (s.render(now)) count++
            look = s.look(); frame = now
            if (since == 0L) { since = now; return }
            if (now - since < 1_000_000_000) return
            val rate = count * 1e9f / (now - since); count = 0; since = now
            fps = rate.toInt()
            // Turun bila dua detik berturut-turut di bawah sasaran, dan naik lagi hanya setelah lama lancar supaya tidak bolak-balik.
            val goal = minOf(GOAL, hertz() * 0.94f)
            if (rate < goal) { high = 0; if (++low >= 2) { low = 0; s.quality(s.level + 1) } } else { low = 0; if (++high >= 45 && s.level > 0 && !tried) { high = 0; tried = true; s.quality(s.level - 1) } }
        }
        private var tried = false
    }

    fun start() { post.post { if (!running && !closed) { running = true; tick.reset(); beat(tick) } } }
    fun stop() { post.post { running = false } }

    /** Permukaannya milik tampilan, jadi penghapusannya ditunggu sampai mesin 3D benar-benar melepasnya. */
    fun surface(s: Surface?) {
        if (s != null) { post.post { scene?.surface(s) }; return }
        val done = CountDownLatch(1); post.post { scene?.surface(null); done.countDown() }; done.await(2, TimeUnit.SECONDS)
    }
    fun resize(w: Int, h: Int) { post.post { scene?.resize(w, h) } }
    fun paint(i: Int, color: Int) { post.post { scene?.paint(i, color) } }
    fun mood(i: Int, angry: Boolean, sad: Boolean) { post.post { scene?.mood(i, angry, sad) } }
    suspend fun character(i: Int, file: String, size: Float) = withContext(own) { scene?.character(i, file, size) }
    suspend fun furnish(all: List<Thing>): List<String> = withContext(own) { scene?.furnish(all).orEmpty() }
    suspend fun picture(i: Int, sheet: Sheet): Boolean = withContext(own) { scene?.picture(i, sheet) == true }
    suspend fun film(b: Bitmap) = withContext(own) { scene?.film(b) }

    fun close() { post.post { closed = true; running = false; scene?.close(); scene = null } }

    fun says(i: Int) = look?.says?.getOrNull(i) ?: 0
    fun atDesk(i: Int) = look?.desk?.getOrNull(i) == true
    fun head(i: Int, out: FloatArray) = look.let { if (it == null || i >= people) out.fill(-9f) else it.heads.copyInto(out, 0, i * 3, i * 3 + 3) }
    fun pane(which: Int, out: FloatArray) = look.let { if (it == null) out.fill(-9f) else { val o = if (which == Office3D.BOARD) 0 else 3; it.panes.copyInto(out, 0, o, o + 3) } }

    companion object {
        const val GOAL = 72f
        /** Satu thread untuk semua ruangan: yang lama selesai ditutup sebelum yang baru dibuka. */
        private val thread by lazy { HandlerThread("kantor3d", Process.THREAD_PRIORITY_DISPLAY).apply { start() } }
    }
}
