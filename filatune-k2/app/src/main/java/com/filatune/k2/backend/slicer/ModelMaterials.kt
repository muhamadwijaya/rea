package com.filatune.k2.backend.slicer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Warna/material mentah per segitiga selama membaca file model. Setiap kunci (nomor filamen proyek, warna, atau
 * nama material) mendapat indeks; indeks 0 = warna dasar (segitiga tanpa info warna). Setelah semua segitiga
 * terbaca, [resolve] menjadikannya palet [MeshColors] (paling banyak [MeshColors.MAX_COLORS] warna).
 */
internal class MaterialTable {
    private sealed interface Key
    private object Base : Key
    private data class Ext(val n: Int) : Key
    private data class Rgb(val argb: Int) : Key
    private data class Named(val name: String) : Key

    private val keys = arrayListOf<Key>(Base)
    private val names = arrayListOf<String?>(null)
    private val colors = arrayListOf<Int?>(null)
    private val index = HashMap<Key, Int>()

    val size: Int get() = keys.size

    /** Filamen ke-[n] (mulai 1) dari proyek slicer. */
    fun extruder(n: Int): Int = id(Ext(n.coerceIn(1, 64)), null, null)

    /** Warna langsung dari file (3MF basematerials/colorgroup, STL, warna vertex OBJ). */
    fun color(argb: Int, name: String? = null): Int = id(Rgb(argb or 0xFF000000.toInt()), name, argb or 0xFF000000.toInt())

    /** Material bernama (OBJ usemtl), warnanya dari MTL bila ada. */
    fun named(name: String, argb: Int?): Int = id(Named(name), name, argb)

    private fun id(k: Key, name: String?, argb: Int?): Int {
        index[k]?.let { i ->
            if (names[i] == null && name != null) names[i] = name
            if (colors[i] == null && argb != null) colors[i] = argb
            return i
        }
        if (keys.size >= MAX_KEYS) return 0
        keys += k; names += name; colors += argb
        return (keys.size - 1).also { index[k] = it }
    }

    /**
     * Palet untuk segitiga [tris] dengan kunci mentah [raw] (null = tanpa warna). [filamentColors] = warna filamen
     * proyek (indeks 0 = filamen 1). Null bila model hanya memakai satu warna.
     */
    fun resolve(tris: FloatArray, raw: IntArray?, filamentColors: List<Int>): MeshColors? {
        if (raw == null || keys.size < 2) return null
        val n = raw.size
        val area = DoubleArray(keys.size)
        val count = IntArray(keys.size)
        val t = FloatArray(9)
        for (k in 0 until n) {
            val id = raw[k]
            System.arraycopy(tris, k * 9, t, 0, 9)
            area[id] += MeshStats.triangleArea(t)
            count[id]++
        }
        val used = keys.indices.filter { count[it] > 0 }
        if (used.size < 2) return null
        fun colorOf(i: Int): Int = when (val k = keys[i]) {
            is Base -> BASE_COLOR
            is Ext -> filamentColors.getOrNull(k.n - 1) ?: colors[i] ?: MeshColors.DEFAULTS[(k.n - 1) % MeshColors.DEFAULTS.size]
            is Rgb -> k.argb
            is Named -> colors[i] ?: MeshColors.DEFAULTS[(i - 1) % MeshColors.DEFAULTS.size]
        }
        fun nameOf(i: Int): String = when (val k = keys[i]) {
            is Base -> "Warna dasar"
            is Ext -> "Filamen ${k.n}"
            is Rgb -> names[i]?.takeIf { it.isNotBlank() } ?: "#%06X".format(k.argb and 0xFFFFFF)
            is Named -> k.name
        }
        // Urutan palet: warna dasar, filamen proyek menurut nomornya, lalu warna lain dari yang terluas.
        val order = used.sortedWith(
            compareBy<Int>({ if (keys[it] is Base) 0 else if (keys[it] is Ext) 1 else 2 }, { (keys[it] as? Ext)?.n ?: 0 }, { -area[it] }),
        )
        val groups: List<List<Int>> = if (order.size <= MeshColors.MAX_COLORS) order.map { listOf(it) } else cluster(order, area) { colorOf(it) }
        val map = IntArray(keys.size)
        val palette = groups.mapIndexed { pi, members ->
            members.forEach { map[it] = pi }
            if (members.size == 1) {
                val i = members[0]
                ModelColor(colorOf(i), nameOf(i), (keys[i] as? Ext)?.n)
            } else {
                // Warna rata-rata (dibobot luas) dari warna-warna yang digabung.
                var w = 0.0; var r = 0.0; var g = 0.0; var b = 0.0
                for (i in members) {
                    val c = colorOf(i); val a = area[i] + 1e-9
                    r += a * ((c shr 16) and 0xFF); g += a * ((c shr 8) and 0xFF); b += a * (c and 0xFF); w += a
                }
                val argb = (0xFF shl 24) or ((r / w).toInt() shl 16) or ((g / w).toInt() shl 8) or (b / w).toInt()
                ModelColor(argb, "#%06X".format(argb and 0xFFFFFF) + " (${members.size} warna digabung)")
            }
        }
        if (palette.size < 2) return null
        val ids = ByteArray(n) { map[raw[it]].toByte() }
        return MeshColors(ids, palette)
    }

