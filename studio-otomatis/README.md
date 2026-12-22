# Studio Otomatis

Perusahaan konten kecil yang berjalan sendiri: empat divisi mencari ide, menulis, mengisi suara, menyusun, memeriksa, lalu mengunggah video vertikal ke YouTube sesuai jadwal. n8n adalah otaknya; dashboard ini tempat Anda mengaturnya.

> Folder ini berdiri sendiri dan tidak memakai kode REA di repositori yang sama.

| Bagian | Alamat | Fungsi |
|---|---|---|
| Dashboard | http://localhost:8080 | Ringkasan, jadwal, tim, persetujuan video |
| Toko affiliate | http://localhost:8081 | Halaman produk untuk pengunjung, mencatat klik |
| n8n | http://localhost:5678 | Empat workflow, satu per divisi. Prompt AI bisa diubah di sini |

## 1. Menjalankan

Butuh [Docker](https://docs.docker.com/get-docker/) dan komputer atau VPS yang terus menyala (disarankan RAM 4 GB).

```sh
cd studio-otomatis
cp .env.example .env      # lalu isi kuncinya, lihat bagian 2
docker compose up -d --build
```

Setelah 1 sampai 2 menit, pojok kanan atas dashboard menampilkan "Otak n8n terhubung". Buka juga n8n sekali untuk membuat akun pemiliknya. Setelah mengubah `.env`, jalankan `docker compose up -d` lagi.

## 2. Kunci API gratis

| Variabel | Dipakai untuk | Daftar di |
|---|---|---|
| `LLM_API_KEY` | Ide, naskah, dan tinjauan semua divisi | https://aistudio.google.com/apikey |
| `CF_ACCOUNT_ID`, `CF_API_TOKEN` | Gambar Animasi Anak dan Tutorial Masak | https://dash.cloudflare.com, menu Workers AI |
| `PEXELS_API_KEY` | Stok video Affiliate | https://www.pexels.com/api/ |
| `GROQ_API_KEY` | Transkrip Clipper | https://console.groq.com/keys |

Jatah gratis berubah sewaktu-waktu; periksa halaman masing-masing layanan. Jika jatah AI habis, produksi itu tercatat gagal beserta alasannya dan jadwal berikutnya tetap berjalan.

**Suara.** Bawaannya `TTS_ENGINE=edge`: gratis tanpa kunci, tetapi memakai layanan suara Microsoft Edge secara tidak resmi sehingga bisa berhenti kapan saja. Pilihan resminya `TTS_ENGINE=google` dengan `GOOGLE_TTS_API_KEY` (ada jatah gratis bulanan, akun Google Cloud perlu penagihan aktif).

## 3. Menghubungkan YouTube

1. Di [Google Cloud Console](https://console.cloud.google.com/), buat proyek dan aktifkan **YouTube Data API v3**.
2. Di **Google Auth Platform**, isi data aplikasi, pilih pengguna **External**, lalu **publikasikan aplikasi (In production)**. Bila dibiarkan "Testing", izin kedaluwarsa setiap 7 hari.
3. Buat **OAuth client** jenis **Web application** dengan redirect URI `http://localhost:8080/oauth/callback`.
4. Isi `GOOGLE_CLIENT_ID` dan `GOOGLE_CLIENT_SECRET` di `.env`, jalankan `docker compose up -d`.
5. Di tab setiap divisi, tekan **Hubungkan kanal**. Setiap divisi bisa memakai kanal berbeda.

**Penting:** YouTube mengunci video dari proyek API yang belum diaudit menjadi **pribadi**, apa pun pengaturan privasinya. Agar video otomatis tampil publik, ajukan [audit kepatuhan](https://support.google.com/youtube/contact/yt_api_form). Sebelum lolos, unduh videonya dan unggah sendiri, atau pakai sistem ini untuk produksinya saja.

## 4. Memulai

1. **Affiliate:** tambahkan minimal satu produk beserta tautan afiliasi Anda. Toko besar tidak menyediakan API produk yang terbuka untuk semua, jadi tautan diisi manual.
2. Tekan **Buat video sekarang** di setiap divisi dan tonton hasilnya.
3. Atur topik, jam, dan hari, lalu **Nyalakan jadwal**.
4. Privasi awal adalah **Pribadi**. Ubah ke **Publik** bila Anda sudah yakin dengan hasilnya.

Video dengan temuan QC tidak pernah diunggah sendiri; statusnya "Perlu keputusan" sampai Anda memilih.

## Cara kerja

```
n8n (tiap menit) -> ada jadwal? -> ide (AI) -> naskah (AI) -> tinjauan (AI)
                 -> suara -> visual -> render -> QC -> unggah
Clipper:            topik (AI) -> sumber -> transkrip -> pilih momen (AI) -> tinjauan (AI) -> render -> QC -> unggah
```

- **Animasi** berarti ilustrasi AI yang digerakkan (kamera, melayang, transisi), bukan karakter yang bergerak penuh. Belum ada API pembuat video AI gratis yang cukup untuk produksi harian.
- **Clipper** memakai video Anda sendiri lebih dulu. Bila kosong, ia mengambil dari dua koleksi Internet Archive yang dikurasi (Prelinger Archives dan FedFlix) yang berlabel domain publik, CC BY, atau CC BY-SA. Arsip umum sengaja tidak dipakai karena label lisensinya sering keliru. Video YouTube atau TikTok orang lain tidak didukung.
- Jadwal yang terlewat karena komputer mati dikejar bila belum lewat 3 jam.
- Tautan di deskripsi YouTube Shorts tidak bisa diklik. Taruh alamat toko di profil kanal.
- YouTube dapat menolak monetisasi konten massal yang berulang. Beberapa video yang Anda periksa lebih aman daripada banyak video mirip.

## Keamanan

Dashboard dan n8n tidak boleh dibuka ke internet: dashboard tidak memiliki login. Dari VPS, akses lewat terowongan SSH: `ssh -L 8080:localhost:8080 -L 8081:localhost:8081 -L 5678:localhost:5678 user@server`. Hanya toko (port 8081) yang aman dipublikasikan, lewat reverse proxy dengan HTTPS; isi `PUBLIC_STORE_URL` dengan alamatnya.

## Mengembangkan

```sh
npm test            # butuh Node.js 24 dan ffmpeg
npm run workflow    # membuat ulang n8n/workflows setelah mengubah scripts/buat-workflow.mjs
```

Workflow hanya diimpor saat n8n pertama kali dijalankan. Untuk memasang versi baru, impor berkas JSON-nya lewat n8n.
