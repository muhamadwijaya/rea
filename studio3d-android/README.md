# Studio 3D

Aplikasi Android yang menjalankan "perusahaan" karyawan AI: meriset tren, memilih jam tayang, menulis naskah,
menyutradarai adegan 3D, merender video vertikal di ponsel, lalu menayangkannya ke YouTube Shorts, TikTok,
Instagram Reels, dan Facebook Reels. Ada juga tab Clipper untuk memotong video panjang dan membuat video afiliasi.
Tidak ada server perantara; semua berjalan di ponsel.

## Siapa mengerjakan apa

| Pekerjaan | Yang mengerjakan |
|---|---|
| Semua karyawan (ide, naskah, sutradara, mutu, analisis) | Model gratis OpenRouter. Daftarnya selalu diperbarui; bila satu gagal, model gratis berikutnya dicoba |
| Suara narator dan transkrip klip | Gemini lewat kunci Google AI Studio; suara bawaan ponsel sebagai cadangan |
| Membuat benda 3D | Claude Code mengoperasikan Blender atau SolidCraft di dalam "bengkel", memakai login langganan Claude |
| Merender semua frame video | Filament dan MediaCodec, memakai GPU ponsel |

Karyawan inti dan spesialis yang bisa direkrut memakai panduan kerja dari katalog The Agency (284 agen).

Blender tidak merender videonya: Cycles tanpa GPU butuh sekitar 2 detik per frame 540x960 di komputer uji 4 inti
(16 sampel), jadi video 2 menit memakan berjam-jam. Blender membuat model beserta gerakannya sekali, lalu Filament
merendernya.

## Memasang

1. Pasang APK, buka **Pengaturan > Buat video contoh** untuk menguji mesin 3D tanpa kunci apa pun.
2. Isi kunci OpenRouter dan Google AI Studio di Pengaturan. Keduanya gratis.
3. Tekan **Izinkan kerja tanpa henti** supaya Android tidak menunda tim.
4. Opsional: buka **Bengkel 3D**, tekan **Pasang bengkel**, lalu **Masuk ke Claude**. Tanpa bengkel, video memakai
   properti bawaan. Bengkel butuh ponsel 64-bit, RAM sekitar 4 GB, dan ruang kosong 2,5 GB.
5. Hubungkan akun di tab **Atur** tiap channel, lalu nyalakan sakelarnya.

Aplikasi tidak membaca atau menyimpan token Claude; Claude Code menyimpannya sendiri di foldernya.

## Kantor 3D

- Posisi karyawan bertahan selama aplikasi hidup; saat tab dibuka lagi, waktu yang terlewat disusulkan.
- Balon ucapan berisi pesan yang ditulis agen saat menyerahkan pekerjaan, atau teguran atasan yang disusun dari
  keadaan pekerjaan sebenarnya. Tidak ada percakapan acak.
- Papan tulis menampilkan target, antrean, jam FYP, dan catatan pemilik. Catatan itu ikut masuk ke tugas setiap agen.
- TV dan monitor menampilkan foto halaman web sungguhan (YouTube, Google Trends, Wikipedia) yang diperbarui berkala.
  Bisa dimatikan di Pengaturan untuk menghemat kuota.

## Batasan

- OpenRouter: 50 panggilan gratis per hari, atau 1.000 bila akunnya pernah membeli kredit $10. Satu video memakai 6-9.
- Claude Code memakai jatah langganan Claude; maksimal dua benda 3D per video.
- Durasi terpanjang: YouTube dan TikTok 120 detik, Instagram 85, Facebook 80.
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
| TikTok | Login Kit (Desktop) + Content Posting API, redirect `http://127.0.0.1:3455/callback/`, scope `user.info.basic,user.info.stats,video.list,video.publish` | Sebelum lolos audit hanya bisa memposting privat |
| Instagram | Akun profesional yang tertaut ke Halaman Facebook, user access token Meta | Selalu publik; tidak ada opsi privat |
| Facebook | Halaman (bukan profil), user access token Meta | Maksimal 30 Reels per 24 jam |

## Mengembangkan

Butuh JDK 17+, Gradle 8.14, Android SDK 36, NDK 28.2.13676358, dan Rust dengan target `aarch64-linux-android`
dan `x86_64-linux-android`. Gradle memanggil cargo sendiri.

```
(cd core && cargo test)
gradle :app:testDebugUnitTest
gradle :app:assembleRelease
```

- `core/` inti Rust (`libstudio.so`): state, jadwal, tahap produksi, klien API, audio, transkrip, bengkel, gerak
  karyawan di kantor. Hasil tiap tahap disimpan sehingga bisa dilanjutkan setelah terputus.
- `app/` Kotlin untuk tampilan dan untuk bagian yang hanya tersedia sebagai API Android: Keystore, WorkManager,
  gambar Filament, MediaCodec/Media3, dan Text-to-Speech. `core/Core.kt` satu-satunya jembatan ke Rust.
- `core/data/agency.json` dibuat dari repositori The Agency oleh `core/tools/agency.py`.
- Build debug punya `RenderTestActivity`:
  `adb shell am start -n id.studio3d.app/.RenderTestActivity`

APK rilis ditandatangani kunci debug. Untuk Play Store, ganti dengan keystore sendiri.

## Komponen sumber terbuka

| Komponen | Sumber | Lisensi |
|---|---|---|
| Maskot RobotExpressive oleh Tomás Laulhé, modifikasi Don McCurdy | github.com/mrdoob/three.js | CC0 1.0 |
| Filament dan gltfio | github.com/google/filament | Apache 2.0 |
| The Agency | github.com/msitarzewski/agency-agents | MIT, salinan di `core/data/agency-LICENSE` |
| PRoot, di dalam APK | github.com/termux/proot | GPL-2.0 |

Diunduh ke ponsel hanya bila bengkel dipasang: Ubuntu Base dan Blender (GPL) dari arsip Ubuntu, SolidCraft, dan
Claude Code dari sumber resminya masing-masing, dengan ketentuan masing-masing.

Maskot dan PRoot diunduh saat build dari versi yang dipatok dan diperiksa SHA-256-nya.
