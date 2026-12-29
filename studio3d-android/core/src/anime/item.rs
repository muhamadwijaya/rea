//! Benda 2D: gambar vektor dari pustaka gratis atau buatan AI, dan foto produk, semuanya diberi garis tepi supaya menyatu dengan filmnya.
use super::ink::*;
use resvg::{tiny_skia::{Pixmap, PixmapPaint, PremultipliedColorU8, Transform}, usvg};
use std::path::Path;

const SIDE: f32 = 460.0; const PAD: f32 = 26.0;

/// Gambar vektor yang sah: bisa dibaca, ukurannya wajar, dan tidak kosong.
pub fn sound(svg: &str) -> bool { svg.len() < 200_000 && drawn(svg.as_bytes()).is_some_and(|m| m.pixels().iter().filter(|p| p.alpha() > 60).count() > 900) }
/// Berkas luar yang disebut di dalamnya tidak pernah dibuka.
fn drawn(svg: &[u8]) -> Option<Pixmap> {
    let tree = usvg::Tree::from_data_nested(svg, &usvg::Options::default(), &usvg::Resolvers::default()).ok()?; let b = tree.root().abs_layer_bounding_box()?; let (w, h) = (b.width(), b.height()); if !(w > 0.5 && h > 0.5 && w.is_finite() && h.is_finite()) { return None }
    let k = SIDE / w.max(h); let mut m = Pixmap::new((w * k + PAD * 2.0) as u32, (h * k + PAD * 2.0) as u32)?; resvg::render(&tree, Transform::from_row(k, 0.0, 0.0, k, PAD - b.x() * k, PAD - b.y() * k), &mut m.as_mut()); Some(m)
}
/// Foto menjadi kartu berbingkai putih.
fn card(b: &[u8]) -> Option<Pixmap> {
    let i = image::load_from_memory(b).ok()?.thumbnail(SIDE as u32, SIDE as u32).to_rgba8(); let (w, h) = i.dimensions(); let frame = 14.0; let mut m = Pixmap::new(w + (PAD * 2.0) as u32 + 28, h + (PAD * 2.0) as u32 + 28)?; { let mut k = Ink::new(m.as_mut()); k.fill(&rect(PAD, PAD, w as f32 + frame * 2.0, h as f32 + frame * 2.0), 0xFFFFFF) }
    let mut photo = Pixmap::new(w, h)?; for (p, q) in photo.pixels_mut().iter_mut().zip(i.pixels()) { let a = q.0[3] as u32; let f = |c: u8| (c as u32 * a / 255) as u8; *p = PremultipliedColorU8::from_rgba(f(q.0[0]), f(q.0[1]), f(q.0[2]), a as u8)? }
    m.draw_pixmap((PAD + frame) as i32, (PAD + frame) as i32, photo.as_ref(), &PixmapPaint::default(), Transform::identity(), None); Some(m)
}

/// Satu benda setinggi 100 dengan alasnya di (0,0); yang lebih lebar dari tingginya dibatasi lebarnya.
pub fn load(f: &Path) -> Option<Sprite> {
    let b = std::fs::read(f).ok()?; let kind = f.extension()?.to_str()?.to_ascii_lowercase(); let m = match kind.as_str() { "svg" => drawn(&b)?, "png" | "jpg" | "jpeg" => card(&b)?, _ => return None };
    // Siluet gelap yang digeser ke segala arah menjadi garis tepi luarnya.
    let mut shape = m.clone(); let (r, g, l) = ((LINE >> 16) as u8, (LINE >> 8) as u8, LINE as u8); for p in shape.pixels_mut() { let a = p.alpha(); let c = |x: u8| (x as u32 * a as u32 / 255) as u8; if let Some(q) = PremultipliedColorU8::from_rgba(c(r), c(g), c(l), a) { *p = q } }
    let mut out = Pixmap::new(m.width(), m.height())?; for ring in [4.0f32, 8.0] { for i in 0..20 { let a = i as f32 / 20.0 * std::f32::consts::TAU; out.draw_pixmap((a.cos() * ring).round() as i32, (a.sin() * ring).round() as i32, shape.as_ref(), &PixmapPaint::default(), Transform::identity(), None) } }
    out.draw_pixmap(0, 0, m.as_ref(), &PixmapPaint::default(), Transform::identity(), None);
    let (w, h) = (out.width() as f32, out.height() as f32); let px = (h - PAD * 1.4).max((w - PAD * 1.4) * 0.74) / 100.0; Some(Sprite::of(out, px, (w / 2.0, h - PAD * 0.7)))
}
