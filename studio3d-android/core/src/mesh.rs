//! Pembuat model low-poly. Hasilnya GLB standar sehingga dimuat lewat jalur yang sama dengan maskot.
use crate::model::Prop;
use std::f32::consts::PI;

type V = [f32; 3];
/// Byte teratas ini menandai warna yang menyala sendiri.
const GLOW: u32 = 0xEE00_0000;
pub const fn glow(rgb: u32) -> u32 { GLOW | (rgb & 0xFF_FFFF) }

#[derive(Default)]
pub struct Mesh { parts: Vec<(u32, Vec<[f32; 6]>)>, origin: V, tilt: f32, turn: f32 }

impl Mesh {
    pub fn new() -> Mesh { Mesh::default() }
    /// Menempatkan bentuk berikutnya.
    pub fn at(&mut self, x: f32, y: f32, z: f32) -> &mut Self { self.origin = [x, y, z]; self.tilt = 0.0; self.turn = 0.0; self }
    /// Memutar bentuk berikutnya terhadap sumbu Z, dalam derajat.
    pub fn tilt(&mut self, deg: f32) -> &mut Self { self.tilt = deg * PI / 180.0; self }
    /// Memutar bentuk berikutnya terhadap sumbu tegak, dalam derajat.
    pub fn turn(&mut self, deg: f32) -> &mut Self { self.turn = deg * PI / 180.0; self }

