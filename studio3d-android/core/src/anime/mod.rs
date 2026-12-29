//! Film ninja 2D: seluruh gambarnya dibuat di sini, dari pemandangan luas, para pemain, sampai kameranya. Android hanya menempelkan teks dan mengubahnya menjadi video.
pub mod body;
pub mod fx;
pub mod ink;
pub mod item;
pub mod land;

use crate::model::{Act, Action, Effect, Face, Hour, Lens, Place, Shot, Take};
use body::{impact, marks, pose, Look, HEROES};
use ink::*;
use land::Land;
use resvg::tiny_skia::{PixmapMut, Transform};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::path::Path;
use std::sync::{Arc, Condvar, Mutex, OnceLock};

/// Satu potongan gambar. [on]: -1 seluruh adegan, 0 benda utama, 1 dan seterusnya benda tambahan.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)] pub struct View { pub at: f32, pub lens: Lens, pub on: i64 }
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Scene { pub start: f32, pub seconds: f32, pub take: Take, /** Nomor di [HEROES]. */ pub cast: Vec<usize>, pub action: Action, pub effect: Effect, /** Gambar benda utama lalu benda tambahannya. */ pub items: Vec<Option<String>>, /** Detik munculnya tiap benda. */ pub cues: Vec<f32>, pub views: Vec<View> }
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Reel { pub width: u32, pub height: u32, pub fps: u32, pub talk: Vec<f32>, pub scenes: Vec<Scene>, pub accent: u32, pub seed: u64 }

/// Potongan terpendek dan terpanjang dalam detik.
const SHORT: f32 = 1.2; const LONG: f32 = 2.7;
/// Jarak lensa terhadap tinggi gambar.
const FOCAL: f32 = 1.2;

/// Nomor pemain menurut namanya; adegan tanpa nama yang dikenal mendapat pemain bergantian supaya wajahnya tidak itu-itu saja.
pub fn cast(shot: &Shot, act: Act, index: usize) -> Vec<usize> {
    let mut all: Vec<usize> = vec![]; for c in &shot.cast { if let Some(i) = HEROES.iter().position(|h| h.name.eq_ignore_ascii_case(c.trim())) { if !all.contains(&i) { all.push(i) } } }
    let least = match act { Act::BERTARUNG | Act::BERBICARA | Act::DUDUK | Act::MEMBAWA => 2, _ => 1 }; let mut k = 0; const PAIR: [usize; 6] = [0, 1, 2, 6, 5, 4];
    while all.len() < least { let i = if act == Act::BERTARUNG && all.len() == 1 { [4, 0, 1][k % 3] } else { PAIR[(index + k) % 6] }; k += 1; if !all.contains(&i) { all.push(i) } }
    all.truncate(5); all
}

