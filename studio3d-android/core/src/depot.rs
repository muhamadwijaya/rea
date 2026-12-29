//! Gudang aset milik pemilik: tautan unduhan, repositori GitHub, atau berkas dari ponsel yang berisi model, material, dan gambar partikel.
//! Isinya didaftar sekali, lalu diunduh satu per satu saat tim membutuhkannya.
use crate::base::*;
use crate::model::{Asset, AssetPart};
use crate::net::{encode, query, Net, Req};
use crate::shelf::{fits, readable, Find};
use crate::library::Counted;
use crate::{library, mesh, usdz};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::cell::Cell;
use std::collections::{BTreeMap, HashMap};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::SystemTime;

/// Satu isi aset. path: jalurnya di sumbernya, url: tempat mengunduhnya, kosong bila berkasnya sudah di ponsel.
/// near: berkas pendamping (jalur relatif dan alamatnya), untuk glTF yang datanya terpisah.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Piece {
    pub name: String, pub kind: AssetPart, pub path: String, pub url: String, #[serde(skip_serializing_if = "Vec::is_empty")] pub near: Vec<(String, String)>,
    /// Keterangan dan gambar kecilnya bila sumbernya punya.
    #[serde(skip_serializing_if = "String::is_empty")] pub about: String, #[serde(skip_serializing_if = "String::is_empty")] pub thumb: String,
}

pub struct Depot { pub net: Net, pub api: String, pub raw: String, pub pack: String, pub haven: String, pub cg: String, pub dir: PathBuf }

/// Satu berkas paling besar, satu arsip paling besar, dan isi yang didaftar per aset.
const FILE: u64 = 45 << 20;
const PACK: u64 = 150 << 20;
const MANY: usize = 20_000;
/// Model yang sudah diunduh disimpan sampai sebanyak ini; yang paling lama tidak dipakai dibuang dulu dan diunduh lagi bila perlu.
const KEPT: u64 = 1500 << 20;
/// Ruang ponsel yang selalu disisakan.
const ROOM: u64 = 1 << 30;
/// Isi CC0-Public-Domain-Models saat aplikasi ini dibuat: nama paket lalu nama modelnya. Repositorinya terlalu besar untuk didaftar utuh lewat API GitHub.
const PUBLIC: &str = "Papyszoo/CC0-Public-Domain-Models";
const PACKED: &str = include_str!("../data/gudang/papyszoo.txt");
/// Sisi gambar material dan partikel setelah dikecilkan; lebih dari ini tidak terlihat bedanya di video.
const SIDE: u32 = 1024;
const SPRITE: u32 = 256;

fn last(p: &str) -> &str { p.split(['?', '#']).next().unwrap_or("").trim_end_matches('/').rsplit('/').next().unwrap_or("") }
fn end(p: &str) -> String { last(p).rsplit_once('.').map(|x| x.1.to_lowercase()).unwrap_or_default() }
/// "SM_WoodenChair-02.glb" menjadi "sm wooden chair".
pub fn title(path: &str) -> String {
    let t = last(path); let t = t.rsplit_once('.').map_or(t, |x| x.0); let mut out = String::new(); let mut before = ' ';
    for c in crate::net::decode(t).chars() {
        let c = if c.is_alphabetic() { c } else { ' ' };
        if c.is_uppercase() && before.is_lowercase() { out.push(' ') }
        out.extend(c.to_lowercase()); before = c
    }
    out.split_whitespace().filter(|w| w.len() > 1 && !["glb", "gltf", "jpg", "png", "color", "basecolor", "diffuse", "diff", "albedo", "col"].contains(w)).collect::<Vec<_>>().join(" ")
}
fn media(url: &str) -> String { url.replacen("://raw.githubusercontent.com/", "://media.githubusercontent.com/media/", 1) }
/// Nama tanpa penanda versi kasar: "kursi_lod2" dan "kursi_far" menjadi "kursi". None untuk yang memang utuh.
fn coarse(bare: &str) -> Option<&str> { let low = bare.to_ascii_lowercase(); if low.ends_with("_far") { return Some(&bare[..bare.len() - 4]) } let i = low.rfind("_lod")?; let n = &low[i + 4..]; (!n.is_empty() && n != "0" && n.bytes().all(|c| c.is_ascii_digit())).then(|| &bare[..i]) }
/// Nama yang memberi tahu isinya; berkas bernama "scene.gltf" memakai nama foldernya.
fn named(path: &str) -> String {
    let own = title(path); if !["", "scene", "model", "source", "textured", "untitled", "index"].contains(&own.as_str()) { return own }
    let up: Vec<&str> = path.split('/').rev().skip(1).filter(|d| !["glTF", "gltf", "glTF-Binary", "glTF-Embedded", "source", "models", "."].contains(d)).collect(); up.first().map(|d| title(&format!("{d}.x"))).filter(|t| !t.is_empty()).unwrap_or(own)
}
const SPRITES: [&str; 26] = ["particle", "sprite", "smoke", "fire", "flame", "spark", "flare", "glow", "star", "bubble", "snow", "rain", "splash", "dust", "explosion", "muzzle", "magic", "light", "lightning", "fog", "cloud", "leaf", "petal", "circle", "trace", "twirl"];
/// Jenis isi menurut namanya; None untuk berkas yang tidak dipakai, termasuk peta kasar, normal, dan gambar pratinjau.
fn kind(path: &str) -> Option<AssetPart> {
    let low = path.to_lowercase();
    match end(path).as_str() {
        "glb" | "gltf" | "usdz" => Some(AssetPart::MODEL),
        "png" | "jpg" | "jpeg" => {
            if ["normal", "nrm", "_nor", "rough", "metal", "_ao", "ambientocclusion", "displace", "height", "_disp", "_arm", "orm", "preview", "sample", "screenshot", "thumb", "icon", "logo", "banner", "opacity", "cover"].iter().any(|w| low.contains(w)) { return None }
            let words = title(path);
            if low.ends_with("png") && (low.contains("particle") || words.split(' ').any(|w| SPRITES.contains(&w))) { return Some(AssetPart::PARTICLE) }
            if ["color", "albedo", "diff", "basecolor", "texture", "material"].iter().any(|w| low.contains(w)) { Some(AssetPart::MATERIAL) } else { None }
        }
        _ => None,
    }
}
/// Model yang sama dalam beberapa format cukup sekali; GLB didahulukan karena paling mudah dibuka.
fn tidy(mut all: Vec<Piece>) -> Vec<Piece> {
    let rank = |p: &Piece| match end(&p.path).as_str() { "glb" => 0, "gltf" => 1, _ => 2 };
    all.sort_by(|a, b| (&a.name, a.kind.name(), rank(a), a.path.len()).cmp(&(&b.name, b.kind.name(), rank(b), b.path.len())));
    // Model bernama sama dari paket berbeda bisa dipilih lewat gambarnya.
    all.dedup_by(|b, a| a.name == b.name && a.kind == b.kind && (a.kind != AssetPart::MODEL || a.about == b.about));
    all.retain(|p| !p.name.is_empty()); all.truncate(MANY); all
}

