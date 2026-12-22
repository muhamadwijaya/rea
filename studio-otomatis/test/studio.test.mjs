import test, { after } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const dir = mkdtempSync(join(tmpdir(), 'studio-'));
for (const k of ['CF_ACCOUNT_ID', 'CF_API_TOKEN', 'PEXELS_API_KEY']) delete process.env[k];
Object.assign(process.env, { DATA_DIR: dir, TTS_ENGINE: 'uji', GOOGLE_CLIENT_ID: 'id', GOOGLE_CLIENT_SECRET: 'rahasia' });
const { slotJatuhTempo, slotBerikutnya, ambilTugas, antrekan } = await import('../src/jadwal.mjs');
const { bacaNaskah, bacaKurasi, susunDeskripsi } = await import('../src/konten.mjs');
const { pecahSubtitle } = await import('../src/media.mjs');
const { ambilProduksi, ubahProduksi, folderProduksi } = await import('../src/db.mjs');
const { tangani } = await import('../src/server.mjs');

const server = http.createServer(tangani);
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const url = `http://127.0.0.1:${server.address().port}`;
after(() => { server.close(); rmSync(dir, { recursive: true, force: true }); });
const post = async (jalur, isi, headers = {}) => {
  const r = await fetch(`${url}/api/${jalur}`, { method: 'POST', headers: { 'content-type': 'application/json', ...headers }, body: JSON.stringify(isi) });
  return { kode: r.status, ...(await r.json()) };
};
const jsonAI = (o) => ({ teks: `\`\`\`json\n${JSON.stringify(o)}\n\`\`\`` });

const s = { aktif: true, aktifSejak: 0, hari: [0, 1, 2, 3, 4, 5, 6], jam: ['09:00', '19:00'] };
const pada = (h, m = 0) => new Date(2026, 5, 10, h, m);

test('slot dikejar dalam 3 jam, tidak dua kali, dan tidak sebelum jadwal dinyalakan', () => {
  const belum = () => false;
  assert.equal(slotJatuhTempo(s, pada(8, 59), belum), null);
  assert.equal(slotJatuhTempo(s, pada(9), belum).kunci, '2026-06-10 09:00');
  assert.equal(slotJatuhTempo(s, pada(12, 1), belum), null);
  assert.equal(slotJatuhTempo(s, pada(9, 5), () => true), null);
  assert.equal(slotJatuhTempo({ ...s, aktifSejak: pada(9, 2).getTime() }, pada(9, 5), belum), null);
  assert.equal(slotJatuhTempo({ ...s, aktif: false }, pada(9), belum), null);
  // Slot larut malam masih dikejar setelah pergantian hari.
  assert.equal(slotJatuhTempo({ ...s, jam: ['23:30'] }, new Date(2026, 5, 11, 0, 10), belum).kunci, '2026-06-10 23:30');
  assert.equal(slotBerikutnya(s, pada(20)), new Date(2026, 5, 11, 9).getTime());
});

test('satu divisi hanya mengerjakan satu video pada satu waktu', () => {
  antrekan('anak'); antrekan('anak');
  const id = ambilTugas('anak');
  assert.ok(id);
  assert.equal(ambilTugas('anak'), null);
  const nanti = new Date(Date.now() + 91 * 60_000);
  assert.notEqual(ambilTugas('anak', nanti), id);
  assert.equal(ambilProduksi(id).status, 'gagal');
});

test('jawaban AI yang rusak ditolak', () => {
  assert.throws(() => bacaNaskah('maaf, tidak bisa'), /JSON/);
  assert.throws(() => bacaNaskah('{"judul":"a","adegan":[{"narasi":"x","visual":"y"}]}'), /3 adegan/);
  const tr = [{ mulai: 0, akhir: 30, teks: 'satu' }, { mulai: 30, akhir: 50, teks: 'dua' }];
  assert.throws(() => bacaKurasi('{"mulai":0,"akhir":3,"judul":"a"}', tr), /tidak sah/);
  const k = bacaKurasi('{"mulai":20,"akhir":999,"judul":"a"}', tr);
  assert.equal(k.akhir, 50);
  assert.deepEqual(k.subtitle, [{ mulai: 0, akhir: 10, teks: 'satu' }, { mulai: 10, akhir: 30, teks: 'dua' }]);
});

test('deskripsi affiliate selalu memuat tautan dan pernyataan afiliasi', () => {
  const p = { divisi: 'affiliate', isi: { naskah: { deskripsi: 'Bagus <b>', tagar: ['dapur'] } } };
  const d = susunDeskripsi(p, { id: 7, nama: 'Panci', link: 'https://toko.test/x' }, '');
  assert.match(d, /https:\/\/toko\.test\/x/);
  assert.match(d, /tautan afiliasi/);
  assert.doesNotMatch(d, /[<>]/);
  assert.match(susunDeskripsi(p, { id: 7, nama: 'Panci', link: 'x' }, 'https://a.test/'), /https:\/\/a\.test\/go\/7/);
});

