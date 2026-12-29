//! Para pemain film 2D: tokoh ninja buatan sendiri, bersendi, berwajah, dan bergerak dengan 12 gambar per detik seperti anime.
use super::ink::*;
use crate::model::{Act, Face};
use resvg::tiny_skia::Transform;

#[derive(Clone, Copy, PartialEq)] pub enum Hair { DURI, KUCIR, CEPOL, CAPING, PANJANG, JABRIK, BOB }
#[derive(Clone, Copy, PartialEq)] pub enum Wear { JAKET, KIMONO, ROMPI, JUBAH }
pub struct Hero { pub name: &'static str, pub about: &'static str, pub hair: Hair, pub locks: u32, pub wear: Wear, pub main: u32, pub trim: u32, pub legs: u32, pub scarf: u32, pub skin: u32, pub eyes: u32, pub tall: f32, pub power: u32 }

/// Pemain tetap semua film. Nama, wajah, dan pakaiannya tidak diambil dari anime mana pun.
pub const HEROES: [Hero; 7] = [
    Hero { name: "Raka", about: "pemuda pemberani berambut merah marun, syal kuning", hair: Hair::DURI, locks: 0x8E2B2E, wear: Wear::JAKET, main: 0x24508C, trim: 0xF2F0E6, legs: 0x2B2E3F, scarf: 0xF5B52E, skin: 0xF6CDA4, eyes: 0x2E8FD8, tall: 1.0, power: 0x46C8FF },
    Hero { name: "Sela", about: "gadis cerdas berambut ungu berkucir tinggi", hair: Hair::KUCIR, locks: 0x6D4BA8, wear: Wear::KIMONO, main: 0xE8536B, trim: 0xFFF3E2, legs: 0x3C3350, scarf: 0xFFF3E2, skin: 0xFAD8B8, eyes: 0x9A4FD0, tall: 0.95, power: 0xFF7AC0 },
    Hero { name: "Bima", about: "pemuda besar yang kuat dan lucu", hair: Hair::CEPOL, locks: 0x2A2430, wear: Wear::ROMPI, main: 0x3F7D4E, trim: 0xE9C46A, legs: 0x4A4438, scarf: 0xC8553D, skin: 0xD9A273, eyes: 0x6B4226, tall: 1.1, power: 0x7BE05A },
    Hero { name: "Guru Arga", about: "guru tua bijak bercaping dan berjanggut", hair: Hair::CAPING, locks: 0xD8D8DE, wear: Wear::JUBAH, main: 0x6B5B4A, trim: 0xE8DCC0, legs: 0x3B3530, scarf: 0x8AA39B, skin: 0xE6B98F, eyes: 0x5A5A66, tall: 1.03, power: 0xFFD36B },
    Hero { name: "Kael", about: "ninja saingan yang dingin, rambut hitam panjang, jubah gelap", hair: Hair::PANJANG, locks: 0x23263A, wear: Wear::JUBAH, main: 0x3A3154, trim: 0x9FD6D2, legs: 0x23212E, scarf: 0x5FB8B2, skin: 0xF1D3BC, eyes: 0xC9A227, tall: 1.03, power: 0xA06BFF },
    Hero { name: "Tomo", about: "bocah kecil yang serba ingin tahu", hair: Hair::JABRIK, locks: 0xC98A3A, wear: Wear::JAKET, main: 0x2FA39A, trim: 0xFFE9B0, legs: 0x5C4A3D, scarf: 0xE4572E, skin: 0xF8D2AC, eyes: 0x4B8B3B, tall: 0.74, power: 0xFFB347 },
    Hero { name: "Nara", about: "tabib tenang berambut pendek hijau tua", hair: Hair::BOB, locks: 0x1F5C55, wear: Wear::KIMONO, main: 0xF3EBDD, trim: 0x3C8D83, legs: 0x3C8D83, scarf: 0x3C8D83, skin: 0xEFC39B, eyes: 0x2F7F75, tall: 0.97, power: 0x59E3C0 },
];

#[derive(Clone, Copy, PartialEq, Default)] pub enum Hand { #[default] KEPAL, BUKA, TUNJUK }
/// Sudut dalam derajat dari arah bawah, positif ke depan. arm dan leg: pangkal, lalu tekukan; nomor 0 yang dekat kamera.
#[derive(Clone, Copy, Default)] pub struct Pose { pub at: V, pub lean: f32, pub head: f32, pub arm: [V; 2], pub leg: [V; 2], pub hand: [Hand; 2], pub roll: f32, /** Kaki tidak perlu menyentuh tanah. */ pub air: bool }
impl Pose {
    pub fn to(self, b: Pose, k: f32) -> Pose { let v = |a: V, b: V| (mix(a.0, b.0, k), mix(a.1, b.1, k)); Pose { at: v(self.at, b.at), lean: mix(self.lean, b.lean, k), head: mix(self.head, b.head, k), arm: [v(self.arm[0], b.arm[0]), v(self.arm[1], b.arm[1])], leg: [v(self.leg[0], b.leg[0]), v(self.leg[1], b.leg[1])], hand: if k < 0.5 { self.hand } else { b.hand }, roll: mix(self.roll, b.roll, k), air: if k < 0.5 { self.air } else { b.air } } }
}
const THIGH: f32 = 39.0; const SHIN: f32 = 41.0; const BACK: f32 = 47.0; const UPPER: f32 = 26.0; const FORE: f32 = 25.0;
use Hand::{BUKA, KEPAL, TUNJUK};

fn stand() -> Pose { Pose { arm: [(-8.0, 16.0), (10.0, 14.0)], leg: [(-9.0, 2.0), (11.0, 4.0)], hand: [KEPAL, KEPAL], ..Pose::default() } }
/// Kuda-kuda bertarung.
fn guard() -> Pose { Pose { lean: 14.0, head: -6.0, arm: [(28.0, 92.0), (58.0, 74.0)], leg: [(-38.0, 26.0), (46.0, 48.0)], ..Pose::default() } }
fn punch() -> Pose { Pose { lean: 26.0, head: -12.0, arm: [(88.0, 4.0), (-30.0, 96.0)], leg: [(-52.0, 8.0), (54.0, 58.0)], ..Pose::default() } }
fn kick() -> Pose { Pose { lean: -26.0, head: 16.0, arm: [(-40.0, 60.0), (38.0, 80.0)], leg: [(96.0, 6.0), (-6.0, 14.0)], ..Pose::default() } }
fn leap() -> Pose { Pose { lean: 30.0, head: -14.0, arm: [(-78.0, 14.0), (64.0, 40.0)], leg: [(58.0, 92.0), (-46.0, 34.0)], hand: [BUKA, BUKA], air: true, ..Pose::default() } }
/// Berurutan dari satu sikap ke sikap berikutnya: waktu mulai, lama pindahnya, dan sikapnya.
fn chain(t: f32, all: &[(f32, f32, Pose)]) -> Pose { let mut now = all[0].2; for (at, long, p) in &all[1..] { if t >= *at { now = now.to(*p, ease((t - at) / long)) } } now }

