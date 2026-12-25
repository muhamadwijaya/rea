//! Membuat kerangka untuk karakter yang hanya berupa bentuk. Badannya dibaca dari irisan mendatar dan jarak di sepanjang permukaannya:
//! dua kaki dari irisan bawah, tangan dari ujung terjauh di kiri dan kanan, leher dari irisan tersempit di atas bahu.
use crate::{rig::{list, Doc, Skin}, usdz::{inverse, shift, V}};
use serde_json::json;
use std::collections::{HashMap, VecDeque};

/// Jumlah kotak sepanjang tinggi badan.
const N: i32 = 96;
type Cell = [i32; 3];

pub(crate) fn skeleton(d: &mut Doc) -> Option<()> {
    if d.j["skins"].as_array().is_some_and(|s| !s.is_empty()) { return None }
    let skins = d.skins(&HashMap::new()); let faces: Vec<Vec<usize>> = skins.iter().map(|s| { let p = &d.j["meshes"][s.mesh]["primitives"][s.part]; match p["indices"].as_u64() { Some(a) => d.read(a as usize).unwrap_or_default().into_iter().map(|x| x as usize).collect(), None => (0..s.points.len()).collect() } }).collect();
    // Lebar badan biasanya di sumbu X; model yang menghadap ke samping dicoba dengan sumbu ditukar.
    let plan = [false, true].into_iter().find_map(|side| Plan::read(&skins, &faces, side))?;
    plan.build(d, &skins)
}

