//! Koreografi video: cara benda utama masuk, bergerak, dirakit, diuraikan, dan cara kamera berpindah antaradegan.
//! Semuanya fungsi waktu semata, jadi render ulang memberi gerak yang sama.
use crate::model::Action;
use std::f32::consts::PI;

/// Yang perlu diketahui untuk menggerakkan satu benda. [rank]: nomor kembarannya, [flat]: gambar datar yang tidak boleh berputar penuh,
/// [lead]: 1 atau -1, sisi pemandunya. [last]: adegan penutup, jadi bendanya tidak pergi.
#[derive(Debug, Clone, Copy)]
pub struct Body { pub t: f32, pub seconds: f32, pub index: u32, pub rank: f32, pub half: f32, pub wide: f32, pub lead: f32, pub leads: bool, pub floats: bool, pub flat: bool, pub last: bool }
/// Letak, tarikan lebar dan tinggi, lalu putaran dalam derajat terhadap sumbu y, z, dan x.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Pose { pub x: f32, pub y: f32, pub z: f32, pub sx: f32, pub sy: f32, pub turn: f32, pub roll: f32, pub pitch: f32 }

/// Kembaran yang tampil untuk gerak yang membutuhkan banyak benda.
pub fn copies(a: Action) -> usize { match a { Action::BERBARIS => 5, Action::TUMPUK => 4, Action::SPIRAL => 7, _ => 1 } }

pub fn ease(x: f32) -> f32 { let x = x.clamp(0.0, 1.0); x * x * (3.0 - 2.0 * x) }
fn out(x: f32) -> f32 { let u = 1.0 - x.clamp(0.0, 1.0); 1.0 - u * u * u }
/// Membesar melewati ukurannya sedikit, lalu pas.
fn pop(x: f32) -> f32 { if x >= 1.0 { return 1.0 } if x <= 0.0 { return 0.0 } let u = x - 1.0; 1.0 + 2.7 * u * u * u + 1.7 * u * u }

