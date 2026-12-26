//! Gambar partikel bawaan: asap, api, percik, cahaya, dan butiran, digambar sekali lalu diwarnai mesin render.
use crate::model::Effect;
use image::{Rgba, RgbaImage};

const N: u32 = 128;
fn hash(x: i32, y: i32, salt: i32) -> f32 { let h = x.wrapping_mul(374_761_393).wrapping_add(y.wrapping_mul(668_265_263)).wrapping_add(salt.wrapping_mul(1_274_126_177)); let h = (h ^ (h >> 13)).wrapping_mul(1_274_126_177); ((h ^ (h >> 16)) & 0xFFFF) as f32 / 65_535.0 }
fn ease(t: f32) -> f32 { t * t * (3.0 - 2.0 * t) }
fn noise(x: f32, y: f32, salt: i32) -> f32 {
    let (a, b) = (x.floor(), y.floor()); let (u, v) = (ease(x - a), ease(y - b)); let at = |i: i32, j: i32| hash(a as i32 + i, b as i32 + j, salt);
    (at(0, 0) * (1.0 - u) + at(1, 0) * u) * (1.0 - v) + (at(0, 1) * (1.0 - u) + at(1, 1) * u) * v
}
/// Gumpalan: beberapa lapis derau yang makin halus.
fn cloud(x: f32, y: f32, salt: i32) -> f32 { (0..4).map(|k| noise(x * (1 << k) as f32, y * (1 << k) as f32, salt + k) / (2 << k) as f32).sum::<f32>() / 0.9375 }
fn soft(from: f32, to: f32, v: f32) -> f32 { ease(((v - from) / (to - from)).clamp(0.0, 1.0)) }

/// Kecerahan dan kepekatan di titik (x, y), keduanya dari -1 sampai 1 dengan y ke atas.
fn dot(e: Effect, x: f32, y: f32) -> (f32, f32) {
    let r = (x * x + y * y).sqrt(); let glow = (1.0 - r).max(0.0);
    match e {
        Effect::ASAP | Effect::KABUT | Effect::UAP => { let c = cloud(x * 2.2 + 5.0, y * 2.2 + 5.0, 3); let a = soft(0.0, 0.75, glow * 1.15 - (1.0 - c) * 0.62); (0.62 + 0.38 * cloud(x * 2.2 + 5.3, y * 2.2 + 4.6, 3), a * if e == Effect::ASAP { 0.62 } else { 0.4 }) }
        // Lidah api: lebar di bawah, meruncing dan bergerigi ke atas, intinya paling terang.
        Effect::API | Effect::LEDAKAN => {
            if e == Effect::LEDAKAN { let c = cloud(x * 2.8 + 9.0, y * 2.8 + 2.0, 11); let a = soft(0.05, 0.6, glow * 1.2 - (1.0 - c) * 0.5); return (0.45 + 0.55 * soft(0.1, 0.8, a * glow * 1.6), a) }
            let up = (y + 1.0) / 2.0; let sway = (cloud(up * 2.0 + 1.0, 3.0, 7) - 0.5) * 0.5 * up; let wide = 0.62 * (1.0 - up).powf(0.7) * (up * 6.0).min(1.0).sqrt() + 0.001;
            let d = (x - sway).abs() / wide; let n = cloud(x * 3.0 + 4.0, y * 2.0 + 8.0, 5); let a = soft(0.0, 0.55, 1.0 - d - (1.0 - n) * 0.35 * up); (0.4 + 0.6 * soft(0.2, 0.9, 1.0 - d - up * 0.4), a)
        }
        Effect::HUJAN | Effect::CIPRATAN => { let long = if e == Effect::HUJAN { 0.07 } else { 0.3 * (1.0 - (y + 1.0) / 2.4) }; let a = soft(0.0, 1.0, 1.0 - x.abs() / long) * soft(0.0, 0.35, 1.0 - y.abs()); (0.75 + 0.25 * soft(0.3, 1.0, 1.0 - (x + long * 0.3).abs() / long), a * 0.75) }
        Effect::SALJU | Effect::DEBU => (1.0, soft(0.0, 0.7, glow)),
        // Selaput tipis dengan pantulan di kiri atas dan kanan bawah.
        Effect::GELEMBUNG => { let rim = soft(0.62, 0.9, r) * soft(0.0, 0.05, 0.96 - r); let shine = soft(0.0, 0.16, 0.2 - ((x + 0.42).powi(2) * 1.6 + (y - 0.46).powi(2)).sqrt()); let low = soft(0.0, 0.1, 0.1 - ((x - 0.45).powi(2) + (y + 0.45).powi(2)).sqrt()); (0.85 + 0.15 * shine, (rim * 0.75 + shine + low * 0.7 + if r < 0.93 { 0.08 } else { 0.0 }).min(1.0)) }
        Effect::PERCIKAN => { let a = soft(0.0, 1.0, 1.0 - x.abs() / (0.1 * (1.0 - y.abs()).max(0.01))) * soft(0.0, 0.5, 1.0 - y.abs()); (1.0, (a + glow.powi(6) * 0.8).min(1.0)) }
        // Kilat bercabang dari bawah ke atas.
        Effect::LISTRIK => { let path = |s: i32| (noise(y * 5.0 + 9.0, 1.0, s) - 0.5) * 0.9 + (noise(y * 13.0 + 9.0, 2.0, s) - 0.5) * 0.3; let near = |d: f32| (0.035 / (d.abs() + 0.02)).min(1.0).powi(2); let a = (near(x - path(21) * (1.0 - y.abs())) + 0.45 * near(x - path(37) * (1.0 - y.abs()) * 1.4)).min(1.0) * soft(0.0, 0.2, 1.0 - y.abs()) * soft(0.0, 0.3, 1.0 - x.abs()); (1.0, a) }
        // Tirai cahaya yang naik dan memudar.
        Effect::AURA => { let up = (y + 1.0) / 2.0; (1.0, soft(0.0, 1.0, 1.0 - x.abs() * 1.1) * (1.0 - up).powf(1.4) * soft(0.0, 0.12, up) * (0.45 + 0.55 * cloud(x * 5.0 + 6.0, 1.0, 13)) * 0.8) }
        Effect::KUNANG_KUNANG => (1.0, (glow.powi(3) * 0.7 + soft(0.0, 0.1, 0.17 - r)).min(1.0)),
        // Bintang empat sudut dengan pendar.
        _ => { let ray = |a: f32, b: f32| (1.0 - a.abs()).max(0.0).powi(2) * (0.028 / (b.abs() + 0.028)).powi(2); (1.0, (ray(x, y) + ray(y, x) + glow.powi(5) * 0.9).min(1.0)) }
    }
}
pub fn sprite(e: Effect) -> RgbaImage {
    RgbaImage::from_fn(N, N, |i, j| { let at = |v: u32| (v as f32 + 0.5) / N as f32 * 2.0 - 1.0; let (l, a) = dot(e, at(i), -at(j)); let c = (l.clamp(0.0, 1.0) * 255.0) as u8; Rgba([c, c, c, (a.clamp(0.0, 1.0) * 255.0) as u8]) })
}
