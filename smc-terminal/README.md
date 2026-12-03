# SHARX INVEST — Screener Saham, Forex & Kripto (Smart Money Concept)

<img src="gateway/wwwroot/img/sharx-logo.png" alt="SHARX INVEST" width="360">

Aplikasi lokal untuk memindai **forex, emas, indeks, kripto, saham AS dan saham IDX** dengan analisa
**Smart Money Concept** (struktur BOS/CHoCH, order block, FVG, likuiditas, premium/discount), **berita
realtime**, **kalender ekonomi**, dan ringkasan **arah market**. Chart realtime memakai widget resmi
TradingView; overlay SMC digambar di atas TradingView Lightweight Charts.

> Bukan saran investasi. Semua skor dan skenario dihasilkan aturan otomatis.

## Menjalankan (Windows) — aplikasi desktop

1. Install **Python 3.10+** — <https://www.python.org/downloads/> (centang *Add python.exe to PATH*).
2. Install **.NET SDK 8** (atau lebih baru) — <https://dotnet.microsoft.com/download/dotnet/8.0>.
3. Klik dua kali **`start.bat`**.

`start.bat` menjalankan `setup.bat` secara otomatis bila perlu (membuat virtualenv Python, menginstall
dependensi, mem-build aplikasi ke folder `app\`), lalu membuka **SHARX INVEST** sebagai aplikasi Windows
dengan jendelanya sendiri — bukan di browser, tanpa jendela konsol. Engine Python berjalan tersembunyi
di belakang aplikasi dan ikut berhenti saat jendela ditutup.

| File | Fungsi |
| --- | --- |
| `start.bat` | Buka aplikasi desktop (setup otomatis bila belum) |
| `buat-shortcut.bat` | Buat ikon **SHARX INVEST** di Desktop (langsung membuka `app\SharxInvest.exe`) |
| `setup.bat` | Install/build manual; `setup.bat --rebuild` untuk build ulang setelah mengubah kode |
| `start-browser.bat` | Cadangan: server di satu jendela konsol, UI di browser (http://127.0.0.1:5080) |
| `stop.bat` | Paksa hentikan semua proses SHARX INVEST |

Tampilan memakai warna logo: dasar **biru navy** (#002644) dan **hijau sirip** (#99FF00) untuk tombol aksi;
tombol tutup/hapus/batal **merah**. Logo & ikon: `gateway/wwwroot/img/sharx-logo.png`, `desktop/sharx.ico`.
Setiap kali dibuka, aplikasi tampil **layar penuh** (tanpa title bar/tombol close Windows) dan menampilkan
**loading screen** berisi tahapan — gateway, koneksi realtime, engine Python, data harga & screener, arah
market, berita, kalender — sampai semuanya siap. Kontrol jendela ada di pojok kanan atas aplikasi:
**A− / 100% / A+** ukuran tampilan (juga **Ctrl −**, **Ctrl 0**, **Ctrl +** atau Ctrl + scroll), **─** minimize,
**❐** mode jendela/layar penuh (juga **F11**), **✕** keluar. **F5** memuat ulang tampilan. Ukuran tampilan, ukuran &
posisi jendela, dan mode layar penuh **tersimpan otomatis** sehingga sama persis saat aplikasi dibuka lagi.
Data lokal (pengaturan, key AI terenkripsi, cache, jurnal virtual trading) ada di `%LOCALAPPDATA%\SharxInvest`
(file dari versi lama "SMC Terminal" disalin otomatis sekali). Tampilan dirender **60 fps** (penghitung FPS di
status bar bawah); orbs digambar setiap frame. Upgrade dari versi lama: `start.bat` mem-build ulang otomatis dan
membuang `SMCTerminal.exe` lama — jalankan `buat-shortcut.bat` lagi untuk shortcut baru.
Tautan berita dibuka di browser default.

Aplikasi desktop memakai **Microsoft Edge WebView2 Runtime** (sudah ada di Windows 10/11). Bila belum
terpasang, aplikasi memberi tautan instalasi dan sementara membuka UI di browser.
Log ada di folder `logs\` (`gateway.log`, `engine.log`).

Linux/macOS (mode browser): `./start.sh`.

## Halaman

Semua halaman muat dalam satu layar (tanpa scroll halaman, diuji pada 1920×1080 dan 1366×768). Info yang
banyak dipisah ke **tab** di dalam panel; hanya daftar yang memang panjang (berita, tabel screener,
watchlist) yang bergulir di dalam panelnya sendiri.

| Halaman | Isi |
| --- | --- |
| **Dashboard** | KPI, pencarian, lima cek SMC, panel MARKET ORBS bertab ↓, tab ARAH · SINYAL · ALERT · VERDICT · ANALISA |
| ↳ Orbs 3D | Satu bola per pasar (selalu formasi 2×2, ukuran ikut panel sehingga zoom UI tidak mengubah formasi). Tiap filamen = 1 aset dari universe penuh; panjang = besar gerak hari ini, **emas = naik, biru = turun**; berputar pelan dengan perspektif & kedalaman. Tiap bola bisa **di-zoom sendiri** (scroll; bola yang di-zoom membesar memenuhi panel tanpa terpotong dan memperlihatkan semua asetnya, klik ganda = kembali) dan diseret untuk memutar; bola berhenti hanya selama kursor di atasnya dan **langsung berputar lagi** saat kursor pergi. Label open → harga sekarang & %, hover/klik aset = analisa, tag berita mengambang 3 menit dengan sentimen naik/netral/turun — **klik tag = buka berita** — + tally "condong ke mana" 60 menit |
| ↳ Peta Aset | Semua aset satu pasar sebagai kotak, **dikelompokkan per sektor/kategori** (saham: Energy, Financials, Technology, …; forex: Mayor, Cross, Eksotis, Logam, Energi, Pertanian; kripto: Layer 1, DeFi & RWA, Token Exchange, Meme, AI, …). Warna = % hari ini atau bias SMC 1D (**hijau = naik, kuning = netral, merah = turun**); penanda berita 60 menit, berita baru 3 menit, CHoCH baru 1D. Panel kanan: hitungan live + daftar TERKUAT / TERLEMAH / RAMAI BERITA / CHoCH BARU (hover = temukan di peta, klik = analisa) |
| **Forex** · **Saham AS** · **Saham IDX** · **Kripto** | Tiap pasar punya sub-tab sendiri ↓ |
| ↳ Analisa SMC | Watchlist pasar + chart SMC **realtime** (TF 1M · 5M · 10M · 15M · 1H · 4H · 1D · 1W; candle terakhir bergerak dari data 1 menit tiap ±3 detik, jam berjalan + hitung mundur penutupan candle, status LIVE / PASAR TUTUP) dengan (BOS/CHoCH, HH/HL/LH/LL, order block, FVG, EQH/EQL, BSL/SSL, premium/discount, EMA, entry/SL/TP; layer lewat menu LAYER SMC) atau chart TradingView live / split; panel kanan bertab BIAS · MTF · **PLAN** (sinyal virtual trading: waktu sinyal muncul & terdeteksi, entry/SL/TP, kapan batal otomatis, kapan entry terpicu, hasil, akurasi aset ini & riwayat upgrade SMC) · NARASI · LEVEL · **LAPORAN** (saham/kripto: ringkasan, valuasi, analis, kejutan laba, laba rugi / neraca / arus kas tahunan & kuartalan, pemegang saham: komposisi, institusi & reksa dana terbesar dengan jumlah lembar, orang dalam) · TV · BERITA · AI |
| ↳ Screener | Tab SMC SCREENER: **SEMUA ASET 1D / SEMUA ASET 4H** (seluruh universe pasar itu) atau aset inti 1M/5M/10M/15M/1H/4H/1D; filter kondisi SMC (CHoCH/BOS baru ≤ 3 bar, swing bullish/bearish, swing = internal, harga di OB, zona discount/premium, FVG terbuka, RSI ≤ 30 / ≥ 70), bias, sektor, cari, sortir · tab TRADINGVIEW SCREENER realtime pasar itu |
| ↳ Berita | Berita realtime khusus pasar itu: tiap sumber dipantau terpisah tiap 15 detik (Google News 30 detik) dan headline baru langsung dikirim (push SignalR) & langsung masuk daftar tanpa tombol "berita baru", sentimen per aset, filter, TradingView News pasar itu, status sumber |
| ↳ Fundamental & AI | Rilis data ekonomi (forecast, previous, actual dari headline, prediksi arah mata uang & aset terkait, **reaksi pasar nyata 60 menit**, ✔/✘), **akurasi terukur** model, outlook gabungan per aset (SMC + fundamental + berita), dan **analisa AI** (OpenRouter model gratis dengan rotasi otomatis, Claude, atau API lain): AI menilai arah dari berita, kalender ekonomi, laporan keuangan nyata, kinerja harga dan rencana ke depan, lalu **dicocokkan dengan SMC** → sinyal BELI / JUAL / NETRAL |
| ↳ Dividen & Benefit | Jadwal ex-dividen (diumumkan emiten, atau **perkiraan** dari ritme pembayaran), jumlah & yield 12 bulan, halving kripto (BTC/LTC/BCH dari tinggi blok), keputusan suku bunga bank sentral untuk forex, serta headline benefit/aksi korporasi (dividen, buyback, split, rights, RUPS; airdrop, staking, token unlock, burn, listing, upgrade); tiap event dengan **hype** (volume 5 hari vs 20 hari + berita terkait 7 hari + gerak harga 5 hari) |
| ↳ Arah Market | Tab RINGKASAN (breadth, regime, sentimen, outlook) · KEKUATAN MATA UANG (forex) · PENGGERAK & STRUKTUR · INSTRUMEN KUNCI · EVENT HIGH-IMPACT · PETA PASAR (heatmap TradingView) |
| **AI Training** | Virtual trading sinyal SMC: win rate live & backtest out-of-sample (terkualifikasi dan semua) vs target 70% dan tujuan 99%, rincian per asal parameter & pasar, kurva ekuitas (R), papan akurasi per aset & timeframe, grup pasar, jurnal sinyal (muncul → terdeteksi → entry → hasil; trade AI atau bayangan), log upgrade SMC otomatis, live chart trade virtual per aset |
| **Kalender** | Kalender ekonomi minggu ini + countdown event high-impact + kalender TradingView |
| **Metodologi** | Tab CARA KERJA 7 LANGKAH · STRUKTUR · OB/FVG/LIKUIDITAS · SKOR · ARAH & BERITA · DATA & ARSITEKTUR |
| **JARVIS** | Asisten AI suara di PC (Mark LVII): pasang & jalankan di PC ini, panel kendalinya tampil di tab, dan PC ↔ HP saling kontrol ↓ [JARVIS](#jarvis-mark-lvii) |
| **God's Eye** | God's Eye View resmi (globe 3D dunia nyata: pesawat, kapal, satelit, cuaca, kamera publik, radio, AI suara/chat): dipasang & dijalankan apa adanya di PC ini, tampil penuh di jendela SHARX; HP Android menjalankannya sendiri tanpa PC, tampil di dalam tab (Fix24) ↓ [GOD'S EYE](#gods-eye-view-v3232) |

**Aset**: 57 aset inti (`config/watchlist.json`, dipindai SMC 1H/4H/1D) + **universe ±2.100 aset**
(`config/universe.json`): seluruh S&P 500 + saham AS populer & ETF, seluruh saham BEI yang tersedia di Yahoo
(±880), **±600 kripto** dari 1.000 teratas CoinGecko yang tersedia di Yahoo (identitas ticker dicek dengan harga CoinGecko,
termasuk ticker bernomor seperti `SUI20947-USD`; versi wrapped/staked/bridged dan saham ter-tokenisasi tidak dimasukkan
karena duplikat; kategori dari CoinGecko), 44 pair forex mayor/cross/eksotis
dan komoditas. Seluruh universe dipindai SMC **1D tiap 20 menit dan 4H tiap 40 menit** (±1,5–2 menit per sapuan),
dan harga open/last-nya diperbarui bergiliran tiap ±2 menit. Perbarui daftar dengan `python engine/tools/build_universe.py` (butuh `engine/tools/requirements.txt`).
Berita dari 40 sumber RSS dibagi per pasar dan ditautkan ke aset (ticker, nama perusahaan/koin, alias mata uang).

**Analisa AI (opsional)**: buka FUNDAMENTAL & AI › Pengaturan AI, pilih provider dan masukkan API key-nya
(disimpan lokal, terenkripsi DPAPI di Windows, tidak pernah dikirim ke browser):

| Provider | Keterangan |
| --- | --- |
| **OpenRouter** (default) | Key gratis dari <https://openrouter.ai/keys> (`sk-or-…`, atau `OPENROUTER_API_KEY`). Hanya model **gratis** yang dipakai, diambil otomatis dari katalog OpenRouter (model teks ≥ 32K konteks, ukuran kecil dilewati, model yang mendukung JSON ketat diutamakan, `openrouter/free` paling akhir). Bila model sedang dibatasi (429), tidak tersedia, terlalu lama, atau jawabannya tidak valid, model itu dijeda dan aplikasi **otomatis pindah ke model gratis berikutnya** (maks. 6 percobaan / ±200 detik); model yang terakhir berhasil dipakai lebih dulu. Bila kuota harian model gratis akun Anda habis, aplikasi berhenti dan memberi tahu kapan kuota pulih. Bisa juga dikunci ke satu model tertentu. |
| **Anthropic Claude** | Key `sk-ant-…` (atau `ANTHROPIC_API_KEY`); model `claude-opus-5-5` dengan fallback server-side. Memakai kuota/biaya akun Anthropic Anda. |
| **API lain** | Endpoint apa pun yang kompatibel OpenAI `/chat/completions` (Groq, Together, DeepSeek, LM Studio/Ollama lokal, dll.): isi base URL, nama model dan key bila perlu (atau `AI_CUSTOM_API_KEY`). |

Fakta yang dikirim ke AI (sama untuk semua provider) bersifat **fundamental**, tanpa analisa chart:

- berita terkait aset + sentimennya;
- kalender ekonomi: rilis (actual vs forecast + reaksi pasar nyata) dan jadwal 7 hari ke depan beserta skenarionya;
- laporan nyata emiten (saham AS & IDX, Yahoo Finance): pendapatan & laba kuartalan, kejutan EPS, valuasi,
  profitabilitas, utang, **pemegang saham** (komposisi orang dalam/institusi, institusi & reksa dana terbesar beserta
  jumlah lembar, orang dalam); kripto: kapitalisasi, suplai, volume;
- kinerja harga: return 1W/1M/3M/6M/YTD/1Y, jarak ke high/low 52 minggu, volatilitas, relatif ke benchmark
  (S&P 500 / IHSG / BTC);
- rencana & ekspektasi ke depan: jadwal laporan berikutnya + konsensus EPS/pendapatan, target harga & rekomendasi
  analis, berita rencana perusahaan.

AI menjawab arah naik/turun/netral + keyakinan + horizon. Engine lalu **mencocokkan dengan bias SMC multi-timeframe
sesuai horizon** (intraday: 1H/15M/5M · 1–3 hari: 4H/1H/15M · 1–2 minggu: 1D/4H/1H): bila searah, keyakinan **naik** (5 + 0,2 × |skor SMC|, maks. +20); bila berlawanan, keyakinan turun
dengan besaran yang sama; bila SMC belum jelas (|skor| < 15) tidak berubah. Besarnya dikalikan **akurasi terukur SMC
aset itu** dari virtual trading (×0,5–1,3): SMC yang terbukti akurat di aset itu berbobot lebih. Keyakinan akhir dibatasi 95. Sinyal
akhir **BELI / JUAL** bila keyakinan akhir ≥ 55, selain itu **NETRAL**. Hasil menampilkan konfluensi ini, katalis
mendatang, plan SMC 4H, model yang menjawab dan model yang dilewati. Keyakinan adalah kekuatan bukti, **bukan jaminan** — tidak ada model yang dapat menjamin akurasi 99% di
pasar; karena itu aplikasi menampilkan akurasi nyata model aturan yang diverifikasi dengan reaksi harga setelah rilis data.

## Asisten suara berita

Tombol **🔊** di kanan atas mengaktifkan asisten suara (pengaturan disimpan di komputer ini):

1. Saat berita baru yang **terkait aset** masuk, **AI menganalisanya lebih dulu** — sebelum apa pun dibacakan: engine
   mengambil isi artikel dari **link** beritanya, dan AI menilai dampak berita itu terhadap aset (artikel = fakta utama;
   kalender ekonomi, laporan, kinerja dan berita lain sebagai konteks). Link berita dilampirkan di hasil analisa.
2. Arah AI dicocokkan dengan SMC **di setiap timeframe (5M, 15M, 1H, 4H, 1D)**. Timeframe hanya mendapat **sinyal sendiri**
   (BUY/SELL, entry, stop loss, target, RR) bila punya **momentum searah**: bias SMC-nya searah (|skor| ≥ 15) dan break
   struktur terakhirnya searah dan baru (≤ 20 bar). Setup diambil dari virtual trading timeframe itu (parameter hasil
   tuning, dengan level presisi NORMAL/KETAT/SANGAT KETAT) atau, bila belum ada, dari plan SMC-nya. Timeframe lain
   ditandai "belum ada momentum" atau "berlawanan" — tidak dipaksa jadi sinyal.
3. Setelah analisa selesai baru dibacakan: sumber & judul, inti isi berita, hasil AI (sinyal, keyakinan, ringkasan) dan
   sinyal per timeframe. Lalu asisten bertanya apakah isi lengkapnya mau dibacakan — jawab dengan **suara** ("ya" /
   "tidak", dikenali offline), klik **YA / TIDAK**, atau tekan **Y / N**.
4. Tombol **🔊** di setiap berita (tab BERITA) melakukan hal yang sama dan langsung membacakan isi lengkapnya.

Kartu asisten menampilkan link artikel, hasil AI, tabel sinyal per timeframe dan tombol DETAIL ANALISA (analisa AI
lengkap). Tanpa AI aktif (belum ada API key) arah diambil dari sentimen berita yang ditandai, dan itu disebutkan.

**Pembaca analisa** (v3.21.6, panel 🔊 dan ⚙ PENGATURAN): **SUARA TTS** (suara di atas) atau **TANPA SUARA** (analisa
hanya tampil di pop-up). Di aplikasi Android ada pilihan ketiga, **JARVIS**, yaitu analisa dibacakan JARVIS. Rinciannya
ada di bagian "Pembaca analisa berita & PERBANDINGAN STRATEGI".
Hasil analisa satu berita disimpan 30 menit, jadi tombol 🔊 berikutnya tidak memakai kuota AI lagi.

Pilihan: semua berita bertag / hanya aset inti / hanya sentimen kuat; kecepatan & volume; mikrofon on/off; mesin suara.
Bila berita datang beruntun, hanya 3 terbaru yang diproses (yang lebih dari 5 menit dilewati).

**Suara natural — gratis, tanpa batas, offline (default)**: [Supertonic 3](https://huggingface.co/Supertone/supertonic-3)
(Supertone; kode MIT, bobot model BigScience OpenRAIL-M) — satu model multibahasa di komputer ini, jadi bahasa Indonesia
dan bahasa Inggris dibacakan oleh **suara yang sama** yang mirip manusia, dengan 10 pilihan suara (5 pria, 5 wanita).
Uji pengenalan ucapan (Whisper small, kalimat berita yang sama): Supertonic 3 **0 kata salah** dalam bahasa Indonesia
(Piper 14–19%), bahasa Inggris 0%; ±5× lebih cepat dari waktu nyata di CPU; ±400 MB, diunduh sekali dari revisi
Hugging Face yang dipatok dan diverifikasi SHA-256 per file. Lisensi OpenRAIL-M melarang pemakaian untuk meniru suara
orang sungguhan tanpa izin.

**Bahasa Inggris tetap dibaca bahasa Inggris**: frasa Inggris dua kata atau lebih ("wait and see", "the Fed",
"risk-off sentiment") dibacakan dengan pelafalan Inggris oleh suara yang sama; satu kata Inggris di tengah kalimat
Indonesia ("rebound", "outlook") dibaca di dalam kalimatnya supaya intonasi tetap alami. Pada uji 4 kalimat campuran ×
5 kali, cara ini salah dengar 9,7% kata, dibanding 17% bila dipecah per kata atau dibaca seluruhnya sebagai Indonesia.

**Persona JARVIS** (opsional): suara pilihan ditambah warna suara asisten AI (resonansi halus, pantulan pendek) — gaya
orisinal, bukan tiruan suara aktor mana pun.

**Cadangan: [Piper](https://github.com/OHF-Voice/piper1-gpl)** (GPL-3.0, dipasang terpisah) dengan suara Indonesia
`id_ID-news_tts-medium`, English `en_GB-vctk-medium` / `en_US-lessac-medium` (model untuk pemakaian pribadi), dan
suara Windows bila paket suara belum terpasang. Pengenal jawaban: **Whisper tiny** (±75 MB, faster-whisper). Semua
model diunduh sekali dari pengaturan suara (UNDUH YANG DIPERLUKAN), disimpan di `%LOCALAPPDATA%\SharxInvest\voices`
dan `\stt`; setelah itu tidak perlu internet untuk suara. Paket Python-nya (`engine/requirements-voice.txt`) dipasang
`setup.bat`.

**Isi berita lengkap** diambil oleh engine dari link berita, seperti pembaca biasa (trafilatura), lalu diberikan ke
AI. Model AI sendiri tidak membuka website — ia hanya membaca teks yang dikirim kepadanya — jadi engine yang membuka
link atas nama AI. Yang bisa dibaca utuh adalah link langsung penerbit yang mengizinkan pembaca otomatis (uji
12 Nov 2026: 74% berita bertag dari link langsung terbaca utuh, mis. CNBC Indonesia, Kontan, detikFinance, CNN
Indonesia, Liputan6, IDX Channel, Bloomberg, CryptoSlate). Yang tidak bisa:
- **tautan Google News** (berita dari pencarian Google News): link-nya hanya pengalihan yang berjalan di browser, jadi
  pembaca otomatis — termasuk AI mana pun — hanya mendapat judul dan ringkasan. Bila penerbitnya juga punya feed
  langsung di aplikasi, berita yang sama otomatis memakai link langsung itu;
- situs yang menolak pembaca otomatis (HTTP 401/403/429: Investing.com, MarketWatch, Nasdaq, Seeking Alpha, The
  Block, …), paywall dan verifikasi bot.

Pembatasan ini tidak diakali (tidak menyamar sebagai browser manusia). Asisten menyebutkan alasannya, AI menilai dari
judul dan ringkasan, dan tombol BUKA BERITA membuka artikel di browser. Opsi *Hanya berita yang isinya bisa dibaca AI*
di pengaturan suara melewati tautan Google News.

## JARVIS (Mark LVII)

Tab **JARVIS** memasang dan menjalankan [**Mark LVII**](https://github.com/FatihMakes/Mark-LVII) oleh **FatihMakes**,
asisten AI suara untuk PC (Gemini Live: perintah suara dan ketik, kendali PC, file, rutinitas), lalu menampilkan panel
kendalinya (dashboard Mark LVII) di dalam tab.

Mark LVII adalah proyek terpisah. Kodenya tidak ada di repo ini: tombol PASANG mengunduhnya dari repositori aslinya,
dan lisensinya (CC BY-NC 4.0) berlaku untuk Mark LVII itu sendiri. JARVIS di HP (Android Fix14–Fix15) adalah asisten
SHARX sendiri dan tidak memakai kode Mark LVII.

Sejak Fix15, JARVIS di HP memakai seluruh aplikasi:
- "Analisa EURUSD": JARVIS membuka chart dan melihat screenshot-nya, membuka berita terbaru di halaman baca (ditutup
  sendiri), lalu mengecek kalender ekonomi.
- JARVIS bisa membuka semua halaman dan membaca data screener, arah market, alert, laporan perusahaan, dividen dan
  training.
- Asisten berita diam selama JARVIS bekerja dan berbicara, lalu jalan lagi setelah JARVIS selesai.

Sejak Fix16, JARVIS di HP ikut layar:
- Halaman atau tab yang Anda buka langsung ditanggapi JARVIS.
- Di halaman analisa, JARVIS membaca semua tab (BIAS, MTF, PLAN, NARASI, LEVEL, LAPORAN, BERITA, AI) dan
  mencocokkannya dengan arah market dan kalender ekonomi.
- JARVIS lalu menyimpan rencananya sendiri. Rencana itu tampil di tab PLAN sebagai RENCANA JARVIS, di atas skenario
  aplikasi.

Sejak Fix17:
- JARVIS bisa membuka tab apa pun yang diminta ("buka tab MTF", "lihat LAPORAN BBCA") dan menjelaskan isinya.
- JARVIS menyala sendiri setiap aplikasi dibuka; bisa dimatikan di pengaturannya.

1. **PASANG** (sekali, 5–20 menit, ±1–2 GB):
   - Mencari Python 3.11–3.13 (`py -3.12`, `-3.13`, `-3.11`, lalu `python`). Python tidak dipasang otomatis.
   - Mengunduh arsip `main` Mark LVII ke `%LOCALAPPDATA%\SharxInvest\jarvis\app` (commit tercatat dari arsip).
   - Membuat virtualenv khusus (`jarvis\venv`), menjalankan `setup.py` Mark LVII (dependensi + browser Playwright),
     lalu memeriksa modul dashboard.
   - **PERBARUI** mengulang langkah yang sama. File buatan Mark LVII atau pengguna (`config/api_keys.json` berisi
     Gemini key, memori, plugin) tidak disentuh; file yang dihapus di versi baru ikut dihapus.
2. **JALANKAN**: `venv\Scripts\python.exe main.py`, tanpa jendela konsol; HUD JARVIS tetap jendela sendiri. Pertama
   kali, tempel Gemini API key gratis ([aistudio.google.com/apikey](https://aistudio.google.com/apikey)) di layar setup
   HUD. Output tercatat di `logs/jarvis.log` dan log tab.
3. Dashboard Mark LVII (port 8000) tampil di tab begitu aktif. Tekan **Remote Control** di HUD, lalu ketik kode 8
   karakternya di **KODE REMOTE CONTROL**. Perangkat diingat sampai JARVIS dijalankan ulang.
4. **HENTIKAN** menutup jendela HUD (Mark LVII sempat menyimpan sesinya), lalu menghentikan prosesnya setelah 10 detik.
   JARVIS yang dijalankan dari tab ikut ditutup saat SHARX ditutup. JARVIS yang dijalankan di luar SHARX tetap
   terdeteksi dan panelnya tetap tampil.

5. **KONTROL HP** (opsional): PC ini menyuruh JARVIS di HP (SHARX Android Fix13 ke atas).
   - Di HP: tab JARVIS → KONTROL PC → centang "Izinkan PC mengontrol HP ini". HP menampilkan alamatnya (port 8010)
     dan kode sekali pakai.
   - Di PC: isi keduanya di **KONTROL HP** → PASANGKAN HP. Token disimpan di
     `jarvis\app\config\sharx_phone.json` (tidak terenkripsi, seperti Gemini key Mark LVII).
   - Perintah dari kotak **PERINTAH UNTUK HP** masuk ke percakapan JARVIS di HP, dan jawaban HP tampil di sini.
   - SHARX memasang plugin `phone_command` (`gateway/jarvis/sharx_phone.py`) ke folder `plugins` Mark LVII, sehingga
     JARVIS di PC juga bisa menyuruh HP lewat suara (aktif setelah JARVIS dijalankan ulang).
   - Arah sebaliknya (HP menyuruh PC) diatur di HP. JARVIS di HP sendiri berjalan tanpa PC; lihat
     [android-patch/README.md](android-patch/README.md#fix13fix14-jarvis-di-hp).

- **Keamanan**: `/api/jarvis/*` hanya menerima permintaan dari halaman SHARX di loopback (Host loopback, koneksi dari
  PC ini, header `X-Sharx-Action` untuk aksi), jadi situs lain tidak bisa memicu pemasangan atau menjalankan program.
  Dashboard Mark LVII sendiri terbuka di jaringan lokal (port 8000) dan dijaga kode pairing-nya. Lewat HTTP biasa
  perintahnya tidak dienkripsi di Wi-Fi (bawaan Mark LVII). HTTPS bisa diaktifkan di config Mark LVII, tetapi panelnya
  lalu tidak bisa tampil di tab (sertifikat buatan sendiri).
- **Diuji di server Linux ini** (bukan Windows):
  - Alur PASANG → JALANKAN → panel → kode → MUAT ULANG → HENTIKAN → JALANKAN diuji di Chromium dengan arsip Mark LVII
    tiruan.
  - Pemasangan nyata memakai arsip Mark LVII berstruktur GitHub (`git archive` commit `752ff61`) dan `setup.py` aslinya:
    selesai dalam 4 menit 40 detik, modul dashboard lengkap.
  - Unduhan langsung dari github.com diblokir proxy server ini (403), jadi belum diuji.
  - Jendela HUD dan Windows (CloseMainWindow, job object) belum dijalankan.
  - Panel dashboard Mark LVII asli (`dashboard/server.py` dari pemasangan nyata, tanpa HUD) tampil di tab.
  - KONTROL HP diuji terhadap server Python APK Fix13/Fix14: pairing (kode salah/benar/dipakai ulang), perintah dengan dan
    tanpa percakapan HP berjalan, plugin `phone_command` dijalankan dengan Python Mark LVII, HP yang melupakan PC, dan
    izin yang dimatikan.

## Strategi baru (institusional) & ⚙ PENGATURAN (v3.21.5)

Tombol **⚙ PENGATURAN** di bar atas berisi dua pengaturan:

- **Strategi trading**: **STRATEGI LAMA · SMC** (aturan SMC di bawah, untuk semua aset) atau **STRATEGI BARU ·
  INSTITUSIONAL** — semua teknik repo [karidasd/forex-institutional-scalper](https://github.com/karidasd/forex-institutional-scalper)
  (commit 5703d45, lisensi MIT menurut README-nya), dihitung ulang di engine SHARX (`engine/app/institutional.py`).
  Strategi baru berlaku untuk instrumen repo itu: **28 pair forex mayor & silang, emas (XAUUSD) dan perak (XAGUSD)**;
  saham, kripto dan aset lain tetap memakai SMC. Pilihan disimpan di folder data (`strategy.json`).
- **Berita**: *Tampilkan chart aset otomatis saat berita dianalisa* (ON/OFF, default ON). Pengaturan yang sama ada di
  panel asisten suara berita.

Yang dipakai strategi baru:

- **Tab PLAN** (aset yang dicakup): profil pasar (kekuatan 8 mata uang dari 28 pair H1 dan divergensi base vs quote, ADR
  14 hari dan persen terpakai, sesi & killzone UTC, tren D1/H4/H1), **setup day trade** dengan setiap konfluensi dan
  poinnya (arus dana ≤ 30, sweep likuiditas Asia / high-low kemarin 25, CHoCH M5 20, VWAP sesi 15, retest FVG 15,
  divergensi RSI 10, D1/H4/H1 searah +20 / lawan −30), grade A+/A/B, SL di balik wick sweep / swing ± 0,3 ATR,
  TP1 2R (50% ditutup), TP2 3,5R, BE di +1R; **scalper 6 gerbang** (news shield ±15 menit, spread ≤ 25% ATR M5, rezim
  M5, displacement + trigger M1, order flow, clean air ke dinding D1/W1) dengan TP1 1,8R / TP2 3R / BE 0,9R; dan
  **ukuran lot** untuk saldo & risiko %. Chart analisa menampilkan garis entry/SL/TP setup itu (tanpa setup: tanpa garis).
- **Training AI** (virtual trading, LIVE CHART, TRAINING LAB, training live 1 aset): metode **INSTITUSIONAL** = backtester
  repo di 15M — MTF TREND dan SESSION TARGET, entry di close candle sinyal, maksimal 1 trade/hari di jendela London
  07:00–10:30 & New York 12:30–15:00 UTC, BE di +1R, TP1 2R (50%), TP2 3,5R, tutup di harga pasar setelah 24 candle.
  Status **BREAK-EVEN** (0 R) dihitung sebagai trade, bukan menang. AI menyetel strategi × tiga mode break-even dari
  riset repo (+1R, hanya setelah TP1, tanpa BE), lalu TP1 1,8R dan di luar killzone pada pencarian lebih luas; setting
  baru dipakai hanya bila lebih baik di data out-of-sample. **Catatan tiap strategi disimpan terpisah**
  (`training.db` dan `training-institutional.db`): berpindah strategi tidak menghapus apa pun. Pair yang memakai strategi
  baru ditandai **INST** di papan akurasi, jurnal dan log upgrade.
- **JARVIS** di HP: alat `institutional_plan` dan rencana strategi baru di `market_analysis` bila strategi baru aktif.

Koreksi SHARX atas kode repo (mode `exact=True` mereproduksi repo untuk pengujian):
divergensi RSI ikut dihitung (repo membacanya dari kunci yang tidak pernah diisi); tren H1 di backtester dari candle H1
yang sudah tutup (repo memakai candle H1 yang belum tutup = melihat masa depan); candle yang menyentuh +1R dan stop
sekaligus dihitung stop (repo memindah stop ke entry dulu, rugi jadi 0R); tutup paksa setelah TP1 menyimpan setengah
posisi yang sudah ditutup; tanpa BE, stop sesudah TP1 = sisa posisi rugi 1R; trade yang masih berjalan di candle
terakhir tampil sebagai OPEN (repo berhenti 5 candle sebelum data habis); MTF TREND hanya trade bila pivot R1/S1 kemarin
sudah diketahui; lot dalam mata uang akun; Yahoo tidak memberi volume forex, jadi cek volume order flow dilaporkan
"tidak dicek". Candle D1/W1 strategi baru dijumlah dari candle intraday yang sama (seperti D1 MetaTrader di repo);
candle harian forex Yahoo disusun dari seri kutipan lain (high/low-nya beberapa pip berbeda dari candle intraday).

**Diuji**: kode repo dijalankan berdampingan dengan port SHARX (mode `exact`) pada data pasar yang direkam (10 pair untuk
day trade, scalper dan backtester; 28 pair + logam untuk kekuatan mata uang): 223.228 pengecekan — 5.319 trade
backtest (60.621 cek: entry, SL, TP1/TP2, status, hasil R, harga & waktu keluar, win rate, profit factor, drawdown,
ekspektasi), 605 setup day trade penuh (11.350 cek), scalper dan semua gerbangnya (121.383 cek), komponen profil &
konfluensi (29.874 cek) — **0 selisih**. Bisa diulang: `engine/tools/institutional_fixtures.py` merekam
data, `engine/tools/institutional_diff.py` membandingkan (butuh clone repo itu). Ditambah 20 unit test strategi baru (seluruh 188 tes engine lulus), 25 cek E2E desktop dan 19 cek E2E APK.

**Terukur** (backtester repo, setelan awal = setelan repo, 10 pair × ±60–80 hari data 15M Yahoo, 53.748 candle):
MTF TREND 94 trade, win 43,6% (17 BE), ekspektasi +0,113R, PF 1,33; SESSION TARGET 214 trade, win 30,8% (47 BE),
ekspektasi −0,049R, PF 0,89. Tanpa batas killzone MTF TREND 262 trade, win 44,3%, +0,134R. Emas hampir tidak pernah
trade di backtester repo: SL 8–50 pip dan range Asia 12–45 pip tidak diskalakan untuk emas (dibiarkan seperti repo).
Angka masa lalu, bukan jaminan — bukan saran investasi.

## Pembaca analisa berita & PERBANDINGAN STRATEGI (v3.21.6)

### Pembaca analisa berita di pop-up

Pilihannya ada di ⚙ PENGATURAN › BERITA dan di panel 🔊.

**JARVIS** (khusus aplikasi Android, default):
- JARVIS membacakan analisa di pop-up dengan suaranya sendiri lewat percakapan Gemini Live-nya. Suara TTS aplikasi
  tidak dipakai.
- Teks dikirim per bagian (±700 karakter) sebagai konten luar, dibungkus `EXTERNAL`. JARVIS membacanya kata per kata,
  tanpa tambahan.
- Selama bacaan, engine menolak setiap panggilan alat. Jadi isi berita tidak bisa menyuruh JARVIS bertindak.
- Pop-up tetap tampil selama dibacakan.
- ✕ / STOP SEMUA atau ketuk orb menghentikan bacaan seketika. Sisa suaranya tidak diteruskan ke HP.
- Bila Anda mengetik, berbicara atau membuka halaman, bacaan berhenti. Berita itu dibacakan ulang setelah percakapan.
- Bila percakapan JARVIS belum berjalan, JARVIS dinyalakan untuk membaca:
  - tanpa mikrofon dan tanpa salam;
  - tidak mengomentari halaman yang dibuka;
  - berhenti sendiri 45 detik setelah antrean berita kosong.
- Tanpa Gemini API key, suara TTS aplikasi yang membacakan sampai key diisi.
- Bila JARVIS gagal membacakan, analisa tetap tampil tanpa suara.
- Setiap bacaan memakai kuota Gemini Live akun Anda.

**SUARA TTS**: suara aplikasi seperti sebelumnya.

**TANPA SUARA**: pop-up tampil selama kira-kira waktu membacanya (±270 kata/menit), lalu lanjut ke berita berikutnya.

Di desktop hanya ada SUARA TTS dan TANPA SUARA. JARVIS di PC (Mark LVII) adalah program terpisah dan tidak menerima teks
untuk dibacakan.

Ikut diperbaiki di HP:
- Chart yang dibuka otomatis oleh asisten berita tidak lagi dianggap halaman yang dibuka Anda, juga bila asetnya baru
  ter-resolve beberapa detik kemudian. Dulu JARVIS mengomentarinya dan bacaan berita terpotong.
- Penanda halaman yang menunggu dari percakapan JARVIS sebelumnya kini dibatalkan saat percakapan berhenti.

### AI TRAINING › PERBANDINGAN STRATEGI

Tab ini membandingkan strategi lama (SMC) dan strategi baru (institusional) pada **candle 15M tertutup yang sama** dari
satu pair (28 forex, emas, perak). Tiap strategi memakai setelan aktifnya, hasil training AI.

- **Dua chart** yang bergeser dan zoom bersamaan:
  - atas, strategi lama: BOS/CHoCH, area FVG, kotak trade;
  - bawah, strategi baru: kotak trade, label BE dan WAKTU.
- **Statistik berdampingan**:
  - setup, trade terisi, trade per minggu;
  - win rate dengan batas bawahnya, ekspektasi, total R, profit factor, drawdown;
  - data uji (30% terakhir), BUY/SELL;
  - jarak SL (pip dan ×ATR), target TP1/TP2 (R), TP1 tercapai;
  - menunggu entry, lama posisi, entry di killzone, jurnal live.
- **Dampak ke chart**, dengan angka yang diukur di candle itu:
  - jumlah kotak trade dan garis struktur;
  - garis entry: limit di area FVG vs close candle sinyal;
  - lebar kotak merah (SL) dan hijau (target), panjang kotak;
  - break-even dan jam muncul.
- **Aturan tiap strategi**.
- **Posisi bersamaan**: saat satu strategi membuka posisi, apakah strategi lain sedang memegang posisi searah,
  berlawanan, atau tidak memegang apa pun.
- **Jurnal gabungan**, terbaru di atas. Klik satu baris untuk membawa kedua chart ke trade itu.

Statistiknya adalah simulasi kedua strategi di candle yang sama. Baris LIVE adalah jurnal trade virtual yang tercatat.
JARVIS di HP bisa membuka tab ini, misalnya "buka perbandingan strategi".

## Semua strategi repo karidasd (v3.21.7)

Sampai v3.21.6, STRATEGI BARU hanya memakai dua strategi dari `backtester.py` repo
[karidasd/forex-institutional-scalper](https://github.com/karidasd/forex-institutional-scalper): MTF TREND dan
SESSION TARGET. Repo itu punya tujuh strategi lain di skrip risetnya, plus satu simulasi scalper M1. Semuanya kini ada di
`engine/app/institutional.py`, masing-masing dengan aturan dan manajemen trade dari skripnya sendiri.

| Strategi | Skrip repo | Inti aturan |
|---|---|---|
| MTF TREND | backtester.py | EMA9/21 + ZLEMA20 searah tren H1 3 candle, ADX ≥ 18, sisi EMA200, pivot R1/S1; TP1 2R, TP2 3,5R |
| SESSION TARGET | backtester.py | sweep range Asia 12–45 pip lalu close kembali masuk; TP1 2R, TP2 3,5R |
| TREND FVG | test_trend_fvg.py | EMA20 > 50 > 200, sentuh EMA20 lalu close di sisi tren; SL 8–35 pip |
| MTF MOMENTUM | test_mtf_momentum.py | konsensus MTF 3 candle, ADX ≥ 18; TP1 1,8R, TP2 3,2R |
| H1 FLOW | test_h1_engine.py | candle H1: EMA20 > 50 > 200, pullback ke EMA20, RSI 45–68; SL 15–55 pip |
| SESSION RANGE | test_session_target.py | sweep range Asia 12–40 pip; satu target di sisi lain range |
| ULTIMATE | test_ultimate.py | EMA9 > 21 > 50 > 200, sentuh EMA21; kunci +0,2R di +0,8R lalu trailing EMA21 |
| OPTIMIZED | test_loss_fixes.py | konsensus MTF + EMA200; SL 12–45 pip, BE +0,85R |
| SNIPER | optimize_test.py | sweep range Asia yang ditolak (wick ≥ 30%) dekat EMA200 / RSI ekstrem |
| Scalper M1 | test_3_be_modes.py | M1/M5/M15, SL 3–6 pip, TP1 1,8R, TP2 3R, BE setelah TP1 |

- **Training AI** mencoba ke-9 strategi 15M untuk tiap pair dan memakai yang terbaik di data out-of-sample, dengan aturan
  seketat sebelumnya. Setelan strategi baru yang dibuat sebelum v3.21.7 dievaluasi ulang lebih dulu.
- **PERBANDINGAN STRATEGI** punya tabel **SEMUA STRATEGI REPO**: ke-9 strategi pada candle yang sama, plus scalper M1.
  - AKTIF = yang dipakai training untuk pair itu; DI CHART = yang digambar.
  - TAMPILKAN menggambar strategi lain di chart bawah dengan setelan bawaan repo. Pilihan itu tetap saat pair diganti.
  - TAMPILKAN di baris AKTIF kembali mengikuti training.
- **Diuji identik** dengan skrip repo (mode `exact`, `engine/tools/institutional_diff.py` bagian `research` dan
  `scalpbt`), 0 selisih:
  - 51.190 pengecekan ke-7 strategi riset (4.352 trade);
  - 1.860 pengecekan scalper M1 (124 potongan hari × 3 mode break-even).
- **Koreksi SHARX** (mode normal):
  - filter H1/M5/M15 dari candle yang sudah tutup;
  - candle yang menyentuh level BE dan stop sekaligus dihitung stop;
  - tutup paksa setelah TP1 menyimpan setengah yang sudah ditutup;
  - trailing ULTIMATE hanya mengencang, mulai candle berikutnya;
  - trade yang masih berjalan di akhir data tetap terbuka (skrip membuangnya).
- **Chart**: keluar lewat trailing stop ULTIMATE berlabel TRAIL, posisi yang SL-nya sudah dikunci berlabel OPEN · LOCK.
- **Diuji**: 212 tes engine lulus. E2E desktop 40 cek lulus (tabel strategi, TAMPILKAN, pilihan tetap saat pair diganti,
  kembali ke AKTIF). E2E APK 14 cek dan regresi JARVIS strategi baru 19 cek lulus. Belum diuji di HP sungguhan.

**Terukur** (mode SHARX, 10 pair, data 15M Yahoo 7 Sep – 27 Nov 2026, 53.748 candle, spread 1,2 pip):

| Strategi | Trade | Win | Ekspektasi | Total |
|---|---|---|---|---|
| H1 FLOW | 204 | 33,3% | +0,109R | +22,1R |
| MTF TREND | 94 | 43,6% | +0,113R | +10,7R |
| OPTIMIZED | 246 | 35,4% | +0,049R | +12,1R |
| MTF MOMENTUM | 158 | 31,6% | +0,026R | +4,1R |
| SNIPER | 113 | 30,1% | −0,016R | −1,8R |
| SESSION TARGET | 214 | 30,8% | −0,049R | −10,6R |
| ULTIMATE | 344 | 53,2% | −0,069R | −23,6R |
| TREND FVG | 369 | 30,1% | −0,112R | −41,4R |
| SESSION RANGE | 81 | 17,3% | −0,176R | −14,2R |
| Scalper M1 (BE setelah TP1) | 280 | 26,4% | −0,322R | −90,2R |

Scalper M1 memakai candle M1 19–27 Nov 2026:
- EURUSD, GBPUSD, AUDUSD dan NZDUSD tidak punya trade: candle M1 Yahoo untuk pair itu datar (high = low, satu harga per
  menit). Tabel di aplikasi menyebutkan alasan ini.
- Emas dan perak 193 trade (−0,53R dan −0,38R per trade); empat pair forex lainnya 87 trade, −0,02R per trade.

**Tidak bisa diambil** dari repo:
- `backtest_today_scalper.py` dan `compare_breakeven.py` gagal di repo itu sendiri: keduanya mengimpor `compute_adx`
  yang tidak ada di `scalper_engine.py`.
- JUDAS SWING hanya disebut namanya.
- Strategi B dan C di `test_trend_fvg.py` hanya dideskripsikan, tanpa kode.
- Klaim win rate 48–62% di README repo (skor konfluensi ≥ 55) tidak pernah di-backtest di repo itu.

Kenapa strategi lama terlihat lebih bagus di v3.21.6: training hanya bisa memilih MTF TREND atau SESSION TARGET. Di
EURUSD 15M (16 Sep – 30 Nov 2026), SMC lama 52 trade, win 57,7%, +0,089R per trade (data uji −0,306R); MTF TREND 14
trade, −0,10R. Pada candle yang sama H1 FLOW 23 trade, win 47,8%, +0,497R per trade (data uji 7 trade, +0,49R). Portnya
sendiri tepat (0 selisih dengan skrip repo). Sampel per pair kecil; angka masa lalu, bukan jaminan, bukan saran investasi.

## STRATEGI AI, JARVIS selalu tersambung & angka sebagai kata (v3.22.0)

### STRATEGI AI · gerbang win rate 80%

Pilihan ketiga di ⚙ PENGATURAN, untuk semua aset dan timeframe (`engine/app/ai_strategy.py`, metode training `ai`).

- **Setup**: hanya searah tren (di atas/bawah EMA200 dengan EMA50 searah, volatilitas normal), dan hanya pullback yang
  sudah terlalu jauh melawan tren:
  - RSI(2) di bawah 5 / 10 (jual: di atas 95 / 90);
  - candle menembus Bollinger 2–2,5σ lalu close kembali di dalam;
  - harga menyentuh EMA20 lalu close kembali di sisi tren;
  - low/high 20 candle disapu lalu ditolak.
- **Order**: limit 0,2 × ATR dari close candle sinyal, berlaku 3 candle. Target kecil (0,4–1 × ATR) dan stop lebih lebar
  (1,5–3,5 × ATR) diukur dari harga yang dibayar; ditutup di harga pasar setelah batas waktunya.
- **Biaya ikut dihitung**: forex 1–1,8 pip, emas $0,30, perak $0,03, kripto 0,1%, saham AS 0,04%, saham IDX 0,35% per
  transaksi pulang-pergi (perkiraan akun ritel). Setup yang targetnya sebagian besar habis untuk biaya tidak diambil.
- **Evolusi**: training menyetel setup, ambang, target dan stop per aset & timeframe (24 → 54 setelan), memilih di data
  validasi (55–75% riwayat) dan melaporkan data uji (25% terakhir) yang tidak dipakai memilih.
- **Gerbang 80%**: setelan diperdagangkan hanya bila win rate ≥ 80% di validasi **dan** di uji (uji ≥ 10 trade, batas
  bawah Wilson ≥ 70%, ekspektasi positif setelah biaya). Yang belum lolos berstatus BELAJAR: dicatat, tidak
  diperdagangkan.
- **Penjaga live**: bila 10 atau lebih dari 20 trade live terakhir setelan itu di bawah 80%, aset DIJEDA dan
  dievolusi lebih dulu.
- **AI TRAINING › STRATEGI AI**: status tiap aset & timeframe (AKTIF / DIJEDA / BELAJAR), data uji, validasi, live, dan
  tombol EVOLUSI. TRAINING LAB dan LIVE CHART juga punya metode STRATEGI AI.
- **JARVIS di HP**: alat `ai_strategy` dan `upgrade_ai_strategy`, visi strategi ini di prompt-nya, dan pengawas yang
  memberi tahu JARVIS bila ada aset yang baru dijeda. JARVIS lalu mengevolusinya sendiri dan melaporkan hasilnya,
  tetap dengan angka apa adanya dan tanpa menjanjikan win rate.

**Terukur** (39 pasangan aset & timeframe, data Yahoo, setelah biaya):
- Riwayat penuh: 4 lolos gerbang — AUDUSD 4H 91,7%, BTCUSD 1D 94,4%, SOLUSD 4H 93,8%, SPY 1D 86,7% di data uji, semuanya
  dengan ekspektasi positif.
- Uji di data yang belum pernah dilihat (setelan dipilih pada 80% riwayat pertama, lalu diperdagangkan pada 20%
  terakhir): 4 setelan yang lolos menang 92,4% dari 66 trade, +0,068R per trade.
- Gerbang yang hanya memakai data uji (tanpa validasi) turun ke 81,6% dan −0,017R di data baru. Karena itu dua-duanya
  diwajibkan.
- Tidak ada yang bisa menjamin win rate ke depan: gerbang dan penjaga live membatasi strategi ini pada aset yang
  terbukti, dan menghentikan aset yang turun di bawah 80%. Sampel per aset kecil; ini bukan saran investasi.

### JARVIS di HP

- **Angka dibaca sebagai kata** (`engine/app/spoken.py`, dipakai JARVIS, suara Android dan suara desktop): 5.000 → lima
  ribu, Rp 50.000 → lima puluh ribu rupiah, $50 → lima puluh dolar, 1,0850 → satu koma nol delapan lima nol, 1,25% →
  satu koma dua lima persen, 1:2 → satu banding dua, 07:00 → pukul tujuh, 5M → lima menit, 4H → empat jam, 1D → satu
  hari. Teks Indonesia dan Inggris, format angka sesuai bahasanya.
- **Selalu tersambung**:
  - sesi Gemini tidak ikut mati saat aplikasi ke latar belakang atau halaman dimuat ulang (halaman menyambung lagi ke
    sesi yang sama, tanpa salam ulang);
  - bila Gemini putus atau menolak sementara, engine terus mencoba dengan handle resumption (jeda 0,5 s sampai 30 s);
  - goAway server dipindahkan ke koneksi baru tanpa terlihat;
  - sesi yang dinyalakan untuk membaca berita tidak lagi mati 45 detik kemudian.
- **Suara tanpa putus**: pemutar dengan buffer 0,3 detik yang membesar setelah ada jeda, latensi mode `playback`, dan
  mikrofon tetap dijeda sepanjang jawaban JARVIS (di mode speaker), supaya suaranya sendiri tidak memotong jawaban.
- **Suara bergaya JARVIS film**: suara bawaan Gemini (pilihan baru: Iapetus, Algieba, Sadaltager, Schedar, Rasalgethi,
  Alnilam, Gacrux, dll.), gaya bicara pelayan AI yang tenang, presisi dan sedikit humor kering (memanggil "Tuan"), dan
  efek suara halus (kejernihan + gema ruang). Bukan tiruan suara aktor. Mengganti suara langsung menyambung ulang sesi.

## GOD'S EYE VIEW (v3.23.2)

Tab **GOD'S EYE** menjalankan [**God's Eye View**](https://github.com/bilawalsidhu/gods-eye-view) (© 2026 Bilawal Sidhu,
lisensi MIT): globe 3D dunia nyata dari sinyal publik (pesawat, kapal, satelit, cuaca, kamera publik, radio, citra
Sentinel-2, transit, SDR) dengan asisten suara/chat AI, MCP server, Director Mode, tampilan CRT/NVG/FLIR/Noir, kokpit,
dan lainnya.

Supaya fiturnya **100% sama**, SHARX tidak menyalin atau menulis ulang God's Eye View. Tombol PASANG mengunduh
repositori resminya dan menjalankannya **tanpa modifikasi**, persis langkah README-nya (`npm ci`, `npm run doctor`,
`npm run dev`). Semua fitur, tombol, dan pengaturan adalah milik God's Eye View sendiri, dan PERBARUI mengikuti versi
terbarunya. God's Eye View™ adalah merek dagang Metaversity LLC, dipakai berdasarkan lisensi oleh Halfpixel, Inc.;
SHARX tidak berafiliasi dengan proyek itu. Data tiap lapisan mengikuti ketentuan sumbernya (DATA_SOURCES.md proyeknya).
Menurut proyeknya sendiri, data bisa tertunda, tidak lengkap, atau salah: **jangan dipakai untuk keputusan
investasi**, navigasi, atau keadaan darurat.

1. **PASANG** (sekali, butuh **Node.js 24 LTS**, 24.14 ke atas, atau 26):
   - Node.js dicari di PATH dan folder pemasangan standar, lalu dinilai dengan aturan `npm run doctor` God's Eye View
     (24.14+ dan 26 didukung, 25 diperingatkan, di bawah 24.14 ditolak sebelum mengunduh apa pun). SHARX **tidak**
     memasang Node.js sendiri: tab memberi tautan ke [nodejs.org](https://nodejs.org/). Versi di bawah 24.22.1
     (atau 26.12.1) diberi saran pembaruan keamanan, seperti README God's Eye View.
   - Mengunduh arsip `main` repositori resmi ke `%LOCALAPPDATA%\SharxInvest\godseye\app` (±60 MB, commit tercatat).
   - `npm ci` (dependensi persis dari package-lock, ±500 MB; unduhan Chrome milik Puppeteer dilewati seperti image Docker
     proyeknya, karena hanya dipakai skrip QA-nya), lalu `npm run doctor` harus melaporkan "Ready".
   - **PERBARUI** mengulang langkah yang sama. Key (`.env`, disimpan dari panel POWER UP), cache (`.gev-cache`) dan log
     (`.gev-logs`) tidak disentuh; file yang dihapus di versi baru ikut dihapus. Arsip unduhan dan salinan sementaranya
     tidak tertinggal, juga saat pemasangan gagal, ditolak atau dibatalkan (sama untuk JARVIS).
2. **JALANKAN**: `npm run dev -- --host 127.0.0.1 --port 4173 --strictPort` (cara README-nya; hanya PC ini). Output
   tercatat di `logs/godseye.log` dan log tab.
3. **Tampilan**: God's Eye View sengaja menolak ditampilkan di dalam halaman web lain (`X-Frame-Options: DENY`,
   `frame-ancestors 'none'`), dan mode embed resminya hanya menampilkan globe tanpa panel. Karena itu jendela SHARX
   menampilkannya di **WebView2 tersendiri** yang menutupi area tab, sebagai halaman penuh seperti tab browser, bukan
   iframe. Perlindungan itu tidak diakali. Tampilan ini mengikuti ukuran dan zoom jendela, disembunyikan sementara saat
   dialog/menu SHARX menutupinya atau saat pindah tab, dan muncul lagi tanpa memuat ulang. Tautan keluar terbuka di
   browser bawaan; izin mikrofon (GEV MIC), lokasi, dan clipboard ditanyakan lewat dialog izin WebView2 seperti di
   browser. **BROWSER ↗** membuka server yang sama di Chrome/Edge, misalnya untuk SDR lewat USB atau bila tampilan
   terasa berat (saran README-nya untuk tampilan tertanam). Di mode browser (`start-browser`) tab memberi tombol
   **BUKA GOD'S EYE VIEW** ke tab sendiri.
4. **Key** (opsional; tanpa key sudah jalan: citra Esri, pesawat, satelit, gempa, cuaca, kamera publik, radio): klik
   chip **POWER UP** di pojok kanan bawah God's Eye View → Provider Settings → SAVE KEYS. Key ditulis God's Eye View ke
   `.env` foldernya sendiri dan tidak pernah dikirim ke SHARX.
5. **BAGIKAN DI JARINGAN LOKAL**, opsional, mati secara bawaan: God's Eye View dijalankan ulang dengan `--host 0.0.0.0`
   (cara "Sharing an instance" README-nya). Sebelum aktif, peringatan resminya ditampilkan dan harus dikonfirmasi:
   server yang terlihat di jaringan lokal meminjamkan API key Anda kepada siapa pun yang menjangkaunya, jadi pasang
   kuota/anggaran di penyedia key. Provider Settings tetap hanya menjawab PC ini (aturan God's Eye View). Tab
   menampilkan alamatnya di jaringan lokal. Windows bisa meminta izin firewall untuk Node.js; pilih jaringan Private.
   HP tidak memakainya: SHARX Android menjalankan God's Eye View sendiri.
6. God's Eye View yang dijalankan dari tab ikut ditutup saat SHARX ditutup (job object yang sama dengan engine).
   God's Eye View yang sudah berjalan di luar SHARX di port 4173 terdeteksi dan tetap tampil.

**HP Android (Fix24, tanpa PC)**: HP menjalankan God's Eye View sendiri, dengan langkah yang sama: arsip resmi,
`npm ci`, pemeriksaan resminya, lalu servernya di `127.0.0.1:4173`. Android hanya menjalankan program yang ada di dalam
APK, jadi APK membawa **Node.js 24.22.3** (paket `nodejs-lts` Termux untuk Android; tanda tangan dan SHA-256-nya dicek
seperti apt) dan **esbuild 0.25.12** (biner Android resmi).
- **Tampil di dalam tab**, seperti di desktop: aplikasi meletakkan WebView God's Eye View tepat di atas area kanan tab
  (halaman penuh `127.0.0.1:4173`, bukan iframe; perlindungan pembingkaiannya tidak diakali). Ia mengikuti zoom A−/A+,
  zoom cubit dan ☰, dan disembunyikan tanpa dimuat ulang saat pindah tab, saat aplikasi ke latar belakang, atau saat menu
  SHARX menutupinya. **⛶ LAYAR PENUH** memenuhi layar (**⤡ KEMBALI KE TAB** atau tombol Kembali untuk kembali).
- **GEV MIC**: sebelum Fix24 mikrofon WebView gagal (NotReadableError), karena WebView Android hanya membuka mikrofon
  untuk aplikasi yang mendeklarasikan izin `MODIFY_AUDIO_SETTINGS`; Fix24 menambahkannya. GEV MIC butuh key suara di
  God's Eye View sendiri: OpenAI (bawaan) atau Gemini (POWER UP → GEMINI → SAVE KEYS, lalu pilih Gemini di kartu suara;
  key Gemini yang sama dengan JARVIS boleh dipakai, SHARX tidak menyalinnya sendiri). Selama GEV MIC merekam, mikrofon
  JARVIS dipinjamkan (satu perekam sekaligus) dan JARVIS mendengar lagi setelahnya.
- Bila Android menghentikan proses tampilan web (globe 3D bisa menghabiskan memori HP), SHARX tidak ikut tertutup:
  halamannya dimuat ulang dan God's Eye View menunggu ⟳ MUAT ULANG.
- **CHROME ↗** membuka server yang sama di Chrome untuk yang tidak ada di WebView aplikasi (SDR lewat USB, izin lokasi,
  simpan file ekspor). JARVIS di HP bisa membuka tab ini ("buka God's Eye"). Hanya untuk HP ARM64. PASANG mengunduh
  ±160 MB dan memakai ±770 MB penyimpanan aplikasi.
- Diuji di Android 9 ARM64 yang diemulasikan (Fix23) dan di Chromium (penempatan tampilan Fix24), **belum di HP
  sungguhan**. Rincian, hasil uji dan batasannya ada di
  [android-patch/README.md](android-patch/README.md#fix24-gods-eye-view-di-dalam-tab-dan-gev-mic). Cara Fix22 (membuka
  God's Eye View dari PC lewat Wi-Fi) dan layar penuh Fix23 sudah diganti cara ini.

**Diuji di server Linux ini** (bukan Windows):
- God's Eye View asli (commit `a9bd09a`, v0.3.0) dipasang dari tab memakai Node.js 24.23.0. Arsipnya dibuat dengan
  `git archive` dari klon resmi, karena unduhan arsip GitHub diblokir proxy server ini (403). Hasilnya: `npm ci` 231
  paket dalam ±11 detik, `npm run doctor` "Ready", server Vite siap ±1,3 detik, dan halaman God's Eye View lengkap di
  Chromium (DATA LAYERS, UTILITIES, AUTHORING, VISUAL, CONTEXT, POWER UP, CHAT, STORIES) tanpa error.
- 37 cek E2E tab desktop: mode browser, protokol tampilan jendela (dengan host tiruan: posisi dalam piksel perangkat,
  sembunyi saat dialog/pindah tab, toast tidak menyembunyikan, MUAT ULANG), berbagi LAN (alamatnya, Provider Settings
  menolak perangkat lain, kembali ke PC saja), HENTIKAN/PERBARUI/JALANKAN, `.env` tetap setelah PERBARUI.
- Node.js 22 ditolak sebelum mengunduh. Regresi JARVIS setelah kodenya berbagi helper dengan GOD'S EYE: pasang,
  jalankan, perbarui (file usang dihapus), arsip salah, path berbahaya, HTTP 404, dan permintaan dari situs lain ditolak.
  v3.23.1: setelah arsip salah, path berbahaya dan HTTP 404, folder JARVIS dan GOD'S EYE tidak menyimpan `download.zip`
  atau salinan sementara lagi (sebelumnya tertinggal).
- v3.23.2: protokol tampilan jendela diuji ulang setelah kodenya dipakai bersama HP (15 cek: hello/ok, posisi dalam
  piksel perangkat, dialog, toast, ☰, pindah tab, MUAT ULANG, laporan gagal muat, jendela lama tanpa jawaban).
- Kode jendela desktop (WebView2 kedua) dan `GodsEyeHooks.java` hanya dikompilasi; belum dijalankan di Windows / HP
  sungguhan. Uji GOD'S EYE di HP: lihat android-patch/README.md (Fix23, Fix24).

## Virtual trading & upgrade SMC otomatis (AI Training)

Setiap aset inti (TF 15M/1H/4H/1D) dan seluruh universe (TF 1D) dipantau. Strategi (kausal — hanya memakai bar
sampai saat itu) — **aturan SMC BOS/CHoCH → area BUY/SELL, tanpa skip**: setiap BOS atau CHoCH, baik **swing
(besar)** maupun **internal (kecil)**, langsung menjadi setup ke arah break-nya — bullish = **AREA BUY**, bearish =
**AREA SELL**. Area = **FVG** di leg yang mematahkan struktur (FVG yang sudah tertutup sebelum break tidak dipakai);
bila leg tidak punya FVG terbuka, area = order block leg itu. Entry limit di area (tengah), **stop di ATR band**:
low area − k × ATR(14) untuk BUY, high area + k × ATR untuk SELL (k default 3), **TP1 = puncak BOS/CHoCH** (high tertinggi leg bullish / low terendah leg bearish) dan **TP2 = lanjutan** di luar
puncak (0,618 atau 1× panjang leg). Di TP1 50% ditutup dan stop pindah ke entry; sisanya ke TP2. Selama belum entry,
TP1 ikut puncak baru bila leg masih berlanjut. Tidak ada break yang dilewati — reward kecil pun tetap diambil.

- **Stop loss = ujung tanda merah** (v3.16): trade hanya selesai di **SL** (harga menyentuh garis stop), **TP2**, atau
  **BE** (setelah TP1, sisa posisi kembali ke entry). Tidak ada lagi penutupan paksa setelah 60 candle — itu yang dulu
  membuat trade "selesai merah" padahal harga belum sampai ujung zona merah (2.653 dari 16.371 trade v3.15). Di chart,
  zona merah berakhir saat TP1 kena, lalu garis putus-putus merah di entry menunjukkan SL yang sudah pindah ke BE;
  titik di ujung kotak menandai harga keluar sebenarnya (merah = SL, putih = BE, hijau = TP). Trade live yang lebih
  lama dari jendela candle analisa dilanjutkan dari posisinya terakhir (termasuk status TP1).
- **Stop ATR band** (konvensi indikator "ATR Stop Loss Finder": low − k × ATR / high + k × ATR, dihitung dari tepi
  area entry). Terukur (57 aset × 15M/1H/4H/1D, tanpa batas waktu): k = 1 → win 35,4% (+0,008R); 1,5 → 42,4%
  (+0,021R); 2 → 47,8% (+0,029R); 2,5 → 51,8% (+0,025R); **3 → 55,9% (+0,031R, default)**; 3,5 → 59,0% (+0,030R).
  Pembanding v3.15 (stop di asal leg, tutup paksa 60 candle): 46,5% (+0,044R). Stop lebih lebar menaikkan win rate
  tetapi risiko per trade dalam uang juga lebih besar. AI menyetel k per aset (1,5–4).
- **BALANCE & LOT** (LIVE CHART dan TRAINING LAB): isi saldo awal dan lot per trade → setiap trade menampilkan hasil
  dalam uang (mis. *TP +1,65R ✔ +$365,59*) dan ringkasan AKUN: saldo awal → akhir, profit, max drawdown, risiko
  rata-rata per trade, dan peringatan bila akun habis. Uang = R × jarak stop × lot × ukuran kontrak × kurs. Ukuran 1
  lot: forex 100.000 unit mata uang dasar, XAUUSD 100 oz, XAGUSD 5.000 oz, minyak 1.000 barel, saham AS & IDX 100
  lembar, kripto 1 koin, indeks 1 per poin; komoditas pertanian dikutip dalam sen. Akun dalam USD (saham IDX: Rupiah);
  pasangan dengan USD di depan (USDJPY) dikonversi dengan harga keluar, pasangan silang (EURGBP, EURJPY) dengan kurs
  harian terbaru — perkiraan. Saldo & lot tersimpan per pengguna (per pasar) dan sama di kedua tab.

- **Aturan dikunci**: AI/tuner hanya menyetel *cara* (panjang pivot, entry di tengah/tepi area, jarak stop, jarak TP2,
  kedaluwarsa), tidak pernah *memilih* break — tidak ada filter yang melewati BOS/CHoCH. Setting versi lama yang
  melewati break (filter tren, premium/discount, reward minimal, satu skala saja, konfluensi, TF tinggi) atau memakai
  target lain tidak dipakai lagi; aset itu kembali ke aturan ini lalu dilatih ulang.
- **Hasil terukur aturan ini** (57 aset inti × 15M/1H/4H/1D, 1,33 juta candle, tanpa tuning): aturan lama (order
  block, 1 target) 5.264 trade, win 30,5%, +0,043R/trade; v3.11 (FVG wajib, reward ≥ 1:1) 17.035 trade, win 42,9%,
  +0,007R; **v3.12 semua BOS/CHoCH tanpa skip 48.895 trade, win 41,4%, +0,060R**; dengan stop 1,0 ATR win 50,0%,
  +0,028R. Sekitar separuh area tidak pernah disentuh harga lagi (tanpa entry). Aturan ini sendiri **tidak**
  menghasilkan 99%. Mode presisi dan EXPERT menilai aset/trade mana yang terbukti, tanpa menghapus area dari chart.

- **Metode CHART PATTERN** (v3.17, pilih **METODE: SMC / CHART PATTERN** di LIVE CHART dan TRAINING LAB). Pola klasik
  dibaca dari zigzag pivot yang sudah terkonfirmasi (tanpa look-ahead): **double top/bottom, head & shoulders (dan
  inverse), segitiga ascending/descending/symmetrical, rectangle, rising/falling wedge, bull/bear flag**. Ukuran
  minimal pola 2× ATR (tiang flag 3,5× ATR), toleransi "sama tinggi" dalam ATR.
  - **Cara membaca breakout (v3.19)**: titik pola dari **zigzag ATR** — swing high/low diakui begitu harga berbalik
    ≥ 2 × ATR darinya (dulu pivot baru diakui 8 candle kemudian, sehingga 51% breakout terbaca terlambat). **Breakout =
    close pertama yang menembus garis ≥ 0,25 × ATR** (tembusan tipis diabaikan) dan **sah bila close candle berikutnya
    tetap di luar garis** — breakout yang langsung close kembali ke dalam pola adalah breakout palsu dan tidak ditrading
    (rujukan: Bulkowski — breakout = harga menembus garis pola; konvensi trader — konfirmasi dengan close, margin, dan
    candle berikutnya tidak kembali ke dalam). Pola yang garisnya sudah tertembus sebelum pola bisa dikenali dibuang.
    Diagnosis sebelum perbaikan (53.004 breakout): breakout yang langsung close kembali ke dalam → win 35,6% (−0,267R)
    vs 59,3% (+0,128R); tembusan < 0,25 ATR → win 46,8% vs 58,3%. Sinyal muncul di candle konfirmasi; SL tetap dari
    candle breakout.
  - **Entry (v3.18) = tunggu RETEST**: setelah close menembus garis pola (neckline / batas), limit order dipasang di
    garis yang ditembus dan terisi saat harga kembali menyentuhnya; untuk garis miring (segitiga, wedge, flag) limit
    mengikuti posisi garis di setiap candle. Batal bila harga sampai TP1 lebih dulu, close menembus SL, garis melewati
    SL, atau tidak ada retest dalam 30 candle. Pilihan **ENTRY CLOSE KONFIRMASI** = langsung di close candle yang
    mengkonfirmasi breakout (candle setelah candle breakout).
  - **Target = measured move** (aturan ukur T. Bulkowski, thepatternsite.com): tinggi pola diproyeksikan dari breakout.
    **TP2 = 100% tinggi pola** (target buku teks), **TP1 = porsi tinggi yang menurut data Bulkowski benar-benar
    tercapai**, dari titik dasar yang ia pakai — 50% posisi ditutup di TP1 lalu SL ke entry. Porsi TP1: double top 43%
    (dari valley), double bottom 65% (dari puncak tengah), H&S top 51%, inverse H&S 71%, segitiga ascending naik 70% /
    turun 44%, descending naik 64% / turun 50%, symmetrical naik 58% / turun 36%, rectangle naik 78% / turun 54%,
    falling wedge naik 62% / turun 29%, rising wedge naik 63% / turun 32%, flag 46% dari panjang tiang. Tinggi:
    puncak − neckline (H&S), puncak − valley (double), lebar awal (segitiga, wedge, rectangle), panjang tiang (flag).
  - **Stop loss (v3.18) = ATR band candle breakout**: low candle breakout − k × ATR untuk BUY, high candle breakout +
    k × ATR untuk SELL (k default 2). v3.17 memakai titik invalidasi pola + 0,5 × ATR.
  - **TP1 / TP2 pakai centang** (di sebelah BALANCE/LOT, berlaku untuk SMC dan chart pattern): dua-duanya = 50% di TP1,
    SL ke entry, sisa ke TP2; hanya TP1 atau hanya TP2 = seluruh posisi ditutup di target itu (chart hanya menampilkan
    target yang dipakai). Di LIVE CHART trade langsung disimulasikan ulang; di TRAINING LAB berlaku untuk training
    berikutnya. Jurnal live AI tetap TP1 + TP2.
  - Kotak info TRAINING LIVE / REPLAY tampil di panel kiri (di atas KURVA EKUITAS VIRTUAL), tidak menutupi chart.
  - Satu posisi sekaligus, tanpa batas waktu, BALANCE & LOT, replay dan training live berlaku sama. Pola digambar di
    chart (garis cyan = titik pola, oranye putus-putus = neckline/batas); pola yang tidak jadi trade tampil redup.
    Statistik per pola tampil di bawah chart. Setting yang dipelajari AI dan jurnal live tetap milik mode SMC; hasil
    training live mode pola tidak disimpan sebagai setting aset.
  - **Terukur** (57 aset inti × 15M/1H/4H/1D, setting default): **16.999 trade, win 56,2%, +0,051R per trade** (SMC
    v3.16: win 55,9%, +0,031R). Per pola, win (trade, R/trade): double top turun 80,1% (362, −0,009R), double bottom
    naik 77,6% (392, +0,100R), falling wedge turun 80,6% (480, −0,032R), rising wedge naik 72,7% (644, +0,075R),
    H&S 63,4% (642, −0,034R), inverse H&S 58,5% (655, +0,073R), rising wedge turun 61,3% (2.990, −0,040R), falling
    wedge naik 47,3% (2.751, +0,127R), bull flag 62,7% (67, +0,216R). Varian: entry retest 42,1% (−0,009R); SL +0,25
    ATR 55,0% (+0,065R); SL +1 ATR 58,8% (+0,036R); hanya TP 100% 38,0% (+0,054R); hanya TP % Bulkowski 57,3%
    (+0,045R). Win rate tinggi beberapa pola datang dari TP1 yang dekat — lihat kolom R.
  - **Terukur v3.18** (57 aset × 15M/1H/4H/1D, SL ATR band candle breakout): **entry retest, k 2 (default): 15.135
    trade, win 37,1%, +0,051R**; retest k 1,5: 33,0% (+0,010R); k 1: 27,7% (+0,013R); k 3: 43,5% (−0,012R); retest
    hanya TP1: 33,6% (+0,001R); hanya TP2: 22,7% (+0,013R). **Entry close breakout** dengan SL yang sama: k 1 →
    44,1% (+0,100R), k 1,5 → 48,9% (+0,076R), k 2 → 52,1% (+0,055R). Di data ini menunggu retest menurunkan win rate:
    breakout terkuat sering tidak pernah retest (±14.500 setup batal karena harga lebih dulu ke TP1), sehingga yang
    terisi justru breakout yang lebih lemah.
  - **Terukur v3.19** (breakout dibaca dengan aturan di atas, 57 aset × 15M/1H/4H/1D): **entry retest, SL band 2:
    15.123 trade, win 42,0%, +0,011R** (v3.18: 37,1%, +0,051R); **entry close konfirmasi, SL band 2: 24.322 trade,
    win 64,1%, +0,039R** (v3.18 close: 52,1%, +0,055R); close band 1: 56,5% (+0,059R); close band 1,5: 60,8%
    (+0,045R); close band 2 hanya TP1: 64,8% (+0,032R), hanya TP2: 45,7% (+0,025R). Per pola (close, band 2): falling
    wedge turun 85,4%, double top 80,9%, bull flag 77,4%, bear flag 78,3%, rising wedge turun 74,7%, double bottom
    72,5%, inverse H&S 61,6% (+0,103R), symmetrical triangle naik 39,0% (+0,185R). Win rate naik, profit per trade
    sedikit turun karena entry baru setelah konfirmasi.
  - **Batas apex segitiga & wedge (v3.20)**: segitiga (ascending, descending, symmetrical) dan wedge harus breakout
    **sebelum 3/4 jalan dari titik pertama pola ke apex** (titik temu kedua garis). Ini aturan klasik Edwards & Magee /
    Murphy: breakout yang baik terjadi antara 1/2 dan 3/4 jalan, lewat dari itu pola kehilangan tenaga. Data Bulkowski
    sejalan: rata-rata breakout segitiga di 64–74% jalan ke apex, dan harga cenderung berbalik saat sampai apex. Close
    di luar garis pada 1/4 terakhir bukan breakout, dan polanya dibuang. Diagnosis (entry close, 57 aset × 4 TF, tanpa
    satu-posisi): breakout di 1/4 terakhir win 50,2% (symmetrical triangle naik 40,8%) vs 68,2% sebelum 3/4. Dulu 90%
    symmetrical triangle breakout di 1/4 terakhir, dan itulah asal win 39%. Breakout terlambat itu membayar lebih besar
    saat menang (+0,060R vs +0,020R per trade) karena targetnya diukur dari ujung lebar pola yang jauh. Tinggi
    Bulkowski (puncak tertinggi − lembah terendah) juga diuji untuk segitiga, tetapi tidak menaikkan win rate, jadi
    tinggi pola tidak diubah.
  - **Terukur v3.20** (57 aset × 15M/1H/4H/1D, satu posisi, SL band 2): **entry close konfirmasi 24.550 trade, win
    68,1%, +0,029R/trade, total +717R** (v3.19: 64,1%, +0,039R, +938R); **entry retest 14.097 trade, win 44,7%,
    +0,001R, total +16R** (v3.19: 42,0%, +0,011R, +165R). Win rate naik, total R turun karena breakout terlambat yang
    jarang menang tetapi besar saat menang tidak lagi ditrading. Semua pola, per arah (statistik POLA di aplikasi juga
    menampilkan semua pola per arah, termasuk yang belum muncul):

    | Pola | Arah | Terdeteksi | Close: trade · win · R/trade | Retest: trade · win · R/trade |
    |---|---|---:|---|---|
    | Double top | turun | 4.077 | 1.895 · 82,0% · +0,014 | 1.364 · 60,6% · −0,024 |
    | Double bottom | naik | 4.328 | 1.956 · 72,6% · +0,030 | 1.738 · 53,2% · +0,072 |
    | Head & shoulders | turun | 1.942 | 1.367 · 68,2% · +0,019 | 867 · 45,2% · +0,022 |
    | Inverse H&S | naik | 2.085 | 1.504 · 61,2% · +0,090 | 1.047 · 41,2% · +0,114 |
    | Ascending triangle | naik | 1.097 | 678 · 63,3% · +0,088 | 513 · 43,1% · +0,012 |
    | Ascending triangle | turun | 3.032 | 1.956 · 68,4% · +0,010 | 923 · 39,7% · −0,032 |
    | Descending triangle | naik | 2.913 | 1.938 · 59,0% · +0,040 | 967 · 34,3% · +0,050 |
    | Descending triangle | turun | 1.007 | 685 · 66,4% · −0,026 | 442 · 42,5% · −0,145 |
    | Symmetrical triangle | naik | 42 | 36 · 58,3% · +0,030 | 18 · 33,3% · −0,145 |
    | Symmetrical triangle | turun | 28 | 23 · 73,9% · +0,199 | 13 · 38,5% · +0,236 |
    | Rectangle | naik | 4.083 | 2.156 · 60,0% · +0,067 | 1.550 · 40,3% · +0,001 |
    | Rectangle | turun | 3.561 | 1.852 · 65,0% · −0,024 | 1.272 · 42,8% · −0,009 |
    | Rising wedge | naik | 1.260 | 907 · 70,3% · +0,029 | 665 · 54,7% · +0,028 |
    | Rising wedge | turun | 4.890 | 3.381 · 76,4% · +0,004 | 1.082 · 37,7% · −0,122 |
    | Falling wedge | naik | 4.342 | 3.247 · 59,9% · +0,035 | 1.201 · 31,6% · −0,017 |
    | Falling wedge | turun | 1.029 | 817 · 86,4% · +0,038 | 390 · 65,9% · −0,088 |
    | Bull flag | naik | 98 | 71 · 77,5% · +0,326 | 22 · 68,2% · +0,400 |
    | Bear flag | turun | 97 | 81 · 81,5% · +0,194 | 23 · 43,5% · −0,300 |

    Double top/bottom, H&S dan flag hanya punya satu arah: double top yang tembus ke atas bukan double top lagi.
    Selisih "terdeteksi" dan "trade": setup batal (posisi lain masih berjalan, tidak ada retest, TP1 lebih dulu) dan
    trade yang belum selesai. Sampel kecil (< 30 trade) belum bisa dijadikan pegangan.
- **Cara membaca BOS/CHoCH** (v3.15): **BOS** = close menembus high struktur tren naik (high tertinggi sejak break
  terakhir — lower high di dalam pullback tidak menggantikannya) / low struktur tren turun. **CHoCH** = close menembus
  **level yang dilindungi**: *strong low* (low asal leg yang menembus high terakhir) pada tren naik, *strong high* pada
  tren turun. Pullback yang hanya menembus low/high kecil di dalamnya (inducement) **bukan** CHoCH — tren tetap.
  Sebelumnya CHoCH dibaca dari pivot terbaru mana pun (seperti indikator SMC umum), sehingga pullback kecil ikut terbaca
  CHoCH dan ditrading berlawanan tren. Terukur (57 aset × 15M/1H/4H/1D, aturan & satu posisi sama): CHoCH lama 56.232
  break → baru 20.277; trade 32.069 → 16.369; **win 41,8% → 46,5%** (CHoCH 43,8% → **53,5%**, BOS 39,9% → 42,5%);
  ekspektasi +0,078R → +0,044R per trade (CHoCH yang sah datang lebih lambat sehingga TP1 lebih dekat dibanding stop).
- **Checklist ICT per setup** (grade di setiap area chart & kartu PLAN). Model ICT yang umum diajarkan: bias TF besar →
  **sweep likuiditas** (harga mengambil stop di high/low sebelumnya) → **displacement** (candle body besar searah, di
  sini body ≥ 1× ATR) yang membuat **MSS/CHoCH** dan meninggalkan **FVG** → entry saat retrace ke FVG di **discount**
  (long, ≥ 50% retracement leg) / **premium** (short), idealnya **OTE** 62–79% → stop di balik sweep → TP1 high/low
  leg (internal), TP2 −0,62 extension / likuiditas berikutnya; untuk TF intraday di dalam **killzone** (waktu New York:
  London 02:00–05:00, NY AM 07:00–10:00, NY PM 13:30–16:00). Grade: **A+** = semua syarat (sweep, displacement, FVG,
  discount/premium, searah TF besar, killzone bila berlaku), **A** = model inti (4 syarat pertama), **B** = 3 dari 4,
  **C** = sisanya. Semua area tetap tergambar; grade hanya menunjukkan seberapa "ICT" setup itu.
- **Hasil terukur checklist ICT** (57 aset inti × 15M/1H/4H/1D, 48.899 trade, aturan v3.12): semua setup win 41,4%
  (+0,060R); model ICT lengkap (A+/A) win 40,2% dari 1.179 trade (+0,044R); A+ saja 40,2% dari 246 trade (+0,106R).
  Per syarat: dengan sweep 46,2% vs tanpa 40,7%; displacement 42,1% vs 40,6%; searah TF besar 41,7% vs 41,3%;
  killzone 40,9% vs 41,9%; entry di discount/premium 32,9% (+0,090R) vs tidak 57,8% (+0,002R) — entry lebih dalam
  memperbesar reward tetapi menurunkan win rate. Mengikuti ICT lebih ketat **tidak** menaikkan win rate di data ini;
  satu-satunya syarat yang jelas menaikkan win rate adalah sweep likuiditas (+5,5 poin). Sumber konsep: materi edukasi
  ICT/SMC publik (tidak ada aturan resmi tertulis; definisi tiap pengajar berbeda).
- **Timestamp**: waktu bar sinyal muncul, waktu sistem pertama mendeteksinya, waktu kedaluwarsa, waktu entry terpicu,
  waktu selesai.
- **Manajemen posisi**: aturan TP1/TP2 — 50% di TP1 (puncak BOS/CHoCH), stop ke entry, sisa ke TP2; trade yang sempat
  TP1 lalu kembali ke entry tercatat PROFIT (½ × R TP1). Bila TP1 dan stop tersentuh di bar yang sama tetap dihitung
  LOSS.
- **Batal otomatis** sebelum entry bila: struktur berbalik (CHoCH/BOS berlawanan di skala yang sama — break baru itu
  langsung punya area sendiri), harga close menembus stop, atau kedaluwarsa (mis. 30 bar). Area tetap tergambar.
- **Satu posisi sekaligus** (per aset & timeframe): selama sebuah trade masih berjalan (sudah entry, belum TP/SL/batas
  waktu), setup lain tidak membuka posisi — bila harga menyentuh areanya saat itu, setup batal dengan keterangan
  *posisi lain masih berjalan* (termasuk entry di candle yang sama dengan penutupan trade sebelumnya, karena urutan di
  dalam satu candle tidak diketahui). Berlaku di backtest, tuning, training live (lintas setting) dan jurnal live.
  Terukur (57 aset × 15M–1D): 16.850 entry tumpang tindih diblok; 32.070 trade, win 41,8%, +0,078R/trade (sebelumnya
  48.901 trade tumpang tindih, win 41,4%, +0,060R).
- **Eksekusi virtual** saat harga menyentuh entry → PROFIT (TP2, atau TP1 lalu BE) / LOSS (harga menyentuh stop; bila
  satu bar menyentuh stop dan target dihitung LOSS). Tanpa batas waktu (setting versi lama: ditutup waktu). Hasil
  dalam R; dicatat di `training.db` (SQLite) di folder data.
- **Timeframe 5M sampai mingguan**: setiap aset dilatih terpisah di 5M, 15M, 1H, 4H, 1D dan 1W — tiap timeframe punya
  parameter, bukti dan sinyalnya sendiri.
- **TRAINING LAB** (tab di halaman AI Training): pilih pasar (FOREX / SAHAM AS / SAHAM IDX / KRIPTO, satu, beberapa atau
  semua), timeframe (5M–1W, satu, beberapa atau semua) dan jumlah candle (200–20.000; dibatasi riwayat Yahoo: 5M/15M
  ±60 hari, 1H/4H ±730 hari, 1D/1W seluruh riwayat), lalu MULAI. Training berjalan di engine secepat CPU — tidak menunggu
  waktu pasar (contoh: FOREX × 5M, 17 aset × 3.000 candle selesai 57 detik) — dengan progres, aset yang sedang dilatih,
  hasil per pasar × timeframe, dan tombol STOP. Training otomatis di latar berhenti sementara selama lab berjalan. Di LIVE
  CHART, IKUTI TRAINING menampilkan aset yang sedang dilatih (dengan jumlah candle lab) dan REPLAY ×1–×7 memutarnya.
- **Training live 1 aset**: di TRAINING LAB, setelah pasar dipilih muncul daftar ASET pasar itu. Pilih satu aset (timeframe
  jadi satu pilihan), isi jumlah candle (mis. 5000), lalu MULAI: chart mulai dari 5000 candle ke belakang dan training
  berjalan **maju** sampai candle terakhir, diputar ×1–×7 seperti replay. AI mulai tanpa pengetahuan (setting default),
  lalu setiap ±10% candle belajar ulang **hanya dari candle sebelumnya** dan men-trading candle berikutnya dengan hasil
  belajarnya (walk-forward). Setiap trade di chart diambil tanpa melihat masa depan, jadi win rate yang terbentuk adalah
  uji yang jujur. Engine menghitung lebih cepat dari putaran chart (contoh EURUSD 15M × 3.000 candle: ±8 detik); chart
  tidak pernah mendahului bagian yang sudah dilatih. Kotak di chart menunjukkan candle ke berapa, versi setting AI, trade
  selesai, menang/kalah, win rate dan R; tabel di bawah menunjukkan setiap langkah belajar (data belum cukup / setting
  tetap / setting baru, dengan uji internalnya). Selesai: aset dilatih seperti biasa pada semua candle itu dan tradenya
  disimpan di kamus trade. "SEMUA ASET" tetap menjalankan training batch tanpa chart.
- **SMC terus diperbaiki**: setting SMC tidak pernah final. Selama aset inti masih di bawah tujuan dan putaran tuning tidak
  menemukan yang lebih baik, pencarian berikutnya diperluas otomatis (level 0 → 2: stop lebih lebar, target sampai 1:3,
  entry di tepi area, panjang pivot lain; 54 → 360 → 900 kombinasi, semuanya aturan tanpa skip). Setting yang lebih baik tetap harus lulus uji
  out-of-sample yang sama, jadi pencarian lebih luas tidak bisa "membeli" win rate dengan mencocokkan noise.
- **TERUS PERBAIKI SAMPAI TARGET** (training live 1 aset): 20% candle terakhir dikunci untuk ujian akhir. Di sisanya,
  training maju diulang putaran demi putaran dengan pencarian makin luas, hasil terbaik disimpan, dan berhenti bila target
  99% tercapai (minimal 30 trade) atau pencarian lebih luas tidak lebih baik lagi. Lalu setting terbaik diuji **sekali**
  pada candle yang dikunci — angka ujian akhir itulah yang jujur. Contoh nyata 12 Nov: BTCUSD 15M putaran 1 35,5% →
  putaran 2 32,3% (berhenti), ujian akhir 50% dari 12 trade; ETHUSD 15M ujian akhir 70% dari 10 trade (+4,46R). Hasil
  dengan kurang dari 30 trade ditandai "sampel kecil, belum bukti", dan bila bagian belajar terlalu sedikit trade-nya,
  aplikasi menyarankan menambah candle atau memilih timeframe lebih kecil. 99% tidak tercapai di uji mana pun; tujuan
  itu tetap arah perbaikan, bukan jaminan.
- **Kamus trade**: setiap trade dari setting aktif tiap aset & timeframe disimpan permanen (tabel `patterns`) bersama
  kondisi saat sinyal muncul. Baris di luar jendela riwayat terbaru tetap disimpan, jadi kamus terus bertambah (mis. trade
  5M lebih lama dari 60 hari Yahoo).
- **Multi-timeframe**: untuk setiap trade dicatat tren swing dua timeframe di atasnya *saat itu* (hanya candle TF tinggi
  yang sudah tutup — tanpa melihat masa depan). Tabel MULTI TIMEFRAME menunjukkan win rate data uji saat TF tinggi searah,
  campuran atau berlawanan — itulah persentase gabungan multi-timeframe yang terukur. Kartu PLAN menunjukkan arah tiap timeframe saat ini (▲/▼ per TF dan persentase naik vs turun);
  sinyal tetap per timeframe.
- **Mode EXPERT** (di samping SANGAT KETAT): hanya trade dari setting yang sudah terbukti **dan** searah dengan dua
  timeframe di atasnya — eksekusi difokuskan ke arah yang dominan di multi-timeframe.
- **Pemicu 1M**: pola candlestick di bar 1 menit (engulfing, pin bar, morning/evening star, three soldiers/crows) sebagai
  pemicu awal, masing-masing dengan rekam jejaknya **di aset itu** (±7 hari data 1 menit: seberapa sering harga bergerak
  searah dalam 15 menit). Uji 12 Nov: NVDA three white soldiers 47% dari 102, BTC three black crows 47% dari 267, BBCA
  morning star 19% dari 48 — pola candlestick 1 menit sendirian kira-kira untung-untungan, jadi dipakai sebagai pemicu
  bersama SMC, bukan sinyal sendiri. Data 1 menit gratis untuk **forex** hanya satu harga per menit (tanpa OHLC), jadi
  untuk forex aplikasi menyebutkan bahwa pola tidak bisa dibaca.
- **Berita & kalender di sinyal**: setiap sinyal live mencatat sentimen berita aset itu 24 jam terakhir (searah /
  berlawanan) saat muncul. Kartu PLAN menampilkan rilis kalender ekonomi 7 hari ke depan yang menggerakkan aset itu:
  konsensus (forecast vs sebelumnya) dan arah aset bila actual di atas / di bawah forecast. Forecast adalah perkiraan
  nyata pasar sebelum rilis; sisi mana yang terjadi tidak ditebak — AI menimbangnya bersama berita. Data berita historis
  tidak tersedia untuk backtest, jadi faktor berita diukur dari trade live.
- **Riwayat panjang untuk pelatihan**: tuner belajar dari 10 tahun bar harian, 730 hari bar 1 jam / 4 jam (batas Yahoo)
  dan 60 hari bar 15 menit (maks. 6.000 bar), dengan bar terbaru dari analisa sebagai ujungnya. Bukti out-of-sample per
  aset jadi beberapa kali lebih banyak (uji 474 pasangan: 922 → 2.545 trade uji). Riwayat ini disimpan di cache terbatas
  (240 aset × timeframe) dan diunduh bertahap; tuning memakai CPU ±4× lebih banyak daripada versi sebelumnya.
- **Belajar per grup pasar**: riwayat hingga 150 aset satu pasar & timeframe (mis. SAHAM IDX 1D) digabung dan dibagi
  menurut waktu: 60% awal untuk mengurutkan 54 kombinasi aturan SMC (panjang pivot, entry di area, jarak stop,
  jarak TP2, kedaluwarsa), 20%
  berikutnya (validasi) untuk memilih, dan 20% terakhir
  (data uji yang tidak ikut memilih) untuk melaporkan hasil. Aset yang datanya sedikit memakai parameter grupnya.
- **Upgrade per aset**: kombinasi yang sama diuji pada 70% riwayat aset lalu diverifikasi pada 30% terakhir. Parameter
  aset dipakai hanya bila **lower bound win rate (90%) out-of-sample lebih tinggi** daripada parameter yang diwarisi,
  ekspektasi tetap positif dan jumlah trade cukup; bila parameter grup kemudian lebih baik untuk aset itu, aset kembali
  ke parameter grup. Urutan pewarisan: upgrade aset → grup pasar → default. Diulang tiap 6 jam; panjang pivot yang
  dipakai juga dipakai chart & screener aset itu. Setiap upgrade diberi versi dan dicatat.
- **Live chart training** (tab LIVE CHART): candle aset yang dilatih (diperbarui tiap 3 detik dari bar 1 menit) dengan
  setiap trade virtual sebagai kotak posisi — zona TP hijau, zona SL merah, garis TP1 (puncak BOS/CHoCH) dan TP2, hasil
  dalam R; trade live diberi bingkai hijau terang, sinyal yang menunggu entry tampil sebagai garis BUY/SELL LIMIT / SL /
  TP1 / TP2. BOS/CHoCH swing dan internal sama-sama digaris, dan setiap break punya kotak AREA BUY (hijau) / AREA SELL
  (merah) dari candle break sampai entry terisi atau setup berakhir. Area sebelum garis
  "DATA UJI" adalah data latih (redup); tombol DATA UJI memperbesar ke seluruh periode out-of-sample. IKUTI AKTIVITAS
  memindahkan chart otomatis ke aset dengan aktivitas trade virtual terbaru.
- **Replay dipercepat ×1–×7** (tab LIVE CHART): memutar ulang data uji (periode yang tidak dipakai melatih) candle demi
  candle — ×1 = 3 candle/detik, ×7 = 21 candle/detik — sehingga hasil setup (entry, TP/SL, R) terlihat dalam hitungan
  detik, untuk aset mana pun di mode NORMAL, KETAT atau SANGAT KETAT. Trade dan struktur baru muncul saat waktunya
  tercapai (tanpa bocoran masa depan); kotak replay menghitung trade selesai, menang/kalah, win rate dan total R, dan
  di akhir sama dengan statistik data uji. Ini mempercepat tampilan hasil backtest, bukan trade live: candle live tetap
  mengikuti pasar sungguhan.
- **Mode presisi**: NORMAL (batas bawah win rate ≥ 50%), KETAT (≥ 65%), SANGAT KETAT (≥ 80%), EXPERT (terbukti + searah multi-timeframe). Mode lebih ketat hanya
  menghitung setting dengan bukti terkuat: win rate lebih tinggi, sinyal lebih jarang. Batas bawah tiap sinyal live
  dicap saat sinyal muncul, jadi hasil live per mode tidak dipilih setelah hasilnya diketahui.
- **Trade terkualifikasi vs bayangan**: sinyal dihitung sebagai trade AI hanya bila parameter di baliknya sudah terbukti
  out-of-sample (cukup trade, batas bawah win rate ≥ 50%, ekspektasi positif). Sinyal lain tetap dijalankan secara virtual
  sebagai **trade bayangan** untuk belajar dan dilaporkan terpisah.
- **Akurasi**: halaman AI Training menampilkan win rate live & backtest dari pasangan terkualifikasi, angka semua
  pasangan, dan rincian per asal parameter (upgrade aset / grup / default) serta per pasar. Karena itu angka "semua"
  bisa turun saat banyak aset baru yang belum terbukti mulai dilatih — itu pengenceran oleh data yang belum terbukti,
  bukan berarti sinyal yang terbukti memburuk. Backtest terkualifikasi ikut dipakai untuk memilih pasangan sehingga bisa
  sedikit optimistis; bukti yang benar-benar ke depan adalah trade live terkualifikasi (statusnya ditetapkan saat sinyal
  muncul, sebelum hasilnya diketahui).
- **Tujuan 99%** ditampilkan sebagai arah perbaikan, tetapi yang dilaporkan selalu hasil terukur. Win rate setinggi itu
  tidak dapat dijamin dan tidak dikejar dengan cara yang menipu (target sangat kecil / stop sangat jauh / overfitting).

## Arsitektur

```
SharxInvest.exe — aplikasi desktop C# (WinForms + WebView2, desktop/)
   │  menampilkan UI dalam jendela sendiri; menjalankan gateway di dalam proses
   ▼
Gateway C# — ASP.NET Core 8 (gateway/)
   • UI & REST API (/api/*), push realtime SignalR (/hub/market)
   • 40 feed RSS (ETag/If-Modified-Since, dedup; tautan langsung penerbit menggantikan tautan Google News untuk berita yang sama), klasifikasi berita per pasar, kalender ForexFactory
   • refresh screener & arah market berkala, alert (CHoCH/BOS baru, bias berubah, berita kuat, event ≤ 30 mnt)
   • EngineSupervisor: menjalankan engine Python tersembunyi, cek /health, restart otomatis bila crash,
     proses anak terikat job object Windows sehingga tidak pernah tertinggal
   • JarvisService (Mark LVII) & GodsEyeService (God's Eye View, Node.js): memasang dari arsip repositori resminya dan
     menjalankannya di PC ini (LocalApps.cs: unduhan, ekstrak aman, proses anak, log); jendela desktop menampilkan
     God's Eye View di WebView2 kedua di atas tab GOD'S EYE
   │  HTTP lokal 127.0.0.1
   ▼
Engine Python — FastAPI (engine/)
   • data OHLC Yahoo Finance (yfinance) + cache TTL, unduhan batch
   • engine SMC (smc.py), skor bias, skenario & narasi (analysis.py)
   • screener per pasar (screener.py), arah market & kekuatan mata uang (direction.py)
   • sentimen headline EN/ID + tag aset (sentiment.py, tagger.py), fundamental & outlook
   • pemindaian universe 1D/4H & harga seluruh aset di background (background.py)
   • analisa AI multi-provider (app/ai/: OpenRouter rotasi model gratis, Claude, OpenAI-compatible) +
     konfluensi dengan SMC; laporan perusahaan & pemegang saham (company.py), kinerja (profile.py);
     blok sektor/kategori (blocks.py); dividen & benefit (benefits.py); virtual trading & tuner (training.py);
     suara offline & isi artikel untuk asisten berita (voice.py)
```

## Konfigurasi

- **Watchlist**: `config/watchlist.json` — `symbol`, `name`, `yahoo` (ticker data), `tv` (simbol
  TradingView), `class` (`forex | us | idx | index | commodity | crypto`), opsional `market`
  (`forex | saham-as | saham-idx | kripto`) untuk menentukan halaman. Simbol lain tetap bisa
  dianalisa lewat kotak pencarian (mis. `IDX:ANTM`, `NYSE:KO`, `CADJPY`, `^FTSE`).
- **Gateway**: `gateway/appsettings.json` → bagian `Terminal`: daftar feed berita, interval refresh
  berita/screener/arah market, timeframe screener default, URL kalender.
- **Port**: aplikasi desktop memakai port lokal bebas secara otomatis (utamakan 5080 dan 8765);
  mode browser memakai `WEB_PORT` di `start-browser.bat`.
- **Kategori berita → pasar**: `gateway/Services/Markets.cs`.
- **JARVIS** (`Terminal` di `appsettings.json`): `JarvisDirectory` (folder pemasangan), `JarvisArchiveUrl` (arsip
  Mark LVII), `JarvisPython` (Python 3.11–3.13 tertentu), `JarvisDashboardPort` (8000, tetap di Mark LVII).
- **GOD'S EYE** (`Terminal`): `GodsEyeDirectory` (folder pemasangan), `GodsEyeArchiveUrl` (arsip God's Eye View),
  `GodsEyeNode` (node.exe tertentu, Node.js 24.14+ atau 26), `GodsEyePort` (4173, port yang dipakai README-nya).

## API

| Endpoint | Keterangan |
| --- | --- |
| `GET /api/analyze?symbol=EURUSD&tf=1h` | Analisa SMC lengkap + candle + MTF (`tf`: 1m, 5m, 10m, 15m, 1h, 4h, 1d, 1w) |
| `GET /api/live?symbol=BTCUSD` | Bar 1 menit hari ini (cache 3 detik) untuk candle realtime |
| `GET /api/company?symbol=BBRI` | Laporan perusahaan: valuasi, analis, laba rugi/neraca/arus kas, pemegang saham |
| `GET /api/benefits?market=saham-idx` | Jadwal dividen & benefit + hype |
| `GET /api/training/summary` · `GET /api/training/asset?symbol=EURUSD&tf=1h` · `GET /api/training/chart?symbol=EURUSD&tf=1h&bars=5000&method=smc` | Virtual trading: akurasi, multi-timeframe, jurnal, upgrade, trade untuk live chart (`method`: smc, pattern, institutional — strategi baru, hanya 15M) |
| `GET /api/strategy` · `POST /api/strategy` `{"strategy":"institutional"}` | Strategi trading: `smc` (lama) atau `institutional` (baru) |
| `GET /api/training/compare?symbol=EURUSD&tf=15m&bars=5000` | Strategi lama vs baru di candle 15M tertutup yang sama: candle, trade & BOS/CHoCH tiap strategi, statistik, posisi bersamaan, jurnal gabungan (28 forex, emas, perak) |
| `GET /api/institutional?symbol=EURUSD&balance=10000&risk=1` | Strategi baru untuk satu aset sekarang: profil pasar, setup day trade + poin konfluensi, gerbang scalper, ukuran lot |
| `GET /api/training/lab` · `POST /api/training/lab/start` `{"markets":["forex"],"tfs":["5m"],"bars":5000}` · `POST /api/training/lab/stop` | Training lab (batch) |
| `GET /api/training/session` · `GET /api/training/session/candles` · `POST /api/training/session/start` `{"symbol":"EURUSD","tf":"15m","bars":5000,"improve":true}` · `POST /api/training/session/stop` | Training live 1 aset (walk-forward; `improve` = terus perbaiki + ujian akhir) |
| `GET /api/voice/status` · `POST /api/voice/setup` | Status & unduh model suara (`{"items":["st3","stt"]}`; Piper: `id`, `en`, `engb`) |
| `POST /api/voice/tts` `{"text":"…","lang":"id","rate":1,"engine":"supertonic","voice":"M1","persona":"natural","mixed":true}` | Suara (audio/wav): Supertonic 3 atau Piper; `mixed` = frasa Inggris dibaca dalam bahasa Inggris |
| `POST /api/ai/news` `{"id":"…","symbol":"NVDA"}` | Analisa AI satu berita (isi dari link-nya) + sinyal per timeframe yang punya momentum |
| `POST /api/voice/stt` (audio/wav 16 kHz) | Kenali jawaban singkat → `{"text","intent":"yes|no|null"}` |
| `GET /api/news/article?id=…` | Isi lengkap berita (atau ringkasan + alasan) |
| `GET /api/screener?market=all&tf=4h` | Screener (`market`: all, forex, saham-as, saham-idx, kripto) |
| `GET /api/direction` | Arah market + sentimen berita + event high-impact |
| `GET /api/news?market=kripto&category=&sentiment=&q=&limit=` | Berita per pasar (terbaru dulu) |
| `GET /api/news/sentiment?market=forex` | Ringkasan sentimen 12 jam per pasar |
| `GET /api/quotes?market=all` | Open / last / % seluruh universe + blok sektor/kategori tiap aset |
| `GET /api/screener?market=saham-idx&scope=all&tf=1d` | SMC seluruh aset suatu pasar (`tf`: 1d atau 4h) |
| `GET /api/fundamental` | Rilis data + prediksi + reaksi nyata + akurasi |
| `GET /api/outlook?symbols=EURUSD,NVDA` | Outlook gabungan SMC + fundamental + berita |
| `POST /api/ai/analyze` `{"symbol":"EURUSD"}` | Analisa AI dengan provider terpilih (butuh API key) |
| `GET /api/ai/models` | Model gratis OpenRouter yang dipakai, urutan & status jeda |
| `GET/POST/DELETE /api/settings/ai` | Provider, model, base URL & key AI (key tidak pernah dikembalikan) |
| `GET /api/symbol-news?symbol=AAPL` | Berita per simbol |
| `GET /api/calendar` · `/api/alerts` · `/api/stats` · `/api/health` | Kalender, alert, KPI, status |
| `GET /api/jarvis/status?after=N` · `POST /api/jarvis/install` · `/cancel` · `/start` · `/stop` | JARVIS (Mark LVII): status, log sejak baris N, pasang/perbarui, jalankan, hentikan. Hanya dari loopback; POST butuh header `X-Sharx-Action: 1` |
| `POST /api/jarvis/phone/pair` `{"address":"192.168.1.7:8010","key":"ABCD2345"}` · `/phone/command` `{"text":"…"}` · `/phone/unpair` | PC → HP: pasangkan JARVIS di HP, kirim perintah (jawaban HP di `message`), lupakan HP |
| `GET /api/godseye/status?after=N` · `POST /api/godseye/install` · `/cancel` · `/start` · `/stop` · `/lan` `{"enabled":true}` | GOD'S EYE (God's Eye View): status (Node.js, pemasangan, proses, server, alamat untuk HP), log sejak baris N, pasang/perbarui, jalankan, hentikan, berbagi di jaringan lokal. Hanya dari loopback; POST butuh header `X-Sharx-Action: 1` |

## Sumber data & keterbatasan

- **Analisa SMC** memakai Yahoo Finance via `yfinance` (gratis, tanpa API key). Data bisa tertunda
  tergantung bursa (kripto & forex hampir realtime; saham IDX umumnya tertunda); candle realtime di chart SMC mengikuti
  bar 1 menit Yahoo yang diperbarui tiap ±3 detik; emas & perak memakai kontrak futures (`GC=F`, `SI=F`) sebagai proksi XAUUSD/XAGUSD.
  Overlay SMC dihitung ulang tiap 60 detik; candle terakhir bergerak tiap ±3 detik.
- **Harga tick realtime**: widget resmi TradingView (ticker tape, advanced chart, screener, gauge
  teknikal, heatmap, news, kalender). Widget gratis TradingView tidak bisa memuat indikator custom,
  jadi overlay SMC digambar sendiri di chart Lightweight Charts.
- **Engine SMC** adalah implementasi orisinal dari konsep SMC yang umum (bukan salinan kode
  indikator pihak ketiga). Aturannya terdokumentasi di tab Metodologi dan `engine/app/smc.py`.
- **Sentimen berita** berbasis leksikon (EN + ID) dengan penanganan negasi — cepat & transparan,
  tetapi tidak memahami konteks sepenuhnya.
- Butuh koneksi internet (data harga, RSS, widget, font, library CDN).

## Pengembangan

```bash
cd engine && python -m pip install -r requirements.txt pytest && python -m pytest -q tests
dotnet build gateway/SmcTerminal.Gateway.csproj -c Release
dotnet publish desktop/SmcTerminal.Desktop.csproj -c Release -r win-x64 --self-contained false -o app   # Windows
```