/// Lama satu putaran gerak yang berulang.
pub const ROUND: f32 = 2.4;
/// Kekuatan hantaman saat ini, 0 sampai 1; kamera bergetar dan garis fokus mengikutinya.
pub fn impact(act: Act, t: f32) -> f32 {
    let hit = |all: &[f32], round: f32| { let x = t.rem_euclid(round); all.iter().map(|h| if x >= *h { (1.0 - (x - h) / 0.28).max(0.0) } else { 0.0 }).fold(0.0, f32::max) };
    match act { Act::BERTARUNG => hit(&[0.5, 0.95, 1.4], ROUND), Act::BERLATIH => hit(&[0.35, 0.95, 1.6], ROUND) * 0.7, Act::JURUS => if t > 1.25 { (1.0 - (t - 1.25) / 0.6).max(0.0) } else { 0.0 }, Act::MENDARAT => if t > 0.55 { (1.0 - (t - 0.55) / 0.4).max(0.0) } else { 0.0 }, Act::MELOMPAT => hit(&[1.15], 1.2) * 0.4, _ => 0.0 }
}

/// Sikap satu pemain pada detik [t]. [who]: nomor urutnya di adegan; [other]: pemain kedua dalam pertarungan.
pub fn pose(act: Act, t: f32, who: usize) -> Pose {
    let s = |f: f32, p: f32| ((t * f + p) * std::f32::consts::TAU).sin(); let lag = who as f32 * 0.37;
    let breath = s(0.45, lag) * 1.4;
    match act {
        Act::LARI => { let a = s(1.9, lag); let b = s(1.9, lag + 0.25); let leg = |v: f32, w: f32| (12.0 + 58.0 * v, 26.0 + 62.0 * w.max(0.0) + 12.0); Pose { at: (0.0, -5.0 * b.abs()), lean: 38.0 + b * 2.0, head: -20.0, arm: [(-82.0 + a * 5.0, 8.0), (-70.0 - a * 5.0, 12.0)], leg: [leg(a, b), leg(-a, -b)], hand: [BUKA, BUKA], ..Pose::default() } }
        Act::BERJALAN => { let a = s(0.95, lag); let b = s(0.95, lag + 0.25); let leg = |v: f32, w: f32| (3.0 + 25.0 * v, 6.0 + 34.0 * w.max(0.0)); Pose { lean: 4.0, head: breath, arm: [(-a * 26.0, 18.0), (a * 26.0, 18.0)], leg: [leg(a, b), leg(-a, -b)], ..Pose::default() } }
        Act::MELOMPAT => { let x = (t + lag * 0.4).rem_euclid(1.2) / 1.2; let high = 4.0 * x * (1.0 - x); let p = leap(); let mut p = p.to(Pose { lean: 14.0, leg: [(30.0, 70.0), (6.0, 30.0)], arm: [(-60.0, 20.0), (-46.0, 30.0)], air: true, ..p }, x); p.at.1 = -30.0 - 135.0 * high; p }
        Act::MENDARAT => { let crouch = Pose { lean: 34.0, head: -26.0, arm: [(16.0, 6.0), (-64.0, 10.0)], leg: [(92.0, 128.0), (-18.0, 78.0)], hand: [BUKA, BUKA], ..Pose::default() }; let mut p = chain(t, &[(0.0, 0.0, leap()), (0.45, 0.12, crouch), (1.35 + lag * 0.3, 0.45, guard())]); if t < 0.55 { p.air = true; p.at.1 = -620.0 * (1.0 - (t / 0.55).powi(2)) - 20.0 * (1.0 - t / 0.55) } p }
        Act::JURUS => {
            // Segel tangan yang berganti cepat, menghimpun tenaga, lalu mendorongnya ke depan.
            let seal = |k: f32| Pose { lean: 4.0, head: -2.0, arm: [(34.0 + k, 104.0 - k), (40.0 + k, 98.0)], leg: [(-26.0, 10.0), (28.0, 14.0)], hand: [TUNJUK, TUNJUK], ..Pose::default() };
            let pull = Pose { lean: -14.0, head: 8.0, arm: [(-46.0, 70.0), (-18.0, 78.0)], leg: [(-30.0, 34.0), (38.0, 30.0)], hand: [BUKA, BUKA], ..Pose::default() };
            let push = Pose { lean: 28.0, head: -14.0, arm: [(86.0, 4.0), (78.0, 14.0)], leg: [(-54.0, 8.0), (52.0, 54.0)], hand: [BUKA, BUKA], ..Pose::default() };
            if who > 0 { let mut p = guard(); p.lean += breath; return p }
            let flick = [0.0, 14.0, -10.0, 8.0][((t * 5.0) as usize) % 4]; let mut p = chain(t, &[(0.0, 0.0, seal(flick)), (0.75, 0.25, pull), (1.18, 0.09, push)]); if t > 1.3 { p.lean += s(9.0, 0.0) * 1.2 } p
        }
        Act::BERTARUNG => {
            let x = t.rem_euclid(ROUND); let lead = (who + (t / ROUND) as usize).is_multiple_of(2); let far = 150.0;
            let hurt = Pose { lean: -24.0, head: 18.0, arm: [(48.0, 100.0), (62.0, 96.0)], leg: [(-44.0, 20.0), (30.0, 44.0)], ..Pose::default() };
            let mut p = if lead { chain(x, &[(0.0, 0.0, guard()), (0.3, 0.18, punch()), (0.62, 0.12, guard()), (0.82, 0.12, kick()), (1.1, 0.12, guard()), (1.28, 0.1, punch()), (1.7, 0.2, leap()), (2.1, 0.2, guard())]) } else { chain(x, &[(0.0, 0.0, guard()), (0.5, 0.06, hurt), (0.72, 0.12, guard()), (0.95, 0.06, hurt), (1.15, 0.1, guard()), (1.4, 0.05, hurt), (1.7, 0.2, leap()), (2.1, 0.2, guard())]) };
            let hop = if x > 1.7 && x < 2.2 { let k = (x - 1.7) / 0.5; p.air = true; -4.0 * k * (1.0 - k) * 90.0 } else { 0.0 }; if x >= 2.2 { p.air = false }
            let back = if x < 0.45 { mix(-far, -42.0, ease((x - 0.15) / 0.3)) } else if x < 1.7 { -42.0 - if lead { 0.0 } else { [0.5f32, 0.95, 1.4].iter().map(|h| if x > *h { 9.0 * (1.0 - ((x - h) / 0.3).min(1.0)) } else { 0.0 }).sum::<f32>() } } else { mix(-42.0, -far, ease((x - 1.7) / 0.5)) };
            p.at = (back, hop); p
        }
        Act::BERLATIH => { let x = (t + lag * 0.1).rem_euclid(ROUND); chain(x, &[(0.0, 0.0, guard()), (0.22, 0.12, punch()), (0.58, 0.14, guard()), (0.8, 0.14, kick()), (1.2, 0.18, guard()), (1.46, 0.12, Pose { arm: [(-34.0, 90.0), (92.0, 2.0)], ..punch() }), (1.95, 0.25, guard())]) }
        Act::MELEMPAR => { let x = (t + lag * 0.2).rem_euclid(1.9); chain(x, &[(0.0, 0.0, guard()), (0.35, 0.25, Pose { lean: -20.0, head: 10.0, arm: [(-150.0, 40.0), (60.0, 30.0)], leg: [(-34.0, 30.0), (30.0, 10.0)], ..Pose::default() }), (0.72, 0.09, Pose { lean: 30.0, head: -14.0, arm: [(76.0, 2.0), (-50.0, 40.0)], leg: [(-50.0, 10.0), (46.0, 48.0)], hand: [BUKA, KEPAL], ..Pose::default() }), (1.4, 0.3, guard())]) }
        Act::MENUNJUK => { let up = ease(t / 0.35 - lag * 0.4); let mut p = stand().to(Pose { lean: 5.0, head: -4.0, arm: [(94.0 + s(0.8, lag) * 3.0, 6.0), (-24.0, 88.0)], leg: [(-14.0, 4.0), (16.0, 8.0)], hand: [TUNJUK, KEPAL], ..Pose::default() }, up); p.lean += breath * 0.6; if who % 2 == 1 { p.arm = [(-22.0, 86.0), (62.0 * up, 30.0)]; p.hand = [KEPAL, BUKA] } p }
        Act::BERBICARA => { let g = ((t * 0.8 + lag).floor() as i64).rem_euclid(4); let k = ease(((t * 0.8 + lag).fract()) * 4.0); let all = [Pose { arm: [(26.0, 70.0), (-6.0, 20.0)], hand: [BUKA, KEPAL], ..stand() }, Pose { arm: [(40.0, 46.0), (44.0, 52.0)], hand: [BUKA, BUKA], ..stand() }, Pose { arm: [(-10.0, 24.0), (58.0, 74.0)], hand: [KEPAL, TUNJUK], ..stand() }, Pose { arm: [(-26.0, 92.0), (22.0, 40.0)], hand: [KEPAL, BUKA], ..stand() }]; let mut p = all[((g + 3) % 4) as usize].to(all[g as usize], k); p.lean = 2.0 + breath; p.head = s(0.7, lag) * 5.0; p }
        Act::BERPIKIR => Pose { lean: 5.0 + breath, head: 9.0 + breath, arm: [(30.0, 130.0), (44.0, 78.0)], leg: [(-8.0, 2.0), (12.0, 6.0)], ..Pose::default() },
        Act::TERKEJUT => { let p = chain(t, &[(0.0, 0.0, stand()), (0.12 + lag * 0.1, 0.1, Pose { lean: -20.0, head: -8.0, arm: [(-56.0, 72.0), (64.0, 70.0)], leg: [(-34.0, 8.0), (26.0, 30.0)], hand: [BUKA, BUKA], ..Pose::default() })]); Pose { at: (if t < 0.6 { -14.0 * ease(t / 0.3) } else { -14.0 + s(12.0, 0.0) * 0.8 }, if t < 0.4 { -26.0 * (t / 0.4 * std::f32::consts::PI).sin() } else { 0.0 }), ..p } }
        Act::BERSORAK => { let x = (t * 1.5 + lag).fract(); let h = 4.0 * x * (1.0 - x); Pose { at: (0.0, -34.0 * h), lean: 0.0, head: -10.0, arm: [(160.0 - 24.0 * h, 14.0), (-168.0 + 20.0 * h, -14.0)], leg: [(-12.0 - 10.0 * h, 10.0 + 50.0 * h), (14.0 + 8.0 * h, 10.0 + 34.0 * h)], air: true, ..Pose::default() } }
        Act::DUDUK => Pose { lean: 6.0 + breath, head: s(0.5, lag) * 6.0, arm: [(36.0, 40.0), (if who % 2 == 0 { 40.0 } else { 58.0 + s(0.9, lag) * 12.0 }, 50.0)], leg: [(78.0, 164.0), (66.0, 148.0)], hand: [BUKA, BUKA], ..Pose::default() },
        Act::MEMBAWA => { let a = s(0.95, lag); let b = s(0.95, lag + 0.25); let leg = |v: f32, w: f32| (3.0 + 20.0 * v, 8.0 + 26.0 * w.max(0.0)); Pose { lean: -2.0, arm: [(160.0, 14.0), (150.0, 20.0)], leg: [leg(a, b), leg(-a, -b)], hand: [BUKA, BUKA], ..Pose::default() } }
        Act::BERDIRI => { let mut p = Pose { arm: [(-20.0, 34.0), (18.0, 24.0)], leg: [(-13.0, 2.0), (15.0, 6.0)], ..stand() }; p.lean = 2.0 + breath * 0.7; p.head = -3.0 + breath; p }
    }
}

