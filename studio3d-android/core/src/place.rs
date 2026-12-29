//! Tempat kejadian adegan: ruang dan alam seukuran sungguhan. Benda yang dijelaskan berdiri di titik nol setinggi sekitar 1,6 satuan,
//! kamera berada di sisi z positif, jadi bagian tengah depan selalu dibiarkan kosong.
use crate::mesh::{glass, glow, linear, matte, shape, Mesh};
use crate::model::{Prop, Setting3D};
use std::f32::consts::PI;

/// Acak yang selalu sama untuk benih yang sama, supaya render ulang memberi gambar yang sama.
struct Dice(u32);
impl Dice {
    fn roll(&mut self) -> f32 { self.0 ^= self.0 << 13; self.0 ^= self.0 >> 17; self.0 ^= self.0 << 5; (self.0 % 10_000) as f32 / 10_000.0 }
    fn from(&mut self, a: f32, b: f32) -> f32 { a + (b - a) * self.roll() }
    fn pick<T: Copy>(&mut self, all: &[T]) -> T { all[((self.roll() * all.len() as f32) as usize).min(all.len() - 1)] }
    /// Titik di sekeliling panggung yang tidak menghalangi benda utama maupun kamera.
    fn spot(&mut self, near: f32, far: f32) -> (f32, f32) {
        loop {
            let (a, r) = (self.from(0.0, 2.0 * PI), self.from(near, far)); let (x, z) = (r * a.cos(), r * a.sin());
            if (z < -2.6 || x.abs() > 4.2) && !(z > 1.0 && x.abs() < z + 4.0) { return (x, z) }
        }
    }
}

pub fn place(at: Setting3D, accent: u32, seed: u32) -> Vec<u8> {
    let mut mesh = Mesh::new(); let m = &mut mesh; let d = &mut Dice(seed.wrapping_mul(2_654_435_761) | 1);
    // Adegan genap dan ganjil memakai susunan yang bertukar sisi.
    let side = if seed % 2 == 0 { 1.0 } else { -1.0 };
    match at {
        Setting3D::STUDIO => studio(m, accent, side),
        Setting3D::TAMAN => { ground(m, 0x7CCB5B, &[0x8AD866, 0x6DBD50], d); hills(m, &[0x6BBF55, 0x5BAE4C, 0x8FCF72], d); trees(m, 34, &[0x4DB560, 0x3E9B4F, 0x67C46B, 0x8CCB4E], d); meadow(m, d); fence(m); clouds(m, d); }
        Setting3D::HUTAN => { ground(m, 0x4F8A45, &[0x5E9A4E, 0x437A3C, 0x6B5A3A], d); hills(m, &[0x3D7A45, 0x35693E], d); forest(m, d); meadow(m, d); }
        Setting3D::KOTA => { city(m, d, side, &[0x5B7DB1, 0xC98F5A, 0xD7C4A8, 0x7E8FA6, 0xB5674E, 0x8AA0A8], 0xBFE6FF); clouds(m, d); }
        Setting3D::MALAM => { city(m, d, side, &[0x2F3A63, 0x3C3560, 0x2A4460, 0x453A5C], glow(0xFFD98A)); stars(m, 90, d); m.at(side * 9.0, 15.0, -34.0).ball(glow(0xFFF6D8), 2.2, 14); }
        Setting3D::PASIR => beach(m, d, side),
        Setting3D::SALJU => { ground(m, 0xF2F8FD, &[0xE3EEF8, 0xFFFFFF], d); hills(m, &[0xE4EEF7, 0xD3E2F0, 0xF6FAFE], d); winter(m, d, side); clouds(m, d); }
        Setting3D::LUAR_ANGKASA => space(m, d, side),
        Setting3D::PANGGUNG => show(m, accent),
        Setting3D::RUANG_TAMU => { room(m, &Room { wall: 0xF6E6C8, low: Some((0xE9D3AC, false)), trim: 0xA8713F, floor: &[0xB98555, 0xAE7A4B, 0xC2905F], planks: true }, side); living(m, side) }
        Setting3D::DAPUR => { room(m, &Room { wall: 0xFFF2DC, low: Some((0xF4F7F6, true)), trim: 0xC98F5A, floor: &[0xE8DCC8, 0xD9C9AE], planks: false }, side); kitchen(m, side) }
        Setting3D::KAMAR_MANDI => { room(m, &Room { wall: 0xF7E9CC, low: Some((0x86BFA0, true)), trim: 0xA8713F, floor: &[0xA97747, 0x9C6B3E, 0xB58352], planks: true }, side); bath(m, side) }
        Setting3D::LABORATORIUM => { room(m, &Room { wall: 0xCFE0EA, low: Some((0x8FC1D4, true)), trim: 0x5E7F94, floor: &[0xB4C8D4, 0x9FB6C5], planks: false }, side); lab(m, side) }
        Setting3D::BENGKEL => { room(m, &Room { wall: 0xC9B79C, low: Some((0x9C7B58, false)), trim: 0x6B4A2E, floor: &[0x8D9299, 0x7F848B, 0x989DA4], planks: false }, side); garage(m, side) }
        Setting3D::BAWAH_LAUT => sea(m, d),
        Setting3D::BAWAH_TANAH => soil(m, d),
        Setting3D::DALAM_TUBUH => body(m, d),
        Setting3D::MENARA_NEON => tower(m, accent, seed, d),
    }
    mesh.glb()
}

fn at(m: &mut Mesh, p: Prop, x: f32, y: f32, z: f32, size: f32, turn: f32) { m.put(&shape(p), x, y, z, size, turn); }

struct Room<'a> { wall: u32, low: Option<(u32, bool)>, trim: u32, floor: &'a [u32], planks: bool }
const W: f32 = 8.0;
const BACK: f32 = -6.5;
const FRONT: f32 = 10.0;
const HIGH: f32 = 9.0;

/// Ruangan lebar dengan dinding belakang dan samping, pelapis dinding bawah, jendela, dan lantai yang tersusun satu per satu.
fn room(m: &mut Mesh, r: &Room, side: f32) {
    // Nat dan sela papan: warnanya setingkat lebih gelap dari lantainya dan hampir rata, jadi tidak menjadi parit hitam.
    m.at(0.0, -0.112, 1.7).boxy(matte(mix(0x2A2018, r.floor[0], 0.68)), W * 2.0, 0.2, FRONT - BACK);
    if r.planks {
        let wide = 0.62; let n = (W * 2.0 / wide) as i32;
        for i in 0..=n {
            let x = -W + (i as f32 + 0.5) * wide; let cut = BACK + 3.0 + (i * 7 % 11) as f32 * 1.1;
            for (k, (a, b)) in [(BACK, cut), (cut, FRONT)].into_iter().enumerate() { m.at(x, -0.05, (a + b) / 2.0).boxy(r.floor[(i as usize * 2 + k) % r.floor.len()], wide - 0.025, 0.1, b - a - 0.025); }
        }
    } else {
        let s = 1.1; for i in 0..15 { for k in 0..15 { m.at(-W + (i as f32 + 0.5) * s, -0.05, BACK + (k as f32 + 0.5) * s).boxy(r.floor[(i + k) % r.floor.len()], s - 0.03, 0.1, s - 0.03); } }
    }
    let wall = matte(r.wall); let deep = FRONT - BACK; let mid = (FRONT + BACK) / 2.0;
    m.at(0.0, HIGH / 2.0, BACK - 0.1).boxy(wall, W * 2.0, HIGH, 0.2);
    for s in [-1.0, 1.0] { m.at(s * (W + 0.1), HIGH / 2.0, mid).boxy(wall, 0.2, HIGH, deep); }
    if let Some((c, tiles)) = r.low {
        let top = 2.7; let step = if tiles { 0.54 } else { 0.9 }; let rows = if tiles { 5 } else { 1 }; let h = top / rows as f32; let gap = if tiles { 0.03 } else { 0.05 };
        let paler = |c: u32, k: i32| if k % 3 == 0 { let up = |s: u32| (((c >> s) & 0xFF) + 9).min(255) << s; up(16) | up(8) | up(0) } else { c };
        m.at(0.0, top / 2.0, BACK + 0.02).boxy(matte(0xF4EFE2), W * 2.0, top, 0.04);
        for i in 0..(W * 2.0 / step) as i32 { for k in 0..rows { m.at(-W + (i as f32 + 0.5) * step, (k as f32 + 0.5) * h, BACK + 0.05).boxy(paler(c, i * 5 + k * 3), step - gap, h - gap, 0.06); } }
        for s in [-1.0, 1.0] {
            m.at(s * (W - 0.02), top / 2.0, mid).boxy(matte(0xF4EFE2), 0.04, top, deep);
            for i in 0..(deep / step) as i32 { for k in 0..rows { m.at(s * (W - 0.05), (k as f32 + 0.5) * h, BACK + (i as f32 + 0.5) * step).boxy(paler(c, i * 5 + k * 3), 0.06, h - gap, step - gap); } }
            m.at(s * (W - 0.1), top + 0.08, mid).boxy(r.trim, 0.2, 0.16, deep);
        }
        m.at(0.0, top + 0.08, BACK + 0.1).boxy(r.trim, W * 2.0, 0.16, 0.2);
    }
    m.at(0.0, 0.14, BACK + 0.12).boxy(0xFBF7EE, W * 2.0, 0.28, 0.12);
    for s in [-1.0, 1.0] { m.at(s * (W - 0.12), 0.14, mid).boxy(0xFBF7EE, 0.12, 0.28, deep); }
    window(m, -side * 1.7, 4.9, BACK + 0.1);
    // Lampu gantung di atas ruangan.
    m.at(side * 1.2, 7.6, -2.6).cylinder(0x4A3A2C, 0.03, 2.8).at(side * 1.2, 6.1, -2.6).cone(0xD9A441, 0.62, 0.5, 0.16, 28).at(side * 1.2, 5.84, -2.6).ball(glow(0xFFF0C0), 0.24, 10);
}

