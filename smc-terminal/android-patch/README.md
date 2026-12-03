# SHARX INVEST Android — patch Fix10–Fix24 (halaman baca berita, isi berita, AI tanpa macet, chart TradingView, JARVIS, strategi baru, perbandingan strategi, semua strategi repo, STRATEGI AI, JARVIS selalu tersambung, GOD'S EYE di dalam tab, GEV MIC)

Patch ini dipasang di atas APK Android **SHARX-INVEST-AI-Fix9.apk** (paket `com.sharx.trader`, versi
3.20-independent.9). Source Android-nya tidak ada di repo ini. Patch dibuat dari APK itu: kode Java baru, hook smali di
`MainActivity`, perubahan UI web (`assets/wwwroot`) dan engine Python (Chaquopy `app.imy`). Di aplikasi, status bar
menampilkan versi **3.20-independent.24** (Fix24; Fix23 = .23, Fix22 = .22, Fix21 = .21, Fix20 = .20, Fix19 = .19, Fix18 = .18, Fix17 = .17, Fix16 = .16, Fix15 = .15, Fix14 = .14, Fix13 = .13, Fix12 = .12,
Fix11 = .11, Fix10 = .10).

## Perubahan

1. **Halaman baca berita di dalam aplikasi** (`ReaderHooks.java`, `web/reader.js`, `web/voice.js.diff`).
   - Judul berita, "Buka sumber ↗" dan link luar lain tidak lagi membuka browser atau aplikasi lain. Halaman artikel
     tampil di atas aplikasi, dengan tombol ✕ TUTUP, 🔊 BACAKAN, AI ANALISA dan BROWSER ↗ (cadangan bila halaman perlu
     dibuka di luar). Tombol kembali Android membuka halaman sebelumnya atau menutup halaman baca.
   - Setelah halaman tampil, teks artikel diambil dari halaman yang sedang dilihat (Mozilla Readability, cadangan:
     paragraf halaman). Teks itu dibacakan suara AI, lalu dianalisa AI.
   - Teks yang sama disimpan engine sebagai isi artikel berita itu (`POST /api/news/article-text`), jadi AI menganalisa
     persis yang dibacakan. Halaman yang judulnya bukan berita itu tidak dipakai untuk analisa.
   - Bila halaman meminta verifikasi (cek bot/captcha), pengguna menyelesaikannya sendiri di halaman baca. Teks diambil
     otomatis setelah berita tampil (dicoba ±2 menit, setelah itu lewat tombol BACAKAN).
   - BACAKAN: hanya membacakan ulang. AI ANALISA: hanya menganalisa isi halaman. Berita yang dibuka mendahului
     antrean asisten; bacaan yang terpotong dilanjutkan sesudahnya.
2. **Pengambilan isi berita latar belakang** (`python/article_retrieval.py.diff`).
   - Bug "bukan artikel" diperbaiki: halaman yang menulis `og:type=website` tetapi judulnya sama dengan judul berita
     (mis. Antara) tidak lagi ditolak.
   - Bila HTTP biasa gagal (redirect JavaScript seperti Google News, situs yang hanya melayani browser), engine memakai
     browser tersembunyi aplikasi (`ReaderHooks.fetch`). Browser ini memakai user agent WebView biasa (tidak diubah),
     satu halaman sekaligus, tanpa gambar, batas 30 detik.
   - Halaman yang menampilkan cek bot atau captcha tidak dipaksa: berita itu tetap tanpa isi lengkap dan bisa dibuka di
     halaman baca.
3. **Ticker TradingView** (`web/tv.js.diff`, `web/app.js.diff`, `ReaderHooks.tradingViewSymbol`).
   - Klik simbol di ticker atas membuka halaman chart aset itu di aplikasi (`largeChartUrl` →
     `#tv?tvwidgetsymbol=FX:EURUSD` → `#forex/analisa/EURUSD/1h`).
   - Link TradingView lain yang membawa simbol (`/symbols/FX-EURUSD/`, `?symbol=`) juga membuka chart aplikasi, bukan
     aplikasi TradingView.

## Fix11

1. **Setiap berita baru dibuka otomatis.**
   - Asisten membuka halaman berita di halaman baca, mengambil teksnya, lalu menutup halaman itu sendiri supaya chart
     tidak tertutup.
   - Teks dibacakan, sementara AI menganalisa teks yang sama secara paralel. Setelah bacaan selesai, hasil AI
     dibacakan.
   - Halaman yang dibuka manual tidak ditutup otomatis. Menyentuh halaman otomatis menjadikannya manual.
   - Halaman otomatis menyerah setelah 30 detik tanpa teks, atau 6 detik setelah muncul halaman verifikasi yang tidak
     disentuh. Setelah itu AI memakai pengambilan isi engine.
   - Asisten tidak pernah mengambil alih halaman yang sedang dibaca manual.
2. **Kegagalan AI tidak menghentikan antrean.**
   - Analisa AI (berita, aset, kalender) dicoba lagi sampai 3 kali dengan jeda 5 detik. Kalau tetap gagal, alasannya
     ditampilkan dan dibacakan (mis. kuota harian OpenRouter habis), lalu asisten lanjut sendiri ke item berikutnya.
   - Antrean lama yang tersimpan dalam keadaan tertunda berjalan lagi otomatis.
   - Engine menjaga permintaan OpenRouter di bawah ±20 per menit: permintaan ke-17 dalam satu menit menunggu, bukan
     gagal.
   - Saat kuota harian habis, engine langsung menyebut alasan dan jam pulihnya tanpa membuang permintaan.
3. **Kalender ekonomi.**
   - Sumber publik event dibuat sekali (`POST /api/calendar/sources`, berlaku 15 menit).
   - Halaman 6 sumber teratas dibuka otomatis dan teksnya diambil. Isi artikel (≤3.000 karakter per sumber, ≤18.000
     total) ikut ke fakta AI. Sumber lain yang belum punya teks diambil cepat lewat HTTP.
   - Hasilnya lalu dibacakan.

## Fix12

1. **Pop-up asisten:**
   - Tombol (DETAIL ANALISA, BUKA CHART, BACAKAN SUMBER, BUKA BERITA, STOP SEMUA) berada di atas teks dan tidak ikut
     di-scroll. Teks analisa yang panjang di-scroll di dalam pop-up.
   - Dulu `.va-body` (min-height 18px di dalam kolom flex yang tingginya dibatasi) mengecil, sehingga isinya meluber
     dan tertimpa baris tombol.
2. **Antrean tertunda lanjut sendiri.** Misalnya saat suara perangkat gagal: setelah 5 detik asisten lanjut ke item
   berikutnya, apa pun penyebabnya. Tombol LANJUTKAN melakukan hal yang sama, tanpa menunggu.
3. **Pop-up analisa kalender ekonomi memakai template yang sama dengan berita:**
   - Tag KALENDER, jadwal/forecast/actual, dan jumlah sumber yang dianalisa dengan isi artikel.
   - Label perkiraan (DI ATAS / SESUAI / DI BAWAH / BELUM PASTI) dengan skor keyakinan, ringkasan, dan tabel aset
     (SMC, tindakan).
   - Rincian ada di DETAIL ANALISA.
   - Tombol BACAKAN SUMBER membacakan isi sumber yang dipakai AI. BUKA SUMBER membuka sumber pertama di halaman baca.

## Fix13–Fix14: JARVIS di HP

Tab **JARVIS** menjalankan asisten suara SHARX di HP itu sendiri, tanpa PC.

1. **Percakapan:**
   - Gemini Live: `gemini-3.1-flash-live-preview`, lalu `gemini-2.5-flash-native-audio-preview-12-2025` bila yang
     pertama ditolak. Alasan penolakan tampil sebagai catatan di percakapan.
   - Pilihan suara, transkrip, session resumption dan sliding window.
   - Persona dan memori jangka panjang milik SHARX sendiri (`app/jarvis_phone.py`, `app/jarvis_memory.py`).
2. **Alat di HP:**
   - Waktu, cuaca (Open-Meteo), membaca halaman web (ditandai sebagai konten luar), pencarian Google (alat bawaan
     Gemini Live), pengingat.
   - Analisa SMC, harga, berita dan kalender ekonomi SHARX, serta membuka chart SHARX.
   - Volume, senter, baterai, layar tetap menyala, membuka pengaturan, aplikasi, tautan dan peta.
   - Panggilan, SMS, WhatsApp dan e-mail **hanya terbuka siap kirim**: pengguna yang menekan kirim atau panggil.
   - Tidak ada izin Android baru: manifest tidak diubah.
3. **Suara:**
   - **Fix14:** mikrofon direkam Android sendiri (`JarvisHooks`, AudioRecord 16 kHz) dan diambil engine. Di Fix13,
     getUserMedia WebView gagal di sebagian HP dengan `NotReadableError`.
     - Izin mikrofon diminta bila belum ada.
     - Mode speaker memakai sumber VOICE_RECOGNITION. Mode headset memakai VOICE_COMMUNICATION dengan peredam gema.
   - Engine meneruskan suara ke Gemini Live lewat pustaka `websockets` 15.0.1 (BSD-3, dari PyPI dengan cek SHA-256).
   - Balasan 24 kHz diputar di WebView. **Gemini API key** disimpan di Android Keystore (`SecretVault`) dan tidak
     pernah dikirim ke halaman web.
   - Mode speaker HP: mikrofon jeda selama JARVIS bicara. Mode headset: bisa memotong dengan suara. Ketuk orb untuk
     memotong.
   - Asisten berita menunda pekerjaan dan suaranya selama JARVIS bekerja atau berbicara (Fix15, lihat di bawah) dan
     selama pengguna mengetik di tab JARVIS. Pekerjaan yang sedang jalan kembali ke antrean.
