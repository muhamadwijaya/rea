//! Perpustakaan keahlian: mencari repositori panduan di GitHub dan membaca isinya. Hanya teksnya yang dibaca; tidak ada skrip yang diunduh atau dijalankan.
use crate::base::*;
use crate::model::Skill;
use crate::net::{encode, query, Net, Req};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::cell::Cell;
use std::io::Read;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Repo { pub id: String, pub about: String, pub url: String, pub license: String, pub stars: i64, /** Jumlah pemasangan menurut skills.sh, 0 bila dari pencarian GitHub. */ #[serde(default)] pub installs: i64 }

/// [pack] arsip repositori di codeload dan [index] pencarian skills.sh; keduanya di luar batas 60 permintaan per jam milik API GitHub.
pub struct Library { pub net: Net, pub api: String, pub raw: String, pub pack: String, pub index: String }

/// Arsip yang dibaca paling banyak, supaya repositori raksasa tidak menghabiskan kuota internet.
const PACK: u64 = 80 << 20;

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
    Some(Repo { id: v["full_name"].text()?, about: take(&v["description"].text().unwrap_or_default(), 240), url: v["html_url"].text()?, license, stars: v["stargazers_count"].long(), installs: 0 })
}

/// Lisensi dari isi berkasnya; kosong bila tidak dikenal atau memuat lebih dari satu.
fn license_of(text: &str) -> String {
    let t = text.split_whitespace().collect::<Vec<_>>().join(" ").to_lowercase(); let head = take(&t, 200);
    if head.contains("gnu affero") { return "AGPL-3.0".into() }
    if head.contains("gnu lesser") { return "LGPL".into() }
    if head.contains("gnu general") { return "GPL".into() }
    let mut all = vec![];
    if t.contains("permission is hereby granted, free of charge") { all.push("MIT") }
    if t.contains("apache license") && t.contains("version 2.0") { all.push("Apache-2.0") }
    if t.contains("redistribution and use in source") { all.push(if t.contains("neither the name") { "BSD-3-Clause" } else { "BSD-2-Clause" }) }
    if t.contains("permission to use, copy, modify, and/or distribute") { all.push("ISC") }
    if t.contains("cc0 1.0 universal") { all.push("CC0-1.0") }
    if t.contains("free and unencumbered software released into the public domain") { all.push("Unlicense") }
    if all.len() == 1 { all[0].into() } else { String::new() }
}

/// Menghitung yang lewat, untuk membedakan arsip yang sengaja dihentikan dari koneksi putus.
pub struct Counted<'a, R>(pub R, pub &'a Cell<u64>);
impl<R: Read> Read for Counted<'_, R> { fn read(&mut self, b: &mut [u8]) -> std::io::Result<usize> { let n = self.0.read(b)?; self.1.set(self.1.get() + n as u64); Ok(n) } }

impl Library {
    /// Semua berkas .md di arsip beserta ukurannya, isi yang [want], dan lisensinya. Program di dalamnya dilewati tanpa disimpan.
    fn unpack(&self, home: &str, branch: &str, want: &dyn Fn(&str) -> bool) -> Res<(Vec<(String, i64)>, Vec<(String, String)>, String)> {
        let (code, body) = self.net.stream(&format!("{}/{home}/tar.gz/{}", self.pack, encode(branch)))?;
        if code != 200 { return Err(if code == 404 { fail("Repositori itu tidak ditemukan atau privat") } else { later(format!("Arsip repositori belum bisa diambil: HTTP {code}")) }) }
        let seen = Cell::new(0u64);
        let mut tar = tar::Archive::new(flate2::read::GzDecoder::new(Counted(body.take(PACK), &seen)));
        let (mut files, mut texts, mut license) = (vec![], vec![], String::new());
        let mut scan = || -> std::io::Result<()> {
            for e in tar.entries()? {
                let e = e?; if !e.header().entry_type().is_file() { continue }
                let p = String::from_utf8_lossy(&e.path_bytes()).split_once('/').map(|x| x.1.to_string()).unwrap_or_default(); let low = p.to_lowercase(); let size = e.size();
                if license.is_empty() && !p.contains('/') && ["license", "licence", "copying"].iter().any(|w| low.starts_with(w)) { let mut b = vec![]; e.take(64 << 10).read_to_end(&mut b)?; license = license_of(&String::from_utf8_lossy(&b)); continue }
                if !low.ends_with(".md") { continue }
                if want(&p) { let mut b = vec![]; e.take(200_000).read_to_end(&mut b)?; texts.push((p.clone(), String::from_utf8_lossy(&b).into_owned())) }
                files.push((p, size as i64));
            }
            Ok(())
        };
        if scan().is_err() && seen.get() < PACK { return Err(unknown("Unduhan repositori terputus. Coba lagi")) }
        Ok((files, texts, license))
    }

    /// Keterangan dan daftar .md lewat API GitHub.
    fn listed(&self, home: &str, branch: &str) -> Res<(Repo, Vec<(String, i64)>)> {
        let about = repo(&self.ask(&format!("/repos/{home}"))?).ok_or_else(|| fail("Keterangan repositori tidak terbaca"))?;
        let tree = self.ask(&format!("/repos/{home}/git/trees/{}?recursive=1", encode(branch)))?;
        Ok((about, tree["tree"].items().iter().filter(|t| t["type"] == "blob").filter_map(|t| Some((t["path"].text()?, t["size"].long()))).filter(|f| f.0.to_lowercase().ends_with(".md")).collect()))
    }

