package com.filatune.k2.ui.viewer

import com.filatune.k2.backend.slicer.Bounds
import kotlin.math.PI
import kotlin.math.tan

/** Ketukan di layar → sinar 3D, untuk memilih bagian model (mode cat). */
object Picking {
    /** Sinar dunia (mm plat) dari ketukan di ([x], [y]) piksel pada viewer [w] × [h]: (titik awal, arah). */
    fun ray(camera: OrbitCamera, x: Float, y: Float, w: Int, h: Int): Pair<DoubleArray, DoubleArray> {
        val v = camera.view()
        val eye = camera.eye()
        val nx = 2.0 * x / w.coerceAtLeast(1) - 1
        val ny = 1 - 2.0 * y / h.coerceAtLeast(1)
        val t = tan(camera.fovY * PI / 360)
        val aspect = w.toDouble() / h.coerceAtLeast(1)
        // Baris matriks view: kanan, atas, dan -depan.
        val dir = DoubleArray(3) { i -> -v[i * 4 + 2] + nx * t * aspect * v[i * 4] + ny * t * v[i * 4 + 1] }
        return DoubleArray(3) { eye[it].toDouble() } to dir
    }

    /**
     * Sinar dunia → koordinat mesh asli untuk penempatan [p] (putar + skala seragam + geser). [p] memetakan koordinat
     * lokal viewer (mesh digeser: tengah XY & Z terendah di titik asal), jadi titik asal lokal itu ([bounds]) ditambahkan.
     */
    fun toMesh(p: MeshPlacement, bounds: Bounds, origin: DoubleArray, dir: DoubleArray): Pair<DoubleArray, DoubleArray> {
        val m = p.transform
        val s2 = (m[0] * m[0] + m[1] * m[1] + m[2] * m[2]).toDouble().coerceAtLeast(1e-18)
        val ox = origin[0] - m[12]; val oy = origin[1] - m[13]; val oz = origin[2] - m[14]
        val c0 = doubleArrayOf((bounds.minX + bounds.maxX) / 2, (bounds.minY + bounds.maxY) / 2, bounds.minZ)
        val o = DoubleArray(3) { j -> (m[j * 4] * ox + m[j * 4 + 1] * oy + m[j * 4 + 2] * oz) / s2 + c0[j] }
        val d = DoubleArray(3) { j -> (m[j * 4] * dir[0] + m[j * 4 + 1] * dir[1] + m[j * 4 + 2] * dir[2]) / s2 }
        return o to d
    }
}