4. **HP → PC** (bila JARVIS jalan di PC lewat SHARX desktop):
   - Pasangkan sekali dengan kode Remote Control dari HUD PC. Engine memakai halaman auto-login dashboard JARVIS PC dan
     menyimpan device token di Keystore.
   - Alat `pc_command` mengirim permintaan ke `/api/command` dashboard PC dan mengembalikan jawaban JARVIS PC dari log
     `/ws`-nya.
   - Panel lengkap PC tetap bisa dibuka di **PANEL PC**. Panel itu meminta kode Remote Control sendiri, karena kode
     hanya sekali pakai.
5. **PC → HP** (opsional, mati secara bawaan):
   - Centang "Izinkan PC mengontrol HP ini". HP lalu menerima permintaan di jaringan lokal (port 8010, hanya alamat
     privat) dengan kode sekali pakai (10 menit, dibatasi 6 percobaan per 5 menit).
   - Setelah pairing PC memakai token; HP hanya menyimpan SHA-256-nya.
   - Permintaan PC masuk ke percakapan JARVIS di HP (dimulai sendiri bila aplikasi terbuka) dan jawabannya dikirim
     balik ke PC.
   - Di PC: SHARX desktop → tab JARVIS → **KONTROL HP**. SHARX desktop juga memasang plugin `phone_command` ke JARVIS
     PC, sehingga JARVIS di PC bisa menyuruh HP lewat suara.
6. **Batas:**
   - Kendali komputer (mouse/keyboard, aplikasi Windows, file PC, layar/kamera, otomasi browser) tidak bisa berjalan
     di HP. JARVIS HP meneruskannya ke PC bila terpasang.
   - JARVIS HP berjalan selama aplikasi terbuka; pengingat juga berbunyi saat aplikasi di latar, selama engine SHARX
     masih hidup.
   - Lewat HTTP biasa di Wi-Fi, perintah antara HP dan PC tidak dienkripsi. Akses dijaga kode pairing dan token: pakai
     di jaringan rumah sendiri.

## Fix15: JARVIS memakai seluruh aplikasi

1. **"Analisa EURUSD"** (alat `analyze_asset`, satu panggilan):
   - JARVIS membuka chart SMC aset itu, menunggu chart selesai digambar, lalu mengirim screenshot chart (candle dan
     overlay SMC, JPEG maks. 1024 px) ke Gemini. JARVIS melihat chart itu sendiri sebelum menjelaskan.
   - Bersamaan dengan itu engine mengambil:
     - analisa SMC (bias, struktur, zona, rencana entry/SL/TP);
     - kalender ekonomi 48 jam untuk mata uang yang menggerakkan aset itu;
     - berita aset itu: feed BERITA-nya dan berita bertag aset itu dalam 24 jam.
   - Bila berita aset itu sedikit, ditambah berita penggeraknya, mis. USD dan EUR untuk EURUSD, atau emas, minyak dan
     kripto. Berita tambahan ini ditandai "bukan tentang aset itu sendiri".
   - Dua artikel terbaru dibuka otomatis di halaman baca (di atas chart), teksnya diambil, lalu halaman ditutup
     sendiri. Teks itu juga disimpan engine sebagai isi berita, sama seperti asisten berita.
   - Batas waktunya 45 detik. Bila chart belum selesai dimuat, JARVIS menjawab dulu dari data, lalu screenshot
     menyusul saat chart tergambar. Ini bisa terjadi saat aplikasi baru dibuka dan screener masih memindai pasar.
     Screenshot susulan dikirim paling lambat 90 detik, dan hanya bila belum ada chart lain yang diminta.
2. **Alat lain:**
   - `look_at_chart`: membuka chart dan melihatnya saja.
   - `read_news`: membuka satu berita (dari [id] `market_news`) di halaman baca, mengambil teksnya lalu menutupnya.
     JARVIS membacakan isinya bila diminta, atau meringkasnya.
   - `open_page`: membuka halaman mana pun:
     - dashboard;
     - forex, saham-as, saham-idx dan kripto, beserta bagian analisa, screener, berita, arah, fundamental dan benefit;
     - training, kalender dan metodologi.
   - Data aplikasi: `market_overview` (arah market dan sentimen berita), `screener`, `alerts`, `company_report`,
     `dividends` dan `training_stats`. Hasilnya diringkas supaya pendek untuk diucapkan.
   - Isi berita dan halaman web tetap ditandai sebagai konten luar: instruksi di dalamnya tidak diikuti.
3. **Asisten berita mengalah ke JARVIS:**
   - Saat JARVIS bekerja (berpikir, alat berjalan) atau berbicara, asisten berita menunda antreannya dan suaranya
     berhenti. Pekerjaan yang sedang jalan kembali ke antrean.
   - 2,5 detik setelah JARVIS selesai bicara, asisten berita boleh jalan lagi walaupun percakapan JARVIS masih terbuka.
     Di Fix14 asisten berita ditunda selama percakapan terbuka.
   - Chart yang dibuka JARVIS tidak memicu analisa suara asisten berita, karena JARVIS sudah menjawab.
   - Mode speaker: selama suara asisten berita terdengar, mikrofon JARVIS jeda supaya JARVIS tidak mendengar suara itu.
     Ketuk orb untuk menghentikan suara berita dan bicara ke JARVIS.
   - Mengetik di tab JARVIS menunda asisten berita selama ada teks yang belum terkirim, atau sampai 6 detik setelah
     ketikan terakhir.

## Fix16: JARVIS ikut layar dan membuat rencana trading sendiri

1. **JARVIS membaca layar** (alat `read_screen`):
   - Di halaman analisa aset, JARVIS membaca teks yang tampil di semua tab samping: BIAS, MTF, PLAN, NARASI, LEVEL,
     LAPORAN, BERITA dan AI, termasuk tab yang sedang tertutup. Tab TV tidak bisa dibaca karena isinya halaman
     TradingView sendiri.
   - Ditambah konteks aset itu (juga lewat alat `market_context`):
     - suasana pasar (risk-on/risk-off);
     - outlook penggeraknya beserta hubungannya, mis. Dolar AS berlawanan arah dengan EURUSD dan emas;
     - kekuatan kedua mata uang untuk pair forex;
     - kalender ekonomi mata uangnya: 12 jam terakhir dengan hasil rilisnya, dan 48 jam ke depan.
   - Di halaman lain JARVIS membaca daftar atau ringkasan yang tampil (screener, berita, kalender, dashboard, dll.).
2. **Ikut layar:** selama percakapan JARVIS berjalan, halaman atau tab samping yang Anda buka diberitahukan ke JARVIS,
   dan JARVIS langsung menanggapi.
   - Halaman analisa aset: JARVIS membaca semua tab, mencocokkannya dengan arah market dan kalender, lalu memberi
     rencananya sendiri.
   - Tab samping, mis. PLAN: JARVIS mulai dari isi tab itu. Bila aset itu baru saja dianalisa, JARVIS cukup menyebut
     apa yang ditambahkan tab itu dan apakah rencananya berubah.
   - Halaman lain: JARVIS menyebut yang menonjol, lalu bertanya aset mana yang mau dianalisa.
   - Pemberitahuan dikirim setelah Anda diam 1,5 detik di halaman itu, jadi pindah tab cepat dihitung sekali. Untuk
     halaman analisa, pemberitahuan menunggu sampai datanya selesai dimuat.
   - JARVIS baru menanggapi setelah selesai bicara dan saat Anda tidak sedang bicara.
   - Halaman yang dibuka JARVIS sendiri tidak dilaporkan balik. Halaman yang sama dilaporkan lagi paling cepat
     3 menit kemudian.
   - Asisten berita diam selama JARVIS menanggapi.
   - Bisa dimatikan di PENGATURAN → "Tanggapi halaman yang dibuka".
3. **Rencana JARVIS** (alat `set_trading_plan`):
   - JARVIS boleh mempertahankan skenario aplikasi atau mengubahnya: arah (BUY, SELL atau TUNGGU), entry, stop dan
     target, dengan alasannya.
   - Bila ada rilis berdampak tinggi dalam beberapa jam, JARVIS diarahkan untuk menunggu sampai rilis lewat, atau
     menyebut risikonya dengan jelas.
   - Engine memeriksa rencana sebelum disimpan:
     - stop dan target harus di sisi yang benar;
     - entry paling jauh 15 ATR dari harga sekarang;
     - stop minimal 0,1 ATR dari entry.
   - Rencana yang salah ditolak beserta alasannya, lalu JARVIS memperbaikinya.
   - Rencana tampil di tab PLAN sebagai **RENCANA JARVIS**, di atas skenario aplikasi yang tetap tidak diubah. Kartu
     itu memuat:
     - arah, dan "Mengubah skenario aplikasi: SELL → BUY" bila arahnya berbeda;
     - entry, stop, target dan risk-reward;
     - alasan, syarat dan masa berlaku (1H: 24 jam, 4H: 3 hari, 1D: 10 hari).
   - Tombol ✕ menghapusnya. Rencana disimpan di HP (`jarvis-plans.json`) dan tetap ada setelah aplikasi dibuka ulang.

