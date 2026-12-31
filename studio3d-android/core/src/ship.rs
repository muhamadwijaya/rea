//! Kantor berbentuk jet tempur di luar angkasa. Kapalnya dibagi menjadi beberapa model supaya dinding yang membelakangi kamera bisa
//! diturunkan saat pandangan diputar 360 derajat, dan atapnya menutup saat dilihat dari luar.
use crate::mesh::{glass, glow, Mesh, V};
use crate::office::{dir, Office, CINEMA, GAP_Z, MONITOR};

type P = (f32, f32);
const HULL: u32 = 0x2B3343;
const PLATE: u32 = 0x3D485C;
const WALL: u32 = 0xD3DAE4;
const RIB: u32 = 0x8C98AB;
const DARK: u32 = 0x333C4A;
const TOP: u32 = 0xE9EDF3;
/// Pagar tepi ruangan dan lampu lambung luar.
const RAIL: u32 = 0xFFC21F;
const LAMP: u32 = glow(0xFF2440);
const JET: u32 = glow(0x3FA9FF);
const GLASS: u32 = glass(0x9FD8FF);
/// Tinggi dinding, ambang bawah kaca, dan ambang atasnya.
const HIGH: f32 = 3.0;
const SILL: f32 = 0.95;
const LINTEL: f32 = 2.35;

/// Titik-titik sisi kanan dari hidung ke ekor, lalu cerminannya.
fn mirrored(right: &[P]) -> Vec<P> { right.iter().copied().chain(right.iter().rev().map(|p| (-p.0, p.1))).collect() }
fn ring(plan: &[P], y: f32, kx: f32, kz: f32) -> Vec<V> { plan.iter().map(|p| [p.0 * kx, y, p.1 * kz]).collect() }

impl Office {
    /// Bagian kapal: 0 badan dan perabot, 1 dinding belakang dan ekor, 2 dinding kiri, 3 dinding kanan, 4 dan 5 hidung kaca kanan dan
    /// kiri, 6 atap, 7 semburan mesin, 8 dan 9 kipas sayap, 10 langit, 11 bintang dan planet, 12 Bumi, 13 rangka layar besar.
    pub fn part(&self, n: i32, accent: u32) -> Vec<u8> {
        let mut mesh = Mesh::new(); let m = &mut mesh;
        match n {
            0 => { self.hull(m, accent); self.furniture(m, accent) }
            1 => self.stern(m, accent),
            2 | 3 => self.side(m, accent, if n == 2 { -1.0 } else { 1.0 }),
            4 | 5 => self.nose(m, accent, if n == 4 { 1.0 } else { -1.0 }),
            6 => self.roof(m, accent),
            7 => for x in self.engines() { m.at(x, -0.35, -self.half.1 - 6.6).turn(90.0).tilt(90.0).cone(JET, 0.02, 2.8, 0.5, 18).at(x, -0.35, -self.half.1 - 5.6).turn(90.0).tilt(90.0).cone(glow(0xDDF3FF), 0.02, 1.1, 0.28, 14); },
            8 | 9 => { let (x, z) = self.fan(); for k in 0..4 { m.at(if n == 8 { x } else { -x }, -0.14, z).turn(k as f32 * 45.0).boxy(0xB9C4D4, 2.3, 0.05, 0.2); } m.at(if n == 8 { x } else { -x }, -0.12, z).cylinder(DARK, 0.26, 0.12); }
            10 => return crate::space::sky(),
            11 => return crate::space::stars(),
            12 => return crate::space::earth(),
            _ => cinema(m, accent),
        }
        mesh.glb()
    }

    /// Denah di lantai; [slope] untuk tepi atas, tempat kaca hidungnya rebah ke belakang.
    fn plan(&self, slope: bool) -> Vec<P> {
        let (w, d) = self.half; let (a, b) = if slope { ((0.45, d + 4.6), (2.4, d + 2.7)) } else { ((0.7, d + 6.4), (3.1, d + 3.7)) };
        mirrored(&[a, b, (w, d), (w, -d), (w * 0.8, -d - 1.7), (w * 0.42, -d - 4.3)])
    }
    fn engines(&self) -> [f32; 2] { [-self.half.0 * 0.24, self.half.0 * 0.24] }
    /// Pusat kipas di tengah sayap kanan.
    fn fan(&self) -> P { (self.half.0 + 2.4, -(1.02 * self.half.1 + 1.66) / 2.0) }

