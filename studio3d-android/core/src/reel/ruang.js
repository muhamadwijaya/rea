'use strict';
// Perkakas film 3D di atas Three.js (MIT). scene(i, S => { ...bangun...; return (t, p, L) => { ...gerakkan... }; })
// Dunianya dibangun sekali, lalu tiap gambar hanya bergantung pada detiknya, jadi beberapa juru gambar boleh mengerjakan gambar yang berbeda.
const gaya = (() => {
const T = THREE, V = (x = 0, y = 0, z = 0) => Array.isArray(x) ? new T.Vector3(...x) : x.isVector3 ? x.clone() : new T.Vector3(x, y, z), C = x => new T.Color(x);
const G = { bahan: 'toon', langkah: 3, garis: null, tebal: .022, butir: .05, tepi: .28, titik: 0, warna: null, kertas: null };
const glass = blank(DATA.width, DATA.height); let gl, env, ramp;
try {
  gl = new T.WebGLRenderer({ canvas: glass, antialias: true, alpha: false, powerPreference: 'high-performance' });
  gl.setSize(DATA.width, DATA.height, false); gl.shadowMap.enabled = true; gl.shadowMap.type = T.PCFSoftShadowMap; gl.debug.checkShaderErrors = true;
} catch (e) { oops('film.js', 'WebGL tidak tersedia di WebView ponsel ini'); }

// ---- bahan
const steps = () => ramp || (ramp = (() => { const n = Math.max(2, G.langkah), d = new Uint8Array(n * 4); for (let i = 0; i < n; i++) { const v = Math.round(lerp(95, 255, i / (n - 1))); d.set([v, v, v, 255], i * 4); } const x = new T.DataTexture(d, n, 1); x.minFilter = x.magFilter = T.NearestFilter; x.needsUpdate = true; x.keep = true; return x; })());
/** Pantulan untuk logam dan kaca: langit terang di atas, lantai gelap, dan dua jendela studio. */
const shine = () => env || (env = (() => {
  const w = 64, h = 32, d = new Float32Array(w * h * 4);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) { const up = y / h, win = (Math.abs(x - 14) < 5 || Math.abs(x - 44) < 4) && up > .55 && up < .85 ? 3.5 : 0, v = lerp(.16, .95, ease.io(up)) + win; d.set([v, v * 1.01, v * 1.05, 1], (y * w + x) * 4); }
  const e = new T.DataTexture(d, w, h, T.RGBAFormat, T.FloatType); e.mapping = T.EquirectangularReflectionMapping; e.needsUpdate = true; const g = new T.PMREMGenerator(gl), r = g.fromEquirectangular(e).texture; r.keep = true; return r;
})());
function mat(color = '#ccc', { kind = G.bahan, glow = 0, clear = 1, rough, metal, flat = false, map = null, side } = {}) {
  const o = { color: C(color), map, side: side || T.FrontSide, transparent: clear < 1, opacity: clear, depthWrite: clear >= 1 }; let m;
  if (kind === 'datar' || glow >= 1) { m = new T.MeshBasicMaterial(o); if (glow > 1) m.color.multiplyScalar(Math.min(glow, 2)); return m; }
  if (kind === 'toon') m = new T.MeshToonMaterial({ ...o, gradientMap: steps() });
  else if (kind === 'logam') m = new T.MeshStandardMaterial({ ...o, metalness: metal ?? .95, roughness: rough ?? .24, envMap: shine(), flatShading: flat });
  else if (kind === 'kaca') m = new T.MeshStandardMaterial({ ...o, transparent: true, depthWrite: false, opacity: clear < 1 ? clear : .32, metalness: .1, roughness: rough ?? .04, envMap: shine(), envMapIntensity: 1.5 });
  else if (kind === 'kilap') m = new T.MeshStandardMaterial({ ...o, metalness: .05, roughness: rough ?? .22, envMap: shine(), envMapIntensity: .7, flatShading: flat });
  else m = new T.MeshStandardMaterial({ ...o, metalness: metal ?? 0, roughness: rough ?? (kind === 'kertas' ? 1 : .78), flatShading: flat || kind === 'kertas' });
  if (glow) { m.emissive = C(color); m.emissiveIntensity = glow; } return m;
}

// ---- garis tepi: kulit terbalik yang digembungkan; normalnya dirata-ratakan supaya sudut kotak tidak retak
const inks = new Map();
const ink = (color, wide) => { const k = color + wide; if (!inks.has(k)) { const m = new T.ShaderMaterial({ side: T.BackSide, uniforms: { ink: { value: C(color) }, wide: { value: wide } }, vertexShader: 'attribute vec3 tepi; uniform float wide; void main() { vec3 n = tepi; vec4 at = vec4(position, 1.0);\n#ifdef USE_INSTANCING\nat = instanceMatrix * at; n = mat3(instanceMatrix) * n;\n#endif\nvec4 v = modelViewMatrix * at; vec3 m = normalize(normalMatrix * n); v.xyz += m * wide * clamp(-v.z * .16, .35, 4.0); gl_Position = projectionMatrix * v; }', fragmentShader: 'uniform vec3 ink; void main() { gl_FragColor = vec4(ink, 1.0);\n#include <colorspace_fragment>\n}' }); m.keep = true; inks.set(k, m); } return inks.get(k); };
function hull(g) {
  if (g.attributes.tepi) return; const p = g.attributes.position, n = g.attributes.normal, all = new Map(), key = i => Math.round(p.getX(i) * 500) + ',' + Math.round(p.getY(i) * 500) + ',' + Math.round(p.getZ(i) * 500);
  for (let i = 0; i < p.count; i++) { const k = key(i), v = all.get(k) || [0, 0, 0]; v[0] += n.getX(i); v[1] += n.getY(i); v[2] += n.getZ(i); all.set(k, v); }
  const out = new Float32Array(p.count * 3); for (let i = 0; i < p.count; i++) { const v = all.get(key(i)), l = Math.hypot(...v) || 1; out.set([v[0] / l, v[1] / l, v[2] / l], i * 3); } g.setAttribute('tepi', new T.BufferAttribute(out, 3));
}
function rounded(w, h, d, r) {
  r = Math.min(r, w / 2, h / 2, d / 2); const g = new T.BoxGeometry(1, 1, 1, 7, 7, 7), p = g.attributes.position, n = g.attributes.normal, half = [w / 2, h / 2, d / 2];
  // Tepi petaknya dirapatkan ke sudut, jadi lengkungnya halus dengan sedikit segitiga.
  const at = (v, k) => { const s = Math.sign(v), a = Math.abs(v) * 2, m = half[k] - r; return a > .99 ? s * half[k] : a > .7 ? s * (m + r * .72) : a > .4 ? s * (m + r * .25) : s * m * (a / .1428571) * .999; };
  for (let i = 0; i < p.count; i++) { const v = [at(p.getX(i), 0), at(p.getY(i), 1), at(p.getZ(i), 2)], c = v.map((x, k) => clamp(x, -(half[k] - r), half[k] - r)), q = v.map((x, k) => x - c[k]), l = Math.hypot(...q); if (l > 1e-6) { p.setXYZ(i, ...c.map((x, k) => x + q[k] / l * r)); n.setXYZ(i, q[0] / l, q[1] / l, q[2] / l); } else p.setXYZ(i, ...v); } return g;
}

// ---- partikel: seluruh geraknya dihitung kartu grafis dari detiknya, jadi ribuan butir pun ringan
const SHAPES = ['lembut', 'bulat', 'garis', 'kilau', 'kertas', 'daun', 'gelembung', 'asap', 'hati', 'koin', 'pecahan'];
const VERT = `attribute vec4 a; attribute vec3 b; uniform float uT, uUntil, uBurst, uDrag, uSwirl, uVort, uPix, uGrow, uSpin, uWarm, uBall; uniform vec2 uLife, uSize, uFade; uniform vec3 uBox, uVel, uRand, uG; varying float vK, vA, vR, vS;
void main() { float life = mix(uLife.x, uLife.y, a.x), age, turn = 0.0;
 if (uBurst > 0.0) { age = uT - a.y * uBurst; } else { float q = uT + a.y * life; turn = floor(q / life); age = q - turn * life; }
 float born = uT - age; bool on = age >= 0.0 && age <= life && (uWarm > 0.5 || born >= -0.001) && born <= uUntil;
 vec3 r = fract(b + turn * vec3(.618, .414, .732)) * 2.0 - 1.0, r2 = fract(b.zxy * 7.13 + a.wzx + turn * .37) * 2.0 - 1.0; if (uBall > 0.5) r2 = normalize(r2 + 1e-4) * (.35 + .65 * a.z);
 float s = uDrag > 0.0 ? (1.0 - exp(-uDrag * age)) / uDrag : age; vec3 p = uBox * r + (uVel + uRand * r2) * s + .5 * uG * age * age;
 p += uSwirl * vec3(sin(age * 1.7 + a.z * 6.28), .35 * sin(age * 2.3 + a.w * 6.28), cos(age * 1.3 + a.x * 6.28));
 float w = uVort * age; p.xz = mat2(cos(w), sin(w), -sin(w), cos(w)) * p.xz; float k = clamp(age / life, 0.0, 1.0);
 vec4 v = modelViewMatrix * vec4(p, 1.0); float size = mix(uSize.x, uSize.y, a.w) * mix(1.0, uGrow, k) * length(modelMatrix[0].xyz) * uPix * projectionMatrix[1][1] / max(-v.z, .05);
 vK = k; vR = a.z; vS = (a.x * 6.28 + age * uSpin * (a.w > .5 ? 1.0 : -1.0)); vA = on ? smoothstep(0.0, uFade.x + 1e-3, k) * (1.0 - smoothstep(1.0 - uFade.y - 1e-3, 1.0, k)) * min(1.0, size / 1.6)  * smoothstep(.5, 2.2, -v.z) : 0.0;
 gl_Position = on ? projectionMatrix * v : vec4(9.0, 9.0, 9.0, 1.0); gl_PointSize = clamp(size, 1.6, 700.0); }`;
const FRAG = `uniform vec3 c0, c1, c2; uniform float uAlpha, uHard, uTilt; varying float vK, vA, vR, vS;
float h(vec2 p) { return fract(sin(dot(p, vec2(41.3, 289.1))) * 4375.5); } float ns(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h(i), h(i + vec2(1, 0)), f.x), mix(h(i + vec2(0, 1)), h(i + vec2(1, 1)), f.x), f.y); }
void main() { vec2 p = (gl_PointCoord - .5) * vec2(2.0, -2.0); float d = length(p), a = 0.0, l = 1.0; mat2 m = mat2(cos(vS), sin(vS), -sin(vS), cos(vS));
#if SHAPE == 0
 a = mix(pow(max(0.0, 1.0 - d), 2.2), smoothstep(1.0, .8, d), uHard);
#elif SHAPE == 1
 a = smoothstep(1.0, .78, d); l = .85 + .25 * (p.y - p.x * .5);
#elif SHAPE == 2
 p = mat2(cos(uTilt), sin(uTilt), -sin(uTilt), cos(uTilt)) * p; a = smoothstep(.07, .0, abs(p.x)) * smoothstep(1.0, .2, abs(p.y));
#elif SHAPE == 3
 p = m * p; a = max(pow(max(0.0, 1.0 - d), 3.0), max(smoothstep(.09, 0.0, abs(p.x)) * smoothstep(1.0, .0, abs(p.y)), smoothstep(.09, 0.0, abs(p.y)) * smoothstep(1.0, .0, abs(p.x)))); a *= .55 + .45 * sin(vS * 5.0);
#elif SHAPE == 4
 p = m * p; p.y /= .25 + .75 * abs(cos(vS * 1.7)); a = step(abs(p.x), .62) * step(abs(p.y), .42); l = .72 + .4 * abs(cos(vS * 1.7));
#elif SHAPE == 5
 p = m * p; p.y /= .35 + .65 * abs(cos(vS * .9)); a = smoothstep(.04, -.04, abs(p.y) - .42 * (1.0 - p.x * p.x)); l = .85 + .3 * step(0.0, p.y) - .3 * smoothstep(.05, .0, abs(p.y));
#elif SHAPE == 6
 a = smoothstep(1.0, .93, d) * (.12 + .88 * smoothstep(.72, .95, d)) + .9 * smoothstep(.2, .1, length(p - vec2(-.42, .45)));
#elif SHAPE == 7
 float q = ns(m * p * 2.3 + vR * 30.0) * .6 + ns(p * 5.0 - vR * 9.0) * .4; a = smoothstep(1.0, .1, d + q * .55); a = mix(a * .62, smoothstep(.18, .26, a) * .92, uHard); l = .82 + .3 * (p.y * .5 + q * .4);
#elif SHAPE == 8
 p = p * 1.25 + vec2(0.0, .12); p.x = abs(p.x); float q = length(p - vec2(.36, .3)); a = (q < .42 || (p.y < .42 && p.x + abs(p.y - .1) * .0 < .74 * (p.y + .85) / 1.2 && p.y > -.85)) ? 1.0 : 0.0; l = .9 + .2 * p.y;
#elif SHAPE == 9
 float sq = max(.12, abs(cos(vS))); p.x /= sq; d = length(p); a = smoothstep(.95, .88, d); l = d > .68 ? .72 : 1.05 + .2 * p.y;
#else
 p = m * p; a = step(p.y, .7 - abs(p.x) * 2.2) * step(-.6, p.y); l = .7 + .5 * abs(cos(vS * 2.0));
#endif
 vec3 c = vK < .5 ? mix(c0, c1, vK * 2.0) : mix(c1, c2, vK * 2.0 - 1.0);
#ifdef MIXED
 c = vR < .33 ? c0 : vR < .66 ? c1 : c2;
#endif
 a *= vA * uAlpha; if (a < .004) discard; gl_FragColor = vec4(c * l, a);
#include <colorspace_fragment>
}`;
// n butir, hidup [detik], kotak asal, arah, acak, tarikan, ukuran; lihat VERT. hawa: sudah memenuhi udara sejak detik nol.
const FX = {
  hujan: { n: 1500, life: [.5, .7], box: [9, 0, 9], up: 9, vel: [-.8, -15, 0], size: [.35, .6], shape: 2, c: ['#cfe6ff', '#cfe6ff', '#fff'], alpha: .55, fade: [.02, .05], tilt: -.05, hawa: 1 },
  badaihujan: { n: 2600, life: [.4, .55], box: [10, 0, 9], up: 9, vel: [-7, -18, 0], size: [.5, .8], shape: 2, c: ['#cfe6ff', '#cfe6ff', '#fff'], alpha: .6, fade: [.02, .05], tilt: -.37, hawa: 1 },
  salju: { n: 700, life: [6, 9], box: [9, 0, 9], up: 8, vel: [.2, -1.1, 0], rand: [.25, .25, .25], swirl: .35, size: [.05, .13], shape: 1, c: ['#fff', '#fff', '#eef6ff'], alpha: .95, hawa: 1 },
  badaisalju: { n: 1600, life: [1.6, 2.6], box: [10, 3, 8], up: 4, vel: [-7, -1.6, 0], rand: [1.5, .6, 1], swirl: .4, size: [.05, .14], shape: 1, c: ['#fff', '#fff', '#dfeeff'], hawa: 1 },
  debu: { n: 130, life: [6, 11], box: [5, 2.4, 5], up: 2.2, vel: [.05, .06, 0], rand: [.1, .08, .1], swirl: .3, size: [.02, .05], shape: 0, c: ['#fff3d0', '#fff3d0', '#ffe6a8'], alpha: .6, add: 1, hawa: 1 },
  abu: { n: 260, life: [5, 8], box: [7, 0, 7], up: 6.5, vel: [.3, -.9, 0], rand: [.3, .2, .3], swirl: .4, size: [.03, .08], shape: 10, c: ['#8b8580', '#6b6560', '#55504c'], spin: 2, hawa: 1 },
  pasir: { n: 1400, life: [1, 1.8], box: [9, 1.6, 6], up: 1.4, vel: [-7, .2, 0], rand: [1.5, .5, .8], swirl: .2, size: [.02, .06], shape: 0, c: ['#e9c98d', '#d9b26c', '#c79a50'], alpha: .8, hawa: 1 },
  kabut: { n: 46, life: [9, 15], box: [8, .5, 7], up: .5, vel: [.25, 0, 0], rand: [.2, .03, .1], size: [3, 5.5], shape: 7, c: ['#fff', '#eef2f8', '#fff'], alpha: .22, fade: [.3, .3], lunak: 1, hawa: 1 },
  daun: { n: 70, life: [5, 8], box: [7, 0, 6], up: 6.5, vel: [-.7, -1, 0], rand: [.5, .25, .4], swirl: .6, size: [.11, .2], shape: 5, c: ['#d98a2b', '#c4572a', '#8f9c3a'], mix: 1, spin: 2.4, hawa: 1 },
  kelopak: { n: 90, life: [5, 9], box: [7, 0, 6], up: 6, vel: [-.5, -.8, 0], rand: [.4, .2, .4], swirl: .6, size: [.08, .14], shape: 5, c: ['#ffc2d6', '#ff9fc0', '#ffe3ec'], mix: 1, spin: 2, hawa: 1 },
  serbuk: { n: 110, life: [5, 9], box: [5, 1.3, 5], up: 1.2, vel: [.15, .12, 0], rand: [.15, .1, .15], swirl: .45, size: [.03, .07], shape: 0, c: ['#fffbe0', '#fff2a8', '#ffe070'], alpha: .9, hawa: 1 },
  kunang: { n: 46, life: [3, 6], box: [5, 1.2, 4], up: 1.4, vel: [0, .05, 0], rand: [.2, .12, .2], swirl: .6, size: [.1, .2], shape: 0, c: ['#e8ff7a', '#c8ff5a', '#e8ff7a'], add: 1, fade: [.4, .4], hawa: 1 },
  bintang: { n: 500, life: [3, 7], box: [30, 18, 1], up: 8, z: -30, size: [.12, .4], shape: 3, c: ['#fff', '#cfe0ff', '#ffe9c0'], mix: 1, add: 1, fade: [.4, .4], spin: .15, hawa: 1 },
  gelembung: { n: 60, life: [3, 6], box: [3, .2, 3], vel: [0, .9, 0], rand: [.15, .3, .15], swirl: .22, size: [.06, .2], shape: 6, c: ['#eafaff', '#d5f2ff', '#fff'], alpha: .9, hawa: 1 },
  plankton: { n: 420, life: [5, 9], box: [6, 3, 6], up: 2.5, vel: [.1, .05, 0], rand: [.15, .1, .15], swirl: .3, size: [.02, .05], shape: 0, c: ['#bff3ff', '#8fe0ff', '#d8fff4'], alpha: .7, add: 1, hawa: 1 },
  api: { n: 170, life: [.5, 1], box: [.3, .05, .3], vel: [0, 1.9, 0], rand: [.3, .5, .3], swirl: .07, size: [.55, .9], grow: .18, shape: 7, c: ['#ffc94a', '#ff7a14', '#c4240a'], add: 1, alpha: .55, fade: [.1, .5], spin: 1.5, hawa: 1, with: [['bara', { n: 26 }], ['asap', { n: 26, up: 1.5, alpha: .4 }]], light: '#ff8a2a' },
  lilin: { n: 34, life: [.3, .5], box: [.015, 0, .015], vel: [0, .45, 0], rand: [.03, .06, .03], size: [.09, .13], grow: .2, shape: 0, c: ['#fff6c0', '#ffb640', '#ff6a1a'], add: 1, hawa: 1, light: '#ffb45a' },
  bara: { n: 60, life: [1, 2.2], box: [.4, .1, .4], vel: [.1, 1.7, 0], rand: [.5, .7, .5], swirl: .2, size: [.03, .07], shape: 0, c: ['#ffe08a', '#ff8a2a', '#c8280a'], add: 1, hawa: 1 },
  asap: { n: 50, life: [2, 3.6], box: [.25, .1, .25], vel: [.15, 1, 0], rand: [.2, .25, .2], swirl: .15, size: [.5, .9], grow: 3, shape: 7, c: ['#8f8c8a', '#6f6c6b', '#575453'], alpha: .75, fade: [.15, .5], spin: .3, soft: 1, hawa: 1 },
  uap: { n: 34, life: [1.2, 2.2], box: [.12, .02, .12], vel: [0, .55, 0], rand: [.06, .12, .06], swirl: .08, size: [.16, .28], grow: 2.6, shape: 7, c: ['#fff', '#fff', '#f2f6fa'], alpha: .5, fade: [.2, .6], soft: 1, hawa: 1 },
  percik: { n: 130, life: [.35, .9], burst: .06, vel: [0, 2.4, 0], rand: [4, 3.4, 4], ball: 1, g: [0, -9, 0], size: [.04, .1], shape: 0, c: ['#fff', '#ffd76a', '#ff7a1a'], add: 1, alpha: 1.4 },
  ledakan: { n: 130, life: [.4, .85], burst: .05, vel: [0, .6, 0], rand: [5.5, 4.5, 5.5], ball: 1, drag: 4, size: [.7, 1.3], grow: 1.5, shape: 7, c: ['#ffd26a', '#ff7a18', '#a8260a'], add: 1, alpha: .7, fade: [.02, .6], with: [['asap', { n: 70, hawa: 0, burst: .25, life: [1.4, 2.8], rand: [3, 2.2, 3], ball: 1, drag: 2.4, vel: [0, .9, 0] }], ['percik', {}], ['pecahan', {}], ['gelombang', {}], ['kilat', {}]] },
  pecahan: { n: 60, life: [.9, 1.7], burst: .03, vel: [0, 3.6, 0], rand: [5, 3.4, 5], ball: 1, g: [0, -9.8, 0], size: [.07, .18], shape: 10, c: ['#6b5a50', '#4c4038', '#8a7566'], mix: 1, spin: 9 },
  kaca: { n: 90, life: [.8, 1.5], burst: .03, vel: [0, 2, 0], rand: [3.6, 3, 3.6], ball: 1, g: [0, -9.8, 0], size: [.06, .17], shape: 10, c: ['#e6fbff', '#a9e4f5', '#fff'], mix: 1, spin: 8, alpha: .85 },
  tanah: { n: 70, life: [.5, 1.1], burst: .06, vel: [0, 1.3, 0], rand: [1.8, .9, 1.8], drag: 2, size: [.3, .55], grow: 2, shape: 7, c: ['#cdb089', '#b39268', '#9a7b54'], alpha: .7, fade: [.05, .6], soft: 1 },
  cipratan: { n: 170, life: [.5, 1], burst: .08, vel: [0, 3.6, 0], rand: [1.9, 1.7, 1.9], g: [0, -9.8, 0], size: [.05, .13], shape: 1, c: ['#e8fbff', '#9fdcff', '#5ab4ea'], alpha: .9 },
  pancuran: { n: 420, life: [.9, 1.3], box: [.06, 0, .06], vel: [0, 5.4, 0], rand: [.9, .5, .9], g: [0, -9.8, 0], size: [.05, .12], shape: 1, c: ['#f0fdff', '#a8e0ff', '#67bdf0'], alpha: .85, hawa: 1 },
  airterjun: { n: 1300, life: [1, 1.3], box: [1.4, .1, .15], up: 5, vel: [0, -1.4, .7], rand: [.2, .6, .2], g: [0, -7, 0], size: [.1, .24], shape: 0, c: ['#fff', '#d8f2ff', '#a7dcfa'], alpha: .7, hawa: 1 },
  konfeti: { n: 220, life: [2.4, 4], burst: .25, vel: [0, 6.5, 0], rand: [3.4, 2.6, 3.4], g: [0, -3.4, 0], drag: 1.1, swirl: .25, size: [.09, .16], shape: 4, c: ['#ff4d6d', '#ffd23f', '#3ec1f3'], mix: 1, spin: 6 },
  kembangapi: { n: 260, life: [1, 1.7], burst: .02, rand: [5, 5, 5], ball: 1, drag: 1.6, g: [0, -1.6, 0], size: [.1, .2], shape: 3, c: ['#fff', '#ffcf5a', '#ff4d8d'], add: 1, alpha: 1.3, spin: 1, with: [['kilat', { kuat: .25 }]] },
  sihir: { n: 190, life: [1, 2], box: [.9, .1, .9], vel: [0, 1.15, 0], rand: [.1, .3, .1], vort: 2.6, size: [.07, .17], shape: 3, c: ['#fff', '#b58cff', '#5ad1ff'], add: 1, spin: 1.5, hawa: 1, light: '#a884ff' },
  energi: { n: 260, life: [.5, 1.1], box: [1.5, 1.5, 1.5], vel: [0, 0, 0], rand: [.2, .2, .2], vort: 5, size: [.05, .13], grow: .2, shape: 0, c: ['#fff', '#6ad8ff', '#2a6bff'], add: 1, alpha: 1.3, hawa: 1, light: '#4ab4ff' },
  koin: { n: 70, life: [1.4, 2.4], burst: .7, vel: [0, 5, 0], rand: [2, 1.4, 2], g: [0, -8, 0], size: [.2, .3], shape: 9, c: ['#ffd84a', '#ffcf2e', '#f2b416'], spin: 8 },
  hati: { n: 26, life: [1.6, 2.8], box: [.5, .1, .3], vel: [0, .9, 0], rand: [.25, .25, .1], swirl: .18, size: [.14, .28], shape: 8, c: ['#ff5c8a', '#ff3d6e', '#ff8fb0'], mix: 1, hawa: 1 },
  kilau: { n: 36, life: [.5, 1.1], box: [.8, .8, .8], size: [.14, .34], shape: 3, c: ['#fff', '#fff3b8', '#fff'], add: 1, fade: [.4, .4], spin: .4, hawa: 1 },
  tidur: { n: 9, life: [2, 3], box: [.08, .05, .05], vel: [.25, .5, 0], rand: [.05, .1, .05], size: [.14, .22], grow: 1.8, shape: 1, c: ['#dfe8ff', '#dfe8ff', '#fff'], alpha: .7, hawa: 1 },
};
/** Nama dari bahasa naskah ke preset; dipakai juga untuk melengkapi adegan yang lupa diberi suasana. */
const AIR = [[/badai salju|blizzard/, 'badaisalju'], [/salju|snow|kutub|arctic|antartika/, 'salju'], [/badai pasir|sandstorm|gurun|desert/, 'pasir'], [/badai|topan|storm|taufan/, 'badaihujan'], [/hujan|gerimis|rain/, 'hujan'], [/kabut|berkabut|fog|mist|jerebu/, 'kabut'],
  [/bawah laut|dasar laut|menyelam|terumbu|underwater|samudra/, 'plankton'], [/kebakaran|gunung api|vulkan|erupsi|volcano/, 'abu'], [/musim gugur|autumn|dedaunan|daun|hutan|forest/, 'daun'], [/bunga|sakura|taman|flower|garden/, 'kelopak'], [/malam|night|kunang/, 'kunang'], [/lebah|ladang|sawah|padang|petani|kebun|field/, 'serbuk']];
/** lens berlaku untuk layar lebar; layar tegak dilebarkan supaya pelaku di kiri dan kanan tidak terpotong. */
const tall = lens => W >= H ? lens : 2 * Math.atan(Math.tan(lens * Math.PI / 360) * (H / W) ** .62) * 180 / Math.PI;
const pixels = { value: DATA.height / 2 };
function points(name, o, S) {
  const f = { ...FX[name], ...o }, n = Math.min(4000, Math.round(f.n * (f.banyak || 1))), g = new T.BufferGeometry(), r = rnd(n * 31 + name.length * 977 + (f.benih || 0)), a = new Float32Array(n * 4), b = new Float32Array(n * 3); for (let i = 0; i < a.length; i++) a[i] = r(); for (let i = 0; i < b.length; i++) b[i] = r();
  g.setAttribute('position', new T.BufferAttribute(new Float32Array(n * 3), 3)); g.setAttribute('a', new T.BufferAttribute(a, 4)); g.setAttribute('b', new T.BufferAttribute(b, 3));
  const u = (x, d = 0) => ({ value: x ?? d }), v3 = (x, d = [0, 0, 0]) => ({ value: V(x || d) }), col = o.warna ? [].concat(o.warna) : f.c, c = k => ({ value: C(col[Math.min(k, col.length - 1)]) });
  const m = new T.ShaderMaterial({ transparent: true, depthWrite: false, blending: f.add ? T.AdditiveBlending : T.NormalBlending, defines: { SHAPE: f.shape, ...(f.mix ? { MIXED: 1 } : {}) }, vertexShader: VERT, fragmentShader: FRAG, uniforms: {
    uT: u(0), uUntil: u(f.until, 1e6), uBurst: u(f.hawa ? 0 : f.burst), uDrag: u(f.drag), uSwirl: u(f.swirl), uVort: u(f.vort), uPix: pixels, uGrow: u(f.grow, 1), uSpin: u(f.spin), uWarm: u(f.hawa && !(o.from > 0) ? 1 : 0), uBall: u(f.ball), uLife: { value: new T.Vector2(...f.life) }, uSize: { value: new T.Vector2(...f.size) }, uFade: { value: new T.Vector2(...(f.fade || [.12, .3])) },
    uBox: v3(f.box), uVel: v3(f.vel), uRand: v3(f.rand), uG: v3(f.g), c0: c(0), c1: c(1), c2: c(2), uAlpha: u(f.alpha, 1), uHard: u(f.lunak ? 0 : G.bahan === 'toon' || G.bahan === 'datar' || G.bahan === 'kertas' ? (f.soft ? .6 : 1) : 0), uTilt: u(f.tilt) } });
  const x = new T.Points(g, m); x.frustumCulled = false; x.renderOrder = 5; x.position.set(0, f.up || 0, f.z || 0); S.ticks.push(t => { const now = t - (o.from || 0); x.visible = now >= 0; m.uniforms.uT.value = now; }); return x;
}

// ---- langit
const SKY = { siang: ['#4aa3ee', '#bfe5ff', '#fff4d6', 2.5, 1.5, '#fff', [5, 9, 6]], pagi: ['#7fb4e8', '#ffe0c2', '#ffe2b0', 2.3, 1.4, '#ffe9cf', [-7, 5, 5]], senja: ['#3c3a78', '#ff9d6c', '#ffd2a0', 2.5, 1.2, '#ffdcc8', [-7, 3.4, 4]], malam: ['#070b22', '#24356e', '#c4d4ff', 1.9, 1.5, '#8fa4e8', [-4, 8, 5]], mendung: ['#77838f', '#c3ccd4', '#e8eef5', 1.5, 1.6, '#dfe6ee', [3, 9, 4]], horor: ['#05070c', '#22303a', '#b9e2ee', 1.9, 1, '#5c7a8a', [-5, 7, -2]], angkasa: ['#03040d', '#131a3e', '#fff', 2.8, .5, '#8ea0ff', [6, 4, 6]], studio: ['#e9e4da', '#f7f3ea', '#fff', 2.2, 1.7, '#fff', [4, 8, 6]], dalam: ['#3a2f2a', '#6b5648', '#ffe2bd', 2, 1.25, '#ffe9d2', [3, 6, 5]], laut: ['#0b5f9c', '#04203f', '#d6f8ff', 2.4, 1.6, '#7fd8ff', [1, 10, 2]] };

const worlds = new Map();
function raise(i, build) {
  const world = new T.Scene(), eye = new T.PerspectiveCamera(tall(42), W / H, .05, 260), L = DATA.lines[i], ticks = []; let shots = null, used = new Set(), flash = 0, quake = [], sky = null, mood = '';
  const S = {
    T, world, eye, ticks, W, H, L, hud: null,
    add(x, { at, rot, scale, to = world, name } = {}) { if (at) x.position.copy(V(at)); if (rot) x.rotation.set(...rot); if (scale) Array.isArray(scale) ? x.scale.set(...scale) : x.scale.setScalar(scale); if (name) x.name = name; to.add(x); return x; },
    group: (o = {}) => S.add(new T.Group(), Array.isArray(o) ? { at: o } : o),
    mat,
    mesh(g, color, o = {}) {
      const m = new T.Mesh(g, color && color.isMaterial ? color : mat(color, o)), line = o.line === undefined ? G.garis : o.line, see = m.material.transparent; m.castShadow = !see && o.shadow !== false && !(o.glow >= 1); m.receiveShadow = !see;
      if (line && !see && !(o.glow >= 1)) { hull(g); const k = new T.Mesh(g, ink(line, o.wide || G.tebal)); k.raycast = () => {}; m.add(k); } return S.add(m, o);
    },
    box: (w, h, d, color, o = {}) => S.mesh(o.r === 0 ? new T.BoxGeometry(w, h, d) : rounded(w, h, d, o.r ?? Math.min(w, h, d) * .12), color, o),
    ball: (r, color, o = {}) => S.mesh(new T.SphereGeometry(r, o.seg || 28, Math.round((o.seg || 28) * .7)), color, o),
    cyl: (a, b, h, color, o = {}) => S.mesh(new T.CylinderGeometry(a, b, h, o.seg || 40), color, o),
    cone: (r, h, color, o = {}) => S.mesh(new T.ConeGeometry(r, h, o.seg || 40), color, o),
    cap: (r, h, color, o = {}) => S.mesh(new T.CapsuleGeometry(r, h, 6, 18), color, o),
    ring: (R, r, color, o = {}) => S.mesh(new T.TorusGeometry(R, r, 14, 48, o.arc || TAU), color, o),
    lathe: (pts, color, o = {}) => S.mesh(new T.LatheGeometry(pts.map(p => new T.Vector2(...p)), o.seg || 36), color, { side: T.DoubleSide, ...o }),
    shape(pts, depth, color, o = {}) { const s = new T.Shape(pts.map(p => new T.Vector2(...p))), e = o.bevel ?? Math.min(.04, depth * .2); const g = new T.ExtrudeGeometry(o.smooth ? new T.Shape(new T.SplineCurve([...pts, pts[0]].map(p => new T.Vector2(...p))).getPoints(pts.length * 6)) : s, { depth, bevelEnabled: e > 0, bevelSize: e, bevelThickness: e, bevelSegments: 2 }); g.translate(0, 0, -depth / 2); return S.mesh(g, color, o); },
    tube: (pts, r, color, o = {}) => S.mesh(new T.TubeGeometry(new T.CatmullRomCurve3(pts.map(p => V(p)), !!o.closed), o.seg || pts.length * 8, r, 10, !!o.closed), color, o),
    land(size, height, color, o = {}) { const g = new T.PlaneGeometry(size, size, o.seg || 64, o.seg || 64); g.rotateX(-Math.PI / 2); const p = g.attributes.position; if (height) for (let k = 0; k < p.count; k++) p.setY(k, height(p.getX(k), p.getZ(k))); g.computeVertexNormals(); return S.mesh(g, color, { line: null, shadow: false, ...o }); },
    /** Banyak benda yang sama dalam satu kali gambar. put(k, d): atur d.position, d.rotation, d.scale; boleh mengembalikan warna. */
    many(n, geometry, color, put, o = {}) {
      const g = geometry.isMesh ? geometry.geometry : geometry, m = new T.InstancedMesh(g, mat(color, o), n), d = new T.Object3D(), line = o.line === undefined ? G.garis : o.line, tint = C('#fff'); if (geometry.isMesh) geometry.removeFromParent(); m.castShadow = o.shadow !== false; m.receiveShadow = true; m.frustumCulled = false; let k2 = null;
      if (line && !o.clear) { hull(g); k2 = new T.InstancedMesh(g, ink(line, o.wide || G.tebal), n); k2.frustumCulled = false; m.add(k2); }
      m.put = f => { for (let k = 0; k < n; k++) { d.position.set(0, 0, 0); d.rotation.set(0, 0, 0); d.scale.set(1, 1, 1); const c = f(k, d); d.updateMatrix(); m.setMatrixAt(k, d.matrix); if (k2) k2.setMatrixAt(k, d.matrix); if (c) m.setColorAt(k, tint.set(c)); } m.instanceMatrix.needsUpdate = true; if (k2) k2.instanceMatrix.needsUpdate = true; if (m.instanceColor) m.instanceColor.needsUpdate = true; return m; }; m.put(put); return S.add(m, o);
    },
    /** Bidang yang digambar dengan Canvas 2D: layar, poster, peta, diagram, wajah. draw(c, w, h). */
    image(w, h, draw, o = {}) { const k = o.px || 256, x = blank(Math.round(w * k), Math.round(h * k)), c = x.getContext('2d'); draw(c, x.width, x.height); const t = new T.CanvasTexture(x); t.colorSpace = T.SRGBColorSpace; t.anisotropy = 4; const m = S.mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ map: t, transparent: true, side: T.DoubleSide, depthWrite: o.solid !== false }), { line: null, shadow: false, ...o }); m.castShadow = m.receiveShadow = false; return m; },
    /** Tulisan yang selalu menghadap kamera; h tingginya dalam satuan dunia. */
    label(s, { h = .4, fill = '#fff', line = '#1b1b25', font = 'sans-serif', board = null, ...o } = {}) {
      const x = blank(8, 8), c = x.getContext('2d'), put = '900 96px ' + font; c.font = put; x.width = Math.ceil(c.measureText(s).width) + 72; x.height = 150; const q = x.getContext('2d'); if (board) { q.fillStyle = board; q.beginPath(); q.roundRect(4, 8, x.width - 8, 134, 30); q.fill(); } q.font = put; q.textAlign = 'center'; q.textBaseline = 'middle'; q.lineJoin = 'round'; if (line && !board) { q.strokeStyle = line; q.lineWidth = 20; q.strokeText(s, x.width / 2, 78); } q.fillStyle = fill; q.fillText(s, x.width / 2, 78);
      const t = new T.CanvasTexture(x); t.colorSpace = T.SRGBColorSpace; const m = new T.Sprite(new T.SpriteMaterial({ map: t, depthTest: false, transparent: true })); m.renderOrder = 9; m.aspect = x.width / x.height; m.size = k => { m.scale.set(h * m.aspect * k, h * k, 1); m.visible = k > .01; return m; }; m.size(1); const { scale, ...rest } = o; return S.add(m, rest);
    },
    /** Cahaya dan langit. kind: lihat SKY. */
    light(kind = 'siang', o = {}) {
      if (sky) sky.forEach(x => x.removeFromParent()); const k = SKY[kind] || SKY.siang; mood = kind; const [top, low, sun, power, fill, soft, from] = [o.top || k[0], o.low || k[1], o.sun || k[2], (o.power || 1) * k[3], (o.fill || 1) * k[4], k[5], o.from || k[6]];
      const s = new T.DirectionalLight(sun, power); s.position.copy(V(from)).multiplyScalar(2); s.castShadow = true; s.shadow.mapSize.set(1024, 1024); const w = o.wide || 9; Object.assign(s.shadow.camera, { left: -w, right: w, top: w, bottom: -w, near: .5, far: 60 }); s.shadow.bias = -.0006; s.shadow.normalBias = .035; s.shadow.radius = 3; if (o.focus) { s.target.position.copy(V(o.focus)); s.position.add(s.target.position); }
      const h = new T.HemisphereLight(soft, C(low).lerp(C('#5a4a3a'), .5), fill), night = ['malam', 'horor', 'angkasa'].includes(kind) ? 1 : 0;
      const dome = new T.Mesh(new T.SphereGeometry(200, 32, 20), new T.ShaderMaterial({ side: T.BackSide, depthWrite: false, fog: false, uniforms: { top: { value: C(top) }, low: { value: C(low) }, sun: { value: C(sun) }, to: { value: V(from).normalize() }, night: { value: night }, disc: { value: ['studio', 'dalam', 'mendung', 'laut'].includes(kind) || o.disc === false ? 0 : 1 } }, vertexShader: 'varying vec3 d; void main() { d = position; gl_Position = projectionMatrix * vec4(mat3(modelViewMatrix) * position, 1.0); }',
        fragmentShader: 'uniform vec3 top, low, sun, to; uniform float night, disc; varying vec3 d; float h(vec3 p) { return fract(sin(dot(p, vec3(12.9, 78.2, 37.7))) * 43758.5); } void main() { vec3 n = normalize(d); vec3 c = mix(low, top, smoothstep(-.05, .65, n.y)); float s = dot(n, to); c += disc * sun * (smoothstep(.9965, .9975, s) * .9 + pow(max(s, 0.0), 24.0) * .28); vec3 g = floor(n * 90.0); float k = h(g); vec3 q = fract(n * 90.0) - .5; c += night * step(.985, k) * smoothstep(.32, .0, length(q)) * (.4 + .6 * h(g + 3.0)); gl_FragColor = vec4(c, 1.0);\n#include <colorspace_fragment>\n}' }));
      dome.renderOrder = -10; dome.frustumCulled = false; sky = [s, s.target, h, dome]; sky.forEach(x => world.add(x)); S.sun = s; S.ambient = h; if (o.fog !== 0) world.fog = new T.Fog(o.fogColor || low, o.near || 16, o.far || (kind === 'angkasa' ? 400 : kind === 'horor' ? 26 : 70)); return S;
    },
    /** Titik cahaya, misalnya lampu atau jendela. */
    lamp: (at, color = '#ffd9a0', power = 6, reach = 9) => S.add(new T.PointLight(color, power, reach, 1.6), { at }),
    glow(at, color = '#ffe2a0', size = 1.4, o = {}) { const x = blank(128, 128), c = x.getContext('2d'), g = c.createRadialGradient(64, 64, 2, 64, 64, 64); g.addColorStop(0, 'rgba(255,255,255,1)'); g.addColorStop(.3, 'rgba(255,255,255,.4)'); g.addColorStop(1, 'rgba(255,255,255,0)'); c.fillStyle = g; c.fillRect(0, 0, 128, 128); const m = new T.Sprite(new T.SpriteMaterial({ map: new T.CanvasTexture(x), color, blending: T.AdditiveBlending, depthWrite: false, transparent: true })); m.scale.setScalar(size); m.renderOrder = 6; return S.add(m, { at, ...o }); },
    /** Partikel dan efek siap pakai. from: detik mulai, until: berhenti menambah, size: besar seluruhnya, n/banyak, warna, to: induknya. Mengembalikan kelompok yang boleh digerakkan. */
    fx(name, o = {}) {
      const g = S.group({ at: o.at, to: o.to, rot: o.rot }); if (o.size) g.scale.setScalar(o.size); used.add(name); const from = o.from || 0, inner = { ...o }; delete inner.at; delete inner.to; delete inner.size; delete inner.rot;
      if (name === 'kilat') { ticks.push(t => { const k = t - from; if (k >= 0 && k < .5) flash = Math.max(flash, Math.exp(-k * 11) * (o.kuat ?? .8)); }); return g; }
      if (name === 'guncang') { quake.push([from, o.lama || .6, o.kuat || .12]); return g; }
      if (name === 'gelombang') { const m = S.mesh(new T.RingGeometry(.82, 1, 56), new T.MeshBasicMaterial({ color: [].concat(o.warna || '#fff')[0], transparent: true, side: T.DoubleSide, depthWrite: false }), { to: g, line: null, rot: [-Math.PI / 2, 0, 0], at: [0, .06, 0] }); m.castShadow = false; ticks.push(t => { const k = seg(t, from, from + .7); m.visible = k > 0 && k < 1; m.scale.setScalar(.2 + ease.out(k) * 5); m.material.opacity = (1 - k) * .85; }); return g; }
      if (name === 'petir') { const r = rnd(41 + i + (o.benih || 0)), pts = [[0, 0, 0]], up = o.tinggi || 9; for (let k = 1; k <= 9; k++) pts.push([pts[k - 1][0] + (r() - .5) * 1.5, up * k / 9, pts[k - 1][2] + (r() - .5) * .7]); const b = S.mesh(new T.TubeGeometry(new T.CatmullRomCurve3(pts.map(p => V(p)), false, 'catmullrom', 0), 60, .06, 6), [].concat(o.warna || '#dff0ff')[0], { glow: 1, to: g, line: null }), s = S.glow([0, .3, 0], '#bfe0ff', 5, { to: g }); ticks.push(t => { const k = t - from, on = k >= 0 && k < .42 && Math.floor(k * 24) % 3 !== 1; b.visible = s.visible = on; if (on) flash = Math.max(flash, .5 * (1 - k / .42)); }); return g; }
      if (name === 'sinar') { const m = S.mesh(new T.ConeGeometry(o.lebar || 1.6, o.tinggi || 6, 32, 1, true), new T.ShaderMaterial({ transparent: true, depthWrite: false, side: T.DoubleSide, blending: T.AdditiveBlending, uniforms: { c: { value: C([].concat(o.warna || '#fff1c4')[0]) }, k: { value: o.kuat || .4 } }, vertexShader: 'varying vec2 u; varying vec3 n, e; void main() { u = uv; vec4 v = modelViewMatrix * vec4(position, 1.0); n = normalize(normalMatrix * normal); e = normalize(-v.xyz); gl_Position = projectionMatrix * v; }', fragmentShader: 'uniform vec3 c; uniform float k; varying vec2 u; varying vec3 n, e; void main() { gl_FragColor = vec4(c, k * pow(u.y, 1.2) * pow(abs(dot(n, e)), 1.5)); }' }), { to: g, line: null }); m.castShadow = false; m.position.y = -(o.tinggi || 6) / 2; return g; }
      if (name === 'kecepatan') { const r = rnd(5), m = S.many(60, new T.BoxGeometry(.02, .02, 2.6), [].concat(o.warna || '#fff')[0], () => {}, { glow: 1, clear: .5, line: null, shadow: false, to: g }); ticks.push(t => m.put((k, d) => { const a = hash(k) * TAU, far = 1.6 + hash(k + 90) * 3.5; d.position.set(Math.cos(a) * far, Math.sin(a) * far, ((hash(k + 7) * 30 + t * 34) % 30) - 24); })); return g; }
      if (!FX[name]) { oops('sound fx', 'preset "' + name + '" tidak ada; yang ada: ' + Object.keys(FX).join(' ') + ' kilat guncang gelombang petir sinar kecepatan'); return g; }
      g.add(points(name, inner, S)); for (const [n2, x] of FX[name].with || []) if (o.sendiri !== true) { const part = FX[n2] ? points(n2, { ...x, from: o.from, until: o.until }, S) : null; if (part) g.add(part); else S.fx(n2, { ...x, from: o.from, to: g }); }
      if (FX[name].light && o.cahaya !== false) { const l = S.add(new T.PointLight([].concat(o.warna || FX[name].light)[0], 0, 9, 1.6), { at: [0, .7, 0], to: g }); ticks.push(t => { const k = t - from; l.intensity = k < 0 || k > (o.until ?? 1e6) ? 0 : 7 * (name === 'lilin' ? .35 : 1) * (.85 + .15 * noise(t * 9 + i)); }); }
      if (name === 'ledakan') quake.push([from, .7, .16]); return g;
    },
    /** Kamera tetap atau bergerak: [{t, at:[x,y,z], look:[x,y,z], lens, roll}], waktunya boleh dari at(i, 'kata'). Peralihannya halus; cut:true langsung pindah. */
    cam(all, o = {}) { shots = { all: [].concat(all).map(k => ({ t: 0, lens: 42, roll: 0, look: [0, 1, 0], ...k })).sort((a, b) => a.t - b.t), sway: o.sway ?? .03 }; },
    view(at, look = [0, 1, 0], lens = 42, roll = 0) { lens = tall(lens); eye.position.copy(V(at)); eye.up.set(Math.sin(roll), Math.cos(roll), 0); eye.lookAt(V(look)); if (eye.fov !== lens) { eye.fov = lens; eye.updateProjectionMatrix(); } },
  };
  Object.assign(S, people(S), places(S));
  maya.dice = i * 997 + 7; let tick = null; const box = { world, eye, S, bad: null, made: real() };
  try { tick = build(S, L); if (!S.sun) S.light('siang'); dress(S, L, used, mood, i); } catch (e) { box.bad = e; }
  box.draw = (t, p) => {
    flash = 0; if (box.bad) throw box.bad; for (const f of ticks) f(t); if (shots) follow(shots, t, S); if (typeof tick === 'function') tick(t, p, L);
    const keep = eye.position.clone(); for (const [from, long, hard] of quake) { const k = t - from; if (k >= 0 && k < long) { const a = hard * (1 - k / long) ** 2; eye.position.x += noise(k * 31 + 3) * a; eye.position.y += noise(k * 37 + 11) * a; } }
    gl.render(world, eye); eye.position.copy(keep); return flash;
  };
  return box;
}
function follow({ all, sway }, t, S) {
  let k = all.length - 1; while (k > 0 && all[k].t > t) k--; const a = all[k], b = all[k + 1], f = b && !b.cut ? ease.io((t - a.t) / Math.max(.05, b.t - a.t)) : 0, mix = (x, y) => x.map((v, n) => lerp(v, y[n], f)), at = b ? mix(a.at, b.at) : a.at, look = b ? mix(a.look, b.look) : a.look;
  S.view([at[0] + noise(t * .6) * sway, at[1] + noise(t * .5 + 9) * sway, at[2]], look, b ? lerp(a.lens, b.lens, f) : a.lens, b ? lerp(a.roll, b.roll, f) : a.roll);
}
/** Adegan tanpa partikel sama sekali terasa mati, jadi udaranya diisi menurut kalimatnya. */
function dress(S, L, used, mood, i) {
  if (S.polos || used.size) return; const says = L.text.toLowerCase(), hit = mood === 'angkasa' ? 'bintang' : mood === 'laut' ? 'plankton' : mood === 'dalam' || mood === 'studio' ? 'debu' : (AIR.find(([k]) => k.test(says)) || [])[1];
  S.fx(hit || 'debu'); const party = ['pesta', 'ulang', 'menang', 'juara', 'merayakan', 'party'].find(w => L.words.some(x => x.text.toLowerCase().startsWith(w))); if (party) S.fx('konfeti', { from: L.words.find(x => x.text.toLowerCase().startsWith(party)).start, at: [0, .2, 0] });
}

