# FilaTune K2

Aplikasi Android offline berisi setting filamen profesional untuk printer 3D **Creality K2 Pro**:
semua keluarga filamen, empat ukuran nozzle, dan tujuh opsi hasil cetak, lengkap dengan parameter
yang bisa langsung dimasukkan ke Creality Print.

> Aplikasi independen, tidak berafiliasi dengan Creality. Nama produk disebut hanya untuk
> menunjukkan kompatibilitas.

## Isi

| Bagian | Isi |
| --- | --- |
| Filamen | 68 entri: 37 baris tabel resmi Creality, 24 filamen tambahan (rekomendasi umum), 7 material di luar kemampuan K2 Pro beserta alasannya |
| Nozzle | 0.2 / 0.4 / 0.6 / 0.8 mm, dengan blokir otomatis untuk kombinasi berisiko (mis. CF di 0.2 mm) |
| Opsi hasil | Detail Ultra, Kualitas Tinggi, Standar, Cepat/Draft, Kuat/Fungsional, Permukaan Halus, Mode Vas |
| Lembar parameter | Suhu, aliran & kalibrasi, pendinginan, retraksi, layer & lebar garis, dinding/atap/infill, kecepatan, akselerasi, adhesi & support (± 65 parameter, nama kolom Creality Print ditulis di setiap baris) |
| Panduan | Alur kalibrasi, troubleshooting, suhu chamber, CFS & spool, nozzle, layer pertama, filamen macet, TPU, CF/GF, multi-warna, glosarium, keamanan, tabel pengeringan |

Setiap nilai diberi label asal: **Resmi** (tabel Creality), **Umum** (rekomendasi umum),
atau **Turunan** (dihitung aplikasi).

## Cara menghitung

- Nilai dasar per filamen (suhu, pressure advance, MVS, flow ratio, kipas, retraksi) dipakai apa
  adanya untuk profil Standar dengan nozzle 0.4 mm.
- Opsi hasil mengatur tinggi layer (mengikuti pola profil Creality Print), dinding, atap/alas, infill,
  suhu, kipas, kecepatan, dan akselerasi.
- Kecepatan tiap fitur dibatasi MVS: `v ≤ MVS / (tinggi layer × lebar garis)`. Dinding luar dan
  permukaan atas memakai 80% MVS.
- Semua hasil dijepit ke batas K2 Pro: nozzle 300 °C, bed 110 °C, chamber 60 °C, 600 mm/s,
  20.000 mm/s², dan laju alir hotend 40 mm³/s.

## Struktur

```
app/src/main/java/com/filatune/k2/
├── backend/            # Kelompok backend (tanpa Android UI)
│   ├── model/          # K2Pro (batas mesin), Filament, ResultOption, ProfileValues
│   ├── data/           # FilamentCatalog, MaterialTraits, Guides, sumber
│   └── engine/         # ProfileEngine (perhitungan), ProfileSheet (lembar & teks bagikan)
└── ui/                 # Kelompok UI (Jetpack Compose)
    ├── theme/  components/  screens/  navigation/
```

## Build & uji

Butuh JDK 17 dan Android SDK 36 (`local.properties` berisi `sdk.dir`).

```bash
gradle :app:testDebugUnitTest   # uji data & mesin + tur layar Robolectric (screenshot di app/build/screenshots)
gradle :app:assembleRelease     # APK di app/build/outputs/apk/release
```

Tanpa `keystore.properties`, APK rilis ditandatangani dengan kunci debug agar bisa langsung dipasang.
Untuk distribusi, buat `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

Uji `ProfileEngineTest` memeriksa setiap kombinasi filamen × nozzle × opsi (lebih dari 1.000 profil)
terhadap batas mesin, batas MVS, dan rentang material, serta mencocokkan profil Standar 0.4 mm
dengan tabel resmi.

## Sumber

- [Creality Wiki — K2 Plus Recommended Filament Parameters](https://wiki.creality.com/en/k2-flagship-series/k2-plus/filament-parameters) (tabel parameter seri K2)
- [Creality Wiki — K2 Pro](https://wiki.creality.com/en/k2-flagship-series/k2-pro) dan [chamber temperature](https://wiki.creality.com/en/k2-flagship-series/k2-pro/chamber-temp)
- [Creality Wiki — CFS 2 supported filaments](https://wiki.creality.com/en/cfs-2/supported-filaments-precautions)
- [Creality Wiki — Filament drying](https://wiki.creality.com/en/filament-drying)
- [Creality Wiki — Print TPU filament](https://wiki.creality.com/en/k2-flagship-series/k2-plus/print-tpu-filament)
- [Creality Wiki — K2 Pro first layer](https://wiki.creality.com/en/k2-flagship-series/k2-pro/first-layer-adhesion-compression) dan [jammed filament](https://wiki.creality.com/en/k2-flagship-series/k2-pro/jammed-filament)

Tabel resmi diterbitkan untuk K2 Plus (seri K2). Aplikasi menerapkannya pada K2 Pro hanya di dalam
batas K2 Pro. Filamen di luar tabel memakai rentang umum produsen dan harus dikalibrasi.
