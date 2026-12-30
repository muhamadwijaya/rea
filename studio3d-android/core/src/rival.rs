//! Akun contoh dari pemilik: membaca video mana yang tayangannya paling besar, dari sumber terbuka atau API resminya.
use crate::base::*;
use crate::model::*;
use crate::net::{encode, Net, Req};
use crate::social::Instagram;
use serde_json::Value;

/// Kode penolakan: platformnya tidak memberi daftar ini kepada aplikasi, jadi halamannya dibuka pemilik di dalam aplikasi.
pub const WINDOW: &str = "window";
pub fn window(why: impl Into<String>) -> Fail { Fail { kind: Kind::Refused(WINDOW.into()), text: why.into() } }

/// Akun yang ditunjuk sebuah tautan: medianya, namanya, dan alamat halaman yang berisi videonya.
pub fn whose(link: &str) -> Res<(Media, String, String)> {
    let link = link.trim().trim_start_matches("https://").trim_start_matches("http://"); let clean = link.split(['?', '#']).next().unwrap_or("");
    let mut parts = clean.split('/').filter(|x| !x.is_empty()); let host = parts.next().unwrap_or("").to_lowercase(); let path: Vec<&str> = parts.collect();
    let host = ["www.", "m.", "web."].iter().find_map(|x| host.strip_prefix(x)).unwrap_or(&host);
    let video = || fail("Itu tautan satu video, bukan akun. Untuk satu video, pakai kolom Minta konten dari tautan");
    let short = || fail("Tautan pendek itu tidak menyebut akunnya. Buka profilnya di peramban, lalu salin alamatnya, misalnya https://www.tiktok.com/@nama");
    let sound = |n: &str| !n.is_empty() && n.chars().count() < 80 && n.chars().all(|c| c.is_alphanumeric() || "._-%".contains(c));
    let first = path.first().copied().unwrap_or("");
    let (media, name, page) = match host {
        "youtube.com" => {
            if matches!(first, "watch" | "shorts" | "live" | "embed") { return Err(video()) }
            let (kind, n) = if first.starts_with('@') { ("", first) } else if matches!(first, "channel" | "c" | "user") { (first, path.get(1).copied().unwrap_or("")) } else { ("", "") };
            (Media::YOUTUBE, n.trim_start_matches('@'), if kind.is_empty() { format!("https://www.youtube.com/{n}") } else { format!("https://www.youtube.com/{kind}/{n}") })
        }
        "youtu.be" => return Err(video()),
        "vt.tiktok.com" | "vm.tiktok.com" | "fb.watch" | "fb.me" => return Err(short()),
        "tiktok.com" => { if path.contains(&"video") { return Err(video()) } let n = first.strip_prefix('@').unwrap_or(""); (Media::TIKTOK, n, format!("https://www.tiktok.com/@{n}")) }
        "instagram.com" => { if matches!(first, "p" | "reel" | "reels" | "stories" | "explore" | "tv") { return Err(video()) } (Media::INSTAGRAM, first, format!("https://www.instagram.com/{first}/reels/")) }
        "facebook.com" => {
            if first == "profile.php" { let id = link.split("id=").nth(1).unwrap_or("").split('&').next().unwrap_or(""); (Media::FACEBOOK, id, format!("https://www.facebook.com/profile.php?id={id}&sk=reels_tab")) }
            else if first == "share" { return Err(short()) }
            else { if matches!(first, "reel" | "watch" | "groups" | "story.php" | "events") || path.contains(&"videos") && path.len() > 2 { return Err(video()) } (Media::FACEBOOK, first, format!("https://www.facebook.com/{first}/reels/")) }
        }
        _ => return Err(fail("Tempel tautan akun YouTube, TikTok, Instagram, atau Facebook, misalnya https://www.youtube.com/@nama")),
    };
    if !sound(name) { return Err(fail("Tautan itu tidak menyebut nama akunnya. Buka profilnya, lalu salin tautannya")) }
    Ok((media, name.to_string(), page))
}

/// Jumlah tayangan seperti tertulis di layar: "1.2M", "1,2 jt", "345 rb", "12.345".
pub fn amount(t: &str) -> i64 {
    let t = t.trim().to_lowercase(); let end = t.find(|c: char| !c.is_ascii_digit() && c != '.' && c != ',').unwrap_or(t.len()); let (n, unit) = (&t[..end], t[end..].trim());
    let unit = unit.split(|c: char| !c.is_alphabetic()).next().unwrap_or("");
    let times = match unit { "k" | "rb" | "ribu" => 1e3, "m" | "jt" | "juta" => 1e6, "b" | "miliar" => 1e9, _ => 1.0 };
    if times == 1.0 { n.chars().filter(char::is_ascii_digit).collect::<String>().parse().unwrap_or(0) } else { (n.replace(',', ".").parse::<f64>().unwrap_or(0.0) * times).round() as i64 }
}

