// Contoh bawaan, gaya kartun komedi luar angkasa: garis tebal yang hidup, warna rata, satu palet per dunia.
// 0 Venus raksasa dan penjelajah kecil; batang "1 hari" tumbuh melewati "1 tahun"; mendekat lalu tanda tanya.
// 1 Siput mendorong Venus berputar, Bumi berputar kencang di sampingnya; penghitung sampai 243; geser ke samping.
// 2 Dari atas: Venus mengitari matahari, jejaknya menutup lingkaran; penghitung 225; menjauh dan berputar.
// 3 Di permukaan Venus: pesta ulang tahun, matahari belum juga terbenam; sangat dekat ke lilin lalu mundur.
const INK = '#231a35', VENUS = '#f0a13c', DARK = '#c96f22', PALE = '#ffd98a';
const blob = (x, y, r, t, seed, wob = .02) => boil(Array.from({ length: 22 }, (_, i) => [x + Math.cos(i / 22 * TAU) * r * (1 + hash(i + seed) * wob), y + Math.sin(i / 22 * TAU) * r * (1 + hash(i + seed + 40) * wob)]), t, 1.6, seed);
const stars = (key, base, band) => cache(key, 1000, 1500, (c, w, h) => {
  const r = rnd(7); c.fillStyle = base; c.fillRect(0, 0, w, h); c.fillStyle = band;
  for (let i = 0; i < 5; i++) { c.beginPath(); c.ellipse(r() * w, r() * h, 260 + r() * 260, 40 + r() * 50, -.4, 0, TAU); c.fill(); }
  for (let i = 0; i < 170; i++) { c.fillStyle = r() < .2 ? '#ffe9a8' : '#ffffff'; c.globalAlpha = .35 + r() * .65; const s = 1.5 + r() * 3.5; c.beginPath(); c.arc(r() * w, r() * h, s, 0, TAU); c.fill(); }
  c.globalAlpha = 1;
});
/** Venus: spin menggeser pita awannya, jadi putarannya terlihat. */
function venus(c, x, y, r, t, spin, mood = 'biasa', talk = 0) {
  curve(c, blob(x, y, r, t, 3), true); c.save(); paint(c, VENUS); c.clip();
  for (let k = 0; k < 7; k++) {
    const yy = y - r + r * .3 * k + r * .1, off = ((spin * r * 2 * (k % 2 ? 1 : 1.15) + k * r * .7) % (r * 4) + r * 4) % (r * 4) - r * 2;
    for (const o of [off, off - r * 4]) { c.fillStyle = k % 3 ? PALE : DARK; c.beginPath(); c.ellipse(x + o, yy, r * (.75 + hash(k) * .4), r * (.055 + hash(k + 5) * .05), 0, 0, TAU); c.fill(); }
  }
  c.fillStyle = 'rgba(110,40,30,.28)'; c.beginPath(); c.arc(x, y, r * 1.02, 0, TAU); c.arc(x - r * .28, y - r * .22, r * 1.02, 0, TAU, true); c.fill('evenodd');
  c.restore(); curve(c, blob(x, y, r, t, 3), true); paint(c, null, INK, 9);
  if (mood) face(c, x, y - r * .08, r * .5, t, mood, talk);
}
function face(c, x, y, s, t, mood, talk) {
  const blink = noise(Math.floor(t * 12) * .31 + 4) > .78 ? .15 : 1, lid = mood === 'ngantuk' ? .5 : 1;
  for (const d of [-1, 1]) {
    c.beginPath(); c.ellipse(x + d * s * .34, y, s * .3, s * .36 * blink, 0, 0, TAU); paint(c, '#fff', INK, 6);
    if (blink === 1) { c.beginPath(); c.arc(x + d * s * .34 + s * .06, y + s * (mood === 'ngantuk' ? .14 : 0), s * .07, 0, TAU); paint(c, INK); }
    if (lid < 1 && blink === 1) { c.beginPath(); c.ellipse(x + d * s * .34, y, s * .31, s * .37, 0, Math.PI, TAU); paint(c, DARK, INK, 6); }
  }
  c.beginPath(); c.ellipse(x, y + s * .66, s * .2, s * (.05 + talk * .22), 0, 0, TAU); paint(c, '#7a2036', INK, 6);
}
/** Penjelajah: helm bulat, baju toska, ransel. Kakinya di (0,0), tingginya 200. */
function kid(c, x, y, s, t, { up = 0, look = 1, run = 0, mouth = 0, wow = 0 } = {}) {
  place(c, x, y, s, 0, c => {
    const f = twos(t), bob = Math.sin(f * 9) * (2 + run * 5), sw = Math.sin(f * 14) * 26 * run, suit = '#2fb8a6';
    limb(c, -16, -74 + bob, -20 + sw, 0, 40, 40, 1, 24, suit, INK, 5); limb(c, 16, -74 + bob, 20 - sw, 0, 40, 40, 1, 24, suit, INK, 5);
    for (const [a, b] of [[-20 + sw, 0], [20 - sw, 0]]) { c.beginPath(); c.ellipse(a + 7 * look, b, 20, 11, 0, 0, TAU); paint(c, '#f4f0ff', INK, 5); }
    c.beginPath(); c.roundRect(-44 * look - 18, -132 + bob, 36, 60, 12); paint(c, '#e2556b', INK, 5);
    c.beginPath(); c.roundRect(-34, -138 + bob, 68, 74, 26); paint(c, suit, INK, 6);
    const h = lerp(-84, -196, ease.back(up)), wave = up > .5 ? Math.sin(f * 16) * 9 : 0;
    limb(c, -30, -122 + bob, -66 - wave, h + bob, 36, 36, -1, 20, suit, INK, 5); limb(c, 30, -122 + bob, 66 + wave, h + bob, 36, 36, 1, 20, suit, INK, 5);
    c.beginPath(); c.arc(0, -186 + bob, 56, 0, TAU); paint(c, '#f4f0ff', INK, 6);
    c.beginPath(); c.ellipse(9 * look, -186 + bob, 43, 40, 0, 0, TAU); paint(c, '#7a4b33', INK, 5);
    for (const d of [-1, 1]) { c.beginPath(); c.ellipse(9 * look + d * 17, -192 + bob, 13, 15 + wow * 4, 0, 0, TAU); paint(c, '#fff', INK, 4); c.beginPath(); c.arc(9 * look + d * 17 + 4 * look, -191 + bob, 4.5, 0, TAU); paint(c, INK); }
    c.beginPath(); c.ellipse(9 * look, -164 + bob, 9 + wow * 3, 2 + mouth * 9 + wow * 8, 0, 0, TAU); paint(c, '#5b1a26', INK, 4);
    c.beginPath(); c.arc(-14, -206 + bob, 13, 3.4, 4.6); c.strokeStyle = 'rgba(255,255,255,.75)'; c.lineWidth = 6; c.stroke();
  });
}
const sun = (c, x, y, r, t) => {
  for (let i = 0; i < 14; i++) { const a = i / 14 * TAU + twos(t) * .3, k = r * (1.34 + .1 * noise(i * 3 + twos(t) * 6)); c.beginPath(); c.moveTo(x + Math.cos(a - .15) * r * 1.02, y + Math.sin(a - .15) * r * 1.02); c.lineTo(x + Math.cos(a) * k, y + Math.sin(a) * k); c.lineTo(x + Math.cos(a + .15) * r * 1.02, y + Math.sin(a + .15) * r * 1.02); c.closePath(); paint(c, '#ff8a2b', INK, 6); }
  curve(c, blob(x, y, r, t, 11), true); paint(c, '#ffcf3f', INK, 8); c.beginPath(); c.arc(x - r * .3, y - r * .3, r * .32, 0, TAU); paint(c, '#ffe98f');
};
const pill = (c, s, x, y, size, fill, ink = '#fff', k = 1) => { if (k <= 0) return; place(c, x, y, ease.back(k), 0, c => { c.font = '900 ' + size + 'px sans-serif'; const w = c.measureText(s).width + size * .9; c.beginPath(); c.roundRect(-w / 2, -size * .78, w, size * 1.5, size * .5); paint(c, fill, INK, 7); c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillStyle = ink; c.fillText(s, 0, 0); }); };