pub fn act(a: Action, b: &Body) -> Pose {
    use Action as A;
    let t = b.t; let p = ease(t / b.seconds.max(0.5));
    let base = b.half + 0.01 + if b.floats { 0.22 } else { 0.0 };
    let mut q = Pose { x: if b.leads { 0.5 * b.lead } else { 0.0 }, y: base, z: if b.leads { 0.75 } else { 0.0 }, sx: 1.0, sy: 1.0, turn: 16.0 * (t * 1.3).sin(), roll: 0.0, pitch: 0.0 };
    if b.floats { q.y += 0.05 * (t * 2.0).sin() }
    // Dari dua arah berlawanan supaya adegan yang berurutan tidak kembar.
    let side = if b.index % 2 == 0 { 1.0 } else { -1.0 };
    match a {
        A::MUNCUL | A::RAKIT => {}
        A::BERPUTAR => q.turn = if b.flat { 28.0 * (t * 1.6).sin() } else { t * 70.0 },
        A::MELAYANG => { q.y += 0.2 + 0.16 * (t * 2.1).sin(); q.x += 0.07 * (t * 1.3).sin(); q.roll = 6.0 * (t * 1.4).sin(); q.pitch = 5.0 * (t * 1.1).cos() }
        A::MEMBESAR => { q.sx = 0.42 + 0.68 * p; q.sy = q.sx }
        A::MENGECIL => { q.sx = 1.1 - 0.68 * p; q.sy = q.sx }
        A::JATUH => {
            let (u, fall) = (t % 2.6, 0.55);
            if u < fall { q.y += 2.4 * (1.0 - (u / fall) * (u / fall)); q.roll = 25.0 * (1.0 - u / fall) }
            else { let v = u - fall; q.y += (0.35 * (v * 7.0).sin()).max(0.0) * (1.0 - v * 1.4).max(0.0); let hit = (1.0 - v * 6.0).max(0.0); q.sy = 1.0 - 0.25 * hit; q.sx = 1.0 + 0.18 * hit }
        }
        A::MELUNCUR => { if t < 0.6 { q.x += 0.02 * (t * 70.0).sin() } q.y += 0.95 * ease((t - 0.6) / 1.6) + 0.03 * (t * 9.0).sin(); q.turn = 8.0 * (t * 1.1).sin() }
        A::BERGETAR => { q.x += 0.022 * (t * 47.0).sin(); q.roll = 3.0 * (t * 39.0).sin() }
        A::BERDENYUT => { let k = (t * 5.2).sin().max(0.0).powi(3); q.sx = 1.0 + 0.13 * k; q.sy = q.sx }
        A::MELOMPAT => { let h = (t * 4.2).sin().abs(); q.y += 0.48 * h; let s = (0.25 - h).max(0.0) * 0.7; q.sy = 1.0 - s; q.sx = 1.0 + s }
        A::BERAYUN => q.roll = 17.0 * (t * 2.6).sin(),
        A::MELINTAS => { q.x = side * (-0.55 + 1.1 * p); q.y += 0.05 * (t * 7.0).sin().abs(); q.turn = 28.0 * side }
        A::MELELEH => { q.sy = 1.0 - 0.62 * p; q.sx = 1.0 + 0.38 * p; q.turn = 6.0 * t.sin() }
        A::MENGORBIT => q.turn = t * 32.0,
        // Benda membuka perlahan sambil diputar supaya bagian dalamnya terlihat dari semua sisi.
        A::URAI => { q.turn = side * (-24.0 + 60.0 * p); q.y += 0.12 }
        // Angka delapan yang condong ke arah beloknya.
        A::TERBANG => { let w = t * 1.7 + 0.6; q.x += 0.42 * w.sin(); q.y += 0.42 + 0.2 * (w * 2.0).sin(); q.z += 0.35 * w.cos(); q.roll = -24.0 * w.cos(); q.turn = 26.0 * w.cos(); q.pitch = -9.0 * (w * 2.0).cos() }
        // Menggelinding tanpa selip: putarannya mengikuti jarak yang ditempuh.
        A::GELINDING => { let x = 0.62 * (t * 1.25 * side).sin(); q.x += x; q.roll = -(x / b.half.max(0.1)).to_degrees(); q.turn = 0.0 }
        A::BERBARIS => { let k = b.rank - 2.0; q.x += k * 0.5; q.z += 0.12 * k.abs(); q.y += 0.16 * (t * 6.0 - b.rank * 0.9).sin().max(0.0); q.turn = 12.0 * (t * 2.0 - b.rank).sin() }
        // Jatuh satu per satu, masing-masing mendarat di atas yang sebelumnya.
        A::TUMPUK => {
            let v = t - 0.1 - b.rank * 0.42; let fall = 0.34; let rest = b.rank * b.half * 1.96;
            let above = if v <= 0.0 { 3.4 } else { 3.4 * (1.0 - (v / fall).min(1.0).powi(2)) }; q.y += rest + above;
            let hit = if v > fall { (1.0 - (v - fall) * 6.0).max(0.0) } else { 0.0 }; q.sy = 1.0 - 0.22 * hit; q.sx = 1.0 + 0.16 * hit;
            q.turn = b.rank * 23.0 * side; q.roll = 2.2 * (t * 3.0 + b.rank).sin() * b.rank / 3.0;
        }
        // Tangga pilin yang terus naik.
        A::SPIRAL => { let n = copies(a) as f32; let u = (b.rank / n + t * 0.13) % 1.0; let w = u * 4.0 * PI + t * 0.5; q.x = 0.72 * w.sin(); q.z = 0.72 * w.cos(); q.y = 0.12 + 1.75 * u + b.half * 0.4; let k = (u * 6.0).min((1.0 - u) * 6.0).clamp(0.0, 1.0); q.sx = k; q.sy = k; q.turn = w.to_degrees() }
    }
    enter(a, b, &mut q);
    // Adegan ditutup dengan bendanya melesat naik, disambung kamera ke adegan berikutnya.
    if !b.last && b.seconds > 1.5 { let e = ((t - b.seconds + 0.2) / 0.2).clamp(0.0, 1.0); let k = 1.0 - 0.85 * e * e; q.y += 1.1 * e * e; q.sx *= k; q.sy *= k; q.turn += 90.0 * e * e * side }
    // Alasnya tetap menempel di panggung saat ukurannya berubah.
    if !b.floats && a != A::SPIRAL { q.y -= b.half * (1.0 - q.sy) }
    q.sx = q.sx.max(0.001); q.sy = q.sy.max(0.001); q
}

