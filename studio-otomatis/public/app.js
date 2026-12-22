const $ = (s, d = document) => d.querySelector(s);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
const HARI = ['Min', 'Sen', 'Sel', 'Rab', 'Kam', 'Jum', 'Sab'];
const NAMA_TAHAP = { ide: 'mencari ide', sumber: 'mengambil sumber', transkrip: 'mentranskrip', naskah: 'menyusun naskah', tinjau: 'meninjau naskah', suara: 'merekam narasi', visual: 'menyiapkan visual', render: 'menyusun video', qc: 'memeriksa mutu', terbit: 'mengunggah' };
const JALUR = { clipper: ['ide', 'sumber', 'transkrip', 'naskah', 'tinjau', 'render', 'qc', 'terbit'] };
const jalurDivisi = (d) => JALUR[d] ?? ['ide', 'naskah', 'tinjau', 'suara', 'visual', 'render', 'qc', 'terbit'];
const STATUS = {
  antre: ['Mengantre', ''], berjalan: ['Dikerjakan', ''], review: ['Perlu keputusan', 'awas'], siap: ['Siap diunggah', 'awas'],
  terbit: ['Terunggah', 'baik'], gagal: ['Gagal', 'gagal'], ditolak: ['Dihentikan', ''],
};
let S, tab;

// Semua waktu memakai zona studio (tempat jadwal berjalan), bukan zona browser.
const waktu = (t, opsi) => new Date(t).toLocaleString('id-ID', { timeZone: S.zona, ...opsi });
const jam = (t) => waktu(t, { hour: '2-digit', minute: '2-digit' });
const urutanHari = (t) => Date.parse(new Date(t).toLocaleDateString('en-CA', { timeZone: S.zona })) / 864e5;
const hariIni = () => new Date(urutanHari(Date.now()) * 864e5).getUTCDay();
const kapan = (t) => {
  if (!t) return 'Jadwal mati';
  const beda = urutanHari(t) - urutanHari(Date.now());
  return `${{ 0: 'Hari ini', 1: 'Besok', [-1]: 'Kemarin' }[beda] ?? waktu(t, { weekday: 'short', day: 'numeric', month: 'short' })} ${jam(t)}`;
};
const angka = (n) => Number(n).toLocaleString('id-ID');

function beri(p) {
  const e = $('#pesan');
  e.textContent = p; e.hidden = false;
  clearTimeout(beri.t); beri.t = setTimeout(() => { e.hidden = true; }, 6000);
}
async function api(jalur, isi, metode = isi === undefined ? 'GET' : 'POST') {
  const r = await fetch(`/api/${jalur}`, { method: metode, ...(isi !== undefined && { headers: { 'content-type': 'application/json' }, body: JSON.stringify(isi) }) });
  const j = await r.json();
  if (!r.ok) throw new Error(j.galat);
  return j;
}

// ---------- Potongan tampilan ----------
const log = (a, denganDivisi) => (a.length ? `<ul class="log">${a.map((x) => `<li class="w-${x.divisi}"><time>${jam(x.waktu)}</time><i></i><div><b>${esc(x.peran)}</b>${denganDivisi ? ` <small>${esc(S.divisi.find((d) => d.id === x.divisi)?.nama)}</small>` : ''}<br><span class="${x.tingkat === 'gagal' ? 'gagal' : ''}">${esc(x.pesan)}</span></div></li>`).join('')}</ul>` : '<p class="kosong">Belum ada aktivitas. Nyalakan jadwal di salah satu divisi, atau minta satu video.</p>');