// ---- tokoh siap pakai
function people(S) { return {
  /** Orang 1,7 satuan, kakinya di y 0, menghadap +z. Gerakkan dengan o.pose(nama, t, {mouth, mood, look, speed}). */
  person({ skin = '#e0a87c', shirt = '#3d7fd9', pants = '#37405c', shoe = '#2a2530', hair = '#2b1d16', cut = 'pendek', tall = 1, wide = 1, child = false, beard = false, glasses = false, skirt = false, hat = null, sleeve = true, ...o } = {}) {
    const g = S.group(o), b = S.group({ to: g }), s = (child ? .68 : 1) * tall, hx = child ? 1.32 : 1; b.scale.set(s * wide, s, s * wide); const part = (m, at) => { m.position.set(...at); return m; };
    const hip = S.group({ to: b, at: [0, .86, 0] }), chest = S.group({ to: hip, at: [0, .06, 0] }); part(S.cap(.165, .3, shirt, { to: chest }), [0, .25, 0]); part(S.cap(.155, .06, pants, { to: hip }), [0, 0, 0]); if (skirt) part(S.cone(.34, .5, shirt, { to: hip }), [0, -.12, 0]);
    part(S.cyl(.055, .065, .12, skin, { to: chest, line: null }), [0, .56, 0]);
    const head = S.group({ to: chest, at: [0, .6, 0] }); head.scale.setScalar(hx); part(S.ball(.19, skin, { to: head, scale: [1, 1.1, 1] }), [0, .19, 0]); for (const d of [-1, 1]) part(S.ball(.04, skin, { to: head, line: null }), [d * .185, .18, 0]); part(S.ball(.026, skin, { to: head, line: null }), [0, .165, .192]);
    const eyes = [], brows = []; for (const d of [-1, 1]) { const w = part(S.ball(.041, '#fff', { to: head, kind: 'datar', line: null, scale: [1, 1.2, .5] }), [d * .072, .215, .163]); const q = part(S.ball(.022, '#1c1418', { to: w, kind: 'datar', line: null }), [0, 0, .036]); w.pupil = q; eyes.push(w); const k = part(S.box(.075, .016, .02, hair, { to: head, line: null }), [d * .074, .288, .17]); k.d = d; brows.push(k); }
    const mouth = part(S.ball(.046, '#7a2630', { to: head, kind: 'datar', line: null, scale: [1, .3, .4] }), [0, .1, .168]);
    if (cut !== 'botak') { const top = part(S.ball(.205, hair, { to: head, scale: [1.02, 1.02, 1.02] }), [0, .235, -.035]); top.scale.y = .92; if (cut === 'panjang') part(S.cap(.15, .28, hair, { to: head, scale: [1.15, 1, .55] }), [0, .05, -.125]); if (cut === 'kuncir') part(S.cap(.06, .22, hair, { to: head, rot: [.5, 0, 0] }), [0, .14, -.26]); if (cut === 'keriting') for (let k = 0; k < 9; k++) part(S.ball(.085, hair, { to: head, line: null }), [Math.cos(k * .7) * .17, .3 + .05 * Math.sin(k * 2), Math.sin(k * .7) * .17 - .04]); if (cut === 'kerudung') { part(S.ball(.232, hair, { to: head, scale: [1, 1.08, 1] }), [0, .19, -.05]); part(S.cone(.27, .34, hair, { to: head }), [0, -.02, -.02]); } }
    if (beard) part(S.ball(.13, hair, { to: head, scale: [1.05, .9, .7] }), [0, .05, .09]); if (glasses) for (const d of [-1, 1]) part(S.ring(.058, .009, '#222', { to: head, line: null }), [d * .074, .215, .2]); if (hat) { part(S.cyl(.17, .2, .15, hat, { to: head }), [0, .4, -.02]); part(S.cyl(.31, .31, .025, hat, { to: head }), [0, .335, -.02]); }
    const arm = d => { const a = S.group({ to: chest, at: [d * .215, .46, 0] }); part(S.cap(.056, .2, sleeve ? shirt : skin, { to: a }), [0, -.13, 0]); const e = S.group({ to: a, at: [0, -.28, 0] }); part(S.cap(sleeve === 'panjang' ? .052 : .047, .18, sleeve === 'panjang' ? shirt : skin, { to: e }), [0, -.11, 0]); const h = part(S.ball(.062, skin, { to: e }), [0, -.26, 0]); return { a, e, h }; };
    const leg = d => { const a = S.group({ to: hip, at: [d * .095, -.03, 0] }); part(S.cap(.078, .27, pants, { to: a }), [0, -.2, 0]); const e = S.group({ to: a, at: [0, -.41, 0] }); part(S.cap(.064, .24, pants, { to: e }), [0, -.17, 0]); part(S.cap(.062, .11, shoe, { to: e, rot: [Math.PI / 2, 0, 0] }), [0, -.36, .05]); return { a, e }; };
    const A = [arm(-1), arm(1)], B = [leg(-1), leg(1)]; Object.assign(g, { head, chest, hip, hands: A.map(x => x.h) });
    g.pose = (name = 'diam', t = 0, { mouth: talk = 0, mood = '', look = 0, nod = 0, speed = 1 } = {}) => {
      const q = t * speed, w = Math.sin(q * 7.5), breath = Math.sin(t * 2.1) * .012; let y = .86, lean = 0, turn = 0, tip = 0, a = [[.06, 0, -.14, -.22], [.06, 0, .14, -.22]], l = [[0, 0, 0], [0, 0, 0]];
      const P = {
        jalan() { a = [[w * .62, 0, -.1, -.35], [-w * .62, 0, .1, -.35]]; l = [[-w * .58, 0, Math.max(0, Math.cos(q * 7.5)) * .8], [w * .58, 0, Math.max(0, -Math.cos(q * 7.5)) * .8]]; y += Math.abs(w) * -.025 + .01; lean = .05; turn = w * .08; },
        lari() { const r = Math.sin(q * 12), c = Math.cos(q * 12); a = [[r * 1.1, 0, -.12, -1.5], [-r * 1.1, 0, .12, -1.5]]; l = [[-r * 1.05, 0, Math.max(0, c) * 1.6 + .15], [r * 1.05, 0, Math.max(0, -c) * 1.6 + .15]]; y += Math.abs(c) * .07; lean = .26; turn = r * .14; },
        duduk() { y = .47; l = [[-1.5, -.08, 1.5], [-1.5, .08, 1.5]]; a = [[-.55, 0, -.06, -.7], [-.55, 0, .06, -.7]]; }, sila() { y = .15; l = [[-1.35, -.75, 2.1], [-1.35, .75, 2.1]]; a = [[-.45, 0, -.25, -.8], [-.45, 0, .25, -.8]]; },
        lambai() { a[1] = [-.2, 0, 2.5 + Math.sin(t * 9) * .22, -.35]; }, tunjuk() { a[1] = [-1.5, 0, .12, -.06]; lean = .05; }, angkat() { const k = Math.sin(t * 8) * .1; a = [[-.1, 0, -2.6 + k, -.3], [-.1, 0, 2.6 - k, -.3]]; }, bawa() { a = [[-1.05, .25, -.05, -.75], [-1.05, -.25, .05, -.75]]; },
        senang() { const j = Math.abs(Math.sin(q * 6)); y += j * .2; a = [[-.2, 0, -2.5, -.4], [-.2, 0, 2.5, -.4]]; l = [[-.1, -.1, .5 * (1 - j)], [-.1, .1, .5 * (1 - j)]]; }, takut() { const k = Math.sin(t * 38) * .02; a = [[-1.5, .5, -.1, -1.7], [-1.5, -.5, .1, -1.7]]; l = [[-.35, 0, .6], [-.25, 0, .5]]; y = .79; lean = -.12; turn = k; tip = .1; }, sedih() { lean = .2; tip = .5; a = [[.1, 0, -.05, -.1], [.1, 0, .05, -.1]]; },
        pikir() { a[1] = [-1.05, -.5, .1, -2.1]; a[0] = [-.55, .55, -.05, -1.5]; tip = -.08; }, kerja() { const k = Math.sin(t * 17) * .07; a = [[-.85 + k, .12, -.05, -1], [-.85 - k, -.12, .05, -1]]; tip = .22; }, dorong() { a = [[-1.45, 0, -.06, -.25], [-1.45, 0, .06, -.25]]; lean = .42; l = [[-w * .5 - .2, 0, .5], [w * .5 - .2, 0, .5]]; }, tarik() { a = [[-1.3, 0, -.04, -.5], [-1.3, 0, .04, -.5]]; lean = -.35; l = [[-.45, 0, .35], [.2, 0, .3]]; },
        gali() { const k = Math.sin(q * 4); a = [[-.9 - k * .6, .25, 0, -.5], [-.9 - k * .6, -.25, 0, -.5]]; lean = .35 + k * .22; l = [[-.35, 0, .4], [.2, 0, .2]]; }, tidur() { y = .16; b.rotation.x = -Math.PI / 2; a = [[0, 0, -.2, -.1], [0, 0, .2, -.1]]; }, jatuh() { const k = ease.in(seg(t, 0, .6)); b.rotation.x = -k * 1.5; y = lerp(.86, .2, k); a = [[-.4, 0, -1.6 * k, -.2], [-.4, 0, 1.6 * k, -.2]]; }, terbang() { b.rotation.x = 1.25; a = [[-2.9, 0, -.1, 0], [-2.9, 0, .1, 0]]; y += Math.sin(t * 2.4) * .06; }, renang() { b.rotation.x = 1.35; a = [[-2.4 + w * .9, 0, -.2, -.2], [-2.4 - w * .9, 0, .2, -.2]]; l = [[w * .35, 0, .15], [-w * .35, 0, .15]]; }, bungkuk() { lean = .9; tip = .2; a = [[-.7, 0, 0, -.2], [-.7, 0, 0, -.2]]; l = [[.1, 0, .1], [.1, 0, .1]]; },
      };
      b.rotation.x = 0; if (name !== 'diam') { if (P[name]) P[name](); else oops('sound pose', '"' + name + '" tidak ada; yang ada: diam ' + Object.keys(P).join(' ')); }
      hip.position.y = y; hip.rotation.set(0, 0, 0); chest.rotation.set(lean + breath, turn, 0); head.rotation.set(tip - lean * .6 + nod, look, Math.sin(t * .9) * .025);
      A.forEach((x, k) => { x.a.rotation.set(a[k][0], a[k][1], a[k][2]); x.e.rotation.x = a[k][3]; }); B.forEach((x, k) => { x.a.rotation.set(l[k][0], l[k][1], 0); x.e.rotation.x = l[k][2]; });
      const scared = mood === 'takut' || mood === 'kaget' || name === 'takut', blink = noise(Math.floor(t * 9) * .37 + 2) > .8 && !scared ? .12 : 1; eyes.forEach(x => { x.scale.set(scared ? 1.25 : 1, (scared ? 1.6 : 1.2) * blink, .5); x.pupil.position.x = clamp(look, -1, 1) * .012; });
      brows.forEach(x => { x.position.y = .288 + (scared ? .03 : mood === 'marah' ? -.016 : 0); x.rotation.z = x.d * (mood === 'marah' ? .5 : mood === 'sedih' || scared || name === 'sedih' ? -.42 : 0); }); const happy = mood === 'senang' || name === 'senang'; mouth.scale.set(scared ? .7 : happy ? 1.3 : 1, .16 + talk * .95 + (scared ? .7 : happy ? .35 : 0), .4); return g;
    }; g.pose('diam', 0); return g;
  },
  /** Hewan berkaki empat: kucing, anjing, sapi, kuda, singa, gajah, tikus, kambing; kakinya di y 0, menghadap +x. o.pose('jalan'|'lari'|'diam'|'makan'|'tidur', t). */
  animal(kind = 'kucing', { color, ...o } = {}) {
    const D = { kucing: [.5, .3, .13, '#d98d3f', 'runcing', .5], anjing: [.62, .42, .16, '#a8713f', 'turun', .35], sapi: [1.5, .95, .42, '#f2ede4', 'turun', .7], kuda: [1.5, 1.2, .34, '#7b4a2b', 'runcing', .7], singa: [1.25, .8, .3, '#d9a548', 'bulat', .7], gajah: [2, 1.3, .7, '#8d939e', 'lebar', .5], tikus: [.2, .09, .07, '#8d8790', 'bulat', .28], kambing: [.75, .55, .2, '#efe9dc', 'turun', .16] }[kind] || [.6, .4, .16, '#a8713f', 'turun', .35], [long, leg, r, tone, ear, tail] = D, c = color || tone, dark = '#' + C(c).multiplyScalar(.62).getHexString(), g = S.group(o), b = S.group({ to: g });
    const put = (m, at) => { m.position.set(...at); return m; }; put(S.cap(r, long - r * 1.3, c, { to: b, rot: [0, 0, Math.PI / 2] }), [0, leg + r * .8, 0]); const head = S.group({ to: b, at: [long * .5 + r * .5, leg + r * (kind === 'kuda' ? 3 : kind === 'gajah' ? 1.5 : 1.9), 0] }); if (kind === 'kuda') put(S.cap(r * .5, r * 2, c, { to: b, rot: [0, 0, -.6] }), [long * .42, leg + r * 2.1, 0]);
    put(S.ball(r * .85, c, { to: head, scale: [1.12, 1, .95] }), [0, 0, 0]); put(S.ball(r * .48, kind === 'singa' || kind === 'anjing' ? '#f2dcb4' : c, { to: head, scale: [kind === 'kuda' || kind === 'sapi' ? 1.7 : 1.1, .85, .95], line: null }), [r * .72, -r * .22, 0]); put(S.ball(r * .15, '#20181a', { to: head, line: null }), [r * (kind === 'kuda' || kind === 'sapi' ? 1.5 : 1.22), -r * .1, 0]);
    for (const d of [-1, 1]) { put(S.ball(r * .13, '#1b1518', { to: head, kind: 'datar', line: null }), [r * .68, r * .25, d * r * .44]); if (ear === 'runcing') put(S.cone(r * .28, r * .62, c, { to: head }), [-r * .05, r * .95, d * r * .45]); else if (ear === 'lebar') put(S.ball(r * .8, c, { to: head, scale: [.16, 1.05, .95] }), [-r * .25, r * .1, d * r * 1.15]); else put(S.ball(r * .28, dark, { to: head, scale: ear === 'turun' ? [.6, 1.3, .4] : [1, 1, .5] }), [-r * .15, r * (ear === 'turun' ? .45 : .8), d * r * .72]); }
    if (kind === 'singa') put(S.ball(r * 1.25, '#8a4b1f', { to: head, scale: [.55, 1, 1] }), [-r * .42, 0, 0]); const nose = kind === 'gajah' ? S.tube([[0, 0, 0], [r * .5, -r * .7, 0], [r * .5, -r * 1.7, 0], [r * .9, -r * 2.1, 0]], r * .2, c, { to: head, at: [r * .8, -r * .1, 0] }) : null; if (kind === 'sapi' || kind === 'kambing') for (const d of [-1, 1]) put(S.cone(r * .12, r * .6, '#e8dcc0', { to: head, rot: [d * .5, 0, 0] }), [-r * .1, r * .95, d * r * .35]);
    const wag = S.group({ to: b, at: [-long * .5, leg + r * 1.3, 0] }); put(S.cap(r * .14, tail * long * .6, dark, { to: wag, rot: [0, 0, .9] }), [-tail * long * .26, tail * long * (kind === 'sapi' || kind === 'kuda' ? -.2 : .2), 0]); if (kind === 'sapi' || kind === 'kuda') wag.children[0].rotation.z = -.5;
    const legs = [[1, -1], [1, 1], [-1, -1], [-1, 1]].map(([x, z]) => { const a = S.group({ to: b, at: [x * long * .34, leg + r * .4, z * r * .5] }); put(S.cap(Math.max(r * .22, leg * .09), leg * .82, c, { to: a }), [0, -leg * .5, 0]); return a; });
    g.pose = (name = 'diam', t = 0, { speed = 1 } = {}) => { const f = name === 'lari' ? 13 : name === 'jalan' ? 7 : 0, w = name === 'lari' ? .85 : .45, q = t * speed * f; legs.forEach((a, k) => { a.rotation.z = f ? Math.sin(q + (name === 'lari' ? (k < 2 ? 0 : 2.4) : (k === 0 || k === 3 ? 0 : Math.PI))) * w : 0; }); b.position.y = name === 'tidur' ? -leg * .8 : f ? Math.abs(Math.sin(q)) * leg * .08 : 0; b.rotation.z = name === 'lari' ? Math.sin(q) * .08 : 0; head.rotation.z = name === 'makan' ? -.9 + Math.sin(t * 6) * .08 : Math.sin(t * 1.6) * .05; head.rotation.y = f ? 0 : Math.sin(t * .8) * .25; wag.rotation.y = Math.sin(t * (kind === 'anjing' ? 11 : 3)) * .5; if (nose) nose.rotation.z = Math.sin(t * 1.3) * .16; return g; }; g.head = head; g.pose('diam', 0); return g;
  },
}; }