fn picture(b: &[u8], side: u32, clear: bool) -> Res<Vec<u8>> {
    let img = image::load_from_memory(b).map_err(|e| fail(format!("Gambar tidak bisa dibuka: {e}")))?;
    let img = if img.width().max(img.height()) > side { img.resize(side, side, image::imageops::FilterType::Triangle) } else { img };
    let mut out = std::io::Cursor::new(vec![]);
    if clear { img.to_rgba8().write_to(&mut out, image::ImageFormat::Png) } else { img.to_rgb8().write_to(&mut out, image::ImageFormat::Jpeg) }.map_err(|e| fail(format!("Gambar tidak bisa disimpan: {e}")))?;
    Ok(out.into_inner())
}

/// Membaca katalog JSON: tiap benda yang punya nama dan alamat unduhan GLB. Yang lisensinya disebut dan tidak bebas dilewati.
fn catalog(v: &Value, deep: usize, out: &mut Vec<Piece>) {
    if deep > 5 || out.len() >= MANY { return }
    if let Value::Array(a) = v { for x in a { catalog(x, deep + 1, out) } return }
    let Some(o) = v.as_object() else { return };
    let link = |x: &Value| x.as_str().filter(|u| u.starts_with("https://") && u.len() < 600).map(String::from);
    let of = |keys: &[&str]| keys.iter().find_map(|k| o.iter().find(|(n, _)| n.to_lowercase().replace('_', "") == *k).and_then(|(_, x)| x.as_str()).map(str::trim).filter(|t| !t.is_empty()).map(String::from));
    let glb = o.iter().find_map(|(k, x)| link(x).filter(|u| end(u) == "glb" || k.to_lowercase().starts_with("glb")));
    if let (Some(url), Some(name)) = (glb, of(&["name", "title", "slug"])) {
        if of(&["license", "licence"]).is_some_and(|l| { let l = l.to_lowercase(); !["cc0", "public domain", "mit", "cc-by-4", "cc by 4"].iter().any(|w| l.contains(w)) }) { return }
        let name = title(&format!("{name}.x")); if name.is_empty() { return }
        let id = of(&["slug", "id"]).unwrap_or_else(|| name.clone()); let id: String = id.chars().map(|c| if c.is_ascii_alphanumeric() || c == '-' { c } else { '-' }).collect();
        let thumb = ["imageurl", "thumbnailurl", "thumbnail", "thumb", "previewurl", "preview"].iter().find_map(|k| of(&[k])).filter(|u| u.starts_with("https://")).unwrap_or_default();
        out.push(Piece { name, kind: AssetPart::MODEL, path: format!("{}.glb", take(&id, 80)), url, about: take(&of(&["description", "summary"]).unwrap_or_default(), 140), thumb, near: vec![] });
        return
    }
    for x in o.values() { catalog(x, deep + 1, out) }
}

