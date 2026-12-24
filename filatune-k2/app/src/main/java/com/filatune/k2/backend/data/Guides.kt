package com.filatune.k2.backend.data

data class GuideSection(val heading: String, val items: List<String>, val numbered: Boolean = false, val note: String = "")

data class Guide(val id: String, val title: String, val subtitle: String, val sections: List<GuideSection>)

data class SourceLink(val title: String, val url: String)

object Guides {

    val calibration = Guide(
        "calibration", "Alur Kalibrasi", "Urutan kalibrasi profesional untuk filamen baru",
        listOf(
            GuideSection(
                "Persiapan",
                listOf(
                    "Perbarui firmware printer dan Creality Print ke versi terbaru.",
                    "Keringkan filamen sesuai tabel pengeringan; filamen lembap membuat semua hasil kalibrasi meleset.",
                    "Cuci plat PEI dengan sabun cuci piring + air, keringkan, jangan sentuh permukaannya.",
                    "Pilih preset filamen terdekat di Creality Print sebagai titik awal (aplikasi ini menunjukkan nilainya).",
                ),
            ),
            GuideSection(
                "Urutan kalibrasi",
                listOf(
                    "Print Calibration (di layar/slicer): aktifkan saat ganti jenis filamen, setelah printer dipindah, atau setelah update firmware. Isinya auto-leveling, kalibrasi flow, dan deteksi layer pertama.",
                    "Z-offset: cetak satu layer persegi; garis harus menyatu rata tanpa celah dan tanpa bergelombang. Ubah per 0.01–0.02 mm.",
                    "Temperature tower: uji rentang aman per 5 °C. Pilih suhu dengan jembatan rapi, stringing minimal, dan ikatan layer kuat.",
                    "Flow ratio: K2 Pro dapat mengkalibrasi aliran otomatis lewat kamera AI nozzle. Untuk kalibrasi manual: uji kasar lalu halus; flow baru = flow lama × (100 + modifier) / 100.",
                    "Pressure advance: gunakan Auto PA Calibration, atau pola PA/PA tower manual. Pilih nilai dengan sudut paling tajam tanpa celah setelah sudut.",
                    "Max volumetric speed: naikkan laju alir bertahap sampai permukaan kasar/ekstrusi kurang; pakai 80–90% dari titik gagal.",
                    "Retraksi (direct drive): uji 0.4–1.6 mm per 0.2 mm pada 40 mm/s; ambil nilai terkecil yang bebas stringing.",
                    "Toleransi & dimensi: cetak kubus 20 mm / uji lubang; koreksi X-Y hole/contour compensation dan shrinkage untuk ABS/PC/PA.",
                    "Simpan sebagai preset filamen sendiri (nama: merek + material + warna) agar mudah dipakai ulang.",
                ),
                numbered = true,
            ),
            GuideSection(
                "Kapan kalibrasi ulang",
                listOf(
                    "Ganti merek atau warna filamen (pigmen mengubah aliran).",
                    "Ganti diameter atau jenis nozzle (PA & MVS berubah).",
                    "Hasil tiba-tiba memburuk setelah filamen disimpan lama (cek kelembapan dulu).",
                ),
            ),
        ),
    )

