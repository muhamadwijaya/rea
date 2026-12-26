//! Simulasi kantor 3D: denah, perabot, dan karyawan yang bekerja, berjalan, dan saling mendatangi untuk bicara.
//! Isi percakapan bukan urusan simulasi; ia hanya tahu siapa bicara kepada siapa dan berapa lama.
use crate::audio::Dice;
use std::f32::consts::PI;

pub const CLIPS: [&str; 7] = ["Idle", "Walking", "Sitting", "Wave", "ThumbsUp", "Yes", "No"];
const COLS: usize = 4;
const GAP_X: f32 = 2.5;
pub(crate) const GAP_Z: f32 = 2.7;
/// Jarak lorong di belakang kursi.
const AISLE: f32 = 0.85;
/// Masuk ke kursi dari satu sisi, tamu berdiri di sisi lainnya.
const ENTER: f32 = 0.62;
const GUEST: f32 = 0.92;
/// Geseran monitor dari tengah meja, supaya wajah pemakainya tidak tertutup.
pub(crate) const MONITOR: f32 = 0.4;
/// Kecepatan jalan yang pas dengan langkah pada animasinya.
const PACE: f32 = 1.15;
/// Waktu yang disusulkan saat ruangan dibuka lagi, supaya semua orang sudah berpindah sewajarnya.
/// Perjalanan lebih jauh dari ini, dalam meter, ditempuh sambil terbang oleh yang bisa.
const FAR: f32 = 4.5;
const CATCH_UP: f32 = 180.0;

type P = (f32, f32);
#[derive(Clone, Copy, PartialEq, Debug)]
enum Plan { Desk, Spot(usize), Guest(usize, Option<usize>) }
struct Agent {
    at: P, yaw: f32, path: Vec<P>, plan: Plan, seated: bool, sit: f32, wait: f32, clip: usize, since: f32, lane: f32,
    pace: f32, speed: f32, look: f32, glance: f32, blink: f32, shove: P,
    /// wings: bisa terbang. soar: perjalanan ini cukup jauh. air: ketinggian 0..1.
    wings: bool, soar: bool, air: f32,
}
/// Percakapan: mendatangi (0), lalu ucapan ke-1, 2, dan seterusnya bergantian mulai dari penyapa, sampai [DONE]. [lines] lama tiap ucapan.
struct Talk { id: i32, from: usize, to: usize, lines: Vec<f32>, scold: bool, phase: usize, t: f32, beat: f32 }
const DONE: usize = usize::MAX;
/// Ucapan terbanyak dalam satu percakapan; nomor yang dilaporkan [Office::frame] adalah nomor percakapan kali ini ditambah nomor ucapannya.
pub const LINES: usize = 8;
/// Layar bioskop di atas dinding belakang: lebar, tinggi, dan titik tengahnya dari lantai.
pub(crate) const CINEMA: (f32, f32, f32) = (7.0, 3.94, 5.35);
struct Spot { at: P, yaw: f32, guest: P }
/// Sejauh mana benda pemilik boleh ditaruh: ke samping dari tengah, dan ke belakang serta ke depan dari tepi ruang santai, dalam meter.
pub const WIDE: f32 = 5.7;
pub const DEEP: (f32, f32) = (-2.9, 1.7);
/// Tempat bersantai bawaan; sesudahnya adalah tempat berdiri di depan benda milik pemilik.
const LOUNGE: usize = 8;
/// Benda milik pemilik. Hewan berjalan di lorong, tidak pernah menembus meja.
struct Thing { id: i32, home: P, turn: f32, at: P, yaw: f32, roams: bool, usable: bool, den: Den, path: Vec<P>, wait: f32, speed: f32 }
/// Tempat singgah hewan: rumahnya, lorong depan, lorong samping, atau di dekat meja seseorang.
#[derive(Clone, Copy)]
enum Den { Home, Hall(f32), Side(f32, f32), Desk(usize) }

pub struct Office { pub(crate) desks: Vec<P>, spots: Vec<Spot>, things: Vec<Thing>, agents: Vec<Agent>, talks: Vec<Talk>, last: i32, dice: Dice, pub half: P, front: f32,
    /// Ada tontonan di layar besar: yang luang berkumpul dan menghadap ke sana.
    pub film: bool }