/// Yang perlu diketahui untuk menggambar satu pemain.
pub struct Look { pub face: Face, /** 0 sampai 1. */ pub mouth: f32, pub blink: bool, /** Angin dan laju, untuk syal, rambut, dan jubah. */ pub wind: f32, pub t: f32 }

struct Bones { hip: V, neck: V, head: V, arm: [[V; 3]; 2], leg: [[V; 3]; 2] }
fn bones(p: &Pose) -> Bones {
    let hip = (0.0, 0.0); let neck = toward(hip, 180.0 - p.lean, BACK); let tilt = p.lean * 0.55 + p.head; let head = toward(neck, 180.0 - tilt, 20.5);
    let arm = |i: usize| { let root = toward(neck, 180.0 - p.lean, -5.0); let side = if i == 0 { -5.5 } else { 6.5 }; let r = p.lean.to_radians(); let a = (root.0 + side * r.cos(), root.1 + side * r.sin()); let b = toward(a, p.arm[i].0, UPPER); let c = toward(b, p.arm[i].0 + p.arm[i].1, FORE); [a, b, c] };
    let leg = |i: usize| { let a = (hip.0 + if i == 0 { -4.0 } else { 4.5 }, hip.1); let b = toward(a, p.leg[i].0, THIGH); let c = toward(b, p.leg[i].0 - p.leg[i].1, SHIN); [a, b, c] };
    Bones { hip, neck, head, arm: [arm(0), arm(1)], leg: [leg(0), leg(1)] }
}
/// Tinggi pinggul supaya kaki terendahnya menapak.
fn lift(p: &Pose, b: &Bones) -> f32 { if p.air { 82.0 } else { b.leg.iter().map(|l| l[2].1 + 3.5).fold(12.0, f32::max) } }

