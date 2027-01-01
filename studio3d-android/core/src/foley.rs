//! Bunyi film: latar tempat, kejadian di naskah, gerak slide, dan naik turunnya ketegangan. Semuanya dihitung di ponsel dari naskahnya, tanpa unduhan dan tanpa AI.
use crate::audio::{Dice, RATE};
use crate::model::MusicMood;
use crate::names;
use crate::reel::Line;
use crate::tone::stem;
use std::f64::consts::{PI, TAU};
use MusicMood as M;

names! {
    /// Nama kecilnya yang dipakai sound() di film.js. Baris kedua: latar yang bisa sepanjang adegan.
    Kind {
        POP, WHOOSH, DING, THUMP, CLICK, PAPER, SPLASH, RISE, CRASH, SPARKLE, STEP, BOOM, THUNDER, HEART, DOOR, KNOCK, CLOCK, BELL, GLASS, SWORD, COIN, GUN, STING, SLIDE, STEPS, RUN, HOOVES, TYPING, SHUTTER, PHONE, WHISPER, CHEER,
        WIND, RAIN, SEA, FIRE, NIGHT, BIRDS, CROWD, WATER, ENGINE, TRAIN, DRONE
    }
}
impl Kind {
    fn of(name: &str) -> Option<Kind> { Kind::ALL.iter().copied().find(|k| k.name().eq_ignore_ascii_case(name)) }
    fn bed(self) -> bool { self >= Kind::WIND }
    fn seconds(self) -> f64 {
        use Kind::*;
        match self { POP | CLICK | THUMP | STEP | PAPER => 0.25, WHOOSH | SPLASH => 0.5, SLIDE => 0.42, CRASH | SWORD => 0.9, RISE | SHUTTER => 0.9, DING | SPARKLE | GUN | GLASS => 1.1, KNOCK => 0.9, COIN => 0.7, DOOR | STING | WHISPER | STEPS | RUN | WIND => 1.7,
            TYPING | HOOVES | PHONE => 1.8, BOOM | HEART | CHEER => 2.2, CLOCK => 2.4, THUNDER | BELL => 3.4, _ => 4.0 }
    }
}

impl Kind {
    /// Kerasnya pada gain 1: puncak untuk bunyi sesaat, rata-rata untuk latar. Semua bunyi disamakan ke angka ini, jadi tidak ada yang tiba-tiba memekakkan.
    fn loud(self) -> f32 {
        use Kind::*;
        match self { DRONE => 0.045, NIGHT | BIRDS => 0.03, _ if self.bed() => 0.05, DING | SPARKLE | COIN | PHONE | CLOCK | WHISPER => 0.22, CLICK | PAPER | STEP | STEPS | RUN | TYPING | RISE | POP | CHEER | DOOR => 0.32, SLIDE | WHOOSH => 0.36, BOOM | THUNDER | STING | GUN => 0.8, _ => 0.5 }
    }
}

/// Satu bunyi. long: lamanya dalam detik, 0 berarti sepanjang bunyi itu biasanya.
#[derive(Debug, Clone, Default, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Sound { pub at: f32, pub kind: String, pub gain: f32, #[serde(default)] pub long: f32 }
fn sound(at: f32, kind: Kind, gain: f32, long: f32) -> Sound { Sound { at: at.max(0.0), kind: kind.name().to_lowercase(), gain, long } }

/// Penyaring yang berdengung di satu nada.
#[derive(Default)]
struct Ring { a: f64, b: f64 }
impl Ring { fn of(&mut self, x: f64, hz: f64, r: f64) -> f64 { let y = 2.0 * r * (TAU * hz / RATE as f64).cos() * self.a - r * r * self.b + x * 2.0 * (TAU * hz / RATE as f64).sin() * (1.0 - r).sqrt(); self.b = self.a; self.a = y; y } }

