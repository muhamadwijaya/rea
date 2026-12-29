//! Menghidupkan karakter unggahan: tulang manusianya dikenali, lalu dibuatkan gerak yang belum ada di berkasnya.
//! Kaki dihitung dari letak telapaknya di lantai, jadi lututnya menekuk dan telapaknya tidak meluncur saat berjalan.
use crate::model::{Flight, Gait, Persona, Power};
use crate::usdz::{cross, inverse, less, mul, point, shift, spin, split, unit, I, M, V};
use serde_json::{json, Value as Json};
use std::collections::{BTreeMap, HashMap};

/// Tinggi karakter, laju jalan, dan letak kursi serta papan ketik di kantor 3D, dalam satuan kantornya.
const TALL: f64 = 1.4;
const PACE: f64 = 1.15;
const CHAIR: f64 = 0.335;
const KEYS: V = [0.12, 0.715, 0.31];
const RATE: f64 = 24.0;

/// Bagian badan yang berhasil dihidupkan.
#[derive(Default, Clone, Copy, PartialEq, Debug)]
pub struct Body { pub legs: bool, pub arms: bool, pub mouth: bool, pub grown: bool }

/// GLB yang sama ditambah gerak badan dan mulut, atau None bila bentuknya bukan orang.
pub fn alive(glb: &[u8], who: &Persona) -> Option<(Vec<u8>, Body)> {
    let mut d = Doc::open(glb)?;
    let mut grown = false;
    let mut b = match Bones::find(&mut d) { Some(b) => b, None => { crate::grow::skeleton(&mut d)?; grown = true; Bones::find(&mut d)? } };
    let jaw = b.jaw(&mut d);
    b.who = who.clone();
    b.settle(&mut d);
    b.arm_up(&mut d);
    b.perform(&mut d);
    let mouth = b.speak(&mut d, jaw); b.blink(&mut d);
    b.frame(&mut d);
    let body = Body { legs: b.legs(), arms: b.arms(), mouth, grown };
    Some((d.pack(), body))
}

/// Karakter yang tiap geraknya menggerakkan simpul yang sama. Pemutar animasi hanya menulis simpul yang ada di geraknya, jadi tanpa ini
/// sisa gerak sebelumnya menetap: sesudah "Death" melempar kepalanya, robot tampil tanpa leher di semua adegan berikutnya.
/// Bagian badan juga tidak dilempar lagi saat jatuh, supaya robotnya jatuh utuh.
pub fn steady(glb: &[u8]) -> Option<Vec<u8>> {
    let mut d = Doc::open(glb)?; let count = d.j["animations"].as_array()?.len();
    let loose: Vec<bool> = (0..d.up.len()).map(|i| { let n = d.name(i).to_lowercase(); n.contains("head") || n.contains("shoulder") }).collect();
    let aim = |c: &Json| Some((c["target"]["node"].as_u64()? as usize, c["target"]["path"].as_str()?.to_string()));
    let mut all = std::collections::BTreeSet::new();
    for a in list(&mut d.j, "animations") {
        let falls = a["name"].as_str().unwrap_or("").to_lowercase().contains("death");
        list(a, "channels").retain(|c| !falls || !aim(c).is_some_and(|(n, p)| p == "translation" && loose.get(n) == Some(&true)));
        all.extend(a["channels"].as_array().unwrap().iter().filter_map(aim).filter(|x| x.1 != "weights"));
    }
    let time = d.floats(&[0.0, 0.1], "SCALAR", 1, None); let t = &mut list(&mut d.j, "accessors")[time]; t["min"] = json!([0.0]); t["max"] = json!([0.1]);
    let mut rest = BTreeMap::new();
    for (n, p) in all {
        let (kind, still): (_, &[f64]) = match p.as_str() { "translation" => ("VEC3", &[0.0; 3]), "scale" => ("VEC3", &[1.0; 3]), "rotation" => ("VEC4", &[0.0, 0.0, 0.0, 1.0]), _ => continue };
        let v: Vec<f64> = d.j["nodes"][n][&p].as_array().map(|a| a.iter().filter_map(|x| x.as_f64()).collect()).filter(|v: &Vec<f64>| v.len() == still.len()).unwrap_or_else(|| still.to_vec());
        let at = d.floats(&[v.clone(), v].concat(), kind, still.len(), None); rest.insert((n, p), at);
    }
    for i in 0..count {
        let a = &mut d.j["animations"][i]; let has: Vec<_> = a["channels"].as_array()?.iter().filter_map(aim).collect();
        for (key, at) in rest.iter().filter(|(k, _)| !has.contains(k)) {
            let s = list(a, "samplers"); s.push(json!({"input": time, "output": at, "interpolation": "LINEAR"})); let s = s.len() - 1;
            list(a, "channels").push(json!({"sampler": s, "target": {"node": key.0, "path": key.1}}));
        }
    }
    // Robot bawaan belum bisa memegang, bersorak, atau memanggul. x di sini ke arah luar badan.
    const HOLD: [V; 2] = [[0.16, -0.75, 0.45], [-0.2, -0.05, 1.0]]; const LIFT: [V; 2] = [[0.62, 0.8, 0.1], [-0.12, 1.0, 0.05]]; const LOW: [V; 2] = [[0.8, 0.45, 0.25], [0.1, 1.0, 0.3]]; const HIGH: [V; 2] = [[0.45, 1.0, 0.1], [0.2, 1.0, 0.0]];
    const TELL: [V; 2] = [[0.25, -0.8, 0.35], [0.35, 0.35, 0.9]]; const REST: [V; 2] = [[0.22, -1.0, 0.15], [0.05, -0.3, 1.0]]; const OPEN: [V; 2] = [[0.35, -0.8, 0.2], [0.8, 0.1, 0.7]];
    gesture(&mut d, "Idle", "Talking", &[(0.0, [REST, TELL]), (0.45, [TELL, REST]), (0.9, [OPEN, OPEN]), (1.3, [TELL, REST]), (1.8, [REST, TELL])]);
    gesture(&mut d, "Idle", "Holding", &[(0.0, [HOLD, HOLD])]);
    gesture(&mut d, "Idle", "Cheer", &[(0.0, [LOW, HIGH]), (0.35, [HIGH, LOW]), (0.7, [LOW, HIGH])]);
    gesture(&mut d, "Walking", "Carrying", &[(0.0, [LIFT, LIFT])]);
    Some(d.pack())
}

/// Gerak baru bernama [name]: sama dengan [from], tetapi lengan atas dan bawahnya diarahkan. [keys]: detik, lalu kedua arah itu untuk lengan kiri dan kanan.
fn gesture(d: &mut Doc, from: &str, name: &str, keys: &[(f64, [[V; 2]; 2])]) -> Option<()> {
    let mut a = d.j["animations"].as_array()?.iter().find(|a| a["name"] == from)?.clone(); a["name"] = json!(name);
    let find = |d: &Doc, n: &str| (0..d.up.len()).find(|i| d.name(*i) == n);
    let arms: Vec<[usize; 3]> = ["L", "R"].iter().filter_map(|s| Some([find(d, &format!("UpperArm.{s}"))?, find(d, &format!("LowerArm.{s}"))?, find(d, &format!("Palm2.{s}"))?])).collect(); if arms.len() != 2 { return None }
    // Sikap awal gerak asalnya; badannya hampir tidak bergerak, jadi arah lengannya tetap benar sepanjang gerak.
    let mut local = d.local.clone();
    for n in 0..local.len() {
        let (mut t, mut q, mut s) = split(&local[n]);
        for c in a["channels"].as_array()? {
            if c["target"]["node"].as_u64() != Some(n as u64) { continue }
            let v = d.read(a["samplers"][c["sampler"].as_u64()? as usize]["output"].as_u64()? as usize)?;
            match c["target"]["path"].as_str()? { "translation" => t = v.get(..3)?.try_into().ok()?, "scale" => s = v.get(..3)?.try_into().ok()?, "rotation" => q = [*v.get(3)?, v[0], v[1], v[2]], _ => {} }
        }
        let mut m = crate::usdz::turned(q); for i in 0..3 { for k in 0..3 { m[i * 4 + k] *= s[i] } } m[12..15].copy_from_slice(&t); local[n] = m;
    }
    let mut world = local.clone(); for &n in &d.order { if let Some(p) = d.up[n] { world[n] = mul(&local[n], &world[p]) } }
    let out = if at(&world[arms[0][0]])[0] > at(&world[arms[1][0]])[0] { [1.0, -1.0] } else { [-1.0, 1.0] };
    let toward = |m: &M, tip: V, want: V| { let p = at(m); let (a, b) = (unit(less(tip, p)), unit(want)); let c = cross(a, b); let angle = dot(c, c).sqrt().atan2(dot(a, b)).to_degrees(); if angle < 0.01 { return *m } mul(&mul(&mul(m, &shift(p.map(|x| -x))), &about(c, angle)), &shift(p)) };
    let mut tracks: BTreeMap<usize, Vec<f64>> = BTreeMap::new();
    for (_, dirs) in keys { for (k, [upper, lower, palm]) in arms.iter().enumerate() {
        let aim = |v: V| [v[0] * out[k], v[1], v[2]]; let above = world[d.up[*upper]?];
        let one = toward(&world[*upper], at(&world[*lower]), aim(dirs[k][0])); let low = mul(&local[*lower], &one); let hand = at(&mul(&local[*palm], &low)); let two = toward(&low, hand, aim(dirs[k][1]));
        for (n, m, p) in [(*upper, one, above), (*lower, two, one)] { let q = split(&mul(&m, &inverse(&p))).1; let v = tracks.entry(n).or_default(); let mut q = [q[1], q[2], q[3], q[0]]; if v.len() >= 4 && (0..4).map(|i| v[v.len() - 4 + i] * q[i]).sum::<f64>() < 0.0 { q = q.map(|x| -x) } v.extend(q) }
    } }
    let last = if keys.len() > 1 { keys.last()?.0 } else { 0.1 }; let times: Vec<f64> = if keys.len() > 1 { keys.iter().map(|k| k.0).collect() } else { vec![0.0, last] };
    let time = d.floats(&times, "SCALAR", 1, None); let x = &mut d.j["accessors"][time]; x["min"] = json!([0.0]); x["max"] = json!([last as f32]);
    // Dengan ayunan sendiri, sisa badannya dipotong sepanjang ayunan itu supaya putarannya tidak meloncat.
    if keys.len() > 1 { let still: Vec<Json> = a["channels"].as_array()?.clone(); for c in still {
        let i = c["sampler"].as_u64()? as usize; let path = c["target"]["path"].as_str()?; let kind = match path { "rotation" => "VEC4", "translation" | "scale" => "VEC3", _ => continue }; let each = if kind == "VEC4" { 4 } else { 3 };
        let v = d.read(a["samplers"][i]["output"].as_u64()? as usize)?.get(..each)?.to_vec(); let all: Vec<f64> = keys.iter().flat_map(|_| v.clone()).collect(); let o = d.floats(&all, kind, each, None); a["samplers"][i] = json!({"input": time, "output": o, "interpolation": "LINEAR"});
    } }
    for (n, v) in tracks {
        let v = if keys.len() > 1 { v } else { [v.clone(), v].concat() }; let o = d.floats(&v, "VEC4", 4, None); let s = list(&mut a, "samplers"); s.push(json!({"input": time, "output": o, "interpolation": "LINEAR"})); let i = s.len() - 1;
        for c in list(&mut a, "channels") { if c["target"]["node"].as_u64() == Some(n as u64) && c["target"]["path"] == "rotation" { c["sampler"] = json!(i) } }
    }
    list(&mut d.j, "animations").push(a); Some(())
}

// ------------------------------------------------------------ Berkas glTF

pub(crate) struct Doc { pub j: Json, pub bin: Vec<u8>, pub up: Vec<Option<usize>>, pub order: Vec<usize>, pub local: Vec<M>, pub world: Vec<M> }
/// Satu permukaan: letak titik di ruang dunia saat diam, dan tulang yang memegangnya.
pub(crate) struct Skin { pub mesh: usize, pub part: usize, pub node: usize, pub skin: Option<usize>, pub points: Vec<V>, pub hold: Vec<[(usize, f64); 4]> }

