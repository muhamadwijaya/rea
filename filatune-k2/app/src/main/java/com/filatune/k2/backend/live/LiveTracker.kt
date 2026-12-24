package com.filatune.k2.backend.live

import com.filatune.k2.backend.printer.PrintState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Waktu timeline yang ditampilkan, dibaca renderer tiap frame dari thread mana pun.
 * Nilai = base + (t − at)·rate + offset·e^(−(t − at)/tau): koreksi dari printer meluruh halus
 * sehingga printhead tidak meloncat setiap kali status baru datang.
 */
class Playhead(val duration: Double) {
    class Anchor(val gen: Int, val atNanos: Long, val base: Double, val rate: Double, val offset: Double, val tau: Double)

    @Volatile
    var anchor = Anchor(0, System.nanoTime(), 0.0, 0.0, 0.0, 1.0)
        private set

    fun sample(nanos: Long): Double {
        val a = anchor
        val dt = (nanos - a.atNanos) / 1e9
        val v = if (dt <= 0) a.base + a.offset else a.base + dt * a.rate + if (a.offset != 0.0) a.offset * exp(-dt / a.tau) else 0.0
        return v.coerceIn(0.0, duration)
    }

    /**
     * Perkiraan terbaik waktu printer: garis target tanpa koreksi visual yang sedang meluruh.
     * Pelacak memakai ini (bukan [sample]) agar kehalusan tampilan tidak menarik pencocokan ke belakang.
     */
    fun target(nanos: Long): Double {
        val a = anchor
        val dt = max(0.0, (nanos - a.atNanos) / 1e9)
        return (a.base + dt * a.rate).coerceIn(0.0, duration)
    }

    /** Menuju garis ([target], [rate]) mulai dari nilai yang sedang tampil (tanpa loncatan). */
    fun steer(nanos: Long, target: Double, rate: Double, tau: Double = 0.8) {
        val a = anchor
        anchor = Anchor(a.gen, nanos, target, rate, sample(nanos) - target, tau)
    }

    /** Pindah langsung (renderer boleh mundur), mis. geser slider simulasi atau koreksi besar. */
    fun jump(nanos: Long, value: Double, rate: Double) {
        anchor = Anchor(anchor.gen + 1, nanos, value.coerceIn(0.0, duration), rate, 0.0, 1.0)
    }

    /** Ubah laju tanpa mengubah posisi (jeda/lanjut, kecepatan simulasi). */
    fun setRate(nanos: Long, rate: Double) {
        val a = anchor
        val v = sample(nanos)
        anchor = Anchor(a.gen, nanos, v, rate, 0.0, 1.0)
    }
}

/**
 * Keadaan playhead untuk satu renderer: waktu (tidak pernah mundur kecuali [Playhead.jump]),
 * gerakan aktif, dan posisi nozzle hasil interpolasi.
 */
class LiveCursor {
    var time = 0.0; private set
    var move = 0; private set
    var fraction = 0f; private set
    val head = FloatArray(3)
    private var gen = -1
    private var src: Playhead? = null

    fun update(tl: GcodeTimeline, p: Playhead, nanos: Long) {
        val a = p.anchor
        var t = p.sample(nanos)
        if (src !== p || a.gen != gen) {
            src = p; gen = a.gen; move = 0
        } else if (t < time) {
            t = time
        }
        time = t
        move = tl.moveAt(t, move)
        fraction = tl.fraction(move, t)
        tl.position(move, fraction, head)
    }
}

/** Satu laporan printer untuk pelacak. Semua nilai opsional: tiap firmware melaporkan hal berbeda. */
class LiveObservation(
    val atNanos: Long,
    val state: PrintState,
    /** Layer berjalan, mulai 1 (0 = belum mulai layer pertama). */
    val layer: Int? = null,
    val progress: Int? = null,
    val x: Double? = null,
    val y: Double? = null,
    val z: Double? = null,
    /** Posisi baca file G-code di printer (Klipper virtual_sdcard). */
    val filePosition: Long? = null,
    /** Jumlah layer menurut printer; bila beda dengan file, nomor layer printer tidak dipakai untuk memilih. */
    val totalLayers: Int? = null,
)

