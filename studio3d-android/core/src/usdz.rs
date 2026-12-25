//! Mengubah USDZ menjadi GLB, karena mesin render hanya membaca glTF. Yang dibawa: bentuk, tekstur, kerangka, dan gerakannya.
//! Posisi disimpan dalam ruang dunia, supaya kotak pembatas yang dibaca mesin render selalu sama dengan yang terlihat.
use crate::base::*;
use image::{DynamicImage, ImageFormat, RgbImage, RgbaImage};
use openusd::{gf, sdf, usd, vt::Value};
use serde_json::{json, Value as Json};
use std::{collections::{BTreeMap, BTreeSet, HashMap}, io::{Cursor, Read}, path::Path};

pub(crate) type M = [f64; 16];
pub(crate) type V = [f64; 3];
/// Tekstur 4K dari berkas aslinya menghabiskan ratusan MB memori GPU, padahal karakternya tampil kecil.
const SIDE: u32 = 1024;
const CORNERS: usize = 6_000_000;
const UNPACKED: u64 = 250 << 20;
/// Batas tulang per kerangka di mesin render.
const BONES: usize = 256;
const RATE: f64 = 30.0;
pub(crate) const I: M = [1., 0., 0., 0., 0., 1., 0., 0., 0., 0., 1., 0., 0., 0., 0., 1.];

pub fn glb(file: &Path) -> Res<Vec<u8>> {
    let pack = Pack::open(file)?;
    let stage = usd::Stage::open(&file.to_string_lossy()).map_err(|e| fail(format!("USDZ tidak terbaca: {}", take(&e.to_string(), 160))))?;
    Export::new(stage, pack).run()
}

// ------------------------------------------------------------ Matriks: vektor baris seperti USD, yang susunannya sama dengan glTF

