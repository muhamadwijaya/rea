import { join } from 'node:path';
import { existsSync } from 'node:fs';
import { rm, readdir } from 'node:fs/promises';
import { DATA, satu, semua, jalankan, setelan, catat, ambilProduksi, ubahProduksi, folderProduksi } from './db.mjs';
import { DIVISI } from './divisi.mjs';
import { ambilTugas, gagalkan } from './jadwal.mjs';
import { Galat, bacaIde, bacaNaskah, bacaKurasi, bacaTinjauan, susunDeskripsi } from './konten.mjs';
import { ambil, buatSuara, buatVisual, renderNarasi, renderKlip, periksa } from './media.mjs';
import { cariArsip, unduhSumber, transkripsikan } from './sumber.mjs';
import * as yt from './youtube.mjs';

async function tren() {
  try {
    const r = await ambil('https://trends.google.com/trending/rss?geo=ID', { signal: AbortSignal.timeout(6000) });
    return [...(await r.text()).matchAll(/<item>\s*<title>([^<]+)/g)].slice(0, 12).map((m) => m[1]);
  } catch {
    return []; // Tren hanya bahan tambahan; riset tetap berjalan tanpanya.
  }
}

const produkUntuk = (p) => (p.isi.produkId ? satu('SELECT * FROM produk WHERE id = ?', p.isi.produkId) : null);

/** n8n menanyakan pekerjaan; jawabannya memuat semua konteks untuk para agen AI. */
export async function absen(divisi) {
  const id = ambilTugas(divisi);
  if (!id) return { ada: false };
  const s = setelan(divisi);
  const isi = {};
  const usulan = satu('SELECT * FROM ide WHERE divisi = ? AND dipakai = 0 ORDER BY id', divisi);
  let produk = null;
  if (divisi === 'affiliate') {
    produk = satu(`SELECT p.* FROM produk p WHERE p.arsip = 0
      ORDER BY (SELECT COUNT(*) FROM produksi x WHERE json_extract(x.isi, '$.produkId') = p.id), p.id`);
    if (!produk) {
      gagalkan(ambilProduksi(id), 'Belum ada produk. Tambahkan produk dengan tautan afiliasi terlebih dahulu.');
      return { ada: false };
    }
    isi.produkId = produk.id;
  }
  if (usulan) {
    jalankan('UPDATE ide SET dipakai = 1 WHERE id = ?', usulan.id);
    if (usulan.sumber) isi.sumberPilihan = { judul: usulan.teks, berkas: usulan.sumber };
  }
  ubahProduksi(id, { isi });
  return {
    ada: true, id,
    niche: s.niche, gaya: s.gaya, durasi: s.durasi, jumlahAdegan: Math.max(4, Math.round(s.durasi / 7)),
    tanggal: new Date().toLocaleDateString('id-ID', { dateStyle: 'full' }),
    usulan: usulan?.teks ?? '',
    produk: produk ? `${produk.nama}. ${produk.deskripsi} Harga: ${produk.harga || 'tidak disebutkan'}` : '',
    riwayat: semua('SELECT judul FROM produksi WHERE divisi = ? AND judul IS NOT NULL ORDER BY id DESC LIMIT 40', divisi).map((r) => r.judul),
    tren: divisi === 'affiliate' || divisi === 'masak' ? await tren() : [],
  };
}

