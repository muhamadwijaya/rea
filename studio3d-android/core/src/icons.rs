//! Pustaka gambar benda 2D: ikon vektor berwarna yang gratis dan bebas dipakai, dicari menurut nama Inggrisnya lewat Iconify.
use crate::net::{query, Net, Req};
use std::path::PathBuf;

/// Koleksi bergaya rata berwarna, yang paling cocok dengan filmnya lebih dulu, beserta nama yang disebut di caption bila lisensinya meminta.
const PACKS: [(&str, &str); 6] = [("noto", ""), ("fluent-emoji-flat", ""), ("twemoji", "Twemoji (CC BY 4.0)"), ("streamline-emojis", "Streamline Emojis (CC BY 4.0)"), ("emojione", "Emoji One (CC BY 4.0)"), ("flat-color-icons", "")];
/// Kata yang bukan nama benda: warna kulit, arah, dan varian.
const SKIP: [&str; 9] = ["skin", "medium", "light", "dark", "person", "man", "woman", "flag", "button"];

pub struct Icons { pub net: Net, pub home: String, /** Gambar yang pernah dipakai, menurut nama bendanya. */ pub dir: PathBuf }

fn words(t: &str) -> Vec<String> { t.to_lowercase().split(|c: char| !c.is_ascii_alphabetic()).filter(|w| w.len() > 1 && !["the", "of", "with"].contains(w)).map(|w| if w.len() > 3 && w.ends_with('s') && !w.ends_with("ss") { w[..w.len() - 1].into() } else { w.into() }).collect() }
/// Seberapa pas nama ikonnya: 0 sama persis, makin besar makin jauh; None bila benda lain.
pub fn near(want: &str, name: &str) -> Option<usize> {
    let (a, b) = (words(want), words(name)); let last = a.last()?; if b.is_empty() || !b.contains(last) || b.iter().any(|w| SKIP.contains(&w.as_str()) && !a.contains(w)) { return None }
    // Kata pokoknya harus sama; "ice cream" bukan "ice", dan "honey jar" tanpa madunya baru dipakai bila tidak ada pilihan lain.
    let hit = a.iter().filter(|w| b.contains(w)).count(); Some((a.len() - hit) * 2 + (b.len() - hit) * 3)
}

impl Icons {
    /// Gambar vektor untuk [want] dan nama yang perlu disebut. [strict]: hanya yang namanya sama persis.
    pub fn find(&self, want: &str, strict: bool) -> Option<(String, String)> {
        let last = words(want).pop()?; let packs = PACKS.map(|p| p.0).join(",");
        let r = self.net.send(Req::get(format!("{}/search?{}", self.home, query(&[("query", &last), ("limit", "120"), ("prefixes", &packs)])))).ok()?;
        let all = r.json["icons"].as_array()?.iter().filter_map(|v| v.as_str()?.split_once(':'));
        let (_, pack, name) = all.filter_map(|(p, n)| { let k = PACKS.iter().position(|x| x.0 == p)?; Some((near(want, n)? * 10 + k, p, n)) }).filter(|x| x.0 < if strict { 10 } else { 40 }).min()?;
        if !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') { return None }
        let svg = self.net.send(Req::get(format!("{}/{pack}/{name}.svg", self.home))).ok()?.body; crate::anime::item::sound(&svg).then(|| (svg, PACKS.iter().find(|x| x.0 == pack).map(|x| x.1.to_string()).unwrap_or_default()))
    }
    fn kept(&self, name: &str) -> Option<PathBuf> { let n = crate::film::slug(name); (!n.is_empty()).then(|| self.dir.join(format!("{n}.svg"))) }
    /// Gambar yang sudah pernah dipakai untuk benda yang sama, beserta pembuatnya.
    pub fn again(&self, name: &str) -> Option<(String, String)> { let f = self.kept(name)?; Some((std::fs::read_to_string(&f).ok()?, std::fs::read_to_string(f.with_extension("oleh")).unwrap_or_default())) }
    pub fn keep(&self, name: &str, svg: &str, credit: &str) { if let Some(f) = self.kept(name) { let _ = std::fs::create_dir_all(&self.dir); let _ = std::fs::write(&f, svg); let by = f.with_extension("oleh"); if credit.is_empty() { let _ = std::fs::remove_file(by); } else { let _ = std::fs::write(by, credit); } } }
    pub fn forget(&self, name: &str) { if let Some(f) = self.kept(name) { let _ = std::fs::remove_file(f.with_extension("oleh")); let _ = std::fs::remove_file(f); } }
}