pub(crate) fn mul(a: &M, b: &M) -> M { std::array::from_fn(|i| (0..4).map(|k| a[i / 4 * 4 + k] * b[k * 4 + i % 4]).sum()) }
pub(crate) fn point(m: &M, p: V) -> V { std::array::from_fn(|i| p[0] * m[i] + p[1] * m[4 + i] + p[2] * m[8 + i] + m[12 + i]) }
pub(crate) fn inverse(m: &M) -> M { gf(m).inverse().map_or(I, |x| plain(&x)) }
fn gf(m: &M) -> gf::Mat4d { bytemuck::cast(*m) }
fn plain(m: &gf::Mat4d) -> M { bytemuck::cast(*m) }
/// Arah normal ikut dibalik dengan benar walau skalanya tidak seragam.
pub(crate) fn normal(inv: &M, n: V) -> V { unit(std::array::from_fn(|i| n[0] * inv[i * 4] + n[1] * inv[i * 4 + 1] + n[2] * inv[i * 4 + 2])) }
pub(crate) fn unit(v: V) -> V { let l = (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt(); if l > 1e-20 { v.map(|x| x / l) } else { [0., 1., 0.] } }
pub(crate) fn cross(a: V, b: V) -> V { [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]] }
pub(crate) fn less(a: V, b: V) -> V { std::array::from_fn(|i| a[i] - b[i]) }
fn flips(m: &M) -> bool { let r = |i: usize| [m[i], m[i + 1], m[i + 2]]; let c = cross(r(0), r(4)); c[0] * m[8] + c[1] * m[9] + c[2] * m[10] < 0.0 }
pub(crate) fn shift(t: V) -> M { let mut m = I; m[12..15].copy_from_slice(&t); m }
fn sized(s: V) -> M { let mut m = I; for i in 0..3 { m[i * 5] = s[i] } m }
pub(crate) fn spin(axis: usize, degrees: f64) -> M {
    let (s, c) = degrees.to_radians().sin_cos(); let (a, b) = ((axis + 1) % 3, (axis + 2) % 3); let mut m = I;
    m[a * 5] = c; m[b * 5] = c; m[a * 4 + b] = s; m[b * 4 + a] = -s; m
}
/// Urutan q: w, x, y, z.
pub(crate) fn turned(q: [f64; 4]) -> M {
    let l = q.iter().map(|x| x * x).sum::<f64>().sqrt(); if l < 1e-12 { return I }
    let [w, x, y, z] = q.map(|v| v / l);
    [1. - 2. * (y * y + z * z), 2. * (x * y + w * z), 2. * (x * z - w * y), 0., 2. * (x * y - w * z), 1. - 2. * (x * x + z * z), 2. * (y * z + w * x), 0., 2. * (x * z + w * y), 2. * (y * z - w * x), 1. - 2. * (x * x + y * y), 0., 0., 0., 0., 1.]
}
pub(crate) fn joined_trs(t: V, q: [f64; 4], s: V) -> M { mul(&mul(&sized(s), &turned(q)), &shift(t)) }
/// Geseran, putaran (w, x, y, z), dan skala.
pub(crate) fn split(m: &M) -> (V, [f64; 4], V) {
    let mut r: [V; 3] = std::array::from_fn(|i| [m[i * 4], m[i * 4 + 1], m[i * 4 + 2]]);
    let mut s = r.map(|v| (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt());
    if flips(m) { s[0] = -s[0] }
    for i in 0..3 { r[i] = if s[i].abs() > 1e-12 { r[i].map(|x| x / s[i]) } else { let mut e = [0.; 3]; e[i] = 1.; e } }
    let trace = r[0][0] + r[1][1] + r[2][2];
    let q = if trace > 0.0 { let k = (trace + 1.0).sqrt() * 2.0; [k / 4.0, (r[1][2] - r[2][1]) / k, (r[2][0] - r[0][2]) / k, (r[0][1] - r[1][0]) / k] }
        else {
            let i = (0..3).max_by(|a, b| r[*a][*a].total_cmp(&r[*b][*b])).unwrap(); let (j, k) = ((i + 1) % 3, (i + 2) % 3);
            let d = (1.0 + r[i][i] - r[j][j] - r[k][k]).max(1e-12).sqrt() * 2.0; let mut q = [0.; 4];
            q[0] = (r[j][k] - r[k][j]) / d; q[i + 1] = d / 4.0; q[j + 1] = (r[i][j] + r[j][i]) / d; q[k + 1] = (r[i][k] + r[k][i]) / d; q
        };
    ([m[12], m[13], m[14]], q, s)
}

// ------------------------------------------------------------ Nilai USD

/// Semua angka di sebuah nilai, berurutan. Quaternion menjadi w, x, y, z.
fn numbers(v: Value) -> Vec<f64> {
    macro_rules! flat { ($v:expr, $t:ty) => { bytemuck::cast_slice::<_, $t>(&$v).iter().map(|x| f64::from(*x)).collect() } }
    match v {
        Value::Bool(x) => vec![x as i32 as f64], Value::Int(x) => vec![x as f64], Value::IntVec(x) => x.into_iter().map(f64::from).collect(), Value::Int64(x) => vec![x as f64],
        Value::Half(x) => vec![x.to_f64()], Value::HalfVec(x) => x.iter().map(|x| x.to_f64()).collect(), Value::Float(x) => vec![x as f64], Value::Double(x) => vec![x],
        Value::FloatVec(x) => x.into_iter().map(f64::from).collect(), Value::DoubleVec(x) => x,
        Value::Vec2f(x) => flat!([x], f32), Value::Vec2fVec(x) => flat!(x, f32), Value::Vec2d(x) => flat!([x], f64), Value::Vec2dVec(x) => flat!(x, f64), Value::Vec2h(x) => flat!([x], half::f16), Value::Vec2hVec(x) => flat!(x, half::f16),
        Value::Vec3f(x) => flat!([x], f32), Value::Vec3fVec(x) => flat!(x, f32), Value::Vec3d(x) => flat!([x], f64), Value::Vec3dVec(x) => flat!(x, f64), Value::Vec3h(x) => flat!([x], half::f16), Value::Vec3hVec(x) => flat!(x, half::f16),
        Value::Vec4f(x) => flat!([x], f32), Value::Vec4fVec(x) => flat!(x, f32), Value::Vec4d(x) => flat!([x], f64), Value::Vec4h(x) => flat!([x], half::f16),
        Value::Quatf(x) => vec![x.w as f64, x.x as f64, x.y as f64, x.z as f64], Value::QuatfVec(x) => x.iter().flat_map(|x| [x.w as f64, x.x as f64, x.y as f64, x.z as f64]).collect(),
        Value::Quath(x) => [x.w, x.x, x.y, x.z].map(|x| x.to_f64()).to_vec(), Value::QuathVec(x) => x.iter().flat_map(|x| [x.w, x.x, x.y, x.z].map(|x| x.to_f64())).collect(),
        Value::Quatd(x) => vec![x.w, x.x, x.y, x.z], Value::QuatdVec(x) => x.iter().flat_map(|x| [x.w, x.x, x.y, x.z]).collect(),
        Value::Matrix4d(x) => plain(&x).to_vec(), Value::Matrix4dVec(x) => x.iter().flat_map(|x| plain(x)).collect(),
        _ => vec![],
    }
}
type At = Option<f64>;
fn read(p: &usd::Prim, name: &str, at: At) -> Option<Value> { p.attribute(name).get_at::<Value>(at.map(usd::TimeCode::from)).ok()? }
fn list(p: &usd::Prim, name: &str, at: At) -> Vec<f64> { read(p, name, at).map(numbers).unwrap_or_default() }
/// Berkas hasil ekspor kadang hanya menulis nilainya sebagai sampel waktu, tanpa nilai bawaan.
fn still(p: &usd::Prim, name: &str, at: f64) -> Vec<f64> { let v = list(p, name, None); if v.is_empty() { list(p, name, Some(at)) } else { v } }
fn words(p: &usd::Prim, name: &str) -> Vec<String> {
    match read(p, name, None) { Some(Value::Token(t)) => vec![t.to_string()], Some(Value::TokenVec(t)) => t.iter().map(|t| t.to_string()).collect(), Some(Value::String(t)) => vec![t], _ => vec![] }
}
fn word(p: &usd::Prim, name: &str) -> String { words(p, name).into_iter().next().unwrap_or_default() }
fn meta(p: &usd::Prim, name: &str, key: &str) -> Option<Value> { p.attribute(name).metadata::<Value>(key).ok()? }
fn interpolation(p: &usd::Prim, name: &str) -> String { match meta(p, name, "interpolation") { Some(Value::Token(t)) => t.to_string(), Some(Value::String(t)) => t, _ => String::new() } }
fn kind(p: &usd::Prim) -> String { p.type_name().ok().flatten().map(|t| t.to_string()).unwrap_or_default() }
/// Jalur dari pustakanya sendiri selalu sah.
fn prim(s: &usd::Stage, at: &sdf::Path) -> usd::Prim { s.prim(at).expect("jalur USD") }
fn top(s: &usd::Stage, name: &str) -> usd::Prim { s.prim(format!("/{name}").as_str()).expect("nama USD") }
fn target(p: &usd::Prim, name: &str) -> Option<sdf::Path> { p.relationship(name).forwarded_targets().ok()?.into_iter().next() }
fn moves(p: &usd::Prim, name: &str) -> Vec<f64> { p.attribute(name).time_sample_times().unwrap_or_default() }
fn triple(v: &[f64], i: usize) -> Option<V> { v.get(i * 3..i * 3 + 3).map(|x| [x[0], x[1], x[2]]) }

fn local(p: &usd::Prim, at: At) -> (M, bool) {
    let (mut m, mut reset) = (I, false);
    for op in words(p, "xformOpOrder") {
        if op == "!resetXformStack!" { m = I; reset = true; continue }
        let (name, back) = op.strip_prefix("!invert!").map_or((op.as_str(), false), |n| (n, true));
        let v = list(p, name, at); let kind = name.split(':').nth(1).unwrap_or("");
        let three = || triple(&v, 0);
        let one = || v.first().copied();
        let axis = |a: char| "XYZ".find(a).unwrap_or(0);
        let x = match kind {
            "translate" => three().map(shift), "scale" => three().map(sized),
            "translateX" | "translateY" | "translateZ" => one().map(|d| { let mut t = [0.; 3]; t[axis(kind.as_bytes()[9] as char)] = d; shift(t) }),
            "scaleX" | "scaleY" | "scaleZ" => one().map(|d| { let mut t = [1.; 3]; t[axis(kind.as_bytes()[5] as char)] = d; sized(t) }),
            "rotateX" | "rotateY" | "rotateZ" => one().map(|d| spin(axis(kind.as_bytes()[6] as char), d)),
            "rotateXYZ" | "rotateXZY" | "rotateYXZ" | "rotateYZX" | "rotateZXY" | "rotateZYX" => three().map(|r| kind[6..].chars().fold(I, |m, c| mul(&m, &spin(axis(c), r[axis(c)])))),
            "orient" => (v.len() == 4).then(|| turned([v[0], v[1], v[2], v[3]])),
            "transform" => v.try_into().ok(),
            _ => None,
        };
        // Operasi pertama di daftar adalah yang terluar.
        if let Some(x) = x { m = mul(&if back { inverse(&x) } else { x }, &m) }
    }
    (m, reset)
}

// ------------------------------------------------------------ Isi paket

struct Pack { files: HashMap<String, Vec<u8>> }
impl Pack {
    /// Hanya gambar yang disimpan; lapisan USD dibaca pustakanya sendiri.
    fn open(file: &Path) -> Res<Pack> {
        let bad = |_| fail("Berkas ini bukan USDZ yang utuh");
        let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(file)?)).map_err(bad)?;
        let (mut files, mut total) = (HashMap::new(), 0u64);
        for i in 0..zip.len() {
            let f = zip.by_index(i).map_err(bad)?; let name = f.name().to_string();
            total += f.size(); ensure(total <= UNPACKED, "Isi USDZ terlalu besar")?;
            if !matches!(name.rsplit('.').next().unwrap_or("").to_lowercase().as_str(), "png" | "jpg" | "jpeg") { continue }
            let mut b = vec![]; f.take(UNPACKED).read_to_end(&mut b)?; files.insert(name, b);
        }
        Ok(Pack { files })
    }
    fn picture(&self, path: &str) -> Option<RgbaImage> {
        let clean = path.trim_start_matches("./"); let last = |s: &str| s.rsplit('/').next().unwrap_or("").to_string();
        let b = self.files.get(clean).or_else(|| self.files.iter().find(|(k, _)| last(k) == last(clean)).map(|x| x.1))?;
        let mut r = image::ImageReader::new(Cursor::new(b)).with_guessed_format().ok()?;
        let mut most = image::Limits::default(); most.max_image_width = Some(8192); most.max_image_height = Some(8192); most.max_alloc = Some(300 << 20); r.limits(most);
        let p = r.decode().ok()?; let grey = !p.color().has_color() && !p.color().has_alpha();
        let mut p = if p.width().max(p.height()) > SIDE { p.resize(SIDE, SIDE, image::imageops::FilterType::Triangle) } else { p }.to_rgba8();
        // Gambar satu kanal dibaca sama lewat kanal mana pun, termasuk alfa.
        if grey { for x in p.pixels_mut() { x.0[3] = x.0[0] } }
        Some(p)
    }
}

