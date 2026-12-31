//! Busana cerita film: gaya Lemo-Opuscar pilihan pemilik dipakai di kotak teks dan halaman panel. Adegan filmnya sendiri tetap asli.
//! Warnanya dibaca dari panduan gaya itu, dan sentuhan gambarnya dihitung di ponsel, jadi tidak ada token AI yang dipakai.
use image::{Rgb, RgbImage};

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Touch { Asli, Komik, Manga, Kartun, Sketsa, Garis, Lukis, Cetak, Cahaya, Piksel, Lama }
/// paper: kertas dan dasar kotak teks, ink: garis dan huruf, accent: satu warna yang menonjol.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Dress { pub paper: [u8; 3], pub ink: [u8; 3], pub accent: [u8; 3], pub touch: Touch }
/// Tanpa gaya pilihan: komik berwarna di kertas putih.
impl Default for Dress { fn default() -> Dress { Dress { paper: [246, 246, 244], ink: [14, 14, 18], accent: [14, 14, 18], touch: Touch::Komik } } }

fn light(c: [u8; 3]) -> f32 { (c[0] as f32 * 0.299 + c[1] as f32 * 0.587 + c[2] as f32 * 0.114) / 255.0 }
fn vivid(c: [u8; 3]) -> f32 { let (a, b) = (*c.iter().max().unwrap() as f32, *c.iter().min().unwrap() as f32); if a < 60.0 { 0.0 } else { (a - b) / a } }
/// Kontras menurut WCAG.
pub fn contrast(a: [u8; 3], b: [u8; 3]) -> f32 {
    let l = |c: [u8; 3]| { let f = |v: u8| { let v = v as f32 / 255.0; if v <= 0.03928 { v / 12.92 } else { ((v + 0.055) / 1.055).powf(2.4) } }; 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2]) };
    let (a, b) = (l(a) + 0.05, l(b) + 0.05); a.max(b) / a.min(b)
}
fn mix(a: [u8; 3], b: [u8; 3], t: f32) -> Rgb<u8> { let t = t.clamp(0.0, 1.0); Rgb(std::array::from_fn(|i| (a[i] as f32 * (1.0 - t) + b[i] as f32 * t).round() as u8)) }
/// Warna #rrggbb di satu baris. Warna kunci yang nanti dihapus (hijau atau merah murni) bukan bagian gayanya.
fn hexes(line: &str) -> Vec<[u8; 3]> {
    line.split('#').skip(1).filter_map(|p| { let h = p.get(..6)?; if !h.bytes().all(|b| b.is_ascii_hexdigit()) || p.as_bytes().get(6).is_some_and(|b| b.is_ascii_hexdigit()) { return None } let n = u32::from_str_radix(h, 16).ok()?; Some([(n >> 16) as u8, (n >> 8) as u8, n as u8]) })
        .filter(|c| !matches!(c, [0, 255, 0] | [255, 0, 0] | [255, 0, 255] | [0, 0, 255])).collect()
}

