package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.InfillPattern
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.tan
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry

/**
 * Contoh pola nyata dari [Infill] untuk animasi dan galeri: kotak [SIZE] mm, garis [LINE] mm,
 * layer [LAYER] mm. Karena memakai mesin yang sama dengan slicer, gambar = jalur yang akan dicetak.
 */
object PatternSampler {
    const val SIZE = 36.0
    const val LINE = 0.45
    const val LAYER = 0.2

    /** Jumlah layer contoh terbanyak per periode (periode panjang diambil sampel berjarak). */
    private const val MAX_STEPS = 48

    private val geo = Geo()
    private val square: Geometry = geo.gf.createPolygon(
        arrayOf(Coordinate(0.0, 0.0), Coordinate(SIZE, 0.0), Coordinate(SIZE, SIZE), Coordinate(0.0, SIZE), Coordinate(0.0, 0.0)),
    )

    /** Pola padat (100 %) memakai jalur permukaan; selainnya isian jarang. */
    private fun solid(p: InfillPattern, density: Int) = !p.sparse || density >= 100

    /** Tinggi satu periode pola (mm): setelah itu bentuk layer berulang. */
    fun period(p: InfillPattern, density: Int): Double {
        if (solid(p, density)) return 2 * LAYER
        val s = LINE / (density.coerceIn(2, 100) / 100.0)
        val mm = when (p) {
            InfillPattern.GYROID -> Infill.GYROID_K * s
            InfillPattern.TPMS_D -> Infill.TPMS_D_K * s
            InfillPattern.TPMS_FK -> Infill.TPMS_FK_K * s
            InfillPattern.CUBIC -> 3 * s
            InfillPattern.QUARTER_CUBIC -> 4 * s
            InfillPattern.ADAPTIVE_CUBIC -> 6 * s
            InfillPattern.SUPPORT_CUBIC, InfillPattern.LIGHTNING -> CONE_RADIUS
            InfillPattern.HONEYCOMB_3D -> 2 * Infill.HONEYCOMB_3D_K * s
            InfillPattern.LATERAL_HONEYCOMB -> 2 * Infill.LATERAL_HONEYCOMB_K * s
            InfillPattern.LATERAL_LATTICE -> 2 * s / tan(Infill.LATTICE_ANGLE * PI / 180)
            InfillPattern.CROSS_HATCH -> 8 * s
            InfillPattern.CROSS_ZAG -> Infill.SHIFT_STEPS * LAYER
            else -> 2 * LAYER
        }
        return max(mm, 2 * LAYER)
    }

    /** Jumlah layer contoh dalam satu periode. */
    fun steps(p: InfillPattern, density: Int): Int =
        ceil(period(p, density) / LAYER - 1e-9).toInt().coerceIn(1, MAX_STEPS)

    /** Tinggi layer contoh ke-[k] dalam periode. */
    fun z(p: InfillPattern, density: Int, k: Int): Double {
        val n = steps(p, density)
        val per = period(p, density)
        return LAYER / 2 + per * k.coerceIn(0, n - 1) / n
    }

    /** Jari-jari zona penopang (Support Cubic, Lightning) di bawah "atap" bulat di puncak contoh. */
    private const val CONE_RADIUS = 13.0

    private val cache = object : LinkedHashMap<Triple<InfillPattern, Int, Int>, List<DoubleArray>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<InfillPattern, Int, Int>, List<DoubleArray>>?) = size > 900
    }

    /**
     * Jalur layer contoh ke-[k] (polyline mm dalam kotak 0..[SIZE]). Hasil disimpan sehingga animasi
     * berikutnya cukup membaca ulang.
     */
    fun layer(p: InfillPattern, density: Int, k: Int): List<DoubleArray> {
        val key = Triple(p, density, k)
        synchronized(cache) { cache[key]?.let { return it } }
        val z = z(p, density, k)
        val index = floor(z / LAYER).toInt()
        val lines = if (solid(p, density)) {
            Infill.solid(geo, p, square, if (index % 2 == 0) 45.0 else 135.0, LINE)
        } else {
            Infill.sparse(geo, p, square, index, z, LINE, density / 100.0, zone(p, z))
        }
        synchronized(cache) { cache[key] = lines }
        return lines
    }

    /**
     * Zona contoh untuk pola yang menopang atap: kerucut 45° di bawah atap bulat berjari-jari
     * [CONE_RADIUS] di puncak periode (makin ke bawah makin kecil).
     */
    private fun zone(p: InfillPattern, z: Double): Geometry? {
        if (p != InfillPattern.SUPPORT_CUBIC && p != InfillPattern.LIGHTNING) return null
        // Atap di z = CONE_RADIUS; tiap mm turun, zona mengecil 1 mm (45°).
        val r = z.coerceAtMost(CONE_RADIUS)
        if (r <= 0.3) return geo.empty
        return geo.gf.createPoint(Coordinate(SIZE / 2, SIZE / 2)).buffer(r, 12)
    }

    /** Lintasan permukaan atas dengan pola [p] di kotak contoh (jarak garis = [LINE]). */
    fun surface(p: InfillPattern, angle: Double = 45.0, spacing: Double = LINE): List<DoubleArray> = Infill.solid(geo, p, square, angle, spacing)

    /** Lintasan ironing di atas kotak contoh. */
    fun ironing(p: IroningPattern, spacing: Double, angle: Double = 135.0): List<DoubleArray> =
        Infill.ironing(geo, p, geo.offset(square, -LINE / 2), angle, spacing)
}
