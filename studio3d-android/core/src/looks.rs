//! Daftar gaya gambar film Claude. Sumbernya katalog Lemo-Opuscar di GitHub, diperiksa tiap hari; gaya baru langsung bisa dipilih.
use crate::base::*;
use crate::model::Frame;
use crate::net::Net;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::io::Read;
use std::path::{Path, PathBuf};

/// Cabang utama, supaya gaya dan panduan yang diperbarui pembuatnya ikut terpakai.
const REPO: &str = "lemomo-ai/lemo-opuscar/main";
/// Nama Indonesia untuk gaya yang sudah dikenal; juga daftar awal sebelum katalognya pernah diunduh. Tanda - : aslinya 3D, peta, atau
/// memakai pembuat gambar, jadi hanya dipakai bila dipilih pemilik.
const KNOWN: &str = include_str!("../data/gaya.txt");
pub const DAY: i64 = 86_400_000;

/// auto: boleh dipilih tim sendiri. seen: kapan pertama muncul di katalog; 0 untuk yang sudah ada sejak awal.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Look { pub slug: String, pub name: String, pub group: String, pub uses: String, pub auto: bool, pub seen: i64 }
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Catalog { pub at: i64, pub all: Vec<Look> }

fn group(en: &str) -> &str {
    match en {
        "Cartoons" => "Kartun", "Sketch & Board" => "Sketsa dan papan", "Painting & Illustration" => "Lukisan", "Traditional Crafts" => "Kerajinan", "Print & Printmaking" => "Cetakan", "Line Diagrams" => "Diagram",
        "Graphic & Type" => "Grafis", "Data & Maps" => "Data dan peta", "Instruments & Evidence" => "Alat dan bukti", "Light & Lines" => "Cahaya", "Screens & Interfaces" => "Layar", "Games" => "Gim",
        "Film & Tape" => "Film lama", "Edit & Documentary" => "Dokumenter", "3D & Miniature" => "Miniatur", other => other,
    }
}
/// Nama folder dari internet dipakai sebagai nama berkas, jadi bentuknya dibatasi.
fn safe(slug: &str) -> bool { !slug.is_empty() && slug.len() <= 60 && slug.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-') }
fn known() -> Vec<Look> {
    KNOWN.lines().filter_map(|l| { let mut p = l.split('|'); let (slug, name, g) = (p.next()?, p.next()?, p.next()?); Some(Look { slug: slug.into(), name: name.into(), group: group(g).into(), uses: String::new(), auto: p.next() != Some("-"), seen: 0 }) }).collect()
}
fn home(files: &Path) -> PathBuf { files.join("gaya") }
fn save(f: &Path, data: &[u8]) -> Res<()> { if let Some(d) = f.parent() { std::fs::create_dir_all(d)? } let part = f.with_extension("baru"); std::fs::write(&part, data)?; std::fs::rename(part, f)?; Ok(()) }

pub fn catalog(files: &Path) -> Catalog {
    std::fs::read_to_string(home(files).join("katalog.json")).ok().and_then(|t| serde_json::from_str::<Catalog>(&t).ok()).filter(|c| !c.all.is_empty()).unwrap_or_else(|| Catalog { at: 0, all: known() })
}

fn get(net: &Net, raw: &str, path: &str, least: usize) -> Res<Vec<u8>> {
    let (code, body) = net.stream(&format!("{raw}/{REPO}/{path}"))?; let mut b = vec![]; body.take(4 << 20).read_to_end(&mut b)?;
    if code != 200 || b.len() < least { return Err(fail(format!("{path} tidak bisa diunduh dari Lemo-Opuscar (HTTP {code})"))) }
    Ok(b)
}

/// Membaca katalog terbaru. Hasilnya nama gaya yang baru muncul.
pub fn refresh(net: &Net, raw: &str, files: &Path, now: i64) -> Res<Vec<String>> {
    let old = catalog(files); let names = known();
    let v: Value = serde_json::from_slice(&get(net, raw, "styleboard/catalog.json", 2)?)?;
    let mut all = vec![]; let mut fresh = vec![];
    for x in v.as_array().into_iter().flatten().take(500) {
        let Some(slug) = x["slug"].text().filter(|s| safe(s)) else { continue }; let mine = names.iter().find(|k| k.slug == slug); let before = old.all.iter().find(|k| k.slug == slug);
        let name = mine.map(|k| k.name.clone()).unwrap_or_else(|| take(x["en"].text().as_deref().unwrap_or(&slug).trim(), 60)); if before.is_none() { fresh.push(name.clone()) }
        let uses = x["uses"].as_array().into_iter().flatten().filter_map(|u| u.text()).take(4).collect::<Vec<_>>().join(", ");
        all.push(Look { group: take(group(x["cat_en"].text().as_deref().unwrap_or("Lainnya")), 40), uses: take(&uses, 160), auto: mine.is_none_or(|k| k.auto), seen: before.map_or(now, |k| k.seen), slug, name });
    }
    if all.is_empty() { return Err(fail("Katalog gaya dari Lemo-Opuscar kosong atau bentuknya berubah")) }
    // Urutannya mengikuti daftar aplikasi; yang baru paling depan.
    let place = |l: &Look| names.iter().position(|k| k.slug == l.slug); all.sort_by_key(|l| (place(l).is_some(), place(l), -l.seen));
    save(&home(files).join("katalog.json"), serde_json::to_string(&Catalog { at: now, all })?.as_bytes())?; Ok(fresh)
}

/// Panduan satu gaya. Salinan di ponsel diperbarui tiap minggu, dan tetap dipakai bila GitHub tidak terjangkau.
pub fn guide(net: &Net, raw: &str, files: &Path, slug: &str) -> Res<String> {
    if !safe(slug) { return Err(fail("Nama gaya tidak dikenali")) }
    let f = home(files).join(format!("{slug}.md")); let kept = std::fs::read_to_string(&f).ok();
    let young = std::fs::metadata(&f).and_then(|m| m.modified()).ok().and_then(|t| t.elapsed().ok()).is_some_and(|a| a.as_millis() < 7 * DAY as u128);
    if let (true, Some(t)) = (young, &kept) { return Ok(t.clone()) }
    match get(net, raw, &format!("styles/{slug}/STYLE.md"), 1000) {
        // Panduan yang jauh lebih panjang dari biasanya dipotong, supaya jatah pemilik tidak habis di satu video.
        Ok(b) => { let t = take(&String::from_utf8_lossy(&b), 40_000); save(&f, t.as_bytes())?; Ok(t) }
        Err(e) => kept.ok_or(e),
    }
}

/// Bagian panduan menurut judulnya.
fn parts(guide: &str) -> Vec<(String, String)> {
    let mut out = vec![(String::new(), String::new())];
    for l in guide.lines() { if l.starts_with('#') { out.push((l.to_lowercase(), String::new())) } let t = &mut out.last_mut().unwrap().1; t.push_str(l); t.push('\n') } out
}
/// Panduan tanpa bagian yang tidak dipakai film ini (bunyi, mesin, berkas demo), supaya tokennya tidak terbuang.
pub fn useful(guide: &str) -> String { parts(guide).into_iter().filter(|(h, _)| !["sound", "audio", "music", "engine", "demo", "file map", "variation"].iter().any(|w| h.contains(w))).map(|p| p.1).collect() }
/// Ciri utama gaya itu saja, untuk memeriksa hasilnya.
pub fn essence(guide: &str) -> String {
    let all = parts(guide); let main: String = all.iter().filter(|(h, _)| ["essence", "material", "colour", "color"].iter().any(|w| h.contains(w))).map(|p| p.1.as_str()).collect();
    take(if main.trim().is_empty() { guide } else { &main }, 1800)
}

/// Gambar contoh satu gaya, untuk galeri di tab Atur.
pub fn picture(net: &Net, raw: &str, files: &Path, slug: &str) -> Res<PathBuf> {
    if !safe(slug) { return Err(fail("Nama gaya tidak dikenali")) }
    let f = home(files).join(format!("{slug}.webp")); if f.exists() { return Ok(f) }
    save(&f, &get(net, raw, &format!("docs/readme/cards/{slug}-poster.webp"), 200)?)?; Ok(f)
}

impl Frame {
    /// Ukuran kanvas yang dipakai Claude menggambar.
    pub fn canvas(self) -> (u32, u32) { match self { Frame::TEGAK => (720, 1280), Frame::POTRET => (800, 1000), Frame::KOTAK => (900, 900), Frame::LEBAR => (1280, 720) } }
    /// Ukuran videonya bila sisi pendeknya [side] piksel. Encoder hanya menerima bilangan genap.
    pub fn pixels(self, side: u32) -> (u32, u32) { let (w, h) = self.canvas(); let least = w.min(h); ((w * side / least) & !1, (h * side / least) & !1) }
}
