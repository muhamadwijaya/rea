package com.filatune.k2.backend.data

import com.filatune.k2.backend.model.Abrasive
import com.filatune.k2.backend.model.CfsSupport
import com.filatune.k2.backend.model.Cooling
import com.filatune.k2.backend.model.Drying
import com.filatune.k2.backend.model.FilamentCategory
import com.filatune.k2.backend.model.Traits

/**
 * Karakter per keluarga material. Suhu pengeringan mengikuti panduan pengeringan Creality
 * (pengering filamen / oven) bila tersedia; sisanya rentang umum produsen.
 */
internal object MaterialTraits {
    private const val CF_CLEAN =
        "Sebelum & sesudah mencetak, serta saat ganti material, panaskan nozzle 280–300 °C dan bersihkan bagian dalam dengan jarum pembersih (anjuran Creality)."
    private const val CF_NOZZLE =
        "Hindari nozzle 0.2 mm. Pilihan utama 0.6 mm, lalu 0.4 mm (layer 0.15–0.3 mm, kecepatan maks ±100 mm/s)."
    private const val HARD_NOZZLE = "Wajib nozzle keras (hardened steel / tungsten carbide / silicon carbide); nozzle kuningan cepat aus."

    val PLA = Traits(
        category = FilamentCategory.PLA,
        polymer = "Polylactic Acid (PLA)",
        nozzleRange = 190..230,
        bedRange = 45..65,
        chamberRange = 0..35,
        cooling = Cooling.HIGH,
        drying = Drying(50, 60, 8, 12, false, "Pengering Creality 55 °C 8–12 jam; oven 50–60 °C 8 jam."),
        cfs = CfsSupport.YES,
        plate = "PEI tekstur tanpa lem. Bila sudut terangkat: cuci plat dengan sabun cuci piring + air, lalu oles tipis lem stik.",
        enclosure = "Chamber 30–35 °C (preset Creality). Jangan memanaskan chamber; buka tutup atas bila ruangan panas atau cetakan sangat lama.",
        supportPairing = "Support for PLA / PLA itu sendiri; PETG sebagai lapisan antarmuka (tidak saling melekat); PVA/BVOH untuk support larut air.",
        strength = 2,
        heatResistance = 1,
        easeOfPrint = 5,
        heatNote = "Melunak ±55–60 °C (tidak untuk dasbor mobil / terik matahari).",
        uses = "Prototipe, model display, mainan, cosplay, edukasi.",
        density = 1.24,
        tips = listOf(
            "Chamber di atas 35 °C membuat PLA melunak di jalur filamen dan bisa menyumbat ekstruder.",
            "Filamen lembap memicu stringing dan permukaan kasar: simpan tertutup dengan silika.",
        ),
    )

    val PLA_SILK = PLA.copy(
        polymer = "PLA silk (PLA + aditif kilap)",
        easeOfPrint = 4,
        uses = "Vas, dekorasi, hadiah, model berkilau.",
        tips = listOf(
            "Kilau terbaik pada dinding luar yang lambat dan suhu stabil; hindari kipas tidak merata.",
            "Silk lebih lemah antar-layer: tidak untuk part beban.",
        ) + PLA.tips,
    )

    val PLA_MATTE = PLA.copy(
        polymer = "PLA matte (PLA + pengisi mineral)",
        abrasive = Abrasive.MILD,
        uses = "Model arsitektur, figur, produk dengan tampilan doff yang menyamarkan garis layer.",
        tips = listOf("Matte cenderung lebih rapuh dan menyerap lembap: keringkan sebelum dipakai (Creality menyarankan pengeringan).") + PLA.tips,
    )

    val PLA_WOOD = PLA.copy(
        polymer = "PLA + serbuk kayu",
        abrasive = Abrasive.MILD,
        minNozzle = 0.4,
        preferredNozzle = 0.6,
        vaseFriendly = true,
        density = 1.15,
        uses = "Dekorasi, miniatur furnitur, model bertekstur kayu (bisa diamplas & dipernis).",
        tips = listOf(
            "Gunakan nozzle ≥ 0.4 mm (0.6 mm lebih aman dari sumbatan serbuk).",
            "Jangan biarkan nozzle panas lama tanpa ekstrusi: serbuk kayu gosong dan menyumbat.",
        ) + PLA.tips,
    )

