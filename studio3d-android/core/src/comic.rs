//! Halaman komik dari potongan film: beberapa wajah ditata dalam panel miring yang muncul satu per satu.
use crate::busana::Dress;
use image::{Rgb, RgbImage};

/// Satu gambar film dan titik tengah wajahnya (0..1). grey: adegan berdarah, warnanya dihilangkan.
#[derive(Clone)]
pub struct Panel { pub image: RgbImage, pub face: (f32, f32), pub grey: bool }
type Quad = [(f32, f32); 4];

/// Susunan panel dalam satuan 0..1, dibaca dari kiri atas. Batasnya miring dan yang bertetangga memakai garis yang sama.
fn layout(n: usize) -> Vec<Quad> {
    match n {
        0..=2 => vec![[(0.0, 0.0), (0.56, 0.0), (0.46, 1.0), (0.0, 1.0)], [(0.56, 0.0), (1.0, 0.0), (1.0, 1.0), (0.46, 1.0)]],
        3 => vec![[(0.0, 0.0), (0.44, 0.0), (0.36, 1.0), (0.0, 1.0)], [(0.44, 0.0), (1.0, 0.0), (1.0, 0.46), (0.40, 0.54)], [(0.40, 0.54), (1.0, 0.46), (1.0, 1.0), (0.36, 1.0)]],
        4 => vec![[(0.0, 0.0), (0.62, 0.0), (0.56, 0.50), (0.0, 0.58)], [(0.62, 0.0), (1.0, 0.0), (1.0, 0.44), (0.56, 0.50)], [(0.0, 0.58), (0.42, 0.52), (0.36, 1.0), (0.0, 1.0)], [(0.42, 0.52), (1.0, 0.44), (1.0, 1.0), (0.36, 1.0)]],
        _ => vec![[(0.0, 0.0), (0.38, 0.0), (0.33, 0.54), (0.0, 0.58)], [(0.38, 0.0), (0.70, 0.0), (0.66, 0.50), (0.33, 0.54)], [(0.70, 0.0), (1.0, 0.0), (1.0, 0.46), (0.66, 0.50)], [(0.0, 0.58), (0.50, 0.52), (0.44, 1.0), (0.0, 1.0)], [(0.50, 0.52), (1.0, 0.46), (1.0, 1.0), (0.44, 1.0)]],
    }
}
/// Jarak titik ke tepi terdekat, positif di dalam.
fn depth(q: &Quad, x: f32, y: f32) -> f32 {
    (0..4).map(|i| { let (a, b) = (q[i], q[(i + 1) % 4]); let (dx, dy) = (b.0 - a.0, b.1 - a.1); ((x - a.0) * -dy + (y - a.1) * dx) / (dx * dx + dy * dy).sqrt().max(1e-3) }).fold(f32::MAX, f32::min)
}

/// Semua gambar sudah memakai sentuhan gayanya, jadi tiap halaman tinggal menatanya.
pub fn dressed(panels: Vec<Panel>, d: &Dress) -> Vec<Panel> { panels.into_iter().map(|p| Panel { image: d.paint(&p.image, p.grey), ..p }).collect() }

/// Halaman yang terisi [shown] panel pertama. Kertasnya bertitik raster di panel yang belum muncul.
pub fn page(panels: &[Panel], shown: usize, w: u32, h: u32, dress: &Dress) -> RgbImage {
    let faint: [u8; 3] = std::array::from_fn(|i| (dress.paper[i] as f32 * 0.84 + dress.ink[i] as f32 * 0.16) as u8);
    let (fw, fh) = (w as f32, h as f32); let unit = fh / 1080.0; let gap = 9.0 * unit; let line = 7.0 * unit;
    let mut out = RgbImage::from_fn(w, h, |x, y| { let s = (22.0 * unit).max(4.0); let (dx, dy) = ((x as f32 + if (y as f32 / s) as u32 % 2 == 0 { 0.0 } else { s / 2.0 }) % s - s / 2.0, y as f32 % s - s / 2.0); if dx * dx + dy * dy < (s * 0.16).powi(2) { Rgb(faint) } else { Rgb(dress.paper) } });
    for (p, q) in panels.iter().zip(layout(panels.len())) .take(shown) {
        let q: Quad = q.map(|(x, y)| (x * fw, y * fh)); let (iw, ih) = (p.image.width() as f32, p.image.height() as f32); if iw < 2.0 || ih < 2.0 { continue }
        let (l, r) = (q.iter().map(|a| a.0).fold(f32::MAX, f32::min), q.iter().map(|a| a.0).fold(0.0, f32::max)); let (t, b) = (q.iter().map(|a| a.1).fold(f32::MAX, f32::min), q.iter().map(|a| a.1).fold(0.0, f32::max));
        // Sedikit lebih besar dari panelnya, supaya wajah mengisi panel tanpa tepi kosong.
        let k = ((r - l) / iw).max((b - t) / ih) * 1.18; let (vw, vh) = ((r - l) / k, (b - t) / k);
        let (ox, oy) = ((p.face.0 * iw - vw / 2.0).clamp(0.0, iw - vw), (p.face.1 * ih - vh * 0.45).clamp(0.0, ih - vh));
        for y in t as u32..(b.ceil() as u32).min(h) { for x in l as u32..(r.ceil() as u32).min(w) {
            let d = depth(&q, x as f32 + 0.5, y as f32 + 0.5); if d < gap { continue }
            let c = if d < gap + line { Rgb(dress.ink) } else {
                let (u, v) = ((ox + (x as f32 - l) / k).clamp(0.0, iw - 1.001), (oy + (y as f32 - t) / k).clamp(0.0, ih - 1.001)); let (i, j, a, e) = (u as u32, v as u32, u.fract(), v.fract());
                let at = |x: u32, y: u32, c: usize| p.image.get_pixel(x.min(p.image.width() - 1), y.min(p.image.height() - 1)).0[c] as f32;
                let mut rgb = [0f32; 3]; for (n, o) in rgb.iter_mut().enumerate() { *o = (at(i, j, n) * (1.0 - a) + at(i + 1, j, n) * a) * (1.0 - e) + (at(i, j + 1, n) * (1.0 - a) + at(i + 1, j + 1, n) * a) * e }
                Rgb(rgb.map(|v| v as u8))
            };
            out.put_pixel(x, y, c)
        } }
    }
    out
}
