// Struktur perusahaan: empat divisi, masing-masing dengan tim dan jobdesk.
// `tahap` pada setiap peran adalah pekerjaan nyata di jalur produksi, sehingga
// dashboard dapat menunjukkan siapa yang sedang bekerja.

const NARASI = ['ide', 'naskah', 'tinjau', 'suara', 'visual', 'render', 'qc', 'terbit'];
const KLIP = ['ide', 'sumber', 'transkrip', 'naskah', 'tinjau', 'render', 'qc', 'terbit'];

const peran = (id, nama, tugas, tahap) => ({ id, nama, tugas, tahap });

export const DIVISI = {
  affiliate: {
    nama: 'Affiliate',
    tahap: NARASI,
    tim: [
      peran('riset', 'Analis Produk', 'Memilih produk yang paling jarang dipromosikan dan mencari sudut promosi dari tren hari ini.', ['ide']),
      peran('naskah', 'Copywriter', 'Menulis hook, manfaat, dan ajakan membeli tanpa klaim berlebihan.', ['naskah']),
      peran('suara', 'Pengisi Suara', 'Mengubah naskah menjadi narasi bahasa Indonesia.', ['suara']),
      peran('visual', 'Sinematografer', 'Mengumpulkan foto produk dan stok video vertikal.', ['visual']),
      peran('editor', 'Editor Video', 'Menyusun adegan, teks layar, dan subtitle.', ['render']),
      peran('qc', 'QC & Kepatuhan', 'Memeriksa klaim, mutu berkas, dan pernyataan tautan afiliasi.', ['tinjau', 'qc']),
      peran('terbit', 'Manajer Kanal', 'Mengunggah video beserta tautan produk.', ['terbit']),
    ],
    bawaan: { jam: ['09:00', '19:00'], niche: 'peralatan rumah tangga praktis dan terjangkau', gaya: 'ramah, jujur, seperti teman yang memberi rekomendasi', suara: 'wanita', durasi: 35 },
  },
  clipper: {
    nama: 'Clipper Video',
    tahap: KLIP,
    tim: [
      peran('riset', 'Pencari Sumber', 'Menentukan topik lalu mengambil video milik Anda atau arsip berlisensi bebas.', ['ide', 'sumber']),
      peran('transkrip', 'Transkriptor', 'Mengubah percakapan menjadi teks dengan penanda waktu.', ['transkrip']),
      peran('naskah', 'Kurator Momen', 'Memilih potongan paling menarik dan menulis judul serta subtitle.', ['naskah']),
      peran('editor', 'Editor Klip', 'Memotong, mengubah ke format vertikal, dan memasang subtitle.', ['render']),
      peran('qc', 'QC & Hak Cipta', 'Memeriksa konteks potongan, mutu berkas, dan kredit sumber.', ['tinjau', 'qc']),
      peran('terbit', 'Manajer Kanal', 'Mengunggah klip dengan kredit sumber.', ['terbit']),
    ],
    bawaan: { jam: ['12:00'], niche: 'film dokumenter klasik, sejarah, dan sains', gaya: 'judul yang membuat penasaran tetapi tidak menipu', suara: 'pria', durasi: 40 },
  },
  anak: {
    nama: 'Animasi Anak',
    tahap: NARASI,
    tim: [
      peran('riset', 'Perencana Edukasi', 'Memilih satu nilai atau pengetahuan sederhana untuk setiap episode.', ['ide']),
      peran('naskah', 'Penulis Cerita', 'Menulis cerita pendek dengan tokoh yang konsisten.', ['naskah']),
      peran('suara', 'Pendongeng', 'Membacakan cerita dengan bahasa yang mudah dipahami.', ['suara']),
      peran('visual', 'Ilustrator', 'Menggambar tokoh dan latar untuk setiap adegan.', ['visual']),
      peran('editor', 'Animator', 'Menggerakkan ilustrasi dan memasang teks cerita.', ['render']),
      peran('qc', 'QC Keamanan Anak', 'Menahan cerita yang menakutkan, berbahaya, atau berisi iklan.', ['tinjau', 'qc']),
      peran('terbit', 'Manajer Kanal', 'Mengunggah dengan penanda "dibuat untuk anak-anak".', ['terbit']),
    ],
    bawaan: { jam: ['15:30'], niche: 'cerita persahabatan hewan untuk anak 3 sampai 7 tahun', gaya: 'hangat, lucu, kalimat pendek', suara: 'wanita', durasi: 60 },
  },
  masak: {
    nama: 'Tutorial Masak',
    tahap: NARASI,
    tim: [
      peran('riset', 'Perencana Menu', 'Memilih masakan yang sedang dicari dan bahannya mudah didapat.', ['ide']),
      peran('naskah', 'Penulis Resep', 'Menulis takaran, langkah, waktu, dan suhu secara berurutan.', ['naskah']),
      peran('suara', 'Pemandu Suara', 'Membacakan langkah memasak dengan jelas.', ['suara']),
      peran('visual', 'Ilustrator Makanan', 'Menggambar bahan dan setiap langkah memasak.', ['visual']),
      peran('editor', 'Animator', 'Menggerakkan ilustrasi dan memasang takaran di layar.', ['render']),
      peran('qc', 'QC Dapur', 'Memeriksa urutan langkah, takaran, dan keamanan pangan.', ['tinjau', 'qc']),
      peran('terbit', 'Manajer Kanal', 'Mengunggah video beserta resep tertulis.', ['terbit']),
    ],
    bawaan: { jam: ['10:30', '16:30'], niche: 'masakan rumahan Indonesia dengan maksimal delapan bahan', gaya: 'praktis dan menggugah selera', suara: 'wanita', durasi: 50 },
  },
};

export const setelanBawaan = (divisi) => ({
  aktif: false,
  aktifSejak: 0,
  hari: [0, 1, 2, 3, 4, 5, 6],
  mode: 'otomatis',
  privasi: 'private',
  ...DIVISI[divisi].bawaan,
});

export const peranUntuk = (divisi, tahap) => DIVISI[divisi].tim.find((p) => p.tahap.includes(tahap))?.nama ?? 'Sistem';