fn turn(from: f32, to: f32) -> f32 { (to - from + PI).rem_euclid(2.0 * PI) - PI }
/// Badan berputar halus dengan kecepatan yang wajar untuk orang.
fn face(yaw: f32, to: f32, rate: f32, dt: f32) -> f32 { yaw + (turn(yaw, to) * (1.0 - (-rate * dt).exp())).clamp(-5.0 * dt, 5.0 * dt) }
fn gap(a: P, b: P) -> f32 { ((a.0 - b.0).powi(2) + (a.1 - b.1).powi(2)).sqrt() }
/// Baris ganjil menghadap baris sebelumnya, seperti meja kerja yang saling berhadapan.
pub(crate) fn dir(i: usize) -> f32 { if i / COLS % 2 == 1 { -1.0 } else { 1.0 } }

/// Belokan dibulatkan supaya orang tidak berputar di tempat.
fn rounded(path: Vec<P>, from: P) -> Vec<P> {
    let mut all = vec![from]; for p in path { if gap(*all.last().unwrap(), p) > 0.02 { all.push(p) } }
    let mut out = vec![];
    for i in 1..all.len() {
        let b = all[i];
        let Some(&c) = all.get(i + 1) else { out.push(b); break };
        let a = all[i - 1]; let (la, lc) = (gap(a, b), gap(b, c)); let r = 0.4f32.min(la / 2.0).min(lc / 2.0);
        let (p, q) = ((b.0 + (a.0 - b.0) / la * r, b.1 + (a.1 - b.1) / la * r), (b.0 + (c.0 - b.0) / lc * r, b.1 + (c.1 - b.1) / lc * r));
        for k in 0..=4 { let t = k as f32 / 4.0; let u = 1.0 - t; out.push((u * u * p.0 + 2.0 * u * t * b.0 + t * t * q.0, u * u * p.1 + 2.0 * u * t * b.1 + t * t * q.1)) }
    }
    out
}

impl Office {
    pub fn new(people: usize, seed: u64) -> Office {
        let rows = people.div_ceil(COLS).max(1);
        let half = (COLS as f32 * GAP_X / 2.0 + 1.5, (rows as f32 * GAP_Z + 5.0) / 2.0);
        let back = -half.1 + 2.3;
        let desks: Vec<P> = (0..people).map(|i| {
            let row = i / COLS; let n = if row + 1 == rows { people - row * COLS } else { COLS };
            (((i % COLS) as f32 - (n as f32 - 1.0) / 2.0) * GAP_X, back + row as f32 * GAP_Z)
        }).collect();
        // Ruang santai ada di depan barisan meja.
        let front = back + (rows as f32 - 1.0) * GAP_Z + 1.6;
        let (w, d) = half;
        let spots = [
            ((-w + 1.3, d - 2.2), -PI / 2.0, (-w + 2.2, d - 2.4)), ((-w + 1.3, d - 1.2), -PI / 2.0, (-w + 2.2, d - 1.0)),
            ((w - 1.35, d - 2.3), PI / 2.0, (w - 2.25, d - 2.4)), ((w - 1.35, d - 1.0), PI / 2.0, (w - 2.25, d - 1.0)),
            ((-0.55, d - 1.5), PI / 2.0, (-0.75, d - 2.4)), ((0.55, d - 1.5), -PI / 2.0, (0.75, d - 2.4)),
            ((-1.7, d - 0.9), 0.0, (-2.5, d - 1.2)), ((1.7, d - 0.9), 0.0, (2.5, d - 1.2)),
        ].map(|(at, yaw, guest)| Spot { at, yaw, guest }).into();
        let mut dice = Dice(seed);
        let agents = desks.iter().enumerate().map(|(i, d)| Agent {
            at: *d, yaw: if dir(i) > 0.0 { 0.0 } else { PI }, path: vec![], plan: Plan::Desk, seated: true, sit: 1.0, wait: 2.0 + dice.unit() as f32 * 14.0, clip: 2, since: 9.0,
            lane: dice.unit() as f32 * 0.4 - 0.2, pace: 0.9 + dice.unit() as f32 * 0.35, speed: 0.0, look: 0.0, glance: 0.0, blink: 0.0, shove: (0.0, 0.0), wings: false, soar: false, air: 0.0,
        }).collect();
        Office { desks, spots, things: vec![], agents, talks: vec![], last: 0, dice, half, front, film: false }
    }

    fn lane(&self, desk: usize, own: f32) -> f32 { self.desks[desk].1 - (AISLE + own * 0.5) * dir(desk) }

