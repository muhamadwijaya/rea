'use strict';
// Perkakas film: satu kanvas, satu garis waktu dari rekaman narasi. Film.js hanya mengisi scene(i, ...).
// Jam dan dadu maya: gambar pada detik yang sama selalu sama, siapa pun yang menggambarnya dan secepat apa pun ponselnya.
const real = performance.now.bind(performance), maya = { at: 0, dice: 1 };
Date.now = () => 1.7e12 + maya.at * 1000; performance.now = () => maya.at * 1000;
Math.random = () => { let t = maya.dice = maya.dice + 0x6D2B79F5 | 0; t = Math.imul(t ^ t >>> 15, 1 | t); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; };
const [W, H] = DATA.canvas, FPS = 30, TAU = Math.PI * 2;
const Film = { scenes: [], cuts: [], over: [], sounds: [], errors: [], cost: 0, said: DATA.lines.map(() => new Set()) };
// Berkas ini juga dijalankan para juru gambar (juru.js), yang tidak punya dokumen.
const blank = (w, h) => self.document ? Object.assign(document.createElement('canvas'), { width: w, height: h }) : new OffscreenCanvas(w, h);
const canvas = self.document ? document.getElementById('c') : blank(DATA.width, DATA.height); canvas.width = DATA.width; canvas.height = DATA.height;
// WebView sebelum versi 99 belum punya roundRect.
for (const K of [self.CanvasRenderingContext2D, self.OffscreenCanvasRenderingContext2D]) if (K && !K.prototype.roundRect) K.prototype.roundRect = function (x, y, w, h, r = 0) {
  r = Math.max(0, Math.min(Array.isArray(r) ? r[0] : r, Math.abs(w) / 2, Math.abs(h) / 2));
  this.moveTo(x + r, y); this.arcTo(x + w, y, x + w, y + h, r); this.arcTo(x + w, y + h, x, y + h, r); this.arcTo(x, y + h, x, y, r); this.arcTo(x, y, x + w, y, r); this.closePath();
};
// Kanvas prosesor: gambarnya dibaca kembali tiap bingkai, dan hasilnya sama di semua ponsel.
const main = canvas.getContext('2d', { alpha: false, willReadFrequently: true });

const oops = (where, e) => { const m = where + ': ' + (e && e.stack ? e.message + ' ' + (String(e.stack).match(/film\.js:\d+(:\d+)?/) || [''])[0] : e); if (Film.errors.length < 12 && !Film.errors.includes(m)) Film.errors.push(m); };
addEventListener('error', e => oops('film.js baris ' + e.lineno, e.message));

/** Foto produk pemilik; hanya ada di video afiliasi. */
const FOTO = self.document ? new Image() : self.photo; if (self.document && DATA.photo) FOTO.src = 'foto';

// ---- hitungan
const clamp = (x, a = 0, b = 1) => x < a ? a : x > b ? b : x;
const lerp = (a, b, t) => a + (b - a) * t;
const seg = (t, a, b) => clamp((t - a) / (b - a || 1e-6));
const ease = {
  io: t => (t = clamp(t), t * t * (3 - 2 * t)), in: t => clamp(t) ** 3, out: t => 1 - (1 - clamp(t)) ** 3,
  back: t => { t = clamp(t) - 1; return 1 + t * t * (2.8 * t + 1.8); },
  spring: t => t <= 0 ? 0 : 1 - Math.exp(-5 * t) * Math.cos(11 * t),
  bounce: t => { t = clamp(t); const n = 7.5625, d = 2.75; return t < 1 / d ? n * t * t : t < 2 / d ? n * (t -= 1.5 / d) * t + .75 : t < 2.5 / d ? n * (t -= 2.25 / d) * t + .9375 : n * (t -= 2.625 / d) * t + .984375; },
};
const env = (t, a, b, fi = .25, fo = .25) => Math.min(seg(t, a, a + fi), 1 - seg(t, b - fo, b));
const hash = n => { n = Math.sin(n * 127.1 + 311.7) * 43758.5453; return n - Math.floor(n); };
const noise = x => { const i = Math.floor(x), f = x - i, u = f * f * (3 - 2 * f); return lerp(hash(i), hash(i + 1), u) * 2 - 1; };
const rnd = seed => { let s = seed | 0; return () => { s = s + 0x6D2B79F5 | 0; let t = Math.imul(s ^ s >>> 15, 1 | s); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; }; };
const twos = (t, fps = 12) => Math.floor(t * fps + 1e-6) / fps;

