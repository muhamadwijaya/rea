package com.filatune.k2.ui.visual

import androidx.compose.ui.geometry.Offset
import com.filatune.k2.backend.model.InfillPattern
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Menghasilkan jalur infill (polyline) di kotak satuan [0,1]² untuk satu irisan layer.
 * Kotak mewakili ±36 mm sehingga garis 0.45 mm ≈ [LINE]; jarak garis mengikuti kepadatan seperti di slicer.
 * [z] ∈ [0,1) adalah posisi layer dalam satu periode pola 3D (Cubic, Gyroid, dsb.).
 */
internal object InfillGeometry {
    const val LINE = 0.0125f

    /** Pola yang bentuknya berubah setiap layer; digambar penuh sambil z bergerak. */
    fun morphs(p: InfillPattern) = p in setOf(
        InfillPattern.CUBIC, InfillPattern.ADAPTIVE_CUBIC, InfillPattern.SUPPORT_CUBIC,
        InfillPattern.GYROID, InfillPattern.CROSS_HATCH, InfillPattern.HONEYCOMB_3D,
    )

    private val cache = HashMap<Triple<InfillPattern, Int, Float>, List<List<Offset>>>()

    fun paths(p: InfillPattern, density: Int, z: Float): List<List<Offset>> {
        if (morphs(p)) return build(p, density, z)
        val key = Triple(p, density, if (z < 0.5f) 0f else 0.5f)
        cache[key]?.let { return it }
        if (cache.size > 48) cache.clear()
        return build(p, density, key.third).also { cache[key] = it }
    }

    private fun build(p: InfillPattern, density: Int, z: Float): List<List<Offset>> {
        val d = (density / 100f).coerceIn(0.05f, 1f)
        val s = LINE / d
        val alt = if (z < 0.5f) 45f else 135f
        return when (p) {
            InfillPattern.RECTILINEAR -> zigzag(parallel(alt, s))
            InfillPattern.ALIGNED_RECTILINEAR -> zigzag(parallel(45f, s))
            InfillPattern.LINE -> parallel(alt, s).map { shrink(it, 0.12f) }
            InfillPattern.MONOTONIC -> parallel(45f, s)
            InfillPattern.MONOTONIC_LINE -> zigzag(parallel(45f, s))
            InfillPattern.GRID -> parallel(45f, 2 * s) + parallel(135f, 2 * s)
            InfillPattern.TRIANGLES -> listOf(0f, 60f, 120f).flatMap { parallel(it, 3 * s) }
            InfillPattern.TRI_HEXAGON -> parallel(0f, 3 * s) + parallel(60f, 3 * s) + parallel(120f, 3 * s, 1.5f * s)
            InfillPattern.CUBIC -> cubic(3 * s, z)
            InfillPattern.ADAPTIVE_CUBIC -> {
                fun center(o: Offset) = abs(o.x - 0.5f) < 0.27f && abs(o.y - 0.5f) < 0.27f
                mask(cubic(1.6f * s, z)) { !center(it) } + mask(cubic(5 * s, z)) { center(it) }
            }
            InfillPattern.SUPPORT_CUBIC -> {
                fun under(o: Offset) = (o - Offset(0.5f, 0.5f)).getDistance() < 0.3f
                mask(cubic(1.6f * s, z)) { under(it) } + mask(cubic(6 * s, z)) { !under(it) }
            }
            InfillPattern.GYROID -> gyroid(s, z)
            InfillPattern.HONEYCOMB -> hexagons(s * 1.6f, pointy = true)
            InfillPattern.HONEYCOMB_3D -> hexagons(s * 1.8f, pointy = z < 0.5f)
            InfillPattern.CROSS_HATCH -> crossHatch(2 * s, z)
            InfillPattern.CONCENTRIC -> concentric(s)
            InfillPattern.LIGHTNING -> lightning(d)
            InfillPattern.HILBERT -> hilbert(s)
            InfillPattern.ARCHIMEDEAN -> mask(listOf(spiral(s, star = false))) { inside(it) }
            InfillPattern.OCTAGRAM -> mask(listOf(spiral(s * 1.4f, star = true))) { inside(it) }
        }
    }

    private fun inside(o: Offset) = o.x in 0f..1f && o.y in 0f..1f

    /** Garis sejajar bersudut [angleDeg] dengan jarak [spacing], dipotong ke kotak satuan. */
    private fun parallel(angleDeg: Float, spacing: Float, offset: Float = 0f): List<List<Offset>> {
        val a = angleDeg * PI.toFloat() / 180f
        val dir = Offset(cos(a), sin(a))
        val normal = Offset(-dir.y, dir.x)
        val out = ArrayList<List<Offset>>()
        val reach = 0.72f
        var k = floor((-reach - offset) / spacing)
        while (k * spacing + offset <= reach) {
            clip(Offset(0.5f, 0.5f) + normal * (k * spacing + offset), dir)?.let { out += it }
            k += 1f
        }
        return out
    }

