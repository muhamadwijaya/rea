package com.filatune.k2.backend.cloud

import com.filatune.k2.backend.printer.MotionSample
import com.filatune.k2.backend.printer.PrintState
import com.filatune.k2.backend.printer.PrinterStatus

/**
 * Status cetak satu printer yang diterbitkan ke akun oleh ponsel yang tersambung ke printer itu, agar ponsel
 * lain (di jaringan mana pun) bisa menonton live print 3D-nya. [historyId]/[driveFile] menunjuk entri riwayat yang
 * berisi G-code yang sedang dicetak (bila dikirim dari aplikasi).
 */
data class LiveFeed(
    /** Id dokumen: id printer di ponsel penerbit. */
    val key: String,
    val printerName: String,
    /** Id pemasangan aplikasi penerbit (ponsel ini tidak menampilkan siarannya sendiri). */
    val device: String,
    val deviceName: String,
    val status: PrinterStatus,
    val x: Double? = null,
    val y: Double? = null,
    val z: Double? = null,
    val speed: Double? = null,
    val filePosition: Long? = null,
    val historyId: String? = null,
    val driveFile: String? = null,
    /** Waktu terbit menurut jam ponsel penerbit (ms). */
    val sentAt: Long = 0,
    /** Waktu diterima server (ms), null = belum tersimpan di server. */
    val serverAt: Long? = null,
) {
    /** Masih disiarkan: diperbarui dalam [STALE_MS] terakhir. */
    fun fresh(now: Long): Boolean = now - (serverAt ?: sentAt) <= STALE_MS

    fun motion(atNanos: Long): MotionSample? =
        if (x == null && y == null && filePosition == null) null else MotionSample(atNanos, x, y, z, speed, filePosition)

    companion object {
        /** Ponsel penerbit mengirim ±tiap [LivePublishGate.ACTIVE_MS]; lebih lama dari ini = berhenti siaran. */
        const val STALE_MS = 90_000L

        /** Bidang dokumen Firestore (tipe sederhana saja: String, Long, Double, Boolean). */
        fun encode(f: LiveFeed): Map<String, Any?> = mapOf(
            "printerName" to f.printerName,
            "device" to f.device,
            "deviceName" to f.deviceName,
            "state" to f.status.state.name,
            "fileName" to f.status.fileName,
            "progress" to f.status.progress?.toLong(),
            "layer" to f.status.layer?.toLong(),
            "totalLayers" to f.status.totalLayers?.toLong(),
            "nozzle" to f.status.nozzle,
            "nozzleTarget" to f.status.nozzleTarget,
            "bed" to f.status.bed,
            "bedTarget" to f.status.bedTarget,
            "elapsedSec" to f.status.elapsedSec,
            "remainingSec" to f.status.remainingSec,
            "model" to f.status.model,
            "message" to f.status.message,
            "x" to f.x, "y" to f.y, "z" to f.z,
            "speed" to f.speed,
            "filePosition" to f.filePosition,
            "historyId" to f.historyId,
            "driveFile" to f.driveFile,
            "sentAt" to f.sentAt,
        )

        /** Dokumen dari server; null bila bukan siaran yang bisa dibaca. [serverAt] dibaca adaptor Firestore. */
        fun decode(key: String, m: Map<String, Any?>, serverAt: Long?): LiveFeed? {
            fun str(k: String) = (m[k] as? String)?.takeIf { it.isNotBlank() }
            fun lng(k: String) = (m[k] as? Number)?.toLong()
            fun int(k: String) = (m[k] as? Number)?.toInt()
            fun dbl(k: String) = (m[k] as? Number)?.toDouble()?.takeIf { it.isFinite() }
            val state = str("state")?.let { s -> PrintState.entries.firstOrNull { it.name == s } } ?: return null
            return LiveFeed(
                key = key,
                printerName = str("printerName") ?: "Printer",
                device = str("device") ?: "",
                deviceName = str("deviceName") ?: "",
                status = PrinterStatus(
                    state = state,
                    fileName = str("fileName"),
                    progress = int("progress"),
                    layer = int("layer"),
                    totalLayers = int("totalLayers"),
                    nozzle = dbl("nozzle"),
                    nozzleTarget = dbl("nozzleTarget"),
                    bed = dbl("bed"),
                    bedTarget = dbl("bedTarget"),
                    elapsedSec = lng("elapsedSec"),
                    remainingSec = lng("remainingSec"),
                    model = str("model"),
                    message = str("message"),
                ),
                x = dbl("x"), y = dbl("y"), z = dbl("z"),
                speed = dbl("speed"),
                filePosition = lng("filePosition"),
                historyId = str("historyId"),
                driveFile = str("driveFile"),
                sentAt = lng("sentAt") ?: 0,
                serverAt = serverAt,
            )
        }
    }
}

/**
 * Kapan status printer diterbitkan ke akun: segera saat keadaan/file/layer berubah, lalu tiap [ACTIVE_MS] selama
 * mencetak dan tiap [IDLE_MS] saat siaga. Kuota gratis Firestore (20.000 tulis/hari) cukup untuk ±22 jam cetak per hari.
 */
class LivePublishGate {
    private var lastAt = Long.MIN_VALUE / 2
    private var lastKey: List<Any?>? = null

    fun shouldSend(now: Long, s: PrinterStatus): Boolean {
        val key = listOf(s.state, s.fileName, s.layer)
        val interval = if (s.active) ACTIVE_MS else IDLE_MS
        if (key == lastKey && now - lastAt < interval) return false
        lastKey = key
        lastAt = now
        return true
    }

    companion object {
        const val ACTIVE_MS = 4_000L
        const val IDLE_MS = 60_000L
    }
}