/// Menyatukan glTF beserta data dan gambarnya menjadi satu GLB. [get] membuka berkas menurut jalur relatifnya.
pub fn bundle(text: &[u8], get: &dyn Fn(&str) -> Res<Vec<u8>>) -> Res<Vec<u8>> {
    use base64::Engine;
    let mut j: Value = serde_json::from_slice(text)?; let mut bin: Vec<u8> = vec![];
    let load = |uri: &str| -> Res<Vec<u8>> { match uri.strip_prefix("data:") { Some(d) => base64::engine::general_purpose::STANDARD.decode(d.split_once(',').map_or("", |x| x.1)).map_err(|_| fail("Data di dalam model rusak")), None => get(&crate::net::decode(uri)) } };
    let mut starts = vec![];
    for b in j["buffers"].items() { while bin.len() % 4 != 0 { bin.push(0) } starts.push(bin.len()); bin.extend(load(&b["uri"].text().ok_or_else(|| fail("Data model tidak lengkap"))?)?) }
    for v in j["bufferViews"].as_array_mut().into_iter().flatten() { let at = v["byteOffset"].long() as usize + *starts.get(v["buffer"].long() as usize).ok_or_else(|| fail("Data model tidak lengkap"))?; v["buffer"] = json!(0); v["byteOffset"] = json!(at) }
    let mut views = j["bufferViews"].items().to_vec();
    for i in j["images"].as_array_mut().into_iter().flatten() {
        let Some(uri) = i["uri"].text() else { continue };
        let b = picture(&load(&uri)?, SIDE, end(&uri) == "png")?; while bin.len() % 4 != 0 { bin.push(0) }
        views.push(json!({"buffer": 0, "byteOffset": bin.len(), "byteLength": b.len()}));
        *i = json!({"bufferView": views.len() - 1, "mimeType": if b.starts_with(b"\x89PNG") { "image/png" } else { "image/jpeg" }}); bin.extend(b);
    }
    j["bufferViews"] = json!(views); j["buffers"] = json!([{"byteLength": bin.len()}]);
    ensure(bin.len() as u64 <= FILE, "Model terlalu besar")?;
    Ok(mesh::pack(&j.to_string(), &bin))
}

impl Depot {
    fn home(&self, id: &str) -> PathBuf { self.dir.join(id) }
    /// Daftar isi satu aset. Yang sudah dibaca diingat, karena gudang besar berisi puluhan ribu nama.
    fn list(&self, id: &str) -> Arc<Vec<Piece>> {
        static READ: Mutex<BTreeMap<PathBuf, (SystemTime, Arc<Vec<Piece>>)>> = Mutex::new(BTreeMap::new());
        let f = self.home(id).join("isi.json"); let Ok(at) = std::fs::metadata(&f).and_then(|m| m.modified()) else { return Default::default() };
        let mut read = READ.lock().unwrap_or_else(|e| e.into_inner());
        if let Some((t, v)) = read.get(&f) { if *t == at { return v.clone() } }
        let v: Arc<Vec<Piece>> = Arc::new(std::fs::read(&f).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default());
        read.retain(|p, _| p.exists()); read.insert(f, (at, v.clone())); v
    }
    /// Mendaftar ulang repositori yang sama. Model yang sudah pernah diunduh tetap tersimpan.
    pub fn renew(&self, a: &Asset) -> Res<Asset> {
        let new = self.keep_in(a.id.clone(), &a.url, &a.note, self.repository(&a.url))?;
        // Lewat arsip lisensinya tidak terbaca; yang lama tetap berlaku.
        let blind = new.license.is_empty(); Ok(Asset { at: a.at, used: a.used, auto: a.auto, license: if blind { a.license.clone() } else { new.license.clone() }, credit: if blind { a.credit.clone() } else { new.credit.clone() }, ..new })
    }