    fn hull(&self, m: &mut Mesh, accent: u32) {
        let (w, d) = self.half; let plan = self.plan(false); let z0 = d + 5.5;
        m.at(0.0, 0.0, 0.0).solid(HULL, &[ring(&plan, -2.3, 0.6, 0.8), ring(&plan, -0.95, 1.08, 1.03), ring(&plan, -0.02, 1.05, 1.015)]);
        // Lantai logam dengan sambungan pelat.
        m.solid(0xA9B4C4, &[ring(&plan, -0.02, 1.0, 1.0), ring(&plan, 0.0, 1.0, 1.0)]);
        let mut x = -w + 1.0; while x < w - 0.1 { m.at(x, 0.002, 0.0).boxy(0x8895A9, 0.03, 0.008, d * 2.0); x += 1.0 }
        let mut z = -d + 1.3; while z < d { m.at(0.0, 0.002, z).boxy(0x8895A9, w * 2.0, 0.008, 0.03); z += 1.3 }
        for s in [-1.0, 1.0] {
            // Sayap menyapu ke belakang, dengan kipas di tengahnya.
            let wing = |y0: f32, y1: f32, g: f32| vec![[s * (w + 0.2), y0, 0.25 * d + g], [s * (w + 6.4), y1, -0.62 * d + g], [s * (w + 6.4), y1, -d - 3.4 - g], [s * (w + 0.2), y0, -d - 1.2 - g]];
            m.at(0.0, 0.0, 0.0).solid(HULL, &[wing(-0.95, -0.62, 0.0), wing(-0.55, -0.5, 0.12), wing(-0.24, -0.38, 0.0)]);
            let (fx, fz) = self.fan(); let fx = fx * s;
            m.at(fx, -0.27, fz).ring(DARK, 1.32, 0.13).at(fx, -0.24, fz).cylinder(0x1B212B, 1.25, 0.05).at(fx, -0.2, fz).ring(JET, 1.17, 0.05).at(fx, -0.21, fz).ring(JET, 0.62, 0.03).at(fx, -0.19, fz).cylinder(glow(0xDDF3FF), 0.34, 0.03);
            // Lampu merah di tepi depan dan ujung sayap.
            let edge = |y: f32| vec![[s * (w + 1.0), y, 0.25 * d - 0.35], [s * (w + 5.9), y + 0.06, -0.62 * d + 0.1], [s * (w + 5.9), y + 0.06, -0.62 * d - 0.12], [s * (w + 1.0), y, 0.25 * d - 0.57]];
            m.at(0.0, 0.0, 0.0).solid(LAMP, &[edge(-0.36), edge(-0.2)]);
            m.at(s * (w + 6.35), -0.42, -0.81 * d - 1.7).boxy(PLATE, 0.24, 0.3, 0.38 * d + 3.6).at(s * (w + 6.35), -0.3, -0.62 * d + 0.1).sphere(glow(if s > 0.0 { 0x3DFF8A } else { 0xFF4B3D }), 0.13);
            // Garis lampu di sepanjang lambung.
            m.at(s * (w * 1.065 + 0.02), -0.45, 0.0).boxy(LAMP, 0.06, 0.12, d * 0.7).at(s * (w * 1.065 + 0.02), -0.45, d * 0.75).boxy(LAMP, 0.06, 0.12, d * 0.3).at(s * (w * 1.065 + 0.02), -0.45, -d * 0.75).boxy(LAMP, 0.06, 0.12, d * 0.3);
        }
        for x in self.engines() {
            m.at(x, -0.35, -d - 4.4).turn(90.0).tilt(90.0).cone(PLATE, 0.62, 1.5, 0.78, 20).at(x, -0.35, -d - 5.1).turn(90.0).tilt(90.0).cone(DARK, 0.6, 0.2, 0.66, 20).at(x, -0.35, -d - 5.21).turn(90.0).tilt(90.0).cylinder(glow(0x9FDBFF), 0.5, 0.02);
        }
        // Kokpit: dua kursi pilot dan meja kendali yang menyala.
        for s in [-1.0, 1.0] {
            let x = s * 0.85;
            m.at(x, 0.32, z0 - 3.2).boxy(DARK, 0.56, 0.14, 0.55).at(x, 0.75, z0 - 3.46).boxy(accent, 0.54, 0.8, 0.12).at(x, 1.22, z0 - 3.46).boxy(DARK, 0.3, 0.18, 0.12).at(x, 0.14, z0 - 3.2).cylinder(RIB, 0.08, 0.28);
            m.at(x, 0.42, z0 - 2.1).boxy(DARK, 1.5, 0.84, 0.5).at(x, 0.86, z0 - 2.12).boxy(PLATE, 1.56, 0.06, 0.6);
            for (k, c) in [0x46C8FF, 0xFFC247, 0x4BE38A].into_iter().enumerate() { m.at(x - 0.48 + k as f32 * 0.48, 1.02, z0 - 2.0).boxy(glow(c), 0.4, 0.24, 0.03); }
            for k in 0..6 { m.at(x - 0.6 + k as f32 * 0.24, 0.9, z0 - 2.3).boxy(glow([0xFF5A4D, 0xFFD25A, 0x5AE08C][k % 3]), 0.08, 0.03, 0.05); }
        }
    }

