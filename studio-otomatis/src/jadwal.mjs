import { satu, jalankan, setelan, catat, semua, ubahProduksi } from './db.mjs';

const MENIT = 60_000;
// Slot yang terlewat (komputer mati) masih dikejar selama 3 jam.
const TOLERANSI = 180 * MENIT;
const MACET = 90 * MENIT;

const dua = (n) => String(n).padStart(2, '0');

function slotPada(hari, jam) {
  const [h, m] = jam.split(':').map(Number);
  const waktu = new Date(hari.getFullYear(), hari.getMonth(), hari.getDate(), h, m);
  return { waktu: waktu.getTime(), kunci: `${waktu.getFullYear()}-${dua(waktu.getMonth() + 1)}-${dua(waktu.getDate())} ${jam}` };
}

const slotHari = (s, sekarang, geser) => {
  const hari = new Date(sekarang.getFullYear(), sekarang.getMonth(), sekarang.getDate() + geser);
  return s.hari.includes(hari.getDay()) ? s.jam.map((j) => slotPada(hari, j)) : [];
};

export function slotJatuhTempo(s, sekarang, sudahDipakai) {
  if (!s.aktif) return null;
  const t = sekarang.getTime();
  return [...slotHari(s, sekarang, -1), ...slotHari(s, sekarang, 0)].find(
    (x) => x.waktu <= t && t - x.waktu < TOLERANSI && x.waktu >= s.aktifSejak && !sudahDipakai(x.kunci)) ?? null;
}

export function slotBerikutnya(s, sekarang = new Date()) {
  if (!s.aktif) return null;
  for (let g = 0; g <= 7; g++) {
    const x = slotHari(s, sekarang, g).filter((y) => y.waktu > sekarang.getTime()).sort((a, b) => a.waktu - b.waktu)[0];
    if (x) return x.waktu;
  }
  return null;
}

/** Dipanggil n8n tiap menit. Mengembalikan id produksi yang harus dikerjakan, atau null. */
export function ambilTugas(divisi, sekarang = new Date()) {
  for (const p of semua("SELECT * FROM produksi WHERE divisi = ? AND status = 'berjalan' AND diubah < ?", divisi, sekarang.getTime() - MACET)) {
    gagalkan(p, 'Tidak ada kemajuan selama 90 menit.');
  }
  if (satu("SELECT 1 FROM produksi WHERE divisi = ? AND status = 'berjalan'", divisi)) return null;

  let id = satu("SELECT id FROM produksi WHERE divisi = ? AND status = 'antre' ORDER BY id", divisi)?.id;
  if (!id) {
    const slot = slotJatuhTempo(setelan(divisi), sekarang,
      (k) => satu('SELECT 1 FROM produksi WHERE divisi = ? AND slot = ?', divisi, k));
    if (!slot) return null;
    id = antrekan(divisi, slot.kunci);
  }
  jalankan("UPDATE produksi SET status = 'berjalan', tahap = 'ide', diubah = ? WHERE id = ?", Date.now(), id);
  catat(divisi, 'ide', 'Mulai mencari ide.', 'mulai', id);
  return id;
}

export const antrekan = (divisi, slot = null) =>
  Number(jalankan("INSERT INTO produksi (divisi, slot, status, dibuat, diubah) VALUES (?, ?, 'antre', ?, ?)",
    divisi, slot, Date.now(), Date.now()).lastInsertRowid);

export function gagalkan(p, pesan) {
  ubahProduksi(p.id, { status: 'gagal', catatan: pesan });
  catat(p.divisi, p.tahap ?? 'ide', pesan, 'gagal', p.id);
}
