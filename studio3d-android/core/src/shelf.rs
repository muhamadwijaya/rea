//! Gudang benda 3D: mencari model gratis berlisensi bebas menurut nama bendanya, lalu mengunduh yang dipilih.
use crate::base::*;
use crate::mesh;
use crate::net::{encode, query, Net, Req};
use serde_json::Value;
use std::path::{Path, PathBuf};

/// Satu calon benda. credit kosong bila lisensinya tidak meminta nama pembuat disebut.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Find { pub id: String, pub title: String, pub about: String, pub glb: String, pub thumb: String, pub credit: String }

pub struct Shelf { pub net: Net, pub gate: String, pub assets: String, pub dir: PathBuf }

/// Koleksi yang gayanya cocok dan bebas dipakai. Pindaian produk bermerek dan pemandangan peta sengaja tidak ikut.
const PACKS: [&str; 5] = ["google-poly-glb", "kenney-glb", "quaternius-glb", "nasa-3d-glb", "objaverse-clean-glb"];
const TRIANGLES: i64 = 120_000;
const KEEP: usize = 300;

fn words(t: &str) -> Vec<String> {
    t.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty() && !["a", "an", "the", "of", "in", "with", "and", "model", "3d"].contains(w))
        .map(|w| if w.len() > 3 && w.ends_with('s') && !w.ends_with("ss") { w[..w.len() - 1].to_string() } else { w.to_string() }).collect()
}
/// Kecocokan nama: None bila tidak ada kata yang sama, makin besar makin pas. 0 berarti sama persis.
pub fn fits(want: &str, title: &str) -> Option<i32> {
    let (want, title) = (words(want), words(title));
    let hit = want.iter().filter(|w| title.contains(w)).count();
    if hit == 0 || hit * 2 < want.len() { return None }
    Some(-((want.len() - hit) as i32 * 10 + (title.len() as i32 - hit as i32).max(0)))
}
/// Boleh dipakai tanpa ada yang melihat gambarnya: semua kata cocok dan hampir tidak ada kata tambahan.
pub fn sure(want: &str, title: &str) -> bool { fits(want, title).is_some_and(|s| s >= -1) }

impl Shelf {
    /// Calon terbaik untuk satu benda, paling banyak lima. Kosong bila tidak ada yang namanya cocok atau internet bermasalah.
    pub fn search(&self, want: &str) -> Vec<Find> {
        let want = want.trim();
        if words(want).is_empty() { return vec![] }
        let (a, b) = std::thread::scope(|t| { let a = t.spawn(|| self.from_gate(want)); let b = self.from_assets(want); (a.join().unwrap_or_default(), b) });
        let mut all: Vec<(i32, Find)> = a.into_iter().chain(b).filter_map(|f| Some((fits(want, &f.title)?, f))).collect();
        all.sort_by_key(|(s, _)| -s);
        all.into_iter().map(|x| x.1).take(5).collect()
    }

    /// Gudang gratis membatasi permintaan beruntun; setelah jeda singkat biasanya diterima.
    fn ask(&self, url: String) -> Option<Value> {
        for wait in [2_000, 5_000, 0] {
            match self.net.raw(Req::get(url.as_str())) { Ok(r) if (200..300).contains(&r.code) => return Some(r.json), Ok(r) if r.code != 429 && r.code < 500 => return None, _ => sleep(wait) }
        }
        None
    }

    fn from_gate(&self, want: &str) -> Vec<Find> {
        let q = query(&[("q", want), ("glb_only", "true"), ("no_share_alike", "true"), ("limit", "30")]);
        let Some(r) = self.ask(format!("{}/api/search?{q}", self.gate)) else { return vec![] };
        let mut found: Vec<(i32, String)> = r["results"].items().iter().filter(|x| PACKS.iter().any(|p| x["source"] == *p) && (1..=TRIANGLES).contains(&x["triangles"].long()))
            .filter_map(|x| Some((fits(want, &x["title"].text()?)?, x["id"].text()?))).collect();
        found.sort_by_key(|x| -x.0); found.truncate(4);
        std::thread::scope(|t| found.iter().map(|(_, id)| t.spawn(move || self.detail(id))).collect::<Vec<_>>().into_iter().filter_map(|h| h.join().ok()?).collect())
    }
    fn detail(&self, id: &str) -> Option<Find> {
        let r = self.ask(format!("{}/api/asset/{}", self.gate, id.split('/').map(encode).collect::<Vec<_>>().join("/")))?;
        // "engine" adalah berkas tanpa kompresi khusus; hanya itu yang pasti bisa dibuka mesin render.
        let glb = r["tiers"]["engine"]["url"].text().or_else(|| if r["needs"].items().is_empty() { r["glb_url"].text() } else { None })?;
        let credit = if r["credit_needed"] == true { r["credit"].text()?.split(". Via").next()?.trim().to_string() } else { String::new() };
        Some(Find { id: id.into(), title: r["title"].text()?, about: String::new(), glb, thumb: r["thumbnail"].text().unwrap_or_default(), credit })
    }

