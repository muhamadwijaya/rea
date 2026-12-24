package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.InfillPattern
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.LineString

/**
 * Satu-satunya penerjemah pola isian menjadi jalur: dipakai slicer saat membuat G-code dan oleh
 * animasi pola di aplikasi, sehingga gambar pola sama dengan hasil slice.
 *
 * Semua fungsi mengembalikan polyline terbuka (xy mm). Jarak dasar `s = w / density`: satu keluarga
 * garis berjarak s memberi kepadatan tepat `density`; pola multi-arah memperlebar jaraknya.
 */
internal object Infill {

    /** Pola yang kepadatannya mengikuti zona "di bawah permukaan atas" (lihat [Zones]). */
    fun usesZone(p: InfillPattern) =
        p == InfillPattern.ADAPTIVE_CUBIC || p == InfillPattern.SUPPORT_CUBIC || p == InfillPattern.LIGHTNING

    /** Pola yang urutan garisnya bagian dari pola (tidak boleh diurut ulang). */
    private fun ordered(p: InfillPattern) = p == InfillPattern.MONOTONIC || p == InfillPattern.MONOTONIC_LINE || p == InfillPattern.ZIG_ZAG

    /** Periode pola implisit per (lebar garis / kepadatan), dikalibrasi agar panjang garis ≈ kepadatan. */
    const val GYROID_K = 2.43
    const val TPMS_D_K = 3.05
    const val TPMS_FK_K = 4.3
    /** Jarak gelombang 3D Honeycomb & Lateral Honeycomb per s (dikalibrasi ke kepadatan). */
    const val HONEYCOMB_3D_K = 1.47
    const val LATERAL_HONEYCOMB_K = 0.82

    /** Ironing: ujung baris yang berjarak ≤ ini (mm, menyusur tepi di dalam area) disambung tanpa travel. */
    const val IRON_JOIN = 0.8

    /** Geser Cross Zag per layer: 1/4 jarak garis, berulang tiap 4 layer. */
    const val SHIFT_STEPS = 4

    /**
     * Isian jarang untuk [region] di layer [layer] (tinggi [z] mm). [zone] = area di bawah permukaan
     * atas yang perlu ditopang (Adaptive/Support Cubic, Lightning); null = tidak ada.
     */
    fun sparse(
        geo: Geo, p: InfillPattern, region: Geometry, layer: Int, z: Double, w: Double, density: Double,
        zone: Geometry? = null, start: DoubleArray? = null,
    ): List<DoubleArray> = sparseLines(geo, p, region, layer, z, w, density, zone).let { if (ordersSparse(p)) Fill.orderPolylines(it, start) else it }

    /** Pola jarang yang urutannya bebas diurutkan dari posisi nozzle (bukan Monotonic/Zig-zag). */
    fun ordersSparse(p: InfillPattern) = !ordered(p)