scene(0, (c, t, p, L) => {
  const day = at(0, 'hari'), year = at(0, 'tahunnya'), ask = at(0, 'Kok');
  cam(c, { x: 360, y: lerp(560, 640, ease.io(p)), z: lerp(1.35, 1, ease.out(t / 1.1)) + seg(t, ask, ask + .5) * .12, r: noise(t * .6) * .012 }, c => {
    put(c, stars('malam', '#2b2060', '#3a2c7d'), -140, -110, 1000, 1500);
    const drop = ease.bounce(t / .9); venus(c, 360, 690 + Math.sin(t * 2) * 6, 262, t, t * .05, 'biasa', loud(L.start + t));
    kid(c, 360, lerp(-120, 434, drop), .74, t, { up: seg(t, ask, ask + .2), mouth: 0, wow: seg(t, year, year + .2), look: 1 });
  });
  const a = ease.out(seg(t, day, year + .5)), b = ease.back(seg(t, year, year + .35));
  if (t > day) { c.beginPath(); c.roundRect(50, 96, lerp(70, 500, a), 56, 22); paint(c, '#ff7aa2', INK, 7); text(c, '1 HARI', 74, 126, { size: 36, align: 'left', fill: '#fff', line: INK, width: 8 }); }
  if (t > year) { c.beginPath(); c.roundRect(50, 168, Math.max(60, 410 * b), 56, 22); paint(c, '#5ad1ff', INK, 7); text(c, '1 TAHUN', 74, 198, { size: 36, align: 'left', fill: '#fff', line: INK, width: 8 }); }
  for (let i = 0; i < 3; i++) { const k = ease.spring(t - ask - i * .12); if (k > 0) place(c, [150, 575, 520][i], [470, 520, 372][i], k * [1, .8, .6][i], Math.sin(twos(t) * 5 + i) * .15, c => text(c, '?', 0, 0, { size: 190, fill: '#ffd84a', line: INK, width: 22 })); }
});
sound(0, .55, 'thump'); sound(0, 'tahunnya', 'pop'); sound(0, 'Kok', 'rise', .8);