    val PLA_PARTICLE = PLA.copy(
        polymer = "PLA + partikel (glow / marmer / metal)",
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        uses = "Dekorasi, efek visual khusus.",
        tips = listOf(HARD_NOZZLE, "Gunakan nozzle ≥ 0.4 mm agar partikel tidak menyumbat.") + PLA.tips,
    )

    val PLA_CF = PLA.copy(
        category = FilamentCategory.COMPOSITE,
        polymer = "PLA + serat karbon",
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        preferredNozzle = 0.6,
        strength = 3,
        easeOfPrint = 4,
        vaseFriendly = false,
        density = 1.21,
        uses = "Part kaku & ringan, frame drone, jig ringan, tampilan doff premium.",
        tips = listOf(HARD_NOZZLE, CF_NOZZLE, CF_CLEAN) + PLA.tips,
    )

    val PLA_GF = PLA_CF.copy(
        polymer = "PLA + serat kaca",
        uses = "Part kaku dengan stabilitas dimensi baik, jig, fixture ringan.",
    )

    val PETG = Traits(
        category = FilamentCategory.PETG,
        polymer = "Polyethylene Terephthalate Glycol (PETG)",
        nozzleRange = 230..260,
        bedRange = 65..80,
        chamberRange = 0..35,
        cooling = Cooling.MEDIUM,
        drying = Drying(60, 65, 8, 12, false, "Pengering Creality 60 °C 8–12 jam; oven 65 °C 8 jam."),
        cfs = CfsSupport.YES,
        plate = "PEI tekstur ideal. Di PEI halus WAJIB lem stik sebagai pemisah: PETG bisa mencabik lapisan PEI.",
        enclosure = "Chamber 30–35 °C; pintu boleh ditutup. Tidak perlu pemanasan chamber.",
        supportPairing = "PLA atau Support for PLA sebagai antarmuka support (tidak saling melekat).",
        strength = 3,
        heatResistance = 2,
        easeOfPrint = 4,
        heatNote = "Tahan ±70 °C; ulet & tahan benturan, tahan bahan kimia ringan.",
        uses = "Part fungsional, wadah, bracket, part outdoor ringan.",
        elephantFoot = 0.15,
        density = 1.27,
        tips = listOf(
            "Stringing: keringkan filamen, turunkan suhu 5 °C, atau naikkan retraksi 0.2 mm.",
            "Jangan terlalu menekan layer pertama: PETG menempel di nozzle dan membentuk gumpalan.",
        ),
    )

    val PET = PETG.copy(
        polymer = "Polyethylene Terephthalate (PET)",
        nozzleRange = 250..275,
        bedRange = 70..85,
        heatNote = "Lebih kaku & tahan panas dibanding PETG (±75–80 °C).",
        uses = "Part fungsional kaku, wadah, part mekanis ringan.",
    )

    val PCTG = PETG.copy(
        polymer = "Polycyclohexylenedimethylene Terephthalate Glycol (PCTG)",
        nozzleRange = 240..265,
        strength = 4,
        heatNote = "Tahan benturan lebih tinggi dari PETG, ±70 °C; bening jernih.",
        uses = "Part bening, pelindung, part tahan benturan.",
    )

    val PETG_CF = PETG.copy(
        category = FilamentCategory.COMPOSITE,
        polymer = "PETG + serat karbon",
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        preferredNozzle = 0.6,
        strength = 4,
        vaseFriendly = false,
        uses = "Part kaku stabil dimensi, bracket, housing fungsional.",
        tips = listOf(HARD_NOZZLE, CF_NOZZLE, CF_CLEAN) + PETG.tips,
    )

    val PETG_GF = PETG_CF.copy(polymer = "PETG + serat kaca", uses = "Part kaku & ulet, fixture, part outdoor.")