    /// Dari sebuah tempat ke lorong terdekatnya.
    fn exit(&self, i: usize, plan: Plan, own: f32) -> Vec<P> {
        let hall = self.front + own;
        match plan {
            Plan::Desk => { let d = self.desks[i]; let x = d.0 - ENTER; vec![(x, d.1), (x, self.lane(i, own))] }
            Plan::Spot(s) => vec![(self.spots[s].at.0, hall)],
            Plan::Guest(_, Some(s)) => vec![(self.spots[s].guest.0, hall)],
            Plan::Guest(j, None) => vec![(self.desks[j].0 + GUEST, self.lane(j, own))],
        }
    }
    fn place(&self, i: usize, plan: Plan) -> P {
        match plan {
            Plan::Desk => self.desks[i],
            Plan::Spot(s) => self.spots[s].at,
            Plan::Guest(_, Some(s)) => self.spots[s].guest,
            Plan::Guest(j, None) => (self.desks[j].0 + GUEST, self.desks[j].1),
        }
    }

    /// Lewat lorong belakang kursi dan sisi ruangan. Garisnya tidak pernah menembus meja.
    fn route(&self, i: usize, to: Plan) -> Vec<P> {
        let a = &self.agents[i];
        let mut path = self.exit(i, a.plan, a.lane);
        let mut arrive = self.exit(i, to, a.lane); arrive.reverse(); arrive.push(self.place(i, to));
        let (p, q) = (*path.last().unwrap(), arrive[0]);
        if (p.1 - q.1).abs() > 0.05 { let x = (self.half.0 - 0.75 + a.lane) * if p.0 + q.0 < 0.0 { -1.0 } else { 1.0 }; path.extend([(x, p.1), (x, q.1)]) }
        path.extend(arrive);
        rounded(path, a.at)
    }

    fn go(&mut self, i: usize, to: Plan) {
        // Berubah pikiran di jalan: habiskan dulu jalurnya supaya tidak memotong meja.
        if !self.agents[i].path.is_empty() || self.agents[i].plan == to { return }
        let path = self.route(i, to);
        let a = &mut self.agents[i];
        a.soar = a.wings && gap(a.at, path[0]) + path.windows(2).map(|w| gap(w[0], w[1])).sum::<f32>() > FAR;
        a.path = path; a.plan = to; a.seated = false;
    }

    pub fn wings(&mut self, i: usize, on: bool) { if let Some(a) = self.agents.get_mut(i) { a.wings = on; a.soar &= on } }

    fn engaged(&self, i: usize) -> bool { self.talks.iter().any(|t| t.from == i || t.to == i) }

    /// Meminta [from] mendatangi [to] lalu bergantian bicara; [lines] lama tiap ucapan dalam detik.
    /// Mengembalikan nomor percakapan, atau 0 bila salah satunya masih bicara dengan orang lain.
    pub fn talk(&mut self, from: usize, to: usize, lines: &[f32], scold: bool) -> i32 {
        if lines.is_empty() || from.max(to) >= self.agents.len() || self.engaged(from) || self.engaged(to) { return 0 }
        self.last += 1;
        self.talks.push(Talk { id: self.last, from, to, lines: lines[..lines.len().min(if from == to { 1 } else { LINES })].into(), scold, phase: (from == to) as usize, t: 0.0, beat: 0.0 });
        self.last
    }

    /// [busy] menandai karyawan yang sedang bekerja; mereka kembali ke meja.
    pub fn step(&mut self, dt: f32, busy: &[bool]) {
        let mut left = dt.min(CATCH_UP);
        while left > 0.0 { let d = left.min(0.05); self.tick(d, busy); left -= d }
    }

    fn tick(&mut self, dt: f32, busy: &[bool]) {
        self.converse(dt); self.roam(dt);
        for i in 0..self.agents.len() {
            let work = busy.get(i).copied().unwrap_or(false);
            let visiting = self.talks.iter().any(|t| t.from == i && t.from != t.to);
            let talking = self.talks.iter().any(|t| (t.from == i || t.to == i) && t.phase > 0);
            if work && !visiting && !talking { self.go(i, Plan::Desk) }
            self.agents[i].since += dt * if self.agents[i].clip == 1 { (self.agents[i].speed / PACE).max(0.25) } else { 1.0 };
            self.gaze(i, dt, work, talking);
            if self.walk(i, dt) { continue }
            if !talking { self.settle(i, dt) }
            if work || self.engaged(i) { continue }
            self.agents[i].wait -= dt;
            if self.agents[i].wait > 0.0 { continue }
            self.wander(i);
        }
    }

