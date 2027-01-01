//! Lagu latar gratis dari katalog Incompetech karya Kevin MacLeod. Lisensinya CC BY 4.0: boleh untuk video berpenghasilan asal pembuatnya disebut, jadi keterangannya ditulis otomatis.
use crate::audio::{self, RATE};
use crate::base::*;
use crate::company::joined;
use crate::film::fingerprint;
use crate::model::MusicMood;
use crate::net::{encode, Net};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::io::Read;
use std::path::{Path, PathBuf};
use MusicMood as M;

pub const HOME: &str = "https://incompetech.com/music/royalty-free";
const MAKER: &str = "Kevin MacLeod (incompetech.com)";
/// Berkasnya paling padat 320 kbit per detik.
const RATE_MOST: u64 = 40_000;
/// Lagu yang disimpan di ponsel; yang paling lama tidak dipakai dihapus.
const KEEP: usize = 24;

/// feel: suasana menurut pembuatnya, dalam bahasa Inggris. seen: kapan pertama muncul di katalog; 0 untuk yang sudah ada sejak awal.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Song { pub title: String, pub file: String, pub feel: String, pub tools: String, pub seconds: i64, pub seen: i64, /** Suasana yang cocok; diisi saat daftarnya dibaca. */ pub moods: Vec<MusicMood> }
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Songs { pub at: i64, pub all: Vec<Song> }

/// Yang harus ditulis di keterangan video.
pub fn credit<'a>(titles: impl Iterator<Item = &'a String>) -> Option<String> {
    let mut all: Vec<&String> = titles.collect(); all.sort(); all.dedup(); if all.is_empty() { return None }
    Some(format!("{} oleh {MAKER}, dipotong. Licensed under Creative Commons: By Attribution 4.0 License, http://creativecommons.org/licenses/by/4.0/", joined(&all, ", ", |t| format!("\"{t}\""))))
}

/// Seberapa cocok sebuah lagu untuk satu suasana. Nol atau kurang berarti tidak dipakai.
pub fn fit(m: MusicMood, s: &Song) -> i32 {
    // Yang wajib salah satunya, yang menambah nilai, yang tidak boleh ada, dan alat musik yang pas.
    let (must, good, bad, tools): (&[&str], &[&str], &[&str], &[&str]) = match m {
        M::CERIA => (&["Bright", "Bouncy"], &["Uplifting", "Grooving"], &["Dark", "Eerie", "Somber", "Unnerving", "Aggressive"], &["Ukulele", "Marimba", "Guitar"]),
        M::LUCU => (&["Humorous"], &["Bouncy", "Bright"], &["Eerie", "Somber", "Unnerving", "Aggressive"], &["Bassoon", "Tuba", "Clarinet", "Xylophone"]),
        M::SANTAI => (&["Relaxed", "Calming"], &["Bright", "Grooving"], &["Dark", "Eerie", "Unnerving", "Aggressive", "Intense", "Suspenseful"], &["Piano", "Guitar", "Electric Piano"]),
        M::EDUKASI => (&["Bright", "Calming", "Relaxed"], &["Mysterious", "Uplifting", "Driving"], &["Dark", "Eerie", "Unnerving", "Aggressive", "Somber", "Humorous", "Epic"], &["Marimba", "Glockenspiel", "Piano", "Vibraphone", "Celesta"]),
        M::EPIK => (&["Epic"], &["Uplifting", "Driving", "Intense"], &["Humorous", "Eerie", "Unnerving", "Bouncy"], &["Brass", "Choir", "Strings", "Timpani", "Full Orchestra"]),
        M::SEJARAH => (&["Somber", "Epic", "Mystical"], &["Mysterious", "Calming"], &["Humorous", "Bouncy", "Grooving", "Unnerving", "Aggressive"], &["Strings", "Cello", "Choir", "Lute", "Flute", "Harp", "French Horn"]),
        M::TEGANG => (&["Suspenseful"], &["Intense", "Driving", "Dark"], &["Humorous", "Bouncy", "Bright", "Relaxed"], &["Strings", "Percussion"]),
        M::HOROR => (&["Eerie", "Unnerving"], &["Dark", "Suspenseful"], &["Humorous", "Bouncy", "Bright", "Grooving", "Uplifting"], &["Strings", "Synths", "Choir", "Organ"]),
        M::MISTERI => (&["Mysterious", "Mystical"], &["Dark", "Calming"], &["Humorous", "Bouncy", "Aggressive", "Bright", "Unnerving"], &["Harp", "Celesta", "Strings", "Flute"]),
        M::SEDIH => (&["Somber"], &["Calming", "Relaxed"], &["Humorous", "Bouncy", "Epic", "Aggressive", "Unnerving", "Eerie", "Driving"], &["Piano", "Cello", "Strings", "Violin"]),
        M::HARU => (&["Uplifting", "Calming"], &["Relaxed", "Bright"], &["Dark", "Eerie", "Humorous", "Unnerving", "Aggressive", "Bouncy", "Grooving"], &["Piano", "Strings", "Harp", "Violin"]),
        M::AKSI => (&["Action", "Aggressive"], &["Driving", "Intense", "Epic"], &["Humorous", "Calming", "Relaxed", "Bouncy"], &["Drum Kit", "Percussion", "Brass"]),
    };
    let has = |list: &[&str]| list.iter().filter(|w| s.feel.split(", ").any(|f| f == **w)).count() as i32; let core = has(must);
    if core == 0 { 0 } else { core * 3 + has(good) * 2 - has(bad) * 5 + i32::from(tools.iter().any(|t| s.tools.split(", ").any(|x| x == *t))) }
}