scene(1, (c, t, p, L) => {
  const slow = at(1, 'lambat'), go = at(1, 'putaran'), n = at(1, 'dua'), end = until(1, 'tiga'), spin = t * .035;
  cam(c, { x: lerp(300, 380, ease.io(p)), y: 600, z: 1.05 + ease.io(seg(t, slow, go)) * .28 - ease.io(seg(t, go, n)) * .3, r: 0 }, c => {
    put(c, stars('ungu', '#4b1d57', '#642a70'), -160, -160, 1000, 1500);
    venus(c, 300, 640, 235, t, spin, 'ngantuk', .1);
    // Siput mendorong tepi planet: putarannya memang selambat itu.
    place(c, 300 + Math.cos(-1.1 + spin) * 252, 640 + Math.sin(-1.1 + spin) * 252, 1.15, .47 + spin, c => {
      const push = Math.sin(twos(t) * 6) * 5; curve(c, boil([[-62, 6], [-30, -8], [30, -8], [62 + push, -34], [82 + push, -26], [70 + push, 4], [30, 10]], t, 1, 5), true); paint(c, '#9be25f', INK, 6);
      for (const d of [0, 14]) { c.beginPath(); c.moveTo(64 + d + push, -30); c.lineTo(68 + d + push, -58); paint(c, null, INK, 5); c.beginPath(); c.arc(68 + d + push, -62, 8, 0, TAU); paint(c, '#fff', INK, 4); }
      c.beginPath(); c.arc(-12, -36, 34, 0, TAU); paint(c, '#ff7aa2', INK, 6); c.beginPath(); for (let i = 0; i < 26; i++) c.lineTo(-12 + Math.cos(i * .45) * i * 1, -36 + Math.sin(i * .45) * i * 1); paint(c, null, INK, 4);
      if (t % 1.4 < .7) { c.beginPath(); c.ellipse(100, -66 - (t % 1.4) * 20, 6, 10, .4, 0, TAU); paint(c, '#8fe3ff', INK, 3); }
    });
    const e = ease.back(seg(t, go, go + .4)); if (e > 0) place(c, 610, 800, e, 0, c => { // Bumi berputar kencang di sebelahnya.
      c.beginPath(); c.arc(0, 0, 74, 0, TAU); c.save(); paint(c, '#3d8bff'); c.clip(); for (let i = 0; i < 4; i++) { const o = ((t * 260 + i * 95) % 380) - 190; curve(c, [[o - 30, -40], [o + 20, -50], [o + 34, 0], [o, 44], [o - 26, 10]], true, 1); paint(c, '#5fd36a'); } c.restore(); c.beginPath(); c.arc(0, 0, 74, 0, TAU); paint(c, null, INK, 7);
      for (const s of [0, 2.1, 4.2]) { c.beginPath(); c.arc(0, 0, 98, s + t * 9, s + t * 9 + 1); c.strokeStyle = '#fff'; c.lineWidth = 7; c.stroke(); }
    });
  });
  const k = seg(t, n, end); if (t > n) { text(c, String(Math.round(243 * ease.out(k))), 330, 235, { size: 190, fill: '#ffd84a', line: INK, width: 24 }); pill(c, 'HARI BUMI', 330, 350, 46, '#ff7aa2', '#fff', seg(t, end - .3, end)); }
  else pill(c, 'LAMBAAAT', 300, 270, 60, '#9be25f', INK, seg(t, slow, slow + .3));
});
sound(1, 'lambat', 'wind', .7); sound(1, 'putaran', 'pop'); sound(1, 'dua', 'click'); sound(1, 'tiga', 'ding');