    fn place(&self, v: V) -> V {
        let (s, c) = self.tilt.sin_cos(); let (x, y, z) = (v[0] * c - v[1] * s, v[0] * s + v[1] * c, v[2]);
        let (s, c) = self.turn.sin_cos();
        [x * c + z * s + self.origin[0], y + self.origin[1], z * c - x * s + self.origin[2]]
    }
    fn tri(&mut self, color: u32, a: V, b: V, c: V) {
        let p = [self.place(a), self.place(b), self.place(c)];
        let d = |i: usize| [p[i][0] - p[0][0], p[i][1] - p[0][1], p[i][2] - p[0][2]];
        let (u, v) = (d(1), d(2));
        let n = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]];
        let l = (n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).sqrt();
        if l < 1e-9 { return }
        let i = self.parts.iter().position(|q| q.0 == color).unwrap_or_else(|| { self.parts.push((color, vec![])); self.parts.len() - 1 });
        for q in p { self.parts[i].1.push([q[0], q[1], q[2], n[0] / l, n[1] / l, n[2] / l]) }
    }
    fn quad(&mut self, color: u32, a: V, b: V, c: V, d: V) { self.tri(color, a, b, c); self.tri(color, a, c, d) }

    /// Benda putar: profil berisi pasangan (jari-jari, tinggi) dari bawah ke atas.
    pub fn lathe(&mut self, color: u32, profile: &[(f32, f32)], sides: usize) -> &mut Self {
        let v = |i: usize, k: usize| { let a = 2.0 * PI * (k % sides) as f32 / sides as f32; [profile[i].0 * a.cos(), profile[i].1, -profile[i].0 * a.sin()] };
        for i in 0..profile.len() - 1 { for k in 0..sides { self.quad(color, v(i, k), v(i, k + 1), v(i + 1, k + 1), v(i + 1, k)) } }
        self
    }
    pub fn boxy(&mut self, color: u32, w: f32, h: f32, d: f32) -> &mut Self { let (x, y) = (w / 2.0, h / 2.0); self.prism(color, &[(-x, -y), (x, -y), (x, y), (-x, y)], d) }
    pub fn cone(&mut self, color: u32, r: f32, h: f32, top: f32, sides: usize) -> &mut Self { self.lathe(color, &[(0.0, -h / 2.0), (r, -h / 2.0), (top, h / 2.0), (0.0, h / 2.0)], sides) }
    pub fn cylinder(&mut self, color: u32, r: f32, h: f32) -> &mut Self { self.cone(color, r, h, r, 14) }
    pub fn ball(&mut self, color: u32, r: f32, rings: usize) -> &mut Self {
        let p: Vec<_> = (0..=rings).map(|i| { let a = PI * i as f32 / rings as f32 - PI / 2.0; (r * a.cos(), r * a.sin()) }).collect();
        self.lathe(color, &p, 14)
    }
    pub fn sphere(&mut self, color: u32, r: f32) -> &mut Self { self.ball(color, r, 8) }
    /// Koin atau cakram yang menghadap kamera.
    pub fn disc(&mut self, color: u32, r: f32, depth: f32, sides: usize) -> &mut Self {
        let p: Vec<_> = (0..sides).map(|i| { let a = 2.0 * PI * i as f32 / sides as f32; (r * a.cos(), r * a.sin()) }).collect();
        self.prism(color, &p, depth)
    }
    /// Ekstrusi poligon berlawanan arah jarum jam; poligon harus terlihat utuh dari titik pusatnya.
    pub fn prism(&mut self, color: u32, outline: &[(f32, f32)], depth: f32) -> &mut Self {
        let z = depth / 2.0; let n = outline.len();
        let cx = outline.iter().map(|p| p.0).sum::<f32>() / n as f32; let cy = outline.iter().map(|p| p.1).sum::<f32>() / n as f32;
        for i in 0..n {
            let (ax, ay) = outline[i]; let (bx, by) = outline[(i + 1) % n];
            self.tri(color, [cx, cy, z], [ax, ay, z], [bx, by, z]);
            self.tri(color, [cx, cy, -z], [bx, by, -z], [ax, ay, -z]);
            self.quad(color, [ax, ay, z], [ax, ay, -z], [bx, by, -z], [bx, by, z]);
        }
        self
    }

    pub fn glb(&self) -> Vec<u8> {
        let mut bin: Vec<u8> = vec![];
        let (mut accessors, mut views, mut primitives, mut materials) = (vec![], vec![], vec![], vec![]);
        for (color, data) in &self.parts {
            let n = data.len(); let start = bin.len();
            for k in [0, 3] { for v in data { for j in 0..3 { bin.extend(v[k + j].to_le_bytes()) } } }
            views.push(serde_json::json!({"buffer": 0, "byteOffset": start, "byteLength": n * 12}));
            views.push(serde_json::json!({"buffer": 0, "byteOffset": start + n * 12, "byteLength": n * 12}));
            let edge = |f: fn(f32, f32) -> f32, s: f32| (0..3).map(|j| data.iter().fold(s, |a, v| f(a, v[j]))).collect::<Vec<_>>();
            accessors.push(serde_json::json!({"bufferView": views.len() - 2, "componentType": 5126, "count": n, "type": "VEC3", "min": edge(f32::min, f32::MAX), "max": edge(f32::max, f32::MIN)}));
            accessors.push(serde_json::json!({"bufferView": views.len() - 1, "componentType": 5126, "count": n, "type": "VEC3"}));
            primitives.push(serde_json::json!({"attributes": {"POSITION": accessors.len() - 2, "NORMAL": accessors.len() - 1}, "material": materials.len()}));
            let c = linear(*color);
            let mut m = serde_json::json!({"pbrMetallicRoughness": {"baseColorFactor": [c[0], c[1], c[2], 1], "metallicFactor": 0, "roughnessFactor": 0.6}});
            if color & 0xFF00_0000 == GLOW { m["emissiveFactor"] = serde_json::json!([c[0] * 0.6, c[1] * 0.6, c[2] * 0.6]) }
            materials.push(m);
        }
        let json = serde_json::json!({
            "asset": {"version": "2.0"}, "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"mesh": 0}], "meshes": [{"primitives": primitives}],
            "materials": materials, "accessors": accessors, "bufferViews": views, "buffers": [{"byteLength": bin.len()}],
        });
        pack(&json.to_string(), &bin)
    }
}

pub fn linear(color: u32) -> [f32; 3] {
    [16, 8, 0].map(|s| { let c = ((color >> s) & 0xFF) as f32 / 255.0; if c <= 0.04045 { c / 12.92 } else { ((c + 0.055) / 1.055).powf(2.4) } })
}

fn pack(json: &str, bin: &[u8]) -> Vec<u8> {
    let mut j = json.as_bytes().to_vec(); while j.len() % 4 != 0 { j.push(b' ') }
    let mut b = bin.to_vec(); while b.len() % 4 != 0 { b.push(0) }
    let mut out = vec![];
    for v in [0x46546C67u32, 2, (28 + j.len() + b.len()) as u32, j.len() as u32, 0x4E4F534A] { out.extend(v.to_le_bytes()) }
    out.extend(&j);
    for v in [b.len() as u32, 0x004E4942] { out.extend(v.to_le_bytes()) }
    out.extend(&b);
    out
}