// ------------------------------------------------------------ Bahan

#[derive(Clone, Debug, PartialEq)]
struct Image { file: String, channel: usize, scale: [f64; 4], bias: [f64; 4], wrap: [i32; 2], uv: String, place: [f64; 5] }
/// Satu masukan bahan: angka, atau gambar.
#[derive(Clone, Default)]
struct Slot { value: Vec<f64>, image: Option<Image> }

struct Material { json: Json, uv: String, place: [f64; 5] }
const FLAT: [f64; 5] = [1., 1., 0., 0., 0.];

// ------------------------------------------------------------ Bentuk

#[derive(Default)]
struct Chunk { points: Vec<[f32; 3]>, normals: Vec<[f32; 3]>, uvs: Vec<[f32; 2]>, colors: Vec<[f32; 4]>, bones: Vec<[u16; 4]>, weights: Vec<[f32; 4]>, faces: Vec<u32>, low: V, high: V, seen: bool }
/// Bahan, dua sisi, kerangka, dan simpul geraknya. Bentuk dengan kunci yang sama digambar sekali jalan.
type Key = (usize, bool, Option<usize>, Option<usize>);

struct Rig { skeleton: usd::Prim, joints: Vec<String>, world: M, back: Vec<M>, posed: Vec<M>, moves: Option<sdf::Path>, used: BTreeSet<usize> }

struct Export { stage: usd::Stage, pack: Pack, start: f64, end: f64, fps: f64, materials: Vec<Material>, by_path: HashMap<String, usize>, images: Vec<Json>, textures: Vec<Json>, samplers: Vec<Json>, bin: Vec<u8>, views: Vec<Json>, accessors: Vec<Json>,
    chunks: BTreeMap<Key, Chunk>, rigs: Vec<Rig>, movers: Vec<usd::Prim>, corners: usize, up: M }

/// Yang diwariskan dari induk ke anak.
#[derive(Clone)]
struct Down { fixed: bool, world: M, mover: Option<usize>, material: Option<sdf::Path>, skeleton: Option<sdf::Path>, moves: Option<sdf::Path> }

impl Export {
    fn new(stage: usd::Stage, pack: Pack) -> Export {
        let axis = match stage.field::<Value>(sdf::Path::abs_root(), "upAxis") { Ok(Some(Value::Token(t))) => t.to_string(), Ok(Some(Value::String(t))) => t, _ => String::new() };
        let fps = stage.time_codes_per_second();
        Export { start: stage.start_time_code(), end: stage.end_time_code(), fps: if fps > 0.0 { fps } else { 24.0 }, up: if axis == "Z" { spin(0, -90.0) } else { I }, stage, pack,
            materials: vec![], by_path: HashMap::new(), images: vec![], textures: vec![], samplers: vec![], bin: vec![], views: vec![], accessors: vec![], chunks: BTreeMap::new(), rigs: vec![], movers: vec![], corners: 0 }
    }

    fn run(mut self) -> Res<Vec<u8>> {
        self.materials.push(Material { json: json!({"name": "polos", "pbrMetallicRoughness": {"baseColorFactor": [0.72, 0.72, 0.75, 1], "metallicFactor": 0, "roughnessFactor": 0.7}}), uv: String::new(), place: FLAT });
        let down = Down { fixed: false, world: self.up, mover: None, material: None, skeleton: None, moves: None };
        for name in self.stage.root_prims().map_err(|e| fail(e.to_string()))? { let p = top(&self.stage, &name.to_string()); self.walk(&p, &down, 0)? }
        self.chunks.retain(|_, c| !c.faces.is_empty());
        ensure(!self.chunks.is_empty(), "USDZ ini tidak berisi bentuk 3D yang bisa ditampilkan")?;
        self.write()
    }

    fn walk(&mut self, p: &usd::Prim, down: &Down, depth: usize) -> Res<()> {
        ensure(depth < 200, "Susunan USDZ terlalu dalam")?;
        if !p.is_active().unwrap_or(true) || p.is_abstract().unwrap_or(false) || !p.is_defined().unwrap_or(true) { return Ok(()) }
        if word(p, "visibility") == "invisible" || matches!(word(p, "purpose").as_str(), "guide" | "proxy") { return Ok(()) }
        let mut here = down.clone();
        let (m, reset) = local(p, Some(self.start));
        here.world = mul(&m, if reset { &self.up } else { &down.world });
        if words(p, "xformOpOrder").iter().any(|o| moves(p, o.trim_start_matches("!invert!")).len() > 1) { self.movers.push(p.clone()); here.mover = Some(self.movers.len() - 1) }
        for name in ["material:binding", "material:binding:preview"] {
            let Some(t) = target(p, name) else { continue };
            let strong = matches!(p.relationship(name).metadata::<Value>("bindMaterialAs"), Ok(Some(Value::Token(x))) if x.to_string() == "strongerThanDescendants");
            if !down.fixed { here.material = Some(t); here.fixed = strong } break
        }
        if let Some(t) = target(p, "skel:skeleton") { here.skeleton = Some(t) }
        if let Some(t) = target(p, "skel:animationSource") { here.moves = Some(t) }
        match kind(p).as_str() { "Mesh" => return self.mesh(p, &here), "Material" | "Shader" | "Skeleton" | "SkelAnimation" => return Ok(()), "SkelRoot" if here.skeleton.is_none() => here.skeleton = first(p, "Skeleton", 0), _ => {} }
        for c in p.children().unwrap_or_default() { self.walk(&c, &here, depth + 1)? }
        Ok(())
    }

    // -------------------------------------------------------- Kerangka

    fn rig(&mut self, at: &sdf::Path, moves: &Option<sdf::Path>) -> Option<usize> {
        if let Some(i) = self.rigs.iter().position(|r| r.skeleton.path() == at) { return Some(i) }
        let s = prim(&self.stage, at); let joints = words(&s, "joints"); if joints.is_empty() { return None }
        let bind = still(&s, "bindTransforms", self.start); if bind.len() != joints.len() * 16 { return None }
        let world = self.world(&s, self.start); let out = inverse(&world);
        let back = bind.chunks_exact(16).map(|b| mul(&out, &inverse(&b.try_into().unwrap()))).collect();
        // Gerak bisa dipasang di kerangkanya, di induknya, atau tergeletak di bawah kerangka.
        let moves = target(&s, "skel:animationSource").or_else(|| moves.clone()).or_else(|| s.ancestors().find_map(|a| target(&a, "skel:animationSource"))).or_else(|| first(&s, "SkelAnimation", 0));
        let mut r = Rig { skeleton: s, joints, world, back, posed: vec![], moves, used: BTreeSet::new() };
        r.posed = globals(&r, &self.pose(&r, r.moves.as_ref(), self.start)).iter().map(|g| mul(g, &world)).collect();
        self.rigs.push(r); Some(self.rigs.len() - 1)
    }