    val ABS = Traits(
        category = FilamentCategory.STYRENIC,
        polymer = "Acrylonitrile Butadiene Styrene (ABS)",
        nozzleRange = 240..270,
        bedRange = 80..110,
        chamberRange = 40..60,
        cooling = Cooling.LOW,
        drying = Drying(65, 80, 8, 12, false, "Pengering Creality 65 °C 8–12 jam; oven 70–80 °C 8 jam."),
        cfs = CfsSupport.YES,
        plate = "PEI tekstur; oles tipis lem stik untuk part besar. Bersihkan plat dari minyak jari.",
        enclosure = "WAJIB tutup pintu & tutup atas. Panaskan chamber 10–15 menit sebelum mulai (chamber 50–60 °C).",
        supportPairing = "ABS itu sendiri atau HIPS (larut dalam limonene).",
        strength = 3,
        heatResistance = 4,
        easeOfPrint = 3,
        heatNote = "Tahan ±95–100 °C; bisa dihaluskan uap aseton.",
        uses = "Casing elektronik, part interior otomotif, part tahan panas.",
        brimMm = 5,
        elephantFoot = 0.15,
        density = 1.04,
        tips = listOf(
            "Uap styrene: gunakan filter udara printer dan ruangan berventilasi.",
            "Warping/retak: chamber 60 °C, kurangi kipas, tambah brim, jangan buka pintu saat mencetak.",
        ),
    )

    val ASA = ABS.copy(
        polymer = "Acrylonitrile Styrene Acrylate (ASA)",
        heatNote = "Tahan ±95 °C dan tahan UV/cuaca.",
        uses = "Part outdoor, aksesori kendaraan, signage, part terpapar matahari.",
    )

    val HIPS = ABS.copy(
        polymer = "High Impact Polystyrene (HIPS)",
        nozzleRange = 230..250,
        strength = 2,
        heatResistance = 3,
        heatNote = "Tahan ±90 °C; larut dalam d-limonene.",
        uses = "Support larut limonene untuk ABS, model ringan.",
        supportPairing = "Dipakai sebagai support untuk ABS (larut limonene).",
    )

    val ABS_COMPOSITE = ABS.copy(
        category = FilamentCategory.COMPOSITE,
        polymer = "ABS + serat (CF/GF)",
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        preferredNozzle = 0.6,
        strength = 4,
        vaseFriendly = false,
        uses = "Part kaku tahan panas, bracket otomotif, fixture.",
        tips = listOf(HARD_NOZZLE, CF_NOZZLE, CF_CLEAN) + ABS.tips,
    )

    val ASA_CF = ABS_COMPOSITE.copy(polymer = "ASA + serat karbon", uses = "Part outdoor kaku & tahan UV.")

    val PC = Traits(
        category = FilamentCategory.PC,
        polymer = "Polycarbonate (PC)",
        nozzleRange = 260..300,
        bedRange = 100..110,
        chamberRange = 50..60,
        cooling = Cooling.LOW,
        drying = Drying(80, 100, 8, 8, true, "Wajib kering. Oven 80–100 °C 8 jam (perhatikan batas panas spool)."),
        cfs = CfsSupport.YES,
        plate = "PEI tekstur + lem stik (juga sebagai pemisah agar PEI tidak rusak).",
        enclosure = "WAJIB tertutup penuh; chamber 50–60 °C, preheat sebelum mulai.",
        supportPairing = "PC itu sendiri dengan jarak antarmuka lebih renggang.",
        strength = 5,
        heatResistance = 5,
        easeOfPrint = 2,
        heatNote = "Tahan ±110–130 °C; sangat tahan benturan.",
        uses = "Part tahan panas & benturan, housing lampu, part teknik.",
        brimMm = 8,
        elephantFoot = 0.15,
        density = 1.20,
        tips = listOf(
            "PC sangat higroskopis: cetak langsung dari dryer box.",
            "Retak antar-layer: kipas 0–20%, chamber 60 °C, hindari angin dari luar.",
        ),
    )

    val PC_ABS = PC.copy(
        polymer = "Campuran PC/ABS",
        nozzleRange = 255..285,
        strength = 4,
        heatResistance = 4,
        easeOfPrint = 3,
        heatNote = "Tahan ±100–110 °C; lebih mudah dicetak dari PC murni.",
        uses = "Housing, part otomotif, part tahan benturan.",
    )

    val PC_CF = PC.copy(
        category = FilamentCategory.COMPOSITE,
        polymer = "PC + serat karbon",
        nozzleRange = 270..300,
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        preferredNozzle = 0.6,
        speedCap = 100,
        vaseFriendly = false,
        uses = "Part struktural tahan panas tinggi.",
        tips = listOf(HARD_NOZZLE, CF_NOZZLE, CF_CLEAN) + PC.tips,
    )