/// Letak kepala, tangan depan, dan dada dari telapak kaki pemain yang berdiri di (0,0) dan menghadap kanan.
pub fn marks(h: &Hero, p: &Pose) -> (V, V, V) { let b = bones(p); let up = lift(p, &b); let f = |v: V| ((v.0 + p.at.0) * h.tall, (v.1 + p.at.1 - up) * h.tall); (f(b.head), f(b.arm[0][2]), f(((b.neck.0 + b.hip.0) / 2.0, (b.neck.1 + b.hip.1) / 2.0))) }

impl Hero {
    /// Menggambar pemain yang telapaknya di (0,0) dan menghadap kanan.
    pub fn draw(&self, ink: &mut Ink, p: &Pose, look: &Look) {
        let b = bones(p); let up = lift(p, &b);
        let t = Transform::from_scale(self.tall, self.tall).pre_translate(p.at.0, p.at.1 - up).pre_concat(Transform::from_rotate(p.roll));
        ink.within(t, |k| self.body(k, p, &b, look));
    }

    fn body(&self, k: &mut Ink, p: &Pose, b: &Bones, look: &Look) {
        let old = k.line; let big = matches!(self.name, "Bima"); let w = if big { 1.22 } else { 1.0 };
        if self.wear == Wear::JUBAH { self.cloak(k, b, look) }
        self.locks_back(k, b, p, look); self.scarf(k, b, look);
        self.arm(k, b, p, 1, w); self.leg(k, b, 1, w); self.leg(k, b, 0, w);
        k.within(Transform::from_rotate(p.lean), |k| self.torso(k, w));
        // Leher.
        let neck = limb(b.neck, toward(b.neck, 180.0 - p.lean * 0.7, 9.0), 4.6, 4.2); k.both(&neck, dark(self.skin, 0.22));
        k.within(Transform::from_translate(b.head.0, b.head.1).pre_concat(Transform::from_rotate(p.lean * 0.55 + p.head)), |k| self.head(k, look));
        // Lilitan syal menutup sambungan leher.
        if self.wear != Wear::KIMONO { k.within(Transform::from_translate(b.neck.0, b.neck.1).pre_concat(Transform::from_rotate(p.lean)), |k| { let s = curve(&[(-11.0, 1.0), (-7.0, -5.5), (2.0, -6.5), (10.0, -4.0), (11.5, 1.5), (3.0, 5.5), (-7.0, 5.0)], true); k.both(&s, self.scarf); k.pen(&curve(&[(-9.0, 2.0), (0.0, 1.0), (9.5, -1.0)], false), dark(self.scarf, 0.35), 1.4, 1.0) }) }
        self.arm(k, b, p, 0, w); k.line = old;
    }