    /// Letak tiap tulang terhadap induknya pada satu saat.
    fn pose(&self, r: &Rig, moves: Option<&sdf::Path>, at: f64) -> Vec<(V, [f64; 4], V)> {
        let rest = still(&r.skeleton, "restTransforms", self.start);
        let mut out: Vec<_> = if rest.len() == r.joints.len() * 16 { rest.chunks_exact(16).map(|m| split(&m.try_into().unwrap())).collect() } else {
            // Tanpa pose diam, pakai pose saat kulitnya dipasang.
            let bind: Vec<M> = r.back.iter().map(|b| inverse(&mul(&r.world, b))).collect();
            (0..r.joints.len()).map(|i| split(&parent(&r.joints, i).map_or(bind[i], |p| mul(&bind[i], &inverse(&bind[p]))))).collect()
        };
        let Some(a) = moves.map(|m| prim(&self.stage, m)) else { return out };
        let (t, q, s) = (list(&a, "translations", Some(at)), list(&a, "rotations", Some(at)), list(&a, "scales", Some(at)));
        for (i, name) in words(&a, "joints").iter().enumerate() {
            let Some(j) = r.joints.iter().position(|x| x == name) else { continue };
            if let Some(t) = triple(&t, i) { out[j].0 = t }
            if let Some(q) = q.get(i * 4..i * 4 + 4) { out[j].1 = q.try_into().unwrap() }
            if let Some(s) = triple(&s, i) { out[j].2 = s }
        }
        out
    }

    fn world(&self, p: &usd::Prim, at: f64) -> M {
        let mut m = I;
        for a in std::iter::once(p.clone()).chain(p.ancestors()) { let (x, reset) = local(&a, Some(at)); m = mul(&m, &x); if reset { break } }
        mul(&m, &self.up)
    }

    // -------------------------------------------------------- Bentuk

    fn mesh(&mut self, p: &usd::Prim, here: &Down) -> Res<()> {
        let at = self.start;
        let points = still(p, "points", at); let counts = still(p, "faceVertexCounts", at); let index = still(p, "faceVertexIndices", at);
        if points.is_empty() || index.is_empty() { return Ok(()) }
        self.corners += index.len(); ensure(self.corners <= CORNERS, "Model ini terlalu rumit untuk ponsel. Kurangi jumlah segitiganya dulu")?;
        let total = points.len() / 3;

        // Pengaruh tulang.
        let (bones, weights) = (still(p, "primvars:skel:jointIndices", at), still(p, "primvars:skel:jointWeights", at));
        let rig = if bones.is_empty() || bones.len() != weights.len() { None } else { here.skeleton.clone().and_then(|s| self.rig(&s, &here.moves)) };
        let place = if rig.is_some() {
            let g: M = still(p, "primvars:skel:geomBindTransform", at).try_into().unwrap_or(I); mul(&g, &self.rigs[rig.unwrap()].world)
        } else { here.mover.map_or(here.world, |m| mul(&here.world, &inverse(&self.world(&self.movers[m], at)))) };
        let seen = here.mover.filter(|_| rig.is_none()).map(|m| self.world(&self.movers[m], at));
        let mut hold: Vec<([u16; 4], [f32; 4])> = vec![];
        if let Some(r) = rig {
            let same = interpolation(p, "primvars:skel:jointIndices") == "constant";
            let each = match meta(p, "primvars:skel:jointIndices", "elementSize") { Some(Value::Int(n)) if n > 0 => n as usize, _ => if same { bones.len() } else { bones.len() / total.max(1) } }.max(1);
            let names = words(p, "skel:joints"); let r = &mut self.rigs[r];
            let map: Vec<usize> = if names.is_empty() { (0..r.joints.len()).collect() } else { names.iter().map(|n| r.joints.iter().position(|j| j == n).unwrap_or(0)).collect() };
            for v in 0..if same { 1 } else { total } {
                let mut all: Vec<(f64, usize)> = (v * each..(v + 1) * each).filter_map(|k| Some((*weights.get(k)?, *map.get(*bones.get(k)? as usize)?))).filter(|x| x.0 > 0.0).collect();
                all.sort_by(|a, b| b.0.total_cmp(&a.0)); all.truncate(4);
                if all.is_empty() { all.push((1.0, 0)) }
                let sum: f64 = all.iter().map(|x| x.0).sum(); let mut h = ([0u16; 4], [0f32; 4]);
                for (k, (w, j)) in all.into_iter().enumerate() { h.0[k] = j as u16; h.1[k] = (w / sum) as f32; r.used.insert(j); }
                hold.push(h)
            }
        }

        // Permukaan.
        let left = word(p, "orientation") == "leftHanded"; let mirror = flips(&place) != left; let both = list(p, "doubleSided", None).first() == Some(&1.0);
        let faces: Vec<(usize, usize)> = counts.iter().scan(0usize, |s, c| { let a = *s; *s += *c as usize; Some((a, *c as usize)) }).filter(|(a, n)| *n >= 3 && a + n <= index.len()).collect();
        let whole: HashMap<usize, usize> = counts.iter().scan(0usize, |s, c| { let a = *s; *s += *c as usize; Some(a) }).enumerate().map(|(f, a)| (a, f)).collect();
        let vertex = |c: usize| index[c] as usize;
        let named = if list(p, "primvars:normals", Some(at)).is_empty() { "normals" } else { "primvars:normals" };
        let normals = Layer::new(p, named, 3, at, total); let smooth = if normals.is_some() { vec![] } else {
            let mut n = vec![[0.; 3]; total];
            for (a, k) in &faces { for i in 1..k - 1 {
                let t = [*a, a + i, a + i + 1].map(vertex); let Some(q) = t.iter().map(|v| triple(&points, *v)).collect::<Option<Vec<V>>>() else { continue };
                let c = cross(less(q[1], q[0]), less(q[2], q[0])); for v in t { for j in 0..3 { n[v][j] += if left { -c[j] } else { c[j] } } }
            } }
            n
        };
        let color = if here.material.is_none() { Layer::new(p, "primvars:displayColor", 3, at, total) } else { None };

        // Satu bentuk bisa memakai beberapa bahan lewat pembagian permukaannya.
        let mut painted: HashMap<usize, sdf::Path> = HashMap::new();
        for c in p.children().unwrap_or_default() {
            if kind(&c) != "GeomSubset" { continue }
            let Some(m) = target(&c, "material:binding").filter(|_| !here.fixed) else { continue };
            for f in still(&c, "indices", at) { painted.insert(f as usize, m.clone()); }
        }
        let inv = inverse(&place); let posed = rig.map(|r| { let r = &self.rigs[r]; r.back.iter().zip(&r.posed).map(|(b, g)| mul(b, g)).collect::<Vec<M>>() });
        let mut layers: HashMap<String, Option<Layer>> = HashMap::new(); let mut maps: HashMap<Key, HashMap<[u32; 10], u32>> = HashMap::new();
        for (a, k) in faces {
            let face = whole[&a];
            let m = match painted.get(&face).or(here.material.as_ref()) { Some(m) => self.material(&m.clone())?, None => 0 };
            let key = (m, both, rig, here.mover.filter(|_| rig.is_none()));
            let (uv, flat) = (self.materials[m].uv.clone(), self.materials[m].place);
            let st = layers.entry(uv.clone()).or_insert_with(|| if uv.is_empty() { None } else { Layer::new(p, &format!("primvars:{uv}"), 2, at, total) });
            let chunk = self.chunks.entry(key).or_default(); let map = maps.entry(key).or_default();
            for i in 1..k - 1 {
                let mut tri = [a, a + i, a + i + 1]; if mirror { tri.swap(1, 2) }
                if tri.iter().any(|c| vertex(*c) >= total) { continue }
                for c in tri {
                    let v = vertex(c); let at = point(&place, triple(&points, v).unwrap());
                    let n = normals.as_ref().and_then(|l| l.at(face, c, v)).map_or_else(|| smooth.get(v).copied().unwrap_or([0., 1., 0.]), |x| [x[0], x[1], x[2]]); let n = normal(&inv, n);
                    let t = st.as_ref().and_then(|l| l.at(face, c, v)).map_or([0., 0.], |x| [x[0], x[1]]);
                    let (s, r) = flat[4].to_radians().sin_cos(); let t = [t[0] * flat[0], t[1] * flat[1]]; let t = [t[0] * r - t[1] * s + flat[2], t[0] * s + t[1] * r + flat[3]];
                    let q = color.as_ref().and_then(|l| l.at(face, c, v)).map_or([1., 1., 1.], |x| [x[0], x[1], x[2]]);
                    let (h, w) = if hold.is_empty() { Default::default() } else { *hold.get(v).unwrap_or(&hold[0]) };
                    let id = [v as u32, (n[0] * 1e4) as i32 as u32, (n[1] * 1e4) as i32 as u32, (n[2] * 1e4) as i32 as u32, (t[0] as f32).to_bits(), (t[1] as f32).to_bits(), (q[0] as f32).to_bits(), (q[1] as f32).to_bits(), (q[2] as f32).to_bits(), 0];
                    let at_index = *map.entry(id).or_insert_with(|| {
                        chunk.points.push(at.map(|x| x as f32)); chunk.normals.push(n.map(|x| x as f32)); chunk.uvs.push([t[0] as f32, 1.0 - t[1] as f32]);
                        // Bagian tanpa warna di kelompok yang sama tetap putih, supaya jumlahnya selalu cocok.
                        chunk.colors.push([q[0] as f32, q[1] as f32, q[2] as f32, 1.0]);
                        if rig.is_some() { chunk.bones.push(h); chunk.weights.push(w) }
                        // Kotak pembatas mengikuti pose yang benar-benar tampil, bukan pose saat kulit dipasang.
                        let shown = match (&posed, &seen) {
                            (Some(g), _) => (0..4).fold([0.; 3], |s, k| if w[k] == 0.0 { s } else { let x = point(&g[h[k] as usize], at); std::array::from_fn(|i| s[i] + x[i] * w[k] as f64) }),
                            (None, Some(_)) | (None, None) => at,
                        };
                        if !chunk.seen { chunk.low = shown; chunk.high = shown; chunk.seen = true }
                        for i in 0..3 { chunk.low[i] = chunk.low[i].min(shown[i]); chunk.high[i] = chunk.high[i].max(shown[i]) }
                        chunk.points.len() as u32 - 1
                    });
                    chunk.faces.push(at_index)
                }
            }
        }
        Ok(())
    }