    val chamber = Guide(
        "chamber", "Suhu Chamber K2 Pro", "Logika pemanas & rekomendasi per material",
        listOf(
            GuideSection(
                "Logika pengaturan (wiki Creality K2 Pro)",
                listOf(
                    "T = 0 °C: kipas chamber dan pemanas chamber mati.",
                    "0 < T ≤ 40 °C: rentang kontrol kipas. Contoh 35 °C → kipas chamber menyala bila suhu di atas 35 °C; pemanas tidak aktif.",
                    "40 < T ≤ 60 °C: pemanas aktif. Contoh 45 °C → pemanas menyala bila di bawah 45 °C; kipas chamber tidak aktif.",
                    "Maksimum chamber K2 Pro adalah 60 °C.",
                ),
            ),
            GuideSection(
                "Rekomendasi per material",
                listOf(
                    "PLA, PETG, TPU, BVOH, PVA: 30–35 °C. Chamber panas melunakkan filamen dan bisa memacetkan ekstruder.",
                    "ABS, ASA, HIPS: 50–60 °C (Creality: ABS & ASA idealnya 60 °C).",
                    "PC, PC-ABS: 50–60 °C.",
                    "PAHT-CF: 50 °C · PET-CF: 40 °C · PA6/PA12/PA612-CF: 35 °C (tabel resmi).",
                    "Material teknik (ABS, ASA, PC, PA-CF, PAHT-CF, PET-CF, PPA-CF) mendapat manfaat: warping berkurang, tidak retak, ikatan layer lebih kuat.",
                ),
            ),
            GuideSection(
                "Catatan penting",
                listOf(
                    "Tutup pintu depan dan tutup atas untuk ABS/ASA/PC/PA.",
                    "Di ruangan < 15 °C dengan listrik 110 V, chamber mungkin tidak mencapai 60 °C: tambahkan insulasi.",
                    "Bila pemanas lama bekerja tanpa mencapai target, jeda cetak dan tambahkan insulasi; pemanas yang bekerja terus-menerus memperpendek umur komponen.",
                    "Semua preset material K2 Pro di Creality Print sudah berisi suhu chamber yang sesuai; jangan diubah bila cetakan normal.",
                ),
            ),
        ),
    )

    val cfs = Guide(
        "cfs", "CFS & Spool", "Apa yang boleh dan tidak boleh dimuat di CFS",
        listOf(
            GuideSection(
                "Kompatibel (tabel CFS 2, kolom K2 Pro)",
                listOf(
                    "PLA, PLA Matte, Silk, Hyper PLA, PLA-CF.",
                    "PETG, PETG-CF, PETG-GF, PET, PET-CF.",
                    "ABS, ASA, HIPS, PC (K2 Pro ya; K2 standar tidak), PP, PA umum.",
                    "PAHT-CF & PA612-CF (Creality & generik).",
                    "PVA dan BVOH hanya bila sudah dikeringkan.",
                ),
            ),
            GuideSection(
                "Tidak kompatibel / belum dirilis untuk K2 Pro",
                listOf(
                    "Tidak: TPU (termasuk 64D), PA6-CF, PPA-CF, PPS-CF, Creality PC-CF.",
                    "Parameter belum dirilis: ABS-CF, ABS-GF, PLA-GF, PET-GF, PA-GF, PC-CF generik, ABS-FR.",
                    "Material yang tidak didukung CFS dicetak dari spool holder eksternal di belakang printer melalui tabung PTFE.",
                ),
            ),
            GuideSection(
                "Syarat spool",
                listOf(
                    "Diameter spool 197–202 mm, lebar 50–68 mm.",
                    "Spool kertas tidak didukung (CFS 2 mengeringkan hingga 85 °C, spool kertas bisa berubah bentuk).",
                    "Hindari spool penyok, berduri, atau terlalu kecil: spool tergelincir dan retraksi gagal.",
                    "Creality menyarankan spool plastik seri Hyper yang sudah diuji.",
                ),
            ),
        ),
    )

    val nozzle = Guide(
        "nozzle", "Memilih Nozzle", "Diameter, jenis, dan aturan tinggi layer",
        listOf(
            GuideSection(
                "Diameter",
                listOf(
                    "0.2 mm: miniatur & teks sangat kecil. Lambat. Tidak untuk CF/GF, partikel, kayu, atau TPU.",
                    "0.4 mm (bawaan): serbaguna untuk hampir semua material.",
                    "0.6 mm: pilihan utama untuk CF/GF (anjuran Creality), part kuat, dan cetak lebih cepat.",
                    "0.8 mm: part besar & kasar, vas besar, waktu cetak minimum.",
                ),
            ),
            GuideSection(
                "Aturan praktis",
                listOf(
                    "Tinggi layer 25–75% diameter nozzle (0.4 → 0.08–0.28 mm).",
                    "Lebar garis 100–150% diameter nozzle; garis lebih lebar = dinding lebih kuat.",
                    "Setelah ganti nozzle: ubah diameter nozzle di preset printer Creality Print dan jalankan ulang kalibrasi PA & flow.",
                ),
            ),
            GuideSection(
                "Jenis nozzle",
                listOf(
                    "Material abrasif (CF, GF, glow, metal-fill, marmer) wajib nozzle keras: hardened steel, tungsten carbide, atau silicon carbide.",
                    "Periksa spesifikasi unit Anda sebelum mencetak material abrasif; nozzle yang aus membuat diameter melebar dan ekstrusi kacau.",
                ),
            ),
        ),
    )