impl Dress {
    /// Kelompoknya menentukan sentuhan dan warna dasar; panduannya, bila menyebut warna, menggantikan warna dasar itu.
    pub fn of(slug: &str, group: &str, guide: &str) -> Dress {
        let make = |paper, ink, accent, touch| Dress { paper, ink, accent, touch };
        let base = match (slug, group) {
            ("manga-panels" | "one-bit-dither", _) => make([243, 240, 232], [18, 18, 18], [240, 60, 30], Touch::Manga),
            ("ascii-crt", _) => make([8, 18, 12], [120, 255, 170], [255, 190, 80], Touch::Piksel), ("blueprint", _) => make([18, 58, 112], [232, 242, 255], [255, 214, 90], Touch::Garis),
            ("chalkboard", _) => make([34, 56, 48], [240, 240, 230], [255, 214, 120], Touch::Sketsa), ("neon-tubes", _) => make([14, 10, 28], [255, 236, 250], [255, 64, 170], Touch::Cahaya),
            (_, "Kartun") => make([255, 247, 224], [32, 26, 44], [236, 92, 60], Touch::Kartun), (_, "Sketsa dan papan") => make([250, 248, 240], [36, 36, 44], [52, 110, 210], Touch::Sketsa),
            (_, "Lukisan") => make([246, 236, 214], [58, 42, 36], [190, 84, 52], Touch::Lukis), (_, "Kerajinan") => make([244, 230, 200], [46, 26, 22], [186, 40, 36], Touch::Cetak),
            (_, "Cetakan" | "Grafis") => make([242, 232, 210], [26, 30, 50], [226, 78, 48], Touch::Cetak), (_, "Diagram" | "Data dan peta") => make([244, 244, 238], [30, 42, 66], [220, 84, 40], Touch::Garis),
            (_, "Alat dan bukti") => make([14, 20, 24], [214, 236, 230], [80, 220, 180], Touch::Cahaya), (_, "Cahaya" | "Layar") => make([10, 12, 26], [232, 240, 255], [70, 200, 255], Touch::Cahaya),
            (_, "Gim") => make([26, 22, 48], [250, 246, 224], [255, 196, 60], Touch::Piksel), (_, "Film lama" | "Dokumenter") => make([232, 222, 200], [28, 24, 22], [176, 52, 40], Touch::Lama),
            (_, "Miniatur") => make([255, 250, 240], [40, 40, 52], [240, 120, 70], Touch::Asli), _ => return Dress::default(),
        };
        base.tinted(guide)
    }
    fn tinted(self, guide: &str) -> Dress {
        let (mut paper, mut ink, mut all) = (None, None, vec![]);
        for l in guide.lines() {
            let found = hexes(l); if found.is_empty() { continue } let low = l.to_lowercase(); let near = |words: &[&str]| words.iter().any(|w| low.split(|c: char| !c.is_alphanumeric()).any(|x| x == *w));
            if paper.is_none() && near(&["paper", "background", "ground", "canvas", "bg"]) { paper = Some(found[0]) }
            if ink.is_none() && near(&["ink", "line", "lines", "text", "outline"]) { ink = found.iter().rev().find(|c| Some(**c) != paper).copied() }
            all.extend(found)
        }
        if all.len() < 3 { return self } let paper = paper.unwrap_or(self.paper);
        // Hurufnya harus selalu terbaca di atas kertasnya.
        let ink = [ink, all.iter().copied().max_by(|a, b| contrast(*a, paper).total_cmp(&contrast(*b, paper))), Some([18, 18, 22]), Some([250, 250, 246])].into_iter().flatten().find(|c| contrast(*c, paper) >= 6.0).unwrap_or(if light(paper) > 0.45 { [0; 3] } else { [255; 3] });
        let accent = all.into_iter().filter(|c| *c != paper && *c != ink && contrast(*c, paper) >= 1.6).max_by(|a, b| (vivid(*a) * (0.5 + light(*a))).total_cmp(&(vivid(*b) * (0.5 + light(*b))))).filter(|c| vivid(*c) > 0.35).unwrap_or(self.accent);
        Dress { paper, ink, accent, touch: self.touch }
    }