scene(2, (c, t, p, L) => {
  const s0 = at(2, 'mengelilingi'), n = at(2, 'dua'), end = until(2, 'lima'), a = ease.io(seg(t, s0, end)) * TAU, R = 235;
  cam(c, { x: 360, y: 500, z: lerp(1.5, 1, ease.io(seg(t, 0, s0 + .5))), r: lerp(-.35, .05, ease.out(p)) }, c => {
    put(c, stars('laut', '#0c4a63', '#125f7a'), -140, -190, 1000, 1500);
    c.setLineDash([16, 20]); c.beginPath(); c.arc(360, 560, R, 0, TAU); c.strokeStyle = 'rgba(255,255,255,.4)'; c.lineWidth = 7; c.stroke(); c.setLineDash([]);
    if (a > 0) { c.beginPath(); c.arc(360, 560, R, -Math.PI / 2, -Math.PI / 2 + a); c.strokeStyle = INK; c.lineWidth = 34; c.lineCap = 'round'; c.stroke(); c.strokeStyle = '#ff7aa2'; c.lineWidth = 20; c.stroke(); }
    sun(c, 360, 560, 104, t); const f = -Math.PI / 2 + a; place(c, 360 + Math.cos(f) * R, 560 + Math.sin(f) * R, 1, 0, c => venus(c, 0, 0, 62, t, t * .05, '', 0));
    kid(c, 360 + Math.cos(f) * R, 560 + Math.sin(f) * R - 54, .46, t, { run: a > 0 && a < TAU ? 1 : 0, up: seg(t, end, end + .2) });
  });
  if (t > n) { text(c, String(Math.round(225 * ease.out(seg(t, n, end)))), 330, 118, { size: 130, fill: '#5ad1ff', line: INK, width: 24 }); pill(c, '1 PUTARAN = 1 TAHUN', 350, 212, 32, '#ff7aa2', '#fff', seg(t, end - .3, end)); }
});
sound(2, 'mengelilingi', 'whoosh'); sound(2, 'lima', 'sparkle');