    /// Membaca isi satu tautan dan mencatat daftarnya. Yang dikembalikan ikut tersimpan di data perusahaan.
    pub fn open(&self, link: &str, note: &str) -> Res<Asset> {
        let link = link.trim(); let host = crate::net::host(link).trim_start_matches("www.").to_lowercase();
        ensure(link.starts_with("https://") || link.starts_with("http://127.0.0.1"), "Tempel tautan lengkap yang diawali https://")?;
        let id = random_hex(8);
        let made = if host == "github.com" && !link.contains("/releases/") && !link.contains("/raw/") && !link.contains("/archive/") { self.repository(link) }
            else if host == "polyhaven.com" { self.polyhaven(link) }
            else if host == "ambientcg.com" && !link.contains("get?file=") { let one = link.split("id=").nth(1).unwrap_or(last(link)).split('&').next().unwrap_or("").to_string(); ensure(!one.is_empty() && one.chars().all(|c| c.is_ascii_alphanumeric()), "Buka satu material di ambientCG dulu, lalu tempel tautannya")?; self.grab(&id, &format!("{}/get?file={one}_1K-JPG.zip", self.cg), "zip").map(|p| (one, "CC0-1.0".into(), String::new(), p)) }
            else { let e = link.split("file=").nth(1).map_or_else(|| end(link), end); if ["glb", "gltf", "usdz", "zip", "png", "jpg", "jpeg"].contains(&e.as_str()) { self.grab(&id, link, &e).map(|p| (named(last(link)), String::new(), String::new(), p)) } else { self.page(&id, link) } };
        self.keep(id, link, note, made)
    }
    /// Berkas yang dipilih pemilik dari ponselnya. Berkas aslinya disalin lebih dulu oleh pemanggil dan dihapus di sini.
    pub fn import(&self, file: &Path, name: &str, note: &str) -> Res<Asset> {
        let id = random_hex(8); let e = end(name);
        let made = self.take_in(&id, file, name, &e).map(|p| (named(name), String::new(), String::new(), p));
        let _ = std::fs::remove_file(file);
        self.keep(id, "", note, made)
    }
    fn keep(&self, id: String, url: &str, note: &str, made: Res<(String, String, String, Vec<Piece>)>) -> Res<Asset> {
        let done = self.keep_in(id.clone(), url, note, made); if done.is_err() { self.remove(&id) } done
    }
    fn keep_in(&self, id: String, url: &str, note: &str, made: Res<(String, String, String, Vec<Piece>)>) -> Res<Asset> {
        made.and_then(|(title, license, credit, all)| {
            let all = tidy(all); if all.is_empty() { return Err(fail("Tidak ada model GLB, glTF, USDZ, material, atau gambar partikel di sana")) }
            std::fs::create_dir_all(self.home(&id))?; std::fs::write(self.home(&id).join("isi.json"), serde_json::to_vec(&all)?)?;
            let n = |k: AssetPart| all.iter().filter(|p| p.kind == k).count() as i64;
            let some = AssetPart::ALL.iter().flat_map(|k| all.iter().filter(move |p| p.kind == *k).take(8)).map(|p| p.name.clone()).collect();
            Ok(Asset { id: id.clone(), url: url.into(), title: take(&title, 80), note: take(note.trim(), 300), license, credit, models: n(AssetPart::MODEL), materials: n(AssetPart::MATERIAL), particles: n(AssetPart::PARTICLE), some, ..Default::default() })
        })
    }
    /// Membuang sisa unduhan yang terputus, dan model lama bila simpanannya melewati batas.
    pub fn tidy(&self) { self.scraps(); self.trim(KEPT) }
    pub fn trim(&self, most: u64) {
        let mut all: Vec<(SystemTime, u64, PathBuf)> = std::fs::read_dir(&self.dir).into_iter().flatten().flatten().flat_map(|d| std::fs::read_dir(d.path()).into_iter().flatten().flatten())
            .filter(|f| f.file_name().to_string_lossy().starts_with("siap-")).filter_map(|f| { let m = f.metadata().ok()?; Some((m.modified().ok()?, m.len(), f.path())) }).collect();
        all.sort(); let mut total: u64 = all.iter().map(|x| x.1).sum(); let free = crate::sandbox::free_space(&self.dir); let mut short = if free == 0 { 0 } else { ROOM.saturating_sub(free) };
        for (_, n, f) in all { if total <= most && short == 0 { break } if std::fs::remove_file(f).is_ok() { total -= n; short = short.saturating_sub(n) } }
    }
    fn scraps(&self) { for f in std::fs::read_dir(&self.dir).into_iter().flatten().flatten() { if f.path().extension().is_some_and(|e| e == "unduh") { let _ = std::fs::remove_file(f.path()); } } }
    pub fn remove(&self, id: &str) { if !id.is_empty() && id.chars().all(|c| c.is_ascii_hexdigit()) { let _ = std::fs::remove_dir_all(self.home(id)); } }