    /// Benda milik pemilik, tujuh angka tiap benda: nomor tetapnya, x dan z terhadap tepi depan, arah (derajat), jari-jari, berkeliaran, dan bisa dipakai.
    pub fn furnish(&mut self, v: &[f32]) {
        let mut old = std::mem::take(&mut self.things);
        for c in v.chunks_exact(7) {
            let z = self.half.1 + c[2].clamp(DEEP.0, DEEP.1);
            // Di depan tepi ruangan, hidung kapalnya menyempit.
            let side = (self.half.0 - 0.8 - ((z - self.half.1) * 0.92).max(0.0)).min(WIDE); let home = (c[1].clamp(-side, side), z); let turn = c[3].to_radians(); let radius = c[4].clamp(0.05, 1.5);
            let mut t = Thing { id: c[0] as i32, home, turn, at: home, yaw: turn, roams: c[5] > 0.5, usable: c[6] > 0.5, den: Den::Home, path: vec![], wait: 2.0 + self.dice.unit() as f32 * 5.0, speed: 0.0 };
            // Yang sedang berjalan-jalan meneruskan jalannya.
            if let Some(o) = old.iter().position(|o| o.id == t.id && o.roams && t.roams && o.home == home) { let o = old.swap_remove(o); t = Thing { turn, ..o } }
            let near = (home.0, home.1 - radius - 0.5); let spot = Spot { at: near, yaw: 0.0, guest: (home.0 + if home.0 > 0.0 { -0.9 } else { 0.9 }, near.1) };
            let k = LOUNGE + self.things.len(); if k < self.spots.len() { self.spots[k] = spot } else { self.spots.push(spot) }
            self.things.push(t);
        }
    }
    /// Empat angka per benda: x, z, arah (radian), dan kecepatan jalannya.
    pub fn stuff(&self) -> Vec<f32> { self.things.iter().flat_map(|t| [t.at.0, t.at.1, t.yaw, t.speed]).collect() }

    /// Jalan dari sebuah tempat singgah ke lorong depan.
    fn way(&self, home: P, d: Den) -> Vec<P> {
        let hall = self.front + 0.15; let side = |s: f32| s.signum() * (self.half.0 - 0.75);
        match d {
            Den::Home => vec![home, (home.0, hall)],
            Den::Hall(x) => vec![(x, hall)],
            Den::Side(s, z) => vec![(side(s), z), (side(s), hall)],
            Den::Desk(j) => { let (x, z) = (self.desks[j].0 + GUEST, self.lane(j, 0.0)); let s = side(x); vec![(x, z), (s, z), (s, hall)] }
        }
    }
    fn roam(&mut self, dt: f32) {
        for i in 0..self.things.len() {
            if !self.things[i].roams { let t = &mut self.things[i]; t.yaw = t.turn; continue }
            if self.things[i].path.is_empty() {
                let t = &mut self.things[i]; t.speed = 0.0; t.wait -= dt; if t.wait > 0.0 { continue }
                let (roll, r) = (self.dice.unit(), self.dice.unit() as f32); let (w, back) = (self.half.0, self.desks.first().map_or(0.0, |d| d.1));
                let to = if roll < 0.3 || self.desks.is_empty() { Den::Hall((r * 2.0 - 1.0) * (w - 1.2)) } else if roll < 0.5 { Den::Side(if r < 0.5 { -1.0 } else { 1.0 }, back + r * (self.front - back)) }
                    else if roll < 0.8 { Den::Desk(self.dice.pick(self.desks.len())) } else { Den::Home };
                let (at, home, den) = (self.things[i].at, self.things[i].home, self.things[i].den);
                let mut path = self.way(home, den); let mut back = self.way(home, to); back.reverse(); path.extend(back);
                let wait = 3.0 + self.dice.unit() as f32 * 9.0; let t = &mut self.things[i]; t.path = rounded(path, at); t.den = to; t.wait = wait;
            }
            let t = &mut self.things[i]; t.speed = (t.speed + 1.2 * dt).min(0.75); let mut step = t.speed * dt;
            while let Some(&to) = t.path.first() {
                let far = gap(t.at, to);
                if far > 1e-3 { let yaw = (to.0 - t.at.0).atan2(to.1 - t.at.1); t.yaw = face(t.yaw, yaw, 8.0, dt); if turn(t.yaw, yaw).abs() > 1.0 { step *= 0.2 } }
                if far > step { t.at = (t.at.0 + (to.0 - t.at.0) / far * step, t.at.1 + (to.1 - t.at.1) / far * step); break }
                t.at = to; step -= far; t.path.remove(0);
            }
        }
    }