    /** Gabungkan warna berlebih menjadi [MeshColors.MAX_COLORS] kelompok (k-means berbobot luas di ruang RGB). */
    private fun cluster(order: List<Int>, area: DoubleArray, colorOf: (Int) -> Int): List<List<Int>> {
        val k = MeshColors.MAX_COLORS
        val cols = order.map { colorOf(it) }
        // Mulai dari warna terluas, lalu warna yang paling jauh dari pusat yang sudah ada (farthest point).
        val centers = ArrayList<DoubleArray>()
        val first = order.indices.maxBy { area[order[it]] }
        centers += rgb(cols[first])
        while (centers.size < k) {
            val far = order.indices.maxBy { j -> centers.minOf { c -> dist2(rgb(cols[j]), c) } * (area[order[j]] + 1e-9) }
            centers += rgb(cols[far])
        }
        val assign = IntArray(order.size)
        repeat(12) {
            for (j in order.indices) {
                val p = rgb(cols[j])
                assign[j] = centers.indices.minBy { dist2(p, centers[it]) }
            }
            for (c in centers.indices) {
                var w = 0.0; val s = DoubleArray(3)
                for (j in order.indices) if (assign[j] == c) {
                    val a = area[order[j]] + 1e-9
                    val p = rgb(cols[j])
                    for (d in 0..2) s[d] += a * p[d]
                    w += a
                }
                if (w > 0) centers[c] = DoubleArray(3) { s[it] / w }
            }
        }
        return centers.indices.map { c -> order.indices.filter { assign[it] == c }.map { order[it] } }.filter { it.isNotEmpty() }
    }

    private fun rgb(c: Int) = doubleArrayOf(((c shr 16) and 0xFF).toDouble(), ((c shr 8) and 0xFF).toDouble(), (c and 0xFF).toDouble())
    private fun dist2(a: DoubleArray, b: DoubleArray) = (a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2])

    companion object {
        /** Warna segitiga tanpa info warna di model multi-warna. */
        const val BASE_COLOR = 0xFFD9D9D9.toInt()
        /** Kunci mentah paling banyak (warna vertex dibulatkan ke 12 bit, jadi ≤ 4096). */
        const val MAX_KEYS = 8192
    }
}

/**
 * Data cat (painting) MMU per segitiga: atribut paint_color (Creality Print / Orca / Bambu) dan
 * slic3rpe:mmu_segmentation (PrusaSlicer). Isinya pohon pembagian segitiga (TriangleSelector) dalam heksadesimal,
 * dibaca dari karakter terakhir: setiap nibble = 2 bit jumlah sisi yang dibagi (0 = daun) + 2 bit status daun
 * (0b11 → status = nibble berikutnya + 3). Status 0 = tidak dicat, n = filamen ke-n.
 */