/// Arahan 2D sebuah adegan yang hanya punya arahan 3D, misalnya pekerjaan yang dibuat sebelum film 2D ada.
pub fn take(shot: &Shot, i: usize) -> Take {
    use crate::model::{Move as M, Play as Y, Setting3D as S}; if let Some(t) = &shot.take { return t.clone() }
    let outside = [Place::DESA, Place::HUTAN, Place::LEMBAH, Place::ATAP, Place::PADANG, Place::KUIL, Place::TEBING][i % 7];
    let place = match shot.setting { S::STUDIO | S::PANGGUNG | S::MENARA_NEON => outside, S::TAMAN => Place::PADANG, S::KOTA => Place::KOTA, S::MALAM => Place::DESA, S::PASIR => Place::TEBING, S::SALJU => Place::GUNUNG_SALJU, S::LUAR_ANGKASA => Place::ANGKASA, S::RUANG_TAMU => Place::RUMAH, S::DAPUR | S::KAMAR_MANDI => Place::DAPUR, S::LABORATORIUM => Place::LAB, S::BENGKEL => Place::DOJO, S::HUTAN => Place::HUTAN, S::BAWAH_LAUT => Place::BAWAH_LAUT, S::BAWAH_TANAH => Place::GUA, S::DALAM_TUBUH => Place::DALAM_TUBUH };
    let act = match (shot.play, shot.r#move) { (Y::BERTARUNG, _) | (_, M::MEMUKUL) => Act::BERTARUNG, (Y::MENGEJAR, _) | (_, M::LARI) => Act::LARI, (Y::MENGGOTONG | Y::MEMEGANG | Y::BERBARIS, _) => Act::MEMBAWA, (Y::MENGOBROL | Y::MENYERAHKAN, _) => Act::BERBICARA, (Y::BERSORAK | Y::MENARI, _) | (_, M::JOGET | M::JEMPOL) => Act::BERSORAK, (Y::TERKEJUT, _) => Act::TERKEJUT, (_, M::JALAN) => Act::BERJALAN, (_, M::LOMPAT) => Act::MELOMPAT, (_, M::DUDUK) => Act::DUDUK, _ => [Act::MENDARAT, Act::MENUNJUK, Act::BERPIKIR, Act::JURUS, Act::BERBICARA][i % 5] };
    use crate::model::Mood as N; let face = match shot.mood { N::NETRAL => Face::SENANG, N::MARAH => Face::MARAH, N::KAGET => Face::KAGET, N::SEDIH => Face::SEDIH };
    Take { place, hour: if shot.setting == S::MALAM { Hour::MALAM } else { [Hour::SIANG, Hour::PAGI, Hour::SENJA][i / 3 % 3] }, act, face, lens: [Lens::LUAS, Lens::IKUTI, Lens::RENDAH, Lens::ATAS][i % 4] }
}

/// Saat benda utama muncul: jurus memunculkannya di ujung geraknya.
pub fn arrival(act: Act) -> f32 { match act { Act::JURUS => 1.25, Act::MENDARAT => 0.9, _ => 0.3 } }

/// Susunan kamera satu adegan: tempat baru dibuka lebar, benda disorot saat diucapkan, lalu sudutnya terus berganti.
pub fn views(take: &Take, index: usize, fresh: bool, seconds: f32, cues: &[f32], ready: &[bool]) -> Vec<View> {
    use Lens as L; let hero = ready.first() == Some(&true); let mut first = if take.lens == L::BENDA && !hero { L::LUAS } else { take.lens }; if fresh && !matches!(first, L::LUAS | L::ATAS | L::IKUTI) { first = L::LUAS }
    let mut out = vec![View { at: 0.0, lens: first, on: -1 }]; let mut order: Vec<(usize, f32)> = cues.iter().copied().enumerate().filter(|(k, _)| ready.get(*k) == Some(&true)).collect(); order.sort_by(|a, b| a.1.total_cmp(&b.1));
    for (k, t) in order { let at = (t + 0.05).max(out[out.len() - 1].at + SHORT); if at + SHORT <= seconds { out.push(View { at, lens: L::BENDA, on: k as i64 }) } }
    // Lakon besar butuh ruang; percakapan dan reaksi lebih kuat dari dekat.
    let turn: &[L] = match take.act { Act::LARI | Act::MELOMPAT | Act::BERJALAN | Act::MEMBAWA => &[L::RENDAH, L::WAJAH, L::IKUTI, L::ATAS, L::LUAS], Act::BERTARUNG | Act::BERLATIH | Act::JURUS | Act::MENDARAT | Act::MELEMPAR => &[L::RENDAH, L::IKUTI, L::WAJAH, L::LUAS], _ => &[L::BADAN, L::WAJAH, L::LUAS, L::RENDAH, L::ATAS] };
    let mut full: Vec<View> = vec![]; let mut at = index;
    for (i, c) in out.iter().enumerate() {
        let end = out.get(i + 1).map_or(seconds, |n| n.at); let parts = ((end - c.at) / LONG).ceil().max(1.0) as usize; let step = (end - c.at) / parts as f32; full.push(c.clone());
        for p in 1..parts { at += 1; let last = full[full.len() - 1].lens; let lens = if turn[at % turn.len()] == last { at += 1; turn[at % turn.len()] } else { turn[at % turn.len()] }; full.push(View { at: c.at + step * p as f32, lens, on: -1 }) }
    }
    full
}

/// Kamera: letaknya di dunia, jaraknya, dan tinggi cakrawala di layar.
#[derive(Clone, Copy)] pub struct Cam { pub x: f32, pub y: f32, pub far: f32, pub sky: f32, pub w: f32, pub h: f32 }
impl Cam {
    fn new(w: f32, h: f32, tall: f32, sky: f32, (x, y): V, at: f32) -> Cam { Cam { x, y: y - (at - sky) * tall, far: FOCAL * tall, sky, w, h } }
    /// Piksel per sentimeter pada kedalaman [z].
    pub fn scale(&self, z: f32) -> f32 { FOCAL * self.h / (self.far + z).max(1.0) }
    pub fn at(&self, x: f32, y: f32, z: f32) -> V { let s = self.scale(z); (self.w / 2.0 + (x - self.x) * s, self.h * self.sky + (y - self.y) * s) }
}

/// Seorang pemain di panggung pada satu saat.
struct Player { who: usize, x: f32, z: f32, flip: bool, pose: body::Pose, face: Face, order: usize }
struct Thing { sprite: Arc<Sprite>, x: f32, y: f32, z: f32, size: f32, turn: f32, born: f32 }

type Shared = (Place, Hour, Arc<OnceLock<Land>>);
/// Film yang siap digambar, gambar mana pun dan dalam urutan apa pun.
pub struct Show { pub reel: Reel, items: BTreeMap<String, Option<Arc<Sprite>>>, lands: Mutex<Vec<Shared>> }
impl Show {
    pub fn new(reel: Reel) -> Show { let mut items = BTreeMap::new(); for f in reel.scenes.iter().flat_map(|s| s.items.iter().flatten()) { if !items.contains_key(f) { items.insert(f.clone(), item::load(Path::new(f)).map(Arc::new)); } } Show { reel, items, lands: Mutex::new(vec![]) } }
    pub fn frames(&self) -> usize { self.reel.talk.len() }
    fn land(&self, place: Place, hour: Hour) -> Arc<OnceLock<Land>> {
        let mut all = self.lands.lock().unwrap(); if let Some(i) = all.iter().position(|l| l.0 == place && l.1 == hour) { let l = all.remove(i); all.push(l) } else { if all.len() >= 3 { all.remove(0); } all.push((place, hour, Arc::new(OnceLock::new()))) }
        all.last().unwrap().2.clone()
    }

    /// Menggambar gambar ke-[f] ke [out], RGBA delapan bit.
    pub fn draw(&self, f: usize, out: &mut [u8]) {
        let at = f as f32 / self.reel.fps as f32; let i = self.reel.scenes.iter().rposition(|s| s.start <= at + 1e-4).unwrap_or(0); let s = &self.reel.scenes[i]; self.scene(i, (at - s.start).max(0.0), self.reel.talk.get(f).copied().unwrap_or(0.0), out)
    }
    pub fn scene(&self, i: usize, t: f32, talk: f32, out: &mut [u8]) {
        let (w, h) = (self.reel.width, self.reel.height); let Some(to) = PixmapMut::from_bytes(out, w, h) else { return }; let s = &self.reel.scenes[i]; let cell = self.land(s.take.place, s.take.hour);
        let land = cell.get_or_init(|| Land::new(s.take.place, s.take.hour, self.reel.seed.wrapping_add(s.take.place as u64 * 31))); let mut ink = Ink::new(to); self.compose(&mut ink, land, s, i, t, talk);
    }

    fn compose(&self, ink: &mut Ink, land: &Land, s: &Scene, i: usize, t: f32, talk: f32) {
        // Pemainnya bergerak 12 gambar per detik seperti anime, kameranya tetap mulus.
        let beat = (t * 12.0).floor() / 12.0; let (w, h) = (self.reel.width as f32, self.reel.height as f32); let act = s.take.act; let cut = s.views.iter().rposition(|v| v.at <= t).unwrap_or(0); let view = &s.views[cut];
        let end = s.views.get(cut + 1).map_or(s.seconds, |n| n.at); let p = ((t - view.at) / (end - view.at).max(0.1)).clamp(0.0, 1.0); let start = i as f32 * 1370.0;
        let pace = match act { Act::LARI => 560.0, Act::MELOMPAT => 420.0, Act::BERJALAN => 125.0, Act::MEMBAWA => 95.0, _ => 0.0 }; let base = start + pace * t; let speaker = if act == Act::BERBICARA || act == Act::DUDUK { cut % s.cast.len().clamp(1, 2) } else { 0 };
        let players = self.players(s, base, beat); let things = self.things(s, base, t, beat, &players);
        let cam = self.camera(s, view, cut, p, t, base, &players, &things, speaker); let shock = impact(act, t);
        let cam = Cam { x: cam.x + (t * 91.0).sin() * shock * 0.012 * cam.far, y: cam.y + (t * 113.0).cos() * shock * 0.014 * cam.far, ..cam };
        fx::sky(ink, land, &cam, t); fx::ground(ink, land, &cam);
        let near = cam.far < 420.0; for l in land.layers.iter().filter(|l| l.z > 0.0) { layer(ink, l, &cam, t, if near && l.z > 180.0 { 1 } else { 0 }, false) }
        fx::rays(ink, land, t);
        ink.tint = land.light; let mut order: Vec<(f32, bool, usize)> = players.iter().enumerate().map(|(k, p)| (p.z, true, k)).chain(things.iter().enumerate().map(|(k, o)| (o.z, false, k))).collect(); order.sort_by(|a, b| b.0.total_cmp(&a.0));
        let floats = matches!(land.place, Place::ATAP); let wind = match act { Act::LARI | Act::MELOMPAT => 1.0, Act::BERTARUNG => 0.55, Act::JURUS if t > 0.8 => 0.9, Act::BERJALAN => 0.42, _ => if matches!(land.place, Place::DOJO | Place::RUMAH | Place::DAPUR | Place::LAB | Place::GUA) { 0.1 } else { 0.5 + 0.12 * (t * 0.9).sin() } };
        for (_, person, k) in order {
            if person {
                let a = &players[k]; let h0 = &HEROES[a.who]; let z = cam.scale(a.z); let at = cam.at(a.x, 0.0, a.z); let up = (-a.pose.at.1).max(0.0); if !floats || up < 40.0 { ink.wash(&oval(at, 40.0 * z * h0.tall / (1.0 + up * 0.01), 6.5 * z), 0x120E26, 0.34 / (1.0 + up * 0.012)) }
                let old = ink.t; ink.t = Transform::from_row(if a.flip { -z } else { z }, 0.0, 0.0, z, at.0, at.1); ink.line = (1.3 + z * 0.42) / z;
                let blink = ((beat * 1.0 + a.order as f32 * 0.7) % 2.9) < 0.1; let mouth = if a.order == speaker && !matches!(act, Act::LARI | Act::BERTARUNG | Act::MELOMPAT | Act::BERPIKIR) { (talk * 1.5).min(1.0) } else if act == Act::BERSORAK || (act == Act::BERTARUNG && shock > 0.2) || act == Act::TERKEJUT { 0.8 } else { 0.0 };
                h0.draw(ink, &a.pose, &Look { face: a.face, mouth, blink, wind, t: beat }); ink.t = old;
                fx::around(ink, act, a.order, h0, &a.pose, &cam, (a.x, a.z), a.flip, beat, pace);
            } else {
                let o = &things[k]; let z = cam.scale(o.z); let grown = spring((t - o.born) / 0.32); if t >= o.born + 0.05 { let floor = cam.at(o.x, 0.0, o.z); ink.wash(&oval(floor, o.size * 0.42 * z * grown, o.size * 0.05 * z), 0x120E26, 0.3 / (1.0 + (-o.y).max(0.0) * 0.01)); let at = cam.at(o.x, o.y, o.z); o.sprite.stamp(&mut ink.to, at, z * o.size / 100.0 * grown.max(0.02), false, 1.0, 0); if o.turn != 0.0 { fx::shine(ink, at, o.size * z, t - o.born) } }
                fx::poof(ink, cam.at(o.x, o.y - o.size * 0.5, o.z), o.size * z * 0.62, beat - o.born, i as u64 * 7 + k as u64);
            }
        }
        ink.tint = [1.0; 3]; for l in land.layers.iter().filter(|l| l.z <= 0.0) { layer(ink, l, &cam, t, usize::from(l.z < -200.0), pace < 300.0 || view.lens != Lens::IKUTI) }
        fx::floor(ink, w, h);
        fx::air(ink, land, s.effect, &cam, t, self.reel.seed + i as u64);
        // Garis laju dan garis fokus.
        if view.lens == Lens::IKUTI && pace > 300.0 { fx::streaks(ink, w, h, beat, 0.5) }
        let gasp = view.lens == Lens::WAJAH && matches!(s.take.face, Face::KAGET | Face::MARAH | Face::SERIUS); if gasp || (view.lens == Lens::BENDA && t - view.at < 0.7) || shock > 0.35 { fx::focus(ink, w, h, beat, if land.hour == Hour::MALAM || land.fire { 0xFFFFFF } else { LINE }, if gasp { 0.55 } else { 0.75 }) }
        if shock > 0.8 && matches!(act, Act::BERTARUNG | Act::JURUS) && view.lens != Lens::LUAS { fx::flash(ink) }
        if i > 0 && t < 0.26 { fx::slash(ink, w, h, t / 0.26, self.reel.accent, i) }
    }

    fn players(&self, s: &Scene, base: f32, t: f32) -> Vec<Player> {
        let act = s.take.act; let n = s.cast.len(); let has = s.items.iter().any(Option::is_some);
        s.cast.iter().enumerate().map(|(k, who)| {
            let q = k as f32; let mut z = [0.0, 26.0, 54.0, 78.0, 104.0][k % 5]; let mut p = pose(act, t, k); let mut face = s.take.face; let mut flip = false;
            let x = match act {
                Act::BERTARUNG if k < 2 => { flip = k == 1; z = 0.0; 0.0 }
                Act::BERTARUNG => { p = pose(Act::TERKEJUT, t, k); face = Face::KAGET; z = 260.0; flip = k % 2 == 1; (q - 2.0) * 130.0 - 60.0 }
                Act::BERBICARA | Act::DUDUK if n > 1 => { flip = k % 2 == 1; if k > 1 { z = 90.0 } let side = 62.0 + (q / 2.0).floor() * 92.0; if flip { side } else { -side } }
                Act::LARI | Act::MELOMPAT => -q * 118.0, Act::MEMBAWA => -q * 96.0 + if has { 48.0 * (n.min(2) as f32 - 1.0) } else { 0.0 },
                _ if has => -86.0 - q * 82.0, _ => if n == 1 { 0.0 } else { (n as f32 - 1.0) * 46.0 - q * 92.0 },
            };
            // Pasangan bertarung bertukar kiri dan kanan lewat cerminannya.
            let shift = p.at.0 * if flip { -1.0 } else { 1.0 }; p.at.0 = 0.0;
            Player { who: *who, x: base + x + shift, z, flip, pose: p, face, order: k }
        }).collect()
    }

    fn things(&self, s: &Scene, base: f32, t: f32, beat: f32, players: &[Player]) -> Vec<Thing> {
        let act = s.take.act; let mut out = vec![];
        for (k, f) in s.items.iter().enumerate() {
            let Some(sprite) = f.as_ref().and_then(|f| self.items.get(f).cloned().flatten()) else { continue };
            let born = if k == 0 { arrival(act).min(s.seconds * 0.4) } else { s.cues.get(k).copied().unwrap_or(0.5) }; let q = k as f32; let age = (t - born).max(0.0); let float = (t * 2.4 + q).sin() * 4.0;
            let (mut x, mut y, mut z, mut size) = match act {
                Act::LARI | Act::MELOMPAT => (178.0 + q * 128.0, -46.0 + float * 3.0 - q * 34.0, 0.0, if k == 0 { 122.0 } else { 88.0 }),
                Act::MEMBAWA if k == 0 => { let h = players.first().map_or(1.0, |p| HEROES[p.who].tall); (if players.len() > 1 { 2.0 } else { 8.0 }, -174.0 * h + float * 0.6, 0.0, 128.0) }
                Act::BERTARUNG => (if k == 0 { 0.0 } else { (q - 2.0) * 190.0 }, -float - if k == 0 { 185.0 } else { 24.0 }, 190.0, if k == 0 { 165.0 } else { 120.0 }), Act::BERBICARA | Act::DUDUK if players.len() > 1 => (if k == 0 { 0.0 } else { (q * 2.0 - 3.0) * 118.0 }, if k == 0 { 0.0 } else { -96.0 - float }, 70.0 + 20.0 * q, if k == 0 { 118.0 } else { 88.0 }),
                _ => (62.0 + q * 118.0, if k == 0 { 0.0 } else { -22.0 - float }, q * 18.0, if k == 0 { 148.0 } else { 104.0 }),
            };
            if k == 0 { match s.action { Action::TERBANG | Action::MELAYANG | Action::MENGORBIT | Action::SPIRAL if act != Act::MEMBAWA => y -= 34.0 + float * 2.0, Action::MEMBESAR => size *= mix(0.72, 1.24, ease(age / 2.2)), Action::MENGECIL => size *= mix(1.2, 0.72, ease(age / 2.2)), Action::BERGETAR | Action::MELELEH => x += (beat * 60.0).sin() * 2.6, Action::BERDENYUT => size *= 1.0 + 0.07 * (t * 6.0).sin().max(0.0), Action::JATUH if act != Act::MEMBAWA => y -= 520.0 * (1.0 - (age / 0.4).min(1.0)).powi(2), Action::MELUNCUR | Action::MELINTAS if pace_free(act) => x += mix(260.0, 0.0, ease(age / 0.6)), Action::MELOMPAT => y -= 40.0 * (t * 5.0).sin().abs(), _ => y -= 3.0 + float * 0.5 } }
            z += 1.0; out.push(Thing { sprite, x: base + x, y, z, size, turn: 1.0, born });
        }
        out
    }

    #[allow(clippy::too_many_arguments)]
    fn camera(&self, s: &Scene, view: &View, cut: usize, p: f32, t: f32, base: f32, players: &[Player], things: &[Thing], speaker: usize) -> Cam {
        let (w, h) = (self.reel.width as f32, self.reel.height as f32); let e = ease(p); let side = if cut.is_multiple_of(2) { 1.0 } else { -1.0 };
        let shown: Vec<V> = players.iter().take(3).map(|p| (p.x - 40.0, p.x + 40.0)).chain(things.iter().filter(|o| o.born <= t + 0.2).map(|o| { let q = o.size * o.sprite.w / o.sprite.h * 0.5; (o.x - q, o.x + q) })).collect();
        let (left, right) = shown.iter().fold((f32::MAX, f32::MIN), |a, b| (a.0.min(b.0), a.1.max(b.1))); let (mid, spread) = if shown.is_empty() { (base, 60.0) } else { ((left + right) / 2.0, (right - left) / 2.0) };
        // Semua yang tampil harus muat selebar layar tegak.
        let fit = (spread + 14.0) * 2.0 * h / w; let high = if s.take.act == Act::MELOMPAT { 95.0 } else { 0.0 }; let wide = (self.reel.width as f32 / self.reel.height as f32) * fit; let lead = players.get(speaker).or(players.first()); let head = lead.map(|a| (HEROES[a.who].tall, marks(&HEROES[a.who], &a.pose).0)).unwrap_or((1.0, (0.0, -148.0))); let eye = (lead.map_or(base, |a| a.x + if a.flip { -head.1 .0 } else { head.1 .0 }), head.1 .1);
        match view.lens {
            Lens::BENDA => { let i = s.items.iter().take(view.on.max(0) as usize).filter(|f| f.as_ref().is_some_and(|f| self.items.get(f).is_some_and(Option::is_some))).count(); let Some(o) = things.get(i) else { return Cam::new(w, h, 460.0f32.max(fit), 0.5, (mid, 0.0), 0.68) }; let tall = o.size * mix(2.7, 2.25, e) * (o.sprite.w / o.sprite.h * w.recip() * h * 0.62).max(1.0); Cam::new(w, h, tall, 0.56, (o.x + side * mix(-7.0, 7.0, p), o.y - o.size * 0.5), 0.44) }
            Lens::WAJAH if !players.is_empty() => Cam::new(w, h, head.0 * mix(112.0, 96.0, e), 0.5, (eye.0 + side * mix(-3.0, 3.0, p) + 3.0, eye.1 + 2.0), 0.45),
            Lens::BADAN if !players.is_empty() => Cam::new(w, h, mix(300.0, 262.0, e).max(fit), 0.52, (mid + side * mix(-0.02, 0.02, p) * wide, eye.1 + 40.0), 0.46),
            Lens::RENDAH => Cam::new(w, h, mix(450.0, 390.0, e).max(fit), 0.632, (mid + side * mix(-0.04, 0.03, p) * wide, -high), 0.65),
            Lens::ATAS => Cam::new(w, h, mix(1000.0, 820.0, e).max(fit), 0.13, (mid + side * mix(-60.0, 40.0, p), 0.0), 0.6),
            Lens::IKUTI => Cam::new(w, h, 500.0f32.max(fit), 0.46, (mid + mix(-0.06, 0.06, e) * wide, -high), 0.64),
            _ => Cam::new(w, h, mix(1120.0, 880.0, e).max(fit * 1.1), 0.49, (mid + side * mix(-105.0, 30.0, p), -high), 0.65),
        }
    }
}
fn pace_free(a: Act) -> bool { !matches!(a, Act::MEMBAWA | Act::BERTARUNG) }

fn layer(ink: &mut Ink, l: &land::Layer, cam: &Cam, t: f32, blur: usize, clear: bool) {
    if cam.far + l.z < 170.0 || l.all.is_empty() { return } let s = cam.scale(l.z); let slide = l.drift * t; let wide = l.all.iter().map(|x| x.w).fold(0.0, f32::max) * l.size.1; let half = cam.w / 2.0 / s + wide;
    let (a, b) = (((cam.x - slide - half) / l.step).floor() as i64, ((cam.x - slide + half) / l.step).ceil() as i64);
    for k in a..=b { let mut d = noise(k, l.seed); if d.unit() > l.full { continue } let x = (k as f32 + d.of(-l.loose, l.loose)) * l.step + slide; let y = d.of(l.high.0, l.high.1) + if l.bob > 0.0 { (t * 1.3 + k as f32).sin() * l.bob } else { 0.0 }; let size = d.of(l.size.0, l.size.1); let one = &l.all[d.pick(l.all.len())]; let flip = l.loose > 0.0 && d.unit() < 0.5 && l.drift == 0.0; let at = cam.at(x, y, l.z);
        // Yang tinggi di depan kamera hanya boleh membingkai tepi layar, tidak menutupi pemainnya.
        if clear && one.h * size > 70.0 && l.z < -200.0 && at.0 > cam.w * 0.04 && at.0 < cam.w * 0.96 { continue }
        one.stamp(&mut ink.to, at, s * size, flip, 1.0, blur) }
}

/// Jumlah gambar yang disiapkan lebih dulu oleh semua inti prosesor.
const AHEAD: usize = 12;
struct Desk { next: usize, taken: usize, done: BTreeMap<usize, Vec<u8>>, spare: Vec<Vec<u8>>, stop: bool }
/// Pemutar berurutan: beberapa pekerja menggambar bersamaan, hasilnya diambil satu per satu.
pub struct Studio2D { show: Arc<Show>, desk: Arc<(Mutex<Desk>, Condvar)>, crew: Vec<std::thread::JoinHandle<()>> }
impl Studio2D {
    pub fn open(reel: Reel) -> Studio2D {
        let show = Arc::new(Show::new(reel)); let desk = Arc::new((Mutex::new(Desk { next: 0, taken: 0, done: BTreeMap::new(), spare: vec![], stop: false }), Condvar::new()));
        let hands = std::thread::available_parallelism().map_or(4, |n| n.get()).saturating_sub(1).clamp(2, 7);
        let crew = (0..hands).map(|_| { let (show, desk) = (show.clone(), desk.clone()); std::thread::spawn(move || loop {
            let (i, mut page) = { let mut d = desk.0.lock().unwrap(); loop { if d.stop || d.next >= show.frames() { return } if d.next < d.taken + AHEAD { break } d = desk.1.wait(d).unwrap() } let i = d.next; d.next += 1; (i, d.spare.pop().unwrap_or_else(|| vec![0; (show.reel.width * show.reel.height * 4) as usize])) };
            // Satu gambar yang gagal tidak boleh membuat pengambilnya menunggu selamanya.
            let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| show.draw(i, &mut page))); desk.0.lock().unwrap().done.insert(i, page); desk.1.notify_all();
        }) }).collect();
        Studio2D { show, desk, crew }
    }
    /// Gambar berikutnya disalin ke [out]; false bila filmnya sudah habis.
    pub fn next(&self, out: &mut [u8]) -> bool {
        let mut d = self.desk.0.lock().unwrap(); let i = d.taken; if i >= self.show.frames() { return false } let page = loop { if let Some(p) = d.done.remove(&i) { break p } d = self.desk.1.wait(d).unwrap() };
        d.taken += 1; drop(d); let n = page.len().min(out.len()); out[..n].copy_from_slice(&page[..n]); self.desk.0.lock().unwrap().spare.push(page); self.desk.1.notify_all(); true
    }
}
impl Drop for Studio2D { fn drop(&mut self) { self.desk.0.lock().unwrap().stop = true; self.desk.1.notify_all(); for c in self.crew.drain(..) { let _ = c.join(); } } }