fn between<'a>(t: &'a str, a: &str, b: &str) -> Option<&'a str> { let i = t.find(a)? + a.len(); Some(&t[i..i + t[i..].find(b)?]) }
fn hot(title: &str, url: String, views: i64, at: i64) -> Hot { Hot { title: take(title.trim(), 140), origin: "Akun contoh".into(), url, views, rate: if at > 0 { views / ((now() - at) / HOUR).max(1) } else { 0 }, at, ..Default::default() } }

/// Daftar video terpopuler channel dari umpan RSS terbuka YouTube; tidak butuh login dan tidak memakai jatah API.
fn youtube(net: &Net, site: &str, name: &str, page: &str) -> Res<(String, Vec<Hot>)> {
    let id = if page.contains("/channel/") { name.to_string() } else {
        let html = net.send(Req::get(page.replace("https://www.youtube.com", site)).header("Accept-Language", "id,en;q=0.8"))?.body;
        ["rel=\"canonical\" href=\"https://www.youtube.com/channel/", "channel_id="].iter().find_map(|k| between(&html, k, "\"")).map(|x| x.to_string()).ok_or_else(|| fail("Channel YouTube itu tidak ditemukan"))?
    };
    let core = id.strip_prefix("UC").filter(|c| c.len() == 22 && c.chars().all(|c| c.is_ascii_alphanumeric() || "-_".contains(c))).ok_or_else(|| fail("Channel YouTube itu tidak ditemukan"))?;
    // Shorts terpopuler, lalu video terpopuler, lalu yang terbaru.
    let mut why = None;
    for list in ["UUPS", "UULP", "UU"] {
        let xml = match net.send(Req::get(format!("{site}/feeds/videos.xml?playlist_id={list}{core}"))) { Ok(r) => r.body, Err(e) => { why = Some(e); continue } };
        let who = between(&xml, "<name>", "</name>").map(crate::film::unescape).unwrap_or_else(|| name.into());
        let all: Vec<Hot> = xml.split("<entry>").skip(1).filter_map(|e| Some(hot(&crate::film::unescape(between(e, "<title>", "</title>")?), format!("https://www.youtube.com/shorts/{}", between(e, "<yt:videoId>", "</yt:videoId>")?), between(e, "views=\"", "\"")?.parse().ok()?, stamp(between(e, "<published>", "</published>")?)))).collect();
        if all.len() >= 3 || list == "UU" && !all.is_empty() { return Ok((who, all)) }
    }
    Err(why.unwrap_or_else(|| fail("Channel itu belum punya video publik")))
}

/// Video akun [link] beserta tayangannya. Galat berkode [WINDOW] berarti harus dibaca dari halamannya.
pub fn videos(net: &Net, ig: &Instagram, site: &str, link: &str) -> Res<(String, Vec<Hot>)> {
    let (media, name, page) = whose(link)?;
    match media {
        Media::YOUTUBE => youtube(net, site, &name, &page),
        Media::INSTAGRAM => match ig.discover(&encode(&name)) { Ok(v) if v.iter().any(|h| h.views > 0) => Ok((format!("@{name}"), v)), _ => Err(window("Instagram hanya memberi angka akun bisnis atau kreator")) },
        _ => Err(window(format!("{} tidak memberi daftar video akun lain kepada aplikasi", if media == Media::TIKTOK { "TikTok" } else { "Facebook" }))),
    }
}

/// Yang terbaca di halaman akun yang dibuka pemilik. Hanya video di situs media itu sendiri yang diterima.
pub fn on_page(media: Media, rows: &Value) -> Vec<Hot> {
    let site = match media { Media::TIKTOK => "https://www.tiktok.com/", Media::INSTAGRAM => "https://www.instagram.com/", Media::FACEBOOK => "https://www.facebook.com/", _ => "https://www.youtube.com/" };
    let mut out: Vec<Hot> = vec![];
    for r in rows.items().iter().take(200) {
        let url = r["url"].text().unwrap_or_default(); let url = url.split(['?', '#']).next().unwrap_or("").to_string(); let views = amount(&r["views"].text().unwrap_or_default());
        if url.starts_with(site) && views > 0 && !out.iter().any(|h| h.url == url) { out.push(hot(&r["title"].text().unwrap_or_default(), url, views, 0)) }
    }
    out
}

impl Instagram {
    /// Reels akun bisnis atau kreator lain lewat Business Discovery, jalur resmi Meta.
    fn discover(&self, name: &str) -> Res<Vec<Hot>> {
        let r = self.read_own(&format!("business_discovery.username({name}){{username,media{{caption,view_count,like_count,media_product_type,permalink,timestamp}}}}"))?;
        Ok(r["business_discovery"]["media"]["data"].items().iter().filter(|m| m["media_product_type"] == "REELS").map(|m| hot(m["caption"].text().unwrap_or_default().lines().find(|l| !l.trim().is_empty()).unwrap_or(""), m["permalink"].text().unwrap_or_default(), m["view_count"].long(), stamp(&m["timestamp"].text().unwrap_or_default()))).collect())
    }
}
