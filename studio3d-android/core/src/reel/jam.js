'use strict';
// Jam maya untuk HTML buatan pemilik: waktu halaman hanya maju saat aplikasi menyuruhnya, jadi tiap gambar tepat pada detiknya
// secepat apa pun ponselnya. Yang ikut jam ini: requestAnimationFrame, setTimeout, Date, animasi CSS, SVG, GSAP, dan Lottie.
(() => {
  const later = setTimeout.bind(window), D = Date, ZERO = 1.7e12, calls = new Map(), timers = new Map(), born = new WeakMap();
  let now = 0, id = 1, begun = false;
  window.Date = class extends D { constructor(...a) { if (a.length) super(...a); else super(ZERO + now); } static now() { return ZERO + now; } };
  performance.now = () => now;
  window.requestAnimationFrame = f => (calls.set(++id, f), id); window.cancelAnimationFrame = i => { calls.delete(i); };
  const wait = every => (f, ms, ...a) => { ms = Math.max(0, +ms || 0); timers.set(++id, { f: typeof f === 'function' ? f : new Function(f), a, at: now + ms, every: every ? Math.max(4, ms) : 0 }); return id; };
  window.setTimeout = wait(false); window.setInterval = wait(true); window.clearTimeout = window.clearInterval = i => { timers.delete(i); };
  const go = f => { try { f(); } catch (e) { console.error(e); } };
  function run(to) {
    for (let n = 0; n < 5000; n++) {
      let next = null; for (const [i, t] of timers) if (t.at <= to && (!next || t.at < next[1].at)) next = [i, t]; if (!next) break;
      const [i, t] = next; now = Math.max(now, t.at); if (t.every) t.at += t.every; else timers.delete(i); go(() => t.f(...t.a));
    }
    now = to; const all = [...calls.values()]; calls.clear(); for (const f of all) go(() => f(now));
  }
  const moving = () => document.getAnimations ? document.getAnimations() : [];
  /** Animasi CSS dan SVG dihentikan tepat di detik jam ini. */
  function hold() {
    for (const a of moving()) { if (!born.has(a)) born.set(a, now); a.pause(); go(() => { a.currentTime = now - born.get(a); }); }
    for (const s of document.querySelectorAll('svg')) if (s.setCurrentTime) { s.pauseAnimations(); s.setCurrentTime(now / 1000); }
  }
  // Sebelum rekaman dimulai halaman masih menyiapkan diri. Animasinya ditahan di detik nol, supaya pembuka yang pendek tidak keburu selesai.
  (function warm() { if (begun) return; run(0); hold(); later(warm, 16); })();
  window.jam = {
    siap: () => document.readyState === 'complete' && (!document.fonts || document.fonts.status === 'loaded') && [...document.images].every(i => i.complete),
    /** Lama animasinya dalam detik; nol bila berputar terus atau tidak diketahui. */
    lama() {
      const own = +(document.documentElement.dataset.duration || document.body.dataset.duration || window.DURATION || 0); if (own > 0) return own;
      const ends = moving().map(a => a.effect ? a.effect.getComputedTiming().endTime / 1000 : 0); const tl = window.motionTimeline || window.gsap && gsap.globalTimeline; if (tl) ends.push(tl.duration());
      const d = Math.max(0, ...ends.filter(x => isFinite(x) && x < 3600)); return Math.round(d * 10) / 10;
    },
    maju(t) {
      begun = true; run(t * 1000); hold(); return true;
    },
  };
})();
