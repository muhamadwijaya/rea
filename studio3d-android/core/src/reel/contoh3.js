// Contoh bawaan 3D, kartun luar angkasa: bahan toon bergaris, warna hangat Venus melawan ungu langit.
// 0 Venus raksasa menggantung, penjelajah mendarat; batang hari melewati batang tahun; kamera dari jauh ke dekat.
// 1 Gajah kecil mendorong Venus yang nyaris diam, Bumi berputar kencang; penghitung sampai 243.
// 2 Dari atas: Venus mengelilingi matahari, jejaknya menutup lingkaran; penghitung 225.
// 3 Permukaan Venus: pesta ulang tahun, kue, lilin, dan konfeti; matahari belum terbenam.
gaya({ bahan: 'toon', langkah: 4, garis: '#231a35', tebal: .02, tepi: .32, butir: .04 });
const venus = (S, R, o) => S.planet(R, (c, w, h) => { const r = rnd(4); c.fillStyle = '#f0a13c'; c.fillRect(0, 0, w, h); for (let k = 0; k < 60; k++) { c.fillStyle = ['#ffd98a', '#c96f22', '#f7bd62'][k % 3]; c.globalAlpha = .7; c.beginPath(); c.ellipse(r() * w, r() * h, 60 + r() * 190, 6 + r() * 17, 0, 0, TAU); c.fill(); } }, { air: '#ffc06a', ...o });
const bumi = (S, R, o) => S.planet(R, (c, w, h) => { const r = rnd(9); c.fillStyle = '#2f7fd0'; c.fillRect(0, 0, w, h); c.fillStyle = '#57b36a'; for (let k = 0; k < 26; k++) { c.beginPath(); c.ellipse(r() * w, h * .2 + r() * h * .6, 20 + r() * 70, 14 + r() * 38, r() * 3, 0, TAU); c.fill(); } c.fillStyle = '#fff'; c.fillRect(0, 0, w, 26); c.fillRect(0, h - 26, w, 26); }, { air: '#8cd0ff', ...o });
const astro = (S, o) => { const a = S.person({ shirt: '#2fb8a6', pants: '#2fb8a6', shoe: '#f4f0ff', sleeve: 'panjang', cut: 'keriting', ...o }); a.head.add(S.ball(.3, '#dff4ff', { kind: 'kaca', clear: .2, at: [0, .2, 0], line: null })); S.box(.34, .42, .18, '#e2556b', { to: a.chest, at: [0, .26, -.22] }); return a; };
scene(0, S => {
  S.place('angkasa'); const v = venus(S, 2.3, { at: [.6, 3, -4] }), rock = S.rock(1.5, '#8a7aa8', { at: [0, -1.3, .6], scale: [1.9, .9, 1.2] }), a = astro(S, { at: [-.75, .02, .8] });
  const bars = [['1 TAHUN', '#3ec1f3', 1.25], ['1 HARI', '#ff4d6d', 1.95]].map(([s, c, h], k) => { const g = S.group({ at: [.75 + k * .8, .1, .6] }), b = S.box(.42, 1, .42, c, { to: g, at: [0, .5, 0] }), l = S.label(s, { h: .2, to: g }); return { g, b, l, h }; }), up = [at(0, 'tahun'), at(0, 'hari')]; rock.receiveShadow = true;
  S.cam([{ t: 0, at: [-.5, 1, 9.5], look: [.3, 1.9, 0], lens: 52 }, { t: up[0], at: [.4, 1.5, 6.4], look: [.3, 1.3, 0], lens: 52 }, { t: S.L.seconds, at: [.9, 1.6, 5.6], look: [.3, 1.35, 0], lens: 50 }]);
  return t => { v.rotation.y = t * .05; a.pose(t > up[0] ? 'tunjuk' : 'lambai', t, { mouth: loud(S.L.start + t), look: .5, mood: 'kaget' }); bars.forEach((x, k) => { const q = Math.max(.02, ease.back(seg(t, up[k], up[k] + .7)) * x.h); x.b.scale.y = q; x.b.position.y = q / 2; x.l.position.y = q + .22; x.l.size(ease.back(seg(t, up[k], up[k] + .4))); }); };
});
scene(1, S => {
  S.place('angkasa'); const v = venus(S, 1.35, { at: [-.2, 1.5, 0] }), b = bumi(S, .62, { at: [1.75, 3.5, -1] }), g = S.animal('gajah', { at: [-2.6, 0, .6], scale: .5 }); S.land(30, (x, z) => noise(x) * .05 + noise(z) * .05, '#6c5a92');
  S.fx('tanah', { at: [-2.9, .1, .7], size: .6 }); S.fx('kecepatan', { at: [1.75, 3.5, -1], size: .25, warna: '#9fe0ff' });
  S.cam([{ t: 0, at: [-3.2, 1, 4.2], look: [-1.5, 1, 0], lens: 44 }, { t: S.L.seconds * .6, at: [-.6, 1.9, 8.2], look: [-.35, 2, 0], lens: 46 }]);
  S.hud = (c, t, p) => text(c, Math.round(243 * ease.out(seg(p, .2, .85))) + ' HARI', W / 2, H * .2, { size: 110, fill: '#ffe08a', line: '#231a35', width: 18 });
  return t => { g.pose('jalan', t, { speed: .5 }); g.position.x = -2.75 + t * .04; v.rotation.y = t * .06; b.rotation.y = t * 7; };
});
scene(2, S => {
  S.place('angkasa'); const sun = S.ball(.9, '#ffc933', { glow: 1.2 }), v = venus(S, .42), R = 2.7, dots = S.many(72, new THREE.SphereGeometry(.045, 8, 6), '#ffd98a', () => {}, { kind: 'datar', line: null, shadow: false }); S.glow([0, 0, 0], '#ffb13a', 5); S.lamp([0, 0, 0], '#ffe0a0', 30, 20); S.fx('energi', { size: .8, warna: ['#fff0b0', '#ffb13a', '#ff6a1a'], cahaya: false });
  S.cam([{ t: 0, at: [0, 5, 6.5], look: [0, 0, 0], lens: 48 }, { t: S.L.seconds, at: [1.2, 9.5, 3.2], look: [0, 0, 0], lens: 48, roll: .25 }]);
  S.hud = (c, t, p) => text(c, Math.round(225 * ease.io(seg(p, .08, .8))) + ' HARI', W / 2, H * .16, { size: 104, fill: '#fff', line: '#231a35', width: 18 });
  return (t, p) => { const k = ease.io(seg(p, .08, .8)) * TAU; sun.rotation.y = t * .4; v.position.set(Math.sin(k) * R, 0, Math.cos(k) * R); v.rotation.y = -t; dots.put((n, d) => { const a = n / 72 * TAU; d.position.set(Math.sin(a) * R, 0, Math.cos(a) * R); d.scale.setScalar(a <= k ? 1 : .001); }); };
});
scene(3, S => {
  S.place('gurun', { light: 'senja', ground: '#d9793a' }); const a = astro(S, { at: [-1.05, 0, 0], rot: [0, .5, 0] }), b = astro(S, { at: [1.1, 0, -.1], rot: [0, -.5, 0], shirt: '#8a5cd6', pants: '#8a5cd6', child: true });
  S.cyl(.5, .42, .7, '#8a7aa8', { at: [0, .35, .3] }); S.cyl(.38, .38, .24, '#ffe9f1', { at: [0, .82, .3] }); S.cyl(.26, .26, .2, '#ff8fb3', { at: [0, 1.03, .3] }); S.cyl(.022, .022, .2, '#3ec1f3', { at: [0, 1.22, .3], line: null }); S.fx('lilin', { at: [0, 1.33, .3] }); S.fx('konfeti', { from: S.L.seconds * .35, at: [0, .6, -.4] }); S.fx('pasir', { banyak: .25 });
  S.cam([{ t: 0, at: [.1, 1.45, 1.9], look: [0, 1.15, .3], lens: 34 }, { t: S.L.seconds * .45, at: [.3, 1.5, 5.2], look: [0, 1.25, 0], lens: 46 }]);
  return t => { const m = loud(S.L.start + t); a.pose('senang', t, { mouth: m }); b.pose('angkat', t, { mouth: m * .6, mood: 'senang' }); };
});
for (let i = 1; i < 4; i++) cut(i, .35, (c, before, after, k) => { before(); c.beginPath(); c.arc(W / 2, H / 2, ease.in(k) * Math.hypot(W, H) * .6, 0, TAU); c.clip(); after(); });
sound(0, 0, 'rise', .6); sound(1, 0, 'whoosh'); sound(2, 0, 'sparkle', .7); sound(3, .5, 'sparkle'); sound(3, 1.5, 'pop');