const jalur = (d) => {
  const t = jalurDivisi(d.id), k = d.kini ? t.indexOf(d.kini.tahap) : -1;
  return `<div class="jalur" aria-hidden="true">${t.map((_, i) => `<i class="${i < k ? 'sudah' : i === k ? 'kini' : ''}"></i>`).join('')}</div>`;
};
const target = (d) => (d.setelan.aktif && d.setelan.hari.includes(hariIni()) ? d.setelan.jam.length : 0);
const kartu = (d) => `<a href="#${d.id}" class="w-${d.id}"><header><span>${esc(d.nama)}</span><span>${d.setelan.aktif ? 'Aktif' : 'Berhenti'}</span></header><div class="isi">
<div><span class="besar">${d.angka.hariIni}</span> <span class="redup">${target(d) ? `dari ${target(d)} video hari ini` : 'video hari ini'}</span></div>
<div>${jalur(d)}<p style="margin-top:8px">${d.kini ? `Sedang ${NAMA_TAHAP[d.kini.tahap]}` : 'Tidak ada yang dikerjakan'}</p></div>
<small>${angka(d.angka.terbit)} terunggah, ${angka(d.angka.tayangan)} tayangan${d.angka.review + d.angka.siap ? `<br><b class="awas">${d.angka.review + d.angka.siap} menunggu Anda</b>` : ''}${d.angka.gagal ? `<br><span class="gagal">${d.angka.gagal} gagal</span>` : ''}<br>Berikutnya: ${kapan(d.berikutnya)}</small></div></a>`;

function gambarGrafik() {
  const g = $('#grafik');
  if (!g) return;
  const L = g.clientWidth, T = 230, bawah = 26, kiri = 28, d = S.grafik, id = S.divisi.map((x) => x.id);
  const total = d.map((h) => id.reduce((n, k) => n + (h[k] ?? 0), 0)), maks = Math.max(4, ...total);
  const y = (n) => (n / maks) * (T - bawah - 12), lebar = (L - kiri) / d.length, b = Math.min(24, lebar * 0.6);
  const langkah = Math.ceil(maks / 4);
  let s = '';
  for (let n = 0; n <= maks; n += langkah) s += `<line x1="${kiri}" x2="${L}" y1="${T - bawah - y(n)}" y2="${T - bawah - y(n)}" stroke="var(--garis)"/><text x="0" y="${T - bawah - y(n) + 4}">${n}</text>`;
  d.forEach((h, i) => {
    const x = kiri + i * lebar + (lebar - b) / 2;
    let dasar = T - bawah;
    const ada = id.filter((k) => h[k]);
    ada.forEach((k, j) => {
      const t = y(h[k]) - (j < ada.length - 1 ? 2 : 0), r = j === ada.length - 1 ? Math.min(4, t) : 0;
      s += `<path fill="var(--${k})" d="M${x} ${dasar}V${dasar - t + r}Q${x} ${dasar - t} ${x + r} ${dasar - t}H${x + b - r}Q${x + b} ${dasar - t} ${x + b} ${dasar - t + r}V${dasar}Z"/>`;
      dasar -= y(h[k]);
    });
    if ((d.length - 1 - i) % (L < 560 ? 4 : 2) === 0) s += `<text text-anchor="middle" x="${x + b / 2}" y="${T - 6}">${waktu(h.hari, { day: 'numeric', month: 'numeric' })}</text>`;
    s += `<rect data-i="${i}" x="${kiri + i * lebar}" y="0" width="${lebar}" height="${T}" fill="transparent"/>`;
  });
  g.innerHTML = `<svg viewBox="0 0 ${L} ${T}" role="img" aria-label="Video selesai per hari selama 14 hari">${s}</svg><div class="tip" hidden></div>`;
  g.onpointermove = (e) => {
    const i = e.target.dataset?.i, tip = $('.tip', g);
    tip.hidden = i === undefined;
    if (tip.hidden) return;
    tip.innerHTML = `<b>${waktu(d[i].hari, { day: 'numeric', month: 'long' })}</b>${S.divisi.map((x) => `<br>${esc(x.nama)}: ${d[i][x.id] ?? 0}`).join('')}`;
    tip.style.left = `${Math.min(L - tip.offsetWidth, Math.max(0, kiri + i * lebar + lebar / 2 - tip.offsetWidth / 2))}px`;
  };
  g.onpointerleave = () => { $('.tip', g).hidden = true; };
}

