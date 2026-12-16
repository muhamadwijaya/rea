package com.filatune.k2.backend.slicer

import java.util.ArrayDeque
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.coroutines.cancellation.CancellationException
import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.Location
import org.locationtech.jts.geom.prep.PreparedGeometryFactory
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

/** Uji cepat "titik ada di area" (tepi termasuk); indeks dibangun saat dibuat. */
internal class AreaLocator(area: Geometry) {
    private val empty = area.isEmpty
    private val locator = IndexedPointInAreaLocator(area).also { if (!empty) it.locate(Coordinate(0.0, 0.0)) }

    fun covers(x: Double, y: Double): Boolean = !empty && locator.locate(Coordinate(x, y)) != Location.EXTERIOR
}