    fn sleeve(&self) -> u32 { match self.wear { Wear::ROMPI => dark(self.legs, 0.1), _ => self.main } }
    fn arm(&self, k: &mut Ink, b: &Bones, p: &Pose, i: usize, w: f32) {
        let [a, e, h] = b.arm[i]; let far = i == 1; let tone = |c: u32| if far { dark(c, 0.2) } else { c }; let s = tone(self.sleeve()); let skin = tone(self.skin);
        let (upper, fore) = (limb(a, e, 6.6 * w, 5.4 * w), limb(e, h, 5.0 * w, 3.9 * w)); k.edge(&upper); k.edge(&fore);
        let turn = (h.0 - e.0).atan2(h.1 - e.1).to_degrees();
        self.hand(k, h, turn, p.hand[i], skin);
        let wide = matches!(self.wear, Wear::KIMONO | Wear::JUBAH);
        k.fill(&fore, if wide { skin } else { s }); let c = toward(e, turn, FORE * 0.34);
        // Pembalut di lengan bawah.
        let wrap = limb(c, h, 4.7 * w, 4.0 * w); k.fill(&wrap, tone(self.trim)); for q in 1..4 { let m = toward(c, turn, FORE * 0.18 * q as f32); k.pen(&line(&[toward(m, turn + 80.0, 4.4 * w), toward(m, turn - 100.0, 4.4 * w)]), dark(tone(self.trim), 0.35), 0.9, 1.0) }
        k.fill(&upper, dark(s, 0.24)); let (la, le) = ((a.0 + 1.1, a.1 - 1.2), (e.0 + 1.0, e.1 - 0.9)); k.fill(&limb(la, le, 5.3 * w, 4.3 * w), s);
        if wide { let m = toward(e, turn, FORE * 0.42); let (x, y) = (toward(m, turn + 90.0, 8.8 * w), toward(m, turn - 90.0, 8.8 * w)); let cuff = curve(&[toward(a, turn + 90.0, 3.0), toward(e, turn + 90.0, 5.0 * w), x, y, toward(e, turn - 90.0, 5.0 * w)], true); k.both(&cuff, s); k.pen(&line(&[x, y]), tone(self.trim), 2.4, 1.0) }
    }
    fn hand(&self, k: &mut Ink, h: V, turn: f32, kind: Hand, skin: u32) {
        k.within(Transform::from_translate(h.0, h.1).pre_concat(Transform::from_rotate(-turn)), |k| {
            let fist = curve(&[(-4.0, 0.0), (-4.6, 5.0), (-2.0, 8.6), (2.4, 8.6), (4.6, 5.0), (4.0, 0.0)], true);
            match kind {
                Hand::KEPAL => { k.both(&fist, skin); k.pen(&line(&[(-1.5, 5.0), (-1.2, 8.0)]), dark(skin, 0.4), 0.7, 1.0); k.pen(&line(&[(1.3, 5.0), (1.4, 8.0)]), dark(skin, 0.4), 0.7, 1.0) }
                Hand::TUNJUK => { let f = limb((1.6, 6.0), (2.2, 14.5), 1.7, 1.3); k.edge(&f); k.both(&fist, skin); k.fill(&f, skin) }
                Hand::BUKA => { let all = [(-3.4, 10.0), (-1.2, 13.0), (1.2, 13.2), (3.4, 11.4)].map(|(x, y)| limb((x * 0.8, 5.0), (x * 1.25, y), 1.6, 1.2)); let thumb = limb((3.4, 2.6), (7.4, 6.6), 1.6, 1.3); for f in all.iter().chain([&thumb]) { k.edge(f) } k.both(&curve(&[(-4.0, 0.0), (-4.6, 6.0), (4.6, 6.4), (4.0, 0.0)], true), skin); for f in all.iter().chain([&thumb]) { k.fill(f, skin) } }
            }
        })
    }
    fn leg(&self, k: &mut Ink, b: &Bones, i: usize, w: f32) {
        let [a, n, f] = b.leg[i]; let far = i == 1; let tone = |c: u32| if far { dark(c, 0.22) } else { c }; let c = tone(self.legs); let turn = (f.0 - n.0).atan2(f.1 - n.1).to_degrees();
        let (thigh, shin) = (limb(a, n, 9.4 * w, 7.0 * w), limb(n, f, 6.8 * w, 4.4 * w)); k.edge(&thigh); k.edge(&shin);
        // Sepatu terbuka di ujung jarinya.
        k.within(Transform::from_translate(f.0, f.1).pre_concat(Transform::from_rotate(-turn * 0.75)), |k| { let foot = curve(&[(-5.2, -3.0), (-5.6, 3.4), (6.0, 3.6), (12.6, 3.4), (12.2, 0.6), (5.2, -2.6)], true); k.both(&foot, tone(0x2F3350)); k.fill(&curve(&[(7.6, 0.4), (12.2, 0.9), (12.4, 3.0), (7.4, 3.0)], true), tone(self.skin)); k.pen(&line(&[(-5.4, 3.6), (12.4, 3.6)]), LINE, 1.4, 1.0) });
        k.fill(&shin, dark(c, 0.24)); k.fill(&limb((n.0 + 1.0, n.1), (f.0 + 0.7, f.1), 5.4 * w, 3.4 * w), c);
        let low = toward(n, turn, SHIN * 0.56); k.fill(&limb(low, f, 5.4 * w, 4.6 * w), tone(self.trim)); for q in 1..4 { let m = toward(low, turn, SHIN * 0.11 * q as f32); k.pen(&line(&[toward(m, turn + 76.0, 5.0 * w), toward(m, turn - 104.0, 5.0 * w)]), dark(tone(self.trim), 0.35), 0.9, 1.0) }
        k.fill(&thigh, dark(c, 0.24)); k.fill(&limb((a.0 + 1.6, a.1 - 0.6), (n.0 + 1.2, n.1 - 0.6), 7.6 * w, 5.6 * w), c);
    }

    fn torso(&self, k: &mut Ink, w: f32) {
        let x = |v: f32| v * w; let c = self.main; let girl = matches!(self.hair, Hair::KUCIR | Hair::BOB); let waist = if girl { 8.6 } else { 10.0 };
        let body = curve(&[(x(-12.5), 7.0), (x(-waist), -14.0), (x(-14.0), -38.0), (x(-9.0), -47.5), (0.0, -49.0), (x(9.5), -47.0), (x(13.0), -36.0), (x(waist), -14.0), (x(12.5), 7.0), (0.0, 9.0)], true);
        k.both(&body, c);
        k.fill(&curve(&[(x(-12.3), 6.6), (x(-waist), -14.0), (x(-13.6), -38.0), (x(-8.0), -46.0), (x(-4.5), -36.0), (x(-3.0), -14.0), (x(-4.5), 7.6)], true), dark(c, 0.26));
        match self.wear {
            Wear::JAKET => { k.fill(&poly(&[(x(3.4), -47.0), (x(6.8), -46.8), (x(5.4), 8.0), (x(2.2), 8.4)]), self.trim); k.pen(&line(&[(x(5.0), -46.0), (x(3.8), 8.0)]), dark(self.trim, 0.5), 0.9, 1.0); k.pen(&curve(&[(x(-12.0), -4.0), (0.0, -1.5), (x(12.0), -4.0)], false), LINE, 1.0, 0.7); k.fill(&curve(&[(x(-13.0), -36.0), (x(-10.0), -40.0), (x(-4.0), -33.0), (x(-6.0), -28.0)], true), self.trim) }
            Wear::KIMONO => { k.fill(&poly(&[(x(-7.5), -48.0), (x(-3.5), -49.0), (x(5.0), -30.0), (x(11.8), -40.0), (x(12.6), -36.0), (x(4.6), -23.0)]), self.trim); k.pen(&line(&[(x(-7.5), -48.0), (x(4.8), -23.5)]), LINE, 0.8, 0.8); let sash = poly(&[(x(-waist - 0.8), -19.0), (x(waist + 0.8), -19.0), (x(waist + 1.6), -8.0), (x(-waist - 1.6), -8.0)]); k.both(&sash, dark(self.legs, 0.05)); k.pen(&line(&[(x(-waist), -13.5), (x(waist), -13.5)]), self.trim, 1.6, 1.0) }
            Wear::ROMPI => { k.fill(&poly(&[(x(1.5), -48.0), (x(6.0), -47.6), (x(5.0), 8.0), (x(2.0), 8.0)]), dark(self.legs, 0.2)); for (px, py) in [(-9.5, -30.0), (6.8, -30.0), (6.4, -17.0)] { let q = rect(x(px), py, x(5.4), 8.0); k.both(&q, dark(c, 0.14)); k.pen(&line(&[(x(px), py + 2.6), (x(px + 5.4), py + 2.6)]), LINE, 0.8, 0.8) } }
            Wear::JUBAH => { k.fill(&poly(&[(x(-2.0), -48.5), (x(8.0), -47.5), (x(8.6), 8.0), (x(0.5), 9.0)]), dark(self.trim, 0.12)); k.pen(&line(&[(x(-2.0), -48.0), (x(0.6), 9.0)]), LINE, 0.9, 0.9) }
        }
        // Sabuk dan kantong alat di pinggang.
        let belt = curve(&[(x(-11.0), -3.5), (0.0, -1.5), (x(11.0), -3.5), (x(11.8), 1.8), (0.0, 4.0), (x(-11.8), 1.8)], true); k.both(&belt, dark(self.legs, 0.3)); let bag = curve(&[(x(-13.5), -1.0), (x(-6.0), 0.0), (x(-6.4), 9.0), (x(-13.5), 8.0)], true); k.both(&bag, 0x7A5A3C); k.pen(&line(&[(x(-13.0), 2.6), (x(-6.4), 3.4)]), LINE, 0.8, 0.8);
    }

