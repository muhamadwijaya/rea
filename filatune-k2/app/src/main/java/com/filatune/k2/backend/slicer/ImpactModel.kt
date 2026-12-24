package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.InfillPattern
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry

/**
 * Parameter yang memengaruhi bentuk hasil slice, untuk animasi "dampak ke 3D". Semua nilai sudah
 * final (profil + pilihan pengguna).
 */
data class ImpactInput(
    val layerHeight: Double,
    val firstLayerHeight: Double,
    val walls: Int,
    val topLayers: Int,
    val bottomLayers: Int,
    /** null = mode vas (tanpa isian & atap). */
    val infill: InfillPattern?,
    val density: Int,
    val surface: SurfaceOptions,
    val ironing: IroningType,
    val lineWidth: Double = 0.45,
    val brimMm: Double = 0.0,
)

/** Jenis layer kotak contoh. */
enum class ImpactKind { BOTTOM, SPARSE, TOP }

/**
 * Satu layer kotak contoh. [paths] = jalur tampak atas di bagian yang tidak dipotong (mm, polyline),
 * [walls] = loop dinding (polyline), [cutA]/[cutB] = potongan melintang di bidang potong
 * x = ½S (sepanjang y) dan y = ½S (sepanjang x): pasangan (awal, akhir, jenis) — jenis 0 dinding,
 * 1 padat, 2 isian.
 */
class ImpactLayer(
    val z: Double,
    val height: Double,
    val kind: ImpactKind,
    val walls: List<DoubleArray>,
    val paths: List<DoubleArray>,
    val ironing: List<DoubleArray>,
    val cutA: DoubleArray,
    val cutB: DoubleArray,
)

class ImpactSample(val input: ImpactInput, val layers: List<ImpactLayer>, val brim: List<DoubleArray>)

/**
 * Kotak contoh [SIZE]×[SIZE]×[HEIGHT] mm yang di-slice dengan mesin pola yang sama dengan slicer
 * ([Infill]), lalu seperempat bagian depan "dipotong" agar dinding, atap/alas, dan isian di dalamnya
 * terlihat. Dipakai animasi dampak parameter: ubah layer, dinding, atap/alas, pola, ironing → kotak
 * ini ikut berubah persis seperti slicer.
 */
object ImpactModel {
    const val SIZE = 24.0
    const val HEIGHT = 8.0
    private const val MAX_LAYERS = 120

    private val geo = Geo()

    private fun rect(x0: Double, y0: Double, x1: Double, y1: Double): Geometry = geo.gf.createPolygon(
        arrayOf(Coordinate(x0, y0), Coordinate(x1, y0), Coordinate(x1, y1), Coordinate(x0, y1), Coordinate(x0, y0)),
    )

    private val box = rect(0.0, 0.0, SIZE, SIZE)
    private val h = SIZE / 2

    /** Bagian yang terlihat (bentuk L): seperempat depan (x > ½S, y > ½S) dipotong. */
    private val visible: Geometry = geo.diff(box, rect(h, h, SIZE + 1, SIZE + 1))