impl Doc {
    pub fn open(b: &[u8]) -> Option<Doc> {
        let n = u32::from_le_bytes(b.get(12..16)?.try_into().ok()?) as usize; let end = 20usize.checked_add(n)?;
        let j: Json = serde_json::from_slice(b.get(20..end)?).ok()?;
        let bin = b.get(end + 8..).unwrap_or(&[]).to_vec();
        let shut = |e: &Json| ["KHR_draco_mesh_compression", "EXT_meshopt_compression"].contains(&e.as_str().unwrap_or(""));
        if j["extensionsRequired"].as_array().is_some_and(|a| a.iter().any(shut)) || j["buffers"].as_array()?.len() != 1 || !j["buffers"][0]["uri"].is_null() { return None }
        let mut d = Doc { j, bin, up: vec![], order: vec![], local: vec![], world: vec![] };
        d.link()?; Some(d)
    }
    /// Susunan induk-anak dan letak tiap simpul.
    pub fn link(&mut self) -> Option<()> {
        let nodes = self.j["nodes"].as_array()?; let n = nodes.len();
        self.local = nodes.iter().map(matrix).collect(); self.up = vec![None; n]; self.world = self.local.clone(); self.order = vec![];
        let scene = self.j["scene"].as_u64().unwrap_or(0) as usize;
        let mut stack: Vec<usize> = ids(&self.j["scenes"][scene]["nodes"]); stack.retain(|x| *x < n); let mut seen = vec![false; n];
        while let Some(x) = stack.pop() {
            if std::mem::replace(&mut seen[x], true) { return None }
            if let Some(p) = self.up[x] { self.world[x] = mul(&self.local[x], &self.world[p]) }
            self.order.push(x);
            for k in ids(&nodes[x]["children"]) { if k >= n { return None } self.up[k] = Some(x); stack.push(k) }
        }
        Some(())
    }
    pub fn name(&self, i: usize) -> &str { self.j["nodes"][i]["name"].as_str().unwrap_or("") }

    pub fn read(&self, a: usize) -> Option<Vec<f64>> {
        let a = &self.j["accessors"][a]; if !a["sparse"].is_null() { return None }
        let each = match a["type"].as_str()? { "SCALAR" => 1, "VEC2" => 2, "VEC3" => 3, "VEC4" => 4, "MAT4" => 16, _ => return None };
        let kind = a["componentType"].as_u64()?; let size = match kind { 5120 | 5121 => 1, 5122 | 5123 => 2, 5125 | 5126 => 4, _ => return None };
        let count = a["count"].as_u64()? as usize; let v = &self.j["bufferViews"][a["bufferView"].as_u64()? as usize];
        let start = (v["byteOffset"].as_u64().unwrap_or(0) + a["byteOffset"].as_u64().unwrap_or(0)) as usize; let stride = v["byteStride"].as_u64().map_or(each * size, |x| x as usize);
        if count > 12_000_000 || (count > 0 && start.checked_add((count - 1).checked_mul(stride)?)?.checked_add(each * size)? > self.bin.len()) { return None }
        let full = if a["normalized"] == true { match kind { 5120 => 127.0, 5121 => 255.0, 5122 => 32767.0, 5123 => 65535.0, _ => 1.0 } } else { 1.0 };
        let mut out = Vec::with_capacity(count * each);
        for i in 0..count { for k in 0..each {
            let b = &self.bin[start + i * stride + k * size..];
            out.push(match kind { 5120 => (b[0] as i8 as f64 / full).max(-1.0), 5121 => b[0] as f64 / full, 5122 => (i16::from_le_bytes([b[0], b[1]]) as f64 / full).max(-1.0), 5123 => u16::from_le_bytes([b[0], b[1]]) as f64 / full,
                5125 => u32::from_le_bytes([b[0], b[1], b[2], b[3]]) as f64, _ => f32::from_le_bytes([b[0], b[1], b[2], b[3]]) as f64 });
        } }
        Some(out)
    }
    pub fn add(&mut self, bytes: &[u8], part: u32, kind: &str, count: usize, target: Option<u32>) -> usize {
        while self.bin.len() % 4 != 0 { self.bin.push(0) }
        let mut v = json!({"buffer": 0, "byteOffset": self.bin.len(), "byteLength": bytes.len()}); if let Some(t) = target { v["target"] = json!(t) }
        self.bin.extend(bytes);
        let views = list(&mut self.j, "bufferViews"); views.push(v); let view = views.len() - 1;
        let all = list(&mut self.j, "accessors"); all.push(json!({"bufferView": view, "componentType": part, "count": count, "type": kind})); all.len() - 1
    }
    pub fn floats(&mut self, v: &[f64], kind: &str, each: usize, target: Option<u32>) -> usize { let f: Vec<f32> = v.iter().map(|x| *x as f32).collect(); self.add(bytemuck::cast_slice(&f), 5126, kind, v.len() / each, target) }
    pub fn node(&mut self, n: Json, parent: Option<usize>) -> usize {
        let all = list(&mut self.j, "nodes"); all.push(n); let id = all.len() - 1;
        if let Some(p) = parent { list(&mut all[p], "children").push(json!(id)) }
        id
    }

    /// Semua permukaan yang tampil. Letaknya di pose saat kulit dipasang.
    pub fn skins(&self, back: &HashMap<(usize, usize), M>) -> Vec<Skin> {
        let mut out = vec![]; let mut total = 0;
        for &n in &self.order {
            let node = &self.j["nodes"][n]; let Some(m) = node["mesh"].as_u64() else { continue }; let skin = node["skin"].as_u64().map(|x| x as usize);
            let joints = skin.map(|s| ids(&self.j["skins"][s]["joints"])).unwrap_or_default();
            for (k, p) in self.j["meshes"][m as usize]["primitives"].as_array().into_iter().flatten().enumerate() {
                if p["mode"].as_u64().unwrap_or(4) != 4 { continue }
                let Some(at) = p["attributes"]["POSITION"].as_u64().and_then(|a| self.read(a as usize)) else { continue };
                total += at.len() / 3; if total > 6_000_000 { return out }
                let get = |k: &str| p["attributes"][k].as_u64().and_then(|a| self.read(a as usize));
                let hold: Vec<[(usize, f64); 4]> = match (skin, get("JOINTS_0"), get("WEIGHTS_0")) {
                    (Some(_), Some(j), Some(w)) if j.len() == w.len() && !joints.is_empty() => j.chunks_exact(4).zip(w.chunks_exact(4)).map(|(j, w)| std::array::from_fn(|i| (joints.get(j[i] as usize).copied().unwrap_or(joints[0]), w[i]))).collect(),
                    _ => vec![[(n, 1.0), (n, 0.0), (n, 0.0), (n, 0.0)]; at.len() / 3],
                };
                let place = skin.and_then(|s| back.get(&(s, usize::MAX))).copied().unwrap_or(self.world[n]);
                out.push(Skin { mesh: m as usize, part: k, node: n, skin, points: at.chunks_exact(3).map(|v| point(&place, [v[0], v[1], v[2]])).collect(), hold });
            }
        }
        out
    }
    pub fn pack(mut self) -> Vec<u8> { while self.bin.len() % 4 != 0 { self.bin.push(0) } self.j["buffers"][0]["byteLength"] = json!(self.bin.len()); crate::mesh::pack(&self.j.to_string(), &self.bin) }
}
pub(crate) fn list<'a>(j: &'a mut Json, key: &str) -> &'a mut Vec<Json> { if !j[key].is_array() { j[key] = json!([]) } j[key].as_array_mut().unwrap() }
pub(crate) fn ids(j: &Json) -> Vec<usize> { j.as_array().into_iter().flatten().filter_map(|x| x.as_u64()).map(|x| x as usize).collect() }
fn matrix(n: &Json) -> M {
    let get = |k: &str, d: &[f64]| -> Vec<f64> { n[k].as_array().map(|a| a.iter().map(|x| x.as_f64().unwrap_or(0.0)).collect::<Vec<_>>()).filter(|a| a.len() == d.len()).unwrap_or_else(|| d.to_vec()) };
    if n["matrix"].is_array() { return get("matrix", &I).try_into().unwrap() }
    let (t, q, s) = (get("translation", &[0.; 3]), get("rotation", &[0., 0., 0., 1.]), get("scale", &[1.; 3]));
    crate::usdz::joined_trs([t[0], t[1], t[2]], [q[3], q[0], q[1], q[2]], [s[0], s[1], s[2]])
}

// ------------------------------------------------------------ Mengenali tulang

#[derive(Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Debug)]
enum Part { Hips, Spine, Neck, Head, Jaw, Eye, Collar, Upper, Fore, Hand, Finger, Thigh, Shin, Foot, Toe }
use Part::*;

/// Nama tulang dari berbagai aplikasi (Mixamo, Blender, VRM, Unreal, Daz, Biped), beserta sisinya: 0 kiri, 1 kanan.
fn meaning(name: &str) -> Option<(Part, Option<usize>)> {
    let mut words: Vec<String> = vec![]; let mut last = ' ';
    for c in name.rsplit(':').next().unwrap_or(name).chars() {
        if !c.is_ascii_alphanumeric() { last = ' '; continue }
        let split = words.is_empty() || last == ' ' || (c.is_ascii_uppercase() && last.is_ascii_lowercase()) || c.is_ascii_digit() != last.is_ascii_digit();
        if split { words.push(String::new()) }
        words.last_mut().unwrap().push(c.to_ascii_lowercase()); last = c;
    }
    // Biped dan Daz menempelkan huruf sisinya di depan kata.
    let mut side = None;
    words.retain(|w| match w.as_str() { "l" | "left" | "lf" | "lft" | "lt" => { side = side.or(Some(0)); false } "r" | "right" | "rt" | "rgt" => { side = side.or(Some(1)); false } _ => true });
    if words.iter().any(|w| ["ik", "pole", "target", "ctrl", "control", "twist", "roll", "end", "nub", "helper", "top", "hair", "cloth", "skirt", "sleeve", "weapon", "prop", "tail", "wing", "ear", "tongue", "teeth", "brow", "lid", "lash"].contains(&w.as_str())) { return None }
    let s: String = words.iter().filter(|w| !w.bytes().all(|b| b.is_ascii_digit()) && !["def", "org", "mch", "joint", "jnt", "bone", "skeleton", "bip", "j", "b", "c", "cc", "base", "sec", "character", "mixamorig"].contains(&w.as_str())).cloned().collect();
    let has = |all: &[&str]| all.iter().any(|w| s.contains(w));
    let part = if has(&["thumb", "index", "pinky", "little", "finger"]) || ["middle", "ring", "mid"].iter().any(|w| s.starts_with(w)) || s.ends_with("middle") || s.ends_with("ring") { Finger }
        else if has(&["jaw", "lowermouth", "mouthlower"]) { Jaw } else if s == "eye" || s == "eyeball" { Eye }
        else if has(&["toe"]) || s == "ball" { Toe } else if has(&["foot", "ankle"]) { Foot } else if has(&["forearm", "lowerarm", "armlower", "elbow", "lowarm"]) { Fore }
        else if has(&["hand", "wrist"]) { Hand } else if has(&["shoulder", "clavicle", "collar"]) { Collar } else if has(&["arm", "shldr", "bicep"]) { Upper }
        else if has(&["thigh", "upleg", "upperleg", "legupper", "femur"]) || (s == "hip" && side.is_some()) { Thigh } else if has(&["shin", "calf", "leg", "knee"]) { Shin }
        else if s.starts_with("head") { Head } else if s.starts_with("neck") { Neck } else if has(&["hip", "pelvis"]) { Hips } else if has(&["spine", "chest", "torso", "abdomen", "waist", "rib", "body"]) { Spine } else { return None };
    if matches!(part, Collar | Upper | Fore | Hand | Finger | Thigh | Shin | Foot | Toe) && side.is_none() { return None }
    Some((part, side))
}

