# FilaTune K2

Aplikasi Android berisi setting filamen profesional untuk printer 3D **Creality K2 Pro**:
semua keluarga filamen, empat ukuran nozzle, dan tujuh opsi hasil cetak, lengkap dengan parameter
yang bisa langsung dimasukkan ke Creality Print. Versi 1.2 menambahkan **slicer di ponsel** yang
memakai profil tersebut, serta **sambungan LAN** untuk mengirim G-code dan memulai cetak di K2 Pro.
Versi 1.3 menambahkan **viewer 3D GPU** (putar 360°, zoom, geser), **pemetaan slot CFS** dengan
cadangan spool holder, dan **kamera printer**. Versi 1.3.1 menambahkan **putar model X/Y/Z**
(rebahkan otomatis, balik 180°), **suhu yang bisa diatur sendiri** di atas preset filamen, kartu pilihan
sumber filamen, serta perbaikan kamera (tidak lagi force close, mode kompatibilitas bila video hitam,
nyala otomatis saat printer tersambung). Versi 1.4.0 memakai **logo & warna SHARX 3D Printing**
(latar navy, tombol hijau, tombol batal/stop merah menyala, ikon peluncur baru), menambahkan
**pilihan support lengkap** (Normal/Tree, gaya, sudut, pola, jarak, antarmuka, cabang tree, raft), dan
**animasi progres slicing** yang menggambar model layer demi layer tanpa membuat layar tersendat.
Versi 1.6.0 menambahkan **semua 28 pola infill Creality Print/Orca** yang benar-benar dihitung slicer,
**pola permukaan atas/bawah/isian padat + ironing** yang bisa dipilih seperti infill, **animasi dampak 3D**
untuk setiap parameter slicer (kotak contoh yang di-slice ulang dengan nilai yang sama), **build slice 3D
realtime**, **print preview** dengan pilihan kecepatan 1×–500×, dan **Riwayat cetak** (model + parameter
tersimpan, bisa dilihat dalam 3D, diterapkan ulang, dicetak ulang, atau dihapus).
Versi 1.7.0 menambahkan **support foot** (alas padat tipis yang tersambung di bawah support), gaya support
**Pillar** dan **Organic** dengan animasi untuk setiap pengaturan support & raft, tahap support yang lebih cepat,
**menu Kalibrasi opsional** ala Creality Print, **sesi slicer yang tersimpan otomatis**, printer yang
**tersambung lagi sendiri** saat aplikasi dibuka (cetak live langsung terdeteksi), kamera yang **tetap tersambung**
saat panelnya tidak terlihat, serta tab **Desain 3D** (SolidCraft) dan **3D Models** (Printables) yang mengirim file
langsung ke Slicer.
Versi 1.8.0 menjalankan **SolidCraft offline dari dalam APK rilis** (layar penuh: bilah atas & menu tab hilang sendiri,
geser ke atas dari tepi bawah untuk memunculkannya), menambahkan **daftar printer** (nama, IP, mode, foto) dengan
**cetak ke beberapa printer sekaligus**, **grid kamera 1/2/3/4** dengan printer pilihan per kotak, **live print 3D** yang
bisa memilih printer, dan **strip riwayat cetak** bergambar 3D di bawah hasil slice dengan **Restore** dan **Reprint**.
Kalibrasi pindah ke bagian bawah tab Printer; keamanan koneksi dan spesifikasi K2 Pro pindah ke tab Panduan.
Versi 1.8.1 membuka **model 3D sebesar apa pun** dari file, tab 3D Models, dan Desain 3D: file dibaca bertahap dari
penyimpanan (tanpa batas 150 MB dan tanpa batas 1 juta segitiga), dan model yang lebih detail dari kapasitas memori
ponsel **disederhanakan otomatis** saat dibaca dengan batas pergeseran permukaan yang ditampilkan.
Versi 2.11.1 memperbaiki **garis tepi tulisan multi-warna yang hilang sejak layer pertama**. Penyebab pertama: saat memilih warna utama pulau, slicer ikut menghitung kontur tulisan yang tertanam di dalam pelat (mis. teks Creality Print yang masuk ke muka pelat), padahal kontur itu bukan tepi luar. Tulisan panjang lalu dianggap warna utama pelat, dan warna pelat menimpa tulisan di layer alas/atap. Jumlah layer alas/atap bergantung pada tinggi layer, sehingga tulisan bisa hilang di 0,10 mm tetapi muncul di 0,14 mm. Kini hanya ruas yang benar-benar di tepi penampang yang dihitung. Penyebab kedua: di layer pertama (garis 0,5 mm), goresan huruf yang lebih sempit dari garis itu dibuang dan menjadi lubang tanpa garis tepi. Kini goresan itu tetap diberi dinding dengan garis biasa (0,42 mm). Diuji pada pelat bertulisan miring 0,45–1,5 mm, di tinggi layer 0,10 dan 0,14 mm: garis tepi setiap goresan ada di setiap layer tulisan. Belum diuji di printer sungguhan. Versi 2.11.0 menambah **animasi di setiap parameter** yang sebelumnya belum punya. Di panel Kecepatan, tiap jenis garis (dinding luar, dinding dalam, infill, infill padat, permukaan atas, support, interface support, layer pertama, infill layer pertama, travel) punya animasi tampak atas. Nozzle menyusuri garis itu secepat nilai mm/s nyatanya, lengkap dengan aliran mm³/s dan pemotongan oleh batas aliran. Aliran maksimum, perlambatan halus (kurva rem lebih landai), sambungan isian ke dinding, belok pojok, tiga akselerasi, dan waktu layer minimum (layer kecil yang belum dingin tampak merah dan melebar) juga punya animasi. Ironing flow kini terlihat dari tebal garis setrika, lap nozzle di hemat filamen digambar di sikat, dan Pisah warna punya penampang permukaan halus/bertingkat dengan tebal bagian warna. Lembar setting filamen memakai animasi yang sama. Animasi di luar layar berhenti sendiri supaya daftar panjang tetap ringan. Versi 2.10.3 memadatkan **sudut** dan menambah pilihan **urutan dinding**. Sambungan zig-zag garis isian kini menyusuri tepi area seperti Creality Print. Sebelumnya sambungan memotong lurus di pojok sehingga ujung pojok kosong, dan di sudut cekung garis terputus. Seam dinding dalam digeser 0,4 mm per tingkat dari seam dinding luar (seperti "staggered inner seams"): pada seam Aligned/Back, awal dan akhir semua dinding tidak lagi menumpuk di satu sudut, dan dinding dalam melewati sudut tanpa berhenti. Jarak geser dipilih supaya tidak ada tarikan filamen tambahan. Panel Parameter kini punya pilihan Urutan dinding (Inner/Outer, Outer/Inner, Inner/Outer/Inner); Outer/Inner mencetak garis luar dulu sebagai patokan bentuk, cocok untuk huruf dan detail kecil. Slicer juga memperingatkan bila waktu layer minimum diturunkan di bawah waktu dingin profil, karena bagian kecil seperti huruf lalu belum sempat dingin. Belum diuji di printer sungguhan. Versi 2.10.2 membuat **garis isian menyatu dengan dinding**. Sebelumnya garis tengah isian (isian padat, permukaan atas/bawah, isian jarang) berhenti kira-kira 0,1 mm sebelum tepi dinding dalam. Pada kecepatan tinggi ujung garis menipis, sehingga tampak celah antara isian dan dinding. Kini, seperti Creality Print/Orca, ujung garis yang berhenti di dinding diteruskan searah garisnya sampai 0,45 × jarak garis melewati tepi area isian, masuk ke dinding. Sambungan zig-zag tetap di tepi dalam supaya dinding tidak tertekan. Pola Monotonic kini juga disambung di tepi dinding (seperti Creality Print), jadi permukaan bawah tidak lagi berupa garis lepas yang berhenti di setiap dinding. Tumpang-tindih isian–dinding bawaan naik dari 20 % menjadi 25 % (nilai Creality Print) dan bisa diatur 10–50 % di panel Kecepatan → "Sambungan isian ke dinding". Diuji pada G-code kubus dan silinder: semua ujung garis isian melewati tepi dinding dalam. Belum diuji di printer sungguhan. Versi 2.10.1 membuat **pojok dan ujung garis tetap terisi pada kecepatan tinggi** tanpa menurunkan kecepatan garis pilihan. Firmware K2 Pro (printer.cfg F012) mengerem secepat akselerasinya (`max_accel_to_decel` = `max_accel`), sehingga tekanan lelehan anjlok setiap kali nozzle mengerem ke pojok, dan pojok serta ujung garis kurang isi. Kini G-code memasang **perlambatan halus** (`SET_VELOCITY_LIMIT ACCEL_TO_DECEL`, bawaan 50 % seperti OrcaSlicer) setiap kali akselerasi berubah. G-code juga memasang **kecepatan belok pojok** per jenis garis (`SQUARE_CORNER_VELOCITY`): nilai jerk profil yang sebelumnya hanya ditampilkan kini benar-benar dikirim ke printer. Akselerasi dinding luar & permukaan atas kini diatur terpisah; slider akselerasi lain tidak lagi ikut menaikkannya. Semuanya bisa diatur di panel Kecepatan bagian "Rapi di kecepatan tinggi". Nilai bawaan printer dipasang lagi di akhir cetak. Bila Aliran maksimum di atas nilai uji filamen, panel memberi peringatan: di atas nilai itu nozzle tidak sempat melelehkan filamen saat mempercepat keluar dari pojok. Ukur aliran nyata dengan Kalibrasi → Max volumetric speed. Belum diuji di printer sungguhan. Versi 2.10.0 menambah panel **Kecepatan (mm/s)** di Slicer. Kecepatan bisa diatur sendiri sampai 600 mm/s (batas gerak K2 Pro) untuk dinding luar, dinding dalam, infill, infill padat & alas, permukaan atas, support, atap & alas support, layer pertama, infill layer pertama, dan travel. Ada juga **Aliran maksimum (MVS)** sampai 40 mm³/s (batas hotend seri K2), **akselerasi**, **akselerasi layer pertama**, dan **waktu layer minimum** (0 = layer kecil tidak diperlambat). Sebelumnya slider "Print speed 150%" hampir tidak berpengaruh: kecepatan dipotong lagi oleh batas aliran filamen, dan layer pertama tidak ikut. Kini tiap baris menunjukkan kecepatan nyata yang dicetak. Kalau angka pilihan lebih tinggi dari yang bisa dilelehkan hotend, baris menampilkan mis. "215 / 300 mm/s". Untuk lebih cepat lagi, naikkan Aliran maksimum (perlu filamen high-speed dan suhu lebih panas) atau tipiskan layer. Garis yang lebih cepat dari kemampuan leleh akan kurang isi, jadi slicer tidak pernah melewati batas aliran. Kecepatan pilihan ikut tersimpan di riwayat dan tertulis di header G-code. Belum diuji di printer sungguhan. Versi 2.9.1 **menghaluskan bidang sambungan Pisah per warna**. Sebelumnya warna bagian dalam diputuskan per layer secara 2D, sehingga batasnya bisa melompat beberapa mm antar layer dan bidang sambungan tampak bergerigi seperti anak tangga. Kini warna bagian dalam dihitung sekali dalam 3D: tiap titik mengikuti warna permukaan terlihat terdekat. Dengan begitu batas warna di layer berurutan hanya bergeser sedikit dan bidang sambungan menyambung mulus. Pada model uji (tutup hijau bergelombang di bola putih), lompatan besar antar layer turun dari 6 menjadi 1, yaitu satu bidang datar di tengah. Layer yang seluruh tepinya satu warna (sabuk, alas, kaki) tetap utuh satu warna, dan di antaranya bidang sambungan rata. Permukaan dalam dari benda yang saling tumpang (mis. bola mata terbenam di kepala) tidak lagi ikut menentukan warna. Fitur kecil hanya mengambil bagian yang jelas paling dekat dengannya, sehingga mata menjadi colokan pendek yang rata dengan permukaan. Bagian-bagian tetap tidak saling tembus. Belum diuji di HP, printer, atau cetakan sungguhan. Versi 2.9.0 merapikan **Pisah per warna**. **Batas warna mengikuti sapuan kuas**: cat model 3MF (Creality Print/Orca/Bambu/PrusaSlicer) kini dibaca sampai ke sub-segitiga, bukan satu warna per segitiga, sehingga tepi warna tidak bergerigi mengikuti segitiga mesh. **Bagian tebal dengan bidang sambungan rata**: isi model mengikuti warna permukaan terdekat, jadi setiap bagian berupa benda padat, bukan kulit tipis bergerigi. Fitur kecil (mata, kancing) hanya masuk sedalam kira-kira lebarnya, dan baji tipis di dalam dibuang. **Celah sambungan**: tiap bagian dikurangi setengah celah di bidang sambungan, jadi bagian hasil cetak tidak saling menabrak saat dirakit. **Jalan masuk**: bagian dirakit per keping dari yang terbesar. Setiap keping berikutnya harus bisa dimasukkan lurus dari salah satu dari 6 arah. Keping yang terkunci (mis. bola mata terbenam yang lebih lebar dari lubangnya) dipangkas di bagian dalam yang tersembunyi, sehingga menjadi colokan lurus dan tampak luar tidak berubah. Bila tidak bisa, keping diberi jalur keluar atau dibelah dua (sabuk/cincin). Pasak tegak dan kunci samping hanya dipasang searah jalan masuk. Daftar bagian menunjukkan "Masuk dari atas/bawah/depan/belakang/kiri/kanan", dan pratinjau terurai menggeser tiap bagian searah jalan masuknya. Belum diuji di HP, printer, atau cetakan sungguhan. Versi 2.8.1 mempercepat **ganti filamen CFS**. Lap nozzle sesudah ganti filamen kini bawaan mati: begitu perintah `T` printer selesai, filamen langsung ditarik dan cetak langsung lanjut ke infill & dinding dalam yang menyerap sisa warna lama, tanpa langkah tambahan (hemat ± 12 detik per ganti). Lap masih bisa dinyalakan di Hemat filamen. Nozzle tetap dilap sekali di awal cetak setelah menunggu suhu di atas saluran. Bagian terlama ada di dalam perintah `T` firmware K2: potong, tarik filamen lama kembali ke CFS, dorong filamen baru, lalu buang sisa. Langkah ini berjalan berurutan dan printer tidak bisa mencetak selama itu, jadi tidak bisa dipercepat dari G-code. Buangan di saluran sudah dikecilkan ke 1 mm³ sejak 2.8.0. Untuk model dengan sangat banyak ganti warna, **Pisah per warna** mencetak tiap warna terpisah tanpa ganti filamen. Belum diuji di printer sungguhan. Versi 2.8.0 menampilkan **warna filamen di print preview dan live print**. Jalur dicetak dengan warna filamen tiap alat dari header G-code (cetak satu warna memakai warna filamen pilihan). Legenda menandai filamen yang sedang dicetak, dan tombol "Jenis jalur" kembali ke warna per jenis jalur. Durasi preview ikut menghitung waktu ganti filamen dan lap nozzle. **Ganti filamen CFS tanpa menunggu dan tanpa tetesan**: slicer tidak pernah mengubah suhu nozzle. Setelah tiap `T`, target suhu awal dipasang lagi tanpa menunggu, filamen langsung ditarik, nozzle dilap di sikat silikon, lalu cetak langsung lanjut. Firmware K2 sendiri memanaskan nozzle ke suhu maksimum material saat membuang filamen di dalam perintah `T`; suhu ini tidak bisa diatur dari G-code karena firmware hanya membaca `flush_multiplier` dan `flush_volumes_matrix`. **Sisa warna lama masuk ke dalam model**: setelah ganti, warna baru dicetak lebih dulu di infill (dipadatkan seperlunya, jadi lebih kokoh), lalu infill padat dalam dan dinding dalam, baru dinding luar. Sisa filamen lama dan sisa panas habis di bagian yang tidak terlihat. Saluran belakang printer hanya diberi buangan minimum 1 mm³ per ganti; prime tower (bisa dimatikan) atau saluran hanya menampung sisa yang tidak muat. **Tidak ada filamen keluar saat nozzle diam**: di awal cetak filamen ditarik sebelum menunggu suhu, dan nozzle menunggu di atas saluran buangan lalu dilap (urutan makro START_PRINT firmware), sehingga tetesan tidak jatuh di plat. Di tengah cetak tidak ada lagi menunggu suhu. Retraksi memakai **wipe while retracting**: 70 % ditarik di tempat, sisanya sambil menyapu balik 1 mm di atas garis yang baru dicetak. Travel lebih dari 1 mm ke awal dinding luar selalu dengan retraksi, dan dorongan di tempat hanya mengembalikan retraksi. **Overhang melebar ke atas tanpa support lebih rapi**: tiap bagian dinding luar diberi tingkat gantung per segmen 1 mm (10–25 %, 25–50 %, 50–75 %, >75 % lebar garis) dari layer di bawahnya, lalu dihaluskan, sehingga kecepatan tidak naik-turun di sepanjang keliling dan tingkat diambil 1,5 mm sebelum bagian yang menggantung. Kecepatan mengikuti "Overhang speed" profil per tingkat, dan seam dipindah dari bagian yang menggantung. Slice ulang model agar perubahan berlaku. Belum diuji di HP, printer, atau cetakan sungguhan. Versi 2.7.0 mengubah cara membuang sisa filamen saat ganti warna. **Buang ke infill**: sisa filamen lama di nozzle (±183 mm³) dan transisi warna dicetak ke infill di dalam model, dengan infill layer itu dipadatkan seperlunya (paling padat 100 %), jadi tidak terbuang. Saluran belakang printer hanya membuang 60 mm³ per ganti. Bila infill di layer itu kurang (mis. layer alas & atap), sisanya masuk prime tower atau saluran. Ukuran slot prime tower dipilih otomatis dari perkiraan buangan paling sedikit. **Lap nozzle setelah ganti warna** (bawaan nyala): setelah `T`, nozzle digosok di sikat silikon belakang printer dengan makro bawaan K2 (`BOX_GO_TO_EXTRUDE_POS`, lalu `BOX_NOZZLE_CLEAN`, urutan yang sama dengan makro RESUME firmware), sebelum kembali ke model. Infill warna baru dicetak lebih dulu, sehingga tetesan sisa masuk ke dalam model. **Warna tidak hilang setelah Edit 3D**: SolidCraft mengekspor STL tanpa warna, jadi saat hasil edit kembali ke Slicer, warna model asli dipindahkan ke permukaan terdekat. Posisi dan sumbu tegak disejajarkan otomatis, dan bentuk tambahan ikut warna permukaan terdekat. Pemetaan slot CFS tetap. **Pisah per warna**: tata letak otomatis kini selalu rebah lurus di plat (putaran kelipatan 90°, tidak miring). Alas datar terlebar ada di bawah, dan bagian yang berdiri di atas bagian lain juga menempel di plat. **Desain 3D lebih mulus**: selama tab Desain 3D terbuka, layar dikunci di 60 Hz. SolidCraft (WebAssembly satu thread) tidak sanggup menggambar 90/120 kali per detik, sehingga zoom & putar sebelumnya tersendat. Prioritas renderer WebView juga dinaikkan. **Landscape lebih rapi**: setiap kolom berada di bingkai tetap yang tepinya selalu utuh, dengan jarak tepi seragam, dan isinya digulir di dalam bingkai. Belum diuji di HP, printer, atau cetakan sungguhan. Versi 2.6.2 memperbaiki **cetak multi-warna yang ditolak atau error di printer**. Firmware K2 membaca daftar warna (`default_filament_colour`) dan tabel buangan ganti filamen (`flush_multiplier`, `flush_volumes_matrix`) langsung dari file G-code, sama seperti file dari Creality Print. Sebelumnya G-code aplikasi tidak memuat keduanya, sehingga firmware tidak tahu berapa filamen yang harus dibuang di saluran belakang saat ganti warna. Kini keduanya ditulis, dan parser metadata firmware K2 yang open source membacanya dengan benar. Volume buangan di saluran belakang = volume nozzle K2 Pro (183 mm³) + 60 mm³; tanpa prime tower, pembersihan per warna ikut dibuang di saluran. Perkiraan buangan saluran belakang ikut tampil di catatan slicing. colorMatch kini memakai nomor unit CFS asli dari printer (boxId), sama seperti Creality Print, sehingga CFS yang nomornya tidak mulai dari 1 tetap terpetakan dengan benar. Bila printer menolak atau berhenti dengan error, aplikasi menampilkan kode error dan key-nya, beserta arti error CFS yang dikenal (mis. pisau tidak kembali, filamen tersangkut). Belum diuji dengan printer sungguhan. Versi 2.6.1 **menghaluskan bagian hasil pisah warna** dan menambah **tata letak cetak**. Permukaan luar tiap bagian kini ditarik ke permukaan model asli sehingga tidak bertangga per layer lagi. Pasak, lubang, dan bidang sambungan tetap presisi, dan mesh tetap tertutup rapat. Bisa dimatikan lewat sakelar "Haluskan permukaan". Tata letak **Otomatis (minim support)** merebahkan tiap bagian ke posisi dengan overhang paling sedikit dan alas paling lebar, misalnya bagian atas kubus dibalik sehingga lubangnya menghadap ke atas tanpa support. Tata letak **Manual** memuat bagian di posisi aslinya untuk diputar sendiri. Posisi tiap bagian diingat. Pratinjau **Tata letak cetak** menampilkan semua bagian rebah berjajar di plat, dan daftar bagian menunjukkan berapa area support yang dihemat. Pratinjau terurai tidak lagi menampilkan lembaran yang menjulur keluar. Belum diuji cetak di printer sungguhan. Versi 2.6.0 menambah **Pisah per warna (puzzle)** di panel warna model: sakelar ON memisah model multi-warna otomatis menjadi satu bagian per filamen yang dicetak sendiri (tanpa ganti filamen, tanpa sisa purge), lengkap dengan pasak & lubang presisi (celah per sisi bisa diatur, ujung pasak di-chamfer) di bidang sambungan datar dan kunci samping berprofil wajik 45° di bidang tegak; pratinjau 3D terurai tampil sebelum slice, setiap bagian bisa dimuat ke slicer lalu dicetak satu per satu, dan semua bagian bisa diekspor sebagai ZIP STL. Sakelar OFF kembali ke cetak multi-warna langsung. Di tablet, mode grafis Ringan SolidCraft kini tetap memakai kanvas 2× sehingga teks tidak buram. Versi 2.5.2 menjadikan tab Printer saat HP dimiringkan **satu bingkai seperti aplikasi desktop**: kolom kiri tidak digulir, live print 3D mengisi bagian atas dan kamera (1–4 kotak, 16:9 sebesar mungkin) bagian bawah; daftar printer, koneksi LAN, live dari HP lain, pengaturan kamera, sumber filamen, dan kalibrasi ada di kolom kanan yang digulir. Rel menu kiri kini memberi ruang untuk poni/kamera depan sehingga labelnya tidak terpotong. Versi 2.5.1 menambah **tata letak landscape untuk semua tab**: saat HP dimiringkan, Beranda, Filamen (dan detailnya), Printer, Panduan, Akun, Riwayat, dan Kalibrasi tampil dua kolom yang digulir sendiri-sendiri seperti versi desktop. Di tab Printer, live print 3D ada di kiri atas, kamera di bawahnya, dan daftar printer serta pengaturan di kolom kanan. Versi ini juga mengurangi beban GPU di tab Desain 3D untuk mencegah aplikasi macet (ANR). Laporan dari HP Xiaomi menunjukkan thread utama aplikasi tertahan menunggu thread render, yang menunggu GPU yang sedang dipakai SolidCraft. **Mode grafis Ringan** (bawaan) menggambar kanvas SolidCraft pada 1,5× (sebelumnya 2×), mematikan MSAA 4× bawaan SolidCraft, dan memakai jalur WebGL2. Tombol **Ringan/Tajam** di bilah atas tab Desain 3D mengembalikan kualitas penuh. Laporan masalah kini juga mencatat thread render dan GPU dari jejak ANR sistem, serta backend grafis SolidCraft, supaya penyebab berikutnya bisa dipastikan. Belum diuji di HP sungguhan. Versi 2.5.0 menambah **tata letak landscape** di Slicer: tampilan 3D model atau hasil slice beserta tombol slice dan kirim ada di kiri dalam satu layar tanpa gulir, sedangkan semua pengaturan ada di panel kanan yang bisa digulir. Menu tab menjadi bilah vertikal di sisi kiri. Tombol **Edit 3D** di panel model mengirim model ke tab Desain 3D: model dibuka di SolidCraft seperti file yang diseret ke kanvasnya (lalu muncul dialog impor SolidCraft). **Edit support** melukis tanda langsung di model 3D. **Penguat** memaksa support di area itu, bahkan saat support otomatis mati. **Penghalang** melarang support di area itu. **Hapus** membuang tanda. Peta support tampil langsung di model: oranye = support otomatis, hijau = penguat, merah = penghalang. Tanda ikut putaran, skala, dan salinan, serta tersimpan di riwayat. Ada gaya support baru, **Block** dan **Tree Fine**, serta 7 **preset support**: Rata & mudah lepas, Permukaan bawah halus, Paling mudah dilepas, PETG/TPU anti-lengket, Kokoh, Hemat filamen, dan Miniatur. Plat 3D kini punya **pegangan depan dengan watermark logo SHARX 3D Printing** dan **penggaris mm** (garis tiap 10 mm, angka tiap 50 mm) di tepi depan dan kiri. Setelah slice dengan Flexi aktif, kartu **Animasi artikulasi** memperlihatkan bagaimana bagian-bagian bergerak; geser gambar atau slider untuk menggerakkannya sendiri. **Hemat filamen**: garis pembersih awal cetak bisa dipilih Hemat (±8 mm, bawaan), Standar K2 (±30 mm), atau Mati. Pada cetak multi-warna, volume pembersihan dihitung dari pasangan warna (gelap ke terang lebih banyak), sisa warna lama dialihkan ke infill, dan prime tower mengecil sesuai sisa yang perlu dibuang. Ringkasan buangan filamen ditampilkan di catatan slicing. **Multi-warna lebih tahan error**: bila pembagian warna gagal di satu layer, layer itu dicetak dengan warna dominan dan tercatat di catatan slicing, alih-alih slicing gagal. Bila printer menolak mulai cetak, kode error printer ditampilkan. Belum diuji dengan printer, CFS, atau HP sungguhan. Versi 2.4.0 membangun ulang **Flexi** menjadi generator model bersendi lengkap. Ada **80 preset desain** dalam 6 kategori: Mainan, Bola, Panel datar, Organik, Mekanis, dan Kinetik. Model bisa dibagi dengan **6 tata letak**: ruas berantai, kisi ubin, kelopak radial, cincin konsentris, pita lintang bola, dan spiral pegas. Tersedia **9 jenis sendi** yang dicetak tanpa support (permukaan penahan miring 45°): pin, ball-and-socket, engsel lipat, geser, cincin captive, ratchet, universal, living hinge, dan snap-fit. **Celah mekanis**, **celah visual** (garis potong), dan **retensi** diatur terpisah, dengan tabel celah acuan dan **kupon uji celah** (0,20 → 0,45 mm per sendi). Pilihan lain: gerak (tekuk, gelombang, lipat, putar, pilin, geser, mekar, buka/tutup, multi-sumbu), mode **Print-in-Place** atau **Rakit (multi-part)** dengan sendi snap, dan 13 pola alur permukaan. Setiap parameter punya animasi yang ikut berubah saat nilainya digeser. Pratinjau model dihitung dari model asli dalam 7 mode: Solid, Segmen, Sendi, Exploded, Gerak, Cetak, dan Penampang dengan pilihan layer. Validasi memeriksa mesh tertutup, tebal dinding sendi, celah terhadap lebar garis & tinggi layer, retensi, bagian lepas, tabrakan saat ditekuk, support, material, dan fitur kecil. Parameter bisa disimpan sebagai versi lalu dikembalikan. Hasilnya bisa diekspor sebagai **STL**, **3MF**, atau **ZIP berisi STL per bagian**: mesh bertingkat per layer yang tertutup (watertight). Sendi dan celah belum diuji cetak di printer sungguhan: cetak kupon uji celah dulu. Versi 2.3.0 menambah alat plat di Slicer. **Auto Z0** menurunkan bagian model yang melayang ke plat atau ke bagian di bawahnya; seluruh model memang selalu menempel ke plat, dan aplikasi memberi tahu bila ada bagian terpisah yang melayang. **Geser kiri/kanan/maju/mundur** memakai langkah 1/5/10 mm dan tombol tengah; posisi dibatasi agar tetap di plat. **Salinan** mencetak banyak model yang sama sekaligus dalam kisi berjarak 6 mm. **Gabung model lain** meletakkan file kedua di samping model agar model berbeda dicetak sekali jalan. **Cat warna** mewarnai model dengan mengetuknya di tampilan 3D. Area dideteksi otomatis per bagian terpisah atau per permukaan yang dibatasi tepi tajam; warna dari slot CFS atau palet, lalu otomatis dipetakan ke slot CFS. Semua edit model bisa diurungkan. **Flexi** (Opsi slicing) memotong karakter menjadi ruas bersendi print-in-place seperti mainan flexi/gantungan kunci. Pilihannya: pola Lurus/Chevron, jumlah ruas, arah, celah sendi, dan rentang tekuk. Sendi berupa pin kerucut ganda di dalam cincin C bersumbu vertikal, dengan lereng 45° tanpa support, sehingga ruas tidak lepas ke atas/bawah maupun ke samping. Setiap model di plat dipotong sendiri-sendiri. Celah dan kekuatan sendi belum diuji cetak di printer sungguhan; mulai dengan celah 0,35 mm dan sesuaikan. Versi 2.2.0 memindahkan akun dari Beranda ke **ikon foto profil di kanan Panduan**. Ikon memakai foto akun Google, atau foto pilihan sendiri yang tersimpan di HP ini. Ketuk ikon untuk membuka **Kelola akun**: profil & foto, sinkron riwayat Google Drive, live print dari HP lain, privasi, dan keluar. Versi ini juga memperbaiki lampiran foto printer yang selalu gagal dengan "Foto tidak bisa dibuka". Versi 2.1.2 menambah catatan di panduan Akun Google: status OAuth In production tidak perlu test user, dan cara melewati layar "Google belum memverifikasi aplikasi ini". Versi 2.1.1 memperbaiki sentuhan di tab Desain 3D (SolidCraft). Sejak 1.9.4 kanvas diukur dari piksel asli layar (±3,5×) sementara SolidCraft menghitung skala dengan batas 2×. Akibatnya UI mengecil ke tata letak desktop dan setiap ketukan jatuh di tempat lain. Kini ukuran kanvas memakai batas 2× yang sama, dan zoom halaman WebView dimatikan untuk SolidCraft agar cubit & geser sampai ke kanvasnya. Panduan → Akun Google & sinkron kini berisi langkah lengkap menyiapkan Firebase dan cara mengatasi login gagal. Versi 2.1.0 membuat gerakan printer lebih efisien dan menambah **pilihan warna filamen**. Permukaan atas/bawah Monotonic dan ironing di sekitar lubang dikerjakan per area, satu sisi lubang sampai selesai lalu pindah ke area terdekat. Sebelumnya setiap baris menyeberangi lubang dengan retraksi dan z-hop. Pada model uji berlubang, penyeberangan turun dari 378 menjadi 2. Tiap pulau kini dicetak tuntas (dinding lalu isian) sebelum pindah ke pulau terdekat, begitu juga tiap kolom support. Pada dua kubus terpisah, lompatan jauh turun dari 154 menjadi 79 untuk 75 layer. Warna filamen dipilih di Slicer dari palet atau dari warna slot CFS printer. Warna itu dipakai di pratinjau model & jalur dan tersimpan di riwayat. Saat sumber CFS "Otomatis", slot berbahan cocok dengan warna itu diutamakan. Versi 2.0.0 menambah **login Gmail**: riwayat cetak (model, parameter, G-code) tersinkron lewat Google Drive akun, dan live print 3D bisa ditonton dari HP lain lewat akun yang sama (lihat bagian Akun Google). Versi 1.9.4 meringankan tab Desain 3D: kanvas SolidCraft digambar maksimal 2× kepadatan piksel (bukan ±3,5× di layar 1440p) karena pekerjaan GPU WebView ikut menahan thread utama aplikasi hingga ANR. Versi 1.9.3 memperbaiki slicing yang gagal dengan "Overlay input is mixed-dimension" pada model yang bagiannya hanya bersentuhan di tepi (mis. model print-in-place). Versi 1.9.2 menghapus batas 2 juta gerakan di live print dan print preview: G-code sebesar apa pun bisa dibuka; bila melebihi memori ponsel, gerakan hampir segaris digabung khusus untuk tampilan (layer & posisi file tetap tepat, file yang dikirim ke printer tidak berubah). Versi 1.9.1 memperbaiki viewer 3D yang lambat di 1.9.0 (shader ditolak GPU sehingga jatuh ke renderer CPU) dan menjeda halaman web saat tabnya tidak dibuka. Versi 1.9.0 menambah **cetak multi-warna dengan CFS**: warna model (3MF Creality Print/Orca/Bambu/PrusaSlicer, OBJ+MTL,
STL berwarna) dideteksi, tiap warna dipetakan ke slot CFS 1A–4D (disarankan dari warna filamen yang terbaca di CFS),
warna yang diketuk **disorot di 3D**, lalu slicer membuat region per warna, ganti filamen K2, dan prime tower.
Juga perbaikan aplikasi macet (ANR) di tab Desain 3D dan laporan diagnostik di Panduan.
Profil, panduan, slicer, kalibrasi, dan SolidCraft (APK rilis) bekerja offline; jaringan dipakai untuk printer di LAN
dan tab 3D Models.

