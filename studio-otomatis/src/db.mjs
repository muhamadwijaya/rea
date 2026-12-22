import { DatabaseSync } from 'node:sqlite';
import { mkdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { DIVISI, setelanBawaan, peranUntuk } from './divisi.mjs';

export const DATA = resolve(process.env.DATA_DIR || 'data');
for (const d of ['produksi', 'sumber', 'produk']) mkdirSync(join(DATA, d), { recursive: true });

const db = new DatabaseSync(join(DATA, 'studio.db'));
db.exec(`
  PRAGMA journal_mode = WAL;
  CREATE TABLE IF NOT EXISTS setelan (divisi TEXT PRIMARY KEY, isi TEXT NOT NULL);
  CREATE TABLE IF NOT EXISTS akun (divisi TEXT PRIMARY KEY, kanal TEXT NOT NULL, refresh_token TEXT NOT NULL);
  CREATE TABLE IF NOT EXISTS produk (
    id INTEGER PRIMARY KEY, nama TEXT NOT NULL, deskripsi TEXT NOT NULL, harga TEXT NOT NULL,
    link TEXT NOT NULL, gambar TEXT, dibuat INTEGER NOT NULL, arsip INTEGER NOT NULL DEFAULT 0);
  CREATE TABLE IF NOT EXISTS klik (produk_id INTEGER NOT NULL, waktu INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS ide (
    id INTEGER PRIMARY KEY, divisi TEXT NOT NULL, teks TEXT NOT NULL, sumber TEXT, dipakai INTEGER NOT NULL DEFAULT 0);
  CREATE TABLE IF NOT EXISTS produksi (
    id INTEGER PRIMARY KEY, divisi TEXT NOT NULL, slot TEXT, status TEXT NOT NULL, tahap TEXT,
    judul TEXT, isi TEXT NOT NULL DEFAULT '{}', catatan TEXT, youtube_id TEXT, tayangan INTEGER,
    dibuat INTEGER NOT NULL, diubah INTEGER NOT NULL, UNIQUE (divisi, slot));
  CREATE TABLE IF NOT EXISTS aktivitas (
    id INTEGER PRIMARY KEY, waktu INTEGER NOT NULL, divisi TEXT NOT NULL, peran TEXT NOT NULL,
    tahap TEXT, pesan TEXT NOT NULL, tingkat TEXT NOT NULL, produksi_id INTEGER);
`);

const cache = new Map();
const siap = (sql) => cache.get(sql) ?? cache.set(sql, db.prepare(sql)).get(sql);
export const semua = (sql, ...p) => siap(sql).all(...p);
export const satu = (sql, ...p) => siap(sql).get(...p);
export const jalankan = (sql, ...p) => siap(sql).run(...p);

export const setelan = (divisi) => ({
  ...setelanBawaan(divisi),
  ...JSON.parse(satu('SELECT isi FROM setelan WHERE divisi = ?', divisi)?.isi ?? '{}'),
});
export const simpanSetelan = (divisi, isi) =>
  jalankan('INSERT INTO setelan VALUES (?, ?) ON CONFLICT DO UPDATE SET isi = excluded.isi', divisi, JSON.stringify(isi));

// tingkat: mulai | selesai | info | gagal
export function catat(divisi, tahap, pesan, tingkat = 'info', produksiId = null) {
  jalankan(
    'INSERT INTO aktivitas (waktu, divisi, peran, tahap, pesan, tingkat, produksi_id) VALUES (?, ?, ?, ?, ?, ?, ?)',
    Date.now(), divisi, tahap ? peranUntuk(divisi, tahap) : 'Direktur', tahap, pesan, tingkat, produksiId);
}

const urai = (r) => r && { ...r, isi: JSON.parse(r.isi) };
export const ambilProduksi = (id) => urai(satu('SELECT * FROM produksi WHERE id = ?', id));
export const daftarProduksi = (divisi, batas = 30) =>
  semua('SELECT * FROM produksi WHERE divisi = ? ORDER BY id DESC LIMIT ?', divisi, batas).map(urai);

export function ubahProduksi(id, ubahan) {
  const p = { ...ambilProduksi(id), ...ubahan };
  jalankan(
    'UPDATE produksi SET status=?, tahap=?, judul=?, isi=?, catatan=?, youtube_id=?, diubah=? WHERE id=?',
    p.status, p.tahap, p.judul, JSON.stringify(p.isi), p.catatan, p.youtube_id, Date.now(), id);
  return p;
}

export const folderProduksi = (id) => {
  const d = join(DATA, 'produksi', String(id));
  mkdirSync(d, { recursive: true });
  return d;
};

export const adaDivisi = (d) => Object.hasOwn(DIVISI, d);