    /// Dinding belakang tempat papan tulis, lalu badan ekor dan dua siripnya.
    fn stern(&self, m: &mut Mesh, accent: u32) {
        let (w, d) = self.half;
        m.at(0.0, HIGH / 2.0, -d - 0.06).boxy(WALL, w * 2.0, HIGH, 0.12).at(0.0, 0.08, -d + 0.02).boxy(RIB, w * 2.0, 0.16, 0.04).at(0.0, 2.72, -d + 0.02).boxy(accent, w * 2.0, 0.1, 0.05).at(0.0, 2.9, -d + 0.05).boxy(glow(accent), w * 2.0 - 0.2, 0.035, 0.03);
        for k in 0..5 { m.at(-w + 0.1 + k as f32 * (w * 2.0 - 0.2) / 4.0, 1.5, -d + 0.03).boxy(RIB, if k == 2 { 0.0 } else { 0.14 }, HIGH, 0.08); }
        // Dua layar bintang: peta perjalanan kapalnya.
        for (s, x) in [(0usize, -w * 0.65), (1, w * 0.65)] {
            m.at(x, 1.75, -d + 0.02).boxy(DARK, 2.1, 1.45, 0.08).at(x, 1.75, -d + 0.05).boxy(glow(0x0B1638), 1.94, 1.29, 0.05);
            m.at(x + 0.35, 1.7, -d + 0.09).disc(glow(if s == 0 { 0x3E8BFF } else { 0xFF9A4D }), 0.34, 0.02, 24).at(x + 0.22, 1.82, -d + 0.105).disc(glow(if s == 0 { 0x8CCBFF } else { 0xFFC98C }), 0.12, 0.01, 14);
            for k in 0..14 { m.at(x - 0.88 + (k * 37 % 90) as f32 * 0.0195, 1.18 + (k * 53 % 60) as f32 * 0.019, -d + 0.08).boxy(glow(0xFFFFFF), 0.025, 0.025, 0.01); }
            for k in 0..5 { m.at(x - 0.75 + k as f32 * 0.17, 1.35 + (k * k) as f32 * 0.035, -d + 0.09).boxy(glow(accent), 0.08, 0.03, 0.01); }
        }
        // Rangka papan tulis dengan baki spidol; isinya digambar Kotlin.
        m.at(0.0, 1.72, -d + 0.04).boxy(DARK, 3.86, 1.91, 0.08).at(0.0, 1.72, -d + 0.085).boxy(0xFFFFFF, 3.72, 1.77, 0.03).at(0.0, 0.78, -d + 0.13).boxy(RIB, 2.2, 0.04, 0.14);
        for (i, c) in [0x1B2130, 0xE8423F, 0x2F7DD1, 0x2BA876].into_iter().enumerate() { m.at(-0.3 + i as f32 * 0.2, 0.82, -d + 0.14).boxy(c, 0.15, 0.03, 0.03); }
        let tail = mirrored(&[(w, -d - 0.12), (w * 0.8, -d - 1.7), (w * 0.42, -d - 4.3)]);
        m.at(0.0, 0.0, 0.0).solid(HULL, &[ring(&tail, 0.0, 1.05, 1.0), ring(&tail, 1.0, 1.08, 1.0), ring(&tail, HIGH, 1.0, 1.0)]);
        m.at(0.0, HIGH + 0.03, -d - 1.9).boxy(PLATE, w * 0.9, 0.08, 2.2).at(0.0, HIGH + 0.08, -d - 1.9).boxy(glow(accent), w * 0.7, 0.03, 0.08);
        for s in [-1.0, 1.0] {
            let fin = |x: f32, y: f32, a: f32, b: f32, t: f32| vec![[s * (x - t), y, a], [s * (x + t), y, a], [s * (x + t), y, b], [s * (x - t), y, b]];
            m.at(0.0, 0.0, 0.0).solid(PLATE, &[fin(w * 0.52, HIGH - 0.1, -d - 0.9, -d - 3.6, 0.13), fin(w * 0.52 + 1.15, 6.6, -d - 3.8, -d - 5.4, 0.05)]);
            m.solid(glow(accent), &[fin(w * 0.52 + 1.14, 6.58, -d - 3.78, -d - 5.42, 0.06), fin(w * 0.52 + 1.18, 6.7, -d - 3.9, -d - 5.45, 0.05)]);
        }
    }

