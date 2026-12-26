//! Luar angkasa di sekeliling kapal: nebula, bintang, dan planet, semuanya dibuat sendiri dari derau.
use crate::audio::Dice;
use crate::mesh::{glow, pack, Mesh, V};
use std::f32::consts::PI;
use std::sync::OnceLock;

/// Jarak langit dari kamera; kapal dan kameranya selalu berada di tengahnya.
const FAR: f32 = 150.0;

fn cell(x: i32, y: i32, z: i32) -> f32 {
    let mut h = (x.wrapping_mul(374_761_393)).wrapping_add(y.wrapping_mul(668_265_263)).wrapping_add(z.wrapping_mul(1_274_126_177)) as u32;
    h = (h ^ (h >> 13)).wrapping_mul(1_103_515_245); (h ^ (h >> 16)) as f32 / u32::MAX as f32
}
fn noise(p: V) -> f32 {
    let i = p.map(|v| v.floor()); let f = [0, 1, 2].map(|k| { let t = p[k] - i[k]; t * t * (3.0 - 2.0 * t) }); let [x, y, z] = i.map(|v| v as i32);
    let mix = |a: f32, b: f32, t: f32| a + (b - a) * t;
    let row = |dy, dz| mix(cell(x, y + dy, z + dz), cell(x + 1, y + dy, z + dz), f[0]);
    mix(mix(row(0, 0), row(1, 0), f[1]), mix(row(0, 1), row(1, 1), f[1]), f[2])
}
/// Derau berlapis, 0..1.
fn cloud(p: V, layers: i32) -> f32 { let (mut a, mut k, mut sum, mut all) = (0.5, 1.0, 0.0, 0.0); for n in 0..layers { let o = n as f32 * 17.3; sum += a * noise([p[0] * k + o, p[1] * k - o, p[2] * k + o]); all += a; a *= 0.5; k *= 2.03 } sum / all }
fn smooth(a: f32, b: f32, x: f32) -> f32 { let t = ((x - a) / (b - a)).clamp(0.0, 1.0); t * t * (3.0 - 2.0 * t) }
fn blend(a: V, b: V, t: f32) -> V { [0, 1, 2].map(|k| a[k] + (b[k] - a[k]) * t) }