struct Bones {
    /// Pose diam tiap simpul di ruang dunia, dan induk logisnya bila bukan induk di berkas.
    rest: Vec<M>, back: HashMap<(usize, usize), M>, skins: Vec<Skin>,
    hips: usize, spine: Vec<usize>, neck: Option<usize>, head: Option<usize>, jaw: Option<usize>, eyes: Vec<usize>,
    collar: [Option<usize>; 2], arm: [Option<[usize; 3]>; 2], fingers: [Vec<usize>; 2], leg: [Option<[usize; 3]>; 2], toe: [Option<usize>; 2],
    /// Ukuran badan: lantai, tinggi, dan sudut lengan supaya tangan tidak menembus badan.
    floor: f64, tall: f64, out: f64, extra: BTreeMap<usize, usize>, who: Persona,
}
fn at(m: &M) -> V { [m[12], m[13], m[14]] }
fn far(a: V, b: V) -> f64 { let d = less(a, b); dot(d, d).sqrt() }
fn dot(a: V, b: V) -> f64 { a[0] * b[0] + a[1] * b[1] + a[2] * b[2] }
fn plus(a: V, b: V, k: f64) -> V { std::array::from_fn(|i| a[i] + b[i] * k) }
fn flat(m: &M) -> M { let mut m = *m; m[12] = 0.; m[13] = 0.; m[14] = 0.; m }
fn with(m: &M, p: V) -> M { let mut m = flat(m); m[12] = p[0]; m[13] = p[1]; m[14] = p[2]; m }
/// Bagian [a] yang tegak lurus terhadap arah [d].
fn beside(a: V, d: V) -> V { plus(a, d, -dot(a, d)) }

impl Bones {
    fn find(d: &mut Doc) -> Option<Bones> {
        // Pose saat kulit dipasang lebih bersih daripada pose simpulnya, yang bisa sedang di tengah gerakan.
        let mut rest: Vec<Option<M>> = vec![None; d.world.len()]; let mut back = HashMap::new(); let mut joints: Vec<usize> = vec![];
        for (s, skin) in d.j["skins"].as_array().cloned().unwrap_or_default().iter().enumerate() {
            let all = ids(&skin["joints"]); if all.is_empty() || all.iter().any(|x| *x >= d.world.len()) { return None }
            let inv: Vec<M> = match skin["inverseBindMatrices"].as_u64() { Some(a) => d.read(a as usize)?.chunks_exact(16).map(|m| m.try_into().unwrap()).collect(), None => vec![I; all.len()] };
            if inv.len() < all.len() { return None }
            let bind: Vec<M> = inv.iter().map(inverse).collect();
            let top = all.iter().copied().find(|x| d.up[*x].is_none_or(|p| !all.contains(&p))).unwrap();
            let user = d.order.iter().copied().find(|n| d.j["nodes"][*n]["skin"].as_u64() == Some(s as u64));
            // Ruang kulitnya berbeda menurut aplikasi pembuatnya; dipilih yang paling dekat dengan letak tulangnya.
            let guess = [Some(I), user.map(|n| d.world[n]), d.up[top].map(|p| d.world[p]), Some(mul(&inv[all.iter().position(|x| *x == top)?], &d.world[top]))];
            let miss = |g: &M| all.iter().zip(&bind).map(|(j, b)| far(at(&mul(b, g)), at(&d.world[*j]))).sum::<f64>();
            let g = guess.into_iter().flatten().min_by(|a, b| (miss(a) * 0.999).total_cmp(&miss(b)))?;
            back.insert((s, usize::MAX), g);
            for (k, j) in all.iter().enumerate() { back.insert((s, *j), inv[k]); if rest[*j].is_none() { rest[*j] = Some(mul(&bind[k], &g)); joints.push(*j) } }
        }
        let full = joints.is_empty(); if full { joints = d.order.clone() }
        for &n in &d.order { if rest[n].is_none() { rest[n] = Some(d.up[n].map_or(d.local[n], |p| mul(&d.local[n], &rest[p].unwrap()))) } }
        let rest: Vec<M> = rest.into_iter().zip(&d.world).map(|(r, w)| r.unwrap_or(*w)).collect();
        // Kerangka tanpa bobot (hanya simpul) juga boleh, asal namanya jelas.
        let skins = d.skins(&back);
        let (mut low, mut high) = ([f64::MAX; 3], [f64::MIN; 3]);
        for s in &skins { for p in &s.points { for i in 0..3 { low[i] = low[i].min(p[i]); high[i] = high[i].max(p[i]) } } }
        let tall = high[1] - low[1]; if !(tall > 1e-6 && tall.is_finite()) { return None }
        let mut b = Bones { rest, back, skins, hips: 0, spine: vec![], neck: None, head: None, jaw: None, eyes: vec![], collar: [None; 2], arm: [None; 2], fingers: [vec![], vec![]], leg: [None; 2], toe: [None; 2], floor: low[1], tall, out: 0.0, extra: BTreeMap::new(), who: Persona::default() };
        if !b.by_name(d, &joints) && (full || !b.by_shape(d, &joints)) { return None }
        // Tegak seperti orang: kepala atau lengan di atas pinggul, kaki di bawahnya.
        let y = |n: usize| at(&b.rest[n])[1]; let hip = y(b.hips);
        if b.leg.iter().flatten().any(|l| y(l[2]) > y(l[0]) - 0.04 * tall || y(l[0]) > hip + 0.2 * tall) { return None }
        let top = b.head.or(b.arm[0].map(|a| a[0]))?; let lean = less(at(&b.rest[top]), at(&b.rest[b.hips])); if lean[1] < 0.08 * tall || lean[1] < lean[0].hypot(lean[2]) { return None }
        // Burung dan ikan juga punya ruas kiri-kanan, tetapi bukan tangan.
        if !b.arms() && joints.iter().any(|n| { let s = d.name(*n).to_lowercase(); ["wing", "feather", "beak", "fin_", "_fin"].iter().any(|w| s.contains(w)) }) { return None }
        Some(b)
    }
    fn legs(&self) -> bool { self.leg.iter().all(|x| x.is_some()) }
    fn arms(&self) -> bool { self.arm.iter().all(|x| x.is_some()) }

    fn by_name(&mut self, d: &Doc, joints: &[usize]) -> bool {
        let depth = |mut n: usize| { let mut k = 0; while let Some(p) = d.up[n] { n = p; k += 1 } k };
        let mut all: Vec<(usize, usize, Part, Option<usize>)> = joints.iter().filter_map(|n| meaning(d.name(*n)).map(|(p, s)| (depth(*n), *n, p, s))).collect(); all.sort();
        if joints.iter().any(|n| { let s = d.name(*n).to_lowercase(); ["hind", "paw", "hoof", "frontleg", "front_leg", "backleg"].iter().any(|w| s.contains(w)) }) { return false }
        // Kerangka kedua (misalnya baju) memakai nama yang sama; yang pertama yang memimpin.
        let mut names: HashMap<String, usize> = HashMap::new(); let mut extra = BTreeMap::new();
        for n in joints { let k = d.name(*n).to_string(); if k.is_empty() { continue } if let Some(f) = names.get(&k) { extra.insert(*n, *f); } else { names.insert(k, *n); } }
        all.retain(|x| !extra.contains_key(&x.1));
        let pick = |part: Part, side: Option<usize>| -> Vec<usize> { all.iter().filter(|x| x.2 == part && (side.is_none() || x.3 == side)).map(|x| x.1).collect() };
        for s in 0..2 {
            let chain = |parts: [Part; 3]| -> Option<[usize; 3]> {
                let v = parts.map(|p| pick(p, Some(s)));
                if let [Some(a), Some(b), Some(c)] = [v[0].first(), v[1].first(), v[2].first()] { return Some([*a, *b, *c]) }
                // "lengan_1, lengan_2, lengan_3": urutannya yang menentukan.
                let mut run: Vec<usize> = v.concat(); run.sort_by_key(|n| depth(*n));
                let mut out = [*run.first()?, *run.get(1)?, 0]; out[2] = run.get(2).copied().or_else(|| d.up.iter().position(|u| *u == Some(out[1])))?; Some(out)
            };
            self.arm[s] = chain([Upper, Fore, Hand]); self.leg[s] = chain([Thigh, Shin, Foot]);
            self.collar[s] = pick(Collar, Some(s)).first().copied(); self.fingers[s] = pick(Finger, Some(s));
            let foot = self.leg[s].map(|l| l[2]); self.toe[s] = pick(Toe, Some(s)).first().copied().filter(|t| Some(*t) != foot);
        }
        for l in [self.arm, self.leg] { if l.iter().flatten().any(|c| c[0] == c[1] || c[1] == c[2] || far(at(&self.rest[c[0]]), at(&self.rest[c[1]])) < 0.01 * self.tall || far(at(&self.rest[c[1]]), at(&self.rest[c[2]])) < 0.01 * self.tall) { return false } }
        if !(self.arms() || self.legs()) { return false }
        self.head = pick(Head, None).first().copied(); self.neck = pick(Neck, None).first().copied(); self.jaw = pick(Jaw, None).first().copied(); self.eyes = pick(Eye, None);
        self.extra = extra;
        let under = |a: usize, mut n: usize| loop { if n == a { return true } match d.up[n] { Some(p) => n = p, None => return false } };
        let thighs: Vec<usize> = self.leg.iter().flatten().map(|l| l[0]).collect();
        let mut spine = pick(Spine, None);
        let hips = pick(Hips, None).into_iter().find(|h| thighs.iter().all(|t| under(*h, *t))).or_else(|| spine.first().copied().filter(|h| thighs.iter().all(|t| under(*h, *t))))
            .or_else(|| { let mut n = *thighs.first()?; loop { n = d.up[n]?; if thighs.iter().all(|t| under(n, *t)) { return Some(n) } } }).or_else(|| spine.first().copied());
        let Some(hips) = hips else { return false };
        let chest: Vec<usize> = self.arm.iter().flatten().map(|a| a[0]).chain(self.head).collect();
        spine.retain(|s| *s != hips && under(hips, *s) && chest.iter().any(|c| under(*s, *c)));
        self.hips = hips; self.spine = spine; true
    }

    /// Tanpa nama yang jelas, anggota badan dikenali dari letak dan susunan tulangnya.
    fn by_shape(&mut self, d: &Doc, joints: &[usize]) -> bool {
        let (h, floor) = (self.tall, self.floor); let p = |n: usize| at(&self.rest[n]);
        let leaf: Vec<usize> = joints.iter().copied().filter(|n| !joints.iter().any(|k| d.up[*k] == Some(*n))).collect();
        let middle = { let x: f64 = joints.iter().map(|n| p(*n)[0]).sum::<f64>() / joints.len() as f64; x };
        let path = |mut n: usize| { let mut v = vec![n]; while let Some(u) = d.up[n].filter(|u| joints.contains(u)) { v.push(u); n = u } v.reverse(); v };
        // Pasangan ujung kiri dan kanan yang setangkup.
        let pair = |ok: &dyn Fn(usize) -> bool, score: &dyn Fn(usize) -> f64| -> Option<(usize, usize)> {
            let v: Vec<usize> = leaf.iter().copied().filter(|n| ok(*n)).collect(); let mut best: Option<(f64, usize, usize)> = None;
            for &a in v.iter().filter(|a| p(**a)[0] > middle + 0.02 * h) { for &b in v.iter().filter(|b| p(**b)[0] < middle - 0.02 * h) {
                let (x, y) = (p(a), p(b)); if ((x[0] + y[0]) / 2.0 - middle).abs() > 0.06 * h || (x[1] - y[1]).abs() > 0.08 * h || (x[2] - y[2]).abs() > 0.12 * h || path(a).len() != path(b).len() { continue }
                let s = score(a); if best.is_none_or(|k| s > k.0) { best = Some((s, a, b)) }
            } }
            best.map(|b| (b.1, b.2))
        };
        // Dua ruas terpanjang yang bersambung adalah lengan atas-bawah atau paha-betis.
        let limb = |tip: usize, from: usize| -> Option<[usize; 3]> { let v: Vec<usize> = path(tip).into_iter().skip_while(|n| *n != from).skip(1).collect(); v.windows(3).map(|w| [w[0], w[1], w[2]]).max_by(|a, b| { let s = |w: &[usize; 3]| far(p(w[0]), p(w[1])).min(far(p(w[1]), p(w[2]))); s(a).total_cmp(&s(b)) }).filter(|w| far(p(w[0]), p(w[1])) > 0.03 * h) };
        let join = |a: usize, b: usize| path(a).into_iter().zip(path(b)).take_while(|(x, y)| x == y).last().map(|x| x.0);
        let Some((l, r)) = pair(&|n| p(n)[1] < floor + 0.2 * h, &|n| -p(n)[1]) else { return false }; let Some(hips) = join(l, r) else { return false };
        let (Some(a), Some(b)) = (limb(l, hips), limb(r, hips)) else { return false }; self.leg = [Some(a), Some(b)];
        let used: Vec<usize> = path(l).into_iter().chain(path(r)).collect(); let hip = p(hips)[1];
        self.toe = [l, r].map(|t| Some(t)); for s in 0..2 { if self.toe[s] == self.leg[s].map(|x| x[2]) { self.toe[s] = None } }
        let mut chest = hips;
        if let Some((l, r)) = pair(&|n| p(n)[1] > hip - 0.25 * h && !path(n).iter().any(|x| used.contains(x) && *x != hips && !path(hips).contains(x)), &|n| (p(n)[0] - middle).abs()) {
            if let Some(c) = join(l, r) { if let (Some(a), Some(b)) = (limb(l, c), limb(r, c)) {
                chest = c; self.arm = [Some(a), Some(b)];
                for (s, a) in [a, b].into_iter().enumerate() { self.collar[s] = path(a[0]).into_iter().rev().nth(1).filter(|x| *x != c); self.fingers[s] = joints.iter().copied().filter(|n| *n != a[2] && path(*n).contains(&a[2])).collect(); }
            } }
        }
        self.hips = hips; self.spine = path(chest).into_iter().skip_while(|n| *n != hips).skip(1).collect();
        if let Some(top) = leaf.iter().copied().filter(|n| path(*n).contains(&chest) && (p(*n)[0] - middle).abs() < 0.06 * h && p(*n)[1] > p(chest)[1]).max_by(|a, b| p(*a)[1].total_cmp(&p(*b)[1])) {
            let v: Vec<usize> = path(top).into_iter().skip_while(|n| *n != chest).skip(1).collect();
            match v.len() { 0 => {} 1 => self.head = Some(v[0]), _ => { self.neck = Some(v[0]); self.head = Some(v[1]) } }
        }
        true
    }

