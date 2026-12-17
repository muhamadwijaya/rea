package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.K2Pro
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Letak model di plat: geser dari tengah plat ([offsetX] kanan +, [offsetY] belakang +, mm) dan jumlah salinan
 * ([copies]) yang disusun dalam kisi berjarak [GAP] mm, untuk mencetak banyak model sekaligus.
 */
data class PlateLayout(val offsetX: Double = 0.0, val offsetY: Double = 0.0, val copies: Int = 1) {
    val isDefault get() = offsetX == 0.0 && offsetY == 0.0 && copies == 1

    /** Kolom & baris kisi untuk model berukuran [sx] × [sy] mm. */
    fun grid(sx: Double, sy: Double): Pair<Int, Int> {
        val n = copies.coerceAtLeast(1)
        val maxCols = max(1, floor((USABLE_X + GAP) / (sx + GAP)).toInt())
        // Mendekati persegi agar salinan tidak memanjang ke satu sisi.
        val cols = min(maxCols, max(1, ceil(sqrt(n * (sy + GAP) / (sx + GAP))).toInt())).coerceAtMost(n)
        return cols to ceil(n / cols.toDouble()).toInt()
    }

    /** Ukuran kelompok salinan (mm). */
    fun groupSize(sx: Double, sy: Double): Pair<Double, Double> {
        val (cols, rows) = grid(sx, sy)
        return cols * sx + (cols - 1) * GAP to rows * sy + (rows - 1) * GAP
    }

    /** Salinan dibatasi muatan plat dan geseran dibatasi agar seluruh kelompok tetap di dalam plat. */
    fun clamped(sx: Double, sy: Double): PlateLayout {
        val n = copies.coerceIn(1, maxCopies(sx, sy))
        val (gw, gh) = copy(copies = n).groupSize(sx, sy)
        val rx = max(0.0, (USABLE_X - gw) / 2)
        val ry = max(0.0, (USABLE_Y - gh) / 2)
        return PlateLayout(offsetX.coerceIn(-rx, rx), offsetY.coerceIn(-ry, ry), n)
    }

    /** Pusat XY setiap salinan di plat, baris demi baris dari depan-kiri. */
    fun centers(sx: Double, sy: Double): List<DoubleArray> {
        val (cols, rows) = grid(sx, sy)
        val n = copies.coerceAtLeast(1)
        val cx = K2Pro.BUILD_X / 2.0 + offsetX
        val cy = K2Pro.BUILD_Y / 2.0 + offsetY
        return List(n) { i ->
            val r = i / cols
            // Baris terakhir yang tidak penuh ikut dipusatkan.
            val inRow = if (r == rows - 1) n - r * cols else cols
            val c = i % cols
            doubleArrayOf(cx + (c - (inRow - 1) / 2.0) * (sx + GAP), cy + (r - (rows - 1) / 2.0) * (sy + GAP))
        }
    }

    /** Semua salinan diputar [o], diskalakan, diletakkan di plat dan digabung menjadi satu mesh untuk slicing. */
    fun build(mesh: Mesh, scalePercent: Double, o: Orientation): Mesh {
        val b = mesh.orientedBounds(o)
        val s = scalePercent / 100.0
        val centers = centers(b.sizeX * s, b.sizeY * s)
        if (centers.size == 1) return mesh.placed(scalePercent, o, centers[0][0], centers[0][1])
        val first = mesh.placed(scalePercent, o, centers[0][0], centers[0][1])
        val out = FloatArray(first.tris.size * centers.size)
        for ((i, c) in centers.withIndex()) {
            val dx = (c[0] - centers[0][0]).toFloat(); val dy = (c[1] - centers[0][1]).toFloat()
            val base = i * first.tris.size
            var k = 0
            while (k < first.tris.size) {
                out[base + k] = first.tris[k] + dx
                out[base + k + 1] = first.tris[k + 1] + dy
                out[base + k + 2] = first.tris[k + 2]
                k += 3
            }
        }
        val colors = mesh.colors?.let { c ->
            val ids = ByteArray(c.ids.size * centers.size)
            for (i in centers.indices) System.arraycopy(c.ids, 0, ids, i * c.ids.size, c.ids.size)
            MeshColors(ids, c.palette)
        }
        return Mesh(mesh.name, out, colors)
    }

    companion object {
        /** Jarak antar salinan (mm): cukup untuk brim tipis dan nozzle lewat. */
        const val GAP = 6.0
        const val MAX_COPIES = 50
        /** Area plat yang dipakai (tepi 1 mm seperti batas slicer). */
        val USABLE_X = K2Pro.BUILD_X - 4.0
        val USABLE_Y = K2Pro.BUILD_Y - 4.0

        /** Salinan terbanyak yang muat di plat untuk model [sx] × [sy] mm. */
        fun maxCopies(sx: Double, sy: Double): Int {
            val cols = max(1, floor((USABLE_X + GAP) / (sx + GAP)).toInt())
            val rows = max(1, floor((USABLE_Y + GAP) / (sy + GAP)).toInt())
            return (cols * rows).coerceIn(1, MAX_COPIES)
        }

        /**
         * Gabung model lain [other] (sudah di koordinat plat, Z min 0) ke samping kanan [base] dengan jarak [GAP];
         * bila tidak muat di kanan, diletakkan di belakang. Warna kedua model dipertahankan dalam satu palet.
         */
        fun combine(base: Mesh, other: Mesh, name: String): Mesh {
            val a = base.bounds; val o = other.bounds
            val right = a.maxX + GAP + o.sizeX <= a.minX + USABLE_X
            val dx = if (right) a.maxX + GAP - o.minX else a.minX - o.minX
            val dy = if (right) (a.minY + a.maxY) / 2 - (o.minY + o.maxY) / 2 else a.maxY + GAP - o.minY
            val dz = a.minZ - o.minZ
            val tris = FloatArray(base.tris.size + other.tris.size)
            System.arraycopy(base.tris, 0, tris, 0, base.tris.size)
            var k = 0
            while (k < other.tris.size) {
                tris[base.tris.size + k] = (other.tris[k] + dx).toFloat()
                tris[base.tris.size + k + 1] = (other.tris[k + 1] + dy).toFloat()
                tris[base.tris.size + k + 2] = (other.tris[k + 2] + dz).toFloat()
                k += 3
            }
            return Mesh(name, tris, MeshColorMerge.merge(base, other))
        }
    }
}

/** Warna dua mesh digabung: model satu warna diberi warnanya sendiri agar tetap bisa dipetakan ke slot CFS. */
internal object MeshColorMerge {
    private val PLAIN = ModelColor(MeshColors.DEFAULTS[0], "Model 1")

    fun merge(a: Mesh, b: Mesh): MeshColors? {
        if (a.colors == null && b.colors == null) return null
        val pa = a.colors?.palette ?: listOf(PLAIN)
        val pb = b.colors?.palette ?: listOf(ModelColor(MeshColors.DEFAULTS[1], "Model 2"))
        val palette = ArrayList(pa)
        val remap = IntArray(pb.size) { i ->
            val same = palette.indexOfFirst { it.argb == pb[i].argb }
            if (same >= 0) same else { palette += pb[i]; palette.size - 1 }
        }
        if (palette.size > MeshColors.MAX_COLORS) return null
        val ids = ByteArray(a.triangleCount + b.triangleCount)
        a.colors?.ids?.copyInto(ids)
        for (t in 0 until b.triangleCount) ids[a.triangleCount + t] = remap[b.colors?.id(t) ?: 0].toByte()
        return if (palette.size < 2) null else MeshColors(ids, palette)
    }
}