/// Cara masuk berganti tiap adegan. Gerak yang sudah punya kedatangannya sendiri hanya membesar.
fn enter(a: Action, b: &Body, q: &mut Pose) {
    use Action as A;
    let grow = |x: f32, q: &mut Pose| { let k = pop(x); q.sx *= k; q.sy *= k };
    let side = if b.index % 2 == 0 { 1.0 } else { -1.0 };
    match a {
        A::TUMPUK | A::SPIRAL | A::RAKIT => return,
        A::BERBARIS => return grow((b.t - b.rank * 0.12 + 0.12) / 0.35, q),
        A::JATUH | A::MELINTAS | A::GELINDING | A::MEMBESAR => return grow((b.t + 0.12) / 0.4, q),
        _ => {}
    }
    let u = b.t / 0.62; if u >= 1.35 { return } let v = 1.0 - out(u);
    match b.index % 5 {
        0 => grow((b.t + 0.12) / 0.4, q),
        // Dijatuhkan dari atas dan memipih saat mendarat.
        1 => { let f = (b.t / 0.34).min(1.0); q.y += 2.6 * (1.0 - f * f); if b.t > 0.34 { let hit = (1.0 - (b.t - 0.34) * 5.0).max(0.0); q.sy *= 1.0 - 0.3 * hit; q.sx *= 1.0 + 0.2 * hit } }
        // Meluncur dari samping sambil berputar.
        2 => { q.x += side * 2.6 * v; q.turn += side * 300.0 * v; q.roll -= side * 16.0 * v }
        // Berpilin naik dari bawah.
        3 => { q.y -= 0.9 * v; q.turn -= 520.0 * v; grow(u * 1.2, q) }
        // Terbang dari kejauhan ke depan kamera.
        _ => { q.z -= 7.0 * v; q.y += 1.6 * v; q.pitch += 40.0 * v; grow((u * 1.6).min(1.0), q) }
    }
}

/// Kapan bagian-bagian sebuah benda terpisah.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Split { Whole, Assemble, Explode }
/// Benda berbagian banyak kadang datang sudah terurai lalu merakit diri, supaya kedatangannya tidak selalu sama.
pub fn split(a: Action, index: u32, parts: usize) -> Split {
    if parts < 3 { Split::Whole } else { match a { Action::RAKIT => Split::Assemble, Action::URAI => Split::Explode, Action::MUNCUL | Action::BERPUTAR | Action::MELAYANG if index % 5 == 0 && parts >= 5 => Split::Assemble, _ => Split::Whole } }
}

/// Lima angka tiap bagian: geseran x, y, z dalam satuan setengah tinggi benda, ukuran, dan putaran (derajat). [centers]: titik tengah tiap bagian terhadap tengah benda, satuan yang sama.
pub fn parts(how: Split, t: f32, seconds: f32, centers: &[[f32; 3]]) -> Vec<[f32; 5]> {
    let n = centers.len(); if how == Split::Whole { return vec![[0.0, 0.0, 0.0, 1.0, 0.0]; n] }
    // Yang paling bawah dipasang lebih dulu, seperti membangun sungguhan.
    let mut order: Vec<usize> = (0..n).collect(); order.sort_by(|a, b| centers[*a][1].total_cmp(&centers[*b][1]));
    let mut rank = vec![0usize; n]; for (k, i) in order.into_iter().enumerate() { rank[i] = k }
    let long = (seconds * 0.26).clamp(0.4, 1.1);
    centers.iter().enumerate().map(|(i, c)| {
        let l = (c[0] * c[0] + c[1] * c[1] + c[2] * c[2]).sqrt();
        // Bagian di tengah tidak punya arah sendiri, jadi disebar merata menurut nomornya.
        let d = if l > 0.18 { [c[0] / l, c[1] / l, c[2] / l + 0.25] } else { let (a, y) = (i as f32 * 2.4, 1.0 - 2.0 * (i as f32 + 0.5) / n as f32); let r = (1.0 - y * y).sqrt(); [r * a.cos(), y, r * a.sin()] };
        match how {
            Split::Assemble => {
                let u = (t - 0.06 - long * rank[i] as f32 / n as f32) / 0.42; if u <= 0.0 { return [0.0, 0.0, 0.0, 0.0, 0.0] }
                let v = 1.0 - pop(u); let s = if i % 2 == 0 { 1.0 } else { -1.0 };
                [d[0] * 2.3 * v, d[1] * 1.7 * v + 0.5 * v, d[2] * 2.3 * v, (u * 2.2).clamp(0.0, 1.0), 220.0 * v * s]
            }
            _ => {
                let open = out((t - 0.55) / 0.7) * if seconds > 2.6 { 1.0 - ease((t - seconds + 0.95) / 0.6) } else { 1.0 };
                let k = open * (0.62 + 0.05 * (t * 1.9 + i as f32).sin()); let far = 0.5 + 0.5 * l.min(1.4);
                [d[0] * k * far * 1.15, d[1] * k * far, d[2] * k * far, 1.0, 0.0]
            }
        }
    }).collect()
}