test('subtitle menutupi seluruh narasi', () => {
  const p = pecahSubtitle('satu dua tiga empat lima enam tujuh', 7);
  assert.equal(p.length, 2);
  assert.equal(p[0].akhir, p[1].mulai);
  assert.ok(Math.abs(p[1].akhir - 7) < 1e-9);
});

test('host asing dan permintaan bukan JSON ditolak', async () => {
  const kode = await new Promise((ok) => http.get(`${url}/api/status`, { headers: { host: 'jahat.test' } }, (r) => { r.resume(); ok(r.statusCode); }));
  assert.equal(kode, 403);
  assert.equal((await post('divisi/masak/aktif', { aktif: true }, { 'content-type': 'text/plain' })).kode, 415);
});

test('affiliate tanpa produk gagal dengan penjelasan', async () => {
  await post('divisi/affiliate/produksi', {});
  assert.equal((await post('otak/absen', { divisi: 'affiliate' })).ada, false);
  const r = await (await fetch(`${url}/api/divisi/affiliate`)).json();
  assert.match(r.produksi[0].catatan, /Belum ada produk/);
});

test('jalur lengkap menghasilkan video, dan latar polos ditahan untuk ditinjau', { timeout: 120_000 }, async () => {
  await post('divisi/masak/produksi', {});
  const { id } = await post('otak/absen', { divisi: 'masak' });
  const tahap = (t, isi = {}) => post(`otak/${id}/tahap/${t}`, isi);
  assert.equal((await tahap('render')).kode, 409);
  assert.equal((await tahap('ide', jsonAI({ judul: 'Nasi goreng', ringkasan: 'Cepat.' }))).judul, 'Nasi goreng');
  const adegan = Array.from({ length: 5 }, (_, i) => ({ narasi: `Langkah ${i}, {aduk} rata.`, visual: 'pan', teks_layar: '2 menit' }));
  assert.equal((await tahap('naskah', jsonAI({ judul: 'Nasi goreng', deskripsi: 'Resep', adegan }))).naskah.adegan.length, 5);
  for (const [t, isi] of [['tinjau', jsonAI({ lolos: true })], ['suara'], ['visual'], ['render'], ['qc'], ['terbit']]) {
    const r = await tahap(t, isi);
    assert.equal(r.kode, 200, `${t}: ${r.galat}`);
  }
  const p = ambilProduksi(id);
  assert.equal(p.status, 'review');
  assert.match(p.catatan, /latar polos/);
  const v = await fetch(`${url}/video/${id}`, { headers: { range: 'bytes=0-99' } });
  assert.equal(v.status, 206);
  assert.equal((await v.arrayBuffer()).byteLength, 100);
});

test('menghubungkan kanal lalu mengunggah; kegagalan unggah tidak membuang video', async (t) => {
  const asli = globalThis.fetch;
  t.after(() => { globalThis.fetch = asli; });
  const dikirim = {};
  let tolak = true;
  const balas = (o, h) => new Response(JSON.stringify(o), { headers: h });
  globalThis.fetch = async (u, o = {}) => {
    u = String(u);
    if (u.startsWith(url)) return asli(u, o);
    if (u.includes('oauth2')) return balas({ access_token: 'akses', refresh_token: 'segar' });
    if (u.includes('/channels')) return balas({ items: [{ snippet: { title: 'Kanal Anak' } }] });
    if (u.includes('uploadType=resumable')) {
      if (tolak) return new Response('quotaExceeded', { status: 403 });
      dikirim.meta = JSON.parse(o.body);
      return balas({}, { location: 'https://www.googleapis.com/sesi' });
    }
    if (u.endsWith('/sesi')) { dikirim.ukuran = o.body.size; return balas({ id: 'abc123', status: { privacyStatus: 'private' } }); }
    throw new Error(`permintaan tak terduga ${u}`);
  };
  const izin = await asli(`${url}/oauth/mulai/anak`, { redirect: 'manual' });
  const state = new URL(izin.headers.get('location')).searchParams.get('state');
  assert.equal((await asli(`${url}/oauth/callback?state=palsu&code=x`)).status, 400);
  assert.equal((await asli(`${url}/oauth/callback?state=${state}&code=x`, { redirect: 'manual' })).status, 302);

  const id = antrekan('anak');
  writeFileSync(join(folderProduksi(id), 'video.mp4'), 'x'.repeat(50));
  ubahProduksi(id, { status: 'review', judul: 'Kiko <3 Beni', isi: { naskah: { deskripsi: 'Cerita', tagar: ['anak'] } } });
  await post(`produksi/${id}/setujui`, {});
  assert.equal(ambilProduksi(id).status, 'siap');
  assert.match(ambilProduksi(id).catatan, /quotaExceeded/);
  tolak = false;
  await post(`produksi/${id}/setujui`, {});
  assert.equal(ambilProduksi(id).status, 'terbit');
  assert.equal(ambilProduksi(id).youtube_id, 'abc123');
  assert.equal(dikirim.ukuran, 50);
  assert.equal(dikirim.meta.status.selfDeclaredMadeForKids, true);
  assert.equal(dikirim.meta.snippet.title, 'Kiko 3 Beni');
  assert.equal((await post(`produksi/${id}/setujui`, {})).kode, 409);
});
