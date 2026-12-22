import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import { ambil, unduh, perintah, periksa } from './media.mjs';
import { Galat } from './konten.mjs';

const ARSIP = 'https://archive.org';
// Label lisensi di arsip umum sering keliru (acara TV baru ditandai domain publik),
// jadi hanya koleksi yang dikurasi lembaga: film Prelinger dan film pemerintah AS.
const KOLEKSI = 'prelinger OR FedFlix';
// Hanya lisensi yang mengizinkan karya turunan dan pemakaian komersial.
const LISENSI_BEBAS = /creativecommons\.org\/(publicdomain\/|licenses\/(publicdomain|by|by-sa)\/)/;

export async function cariArsip(kataKunci, sudahDipakai) {
  const kata = kataKunci.replace(/[^\p{L}\p{N} ]/gu, ' ').trim().split(/\s+/).slice(0, 4);
  // Bila pencarian lengkap kosong, kata terakhir dilepas satu per satu.
  for (let n = kata.length; n > 0; n--) {
    const q = new URLSearchParams({
      q: `mediatype:movies AND collection:(${KOLEKSI}) AND licenseurl:(*publicdomain* OR *licenses\\/by\\/* OR *licenses\\/by-sa\\/*) AND ${kata.slice(0, n).join(' AND ')}`,
      rows: '100', output: 'json', 'sort[]': 'downloads desc',
    });
    for (const f of ['identifier', 'title', 'licenseurl']) q.append('fl[]', f);
    const docs = (await (await ambil(`${ARSIP}/advancedsearch.php?${q}`)).json()).response?.docs ?? [];
    const layak = docs.filter((d) => LISENSI_BEBAS.test(d.licenseurl) && !sudahDipakai(d.identifier));
    for (const d of layak.slice(0, 20)) {
      const m = await (await ambil(`${ARSIP}/metadata/${encodeURIComponent(d.identifier)}`)).json();
      const detik = (x) => String(x).split(':').reduce((t, v) => t * 60 + Number(v), 0);
      const f = (m.files ?? []).find((x) => /\.mp4$/i.test(x.name) && Number(x.size) < 400e6 && detik(x.length) > 60 && detik(x.length) < 3600);
      if (f) {
        return {
          kunci: d.identifier, judul: String(d.title), lisensi: d.licenseurl, asal: `${ARSIP}/details/${d.identifier}`,
          url: `${ARSIP}/download/${encodeURIComponent(d.identifier)}/${f.name.split('/').map(encodeURIComponent).join('/')}`,
        };
      }
    }
  }
  throw new Galat(`Tidak ada arsip video berlisensi bebas untuk "${kataKunci}".`);
}

export async function unduhSumber(url, dir) {
  await unduh(url, join(dir, 'sumber.mp4'), { jenis: 'video/' });
  return 'sumber.mp4';
}

export async function transkripsikan(file, dir) {
  if (!process.env.GROQ_API_KEY) throw new Galat('GROQ_API_KEY belum diisi, jadi video tidak dapat ditranskrip.');
  const info = await periksa(file);
  if (!info.audio) throw new Galat('Video sumber tidak memiliki suara.');
  // Mono 32 kbps selama 60 menit = sekitar 14 MB, di bawah batas unggah 25 MB.
  const mp3 = join(dir, 'transkrip.mp3');
  await perintah('ffmpeg', ['-y', '-v', 'error', '-i', file, '-t', '3600', '-vn', '-ac', '1', '-ar', '16000', '-b:a', '32k', mp3]);
  const form = new FormData();
  form.set('file', new Blob([await readFile(mp3)], { type: 'audio/mpeg' }), 'audio.mp3');
  form.set('model', 'whisper-large-v3-turbo');
  form.set('response_format', 'verbose_json');
  const base = process.env.GROQ_BASE_URL || 'https://api.groq.com/openai/v1';
  const r = await ambil(`${base}/audio/transcriptions`, {
    method: 'POST', headers: { authorization: `Bearer ${process.env.GROQ_API_KEY}` }, body: form, signal: AbortSignal.timeout(10 * 60_000),
  }, 'Groq');
  const segmen = ((await r.json()).segments ?? [])
    .map((s) => ({ mulai: s.start, akhir: s.end, teks: String(s.text).trim() })).filter((s) => s.teks);
  if (!segmen.length) throw new Galat('Tidak ada percakapan yang terdengar di video sumber.');
  return segmen;
}
