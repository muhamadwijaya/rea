# Studio 3D

Aplikasi Android yang menjalankan "perusahaan" karyawan AI: meriset tren, memilih jam tayang, menulis naskah,
menyutradarai film animasinya (digambar Claude, ninja 2D, atau 3D), merender video vertikal di ponsel, lalu menayangkannya ke YouTube Shorts, TikTok,
Instagram Reels, dan Facebook Reels. Ada juga tab Clipper untuk memotong video panjang dan membuat video afiliasi.
Tidak ada server perantara; semua berjalan di ponsel.

## Siapa mengerjakan apa

| Pekerjaan | Yang mengerjakan |
|---|---|
| Semua karyawan (ide, naskah, sutradara, mutu, analisis) | Semua AI yang terhubung bekerja bersamaan: model gratis OpenRouter, DeepSeek lewat OpenCode, Antigravity, dan Gemini. Yang gagal langsung digantikan yang lain. Saat jatah OpenRouter habis, Claude Code memimpin lewat login langganan pemilik |
| Strategi target pemilik, memahami tautan, melatih tim | Claude Code bila sudah masuk; selain itu model gratis |
| Suara narator dan transkrip klip | Gemini lewat kunci Google AI Studio. Suara dan mesinnya (TTS, Live, TTS ringan, suara ponsel) didengar dulu di tab Atur. Bila mesin pilihan habis jatahnya, video memakai mesin Gemini lain, menunggu, atau memakai suara ponsel, sesuai pilihan pemilik |
| Seluruh gambar film, kalimat demi kalimat | Claude Code di Bengkel, memakai login langganan pemilik; lihat **Film yang digambar Claude** |
| Gambar benda 2D untuk film ninja | Pustaka vektor gratis lewat Iconify (Noto, Fluent, Twemoji, dan lainnya); yang tidak ada digambar AI sebagai SVG |
| Mencari benda 3D yang sesuai naskah | Gudang model gratis (3dassets.dev dan asset-gate); Gemini memilih dengan melihat gambarnya |
| Membuat benda yang tidak ada di gudang | Claude Code mengoperasikan Blender atau SolidCraft di dalam "bengkel", memakai login langganan Claude |
| Merender semua frame video | Filament dan MediaCodec, memakai GPU ponsel |

Pemilik bisa memilih sendiri otak tiap karyawan; lihat **Otak dan skill karyawan**.
Karyawan inti dan spesialis yang bisa direkrut memakai panduan kerja dari katalog The Agency (284 agen).

Blender tidak merender videonya: Cycles tanpa GPU butuh sekitar 2 detik per frame 540x960 di komputer uji 4 inti
(16 sampel), jadi video 2 menit memakan berjam-jam. Blender membuat model beserta gerakannya sekali, lalu Filament
merendernya.

## Memasang

1. Pasang APK, buka **Pengaturan > Buat video contoh** untuk menguji mesin videonya tanpa kunci apa pun.
2. Di Pengaturan, tekan **Masuk dengan OpenRouter** dan isi kunci Google AI Studio. Keduanya gratis.
3. Tekan **Izinkan kerja tanpa henti** supaya Android tidak menunda tim.
4. Opsional: buka **Bengkel 3D**, tekan **Pasang bengkel**, lalu **Masuk ke Claude**. Tanpa bengkel, video memakai
   properti bawaan. Bengkel butuh ponsel 64-bit, RAM sekitar 4 GB, dan ruang kosong 2,5 GB.
5. Opsional: di Bengkel 3D, pasang **DeepSeek** (tanpa akun) dan **Antigravity** (masuk dengan akun Google).
6. Hubungkan akun di tab **Atur** tiap channel, lalu nyalakan sakelarnya.

Aplikasi tidak membaca atau menyimpan token Claude; Claude Code menyimpannya sendiri di foldernya.

**ChatGPT Plus** (opsional, juga di Bengkel 3D) memakai langganan ChatGPT pemilik lewat Codex CLI resmi, bukan API. Nyalakan dulu izin
login dengan kode perangkat di pengaturan keamanan ChatGPT, tekan **Masuk ke ChatGPT**, lalu tempel kode yang tampil di halaman
`auth.openai.com`. ChatGPT bisa mengerjakan semua tugas Claude: tugas tim, riset web, film 2D, dan benda 3D. Bila Claude gagal atau jatahnya
habis, ChatGPT mengambil alih, begitu pula sebaliknya; yang didahulukan dan modelnya bisa dipilih. Token masuknya disimpan Codex sendiri.
Codex dijalankan tanpa alat shell, aplikasi, maupun plugin supaya jatahnya hemat dan wewenangnya kecil. Bila modelnya tidak terbuka untuk akun itu,
model bawaan Codex yang dipakai.

## Regu AI gratis

| AI | Cara masuk | Batas |
|---|---|---|
| OpenRouter | Masuk lewat peramban (OAuth PKCE); kuncinya tersimpan terenkripsi di ponsel | Lihat bagian Batasan |
| DeepSeek V4.1 Flash lewat OpenCode | Tanpa akun dan tanpa kunci | Dihitung per alamat internet; masa gratisnya ditentukan OpenCode |
| Gemini lewat Antigravity CLI | Akun Google | Jatah gratis mingguan dari Google |
| Gemini lewat Google AI Studio | Kunci gratis | Jatah harian Google |

Qwen tidak lagi punya login gratis. Aplikasi mendahulukan model DeepSeek dan Qwen dari daftar gratis OpenCode, jadi Qwen
ikut dipakai begitu tersedia di sana. AI yang jatahnya habis diistirahatkan lalu dicoba lagi sendiri.

## Kantor 3D

- Kantornya kapal bergaya jet tempur film pahlawan super yang melayang di luar angkasa, dengan nebula, bintang, Bumi, dan planet
  lain di sekelilingnya. Bentuknya rancangan sendiri (`ship.rs`, `space.rs`), bukan salinan model film.
- Pandangannya berputar 360 derajat. Dinding yang menghalangi kamera turun sendiri. Bila kamera menjauh, atapnya menutup dan
  seluruh kapal terlihat dari luar.
- Posisi karyawan bertahan selama aplikasi hidup; saat tab dibuka lagi, waktu yang terlewat disusulkan.
- Percakapan di balon ucapan bolak-balik 3 sampai 6 kalimat. AI menulisnya dari keadaan saat itu: judul dan tahap video, hasil
  kerja terakhir, catatan editor, kendala, dan janji pada teguran sebelumnya. Dialog yang memuat angka di luar data atau
  menyebut tim lain dibuang. Satu panggilan AI menulis hingga empat dialog, hanya selama ruangannya dilihat. Tanpa AI, dialognya
  disusun dari fakta yang sama dengan kalimat yang bergantian.