    /// Dinding samping dengan jendela kaca ke luar angkasa.
    fn side(&self, m: &mut Mesh, accent: u32, s: f32) {
        let (w, d) = self.half; let x = s * (w + 0.06); let inner = s * (w - 0.02);
        let (a, b) = (-d + 1.2, d - 0.4); let n = ((b - a) / 1.9).floor(); let l = (b - a) / n;
        let panes: Vec<P> = (0..n as usize).map(|k| (a + k as f32 * l + 0.12, a + (k + 1) as f32 * l - 0.12)).collect();
        m.at(x, SILL / 2.0, 0.0).boxy(WALL, 0.12, SILL, d * 2.0).at(x, (LINTEL + HIGH) / 2.0, 0.0).boxy(WALL, 0.12, HIGH - LINTEL, d * 2.0);
        let mut from = -d;
        for (a, b) in panes.iter().copied().chain([(d, d)]) {
            if a - from > 0.01 { m.at(x, (SILL + LINTEL) / 2.0, (from + a) / 2.0).boxy(WALL, 0.12, LINTEL - SILL, a - from); }
            if b > a { m.at(x, (SILL + LINTEL) / 2.0, (a + b) / 2.0).boxy(GLASS, 0.03, LINTEL - SILL, b - a); for y in [SILL, LINTEL] { m.at(inner, y, (a + b) / 2.0).boxy(RIB, 0.1, 0.07, b - a + 0.1); } }
            from = b;
        }
        m.at(inner, 0.08, 0.0).boxy(RIB, 0.04, 0.16, d * 2.0).at(s * (w - 0.05), 2.9, 0.0).boxy(glow(accent), 0.03, 0.035, d * 2.0 - 0.2).at(s * (w - 0.05), 0.22, 0.0).boxy(glow(accent), 0.02, 0.025, d * 2.0 - 0.2);
        // Pagar kuning di atas dinding, terlihat saat atapnya dibuka.
        m.at(x, HIGH + 0.04, 0.0).boxy(RAIL, 0.16, 0.08, d * 2.0);
        // Pelat luar yang menonjol di bawah jendela.
        let (a, b) = (s * (w + 0.12), s * (w * 1.05 + 0.05));
        let armour = |z: f32| vec![[a, 0.0, z], [b, 0.0, z], [b, 0.5, z], [a, SILL - 0.05, z]];
        m.at(0.0, 0.0, 0.0).solid(HULL, &[armour(-d), armour(d)]); m.at(s * (w + 0.14), (LINTEL + HIGH) / 2.0 + 0.05, 0.0).boxy(HULL, 0.06, HIGH - LINTEL, d * 2.0);
    }

