//! Simulasi kantor 3D: denah, perabot, dan karyawan yang bekerja, berjalan, dan saling mendatangi untuk bicara.
//! Isi percakapan bukan urusan simulasi; ia hanya tahu siapa bicara kepada siapa dan berapa lama.
use crate::audio::Dice;
use crate::mesh::{glow, Mesh};
use std::f32::consts::PI;

pub const CLIPS: [&str; 7] = ["Idle", "Walking", "Sitting", "Wave", "ThumbsUp", "Yes", "No"];
const COLS: usize = 4;
const GAP_X: f32 = 2.5;
const GAP_Z: f32 = 2.7;
/// Jarak lorong di belakang kursi.
const AISLE: f32 = 0.85;
/// Masuk ke kursi dari satu sisi, tamu berdiri di sisi lainnya.
const ENTER: f32 = 0.62;
const GUEST: f32 = 0.92;
/// Geseran monitor dari tengah meja, supaya wajah pemakainya tidak tertutup.
const MONITOR: f32 = 0.4;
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
/// Percakapan: mendatangi (0), bicara (1), dijawab (2).
struct Talk { id: i32, from: usize, to: usize, say: f32, reply: f32, scold: bool, phase: u8, t: f32, beat: f32 }
struct Spot { at: P, yaw: f32, guest: P }

pub struct Office { desks: Vec<P>, spots: Vec<Spot>, agents: Vec<Agent>, talks: Vec<Talk>, last: i32, dice: Dice, pub half: P, front: f32 }

