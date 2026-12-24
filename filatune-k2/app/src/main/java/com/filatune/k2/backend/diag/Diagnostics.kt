package com.filatune.k2.backend.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Laporan masalah yang disimpan di ponsel (folder aplikasi, tidak dikirim ke mana pun kecuali pengguna membagikannya):
 * - UI macet: thread utama tidak memproses pesan selama ≥ [STALL_MS]; jejak thread diambil SAAT macet,
 *   jadi tetap ada walau sistem lalu menutup aplikasi (ANR).
 * - Crash Java: pengecualian yang tidak tertangani.
 * - Keluar tidak normal yang dicatat sistem (Android 11+): ANR (dengan jejak thread utama dari sistem), crash native,
 *   ditutup karena memori habis saat terlihat.
 * - Halaman web (renderer WebView) berhenti.
 */
object Diagnostics {
    enum class Kind(val label: String) {
        STALL("UI macet"),
        ANR("Tidak menanggapi (ANR)"),
        CRASH("Crash"),
        KILLED("Ditutup sistem"),
        WEBVIEW("Halaman web berhenti"),
        GPU("Viewer 3D tanpa GPU"),
    }

    class Report(val file: File, val kind: Kind, val time: Long) {
        val title: String get() = "${kind.label} · ${stamp(time)}"
        fun text(): String = runCatching { file.readText() }.getOrDefault("")
    }

    /** Laporan keluar-paksa sebelumnya yang belum diberitahukan ke pengguna (ditampilkan sekali). */
    val unseen: StateFlow<Report?> get() = _unseen
    private val _unseen = MutableStateFlow<Report?>(null)

    /** Tab yang sedang dibuka, dicatat di setiap laporan. */
    @Volatile var screen: String = "-"

    /** Backend grafis SolidCraft yang terakhir dilaporkan halaman (mis. "Gl, MSAA 1x (saved 4x) · mode ringan"). */
    @Volatile var webGraphics: String? = null

    const val STALL_MS = 3_000L
    private const val KEEP = 12
    private const val MAX_REPORT_CHARS = 48_000
    private const val PREFS = "diagnostics"
    private const val LAST_EXIT = "lastExitTimestamp"

    @Volatile private var dir: File? = null
    @Volatile private var app: Context? = null
    private val crashHandler = AtomicBoolean(false)
    @Volatile private var watchdog: Watchdog? = null