fn window(m: &mut Mesh, x: f32, y: f32, z: f32) {
    m.at(x, y, z).boxy(glow(0xBFE4FF), 2.3, 2.7, 0.06).at(x + 0.5, y - 0.95, z + 0.03).stretch(1.6, 0.6, 0.04).ball(glow(0x9BD27A), 0.8, 8).at(x - 0.5, y + 0.6, z + 0.03).stretch(1.5, 0.6, 0.06).ball(glow(0xFFFFFF), 0.36, 8);
    for (dx, w) in [(-1.2, 0.18), (0.0, 0.08), (1.2, 0.18)] { m.at(x + dx, y, z + 0.08).boxy(0xFFFFFF, w, 2.9, 0.16); }
    for (dy, h) in [(-1.4, 0.18), (0.1, 0.08), (1.4, 0.18)] { m.at(x, y + dy, z + 0.08).boxy(0xFFFFFF, 2.6, h, 0.16); }
    m.at(x, y - 1.53, z + 0.18).boxy(0xF3EEE2, 2.9, 0.12, 0.42);
}
fn plant(m: &mut Mesh, x: f32, z: f32, size: f32) {
    m.at(x, 0.32 * size, z).cone(0xC8693C, 0.26 * size, 0.62 * size, 0.38 * size, 24).at(x, 0.62 * size, z).cone(0xD97A4A, 0.42 * size, 0.12 * size, 0.42 * size, 24).at(x, 0.66 * size, z).cylinder(matte(0x4A3222), 0.35 * size, 0.06 * size);
    for k in 0..13 {
        let a = k as f32 * 2.4; let lean = 0.25 + (k % 4) as f32 * 0.22; let c = [0x3FA34D, 0x2F8A41, 0x58B85A][k % 3];
        // Helai panjang yang melengkung keluar.
        for j in 0..6 { let u = j as f32 / 5.0; let r = lean * u * u * 1.5; let y = 0.66 + 1.25 * u - 0.5 * lean * u * u; m.at(x + a.cos() * r * size, y * size, z + a.sin() * r * size).turn(-a.to_degrees()).stretch(0.55, 1.5, 1.0).ball(c, 0.12 * size * (1.0 - u * 0.75), 6); }
    }
}
fn picture(m: &mut Mesh, x: f32, y: f32, w: f32, h: f32, sky: u32, land: u32) {
    let z = BACK + 0.12; m.at(x, y, z).boxy(0x8A5A3B, w + 0.2, h + 0.2, 0.1).at(x, y, z + 0.05).boxy(0xFFFDF6, w, h, 0.04).at(x, y, z + 0.07).boxy(sky, w * 0.82, h * 0.8, 0.03)
        .at(x, y - h * 0.25, z + 0.09).boxy(land, w * 0.82, h * 0.3, 0.02).at(x + w * 0.2, y + h * 0.16, z + 0.09).disc(0xFFE08A, h * 0.1, 0.02, 20);
}
fn shelf(m: &mut Mesh, x: f32, y: f32, z: f32, w: f32, n: usize) {
    m.at(x, y, z).boxy(0x9C6B3E, w, 0.1, 0.5);
    for i in 0..n { let h = 0.42 + (i * 5 % 4) as f32 * 0.07; m.at(x - w * 0.44 + i as f32 * w * 0.88 / n as f32, y + 0.05 + h / 2.0, z).tilt(if i % 6 == 5 { 9.0 } else { 0.0 }).boxy([0xD9503F, 0x2F7DD1, 0x2BA876, 0xF2B01E, 0x7B4DE0, 0xF5EFDF][i % 6], w * 0.7 / n as f32, h, 0.34); }
}
fn table(m: &mut Mesh, x: f32, z: f32, w: f32, h: f32, deep: f32, top: u32, leg: u32) {
    m.at(x, h - 0.05, z).boxy(top, w, 0.1, deep);
    for a in [-1.0, 1.0] { for b in [-1.0, 1.0] { m.at(x + a * (w / 2.0 - 0.1), (h - 0.1) / 2.0, z + b * (deep / 2.0 - 0.1)).boxy(leg, 0.12, h - 0.1, 0.12); } }
}

