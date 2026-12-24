package com.filatune.k2.backend.data

import com.filatune.k2.backend.model.Abrasive
import com.filatune.k2.backend.model.BaseParams
import com.filatune.k2.backend.model.CfsSupport
import com.filatune.k2.backend.model.DataSource
import com.filatune.k2.backend.model.Drying
import com.filatune.k2.backend.model.Filament
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.SupportStatus
import com.filatune.k2.backend.model.Traits
import com.filatune.k2.backend.data.MaterialTraits as T

/**
 * Katalog seluruh filamen. Baris "official" disalin apa adanya dari tabel parameter filamen Creality
 * (K2 Plus Filament Parameter.xlsx, seri K2) dengan urutan kolom yang dijelaskan di [BaseParams].
 */
object FilamentCatalog {

    private fun official(
        id: String,
        name: String,
        brand: String,
        traits: Traits,
        row: String,
        cfs: CfsSupport? = null,
        status: SupportStatus = SupportStatus.SUPPORTED,
        statusNote: String = "",
        tips: List<String> = emptyList(),
    ) = Filament(id, name, brand, DataSource.OFFICIAL, status, traits, BaseParams.parse(row), cfs, statusNote, tips)

    private fun generic(
        id: String,
        name: String,
        traits: Traits,
        row: String,
        cfs: CfsSupport? = null,
        status: SupportStatus = SupportStatus.SUPPORTED,
        statusNote: String = "",
        tips: List<String> = emptyList(),
    ) = Filament(id, name, "Umum", DataSource.GENERIC, status, traits, BaseParams.parse(row), cfs, statusNote, tips)

    private fun beyond(id: String, name: String, traits: Traits, reason: String) =
        Filament(id, name, "Umum", DataSource.GENERIC, SupportStatus.NOT_SUPPORTED, traits, null, CfsSupport.NO, reason)

