# SolidCraft (dibundel di tab Desain 3D)

Tab **Desain 3D** menjalankan [SolidCraft](https://github.com/tangency-labs/solidcraft) versi web secara
offline dari aset APK rilis. SolidCraft adalah proyek independen; FilaTune K2 hanya menyertakan build
resminya tanpa mengubah file-filenya.

| | |
| --- | --- |
| Versi | 0.66.0 (build web `0.66.0-e83649e767de6cb3`) |
| Sumber | tag `v0.66.0`, commit `6cadd4bc4ecbb1de6221fe4bfca0c13580e90b8d` |
| Lisensi kode | MIT OR Apache-2.0 (`LICENSE-MIT`, `LICENSE-APACHE`, `NOTICE`) |
| Nama, logo, ikon | SolidCraft Brand Licence (`LICENSE-BRAND`) |
| Dependensi pihak ketiga | `THIRD-PARTY-LICENSES.txt` (dari tag yang sama) |

`solidcraft-web.lock.json` mengunci setiap file build web (nama, ukuran, SHA-256). File WebAssembly-nya
±257 MB, terlalu besar untuk disimpan di Git, jadi task Gradle `fetchSolidcraftWeb` (hanya build
`release`) mengambilnya saat build lalu memeriksa SHA-256 setiap file:

1. folder lokal bila diberikan: `-PsolidcraftWebDir=/path/ke/build-web`;
2. ZIP rilis resmi `solidcraft-web-0.66.0.zip` dari GitHub Releases;
3. cadangan: file yang sama dari `https://app.solidcraft.io/` selama build itu masih dipasang di sana.

Build `debug` (dan uji) tidak membawa SolidCraft; tab Desain 3D di build itu menawarkan versi online.

Saat disajikan di WebView, `index.html` diberi satu baris skrip di awal `<head>` yang menonaktifkan service
worker halaman. Service worker itu dibuat untuk browser (menyalin WASM 257 MB ke cache agar bisa offline);
di dalam APK semua file sudah lokal, jadi salinan itu hanya membuang memori dan penyimpanan. File lain
disajikan apa adanya.

Brand Licence SolidCraft mengizinkan menjalankan build SolidCraft untuk penggunaan sendiri, belajar, dan
pengujian. Membagikan nama, logo, atau ikon antarmukanya di dalam produk lain memerlukan izin tertulis
maintainer (bagian 3 `LICENSE-BRAND`); mintalah izin itu sebelum APK ini dibagikan ke orang lain.