    val firstLayer = Guide(
        "first-layer", "Layer Pertama & Plat", "Mengatasi tidak menempel atau nozzle menggores",
        listOf(
            GuideSection(
                "Penyebab umum (wiki Creality K2 Pro)",
                listOf(
                    "Plat terkontaminasi keringat/minyak tangan.",
                    "Data leveling tidak sesuai dengan material/suhu bed saat ini.",
                    "Suhu bed terlalu rendah untuk material sehingga model menyusut dan terlepas.",
                    "Sisa filamen di nozzle mengganggu homing Z sehingga layer pertama terlalu tinggi.",
                    "Strain gauge abnormal sehingga kompensasi tidak akurat (layer tertekan / nozzle menggores).",
                ),
            ),
            GuideSection(
                "Solusi berurutan",
                listOf(
                    "Cuci plat dengan sabun cuci piring + air; bila lem menumpuk, bilas dengan air.",
                    "Oles lem stik tipis merata (lem bawaan printer).",
                    "Aktifkan \"Print Calibration\" bila ganti filamen (mis. PLA → ABS), printer dipindah, atau setelah update firmware.",
                    "Tidak perlu kalibrasi untuk cetak ulang yang sebelumnya berhasil atau model kecil di tengah bed.",
                    "Bila bed tidak rata secara fisik: setel mur leveling di bawah bed, lalu jalankan kalibrasi leveling.",
                    "Periksa nozzle dan bed tidak longgar; kencangkan bila perlu.",
                    "Fine-tune Z-offset berdasarkan hasil layer pertama.",
                ),
                numbered = true,
            ),
        ),
    )

    val jam = Guide(
        "jam", "Filamen Macet & Sumbatan", "Prosedur ringkas ekstruder K2 Pro",
        listOf(
            GuideSection("Alat", listOf("Jarum pembersih", "Kunci L (hex)", "Sumber panas (untuk jarum)", "Tang potong", "Kartu bekas yang keras")),
            GuideSection(
                "Heat break tersumbat",
                listOf(
                    "Lepas 3 sekrup cangkang ekstruder, tekan blok penekan, lepas cangkang (perhatikan pegas).",
                    "Metode 1 (ujung filamen terlihat): panaskan nozzle ke suhu ekstrusi, tarik filamen yang berubah bentuk dengan tang.",
                    "Metode 2: panaskan nozzle ke suhu ekstrusi, panaskan ujung jarum, masukkan ke heat break, tunggu 30 detik hingga dingin, tarik perlahan beserta sumbatannya.",
                ),
                numbered = true,
            ),
            GuideSection(
                "Roda gigi & buffer",
                listOf(
                    "Serpihan di roda gigi: bersihkan dengan sikat lembut; ganti cover depan bila gigi rusak.",
                    "Filamen terjepit di roda gigi: tekan \"Extract\" sambil memanaskan nozzle; bila tetap tidak keluar, pisahkan rakitan roda gigi dan potong filamen di atas & bawah bagian yang menggembung.",
                    "Buffer macet: lepas sekrup buffer, buka tutup dengan kartu di celah tengah (berpengait), potong filamen yang menggembung, rakit kembali.",
                ),
            ),
            GuideSection(
                "Pencegahan",
                listOf(
                    "Untuk PLA: jangan panaskan chamber > 35 °C; buka tutup atas pada cetakan panjang.",
                    "Untuk CF: bersihkan nozzle 280–300 °C dengan jarum sebelum & sesudah, dan saat ganti material.",
                    "Simpan filamen kering; PVA/BVOH lembap adalah penyebab sumbatan tersering.",
                ),
            ),
        ),
    )

