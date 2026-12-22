import http from 'node:http';
import { createReadStream, createWriteStream } from 'node:fs';
import { readFile, stat, rm } from 'node:fs/promises';
import { extname, join, basename } from 'node:path';
import { pipeline } from 'node:stream/promises';
import { randomUUID } from 'node:crypto';
import { DATA, satu, semua, jalankan, setelan, simpanSetelan, catat, daftarProduksi, adaDivisi } from './db.mjs';
import { DIVISI } from './divisi.mjs';
import { slotBerikutnya, antrekan } from './jadwal.mjs';
import { Galat } from './konten.mjs';
import { punyaGambarAI, unduh } from './media.mjs';
import * as produksi from './produksi.mjs';
import * as yt from './youtube.mjs';
import { buatToko } from './toko.mjs';

const E = process.env;
const PUBLIK = join(import.meta.dirname, '..', 'public');
const TIPE = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8' };
const absenTerakhir = {};

// Dashboard tidak punya login. Memeriksa Host mencegah situs lain menjangkaunya lewat DNS rebinding.
const HOST_SAH = new Set(['localhost', '127.0.0.1', 'studio', ...(E.DASHBOARD_URL ? [new URL(E.DASHBOARD_URL).hostname] : [])]);

const kirim = (res, kode, isi) => {
  res.writeHead(kode, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
  res.end(JSON.stringify(isi));
};

async function badan(req) {
  // JSON wajib: situs lain tidak dapat mengirimnya tanpa izin CORS.
  if (!req.headers['content-type']?.startsWith('application/json')) throw new Galat('Isi harus JSON.', 415);
  const c = [];
  let n = 0;
  for await (const d of req) { if ((n += d.length) > 2e6) throw new Galat('Isi terlalu besar.', 413); c.push(d); }
  try { return JSON.parse(Buffer.concat(c).toString() || '{}'); } catch { throw new Galat('JSON tidak sah.', 400); }
}

const teks = (v, maks, nama) => {
  const s = typeof v === 'string' ? v.trim().slice(0, maks) : '';
  if (!s && nama) throw new Galat(`${nama} wajib diisi.`, 400);
  return s;
};
const tautan = (v, nama) => {
  if (!URL.canParse(v) || !/^https?:$/.test(new URL(v).protocol)) throw new Galat(`${nama} harus diawali http:// atau https://.`, 400);
  return new URL(v).href;
};
const wajibDivisi = (d) => { if (!adaDivisi(d)) throw new Galat('Divisi tidak ditemukan.', 404); return d; };

function bacaSetelan(divisi, b) {
  const lama = setelan(divisi);
  const jam = [...new Set((Array.isArray(b.jam) ? b.jam : []).filter((j) => /^([01]\d|2[0-3]):[0-5]\d$/.test(j)))].sort();
  const hari = [...new Set((Array.isArray(b.hari) ? b.hari : []).filter((h) => Number.isInteger(h) && h >= 0 && h <= 6))].sort();
  if (!jam.length || !hari.length) throw new Galat('Pilih minimal satu jam dan satu hari.', 400);
  const salahSatu = (v, sah, bawaan) => (sah.includes(v) ? v : bawaan);
  return {
    ...lama, jam: jam.slice(0, 12), hari,
    niche: teks(b.niche, 300, 'Topik'), gaya: teks(b.gaya, 300, 'Gaya bahasa'),
    mode: salahSatu(b.mode, ['otomatis', 'tinjau'], lama.mode),
    privasi: salahSatu(b.privasi, ['private', 'unlisted', 'public'], lama.privasi),
    suara: salahSatu(b.suara, ['wanita', 'pria'], lama.suara),
    durasi: Math.min(150, Math.max(20, Number(b.durasi) || lama.durasi)),
  };
}

const awalHari = (geser = 0) => { const d = new Date(); return new Date(d.getFullYear(), d.getMonth(), d.getDate() + geser).getTime(); };
const JADI = "status IN ('terbit', 'siap', 'review')";

function ringkasan(divisi) {
  const s = setelan(divisi);
  const selesai = Object.fromEntries(semua("SELECT tahap, COUNT(*) n FROM aktivitas WHERE divisi = ? AND tingkat = 'selesai' AND produksi_id IS NOT NULL GROUP BY tahap", divisi).map((r) => [r.tahap, r.n]));
  const kini = satu("SELECT id, tahap, judul FROM produksi WHERE divisi = ? AND status = 'berjalan'", divisi) ?? null;
  return {
    id: divisi, nama: DIVISI[divisi].nama, setelan: s, kanal: yt.akun(divisi), kini, berikutnya: slotBerikutnya(s),
    tim: DIVISI[divisi].tim.map((p) => ({ ...p, selesai: Math.max(...p.tahap.map((t) => selesai[t] ?? 0)), bekerja: Boolean(kini && p.tahap.includes(kini.tahap)) })),
    angka: satu(`SELECT COUNT(*) FILTER (WHERE status = 'terbit') terbit, COUNT(*) FILTER (WHERE status = 'review') review,
      COUNT(*) FILTER (WHERE status = 'siap') siap, COUNT(*) FILTER (WHERE status = 'gagal') gagal, COUNT(*) FILTER (WHERE status = 'antre') antre,
      COUNT(*) FILTER (WHERE ${JADI} AND dibuat >= ?) hariIni, COALESCE(SUM(tayangan), 0) tayangan FROM produksi WHERE divisi = ?`, awalHari(), divisi),
  };
}

const kesiapan = () => [
  ['otak', 'Otak n8n', Object.keys(DIVISI).every((d) => Date.now() - (absenTerakhir[d] ?? 0) < 180_000), 'Buka n8n dan pastikan keempat workflow aktif.'],
  ['llm', 'AI penulis (LLM)', Boolean(E.LLM_API_KEY), 'Isi LLM_API_KEY.'],
  ['gambar', 'Gambar AI (Cloudflare)', punyaGambarAI(), 'Isi CF_ACCOUNT_ID dan CF_API_TOKEN.'],
  ['stok', 'Stok video (Pexels)', Boolean(E.PEXELS_API_KEY), 'Isi PEXELS_API_KEY.'],
  ['transkrip', 'Transkrip (Groq)', Boolean(E.GROQ_API_KEY), 'Isi GROQ_API_KEY.'],
  ['youtube', 'Izin YouTube (Google OAuth)', yt.oauthSiap(), 'Isi GOOGLE_CLIENT_ID dan GOOGLE_CLIENT_SECRET.'],
].map(([id, nama, ok, saran]) => ({ id, nama, ok, saran }));

const PRODUK = 'SELECT p.*, (SELECT COUNT(*) FROM klik k WHERE k.produk_id = p.id) klik FROM produk p WHERE arsip = 0 ORDER BY id DESC';

const RUTE = {
  'GET /api/status': () => ({
    zona: Intl.DateTimeFormat().resolvedOptions().timeZone,
    perusahaan: E.NAMA_PERUSAHAAN || 'Studio Otomatis',
    divisi: Object.keys(DIVISI).map(ringkasan),
    aktivitas: semua('SELECT * FROM aktivitas ORDER BY id DESC LIMIT 40'),
    kesiapan: kesiapan(),
    klik: satu('SELECT COUNT(*) n FROM klik').n,
    grafik: Array.from({ length: 14 }, (_, i) => {
      const dari = awalHari(i - 13);
      const n = Object.fromEntries(semua(`SELECT divisi, COUNT(*) n FROM produksi WHERE ${JADI} AND dibuat >= ? AND dibuat < ? GROUP BY divisi`, dari, awalHari(i - 12)).map((r) => [r.divisi, r.n]));
      return { hari: dari, ...n };
    }),
  }),
  'GET /api/divisi/:d': (_, d) => ({
    produksi: daftarProduksi(wajibDivisi(d)).map(({ isi, ...p }) => ({ ...p, detik: isi.detik, video: Boolean(produksi.berkasVideo(p.id)) })),
    ide: semua('SELECT * FROM ide WHERE divisi = ? AND dipakai = 0 ORDER BY id', d),
    produk: d === 'affiliate' ? semua(PRODUK) : [],
  }),
  'POST /api/divisi/:d/setelan': async (req, d) => { simpanSetelan(wajibDivisi(d), bacaSetelan(d, await badan(req))); catat(d, null, 'Pengaturan divisi diperbarui.'); },
  'POST /api/divisi/:d/aktif': async (req, d) => {
    const aktif = (await badan(req)).aktif === true;
    simpanSetelan(wajibDivisi(d), { ...setelan(d), aktif, aktifSejak: Date.now() });
    catat(d, null, aktif ? 'Jadwal otomatis dinyalakan.' : 'Jadwal otomatis dimatikan.');
  },
  'POST /api/divisi/:d/produksi': async (req, d) => {
    await badan(req);
    if (satu("SELECT COUNT(*) n FROM produksi WHERE divisi = ? AND status = 'antre'", wajibDivisi(d)).n >= 10) throw new Galat('Antrean sudah berisi 10 video.', 409);
    catat(d, null, 'Meminta satu video baru.', 'info', antrekan(d));
  },
  'POST /api/divisi/:d/ide': async (req, d) => {
    const b = await badan(req);
    let sumber = null;
    if (wajibDivisi(d) === 'clipper') {
      if (b.punyaHak !== true) throw new Galat('Pastikan Anda memiliki hak atas video sumber.', 400);
      sumber = b.berkas ? basename(teks(b.berkas, 100)) : tautan(b.sumber, 'Tautan video');
      if (b.berkas) await stat(join(DATA, 'sumber', sumber)).catch(() => { throw new Galat('Berkas unggahan tidak ditemukan.', 400); });
    }
    jalankan('INSERT INTO ide (divisi, teks, sumber) VALUES (?, ?, ?)', d, teks(b.teks, 500, 'Ide'), sumber);
  },
  'PUT /api/sumber': async (req) => {
    if (!req.headers['content-type']?.startsWith('video/')) throw new Galat('Pilih berkas video.', 415);
    const berkas = `${randomUUID()}.mp4`, tujuan = join(DATA, 'sumber', berkas);
    try { await pipeline(req, createWriteStream(tujuan)); } catch (e) { await rm(tujuan, { force: true }); throw e; }
    return { berkas };
  },
  'DELETE /api/ide/:id': (_, id) => { jalankan('DELETE FROM ide WHERE id = ?', id); },
  'POST /api/produk': async (req) => {
    const b = await badan(req);
    const link = tautan(b.link, 'Tautan afiliasi'), nama = teks(b.nama, 120, 'Nama produk'), deskripsi = teks(b.deskripsi, 800, 'Keunggulan produk');
    let gambar = null;
    if (b.gambar) {
      gambar = `${randomUUID()}.img`;
      await unduh(tautan(b.gambar, 'Tautan foto'), join(DATA, 'produk', gambar), { maks: 15e6, jenis: 'image/' });
    }
    jalankan('INSERT INTO produk (nama, deskripsi, harga, link, gambar, dibuat) VALUES (?, ?, ?, ?, ?, ?)', nama, deskripsi, teks(b.harga, 40), link, gambar, Date.now());
  },
  'DELETE /api/produk/:id': (_, id) => { jalankan('UPDATE produk SET arsip = 1 WHERE id = ?', id); },
  'POST /api/produksi/:id/setujui': async (req, id) => { await badan(req); await produksi.setujui(Number(id)); },
  'POST /api/produksi/:id/tolak': async (req, id) => { await badan(req); await produksi.tolak(Number(id)); },
  'POST /api/youtube/:d/putus': async (req, d) => { await badan(req); yt.putuskan(wajibDivisi(d)); },
  // Dipanggil oleh n8n
  'POST /api/otak/absen': async (req) => { const { divisi } = await badan(req); absenTerakhir[wajibDivisi(divisi)] = Date.now(); return produksi.absen(divisi); },
  'POST /api/otak/:id/lapor': async (req, id) => { produksi.lapor(Number(id), (await badan(req)).pesan); },
  'POST /api/otak/:id/tahap/:t': async (req, id, t) => produksi.kerjakan(Number(id), t, await badan(req)),
};
const POLA = Object.entries(RUTE).map(([k, f]) => {
  const [m, p] = k.split(' ');
  return { m, re: new RegExp(`^${p.replace(/:\w+/g, '([\\w-]+)')}$`), f };
});

async function kirimVideo(req, res, id) {
  const file = produksi.berkasVideo(Number(id));
  if (!file) throw new Galat('Video tidak ditemukan.', 404);
  const { size } = await stat(file);
  const m = /^bytes=(\d*)-(\d*)$/.exec(req.headers.range ?? '');
  let a = 0, b = size - 1;
  if (m && (m[1] || m[2])) {
    if (m[1]) { a = Number(m[1]); if (m[2]) b = Math.min(b, Number(m[2])); } else a = Math.max(0, size - Number(m[2]));
    if (a > b) { res.writeHead(416, { 'content-range': `bytes */${size}` }); return res.end(); }
    res.statusCode = 206;
    res.setHeader('content-range', `bytes ${a}-${b}/${size}`);
  }
  res.setHeader('content-type', 'video/mp4');
  res.setHeader('accept-ranges', 'bytes');
  res.setHeader('content-length', b - a + 1);
  await pipeline(createReadStream(file, { start: a, end: b }), res).catch(() => {}); // pemutar sering memutus lebih awal
}

export async function tangani(req, res) {
  try {
    const u = new URL(req.url, 'http://x');
    if (!HOST_SAH.has((req.headers.host ?? '').replace(/:\d+$/, ''))) throw new Galat('Host tidak diizinkan.', 403);
    let m;
    if (req.method === 'GET') {
      if ((m = /^\/video\/(\d+)$/.exec(u.pathname))) return await kirimVideo(req, res, m[1]);
      if ((m = /^\/oauth\/mulai\/(\w+)$/.exec(u.pathname))) { res.writeHead(302, { location: yt.urlIzin(wajibDivisi(m[1])) }); return res.end(); }
      if (u.pathname === '/oauth/callback') {
        const d = await yt.terimaIzin(u.searchParams.get('state'), u.searchParams.get('code'));
        res.writeHead(302, { location: `/#${d}` }); return res.end();
      }
      const nama = u.pathname === '/' ? 'index.html' : u.pathname.slice(1);
      if (['index.html', 'app.js', 'style.css'].includes(nama)) {
        res.writeHead(200, { 'content-type': TIPE[extname(nama)], 'cache-control': 'no-cache' });
        return res.end(await readFile(join(PUBLIK, nama)));
      }
    }
    for (const r of POLA) {
      if (r.m === req.method && (m = r.re.exec(u.pathname))) return kirim(res, 200, (await r.f(req, ...m.slice(1))) ?? { ok: true });
    }
    throw new Galat('Halaman tidak ditemukan.', 404);
  } catch (e) {
    if (!(e instanceof Galat)) console.error(e);
    if (res.headersSent) return res.destroy();
    kirim(res, e.kode && Number.isInteger(e.kode) ? e.kode : 500, { galat: e instanceof Galat ? e.message : 'Kesalahan internal, lihat log studio.' });
  }
}

if (import.meta.main) {
  produksi.pulihkan();
  // Unggahan video besar boleh berlangsung lama.
  http.createServer({ requestTimeout: 60 * 60_000 }, tangani).listen(Number(E.PORT) || 8080, () => console.log('Dashboard: http://localhost:8080'));
  http.createServer(buatToko(PRODUK)).listen(Number(E.PORT_TOKO) || 8081, () => console.log('Toko: http://localhost:8081'));
  setInterval(yt.segarkanTayangan, 60 * 60_000);
}