/// Menyusun semua bunyi menjadi satu rekaman.
pub fn effects(all: &[Sound], samples: usize) -> Vec<f32> {
    use Kind::*;
    let mut out = vec![0f32; samples]; let rate = RATE as f64;
    for (number, s) in all.iter().filter(|s| s.at.is_finite() && s.at >= 0.0).take(900).enumerate() {
        let Some(kind) = Kind::of(&s.kind) else { continue }; let seconds = if s.long > 0.0 && kind.bed() { s.long as f64 } else { kind.seconds() };
        let from = (s.at as f64 * rate) as usize; let mut dice = Dice(77 + number as u64 * 7919); let (mut low, mut slow, mut phase, mut deep) = (0.0f64, 0.0f64, 0.0f64, 0.0f64); let (mut r1, mut r2, mut r3) = (Ring::default(), Ring::default(), Ring::default());
        // Keadaan bunyi acak: butir hujan, letupan api, kicau, ketikan.
        let (mut grain, mut pitch, mut next) = (0.0f64, 900.0f64, 0.0f64); let turn = 0.94 + dice.unit() * 0.12; let odd = dice.unit();
        if from >= samples { continue } let count = (seconds * rate) as usize; let mut one: Vec<f32> = Vec::with_capacity(count);
        for i in 0..count {
            let t = i as f64 / rate; let p = t / seconds; let n = dice.unit() * 2.0 - 1.0; let bell = (PI * p).sin();
            // Desis yang disaring; makin besar k makin terang.
            let mut hiss = |k: f64| { low += (n - low) * k; slow += (low - slow) * k * 0.25; low - slow };
            let mut glide = |hz: f64| { phase += hz * turn / rate * TAU; phase.sin() };
            let tick = |every: f64, count: f64| { let k = (t / every).floor(); if k < count { Some(t - k * every) } else { None } };
            let v = match kind {
                POP => glide(420.0 + 900.0 * (p * 2.0).min(1.0)) * (-t * 26.0).exp() * 0.5,
                WHOOSH => hiss(0.05 + 0.28 * bell) * bell * bell * 1.3,
                SLIDE => hiss(0.04 + (0.1 + 0.12 * odd) * p) * bell * bell * 1.25,
                DING => ((TAU * 1318.5 * t).sin() + 0.5 * (TAU * 2637.0 * t).sin()) * (-t * 5.0).exp() * 0.22,
                SPARKLE => { let k = (t / 0.09).floor(); let u = t - k * 0.09; if k < 7.0 { (TAU * 1568.0 * 1.1225f64.powf(k * 1.7) * t).sin() * (-u * 22.0).exp() * 0.14 } else { 0.0 } }
                THUMP => glide(130.0 * (-t * 14.0).exp() + 42.0) * (-t * 13.0).exp() * 0.8,
                STEP => (glide(95.0) * 0.4 + hiss(0.2) * 0.6) * (-t * 38.0).exp() * 0.6,
                STEPS | RUN => { let (every, count) = if kind == STEPS { (0.44, 4.0) } else { (0.235, 7.0) }; tick(every, count).map_or(0.0, |u| ((TAU * 88.0 * u).sin() * 0.5 + hiss(0.22) * 0.9) * (-u * 34.0).exp() * (0.8 + 0.2 * (t * 7.3).sin()) * 0.6) }
                HOOVES => { let u = t % 0.46; let k = [0.0, 0.13, 0.25].iter().rev().find(|x| u >= **x).map_or(0.0, |x| u - x); (r1.of(n, 620.0, 0.985) * 9.0 + (TAU * 140.0 * k).sin() * 0.5) * (-k * 42.0).exp() * 0.55 }
                CLICK => n * (-t * 420.0).exp() * 0.4 + (TAU * 2100.0 * t).sin() * (-t * 160.0).exp() * 0.2,
                PAPER => hiss(0.5) * (-t * 13.0).exp() * (0.55 + 0.45 * (t * 170.0).sin()) * 0.7,
                SPLASH => hiss(0.3) * (-t * 8.0).exp() * 0.8 + glide(520.0 + 700.0 * (t * 21.0).sin().abs()) * (-t * 11.0).exp() * 0.12,
                CRASH => hiss(0.35) * (-t * 6.0).exp() * 0.8 + glide(70.0) * (-t * 9.0).exp() * 0.5,
                RISE => glide(260.0 + 900.0 * p * p) * bell * 0.16 + hiss(0.05 + 0.3 * p) * p * 0.25,
                // Dentuman bioskop: nada turun sampai dasar, lalu gaungnya lama menghilang.
                BOOM => (glide(38.0 + 74.0 * (-t * 7.0).exp()) * 0.85 + hiss(0.06) * (-t * 5.0).exp() * 0.9) * (-t * 2.1).exp() * (t * 400.0).min(1.0),
                THUNDER => { deep += (n - deep) * 0.018; (deep * 5.5 * (0.45 + 0.55 * (t * 9.0 + (t * 3.1).sin() * 2.0).sin().abs()) + hiss(0.3) * (-t * 9.0).exp() * 0.9) * (-t * 1.25).exp() * (t * 60.0).min(1.0) }
                HEART => tick(0.78, 3.0).map_or(0.0, |u| { let hit = |a: f64| if u >= a { (TAU * (48.0 + 34.0 * (-(u - a) * 30.0).exp()) * (u - a)).sin() * (-(u - a) * 17.0).exp() } else { 0.0 }; (hit(0.0) + hit(0.24) * 0.7) * 0.85 }),
                // Engsel tersendat-sendat yang menggetarkan papan pintunya.
                DOOR => { phase += (26.0 + 46.0 * p + 16.0 * (t * 5.3).sin()) * turn / rate; let pulse = if phase >= 1.0 { phase -= 1.0; 1.0 + n * 0.5 } else { 0.0 }; (r1.of(pulse, 640.0 + 260.0 * p, 0.994) * 26.0 + r2.of(pulse, 1720.0 + 300.0 * (t * 2.0).sin(), 0.992) * 15.0) * bell.sqrt() * 0.55 }
                KNOCK => tick(0.24, 3.0).map_or(0.0, |u| (r1.of(n, 340.0, 0.97) * 7.0 + (TAU * 170.0 * u).sin() * 0.7) * (-u * 46.0).exp() * 0.8),
                CLOCK => tick(0.5, 5.0).map_or(0.0, |u| { let high = if (t / 0.5) as i64 % 2 == 0 { 2600.0 } else { 2050.0 }; (r1.of(n, high, 0.96) * 8.0 * (-u * 130.0).exp() + (TAU * high * u).sin() * (-u * 190.0).exp() * 0.3) * 0.5 }),
                BELL => [(1.0, 1.0, 0.9), (2.0, 0.6, 1.3), (2.4, 0.45, 1.6), (3.0, 0.3, 2.2), (4.52, 0.2, 3.4)].iter().map(|(h, a, d)| (TAU * 220.0 * h * t).sin() * a * (-t * d).exp()).sum::<f64>() * 0.26 * (t * 300.0).min(1.0),
                GLASS => { if t > next { next = t + 0.012 + dice.unit() * 0.09 * (1.0 + t * 3.0); pitch = 2400.0 + dice.unit() * 4600.0; grain = (-t * 2.6).exp() } grain *= 0.9991; (TAU * pitch * t).sin() * grain * 0.3 + hiss(0.7) * (-t * 24.0).exp() * 0.7 }
                SWORD => [2130.0, 3370.0, 4410.0, 5290.0].iter().enumerate().map(|(k, h)| (TAU * h * turn * t).sin() * (-t * (4.0 + k as f64 * 2.0)).exp()).sum::<f64>() * 0.12 + hiss(0.6) * (-t * 30.0).exp() * 0.5,
                COIN => { let u = if t > 0.08 { t - 0.08 } else { t }; let h = if t > 0.08 { 2637.0 } else { 1975.5 }; ((TAU * h * u).sin() + 0.35 * (TAU * h * 2.76 * u).sin()) * (-u * 8.0).exp() * 0.24 }
                GUN => (hiss(0.55) * (-t * 20.0).exp() * 1.3 + glide(62.0 + 120.0 * (-t * 40.0).exp()) * (-t * 14.0).exp() * 0.8 + { deep += (n - deep) * 0.05; deep } * (-t * 3.6).exp() * 0.9).clamp(-0.95, 0.95),
                // Gesekan dawai yang sumbang, membesar mendadak.
                STING => { let e = (t * 26.0).min(1.0) * (-t * 2.3).exp(); [1.0, 1.06, 1.414, 1.5, 2.12].iter().map(|h| { let x = (311.0 * h * t * (1.0 + 0.003 * (t * 34.0).sin())).fract(); x * 2.0 - 1.0 }).sum::<f64>() * e * 0.1 + glide(44.0) * e * 0.4 }
                TYPING => { if t > next { next = t + 0.07 + dice.unit() * 0.13; grain = 0.7 + dice.unit() * 0.5; pitch = 1500.0 + dice.unit() * 900.0 } grain *= 0.9972; r1.of(n, pitch, 0.95) * 7.0 * grain * 0.5 }
                SHUTTER => tick(0.13, 2.0).map_or(0.0, |u| (n * (-u * 150.0).exp() * 0.45 + r1.of(n, 3100.0, 0.95) * 4.0 * (-u * 60.0).exp()) * 0.6),
                PHONE => if t % 0.9 < 0.55 { let w = if (t * 22.0) as i64 % 2 == 0 { 1090.0 } else { 1370.0 }; glide(w) * 0.16 * ((t % 0.9) * 90.0).min(1.0) } else { 0.0 },
                WHISPER => { let talk = ((t * 21.0).sin() * (t * 8.7).sin()).max(0.0); (r1.of(n, 2300.0 + 700.0 * (t * 11.0).sin(), 0.97) * 7.0 + hiss(0.6) * 0.25) * talk * bell * 0.55 }
                CHEER => { let many = (t * 3.0).min(1.0) * (-((t - 1.2).max(0.0)) * 2.2).exp(); if dice.unit() > 0.9985 { grain = 1.0 } grain *= 0.996; (r1.of(n, 950.0, 0.985) * 5.0 + r2.of(n, 1700.0, 0.98) * 3.5 + hiss(0.5) * grain * 0.9) * many * 0.5 }
                WIND => { let gust = 0.55 + 0.45 * (t * 0.7 + odd * 6.0).sin() * (t * 0.23).cos(); (hiss(0.028 + 0.02 * gust) * 1.1 + r1.of(n, 420.0 + 190.0 * gust, 0.996) * 2.4 * gust) * if s.long > 0.0 { gust } else { bell } * 0.9 }
                RAIN => { if dice.unit() > 0.9993 { grain = 0.4 + dice.unit() * 0.6; pitch = 1400.0 + dice.unit() * 2600.0 } grain *= 0.993; n * 0.06 + hiss(0.45) * 0.26 + r1.of(n, pitch, 0.97) * grain * 0.3 }
                SEA => { let wave = (0.5 - 0.5 * (TAU * t / 7.3 + odd * 6.0).cos()).powf(1.7); hiss(0.07 + 0.2 * wave) * (0.16 + 0.85 * wave) * 0.85 }
                FIRE => { if dice.unit() > 0.99975 { grain = 0.5 + dice.unit() * 0.5 } grain *= 0.9935; deep += (n - deep) * 0.012; deep * 1.5 + n * grain * 0.55 + hiss(0.3) * 0.05 }
                NIGHT => { let chirp = |rate_: f64, hz: f64, shift: f64| { let u = (t * rate_ + shift).fract(); if u < 0.45 { (TAU * hz * t).sin() * (TAU * 27.0 * t).sin().max(0.0) * (u / 0.45 * PI).sin() } else { 0.0 } }; (chirp(0.9, 4350.0, 0.0) + chirp(0.71, 4710.0, 0.4) * 0.7 + chirp(0.57, 3980.0, odd) * 0.5) * 0.16 + hiss(0.05) * 0.06 }
                BIRDS => { if t > next { next = t + 0.16 + dice.unit() * 1.3; grain = 0.5 + dice.unit() * 0.5; pitch = 2300.0 + dice.unit() * 2300.0; deep = t } let u = t - deep; let e = if u < 0.13 { (u / 0.13 * PI).sin() } else { 0.0 }; glide(pitch + 1500.0 * (u * 48.0).sin()) * e * grain * 0.24 + hiss(0.08) * 0.05 }
                CROWD => { let m = |a: f64, b: f64| 0.55 + 0.45 * (t * a).sin() * (t * b).sin(); (r1.of(n, 480.0, 0.99) * 4.2 * m(7.1, 2.9) + r2.of(n, 850.0, 0.985) * 3.2 * m(9.7, 4.1) + r3.of(n, 1350.0, 0.98) * 1.9 * m(12.3, 3.3)) * 0.5 }
                WATER => { if t > next { next = t + 0.02 + dice.unit() * 0.09; grain = 0.3 + dice.unit() * 0.7; pitch = 420.0 + dice.unit() * 900.0; deep = t } let u = t - deep; (TAU * (pitch + 2600.0 * u) * u).sin() * (-u * 55.0).exp() * grain * 0.16 + hiss(0.16) * 0.2 }
                ENGINE => { let hz = 46.0 + 7.0 * (t * 0.6).sin(); let x = glide(hz); (x + 0.6 * (phase * 2.0).sin() + 0.4 * (phase * 3.0 + x).sin() + 0.2 * (phase * 6.0).sin()) * 0.17 + hiss(0.05) * 0.25 }
                TRAIN => { let u = t % 0.95; let k = if u >= 0.17 { u - 0.17 } else { u }; (r1.of(n, 260.0, 0.985) * 7.0 + (TAU * 82.0 * k).sin() * 0.5) * if u < 0.5 { (-k * 24.0).exp() } else { 0.0 } * 0.6 + hiss(0.04) * 0.4 }
                // Dengung rendah yang berdenyut pelan; terasa lebih daripada terdengar.
                DRONE => ((TAU * 55.0 * t).sin() + (TAU * 55.7 * t).sin() * 0.8 + (TAU * 82.9 * t).sin() * 0.5 + (TAU * 116.5 * t).sin() * 0.25 * (t * 0.5).sin()) * 0.15 * (0.75 + 0.25 * (t * 0.31 + odd).sin()) + hiss(0.012) * 0.5,
            };
            let edge = if kind.bed() && s.long > 0.0 { (t / 0.9).min(1.0) * ((seconds - t) / 1.3).min(1.0) } else { ((seconds - t) * 60.0).min(1.0) };
            one.push((v * edge) as f32);
        }
        let now = if kind.bed() { (one.iter().map(|v| v * v).sum::<f32>() / one.len().max(1) as f32).sqrt() } else { one.iter().fold(0f32, |a, v| a.max(v.abs())) };
        let peak = one.iter().fold(0f32, |a, v| a.max(v.abs())); let gain = (kind.loud() / now.max(1e-4)).min(0.8 / peak.max(1e-4)) * s.gain.clamp(0.0, 1.5); for (o, v) in out[from..].iter_mut().zip(&one) { *o += v * gain }
    }
    out
}

