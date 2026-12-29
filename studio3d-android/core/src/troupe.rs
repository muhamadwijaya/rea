//! Koreografi rombongan: di mana tiap karakter berdiri, apa yang ia lakukan bersama yang lain, dan benda yang ia pegang.
//! Sama seperti motion.rs, semuanya fungsi waktu semata supaya render ulang memberi gambar yang sama.
use crate::model::Play;
use crate::motion::ease;
use std::f32::consts::{PI, TAU};

/// Gerak yang dimiliki robot bawaan dan karakter bersendi; nomornya dibaca Troupe.kt.
pub const CLIPS: [&str; 14] = ["Idle", "Talking", "Walking", "Running", "Punch", "Cheer", "Holding", "Carrying", "Dance", "Jump", "Yes", "No", "Wave", "Death"];
#[derive(Debug, Clone, Copy, PartialEq)] #[repr(usize)]
pub enum Clip { Idle, Talking, Walking, Running, Punch, Cheer, Holding, Carrying, Dance, Jump, Yes, No, Wave, Death }

/// Yang dipegang atau terlihat di dekatnya. ITEM: tiruan kecil benda utama, FLASH: kilatan saat pukulan mengenai.
pub const ITEM: f32 = 1.0;
pub const FLASH: f32 = 2.0;
/// Tinggi robot bawaan di panggung sebelum diperkecil.
const TALL: f32 = 1.9;

/// Satu karakter pada satu saat. [turn] 0 menghadap kamera, positif ke kanan layar. [at] detik di dalam geraknya.
/// [thing]: letak benda yang dibawanya, ukurannya, lalu jenisnya (0 bila tidak membawa apa-apa).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Stand { pub x: f32, pub y: f32, pub z: f32, pub turn: f32, pub roll: f32, pub size: f32, pub clip: Clip, pub at: f32, pub thing: [f32; 5] }
impl Stand { pub fn row(&self) -> [f32; 13] { let t = self.thing; [self.x, self.y, self.z, self.turn, self.roll, self.size, self.clip as usize as f32, self.at, t[0], t[1], t[2], t[3], t[4]] } }

/// Makin ramai makin kecil, supaya semuanya muat di layar tegak dan benda utamanya tetap paling besar.
pub fn size(play: Play, n: usize) -> f32 {
    let k = if n <= 3 { 0.46 } else if n <= 5 { 0.42 } else if n <= 8 { 0.37 } else { 0.32 };
    match play { Play::BERTARUNG if n <= 4 => k * 1.15, Play::MENGGOTONG => k * 0.95, _ => k }
}
/// Geseran benda utama (x, y) dan ukurannya selama permainan ini.
pub fn hero(play: Play, n: usize, t: f32) -> [f32; 3] {
    match play {
        Play::MENGGOTONG => { let up = ease((t - 0.35) / 0.7); [march(t), up * (size(play, n) * TALL * 1.12 + 0.03 * (t * 9.0).sin().abs()), 1.0 - 0.38 * up] }
        Play::BERTARUNG | Play::BERBARIS => [0.0, 0.0, 0.8],
        _ => [0.0, 0.0, 0.86],
    }
}
/// Setengah lebar panggung yang harus terlihat kamera.
pub fn wide(n: usize) -> f32 { if n == 0 { 0.0 } else if n <= 3 { 1.15 } else { 1.38 } }

fn march(t: f32) -> f32 { let u = (t - 1.05).max(0.0); 0.42 * (u * 0.9).sin() }
fn face(dx: f32, dz: f32) -> f32 { dx.atan2(dz).to_degrees() }
fn wave(x: f32) -> f32 { (x * TAU).sin() }

/// Tempat berdiri di sekeliling benda utama, dari depan ke belakang, bergantian kiri dan kanan. Bagian tengah depan dibiarkan kosong.
fn ring(i: usize, n: usize) -> (f32, f32) {
    let side = if i % 2 == 0 { -1.0 } else { 1.0 }; let rows = n.div_ceil(2).max(1); let j = i / 2;
    // Yang banyak dibagi dua lapis, lapis luarnya mengisi sela lapis dalam.
    let (from, to) = (38.0f32, 122.0f32); let k = if rows == 1 { 0.35 } else { j as f32 / (rows - 1) as f32 };
    let a = (from + (to - from) * k).to_radians(); let out = if rows > 3 && j % 2 == 1 { 1.2 } else { 1.0 };
    (side * 1.12 * out * a.sin(), 1.18 * out * a.cos() + 0.12)
}

