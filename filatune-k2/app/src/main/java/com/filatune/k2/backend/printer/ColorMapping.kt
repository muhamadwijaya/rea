package com.filatune.k2.backend.printer

import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.slicer.MeshColors
import com.filatune.k2.backend.slicer.ModelColor
import com.filatune.k2.backend.slicer.ToolPlan
import com.filatune.k2.backend.slicer.ToolSpec

/**
 * Pemetaan warna model ke slot CFS A–D (unit 1–4) dan pembentukan alat G-code untuk cetak multi-warna.
 */
object ColorMapping {
    /** Semua slot CFS yang bisa dipilih: 1A..1D, 2A..2D, 3A..3D, 4A..4D. */
    val SLOTS: List<String> = (1..4).flatMap { b -> (0..3).map { "$b${'A' + it}" } }

    /**
     * Saran slot untuk setiap warna [palette] (luas permukaan [shares]): warna terluas lebih dulu memilih slot CFS terisi
     * yang warnanya paling mirip (jenis bahan sama dengan [filament] diutamakan), satu slot per warna selama masih ada.
     * Tanpa data CFS: slot berurutan 1A, 1B, 1C, 1D, 2A, …
     */
    fun suggest(palette: List<ModelColor>, shares: DoubleArray?, cfs: CfsInfo?, filament: Filament?): List<String> {
        val loaded = cfs?.takeIf { it.detected }?.loaded.orEmpty()
        if (loaded.isEmpty()) return palette.indices.map { SLOTS[it % SLOTS.size] }
        val order = palette.indices.sortedByDescending { shares?.getOrNull(it) ?: 0.0 }
        val out = arrayOfNulls<String>(palette.size)
        val used = HashSet<String>()
        for (i in order) {
            val free = loaded.filter { it.label !in used }.ifEmpty { loaded }
            val best = free.minBy { s -> cost(palette[i].argb, s, filament) }
            out[i] = best.label
            used += best.label
        }
        return out.map { it ?: SLOTS[0] }
    }

    private fun cost(argb: Int, s: CfsSlot, filament: Filament?): Double {
        val c = s.color?.let { MeshColors.parseHex(it) }
        val d = if (c == null) 400.0 else MeshColors.distance(argb, c)
        val typePenalty = if (filament != null && FilamentRouting.score(s, filament) == 0) 250.0 else 0.0
        return d + typePenalty
    }

    /**
     * Alat G-code dari pemetaan [slots] (per warna palet): satu alat per slot berbeda, urut menurut slot.
     * null bila hanya satu slot dipakai (cetak satu warna) atau pemetaan kosong.
     */
    fun plan(palette: List<ModelColor>, slots: List<String>, cfs: CfsInfo?, filament: Filament?): ToolPlan? {
        if (slots.isEmpty() || palette.size < 2) return null
        val labels = palette.indices.map { i -> slots.getOrNull(i)?.takeIf { it in SLOTS } ?: SLOTS[0] }
        val distinct = labels.distinct().sortedBy { SLOTS.indexOf(it) }
        if (distinct.size < 2) return null
        val typeCode = filament?.let { FilamentRouting.typeOf(it.name).first } ?: ""
        val tools = distinct.map { label ->
            val (box, idx) = FilamentRouting.parseSlot(label)!!
            val slot = cfs?.slot(box, idx)?.takeIf { it.loaded }
            val firstColor = palette[labels.indexOf(label)].hex
            ToolSpec(label, slot?.color ?: firstColor, slot?.type?.takeIf { it.isNotBlank() } ?: typeCode)
        }
        return ToolPlan(labels.map { distinct.indexOf(it) }, tools)
    }
}