/// Kata di naskah dan bunyinya. Angkanya kerasnya.
const HEARD: [(Kind, f32, &[&str]); 31] = [
    (Kind::RAIN, 0.55, &["hujan", "gerimis", "rintik"]), (Kind::THUNDER, 0.9, &["petir", "guntur", "guruh", "kilat", "halilintar"]), (Kind::WIND, 0.5, &["angin", "badai", "topan", "salju", "gurun", "tebing"]),
    (Kind::SEA, 0.5, &["laut", "pantai", "ombak", "samudra", "pulau", "kapal", "perahu"]), (Kind::WATER, 0.5, &["sungai", "parit", "selokan", "berenang", "sumur"]), (Kind::FIRE, 0.6, &["api", "terbakar", "kebakaran", "membakar", "unggun", "obor"]),
    (Kind::NIGHT, 0.45, &["malam", "jangkrik", "sawah"]), (Kind::BIRDS, 0.4, &["pagi", "burung", "hutan", "taman", "kebun", "desa"]), (Kind::CROWD, 0.45, &["kerumunan", "pasar", "ramai", "warga", "pesta", "restoran", "penonton", "prajurit", "pasukan"]),
    (Kind::ENGINE, 0.45, &["mobil", "motor", "truk", "mengemudi", "menyetir", "mesin", "bus"]), (Kind::TRAIN, 0.55, &["kereta", "stasiun", "rel"]),
    (Kind::DOOR, 0.6, &["pintu", "gerbang", "lemari", "peti"]), (Kind::KNOCK, 0.7, &["mengetuk", "diketuk", "ketukan"]), (Kind::STEPS, 0.6, &["melangkah", "langkah", "menyusuri", "tangga", "lorong", "mendekat"]), (Kind::RUN, 0.65, &["berlari", "lari", "mengejar", "dikejar", "kabur", "melarikan"]),
    (Kind::HOOVES, 0.6, &["kuda", "berkuda", "kavaleri"]), (Kind::CLOCK, 0.55, &["jam", "detik", "menunggu", "alarm"]), (Kind::BELL, 0.5, &["lonceng", "gereja", "kuil", "candi", "kerajaan"]), (Kind::GLASS, 0.6, &["pecah", "memecahkan", "retak"]),
    (Kind::SWORD, 0.55, &["pedang", "keris", "tombak", "bertarung", "pertempuran"]), (Kind::GUN, 0.7, &["menembak", "ditembak", "tembakan", "pistol", "senapan", "peluru"]), (Kind::BOOM, 0.9, &["meledak", "ledakan", "bom", "runtuh", "tabrakan", "menabrak", "raksasa", "gempa"]),
    (Kind::COIN, 0.6, &["uang", "koin", "emas", "harta", "membayar"]), (Kind::TYPING, 0.5, &["mengetik", "komputer", "laptop"]), (Kind::SHUTTER, 0.6, &["foto", "kamera", "memotret", "wartawan"]), (Kind::PHONE, 0.55, &["telepon", "menelepon", "ponsel", "berdering"]),
    (Kind::HEART, 0.8, &["jantung", "takut", "ketakutan", "panik", "gugup", "berdebar", "sekarat"]), (Kind::WHISPER, 0.6, &["berbisik", "bisikan", "arwah", "hantu", "roh", "gaib"]), (Kind::CHEER, 0.6, &["bersorak", "menang", "juara", "merayakan", "berhasil", "merdeka"]),
    (Kind::SPARKLE, 0.6, &["ajaib", "bintang", "berkilau", "ide", "harapan", "keajaiban"]), (Kind::PAPER, 0.7, &["buku", "surat", "kertas", "halaman", "peta", "koran", "naskah"]),
];
const HOT: [&str; 48] = ["mati", "tewas", "meninggal", "darah", "teriak", "berteriak", "menjerit", "jeritan", "hilang", "hantu", "gelap", "takut", "ketakutan", "perang", "serangan", "menyerang", "ledakan", "meledak", "bunuh", "dibunuh", "membunuh", "pembunuh", "senjata", "kabur", "dikejar", "terjebak", "bahaya", "berbahaya", "rahasia", "terungkap", "mengkhianati", "pengkhianat", "hancur", "runtuh", "jatuh", "tenggelam", "terbakar", "panik", "kutukan", "nekat", "melawan", "musuh", "akhirnya", "mustahil", "ternyata", "tiba", "mendadak", "raksasa"];
const COOL: [&str; 16] = ["tenang", "damai", "tersenyum", "pagi", "hangat", "pelan", "tidur", "istirahat", "biasa", "sederhana", "lembut", "cinta", "sahabat", "pulang", "sepi", "sunyi"];
/// Kata yang membalik keadaan; kejutannya jatuh tepat di sini.
const TURN: [&str; 5] = ["tiba", "ternyata", "mendadak", "sayangnya", "seketika"];