const TAHAP = {
  async ide(p, { teks }) {
    const ide = bacaIde(teks);
    return { judul: ide.judul, isi: { ide }, pesan: `Ide dipilih: ${ide.judul}`, balasan: ide };
  },

  async sumber(p) {
    const dir = folderProduksi(p.id);
    const pilihan = p.isi.sumberPilihan;
    let sumber;
    if (pilihan) {
      const url = /^https?:/.test(pilihan.berkas);
      const berkas = url ? join(dir, await unduhSumber(pilihan.berkas, dir)) : join(DATA, 'sumber', pilihan.berkas);
      sumber = { judul: pilihan.judul, berkas };
    } else {
      const a = await cariArsip(p.isi.ide.kataKunci || p.isi.ide.judul,
        (k) => satu("SELECT 1 FROM produksi WHERE json_extract(isi, '$.sumber.kunci') = ?", k));
      sumber = { ...a, berkas: join(dir, await unduhSumber(a.url, dir)) };
    }
    return { isi: { sumber }, pesan: `Sumber siap: ${sumber.judul}` };
  },

  async transkrip(p) {
    const transkrip = await transkripsikan(p.isi.sumber.berkas, folderProduksi(p.id));
    return {
      isi: { transkrip }, pesan: `Transkrip selesai, ${transkrip.length} kalimat.`,
      balasan: { judul: p.isi.sumber.judul, transkrip: transkrip.map((s) => `[${s.mulai.toFixed(1)}-${s.akhir.toFixed(1)}] ${s.teks}`).join('\n').slice(0, 60_000) },
    };
  },

  async naskah(p, { teks }) {
    const naskah = p.divisi === 'clipper' ? bacaKurasi(teks, p.isi.transkrip) : bacaNaskah(teks);
    const pesan = naskah.adegan ? `Naskah selesai, ${naskah.adegan.length} adegan.` : `Momen dipilih, ${Math.round(naskah.akhir - naskah.mulai)} detik.`;
    return { judul: naskah.judul, isi: { naskah }, pesan, balasan: { naskah } };
  },

  async tinjau(p, { teks }) {
    const tinjauan = bacaTinjauan(teks);
    return { isi: { tinjauan }, pesan: tinjauan.lolos ? 'Naskah lolos tinjauan.' : `Naskah ditandai: ${tinjauan.alasan}` };
  },

  async suara(p) {
    const dir = folderProduksi(p.id), durasi = [];
    for (const [i, a] of p.isi.naskah.adegan.entries()) durasi.push(await buatSuara(a.narasi, setelan(p.divisi).suara, join(dir, `a${i}.mp3`)));
    return { isi: { durasi }, pesan: `Narasi selesai, ${Math.round(durasi.reduce((a, b) => a + b, 0))} detik.` };
  },

  async visual(p) {
    const dir = folderProduksi(p.id), visual = [];
    const gambar = produkUntuk(p)?.gambar;
    for (const i of p.isi.naskah.adegan.keys()) visual.push(await buatVisual(p.divisi, p.isi.naskah, i, dir, gambar && join(DATA, 'produk', gambar)));
    const kurang = visual.filter((v) => v.jenis === 'sementara');
    return {
      isi: { visual, kredit: [...new Set(visual.map((v) => v.kredit).filter(Boolean))] },
      pesan: kurang.length ? `${kurang.length} dari ${visual.length} adegan hanya memakai latar polos: ${kurang[0].sebab}` : `${visual.length} visual siap.`,
    };
  },

  async render(p) {
    const dir = folderProduksi(p.id), { naskah } = p.isi;
    if (p.divisi === 'clipper') await renderKlip(dir, p.isi.sumber.berkas, naskah);
    else await renderNarasi(dir, naskah, p.isi.visual, p.isi.durasi);
    return { pesan: 'Video selesai disusun.' };
  },

  async qc(p) {
    const f = await periksa(join(folderProduksi(p.id), 'video.mp4'));
    const temuan = [];
    if (!f.audio) temuan.push('Video tidak bersuara.');
    if (f.video?.width !== 1080 || f.video?.height !== 1920) temuan.push('Ukuran video bukan 1080x1920.');
    if (f.durasi < 8 || f.durasi > 180) temuan.push(`Durasi ${Math.round(f.durasi)} detik di luar batas 8 sampai 180.`);
    if (!p.isi.tinjauan?.lolos) temuan.push(p.isi.tinjauan?.alasan || 'Naskah tidak lolos tinjauan.');
    if (p.isi.visual?.some((v) => v.jenis === 'sementara')) temuan.push('Sebagian adegan hanya memakai latar polos.');
    await bersihkan(p.id);
    return { isi: { temuan, detik: f.durasi }, pesan: temuan.length ? `Ditahan: ${temuan.join(' ')}` : 'Lolos pemeriksaan mutu.' };
  },

  async terbit(p) {
    const s = setelan(p.divisi);
    if (p.isi.temuan.length) return { status: 'review', catatan: p.isi.temuan.join(' '), pesan: 'Menunggu keputusan Anda karena ada temuan QC.' };
    if (s.mode === 'tinjau') return { status: 'review', pesan: 'Menunggu persetujuan Anda.' };
    return terbitkan(p);
  },
};