// ---------- Dashboard ----------
const dashboard = {
  rangka: () => `<div class="kepala"><div><h1>Dashboard perusahaan</h1><p id="ikhtisar"></p></div><a class="tombol" href="http://${location.hostname}:8081" target="_blank" rel="noopener">Buka toko affiliate</a></div>
<section id="siap" hidden></section><section style="margin-top:28px"><div class="ringkas" id="kartu"></div></section>
<section class="dua"><div><h2>Video selesai, 14 hari terakhir</h2><div class="legenda">${S.divisi.map((d) => `<span class="w-${d.id}"><i></i>${esc(d.nama)}</span>`).join('')}</div><div id="grafik"></div><details><summary>Lihat sebagai tabel</summary><div class="geser" id="tabel"></div></details></div>
<div><h2>Aktivitas terbaru</h2><div id="log"></div></div></section>`,
  hidup() {
    const jumlah = (f) => S.divisi.reduce((n, d) => n + f(d), 0);
    $('#ikhtisar').textContent = `${jumlah((d) => (d.setelan.aktif ? 1 : 0))} dari 4 divisi aktif, ${jumlah((d) => (d.kini ? 1 : 0))} video sedang dikerjakan, ${angka(S.klik)} klik produk dari toko.`;
    const kurang = S.kesiapan.filter((k) => !k.ok);
    $('#siap').hidden = !kurang.length;
    $('#siap').innerHTML = `<div class="kosong"><h2 style="color:var(--ink)">${kurang.length} hal perlu disiapkan</h2><ul class="butir">${kurang.map((k) => `<li><b style="color:var(--ink)">${esc(k.nama)}</b><span>${esc(k.saran)}</span></li>`).join('')}</ul><p style="margin-top:12px">Kunci API diisi di berkas .env. Panduannya ada di README.</p></div>`;
    $('#kartu').innerHTML = S.divisi.map(kartu).join('');
    $('#log').innerHTML = log(S.aktivitas.slice(0, 8), true);
    $('#tabel').innerHTML = `<table><tr><th>Tanggal</th>${S.divisi.map((d) => `<th>${esc(d.nama)}</th>`).join('')}</tr>${S.grafik.map((h) => `<tr><td>${waktu(h.hari, { day: 'numeric', month: 'short' })}</td>${S.divisi.map((d) => `<td>${h[d.id] ?? 0}</td>`).join('')}</tr>`).join('')}</table>`;
    if (!$('#grafik svg')?.matches(':hover')) gambarGrafik();
  },
};

// ---------- Tab divisi ----------
const pilih = (nama, opsi, nilai) => `<select name="${nama}">${opsi.map(([v, t]) => `<option value="${v}" ${v === nilai ? 'selected' : ''}>${t}</option>`).join('')}</select>`;
const formSetelan = (s) => `<form class="isian" data-kirim="setelan">
<label>Topik kanal<textarea name="niche" rows="2" required>${esc(s.niche)}</textarea></label>
<label>Gaya bahasa<input name="gaya" required value="${esc(s.gaya)}"></label>
<label>Jam tayang (pisahkan dengan koma)<input name="jam" required value="${s.jam.join(', ')}" pattern="\\s*([01]\\d|2[0-3]):[0-5]\\d(\\s*,\\s*([01]\\d|2[0-3]):[0-5]\\d)*\\s*" title="Contoh: 09:00, 19:00"></label>
<fieldset><legend>Hari produksi</legend><div class="hari">${HARI.map((h, i) => `<label class="cek"><input type="checkbox" name="hari" value="${i}" ${s.hari.includes(i) ? 'checked' : ''}>${h}</label>`).join('')}</div></fieldset>
<div class="pasang"><label>Setelah selesai${pilih('mode', [['otomatis', 'Unggah otomatis'], ['tinjau', 'Tunggu persetujuan']], s.mode)}</label>
<label>Privasi YouTube${pilih('privasi', [['private', 'Pribadi'], ['unlisted', 'Tidak publik'], ['public', 'Publik']], s.privasi)}</label>
${tab === 'clipper' ? '' : `<label>Suara narator${pilih('suara', [['wanita', 'Wanita'], ['pria', 'Pria']], s.suara)}</label>`}
<label>Target durasi (detik)<input name="durasi" type="number" min="20" max="150" value="${s.durasi}"></label></div>
<button class="utama">Simpan pengaturan</button></form>`;