/// GLB 2.0 dengan minimal satu mesh dan ukuran yang wajar untuk ponsel.
pub fn usable(file: &std::path::Path) -> bool {
    let Ok(m) = std::fs::metadata(file) else { return false };
    if !(100..=25_000_000).contains(&m.len()) { return false }
    let Ok(b) = std::fs::read(file) else { return false };
    let n = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize;
    b[..8] == *b"glTF\x02\0\0\0" && b.get(20..20 + n).and_then(|j| serde_json::from_slice::<serde_json::Value>(j).ok()).is_some_and(|j| j["meshes"].as_array().is_some_and(|a| !a.is_empty()))
}

/// Bidang bertekstur tanpa pencahayaan untuk teks, foto, dan latar gradasi; teksturnya diganti saat berjalan.
pub fn textured(blend: bool) -> Vec<u8> {
    // PNG 1x1 transparan.
    const PNG: &[u8] = &[137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 31, 21, 196, 137, 0, 0, 0, 13, 73, 68, 65, 84, 120, 156, 99, 0, 1, 0, 0, 5, 0, 1, 13, 10, 45, 180, 0, 0, 0, 0, 73, 69, 78, 68, 174, 66, 96, 130];
    let corners = [(-1f32, -1f32), (1.0, -1.0), (1.0, 1.0), (-1.0, -1.0), (1.0, 1.0), (-1.0, 1.0)];
    let mut bin: Vec<u8> = vec![];
    for (x, y) in corners { for v in [x, y, 0.0] { bin.extend(v.to_le_bytes()) } }
    for (x, y) in corners { for v in [(x + 1.0) / 2.0, (1.0 - y) / 2.0] { bin.extend(v.to_le_bytes()) } }
    bin.extend(PNG);
    pack(&serde_json::json!({
        "asset": {"version": "2.0"}, "extensionsUsed": ["KHR_materials_unlit"], "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"mesh": 0}],
        "meshes": [{"primitives": [{"attributes": {"POSITION": 0, "TEXCOORD_0": 1}, "material": 0}]}],
        "materials": [{"extensions": {"KHR_materials_unlit": {}}, "doubleSided": true, "alphaMode": if blend { "BLEND" } else { "OPAQUE" }, "pbrMetallicRoughness": {"baseColorTexture": {"index": 0}}}],
        "textures": [{"source": 0}], "images": [{"bufferView": 2, "mimeType": "image/png"}],
        "accessors": [{"bufferView": 0, "componentType": 5126, "count": 6, "type": "VEC3", "min": [-1, -1, 0], "max": [1, 1, 0]}, {"bufferView": 1, "componentType": 5126, "count": 6, "type": "VEC2"}],
        "bufferViews": [{"buffer": 0, "byteOffset": 0, "byteLength": 72}, {"buffer": 0, "byteOffset": 72, "byteLength": 48}, {"buffer": 0, "byteOffset": 120, "byteLength": PNG.len()}],
        "buffers": [{"byteLength": 120 + PNG.len()}],
    }).to_string(), &bin)
}

pub fn ground(color: u32) -> Vec<u8> { Mesh::new().at(0.0, -0.25, 0.0).cone(color, 40.0, 0.5, 40.0, 48).glb() }
pub fn stage(color: u32, rim: u32) -> Vec<u8> { Mesh::new().at(0.0, -0.1, 0.0).cone(color, 1.7, 0.24, 1.7, 40).at(0.0, -0.03, 0.0).cone(rim, 1.85, 0.06, 1.85, 40).glb() }

