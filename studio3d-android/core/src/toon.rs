//! Tampilan kartun 2D: benda 3D diwarnai rata dengan dua nada dan diberi garis tepi hitam, jadi terlihat seperti gambar tangan.
use crate::rig::{list, Doc};
use crate::usdz::{cross, less, unit, V};
use serde_json::{json, Value as Json};
use std::collections::{HashMap, HashSet};

/// Lebih banyak dari ini garis tepinya dilewati; model serapat itu sudah berat digambar sekali saja.
const MOST: usize = 260_000;
/// Arah cahaya: kiri atas, dari depan.
const LIGHT: V = [-0.42, 0.72, 0.55];
const INK: [f64; 4] = [0.008, 0.008, 0.02, 1.0];

/// [wide] tebal garis: positif dalam bagian dari ukuran bendanya, negatif dalam satuan panggung, 0 tanpa garis.
/// None bila berkasnya memakai susunan yang tidak didukung.
pub fn flat(glb: &[u8], wide: f32) -> Option<Vec<u8>> {
    let mut d = Doc::open(glb)?; let skins = d.skins(&HashMap::new()); let light = unit(LIGHT);
    let total: usize = skins.iter().map(|s| s.points.len()).sum(); let lined = wide != 0.0 && total <= MOST;
    let size = span(skins.iter().flat_map(|s| s.points.iter())); let thick = if wide < 0.0 { -wide as f64 } else { wide as f64 * size };
    // Warna dasar tanpa gambar memakai gambar dua nada, supaya batas terang dan gelapnya tajam di dalam satu segitiga.
    let ramp = texture(&mut d); let (plain, see) = paint(&mut d, ramp);
    let ink = { let all = list(&mut d.j, "materials"); all.push(json!({"name": "garis", "extensions": {"KHR_materials_unlit": {}}, "pbrMetallicRoughness": {"baseColorFactor": INK}})); all.len() - 1 };
    let stage = wide < 0.0; let mut under: Option<(f64, [f64; 3])> = None; let mut floor = [false; 2];
    let mut done = HashSet::new(); let mut lines: HashMap<usize, Vec<Json>> = HashMap::new();
    for s in &skins {
        if !done.insert((s.mesh, s.part)) { continue }
        let p = d.j["meshes"][s.mesh]["primitives"][s.part].clone(); let n = s.points.len(); if n == 0 { continue }
        let Some(own) = p["attributes"]["POSITION"].as_u64().and_then(|a| d.read(a as usize)) else { continue };
        let order: Vec<usize> = match p["indices"].as_u64() { Some(a) => d.read(a as usize)?.into_iter().map(|x| x as usize).collect(), None => (0..n).collect() };
        let order: Vec<usize> = order.chunks_exact(3).filter(|t| t.iter().all(|i| *i < n)).flatten().copied().collect(); if order.is_empty() { continue }
        let (all, mut order) = (order.len(), order);
        if stage {
            // Kamera kartun berdiri jauh di depan, jadi pohon dan pagar di antara kamera dan panggung akan menutupi semuanya.
            order = order.chunks_exact(3).filter(|t| !t.iter().all(|i| s.points[*i][2] > NEAR && s.points[*i][1] > 0.12)).flatten().copied().collect();
            for t in order.chunks_exact(3) {
                let v = [s.points[t[0]], s.points[t[1]], s.points[t[2]]]; if v.iter().any(|p| p[1].abs() > 0.12) { continue }
                let c = cross(less(v[1], v[0]), less(v[2], v[0])); if c[1] <= 0.0 { continue }
                for (k, x) in [-2.4, 2.4].into_iter().enumerate() { floor[k] |= inside(&v, x, NEAR) }
                if v.iter().any(|p| p[2] > 1.0) && under.is_none_or(|u| c[1] > u.0) {
                    let m = &d.j["materials"][p["material"].as_u64().unwrap_or(0) as usize]["pbrMetallicRoughness"]["baseColorFactor"]; let tint = p["attributes"]["COLOR_0"].as_u64().and_then(|a| d.read(a as usize)); let each = tint.as_ref().map_or(0, |v| v.len() / n);
                    under = Some((c[1], [0, 1, 2].map(|k| m[k].as_f64().unwrap_or(1.0) * tint.as_ref().filter(|_| each >= 3).map_or(1.0, |v| v[t[0] * each + k]) * 0.92)));
                }
            }
        }
        if order.len() < all {
            let new: Vec<u32> = if order.is_empty() { vec![0, 0, 0] } else { order.iter().map(|x| *x as u32).collect() }; let at = d.add(bytemuck::cast_slice(&new), 5125, "SCALAR", new.len(), Some(34963)); d.j["meshes"][s.mesh]["primitives"][s.part]["indices"] = json!(at);
            if order.is_empty() { continue }
        }
        let given = p["attributes"]["NORMAL"].as_u64().and_then(|a| d.read(a as usize)).filter(|v| v.len() == n * 3);
        let at = |i: usize| -> V { [own[i * 3], own[i * 3 + 1], own[i * 3 + 2]] }; let locals: Vec<V> = (0..n).map(at).collect(); let long = span(locals.iter()).max(1e-9);
        let key = |i: usize| locals[i].map(|x| (x / long * 20_000.0).round() as i64);
        // Titik yang berbagi letak dan arah permukaan dihaluskan bersama; sudut tajam tetap tajam.
        let face = |i: usize| given.as_ref().map_or([0; 3], |g| [0, 1, 2].map(|k| (g[i * 3 + k] * 50.0).round() as i64));
        let world = normals(&s.points, &order, |i| (key(i), face(i)));
        let tone: Vec<f64> = world.iter().map(|v| v[0] * light[0] + v[1] * light[1] + v[2] * light[2]).collect();
        let mat = p["material"].as_u64().map_or(d.j["materials"].as_array()?.len() - 2, |x| x as usize);
        let a = if plain.contains(&mat) { let uv: Vec<f64> = tone.iter().flat_map(|t| [(0.5 + 0.5 * t).clamp(0.02, 0.98), 0.5]).collect(); ("TEXCOORD_0", d.floats(&uv, "VEC2", 2, Some(34962))) }
            else if p["attributes"]["COLOR_0"].is_null() { let c: Vec<f64> = tone.iter().flat_map(|t| if *t > -0.1 { [1.0; 4] } else { [0.55, 0.58, 0.72, 1.0] }).collect(); ("COLOR_0", d.floats(&c, "VEC4", 4, Some(34962))) } else { ("", 0) };
        { let q = &mut d.j["meshes"][s.mesh]["primitives"][s.part]; if !a.0.is_empty() { q["attributes"][a.0] = json!(a.1) } q["material"] = json!(mat); }
        if !lined || see.contains(&mat) { continue }
        // Badan yang sama, sedikit lebih gemuk dan terbalik: hanya tepinya yang terlihat dari depan.
        let push = thick * long / span(s.points.iter()).max(1e-9); let out = normals(&locals, &order, key);
        let fat: Vec<f64> = (0..n).flat_map(|i| [0, 1, 2].map(|k| locals[i][k] + out[i][k] * push)).collect();
        let edge = |f: fn(f64, f64) -> f64, s: f64| (0..3).map(|k| (0..n).fold(s, |a, i| f(a, fat[i * 3 + k])) as f32).collect::<Vec<_>>(); let (low, high) = (edge(f64::min, f64::MAX), edge(f64::max, f64::MIN));
        let points = d.floats(&fat, "VEC3", 3, Some(34962)); { let x = &mut d.j["accessors"][points]; x["min"] = json!(low); x["max"] = json!(high); }
        let back: Vec<u32> = order.chunks_exact(3).flat_map(|t| [t[0] as u32, t[2] as u32, t[1] as u32]).collect(); let back = d.add(bytemuck::cast_slice(&back), 5125, "SCALAR", back.len(), Some(34963));
        let mut q = json!({"attributes": {"POSITION": points}, "indices": back, "material": ink});
        for k in ["NORMAL", "JOINTS_0", "WEIGHTS_0"] { if !p["attributes"][k].is_null() { q["attributes"][k] = p["attributes"][k].clone() } }
        if !p["targets"].is_null() { q["targets"] = p["targets"].clone() }
        lines.entry(s.mesh).or_default().push(q);
    }
    // Lantainya diteruskan ke arah kamera, supaya tepinya tidak terlihat dari lensa yang sempit. Panggung yang melayang dibiarkan.
    if let Some((_, [r, g, b])) = under.filter(|_| floor == [true; 2]) {
        let points = d.floats(&[-80.0, -0.03, 1.0, 80.0, -0.03, 1.0, 80.0, -0.03, 90.0, -80.0, -0.03, 90.0], "VEC3", 3, Some(34962)); { let x = &mut d.j["accessors"][points]; x["min"] = json!([-80.0, -0.03f32, 1.0]); x["max"] = json!([80.0, -0.03f32, 90.0]); }
        let order = d.add(bytemuck::cast_slice(&[0u32, 2, 1, 0, 3, 2]), 5125, "SCALAR", 6, Some(34963));
        let paint = { let all = list(&mut d.j, "materials"); all.push(json!({"name": "lantai", "doubleSided": true, "extensions": {"KHR_materials_unlit": {}}, "pbrMetallicRoughness": {"baseColorFactor": [r, g, b, 1.0]}})); all.len() - 1 };
        let mesh = { let all = list(&mut d.j, "meshes"); all.push(json!({"primitives": [{"attributes": {"POSITION": points}, "indices": order, "material": paint}]})); all.len() - 1 };
        let node = d.node(json!({"name": "lantai", "mesh": mesh}), None); let scene = d.j["scene"].as_u64().unwrap_or(0) as usize; list(&mut list(&mut d.j, "scenes")[scene], "nodes").push(json!(node));
    }
    // Semua bagian sebuah mesh harus punya bentuk wajah yang sama banyak.
    for (m, all) in lines { list(&mut d.j["meshes"][m], "primitives").extend(all) }
    let used = list(&mut d.j, "extensionsUsed"); used.retain(|x| x != "KHR_materials_pbrSpecularGlossiness"); if !used.iter().any(|x| x == "KHR_materials_unlit") { used.push(json!("KHR_materials_unlit")) }
    if let Some(need) = d.j.get_mut("extensionsRequired").and_then(Json::as_array_mut) { need.retain(|x| x != "KHR_materials_pbrSpecularGlossiness"); if need.is_empty() { d.j.as_object_mut()?.remove("extensionsRequired"); } }
    Some(d.pack())
}

