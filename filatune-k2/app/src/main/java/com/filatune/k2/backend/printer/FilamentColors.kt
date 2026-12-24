package com.filatune.k2.backend.printer

import com.filatune.k2.backend.slicer.MeshColors
import java.util.Locale

/**
 * Warna filamen pilihan pengguna untuk cetak satu warna: mewarnai model & jalur di pratinjau, dan dalam mode
 * sumber "Otomatis" memilih slot CFS yang berisi warna itu (jenis bahan tetap harus cocok dengan profil).
 */
object FilamentColors {
    data class Swatch(val name: String, val hex: String)

    val palette = listOf(
        Swatch("Putih", "#FFFFFF"),
        Swatch("Hitam", "#1C1C1C"),
        Swatch("Abu-abu", "#8E9196"),
        Swatch("Perak", "#C4C8CC"),
        Swatch("Merah", "#E02424"),
        Swatch("Oranye", "#F97316"),
        Swatch("Kuning", "#FACC15"),
        Swatch("Hijau", "#22C55E"),
        Swatch("Hijau tua", "#166534"),
        Swatch("Biru muda", "#38BDF8"),
        Swatch("Biru", "#2563EB"),
        Swatch("Navy", "#1E3A8A"),
        Swatch("Ungu", "#8B5CF6"),
        Swatch("Pink", "#F472B6"),
        Swatch("Cokelat", "#8B5A2B"),
        Swatch("Krem", "#EFE2C4"),
        Swatch("Emas", "#D4AF37"),
        Swatch("Bening", "#DCEFF5"),
    )

    /** Dua warna dianggap sama (slot CFS cocok) bila jaraknya (redmean) ≤ ini. */
    const val SAME = 110.0

    /** "#RRGGBB" huruf besar, atau null bila tidak terbaca. */
    fun normalize(s: String?): String? = MeshColors.parseHex(s)?.let { String.format(Locale.ROOT, "#%06X", it and 0xFFFFFF) }

    /** Nama warna dari palet, atau kode hex-nya. */
    fun name(hex: String): String {
        val n = normalize(hex) ?: return hex
        return palette.firstOrNull { it.hex == n }?.name ?: n
    }

    /** Jarak warna [a] ke [b] ("#RRGGBB"); tak terhingga bila salah satunya tidak diketahui. */
    fun distance(a: String?, b: String?): Double {
        val x = MeshColors.parseHex(a) ?: return Double.POSITIVE_INFINITY
        val y = MeshColors.parseHex(b) ?: return Double.POSITIVE_INFINITY
        return MeshColors.distance(x, y)
    }

    fun same(a: String?, b: String?): Boolean = distance(a, b) <= SAME
}