    // -------------------------------------------------------- Bahan dan tekstur

    fn material(&mut self, at: &sdf::Path) -> Res<usize> {
        if let Some(i) = self.by_path.get(at.as_str()) { return Ok(*i) }
        let m = prim(&self.stage, at);
        let made = ["outputs:surface", "outputs:preview:surface"].iter().find_map(|o| self.source(&m, o, 0)).map(|(s, _)| s).or_else(|| preview(&m, 0)).filter(|s| word(s, "info:id") == "UsdPreviewSurface").map(|s| self.surface(&s));
        let i = match made { Some(x) => { self.materials.push(x); self.materials.len() - 1 } None => 0 };
        self.by_path.insert(at.as_str().into(), i); Ok(i)
    }

    /// Mengikuti sambungan sampai ke shader sumbernya, melewati NodeGraph dan antarmuka bahan.
    fn source(&self, p: &usd::Prim, name: &str, depth: usize) -> Option<(usd::Prim, String)> {
        if depth > 16 { return None }
        let to = p.attribute(name).connections().ok()?.into_iter().next()?;
        let next = prim(&self.stage, &to.prim_path()); let out = to.as_str().rsplit('.').next()?.to_string();
        if kind(&next) == "Shader" { Some((next, out)) } else { self.source(&next, &out, depth + 1).or(Some((next, out))) }
    }

    fn slot(&self, s: &usd::Prim, name: &str) -> Slot {
        let input = format!("inputs:{name}"); let own = |p: &usd::Prim, n: &str| still(p, n, self.start);
        let Some((t, out)) = self.source(s, &input, 0) else { return Slot { value: own(s, &input), image: None } };
        if kind(&t) != "Shader" { return Slot { value: own(&t, &out), image: None } }
        if word(&t, "info:id") != "UsdUVTexture" { return Slot { value: own(s, &input), image: None } }
        let file = match read(&t, "inputs:file", None) { Some(Value::AssetPath(a)) => a.as_str().to_string(), _ => match self.source(&t, "inputs:file", 0).and_then(|(p, n)| read(&p, &n, None)) { Some(Value::AssetPath(a)) => a.as_str().to_string(), _ => String::new() } };
        let four = |n: &str, d: f64| -> [f64; 4] { let v = own(&t, n); std::array::from_fn(|i| v.get(i).copied().unwrap_or(d)) };
        let wrap = ["inputs:wrapS", "inputs:wrapT"].map(|n| match word(&t, n).as_str() { "clamp" | "black" => 33071, "mirror" => 33648, _ => 10497 });
        let (mut uv, mut place) = ("st".to_string(), FLAT);
        let mut from = self.source(&t, "inputs:st", 0).map(|x| x.0);
        for _ in 0..4 {
            let Some(p) = &from else { break };
            match word(p, "info:id").as_str() {
                "UsdTransform2d" => {
                    let (s, m) = (own(p, "inputs:scale"), own(p, "inputs:translation"));
                    place = [s.first().copied().unwrap_or(1.), s.get(1).copied().unwrap_or(1.), m.first().copied().unwrap_or(0.), m.get(1).copied().unwrap_or(0.), own(p, "inputs:rotation").first().copied().unwrap_or(0.)];
                    from = self.source(p, "inputs:in", 0).map(|x| x.0)
                }
                id if id.starts_with("UsdPrimvarReader") => {
                    let n = word(p, "inputs:varname"); let n = if n.is_empty() { self.source(p, "inputs:varname", 0).map(|(q, n)| word(&q, &n)).unwrap_or_default() } else { n };
                    if !n.is_empty() { uv = n } break
                }
                _ => break,
            }
        }
        let channel = match out.rsplit(':').next() { Some("g") => 1, Some("b") => 2, Some("a") => 3, _ => 0 };
        Slot { value: own(&t, "inputs:fallback"), image: (!file.is_empty()).then_some(Image { file, channel, scale: four("inputs:scale", 1.0), bias: four("inputs:bias", 0.0), wrap, uv, place }) }
    }