struct Plan { side: bool, low: V, k: f64, middle: f64, bones: Vec<(&'static str, Option<usize>, V)>, crotch: f64, hip: f64, neck: f64, chest: f64, legs: [HashMap<Cell, ()>; 2], arms: [Option<(HashMap<Cell, i32>, i32)>; 2] }

fn smooth(a: f64, b: f64, x: f64) -> f64 { let t = ((x - a) / (b - a)).clamp(0.0, 1.0); t * t * (3.0 - 2.0 * t) }
fn dot(a: V, b: V) -> f64 { a[0] * b[0] + a[1] * b[1] + a[2] * b[2] }
fn sub(a: V, b: V) -> V { std::array::from_fn(|i| a[i] - b[i]) }
fn unit(a: V) -> V { let l = dot(a, a).sqrt().max(1e-12); a.map(|x| x / l) }
fn around(c: Cell) -> impl Iterator<Item = Cell> { (0..27).filter(|i| *i != 13).map(move |i| [c[0] + i % 3 - 1, c[1] + i / 3 % 3 - 1, c[2] + i / 9 - 1]) }
/// Jarak di sepanjang permukaan, dalam kotak, dari [from].
fn spread(all: &HashMap<Cell, ()>, from: &[Cell], ok: &dyn Fn(Cell) -> bool) -> HashMap<Cell, i32> {
    let mut far: HashMap<Cell, i32> = from.iter().map(|c| (*c, 0)).collect(); let mut next: VecDeque<Cell> = from.iter().copied().collect();
    while let Some(c) = next.pop_front() { let f = far[&c]; for n in around(c) { if all.contains_key(&n) && !far.contains_key(&n) && ok(n) { far.insert(n, f + 1); next.push_back(n) } } }
    far
}
/// Potongan terpisah dalam satu irisan mendatar.
fn pieces(slice: &[Cell]) -> Vec<Vec<Cell>> {
    let all: HashMap<Cell, ()> = slice.iter().map(|c| (*c, ())).collect(); let mut seen: HashMap<Cell, ()> = HashMap::new(); let mut out = vec![];
    for c in slice { if seen.contains_key(c) { continue } let p: Vec<Cell> = spread(&all, &[*c], &|_| true).into_keys().collect(); for x in &p { seen.insert(*x, ()); } if p.len() >= 5 { out.push(p) } }
    out
}
fn center(p: &[Cell], axis: usize) -> f64 { let (a, b) = p.iter().fold((i32::MAX, i32::MIN), |s, c| (s.0.min(c[axis]), s.1.max(c[axis]))); (a + b) as f64 / 2.0 }
fn width(p: &[Cell], axis: usize) -> f64 { let (a, b) = p.iter().fold((i32::MAX, i32::MIN), |s, c| (s.0.min(c[axis]), s.1.max(c[axis]))); (b - a + 1) as f64 }

impl Plan {
    /// Ke ruang kerja: kotak sebagai satuan, x ke samping, z ke depan.
    fn view(&self, p: V) -> V { let q = sub(p, self.low).map(|x| x * self.k); if self.side { [q[2], q[1], q[0]] } else { q } }
    fn back(&self, p: V) -> V { let q = if self.side { [p[2], p[1], p[0]] } else { p }; std::array::from_fn(|i| q[i] / self.k + self.low[i]) }

    fn read(skins: &[Skin], faces: &[Vec<usize>], side: bool) -> Option<Plan> {
        let (mut low, mut high) = ([f64::MAX; 3], [f64::MIN; 3]); for p in skins.iter().flat_map(|s| &s.points) { for i in 0..3 { low[i] = low[i].min(p[i]); high[i] = high[i].max(p[i]) } }
        let tall = high[1] - low[1]; if !(tall > 1e-9) || (high[0] - low[0]).max(high[2] - low[2]) > 1.8 * tall { return None }
        let mut me = Plan { side, low, k: N as f64 / tall, middle: 0.0, bones: vec![], crotch: 0.0, hip: 0.0, neck: 0.0, chest: 0.0, legs: Default::default(), arms: [None, None] };
        // Permukaan menjadi kotak-kotak, jadi celah kecil antar bagian tertutup sendiri.
        let mut all: HashMap<Cell, ()> = HashMap::new();
        for (s, f) in skins.iter().zip(faces) { for t in f.chunks_exact(3) {
            let Some(p) = t.iter().map(|i| s.points.get(*i).map(|p| me.view(*p))).collect::<Option<Vec<V>>>() else { continue };
            let (u, v) = (sub(p[1], p[0]), sub(p[2], p[0])); let n = (dot(u, u).max(dot(v, v)).sqrt() / 0.6).ceil().clamp(1.0, 200.0) as usize;
            for i in 0..=n { for j in 0..=n - i { let (a, b) = (i as f64 / n as f64, j as f64 / n as f64); all.insert(std::array::from_fn(|k| (p[0][k] + u[k] * a + v[k] * b).floor() as i32), ()); } }
        } }
        let mut slices: Vec<Vec<Cell>> = vec![vec![]; N as usize + 1]; for c in all.keys() { if let Some(s) = slices.get_mut(c[1].max(0) as usize) { s.push(*c) } }
        for s in &mut slices { s.sort() }
        let cut: Vec<Vec<Vec<Cell>>> = slices.iter().map(|s| pieces(s)).collect();

        // Sepasang kaki: dua potongan terpisah yang seimbang, berturut-turut dari bawah. Tangan yang menggantung boleh ada di luarnya.
        let pair = |k: usize, mid: Option<f64>| -> Option<(Vec<Cell>, Vec<Cell>)> {
            let mut v: Vec<&Vec<Cell>> = cut[k].iter().collect(); if v.len() < 2 || v.len() > 6 { return None }
            let m = mid.unwrap_or_else(|| { let big: Vec<&&Vec<Cell>> = v.iter().filter(|p| p.len() >= 8).collect(); (big.iter().map(|p| center(p, 0)).fold(f64::MAX, f64::min) + big.iter().map(|p| center(p, 0)).fold(f64::MIN, f64::max)) / 2.0 });
            v.sort_by(|a, b| (center(a, 0) - m).abs().total_cmp(&(center(b, 0) - m).abs())); let (a, b) = (v[0], v[1]); let (x, y) = (center(a, 0) - m, center(b, 0) - m);
            if x * y >= 0.0 || (x + y).abs() > 7.0 || (a.len().max(b.len()) as f64) > 2.2 * a.len().min(b.len()) as f64 || (center(a, 2) - center(b, 2)).abs() > 14.0 { return None }
            Some(if x > 0.0 { (a.clone(), b.clone()) } else { (b.clone(), a.clone()) })
        };
        let first = (4..14).find_map(|k| pair(k, None).map(|p| (k, p)))?; 
        let mut legs: Vec<(usize, (Vec<Cell>, Vec<Cell>))> = vec![]; let mut gone = 0;
        // Tiap kaki diikuti dari irisan sebelumnya, jadi badan yang miring atau kuda-kuda lebar tetap terbaca.
        for k in first.0..N as usize * 6 / 10 {
            let now = match legs.last() {
                None => Some(first.1.clone()),
                Some((_, (a, b))) => { let next = |p: &[Cell]| cut[k].iter().filter(|q| q.len() >= 5 && (center(q, 0) - center(p, 0)).abs() < 5.0 && (center(q, 2) - center(p, 2)).abs() < 8.0).min_by(|x, y| (center(x, 0) - center(p, 0)).abs().total_cmp(&(center(y, 0) - center(p, 0)).abs())); next(a).zip(next(b)).filter(|(x, y)| !std::ptr::eq(*x, *y) && center(x, 0) > center(y, 0) + 3.0).map(|(x, y)| (x.clone(), y.clone())) }
            };
            match now { Some(p) => { legs.push((k, p)); gone = 0 } None => { gone += 1; if gone > 2 { break } } }
        }
        if legs.len() < N as usize / 9 { return None }
        let top = legs.last()?.0; me.crotch = top as f64 + 1.0; let crotch = me.crotch; let last = &legs.last()?.1; let middle = (center(&last.0, 0) + center(&last.1, 0)) / 2.0; me.middle = middle;
        for (k, p) in &legs { for c in &p.0 { me.legs[0].insert(*c, ()); } for c in &p.1 { me.legs[1].insert(*c, ()); } if *k == first.0 { for y in 0..first.0 { for c in &slices[y] { me.legs[(c[0] as f64).lt(&((center(&p.0, 0) + center(&p.1, 0)) / 2.0)) as usize].insert(*c, ()); } } } }
        let mut hip = crotch + 4.0;
        let at = |s: usize, y: f64| -> V { let near = legs.iter().min_by(|a, b| (a.0 as f64 - y).abs().total_cmp(&(b.0 as f64 - y).abs())).unwrap(); let p = if s == 0 { &near.1.0 } else { &near.1.1 }; [center(p, 0) + 0.5, y, center(p, 2) + 0.5] };

        // Badan: potongan yang memuat garis tengah.
        let core = |y: usize| cut.get(y)?.iter().filter(|p| (center(p, 0) - middle).abs() < 8.0).max_by_key(|p| p.len());
        let depth = core(hip as usize + 4)?; let body = center(depth, 2) + 0.5;

        // Tangan: ujung terjauh di sepanjang permukaan dari garis tengah badan, di luar kaki.
        let low = if crotch < 0.3 * N as f64 { hip.max(0.4 * N as f64) } else { hip };
        let trunk: Vec<Cell> = all.keys().copied().filter(|c| (c[0] as f64 - middle).abs() < 5.0 && c[1] as f64 > low + 14.0).collect();
        // Tangan yang menempel di pinggul atau tas tidak boleh menjadi jalan pintas ke badan.
        let rows = crotch as usize - 2..low as usize + 14; let mut wide: Vec<f64> = rows.clone().filter_map(|y| core(y)).map(|p| width(p, 0)).collect(); wide.sort_by(f64::total_cmp); let half = wide.get(wide.len() / 4).copied().unwrap_or(0.0) / 2.0 + 1.0; let waist = |c: Cell| rows.contains(&(c[1].max(0) as usize)) && (c[0] as f64 - middle).abs() <= half;
        let free = |c: Cell| !me.legs[0].contains_key(&c) && !me.legs[1].contains_key(&c) && !waist(c); let from_core = spread(&all, &trunk, &free);
        let mut joints: [Option<[V; 3]>; 2] = [None, None];
        for s in 0..2 {
            let o = if s == 0 { 1.0 } else { -1.0 };
            let Some((tip, far)) = from_core.iter().filter(|(c, _)| (c[0] as f64 - middle) * o > 6.0 && (c[1] as f64) < 0.93 * N as f64).max_by_key(|(c, f)| (**f, **c)).map(|(c, f)| (*c, *f)) else { continue };
            if far < N / 5 { continue }
            // Dari ujung jari ke arah bahu: irisan membesar mendadak saat memasuki badan.
            let near = spread(&all, &[tip], &|c| free(c) && (c[0] as f64 - middle) * o > 2.0); let mut bands: Vec<Vec<Cell>> = vec![vec![]; 80]; for (c, f) in &near { if let Some(b) = bands.get_mut(*f as usize) { b.push(*c) } }
            let size = |b: &[Cell]| if b.is_empty() { 0.0 } else { width(b, 0).max(width(b, 1)).max(width(b, 2)) };
            let mid = |b: &[Cell]| -> V { std::array::from_fn(|i| center(b, i) + 0.5) };
            let mut thin: Vec<f64> = bands[(far / 6) as usize..((far * 3 / 5).min(79)) as usize].iter().map(|b| size(b)).collect(); thin.sort_by(f64::total_cmp); let thin = thin[thin.len() / 2].max(4.0);
            let end = ((far * 3 / 5).max(18) as usize..(far + 2).min(70) as usize).find(|k| { let b = &bands[*k]; size(b) > 2.1 * thin || (mid(b)[0] - middle).abs() < 5.0 }).unwrap_or(far.min(69) as usize).saturating_sub(1);
            // Lebih pendek dari ini berarti baru sebagian lengannya yang terpisah dari badan.
            if end < 21 { continue }
            let wrist = (end as f64 * 0.25).round() as usize; let elbow = (wrist + end) / 2; let v = [end, elbow, wrist].map(|k| mid(&bands[k]));
            if v[0][1] < hip + 6.0 { continue }
            joints[s] = Some(v); me.arms[s] = Some((near, end as i32));
        }
        // Satu lengan yang tidak terbaca dicerminkan hanya bila keduanya memang ada; kalau tidak, dua-duanya ikut badan.
        let even = |a: &[V; 3], b: &[V; 3]| (0..3).all(|i| (a[i][1] - b[i][1]).abs() < 12.0 && (a[i][0] + b[i][0] - 2.0 * middle - 1.0).abs() < 12.0);
        if !matches!(&joints, [Some(a), Some(b)] if even(a, b)) { joints = [None, None]; me.arms = [None, None] }
        let shoulder = joints[0].zip(joints[1]).map_or(hip + 0.3 * N as f64, |(a, b)| (a[0][1] + b[0][1]) / 2.0);
        // Celana longgar atau jubah menyatukan kedua kaki jauh di bawah pangkalnya.
        if hip < 0.5 * shoulder { hip = 0.58 * shoulder } me.hip = hip;
        let (from, to) = (shoulder as usize + 1, N as usize - 8); if from + 4 > to { return None }
        let wide = |y: usize| core(y).map_or(f64::MAX, |p| width(p, 0)); let head = (from..N as usize - 2).filter_map(|y| core(y)).map(|p| width(p, 0)).fold(0.0, f64::max);
        let slim = (from..to.min(from + 22)).min_by(|a, b| wide(*a).total_cmp(&wide(*b)))?; me.neck = if wide(slim) < 0.85 * head { slim as f64 } else { shoulder + 3.0 }; me.chest = hip + (shoulder - hip) * 0.55;
        let z = |y: f64| core(y as usize).map_or(body, |p| center(p, 2) + 0.5);

        // Depan: ke arah ujung kaki.
        let mean = |r: std::ops::Range<usize>| { let v: Vec<&Cell> = slices[r].iter().flatten().filter(|c| me.legs.iter().any(|l| l.contains_key(*c))).collect(); v.iter().map(|c| c[2] as f64).sum::<f64>() / v.len().max(1) as f64 };
        let front = if mean(0..3) + 0.2 >= mean(7..11) { 1.0 } else { -1.0 }; let ankle = (0.05 * N as f64).max(first.0 as f64); let toe = [0, 1].map(|s| { let foot: Vec<Cell> = slices[0..3].iter().flatten().copied().filter(|c| me.legs[s].contains_key(c)).collect(); let a = at(s, ankle + 3.0); let edge = foot.iter().map(|c| c[2] as f64 * front).fold(f64::MIN, f64::max) * front; [a[0], 1.5, a[2] + (edge - a[2]) * 0.6] });
        let mut b: Vec<(&'static str, Option<usize>, V)> = vec![("Hips", None, [middle + 0.5, hip + 1.0, body]), ("Spine", Some(0), [middle + 0.5, hip + (me.chest - hip) * 0.5, z(hip + (me.chest - hip) * 0.5)]), ("Spine1", Some(1), [middle + 0.5, me.chest, z(me.chest)]), ("Neck", Some(2), [middle + 0.5, me.neck - 1.5, z(me.neck)]), ("Head", Some(3), [middle + 0.5, me.neck + 1.5, z(me.neck)])];
        // Kiri milik tokohnya, bukan kiri yang melihat.
        let turned = (front < 0.0) != side; let names = [["LeftUpLeg", "LeftLeg", "LeftFoot", "LeftToeBase", "LeftArm", "LeftForeArm", "LeftHand"], ["RightUpLeg", "RightLeg", "RightFoot", "RightToeBase", "RightArm", "RightForeArm", "RightHand"]];
        for s in 0..2 {
            let n = names[(s == 1) as usize ^ turned as usize]; let i = b.len(); let (h, a) = (at(s, crotch - 3.0), at(s, ankle + 3.0)); let mut knee = at(s, (hip + ankle) / 2.0); knee[2] = knee[2] * 0.5 + (h[2] + a[2]) * 0.25 + front * 0.4;
            b.push((n[0], Some(0), [h[0], hip, h[2]])); b.push((n[1], Some(i), knee)); b.push((n[2], Some(i + 1), [a[0], ankle, a[2]])); b.push((n[3], Some(i + 2), toe[s]));
            if let Some(j) = joints[s] { let i = b.len(); b.push((n[4], Some(2), j[0])); b.push((n[5], Some(i), j[1])); b.push((n[6], Some(i + 1), j[2])) }
        }
        me.bones = b; Some(me)
    }

    /// Bobot tiap tulang di satu titik, sebelum dihaluskan.
    fn hold(&self, p: V) -> Vec<f64> {
        let v = self.view(p); let c: Cell = v.map(|x| x.floor() as i32); let mut w = vec![0.0; self.bones.len()]; let at = |i: usize| self.bones[i].2; let u = N as f64 / 100.0;
        // Melewati sendi: pembagiannya berpindah halus di sekitar bidang bagi sudut.
        let past = |a: usize, b: usize, c: Option<usize>, soft: f64| { let (x, y) = (unit(sub(at(b), at(a))), c.map_or(unit(sub(at(b), at(a))), |c| unit(sub(at(c), at(b))))); smooth(-soft, soft, dot(sub(v, at(b)), unit(std::array::from_fn(|i| x[i] + y[i])))) };
        let arms = self.arms.iter().enumerate().find_map(|(s, a)| { let (near, end) = a.as_ref()?; let f = near.get(&c).or_else(|| around(c).find_map(|c| near.get(&c)))?; (*f <= *end + 3).then_some((s, *f, *end)) });
        let per = 4 + if self.arms[0].is_some() { 3 } else { 0 };
        if let Some((s, f, end)) = arms {
            let i = 5 + s * per + 4; let root = smooth(end as f64 + 3.0, end as f64 - 4.0, f as f64) * 0.5 + 0.5 * smooth(-2.0 * u, 3.5 * u, dot(sub(v, at(i)), unit(sub(at(i + 1), at(i))))); let (e, h) = (past(i, i + 1, Some(i + 2), 3.5 * u), past(i + 1, i + 2, None, 2.5 * u));
            w[2] = 1.0 - root; w[i] = root * (1.0 - e); w[i + 1] = root * e * (1.0 - h); w[i + 2] = root * e * h; return w
        }
        let leg = self.legs.iter().position(|l| l.contains_key(&c) || (v[1] < self.crotch && around(c).any(|c| l.contains_key(&c))));
        let thigh = smooth(self.hip + 4.0 * u, self.hip - 7.0 * u, v[1]);
        if thigh > 0.0 {
            let right = match leg { Some(s) => s as f64, None => smooth(self.middle + 2.0 * u, self.middle - 2.0 * u, v[0]) };
            for (s, k) in [(0, 1.0 - right), (1, right)] { let i = 5 + s * per; let k = k * thigh; if k <= 0.0 { continue } let (n, a, t) = (past(i, i + 1, Some(i + 2), 4.0 * u), smooth(at(i + 2)[1] + 2.0 * u, at(i + 2)[1] - 1.5 * u, v[1]), 0.8 * past(i + 2, i + 3, None, 2.0 * u)); w[i] += k * (1.0 - n); w[i + 1] += k * n * (1.0 - a); w[i + 2] += k * n * a * (1.0 - t); w[i + 3] += k * n * a * t }
        }
        let rest = 1.0 - thigh; let steps = [(at(0)[1] + at(1)[1]) / 2.0, (at(1)[1] + self.chest) / 2.0, self.neck - 2.0, self.neck + 1.0]; let mut left = rest;
        for (i, y) in steps.into_iter().enumerate() { let soft = if i < 2 { 5.0 } else { 1.6 } * u; let up = smooth(y - soft, y + soft, v[1]); w[i] += left * (1.0 - up); left *= up }
        w[4] += left; w
    }

    fn build(self, d: &mut Doc, skins: &[Skin]) -> Option<()> {
        let base = list(&mut d.j, "nodes").len(); let place: Vec<V> = self.bones.iter().map(|b| self.back(b.2)).collect();
        let scene = d.j["scene"].as_u64().unwrap_or(0) as usize;
        for (i, (name, up, _)) in self.bones.iter().enumerate() { let t = up.map_or(place[i], |u| sub(place[i], place[u])); d.node(json!({"name": name, "translation": t}), up.map(|u| base + u)); }
        list(&mut d.j["scenes"][scene], "nodes").push(json!(base));
        let inv: Vec<f64> = place.iter().flat_map(|p| shift(p.map(|x| -x))).collect(); let inv = d.floats(&inv, "MAT4", 16, None);
        list(&mut d.j, "skins").push(json!({"joints": (base..base + place.len()).collect::<Vec<_>>(), "inverseBindMatrices": inv, "skeleton": base}));
        let mut owned: HashMap<usize, usize> = HashMap::new();
        for s in skins {
            // Bobot dihaluskan bersama tetangganya, supaya ketiak dan lipatan tidak patah.
            let mut near: HashMap<Cell, (Vec<f64>, f64)> = HashMap::new(); let raw: Vec<Vec<f64>> = s.points.iter().map(|p| self.hold(*p)).collect(); let cell = |p: V| -> Cell { self.view(p).map(|x| (x / 1.5).floor() as i32) };
            for (p, w) in s.points.iter().zip(&raw) { let e = near.entry(cell(*p)).or_insert_with(|| (vec![0.0; w.len()], 0.0)); for (a, b) in e.0.iter_mut().zip(w) { *a += b } e.1 += 1.0 }
            for e in near.values_mut() { for x in &mut e.0 { *x /= e.1 } }
            let (mut joints, mut weights): (Vec<u16>, Vec<f64>) = (vec![], vec![]);
            for (p, w) in s.points.iter().zip(&raw) {
                let mut sum = w.iter().map(|x| x * 2.0).collect::<Vec<_>>(); let c = cell(*p); let v = self.view(*p); for n in around(c).chain([c]) { if let Some(e) = near.get(&n) { let d = sub(v, n.map(|x| (x as f64 + 0.5) * 1.5)); let k = (1.0 - dot(d, d) / 6.0).max(0.0); for (a, b) in sum.iter_mut().zip(&e.0) { *a += b * k } } }
                let mut top: Vec<(f64, u16)> = sum.into_iter().enumerate().map(|(i, w)| (w, i as u16)).collect(); top.sort_by(|a, b| b.0.total_cmp(&a.0)); top.truncate(4); let all: f64 = top.iter().map(|t| t.0).sum(); if !(all > 0.0) { return None }
                for (w, i) in top { joints.push(i); weights.push(w / all) }
            }
            // Kulit bertulang mengabaikan letak simpulnya, jadi titik dan arah permukaannya ditulis ulang di ruang dunia.
            let mesh = match owned.get(&s.node) { Some(m) => *m, None => { let all = list(&mut d.j, "meshes"); let m = all[s.mesh].clone(); all.push(m); let id = all.len() - 1; d.j["nodes"][s.node]["mesh"] = json!(id); d.j["nodes"][s.node]["skin"] = json!(0); owned.insert(s.node, id); id } };
            let world = d.world[s.node]; let out = inverse(&world); let count = s.points.len();
            let at: Vec<f64> = s.points.iter().flatten().copied().collect(); let (low, high) = s.points.iter().fold(([f64::MAX; 3], [f64::MIN; 3]), |a, p| (std::array::from_fn(|i| a.0[i].min(p[i])), std::array::from_fn(|i| a.1[i].max(p[i]))));
            let at = d.floats(&at, "VEC3", 3, Some(34962)); d.j["accessors"][at]["min"] = json!(low.map(|x| x as f32)); d.j["accessors"][at]["max"] = json!(high.map(|x| x as f32));
            let part = |d: &Doc, k: &str| d.j["meshes"][mesh]["primitives"][s.part]["attributes"][k].as_u64().and_then(|a| d.read(a as usize));
            let normals = part(d, "NORMAL").map(|n| n.chunks_exact(3).flat_map(|n| crate::usdz::normal(&out, [n[0], n[1], n[2]])).collect::<Vec<f64>>()); let normals = normals.map(|n| d.floats(&n, "VEC3", 3, Some(34962)));
            let tangents = part(d, "TANGENT").map(|n| n.chunks_exact(4).flat_map(|n| { let t = unit(sub(crate::usdz::point(&world, [n[0], n[1], n[2]]), crate::usdz::point(&world, [0.; 3]))); [t[0], t[1], t[2], n[3]] }).collect::<Vec<f64>>()); let tangents = tangents.map(|n| d.floats(&n, "VEC4", 4, Some(34962)));
            let j = d.add(bytemuck::cast_slice(&joints), 5123, "VEC4", count, Some(34962)); let w = d.floats(&weights, "VEC4", 4, Some(34962)); let a = &mut d.j["meshes"][mesh]["primitives"][s.part]["attributes"];
            a["POSITION"] = json!(at); a["JOINTS_0"] = json!(j); a["WEIGHTS_0"] = json!(w); if let Some(n) = normals { a["NORMAL"] = json!(n) } if let Some(t) = tangents { a["TANGENT"] = json!(t) }
        }
        d.link()
    }
}