// ---- tempat siap pakai: tanah, langit, pelengkap, dan udaranya
function places(S) {
  const r = rnd(91), spread = (n, near, far, put) => { for (let k = 0; k < n; k++) { const a = r() * TAU, d = lerp(near, far, Math.sqrt(r())); put(Math.cos(a) * d, Math.sin(a) * d * .9 - 3, r()); } };
  const clear = (x, z, w = 2.6) => Math.abs(x) < w && z > -3.5;
  const own = {
    /** Pohon: 'bulat', 'cemara', 'kelapa', 'gundul'. */
    tree(kind = 'bulat', { leaf, bark = '#7a5234', tall = 1, ...o } = {}) { const g = S.group(o), c = leaf || { bulat: '#4fa34a', cemara: '#2f7a55', kelapa: '#4b9a3f' }[kind] || '#4fa34a'; g.scale.multiplyScalar(tall); if (kind === 'kelapa') { S.tube([[0, 0, 0], [.1, 1.2, 0], [.35, 2.4, 0], [.75, 3.4, 0]], .1, bark, { to: g }); for (let k = 0; k < 8; k++) { const a = k / 8 * TAU; S.tube([[0, 0, 0], [Math.cos(a) * .8, .3, Math.sin(a) * .8], [Math.cos(a) * 1.5, -.35, Math.sin(a) * 1.5]], .07, c, { to: g, at: [.75, 3.4, 0], scale: [1, 1, 1] }); } } else if (kind === 'cemara') { S.cyl(.09, .13, .7, bark, { to: g, at: [0, .35, 0] }); [[.85, 1.1, 1], [.66, 1, 1.65], [.44, .9, 2.25]].forEach(([a, h, y]) => S.cone(a, h, c, { to: g, at: [0, y, 0], seg: 14 })); } else { S.cyl(.09, .15, 1.2, bark, { to: g, at: [0, .6, 0] }); if (kind === 'gundul') for (let k = 0; k < 5; k++) S.cyl(.02, .06, .9, bark, { to: g, at: [Math.cos(k * 1.3) * .28, 1.35 + k * .08, Math.sin(k * 1.3) * .28], rot: [Math.sin(k * 1.3) * .8, 0, -Math.cos(k * 1.3) * .8] }); else [[0, 1.75, 0, .72], [.48, 1.5, .1, .5], [-.45, 1.5, -.05, .52], [.05, 1.5, .42, .48]].forEach(([x, y, z, q]) => S.ball(q, c, { to: g, at: [x, y, z], seg: 18 })); } return g; },
    rock(size = .5, color = '#8d8a86', o = {}) { const g = new T.IcosahedronGeometry(size, 1), p = g.attributes.position, q = rnd(Math.round(size * 1e3) + 5), all = new Map(); for (let k = 0; k < p.count; k++) { const id = [p.getX(k), p.getY(k), p.getZ(k)].map(v => v.toFixed(3)).join(); if (!all.has(id)) all.set(id, .75 + q() * .4); const m = all.get(id); p.setXYZ(k, p.getX(k) * m, p.getY(k) * m * .8, p.getZ(k) * m); } g.computeVertexNormals(); return S.mesh(g, color, { flat: true, ...o }); },
    cloud(at, size = 1, color = '#fff', o = {}) { const g = S.group({ at, ...o }); [[0, 0, 0, 1], [1, -.15, .1, .72], [-1, -.12, 0, .75], [.45, .35, -.1, .7], [-.5, .3, .1, .62]].forEach(([x, y, z, q]) => S.ball(q * size, color, { to: g, at: [x * size, y * size, z * size], line: null, shadow: false, seg: 16 })); return g; },
    house({ wall = '#f2dfc0', roof = '#c4573c', door = '#7a4a2b', light = false, ...o } = {}) { const g = S.group(o); S.box(2.4, 1.7, 2, wall, { to: g, at: [0, .85, 0] }); S.shape([[-1.5, 0], [1.5, 0], [0, 1.15]], 2.3, roof, { to: g, at: [0, 1.68, 0] }); S.box(.5, 1, .08, door, { to: g, at: [0, .5, 1.01] }); for (const d of [-1, 1]) S.box(.48, .48, .06, light ? '#ffd774' : '#9fd6ef', { to: g, at: [d * .78, 1, 1.01], glow: light ? 1 : 0 }); S.box(.28, .7, .28, '#a8553f', { to: g, at: [.75, 2.5, -.3] }); return g; },
    tower(w = 1.6, h = 6, color = '#7d8aa5', { light = .5, ...o } = {}) { const g = S.group(o); S.box(w, h, w, color, { to: g, at: [0, h / 2, 0], r: .03 }); const q = rnd(Math.round(h * 100 + w * 10)), rows = Math.max(2, Math.floor(h / .62)), all = []; for (let y = 0; y < rows; y++) for (let x = 0; x < 3; x++) for (const f of [0, 1]) all.push([x, y, f, q() < light]); S.many(all.length, new T.BoxGeometry(w * .18, .26, .03), '#fff', (k, d) => { const [x, y, f, on] = all[k], a = (x - 1) * w * .29; d.position.set(f ? w / 2 + .005 : a, .5 + y * .6, f ? a : w / 2 + .005); d.rotation.y = f ? Math.PI / 2 : 0; return on ? '#ffe08a' : '#33405c'; }, { to: g, kind: 'datar', line: null, shadow: false }); return g; },
    /** Permukaan air yang bergelombang. */
    water(size = 60, color = '#2f8fc4', o = {}) { const m = S.land(size, null, color, { seg: 56, kind: 'kilap', rough: .12, clear: .9, ...o }), p = m.geometry.attributes.position, n = m.geometry.attributes.normal, big = o.wave ?? .09; m.material.envMapIntensity = .28; S.ticks.push(t => { for (let k = 0; k < p.count; k++) { const x = p.getX(k), z = p.getZ(k), a = x * .9 + t * 1.5, b = z * 1.1 - t * 1.1 + x * .3; p.setY(k, (Math.sin(a) + Math.sin(b)) * big); const dx = (Math.cos(a) * .9 + Math.cos(b) * .3) * big, dz = Math.cos(b) * 1.1 * big, l = Math.hypot(dx, 1, dz); n.setXYZ(k, -dx / l, 1 / l, -dz / l); } p.needsUpdate = n.needsUpdate = true; }); return m; },
    /** Planet atau bulan; draw(c, w, h) menggambar petanya sekali. */
    planet(R = 1, draw, o = {}) { const x = blank(1024, 512), c = x.getContext('2d'); draw(c, 1024, 512); const t = new T.CanvasTexture(x); t.colorSpace = T.SRGBColorSpace; t.wrapS = T.RepeatWrapping; const m = S.mesh(new T.SphereGeometry(R, 56, 36), '#fff', { map: t, ...o }); m.receiveShadow = false; if (o.air) { const a = S.mesh(new T.SphereGeometry(R * 1.09, 40, 28), new T.ShaderMaterial({ transparent: true, depthWrite: false, side: T.BackSide, blending: T.AdditiveBlending, uniforms: { c: { value: C(o.air) } }, vertexShader: 'varying vec3 n, e; void main() { vec4 v = modelViewMatrix * vec4(position, 1.0); n = normalize(normalMatrix * normal); e = normalize(-v.xyz); gl_Position = projectionMatrix * v; }', fragmentShader: 'uniform vec3 c; varying vec3 n, e; void main() { gl_FragColor = vec4(c, pow(clamp(-dot(n, e) * 2.4, 0.0, 1.0), 2.0) * .8); }' }), { to: m, line: null }); a.castShadow = false; } return m; },
    /** Kamar dengan dinding belakang, samping, dan lantai; w lebar, h tinggi, d dalam. */
    room({ w = 7, h = 3.6, d = 6, wall = '#d9b98f', floor = '#9a6a43', window: glass = true, ...o } = {}) { const g = S.group(o); S.box(w, .1, d, floor, { to: g, at: [0, -.05, 0], r: 0, line: null }); S.box(w, h, .1, wall, { to: g, at: [0, h / 2, -d / 2], r: 0, line: null }); for (const k of [-1, 1]) S.box(.1, h, d, wall, { to: g, at: [k * w / 2, h / 2, 0], r: 0, line: null }); S.box(w, .18, .06, '#f4ead8', { to: g, at: [0, .09, -d / 2 + .07], line: null }); if (glass) { S.box(1.5, 1.3, .08, '#f4ead8', { to: g, at: [w * .22, h * .58, -d / 2 + .06] }); S.box(1.3, 1.1, .1, '#a8ddff', { to: g, at: [w * .22, h * .58, -d / 2 + .07], glow: 1 }); S.fx('sinar', { to: g, at: [w * .22, h * .75, -d / 2 + .6], rot: [-.7, 0, 0], tinggi: 4.5, lebar: 1.3, kuat: .22 }); } return g; },
  };
  const hills = (color, far = 26, tall = 5) => { for (let k = 0; k < 7; k++) S.ball(tall * (.8 + r() * .7), color, { at: [(k - 3) * 9 + r() * 4, -tall * .5, -far - r() * 7], line: null, shadow: false, seg: 20, scale: [1.5, .8 + r() * .5, 1] }); }, clouds = (n = 6, color = '#fff') => { for (let k = 0; k < n; k++) { const g = own.cloud([(k - n / 2) * 7 + r() * 4, 8 + r() * 5, -20 - r() * 8], 1 + r() * .9, color), x = g.position.x; S.ticks.push(t => { g.position.x = x + t * .18; }); } };
  const grass = (color, n = 420) => { const g = new T.ConeGeometry(.035, .34, 4); g.translate(0, .17, 0); const q = rnd(17), all = Array.from({ length: n }, () => [(q() - .5) * 20, (q() - .5) * 15 - 1.5, q()]); S.many(n, g, color, (k, d) => { d.position.set(all[k][0], 0, all[k][1]); d.rotation.set((all[k][2] - .5) * .5, all[k][2] * 6, 0); d.scale.setScalar(.6 + all[k][2] * .8); }, { line: null, shadow: false }); };
  const P = {
    studio(o) { S.light(o.light || 'studio', o); S.land(60, null, o.ground || '#e9dfcb'); }, padang(o) { S.light(o.light || 'siang', o); S.land(90, (x, z) => noise(x * .18 + 3) * .0 - Math.max(0, Math.hypot(x, z) - 16) * .02, o.ground || '#7fbf5a'); grass('#5fa743'); hills('#6bb15a'); clouds(); spread(9, 9, 20, (x, z, k) => own.tree('bulat', { at: [x, 0, -Math.abs(z) - 5], tall: .9 + k * .6 })); },
    hutan(o) { S.light(o.light || 'siang', { far: 34, ...o }); S.land(70, null, o.ground || '#5d8a45'); grass('#46793a'); spread(20, 4, 15, (x, z, k) => { if (!clear(x, z)) own.tree(k > .45 ? 'cemara' : 'bulat', { at: [x, 0, z], tall: 1.1 + k * .8 }); }); spread(7, 3, 9, (x, z, k) => { if (!clear(x, z, 1.8)) own.rock(.25 + k * .3, '#7e8479', { at: [x, .1, z] }); }); },
    kota(o) { const night = (o.light || '') === 'malam' || o.light === 'horor'; S.light(o.light || 'siang', o); S.land(90, null, o.ground || '#5b6170'); S.box(90, .02, 3.4, '#3c414e', { at: [0, .01, 1.4], r: 0, line: null, shadow: false }); S.many(18, new T.BoxGeometry(1.3, .02, .12), '#f4f1e4', (k, d) => d.position.set((k - 9) * 2.6, .03, 1.4), { kind: 'datar', line: null, shadow: false }); const tone = ['#8c9bb8', '#b58f7d', '#7a93a0', '#a3a0b8', '#c0a582']; for (let k = 0; k < 11; k++) own.tower(1.7 + r() * .9, 4 + r() * 8, tone[k % 5], { at: [(k - 5) * 2.9 + r(), 0, -5.5 - r() * 6], light: night ? .6 : .12 }); if (!night) clouds(5); },
    desa(o) { const night = o.light === 'malam' || o.light === 'horor'; S.light(o.light || 'siang', o); S.land(80, null, o.ground || '#86b560'); grass('#68a04a', 260); hills('#6ca860'); [[-5, -5], [-1.4, -7.5], [3.4, -6.5], [6.6, -4.5]].forEach(([x, z], k) => own.house({ at: [x, 0, z], wall: ['#f2dfc0', '#e8c9b0', '#dfe6e0', '#f4e3a8'][k], roof: ['#c4573c', '#8a5a3a', '#b0473a', '#5f6f8a'][k], light: night })); spread(7, 7, 14, (x, z, k) => own.tree('bulat', { at: [x, 0, -Math.abs(z) - 6], tall: 1 + k * .5 })); if (!night) clouds(4); },
    pantai(o) { S.light(o.light || 'siang', o); S.land(60, (x, z) => z < -3 ? (z + 3) * .22 : 0, o.ground || '#f0d9a2'); own.water(120, '#2b9fd0', { at: [0, -.35, -40] }); [[-4.4, -1.5], [4.8, -2.4], [6.4, .4]].forEach(([x, z], k) => own.tree('kelapa', { at: [x, 0, z], tall: 1 + k * .15, rot: [0, k * 2, 0] })); clouds(5); },
    laut(o) { S.light(o.light || 'siang', o); own.water(140, o.ground || '#2579b5', { wave: .16 }); clouds(6, o.light === 'malam' ? '#3d4a78' : '#fff'); },
    bawahlaut(o) { S.light('laut', { near: 4, far: 30, ...o }); S.land(60, (x, z) => noise(x * .5) * .25 + noise(z * .4 + 5) * .25, o.ground || '#c9b27a'); const c = ['#ff7a6b', '#ffb15a', '#c76be0', '#ff5d8f']; spread(18, 2.4, 9, (x, z, k) => { if (!clear(x, z, 1.6)) { const g = S.group({ at: [x, 0, z] }), w = k * 9; for (let n = 0; n < 4; n++) S.cap(.07 + k * .05, .5 + n * .2, c[Math.floor(w + n) % 4], { to: g, at: [(n - 1.5) * .18, .3 + n * .1, 0], rot: [0, 0, (n - 1.5) * .25] }); S.ticks.push(t => { g.rotation.z = Math.sin(t * .9 + w) * .05; }); } }); S.fx('gelembung', { at: [2, 0, -2] }); S.fx('plankton'); S.fx('sinar', { at: [-1.5, 9, -4], rot: [0, 0, .25], tinggi: 11, lebar: 2.6, kuat: .3, warna: '#bff4ff' }); },
    gurun(o) { S.light(o.light || 'siang', { low: '#ffe3b0', ...o }); S.land(110, (x, z) => (Math.sin(x * .16 + z * .05) + Math.sin(z * .2)) * .55 * seg(Math.hypot(x, z), 4, 14), o.ground || '#e6bb74', { seg: 90 }); for (const [x, z] of [[-4.6, -4], [5, -6]]) { const g = S.group({ at: [x, 0, z] }); S.cap(.2, 1.5, '#4f9457', { to: g, at: [0, .9, 0] }); S.tube([[0, .9, 0], [.55, .95, 0], [.6, 1.5, 0]], .12, '#4f9457', { to: g }); } },
    salju(o) { S.light(o.light || 'mendung', { top: '#8fb6d8', low: '#e8f2fa', ...o }); S.land(80, (x, z) => noise(x * .2) * .18 + noise(z * .22 + 4) * .18, o.ground || '#f4f9ff'); hills('#dfeaf5', 28, 7); spread(13, 5, 15, (x, z, k) => { if (!clear(x, z, 3)) own.tree('cemara', { at: [x, 0, z], leaf: '#dfeef2', tall: 1 + k * .7 }); }); S.fx('salju'); },
    gunung(o) { S.light(o.light || 'pagi', o); S.land(80, null, o.ground || '#8aa06a'); for (let k = 0; k < 6; k++) { const h = 8 + r() * 8, x = (k - 2.5) * 9, z = -24 - r() * 8; S.cone(h * .8, h, '#7a86a0', { at: [x, h / 2 - .3, z], seg: 7, flat: true, line: null, shadow: false }); S.cone(h * .27, h * .34, '#fff', { at: [x, h * .84 - .3, z], seg: 7, flat: true, line: null, shadow: false }); } clouds(5); spread(10, 6, 15, (x, z, k) => own.tree('cemara', { at: [x, 0, -Math.abs(z) - 3], tall: 1 + k * .6 })); },
    gua(o) { S.light(o.light || 'horor', { near: 5, far: 20, ...o }); S.land(40, (x, z) => noise(x) * .12 + noise(z + 3) * .12, o.ground || '#5a5350'); spread(34, 4.6, 8, (x, z, k) => { if (!clear(x, z, 3.2)) own.rock(1 + k * 1.3, '#4c4644', { at: [x, k * 2.6, z] }); }); for (let k = 0; k < 9; k++) S.cone(.2 + r() * .2, 1 + r(), '#4c4644', { at: [(k - 4) * 1.1, 4.9, -3 - r() * 2], rot: [Math.PI, 0, 0], seg: 7 }); S.fx('debu'); },
    rumah(o) { S.light(o.light || 'dalam', { disc: false, ...o }); own.room({ wall: o.wall, floor: o.ground }); S.lamp([0, 3, .6], '#ffdca8', 7, 9); S.fx('debu', { n: 60, size: .7 }); },
    angkasa(o) { S.light('angkasa', { fog: 0, ...o }); S.fx('bintang'); }, langit(o) { S.light(o.light || 'siang', { low: '#dff2ff', ...o }); for (let k = 0; k < 12; k++) { const g = own.cloud([(r() - .5) * 26, -4 + r() * 7, -6 - r() * 16], .9 + r() * 1.1), x = g.position.x; S.ticks.push(t => { g.position.x = x + t * .4; }); } },
  };
  return { ...own, place(name, o = {}) { if (!P[name]) { oops('sound place', '"' + name + '" tidak ada; yang ada: ' + Object.keys(P).join(' ')); name = 'studio'; } P[name](o); return S; } };
}