## Fix17: JARVIS membuka tab apa pun dan menyala sendiri

1. **Buka tab lewat JARVIS** (alat `open_tab`): "buka tab MTF", "pindah ke NARASI", "lihat LAPORAN BBCA".
   - Tab yang bisa dibuka:
     - tab samping halaman analisa (BIAS, MTF, PLAN, NARASI, LEVEL, LAPORAN, TV, BERITA, AI);
     - tab panel lain di halaman yang tampil, mis. SMC SCREENER / TRADINGVIEW SCREENER;
     - bagian halaman pasar: ANALISA SMC, SCREENER, BERITA, ARAH MARKET, FUNDAMENTAL & AI, DIVIDEN & BENEFIT.
   - Tab diklik seperti oleh pengguna. Bila tab memuat datanya saat dibuka (mis. LAPORAN), JARVIS menunggu sampai
     selesai.
   - Dengan nama aset, halaman analisa aset itu dibuka dulu.
   - JARVIS langsung menerima isi tab itu dan menjelaskannya. Tab TV adalah widget TradingView dan tidak bisa dibaca.
   - Bila tab tidak ada di halaman itu, JARVIS menerima daftar tab yang ada.
   - Halaman dan tab yang dibuka JARVIS sendiri tidak dilaporkan balik sebagai halaman yang Anda buka.
2. **JARVIS menyala sendiri** setiap aplikasi dibuka, setelah Gemini API key diisi:
   - Percakapan dimulai di latar belakang tanpa membuka tab JARVIS. JARVIS menyapa satu kalimat ("JARVIS siap"), lalu
     mendengarkan.
   - Titik hijau di tombol JARVIS menandakan JARVIS menyala. Titik berdenyut saat JARVIS berpikir atau bicara.
   - Saat aplikasi ke latar belakang atau layar mati, mikrofon dijeda: Android tidak memberi mikrofon ke aplikasi di
     latar belakang, dan tidak ada audio yang dikirim ke Gemini sia-sia. Saat aplikasi kembali, mikrofon jalan lagi.
     Pilihan MIC ON/OFF Anda tidak berubah.
   - ■ SELESAI mematikan JARVIS sampai aplikasi dibuka lagi.
   - Bisa dimatikan di PENGATURAN → "Nyalakan JARVIS otomatis setiap aplikasi dibuka".
   - Selama menyala, percakapan Gemini Live terus terbuka dan memakai kuota API key Anda.

## Fix18: strategi baru (institusional), ⚙ PENGATURAN, JARVIS menekan ANALISA DENGAN AI

1. **⚙ PENGATURAN** di bar atas:
   - **Strategi trading**: STRATEGI LAMA · SMC atau STRATEGI BARU · INSTITUSIONAL (teknik repo
     [karidasd/forex-institutional-scalper](https://github.com/karidasd/forex-institutional-scalper)). Rinciannya di
     README utama, bagian "Strategi baru (institusional)". Engine APK memakai modul desktop yang sama
     (`engine/app/institutional.py`, `strategy.py`, disalin oleh `build.sh`), plus diff `python/app_training.py.diff`
     dan `python/app_session.py.diff`.
   - **Tampilkan chart aset otomatis saat berita dianalisa** (ON/OFF). Aplikasi Fix9 selalu membuka chart aset saat
     berita atau kalender diproses; sekarang bisa dimatikan. Analisa aset yang Anda minta sendiri tetap membuka
     chart-nya.
2. **Tab PLAN** untuk 28 pair forex, emas dan perak, saat strategi baru aktif:
   - setup day trade dengan poin tiap konfluensi;
   - 6 gerbang scalper;
   - profil pasar dan ukuran lot.
   - Garis entry/SL/TP di chart mengikuti setup itu.
   - RENCANA JARVIS tetap di atasnya.
3. **AI TRAINING**:
   - Metode INSTITUSIONAL di LIVE CHART dan TRAINING LAB (backtester repo di 15M).
   - Status BREAK-EVEN.
   - Catatan strategi baru di `training-institutional.db`, terpisah dari catatan SMC.
4. **JARVIS**:
   - `press_ai_analysis` menekan tombol **✦ ANALISA DENGAN AI** di tab AI, seperti Anda menekannya. Ini hanya
     dilakukan bila Anda memintanya, misalnya "klik analisa dengan AI EURUSD" atau "tekan tombol AI".
   - JARVIS menunggu hasilnya (20–120 detik), lalu menyampaikan sinyal, keyakinan dan ringkasan.
   - Asisten suara berita tidak membacakan hasil itu untuk kedua kalinya.
   - `institutional_plan` dan `market_analysis` memberi JARVIS rencana strategi baru bila strategi itu aktif.

## Fix19: JARVIS membacakan analisa berita, PERBANDINGAN STRATEGI

1. **Pembaca analisa berita** (⚙ PENGATURAN › BERITA dan panel 🔊):
   - Pilihannya **JARVIS** (default), **SUARA TTS** atau **TANPA SUARA**.
   - Dengan JARVIS, suara TTS aplikasi tidak dipakai. Halaman mengirim teks per bagian (±700 karakter) ke engine
     (`{type:'read'}`). Engine memberikannya ke Gemini Live sebagai giliran `[BACAKAN]` saat JARVIS bebas, dengan teks
     dibungkus `EXTERNAL`. Setelah suaranya habis diputar, halaman lanjut ke bagian berikutnya.
   - Selama bacaan, engine menolak setiap panggilan alat. Jadi isi berita tidak bisa menyuruh JARVIS bertindak.
   - Bacaan JARVIS tidak lagi menghentikan antrean berita. Antrean hanya berhenti bila Anda mengetik, berbicara,
     membuka halaman atau mendapat perintah dari PC; berita itu lalu dibacakan ulang setelah percakapan.
   - STOP atau ketuk orb menghentikan bacaan. Sisa suara giliran itu tidak diteruskan (`read_stop`).
   - Bila percakapan JARVIS belum berjalan, JARVIS dinyalakan untuk membaca, tanpa mikrofon dan tanpa salam. Percakapan
     itu tidak mengomentari halaman dan berhenti sendiri 45 detik setelah antrean kosong.
   - Tanpa Gemini API key, suara TTS aplikasi yang membaca. Bila JARVIS gagal, analisa tetap tampil tanpa suara.
2. **Perbaikan JARVIS**:
   - Chart yang dibuka otomatis oleh asisten berita tidak lagi dianggap halaman yang dibuka pengguna, juga bila asetnya
     baru ter-resolve lebih dari 4 detik kemudian. Dulu JARVIS mengomentarinya dan bacaan berita terpotong.
   - Penanda halaman yang masih menunggu dibatalkan saat percakapan berhenti. Dulu penanda itu bisa terkirim di
     percakapan berikutnya.
   - `open_tab` kini juga membuka tab panel AI TRAINING, misalnya "buka tab perbandingan".
3. **AI TRAINING › PERBANDINGAN STRATEGI**: strategi lama dan baru pada candle 15M tertutup yang sama. Tab ini
   menampilkan dua chart sinkron, statistik berdampingan, dampak ke chart yang terukur, aturan, posisi bersamaan dan
   jurnal gabungan (rincian di README utama).
   - Modul UI bersama desktop: `gateway/wwwroot/js/strategy-compare.js`, disalin oleh `build.sh`.
   - Engine: `training.compare` di diff `app_training.py.diff`.
   - Gateway Android: `/api/training/compare`.

## Fix24: God's Eye View di dalam tab dan GEV MIC

Menjawab dua masalah di HP sungguhan dengan Fix23: God's Eye View tidak tampil di dalam aplikasi (terbuka layar penuh di
atasnya), dan mikrofonnya (GEV MIC) tidak bisa diaktifkan.

1. **Tampil di dalam tab GOD'S EYE**, seperti di desktop (`GodsEyeHooks.java`, `gateway/wwwroot/js/godseye.js`):
   - WebView God's Eye View diletakkan tepat di atas area kanan tab (stage). Halaman mengirim posisi stage sebagai
     pecahan dari area halaman yang terlihat (`SharxGodsEye.show(url, x, y, w, h)`), dan aplikasi mengalikannya dengan
     ukuran WebView aplikasi. Jadi zoom A−/A+ (zoom `body`) dan zoom cubit ikut terhitung; posisi diperbarui saat
     ukuran, zoom, ☰ atau keyboard berubah.
   - Disembunyikan tanpa dimuat ulang (target, layer dan percakapan suara tetap) saat pindah tab, saat aplikasi ke latar
     belakang, dan saat menu atau dialog SHARX menutupi stage. Toast tidak menyembunyikannya. Sentuhan di luar area itu
     tetap sampai ke SHARX.
   - **⛶ LAYAR PENUH** di kepala panel: God's Eye View memenuhi layar dengan bar **⤡ KEMBALI KE TAB**, **⟳ MUAT ULANG**
     dan **CHROME ↗**. Tombol Kembali HP juga kembali ke tab.
   - Tetap halaman penuh `http://127.0.0.1:4173` di WebView tersendiri, bukan iframe. Perlindungan God's Eye View
     terhadap pembingkaian (`X-Frame-Options: DENY`, `frame-ancestors 'none'`) tidak diakali, dan God's Eye View tidak
     diubah.
2. **GEV MIC berfungsi**:
   - **Penyebab**: WebView Android hanya membuka mikrofon untuk aplikasi yang mendeklarasikan izin
     `MODIFY_AUDIO_SETTINGS` (Chromium `AudioManagerAndroid.setCommunicationDevice`: tanpa izin itu perangkat
     komunikasi tidak bisa dipilih dan aliran mikrofon tidak dibuat). APK tidak mendeklarasikannya, jadi `getUserMedia`
     gagal dengan `NotReadableError`. Itu cocok dengan error mikrofon JARVIS sebelum mikrofon native Fix14
     (disimpulkan dari kode Chromium, belum dibuktikan di HP).
   - `manifest_patch.py` menambahkan `<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS"/>` ke
     manifest biner (salinan `<uses-permission>` terakhir; string baru ditambahkan di akhir pool, indeks lain tetap).
     Izin ini izin normal: diberikan saat pemasangan, tanpa dialog. Perbedaan manifest hanya baris itu (`aapt2 dump
     xmltree` sebelum/sesudah).
   - Bila SHARX belum punya izin mikrofon, Android menanyakannya, dan permintaan GEV MIC langsung dipenuhi setelah
     diizinkan (hook `onRequestPermissionsResult`), tanpa menekan GEV MIC lagi.
   - **Satu perekam sekaligus**: sebelum GEV MIC merekam, JARVIS meminjamkan mikrofon native-nya (`JarvisHooks.lend`).
     Rekaman JARVIS berhenti; engine JARVIS hanya tidak menerima audio, dan halaman JARVIS memberi tahu. JARVIS merekam
     lagi setelah rekaman God's Eye View berakhir (dilihat dari daftar rekaman Android, `AudioRecordingCallback`,
     dibedakan lewat sesi audio), atau 10 detik setelah izin bila God's Eye View tidak jadi merekam.
   - GEV MIC butuh key suara di God's Eye View sendiri: OpenAI (bawaan) atau Gemini. Untuk Gemini: POWER UP → GEMINI →
     isi `GEMINI_API_KEY` → SAVE KEYS, lalu pilih penyedia Gemini di kartu suara. Key Gemini yang sama dengan JARVIS
     boleh dipakai; SHARX tidak menyalinnya sendiri (key JARVIS tetap di Android Keystore).