// ---- naskah dan suara
const plain = s => String(s).toLowerCase().normalize('NFKD').replace(/[^\p{L}\p{N} ]/gu, '').trim();
/** Detik (sejak awal baris i) saat kata itu mulai diucapkan. */
const at = (i, word) => { const k = heard(i, word); if (k < 0) return 0; Film.said[i].add(DATA.lines[i].words[k].word); return DATA.lines[i].words[k].start; };
function heard(i, word) {
  const L = DATA.lines[i]; if (!L) { oops('at', 'baris ' + i + ' tidak ada'); return -1; }
  const want = plain(word).split(/\s+/), said = L.words.map(w => plain(w.word));
  let k = said.findIndex((_, n) => want.every((w, j) => said[n + j] === w));
  if (k < 0) k = said.findIndex(s => want.some(w => w.length > 2 && (s.startsWith(w) || w.startsWith(s) && s.length > 3)));
  if (k < 0) { oops('at(' + i + ')', 'kata "' + word + '" tidak diucapkan di baris ini'); return -1; }
  return k;
}
const until = (i, word) => { const k = heard(i, word); return k < 0 ? 0 : DATA.lines[i].words[k].end; };
/** Kerasnya suara narator 0..1 pada detik global g; untuk mulut dan denyut. */
const loud = g => DATA.talk[clamp(Math.round(g * FPS), 0, DATA.talk.length - 1)] || 0;
const sound = (i, t, kind, gain = 1) => { const L = DATA.lines[i]; if (!L) return oops('sound', 'baris ' + i + ' tidak ada'); if (typeof t === 'string') { const k = heard(i, t); if (k < 0) return; t = L.words[k].start; } Film.sounds.push({ at: L.start + t, kind, gain: clamp(gain, 0, 2) }); };

// ---- susunan film
// Di film 3D isinya pembangun dunianya; lihat ruang.js.
const scene = (i, draw) => { Film.scenes[i] = Film.solid ? Film.solid(i, draw) : draw; };
/** Peralihan menuju baris i: draw(c, before, after, k) dengan k 0..1; before() dan after() menggambar kedua adegannya. */
const cut = (i, seconds, draw) => { Film.cuts[i] = { seconds, draw }; };
const over = draw => { Film.over.push(draw); };

// ---- menggambar
const kept = new Map(); let size = 0;
/** Gambar mahal dibuat sekali: draw(c, w, h). Hasilnya dipakai dengan c.drawImage. */
function cache(key, w, h, draw) {
  let x = kept.get(key); if (x) return x;
  const k = DATA.width / W; x = blank(Math.ceil(w * k), Math.ceil(h * k));
  const c = x.getContext('2d', { willReadFrequently: true }); c.scale(k, k); draw(c, w, h); kept.set(key, x);
  size += x.width * x.height;
  // Paling banyak sekitar 160 MB; yang paling lama dibuat ulang bila dibutuhkan lagi.
  while (size > 4e7 && kept.size > 1) { const [k0, x0] = kept.entries().next().value; size -= x0.width * x0.height; kept.delete(k0); } return x;
}
const put = (c, img, x, y, w, h) => c.drawImage(img, x, y, w, h);
/** Kamera: titik dunia (x,y) berada di tengah layar, diperbesar z, diputar r. */
const cam = (c, { x = W / 2, y = H / 2, z = 1, r = 0 }, draw) => { c.save(); c.translate(W / 2, H / 2); c.rotate(r); c.scale(z, z); c.translate(-x, -y); draw(c); c.restore(); };
const place = (c, x, y, s, r, draw) => { c.save(); c.translate(x, y); if (r) c.rotate(r); if (Array.isArray(s)) c.scale(s[0], s[1]); else c.scale(s, s); draw(c); c.restore(); };
/** Jalur halus lewat titik-titik [[x,y],...]; closed menutupnya, tension 0 lurus sampai 1 membulat. */
function curve(c, pts, closed = false, tension = .5) {
  const n = pts.length; if (n < 2) return; const p = i => closed ? pts[(i + n) % n] : pts[clamp(i, 0, n - 1)], k = tension / 3;
  c.beginPath(); c.moveTo(pts[0][0], pts[0][1]);
  for (let i = 0; i < (closed ? n : n - 1); i++) { const a = p(i - 1), b = p(i), d = p(i + 1), e = p(i + 2); c.bezierCurveTo(b[0] + (d[0] - a[0]) * k, b[1] + (d[1] - a[1]) * k, d[0] - (e[0] - b[0]) * k, d[1] - (e[1] - b[1]) * k, d[0], d[1]); }
  if (closed) c.closePath();
}
/** Garis tangan: titik-titiknya bergoyang sedikit, berganti 12 kali per detik. */
const boil = (pts, t, amp = 1.5, seed = 0) => { const s = Math.floor(t * 12) % 3; return pts.map(([x, y], i) => [x + noise(i * 1.7 + s * 31 + seed) * amp, y + noise(i * 2.3 + s * 57 + seed + 9) * amp]); };
const paint = (c, fill, line, width = 4) => { if (fill) { c.fillStyle = fill; c.fill(); } if (line) { c.strokeStyle = line; c.lineWidth = width; c.lineJoin = c.lineCap = 'round'; c.stroke(); } };
/** Sendi dua ruas dari (ax,ay) menuju (bx,by): [siku x, siku y, ujung x, ujung y]. side 1 atau -1 menentukan arah tekuknya. */
function joint(ax, ay, bx, by, l1, l2, side = 1) {
  let dx = bx - ax, dy = by - ay, d = Math.hypot(dx, dy) || 1e-3; const m = clamp(d, Math.abs(l1 - l2) + .01, l1 + l2 - .01); dx /= d; dy /= d; d = m;
  const a = (l1 * l1 - l2 * l2 + d * d) / (2 * d), h = Math.sqrt(Math.max(0, l1 * l1 - a * a)) * side;
  return [ax + dx * a - dy * h, ay + dy * a + dx * h, ax + dx * d, ay + dy * d];
}
function limb(c, ax, ay, bx, by, l1, l2, side, width, color, line, edge = 3) {
  const [x, y, hx, hy] = joint(ax, ay, bx, by, l1, l2, side), go = () => { c.beginPath(); c.moveTo(ax, ay); c.lineTo(x, y); c.lineTo(hx, hy); };
  c.lineCap = c.lineJoin = 'round'; if (line) { go(); c.strokeStyle = line; c.lineWidth = width + edge * 2; c.stroke(); } go(); c.strokeStyle = color; c.lineWidth = width; c.stroke(); return [hx, hy, x, y];
}
/** Tulisan yang selalu muat: dibungkus dan dikecilkan sampai lebarnya paling banyak max. Mengembalikan tingginya. */
function text(c, s, x, y, { size = 64, max = 620, font = 'sans-serif', weight = 900, fill = '#fff', line = '', width = 10, align = 'center', gap = 1.12, rows = 3, reveal = 1 } = {}) {
  const words = String(s).split(/\s+/); let all;
  for (; ; size *= .93) { c.font = weight + ' ' + size + 'px ' + font; all = ['']; for (const w of words) { const n = all[all.length - 1], m = n ? n + ' ' + w : w; if (c.measureText(m).width <= max || !n) all[all.length - 1] = m; else all.push(w); } if (size < 14 || all.length <= rows && all.every(l => c.measureText(l).width <= max)) break; }
  let left = Math.ceil([...all.join('')].length * clamp(reveal)); c.textAlign = align; c.textBaseline = 'middle'; c.lineJoin = 'round'; const top = y - (all.length - 1) * size * gap / 2;
  all.forEach((l, i) => { const part = reveal >= 1 ? l : [...l].slice(0, left).join(''); left = Math.max(0, left - [...l].length); if (!part) return; if (line) { c.strokeStyle = line; c.lineWidth = width; c.strokeText(part, x, top + i * size * gap); } c.fillStyle = fill; c.fillText(part, x, top + i * size * gap); });
  return all.length * size * gap;
}

