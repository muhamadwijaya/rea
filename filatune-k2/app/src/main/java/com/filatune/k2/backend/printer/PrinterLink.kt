package com.filatune.k2.backend.printer

import java.io.Closeable
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.StateFlow
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

/** Cara aplikasi berbicara dengan printer di jaringan lokal. */
enum class PrinterProtocol(val label: String, val detail: String) {
    CREALITY(
        "Creality bawaan",
        "Firmware stok K2 Pro: upload lewat HTTP (port 80) dan perintah lewat WebSocket port 9999 — jalur yang sama dengan pengiriman dari slicer di PC.",
    ),
    MOONRAKER(
        "Moonraker / Fluidd",
        "Untuk printer yang sudah di-root dan menjalankan Moonraker (Fluidd port 4408 atau API port 7125).",
    ),
}

enum class PrintState(val label: String) {
    OFFLINE("Tidak terhubung"),
    CONNECTING("Menghubungkan…"),
    IDLE("Siaga"),
    STARTING("Menyiapkan cetak"),
    PRINTING("Mencetak"),
    PAUSED("Dijeda"),
    FINISHED("Selesai"),
    STOPPED("Dihentikan"),
    BUSY("Sibuk"),
    ERROR("Error"),
    UNKNOWN("Status tidak dikenal"),
}

data class PrinterStatus(
    val state: PrintState = PrintState.OFFLINE,
    val fileName: String? = null,
    /** 0..100 */
    val progress: Int? = null,
    val layer: Int? = null,
    val totalLayers: Int? = null,
    val nozzle: Double? = null,
    val nozzleTarget: Double? = null,
    val bed: Double? = null,
    val bedTarget: Double? = null,
    val elapsedSec: Long? = null,
    val remainingSec: Long? = null,
    val model: String? = null,
    val message: String? = null,
    /** Lampu ruang cetak (null = printer tidak melaporkan). */
    val light: Boolean? = null,
) {
    val connected: Boolean get() = state != PrintState.OFFLINE && state != PrintState.CONNECTING
    val active: Boolean get() = state == PrintState.PRINTING || state == PrintState.PAUSED || state == PrintState.STARTING
}

class PrinterException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Laporan gerak cepat (beberapa kali per detik saat mencetak), terpisah dari [PrinterStatus] agar
 * layar status tidak digambar ulang setiap nozzle bergerak. [atNanos] = waktu laporan diterima (System.nanoTime).
 */
class MotionSample(
    val atNanos: Long,
    val x: Double?,
    val y: Double?,
    val z: Double?,
    /** Kecepatan nozzle nyata (mm/s) bila dilaporkan. */
    val speed: Double? = null,
    /** Posisi baca file G-code (byte) — hanya Klipper/Moonraker. */
    val filePosition: Long? = null,
)

/** Hasil perintah mulai cetak: printer tidak membalas perintah secara langsung, jadi konfirmasi dibaca dari status. */
data class StartResult(val remotePath: String, val confirmed: Boolean)

interface PrinterLink : Closeable {
    val protocol: PrinterProtocol
    val host: String
    val status: StateFlow<PrinterStatus>

    /** Membuka koneksi; melempar [PrinterException] bila printer tidak menjawab. */
    suspend fun connect()

    /** Posisi nozzle terakhir; null = belum dilaporkan. */
    val motion: StateFlow<MotionSample?>

    /** Isi CFS terakhir yang dibaca; null = belum/tidak bisa dibaca (mis. mode Moonraker). */
    val cfs: StateFlow<CfsInfo?>

    /** Minta isi CFS terbaru dari printer (menunggu jawaban sebentar). */
    suspend fun refreshCfs(): CfsInfo?

    /** Mengunggah G-code; mengembalikan nama file di printer. */
    suspend fun upload(file: File, remoteName: String, onProgress: (Float) -> Unit = {}): String

    /** Mulai cetak; [feed] menentukan filamen dari slot CFS atau spool holder. */
    suspend fun startPrint(remoteName: String, feed: FeedTarget = FeedTarget.SpoolHolder): StartResult
    suspend fun pause()
    suspend fun resume()
    suspend fun stop()

