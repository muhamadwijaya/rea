package com.filatune.k2.backend.slicer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.locationtech.jts.algorithm.MinimumDiameter
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.LineString

/** Bentuk potongan antar ruas. */
enum class FlexiPattern(val label: String, val note: String) {
    STRAIGHT("Lurus", "Ruas rata seperti ular/rantai"),
    CHEVRON("Chevron", "Potongan berbentuk V seperti sisik naga/ikan"),
}

/** Arah memanjang ruas. */
enum class FlexiAxis(val label: String) { AUTO("Otomatis"), X("Sumbu X"), Y("Sumbu Y") }

/**
 * Flexi (articulated print-in-place): model dipotong menjadi [segments] ruas sepanjang sumbu panjangnya. Setiap
 * potongan diberi engsel pin + cincin C bersumbu vertikal yang dicetak sekaligus (berjarak [clearance] mm), jadi
 * ruas tetap menyatu tetapi bisa ditekuk ke kiri-kanan, seperti mainan flexi/gantungan kunci. [flexAngle] = rentang
 * tekuk total per sendi (±setengahnya ke tiap sisi).
 */
data class FlexiOptions(
    val enabled: Boolean = false,
    val segments: Int = 6,
    val pattern: FlexiPattern = FlexiPattern.STRAIGHT,
    val axis: FlexiAxis = FlexiAxis.AUTO,
    val clearance: Double = 0.35,
    val flexAngle: Double = 40.0,
) {
    companion object {
        val SEGMENT_RANGE = 2..16
        val CLEARANCE_RANGE = 0.25..0.6
        val ANGLE_RANGE = 20.0..60.0
    }
}

/**
 * Rencana potongan flexi untuk satu model. Celah antar ruas ([removal]) sama di setiap layer; engsel berubah menurut
 * tinggi: pin berbentuk kerucut ganda (lereng 45°, tanpa support) di dalam cincin yang mengikuti bentuknya, sehingga
 * pin tidak bisa lepas ke atas/bawah maupun keluar dari celah cincin.
 */
