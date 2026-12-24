package com.filatune.k2.backend.slicer

/** Daftar float yang tumbuh tanpa boxing. */
internal class FloatList(capacity: Int = 1024) {
    private var data = FloatArray(capacity)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int) = data[i]
    fun toArray(): FloatArray = data.copyOf(size)
}

internal class IntList(capacity: Int = 1024) {
    private var data = IntArray(capacity)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int) = data[i]
    operator fun set(i: Int, v: Int) {
        data[i] = v
    }

    fun truncate(n: Int) { size = minOf(size, n) }
    fun toArray(): IntArray = data.copyOf(size)
}

/**
 * Daftar float besar dalam blok 1 MB (blok pertama tumbuh dari kecil): tumbuh tanpa menyalin isi lama dan tanpa kapasitas cadangan 2×,
 * sehingga memori yang dipakai mengikuti isi (penting untuk model jutaan segitiga di ponsel).
 */
internal class FloatChunks {
    private val blocks = ArrayList<FloatArray>()
    var size = 0
        private set

    fun add(v: Float) {
        val b = size ushr SHIFT
        val o = size and MASK
        if (b == blocks.size) {
            // Blok pertama mulai kecil dan berlipat ganda: banyak objek kecil (3MF) tidak memakan 1 MB masing-masing.
            blocks.add(FloatArray(if (b == 0) FIRST else BLOCK))
        } else if (b == 0 && o == blocks[0].size) {
            blocks[0] = blocks[0].copyOf(minOf(BLOCK, o * 2))
        }
        blocks[b][o] = v
        size++
    }

    operator fun get(i: Int): Float = blocks[i ushr SHIFT][i and MASK]

    /** Salin ke satu array; blok dilepas satu per satu agar puncak memori ± ukuran hasil + satu blok. */
    fun toArray(): FloatArray {
        val out = FloatArray(size)
        var o = 0
        val it = blocks.iterator()
        while (it.hasNext()) {
            val blk = it.next()
            val n = minOf(BLOCK, size - o)
            System.arraycopy(blk, 0, out, o, n)
            o += n
            it.remove()
        }
        size = 0
        return out
    }

    private companion object {
        const val SHIFT = 18
        const val BLOCK = 1 shl SHIFT
        const val MASK = BLOCK - 1
        const val FIRST = 96
    }
}

/** Peta Long → Int dengan open addressing (tanpa boxing). Kunci [EMPTY] tidak boleh dipakai. */
internal class LongIntMap(expected: Int = 1024) {
    private var keys = LongArray(capacityFor(expected)).also { it.fill(EMPTY) }
    private var values = IntArray(keys.size)
    var size = 0
        private set

    /** Nilai untuk [key], atau [missing] bila belum ada. */
    fun get(key: Long, missing: Int = -1): Int {
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (true) {
            val k = keys[i]
            if (k == key) return values[i]
            if (k == EMPTY) return missing
            i = (i + 1) and mask
        }
    }

    fun put(key: Long, value: Int) {
        if ((size + 1) * 2 > keys.size) grow()
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (true) {
            val k = keys[i]
            if (k == key) {
                values[i] = value
                return
            }
            if (k == EMPTY) {
                keys[i] = key
                values[i] = value
                size++
                return
            }
            i = (i + 1) and mask
        }
    }

    /** Nilai yang sudah ada untuk [key], atau simpan [value] dan kembalikan [value]. */
    fun putIfAbsent(key: Long, value: Int): Int {
        val old = get(key, Int.MIN_VALUE)
        if (old != Int.MIN_VALUE) return old
        put(key, value)
        return value
    }

    /** Jumlah entri yang nilainya memenuhi [predicate]. */
    fun countValues(predicate: (Int) -> Boolean): Int {
        var n = 0
        for (i in keys.indices) if (keys[i] != EMPTY && predicate(values[i])) n++
        return n
    }

    private fun grow() {
        val oldK = keys
        val oldV = values
        keys = LongArray(oldK.size * 2).also { it.fill(EMPTY) }
        values = IntArray(keys.size)
        size = 0
        for (i in oldK.indices) if (oldK[i] != EMPTY) put(oldK[i], oldV[i])
    }

    companion object {
        const val EMPTY = Long.MIN_VALUE

        private fun capacityFor(n: Int): Int {
            var c = 16
            while (c < n * 2) c = c shl 1
            return c
        }

        private fun mix(k: Long): Int {
            var h = k * -0x61c8864680b583ebL
            h = h xor (h ushr 29)
            return h.toInt()
        }
    }
}