/// Perpindahan kamera di awal dan akhir adegan, ditambahkan pada bidikannya: arah (derajat), jarak (pengali), tinggi, dan condong (derajat).
pub fn travel(index: u32, t: f32, seconds: f32, neon: bool, last: bool) -> [f32; 4] {
    let come = 1.0 - out(t / if neon { 0.75 } else { 0.5 }); let go = if last { 0.0 } else { ((t - seconds + 0.24) / 0.24).clamp(0.0, 1.0).powi(2) }; let side = if index % 2 == 0 { 1.0 } else { -1.0 };
    // Di menara neon kamera terus menuruni tiangnya: datang dari atas, pergi ke bawah.
    if neon { return [side * 70.0 * come - side * 30.0 * go, 1.0 + 0.5 * come + 0.15 * go, 4.6 * come - 3.2 * go, side * 7.0 * come] }
    if index == 0 { return [0.0, 1.0 + 0.7 * come, 0.8 * come, 0.0] }
    match index % 3 {
        0 => [side * 46.0 * come, 1.0 + 0.18 * go, 0.5 * go, side * 5.0 * come],
        1 => [side * 18.0 * go, 1.0 - 0.45 * come, 0.0, 0.0],
        _ => [-side * 40.0 * go, 1.0, 2.2 * come, -side * 6.0 * go],
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn body(t: f32, index: u32, rank: f32) -> Body { Body { t, seconds: 4.0, index, rank, half: 0.4, wide: 0.4, lead: 1.0, leads: false, floats: false, flat: false, last: false } }

    #[test]
    fn semua_gerak_berbeda_dan_tetap_di_panggung() {
        let mut seen: Vec<Vec<Pose>> = vec![];
        for a in Action::ALL {
            let path: Vec<Pose> = (0..40).map(|k| act(*a, &body(k as f32 * 0.1, 1, 1.0))).collect();
            for p in &path[8..38] { assert!([p.x, p.y, p.z, p.turn, p.roll].iter().all(|v| v.is_finite()) && p.x.abs() < 1.5 && (-0.2..4.5).contains(&p.y) && p.sx > 0.0, "{a:?} {p:?}"); }
            if *a != Action::RAKIT { assert!(!seen.contains(&path), "{a:?} sama dengan gerak lain") }
            seen.push(path);
        }
    }
    #[test]
    fn cara_masuk_berganti_tiap_adegan_dan_selesai_sebelum_sedetik() {
        let start: Vec<Pose> = (0..5).map(|i| act(Action::MUNCUL, &body(0.05, i, 0.0))).collect();
        for i in 0..5 { for k in 0..i { assert_ne!(start[i], start[k]) } }
        for i in 0..5 { let p = act(Action::MUNCUL, &body(1.5, i, 0.0)); assert!((p.sx - 1.0).abs() < 1e-3 && p.x.abs() < 1e-3 && (p.y - 0.41).abs() < 1e-3, "{i} {p:?}") }
    }
    #[test]
    fn benda_terakit_utuh_dan_terurai_lalu_menyatu_lagi() {
        let c = [[0.0, -0.9, 0.0], [0.0, 0.0, 0.0], [0.7, 0.2, 0.0], [0.0, 0.9, 0.3]];
        let far = |v: &[[f32; 5]]| v.iter().map(|p| p[0].abs() + p[1].abs() + p[2].abs()).fold(0.0, f32::max);
        let a = parts(Split::Assemble, 0.1, 5.0, &c); assert!(a[0][3] > 0.0 && a[3][3] == 0.0, "bawah lebih dulu: {a:?}");
        assert!(far(&parts(Split::Assemble, 3.0, 5.0, &c)) < 1e-3); assert!(far(&parts(Split::Explode, 2.5, 5.0, &c)) > 0.4);
        assert!(far(&parts(Split::Explode, 0.3, 5.0, &c)) < 1e-3 && far(&parts(Split::Explode, 4.9, 5.0, &c)) < 1e-3);
        assert_eq!(split(Action::URAI, 0, 2), Split::Whole);
    }
    #[test]
    fn kamera_tiba_di_bidikannya() {
        for i in 0..6 { for neon in [true, false] { let v = travel(i, 2.0, 4.0, neon, false); assert!(v[0].abs() < 1e-3 && (v[1] - 1.0).abs() < 1e-3 && v[2].abs() < 1e-3, "{v:?}"); assert_ne!(travel(i, 0.05, 4.0, neon, false), v) } }
        assert!(travel(1, 0.0, 4.0, true, false)[2] > 3.0 && travel(1, 4.0, 4.0, true, false)[2] < -2.0);
    }
}
