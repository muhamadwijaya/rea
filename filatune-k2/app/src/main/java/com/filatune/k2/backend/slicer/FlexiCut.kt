package com.filatune.k2.backend.slicer

import com.filatune.k2.backend.model.FilamentCategory
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.locationtech.jts.geom.Location
import org.locationtech.jts.algorithm.MinimumDiameter
import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.geom.prep.PreparedGeometry
import org.locationtech.jts.geom.prep.PreparedGeometryFactory
import org.locationtech.jts.geom.util.AffineTransformation
import org.locationtech.jts.geom.util.GeometryFixer
import org.locationtech.jts.operation.overlayng.OverlayNG
import org.locationtech.jts.operation.overlayng.OverlayNGRobust
import org.locationtech.jts.triangulate.VoronoiDiagramBuilder

/** Satu sendi hasil rencana (untuk pratinjau & laporan). Arah (ux, uy) = dari bagian A ke bagian B. */
data class FlexiJointInfo(
    val x: Double, val y: Double,
    val ux: Double, val uy: Double,
    val joint: FlexiJoint,
    val radius: Double,
    val clearance: Double,
    val z0: Double, val z1: Double,
    val island: Int,
    val order: Int,
)

/** Ringkasan rencana pulau pertama untuk pratinjau & animasi gerak. */
data class FlexiPlanInfo(
    val layout: FlexiLayout,
    val centerX: Double, val centerY: Double,
    val axisX: Double, val axisY: Double,
    /** Rantai: posisi potong sepanjang sumbu (u). */
    val cuts: List<Double> = emptyList(),
    /** Cincin/kelopak: jari-jari batas. */
    val radii: List<Double> = emptyList(),
    /** Pita: tinggi batas di permukaan. */
    val bands: List<Double> = emptyList(),
    val sectors: Int = 0,
    val explodeSpread: Double = 0.0,
    /** Pita: puncak kerucut (bawah khatulistiwa) & dasar mangkuk (atas) di sumbu. */
    val cones: List<Double> = emptyList(),
    val bowls: List<Double> = emptyList(),
)

private const val SQ2 = 1.4142135623730951

private fun sph(r: Double, dz: Double) = sqrt(max(0.0, r * r - dz * dz))

/** Profil berlereng 45° di atas (atap rongga tanpa overhang datar). */
private fun roof(r: Double, dz: Double) = if (dz <= r / SQ2) sph(r, dz) else max(0.0, r * SQ2 - dz)

/** Sistem koordinat lokal: u sepanjang (ax, ay), v tegak lurus ke kiri. */
private class Frame(val cx: Double, val cy: Double, val ax: Double, val ay: Double) {
    fun c(u: Double, v: Double) = Coordinate(cx + u * ax - v * ay, cy + u * ay + v * ax)
    fun u(x: Double, y: Double) = (x - cx) * ax + (y - cy) * ay
    fun v(x: Double, y: Double) = -(x - cx) * ay + (y - cy) * ax
}

private class Shapes(val geo: Geo) {
    fun poly(f: Frame, pts: List<DoubleArray>): Geometry {
        if (pts.size < 3) return geo.empty
        val cs = ArrayList<Coordinate>(pts.size + 1)
        for (p in pts) cs += f.c(p[0], p[1])
        cs += Coordinate(cs[0])
        return geo.gf.createPolygon(cs.toTypedArray())
    }

    fun arc(cu: Double, cv: Double, r: Double, a0: Double, a1: Double, n: Int): List<DoubleArray> =
        List(n + 1) { i -> val a = a0 + (a1 - a0) * i / n; doubleArrayOf(cu + r * cos(a), cv + r * sin(a)) }

    fun segs(r: Double, span: Double) = (ARC * span / (2 * PI) * max(1.0, sqrt(r / 5))).toInt().coerceIn(6, 360)

    fun disk(f: Frame, u: Double, v: Double, r: Double): Geometry =
        if (r <= 1e-3) geo.empty else poly(f, arc(u, v, r, 0.0, 2 * PI, segs(r, 2 * PI)).dropLast(1))

    fun annulus(f: Frame, r0: Double, r1: Double): Geometry =
        if (r1 - r0 < 1e-3) geo.empty else if (r0 <= 1e-3) disk(f, 0.0, 0.0, r1) else geo.diff(disk(f, 0.0, 0.0, r1), disk(f, 0.0, 0.0, r0))

    /** Stadion (kapsul) sepanjang u: ruas −[half]..[half] ditebalkan [r]. */
    fun stadium(f: Frame, half: Double, r: Double): Geometry {
        if (r <= 1e-3) return geo.empty
        if (half < 1e-3) return disk(f, 0.0, 0.0, r)
        val n = segs(r, PI)
        return poly(f, arc(half, 0.0, r, -PI / 2, PI / 2, n) + arc(-half, 0.0, r, PI / 2, 3 * PI / 2, n))
    }

    fun rect(f: Frame, u0: Double, u1: Double, v0: Double, v1: Double): Geometry =
        if (u1 - u0 < 1e-4 || v1 - v0 < 1e-4) geo.empty
        else poly(f, listOf(doubleArrayOf(u0, v0), doubleArrayOf(u1, v0), doubleArrayOf(u1, v1), doubleArrayOf(u0, v1)))

    fun radial(f: Frame, n: Int, rad: (Double) -> Double): Geometry =
        poly(f, List(n) { i -> val a = 2 * PI * i / n; val r = rad(a); doubleArrayOf(r * cos(a), r * sin(a)) })

    fun hull(f: Frame, pts: List<DoubleArray>): Geometry =
        geo.gf.createMultiPointFromCoords(pts.map { f.c(it[0], it[1]) }.toTypedArray()).convexHull()

    fun union(gs: List<Geometry>): Geometry {
        val ne = gs.filter { !it.isEmpty }
        return when (ne.size) {
            0 -> geo.empty
            1 -> ne[0]
            else -> OverlayNGRobust.union(ne)
        }
    }

    fun lines(f: Frame, polylines: List<List<DoubleArray>>, width: Double): Geometry {
        val ls = polylines.filter { it.size >= 2 }.map { pl -> geo.gf.createLineString(pl.map { f.c(it[0], it[1]) }.toTypedArray()) }
        if (ls.isEmpty()) return geo.empty
        return geo.gf.createMultiLineString(ls.toTypedArray()).buffer(width / 2, 2)
    }

    companion object { const val ARC = 48 }
}

/** Bagian rencana yang berubah menurut tinggi: material yang dibuang & ditambahkan (menang atas pembuangan). */
private abstract class FlexiFeature(val z0: Double, val z1: Double) {
    open fun remove(z: Double): Geometry? = null
    open fun add(z: Double): Geometry? = null
}

/**
 * Pin kerucut ganda di cincin C bersumbu tegak (PIN, SLIDE = lubang memanjang [travel], RATCHET = bergigi,
 * SNAP = pin lurus dengan tonjolan klik). Ruas A (u < 0) memegang pin, ruas B (u > 0) memegang cincin.
 */
private class PinJoint(
    private val s: Shapes, private val f: Frame,
    val r: Double, val c: Double, val pinMax: Double, val slope: Double,
    private val neck: Double, val slot: Double,
    z0: Double, z1: Double,
    private val travel: Double, private val teeth: Int, private val tooth: Double, private val snap: Boolean,
) : FlexiFeature(z0, z1) {
    private val cache = HashMap<Int, Geometry>()
    private val mid = (z0 + z1) / 2
    private val bulgeBand = (z1 - z0) / 6

    override fun add(z: Double): Geometry {
        val pin: Double
        val inner: Double
        val key: Int
        if (snap) {
            val b = if (abs(z - mid) <= bulgeBand) c + 0.15 else 0.0
            pin = pinMax + b; inner = pin + c; key = if (b > 0) 1 else 0
        } else {
            val e = min(z - z0, z1 - z).coerceAtLeast(0.0)
            val sloped = e < slope
            pin = pinMax - slope + min(e, slope)
            // Di lereng 45° jarak tegak lurus = jarak mendatar / √2, jadi celah mendatar diperbesar.
            inner = pin + if (sloped) c * SQ2 else c
            key = (pin * 40).roundToInt() * 2 + if (sloped) 1 else 0
        }
        return cache.getOrPut(key) { shape(pin, inner) }
    }

    private fun shape(pin: Double, inner: Double): Geometry {
        val g = s.geo
        val t = travel
        val reach = t + r + c
        val connect = g.inter(s.stadium(f, t, r + c), s.rect(f, 0.0, reach + 1, -(reach + 1), reach + 1))
        val opening = if (teeth > 0) gear(inner) else s.stadium(f, t / 2, inner)
        val slotPts = ArrayList<DoubleArray>()
        for (u0 in doubleArrayOf(-t / 2, t / 2)) {
            slotPts += doubleArrayOf(u0, 0.0)
            slotPts += s.arc(u0, 0.0, r + 1, PI - slot, PI + slot, 8)
        }
        val ring = g.diff(g.diff(g.union(s.stadium(f, t / 2, r), connect), opening), s.hull(f, slotPts))
        val body = if (teeth > 0) gear(pin) else s.disk(f, 0.0, 0.0, pin)
        val neckShape = s.rect(f, -(reach + 1.5), 0.0, -neck / 2, neck / 2)
        return g.union(ring, g.union(body, neckShape))
    }

    private fun gear(rad: Double): Geometry = s.radial(f, teeth * 8) { a ->
        val x = a * teeth / (2 * PI)
        rad - tooth + tooth * (1 - 2 * abs(x - floor(x) - 0.5))
    }
}