/// Naik turunnya emosi satu kalimat menurut katanya: sekitar -0,3 untuk yang tenang sampai 0,75 untuk yang genting.
pub fn stir(text: &str) -> f32 {
    let words: Vec<String> = text.split_whitespace().map(stem).collect(); let count = |list: &[&str]| words.iter().filter(|w| list.contains(&w.as_str())).count() as f32;
    (count(&HOT) * 0.22).min(0.55) - (count(&COOL) * 0.14).min(0.3) + if text.contains('!') { 0.14 } else { 0.0 } + if text.contains('?') { 0.06 } else { 0.0 }
}
/// Kalimat ini membuka kejutan, misalnya "Tiba-tiba" atau "Ternyata".
pub fn twist(text: &str) -> bool { text.split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).take(2).any(|w| TURN.contains(&stem(w).as_str())) }

/// Kerasnya emosi tiap baris dan detik-detik puncaknya.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Drama { pub heat: Vec<(f32, f32)>, pub peaks: Vec<f32> }

pub fn drama(lines: &[Line]) -> Drama {
    let n = lines.len().max(1) as f32;
    let raw: Vec<f32> = lines.iter().enumerate().map(|(i, l)| {
        // Ceritanya sendiri menanjak sampai hampir akhir, lalu mereda.
        let p = i as f32 / n; let arc = if p < 0.82 { 0.3 + 0.35 * p / 0.82 } else { 0.5 }; arc + stir(&l.text)
    }).collect();
    let smooth: Vec<f32> = (0..raw.len()).map(|i| { let a = raw[i.saturating_sub(1)]; let c = raw[(i + 1).min(raw.len() - 1)]; (raw[i] * 0.68 + a * 0.2 + c * 0.12).clamp(0.05, 1.0) }).collect();
    let mut peaks: Vec<f32> = vec![];
    for (i, l) in lines.iter().enumerate() {
        let jump = raw[i] - if i == 0 { raw[i] } else { raw[i - 1] }; if raw[i] < 0.62 || jump < 0.18 { continue }
        let at = l.start + l.words.iter().find(|w| TURN.contains(&stem(&w.word).as_str())).map_or(0.0, |w| w.start); if at > 3.0 && peaks.last().is_none_or(|p| at - p > 18.0) { peaks.push(at) }
    }
    Drama { heat: lines.iter().zip(smooth).map(|(l, h)| (l.start, h)).collect(), peaks }
}