    /// Kain panjang yang berkibar: rangkaian titik yang makin jauh makin bergoyang.
    fn ribbon(from: V, dir: f32, long: f32, t: f32, wave: f32, n: usize) -> Vec<V> {
        let mut at = from; let mut out = vec![at]; for i in 0..n { let q = (i + 1) as f32 / n as f32; at = toward(at, dir + (t * 9.0 - i as f32 * 0.95).sin() * wave * q, long / n as f32); out.push(at) } out
    }
    fn band(k: &mut Ink, mid: &[V], w0: f32, w1: f32, c: u32) {
        let n = mid.len(); let mut a = vec![]; let mut b = vec![]; for i in 0..n { let (p, q) = (mid[i.saturating_sub(1)], mid[(i + 1).min(n - 1)]); let l = (q.0 - p.0).hypot(q.1 - p.1).max(0.01); let (nx, ny) = (-(q.1 - p.1) / l, (q.0 - p.0) / l); let w = mix(w0, w1, i as f32 / (n - 1) as f32); a.push((mid[i].0 + nx * w, mid[i].1 + ny * w)); b.push((mid[i].0 - nx * w, mid[i].1 - ny * w)) }
        let half: Vec<V> = a.iter().copied().chain(mid.iter().rev().copied()).collect(); let mut all = a; all.extend(b.iter().rev()); let p = curve(&all, true); k.both(&p, c); k.wash(&curve(&half, true), dark(c, 0.3), 0.85);
    }
    fn scarf(&self, k: &mut Ink, b: &Bones, l: &Look) {
        if self.wear == Wear::KIMONO { let s = Self::ribbon((b.hip.0 - 8.0, b.hip.1 - 13.0), mix(-14.0, -76.0, l.wind), 34.0, l.t, 16.0 + 14.0 * l.wind, 5); Self::band(k, &s, 3.0, 4.6, dark(self.legs, 0.05)); return }
        let from = (b.neck.0 - 6.0, b.neck.1 - 1.0); let dir = mix(-16.0, -92.0, l.wind);
        for (d, long, w) in [(9.0, 50.0, 4.4), (-7.0, 64.0, 5.2)] { let s = Self::ribbon(from, dir + d, long, l.t + d, 14.0 + 16.0 * l.wind, 7); Self::band(k, &s, 3.6, w, if d > 0.0 { dark(self.scarf, 0.2) } else { self.scarf }) }
    }
    fn cloak(&self, k: &mut Ink, b: &Bones, l: &Look) {
        let dir = mix(-6.0, -58.0, l.wind); let a = Self::ribbon((b.neck.0 - 10.0, b.neck.1 + 3.0), dir - 10.0, 92.0, l.t, 7.0 + 12.0 * l.wind, 6); let c = Self::ribbon((b.neck.0 + 9.0, b.neck.1 + 4.0), dir * 0.7 + 8.0, 86.0, l.t + 1.3, 5.0 + 10.0 * l.wind, 6);
        let all: Vec<V> = a.iter().copied().chain(c.iter().rev().copied()).collect(); let p = curve(&all, true); k.both(&p, dark(self.main, 0.3));
        let fold: Vec<V> = a.iter().zip(&c).map(|(x, y)| (mix(x.0, y.0, 0.4), mix(x.1, y.1, 0.4))).collect(); k.pen(&curve(&fold, false), LINE, 1.2, 0.6); k.pen(&line(&[a[6], c[6]]), self.trim, 2.6, 1.0);
    }

    fn locks_back(&self, k: &mut Ink, b: &Bones, p: &Pose, l: &Look) {
        let tilt = p.lean * 0.55 + p.head; let at = |x: f32, y: f32| { let r = tilt.to_radians(); (b.head.0 + x * r.cos() - y * r.sin(), b.head.1 + x * r.sin() + y * r.cos()) }; let c = dark(self.locks, 0.18);
        match self.hair {
            Hair::KUCIR => { let s = Self::ribbon(at(-10.0, -15.0), mix(-34.0, -84.0, l.wind), 62.0, l.t, 12.0 + 12.0 * l.wind, 7); Self::band(k, &s, 4.0, 1.0, c); let s = Self::ribbon(at(-10.0, -14.0), mix(-22.0, -70.0, l.wind), 54.0, l.t + 0.6, 10.0 + 12.0 * l.wind, 6); Self::band(k, &s, 6.4, 0.8, self.locks) }
            Hair::PANJANG => for (x, y, d, long, w) in [(-11.0, -6.0, -12.0, 58.0, 7.0), (-6.0, 0.0, 0.0, 52.0, 7.4), (3.0, 2.0, 8.0, 40.0, 5.0)] { let s = Self::ribbon(at(x, y), mix(-8.0, -74.0, l.wind) + d, long, l.t + d, 8.0 + 12.0 * l.wind, 6); Self::band(k, &s, w, 0.8, c) },
            Hair::BOB => { let q = curve(&[at(-16.0, -10.0), at(-18.5, 6.0), at(-15.0, 16.0), at(-4.0, 15.0), at(6.0, 12.0), at(4.0, -10.0)], true); k.both(&q, c) }
            _ => {}
        }
    }

