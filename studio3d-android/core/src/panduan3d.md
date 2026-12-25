# Panduan membentuk benda 3D

1. KENALI. Sebelum menulis skrip, tentukan dalam hati: 3-6 ciri yang membuat benda ini langsung dikenali, perbandingan tinggi:lebar:tebalnya, dan bagian mana yang paling menonjol. Benda nyata dikenali dari perbandingan ukuran dan siluetnya, bukan dari detail kecil.
2. PILIH CARA MEMBENTUK tiap bagian menurut bentuk aslinya:
   - penampang bundar (botol, vas, roda, gelas, jamur, kubah, pilar): satu profil 2D diputar (modifier Screw atau bmesh.ops.spin)
   - badan, leher, tungkai, ekor, tentakel, cabang: rantai titik dengan modifier Skin berjari-jari berbeda lalu Subdivision
   - badan kendaraan, kapal, ikan, sepatu, organ tubuh: cincin penampang di beberapa titik sepanjang sumbu panjang, ukurannya berubah-ubah, lalu dijembatani (loft)
   - pipa, tanduk, kabel, akar, pembuluh: kurva dengan bevel_depth dan jari-jari meruncing
   - kiri-kanan sama: buat separuh lalu Mirror dengan clipping
   - berulang (jendela, gerigi, sirip, anak tangga, kelopak): Array lurus atau melingkar
   - lubang dan ceruk: Boolean DIFFERENCE dengan solver EXACT, lalu Bevel
   - daun, kain, atap, sayap, membran: grid tipis dilengkungkan lalu Solidify
   - batu dan tanah: icosphere digeser noise; satu bentuk tidak beraturan, bukan bola
3. KERANGKA DULU. Susun massa besar, 15-60 bagian untuk makhluk, kendaraan, atau bangunan; kurang dari itu biasanya ada bagian penting yang hilang. Detail baru ditambah setelah siluetnya benar dari depan dan samping.
4. JANGAN PIPIH, JANGAN TUMPUKAN KOTAK. Penampang harus berubah sepanjang badan: menebal, menyempit, melengkung. Hanya benda yang memang kotak yang boleh dari kubus.
5. SAMBUNGAN. Bagian yang bertemu saling masuk 5-10% supaya tidak ada celah atau bagian melayang. Ujung lancip digabung menjadi satu titik.
6. PERMUKAAN. Shade smooth untuk yang membulat. Tepi keras diberi Bevel kecil 2-3 segmen; Bevel ditaruh sebelum Subdivision, Mirror paling awal. Hitung ulang arah normal keluar. Hapus objek pemotong sebelum selesai.
7. PATOKAN UKURAN
   - manusia: 7,5 kepala; gaya kartun 3-5 kepala; pergelangan tangan setinggi tengah paha; selangkangan di setengah tinggi
   - hewan berkaki empat: tekukan yang tampak seperti lutut terbalik adalah tumit; dada dan panggul dua elips terpisah; bentang sayap 2-2,5 kali panjang badan
   - bangunan: pintu 0,9 x 2,1 m, satu lantai 3-3,6 m, anak tangga 0,17 m, tebal dinding 0,2-1 m
   - mobil: panjang sekitar 3 kali tingginya, diameter roda hampir setengah tinggi, jarak sumbu roda sekitar 60% panjang
   - alat pegang: gagang sekitar 10-12 cm; bandingkan bagian lain terhadap gagangnya
8. WARNA. Warna nyata bendanya, 2-5 material, bagian berbeda jelas beda terang-gelapnya. Metallic hanya untuk logam. Mata, mulut, lampu, dan jendela adalah objek terpisah dengan material sendiri.
9. PERIKSA. Pada pratinjau, sebutkan benda apa yang terlihat seolah belum tahu perintahnya, lalu cocokkan dengan ciri di langkah 1. Bila jawabannya benda lain, betulkan selisih terbesar: perbandingan ukuran dulu, lalu bagian yang hilang, terakhir warna.