    // -------------------------------------------------------- Menempatkan badan

    /// Badan dihadapkan ke depan, berdiri di titik nol, dan diukur.
    fn settle(&mut self, d: &mut Doc) {
        let p = |n: usize| at(&self.rest[n]);
        let sides = [self.leg.map(|l| l.map(|l| p(l[0]))), self.arm.map(|l| l.map(|l| p(l[0])))];
        let mut left = [0.0; 3]; for s in &sides { if let [Some(a), Some(b)] = s { left = plus(left, less(*a, *b), 1.0) } }
        // Tanpa nama, kiri dan kanan bisa tertukar; arah telapak kaki yang menentukan.
        let ahead = cross(left, [0., 1., 0.]);
        let toes: V = (0..2).filter_map(|s| { let l = self.leg[s]?; let a = p(l[2]); let mut sum = [0.; 3]; let mut n = 0.0;
            if let Some(t) = self.toe[s] { return Some(less(p(t), a)) }
            for k in &self.skins { for (x, h) in k.points.iter().zip(&k.hold) { if x[1] < self.floor + 0.05 * self.tall && h.iter().any(|h| h.0 == l[2] && h.1 > 0.5) { sum = plus(sum, less(*x, a), 1.0); n += 1.0 } } }
            (n > 0.0).then(|| sum.map(|v| v / n)) }).fold([0.; 3], |a, b| plus(a, b, 1.0));
        let named = self.leg.iter().chain(&self.arm).flatten().any(|l| meaning(d.name(l[0])).is_some());
        let ahead = if !named && dot(ahead, toes) < -1e-4 * self.tall * self.tall { self.leg.swap(0, 1); self.arm.swap(0, 1); self.toe.swap(0, 1); self.collar.swap(0, 1); self.fingers.swap(0, 1); ahead.map(|x| -x) } else { ahead };
        let yaw = (ahead[0].atan2(ahead[2]).to_degrees() / 15.0).round() * 15.0; let yaw = if yaw.abs() < 20.0 { 0.0 } else { yaw };
        let hip = at(&self.rest[self.hips]);
        let turn = mul(&shift([-hip[0], -self.floor, -hip[2]]), &spin(1, -yaw));
        // Simpul baru di puncak membawa seluruh isi adegan.
        let scene = d.j["scene"].as_u64().unwrap_or(0) as usize; let tops = d.j["scenes"][scene]["nodes"].clone(); let (t, q, _) = split(&turn);
        let root = d.node(json!({"name": "studio", "children": tops, "translation": t, "rotation": [q[1], q[2], q[3], q[0]]}), None); d.j["scenes"][scene]["nodes"] = json!([root]);
        d.link(); self.rest.push(I);
        for m in &mut self.rest { *m = mul(m, &turn) } self.rest[root] = turn;
        for ((_, j), g) in self.back.iter_mut() { if *j == usize::MAX { *g = mul(g, &turn) } }
        for s in &mut self.skins { for p in &mut s.points { *p = point(&turn, *p) } }
        self.floor = 0.0;
        // Lengan dibuka secukupnya supaya tangan lewat di samping pinggul, bukan menembusnya.
        if let Some(a) = self.arm[0] {
            let p = a.map(|n| at(&self.rest[n])); let len = far(p[0], p[1]) + far(p[1], p[2]);
            let trunk: Vec<usize> = [self.hips].into_iter().chain(self.spine.iter().copied()).chain(self.leg.iter().flatten().map(|l| l[0])).collect();
            let mut wide: Vec<f64> = self.skins.iter().flat_map(|s| s.points.iter().zip(&s.hold)).filter(|(x, h)| x[1] < p[0][1] - 0.45 * len && x[1] > p[0][1] - 1.1 * len && h.iter().any(|h| h.1 > 0.5 && trunk.contains(&h.0))).map(|(x, _)| x[0].abs()).collect();
            wide.sort_by(f64::total_cmp); let wide = wide.get(wide.len() * 97 / 100).copied().unwrap_or(0.0);
            self.out = ((wide + 0.035 * self.tall - p[0][0].abs()) / len).clamp(0.09, 0.75).asin().to_degrees();
        }
    }

    /// Titik asal jurus dan semburan roket. Sumbu z-nya menunjuk ke arah tembakan; jenis dan warnanya ditulis di namanya.
    fn arm_up(&mut self, d: &mut Doc) {
        let h = self.tall; let color = crate::base::take(&self.who.color.chars().filter(|c| c.is_ascii_hexdigit()).collect::<String>(), 6); let color = if color.len() == 6 { color } else { "66CCFF".into() };
        let chest = self.spine.last().copied().unwrap_or(self.hips); let at_ = |n: usize| at(&self.rest[n]); let mut all: Vec<(String, usize, V, V)> = vec![];
        let front = |n: usize, y: f64, wide: f64| self.skins.iter().flat_map(|s| s.points.iter().zip(&s.hold)).filter(|(p, by)| (p[1] - y).abs() < 0.03 * h && p[0].abs() < wide && by.iter().any(|b| b.0 == n && b.1 > 0.3)).map(|(p, _)| p[2]).fold(f64::MIN, f64::max);
        let from = match self.who.power {
            Power::TIDAK_ADA | Power::TINJU => None,
            Power::SINAR_MATA => self.head.map(|n| { let y = self.eyes.first().map_or(at_(n)[1] + (h - at_(n)[1]) * 0.48, |e| at_(*e)[1]); let z = front(n, y, 0.06 * h); (n, [0.0, y, if z > f64::MIN { z } else { at_(n)[2] + 0.06 * h }], [0., 0., 1.]) }),
            Power::API => self.head.map(|n| { let y = at_(n)[1] + (h - at_(n)[1]) * 0.24; let z = front(n, y, 0.05 * h); (n, [0.0, y, if z > f64::MIN { z } else { at_(n)[2] + 0.06 * h }], [0., 0., 1.]) }),
            Power::SINAR_DADA => { let y = self.arm[0].map_or(0.72 * h, |a| at_(a[0])[1] - 0.05 * h); let z = front(chest, y, 0.06 * h); Some((chest, [0.0, y, if z > f64::MIN { z } else { at_(chest)[2] + 0.09 * h }], [0., 0., 1.])) }
            Power::HANTAMAN => Some((self.hips, [0.0, 0.02 * h, 0.3 * h], [0., 1., 0.])),
            _ => self.arm[1].map(|a| { let to = unit(less(at_(a[2]), at_(a[1]))); (a[1], plus(at_(a[2]), to, 0.05 * h), to) }),
        };
        if let Some((n, p, z)) = from { all.push((format!("studio asal {} {color}", self.who.power.name()), n, p, z)) }
        if self.who.flight != Flight::TIDAK_BISA { for (s, l) in self.leg.iter().enumerate() { if let Some(l) = l { let p = at_(l[2]); all.push((format!("studio jet {s}"), l[2], [p[0], 0.01 * h, p[2] + 0.01 * h], [0., -1., 0.])) } } }
        for (name, n, p, z) in all {
            let x = if z[0].abs() < 0.9 { unit(beside([1., 0., 0.], z)) } else { unit(beside([0., 1., 0.], z)) }; let y = cross(z, x); let place = [x[0], x[1], x[2], 0., y[0], y[1], y[2], 0., z[0], z[1], z[2], 0., p[0], p[1], p[2], 1.];
            let (t, q, s) = split(&mul(&place, &inverse(&self.rest[n]))); d.node(json!({"name": name, "translation": t, "rotation": [q[1], q[2], q[3], q[0]], "scale": s}), Some(n)); self.rest.push(place);
        }
        d.link();
    }

    // -------------------------------------------------------- Pose