    /** Memotong garis p + t·d ke kotak satuan (Liang–Barsky). */
    private fun clip(p: Offset, d: Offset): List<Offset>? {
        var t0 = -10f
        var t1 = 10f
        fun edge(pp: Float, dd: Float): Boolean {
            if (abs(dd) < 1e-6f) return pp in 0f..1f
            val ta = -pp / dd
            val tb = (1f - pp) / dd
            t0 = max(t0, min(ta, tb))
            t1 = min(t1, max(ta, tb))
            return t0 <= t1
        }
        if (!edge(p.x, d.x) || !edge(p.y, d.y) || t1 - t0 < 1e-3f) return null
        return listOf(p + d * t0, p + d * t1)
    }

    private fun zigzag(lines: List<List<Offset>>): List<List<Offset>> {
        if (lines.isEmpty()) return lines
        val pts = ArrayList<Offset>()
        lines.forEachIndexed { i, l -> pts += if (i % 2 == 0) l else l.reversed() }
        return listOf(pts)
    }

    private fun shrink(l: List<Offset>, by: Float): List<Offset> {
        val a = l.first()
        val b = l.last()
        val len = (b - a).getDistance()
        if (len < 4 * by * LINE * 10) return l
        val dir = (b - a) / len
        val cut = min(by * len, 0.03f)
        return listOf(a + dir * cut, b - dir * cut)
    }

    private fun cubic(spacing: Float, z: Float) =
        parallel(0f, spacing, z * spacing) + parallel(60f, spacing, -z * spacing) + parallel(120f, spacing, 0f)

    /** Irisan permukaan gyroid sin x cos y + sin y cos z + sin z cos x = 0 dengan marching squares. */
    private fun gyroid(spacing: Float, z: Float): List<List<Offset>> {
        val g = 72
        val period = max(spacing * 3f, 4.5f / g)
        val k = (2 * PI / period).toFloat()
        val zz = (2 * PI * z).toFloat()
        val sz = sin(zz)
        val cz = cos(zz)
        val f = Array(g + 1) { i ->
            FloatArray(g + 1) { j ->
                val x = i.toFloat() / g * k
                val y = j.toFloat() / g * k
                sin(x) * cos(y) + sin(y) * cz + sz * cos(x)
            }
        }
        val out = ArrayList<List<Offset>>()
        val c = 1f / g
        for (i in 0 until g) for (j in 0 until g) {
            val a = f[i][j]
            val b = f[i + 1][j]
            val cc = f[i + 1][j + 1]
            val d = f[i][j + 1]
            var idx = 0
            if (a > 0) idx = idx or 1
            if (b > 0) idx = idx or 2
            if (cc > 0) idx = idx or 4
            if (d > 0) idx = idx or 8
            if (idx == 0 || idx == 15) continue
            val x0 = i * c
            val y0 = j * c
            val bottom by lazy { Offset(x0 + c * a / (a - b), y0) }
            val right by lazy { Offset(x0 + c, y0 + c * b / (b - cc)) }
            val top by lazy { Offset(x0 + c * d / (d - cc), y0 + c) }
            val left by lazy { Offset(x0, y0 + c * a / (a - d)) }
            when (idx) {
                1, 14 -> out += listOf(left, bottom)
                2, 13 -> out += listOf(bottom, right)
                3, 12 -> out += listOf(left, right)
                4, 11 -> out += listOf(right, top)
                6, 9 -> out += listOf(bottom, top)
                7, 8 -> out += listOf(left, top)
                5 -> { out += listOf(left, top); out += listOf(bottom, right) }
                10 -> { out += listOf(left, bottom); out += listOf(right, top) }
            }
        }
        return out
    }

    private fun hexagons(side: Float, pointy: Boolean): List<List<Offset>> {
        val r = max(side, 0.025f)
        val w = sqrt(3f) * r
        val h = 1.5f * r
        val out = ArrayList<List<Offset>>()
        val rows = ceil(1f / h).toInt() + 1
        val cols = ceil(1f / w).toInt() + 1
        for (j in -1..rows) for (i in -1..cols) {
            val cx = w * (i + if (j % 2 == 0) 0f else 0.5f)
            val cy = h * j
            val start = if (pointy) 30f else 0f
            out += (0..6).map { k ->
                val a = (start + 60f * k) * PI.toFloat() / 180f
                val p = Offset(cx + r * cos(a), cy + r * sin(a))
                if (pointy) p else Offset(p.y, p.x)
            }
        }
        return out
    }