/** Kegagalan unggah tidak membuang video: statusnya "siap" dan dapat diunggah ulang. */
async function terbitkan(p) {
  if (!yt.akun(p.divisi)) return { status: 'siap', catatan: 'Kanal YouTube belum terhubung.', pesan: 'Video siap, tetapi kanal YouTube belum terhubung.' };
  const minta = setelan(p.divisi).privasi;
  try {
    const h = await yt.unggah(p, join(folderProduksi(p.id), 'video.mp4'), susunDeskripsi(p, produkUntuk(p), process.env.PUBLIC_STORE_URL), minta);
    const beda = h.privasi && h.privasi !== minta ? ` YouTube mengubah privasi menjadi ${h.privasi}.` : '';
    return { status: 'terbit', youtube_id: h.id, catatan: beda.trim() || null, pesan: `Terunggah ke YouTube (${h.privasi ?? minta}).${beda}`, tingkat: 'selesai' };
  } catch (e) {
    return { status: 'siap', catatan: e.message, pesan: `Unggah gagal: ${e.message}`, tingkat: 'gagal' };
  }
}

async function bersihkan(id) {
  const dir = folderProduksi(id);
  await Promise.all((await readdir(dir)).filter((f) => f !== 'video.mp4').map((f) => rm(join(dir, f))));
}

export async function kerjakan(id, tahap, masukan = {}) {
  const p = ambilProduksi(id);
  if (!p) throw new Galat('Produksi tidak ditemukan.', 404);
  const urutan = DIVISI[p.divisi].tahap;
  if (!urutan.includes(tahap)) throw new Galat(`Tahap "${tahap}" tidak ada di divisi ini.`, 404);
  if (p.status !== 'berjalan' || p.tahap !== tahap) throw new Galat(`Produksi berstatus ${p.status} pada tahap ${p.tahap}, bukan ${tahap}.`, 409);
  try {
    const h = await TAHAP[tahap](p, masukan);
    const kini = ambilProduksi(id);
    if (kini.status !== 'berjalan') throw new Galat('Produksi sudah dihentikan.', 409);
    const lanjut = urutan[urutan.indexOf(tahap) + 1] ?? tahap;
    ubahProduksi(id, {
      tahap: lanjut, status: h.status ?? 'berjalan', judul: h.judul ?? p.judul, isi: { ...p.isi, ...h.isi },
      catatan: h.catatan ?? null, youtube_id: h.youtube_id ?? null,
    });
    catat(p.divisi, tahap, h.pesan, h.tingkat ?? 'selesai', id);
    return { ok: true, id, ...h.balasan };
  } catch (e) {
    if (e.kode !== 409) lapor(id, e.message);
    await bersihkan(id);
    throw e;
  }
}

/** Dipakai n8n bila sebuah node gagal. Kegagalan yang sudah tercatat tidak dicatat dua kali. */
export function lapor(id, pesan) {
  const p = ambilProduksi(id);
  if (p?.status === 'berjalan') gagalkan(p, String(pesan || 'Kesalahan tidak dikenal di n8n.').slice(0, 500));
}

const sedangUnggah = new Set();
export async function setujui(id) {
  const p = ambilProduksi(id);
  if (!p || !['review', 'siap'].includes(p.status)) throw new Galat('Hanya video yang siap atau menunggu tinjauan yang dapat diunggah.', 409);
  if (sedangUnggah.has(id)) throw new Galat('Video ini sedang diunggah.', 409);
  sedangUnggah.add(id);
  try {
    const { pesan, tingkat, ...ubah } = await terbitkan(p);
    ubahProduksi(id, ubah);
    catat(p.divisi, 'terbit', pesan, tingkat ?? 'info', id);
  } finally {
    sedangUnggah.delete(id);
  }
}

export async function tolak(id) {
  const p = ambilProduksi(id);
  if (!p || ['terbit', 'ditolak'].includes(p.status)) throw new Galat('Produksi ini tidak dapat dihentikan.', 409);
  ubahProduksi(id, { status: 'ditolak' });
  // Bila masih berjalan, tahap yang aktif membersihkan berkasnya sendiri saat berhenti.
  if (p.status !== 'berjalan') await rm(folderProduksi(id), { recursive: true, force: true });
  catat(p.divisi, null, p.status === 'berjalan' || p.status === 'antre' ? 'Produksi dihentikan.' : 'Video ditolak.', 'info', id);
}

export const berkasVideo = (id) => {
  const f = join(DATA, 'produksi', String(id), 'video.mp4');
  return existsSync(f) ? f : null;
};

export function pulihkan() {
  for (const p of semua("SELECT * FROM produksi WHERE status = 'berjalan'")) gagalkan(p, 'Studio dimulai ulang saat produksi berjalan.');
}