    val tpu = Guide(
        "tpu", "Mencetak TPU", "Langkah resmi untuk filamen fleksibel",
        listOf(
            GuideSection(
                "Langkah",
                listOf(
                    "Bersihkan sisa filamen bersuhu tinggi (> 240 °C) dari nozzle.",
                    "Di layar printer pilih tipe filamen TPU.",
                    "Matikan \"Auto PA Calibration\" dan \"Flow Ratio Calibration\" di Print Settings (pola kalibrasi terlalu cepat untuk TPU).",
                    "Lepas tutup atas, cabut tabung PTFE dari cover depan ekstruder dan amankan; umpankan TPU langsung ke ekstruder.",
                    "Muat filamen dari layar, lalu cetak dengan preset TPU yang sesuai.",
                ),
                numbered = true,
            ),
            GuideSection(
                "Batasan",
                listOf(
                    "TPU tidak boleh lewat CFS (tertekuk di tabung, gagal muat/tarik).",
                    "TPU 90A dan lebih lunak tidak dapat dicetak di seri K2 (terpipih roda ekstruder). Gunakan 95A.",
                    "MVS: CR-TPU/Generic TPU ≤ 2 mm³/s, HP-TPU ≤ 3 mm³/s. Nozzle 220 °C. Bed PEI halus ≥ 40 °C.",
                    "Keringkan 70 °C 8 jam: stringing dan sumbatan berkurang drastis.",
                ),
            ),
        ),
    )

    val composite = Guide(
        "composite", "Material Serat CF / GF", "PA-CF, PAHT-CF, PET-CF, PLA-CF, PETG-CF, dll.",
        listOf(
            GuideSection(
                "Nozzle",
                listOf(
                    "Wajib nozzle keras (hardened steel / tungsten carbide / silicon carbide).",
                    "Jangan pakai 0.2 mm. Urutan pilihan: 0.6 mm → 0.4 mm → 0.8 mm (makin besar makin jarang tersumbat, detail berkurang).",
                    "Dengan 0.4 mm: layer 0.15–0.3 mm, kecepatan maks ±100 mm/s.",
                ),
            ),
            GuideSection(
                "Pembersihan",
                listOf(
                    "Sebelum mencetak: panaskan nozzle 280–300 °C, bersihkan bagian dalam dengan jarum pembersih.",
                    "Bila tersumbat saat mencetak: lakukan pembersihan yang sama sebelum mencetak ulang.",
                    "Setelah selesai dan sebelum ganti ke PLA/ABS/TPU/PETG: lakukan pembersihan yang sama.",
                ),
            ),
            GuideSection(
                "Kualitas & kekuatan",
                listOf(
                    "PA-CF/PAHT-CF/PET-CF wajib kering (oven 80–120 °C sesuai material); filamen basah = belang warna & stringing.",
                    "Kipas rendah (10–50%) dan chamber tertutup untuk ikatan layer.",
                    "Untuk kekuatan maksimum PA-CF, annealing sesuai lembar data merek (umumnya 80–100 °C beberapa jam).",
                ),
            ),
        ),
    )

    val multicolor = Guide(
        "multicolor", "Multi-warna dengan CFS", "Purge, prime tower, dan kombinasi material",
        listOf(
            GuideSection(
                "Di Slicer aplikasi ini",
                listOf(
                    "Buka model berwarna (3MF dari Creality Print/Orca/Bambu/PrusaSlicer, OBJ+MTL, atau STL berwarna), atau coba model contoh \"Kubus 2 warna\".",
                    "Panel \"Warna model\" menampilkan jumlah warna. Ketuk satu warna untuk menyorot bagiannya di tampilan 3D.",
                    "Pilih slot CFS (1A–4D) untuk tiap warna. Bila printer tersambung, slot dengan warna filamen paling mirip disarankan otomatis.",
                    "Warna yang memakai slot sama dicetak dengan filamen yang sama. Semua warna di satu slot = cetak satu warna.",
                    "Hasil slice menampilkan filamen per slot dan jumlah ganti filamen; pratinjau jalur bisa diwarnai per filamen.",
                    "Aplikasi belum mendukung flush ke infill/objek: sisa warna lama selalu dibuang ke prime tower.",
                ),
            ),
            GuideSection(
                "Praktik terbaik",
                listOf(
                    "Gunakan material dengan suhu bed yang sama dalam satu cetakan (mis. PLA + PLA).",
                    "Profil Fine tidak disarankan untuk model multi-warna besar: jumlah ganti warna & purge meningkat tajam.",
                    "Aktifkan flush ke infill / objek pengorbanan untuk menghemat purge.",
                    "Warna gelap ke terang butuh volume purge lebih besar daripada terang ke gelap.",
                ),
            ),
            GuideSection(
                "Support dua material",
                listOf(
                    "PLA + PETG sebagai antarmuka support: keduanya tidak saling melekat sehingga permukaan bawah rapi.",
                    "PLA/PETG + PVA atau BVOH: support larut air untuk geometri internal.",
                    "PA/PA-CF + Support for PA. ABS + HIPS (larut limonene).",
                    "Pada antarmuka beda material, jarak Z atas support bisa 0 mm.",
                ),
            ),
        ),
    )