    /** Garis isian jarang sebelum diurutkan (tidak bergantung posisi nozzle, aman dihitung paralel). */
    fun sparseLines(
        geo: Geo, p: InfillPattern, region: Geometry, layer: Int, z: Double, w: Double, density: Double,
        zone: Geometry? = null,
    ): List<DoubleArray> {
        if (region.isEmpty) return emptyList()
        val d = density.coerceIn(0.02, 1.0)
        val s = w / d
        val alt = if (layer % 2 == 0) 45.0 else 135.0
        fun hatch(g: Geometry, a: Double, sp: Double, phase: Double = 0.0) = Fill.hatch(geo, g, a, sp, phase)
        fun joined(g: Geometry, lines: List<DoubleArray>, sp: Double) = Fill.connect(geo, g, lines, sp * 2.2)
        val lines: List<DoubleArray> = when (p) {
            InfillPattern.GRID -> hatch(region, 45.0, 2 * s) + hatch(region, 135.0, 2 * s)
            InfillPattern.LINE -> hatch(region, alt + 8.0, s)
            InfillPattern.RECTILINEAR -> joined(region, hatch(region, alt, s), s)
            InfillPattern.MONOTONIC -> joined(region, Fill.hatch(geo, region, alt, s, monotonic = true), s)
            InfillPattern.ALIGNED_RECTILINEAR -> joined(region, hatch(region, 45.0, s), s)
            InfillPattern.ZIG_ZAG, InfillPattern.MONOTONIC_LINE -> zigzag(geo, region, alt, s, 0.0)
            InfillPattern.CROSS_ZAG -> zigzag(geo, region, alt, s, (layer % SHIFT_STEPS) * s / SHIFT_STEPS)
            InfillPattern.LOCKED_ZAG -> lockedZag(geo, region, alt, w, s)
            InfillPattern.TRIANGLES -> listOf(0.0, 60.0, 120.0).flatMap { hatch(region, it, 3 * s) }
            // Fase ketiga ½ jarak: tidak ada titik temu tiga garis → segitiga + segi enam (kagome).
            InfillPattern.TRI_HEXAGON -> hatch(region, 0.0, 3 * s) + hatch(region, 60.0, 3 * s) + hatch(region, 120.0, 3 * s, 1.5 * s)
            InfillPattern.CUBIC -> cubic(geo, region, z, 3 * s)
            InfillPattern.QUARTER_CUBIC -> cubic(geo, region, z, 4 * s) + hatch(region, 90.0, 4 * s, -z)
            InfillPattern.ADAPTIVE_CUBIC -> {
                // Rapat dekat dinding & di bawah atap, renggang (sel 2× lebih besar) di tengah model.
                val band = geo.diff(region, geo.offset(region, -max(2.0, 4 * w)))
                val dense = geo.inter(region, if (zone == null || zone.isEmpty) band else geo.union(band, zone))
                val rest = geo.diff(region, dense)
                cubic(geo, dense, z, 2.4 * s) + cubic(geo, rest, z, 6 * s)
            }
            InfillPattern.SUPPORT_CUBIC -> {
                val dense = if (zone == null || zone.isEmpty) geo.empty else geo.inter(region, zone)
                cubic(geo, dense, z, 3 * s) + cubic(geo, geo.diff(region, dense), z, 9 * s)
            }
            InfillPattern.LIGHTNING -> {
                // Hanya kerucut penopang di bawah permukaan atas; sisanya kosong.
                val dense = if (zone == null || zone.isEmpty) geo.empty else geo.inter(region, zone)
                joined(dense, hatch(dense, alt, s), s)
            }
            InfillPattern.HONEYCOMB -> clip(geo, region, honeycomb(region, 2 * s / sqrt(3.0)))
            InfillPattern.HONEYCOMB_3D -> clip(geo, region, honeycomb3d(region, layer, z, HONEYCOMB_3D_K * s, w))
            InfillPattern.LATERAL_HONEYCOMB -> lateralHoneycomb(geo, region, z, LATERAL_HONEYCOMB_K * s, w)
            InfillPattern.LATERAL_LATTICE -> {
                val shift = z * tan(LATTICE_ANGLE * PI / 180)
                hatch(region, 90.0, s, if (layer % 2 == 0) shift else -shift)
            }
            InfillPattern.CROSS_HATCH -> clip(geo, region, crossHatch(region, z, s))
            InfillPattern.GYROID -> Fill.gyroid(geo, region, z, GYROID_K * s)
            InfillPattern.TPMS_D -> Fill.implicit(geo, region, z, TPMS_D_K * s, Fill.Field.TPMS_D)
            InfillPattern.TPMS_FK -> Fill.implicit(geo, region, z, TPMS_FK_K * s, Fill.Field.TPMS_FK)
            InfillPattern.CONCENTRIC -> Fill.concentric(geo, region, s)
            InfillPattern.HILBERT -> clip(geo, region, hilbert(region, s))
            InfillPattern.ARCHIMEDEAN -> clip(geo, region, archimedean(region, s))
            InfillPattern.OCTAGRAM -> clip(geo, region, octagram(region, s))
        }
        return lines
    }

    /**
     * Permukaan padat (atas, bawah, isian padat dalam) dengan pola [p] dan jarak garis [spacing].
     * Pola yang hanya untuk isian jarang diperlakukan sebagai Rectilinear.
     */
    fun solid(geo: Geo, p: InfillPattern, region: Geometry, angle: Double, spacing: Double, start: DoubleArray? = null): List<DoubleArray> =
        solidLines(geo, p, region, angle, spacing).let { if (ordersSolid(p)) Fill.orderPolylines(it, start) else it }