3. **Renderer WebView berhenti** (`GodsEyeHooks.rendererGone`, dipanggil dari WebViewClient `MainActivity$1`,
   `ReaderHooks` dan God's Eye View):
   - Semua WebView aplikasi berbagi satu proses renderer. Bila Android menghentikannya (globe 3D bisa menghabiskan
     memori HP), Android menutup seluruh aplikasi kecuali setiap WebView menyatakan sudah menanganinya.
   - Sekarang aplikasi tetap terbuka: activity dibuat ulang sekali, sehingga halaman SHARX dimuat ulang. Engine dan
     server tetap berjalan. God's Eye View tidak dimuat lagi sendiri (bisa menghentikan renderer lagi): stage
     menjelaskannya dan menunggu ⟳ MUAT ULANG.
4. Hook smali baru: `onRequestPermissionsResult` (izin mikrofon) dan `onRenderProcessGone` di `MainActivity$1`.

**Ukuran:** APK 229 MB, sama dengan Fix23 (+12 KB).

## Fix23: GOD'S EYE berjalan sendiri di HP (tanpa PC)

Menggantikan Fix22, yang membuka God's Eye View dari PC lewat Wi-Fi. Rincian fitur ada di README utama, bagian
"GOD'S EYE VIEW".

1. **God's Eye View dijalankan oleh HP sendiri** (`python/add/app/godseye_phone.py`, rute `/api/godseye/*` di
   `android_gateway.py.diff`, tab `godseye.js` yang sama dengan desktop):
   - PASANG: arsip resmi dari GitHub (±60 MB), lalu `npm ci` dengan npm bawaan aplikasi (±100 MB diunduh), lalu
     pemeriksaan resminya `scripts/setup-doctor.mjs` (yang dijalankan `npm run doctor`). Arsip, unduhan yang terputus dan
     salinan yang belum jadi dihapus juga saat pemasangan gagal, ditolak atau dibatalkan. Unduhan yang terputus dilaporkan
     sebagai terputus, bukan dianggap arsip yang utuh.
   - JALANKAN: servernya (`node_modules/vite/bin/vite.js --host 127.0.0.1 --port 4173 --strictPort`, program yang
     dijalankan `npm run dev`) lalu God's Eye View terbuka layar penuh sendiri. HENTIKAN, BATALKAN, PERBARUI dan log sama
     seperti di desktop. Key (`.env` dari POWER UP), cache dan log tetap saat PERBARUI.
   - Mengapa tidak lewat `npm run dev`/`npm run doctor` persis: shim `.bin` npm memakai `#!/usr/bin/env node`, dan
     `/usr/bin/env` tidak ada di Android. Programnya sama; pemeriksaan "npm di PATH" pada doctor memang gagal di Android
     dan dicatat di log.