    fn repository(&self, link: &str) -> Res<(String, String, String, Vec<Piece>)> {
        let (owner, name, branch, path) = library::place(link)?; let home = format!("{owner}/{name}");
        let known = home.eq_ignore_ascii_case(PUBLIC); if known && path.is_empty() { return Ok(self.public()) }
        let (files, license) = match self.tree(&home, &branch) { Ok(x) => x, Err(e) if e.kind == Kind::Later => self.archive(&home, &branch)?, Err(e) => return Err(e) };
        let at = |p: &str| format!("{}/{home}/{}/{}", self.raw, encode(&branch), p.split('/').map(encode).collect::<Vec<_>>().join("/"));
        let bare = |p: &str| { let t = p.rsplit_once('.').map_or(p, |x| x.0); t.strip_suffix("_thumbnail").or(t.strip_suffix("-thumbnail")).unwrap_or(t).to_string() };
        let inside: Vec<&String> = files.iter().filter(|f| path.is_empty() || **f == path || f.starts_with(&format!("{path}/"))).collect();
        let shapes: std::collections::HashSet<String> = inside.iter().filter(|f| kind(f) == Some(AssetPart::MODEL)).map(|f| bare(f)).collect();
        // Gambar di sebelah model dengan nama yang sama adalah fotonya, bukan bahan.
        let shots: HashMap<String, &String> = inside.iter().filter(|f| ["png", "jpg", "jpeg", "webp"].contains(&end(f).as_str()) && shapes.contains(&bare(f))).map(|f| (bare(f), *f)).collect();
        // Versi kasar untuk jarak jauh dilewati bila versi utuhnya ada.
        let names: std::collections::HashSet<&str> = shapes.iter().map(|s| last(s)).collect(); let spare = |f: &str| coarse(&bare(f)).is_some_and(|b| names.contains(last(b)) || names.contains(format!("{}_lod0", last(b)).as_str()));
        let mut all: Vec<Piece> = inside.iter().filter(|f| !spare(f)).filter(|f| end(f) == "gltf" || end(f) == "glb" || !shapes.contains(&bare(f))).filter_map(|p| Some(Piece { name: named(p), kind: kind(p)?, path: p.to_string(), url: at(p), thumb: shots.get(&bare(p)).map(|f| at(f)).unwrap_or_default(), ..Default::default() })).collect();
        // Gudang besar biasanya menaruh modelnya di tempat lain dan hanya menyimpan katalognya di GitHub.
        if shapes.len() < 50 {
            let lists = inside.iter().filter(|f| end(f) == "json" && !["package", "tsconfig", "lock", "gltf", "manifest", "schema", "settings"].iter().any(|w| last(f).to_lowercase().contains(w))).take(30);
            for f in lists { if let Some(v) = self.bring(&at(f)).ok().and_then(|b| serde_json::from_slice::<Value>(&b).ok()) { catalog(&v, 0, &mut all) } }
        }
        Ok((name, license.clone(), format!("{home} di GitHub{}", if license.is_empty() { String::new() } else { format!(" ({license})") }), all))
    }
    fn public(&self) -> (String, String, String, Vec<Piece>) {
        let all = PACKED.lines().flat_map(|l| { let mut w = l.split(' '); let pack = w.next().unwrap_or(""); w.map(move |m| (pack, m)) }).map(|(pack, m)| {
            let path = format!("packs/{pack}/models/{m}/{m}.glb"); let url = format!("{}/{PUBLIC}/HEAD/{path}", self.raw);
            Piece { name: title(&path), kind: AssetPart::MODEL, thumb: format!("{}.png", url.trim_end_matches(".glb")), about: format!("paket {}", pack.replace('-', " ")), path, url, near: vec![] }
        }).collect();
        ("CC0 Public Domain Models".into(), "CC0-1.0".into(), String::new(), all)
    }
    /// Daftar berkas lewat API GitHub. Jatahnya dipakai bersama satu alamat internet, jadi habisnya bukan akhir cerita.
    fn tree(&self, home: &str, branch: &str) -> Res<(Vec<String>, String)> {
        let ask = |p: String| -> Res<Value> { let r = self.net.raw(Req::get(format!("{}{p}", self.api)).header("Accept", "application/vnd.github+json"))?; match r.code { 200 => Ok(r.json), 404 => Err(fail("Repositori itu tidak ditemukan atau privat")), _ => Err(later("GitHub sedang membatasi")) } };
        let t = ask(format!("/repos/{home}/git/trees/{}?recursive=1", encode(branch)))?;
        let license = ask(format!("/repos/{home}")).ok().and_then(|v| v["license"]["spdx_id"].text()).filter(|l| l != "NOASSERTION").unwrap_or_default();
        Ok((t["tree"].items().iter().filter(|x| x["type"] == "blob" && x["size"].long() as u64 <= FILE).filter_map(|x| x["path"].text()).collect(), license))
    }
    /// Tanpa jatah API: nama berkasnya dibaca dari arsip repositori.
    fn archive(&self, home: &str, branch: &str) -> Res<(Vec<String>, String)> {
        let (code, body) = self.net.stream(&format!("{}/{home}/tar.gz/{}", self.pack, encode(branch)))?;
        if code != 200 { return Err(if code == 404 { fail("Repositori itu tidak ditemukan atau privat") } else { later(format!("Arsip repositori belum bisa diambil: HTTP {code}")) }) }
        let seen = Cell::new(0u64); let mut tar = tar::Archive::new(flate2::read::GzDecoder::new(Counted(body.take(PACK), &seen))); let mut files = vec![];
        let mut scan = || -> std::io::Result<()> { for e in tar.entries()? { let e = e?; if e.header().entry_type().is_file() && e.size() <= FILE { files.push(String::from_utf8_lossy(&e.path_bytes()).split_once('/').map(|x| x.1.to_string()).unwrap_or_default()) } } Ok(()) };
        if scan().is_err() && seen.get() < PACK { return Err(unknown("Unduhan repositori terputus. Coba lagi")) }
        Ok((files, String::new()))
    }
    /// Model dan material Poly Haven punya daftar berkas resmi; dipakai ukuran 1K.
    fn polyhaven(&self, link: &str) -> Res<(String, String, String, Vec<Piece>)> {
        let id = last(link); ensure(link.contains("/a/") && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '_'), "Buka satu aset di Poly Haven dulu, lalu tempel tautannya")?;
        let r = self.net.raw(Req::get(format!("{}/files/{id}", self.haven)))?; if r.code != 200 { return Err(fail("Aset itu tidak ditemukan di Poly Haven")) }
        let g = &r.json["gltf"]["1k"]["gltf"]; let name = title(&format!("{id}.x"));
        let all = if let Some(url) = g["url"].text() {
            let near = g["include"].as_object().into_iter().flatten().filter_map(|(k, v)| Some((k.clone(), v["url"].text()?))).collect();
            // Material datar juga ditawarkan sebagai glTF berupa bola contoh; yang dipakai gambarnya.
            if r.json["blend"].is_object() && r.json["Displacement"].is_object() && r.json["AO"].is_object() { self.flat(&r.json, &name) } else { vec![Piece { name: name.clone(), kind: AssetPart::MODEL, path: format!("{id}.gltf"), url, near, ..Default::default() }] }
        } else { self.flat(&r.json, &name) };
        Ok((name, "CC0-1.0".into(), String::new(), all))
    }
    fn flat(&self, v: &Value, name: &str) -> Vec<Piece> { v["Diffuse"]["1k"]["jpg"]["url"].text().map(|url| Piece { name: name.into(), kind: AssetPart::MATERIAL, path: format!("{name}.jpg"), url, ..Default::default() }).into_iter().collect() }

    /// Halaman biasa: tautan unduhan langsung yang tertulis di dalamnya.
    fn page(&self, id: &str, link: &str) -> Res<(String, String, String, Vec<Piece>)> {
        const HOW: &str = "Situs itu tidak membuka unduhannya untuk aplikasi. Unduh berkas GLB, glTF, atau ZIP-nya lewat peramban, lalu pilih Tambah berkas";
        let r = self.net.raw(Req::get(link)).map_err(|_| fail(HOW))?; if r.code != 200 { return Err(fail(HOW)) }
        let base = { let p = link.split(['?', '#']).next().unwrap_or(link); let root = p.match_indices('/').nth(2).map_or(p.len(), |x| x.0); (p[..root].to_string(), if p.len() > root { p[..p.rfind('/').unwrap_or(root)].to_string() } else { p.to_string() }) };
        let mut found: Vec<String> = vec![];
        for t in r.body.split(['"', '\'', '(', ')', ' ', '<', '>', '\\']) {
            if t.len() > 600 || !["glb", "gltf", "zip"].contains(&end(t).as_str()) { continue }
            let t = t.replace("&amp;", "&"); let u = if t.starts_with("https://") { t } else if t.starts_with("//") { format!("https:{t}") } else if t.contains("://") { continue } else if t.starts_with('/') { format!("{}{t}", base.0) } else { format!("{}/{t}", base.1) };
            if !found.contains(&u) { found.push(u) }
        }
        let name = crate::film::readable_page(&r.body).0; let mut all: Vec<Piece> = found.iter().filter(|u| end(u) != "zip").map(|u| Piece { name: named(u), kind: AssetPart::MODEL, path: last(u).into(), url: u.clone(), ..Default::default() }).collect();
        if all.is_empty() { if let Some(z) = found.iter().find(|u| end(u) == "zip") { all = self.grab(id, z, "zip")? } }
        if all.is_empty() { return Err(fail(HOW)) }
        Ok((if name.is_empty() { crate::net::host(link) } else { name }, String::new(), crate::net::host(link), all))
    }

    fn grab(&self, id: &str, url: &str, ext: &str) -> Res<Vec<Piece>> {
        std::fs::create_dir_all(&self.dir)?; let part = self.dir.join(format!("{}.unduh", random_hex(6)));
        // glTF tunggal tetap diunduh saat dipakai, karena data pendampingnya dicari di sebelah alamatnya.
        if ext == "gltf" { return Ok(vec![Piece { name: named(last(url)), kind: AssetPart::MODEL, path: last(url).into(), url: url.into(), ..Default::default() }]) }
        let got = self.net.download(url, &part, "Aset 3D", &|_| ensure(std::fs::metadata(&part).map_or(0, |m| m.len()) <= PACK, "Berkasnya lebih dari 150 MB")).and_then(|_| self.take_in(id, &part, &if last(url).contains(&format!(".{ext}")) { last(url).to_string() } else { format!("{}.{ext}", url.split("file=").nth(1).map_or("aset", |f| f.split('.').next().unwrap_or("aset"))) }, ext));
        let _ = std::fs::remove_file(part); got
    }
    /// Menyimpan satu berkas atau isi sebuah ZIP ke folder asetnya.
    fn take_in(&self, id: &str, file: &Path, name: &str, ext: &str) -> Res<Vec<Piece>> {
        let to = self.home(id).join("berkas"); std::fs::create_dir_all(&to)?;
        if ext != "zip" {
            let k = kind(name).or(if ["png", "jpg", "jpeg"].contains(&ext) { Some(if ext == "png" { AssetPart::PARTICLE } else { AssetPart::MATERIAL }) } else { None }).ok_or_else(|| fail("Berkas ini tidak dikenal. Pakai GLB, glTF, USDZ, ZIP, PNG, atau JPG"))?;
            if end(name) == "gltf" { std::fs::write(to.join("1.glb"), bundle(&std::fs::read(file)?, &|p| Err(fail(format!("glTF ini butuh berkas {p}. Masukkan ZIP lengkapnya"))))?)? } else { std::fs::copy(file, to.join(format!("1.{ext}")))?; }
            return Ok(vec![Piece { name: named(name), kind: k, path: format!("1.{}", if ext == "gltf" { "glb" } else { ext }), ..Default::default() }]);
        }
        let bad = |e: zip::result::ZipError| fail(format!("Arsip ZIP tidak bisa dibuka: {e}"));
        let mut z = zip::ZipArchive::new(std::fs::File::open(file)?).map_err(bad)?; let odd = |n: &str| n.starts_with('/') || n.split('/').any(|x| x == "..") || n.contains("__MACOSX");
        let names: Vec<String> = z.file_names().map(|n| n.replace('\\', "/")).filter(|n| !odd(n)).collect();
        // Data pendamping glTF ikut disimpan selama ada glTF di dalamnya.
        let gltf = names.iter().any(|n| end(n) == "gltf") && !names.iter().any(|n| end(n) == "glb"); let (mut all, mut size) = (vec![], 0u64);
        for i in 0..z.len() {
            let mut e = z.by_index(i).map_err(bad)?; let n = e.name().replace('\\', "/");
            if e.is_dir() || odd(&n) || e.size() > FILE { continue }
            let k = kind(&n); let beside = gltf && ["bin", "png", "jpg", "jpeg"].contains(&end(&n).as_str());
            if (k.is_none() && !beside) || (!gltf && end(&n) == "gltf") || all.len() >= MANY { continue }
            size += e.size(); if size > PACK * 2 { break }
            let f = to.join(&n); std::fs::create_dir_all(f.parent().unwrap_or(&to))?; std::io::copy(&mut (&mut e).take(FILE), &mut std::fs::File::create(&f)?)?;
            if let Some(k) = k.filter(|k| !(gltf && *k == AssetPart::MATERIAL)) { all.push(Piece { name: named(&n), kind: k, path: n, ..Default::default() }) }
        }
        Ok(all)
    }

    /// Model yang cocok dari semua aset pemilik, paling pas lebih dulu.
    pub fn search(&self, assets: &[Asset], want: &str) -> Vec<Find> {
        // Di antara yang sama pasnya: yang berketerangan dulu; badan polos tanpa warna paling akhir.
        let mut all: Vec<((i32, bool, i32), &Asset, Piece)> = vec![];
        for a in assets.iter().filter(|a| a.models > 0) { for p in self.list(&a.id).iter().filter(|p| p.kind == AssetPart::MODEL) { if let Some(n) = fits(want, &p.name) {
            // Paket bangun-pasang berisi banyak potongan; benda utuhnya didahulukan.
            let piece = p.name.split(' ').any(|w| ["base", "side", "sides", "fin", "fins", "fuel", "top", "bottom", "corner", "half", "part", "parts", "piece", "middle", "end", "edge", "broken", "slice", "straight", "curve", "wall"].contains(&w)) && !want.to_lowercase().contains(&p.name);
            let good = if !a.auto { 3 } else if p.path.contains("base-mesh") { 0 } else if p.about.len() > 40 { 2 } else { 1 }; all.push(((-n, piece, -good), a, p.clone()))
        } } }
        all.sort_by_key(|x| x.0);
        // Tiga tempat pertama untuk aset pilihan pemilik yang cocok; sisanya tetap yang paling pas dari semua gudang.
        let mut own = 0; let (mut first, rest): (Vec<_>, Vec<_>) = all.into_iter().partition(|x| !x.1.auto && { own += 1; own <= 3 }); first.extend(rest); let mut all = first; all.truncate(5);
        all.into_iter().map(|(_, a, p)| Find { id: format!("aset:{}:{}", a.id, p.path), about: if a.auto { p.about.clone() } else { format!("aset pilihan pemilik dari {}. {}", a.title, a.note) }, title: p.name, credit: a.credit.clone(), thumb: p.thumb, ..Default::default() }).collect()
    }
    /// Nama isi yang bisa disebut ke AI.
    pub fn names(&self, assets: &[Asset], k: AssetPart, most: usize) -> Vec<String> {
        let mut v: Vec<String> = vec![];
        for a in assets { for p in self.list(&a.id).iter() { if p.kind == k && !v.contains(&p.name) { v.push(p.name.clone()) } } }
        // Contoh diambil merata supaya paket pertama tidak menutupi yang lain.
        let step = v.len().div_ceil(most.max(1)).max(1); v.into_iter().step_by(step).collect()
    }
    /// Model siap pakai dari id yang diberikan [Depot::search].
    /// Model pertama di satu aset, untuk ditaruh di kantor.
    pub fn first(&self, asset: &str) -> Res<PathBuf> {
        let p = self.list(asset).iter().find(|p| p.kind == AssetPart::MODEL).cloned().ok_or_else(|| fail("Aset itu tidak berisi model 3D"))?; self.model(&format!("aset:{asset}:{}", p.path))
    }
    pub fn model(&self, id: &str) -> Res<PathBuf> {
        let mut x = id.splitn(3, ':').skip(1); let (asset, path) = (x.next().unwrap_or(""), x.next().unwrap_or(""));
        let p = self.list(asset).iter().find(|p| p.path == path && p.kind == AssetPart::MODEL).cloned().ok_or_else(|| fail("Aset itu sudah dihapus"))?;
        let ready = self.home(asset).join(format!("siap-{}.glb", &crate::social::hex_sha256(&p.path)[..20])); if ready.exists() { let _ = std::fs::File::options().append(true).open(&ready).and_then(|f| f.set_modified(SystemTime::now())); return Ok(ready) }
        let b = self.bytes(asset, &p)?;
        let b = match end(&p.path).as_str() {
            "gltf" => { let dir = p.path.rsplit_once('/').map_or("", |x| x.0).to_string(); let near = p.url.rsplit_once('/').map_or("", |x| x.0).to_string();
                bundle(&b, &|f| { if f.split('/').any(|x| x == "..") || f.contains("://") { return Err(fail("Berkas pendamping model tidak aman")) }
                    if p.url.is_empty() { Ok(std::fs::read(self.home(asset).join("berkas").join(&dir).join(f))?) } else { self.bring(&p.near.iter().find(|n| n.0 == f).map(|n| n.1.clone()).unwrap_or_else(|| format!("{near}/{}", f.split('/').map(encode).collect::<Vec<_>>().join("/")))) } })? }
            "usdz" => { let f = self.home(asset).join("buka.usdz"); std::fs::write(&f, &b)?; let r = usdz::glb(&f); let _ = std::fs::remove_file(f); r? }
            _ => mesh::true_bounds(&b).unwrap_or(b),
        };
        if let Some(why) = mesh::unfit(&b) { return Err(fail(format!("Model {} tidak bisa dipakai: {why}", p.name))) } std::fs::create_dir_all(self.home(asset))?; std::fs::write(&ready, b)?;
        if mesh::extensions(&ready).is_some_and(|e| readable(&e)) { return Ok(ready) }
        let _ = std::fs::remove_file(ready); Err(fail(format!("Model {} memakai kompresi yang belum bisa dibuka", p.name)))
    }
    fn bytes(&self, asset: &str, p: &Piece) -> Res<Vec<u8>> { if p.url.is_empty() { Ok(std::fs::read(self.home(asset).join("berkas").join(&p.path))?) } else {
        let b = self.bring(&p.url)?;
        // Berkas Git LFS di repositori hanya berisi penunjuk; isinya ada di alamat media GitHub.
        if b.starts_with(b"version https://git-lfs") { self.bring(&media(&p.url)) } else { Ok(b) }
    } }
    fn bring(&self, url: &str) -> Res<Vec<u8>> {
        ensure(url.starts_with("https://") || url.starts_with("http://127.0.0.1"), "Alamat aset tidak aman")?; std::fs::create_dir_all(&self.dir)?;
        let free = crate::sandbox::free_space(&self.dir); ensure(free == 0 || free > ROOM / 4, "Memori ponsel hampir penuh")?; let part = self.dir.join(format!("{}.unduh", random_hex(6)));
        let got = self.net.download(url, &part, "Aset 3D", &|_| ensure(std::fs::metadata(&part).map_or(0, |m| m.len()) <= FILE, "Berkasnya terlalu besar")).and_then(|_| Ok(std::fs::read(&part)?));
        let _ = std::fs::remove_file(part); got
    }
    fn image(&self, assets: &[Asset], k: AssetPart, name: &str) -> Option<PathBuf> {
        let (a, p) = assets.iter().filter_map(|a| self.list(&a.id).iter().filter(|p| p.kind == k).filter_map(|p| Some((fits(name, &p.name)?, p.clone()))).max_by_key(|x| x.0).map(|(n, p)| (n, a, p))).max_by_key(|x| x.0).map(|(_, a, p)| (a, p))?;
        let ready = self.home(&a.id).join(format!("siap-{}.{}", &crate::social::hex_sha256(&p.path)[..20], if k == AssetPart::PARTICLE { "png" } else { "jpg" }));
        if !ready.exists() { let b = picture(&self.bytes(&a.id, &p).ok()?, if k == AssetPart::PARTICLE { SPRITE } else { SIDE }, k == AssetPart::PARTICLE).ok()?; std::fs::write(&ready, b).ok()?; }
        Some(ready)
    }
    /// Gambar partikel pemilik untuk satu efek; None bila tidak punya.
    pub fn sprite(&self, assets: &[Asset], words: &[&str]) -> Option<PathBuf> { words.iter().find_map(|w| self.image(assets, AssetPart::PARTICLE, w)) }
    /// Material menurut namanya dalam bahasa Inggris: dari aset pemilik dulu, lalu ambientCG yang bebas dipakai (CC0).
    pub fn material(&self, assets: &[Asset], name: &str) -> Option<Vec<u8>> {
        let name: String = name.to_lowercase().chars().filter(|c| c.is_ascii_alphanumeric() || *c == ' ').collect(); let name = name.trim(); if name.is_empty() { return None }
        if let Some(b) = self.image(assets, AssetPart::MATERIAL, name).and_then(|f| std::fs::read(f).ok()) { return Some(b) }
        let ready = self.dir.join("material").join(format!("{}.jpg", name.replace(' ', "-"))); if let Ok(b) = std::fs::read(&ready) { return Some(b) }
        let r = self.net.raw(Req::get(format!("{}/api/v2/full_json?{}", self.cg, query(&[("q", name), ("type", "Material"), ("limit", "1")])))).ok()?;
        let id = r.json["foundAssets"][0]["assetId"].text().filter(|t| t.chars().all(|c| c.is_ascii_alphanumeric()))?;
        let temp = random_hex(8); let all = self.grab(&temp, &format!("{}/get?file={id}_1K-JPG.zip", self.cg), "zip").ok();
        let b = all.and_then(|v| v.into_iter().find(|p| p.kind == AssetPart::MATERIAL)).and_then(|p| self.bytes(&temp, &p).ok()).and_then(|b| picture(&b, SIDE / 2, false).ok());
        self.remove(&temp); let b = b?; std::fs::create_dir_all(ready.parent()?).ok()?; let _ = std::fs::write(ready, &b); Some(b)
    }
}
