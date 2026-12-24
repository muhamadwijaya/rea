package com.filatune.k2.backend.slicer

import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.operation.union.UnaryUnionOp
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Arah lepas bagian (berlawanan dengan arah memasukkannya). */
enum class EntryDir(val dx: Int, val dy: Int, val dz: Int, val label: String) {
    RIGHT(1, 0, 0, "kanan"),
    LEFT(-1, 0, 0, "kiri"),
    BACK(0, 1, 0, "belakang"),
    FRONT(0, -1, 0, "depan"),
    UP(0, 0, 1, "atas"),
    DOWN(0, 0, -1, "bawah");

    val vertical get() = dz != 0

    val opposite: EntryDir get() = values().first { it.dx == -dx && it.dy == -dy && it.dz == -dz }
}

/** Jalan masuk satu bagian: arah lepas utamanya, isi yang dipindah agar bisa dimasukkan lurus, dan jumlah kepingnya. */
data class SplitEntry(
    val tool: Int,
    val dir: EntryDir,
    /** Isi (mm³) yang dipindah antar bagian agar keping bisa dimasukkan lurus. */
    val moved: Double,
    /** Luas permukaan luar (mm²) yang warnanya ikut berpindah (0 = tampak luar tidak berubah). */
    val visible: Double,
    /** Keping (bagian terpisah) dengan arah masuk sendiri-sendiri. */
    val pieces: Int,
    /** Arah lain yang dipakai keping lain (bila ada). */
    val otherDirs: Set<EntryDir>,
    /** Bagian ini memuat keping alas (dirakit pertama); [dir] berlaku untuk keping lainnya. */
    val base: Boolean = false,
)

/**
 * Jalan masuk bagian warna: keping (benda terpisah, juga dua keping satu warna) dirakit dari yang terbesar (alas) ke
 * yang terkecil. Setiap keping berikutnya harus bisa dimasukkan lurus ke rakitan sebelumnya dari salah satu dari 6 arah. Bila tidak ada arah yang
 * bebas (keping "terkunci", mis. bola mata yang terbenam lebih lebar dari lubangnya), dipilih arah dengan perubahan
 * paling sedikit lalu salah satu dari dua cara dipakai:
 * - **pangkas**: bagian keping yang terhalang (biasanya tersembunyi di dalam) diberikan ke bagian di sekitarnya, jadi
 *   keping menjadi colokan lurus searah jalan masuknya dan lubangnya pas;
 * - **jalur**: bagian lain yang menghalangi di depan keping diberikan ke keping, jadi keping punya jalan keluar lurus;
 * - **belah**: keping yang melingkari bagian lain (sabuk, cincin, kerah) dibelah dua, tiap belahan dimasukkan dari sisi
 *   berlawanan; warna luar tetap.
 * Pilihan dinilai dengan raster kasar (cepat); perubahan dilakukan tepat dengan poligon per layer. Penampang tetap
 * terbagi habis di antara bagian, jadi bagian tetap pas satu sama lain.
 */
