//! Langit, tanah, cahaya, dan efek gambar tangan: asap, debu, garis laju, garis fokus, dan jurus.
use super::{body::{marks, Hero, Pose}, ink::*, land::Land, Cam};
use crate::model::{Act, Effect, Hour, Place};
use resvg::tiny_skia::Transform;
use std::f32::consts::TAU;

pub fn sky(k: &mut Ink, l: &Land, c: &Cam, t: f32) {
    let y = (c.h * c.sky).max(c.h * 0.2); k.t = Transform::identity(); k.tint = [1.0; 3]; k.to.fill(paint(l.sky[2], 1.0)); let m = y * 0.55; k.fade(&rect(0.0, -1.0, c.w, m + 2.0), (0.0, 0.0), (0.0, m), (l.sky[0], 1.0), (l.sky[1], 1.0)); k.fade(&rect(0.0, m, c.w, y - m + 2.0), (0.0, m), (0.0, y), (l.sky[1], 1.0), (l.sky[2], 1.0));
    if l.stars { for i in 0..110 { let mut d = noise(i, 77); let (x, sy) = (d.unit() * c.w, d.unit() * y * 1.02); let r = d.of(0.0008, 0.0024) * c.w; k.wash(&oval((x, sy), r, r), 0xFFFFFF, 0.5 + 0.5 * (t * d.of(1.0, 3.0) + i as f32).sin().abs()) } }
    if let Some(((sx, sy), r, color)) = l.sun { let at = (c.w * sx, y * sy / 0.5); let r = r * c.w; k.glow(at, r * 4.6, color, 0.5); k.fill(&oval(at, r, r), color); if l.hour == Hour::MALAM { for (x, y, q) in [(-0.3, -0.2, 0.2), (0.3, 0.3, 0.26), (0.1, -0.5, 0.13)] { k.wash(&oval((at.0 + x * r, at.1 + y * r), q * r, q * r), 0xD8CFA8, 0.8) } } }
}

pub fn ground(k: &mut Ink, l: &Land, c: &Cam) {
    let Some((near, far)) = l.ground else { return }; let top = c.at(0.0, 0.0, l.end).1; if top >= c.h { return }
    k.fade(&rect(0.0, top, c.w, c.h - top + 1.0), (0.0, top), (0.0, mix(top, c.h, 0.55)), (far, 1.0), (near, 1.0));
    for (a, b, color) in &l.bands { let (y1, y0) = (if c.far + a < 20.0 { c.h } else { c.at(0.0, 0.0, *a).1.min(c.h) }, c.at(0.0, 0.0, *b).1.max(top)); if y1 > y0 { k.fill(&rect(0.0, y0, c.w, y1 - y0), *color) } }
    if let Some(p) = l.planks { let n = 60.0; let half = c.w / 2.0 / c.scale(l.end) + n; let (a, b) = (((c.x - half * 1.2) / n).floor() as i32, ((c.x + half * 1.2) / n).ceil() as i32); let close = (40.0 - c.far).max(-900.0); let w = c.w * 0.0028; for i in a..=b { k.pen(&line(&[c.at(i as f32 * n, 0.0, l.end), c.at(i as f32 * n, 0.0, close)]), p, w, 0.75) } if matches!(l.place, Place::DAPUR | Place::LAB) { for i in 0..9 { let y = c.at(0.0, 0.0, l.end - 62.0 * i as f32).1; if y < c.h { k.pen(&line(&[(0.0, y), (c.w, y)]), p, w, 0.75) } } } }
}

/// Berkas cahaya dari sela daun atau permukaan air.
pub fn rays(k: &mut Ink, l: &Land, t: f32) {
    let (c, a) = match (l.place, l.hour) { (Place::BAWAH_LAUT, _) => (0xD8FFFF, 0.13), (Place::HUTAN | Place::BAMBU, h) if h != Hour::MALAM => (0xFFF6C0, 0.15), (Place::GUA, _) => (0xAFC6FF, 0.07), _ => return }; let (w, h) = (k.to.width() as f32, k.to.height() as f32);
    for i in 0..5 { let x = w * (0.06 + 0.24 * i as f32) + (t * 0.35 + i as f32).sin() * w * 0.03; let q = w * (0.05 + 0.03 * (i % 3) as f32); let p = poly(&[(x, -4.0), (x + q, -4.0), (x + q * 2.4 - w * 0.26, h * 0.78), (x - w * 0.3, h * 0.78)]); k.fade(&p, (0.0, 0.0), (0.0, h * 0.78), (c, a * (1.0 + 0.4 * (t * 0.7 + i as f32 * 2.0).sin())), (c, 0.0)) }
}