    /// Satu gambar film dengan sentuhan gaya ini. [grey]: adegan berdarah, warnanya dibuang lebih dulu.
    pub fn paint(&self, from: &RgbImage, grey: bool) -> RgbImage {
        let (w, h) = from.dimensions(); let mut src = from.clone(); if w < 4 || h < 4 { return src }
        if grey { for p in src.pixels_mut() { let g = (light(p.0) * 255.0) as u8; p.0 = [g; 3] } }
        // Film yang gelap diratakan dulu terangnya, supaya wajahnya tidak hilang jadi hitam. Warna aslinya hanya dipertahankan di komik biasa.
        if !matches!(self.touch, Touch::Asli | Touch::Komik) {
            let mut all: Vec<f32> = src.pixels().step_by(7).map(|p| light(p.0)).collect(); all.sort_by(f32::total_cmp); let part = |t: f32| all[((all.len() - 1) as f32 * t) as usize]; let (low, high) = (part(0.03), part(0.97)); let span = (high - low).max(0.12);
            let bend = (0.46f32.ln() / ((part(0.5) - low) / span).clamp(0.05, 0.95).ln()).clamp(0.45, 1.6);
            for p in src.pixels_mut() { let l = light(p.0).max(0.004); let k = (((l - low) / span).clamp(0.0, 1.0).powf(bend) / l).min(5.0); p.0 = p.0.map(|v| (v as f32 * k).min(255.0) as u8) }
        }
        let tone: Vec<f32> = src.pixels().map(|p| ((light(p.0) - 0.5) * 1.22 + 0.54).clamp(0.0, 1.0)).collect(); let at = |x: i32, y: i32| tone[(y.clamp(0, h as i32 - 1) as u32 * w + x.clamp(0, w as i32 - 1) as u32) as usize];
        // Kekuatan tepi di satu titik; jarak ambilnya mengikuti lebar gambar.
        let k = (w as i32 / 480).max(1); let edge = |x: u32, y: u32| { let (x, y) = (x as i32, y as i32); let g = |dx: i32, dy: i32| at(x + dx * k, y + dy * k); let (a, b) = (g(1, -1) + 2.0 * g(1, 0) + g(1, 1) - g(-1, -1) - 2.0 * g(-1, 0) - g(-1, 1), g(-1, 1) + 2.0 * g(0, 1) + g(1, 1) - g(-1, -1) - 2.0 * g(0, -1) - g(1, -1)); (a * a + b * b).sqrt() };
        let line = |x: u32, y: u32| ((edge(x, y) - 0.22) * 2.4).clamp(0.0, 1.0); let cell = (w as f32 / 130.0).max(3.0);
        // Titik raster miring: makin gelap makin besar.
        let dot = |x: u32, y: u32, dark: f32| { let (u, v) = ((x as f32 + y as f32) * 0.7071, (x as f32 - y as f32) * 0.7071); let (a, b) = (u.rem_euclid(cell) / cell - 0.5, v.rem_euclid(cell) / cell - 0.5); (a * a + b * b).sqrt() < dark.clamp(0.0, 1.0).sqrt() * 0.62 };
        let own = |p: [u8; 3]| -> [u8; 3] { p.map(|v| (((v as f32 / 255.0 - 0.5) * 1.22 + 0.52).clamp(0.0, 1.0) * 255.0) as u8) }; let (paper, ink, accent) = (self.paper, self.ink, self.accent); let dark = light(paper) < light(ink); let (deep, bright) = if dark { (paper, ink) } else { (ink, paper) };
        match self.touch {
            Touch::Asli | Touch::Komik => RgbImage::from_fn(w, h, |x, y| Rgb(own(src.get_pixel(x, y).0))),
            Touch::Manga => RgbImage::from_fn(w, h, |x, y| { let l = at(x as i32, y as i32); if l < 0.24 || line(x, y) > 0.55 || l < 0.66 && dot(x, y, (0.72 - l) * 1.1) { Rgb(ink) } else { Rgb(paper) } }),
            Touch::Kartun => { let flat = smooth(&src, 2); RgbImage::from_fn(w, h, |x, y| { let c = own(flat.get_pixel(x, y).0); let l = light(c).max(0.02); let step = ((l * 5.0).round() / 5.0).max(0.08) / l; mix(c.map(|v| (v as f32 * step).min(255.0) as u8), ink, line(x, y) * 0.9) }) }
            Touch::Sketsa => RgbImage::from_fn(w, h, |x, y| { let l = if dark { 1.0 - at(x as i32, y as i32) } else { at(x as i32, y as i32) }; let hatch = l < 0.5 && ((x + y) as f32).rem_euclid(cell) < cell * (0.6 - l) || l < 0.22 && (x as f32 - y as f32).rem_euclid(cell) < cell * 0.3; mix(paper, ink, line(x, y).max(if hatch { 0.6 } else { 0.0 })) }),
            Touch::Garis => RgbImage::from_fn(w, h, |x, y| { let l = at(x as i32, y as i32); let tint = mix(paper, accent, if dark { l * 0.22 } else { (1.0 - l) * 0.28 }).0; mix(tint, ink, line(x, y)) }),
            Touch::Lukis => { let flat = smooth(&src, (w as i32 / 240).clamp(2, 4)); RgbImage::from_fn(w, h, |x, y| mix(own(flat.get_pixel(x, y).0), paper, 0.10)) }
            Touch::Cetak => RgbImage::from_fn(w, h, |x, y| { let l = at(x as i32, y as i32); let l = if dark { 1.0 - l } else { l }; if l < 0.26 || line(x, y) > 0.7 { Rgb(ink) } else if l < 0.62 { if dot(x, y, (0.66 - l) * 0.9) { Rgb(ink) } else { mix(paper, accent, 0.85) } } else { Rgb(paper) } }),
            Touch::Cahaya => RgbImage::from_fn(w, h, |x, y| { let l = at(x as i32, y as i32); mix(mix(deep, accent, l * 0.45).0, if l > 0.6 { bright } else { accent }, line(x, y).max((l - 0.86) * 4.0)) }),
            Touch::Piksel => { let size = (w / 150).max(3); const BAYER: [f32; 4] = [0.0, 0.5, 0.75, 0.25]; RgbImage::from_fn(w, h, |x, y| { let (i, j) = (x / size, y / size); let c = own(src.get_pixel((i * size + size / 2).min(w - 1), (j * size + size / 2).min(h - 1)).0); let shift = BAYER[(i % 2 + j % 2 * 2) as usize] - 0.375; mix(c.map(|v| ((v as f32 / 51.0 + shift).round().clamp(0.0, 5.0) * 51.0) as u8), accent, 0.06) }) }
            Touch::Lama => RgbImage::from_fn(w, h, |x, y| { let mut n = x.wrapping_mul(374_761_393).wrapping_add(y.wrapping_mul(668_265_263)); n = (n ^ n >> 13).wrapping_mul(1_274_126_177); let grain = ((n ^ n >> 16) & 255) as f32 / 255.0 - 0.5; mix(deep, bright, at(x as i32, y as i32) + grain * 0.10) }),
        }
    }
}

/// Penghalus yang menjaga tepi: tiap titik memakai rata-rata dari sudut sekitarnya yang paling seragam.
fn smooth(src: &RgbImage, r: i32) -> RgbImage {
    let (w, h) = (src.width() as i32, src.height() as i32);
    RgbImage::from_fn(w as u32, h as u32, |x, y| {
        let (x, y) = (x as i32, y as i32); let mut best = (f32::MAX, [0f32; 3]);
        for (sx, sy) in [(-1, -1), (1, -1), (-1, 1), (1, 1)] {
            let (mut sum, mut l1, mut l2, mut n) = ([0f32; 3], 0f32, 0f32, 0f32);
            for j in 0..=r { for i in 0..=r { let c = src.get_pixel((x + i * sx).clamp(0, w - 1) as u32, (y + j * sy).clamp(0, h - 1) as u32).0; for k in 0..3 { sum[k] += c[k] as f32 } let l = light(c); l1 += l; l2 += l * l; n += 1.0 } }
            let spread = l2 / n - (l1 / n).powi(2); if spread < best.0 { best = (spread, sum.map(|v| v / n)) }
        }
        Rgb(best.1.map(|v| v as u8))
    })
}