/**
 * Memetakan status printer ke waktu pada [timeline] lalu menggerakkan [playhead].
 * Urutan sumber: posisi nozzle (paling tepat) → posisi baca file → layer → persen.
 * Di antara laporan, playhead berjalan sendiri dengan laju yang dikalibrasi dari laporan sebelumnya.
 * Tidak thread-safe: panggil [observe] dari satu coroutine.
 */
class LiveTracker(val timeline: GcodeTimeline, val playhead: Playhead = Playhead(timeline.duration)) {
    /** Laju printer dibanding perkiraan waktu G-code (1 = sama). */
    var rate = 1.0
        private set
    var lastMeasure: Measure? = null
        private set

    class Measure(val time: Double, val precise: Boolean, val distanceMm: Double? = null)

    /**
     * Terkunci = laporan posisi terakhir cocok dan belum lama: kandidat yang sama dekat (dinding yang
     * berulang tiap layer) dipilih yang paling dekat dengan perkiraan waktu. Belum terkunci → utamakan
     * layer yang dilaporkan printer, agar tidak terkunci di layer tetangga.
     */
    private var lockedUntil = Long.MIN_VALUE
    private var mismatchSince = Long.MIN_VALUE

    private val histNanos = LongArray(HISTORY)
    private val histTime = DoubleArray(HISTORY)
    private var histStart = 0
    private var histSize = 0

    fun observe(o: LiveObservation) {
        val pred = playhead.target(o.atNanos)
        when (o.state) {
            PrintState.FINISHED -> {
                if (pred < timeline.duration) playhead.jump(o.atNanos, timeline.duration, 0.0)
                clearHistory()
                return
            }
            PrintState.PRINTING, PrintState.PAUSED, PrintState.STARTING, PrintState.BUSY, PrintState.UNKNOWN -> Unit
            else -> {
                playhead.setRate(o.atNanos, 0.0)
                clearHistory()
                return
            }
        }
        val running = o.state == PrintState.PRINTING
        val m = measure(o, pred)
        lastMeasure = m
        if (m != null && m.precise) checkLock(o, m)
        if (m == null) {
            if (!running) playhead.setRate(o.atNanos, 0.0) else if (playhead.anchor.rate == 0.0) playhead.setRate(o.atNanos, rate)
            return
        }
        if (running && m.precise) record(o.atNanos, m.time) else if (!running) clearHistory()
        val r = if (running) rate else 0.0
        if (abs(m.time - pred) > JUMP_SECONDS) {
            playhead.jump(o.atNanos, m.time, r)
            clearHistory()
            if (running && m.precise) record(o.atNanos, m.time)
        } else {
            playhead.steer(o.atNanos, m.time, r)
        }
    }

    /**
     * Kunci dilepas bila layer hasil cocok terus berbeda dari layer laporan printer lebih dari
     * [MISMATCH_SECONDS] (printer membaca G-code sedikit di depan gerakan, jadi beda sesaat wajar).
     */
    private fun checkLock(o: LiveObservation, m: Measure) {
        lockedUntil = o.atNanos + LOCK_NANOS
        val l = trustedLayer(o) ?: return
        val matched = timeline.layerOf(timeline.moveAt(m.time))
        if (matched == l || l < 0) {
            mismatchSince = Long.MIN_VALUE
        } else if (mismatchSince == Long.MIN_VALUE) {
            mismatchSince = o.atNanos
        } else if (o.atNanos - mismatchSince > MISMATCH_SECONDS * 1e9) {
            lockedUntil = Long.MIN_VALUE
            mismatchSince = Long.MIN_VALUE
        }
    }