    val troubleshooting = Guide(
        "troubleshooting", "Troubleshooting Cetakan", "Gejala → penyebab → solusi",
        listOf(
            GuideSection("Warping / sudut terangkat", listOf("Penyebab: penyusutan material (ABS/ASA/PC/PA/PP), chamber dingin, plat kotor.", "Solusi: chamber sesuai tabel, tutup pintu & tutup atas, brim 5–8 mm, kipas rendah, lem stik tipis, bersihkan plat.")),
            GuideSection("Retak antar-layer (ABS/ASA/PC)", listOf("Penyebab: perbedaan suhu antar-layer, kipas terlalu kuat, udara masuk.", "Solusi: chamber 60 °C, kipas maks ≤ 30–40%, naikkan suhu nozzle 5–10 °C, opsi Kuat.")),
            GuideSection("Stringing / serabut", listOf("Penyebab: filamen lembap, suhu terlalu tinggi, retraksi kurang.", "Solusi: keringkan filamen, turunkan suhu 5 °C, naikkan retraksi 0.2 mm, aktifkan wipe.")),
            GuideSection("Under-extrusion / dinding berlubang", listOf("Penyebab: melebihi MVS, nozzle aus/tersumbat, filamen lembap, roda gigi kotor.", "Solusi: turunkan kecepatan/MVS, bersihkan atau ganti nozzle, keringkan filamen, bersihkan roda gigi ekstruder.")),
            GuideSection("Over-extrusion / gumpalan", listOf("Penyebab: flow ratio terlalu tinggi, PA terlalu rendah.", "Solusi: kalibrasi flow ratio dan pressure advance.")),
            GuideSection("Gelembung, letupan, permukaan kasar", listOf("Penyebab: filamen basah (khususnya PETG, PC, PA, TPU).", "Solusi: keringkan sesuai tabel pengeringan dan cetak dari dryer box / CFS 2.")),
            GuideSection("Ringing / ghosting", listOf("Penyebab: akselerasi terlalu tinggi untuk dinding luar, bagian longgar.", "Solusi: turunkan akselerasi dinding luar (opsi Halus/Kualitas Tinggi), periksa kekencangan sabuk & bed.")),
            GuideSection("Layer shift", listOf("Penyebab: tabrakan nozzle dengan part melengkung, akselerasi/travel terlalu agresif.", "Solusi: aktifkan z-hop, kurangi warping, turunkan akselerasi travel, periksa sabuk.")),
            GuideSection("Elephant foot", listOf("Penyebab: layer pertama terlalu tertekan, bed panas.", "Solusi: naikkan Z-offset sedikit, elephant foot compensation 0.1–0.2 mm.")),
            GuideSection("Overhang melengkung", listOf("Penyebab: pendinginan kurang, kecepatan overhang tinggi.", "Solusi: kipas overhang 100% (PLA), turunkan kecepatan dinding luar, tambah support.")),
            GuideSection("Permukaan atas berlubang (pillowing)", listOf("Penyebab: layer atas terlalu sedikit, infill jarang.", "Solusi: tambah layer atas (≥ 1 mm total), naikkan infill atau gunakan opsi Permukaan Halus (ironing).")),
            GuideSection("PLA macet di tengah cetakan (heat creep)", listOf("Penyebab: chamber terlalu panas untuk PLA, pintu & tutup atas tertutup pada cetakan panjang.", "Solusi: chamber 30–35 °C, buka tutup atas, keringkan filamen, bersihkan heat break.")),
            GuideSection("Silk kusam", listOf("Penyebab: dinding luar terlalu cepat, suhu terlalu rendah, filamen lembap.", "Solusi: opsi Permukaan Halus, naikkan suhu 5 °C, keringkan.")),
            GuideSection("CFS gagal memuat / menarik", listOf("Penyebab: spool di luar ukuran 197–202 mm, spool kertas/penyok, material tidak didukung (TPU), ujung filamen bengkok.", "Solusi: gunakan spool yang sesuai, potong ujung filamen miring, cetak material tidak didukung dari spool eksternal.")),
            GuideSection("Seam terlihat / zit", listOf("Penyebab: posisi seam acak, retraksi/PA belum terkalibrasi.", "Solusi: seam Aligned/Back, kalibrasi PA, aktifkan wipe.")),
        ),
    )