/// Semua properti kira-kira muat dalam kubus 1 satuan; yang berdiri dimulai dari y = 0.
pub fn prop(p: Prop) -> Vec<u8> {
    let mut mesh = Mesh::new(); let m = &mut mesh;
    match p {
        Prop::POHON => { m.at(0.0, 0.2, 0.0).cylinder(0x8A5A3B, 0.08, 0.4).at(0.0, 0.6, 0.0).cone(0x3E9B4F, 0.38, 0.55, 0.1, 9).at(0.0, 0.95, 0.0).cone(0x4DB560, 0.28, 0.5, 0.0, 9); }
        Prop::GEDUNG => {
            m.at(0.0, 0.8, 0.0).boxy(0x5B7DB1, 0.6, 1.6, 0.5).at(0.0, 1.63, 0.0).boxy(0x47628C, 0.66, 0.08, 0.56);
            for r in 0..5 { for c in -1..=1 { m.at(c as f32 * 0.18, 0.3 + r as f32 * 0.27, 0.25).boxy(glow(0xFFE08A), 0.1, 0.14, 0.03); } }
        }
        Prop::RUMAH => {
            m.at(0.0, 0.3, 0.0).boxy(0xF7E3C4, 0.8, 0.6, 0.6).at(0.0, 0.6, 0.0).prism(0xD9503F, &[(-0.5, 0.0), (0.5, 0.0), (0.0, 0.4)], 0.7)
                .at(0.0, 0.2, 0.3).boxy(0x7A4B32, 0.18, 0.4, 0.04).at(0.26, 0.35, 0.3).boxy(0x8FD3F4, 0.16, 0.16, 0.04);
        }
        Prop::KOIN => { m.disc(0xF2B01E, 0.42, 0.1, 24).disc(0xFFD54A, 0.33, 0.14, 24).boxy(0xD98E00, 0.08, 0.36, 0.18); }
        Prop::ROKET => {
            m.at(0.0, 0.05, 0.0).lathe(0xF5F5F5, &[(0.0, -0.4), (0.16, -0.4), (0.2, -0.05), (0.15, 0.25)], 14).lathe(0xE8423F, &[(0.15, 0.25), (0.08, 0.43), (0.0, 0.52)], 14)
                .at(-0.22, -0.28, 0.0).boxy(0xE8423F, 0.14, 0.26, 0.05).at(0.22, -0.28, 0.0).boxy(0xE8423F, 0.14, 0.26, 0.05)
                .at(0.0, 0.12, 0.17).sphere(0x4FC3F7, 0.07).at(0.0, -0.48, 0.0).cone(glow(0xFF9A2E), 0.02, 0.3, 0.11, 14);
        }
        Prop::PONSEL => {
            m.boxy(0x22262E, 0.5, 0.95, 0.07).at(0.0, 0.02, 0.04).boxy(glow(0x4AA8FF), 0.43, 0.78, 0.02)
                .at(0.0, 0.15, 0.06).boxy(0xFFFFFF, 0.28, 0.2, 0.02).at(0.0, -0.12, 0.06).boxy(0xFFFFFF, 0.28, 0.05, 0.02);
        }
        Prop::HATI => {
            let p: Vec<_> = (0..40).rev().map(|i| { let a = 2.0 * PI * i as f32 / 40.0; let s = a.sin(); (0.028 * 16.0 * s * s * s, 0.028 * (13.0 * a.cos() - 5.0 * (2.0 * a).cos() - 2.0 * (3.0 * a).cos() - (4.0 * a).cos())) }).collect();
            m.prism(0xF0405E, &p, 0.22);
        }
        Prop::BINTANG => { m.prism(glow(0xFFC928), &star(5, 0.48, 0.22), 0.18); }
        Prop::KADO => {
            m.at(0.0, 0.3, 0.0).boxy(0x7B4DE0, 0.6, 0.55, 0.6).at(0.0, 0.6, 0.0).boxy(0x9166F0, 0.68, 0.12, 0.68).at(0.0, 0.34, 0.0).boxy(0xFFD54A, 0.12, 0.66, 0.7)
                .at(-0.1, 0.74, 0.0).tilt(30.0).boxy(0xFFD54A, 0.24, 0.1, 0.1).at(0.1, 0.74, 0.0).tilt(-30.0).boxy(0xFFD54A, 0.24, 0.1, 0.1);
        }
        Prop::BUKU => for (i, c) in [0x2F7DD1, 0xE8583F, 0x2BA876].into_iter().enumerate() {
            let i = i as f32;
            m.at(i * 0.05 - 0.05, 0.08 + i * 0.17, 0.0).boxy(c, 0.75, 0.15, 0.5).at(i * 0.05 + 0.01, 0.08 + i * 0.17, 0.02).boxy(0xFFF8E7, 0.7, 0.1, 0.5);
        },
        Prop::PIALA => {
            m.at(0.0, 0.08, 0.0).boxy(0x5A3A26, 0.42, 0.16, 0.42).at(0.0, 0.28, 0.0).cylinder(0xF2B01E, 0.05, 0.28)
                .at(0.0, 0.62, 0.0).lathe(0xFFC83D, &[(0.0, -0.2), (0.14, -0.18), (0.27, 0.05), (0.3, 0.28), (0.24, 0.28), (0.0, 0.0)], 14)
                .at(-0.34, 0.7, 0.0).boxy(0xF2B01E, 0.06, 0.26, 0.06).at(0.34, 0.7, 0.0).boxy(0xF2B01E, 0.06, 0.26, 0.06);
        }
        Prop::PLANET => { m.ball(0xE98B4A, 0.33, 12).at(0.0, 0.0, 0.0).tilt(18.0).lathe(0xF6D9A8, &[(0.42, -0.01), (0.62, -0.01), (0.62, 0.01), (0.42, 0.01), (0.42, -0.01)], 36); }
        Prop::AWAN => { m.at(-0.25, 0.0, 0.0).sphere(0xFFFFFF, 0.22).at(0.02, 0.08, 0.0).sphere(0xFFFFFF, 0.3).at(0.32, 0.0, 0.0).sphere(0xFFFFFF, 0.2); }
        Prop::GRAFIK_NAIK => {
            for (i, (h, c)) in [(0.25, 0x59C3C3), (0.45, 0x3BA7D9), (0.7, 0x5A7DF0), (1.0, 0x34C77B)].into_iter().enumerate() { m.at(i as f32 * 0.24 - 0.36, h / 2.0, 0.0).boxy(c, 0.18, h, 0.2); }
            m.at(0.42, 1.16, 0.0).prism(glow(0x34E07B), &[(-0.14, -0.08), (0.14, -0.08), (0.0, 0.14)], 0.1);
        }
        Prop::LAMPU_IDE => { m.at(0.0, 0.1, 0.0).ball(glow(0xFFE45C), 0.3, 10).at(0.0, -0.24, 0.0).cylinder(0x9AA3AF, 0.13, 0.2).at(0.0, -0.37, 0.0).cylinder(0x5B6470, 0.09, 0.06); }
        Prop::PETIR => {
            let c = glow(0xFFD21F);
            m.at(0.06, 0.2, 0.0).tilt(-20.0).boxy(c, 0.17, 0.45, 0.14).at(0.0, 0.0, 0.0).boxy(c, 0.36, 0.13, 0.14).at(-0.05, -0.24, 0.0).tilt(-20.0).prism(c, &[(-0.11, 0.24), (0.0, -0.28), (0.11, 0.24)], 0.14);
        }
        Prop::MOBIL => {
            m.at(0.0, 0.27, 0.0).boxy(0xE8423F, 1.0, 0.26, 0.48).at(-0.04, 0.49, 0.0).boxy(0x8FD3F4, 0.52, 0.22, 0.42).at(-0.04, 0.61, 0.0).boxy(0xE8423F, 0.54, 0.05, 0.44);
            for x in [-0.3, 0.3] { for z in [-0.24, 0.24] { m.at(x, 0.14, z).disc(0x22262E, 0.14, 0.1, 16).disc(0xD5DAE1, 0.07, 0.12, 12); } }
        }
        Prop::BURGER => {
            m.at(0.0, 0.1, 0.0).cone(0xD98F45, 0.4, 0.16, 0.43, 14).at(0.0, 0.22, 0.0).cylinder(0x6B3A21, 0.44, 0.12).at(0.0, 0.3, 0.0).boxy(0xFFC83D, 0.72, 0.04, 0.72)
                .at(0.0, 0.35, 0.0).cone(0x58B84B, 0.46, 0.06, 0.46, 9).at(0.0, 0.38, 0.0).lathe(0xE0A050, &[(0.0, 0.0), (0.43, 0.0), (0.42, 0.12), (0.3, 0.26), (0.0, 0.33)], 14);
        }
        Prop::GUNUNG => { m.at(0.0, 0.5, 0.0).cone(0x6D7B8D, 0.8, 1.0, 0.2, 7).at(0.0, 1.1, 0.0).cone(0xFFFFFF, 0.24, 0.32, 0.0, 7); }
        Prop::TANDA_TANYA => {
            for i in 0..9 { let a = PI * (1.0 - i as f32 * 0.165); m.at(0.2 * a.cos(), 0.2 + 0.2 * a.sin(), 0.0).sphere(0x7B4DE0, 0.085); }
            m.at(0.0, -0.06, 0.0).cylinder(0x7B4DE0, 0.08, 0.16).at(0.0, -0.32, 0.0).sphere(0x7B4DE0, 0.1);
        }
    }
    mesh.glb()
}

fn star(points: usize, outer: f32, inner: f32) -> Vec<(f32, f32)> {
    (0..points * 2).map(|i| { let a = PI * i as f32 / points as f32 + PI / 2.0; let r = if i % 2 == 0 { outer } else { inner }; (r * a.cos(), r * a.sin()) }).collect()
}