// ---- lapisan kertas, butir, dan tepi gelap di atas gambarnya
function finish(c) {
  if (G.kertas) { c.globalCompositeOperation = 'multiply'; put(c, cache('ruang-kertas', W, H, (k, w, h) => { k.fillStyle = G.kertas; k.fillRect(0, 0, w, h); const r = rnd(3); for (let n = 0; n < 2600; n++) { k.fillStyle = r() < .5 ? 'rgba(255,255,255,.16)' : 'rgba(70,50,30,.07)'; k.fillRect(r() * w, r() * h, 1 + r() * 9, 1 + r() * 2); } }), 0, 0, W, H); }
  if (G.titik) { c.globalCompositeOperation = 'multiply'; put(c, cache('ruang-titik', W, H, (k, w, h) => { k.fillStyle = 'rgba(60,40,90,' + G.titik + ')'; for (let y = 0, o = 0; y < h; y += 7, o ^= 1) for (let x = o * 4; x < w; x += 8) { k.beginPath(); k.arc(x, y, 1.7, 0, TAU); k.fill(); } }), 0, 0, W, H); }
  c.globalCompositeOperation = 'source-over';
  if (G.tepi || G.butir) put(c, cache('ruang-tepi', W, H, (k, w, h) => { const g = k.createRadialGradient(w / 2, h / 2, Math.min(w, h) * .45, w / 2, h / 2, Math.hypot(w, h) * .56); g.addColorStop(0, 'rgba(0,0,0,0)'); g.addColorStop(1, 'rgba(0,0,0,' + G.tepi + ')'); k.fillStyle = g; k.fillRect(0, 0, w, h); const r = rnd(8); for (let n = 0; n < (G.butir ? 5200 : 0); n++) { k.fillStyle = (r() < .5 ? 'rgba(255,255,255,' : 'rgba(0,0,0,') + G.butir + ')'; k.fillRect(r() * w, r() * h, 2, 2); } }), 0, 0, W, H);
}
const KEEP = 3;
Film.solid = (i, build) => (c, t, p, L) => {
  if (!gl) return; if (gl.getContext().isContextLost()) { Film.dead = true; throw 'memori kartu grafisnya habis'; }
  let x = worlds.get(i); if (!x) { Film.fresh = true; x = raise(i, build); }
  worlds.delete(i); worlds.set(i, x); while (worlds.size > KEEP) { const [k, o] = worlds.entries().next().value; worlds.delete(k); scrap(o.world); }
  maya.dice = Math.round((L.start + t) * 1000) + 7; const flash = x.draw(t, p); c.drawImage(glass, 0, 0, W, H); finish(c); if (flash > .01) { c.fillStyle = 'rgba(255,255,255,' + clamp(flash) + ')'; c.fillRect(0, 0, W, H); }
  if (x.S.hud) { c.save(); x.S.hud(c, t, p, L); c.restore(); }
};
function scrap(world) { world.traverse(x => { if (x.geometry) x.geometry.dispose(); for (const m of [].concat(x.material || [])) { if (m.keep) continue; for (const k of ['map', 'envMap', 'gradientMap']) if (m[k] && !m[k].keep) m[k].dispose(); m.dispose(); } if (x.isInstancedMesh) x.dispose(); if (x.shadow) x.shadow.dispose(); }); }
/** Gaya seluruh film: bahan, garis tepi, dan lapisan kertasnya. Dipanggil sekali di awal berkas. */
return o => { Object.assign(G, o); ramp = null; };
})();