    fn surface(&mut self, s: &usd::Prim) -> Material {
        let [base, glow, metal, rough, clear, bump, shade] = ["diffuseColor", "emissiveColor", "metallic", "roughness", "opacity", "normal", "occlusion"].map(|n| self.slot(s, n));
        let mut open: HashMap<String, Option<RgbaImage>> = HashMap::new();
        for x in [&base, &glow, &metal, &rough, &clear, &bump, &shade] { if let Some(i) = &x.image { open.entry(i.file.clone()).or_insert_with(|| self.pack.picture(&i.file)); } }
        let find = |x: &Slot| x.image.clone().and_then(|i| open.get(&i.file)?.as_ref().map(|p| (i, p)));
        let one = |x: &Slot, d: f64| x.value.first().copied().unwrap_or(d).clamp(0.0, 1.0);
        let three = |x: &Slot, d: f64| -> V { triple(&x.value, 0).unwrap_or([d; 3]).map(|v| v.max(0.0)) };
        let tone = |i: &Image, c: usize, v: u8| ((v as f64 / 255.0 * i.scale[c] + i.bias[c]).clamp(0.0, 1.0) * 255.0).round() as u8;
        let mut out = json!({"name": format!("bahan {}", self.materials.len()), "pbrMetallicRoughness": {}});
        let (mut uv, mut place) = (String::new(), FLAT);
        let mut note = |i: &Image| if uv.is_empty() { uv = i.uv.clone(); place = i.place };

        // Warna dan tembus pandang berbagi satu gambar di glTF.
        let (color, alpha) = (find(&base), find(&clear));
        let limit = still(s, "inputs:opacityThreshold", self.start).first().copied().unwrap_or(0.0);
        let mut factor = if color.is_some() { [1.0; 4] } else { let c = three(&base, 0.18); [c[0], c[1], c[2], 1.0] };
        if alpha.is_none() { factor[3] = one(&clear, 1.0) }
        let mut mode = if factor[3] < 0.99 { "BLEND" } else { "OPAQUE" };
        if color.is_some() || alpha.is_some() {
            let size = color.as_ref().or(alpha.as_ref()).map(|x| x.1.dimensions()).unwrap();
            let mut p = color.as_ref().map_or_else(|| RgbaImage::from_pixel(size.0, size.1, image::Rgba([255; 4])), |(i, p)| { let mut p = (*p).clone(); for x in p.pixels_mut() { for c in 0..3 { x.0[c] = tone(i, c, x.0[c]) } x.0[3] = 255 } p });
            if let Some((i, a)) = &alpha {
                let a = fit(a, size); let (mut middle, mut holes) = (0usize, 0usize);
                for (x, y) in p.pixels_mut().zip(a.pixels()) { let v = tone(i, i.channel, y.0[i.channel]); x.0[3] = v; if v < 250 { holes += 1; if v > 12 { middle += 1 } } }
                // Benda tembus pandang digambar tanpa urutan yang pasti, jadi hanya dipakai bila memang setengah tembus.
                mode = if holes == 0 { "OPAQUE" } else if limit > 0.0 || middle * 3 < holes { "MASK" } else { "BLEND" };
                note(i)
            }
            if let Some((i, _)) = &color { note(i) }
            let wrap = color.as_ref().or(alpha.as_ref()).unwrap().0.wrap;
            let t = self.texture(DynamicImage::ImageRgba8(p), mode != "OPAQUE", wrap); out["pbrMetallicRoughness"]["baseColorTexture"] = json!({"index": t});
        }
        out["pbrMetallicRoughness"]["baseColorFactor"] = json!(factor);
        if mode != "OPAQUE" { out["alphaMode"] = json!(mode); if mode == "MASK" { out["alphaCutoff"] = json!(if limit > 0.0 { limit } else { 0.5 }) } }

        // Bayangan celah, kasar, dan logam menjadi kanal merah, hijau, biru.
        let parts = [find(&shade), find(&rough), find(&metal)];
        let plain = [1.0, one(&rough, 0.5), one(&metal, 0.0)];
        if let Some(first) = parts.iter().flatten().next() {
            let size = parts.iter().flatten().map(|x| x.1.dimensions()).max().unwrap(); let wrap = first.0.wrap;
            let mut p = RgbImage::from_pixel(size.0, size.1, image::Rgb(plain.map(|v| (v * 255.0) as u8)));
            for (c, x) in parts.iter().enumerate() { if let Some((i, a)) = x { let a = fit(a, size); for (x, y) in p.pixels_mut().zip(a.pixels()) { x.0[c] = tone(i, i.channel, y.0[i.channel]) } note(i) } }
            let t = self.texture(DynamicImage::ImageRgb8(p), false, wrap);
            out["pbrMetallicRoughness"]["metallicRoughnessTexture"] = json!({"index": t}); if parts[0].is_some() { out["occlusionTexture"] = json!({"index": t}) }
        } else { out["pbrMetallicRoughness"]["roughnessFactor"] = json!(plain[1]); out["pbrMetallicRoughness"]["metallicFactor"] = json!(plain[2]) }

        if let Some((i, p)) = find(&bump) {
            let mut p = DynamicImage::ImageRgba8(p.clone()).to_rgb8(); if i.scale[1] < 0.0 { for x in p.pixels_mut() { x.0[1] = 255 - x.0[1] } }
            note(&i); let t = self.texture(DynamicImage::ImageRgb8(p), false, i.wrap); out["normalTexture"] = json!({"index": t})
        }
        if let Some((i, p)) = find(&glow) { note(&i); let t = self.texture(DynamicImage::ImageRgba8(p.clone()), false, i.wrap); out["emissiveTexture"] = json!({"index": t}); out["emissiveFactor"] = json!([1, 1, 1]) }
        else { let c = three(&glow, 0.0); if c != [0.0; 3] { out["emissiveFactor"] = json!(c.map(|v| v.min(1.0))) } }
        Material { json: out, uv, place }
    }

    fn texture(&mut self, p: DynamicImage, alpha: bool, wrap: [i32; 2]) -> usize {
        let mut b = Cursor::new(vec![]);
        let mime = if alpha { let _ = p.write_to(&mut b, ImageFormat::Png); "image/png" } else { let _ = p.to_rgb8().write_with_encoder(image::codecs::jpeg::JpegEncoder::new_with_quality(&mut b, 90)); "image/jpeg" };
        let view = self.view(b.get_ref(), None); let sampler = json!({"wrapS": wrap[0], "wrapT": wrap[1], "magFilter": 9729, "minFilter": 9987});
        let s = self.samplers.iter().position(|x| *x == sampler).unwrap_or_else(|| { self.samplers.push(sampler); self.samplers.len() - 1 });
        self.images.push(json!({"bufferView": view, "mimeType": mime})); self.textures.push(json!({"source": self.images.len() - 1, "sampler": s}));
        self.textures.len() - 1
    }

    // -------------------------------------------------------- Menulis GLB

    fn view(&mut self, b: &[u8], kind: Option<i32>) -> usize {
        while self.bin.len() % 4 != 0 { self.bin.push(0) }
        let mut v = json!({"buffer": 0, "byteOffset": self.bin.len(), "byteLength": b.len()}); if let Some(k) = kind { v["target"] = json!(k) }
        self.bin.extend(b); self.views.push(v); self.views.len() - 1
    }
    fn accessor(&mut self, b: &[u8], part: i32, kind: &str, count: usize, target: Option<i32>) -> usize {
        let v = self.view(b, target); self.accessors.push(json!({"bufferView": v, "componentType": part, "type": kind, "count": count})); self.accessors.len() - 1
    }
    fn floats(&mut self, v: &[f64], kind: &str, each: usize) -> usize { let v: Vec<f32> = v.iter().map(|x| *x as f32).collect(); self.accessor(bytemuck::cast_slice(&v), 5126, kind, v.len() / each, None) }