- Hal yang disepakati saat ditegur ikut masuk ke tugas orang itu selama sehari.
- Papan tulis menampilkan target, antrean, jam FYP, dan catatan pemilik. Catatan itu ikut masuk ke tugas setiap agen.
- Monitor menampilkan hasil kerja terakhir karyawannya: naskah, storyboard, catatan pemeriksaan, atau halaman yang ia baca.
- Layar besar 7 meter selalu berada di seberang kamera, jadi terlihat dari semua sudut. Saat ada yang bekerja, layarnya memantau
  langsung: siapa, tugas apa, sudah berapa lama, dan halaman atau hasil terakhirnya. Saat luang, bergantian menampilkan info
  terbaru untuk tim itu dan tontonan, dan yang menganggur berkumpul menonton. Pemilik bisa memilih isinya sendiri.
- Tontonannya video buatan tim yang masih ada di ponsel dan film terbuka Blender Foundation (CC BY, dari archive.org). Film dari
  internet hanya diputar lewat Wi-Fi. Suaranya menyala saat layar besarnya didekati.
- Info di layar besar dan monitor periset berupa foto halaman web sungguhan yang diperbarui berkala. Teksnya dibaca Periset Tren
  tim yang bersangkutan saja. Bisa dimatikan di Pengaturan untuk menghemat kuota.
- Ruang kantor pusat berisi direktur utama, keempat direktur channel, dan staf umum. Anggota tim ada di ruang channel-nya.

- Kantor berjalan di thread sendiri dan mengikuti layar sampai 120 Hz. Bila dua detik berturut-turut di bawah 72 gambar per detik,
  mutu bayangan sudut, penghalus tepi, lalu resolusinya diturunkan sendiri. Angkanya tampil di pojok ruangan.
- Kantor yang dimatikan berhenti seluruhnya: tidak ada tugas AI, percakapan, peramban, film, atau simulasi. Tugas AI yang terlanjur
  terkirim saat tombolnya ditekan tetap selesai satu kali.

## Beberapa channel YouTube

- Tombol **+** di halaman YouTube membuat channel dengan akun, tim, jadwal, dan analitik sendiri (`Platform` di `model.rs`).
- Penonton (boleh beberapa sekaligus) dan tipe konten bisa dipilih, atau dikenali tim dari isi channel-nya. Bila anak termasuk penontonnya, videonya ditandai "dibuat untuk anak-anak",
  memakai dunia cerah, dan tidak pernah memuat tautan belanja.
- Semua channel yang memakai Client ID yang sama berbagi jatah harian API YouTube.

## Tautan afiliasi dari Google Sheet

- Tempel tautan sheet di Clipper, tab Afiliasi. Sheet-nya harus bisa dilihat siapa saja yang memiliki link. Baris baru terbaca dalam
  20 detik selama aplikasi terbuka, dan sekitar 15 menit saat ditutup.
- Barangnya dikenali dari halaman tokonya. Yang tidak terbaca ditandai supaya pemilik mengisi kolom Nama.
- Tautan yang ditonton tetapi tidak laku, atau sepi, diserahkan ke Tim Rekonstruksi yang memilih pembeli dan sudut baru, paling banyak
  beberapa putaran. Angka terjual hanya diketahui dari kolom Terjual, karena toko tidak memberikannya ke aplikasi.

## Pemisahan tim

Tiap channel punya direktur, arah khas (`roster::direction`), niche, ide, playbook, dan pelajaran sendiri. Setiap tugas AI menyebut
tim mana yang dilayani dan melarang memakai ide atau angka channel lain. Judul yang sedang digarap tim lain tidak boleh diambil.
Yang melintasi tim hanya arahan direktur utama, permintaan pemilik untuk beberapa channel sekaligus, dan spesialis yang sengaja
direkrut pemilik untuk semua tim.

## Alur produksi

1. Periset membaca bahan fakta (Wikipedia) sebelum naskah ditulis. Naskah dengan istilah produksi atau kalimat lebih dari 32
   kata ditolak otomatis.
2. Tiap baris naskah punya satu benda utama dan sampai tiga benda lain yang ikut diucapkan. Benda tambahan muncul tepat saat
   namanya terdengar, dan kamera berpindah menyorotnya (`shots.rs`). Satu sudut kamera paling lama tiga detik.
   Kalimat tentang cara kerja diperagakan dengan penampang yang bagiannya bergerak: berputar, naik turun, atau mengalir.
   Tempatnya salah satu dari 18 ruang dan alam yang luas (`place.rs`), misalnya dapur, laboratorium, bawah laut, atau dalam tubuh.
   Robot hanya pemandu dan menjadi pemeran utama paling banyak di satu adegan.
   Penulis menetapkan daftar bendanya, lalu sutradara dan pembuat model hanya boleh memakai daftar itu.
   Geraknya dihitung `motion.rs`: benda dirakit, diurai, ditumpuk, memilin, terbang, menggelinding, dan cara masuk serta perpindahan
   kameranya berganti tiap adegan. Gaya bawaannya film yang digambar Claude; gaya lain bisa dipilih di tab Atur.
3. Setiap adegan menyebut nama bendanya. Pembuat model bertanya ke tim gudang dulu (`company/scout.rs`): yang pernah dipakai
   langsung dipakai lagi, lalu gudang dan sumber gratis dicari, lalu GitHub. AI memilih calon yang benar dengan melihat gambarnya.
   Yang benar-benar tidak ada dibuat Claude di Blender memakai panduan `core/src/panduan3d.md` dan bagian siap pakai
   `core/src/perkakas.py` (papan sirkuit, chip, roda gigi, baut, pipa, dan lain-lain), disimpan untuk video berikutnya, atau
   disusun Desainer Model dari bentuk dasar. Pembuat model yang wajib disebut ditulis otomatis di caption.
4. Sebelum dirender, satu gambar dari tiap adegan diperiksa terhadap kalimatnya. Benda yang tidak nyambung diganti, satu putaran.
5. Editor yang menemukan kesalahan langsung menulis versi benarnya. Setelah perbaikan kedua video diteruskan; topik yang
   tidak layak diganti satu kali pada putaran yang sama.

