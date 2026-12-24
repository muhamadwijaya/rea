package com.filatune.k2.backend.slicer

import java.util.ArrayDeque
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.coroutines.cancellation.CancellationException
import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.Location
import org.locationtech.jts.geom.prep.PreparedGeometryFactory
import org.locationtech.jts.index.strtree.STRtree
import org.locationtech.jts.noding.BasicSegmentString
import org.locationtech.jts.noding.FastSegmentSetIntersectionFinder
import org.locationtech.jts.noding.SegmentStringUtil

/**
 * Jalur kerja paralel slicer. Pekerjaan per layer dibagi ke beberapa thread, tetapi hasilnya
 * selalu diambil menurut urutan layer, jadi G-code sama persis dengan mode satu thread.
 * [threadInit] dijalankan sekali di tiap thread pekerja (mis. menurunkan prioritas di Android).
 */
internal class Lanes(threads: Int, private val threadInit: () -> Unit = {}) : AutoCloseable {
    val size = threads.coerceAtLeast(1)
    private val pool: ExecutorService? = if (size > 1) {
        Executors.newFixedThreadPool(size) { r ->
            Thread({ threadInit(); r.run() }, "slicer-lane").apply { isDaemon = true }
        }
    } else null

    /** Hasil [count] tugas berurutan; paling banyak [window] tugas berjalan di depan pembaca. */
    inner class Ordered<T>(private val count: Int, private val cancelled: () -> Boolean, private val f: (Int) -> T) {
        private val window = size * 3
        private val queue = ArrayDeque<Future<T>>()
        private var submitted = 0
        private var taken = 0

        private fun fill() {
            val p = pool ?: return
            while (submitted < count && queue.size < window) {
                val i = submitted++
                queue.add(p.submit<T> { if (cancelled()) throw CancellationException() else f(i) })
            }
        }

        fun next(): T {
            check(taken < count)
            if (cancelled()) throw CancellationException()
            val i = taken++
            if (pool == null) return f(i)
            fill()
            val head = queue.poll()!!
            fill()
            return try {
                head.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }

    fun <T> stream(count: Int, cancelled: () -> Boolean, f: (Int) -> T) = Ordered(count, cancelled, f)

    /** f(i) untuk 0 ≤ i < [count] secara paralel; [onDone] dipanggil di thread pemanggil, berurutan. */
    fun <T> map(count: Int, cancelled: () -> Boolean, onDone: (Int) -> Unit = {}, f: (Int) -> T): List<T> {
        val s = stream(count, cancelled, f)
        val out = ArrayList<T>(count)
        for (i in 0 until count) {
            out += s.next()
            onDone(i)
        }
        return out
    }

    override fun close() {
        pool?.shutdownNow()
    }
}

/**
 * Cek "travel lurus tetap di dalam area" (mis. kontur layer), hasilnya sama dengan PreparedGeometry.covers(garis)
 * tetapi kasus umum dijawab lewat indeks titik & tepi tanpa relate penuh JTS. Indeks dibangun di konstruktor
 * sehingga bisa disiapkan di thread pekerja; pemakaiannya satu thread.
 */
internal class TravelGuard(private val area: Geometry) {
    private val empty = area.isEmpty
    private val locator = IndexedPointInAreaLocator(area).also { if (!empty) it.locate(Coordinate(0.0, 0.0)) }
    private val edges = if (empty) null else FastSegmentSetIntersectionFinder(SegmentStringUtil.extractSegmentStrings(area))
    private val exact by lazy(LazyThreadSafetyMode.NONE) { PreparedGeometryFactory.prepare(area) }

    fun inside(ax: Double, ay: Double, bx: Double, by: Double): Boolean {
        if (empty || edges == null) return false
        val a = Coordinate(ax, ay)
        val b = Coordinate(bx, by)
        val la = locator.locate(a)
        val lb = locator.locate(b)
        if (la == Location.EXTERIOR || lb == Location.EXTERIOR) return false
        val touches = edges.intersects(listOf(BasicSegmentString(arrayOf(a, b), null)))
        if (!touches) return true
        // Ujung di tepi atau garis menyinggung tepi: jawab dengan uji topologi penuh.
        return exact.covers(area.factory.createLineString(arrayOf(a, b)))
    }
}

/**
 * Seberapa banyak garis dinding menggantung di luar layer bawah ([lower]), untuk kecepatan overhang bertingkat.
 * Tingkat 0 = ≤ 10 % lebar garis menggantung (bertumpu), 1 = 10–25 %, 2 = 25–50 %, 3 = 50–75 %, 4 = > 75 %.
 * Garis tengah selebar w menggantung q bila jaraknya ke tepi layer bawah = q·w − w/2, jadi tiap batas tingkat
 * adalah layer bawah yang di-offset; offset dibangun hanya saat dibutuhkan (kebanyakan titik lolos di uji pertama).
 * Satu thread per objek.
 */
internal class OverhangMap(private val geo: Geo, private val lower: Geometry) {
    private val cache = HashMap<Long, Array<AreaLocator?>>()

    fun degree(x: Double, y: Double, width: Double): Int {
        val key = (width * 1000).toLong()
        val locs = cache.getOrPut(key) { arrayOfNulls(LIMITS.size) }
        for (k in LIMITS.indices) {
            val loc = locs[k] ?: AreaLocator(geo.offset(lower, width * (LIMITS[k] - 0.5))).also { locs[k] = it }
            if (loc.covers(x, y)) return k
        }
        return LIMITS.size
    }

    companion object {
        /** Bagian lebar garis yang menggantung di batas atas tingkat 0..3. */
        private val LIMITS = doubleArrayOf(0.10, 0.25, 0.50, 0.75)
        const val MAX_DEGREE = 4
    }
}

/** Uji cepat "titik ada di area" (tepi termasuk); indeks dibangun saat dibuat. */
internal class AreaLocator(area: Geometry) {
    private val empty = area.isEmpty
    private val locator = IndexedPointInAreaLocator(area).also { if (!empty) it.locate(Coordinate(0.0, 0.0)) }

    fun covers(x: Double, y: Double): Boolean = !empty && locator.locate(Coordinate(x, y)) != Location.EXTERIOR
}

/**
 * Bagian mana (indeks [parts]) yang memuat sebuah titik. Titik di luar semua bagian (selisih pembulatan)
 * masuk ke bagian terdekat; -1 hanya bila [parts] kosong. Pemakaiannya satu thread.
 */
internal class PartFinder(private val parts: List<Geometry>) {
    private val boxes = parts.map { it.envelopeInternal }
    private val locators = arrayOfNulls<AreaLocator>(parts.size)
    private val tree = if (parts.size > 8) STRtree().also { t -> boxes.forEachIndexed { k, e -> t.insert(e, k) } } else null

    fun find(x: Double, y: Double): Int {
        if (parts.size <= 1) return parts.size - 1
        val candidates: List<*> = tree?.query(Envelope(x, x, y, y)) ?: parts.indices.toList()
        for (c in candidates) {
            val k = c as Int
            if (!boxes[k].contains(x, y)) continue
            val loc = locators[k] ?: AreaLocator(parts[k]).also { locators[k] = it }
            if (loc.covers(x, y)) return k
        }
        val point = parts[0].factory.createPoint(Coordinate(x, y))
        var best = 0
        var bestD = Double.MAX_VALUE
        for (k in parts.indices) {
            if (boxes[k].distance(point.envelopeInternal) >= bestD) continue
            val d = parts[k].distance(point)
            if (d < bestD) { bestD = d; best = k }
        }
        return best
    }
}