impl Drama {
    fn at(&self, t: f32) -> f32 {
        let k = self.heat.partition_point(|x| x.0 <= t); let Some(b) = self.heat.get(k.saturating_sub(1)) else { return 0.5 }; let from = if k >= 2 { self.heat[k - 2].1 } else { b.1 };
        // Berpindah selama satu setengah detik, tidak melompat.
        from + (b.1 - from) * ((t - b.0) / 1.5).clamp(0.0, 1.0)
    }
    /// Musik mengikuti cerita: pelan dan redup saat tenang, terang dan keras saat memuncak, dan menahan napas tepat sebelum kejutan.
    pub fn shape(&self, music: &mut [f32], strong: f32) {
        let hop = RATE / 50; let (mut low, mut low2, mut gain) = (0f32, 0f32, -1f32);
        for (b, part) in music.chunks_mut(hop).enumerate() {
            let t = (b * hop) as f32 / RATE as f32; let h = self.at(t); let hush = self.peaks.iter().map(|p| { let d = p - t; if (0.0..1.1).contains(&d) { 0.12 + 0.88 * ((d - 0.5) / 0.6).clamp(0.0, 1.0) } else { 1.0 } }).fold(1f32, f32::min);
            let lift = self.peaks.iter().map(|p| { let d = t - p; if (0.0..5.0).contains(&d) { 0.3 * (1.0 - d / 5.0) } else { 0.0 } }).fold(0f32, f32::max);
            let want = (1.0 + strong * ((h - 0.5) * 1.5 + lift)).clamp(0.3, 1.6) * (1.0 - strong.min(1.0) * (1.0 - hush)); if gain < 0.0 { gain = want } let step = (want - gain) / part.len() as f32;
            let open = 1.0 - strong * (0.75 * (1.0 - h * 1.35)).clamp(0.0, 0.75); for v in part { gain += step; low += (*v - low) * 0.16; low2 += (low - low2) * 0.16; *v = (low2 + (*v - low2) * open) * gain }
        }
    }
}