## Direktur dan timnya

- Untuk tiap video, direktur membaca daftar anggota yang sebenarnya saat itu (fungsi, skill, rekam jejak, beban), termasuk yang
  baru direkrut, lalu menunjuk siapa mengerjakan langkah apa. Kartu videonya memuat seluruh anggota proyek, tugas, dan masukannya.
- Bila keahlian yang dibutuhkan belum ada, direktur mengirim permohonan ke kolom **Pray for Director**. Kabulkan merekrut
  orangnya; yang ditolak tidak diminta lagi selama 14 hari.

## Aset 3D

- Tab **Aset 3D** menerima repositori GitHub, tautan Poly Haven dan ambientCG, halaman unduhan, serta berkas GLB, glTF, USDZ, ZIP,
  dan gambar. Isi repositori hanya didaftar; berkasnya diunduh saat dibutuhkan.
- Tim gudang (tiga orang) mendaftar sendiri pustaka gratis (Papyszoo, mint.gg, ToxSam, Vuena, dan Asia 3D yang berisi benda Indonesia),
  memperbaruinya tiap minggu, dan dua kali sehari mencari repositori baru di GitHub menurut 50 kelompok benda bergiliran. Yang dihapus
  pemilik tidak ditambahkan lagi. Bisa dimatikan di tab ini.
- Hanya lisensi yang membolehkan pemakaian komersial yang diterima. Bila lisensi sebuah pustaka berubah menjadi terbatas, pustakanya dicabut.
- Model diunduh satu per satu saat dipakai, lalu diperiksa: utuh, bergambar lengkap, dan paling banyak 700.000 segitiga. Simpanannya
  dibatasi 1,5 GB; yang paling lama tidak dipakai dibuang lebih dulu. Tiap video mencatat asal dan lisensi modelnya.
- Tim 3D mencari di gudang ini dulu, lalu gudang gratis. Material bertekstur menempel pada benda buatan tim, dan gambar partikel
  menggantikan partikel bawaan.
- Situs yang menolak unduhan otomatis atau butuh login perlu diunduh lewat peramban, lalu dipilih dengan Tambah berkas.

## Benda di kantor

- Pemilik bisa menaruh paling banyak delapan benda per ruangan (GLB, USDZ, atau gambar material sampai 50 MB). AI menentukan
  namanya, jenisnya, bisa dipakai tim atau tidak, ukuran, dan geraknya. Hewan berkeliling lewat lorong; benda yang berguna didatangi tim.
- Benda bisa dipindah, dihapus, dipakai juga di video, atau diubah lewat permintaan tertulis: warna, cahaya, ukuran, letak, dan
  geraknya. Bentuk modelnya tidak berubah.

## Target, tautan, dan pelatihan

- **Target GOD** di beranda: nominal per minggu, bulan, atau tahun. Direktur utama membaginya ke tiap direktur channel dan
  memperbarui strateginya setiap hari. Target memandu kerja, bukan jaminan penghasilan. Uang masuk dicatat pemilik karena
  API yang dipakai aplikasi ini tidak memberi angka pendapatan.
- **Tautan**: video YouTube ditonton lewat Gemini; TikTok hanya terbaca judul dan deskripsinya; artikel dibaca teksnya.
  Isi tautan diperlakukan sebagai data, dan videonya dibuat orisinal.
- **Pelatihan**: seluruh aktivitas disimpan di `aktivitas.jsonl` pada ponsel, lalu diringkas sekali sehari menjadi paling
  banyak 24 pelajaran yang dibaca karyawan sebelum bekerja. Ini ingatan perusahaan, bukan melatih ulang model AI.
- **Belajar dari rujukan**: tautan pemilik juga menghasilkan 2-5 teknik untuk penulis, sutradara, dan desainer model di channel itu,
  dan bila perlu tim mencari sendiri repositori skill untuk keahlian yang kurang (bisa dimatikan di Pengaturan).
- **Karyawan** bisa diganti nama, job desk, otak, skill, dan karakter 3D-nya, atau dipecat. Jabatan inti langsung diisi orang baru.

## Otak dan skill karyawan

Di tab **Tim**, tekan **Ubah** pada karyawan.

- **Otak**: Otomatis, Claude Opus/Sonnet/Haiku atau ChatGPT Plus (login langganan di Bengkel, bukan API), DeepSeek, Antigravity, Gemini, atau
  satu model gratis OpenRouter atau OpenCode. Pilih AI-nya dulu, lalu modelnya. **Terapkan ke semua tim** memakainya untuk semua orang di semua channel,
  dan tombol yang sama ada di Pengaturan bagian **Otak semua tim**. Bila AI pilihan tidak bisa dipakai, AI lain menggantikan dan alasannya tampil di kartunya, atau
  tugasnya menunggu bila **Jangan digantikan AI lain** dinyalakan. Obrolan santai di kantor tetap memakai AI otomatis, dan hanya Claude atau ChatGPT
  yang bisa mengoperasikan Blender.
- **Skill**: cari repositori di GitHub atau tempel tautannya (boleh langsung ke satu folder). Hanya berkas panduan `.md` yang
  dibaca, lalu diringkas AI menjadi paling banyak 14 teknik per jabatan. Skrip di repositori tidak diunduh atau dijalankan, dan
  teknik yang memuat alamat, perintah terminal, atau akses berkas dibuang. Satu orang memegang paling banyak empat repositori,
  kecuali tim gudang yang tidak dibatasi; tiap tugas hanya membawa empat catatan yang paling cocok supaya tokennya tidak membengkak.
- **Saran**: daftar per jabatan di `core/data/tips.json`, diperbarui tiap hari dari GitHub (minimal 500 bintang, lisensi bebas). Jabatan
  yang belum punya skill dipasangkan satu, dan kartunya menunjukkan berapa tugas yang memakainya.
- **Otomatis**: tim hanya mengambil sendiri repositori berlisensi bebas dengan minimal lima bintang, paling banyak dua per tautan.
- Tidak butuh akun GitHub. Bila API GitHub membatasi (60 permintaan per jam per alamat internet, sering habis di jaringan seluler),
  arsip repositorinya diunduh langsung dan hanya berkas `.md`-nya yang disimpan; paling banyak 80 MB dibaca. Pencarian juga memakai
  katalog skills.sh lewat alamat yang tidak didokumentasikan resmi, jadi bisa berubah sewaktu-waktu.

## Karakter sendiri

