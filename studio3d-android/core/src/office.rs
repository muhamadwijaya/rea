//! Simulasi kantor 3D: denah, perabot, dan karyawan yang bekerja di meja atau berjalan-jalan saat luang.
use crate::audio::Dice;
use crate::mesh::{glow, Mesh};
use std::f32::consts::PI;

pub const CLIPS: [&str; 8] = ["Idle", "Walking", "Sitting", "Wave", "ThumbsUp", "Yes", "Dance", "Jump"];
const SPEED: f32 = 1.15;
const COLS: usize = 4;
const GAP_X: f32 = 2.5;
const GAP_Z: f32 = 2.7;
/// Lebar lorong dari kursi ke jalur berjalan.
const AISLE: f32 = 0.85;

type P = (f32, f32);
#[derive(Clone, Copy, PartialEq, Debug)]
enum Plan { Desk, Spot(usize) }
struct Agent { at: P, yaw: f32, path: Vec<P>, plan: Plan, sitting: bool, wait: f32, clip: usize, since: f32, lane: f32 }

pub struct Office { desks: Vec<P>, spots: Vec<(P, f32)>, agents: Vec<Agent>, dice: Dice, pub half: P, front: f32 }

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
        let front = back + (rows as f32 - 1.0) * GAP_Z + 1.25;
        let (w, d) = half;
        let spots = vec![
            ((-w + 1.3, d - 2.2), -PI / 2.0), ((-w + 1.3, d - 1.2), -PI / 2.0),
            ((w - 1.35, d - 2.3), PI / 2.0), ((w - 1.35, d - 1.0), PI / 2.0),
            ((-0.55, d - 1.5), PI / 2.0), ((0.55, d - 1.5), -PI / 2.0),
            ((-1.6, d - 0.9), 0.0), ((1.7, d - 0.9), 0.0),
        ];
        let mut dice = Dice(seed);
        let agents = desks.iter().enumerate().map(|(i, d)| Agent {
            at: *d, yaw: 0.0, path: vec![], plan: Plan::Desk, sitting: true, wait: 1.0 + dice.unit() as f32 * 9.0, clip: 2, since: 9.0, lane: (i % 5) as f32 * 0.09 - 0.18,
        }).collect();
        Office { desks, spots, agents, dice, half, front }
    }

    /// Kursi → lorong belakang meja → lorong samping → ruang santai, atau sebaliknya. Garisnya tidak pernah menembus meja.
    fn route(&self, i: usize, to: Plan) -> Vec<P> {
        let a = &self.agents[i];
        let side = |x: f32| (self.half.0 - 0.75 + a.lane) * if x < 0.0 { -1.0 } else { 1.0 };
        let hall = self.front + 0.35 + a.lane;
        let desk = self.desks[i]; let lane = desk.1 - AISLE + a.lane * 0.6;
        let mut path = vec![];
        let from_desk = a.plan == Plan::Desk;
        let x = side(if from_desk { desk.0 } else { a.at.0 });
        if from_desk { path.extend([(desk.0, lane), (x, lane), (x, hall)]) } else { path.push((a.at.0, hall)) }
        match to {
            Plan::Desk => { let x = side(desk.0); path.extend([(x, hall), (x, lane), (desk.0, lane), desk]) }
            Plan::Spot(s) => { let p = self.spots[s].0; path.extend([(p.0, hall), p]) }
        }
        path
    }

    fn go(&mut self, i: usize, to: Plan) {
        if self.agents[i].path.is_empty() && self.agents[i].plan == to { return }
        // Berubah pikiran di jalan: habiskan dulu jalurnya supaya tidak memotong meja.
        if !self.agents[i].path.is_empty() { return }
        let path = self.route(i, to);
        let a = &mut self.agents[i];
        a.path = path; a.plan = to; a.sitting = false;
    }

    /// [busy] menandai karyawan yang sedang bekerja; mereka kembali ke meja.
    pub fn step(&mut self, dt: f32, busy: &[bool]) {
        for i in 0..self.agents.len() {
            let work = busy.get(i).copied().unwrap_or(false);
            self.agents[i].since += dt;
            if work { self.go(i, Plan::Desk) }
            if self.walk(i, dt) { continue }
            let a = &mut self.agents[i];
            match a.plan {
                Plan::Desk if !a.sitting => { a.sitting = true; set(a, 2); a.wait = 5.0 + self.dice.unit() as f32 * 14.0 }
                Plan::Spot(s) if a.clip == 1 => { a.yaw = self.spots[s].1; set(a, 0); a.wait = 1.5 }
                _ => {}
            }
            if work { continue }
            self.agents[i].wait -= dt;
            if self.agents[i].wait > 0.0 { continue }
            let roll = self.dice.unit();
            if self.agents[i].plan != Plan::Desk && roll < 0.55 {
                let clip = [3, 4, 5, 0, 6, 0][self.dice.pick(6)];
                let a = &mut self.agents[i];
                set(a, clip); a.wait = if clip == 6 { 5.0 } else { 2.6 };
                continue;
            }
            let free: Vec<usize> = (0..self.spots.len()).filter(|s| !self.agents.iter().any(|a| a.plan == Plan::Spot(*s))).collect();
            // Paling banyak setengah tim yang bersantai, supaya kantornya tetap terasa bekerja.
            let out = self.agents.iter().filter(|a| a.plan != Plan::Desk).count();
            if self.agents[i].plan == Plan::Desk && !free.is_empty() && out * 2 < self.agents.len() + 1 { let s = free[self.dice.pick(free.len())]; self.go(i, Plan::Spot(s)) }
            else if self.agents[i].plan == Plan::Desk { self.agents[i].wait = 4.0 }
            else { self.go(i, Plan::Desk) }
        }
    }

    fn walk(&mut self, i: usize, dt: f32) -> bool {
        let a = &mut self.agents[i];
        let Some(&to) = a.path.first() else { return false };
        if a.clip != 1 { set(a, 1) }
        let (dx, dz) = (to.0 - a.at.0, to.1 - a.at.1);
        let far = (dx * dx + dz * dz).sqrt(); let step = SPEED * dt;
        if far > 1e-3 {
            let want = dx.atan2(dz);
            let turn = (want - a.yaw + PI).rem_euclid(2.0 * PI) - PI;
            a.yaw += turn.clamp(-7.0 * dt, 7.0 * dt);
        }
        if far <= step { a.at = to; a.path.remove(0); if a.path.is_empty() && a.plan == Plan::Desk { a.yaw = 0.0 } }
        else { a.at.0 += dx / far * step; a.at.1 += dz / far * step }
        true
    }

    /// Enam angka per karyawan: x, z, arah (radian), nomor gerak, detik sejak gerak itu mulai, duduk.
    pub fn frame(&self) -> Vec<f32> { self.agents.iter().flat_map(|a| [a.at.0, a.at.1, a.yaw, a.clip as f32, a.since, a.sitting as i32 as f32]).collect() }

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
        for x in [-w * 0.62, w * 0.62] {
            m.at(x, 1.65, -d + 0.02).boxy(trim, 2.1, 1.35, 0.08).at(x, 1.65, -d + 0.05).boxy(sky, 1.9, 1.15, 0.05).at(x, 1.65, -d + 0.08).boxy(trim, 0.06, 1.15, 0.05).boxy(trim, 1.9, 0.06, 0.05);
        }
        // Papan rencana dengan kertas tempel.
        m.at(0.0, 1.6, -d + 0.03).boxy(0x4A5468, 2.3, 1.25, 0.06).at(0.0, 1.6, -d + 0.06).boxy(0xFFFFFF, 2.18, 1.13, 0.05);
        for (i, c) in [0xFFD84A, 0xFF8FA3, 0x8FD0F5, 0x9BE8A8, 0xFFD84A, 0x8FD0F5].into_iter().enumerate() { m.at(-0.8 + (i % 3) as f32 * 0.8, 1.86 - (i / 3) as f32 * 0.5, -d + 0.09).boxy(c, 0.42, 0.32, 0.02); }
        for z in [-d * 0.35, d * 0.35] { m.at(-w + 0.03, 1.75, z).boxy(dark, 0.05, 0.9, 1.3).at(-w + 0.05, 1.75, z).boxy(if z < 0.0 { accent } else { 0x3BA7A0 }, 0.04, 0.76, 1.16).at(-w + 0.08, 1.75, z).turn(90.0).disc(0xFFFFFF, 0.24, 0.02, 24); }

        for (i, (x, z)) in self.desks.iter().enumerate() {
            let (x, z) = (*x, *z + 0.62);
            m.at(x, 0.62, z).boxy(wood, 1.6, 0.07, 0.72).at(x, 0.36, z + 0.3).boxy(0xE9DCC8, 1.5, 0.45, 0.04);
            for (a, b) in [(-0.73, -0.3), (0.73, -0.3), (-0.73, 0.3), (0.73, 0.3)] { m.at(x + a, 0.3, z + b).boxy(dark, 0.07, 0.6, 0.07); }
            // Layar menghadap karyawan; dari kamera terlihat punggungnya, digeser supaya wajah tidak tertutup.
            m.at(x - 0.5, 0.68, z + 0.05).boxy(0x5B6470, 0.24, 0.03, 0.18).at(x - 0.5, 0.78, z + 0.06).boxy(0x5B6470, 0.05, 0.2, 0.04).at(x - 0.5, 0.98, z + 0.08).boxy(0x2B3140, 0.58, 0.36, 0.05)
                .at(x - 0.5, 0.98, z + 0.05).boxy(glow(0x6FC7FF), 0.52, 0.3, 0.02).at(x - 0.5, 0.98, z + 0.11).disc(accent, 0.05, 0.02, 14);
            m.at(x, 0.67, z - 0.12).boxy(0xF5F5F5, 0.42, 0.02, 0.15);
            match i % 4 {
                0 => { m.at(x + 0.58, 0.72, z).cylinder(accent, 0.05, 0.12); }
                1 => { m.at(x + 0.55, 0.69, z + 0.05).boxy(0x2F7DD1, 0.26, 0.05, 0.18).at(x + 0.56, 0.74, z + 0.05).boxy(0xE8583F, 0.24, 0.05, 0.17); }
                2 => { m.at(x + 0.58, 0.71, z + 0.08).cylinder(0xFFFFFF, 0.07, 0.1).at(x + 0.58, 0.84, z + 0.08).sphere(0x4DB560, 0.1); }
                _ => { m.at(x + 0.58, 0.67, z + 0.05).cylinder(0x2B3140, 0.08, 0.03).at(x + 0.58, 0.83, z + 0.05).cylinder(0x2B3140, 0.015, 0.3).at(x + 0.52, 0.99, z + 0.05).cone(glow(0xFFE08A), 0.1, 0.1, 0.04, 14); }
            }
            // Kursi.
            let z = z - 0.72;
            m.at(x, 0.3, z).boxy(0x3A4152, 0.5, 0.07, 0.42).at(x, 0.62, z - 0.24).boxy(accent, 0.48, 0.5, 0.06).at(x, 0.15, z).cylinder(0x5B6470, 0.04, 0.26).at(x, 0.03, z).cylinder(0x2B3140, 0.24, 0.05);
        }
        // Ruang santai: karpet, sofa, pojok kopi, meja kecil, tanaman.
        let z = d - 1.45;
        m.at(0.0, 0.012, z).cone(accent, 1.75, 0.02, 1.75, 40).at(0.0, 0.022, z).cone(0xFFF4E0, 1.5, 0.02, 1.5, 40);
        m.at(-w + 0.5, 0.22, d - 1.7).boxy(0x3BA7A0, 0.85, 0.3, 1.9).at(-w + 0.17, 0.52, d - 1.7).boxy(0x33938D, 0.22, 0.6, 1.9);
        for s in [-1.0, 1.0] { m.at(-w + 0.5, 0.36, d - 1.7 + s * 0.98).boxy(0x33938D, 0.85, 0.5, 0.18); }
        m.at(w - 0.45, 0.45, d - 1.65).boxy(0xFFFFFF, 0.6, 0.9, 1.9).at(w - 0.45, 0.92, d - 1.65).boxy(wood, 0.68, 0.06, 2.0)
            .at(w - 0.4, 1.17, d - 2.1).boxy(0xC0392B, 0.36, 0.44, 0.36).at(w - 0.6, 1.08, d - 2.1).boxy(0x2B3140, 0.1, 0.22, 0.24).at(w - 0.6, 0.99, d - 2.1).cylinder(0xFFFFFF, 0.04, 0.08)
            .at(w - 0.42, 1.0, d - 1.3).cylinder(0x8FD3F4, 0.09, 0.1).at(w - 0.42, 1.0, d - 1.0).cylinder(0xFFD84A, 0.07, 0.12);
        for (x, z) in [(-w + 0.45, -d + 0.45), (w - 0.45, -d + 0.45), (-w + 0.4, d - 0.35)] {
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

    /// Badan karyawan (jari-jari 0,25) tidak boleh menembus meja milik siapa pun.
    fn hits(o: &Office, at: P) -> bool { o.desks.iter().any(|(x, z)| (at.0 - x).abs() < 0.8 + 0.2 && (at.1 - (z + 0.62)).abs() < 0.36 + 0.15) }

    #[test]
    fn karyawan_berjalan_tanpa_menembus_meja_dan_kembali_saat_bekerja() {
        for people in [1, 6, 10, 13] {
            let mut o = Office::new(people, 7);
            let (mut left, mut spots) = (vec![false; people], 0);
            for _ in 0..30 * 240 {
                o.step(1.0 / 30.0, &[]);
                for (i, a) in o.agents.iter().enumerate() {
                    left[i] |= a.plan != Plan::Desk;
                    assert!(!hits(&o, a.at), "{people} orang, karyawan {i} di {:?}", a.at);
                    assert!(a.at.0.abs() < o.half.0 && a.at.1.abs() < o.half.1);
                }
                let out: Vec<_> = o.agents.iter().filter_map(|a| if let Plan::Spot(s) = a.plan { Some(s) } else { None }).collect();
                let mut one = out.clone(); one.sort(); one.dedup();
                assert_eq!(one.len(), out.len(), "satu tempat hanya untuk satu orang");
                spots = spots.max(out.len());
            }
            assert!(left.iter().filter(|l| **l).count() * 2 >= people, "sebagian besar pernah jalan-jalan");
            assert!(spots >= 1);
            for _ in 0..30 * 70 { o.step(1.0 / 30.0, &vec![true; people]) }
            for (i, a) in o.agents.iter().enumerate() { assert!(a.sitting && a.at == o.desks[i] && a.clip == 2 && a.yaw == 0.0, "karyawan {i} belum di meja") }
        }
    }
}
