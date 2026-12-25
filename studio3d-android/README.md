# Studio 3D

Aplikasi Android yang menjalankan "perusahaan" agen Claude: meriset tren, memilih jam tayang, menulis naskah,
menyutradarai adegan 3D, merender video vertikal di ponsel, lalu menayangkannya ke YouTube Shorts, TikTok,
Instagram Reels, dan Facebook Reels. Tidak ada server perantara; semua berjalan di ponsel.

## Alur satu video

| Tahap | Karyawan | Yang mengerjakan |
|---|---|---|
| Riset tren | Periset Tren | Google Trends RSS, YouTube terpopuler, pencarian web Claude |
| Jam FYP | Analis Jam FYP | Pencarian web Claude, digabung dengan performa nyata channel |
| Brief | Kepala Channel | Claude |
| Naskah | Penulis Naskah, Spesialis Tren | Claude |
| Adegan 3D | Sutradara 3D | Claude (memilih latar, gerak, ekspresi, kamera, properti) |
| Kontrol mutu | Editor & Kontrol Mutu | Claude, maksimal dua kali revisi |
| Render | Teknisi Render | Filament + MediaCodec di ponsel, narasi dari Text-to-Speech Android |
| Tayang | Staf Penayangan | API resmi tiap platform |
| Evaluasi | Analis Data | Angka dari API platform, lalu Claude memperbarui playbook dan tim |
| Resume harian | Direktur Utama | Claude |

Produksi dimulai empat jam sebelum slot. Penayangan berjalan pada detak 15 menit WorkManager, jadi bisa
meleset beberapa menit dari jam slot.

## Memasang

1. Pasang APK, buka **Pengaturan > Buat video contoh** untuk menguji mesin 3D tanpa kunci apa pun.
2. Isi kunci API Claude dari platform.claude.com.
3. Tekan **Izinkan kerja tanpa henti** supaya Android tidak menunda tim.
4. Pasang suara Bahasa Indonesia di Setelan Android > Text-to-speech bila video contoh tidak bersuara.
5. Hubungkan akun di tab **Atur** tiap channel, lalu nyalakan sakelarnya.

## Kredensial tiap platform

| Platform | Yang dibutuhkan | Batasan dari platform |
|---|---|---|
| YouTube | OAuth Client "TVs and Limited Input devices", YouTube Data API v3 aktif | Proyek API yang belum diaudit bisa membuat video terkunci privat; aplikasi mencatatnya bila terjadi |
| TikTok | Login Kit (Desktop) + Content Posting API, redirect `http://127.0.0.1:3455/callback/`, scope `user.info.basic,user.info.stats,video.list,video.publish` | Sebelum lolos audit hanya bisa memposting privat |
| Instagram | Akun profesional yang tertaut ke Halaman Facebook, user access token Meta | Selalu publik; tidak ada opsi privat |
| Facebook | Halaman (bukan profil), user access token Meta | Maksimal 30 Reels per 24 jam |

## Mengembangkan

Butuh JDK 17+, Gradle 8.14, Android SDK 36.

```
gradle :app:testDebugUnitTest
gradle :app:assembleRelease
```

- `core/` state, jadwal, karyawan. `Store` satu-satunya pemilik state.
- `agents/` klien Claude dan `Orchestrator`, yang menyimpan hasil tiap tahap sehingga bisa dilanjutkan setelah terputus.
- `social/` klien API platform. `beforeCommit` menandai titik yang tidak boleh diulang otomatis agar video tidak ganda.
- `render/` model low-poly, panggung Filament, suara, musik, dan encoder.
- Build debug punya `RenderTestActivity` yang merender semua latar dan properti:
  `adb shell am start -n id.studio3d.app/.RenderTestActivity`

APK rilis ditandatangani kunci debug. Untuk Play Store, ganti dengan keystore sendiri.

## Komponen sumber terbuka

| Komponen | Sumber | Lisensi |
|---|---|---|
| Maskot RobotExpressive oleh Tomás Laulhé, modifikasi Don McCurdy | github.com/mrdoob/three.js | CC0 1.0 |
| Filament dan gltfio | github.com/google/filament | Apache 2.0 |
| Claude SDK | github.com/anthropics/anthropic-sdk-java | MIT |
| OkHttp | github.com/square/okhttp | Apache 2.0 |

Maskot diunduh saat build dari commit yang dipatok dan diperiksa SHA-256-nya.
