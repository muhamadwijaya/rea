import { spawn } from 'node:child_process';
import { createWriteStream } from 'node:fs';
import { writeFile, stat, rename } from 'node:fs/promises';
import { join } from 'node:path';
import { Readable, Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { Galat } from './konten.mjs';

const E = process.env;
export const punyaGambarAI = () => Boolean(E.CF_ACCOUNT_ID && E.CF_API_TOKEN);

export const perintah = (cmd, args, cwd) => new Promise((ok, no) => {
  const c = spawn(cmd, args, { cwd, stdio: ['ignore', 'pipe', 'pipe'] });
  let out = '', err = '';
  c.stdout.on('data', (d) => { out += d; });
  c.stderr.on('data', (d) => { err = (err + d).slice(-3000); });
  c.on('error', (e) => no(new Galat(`${cmd} tidak dapat dijalankan: ${e.message}`, 500)));
  c.on('close', (k) => (k === 0 ? ok(out) : no(new Galat(`${cmd} gagal: ${err.trim().split('\n').slice(-3).join(' ')}`, 500))));
});

// Render memakai banyak CPU, jadi divisi bergantian.
let antrean = Promise.resolve();
const bergantian = (f) => (antrean = antrean.catch(() => {}).then(f));

export async function ambil(url, opsi = {}, layanan = new URL(url).host) {
  let r;
  try {
    r = await fetch(url, { signal: AbortSignal.timeout(120_000), ...opsi });
  } catch (e) {
    throw new Galat(`${layanan} tidak dapat dihubungi: ${e.cause?.code ?? e.message}`, 502);
  }
  if (!r.ok) throw new Galat(`${layanan} menolak (${r.status}): ${(await r.text()).replace(/\s+/g, ' ').slice(0, 250)}`, 502);
  return r;
}

export async function unduh(url, file, { maks = 600e6, jenis } = {}) {
  const r = await ambil(url, { signal: AbortSignal.timeout(20 * 60_000) });
  const tipe = r.headers.get('content-type') ?? '';
  if (jenis && !tipe.startsWith(jenis) && !tipe.startsWith('application/octet-stream')) {
    await r.body?.cancel();
    throw new Galat(`Tautan bukan berkas ${jenis.replace('/', '')} langsung (jenisnya ${tipe || 'tidak diketahui'}).`);
  }
  let n = 0;
  const batas = new Transform({
    transform(d, _, cb) { n += d.length; cb(n > maks ? new Galat('Berkas terlalu besar.') : null, d); },
  });
  await pipeline(Readable.fromWeb(r.body), batas, createWriteStream(file));
}

export async function periksa(file) {
  const j = JSON.parse(await perintah('ffprobe', ['-v', 'error', '-show_entries', 'format=duration:stream=codec_type,width,height', '-of', 'json', file]));
  const v = j.streams.find((s) => s.codec_type === 'video');
  return { durasi: Number(j.format.duration) || 0, video: v, audio: j.streams.some((s) => s.codec_type === 'audio'), ukuran: (await stat(file)).size };
}

// ---------- Suara ----------
const SUARA = {
  edge: { wanita: 'id-ID-GadisNeural', pria: 'id-ID-ArdiNeural' },
  google: { wanita: 'id-ID-Wavenet-A', pria: 'id-ID-Wavenet-B' },
};

export async function buatSuara(teks, jenis, file) {
  const mesin = E.TTS_ENGINE || 'edge';
  if (mesin === 'edge') {
    await perintah('edge-tts', [`--voice=${SUARA.edge[jenis]}`, `--text=${teks}`, `--write-media=${file}`]);
  } else if (mesin === 'google') {
    const r = await ambil('https://texttospeech.googleapis.com/v1/text:synthesize', {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-goog-api-key': E.GOOGLE_TTS_API_KEY ?? '' },
      body: JSON.stringify({ input: { text: teks }, voice: { languageCode: 'id-ID', name: SUARA.google[jenis] }, audioConfig: { audioEncoding: 'MP3' } }),
    }, 'Google TTS');
    await writeFile(file, Buffer.from((await r.json()).audioContent, 'base64'));
  } else if (mesin === 'uji') {
    await perintah('ffmpeg', ['-y', '-v', 'error', '-f', 'lavfi', '-i', 'sine=f=220:d=1.5', file]);
  } else {
    throw new Galat(`TTS_ENGINE "${mesin}" tidak dikenal.`);
  }
  return (await periksa(file)).durasi;
}

// ---------- Visual ----------
const GAYA = {
  affiliate: 'clean bright product lifestyle photography, no text, no logo',
  anak: "colorful 3D cartoon illustration for a preschool children's story, soft rounded shapes, friendly faces, bright daylight, no text",
  masak: 'charming 2D animated cooking illustration, warm kitchen light, appetizing, clean outlines, no text, no hands',
};

async function gambarAI(divisi, naskah, a, file) {
  const prompt = `${GAYA[divisi]}. ${naskah.tokoh ? `Characters: ${naskah.tokoh}. ` : ''}Scene: ${a.visual}`.slice(0, 2000);
  const url = `${E.CF_BASE_URL || 'https://api.cloudflare.com'}/client/v4/accounts/${E.CF_ACCOUNT_ID}/ai/run/@cf/black-forest-labs/flux-1-schnell`;
  const r = await ambil(url, {
    method: 'POST', headers: { authorization: `Bearer ${E.CF_API_TOKEN}`, 'content-type': 'application/json' },
    body: JSON.stringify({ prompt, steps: 4 }),
  }, 'Cloudflare AI');
  const b64 = (await r.json()).result?.image;
  if (!b64) throw new Galat('Cloudflare AI tidak mengembalikan gambar.', 502);
  await writeFile(file, Buffer.from(b64, 'base64'));
}

async function videoStok(a, file) {
  const q = new URLSearchParams({ query: a.kataKunci, orientation: 'portrait', per_page: '10' });
  const r = await ambil(`https://api.pexels.com/videos/search?${q}`, { headers: { authorization: E.PEXELS_API_KEY } }, 'Pexels');
  const kandidat = (await r.json()).videos ?? [];
  const v = kandidat[Math.floor(Math.random() * kandidat.length)];
  const f = v?.video_files.filter((x) => x.width >= 700 && x.width <= 1440).sort((x, y) => y.width - x.width)[0];
  if (!f) throw new Galat(`Pexels tidak punya video vertikal untuk "${a.kataKunci}".`);
  await unduh(f.link, file, { maks: 150e6 });
  return v.user?.name;
}

/** Mencoba setiap sumber visual sesuai urutan divisi. `sementara` = hanya latar polos. */
export async function buatVisual(divisi, naskah, i, dir, fotoProduk) {
  const a = naskah.adegan[i];
  if (fotoProduk && (i === 0 || i === naskah.adegan.length - 1)) return { jenis: 'gambar', file: fotoProduk };
  const ai = async () => { await gambarAI(divisi, naskah, a, join(dir, `v${i}.jpg`)); return { jenis: 'gambar', file: `v${i}.jpg` }; };
  const stok = async () => ({ kredit: await videoStok(a, join(dir, `v${i}.mp4`)), jenis: 'video', file: `v${i}.mp4` });
  const pilihan = [
    ...(divisi === 'affiliate' && E.PEXELS_API_KEY ? [stok] : []),
    ...(punyaGambarAI() ? [ai] : []),
    ...(divisi === 'masak' && E.PEXELS_API_KEY ? [stok] : []),
  ];
  let sebab = 'kunci API visual belum diisi';
  for (const f of pilihan) {
    try { return await f(); } catch (e) { sebab = e.message; }
  }
  return { jenis: 'sementara', sebab };
}

// ---------- Render ----------
const jam = (d) => {
  const c = Math.max(0, Math.round(d * 100));
  const p = (n) => String(n).padStart(2, '0');
  return `${Math.floor(c / 360000)}:${p(Math.floor(c / 6000) % 60)}:${p(Math.floor(c / 100) % 60)}.${p(c % 100)}`;
};
const aman = (t) => t.replace(/[{}\\]/g, '').replace(/\s+/g, ' ').trim();

/** Memecah narasi menjadi potongan maksimal 5 kata, waktunya sebanding panjang teks. */
export function pecahSubtitle(teks, durasi) {
  const kata = aman(teks).split(' ');
  const potong = [];
  for (let i = 0; i < kata.length; i += 5) potong.push(kata.slice(i, i + 5).join(' '));
  const total = potong.reduce((n, p) => n + p.length, 0);
  let t = 0;
  return potong.map((p) => ({ mulai: t, akhir: (t += (p.length / total) * durasi), teks: p }));
}

export function berkasAss(subtitle, judul, durasi) {
  const baris = subtitle.map((s) => `Dialogue: 0,${jam(s.mulai)},${jam(s.akhir)},Sub,,0,0,0,,${aman(s.teks)}`);
  if (judul) baris.push(`Dialogue: 1,${jam(0)},${jam(durasi)},Judul,,0,0,0,,${aman(judul)}`);
  return `[Script Info]
ScriptType: v4.00+
PlayResX: 1080
PlayResY: 1920
WrapStyle: 0

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Sub,Lato Black,70,&H00FFFFFF,&H00FFFFFF,&H00101010,&H00000000,0,0,0,0,100,100,0,0,1,6,0,2,90,90,330,1
Style: Judul,Lato Black,64,&H0033D6FF,&H00FFFFFF,&H00101010,&H00000000,0,0,0,0,100,100,0,0,1,6,0,8,90,90,190,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
${baris.join('\n')}
`;
}

const KELUARAN = ['-c:v', 'libx264', '-preset', 'veryfast', '-crf', '21', '-pix_fmt', 'yuv420p', '-r', '30', '-c:a', 'aac', '-b:a', '160k', '-ar', '44100', '-ac', '2'];
const PENUH = 'scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1';

async function renderAdegan(dir, i, a, visual, durasiSuara) {
  const d = durasiSuara + 0.35;
  const bingkai = Math.ceil(d * 30);
  await writeFile(join(dir, `s${i}.ass`), berkasAss(pecahSubtitle(a.narasi, durasiSuara), a.teksLayar, d));
  let masuk, dasar;
  if (visual.jenis === 'gambar') {
    masuk = ['-i', visual.file];
    // Kamera bergerak bergantian (maju, mundur, geser) dan panel mengambang pelan.
    const z = [`1+0.18*on/${bingkai}`, `1.18-0.18*on/${bingkai}`, '1.15'][i % 3];
    const x = i % 3 === 2 ? `(iw-iw/zoom)*on/${bingkai}` : '(iw-iw/zoom)/2';
    dasar = `[0:v]split[a][b];[a]${PENUH},boxblur=36:2,eq=brightness=-0.15,loop=loop=${bingkai}:size=1,setpts=N/30/TB,fps=30[bg];`
      + `[b]scale=2000:2000:force_original_aspect_ratio=increase,crop=2000:2000,setsar=1,zoompan=z='${z}':x='${x}':y='(ih-ih/zoom)/2':d=${bingkai}:s=1000x1000:fps=30[fg];`
      + `[bg][fg]overlay=40:'390+14*sin(2*t)'`;
  } else if (visual.jenis === 'video') {
    masuk = ['-stream_loop', '-1', '-i', visual.file];
    dasar = `[0:v]${PENUH},fps=30`;
  } else {
    masuk = ['-f', 'lavfi', '-i', 'gradients=s=1080x1920:c0=0x14532d:c1=0x0e7490:speed=0.02:r=30'];
    dasar = '[0:v]null';
  }
  await perintah('ffmpeg', ['-y', '-v', 'error', ...masuk, '-i', `a${i}.mp3`, '-filter_complex',
    `${dasar},ass=s${i}.ass,fade=t=in:d=0.2,fade=t=out:st=${(d - 0.2).toFixed(2)}:d=0.2[v];[1:a]apad[s]`,
    '-map', '[v]', '-map', '[s]', '-t', d.toFixed(2), ...KELUARAN, `k${i}.mp4`], dir);
}

export const renderNarasi = (dir, naskah, visual, durasi) => bergantian(async () => {
  for (const [i, a] of naskah.adegan.entries()) await renderAdegan(dir, i, a, visual[i], durasi[i]);
  await writeFile(join(dir, 'daftar.txt'), naskah.adegan.map((_, i) => `file 'k${i}.mp4'`).join('\n'));
  await perintah('ffmpeg', ['-y', '-v', 'error', '-f', 'concat', '-safe', '0', '-i', 'daftar.txt', '-c', 'copy', '-movflags', '+faststart', 'render.mp4'], dir);
  await rename(join(dir, 'render.mp4'), join(dir, 'video.mp4'));
});

export const renderKlip = (dir, sumber, n) => bergantian(async () => {
  const d = n.akhir - n.mulai;
  await writeFile(join(dir, 'klip.ass'), berkasAss(n.subtitle, n.judul, Math.min(4, d)));
  await perintah('ffmpeg', ['-y', '-v', 'error', '-ss', String(n.mulai), '-t', String(d), '-i', sumber, '-filter_complex',
    `[0:v]split[a][b];[a]${PENUH},boxblur=36:2,eq=brightness=-0.2[bg];[b]scale=1080:1300:force_original_aspect_ratio=decrease,setsar=1[fg];`
    + '[bg][fg]overlay=(W-w)/2:(H-h)/2,ass=klip.ass[v]',
    '-map', '[v]', '-map', '0:a:0', ...KELUARAN, '-movflags', '+faststart', 'render.mp4'], dir);
  await rename(join(dir, 'render.mp4'), join(dir, 'video.mp4'));
});
