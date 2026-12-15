package com.filatune.k2.backend.engine

import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.K2Pro
import com.filatune.k2.backend.model.Origin
import com.filatune.k2.backend.model.ProfileResult
import com.filatune.k2.backend.model.ProfileValues
import com.filatune.k2.backend.model.nozzleLabel

/** Satu baris parameter: label Indonesia, nama kolom di Creality Print, nilai, dan asal nilai. */
data class SheetRow(val label: String, val slicerField: String, val value: String, val origin: Origin)

data class SheetSection(val title: String, val rows: List<SheetRow>)

/**
 * Mengubah [ProfileValues] menjadi bagian-bagian yang mengikuti tab Creality Print
 * (Filament → Process: Quality / Strength / Speed / Others).
 */
object ProfileSheet {

    fun build(v: ProfileValues): List<SheetSection> {
        val base = v.filament.base ?: return emptyList()
        val src = if (v.filament.source == DataSource.OFFICIAL) Origin.OFFICIAL else Origin.GENERIC
        fun from(same: Boolean) = if (same) src else Origin.DERIVED
        val at04 = v.nozzle == 0.4
        val d = Origin.DERIVED
        val t = v.filament.traits

        val temperature = SheetSection(
            "Suhu",
            listOf(
                SheetRow("Nozzle", "Nozzle temperature", "${v.nozzleTemp} °C", from(v.nozzleTemp == base.nozzleTemp)),
                SheetRow("Nozzle layer pertama", "Nozzle – Initial layer", "${v.nozzleTempFirstLayer} °C", from(v.nozzleTempFirstLayer == base.nozzleTemp)),
                SheetRow("Rentang aman nozzle", "Recommended nozzle temperature", "${t.nozzleRange.first}–${minOf(t.nozzleRange.last, K2Pro.MAX_NOZZLE_TEMP)} °C", Origin.GENERIC),
                SheetRow("Bed (plat PEI)", "Bed temperature", "${v.bedTemp} °C", src),
                SheetRow("Bed layer pertama", "Bed – Initial layer", "${v.bedTempFirstLayer} °C", src),
                SheetRow("Chamber", "Chamber temperature", "${v.chamberTemp} °C (${chamberMode(v.chamberTemp)})", from(v.chamberTemp == base.chamberTemp)),
            ),
        )

        val flow = SheetSection(
            "Aliran & kalibrasi",
            listOf(
                SheetRow("Max volumetric speed (MVS)", "Max volumetric speed", "${fmt(v.maxVolumetricSpeed)} mm³/s", if (at04) src else d),
                SheetRow("Flow ratio", "Flow ratio", fmt(v.flowRatio), src),
                SheetRow("Pressure advance (K)", "Pressure advance", fmt(v.pressureAdvance), if (at04) src else d),
                SheetRow("Diameter filamen", "Diameter", "1.75 mm", src),
                SheetRow("Densitas", "Density", "${fmt(t.density)} g/cm³", Origin.GENERIC),
            ),
        )

        val cooling = SheetSection(
            "Pendinginan",
            listOf(
                SheetRow("Kipas part minimum", "Min fan speed threshold", "${v.fanMin}% bila layer > ${v.fanMinLayerTime} s", from(v.fanMin == base.fanMin)),
                SheetRow("Kipas part maksimum", "Max fan speed threshold", "${v.fanMax}% bila layer < ${v.slowDownLayerTime} s", from(v.fanMax == base.fanMax)),
                SheetRow("Waktu layer minimum", "Slow printing down for better layer cooling", "${v.slowDownLayerTime} s", src),
                SheetRow("Kipas mati di layer awal", "No cooling for the first", "${v.noFanFirstLayers} layer", d),
                SheetRow("Ambang overhang", "Cooling overhang threshold", "${v.overhangThreshold}%", src),
                SheetRow("Kipas overhang & jembatan", "Overhang fan speed", "${v.overhangFan}%", src),
                SheetRow("Kipas bantu (samping)", "Auxiliary part cooling fan", "${v.auxFan}%", from(v.auxFan == base.auxFan)),
            ),
        )

        val retraction = SheetSection(
            "Retraksi",
            listOf(
                SheetRow("Panjang retraksi", "Retraction length", "${fmt(v.retractLength)} mm", src),
                SheetRow("Kecepatan retraksi", "Retraction speed", "${v.retractSpeed} mm/s", src),
                SheetRow("Z-hop", "Z hop when retract", if (v.zHop > 0) "${fmt(v.zHop)} mm (Spiral)" else "0 (mati)", d),
                SheetRow("Wipe saat retraksi", "Wipe while retracting", if (v.wipe) "Aktif" else "Mati", d),
            ),
        )

        val quality = SheetSection(
            "Kualitas (layer & lebar garis)",
            listOf(
                SheetRow("Tinggi layer", "Layer height", "${fmt(v.layerHeight)} mm", d),
                SheetRow("Tinggi layer pertama", "Initial layer height", "${fmt(v.firstLayerHeight)} mm", d),
                SheetRow("Lebar garis default", "Line width – Default", "${fmt(v.widths.default)} mm", d),
                SheetRow("Lebar layer pertama", "Line width – Initial layer", "${fmt(v.widths.firstLayer)} mm", d),
                SheetRow("Lebar dinding luar", "Line width – Outer wall", "${fmt(v.widths.outerWall)} mm", d),
                SheetRow("Lebar dinding dalam", "Line width – Inner wall", "${fmt(v.widths.innerWall)} mm", d),
                SheetRow("Lebar permukaan atas", "Line width – Top surface", "${fmt(v.widths.topSurface)} mm", d),
                SheetRow("Lebar infill", "Line width – Sparse infill", "${fmt(v.widths.sparseInfill)} mm", d),
                SheetRow("Lebar infill padat", "Line width – Internal solid infill", "${fmt(v.widths.solidInfill)} mm", d),
                SheetRow("Lebar support", "Line width – Support", "${fmt(v.widths.support)} mm", d),
                SheetRow("Posisi seam", "Seam position", v.seam, d),
                SheetRow("Kompensasi elephant foot", "Elephant foot compensation", "${fmt(v.elephantFoot)} mm", d),
            ) + (v.ironing?.let {
                listOf(SheetRow("Ironing", "Ironing type / flow / spacing / speed", "Top surfaces · ${it.flowPercent}% · ${fmt(it.spacing)} mm · ${it.speed} mm/s", d))
            } ?: emptyList()),
        )

        val strength = SheetSection(
            "Kekuatan (dinding, atap, infill)",
            listOf(
                SheetRow("Jumlah dinding", "Wall loops", "${v.walls}", d),
                SheetRow("Layer atas", "Top shell layers", if (v.spiralVase) "0 (vas)" else "${v.topLayers} (≈ ${fmt(v.topLayers * v.layerHeight)} mm)", d),
                SheetRow("Layer bawah", "Bottom shell layers", "${v.bottomLayers} (≈ ${fmt(v.bottomLayers * v.layerHeight)} mm)", d),
                SheetRow("Pola permukaan atas", "Top surface pattern", v.topPattern, d),
                SheetRow("Kepadatan infill", "Sparse infill density", "${v.infillPercent}%", d),
                SheetRow("Pola infill", "Sparse infill pattern", v.infillPattern, d),
                SheetRow("Mode vas spiral", "Spiral vase", if (v.spiralVase) "Aktif" else "Mati", d),
            ),
        )

        val s = v.speeds
        val speed = SheetSection(
            "Kecepatan (mm/s)",
            listOf(
                SheetRow("Layer pertama", "Initial layer", "${s.firstLayer}", d),
                SheetRow("Infill layer pertama", "Initial layer infill", "${s.firstLayerInfill}", d),
                SheetRow("Dinding luar", "Outer wall", "${s.outerWall}", d),
                SheetRow("Dinding dalam", "Inner wall", "${s.innerWall}", d),
                SheetRow("Permukaan atas", "Top surface", "${s.topSurface}", d),
                SheetRow("Infill jarang", "Sparse infill", "${s.sparseInfill}", d),
                SheetRow("Infill padat", "Internal solid infill", "${s.solidInfill}", d),
                SheetRow("Gap fill", "Gap infill", "${s.gapFill}", d),
                SheetRow("Support", "Support", "${s.support}", d),
                SheetRow("Jembatan (bridge)", "Bridge", "${s.bridge}", d),
                SheetRow("Travel", "Travel", "${s.travel}", d),
                SheetRow("Laju alir infill aktual", "≈ layer × lebar × kecepatan", "${fmt(v.infillFlow)} / ${fmt(v.maxVolumetricSpeed)} mm³/s", d),
            ),
        )

        val a = v.accels
        val accel = SheetSection(
            "Akselerasi (mm/s²)",
            listOf(
                SheetRow("Normal", "Normal printing", "${a.normal}", d),
                SheetRow("Dinding luar", "Outer wall", "${a.outerWall}", d),
                SheetRow("Dinding dalam", "Inner wall", "${a.innerWall}", d),
                SheetRow("Permukaan atas", "Top surface", "${a.topSurface}", d),
                SheetRow("Infill jarang", "Sparse infill", "${a.sparseInfill}", d),
                SheetRow("Travel", "Travel", "${a.travel}", d),
                SheetRow("Layer pertama", "Initial layer", "${a.firstLayer}", d),
            ),
        )

        val adhesion = SheetSection(
            "Adhesi & support",
            listOf(
                SheetRow("Brim", "Brim width", if (v.brimMm > 0) "${v.brimMm} mm (Outer brim only)" else "Auto / tanpa brim", d),
                SheetRow("Jarak Z atas support", "Top Z distance", "${fmt(v.supportTopZ)} mm", d),
                SheetRow("Tipe support", "Support type", "Tree (auto) untuk model organik; Normal untuk part mekanis", d),
                SheetRow("Pasangan support", "Support/raft interface filament", t.supportPairing, Origin.GENERIC),
                SheetRow("Plat & adhesi", "Plate type", t.plate, Origin.GENERIC),
            ),
        )

        return listOf(temperature, flow, cooling, retraction, quality, strength, speed, accel, adhesion)
    }