    /// Letak semua simpul untuk satu pose. Yang tidak dikenali ikut induknya.
    fn pose(&self, d: &Doc, f: &Frame) -> Vec<M> {
        let mut g: Vec<Option<M>> = vec![None; self.rest.len()];
        let put = |g: &mut Vec<Option<M>>, n: usize, over: Option<usize>, turn: &M| -> V {
            let p = at(&self.rest[n]); let p = match over { Some(o) => point(&g[o].unwrap(), point(&inverse(&self.rest[o]), p)), None => p };
            g[n] = Some(with(&mul(&flat(&self.rest[n]), turn), p)); p
        };
        let h = self.tall; let low = rot(f.pelvis);
        g[self.hips] = Some(with(&mul(&flat(&self.rest[self.hips]), &low), plus(at(&self.rest[self.hips]), f.hip, h)));
        let mut last = self.hips; let n = self.spine.len() as f64;
        for (k, s) in self.spine.iter().enumerate() { let t = (k + 1) as f64 / n; put(&mut g, *s, Some(last), &rot(std::array::from_fn(|i| f.pelvis[i] + (f.chest[i] - f.pelvis[i]) * t))); last = *s }
        let chest = if self.spine.is_empty() { low } else { rot(f.chest) };
        let look = |k: f64| rot(std::array::from_fn(|i| f.chest[i] + f.head[i] * k));
        let mut over = last;
        if let Some(n) = self.neck.filter(|n| Some(*n) != self.head) { put(&mut g, n, Some(over), &look(0.4)); over = n }
        if let Some(n) = self.head { put(&mut g, n, Some(over), &look(1.0)); }

        for s in 0..2 {
            let out = if s == 0 { 1.0 } else { -1.0 };
            if let Some(l) = self.leg[s] {
                let r = l.map(|n| at(&self.rest[n])); let (a, b) = (far(r[0], r[1]), far(r[1], r[2]));
                let side = |pole: V, u: V| unit(cross(beside(pole, u), u));
                let (u, v) = (unit(less(r[1], r[0])), unit(less(r[2], r[1]))); let hinge = side([0., 0., 1.], unit(less(r[2], r[0])));
                let from = put(&mut g, l[0], Some(self.hips), &I); let k = &f.legs[s];
                let mut to = less(k.at, from); let len = dot(to, to).sqrt().max(1e-9); let reach = len.clamp((a - b).abs() + 0.02 * a, 0.997 * (a + b)); to = to.map(|x| x / len);
                let x = (a * a - b * b + reach * reach) / (2.0 * reach); let y = (a * a - x * x).max(0.0).sqrt(); let pole = unit(beside([k.splay * out, 0.05, 1.], to));
                let knee = plus(plus(from, to, x), pole, y); let foot = plus(from, to, reach); let now = side(pole, to);
                put(&mut g, l[0], Some(self.hips), &aim(u, hinge, unit(less(knee, from)), now)); put(&mut g, l[1], Some(l[0]), &aim(v, hinge, unit(less(foot, knee)), now));
                put(&mut g, l[2], Some(l[1]), &mul(&spin(0, k.pitch), &spin(1, out * k.splay * 40.0)));
                if let Some(t) = self.toe[s] { put(&mut g, t, Some(l[2]), &mul(&spin(0, k.toe), &spin(1, out * k.splay * 40.0))); }
            }
            if let Some(l) = self.arm[s] {
                let mut over = last; let k = &f.arms[s];
                if let Some(c) = self.collar[s] { put(&mut g, c, Some(over), &mul(&spin(2, out * k.shrug), &chest)); over = c }
                let r = l.map(|n| at(&self.rest[n])); let (a, b) = (far(r[0], r[1]), far(r[1], r[2])); let (u, v) = (unit(less(r[1], r[0])), unit(less(r[2], r[1])));
                let from = put(&mut g, l[0], Some(over), &I); let flip = |v: V| [v[0] * out, v[1], v[2]];
                let (up, fore) = match k.to {
                    Some(t) => {
                        let mut to = less(t, from); let len = dot(to, to).sqrt().max(1e-9); let reach = len.clamp((a - b).abs() + 0.05 * a, 0.995 * (a + b)); to = to.map(|x| x / len);
                        let x = (a * a - b * b + reach * reach) / (2.0 * reach); let y = (a * a - x * x).max(0.0).sqrt();
                        let elbow = plus(plus([0.; 3], to, x), unit(beside(flip([0.55, -1.0, -0.35]), to)), y); (unit(elbow), unit(less(to.map(|x| x * reach), elbow)))
                    }
                    None => { let m = |v: V| unit(point(&chest, flip(v))); (m(k.upper), m(k.fore)) }
                };
                // Siku menekuk ke arah lengan bawahnya; saat lurus, ke depan.
                let bend = |u: V, v: V| { let c = cross(u, v); if dot(c, c) > 0.004 { unit(c) } else { let c = cross(u, [0., 0., 1.]); if dot(c, c) > 0.01 { unit(c) } else { unit(cross(u, [0., 1., 0.])) } } };
                let (then, now) = (unit(cross(u, [0., 0., 1.])), bend(up, fore)); let twist = |k: f64| about(fore, k * out);
                put(&mut g, l[0], Some(over), &aim(u, then, up, now));
                let turn = aim(v, then, fore, now); put(&mut g, l[1], Some(l[0]), &mul(&turn, &twist(k.twist * 0.35)));
                let hand = mul(&turn, &twist(k.twist)); let bow = about(now, k.wrist); let hand = mul(&hand, &bow); put(&mut g, l[2], Some(l[1]), &hand);
                // Jari melengkung ke arah telapak, makin ke ujung makin dalam. Yang sudah melengkung dibiarkan.
                let palm = unit(cross(v, [0., 0., 1.])).map(|x| x * out); let axis = cross(v, palm);
                for n in &self.fingers[s] {
                    let name = d.name(*n).to_lowercase(); let thumb = name.contains("thumb"); let level = { let mut k = 1.0; let mut n = *n; while let Some(p) = d.up[n].filter(|p| self.fingers[s].contains(p)) { k += 1.0; n = p } k };
                    let over = d.up[*n].filter(|p| self.fingers[s].contains(p)).unwrap_or(l[2]); let curl = if thumb { k.curl.min(25.0) * 0.3 } else { k.curl };
                    put(&mut g, *n, Some(over), &mul(&about(axis, curl * level), &hand));
                }
            }
        }
        for (n, f) in &self.extra { if let Some(m) = g[*f] { g[*n] = Some(mul(&mul(&self.rest[*n], &inverse(&self.rest[*f])), &m)) } }
        for &n in &d.order { if g[n].is_none() { g[n] = Some(match d.up[n] { Some(p) => mul(&mul(&self.rest[n], &inverse(&self.rest[p])), &g[p].unwrap_or(self.rest[p])), None => self.rest[n] }) } }
        if f.tip != 0.0 { let t = spin(0, f.tip); for &n in &d.order { if d.up[n].is_some() { g[n] = g[n].map(|m| mul(&m, &t)) } } }
        g.into_iter().zip(&self.rest).map(|(g, r)| g.unwrap_or(*r)).collect()
    }

    // -------------------------------------------------------- Gerak

    fn stand(&self) -> Frame {
        let feet = |s: usize| self.leg[s].map_or([0.; 3], |l| at(&self.rest[l[2]])); let hip = |s: usize| self.leg[s].map_or(0.0, |l| at(&self.rest[l[0]])[0]);
        let leg = |s: usize| { let (f, h) = (feet(s), hip(s)); Step { at: [if f[0].abs() > h.abs() * 1.25 { h * 1.25 } else { f[0] }, f[1], 0.0], pitch: 0.0, toe: 0.0, splay: 0.12 } };
        Frame { hip: [0.0, -0.006, 0.0], pelvis: [0.; 3], chest: [0.; 3], head: [0.; 3], legs: [leg(0), leg(1)], arms: [self.hang(0.0, 14.0), self.hang(0.0, 14.0)], tip: 0.0 }
    }
    /// Pembawaan tokohnya, ditambahkan ke pose berdiri dan berjalan.
    fn habit(&self, f: &mut Frame, on: f64) {
        let mut lean = |p: V, c: V, h: V| for i in 0..3 { f.pelvis[i] += p[i] * on; f.chest[i] += c[i] * on; f.head[i] += h[i] * on };
        let (wide, open, low) = match self.who.gait {
            Gait::BIASA => return, Gait::GAGAH => { lean([0., 0., 0.], [-5., 0., 0.], [4., 0., 0.]); (1.45, 0.2, 0.0) } Gait::BERAT => { lean([4., 0., 0.], [11., 0., 0.], [-9., 0., 0.]); (1.6, 0.34, 0.02) }
            Gait::LINCAH => { lean([0.; 3], [2., 0., 0.], [-2., 0., 0.]); (1.0, 0.1, 0.0) } Gait::MENGENDAP => { lean([12., 0., 0.], [26., 0., 0.], [-24., 0., 0.]); (1.3, 0.16, 0.075) }
            Gait::KAKU => { f.chest = f.chest.map(|x| x * (1.0 - on)); f.head = f.head.map(|x| x * (1.0 - on)); (1.1, 0.06, 0.0) } Gait::ANGGUN => { f.pelvis[2] *= 1.0 + 1.6 * on; f.pelvis[1] *= 1.0 + on; f.hip[0] *= 1.0 + 1.5 * on; (0.55, 0.05, 0.0) }
        };
        f.hip[1] -= low * on; for l in &mut f.legs { l.at[0] *= 1.0 + (wide - 1.0) * on }
        for a in &mut f.arms { a.upper[0] += open * on; a.fore[0] += open * 0.4 * on; if matches!(self.who.gait, Gait::GAGAH | Gait::BERAT) { a.curl += 45.0 * on } if self.who.gait == Gait::KAKU { a.fore = [a.fore[0], -0.25, 1.0]; a.curl = 5.0 } }
    }
    /// Lengan menggantung: diayun ke depan sebesar [swing], siku ditekuk sebesar [bend], dalam derajat.
    fn hang(&self, swing: f64, bend: f64) -> Arm {
        let (o, a, b) = (self.out.to_radians(), swing.to_radians(), (swing + bend).to_radians());
        Arm { upper: [o.sin(), -a.cos() * o.cos(), a.sin() * o.cos()], fore: [o.sin() * 0.75, -b.cos() * o.cos(), b.sin() * o.cos()], ..Arm::default() }
    }

    fn walk(&self, p: f64, run: bool) -> Frame {
        let mut f = self.stand(); let h = self.tall; let (stride, _) = self.gait(run); let hold = if run { 0.36 } else { 0.6 };
        let long = self.leg[0].map_or(0.3 * h, |l| { let p = l.map(|n| at(&self.rest[n])); far(p[0], p[1]) + far(p[1], p[2]) }); let hip = self.leg[0].map_or(0.5 * h, |l| at(&self.rest[l[0]])[1]);
        let half = stride * hold / 2.0; let foot = 0.07 * h; let wave = |k: f64, o: f64| (std::f64::consts::TAU * (k * p + o)).sin();
        for s in 0..2 {
            let q = (p + 0.5 * s as f64).fract(); let k = &mut f.legs[s]; let base = k.at; let ease = |t: f64| t * t * (3.0 - 2.0 * t); let mix = |a: f64, b: f64, t: f64| a + (b - a) * t.clamp(0.0, 1.0);
            let (z, lift, pitch);
            if q < hold {
                // Menapak: tumit dulu, lalu rata, lalu mendorong dengan ujung kaki.
                let t = q / hold; z = half - 2.0 * half * t; let off = ease(((t - 0.62) / 0.38).clamp(0.0, 1.0));
                pitch = if t < 0.16 { mix(if run { -6.0 } else { -20.0 }, 0.0, t / 0.16) } else { off * 32.0 }; lift = foot * off * 0.75 + if t < 0.16 { 0.1 * foot * (1.0 - t / 0.16) } else { 0.0 };
            } else {
                let t = (q - hold) / (1.0 - hold); let v = -2.0 * half / hold * (1.0 - hold); let (t2, t3) = (t * t, t * t * t);
                z = (2.0 * t3 - 3.0 * t2 + 1.0) * -half + (t3 - 2.0 * t2 + t) * v + (3.0 * t2 - 2.0 * t3) * half + (t3 - t2) * v;
                lift = foot * 0.75 * (1.0 - ease(t)) + (std::f64::consts::PI * t).sin() * long * if run { 0.34 } else { 0.1 };
                pitch = if t < 0.35 { mix(32.0, 38.0, t / 0.35) } else { mix(38.0, if run { -6.0 } else { -20.0 }, ease((t - 0.35) / 0.65)) };
            }
            k.at = [base[0] * if run { 0.6 } else { 0.72 }, base[1] + lift, z + if run { -0.02 * h } else { 0.0 }]; k.pitch = pitch; k.toe = if q < hold && pitch > 0.0 { pitch * 0.15 } else { pitch * 0.6 }; k.splay = 0.05;
            let swing = -wave(1.0, 0.25 + 0.5 * s as f64 - 0.04) * if run { 42.0 } else { 20.0 };
            f.arms[s] = if run { self.hang(swing - 8.0, 88.0) } else { self.hang(swing - 2.0, 14.0 + (swing + 20.0) * 0.4) }; if run { f.arms[s].curl = 45.0 }
        }
        // Pinggul turun saat kedua kaki terbuka, supaya tungkai selalu sampai ke lantai.
        let need = ((0.985 * long).powi(2) - half * half).max(0.0).sqrt() + f.legs[0].at[1].min(f.legs[1].at[1]); let drop = ((hip - need) / h).clamp(0.004, 0.12);
        let bob = (std::f64::consts::TAU * 2.0 * (p - 0.04)).cos();
        f.hip = [wave(1.0, -0.05) * 0.011, if run { -0.03 - 0.018 * bob } else { -drop * (0.62 + 0.38 * bob) }, 0.0];
        f.pelvis = [if run { 8.0 } else { 2.0 }, wave(1.0, 0.25) * -5.0, wave(1.0, -0.02) * 2.5]; f.chest = [if run { 14.0 } else { 3.0 }, wave(1.0, 0.25) * 6.0, wave(1.0, -0.02) * -1.5]; f.head = [-f.chest[0] + 1.0, -f.chest[1] * 0.8, 0.0]; self.habit(&mut f, 1.0); if self.who.gait == Gait::LINCAH { f.hip[1] += 0.012 - 0.012 * bob } f
    }
    /// Panjang satu putaran langkah dan lamanya, supaya telapak kaki diam di lantai kantor.
    fn gait(&self, run: bool) -> (f64, f64) {
        let leg = self.leg[0].map_or(0.45 * self.tall, |l| at(&self.rest[l[0]])[1]); let speed = PACE / TALL * self.tall;
        if run { (leg * 2.2, 0.62) } else { let t = (match self.who.gait { Gait::BERAT => 1.6, Gait::LINCAH => 1.15, Gait::ANGGUN => 1.25, Gait::KAKU => 1.1, _ => 1.36 } * leg / speed).clamp(0.55, 1.2); (speed * t, t) }
    }