    val NYLON = Traits(
        category = FilamentCategory.NYLON,
        polymer = "Polyamide (PA6 / PA66 / CoPA)",
        nozzleRange = 250..280,
        bedRange = 50..90,
        chamberRange = 35..50,
        cooling = Cooling.LOW,
        drying = Drying(80, 90, 8, 12, true, "Wajib kering. Oven 80–90 °C 8–12 jam; cetak dari dryer box (RH < 20%)."),
        cfs = CfsSupport.YES,
        plate = "PEI tekstur + lem stik. Nylon melekat sangat kuat di PEI tanpa pemisah.",
        enclosure = "Tutup pintu; chamber 35–50 °C. Hindari aliran udara.",
        supportPairing = "Support for PA (mudah dilepas dari nylon).",
        strength = 4,
        heatResistance = 3,
        easeOfPrint = 2,
        heatNote = "Ulet & tahan aus; tahan ±70–80 °C (tanpa serat).",
        uses = "Gear, engsel hidup, bushing, part tahan aus.",
        brimMm = 5,
        density = 1.14,
        tips = listOf(
            "Nylon menyerap air dalam hitungan jam: keringkan dan cetak dari dryer box.",
            "Letupan/gelembung & permukaan kusam = filamen basah.",
        ),
    )

    val PA_GF = NYLON.copy(
        category = FilamentCategory.COMPOSITE,
        polymer = "Nylon + serat kaca",
        nozzleRange = 270..300,
        bedRange = 60..100,
        chamberRange = 35..60,
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        preferredNozzle = 0.6,
        speedCap = 100,
        strength = 5,
        heatResistance = 4,
        vaseFriendly = false,
        density = 1.25,
        uses = "Part struktural tangguh, gear beban, fixture industri.",
        tips = listOf(HARD_NOZZLE, CF_NOZZLE, CF_CLEAN) + NYLON.tips,
    )

    val PA_CF = PA_GF.copy(
        polymer = "Nylon + serat karbon",
        nozzleRange = 280..300,
        heatNote = "Kaku & tahan panas; PAHT-CF tahan hingga ±150 °C ke atas.",
        uses = "Part struktural, jig & fixture, drone, otomotif.",
        density = 1.20,
    )

    val PAHT_CF = PA_CF.copy(
        polymer = "Nylon suhu tinggi (PAHT) + serat karbon",
        heatResistance = 5,
        drying = Drying(80, 100, 4, 8, true, "Wajib kering. Oven 80–100 °C 4–8 jam."),
    )

    val PPA_CF = PA_CF.copy(
        polymer = "Polyphthalamide (PPA) + serat karbon",
        heatResistance = 5,
        drying = Drying(100, 120, 8, 12, true, "Wajib kering. Oven 100–120 °C 8–12 jam; pastikan spool tahan panas."),
    )

    val PET_CF = PA_CF.copy(
        polymer = "PET + serat karbon",
        nozzleRange = 270..300,
        bedRange = 70..100,
        chamberRange = 35..60,
        drying = Drying(100, 120, 8, 8, true, "Wajib kering. Oven 100–120 °C 8 jam; pastikan spool tahan panas."),
        plate = "PEI tekstur + lem stik.",
        supportPairing = "Support for PA / PET-CF itu sendiri.",
        heatNote = "Sangat stabil dimensi, rendah serap air, tahan ±120 °C+.",
        uses = "Part presisi tahan panas, fixture, part mesin.",
        density = 1.30,
    )

    val PET_GF = PET_CF.copy(polymer = "PET + serat kaca", uses = "Part kaku tahan panas, isolator, fixture.")