    /// Skill dari katalog skills.sh: tiap hasil menunjuk satu skill di dalam repositorinya.
    fn indexed(&self, words: &str) -> Res<Vec<Repo>> {
        let r = self.net.raw(Req::get(format!("{}/api/search?{}", self.index, query(&[("q", words), ("limit", "10")]))))?;
        if r.code != 200 { return Err(later(format!("skills.sh menjawab HTTP {}", r.code))) }
        Ok(r.json["skills"].items().iter().filter_map(|x| {
            let (home, name) = (x["source"].text()?, x["skillId"].text()?); place(&home).ok()?;
            Some(Repo { id: format!("{home}/{name}"), about: String::new(), url: format!("https://github.com/{home}#{name}"), license: String::new(), stars: 0, installs: x["installs"].long() })
        }).collect())
    }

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
        // Katalognya selalu ditanya; GitHub menambah repositori lain selama jatahnya masih ada.
        let index = self.indexed(&words.join(" "));
        let mut found: Vec<Repo> = vec![]; let mut lost = None;
        for more in [" skill", ""] {
            let q = format!("{}{more} in:name,description,topics archived:false", words.join(" "));
            match self.ask(&format!("/search/repositories?{}", query(&[("q", &q), ("per_page", "15")]))) {
                Ok(v) => for x in v["items"].items().iter().filter_map(repo) { if !found.contains(&x) { found.push(x) } },
                Err(e) => { lost = Some(e); break }
            }
            if found.len() >= 6 { break }
        }
        found.truncate(15);
        match (index, lost) { (Ok(mut v), _) => { v.append(&mut found); Ok(v) } (Err(_), Some(e)) if found.is_empty() => Err(e), _ => Ok(found) }
    }

    /// Repositori biasa di GitHub, bintang terbanyak lebih dulu. Dipakai mencari gudang model 3D dan menyegarkan saran skill.
    pub fn repos(&self, want: &str) -> Res<Vec<Repo>> {
        let v = self.ask(&format!("/search/repositories?{}", query(&[("q", &format!("{want} archived:false")), ("sort", "stars"), ("per_page", "30")])))?;
        Ok(v["items"].items().iter().filter_map(repo).collect())
    }

    /// Daftar panduan di satu repositori; isinya baru dibaca saat dipelajari.
    pub fn open(&self, link: &str) -> Res<Skill> {
        let (owner, name, branch, path) = place(link)?;
        let home = format!("{owner}/{name}");
        let (about, listed) = match self.listed(&home, &branch) {
            Ok(x) => x,
            // Jatah API habis dipakai bersama pengguna lain di alamat internet yang sama: baca arsipnya langsung.
            Err(e) if e.kind == Kind::Later => { let (files, _, license) = self.unpack(&home, &branch, &|_| false)?; (Repo { id: home.clone(), about: String::new(), url: format!("https://github.com/{home}"), license, stars: 0, installs: 0 }, files) }
            Err(e) => return Err(e),
        };
        // Hasil katalog menyebut nama skill, bukan foldernya.
        let one = link.split_once('#').map(|x| x.1).filter(|x| !x.is_empty()).and_then(|n| listed.iter().find_map(|f| f.0.strip_suffix("/SKILL.md").filter(|d| d.rsplit('/').next() == Some(n))));
        let path = one.map(String::from).unwrap_or(path);
        let inside = |p: &str| path.is_empty() || p == path || p.starts_with(&format!("{path}/"));
        let mut all: Vec<String> = listed.iter().filter(|f| f.1 <= 200_000 && inside(&f.0)).map(|f| f.0.clone()).collect();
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
        // Sekali jalur cepatnya dibatasi, sisanya dibaca dari satu unduhan arsip.
        let packed: std::cell::OnceCell<Vec<(String, String)>> = Default::default();
        let near: Vec<String> = files.iter().map(|f| f.rsplit_once('/').map(|x| format!("{}/", x.0)).unwrap_or_default()).collect();
        let home = s.id.split('/').take(2).collect::<Vec<_>>().join("/");
        let get = |p: &str| -> Res<String> {
            let kept = |v: &Vec<(String, String)>| v.iter().find(|x| x.0 == p).map(|x| x.1.clone()).ok_or_else(|| unknown(format!("Panduan {p} tidak ada di arsip")));
            if let Some(v) = packed.get() { return kept(v) }
            let r = self.net.raw(Req::get(format!("{}/{home}/{}/{}", self.raw, encode(&s.branch), p.split('/').map(encode).collect::<Vec<_>>().join("/"))))?;
            if r.code == 200 { return Ok(r.body) }
            if r.code == 403 || r.code == 429 { let v = self.unpack(&home, &s.branch, &|f| files.iter().any(|x| x == f) || near.iter().any(|d| !d.is_empty() && f.starts_with(d.as_str())))?.1; return kept(packed.get_or_init(|| v)) }
            Err(unknown(format!("Panduan {p} tidak bisa diambil: HTTP {}", r.code)))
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
