package com.filatune.k2.backend.slicer

import org.locationtech.jts.geom.Geometry
import kotlin.math.ceil
import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Warna bagian dalam model untuk Pisah per warna, dihitung dalam 3D: setiap titik di dalam model mengikuti warna
 * permukaan terlihat terdekat (jarak 3D, bukan per irisan). Karena satu medan jarak 3D dipakai semua layer, batas antar
 * warna di layer berurutan bergeser sedikit demi sedikit, jadi bidang sambungan halus dan tidak bertangga atau bergerigi.
 *
 * - Jarak tiap warna ke permukaannya dihitung dengan transformasi jarak Euclid tepat (Felzenszwalb) di kisi kubus.
 *   Permukaan dalam (bidang tempel benda yang saling tumpang, sisi mata yang terbenam) tidak dihitung.
 * - Pulau layer yang seluruh tepinya satu warna (sabuk, alas, kaki) utuh menjadi warna itu dan ikut menjadi sumber
 *   jarak, jadi di antara dua pulau seperti itu bidang sambungan rata dan peralihannya halus.
 * - Bercak warna kecil (mata, kancing) hanya menjangkau ke dalam sedalam ±[REACH] × ukurannya dan kalah bila jaraknya
 *   seri; warna dengan permukaan terluas (alas) mengisi sisanya.
 * - Tiap layer: kontur nol dari selisih jarak diambil dengan marching squares (titik potong diinterpolasi), sehingga
 *   batas warna berupa garis halus, bukan tepi sel kisi.
 */