    /// Kepala menghadap tiga perempat ke kanan, pusatnya di (0,0).
    fn head(&self, k: &mut Ink, l: &Look) {
        let skin = self.skin; let back = |k: &mut Ink, pts: &[V], c: u32| { let p = poly(pts); k.both(&p, c) };
        // Rambut di balik wajah.
        match self.hair {
            Hair::DURI => back(k, &[(-9.0, 9.0), (-19.0, 11.0), (-16.0, 3.0), (-27.0, 1.0), (-18.5, -5.0), (-29.0, -13.0), (-18.0, -14.0), (-23.0, -27.0), (-11.0, -21.0), (-8.0, -34.0), (1.0, -23.0), (10.0, -33.0), (12.0, -20.0), (21.0, -22.0), (16.0, -8.0), (4.0, 0.0)], self.locks),
            Hair::JABRIK => back(k, &[(-10.0, 8.0), (-18.0, 6.0), (-15.0, -1.0), (-23.0, -7.0), (-16.0, -11.0), (-20.0, -20.0), (-10.0, -19.0), (-6.0, -28.0), (1.0, -21.0), (8.0, -28.0), (11.0, -19.0), (18.0, -20.0), (15.0, -7.0), (3.0, 0.0)], self.locks),
            Hair::CEPOL => { let bun = oval((-7.0, -24.0), 7.5, 6.8); k.both(&bun, self.locks); k.pen(&curve(&[(-12.0, -21.0), (-6.0, -18.5), (-1.0, -20.0)], false), self.trim, 2.6, 1.0) }
            _ => {}
        }
        let skull = curve(&[(-14.6, -5.0), (-12.5, -15.0), (-2.0, -20.0), (9.5, -17.0), (14.8, -7.0), (14.4, 1.0), (12.4, 8.0), (6.4, 16.6), (2.6, 16.4), (-4.4, 11.4), (-9.6, 6.0)], true);
        k.both(&skull, skin);
        // Bayangan pipi dan bawah rambut.
        k.fill(&curve(&[(-14.0, -5.0), (-9.0, -9.0), (-6.4, 0.0), (-3.0, 9.0), (3.4, 16.2), (-4.4, 11.2), (-9.4, 5.8)], true), dark(skin, 0.2)); k.wash(&poly(&[(-13.5, -8.0), (14.6, -8.0), (14.6, -4.0), (9.0, -1.8), (5.0, -4.2), (0.0, -1.4), (-5.0, -4.0), (-11.0, -1.0)]), dark(skin, 0.24), 0.8);
        let ear = curve(&[(-12.0, -2.5), (-9.0, -3.0), (-7.6, 2.0), (-9.0, 5.6), (-12.0, 3.0)], true); k.both(&ear, dark(skin, 0.08)); k.pen(&curve(&[(-11.0, -0.6), (-9.2, 0.4), (-9.8, 3.0)], false), dark(skin, 0.45), 0.8, 1.0);
        self.face(k, l);
        // Ikat kepala berpelat polos; caping dan rambut pendek tidak memakainya.
        let band = !matches!(self.hair, Hair::CAPING | Hair::BOB);
        match self.hair {
            Hair::DURI | Hair::JABRIK => self.fringe(k, &[(-15.0, -4.0), (-15.5, -13.0), (-8.0, -21.5), (3.0, -23.0), (13.0, -18.0), (16.4, -9.0), (14.4, -3.6), (12.0, -10.0), (9.4, -4.4), (6.0, -11.5), (2.6, -3.8), (-1.6, -11.0), (-5.0, -3.6), (-8.6, -10.0), (-11.0, 1.0)]),
            Hair::KUCIR => self.fringe(k, &[(-15.4, 0.0), (-16.0, -11.0), (-9.0, -20.5), (2.0, -22.5), (12.0, -18.5), (16.0, -9.0), (16.2, 3.0), (13.4, 7.0), (13.6, -5.0), (7.0, -11.0), (0.0, -9.6), (-6.0, -5.0), (-9.0, -9.0), (-10.6, 6.0), (-13.4, 9.0)]),
            Hair::PANJANG => self.fringe(k, &[(-15.4, 2.0), (-16.4, -11.0), (-9.0, -21.0), (2.0, -23.0), (12.4, -19.0), (16.4, -9.0), (17.0, 6.0), (14.6, 13.0), (13.4, -1.0), (10.0, -10.0), (8.0, 2.0), (4.4, 6.0), (4.6, -7.0), (-1.0, -12.0), (-7.0, -8.0), (-9.4, 6.0), (-12.4, 14.0)]),
            Hair::CEPOL => self.fringe(k, &[(-15.0, 0.0), (-15.6, -11.0), (-8.0, -20.0), (3.0, -21.6), (12.4, -17.0), (15.4, -8.0), (13.6, -7.6), (6.0, -12.6), (-4.0, -11.4), (-9.6, -7.0), (-11.4, 3.0)]),
            Hair::BOB => self.fringe(k, &[(-16.0, 9.0), (-17.6, -8.0), (-10.0, -20.6), (2.0, -23.0), (12.6, -18.6), (16.8, -8.0), (16.6, 6.0), (14.0, 9.0), (13.8, -4.0), (9.0, -5.0), (4.0, -4.0), (-1.0, -5.0), (-6.4, -4.0), (-9.4, 2.0), (-10.0, 12.0)]),
            Hair::CAPING => {
                let beard = poly(&[(-7.0, 7.0), (-2.0, 10.0), (4.0, 9.0), (9.6, 10.0), (13.0, 6.0), (11.6, 16.0), (8.0, 21.0), (5.4, 29.0), (2.0, 21.0), (-3.0, 17.0)]); k.both(&beard, self.locks); k.pen(&curve(&[(3.4, 10.6), (7.0, 9.4), (10.6, 10.4)], false), dark(self.locks, 0.5), 1.0, 1.0); k.pen(&line(&[(5.0, 14.0), (5.4, 23.0)]), dark(self.locks, 0.35), 0.9, 1.0);
                let hat = curve(&[(-30.0, -5.0), (-14.0, -14.0), (0.0, -30.0), (4.0, -30.0), (17.0, -14.0), (32.0, -5.0), (14.0, -3.0), (-12.0, -3.0)], true); k.both(&hat, 0xD9B56A); k.fill(&poly(&[(-28.0, -5.4), (-13.0, -13.6), (-1.0, -28.6), (-4.0, -12.0), (-8.0, -3.6)]), 0xB08A46); for a in [-20.0f32, -9.0, 3.0, 14.0, 24.0] { k.pen(&line(&[(1.0 + a * 0.08, -28.0), (a, -4.2)]), 0x8A6A34, 0.8, 0.7) }
            }
        }
        if band {
            let b = curve(&[(-15.6, -8.4), (-6.0, -11.6), (6.0, -12.4), (15.8, -10.4), (15.6, -5.6), (6.0, -7.0), (-6.0, -6.4), (-15.4, -3.4)], true); k.both(&b, dark(self.legs, 0.1));
            let plate = curve(&[(-3.0, -12.2), (5.0, -13.0), (12.4, -12.0), (12.2, -6.2), (5.0, -7.0), (-2.8, -6.4)], true); k.both(&plate, 0xC9D2DC); k.fill(&poly(&[(-2.0, -11.6), (3.0, -12.2), (0.4, -7.0), (-2.0, -6.9)]), 0xF4F8FC); k.pen(&curve(&[(3.4, -8.6), (5.4, -11.0), (7.2, -8.8), (9.2, -11.0)], false), 0x4E5A6B, 0.9, 1.0);
            for d in [0.0, 7.0] { let s = Self::ribbon((-15.0, -6.0), mix(-24.0, -84.0, l.wind) - d, 17.0, l.t + d, 18.0, 4); Self::band(k, &s, 1.6, 2.4, dark(self.legs, 0.1)) }
        }
    }
    fn fringe(&self, k: &mut Ink, pts: &[V]) {
        let p = poly(pts); k.both(&p, self.locks);
        // Kilau rambut melengkung, dan bayangan di sisi belakangnya.
        k.fill(&curve(&[(-14.6, -5.0), (-15.0, -12.0), (-8.6, -19.6), (-6.0, -19.0), (-10.0, -11.0), (-11.6, -4.0)], true), dark(self.locks, 0.28)); k.pen(&curve(&[(-5.0, -17.0), (3.0, -19.0), (10.6, -15.4)], false), lit(self.locks, 0.42), 2.0, 0.9);
    }