internal object PaintCode {
    /** Status (filamen) yang menutupi bagian terluas segitiga; 0 = tidak dicat atau data rusak. */
    fun majority(s: String): Int {
        if (s.isEmpty()) return 0
        val area = DoubleArray(MAX_STATE + 1)
        var pos = s.length - 1
        fun nibble(): Int {
            if (pos < 0) return -1
            val c = s[pos--]
            return when (c) {
                in '0'..'9' -> c - '0'
                in 'A'..'F' -> c - 'A' + 10
                in 'a'..'f' -> c - 'a' + 10
                else -> -1
            }
        }
        // Telusuri pohon (pre-order) dengan tumpukan bobot: anak dari pembagian dianggap sama luas.
        val stack = ArrayList<Double>()
        stack += 1.0
        var nodes = 0
        while (stack.isNotEmpty()) {
            val w = stack.removeAt(stack.size - 1)
            val code = nibble()
            if (code < 0 || ++nodes > MAX_NODES) return 0
            val split = code and 0b11
            if (split == 0) {
                val state = if (code and 0b1100 == 0b1100) nibble().let { if (it < 0) return 0 else it + 3 } else code shr 2
                area[state.coerceAtMost(MAX_STATE)] += w
            } else {
                val children = split + 1
                repeat(children) { stack += w / children }
            }
        }
        var best = 0
        for (i in 1..MAX_STATE) if (area[i] > area[best]) best = i
        return best
    }

    /** Daun cat: [bary] = 9 bobot per daun (3 titik × bobot barisentris titik sudut segitiga), [states] = filamen. */
    class Leaves(val bary: DoubleArray, val states: IntArray) {
        val count get() = states.size
    }

    /**
     * Daun pembagian cat dalam koordinat barisentris segitiga [corners] (9 nilai, mm), mengikuti pembagian
     * TriangleSelector: sisi yang dibagi selalu di tengah, anak dibaca dari anak terakhir. Anak yang seragam
     * digabung lagi; bagian yang lebih kecil dari [minEdge] mm memakai warna terluasnya (lebih halus dari garis
     * nozzle tidak terlihat). Null = satu warna saja, data rusak, atau daun terlalu banyak (pakai [majority]).
     */
    fun leaves(s: String, corners: FloatArray, minEdge: Double = MIN_LEAF_EDGE): Leaves? {
        if (s.length < 2) return null
        val p = Parser(s, corners, minEdge)
        val root = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        val state = try {
            p.node(root, 0)
        } catch (e: IllegalStateException) {
            return null
        }
        if (state >= 0 || p.states.size < 2 || p.states.size > MAX_LEAVES) return null
        return Leaves(p.bary.toArray(), p.states.toArray())
    }

    private class Parser(private val s: String, private val c: FloatArray, private val minEdge: Double) {
        private var pos = s.length - 1
        private var nodes = 0
        val bary = DoubleList()
        val states = IntList()

        private fun nibble(): Int {
            check(pos >= 0)
            val ch = s[pos--]
            return when (ch) {
                in '0'..'9' -> ch - '0'
                in 'A'..'F' -> ch - 'A' + 10
                in 'a'..'f' -> ch - 'a' + 10
                else -> error("bukan heksadesimal")
            }
        }