// ---- dipanggil aplikasi
function drawScene(c, i, g) {
  const L = DATA.lines[i], t = g - L.start; c.save();
  try { if (!Film.scenes[i]) throw 'scene(' + i + ') belum dibuat'; Film.scenes[i](c, t, clamp(t / L.seconds), L); } catch (e) { oops('scene ' + i, e); }
  c.restore();
}
function frame(g) {
  maya.at = g; maya.dice = Math.round(g * 1000) + 7;
  const c = main; let i = DATA.lines.length - 1; while (i > 0 && DATA.lines[i].start > g + 1e-6) i--;
  // Simpanan yang tertinggal dari gambar sebelumnya tidak boleh ikut terbawa.
  if (c.reset) c.reset(); else canvas.width = canvas.width; c.scale(DATA.width / W, DATA.height / H); c.fillStyle = '#000'; c.fillRect(0, 0, W, H);
  const x = Film.cuts[i], k = x && i > 0 ? (g - DATA.lines[i].start) / x.seconds : 1;
  if (k < 1) { c.save(); try { x.draw(c, () => drawScene(c, i - 1, g), () => drawScene(c, i, g), clamp(k)); } catch (e) { oops('cut ' + i, e); drawScene(c, i, g); } c.restore(); } else drawScene(c, i, g);
  for (const o of Film.over) { c.save(); try { o(c, g, i); } catch (e) { oops('over', e); } c.restore(); }
}
/** Satu gambar jadi, sebagai JPEG. */
function shot(g, quality) {
  const a = real(); Film.fresh = false; frame(g); if (Film.dead) return null;
  // Dunia 3D yang baru dibangun hanya berat sekali, jadi yang diukur gambar berikutnya.
  const first = Film.fresh, b = first ? real() : a; if (first) frame(g); Film.cost = Math.max(Film.cost, real() - b); return canvas.toDataURL('image/jpeg', quality);
}
function report() {
  for (let i = 0; i < DATA.lines.length; i++) if (!Film.scenes[i]) oops('scene ' + i, 'belum dibuat');
  return { errors: Film.errors, sounds: Film.sounds.filter(s => isFinite(s.at)), cost: Film.cost, said: Film.said.map(s => [...s]) };
}