const FORM_IDE = {
  clipper: `<form class="isian" data-kirim="ide"><label>Judul atau topik<input name="teks" required maxlength="500"></label>
<label>Tautan langsung ke berkas video<input name="sumber" type="url" placeholder="https://.../video.mp4"></label><label>Atau unggah berkas<input name="berkas" type="file" accept="video/*"></label>
<label class="cek"><input type="checkbox" name="punyaHak" required>Saya memiliki hak untuk memakai video ini</label><button>Tambahkan sumber</button></form>`,
  lain: `<form class="isian" data-kirim="ide"><label>Ide baru<input name="teks" required maxlength="500"></label><button>Tambahkan ide</button></form>`,
};
const FORM_PRODUK = `<form class="isian" data-kirim="produk"><label>Nama produk<input name="nama" required maxlength="120"></label>
<label>Tautan afiliasi<input name="link" type="url" required placeholder="https://"></label><label>Keunggulan produk (fakta saja, AI memakai ini)<textarea name="deskripsi" rows="3" required maxlength="800"></textarea></label>
<div class="pasang"><label>Harga<input name="harga" maxlength="40" placeholder="Rp 89.000"></label><label>Tautan foto<input name="gambar" type="url" placeholder="https://"></label></div><button>Tambahkan produk</button></form>`;