    /// Setengah hidung kapal: dinding rendah, lalu kaca kokpit yang rebah ke belakang.
    fn nose(&self, m: &mut Mesh, accent: u32, s: f32) {
        let flip = |p: &P| (p.0 * s, p.1); let (low, top) = (self.plan(false), self.plan(true));
        let low: Vec<P> = [(0.0, low[0].1)].iter().chain(&low[..3]).map(flip).collect(); let top: Vec<P> = [(0.0, top[0].1)].iter().chain(&top[..3]).map(flip).collect();
        let mix = |a: P, b: P, t: f32| (a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t);
        for i in 0..3 {
            let (a, b, c, e) = (low[i], low[i + 1], top[i], top[i + 1]); let t = s * 0.1;
            m.slab(HULL, a, b, 0.0, a, b, SILL, t).slab(glow(accent), a, b, SILL - 0.12, a, b, SILL - 0.07, t * 1.15);
            m.slab(GLASS, a, b, SILL, c, e, HIGH, t * 0.3);
            // Rangka kaca di tiap sudut dan di tengah bidang yang lebar.
            for u in if i == 2 { vec![0.0, 0.5, 0.975] } else { vec![0.0] } { let g = 0.07 / ((b.0 - a.0).hypot(b.1 - a.1)); m.slab(HULL, mix(a, b, u), mix(a, b, u + g), SILL, mix(c, e, u), mix(c, e, u + g), HIGH, t); }
            m.slab(HULL, c, e, HIGH - 0.12, c, e, HIGH, t).slab(RAIL, c, e, HIGH, c, e, HIGH + 0.07, t);
        }
    }

    fn roof(&self, m: &mut Mesh, accent: u32) {
        let (w, d) = self.half; let plan = self.plan(true);
        m.at(0.0, 0.0, 0.0).solid(HULL, &[ring(&plan, HIGH, 1.02, 1.0), ring(&plan, HIGH + 0.5, 0.88, 0.93), ring(&plan, HIGH + 1.0, 0.42, 0.74)]);
        m.at(0.0, HIGH + 1.02, 0.0).boxy(PLATE, w * 0.5, 0.1, d * 1.5).at(0.0, HIGH + 1.09, 0.0).boxy(glow(accent), 0.12, 0.03, d * 1.4);
        for s in [-1.0, 1.0] { m.at(s * w * 0.62, HIGH + 0.75, -d * 0.35).boxy(PLATE, 1.0, 0.5, d * 0.7).at(s * w * 0.62, HIGH + 0.78, 0.02).boxy(0x161B24, 0.84, 0.36, 0.06); }
    }