    fn seated(&self, t: f64, work: bool) -> Frame {
        let mut f = self.stand(); let k = self.tall / TALL; let h = self.tall; let w = |n: f64, o: f64| (std::f64::consts::TAU * (n * t + o)).sin();
        let back = -0.012; let hip = at(&self.rest[self.hips])[1]; let thigh = self.leg[0].map(|l| l.map(|n| at(&self.rest[n]))); let gap = thigh.map_or(0.0, |r| hip - r[0][1]);
        f.hip = [0.0, (CHAIR * k + 0.062 * h + gap - hip) / h, back]; f.pelvis = [-4.0, 0.0, 0.0]; f.chest = [if work { 9.0 } else { 2.0 } + w(1.0, 0.0) * 0.8, w(1.0, 0.3) * 1.5, 0.0]; f.head = [if work { 4.0 + w(2.0, 0.1) * 2.0 } else { w(1.0, 0.2) * 2.0 }, w(1.0, 0.6) * 5.0, 0.0];
        if let Some(r) = thigh { let (a, b) = (far(r[0], r[1]), far(r[1], r[2])); for s in 0..2 { let l = &mut f.legs[s]; let x = l.at[0]; l.at = [x * 1.1, l.at[1].max(CHAIR * k + 0.062 * h - b * 0.99), back * h + a * 0.97]; l.splay = 0.1 } }
        for s in 0..2 {
            let o = if s == 0 { 1.0 } else { -1.0 }; let side = s as f64 * 0.5;
            f.arms[s] = if work {
                let tap = (w(9.0, side)).max(0.0) * (0.4 + 0.6 * w(2.0, side + 0.1).abs()) * 0.016 * h;
                Arm { to: Some([o * (KEYS[0] * k + w(1.0, side) * 0.012 * h), KEYS[1] * k + 0.01 * h + tap, KEYS[2] * k]), twist: 78.0, curl: 16.0, wrist: 0.0, ..Arm::default() }
            } else if let Some(r) = thigh { Arm { to: Some([o * r[0][0].abs() * 1.15, CHAIR * k + 0.16 * h, back * h + far(r[0], r[1]) * 0.6]), twist: 70.0, curl: 14.0, ..Arm::default() } } else { self.hang(20.0, 60.0) };
        }
        f
    }

    /// Satu saat dari gerak bernama; [t] berjalan dari 0 sampai 1.
    fn act(&self, name: &str, t: f64) -> Frame {
        let mut f = self.stand(); let h = self.tall; let w = |n: f64, o: f64| (std::f64::consts::TAU * (n * t + o)).sin(); let rise = |a: f64, b: f64| { let x = ((t - a) / (b - a)).clamp(0.0, 1.0); x * x * (3.0 - 2.0 * x) }; let hump = rise(0.0, 0.18) * (1.0 - rise(0.82, 1.0));
        // Napas dan berat badan yang berpindah pelan.
        f.hip[0] = w(1.0, 0.0) * 0.006; f.pelvis[2] = w(1.0, 0.0) * 0.8; f.chest = [w(2.0, 0.0) * 0.9, w(1.0, 0.2) * 1.2, -w(1.0, 0.0) * 0.6]; f.head = [w(2.0, 0.3) * 1.2, w(1.0, 0.1) * 5.0, w(1.0, 0.4) * 1.2];
        for s in 0..2 { f.arms[s] = self.hang(1.0 + w(2.0, 0.1 + 0.1 * s as f64) * 1.5, 14.0 + w(1.0, 0.3) * 2.0) }
        let ease = |a: Arm, b: Arm, k: f64| Arm { upper: std::array::from_fn(|i| a.upper[i] + (b.upper[i] - a.upper[i]) * k), fore: std::array::from_fn(|i| a.fore[i] + (b.fore[i] - a.fore[i]) * k), to: None, twist: b.twist * k, wrist: b.wrist * k, curl: a.curl + (b.curl - a.curl) * k, shrug: b.shrug * k };
        match name {
            "Walking" => return self.walk(t, false), "Running" => return self.walk(t, true), "Working" => return self.seated(t, true), "Seated" => return self.seated(t, false),
            "Talking" => {
                // Kedua tangan menerangkan bergantian di depan dada.
                for s in 0..2 { let o = s as f64 * 0.37; let up = 62.0 + w(2.0, o) * 16.0 + w(3.0, o + 0.2) * 8.0; let mut a = self.hang(10.0 + w(1.0, o) * 8.0, up); a.fore[0] = 0.10 + w(2.0, o + 0.15) * 0.28; a.twist = -30.0 + w(1.0, o) * 25.0; a.curl = 12.0 + w(2.0, o) * 6.0; f.arms[s] = a }
                f.chest = [2.0 + w(2.0, 0.0) * 1.5, w(1.0, 0.2) * 5.0, 0.0]; f.head = [w(4.0, 0.0) * 3.0, w(1.0, 0.35) * 7.0, w(2.0, 0.2) * 2.5];
            }
            "Wave" => { let s = Arm { upper: [0.85, -0.25, 0.25], fore: [0.12 + w(3.0, 0.0) * 0.42, 1.0, 0.12], curl: 3.0, shrug: 6.0, ..Arm::default() }; f.arms[1] = ease(f.arms[1], s, hump); f.head[2] += 5.0 * hump; f.chest[2] += 2.0 * hump }
            "ThumbsUp" => { let mut s = self.hang(28.0, 88.0); s.fore[0] = -0.05; s.curl = 78.0; f.arms[1] = ease(f.arms[1], s, hump); f.head[0] += (w(2.0, 0.0) * 5.0 + 3.0) * hump; f.chest[0] -= 2.0 * hump }
            "Yes" => { f.head[0] = (7.0 + 11.0 * w(3.0, -0.1)) * hump; f.chest[0] += 1.5 * hump }
            "No" => { f.head[1] = 24.0 * w(3.0, 0.0) * hump; f.chest[1] -= 4.0 * w(3.0, 0.0) * hump }
            "Dance" => {
                f.hip = [w(2.0, 0.0) * 0.035, -0.03 - 0.02 * w(4.0, 0.0), 0.0]; f.pelvis = [0.0, w(2.0, 0.1) * 12.0, w(2.0, 0.0) * 5.0]; f.chest = [3.0, w(2.0, 0.1) * -14.0, w(2.0, 0.0) * -5.0]; f.head = [w(4.0, 0.0) * 6.0, w(2.0, 0.1) * 10.0, 0.0];
                for s in 0..2 { let o = s as f64 * 0.5; let up = w(2.0, o).max(0.0); f.legs[s].at[1] += up * 0.035 * h; f.legs[s].pitch = up * 28.0; f.legs[s].toe = up * 5.0; let k = 0.5 + 0.5 * w(2.0, o); f.arms[s] = ease(self.hang(15.0, 80.0), Arm { upper: [0.8, 0.15, 0.4], fore: [0.1, 1.0, 0.25], curl: 30.0, ..Arm::default() }, k) }
            }
            "Jump" => {
                let air = ((t - 0.3) / 0.38).clamp(0.0, 1.0); let up = 4.0 * air * (1.0 - air) * 0.2; let squat = (rise(0.0, 0.2) * (1.0 - rise(0.22, 0.33)) + rise(0.64, 0.74) * (1.0 - rise(0.78, 1.0))) * 0.085; let fly = (up / 0.2).min(1.0);
                f.hip[1] = up - squat; f.chest[0] = 200.0 * squat; f.head[0] = -120.0 * squat;
                for s in 0..2 { f.legs[s].at[1] += up * h * 0.93; f.legs[s].pitch = 38.0 * fly; f.legs[s].toe = 20.0 * fly; f.arms[s] = ease(self.hang(-300.0 * squat, 30.0), Arm { upper: [0.45, 0.8, 0.35], fore: [0.25, 1.0, 0.15], ..Arm::default() }, fly) }
            }
            "Punch" => { let hit = rise(0.28, 0.42) * (1.0 - rise(0.55, 0.85)); let on = hump; let mut guard = self.hang(25.0, 115.0); guard.fore[0] = -0.2; guard.curl = 80.0; let mut jab = guard; jab.upper = [-0.05, -0.1, 1.0]; jab.fore = [-0.18, 0.0, 1.0];
                f.arms[0] = ease(f.arms[0], guard, on); f.arms[1] = ease(ease(f.arms[1], guard, on), jab, hit); f.chest = [4.0 * on, (-14.0 + 40.0 * hit) * on, 0.0]; f.pelvis[1] = 12.0 * hit; f.head = [0.0, -f.chest[1] * 0.9, 0.0]; f.hip[1] -= 0.025 * on; f.hip[2] = 0.03 * hit }
            "Death" => { let k = rise(0.15, 0.62); let k = k * k; f.tip = -86.0 * k; f.chest[0] = 8.0 * rise(0.0, 0.3); for s in 0..2 { f.arms[s] = ease(self.hang(0.0, 12.0), Arm { upper: [0.9, -0.35, -0.05 * k], fore: [0.8, 0.1, 0.0], ..Arm::default() }, k) } }
            "Sitting" => {
                // Duduk santai di lantai, lutut ditekuk dan tangan di atasnya.
                let r = self.leg[0].map(|l| l.map(|n| at(&self.rest[n]))); let hip = at(&self.rest[self.hips])[1]; f.hip = [0.0, (0.075 * h - hip) / h + r.map_or(0.0, |r| (hip - r[0][1]) / h), -0.08]; f.pelvis = [-14.0, 0.0, 0.0]; f.chest[0] += 8.0;
                if let Some(r) = r { let long = far(r[0], r[1]) + far(r[1], r[2]); for s in 0..2 { let l = &mut f.legs[s]; l.at[0] *= 1.4; l.at[2] = -0.08 * h + long * 0.72; l.splay = 0.2; let o = if s == 0 { 1.0 } else { -1.0 }; f.arms[s] = Arm { to: Some([o * l.at[0].abs() * 0.95, long * 0.36 + 0.06 * h, -0.08 * h + long * 0.38]), twist: 55.0, curl: 14.0, ..Arm::default() } } }
            }
            "Hovering" => {
                // Melayang tegak: kaki menggantung sedikit menekuk, telapak tangan menahan ke bawah.
                f.hip[1] = 0.0; for s in 0..2 { let l = &mut f.legs[s]; l.at[1] += (0.035 + 0.05 * s as f64) * h + w(1.0, 0.2 * s as f64) * 0.012 * h; l.at[2] = (-0.05 - 0.07 * s as f64) * h; l.pitch = 48.0; l.toe = 40.0;
                    f.arms[s] = if self.who.flight == Flight::ROKET { let mut a = self.hang(-8.0 + w(1.0, 0.1) * 4.0, 16.0); a.upper[0] += 0.42; a.fore[0] += 0.3; a.wrist = -62.0; a.curl = 4.0; a } else { let mut a = self.hang(4.0, 22.0); a.upper[0] += 0.25; a.curl = 55.0; a } }
                f.pelvis = [3.0, w(1.0, 0.0) * 4.0, w(1.0, 0.25) * 2.0]; f.chest = [-2.0, w(1.0, 0.0) * 4.0, w(1.0, 0.25) * 2.0];
            }
            "Flying" => {
                // Terbang maju: badan rebah ke depan, kepala tetap melihat tujuan.
                let tilt = 66.0 + w(1.0, 0.0) * 3.0; f.pelvis = [tilt, 0.0, w(1.0, 0.25) * 4.0]; f.chest = [tilt - 6.0, 0.0, w(1.0, 0.25) * 6.0]; f.head = [-46.0, w(1.0, 0.1) * 5.0, 0.0]; let hip = at(&self.rest[self.hips])[1]; let long = hip * 0.93; let a = tilt.to_radians();
                for s in 0..2 { let l = &mut f.legs[s]; let k = if s == 0 { 0.985 } else { 0.9 }; l.at = [l.at[0] * 0.6, hip - a.cos() * long * k, -a.sin() * long * k + w(1.0, 0.5 * s as f64) * 0.01 * h]; l.pitch = tilt + 42.0; l.toe = tilt + 48.0;
                    f.arms[s] = if s == 1 && self.who.flight == Flight::TERULUR { Arm { upper: [0.12, 1.0, 0.1], fore: [-0.05, 1.0, 0.05], curl: 80.0, shrug: 12.0, ..Arm::default() } } else { let mut a = self.hang(-10.0, 8.0); a.upper[0] += 0.16; if self.who.flight == Flight::ROKET { a.wrist = -50.0; a.curl = 5.0 } else { a.curl = 80.0 } a } }
            }
            "Power" => {
                // Ancang-ancang, tembak dengan hentakan, lalu kembali. Tembakannya di antara 0,3 dan 0,78.
                let (set, hit, end) = (rise(0.04, 0.22), rise(0.26, 0.32), 1.0 - rise(0.82, 1.0)); let on = set * end; let fire = hit * (1.0 - rise(0.78, 0.84)); let shake = fire * (t * 400.0).sin();
                f.legs[0].at[2] += 0.10 * h * on; f.legs[1].at[2] -= 0.12 * h * on; f.legs[1].splay = 0.12 + 0.5 * on; f.hip[1] -= 0.045 * on; f.hip[2] -= 0.02 * fire;
                let fist = |b: &Bones, back: f64| { let mut a = b.hang(-back, 50.0); a.upper[0] += 0.35; a.curl = 80.0; a };
                match self.who.power {
                    Power::SINAR_MATA | Power::API => { f.chest[0] += (-8.0 * set + 20.0 * hit) * end; f.head[0] += (-6.0 * hit) * end + shake; for s in 0..2 { f.arms[s] = ease(f.arms[s], fist(self, 38.0), on) } }
                    Power::SINAR_DADA => { f.chest[0] += (10.0 * set - 20.0 * hit) * end + shake; f.head[0] += 6.0 * on; for s in 0..2 { f.arms[s] = ease(f.arms[s], fist(self, 42.0), on) } }
                    Power::HANTAMAN => { let up = set * (1.0 - hit); let down = hit * end; f.chest[0] += -16.0 * up + 46.0 * down; f.pelvis[0] += 14.0 * down; f.hip[1] -= 0.13 * down; f.head[0] -= 20.0 * down; let high = Arm { upper: [0.3, 1.0, -0.1], fore: [-0.05, 1.0, -0.2], curl: 80.0, ..Arm::default() }; let slam = Arm { upper: [0.15, -0.5, 1.0], fore: [-0.05, -0.8, 0.9], curl: 80.0, ..Arm::default() }; for s in 0..2 { f.arms[s] = ease(ease(f.arms[s], high, on), slam, down) } }
                    Power::TINJU | Power::TIDAK_ADA => { let mut p = self.act("Punch", t); self.habit(&mut p, 1.0); return p }
                    Power::BOLA_ENERGI => { let load = { let mut a = self.hang(-22.0, 75.0); a.fore[0] = -0.35; a.curl = 25.0; a }; let push = Arm { upper: [-0.16, 0.0, 1.0], fore: [-0.16, 0.2, 1.0], twist: 80.0, wrist: 68.0, curl: 5.0, ..Arm::default() }; f.chest = [6.0 * on, (-24.0 * set + 28.0 * hit) * end, 0.0]; f.head[1] = -f.chest[1] * 0.9; for s in 0..2 { f.arms[s] = ease(ease(f.arms[s], load, on), push, hit * end) } }
                    _ => {
                        let load = { let mut a = self.hang(-10.0, 95.0); a.curl = 30.0; a }; let web = self.who.power == Power::JARING; let aim = Arm { upper: [-0.04, -0.04, 1.0], fore: [-0.04, 0.12 + 0.05 * (1.0 - fire), 1.0], wrist: if web { -35.0 } else { 74.0 }, curl: if web { 30.0 } else { 4.0 }, twist: if web { -95.0 } else { 80.0 }, ..Arm::default() };
                        f.chest = [2.0 * on + shake * 0.6, (-16.0 * set + 34.0 * hit) * end, 0.0]; f.pelvis[1] = f.chest[1] * 0.4; f.head = [0.0, -f.chest[1] * 0.9, 0.0]; f.arms[1] = ease(ease(f.arms[1], load, on), aim, hit * end); f.arms[0] = ease(f.arms[0], fist(self, 25.0), on)
                    }
                }
            }
            // Kedua tangan menadah di depan dada; bendanya diletakkan di atasnya oleh troupe.rs.
            "Holding" => { for s in 0..2 { let o = if s == 0 { 0.0 } else { 0.03 }; f.arms[s] = Arm { upper: [0.12, -0.82, 0.42 + w(1.0, o) * 0.03], fore: [-0.16, -0.06 + w(1.0, o) * 0.03, 1.0], twist: -70.0, curl: 26.0, ..Arm::default() } } f.chest[0] -= 3.0 }
            "Cheer" => {
                f.hip[1] = -0.02 + 0.02 * w(2.0, 0.0); f.chest = [-5.0, w(1.0, 0.0) * 5.0, 0.0]; f.head = [-6.0, w(1.0, 0.1) * 6.0, w(2.0, 0.0) * 3.0];
                for s in 0..2 { let k = 0.5 + 0.5 * w(2.0, 0.25 * s as f64); f.arms[s] = ease(Arm { upper: [0.75, 0.35, 0.3], fore: [0.05, 1.0, 0.3], curl: 70.0, ..Arm::default() }, Arm { upper: [0.42, 1.0, 0.12], fore: [0.18, 1.0, 0.05], curl: 70.0, shrug: 10.0, ..Arm::default() }, k) }
            }
            // Berjalan sambil menyangga beban di atas kepala.
            "Carrying" => { let mut f = self.walk(t, false); for a in &mut f.arms { *a = Arm { upper: [0.5, 0.8, 0.12], fore: [-0.1, 1.0, 0.08], wrist: 62.0, curl: 8.0, shrug: 8.0, ..Arm::default() } } f.chest = [-2.0, 0.0, f.chest[2]]; f.head = [2.0, 0.0, 0.0]; return f }
            _ => {}
        }
        if matches!(name, "Idle" | "Talking" | "Yes" | "No" | "Wave" | "ThumbsUp") { let arms = f.arms; self.habit(&mut f, 1.0); if name != "Idle" { let keep = |s: usize| name == "Talking" || (s == 1 && matches!(name, "Wave" | "ThumbsUp")); for s in 0..2 { if keep(s) { f.arms[s] = arms[s] } } } }
        f
    }

