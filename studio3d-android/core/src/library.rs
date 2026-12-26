//! Perpustakaan keahlian: mencari repositori panduan di GitHub dan membaca isinya. Hanya teksnya yang dibaca; tidak ada skrip yang diunduh atau dijalankan.
use crate::base::*;
use crate::model::Skill;
use crate::net::{encode, query, Net, Req};
use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Repo { pub id: String, pub about: String, pub url: String, pub license: String, pub stars: i64 }

pub struct Library { pub net: Net, pub api: String, pub raw: String }

/// Berkas panduan yang diingat per repositori.
const FILES: usize = 120;
/// Huruf yang dibaca sekali belajar, supaya muat di model gratis.
const LETTERS: usize = 40_000;

/// Pemilik, nama, cabang, dan jalur dari tautan GitHub atau tulisan "pemilik/nama".
pub fn place(link: &str) -> Res<(String, String, String, String)> {
    let t = link.trim().split(['?', '#']).next().unwrap_or("");
    let t = match t.split_once("://") {
        Some((_, x)) => x.trim_start_matches("www.").strip_prefix("github.com/").ok_or_else(|| fail("Baru tautan github.com yang bisa dipelajari"))?,
        None => t.trim_start_matches("www.").trim_start_matches("github.com/"),
    };
    let v: Vec<&str> = t.split('/').filter(|x| !x.is_empty()).collect();
    let clean = |x: &str| !x.is_empty() && x != "." && x != ".." && x.chars().all(|c| c.is_ascii_alphanumeric() || "._-".contains(c));
    if v.len() < 2 || !clean(v[0]) || !clean(v[1].trim_end_matches(".git")) || v.contains(&"..") { return Err(fail("Tempel tautan repositori, misalnya https://github.com/pemilik/nama")) }
    let (branch, path) = match v.get(2) { Some(&"tree" | &"blob") if v.len() > 3 => (v[3].to_string(), v[4..].join("/")), _ => ("HEAD".into(), String::new()) };
    Ok((v[0].into(), v[1].trim_end_matches(".git").into(), branch, crate::net::decode(&path)))
}

/// Lisensi yang jelas mengizinkan dipakai; tim hanya boleh mengambil sendiri yang seperti ini.
pub fn open_license(id: &str) -> bool { ["MIT", "MIT-0", "Apache-2.0", "BSD-2-Clause", "BSD-3-Clause", "ISC", "CC0-1.0", "CC-BY-4.0", "Unlicense", "0BSD"].contains(&id) }

fn repo(v: &Value) -> Option<Repo> {
    let license = v["license"]["spdx_id"].text().filter(|l| l != "NOASSERTION").unwrap_or_default();
    Some(Repo { id: v["full_name"].text()?, about: take(&v["description"].text().unwrap_or_default(), 240), url: v["html_url"].text()?, license, stars: v["stargazers_count"].long() })
}

impl Library {
    fn ask(&self, path: &str) -> Res<Value> {
        let r = self.net.raw(Req::get(format!("{}{path}", self.api)).header("Accept", "application/vnd.github+json"))?;
        match r.code {
            200..=299 => Ok(r.json),
            403 | 429 => Err(later("GitHub membatasi permintaan tanpa akun. Coba lagi beberapa menit lagi")),
            404 => Err(fail("Repositori itu tidak ditemukan, kosong, atau privat")),
            c => Err(unknown(format!("GitHub menjawab HTTP {c}"))),
        }
    }

    pub fn search(&self, want: &str) -> Res<Vec<Repo>> {
        // Tanda khusus pencarian GitHub dibuang supaya kata biasa tidak berubah arti.
        let words: Vec<String> = want.split(|c: char| !c.is_alphanumeric() && c != '-').filter(|w| !w.is_empty()).take(6).map(|w| w.trim_matches('-').to_string()).collect();
        if words.is_empty() { return Err(fail("Tulis dulu keahlian yang dicari")) }
        let mut found: Vec<Repo> = vec![];
        for more in [" skill", ""] {
            let q = format!("{}{more} in:name,description,topics archived:false", words.join(" "));
            for x in self.ask(&format!("/search/repositories?{}", query(&[("q", &q), ("per_page", "15")])))?["items"].items().iter().filter_map(repo) { if !found.contains(&x) { found.push(x) } }
            if found.len() >= 6 { break }
        }
        found.truncate(15);
        Ok(found)
    }