    fn furniture(&self, m: &mut Mesh, accent: u32) {
        let (w, d) = self.half; let (wood, dark) = (TOP, DARK);
        // Lemari rendah berisi buku dan piala di bawah layar bintang.
        for x in [-w * 0.65, w * 0.65] {
            m.at(x, 0.4, -d + 0.3).boxy(wood, 1.9, 0.76, 0.42).at(x, 0.8, -d + 0.3).boxy(dark, 1.98, 0.05, 0.48);
            for k in 0..3 { m.at(x - 0.62 + k as f32 * 0.62, 0.4, -d + 0.52).boxy(0xC3CCD9, 0.56, 0.62, 0.02).at(x - 0.62 + k as f32 * 0.62, 0.55, -d + 0.54).boxy(dark, 0.16, 0.03, 0.03); }
            for (k, c) in [0xE8583F, 0x2F7DD1, 0xF2B01E, 0x2BA876, 0x7B4DE0].into_iter().enumerate() { m.at(x - 0.8 + k as f32 * 0.09, 0.96 + (k % 2) as f32 * 0.02, -d + 0.3).boxy(c, 0.075, 0.27 + (k % 2) as f32 * 0.04, 0.2); }
            m.at(x + 0.1, 0.86, -d + 0.3).cylinder(dark, 0.09, 0.07).at(x + 0.1, 0.96, -d + 0.3).cylinder(0xF2B01E, 0.025, 0.14).at(x + 0.1, 1.08, -d + 0.3).cone(0xFFC83D, 0.05, 0.14, 0.11, 14)
                .at(x + 0.65, 0.9, -d + 0.3).cone(0xFFFFFF, 0.08, 0.15, 0.11, 14).at(x + 0.65, 1.06, -d + 0.3).sphere(0x4DB560, 0.15);
        }
        for i in 0..self.desks.len() { self.desk_set(m, i, accent) }
        // Rak server dengan lampu indikator.
        let (rx, rz) = (w - 0.5, -d + 0.5);
        m.at(rx, 1.0, rz).boxy(0x232833, 0.75, 2.0, 0.7);
        for k in 0..8 { m.at(rx, 0.25 + k as f32 * 0.22, rz + 0.36).boxy(0x3A4152, 0.64, 0.16, 0.02); for (j, c) in [0x34E07B, 0x4AA8FF, 0xFFB02E].into_iter().enumerate() { if (k + j) % 3 != 2 { m.at(rx - 0.24 + j as f32 * 0.07, 0.25 + k as f32 * 0.22, rz + 0.375).boxy(glow(c), 0.035, 0.035, 0.01); } } }
        // Pojok syuting: kamera di tripod dan lampu lembut.
        let (cx, cz) = (-w + 3.1, d - 0.55);
        for a in [0.0f32, 2.1, 4.2] { m.at(cx + a.cos() * 0.14, 0.45, cz + a.sin() * 0.14).cylinder(0x2B3140, 0.02, 0.9); }
        m.at(cx, 1.0, cz).boxy(0x20242E, 0.2, 0.18, 0.3).at(cx + 0.14, 1.0, cz).tilt(90.0).cylinder(0x5B6470, 0.07, 0.12).at(cx, 1.13, cz + 0.05).boxy(accent, 0.05, 0.06, 0.16);
        m.at(cx + 0.8, 0.7, cz + 0.1).cylinder(0x2B3140, 0.025, 1.4).at(cx + 0.8, 1.5, cz + 0.1).boxy(0x2B3140, 0.12, 0.5, 0.6).at(cx + 0.87, 1.5, cz + 0.1).boxy(glow(0xFFF3D6), 0.03, 0.44, 0.54);
        // Lampu lantai dan bantal di sofa.
        m.at(-w + 0.35, 0.02, d - 3.0).cylinder(0x2B3140, 0.16, 0.04).at(-w + 0.35, 0.75, d - 3.0).cylinder(0x2B3140, 0.02, 1.5).at(-w + 0.35, 1.5, d - 3.0).cone(glow(0xFFE2A8), 0.2, 0.26, 0.12, 16);
        for (s, c) in [(-0.5, accent), (0.45, 0xFFD84A)] { m.at(-w + 0.42, 0.52, d - 1.7 + s).tilt(-18.0).boxy(c, 0.12, 0.34, 0.36); }
        // Ruang santai: panggung bundar berlampu, sofa, pojok kopi, tanaman.
        let z = d - 1.45;
        m.at(0.0, 0.012, z).cone(PLATE, 1.75, 0.02, 1.75, 40).at(0.0, 0.02, z).stretch(1.0, 0.3, 1.0).ring(glow(accent), 1.6, 0.035).at(0.0, 0.022, z).cone(0xC6CFDB, 1.45, 0.02, 1.45, 40);
        m.at(-w + 0.5, 0.22, d - 1.7).boxy(0x3BA7A0, 0.85, 0.3, 1.9).at(-w + 0.17, 0.52, d - 1.7).boxy(0x33938D, 0.22, 0.6, 1.9);
        for s in [-1.0, 1.0] { m.at(-w + 0.5, 0.36, d - 1.7 + s * 0.98).boxy(0x33938D, 0.85, 0.5, 0.18); }
        m.at(w - 0.45, 0.45, d - 1.65).boxy(0xFFFFFF, 0.6, 0.9, 1.9).at(w - 0.45, 0.92, d - 1.65).boxy(dark, 0.68, 0.06, 2.0)
            .at(w - 0.4, 1.17, d - 2.1).boxy(0xC0392B, 0.36, 0.44, 0.36).at(w - 0.6, 1.08, d - 2.1).boxy(0x2B3140, 0.1, 0.22, 0.24).at(w - 0.6, 0.99, d - 2.1).cylinder(0xFFFFFF, 0.04, 0.08)
            .at(w - 0.42, 1.0, d - 1.3).cylinder(0x8FD3F4, 0.09, 0.1).at(w - 0.42, 1.0, d - 1.0).cylinder(0xFFD84A, 0.07, 0.12);
        for (x, z) in [(-w + 0.45, -d + 0.45), (w - 0.4, d - 0.3), (-w + 0.4, d - 0.35)] {
            m.at(x, 0.2, z).cone(0xFFFFFF, 0.17, 0.4, 0.23, 14).at(x, 0.62, z).cylinder(0x6B8E4E, 0.03, 0.5);
            for (dx, h, dz) in [(0.0, 1.0, 0.0), (0.17, 0.82, 0.05), (-0.16, 0.86, -0.05), (0.03, 0.78, 0.17)] { m.at(x + dx, h, z + dz).sphere(0x4DB560, 0.19); }
        }
    }