    /**
     * Monotonic mempertahankan urutan garisnya sendiri (per area, boleh dijalankan mundur utuh);
     * pola padat lain diurutkan dari posisi nozzle.
     */
    fun ordersSolid(p: InfillPattern) = p != InfillPattern.MONOTONIC && p != InfillPattern.MONOTONIC_LINE

    /** Garis permukaan padat sebelum diurutkan (aman dihitung paralel). */
    fun solidLines(geo: Geo, p: InfillPattern, region: Geometry, angle: Double, spacing: Double): List<DoubleArray> {
        if (region.isEmpty) return emptyList()
        return when (p) {
            // Seperti Creality Print: garis monotonic disambung di tepi (zig-zag per area), jadi tidak ada ujung garis
            // yang berhenti sebelum dinding di setiap baris.
            InfillPattern.MONOTONIC, InfillPattern.MONOTONIC_LINE ->
                Fill.connect(geo, region, Fill.hatch(geo, region, angle, spacing, monotonic = true), spacing * 2.2)
            InfillPattern.ALIGNED_RECTILINEAR -> Fill.connect(geo, region, Fill.hatch(geo, region, 45.0, spacing), spacing * 2.2)
            InfillPattern.CONCENTRIC -> Fill.concentric(geo, region, spacing)
            InfillPattern.HILBERT -> clip(geo, region, hilbert(region, spacing))
            InfillPattern.ARCHIMEDEAN -> clip(geo, region, archimedean(region, spacing))
            InfillPattern.OCTAGRAM -> clip(geo, region, octagram(region, spacing))
            else -> Fill.connect(geo, region, Fill.hatch(geo, region, angle, spacing), spacing * 2.2)
        }
    }

    /**
     * Lintasan ironing di atas [region]. Rectilinear: zig-zag menerus per area (sekitar lubang dikerjakan
     * sisi demi sisi, tidak menyeberang tiap baris).
     */
    fun ironing(geo: Geo, p: IroningPattern, region: Geometry, angle: Double, spacing: Double): List<DoubleArray> {
        if (region.isEmpty) return emptyList()
        return when (p) {
            IroningPattern.RECTILINEAR -> Fill.connect(geo, region, Fill.hatch(geo, region, angle, spacing, monotonic = true), max(spacing * 2.2, IRON_JOIN))
            IroningPattern.CONCENTRIC -> Fill.concentric(geo, region, spacing)
        }
    }

    // ---------------------------------------------------------------- pola garis

    /** Zig-zag: garis berurutan dari satu sisi yang disambung di ujungnya, [phase] menggeser garis. */
    private fun zigzag(geo: Geo, region: Geometry, angle: Double, s: Double, phase: Double): List<DoubleArray> =
        Fill.connect(geo, region, Fill.hatch(geo, region, angle, s, phase, monotonic = true), s * 2.2)

    /** Locked Zag: kulit zig-zag rapat (2×) selebar lock depth di dekat dinding + kerangka zig-zag di tengah. */
    private fun lockedZag(geo: Geo, region: Geometry, angle: Double, w: Double, s: Double): List<DoubleArray> {
        val inner = geo.offset(region, -max(2.0, 5 * w))
        val skin = geo.diff(region, inner)
        return zigzag(geo, skin, angle, max(w, s / 2), 0.0) + zigzag(geo, inner, angle, s, 0.0)
    }

    /** Cubic: tiga arah (0/60/120°) yang bergeser mengikuti z sehingga tumpukannya membentuk kubus miring. */
    private fun cubic(geo: Geo, region: Geometry, z: Double, spacing: Double): List<DoubleArray> {
        if (region.isEmpty) return emptyList()
        return listOf(0.0, 60.0, 120.0).flatMap { Fill.hatch(geo, region, it, spacing, phase = z) }
    }

    /** Sudut kisi Lateral Lattice dari vertikal (°). */
    const val LATTICE_ANGLE = 40.0