scene(3, (c, t, p, L) => {
  const cake = at(3, 'ulang'), before = at(3, 'sebelum'), done = at(3, 'selesai');
  const back = ease.io(seg(t, cake + .25, before + .3));
  cam(c, { x: lerp(300, 360, back), y: lerp(660, 600, back), z: lerp(2.1, 1, back) }, c => {
    c.fillStyle = '#ffb765'; c.fillRect(-300, -300, 1400, 1900); c.fillStyle = '#ffa04d'; c.fillRect(-300, 250, 1400, 150); c.fillStyle = '#f7863c'; c.fillRect(-300, 400, 1400, 170);
    sun(c, 530, 420, 92, t);
    for (let i = 0; i < 3; i++) { const x = ((i * 330 + t * 14) % 1100) - 180; c.beginPath(); c.ellipse(x, 190 + i * 62, 130, 24, 0, 0, TAU); paint(c, '#ffe0a3'); }
    curve(c, [[-300, 600], [-120, 520], [40, 610], [230, 548], [420, 618], [640, 560], [900, 640], [1000, 1700], [-300, 1700]], true, .7); paint(c, '#c4622b', INK, 8);
    curve(c, [[-300, 770], [100, 730], [420, 752], [760, 722], [1100, 760], [1100, 1700], [-300, 1700]], true, .7); paint(c, '#97431f', INK, 8);
    for (const [x, y, s] of [[90, 880, 1], [600, 850, .8], [470, 1010, 1.3], [180, 1090, .9]]) { c.beginPath(); c.ellipse(x, y, 60 * s, 18 * s, 0, 0, TAU); paint(c, '#7a3318', INK, 5); }
    kid(c, 520, 792, 1.05, t, { up: seg(t, before, before + .25), look: -1, mouth: loud(L.start + t), wow: seg(t, done, done + .2) });
    // Kue tiga tingkat dengan lilin yang menyala.
    for (const [w, y, col] of [[230, 770, '#ff7aa2'], [170, 706, '#fff3dc'], [110, 642, '#5ad1ff']]) { c.beginPath(); c.roundRect(280 - w / 2, y - 60, w, 64, 14); paint(c, col, INK, 7); c.beginPath(); for (let i = 0; i <= 6; i++) c.arc(280 - w / 2 + 12 + i * (w - 24) / 6, y - 54, (w - 24) / 12, 0, Math.PI); paint(c, '#fff', INK, 4); }
    c.beginPath(); c.roundRect(271, 528, 18, 56, 6); paint(c, '#ffd84a', INK, 5); const fl = 1 + noise(twos(t) * 9) * .2; curve(c, [[280, 482 - 10 * fl], [296, 512], [280, 528], [264, 512]], true, 1.1); paint(c, '#ff6a2b', INK, 5); c.beginPath(); c.ellipse(280, 515, 6, 9, 0, 0, TAU); paint(c, '#fff2a8');
  });
  const r = rnd(5); if (t > cake + .3) for (let i = 0; i < 46; i++) { const u = t - cake - .3, x = 60 + r() * 600, v = 260 + r() * 260, d = r() * 1.2, y = -60 + (u - d) * v, col = ['#ff7aa2', '#5ad1ff', '#ffd84a', '#9be25f'][i % 4]; if (u > d && y < 1300) place(c, x + Math.sin(u * 4 + i) * 22, y, [Math.cos(u * 9 + i), 1], u * 3 + i, c => { c.fillStyle = col; c.fillRect(-9, -14, 18, 28); }); }
  if (t > cake) place(c, 340, 180, ease.back(seg(t, cake, cake + .35)), -.04, c => text(c, 'ULANG TAHUN!', 0, 0, { size: 96, max: 520, rows: 2, fill: '#fff', line: INK, width: 22 }));
  pill(c, 'MASIH SIANG', 500, 300, 36, '#ffd84a', INK, seg(t, before, before + .3));
});
sound(3, 'ulang', 'sparkle'); sound(3, 'sebelum', 'pop'); sound(3, 'selesai', 'crash', .5);

// Peralihan dari bahannya sendiri: planet yang menelan layar, sapuan ekor komet, dan pintu bundar.
cut(1, .4, (c, a, b, k) => { a(); c.beginPath(); c.arc(360, 640, 760 * ease.in(k * 1.6), 0, TAU); c.fillStyle = VENUS; c.fill(); c.beginPath(); c.arc(360, 640, 800 * ease.out((k - .4) / .6), 0, TAU); c.clip(); if (k > .4) b(); });
cut(2, .35, (c, a, b, k) => { a(); const x = lerp(-300, 1100, ease.io(k)); c.beginPath(); c.moveTo(-400, 0); c.lineTo(x, 0); c.lineTo(x - 260, H); c.lineTo(-400, H); c.closePath(); c.save(); c.clip(); b(); c.restore(); c.beginPath(); c.moveTo(x, -20); c.lineTo(x - 260, H + 20); c.strokeStyle = INK; c.lineWidth = 46; c.stroke(); c.strokeStyle = '#ffcf3f'; c.lineWidth = 28; c.stroke(); });
cut(3, .4, (c, a, b, k) => { if (k < .5) { a(); c.beginPath(); c.rect(0, 0, W, H); c.arc(360, 560, 800 * (1 - ease.in(k * 2)), 0, TAU, true); c.fillStyle = '#ffcf3f'; c.fill(); } else { b(); c.beginPath(); c.rect(0, 0, W, H); c.arc(300, 520, 900 * ease.out(k * 2 - 1), 0, TAU, true); c.fillStyle = '#ffcf3f'; c.fill(); } });