fn puffs(k: &mut Ink, at: V, r: f32, q: f32, n: usize, seed: u64, flat: f32) {
    let a = (1.0 - q).powf(0.7); let all: Vec<(V, f32)> = (0..n).map(|i| { let mut d = noise(i as i64, seed); let g = i as f32 / n as f32 * TAU + d.of(-0.3, 0.3); let far = r * mix(0.35, 1.15, ease(q.powf(0.5))) * d.of(0.6, 1.0); ((at.0 + g.cos() * far, at.1 + g.sin() * far * flat - q * r * 0.2), r * d.of(0.3, 0.5) * mix(1.1, 0.35, q)) }).collect();
    let w = r * 0.035; for (p, s) in &all { k.wash(&oval(*p, s + w, s + w), LINE, a) } for (p, s) in &all { k.wash(&oval(*p, *s, *s), 0xD5DAE6, a) } for (p, s) in &all { k.wash(&oval((p.0 + s * 0.14, p.1 - s * 0.2), s * 0.78, s * 0.72), 0xFFFFFF, a) }
}
/// Gumpalan asap saat sebuah benda dipanggil muncul.
pub fn poof(k: &mut Ink, at: V, r: f32, age: f32, seed: u64) { if !(0.0..0.62).contains(&age) { return } let keep = k.tint; k.tint = [1.0; 3]; puffs(k, at, r, age / 0.62, 11, seed, 0.8); k.tint = keep }
pub fn shine(k: &mut Ink, at: V, r: f32, age: f32) { if !(0.4..1.2).contains(&age) { return } let q = (age - 0.4) / 0.8; for (x, y, s) in [(-0.42, -0.95, 1.0), (0.46, -0.7, 0.7), (0.3, -0.12, 0.6)] { star(k, (at.0 + x * r, at.1 + y * r), r * 0.11 * s * (q * TAU / 2.0).sin(), 0xFFFBE0) } }
fn star(k: &mut Ink, c: V, r: f32, color: u32) { if r < 0.4 { return } let p: Vec<V> = (0..8).map(|i| { let a = i as f32 * TAU / 8.0; let q = if i % 2 == 0 { r } else { r * 0.24 }; (c.0 + a.sin() * q, c.1 - a.cos() * q) }).collect(); k.wash(&poly(&p), color, 0.95) }