fn living(m: &mut Mesh, s: f32) {
    m.at(0.0, 0.012, 0.0).cone(0xD96C55, 2.5, 0.02, 2.5, 48).at(0.0, 0.018, 0.0).cone(0xF7E3C4, 2.1, 0.03, 2.1, 48).at(0.0, 0.024, 0.0).cone(0x4F8FBF, 1.8, 0.034, 1.8, 48);
    let (x, c) = (s * 2.5, 0x3E7CA8);
    m.at(x, 0.5, -4.9).boxy(c, 4.2, 0.6, 1.5).at(x, 1.15, -5.5).boxy(c, 4.2, 1.3, 0.45); for k in [-1.0, 1.0] { m.at(x + k * 2.1, 0.75, -4.9).boxy(0x356C93, 0.45, 1.0, 1.55).at(x + k * 0.95, 0.88, -4.85).stretch(1.0, 0.24, 0.75).ball(0x4F92C2, 0.95, 12).at(x + k * 1.45, 1.25, -5.0).tilt(k * 12.0).stretch(1.0, 1.0, 0.4).ball(if k > 0.0 { 0xF2B01E } else { 0xF0806A }, 0.42, 10); }
    plant(m, -s * 0.3, -5.6, 1.25); plant(m, -s * 5.4, -5.2, 1.6); plant(m, s * 6.7, -5.4, 1.1);
    picture(m, s * 1.6, 4.6, 1.7, 1.3, 0x9AD4F2, 0x6BBF55); picture(m, s * 3.6, 4.8, 1.0, 1.4, 0xF7C9A9, 0xB5674E); shelf(m, -s * 6.4, 3.6, BACK + 0.35, 2.2, 13);
    table(m, -s * 2.5, -5.3, 2.4, 0.9, 0.9, 0x9C6B3E, 0x7A4B2A); at(m, Prop::TELEVISI, -s * 2.5, 0.9, -5.3, 1.4, 0.0);
    m.at(s * 6.6, 1.5, -2.6).cylinder(0x4A3A2C, 0.05, 3.0).at(s * 6.6, 0.05, -2.6).cylinder(0x4A3A2C, 0.45, 0.1).at(s * 6.6, 3.2, -2.6).cone(glow(0xFFE7B8), 0.62, 0.7, 0.36, 28);
}
fn kitchen(m: &mut Mesh, s: f32) {
    for i in 0..9 {
        let x = -7.1 + i as f32 * 1.6; let c = 0x5FA8A0;
        m.at(x, 0.75, -5.8).boxy(c, 1.56, 1.4, 1.2).at(x, 0.8, -5.18).boxy(0x74BDB4, 1.34, 1.15, 0.06).at(x + 0.45, 0.95, -5.12).cylinder(0xE9EDF5, 0.035, 0.34);
        if (i as f32 - 4.0) * s < 2.5 && (i as f32 - 4.0) * s > 0.5 { m.at(x, 5.3, -6.0).boxy(c, 1.56, 1.5, 0.9).at(x, 5.3, -5.52).boxy(0x74BDB4, 1.34, 1.28, 0.06).at(x + 0.45, 4.9, -5.46).cylinder(0xE9EDF5, 0.035, 0.34); }
    }
    m.at(0.0, 1.5, -5.75).boxy(0xF7F1E6, 15.8, 0.12, 1.4);
    let f = s * 3.9; m.at(f, 2.1, -5.4).boxy(0xF0F3F6, 1.9, 4.2, 1.7).at(f, 2.75, -4.52).boxy(0xFFFFFF, 1.78, 2.7, 0.08).at(f, 0.72, -4.52).boxy(0xFFFFFF, 1.78, 1.2, 0.08).at(f - 0.65, 2.5, -4.42).cylinder(0x9AA3AF, 0.05, 1.1);
    let o = s * 1.7; m.at(o, 0.76, -5.1).boxy(0x2B3140, 1.5, 1.2, 0.1).at(o, 0.7, -5.03).boxy(glow(0xFF9A3E), 1.0, 0.55, 0.04).at(o, 1.58, -5.75).boxy(0x20242E, 1.5, 0.06, 1.1).at(o, 1.95, -5.7).cylinder(0xD9503F, 0.42, 0.6).at(o, 2.28, -5.7).cone(0xE9EDF5, 0.44, 0.1, 0.1, 24).at(o, 2.38, -5.7).ball(0x2B3140, 0.07, 8);
    at(m, Prop::TEKO, -s * 1.3, 1.56, -5.6, 0.9, 20.0); at(m, Prop::APEL, -s * 4.6, 1.56, -5.4, 0.42, 0.0); at(m, Prop::APEL, -s * 5.0, 1.56, -5.6, 0.42, 60.0); at(m, Prop::BOTOL, -s * 5.9, 1.56, -5.7, 0.8, 0.0); at(m, Prop::KOPI, s * 0.4, 1.56, -5.4, 0.55, 0.0);
    shelf(m, -s * 6.5, 4.3, BACK + 0.35, 2.2, 9); plant(m, -s * 7.0, -3.4, 1.2);
}
fn bath(m: &mut Mesh, s: f32) {
    let x = s * 2.5; m.at(x, 0.75, -5.2).stretch(1.0, 1.0, 0.5).lathe(0xFDFDFB, &[(0.0, -0.55), (1.6, -0.55), (1.95, 0.55), (2.1, 0.62), (1.85, 0.62), (1.7, 0.2), (0.0, 0.18)], 40).at(x, 1.12, -5.2).stretch(1.0, 1.0, 0.5).cone(0x8FD3F4, 1.78, 0.04, 1.8, 40);
    for i in 0..16 { let a = i as f32 * 2.4; m.at(x + a.cos() * (0.3 + 0.08 * i as f32), 1.2, -5.2 + a.sin() * (0.15 + 0.04 * i as f32)).ball(0xFFFFFF, 0.14 + (i % 3) as f32 * 0.05, 7); }
    m.at(x + s * 1.7, 1.75, -5.9).cylinder(0xC9D2DC, 0.06, 1.1).at(x + s * 1.45, 2.28, -5.9).tilt(90.0).cylinder(0xC9D2DC, 0.06, 0.6);
    m.at(s * 1.5, 3.9, BACK + 0.25).tilt(90.0).cylinder(0xD9A441, 0.04, 1.6).at(s * 1.5, 3.25, BACK + 0.32).boxy(0xF8F1E2, 1.1, 1.3, 0.14).at(s * 1.5, 2.8, BACK + 0.4).boxy(0xE0866A, 1.1, 0.14, 0.03);
    m.at(-s * 3.6, 1.35, -5.9).boxy(0xFDFDFB, 1.8, 0.35, 1.0).at(-s * 3.6, 0.6, -5.9).cylinder(0xF2F2EE, 0.22, 1.2).at(-s * 3.6, 1.75, -6.2).cylinder(0xC9D2DC, 0.05, 0.5).at(-s * 3.6, 4.2, BACK + 0.12).stretch(0.8, 1.0, 1.0).disc(0xA8713F, 1.05, 0.08, 40).disc(0xE2F2FA, 0.92, 0.12, 40);
    plant(m, -s * 1.6, -5.5, 1.5); plant(m, s * 7.2, -3.0, 1.1); m.at(0.0, 0.02, 0.4).stretch(1.5, 1.0, 1.0).cone(0xF3E3C6, 1.5, 0.04, 1.5, 48);
}
fn lab(m: &mut Mesh, s: f32) {
    for (x, w) in [(-s * 4.4, 5.6), (s * 3.4, 7.0)] { m.at(x, 0.8, -5.6).boxy(0xF5F8FA, w, 1.5, 1.4).at(x, 1.6, -5.6).boxy(0x3C5566, w + 0.2, 0.1, 1.6); for k in 0..4 { m.at(x - w / 2.0 + (k as f32 + 0.5) * w / 4.0, 0.8, -4.87).boxy(0xBFD3DF, w / 4.0 - 0.12, 1.2, 0.06); } }
    for (k, c) in [0x4FD08A, 0xE8583F, 0x3FA9F5, 0xF2B01E, 0xB36BF2].into_iter().enumerate() {
        let x = s * (0.6 + k as f32 * 0.85); m.at(x, 2.0, -5.4).lathe(c, &[(0.0, -0.32), (0.34, -0.32), (0.2, 0.1), (0.0, 0.1)], 24).at(x, 2.03, -5.4).lathe(glass(0xE6F6FF), &[(0.37, -0.36), (0.12, 0.3), (0.12, 0.62), (0.16, 0.66)], 24);
        m.at(-s * (2.0 + k as f32 * 0.3), 2.02, -5.3).cylinder(glass(0xE6F6FF), 0.09, 0.75).at(-s * (2.0 + k as f32 * 0.3), 1.85, -5.3).cylinder(c, 0.075, 0.4);
    }
    m.at(-s * 2.6, 1.98, -5.3).boxy(0xC98F5A, 1.7, 0.08, 0.36);
    at(m, Prop::KOMPUTER, -s * 4.4, 1.65, -5.6, 1.5, s * 18.0); at(m, Prop::TELESKOP, s * 7.0, 0.0, -3.4, 2.0, -s * 40.0);
    m.at(s * 2.0, 4.8, BACK + 0.12).boxy(0x2B3B47, 4.0, 2.2, 0.12).at(s * 2.0, 4.8, BACK + 0.2).boxy(glow(0x163A4E), 3.8, 2.0, 0.04);
    for k in 0..24 { let u = k as f32 / 23.0; m.at(s * 2.0 - 1.7 + u * 3.4, 4.8 + 0.55 * (u * 13.0).sin() * (1.0 - u * 0.4), BACK + 0.25).ball(glow(0x4FF0C0), 0.05, 6); }
    m.at(-s * 6.2, 4.6, BACK + 0.4).boxy(0xF5F8FA, 2.0, 2.0, 0.7).at(-s * 6.2, 4.6, BACK + 0.77).boxy(0xBFE4FF, 1.8, 1.8, 0.04); at(m, Prop::DNA, s * 5.4, 4.6, BACK + 0.6, 1.8, 0.0);
}
fn garage(m: &mut Mesh, s: f32) {
    m.at(s * 2.0, 4.4, BACK + 0.1).boxy(0xB58352, 4.2, 2.5, 0.12);
    for i in 0..9 { for k in 0..5 { m.at(s * 2.0 - 1.8 + i as f32 * 0.445, 3.4 + k as f32 * 0.5, BACK + 0.17).disc(matte(0x6B4A2E), 0.03, 0.02, 8); } }
    for k in 0..6 { let x = s * 2.0 - 1.75 + k as f32 * 0.7; let z = BACK + 0.3; if k % 2 == 0 { m.at(x, 4.2, z).cylinder(0xC0392B, 0.09, 0.9).at(x, 4.95, z).cylinder(0xB9C0CB, 0.045, 0.7); } else { m.at(x, 4.4, z).cylinder(0x9C6B3E, 0.07, 1.3).at(x, 5.1, z).boxy(0x5B6470, 0.6, 0.26, 0.22); } }
    table(m, s * 2.0, -5.5, 6.2, 1.7, 1.5, 0xA8713F, 0x6B4A2E); m.at(s * 0.5, 2.0, -5.4).boxy(0xD9503F, 1.3, 0.6, 0.6).at(s * 0.5, 2.38, -5.4).boxy(0x2B3140, 0.7, 0.1, 0.12);
    for (x, y, r, c) in [(-4.2, 5.4, 0.95, 0x8C97A3), (-5.8, 4.6, 0.7, 0xD9A441), (-4.7, 3.75, 0.5, 0xB5674E)] { let x = -s * -x; let z = BACK + 0.2; m.at(x, y, z).disc(c, r, 0.16, 32); for k in 0..12 { let a = k as f32 * 30.0; let (q, w) = (a * PI / 180.0).sin_cos(); m.at(x - q * r, y + w * r, z).tilt(a).boxy(c, r * 0.26, r * 0.3, 0.16); } m.at(x, y, z).disc(0x3A4152, r * 0.3, 0.22, 20); }
    for (x, z, h) in [(-3.4, -5.4, 0.0), (-2.0, -5.6, 0.0), (-2.9, -5.5, 1.25)] { let x = -s * -x; m.at(x, h + 0.62, z).boxy(0xC2905F, 1.25, 1.2, 1.2); for e in [-1.0, 1.0] { m.at(x + e * 0.55, h + 0.62, z + 0.62).boxy(0x9C6B3E, 0.14, 1.24, 0.06).at(x, h + 0.62 + e * 0.54, z + 0.62).boxy(0x9C6B3E, 1.24, 0.14, 0.06); } }
    for k in 0..3 { m.at(-s * 7.0, 0.22 + k as f32 * 0.42, -2.6).ring(0x2B2F36, 0.55, 0.2); }
}