/** Bola + soket (bawah bola & atap rongga berlereng 45°); celah antar ruas melebar ke atas-bawah untuk tilt. */
private class BallJoint(
    private val s: Shapes, private val f: Frame,
    val radius: Double, val c: Double, val ws: Double, private val zc: Double,
    z0: Double, z1: Double, private val nw: Double, val slot: Double,
    private val wedge: (Double) -> Geometry,
) : FlexiFeature(z0, z1) {
    private val ro = radius + c + ws
    private val h = ro + c
    private val cache = HashMap<Int, Pair<Geometry, Geometry>>()

    fun ball(dz: Double) = if (dz >= -radius / SQ2) sph(radius, dz) else max(0.0, radius * SQ2 + dz)
    fun cavity(dz: Double) = if (dz >= 0) roof(radius + c, dz) else max(sph(radius + c, dz), ball(dz) + c * SQ2)
    private fun outer(dz: Double) = if (dz >= -ro / SQ2) sph(ro, dz) else max(0.0, ro * SQ2 + dz)
    fun hole(dz: Double) = if (dz >= 0) roof(h, dz) else max(sph(h, dz), outer(dz) + c * SQ2)

    private fun at(z: Double): Pair<Geometry, Geometry> {
        val dz = ((z - zc) * 20).roundToInt() / 20.0
        return cache.getOrPut((dz * 20).roundToInt()) {
            val g = s.geo
            val hl = hole(dz)
            val rem = g.union(wedge(dz), s.disk(f, 0.0, 0.0, hl))
            val cav = cavity(dz)
            val shell = g.union(s.disk(f, 0.0, 0.0, outer(dz)), g.inter(s.disk(f, 0.0, 0.0, hl), s.rect(f, 0.0, hl + 1, -(hl + 1), hl + 1)))
            val slotPoly = s.poly(f, listOf(doubleArrayOf(0.0, 0.0)) + s.arc(0.0, 0.0, h + 1, PI - slot, PI + slot, 10))
            val socket = g.diff(g.diff(shell, s.disk(f, 0.0, 0.0, cav)), slotPoly)
            val b = ball(dz)
            val ballShape = if (b > 0.3) g.union(s.disk(f, 0.0, 0.0, b), s.rect(f, -(hl + 1.5), 0.0, -nw / 2, nw / 2)) else g.empty
            rem to g.union(socket, ballShape)
        }
    }

    override fun remove(z: Double) = at(z).first
    override fun add(z: Double) = at(z).second
}

/**
 * Engsel lipat print-in-place bersumbu datar sepanjang sisi (v), di tinggi [zc]. Knuckle berselang A-B-A…;
 * knuckle A menjulurkan pin kerucut 45° ke rongga kerucut di knuckle B sehingga B tertahan tetapi bisa berputar.
 */
private class HingeJoint(
    private val s: Shapes, private val f: Frame,
    private val stripHalf: Double, private val zc: Double,
    val rk: Double, val c: Double, val rp: Double,
    private val knuckles: List<DoubleArray>, private val ga: Double,
    private val foldTan: Double, private val gapHalf: Double,
) : FlexiFeature(-1e9, 1e9) {
    private val big = rk + c
    private val cache = HashMap<Int, Pair<Geometry, Geometry?>>()

    fun face(dz: Double): Double {
        val a = abs(dz)
        val circle = if (a <= big / SQ2) sph(big, a) else max(0.0, big * SQ2 - a)
        return maxOf(circle, gapHalf, gapHalf + max(0.0, a - big) * foldTan)
    }

    private fun kn(dz: Double) = if (dz < -rk / SQ2) max(0.0, rk * SQ2 + dz) else sph(rk, dz)

    private fun cone(vb: Double, sgn: Int, rr: Double, dz: Double): Geometry {
        val a = abs(dz)
        if (a >= rr - 0.02) return s.geo.empty
        val len = rr - a
        val up = ArrayList<DoubleArray>()
        val down = ArrayList<DoubleArray>()
        val w0 = sph(rr, dz)
        up += doubleArrayOf(w0, vb - sgn * 0.3); down += doubleArrayOf(-w0, vb - sgn * 0.3)
        for (i in 0..8) {
            val t = len * i / 8
            val w = sqrt(max(0.0, (rr - t).pow(2) - dz * dz))
            up += doubleArrayOf(w, vb + sgn * t)
            if (i < 8) down += doubleArrayOf(-w, vb + sgn * t)
        }
        return s.poly(f, up + down.reversed())
    }

    private fun at(z: Double): Pair<Geometry, Geometry?> {
        val dz = ((z - zc) * 20).roundToInt() / 20.0
        return cache.getOrPut((dz * 20).roundToInt()) {
            val g = s.geo
            val fc = face(dz)
            val rem = s.rect(f, -fc, fc, -stripHalf, stripHalf)
            if (abs(dz) > rk) return@getOrPut rem to null
            val k = kn(dz)
            val parts = ArrayList<Geometry>()
            for ((i, kv) in knuckles.withIndex()) {
                val a = i % 2 == 0
                var shape = if (a) s.rect(f, -fc - 0.3, k, kv[0], kv[1]) else s.rect(f, -k, fc + 0.3, kv[0], kv[1])
                if (a) {
                    if (i < knuckles.size - 1) shape = g.union(shape, cone(kv[1], 1, rp, dz))
                    if (i > 0) shape = g.union(shape, cone(kv[0], -1, rp, dz))
                } else {
                    if (i > 0) shape = g.diff(shape, cone(kv[0] - ga, 1, rp + c * SQ2, dz))
                    if (i < knuckles.size - 1) shape = g.diff(shape, cone(kv[1] + ga, -1, rp + c * SQ2, dz))
                }
                parts += shape
            }
            rem to s.union(parts)
        }
    }

    override fun remove(z: Double) = at(z).first
    override fun add(z: Double) = at(z).second
}

/** Living hinge lipat: celah dibuka kecuali lembar tipis [web] di bawah; celah melebar ke atas (bentuk V). */
private class LivingJoint(
    private val s: Shapes, private val f: Frame,
    private val stripHalf: Double, private val gapHalf: Double,
    private val zBase: Double, private val web: Double, private val foldTan: Double,
) : FlexiFeature(-1e9, 1e9) {
    private val cache = HashMap<Int, Geometry>()
    override fun remove(z: Double): Geometry? {
        if (z < zBase + web) return null
        val w = gapHalf + (z - zBase - web) * foldTan
        return cache.getOrPut((w * 50).roundToInt()) { s.rect(f, -w, w, -stripHalf, stripHalf) }
    }
}

/** Batas cincin konsentris di jari-jari [rho]: celah tegak + rusuk V (RING) atau rusuk di alur memanjang (SLIDE). */
private class RingCut(
    private val s: Shapes, private val f: Frame,
    val rho: Double, private val zlo: Double, private val zhi: Double,
    val hr: Double, val c: Double, private val travel: Double, private val yr: Double,
) : FlexiFeature(-1e9, 1e9) {
    private val cache = HashMap<Int, Geometry>()
    private fun ridge(y: Double) = max(0.0, hr - abs(y - yr))
    private fun channel(y: Double): Double {
        val d = if (y < yr) yr - y else if (y > yr + travel) y - yr - travel else 0.0
        return max(0.0, hr - d)
    }

    override fun remove(z: Double): Geometry {
        val y = if (z < zlo || z > zhi) -1e3 else z - zlo
        val r0 = rho + ridge(y)
        val r1 = rho + channel(y) + c * SQ2
        return cache.getOrPut((r0 * 40).roundToInt() * 100000 + (r1 * 40).roundToInt()) { s.annulus(f, r0, r1) }
    }
}

/**
 * Pita lintang: batas di bawah "khatulistiwa" berupa kerucut 45° (puncak naik ke sumbu), di atasnya mangkuk 45°
 * (turun ke sumbu); keduanya tanpa overhang datar. Kerucut menang di area tempat keduanya bertemu.
 */
private class BandsCut(
    private val s: Shapes, private val f: Frame,
    private val cones: DoubleArray, private val bowls: DoubleArray,
    private val c: Double, private val rhoMax: Double,
) : FlexiFeature(-1e9, 1e9) {
    override fun remove(z: Double): Geometry {
        val g = c * SQ2
        val parts = ArrayList<Geometry>()
        for (a in cones) {
            val r = a - z
            if (r + g > 0 && r < rhoMax + 1) parts += s.annulus(f, max(0.0, r), r + g)
        }
        val lim = if (cones.isEmpty()) 0.0 else max(0.0, cones.max() - z)
        for (b in bowls) {
            val r = z - b
            if (r > lim && r - g < rhoMax + 1) parts += s.annulus(f, max(lim, r - g), r)
        }
        return s.union(parts)
    }
}

/** Pin pusat yang mengunci pita atas ke pita bawah (tidak bisa terangkat), tetap bisa berputar. */
private class AxisPin(
    private val s: Shapes, private val f: Frame,
    zp0: Double, private val zh0: Double, private val pn: Double, private val slope: Double,
    private val tip: Double, private val c: Double,
) : FlexiFeature(zp0, zh0 + slope + pn + slope + c * SQ2) {
    private val ph = pn + slope
    private fun pin(z: Double): Double = when {
        z < zh0 -> pn
        z < zh0 + slope -> pn + (z - zh0)
        else -> (ph - (z - zh0 - slope)).let { if (it < tip) 0.0 else it }
    }

    private fun cav(z: Double): Double = when {
        z < zh0 -> pn + c
        z < zh0 + slope -> pn + (z - zh0) + c * SQ2
        else -> max(0.0, ph + c * SQ2 - (z - zh0 - slope))
    }

    override fun remove(z: Double) = s.disk(f, 0.0, 0.0, cav(z))
    override fun add(z: Double) = s.disk(f, 0.0, 0.0, pin(z))
}