    fn perform(&self, d: &mut Doc) {
        // Dari gerak bawaan berkas hanya tarian dan berdiri santai yang dipakai. Langkahnya selalu dibuatkan supaya
        // panjangnya pas dengan laju di lantai, pembawaannya sesuai tokohnya, dan kakinya tidak meluncur.
        let mut own: Vec<Json> = vec![]; let all = std::mem::take(list(&mut d.j, "animations"));
        for (name, word) in [("Idle", "idle"), ("Dance", "dance")] {
            if name == "Idle" && self.who.gait != Gait::BIASA { continue }
            let called = |a: &Json| a["name"].as_str().unwrap_or("").to_lowercase();
            if let Some(a) = all.iter().filter(|a| called(a).contains(word) && a["channels"].as_array().is_some_and(|c| c.len() > 5)).min_by_key(|a| called(a).len()) { let mut a = a.clone(); a["name"] = json!(name); own.push(a) }
        }
        let has = |n: &str| own.iter().any(|a| a["name"] == n); let flies = self.who.flight != Flight::TIDAK_BISA;
        let walk = self.gait(false).1; let mut start: Option<Vec<(V, [f64; 4], V)>> = None;
        for (name, seconds, skip) in [("Idle", 6.0, has("Idle")), ("Walking", walk, false), ("Running", 0.62, false), ("Talking", 7.0, false), ("Working", 6.0, false), ("Seated", 6.0, false), ("Sitting", 6.0, false), ("Wave", 2.6, false), ("ThumbsUp", 2.4, false),
            ("Yes", 1.8, false), ("No", 1.8, false), ("Dance", 2.0, has("Dance")), ("Jump", 1.2, false), ("Punch", 1.1, false), ("Holding", 3.0, false), ("Cheer", 1.4, false), ("Carrying", walk, false), ("Death", 1.8, false), ("Hovering", 4.0, !flies), ("Flying", 2.0, !flies), ("Power", 2.4, self.who.power == Power::TIDAK_ADA)] {
            if skip { continue }
            let steps = (seconds * RATE).round() as usize;
            let frames: Vec<Vec<(V, [f64; 4], V)>> = (0..=steps).map(|i| { let g = self.pose(d, &self.act(name, i as f64 / steps as f64)); (0..g.len()).map(|n| split(&d.up[n].map_or(g[n], |p| mul(&g[n], &inverse(&g[p]))))).collect() }).collect();
            let base = start.get_or_insert_with(|| frames[0].clone()).clone();
            let time = |d: &mut Doc, v: Vec<f64>| { let last = *v.last().unwrap(); let a = d.floats(&v, "SCALAR", 1, None); let x = &mut d.j["accessors"][a]; x["min"] = json!([0.0]); x["max"] = json!([last as f32]); a };
            let clock = time(d, (0..=steps).map(|i| i as f64 / steps as f64 * seconds).collect()); let ends = time(d, vec![0.0, seconds]);
            let (mut channels, mut samplers) = (vec![], vec![]);
            for n in 0..d.up.len() {
                if d.up[n].is_none() || Some(n) == self.jaw { continue }
                let mut q: Vec<[f64; 4]> = frames.iter().map(|f| f[n].1).collect(); for i in 1..q.len() { if q[i].iter().zip(&q[i - 1]).map(|(a, b)| a * b).sum::<f64>() < 0.0 { q[i] = q[i].map(|v| -v) } }
                let mut add = |d: &mut Doc, path: &str, v: Vec<Vec<f64>>, rest: Vec<f64>, kind: &str| {
                    let still = v.iter().all(|x| x.iter().zip(&v[0]).all(|(a, b)| (a - b).abs() < 1e-6)); let far = v[0].iter().zip(&rest).any(|(a, b)| (a - b).abs() > 1e-6 * (1.0 + b.abs()));
                    // Yang diam dan sama dengan letak asalnya tidak perlu ditulis, kecuali gerak lain bisa menggesernya.
                    if still && !far && base.get(n).is_some() && path == "translation" && own.is_empty() { return }
                    if still && !far && own.is_empty() && !self.moves(n) { return }
                    let each = v[0].len(); let (t, v) = if still { (ends, [v[0].clone(), v[0].clone()].concat()) } else { (clock, v.concat()) };
                    let o = d.floats(&v, kind, each, None); samplers.push(json!({"input": t, "output": o})); channels.push(json!({"sampler": samplers.len() - 1, "target": {"node": n, "path": path}}));
                };
                let (t, r, _) = split(&d.local[n]);
                add(d, "rotation", q.iter().map(|q| vec![q[1], q[2], q[3], q[0]]).collect(), if r[0] * q[0][0] + r[1] * q[0][1] + r[2] * q[0][2] + r[3] * q[0][3] < 0.0 { vec![-r[1], -r[2], -r[3], -r[0]] } else { vec![r[1], r[2], r[3], r[0]] }, "VEC4");
                add(d, "translation", frames.iter().map(|f| f[n].0.to_vec()).collect(), t.to_vec(), "VEC3");
            }
            list(&mut d.j, "animations").push(json!({"name": name, "channels": channels, "samplers": samplers}));
        }
        list(&mut d.j, "animations").append(&mut own);
    }
    /// Tulang yang digerakkan salah satu gerak buatan; nilainya selalu ditulis supaya tidak tertinggal dari gerak sebelumnya.
    fn moves(&self, n: usize) -> bool {
        n == self.hips || self.spine.contains(&n) || self.neck == Some(n) || self.head == Some(n) || self.collar.contains(&Some(n)) || self.toe.contains(&Some(n)) || self.arm.iter().chain(&self.leg).flatten().any(|l| l.contains(&n)) || self.fingers.iter().any(|f| f.contains(&n)) || self.extra.contains_key(&n)
    }

    // -------------------------------------------------------- Mulut dan mata