/// Bola bertekstur: warnanya ditanyakan untuk tiap arah.
fn globe(at: V, r: f32, w: u32, lit: bool, paint: impl Fn(V) -> V) -> Vec<u8> {
    let h = w / 2; let dir = |u: f32, v: f32| { let (a, b) = (u * 2.0 * PI, v * PI); [b.sin() * a.cos(), b.cos(), -b.sin() * a.sin()] };
    let img = image::RgbImage::from_fn(w, h, |x, y| image::Rgb(paint(dir((x as f32 + 0.5) / w as f32, (y as f32 + 0.5) / h as f32)).map(|c| c.clamp(0.0, 255.0) as u8)));
    let mut png = vec![]; img.write_to(&mut std::io::Cursor::new(&mut png), image::ImageFormat::Png).expect("gambar di memori");
    let (cols, rows) = (48, 24); let (mut p, mut n, mut t) = (vec![], vec![], vec![]);
    for y in 0..rows { for x in 0..cols { for (dx, dy) in [(0, 0), (0, 1), (1, 1), (0, 0), (1, 1), (1, 0)] {
        let (u, v) = ((x + dx) as f32 / cols as f32, (y + dy) as f32 / rows as f32); let d = dir(u, v);
        for k in 0..3 { p.extend((at[k] + d[k] * r).to_le_bytes()); n.extend(d[k].to_le_bytes()) } t.extend(u.to_le_bytes()); t.extend(v.to_le_bytes());
    } } }
    let count = cols * rows * 6; let mut bin = vec![]; let mut views = vec![];
    for part in [&p, &n, &t, &png] { views.push(serde_json::json!({"buffer": 0, "byteOffset": bin.len(), "byteLength": part.len()})); bin.extend(part) }
    let mut skin = serde_json::json!({"doubleSided": !lit, "pbrMetallicRoughness": {"baseColorTexture": {"index": 0}, "metallicFactor": 0, "roughnessFactor": 1}});
    if !lit { skin["extensions"] = serde_json::json!({"KHR_materials_unlit": {}}) }
    pack(&serde_json::json!({
        "asset": {"version": "2.0"}, "extensionsUsed": ["KHR_materials_unlit"], "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"mesh": 0}],
        "meshes": [{"primitives": [{"attributes": {"POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2}, "material": 0}]}], "materials": [skin],
        "textures": [{"source": 0}], "images": [{"bufferView": 3, "mimeType": "image/png"}],
        "accessors": [{"bufferView": 0, "componentType": 5126, "count": count, "type": "VEC3", "min": at.map(|c| c - r), "max": at.map(|c| c + r)}, {"bufferView": 1, "componentType": 5126, "count": count, "type": "VEC3"}, {"bufferView": 2, "componentType": 5126, "count": count, "type": "VEC2"}],
        "bufferViews": views, "buffers": [{"byteLength": bin.len()}],
    }).to_string(), &bin)
}

/// Titik di langit menurut arah datar dan ketinggiannya, dalam derajat.
fn spot(around: f32, up: f32, far: f32) -> V { let (a, b) = (around.to_radians(), up.to_radians()); [far * b.cos() * a.sin(), far * b.sin(), far * b.cos() * a.cos()] }

/// Nebula. Dihitung sekali saja karena setiap kantor memakai langit yang sama.
pub fn sky() -> Vec<u8> {
    static SKY: OnceLock<Vec<u8>> = OnceLock::new();
    SKY.get_or_init(|| globe([0.0; 3], FAR, 768, false, |d| {
        let warp = cloud([d[0] * 2.0 + 5.0, d[1] * 2.0, d[2] * 2.0], 3); let q = [d[0] * 2.6 + warp, d[1] * 2.6 - warp, d[2] * 2.6 + warp * 0.6];
        let (gas, hue, dust) = (cloud(q, 6), cloud([d[0] * 1.3 - 9.0, d[1] * 1.3, d[2] * 1.3 + 4.0], 3), cloud([q[0] * 2.0, q[1] * 2.0 + 30.0, q[2] * 2.0], 5));
        let tint = blend([38.0, 74.0, 168.0], [150.0, 46.0, 140.0], smooth(0.38, 0.62, hue)); let base = [5.0, 7.0, 20.0];
        let c = blend(base, tint, smooth(0.44, 0.78, gas)); let c = blend(c, [255.0, 178.0, 160.0], smooth(0.64, 0.86, gas) * 0.55);
        blend(c, [4.0, 4.0, 12.0], smooth(0.5, 0.72, dust) * 0.7)
    })).clone()
}

pub fn earth() -> Vec<u8> {
    static EARTH: OnceLock<Vec<u8>> = OnceLock::new();
    EARTH.get_or_init(|| globe(spot(200.0, -21.0, FAR * 0.8), 20.0, 768, true, |d| {
        let land = cloud([d[0] * 1.9 + 3.0, d[1] * 1.9, d[2] * 1.9 + 8.0], 6); let dry = cloud([d[0] * 3.0, d[1] * 3.0 + 12.0, d[2] * 3.0], 4);
        let sea = blend([14.0, 52.0, 120.0], [40.0, 120.0, 190.0], smooth(0.42, 0.52, land)); let ground = blend([58.0, 120.0, 56.0], [186.0, 158.0, 100.0], smooth(0.45, 0.62, dry));
        let c = blend(sea, ground, smooth(0.515, 0.53, land)); let c = blend(c, [240.0, 246.0, 252.0], smooth(0.8, 0.88, d[1].abs() + (dry - 0.5) * 0.25));
        blend(c, [255.0; 3], smooth(0.52, 0.7, cloud([d[0] * 3.4 + 20.0, d[1] * 5.0, d[2] * 3.4], 6)) * 0.9)
    })).clone()
}

/// Bintang, planet bercincin, dan bulan.
pub fn stars() -> Vec<u8> {
    let mut m = Mesh::new(); let mut dice = Dice(41);
    for i in 0..1300 {
        let (y, a) = (dice.unit() as f32 * 2.0 - 1.0, dice.unit() as f32 * 2.0 * PI); let r = (1.0 - y * y).sqrt(); let d = [r * a.cos(), y, r * a.sin()];
        let size = if i % 40 == 0 { 0.5 } else { 0.13 + (dice.unit() as f32).powi(3) * 0.2 }; let far = FAR * 0.95;
        // Belah ketupat yang menghadap ke tengah.
        let side = { let l = (d[0] * d[0] + d[2] * d[2]).sqrt().max(1e-4); [-d[2] / l * size, 0.0, d[0] / l * size] };
        let up = [side[1] * d[2] - side[2] * d[1], side[2] * d[0] - side[0] * d[2], side[0] * d[1] - side[1] * d[0]];
        let c = d.map(|v| v * far); let p = |a: f32, b: f32| [0, 1, 2].map(|k| c[k] + side[k] * a + up[k] * b);
        m.at(0.0, 0.0, 0.0).facet(glow([0xFFFFFF, 0xBFD8FF, 0xFFE3B8][i % 3]), &[p(1.0, 0.0), p(0.0, 1.0), p(-1.0, 0.0), p(0.0, -1.0)], [-d[0], -d[1], -d[2]]);
    }
    let [x, y, z] = spot(75.0, -24.0, FAR * 0.8);
    m.at(x, y, z).ball(0xD9A46A, 9.0, 34).at(x, y, z).tilt(24.0).stretch(1.0, 0.03, 1.0).ring(0xE9CFA4, 15.0, 2.6);
    let [x, y, z] = spot(318.0, -18.0, FAR * 0.8);
    m.at(x, y, z).ball(0xB8BCC6, 6.0, 30);
    m.glb()
}