    val TPU = Traits(
        category = FilamentCategory.FLEXIBLE,
        polymer = "Thermoplastic Polyurethane (TPU 95A)",
        nozzleRange = 210..235,
        bedRange = 35..60,
        chamberRange = 0..35,
        cooling = Cooling.HIGH,
        drying = Drying(65, 75, 8, 12, true, "Wajib kering. Creality: 70 °C 8 jam (forced-air) memperbaiki stringing & sumbatan."),
        cfs = CfsSupport.NO,
        plate = "PEI halus/tekstur dengan bed ≥ 40 °C. Oles lem stik sebagai pemisah bila TPU terlalu lengket.",
        enclosure = "Lepas tutup atas: filamen diumpankan langsung ke ekstruder (tanpa tabung PTFE).",
        supportPairing = "TPU itu sendiri dengan jarak Z lebih besar, atau PLA sebagai antarmuka.",
        strength = 3,
        heatResistance = 2,
        easeOfPrint = 2,
        heatNote = "Elastis & tahan abrasi; tahan ±60–80 °C.",
        uses = "Seal, gasket, casing HP, roda, peredam getaran.",
        flexible = true,
        minNozzle = 0.4,
        zHop = 0.0,
        elephantFoot = 0.1,
        density = 1.21,
        tips = listOf(
            "JANGAN dimuat di CFS. Lepas tutup atas, cabut tabung PTFE dari ekstruder, umpankan TPU langsung (panduan Creality).",
            "Matikan \"Auto PA Calibration\" dan \"Flow Ratio Calibration\" di Print Settings saat mencetak TPU.",
            "Bersihkan sisa filamen bersuhu tinggi (> 240 °C) dari nozzle sebelum memuat TPU.",
            "Hanya TPU 95A atau lebih keras. Creality: 90A dan lebih lunak tidak dapat dicetak di seri K2.",
        ),
    )

    val SUPPORT_PLA = PLA.copy(
        category = FilamentCategory.SUPPORT,
        polymer = "Material antarmuka support untuk PLA",
        cfs = CfsSupport.NOT_LISTED,
        vaseFriendly = false,
        strength = 1,
        uses = "Antarmuka support yang mudah dilepas dari PLA.",
        drying = Drying(60, 70, 6, 12, false, "Pengering Creality 60 °C 8–12 jam; oven 60–70 °C 6–8 jam."),
        tips = listOf(
            "Pakai hanya sebagai lapisan antarmuka (support interface) agar hemat & cepat.",
            "Atur jarak Z antarmuka 0 mm bila memakai material antarmuka berbeda.",
        ),
    )

    val PVA = SUPPORT_PLA.copy(
        polymer = "Polyvinyl Alcohol (PVA) — larut air",
        cfs = CfsSupport.DRY_FIRST,
        drying = Drying(70, 85, 8, 16, true, "Wajib kering. Pengering Creality 70 °C 16 jam; oven 75–85 °C 8–12 jam."),
        uses = "Support larut air untuk PLA/PETG; geometri internal kompleks.",
        tips = listOf(
            "Simpan selalu kering: PVA basah langsung menyumbat dan rapuh.",
            "Larutkan di air hangat mengalir; ganti air beberapa kali.",
        ),
    )

    val BVOH = PVA.copy(
        polymer = "Butenediol Vinyl Alcohol (BVOH) — larut air",
        drying = Drying(60, 65, 6, 16, true, "Wajib kering. Pengering Creality 65 °C 8–16 jam; oven 60 °C 6–16 jam."),
        uses = "Support larut air lebih cepat dari PVA; cocok untuk PLA, PETG, ABS.",
    )

    val SUPPORT_PA = NYLON.copy(
        category = FilamentCategory.SUPPORT,
        polymer = "Material antarmuka support untuk PA/PET",
        cfs = CfsSupport.NOT_LISTED,
        nozzleRange = 270..300,
        bedRange = 60..100,
        vaseFriendly = false,
        strength = 1,
        drying = Drying(70, 85, 8, 16, true, "Pengering Creality 70 °C 16 jam; oven 75–85 °C 8–12 jam."),
        uses = "Antarmuka support untuk nylon dan komposit PA-CF / PET-CF.",
        tips = listOf("Pakai sebagai antarmuka support untuk PA/PA-CF/PET-CF; jarak Z antarmuka 0 mm."),
    )