    /// Daftar panduan di satu repositori; isinya baru dibaca saat dipelajari.
    pub fn open(&self, link: &str) -> Res<Skill> {
        let (owner, name, branch, path) = place(link)?;
        let about = repo(&self.ask(&format!("/repos/{owner}/{name}"))?).ok_or_else(|| fail("Keterangan repositori tidak terbaca"))?;
        let tree = self.ask(&format!("/repos/{owner}/{name}/git/trees/{}?recursive=1", encode(&branch)))?;
        let inside = |p: &str| path.is_empty() || p == path || p.starts_with(&format!("{path}/"));
        let mut all: Vec<String> = tree["tree"].items().iter().filter(|t| t["type"] == "blob" && t["size"].long() <= 200_000).filter_map(|t| t["path"].text()).filter(|p| p.to_lowercase().ends_with(".md") && inside(p)).collect();
        let last = |p: &str| p.rsplit('/').next().unwrap_or("").to_lowercase();
        let skills: Vec<String> = all.iter().filter(|p| last(p) == "skill.md").cloned().collect();
        if !skills.is_empty() { all = skills }
        else {
            all.retain(|p| p == &path || !["license", "changelog", "contributing", "code_of_conduct", "security", "pull_request", "issue_template", "authors"].iter().any(|w| last(p).starts_with(w)));
            all.sort_by_key(|p| (p.matches('/').count(), !last(p).starts_with("readme")));
        }
        all.truncate(FILES);
        if all.is_empty() { return Err(fail("Repositori ini tidak berisi panduan tertulis yang bisa dipelajari")) }
        let title = if path.is_empty() { name } else { path.trim_end_matches("/SKILL.md").rsplit('/').next().unwrap_or(&name).to_string() };
        Ok(Skill { id: if path.is_empty() { about.id } else { format!("{}/{path}", about.id) }, url: about.url, title, about: about.about, license: about.license, stars: about.stars, branch, files: all, ..Default::default() })
    }

    /// Isi [files] beserta rujukan yang ditautkannya.
    pub fn read(&self, s: &Skill, files: &[String]) -> Res<String> {
        let home = s.id.split('/').take(2).collect::<Vec<_>>().join("/");
        let get = |p: &str| -> Res<String> {
            let r = self.net.raw(Req::get(format!("{}/{home}/{}/{}", self.raw, encode(&s.branch), p.split('/').map(encode).collect::<Vec<_>>().join("/"))))?;
            if r.code == 200 { Ok(r.body) } else { Err(unknown(format!("Panduan {p} tidak bisa diambil: HTTP {}", r.code))) }
        };
        let (mut out, mut more, mut lost) = (String::new(), vec![], None);
        for f in files {
            match get(f) {
                Ok(t) => { more.extend(links(f, &t)); out.push_str(&format!("## {f}\n{}\n\n", take(&t, 16_000))) }
                Err(e) => lost = Some(e),
            }
        }
        if out.is_empty() { return Err(lost.unwrap_or_else(|| fail("Panduannya kosong"))) }
        for f in more.iter().filter(|f| !files.contains(f)).take(4) {
            if out.chars().count() >= LETTERS { break }
            if let Ok(t) = get(f) { out.push_str(&format!("## {f}\n{}\n\n", take(&t, 8_000))) }
        }
        Ok(take(&out, LETTERS))
    }
}

/// Berkas .md yang ditautkan dari [file], sebagai jalur di repositori yang sama.
fn links(file: &str, text: &str) -> Vec<String> {
    let dir: Vec<&str> = { let mut v: Vec<&str> = file.split('/').collect(); v.pop(); v };
    let mut out: Vec<String> = vec![];
    for t in text.split("](").skip(1) {
        let t = t.split([')', '#', ' ']).next().unwrap_or("");
        if !t.to_lowercase().ends_with(".md") || t.contains(':') || t.starts_with('/') { continue }
        let mut at = dir.clone(); let mut ok = true;
        for x in t.split('/') { match x { "." | "" => {} ".." => ok &= at.pop().is_some(), x => at.push(x) } }
        let p = at.join("/"); if ok && !out.contains(&p) { out.push(p) }
    }
    out
}

/// Aturan hasil belajar yang aman ditempel ke instruksi: tanpa alamat, perintah terminal, atau kode yang menyentuh sistem.
pub fn safe_rules(rules: &[String]) -> Vec<String> {
    const BAD: [&str; 22] = ["http:", "https:", "www.", "curl ", "wget ", "sudo ", "npm ", "npx ", "pip ", "bash ", "subprocess", "os.system", "os.environ", "socket", "eval(", "exec(", "import os", "open(", "token", "password", "api key", "credential"];
    rules.iter().map(|r| take(r.split_whitespace().collect::<Vec<_>>().join(" ").trim_start_matches(['-', '*', ' ']), 260)).filter(|r| { let t = r.to_lowercase(); t.chars().count() > 8 && !t.contains(['<', '>', '`']) && !BAD.iter().any(|b| t.contains(b)) }).take(14).collect()
}
