# SHARX CODE — Aplikasi Android Belajar Coding

Aplikasi Android (Kotlin + Jetpack Compose) untuk belajar 23 bahasa pemrograman dari dasar
sampai proyek akhir. Setiap materi berisi penjelasan, contoh kode yang bisa diedit, dan
panel **Visual** yang menampilkan hasil kode. Daftar library dan materi tambahan
diperbarui otomatis memakai **Google AI Studio (Gemini API)**.

Tema: navy blue, kuning muda (kelompok UI) dan merah muda (kelompok Backend).
Ikon aplikasi dibuat dari logo SHARX CODE (`branding/sharx_logo_source.jpg`).

## Fitur

- **23 bahasa, 257 materi bawaan** dibagi dua kelompok:
  - **UI** (Frontend, Web & Mobile): HTML, CSS, JavaScript, TypeScript, Dart/Flutter,
    Kotlin/Compose, Swift/SwiftUI
  - **Backend** (Server, Sistem, Data & Scripting): Python, Java, Go, PHP, Ruby, C#,
    Rust, C, C++, SQL, Bash, R, Lua, Perl, Scala, Elixir
- Setiap bahasa berurutan: Dasar → Menengah → Lanjut → **Proyek Akhir**.
- **Panel Visual**
  - HTML, CSS, JavaScript dijalankan langsung di WebView (halaman dan `console.log` tampil).
  - Materi Flutter, Jetpack Compose, dan SwiftUI menampilkan pratinjau UI.
  - Bahasa lain menampilkan output terminal. Output bawaan dihasilkan dengan menjalankan
    setiap contoh memakai compiler/interpreter asli saat build (lihat di bawah).
  - Jika kode diubah, hasilnya disimulasikan oleh Gemini dan diberi label
    "Disimulasikan Gemini AI".
- **Fitur AI** (butuh API key): jelaskan kode, cek jawaban latihan, buat materi baru
  sesuai topik, dan sinkronkan versi terbaru serta library populer tiap bahasa
  (memakai Google Search grounding jika tersedia).
- **Update otomatis**: WorkManager berjalan sekitar sekali sehari (butuh internet, baterai
  tidak lemah). Setiap kali berjalan: sinkron library kelompok UI dan Backend, ditambah
  satu materi AI untuk satu bahasa secara bergiliran. Jumlah panggilan dibuat kecil agar
  tetap dalam kuota gratis.
- Playground untuk semua bahasa, progres belajar, editor dengan syntax highlighting,
  nomor baris, dan tombol simbol.

## Memasang API Key Google AI Studio

1. Buka <https://aistudio.google.com/apikey> dan buat API key.
2. Di aplikasi buka **Pengaturan**, tempel key, lalu tekan **Simpan**, lalu **Tes Koneksi**.
3. Model `auto` memilih model Gemini Flash stabil terbaru dari daftar model akun Anda.

API key hanya disimpan di perangkat (SharedPreferences aplikasi) dan dikirim hanya ke
`generativelanguage.googleapis.com`. Key tidak pernah ditanam di APK.

## Struktur Kode

Kode dipisah menjadi kelompok **backend** (data, AI, runner) dan **ui** (tampilan):

```
app/src/main/java/com/sharx/code/
├── backend/
│   ├── model/        Model data (bahasa, materi, hasil run, status update)
│   ├── local/        Kurikulum dari assets, pengaturan, progres, cache update AI
│   ├── remote/       GeminiClient (REST API) dan AiTutor (prompt & skema JSON)
│   ├── runner/       CodeRunner: live WebView, output terverifikasi, simulasi AI
│   ├── repository/   LearningRepository: gabungan materi bawaan + AI, sinkron library
│   ├── sync/         LibraryUpdateWorker + UpdateScheduler (update otomatis harian)
│   └── Services.kt   Wiring dependensi
└── ui/
    ├── theme/        Warna navy / kuning muda / merah muda, tipografi
    ├── components/   Editor kode, syntax highlighter, panel Visual, tombol, kartu
    ├── screens/      Beranda, Bahasa, Materi, Playground, Library, Pengaturan
    └── navigation/   Splash + bottom navigation
```

## Kurikulum

Sumber materi ada di `curriculum/<bahasa>.txt` (format teks sederhana, lihat bagian atas
`tools/build_curriculum.py`). Script build menjalankan **setiap contoh kode konsol**
dengan toolchain asli, membandingkan dengan output yang ditulis (jika ada), lalu menulis
`app/src/main/assets/curriculum/*.json`.

```bash
python3 tools/build_curriculum.py              # semua bahasa
python3 tools/build_curriculum.py rust go      # bahasa tertentu saja
python3 tools/build_curriculum.py --no-run     # tanpa menjalankan kode
```

Toolchain yang dibutuhkan untuk verifikasi penuh: python3, node, java, go, gcc/g++, rustc,
php, ruby, perl, bash, lua5.4, Rscript, elixir, dotnet, kotlinc, dart, scala 3, swift.
Lokasi non-standar bisa diatur lewat `KOTLINC`, `DART`, `SCALA_HOME`, `SWIFT`.
Script juga mencetak peringatan bila sebuah contoh menulis ke stderr.

Versi tiap bahasa di kurikulum menunjukkan versi yang dipakai untuk memverifikasi contoh.
Versi terbaru di aplikasi diambil dari sinkron AI.

Ikon dibuat ulang dengan `python3 tools/make_icons.py` (butuh Pillow).

## Tes

```bash
gradle testDebugUnitTest
```

- `ScreenTourTest` (Robolectric) menjalankan aplikasi asli di JVM, menyusuri Beranda,
  halaman bahasa, materi, Playground, Library, dan Pengaturan, lalu menyimpan screenshot
  di `app/build/screenshots/`.
- `WebDocumentsExportTest` menulis setiap dokumen panel Visual (HTML/CSS/JavaScript dan
  pratinjau UI) persis seperti yang dibuat aplikasi ke `app/build/webdocs/`, untuk
  diperiksa di browser.

## Build APK

Butuh JDK 17+, Android SDK (platform 36, build-tools 36), dan Gradle 8.14.x.

```bash
echo "sdk.dir=/path/ke/android-sdk" > local.properties
gradle assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
gradle assembleRelease      # app/build/outputs/apk/release/app-release.apk
```

Tanpa `keystore.properties`, build release ditandatangani dengan debug key (hanya untuk
uji coba). Untuk rilis, buat `keystore.properties` (jangan di-commit):

```
storeFile=/path/ke/sharx.jks
storePassword=...
keyAlias=sharx
keyPassword=...
```

## Batasan

- Kode non-web yang **diubah** tidak dikompilasi di perangkat; hasilnya simulasi Gemini
  dan bisa keliru. Output contoh bawaan berasal dari eksekusi nyata saat build.
- Flutter, Compose, dan SwiftUI ditampilkan sebagai pratinjau HTML, bukan dirender
  oleh framework aslinya.
- Fitur AI membutuhkan internet dan API key. Kuota mengikuti akun Google AI Studio.