    private val robolectric get() = Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    /** Dipanggil sekali dari Application.onCreate. */
    fun install(context: Context) {
        val appContext = context.applicationContext ?: context
        app = appContext
        dir = File(appContext.filesDir, "diag")
        if (crashHandler.compareAndSet(false, true)) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                runCatching { record(Kind.CRASH, "Thread: ${t.name}\n\n${e.stackTraceToString()}") }
                previous?.uncaughtException(t, e)
            }
        }
        // Robolectric: thread utama hanya berjalan saat tes memajukannya, jadi pengawas & pemindaian tidak dijalankan.
        if (robolectric) return
        if (watchdog == null) watchdog = Watchdog().also { it.start() }
        if (Build.VERSION.SDK_INT >= 30) thread(name = "diag-exits", isDaemon = true) { runCatching { scanExits(appContext) } }
    }

    /** Lama thread utama belum merespons (0 = normal). */
    fun mainStalledMs(): Long = watchdog?.stalledMs() ?: 0L

    fun reports(): List<Report> {
        val d = dir ?: return emptyList()
        return d.listFiles()?.mapNotNull { parse(it) }?.sortedByDescending { it.time }.orEmpty()
    }

    fun clear() {
        dir?.listFiles()?.forEach { it.delete() }
        _unseen.value = null
    }

    fun markSeen() { _unseen.value = null }

    /** Simpan laporan; [body] dipotong agar folder tetap kecil. Mengembalikan file laporan (null bila gagal). */
    fun record(kind: Kind, body: String, time: Long = System.currentTimeMillis()): Report? {
        val d = dir ?: return null
        return try {
            d.mkdirs()
            var file = File(d, "${kind.name.lowercase()}-$time.txt")
            var n = 1
            while (file.exists()) file = File(d, "${kind.name.lowercase()}-$time-${n++}.txt")
            file.writeText(header(kind, time) + body.take(MAX_REPORT_CHARS) + "\n")
            prune(d)
            Report(file, kind, time)
        } catch (_: Exception) {
            null
        }
    }

    /** Teks semua laporan untuk dibagikan (mis. ke pengembang lewat chat/email). */
    fun shareText(list: List<Report> = reports(), limit: Int = 400_000): String = buildString {
        append("Laporan masalah FilaTune K2 (${list.size})\n\n")
        for (r in list) {
            if (length > limit) { append("… (laporan lain dipotong)\n"); break }
            append("==== ").append(r.title).append(" ====\n").append(r.text()).append("\n")
        }
    }

    private fun parse(f: File): Report? {
        val name = f.name.removeSuffix(".txt")
        val kind = Kind.entries.firstOrNull { name.startsWith(it.name.lowercase() + "-") } ?: return null
        val time = name.removePrefix(kind.name.lowercase() + "-").substringBefore('-').toLongOrNull() ?: return null
        return Report(f, kind, time)
    }

    private fun prune(d: File) {
        val all = d.listFiles()?.mapNotNull { f -> parse(f) } ?: return
        all.sortedByDescending { it.time }.drop(KEEP).forEach { it.file.delete() }
    }

    private fun header(kind: Kind, time: Long): String {
        val c = app
        val version = c?.let {
            runCatching {
                val info = it.packageManager.getPackageInfo(it.packageName, 0)
                "${info.versionName} (${if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()})"
            }.getOrNull()
        } ?: "?"
        return buildString {
            append("Jenis: ").append(kind.label).append('\n')
            append("Waktu: ").append(stamp(time)).append('\n')
            append("Aplikasi: FilaTune K2 ").append(version).append('\n')
            append("Perangkat: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("Tab: ").append(screen).append('\n')
            webGraphics?.let { append("Grafis SolidCraft: ").append(it).append('\n') }
            append(memory(c)).append("\n\n")
        }
    }

    private fun memory(c: Context?): String {
        val rt = Runtime.getRuntime()
        val heap = "Heap Java ${mb(rt.totalMemory() - rt.freeMemory())}/${mb(rt.maxMemory())} MB"
        val am = c?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return heap
        val mi = ActivityManager.MemoryInfo().also { runCatching { am.getMemoryInfo(it) } }
        return "$heap · RAM bebas ${mb(mi.availMem)}/${mb(mi.totalMem)} MB${if (mi.lowMemory) " (memori rendah)" else ""}"
    }

    private fun mb(b: Long) = b shr 20

    fun stamp(time: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(time))

    /**
     * Keluar tidak normal yang dicatat sistem sejak pemindaian terakhir. Pemindaian pertama (versi ini baru dipasang)
     * juga mengambil kejadian lama yang masih disimpan sistem, mis. ANR dari versi sebelumnya.
     */
    internal fun scanExits(context: Context): List<Report> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyList()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(LAST_EXIT, 0L)
        val infos = am.getHistoricalProcessExitReasons(context.packageName, 0, 16)
        infos.maxOfOrNull { it.timestamp }?.let { newest -> if (newest > last) prefs.edit().putLong(LAST_EXIT, newest).apply() }
        val own = reports()
        val found = infos.filter { it.timestamp > last }.sortedBy { it.timestamp }.mapNotNull { info ->
            val kind = exitKind(info) ?: return@mapNotNull null
            // Crash Java sudah dicatat sendiri (dengan jejak lengkap) oleh penangkap crash.
            if (kind == Kind.CRASH && own.any { it.kind == Kind.CRASH && kotlin.math.abs(it.time - info.timestamp) < 15_000 }) {
                return@mapNotNull own.first { it.kind == Kind.CRASH && kotlin.math.abs(it.time - info.timestamp) < 15_000 }
            }
            record(kind, describe(info), info.timestamp)
        }
        found.lastOrNull()?.let { _unseen.value = it }
        return found
    }

    private fun exitKind(info: ApplicationExitInfo): Kind? {
        val visible = info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        return when (info.reason) {
            ApplicationExitInfo.REASON_ANR -> Kind.ANR
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> Kind.CRASH
            // Aplikasi di latar memang boleh ditutup sistem; yang dilaporkan hanya saat sedang dipakai.
            ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_SIGNALED ->
                if (visible) Kind.KILLED else null
            else -> null
        }
    }

    private fun describe(info: ApplicationExitInfo): String = buildString {
        append("Alasan sistem: ").append(reasonName(info.reason))
        if (info.reason == ApplicationExitInfo.REASON_SIGNALED) append(" (sinyal ").append(info.status).append(')')
        append('\n')
        info.description?.takeIf { it.isNotBlank() }?.let { append("Keterangan: ").append(it).append('\n') }
        append("Status saat itu: ").append(importanceName(info.importance)).append('\n')
        append("Memori proses: PSS ").append(info.pss / 1024).append(" MB, RSS ").append(info.rss / 1024).append(" MB\n")
        if (info.reason == ApplicationExitInfo.REASON_ANR) {
            val trace = runCatching { info.traceInputStream?.use { anrSummary(it) } }.getOrNull()
            if (trace != null) append("\nJejak dari sistem:\n").append(trace)
        }
    }

    private fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_CRASH -> "crash Java"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash native"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "gagal dimulai"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "memori ponsel habis"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "pemakaian sumber daya berlebihan"
        ApplicationExitInfo.REASON_SIGNALED -> "dihentikan sinyal"
        else -> "kode $r"
    }

    private fun importanceName(i: Int) = when {
        i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "sedang dipakai (layar depan)"
        i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "terlihat"
        else -> "di latar ($i)"
    }

    /**
     * Ringkasan jejak ANR sistem: baris judul (Subject …), blok thread "main", dan thread yang memegang kunci yang
     * ditunggu thread utama. Teks lengkapnya bisa beberapa MB, jadi dibaca terbatas.
     */
    internal fun anrSummary(input: InputStream, maxLines: Int = 120_000): String {
        val lines = input.bufferedReader().lineSequence().take(maxLines).toList()
        val head = lines.takeWhile { !it.startsWith("----- pid") }.filter { it.isNotBlank() }.take(12)
        val blocks = threadBlocks(lines)
        val main = blocks.firstOrNull { it.first().startsWith("\"main\"") } ?: return head.joinToString("\n")
        val holders = Regex("held by (?:thread|tid=)\\s*(\\d+)").findAll(main.joinToString("\n")).map { it.groupValues[1] }.toSet()
        val related = blocks.filter { b -> holders.any { b.first().contains(" tid=$it ") } }
        // Thread utama sering menunggu thread render (syncAndDrawFrame), yang menunggu GPU WebView: sertakan keduanya.
        val render = RENDER_THREADS.mapNotNull { name -> blocks.firstOrNull { it.first().startsWith("\"$name\"") } }
        return buildString {
            head.forEach { append(it).append('\n') }
            append('\n')
            main.take(160).forEach { append(it).append('\n') }
            for (b in related.take(3)) { append('\n'); b.take(80).forEach { append(it).append('\n') } }
            for (b in render) { append('\n'); b.take(40).forEach { append(it).append('\n') } }
        }
    }

    private val RENDER_THREADS = listOf("RenderThread", "Chrome_InProcGpuThread", "CrGpuMain", "VizCompositorThread", "hwuiTask0")

    private fun threadBlocks(lines: List<String>): List<List<String>> {
        val out = ArrayList<List<String>>()
        var cur: ArrayList<String>? = null
        for (l in lines) {
            if (l.startsWith("\"")) { cur?.let { out += it }; cur = arrayListOf(l); continue }
            val c = cur ?: continue
            if (l.isBlank()) { out += c; cur = null } else c += l
        }
        cur?.let { out += it }
        return out
    }

    /**
     * Pengawas thread utama: mengirim "detak" ke thread utama tiap detik. Bila detak belum diproses ≥ [STALL_MS],
     * jejak thread utama (dan thread berat lain) disimpan saat itu juga.
     */
    private class Watchdog : Thread("ft-watchdog") {
        private val main = Handler(Looper.getMainLooper())
        @Volatile private var answered = true
        @Volatile private var postedAt = 0L
        private val tick = Runnable { answered = true }

        init { isDaemon = true; priority = MAX_PRIORITY }

        fun stalledMs(): Long = if (answered) 0L else SystemClock.uptimeMillis() - postedAt

        override fun run() {
            var report: File? = null
            var last = SystemClock.uptimeMillis()
            while (true) {
                try { sleep(STEP_MS) } catch (_: InterruptedException) { return }
                val now = SystemClock.uptimeMillis()
                // Proses dibekukan/ditangguhkan (aplikasi di latar): jeda ini bukan macet.
                if (now - last > FROZEN_GAP_MS) { answered = true; report = null; last = now; continue }
                last = now
                if (answered) {
                    report?.let { f -> runCatching { f.appendText("\nPulih: thread utama berjalan lagi.\n") } }
                    report = null
                    if (now - postedAt >= INTERVAL_MS) { answered = false; postedAt = now; main.post(tick) }
                    continue
                }
                val stalled = now - postedAt
                if (report == null && stalled >= STALL_MS) {
                    report = record(Kind.STALL, "Thread utama tidak merespons ${stalled / 1000.0} detik.\n\n" + dump())?.file
                }
            }
        }

        private fun dump(): String = buildString {
            val all = getAllStackTraces()
            val mainThread = Looper.getMainLooper().thread
            append("Thread utama (").append(mainThread.state).append("):\n")
            (all[mainThread] ?: mainThread.stackTrace).take(80).forEach { append("  at ").append(it).append('\n') }
            val busy = all.entries.filter { (t, st) ->
                t !== mainThread && t !== this@Watchdog && st.isNotEmpty() && t.state != State.WAITING && t.state != State.TIMED_WAITING
            }.take(10)
            for ((t, st) in busy) {
                append("\nThread ").append(t.name).append(" (").append(t.state).append("):\n")
                st.take(24).forEach { append("  at ").append(it).append('\n') }
            }
        }

        companion object {
            const val STEP_MS = 250L
            const val INTERVAL_MS = 1_000L
            const val FROZEN_GAP_MS = 2_000L
        }
    }
}
