Perkakas yang sudah tersedia di film.js (jangan ditulis ulang, jangan pakai import, fetch, DOM, atau gambar luar):
W dan H lebar dan tinggi layar. Semua ukuran memakai satuan ini. (0,0) kiri atas.
scene(i, (c, t, p, L) => {...})  adegan untuk baris narasi ke-i (mulai 0). c: konteks Canvas 2D, t: detik sejak baris itu mulai, p: 0..1, L: {text, start, seconds, words}. Harus menggambar seluruh layar, dan hanya bergantung pada t.
cut(i, detik, (c, before, after, k) => {...})  peralihan dari baris i-1 ke i, k 0..1. before() dan after() menggambar adegannya; batasi dengan clip atau geser. Paling lama 0.5 detik.
over((c, g, i) => {...})  lapisan di atas semua adegan; g: detik sejak awal film.
at(i, 'kata') → detik saat kata itu diucapkan, dihitung sejak baris i mulai; until(i, 'kata') → saat kata itu selesai. Kata harus persis ada di baris itu. Pakai ini untuk semua kemunculan; jangan menulis detik tetap, sebab rekamannya bisa berubah.
loud(L.start + t) → kerasnya suara 0..1, untuk mulut.
sound(i, 'kata' atau detik, jenis, keras=1)  bunyi: pop, whoosh, ding, thump, click, paper, splash, rise, crash, sparkle, wind, step, boom, thunder, heart, door, knock, clock, bell, glass, sword, coin, gun, sting (kejutan). Panggil di luar scene. Hujan, laut, malam, langkah, dan peralihan dibunyikan otomatis dari naskah.
clamp lerp seg(t,a,b)→0..1  env(t,a,b,masuk,keluar)→0..1..0  ease.io .in .out .back .bounce (0..1) ease.spring(detik)  noise(x)→-1..1  rnd(benih)→fungsi acak tetap  twos(t,12)→t patah-patah  TAU
cache(kunci, w, h, (c,w,h)=>{...}) → gambar yang dibuat sekali; put(c, gambar, x, y, w, h). Wajib untuk latar, tekstur, dan butiran.
cam(c, {x, y, z, r}, c => {...})  kamera; titik (x,y) dunia di tengah layar.  place(c, x, y, skala, putar, c => {...})  skala boleh [sx, sy].
curve(c, [[x,y],...], tutup, kelengkungan)  jalur halus; lalu paint(c, isi, garis, tebal).  boil(titik, t, goyang, benih) → garis tangan yang hidup.
limb(c, ax, ay, bx, by, panjang1, panjang2, arah, tebal, warna, garis) → menggambar lengan/kaki bersendi, mengembalikan [ujung x, y, sendi x, y].
text(c, tulisan, x, y, {size, max, font, weight, fill, line, width, align, rows, reveal}) → selalu muat. Huruf: sans-serif, sans-serif-condensed, serif, casual, cursive, monospace.
Nama perkakas di atas, juga main, frame, shot, report, noise, hash, plain, canvas, FOTO, DATA, dan Film, sudah terpakai: jangan mendeklarasikannya lagi.
Math.random dan Date dilarang; pakai rnd dan t.