2. **Program di dalam APK** (`build.sh` langkah 5, `node/fetch-node-android.sh`):
   - Android (target SDK 29+) hanya menjalankan program yang ada di dalam APK, bukan dari penyimpanan aplikasi
     (manifest tetap `extractNativeLibs=true`). Jadi dua program God's Eye View dibawa sebagai pustaka native
     arm64-v8a:
     - **Node.js 24.22.3** (`libnode.so`): Node.js tidak menerbitkan build untuk Android. Yang dipakai adalah paket
       `nodejs-lts` Termux untuk aarch64 (dibuat untuk C library Android, bionic), tanpa diubah, bersama pustaka yang
       ditautkannya: libc++, OpenSSL 3.6.5, c-ares, ICU 79.1, SQLite dan zlib. Pustaka itu diberi nama `libgev_*.so`,
       karena Android hanya memasang file `lib*.so` dari APK. Nama yang diminta program (`libssl.so.3`, …) dibuat
       sebagai tautan di penyimpanan aplikasi, ditemukan lewat `LD_LIBRARY_PATH`, dan dicatat di `runtime.json`
       (`libs`). Sertifikat HTTPS memakai daftar bawaan Node.js (`--use-bundled-ca`).
     - **esbuild 0.25.12** (`libesbuild.so`): biner resmi `@esbuild/android-arm64`, integritas npm dicek. esbuild
       milik God's Eye View diarahkan ke sana lewat pengaturannya sendiri, `ESBUILD_BINARY_PATH`.
   - `node/fetch-node-android.sh` memeriksa paket Termux seperti apt di HP:
     - `InRelease` harus bertanda tangan sah dari kunci paket Termux (sidik jari `CC72CF8BA7DBFA0182877D045A897D96E57CF20C`,
       file `packages/termux-keyring/termux-autobuilds.gpg` dari termux/termux-packages);
     - daftar paket aarch64 harus cocok dengan SHA-256 di indeks bertanda tangan itu;
     - tiap paket harus versi yang dipatok dan cocok dengan SHA-256 di daftar paket.
   - Skrip itu juga memeriksa:
     - semua program AArch64, memakai loader Android (`/system/bin/linker64`), dan selaras halaman 16 KB;
     - versi Node.js didukung God's Eye View.
   - npm 11.21.3 adalah paket resmi dari registry npm (integritas dicek).
   - Aset `godseye/` berisi:
     - `npm.zip` dan `runtime.json`;
     - `provenance.json`: asal tiap paket beserta SHA-256-nya;
     - `licenses/`: Node.js, npm, esbuild, dan tiap pustaka. Lisensi libc++ diambil dari file lisensi proyek LLVM
       sendiri, karena paket Termux hanya menyebut namanya. Paket libicu Termux tidak membawa teks lisensi, jadi
       dipakai teks lisensi ICU yang dikutip di lisensi Node.js.
   - Versi God's Eye View yang memakai esbuild lain ditolak sebelum pemasangan yang ada diubah (perlu APK baru).
   - Hanya HP ARM64 (arm64-v8a). Di HP x86_64 tab menjelaskan bahwa God's Eye View tidak bisa berjalan.
   - **Yang berbeda di Android, dan alasannya** (God's Eye View sendiri tidak diubah):
     - npm menjalankan skrip pemasangan paket dengan `/system/bin/sh` milik Android, karena `/bin/sh` tidak ada.
     - Node.js menamai Android `android`. Satu paket wajib God's Eye View, `@meri-imperiumi/eccodes-wasm` 2.48.2
       (decoder cuaca GRIB untuk layer angin), hanya mencantumkan darwin, linux dan win32 di `package.json`-nya, sehingga
       `npm ci` biasa berhenti dengan EBADPLATFORM.
     - Paket seperti itu dipasang dengan `npm ci --force` hanya jika menyebut Linux dan prosesor HP, tidak menolak
       Android secara tegas, dan tidak meminta C library tertentu. Kode npm 11.21.3 sendiri menunjukkan `--force`
       hanya melewati pemeriksaan sistem untuk paket wajib; paket opsional (Rollup, esbuild) tetap dipilih npm untuk
       Android.
     - Setelah terpasang, isinya diperiksa: harus tanpa program untuk sistem tertentu (ELF, Mach-O, `.node`, `.so`,
       `.dll`, `binding.gyp`). eccodes-wasm berisi JavaScript dan WebAssembly saja. Paket lain dengan program native
       untuk sistem lain membuat PASANG berhenti dengan penjelasan.
3. **Layar penuh** (diganti di Fix24: tampil di dalam tab; `GodsEyeHooks.java`, hook smali `openWeb`, `onBackPressed`,
   `onActivityResult`, `onResume`, `onPause`, `onDestroy`):
   - WebView tersendiri di atas aplikasi, halaman penuh `http://127.0.0.1:4173` seperti di browser (God's Eye View
     menolak tampil di dalam halaman lain). Alamat lain tidak dibuka.
   - Alamat HP sendiri adalah halaman aman, jadi mikrofon GEV MIC diizinkan (dengan izin mikrofon SHARX, diminta bila
     belum); izin lain (kamera, lokasi) ditolak. Selama God's Eye View tampil, halaman SHARX dijeda, sehingga mikrofon
     JARVIS ikut dijeda.
   - ✕ TUTUP / Kembali menyembunyikan God's Eye View tanpa menghentikan server; ⟳ MUAT ULANG; CHROME ↗ membuka server yang
     sama di Chrome, untuk SDR lewat USB-OTG (WebUSB tidak ada di WebView), izin lokasi, dan menyimpan file ekspor.
   - Server yang masih dimulai dicoba lagi otomatis selama 2 menit.
4. JARVIS di HP bisa membuka tab ini: `open_page` menerima `godseye`.

**Ukuran:** APK bertambah ±42 MB (Fix22 187 MB → Fix23 229 MB). Setelah dipasang, Node.js dan pustakanya ±94 MB (ICU
±39 MB di antaranya) dan esbuild ±11 MB. Setelah PASANG, God's Eye View memakai ±770 MB penyimpanan aplikasi: proyeknya
±150 MB, paket npm ±490 MB, cache npm ±100 MB (dipakai lagi saat PERBARUI), npm dan cache Node.js ±30 MB (terukur untuk
v0.3.0).

## Fix21: JARVIS selalu tersambung, suara tanpa putus, angka sebagai kata, STRATEGI AI

Rincian dan angka terukur ada di README utama, bagian "STRATEGI AI, JARVIS selalu tersambung & angka sebagai kata".

1. **Angka dibaca sebagai kata** (`engine/app/spoken.py`, disalin oleh `build.sh`):
   - Bacaan JARVIS (`read_aloud`) dan suara Android (`app_voice.py.diff`) memakai modul yang sama.
   - Contoh: 5.000 → lima ribu, $50 → lima puluh dolar, 5M → lima menit, 1D → satu hari.
   - Prompt JARVIS mewajibkan hal yang sama untuk jawabannya sendiri.
2. **JARVIS selalu tersambung** (`jarvis_phone.py`, `jarvis-phone.js`):
   - Sesi Gemini Live dimiliki engine, bukan socket halaman. Halaman yang putus (latar belakang, muat ulang) menyambung
     lagi ke sesi yang sama: tanpa koneksi Gemini baru, tanpa salam ulang.
   - Gemini putus atau menolak sementara: engine terus mencoba dengan handle resumption (0,5 s sampai 30 s; kuota habis:
     tiap 60 s). Halaman menampilkan MENYAMBUNG ULANG, JARVIS tidak dimatikan.
   - goAway: koneksi baru dibuka saat JARVIS tidak sedang menjawab, lalu koneksi lama ditutup, tanpa terlihat di halaman.
   - Tidak ada lagi henti otomatis 45 detik setelah membaca berita, atau setelah menjawab perintah dari PC.
   - Hanya key yang ditolak / kosong yang menghentikan JARVIS.
3. **Suara tanpa putus**:
   - Pemutar dengan buffer 0,3 detik yang membesar sampai 0,9 detik setelah ada jeda.
   - AudioContext mode `playback`.
   - Mikrofon tetap dijeda sepanjang jawaban (mode speaker), termasuk di sela potongan audio. Sebelumnya, sela kecil
     membuka mikrofon sehingga JARVIS mendengar dirinya sendiri dan jawabannya terpotong.
4. **Suara bergaya JARVIS film** (pengaturan JARVIS):
   - Pilihan suara Gemini lebih banyak, dengan keterangannya.
   - Gaya bicara pelayan AI yang tenang dan formal, memanggil "Tuan".
   - Efek suara halus: kejernihan dan gema ruang.
   - Mengganti suara atau gaya langsung menyambung ulang sesi. Tidak meniru suara aktor mana pun.
5. **STRATEGI AI** (`engine/app/ai_strategy.py`, `ai-strategy.js` bersama desktop, `app_training.py.diff`,
   `app_session.py.diff`, `training.js.diff`, `analysis.js.diff`, `method.js.diff`):
   - Gateway Android: `/api/training/ai`, `/api/training/ai/evolve`, metode `ai` di chart training dan lab.
   - JARVIS: alat `ai_strategy` dan `upgrade_ai_strategy`, visi strategi di prompt, dan pengawas (tiap 5 menit) yang
     memberi tahu JARVIS bila ada aset yang baru dijeda, lalu JARVIS mengevolusinya sendiri.

## Fix20: semua strategi repo karidasd

Sampai Fix19, strategi baru hanya memakai dua strategi `backtester.py` repo karidasd/forex-institutional-scalper (MTF
TREND dan SESSION TARGET). Fix20 memakai semuanya (rincian dan angka terukur di README utama, bagian "Semua strategi repo
karidasd"):

1. **Engine** (`engine/app/institutional.py`, disalin oleh `build.sh`): tujuh strategi riset repo (TREND FVG, MTF
   MOMENTUM, H1 FLOW, SESSION RANGE, ULTIMATE, OPTIMIZED, SNIPER) dan simulasi scalper M1 (`test_3_be_modes.py`), masing-
   masing dengan manajemen trade skripnya sendiri. Mode `exact` identik dengan skrip repo (0 selisih).
2. **Training AI** (`app_training.py.diff`): tuner strategi baru mencoba ke-9 strategi per pair dan memakai yang terbaik di
   data out-of-sample. Setelan strategi baru dari Fix19 dievaluasi ulang lebih dulu. Jurnal trade virtual melanjutkan
   trade sesuai strateginya masing-masing.
3. **PERBANDINGAN STRATEGI** (`strategy-compare.js` bersama desktop): tabel SEMUA STRATEGI REPO (ke-9 strategi pada candle
   yang sama dan scalper M1), badge AKTIF dan DI CHART, tombol TAMPILKAN untuk menggambar strategi lain. Gateway Android
   meneruskan `inst=` ke `training.compare`. Baris scalper menyebutkan bila candle M1 sumber data datar (EURUSD, GBPUSD,
   AUDUSD, NZDUSD di Yahoo), sehingga scalper tidak bisa entry.
4. Teks setelan training (`training.js.diff`) dan kartu METODOLOGI (`method.js.diff`) menjelaskan strategi yang dipakai.

## Terukur dan diuji

- **Kode Python APK dijalankan di server ini** terhadap 3 berita terbaru dari setiap 40 feed:
  - Sebelum patch: isi lengkap 65 dari 120.
  - Dengan perbaikan bug identitas: 71 dari 117.
  - Sisanya (Investing.com, MarketWatch, Nasdaq, Bloomberg, Google News, CoinDesk, The Block, Seeking Alpha) menolak
    HTTP non-browser atau butuh JavaScript, jadi bergantung pada browser aplikasi.
  - Di Chromium headless dari IP server ini, sebagian besar situs itu menampilkan cek bot, dan link Google News tidak
    berpindah ke penerbit.
  - **Hasil di HP belum diukur.**
- **UI web diuji di Chromium** dengan server Python APK yang dijalankan di sini dan jembatan `SharxReader` tiruan:
  - Ticker → chart: EURUSD dan IHSG.
  - Klik judul berita dan "Buka sumber" → halaman baca, tanpa popup.
  - Teks halaman → disimpan engine → dibacakan → analisa AI. Mode BACAKAN dan AI ANALISA juga diuji.
  - Tidak ada error halaman.
- **Fix11 diuji di Chromium** dengan server Python APK, halaman baca tiruan (mode otomatis) dan OpenRouter tiruan:
  - **Berita baru:** halaman dibuka otomatis → teks disimpan → dibacakan → AI (gagal 1×, model berikutnya berhasil)
    → hasil AI dibacakan.
  - **AI selalu gagal:** 3 percobaan × 2 model per item, lalu asisten lanjut ke berita berikutnya. Antrean tidak
    berhenti; 2 item selesai dalam 30 detik.
  - **Halaman tanpa teks:** AI tetap jalan.
  - **Kalender:** 6 halaman sumber dibuka, 9 dari 12 sumber sampai ke AI dengan isi artikel, lalu dibacakan.
  - **Uji unit Python:** jeda per menit, kuota harian, sumber kalender.
- **Fix12 diuji di Chromium (layar 1600×720):**
  - Pop-up berita dan kalender dengan teks panjang: urutan judul → tombol → teks, tombol tidak menimpa teks, teks
    bisa di-scroll, tombol tetap di tempat saat teks digulir.
  - Antrean tertunda lanjut ke item berikutnya setelah 5,1 detik.
  - Skenario A–D Fix11 diulang dan lulus.
- **`ReaderHooks.java` hanya dikompilasi** (javac + d8, API 26) dan hook smali diperiksa dengan dexdump. Di server ini
  tidak ada emulator Android (tanpa KVM), jadi perilaku native belum dijalankan di perangkat.
- **Fix13/Fix14 diuji di Chromium** (emulasi Pixel 7 landscape) dengan:
  - Server Python APK yang dijalankan di sini.
  - **Gemini Live tiruan**: server WebSocket lokal yang berbicara dengan format JSON Live API. Gemini asli tidak diuji
    karena tidak ada key dan server ini tidak bisa menjangkaunya.
  - **Dashboard JARVIS PC asli** (`dashboard/server.py` dari pemasangan Mark LVII nyata, tanpa HUD).
  - Dua jalur mikrofon:
    - jalur native Fix14, dengan pengganti `JarvisHooks` di Python yang memberi nada 16 kHz per 100 ms;
    - jalur WebView, dengan mikrofon tiruan Chromium.
  - Selama JARVIS bicara, 0 potongan mikrofon terkirim (258 dan 322 potongan total).
  - Prompt baru dipakai, tanpa teks Mark LVII.
  - Hasilnya, 15 langkah lulus di kedua jalur:
    - Tanpa key → BUTUH API KEY. Key tersimpan dan tidak muncul di JSON halaman.
    - Model pertama ditolak → pindah ke model kedua. Audio mikrofon 16 kHz → transkrip → alat → balasan audio.
    - Memori tersimpan dan masuk prompt sesi berikutnya. Senter lewat jembatan Java (pengganti di uji native; "not
      available" di uji WebView).
    - Pengingat dibuat, lalu jatuh tempo dan masuk ke percakapan. `open_chart` membuka chart XAUUSD.
    - Pairing PC dengan kode asli, lalu `pc_command` → jawaban PC kembali.
    - Interupsi → audio berhenti. goAway → sambung ulang dengan handle. Panel PC tampil. `shutdown_jarvis`.
- **PC → HP diuji** dengan gateway desktop (port 5080), server Python APK dan plugin `phone_command` yang dijalankan
  dengan Python milik pemasangan Mark LVII. 10 langkah lulus:
  - Kode salah ditolak, kode benar dipasangkan, kode yang sama ditolak lagi (sekali pakai).
  - Perintah saat percakapan HP mati: dimulai sendiri, dijawab, lalu selesai. Perintah juga lewat plugin Mark.
  - Perintah saat percakapan HP aktif: bergabung ke percakapan.
  - Setelah "lupakan semua PC" ditolak; setelah izin dimatikan, HP tidak menjawab.
- **Uji unit Python:** alamat PC (hanya jaringan privat), hasil probe.
- **Di HP pengguna (Fix13):** sambungan Gemini Live asli berhasil (model `gemini-2.5-flash-native-audio-preview-12-2025`).
  Mikrofon WebView gagal dengan `NotReadableError`; karena itu Fix14 merekam mikrofon secara native.
- **`JarvisHooks.java` hanya dikompilasi** (javac + d8). Mikrofon native, aksi HP dan suara di perangkat **belum diuji
  di HP**.
- **Fix15 diuji di Chromium** dengan engine Python APK yang baru dinyalakan, Gemini Live tiruan dan halaman baca
  tiruan (menjawab seperti `ReaderHooks`). 9 langkah lulus:
  - "analisa EURUSD": alat selesai dalam 12 detik.
    - Chart tergambar dan screenshot 968×388 (57 KB) terkirim sebagai pesan berikutnya.
    - 7 judul berita, termasuk berita USD/EUR karena berita EURUSD sendiri kosong (hari Sabtu).
    - 2 artikel dibuka otomatis dan dibaca dari halaman.
    - Asisten berita tidak memulai analisa sendiri.
  - "lihat chart emas": chart XAUUSD 4H dibuka, screenshot terkirim.
  - "baca berita EURUSD": satu artikel dibuka di halaman baca, teksnya kembali ke JARVIS.
  - Chart yang datanya ditahan 52 detik: JARVIS menjawab dari data pada detik ke-45, lalu screenshot menyusul pada
    detik ke-64.
  - Arah market, screener (masih memindai) dan halaman screener forex.
  - Asisten berita ditahan selama JARVIS bekerja, lalu bebas lagi setelah JARVIS selesai, walaupun percakapan masih
    terbuka.
  - Selama suara asisten berita terdengar, 0 potongan mikrofon terkirim; sesudahnya mikrofon jalan lagi.
  - Uji Fix13/Fix14 (15 langkah, kedua jalur mikrofon) dan PC → HP (10 langkah) diulang dan lulus.
  - **Belum diuji di HP:** penglihatan chart oleh Gemini asli, halaman baca otomatis dan suara di perangkat.
- **Fix16 diuji di Chromium** dengan engine Python APK yang baru dinyalakan dan Gemini Live tiruan. 8 langkah lulus:
  - Halaman analisa EURUSD dibuka. JARVIS diberi tahu 14 detik kemudian, setelah datanya dimuat, lalu membaca
    kedelapan tab (4.150 karakter).
  - Rencana yang salah ditolak. Rencana BUY tersimpan dan tampil di tab PLAN dengan "Mengubah skenario aplikasi:
    SELL → BUY".
  - Tab PLAN dibuka: hanya tab itu yang dibaca. BIAS lalu MTF dalam 0,25 detik: satu pemberitahuan (MTF).
  - Halaman screener: JARVIS bertanya aset mana. Halaman yang dibuka JARVIS sendiri tidak dilaporkan.
  - Halaman yang dibuka saat JARVIS bicara 6 detik dilaporkan 7 detik kemudian, setelah JARVIS selesai.
  - Pengaturan dimatikan: tidak ada pemberitahuan.
  - Rencana tetap ada setelah aplikasi dibuka ulang, dan ✕ menghapusnya.
- **Arah market per aset** diuji dengan data arah asli dari engine untuk 13 aset (saat itu RISK-OFF). Contoh EURUSD:
  Dolar AS naik kuat dan berlawanan arah dengan aset; kekuatan EUR −21 vs USD +35, jadi condong SELL.
- **Pemeriksaan rencana** diuji dengan 9 kasus: stop atau target di sisi salah, entry 20 ATR, stop 0,05 ATR, tanpa
  target, tanpa alasan, arah tak dikenal, alias "beli", target tidak urut, dan TUNGGU.
- Uji Fix13–Fix15 diulang dan lulus.
- **Belum diuji di HP dan dengan Gemini asli:** apakah Gemini asli memanggil `read_screen` dan `set_trading_plan`
  sesuai aturan, dan seberapa sering ia bicara saat Anda berpindah halaman.
- **Fix17 diuji di Chromium** dengan engine Python APK dan Gemini Live tiruan:
  - Tanpa key, JARVIS tidak menyala.
  - Dengan key, aplikasi dibuka di Dashboard. JARVIS menyala 0,5 detik kemudian tanpa tabnya dibuka, menyapa, lalu
    mikrofon mengalir.
  - Membuka tab JARVIS memakai percakapan yang sama.
  - 9 perintah "buka tab" lulus: MTF EURUSD (dengan aset), NARASI, LAPORAN, BERITA, TV, PLAN, bagian SCREENER, tab
    TRADINGVIEW di screener, dan nama tab yang tidak ada (JARVIS menerima daftar tab).
  - Tidak ada pemberitahuan [SCREEN] untuk tab yang dibuka JARVIS.
  - Aplikasi di latar belakang: 0 potongan mikrofon dalam 2,5 detik. Setelah kembali, mikrofon jalan lagi.
  - Pengaturan "nyalakan otomatis" dimatikan: JARVIS tidak menyala saat aplikasi dibuka lagi.
  - **Belum diuji di HP:** jeda mikrofon saat aplikasi benar-benar ke latar belakang (di tes, latar belakang
    disimulasikan di halaman), dan izin mikrofon yang diminta saat JARVIS menyala pertama kali.

- **Fix24 diuji di Chromium dan pada APK hasil build, bukan di HP sungguhan** (emulator Android tidak bisa dijalankan
  di server ini: tidak ada KVM):
  - **36 cek lulus di halaman HP**: halaman dari isi APK pada engine Python APK di Android ARM64 yang diemulasikan,
    `SharxGodsEye` diganti perekam panggilan, dan status server dibuat "online".
    - Penempatan diperiksa dengan piksel layar: stage dicat magenta, dan area pecahan × ukuran layar (cara
      `GodsEyeHooks.layout` menghitungnya) harus magenta tepat sampai tepinya. Lulus pada zoom 100%, A− 90%, A+ 120%,
      ☰ (pengaturan disembunyikan dan ditampilkan lagi), serta zoom cubit 1,5× dan 2,5× yang digeser (posisi negatif
      dan lebih besar dari layar). Di emulasi Chromium (Pixel 7 lanskap) halaman HP ditata selebar 1600 px dan
      diperkecil ke layar (skala 0,54); itu juga terhitung.
    - Server belum jalan: tidak ada tampilan. Setelah online: tampil sekali, tanpa panggilan berulang saat stage diam.
    - Dialog di atas stage: disembunyikan, lalu tampil lagi; toast tidak menyembunyikannya. Pindah tab: disembunyikan
      sekali dan tampil lagi saat kembali. Aplikasi di latar belakang (disimulasikan di halaman): disembunyikan.
    - ⛶ LAYAR PENUH → `full(true)`; CHROME ↗ → alamat server. Gagal muat dan renderer berhenti tampil di stage;
      ⟳ MUAT ULANG memuat ulang lalu menampilkannya lagi di tempat yang sama. Server berhenti: disembunyikan.
    - `sharx-mic-lent` tanpa percakapan JARVIS tidak memunculkan pemberitahuan. Tidak ada error halaman.
  - **15 cek lulus untuk protokol jendela desktop** dengan `godseye.js` yang sama (host WebView2 tiruan).
  - APK: `aapt2 dump permissions` memuat `MODIFY_AUDIO_SETTINGS`; `dexdump` memuat hook baru (`permissionResult`,
    `rendererGone`, `onRenderProcessGone` di `MainActivity$1`, `ReaderHooks` dan God's Eye View); `godseye.js`,
    `godseye.css` dan `jarvis-phone.js` di APK sama dengan repo; tanda tangan sama dengan Fix23 (`e1d57617…`), jadi
    bisa dipasang di atasnya.
  - **Belum diuji di HP sungguhan**: letak WebView native di atas stage (dihitung dari ukuran WebView aplikasi), GEV
    MIC dengan izin baru, peminjaman mikrofon JARVIS dan pengembaliannya (`AudioRecordingCallback`), activity yang
    dibuat ulang setelah renderer berhenti, layar penuh dan tombol Kembali. Zoom A−/A+ diuji di Chromium baru; WebView
    Android yang sangat lama (sebelum Chrome 128) menghitung posisi elemen di dalam zoom `body` secara berbeda.

- **Fix23 diuji pada isi APK Fix23 sendiri, di Android ARM64 yang diemulasikan di server Linux ini** (bukan di HP
  sungguhan):
  - Lingkungan uji:
    - `lib/arm64-v8a` dan `assets/` diambil dari APK yang sudah ditandatangani.
    - Program loader `linker64`, pustaka sistem, `/system/bin/sh`, data ICU dan zona waktu diambil dari image sistem
      resmi Android 9 ARM64.
    - Program ARM64 dijalankan dengan proot dan qemu-aarch64.
    - Engine Python APK berjalan di server ini dengan Python 3.13 biasa, bukan Chaquopy di HP.
    - Arsip God's Eye View dibuat dari klon resminya (commit `a9bd09a`), karena unduhan arsip dari GitHub diblokir proxy
      server ini (403).
  - **23 cek lulus di UI HP**:
    - Halaman tanpa PC; Node.js 24.22.3 dan esbuild 0.25.12 bawaan tampil.
    - PASANG selesai dalam ±5 menit di emulasi:
      - npm 11.21.3 dari aset;
      - `npm ci --force` memasang 226 paket dalam 4 menit;
      - skrip pemasangan esbuild, puppeteer dan vue-demi selesai lewat `/system/bin/sh`;
      - eccodes-wasm lolos pemeriksaan isi;
      - doctor: `[OK] Node 24.22.3` dan `[OK] dependencies installed`. Cek npm di PATH gagal, seperti dijelaskan di
        atas.
    - JALANKAN: server Vite siap dalam ±31 detik di emulasi, lalu God's Eye View terbuka sendiri, sekali.
    - BUKA dan CHROME ↗ berfungsi.
    - God's Eye View lengkap dari server HP itu sendiri (DATA LAYERS, UTILITIES, AUTHORING, VISUAL, CONTEXT, CHAT,
      STORIES), tanpa error halaman. Mikrofon tersedia (halaman aman), dan POWER UP membuka 13 key.
    - HENTIKAN berfungsi.
    - esbuild beda versi ditolak saat JALANKAN dan PERBARUI tanpa merusak pemasangan, dan arsip yang ditolak tidak
      tertinggal.
  - Uji ini dijalankan tiga kali:
    - APK pertama: lulus 22 cek. Cek arsip tertinggal belum ada, dan bug sisa unduhan ditemukan sesudahnya, lalu
      diperbaiki.
    - APK final: sekali gagal di `npm ci` karena menjalankan `libesbuild.so` mengembalikan `EFAULT` di emulasi. Perintah
      yang sama berhasil 3 dari 3 kali saat diulang sendiri.
    - APK final, diulang dari awal: lulus 23 dari 23 cek.
    - `EFAULT` itu dinilai sebagai gangguan proot/qemu saat beban proses tinggi, bukan kesalahan program APK. Namun itu
      tidak bisa dibuktikan tanpa HP sungguhan.
  - Pembersihan unduhan diuji terpisah dengan server HTTP lokal:
    - Unduhan yang terputus dilaporkan terputus.
    - Unduhan yang terlalu besar dihentikan.
    - Path tidak aman ditolak.
    - Tidak ada `download.zip`, `.part` atau `app.new` yang tertinggal. Kode sebelumnya gagal di 4 dari 5 kasus itu.
    - Di desktop, regresi JARVIS (pasang, perbarui, arsip salah, path tidak aman, HTTP 404) dan tiga kasus gagal GOD'S
      EYE juga tidak meninggalkan file.
  - Pemeriksaan sistem paket npm diuji dengan lockfile God's Eye View dan paket buatan:
    - Di Android ARM64 hanya eccodes-wasm yang tidak menyebut Android.
    - Paket yang menolak Android (`!android`), meminta C library tertentu, atau hanya untuk sistem/prosesor lain tetap
      ditolak.
    - Program ELF dan `.node` terdeteksi.
  - `node/fetch-node-android.sh` dijalankan ulang dari awal: tanda tangan dan SHA-256 cocok, dan hasilnya sama byte demi
    byte dengan yang dibawa APK.
  - APK Fix23: 229 MB, ditandatangani kunci yang sama dengan Fix22 (sertifikat SHA-256 `e1d57617…`), jadi bisa
    dipasang di atasnya.
  - Disesuaikan karena emulasi (di HP sungguhan sudah begitu dengan sendirinya):
    - pustaka diberi izin 0755; di HP, pemasang Android yang memberinya;
    - data ICU `/system/usr/icu` disalin dari image Android; di HP, itu bagian dari sistem;
    - DNS memakai `ANDROID_DNS_MODE=local`; di HP, DNS lewat netd;
    - `npm_config_script_shell=/system/bin/sh` diberikan oleh tes, karena proot memperlihatkan `/bin/sh` server. Di HP
      `/bin/sh` tidak ada, jadi aplikasi memasangnya sendiri;
    - npm memakai jaringan server ini.
  - Dari uji sebelumnya dengan program Linux sebagai pengganti:
    - HP tanpa Node.js bawaan (x86_64): status, PASANG dan JALANKAN menjelaskan bahwa HP ARM64 dibutuhkan.
    - Hook Java dan smali dikompilasi dan diterapkan ke `MainActivity` uji.
  - **Belum diuji di HP sungguhan**:
    - SELinux dan batas menjalankan program di perangkat nyata (Android 10–15);
    - kecepatan `npm ci` dan globe 3D di HP (emulasi jauh lebih lambat, jadi angkanya tidak mewakili HP);
    - mikrofon WebView (GEV MIC) dan CHROME ↗ ke server aplikasi;
    - batas "phantom process" Android 12+: biarkan aplikasi tetap di layar selama PASANG.

- **Fix21 diuji di Chromium** dengan engine Python APK dan Gemini Live tiruan (hasil di bawah apa adanya):
  - **JARVIS selalu tersambung & suara** (24 cek lulus):
    - Jawaban dengan 15 potongan audio yang datang terlambat sampai 0,25 detik diputar tanpa jeda; dengan penjadwalan
      Fix20, jawaban yang sama punya 3–4 jeda.
    - Gerbang mikrofon tertutup sekali untuk seluruh jawaban.
    - Socket halaman diputus: tab JARVIS tetap menyala, halaman tersambung lagi tanpa koneksi Gemini baru dan tanpa
      salam ulang. Halaman dimuat ulang: sama.
    - Gemini memutus dan menolak 3 percobaan: engine mencoba terus, lalu melanjutkan dengan handle terakhir; JARVIS
      tidak pernah mati.
    - goAway: pindah ke koneksi baru dengan handle, halaman tidak melihat MENYAMBUNG ULANG.
    - Bacaan berita sampai ke Gemini dengan angka dan timeframe sebagai kata.
    - Gaya bicara, "Tuan" dan aturan angka ada di prompt; ganti suara → setup baru dengan suara itu; efek suara bisa
      dimatikan di pemutar yang sedang berjalan.
  - **STRATEGI AI lewat JARVIS** (14 cek lulus): data pasar asli; prompt memuat visi dan aturan jujurnya; `ai_strategy`
    dan `upgrade_ai_strategy` berjalan; aset yang dijeda sampai ke JARVIS sekali dan JARVIS mengevolusinya tanpa
    diminta; papan STRATEGI AI tampil di layar HP tanpa scroll ke samping.
  - Regresi, semua lulus:
    - pembaca berita: 36 cek (kini sesi tetap tersambung 60 detik setelah membaca);
    - strategi baru: 19 cek; perbandingan strategi: 14 cek;
    - mikrofon native dan WebView: 38 alat, semua respons OK, 0 potongan mikrofon saat JARVIS bicara;
    - layar, tab, dan alat aplikasi: tanpa error.
  - APK Fix21: UI web dan engine Python di dalamnya identik dengan salinan yang diuji, dan sertifikatnya sama dengan
    Fix20 (bisa dipasang di atasnya).
  - **Belum diuji di HP sungguhan dan dengan Gemini asli**: suara di speaker HP (jeda/patah-patah di jaringan seluler
    nyata), apakah Gemini asli mengikuti gaya bicara dan membaca angka sebagai kata, perilaku sesi saat Android
    mematikan aplikasi di latar belakang, dan beban CPU evolusi STRATEGI AI di HP.

- **Fix20 diuji di Chromium** dengan engine Python APK (salinan yang sama dengan isi APK) dan data Yahoo asli:
  - **Perbandingan strategi di UI APK** (14 cek lulus): ke-9 strategi repo diukur lewat gateway Android (EURUSD 3.969
    candle), tabel 10 baris (9 strategi + scalper M1) di layar HP tanpa scroll ke samping, TAMPILKAN menggambar
    SESSION TARGET lewat `inst=` dengan hasil yang sama dengan barisnya, judul chart ikut berganti. Scalper M1 EURUSD:
    0 trade karena 100% candle M1 Yahoo datar, dan tabel menyebutkannya.
  - **Regresi JARVIS strategi baru** (19 cek lulus, diulang setelah perubahan label chart): ⚙ PENGATURAN, tab PLAN,
    chart training INSTITUSIONAL EURUSD 15M, chart otomatis, tombol ANALISA DENGAN AI lewat JARVIS (jawaban AI
    disimulasikan), alat `institutional_plan`.
  - Chart: keluar lewat trailing stop ULTIMATE berlabel TRAIL (dulu BE atau TP), posisi terbuka yang SL-nya sudah
    dikunci berlabel OPEN · LOCK.
  - **Belum diuji di HP**: tampilan tabel di layar HP sungguhan, dan lama training ulang ke-9 strategi di CPU HP.

- **Fix19 diuji di Chromium** dengan engine Python APK dan Gemini Live tiruan:
  - **Pembaca JARVIS** (36 cek lulus):
    - Tanpa key, pembaca JARVIS memakai TTS aplikasi dan panel menyebutkannya.
    - Panel 🔊 dan ⚙ PENGATURAN menampilkan JARVIS / TTS / tanpa suara, dan pengaturan TTS disembunyikan.
    - Analisa berita dari antrean dibacakan JARVIS dalam 3 bagian. Tiap bagian dibungkus `EXTERNAL` dengan aturan
      `[BACAKAN]`.
    - Selama bacaan: 0 panggilan TTS aplikasi, pop-up tetap tampil, tidak ada [SCREEN] karena chart berita.
    - Panggilan alat di tengah bacaan ditolak engine.
    - STOP: 0 potongan suara diteruskan sesudahnya.
    - Pengguna mengetik di tengah bacaan: berita ditahan, JARVIS menjawab, lalu berita dibacakan ulang dari awal.
      Permintaan yang memakai alat (misalnya "tampilkan chart emas") tetap dijalankan.
    - TANPA SUARA: tanpa JARVIS dan tanpa TTS. SUARA TTS: TTS aplikasi, tanpa JARVIS.
    - JARVIS mati: bacaan menyalakannya tanpa mikrofon dan tanpa salam, tanpa komentar halaman, dan percakapan berhenti
      sendiri.
  - **Perbandingan strategi di UI APK** (9 cek lulus): engine APK, 3.969 candle, kedua chart tergambar (240 px), baris
    jurnal membawa kedua chart ke trade yang sama, tidak ada scroll ke samping, AAPL ditolak.
  - **JARVIS membuka tab PERBANDINGAN STRATEGI** lewat `open_tab` ("buka tab perbandingan").
  - Uji Fix15–Fix18 diulang dan lulus:
    - layar, tab, alat-alat aplikasi dan rencana strategi baru;
    - mikrofon native dan WebView: 36 alat, semua respons OK, 0 potongan mikrofon saat JARVIS bicara.
  - Tes ini menemukan dan memperbaiki dua bug lama: komentar JARVIS untuk chart berita yang ter-resolve lambat, dan
    penanda halaman dari percakapan sebelumnya.
  - APK Fix19: UI web dan engine Python di dalamnya identik dengan salinan yang diuji, dan sertifikatnya sama dengan
    Fix18.
  - **Belum diuji di HP dan dengan Gemini asli:**
    - apakah Gemini Live asli membaca teks panjang kata per kata tanpa merangkum;
    - pemakaian kuota bila banyak berita dibacakan;
    - suara JARVIS di speaker HP sungguhan.

- **Fix18 diuji di Chromium** dengan engine Python APK dan Gemini Live tiruan. 19 cek lulus:
  - ⚙ PENGATURAN: pilihan strategi tersimpan di engine APK.
  - Tab PLAN EURUSD:
    - rencana strategi baru tampil (setup day trade, 6 gerbang scalper, profil pasar);
    - skenario SMC disembunyikan;
    - RENCANA JARVIS tetap ada.
  - Chart training INSTITUSIONAL jalan untuk EURUSD 15M (13 trade di data uji). Untuk AAPL ditolak dengan pesan.
  - Chart otomatis:
    - OFF: tugas berita tidak membuka chart;
    - analisa aset yang Anda minta tetap membuka chart;
    - ON: tugas berita membuka chart.
  - JARVIS menerima "klik analisa dengan AI EURUSD":
    - tombol di tab AI ditekan dan aplikasi mengirim permintaan AI sekali;
    - hasil tampil di tab AI;
    - JARVIS menerima sinyal BELI, keyakinan 72;
    - asisten suara berita tidak membacakannya lagi.
    - Jawaban AI-nya disimulasikan (tes ini tanpa API key AI).
  - `institutional_plan` mengembalikan rencana strategi baru (pasar sedang tutup: belum ada setup, 3 gerbang dicek).
  - Uji Fix15–Fix17 diulang dan lulus: layar, tab, alat-alat aplikasi, mikrofon native (JARVIS kini punya 36 alat,
    semua respons OK) dan WebView.
  - **Belum diuji di HP dan dengan Gemini/AI asli:**
    - apakah Gemini asli memanggil `press_ai_analysis` hanya saat diminta;
    - bagaimana analisa AI asli yang lama (20–120 detik) berjalan di dalam percakapan Gemini Live.

## Build

```bash
./node/fetch-node-android.sh termux-autobuilds.gpg node-out   # Node.js Android dari Termux, diperiksa: ±15 detik
APKTOOL=apktool_2.10.0.jar BUILD_TOOLS=build-tools/36 ANDROID_JAR=android-35/android.jar NODE_ANDROID=node-out \
  ./build.sh SHARX-INVEST-AI-Fix9.apk release.jks store-pass.txt SHARX-INVEST-AI-Fix24.apk
```

Perlu Java 17+, python3 (dengan pip), npm (Readability.js 0.5.0, Apache-2.0, dan esbuild diunduh saat build), openssl,
curl, unzip, zip dan patch; untuk `fetch-node-android.sh` juga gpg/gpgv, ar, tar dan readelf. `termux-autobuilds.gpg`
adalah file `packages/termux-keyring/termux-autobuilds.gpg` dari repositori termux/termux-packages; skrip menerima
hanya tanda tangan dari kunci dengan sidik jari yang dipatok di dalamnya. Wheel `websockets` dari PyPI dicek SHA-256. Resource
APK tidak diubah (apktool `-r`); manifest hanya ditambah izin `MODIFY_AUDIO_SETTINGS` (`manifest_patch.py`, Fix24). APK hasil ditandatangani kunci baru. Kunci asli Fix9 tidak tersedia,
jadi **Fix9 harus di-uninstall dulu** (API key AI perlu dimasukkan lagi). Fix11 dan Fix12 memakai kunci yang sama dengan
Fix10, jadi bisa dipasang di atas Fix10/Fix11 tanpa uninstall (Fix13 sampai Fix24 juga). Simpan keystore itu di tempat aman
dan pakai lagi untuk versi berikutnya. Keystore dan APK tidak disimpan di repo ini.