const divisi = {
  rangka() {
    const d = S.divisi.find((x) => x.id === tab);
    return `<div class="w-${tab}"><div class="kepala"><div><h1>Divisi ${esc(d.nama)}</h1><p id="keadaan"></p></div><div class="baris"><button id="aktif"></button><button class="utama" id="buat">Buat video sekarang</button></div></div>
<section style="margin-top:28px"><h2>Tim dan jobdesk</h2><ol class="tim" id="tim"></ol></section>
<section class="dua"><div><h2>Produksi</h2><div id="produksi"></div>${tab === 'affiliate' ? `<section><h2>Katalog produk</h2><div id="produk"></div><details><summary>Tambah produk</summary>${FORM_PRODUK}</details></section>` : ''}
<section><h2>Catatan kerja</h2><div id="log"></div></section></div>
<div><h2>Pengaturan</h2>${formSetelan(d.setelan)}
<section><h2>Kanal YouTube</h2><div class="baris" id="kanal"></div></section>
<section><h2>${tab === 'clipper' ? 'Antrean sumber' : 'Bank ide'}</h2><p class="redup">${tab === 'clipper' ? 'Dipakai lebih dulu. Bila kosong, tim mengambil film klasik berlisensi bebas dari Prelinger Archives dan FedFlix.' : 'Dipakai lebih dulu. Bila kosong, tim riset mencari ide sendiri.'}</p><div id="ide" style="margin:10px 0 16px"></div>${FORM_IDE[tab] ?? FORM_IDE.lain}</section></div></section></div>`;
  },
  async hidup() {
    const minta = tab, r = await api(`divisi/${tab}`);
    if (minta !== tab || !$('#tim')) return;
    const d = S.divisi.find((x) => x.id === tab);
    $('#keadaan').textContent = `${d.kini ? `Sedang ${NAMA_TAHAP[d.kini.tahap]}${d.kini.judul ? ` untuk "${d.kini.judul}"` : ''}.` : 'Tidak ada yang dikerjakan.'} Jadwal berikutnya: ${kapan(d.berikutnya)}.${d.angka.antre ? ` ${d.angka.antre} dalam antrean.` : ''}`;
    $('#aktif').textContent = d.setelan.aktif ? 'Matikan jadwal' : 'Nyalakan jadwal';
    $('#aktif').dataset.jadi = String(!d.setelan.aktif);
    $('#tim').innerHTML = d.tim.map((p) => `<li class="${p.bekerja ? 'kerja' : ''}"><h3>${esc(p.nama)}</h3><p>${esc(p.tugas)}</p><small>${p.bekerja ? '<b style="color:var(--ink)">Sedang bekerja</b>, ' : ''}${p.selesai} tugas selesai</small></li>`).join('');
    $('#produksi').innerHTML = r.produksi.length ? `<ul class="video">${r.produksi.map((p) => {
      const [t, k] = STATUS[p.status];
      return `<li>${p.video ? `<button class="sampul" data-putar="${p.id}" aria-label="Putar video">Putar</button>` : '<span class="sampul"></span>'}<div><h3>${esc(p.judul ?? 'Belum berjudul')}</h3><p><b class="${k}">${t}</b> <span class="redup">${p.status === 'berjalan' ? `${NAMA_TAHAP[p.tahap]}, ` : ''}${kapan(p.dibuat)}${p.detik ? `, ${Math.round(p.detik)} detik` : ''}${p.tayangan != null ? `, ${angka(p.tayangan)} tayangan` : ''}</span></p>${p.catatan ? `<p class="redup">${esc(p.catatan)}</p>` : ''}</div>
<div class="baris">${p.youtube_id ? `<a class="tombol" target="_blank" rel="noopener" href="https://youtu.be/${esc(p.youtube_id)}">YouTube</a>` : ''}${['review', 'siap'].includes(p.status) ? `<button data-aksi="setujui" data-id="${p.id}" ${d.kanal ? '' : 'disabled title="Hubungkan kanal YouTube dulu"'}>Unggah</button><button data-aksi="tolak" data-id="${p.id}">Tolak</button>` : ''}${['berjalan', 'antre'].includes(p.status) ? `<button data-aksi="tolak" data-id="${p.id}">Hentikan</button>` : ''}</div></li>`;
    }).join('')}</ul>` : '<p class="kosong">Belum ada video. Tekan "Buat video sekarang" untuk mencoba satu, atau nyalakan jadwal.</p>';
    $('#log').innerHTML = log(S.aktivitas.filter((a) => a.divisi === tab).slice(0, 10));
    $('#kanal').innerHTML = d.kanal ? `<span>Terhubung ke <b>${esc(d.kanal)}</b></span><button id="putus">Putuskan</button>` : `<a class="tombol" href="/oauth/mulai/${tab}">Hubungkan kanal</a>`;
    $('#ide').innerHTML = r.ide.length ? `<ul class="butir">${r.ide.map((i) => `<li><span>${esc(i.teks)}</span><button data-hapus="ide/${i.id}">Hapus</button></li>`).join('')}</ul>` : '';
    if ($('#produk')) $('#produk').innerHTML = r.produk.length ? `<ul class="butir">${r.produk.map((p) => `<li><span><b>${esc(p.nama)}</b><br><small>${p.harga ? `${esc(p.harga)}, ` : ''}${angka(p.klik)} klik</small></span><button data-hapus="produk/${p.id}">Hapus</button></li>`).join('')}</ul>` : '<p class="kosong">Belum ada produk. Divisi ini membutuhkan minimal satu produk beserta tautan afiliasi Anda.</p>';
  },
};

