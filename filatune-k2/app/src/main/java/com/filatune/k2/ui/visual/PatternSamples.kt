package com.filatune.k2.ui.visual

import androidx.compose.ui.geometry.Offset
import com.filatune.k2.backend.model.InfillPattern
import com.filatune.k2.backend.slicer.PatternSampler
import kotlin.math.floor

/**
 * Jalur pola untuk ilustrasi, diambil dari [PatternSampler] (mesin slicer yang sama) dan
 * dinormalkan ke kotak satuan [0,1]². Lebar garis 0.45 mm = [LINE].
 */
internal object PatternSamples {
    val LINE = (PatternSampler.LINE / PatternSampler.SIZE).toFloat()

    /** Pola yang bentuknya berubah setiap layer; digambar penuh sambil z bergerak. */
    fun morphs(p: InfillPattern) = p.threeD

    private val cache = object : LinkedHashMap<Triple<InfillPattern, Int, Int>, List<List<Offset>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<InfillPattern, Int, Int>, List<List<Offset>>>?) = size > 600
    }

    /** Layer di posisi [t] ∈ [0,1) dalam satu periode pola. */
    fun paths(p: InfillPattern, density: Int, t: Float): List<List<Offset>> {
        val n = PatternSampler.steps(p, density)
        val k = floor(t.coerceIn(0f, 0.9999f) * n).toInt().coerceIn(0, n - 1)
        return layer(p, density, k)
    }

    /**
     * Layer di posisi [t] tanpa menunggu perhitungan: bila layer itu belum ada di cache, pakai layer
     * terdekat yang sudah ada (hanya layer pertama yang dihitung langsung). Dipakai di fase gambar.
     */
    fun pathsCached(p: InfillPattern, density: Int, t: Float): List<List<Offset>> {
        val n = PatternSampler.steps(p, density)
        val k = floor(t.coerceIn(0f, 0.9999f) * n).toInt().coerceIn(0, n - 1)
        synchronized(cache) {
            for (d in 0 until n) {
                cache[Triple(p, density, (k - d + n) % n)]?.let { return it }
            }
        }
        return layer(p, density, 0)
    }

    /** Hitung semua layer contoh satu periode (thread latar) agar animasi tidak pernah menunggu. */
    fun warm(p: InfillPattern, density: Int) {
        for (k in 0 until PatternSampler.steps(p, density)) layer(p, density, k)
    }

    fun layer(p: InfillPattern, density: Int, k: Int): List<List<Offset>> {
        val key = Triple(p, density, k)
        synchronized(cache) { cache[key]?.let { return it } }
        val lines = unit(PatternSampler.layer(p, density, k))
        synchronized(cache) { cache[key] = lines }
        return lines
    }

    fun unit(lines: List<DoubleArray>): List<List<Offset>> {
        val s = PatternSampler.SIZE.toFloat()
        return lines.map { xy -> List(xy.size / 2) { Offset(xy[2 * it].toFloat() / s, 1f - xy[2 * it + 1].toFloat() / s) } }
    }
}
