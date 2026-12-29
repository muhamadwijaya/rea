//! Google Sheet berisi tautan afiliasi, dan pengenalan barang di balik satu tautan. Tanpa akun dan tanpa AI.
use crate::base::*;
use crate::film::readable_page;
use crate::model::AffiliateStore;
use crate::net::{decode, Net, Req};

/// Satu baris sheet yang punya tautan. sold: -1 bila sheet-nya tidak punya kolom terjual.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct Row { pub link: String, pub name: String, pub price: String, pub facts: String, pub sold: i64 }
/// Barang yang dikenali dari halamannya.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct Goods { pub name: String, pub facts: String, pub price: String, pub photo: String, pub store: Option<AffiliateStore> }

/// Alamat CSV dari tautan sheet yang disalin pemilik. [base] diganti saat pengujian.
pub fn address(base: &str, link: &str) -> Res<String> {
    let link = link.trim(); let bad = || fail("Tempel tautan Google Sheet lengkap, diawali https://docs.google.com/spreadsheets/");
    if crate::net::host(link) != "docs.google.com" { return Err(bad()) }
    let tail = link.split("/spreadsheets/d/").nth(1).ok_or_else(bad)?;
    let gid = link.split(['?', '&', '#']).find_map(|x| x.strip_prefix("gid=")).filter(|g| !g.is_empty() && g.chars().all(|c| c.is_ascii_digit())).unwrap_or("0");
    let clean = |t: &str| t.split(['/', '?', '#']).next().filter(|t| t.len() > 10 && t.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')).map(String::from);
    // "Publikasikan ke web" memakai alamat lain daripada tombol Bagikan.
    if let Some(id) = tail.strip_prefix("e/").and_then(clean) { return Ok(format!("{base}/spreadsheets/d/e/{id}/pub?output=csv&single=true&gid={gid}")) }
    Ok(format!("{base}/spreadsheets/d/{}/export?format=csv&gid={gid}", clean(tail).ok_or_else(bad)?))
}

/// CSV menurut RFC 4180: tanda kutip ganda, baris baru di dalam sel, dan CRLF.
pub fn cells(csv: &str) -> Vec<Vec<String>> {
    let (mut rows, mut row, mut cell, mut quoted) = (vec![], vec![], String::new(), false);
    let mut c = csv.trim_start_matches('\u{feff}').chars().peekable();
    while let Some(x) = c.next() {
        match x {
            '"' if quoted && c.peek() == Some(&'"') => { c.next(); cell.push('"') }
            '"' if quoted || cell.is_empty() => quoted = !quoted,
            ',' if !quoted => row.push(std::mem::take(&mut cell)),
            '\r' if !quoted => {}
            '\n' if !quoted => { row.push(std::mem::take(&mut cell)); rows.push(std::mem::take(&mut row)) }
            x => cell.push(x),
        }
    }
    if !cell.is_empty() || !row.is_empty() { row.push(cell); rows.push(row) }
    rows
}

/// Baris yang punya tautan. Judul kolom boleh ada, boleh tidak; tanpa judul, tautannya dicari di sel mana pun.
pub fn rows(csv: &str) -> Vec<Row> {
    let all = cells(csv); let web = |t: &str| t.trim().starts_with("https://") || t.trim().starts_with("http://");
    let head = all.iter().position(|r| r.iter().any(|c| !c.trim().is_empty())).filter(|i| !all[*i].iter().any(|c| web(c)));
    let column = |names: &[&str]| head.and_then(|h| all[h].iter().position(|c| { let c = c.trim().to_lowercase(); names.iter().any(|n| c.split(|x: char| !x.is_alphanumeric()).any(|w| w == *n)) }));
    let (link, name, price, facts, sold) = (column(&["link", "tautan", "url"]), column(&["nama", "produk", "barang", "product", "judul"]), column(&["harga", "price"]), column(&["fakta", "keterangan", "deskripsi", "catatan", "keunggulan"]), column(&["terjual", "sold", "penjualan", "pesanan", "order"]));
    let mut out: Vec<Row> = vec![];
    for r in all.iter().skip(head.map_or(0, |h| h + 1)) {
        let at = |i: Option<usize>| i.and_then(|i| r.get(i)).map(|t| t.trim().to_string()).unwrap_or_default();
        let Some(url) = link.and_then(|i| r.get(i)).filter(|t| web(t)).or_else(|| r.iter().find(|t| web(t))).map(|t| t.trim().to_string()) else { continue };
        if url.contains(char::is_whitespace) || out.iter().any(|x| x.link == url) { continue }
        let mut x = Row { name: at(name), price: at(price), facts: at(facts), sold: if sold.is_some() { at(sold).chars().filter(char::is_ascii_digit).collect::<String>().parse().unwrap_or(0) } else { -1 }, link: url };
        // Tanpa judul kolom, teks pertama di baris itu dianggap nama barangnya.
        if head.is_none() { x.name = r.iter().map(|t| t.trim()).find(|t| t.chars().any(char::is_alphabetic) && !web(t)).unwrap_or_default().into() }
        out.push(x)
    }
    out
}

pub fn read(net: &Net, base: &str, link: &str) -> Res<Vec<Row>> {
    let r = net.raw(Req::get(address(base, link)?).header("Cache-Control", "no-cache"))?;
    let closed = || refused("Sheet ini belum bisa dibaca. Di Google Sheet tekan Bagikan, lalu ubah Akses umum menjadi \"Siapa saja yang memiliki link\"");
    match r.code { 200..=299 => {} 401 | 403 => return Err(closed()), 404 | 410 => return Err(refused("Sheet ini tidak ditemukan. Periksa tautannya")), c => return Err(unknown(format!("Google Sheet menjawab HTTP {c}"))) }
    // Sheet yang tertutup dijawab halaman masuk Google, bukan CSV.
    if r.header("content-type").is_some_and(|t| t.contains("html")) || r.body.trim_start().starts_with('<') { return Err(closed()) }
    Ok(rows(&r.body))
}

pub fn shop(url: &str) -> Option<AffiliateStore> {
    let h = crate::net::host(url).to_lowercase(); let of = |d: &str| h == d || h.ends_with(&format!(".{d}"));
    if of("shopee.co.id") || of("shopee.com") || of("shp.ee") { Some(AffiliateStore::SHOPEE) }
    else if of("tokopedia.com") || of("tokopedia.link") || of("tkp.me") { Some(AffiliateStore::TOKOPEDIA) }
    else if of("lazada.co.id") || of("lazada.com") { Some(AffiliateStore::LAZADA) }
    else if of("tiktok.com") { Some(AffiliateStore::TIKTOK_SHOP) }
    else if of("youtube.com") || of("youtu.be") { Some(AffiliateStore::YOUTUBE) } else { None }
}

/// Nama barang dari alamat halamannya, misalnya ".../Botol-Minum-Kaca-i.123.456" menjadi "Botol Minum Kaca".
pub fn slug(url: &str) -> String {
    let path = url.split("://").nth(1).and_then(|t| t.split_once('/')).map_or("", |x| x.1).split(['?', '#']).next().unwrap_or("");
    path.split('/').map(|part| {
        let t = decode(part); let t = t.split("-i.").next().unwrap_or("").trim_end_matches(".html");
        // Kode barang di ujung bukan bagian dari namanya.
        let words: Vec<&str> = t.split(['-', '_', ' ', '+']).filter(|w| !w.is_empty() && !(w.len() > 5 && w.chars().any(|c| c.is_ascii_digit()))).collect();
        words.join(" ")
    }).filter(|t| t.split(' ').count() >= 2 && t.chars().filter(|c| c.is_alphabetic()).count() >= 6).max_by_key(|t| t.len()).map(|t| take(&t, 120)).unwrap_or_default()
}

/// Judul halaman yang hanya menyebut tokonya bukan nama barang.
fn thing(title: &str) -> String {
    let t = title.split(" | ").next().unwrap_or("").trim(); let t = t.strip_prefix("Jual ").unwrap_or(t);
    let t = [" - Shopee", " - Tokopedia", " - Lazada", " di Lapak", " - TikTok"].iter().fold(t, |t, end| t.split(end).next().unwrap_or(t)).trim();
    let low = t.to_lowercase();
    let empty = t.chars().count() < 6 || ["shopee indonesia", "tokopedia", "lazada", "tiktok -", "situs belanja", "login", "masuk", "verify", "access denied", "just a moment", "captcha", "robot", "tidak ditemukan", "not found"].iter().any(|w| low.starts_with(w) || low.contains("situs belanja online"));
    if empty { String::new() } else { take(t, 140) }
}

/// Mengikuti tautan sampai ke halaman barangnya, lalu membaca nama, keterangan, harga, dan fotonya.
pub fn goods(net: &Net, link: &str) -> Res<Goods> {
    if !public(link) { return Err(refused("Tautannya tidak sah")) }
    // Halaman toko menyediakan ringkasan barang bagi pratinjau tautan, seperti saat tautannya dibagikan ke obrolan.
    let (end, r) = net.follow(Req::get(link).header("Accept", "text/html").header("Accept-Language", "id,en;q=0.8"))?;
    let store = shop(&end).or(shop(link));
    if r.code == 404 || r.code == 410 { return Err(refused("Halaman barangnya sudah tidak ada")) }
    let ok = (200..300).contains(&r.code);
    let (title, _) = if ok { readable_page(&r.body) } else { Default::default() };
    let meta = |k: &str| if ok { crate::film::meta(&r.body, k).unwrap_or_default() } else { String::new() };
    let name = Some(thing(&title)).filter(|t| !t.is_empty()).unwrap_or_else(|| slug(&end));
    let mut price = meta("product:price:amount"); if !price.is_empty() { price = format!("{} {price}", or_idr(meta("product:price:currency"))) }
    Ok(Goods { facts: if name.is_empty() { String::new() } else { take(meta("og:description").trim(), 700) }, name, price, photo: Some(meta("og:image")).filter(|u| public(u)).unwrap_or_default(), store })
}
fn or_idr(t: String) -> String { if t.is_empty() { "IDR".into() } else { t } }

/// Alamat web umum, bukan alamat di dalam jaringan ponsel.
pub fn public(url: &str) -> bool {
    let h = crate::net::host(url);
    (url.starts_with("https://") || url.starts_with("http://")) && h.contains('.') && h != "localhost" && !h.ends_with(".local") && !h.contains(['[', '@']) && h.parse::<std::net::Ipv4Addr>().is_err()
}

/// Foto barang, hanya bila isinya memang gambar yang bisa dibuka Android.
pub fn photo(net: &Net, url: &str) -> Option<Vec<u8>> {
    let mut b = vec![]; use std::io::Read;
    let (code, r) = net.stream(url).ok()?; if !(200..300).contains(&code) { return None }
    r.take(8 << 20).read_to_end(&mut b).ok()?;
    let known = b.starts_with(b"\xFF\xD8\xFF") || b.starts_with(b"\x89PNG") || (b.starts_with(b"RIFF") && b.get(8..12) == Some(b"WEBP"));
    (known && b.len() < 8 << 20).then_some(b)
}