    /// Yang sedang luang mengambil kopi, duduk bersama, atau kembali ke meja.
    fn wander(&mut self, i: usize) {
        let roll = self.dice.unit();
        if self.agents[i].plan != Plan::Desk {
            if roll < if self.film { 0.85 } else { 0.35 } && matches!(self.agents[i].plan, Plan::Spot(_)) { let wait = 6.0 + self.dice.unit() as f32 * 10.0; let clip = [0, 5, 4][self.dice.pick(3)]; let a = &mut self.agents[i]; set(a, clip); a.wait = wait; return }
            self.go(i, Plan::Desk); return
        }
        let free: Vec<usize> = (0..self.spots.len()).filter(|s| *s < LOUNGE || self.things.get(s - LOUNGE).is_some_and(|t| t.usable && !t.roams)).filter(|s| !self.agents.iter().any(|a| a.plan == Plan::Spot(*s) || matches!(a.plan, Plan::Guest(_, Some(x)) if x == *s))).collect();
        // Paling banyak setengah tim yang bersantai, supaya kantornya tetap terasa bekerja.
        let out = self.agents.iter().filter(|a| a.plan != Plan::Desk).count();
        if free.is_empty() || out * 2 >= self.agents.len() + 1 || roll < if self.film { 0.05 } else { 0.3 } { self.agents[i].wait = 5.0 + roll as f32 * 10.0 }
        else { let s = free[self.dice.pick(free.len())]; self.go(i, Plan::Spot(s)) }
    }

    /// Berputar ke arah yang benar lebih dulu, baru duduk atau berdiri santai.
    fn settle(&mut self, i: usize, dt: f32) {
        let want = match self.agents[i].plan { Plan::Desk => if dir(i) > 0.0 { 0.0 } else { PI }, Plan::Spot(_) if self.film => PI, Plan::Spot(s) => self.spots[s].yaw, Plan::Guest(..) => self.agents[i].yaw };
        let fresh = 18.0 + self.dice.unit() as f32 * 26.0;
        let a = &mut self.agents[i];
        a.yaw = face(a.yaw, want, 6.0, dt); let off = turn(a.yaw, want);
        if a.clip == 1 { set(a, 0); a.wait = if a.plan == Plan::Desk { fresh } else { 7.0 + fresh / 3.0 } }
        if a.plan == Plan::Desk {
            if !a.seated && off.abs() < 0.2 { a.seated = true; set(a, 2) }
            if a.seated { a.sit = (a.sit + dt / 0.6).min(1.0) }
        } else if a.clip > 2 && a.since > 2.6 { set(a, 0) }
    }

    /// Arah kepala relatif terhadap badan: ke lawan bicara, ke layar, atau melihat sekeliling.
    fn gaze(&mut self, i: usize, dt: f32, work: bool, talking: bool) {
        let partner = self.talks.iter().find(|t| talking && t.from != t.to && (t.from == i || t.to == i)).map(|t| self.agents[if t.from == i { t.to } else { t.from }].at);
        let (next, wide) = (1.4 + self.dice.unit() as f32 * 3.6, self.dice.unit() as f32 * 1.6 - 0.8);
        let film = self.film && matches!(self.agents[i].plan, Plan::Spot(_));
        let a = &mut self.agents[i];
        a.blink -= dt;
        if let Some(p) = partner {
            let want = (p.0 - a.at.0).atan2(p.1 - a.at.1);
            if a.seated { a.glance = turn(a.yaw, want).clamp(-1.25, 1.25) } else { a.yaw = face(a.yaw, want, 6.0, dt); a.glance = 0.0 }
        } else if !a.path.is_empty() { a.glance = 0.0 }
        else if a.blink <= 0.0 { a.blink = next; a.glance = if film { 0.0 } else if work { if wide > -0.4 { -0.42 } else { 0.0 } } else { wide } }
        a.look += (a.glance - a.look) * (1.0 - (-5.0 * dt).exp());
    }