    fn face(&self, k: &mut Ink, l: &Look) {
        let ink = LINE; let old = self.hair == Hair::CAPING; let girl = matches!(self.hair, Hair::KUCIR | Hair::BOB); let kid = self.tall < 0.8;
        // Lebar bukaan mata, kemiringan dan ketinggian alis.
        let (open, slope, high) = match l.face { Face::TENANG => (0.86, 0.0, 0.0), Face::SENANG => (0.9, -0.8, -1.2), Face::MARAH => (0.66, 3.4, 1.4), Face::KAGET => (1.25, -1.4, -3.0), Face::SEDIH => (0.62, -3.2, -0.6), Face::SERIUS => (0.7, 2.0, 0.9) };
        let open = if l.blink { 0.0 } else { open * if old { 0.66 } else if kid { 1.12 } else { 1.0 } }; let laugh = l.face == Face::SENANG && l.mouth > 0.45;
        for (x, w, side) in [(-0.8f32, 4.3f32, -1.0f32), (9.4, 3.1, 1.0)] {
            let y = 1.6; let h = 4.5 * open;
            if open == 0.0 || laugh { let d = if laugh { -2.6 } else { 1.6 }; k.pen(&curve(&[(x - w, y + 0.8), (x, y + 0.8 + d), (x + w, y + 0.8)], false), ink, 1.5, 1.0) } else {
                let white = curve(&[(x - w, y + 0.6), (x - w * 0.5, y - h * 0.92), (x + w * 0.55, y - h * 0.9), (x + w, y + 0.2), (x + w * 0.5, y + h * 0.7), (x - w * 0.5, y + h * 0.75)], true); k.fill(&white, 0xFFFDF8);
                let (rx, ry) = if l.face == Face::KAGET { (w * 0.36, h * 0.38) } else { (w * 0.6, (h * 0.86).max(1.6)) }; let c = (x + 0.7, y - 0.1); k.fill(&oval(c, rx, ry), dark(self.eyes, 0.35)); k.fill(&oval((c.0, c.1 + ry * 0.3), rx * 0.78, ry * 0.62), lit(self.eyes, 0.2)); k.fill(&oval(c, rx * 0.42, ry * 0.46), 0x120E1C); k.fill(&oval((c.0 - rx * 0.36, c.1 - ry * 0.42), rx * 0.34, ry * 0.28), 0xFFFFFF);
                let lash = if girl { 2.3 } else { 1.7 }; k.pen(&curve(&[(x - w - 0.3, y + 0.4), (x - w * 0.5, y - h * 0.95), (x + w * 0.55, y - h * 0.93), (x + w + 0.2, y - 0.1)], false), ink, lash, 1.0); if girl { k.pen(&line(&[(x + side * w, y - 0.6), (x + side * (w + 1.9), y - 2.6)]), ink, 1.3, 1.0) }
                k.pen(&curve(&[(x - w * 0.45, y + h * 0.78), (x + w * 0.45, y + h * 0.74)], false), dark(self.skin, 0.55), 0.7, 1.0);
            }
            let (bx, by) = (x, y - 6.6 + high * 0.8); let s = slope * -side * 0.62; k.pen(&line(&[(bx - w * 0.95, by - s * 0.5), (bx + w * 0.95, by + s * 0.5)]), if old { self.locks } else { dark(self.locks, 0.45) }, if old { 2.4 } else { 1.7 }, 1.0);
        }
        k.pen(&line(&[(7.0, 4.6), (8.0, 6.6), (6.9, 7.0)]), dark(self.skin, 0.55), 0.9, 1.0);
        if girl || kid || l.face == Face::SENANG { for x in [-3.0, 11.0] { k.wash(&oval((x, 7.0), 2.8, 1.4), 0xF0776B, 0.35) } }
        let (mx, my) = (5.8, 10.8); let m = l.mouth.clamp(0.0, 1.0);
        if m > 0.12 { let (w, h) = (mix(2.0, 3.5, m), mix(0.8, 4.0, m)); let q = curve(&[(mx - w, my - h * 0.35), (mx, my - h * 0.5), (mx + w, my - h * 0.35), (mx + w * 0.55, my + h * 0.7), (mx - w * 0.55, my + h * 0.7)], true); k.pen(&q, ink, 1.6, 1.0); k.fill(&q, 0x7A1F2B); if h > 1.8 { k.fill(&oval((mx, my + h * 0.5), w * 0.55, h * 0.26), 0xE8707A); k.fill(&rect(mx - w * 0.62, my - h * 0.4, w * 1.24, h * 0.2), 0xFFFFFF) } }
        else { let d = match l.face { Face::SENANG => 1.5, Face::SEDIH => -1.4, Face::MARAH => -0.9, Face::KAGET => 0.0, _ => 0.3 }; k.pen(&curve(&[(mx - 2.9, my), (mx, my + d), (mx + 2.9, my - 0.1)], false), ink, 1.2, 1.0) }
        if l.face == Face::KAGET { k.fill(&curve(&[(-9.0, -3.0), (-7.4, 0.8), (-9.0, 2.6), (-10.6, 0.8)], true), 0x9ADCF7) }
        if old { k.pen(&curve(&[(-5.4, 6.4), (-3.6, 7.6), (-3.2, 9.6)], false), dark(self.skin, 0.45), 0.8, 0.8) }
    }
}
