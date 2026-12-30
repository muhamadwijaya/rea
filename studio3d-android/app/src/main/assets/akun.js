// Membaca video dan jumlah tayangan yang tampil di halaman sebuah akun. Hanya membaca dan menggulir; tidak menekan apa pun.
window.akun3d = window.akun3d || {
  seen: {},
  read() {
    const count = /^\d[\d.,]*\s*(?:rb|ribu|jt|juta|miliar|[kmb])?$/i;
    for (const a of document.querySelectorAll('a[href*="/video/"], a[href*="/reel/"]')) {
      const url = a.href.split(/[?#]/)[0];
      const own = a.querySelector('[data-e2e="video-views"]');
      const rows = (own ? own.innerText : a.innerText || '').split('\n').map(t => t.trim()).filter(t => count.test(t));
      if (!rows.length) continue;
      const img = a.querySelector('img[alt]');
      // TikTok menambahkan "created by … with …" di belakang keterangannya.
      const title = ((img && img.alt) || '').replace(/ (created by|dibuat oleh) .* (with|dengan) .*$/i, '').trim();
      this.seen[url] = { url, views: rows[rows.length - 1], title };
    }
    window.scrollTo(0, document.body.scrollHeight);
    return JSON.stringify(Object.values(this.seen));
  },
};
window.akun3d.read();