    /**
     * Lateral Honeycomb: garis sejajar Y yang posisi X-nya mengikuti profil trapesium terhadap z.
     * Pasangan garis berdekatan menyatu lalu berpisah, sehingga potongan sampingnya segi enam.
     */
    private fun lateralHoneycomb(geo: Geo, region: Geometry, z: Double, s: Double, w: Double): List<DoubleArray> {
        val period = 2 * s
        val t = ((z % period) + period) % period / period
        // 0..¼ datar (terpisah), ¼..½ naik 45°, ½..¾ datar (menyatu), ¾..1 turun.
        val a = when {
            t < 0.25 -> 0.0
            t < 0.5 -> (t - 0.25) * 4 * (s / 2)
            t < 0.75 -> s / 2
            else -> (1 - t) * 4 * (s / 2)
        }
        return if (s - 2 * a < w) {
            Fill.hatch(geo, region, 90.0, 2 * s, -s / 2)
        } else {
            Fill.hatch(geo, region, 90.0, 2 * s, -a) + Fill.hatch(geo, region, 90.0, 2 * s, -(s - a))
        }
    }

    // ---------------------------------------------------------------- pola bidang (dipotong ke region)

    /** Potong polyline bebas ke [region] lewat JTS. */
    fun clip(geo: Geo, region: Geometry, lines: List<DoubleArray>): List<DoubleArray> {
        val ls = lines.filter { it.size >= 4 }.map { geo.line(it) }
        if (ls.isEmpty()) return emptyList()
        val g = geo.inter(geo.gf.createMultiLineString(ls.toTypedArray<LineString>()), region)
        return Fill.linesOf(geo, g)
    }

    /**
     * Honeycomb sisi [a] (heksagon flat-top) tanpa garis ganda: tiap pita berisi satu garis bergerigi
     * (tepi datar + diagonal) dan diagonal lepas di pita berikutnya.
     */
    fun honeycomb(region: Geometry, a: Double): List<DoubleArray> {
        val env = region.envelopeInternal
        val h = a * sqrt(3.0) / 2
        val c0 = floor((env.minX - 2 * a) / (1.5 * a)).toInt() - 1
        val c1 = ceil((env.maxX + 2 * a) / (1.5 * a)).toInt() + 1
        val k0 = floor((env.minY - 2 * h) / (2 * h)).toInt() - 1
        val k1 = ceil((env.maxY + 2 * h) / (2 * h)).toInt()
        val out = ArrayList<DoubleArray>()
        for (k in k0..k1) {
            val y1 = 2 * h * k; val y2 = y1 + h; val y3 = y1 + 2 * h
            val row = DoubleList(64)
            for (c in c0..c1) {
                val cx = 1.5 * a * c
                if (Math.floorMod(c, 2) == 1) {
                    row.add(cx - a / 2); row.add(y1)
                    row.add(cx + a / 2); row.add(y1)
                    row.add(cx + a); row.add(y2)
                    row.add(cx + 2 * a); row.add(y2)
                } else {
                    out += doubleArrayOf(cx + a / 2, y2, cx + a, y3)
                    out += doubleArrayOf(cx + 2 * a, y3, cx + 2.5 * a, y2)
                }
            }
            if (row.size >= 4) out += row.toArray()
        }
        return out
    }