/// Aula putih yang dalam: lengkungan berlapis, undakan, dan panel cahaya.
/// Warna [b] sebanyak [k] bagian, sisanya [a].
fn mix(a: u32, b: u32, k: f32) -> u32 { [16, 8, 0].iter().fold(0, |o, s| { let f = |c: u32| ((c >> s) & 0xFF) as f32; o | (((f(a) + (f(b) - f(a)) * k) as u32) << s) }) }
fn studio(m: &mut Mesh, accent: u32, side: f32) {
    m.at(0.0, -0.1, -6.0).cone(mix(accent, 0xC4D2E4, 0.88), 44.0, 0.2, 44.0, 72);
    for (r, h, c) in [(3.6, 0.05, 0xCBD7E6), (3.75, 0.03, accent)] { m.at(0.0, h / 2.0, 0.0).cone(c, r, h, r, 96); }
    // Gapura makin jauh makin besar dan makin pekat, memberi rasa kedalaman.
    for k in 0..6 {
        let z = -5.0 - k as f32 * 4.2; let r = 2.75 + k as f32 * 0.5; let c = mix(accent, 0xE6EEF7, if k % 2 == 0 { 0.82 } else { 0.5 } - k as f32 * 0.05);
        m.at(0.0, 0.6, z).arch(c, r, r * 1.7, 0.5, 0.8); for s in [-1.0, 1.0] { m.at(s * r, 0.3, z).boxy(c, 0.5, 0.6, 0.8); }
        if k % 2 == 0 { m.at(0.0, 0.6, z + 0.38).arch(glow(0xFFF3DC), r - 0.27, r * 1.7 - 0.27, 0.06, 0.12); }
    }
    for (x, z, r, h, c) in [(2.7, -3.4, 0.9, 0.7, 0xFFFFFF), (3.9, -2.6, 0.7, 1.5, accent), (-2.8, -3.6, 1.0, 1.1, 0xFFFFFF), (-4.4, -2.8, 0.8, 0.5, accent), (-5.6, -6.0, 1.4, 1.8, 0xF4F8FC), (5.8, -7.0, 1.6, 2.6, 0xF4F8FC)] { m.at(x * side, h / 2.0, z).cone(c, r, h, r, 40); }
    m.at(2.7 * side, 1.25, -3.4).ball(0xFFC83D, 0.55, 14).at(-2.8 * side, 1.7, -3.6).ball(0xFF8FA3, 0.6, 14).at(-5.6 * side, 2.7, -6.0).ball(0x7FD0F0, 0.9, 14).at(3.9 * side, 1.65, -2.6).ring(0xFFFFFF, 0.42, 0.13);
    for s in [-1.0, 1.0] { for k in 0..5 { m.at(s * (7.5 + k as f32), 3.4, -3.0 - k as f32 * 5.0).boxy(glow(0xF3F9FF), 0.2, 5.0, 2.6); } }
}