/// Karakter ke-[i] dari [n] pada detik [t] di adegan sepanjang [seconds].
pub fn stand(play: Play, i: usize, n: usize, t: f32, seconds: f32) -> Stand {
    use Clip as C;
    let n = n.max(1); let k = size(play, n); let tall = k * TALL; let own = i as f32 * 0.37; let side = if i % 2 == 0 { -1.0 } else { 1.0 };
    let (rx, rz) = ring(i, n);
    // Menghadap kamera, sedikit menyerong ke benda utama.
    let mut s = Stand { x: rx, y: 0.0, z: rz, turn: -side * 24.0, roll: 0.0, size: k, clip: C::Idle, at: t + own, thing: [0.0; 5] };
    let ahead = |s: &Stand, far: f32, up: f32, big: f32, kind: f32| { let a = s.turn.to_radians(); [s.x + a.sin() * far * tall, s.y + up * tall, s.z + a.cos() * far * tall, big * tall, kind] };
    let item = |s: &Stand| ahead(s, 0.34, 0.5, 0.36, ITEM);
    match play {
        Play::TIDAK_ADA => {}
        // Berpasangan, bergantian bicara; lawan bicaranya mengangguk.
        Play::MENGOBROL => {
            let mate = i ^ 1; let pair = mate < n; let turn = (t / 1.5) as usize; let speaks = (turn + i / 2 + i) % 2 == 0;
            if pair {
                let c = i / 2; let pairs = n / 2; let (cx, cz) = [(-0.95, 0.75), (0.95, 0.75), (-1.12, -0.35), (1.12, -0.35), (-0.85, -1.3), (0.85, -1.3), (0.0, 1.35)][c % 7];
                let cx = if pairs == 1 { 0.95 } else { cx }; let gap = 0.2 * tall + 0.13; s.x = cx + side * gap; s.z = cz; s.turn = -side * 62.0;
            }
            s.clip = if speaks { C::Talking } else if (turn + i) % 3 == 0 { C::Yes } else { C::Idle }; if s.clip == C::Yes { s.at = t % 1.5 }
        }
        Play::MEMEGANG => {
            if n > 3 && i % 3 == 2 { s.clip = C::Cheer; s.at = t + own } else {
                s.clip = C::Holding; s.y = 0.05 * tall * wave(t * 0.9 + own).max(0.0); s.turn = -side * 16.0 + 10.0 * wave(t * 0.35 + own); s.thing = item(&s);
            }
        }
        // Berjajar di depan, bendanya dilempar dari satu orang ke orang berikutnya lalu kembali.
        Play::MENYERAHKAN => {
            let row = n.min(6); 
            if i < row {
                let place = |j: usize| -1.12 + 2.24 * if row == 1 { 0.5 } else { j as f32 / (row - 1) as f32 }; let lap = if row == 1 { 1 } else { 2 * (row - 1) }; const STEP: f32 = 0.62;
                let u = (t / STEP).max(0.0); let hop = u as usize % lap; let at = |q: usize| { let q = q % lap; if q < row { q } else { lap - q } }; let (a, b) = (at(hop), at(hop + 1)); let f = ease(((u.fract() - 0.35) / 0.65).clamp(0.0, 1.0));
                s.x = place(i); s.z = 0.98 - 0.25 * (s.x / 1.12).powi(2); let toward = place(if f > 0.5 { b } else { a }) - s.x; s.turn = 34.0 * (toward * 2.0).clamp(-1.0, 1.0); s.clip = if i == a || i == b { C::Holding } else { C::Cheer };
                if i == a { let x = place(a) + (place(b) - place(a)) * f; s.thing = [x, tall * 0.52 + 0.45 * tall * (f * PI).sin(), s.z + 0.34 * tall, 0.36 * tall, ITEM] }
            } else { let (x, z) = ring(i - row, n - row); s.x = x * 1.05; s.z = z - 1.2; s.clip = C::Cheer }
        }
        // Dua lajur memanggul benda utama di atas kepala dan berjalan bersama.
        Play::MENGGOTONG => {
            let rows = n.div_ceil(2); let j = i / 2; let lift = ease((t - 0.35) / 0.7); let long = 0.62; s.x = march(t) + side * (0.24 + 0.1 * tall); s.z = if rows == 1 { 0.0 } else { long - 2.0 * long * j as f32 / (rows - 1) as f32 };
            if n % 2 == 1 && i == n - 1 { s.x = march(t); s.z = long + 0.35 }
            let going = (march(t + 0.05) - march(t)) / 0.05; s.turn = 58.0 * (going * 3.2).clamp(-1.0, 1.0); s.clip = if lift < 0.05 { C::Holding } else { C::Carrying }; s.at = t;
        }
        // Tiap pasang saling pukul bergantian; yang kena terdorong, sesekali jatuh lalu bangun lagi.
        Play::BERTARUNG => {
            let mate = i ^ 1; const ROUND: f32 = 2.4;
            if mate >= n { s.clip = C::Cheer; s.x = 0.0; s.z = 1.45; s.turn = 170.0 } else {
                let c = i / 2; let pairs = n / 2; let (cx, cz) = if pairs == 1 { (0.0, 0.95) } else { [(-0.78, 0.9), (0.78, 0.9), (-0.95, -0.3), (0.95, -0.3), (-0.8, -1.35), (0.8, -1.35)][c % 6] };
                let u = t + c as f32 * 0.55; let half = ROUND / 2.0; let turn = (u / half) as usize; let v = u % half; let hits = turn % 2 == i % 2; let gap = 0.27 * tall + 0.06; let falls = (turn + c) % 5 == 3;
                let hurt = if hits { 0.0 } else { ease((v - 0.4) / 0.12) * (1.0 - ease((v - 0.75) / 0.4)) }; let lunge = if hits { ease((v - 0.15) / 0.25) * (1.0 - ease((v - 0.6) / 0.4)) } else { 0.0 };
                s.x = cx + side * (gap + 0.16 * tall * hurt - 0.07 * tall * lunge); s.z = cz; s.turn = -side * 78.0; s.at = v;
                s.clip = if hits { C::Punch } else if falls && v > 0.4 { s.at = (v - 0.4) * 1.4; C::Death } else { C::Idle };
                if !falls { s.roll = -side * 16.0 * hurt; s.y = 0.07 * tall * (hurt * PI).sin().max(0.0) }
                if hits && (0.4..0.62).contains(&v) { let b = 1.0 - (v - 0.4) / 0.22; s.thing = [cx - side * gap * 0.6, tall * 0.66, cz + 0.2 * tall, tall * (0.2 + 0.4 * (1.0 - b)), FLASH] }
            }
        }
        // Yang terdepan membawa lari bendanya, sisanya mengejar mengelilingi panggung.
        Play::MENGEJAR => {
            let gap = (TAU / n as f32).min(0.62); let a = 0.6 + t * 1.55 - i as f32 * gap; s.x = 1.12 * a.sin(); s.z = 0.95 * a.cos() + 0.05; s.turn = face(a.cos() * 1.12, -a.sin() * 0.95); s.at = t + own;
            if i == 0 { s.clip = C::Carrying; s.at = t * 1.7; s.thing = [s.x, tall * 1.24 + 0.03 * (t * 13.0).sin(), s.z, 0.42 * tall, ITEM] } else { s.clip = C::Running }
        }
        Play::BERSORAK => { let h = (t * 5.6 + own * 2.0).sin().max(0.0); s.clip = C::Cheer; s.y = 0.2 * tall * h * h; s.turn = -side * 18.0 + 12.0 * wave(t * 0.5 + own) }
        // Berbaris seperti kelompok tari: gerak yang sama, berputar bersama tiap dua detik.
        Play::MENARI => {
            let u = t % 4.0; s.clip = C::Dance; s.at = t; s.turn = 360.0 * ease((u - 3.0) / 0.9); s.x += 0.12 * wave(t / 2.0); s.y = 0.05 * tall * (t * 6.0).sin().abs();
        }
        // Dua barisan berlawanan arah: depan ke kanan, belakang ke kiri. Yang keluar dari satu sisi muncul lagi di sisi lain.
        Play::BERBARIS => {
            let front = i % 2 == 0; let row = if front { n.div_ceil(2) } else { n / 2 }.max(1); let dir = if front { 1.0 } else { -1.0 }; let half = 1.75; let u = ((i / 2) as f32 / row as f32 + t * 0.105 + 0.1).fract();
            s.x = dir * (-half + 2.0 * half * u); s.z = if front { 0.95 } else { -0.95 }; s.turn = dir * 72.0; s.at = t + own; s.clip = if (i / 2) % 2 == 0 { C::Carrying } else { C::Walking };
            if s.clip == C::Carrying { s.thing = [s.x, tall * 1.22 + 0.02 * (t * 9.0 + own).sin(), s.z, 0.4 * tall, ITEM] }
        }
        // Mundur melompat, lalu geleng tak percaya.
        Play::TERKEJUT => {
            let late = 0.25 + 0.07 * i as f32; let u = t - late; let back = 0.72 + 0.28 * ease(u / 0.35); s.x = rx * back; s.z = rz * back; s.turn = if u < 0.0 { face(-rx, -rz) * 0.6 } else { -side * 40.0 };
            if u > 0.0 { s.y = 0.32 * tall * ((u / 0.45).min(1.0) * PI).sin(); let v = u - 0.5; s.clip = if v < 0.0 { C::Cheer } else if (i + (v / 1.8) as usize) % 2 == 0 { C::No } else { C::Talking }; if s.clip == C::No { s.at = v % 1.8 } }
        }
        // Berjalan mengelilingi benda, berhenti, lalu mengangguk menilai.
        Play::MEMERIKSA => {
            const STOP: f32 = 2.6; let u = t / STOP; let step = u.floor(); let go = ease((u.fract() * STOP / 1.1).min(1.0)); let gap = TAU / n as f32; let a = 0.75 + (step + go) * 0.55 + i as f32 * gap; s.x = 1.12 * a.sin(); s.z = 1.02 * a.cos();
            if u.fract() * STOP < 1.1 { s.turn = face(a.cos() * 1.12, -a.sin() * 1.02); s.clip = C::Walking; s.at = t } else { s.turn = face(-a.sin(), -a.cos()); s.at = u.fract() * STOP - 1.1; s.clip = if (step as usize + i) % 3 == 0 { C::Talking } else { C::Yes } }
        }
    }
    // Datang bergiliran, supaya keramaiannya terbentuk di depan mata.
    let come = (t + 0.22 - i as f32 * 0.05) / 0.35; let pop = if come >= 1.0 { 1.0 } else if come <= 0.0 { 0.0 } else { let u = come - 1.0; 1.0 + 2.7 * u * u * u + 1.7 * u * u };
    let _ = seconds; s.y = s.y.max(0.0); s.size = (s.size * pop).max(0.001); s.thing[3] *= pop; s
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::Play as P;
    #[test]
    fn rombongan_tidak_bertumpuk_dan_tetap_di_panggung() {
        for play in P::ALL { for n in [1usize, 2, 3, 5, 8, 10, 13] { for step in 0..40 {
            let t = 0.9 + step as f32 * 0.17; let all: Vec<Stand> = (0..n).map(|i| stand(*play, i, n, t, 8.0)).collect();
            for (i, a) in all.iter().enumerate() {
                assert!(a.row().iter().all(|v| v.is_finite()) && a.x.abs() < 1.9 && a.z.abs() < 2.5 && a.y >= 0.0, "{play:?} {n} {i} {a:?}");
                if *play == P::BERTARUNG { continue }
                for (j, b) in all.iter().enumerate().skip(i + 1) { let far = ((a.x - b.x).powi(2) + (a.z - b.z).powi(2)).sqrt(); assert!(far > a.size * TALL * 0.24, "{play:?} n={n} t={t} {i} dan {j} berjarak {far}") }
            }
        } } }
    }
    #[test]
    fn benda_berpindah_tangan_dan_pukulan_bergantian() {
        // Selalu tepat satu orang yang memegang benda yang dioper, dan pemegangnya berganti.
        let who = |t: f32| (0..5).filter(|i| stand(P::MENYERAHKAN, *i, 5, t, 8.0).thing[4] == ITEM).collect::<Vec<_>>();
        let all: Vec<_> = (0..30).map(|k| who(1.0 + k as f32 * 0.2)).collect(); assert!(all.iter().all(|w| w.len() == 1)); let mut seen: Vec<usize> = all.concat(); seen.sort(); seen.dedup(); assert_eq!(seen, [0, 1, 2, 3, 4]);
        let hits = |i: usize| (0..60).filter(|k| stand(P::BERTARUNG, i, 2, *k as f32 * 0.1, 8.0).clip == Clip::Punch).count(); assert!(hits(0) > 20 && hits(1) > 20);
        assert!((0..60).any(|k| stand(P::BERTARUNG, 0, 2, k as f32 * 0.1, 8.0).thing[4] == FLASH));
        assert!(hero(P::MENGGOTONG, 6, 2.0)[1] > size(P::MENGGOTONG, 6) * TALL); assert_eq!(CLIPS[Clip::Death as usize], "Death");
    }
}