    /**
     * 3D Honeycomb: gelombang trapesium berpasangan (cermin) yang bersentuhan; lebar datarannya berubah
     * mengikuti z sehingga potongan selnya bergantian persegi ↔ segi delapan. Arah bergantian per layer.
     */
    private fun honeycomb3d(region: Geometry, layer: Int, z: Double, spacing: Double, w: Double): List<DoubleArray> {
        val env = region.envelopeInternal
        val alongX = layer % 2 == 0
        val period = 2 * spacing
        val tz = ((z % period) + period) % period / period
        val tri = 1 - abs(2 * tz - 1)
        val plateau = period * (0.08 + 0.34 * tri)
        val ramp = (period / 2 - plateau).coerceAtLeast(0.0)
        val amp = (spacing - w) / 2
        val u0 = (if (alongX) env.minX else env.minY) - period
        val u1 = (if (alongX) env.maxX else env.maxY) + period
        val v0 = (if (alongX) env.minY else env.minX) - spacing
        val v1 = (if (alongX) env.maxY else env.maxX) + spacing
        val out = ArrayList<DoubleArray>()
        var m = floor(v0 / spacing).toInt()
        while (m * spacing <= v1) {
            val base = m * spacing
            val sign = if (Math.floorMod(m, 2) == 0) 1.0 else -1.0
            val pts = DoubleList(256)
            fun add(u: Double, dv: Double) {
                val v = base + sign * dv
                if (alongX) { pts.add(u); pts.add(v) } else { pts.add(v); pts.add(u) }
            }
            var u = floor(u0 / period) * period
            while (u <= u1) {
                add(u, amp); add(u + plateau, amp)
                add(u + plateau + ramp, -amp); add(u + 2 * plateau + ramp, -amp)
                u += period
            }
            out += pts.toArray()
            m++
        }
        return out
    }

    /**
     * Cross Hatch: garis lurus X → zig-zag X (amplitudo membesar) → zig-zag Y (mengecil) → garis lurus Y,
     * berulang tiap periode z. Arah berganti bertahap sehingga tidak ada persilangan dalam satu layer.
     */
    private fun crossHatch(region: Geometry, z: Double, s: Double): List<DoubleArray> {
        val env = region.envelopeInternal
        val period = 8 * s
        val t = ((z % period) + period) % period / period
        val alongX = t < 0.5
        val amp = when {
            t < 0.25 -> 0.0
            t < 0.5 -> (t - 0.25) * 4 * s / 2
            t < 0.75 -> (0.75 - t) * 4 * s / 2
            else -> 0.0
        }
        val u0 = (if (alongX) env.minX else env.minY) - 2 * s
        val u1 = (if (alongX) env.maxX else env.maxY) + 2 * s
        val v0 = (if (alongX) env.minY else env.minX) - s
        val v1 = (if (alongX) env.maxY else env.maxX) + s
        val out = ArrayList<DoubleArray>()
        var m = floor(v0 / s).toInt()
        while (m * s <= v1) {
            val sign = if (Math.floorMod(m, 2) == 0) 1.0 else -1.0
            val pts = DoubleList(128)
            var j = floor(u0 / s).toInt()
            while (j * s <= u1) {
                val u = j * s
                val dv = if (amp == 0.0) 0.0 else sign * amp * (if (Math.floorMod(j, 2) == 0) 1 else -1)
                val v = m * s + dv
                if (alongX) { pts.add(u); pts.add(v) } else { pts.add(v); pts.add(u) }
                j++
            }
            out += if (amp == 0.0) Fill.simplifyOpen(pts.toArray(), 1e-6) else pts.toArray()
            m++
        }
        return out
    }

    /** Kurva Hilbert dengan langkah [s], dijangkar ke grid global agar tiap layer sama. */
    fun hilbert(region: Geometry, s: Double): List<DoubleArray> {
        val env = region.envelopeInternal
        val x0 = floor(env.minX / s) * s
        val y0 = floor(env.minY / s) * s
        val span = max(env.maxX - x0, env.maxY - y0) + s
        var order = 1
        while ((1 shl order) * s < span && order < MAX_HILBERT_ORDER) order++
        val n = 1 shl order
        val runs = ArrayList<DoubleArray>()
        var cur = DoubleList(1024)
        val xy = IntArray(2)
        for (d in 0 until n * n) {
            d2xy(n, d, xy)
            val x = x0 + xy[0] * s; val y = y0 + xy[1] * s
            if (x <= env.maxX + s && y <= env.maxY + s) {
                cur.add(x); cur.add(y)
            } else if (cur.size > 0) {
                if (cur.size >= 4) runs += cur.toArray()
                cur = DoubleList(1024)
            }
        }
        if (cur.size >= 4) runs += cur.toArray()
        return runs.map { Fill.simplifyOpen(it, 1e-6) }
    }

    private const val MAX_HILBERT_ORDER = 10