    /** Layer laporan (mulai 0) bila penomorannya cocok dengan file ini. */
    private fun trustedLayer(o: LiveObservation): Int? {
        val layer = o.layer ?: return null
        val tl = timeline
        if (tl.layerCount == 0) return null
        if (o.totalLayers != null && o.totalLayers > 0 && o.totalLayers != tl.layerCount) return null
        return (layer - 1).coerceAtMost(tl.layerCount - 1)
    }

    /** Waktu timeline yang paling cocok dengan laporan [o]; null bila laporan tidak berisi petunjuk. */
    fun measure(o: LiveObservation, pred: Double): Measure? {
        val tl = timeline
        val hasPos = o.x != null && o.y != null
        val prefer = if (o.atNanos < lockedUntil) null else trustedLayer(o)?.takeIf { it >= 0 }
        // 1) Klipper: posisi baca file. Printer membaca beberapa detik di depan gerakan nyata.
        val fp = o.filePosition
        if (fp != null && fp > 0) {
            val i = tl.moveAtOffset(fp)
            if (hasPos) {
                val lo = tl.moveAt(tl.startTime(i) - READ_AHEAD_WINDOW, i)
                nearest(o, lo, i + 1, pred, null)?.let { if (it.distanceMm!! < MATCH_MM) return it }
            }
            return Measure(max(0.0, tl.startTime(i) - READ_AHEAD), false)
        }
        val layer = o.layer
        val l = if (layer != null && tl.layerCount > 0) (layer - 1).coerceAtMost(tl.layerCount - 1) else null
        // 2) Posisi nozzle: cari segmen terdekat, utamakan yang dekat dengan perkiraan waktu.
        if (hasPos) {
            val near = tl.moveAt(pred - NEAR_WINDOW)
            val far = tl.moveAt(pred + NEAR_WINDOW, near) + 1
            val (lo, hi) = when {
                l == null -> near to far
                l < 0 -> 0 to tl.layerStart(0) + 1
                else -> tl.layerStart(max(l - 1, 0)) to tl.layerEnd(min(l + 1, tl.layerCount - 1))
            }
            // Jendela sempit dulu (murah), lalu seluruh rentang layer bila belum cocok.
            val a = max(lo, near); val b = min(hi, far)
            val quick = if (a < b) nearest(o, a, b, pred, prefer) else null
            val best = if (quick != null && quick.distanceMm!! < QUICK_MM) quick else nearest(o, lo, hi, pred, prefer)
            if (best != null && best.distanceMm!! < MATCH_MM) return best
        }
        // 3) Hanya layer: jepit perkiraan ke rentang waktu layer itu.
        if (l != null) {
            return if (l < 0) {
                Measure(pred.coerceIn(0.0, tl.startTime(tl.layerStart(0))), false)
            } else {
                val t0 = tl.startTime(tl.layerStart(l))
                val t1 = tl.endTime(tl.layerEnd(l) - 1)
                Measure(pred.coerceIn(t0, t1), false)
            }
        }
        // 4) Hanya persen (dianggap persen byte file seperti Klipper).
        val p = o.progress
        if (p != null && p in 0..100) {
            val a = tl.startTime(tl.moveAtOffset(tl.fileSize * p / 100))
            val b = if (p >= 100) tl.duration else tl.startTime(tl.moveAtOffset(tl.fileSize * (p + 1) / 100))
            return Measure(pred.coerceIn(a, max(a, b)), false)
        }
        return null
    }

