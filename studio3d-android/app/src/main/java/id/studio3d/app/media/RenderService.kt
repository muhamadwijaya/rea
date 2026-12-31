package id.studio3d.app.media

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.args
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val START = 1
private const val HALT = 2
private const val PROGRESS = 3
private const val DONE = 4

/**
 * Mesin render hidup di prosesnya sendiri (":render"). Bila driver GPU, encoder, atau memorinya bermasalah, hanya proses
 * ini yang mati; aplikasi dan tim tetap berjalan, lalu rendernya diulang oleh [Renderer].
 */
open class RenderService : Service() {
    @Volatile private var halted = false
    private val inbox by lazy {
        Messenger(object : Handler(mainLooper) {
            override fun handleMessage(m: Message) { when (m.what) { START -> begin(m.data, m.replyTo); HALT -> halted = true } }
        })
    }

    override fun onBind(intent: Intent): IBinder = inbox.binder

    private fun begin(job: Bundle, to: Messenger) {
        halted = false
        thread(name = "render") {
            val answer = Bundle()
            try {
                val plan = AppJson.parseToJsonElement(File(job.getString("plan")!!).readText())
                val filmer = Filmer(this, job.getBoolean("gentle"))
                val made = when (val cmd = job.getString("cmd")) {
                    "film" -> filmer.shoot(AppJson.decodeFromJsonElement(plan), { halted }) { p -> tell(to, Message.obtain(null, PROGRESS, p, 0)) }
                    "stills" -> filmer.stills(AppJson.decodeFromJsonElement(plan)) { halted }
                    "page" -> AppJson.decodeFromJsonElement<Trial>(plan).let { t -> if (t.html) HtmlStage(this, File(t.dir), t.width, t.height, 30).use { args("seconds" to it.seconds) } else ReelPage.attempt(this, t) { halted } }
                    else -> error("Perintah $cmd tidak dikenal")
                }
                answer.putString("ok", made.toString())
            } catch (e: OutOfMemoryError) {
                answer.putBoolean("retry", true); answer.putString("error", "memori ponsel tidak cukup")
            } catch (e: Throwable) {
                answer.putString("error", e.message ?: e.javaClass.simpleName)
            }
            tell(to, Message.obtain(null, DONE).apply { data = answer })
        }
    }

    private fun tell(to: Messenger, m: Message) { runCatching { to.send(m) } }
}

/** Mesin render kedua, khusus film panjang, supaya video pendek tetap dirender selagi filmnya dikerjakan. */
class LongRenderService : RenderService()

/** Menjalankan satu pekerjaan di proses render dan menunggunya. Proses yang mati mendadak dicoba lagi dengan gambar yang lebih ringan. */
class Renderer(private val context: Context, private val long: Boolean = false) {
    fun run(cmd: String, arg: JsonElement, stopped: () -> Boolean, progress: (Int) -> Unit = {}): JsonElement {
        // Memeriksa film dan merekam video memakai proses yang sama, jadi bergiliran. Proses untuk film panjang berjalan bersamaan selama memorinya lapang.
        while (!turn.tryAcquire(500, TimeUnit.MILLISECONDS)) if (stopped()) throw IOException("Render dihentikan")
        try {
            while (!enter()) { if (stopped()) throw IOException("Render dihentikan"); Thread.sleep(500) }
            try { return alone(cmd, arg, stopped, progress) } finally { synchronized(turns) { working-- } }
        } finally { turn.release() }
    }

    private val turn get() = turns[if (long) 1 else 0]
    private fun enter(): Boolean = synchronized(turns) { (working == 0 || roomy()).also { if (it) working++ } }
    private fun roomy(): Boolean = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.let { !it.lowMemory && it.availMem - it.threshold > SPACE }

    private fun alone(cmd: String, arg: JsonElement, stopped: () -> Boolean, progress: (Int) -> Unit): JsonElement {
        // Rencananya bisa lebih besar dari batas pesan antar proses, jadi lewat berkas.
        val plan = File.createTempFile("rencana", ".json", context.cacheDir)
        try {
            plan.writeText(arg.toString())
            var why = ""
            for (attempt in 0 until TRIES) {
                if (stopped()) throw IOException("Render dihentikan")
                val answer = once(cmd, plan, attempt > 0, stopped, progress)
                answer.getString("ok")?.let { return AppJson.parseToJsonElement(it) }
                why = answer.getString("error").orEmpty()
                if (!answer.getBoolean("retry")) throw IOException(why)
            }
            throw IOException("Mesin render berhenti $TRIES kali: $why")
        } finally { plan.delete() }
    }