    /// Meja, monitor, kursi, dan rak tanaman milik karyawan ke-[i].
    fn desk_set(&self, m: &mut Mesh, i: usize, accent: u32) {
        desk(m, self.desks[i], dir(i), i, accent);
        if dir(i) > 0.0 { return }
        let (x, mid) = (self.desks[i].0, self.desks[i].1 - GAP_Z / 2.0);
        m.at(x, 0.3, mid).boxy(0xFFFFFF, 1.5, 0.6, 0.26).at(x, 0.61, mid).boxy(DARK, 1.56, 0.04, 0.3);
        for k in 0..3 { m.at(x - 0.5 + k as f32 * 0.5, 0.69, mid).cone(if k == 1 { accent } else { RIB }, 0.07, 0.12, 0.09, 12).at(x - 0.5 + k as f32 * 0.5, 0.83, mid).sphere(if k == 1 { 0x6CC777 } else { 0x4DB560 }, 0.11); }
    }
}

/// Satu meja kerja untuk orang yang duduk di [at]; [s] bernilai 1 bila ia menghadap +Z.
fn desk(m: &mut Mesh, at: P, s: f32, i: usize, accent: u32) {
    let x = at.0; let z = at.1 + 0.62 * s;
    // Meja baris ganjil diputar setengah lingkaran.
    let px = |a: f32| x + a * s; let pz = |a: f32| z + a * s;
    m.at(x, 0.62, z).boxy(TOP, 1.6, 0.07, 0.72).at(x, 0.36, pz(0.3)).boxy(RIB, 1.5, 0.45, 0.04).at(x, 0.57, pz(0.33)).boxy(glow(accent), 1.5, 0.025, 0.02);
    for (a, b) in [(-0.73, -0.3), (0.73, -0.3), (-0.73, 0.3), (0.73, 0.3)] { m.at(x + a, 0.3, z + b).boxy(DARK, 0.07, 0.6, 0.07); }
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
    let z = pz(-0.72);
    m.at(x, 0.3, z).boxy(0x3A4152, 0.5, 0.07, 0.42).at(x, 0.62, z - 0.24 * s).boxy(accent, 0.48, 0.5, 0.06).at(x, 0.15, z).cylinder(0x5B6470, 0.04, 0.26).at(x, 0.03, z).cylinder(0x2B3140, 0.24, 0.05);
}

