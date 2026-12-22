// Jawaban AI adalah masukan yang tidak tepercaya: semua diperiksa di sini, sekali.

export class Galat extends Error {
  constructor(pesan, kode = 422) { super(pesan); this.kode = kode; }
}

export function bacaJson(teks) {
  if (typeof teks !== 'string') throw new Galat('AI tidak mengembalikan teks.');
  const a = teks.indexOf('{'), b = teks.lastIndexOf('}');
  try {
    return JSON.parse(teks.slice(a, b + 1));
  } catch {
    throw new Galat('Jawaban AI bukan JSON yang sah.');
  }
}

const str = (v, maks, nama) => {
  const s = typeof v === 'string' ? v.replace(/\s+/g, ' ').trim() : '';
  if (!s && nama) throw new Galat(`Jawaban AI tidak berisi "${nama}".`);
  return s.slice(0, maks);
};
const daftar = (v) => (Array.isArray(v) ? v : []);
const tagar = (v) => [...new Set(daftar(v).map((t) => str(t, 30).replace(/[^\p{L}\p{N}]/gu, '')).filter(Boolean))].slice(0, 8);

export const bacaIde = (teks) => {
  const j = bacaJson(teks);
  return { judul: str(j.judul, 100, 'judul'), ringkasan: str(j.ringkasan, 600), kataKunci: str(j.kata_kunci, 80) };
};

export function bacaNaskah(teks) {
  const j = bacaJson(teks);
  const adegan = daftar(j.adegan).slice(0, 14).map((a) => ({
    narasi: str(a?.narasi, 500, 'narasi'),
    visual: str(a?.visual, 500, 'visual'),
    kataKunci: str(a?.kata_kunci, 80) || str(a?.visual, 60),
    teksLayar: str(a?.teks_layar, 60),
  }));
  if (adegan.length < 3) throw new Galat('Naskah harus memiliki minimal 3 adegan.');
  return {
    judul: str(j.judul, 100, 'judul'), tokoh: str(j.tokoh, 400), tagar: tagar(j.tagar), adegan,
    deskripsi: typeof j.deskripsi === 'string' ? j.deskripsi.trim().slice(0, 3000) : '',
  };
}

export function bacaKurasi(teks, transkrip) {
  const j = bacaJson(teks);
  const akhirSumber = transkrip.at(-1).akhir;
  const mulai = Number(j.mulai);
  const akhir = Math.min(Number(j.akhir), akhirSumber);
  if (!(mulai >= 0 && akhir - mulai >= 10 && akhir - mulai <= 90)) {
    throw new Galat(`Potongan pilihan AI tidak sah (${j.mulai} sampai ${j.akhir}); harus 10 sampai 90 detik.`);
  }
  const dalam = (s) => s.akhir > mulai && s.mulai < akhir;
  const terjemahan = daftar(j.subtitle)
    .map((s) => ({ mulai: Number(s?.mulai), akhir: Number(s?.akhir), teks: str(s?.teks, 200) }))
    .filter((s) => s.teks && s.akhir > s.mulai && dalam(s));
  return {
    judul: str(j.judul, 100, 'judul'), deskripsi: str(j.deskripsi, 1500), tagar: tagar(j.tagar), mulai, akhir,
    subtitle: (terjemahan.length ? terjemahan : transkrip.filter(dalam)).map((s) => ({
      mulai: Math.max(0, s.mulai - mulai), akhir: Math.min(akhir, s.akhir) - mulai, teks: s.teks })),
  };
}

export const bacaTinjauan = (teks) => {
  const j = bacaJson(teks);
  return { lolos: j.lolos === true, alasan: str(j.alasan, 400) };
};

export function susunDeskripsi(p, produk, urlToko) {
  const { naskah, sumber } = p.isi;
  const bagian = [naskah.deskripsi];
  if (p.divisi === 'affiliate' && produk) {
    const tautan = urlToko ? `${urlToko.replace(/\/$/, '')}/go/${produk.id}` : produk.link;
    bagian.unshift(`${produk.nama}: ${tautan}`);
    bagian.push('Mengandung tautan afiliasi. Kami dapat menerima komisi dari pembelian Anda tanpa biaya tambahan.');
  }
  if (sumber) bagian.push(`Sumber: ${sumber.judul}${sumber.asal ? ` (${sumber.asal})` : ''}${sumber.lisensi ? `\nLisensi: ${sumber.lisensi}` : ''}\nDipotong dan diberi subtitle.`);
  if (p.isi.kredit?.length) bagian.push(`Cuplikan video: ${p.isi.kredit.join(', ')} / Pexels`);
  bagian.push(naskah.tagar.map((t) => `#${t}`).join(' '));
  // YouTube menolak tanda < dan >.
  return bagian.filter(Boolean).join('\n\n').replace(/[<>]/g, '').slice(0, 4900);
}