    /**
     * Unduh G-code [remoteName] dari printer ke [dest] (dipakai tampilan cetak live).
     * false = mode ini tidak menyediakan unduhan file.
     */
    suspend fun downloadGcode(remoteName: String, dest: File, maxBytes: Long, onProgress: (Float) -> Unit = {}): Boolean = false

    /** Lampu ruang cetak; default: tidak didukung. */
    suspend fun setLight(on: Boolean) {
        throw PrinterException("Mode ini tidak bisa mengatur lampu printer.")
    }
}

object PrinterLinks {
    /** Klien bersama: koneksi LAN, tanpa cookie, timeout pendek untuk deteksi. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun create(protocol: PrinterProtocol, host: String, client: OkHttpClient = this.client): PrinterLink {
        val h = HostInput.parse(host) ?: throw PrinterException("Alamat printer tidak valid. Contoh: 192.168.1.50")
        return when (protocol) {
            PrinterProtocol.CREALITY -> CrealityLink(h.host, client, httpPort = h.port ?: 80)
            PrinterProtocol.MOONRAKER -> MoonrakerLink(h.host, client, port = h.port)
        }
    }

    /** Coba mode Creality bawaan dulu, lalu Moonraker. Mengembalikan link yang sudah terhubung. */
    suspend fun detect(host: String, client: OkHttpClient = this.client): PrinterLink {
        val errors = ArrayList<String>()
        for (p in PrinterProtocol.entries) {
            val link = create(p, host, client)
            try {
                link.connect()
                return link
            } catch (e: PrinterException) {
                errors += "${p.label}: ${e.message}"
                link.close()
            }
        }
        throw PrinterException("Printer tidak ditemukan di $host.\n" + errors.joinToString("\n"))
    }
}

/** Alamat yang diketik pengguna: "192.168.1.50", "k2pro.local", atau dengan port "192.168.1.50:8080". */
data class HostInput(val host: String, val port: Int?) {
    companion object {
        private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]{0,252})$")

        fun parse(raw: String): HostInput? {
            var s = raw.trim()
            s = s.removePrefix("http://").removePrefix("https://").removePrefix("ws://")
            s = s.substringBefore('/')
            if (s.isEmpty()) return null
            val host: String
            var port: Int? = null
            if (s.count { it == ':' } == 1) {
                host = s.substringBefore(':')
                port = s.substringAfter(':').toIntOrNull() ?: return null
                if (port !in 1..65535) return null
            } else if (s.contains(':')) {
                return null // IPv6 belum didukung
            } else {
                host = s
            }
            if (!HOST.matches(host) || host.endsWith('.') || host.contains("..")) return null
            return HostInput(host, port)
        }
    }
}

/** Isi file dengan laporan kemajuan unggah. */
internal class ProgressFileBody(
    private val file: File,
    private val type: MediaType = "application/octet-stream".toMediaType(),
    private val onProgress: (Float) -> Unit,
) : RequestBody() {
    override fun contentType() = type
    override fun contentLength() = file.length()
    override fun writeTo(sink: BufferedSink) {
        val total = file.length().coerceAtLeast(1)
        var sent = 0L
        var lastReport = -1
        file.source().use { src ->
            val buf = okio.Buffer()
            while (true) {
                val n = src.read(buf, 64 * 1024)
                if (n < 0) break
                sink.write(buf, n)
                sent += n
                val pct = (sent * 100 / total).toInt()
                if (pct != lastReport) {
                    lastReport = pct
                    onProgress(sent.toFloat() / total)
                }
            }
        }
    }
}

/** Nama file aman untuk printer: hanya huruf, angka, titik, minus, garis bawah; berakhiran .gcode. */
fun remoteGcodeName(name: String): String {
    var s = name.substringAfterLast('/').substringAfterLast('\\')
    s = s.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('.', '_')
    if (s.endsWith(".gcode", ignoreCase = true)) s = s.dropLast(6).trimEnd('.', '_')
    if (s.isEmpty()) s = "filatune"
    return s.take(114) + ".gcode"
}