internal class ColorField private constructor(
    private val tools: Int,
    private val base: Int,
    private val c: Double,
    private val x0: Double,
    private val y0: Double,
    private val z0: Double,
    private val w: Int,
    private val h: Int,
    private val d: Int,
    /** Skor tiap warna per simpul (mm × 100); null = warna tidak ada. Makin kecil makin dekat. */
    private val score: Array<ShortArray?>,
    /** Per layer, per pulau penampang: alat pemilik utuh (tepi satu warna), −1 = ikut medan. */
    private val owners: Array<IntArray?>,
) {
    /**
     * Daerah tiap alat di layer [layer] (tinggi tengah [z]) di dalam penampang [slice] yang sama dengan saat [build]:
     * penampang terbagi habis (warna alas mengambil sisanya). Pulau yang seluruh tepinya satu warna (sabuk, alas, kaki
     * satu warna) utuh menjadi warna itu; pulau bertepi campuran mengikuti medan 3D. Null bila medan tidak bisa dipakai.
     */
    fun regions(layer: Int, z: Double, slice: Geometry, geo: Geo): Array<Geometry>? {
        val out = Array<Geometry>(tools) { geo.empty }
        if (slice.isEmpty) return out
        val present = (0 until tools).filter { score[it] != null }
        if (present.isEmpty()) return null
        if (present.size == 1) { out[present[0]] = slice; return out }
        val own = owners.getOrNull(layer)
        if (own != null && own.size != slice.numGeometries) return null
        val mixed = ArrayList<Geometry>()
        for (g in 0 until slice.numGeometries) {
            val island = slice.getGeometryN(g)
            if (island.isEmpty) continue
            val t = own?.get(g) ?: -1
            if (t in 0 until tools) out[t] = geo.union(out[t], island) else mixed += island
        }
        if (mixed.isEmpty()) return out
        val rest = if (mixed.size == slice.numGeometries) slice else geo.gf.buildGeometry(mixed).union()
        val inner = field(z, rest, present, geo) ?: return null
        for (t in 0 until tools) if (!inner[t].isEmpty) out[t] = geo.union(out[t], inner[t])
        return out
    }

    private fun field(z: Double, slice: Geometry, present: List<Int>, geo: Geo): Array<Geometry>? {
        val out = Array<Geometry>(tools) { geo.empty }
        val e = slice.envelopeInternal
        val ix0 = max(0, floor((e.minX - x0) / c).toInt() - 1)
        val iy0 = max(0, floor((e.minY - y0) / c).toInt() - 1)
        val ix1 = min(w - 1, ceil((e.maxX - x0) / c).toInt() + 1)
        val iy1 = min(h - 1, ceil((e.maxY - y0) / c).toInt() + 1)
        val sw = ix1 - ix0 + 1
        val sh = iy1 - iy0 + 1
        if (sw < 2 || sh < 2) return null
        val zf = ((z - z0) / c).coerceIn(0.0, (d - 1).toDouble())
        val k0 = min(floor(zf).toInt(), max(0, d - 2))
        val k1 = min(k0 + 1, d - 1)
        val wz = (zf - k0).coerceIn(0.0, 1.0)
        // Skor tiap warna di simpul layer ini (interpolasi antar bidang kisi).
        val s = Array(tools) { t ->
            val sc = score[t] ?: return@Array null
            FloatArray(sw * sh) { q ->
                val ix = ix0 + q % sw; val iy = iy0 + q / sw
                val a = sc[(k0 * h + iy) * w + ix].toInt() and 0xFFFF
                val b = sc[(k1 * h + iy) * w + ix].toInt() and 0xFFFF
                ((a + (b - a) * wz) / SCALE).toFloat()
            }
        }
        var taken: Geometry = geo.empty
        val outline = slice.boundary
        for (t in present) {
            if (t == base) continue
            val st = s[t]!!
            // g < 0: warna t paling dekat.
            val g = FloatArray(sw * sh) { q ->
                var other = Float.MAX_VALUE
                for (u in present) if (u != t) other = min(other, s[u]!![q])
                st[q] - other
            }
            if (g.none { it < 0f }) continue
            val rings = contours(g, sw, sh, ix0, iy0)
            if (rings.isEmpty()) continue
            val poly = runCatching { PolygonBuilder.build(rings, geo.gf, CONTOUR_TOL) }.getOrNull() ?: continue
            if (poly.isEmpty) continue
            var mine = geo.diff(geo.inter(poly, slice), taken)
            if (mine.isEmpty) continue
            // Bintik kecil di dalam (tidak menyentuh tepi luar) hanyalah derau jarak seri: ikut warna alas.
            if (mine.numGeometries > 1 || mine.area < SPECK) {
                val keep = (0 until mine.numGeometries).map { mine.getGeometryN(it) }.filter { p ->
                    p.area >= SPECK || p.isWithinDistance(outline, ON_EDGE)
                }
                if (keep.size < mine.numGeometries) mine = if (keep.isEmpty()) geo.empty else geo.gf.buildGeometry(keep).union()
                if (mine.isEmpty) continue
            }
            out[t] = mine
            taken = geo.union(taken, mine)
        }
        val baseTool = if (score[base] != null) base else present.first()
        out[baseTool] = geo.union(out[baseTool], geo.diff(slice, taken))
        return out
    }

    /**
     * Marching squares: kontur tertutup daerah g < 0 (di luar kisi dianggap positif). Kulit luar berlawanan jarum jam,
     * lubang searah jarum jam (sesuai [PolygonBuilder]). Pelana diputus dengan nilai tengah sel.
     */
    private fun contours(g: FloatArray, sw: Int, sh: Int, ix0: Int, iy0: Int): List<Ring> {
        fun v(ix: Int, iy: Int): Float = if (ix < 0 || iy < 0 || ix >= sw || iy >= sh) 1f else g[iy * sw + ix]
        // Id tepi kisi (termasuk bingkai luar): tepi mendatar (ix,iy)-(ix+1,iy) dan tegak (ix,iy)-(ix,iy+1).
        val gw = sw + 2
        fun hEdge(ix: Int, iy: Int) = ((iy + 1) * gw + (ix + 1)) * 2
        fun vEdge(ix: Int, iy: Int) = ((iy + 1) * gw + (ix + 1)) * 2 + 1
        val next = HashMap<Int, Int>()
        val point = HashMap<Int, DoubleArray>()
        fun cross(id: Int, ax: Int, ay: Int, bx: Int, by: Int) {
            if (point.containsKey(id)) return
            val ga = v(ax, ay).toDouble(); val gb = v(bx, by).toDouble()
            val f = (ga / (ga - gb)).coerceIn(0.0, 1.0)
            point[id] = doubleArrayOf(
                x0 + (ix0 + ax + (bx - ax) * f) * c,
                y0 + (iy0 + ay + (by - ay) * f) * c,
            )
        }
        fun seg(a: Int, b: Int) { next[a] = b }
        for (iy in -1 until sh) for (ix in -1 until sw) {
            val bl = v(ix, iy) < 0f
            val br = v(ix + 1, iy) < 0f
            val tr = v(ix + 1, iy + 1) < 0f
            val tl = v(ix, iy + 1) < 0f
            val code = (if (bl) 1 else 0) or (if (br) 2 else 0) or (if (tr) 4 else 0) or (if (tl) 8 else 0)
            if (code == 0 || code == 15) continue
            val b = hEdge(ix, iy); val t = hEdge(ix, iy + 1)
            val l = vEdge(ix, iy); val r = vEdge(ix + 1, iy)
            if (bl != br) cross(b, ix, iy, ix + 1, iy)
            if (tl != tr) cross(t, ix, iy + 1, ix + 1, iy + 1)
            if (bl != tl) cross(l, ix, iy, ix, iy + 1)
            if (br != tr) cross(r, ix + 1, iy, ix + 1, iy + 1)
            // Arah: daerah dalam (g < 0) di kiri.
            when (code) {
                1 -> seg(l, b)
                2 -> seg(b, r)
                3 -> seg(l, r)
                4 -> seg(r, t)
                5 -> {
                    val mid = (v(ix, iy) + v(ix + 1, iy) + v(ix + 1, iy + 1) + v(ix, iy + 1)) / 4
                    if (mid < 0f) { seg(l, t); seg(r, b) } else { seg(l, b); seg(r, t) }
                }
                6 -> seg(b, t)
                7 -> seg(l, t)
                8 -> seg(t, l)
                9 -> seg(t, b)
                10 -> {
                    val mid = (v(ix, iy) + v(ix + 1, iy) + v(ix + 1, iy + 1) + v(ix, iy + 1)) / 4
                    if (mid < 0f) { seg(b, l); seg(t, r) } else { seg(b, r); seg(t, l) }
                }
                11 -> seg(t, r)
                12 -> seg(r, l)
                13 -> seg(r, b)
                14 -> seg(b, l)
            }
        }
        val rings = ArrayList<Ring>()
        val used = HashSet<Int>()
        for (startId in next.keys) {
            if (startId in used) continue
            val xy = DoubleList()
            var cur = startId
            var guard = 0
            while (cur !in used) {
                used += cur
                val p = point[cur] ?: break
                xy.add(p[0]); xy.add(p[1])
                cur = next[cur] ?: break
                if (++guard > next.size + 1) break
            }
            if (xy.size >= 6) rings += Ring(xy.toArray())
        }
        return rings
    }

    companion object {
        private const val SCALE = 100.0
        private const val MAX_SCORE = 650.0
        /** Tambahan relatif jarak bercak warna kecil (lihat [build]). */
        private const val TIE_BIAS = 0.15
        /** Jarak titik rantai warna ke pulau yang masih dianggap di tepinya (mm). */
        private const val ON_EDGE = 0.1
        /** Pulau warna di dalam yang lebih kecil dari ini (mm²) dianggap derau. */
        private const val SPECK = 1.0
        /** Label benih pulau utuh (tanpa batas jangkauan). */
        private const val WHOLE = -2
        /** Segitiga dengan |nz| ≥ ini dianggap permukaan datar (atas/bawah). */
        private const val FLAT_NZ = 0.5
        /** Permukaan datar berwarna lain sedekat ini (mm, tegak) membatalkan pemilik utuh pulau. */
        private const val FLAT_NEAR = 2.0
        /** Jarak uji sisi permukaan (× sel) untuk mengenali permukaan dalam. */
        private const val PROBE = 0.6
        /** Bercak warna menjangkau ke dalam sejauh REACH × ukurannya (akar luas), paling sedikit MIN_REACH mm. */
        const val REACH = 0.6
        const val MIN_REACH = 2.0
        /** Bercak sebesar ini (mm) atau lebih tidak dibatasi jangkauannya. */
        const val FREE_PATCH = 30.0
        /** Kemiringan skor di luar jangkauan: warna lain segera menang. */
        private const val PENALTY = 50.0
        private const val CONTOUR_TOL = 0.03
        private const val MAX_NODES = 2_500_000
        private const val MAX_SCORE_CELLS = 10_000_000
        private const val INF = 1e20

        /**
         * Bangun medan dari [mesh] (segitiga sudah per warna, termasuk sub-segitiga cat) dengan alat tiap segitiga
         * [toolOf]. Ukuran sel menyesuaikan batas jumlah simpul; paling halus [minCell] mm.
         */
        fun build(
            mesh: Mesh, toolOf: (Int) -> Int, tools: Int, minCell: Double,
            slices: Array<Geometry?>, cuts: Array<ToolCut?>, bottoms: DoubleArray, tops: DoubleArray,
            geo: Geo, cancelled: () -> Boolean,
        ): ColorField? {
            val b = mesh.bounds
            val pad = 2.0
            val vol = (b.sizeX + 2 * pad) * (b.sizeY + 2 * pad) * (b.sizeZ + 2 * pad)
            // Satu larik skor per warna: makin banyak warna, kisi makin kasar supaya memori tetap terbatas.
            val maxNodes = min(MAX_NODES, MAX_SCORE_CELLS / max(1, tools))
            val c = max(minCell, cbrt(vol / maxNodes) * 1.02)
            val x0 = b.minX - pad; val y0 = b.minY - pad; val z0 = b.minZ - pad
            val w = ceil((b.sizeX + 2 * pad) / c).toInt() + 1
            val h = ceil((b.sizeY + 2 * pad) / c).toInt() + 1
            val d = ceil((b.sizeZ + 2 * pad) / c).toInt() + 1
            val nodes = w * h * d
            val tris = mesh.tris
            val nt = tris.size / 9
            // Bercak warna: segitiga satu alat yang bersambung lewat titik sudut yang sama.
            val toolT = IntArray(nt) { toolOf(it) }
            val uf = UnionFind(nt)
            val firstAt = HashMap<Long, Int>(nt * 2)
            for (t in 0 until nt) for (q in 0..2) {
                val o = t * 9 + q * 3
                val key = (java.lang.Float.floatToIntBits(tris[o]).toLong() * 73856093L) xor
                    (java.lang.Float.floatToIntBits(tris[o + 1]).toLong() * 19349663L) xor
                    (java.lang.Float.floatToIntBits(tris[o + 2]).toLong() * 83492791L) xor toolT[t].toLong()
                val f = firstAt.putIfAbsent(key, t)
                if (f != null && toolT[f] == toolT[t]) uf.union(f, t)
            }
            if (cancelled()) return null
            // Isi model per simpul (dari penampang layer, benda yang saling tumpang sudah digabung). Permukaan dalam
            // (bidang tempel dua benda, sisi bola mata yang terbenam) tidak terlihat, jadi tidak ikut menentukan warna.
            val solid = solidMask(slices, bottoms, tops, x0, y0, z0, c, w, h, d, cancelled) ?: return null
            fun solidAt(x: Double, y: Double, z: Double): Boolean {
                val ix = ((x - x0) / c).roundToInt(); val iy = ((y - y0) / c).roundToInt(); val iz = ((z - z0) / c).roundToInt()
                if (ix !in 0 until w || iy !in 0 until h || iz !in 0 until d) return false
                return solid[(iz * h + iy) * w + ix]
            }
            val step = c * 0.5
            /** Titik sampel segitiga [t] yang terlihat (bukan permukaan dalam); hasil = jumlah semua titik sampel. */
            fun samples(t: Int, visit: (Double, Double, Double) -> Unit): Int {
                val o = t * 9
                val ax = tris[o].toDouble(); val ay = tris[o + 1].toDouble(); val az = tris[o + 2].toDouble()
                val bx = tris[o + 3].toDouble(); val by = tris[o + 4].toDouble(); val bz = tris[o + 5].toDouble()
                val cx = tris[o + 6].toDouble(); val cy = tris[o + 7].toDouble(); val cz = tris[o + 8].toDouble()
                val ux = bx - ax; val uy = by - ay; val uz = bz - az
                val vx = cx - ax; val vy = cy - ay; val vz = cz - az
                var nnx = uy * vz - uz * vy; var nny = uz * vx - ux * vz; var nnz = ux * vy - uy * vx
                val nl = sqrt(nnx * nnx + nny * nny + nnz * nnz)
                if (nl < 1e-12) return 0
                nnx = nnx / nl * PROBE * c; nny = nny / nl * PROBE * c; nnz = nnz / nl * PROBE * c
                val longest = max(dist(ax, ay, az, bx, by, bz), max(dist(bx, by, bz, cx, cy, cz), dist(cx, cy, cz, ax, ay, az)))
                val k = max(1, ceil(longest / step).toInt())
                var all = 0
                for (i in 0..k) for (j in 0..(k - i)) {
                    val u = i.toDouble() / k; val vv = j.toDouble() / k; val ww = 1 - u - vv
                    val sx = ax * ww + bx * u + cx * vv
                    val sy = ay * ww + by * u + cy * vv
                    val sz = az * ww + bz * u + cz * vv
                    all++
                    // Di kedua sisinya ada isi model → permukaan dalam.
                    if (solidAt(sx + nnx, sy + nny, sz + nnz) && solidAt(sx - nnx, sy - nny, sz - nnz)) continue
                    visit(sx, sy, sz)
                }
                return all
            }
            // Luas terlihat tiap bercak dan alat (bagian yang terbenam tidak dihitung).
            val patchArea = HashMap<Int, Double>()
            val toolArea = DoubleArray(tools)
            for (t in 0 until nt) {
                val tool = toolT[t]
                if (tool !in 0 until tools) continue
                var seen = 0
                val all = samples(t) { _, _, _ -> seen++ }
                if (all == 0 || seen == 0) continue
                val a = triArea(tris, t) * seen / all
                patchArea.merge(uf.find(t), a, Double::plus)
                toolArea[tool] += a
            }
            if (cancelled()) return null
            val base = toolArea.indices.maxBy { toolArea[it] }
            val owners = islandOwners(tris, toolT, tools, slices, cuts, bottoms, tops, geo, cancelled) ?: return null
            val score = arrayOfNulls<ShortArray>(tools)
            val f = FloatArray(nodes)
            val lab = IntArray(nodes)
            for (tool in 0 until tools) {
                if (toolArea[tool] <= 0.0) continue
                if (cancelled()) return null
                f.fill(INF.toFloat())
                lab.fill(-1)
                // Benih: titik sampel di permukaan warna ini, nilai = jarak² (satuan sel) ke simpul terdekat.
                for (t in 0 until nt) {
                    if (toolT[t] != tool) continue
                    val patch = uf.find(t)
                    samples(t) { sx, sy, sz ->
                        val px = (sx - x0) / c
                        val py = (sy - y0) / c
                        val pz = (sz - z0) / c
                        val nx = px.roundToInt(); val ny = py.roundToInt(); val nz = pz.roundToInt()
                        if (nx in 0 until w && ny in 0 until h && nz in 0 until d) {
                            val idx = (nz * h + ny) * w + nx
                            val dd = ((px - nx) * (px - nx) + (py - ny) * (py - ny) + (pz - nz) * (pz - nz)).toFloat()
                            if (dd < f[idx]) { f[idx] = dd; lab[idx] = patch }
                        }
                    }
                }
                // Pulau layer yang seluruhnya warna ini ikut menjadi benih: di sekitarnya medan sudah condong ke warna
                // ini, jadi peralihan ke layer bertepi campuran tetap halus (tanpa anak tangga).
                val xs = DoubleList()
                for (layer in slices.indices) {
                    val own = owners[layer] ?: continue
                    val slice = slices[layer] ?: continue
                    val zf = ((bottoms[layer] + tops[layer]) / 2 - z0) / c
                    val k = zf.roundToInt()
                    if (k !in 0 until d) continue
                    val dz2 = ((zf - k) * (zf - k)).toFloat()
                    for (g in own.indices) {
                        if (own[g] != tool) continue
                        scan(slice.getGeometryN(g), x0, y0, c, w, h, xs) { ix, iy ->
                            val idx = (k * h + iy) * w + ix
                            if (dz2 < f[idx]) { f[idx] = dz2; lab[idx] = WHOLE }
                        }
                    }
                }
                if (cancelled()) return null
                if (!edt3(f, lab, w, h, d, cancelled)) return null
                for (q in 0 until nodes) {
                    val dist = sqrt(f[q].toDouble()) * c
                    val patch = lab[q]
                    val size = if (patch >= 0) sqrt(patchArea[patch] ?: 0.0) else 0.0
                    val free = tool == base || patch == WHOLE || size >= FREE_PATCH
                    // Bercak kecil: jangkauan terbatas, dan jarak seri (di bawah tonjolan mata, sama dekat ke tepi hitam
                    // dan putih di sekelilingnya) dimenangkan warna lain, jadi bagian kecil tidak melebar ke dalam. Di
                    // permukaannya sendiri (jarak 0) warna tetap sesuai cat.
                    val s = if (free) dist else {
                        val cap = max(MIN_REACH, REACH * size)
                        dist * (1 + TIE_BIAS) + if (dist > cap) (dist - cap) * PENALTY else 0.0
                    }
                    f[q] = min(MAX_SCORE, s).toFloat()
                }
                // Benih ada di simpul kisi, jadi jarak berderau setingkat sel: haluskan (≈ Gauss σ 1 sel).
                if (!blur(f, w, h, d, cancelled)) return null
                score[tool] = ShortArray(nodes) { q -> (f[q] * SCALE).toInt().coerceIn(0, 65535).toShort() }
            }
            return ColorField(tools, base, c, x0, y0, z0, w, h, d, score, owners)
        }

        /**
         * Pemilik utuh tiap pulau penampang: alat yang memiliki seluruh tepi pulau, asalkan tidak ada permukaan datar
         * (atas/bawah) berwarna lain di dekat layer itu di dalam pulau (tutup atas berwarna tetap menjadi kulit).
         */
        private fun islandOwners(
            tris: FloatArray, toolT: IntArray, tools: Int, slices: Array<Geometry?>, cuts: Array<ToolCut?>,
            bottoms: DoubleArray, tops: DoubleArray, geo: Geo, cancelled: () -> Boolean,
        ): Array<IntArray?>? {
            val n = slices.size
            // Segitiga datar per layer (dalam jarak FLAT_NEAR).
            val flats = Array(n) { IntList() }
            for (t in toolT.indices) {
                val o = t * 9
                val ux = (tris[o + 3] - tris[o]).toDouble(); val uy = (tris[o + 4] - tris[o + 1]).toDouble(); val uz = (tris[o + 5] - tris[o + 2]).toDouble()
                val vx = (tris[o + 6] - tris[o]).toDouble(); val vy = (tris[o + 7] - tris[o + 1]).toDouble(); val vz = (tris[o + 8] - tris[o + 2]).toDouble()
                val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
                val nl = sqrt(nx * nx + ny * ny + nz * nz)
                if (nl < 1e-12 || kotlin.math.abs(nz) < FLAT_NZ * nl) continue
                val zLo = min(tris[o + 2], min(tris[o + 5], tris[o + 8])) - FLAT_NEAR
                val zHi = max(tris[o + 2], max(tris[o + 5], tris[o + 8])) + FLAT_NEAR
                var a = firstLayerAbove(tops, zLo)
                while (a < n && bottoms[a] <= zHi) { flats[a].add(t); a++ }
            }
            val out = arrayOfNulls<IntArray>(n)
            for (layer in 0 until n) {
                if (cancelled()) return null
                val slice = slices[layer] ?: continue
                val cut = cuts[layer] ?: continue
                val own = IntArray(slice.numGeometries) { -1 }
                val chains = cut.chains
                for (g in own.indices) {
                    val island = slice.getGeometryN(g)
                    if (island.isEmpty) continue
                    var owner = -1
                    if (chains == null) {
                        owner = cut.single
                    } else {
                        for ((t, ch) in chains.withIndex()) {
                            if (ch == null) continue
                            val touches = ch.closed.any { r -> r.size > 0 && near(island, r.xy[0], r.xy[1], geo) } ||
                                ch.open.any { o -> o.size >= 2 && near(island, o[0], o[1], geo) }
                            if (!touches) continue
                            if (owner < 0) owner = t else if (owner != t) { owner = -1; break }
                        }
                    }
                    if (owner !in 0 until tools) continue
                    val fl = flats[layer]
                    var clash = false
                    for (q in 0 until fl.size) {
                        val t = fl[q]
                        if (toolT[t] == owner || toolT[t] !in 0 until tools) continue
                        val o = t * 9
                        val tri = geo.gf.createPolygon(
                            arrayOf(
                                org.locationtech.jts.geom.Coordinate(tris[o].toDouble(), tris[o + 1].toDouble()),
                                org.locationtech.jts.geom.Coordinate(tris[o + 3].toDouble(), tris[o + 4].toDouble()),
                                org.locationtech.jts.geom.Coordinate(tris[o + 6].toDouble(), tris[o + 7].toDouble()),
                                org.locationtech.jts.geom.Coordinate(tris[o].toDouble(), tris[o + 1].toDouble()),
                            ),
                        )
                        if (tri.envelopeInternal.intersects(island.envelopeInternal) && runCatching { island.intersects(tri) }.getOrDefault(true)) {
                            clash = true; break
                        }
                    }
                    if (!clash) own[g] = owner
                }
                out[layer] = own
            }
            return out
        }

        private fun firstLayerAbove(tops: DoubleArray, z: Double): Int {
            var lo = 0; var hi = tops.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (tops[m] < z) lo = m + 1 else hi = m }
            return lo
        }

        private fun near(island: Geometry, x: Double, y: Double, geo: Geo): Boolean =
            island.envelopeInternal.let { x >= it.minX - ON_EDGE && x <= it.maxX + ON_EDGE && y >= it.minY - ON_EDGE && y <= it.maxY + ON_EDGE } &&
                island.isWithinDistance(geo.gf.createPoint(org.locationtech.jts.geom.Coordinate(x, y)), ON_EDGE)

        /** Simpul kisi (ix, iy) di dalam poligon [g] (aturan genap-ganjil atas semua cincinnya). */
        private inline fun scan(g: Geometry, x0: Double, y0: Double, c: Double, w: Int, h: Int, xs: DoubleList, fill: (Int, Int) -> Unit) {
            val rings = ArrayList<org.locationtech.jts.geom.LineString>()
            for (p in 0 until g.numGeometries) {
                val poly = g.getGeometryN(p) as? org.locationtech.jts.geom.Polygon ?: continue
                rings += poly.exteriorRing
                for (r in 0 until poly.numInteriorRing) rings += poly.getInteriorRingN(r)
            }
            val e = g.envelopeInternal
            val iy0 = max(0, ceil((e.minY - y0) / c).toInt())
            val iy1 = min(h - 1, floor((e.maxY - y0) / c).toInt())
            for (iy in iy0..iy1) {
                val y = y0 + iy * c
                xs.clear()
                for (r in rings) {
                    val cs = r.coordinateSequence
                    for (q in 0 until cs.size() - 1) {
                        val ay = cs.getY(q); val by = cs.getY(q + 1)
                        if ((ay <= y) == (by <= y)) continue
                        val ax = cs.getX(q); val bx = cs.getX(q + 1)
                        xs.add(ax + (y - ay) / (by - ay) * (bx - ax))
                    }
                }
                if (xs.size < 2) continue
                val arr = xs.toArray().also { it.sort() }
                var q = 0
                while (q + 1 < arr.size) {
                    val c0 = max(0, ceil((arr[q] - x0) / c).toInt())
                    val c1 = min(w - 1, floor((arr[q + 1] - x0) / c).toInt())
                    for (ix in c0..c1) fill(ix, iy)
                    q += 2
                }
            }
        }

        /** Saring [1 2 1]/4 dua kali per sumbu. */
        private fun blur(f: FloatArray, w: Int, h: Int, d: Int, cancelled: () -> Boolean): Boolean {
            val n = max(w, max(h, d))
            val a = FloatArray(n)
            fun pass(len: Int, count: Int, index: (Int, Int) -> Int) {
                for (j in 0 until count) {
                    for (i in 0 until len) a[i] = f[index(j, i)]
                    repeat(2) {
                        var prev = a[0]
                        for (i in 0 until len) {
                            val cur = a[i]
                            val nxt = if (i + 1 < len) a[i + 1] else cur
                            a[i] = (prev + 2 * cur + nxt) / 4
                            prev = cur
                        }
                    }
                    for (i in 0 until len) f[index(j, i)] = a[i]
                }
            }
            pass(w, h * d) { j, i -> j * w + i }
            if (cancelled()) return false
            pass(h, w * d) { j, i -> val x = j % w; val z = j / w; (z * h + i) * w + x }
            if (cancelled()) return false
            pass(d, w * h) { j, i -> i * w * h + j }
            return !cancelled()
        }

        private fun dist(ax: Double, ay: Double, az: Double, bx: Double, by: Double, bz: Double): Double {
            val dx = ax - bx; val dy = ay - by; val dz = az - bz
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        private fun triArea(t: FloatArray, i: Int): Double {
            val o = i * 9
            val ux = (t[o + 3] - t[o]).toDouble(); val uy = (t[o + 4] - t[o + 1]).toDouble(); val uz = (t[o + 5] - t[o + 2]).toDouble()
            val vx = (t[o + 6] - t[o]).toDouble(); val vy = (t[o + 7] - t[o + 1]).toDouble(); val vz = (t[o + 8] - t[o + 2]).toDouble()
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            return sqrt(nx * nx + ny * ny + nz * nz) / 2
        }

        /** Transformasi jarak² Euclid 3D (satuan sel) di tempat, sekaligus label benih terdekat. */
        private fun edt3(f: FloatArray, lab: IntArray, w: Int, h: Int, d: Int, cancelled: () -> Boolean): Boolean {
            val n = max(w, max(h, d))
            val line = DoubleArray(n)
            val lineLab = IntArray(n)
            val outF = DoubleArray(n)
            val outLab = IntArray(n)
            val v = IntArray(n)
            val zz = DoubleArray(n + 1)
            fun pass(len: Int, count: Int, index: (Int, Int) -> Int) {
                for (j in 0 until count) {
                    var any = false
                    for (i in 0 until len) {
                        val q = index(j, i)
                        line[i] = f[q].toDouble(); lineLab[i] = lab[q]
                        if (line[i] < INF / 2) any = true
                    }
                    if (!any) continue
                    edt1(line, lineLab, len, outF, outLab, v, zz)
                    for (i in 0 until len) {
                        val q = index(j, i)
                        f[q] = outF[i].toFloat(); lab[q] = outLab[i]
                    }
                }
            }
            pass(w, h * d) { j, i -> j * w + i }
            if (cancelled()) return false
            pass(h, w * d) { j, i -> val x = j % w; val z = j / w; (z * h + i) * w + x }
            if (cancelled()) return false
            pass(d, w * h) { j, i -> i * w * h + j }
            return !cancelled()
        }

        /** Isi model di tiap simpul kisi, dari penampang layer terdekat (poligon gabungan, tanpa tumpang tindih). */
        private fun solidMask(
            slices: Array<Geometry?>, bottoms: DoubleArray, tops: DoubleArray,
            x0: Double, y0: Double, z0: Double, c: Double, w: Int, h: Int, d: Int, cancelled: () -> Boolean,
        ): BooleanArray? {
            val out = BooleanArray(w * h * d)
            if (slices.isEmpty()) return out
            val xs = DoubleList()
            for (k in 0 until d) {
                if (cancelled()) return null
                val z = z0 + k * c
                if (z < bottoms[0] || z > tops[tops.size - 1]) continue
                val layer = firstLayerAbove(tops, z).coerceAtMost(slices.size - 1)
                val slice = slices[layer] ?: continue
                scan(slice, x0, y0, c, w, h, xs) { ix, iy -> out[(k * h + iy) * w + ix] = true }
            }
            return out
        }

        /** Felzenszwalb–Huttenlocher 1D: out[q] = min_p (q − p)² + f[p], beserta label p terpilih. */
        private fun edt1(f: DoubleArray, fl: IntArray, n: Int, out: DoubleArray, outLab: IntArray, v: IntArray, z: DoubleArray) {
            var k = -1
            for (q in 0 until n) {
                if (f[q] >= INF / 2) continue
                if (k < 0) {
                    k = 0; v[0] = q; z[0] = -INF; z[1] = INF
                    continue
                }
                var s: Double
                while (true) {
                    val p = v[k]
                    s = ((f[q] + q.toDouble() * q) - (f[p] + p.toDouble() * p)) / (2.0 * q - 2.0 * p)
                    if (s <= z[k] && k > 0) k-- else break
                }
                if (s <= z[k]) {
                    // k == 0 dan parabola baru menutup yang lama sepenuhnya.
                    v[0] = q; z[0] = -INF; z[1] = INF
                } else {
                    k++
                    v[k] = q; z[k] = s; z[k + 1] = INF
                }
            }
            if (k < 0) {
                for (q in 0 until n) { out[q] = INF; outLab[q] = -1 }
                return
            }
            var j = 0
            for (q in 0 until n) {
                while (z[j + 1] < q) j++
                val p = v[j]
                out[q] = (q - p).toDouble() * (q - p) + f[p]
                outLab[q] = fl[p]
            }
        }
    }
}