fn ground(m: &mut Mesh, base: u32, tints: &[u32], d: &mut Dice) {
    m.at(0.0, -0.25, 0.0).cone(matte(base), 60.0, 0.5, 60.0, 64);
    for i in 0..46 { let (a, r) = (d.from(0.0, 2.0 * PI), d.from(2.0, 30.0)); let s = d.from(0.8, 3.2); m.at(r * a.cos(), 0.002 + (i % 5) as f32 * 0.002, r * a.sin()).stretch(d.from(1.0, 1.9), 1.0, 1.0).cone(matte(d.pick(tints)), s, 0.012, s, 22); }
}
fn hills(m: &mut Mesh, tints: &[u32], d: &mut Dice) { for i in 0..13 { let a = PI * (i as f32 + 0.5) / 13.0; let r = d.from(26.0, 40.0); let s = d.from(6.0, 10.0); m.at(r * a.cos(), -s * 0.12, -r * a.sin()).stretch(1.5, d.from(0.55, 0.95), 1.0).ball(matte(d.pick(tints)), s, 14); } }
fn clouds(m: &mut Mesh, d: &mut Dice) { for _ in 0..9 { let (x, y, z) = (d.from(-24.0, 24.0), d.from(8.0, 17.0), d.from(-42.0, -20.0)); let s = d.from(1.0, 2.0); for (dx, dy, r) in [(-1.2, 0.0, 0.8), (0.0, 0.3, 1.15), (1.2, 0.05, 0.85), (0.6, -0.2, 0.9), (-0.6, -0.2, 0.85)] { m.at(x + dx * s, y + dy * s, z).ball(glow(0xFFFFFF), r * s, 9); } } }
fn tree(m: &mut Mesh, x: f32, z: f32, s: f32, c: u32, d: &mut Dice) {
    m.at(x, 0.8 * s, z).cone(matte(0x8A5A3B), 0.2 * s, 1.7 * s, 0.12 * s, 10);
    for k in 0..6 { let a = k as f32 * 2.2 + x; let r = if k == 0 { 0.0 } else { 0.55 * s }; m.at(x + r * a.cos(), (2.0 + 0.45 * (k as f32 * 1.7).sin() + if k == 0 { 0.6 } else { 0.0 }) * s, z + r * a.sin()).ball(matte(c), d.from(0.55, 0.8) * s, 7); }
}
fn trees(m: &mut Mesh, n: usize, tints: &[u32], d: &mut Dice) { for i in 0..n { let (x, z) = if i < 8 { d.spot(5.5, 11.0) } else { d.spot(11.0, 30.0) }; let (s, c) = (d.from(1.1, 1.9), d.pick(tints)); tree(m, x, z, s, c, d); } }
fn meadow(m: &mut Mesh, d: &mut Dice) {
    for _ in 0..150 { let (a, r) = (d.from(0.0, 2.0 * PI), d.from(2.4, 14.0)); let (x, z) = (r * a.cos(), r * a.sin()); if z > 1.5 && x.abs() < 2.0 { continue } for k in 0..3 { let t = k as f32 * 22.0 - 22.0; m.at(x + t * 0.003, 0.1, z).tilt(-t).cone(matte(0x5BAE4C), 0.03, d.from(0.2, 0.34), 0.0, 5); } }
    for _ in 0..60 { let (x, z) = d.spot(3.0, 13.0); let c = d.pick(&[0xFF8FA3, 0xFFD84A, 0xFFFFFF, 0xB98CF2]); m.at(x, 0.16, z).cylinder(0x4DA050, 0.018, 0.32); for k in 0..5 { let a = k as f32 * 1.256; m.at(x + 0.07 * a.cos(), 0.35, z + 0.07 * a.sin()).ball(c, 0.055, 5); } m.at(x, 0.37, z).ball(0xF2A01E, 0.045, 5); }
    for _ in 0..16 { let (x, z) = d.spot(3.4, 12.0); let s = d.from(0.15, 0.5); m.at(x, s * 0.35, z).stretch(1.3, 0.8, 1.0).ball(matte(0x9AA3A8), s, 7); }
}
fn fence(m: &mut Mesh) { for i in 0..34 { let x = -17.0 + i as f32 * 1.03; m.at(x, 0.55, -9.0).boxy(0xFFFFFF, 0.2, 1.1, 0.08).at(x, 1.14, -9.0).prism(0xFFFFFF, &[(-0.1, 0.0), (0.1, 0.0), (0.0, 0.14)], 0.08); } for y in [0.35, 0.8] { m.at(0.0, y, -9.08).boxy(0xF1F1EC, 35.0, 0.12, 0.06); } }
fn forest(m: &mut Mesh, d: &mut Dice) {
    for i in 0..46 {
        let (x, z) = if i < 12 { d.spot(5.0, 10.0) } else { d.spot(10.0, 28.0) }; let s = d.from(1.0, 1.6); let c = d.pick(&[0x2F7D42, 0x3E9B4F, 0x4DAA55, 0x357F4A]);
        m.at(x, 2.4 * s, z).cone(matte(0x6B4A33), 0.3 * s, 5.0 * s, 0.14 * s, 12); for k in 0..4 { m.at(x, (2.6 + k as f32 * 1.15) * s, z).cone(matte(c), (1.7 - k as f32 * 0.35) * s, 1.7 * s, 0.05, 16); }
    }
    for _ in 0..14 { let (x, z) = d.spot(3.2, 8.0); let s = d.from(0.4, 0.9); m.at(x, 0.25 * s, z).cone(0xF7EFE0, 0.12 * s, 0.5 * s, 0.09 * s, 14).at(x, 0.5 * s, z).stretch(1.0, 0.65, 1.0).ball(0xE0402E, 0.36 * s, 10); for k in 0..5 { let a = k as f32 * 1.3; m.at(x + 0.22 * s * a.cos(), 0.64 * s, z + 0.22 * s * a.sin()).ball(0xFFFFFF, 0.05 * s, 5); } }
    m.at(-4.6, 0.35, -3.2).turn(24.0).tilt(90.0).cylinder(matte(0x7A5236), 0.36, 3.0);
}
fn building(m: &mut Mesh, x: f32, z: f32, w: f32, h: f32, deep: f32, wall: u32, pane: u32, turn: f32, d: &mut Dice) {
    let mut b = Mesh::new(); b.at(0.0, h / 2.0, 0.0).boxy(matte(wall), w, h, deep).at(0.0, h + 0.12, 0.0).boxy(0xE9E4DA, w + 0.3, 0.24, deep + 0.3).at(0.0, 1.55, deep / 2.0 + 0.05).boxy(0xE9E4DA, w + 0.1, 0.14, 0.2);
    let cols = (w / 1.05) as i32; let rows = ((h - 2.4) / 1.25) as i32;
    for i in 0..cols { let wx = (i as f32 - (cols - 1) as f32 / 2.0) * 1.05; for k in 0..rows { let lit = d.roll() > 0.3 || pane & 0xFF00_0000 == 0; let y = 2.4 + k as f32 * 1.25; b.at(wx, y, deep / 2.0 + 0.02).boxy(0xF7F3EA, 0.68, 0.92, 0.06).at(wx, y, deep / 2.0 + 0.04).boxy(if lit { pane } else { 0x26304A }, 0.54, 0.78, 0.06); } b.at(wx, 0.7, deep / 2.0 + 0.03).boxy(if lit_shop(pane) { glow(0xFFE2A8) } else { 0x9ED6F2 }, 0.9, 1.2, 0.06); }
    let awning = [0xE0503F, 0x2F8A6B, 0xE0A030, 0x3E7CA8][(h * 7.0) as usize % 4]; for i in 0..(w / 0.4) as i32 { b.at(-w / 2.0 + 0.2 + i as f32 * 0.4, 1.36, deep / 2.0 + 0.4).boxy(if i % 2 == 0 { awning } else { 0xFFFFFF }, 0.4, 0.08, 0.8); }
    m.put(&b, x, 0.0, z, 1.0, turn);
}
fn lit_shop(pane: u32) -> bool { pane & 0xFF00_0000 != 0 }
fn city(m: &mut Mesh, d: &mut Dice, side: f32, walls: &[u32], pane: u32) {
    m.at(0.0, -0.25, 0.0).cone(matte(0x8F949C), 60.0, 0.5, 60.0, 48);
    m.at(0.0, -0.08, 2.4).boxy(matte(0x9A9286), 31.0, 0.2, 12.7);
    // Trotoar tempat benda berdiri, lalu jalan raya di belakangnya.
    for i in 0..22 { for k in 0..9 { m.at(-15.4 + i as f32 * 1.4, 0.0, -3.2 + k as f32 * 1.4).boxy(if (i + k) % 2 == 0 { 0xCFC8BC } else { 0xC3BBAE }, 1.36, 0.06, 1.36); } }
    m.at(0.0, 0.01, -7.6).boxy(matte(0x4A4F58), 60.0, 0.04, 6.4); for i in 0..18 { m.at(-25.0 + i as f32 * 3.0, 0.045, -7.6).boxy(0xFFF4C8, 1.6, 0.02, 0.18); }
    for z in [-4.2, -11.0] { m.at(0.0, 0.08, z).boxy(0xE3DED2, 60.0, 0.22, 0.3); }
    let mut x = -21.0; while x < 21.0 { let w = d.from(3.6, 5.6); let h = d.from(7.0, 15.0); building(m, x + w / 2.0, -14.4, w - 0.15, h, 4.0, d.pick(walls), pane, 0.0, d); x += w; }
    for k in 0..7 { let h = d.from(16.0, 26.0); let w = d.from(4.5, 6.5); building(m, -24.0 + k as f32 * 8.0, -26.0, w, h, 5.0, d.pick(walls), pane, 0.0, d); }
    for s in [-1.0, 1.0] { building(m, s * 13.5, -1.0, 7.0, 9.0, 5.0, d.pick(walls), pane, -s * 90.0, d); }
    for x in [-7.5, -2.9, 2.9, 7.5] { m.at(x, 1.9, -4.0).cylinder(0x3A4152, 0.06, 3.8).at(x, 3.95, -4.0).ball(glow(0xFFF0C0), 0.26, 10).at(x, 0.2, -4.0).cylinder(0x3A4152, 0.16, 0.4); }
    at(m, Prop::MOBIL, side * 5.0, 0.03, -6.2, 2.9, 0.0); at(m, Prop::MOBIL, -side * 5.4, 0.03, -9.0, 2.9, 180.0); for x in [-5.2, 5.2] { tree(m, x, -3.6, 1.15, 0x4DAA55, d); }
}
fn stars(m: &mut Mesh, n: usize, d: &mut Dice) { for _ in 0..n { let (a, h) = (d.from(0.0, 2.0 * PI), d.from(0.02, 1.2)); let r = 46.0; m.at(r * a.cos() * h.cos(), r * h.sin(), r * a.sin() * h.cos()).ball(glow(0xFFFFFF), d.from(0.05, 0.16), 4); } }
fn beach(m: &mut Mesh, d: &mut Dice, side: f32) {
    ground(m, 0xF3D79B, &[0xEBCB88, 0xF9E2B0], d);
    m.at(0.0, 0.03, -36.0).boxy(0x35A9D6, 120.0, 0.06, 52.0); for k in 0..5 { m.at(0.0, 0.07, -10.4 - k as f32 * 2.6).boxy([0xFFFFFF, 0xBFEAF5, 0x5CC4E4, 0xE4F8FD, 0x45B5DC][k], 120.0, 0.05, if k % 3 == 0 { 0.35 } else { 0.9 }); }
    for (x, z, s) in [(side * 5.4, -4.4, 1.0), (-side * 6.4, -6.0, 1.25), (side * 9.0, -8.0, 1.1)] {
        let bend = |u: f32| x + side * 1.1 * u * u * s; for k in 0..9 { let u = k as f32 / 8.0; m.at(bend(u), (0.3 + u * 4.4) * s, z).cone(matte(if k % 2 == 0 { 0xA97A4A } else { 0x96693D }), 0.21 * s, 0.62 * s, 0.17 * s, 12); }
        for k in 0..9 { let a = k as f32 * 0.698; for j in 0..7 { let u = j as f32 / 6.0; let r = 0.2 + 2.0 * u; m.at(bend(1.0) + a.cos() * r * s, (4.9 + 0.55 * (u * 2.4).sin() - 1.1 * u * u) * s, z + a.sin() * r * s).turn(-a.to_degrees()).stretch(1.7, 0.18, 0.75 - 0.5 * u).ball(if k % 2 == 0 { 0x3FA34D } else { 0x55B85A }, 0.34 * s, 7); } }
        for k in 0..3 { let a = k as f32 * 2.1; m.at(bend(1.0) + 0.22 * a.cos(), 4.65 * s, z + 0.22 * a.sin()).ball(0x7A4B2A, 0.2 * s, 8); }
    }
    at(m, Prop::PAYUNG, -side * 4.4, -0.1, -3.6, 3.4, 0.0); at(m, Prop::KAPAL, side * 3.0, 0.0, -24.0, 5.0, 12.0); at(m, Prop::BOLA, side * 3.5, 0.0, -2.5, 0.9, 30.0);
    for _ in 0..22 { let (x, z) = d.spot(3.0, 9.0); let c = d.pick(&[0xFF9A8A, 0xFFE3C4, 0xF7B0C4]); m.at(x, 0.05, z).stretch(1.0, 0.5, 1.0).ball(c, d.from(0.08, 0.16), 6); } clouds(m, d);
}
fn winter(m: &mut Mesh, d: &mut Dice, side: f32) {
    for i in 0..32 { let (x, z) = if i < 9 { d.spot(5.0, 11.0) } else { d.spot(11.0, 28.0) }; let s = d.from(0.9, 1.7); m.at(x, 0.4 * s, z).cylinder(matte(0x7A5236), 0.16 * s, 0.9 * s); for k in 0..3 { let y = (1.2 + k as f32 * 0.85) * s; let r = (1.15 - k as f32 * 0.3) * s; m.at(x, y, z).cone(0x3C8A5C, r, 1.2 * s, 0.08, 16).at(x, y + 0.28 * s, z).cone(0xFFFFFF, r * 0.72, 0.72 * s, 0.05, 16); } }
    let (x, z) = (side * 5.2, -5.0); m.at(x, 1.1, z).boxy(0x9C6B3E, 3.4, 2.2, 2.6); for k in 0..6 { m.at(x, 0.2 + k as f32 * 0.38, z + 1.32).tilt(90.0).cylinder(0xB07C4A, 0.17, 3.5); } m.at(x, 2.2, z).prism(0xFFFFFF, &[(-2.2, 0.0), (2.2, 0.0), (0.0, 1.5)], 3.2).at(x + 0.8, 1.2, z + 1.5).boxy(glow(0xFFD98A), 0.7, 0.7, 0.08).at(x - 0.7, 0.85, z + 1.5).boxy(0x6B4226, 0.8, 1.6, 0.08);
    let (x, z) = (-side * 4.0, -3.4); for (y, r) in [(0.6, 0.72), (1.6, 0.52), (2.35, 0.36)] { m.at(x, y, z).ball(0xFFFFFF, r, 14); } m.at(x, 2.33, z + 0.5).turn(0.0).stretch(1.0, 1.0, 3.0).ball(0xF28A2E, 0.08, 6); for s in [-1.0, 1.0] { m.at(x + s * 0.13, 2.45, z + 0.32).ball(0x20242E, 0.05, 6); } m.at(x, 1.98, z).ring(0xE0402E, 0.36, 0.1).at(x, 2.7, z).cylinder(0x2B3140, 0.42, 0.06).at(x, 2.95, z).cylinder(0x2B3140, 0.28, 0.5);
}
fn space(m: &mut Mesh, d: &mut Dice, side: f32) {
    m.at(0.0, -0.25, 0.0).cone(matte(0x8C90A3), 60.0, 0.5, 60.0, 64);
    for i in 0..26 { let (x, z) = if i < 8 { d.spot(4.0, 9.0) } else { d.spot(9.0, 32.0) }; let r = d.from(0.5, 2.0); m.at(x, 0.0, z).stretch(1.0, 0.5, 1.0).ring(matte(0xA6AABB), r, r * 0.2).at(x, 0.005, z).cone(matte(0x6E7286), r, 0.02, r, 28); }
    for _ in 0..40 { let (x, z) = d.spot(3.2, 16.0); let s = d.from(0.1, 0.5); m.at(x, s * 0.3, z).turn(d.from(0.0, 90.0)).stretch(1.2, 0.8, 1.0).ball(matte(0x757A8E), s, 6); }
    for i in 0..9 { let a = PI * (i as f32 + 0.5) / 9.0; let s = d.from(4.0, 8.0); m.at(34.0 * a.cos(), -0.6, -34.0 * a.sin()).stretch(1.4, 0.7, 1.0).ball(matte(0x787C90), s, 9); }
    stars(m, 170, d);
    let (x, y, z) = (side * 8.5, 12.0, -36.0); m.at(x, y, z).ball(0xE98B4A, 5.0, 24).at(x, y + 0.9, z).cone(0xF6C08A, 4.96, 0.9, 4.72, 48).at(x, y - 1.7, z).cone(0xD4713A, 4.45, 0.8, 4.8, 48).at(x, y, z).tilt(18.0).lathe(0xF6D9A8, &[(6.2, -0.04), (9.0, -0.04), (9.0, 0.04), (6.2, 0.04), (6.2, -0.04)], 64);
    at(m, Prop::BUMI, -side * 9.0, 13.5, -32.0, 5.0, 40.0); m.at(-side * 4.2, 17.5, -38.0).ball(0xC9C6D6, 1.0, 14);
    at(m, Prop::SATELIT, -side * 5.0, 5.4, -9.0, 2.2, 30.0);
    // Pendarat bulan di kejauhan.
    let (x, z) = (-side * 5.6, -5.6); m.at(x, 1.5, z).cone(0xE2C15A, 0.9, 0.9, 0.9, 8).at(x, 2.4, z).cone(0xE9EDF5, 0.75, 0.9, 0.45, 8).at(x, 2.4, z + 0.62).disc(0x4FC3F7, 0.2, 0.1, 20); for k in 0..4 { let a = k as f32 * 1.571 + 0.78; m.at(x + a.cos() * 1.05, 0.6, z + a.sin() * 1.05).tilt(-a.cos() * 26.0).cylinder(0xB9C0CB, 0.05, 1.35).at(x + a.cos() * 1.3, 0.04, z + a.sin() * 1.3).cylinder(0xB9C0CB, 0.24, 0.08); }
}
/// Warna neon tiap kartu; adegan yang berurutan tidak pernah sewarna.
pub const NEON: [u32; 8] = [0xFF8A2B, 0x2BD4FF, 0x9B5CFF, 0x35E08A, 0xFF4D6D, 0x21C7B7, 0xFFC83D, 0xFF5FC4];
/// Menara di ruang gelap: tiang jingga bercincin emas, garis cahaya yang memilin, dan panel melayang. Benda utama berdiri di atas kartu bercahaya.
fn tower(m: &mut Mesh, accent: u32, seed: u32, d: &mut Dice) {
    let hue = |k: usize| NEON[(seed as usize + k) % NEON.len()]; let (back, low, high) = (-3.6, -16.0f32, 26.0f32);
    m.at(0.0, (low + high) / 2.0, back).cylinder(0xD9622B, 0.3, high - low).at(0.0, (low + high) / 2.0, back).cylinder(glow(0xFF7A2E), 0.12, high - low + 1.0);
    let mut y = low; while y < high { m.at(0.0, y, back).ring(0xF2B84B, 0.36, 0.06).at(0.0, y + 0.7, back).ring(glow(0xFFC45A), 0.33, 0.018); y += 1.4 }
    // Dua garis cahaya yang memilin berlawanan.
    for (r, c, way) in [(0.78, 0x2BD4FF, 1.0f32), (1.05, 0x5B6CFF, -1.0)] { let n = 420; for k in 0..n {
        let a = way * k as f32 * 0.3; let step = (high - low) / n as f32; let long = 0.3 * r * 1.06;
        m.at(r * a.cos(), low + k as f32 * step, back + r * a.sin()).tilt(-way * (step / long).atan().to_degrees()).turn(90.0 - a.to_degrees()).boxy(glow(c), long, 0.03, 0.03);
    } }
    // Kartu tempat benda utama berdiri.
    let c = hue(0);
    m.at(0.0, -0.07, 0.0).cone(0x101A30, 1.86, 0.14, 1.9, 72).at(0.0, 0.004, 0.0).ring(glow(c), 1.88, 0.03).at(0.0, -0.14, 0.0).ring(glow(c), 1.8, 0.02).at(0.0, 0.002, 0.0).ring(glow(hue(1)), 1.42, 0.008);
    for k in 0..36 { let a = k as f32 * PI / 18.0; m.at(1.64 * a.cos(), 0.004, 1.64 * a.sin()).turn(-a.to_degrees()).boxy(glow(if k % 3 == 0 { c } else { 0x24406E }), if k % 3 == 0 { 0.16 } else { 0.08 }, 0.012, 0.016); }
    m.at(0.0, -0.32, -1.8).boxy(0x1A2540, 0.16, 0.7, 4.0);
    // Panel lain di menaranya, terlihat saat kamera turun melewatinya.
    for k in 0..13 {
        let y = low + 2.2 + k as f32 * 3.1; let s = if (k + seed as usize) % 2 == 0 { 1.0 } else { -1.0 }; let (x, z) = (s * d.from(2.9, 3.7), back + d.from(-0.6, 0.9));
        if y.abs() < 1.3 { continue } panel(m, x, y + d.from(-0.4, 0.4), z, -s * d.from(14.0, 26.0), hue(k + 2), k + seed as usize);
        if k % 2 == 0 { panel(m, -s * d.from(5.2, 6.6), y + d.from(0.8, 1.6), back - d.from(2.0, 4.0), s * 16.0, hue(k + 5), k + 3 + seed as usize) }
    }
    for s in [-1.0, 1.0] { panel(m, s * 3.5, 2.5, back - 0.2, -s * 20.0, hue(if s > 0.0 { 3 } else { 4 }), seed as usize + if s > 0.0 { 1 } else { 2 }) }
    // Garis cahaya dan debu di kejauhan memberi rasa dalam.
    for k in 0..18 { let a = PI * (k as f32 + 0.5) / 18.0; let r = d.from(13.0, 24.0); m.at(r * a.cos(), 0.0, back - r * a.sin()).boxy(glow(d.pick(&[0x123A7A, 0x1B2C6B, 0x0F4C6E, accent])), 0.05, d.from(14.0, 40.0), 0.05); }
    for _ in 0..150 { let (a, r) = (d.from(PI, 2.0 * PI), d.from(5.0, 26.0)); let c = d.pick(&[0x2BD4FF, 0x7F8CFF, 0xFFFFFF, 0xFF9A4A]); let s = d.from(0.012, 0.045); m.at(r * a.cos(), d.from(-13.0, 18.0), back + r * a.sin()).boxy(glow(c), s, s, s); }
}
/// Satu panel berbingkai cahaya dengan isi yang berbeda-beda.
fn panel(m: &mut Mesh, x: f32, y: f32, z: f32, turn: f32, c: u32, kind: usize) {
    let (w, h) = (1.9, 1.25); let a = turn.to_radians();
    // Letak di permukaan panel menjadi letak di dunia.
    let mut put = |u: f32, v: f32, out: f32, color: u32, w: f32, h: f32| { m.at(x + u * a.cos() + out * a.sin(), y + v, z - u * a.sin() + out * a.cos()).turn(turn).boxy(color, w, h, 0.05); };
    put(0.0, 0.0, 0.0, 0x111B33, w, h);
    for s in [-1.0, 1.0] { put(0.0, s * h / 2.0, 0.01, glow(c), w, 0.035); put(s * w / 2.0, 0.0, 0.01, glow(c), 0.035, h) }
    match kind % 4 {
        // Baris kode, gelombang suara, lembar gambar, lalu grafik naik.
        0 => for k in 0..5 { let n = [0.9, 0.55, 1.15, 0.7, 0.4][k]; put(-0.72 + n / 2.0, 0.38 - k as f32 * 0.19, 0.05, glow(if k % 2 == 0 { c } else { 0x6E86C9 }), n, 0.07) },
        1 => for k in 0..13 { let n = 0.12 + 0.62 * ((k as f32 * 1.9).sin() * (k as f32 * 0.5).sin()).abs(); put(-0.72 + k as f32 * 0.12, 0.0, 0.05, glow(c), 0.06, n) },
        2 => for k in 0..6 { put(-0.52 + (k % 3) as f32 * 0.52, 0.25 - (k / 3) as f32 * 0.5, 0.05, if k == 1 { glow(c) } else { 0x2A3C66 }, 0.42, 0.38) },
        _ => for k in 0..6 { let n = 0.15 + 0.13 * k as f32; put(-0.62 + k as f32 * 0.25, -0.45 + n / 2.0, 0.05, glow(if k == 5 { 0xFFFFFF } else { c }), 0.15, n) },
    }
}
fn show(m: &mut Mesh, accent: u32) {
    m.at(0.0, -0.1, 0.0).cone(0x2A1636, 40.0, 0.2, 40.0, 64).at(0.0, 0.03, -1.0).cone(0x4A2560, 5.4, 0.06, 5.4, 64).at(0.0, 0.035, -1.0).cone(glow(accent), 5.5, 0.03, 5.5, 64);
    for k in 0..3 { m.at(0.0, 0.25 + k as f32 * 0.4, -8.0 - k as f32 * 1.1).boxy(0x5B2D73, 18.0 - k as f32 * 2.0, 0.4, 1.4).at(0.0, 0.42 + k as f32 * 0.4, -7.28 - k as f32 * 1.1).boxy(glow(0xFFB04A), 18.0 - k as f32 * 2.0, 0.05, 0.05); }
    for i in 0..26 { m.at(-15.0 + i as f32 * 1.2, 6.0, -13.5).cone(if i % 2 == 0 { 0x8E2350 } else { 0x7A1C45 }, 0.68, 12.0, 0.6, 14); }
    // Dinding lampu dengan pola gelombang.
    for i in 0..15 { for k in 0..9 { let u = (i as f32 * 0.7).sin() + (k as f32 * 0.8).cos(); let c = if u > 0.5 { 0xFFD15A } else if u > -0.4 { 0xFF5F9E } else { 0x6A5BFF }; m.at(-5.6 + i as f32 * 0.8, 2.6 + k as f32 * 0.8, -12.4).boxy(glow(c), 0.6, 0.6, 0.1); } }
    for s in [-1.0, 1.0] { at(m, Prop::SPEAKER, s * 6.6, 0.0, -5.0, 3.2, -s * 18.0); at(m, Prop::SPEAKER, s * 6.6, 3.1, -5.0, 2.2, -s * 18.0); }
    m.at(0.0, 8.6, -5.0).boxy(0x3A4152, 17.0, 0.2, 0.2).at(0.0, 9.1, -5.0).boxy(0x3A4152, 17.0, 0.2, 0.2); for i in 0..7 { let x = -6.6 + i as f32 * 2.2; let t = x * 4.0; m.at(x, 8.2, -5.0).tilt(-t).cone(0x20242E, 0.34, 0.6, 0.2, 18).at(x + t * 0.05, 4.3, -5.0).tilt(-t).cone(glass([0xFFE2A8, 0xFF9AC8, 0xA8B8FF][i % 3]), 1.2, 7.6, 0.2, 24); }
}
fn sea(m: &mut Mesh, d: &mut Dice) {
    ground(m, 0xE4D2A0, &[0xD8C48E, 0xEEDFB4], d); hills(m, &[0x2F7F9E, 0x276F8E, 0x3A8FAE], d);
    for i in 0..34 { let (x, z) = if i < 14 { d.spot(4.0, 8.5) } else { d.spot(8.5, 20.0) }; let s = d.from(0.7, 1.5); let c = d.pick(&[0xFF6F61, 0xFF9E5E, 0xE0559E, 0xB36BF2, 0xFFC83D]);
        match i % 3 {
            // Karang bercabang, karang otak, dan spons tabung.
            0 => for k in 0..7 { let a = k as f32 * 0.9; let t = 14.0 + k as f32 * 6.0; for j in 0..6 { let u = j as f32 * 0.26 * s; m.at(x + a.cos() * u * t / 55.0, 0.1 + u, z + a.sin() * u * t / 55.0).ball(c, (0.17 - j as f32 * 0.014) * s, 7); } },
            1 => { m.at(x, 0.35 * s, z).stretch(1.1, 0.85, 1.0).ball(c, 0.7 * s, 12); for k in 0..22 { let y = 0.95 - k as f32 * 0.045; let r = (1.0 - y * y).sqrt(); let a = k as f32 * 2.4; m.at(x + a.cos() * r * 0.74 * s, (0.35 + y * 0.6) * s, z + a.sin() * r * 0.68 * s).ball(0xFFE3D0, 0.07 * s, 5); } }
            _ => for k in 0..4 { let a = k as f32 * 1.7; let h = (0.7 + 0.35 * k as f32) * s; m.at(x + 0.3 * s * a.cos(), h / 2.0, z + 0.3 * s * a.sin()).lathe(c, &[(0.16 * s, -h / 2.0), (0.24 * s, h / 2.0), (0.17 * s, h / 2.0), (0.12 * s, 0.0)], 16); },
        }
    }
    for _ in 0..30 { let (x, z) = d.spot(4.2, 15.0); let h = d.from(1.6, 4.4); let q = d.from(0.0, 6.0); for j in 0..12 { let u = j as f32 / 11.0; m.at(x + 0.22 * (u * 6.0 + q).sin(), u * h, z).stretch(0.6, 1.5, 0.2).ball(if j % 2 == 0 { 0x3FA36A } else { 0x2F8A57 }, 0.2 * (1.15 - u * 0.7), 6); } }
    for _ in 0..14 { let (x, z) = d.spot(5.0, 16.0); at(m, Prop::IKAN, x, d.from(1.8, 6.5), z, d.from(0.6, 1.4), if d.roll() > 0.5 { 180.0 } else { 0.0 }); }
    for _ in 0..16 { let (x, z) = d.spot(3.6, 14.0); let s = d.from(0.3, 1.1); m.at(x, s * 0.3, z).stretch(1.3, 0.8, 1.0).ball(matte(0x5F7E8C), s, 8); }
    for k in 0..6 { m.at(-9.0 + k as f32 * 3.6, 7.0, -8.0 - (k % 3) as f32 * 3.0).tilt(-14.0).cone(glass(0xD6F6FF), 1.5, 18.0, 0.5, 20); }
}
/// Penampang tanah: rumput di permukaan, lapisan-lapisan di bawahnya, dan rongga luas tempat benda berada.
fn soil(m: &mut Mesh, d: &mut Dice) {
    m.at(0.0, -0.3, 1.0).boxy(matte(0x7A5236), 40.0, 0.6, 24.0);
    let layers = [(0.0, 1.5, 0x8A5D3B), (1.5, 1.6, 0x9C6B42), (3.1, 1.4, 0xAD7A4C), (4.5, 1.0, 0x6B4630)];
    for (k, (y, h, c)) in layers.into_iter().enumerate() {
        m.at(0.0, y + h / 2.0, -7.0).boxy(matte(c), 40.0, h, 2.0);
        // Tepi lapisan bergelombang supaya tidak seperti papan.
        for i in 0..34 { m.at(-17.0 + i as f32 * 1.03, y + h + 0.1 * (i as f32 * 1.3 + k as f32).sin(), -6.0).stretch(1.0, 0.34, 0.35).ball(matte(c), 0.72, 8); }
        for i in 0..26 { let r = d.from(0.08, 0.3); m.at(d.from(-13.0, 13.0), y + d.from(0.15, 0.95) * h, -5.95).stretch(1.25, 0.9, 0.7).ball(matte(d.pick(&[0xB8AFA2, 0x8E867C, 0xD0C6B6, c])), r, 7); let _ = i; }
    }
    m.at(0.0, 5.62, -7.0).boxy(0x5BAE4C, 40.0, 0.28, 2.3); for i in 0..90 { m.at(-15.0 + i as f32 * 0.335, 5.86, d.from(-6.4, -5.9)).tilt(d.from(-16.0, 16.0)).cone(0x6CC458, 0.05, d.from(0.25, 0.5), 0.0, 5); }
    for (x, s) in [(-5.5, 1.3), (4.8, 1.6)] { let mut t = Mesh::new(); tree(&mut t, 0.0, 0.0, s, 0x4DB560, d); m.put(&t, x, 5.7, -7.2, 1.0, 0.0); for k in 0..7 { let a = -1.2 + k as f32 * 0.4; for j in 0..9 { let u = j as f32 / 8.0; m.at(x + a * u * 1.9 + 0.12 * (u * 9.0 + k as f32).sin(), 5.6 - u * (2.9 - a.abs()), -5.92).ball(matte(0xD9B88A), 0.12 * (1.1 - u * 0.8), 6); } } }
    for s in [-1.0, 1.0] { for k in 0..9 { let z = -5.0 + k as f32 * 1.4; m.at(s * (6.4 + 0.5 * (k as f32 * 1.9).sin()), 0.6, z).stretch(1.0, 1.0, 1.2).ball(matte(0x80563A), d.from(0.8, 1.5), 9); } }
    for _ in 0..26 { let (x, z) = d.spot(3.2, 7.0); let r = d.from(0.1, 0.42); m.at(x, r * 0.4, z).stretch(1.3, 0.8, 1.0).ball(matte(d.pick(&[0x9C9186, 0xB8AFA2, 0x6B4A33])), r, 7); }
    at(m, Prop::KRISTAL, -4.4, 0.0, -4.2, 1.7, 0.0); at(m, Prop::KRISTAL, 5.2, 0.0, -3.8, 1.2, 50.0); at(m, Prop::TULANG, 2.6, 2.4, -5.9, 1.1, 0.0);
}
/// Di dalam tubuh: dinding jaringan yang lembut, pembuluh, dan sel darah.
fn body(m: &mut Mesh, d: &mut Dice) {
    m.at(0.0, -0.3, 0.0).cone(0xE98A8A, 44.0, 0.6, 44.0, 56);
    for i in 0..150 { let (x, z) = d.spot(3.4, 17.0); let r = d.from(0.25, 0.9); m.at(x, 0.0, z).stretch(1.0, 0.6, 1.0).ball([0xF0A0A0, 0xE57F84, 0xF7B7AE][i % 3], r, 9); }
    for i in 0..30 { let a = PI * (i as f32 + 0.5) / 30.0; for k in 0..5 { let r = 17.0 - k as f32 * 0.5; let s = d.from(1.6, 2.5); m.at(r * a.cos(), k as f32 * 2.6, -r * a.sin() * 0.85).ball([0xD9686F, 0xE57F84, 0xC95863][(i + k) % 3], s, 10); } }
    // Pembuluh besar yang melintas.
    for (y, z, c, q) in [(3.6, -7.0, 0xC22F3A, 0.0), (6.2, -9.0, 0x4A62C2, 2.0), (1.2, -10.0, 0xC22F3A, 4.0)] { let path: Vec<_> = (0..=80).map(|i| { let x = -16.0 + i as f32 * 0.4; [x, y + 0.7 * (x * 0.4 + q).sin(), z + 0.5 * (x * 0.3).cos()] }).collect(); m.at(0.0, 0.0, 0.0).tube(c, &path, 0.52); }
    for i in 0..26 { let (x, z) = d.spot(3.4, 11.0); let (y, t) = (d.from(0.9, 6.0), d.from(-60.0, 60.0)); let s = d.from(0.25, 0.5); if i % 6 == 5 { m.at(x, y, z).ball(0xF7F3EA, s, 10); for k in 0..14 { let v = 1.0 - 2.0 * (k as f32 + 0.5) / 14.0; let r = (1.0 - v * v).sqrt(); let a = k as f32 * 2.4; m.at(x + a.cos() * r * s, y + v * s, z + a.sin() * r * s).ball(0xEDE6D6, s * 0.24, 6); } } else { m.at(x, y, z).tilt(t).lathe(0xD8323C, &[(0.0, -0.07), (0.3, -0.13), (0.5, -0.12), (0.58, 0.0), (0.5, 0.12), (0.3, 0.13), (0.0, 0.07)].map(|(r, h)| (r * s * 1.6, h * s * 1.6)), 24); } }
}