/** Alur visual dangkal di permukaan (dinding samping, atas & bawah model). */
private class SurfaceCut(
    private val geo: Geo, private val s: Shapes,
    private val layers: List<Geometry>, private val zs: DoubleArray,
    private val pattern: FlexiSurface, private val depth: Double, private val width: Double,
    private val f: Frame, private val rhoMax: Double,
    private val box: DoubleArray, private val zmin: Double, private val zmax: Double,
) {
    private val step = if (zs.size > 1) max(0.05, zs[1] - zs[0]) else 0.2
    private val k = max(1, ceil(depth / step).toInt())
    private val staticLines: Geometry? by lazy { xyLines() }

    fun grooves(i: Int, layer: Geometry): Geometry {
        if (i < k || layer.isEmpty) return geo.empty
        val z = zs[i]
        val lines: Geometry = when (pattern) {
            FlexiSurface.NONE -> return geo.empty
            FlexiSurface.LATITUDE -> return if (onLatitude(z, 6.0)) shell(i, layer) else geo.empty
            FlexiSurface.GEOMETRIC, FlexiSurface.PUZZLE -> {
                if (onLatitude(z, 8.0)) return shell(i, layer)
                meridians(z)
            }
            FlexiSurface.TRIANGLE, FlexiSurface.SPIRAL, FlexiSurface.LONGITUDE -> meridians(z)
            else -> staticLines ?: return geo.empty
        }
        if (!lines.envelopeInternal.intersects(layer.envelopeInternal)) return geo.empty
        return geo.inter(lines, shell(i, layer))
    }

    private fun onLatitude(z: Double, spacing: Double): Boolean {
        val y = z - zmin
        if (y < spacing / 2 || zmax - z < spacing / 2) return false
        val m = y - floor(y / spacing) * spacing
        return m < width || spacing - m < width / 2
    }

    private fun shell(i: Int, layer: Geometry): Geometry {
        var band = geo.diff(layer, geo.offset(layer, -depth))
        if (i + k < layers.size) band = geo.union(band, geo.diff(layer, layers[i + k]))
        if (i - k >= 0) band = geo.union(band, geo.diff(layer, layers[i - k]))
        return band
    }

    private fun meridians(z: Double): Geometry {
        val m = 12
        val dTheta = 2 * PI / m
        val y = z - zmin
        val offset = when (pattern) {
            FlexiSurface.SPIRAL -> 2 * PI * y / 40.0
            FlexiSurface.GEOMETRIC, FlexiSurface.TRIANGLE -> {
                val b = floor(y / 8.0).toInt()
                val fr = (y - b * 8.0) / 8.0
                dTheta / 2 * if (b % 2 == 0) fr else 1 - fr
            }
            FlexiSurface.PUZZLE -> if (floor(y / 8.0).toInt() % 2 == 0) 0.0 else dTheta / 2
            else -> 0.0
        }
        val ls = List(m) { i ->
            val a = offset + dTheta * i
            listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf((rhoMax + 3) * cos(a), (rhoMax + 3) * sin(a)))
        }
        return s.lines(f, ls, width)
    }

    /** Pola XY (diproyeksikan tegak): sisik, heksagon, voronoi, diamond, gelombang, bulu. */
    private fun xyLines(): Geometry {
        val (u0, u1, v0, v1) = listOf(box[0] - 3, box[1] + 3, box[2] - 3, box[3] + 3)
        val out = ArrayList<List<DoubleArray>>()
        when (pattern) {
            FlexiSurface.SCALE -> {
                var row = 0
                var v = v0
                while (v < v1) {
                    var u = u0 + if (row % 2 == 0) 0.0 else 2.5
                    while (u < u1) { out += s.arc(u, v, 2.8, 0.0, PI, 8); u += 5.0 }
                    v += 3.2; row++
                }
            }
            FlexiSurface.HEX -> {
                val a = 3.0
                var i = 0
                var u = u0
                while (u < u1 + a) {
                    var v = v0 + if (i % 2 == 0) 0.0 else a * sqrt(3.0) / 2
                    while (v < v1 + a) {
                        out += List(7) { j -> val t = PI / 3 * j; doubleArrayOf(u + a * cos(t), v + a * sin(t)) }
                        v += a * sqrt(3.0)
                    }
                    u += 1.5 * a; i++
                }
            }
            FlexiSurface.VORONOI -> {
                val rnd = kotlin.random.Random(11)
                val sites = ArrayList<Coordinate>()
                var u = u0
                while (u < u1) { var v = v0; while (v < v1) { sites += Coordinate(u + rnd.nextDouble(-2.0, 2.0), v + rnd.nextDouble(-2.0, 2.0)); v += 6.0 }; u += 6.0 }
                val vb = VoronoiDiagramBuilder()
                vb.setSites(sites)
                vb.setClipEnvelope(Envelope(u0, u1, v0, v1))
                val d = vb.getDiagram(geo.gf)
                for (gi in 0 until d.numGeometries) out += d.getGeometryN(gi).coordinates.map { doubleArrayOf(it.x, it.y) }
            }
            FlexiSurface.DIAMOND -> {
                val sp = 5.0
                var k = -(v1 - v0)
                while (k < u1 - u0 + (v1 - v0)) {
                    out += listOf(doubleArrayOf(u0 + k, v0), doubleArrayOf(u0 + k + (v1 - v0), v1))
                    out += listOf(doubleArrayOf(u0 + k, v1), doubleArrayOf(u0 + k + (v1 - v0), v0))
                    k += sp
                }
            }
            FlexiSurface.WAVE -> {
                var v = v0
                while (v < v1) {
                    val pl = ArrayList<DoubleArray>()
                    var u = u0
                    while (u <= u1) { pl += doubleArrayOf(u, v + sin(u * 2 * PI / 8) * 1.0); u += 0.8 }
                    out += pl
                    v += 4.0
                }
            }
            FlexiSurface.FEATHER -> {
                val vm = (v0 + v1) / 2
                var u = u0
                while (u < u1 + 6) { out += listOf(doubleArrayOf(u - 4, v1), doubleArrayOf(u, vm), doubleArrayOf(u - 4, v0)); u += 3.0 }
                out += listOf(doubleArrayOf(u0, vm), doubleArrayOf(u1, vm))
            }
            else -> {}
        }
        return s.lines(f, out, width)
    }
}

/** Mode rakit: tiap bagian dipindah ke posisi terpisah di plat. */
private class Explode(private val parts: List<Pair<PreparedGeometry, DoubleArray>>) {
    fun apply(g: Geometry, geo: Geo): Geometry {
        if (g.isEmpty) return g
        val out = ArrayList<Geometry>()
        for (p in geo.polygons(g)) {
            val pt = p.centroid.takeIf { p.contains(it) } ?: p.interiorPoint
            val off = parts.firstOrNull { it.first.contains(pt) }?.second
            out += if (off == null) p else AffineTransformation.translationInstance(off[0], off[1]).transform(p)
        }
        return if (out.size == 1) out[0] else geo.gf.createMultiPolygon(out.filterIsInstance<Polygon>().toTypedArray())
    }
}

/**
 * Rencana flexi/artikulasi untuk satu model (semua pulau di plat). Dibuat sekali dari layer hasil slicing, lalu
 * [apply] dipakai per layer. Pratinjau di aplikasi memakai mesin yang sama dengan slicer, jadi yang terlihat =
 * yang dicetak.
 */