/// Layar bioskop dengan rangka, pengeras suara, dan tiang putarnya; pusat layarnya di titik nol dan menghadap +Z.
fn cinema(m: &mut Mesh, accent: u32) {
    let (w, h, _) = CINEMA;
    m.at(0.0, 0.0, -0.1).boxy(0x14171E, w + 0.3, h + 0.3, 0.16).at(0.0, 0.0, -0.21).boxy(PLATE, w * 0.8, h * 0.7, 0.08);
    for s in [-1.0, 1.0] {
        m.at(0.0, s * (h / 2.0 + 0.11), -0.01).boxy(glow(accent), w + 0.3, 0.035, 0.03).at(s * (w / 2.0 + 0.11), 0.0, -0.01).boxy(glow(accent), 0.035, h + 0.26, 0.03);
        m.at(s * (w / 2.0 + 0.36), 0.0, -0.1).boxy(DARK, 0.4, h * 0.82, 0.22);
        for k in [-1.0, 0.0, 1.0] { m.at(s * (w / 2.0 + 0.36), k * h * 0.25, 0.02).tilt(0.0).boxy(0x20242E, 0.3, 0.3, 0.02).at(s * (w / 2.0 + 0.36), k * h * 0.25, 0.035).boxy(RIB, 0.12, 0.12, 0.02); }
    }
    m.at(0.0, -h / 2.0 - 0.3, -0.16).cylinder(RIB, 0.16, 0.6).at(0.0, -h / 2.0 - 0.2, -0.16).cylinder(DARK, 0.26, 0.1);
}

/// Tempat mengukur karakter: lantai kantor dengan meja kerja, atau panggung videonya. Tiang ukurnya bergaris tiap 20 cm.
pub fn fitting(office: bool, accent: u32) -> Vec<u8> {
    let mut mesh = Mesh::new(); let m = &mut mesh;
    if office {
        m.at(0.0, -0.06, 0.0).cone(0xA9B4C4, 3.4, 0.12, 3.4, 56).at(0.0, 0.0, 0.0).stretch(1.0, 0.2, 1.0).ring(glow(accent), 3.3, 0.04);
        desk(m, (0.0, -1.75), 1.0, 1, accent);
        m.at(-1.95, 1.0, -0.4).boxy(0xF4F6FA, 0.16, 2.0, 0.06);
        for k in 1..=10 { let big = k % 5 == 0; m.at(-1.95 + if big { 0.0 } else { 0.03 }, k as f32 * 0.2, -0.36).boxy(if big { 0xE8423F } else { 0x333C4A }, if big { 0.16 } else { 0.1 }, 0.018, 0.02); }
    } else {
        m.at(0.0, -0.1, 0.0).cone(0xF2F4F8, 1.7, 0.24, 1.7, 40).at(0.0, -0.03, 0.0).cone(accent, 1.85, 0.06, 1.85, 40);
    }
    mesh.glb()
}

#[cfg(test)]
mod tests {
    use super::*;
    /// Ruang jalan simulasi tetap di dalam lambung, dan setiap bagian kapal berisi untuk ruangan kecil maupun penuh.
    #[test]
    fn ruangannya_muat_di_dalam_kapal() {
        for n in [1, 4, 10, 16] {
            let o = Office::new(n, 1); let (w, d) = o.half; let plan = o.plan(false);
            for (x, z) in [(w, d), (-w, d), (w, -d), (-w, -d)] { assert!(inside(&plan, x * 0.999, z * 0.999), "{n} orang, sudut {x} {z}") }
            assert!(inside(&plan, 0.0, d + 3.0) && !inside(&plan, w, d + 3.0), "hidungnya meruncing");
            for part in 0..=13 { assert!(crate::mesh::sound(&o.part(part, 0xEC4647)), "bagian {part}") }
        }
    }
    fn inside(p: &[P], x: f32, z: f32) -> bool { (0..p.len()).filter(|i| { let (a, b) = (p[*i], p[(i + 1) % p.len()]); (a.1 > z) != (b.1 > z) && x < (b.0 - a.0) * (z - a.1) / (b.1 - a.1) + a.0 }).count() % 2 == 1 }
}
