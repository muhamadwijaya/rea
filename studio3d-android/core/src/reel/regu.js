'use strict';
(() => { // Tanpa nama global: berkas filmnya bebas memakai nama apa pun.
// Merekam film dengan beberapa juru gambar sekaligus. Aplikasi memesan nomor gambar lewat [port]; jawabannya "nomor:gambar" atau "gagal:sebab".
function crew(port, size, fps, quality) {
  const hands = [], jobs = [], free = []; let dead = false;
  const fail = why => { if (dead) return; dead = true; hands.forEach(h => h.terminate()); port.postMessage('gagal:' + why); };
  const push = () => { while (free.length && jobs.length) { const h = free.shift(), j = jobs.shift(); h.job = j; h.postMessage({ n: j.n, at: j.n / fps, quality }); } };
  const draw = (n, h) => new Promise(done => { h.job = { n, done }; h.postMessage({ n, at: n / fps, quality }); });
  // Film yang gambarnya bergantung pada gambar sebelumnya tidak boleh dibagi: gambar yang sama harus kembali persis sama, siapa pun yang membuatnya.
  const rehearse = async () => {
    const last = DATA.lines[DATA.lines.length - 1], total = Math.floor((last.start + last.seconds) * fps), at = [.07, .31, .52, .74, .93].map(k => Math.floor(total * k));
    for (const n of at) {
      const all = await Promise.all(hands.map(async (h, i) => { const one = i ? null : await draw(n, h); await draw(n + 1 + i * 7, h); const two = await draw(n, h); return one === null || one === two ? two : NaN; }));
      if (all.some(x => x !== all[0])) throw 'gambarnya bergantung pada urutan';
    }
  };
  const hire = photo => Promise.all(Array.from({ length: size }, () => new Promise(done => {
    const h = new Worker('juru.js'); hands.push(h); h.onerror = e => fail(e.message || 'juru gambar tidak bisa dijalankan');
    h.onmessage = ({ data }) => {
      if (dead) return; if (data.fail !== undefined) return fail(data.fail); if (data.ready) return done();
      const j = h.job; if (j.done) return j.done(data.url); port.postMessage(data.n + ':' + data.url); free.push(h); push();
    };
    h.postMessage({ start: true, photo });
  })));
  port.onmessage = ({ data }) => { if (data === 'bubar') return fail('dibubarkan'); jobs.push({ n: +data }); push(); };
  (async () => {
    try {
      let photo = { width: 0, height: 0 }; if (DATA.photo) { await FOTO.decode(); photo = await createImageBitmap(FOTO); }
      await hire(photo); await rehearse(); if (dead) return; port.postMessage('siap'); hands.forEach(h => free.push(h)); push();
    } catch (e) { fail(String(e && e.message || e)); }
  })();
}
addEventListener('message', e => { if (e.data && e.data.startsWith && e.data.startsWith('regu:') && e.ports[0]) { const [, size, fps, quality] = e.data.split(':').map(Number); crew(e.ports[0], size, fps, quality); } }, { once: true });
})();