/// Debu, percikan, dan tenaga di sekitar satu pemain.
#[allow(clippy::too_many_arguments)]
pub fn around(k: &mut Ink, act: Act, order: usize, h: &Hero, p: &Pose, c: &Cam, (x, z): V, flip: bool, t: f32, pace: f32) {
    let s = c.scale(z); let d = if flip { -1.0 } else { 1.0 }; let (_, hand, chest) = marks(h, p); let keep = k.tint; k.tint = [1.0; 3];
    match act {
        Act::LARI => for i in 0..4 { let age = (t * 5.0 + i as f32 * 0.25 + order as f32 * 0.4).fract(); let at = c.at(x - 30.0 - age * pace * 0.32, -6.0 - age * 10.0, z); puffs(k, at, 17.0 * s * (0.6 + age), age, 5, i + order as u64 * 9, 0.6) },
        Act::MENDARAT if t > 0.5 && t < 1.2 => { let q = (t - 0.5) / 0.7; for g in [-1.0, 1.0] { puffs(k, c.at(x + g * mix(20.0, 130.0, ease(q)), -8.0, z), 44.0 * s, q, 7, 40 + order as u64, 0.5) } }
        Act::BERTARUNG if order == 0 => { let r = t.rem_euclid(super::body::ROUND); for hit in [0.5, 0.95, 1.4] { if r >= hit && r < hit + 0.2 { let q = (r - hit) / 0.2; let at = c.at(x + 42.0, -112.0, z); burst(k, at, 60.0 * s * mix(0.7, 1.35, q), 1.0 - q, 0xFFE27A) } } }
        Act::BERLATIH if order == 0 => { let r = t.rem_euclid(super::body::ROUND); for hit in [0.35, 0.95, 1.6] { if r >= hit && r < hit + 0.17 { let at = c.at(x + d * (hand.0 + 12.0), if hit == 0.95 { -106.0 } else { hand.1 }, z); burst(k, at, 34.0 * s, 1.0 - (r - hit) / 0.17, 0xFFFFFF) } } }
        Act::JURUS if order == 0 => {
            let at = c.at(x + d * hand.0, hand.1, z); let flick = 1.0 + 0.12 * (t * 40.0).sin();
            if t < 1.18 { let q = ease((t - 0.55) / 0.6); if q > 0.0 { orb(k, at, 21.0 * s * q * flick, h.power, t); for i in 0..9 { let g = i as f32 / 9.0 * TAU + t * 5.0; let far = 95.0 * (1.0 - (t * 2.4 + i as f32 * 0.37).fract()) * s; k.wash(&oval((at.0 + g.cos() * far, at.1 + g.sin() * far), 2.6 * s, 2.6 * s), lit(h.power, 0.4), q) } } }
            else { let age = t - 1.18; if age < 1.0 { let q = age; let end = c.at(x + d * (hand.0 + 60.0 + 900.0 * q), hand.1, z); let wide = 34.0 * s * (1.0 - q) * flick; for (w, col, a) in [(1.9, h.power, 0.35), (1.0, h.power, 0.9), (0.5, 0xFFFFFF, 1.0)] { k.wash(&limb(at, end, wide * w * 0.6, wide * w), col, a * (1.0 - q * 0.5)) } ring(k, at, 170.0 * s * ease(q), 9.0 * s * (1.0 - q), h.power, 1.0 - q) } orb(k, at, 11.0 * s * flick, h.power, t) }
            let base = c.at(x, 0.0, z); for i in 0..7 { let q = (t * 1.7 + i as f32 / 7.0).fract(); let g = (i as f32 * 2.4).sin() * 62.0; k.pen(&line(&[(base.0 + g * s, base.1 - q * 170.0 * s), (base.0 + g * s, base.1 - (q * 170.0 + 26.0) * s)]), h.power, 3.0 * s, (1.0 - q) * 0.8 * ((t - 0.3) * 2.0).clamp(0.0, 1.0)) }
        }
        Act::MELEMPAR if order == 0 => { let r = t.rem_euclid(1.9); if r > 0.78 && r < 1.2 { let q = (r - 0.78) / 0.42; for y in [-8.0, 4.0, 15.0] { let m = c.at(x + d * (hand.0 + 30.0 + q * 620.0), hand.1 + y * (1.0 + q * 2.0), z); let l = 15.0 * s * d; k.both(&poly(&[(m.0 + l, m.1), (m.0 - l * 0.3, m.1 - 4.4 * s), (m.0 - l * 0.9, m.1), (m.0 - l * 0.3, m.1 + 4.4 * s)]), 0xC4CEDA); k.pen(&line(&[(m.0 - l * 1.2, m.1), (m.0 - l * 4.4, m.1)]), 0xFFFFFF, 2.0 * s, 0.7) } } }
        Act::TERKEJUT if t < 0.9 && order == 0 => { let e = c.at(x, chest.1 - 78.0, z); for a in [-50.0f32, -20.0, 20.0, 50.0] { let g = a.to_radians(); let f = |r: f32| (e.0 + g.sin() * r * s, e.1 - g.cos() * r * s); k.pen(&line(&[f(26.0), f(44.0)]), 0xFFFFFF, 6.4 * s, 1.0); k.pen(&line(&[f(26.0), f(44.0)]), 0xF2A92C, 3.4 * s, 1.0) } }
        _ => {}
    }
    k.tint = keep;
}
fn orb(k: &mut Ink, at: V, r: f32, c: u32, t: f32) { k.glow(at, r * 3.4, c, 0.7); k.fill(&oval(at, r, r), lit(c, 0.25)); k.fill(&oval(at, r * 0.62, r * 0.62), 0xFFFFFF); for i in 0..3 { let g = t * 13.0 + i as f32 * TAU / 3.0; let p: Vec<V> = (0..7).map(|j| { let q = j as f32 / 6.0; let a = g + q * 2.4; (at.0 + a.cos() * r * (0.5 + q * 0.9), at.1 + a.sin() * r * (0.5 + q * 0.9)) }).collect(); k.pen(&curve(&p, false), 0xFFFFFF, r * 0.14, 0.9) } }
fn ring(k: &mut Ink, at: V, r: f32, w: f32, c: u32, a: f32) { k.pen(&oval(at, r, r * 0.92), c, w * 2.0, a * 0.5); k.pen(&oval(at, r, r * 0.92), 0xFFFFFF, w, a) }
fn burst(k: &mut Ink, at: V, r: f32, a: f32, c: u32) { let f = |r: f32, seed: u64| poly(&(0..22).map(|i| { let mut d = noise(i, seed); let g = i as f32 / 22.0 * TAU; let q = if i % 2 == 0 { d.of(0.8, 1.25) } else { 0.42 }; (at.0 + g.cos() * r * q, at.1 + g.sin() * r * q) }).collect::<Vec<_>>()); k.wash(&f(r * 1.12, 3), LINE, a); k.wash(&f(r, 3), c, a); k.wash(&f(r * 0.62, 5), 0xFFFFFF, a) }

