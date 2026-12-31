//! Film utuh yang bebas dipakai, dari Internet Archive, dan isi film menurut gambar serta dialognya.
use crate::base::*;
use crate::model::*;
use crate::net::{query, Net, Req};
use serde_json::Value;

pub const ARCHIVE: &str = "https://archive.org";
/// Berkas di atas ini terlalu berat untuk penyimpanan ponsel.
const HEAVY: i64 = 1_100 << 20;
/// Propaganda dan film yang isinya tidak pantas untuk channel umum: awal kata di judul atau topiknya. Label bebas tidak berarti isinya layak.
const UNFIT: [&str; 22] = ["sex", "nude", "nudi", "nudie", "naked", "strip", "burlesque", "erotic", "exploit", "exploiat", "grindhouse", "teaserama", "child bride", "nazi", "concentration camp", "propaganda", "birth of a nation", "klan", "porn", "adult", "orgy", "schlock"];
/// Judul kumpulan, bukan satu film utuh.
const BUNDLE: [&str; 9] = ["episodes", "festival", "film fest", "movies", "collection", "double feature", "trailer", "compilation", "vol "];

/// Lisensi yang mengizinkan karya turunan dan pemakaian komersial. Kosong: tidak boleh dipakai.
pub fn free(license: &str) -> Option<&'static str> {
    let l = license.to_lowercase();
    if l.contains("publicdomain") { Some("Domain publik") } else if l.contains("licenses/by/") { Some("CC BY") } else if l.contains("licenses/by-sa/") { Some("CC BY-SA") } else { None }
}
fn first(v: &Value) -> String { v.text().or_else(|| v[0].text()).unwrap_or_default() }
fn all(v: &Value) -> String { v.text().unwrap_or_else(|| v.items().iter().filter_map(|x| x.text()).collect::<Vec<_>>().join(", ")) }
/// Keterangan di arsip sering berisi HTML.
fn clean(t: &str) -> String { let mut out = String::new(); let mut tag = false; for c in t.chars() { match c { '<' => tag = true, '>' => { tag = false; out.push(' ') } c if !tag => out.push(c), _ => () } } crate::film::unescape(&out).split_whitespace().collect::<Vec<_>>().join(" ") }

fn movie(base: &str, x: &Value) -> Option<Movie> {
    let license = free(&first(&x["licenseurl"]))?; let (id, title) = (x["identifier"].text()?, take(&clean(&first(&x["title"])), 120)); let about = format!("{} {}", all(&x["subject"]), clean(&all(&x["description"])));
    let told = format!("{id} {title} {}", all(&x["subject"])).to_lowercase().replace(['_', '-'], " ");
    // Dibandingkan dari awal kata, supaya "Essex" tidak ikut tersaring.
    let told: String = format!(" {}", told.split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).collect::<Vec<_>>().join(" "));
    if title.is_empty() || UNFIT.iter().any(|w| told.contains(&format!(" {w}"))) || BUNDLE.iter().any(|w| title.to_lowercase().contains(w)) { return None }
    let year = first(&x["year"]); let maker = first(&x["creator"]);
    Some(Movie { title: if year.is_empty() || title.contains(&year) { title } else { format!("{title} ({year})") }, about: take(about.trim(), 400), page: format!("{base}/details/{id}"), uri: id, license: license.into(), credit: take(&maker, 80), views: x["downloads"].long(), ..Default::default() })
}

/// Film berlabel bebas yang paling banyak diunduh, atau yang judulnya memuat [words].
pub fn list(net: &Net, base: &str, words: &str) -> Res<Vec<Movie>> {
    let words: Vec<String> = words.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).map(String::from).collect();
    let mut q = String::from("collection:feature_films AND mediatype:movies AND (licenseurl:*publicdomain* OR licenseurl:*licenses\\/by\\/* OR licenseurl:*licenses\\/by-sa\\/*)");
    if !words.is_empty() { q += &format!(" AND title:({})", words.join(" AND ")) }
    let mut ask = vec![("q", q.as_str()), ("sort[]", "downloads desc"), ("rows", "150"), ("output", "json")]; for f in ["identifier", "title", "downloads", "licenseurl", "year", "subject", "description", "creator"] { ask.push(("fl[]", f)) }
    let r = net.send(Req::get(format!("{base}/advancedsearch.php?{}", query(&ask))))?;
    Ok(r.json["response"]["docs"].items().iter().filter_map(|x| movie(base, x)).collect())
}