    private fun crossHatch(spacing: Float, z: Float): List<List<Offset>> {
        val horizontal = z < 0.5f
        val amp = spacing / 2f * if (horizontal) z / 0.5f else 1f - (z - 0.5f) / 0.5f
        val out = ArrayList<List<Offset>>()
        val n = ceil(1f / spacing).toInt()
        for (k in 0..n) {
            val c = k * spacing
            val sign = if (k % 2 == 0) 1f else -1f
            val pts = ArrayList<Offset>()
            var x = 0f
            var i = 0
            while (x <= 1f + spacing) {
                val y = c + sign * amp * if (i % 2 == 0) 1f else -1f
                pts += if (horizontal) Offset(x, y) else Offset(y, x)
                x += spacing
                i++
            }
            out += pts
        }
        return out
    }

    private fun concentric(spacing: Float): List<List<Offset>> {
        val out = ArrayList<List<Offset>>()
        var inset = spacing / 2
        while (inset < 0.5f) {
            val a = inset
            val b = 1f - inset
            out += listOf(Offset(a, a), Offset(b, a), Offset(b, b), Offset(a, b), Offset(a, a + spacing))
            inset += spacing
        }
        return out
    }

    /** Pohon "petir": titik acak tetap dihubungkan ke titik terdekat yang sudah tersambung. */
    private fun lightning(d: Float): List<List<Offset>> {
        var seed = 7L
        fun rnd(): Float {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            return ((seed ushr 33) % 10_000L).toFloat() / 10_000f
        }
        val n = (8 + 40 * d).toInt()
        val pts = List(n) { Offset(0.04f + 0.92f * rnd(), 0.04f + 0.92f * rnd()) }
            .sortedBy { (it - Offset(0.5f, 0.5f)).getDistance() }
        val connected = arrayListOf(Offset(0.5f, 0.5f))
        val out = ArrayList<List<Offset>>()
        for (p in pts) {
            val q = connected.minBy { (it - p).getDistance() }
            out += listOf(q, p)
            connected += p
        }
        return out
    }

    private fun hilbert(spacing: Float): List<List<Offset>> {
        var n = 2
        while (n < 64 && 1f / n > spacing * 1.5f) n *= 2
        return listOf((0 until n * n).map { i ->
            val (x, y) = d2xy(n, i)
            Offset((x + 0.5f) / n, (y + 0.5f) / n)
        })
    }

    private fun d2xy(n: Int, d: Int): Pair<Int, Int> {
        var t = d
        var x = 0
        var y = 0
        var s = 1
        while (s < n) {
            val rx = 1 and (t / 2)
            val ry = 1 and (t xor rx)
            if (ry == 0) {
                if (rx == 1) {
                    x = s - 1 - x
                    y = s - 1 - y
                }
                val tmp = x
                x = y
                y = tmp
            }
            x += s * rx
            y += s * ry
            t /= 4
            s *= 2
        }
        return x to y
    }

    private fun spiral(spacing: Float, star: Boolean): List<Offset> {
        val pts = ArrayList<Offset>()
        val turns = 0.75f / spacing
        if (star) {
            val steps = (turns * 16).toInt()
            for (i in 0..steps) {
                val theta = i * PI.toFloat() / 8f
                val r = spacing * theta / (2 * PI.toFloat()) * if (i % 2 == 0) 1f else 0.72f
                pts += Offset(0.5f + r * cos(theta), 0.5f + r * sin(theta))
            }
        } else {
            var theta = 0f
            val max = turns * 2 * PI.toFloat()
            while (theta < max) {
                val r = spacing * theta / (2 * PI.toFloat())
                pts += Offset(0.5f + r * cos(theta), 0.5f + r * sin(theta))
                theta += 0.012f / max(r, 0.012f)
            }
        }
        return pts
    }

    /** Memotong polyline menjadi bagian-bagian yang titiknya memenuhi [keep]. */
    private fun mask(lines: List<List<Offset>>, keep: (Offset) -> Boolean): List<List<Offset>> {
        val out = ArrayList<List<Offset>>()
        for (line in lines) {
            var run = ArrayList<Offset>()
            for (i in 0 until line.size - 1) {
                val a = line[i]
                val b = line[i + 1]
                val steps = max(1, ((b - a).getDistance() / 0.01f).toInt())
                for (k in 0..steps) {
                    if (k == 0 && i > 0) continue
                    val p = a + (b - a) * (k / steps.toFloat())
                    if (keep(p)) {
                        run.add(p)
                    } else {
                        if (run.size > 1) out += run
                        run = ArrayList()
                    }
                }
            }
            if (run.size > 1) out += run
        }
        return out
    }
}