    /// Model tanpa rahang dan tanpa bentuk mulut dibuatkan rahang dari bagian bawah wajahnya.
    fn jaw(&mut self, d: &mut Doc) -> bool {
        if self.jaw.is_some() { return false }
        let Some(head) = self.head else { return false }; let mut mine = vec![false; d.up.len()]; for &n in &d.order { mine[n] = n == head || d.up[n].is_some_and(|p| mine[p]) }
        let on = |h: &[(usize, f64); 4]| h.iter().filter(|h| mine[h.0]).map(|h| h.1).sum::<f64>();
        // Arah wajah belum diputar, jadi dipakai sumbu kiri-kanan badannya.
        let p = |n: usize| at(&self.rest[n]); let mut left = [0.; 3]; for l in [self.leg, self.arm] { if let [Some(a), Some(b)] = l { left = plus(left, less(p(a[0]), p(b[0])), 1.0) } }
        let left = unit([left[0], 0., left[2]]); let front = cross(left, [0., 1., 0.]); let c = p(head);
        let see = |x: V| { let r = less(x, c); [dot(r, left), r[1], dot(r, front)] };
        let face: Vec<V> = self.skins.iter().flat_map(|s| s.points.iter().zip(&s.hold)).filter(|(_, h)| on(h) > 0.6).map(|(x, _)| see(*x)).collect(); if face.len() < 60 { return false }
        let (low, high) = face.iter().fold((f64::MAX, f64::MIN), |a, v| (a.0.min(v[1]), a.1.max(v[1]))); let h = high - low; let wide = face.iter().map(|v| v[0].abs()).fold(0.0, f64::max); if h <= 0.0 { return false }
        // Dagu: tempat wajah mulai menonjol dari leher.
        const N: usize = 40; let mut edge = [f64::MIN; N]; for v in face.iter().filter(|v| v[0].abs() < 0.3 * wide) { let k = ((v[1] - low) / h * N as f64) as usize; let k = k.min(N - 1); edge[k] = edge[k].max(v[2]) }
        let most = edge[..N * 6 / 10].iter().copied().fold(f64::MIN, f64::max); let least = edge[..N / 5].iter().copied().filter(|x| *x > f64::MIN).fold(f64::MAX, f64::min).min(most * 0.55);
        let Some(k) = edge.iter().position(|x| *x > least + 0.62 * (most - least)) else { return false }; let chin = low + k as f64 / N as f64 * h; let size = high - chin; if size < 0.25 * h { return false }
        let eye = self.eyes.iter().map(|e| see(p(*e))[1]).fold(0.0, f64::max); let mouth = if eye > chin + 0.15 * size && eye < high { chin + 0.42 * (eye - chin) } else { chin + 0.21 * size };
        let band = 0.045 * size; let step = |a: f64, b: f64, x: f64| { let t = ((x - a) / (b - a)).clamp(0.0, 1.0); t * t * (3.0 - 2.0 * t) };
        let share = |x: V| { let v = see(x); step(mouth + band, mouth - band, v[1]) * step(0.1 * most, 0.55 * most, v[2]) * step(chin - 0.14 * size, chin - 0.03 * size, v[1]) };
        let pivot = plus(plus(c, front, 0.05 * most), [0., 1., 0.], mouth + 0.08 * size);
        let place = with(&self.rest[head], pivot); let (t, q, s) = split(&mul(&place, &inverse(&self.rest[head])));
        let node = d.node(json!({"name": "rahang", "translation": t, "rotation": [q[1], q[2], q[3], q[0]], "scale": s}), Some(head)); d.link(); self.rest.push(place);
        let mut slot: HashMap<usize, usize> = HashMap::new(); let mut moved = false;
        for k in &mut self.skins {
            let Some(s) = k.skin else { continue }; let mut hit = false;
            for (x, h) in k.points.iter().zip(k.hold.iter_mut()) {
                let own: f64 = h.iter().filter(|h| mine[h.0]).map(|h| h.1).sum(); if own < 0.05 { continue } let w = share(*x) * own; if w < 0.01 { continue }
                for h in h.iter_mut() { if mine[h.0] { h.1 *= 1.0 - w / own } }
                let i = (0..4).min_by(|a, b| h[*a].1.total_cmp(&h[*b].1)).unwrap(); let sum: f64 = (0..4).filter(|j| *j != i).map(|j| h[j].1).sum(); h[i] = (node, if sum + w > 0.0 { w } else { 1.0 }); let sum: f64 = h.iter().map(|h| h.1).sum(); for h in h.iter_mut() { h.1 /= sum } hit = true;
            }
            if !hit { continue }
            moved = true;
            if let std::collections::hash_map::Entry::Vacant(e) = slot.entry(s) {
                let mut inv = d.j["skins"][s]["inverseBindMatrices"].as_u64().and_then(|a| d.read(a as usize)).unwrap_or_default(); let g = self.back[&(s, usize::MAX)];
                let mine = mul(&g, &inverse(&place)); inv.extend(mine); let a = d.floats(&inv, "MAT4", 16, None); self.back.insert((s, node), mine);
                let joints = list(&mut d.j["skins"][s], "joints"); joints.push(json!(node)); e.insert(joints.len() - 1); d.j["skins"][s]["inverseBindMatrices"] = json!(a);
            }
            let joints = ids(&d.j["skins"][s]["joints"]); let find: HashMap<usize, u16> = joints.iter().enumerate().rev().map(|(i, j)| (*j, i as u16)).collect();
            let j: Vec<u16> = k.hold.iter().flat_map(|h| h.map(|h| find.get(&h.0).copied().unwrap_or(0))).collect(); let w: Vec<f64> = k.hold.iter().flat_map(|h| h.map(|h| h.1)).collect();
            let j = d.add(bytemuck::cast_slice(&j), 5123, "VEC4", k.hold.len(), Some(34962)); let w = d.floats(&w, "VEC4", 4, Some(34962));
            let a = &mut d.j["meshes"][k.mesh]["primitives"][k.part]["attributes"]; a["JOINTS_0"] = json!(j); a["WEIGHTS_0"] = json!(w);
        }
        if moved { self.jaw = Some(node) }
        moved
    }

    /// Gerak "Mouth": waktu 0 tertutup, waktu 1 terbuka penuh. Pemutarnya memilih waktunya dari kerasnya suara.
    fn speak(&self, d: &mut Doc, made: bool) -> bool {
        let bone = self.jaw.map(|j| {
            let over = d.up[j].unwrap(); let turn = |a: f64| split(&mul(&mul(&flat(&self.rest[j]), &spin(0, a)), &inverse(&flat(&self.rest[over])))).1; let (a, mut b) = (turn(0.0), turn(if made { 15.0 } else { 17.0 }));
            if a.iter().zip(&b).map(|(a, b)| a * b).sum::<f64>() < 0.0 { b = b.map(|x| -x) }
            vec![(j, "rotation", [a, b].iter().flat_map(|q| [q[1], q[2], q[3], q[0]]).collect::<Vec<f64>>(), "VEC4")]
        });
        // "Jaw" selalu lewat tulang, untuk pemutar yang tidak memakai perubahan bentuk wajah.
        if let Some(b) = &bone { clip(d, "Jaw", b.clone()); }
        let open = shapes(d, &MOUTH);
        let tracks = if open.is_empty() { bone.unwrap_or_default() } else { open.into_iter().map(|(node, count, k)| { let mut v = vec![0.0; count * 2]; v[count + k] = 0.75; (node, "weights", v, "SCALAR") }).collect() };
        clip(d, "Mouth", tracks)
    }
    /// Gerak "Blink": waktu 1 mata terpejam.
    fn blink(&self, d: &mut Doc) {
        let mut all: BTreeMap<usize, (usize, Vec<usize>)> = BTreeMap::new(); for w in [&["eyeblinkleft", "eyeblinkl", "blinkl", "eyesclosed", "blink"][..], &["eyeblinkright", "eyeblinkr", "blinkr"][..]] { for (n, c, k) in shapes(d, w) { let e = all.entry(n).or_insert((c, vec![])); if !e.1.contains(&k) { e.1.push(k) } } }
        let tracks = all.into_iter().map(|(n, (c, k))| { let mut v = vec![0.0; c * 2]; for k in k { v[c + k] = 1.0 } (n, "weights", v, "SCALAR") }).collect(); clip(d, "Blink", tracks);
    }

    /// Kotak pembatas mengikuti badan yang berdiri, bukan pose saat kulitnya dipasang. Kepala diberi nama supaya bisa menoleh.
    fn frame(&self, d: &mut Doc) {
        let g = self.pose(d, &self.act("Idle", 0.0)); let mut box_of: HashMap<usize, (V, V)> = HashMap::new();
        for s in &self.skins {
            let Some(a) = d.j["meshes"][s.mesh]["primitives"][s.part]["attributes"]["POSITION"].as_u64() else { continue }; let out = inverse(&g[s.node]);
            let move_by: HashMap<usize, M> = s.hold.iter().flatten().map(|h| h.0).collect::<std::collections::HashSet<_>>().into_iter().map(|n| (n, mul(&mul(&inverse(&self.rest[n]), &g[n]), &out))).collect();
            let b = box_of.entry(a as usize).or_insert(([f64::MAX; 3], [f64::MIN; 3]));
            for (p, h) in s.points.iter().zip(&s.hold) { let sum: f64 = h.iter().map(|h| h.1).sum::<f64>().max(1e-9); let q = h.iter().filter(|h| h.1 > 0.0).fold([0.; 3], |a, h| plus(a, point(&move_by[&h.0], *p), h.1 / sum)); for i in 0..3 { b.0[i] = b.0[i].min(q[i]); b.1[i] = b.1[i].max(q[i]) } }
        }
        for (a, (low, high)) in box_of { let x = &mut d.j["accessors"][a]; x["min"] = json!(low.map(|v| v as f32)); x["max"] = json!(high.map(|v| v as f32)); }
        if let Some(h) = self.head { d.j["nodes"][h]["name"] = json!("studio kepala") }
    }
}

const MOUTH: [&str; 9] = ["jawopen", "mouthopen", "visemeaa", "vrcvaa", "fclmtha", "openmouth", "mouthaa", "aa", "a"];
/// Bentuk wajah bernama di tiap simpul: simpul, jumlah bentuknya, dan nomor yang cocok.
fn shapes(d: &Doc, want: &[&str]) -> Vec<(usize, usize, usize)> {
    let mut out = vec![];
    for &n in &d.order {
        let Some(m) = d.j["nodes"][n]["mesh"].as_u64() else { continue }; let m = &d.j["meshes"][m as usize]; let count = m["primitives"][0]["targets"].as_array().map_or(0, |t| t.len()); if count == 0 { continue }
        let names: Vec<String> = m["extras"]["targetNames"].as_array().into_iter().flatten().map(|x| { let s = x.as_str().unwrap_or("").to_lowercase(); let s = s.rsplit('.').next().unwrap_or(&s).to_string(); s.chars().filter(|c| c.is_ascii_alphanumeric()).collect() }).collect();
        if let Some(k) = want.iter().find_map(|w| names.iter().position(|n| n == w)).filter(|k| *k < count) { out.push((n, count, k)) }
    }
    out
}
fn clip(d: &mut Doc, name: &str, tracks: Vec<(usize, &str, Vec<f64>, &str)>) -> bool {
    if tracks.is_empty() { return false }
    let time = d.floats(&[0.0, 1.0], "SCALAR", 1, None); d.j["accessors"][time]["min"] = json!([0.0]); d.j["accessors"][time]["max"] = json!([1.0]); let (mut channels, mut samplers) = (vec![], vec![]);
    for (n, path, v, kind) in tracks { let o = d.floats(&v, kind, if kind == "VEC4" { 4 } else { 1 }, None); samplers.push(json!({"input": time, "output": o})); channels.push(json!({"sampler": samplers.len() - 1, "target": {"node": n, "path": path}})) }
    list(&mut d.j, "animations").push(json!({"name": name, "channels": channels, "samplers": samplers})); true
}

/// Satu saat dari sebuah gerak. Sudut dalam derajat (menunduk, menoleh ke kiri, miring ke kanan); [hip] dalam bagian dari tinggi badan.
struct Frame { hip: V, pelvis: V, chest: V, head: V, legs: [Step; 2], arms: [Arm; 2], tip: f64 }
#[derive(Clone, Copy)]
struct Step { at: V, pitch: f64, toe: f64, splay: f64 }
/// Arah lengan di ruang dada dengan x ke arah luar, atau titik yang harus dicapai tangan.
#[derive(Clone, Copy)]
struct Arm { upper: V, fore: V, to: Option<V>, twist: f64, wrist: f64, curl: f64, shrug: f64 }
impl Default for Arm { fn default() -> Arm { Arm { upper: [0.1, -1., 0.], fore: [0.1, -1., 0.2], to: None, twist: 0.0, wrist: 0.0, curl: 9.0, shrug: 0.0 } } }

fn rot(a: V) -> M { mul(&mul(&spin(0, a[0]), &spin(2, a[2])), &spin(1, a[1])) }
/// Putaran yang membawa arah [a] ke [c], sambil membawa sumbu sendi [b] ke [d].
fn aim(a: V, b: V, c: V, d: V) -> M {
    let base = |x: V, y: V| { let y = unit(beside(y, x)); [x, y, cross(x, y)] }; let (p, q) = (base(a, b), base(c, d)); let mut m = I;
    for i in 0..3 { for j in 0..3 { m[i * 4 + j] = (0..3).map(|k| p[k][i] * q[k][j]).sum() } } m
}
fn about(axis: V, degrees: f64) -> M { let a = unit(axis); let (s, c) = (degrees.to_radians() / 2.0).sin_cos(); crate::usdz::turned([c, a[0] * s, a[1] * s, a[2] * s]) }