internal class SplitEntries(
    private val geo: Geo,
    private val r: Array<Array<Geometry>>,
    private val tops: DoubleArray,
    private val bottoms: DoubleArray,
    bounds: Bounds,
    private val cancelled: () -> Boolean,
) {
    private val n = tops.size
    private val tools = r.size
    private val cell = max(MIN_CELL, max(bounds.sizeX, bounds.sizeY) / MAX_CELLS)
    private val x0 = bounds.minX - 1.0
    private val y0 = bounds.minY - 1.0
    private val w = ceil((bounds.sizeX + 2.0) / cell).toInt() + 1
    private val h = ceil((bounds.sizeY + 2.0) / cell).toInt() + 1
    private val stride = max(1, ceil(n / MAX_SAMPLES.toDouble()).toInt())
    private val samples = (0 until n step stride).toList()
    private val dzSample = stride * (tops.last() - bottoms.last()).coerceAtLeast(0.05)

    /** Keping: satu benda terpisah satu warna. [layers] selalu sama dengan bagian keping ini di [r]. */
    inner class Piece(val tool: Int, val layers: HashMap<Int, Geometry>, val volume: Double) {
        /** Nomor di [pieces] (tetap) dan urutan rakitnya. */
        var idx = -1
        var rank = Int.MAX_VALUE
        /** Arah lepas (null = alas) dan arah belahan kedua bila keping dibelah. */
        var dir: EntryDir? = null
        var second: EntryDir? = null
        /** Arah lepas yang bebas tanpa mengubah apa pun. */
        var free: Set<EntryDir> = emptySet()
        /** Arah yang sudah dipakai sambungan (pasak/kunci) keping ini. */
        var along: EntryDir? = null
        var moved = 0.0
        var visible = 0.0

        /** Sambungan boleh memakai arah lepas [d] untuk keping ini. */
        fun allows(d: EntryDir): Boolean {
            if (second != null) return false
            along?.let { return it == d }
            return d in free
        }
    }

    private var pieces: List<Piece> = emptyList()
    private val assembled = ArrayList<Piece>()
    private var placed = BooleanArray(0)

    /** Pemilik tiap sel di layer sampel: −1 = kosong, selain itu nomor keping. */
    private var owner: Array<ShortArray> = emptyArray()
    private var dirty = true

    fun run(progress: (Float) -> Unit): Boolean {
        val all = ArrayList<Piece>()
        for (t in 0 until tools) all += components(t)
        pieces = all.sortedByDescending { it.volume }.take(MAX_PIECES)
        pieces.forEachIndexed { k, p -> p.idx = k }
        placed = BooleanArray(pieces.size)
        if (pieces.size < 2 || pieces.all { it.tool == pieces[0].tool }) {
            pieces.forEachIndexed { k, p -> p.rank = k }
            return true
        }
        owner = Array(samples.size) { s -> rasterOwners(samples[s]) }
        dirty = false
        val adj = adjacency()
        pieces[0].rank = 0
        placed[0] = true
        assembled += pieces[0]
        for (k in 1 until pieces.size) {
            if (cancelled()) return false
            // Berikutnya: keping terbesar yang menyentuh rakitan (mis. alas – sabuk – tutup, bukan alas – tutup).
            val rest = pieces.filter { !placed[it.idx] }
            val p = rest.filter { q -> adj[q.idx].any { placed[it] } }.maxByOrNull { it.volume } ?: rest.maxBy { it.volume }
            p.rank = k
            if (dirty) { owner = Array(samples.size) { s -> rasterOwners(samples[s]) }; dirty = false }
            val score = score(p)
            val best = score.best(0)
            p.dir = best.dir
            if (best.cells == 0 && best.opt != SPLIT) {
                p.free = EntryDir.values().filter { d -> score.count[0][d.ordinal][TRIM] == 0 }.toSet() + best.dir
            } else {
                p.moved = apply(p, best)
                p.visible = best.visible
                if (best.opt == SPLIT) p.second = best.dir.opposite else p.free = setOf(best.dir)
                dirty = true
            }
            assembled += p
            placed[p.idx] = true
            progress(k.toFloat() / (pieces.size - 1))
        }
        return true
    }

    /** Urutan rakit (alat bagian alas pertama). */
    val baseTool: Int get() = pieces.firstOrNull()?.tool ?: -1

    /** Ringkasan jalan masuk per bagian (alat), memakai arah yang dipilih sambungan bila ada. */
    fun entries(): List<SplitEntry> = pieces.groupBy { it.tool }.mapNotNull { (tool, list) ->
        val base = list.any { it.dir == null }
        val moving = list.filter { it.dir != null }
        if (moving.isEmpty()) return@mapNotNull null
        val main = moving.maxBy { it.volume }
        val dirOf = { q: Piece -> q.along ?: q.dir!! }
        val others = moving.flatMap { listOfNotNull(dirOf(it), it.second) }.toSet() - dirOf(main)
        SplitEntry(
            tool, dirOf(main), moving.sumOf { it.moved }, moving.sumOf { it.visible },
            moving.size + moving.count { it.second != null }, others, base,
        )
    }

    /** Keping alat [tool] di layer [i] yang memuat titik (x, y). */
    fun pieceAt(tool: Int, i: Int, x: Double, y: Double): Piece? {
        if (i !in 0 until n) return null
        val pt = geo.gf.createPoint(Coordinate(x, y))
        return pieces.firstOrNull { p ->
            p.tool == tool && p.layers[i]?.let { g -> g.envelopeInternal.expandedContains(x, y) && g.distance(pt) < 0.05 } == true
        }
    }

    /**
     * Sambungan antara keping alat [a] di layer [ia] titik ([ax], [ay]) dan keping alat [b] di layer [ib] titik
     * ([bx], [by]): keping yang dirakit belakangan harus bisa dilepas menjauhi pasangannya, yaitu searah [dirB] bila itu
     * keping b atau berlawanan bila keping a. Hasil: keping itu dan arahnya, atau null bila tidak boleh.
     */
    fun joint(a: Int, ia: Int, ax: Double, ay: Double, b: Int, ib: Int, bx: Double, by: Double, dirB: EntryDir): Pair<Piece, EntryDir>? {
        val pa = pieceAt(a, ia, ax, ay) ?: return null
        val pb = pieceAt(b, ib, bx, by) ?: return null
        if (pa === pb) return null
        val late = if (pa.rank > pb.rank) pa else pb
        val d = if (late === pb) dirB else dirB.opposite
        return if (late.allows(d)) late to d else null
    }

    private fun org.locationtech.jts.geom.Envelope.expandedContains(x: Double, y: Double) =
        x >= minX - 0.1 && x <= maxX + 0.1 && y >= minY - 0.1 && y <= maxY + 0.1

    // ---------- Keping (komponen 3D) ----------

    /** Keping alat [p]: pulau-pulau yang bersambung dari layer ke layer. Keping sangat kecil diabaikan. */
    private fun components(p: Int): List<Piece> {
        val polys = ArrayList<Pair<Int, Polygon>>()
        val firstOf = IntArray(n + 1)
        for (i in 0 until n) {
            firstOf[i] = polys.size
            for (poly in geo.polygons(r[p][i])) if (poly.area >= 0.05) polys += i to poly
        }
        firstOf[n] = polys.size
        val uf = UnionFind(polys.size)
        for (i in 0 until n - 1) {
            for (a in firstOf[i] until firstOf[i + 1]) for (b in firstOf[i + 1] until firstOf[i + 2]) {
                val pa = polys[a].second; val pb = polys[b].second
                if (pa.envelopeInternal.intersects(pb.envelopeInternal) && pa.intersects(pb)) uf.union(a, b)
            }
        }
        val groups = LinkedHashMap<Int, HashMap<Int, ArrayList<Geometry>>>()
        for ((k, pair) in polys.withIndex()) groups.getOrPut(uf.find(k)) { HashMap() }.getOrPut(pair.first) { ArrayList() } += pair.second
        return groups.values.map { m ->
            val layers = HashMap<Int, Geometry>()
            var v = 0.0
            for ((i, list) in m) {
                val g = if (list.size == 1) list[0] else geo.gf.createMultiPolygon(list.map { it as Polygon }.toTypedArray())
                layers[i] = g
                v += g.area * (tops[i] - bottoms[i])
            }
            Piece(p, layers, v)
        }.filter { it.volume >= MIN_PIECE }
    }

    // ---------- Penilaian raster ----------

    private class Choice(val dir: EntryDir, val opt: Int, val cells: Int, val visible: Double)

    private inner class Score(private val comps: Int) {
        /** [keping][arah][pangkas/jalur/belah] → jumlah sel / sel di permukaan luar. */
        val count = Array(comps) { Array(6) { IntArray(3) } }
        val vis = Array(comps) { Array(6) { IntArray(3) } }

        fun add(c: Int, d: Int, opt: Int, outer: Boolean) {
            count[c][d][opt]++
            if (outer) vis[c][d][opt]++
        }

        fun best(c: Int): Choice {
            var best: Choice? = null
            var bestScore = Double.MAX_VALUE
            for (d in EntryDir.values()) for (opt in TRIM..SPLIT) {
                // Belah dinilai sekali per sumbu (arah positif = belahan pertama).
                if (opt == SPLIT && (d.dx < 0 || d.dy < 0 || d.dz < 0)) continue
                val cells = count[c][d.ordinal][opt]
                val visible = vis[c][d.ordinal][opt] * cell * dzSample
                val vol = cells * cell * cell * dzSample
                // Tampak luar paling penting; arah tegak sedikit diutamakan (pasak tegak tetap bisa dipakai).
                var s = visible * VISIBLE_WEIGHT + vol + when (opt) { EXTEND -> EXTEND_BIAS; SPLIT -> SPLIT_BIAS; else -> 0.0 }
                if (!d.vertical) s = s * HORIZONTAL_BIAS + 0.5
                if (s < bestScore) { bestScore = s; best = Choice(d, opt, cells, visible) }
            }
            return best!!
        }
    }

    private fun score(p: Piece): Score {
        val sc = Score(1)
        val label = Array(samples.size) { s ->
            val g = ByteArray(w * h) { -1 }
            p.layers[samples[s]]?.let { fill(it, g, 0) }
            g
        }
        fun a(s: Int, k: Int): Boolean { val o = owner[s][k].toInt(); return o >= 0 && placed[o] }
        fun outer(s: Int, x: Int, y: Int): Boolean {
            val o = owner[s]
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) return true
            val k = y * w + x
            if (o[k - 1] < 0 || o[k + 1] < 0 || o[k - w] < 0 || o[k + w] < 0) return true
            return (s == 0 || owner[s - 1][k] < 0) || (s == samples.size - 1 || owner[s + 1][k] < 0)
        }
        for (s in samples.indices) {
            val lab = label[s]
            // Arah mendatar: pindai tiap baris/kolom dari depan (pangkas) dan dari belakang (jalur).
            for (y in 0 until h) {
                scanLine(w, { x -> y * w + x }, s, lab, ::a, { x -> outer(s, x, y) }, sc, EntryDir.RIGHT.ordinal, EntryDir.LEFT.ordinal)
            }
            for (x in 0 until w) {
                scanLine(h, { y -> y * w + x }, s, lab, ::a, { y -> outer(s, x, y) }, sc, EntryDir.BACK.ordinal, EntryDir.FRONT.ordinal)
            }
        }
        // Arah tegak: per kolom sel melintasi layer sampel.
        val seenAbove = BooleanArray(w * h)
        val lastBelow = ByteArray(w * h) { -1 }
        val blockedUp = Array(samples.size) { BooleanArray(0) }
        for (s in samples.indices.reversed()) {
            val lab = label[s]
            val up = BooleanArray(w * h)
            for (k in 0 until w * h) {
                val c = lab[k].toInt()
                if (c >= 0 && seenAbove[k]) { sc.add(c, EntryDir.UP.ordinal, TRIM, outer(s, k % w, k / w)); up[k] = true }
                if (a(s, k)) seenAbove[k] = true
            }
            blockedUp[s] = up
        }
        for (s in samples.indices) {
            val lab = label[s]
            for (k in 0 until w * h) {
                val c = lab[k].toInt()
                if (a(s, k) && lastBelow[k] >= 0) sc.add(lastBelow[k].toInt(), EntryDir.UP.ordinal, 1, outer(s, k % w, k / w))
                if (c >= 0) lastBelow[k] = c.toByte()
            }
        }
        val seenBelow = BooleanArray(w * h)
        val lastAbove = ByteArray(w * h) { -1 }
        for (s in samples.indices) {
            val lab = label[s]
            for (k in 0 until w * h) {
                val c = lab[k].toInt()
                if (c >= 0 && seenBelow[k]) {
                    val o = outer(s, k % w, k / w)
                    sc.add(c, EntryDir.DOWN.ordinal, TRIM, o)
                    if (blockedUp[s][k]) sc.add(c, EntryDir.UP.ordinal, SPLIT, o)
                }
                if (a(s, k)) seenBelow[k] = true
            }
        }
        for (s in samples.indices.reversed()) {
            val lab = label[s]
            for (k in 0 until w * h) {
                val c = lab[k].toInt()
                if (a(s, k) && lastAbove[k] >= 0) sc.add(lastAbove[k].toInt(), EntryDir.DOWN.ordinal, 1, outer(s, k % w, k / w))
                if (c >= 0) lastAbove[k] = c.toByte()
            }
        }
        return sc
    }

    /**
     * Satu baris sel sepanjang sumbu: [plus] = arah lepas ke indeks naik, [minus] = ke indeks turun.
     * Pangkas: sel keping yang di depannya (arah lepas) ada rakitan. Jalur: sel rakitan yang di belakangnya ada keping.
     */
    private inline fun scanLine(
        len: Int, at: (Int) -> Int, s: Int, lab: ByteArray, a: (Int, Int) -> Boolean, outer: (Int) -> Boolean,
        sc: Score, plus: Int, minus: Int,
    ) {
        var seen = false
        var last = -1
        val blocked = lineBlocked
        for (q in len - 1 downTo 0) {
            val k = at(q)
            val c = lab[k].toInt()
            blocked[q] = c >= 0 && seen
            if (blocked[q]) sc.add(c, plus, TRIM, outer(q))
            if (a(s, k)) { seen = true; if (last >= 0) sc.add(last, minus, EXTEND, outer(q)) }
            if (c >= 0) last = c
        }
        seen = false
        last = -1
        for (q in 0 until len) {
            val k = at(q)
            val c = lab[k].toInt()
            if (c >= 0 && seen) {
                val o = outer(q)
                sc.add(c, minus, TRIM, o)
                // Terhalang ke dua arah: belah pun tidak cukup, sel ini dipangkas.
                if (blocked[q]) sc.add(c, plus, SPLIT, o)
            }
            if (a(s, k)) { seen = true; if (last >= 0) sc.add(last, plus, EXTEND, outer(q)) }
            if (c >= 0) last = c
        }
    }

    private val lineBlocked = BooleanArray(max(w, h))

    /** Keping yang bersentuhan (sel bertetangga di layer yang sama atau layer sampel berikutnya). */
    private fun adjacency(): Array<HashSet<Int>> {
        val adj = Array(pieces.size) { HashSet<Int>() }
        fun link(a: Int, b: Int) { if (a >= 0 && b >= 0 && a != b) { adj[a] += b; adj[b] += a } }
        for (s in samples.indices) {
            val o = owner[s]
            for (y in 0 until h) for (x in 0 until w) {
                val k = y * w + x
                val v = o[k].toInt()
                if (v < 0) continue
                if (x + 1 < w) link(v, o[k + 1].toInt())
                if (y + 1 < h) link(v, o[k + w].toInt())
                if (s + 1 < samples.size) link(v, owner[s + 1][k].toInt())
            }
        }
        return adj
    }

    private fun rasterOwners(i: Int): ShortArray {
        val g = ShortArray(w * h) { -1 }
        val tmp = ByteArray(w * h)
        for (p in pieces) {
            val geom = p.layers[i] ?: continue
            tmp.fill(0)
            fill(geom, tmp, 1)
            for (k in tmp.indices) if (tmp[k].toInt() == 1) g[k] = p.idx.toShort()
        }
        return g
    }

    /** Isi sel yang titik tengahnya di dalam [geom] (aturan genap-ganjil, lubang ikut). */
    private fun fill(geom: Geometry, grid: ByteArray, v: Byte) {
        val edges = ArrayList<DoubleArray>()
        for (poly in geo.polygons(geom)) {
            for (k in 0..poly.numInteriorRing) {
                val cs = if (k == 0) poly.exteriorRing.coordinates else poly.getInteriorRingN(k - 1).coordinates
                for (e in 0 until cs.size - 1) {
                    if (cs[e].y != cs[e + 1].y) edges += doubleArrayOf(cs[e].x, cs[e].y, cs[e + 1].x, cs[e + 1].y)
                }
            }
        }
        if (edges.isEmpty()) return
        val xs = DoubleList()
        val env = geom.envelopeInternal
        val yLo = max(0, ((env.minY - y0) / cell - 0.5).toInt())
        val yHi = min(h - 1, ((env.maxY - y0) / cell + 0.5).toInt())
        for (row in yLo..yHi) {
            val yc = y0 + (row + 0.5) * cell
            xs.clear()
            for (e in edges) {
                val lo = min(e[1], e[3]); val hi = max(e[1], e[3])
                if (yc < lo || yc >= hi) continue
                xs.add(e[0] + (yc - e[1]) / (e[3] - e[1]) * (e[2] - e[0]))
            }
            if (xs.size < 2) continue
            val arr = xs.toArray().also { it.sort() }
            var q = 0
            while (q + 1 < arr.size) {
                val c0 = max(0, ceil((arr[q] - x0) / cell - 0.5).toInt())
                val c1 = min(w - 1, ceil((arr[q + 1] - x0) / cell - 0.5).toInt() - 1)
                for (col in c0..c1) grid[row * w + col] = v
                q += 2
            }
        }
    }

    // ---------- Perubahan tepat (poligon) ----------

    private fun assembledAt(i: Int): Geometry {
        val list = assembled.mapNotNull { q -> q.layers[i]?.takeIf { !it.isEmpty } }
        return when (list.size) {
            0 -> geo.empty
            1 -> list[0]
            else -> runCatching { UnaryUnionOp.union(list) }.getOrElse { list.fold(geo.empty) { acc, g -> geo.union(acc, g) } }
        }
    }

    private fun setLayer(q: Piece, i: Int, g: Geometry) {
        if (g.isEmpty) q.layers.remove(i) else q.layers[i] = g
    }

    /** Ubah keping [p] agar bisa dilepas searah [ch]; hasil = isi yang dipindah (mm³). */
    private fun apply(p: Piece, ch: Choice): Double {
        var moved = 0.0
        val pt = p.tool
        fun take(i: Int, cut: Geometry) {
            if (cut.isEmpty || cut.area < MIN_CUT) return
            r[pt][i] = geo.diff(r[pt][i], cut)
            setLayer(p, i, geo.diff(p.layers[i] ?: geo.empty, cut))
            moved += cut.area * (tops[i] - bottoms[i])
            for (bit in geo.polygons(cut)) {
                val near = bit.buffer(NEIGHBOUR)
                val to = assembled.filter { it.layers[i] != null }.maxByOrNull { geo.inter(it.layers[i]!!, near).area } ?: assembled[0]
                r[to.tool][i] = geo.union(r[to.tool][i], bit)
                setLayer(to, i, geo.union(to.layers[i] ?: geo.empty, bit))
            }
        }
        fun give(i: Int, chan: Geometry) {
            if (chan.isEmpty || chan.area < MIN_CUT) return
            for (q in assembled) {
                val g = q.layers[i] ?: continue
                if (!g.envelopeInternal.intersects(chan.envelopeInternal)) continue
                setLayer(q, i, geo.diff(g, chan))
                r[q.tool][i] = geo.diff(r[q.tool][i], chan)
            }
            r[pt][i] = geo.union(r[pt][i], chan)
            setLayer(p, i, geo.union(p.layers[i] ?: geo.empty, chan))
            moved += chan.area * (tops[i] - bottoms[i])
        }
        val d = ch.dir
        if (ch.opt == SPLIT) return moved + split(p, d, ::assembledAt, ::take)
        if (!d.vertical) {
            for (i in p.layers.keys.sorted()) {
                if (cancelled()) return moved
                val own = p.layers[i] ?: continue
                val a = assembledAt(i)
                if (a.isEmpty) continue
                if (ch.opt == TRIM) {
                    take(i, geo.inter(own, sweep(simplified(a), -d.dx, -d.dy)))
                } else {
                    give(i, geo.inter(a, sweep(simplified(own), d.dx, d.dy)))
                }
            }
            return moved
        }
        val range = if (d.dz > 0) (n - 1 downTo 0) else (0 until n)
        if (ch.opt == TRIM) {
            // Pangkas: yang tertutup rakitan di sisi lepas (layer sebelumnya di urutan ini) dipindah ke rakitan.
            var shade: Geometry = geo.empty
            for (i in range) {
                if (cancelled()) return moved
                p.layers[i]?.let { own -> if (!shade.isEmpty) take(i, geo.inter(own, shade)) }
                val a = assembledAt(i)
                if (!a.isEmpty) shade = geo.union(shade, simplified(a))
            }
        } else {
            // Jalur: rakitan yang berada di sisi lepas keping (layer berikutnya ke arah lepas) dipindah ke keping.
            var path: Geometry = geo.empty
            for (i in range.reversed()) {
                if (cancelled()) return moved
                if (!path.isEmpty) give(i, geo.inter(assembledAt(i), path))
                p.layers[i]?.let { own -> path = geo.union(path, simplified(own)) }
            }
        }
        return moved
    }

    /**
     * Belah keping [comp] menjadi belahan yang dilepas searah [d] dan belahan yang dilepas berlawanan. Yang terhalang
     * ke dua arah dipangkas lewat [take]. Di antara kedua belahan disisakan celah [SEAM] (juga ke layer tetangga) agar
     * benar-benar terpisah saat dicetak. Hasil = isi yang dipindah/dibuang (mm³).
     */
    private fun split(comp: Piece, d: EntryDir, assembled: (Int) -> Geometry, take: (Int, Geometry) -> Unit): Double {
        val p = comp.tool
        val keys = comp.layers.keys.sorted()
        if (keys.isEmpty()) return 0.0
        // Bayangan rakitan ke arah +d (yang menghalangi belahan +d) dan ke arah −d.
        val ahead = HashMap<Int, Geometry>()
        val behind = HashMap<Int, Geometry>()
        if (!d.vertical) {
            for (i in keys) {
                val a = assembled(i)
                if (a.isEmpty) continue
                val sa = simplified(a)
                ahead[i] = sweep(sa, -d.dx, -d.dy)
                behind[i] = sweep(sa, d.dx, d.dy)
            }
        } else {
            var shade: Geometry = geo.empty
            for (i in n - 1 downTo 0) {
                if (i in comp.layers && !shade.isEmpty) ahead[i] = shade
                val a = assembled(i)
                if (!a.isEmpty) shade = geo.union(shade, simplified(a))
            }
            shade = geo.empty
            for (i in 0 until n) {
                if (i in comp.layers && !shade.isEmpty) behind[i] = shade
                val a = assembled(i)
                if (!a.isEmpty) shade = geo.union(shade, simplified(a))
            }
        }
        var moved = 0.0
        val plus = HashMap<Int, Geometry>()
        val minus = HashMap<Int, Geometry>()
        for (i in keys) {
            if (cancelled()) return moved
            val own = comp.layers[i] ?: continue
            val bp = ahead[i]?.let { geo.inter(own, it) } ?: geo.empty
            val bm = behind[i]?.let { geo.inter(own, it) } ?: geo.empty
            val both = if (bp.isEmpty || bm.isEmpty) geo.empty else geo.inter(bp, bm)
            if (!both.isEmpty) take(i, both)
            plus[i] = geo.diff(own, bp)
            minus[i] = if (both.isEmpty) bp else geo.diff(bp, both)
        }
        for (i in keys) {
            val m = minus[i] ?: continue
            if (m.isEmpty) continue
            val near = listOfNotNull(plus[i - 1], plus[i], plus[i + 1]).filter { !it.isEmpty }
            if (near.isEmpty()) continue
            val sep = near.reduce { x, y -> geo.union(x, y) }.buffer(SEAM, 4)
            val cut = geo.inter(m, sep)
            if (cut.isEmpty || cut.area < 1e-4) continue
            r[p][i] = geo.diff(r[p][i], cut)
            setLayer(comp, i, geo.diff(comp.layers[i] ?: geo.empty, cut))
            moved += cut.area * (tops[i] - bottoms[i])
        }
        return moved
    }

    private fun simplified(g: Geometry): Geometry = DouglasPeuckerSimplifier.simplify(g, 0.02)

    /**
     * Daerah yang dilalui [g] bila digeser jauh searah sumbu ([dx], [dy]). Koordinat diputar agar arah gerak = +u;
     * tiap pita di antara titik-titik v, tepi paling belakang (u terkecil) yang melintasi pita menjadi batasnya.
     */
    private fun sweep(g: Geometry, dx: Int, dy: Int): Geometry {
        if (g.isEmpty) return geo.empty
        val edges = ArrayList<DoubleArray>()
        val vs = DoubleList()
        var uMax = -Double.MAX_VALUE
        for (poly in geo.polygons(g)) {
            for (k in 0..poly.numInteriorRing) {
                val cs = if (k == 0) poly.exteriorRing.coordinates else poly.getInteriorRingN(k - 1).coordinates
                for (e in cs.indices) {
                    val u = dx * cs[e].x + dy * cs[e].y
                    val v = -dy * cs[e].x + dx * cs[e].y
                    vs.add(v)
                    uMax = max(uMax, u)
                    if (e + 1 < cs.size) {
                        val u1 = dx * cs[e + 1].x + dy * cs[e + 1].y
                        val v1 = -dy * cs[e + 1].x + dx * cs[e + 1].y
                        if (v != v1) edges += doubleArrayOf(u, v, u1, v1)
                    }
                }
            }
        }
        if (edges.isEmpty()) return geo.empty
        val far = uMax + FAR
        val levels = vs.toArray().also { it.sort() }.distinctSorted()
        edges.sortBy { min(it[1], it[3]) }
        val active = ArrayList<DoubleArray>()
        var next = 0
        val polys = ArrayList<Polygon>()
        var run: ArrayList<Coordinate>? = null
        fun xy(u: Double, v: Double) = Coordinate(dx * u - dy * v, dy * u + dx * v)
        fun close(vEnd: Double) {
            val cs = run ?: return
            cs += xy(far, vEnd)
            cs += cs[0]
            val clean = ArrayList<Coordinate>(cs.size)
            for (c in cs) if (clean.isEmpty() || !clean.last().equals2D(c)) clean += c
            if (clean.size >= 4) runCatching { geo.gf.createPolygon(clean.toTypedArray()) }.getOrNull()?.let { polys += it }
            run = null
        }
        for (k in 0 until levels.size - 1) {
            val va = levels[k]; val vb = levels[k + 1]
            while (next < edges.size && min(edges[next][1], edges[next][3]) <= va + 1e-12) active += edges[next++]
            active.removeAll { max(it[1], it[3]) <= va + 1e-12 }
            val vm = (va + vb) / 2
            var best: DoubleArray? = null
            var bestU = Double.MAX_VALUE
            for (e in active) {
                val lo = min(e[1], e[3]); val hi = max(e[1], e[3])
                if (lo > vm || hi < vm) continue
                val u = e[0] + (vm - e[1]) / (e[3] - e[1]) * (e[2] - e[0])
                if (u < bestU) { bestU = u; best = e }
            }
            val e = best
            if (e == null) { close(va); continue }
            val ua = e[0] + (va - e[1]) / (e[3] - e[1]) * (e[2] - e[0])
            val ub = e[0] + (vb - e[1]) / (e[3] - e[1]) * (e[2] - e[0])
            val cs = run ?: ArrayList<Coordinate>().also { it += xy(far, va); run = it }
            cs += xy(ua, va)
            cs += xy(ub, vb)
        }
        close(levels.last())
        if (polys.isEmpty()) return geo.empty
        return runCatching { UnaryUnionOp.union(polys) }.getOrElse { geo.gf.createMultiPolygon(polys.toTypedArray()) }
    }

    private fun DoubleArray.distinctSorted(): DoubleArray {
        val out = DoubleList()
        for (v in this) if (out.size == 0 || v - out[out.size - 1] > 1e-9) out.add(v)
        return out.toArray()
    }

    private companion object {
        const val TRIM = 0
        const val EXTEND = 1
        const val SPLIT = 2
        /** Celah antar belahan satu warna (mm). */
        const val SEAM = 0.15
        const val SPLIT_BIAS = 3.0
        const val MIN_CELL = 0.25
        const val MAX_CELLS = 180.0
        const val MAX_SAMPLES = 90
        /** Keping lebih kecil dari ini (mm³) tidak dinilai (serpih warna). */
        const val MIN_PIECE = 1.0
        const val MAX_PIECES = 200
        /** Potongan lebih kecil dari ini (mm²) diabaikan. */
        const val MIN_CUT = 0.02
        const val NEIGHBOUR = 0.6
        const val FAR = 1000.0
        /** 1 mm² permukaan luar yang berganti warna dianggap setara 20 mm³ isi tersembunyi yang dipindah. */
        const val VISIBLE_WEIGHT = 20.0
        const val HORIZONTAL_BIAS = 1.05
        const val EXTEND_BIAS = 0.5
    }
}