    /** Baris resmi Creality, urutan sama dengan spreadsheet. */
    val official: List<Filament> = listOf(
        official("hyper-pla", "Hyper PLA", "Creality", T.PLA, "220|50|35|0.04|23|0.95|100/100|100/4|50|100|80|0.8|40",
            tips = listOf("PLA kecepatan tinggi: MVS 23 mm³/s, cocok untuk profil Cepat.")),
        official("ender-fast-pla", "Ender Fast PLA", "Creality", T.PLA, "220|50|35|0.04|23|0.95|100/100|100/6|50|100|80|0.8|40",
            tips = listOf("Creality menyarankan pengeringan sebelum dipakai.")),
        official("hyper-abs", "Hyper ABS", "Creality", T.ABS, "260|80|50|0.03|23|0.95|10/60|30/12|25|80|0|0.8|40",
            tips = listOf("ABS kecepatan tinggi dengan bed 80 °C (lebih rendah dari ABS umum).")),
        official("hyper-pla-cf", "Hyper PLA-CF", "Creality", T.PLA_CF, "220|50|35|0.04|23|0.95|100/100|100/8|50|100|0|1|40"),
        official("hp-asa", "HP-ASA", "Creality", T.ASA, "260|90|50|0.04|14|0.95|10/40|40/10|25|100|0|0.8|40"),
        official("hyper-petg", "Hyper PETG", "Creality", T.PETG, "240|70|35|0.05|23|0.98|40/80|30/8|25|100|0|1.2|40",
            tips = listOf("PETG kecepatan tinggi; suhu 240 °C lebih rendah dari PETG umum.")),
        official("hp-tpu", "HP-TPU", "Creality", T.TPU, "220|40|35|0.4|3|1|100/100|100/8|95|100|80|1.2|40",
            tips = listOf("Creality: MVS HP-TPU jangan melebihi 3 mm³/s.")),
        official("cr-tpu", "CR-TPU", "Creality", T.TPU, "220|40|35|0.34|2|1.02|100/100|100/8|95|100|80|1.2|30",
            tips = listOf("Creality: MVS CR-TPU jangan melebihi 2 mm³/s.")),
        official("cr-petg", "CR-PETG", "Creality", T.PETG, "250|70|35|0.05|16|0.95|40/80|30/8|25|100|0|1.2|40"),
        official("cr-abs", "CR-ABS", "Creality", T.ABS, "260|100|60|0.04|18|0.95|10/60|30/12|25|80|0|0.8|40"),
        official("cr-pla", "CR-PLA", "Creality", T.PLA, "220|50|35|0.04|18|0.95|100/100|100/4|50|100|80|0.8|40"),
        official("cr-silk", "CR-Silk", "Creality", T.PLA_SILK, "220|50|35|0.04|10|0.95|100/100|100/4|50|100|80|0.8|40",
            tips = listOf("Creality menyarankan pengeringan CR-Silk sebelum dipakai.")),
        official("cr-pla-matte", "CR-PLA Matte", "Creality", T.PLA_MATTE, "220|50|35|0.04|18|0.95|100/100|100/4|50|100|80|1.2|40"),
        official("cr-pla-fluo", "CR-PLA Fluo", "Creality", T.PLA, "220|50|35|0.044|18|0.95|100/100|100/4|50|100|80|0.8|40",
            tips = listOf("Warna fluoresen: hasil terbaik dengan suhu stabil dan tanpa kelembapan.")),
        official("en-pla-plus", "EN PLA+", "Creality", T.PLA.copy(strength = 3), "220|50|35|0.04|18|0.98|100/100|100/4|50|100|80|0.8|40",
            tips = listOf("PLA+ lebih ulet dari PLA biasa; cocok untuk part fungsional ringan.")),
        official("generic-pla", "Generic PLA", "Generic", T.PLA, "220|50|35|0.04|14|0.95|100/100|100/6|50|100|80|1.2|40",
            tips = listOf("Profil aman untuk PLA merek lain yang tidak ada di daftar.")),
        official("generic-abs", "Generic ABS", "Generic", T.ABS, "260|100|50|0.06|16|0.95|10/60|30/12|25|80|0|0.8|40"),
        official("generic-tpu", "Generic TPU", "Generic", T.TPU, "220|40|35|0.3|2|1|100/100|100/8|95|100|70|2|40",
            tips = listOf("Creality: untuk TPU non-Creality, MVS jangan melebihi 2 mm³/s, nozzle 220 °C.")),
        official("generic-petg", "Generic PETG", "Generic", T.PETG, "250|70|35|0.1|16|0.95|40/80|30/8|25|90|0|1.2|40"),
        official("generic-pla-silk", "Generic PLA-Silk", "Generic", T.PLA_SILK, "220|50|35|0.04|10|0.95|100/100|100/8|50|100|80|1.2|40"),
        official("generic-hips", "Generic HIPS", "Generic", T.HIPS, "240|100|50|0.05|10|0.95|30/80|30/10|10|80|0|0.8|40"),
        official("generic-pc", "Generic PC", "Generic", T.PC, "260|110|50|0.03|16|0.95|10/60|30/12|25|60|0|0.8|40",
            tips = listOf("Tabel CFS 2: PC kompatibel di K2 Pro (tidak di K2 standar).")),
        official("generic-asa", "Generic ASA", "Generic", T.ASA, "260|90|50|0.04|10|0.95|10/80|40/5|25|80|0|0.8|40"),
        official("cr-wood", "CR-Wood", "Creality", T.PLA_WOOD, "220|50|35|0.044|18|0.95|100/100|100/8|50|100|80|0.8|40",
            cfs = CfsSupport.NOT_LISTED),
        official("cr-pla-carbon", "CR-PLA Carbon", "Creality", T.PLA_CF, "220|50|35|0.04|18|0.95|100/100|100/8|50|100|80|0.8|40"),
        official("hp-ultra-pla", "HP Ultra PLA", "Creality", T.PLA, "220|50|35|0.04|18|0.95|100/100|100/4|50|100|80|0.8|40"),
        official("ender-pla", "Ender PLA", "Creality", T.PLA, "220|50|35|0.04|18|0.95|100/100|100/4|50|100|80|0.8|40"),
        official("generic-paht-cf", "Generic PAHT-CF", "Generic", T.PAHT_CF, "300|90|50|0.036|8|0.93|10/50|30/8|10|70|0|1.2|40",
            tips = listOf("Suhu resmi 300 °C = batas maksimum hotend K2 Pro.")),
        official("generic-pet-cf", "Generic PET-CF", "Generic", T.PET_CF, "290|90|40|0.034|8|0.95|10/50|30/8|10|70|0|1.2|40"),
        official("generic-pps-cf", "Generic PPS-CF", "Generic",
            T.beyond("Polyphenylene Sulfide + serat karbon", 300..320, 100..110, 50..60, "Tahan kimia & panas ±200 °C+.", "Part tahan kimia & panas ekstrem."),
            "310|105|50|0.058|6|0.95|10/50|30/8|10|70|0|1.2|40",
            cfs = CfsSupport.NO,
            status = SupportStatus.NOT_SUPPORTED,
            statusNote = "Suhu resmi 310 °C melebihi batas hotend K2 Pro (300 °C). Tabel CFS 2 Creality juga menandai PPS-CF tidak kompatibel untuk K2 Pro. Gunakan printer dengan hotend 350 °C (mis. K2 Plus)."),
        official("generic-pa6-cf", "Generic PA6-CF", "Generic", T.PA_CF, "300|60|35|0.048|8|0.93|10/50|30/8|10|70|0|1.2|40",
            cfs = CfsSupport.NO,
            status = SupportStatus.LIMITED,
            statusNote = "Tabel CFS 2 Creality menandai PA6-CF tidak kompatibel untuk K2 Pro, dan suhu resminya 300 °C tepat di batas hotend. Bila tetap dicetak: spool eksternal, filamen sangat kering, nozzle keras 0.6 mm."),
        official("generic-pa12-cf", "Generic PA12-CF", "Generic", T.PA_CF.copy(drying = T.PA_CF.drying.copy(note = "Wajib kering. Oven 80–90 °C 8–12 jam; PA12 menyerap air lebih sedikit dari PA6.")),
            "290|60|35|0.048|8|0.93|10/50|30/8|10|70|0|1.2|40", cfs = CfsSupport.NOT_LISTED),
        official("generic-pa612-cf", "Generic PA612-CF", "Generic", T.PA_CF, "290|60|35|0.048|8|0.93|10/50|30/8|10|70|0|1.2|40",
            tips = listOf("Tabel CFS 2: PA612-CF kompatibel di K2 Pro.")),
        official("generic-support-pa", "Generic Support for PA", "Generic", T.SUPPORT_PA, "290|80|35|0.034|6|0.95|10/60|30/8|0|70|0|1.5|40"),
        official("generic-support-pla", "Generic Support for PLA", "Generic", T.SUPPORT_PLA, "220|50|35|0.04|6|0.98|100/100|100/8|50|100|60|1.2|40"),
        official("generic-pva", "Generic PVA", "Generic", T.PVA, "220|50|35|0.04|6|1|100/100|100/8|50|100|60|1.2|40"),
        official("generic-bvoh", "Generic BVOH", "Generic", T.BVOH, "220|50|35|0.04|6|1|100/100|100/8|50|100|60|1.2|40"),
    )

