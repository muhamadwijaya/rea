//! Pembuat model low-poly. Hasilnya GLB standar sehingga dimuat lewat jalur yang sama dengan maskot.
use crate::model::{Effect, Form, Part, Prop};
use std::f32::consts::PI;

pub type V = [f32; 3];
/// Byte teratas ini menandai warna yang menyala sendiri.
const GLOW: u32 = 0xEE00_0000;
pub const fn glow(rgb: u32) -> u32 { GLOW | (rgb & 0xFF_FFFF) }
/// Dan ini kaca yang tembus pandang.
const GLASS: u32 = 0xDD00_0000;
pub const fn glass(rgb: u32) -> u32 { GLASS | (rgb & 0xFF_FFFF) }

#[derive(Default)]
pub struct Mesh { parts: Vec<(u32, Vec<[f32; 6]>)>, origin: V, tilt: f32, turn: f32, stretch: Option<V> }

impl Mesh {
    pub fn new() -> Mesh { Mesh::default() }
    /// Menempatkan bentuk berikutnya.
    pub fn at(&mut self, x: f32, y: f32, z: f32) -> &mut Self { self.origin = [x, y, z]; self.tilt = 0.0; self.turn = 0.0; self.stretch = None; self }
    /// Memutar bentuk berikutnya terhadap sumbu Z, dalam derajat.
    pub fn tilt(&mut self, deg: f32) -> &mut Self { self.tilt = deg * PI / 180.0; self }
    /// Memutar bentuk berikutnya terhadap sumbu tegak, dalam derajat.
    pub fn turn(&mut self, deg: f32) -> &mut Self { self.turn = deg * PI / 180.0; self }

    /// Menarik bentuk berikutnya, sebelum diputar.
    pub fn stretch(&mut self, x: f32, y: f32, z: f32) -> &mut Self { self.stretch = Some([x, y, z]); self }