/// Bagian panggung yang lebih depan dari ini berada di antara kamera dan pemainnya.
const NEAR: f64 = 3.2;
/// Titik (x, z) berada di dalam segitiga bila dilihat dari atas.
fn inside(v: &[V; 3], x: f64, z: f64) -> bool {
    let side = |a: &V, b: &V| (b[0] - a[0]) * (z - a[2]) - (b[2] - a[2]) * (x - a[0]); let s = [side(&v[0], &v[1]), side(&v[1], &v[2]), side(&v[2], &v[0])];
    s.iter().all(|x| *x >= 0.0) || s.iter().all(|x| *x <= 0.0)
}
fn span<'a>(all: impl Iterator<Item = &'a V>) -> f64 {
    let (mut a, mut b) = ([f64::MAX; 3], [f64::MIN; 3]); for p in all { for k in 0..3 { a[k] = a[k].min(p[k]); b[k] = b[k].max(p[k]) } }
    (0..3).map(|k| b[k] - a[k]).fold(0.0, f64::max)
}
/// Arah permukaan tiap titik, dirata-rata bersama titik lain yang [key]-nya sama.
fn normals<K: std::hash::Hash + Eq>(at: &[V], order: &[usize], key: impl Fn(usize) -> K) -> Vec<V> {
    let mut ids: HashMap<K, usize> = HashMap::new(); let mut sum: Vec<V> = vec![]; let group: Vec<usize> = (0..at.len()).map(|i| { let n = sum.len(); let g = *ids.entry(key(i)).or_insert(n); if g == n { sum.push([0.; 3]) } g }).collect();
    for t in order.chunks_exact(3) { let c = cross(less(at[t[1]], at[t[0]]), less(at[t[2]], at[t[0]])); for i in t { let s = &mut sum[group[*i]]; for k in 0..3 { s[k] += c[k] } } }
    group.into_iter().map(|g| unit(sum[g])).collect()
}
fn texture(d: &mut Doc) -> usize {
    let mut i = image::RgbaImage::new(128, 4);
    for (x, _, p) in i.enumerate_pixels_mut() { let u = x as f32 / 127.0; p.0 = if u < 0.44 { [168, 172, 206, 255] } else if u < 0.955 { [246, 246, 246, 255] } else { [255, 255, 255, 255] } }
    let mut png = std::io::Cursor::new(vec![]); let _ = i.write_to(&mut png, image::ImageFormat::Png); let png = png.into_inner();
    while d.bin.len() % 4 != 0 { d.bin.push(0) }
    let (at, long) = (d.bin.len(), png.len()); d.bin.extend(png); let mut put = |key: &str, v: Json| { let all = list(&mut d.j, key); all.push(v); all.len() - 1 };
    let view = put("bufferViews", json!({"buffer": 0, "byteOffset": at, "byteLength": long})); let image = put("images", json!({"bufferView": view, "mimeType": "image/png"}));
    let sampler = put("samplers", json!({"wrapS": 33071, "wrapT": 33071, "magFilter": 9729, "minFilter": 9729})); put("textures", json!({"source": image, "sampler": sampler}))
}
/// Semua material menjadi warna rata. Mengembalikan yang memakai gambar dua nada, dan yang tembus pandang atau menyala sehingga tidak bergaris.
fn paint(d: &mut Doc, ramp: usize) -> (HashSet<usize>, HashSet<usize>) {
    let all = list(&mut d.j, "materials"); all.push(json!({})); let (mut plain, mut see) = (HashSet::new(), HashSet::new());
    for (i, m) in all.iter_mut().enumerate() {
        let old = &m["extensions"]["KHR_materials_pbrSpecularGlossiness"]; let p = &m["pbrMetallicRoughness"];
        let color = [&p["baseColorFactor"], &old["diffuseFactor"]].into_iter().find(|x| x.is_array()).cloned().unwrap_or(json!([1, 1, 1, 1])); let picture = [&p["baseColorTexture"], &old["diffuseTexture"]].into_iter().find(|x| x.is_object()).cloned();
        let glows = m["emissiveFactor"].as_array().is_some_and(|e| e.iter().any(|x| x.as_f64().unwrap_or(0.0) > 0.05)) && m["emissiveTexture"].is_null(); let unlit = !m["extensions"]["KHR_materials_unlit"].is_null();
        if m["alphaMode"] == "BLEND" || unlit { see.insert(i); }
        let mut base = json!({"baseColorFactor": color}); if let Some(t) = picture { base["baseColorTexture"] = t } else if !glows && !unlit { base["baseColorTexture"] = json!({"index": ramp}); plain.insert(i); }
        let mut new = json!({"extensions": {"KHR_materials_unlit": {}}, "pbrMetallicRoughness": base}); for k in ["name", "alphaMode", "alphaCutoff", "doubleSided"] { if !m[k].is_null() { new[k] = m[k].clone() } }
        *m = new;
    }
    (plain, see)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn panggung_kartun_berlantai_sampai_ke_kamera_dan_depannya_kosong() {
        let floor = |b: &[u8]| Doc::open(&flat(b, -0.014).unwrap()).unwrap().j["nodes"].as_array().unwrap().iter().any(|n| n["name"] == "lantai");
        for p in [crate::model::Setting3D::TAMAN, crate::model::Setting3D::DAPUR, crate::model::Setting3D::HUTAN] { assert!(floor(&crate::place::place(p, 0xFF0000, 1)), "{}", p.name()) }
        assert!(!floor(&crate::place::place(crate::model::Setting3D::MENARA_NEON, 0xFF0000, 1)), "panggung melayang tidak berlantai luas");
        let d = Doc::open(&flat(&crate::place::place(crate::model::Setting3D::HUTAN, 0xFF0000, 1), 0.0).unwrap()).unwrap(); let all = d.skins(&HashMap::new()); assert!(!all.is_empty());
    }
    #[test]
    fn robot_dan_benda_menjadi_kartun_tanpa_kehilangan_gerak() {
        let robot = std::fs::read(concat!(env!("CARGO_MANIFEST_DIR"), "/../app/src/main/assets/robot.glb")).unwrap(); let robot = crate::rig::steady(&robot).unwrap();
        for (b, moves) in [(robot, 18), (crate::mesh::prop(crate::model::Prop::MOBIL), 0), (crate::place::place(crate::model::Setting3D::KOTA, 0xFF0000, 1), 0)] {
            let d = Doc::open(&flat(&b, 0.01).unwrap()).unwrap(); let old = Doc::open(&b).unwrap();
            assert!(d.j.get("extensionsRequired").is_none_or(Json::is_array), "kolom kosong membuat Filament menolak berkasnya");
            assert!(d.j["animations"].as_array().map_or(0, Vec::len) >= moves);
            assert!(d.j["materials"].as_array().unwrap().iter().all(|m| !m["extensions"]["KHR_materials_unlit"].is_null()));
            let mut inked = 0;
            for (i, m) in d.j["meshes"].as_array().unwrap().iter().enumerate() {
                let p = m["primitives"].as_array().unwrap(); let faces: HashSet<usize> = p.iter().map(|p| p["targets"].as_array().map_or(0, Vec::len)).collect(); assert_eq!(faces.len(), 1, "bentuk wajah harus sama banyak");
                inked += p.len() - old.j["meshes"][i]["primitives"].as_array().unwrap().len();
            }
            assert!(inked > 0); assert!(flat(&b, 0.0).unwrap().len() < d.pack().len());
        }
    }
}
