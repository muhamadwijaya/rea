//! Pena dan cat film 2D: bentuk vektor bergaris tepi, dan gambar jadi yang ditempel berulang dengan cepat.
use resvg::tiny_skia::{Color, FillRule, GradientStop, LineCap, LineJoin, LinearGradient, Paint, Path, PathBuilder, Pixmap, PixmapMut, Point, RadialGradient, Shader, SpreadMode, Stroke, Transform};

pub type V = (f32, f32);
pub const LINE: u32 = 0x1B1826;

pub fn mix(a: f32, b: f32, k: f32) -> f32 { a + (b - a) * k }
pub fn ease(k: f32) -> f32 { let k = k.clamp(0.0, 1.0); k * k * (3.0 - 2.0 * k) }
/// Melewati sasarannya sedikit lalu kembali, seperti benda yang baru muncul.
pub fn spring(k: f32) -> f32 { let k = k.clamp(0.0, 1.0); let c = 1.9; 1.0 + (c + 1.0) * (k - 1.0).powi(3) + c * (k - 1.0).powi(2) }
pub fn toward(a: V, angle: f32, long: f32) -> V { let r = angle.to_radians(); (a.0 + long * r.sin(), a.1 + long * r.cos()) }
pub fn blend(a: u32, b: u32, k: f32) -> u32 { let c = |s: u32| (mix((a >> s & 255) as f32, (b >> s & 255) as f32, k.clamp(0.0, 1.0)) as u32) << s; c(16) | c(8) | c(0) }
pub fn dark(c: u32, k: f32) -> u32 { blend(c, 0x1C1440, k) }
pub fn lit(c: u32, k: f32) -> u32 { blend(c, 0xFFF6DC, k) }

/// Bilangan acak yang selalu sama untuk benih yang sama, supaya potongan dan rendernya bisa diulang persis.
#[derive(Clone)]
pub struct Dice(u64);
impl Dice {
    pub fn new(seed: u64) -> Self { let mut d = Dice(seed.wrapping_mul(0x9E37_79B9_7F4A_7C15) ^ 0xD1B5_4A32_D192_ED03); d.next(); d.next(); d }
    fn next(&mut self) -> u64 { self.0 ^= self.0 << 13; self.0 ^= self.0 >> 7; self.0 ^= self.0 << 17; self.0 }
    pub fn unit(&mut self) -> f32 { (self.next() >> 40) as f32 / (1u64 << 24) as f32 }
    pub fn of(&mut self, a: f32, b: f32) -> f32 { mix(a, b, self.unit()) }
    pub fn pick(&mut self, n: usize) -> usize { (self.next() >> 20) as usize % n.max(1) }
}
pub fn noise(a: i64, b: u64) -> Dice { Dice::new((a as u64).wrapping_mul(0xA24B_AED4_963E_E407) ^ b.wrapping_mul(0x9FB2_1C65_1E98_DF25)) }

pub fn paint(c: u32, alpha: f32) -> Color { Color::from_rgba8((c >> 16) as u8, (c >> 8) as u8, c as u8, (alpha.clamp(0.0, 1.0) * 255.0) as u8) }