    val glossary = Guide(
        "glossary", "Glosarium Parameter", "Arti setiap parameter di lembar setting",
        listOf(
            GuideSection("Max volumetric speed (MVS)", listOf("Volume plastik maksimum yang bisa dilelehkan per detik (mm³/s). Kecepatan maksimum fitur ≈ MVS ÷ (tinggi layer × lebar garis).")),
            GuideSection("Flow ratio", listOf("Pengali jumlah plastik yang diekstrusi. Terlalu tinggi = gumpalan; terlalu rendah = celah.")),
            GuideSection("Pressure advance (PA)", listOf("Kompensasi tekanan di nozzle saat percepatan/perlambatan agar sudut tajam dan garis rata.")),
            GuideSection("Ambang kipas min/maks", listOf("Kipas berjalan pada nilai minimum bila waktu layer lebih lama dari ambang min, dan naik ke maksimum bila waktu layer lebih singkat dari ambang maks. Ambang maks juga menjadi waktu layer minimum (printer melambat).")),
            GuideSection("Ambang & kipas overhang", listOf("Bila overhang melebihi persentase lebar garis tertentu, kipas dipaksa ke nilai kipas overhang.")),
            GuideSection("Kipas bantu (auxiliary)", listOf("Kipas samping bertenaga besar untuk pendinginan ekstra PLA/TPU; dimatikan untuk material yang mudah warping.")),
            GuideSection("Retraksi, Z-hop, wipe", listOf("Retraksi menarik filamen saat travel agar tidak meneteskan plastik; Z-hop mengangkat nozzle saat travel; wipe mengusap nozzle di dinding sebelum travel.")),
            GuideSection("Dinding, layer atas/bawah, infill", listOf("Dinding (wall loops) paling berpengaruh pada kekuatan. Layer atas/bawah menutup permukaan. Infill mengisi bagian dalam: Grid cepat, Gyroid kuat ke segala arah, Lightning hanya menopang atap.")),
            GuideSection("Ironing", listOf("Nozzle melewati permukaan atas sekali lagi dengan aliran sangat kecil untuk meratakan permukaan.")),
            GuideSection("Elephant foot compensation", listOf("Mengecilkan layer pertama untuk menghilangkan pelebaran akibat layer pertama yang tertekan.")),
            GuideSection("Asal nilai", listOf("Resmi = dari tabel Creality. Umum = rekomendasi umum produsen/praktik. Turunan = dihitung aplikasi dari nilai dasar, opsi hasil, nozzle, dan batas K2 Pro.")),
        ),
    )

    val safety = Guide(
        "safety", "Keamanan & Ventilasi", "Uap, debu, dan panas",
        listOf(
            GuideSection(
                "Uap",
                listOf(
                    "ABS, ASA, HIPS, PC melepas uap (styrene/VOC): gunakan filter udara printer dan ruangan berventilasi.",
                    "Nylon dan material suhu tinggi juga menghasilkan VOC; jangan cetak di kamar tidur.",
                    "POM melepas formaldehida: tidak direkomendasikan.",
                ),
            ),
            GuideSection(
                "Debu & bahan kimia",
                listOf(
                    "Mengamplas part CF/GF menghasilkan debu serat halus: gunakan masker dan amplas basah.",
                    "Uap IPA untuk PVB dan aseton untuk ABS mudah terbakar: jauhkan dari api dan panas.",
                ),
            ),
            GuideSection(
                "Panas",
                listOf(
                    "Nozzle hingga 300 °C, bed 110 °C, chamber 60 °C: tunggu dingin sebelum menyentuh.",
                    "Gunakan stopkontak tiga kaki dengan grounding (daya nominal 1300 W).",
                ),
            ),
        ),
    )