/// Lingkungan yang terpantul di permukaan benda: langit [top], cakrawala [low], dan dua lampu studio. Tingkat makin kecil makin kabur,
/// untuk permukaan yang makin kasar. Isinya enam sisi kubus per tingkat, RGBA setengah presisi.
pub fn light(top: u32, low: u32) -> Vec<u8> {
    let (up, down) = (linear(top), linear(low)); let mut out = vec![];
    let mut size = LIGHT;
    let steps = LIGHT.trailing_zeros() as f32;
    while size > 0 {
        let blur = 1.0 - size.trailing_zeros() as f32 / steps;
        for face in 0..6 { for y in 0..size { for x in 0..size {
            let (u, v) = ((x as f32 + 0.5) / size as f32 * 2.0 - 1.0, (y as f32 + 0.5) / size as f32 * 2.0 - 1.0);
            let r = match face { 0 => [1.0, -v, -u], 1 => [-1.0, -v, u], 2 => [u, 1.0, v], 3 => [u, -1.0, -v], 4 => [u, -v, 1.0], _ => [-u, -v, -1.0] };
            let l = (r[0] * r[0] + r[1] * r[1] + r[2] * r[2]).sqrt(); let r = r.map(|k: f32| k / l);
            let sky = ((r[1] + 0.25 + blur * 0.35) / (0.9 + blur * 0.7)).clamp(0.0, 1.0); let floor = ((-r[1] + blur * 0.2) * 2.5).clamp(0.0, 0.65);
            // Lampu: makin kabur makin lebar dan redup, jumlah cahayanya tetap.
            let lamp = |d: [f32; 3], wide: f32, power: f32| { let c = r[0] * d[0] + r[1] * d[1] + r[2] * d[2]; let w = wide + blur * 0.9; let edge = 0.06 + blur * 0.6; let t = ((c - (1.0 - w * 0.5) + edge) / (2.0 * edge)).clamp(0.0, 1.0); t * t * (3.0 - 2.0 * t) * power * (wide / w) };
            let shine = lamp([0.45, 0.68, 0.58], 0.2, 7.0) + lamp([-0.72, 0.4, 0.57], 0.12, 3.5);
            for k in 0..3 { let c = (down[k] + (up[k] - down[k]) * sky) * (1.0 - floor); out.extend(half(c * 0.9 + 0.06 + shine * if k == 2 { 0.92 } else { 1.0 }).to_le_bytes()) }
            out.extend(half(1.0).to_le_bytes());
        } } }
        size /= 2;
    }
    out
}
pub const LIGHT: usize = 64;
fn half(x: f32) -> u16 {
    let b = x.max(0.0).to_bits(); let e = (b >> 23) as i32 - 112;
    if e <= 0 { 0 } else if e >= 31 { 0x7BFF } else { ((e as u32) << 10 | (b >> 13 & 0x3FF)) as u16 }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn semua_tempat_jadi_dan_tidak_berlebihan() {
        for s in Setting3D::ALL { for seed in 0..2 { let b = place(*s, 0xEC4647, seed); assert!(crate::mesh::sound(&b) && b.len() < 14_000_000, "{} {}", s.name(), b.len()); assert_eq!(b, place(*s, 0xEC4647, seed)); } }
    }
    #[test]
    fn cahaya_terukur() { let n: usize = (0..7).map(|k| (LIGHT >> k).pow(2) * 6 * 8).sum(); assert_eq!(light(0x5BC8F5, 0xE4F6FF).len(), n); assert_eq!(half(1.0), 0x3C00); assert_eq!(half(0.5), 0x3800); }
}