    fn from_assets(&self, want: &str) -> Vec<Find> {
        let Some(r) = self.ask(format!("{}/api/v1/assets?{}", self.assets, query(&[("q", want), ("sort", "relevance"), ("limit", "12")]))) else { return vec![] };
        r["data"].items().iter().filter(|x| x["category"]["slug"] != "environments" && x["license"]["attributionRequired"] != true && (1..=TRIANGLES).contains(&x["stats"]["triangles"].long()))
            .filter(|x| readable(&x["stats"]["extensionsUsed"]))
            // Judulnya "Benda (Nama Paket)"; nama paket bukan bagian dari bendanya.
            .filter_map(|x| Some(Find { id: format!("3dassets:{}", x["id"].text()?), title: x["title"].text()?.split(" (").next()?.into(), about: take(&x["summary"].text().unwrap_or_default(), 160), glb: x["cdnUrl"].text()?, thumb: x["thumbnailUrl"].text().unwrap_or_default(), credit: String::new() }))
            .filter(|f| fits(want, &f.title).is_some()).take(3).collect()
    }

    /// Gambar kecil calon, untuk dilihat AI yang memilih.
    pub fn picture(&self, f: &Find) -> Option<Vec<u8>> {
        if f.thumb.is_empty() { return None }
        let to = self.place(f, "webp");
        if !to.exists() { self.bring(&f.thumb, &to, 2 << 20).ok()?; }
        std::fs::read(to).ok().filter(|b| crate::gemini::picture_type(b).is_some())
    }
    /// Mengunduh modelnya; yang sudah pernah dipakai diambil dari ponsel.
    pub fn fetch(&self, f: &Find) -> Res<PathBuf> {
        let to = self.place(f, "glb");
        if !to.exists() { self.tidy(); self.bring(&f.glb, &to, 25 << 20)?; }
        if mesh::usable(&to) && mesh::extensions(&to).is_some_and(|e| readable(&e)) { return Ok(to) }
        let _ = std::fs::remove_file(&to);
        Err(fail(format!("Model {} tidak bisa dipakai", f.title)))
    }
    fn place(&self, f: &Find, ext: &str) -> PathBuf { self.dir.join(format!("{}.{ext}", &crate::social::hex_sha256(&f.id)[..24])) }
    fn bring(&self, url: &str, to: &Path, most: u64) -> Res<()> {
        if !url.starts_with("https://") && !url.starts_with("http://127.0.0.1") { return Err(refused("Alamat model tidak aman")) }
        std::fs::create_dir_all(&self.dir)?;
        // Dua channel bisa mengambil benda yang sama pada saat yang sama.
        let part = to.with_extension(format!("{}.part", random_hex(4)));
        let get = || self.net.download(url, &part, "Model 3D", &|_| ensure(std::fs::metadata(&part).map_or(0, |m| m.len()) <= most, "Model terlalu besar"));
        let got = get().or_else(|e| if e.text.contains("429") { sleep(4_000); get() } else { Err(e) });
        let done = got.and_then(|_| {
            if let Some(b) = mesh::true_bounds(&std::fs::read(&part)?) { std::fs::write(&part, b)? }
            Ok(std::fs::rename(&part, to)?)
        });
        let _ = std::fs::remove_file(part);
        done
    }
    /// Berkas terlama dibuang supaya gudang tidak memenuhi ponsel.
    fn tidy(&self) {
        let mut all: Vec<_> = std::fs::read_dir(&self.dir).into_iter().flatten().flatten().filter_map(|f| Some((f.metadata().ok()?.modified().ok()?, f.path()))).collect();
        if all.len() <= KEEP * 2 { return }
        all.sort();
        for (_, f) in all.iter().take(all.len() - KEEP) { let _ = std::fs::remove_file(f); }
    }
}

/// Mesin render membuka kuantisasi dan bahan umum; tekstur WebP serta geometri terkompresi tidak.
pub fn readable(extensions: &Value) -> bool { !extensions.items().iter().any(|e| e.text().is_some_and(|e| ["EXT_texture_webp", "EXT_texture_avif", "KHR_texture_basisu", "EXT_meshopt_compression", "KHR_meshopt_compression", "KHR_draco_mesh_compression"].contains(&e.as_str()))) }