    /** Filamen di luar tabel resmi: nilai dasar rekomendasi umum, disusun dalam batas K2 Pro. */
    val generic: List<Filament> = listOf(
        generic("pla-glow", "PLA Glow-in-the-Dark", T.PLA_PARTICLE.copy(polymer = "PLA + pigmen fosfor (strontium aluminat)", uses = "Tanda gelap, mainan, dekorasi menyala."),
            "220|50|35|0.04|12|0.95|100/100|100/6|50|100|80|0.8|40",
            tips = listOf("Pigmen glow sangat abrasif: nozzle kuningan bisa aus setelah ±1 kg.")),
        generic("pla-marble", "PLA Marble / Stone", T.PLA_PARTICLE.copy(
            polymer = "PLA + partikel mineral (efek marmer/batu)", abrasive = Abrasive.MILD,
            uses = "Patung, pot, dekorasi bertekstur batu.",
            tips = listOf("Partikel mineral sedikit abrasif: nozzle keras disarankan untuk pemakaian rutin.") + T.PLA.tips),
            "215|55|35|0.04|14|0.95|100/100|100/6|50|100|80|0.8|40"),
        generic("pla-metal", "PLA Metal-Fill (tembaga/perunggu)", T.PLA_PARTICLE.copy(
            polymer = "PLA + serbuk logam", preferredNozzle = 0.6, density = 3.0,
            uses = "Patung & dekorasi berbobot yang bisa dipoles seperti logam."),
            "215|55|35|0.04|8|1.0|100/100|100/8|50|100|80|0.8|30",
            tips = listOf("Sangat berat (±3 g/cm³): 1 kg filamen lebih pendek; atur densitas di slicer.")),
        generic("pla-gf", "PLA-GF", T.PLA_GF, "220|55|35|0.04|16|0.95|100/100|100/8|50|100|60|1.0|40", cfs = CfsSupport.PENDING),
        generic("petg-cf", "PETG-CF", T.PETG_CF, "250|70|35|0.05|12|0.95|40/80|30/8|25|90|0|1.0|40",
            tips = listOf("Halaman produk Creality Hyper PETG-CF: nozzle 240–260 °C, bed 70–90 °C, kipas 80%.")),
        generic("petg-gf", "PETG-GF", T.PETG_GF, "250|75|35|0.05|12|0.95|40/80|30/8|25|90|0|1.0|40"),
        generic("pet", "PET", T.PET, "260|75|35|0.05|14|0.95|20/60|30/8|25|90|0|1.0|40"),
        generic("pctg", "PCTG", T.PCTG, "250|75|35|0.05|14|0.95|30/70|30/8|25|90|0|1.0|40", cfs = CfsSupport.NOT_LISTED),
        generic("abs-gf", "ABS-GF", T.ABS_COMPOSITE.copy(polymer = "ABS + serat kaca"), "260|100|60|0.03|14|0.95|10/40|30/12|25|70|0|0.8|40",
            cfs = CfsSupport.PENDING),
        generic("abs-cf", "ABS-CF", T.ABS_COMPOSITE.copy(polymer = "ABS + serat karbon"), "260|100|60|0.03|12|0.95|10/40|30/12|25|70|0|0.8|40",
            cfs = CfsSupport.PENDING),
        generic("abs-fr", "ABS-FR (tahan api)", T.ABS.copy(polymer = "ABS flame-retardant (UL94 V-0, tergantung merek)", uses = "Housing elektronik & catu daya yang mensyaratkan tahan api."),
            "260|100|60|0.04|12|0.95|10/40|30/12|25|70|0|0.8|40", cfs = CfsSupport.PENDING),
        generic("asa-cf", "ASA-CF", T.ASA_CF, "265|95|55|0.03|10|0.95|10/40|40/10|25|80|0|0.8|40", cfs = CfsSupport.NOT_LISTED),
        generic("pc-abs", "PC-ABS", T.PC_ABS, "270|105|55|0.03|14|0.95|10/40|30/12|25|60|0|0.8|40", cfs = CfsSupport.NOT_LISTED),
        generic("pc-cf", "PC-CF", T.PC_CF, "290|105|60|0.03|8|0.95|0/30|30/12|20|50|0|0.8|40",
            cfs = CfsSupport.NO,
            status = SupportStatus.LIMITED,
            statusNote = "Tabel CFS 2 Creality menandai Creality PC-CF tidak kompatibel CFS (semua printer K2) dan parameter PC-CF generik belum dirilis. Cetak dari spool eksternal dengan nozzle keras."),
        generic("pa-nylon", "PA / Nylon (PA6, CoPA)", T.NYLON, "260|70|40|0.04|10|0.97|0/30|30/8|25|50|0|1.0|40",
            tips = listOf("Polymaker CoPA: nozzle 250–270 °C, bed ≤ 50 °C, kipas mati; kering 100 °C 8 jam (lihat lembar data merek Anda).")),
        generic("pa12", "PA12 (Nylon 12)",
            T.NYLON.copy(
                polymer = "Polyamide 12 (PA12)",
                drying = Drying(70, 80, 6, 8, true, "Serap air lebih rendah dari PA6; tetap keringkan 70–80 °C 6–8 jam."),
                heatNote = "Ulet, serap air rendah, tahan bahan kimia; ±60–70 °C.",
                uses = "Klip, engsel, part ulet tahan kimia, selang & konektor.",
            ),
            "255|70|40|0.04|10|0.97|0/30|30/8|25|50|0|1.0|40", cfs = CfsSupport.NOT_LISTED),
        generic("pa-gf", "PA-GF", T.PA_GF, "285|90|50|0.04|8|0.95|0/30|30/8|10|50|0|1.2|40", cfs = CfsSupport.PENDING),
        generic("pet-gf", "PET-GF", T.PET_GF, "280|85|40|0.035|8|0.95|10/50|30/8|10|70|0|1.2|40", cfs = CfsSupport.PENDING),
        generic("ppa-cf", "PPA-CF", T.PPA_CF, "300|100|60|0.03|6|0.95|0/30|30/8|10|50|0|1.2|40",
            cfs = CfsSupport.NO,
            status = SupportStatus.LIMITED,
            statusNote = "Halaman produk K2 Pro mencantumkan PPA-CF, tetapi tabel CFS 2 Creality menandai PPA-CF tidak kompatibel untuk K2 Pro. PPA-CF umumnya butuh 290–320 °C; K2 Pro maksimum 300 °C. Uji dulu dari spool eksternal."),
        generic("pp", "PP (Polypropylene)", T.PP, "235|90|40|0.05|10|0.95|20/50|30/8|25|80|0|1.0|40"),
        generic("pp-gf", "PP-GF", T.PP_GF, "245|90|40|0.05|8|0.95|20/50|30/8|25|80|0|1.0|40", cfs = CfsSupport.NOT_LISTED),
        generic("pvb", "PVB (bisa dihaluskan IPA)", T.PVB, "215|65|35|0.04|12|0.95|80/100|100/6|50|100|60|0.8|40"),
        generic("lw-pla", "LW-PLA (PLA ringan berbusa)", T.LW_PLA, "230|55|35|0.02|8|0.55|80/100|100/8|50|100|60|0.8|40"),
        generic("tpu-64d", "TPU 64D (keras)", T.TPU_HARD, "230|45|35|0.2|4|1.0|100/100|100/8|95|100|70|1.0|40"),
    )