fn home(files: &Path) -> PathBuf { files.join("musik") }
fn write(f: &Path, data: &[u8]) -> Res<()> { if let Some(d) = f.parent() { std::fs::create_dir_all(d)? } let part = f.with_extension("baru"); std::fs::write(&part, data)?; std::fs::rename(part, f)?; Ok(()) }
pub fn catalog(files: &Path) -> Songs {
    let mut c: Songs = std::fs::read(home(files).join("katalog.json")).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default();
    for s in &mut c.all { s.moods = M::ALL.iter().copied().filter(|m| fit(*m, s) >= 3).collect() } c
}
/// Daftar lama tetap dipakai, dan dicoba lagi satu jam kemudian.
pub fn postpone(files: &Path, now: i64) { let c = catalog(files); let _ = serde_json::to_vec(&Songs { at: now - crate::looks::DAY + 3_600_000, ..c }).map(|b| write(&home(files).join("katalog.json"), &b)); }

/// Membaca katalog terbaru. Hasilnya judul yang baru muncul; kosong pada pengambilan pertama.
pub fn refresh(net: &Net, base: &str, files: &Path, now: i64) -> Res<Vec<String>> {
    let old = catalog(files); let (code, body) = net.stream(&format!("{base}/pieces.json"))?; let mut b = vec![]; body.take(16 << 20).read_to_end(&mut b)?;
    if code != 200 { return Err(fail(format!("Katalog musik tidak bisa dibuka (HTTP {code})"))) }
    let v: Value = serde_json::from_slice(&b)?; let mut all: Vec<Song> = vec![]; let mut names = std::collections::HashSet::new(); let mut fresh = vec![];
    for x in v.as_array().into_iter().flatten().take(6000) {
        let (Some(title), Some(file)) = (x["title"].text(), x["filename"].text()) else { continue }; let title = take(title.trim(), 120);
        // Hanya yang lisensinya mengizinkan pemakaian komersial dengan menyebut pembuatnya.
        if title.is_empty() || file.contains(['/', '\\']) || !file.to_lowercase().ends_with(".mp3") || !x["license"].text().is_some_and(|l| l.contains("/licenses/by/")) { continue }
        let seconds = x["length"].text().unwrap_or_default().split(':').fold(0, |a, p| a * 60 + p.trim().parse::<f64>().unwrap_or(0.0) as i64);
        if seconds < 15 || !names.insert(title.clone()) { continue }
        let before = old.all.iter().find(|s| s.title == title); let seen = before.map_or(if old.all.is_empty() { 0 } else { now }, |s| s.seen); if before.is_none() && !old.all.is_empty() { fresh.push(title.clone()) }
        all.push(Song { title, file, feel: x["feel"].text().unwrap_or_default(), tools: x["instruments"].text().unwrap_or_default(), seconds, seen, moods: vec![] });
    }
    if all.is_empty() { return Err(fail("Katalog musik kosong atau bentuknya berubah")) }
    write(&home(files).join("katalog.json"), &serde_json::to_vec(&Songs { at: now, all })?)?; Ok(fresh)
}

