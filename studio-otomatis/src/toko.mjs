import { createReadStream } from 'node:fs';
import { join } from 'node:path';
import { DATA, satu, semua, jalankan } from './db.mjs';

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

const halaman = (nama, produk) => `<!doctype html><html lang="id"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(nama)}</title>
<meta name="description" content="Produk pilihan dari video ${esc(nama)}.">
<style>
*{box-sizing:border-box;min-width:0}body{margin:0;font:16px/1.5 "Segoe UI",system-ui,sans-serif;color:#17211b;background:#fff}
header{background:#0f3d2e;color:#fff;padding:clamp(36px,7vw,80px) max(5vw,16px)}h1{margin:0;font-size:clamp(32px,6vw,52px);line-height:1.05}
header p{max-width:55ch;margin:14px 0 0;color:#cfe3d8}
main{display:grid;gap:36px 24px;grid-template-columns:repeat(auto-fill,minmax(min(250px,100%),1fr));padding:40px max(5vw,16px)}
article{display:flex;flex-direction:column}.foto{aspect-ratio:1;width:100%;object-fit:cover;background:#dfeae3;border-radius:10px;display:grid;place-items:center;font-size:64px;font-weight:700;color:#0f3d2e}
h2{font-size:19px;margin:14px 0 4px}article p{margin:0 0 10px;color:#49564e}.harga{font-weight:700;color:#17211b}
a{margin-top:auto;background:#ff6a3d;color:#1d0d06;font-weight:700;text-align:center;padding:12px;border-radius:8px;text-decoration:none}a:hover{background:#ff8259}
footer{padding:24px max(5vw,16px) 40px;color:#49564e;font-size:14px;border-top:1px solid #dfe5e1}
</style></head><body><header><h1>${esc(nama)}</h1><p>Produk yang kami bahas di video, lengkap dengan tautan belinya.</p></header><main>
${produk.map((p) => `<article>${p.gambar ? `<img class="foto" loading="lazy" src="/foto/${p.id}" alt="${esc(p.nama)}">` : `<div class="foto" aria-hidden="true">${esc([...p.nama][0].toUpperCase())}</div>`}
<h2>${esc(p.nama)}</h2><p>${esc(p.deskripsi)}</p>${p.harga ? `<p class="harga">${esc(p.harga)}</p>` : ''}<a rel="nofollow sponsored" href="/go/${p.id}">Lihat harga</a></article>`).join('') || '<p>Produk akan segera hadir.</p>'}
</main><footer>Halaman ini berisi tautan afiliasi. Kami dapat menerima komisi dari pembelian Anda tanpa biaya tambahan. Harga dapat berubah di toko penjual.</footer></body></html>`;

export const buatToko = (sqlProduk) => (req, res) => {
  const jalur = req.url.split('?')[0];
  const m = /^\/(go|foto)\/(\d+)$/.exec(jalur);
  if (req.method !== 'GET' && req.method !== 'HEAD') { res.writeHead(405); return res.end(); }
  if (jalur === '/') {
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'content-security-policy': "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'" });
    return res.end(halaman(process.env.NAMA_PERUSAHAAN || 'Studio Otomatis', semua(sqlProduk)));
  }
  // Tautan produk arsip tetap berfungsi karena sudah tertulis di video lama.
  const p = m && satu('SELECT * FROM produk WHERE id = ?', Number(m[2]));
  if (p && m[1] === 'go') {
    if (req.method === 'GET') jalankan('INSERT INTO klik VALUES (?, ?)', p.id, Date.now());
    res.writeHead(302, { location: p.link, 'cache-control': 'no-store' });
    return res.end();
  }
  if (p?.gambar && m[1] === 'foto') {
    const s = createReadStream(join(DATA, 'produk', p.gambar));
    s.on('error', () => res.destroy());
    res.writeHead(200, { 'content-type': 'image/*', 'x-content-type-options': 'nosniff', 'cache-control': 'public, max-age=86400' });
    return s.pipe(res);
  }
  res.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' });
  res.end('Tidak ditemukan');
};