Karyawan di kantor dan pemandu di dalam video (semua channel atau per channel) bisa diganti dengan berkas `.usdz` atau
`.glb` sampai 50 MB.

- USDZ diubah menjadi GLB di ponsel. Bentuk, tekstur, tulang, dan animasi tulang ikut; perubahan bentuk wajah (BlendShape)
  dari USDZ belum ikut.
- Model bertubuh orang diberi gerak: berjalan, berlari, duduk, mengetik, menerangkan, melambai, dan lain-lain. Tulang yang
  sudah ada dikenali dari nama atau letaknya. Model tanpa tulang dibuatkan tulangnya dari bentuk badannya; hasilnya paling
  baik bila kedua kaki terpisah dan lengannya tidak menempel di badan.
- Mulut memakai morph atau tulang rahang bila ada. Bila tidak ada, dagunya yang digerakkan.
- AI mengenali tokohnya dari gambar (butuh kunci Google AI Studio) atau dari nama berkas dan keterangan pemilik, lalu memilih
  cara berjalan, cara terbang, dan jurusnya. Di kantor ia terbang untuk jarak jauh dan mengeluarkan jurus saat menegur; di
  video, gerak LARI dan LOMPAT menjadi terbang dan suasana MARAH menjadi jurusnya.
- Sebelum dipakai, karakter baru dijejerkan dengan rekan satu tim di sebelah tiang ukur, atau dengan pemandu video sekarang di
  bingkai kamera videonya. Tingginya bisa diatur 40 sampai 160% dari robot bawaan, dan bisa diubah lagi tanpa mengunggah ulang.
- Hewan, kendaraan, dan benda digerakkan sebagai satu badan.
- Pemilik bertanggung jawab atas hak pakai karakternya.

## Film yang digambar Claude

Gaya **Otomatis** dan **Digambar AI** membuat gambar yang mengikuti naskah, bukan memilih dari adegan siap pakai.

Naskahnya langsung digambar: tidak ada storyboard, rapat mutu, atau tokoh bawaan aplikasi, dan Claude sendiri yang menentukan pelakunya.
Gaya yang dipilih pemilik wajib dipakai dan tidak pernah diganti gaya lain; bila belum bisa digambar, videonya menunggu dengan alasannya di kartu.

1. Narasi direkam dulu. Claude mendapat naskah beserta detik tiap katanya, lalu menulis satu berkas `film.js`: satu adegan Canvas 2D untuk
   tiap baris, dan tiap benda muncul saat namanya diucapkan (`at(i, 'kata')`). Perkakasnya di `core/src/reel/kit.js`.
2. Claude hanya menulis kode. Halamannya dijalankan di WebView proses `:render`, dua gambar tiap baris ditata menjadi lembar, lalu pemeriksa gratis
   mencocokkannya dengan naskah dan gayanya: Gemini, atau model OpenRouter gratis yang bisa melihat bila Gemini habis. Bila lolos, Claude tidak dipanggil lagi.
   Aplikasi juga memeriksa sendiri: benda naskah yang diucapkan tetapi tidak dimunculkan pada katanya, dan baris yang gambarnya tidak mengikuti ucapan.
   Bila ada yang salah, Claude hanya menerima adegan itu beserta gambarnya, bukan seluruh film, dan menjawab dengan potongan kodenya. Paling banyak dua putaran.
   Bila kedua pemeriksa gratis habis, Claude tidak menggantikannya; hanya pemeriksaan aplikasi yang berlaku.
3. Rendernya tidak memakai AI: ponsel mengambil 30 gambar per detik dari halaman itu, menambahkan teks narasi, logo channel, musik, dan bunyi.
   Mengganti suara tidak menggambar ulang filmnya.
   Beberapa juru gambar (Web Worker, `core/src/reel/regu.js`) mengerjakan gambar yang berbeda sekaligus, sebanyak separuh inti prosesor. Mereka berlatih
   dulu: film yang gambarnya bergantung pada urutan, atau juru yang macet, dilanjutkan satu per satu seperti biasa.

- **Gaya gambar video** di tab Atur berisi semua gaya di katalog Lemo-Opuscar beserta gambar contohnya. Daftarnya dibaca ulang dari cabang utama repo itu
  sekali sehari (`core/src/looks.rs`): gaya baru muncul bertanda **Baru** dan diumumkan lewat notifikasi, gaya yang dihapus hilang. Tombol **Cek gaya baru**
  memeriksanya sekarang. Panduan gaya di ponsel diperbarui tiap minggu. Tanpa internet, daftar terakhir tetap dipakai.
- Pemilik boleh memilih satu gaya, atau beberapa supaya bergantian. Bila dibiarkan Otomatis, tim memilih menurut isi video tanpa mengulang enam gaya terakhir.
- **Ukuran video** di tab Atur berlaku per channel untuk semua gaya video: 9:16, 4:5, 1:1, atau 16:9, pada 540p, 720p, atau 1080p. Letak benda dan teks
  mengikuti bentuknya. Facebook Reels selalu 9:16.
- Paling banyak sekitar 60 ribu token langganan per video (perkiraan, belum diukur). Bila jatahnya habis, videonya menunggu; film yang terputus atau rusak
  dilanjutkan dari kode terakhirnya. Film ninja 2D hanya menggantikan bila gayanya Otomatis tanpa pilihan, dan Claude maupun ChatGPT belum masuk atau
  ponselnya tidak bisa merekam halamannya.