    private fun d2xy(n: Int, d: Int, out: IntArray) {
        var x = 0; var y = 0; var t = d; var s = 1
        while (s < n) {
            val rx = 1 and (t / 2)
            val ry = 1 and (t xor rx)
            if (ry == 0) {
                if (rx == 1) { x = s - 1 - x; y = s - 1 - y }
                val tmp = x; x = y; y = tmp
            }
            x += s * rx; y += s * ry
            t /= 4; s *= 2
        }
        out[0] = x; out[1] = y
    }

    /** Spiral Archimedes (r bertambah [s] tiap putaran) dari pusat kotak pembatas. */
    fun archimedean(region: Geometry, s: Double): List<DoubleArray> {
        val env = region.envelopeInternal
        val cx = (env.minX + env.maxX) / 2; val cy = (env.minY + env.maxY) / 2
        val rMax = hypot(env.width, env.height) / 2 + s
        val pts = DoubleList(4096)
        var th = 0.0
        while (true) {
            val r = s * th / (2 * PI)
            if (r > rMax) break
            pts.add(cx + r * cos(th)); pts.add(cy + r * sin(th))
            th += (0.8 / max(r, 0.8)).coerceIn(0.02, 0.8)
        }
        return insideRuns(pts.toArray(), env.minX - s, env.minY - s, env.maxX + s, env.maxY + s)
    }

    /** Spiral bintang delapan: 16 titik per putaran, titik dalam di 62% jari-jari. */
    fun octagram(region: Geometry, s: Double): List<DoubleArray> {
        val env = region.envelopeInternal
        val cx = (env.minX + env.maxX) / 2; val cy = (env.minY + env.maxY) / 2
        val pitch = 2.0 * s
        val rMax = hypot(env.width, env.height) / 2 + pitch
        val pts = DoubleList(4096)
        var j = 0
        while (true) {
            val th = j * PI / 8
            val base = pitch * th / (2 * PI)
            if (base * 0.62 > rMax) break
            val r = if (j % 2 == 0) base else base * 0.62
            pts.add(cx + r * cos(th)); pts.add(cy + r * sin(th))
            j++
        }
        return insideRuns(pts.toArray(), env.minX - s, env.minY - s, env.maxX + s, env.maxY + s)
    }

    /** Pecah polyline menjadi bagian-bagian yang berada di dalam kotak (mengurangi kerja JTS). */
    private fun insideRuns(xy: DoubleArray, x0: Double, y0: Double, x1: Double, y1: Double): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        var cur = DoubleList(512)
        var prevX = Double.NaN; var prevY = Double.NaN
        for (k in 0 until xy.size / 2) {
            val x = xy[2 * k]; val y = xy[2 * k + 1]
            val inside = x in x0..x1 && y in y0..y1
            if (inside) {
                if (cur.size == 0 && !prevX.isNaN()) { cur.add(prevX); cur.add(prevY) }
                cur.add(x); cur.add(y)
            } else if (cur.size > 0) {
                cur.add(x); cur.add(y)
                if (cur.size >= 4) out += cur.toArray()
                cur = DoubleList(512)
            }
            prevX = x; prevY = y
        }
        if (cur.size >= 4) out += cur.toArray()
        return out
    }

    /**
     * Zona "di bawah permukaan atas" per layer, dihitung dari atas ke bawah sekali:
     * zona(i) = (zona(i+1) dikikis h·tan45° ∪ permukaan atas layer i+1) ∩ isi layer i.
     * Hasilnya kerucut penopang yang mengecil 45° ke bawah.
     */
    class Zones(private val geo: Geo) {
        fun build(slices: List<Geometry>, heights: DoubleArray): List<Geometry> {
            val n = slices.size
            val out = MutableList<Geometry>(n) { geo.empty }
            var carry: Geometry = geo.empty
            for (i in n - 2 downTo 0) {
                val top = geo.diff(slices[i + 1], if (i + 2 < n) slices[i + 2] else geo.empty)
                val shrunk = if (carry.isEmpty) carry else geo.offset(carry, -heights[i + 1])
                carry = geo.clean(geo.inter(geo.union(shrunk, top), slices[i]), minArea = 0.2)
                out[i] = carry
            }
            return out
        }
    }
}
