package com.filatune.k2.backend.slicer

/** Mode pilih area saat mewarnai model. */
enum class PaintMode(val label: String, val note: String) {
    PART("Per bagian", "Satu ketukan mewarnai satu bagian terpisah (badan, mata, aksesori, model gabungan)."),
    SURFACE("Per permukaan", "Satu ketukan mewarnai area yang dibatasi tepi tajam (sisi, atap, tulisan timbul)."),
}

/** Edit model di plat: Auto Z0, gabung model, dan cat warna per blok. Semua fungsi murni (tanpa state UI). */
object ModelEdits {
    /** Hasil Auto Z0: mesh dengan orientasi sudah diterapkan dan bagian melayang diturunkan. */
    class Dropped(val mesh: Mesh, val parts: Int)

    /**
     * Bagian model yang melayang lebih dari 1 mm (pada skala [scalePercent]) diturunkan ke plat atau ke bagian di
     * bawahnya. Orientasi [o] diterapkan ke mesh hasil (orientasi menjadi NONE); skala tidak. Null bila tidak ada
     * yang melayang.
     */
    fun dropFloating(mesh: Mesh, scalePercent: Double, o: Orientation): Dropped? {
        val oriented = if (o.isNone) mesh else mesh.placed(100.0, o, 0.0, 0.0)
        val blocks = MeshBlocks.parts(oriented)
        if (blocks.count < 2) {
            // Satu bagian: seluruh model sudah otomatis diturunkan ke plat.
            return null
        }
        val drops = PlateDrop.find(oriented, blocks, minGap = 1.0 / (scalePercent / 100).coerceAtLeast(0.01))
        if (drops.isEmpty()) return null
        return Dropped(PlateDrop.apply(oriented, blocks, drops), drops.size)
    }

    /** Jumlah bagian yang melayang (untuk saran Auto Z0). */
    fun floatingParts(mesh: Mesh, scalePercent: Double, o: Orientation): Int {
        val oriented = if (o.isNone) mesh else mesh.placed(100.0, o, 0.0, 0.0)
        val blocks = MeshBlocks.parts(oriented)
        if (blocks.count < 2) return 0
        return PlateDrop.find(oriented, blocks, minGap = 1.0 / (scalePercent / 100).coerceAtLeast(0.01)).size
    }

    /**
     * Gabung [other] (skala 100%, tanpa putaran) ke model [base] seperti yang tampil di plat (skala & orientasi
     * diterapkan). Hasilnya satu model berskala 100% yang memuat keduanya berdampingan.
     */
    fun combine(base: Mesh, scalePercent: Double, o: Orientation, other: Mesh): Mesh {
        val a = base.placed(scalePercent, o, 0.0, 0.0)
        val b = other.placed(100.0, Orientation.NONE, 0.0, 0.0)
        val name = "${base.name.substringBeforeLast('.')}+${other.name.substringBeforeLast('.')}".take(60)
        return PlateLayout.combine(a, b, name)
    }

    /**
     * Warnai semua segitiga blok [block] dengan [color]. Model satu warna diberi warna dasar [base] lebih dulu.
     * Warna yang tidak dipakai lagi dibuang dari palet. Null bila palet sudah penuh (maks. 16 warna).
     */
    fun paint(mesh: Mesh, label: IntArray, block: Int, color: ModelColor, base: ModelColor): Mesh? {
        val n = mesh.triangleCount
        val old = mesh.colors
        val palette = ArrayList(old?.palette ?: listOf(base))
        var idx = palette.indexOfFirst { it.argb == color.argb }
        if (idx < 0) {
            if (palette.size >= MeshColors.MAX_COLORS) return null
            palette += color
            idx = palette.lastIndex
        }
        val ids = old?.ids?.copyOf() ?: ByteArray(n)
        for (t in 0 until n) if (label[t] == block) ids[t] = idx.toByte()
        return Mesh(mesh.name, mesh.tris, compact(ids, palette))
    }

    /** Hapus warna palet yang tidak dipakai; satu warna tersisa = model satu warna (null). */
    private fun compact(ids: ByteArray, palette: List<ModelColor>): MeshColors? {
        val used = BooleanArray(palette.size)
        for (b in ids) used[b.toInt() and 0xFF] = true
        val map = IntArray(palette.size) { -1 }
        val kept = ArrayList<ModelColor>()
        for (i in palette.indices) if (used[i]) { map[i] = kept.size; kept += palette[i] }
        if (kept.size < 2) return null
        if (kept.size == palette.size) return MeshColors(ids, palette)
        for (t in ids.indices) ids[t] = map[ids[t].toInt() and 0xFF].toByte()
        return MeshColors(ids, kept)
    }
}