internal class FlexiCut private constructor(
    private val geo: Geo,
    private val shapes: Shapes,
    private val layers: List<Geometry>,
    private val zs: DoubleArray,
    private val static: Geometry,
    private val features: List<FlexiFeature>,
    private val surface: SurfaceCut?,
    private val explode: Explode?,
    val options: FlexiOptions,
    val joints: List<FlexiJointInfo>,
    val info: FlexiPlanInfo,
    val checks: List<FlexiCheck>,
    val skipped: Int,
    val note: String,
) {
    val jointCount: Int get() = joints.size

    /** Bentuk layer [i] setelah dipotong, diberi sendi, alur permukaan & (mode rakit) dipisah. */
    fun apply(i: Int, separate: Boolean = true): Geometry {
        val layer = layers[i]
        if (layer.isEmpty) return layer
        val z = zs[i]
        val rem = ArrayList<Geometry>()
        val add = ArrayList<Geometry>()
        val env = layer.envelopeInternal
        for (f in features) {
            if (z < f.z0 - 1e-6 || z > f.z1 + 1e-6) continue
            f.remove(z)?.takeIf { !it.isEmpty && it.envelopeInternal.intersects(env) }?.let { rem += it }
            f.add(z)?.takeIf { !it.isEmpty && it.envelopeInternal.intersects(env) }?.let { add += it }
        }
        var out = geo.diff(layer, static)
        if (rem.isNotEmpty()) out = geo.diff(out, shapes.union(rem))
        if (add.isNotEmpty()) out = geo.union(out, geo.inter(shapes.union(add), layer))
        surface?.let { val gr = it.grooves(i, layer); if (!gr.isEmpty) out = dropCrumbs(out, geo.diff(out, gr)) }
        out = geo.clean(out, minArea = 0.05)
        return if (separate) explode?.apply(out, geo) ?: out else out
    }

    /** Layer asli (sebelum dipotong). */
    fun original(i: Int): Geometry = layers[i]

    /**
     * Alur permukaan bisa memotong ujung kecil di sudut menjadi serpih lepas. Buang potongan < [CRUMB] mm² yang berasal
     * dari bagian jauh lebih besar; bagian kecil yang memang ada sebelum alur (ujung pin/bola) tetap dipertahankan.
     */
    private fun dropCrumbs(before: Geometry, after: Geometry): Geometry {
        val pieces = geo.polygons(after)
        if (pieces.none { it.area < CRUMB }) return after
        val sources = geo.polygons(before)
        val keep = pieces.filter { q ->
            if (q.area >= CRUMB) return@filter true
            val pt = q.interiorPoint
            val src = sources.firstOrNull { it.covers(pt) } ?: return@filter true
            src.area < q.area * 3
        }
        return geo.gf.buildGeometry(keep)
    }

    companion object {
        private const val RING = 1.2
        private const val WALL = 1.0
        private const val MAX_R = 5.0
        private const val CRUMB = 1.0

        /** [layers] = bentuk tiap layer, [zs] = tinggi bidang potongnya. Null bila tidak ada yang bisa dibuat. */
        fun plan(geo: Geo, layers: List<Geometry>, zs: DoubleArray, options: FlexiOptions, ctx: FlexiContext = FlexiContext(), samples: Int = 32): FlexiCut? {
            val o = options.normalized()
            val n = min(layers.size, zs.size)
            if (n == 0) return null
            val step = max(1, n / samples)
            val footprint = (0 until n step step).fold(geo.empty) { acc, i -> geo.union(acc, layers[i]) }.let { fp ->
                if ((n - 1) % step != 0) geo.union(fp, layers[n - 1]) else fp
            }
            if (footprint.isEmpty) return null
            val p = Planner(geo, layers.subList(0, n).toList(), zs.copyOf(n), n, o, ctx)
            for ((idx, island) in geo.polygons(footprint).sortedByDescending { it.area }.withIndex()) {
                if (island.area < 30.0) continue
                p.islandIdx = idx
                when (o.layout) {
                    FlexiLayout.CHAIN -> p.chain(island)
                    FlexiLayout.GRID -> p.grid(island)
                    FlexiLayout.RADIAL -> p.radial(island)
                    FlexiLayout.RINGS -> p.rings(island)
                    FlexiLayout.BANDS -> p.bands(island)
                    FlexiLayout.SPIRAL -> p.spiral(island)
                }
            }
            if (p.features.isEmpty() && p.static.isEmpty()) return null
            val static = p.shapes.union(p.static)
            val surface = if (o.surface != FlexiSurface.NONE) p.surfaceCut(footprint) else null
            val explode = p.explode()
            val info = p.info ?: FlexiPlanInfo(o.layout, 0.0, 0.0, 1.0, 0.0)
            val checks = p.checks()
            return FlexiCut(geo, p.shapes, p.layers, p.zs, static, p.features, surface, explode, o, p.joints, info, checks, p.skipped, p.note(checks))
        }
    }

    // ---------------------------------------------------------------------------------------- perencana

    private class Planner(
        val geo: Geo, val layers: List<Geometry>, val zs: DoubleArray, val n: Int,
        val o: FlexiOptions, val ctx: FlexiContext,
    ) {
        val shapes = Shapes(geo)
        private val s = shapes
        val static = ArrayList<Geometry>()
        val features = ArrayList<FlexiFeature>()
        val joints = ArrayList<FlexiJointInfo>()
        var info: FlexiPlanInfo? = null
        var islandIdx = 0
        var skipped = 0
        private val reasons = LinkedHashSet<String>()
        private val notes = LinkedHashSet<String>()
        private var minWall = Double.MAX_VALUE
        private var minRetention = Double.MAX_VALUE
        private var maxJointR = 0.0
        private var loose = 0
        private var planned = 0
        private val regions = ArrayList<Pair<Geometry, DoubleArray>>()
        private val locators = arrayOfNulls<IndexedPointInAreaLocator>(n)
        private val multi = o.printMode == FlexiPrintMode.MULTI_PART && o.multiPartPossible()
        private val half = Math.toRadians(o.flexAngle / 2)
        private val gapHalf = o.visualGap / 2
        private val layerH = if (n > 1) max(0.05, zs[1] - zs[0]) else ctx.layerHeight

        private fun clearance(k: Int) = if (o.calibration) (0.20 + 0.05 * k).coerceAtMost(0.6) else o.clearance

        private fun inside(i: Int, x: Double, y: Double): Boolean {
            if (layers[i].isEmpty) return false
            val loc = locators[i] ?: IndexedPointInAreaLocator(layers[i]).also { locators[i] = it }
            return loc.locate(Coordinate(x, y)) != Location.EXTERIOR
        }

        /** Indeks layer pertama & terakhir yang memuat titik (x, y). */
        private fun zRange(x: Double, y: Double): IntArray? {
            var i0 = -1
            var i1 = -1
            for (i in 0 until n) if (inside(i, x, y)) { if (i0 < 0) i0 = i; i1 = i }
            return if (i0 < 0) null else intArrayOf(i0, i1)
        }

        private fun record(f: Frame, kind: FlexiJoint, r: Double, c: Double, z0: Double, z1: Double) {
            joints += FlexiJointInfo(f.cx, f.cy, f.ax, f.ay, kind, r, c, z0, z1, islandIdx, joints.size)
        }

        // ---------------------------------------------------------------- bentuk celah rantai

        /** Celah V antar ruas pada garis potong: sempit di sendi, melebar ke tepi; bentuk mengikuti [FlexiCutShape]. */
        private fun wedge(f: Frame, vmax: Double, knee: Double, baseHalf: Double, spread: Double, shape: FlexiCutShape): Geometry {
            fun shift(av: Double): Double {
                val x = av - knee
                if (x <= 0) return 0.0
                return when (shape) {
                    FlexiCutShape.STRAIGHT -> 0.0
                    FlexiCutShape.CHEVRON -> x * tan(PI / 6)
                    FlexiCutShape.WAVE -> 1.2 * sin(2 * PI * x / 6.0)
                    FlexiCutShape.ZIGZAG -> 1.2 * (2 / PI) * asin(sin(2 * PI * x / 4.0))
                    FlexiCutShape.ARC -> x * x / (2 * max(vmax, 6.0))
                    FlexiCutShape.STEP -> if (((x / 2.5).toInt()) % 2 == 0) 1.0 else -1.0
                }
            }
            val vs = ArrayList<Double>()
            val stepV = if (shape == FlexiCutShape.STRAIGHT || shape == FlexiCutShape.CHEVRON) 0.0 else 0.25
            if (stepV == 0.0) {
                vs += listOf(-vmax, -knee, 0.0, knee, vmax)
            } else {
                var v = -vmax
                while (v < -knee) { vs += v; v += stepV }
                vs += listOf(-knee, 0.0, knee)
                v = knee + stepV
                while (v < vmax) { vs += v; v += stepV }
                vs += vmax
            }
            val left = vs.map { v -> doubleArrayOf(-baseHalf - abs(v) * spread + shift(abs(v)), v) }
            val right = vs.reversed().map { v -> doubleArrayOf(baseHalf + abs(v) * spread + shift(abs(v)), v) }
            val g = s.poly(f, left + right)
            return if (g.isValid) g else GeometryFixer.fix(g)
        }

        // ---------------------------------------------------------------- sendi per jenis

        /**
         * Pin/slide/ratchet/snap di [f] (u = arah A→B). [w] = lebar model di garis potong, [depth] = batas jari-jari
         * dari bentuk sekitar (kisi), [chain] = bentuk celah V rantai (null = celah lurus kisi/kelopak).
         */
        private fun pinJoint(f: Frame, w: Double, depth: Double, zr: IntArray, c: Double, kind: FlexiJoint, chain: FlexiCutShape?): Boolean {
            val snap = kind == FlexiJoint.SNAP || multi
            val t = if (kind == FlexiJoint.SLIDE && !multi) o.travel else 0.0
            val r = minOf(w / 2 - c - WALL, MAX_R, depth)
            if (r < (if (snap) 2.6 else 3.0)) { reasons += "lebar < ${fmt(2 * (3.0 + c + WALL))} mm"; return false }
            val ring = max(RING, 0.3 * r)
            val pinMax = r - c - ring
            val tooth = if (kind == FlexiJoint.RATCHET && !multi) min(0.6, c + 0.2) else 0.0
            val z0 = zs[zr[0]]
            val z1 = zs[zr[1]]
            val slope = if (snap) 0.0 else minOf(c * SQ2 + o.retention, pinMax - tooth - 0.8, (z1 - z0) / 2 - 0.3)
            if (snap) {
                if (z1 - z0 < 2.4) { reasons += "tebal < 3 mm"; return false }
            } else if (slope < c * SQ2 + 0.3) { reasons += "tebal < ${fmt(2 * (c * SQ2 + 0.6) + 0.4)} mm"; return false }
            val pinMin = pinMax - slope - tooth
            val yaw = if (chain == null) Math.toRadians(8.0) else half
            var neck = (1.2 * pinMin).coerceIn(1.0, 2.0)
            fun slotOf(nk: Double) = yaw + asin(((nk / 2 + c) / (pinMin + c * if (snap) 1.0 else SQ2)).coerceAtMost(1.0))
            var slot = slotOf(neck)
            while ((pinMax + c) * sin(slot) > pinMax - 0.2 && neck > 0.8) { neck -= 0.1; slot = slotOf(neck) }
            if ((pinMax + c) * sin(slot) > pinMax - 0.2) { reasons += "rentang tekuk terlalu besar untuk pin"; return false }
            features += PinJoint(s, f, r, c, pinMax, slope, neck, slot, z0, z1, t, if (tooth > 0) 10 else 0, tooth, snap)
            val hole = s.stadium(f, t, r + c)
            static += if (chain != null) {
                val base = max(gapHalf, if (t > 0) t / 4 + c / 2 else 0.0)
                geo.union(wedge(f, w / 2 + 4, r + c + 0.6 + t, base, tan(half), chain), hole)
            } else hole
            record(f, if (multi) FlexiJoint.SNAP else kind, r, c, z0, z1)
            minWall = min(minWall, ring)
            minRetention = min(minRetention, if (snap) 0.15 else min(slope - c * SQ2, pinMax - (pinMax + c) * sin(slot)))
            maxJointR = max(maxJointR, r + t)
            return true
        }

        private fun ballJoint(f: Frame, w: Double, zr: IntArray, c: Double, chain: FlexiCutShape): Boolean {
            val z0 = zs[zr[0]]
            val z1 = zs[zr[1]]
            val zc = (z0 + z1) / 2
            val top = (z1 - z0) / 2 + layerH / 2
            val target = (o.retention * 0.45).coerceIn(0.25, 0.8)
            val tilt = tan(Math.toRadians(o.tiltAngle / 2))
            var r = min(6.0, (w / 2 - WALL - 2 * c) / 1.3)
            while (r >= 2.0) {
                val ws = max(RING, 0.3 * r)
                val h = r + c + ws + c
                val nw = (0.7 * r).coerceIn(1.2, 3.0)
                val slot = half + asin(((nw / 2 + c) / (r + c)).coerceAtMost(1.0))
                val bj = BallJoint(s, f, r, c, ws, zc, z0, z1, nw, slot) { dz -> wedge(f, w / 2 + 4, h + 0.6, gapHalf + abs(dz) * tilt, tan(half), chain) }
                val worst = maxOf(bj.cavity(top), bj.cavity(-top), (r + c) * sin(slot))
                if (h <= w / 2 - WALL && r - worst >= target) {
                    features += bj
                    record(f, FlexiJoint.BALL, r, c, z0, z1)
                    minWall = min(minWall, ws)
                    minRetention = min(minRetention, r - worst)
                    maxJointR = max(maxJointR, h)
                    return true
                }
                r -= 0.25
            }
            return false
        }

        /** Engsel lipat sepanjang sisi; [f]: u = normal A→B, v = sepanjang sisi ([halfLen] = setengah panjang). */
        private fun hingeJoint(f: Frame, halfLen: Double, stripHalf: Double, zr: IntArray, c: Double): Boolean {
            val z0 = zs[zr[0]] - layerH / 2
            val z1 = zs[zr[1]] + layerH / 2
            val thick = z1 - z0
            val rk = min(thick / 2, 4.0)
            val wall = max(0.9, 0.3 * rk)
            var rp = rk - c - wall
            if (rp < 0.9) { reasons += "tebal < ${fmt(2 * (0.9 + c + 0.9))} mm untuk engsel lipat"; return false }
            val ga = c
            val len = 2 * halfLen
            var nk = ((len / (3 * rk)).toInt() / 2 * 2 + 1).coerceIn(3, 7)
            var lk: Double
            while (true) {
                lk = (len - (nk - 1) * ga) / nk
                val fit = min(rp, (lk - 1.0) / 2 - c * SQ2)
                if (fit >= 0.9) { rp = fit; break }
                if (nk <= 3) { reasons += "sisi < ${fmt(3 * (2 * (0.9 + c * SQ2) + 1) + 2 * c)} mm untuk engsel lipat"; return false }
                nk -= 2
            }
            val knuckles = List(nk) { i -> val v0 = -halfLen + i * (lk + ga); doubleArrayOf(v0, v0 + lk) }
            features += HingeJoint(s, f, stripHalf, (z0 + z1) / 2, rk, c, rp, knuckles, ga, tan(half), gapHalf)
            record(f, if (multi) FlexiJoint.SNAP else FlexiJoint.HINGE, rk, c, z0, z1)
            minWall = min(minWall, rk - rp - c)
            minRetention = min(minRetention, rp - c * SQ2)
            maxJointR = max(maxJointR, rk + c)
            return true
        }

        private fun livingJoint(f: Frame, w: Double, stripHalf: Double, zr: IntArray, chain: FlexiCutShape?): Boolean {
            val z0 = zs[zr[0]]
            val bend = o.motion == FlexiMotion.BEND && chain != null
            if (bend) {
                val webHalf = max(0.6, ctx.lineWidth * 1.4) / 2
                static += geo.diff(wedge(f, w / 2 + 4, 1.0, max(gapHalf, 0.3), tan(half), chain!!), s.rect(f, -20.0, 20.0, -webHalf, webHalf))
                minWall = min(minWall, webHalf * 2)
            } else {
                val web = max(0.4, 2 * layerH)
                features += LivingJoint(s, f, stripHalf, max(gapHalf, 0.2), z0, web, tan(half))
                minWall = min(minWall, web + layerH / 2)
            }
            record(f, FlexiJoint.LIVING, 0.6, 0.0, z0, zs[zr[1]])
            return true
        }

        // ---------------------------------------------------------------- rantai

        fun chain(island: Polygon) {
            val dir = axisOf(island, o.axis)
            val ax = dir[0]
            val ay = dir[1]
            val f0 = Frame(0.0, 0.0, ax, ay)
            var s0 = Double.MAX_VALUE; var s1 = -Double.MAX_VALUE
            var t0 = Double.MAX_VALUE; var t1 = -Double.MAX_VALUE
            for (p in island.coordinates) {
                val u = f0.u(p.x, p.y); val v = f0.v(p.x, p.y)
                s0 = min(s0, u); s1 = max(s1, u); t0 = min(t0, v); t1 = max(t1, v)
            }
            val c = o.clearance
            val minLen = when (o.joint) {
                FlexiJoint.HINGE, FlexiJoint.LIVING -> 2 * (4.0 + c) + 1
                FlexiJoint.BALL -> 2 * (5.0 + c) + 2
                else -> 2 * (3.2 + c) + 2 + if (o.joint == FlexiJoint.SLIDE) o.travel else 0.0
            }
            val total = s1 - s0
            if (total < 2 * minLen) { reasons += "model lebih pendek dari ${fmt(2 * minLen)} mm"; return }
            var segs = min(o.segments, max(2, (total / minLen).toInt()))
            var cuts = positions(segs, s0, s1, o.distribution)
            while (segs > 2 && (1..segs).minOf { cuts[it] - cuts[it - 1] } < minLen) { segs--; cuts = positions(segs, s0, s1, o.distribution) }
            if (segs < o.segments) notes += "Jumlah ruas dikurangi menjadi $segs karena model terlalu pendek."
            val made = ArrayList<Double>()
            for (k in 1 until segs) {
                planned++
                val len = min(cuts[k] - cuts[k - 1], cuts[k + 1] - cuts[k])
                val kind = when {
                    o.joint == FlexiJoint.UNIVERSAL -> if (k % 2 == 1) FlexiJoint.PIN else FlexiJoint.HINGE
                    else -> o.joint
                }
                val ck = clearance(k - 1)
                val ok = listOf(0.0, 0.12, -0.12, 0.25, -0.25).any { fr ->
                    chainJoint(island, f0, cuts[k] + fr * len, t0, t1, kind, ck).also { if (it) made += cuts[k] + fr * len }
                }
                if (!ok) skipped++
            }
            if (info == null) {
                val cen = island.centroid.coordinate
                info = FlexiPlanInfo(FlexiLayout.CHAIN, cen.x, cen.y, ax, ay, cuts = made, explodeSpread = spread())
            }
            // Wilayah tiap ruas untuk mode rakit.
            val zone = geo.offset(island, 1.0)
            val bounds = listOf(s0 - 50) + made + listOf(s1 + 50)
            for (k in 0 until bounds.size - 1) {
                val strip = s.rect(f0, bounds[k], bounds[k + 1], t0 - 50, t1 + 50)
                val off = (k - (bounds.size - 2) / 2.0)
                regions += geo.inter(strip, zone) to doubleArrayOf(off * ax, off * ay)
            }
        }

        private fun chainJoint(island: Polygon, f0: Frame, sPos: Double, t0: Double, t1: Double, kind: FlexiJoint, c: Double): Boolean {
            val line = geo.gf.createLineString(arrayOf(f0.c(sPos, t0 - 5), f0.c(sPos, t1 + 5)))
            val pieces = geo.inter(line, island)
            var best: LineString? = null
            for (i in 0 until pieces.numGeometries) {
                val g = pieces.getGeometryN(i) as? LineString ?: continue
                if (best == null || g.length > best.length) best = g
            }
            val piece = best ?: return false
            val w = piece.length
            val mid = piece.centroid.coordinate
            val f = Frame(mid.x, mid.y, f0.ax, f0.ay)
            val zr = zRange(mid.x, mid.y) ?: return false
            val shape = if (kind == FlexiJoint.HINGE) FlexiCutShape.STRAIGHT else o.cut
            if (kind == FlexiJoint.HINGE && o.cut != FlexiCutShape.STRAIGHT) notes += "Engsel lipat butuh garis potong lurus; pola potong diluruskan di engsel."
            return when (kind) {
                FlexiJoint.BALL -> if (multi) pinJoint(f, w, MAX_R, zr, c, FlexiJoint.SNAP, shape)
                else ballJoint(f, w, zr, c, shape) || pinJoint(f, w, MAX_R, zr, c, FlexiJoint.PIN, shape).also { if (it) notes += "Sebagian ball joint diganti pin karena model terlalu sempit/tipis." }
                FlexiJoint.HINGE -> if (multi) pinJoint(f, w, MAX_R, zr, c, FlexiJoint.SNAP, FlexiCutShape.STRAIGHT) else hingeJoint(f, w / 2, w / 2 + 4, zr, c)
                FlexiJoint.LIVING -> livingJoint(f, w, w / 2 + 4, zr, shape)
                else -> pinJoint(f, w, MAX_R, zr, c, kind, shape)
            }
        }

        // ---------------------------------------------------------------- kisi

        fun grid(island: Polygon) {
            val dir = axisOf(island, o.axis)
            val f0 = Frame(0.0, 0.0, dir[0], dir[1])
            val box = extents(island, f0)
            val cells = tiles(o.tile, o.segments, o.density, box).map { toWorld(f0, it) }
            val kept = cells.filter { val a = geo.inter(it, island).area; a >= 4.0 }
            val edges = cellEdges(kept, island)
            val cen = island.centroid.coordinate
            edgeJoints(kept, edges, island, straightGap = o.joint != FlexiJoint.LIVING)
            if (info == null) info = FlexiPlanInfo(FlexiLayout.GRID, cen.x, cen.y, dir[0], dir[1], sectors = kept.size, explodeSpread = spread())
            val cell = sqrt(island.area / max(1, kept.size))
            val zone = geo.offset(island, 1.0)
            for (k in kept) {
                val cc = k.centroid.coordinate
                val f = 1.0 / max(cell, 1.0)
                regions += geo.inter(k, zone) to doubleArrayOf((cc.x - cen.x) * f, (cc.y - cen.y) * f)
            }
        }

        private class Edge(val a: Int, val b: Int, val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
            val len get() = hypot(x1 - x0, y1 - y0)
        }

        private fun cellEdges(cells: List<Polygon>, island: Polygon): List<Edge> {
            val out = ArrayList<Edge>()
            for (i in cells.indices) for (j in i + 1 until cells.size) {
                val ei = cells[i].envelopeInternal
                val ej = cells[j].envelopeInternal
                if (!ei.intersects(ej)) continue
                val shared = OverlayNGRobust.overlay(cells[i].boundary, cells[j].boundary, OverlayNG.INTERSECTION)
                var best: LineString? = null
                for (k in 0 until shared.numGeometries) {
                    val g = shared.getGeometryN(k) as? LineString ?: continue
                    if (best == null || g.length > best.length) best = g
                }
                val seg = best ?: continue
                if (seg.length < 1.0) continue
                // Bagian sisi yang benar-benar ada di dalam model.
                val inside = geo.inter(seg, island)
                var piece: LineString? = null
                for (k in 0 until inside.numGeometries) {
                    val g = inside.getGeometryN(k) as? LineString ?: continue
                    if (piece == null || g.length > piece.length) piece = g
                }
                val p = piece ?: continue
                if (p.length < 1.5) continue
                val a = p.startPoint.coordinate
                val b = p.endPoint.coordinate
                out += Edge(i, j, a.x, a.y, b.x, b.y)
            }
            return out
        }

        /** Sendi di tengah tiap sisi bersama; sisi yang terlalu pendek/tipis hanya dipotong. */
        private fun edgeJoints(cells: List<Polygon>, edges: List<Edge>, island: Polygon, straightGap: Boolean) {
            val zone = geo.offset(island, 1.0)
            if (straightGap) {
                val lines = edges.map { listOf(doubleArrayOf(it.x0, it.y0), doubleArrayOf(it.x1, it.y1)) }
                val all = s.lines(Frame(0.0, 0.0, 1.0, 0.0), lines, max(o.visualGap, if (o.joint == FlexiJoint.SNAP) 2 * o.clearance else 0.3))
                static += geo.inter(all, zone)
            }
            val taken = ArrayList<DoubleArray>()
            val uf = UnionFind(cells.size)
            for ((idx, e) in edges.withIndex()) {
                planned++
                val mx = (e.x0 + e.x1) / 2
                val my = (e.y0 + e.y1) / 2
                val len = e.len
                val ex = (e.x1 - e.x0) / len
                val ey = (e.y1 - e.y0) / len
                // Normal dari sel a ke sel b.
                var nx = -ey
                var ny = ex
                val cb = cells[e.b].centroid.coordinate
                if ((cb.x - mx) * nx + (cb.y - my) * ny < 0) { nx = -nx; ny = -ny }
                val f = Frame(mx, my, nx, ny)
                val zr = zRange(mx, my)
                if (zr == null) { skipped++; continue }
                val c = clearance(idx)
                val ok = when (o.joint) {
                    FlexiJoint.LIVING -> livingJoint(f, len, len / 2 + 0.5, zr, null)
                    FlexiJoint.HINGE -> if (multi) pinLike(f, len, edges, e, taken, zr, c, FlexiJoint.SNAP) else hingeJoint(f, len / 2, len / 2 + 0.5, zr, c)
                    else -> pinLike(f, len, edges, e, taken, zr, c, o.joint)
                }
                if (ok) uf.union(e.a, e.b) else skipped++
            }
            val roots = HashSet<Int>()
            for (i in cells.indices) roots += uf.find(i)
            if (roots.size > 1) loose += roots.size - 1
        }

        private fun pinLike(f: Frame, len: Double, edges: List<Edge>, self: Edge, taken: MutableList<DoubleArray>, zr: IntArray, c: Double, kind: FlexiJoint): Boolean {
            // Jari-jari dibatasi jarak ke sisi lain & sendi lain agar tidak saling menabrak.
            var depth = MAX_R
            for (e in edges) {
                if (e === self) continue
                depth = min(depth, segDist(f.cx, f.cy, e) - c - 1.6)
            }
            for (t in taken) depth = min(depth, hypot(t[0] - f.cx, t[1] - f.cy) - t[2] - c - 1.6)
            val ok = pinJoint(f, len, depth, zr, c, kind, null)
            if (ok) taken += doubleArrayOf(f.cx, f.cy, joints.last().radius + c + 1.6)
            return ok
        }

        private fun segDist(x: Double, y: Double, e: Edge): Double {
            val dx = e.x1 - e.x0
            val dy = e.y1 - e.y0
            val l2 = dx * dx + dy * dy
            val t = if (l2 < 1e-12) 0.0 else (((x - e.x0) * dx + (y - e.y0) * dy) / l2).coerceIn(0.0, 1.0)
            return hypot(x - (e.x0 + t * dx), y - (e.y0 + t * dy))
        }

        private fun extents(island: Polygon, f: Frame): DoubleArray {
            var s0 = Double.MAX_VALUE; var s1 = -Double.MAX_VALUE
            var t0 = Double.MAX_VALUE; var t1 = -Double.MAX_VALUE
            for (p in island.coordinates) {
                val u = f.u(p.x, p.y); val v = f.v(p.x, p.y)
                s0 = min(s0, u); s1 = max(s1, u); t0 = min(t0, v); t1 = max(t1, v)
            }
            return doubleArrayOf(s0, s1, t0, t1)
        }

        private fun toWorld(f: Frame, pts: List<DoubleArray>): Polygon {
            val cs = pts.map { val u = snap(it[0]); val v = snap(it[1]); f.c(u, v).let { c -> Coordinate(snap(c.x), snap(c.y)) } }
            return geo.gf.createPolygon((cs + Coordinate(cs[0])).toTypedArray())
        }

        private fun snap(x: Double) = Math.round(x * 1e4) / 1e4

        /** Ubin di koordinat lokal (u sepanjang sumbu) yang menutupi kotak [box]. */
        private fun tiles(tile: FlexiTile, nu: Int, nv: Int, box: DoubleArray): List<List<DoubleArray>> {
            val (s0, s1, t0, t1) = box.toList()
            val lu = s1 - s0
            val lv = max(t1 - t0, 1.0)
            val out = ArrayList<List<DoubleArray>>()
            fun q(vararg p: Double) = p.toList().chunked(2).map { doubleArrayOf(it[0], it[1]) }
            when (tile) {
                FlexiTile.SQUARE, FlexiTile.BRICK -> {
                    val su = lu / nu
                    val sv = lv / nv
                    for (j in -1..nv) for (i in -1..nu + 1) {
                        val off = if (tile == FlexiTile.BRICK && (j and 1) == 1) su / 2 else 0.0
                        val u0 = s0 + i * su - off
                        val v0 = t0 + j * sv
                        out += q(u0, v0, u0 + su, v0, u0 + su, v0 + sv, u0, v0 + sv)
                    }
                }
                FlexiTile.HEX -> {
                    val a = lu / (1.5 * nu + 0.5)
                    val hgt = sqrt(3.0) * a
                    for (i in -1..nu + 1) {
                        val cu = s0 + a + i * 1.5 * a
                        var j = -1
                        while (t0 + (j - 1) * hgt < t1 + hgt) {
                            val cv = t0 + j * hgt + if (i and 1 == 1) hgt / 2 else 0.0
                            out += List(6) { k -> val t = PI / 3 * k; doubleArrayOf(cu + a * cos(t), cv + a * sin(t)) }
                            j++
                        }
                    }
                }
                FlexiTile.DIAMOND -> {
                    val d = lu / nu
                    val rows = ceil(lv / d).toInt() + 1
                    for (j in -1..rows) for (i in -1..nu + 1) for (h in 0..1) {
                        val cu = s0 + i * d + h * d / 2
                        val cv = t0 + j * d + h * d / 2
                        out += q(cu - d / 2, cv, cu, cv - d / 2, cu + d / 2, cv, cu, cv + d / 2)
                    }
                }
                FlexiTile.TRIANGLE -> {
                    val a = lu / nu
                    val h = a * sqrt(3.0) / 2
                    val rows = ceil(lv / h).toInt() + 1
                    for (j in -1..rows) {
                        val y0 = t0 + j * h
                        val o0 = if (j and 1 == 1) a / 2 else 0.0
                        for (i in -2..nu + 1) {
                            val x = s0 + i * a + o0
                            out += q(x, y0, x + a, y0, x + a / 2, y0 + h)
                            out += q(x + a / 2, y0 + h, x + a, y0, x + 3 * a / 2, y0 + h)
                        }
                    }
                }
                FlexiTile.VORONOI -> {
                    val rnd = kotlin.random.Random(7)
                    val su = lu / nu
                    val sv = lv / nv
                    val sites = ArrayList<Coordinate>()
                    for (j in 0 until nv) for (i in 0 until nu) sites += Coordinate(s0 + (i + 0.5 + rnd.nextDouble(-0.3, 0.3)) * su, t0 + (j + 0.5 + rnd.nextDouble(-0.3, 0.3)) * sv)
                    val vb = VoronoiDiagramBuilder()
                    vb.setSites(sites)
                    vb.setClipEnvelope(Envelope(s0 - su, s1 + su, t0 - sv, t1 + sv))
                    val d = vb.getDiagram(geo.gf)
                    for (k in 0 until d.numGeometries) {
                        val cs = d.getGeometryN(k).coordinates
                        out += cs.dropLast(1).map { doubleArrayOf(it.x, it.y) }
                    }
                }
            }
            return out
        }

        // ---------------------------------------------------------------- kelopak radial

        fun radial(island: Polygon) {
            val cen = island.centroid.coordinate
            val rhoMax = island.coordinates.maxOf { hypot(it.x - cen.x, it.y - cen.y) }
            val m = o.density
            val rh = max(rhoMax * 0.32, 7.0)
            if (rhoMax < rh + 6) { reasons += "model terlalu kecil untuk kelopak"; return }
            val rows = o.segments
            val radii = List(rows + 1) { k -> if (k == rows) rhoMax + 3 else rh + (rhoMax - rh) * k / rows }
            val th0 = PI / 2
            fun pt(r: Double, i: Int) = doubleArrayOf(cen.x + r * cos(th0 + 2 * PI * i / m), cen.y + r * sin(th0 + 2 * PI * i / m))
            val id = Frame(0.0, 0.0, 1.0, 0.0)
            val cells = ArrayList<Polygon>()
            cells += toWorld(id, List(m) { pt(rh, it) })
            for (k in 0 until rows) for (i in 0 until m) cells += toWorld(id, listOf(pt(radii[k], i), pt(radii[k], i + 1), pt(radii[k + 1], i + 1), pt(radii[k + 1], i)))
            // Celah radial antar kelopak (tanpa sendi) + sendi di tali busur hub→kelopak & kelopak→kelopak.
            val radialLines = List(m) { i -> listOf(pt(rh, i), pt(rhoMax + 3, i)) }
            val zone = geo.offset(island, 1.0)
            static += geo.inter(s.lines(id, radialLines, max(o.visualGap, 1.0)), zone)
            val chords = ArrayList<Edge>()
            for (k in 0 until rows) for (i in 0 until m) {
                val a = if (k == 0) 0 else 1 + (k - 1) * m + i
                val b = 1 + k * m + i
                val p0 = pt(radii[k], i)
                val p1 = pt(radii[k], i + 1)
                val seg = geo.inter(geo.gf.createLineString(arrayOf(Coordinate(p0[0], p0[1]), Coordinate(p1[0], p1[1]))), island)
                var best: LineString? = null
                for (q in 0 until seg.numGeometries) { val g = seg.getGeometryN(q) as? LineString ?: continue; if (best == null || g.length > best.length) best = g }
                val pc = best ?: continue
                if (pc.length < 1.5) continue
                chords += Edge(a, b, pc.startPoint.x, pc.startPoint.y, pc.endPoint.x, pc.endPoint.y)
            }
            if (o.joint != FlexiJoint.LIVING) {
                static += geo.inter(s.lines(id, chords.map { listOf(doubleArrayOf(it.x0, it.y0), doubleArrayOf(it.x1, it.y1)) }, max(o.visualGap, 0.3)), zone)
            }
            val uf = UnionFind(cells.size)
            val taken = ArrayList<DoubleArray>()
            for ((idx, e) in chords.withIndex()) {
                planned++
                val mx = (e.x0 + e.x1) / 2
                val my = (e.y0 + e.y1) / 2
                val d = hypot(mx - cen.x, my - cen.y).coerceAtLeast(1e-6)
                val f = Frame(mx, my, (mx - cen.x) / d, (my - cen.y) / d)
                val zr = zRange(mx, my)
                if (zr == null) { skipped++; continue }
                val c = clearance(idx)
                val ok = when {
                    o.joint == FlexiJoint.LIVING -> livingJoint(f, e.len, e.len / 2 + 0.3, zr, null)
                    o.joint == FlexiJoint.HINGE && !multi -> hingeJoint(f, e.len / 2, e.len / 2 + 0.3, zr, c)
                    else -> pinLike(f, e.len, chords, e, taken, zr, c, FlexiJoint.SNAP)
                }
                if (ok) uf.union(e.a, e.b) else skipped++
            }
            val roots = HashSet<Int>()
            for (i in cells.indices) if (geo.inter(cells[i], island).area > 4.0) roots += uf.find(i)
            if (roots.size > 1) loose += roots.size - 1
            if (info == null) info = FlexiPlanInfo(FlexiLayout.RADIAL, cen.x, cen.y, 1.0, 0.0, radii = radii.dropLast(1), sectors = m, explodeSpread = spread())
            for ((i, cell) in cells.withIndex()) {
                val cc = cell.centroid.coordinate
                val d = hypot(cc.x - cen.x, cc.y - cen.y)
                val ring = if (i == 0) 0 else 1 + (i - 1) / m
                val off = if (d < 1e-6) doubleArrayOf(0.0, 0.0) else doubleArrayOf((cc.x - cen.x) / d * ring, (cc.y - cen.y) / d * ring)
                regions += geo.inter(cell, zone) to off
            }
        }

        // ---------------------------------------------------------------- cincin konsentris

        fun rings(island: Polygon) {
            val cen = island.centroid.coordinate
            val rhoMax = island.coordinates.maxOf { hypot(it.x - cen.x, it.y - cen.y) }
            val f = Frame(cen.x, cen.y, 1.0, 0.0)
            val slide = o.joint == FlexiJoint.SLIDE
            val made = ArrayList<Double>()
            for (k in 1 until o.segments) {
                planned++
                val c = clearance(k - 1)
                val hr = c * SQ2 + o.retention
                val rho = rhoMax * k / o.segments
                val gapNeed = 2 * hr + c * SQ2 + 1.2
                if (rho < gapNeed || rhoMax - rho < gapNeed || (made.isNotEmpty() && rho - made.last() < gapNeed)) {
                    skipped++; reasons += "cincin terlalu sempit (perlu ±${fmt(gapNeed)} mm per cincin)"; continue
                }
                val circle = geo.gf.createLineString(Array(97) { i -> val a = 2 * PI * i / 96; Coordinate(cen.x + rho * cos(a), cen.y + rho * sin(a)) })
                var i0 = -1; var i1 = -1
                for (i in 0 until n) if (!layers[i].isEmpty && layers[i].intersects(circle)) { if (i0 < 0) i0 = i; i1 = i }
                if (i0 < 0) { skipped++; continue }
                val zlo = zs[i0] - layerH / 2
                val zhi = zs[i1] + layerH / 2
                val hgt = zhi - zlo
                val t = if (slide) o.travel else 0.0
                val yr = if (slide) hr + 0.4 else hgt / 2
                if (hgt < 2 * hr + t + 1.2 || (slide && yr + hr + t + 0.8 > hgt)) {
                    skipped++; reasons += "terlalu pendek untuk alur cincin (perlu ±${fmt(2 * hr + t + 1.2)} mm)"; continue
                }
                features += RingCut(s, f, rho, zlo, zhi, hr, c, t, yr)
                joints += FlexiJointInfo(cen.x + rho, cen.y, 1.0, 0.0, o.joint, rho, c, zlo, zhi, islandIdx, joints.size)
                minWall = min(minWall, rho - (made.lastOrNull() ?: 0.0) - hr - c * SQ2)
                minRetention = min(minRetention, hr - c * SQ2)
                made += rho
            }
            if (made.isNotEmpty()) minWall = min(minWall, rhoMax - made.last() - hr0())
            if (info == null) info = FlexiPlanInfo(FlexiLayout.RINGS, cen.x, cen.y, 1.0, 0.0, radii = made)
        }

        private fun hr0() = o.clearance * SQ2 + o.retention

        // ---------------------------------------------------------------- pita lintang

        fun bands(island: Polygon) {
            val cen = island.centroid.coordinate
            val f = Frame(cen.x, cen.y, 1.0, 0.0)
            val zone = geo.offset(island, 1.0)
            val rad = DoubleArray(n) { i ->
                val l = geo.inter(layers[i], zone)
                if (l.isEmpty) 0.0 else l.coordinates.maxOf { hypot(it.x - cen.x, it.y - cen.y) }
            }
            val solid = (0 until n).filter { rad[it] > 0 }
            if (solid.size < 4) { reasons += "model terlalu tipis untuk pita"; return }
            val zmin = zs[solid.first()] - layerH / 2
            val zmax = zs[solid.last()] + layerH / 2
            val rhoMax = rad.max()
            val iEq = solid.filter { rad[it] >= rhoMax - 0.3 }.let { it[it.size / 2] }
            val zEq = zs[iEq]
            fun rAt(z: Double) = rad[(0 until n).minBy { abs(zs[it] - z) }]
            val c = o.clearance
            val cut = positions(o.segments, zmin, zmax, o.distribution)
            val cones = ArrayList<Double>()
            val bowls = ArrayList<Double>()
            val surf = ArrayList<Double>()
            for (k in 1 until o.segments) {
                planned++
                val zb = cut[k]
                val r = rAt(zb)
                if (r < 3.0) { skipped++; continue }
                if (zb < zEq) {
                    val a = zb + r
                    if (cones.isNotEmpty() && a - cones.last() < 2.0) { skipped++; reasons += "pita terlalu rapat"; continue }
                    cones += a
                } else {
                    val b = zb - r
                    if (bowls.isNotEmpty() && b - bowls.last() < 2.0) { skipped++; reasons += "pita terlalu rapat"; continue }
                    bowls += b
                }
                surf += zb
            }
            if (surf.isEmpty()) return
            features += BandsCut(s, f, cones.toDoubleArray(), bowls.toDoubleArray(), c, rhoMax)
            for ((k, zb) in surf.withIndex()) joints += FlexiJointInfo(cen.x + rAt(zb), cen.y, 1.0, 0.0, FlexiJoint.RING, rAt(zb), c, zb, zb, islandIdx, joints.size)
            // Pin pusat di tiap peralihan pita sepanjang sumbu.
            val l = cones.size
            fun bandAt(z: Double): Int { val i = cones.count { it < z }; return if (i < l) i else l + bowls.count { it < z } }
            val events = (cones.map { it to true } + bowls.map { it to false }).sortedBy { it.first }
                .filter { (z, _) -> z > zmin + 1 && z < zmax - 1 && bandAt(z - 0.01) != bandAt(z + 0.01) }
            var pins = 0
            for ((idx, ev) in events.withIndex()) {
                val (zt, cone) = ev
                val zNext = events.getOrNull(idx + 1)?.first ?: zmax
                val pn = 1.2
                val zh0 = zt + pn + c * SQ2 + 0.8
                var slope = min(c * SQ2 + o.retention, 1.5)
                while (slope >= c * SQ2 + 0.3 && zh0 + 2 * slope + pn - 0.6 + c * SQ2 + 0.8 > zNext) slope -= 0.1
                val zp0 = if (cone) zt - (pn + c * SQ2) - 0.2 else zt - 0.6
                val ok = slope >= c * SQ2 + 0.3 && (zp0..(zh0 + 2 * slope)).let { range ->
                    (0 until n).filter { zs[it] in range }.all { inside(it, cen.x, cen.y) }
                }
                if (!ok) continue
                features += AxisPin(s, f, zp0, zh0, pn, slope, 0.6, c)
                minRetention = min(minRetention, slope - c * SQ2)
                pins++
            }
            if (pins < events.size) {
                loose += events.size - pins
                notes += "${events.size - pins} pita tidak terkunci pin pusat (sumbu berlubang/terlalu tipis); pita tetap tertahan bentuk kerucut tetapi bisa terangkat."
            }
            minWall = min(minWall, ((1 until cut.size).minOf { cut[it] - cut[it - 1] }) / SQ2 - c * SQ2)
            if (info == null) info = FlexiPlanInfo(FlexiLayout.BANDS, cen.x, cen.y, 1.0, 0.0, radii = listOf(rhoMax), bands = surf, cones = cones.toList(), bowls = bowls.toList())
        }

        // ---------------------------------------------------------------- spiral

        fun spiral(island: Polygon) {
            val cen = island.centroid.coordinate
            val rhoMax = island.coordinates.maxOf { hypot(it.x - cen.x, it.y - cen.y) }
            val r0 = max(3.0, 0.12 * rhoMax)
            val arms = o.density.coerceIn(1, 3)
            val gap = max(o.visualGap, 0.4)
            var turns = o.segments
            while (turns > 1 && (rhoMax - r0) / turns / arms - gap < 1.2) turns--
            val pitch = (rhoMax - r0) / turns
            val ribbon = pitch / arms - gap
            if (ribbon < 1.2) { reasons += "model terlalu kecil untuk spiral"; return }
            if (turns < o.segments) notes += "Putaran spiral dikurangi menjadi $turns agar pita ≥1,2 mm."
            val f = Frame(cen.x, cen.y, 1.0, 0.0)
            val lines = List(arms) { a ->
                val pts = ArrayList<DoubleArray>()
                var th = 0.0
                while (true) {
                    val r = r0 + pitch * th / (2 * PI)
                    val ang = th + 2 * PI * a / arms
                    pts += doubleArrayOf(r * cos(ang), r * sin(ang))
                    if (r > rhoMax + 2) break
                    th += min(0.2, 1.5 / max(r, 1.0))
                }
                pts
            }
            static += geo.inter(s.lines(f, lines, gap), geo.offset(island, 1.0))
            planned += 1
            joints += FlexiJointInfo(cen.x, cen.y, 1.0, 0.0, FlexiJoint.LIVING, r0, 0.0, zs[0], zs[n - 1], islandIdx, joints.size)
            minWall = min(minWall, ribbon)
            if (info == null) info = FlexiPlanInfo(FlexiLayout.SPIRAL, cen.x, cen.y, 1.0, 0.0, radii = listOf(r0, rhoMax), sectors = arms, bands = listOf(pitch, turns.toDouble()))
        }

        // ---------------------------------------------------------------- permukaan, rakit, validasi

        fun surfaceCut(footprint: Geometry): SurfaceCut {
            val main = geo.polygons(footprint).maxBy { it.area }
            val dir = axisOf(main, o.axis)
            val cen = main.centroid.coordinate
            val f = Frame(cen.x, cen.y, dir[0], dir[1])
            val box = extents(footprint as? Polygon ?: main, f)
            val env = footprint.envelopeInternal
            val rhoMax = hypot(env.width, env.height) / 2 + 2
            val solid = (0 until n).filter { !layers[it].isEmpty }
            return SurfaceCut(
                geo, s, layers, zs, o.surface, o.surfaceDepth, max(o.visualGap, 0.3), f, rhoMax, box,
                zs[solid.first()], zs[solid.last()],
            )
        }

        private fun spread() = 2 * (maxJointR + o.clearance) + 3

        fun explode(): Explode? {
            if (!multi || regions.isEmpty() || joints.isEmpty()) return null
            val sp = spread()
            val scaled = regions.map { (g, off) -> g to doubleArrayOf(off[0] * sp, off[1] * sp) }
            val env = Envelope()
            for ((g, off) in scaled) {
                if (g.isEmpty) continue
                val e = g.envelopeInternal
                env.expandToInclude(e.minX + off[0], e.minY + off[1])
                env.expandToInclude(e.maxX + off[0], e.maxY + off[1])
            }
            if (env.minX < 1.0 || env.minY < 1.0 || env.maxX > ctx.buildX - 1.0 || env.maxY > ctx.buildY - 1.0) {
                notes += "Mode rakit: bagian yang dipisah tidak muat di plat, jadi dicetak tetap di tempat (sendi snap). Perkecil skala untuk memisahkan."
                return null
            }
            val pf = PreparedGeometryFactory()
            return Explode(scaled.filter { !it.first.isEmpty }.map { pf.create(it.first) to it.second })
        }

        fun checks(): List<FlexiCheck> {
            val out = ArrayList<FlexiCheck>()
            fun ok(t: String, d: String) { out += FlexiCheck(FlexiCheck.Level.OK, t, d) }
            fun warn(t: String, d: String) { out += FlexiCheck(FlexiCheck.Level.WARN, t, d) }
            fun fail(t: String, d: String) { out += FlexiCheck(FlexiCheck.Level.FAIL, t, d) }
            val jl = if (multi) FlexiJoint.SNAP else o.joint
            val why = if (reasons.isEmpty()) "" else " (${reasons.joinToString("; ")})"
            if (joints.isEmpty()) fail("Sendi", "Tidak ada sendi yang muat$why.")
            else if (skipped > 0) warn("Sendi", "${joints.size} dari $planned sendi dibuat; $skipped dilewati$why.")
            else ok("Sendi", "${joints.size} sendi ${jl.label} dibuat.")
            val lw = ctx.lineWidth
            if (minWall < Double.MAX_VALUE) {
                if (minWall < 2 * lw - 1e-6) warn("Tebal dinding sendi", "Tertipis ${fmt(minWall)} mm < 2 garis (${fmt(2 * lw)} mm); bisa rapuh atau tidak tercetak.")
                else ok("Tebal dinding sendi", "Tertipis ${fmt(minWall)} mm ≥ 2 garis nozzle (${fmt(2 * lw)} mm).")
            }
            val range = jl.range
            if (o.calibration) ok("Celah mekanis", "Kupon kalibrasi: celah tiap sendi 0,20 → ${fmt(clearance(planned - 1))} mm berurutan.")
            else if (jl != FlexiJoint.LIVING) {
                if (o.clearance < range.start - 1e-6) warn("Celah mekanis", "${fmt(o.clearance)} mm lebih rapat dari rentang awal ${jl.table} ${fmt(range.start)}–${fmt(range.endInclusive)} mm: sendi bisa menyatu.")
                else if (o.clearance > range.endInclusive + 1e-6) warn("Celah mekanis", "${fmt(o.clearance)} mm lebih longgar dari rentang awal ${jl.table} ${fmt(range.start)}–${fmt(range.endInclusive)} mm: sendi goyang/mudah lepas.")
                else ok("Celah mekanis", "${fmt(o.clearance)} mm per sisi, dalam rentang awal ${jl.table} ${fmt(range.start)}–${fmt(range.endInclusive)} mm.")
                if (o.clearance * SQ2 < ctx.layerHeight - 1e-6) warn("Celah vertikal", "Celah di lereng 45° (${fmt(o.clearance * SQ2)} mm) lebih kecil dari tinggi layer ${fmt(ctx.layerHeight)} mm; perbesar celah atau turunkan layer.")
            }
            if (o.visualGap < 0.5 * ctx.nozzle) warn("Celah visual", "${fmt(o.visualGap)} mm sangat sempit untuk nozzle ${fmt(ctx.nozzle)} mm; garis potong bisa tertutup.")
            else ok("Celah visual", "Garis potong ${fmt(o.visualGap)} mm (terpisah dari celah mekanis).")
            if (minRetention < Double.MAX_VALUE) {
                if (minRetention < 0.3) warn("Retensi", "Penahan tersempit ${fmt(minRetention)} mm: bagian bisa lepas saat ditarik. Naikkan retensi atau perbesar model.")
                else ok("Retensi", "Penahan tersempit ${fmt(minRetention)} mm: bagian terkunci (captive).")
            }
            if (loose > 0) warn("Bagian terlepas", "$loose bagian tidak tersambung sendi dan akan lepas setelah dicetak.")
            else if (o.layout != FlexiLayout.SPIRAL) ok("Bagian terlepas", "Semua bagian tersambung sendi.")
            if (ctx.supports) fail("Support", "Matikan support: support bisa mengisi celah sendi sehingga sendi terkunci.")
            else ok("Support", "Sendi berlereng ≤45°, dicetak tanpa support.")
            if (ctx.layerHeight > 0.2 + 1e-6) warn("Tinggi layer", "Layer ${fmt(ctx.layerHeight)} mm: untuk sendi disarankan ≤0,2 mm.")
            when {
                ctx.material == FilamentCategory.FLEXIBLE && o.joint != FlexiJoint.LIVING && o.layout != FlexiLayout.SPIRAL ->
                    warn("Material", "TPU lentur: tambah celah 0,05–0,10 mm agar sendi tidak lengket.")
                o.joint == FlexiJoint.LIVING && ctx.material == FilamentCategory.PLA ->
                    warn("Material", "Living hinge PLA mudah patah setelah ditekuk berulang; pakai PETG/TPU/PP.")
                ctx.material != null -> ok("Material", "${ctx.material.short} cocok untuk ${if (o.joint == FlexiJoint.LIVING) "lembar lentur" else "sendi print-in-place"}.")
            }
            if (o.surface != FlexiSurface.NONE && o.surfaceDepth > 0.8) warn("Alur permukaan", "Kedalaman ${fmt(o.surfaceDepth)} mm bisa memotong dinding sendi di dekat permukaan.")
            if (o.printMode == FlexiPrintMode.MULTI_PART && !o.multiPartPossible()) warn("Mode cetak", "Mode rakit tidak tersedia untuk ${o.layout.label}/${o.joint.label}; dicetak print-in-place.")
            notes.forEach { warn("Catatan", it) }
            return out
        }

        fun note(checks: List<FlexiCheck>): String = buildString {
            append("Flexi: ${o.preset.label} — ")
            if (o.layout == FlexiLayout.SPIRAL) append("spiral pegas ${info?.bands?.getOrNull(1)?.toInt() ?: o.segments} putaran")
            else append("${joints.size} sendi ${(if (multi) FlexiJoint.SNAP else o.joint).label}")
            val modelCount = joints.map { it.island }.distinct().size
            if (modelCount > 1) append(" pada $modelCount model")
            append(if (multi) " (mode rakit" else " (print-in-place")
            if (o.joint != FlexiJoint.LIVING) append(", celah ${fmt(o.clearance)} mm")
            append("), gerak ${o.motion.label}.")
            val warns = checks.count { it.level != FlexiCheck.Level.OK }
            if (warns > 0) append(" Validasi: $warns peringatan — lihat panel Flexi.")
            if (!multi && o.layout != FlexiLayout.SPIRAL && o.joint != FlexiJoint.LIVING) append(" Setelah dicetak, gerakkan perlahan tiap sendi agar lepas.")
        }
    }
}