    fn place(&self, v: V) -> V {
        let v = self.stretch.map_or(v, |k| [v[0] * k[0], v[1] * k[1], v[2] * k[2]]);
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
    pub fn ring(&mut self, color: u32, r: f32, thick: f32) -> &mut Self {
        let p: Vec<_> = (0..=8).map(|i| { let a = 2.0 * PI * i as f32 / 8.0; (r + thick * a.cos(), thick * a.sin()) }).collect();
        self.lathe(color, &p, 24)
    }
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

    /// Bidang datar cembung yang menghadap ke arah [to].
    pub fn facet(&mut self, color: u32, p: &[V], to: V) -> &mut Self {
        let (u, v) = ([0, 1, 2].map(|k| p[1][k] - p[0][k]), [0, 1, 2].map(|k| p[2][k] - p[0][k]));
        let front = (u[1] * v[2] - u[2] * v[1]) * to[0] + (u[2] * v[0] - u[0] * v[2]) * to[1] + (u[0] * v[1] - u[1] * v[0]) * to[2] > 0.0;
        for i in 1..p.len() - 1 { if front { self.tri(color, p[0], p[i], p[i + 1]) } else { self.tri(color, p[0], p[i + 1], p[i]) } }
        self
    }
    /// Badan tertutup yang merentang di antara penampang-penampang bersudut sama banyak. Arah putaran sudutnya bebas.
    pub fn solid(&mut self, color: u32, rings: &[Vec<V>]) -> &mut Self {
        let n = rings[0].len(); let mut all: Vec<[V; 3]> = vec![];
        for w in rings.windows(2) { for i in 0..n { let k = (i + 1) % n; all.push([w[0][i], w[0][k], w[1][k]]); all.push([w[0][i], w[1][k], w[1][i]]) } }
        for (ring, up) in [(&rings[0], false), (&rings[rings.len() - 1], true)] {
            let c = [0, 1, 2].map(|j| ring.iter().map(|p| p[j]).sum::<f32>() / n as f32);
            for i in 0..n { let (a, b) = (ring[i], ring[(i + 1) % n]); all.push(if up { [c, a, b] } else { [c, b, a] }) }
        }
        // Isi bertanda: bila negatif, semua sisinya menghadap ke dalam dan dibalik.
        let o = all[0][0]; let volume: f32 = all.iter().map(|t| { let [a, b, c] = t.map(|p| [p[0] - o[0], p[1] - o[1], p[2] - o[2]]); a[0] * (b[1] * c[2] - b[2] * c[1]) + a[1] * (b[2] * c[0] - b[0] * c[2]) + a[2] * (b[0] * c[1] - b[1] * c[0]) }).sum();
        for [a, b, c] in all { if volume < 0.0 { self.tri(color, a, c, b) } else { self.tri(color, a, b, c) } }
        self
    }
    /// Papan tegak dari [a] ke [b] di lantai, setebal [thick] ke kiri arahnya; tepi atasnya boleh bergeser ke [c] dan [d].
    #[allow(clippy::too_many_arguments)]
    pub fn slab(&mut self, color: u32, a: (f32, f32), b: (f32, f32), low: f32, c: (f32, f32), d: (f32, f32), high: f32, thick: f32) -> &mut Self {
        let side = |p: (f32, f32), q: (f32, f32), y: f32| { let l = (q.0 - p.0).hypot(q.1 - p.1).max(1e-5); let (nx, nz) = ((q.1 - p.1) / l * thick, -(q.0 - p.0) / l * thick); vec![[p.0, y, p.1], [q.0, y, q.1], [q.0 + nx, y, q.1 + nz], [p.0 + nx, y, p.1 + nz]] };
        let rings = [side(a, b, low), side(c, d, high)]; self.at(0.0, 0.0, 0.0).solid(color, &rings)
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
            if color & 0xFF00_0000 == GLASS { m["alphaMode"] = serde_json::json!("BLEND"); m["pbrMetallicRoughness"] = serde_json::json!({"baseColorFactor": [c[0], c[1], c[2], 0.2], "metallicFactor": 0, "roughnessFactor": 0.15}) }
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

pub fn pack(json: &str, bin: &[u8]) -> Vec<u8> {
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
    if !std::fs::metadata(file).is_ok_and(|m| m.len() <= 52_428_800) { return false }
    std::fs::read(file).is_ok_and(|b| sound(&b))
}
pub fn sound(b: &[u8]) -> bool {
    if b.len() < 100 { return false }
    let n = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize;
    b[..8] == *b"glTF\x02\0\0\0" && b.get(20..20 + n).and_then(|j| serde_json::from_slice::<serde_json::Value>(j).ok()).is_some_and(|j| j["meshes"].as_array().is_some_and(|a| !a.is_empty()))
}

/// Daftar ekstensi glTF yang dipakai berkas ini.
pub fn extensions(file: &std::path::Path) -> Option<serde_json::Value> {
    let b = std::fs::read(file).ok()?;
    let n = u32::from_le_bytes(b.get(12..16)?.try_into().ok()?) as usize;
    let j: serde_json::Value = serde_json::from_slice(b.get(20..20usize.checked_add(n)?)?).ok()?;
    Some(j["extensionsUsed"].clone())
}

/// Batas ukuran posisi yang dipadatkan ditulis ulang sebagai nilai sebenarnya. Filament membacanya mentah, sehingga
/// kotak pembatasnya ribuan kali terlalu besar dan bendanya mengecil sampai hilang.
pub fn true_bounds(b: &[u8]) -> Option<Vec<u8>> {
    let n = u32::from_le_bytes(b.get(12..16)?.try_into().ok()?) as usize; let end = 20usize.checked_add(n)?;
    let mut j: serde_json::Value = serde_json::from_slice(b.get(20..end)?).ok()?;
    let mut changed = false;
    for a in j["accessors"].as_array_mut()? {
        if a["normalized"] != true { continue }
        let full = match a["componentType"].as_i64() { Some(5120) => 127.0, Some(5121) => 255.0, Some(5122) => 32_767.0, Some(5123) => 65_535.0, _ => continue };
        for k in ["min", "max"] { for x in a.get_mut(k).and_then(|v| v.as_array_mut()).into_iter().flatten() { *x = serde_json::json!((x.as_f64()? / full).max(-1.0)); changed = true } }
    }
    if !changed { return None }
    let mut text = serde_json::to_vec(&j).ok()?; while text.len() % 4 != 0 { text.push(b' ') }
    let mut out = b[..8].to_vec();
    out.extend(((20 + text.len() + b.len() - end) as u32).to_le_bytes()); out.extend((text.len() as u32).to_le_bytes()); out.extend(&b[16..20]); out.extend(text); out.extend(&b[end..]);
    Some(out)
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
        "asset": {"version": "2.0"}, "extensionsUsed": ["KHR_materials_unlit", "KHR_texture_transform"], "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"mesh": 0}],
        "meshes": [{"primitives": [{"attributes": {"POSITION": 0, "TEXCOORD_0": 1}, "material": 0}]}],
        "materials": [{"extensions": {"KHR_materials_unlit": {}}, "doubleSided": true, "alphaMode": if blend { "BLEND" } else { "OPAQUE" }, "pbrMetallicRoughness": {"baseColorTexture": {"index": 0, "extensions": {"KHR_texture_transform": {"scale": [1, 1]}}}}}],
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
        Prop::MATAHARI => {
            m.at(0.0, 0.0, 0.0).ball(glow(0xFFB81F), 0.32, 12);
            for i in 0..10 { let a = i as f32 * 36.0; let (s, c) = (a * PI / 180.0).sin_cos(); m.at(-s * 0.44, c * 0.44, 0.0).tilt(a).cone(glow(0xFFD84A), 0.07, 0.16, 0.0, 6); }
        }
        Prop::BULAN => { m.at(0.0, 0.0, 0.0).ball(0xE8E6DC, 0.42, 14); for (x, y, r) in [(-0.14, 0.12, 0.1), (0.15, 0.2, 0.06), (0.08, -0.1, 0.12), (-0.2, -0.16, 0.06)] { let z = (0.42f32 * 0.42 - x * x - y * y).sqrt(); m.at(x, y, z - r * 0.25).ball(0xC2C0B8, r, 6); } }
        Prop::BUMI => {
            m.at(0.0, 0.0, 0.0).ball(0x2F86D6, 0.42, 14);
            for i in 0..16 { let a = i as f32 * 2.4; let y = -0.32 + i as f32 * 0.043; let r = (0.42f32 * 0.42 - y * y).sqrt(); m.at(a.cos() * r * 0.93, y, a.sin() * r * 0.93).ball(0x4DB560, 0.085 + (i % 3) as f32 * 0.025, 5); }
            m.at(0.0, 0.4, 0.0).stretch(1.0, 0.25, 1.0).ball(0xFFFFFF, 0.14, 6);
        }
        Prop::METEOR => { m.at(-0.14, -0.14, 0.0).ball(0x6B4A3A, 0.22, 5); for (i, c) in [0xFF5A1F, 0xFF9A2E, 0xFFD84A].into_iter().enumerate() { m.at(0.1 + i as f32 * 0.04, 0.1 + i as f32 * 0.04, -0.02 + i as f32 * 0.03).tilt(-45.0).cone(glow(c), 0.2 - i as f32 * 0.05, 0.75 - i as f32 * 0.16, 0.0, 9); } }
        Prop::LUBANG_HITAM => { m.at(0.0, 0.0, 0.0).ball(0x050508, 0.24, 12).tilt(16.0).ring(glow(0xFFB04A), 0.33, 0.025).ring(glow(0xFF7A2E), 0.41, 0.03).ring(glow(0xC94A8A), 0.49, 0.02); }
        Prop::SATELIT => { m.at(0.0, 0.0, 0.0).boxy(0xD9DEE7, 0.24, 0.3, 0.24).at(0.0, 0.2, 0.0).cone(0xFFC83D, 0.05, 0.14, 0.14, 12); for s in [-1.0, 1.0] { m.at(s * 0.33, 0.0, 0.0).boxy(0x2F5FD1, 0.36, 0.24, 0.03); for k in 0..3 { m.at(s * (0.22 + k as f32 * 0.11), 0.0, 0.018).boxy(0x8FB8FF, 0.012, 0.24, 0.01); } } }
        Prop::API => { let p = |k: f32| [(0.0, 0.0), (0.2 * k, 0.03 * k), (0.28 * k, 0.24 * k), (0.17 * k, 0.55 * k), (0.06 * k, 0.8 * k), (0.0, 0.95 * k)]; m.at(0.0, 0.0, 0.0).lathe(glow(0xF2451C), &p(1.0), 9).at(0.0, 0.0, 0.14).lathe(glow(0xFF9A2E), &p(0.68), 9).at(0.0, 0.0, 0.24).lathe(glow(0xFFE45C), &p(0.38), 9).at(-0.2, 0.0, 0.05).tilt(12.0).lathe(glow(0xF2451C), &p(0.55), 8).at(0.2, 0.0, 0.05).tilt(-12.0).lathe(glow(0xF2451C), &p(0.6), 8); }
        Prop::AIR => { m.at(0.0, 0.0, 0.0).lathe(0x3FA9F5, &[(0.0, -0.42), (0.17, -0.38), (0.28, -0.22), (0.28, -0.06), (0.18, 0.16), (0.07, 0.36), (0.0, 0.5)], 18).at(-0.1, -0.1, 0.24).stretch(0.6, 1.2, 0.4).ball(0xCFEBFF, 0.07, 6); }
        Prop::OMBAK => for (i, c) in [0x1B6FB8, 0x2F8FDB, 0x5BB8F5].into_iter().enumerate() {
            // Tiga lapis gelombang rapat yang makin ke depan makin rendah, berbuih di puncaknya.
            let z = 0.2 - (2 - i) as f32 * 0.2; let base = (2 - i) as f32 * 0.16;
            for k in 0..14 {
                let x = -0.52 + k as f32 * 0.08; let h = 0.16 + 0.1 * (k as f32 * 0.9 + i as f32 * 1.7).sin();
                m.at(x, (base + h) / 2.0, z).stretch(1.0, (base + h) / 0.16, 1.5).ball(c, 0.08, 7);
                if h > 0.2 { m.at(x, base + h, z + 0.03).ball(0xF2FBFF, 0.045, 5); }
            }
        },
        Prop::ES => { m.at(0.0, 0.32, 0.0).turn(20.0).boxy(0xA9E2FA, 0.6, 0.6, 0.6).at(-0.08, 0.42, 0.12).turn(20.0).boxy(0xE4F8FF, 0.2, 0.2, 0.52).at(0.3, 0.1, 0.32).turn(-12.0).boxy(0xBFEBFC, 0.22, 0.2, 0.22); }
        Prop::GUNUNG_API => {
            m.at(0.0, 0.35, 0.0).cone(0x6B4A3F, 0.52, 0.7, 0.16, 9).at(0.0, 0.71, 0.0).cone(glow(0xFF6A1F), 0.17, 0.05, 0.13, 9).at(0.0, 0.88, 0.0).cone(glow(0xFFA02E), 0.05, 0.34, 0.13, 8);
            for (x, y, z, h) in [(0.18, 0.5, 0.17, 0.4), (-0.2, 0.42, 0.22, 0.5), (0.02, 0.38, 0.34, 0.5)] { m.at(x, y, z).tilt(x * 100.0).boxy(glow(0xFF5A1F), 0.06, h, 0.05); }
        }
        Prop::PELANGI => for (i, c) in [0xE8423F, 0xFF9A2E, 0xFFD84A, 0x4DB560, 0x3FA9F5, 0x7B4DE0].into_iter().enumerate() { let r = 0.5 - i as f32 * 0.05; for k in 0..18 { let a = PI * (k as f32 + 0.5) / 18.0; m.at(r * a.cos(), r * a.sin(), 0.0).tilt(a * 180.0 / PI).boxy(c, 0.052, r * PI / 18.0 * 1.12, 0.09); } },
        Prop::BUNGA => { m.at(0.0, 0.28, 0.0).cylinder(0x4DA050, 0.025, 0.56).at(0.12, 0.24, 0.0).tilt(-40.0).stretch(0.5, 1.4, 0.3).ball(0x5BBF5E, 0.1, 6); for i in 0..7 { let a = i as f32 * 2.0 * PI / 7.0; m.at(0.19 * a.cos(), 0.72 + 0.19 * a.sin(), 0.0).stretch(1.0, 1.0, 0.45).ball(0xF25F8E, 0.12, 6); } m.at(0.0, 0.72, 0.05).ball(0xFFC83D, 0.11, 7); }
        Prop::DAUN => { m.at(0.0, 0.0, 0.0).tilt(-25.0).stretch(0.55, 1.25, 0.14).ball(0x4DB560, 0.36, 9).at(0.0, -0.02, 0.05).tilt(-25.0).boxy(0x2E8B46, 0.025, 0.9, 0.03); for k in 0..4 { let y = -0.2 + k as f32 * 0.14; for s in [-1.0, 1.0] { m.at(0.42 * y + s * 0.07, y + 0.03, 0.052).tilt(-25.0 - s * 45.0).boxy(0x2E8B46, 0.014, 0.17, 0.02); } } }
        Prop::KRISTAL => for (x, z, h, a, c) in [(0.0, 0.0, 0.9, 0.0, 0x9A6BFF), (-0.2, 0.08, 0.6, 18.0, 0x6BC8FF), (0.21, 0.05, 0.65, -16.0, 0xD87BFF), (0.06, 0.2, 0.4, -6.0, 0x8FE3FF)] { m.at(x, 0.0, z).tilt(a).lathe(c, &[(0.0, 0.0), (h * 0.14, 0.02), (h * 0.18, h * 0.7), (0.0, h)], 6); },
        Prop::KUCING | Prop::ANJING => {
            let cat = p == Prop::KUCING; let (fur, light, dark) = if cat { (0xF29A3F, 0xFFE3BF, 0xC4701F) } else { (0xB9794A, 0xF2DEC4, 0x6B4226) };
            m.at(0.0, 0.3, -0.08).stretch(0.85, 1.0, 1.25).ball(fur, 0.24, 9).at(0.0, 0.66, 0.12).stretch(1.1, 0.95, 0.95).ball(fur, 0.24, 10).at(0.0, 0.59, 0.31).stretch(1.1, 0.8, if cat { 0.7 } else { 1.3 }).ball(light, 0.1, 7).at(0.0, 0.63, if cat { 0.38 } else { 0.45 }).ball(0x2B2330, 0.032, 5);
            for s in [-1.0, 1.0] {
                m.at(s * 0.1, 0.72, 0.32).ball(0x20242E, 0.04, 6).at(s * 0.09, 0.735, 0.352).ball(0xFFFFFF, 0.014, 4).at(s * 0.13, 0.07, 0.16).ball(light, 0.08, 6).at(s * 0.15, 0.07, -0.22).ball(light, 0.08, 6).at(s * 0.13, 0.16, 0.14).cylinder(fur, 0.06, 0.2);
                if cat { m.at(s * 0.15, 0.9, 0.1).tilt(-s * 14.0).cone(fur, 0.09, 0.2, 0.0, 5); for k in 0..2 { m.at(s * 0.2, 0.585 + k as f32 * 0.04, 0.33).tilt(s * (k as f32 * 14.0 - 7.0)).boxy(0xFFFFFF, 0.16, 0.008, 0.008); } } else { m.at(s * 0.24, 0.66, 0.08).tilt(s * 14.0).stretch(0.4, 1.3, 0.8).ball(dark, 0.14, 6); }
            }
            for k in 0..5 { let a = k as f32 * 0.32; m.at(0.1 + a.sin() * 0.16, 0.34 + k as f32 * 0.09, -0.38 - a.cos() * 0.03).ball(if k == 4 { light } else { fur }, 0.05, 5); }
        }
        Prop::IKAN => { m.at(0.0, 0.0, 0.0).stretch(1.4, 0.9, 0.55).ball(0xFF8A2E, 0.28, 10).at(-0.14, 0.0, 0.0).stretch(0.16, 0.86, 0.6).ball(0xFFFFFF, 0.28, 8).at(0.45, 0.0, 0.0).prism(0xF2661C, &[(-0.1, 0.0), (0.16, -0.2), (0.09, 0.0), (0.16, 0.2)], 0.04).at(0.02, 0.27, 0.0).prism(0xF2661C, &[(-0.14, -0.04), (0.16, -0.04), (0.1, 0.12)], 0.04); for s in [-1.0, 1.0] { m.at(-0.27, 0.06, s * 0.1).ball(0xFFFFFF, 0.055, 6).at(-0.3, 0.06, s * 0.13).ball(0x20242E, 0.03, 5); } }
        Prop::BURUNG => { m.at(0.0, 0.0, 0.0).stretch(1.25, 1.0, 0.95).ball(0x3FA9F5, 0.2, 9).at(-0.2, 0.15, 0.0).ball(0x3FA9F5, 0.14, 8).at(-0.37, 0.14, 0.0).tilt(90.0).cone(0xFFB02E, 0.045, 0.13, 0.0, 6).at(-0.02, -0.06, 0.0).stretch(1.0, 0.8, 0.9).ball(0xF2FBFF, 0.18, 7).at(0.3, 0.05, 0.0).tilt(18.0).boxy(0x1B6FB8, 0.26, 0.03, 0.14); for s in [-1.0, 1.0] { m.at(0.03, 0.1, s * 0.3).stretch(0.55, 0.15, 1.3).ball(0x1B6FB8, 0.22, 7).at(-0.27, 0.19, s * 0.09).ball(0x20242E, 0.028, 5); } }
        Prop::LEBAH => { for k in 0..5 { let x = -0.2 + k as f32 * 0.1; let r = (0.25f32 * 0.25 - x * x * 0.8).sqrt(); m.at(x, 0.0, 0.0).tilt(90.0).cylinder(if k % 2 == 0 { 0xFFC928 } else { 0x2B2330 }, r, 0.1); } m.at(-0.33, 0.03, 0.0).ball(0x2B2330, 0.14, 7).at(0.34, 0.0, 0.0).tilt(-90.0).cone(0x2B2330, 0.06, 0.16, 0.0, 6); for s in [-1.0, 1.0] { m.at(0.02, 0.3, s * 0.13).tilt(-12.0).stretch(0.7, 1.2, 0.18).ball(0xDDF3FF, 0.2, 7).at(-0.42, 0.07, s * 0.08).ball(0xFFFFFF, 0.04, 5).at(-0.4, 0.2, s * 0.06).tilt(18.0).cylinder(0x2B2330, 0.012, 0.16); } }
        Prop::GAJAH => {
            let c = 0x8FA3B8; m.at(0.08, 0.42, 0.0).stretch(1.25, 1.0, 1.0).ball(c, 0.27, 10).at(-0.3, 0.56, 0.0).ball(c, 0.2, 9);
            for (x, z) in [(-0.1, -0.14), (-0.1, 0.14), (0.28, -0.14), (0.28, 0.14)] { m.at(x, 0.12, z).cylinder(0x7B8FA6, 0.085, 0.26); }
            for k in 0..6 { m.at(-0.46 - (k as f32 * 0.5).sin() * 0.06, 0.52 - k as f32 * 0.07, 0.0).ball(c, 0.07 - k as f32 * 0.005, 6); }
            for s in [-1.0, 1.0] { m.at(-0.22, 0.6, s * 0.23).stretch(0.9, 1.1, 0.25).ball(0xA9BBCD, 0.18, 7).at(-0.43, 0.63, s * 0.11).ball(0x20242E, 0.027, 5).at(-0.45, 0.44, s * 0.09).tilt(-60.0).cone(0xFFF8E7, 0.0, 0.17, 0.028, 6); }
        }
        Prop::DINOSAURUS => {
            let (c, b) = (0x5BB55E, 0xD8F0A8); m.at(0.05, 0.42, 0.0).tilt(18.0).stretch(1.0, 1.25, 0.85).ball(c, 0.24, 9).at(-0.03, 0.42, 0.0).stretch(0.8, 1.2, 0.7).ball(b, 0.22, 8).at(-0.14, 0.84, 0.0).stretch(1.35, 0.95, 0.9).ball(c, 0.17, 9).at(-0.3, 0.76, 0.0).boxy(b, 0.16, 0.04, 0.18);
            for k in 0..6 { m.at(0.24 + k as f32 * 0.08, 0.27 - k as f32 * 0.03, 0.0).ball(c, 0.14 - k as f32 * 0.02, 6); }
            for k in 0..6 { m.at(0.06 + k as f32 * 0.07, 0.94 - k as f32 * 0.115, 0.0).tilt(-35.0 - k as f32 * 6.0).cone(0xF29A3F, 0.05, 0.12, 0.0, 4); }
            for s in [-1.0, 1.0] { m.at(0.06, 0.13, s * 0.14).cylinder(0x4DA050, 0.08, 0.26).at(0.0, 0.03, s * 0.14).boxy(0x4DA050, 0.22, 0.06, 0.13).at(-0.2, 0.5, s * 0.14).tilt(60.0).cylinder(0x4DA050, 0.03, 0.16).at(-0.22, 0.91, s * 0.12).ball(0xFFFFFF, 0.045, 6).at(-0.25, 0.91, s * 0.145).ball(0x20242E, 0.026, 5); }
        }
        Prop::ORANG => { m.at(0.0, 0.8, 0.0).ball(0xE8B08A, 0.15, 9).at(0.0, 0.87, -0.02).stretch(1.05, 0.75, 1.05).ball(0x3A2A20, 0.155, 8).at(0.0, 0.45, 0.0).cone(0x2F7DD1, 0.15, 0.38, 0.17, 12); for s in [-1.0, 1.0] { m.at(s * 0.08, 0.13, 0.0).cylinder(0x2B3140, 0.06, 0.28).at(s * 0.08, 0.02, 0.04).boxy(0xF5F5F5, 0.1, 0.05, 0.18).at(s * 0.22, 0.46, 0.0).tilt(s * 16.0).cylinder(0x2F7DD1, 0.045, 0.32).at(s * 0.265, 0.29, 0.0).ball(0xE8B08A, 0.05, 6).at(s * 0.055, 0.8, 0.14).ball(0x20242E, 0.02, 5); } }
        Prop::OTAK => { for s in [-1.0f32, 1.0] { m.at(s * 0.16, 0.05, 0.0).stretch(0.75, 0.9, 1.15).ball(0xF08CA6, 0.3, 9); for i in 0..11 { let a = i as f32 * 1.9; let y = 0.9 - i as f32 * 0.15; let r = (1.0 - y * y).max(0.0).sqrt(); m.at(s * 0.16 + a.cos() * r * 0.19, 0.05 + y * 0.24, a.sin() * r * 0.3).ball(if i % 2 == 0 { 0xF7A8BC } else { 0xE8728F }, 0.09, 6); } } m.at(0.0, -0.26, -0.1).cylinder(0xE8728F, 0.07, 0.2); }
        Prop::MATA => { m.at(0.0, 0.0, 0.0).ball(0xFFFFFF, 0.4, 14).at(0.0, 0.0, 0.345).stretch(1.0, 1.0, 0.35).ball(0x2F86D6, 0.19, 10).at(0.0, 0.0, 0.395).stretch(1.0, 1.0, 0.3).ball(0x10131A, 0.1, 8).at(0.06, 0.07, 0.425).ball(0xFFFFFF, 0.03, 5); }
        Prop::GIGI => { m.at(0.0, 0.14, 0.0).stretch(1.1, 0.85, 0.85).ball(0xFDFDFB, 0.32, 10); for (x, z) in [(-0.17, 0.09), (0.17, 0.09), (-0.17, -0.09), (0.17, -0.09)] { m.at(x * 0.95, -0.2, z).cone(0xF3F0E6, 0.05, 0.42, 0.13, 9).at(x * 0.9, 0.36, z).ball(0xFFFFFF, 0.12, 6); } m.at(-0.13, 0.2, 0.24).stretch(0.7, 1.3, 0.4).ball(glow(0xFFFFFF), 0.05, 5); }
        Prop::TULANG => { m.at(0.0, 0.0, 0.0).tilt(-45.0).cylinder(0xF5EFDF, 0.075, 0.62); for s in [-1.0, 1.0] { for (x, y) in [(0.27, 0.17), (0.17, 0.27)] { m.at(s * x, s * y, 0.0).ball(0xF5EFDF, 0.11, 8); } } }
        Prop::VIRUS => { m.at(0.0, 0.0, 0.0).ball(0x6BBF4A, 0.27, 9); for i in 0..20 { let y = 1.0 - 2.0 * (i as f32 + 0.5) / 20.0; let r = (1.0 - y * y).sqrt(); let a = i as f32 * 2.4; let (x, z) = (a.cos() * r, a.sin() * r); m.at(x * 0.32, y * 0.32, z * 0.32).ball(0x4A8F33, 0.035, 4).at(x * 0.4, y * 0.4, z * 0.4).ball(0xF2553F, 0.05, 5); } }
        Prop::DNA => for i in 0..13 { let a = i as f32 * 0.52; let y = i as f32 * 0.078 - 0.47; let (s, c) = a.sin_cos(); m.at(c * 0.2, y, s * 0.2).ball(0xE8423F, 0.055, 6).at(-c * 0.2, y, -s * 0.2).ball(0x2F7DD1, 0.055, 6).at(0.0, y, 0.0).turn(-a * 180.0 / PI).boxy(if i % 2 == 0 { 0xFFD84A } else { 0x4DB560 }, 0.38, 0.025, 0.025); },
        Prop::ATOM => { for (i, (x, y, z)) in [(0.0, 0.06, 0.05), (0.07, -0.03, 0.05), (-0.07, -0.03, 0.05), (0.0, 0.02, -0.07)].into_iter().enumerate() { m.at(x, y, z).ball(if i % 2 == 0 { 0xE8423F } else { 0xFFC83D }, 0.085, 7); } for (k, a) in [0.0f32, 60.0, 120.0].into_iter().enumerate() { let (s, c) = (a * PI / 180.0).sin_cos(); for i in 0..28 { let q = i as f32 * 2.0 * PI / 28.0; let (x, y) = (0.46 * q.cos(), 0.17 * q.sin()); m.at(x * c - y * s, x * s + y * c, 0.1 * q.sin()).ball(0x5A7DF0, 0.016, 4); } let q = k as f32 * 2.1; let (x, y) = (0.46 * q.cos(), 0.17 * q.sin()); m.at(x * c - y * s, x * s + y * c, 0.1 * q.sin()).ball(glow(0x4FE0FF), 0.05, 7); } }
        Prop::JAM => {
            m.at(0.0, 0.0, 0.0).disc(0xE8423F, 0.44, 0.14, 28).disc(0xFFFFFF, 0.37, 0.16, 28);
            for i in 0..12 { let a = i as f32 * PI / 6.0; m.at(a.sin() * 0.31, a.cos() * 0.31, 0.085).tilt(-(i as f32) * 30.0).boxy(0x2B3140, 0.02, if i % 3 == 0 { 0.08 } else { 0.04 }, 0.01); }
            m.at(0.05, 0.06, 0.095).tilt(-40.0).boxy(0x1B2130, 0.035, 0.19, 0.02).at(-0.04, 0.1, 0.1).tilt(20.0).boxy(0x1B2130, 0.025, 0.27, 0.02).at(0.0, 0.0, 0.1).disc(0xE8423F, 0.03, 0.03, 10);
            for s in [-1.0, 1.0] { m.at(s * 0.27, 0.42, 0.0).ball(0xFFC83D, 0.1, 7).at(s * 0.22, -0.44, 0.0).tilt(s * 24.0).cylinder(0x2B3140, 0.035, 0.14); }
        }
        Prop::JAM_PASIR => { for y in [0.05, 0.95] { m.at(0.0, y, 0.0).cylinder(0x8A5A3B, 0.28, 0.08); } for k in 0..3 { let a = k as f32 * 2.094 + 0.5; m.at(a.cos() * 0.24, 0.5, a.sin() * 0.24).cylinder(0xC98F5A, 0.022, 0.86); } m.at(0.0, 0.5, 0.0).lathe(0xD5F0FA, &[(0.2, -0.41), (0.19, -0.26), (0.03, 0.0), (0.19, 0.26), (0.2, 0.41)], 16).at(0.0, 0.19, 0.0).cone(0xF2B84A, 0.21, 0.2, 0.04, 14).at(0.0, 0.66, 0.0).cone(0xF2B84A, 0.05, 0.16, 0.205, 14); }
        Prop::KOMPUTER => { m.at(0.0, 0.52, 0.0).boxy(0x20242E, 0.95, 0.6, 0.06).at(0.0, 0.53, 0.035).boxy(glow(0x1E3A6B), 0.87, 0.5, 0.01).at(0.0, 0.14, -0.03).boxy(0x5B6470, 0.08, 0.2, 0.05).at(0.0, 0.03, 0.0).boxy(0x5B6470, 0.34, 0.04, 0.22).at(0.0, 0.02, 0.33).boxy(0xF5F5F5, 0.66, 0.04, 0.2); for (i, (w, c)) in [(0.5, 0x4FE0A0), (0.34, 0xFFD84A), (0.6, 0x8FB8FF), (0.42, 0x4FE0A0), (0.25, 0xFF7A9A)].into_iter().enumerate() { m.at(-0.38 + w / 2.0, 0.7 - i as f32 * 0.085, 0.045).boxy(glow(c), w, 0.03, 0.01); } }
        Prop::KAMERA => { m.at(0.0, 0.3, 0.0).boxy(0x2B3140, 0.8, 0.5, 0.26).at(0.0, 0.58, 0.0).boxy(0x3A4152, 0.28, 0.1, 0.2).at(0.0, 0.3, 0.17).disc(0x5B6470, 0.2, 0.14, 20).disc(0x10131A, 0.15, 0.2, 20).disc(0x4F7DF0, 0.08, 0.23, 14).at(0.29, 0.45, 0.14).boxy(glow(0xFFF3D6), 0.12, 0.08, 0.03).at(-0.28, 0.57, 0.0).cylinder(0xE8423F, 0.05, 0.05); }
        Prop::TELEVISI => { m.at(0.0, 0.42, 0.0).boxy(0xC98F5A, 0.95, 0.7, 0.4).at(-0.1, 0.43, 0.2).boxy(glow(0x8FD3F4), 0.62, 0.52, 0.03).at(0.34, 0.57, 0.21).disc(0x2B3140, 0.05, 0.05, 12).at(0.34, 0.42, 0.21).disc(0x2B3140, 0.05, 0.05, 12); for s in [-1.0, 1.0] { m.at(s * 0.14, 0.9, 0.0).tilt(-s * 30.0).cylinder(0x5B6470, 0.015, 0.35).at(s * 0.32, 0.03, 0.0).cylinder(0x7A4B2A, 0.03, 0.1); } }
        Prop::SPEAKER => { m.at(0.0, 0.48, 0.0).boxy(0x2B3140, 0.55, 0.96, 0.4); for (y, r) in [(0.3, 0.2), (0.72, 0.12)] { m.at(0.0, y, 0.2).disc(0x5B6470, r, 0.04, 20).disc(0x10131A, r * 0.82, 0.06, 20).at(0.0, y, 0.22).ball(0xFFC83D, r * 0.35, 6); } }
        Prop::MIKROFON => { m.at(0.0, 0.78, 0.0).ball(0xB9C0CB, 0.17, 9).at(0.0, 0.66, 0.0).cylinder(0xE8423F, 0.165, 0.05).at(0.0, 0.42, 0.0).cone(0x2B3140, 0.07, 0.46, 0.13, 14).at(0.0, 0.12, 0.0).cylinder(0x5B6470, 0.03, 0.2).at(0.0, 0.03, 0.0).cylinder(0x2B3140, 0.22, 0.05); }
        Prop::GITAR => { m.at(0.0, 0.24, 0.0).stretch(1.0, 0.85, 1.0).disc(0xD9843B, 0.27, 0.12, 22).at(0.0, 0.5, 0.0).disc(0xD9843B, 0.19, 0.12, 20).at(0.0, 0.4, 0.062).disc(0x3A2418, 0.08, 0.01, 14).at(0.0, 0.8, 0.05).boxy(0x5A3A26, 0.07, 0.5, 0.05).at(0.0, 1.08, 0.04).boxy(0x3A2418, 0.13, 0.15, 0.05).at(0.0, 0.18, 0.07).boxy(0x3A2418, 0.17, 0.035, 0.03); for k in 0..4 { m.at(-0.024 + k as f32 * 0.016, 0.62, 0.085).boxy(0xF5F5F5, 0.004, 0.88, 0.004); } }
        Prop::KUNCI => { for i in 0..14 { let a = i as f32 * 2.0 * PI / 14.0; m.at(-0.27 + 0.16 * a.cos(), 0.16 * a.sin(), 0.0).ball(0xFFC83D, 0.055, 6); } m.at(0.14, 0.0, 0.0).boxy(0xFFC83D, 0.56, 0.08, 0.08).at(0.26, -0.1, 0.0).boxy(0xF2B01E, 0.07, 0.15, 0.07).at(0.38, -0.08, 0.0).boxy(0xF2B01E, 0.07, 0.12, 0.07); }
        Prop::GEMBOK => { m.at(0.0, 0.3, 0.0).boxy(0xFFC83D, 0.62, 0.52, 0.26).at(0.0, 0.33, 0.13).disc(0x3A2A20, 0.07, 0.03, 14).at(0.0, 0.23, 0.13).boxy(0x3A2A20, 0.05, 0.16, 0.03); for i in 0..=12 { let a = PI * i as f32 / 12.0; m.at(0.2 * a.cos(), 0.68 + 0.2 * a.sin(), 0.0).ball(0x9AA3AF, 0.05, 6); } for s in [-1.0, 1.0] { m.at(s * 0.2, 0.6, 0.0).cylinder(0x9AA3AF, 0.05, 0.18); } }
        Prop::UANG => { for k in 0..5 { m.at((k % 2) as f32 * 0.03, 0.05 + k as f32 * 0.085, 0.0).turn(k as f32 * 5.0 - 10.0).boxy(if k % 2 == 0 { 0x4DB57A } else { 0x3E9B66 }, 0.86, 0.07, 0.44).at((k % 2) as f32 * 0.03, 0.05 + k as f32 * 0.085, 0.0).turn(k as f32 * 5.0 - 10.0).boxy(0xF5EFDF, 0.14, 0.075, 0.45); } m.at(0.28, 0.62, 0.05).turn(30.0).disc(0xF2B01E, 0.17, 0.06, 20).disc(0xFFD54A, 0.13, 0.08, 20); }
        Prop::BOLA => { m.at(0.0, 0.4, 0.0).ball(0xFFFFFF, 0.4, 14); for i in 0..12 { let y = 1.0 - 2.0 * (i as f32 + 0.5) / 12.0; let r = (1.0 - y * y).sqrt(); let a = i as f32 * 2.4; m.at(a.cos() * r * 0.32, 0.4 + y * 0.32, a.sin() * r * 0.32).ball(0x20242E, 0.1, 5); } }
        Prop::BALON => for (x, y, c) in [(-0.2, 0.62, 0xE8423F), (0.2, 0.68, 0x3FA9F5), (0.0, 0.84, 0xFFC928)] { m.at(x, y, 0.0).stretch(1.0, 1.2, 1.0).ball(c, 0.19, 10).at(x, y - 0.24, 0.0).cone(c, 0.05, 0.06, 0.0, 6).at(x * 0.55, y / 2.0 - 0.14, 0.0).tilt(-x * 70.0).cylinder(0xF5F5F5, 0.007, y - 0.26); },
        Prop::KEMBANG_API => for i in 0..26 { let y = 1.0 - 2.0 * (i as f32 + 0.5) / 26.0; let r = (1.0 - y * y).sqrt(); let a = i as f32 * 2.4; let c = glow([0xFF5A8A, 0x4FC3F7, 0xFFD84A, 0x8AF07A][i % 4]); for k in 0..4 { let d = 0.14 + k as f32 * 0.11; m.at(a.cos() * r * d, y * d, a.sin() * r * d).ball(c, 0.018 + k as f32 * 0.006, 4); } },
        Prop::LAMPION => { m.at(0.0, 0.0, 0.0).stretch(1.0, 0.85, 1.0).ball(glow(0xE8332E), 0.36, 10); for s in [-1.0, 1.0] { m.at(0.0, s * 0.3, 0.0).cylinder(0xFFC83D, 0.17, 0.06); } for k in 0..5 { m.at(-0.08 + k as f32 * 0.04, -0.44, 0.0).cylinder(0xFFC83D, 0.012, 0.2); } m.at(0.0, 0.42, 0.0).cylinder(0x8A5A3B, 0.015, 0.2); }
        Prop::PAYUNG => { for k in 0..8 { let a = k as f32 * PI / 4.0; let b = a + PI / 4.0; let c = if k % 2 == 0 { 0xE8423F } else { 0xFFF4E0 }; m.at(0.0, 0.62, 0.0); let e = |q: f32, r: f32, y: f32| [q.cos() * r, y, q.sin() * r]; let (p1, p2, q1, q2, top) = (e(a, 0.5, 0.0), e(b, 0.5, 0.0), e(a, 0.3, 0.24), e(b, 0.3, 0.24), [0.0, 0.36, 0.0]); m.quad(c, p2, p1, q1, q2); m.tri(c, q2, q1, top); m.quad(c, p1, p2, q2, q1); m.tri(c, q1, q2, top); } m.at(0.0, 0.5, 0.0).cylinder(0x5A3A26, 0.018, 0.96).at(0.05, 0.04, 0.0).ball(0x5A3A26, 0.05, 6); }
        Prop::PINTU => { m.at(0.0, 0.52, -0.02).boxy(0x7A4B2A, 0.66, 1.04, 0.08).at(0.0, 0.5, 0.02).boxy(0xC98F5A, 0.54, 0.98, 0.08); for y in [0.27, 0.72] { m.at(0.0, y, 0.065).boxy(0xE2B07C, 0.38, 0.34, 0.02); } m.at(0.2, 0.5, 0.09).ball(0xFFC83D, 0.04, 6); }
        Prop::CERMIN => { m.at(0.0, 0.58, 0.0).stretch(0.75, 1.0, 1.0).disc(0xD9A03B, 0.45, 0.07, 28).disc(0xDDF3FF, 0.38, 0.09, 28).at(-0.08, 0.68, 0.05).tilt(-30.0).boxy(glow(0xFFFFFF), 0.04, 0.34, 0.01).at(0.02, 0.6, 0.05).tilt(-30.0).boxy(glow(0xFFFFFF), 0.02, 0.26, 0.01).at(0.0, 0.05, 0.0).boxy(0xD9A03B, 0.4, 0.1, 0.24); }
        Prop::TEKO => { m.at(0.0, 0.28, 0.0).lathe(0x3BA7A0, &[(0.0, -0.26), (0.22, -0.26), (0.31, -0.06), (0.26, 0.14), (0.12, 0.24), (0.0, 0.24)], 18).at(0.0, 0.56, 0.0).ball(0xFFC83D, 0.05, 6).at(-0.36, 0.34, 0.0).tilt(38.0).cone(0x3BA7A0, 0.09, 0.32, 0.04, 9); for i in 0..9 { let a = -1.3 + i as f32 * 0.33; m.at(0.28 + 0.15 * a.cos(), 0.31 + 0.17 * a.sin(), 0.0).ball(0x33938D, 0.035, 5); } }
        Prop::BOTOL => { m.at(0.0, 0.45, 0.0).lathe(0x7FD0F0, &[(0.0, -0.45), (0.19, -0.45), (0.2, 0.15), (0.08, 0.33), (0.08, 0.44)], 16).at(0.0, 0.92, 0.0).cylinder(0x2F7DD1, 0.095, 0.09).at(0.0, 0.36, 0.0).cylinder(0xFFFFFF, 0.207, 0.22); }
        Prop::PESAWAT => { m.at(0.0, 0.0, 0.0).tilt(90.0).lathe(0xF5F7FA, &[(0.0, -0.5), (0.05, -0.45), (0.11, -0.2), (0.11, 0.25), (0.07, 0.42), (0.0, 0.5)], 14).at(-0.33, 0.07, 0.0).boxy(0x4FA8F0, 0.12, 0.05, 0.12).at(0.42, 0.17, 0.0).tilt(-18.0).boxy(0xE8423F, 0.14, 0.24, 0.025); for s in [-1.0, 1.0] { m.at(0.04, -0.02, s * 0.33).turn(s * 22.0).boxy(0xD5DAE1, 0.2, 0.025, 0.52).at(0.4, 0.05, s * 0.14).turn(s * 22.0).boxy(0xE8423F, 0.12, 0.02, 0.22).at(-0.04, -0.08, s * 0.27).tilt(90.0).cylinder(0x5B6470, 0.045, 0.16); } }
        Prop::KAPAL => { m.at(0.0, 0.16, 0.0).prism(0xB5463A, &[(-0.34, -0.14), (0.34, -0.14), (0.5, 0.12), (-0.5, 0.12)], 0.34).at(0.0, 0.3, 0.0).boxy(0xF7E3C4, 0.84, 0.05, 0.3).at(0.02, 0.66, 0.0).cylinder(0x7A4B2A, 0.022, 0.72).at(0.05, 0.62, 0.0).prism(0xFFFFFF, &[(0.0, -0.24), (0.36, -0.24), (0.0, 0.32)], 0.02).at(-0.02, 0.6, 0.0).prism(0xFFF4E0, &[(0.0, -0.22), (0.0, 0.24), (-0.28, -0.22)], 0.02).at(0.09, 1.0, 0.0).boxy(0xE8423F, 0.14, 0.07, 0.01); }
        Prop::KERETA => { m.at(-0.12, 0.36, 0.0).tilt(90.0).cylinder(0x2F7DD1, 0.17, 0.62).at(0.28, 0.43, 0.0).boxy(0xE8423F, 0.32, 0.5, 0.4).at(0.28, 0.71, 0.0).boxy(0x2B3140, 0.4, 0.06, 0.46).at(0.28, 0.54, 0.0).boxy(0x8FD3F4, 0.2, 0.16, 0.42).at(-0.32, 0.6, 0.0).cone(0x2B3140, 0.05, 0.2, 0.08, 10).at(0.0, 0.16, 0.0).boxy(0x2B3140, 0.9, 0.08, 0.32).at(-0.44, 0.36, 0.0).tilt(90.0).cylinder(0xFFC83D, 0.1, 0.05); for x in [-0.3, 0.0, 0.3] { for z in [-0.17, 0.17] { m.at(x, 0.11, z).disc(0xE8583F, 0.11, 0.05, 14).disc(0xFFC83D, 0.04, 0.07, 10); } } }
        Prop::SEPEDA => { for x in [-0.32, 0.32] { for i in 0..22 { let a = i as f32 * 2.0 * PI / 22.0; m.at(x + 0.21 * a.cos(), 0.23 + 0.21 * a.sin(), 0.0).ball(0x2B3140, 0.027, 4); } for k in 0..4 { m.at(x, 0.23, 0.0).tilt(k as f32 * 45.0).cylinder(0xB9C0CB, 0.006, 0.4); } } let mut bar = |x1: f32, y1: f32, x2: f32, y2: f32, c: u32| { let (dx, dy) = (x2 - x1, y2 - y1); m.at((x1 + x2) / 2.0, (y1 + y2) / 2.0, 0.0).tilt(-dx.atan2(dy) * 180.0 / PI).cylinder(c, 0.022, (dx * dx + dy * dy).sqrt()); }; for (a, b, c, d) in [(-0.32, 0.23, -0.2, 0.62), (-0.23, 0.5, 0.12, 0.5), (-0.2, 0.52, 0.02, 0.22), (0.02, 0.22, 0.14, 0.58), (0.02, 0.22, 0.32, 0.23), (0.12, 0.5, 0.32, 0.23)] { bar(a, b, c, d, 0xE8423F) } m.at(-0.21, 0.64, 0.0).boxy(0x2B3140, 0.05, 0.03, 0.32).at(0.15, 0.6, 0.0).boxy(0x2B3140, 0.2, 0.05, 0.1); }
        Prop::PIZZA => { m.at(0.0, 0.0, 0.0).tilt(8.0).prism(0xFFD05A, &[(-0.36, 0.36), (0.0, -0.46), (0.36, 0.36)], 0.09).at(-0.05, 0.38, 0.0).tilt(98.0).cylinder(0xD98F45, 0.075, 0.76); for (x, y) in [(-0.13, 0.2), (0.12, 0.12), (-0.03, -0.1), (0.17, 0.28)] { m.at(x, y, 0.05).disc(0xD9402E, 0.075, 0.04, 12); } for (x, y) in [(0.02, 0.27), (-0.12, 0.04), (0.06, -0.02)] { m.at(x, y, 0.05).tilt(40.0).boxy(0x4DB560, 0.08, 0.03, 0.04); } }
        Prop::KOPI => { m.at(0.0, 0.03, 0.0).cone(0xFFFFFF, 0.3, 0.05, 0.42, 22).at(0.0, 0.26, 0.0).cone(0xFFFFFF, 0.16, 0.4, 0.27, 18).at(0.0, 0.462, 0.0).cylinder(0x5A3420, 0.235, 0.01); for i in 0..8 { let a = -1.3 + i as f32 * 0.37; m.at(0.25 + 0.12 * a.cos(), 0.28 + 0.12 * a.sin(), 0.0).ball(0xFFFFFF, 0.034, 5); } for (x, k) in [(-0.08, 0.0), (0.07, 1.4)] { for i in 0..7 { m.at(x + ((i as f32) * 0.9 + k).sin() * 0.03, 0.55 + i as f32 * 0.06, 0.0).ball(0xF2F5F8, 0.028, 4); } } }
        Prop::APEL => { m.at(0.0, 0.36, 0.0).lathe(0xE0342E, &[(0.0, -0.3), (0.16, -0.35), (0.32, -0.15), (0.36, 0.08), (0.26, 0.28), (0.1, 0.3), (0.0, 0.22)], 18).at(0.02, 0.7, 0.0).tilt(-10.0).cylinder(0x6B4226, 0.022, 0.2).at(0.14, 0.74, 0.0).tilt(-55.0).stretch(0.5, 1.2, 0.25).ball(0x5BBF5E, 0.12, 6); }
        Prop::TELUR => { m.at(0.0, 0.42, 0.0).lathe(0xF7E3C4, &[(0.0, -0.4), (0.17, -0.36), (0.29, -0.2), (0.31, -0.02), (0.25, 0.2), (0.14, 0.37), (0.0, 0.44)], 20); }
        Prop::NASI => { m.at(0.0, 0.18, 0.0).cone(0x2F7DD1, 0.2, 0.34, 0.42, 20).at(0.0, 0.02, 0.0).cylinder(0x2F7DD1, 0.18, 0.04).at(0.0, 0.34, 0.0).stretch(1.0, 0.75, 1.0).ball(0xFFFFFF, 0.39, 9).at(0.12, 0.63, 0.14).ball(0xE8583F, 0.07, 6); for s in [0.0, 0.07] { m.at(0.32 + s, 0.62, 0.0).tilt(-32.0).cylinder(0x8A5A3B, 0.016, 0.75); } }
        Prop::ES_KRIM => { m.at(0.0, 0.24, 0.0).cone(0xE0A050, 0.0, 0.5, 0.21, 12).at(0.0, 0.56, 0.0).ball(0xF7A8BC, 0.23, 9).at(0.0, 0.8, 0.0).ball(0xFFF4E0, 0.18, 8).at(0.0, 1.0, 0.0).ball(0xE0342E, 0.06, 6); for i in 0..9 { let a = i as f32 * 2.4; m.at(a.cos() * 0.2, 0.62 + (i % 3) as f32 * 0.05, a.sin() * 0.2).tilt(i as f32 * 50.0).boxy([0x3FA9F5, 0xFFD84A, 0x4DB560][i % 3], 0.05, 0.016, 0.016); } }
        Prop::MAGNET => { for i in 0..=14 { let a = PI + PI * i as f32 / 14.0; m.at(0.27 * a.cos(), 0.27 * a.sin() - 0.05, 0.0).tilt(a * 180.0 / PI).boxy(0xE0342E, 0.19, 0.075, 0.18); } for s in [-1.0, 1.0] { m.at(s * 0.27, 0.07, 0.0).boxy(0xE0342E, 0.19, 0.26, 0.18).at(s * 0.27, 0.27, 0.0).boxy(0xE9EDF5, 0.19, 0.15, 0.18).at(s * 0.27, 0.46, 0.0).tilt(-20.0).boxy(glow(0xFFD84A), 0.03, 0.14, 0.03); } }
        Prop::LABU_KIMIA => { m.at(0.0, 0.2, 0.0).lathe(0x4FD08A, &[(0.0, -0.18), (0.36, -0.18), (0.25, 0.12), (0.0, 0.12)], 18).at(0.0, 0.5, 0.0).lathe(0xD5F0FA, &[(0.24, -0.17), (0.09, 0.13), (0.09, 0.38), (0.13, 0.42)], 18); for (x, y, r) in [(-0.1, 0.44, 0.045), (0.06, 0.52, 0.035), (0.0, 0.98, 0.05), (0.11, 1.08, 0.035)] { m.at(x, y, 0.08).ball(glow(0x8AF0B8), r, 6); } }
        Prop::TELESKOP => { m.at(-0.04, 0.72, 0.0).tilt(58.0).cylinder(0x2F5FD1, 0.12, 0.56).at(-0.3, 0.88, 0.0).tilt(58.0).cylinder(0xFFC83D, 0.145, 0.09).at(0.25, 0.54, 0.0).tilt(58.0).cylinder(0x2B3140, 0.06, 0.16); for a in [0.5f32, 2.6, 4.7] { m.at(a.cos() * 0.13, 0.3, a.sin() * 0.13).tilt(a.cos() * 24.0).cylinder(0x7A4B2A, 0.024, 0.64); } }
        Prop::TERMOMETER => { m.at(0.0, 0.58, 0.0).cylinder(0xF5F7FA, 0.1, 0.8).at(0.0, 0.98, 0.0).ball(0xF5F7FA, 0.1, 7).at(0.0, 0.15, 0.0).ball(glow(0xE0342E), 0.17, 9).at(0.0, 0.48, 0.09).boxy(glow(0xE0342E), 0.055, 0.62, 0.04); for k in 0..6 { m.at(0.075, 0.4 + k as f32 * 0.1, 0.085).boxy(0x2B3140, 0.06, 0.012, 0.02); } }
        Prop::TIMBANGAN => { m.at(0.0, 0.03, 0.0).cylinder(0x8A5A3B, 0.24, 0.06).at(0.0, 0.45, 0.0).cylinder(0xFFC83D, 0.03, 0.8).at(0.0, 0.86, 0.0).ball(0xFFC83D, 0.055, 7).at(0.0, 0.8, 0.0).tilt(9.0).boxy(0xF2B01E, 0.84, 0.035, 0.035); for (x, y) in [(-0.4, 0.73), (0.4, 0.86)] { for s in [-1.0, 1.0] { m.at(x + s * 0.06, y - 0.17, 0.0).tilt(s * 20.0).cylinder(0x9AA3AF, 0.007, 0.34); } m.at(x, y - 0.35, 0.0).cone(0xFFC83D, 0.07, 0.06, 0.17, 16); } }
        Prop::PANAH => { m.at(-0.12, 0.0, 0.0).boxy(glow(0xFF7A2E), 0.5, 0.18, 0.13).at(0.26, 0.0, 0.0).prism(glow(0xFF7A2E), &[(-0.13, -0.26), (0.24, 0.0), (-0.13, 0.26)], 0.13); }
        Prop::CENTANG => { m.at(-0.2, -0.1, 0.0).tilt(45.0).boxy(glow(0x34C77B), 0.15, 0.38, 0.14).at(0.12, 0.05, 0.0).tilt(-38.0).boxy(glow(0x34C77B), 0.15, 0.78, 0.14); }
        Prop::SILANG => { for s in [-1.0, 1.0] { m.at(0.0, 0.0, 0.0).tilt(s * 45.0).boxy(glow(0xF0403C), 0.17, 0.92, 0.14); } }
        Prop::KHUSUS => { m.at(0.0, 0.35, 0.0).boxy(0x7B4DE0, 0.7, 0.7, 0.7).at(0.0, 0.35, 0.0).boxy(0xFFD54A, 0.16, 0.72, 0.72).boxy(0xFFD54A, 0.72, 0.72, 0.16).at(0.0, 0.48, 0.37).disc(0xFFFFFF, 0.14, 0.04, 16); }
    }
    mesh.glb()
}

/// Butir partikel yang disebar di sekitar benda utama.
pub fn bit(e: Effect) -> Vec<u8> {
    let mut mesh = Mesh::new(); let m = mesh.at(0.0, 0.0, 0.0);
    match e {
        Effect::CONFETTI | Effect::DAUN => { m.stretch(1.0, 0.6, 0.12).ball(0xFFFFFF, 0.5, 5); }
        Effect::KILAU | Effect::TIDAK_ADA => { m.prism(glow(0xFFFFFF), &star(4, 0.5, 0.13), 0.1); }
        Effect::API | Effect::PERCIKAN | Effect::LEDAKAN | Effect::LISTRIK => { m.cone(glow(0xFFFFFF), 0.3, 0.9, 0.0, 5); }
        Effect::HUJAN => { m.stretch(0.22, 1.0, 0.22).ball(0xFFFFFF, 0.5, 5); }
        Effect::HATI => return prop(Prop::HATI),
        Effect::KOIN => return prop(Prop::KOIN),
        _ => { m.ball(0xFFFFFF, 0.5, 6); }
    }
    mesh.glb()
}

/// Benda susunan Desainer Model. Bagian yang tidak masuk akal dilewati.
pub fn assembled(parts: &[Part]) -> Option<Vec<u8>> {
    let mut mesh = Mesh::new();
    let size = |v: i64| v.clamp(1, 300) as f32 / 100.0; let spot = |v: i64| v.clamp(-300, 300) as f32 / 100.0;
    let mut used = 0;
    for p in parts.iter().take(60) {
        let Ok(rgb) = u32::from_str_radix(p.color.trim().trim_start_matches('#'), 16) else { continue };
        let c = if p.glow { glow(rgb) } else { rgb & 0xFF_FFFF }; let (w, h, d) = (size(p.w), size(p.h), size(p.d));
        let m = mesh.at(spot(p.x), spot(p.y), spot(p.z)).tilt(p.tilt as f32).turn(p.turn as f32).stretch(w, h, d);
        match p.form {
            Form::KOTAK => m.boxy(c, 1.0, 1.0, 1.0), Form::BOLA => m.ball(c, 0.5, 10), Form::TABUNG => m.cone(c, 0.5, 1.0, 0.5, 18),
            Form::KERUCUT => m.cone(c, 0.5, 1.0, 0.0, 18), Form::CINCIN => m.ring(c, 0.4, 0.1),
        };
        used += 1;
    }
    (used >= 2).then(|| mesh.glb())
}

fn star(points: usize, outer: f32, inner: f32) -> Vec<(f32, f32)> {
    (0..points * 2).map(|i| { let a = PI * i as f32 / points as f32 + PI / 2.0; let r = if i % 2 == 0 { outer } else { inner }; (r * a.cos(), r * a.sin()) }).collect()
}

/// Wujud jurus karakter unggahan: berpangkal di titik nol, memanjang ke atas setinggi satu satuan.
pub fn ray(kind: &str, color: u32) -> Vec<u8> {
    let mut mesh = Mesh::new(); let hot = glow(0xFFFFFF); let tint = glow(color); let m = mesh.at(0.0, 0.5, 0.0);
    // Inti putih di dalam selubung berwarna yang tembus pandang.
    let beam = |m: &mut Mesh, x: f32, r: f32| {
        m.at(x, 0.5, 0.0).cylinder(hot, r * 0.42, 1.0).at(x, 0.0, 0.0).ball(hot, r * 0.9, 8).at(x, 1.0, 0.0).ball(hot, r * 0.9, 8);
        m.at(x, 0.5, 0.0).cone(tint, r * 0.8, 1.0, r, 18).at(x, 0.0, 0.0).ball(tint, r * 1.9, 10).at(x, 1.0, 0.0).ball(tint, r * 2.4, 10); for k in 0..3 { m.at(x, 0.1 + k as f32 * 0.16, 0.0).ring(tint, r * (2.2 - 0.4 * k as f32), r * 0.16); }
    };
    match kind {
        "SINAR_MATA" => for x in [-0.021, 0.021] { beam(m, x, 0.012) },
        "SINAR_DADA" => beam(m, 0.0, 0.055),
        "API" => for k in 0..34 { let t = k as f32 / 34.0; let a = k as f32 * 2.4; let r = 0.02 + 0.13 * t; m.at(r * a.cos() * 0.7, t, r * a.sin() * 0.7).ball(glow([0xFFF1B0, 0xFFC23D, 0xFF8A1F, 0xF2451C][(t * 3.9) as usize]), 0.025 + 0.06 * t, 6); },
        "PETIR" => for (n, w) in [(0, 0.016), (1, 0.009), (2, 0.009)] {
            let at = |k: usize| { let q = (k * 7 + n * 13) as f32; let r = if k == 0 { 0.0 } else { 0.035 + 0.03 * n as f32 }; (r * (q * 1.7).sin(), k as f32 / 9.0) };
            for k in 0..9 { let (a, b) = (at(k), at(k + 1)); let (dx, dy) = (b.0 - a.0, b.1 - a.1); m.at((a.0 + b.0) / 2.0, (a.1 + b.1) / 2.0, 0.02 * (n as f32 - 1.0)).tilt(-dx.atan2(dy) * 180.0 / PI).cylinder(if n == 0 { hot } else { tint }, w, dx.hypot(dy) * 1.12); }
        },
        "JARING" => {
            m.at(0.0, 0.45, 0.0).cylinder(0xF4F6FA, 0.008, 0.9); for k in 1..4 { m.at(0.0, 0.88 + 0.012 * k as f32, 0.0).ring(0xF4F6FA, 0.05 * k as f32, 0.006); }
            for k in 0..4 { m.at(0.0, 0.93, 0.0).turn(k as f32 * 45.0).tilt(90.0).cylinder(0xF4F6FA, 0.006, 0.32); }
        }
        "BOLA_ENERGI" => { m.at(0.0, 0.0, 0.0).ball(hot, 0.05, 9); for k in 0..4 { m.at(0.0, 0.0, 0.0).tilt(k as f32 * 45.0).ring(tint, 0.078, 0.011); } for k in 1..5 { m.at(0.0, -0.05 * k as f32 - 0.03, 0.0).ball(tint, 0.04 - 0.007 * k as f32, 6); } }
        "HANTAMAN" => { for (r, w) in [(0.34, 0.02), (0.24, 0.014)] { m.at(0.0, 0.02, 0.0).ring(tint, r, w); } for k in 0..12 { let a = k as f32 * PI / 6.0; let r = 0.36 + 0.05 * (k % 3) as f32; m.at(r * a.cos(), 0.05 + 0.04 * (k % 2) as f32, r * a.sin()).tilt(k as f32 * 37.0).boxy(0x8A8F99, 0.05, 0.04, 0.05); } }
        "JET" => { m.at(0.0, 0.13, 0.0).cone(tint, 0.036, 0.26, 0.0, 14).at(0.0, 0.08, 0.0).cone(glow(0xFFE9B0), 0.024, 0.16, 0.0, 12).at(0.0, 0.03, 0.0).ball(hot, 0.02, 7); }
        _ => beam(m, 0.0, 0.032),
    }
    let glb = mesh.glb(); if kind == "JARING" { return glb }
    let n = u32::from_le_bytes(glb[12..16].try_into().unwrap()) as usize; let mut j: serde_json::Value = serde_json::from_slice(&glb[20..20 + n]).unwrap();
    for (i, (c, _)) in mesh.parts.iter().enumerate() {
        let k = linear(*c); let (dim, clear) = if *c == tint { (0.4, 0.72) } else { (1.0, 1.0) };
        if *c & 0xFF00_0000 == GLOW { j["materials"][i]["emissiveFactor"] = serde_json::json!(k); j["materials"][i]["pbrMetallicRoughness"]["baseColorFactor"] = serde_json::json!([k[0] * dim, k[1] * dim, k[2] * dim, clear]); }
        if clear < 1.0 { j["materials"][i]["alphaMode"] = serde_json::json!("BLEND") }
    }
    pack(&j.to_string(), &glb[28 + n..])
}