    private val cache = object : LinkedHashMap<ImpactInput, ImpactSample>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ImpactInput, ImpactSample>?) = size > 6
    }

    fun build(input: ImpactInput): ImpactSample {
        synchronized(cache) { cache[input]?.let { return it } }
        val result = compute(input)
        synchronized(cache) { cache[input] = result }
        return result
    }

    private fun compute(p: ImpactInput): ImpactSample {
        val w = p.lineWidth
        val lh = p.layerHeight.coerceAtLeast(0.04)
        val zs = ArrayList<Double>()
        val hs = ArrayList<Double>()
        var z = p.firstLayerHeight.coerceIn(0.05, 0.6)
        zs += z; hs += z
        while (z + lh * 0.5 < HEIGHT && zs.size < MAX_LAYERS) { z += lh; zs += z; hs += lh }
        val n = zs.size
        val vase = p.infill == null
        val wallCount = if (vase) 1 else p.walls.coerceIn(1, 10)
        val wallW = wallCount * w
        val inner = geo.offset(box, -wallW)
        val wallLoops = (0 until wallCount).map { k -> square((k + 0.5) * w) }
        val layers = ArrayList<ImpactLayer>(n)
        for (i in 0 until n) {
            val kind = when {
                i < p.bottomLayers.coerceAtLeast(if (vase) 1 else 0) -> ImpactKind.BOTTOM
                !vase && i >= n - p.topLayers -> ImpactKind.TOP
                else -> ImpactKind.SPARSE
            }
            val angle = if (i % 2 == 0) 45.0 else 135.0
            val lines: List<DoubleArray> = when {
                kind == ImpactKind.BOTTOM -> Infill.solid(geo, if (i == 0) p.surface.bottom else p.surface.internal, inner, angle, w)
                kind == ImpactKind.TOP -> Infill.solid(geo, if (i == n - 1) p.surface.top else p.surface.internal, inner, angle, w)
                vase || p.density <= 0 -> emptyList()
                p.density >= 100 -> Infill.solid(geo, p.surface.internal, inner, angle, w)
                else -> Infill.sparse(geo, p.infill!!, inner, i, zs[i], w, p.density / 100.0, zone(p.infill, n, i, hs[i], inner))
            }
            val iron = if (i == n - 1 && kind == ImpactKind.TOP && p.ironing != IroningType.OFF) {
                Infill.ironing(geo, IroningPattern.RECTILINEAR, geo.offset(box, -w / 2), angle + 90, 0.15)
            } else emptyList()
            val solid = kind != ImpactKind.SPARSE || p.density >= 100
            layers += ImpactLayer(
                zs[i], hs[i], kind,
                walls = wallLoops.flatMap { Infill.clip(geo, visible, listOf(it)) },
                paths = Infill.clip(geo, visible, lines.filter { it.size >= 4 }),
                ironing = Infill.clip(geo, visible, iron),
                cutA = cut(lines, solid, wallW, w, alongY = true),
                cutB = cut(lines, solid, wallW, w, alongY = false),
            )
        }
        val brim = if (p.brimMm > 0) {
            (0 until ceil(p.brimMm / w).toInt()).map { k -> square(-(k + 0.5) * w) }
        } else emptyList()
        return ImpactSample(p, layers, brim)
    }

    /** Zona di bawah atap untuk Adaptive/Support Cubic & Lightning: kerucut 45° di bawah atap kotak. */
    private fun zone(p: InfillPattern, n: Int, i: Int, lh: Double, inner: Geometry): Geometry? {
        if (!Infill.usesZone(p)) return null
        val below = (n - 1 - i) * lh
        val r = SIZE / 2 - below
        return if (r <= 0.5) geo.empty else geo.inter(inner, rect(h - r, h - r, h + r, h + r))
    }

    /** Loop persegi tertutup pada jarak [inset] dari tepi kotak (negatif = di luar). */
    private fun square(inset: Double) = doubleArrayOf(
        inset, inset, SIZE - inset, inset, SIZE - inset, SIZE - inset, inset, SIZE - inset, inset, inset,
    )

    /**
     * Potongan melintang di bidang potong: dinding di tepi luar, lalu padat penuh atau titik-titik
     * tempat garis isian menembus bidang (lebar mengikuti sudut tembus).
     */
    private fun cut(lines: List<DoubleArray>, solid: Boolean, wallW: Double, w: Double, alongY: Boolean): DoubleArray {
        val out = ArrayList<Double>()
        fun add(a: Double, b: Double, kind: Int) { out += a; out += b; out += kind.toDouble() }
        val from = h
        val to = SIZE - wallW
        add(to, SIZE, 0)
        if (solid) {
            if (to > from) add(from, to, 1)
        } else {
            val c = h
            for (l in lines) for (k in 0 until l.size / 2 - 1) {
                val ax = l[2 * k]; val ay = l[2 * k + 1]; val bx = l[2 * k + 2]; val by = l[2 * k + 3]
                // Bidang x = c (sepanjang y) atau y = c (sepanjang x).
                val (a0, a1, b0, b1) = if (alongY) listOf(ax, bx, ay, by) else listOf(ay, by, ax, bx)
                if ((a0 - c) * (a1 - c) > 0 || a0 == a1) continue
                val t = (c - a0) / (a1 - a0)
                val u = b0 + (b1 - b0) * t
                if (u < from || u > to) continue
                val seg = abs(a1 - a0) / max(1e-9, kotlin.math.hypot(a1 - a0, b1 - b0))
                val half = min(w / max(seg, 0.33), 3 * w) / 2
                add(max(from, u - half), min(to, u + half), 2)
            }
        }
        return out.toDoubleArray()
    }
}