> Aplikasi independen, tidak berafiliasi dengan Creality. Nama produk disebut hanya untuk
> menunjukkan kompatibilitas.

## Isi

| Bagian | Isi |
| --- | --- |
| Filamen | 68 entri: 37 baris tabel resmi Creality, 24 filamen tambahan (rekomendasi umum), 7 material di luar kemampuan K2 Pro beserta alasannya |
| Nozzle | 0.2 / 0.4 / 0.6 / 0.8 mm, dengan blokir otomatis untuk kombinasi berisiko (mis. CF di 0.2 mm) |
| Opsi hasil | Detail Ultra, Kualitas Tinggi, Standar, Cepat/Draft, Kuat/Fungsional, Permukaan Halus, Mode Vas |
| Suhu kustom | Nozzle, nozzle layer awal, bed, bed layer awal, dan chamber bisa diubah (±1/±5 °C) di atas preset; tersimpan per filamen dan dipakai di lembar setting, slicer, G-code, dan cetak LAN. Preset tetap terlihat, dengan peringatan bila di luar rentang anjuran material. Bila hanya suhu utama diubah, suhu layer awal ikut bergeser dengan selisih preset |
| Setting lengkap | Pohon setting Creality Print: tab Process **Quality / Strength / Speed / Support / Multifilament / Others** dan profil **Filament** (± 330 baris per profil). Nama setting dan nilai dalam bahasa Inggris persis seperti di slicer; penjelasan dalam bahasa Indonesia. Bisa dicari lintas tab |
| Animasi | Setiap setting bisa diketuk untuk membuka animasi fungsinya (layer, seam & scarf, urutan dinding, Classic vs Arachne, kecepatan, akselerasi, jerk, suhu, kipas, retraksi, flow, pressure advance, MVS, overhang, bridge, support, raft, brim/skirt, prime tower, fuzzy skin, vase, dll.) |
| Galeri infill | 28 pola Creality Print/Orca: Monotonic, Monotonic line, Rectilinear, Aligned Rectilinear, Zig Zag, Cross Zag, Locked Zag, Line, Grid, Triangles, Tri-hexagon, Cubic, Adaptive Cubic, Quarter Cubic, Support Cubic, Lightning, Honeycomb, 3D Honeycomb, Lateral Honeycomb, Lateral Lattice, Cross Hatch, TPMS-D, TPMS-FK, Gyroid, Concentric, Hilbert Curve, Archimedean Chords, Octagram Spiral. Animasi digambar dari jalur yang dihitung slicer yang sama (pola 3D berubah per layer), kepadatan bisa digeser |
| Infill & permukaan di slicer | Deretan kartu animasi untuk memilih pola sparse infill dan pola **top surface**, **bottom surface**, **internal solid infill**; preset hasil permukaan (Smooth, Standard, Fast, Aligned, Concentric, Hilbert, Spiral, Star); **ironing** (No ironing / Top surfaces / Topmost surface / All solid layer, pola Rectilinear/Concentric, flow 5–30%, spacing 0,05–0,30 mm) |
| Parameter kustom | Layer height, wall loops, top/bottom shell layers, dan print speed (50–150%) di atas profil; masing-masing dengan animasi setting dan **animasi dampak 3D**: kotak potong 24×24×8 mm di-slice ulang dengan nilai yang sama seperti slicer lalu dibangun layer demi layer (dinding, alas, isian, atap, ironing) |
| Riwayat cetak | Saat dicetak lewat **Kirim ke printer**, model (STL), semua parameter (filamen, nozzle, mode, suhu kustom, support, brim, infill, permukaan, penyesuaian, skala, orientasi), ringkasan, gambar 3D kecil, dan G-code otomatis tersimpan; bisa juga disimpan manual. Tampil sebagai **kartu bergambar 3D yang digeser ke samping** di bawah hasil slice; ketuk kartu → **Lihat** atau **Hapus** (dengan konfirmasi). Detail menampilkan model 3D, **hasil slice** (jalur G-code tersimpan), dan semua parameter; **Restore** memakai preset itu di Slicer untuk model yang sedang dibuka, **Reprint** mengirim G-code tersimpan yang sama ke printer pilihan, **Buka model ini + parameternya** memuat model dan semuanya |
| Model besar | File dari pemilih file, unduhan Printables (termasuk ZIP), dan ekspor SolidCraft disalin/diunduh ke cache aplikasi lalu dibaca **bertahap** (STL biner & ASCII, OBJ, 3MF lewat SAX per objek), dengan progres per tahap (menyalin, mengekstrak, membaca, menyederhanakan, menyiapkan tampilan). Tidak ada batas ukuran file selain ruang penyimpanan. Model hingga ± 2 juta segitiga (sesuai memori aplikasi; `largeHeap`) dibaca utuh; yang lebih detail dibaca ulang sambil **disederhanakan otomatis** (vertex clustering satu lintasan dengan posisi titik berbasis quadric, sel dipipihkan pada sumbu yang tipis): sudut tajam tetap tajam, mesh tertutup tetap tertutup. Panel Model menampilkan jumlah segitiga asli dan hasil, jarak rata-rata ke permukaan asli, dan batas pergeseran terburuk. Bila memori tetap habis, pembacaan diulang dengan anggaran setengahnya |
| Slicer | STL (biner/ASCII), 3MF (termasuk proyek multi-file dengan `p:path`), dan OBJ, atau model contoh. Skala, putar X/Y/Z (±15°/±90°), **Rebahkan otomatis** (sisi datar terluas ke plat), **Balik 180°**; model selalu diturunkan sampai menempel di plat. Slicing di latar belakang (bisa dibatalkan), simpan G-code |
| Viewer 3D | OpenGL ES 2.0: model dan jalur cetak diunggah sekali ke GPU, hanya digambar ulang saat disentuh. 1 jari = putar 360°, 2 jari = geser + cubit zoom, ketuk dua kali = reset, putar otomatis, preset Iso/Depan/Samping/Atas/Bawah/Plat, layar penuh, tandai overhang > 45°, layer bisa digeser, fitur bisa disembunyikan. Model > 400 ribu segitiga disederhanakan (vertex clustering). Tanpa GPU: renderer perangkat lunak |
| CFS | Membaca isi CFS (`boxsInfo`: jenis, nama, warna, sisa) dan memilih slot yang berisi bahan profil. Kartu pilihan **Otomatis** (slot cocok bila CFS terdeteksi, spool holder bila tidak), **Spool holder**, atau slot tertentu (bisa dipilih walau printer belum tersambung). Keterangan diagnosis (printer tidak menjawab / `cfsConnect = 0` / tidak ada unit aktif) dan data mentah `boxsInfo`. Isi dibaca ulang tepat sebelum mulai cetak; bila CFS ada tetapi tidak ada slot yang cocok, cetak tidak dimulai |
| Daftar printer | Printer ditambahkan dengan nama, alamat IP, mode, dan foto (opsional, diperkecil ke 640 px) sebagai kartu yang digeser ke samping; ketuk kartu untuk memilih, lalu **Edit** atau **Hapus**. Tiap printer punya sambungan, status, sambung otomatis, kamera, live 3D, dan sumber filamen sendiri. Alamat yang sama tidak bisa dipakai dua printer. Printer dari versi 1.7 menjadi entri pertama |
| Cetak ke beberapa printer | Setelah slice, **Kirim ke printer** membuka daftar centang: pilih satu atau beberapa printer, lalu **Unggah & cetak** atau **Unggah saja**. Rencana sumber filamen (CFS/spool) ditampilkan per printer dan progres unggah tiap printer terlihat di Slicer. Pilihan terakhir diingat. Reprint dan kalibrasi memakai dialog yang sama |
| Kamera | **Grid 1, 2, 3, atau 4 tampilan**, printer tiap kotak dipilih sendiri; tata letak & pilihan tersimpan. WebRTC bawaan K2 (port 8000), stream MJPEG (port 8080), atau webcam Moonraker. Nyala otomatis saat printer tersambung, pencarian dengan cadangan berurutan, sambung ulang otomatis, mode kompatibilitas (frame digambar aplikasi) bila video WebRTC tampil hitam, petunjuk & sakelar lampu bila gambar gelap, layar penuh, info resolusi/fps, berhenti saat aplikasi di latar |
| Mode printer | Mode **Creality bawaan** (unggah HTTP port 80 + WebSocket 9999, sama seperti slicer PC) atau **Moonraker/Fluidd** (4408/7125, printer yang di-root). Deteksi otomatis, unggah & cetak dengan konfirmasi, status suhu/progres/layer, jeda/lanjut/hentikan |
| Kalibrasi (opsional) | Panel **Kalibrasi (opsional)** di bagian bawah tab Printer. Uji ala Creality Print: Temperature tower, Flow rate Coarse & Fine, Pressure advance Tower & Line, Retraction, Max volumetric flow, VFA. Tiap uji punya animasi, rentang Start/End/Step yang bisa diubah, G-code K2 Pro dengan pratinjau 3D, Kirim & cetak, Simpan G-code, cara membaca hasil, dan **Pilih hasil terbaik → Terapkan ke filamen**. Hasil (flow ratio, PA, panjang retraksi, MVS, batas kecepatan dinding; suhu ke suhu kustom) hanya dipakai bila diterapkan, tersimpan per filamen, bisa dihapus, dan ikut tercatat di Riwayat cetak |
| Sesi tersimpan | Model, skala, orientasi, semua parameter slicer, mode pratinjau, dan tab terakhir disimpan otomatis (400 ms setelah perubahan, tulis atomik). Saat aplikasi dibuka lagi semuanya kembali sama dan model di-slice ulang bila sebelumnya sudah di-slice |
| Desain 3D | Tab **Desain 3D** menjalankan [SolidCraft](https://github.com/tangency-labs/solidcraft) 0.66.0 **offline** dari aset APK rilis (lihat [third_party/solidcraft](third_party/solidcraft/README.md)); build debug memakai versi online. Layar penuh: bilah info & menu tab hilang sendiri setelah 4 detik atau saat halaman disentuh, dan muncul lagi dengan **geser ke atas dari pegangan di tepi bawah** (atau ketuk). File STL/3MF/OBJ yang diekspor langsung terbuka di tab Slicer. Halaman tetap hidup saat berpindah tab |
| 3D Models | Tab **3D Models** membuka [Printables](https://www.printables.com/model). Tombol Download (STL/3MF/OBJ, atau ZIP "Download all": bila berisi beberapa model, pilih satu) langsung membuka file di Slicer. Login email/kata sandi akun situs bisa di dalam aplikasi; Google memblokir login akun Google di WebView, jadi aplikasi menyediakan **Buka di Chrome** untuk login Gmail (file yang diunduh di Chrome bisa dibuka dengan FilaTune) |
| Panduan | Alur kalibrasi, troubleshooting, suhu chamber, CFS & spool, nozzle, layer pertama, filamen macet, TPU, CF/GF, multi-warna, glosarium, keamanan, tabel pengeringan; di bagian bawah **Printer K2 Pro**: keamanan koneksi LAN, spesifikasi, cara aplikasi menghitung, dan sumber data |

Setiap nilai diberi label asal: **Resmi** (tabel Creality), **Umum** (rekomendasi umum),
**Turunan** (dihitung aplikasi), atau **Bawaan** (biarkan nilai bawaan Creality Print).

## Cara menghitung

- Nilai dasar per filamen (suhu, pressure advance, MVS, flow ratio, kipas, retraksi) dipakai apa
  adanya untuk profil Standar dengan nozzle 0.4 mm.
- Opsi hasil mengatur tinggi layer (mengikuti pola profil Creality Print), dinding, atap/alas, infill,
  suhu, kipas, kecepatan, dan akselerasi.
- Kecepatan tiap fitur dibatasi MVS: `v ≤ MVS / (tinggi layer × lebar garis)`. Dinding luar dan
  permukaan atas memakai 80% MVS.
- Pola infill mengikuti opsi hasil; PETG dan TPU memakai Gyroid agar nozzle tidak menyeret garis.
  Ironing dimatikan untuk material lengket (PETG/TPU), dan Top Z distance support dinaikkan untuk PETG.
- Semua hasil dijepit ke batas K2 Pro: nozzle 300 °C, bed 110 °C, chamber 60 °C, 600 mm/s,
  20.000 mm/s², dan laju alir hotend 40 mm³/s.

## Slicer internal

Slicer ditulis dalam Kotlin dengan [JTS](https://github.com/locationtech/jts) untuk geometri 2D.
Semua angka diambil dari profil aplikasi (filamen × nozzle × opsi hasil):

- Tinggi layer & layer awal, jumlah dinding (plus dinding ekstra bergantian), lapisan atas/bawah,
  ke-28 pola infill (`Infill`: garis terpotong, Hilbert, Archimedean, Octagram, honeycomb 2D/3D/lateral,
  lattice, cross hatch & quarter cubic berubah per tinggi, TPMS-D/TPMS-FK/Gyroid dari kontur medan implisit;
  kepadatan dikalibrasi ke persen yang dipilih), pola permukaan atas/bawah/isian padat, ironing (tipe, pola,
  flow, spacing; kecepatan 30 mm/s), mode vas spiral, posisi seam, kompensasi elephant foot.
- Semua pilihan pola & penyesuaian tercatat di header G-code (`sparse_infill_pattern`, `top_surface_pattern`,
  `bottom_surface_pattern`, `internal_solid_infill_pattern`, `ironing_type`, `wall_loops`, `print_speed_factor`, dst.).
- Kecepatan per fitur dengan batas MVS, perlambatan layer awal, akselerasi per fitur (`M204`),
  dinding overhang & jembatan (arah jembatan dari tumpuan ke tumpuan, kipas overhang),
  perlambatan & kipas berdasarkan waktu layer, kipas aux, retraksi & z-hop, suhu layer awal → layer
  berikutnya, pressure advance (`SET_PRESSURE_ADVANCE`).
- G-code Klipper untuk K2 Pro: header `HEADER_BLOCK`, `START_PRINT EXTRUDER_TEMP=… BED_TEMP=… CHAMBER_TEMP=…`,
  garis purge seperti profil mesin K2 Pro, `;TYPE:` per fitur, `SET_PRINT_STATS_INFO`, dan `END_PRINT`.
  G-code selalu memakai alat `T0` seperti profil resmi; slot CFS fisik dipilih saat mulai cetak.
- Support otomatis dengan pilihan ala Creality Print:
  - **Type**: Tanpa support, Normal (auto), Tree (auto). **Style**: Grid, Snug, Pillar, Tree Slim, Tree Strong,
    Tree Hybrid, Organic. Setiap gaya dan pengaturan support/raft punya animasi.
  - **Support foot**: 1–3 layer padat tipis di plat di bawah support, lebarnya otomatis mengikuti jejak support
    (+ margin 0–5 mm), kaki dengan celah ≤ 8 mm disambung menjadi satu alas agar support tidak slip (mis. PETG).
    Tidak dipakai bila raft aktif.
  - **Threshold angle** 10–80°, **On build plate only**, **Remove small overhangs**, **Don't support bridges** (bentang ≤ 10 mm).
  - **Base pattern**: Rectilinear, Rectilinear grid, Zig-zag, Gyroid, Concentric, Hollow; spacing, sudut pola,
    **support wall loops**, **normal support expansion**.
  - **Top/Bottom Z distance**, **XY distance**, **top/bottom interface layers**, pola antarmuka (Rectilinear,
    interlaced, Grid, Concentric) dan **interface spacing**; nilai kosong ikut profil filamen.
  - **Tree**: branch angle, branch distance, branch diameter, tip diameter (cabang menyatu ke batang, menghindari model).
  - **Raft** 0–6 layer dengan raft expansion (model diangkat setinggi raft + jarak kontak), brim, skirt.
  Semua pilihan tercatat di header G-code (`support_type`, `support_style`, `raft_layers`, dst.).
- Slicing berjalan di thread latar berprioritas rendah. **Build 3D realtime**: kontur tiap layer (samar) lalu
  jalur cetak tiap layer yang selesai langsung ditambahkan ke buffer GPU yang hanya bertambah (potongan 64 ribu
  vertex, tanpa menyusun ulang layar), dengan printhead di layer yang sedang diproses. Viewer bisa diputar
  360° selama slicing; kartu juga menampilkan tahap, persen, waktu, dan tombol batal merah.

Batasan: Lightning, Adaptive Cubic, dan Support Cubic memakai zona kerucut 45° di bawah permukaan atas
(lebih sederhana dari Orca); Contour Concentric dan Spiral Inset belum ada; kepadatan Rectilinear
tersambung ±7–14% di atas nominal karena garis penyambung. Dinding Classic (tanpa Arachne), support otomatis saja (tanpa lukis support manual),
tree/Organic/Pillar support berupa cabang lurus yang lebih sederhana dari Creality Print, tanpa seam scarf atau fuzzy skin.
Untuk model rumit gunakan Creality Print di PC dengan setting dari aplikasi.

**Multi-warna.** Warna per segitiga dibaca dari file model (maksimal 16 warna = 4 unit CFS × 4 slot). Setiap layer
dibagi per warna: permukaan atas/bawah yang dilukis (setebal shell), pita sepanjang sisi yang dilukis (setebal dinding +
isian), lalu bagian tertutup per warna; sisanya memakai warna dominan pulau itu. Bagian yang lebih sempit dari
satu garis digabung ke warna dominan. Urutan warna per layer dimulai dari filamen yang sedang terpasang, sehingga
pergantian seminimal mungkin. Setiap ganti filamen memakai urutan Orca untuk K2 (angkat spiral, ke X0 Y160, `T<n>`),
lalu membuang ±45 mm³ ke prime tower 35 mm di samping model (tower berhenti setelah pergantian terakhir). Kepala G-code
menulis `filament_colour`/`filament_type`/`filament_slot` per alat, dan cetak dimulai dengan `colorMatch` berisi semua
alat (`T1A`, `T1B`, …) ke slot CFS masing-masing. Estimasi waktu menambah ±86 detik per ganti filamen (perkiraan,
belum diukur di printer). Batasan: tanpa flush ke infill/support, tanpa mode vas multi-warna, satu profil suhu untuk
semua filamen, dan perilaku ganti filamen belum diuji di K2 Pro sungguhan.

## Sambungan printer

Protokol LAN bawaan firmware Creality berbasis Klipper tidak didokumentasikan resmi; implementasi
mengikuti sumber komunitas (lihat Sumber). Port printer tidak memakai sandi atau enkripsi, jadi gunakan
hanya di jaringan tepercaya. Uji `PrinterLinkTest` memakai printer simulasi (MockWebServer) untuk
memeriksa pesan yang dikirim aplikasi; ini belum membuktikan perilaku setiap versi firmware K2 Pro.

**CFS.** Aplikasi mengirim `{"method":"get","params":{"boxsInfo":1}}` lewat WebSocket 9999. Unit CFS aktif
(`type` 0, `state` 1) dinomori ulang 1..n, warna `#dRRGGBB` diubah ke `#RRGGBB`. Untuk slot CFS, cetak
dimulai dengan `colorMatch` (alat `T1A`, `T1B`, … → `boxId`/`materialId`) lalu `multiColorPrint`; untuk spool holder
dengan `opGcodeFile` (+ `enableSelfTest: 0`), seperti klien Creality di OrcaSlicer. Mode Moonraker tidak
membaca CFS.

**Kamera.** WebRTC: halaman lokal di WebView membuat offer (tanpa server STUN/TURN, jadi hanya LAN),
aplikasi mengirimnya sebagai base64 JSON ke `POST http://IP:8000/call/webrtc_local` (`Content-Type: plain/text`)
dan meneruskan jawabannya, sama seperti go2rtc `creality://`. Beberapa firmware K2 dilaporkan menutup
video di port 8000; aplikasi lalu mencoba MJPEG `http://IP:8080/?action=stream` dan webcam yang terdaftar
di Moonraker (`/server/webcams/list`). Semua akses jaringan kamera berjalan di thread latar; renderer
WebView yang mati ditangani sendiri agar aplikasi tidak ikut ditutup. Halaman WebRTC menyalin video ke
canvas dan melaporkan kecerahan; bila video berisi gambar tetapi layar tetap hitam (dicek dengan
PixelCopy), mode kompatibilitas aktif sendiri dan frame JPEG ditampilkan langsung oleh aplikasi.
Lampu: `{"method":"set","params":{"lightSw":0|1}}`. Stream kamera dimiliki `CameraController` (bukan layar), jadi
berpindah tab atau menutup panel tidak memutus sambungan; frame MJPEG tidak di-decode selama tidak ada yang
melihat, dan stream baru dilepas setelah aplikasi 3 menit di latar.

**Sambung otomatis.** Printer baru dan printer yang pernah tersambung disambung lagi sendiri saat aplikasi dibuka
(coba ulang 5 s → 60 s, berhenti saat di latar). Bila printer sedang mencetak file yang pernah dikirim dari aplikasi,
G-code diambil dari riwayat/cache sehingga tampilan live 3D langsung muncul. Tombol Putuskan mematikan sambung
otomatis printer itu.

**Beberapa printer.** Daftar printer, printer aktif, tata letak & isi grid kamera, printer live 3D, dan tujuan cetak
terakhir disimpan di `SharedPreferences` "printers" (`PrinterStore`). Setiap printer punya file pengaturan sendiri
(`printer-<id>`: mode kamera, sumber filamen, sambung otomatis), cache G-code live sendiri (`live-gcode-<id>`), dan
foto di `files/printer-photos`; menghapus printer ikut menghapus ketiganya. Entri yang rusak dilewati. Kamera
printer yang tidak sedang ditampilkan di grid melepas stream-nya (sambungan printer tetap). Hanya printer yang
dipilih di Live print 3D yang mengunduh/menyusun G-code live, agar memori tidak berlipat.

## Cetak live 3D & simulasi

Tab Printer menampilkan cetakan yang sedang berjalan dalam 3D: jalur yang sudah dicetak, layer aktif (lebih
terang), sisa model samar, dan printhead (nozzle, blok, badan, gantry) yang bergerak mengikuti printer. Viewer
bisa diputar 360°, dibuka layar penuh, dan kamera bisa mengikuti tinggi layer.

- **G-code yang dicetak.** File yang dikirim dari aplikasi disalin ke cache (`cacheDir/live-gcode`, 4 terbaru).
  Mode Moonraker mengunduh file yang sedang dicetak (`/server/files/gcodes/…`, maks. 256 MB). Firmware stok
  K2 tidak menyediakan unduhan G-code, jadi cetakan yang dikirim dari PC dimuat manual ("Muat file G-code…").
- **Timeline.** `GcodeTimeline` membaca G-code sekali (G0–G3 termasuk busur, G90/G91, M82/M83, G92, M204,
  `SET_VELOCITY_LIMIT`, M220, penanda layer Orca/Creality/Cura/Prusa) dan menghitung waktu setiap gerakan
  dengan perencana gaya Klipper (akselerasi trapesium + `square_corner_velocity`), plus offset byte tiap baris.
- **Sinkron.** `LiveTracker` mencocokkan laporan printer ke timeline, berurutan: posisi nozzle
  (`curPosition` WebSocket Creality / `motion_report.live_position` Moonraker) → posisi baca file
  (`virtual_sdcard.file_position`) → layer → persen. Dinding yang berulang tiap layer dipilih dengan layer yang
  dilaporkan printer sampai terkunci, lalu dengan kontinuitas waktu; kunci dilepas bila layer terus berbeda
  > 8 s. Laju printer dikalibrasi dari laporan 20–120 s terakhir, koreksi meluruh halus (τ 0,8 s), dan
  playhead di layar tidak pernah mundur kecuali saat loncat (> 6 s).
- **Render.** Satu buffer GPU berisi 2 vertex per gerakan sesuai urutan cetak, jadi "sudah dicetak" =
  satu `drawArrays(0, 2·i)`; travel dibuang di vertex shader. Posisi printhead dihitung di thread GL tiap
  frame (RENDERMODE_CONTINUOUSLY hanya saat mencetak/simulasi berjalan), tanpa rekomposisi Compose.
  Aplikasi meminta mode layar dengan refresh tertinggi (`preferredDisplayModeId`) dan `Surface.setFrameRate`
  (Android 11+); meteran "LIVE · N fps" menampilkan fps nyata di perangkat.
- **Print preview** di pratinjau slicer (tombol di panel hasil langsung memutar): putar/jeda, kecepatan
  1×/2×/5×/10×/25×/50×/100×/200×/500× dengan perkiraan lama preview, slider waktu, layer & jenis jalur saat
  ini, dan waktu perencana dibanding perkiraan slicer.

Batasan: fps nyata bergantung GPU ponsel dan ukuran G-code (diuji hanya dengan GL tiruan & renderer
perangkat lunak, bukan di ponsel); ketepatan posisi bergantung seberapa sering printer melapor; Z laporan
Klipper ikut kompensasi bed mesh sehingga Z hanya dipakai sebagai petunjuk. Tidak ada batas jumlah gerakan:
bila G-code melebihi anggaran memori ponsel, gerakan yang hampir segaris digabung khusus untuk tampilan
(toleransi ditampilkan di pratinjau). Nomor layer dan posisi file tetap tepat; estimasi waktu jadi perkiraan.

## Akun Google (login Gmail)

Popup "Masuk dengan Google" muncul saat aplikasi dibuka; kartu akun ada di Beranda.

- **Riwayat cetak** tersinkron dua arah: satu bundel zip per entri (`h-<id>.zip`: model + warna, parameter, gambar,
  G-code) di folder data aplikasi Google Drive akun (scope `drive.appdata`). Hapus di satu HP ikut terhapus di HP lain.
- **Live dari HP lain**: HP yang tersambung ke printer menerbitkan status tiap ±4 detik ke Firestore
  `users/{uid}/live/{printer}`; HP lain menampilkannya di tab Printer memakai tampilan live 3D yang sama, dengan
  G-code dari riwayat akun.
- Menyiapkan: proyek Firebase milik pemilik aplikasi (Authentication Google, Firestore dengan
  [firebase/firestore.rules](firebase/firestore.rules), Google Drive API aktif), aplikasi Android `com.filatune.k2` dengan
  SHA-1 kunci tanda tangan APK. Taruh `google-services.json` di `app/` (tidak di-commit) atau `-PfirebaseConfig=path`.
  Tanpa file itu APK tetap jalan dan kartu akun menjelaskan bahwa login belum disiapkan.

## Struktur

```
app/src/main/java/com/filatune/k2/
├── backend/            # Kelompok backend (tanpa Android UI)
│   ├── model/          # K2Pro (batas mesin), Filament, ResultOption, ProfileValues, InfillPattern, Visual
│   ├── data/           # FilamentCatalog, MaterialTraits, Guides, TempPrefs (suhu kustom), sumber
│   ├── engine/         # ProfileEngine (perhitungan), ProfileSheet (pohon setting & teks bagikan)
│   ├── slicer/         # MeshReader (streaming), MeshSimplifier, ModelArchive, Orientation, Contours, Fill, Infill (28 pola), PatternSampler, ImpactModel, SliceParams, Slicer, GcodeWriter
│   ├── calibration/    # Calibration (uji kalibrasi → mesh/jalur + rencana per Z/XY untuk GcodeWriter)
│   ├── history/        # PrintHistory (format & folder riwayat cetak), SlicerSession (sesi slicer tersimpan)
│   ├── live/           # GcodeTimeline (G-code → gerakan + waktu + offset), LiveTracker (Playhead, LiveCursor)
│   └── printer/        # PrinterLink, CrealityLink (HTTP + WebSocket), MoonrakerLink, Cfs (slot & rute filamen), PrinterStore (daftar printer), PrinterPrefs
│       └── camera/     # CameraProbe, sinyal WebRTC K2, MjpegReader
└── ui/                 # Kelompok UI (Jetpack Compose)
    ├── visual/         # SettingVisual (animasi tiap setting), PatternSamples (pola dari PatternSampler)
    ├── viewer/         # Viewer 3D: OrbitCamera, Geometry, BuildGeometry (build slice realtime), MeshPlacement, ViewerCore (OpenGL ES), SoftwareRaster, Viewer3D
    ├── history/        # HistoryViewModel (simpan + gambar kecil), HistoryScreen (strip kartu, daftar, detail 3D + hasil slice, Restore, Reprint, hapus)
    ├── live/           # LiveScene (timeline + geometri + playhead), PrintSimulation
    ├── calibration/    # CalibrationViewModel & CalibrationScreen (menu Kalibrasi opsional)
    ├── web/            # WebModelScreen (tab Desain 3D & 3D Models → Slicer, layar penuh), SolidcraftBundle (SolidCraft offline dari aset)
    ├── settings/       # UserTemps & TemperaturePanel (suhu kustom per filamen), UserCalibration
    ├── slicer/         # SlicerViewModel, SlicerOptions (infill, permukaan, parameter kustom), ImpactView (animasi dampak 3D), SupportPanel, SliceProgressCard (build 3D realtime), tampilan layer 2D
    ├── printer/        # PrinterViewModel (daftar printer), PrinterSession (per printer), PrinterFleetUi (kartu, form, grid kamera, pilih tujuan cetak), panel LAN, LivePrintController & LivePrintPanel, panel CFS, kamera
    ├── theme/          # Warna SHARX 3D Printing (navy, hijau, merah stop)
    ├── components/     # SharxLogo, StopButton, Panel, dll.
    ├── screens/  navigation/
```

## Build & uji

Butuh JDK 17 dan Android SDK 36 (`local.properties` berisi `sdk.dir`).

```bash
gradle :app:testDebugUnitTest   # uji data & mesin, slicer, koneksi printer simulasi, tur layar, katalog animasi (PNG di app/build/screenshots)
gradle :app:assembleRelease     # APK di app/build/outputs/apk/release (mengunduh & memeriksa SolidCraft ±257 MB)
gradle :app:assembleRelease -PsolidcraftWebDir=/path/ke/build-web   # SolidCraft dari folder lokal
```

APK rilis berukuran ±90 MB karena membawa SolidCraft; build debug tidak membawanya.

Tanpa `keystore.properties`, APK rilis ditandatangani dengan kunci debug agar bisa langsung dipasang.
Untuk distribusi, buat `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

Uji `ProfileEngineTest` memeriksa setiap kombinasi filamen × nozzle × opsi (lebih dari 1.000 profil)
terhadap batas mesin, batas MVS, dan rentang material, serta mencocokkan profil Standar 0.4 mm
dengan tabel resmi. Uji yang sama memastikan pohon setting memuat nama-nama setting Creality Print
yang penting dan setiap setting punya nilai serta penjelasan. `VisualCatalogTest` menggambar setiap
jenis animasi dan semua pola infill pada tiga fase (`visual-*.png`) untuk diperiksa secara visual.
`SlicerTest` men-slice kubus, silinder vas, uji jembatan, dan bola, lalu memeriksa jumlah layer,
batas koordinat plat, feedrate ≤ 600 mm/s, keseimbangan retraksi, volume ekstrusi, suhu, kipas,
support, overhang, semua pola infill, pola permukaan & ironing, penyesuaian layer/dinding/atap/kecepatan
sampai ke G-code, serta pembacaan STL/OBJ/3MF. `LargeModelTest` membaca model di atas anggaran memori dari file
(STL biner & ASCII, OBJ, 3MF dengan beberapa salinan dalam cm, baik dari memori maupun dibaca ulang per objek) dan
memeriksa jumlah segitiga, mesh tetap tertutup, volume, titik di dalam batas pergeseran, sudut kotak tetap tepat,
pelat 0,5 mm tidak hilang, progres, dan pembatalan. `ModelArchiveTest` dan `ModelImportTest` memeriksa arsip ZIP
(pilih model, entri STORED, arsip rusak), unduhan bernama `.bin`, salinan dari pemilih file, pembersihan file
sementara, dan info penyederhanaan yang ikut tersimpan di sesi. `InfillPatternTest` memeriksa kepadatan tiap pola terhadap
persen yang dipilih, pola 3D berubah antar layer, cakupan pola permukaan, dan zona lightning/adaptive.
`PrintHistoryTest` memeriksa riwayat: model & semua parameter tersimpan utuh, urutan terbaru dulu, entri rusak
dilewati tetapi bisa dihapus, tanda "dicetak", dan nilai yang tidak dikenal kembali ke bawaan.
`CfsTest` memeriksa pembacaan `boxsInfo`, pemilihan slot otomatis, dan JSON mulai cetak; `CameraTest`
memeriksa format sinyal WebRTC, pembacaan MJPEG (dengan/tanpa Content-Length, frame terpotong), pencarian
kamera, urutan cadangan, sambung ulang, nyala otomatis, dan bahwa respons dibaca di luar thread pemanggil.
`OrientationTest` memeriksa putar X/Y/Z, balik, rebahkan otomatis, arah normal, dan bahwa viewer menempatkan
model persis sama dengan mesh yang di-slice. `TemperatureOverrideTest` memeriksa suhu kustom sampai ke
G-code. `SupportOptionsTest` memeriksa bahwa setiap tipe, gaya, pola, dan antarmuka support menghasilkan
jalur; tree memakai jejak plat jauh lebih kecil dari normal; ambang sudut, "hanya di plat", "jangan support
jembatan", dan raft benar-benar mengubah G-code; serta progres melewati semua tahap dan bisa dibatalkan.
`LiveTimelineTest` memeriksa timeline dari G-code hasil slicer (jumlah & Z layer, offset baris, fitur, waktu
vs perkiraan slicer), busur, mode relatif/absolut, retraksi, waktu trapesium, serta pelacak (terkunci ke posisi
nozzle, tidak mundur, jeda, loncat, selesai, kalibrasi laju, lepas dari layer yang salah).
`ViewerCoreLiveTest` menggambar tampilan live ke GL tiruan yang memeriksa setiap `drawArrays` tetap di dalam
buffer, dan mengukur waktu CPU per frame. Tur layar memotret panel cetak live (Moonraker simulasi dengan
unduhan G-code dan posisi nozzle), print preview di slicer, pilihan infill/permukaan/parameter kustom dengan
animasi dampak 3D, serta alur riwayat cetak (simpan → daftar → detail 3D → terapkan → hapus).
`CalibrationGcodeTest` men-slice setiap uji kalibrasi dan memeriksa G-code-nya: suhu turun per blok, PA naik per mm
(tower) dan per garis (line), retraksi naik per tinggi, kecepatan max flow sesuai MVS, flow per petak, pita kecepatan
VFA, serta validasi rentang. `SlicerSessionTest` membuka ulang ViewModel dan memeriksa model, parameter, dan slice
ulang otomatis; `LiveReopenTest` memeriksa cetak live terdeteksi lagi setelah aplikasi dibuka ulang. Tur layar juga memotret menu kalibrasi (buat G-code → pilih → terapkan) dan kamera yang
tetap tersambung saat panel disembunyikan. `PrinterFleetTest` memeriksa daftar printer, grid kamera, printer live, dan
tujuan cetak yang bertahan setelah aplikasi dibuka ulang, penghapusan printer beserta file-filenya, serta entri rusak;
tur layar menambah/menghapus printer, memilih grid kamera, memeriksa dialog cetak multi-printer, dan menguji form
printer (IP salah, alamat ganda, nama kosong, simpan, ubah). `SolidcraftBundleTest` memeriksa jalur aset yang ditolak,
respons 200/404/405, tipe MIME, dan skrip penonaktif service worker. Semua memakai printer/kamera simulasi, bukan
perangkat asli; SolidCraft offline belum dijalankan di ponsel sungguhan. Model besar diukur di JVM desktop dengan heap
dibatasi (STL 5 juta segitiga, 238 MB: ± 1,1 detik dibaca & disederhanakan di heap 256 MB; 3MF 5 juta segitiga:
± 9 detik), belum di ponsel sungguhan; ponsel biasanya beberapa kali lebih lambat.

## Sumber

- [Creality Wiki — K2 Plus Recommended Filament Parameters](https://wiki.creality.com/en/k2-flagship-series/k2-plus/filament-parameters) (tabel parameter seri K2)
- [Creality Wiki — K2 Pro](https://wiki.creality.com/en/k2-flagship-series/k2-pro) dan [chamber temperature](https://wiki.creality.com/en/k2-flagship-series/k2-pro/chamber-temp)
- [Creality Wiki — CFS 2 supported filaments](https://wiki.creality.com/en/cfs-2/supported-filaments-precautions)
- [Creality Wiki — Filament drying](https://wiki.creality.com/en/filament-drying)
- [Creality Wiki — Print TPU filament](https://wiki.creality.com/en/k2-flagship-series/k2-plus/print-tpu-filament)
- [Creality Wiki — K2 Pro first layer](https://wiki.creality.com/en/k2-flagship-series/k2-pro/first-layer-adhesion-compression) dan [jammed filament](https://wiki.creality.com/en/k2-flagship-series/k2-pro/jammed-filament)

Slicer & sambungan printer:

- [OrcaSlicer — profil mesin Creality K2 Pro 0.4 nozzle](https://github.com/SoftFever/OrcaSlicer/blob/main/resources/profiles/Creality/machine/Creality%20K2%20Pro%200.4%20nozzle.json) (start/end G-code, batas mesin)
- P. Lindstrom, *Out-of-Core Simplification of Large Polygonal Models* (SIGGRAPH 2000) dan M. Garland & P. Heckbert,
  *Surface Simplification Using Quadric Error Metrics* (SIGGRAPH 1997): dasar penyederhanaan model besar saat dibaca
- [Creality Wiki — K2 Plus 3rd-party slicing](https://wiki.creality.com/en/k2-flagship-series/k2-plus/3rd-party-slicing)
- [layerstream-slicer](https://github.com/iliap669/layerstream-slicer) dan [creality-flightdeck API](https://github.com/Floriantoine/creality-flightdeck) (protokol HTTP + WebSocket 9999)
- [PrintGuard — printers](https://github.com/oliverbravery/PrintGuard/blob/main/docs/printers.md), [HelixScreen — Creality K2](https://helixscreen.org/dev/printers/creality-k2/), [SimplyPrint — K2 Plus](https://simplyprint.io/setup-guide/creality/k2-plus)

SolidCraft:

- [tangency-labs/solidcraft](https://github.com/tangency-labs/solidcraft) (kode MIT OR Apache-2.0; nama, logo, dan ikon di bawah SolidCraft Brand Licence) dan [NOTICE](https://raw.githubusercontent.com/tangency-labs/solidcraft/HEAD/NOTICE)

CFS & kamera:

- OrcaSlicer [CrealityPrintAgent.cpp](https://github.com/OrcaSlicer/OrcaSlicer/blob/main/src/slic3r/Utils/CrealityPrintAgent.cpp) dan [CrealityPrint.cpp](https://github.com/OrcaSlicer/OrcaSlicer/blob/main/src/slic3r/Utils/CrealityPrint.cpp) (`boxsInfo`, `colorMatch`, `multiColorPrint`)
- [ha_creality_ws](https://github.com/3dg1luk43/ha_creality_ws) (status `cfsConnect`, isi CFS)
- go2rtc [client_creality.go](https://github.com/AlexxIT/go2rtc/blob/master/internal/webrtc/client_creality.go) dan [dokumentasi WebRTC](https://go2rtc.org/internal/webrtc/) (sinyal kamera port 8000), [K2-Camera](https://github.com/DnG-Crafts/K2-Camera)
- Forum Creality: [K2 Plus camera feed no longer on port 8000](https://forum.creality.com/t/k2-plus-camera-feed-no-longer-on-port-8000/51384), [K2 Pro webcam feed](https://forum.creality.com/t/k2-pro-webcam-feed-to-homeassistant-or-frigate/54563); [Creality Helper Script — kamera K2 Plus](https://sw3defy.github.io/Creality-Helper-Script-Wiki-K2-Plus/configurations/configure-camera/)

Tabel resmi diterbitkan untuk K2 Plus (seri K2). Aplikasi menerapkannya pada K2 Pro hanya di dalam
batas K2 Pro. Filamen di luar tabel memakai rentang umum produsen dan harus dikalibrasi.