    /**
     * Segmen di [lo, hi) yang paling dekat ke posisi laporan. Di antara kandidat yang hampir sama dekat
     * (mis. dinding yang dilewati berulang), dipilih yang di layer [prefer] (bila ada), lalu yang
     * waktunya paling dekat dengan [pred].
     */
    private fun nearest(o: LiveObservation, lo: Int, hi: Int, pred: Double, prefer: Int?): Measure? {
        val tl = timeline
        val px = o.x!!.toFloat(); val py = o.y!!.toFloat(); val pz = o.z?.toFloat()
        val end = min(hi, tl.moveCount)
        if (lo >= end) return null
        var best = Float.MAX_VALUE
        for (i in lo until end) {
            val c = cost(tl, i, px, py, pz)
            if (c < best) best = c
        }
        val tol = best + TIE_MM
        val pa = if (prefer != null) tl.layerStart(prefer) else 0
        val pb = if (prefer != null) tl.layerEnd(prefer) else 0
        var pick = -1; var pickU = 0f; var pickDt = Double.MAX_VALUE
        for (i in lo until end) {
            val c = cost(tl, i, px, py, pz)
            if (c > tol) continue
            val u = lastU
            val t = tl.startTime(i) + (tl.endTime(i) - tl.startTime(i)) * u
            val dt = abs(t - pred) + if (prefer != null && (i < pa || i >= pb)) OTHER_LAYER_PENALTY else 0.0
            if (dt < pickDt) { pickDt = dt; pick = i; pickU = u }
        }
        if (pick < 0) return null
        val t = tl.startTime(pick) + (tl.endTime(pick) - tl.startTime(pick)) * pickU
        return Measure(t, true, best.toDouble())
    }

    private var lastU = 0f

    /**
     * Jarak (mm) titik laporan ke segmen i, ditambah selisih Z. Z laporan Klipper ikut kompensasi bed mesh,
     * jadi Z hanya petunjuk: layer bertetangga tetap dianggap seri dan dipilih lewat layer/kontinuitas.
     * Parameter segmen di [lastU].
     */
    private fun cost(tl: GcodeTimeline, i: Int, px: Float, py: Float, pz: Float?): Float {
        val ax = tl.x(i); val ay = tl.y(i); val bx = tl.x(i + 1); val by = tl.y(i + 1)
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        var u = if (l2 > 1e-12f) ((px - ax) * dx + (py - ay) * dy) / l2 else 0f
        u = u.coerceIn(0f, 1f)
        lastU = u
        val qx = ax + dx * u - px; val qy = ay + dy * u - py
        var d = sqrt(qx * qx + qy * qy)
        if (pz != null) {
            val z = tl.z(i) + (tl.z(i + 1) - tl.z(i)) * u
            d += abs(z - pz)
        }
        return d
    }

    private fun record(nanos: Long, time: Double) {
        val idx = (histStart + histSize) % HISTORY
        histNanos[idx] = nanos; histTime[idx] = time
        if (histSize < HISTORY) histSize++ else histStart = (histStart + 1) % HISTORY
        // Laju = kemajuan timeline ÷ waktu nyata, dari laporan tertua yang 20–120 detik lalu.
        for (k in 0 until histSize) {
            val j = (histStart + k) % HISTORY
            val age = (nanos - histNanos[j]) / 1e9
            if (age > RATE_MAX_AGE) continue
            if (age < RATE_MIN_AGE) break
            val r = ((time - histTime[j]) / age).coerceIn(0.2, 5.0)
            rate = rate * 0.6 + r * 0.4
            break
        }
    }

    private fun clearHistory() { histStart = 0; histSize = 0; lockedUntil = Long.MIN_VALUE; mismatchSince = Long.MIN_VALUE }

    companion object {
        const val JUMP_SECONDS = 6.0
        /** Klipper membaca G-code ±2 detik di depan gerakan (antrean lookahead). */
        const val READ_AHEAD = 1.5
        const val READ_AHEAD_WINDOW = 12.0
        const val NEAR_WINDOW = 25.0
        const val QUICK_MM = 1.5f
        const val MATCH_MM = 4.0
        /** Lebih kecil dari jarak antar-dinding (±0,4 mm) agar dinding dalam/luar tidak tertukar. */
        const val TIE_MM = 0.3f
        const val MISMATCH_SECONDS = 8.0
        private const val LOCK_NANOS = 10_000_000_000L
        private const val OTHER_LAYER_PENALTY = 1e7
        const val RATE_MIN_AGE = 20.0
        const val RATE_MAX_AGE = 120.0
        private const val HISTORY = 256
    }
}