- **Gambar ulang** di kartu video yang belum tayang memakai gaya, bentuk, dan ketajaman yang sekarang dipilih dengan naskah yang sama.
- Kode filmnya tidak dipercaya: internetnya tertutup, hanya berkas film itu yang bisa dibaca, dan yang macet dihentikan setelah 30 detik.
- Panduan gayanya milik [Lemo-Opuscar](https://github.com/lemomo-ai/lemo-opuscar) dan tidak dibawa di dalam APK. Ponsel mengunduhnya dari sumbernya
  untuk film pemilik sendiri, seperti yang diizinkan lisensinya. Gaya yang aslinya
  3D, memakai peta sungguhan, atau memerlukan pembuat gambar tidak dipilih otomatis; bila pemilik memilihnya, Claude menggambar versi 2D-nya.

## Video dari animasi HTML

Di tab Konten channel, bagian **Video dari animasi HTML**: pilih berkas `.html` atau tempel kodenya. Ponsel merekamnya di layar maya pribadi, menambahkan
musik dan logo channel, lalu videonya mengikuti alur terbit biasa. Tidak ada token AI yang dipakai. Waktu halamannya digerakkan aplikasi
(`core/src/reel/jam.js`), jadi CSS, SVG, Canvas, GSAP, dan Lottie tepat pada detiknya walau ponselnya lambat. WebGL, video di dalam halaman, dan suaranya
tidak ikut terekam. Halamannya hanya boleh mengambil pustaka dari cdnjs, jsDelivr, unpkg, dan Google Fonts.

Idenya dari Motion2Video Pro (github.com/imthedark-dark/motion2video-pro, MIT) dan AnimRender Studio (github.com/shaniram/animrenderstudio, tanpa
lisensi): jam maya, layar maya, dan penggambaran yang berjalan bersama encoder. Kodenya ditulis sendiri; tidak ada kode keduanya di sini.

## Video panjang YouTube

Kartu **Video panjang YouTube** di tab Atur channel YouTube: 5 sampai 20 menit, 16:9, 0 sampai 7 video per minggu, atau dipesan dengan **Buat satu
sekarang**. Hanya satu jenis cerita yang berjalan; pekerjaan jenis lainnya berhenti di tempatnya sampai dipilih lagi (`core/src/company/saga.rs`).

| | Cerita buatan sendiri | Cerita film |
|---|---|---|
| Bahan | Judul atau tautan berita dari pemilik; bila kosong, dipilih dari riset tren | Berkas atau tautan film milik pemilik, judul di Internet Archive, atau pilihan tim dari riset |
| Gambar | Digambar AI dengan gaya Lemo-Opuscar pilihan pemilik; tokoh bab pertama dipakai lagi di semua bab | Selalu adegan asli filmnya, urut dari awal sampai akhir |
| Suara | Sampai empat pencerita, berganti menurut tokoh dan suasana | Satu pencerita |
| Musik | Menurut suasana tiap bab | Menurut suasana tiap bab |

- **Tema** menentukan nada naskah, suara pencerita dan pemerannya, musik, dan bunyinya sekaligus (`core/src/tone.rs`): Edukasi, Sejarah, Petualangan,
  Drama, Komedi, Keluarga, Motivasi, Fantasi, Fiksi ilmiah, Aksi, Romansa, Kriminal, Misteri, dan Horor. Bila tidak dipilih, temanya ditentukan dari
  ceritanya sendiri saat alurnya disusun, tanpa panggilan AI tambahan. Suara yang diatur pemilik tidak pernah diganti tema.
- **Suara tokoh** (`core/src/voices.rs`): tiap tokoh yang bicara punya jenis kelamin dan satu suara Gemini sendiri yang sejenis, tetap sama di semua bab, dan
  tidak pernah meminjam suara pencerita. Penulisnya menyebut nama pembicara tiap baris, bukan nomor suara; nama yang belum dikenal menjadi tokoh baru dengan
  suara baru. Ada 16 suara pria dan 14 wanita; bila tokohnya lebih banyak dari itu, suara yang paling jarang dipakai diulang. Jenis kelamin dan suaranya bisa
  dipilih di tab Atur, atau diganti di meja editor tanpa menggambar ulang.
- **Umur tokoh** ikut menentukan suaranya: anak, remaja, dewasa, atau lansia, dari penulisnya atau pilihan pemilik. Tidak ada suara Gemini yang benar-benar
  anak atau lansia, jadi ponsel membentuknya dari rekaman yang sudah ada (`reshape` di `core/src/audio.rs`): anak lebih tinggi, lansia lebih berat dan pelan.
  Anak laki-laki meminjam suara wanita muda, seperti di film animasi. Mengganti umur tidak memakan jatah selama rekamannya masih tersimpan.
- **Cara bercerita** (`Manner` di `core/src/tone.rs`) dan tempo 80-125% mengatur pencerita sekaligus naskahnya. Temponya naik turun sendiri menurut isi
  kalimat, dan jedanya lebih panjang setelah pertanyaan dan sebelum kejutan.
- Tiap baris diperiksa sampai kata terakhirnya (`faithful` di `core/src/live.rs`). Yang berhenti di tengah diulang, lalu dibacakan per kalimat; yang tetap
  tidak selesai tidak dipakai. Akhir kata yang meluruh pelan tidak dipangkas, dan akhir bab diberi hening 0,7 detik.
- Nada rekamannya diukur. Yang jelas tertukar jenis kelaminnya dibuang dan mesin Gemini berikutnya dicoba. Nada pria dan wanita bertumpuk di tengah, jadi
  pemeriksaan ini hanya menangkap yang jauh melenceng. Bila suara ponsel diizinkan, satu bab penuh memakainya dengan nada berbeda untuk tiap tokoh.
- Dikerjakan per bab sekitar dua menit, dan tiap bagian langsung tersimpan. Aplikasi yang tertutup atau jatah yang habis dilanjutkan dari bab terakhir.
- Suaranya mendahulukan Gemini Live. Keterangan videonya memuat daftar bab, sumber cerita, dan lisensi film.
- **Kisah nyata** hanya disebut bila sumbernya benar-benar ditemukan; alamat yang tidak ada di catatan riset dibuang. Tanpa sumber, videonya menyebut diri rekaan.
- Film diambil dari Internet Archive hanya bila berlabel domain publik, CC BY, atau CC BY-SA (`core/src/movies.rs`). Label itu diisi pengunggahnya dan bisa
  keliru, jadi periksa sebelum tayang. Situs film bajakan tidak didukung, dan potongannya tidak diatur untuk menghindari pemeriksaan hak cipta.
- Gemini menonton satu gambar tiap 8 detik atau lebih jarang (paling banyak 420). Adegan berdarah dijadikan abu-abu; adegan telanjang dan yang tidak terbaca
  tidak dipakai. Halaman panel dari 3 sampai 5 wajah muncul paling banyak dua kali per bab (`core/src/comic.rs`).
- Semua gaya Lemo-Opuscar bisa dipilih untuk kedua jenis cerita. Di cerita film, warna gayanya dipakai di kotak teks dan gambar di halaman panel
  disentuh ulang oleh ponsel (`core/src/busana.rs`), tanpa token AI. Adegannya sendiri dipotong apa adanya: tanpa zoom, tanpa efek, dan dipasang di
  kalimat yang sedang menjelaskannya.
- **Sunting video** di kartu videonya adalah meja editor: tulis permintaan dan AI yang mengubah barisnya, atau ubah sendiri. Hanya bab yang berubah
  dikerjakan ulang.
- Perkiraan, belum diukur: sampai 60 ribu token langganan per bab cerita buatan sendiri; cerita film jauh lebih sedikit. Video 20 menit sekitar 450-675 MB.
  YouTube hanya menerima video di atas 15 menit dari channel yang sudah diverifikasi nomor telepon.

## Musik dan bunyi

Diatur terpisah untuk video pendek (kartu **Musik dan bunyi**) dan film (di kartu **Video panjang YouTube**).

- **Lagu** diambil dari katalog Incompetech karya Kevin MacLeod, sekitar 1.400 lagu, dan daftarnya dibaca ulang tiap hari (`core/src/music.rs`). Lisensinya
  CC BY 4.0: gratis dan boleh untuk video berpenghasilan, tetapi pembuatnya wajib disebut. Aplikasi menulisnya di keterangan video. Yang diunduh hanya bagian
  yang dipakai, dan 24 lagu terakhir disimpan. Tanpa internet, dipakai musik buatan ponsel (`core/src/audio.rs`), yang tidak butuh keterangan.
- **Otomatis** memilih lagu menurut suasana isinya dan tidak mengulang lagu selama masih ada yang lain. **Pilih sendiri** memakai lagu yang dicentang bergantian.
- **Musik mengikuti cerita** (`core/src/foley.rs`): pelan dan redup saat tenang, naik saat genting, dan menahan napas sebelum kejutan. Dihitung dari naskahnya, tanpa AI.
- **Bunyi** slide, halaman panel, gerak benda, hujan, pintu, langkah, dentuman, dan lainnya disintesis di ponsel lalu ditaruh tepat saat terlihat atau diucapkan.
  Dicocokkan dari kata di naskah, jadi kata kiasan sesekali ikut berbunyi. Channel anak tidak diberi bunyi yang menakutkan.
- `cargo run --example dengar -- <folder> HOROR EDUKASI` membuat contohnya sebagai berkas WAV di komputer.

## Animasi 3D dengan Three.js

Pilihan **Animasi: 2D atau 3D** ada di tab Atur, di "Gaya gambar video" untuk video pendek dan di "Gaya Opuscar video panjang" untuk cerita buatan
sendiri. Bawaannya 2D, yaitu film Canvas seperti sebelumnya. Gaya Opuscar tetap dipilih di tempat yang sama; di 3D panduannya diterjemahkan ke
bahan, garis tepi, palet, dan cahaya.

- Mesinnya Three.js 0.170.0 dengan WebGL di WebView proses `:render`, di halaman yang sama terkurungnya dengan film 2D. `three.js` dibuat dari paket
  npm resmi oleh tugas Gradle `fetchThree` (SHA-256 dipatok; salinan di `unduhan/` dipakai lebih dulu).
- Claude atau ChatGPT hanya menulis adegannya. Tempat, langit, tokoh berpose, hewan, kamera, dan lebih dari 40 efek (hujan, salju, api, asap, ledakan,
  debu, daun, konfeti, kunang-kunang, petir, dan lain-lain) sudah ada di `core/src/reel/ruang.js`. Geraknya dihitung kartu grafis langsung dari
  detiknya, jadi beberapa juru gambar boleh membagi pekerjaan. Adegan yang lupa diberi efek mendapat udara yang cocok dengan kalimatnya.
- WebGL diperiksa sebelum token dipakai. WebView tanpa WebGL menghentikan videonya dengan pesan yang jelas.

Kartu video menampilkan **Token terpakai** di bawah gayanya: token langganan (Claude atau ChatGPT) dan token AI gratis (OpenRouter dan Gemini), termasuk
percobaan yang gagal. OpenCode dan Antigravity tidak melaporkan pemakaiannya, jadi tidak ikut dihitung; video lama juga tidak punya catatannya.

## Banyak tokoh, video 2D, dan logo

- Satu adegan bisa berisi sampai 12 tokoh yang mengobrol, memegang dan menggotong benda, menari, atau bertarung. Sutradara 3D yang
  menentukan jumlah dan interaksinya menurut naskah (`core/src/troupe.rs`, `media/Cast.kt`).
- Film ninja 2D adalah cadangan saat Claude tidak bisa dipakai, dan bisa dipilih per channel (`core/src/anime/`): 20 tempat luas berlapis, 16 lakon, 7 tokoh asli, dan kamera yang mengikuti pemain serta menyorot benda tepat saat diucapkan. Seluruhnya digambar Rust, tanpa mesin 3D.
- Tokohnya dibuat sendiri; karakter anime milik orang lain tidak dipakai. Karakter 3D unggahan hanya tampil di gaya 3D.
- Benda 3D yang menutupi hampir seluruh layar diganti benda bawaan sebelum dirender.
- Gaya 3D tetap bisa dipilih per channel. Kartun dari model 3D memakai panggung yang sama dengan warna rata dan garis tepi (`core/src/toon.rs`).
- Foto profil channel tampil bundar dari awal sampai akhir video. Di video pendek dan klip ia berpindah tempat tiap beberapa detik (`media/Overlay.kt`) supaya sulit
  dipotong atau ditutup pembajak, tanpa menutupi teks dan tombol aplikasi; bisa dimatikan. Di video panjang ia diam di kanan atas. Gambarnya bisa diganti di tab Atur.

## Batasan

- OpenRouter: 50 panggilan gratis per hari, atau 1.000 bila akunnya pernah membeli kredit $10. Satu video memakai 6-9.
- Pemeriksaan gambar memakai Gemini, jadi butuh kunci Google AI Studio. Tanpa itu benda dipilih dari namanya saja.
- Gudang model adalah layanan pihak lain dan bisa berhenti; bila tidak terjangkau, aplikasi memakai Claude dan properti bawaan.
- Claude Code memakai jatah langganan Claude; maksimal tiga benda 3D per video. Pengambilalihan saat jatah habis bisa dimatikan di Pengaturan.
- Isi tugas yang dikirim ke tingkat gratis Google AI Studio boleh dipakai Google untuk menyempurnakan produknya.
- Durasi terpanjang video pendek: YouTube dan TikTok 120 detik, Instagram 85, Facebook 80.
- Tren dipantau tiap 4 jam atau lebih jarang (`core/src/company/pulse.rs`), tanpa AI: Shorts tiga hari terakhir yang paling cepat ditonton di
  negara penonton lewat YouTube Data API, dan Google Trends. AI baru dipakai untuk menulis ide bila trennya berganti dan riset terakhir sudah
  berumur 12 jam (6 jam bila hemat token dimatikan), atau idenya habis. Arahan direktur utama kedaluwarsa setelah sehari.
- Akun contoh dari pemilik (paling banyak lima per channel, `core/src/rival.rs`): YouTube dibaca dari umpan RSS terbuka, akun bisnis Instagram lewat
  Business Discovery, sisanya dari halaman yang dibuka pemilik di dalam aplikasi (`assets/akun.js`). Hanya judul dan tayangannya yang dipelajari;
  videonya tidak diunduh atau disalin. AI dipakai sekali, lalu lagi hanya bila daftar teratasnya berubah.
- Ide yang dihapus pemilik, dan yang mirip, tidak diusulkan lagi.
- Jam FYP dihitung per hari dan jam dari jam unggah Shorts yang sedang naik dan hasil video channel sendiri; perkiraan AI hanya melengkapi selama
  datanya kurang. Skornya relatif terhadap seminggu itu, dan video yang nyaris tidak ditonton (di bawah 10 tayangan) tidak dihitung. Di luar YouTube, jam
  Shorts hanya pembanding. Tidak ada yang bisa menjamin masuk FYP, dan dasarnya ditulis di halaman Analitik.
- Analitik membandingkan tayangan menurut cara terbit (`core/src/reach.rs`). Bila video otomatis nyaris tidak ditonton, nyalakan **Terbitkan lewat
  aplikasi** di tab Atur: tim menyiapkan video dan caption, pemilik menekan terbit di aplikasi platformnya.
- Video YouTube, Instagram, dan Facebook yang dihapus pemilik dikenali dari API: dua kali tidak ditemukan berarti dihapus, lalu dibuatkan satu pengganti
  dengan topik lain (paling banyak tiga sehari). TikTok tidak memberi tahu, jadi di sana tekan **Sudah kuhapus** di kartu videonya.
- Catatan di papan tulis dikerjakan direktur begitu pemilik berhenti mengetik: jawabannya dan yang dilakukan tampil di bawah catatan.
- Menulis, menggambar, merender, dan mengunggah berjalan di jalurnya sendiri (`core/src/company/lanes.rs`), jadi yang sudah siap tidak menunggu yang lain.
  Film panjang punya jalur, meja AI, dan proses render (`:render2`) sendiri, jadi Short tetap jalan selagi filmnya dikerjakan. Bila memori ponsel sempit,
  keduanya bergiliran merender. Di tab Konten keduanya dipisah menjadi **Short** dan **Film panjang**.

## Menata tampilan sendiri

Tombol **Tata tampilan** ada di ujung bawah setiap halaman dan di tombol tambah. Menahan judul kartu juga membukanya.

- Geser titik-titik di kiri kartu untuk memindahkannya. Jatuhkan di nama tab untuk memindahkannya ke jendela lain di halaman yang sama, atau
  tahan sebentar di atas tab itu untuk memilih letaknya.
- Tarik garis kuning di bawah kartu untuk mengubah tingginya. Tombol **1/2** membuatnya setengah lebar; dua kartu setengah lebar yang berurutan
  tampil berdampingan.
- Kartu bisa disembunyikan dan ditampilkan lagi. **Urungkan** membatalkan satu langkah, **Susunan awal** mengembalikan bawaannya.
- Tiap halaman menyimpan susunannya sendiri di ponsel ini. Susunan satu channel bisa dipakai di semua channel.
- Kartu baru dari versi berikutnya muncul di tempat bawaannya tanpa mengubah susunan pemilik (`ui/Plan.kt`).
  Bawaannya video tayang begitu selesai sampai target harian (paling banyak 10); matikan **Langsung tayang begitu selesai** untuk menunggu jam ramai.
- Tim memeriksa jadwal tiap 15 menit lewat WorkManager, jadi jam tayang bisa meleset beberapa menit.
- Target 24 jam ke depan langsung dikerjakan, juga sebelum riset jam FYP selesai. Tanpa akun atau izin tayang, stok
  berhenti di target tiga hari. Video yang gagal diulang otomatis sampai tiga kali.
- Clipper memerlukan berkas video yang boleh kamu potong, bukan halaman YouTube atau TikTok.
- Shopee tidak punya API unggah video; video afiliasinya dibagikan lewat tombol Bagikan.
- Android 12 ke atas bisa menghentikan proses bengkel yang berat. Tahap yang terhenti diulang pada detak berikutnya.

## Kredensial tiap platform

| Platform | Yang dibutuhkan | Batasan dari platform |
|---|---|---|
| YouTube | OAuth Client "TVs and Limited Input devices", YouTube Data API v3 aktif | Proyek API yang belum diaudit bisa membuat video terkunci privat; aplikasi mencatatnya bila terjadi |
| TikTok | Login Kit (Desktop) + Content Posting API, redirect `http://127.0.0.1:3455/callback/`, scope `user.info.basic,user.info.stats,video.list,video.publish` | Pakai Sandbox dengan akunmu sebagai Target user. Alamat 127.0.0.1 diisi di Redirect URI milik Login Kit; Web/Desktop URL harus situs https. Sebelum lolos audit hanya bisa memposting privat, dari akun yang privat. Privasi "Draf" tidak memakai Direct Post: video dikirim ke kotak masuk TikTok (scope tambahan `video.upload`) atau dibagikan dari ponsel, lalu pemilik menerbitkannya sendiri |
| TikTok tanpa API | Login di jendela TikTok dalam aplikasi | Bukan jalur resmi. Halaman TikTok Studio diisi oleh `assets/tiktok.js` lewat layar maya. Post ditekan sendiri; draf tidak dipakai selama akunnya login. Halaman yang macet dicoba tiga kali. Login ulang dan verifikasi diselesaikan pemilik di jendelanya, lalu videonya terbit sendiri. Pemeriksaan konten TikTok ditunggu paling lama tiga menit sebelum Post. Hasil yang tidak pasti setelah Post ditekan tidak pernah diulang otomatis. Tidak ada angka performa. TikTok bisa membatasi akun yang diotomatiskan |
| Instagram | Akun profesional yang tertaut ke Halaman Facebook, user access token Meta | Selalu publik; tidak ada opsi privat |
| Facebook | Halaman (bukan profil), user access token Meta; tambahkan izin `business_management` bila Halamannya milik portofolio bisnis | Maksimal 30 Reels per 24 jam |
| Instagram dan Facebook tanpa API | Login di jendela dalam aplikasi | Bukan jalur resmi, sama seperti TikTok tanpa API: halamannya diisi `assets/instagram.js` atau `assets/facebook.js`. Baru diuji terhadap halaman tiruan. Label AI tidak bisa dipasang dari versi komputer Instagram. Meta bisa membatasi akun yang diotomatiskan |

## Mengembangkan

Butuh JDK 17+, Gradle 8.14, Android SDK 36, NDK 28.2.13676358, dan Rust dengan target `aarch64-linux-android`
dan `x86_64-linux-android`. Gradle memanggil cargo sendiri.

```
(cd core && cargo test)
gradle :app:testDebugUnitTest
gradle :app:assembleRelease
```

APK rilis ditandatangani dengan `kunci/studio3d.jks` menurut `kunci/kunci.properties` (`berkas`, `sandi`, `alias`). Folder itu diabaikan Git
dan disimpan pemilik sendiri. Tanpa folder itu dipakai kunci debug komputer, yang hasilnya tidak bisa menimpa aplikasi yang sudah terpasang.

- `core/` inti Rust (`libstudio.so`): state, jadwal, tahap produksi, klien API, audio, transkrip, bengkel, gerak
  karyawan di kantor, pengubah USDZ (`usdz.rs`), tulang (`grow.rs`), dan gerak karakter (`rig.rs`). Hasil tiap tahap disimpan sehingga bisa dilanjutkan setelah terputus.
- `app/` Kotlin untuk tampilan dan untuk bagian yang hanya tersedia sebagai API Android: Keystore, WorkManager,
  gambar Filament, MediaCodec/Media3, dan Text-to-Speech. `core/Core.kt` satu-satunya jembatan ke Rust.
- `core/data/agency.json` dibuat dari repositori The Agency oleh `core/tools/agency.py`.
- Build debug punya `RenderTestActivity`:
  `adb shell am start -n id.studio3d.app/.RenderTestActivity`
- `node app/src/test/tiktok/uji.cjs` menguji pengisi halaman TikTok terhadap halaman tiruan, dan `node app/src/test/tiktok/meta.cjs` untuk Instagram dan
  Facebook.
- `cargo run --example reel -- <folder>` menyiapkan halaman film contoh untuk dibuka di peramban.
- `cargo run --example lembar` dan `--example film` menggambar contoh film 2D di komputer. `RUANG=1` pada `--example reel` menulis contoh film 3D.
- `Peraga` (build debug) memotret semua tempat 3D atau kantornya tanpa menunggu Android selesai menyala, cocok untuk emulator lambat.
  Taruh APK di `/data/local/tmp/r.apk` dan isi `lib/<abi>`-nya di `/data/local/tmp/lib`, lalu:
  `cd /data/local/tmp; LD_LIBRARY_PATH=lib CLASSPATH=r.apk app_process -Djava.library.path=/data/local/tmp/lib / id.studio3d.app.Peraga /data/local/tmp/r.apk /data/local/tmp/peraga 0 9 11`
  (nomor tempat 0 sampai 16, atau `kantor`; hasilnya PNG di folder kedua).

`unduhan/` (diabaikan Git) boleh berisi salinan paket PRoot dari Termux; bila ada, dipakai sebelum mengunduh. Sidiknya tetap diperiksa.

## Komponen sumber terbuka

| Komponen | Sumber | Lisensi |
|---|---|---|
| Maskot RobotExpressive oleh Tomás Laulhé, modifikasi Don McCurdy | github.com/mrdoob/three.js | CC0 1.0 |
| Filament dan gltfio | github.com/google/filament | Apache 2.0 |
| Three.js 0.170.0, mesin film 3D | github.com/mrdoob/three.js | MIT; pemberitahuannya ada di dalam `three.js` |
| The Agency | github.com/msitarzewski/agency-agents | MIT, salinan di `core/data/agency-LICENSE` |
| Panduan pemodelan 3D, disusun ulang dari lima repositori skill Claude | daftar di `core/data/panduan3d-LICENSE` | MIT |
| openusd, pembaca USDZ | github.com/mxpv/openusd | MIT; `core_schemas.rs`-nya Tomorrow Open Source Technology License 1.0; salinan di `core/data/openusd-LICENSE` |
| Model 3dassets.dev | 3dassets.dev | CC0 |
| Model asset-gate (Google Poly, Kenney, dan lain-lain) | assets.codepawl.com | CC0 atau CC BY; pembuatnya disebut di caption |
| Noto Emoji, Fluent Emoji, Flat Color Icons | api.iconify.design | Apache-2.0 dan MIT; diunduh saat dipakai |
| Panduan gaya Lemo-Opuscar | github.com/lemomo-ai/lemo-opuscar | CC BY-NC 4.0 dengan izin tambahan untuk membuat film sendiri, termasuk komersial; diunduh saat dipakai, tidak dibagikan ulang |
| Gambar contoh gaya | Lemo-Opuscar oleh Lemomo (LemoLab), github.com/lemomo-ai/lemo-opuscar | CC BY 4.0; diunduh saat galerinya dibuka |
| Twemoji, Emoji One, Streamline Emojis | api.iconify.design | CC BY 4.0; diunduh saat dipakai, disebut di caption |
| Lagu oleh Kevin MacLeod | incompetech.com | CC BY 4.0; diunduh saat dipakai, disebut di caption |
| nanomp3, pembaca MP3 | crates.io/crates/nanomp3 | MIT / Apache-2.0 |
| resvg, tiny-skia | github.com/linebender/resvg | Apache-2.0 / MIT, BSD-3-Clause |
| Asia 3D Assets | github.com/PandhuWibowo/asia-3d-assets | CC-BY 4.0; diunduh saat dipakai, pembuatnya disebut di caption |
| Daftar nama CC0-Public-Domain-Models | github.com/Papyszoo/CC0-Public-Domain-Models | CC0 1.0; modelnya diunduh saat dipakai |
| PRoot, di dalam APK | github.com/termux/proot | GPL-2.0 |

Diunduh ke ponsel hanya bila bengkel dipasang: Ubuntu Base dan Blender (GPL) dari arsip Ubuntu, SolidCraft,
Claude Code, Codex (Apache-2.0), OpenCode (MIT), dan Antigravity dari sumber resminya masing-masing, dengan ketentuan masing-masing.

Maskot dan PRoot diunduh saat build dari versi yang dipatok dan diperiksa SHA-256-nya.