    private fun once(cmd: String, plan: File, gentle: Boolean, stopped: () -> Boolean, progress: (Int) -> Unit): Bundle {
        val box = LinkedBlockingQueue<Any>()
        val replies = HandlerThread("render-jawab").apply { start() }
        val inbox = Messenger(object : Handler(replies.looper) {
            override fun handleMessage(m: Message) { if (m.what == PROGRESS) progress(m.arg1) else if (m.what == DONE) box.add(m.data) }
        })
        val link = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { box.add(Messenger(binder)) }
            override fun onServiceDisconnected(name: ComponentName) { box.add(DEAD) }
            override fun onBindingDied(name: ComponentName) { box.add(DEAD) }
        }
        val since = System.currentTimeMillis()
        try {
            if (!context.bindService(Intent(context, if (long) LongRenderService::class.java else RenderService::class.java), link, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) throw IOException("Mesin render tidak bisa dinyalakan")
            var engine: Messenger? = null; var told = false
            while (true) {
                if (stopped() && !told) { told = true; val e = engine ?: throw IOException("Render dihentikan"); runCatching { e.send(Message.obtain(null, HALT)) } }
                when (val x = box.poll(500, TimeUnit.MILLISECONDS)) {
                    null -> if (engine == null && System.currentTimeMillis() - since > 60_000) throw IOException("Mesin render tidak menjawab")
                    // Sambungan kedua berarti prosesnya sempat mati dan dinyalakan ulang oleh Android; pekerjaannya sudah hilang.
                    is Messenger -> if (engine == null) {
                        engine = x
                        val m = Message.obtain(null, START).apply { replyTo = inbox; data = Bundle().apply { putString("cmd", cmd); putString("plan", plan.path); putBoolean("gentle", gentle) } }
                        runCatching { x.send(m) }.onFailure { return dead(since) }
                    }
                    is Bundle -> return x
                    else -> return dead(since)
                }
            }
        } finally {
            runCatching { context.unbindService(link) }
            replies.quitSafely()
        }
    }

    private fun dead(since: Long): Bundle {
        Thread.sleep(1_500) // Android mencatat sebabnya sesaat setelah prosesnya hilang.
        return Bundle().apply { putBoolean("retry", true); putString("error", Exits.why(context, since - 1_000) { it.endsWith(if (long) ":render2" else ":render") } ?: "sebabnya tidak dicatat Android") }
    }

    private companion object { const val TRIES = 3; val DEAD = Any(); const val SPACE = 700L shl 20; val turns = List(2) { java.util.concurrent.Semaphore(1, true) }; var working = 0 }
}

/** Alasan sebuah proses aplikasi ini mati, menurut catatan Android 11 ke atas. */
object Exits {
    /** null bila tidak ada yang mati sejak [since], atau matinya karena ditutup dengan sengaja. */
    fun why(context: Context, since: Long, of: (String) -> Boolean): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        val all = runCatching { context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 10) }.getOrNull().orEmpty()
        val last = all.filter { it.timestamp > since && it.pid != Process.myPid() && of(it.processName) }.maxByOrNull { it.timestamp } ?: return null
        val size = if (last.pss > 0) " (memakai ${last.pss / 1024} MB)" else ""
        return when (last.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "ponsel kehabisan memori$size"
            ApplicationExitInfo.REASON_CRASH -> "kesalahan program: ${last.description.orEmpty().take(120)}"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "mesin 3D atau driver GPU berhenti mendadak$size"
            ApplicationExitInfo.REASON_ANR -> "layar tidak menjawab terlalu lama"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "dihentikan sistem karena memakai terlalu banyak daya"
            ApplicationExitInfo.REASON_SIGNALED -> "dihentikan sistem$size"
            else -> null
        }
    }
}