// ---------- Kendali ----------
const tampilan = () => (tab === 'dashboard' ? dashboard : divisi);
async function segarkan(rangkaBaru) {
  try {
    S = await api('status');
    const minta = location.hash.slice(1);
    const baru = S.divisi.some((d) => d.id === minta) ? minta : 'dashboard';
    if (baru !== tab || rangkaBaru) { tab = baru; $('#isi').innerHTML = tampilan().rangka(); }
    $('#perusahaan').textContent = S.perusahaan;
    document.title = tab === 'dashboard' ? S.perusahaan : `${S.divisi.find((d) => d.id === tab).nama} - ${S.perusahaan}`;
    $('#tab').innerHTML = [{ id: 'dashboard', nama: 'Dashboard' }, ...S.divisi].map((d) => `<a href="#${d.id}" class="w-${d.id === 'dashboard' ? 'umum' : d.id}" ${d.id === tab ? 'aria-current="page"' : ''}>${esc(d.nama)}</a>`).join('');
    $('#otak').textContent = S.kesiapan[0].ok ? 'Otak n8n terhubung' : 'Otak n8n belum terhubung';
    await tampilan().hidup();
  } catch (e) {
    $('#otak').textContent = 'Studio tidak merespons';
    if (rangkaBaru) beri(e.message);
  }
}

const lakukan = async (tombol, f, sukses) => {
  if (tombol) tombol.disabled = true;
  try { await f(); if (sukses) beri(sukses); await segarkan(); return true; } catch (e) { beri(e.message); return false; } finally { if (tombol) tombol.disabled = false; }
};

document.addEventListener('click', (e) => {
  const b = e.target.closest('button');
  if (!b) return;
  const { aksi, id, hapus, putar } = b.dataset;
  if (b.id === 'buat') lakukan(b, () => api(`divisi/${tab}/produksi`, {}), 'Masuk antrean. Tim mulai dalam satu menit.');
  else if (b.id === 'aktif') lakukan(b, () => api(`divisi/${tab}/aktif`, { aktif: b.dataset.jadi === 'true' }));
  else if (b.id === 'putus') lakukan(b, () => api(`youtube/${tab}/putus`, {}));
  else if (aksi) lakukan(b, () => api(`produksi/${id}/${aksi}`, {}));
  else if (hapus) lakukan(b, () => api(hapus, undefined, 'DELETE'));
  else if (putar) { $('#pemutar video').src = `/video/${putar}`; $('#pemutar').showModal(); }
});
$('#pemutar').addEventListener('close', () => $('#pemutar video').removeAttribute('src'));

document.addEventListener('submit', async (e) => {
  const f = e.target, jenis = f.dataset.kirim;
  if (!jenis) return;
  e.preventDefault();
  const fd = new FormData(f), b = Object.fromEntries(fd), tombol = $('button', f);
  if (jenis === 'setelan') {
    await lakukan(tombol, () => api(`divisi/${tab}/setelan`, { ...b, jam: b.jam.split(',').map((j) => j.trim()), hari: fd.getAll('hari').map(Number) }), 'Pengaturan disimpan.');
    return;
  }
  const oke = await lakukan(tombol, async () => {
    if (jenis === 'produk') return api('produk', b);
    const isi = { teks: b.teks };
    if (tab === 'clipper') {
      isi.punyaHak = b.punyaHak === 'on';
      if (b.berkas?.size) {
        beri('Mengunggah video...');
        const r = await fetch('/api/sumber', { method: 'PUT', headers: { 'content-type': b.berkas.type || 'video/mp4' }, body: b.berkas });
        const j = await r.json();
        if (!r.ok) throw new Error(j.galat);
        isi.berkas = j.berkas;
      } else isi.sumber = b.sumber;
    }
    return api(`divisi/${tab}/ide`, isi);
  }, 'Ditambahkan.');
  if (oke) f.reset();
});

addEventListener('hashchange', () => { scrollTo(0, 0); segarkan(); });
addEventListener('resize', gambarGrafik);
await segarkan(true);
setInterval(segarkan, 5000);