/// Alamat berkas film dan teks dialognya. Tautan halaman arsip dibuka dan lisensinya diperiksa lagi di sumbernya.
pub fn open(net: &Net, base: &str, id: &str) -> Res<(Movie, Option<String>)> {
    let r = net.send(Req::get(format!("{base}/metadata/{}", crate::net::encode(id))))?.json; let m = &r["metadata"];
    if m.is_null() { return Err(refused("Film itu tidak ada di Internet Archive")) }
    if free(&first(&m["licenseurl"])).is_none() { return Err(refused("Film itu tidak berlabel bebas di Internet Archive, jadi tidak dipakai")) }
    let mut x = m.clone(); x["identifier"] = id.into(); let mut out = movie(base, &x).ok_or_else(|| refused("Film itu tidak cocok untuk channel umum"))?;
    let num = |v: &Value| v.text().and_then(|t| t.parse::<f64>().ok()).or(v.as_f64()).unwrap_or(0.0);
    // Gambar terbaik yang masih muat di ponsel; di bawah 200 baris terlalu buram untuk layar lebar.
    let best = r["files"].items().iter().filter(|f| f["name"].text().is_some_and(|n| n.to_lowercase().ends_with(".mp4")) && num(&f["size"]) as i64 <= HEAVY && num(&f["length"]) > 1200.0 && num(&f["height"]) >= 200.0)
        .max_by_key(|f| { let h = num(&f["height"]) as i64; (h.min(720), -(num(&f["size"]) as i64)) }).ok_or_else(|| refused("Film itu tidak punya berkas yang bisa dipakai di ponsel"))?;
    let link = |name: &str| format!("{base}/download/{}/{}", crate::net::encode(id), name.split('/').map(crate::net::encode).collect::<Vec<_>>().join("/"));
    out.uri = link(&best["name"].text().unwrap_or_default()); out.seconds = 0.0;
    let subs = r["files"].items().iter().filter_map(|f| f["name"].text()).find(|n| n.to_lowercase().ends_with(".srt")).map(|n| link(&n));
    Ok((out, subs))
}
/// Kode film dari tautan halamannya.
pub fn id_of(link: &str) -> Option<String> { let rest = link.split("archive.org/").nth(1)?; let mut p = rest.split(['/', '?', '#']); (["details", "embed"].contains(&p.next()?)).then(|| p.next().filter(|x| !x.is_empty()).map(crate::net::decode))? }

crate::shape! {
    /// number: nomor gambarnya. about: siapa, di mana, dan yang sedang terjadi. faces: wajah yang terlihat jelas. bare: ketelanjangan atau adegan seksual.
    Look { number: i64, about: String, faces: i64, violent: bool, bare: bool }
    Looked { frames: Vec<Look> }
}
/// Satu titik film, tiap beberapa detik. said: dialog yang terdengar sampai titik berikutnya.
#[derive(Debug, Clone, Default, PartialEq, serde::Serialize, serde::Deserialize)] #[serde(default)]
pub struct Scene { pub at: f64, pub about: String, pub faces: i64, pub violent: bool, pub bare: bool, pub said: String }

/// Detik yang diperiksa: rapat untuk film pendek, paling banyak 420 gambar untuk film panjang.
pub fn points(seconds: f64) -> Vec<f64> { let step = (seconds / 420.0).max(8.0); (0..).map(|i| 2.0 + i as f64 * step).take_while(|t| *t < seconds - 4.0).collect() }
pub fn question(title: &str) -> String {
    format!("Ini gambar berurutan dari film \"{title}\", masing-masing diawali nomor dan menitnya. Isi frames untuk setiap gambar dengan nomornya. about: paling banyak 16 kata bahasa Indonesia: siapa (sebut cirinya bila namanya tidak diketahui; orang yang sama disebut sama), di mana, dan yang sedang terjadi; layar judul ditulis \"tulisan judul\". \
             faces: banyaknya wajah yang jelas. violent true bila terlihat darah, luka, mayat, atau penganiayaan. bare true bila ada ketelanjangan atau adegan seksual. Hanya yang terlihat, jangan mengarang.")
}

/// Dialog dari berkas SRT: detik mulai dan ucapannya.
pub fn subtitles(srt: &str) -> Vec<(f64, String)> {
    let time = |t: &str| -> Option<f64> { let t = t.trim().replace(',', "."); let mut s = 0.0; for p in t.split(':') { s = s * 60.0 + p.parse::<f64>().ok()? } Some(s) };
    srt.replace('\r', "").split("\n\n").filter_map(|b| { let (head, text) = b.split_once("-->")?; let start = time(head.lines().last()?)?; let text = text.split_once('\n')?.1.replace('\n', " "); (!text.trim().is_empty()).then(|| (start, clean(&text))) }).collect()
}
/// Memasang dialog ke titik film tempat ia terdengar.
pub fn voiced(all: &mut [Scene], said: &[(f64, String)]) {
    for i in 0..all.len() { let end = all.get(i + 1).map_or(f64::MAX, |n| n.at); let from = if i == 0 { 0.0 } else { all[i].at }; all[i].said = take(&said.iter().filter(|(t, _)| *t >= from && *t < end).map(|x| x.1.as_str()).collect::<Vec<_>>().join(" "), 180) }
}