/// Yang beterbangan di udara menurut tempat dan suasananya.
pub fn air(k: &mut Ink, l: &Land, e: Effect, c: &Cam, t: f32, seed: u64) {
    #[derive(Clone, Copy, PartialEq)] enum F { Leaf(u32), Snow, Rain, Bubble, Ember, Glow, Paper, Mote }
    let kind = match e { Effect::HUJAN | Effect::CIPRATAN => F::Rain, Effect::SALJU => F::Snow, Effect::GELEMBUNG => F::Bubble, Effect::API | Effect::PERCIKAN | Effect::LEDAKAN => F::Ember, Effect::CONFETTI | Effect::KOIN | Effect::HATI => F::Paper, Effect::KUNANG_KUNANG | Effect::AURA | Effect::LISTRIK => F::Glow,
        _ => match (l.place, l.hour) { (Place::BAWAH_LAUT, _) => F::Bubble, (Place::GUNUNG_SALJU, _) => F::Snow, (Place::GUA | Place::ANGKASA | Place::DALAM_TUBUH, _) => F::Glow, (Place::RUMAH | Place::DAPUR | Place::LAB | Place::DOJO | Place::KOTA | Place::TEBING | Place::PANTAI, _) => F::Mote, (_, Hour::MALAM) => F::Glow, (Place::KUIL, _) => F::Leaf(0xF29AB0), (Place::DESA | Place::PASAR | Place::ATAP, _) => F::Leaf(0xF2A7B8), _ => F::Leaf(0x8CBF4A) } };
    let n = match kind { F::Rain => 110, F::Snow => 80, F::Mote => 26, F::Leaf(_) => 26, _ => 40 };
    for i in 0..n {
        let mut d = noise(i, seed * 13 + 5); let far = d.of(0.5, 1.6); let (px, py, v) = (d.unit(), d.unit(), d.of(0.7, 1.3)); let (dx, dy) = match kind { F::Leaf(_) => (0.16, 0.11), F::Snow => (0.05, 0.13), F::Rain => (-0.12, 1.9), F::Bubble => (0.01, -0.16), F::Ember => (0.05, -0.2), F::Glow => (0.015, -0.02), F::Paper => (0.03, 0.22), F::Mote => (0.02, 0.012) };
        // Bergeser berlawanan dengan kamera supaya terasa berada di ruang yang sama.
        let x = ((px + dx * t * v + (t * v + i as f32).sin() * 0.012 - c.x * 0.0006 * far).rem_euclid(1.1) - 0.05) * c.w; let y = ((py + dy * t * v).rem_euclid(1.1) - 0.05) * c.h; let u = c.w * 0.01 * far; let spin = t * 3.0 * v + i as f32;
        match kind {
            F::Leaf(col) => { let (a, b) = (spin.cos() * u * 1.25, spin.sin() * u * 0.8); let g = (-b * 0.55, a * 0.55); k.wash(&curve(&[(x - a, y - b), (x + g.0, y + g.1), (x + a, y + b), (x - g.0, y - g.1)], true), if i % 3 == 0 { dark(col, 0.2) } else { col }, 0.95) }
            F::Snow => k.wash(&oval((x, y), u * 0.5, u * 0.5), 0xFFFFFF, 0.9), F::Rain => k.pen(&line(&[(x, y), (x - u * 0.5, y + u * 6.0)]), 0xE4F2FF, u * 0.18, 0.55), F::Bubble => { k.pen(&oval((x, y), u * 0.8, u * 0.8), 0xF0FFFF, u * 0.14, 0.8); k.wash(&oval((x - u * 0.25, y - u * 0.25), u * 0.18, u * 0.18), 0xFFFFFF, 0.9) }
            F::Ember => { let r = u * 0.42 * (0.7 + 0.3 * (spin * 3.0).sin()); k.wash(&oval((x, y), r * 2.2, r * 2.2), 0xFF7A2A, 0.25); k.wash(&oval((x, y), r, r), 0xFFD27A, 0.95) }
            F::Glow => { let a = 0.5 + 0.5 * (spin * 0.8).sin(); k.wash(&oval((x, y), u * 1.3, u * 1.3), 0xC8F59A, 0.2 * a); k.wash(&oval((x, y), u * 0.4, u * 0.4), 0xF6FFD0, a) } F::Paper => { let q = spin.cos(); k.wash(&poly(&[(x - u * 0.6 * q, y - u * 0.5), (x + u * 0.6 * q, y - u * 0.3), (x + u * 0.6 * q, y + u * 0.6), (x - u * 0.6 * q, y + u * 0.4)]), [0xFF5D73, 0xFFD24A, 0x4FC3F7, 0x7BE05A][i as usize % 4], 1.0) }
            F::Mote => k.wash(&oval((x, y), u * 0.24, u * 0.24), 0xFFF9E0, 0.6),
        }
    }
}