fn turn(from: f32, to: f32) -> f32 { (to - from + PI).rem_euclid(2.0 * PI) - PI }
/// Badan berputar halus dengan kecepatan yang wajar untuk orang.
fn face(yaw: f32, to: f32, rate: f32, dt: f32) -> f32 { yaw + (turn(yaw, to) * (1.0 - (-rate * dt).exp())).clamp(-5.0 * dt, 5.0 * dt) }
fn gap(a: P, b: P) -> f32 { ((a.0 - b.0).powi(2) + (a.1 - b.1).powi(2)).sqrt() }
/// Baris ganjil menghadap baris sebelumnya, seperti meja kerja yang saling berhadapan.
fn dir(i: usize) -> f32 { if i / COLS % 2 == 1 { -1.0 } else { 1.0 } }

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
        Office { desks, spots, agents, talks: vec![], last: 0, dice, half, front }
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

    /// Meminta [from] mendatangi [to] lalu bicara selama [say] detik dan dijawab [reply] detik.
    /// Mengembalikan nomor percakapan, atau 0 bila salah satunya masih bicara dengan orang lain.
    pub fn talk(&mut self, from: usize, to: usize, say: f32, reply: f32, scold: bool) -> i32 {
        if from.max(to) >= self.agents.len() || self.engaged(from) || self.engaged(to) { return 0 }
        self.last += 1;
        self.talks.push(Talk { id: self.last, from, to, say, reply: if from == to { 0.0 } else { reply }, scold, phase: (from == to) as u8, t: 0.0, beat: 0.0 });
        self.last
    }

    /// [busy] menandai karyawan yang sedang bekerja; mereka kembali ke meja.
    pub fn step(&mut self, dt: f32, busy: &[bool]) {
        let mut left = dt.min(CATCH_UP);
        while left > 0.0 { let d = left.min(0.05); self.tick(d, busy); left -= d }
    }

    fn tick(&mut self, dt: f32, busy: &[bool]) {
        self.converse(dt);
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

    /// Yang sedang luang mengambil kopi, duduk bersama, atau kembali ke meja.
    fn wander(&mut self, i: usize) {
        let roll = self.dice.unit();
        if self.agents[i].plan != Plan::Desk {
            if roll < 0.35 && matches!(self.agents[i].plan, Plan::Spot(_)) { let wait = 6.0 + self.dice.unit() as f32 * 10.0; let clip = [0, 5, 4][self.dice.pick(3)]; let a = &mut self.agents[i]; set(a, clip); a.wait = wait; return }
            self.go(i, Plan::Desk); return
        }
        let free: Vec<usize> = (0..self.spots.len()).filter(|s| !self.agents.iter().any(|a| a.plan == Plan::Spot(*s) || matches!(a.plan, Plan::Guest(_, Some(x)) if x == *s))).collect();
        // Paling banyak setengah tim yang bersantai, supaya kantornya tetap terasa bekerja.
        let out = self.agents.iter().filter(|a| a.plan != Plan::Desk).count();
        if free.is_empty() || out * 2 >= self.agents.len() + 1 || roll < 0.3 { self.agents[i].wait = 5.0 + roll as f32 * 10.0 }
        else { let s = free[self.dice.pick(free.len())]; self.go(i, Plan::Spot(s)) }
    }

    /// Berputar ke arah yang benar lebih dulu, baru duduk atau berdiri santai.
    fn settle(&mut self, i: usize, dt: f32) {
        let want = match self.agents[i].plan { Plan::Desk => if dir(i) > 0.0 { 0.0 } else { PI }, Plan::Spot(s) => self.spots[s].yaw, Plan::Guest(..) => self.agents[i].yaw };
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
        let a = &mut self.agents[i];
        a.blink -= dt;
        if let Some(p) = partner {
            let want = (p.0 - a.at.0).atan2(p.1 - a.at.1);
            if a.seated { a.glance = turn(a.yaw, want).clamp(-1.25, 1.25) } else { a.yaw = face(a.yaw, want, 6.0, dt); a.glance = 0.0 }
        } else if !a.path.is_empty() { a.glance = 0.0 }
        else if a.blink <= 0.0 { a.blink = next; a.glance = if work { if wide > -0.4 { -0.42 } else { 0.0 } } else { wide } }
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
                if self.talks[k].t > 60.0 { self.talks[k].phase = 3 }
                continue;
            }
            let t = &mut self.talks[k];
            t.beat -= dt;
            let beat = t.beat <= 0.0; if beat { t.beat = 2.8 }
            let (scold, first) = (t.scold, t.t <= dt * 1.5);
            if phase == 1 && t.t >= t.say { t.phase = if t.reply > 0.0 { 2 } else { 3 }; t.t = 0.0; t.beat = 0.0 }
            else if phase == 2 && t.t >= t.reply { t.phase = 3 }
            if !beat { continue }
            let (speaker, listener) = if phase == 1 { (from, to) } else { (to, from) };
            let clip = if phase == 2 { 5 } else if scold && (first || self.dice.unit() < 0.5) { 6 } else { [0, 5, 4][self.dice.pick(3)] };
            for (who, clip) in [(speaker, clip), (listener, 0)] { let a = &mut self.agents[who]; if !a.seated && a.path.is_empty() && (a.clip != clip || clip != 0) { set(a, clip) } }
        }
        for t in self.talks.iter().filter(|t| t.phase == 3) {
            self.agents[t.from].wait = 0.8;
            // Yang ditegur kembali ke meja dan bertahan di sana.
            self.agents[t.to].wait = if t.scold && self.agents[t.to].plan == Plan::Desk { 90.0 } else { 0.6 };
        }
        let back: Vec<usize> = self.talks.iter().filter(|t| t.phase == 3).flat_map(|t| [Some(t.from).filter(|_| t.from != t.to), Some(t.to).filter(|_| t.scold)]).flatten().collect();
        self.talks.retain(|t| t.phase != 3);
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
    /// nomor percakapan yang sedang ia ucapkan (negatif bila sedang menjawab, 0 bila diam), dan ketinggian terbangnya 0..1.
    pub fn frame(&self) -> Vec<f32> {
        self.agents.iter().enumerate().flat_map(|(i, a)| {
            let says = self.talks.iter().find_map(|t| match t.phase { 1 if t.from == i => Some(t.id), 2 if t.to == i => Some(-t.id), _ => None }).unwrap_or(0);
            let s = a.sit * a.sit * (3.0 - 2.0 * a.sit);
            [a.at.0 + a.shove.0, a.at.1 + a.shove.1, a.yaw, a.clip as f32, a.since, s, a.look, says as f32, a.air * a.air * (3.0 - 2.0 * a.air)]
        }).collect()
    }

    /// Bidang yang isinya digambar Kotlin, enam angka tiap bidang: x, y, z, arah (derajat), lebar, tinggi.
    /// Urutannya papan tulis, TV, lalu monitor tiap meja.
    pub fn screens(&self) -> Vec<f32> {
        let (w, d) = self.half;
        let mut v = vec![0.0, 1.72, -d + 0.115, 0.0, 3.7, 1.75, -w + 0.145, 1.78, -d * 0.12, 90.0, 3.0, 1.69];
        for (i, (x, z)) in self.desks.iter().enumerate() { let s = dir(i); v.extend([x - MONITOR * s, 1.02, z + 0.645 * s, if s > 0.0 { 180.0 } else { 0.0 }, 0.76, 0.46]) }
        v
    }

    /// Lantai, dinding, dan semua perabot dalam satu model.
    pub fn room(&self, accent: u32, night: bool) -> Vec<u8> {
        let (w, d) = self.half; let mut mesh = Mesh::new(); let m = &mut mesh;
        let (wall, trim, wood, dark) = (0xEFEAE0, 0xFFFFFF, 0xC98F5A, 0x7A4B2A);
        m.at(0.0, -0.06, 0.0).boxy(0xD8BE9C, w * 2.0, 0.12, d * 2.0);
        let mut x = -w + 0.5; while x < w { m.at(x, 0.002, 0.0).boxy(0xC9AC87, 0.025, 0.008, d * 2.0); x += 0.5 }
        // Dinding belakang dan kiri; dua sisi lain terbuka untuk kamera.
        m.at(0.0, 1.5, -d - 0.06).boxy(wall, w * 2.0 + 0.24, 3.0, 0.12).at(-w - 0.06, 1.5, 0.0).boxy(wall, 0.12, 3.0, d * 2.0);
        m.at(0.0, 0.08, -d + 0.02).boxy(trim, w * 2.0, 0.16, 0.04).at(-w + 0.02, 0.08, 0.0).boxy(trim, 0.04, 0.16, d * 2.0);
        m.at(0.0, 2.72, -d + 0.02).boxy(accent, w * 2.0, 0.14, 0.05);
        let sky = glow(if night { 0x1B2350 } else { 0x9AD8FF });
        // Jendela dengan pemandangan kota.
        for x in [-w * 0.65, w * 0.65] {
            m.at(x, 1.75, -d + 0.02).boxy(trim, 2.1, 1.45, 0.08).at(x, 1.75, -d + 0.05).boxy(sky, 1.9, 1.25, 0.05);
            for (i, h) in [0.5, 0.85, 0.62, 1.0, 0.4, 0.72].into_iter().enumerate() {
                let bx = x - 0.78 + i as f32 * 0.31;
                m.at(bx, 1.125 + h / 2.0, -d + 0.08).boxy(if night { 0x2E3868 } else { 0x7FB2D6 }, 0.27, h, 0.02);
                for k in 0..(h / 0.2) as usize { m.at(bx + if (i + k) % 2 == 0 { 0.06 } else { -0.06 }, 1.22 + k as f32 * 0.2, -d + 0.092).boxy(glow(if night { 0xFFD97A } else { 0xEAF6FF }), 0.05, 0.07, 0.01); }
            }
            m.at(x, 1.75, -d + 0.11).boxy(trim, 0.06, 1.25, 0.04).boxy(trim, 1.9, 0.06, 0.04).at(x, 1.0, -d + 0.14).boxy(trim, 2.2, 0.06, 0.26);
            // Lemari rendah berisi buku dan piala di bawah jendela.
            m.at(x, 0.4, -d + 0.3).boxy(wood, 1.9, 0.76, 0.42).at(x, 0.8, -d + 0.3).boxy(dark, 1.98, 0.05, 0.48);
            for k in 0..3 { m.at(x - 0.62 + k as f32 * 0.62, 0.4, -d + 0.52).boxy(0xE2B07C, 0.56, 0.62, 0.02).at(x - 0.62 + k as f32 * 0.62, 0.55, -d + 0.54).boxy(dark, 0.16, 0.03, 0.03); }
            for (k, c) in [0xE8583F, 0x2F7DD1, 0xF2B01E, 0x2BA876, 0x7B4DE0].into_iter().enumerate() { m.at(x - 0.8 + k as f32 * 0.09, 0.96 + (k % 2) as f32 * 0.02, -d + 0.3).boxy(c, 0.075, 0.27 + (k % 2) as f32 * 0.04, 0.2); }
            m.at(x + 0.1, 0.86, -d + 0.3).cylinder(dark, 0.09, 0.07).at(x + 0.1, 0.96, -d + 0.3).cylinder(0xF2B01E, 0.025, 0.14).at(x + 0.1, 1.08, -d + 0.3).cone(0xFFC83D, 0.05, 0.14, 0.11, 14)
                .at(x + 0.65, 0.9, -d + 0.3).cone(0xFFFFFF, 0.08, 0.15, 0.11, 14).at(x + 0.65, 1.06, -d + 0.3).sphere(0x4DB560, 0.15);
        }
        // Rangka papan tulis dengan baki spidol; isinya digambar Kotlin.
        m.at(0.0, 1.72, -d + 0.04).boxy(0x8A93A3, 3.86, 1.91, 0.08).at(0.0, 1.72, -d + 0.085).boxy(0xFFFFFF, 3.72, 1.77, 0.03).at(0.0, 0.78, -d + 0.13).boxy(0x8A93A3, 2.2, 0.04, 0.14);
        for (i, c) in [0x1B2130, 0xE8423F, 0x2F7DD1, 0x2BA876].into_iter().enumerate() { m.at(-0.3 + i as f32 * 0.2, 0.82, -d + 0.14).boxy(c, 0.15, 0.03, 0.03); }
        // TV dinding.
        m.at(-w + 0.05, 1.78, -d * 0.12).boxy(0x14171E, 0.1, 1.83, 3.14).at(-w + 0.11, 1.78, -d * 0.12).boxy(0x05070A, 0.05, 1.73, 3.04);
        for (z, c) in [(-d * 0.12 - 2.2, accent), (-d * 0.12 + 2.2, 0x3BA7A0)] { m.at(-w + 0.03, 1.75, z).boxy(dark, 0.05, 1.1, 0.82).at(-w + 0.05, 1.75, z).boxy(c, 0.04, 0.98, 0.7).at(-w + 0.08, 1.8, z).turn(90.0).prism(0xFFFFFF, &[(-0.13, -0.17), (0.19, 0.0), (-0.13, 0.17)], 0.02); }
        // Lampu garis di sepanjang dinding.
        m.at(0.0, 2.9, -d + 0.05).boxy(glow(accent), w * 2.0 - 0.2, 0.035, 0.03).at(-w + 0.05, 2.9, 0.0).boxy(glow(accent), 0.03, 0.035, d * 2.0 - 0.2);

        for (i, (x, z)) in self.desks.iter().enumerate() {
            let (x, s) = (*x, dir(i)); let z = *z + 0.62 * s;
            // Meja baris ganjil diputar setengah lingkaran.
            let px = |a: f32| x + a * s; let pz = |a: f32| z + a * s;
            m.at(x, 0.62, z).boxy(wood, 1.6, 0.07, 0.72).at(x, 0.36, pz(0.3)).boxy(0xE9DCC8, 1.5, 0.45, 0.04);
            for (a, b) in [(-0.73, -0.3), (0.73, -0.3), (-0.73, 0.3), (0.73, 0.3)] { m.at(x + a, 0.3, z + b).boxy(dark, 0.07, 0.6, 0.07); }
            m.at(px(-MONITOR), 0.67, pz(0.08)).boxy(0x5B6470, 0.28, 0.03, 0.2).at(px(-MONITOR), 0.76, pz(0.09)).boxy(0x5B6470, 0.05, 0.2, 0.04).at(px(-MONITOR), 1.02, pz(0.065)).boxy(0x20242E, 0.82, 0.52, 0.05).at(px(-MONITOR), 1.02, pz(0.1)).disc(accent, 0.05, 0.02, 14);
            m.at(x, 0.67, pz(-0.2)).boxy(0xF5F5F5, 0.44, 0.02, 0.15);
            for r in 0..3 { m.at(x, 0.684, pz(-0.2) + (r as f32 - 1.0) * 0.042).boxy(0xB9C0CB, 0.4, 0.01, 0.026); }
            m.at(px(0.32), 0.675, pz(-0.2)).boxy(0x2B3140, 0.07, 0.03, 0.1);
            match i % 4 {
                0 => { m.at(px(0.58), 0.72, z).cylinder(accent, 0.05, 0.12).at(px(0.62), 0.67, pz(0.2)).boxy(0xFFD84A, 0.14, 0.02, 0.14); }
                1 => { m.at(px(0.55), 0.69, pz(0.05)).boxy(0x2F7DD1, 0.26, 0.05, 0.18).at(px(0.56), 0.74, pz(0.05)).boxy(0xE8583F, 0.24, 0.05, 0.17); }
                2 => { m.at(px(0.58), 0.71, pz(0.08)).cylinder(0xFFFFFF, 0.07, 0.1).at(px(0.58), 0.84, pz(0.08)).sphere(0x4DB560, 0.1); }
                _ => { m.at(px(0.58), 0.67, pz(0.05)).cylinder(0x2B3140, 0.08, 0.03).at(px(0.58), 0.83, pz(0.05)).cylinder(0x2B3140, 0.015, 0.3).at(px(0.52), 0.99, pz(0.05)).cone(glow(0xFFE08A), 0.1, 0.1, 0.04, 14); }
            }
            // Kursi.
            let z = pz(-0.72);
            m.at(x, 0.3, z).boxy(0x3A4152, 0.5, 0.07, 0.42).at(x, 0.62, z - 0.24 * s).boxy(accent, 0.48, 0.5, 0.06).at(x, 0.15, z).cylinder(0x5B6470, 0.04, 0.26).at(x, 0.03, z).cylinder(0x2B3140, 0.24, 0.05);
            // Rak tanaman di antara dua meja yang berhadapan.
            if s < 0.0 {
                let mid = self.desks[i].1 - GAP_Z / 2.0;
                m.at(x, 0.3, mid).boxy(0xFFFFFF, 1.5, 0.6, 0.26).at(x, 0.61, mid).boxy(wood, 1.56, 0.04, 0.3);
                for k in 0..3 { m.at(x - 0.5 + k as f32 * 0.5, 0.69, mid).cone(if k == 1 { accent } else { 0xE07A4F }, 0.07, 0.12, 0.09, 12).at(x - 0.5 + k as f32 * 0.5, 0.83, mid).sphere(if k == 1 { 0x6CC777 } else { 0x4DB560 }, 0.11); }
            }
        }
        // Rak server dengan lampu indikator.
        let (rx, rz) = (w - 0.5, -d + 0.5);
        m.at(rx, 1.0, rz).boxy(0x232833, 0.75, 2.0, 0.7);
        for k in 0..8 { m.at(rx, 0.25 + k as f32 * 0.22, rz + 0.36).boxy(0x3A4152, 0.64, 0.16, 0.02); for (j, c) in [0x34E07B, 0x4AA8FF, 0xFFB02E].into_iter().enumerate() { if (k + j) % 3 != 2 { m.at(rx - 0.24 + j as f32 * 0.07, 0.25 + k as f32 * 0.22, rz + 0.375).boxy(glow(c), 0.035, 0.035, 0.01); } } }
        // Pojok syuting: kamera di tripod dan lampu lembut.
        let (cx, cz) = (-w + 3.1, d - 0.55);
        for a in [0.0f32, 2.1, 4.2] { m.at(cx + a.cos() * 0.14, 0.45, cz + a.sin() * 0.14).cylinder(0x2B3140, 0.02, 0.9); }
        m.at(cx, 1.0, cz).boxy(0x20242E, 0.2, 0.18, 0.3).at(cx + 0.14, 1.0, cz).tilt(90.0).cylinder(0x5B6470, 0.07, 0.12).at(cx, 1.13, cz + 0.05).boxy(accent, 0.05, 0.06, 0.16);
        m.at(cx + 0.8, 0.7, cz + 0.1).cylinder(0x2B3140, 0.025, 1.4).at(cx + 0.8, 1.5, cz + 0.1).boxy(0x2B3140, 0.12, 0.5, 0.6).at(cx + 0.87, 1.5, cz + 0.1).boxy(glow(0xFFF3D6), 0.03, 0.44, 0.54);
        // Lampu lantai dan meja kecil di samping sofa.
        m.at(-w + 0.35, 0.02, d - 3.0).cylinder(0x2B3140, 0.16, 0.04).at(-w + 0.35, 0.75, d - 3.0).cylinder(0x2B3140, 0.02, 1.5).at(-w + 0.35, 1.5, d - 3.0).cone(glow(0xFFE2A8), 0.2, 0.26, 0.12, 16);
        for (s, c) in [(-0.5, accent), (0.45, 0xFFD84A)] { m.at(-w + 0.42, 0.52, d - 1.7 + s).tilt(-18.0).boxy(c, 0.12, 0.34, 0.36); }
        // Ruang santai: karpet, sofa, pojok kopi, meja kecil, tanaman.
        let z = d - 1.45;
        m.at(0.0, 0.012, z).cone(accent, 1.75, 0.02, 1.75, 40).at(0.0, 0.022, z).cone(0xFFF4E0, 1.5, 0.02, 1.5, 40);
        m.at(-w + 0.5, 0.22, d - 1.7).boxy(0x3BA7A0, 0.85, 0.3, 1.9).at(-w + 0.17, 0.52, d - 1.7).boxy(0x33938D, 0.22, 0.6, 1.9);
        for s in [-1.0, 1.0] { m.at(-w + 0.5, 0.36, d - 1.7 + s * 0.98).boxy(0x33938D, 0.85, 0.5, 0.18); }
        m.at(w - 0.45, 0.45, d - 1.65).boxy(0xFFFFFF, 0.6, 0.9, 1.9).at(w - 0.45, 0.92, d - 1.65).boxy(wood, 0.68, 0.06, 2.0)
            .at(w - 0.4, 1.17, d - 2.1).boxy(0xC0392B, 0.36, 0.44, 0.36).at(w - 0.6, 1.08, d - 2.1).boxy(0x2B3140, 0.1, 0.22, 0.24).at(w - 0.6, 0.99, d - 2.1).cylinder(0xFFFFFF, 0.04, 0.08)
            .at(w - 0.42, 1.0, d - 1.3).cylinder(0x8FD3F4, 0.09, 0.1).at(w - 0.42, 1.0, d - 1.0).cylinder(0xFFD84A, 0.07, 0.12);
        for (x, z) in [(-w + 0.45, -d + 0.45), (w - 0.4, d - 0.3), (-w + 0.4, d - 0.35)] {
            m.at(x, 0.2, z).cone(0xE07A4F, 0.17, 0.4, 0.23, 14).at(x, 0.62, z).cylinder(0x6B8E4E, 0.03, 0.5);
            for (dx, h, dz) in [(0.0, 1.0, 0.0), (0.17, 0.82, 0.05), (-0.16, 0.86, -0.05), (0.03, 0.78, 0.17)] { m.at(x + dx, h, z + dz).sphere(0x4DB560, 0.19); }
        }
        mesh.glb()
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
                if n % 400 == 0 { o.talk(n / 400 % people, (n / 400 * 3 + 1) % people, 3.0, 2.0, n % 800 == 0); }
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
            let id = o.talk(from, to, 3.0, 2.0, true) as f32;
            assert!(id > 0.0); assert_eq!(o.talk(from, 7, 1.0, 1.0, false), 0, "satu orang satu percakapan");
            let (mut said, mut replied) = (0.0, 0.0);
            for _ in 0..30 * 90 {
                o.step(DT, &busy); let f = o.frame();
                if f[from * 9 + 7] == id { said += DT; if from != to { let g = gap(seen(&o, from), seen(&o, to)); assert!((0.5..1.6).contains(&g), "berdiri dekat, jarak {g}") } }
                if f[to * 9 + 7] == -id { replied += DT }
            }
            assert!((said - 3.0f32).abs() < 0.2, "bicara {said} detik"); assert!((replied - if from == to { 0.0 } else { 2.0f32 }).abs() < 0.2);
            assert!(!o.engaged(from));
        }
    }

    #[test]
    fn membuka_ruangan_lagi_menyusulkan_waktu() {
        let mut o = Office::new(10, 5); o.step(600.0, &[]);
        assert!(o.agents.iter().any(|a| a.plan != Plan::Desk), "tidak semua kembali ke meja");
        assert_eq!(o.screens().len(), 6 * 12);
    }
}