    fn converse(&mut self, dt: f32) {
        for k in 0..self.talks.len() {
            let (from, to, phase) = { let t = &mut self.talks[k]; t.t += dt; (t.from, t.to, t.phase) };
            if phase == 0 {
                let still = |a: &Agent| a.path.is_empty() && (a.plan != Plan::Desk || a.sit > 0.9);
                if still(&self.agents[to]) && self.agents[from].path.is_empty() {
                    let next = match self.agents[to].plan { Plan::Desk => Some(Plan::Guest(to, None)), Plan::Spot(s) => Some(Plan::Guest(to, Some(s))), Plan::Guest(..) => None };
                    match next {
                        // Berdiri di meja orang lain: ia kembali dulu, baru didatangi.
                        None => self.go(to, Plan::Desk),
                        Some(n) if self.agents[from].plan == n || gap(self.agents[from].at, self.agents[to].at) < 1.35 => { let t = &mut self.talks[k]; t.phase = 1; t.t = 0.0; t.beat = 0.0 }
                        Some(n) => self.go(from, n),
                    }
                }
                if self.talks[k].t > 60.0 { self.talks[k].phase = DONE }
                continue;
            }
            let t = &mut self.talks[k];
            t.beat -= dt;
            let beat = t.beat <= 0.0; if beat { t.beat = 2.8 }
            let (scold, first) = (t.scold, t.t <= dt * 1.5);
            if t.t >= t.lines[phase - 1] { t.phase = if phase < t.lines.len() { phase + 1 } else { DONE }; t.t = 0.0; t.beat = 0.0 }
            if !beat { continue }
            let (speaker, listener) = if phase % 2 == 1 { (from, to) } else { (to, from) };
            let clip = if phase == 2 { 5 } else if scold && phase % 2 == 1 && (first || self.dice.unit() < 0.4) { 6 } else { [0, 5, 4][self.dice.pick(3)] };
            for (who, clip) in [(speaker, clip), (listener, 0)] { let a = &mut self.agents[who]; if !a.seated && a.path.is_empty() && (a.clip != clip || clip != 0) { set(a, clip) } }
        }
        for t in self.talks.iter().filter(|t| t.phase == DONE) {
            self.agents[t.from].wait = 0.8;
            // Yang ditegur kembali ke meja dan bertahan di sana.
            self.agents[t.to].wait = if t.scold && self.agents[t.to].plan == Plan::Desk { 90.0 } else { 0.6 };
        }
        let back: Vec<usize> = self.talks.iter().filter(|t| t.phase == DONE).flat_map(|t| [Some(t.from).filter(|_| t.from != t.to), Some(t.to).filter(|_| t.scold)]).flatten().collect();
        self.talks.retain(|t| t.phase != DONE);
        for i in back { self.go(i, Plan::Desk) }
    }

    fn walk(&mut self, i: usize, dt: f32) -> bool {
        // Menepi bila berpapasan.
        let me = &self.agents[i]; let mut push = (0.0, 0.0);
        let left: f32 = me.path.first().map_or(0.0, |p| gap(me.at, *p)) + me.path.windows(2).map(|w| gap(w[0], w[1])).sum::<f32>();
        if left > 1.6 && me.speed > 0.2 {
            for (j, o) in self.agents.iter().enumerate() {
                let g = gap(me.at, o.at);
                if j == i || o.seated || g > 0.9 { continue }
                let right = (-me.yaw.cos(), me.yaw.sin()); let s = (0.9 - g) * 0.55;
                push = (push.0 + right.0 * s, push.1 + right.1 * s);
            }
            let l = (push.0 * push.0 + push.1 * push.1).sqrt(); if l > 0.26 { push = (push.0 / l * 0.26, push.1 / l * 0.26) }
        }
        let a = &mut self.agents[i]; let k = 1.0 - (-5.0 * dt).exp();
        a.shove = (a.shove.0 + (push.0 - a.shove.0) * k, a.shove.1 + (push.1 - a.shove.1) * k);
        // Lepas landas setelah berdiri, dan mendarat sebelum sampai.
        let up = a.soar && a.sit <= 0.0 && left > 1.3; a.air = (a.air + if up { dt / 0.7 } else { -dt / 0.6 }).clamp(0.0, 1.0);
        if a.path.is_empty() { a.speed = 0.0; a.soar = false; return false }
        // Bangun dulu, baru melangkah.
        if a.sit > 0.0 { if a.clip == 2 { set(a, 0) } a.sit = (a.sit - dt / 0.5).max(0.0); if a.sit > 0.2 { return true } }
        if a.clip != 1 { set(a, 1) }
        let want = (a.pace * (1.0 + 1.1 * a.air)).min(0.35 + left * 1.4);
        a.speed += (want - a.speed).clamp(-3.0 * dt, 1.8 * dt);
        let mut step = a.speed * dt;
        while let Some(&to) = a.path.first() {
            let far = gap(a.at, to);
            if far > 1e-3 { let yaw = (to.0 - a.at.0).atan2(to.1 - a.at.1); a.yaw = face(a.yaw, yaw, 9.0, dt); if turn(a.yaw, yaw).abs() > 1.0 { step *= 0.2 } }
            if far > step { a.at = (a.at.0 + (to.0 - a.at.0) / far * step, a.at.1 + (to.1 - a.at.1) / far * step); break }
            a.at = to; step -= far; a.path.remove(0);
        }
        true
    }