    val account = Guide(
        "account", "Akun Google & sinkron", "Riwayat di semua HP, live dari mana saja",
        listOf(
            GuideSection(
                "Yang tersinkron",
                listOf(
                    "Riwayat cetak lengkap: model (dengan warna), parameter slicing, gambar kecil, dan G-code. Disimpan di Google Drive akun Anda sendiri, di folder data khusus aplikasi (tidak terlihat di daftar file Drive, memakai kuota akun).",
                    "Entri baru diunggah beberapa detik setelah disimpan; entri dari HP lain diunduh saat aplikasi dibuka, setiap 10 menit, atau saat menekan Sinkronkan sekarang di Beranda.",
                    "Menghapus riwayat di satu HP ikut menghapusnya di HP lain dan di Drive.",
                ),
            ),
            GuideSection(
                "Live dari HP lain",
                listOf(
                    "HP yang tersambung ke printer (satu Wi-Fi) menyiarkan status cetak ke akun tiap ±4 detik: layer, posisi nozzle, persen, suhu.",
                    "HP lain yang masuk dengan Gmail sama membuka tab Printer → Live dari HP lain: jalur 3D dan printhead bergerak seperti live print biasa, walau beda jaringan (data seluler).",
                    "G-code diambil dari riwayat akun, jadi cetakan yang dikirim dari FilaTune langsung tampil. Video kamera printer tetap hanya di jaringan yang sama.",
                    "Siaran berhenti bila HP penyiar menutup aplikasi atau keluar dari Wi-Fi printer.",
                ),
            ),
            GuideSection(
                "Menyiapkan Firebase (sekali, pemilik aplikasi)",
                listOf(
                    "Buka console.firebase.google.com dengan Gmail Anda → Create a project → beri nama (mis. FilaTune K2) → Google Analytics boleh dimatikan → Create project.",
                    "Di halaman proyek tekan ikon Android (Add app) → Android package name: com.filatune.k2 → App nickname bebas → Debug signing certificate SHA-1: 24:7A:D7:37:3E:11:50:28:0E:73:DE:9F:89:8C:0A:C4:94:73:68:78 (SHA-1 kunci tanda tangan APK ini) → Register app. File google-services.json belum perlu diunduh di sini; lewati sisa langkah wizard.",
                    "Menu Build → Authentication → Get started → tab Sign-in method → Google → Enable → pilih Support email (Gmail Anda) → Save.",
                    "Menu Build → Firestore Database → Create database → lokasi asia-southeast2 (Jakarta) → Start in production mode → Create.",
                    "Masih di Firestore → tab Rules → ganti seluruh isinya dengan aturan di bawah → Publish.",
                    "Buka console.cloud.google.com, pilih proyek yang sama di bagian atas → APIs & Services → Library → cari Google Drive API → Enable.",
                    "Masih di Cloud Console → Google Auth Platform (OAuth consent screen) → Audience → Test users → Add users → tambahkan setiap Gmail yang akan login (maks. 100). Bila Publishing status sudah In production (biasanya dibuat otomatis oleh Firebase), semua Gmail sudah boleh login: lewati langkah ini.",
                    "Kembali ke Firebase → ikon roda gigi → Project settings → tab General → bagian Your apps → com.filatune.k2 → unduh google-services.json (unduh setelah Google diaktifkan di langkah 3, agar file berisi client web OAuth).",
                    "Kirim google-services.json ke pembuat APK. APK dibangun ulang dengan file itu; tombol Masuk dengan Google di Beranda baru aktif pada APK tersebut.",
                ),
                numbered = true,
            ),
            GuideSection(
                "Aturan Firestore (langkah 5)",
                listOf(
                    "rules_version = '2';",
                    "service cloud.firestore {",
                    "  match /databases/{database}/documents {",
                    "    match /users/{uid}/{document=**} {",
                    "      allow read, write: if request.auth != null && request.auth.uid == uid;",
                    "    }",
                    "  }",
                    "}",
                ),
            ),
            GuideSection(
                "Masuk di setiap HP",
                listOf(
                    "Pasang APK yang sama (tanda tangan sama) di semua HP.",
                    "Beranda → kartu Akun Google → Masuk dengan Google → pilih Gmail → izinkan akses folder data aplikasi di Google Drive.",
                    "Di HP kedua masuk dengan Gmail yang sama: riwayat cetak langsung diunduh, dan tab Printer → Live dari HP lain menampilkan cetakan yang sedang berjalan.",
                ),
                numbered = true,
            ),
            GuideSection(
                "Bila login gagal",
                listOf(
                    "\"Login Gmail belum aktif\": APK dibangun tanpa google-services.json. Kirim file itu lalu pasang APK baru.",
                    "Error 10 / DEVELOPER_ERROR: SHA-1 di Firebase tidak sama dengan kunci APK, atau Google belum di-Enable sebelum google-services.json diunduh. Perbaiki lalu unduh ulang file-nya.",
                    "\"Access blocked\" / akun tidak diizinkan: Gmail belum ada di Test users (langkah 7) atau aplikasi belum di-Publish.",
                    "Layar \"Google belum memverifikasi aplikasi ini\": normal untuk aplikasi pribadi. Tekan Lanjutan → Buka FilaTune K2 (tidak aman), lalu izinkan.",
                    "Riwayat tidak tersinkron: Google Drive API belum di-Enable (langkah 6), atau izin Drive ditolak saat masuk. Keluar lalu masuk lagi dan izinkan.",
                    "Live dari HP lain kosong: aturan Firestore belum di-Publish, atau HP penyiar tidak di Wi-Fi printer.",
                ),
            ),
            GuideSection(
                "Privasi",
                listOf(
                    "Data hanya bisa dibaca akun Anda sendiri (aturan Firestore & folder data aplikasi Drive).",
                    "Keluar dari akun tidak menghapus riwayat di HP ini.",
                ),
            ),
        ),
    )