    fun chamberMode(temp: Int) = when {
        temp <= 0 -> "mati"
        temp <= K2Pro.CHAMBER_FAN_ONLY_MAX -> "mode kipas"
        else -> "pemanas aktif"
    }

    /** Teks siap salin/bagikan untuk satu profil. */
    fun shareText(result: ProfileResult): String = when (result) {
        is ProfileResult.Blocked -> buildString {
            appendLine("${result.filament.name} — ${result.option.label} — nozzle ${nozzleLabel(result.nozzle)} mm")
            appendLine("TIDAK DISARANKAN: ${result.reason}")
            appendLine("Alternatif: ${result.alternative}")
        }
        is ProfileResult.Ready -> buildString {
            val v = result.values
            appendLine("FilaTune K2 — setting untuk ${K2Pro.NAME}")
            appendLine("${v.filament.name} (${v.filament.brand}) · ${v.option.label} · nozzle ${nozzleLabel(v.nozzle)} mm")
            appendLine("Sumber dasar: ${v.filament.source.label}")
            for (section in build(v)) {
                appendLine()
                appendLine("[${section.title}]")
                for (row in section.rows) appendLine("• ${row.label} (${row.slicerField}): ${row.value}")
            }
            if (result.advice.isNotEmpty()) {
                appendLine()
                appendLine("[Catatan]")
                result.advice.forEach { appendLine("• ${it.text}") }
            }
            appendLine()
            append("Tidak berafiliasi dengan Creality. Selalu verifikasi dengan kalibrasi.")
        }
    }
}