    fn write(mut self) -> Res<Vec<u8>> {
        let mut nodes = vec![json!({"name": "karakter"})]; let mut tops: Vec<usize> = vec![];
        let trs = |m: (V, [f64; 4], V)| { let n = |v: f64| if v.is_finite() { v } else { 0.0 }; json!({"translation": m.0.map(n), "rotation": [n(m.1[1]), n(m.1[2]), n(m.1[3]), n(m.1[0])], "scale": m.2.map(n)}) };
        // Simpul untuk bagian yang bergerak tanpa tulang.
        let mover_nodes: Vec<usize> = (0..self.movers.len()).map(|i| { let mut n = trs(split(&self.world(&self.movers[i], self.start))); n["name"] = json!(format!("gerak {i}")); nodes.push(n); tops.push(nodes.len() - 1); nodes.len() - 1 }).collect();

        let (mut skins, mut bases, mut slots) = (vec![], vec![], vec![]);
        for r in 0..self.rigs.len() {
            let rig = &self.rigs[r]; let count = rig.joints.len(); let base = nodes.len() + 1;
            let mut top = trs(split(&rig.world)); top["name"] = json!(format!("rangka {r}"));
            let pose = self.pose(rig, rig.moves.as_ref(), self.start);
            let up: Vec<Option<usize>> = (0..count).map(|i| parent(&rig.joints, i)).collect();
            let kids = |p: Option<usize>| (0..count).filter(|i| up[*i] == p).map(|i| base + i).collect::<Vec<_>>();
            top["children"] = json!(kids(None)); nodes.push(top); tops.push(base - 1);
            for (i, m) in pose.into_iter().enumerate() { let mut n = trs(m); n["name"] = json!(rig.joints[i].rsplit('/').next()); let k = kids(Some(i)); if !k.is_empty() { n["children"] = json!(k) } nodes.push(n) }
            // Hanya tulang yang memegang kulit yang dikirim; selebihnya diwakili induknya bila masih terlalu banyak.
            let mut used = rig.used.clone(); let mut to: Vec<usize> = (0..count).collect();
            while used.len() > BONES { let Some(x) = used.iter().rev().copied().find(|i| up[*i].is_some()) else { break }; used.remove(&x); let p = up[x].unwrap(); for t in to.iter_mut() { if *t == x { *t = p } } used.insert(p); }
            ensure(used.len() <= BONES, "Kerangka model ini terlalu rumit untuk ponsel")?;
            let order: Vec<usize> = used.into_iter().collect(); let slot: Vec<u16> = to.iter().map(|t| order.binary_search(t).unwrap_or(0) as u16).collect();
            let back: Vec<f64> = order.iter().flat_map(|j| rig.back[*j]).collect(); let a = self.floats(&back, "MAT4", 16);
            skins.push(json!({"joints": order.iter().map(|j| base + j).collect::<Vec<_>>(), "inverseBindMatrices": a, "skeleton": base - 1})); bases.push(base); slots.push(slot);
        }

        let mut meshes = vec![]; let mut used: BTreeMap<(usize, bool), usize> = BTreeMap::new(); let mut materials = vec![];
        for ((m, both, rig, mover), mut c) in std::mem::take(&mut self.chunks) {
            let mat = *used.entry((m, both)).or_insert_with(|| { let mut j = self.materials[m].json.clone(); if both { j["doubleSided"] = json!(true) } materials.push(j); materials.len() - 1 });
            let n = c.points.len();
            let p = self.accessor(bytemuck::cast_slice(&c.points), 5126, "VEC3", n, Some(34962)); self.accessors[p]["min"] = json!(c.low.map(|x| x as f32)); self.accessors[p]["max"] = json!(c.high.map(|x| x as f32));
            let mut at = json!({"POSITION": p, "NORMAL": self.accessor(bytemuck::cast_slice(&c.normals), 5126, "VEC3", n, Some(34962))});
            if !self.materials[m].uv.is_empty() { at["TEXCOORD_0"] = json!(self.accessor(bytemuck::cast_slice(&c.uvs), 5126, "VEC2", n, Some(34962))) }
            if c.colors.iter().any(|x| *x != [1.0; 4]) { at["COLOR_0"] = json!(self.accessor(bytemuck::cast_slice(&c.colors), 5126, "VEC4", n, Some(34962))) }
            if let Some(r) = rig {
                for b in &mut c.bones { for x in b { *x = slots[r][*x as usize] } }
                at["JOINTS_0"] = json!(self.accessor(bytemuck::cast_slice(&c.bones), 5123, "VEC4", n, Some(34962))); at["WEIGHTS_0"] = json!(self.accessor(bytemuck::cast_slice(&c.weights), 5126, "VEC4", n, Some(34962)));
            }
            let faces = self.accessor(bytemuck::cast_slice(&c.faces), 5125, "SCALAR", c.faces.len(), Some(34963));
            meshes.push(json!({"primitives": [{"attributes": at, "indices": faces, "material": mat}]}));
            let mut node = json!({"mesh": meshes.len() - 1}); if let Some(r) = rig { node["skin"] = json!(r) }
            nodes.push(node); let id = nodes.len() - 1;
            match mover { Some(i) => { let n = &mut nodes[mover_nodes[i]]; if n["children"].is_null() { n["children"] = json!([]) } n["children"].as_array_mut().unwrap().push(json!(id)) } None => tops.push(id) }
        }
        nodes[0]["children"] = json!(tops);

        let animations = self.animate(&mover_nodes, &bases);
        while self.bin.len() % 4 != 0 { self.bin.push(0) }
        let mut g = json!({"asset": {"version": "2.0", "generator": "Studio 3D"}, "scene": 0, "scenes": [{"nodes": [0]}], "nodes": nodes, "meshes": meshes, "materials": materials, "accessors": self.accessors, "bufferViews": self.views, "buffers": [{"byteLength": self.bin.len()}]});
        for (k, v) in [("skins", skins), ("images", self.images), ("textures", self.textures), ("samplers", self.samplers), ("animations", animations)] { if !v.is_empty() { g[k] = json!(v) } }
        Ok(crate::mesh::pack(&g.to_string(), &self.bin))
    }

