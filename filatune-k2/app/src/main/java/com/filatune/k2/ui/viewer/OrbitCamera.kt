package com.filatune.k2.ui.viewer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Matriks 4×4 kolom-mayor (format OpenGL) tanpa alokasi berulang di jalur gambar. */
object Mat4 {
    fun identity() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }

    /** out = a × b */
    fun mul(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) for (row in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + row] * b[c * 4 + k]
            r[c * 4 + row] = s
        }
        r.copyInto(out)
        return out
    }

    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = (1.0 / tan(fovYDeg * PI / 360.0)).toFloat()
        val m = FloatArray(16)
        m[0] = f / aspect
        m[5] = f
        m[10] = (far + near) / (near - far)
        m[11] = -1f
        m[14] = 2f * far * near / (near - far)
        return m
    }

    fun lookAt(ex: Float, ey: Float, ez: Float, cx: Float, cy: Float, cz: Float, ux: Float, uy: Float, uz: Float): FloatArray {
        var fx = cx - ex; var fy = cy - ey; var fz = cz - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var sx = fy * uz - fz * uy; var sy = fz * ux - fx * uz; var sz = fx * uy - fy * ux
        val sl = sqrt(sx * sx + sy * sy + sz * sz); sx /= sl; sy /= sl; sz /= sl
        val vx = sy * fz - sz * fy; val vy = sz * fx - sx * fz; val vz = sx * fy - sy * fx
        val m = FloatArray(16)
        m[0] = sx; m[4] = sy; m[8] = sz
        m[1] = vx; m[5] = vy; m[9] = vz
        m[2] = -fx; m[6] = -fy; m[10] = -fz
        m[12] = -(sx * ex + sy * ey + sz * ez)
        m[13] = -(vx * ex + vy * ey + vz * ez)
        m[14] = fx * ex + fy * ey + fz * ez
        m[15] = 1f
        return m
    }

    fun translation(x: Float, y: Float, z: Float) = identity().also { it[12] = x; it[13] = y; it[14] = z }

    fun scaling(s: Float) = identity().also { it[0] = s; it[5] = s; it[10] = s }

    fun rotationZ(deg: Float): FloatArray {
        val a = deg * PI / 180
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        return identity().also { it[0] = c; it[1] = s; it[4] = -s; it[5] = c }
    }

    /** Transformasi titik (x,y,z,1); hasil (x,y,z,w) ditulis ke [out]. */
    fun transform(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12]
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14]
        out[3] = m[3] * x + m[7] * y + m[11] * z + m[15]
    }
}

/**
 * Kamera orbit di sekitar [tx],[ty],[tz] (Z ke atas seperti printer).
 * Azimut berputar bebas 360°, elevasi -85°..89° (bisa melihat dari bawah plat).
 */
data class OrbitCamera(
    val azimuth: Float = -60f,
    val elevation: Float = 28f,
    val distance: Float = 120f,
    val tx: Float = 150f,
    val ty: Float = 150f,
    val tz: Float = 10f,
    val fovY: Float = 38f,
) {
    fun orbit(dxPx: Float, dyPx: Float, viewportPx: Float): OrbitCamera {
        val k = 360f / max(viewportPx, 1f)
        var az = (azimuth - dxPx * k) % 360f
        if (az < 0) az += 360f
        return copy(azimuth = az, elevation = (elevation + dyPx * k * 0.6f).coerceIn(-85f, 89f))
    }

    fun zoom(factor: Float, minDist: Float = 5f, maxDist: Float = 1200f) =
        copy(distance = (distance / factor).coerceIn(minDist, maxDist))

    /** Geser target sejajar layar; [dxPx],[dyPx] dalam piksel, [viewportH] tinggi viewport. */
    fun pan(dxPx: Float, dyPx: Float, viewportH: Float): OrbitCamera {
        val worldPerPx = (2 * distance * tan(fovY * PI / 360).toFloat()) / max(viewportH, 1f)
        val (rx, ry, rz) = right()
        val (ux, uy, uz) = up()
        val mx = -dxPx * worldPerPx; val my = dyPx * worldPerPx
        return copy(tx = tx + rx * mx + ux * my, ty = ty + ry * mx + uy * my, tz = tz + rz * mx + uz * my)
    }

    fun eye(): FloatArray {
        val a = azimuth * PI / 180; val e = elevation * PI / 180
        return floatArrayOf(
            (tx + distance * cos(e) * cos(a)).toFloat(),
            (ty + distance * cos(e) * sin(a)).toFloat(),
            (tz + distance * sin(e)).toFloat(),
        )
    }

    private fun right(): Triple<Float, Float, Float> {
        val a = azimuth * PI / 180
        return Triple((-sin(a)).toFloat(), cos(a).toFloat(), 0f)
    }

    private fun up(): Triple<Float, Float, Float> {
        val a = azimuth * PI / 180; val e = elevation * PI / 180
        return Triple((-sin(e) * cos(a)).toFloat(), (-sin(e) * sin(a)).toFloat(), cos(e).toFloat())
    }

    fun view(): FloatArray {
        val e = eye()
        return Mat4.lookAt(e[0], e[1], e[2], tx, ty, tz, 0f, 0f, 1f)
    }

    fun projection(aspect: Float): FloatArray {
        val near = max(distance * 0.01f, 0.5f)
        return Mat4.perspective(fovY, aspect, near, distance * 4f + 600f)
    }

    fun viewProjection(aspect: Float): FloatArray = Mat4.mul(projection(aspect), view())

    companion object {
        /** Bingkai kotak [minX..maxZ] dengan sudut pandang isometrik. */
        fun framing(
            minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float,
            azimuth: Float = -60f, elevation: Float = 28f, aspect: Float = 1.4f,
        ): OrbitCamera {
            val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2; val cz = (minZ + maxZ) / 2
            val dx = maxX - minX; val dy = maxY - minY; val dz = maxZ - minZ
            val r = max(sqrt(dx * dx + dy * dy + dz * dz) / 2, 8f)
            val fov = 38f
            // Layar potret: sudut pandang horizontal lebih sempit, jadi itu yang membatasi.
            val halfY = fov * PI / 360
            val halfX = kotlin.math.atan(tan(halfY) * aspect.coerceAtLeast(0.1f))
            val dist = r / sin(kotlin.math.min(halfX, halfY)).toFloat() * 1.06f
            return OrbitCamera(azimuth, elevation, dist, cx, cy, cz, fov)
        }
    }
}

/** Sudut pandang cepat. */
enum class ViewPreset(val label: String, val azimuth: Float, val elevation: Float) {
    ISO("Iso", -60f, 28f),
    FRONT("Depan", -90f, 4f),
    SIDE("Samping", 0f, 4f),
    TOP("Atas", -90f, 89f),
    BOTTOM("Bawah", -90f, -60f),
}
