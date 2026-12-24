package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.slicer.Bounds
import com.filatune.k2.backend.slicer.Orientation

/**
 * Penempatan mesh di viewer, dihitung persis seperti [com.filatune.k2.backend.slicer.Mesh.placed]:
 * putar, skala, pusatkan di plat, lalu turunkan sampai titik terendah menyentuh plat.
 *
 * Koordinat lokal [MeshGeometry] (keluaran dequant) = mesh asli digeser sehingga pusat XY kotak
 * pembatas di 0 dan Z minimum di 0.
 */
class MeshPlacement(
    /** 4×4 kolom-mayor: lokal → dunia (mm). */
    val transform: FloatArray,
    /** 3×3 kolom-mayor untuk normal (putaran saja). */
    val normal: FloatArray,
) {
    companion object {
        val DEFAULT = of(null, null, Orientation.NONE, 1.0)

        /**
         * [original] = kotak pembatas mesh asli, [oriented] = kotak pembatas setelah diputar [o]
         * (lihat `Mesh.orientedBounds`), [scale] 1 = 100 %.
         */
        fun of(
            original: Bounds?,
            oriented: Bounds?,
            o: Orientation,
            scale: Double,
            centerX: Double = K2Pro.BUILD_X / 2.0,
            centerY: Double = K2Pro.BUILD_Y / 2.0,
        ): MeshPlacement {
            val r = o.matrix
            // Offset pusat kotak terputar relatif terhadap titik asal lokal.
            var ox = 0.0; var oy = 0.0; var oz = 0.0
            if (original != null && oriented != null) {
                val c0x = (original.minX + original.maxX) / 2
                val c0y = (original.minY + original.maxY) / 2
                val c0z = original.minZ
                val rcx = r[0] * c0x + r[1] * c0y + r[2] * c0z
                val rcy = r[3] * c0x + r[4] * c0y + r[5] * c0z
                val rcz = r[6] * c0x + r[7] * c0y + r[8] * c0z
                ox = (oriented.minX + oriented.maxX) / 2 - rcx
                oy = (oriented.minY + oriented.maxY) / 2 - rcy
                oz = oriented.minZ - rcz
            }
            val s = scale
            val m = FloatArray(16)
            // Kolom j = s · R[:, j]
            for (j in 0..2) for (i in 0..2) m[j * 4 + i] = (s * r[i * 3 + j]).toFloat()
            m[12] = (centerX - s * ox).toFloat()
            m[13] = (centerY - s * oy).toFloat()
            m[14] = (-s * oz).toFloat()
            m[15] = 1f
            val n = FloatArray(9)
            for (j in 0..2) for (i in 0..2) n[j * 3 + i] = r[i * 3 + j].toFloat()
            return MeshPlacement(m, n)
        }
    }
}