        /** Baca satu simpul beserta anak-anaknya; hasil = status bila seragam (sudah digabung), −1 bila campuran. */
        fun node(w: DoubleArray, depth: Int): Int {
            check(++nodes <= MAX_NODES && depth <= MAX_DEPTH)
            val code = nibble()
            val split = code and 0b11
            if (split == 0) {
                val state = (if (code and 0b1100 == 0b1100) nibble() + 3 else code shr 2).coerceAtMost(MAX_STATE)
                add(w, state)
                return state
            }
            val special = code shr 2
            check(special <= 2 && (split != 3 || special == 0))
            val v0 = corner(w, special); val v1 = corner(w, (special + 1) % 3); val v2 = corner(w, (special + 2) % 3)
            val children: List<DoubleArray> = when (split) {
                1 -> { val m12 = mid(v1, v2); listOf(tri(v0, v1, m12), tri(m12, v2, v0)) }
                2 -> { val m01 = mid(v0, v1); val m02 = mid(v0, v2); listOf(tri(v0, m01, m02), tri(m01, v1, m02), tri(v1, v2, m02)) }
                else -> {
                    val m01 = mid(v0, v1); val m12 = mid(v1, v2); val m20 = mid(v2, v0)
                    listOf(tri(v0, m01, m20), tri(m01, v1, m12), tri(m12, v2, m20), tri(m01, m12, m20))
                }
            }
            val start = states.size
            var same = -2
            for (k in children.indices.reversed()) {
                val st = node(children[k], depth + 1)
                same = if (same == -2 || same == st) st else -1
            }
            val merged = if (same >= 0) same else if (longestEdge(w) < minEdge) majorityOf(start) else -1
            if (merged >= 0) {
                states.truncate(start)
                bary.truncate(start * 9)
                add(w, merged)
            }
            return merged
        }

        private fun add(w: DoubleArray, state: Int) {
            for (x in w) bary.add(x)
            states.add(state)
        }

        /** Status dengan luas terbesar di antara daun mulai indeks [from]. */
        private fun majorityOf(from: Int): Int {
            val area = DoubleArray(MAX_STATE + 1)
            for (k in from until states.size) {
                val o = k * 9
                val det = bary[o] * (bary[o + 4] * bary[o + 8] - bary[o + 5] * bary[o + 7]) -
                    bary[o + 1] * (bary[o + 3] * bary[o + 8] - bary[o + 5] * bary[o + 6]) +
                    bary[o + 2] * (bary[o + 3] * bary[o + 7] - bary[o + 4] * bary[o + 6])
                area[states[k]] += abs(det)
            }
            var best = 0
            for (i in 1..MAX_STATE) if (area[i] > area[best]) best = i
            return best
        }

        private fun longestEdge(w: DoubleArray): Double {
            var best = 0.0
            for (e in 0..2) {
                val a = e * 3; val b = ((e + 1) % 3) * 3
                var d2 = 0.0
                for (axis in 0..2) {
                    val pa = w[a] * c[axis] + w[a + 1] * c[3 + axis] + w[a + 2] * c[6 + axis]
                    val pb = w[b] * c[axis] + w[b + 1] * c[3 + axis] + w[b + 2] * c[6 + axis]
                    d2 += (pa - pb) * (pa - pb)
                }
                best = max(best, d2)
            }
            return sqrt(best)
        }

        private fun corner(w: DoubleArray, i: Int) = doubleArrayOf(w[i * 3], w[i * 3 + 1], w[i * 3 + 2])
        private fun mid(a: DoubleArray, b: DoubleArray) = doubleArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2)
        private fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray) = doubleArrayOf(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2])
    }

    /** Titik daun ke-[k] ke [out] (9 nilai) dari titik sudut segitiga [t]. */
    fun place(l: Leaves, k: Int, t: FloatArray, out: FloatArray) {
        val b = k * 9
        for (v in 0..2) {
            val w0 = l.bary[b + v * 3]; val w1 = l.bary[b + v * 3 + 1]; val w2 = l.bary[b + v * 3 + 2]
            for (axis in 0..2) out[v * 3 + axis] = (w0 * t[axis] + w1 * t[3 + axis] + w2 * t[6 + axis]).toFloat()
        }
    }

    private const val MAX_STATE = 18
    private const val MAX_NODES = 1 shl 16
    private const val MAX_DEPTH = 40
    private const val MAX_LEAVES = 4096

    /** Daun cat terkecil yang masih dipisah (mm); lebih kecil dari ini tidak terlihat oleh garis nozzle 0,4 mm. */
    const val MIN_LEAF_EDGE = 0.3
}