    val beyondLimits: List<Filament> = listOf(
        beyond("tpu-soft", "TPU 90A / 85A / TPE (lunak)",
            T.TPU.copy(polymer = "TPU/TPE kekerasan ≤ 90A"),
            "Creality: TPU 90A, 80A, 75A, 70A atau lebih lunak tidak dapat dicetak di seri K2 karena terpipih roda ekstruder dan menyumbat nozzle. Gunakan TPU 95A."),
        beyond("pps", "PPS",
            T.beyond("Polyphenylene Sulfide", 300..320, 100..120, 60..90, "Tahan kimia & panas ±200 °C+.", "Part tahan kimia/panas ekstrem."),
            "PPS memerlukan nozzle 300–320 °C dan chamber tinggi; di luar rentang aman K2 Pro (nozzle 300 °C, chamber 60 °C)."),
        beyond("peek", "PEEK",
            T.beyond("Polyether Ether Ketone", 360..420, 120..160, 90..150, "Tahan ±250 °C, kelas medis/aerospace.", "Aerospace, medis, industri."),
            "PEEK memerlukan nozzle 360–420 °C, bed 120–160 °C, chamber ≥ 90 °C. Jauh di atas batas K2 Pro."),
        beyond("pekk", "PEKK",
            T.beyond("Polyether Ketone Ketone", 340..380, 110..140, 80..120, "Tahan ±250 °C.", "Aerospace, industri."),
            "PEKK memerlukan nozzle 340–380 °C dan chamber ≥ 80 °C. Di atas batas K2 Pro."),
        beyond("pei", "PEI (ULTEM 9085 / 1010)",
            T.beyond("Polyetherimide", 350..390, 140..160, 90..140, "Tahan api & panas ±170–210 °C.", "Aerospace, interior pesawat."),
            "PEI memerlukan nozzle 350–390 °C, bed 140–160 °C, chamber ≥ 90 °C. Di atas batas K2 Pro."),
        beyond("ppsu", "PPSU / PSU",
            T.beyond("Polyphenylsulfone / Polysulfone", 340..390, 130..160, 90..140, "Tahan sterilisasi uap.", "Medis, food-processing."),
            "PPSU/PSU memerlukan nozzle 340–390 °C dan chamber ≥ 90 °C. Di atas batas K2 Pro."),
        beyond("pom", "POM (Acetal / Delrin)",
            T.beyond("Polyoxymethylene", 210..230, 100..130, 40..60, "Licin & tahan aus.", "Bushing, gear presisi."),
            "Suhu POM masih terjangkau, tetapi POM hampir tidak menempel di PEI, warping berat, dan melepas formaldehida saat dipanaskan. Tidak direkomendasikan tanpa plat khusus & ventilasi industri."),
    )

    val all: List<Filament> = official + generic + beyondLimits

    fun byId(id: String): Filament? = all.firstOrNull { it.id == id }

    fun search(query: String, category: FilamentCategory?): List<Filament> {
        val q = query.trim().lowercase()
        return all.filter { f ->
            (category == null || f.category == category) &&
                (q.isEmpty() || f.name.lowercase().contains(q) || f.brand.lowercase().contains(q) ||
                    f.traits.polymer.lowercase().contains(q) || f.category.label.lowercase().contains(q))
        }
    }

    /** Filamen yang paling sering dipakai, untuk akses cepat di beranda. */
    val quickPicks = listOf("hyper-pla", "hyper-petg", "hyper-abs", "hp-asa", "generic-pc", "hp-tpu", "hyper-pla-cf", "generic-paht-cf")
}