private fun fmt(v: Double) = String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.').replace('.', ',')

/** Posisi batas [count] bagian di antara [a]..[b] menurut distribusi. */
internal fun positions(count: Int, a: Double, b: Double, d: FlexiDistribution): DoubleArray {
    val w = DoubleArray(count) { i ->
        when (d) {
            FlexiDistribution.EVEN -> 1.0
            FlexiDistribution.TAPER -> 0.85.pow(i)
            FlexiDistribution.CENTER -> 1.5 - sin(PI * (i + 0.5) / count)
        }
    }
    val sum = w.sum()
    val out = DoubleArray(count + 1)
    out[0] = a
    for (i in 0 until count) out[i + 1] = out[i] + (b - a) * w[i] / sum
    out[count] = b
    return out
}

/** Arah memanjang (vektor satuan XY). */
internal fun axisOf(footprint: Geometry, axis: FlexiAxis): DoubleArray = when (axis) {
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
            var dx = (b.x - a.x) / l
            var dy = (b.y - a.y) / l
            // Sumbu hampir lurus X/Y dibulatkan; arah tetap (kiri → kanan / depan → belakang).
            if (abs(dx) > 0.999) { dx = 1.0; dy = 0.0 } else if (abs(dy) > 0.999) { dx = 0.0; dy = 1.0 }
            if (dx < -1e-9 || (abs(dx) < 1e-9 && dy < 0)) { dx = -dx; dy = -dy }
            doubleArrayOf(dx, dy)
        }
    }
}