/// Garis laju mendatar saat kamera mengejar.
pub fn streaks(k: &mut Ink, w: f32, h: f32, t: f32, a: f32) { let s = (t * 12.0) as u64; for i in 0..15 { let mut d = noise(i, s); let y = d.unit() * h; let l = w * d.of(0.2, 0.75); let x = d.of(-0.2, 1.0) * w; k.wash(&poly(&[(x, y), (x + l * 0.6, y - h * d.of(0.0006, 0.002)), (x + l, y), (x + l * 0.6, y + h * d.of(0.0006, 0.002))]), 0xFFFFFF, a) } }
/// Garis fokus dari tepi layar ke tengah.
pub fn focus(k: &mut Ink, w: f32, h: f32, t: f32, c: u32, a: f32) { let s = (t * 12.0) as u64 + 900; let m = (w * 0.5, h * 0.44); for i in 0..64 { let mut d = noise(i, s); let g = (i as f32 + d.of(-0.4, 0.4)) / 64.0 * TAU; let (sx, sy) = (g.cos(), g.sin()); let out = (w * 0.9, h * 0.72); let r = d.of(0.62, 0.86); let q = d.of(0.004, 0.02); let f = |g: f32| (m.0 + g.cos() * out.0, m.1 + g.sin() * out.1); k.wash(&poly(&[(m.0 + sx * w * 0.58 * r / 0.7, m.1 + sy * h * 0.46 * r / 0.7), f(g - q), f(g + q)]), c, a) } }
/// Gambar kejut sekejap: warnanya dibalik menjadi hitam putih.
pub fn flash(k: &mut Ink) { for p in k.to.data_mut().chunks_exact_mut(4) { let l = (p[0] as u32 * 3 + p[1] as u32 * 6 + p[2] as u32) / 10; let v = if l > 130 { 14 } else if l > 70 { 120 } else { 250 }; p[0] = v; p[1] = v; p[2] = v } }
/// Pergantian adegan seperti sabetan kuas miring.
pub fn slash(k: &mut Ink, w: f32, h: f32, q: f32, accent: u32, i: usize) { let q = ease(q); let d = if i.is_multiple_of(2) { 1.0 } else { -1.0 }; for (lag, c, wide) in [(0.0, accent & 0xFF_FFFF, 0.7), (0.24, 0xFFFFFF, 0.24), (0.16, LINE, 0.62)] { let x = mix(-0.6, 2.4, (q * 1.24 - lag).clamp(0.0, 1.0)) * w; let e = 0.34 * w; let p = [(x, -10.0), (x + wide * w + 0.6 * w, -10.0), (x + wide * w + 0.6 * w - e, h + 10.0), (x - e, h + 10.0)].map(|(a, b)| if d > 0.0 { (a, b) } else { (w - a, b) }); k.fill(&poly(&p), c) } }
/// Bagian bawah digelapkan tipis supaya tulisannya terbaca dan tanahnya tidak rata.
pub fn floor(k: &mut Ink, w: f32, h: f32) { let y = h * 0.7; k.fade(&rect(0.0, y, w, h - y), (0.0, y), (0.0, h), (0x0E0A22, 0.0), (0x0E0A22, 0.5)) }