    val PP = Traits(
        category = FilamentCategory.SPECIAL,
        polymer = "Polypropylene (PP)",
        nozzleRange = 220..250,
        bedRange = 80..100,
        chamberRange = 0..40,
        cooling = Cooling.MEDIUM,
        drying = Drying(55, 65, 6, 8, false, "Serap air rendah; keringkan bila disimpan lama."),
        cfs = CfsSupport.YES,
        plate = "PP TIDAK menempel di PEI! Gunakan lembar PP / selotip packing PP di atas plat, atau lem khusus PP.",
        enclosure = "Tutup pintu; chamber 35–40 °C untuk mengurangi warping.",
        supportPairing = "PP itu sendiri.",
        strength = 3,
        heatResistance = 3,
        easeOfPrint = 1,
        heatNote = "Tahan bahan kimia & lelah lentur (engsel hidup); tahan ±90 °C.",
        uses = "Wadah tahan kimia, engsel hidup, part food-grade (sesuai sertifikasi filamen).",
        brimMm = 8,
        density = 0.90,
        tips = listOf("PP sangat mudah warping: brim lebar, kipas rendah, pintu tertutup."),
    )

    val PP_GF = PP.copy(
        category = FilamentCategory.COMPOSITE,
        polymer = "PP + serat kaca",
        nozzleRange = 230..260,
        abrasive = Abrasive.HIGH,
        minNozzle = 0.4,
        vaseFriendly = false,
        strength = 4,
        easeOfPrint = 2,
        uses = "Part kaku tahan kimia, wadah industri.",
        tips = listOf(HARD_NOZZLE) + PP.tips,
    )

    val PVB = PLA.copy(
        category = FilamentCategory.SPECIAL,
        polymer = "Polyvinyl Butyral (PVB)",
        nozzleRange = 200..230,
        bedRange = 60..75,
        cfs = CfsSupport.NOT_LISTED,
        heatNote = "Mirip PLA; bisa dihaluskan dengan uap IPA hingga mengilap.",
        uses = "Model bening/mengilap setelah dihaluskan uap IPA.",
        tips = listOf("Haluskan dengan uap isopropil alkohol 99% di wadah tertutup; jauh dari api.") + PLA.tips,
    )

    val LW_PLA = PLA.copy(
        category = FilamentCategory.SPECIAL,
        polymer = "PLA ringan berbusa (LW-PLA)",
        nozzleRange = 200..250,
        cfs = CfsSupport.NOT_LISTED,
        minNozzle = 0.4,
        vaseFriendly = true,
        density = 1.20,
        easeOfPrint = 3,
        uses = "Pesawat RC, model ringan, cosplay besar.",
        tips = listOf(
            "Busa aktif ±230–250 °C: makin panas makin mengembang, flow ratio harus diturunkan (0.45–0.6).",
            "Di 200–210 °C tanpa busa: pakai flow ratio ±0.95 seperti PLA biasa.",
            "Kalibrasi flow wajib; nilai di sini titik awal untuk mode berbusa.",
        ),
    )

    val TPU_HARD = TPU.copy(
        polymer = "TPU 64D (keras)",
        nozzleRange = 215..240,
        easeOfPrint = 3,
        uses = "Part semi-fleksibel tahan aus, roda, bumper.",
        tips = listOf(
            "Tabel CFS 2 Creality: TPU 64D tidak kompatibel CFS di semua printer K2; gunakan spool eksternal.",
            "Lebih kaku dari 95A sehingga lebih mudah diumpankan; tetap keringkan sebelum dipakai.",
        ),
    )

    /** Material yang kebutuhannya melebihi batas K2 Pro; ditampilkan agar pengguna tahu alasannya. */
    fun beyond(polymer: String, nozzle: IntRange, bed: IntRange, chamber: IntRange, heatNote: String, uses: String) = Traits(
        category = FilamentCategory.HIGH_PERF,
        polymer = polymer,
        nozzleRange = nozzle,
        bedRange = bed,
        chamberRange = chamber,
        cooling = Cooling.LOW,
        drying = Drying(120, 150, 4, 6, true, "Material suhu tinggi wajib kering."),
        cfs = CfsSupport.NO,
        plate = "Plat khusus suhu tinggi.",
        enclosure = "Membutuhkan chamber jauh di atas 60 °C.",
        supportPairing = "—",
        strength = 5,
        heatResistance = 5,
        easeOfPrint = 1,
        heatNote = heatNote,
        uses = uses,
        vaseFriendly = false,
    )
}