/// Yang terlihat di satu saat: perpindahan gambar, benda yang muncul, atau isi adegan filmnya.
#[derive(Debug, Clone, Default)]
pub struct Sight { pub at: f32, pub kind: Option<Kind>, pub gain: f32, pub about: String, pub long: f32 }

/// Semua bunyi sebuah video. given: bunyi yang sudah ditentukan pembuat gambarnya, yang selalu didahulukan.
pub fn plan(lines: &[Line], sights: &[Sight], given: &[Sound], drama: &Drama, mood: MusicMood, film: bool, kids: bool) -> Vec<Sound> {
    let mut out: Vec<Sound> = given.to_vec(); let end = lines.last().map_or(0.0, |l| l.start + l.seconds); let near = |out: &[Sound], at: f32, gap: f32| out.iter().any(|s| s.long == 0.0 && (s.at - at).abs() < gap);
    let gentle = |k: Kind| !(kids && matches!(k, Kind::GUN | Kind::STING | Kind::WHISPER | Kind::HEART | Kind::DRONE | Kind::SWORD));
    // Kejutan: tanjakan, hening sesaat, lalu hentakan.
    for p in &drama.peaks {
        let (hit, gain) = match mood { M::HOROR if !kids => (Kind::STING, 0.9), M::HOROR | M::TEGANG | M::AKSI | M::EPIK | M::SEJARAH | M::MISTERI => (Kind::BOOM, 0.9), M::CERIA | M::LUCU | M::EDUKASI => (Kind::POP, 0.8), _ => (Kind::THUMP, 0.6) };
        out.push(sound(p - 1.35, Kind::RISE, 0.7, 0.0)); out.push(sound(*p, hit, gain, 0.0)); if film && hit == Kind::STING { out.push(sound(p + 0.05, Kind::BOOM, 0.7, 0.0)) }
    }
    for s in sights { if let Some(k) = s.kind.filter(|k| gentle(*k)) { if k.bed() { out.push(sound(s.at, k, s.gain, s.long.max(1.5))) } else if !near(&out, s.at, 0.3) { out.push(sound(s.at, k, s.gain, 0.0)) } } }
    // Kejadian dan tempat yang disebut naskah atau terlihat di filmnya.
    let mut beds: Vec<(Kind, f32, f32, f32)> = vec![]; let mut heard: Vec<(Kind, f32)> = vec![];
    let mut meet = |out: &mut Vec<Sound>, word: &str, at: f32, long: f32, soft: f32| -> bool {
        let Some((k, gain, _)) = HEARD.iter().find(|(_, _, w)| w.contains(&word)) else { return false }; if !gentle(*k) { return false }
        if k.bed() { beds.push((*k, at, at + long, gain * soft)); return true }
        // Bunyi yang sama tidak diulang dalam waktu dekat, supaya tidak mengganggu narasinya.
        if heard.iter().any(|(x, t)| x == k && (at - t).abs() < 14.0) || out.iter().any(|s| s.long == 0.0 && s.kind != "slide" && (s.at - at).abs() < 1.5) { return false } heard.push((*k, at)); out.push(sound(at, *k, gain * soft, 0.0)); true
    };
    for l in lines { let mut few = 0; for w in &l.words { if few < 2 && meet(&mut out, &stem(&w.word), l.start + w.start, l.seconds - w.start + 3.0, if film { 1.0 } else { 0.8 }) { few += 1 } } }
    for s in sights.iter().filter(|s| !s.about.is_empty()) { for w in s.about.split_whitespace() { if meet(&mut out, &stem(w), s.at + 0.25, s.long.max(2.0), 0.8) { break } } }
    // Latar yang sama disambung, dan paling banyak dua berbunyi bersamaan.
    beds.sort_by(|a, b| a.1.total_cmp(&b.1)); let mut kept: Vec<(Kind, f32, f32, f32)> = vec![];
    for b in beds { if let Some(k) = kept.iter_mut().find(|k| k.0 == b.0 && b.1 < k.2 + 4.0) { k.2 = k.2.max(b.2) } else if kept.iter().filter(|k| k.1 < b.2 && k.2 > b.1).count() < 2 { kept.push(b) } }
    for (k, from, to, gain) in kept { let to = to.min(end); if to - from > 1.0 { out.push(sound(from, k, gain, to - from)) } }
    if film && !kids { match mood { M::HOROR => out.push(sound(0.0, Kind::DRONE, 0.8, end)), M::MISTERI | M::TEGANG => out.push(sound(0.0, Kind::DRONE, 0.45, end)), _ => () } }
    out.retain(|s| s.at < end); out.sort_by(|a, b| a.at.total_cmp(&b.at)); out
}