/// Kuas di atas selembar gambar. Semua ukuran dalam sentimeter dunia; [t] mengubahnya menjadi piksel.
pub struct Ink<'a> { pub to: PixmapMut<'a>, pub t: Transform, /** Tebal garis tepi. */ pub line: f32, /** Warna cahaya sekitar, dikalikan ke semua warna. */ pub tint: [f32; 3] }
impl<'a> Ink<'a> {
    pub fn new(to: PixmapMut<'a>) -> Self { Ink { to, t: Transform::identity(), line: 1.6, tint: [1.0; 3] } }
    pub fn shade(&self, c: u32) -> u32 { let f = |s: u32, k: f32| (((c >> s & 255) as f32 * k).min(255.0) as u32) << s; f(16, self.tint[0]) | f(8, self.tint[1]) | f(0, self.tint[2]) }
    pub fn within(&mut self, t: Transform, f: impl FnOnce(&mut Ink)) { let old = self.t; self.t = old.pre_concat(t); f(self); self.t = old }
    fn brush(&self, c: u32, alpha: f32) -> Paint<'static> { let mut p = Paint::default(); p.set_color(paint(self.shade(c), alpha)); p.anti_alias = true; p }
    pub fn fill(&mut self, p: &Path, c: u32) { self.wash(p, c, 1.0) }
    pub fn wash(&mut self, p: &Path, c: u32, alpha: f32) { let b = self.brush(c, alpha); self.to.fill_path(p, &b, FillRule::Winding, self.t, None) }
    pub fn pen(&mut self, p: &Path, c: u32, w: f32, alpha: f32) { let b = self.brush(c, alpha); self.to.stroke_path(p, &b, &Stroke { width: w, line_cap: LineCap::Round, line_join: LineJoin::Round, ..Stroke::default() }, self.t, None) }
    /// Garis tepi di luar bentuknya; digambar sebelum isinya.
    pub fn edge(&mut self, p: &Path) { let w = self.line * 2.0; self.pen(p, LINE, w, 1.0) }
    pub fn both(&mut self, p: &Path, c: u32) { self.edge(p); self.fill(p, c) }
    fn ramp(&mut self, p: &Path, s: Option<Shader<'static>>) { if let Some(shader) = s { let b = Paint { shader, anti_alias: true, ..Paint::default() }; self.to.fill_path(p, &b, FillRule::Winding, self.t, None) } }
    pub fn fade(&mut self, p: &Path, a: V, b: V, from: (u32, f32), to: (u32, f32)) { let s = LinearGradient::new(Point::from_xy(a.0, a.1), Point::from_xy(b.0, b.1), vec![GradientStop::new(0.0, paint(self.shade(from.0), from.1)), GradientStop::new(1.0, paint(self.shade(to.0), to.1))], SpreadMode::Pad, Transform::identity()); self.ramp(p, s) }
    /// Cahaya bulat yang memudar ke tepinya.
    pub fn glow(&mut self, at: V, r: f32, c: u32, alpha: f32) {
        if r <= 0.0 || alpha <= 0.0 { return }
        let m = Point::from_xy(at.0, at.1);
        let s = RadialGradient::new(m, 0.0, m, r, vec![GradientStop::new(0.0, paint(c, alpha)), GradientStop::new(0.45, paint(c, alpha * 0.45)), GradientStop::new(1.0, paint(c, 0.0))], SpreadMode::Pad, Transform::identity());
        self.ramp(&oval(at, r, r), s)
    }
}

pub fn oval(c: V, rx: f32, ry: f32) -> Path {
    let k = 0.5523; let (x, y) = c; let (rx, ry) = (rx.max(0.01), ry.max(0.01)); let mut p = PathBuilder::new();
    p.move_to(x + rx, y); p.cubic_to(x + rx, y + ry * k, x + rx * k, y + ry, x, y + ry); p.cubic_to(x - rx * k, y + ry, x - rx, y + ry * k, x - rx, y);
    p.cubic_to(x - rx, y - ry * k, x - rx * k, y - ry, x, y - ry); p.cubic_to(x + rx * k, y - ry, x + rx, y - ry * k, x + rx, y); p.close(); p.finish().unwrap()
}
pub fn poly(all: &[V]) -> Path { let mut p = PathBuilder::new(); for (i, v) in all.iter().enumerate() { if i == 0 { p.move_to(v.0, v.1) } else { p.line_to(v.0, v.1) } } p.close(); p.finish().unwrap_or_else(|| oval((0.0, 0.0), 0.01, 0.01)) }
pub fn line(all: &[V]) -> Path { let mut p = PathBuilder::new(); for (i, v) in all.iter().enumerate() { if i == 0 { p.move_to(v.0, v.1) } else { p.line_to(v.0, v.1) } } p.finish().unwrap_or_else(|| oval((0.0, 0.0), 0.01, 0.01)) }
/// Kurva mulus melewati titik-titiknya.
pub fn curve(all: &[V], closed: bool) -> Path {
    let n = all.len(); let at = |i: i64| if closed { all[i.rem_euclid(n as i64) as usize] } else { all[i.clamp(0, n as i64 - 1) as usize] };
    let mut p = PathBuilder::new(); p.move_to(all[0].0, all[0].1);
    for i in 0..(if closed { n } else { n - 1 }) as i64 {
        let (a, b, c, d) = (at(i - 1), at(i), at(i + 1), at(i + 2));
        p.cubic_to(b.0 + (c.0 - a.0) / 6.0, b.1 + (c.1 - a.1) / 6.0, c.0 - (d.0 - b.0) / 6.0, c.1 - (d.1 - b.1) / 6.0, c.0, c.1);
    }
    if closed { p.close() } p.finish().unwrap_or_else(|| oval(all[0], 0.01, 0.01))
}
pub fn rect(x: f32, y: f32, w: f32, h: f32) -> Path { poly(&[(x, y), (x + w, y), (x + w, y + h), (x, y + h)]) }
/// Lengan atau kaki: dua lingkaran yang dihubungkan.
pub fn limb(a: V, b: V, ra: f32, rb: f32) -> Path {
    let (dx, dy) = (b.0 - a.0, b.1 - a.1); let l = dx.hypot(dy).max(0.01); let (ux, uy) = (dx / l, dy / l); let (nx, ny) = (-uy, ux); let k = 0.5523; let mut p = PathBuilder::new();
    p.move_to(a.0 + nx * ra, a.1 + ny * ra); p.line_to(b.0 + nx * rb, b.1 + ny * rb);
    p.cubic_to(b.0 + (nx + ux * k) * rb, b.1 + (ny + uy * k) * rb, b.0 + (ux + nx * k) * rb, b.1 + (uy + ny * k) * rb, b.0 + ux * rb, b.1 + uy * rb);
    p.cubic_to(b.0 + (ux - nx * k) * rb, b.1 + (uy - ny * k) * rb, b.0 + (ux * k - nx) * rb, b.1 + (uy * k - ny) * rb, b.0 - nx * rb, b.1 - ny * rb);
    p.line_to(a.0 - nx * ra, a.1 - ny * ra);
    p.cubic_to(a.0 - (nx + ux * k) * ra, a.1 - (ny + uy * k) * ra, a.0 - (ux + nx * k) * ra, a.1 - (uy + ny * k) * ra, a.0 - ux * ra, a.1 - uy * ra);
    p.cubic_to(a.0 + (nx * k - ux) * ra, a.1 + (ny * k - uy) * ra, a.0 + (nx - ux * k) * ra, a.1 + (ny - uy * k) * ra, a.0 + nx * ra, a.1 + ny * ra); p.close(); p.finish().unwrap()
}

/// Gambar jadi beserta versi kecilnya. Letak (0,0) dunia ada di piksel [origin].
pub struct Sprite { mips: Vec<(usize, usize, Vec<u32>)>, /** Piksel per sentimeter. */ pub px: f32, origin: V, pub w: f32, pub h: f32 }
impl Sprite {
    /// [area]: kiri, atas, lebar, dan tinggi dalam sentimeter. [most]: sisi terpanjang dalam piksel.
    pub fn draw(area: (f32, f32, f32, f32), px: f32, most: f32, tint: [f32; 3], line: f32, f: impl FnOnce(&mut Ink)) -> Sprite {
        let px = px.min(most / area.2.max(area.3)); let (w, h) = (((area.2 * px) as u32).max(1), ((area.3 * px) as u32).max(1));
        let mut m = Pixmap::new(w, h).unwrap(); let mut ink = Ink::new(m.as_mut()); ink.t = Transform::from_row(px, 0.0, 0.0, px, -area.0 * px, -area.1 * px); ink.tint = tint; ink.line = line; f(&mut ink);
        Sprite::of(m, px, (-area.0 * px, -area.1 * px))
    }
    pub fn of(m: Pixmap, px: f32, origin: V) -> Sprite {
        let (w, h) = (m.width() as usize, m.height() as usize); let mut mips = vec![(w, h, m.data().chunks_exact(4).map(|c| u32::from_le_bytes([c[0], c[1], c[2], c[3]])).collect::<Vec<u32>>())];
        while mips.last().is_some_and(|m| m.0 > 8 && m.1 > 8) {
            let (w, h, from) = mips.last().unwrap(); let (nw, nh) = (w / 2, h / 2); let mut to = Vec::with_capacity(nw * nh);
            for y in 0..nh { for x in 0..nw { let p = [from[y * 2 * w + x * 2], from[y * 2 * w + x * 2 + 1], from[(y * 2 + 1) * w + x * 2], from[(y * 2 + 1) * w + x * 2 + 1]]; let lane = |s: u32| (p.iter().map(|c| c >> s & 255).sum::<u32>() + 2) / 4 << s; to.push(lane(0) | lane(8) | lane(16) | lane(24)) } }
            mips.push((nw, nh, to));
        }
        Sprite { mips, px, origin, w: w as f32 / px, h: h as f32 / px }
    }
    /// Ditenggelamkan ke warna udara di kejauhan.
    pub fn haze(mut self, c: u32, k: f32) -> Sprite {
        let k = (k.clamp(0.0, 1.0) * 256.0) as u32; let air = [c >> 16 & 255, c >> 8 & 255, c & 255];
        for m in &mut self.mips { for p in &mut m.2 { let a = *p >> 24; if a == 0 { continue } let f = |s: u32, h: u32| ((*p >> s & 255) * (256 - k) + h * a / 255 * k) >> 8; *p = f(0, air[0]) | f(8, air[1]) << 8 | f(16, air[2]) << 16 | a << 24 } } self
    }
    /// Ditempel dengan titik (0,0)-nya di [at] piksel. [scale]: piksel per sentimeter. [blur]: berapa tingkat lebih buram.
    pub fn stamp(&self, to: &mut PixmapMut, at: V, scale: f32, flip: bool, alpha: f32, blur: usize) {
        let k = scale / self.px; if !(k > 0.0005 && k.is_finite() && alpha > 0.0) { return }
        let level = (if k < 1.0 { (1.0 / k).log2().floor() as usize } else { 0 }).saturating_add(blur).min(self.mips.len() - 1); let (sw, sh, from) = &self.mips[level];
        let half = 1.0 / (1 << level) as f32; let k = k / half; let o = (self.origin.0 * half, self.origin.1 * half); let (w, h) = (to.width() as i32, to.height() as i32);
        let left = if flip { at.0 - (*sw as f32 - o.0) * k } else { at.0 - o.0 * k }; let top = at.1 - o.1 * k;
        let (x0, x1) = (left.ceil().max(0.0) as i32, ((left + *sw as f32 * k).floor()).min(w as f32) as i32); let (y0, y1) = (top.ceil().max(0.0) as i32, ((top + *sh as f32 * k).floor()).min(h as f32) as i32);
        if x0 >= x1 || y0 >= y1 { return }
        let step = (65536.0 / k) as i64; let alpha = (alpha.min(1.0) * 256.0) as u32; let (sw, sh) = (*sw as i64, *sh as i64); let data: &mut [u32] = bytemuck::cast_slice_mut(to.data_mut());
        let start = ((x0 as f32 + 0.5 - left) / k * 65536.0) as i64 - 32768;
        for y in y0..y1 {
            let v = ((y as f32 + 0.5 - top) / k * 65536.0) as i64 - 32768; let fy = ((v & 65535) >> 8) as u32; let r0 = (v >> 16).clamp(0, sh - 1) * sw; let r1 = ((v >> 16) + 1).clamp(0, sh - 1) * sw;
            let row = &mut data[(y * w + x0) as usize..(y * w + x1) as usize]; let mut u = start;
            for d in row {
                let fx = ((u & 65535) >> 8) as u32; let mut a = (u >> 16).clamp(0, sw - 1); let mut b = ((u >> 16) + 1).clamp(0, sw - 1); if flip { a = sw - 1 - a; b = sw - 1 - b } u += step;
                let (p, q, r, s) = (from[(r0 + a) as usize], from[(r0 + b) as usize], from[(r1 + a) as usize], from[(r1 + b) as usize]);
                if p | q | r | s == 0 { continue }
                let mut c = if p == q && q == r && r == s { p } else { lerp(lerp(p, q, fx), lerp(r, s, fx), fy) };
                if alpha < 256 { c = scaled(c, alpha) }
                *d = if c >> 24 == 255 { c } else { c + scaled(*d, 256 - (c >> 24)) }
            }
        }
    }
}
/// Dua warna sekaligus dua kanal per kali, tanpa membongkar pikselnya.
#[inline(always)] fn lerp(a: u32, b: u32, k: u32) -> u32 { let n = 256 - k; (((a & 0xFF00FF) * n + (b & 0xFF00FF) * k) >> 8 & 0xFF00FF) | (((a >> 8 & 0xFF00FF) * n + (b >> 8 & 0xFF00FF) * k) & 0xFF00FF00) }
#[inline(always)] fn scaled(a: u32, k: u32) -> u32 { ((a & 0xFF00FF) * k >> 8 & 0xFF00FF) | ((a >> 8 & 0xFF00FF) * k & 0xFF00FF00) }
