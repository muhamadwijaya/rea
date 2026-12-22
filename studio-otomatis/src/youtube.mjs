import { randomUUID } from 'node:crypto';
import { openAsBlob } from 'node:fs';
import { ambil } from './media.mjs';
import { Galat } from './konten.mjs';
import { satu, semua, jalankan, catat } from './db.mjs';

const E = process.env;
const BALIK = () => `${E.DASHBOARD_URL || 'http://localhost:8080'}/oauth/callback`;
const API = 'https://www.googleapis.com';
const menunggu = new Map();

export const oauthSiap = () => Boolean(E.GOOGLE_CLIENT_ID && E.GOOGLE_CLIENT_SECRET);
export const akun = (divisi) => satu('SELECT kanal FROM akun WHERE divisi = ?', divisi)?.kanal ?? null;
export const putuskan = (divisi) => jalankan('DELETE FROM akun WHERE divisi = ?', divisi);

export function urlIzin(divisi) {
  if (!oauthSiap()) throw new Galat('GOOGLE_CLIENT_ID dan GOOGLE_CLIENT_SECRET belum diisi di .env.');
  const state = randomUUID();
  menunggu.set(state, divisi);
  setTimeout(() => menunggu.delete(state), 15 * 60_000).unref();
  return `https://accounts.google.com/o/oauth2/v2/auth?${new URLSearchParams({
    client_id: E.GOOGLE_CLIENT_ID, redirect_uri: BALIK(), response_type: 'code', state,
    access_type: 'offline', prompt: 'consent',
    scope: 'https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly',
  })}`;
}

const token = async (isi) => (await ambil('https://oauth2.googleapis.com/token', {
  method: 'POST', body: new URLSearchParams({ client_id: E.GOOGLE_CLIENT_ID, client_secret: E.GOOGLE_CLIENT_SECRET, ...isi }),
}, 'Google OAuth')).json();

export async function terimaIzin(state, code) {
  const divisi = menunggu.get(state);
  if (!divisi || !code) throw new Galat('Izin Google kedaluwarsa atau ditolak. Ulangi dari dashboard.', 400);
  menunggu.delete(state);
  const t = await token({ code, grant_type: 'authorization_code', redirect_uri: BALIK() });
  if (!t.refresh_token) throw new Galat('Google tidak memberi refresh token. Cabut akses aplikasi di akun Google lalu ulangi.', 400);
  const r = await ambil(`${API}/youtube/v3/channels?part=snippet&mine=true`, { headers: { authorization: `Bearer ${t.access_token}` } }, 'YouTube');
  const kanal = (await r.json()).items?.[0]?.snippet.title;
  if (!kanal) throw new Galat('Akun Google ini belum memiliki kanal YouTube.', 400);
  jalankan('INSERT OR REPLACE INTO akun VALUES (?, ?, ?)', divisi, kanal, t.refresh_token);
  catat(divisi, 'terbit', `Kanal YouTube "${kanal}" terhubung.`);
  return divisi;
}

const masuk = async (divisi) =>
  (await token({ grant_type: 'refresh_token', refresh_token: satu('SELECT refresh_token FROM akun WHERE divisi = ?', divisi).refresh_token })).access_token;

const KATEGORI = { affiliate: '26', clipper: '27', anak: '1', masak: '26' };

export async function unggah(p, file, deskripsi, privasi) {
  const auth = { authorization: `Bearer ${await masuk(p.divisi)}` };
  const video = await openAsBlob(file, { type: 'video/mp4' });
  const mulai = await ambil(`${API}/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status`, {
    method: 'POST',
    headers: { ...auth, 'content-type': 'application/json', 'x-upload-content-type': 'video/mp4', 'x-upload-content-length': String(video.size) },
    body: JSON.stringify({
      snippet: { title: p.judul.replace(/[<>]/g, '').slice(0, 100), description: deskripsi, tags: p.isi.naskah.tagar, categoryId: KATEGORI[p.divisi], defaultLanguage: 'id' },
      status: { privacyStatus: privasi, selfDeclaredMadeForKids: p.divisi === 'anak', containsSyntheticMedia: p.divisi !== 'clipper' },
    }),
  }, 'YouTube');
  const r = await ambil(mulai.headers.get('location'), {
    method: 'PUT', headers: { ...auth, 'content-type': 'video/mp4' }, body: video, signal: AbortSignal.timeout(30 * 60_000),
  }, 'YouTube');
  const v = await r.json();
  return { id: v.id, privasi: v.status?.privacyStatus };
}

export async function segarkanTayangan() {
  for (const { divisi } of semua('SELECT divisi FROM akun')) {
    const ids = semua('SELECT youtube_id FROM produksi WHERE divisi = ? AND youtube_id IS NOT NULL ORDER BY id DESC LIMIT 50', divisi).map((r) => r.youtube_id);
    if (!ids.length) continue;
    try {
      const r = await ambil(`${API}/youtube/v3/videos?part=statistics&id=${ids.join(',')}`, { headers: { authorization: `Bearer ${await masuk(divisi)}` } }, 'YouTube');
      for (const v of (await r.json()).items ?? []) jalankan('UPDATE produksi SET tayangan = ? WHERE youtube_id = ?', Number(v.statistics.viewCount ?? 0), v.id);
    } catch (e) {
      catat(divisi, 'terbit', `Jumlah tayangan gagal diperbarui: ${e.message}`, 'gagal');
    }
  }
}