    /// Sembilan angka per karyawan: x, z, arah (radian), nomor gerak, detik gerak itu, duduk 0..1, arah kepala, 
    /// ucapan yang sedang ia katakan (nomor percakapan × [LINES] + urutannya, negatif bila ia yang didatangi, 0 bila diam), dan ketinggian terbangnya 0..1.
    pub fn frame(&self) -> Vec<f32> {
        self.agents.iter().enumerate().flat_map(|(i, a)| {
            let says = self.talks.iter().find_map(|t| match t.phase { 0 | DONE => None, n if t.from == i && n % 2 == 1 => Some(t.id * LINES as i32 + n as i32 - 1), n if t.to == i && n % 2 == 0 => Some(-(t.id * LINES as i32 + n as i32 - 1)), _ => None }).unwrap_or(0);
            let s = a.sit * a.sit * (3.0 - 2.0 * a.sit);
            [a.at.0 + a.shove.0, a.at.1 + a.shove.1, a.yaw, a.clip as f32, a.since, s, a.look, says as f32, a.air * a.air * (3.0 - 2.0 * a.air)]
        }).collect()
    }

    /// Bidang yang isinya digambar Kotlin, enam angka tiap bidang: x, y, z, arah (derajat), lebar, tinggi.
    /// Urutannya papan tulis, TV, lalu monitor tiap meja.
    pub fn screens(&self) -> Vec<f32> {
        let d = self.half.1;
        let mut v = vec![0.0, 1.72, -d + 0.115, 0.0, 3.7, 1.75, 0.0, CINEMA.2, -d - 0.3, 0.0, CINEMA.0, CINEMA.1];
        for (i, (x, z)) in self.desks.iter().enumerate() { let s = dir(i); v.extend([x - MONITOR * s, 1.02, z + 0.645 * s, if s > 0.0 { 180.0 } else { 0.0 }, 0.76, 0.46]) }
        v
    }

    pub fn desk(&self, i: usize) -> P { self.desks[i] }
}

fn set(a: &mut Agent, clip: usize) { a.clip = clip; a.since = 0.0 }

#[cfg(test)]
mod tests {
    use super::*;
    const DT: f32 = 1.0 / 30.0;

    /// Badan karyawan (jari-jari 0,25) tidak boleh menembus meja milik siapa pun.
    fn hits(o: &Office, at: P) -> bool { o.desks.iter().enumerate().any(|(i, (x, z))| (at.0 - x).abs() < 0.8 + 0.2 && (at.1 - (z + 0.62 * dir(i))).abs() < 0.36 + 0.15) }
    fn seen(o: &Office, i: usize) -> P { let f = o.frame(); (f[i * 9], f[i * 9 + 1]) }

    #[test]
    fn karyawan_berjalan_mulus_tanpa_menembus_meja_dan_kembali_saat_bekerja() {
        for people in [1, 6, 10, 16] {
            let mut o = Office::new(people, 7);
            let (mut left, mut spots) = (vec![false; people], 0);
            for n in 0..30 * 300 {
                if n % 400 == 0 { o.talk(n / 400 % people, (n / 400 * 3 + 1) % people, &[3.0, 2.0], n % 800 == 0); }
                let old = o.frame(); o.step(DT, &[]);
                for (i, f) in o.frame().chunks(9).enumerate() {
                    left[i] |= o.agents[i].plan != Plan::Desk;
                    assert!(!hits(&o, (f[0], f[1])), "{people} orang, karyawan {i} di {:?}", o.agents[i].at);
                    assert!(f[0].abs() < o.half.0 && f[1].abs() < o.half.1);
                    assert!(gap((f[0], f[1]), (old[i * 9], old[i * 9 + 1])) < 0.08, "tidak melompat");
                    assert!(turn(old[i * 9 + 2], f[2]).abs() < 0.4, "tidak berbalik mendadak");
                }
                let out: Vec<_> = o.agents.iter().filter_map(|a| if let Plan::Spot(s) = a.plan { Some(s) } else { None }).collect();
                let mut one = out.clone(); one.sort(); one.dedup();
                assert_eq!(one.len(), out.len(), "satu tempat hanya untuk satu orang");
                spots = spots.max(out.len());
            }
            assert!(left.iter().filter(|l| **l).count() * 2 >= people, "sebagian besar pernah jalan-jalan");
            assert!(spots >= 1);
            for _ in 0..30 * 90 { o.step(DT, &vec![true; people]) }
            for (i, a) in o.agents.iter().enumerate() { assert!(a.sit == 1.0 && gap(a.at, o.desks[i]) < 0.01 && a.clip == 2 && turn(a.yaw, if dir(i) > 0.0 { 0.0 } else { PI }).abs() < 0.05, "karyawan {i} belum di meja") }
        }
    }