internal class FlexiCut private constructor(
    private val geo: Geo,
    private val removal: Geometry,
    private val joints: List<Joint>,
    val skipped: Int,
    val note: String,
) {
    val jointCount: Int get() = joints.size

    /** Bentuk layer setelah dipotong & diberi engsel; [z] = tinggi bidang potong layer itu. */
    fun apply(layer: Geometry, z: Double): Geometry {
        if (layer.isEmpty) return layer
        val kept = geo.diff(layer, removal)
        var parts: Geometry = geo.empty
        for (j in joints) parts = geo.union(parts, j.at(z) ?: continue)
        val out = if (parts.isEmpty) kept else geo.union(kept, geo.inter(parts, layer))
        return geo.clean(out, minArea = 0.05)
    }

    /**
     * Satu sendi di pusat ([cx], [cy]); sumbu lokal u = sepanjang model (ruas A di u < 0 memegang pin, ruas B di u > 0
     * memegang cincin), v = melintang. Ada pada tinggi [z0]..[z1].
     */
    private class Joint(
        private val geo: Geo,
        private val cx: Double, private val cy: Double,
        private val ax: Double, private val ay: Double,
        val r: Double, private val c: Double,
        val pinMax: Double, val pinMin: Double,
        private val neck: Double, private val slot: Double,
        val z0: Double, val z1: Double,
    ) {
        private val cache = HashMap<Int, Geometry>()

        fun at(z: Double): Geometry? {
            if (z < z0 - 1e-6 || z > z1 + 1e-6) return null
            val e = min(z - z0, z1 - z)
            val slope = pinMax - pinMin
            val sloped = e < slope
            val pin = pinMin + min(e, slope)
            // Di lereng 45° jarak tegak lurus = jarak mendatar / √2, jadi celah mendatar diperbesar.
            val inner = pin + if (sloped) c * SQRT2 else c
            val key = (pin * 40).roundToInt() * 2 + if (sloped) 1 else 0
            return cache.getOrPut(key) { shape(pin, inner) }
        }

        private fun shape(pin: Double, inner: Double): Geometry {
            val px = -ay; val py = ax
            fun world(u: Double, v: Double) = Coordinate(cx + u * ax + v * px, cy + u * ay + v * py)
            fun poly(pts: List<DoubleArray>): Geometry =
                geo.gf.createPolygon((pts + listOf(pts[0])).map { world(it[0], it[1]) }.toTypedArray())
            fun arc(radius: Double, from: Double, to: Double): List<DoubleArray> {
                val n = max(4, (ARC * (to - from) / (2 * PI)).toInt())
                return List(n + 1) { i -> val a = from + (to - from) * i / n; doubleArrayOf(radius * cos(a), radius * sin(a)) }
            }
            fun disk(radius: Double) = poly(arc(radius, 0.0, 2 * PI).dropLast(1))

            // Ruas B: setengah lingkaran (u ≥ 0) yang menyambung ke badan B + cincin C di sisi A dengan celah (slot)
            // untuk leher pin.
            val bHalf = geo.diff(poly(arc(r + c, -PI / 2, PI / 2)), disk(inner))
            val cRing = geo.diff(
                poly(arc(r, PI / 2, 3 * PI / 2) + arc(inner, PI / 2, 3 * PI / 2).reversed()),
                poly(listOf(doubleArrayOf(0.0, 0.0)) + arc(r + 1, PI - slot, PI + slot)),
            )
            // Ruas A: pin + leher yang menembus slot sampai badan ruas A.
            val pinShape = geo.union(
                disk(pin),
                poly(listOf(doubleArrayOf(-(r + c + 1.5), -neck / 2), doubleArrayOf(0.0, -neck / 2), doubleArrayOf(0.0, neck / 2), doubleArrayOf(-(r + c + 1.5), neck / 2))),
            )
            return geo.union(geo.union(bHalf, cRing), pinShape)
        }
    }

    companion object {
        /** Tebal cincin minimum & dinding di sekitar engsel (mm), cukup untuk 3 garis nozzle 0,4. */
        private const val RING = 1.2
        private const val WALL = 1.0
        private const val MAX_R = 5.0
        private const val ARC = 48
        private val SQRT2 = sqrt(2.0)

        /**
         * [layers] = bentuk tiap layer model, [zs] = tinggi bidang potongnya. Null bila tidak ada satu pun sendi yang muat.
         */
        fun plan(geo: Geo, layers: List<Geometry>, zs: DoubleArray, o: FlexiOptions, samples: Int = 32): FlexiCut? {
            val n = min(layers.size, zs.size)
            if (n == 0) return null
            val step = max(1, n / samples)
            val footprint = (0 until n step step).fold(geo.empty) { acc, i -> geo.union(acc, layers[i]) }
            if (footprint.isEmpty) return null
            val c = o.clearance.coerceIn(FlexiOptions.CLEARANCE_RANGE)
            // Setiap model terpisah di plat (salinan, model gabungan) dipotong sendiri-sendiri.
            val removal = ArrayList<Geometry>()
            val joints = ArrayList<Joint>()
            var skipped = 0; var models = 0; var fewer = 0
            for (island in geo.polygons(footprint)) {
                val r = planIsland(geo, island, layers, zs, n, o, c) ?: continue
                val zone = geo.offset(island, 1.0)
                r.removal.forEach { removal += geo.inter(it, zone) }
                joints += r.joints
                skipped += r.skipped
                if (r.joints.isNotEmpty()) models++
                if (r.segments < o.segments) fewer = max(fewer, 1)
            }
            if (joints.isEmpty()) return null
            val note = buildString {
                append("Flexi: ${joints.size} sendi print-in-place")
                if (models > 1) append(" pada $models model")
                append(" (celah ${"%.2f".format(java.util.Locale.US, c)} mm), ")
                append("tekuk ±${(o.flexAngle.coerceIn(FlexiOptions.ANGLE_RANGE) / 2).roundToInt()}° per sendi.")
                if (fewer > 0) append(" Jumlah ruas dikurangi karena model terlalu pendek.")
                if (skipped > 0) append(" $skipped potongan dilewati karena bagian model terlalu sempit/tipis (perlu ±10 mm lebar & 3 mm tebal).")
                append(" Setelah dicetak, tekuk perlahan tiap sendi agar lepas.")
            }
            return FlexiCut(geo, removal.fold(geo.empty) { acc, g -> geo.union(acc, g) }, joints, skipped, note)
        }

        private class IslandPlan(val removal: List<Geometry>, val joints: List<Joint>, val skipped: Int, val segments: Int)

        private fun planIsland(geo: Geo, footprint: Geometry, layers: List<Geometry>, zs: DoubleArray, n: Int, o: FlexiOptions, c: Double): IslandPlan? {
            val dir = axisOf(footprint, o.axis)
            val ax = dir[0]; val ay = dir[1]
            val px = -ay; val py = ax
            var s0 = Double.MAX_VALUE; var s1 = -Double.MAX_VALUE
            var t0 = Double.MAX_VALUE; var t1 = -Double.MAX_VALUE
            for (p in footprint.coordinates) {
                val s = p.x * ax + p.y * ay; val t = p.x * px + p.y * py
                s0 = min(s0, s); s1 = max(s1, s); t0 = min(t0, t); t1 = max(t1, t)
            }
            // Ruas terpendek harus memuat dua engsel tanpa saling bertabrakan; model sependek itu tidak dipotong.
            val minLen = 2 * (3.2 + c) + 2
            if (s1 - s0 < 2 * minLen) return null
            val gap = max(c, 0.4)
            val half = Math.toRadians(o.flexAngle.coerceIn(FlexiOptions.ANGLE_RANGE) / 2)
            val segs = min(o.segments.coerceIn(FlexiOptions.SEGMENT_RANGE), max(2, ((s1 - s0) / minLen).toInt()))
            val len = (s1 - s0) / segs
            val removal = ArrayList<Geometry>()
            val joints = ArrayList<Joint>()
            var skipped = 0
            for (k in 1 until segs) {
                val base = s0 + k * len
                // Cari posisi potong yang cukup lebar & tebal di sekitar posisi rata ruas.
                val found = listOf(0.0, 0.12, -0.12, 0.25, -0.25).firstNotNullOfOrNull { f ->
                    hinge(geo, footprint, layers, zs, n, base + f * len, ax, ay, t0, t1, c, gap, half, o.pattern)
                }
                if (found == null) { skipped++; continue }
                removal += found.first
                joints += found.second
            }
            return IslandPlan(removal, joints, skipped, segs)
        }

        /** Arah memanjang (vektor satuan XY). */
        private fun axisOf(footprint: Geometry, axis: FlexiAxis): DoubleArray = when (axis) {
            FlexiAxis.X -> doubleArrayOf(1.0, 0.0)
            FlexiAxis.Y -> doubleArrayOf(0.0, 1.0)
            FlexiAxis.AUTO -> {
                val rect = MinimumDiameter(footprint).minimumRectangle.coordinates
                if (rect.size < 4) {
                    val e = footprint.envelopeInternal
                    if (e.width >= e.height) doubleArrayOf(1.0, 0.0) else doubleArrayOf(0.0, 1.0)
                } else {
                    val e1 = hypot(rect[1].x - rect[0].x, rect[1].y - rect[0].y)
                    val e2 = hypot(rect[2].x - rect[1].x, rect[2].y - rect[1].y)
                    val (a, b) = if (e1 >= e2) rect[0] to rect[1] else rect[1] to rect[2]
                    val l = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1e-9)
                    var dx = (b.x - a.x) / l; var dy = (b.y - a.y) / l
                    // Sumbu hampir lurus X/Y dibulatkan; arah tetap (kiri → kanan / depan → belakang).
                    if (abs(dx) > 0.999) { dx = 1.0; dy = 0.0 } else if (abs(dy) > 0.999) { dx = 0.0; dy = 1.0 }
                    if (dx < -1e-9 || (abs(dx) < 1e-9 && dy < 0)) { dx = -dx; dy = -dy }
                    doubleArrayOf(dx, dy)
                }
            }
        }

        /**
         * Satu sendi di garis potong s = [s] (koordinat sepanjang sumbu). Mengembalikan (celah yang dibuang, engsel)
         * atau null bila bagian model di situ terlalu sempit atau terlalu tipis.
         */
        private fun hinge(
            geo: Geo, footprint: Geometry, layers: List<Geometry>, zs: DoubleArray, n: Int, s: Double,
            ax: Double, ay: Double, t0: Double, t1: Double,
            c: Double, gap: Double, half: Double, pattern: FlexiPattern,
        ): Pair<Geometry, Joint>? {
            val px = -ay; val py = ax
            val line = geo.gf.createLineString(
                arrayOf(Coordinate(s * ax + (t0 - 5) * px, s * ay + (t0 - 5) * py), Coordinate(s * ax + (t1 + 5) * px, s * ay + (t1 + 5) * py)),
            )
            val pieces = geo.inter(line, footprint)
            var best: LineString? = null
            for (i in 0 until pieces.numGeometries) {
                val g = pieces.getGeometryN(i) as? LineString ?: continue
                if (best == null || g.length > best.length) best = g
            }
            val piece = best ?: return null
            val w = piece.length
            val r = min(w / 2 - c - WALL, MAX_R)
            if (r < 3.0) return null
            val ring = max(RING, 0.3 * r)
            val pinMax = r - c - ring
            val mid = piece.centroid.coordinate
            val tc = mid.x * px + mid.y * py
            val cx = s * ax + tc * px; val cy = s * ay + tc * py

            // Tinggi sendi: layer yang memuat pusat engsel.
            val center = geo.gf.createPoint(Coordinate(cx, cy))
            var i0 = -1; var i1 = -1
            for (i in 0 until n) if (!layers[i].isEmpty && layers[i].intersects(center)) { if (i0 < 0) i0 = i; i1 = i }
            if (i0 < 0) return null
            val z0 = zs[i0]; val z1 = zs[i1]
            // Lereng kerucut: cukup dalam agar pin tertahan cincin di atas & bawah.
            val slope = minOf(1.5, pinMax - 0.8, (z1 - z0) / 2 - 0.3)
            if (slope < c * SQRT2 + 0.3) return null
            val pinMin = pinMax - slope

            // Leher pin: muat di slot cincin pada semua tinggi, tetapi pin tidak bisa keluar lewat slot.
            var neck = (1.2 * pinMin).coerceIn(1.0, 2.0)
            fun slotOf(nk: Double) = half + asin(((nk / 2 + c) / (pinMin + c * SQRT2)).coerceAtMost(1.0))
            var slot = slotOf(neck)
            while ((pinMax + c) * sin(slot) > pinMax - 0.2 && neck > 0.8) {
                neck -= 0.1
                slot = slotOf(neck)
            }
            if ((pinMax + c) * sin(slot) > pinMax - 0.2) return null

            // Celah V antar ruas: sempit di sumbu engsel, melebar ke tepi agar ruas bisa menekuk. Pola chevron baru
            // berbelok di luar engsel agar cincin ruas B tidak menyentuh ruas A.
            val vmax = w / 2 + 4.0
            val spread = tan(half)
            val bend = if (pattern == FlexiPattern.CHEVRON) tan(Math.toRadians(30.0)) else 0.0
            val knee = r + c + 0.6
            fun shift(a: Double) = max(0.0, a - knee) * bend
            fun world(u: Double, v: Double) = Coordinate(cx + u * ax + v * px, cy + u * ay + v * py)
            val vs = doubleArrayOf(-vmax, -knee, 0.0, knee, vmax)
            val left = vs.map { v -> world(-gap / 2 - abs(v) * spread + shift(abs(v)), v) }
            val right = vs.reversed().map { v -> world(gap / 2 + abs(v) * spread + shift(abs(v)), v) }
            val wedge = geo.gf.createPolygon((left + right + left.first()).toTypedArray())
            val hole = geo.gf.createPolygon(Array(ARC + 1) { i -> val a = 2 * PI * (i % ARC) / ARC; Coordinate(cx + (r + c) * cos(a), cy + (r + c) * sin(a)) })
            val joint = Joint(geo, cx, cy, ax, ay, r, c, pinMax, pinMin, neck, slot, z0, z1)
            return geo.union(wedge, hole) to joint
        }
    }
}