    /// Setiap SkelAnimation menjadi satu gerakan dengan nama aslinya; gerak bagian tanpa tulang ikut di gerakan utama.
    fn animate(&mut self, movers: &[usize], bases: &[usize]) -> Vec<Json> {
        let mut all: Vec<sdf::Path> = vec![]; for r in &self.rigs { if let Some(m) = &r.moves { if !all.contains(m) { all.push(m.clone()) } } }
        let main = all.len(); if main > 0 { for n in self.stage.root_prims().unwrap_or_default() { gather(&top(&self.stage, &n.to_string()), "SkelAnimation", &mut all, 0) } }
        let mut out: Vec<Json> = vec![]; let mut clips: Vec<(String, Vec<usize>, bool)> = vec![];
        if main > 0 { clips.push((all[0].name().unwrap_or("gerak").into(), (0..main).collect(), true)) } else if !movers.is_empty() { clips.push(("idle".into(), vec![], true)) }
        for i in main..all.len() { clips.push((all[i].name().unwrap_or("gerak").into(), vec![i], false)) }
        for (name, sources, first) in clips.into_iter().take(24) {
            let mut times: Vec<f64> = sources.iter().flat_map(|i| { let a = prim(&self.stage, &all[*i]); ["translations", "rotations", "scales"].iter().flat_map(|n| moves(&a, n)).collect::<Vec<_>>() }).collect();
            if first { for p in &self.movers { for o in words(p, "xformOpOrder") { times.extend(moves(p, o.trim_start_matches("!invert!"))) } } }
            times.retain(|t| t.is_finite() && (self.end <= self.start || (*t >= self.start && *t <= self.end) || !first)); times.sort_by(f64::total_cmp); times.dedup();
            let (Some(from), Some(to)) = (times.first().copied(), times.last().copied()) else { continue }; if to - from < 1e-6 { continue }
            // Sampel serapat aslinya, paling rapat 30 per detik dan paling lama satu menit.
            let to = to.min(from + 60.0 * self.fps); let steps = ((to - from) / self.fps * RATE).ceil().max(1.0) as usize; let steps = steps.min(times.len().saturating_sub(1).max(1) * 4);
            let at: Vec<f64> = (0..=steps).map(|i| from + (to - from) * i as f64 / steps as f64).collect();
            let clock = { let v: Vec<f64> = at.iter().map(|t| (t - from) / self.fps).collect(); let a = self.floats(&v, "SCALAR", 1); self.accessors[a]["min"] = json!([0.0]); self.accessors[a]["max"] = json!([*v.last().unwrap() as f32]); a };
            let mut tracks: Vec<(usize, Vec<(V, [f64; 4], V)>)> = vec![];
            if first { for (i, n) in movers.iter().enumerate() { tracks.push((*n, at.iter().map(|t| split(&self.world(&self.movers[i], *t))).collect())) } }
            for (r, rig) in self.rigs.iter().enumerate() {
                let source = if first { rig.moves.as_ref() } else { sources.first().map(|i| &all[*i]) }; let Some(source) = source else { continue };
                if !words(&prim(&self.stage, source), "joints").iter().any(|j| rig.joints.contains(j)) { continue }
                let frames: Vec<_> = at.iter().map(|t| self.pose(rig, Some(source), *t)).collect();
                for j in 0..rig.joints.len() { tracks.push((bases[r] + j, frames.iter().map(|f| f[j]).collect())) }
                if first { let w: Vec<_> = at.iter().map(|t| split(&self.world(&rig.skeleton, *t))).collect(); if w.iter().any(|x| *x != w[0]) { tracks.push((bases[r] - 1, w)) } }
            }
            let (mut channels, mut samplers) = (vec![], vec![]);
            for (node, f) in tracks {
                let mut add = |me: &mut Self, path: &str, v: Vec<f64>, kind: &str, each: usize| {
                    // Yang diam cukup satu nilai di awal dan akhir gerakan.
                    if v.chunks(each).all(|x| x.iter().zip(&v[..each]).all(|(a, b)| (a - b).abs() < 1e-6)) && path == "scale" && v[..each].iter().all(|x| (x - 1.0).abs() < 1e-6) { return }
                    let o = me.floats(&v, kind, each); samplers.push(json!({"input": clock, "output": o})); channels.push(json!({"sampler": samplers.len() - 1, "target": {"node": node, "path": path}}))
                };
                let mut q: Vec<[f64; 4]> = f.iter().map(|x| { let l = x.1.iter().map(|v| v * v).sum::<f64>().sqrt(); if l > 1e-12 { x.1.map(|v| v / l) } else { [1., 0., 0., 0.] } }).collect();
                for i in 1..q.len() { if q[i].iter().zip(&q[i - 1]).map(|(a, b)| a * b).sum::<f64>() < 0.0 { q[i] = q[i].map(|v| -v) } }
                add(self, "translation", f.iter().flat_map(|x| x.0).collect(), "VEC3", 3); add(self, "rotation", q.iter().flat_map(|q| [q[1], q[2], q[3], q[0]]).collect(), "VEC4", 4); add(self, "scale", f.iter().flat_map(|x| x.2).collect(), "VEC3", 3);
            }
            if !channels.is_empty() { out.push(json!({"name": name, "channels": channels, "samplers": samplers})) }
        }
        out
    }
}

/// Data per sudut: normal, letak gambar, atau warna, dengan cara sebarnya di permukaan.
struct Layer { data: Vec<f64>, index: Vec<f64>, each: usize, spread: u8 }
impl Layer {
    fn new(p: &usd::Prim, name: &str, each: usize, at: f64, total: usize) -> Option<Layer> {
        let data = still(p, name, at); if data.len() < each { return None }
        let index = still(p, &format!("{name}:indices"), at); let n = if index.is_empty() { data.len() / each } else { index.len() };
        let spread = match interpolation(p, name).as_str() { "constant" => 0, "uniform" => 1, "faceVarying" => 3, "vertex" | "varying" => 2, _ => if n == 1 { 0 } else if n == total { 2 } else { 3 } };
        Some(Layer { data, index, each, spread })
    }
    fn at(&self, face: usize, corner: usize, vertex: usize) -> Option<&[f64]> {
        let i = [0, face, vertex, corner][self.spread as usize]; let i = if self.index.is_empty() { i } else { *self.index.get(i)? as usize };
        self.data.get(i * self.each..(i + 1) * self.each)
    }
}

fn parent(joints: &[String], i: usize) -> Option<usize> { let mut p = joints[i].as_str(); while let Some((up, _)) = p.rsplit_once('/') { if let Some(x) = joints.iter().position(|j| j == up) { return Some(x) } p = up } None }
fn globals(r: &Rig, pose: &[(V, [f64; 4], V)]) -> Vec<M> {
    let own: Vec<M> = pose.iter().map(|x| joined_trs(x.0, x.1, x.2)).collect();
    (0..own.len()).map(|i| { let (mut m, mut at) = (own[i], i); for _ in 0..own.len() { let Some(p) = parent(&r.joints, at) else { break }; m = mul(&m, &own[p]); at = p } m }).collect()
}
fn first(p: &usd::Prim, want: &str, depth: usize) -> Option<sdf::Path> { let mut all = vec![]; gather(p, want, &mut all, depth); all.into_iter().next() }
fn gather(p: &usd::Prim, want: &str, out: &mut Vec<sdf::Path>, depth: usize) {
    if depth > 100 { return } if kind(p) == want && !out.contains(p.path()) { out.push(p.path().clone()) }
    for c in p.children().unwrap_or_default() { gather(&c, want, out, depth + 1) }
}
fn preview(p: &usd::Prim, depth: usize) -> Option<usd::Prim> { if depth > 8 { return None } p.children().ok()?.into_iter().find_map(|c| if word(&c, "info:id") == "UsdPreviewSurface" { Some(c) } else { preview(&c, depth + 1) }) }
fn fit(p: &RgbaImage, size: (u32, u32)) -> std::borrow::Cow<'_, RgbaImage> { if p.dimensions() == size { std::borrow::Cow::Borrowed(p) } else { std::borrow::Cow::Owned(image::imageops::resize(p, size.0, size.1, image::imageops::FilterType::Triangle)) } }