    #[test]
    fn penegur_mendatangi_lalu_bicara_dan_dijawab() {
        let mut o = Office::new(10, 3); let busy = vec![false; 10];
        for (from, to) in [(0, 9), (5, 2), (4, 4)] {
            let id = o.talk(from, to, &[3.0, 2.0, 1.0], true) as f32 * LINES as f32;
            assert!(id > 0.0); assert_eq!(o.talk(from, 7, &[1.0], false), 0, "satu orang satu percakapan");
            let (mut said, mut replied, mut closed) = (0.0, 0.0, 0.0f32);
            for _ in 0..30 * 90 {
                o.step(DT, &busy); let f = o.frame();
                if f[from * 9 + 7] == id { said += DT; if from != to { let g = gap(seen(&o, from), seen(&o, to)); assert!((0.5..1.6).contains(&g), "berdiri dekat, jarak {g}") } }
                if f[to * 9 + 7] == -id - 1.0 { replied += DT }
                if f[from * 9 + 7] == id + 2.0 { closed += DT }
            }
            assert!((said - 3.0f32).abs() < 0.2, "bicara {said} detik"); assert!((replied - if from == to { 0.0 } else { 2.0f32 }).abs() < 0.2);
            assert!((closed - if from == to { 0.0 } else { 1.0 }).abs() < 0.2, "penegur menanggapi jawabannya");
            assert!(!o.engaged(from));
        }
    }

    #[test]
    fn membuka_ruangan_lagi_menyusulkan_waktu() {
        let mut o = Office::new(10, 5); o.step(600.0, &[]);
        assert!(o.agents.iter().any(|a| a.plan != Plan::Desk), "tidak semua kembali ke meja");
        assert_eq!(o.screens().len(), 6 * 12);
    }

    #[test]
    fn yang_luang_berkumpul_menonton_layar_besar() {
        let mut o = Office::new(10, 9); o.film = true; let mut most = 0;
        for _ in 0..30 * 240 {
            o.step(DT, &[true, true]);
            let there: Vec<&Agent> = o.agents.iter().filter(|a| matches!(a.plan, Plan::Spot(_)) && a.path.is_empty() && a.clip != 1 && a.since > 1.5).collect();
            assert!(there.iter().all(|a| turn(a.yaw, PI).abs() < 0.1), "penonton menghadap layar"); most = most.max(there.len());
        }
        assert!(most >= 3, "hanya {most} yang menonton"); assert!(o.agents[..2].iter().all(|a| a.plan == Plan::Desk), "yang bekerja tetap bekerja");
    }

    #[test]
    fn hewan_berkeliling_tanpa_menembus_meja_dan_benda_dipakai_tim() {
        let mut o = Office::new(10, 7); o.furnish(&[1.0, -1.3, 0.9, 0.0, 0.2, 1.0, 1.0, 2.0, 1.3, 0.9, 90.0, 0.4, 0.0, 1.0, 3.0, 99.0, 99.0, 0.0, 0.4, 0.0, 0.0]);
        let still = o.stuff()[4..].to_vec(); assert!(still[4] < o.half.0 - 1.5 && still[5] <= o.half.1 + DEEP.1, "di dalam kapal"); assert!((still[2] - PI / 2.0).abs() < 1e-3);
        let (mut far, mut used, mut before) = (0.0f32, false, o.things[0].at);
        for _ in 0..30 * 400 {
            o.step(DT, &[]); let c = o.things[0].at; assert!(gap(before, c) < 0.06, "melompat"); before = c; far = far.max(gap(c, o.things[0].home));
            assert!(!o.desks.iter().enumerate().any(|(i, d)| (c.0 - d.0).abs() < 0.8 && ((c.1 - d.1) * dir(i) - 0.65).abs() < 0.35), "menembus meja di {c:?}");
            used |= o.agents.iter().any(|a| a.plan == Plan::Spot(LOUNGE + 1) && a.path.is_empty() && a.clip != 1 && turn(a.yaw, 0.0).abs() < 0.1);
            assert!(!o.agents.iter().any(|a| matches!(a.plan, Plan::Spot(s) if s == LOUNGE || s == LOUNGE + 2)), "yang berjalan dan yang tidak berguna tidak didatangi");
        }
        assert!(far > 3.0, "hanya sejauh {far}"); assert!(used, "tidak ada yang memakainya");
        let at = o.things[0].at; o.furnish(&[1.0, -1.3, 0.9, 0.0, 0.3, 1.0, 1.0]); assert_eq!(o.things[0].at, at, "hewannya tidak kembali ke awal saat benda lain dihapus"); o.step(60.0, &[]); assert_eq!(o.stuff().len(), 4);
    }
}