/// Mengambil [seconds] pertama sebuah lagu, tidak lebih dari yang dibutuhkan supaya kuota internet hemat.
pub fn fetch(net: &Net, base: &str, files: &Path, s: &Song, seconds: f64) -> Res<PathBuf> {
    let dir = home(files); let key = format!("{:x}", fingerprint(&[&s.file])); let (whole, part) = (dir.join(format!("{key}-utuh.mp3")), dir.join(format!("{key}.mp3"))); let need = (seconds.max(1.0) * RATE_MOST as f64) as u64 + (256 << 10);
    for f in [&whole, &part] { if std::fs::metadata(f).is_ok_and(|m| *f == whole || m.len() >= need) { if let Ok(x) = std::fs::File::options().append(true).open(f) { let _ = x.set_modified(std::time::SystemTime::now()); } return Ok(f.clone()) } }
    let (code, body) = net.stream(&format!("{base}/mp3-royaltyfree/{}", encode(&s.file)))?; let mut b = vec![]; body.take(need).read_to_end(&mut b)?;
    if code != 200 || !nanomp3::detect(&b) { return Err(fail(format!("Lagu \"{}\" tidak bisa diunduh (HTTP {code})", s.title))) }
    let f = if (b.len() as u64) < need { let _ = std::fs::remove_file(&part); whole } else { part }; write(&f, &b)?;
    let mut old: Vec<_> = std::fs::read_dir(&dir)?.flatten().filter(|x| x.path().extension().is_some_and(|e| e == "mp3")).filter_map(|x| Some((x.metadata().ok()?.modified().ok()?, x.path()))).collect();
    old.sort(); let extra = old.len().saturating_sub(KEEP); for (_, x) in old.into_iter().take(extra) { let _ = std::fs::remove_file(x); } Ok(f)
}

/// Lagu dalam berkas MP3 sepanjang [samples].
pub fn track(mp3: &[u8], samples: usize) -> Res<Vec<f32>> {
    let bad = |e: String| fail(format!("Lagu tidak terbaca: {e}"));
    let mut r = nanomp3::SliceReader::<f32>::new(mp3); let (rate, sides) = (r.sample_rate() as usize, r.channels().map_or(0, |c| c as usize)); if rate == 0 || sides == 0 { return Err(bad("tanpa isi".into())) }
    let most = (samples as u64 * rate as u64 / RATE as u64) as usize + rate * 4; let mut x: Vec<f32> = Vec::with_capacity(most.min(rate * 1200)); let mut some = vec![0f32; 4096 * sides];
    while x.len() < most { let n = r.read(&mut some).map_err(|e| bad(e.to_string()))?; if n == 0 { break } x.extend(some[..n].chunks_exact(sides).map(|c| c.iter().sum::<f32>() / sides as f32)) }
    lay(x, rate, samples)
}
/// Hening di awalnya dibuang, kerasnya disamakan, dan yang lebih pendek diulang dengan sambungan halus.
pub fn lay(mut x: Vec<f32>, rate: usize, samples: usize) -> Res<Vec<f32>> {
    let first = x.iter().position(|v| v.abs() > 0.004).unwrap_or(0); x.drain(..first); let mut x = audio::resample(x, rate); if x.len() < RATE { return Err(fail("Lagunya terlalu pendek")) }
    // Kerasnya diukur dari bagian yang berbunyi saja, lalu puncaknya dijaga.
    let (mut sum, mut n) = (0f64, 0usize); for c in x.chunks(RATE / 10) { let e = c.iter().map(|v| (*v as f64).powi(2)).sum::<f64>(); if e / c.len() as f64 > 1e-5 { sum += e; n += c.len() } }
    let peak = x.iter().fold(0f32, |a, v| a.max(v.abs())).max(0.01); let gain = ((0.1 / (sum / n.max(1) as f64).sqrt().max(1e-3)) as f32).min(0.75 / peak); for v in &mut x { *v *= gain }
    let fade = (RATE * 2).min(x.len() / 4); let one = x.len();
    while x.len() < samples {
        // Dua detik terakhir putaran ini larut ke awal putaran berikutnya.
        let from = x.len() - fade; for i in 0..fade { let k = i as f32 / fade as f32 * std::f32::consts::FRAC_PI_2; x[from + i] = x[from + i] * k.cos() + x[i] * k.sin() } let next: Vec<f32> = x[fade..one.min(fade + samples - x.len())].to_vec(); x.extend(next);
    }
    x.truncate(samples); Ok(x)
}