    val all = listOf(calibration, troubleshooting, chamber, cfs, nozzle, firstLayer, jam, tpu, composite, multicolor, account, glossary, safety)

    fun byId(id: String) = all.firstOrNull { it.id == id }

    val sources = listOf(
        SourceLink("Creality Wiki — K2 Plus Recommended Filament Parameters (tabel parameter)", "https://wiki.creality.com/en/k2-flagship-series/k2-plus/filament-parameters"),
        SourceLink("Creality Wiki — K2 Pro", "https://wiki.creality.com/en/k2-flagship-series/k2-pro"),
        SourceLink("Creality Wiki — K2 Pro chamber temperature", "https://wiki.creality.com/en/k2-flagship-series/k2-pro/chamber-temp"),
        SourceLink("Creality Wiki — CFS 2 supported filaments", "https://wiki.creality.com/en/cfs-2/supported-filaments-precautions"),
        SourceLink("Creality Wiki — Filament drying", "https://wiki.creality.com/en/filament-drying"),
        SourceLink("Creality Wiki — Print TPU filament (K2 Plus)", "https://wiki.creality.com/en/k2-flagship-series/k2-plus/print-tpu-filament"),
        SourceLink("Creality Wiki — K2 Pro first layer adhesion", "https://wiki.creality.com/en/k2-flagship-series/k2-pro/first-layer-adhesion-compression"),
        SourceLink("Creality Wiki — K2 Pro jammed filament", "https://wiki.creality.com/en/k2-flagship-series/k2-pro/jammed-filament"),
        SourceLink("Creality Store — Hyper PETG-CF", "https://store.creality.com/products/hyper-petg-cf-3d-printing-filament-1kg"),
        SourceLink("Polymaker Wiki — PolyMide CoPA", "https://wiki.polymaker.com/polymaker-products/polymaker-filaments/prime-materials/nylon-pa/polymide-tm-copa.md"),
    )
}
