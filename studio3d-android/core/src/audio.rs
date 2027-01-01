use crate::base::*;
use crate::model::MusicMood;
use std::f64::consts::PI;
use std::ops::Range;

pub const RATE: usize = 48_000;

pub fn read_wav(b: &[u8]) -> Res<Vec<f32>> {
    let bad = || fail("Berkas WAV tidak terbaca");
    let u32_at = |p: usize| b.get(p..p + 4).map(|x| u32::from_le_bytes(x.try_into().unwrap()));
    let u16_at = |p: usize| b.get(p..p + 2).map(|x| u16::from_le_bytes(x.try_into().unwrap()));
    if b.len() < 44 || &b[..4] != b"RIFF" { return Err(bad()) }
    let (mut channels, mut rate, mut bits, mut pos) = (1usize, 0usize, 16, 12);
    while pos + 8 <= b.len() {
        // Sebagian mesin TTS menulis ukuran 0 atau -1 saat streaming; baca sampai akhir berkas.
        let left = b.len() - pos - 8;
        let size = u32_at(pos + 4).ok_or_else(bad)? as usize;
        let size = if size > left { left } else { size };
        match &b[pos..pos + 4] {
            b"fmt " => { channels = u16_at(pos + 10).ok_or_else(bad)? as usize; rate = u32_at(pos + 12).ok_or_else(bad)? as usize; bits = u16_at(pos + 22).ok_or_else(bad)? }
            b"data" => {
                if bits != 16 || rate == 0 || channels == 0 { return Err(bad()) }
                let data = &b[pos + 8..pos + 8 + if size == 0 { left } else { size }];
                let mono: Vec<f32> = data.chunks_exact(2 * channels)
                    .map(|f| f.chunks_exact(2).map(|s| i16::from_le_bytes([s[0], s[1]]) as f32 / 32768.0).sum::<f32>() / channels as f32).collect();
                return Ok(resample(mono, rate));
            }
            _ => {}
        }
        pos += 8 + size + (size & 1);
    }
    Err(bad())
}

/// PCM mentah 16-bit mono menjadi 48 kHz.
pub fn pcm(b: &[u8], rate: usize) -> Vec<f32> { resample(b.chunks_exact(2).map(|s| i16::from_le_bytes([s[0], s[1]]) as f32 / 32768.0).collect(), rate) }

/// PCM 16-bit mono.
pub fn write_wav(x: &[f32]) -> Vec<u8> {
    let n = (x.len() * 2) as u32;
    let mut b = Vec::with_capacity(44 + n as usize);
    b.extend(b"RIFF"); b.extend((36 + n).to_le_bytes()); b.extend(b"WAVEfmt "); b.extend(16u32.to_le_bytes()); b.extend(1u16.to_le_bytes()); b.extend(1u16.to_le_bytes());
    b.extend((RATE as u32).to_le_bytes()); b.extend((RATE as u32 * 2).to_le_bytes()); b.extend(2u16.to_le_bytes()); b.extend(16u16.to_le_bytes());
    b.extend(b"data"); b.extend(n.to_le_bytes());
    for s in x { b.extend(((s.clamp(-1.0, 1.0) * 32767.0) as i16).to_le_bytes()) }
    b
}

/// Mengubah laju sampel dengan sinc berjendela, supaya suara 24 kHz tidak mendapat desis bayangan di nada tinggi.
pub fn resample(x: Vec<f32>, rate: usize) -> Vec<f32> {
    if rate == RATE || x.is_empty() { return x }
    const HALF: usize = 16;
    let gcd = { let (mut a, mut b) = (RATE, rate); while b > 0 { (a, b) = (b, a % b) } a };
    let (up, down) = (RATE / gcd, rate / gcd);
    let cut = (RATE as f64 / rate as f64).min(1.0);
    // Letak sampel baru di antara sampel lama hanya punya [up] kemungkinan, jadi bobotnya dihitung sekali.
    let weights: Vec<Vec<f32>> = (0..up).map(|n| {
        let w: Vec<f64> = (0..2 * HALF).map(|k| {
            let d = k as f64 - (HALF - 1) as f64 - n as f64 / up as f64; let a = PI * d * cut;
            (if a.abs() < 1e-9 { 1.0 } else { a.sin() / a }) * (0.5 + 0.5 * (PI * d / HALF as f64).cos())
        }).collect();
        let sum: f64 = w.iter().sum();
        w.iter().map(|v| (v / sum) as f32).collect()
    }).collect();
    let last = x.len() as isize - 1;
    (0..x.len() * up / down).map(|i| {
        let at = (i * down / up) as isize - (HALF as isize - 1);
        weights[i * down % up].iter().enumerate().map(|(k, w)| w * x[(at + k as isize).clamp(0, last) as usize]).sum()
    }).collect()
}

/// Memotong satu rekaman menjadi baris-barisnya. Batas dicari pada jeda hening yang paling panjang dan paling dekat
/// dengan posisi yang diperkirakan dari panjang teks; bila jedanya kurang, dipotong menurut perkiraan itu.
pub fn split(x: &[f32], lines: &[String]) -> Vec<Vec<f32>> {
    let hop = RATE / 100;
    let level: Vec<f32> = x.chunks_exact(hop).map(|c| c.iter().map(|s| s.abs()).sum::<f32>() / hop as f32).collect();
    let floor = level.iter().cloned().fold(0.0, f32::max) * 0.035;
    let loud = |i: &usize| level[*i] > floor;
    let (Some(first), Some(last)) = ((0..level.len()).find(loud), (0..level.len()).rev().find(loud)) else { return lines.iter().map(|_| vec![0.0; RATE]).collect() };
    let mut pauses: Vec<Range<usize>> = vec![];
    let mut i = first;
    while i <= last {
        if loud(&i) { i += 1; continue }
        let from = i;
        while !loud(&i) { i += 1 }
        if i - from >= 12 { pauses.push(from..i) }
    }
    let weights: Vec<f32> = lines.iter().map(|l| l.chars().count() as f32 + 6.0).collect();
    let total: f32 = weights.iter().sum();
    let span = ((last - first) as f32).max(1.0);
    let mut sum = 0.0;
    let expected: Vec<f32> = weights[..weights.len().saturating_sub(1)].iter().map(|w| { sum += w; first as f32 + (last - first) as f32 * sum / total }).collect();
    let cost = |p: &Range<usize>, at: f32| ((p.start + p.end - 1) as f32 / 2.0 - at).abs() / span * 6.0 - p.len().min(120) as f32 / 100.0;
    let cuts: Vec<Range<usize>> = if pauses.len() < expected.len() { expected.iter().map(|e| *e as usize..*e as usize + 1).collect() } else if expected.is_empty() { vec![] } else {
        // Pemrograman dinamis: pilih jeda berurutan dengan total biaya terkecil.
        let (n, m) = (expected.len(), pauses.len());
        let mut best = vec![vec![f32::MAX; m]; n]; let mut from = vec![vec![0usize; m]; n];
        for c in 0..n { for p in c..m {
            let before = if c == 0 { 0.0 } else {
                let k = (c - 1..p).min_by(|a, b| best[c - 1][*a].total_cmp(&best[c - 1][*b])).unwrap();
                from[c][p] = k; best[c - 1][k]
            };
            best[c][p] = before + cost(&pauses[p], expected[c]);
        } }
        let mut p = (0..m).min_by(|a, b| best[n - 1][*a].total_cmp(&best[n - 1][*b])).unwrap();
        let mut out = vec![];
        for c in (0..n).rev() { out.push(pauses[p].clone()); p = from[c][p] }
        out.reverse();
        out
    };
    let pad = 4;
    (0..lines.len()).map(|n| {
        let a = if n == 0 { first } else { cuts[n - 1].end };
        let b = if n == cuts.len() { last + 1 } else { cuts[n].start };
        x[a.saturating_sub(pad) * hop..((b + pad).min(level.len()) * hop).max((a + 1).min(level.len()) * hop)].to_vec()
    }).collect()
}

/// Durasi perkiraan untuk baris tanpa suara.
pub fn silence(line: &str) -> Vec<f32> { vec![0.0; ((line.split_whitespace().count() as f32 / 2.6 * RATE as f32) as usize).max(RATE)] }

/// Pembangkit acak kecil yang hasilnya tetap untuk benih yang sama.
pub struct Dice(pub u64);
impl Dice {
    pub fn next(&mut self) -> u64 { self.0 = self.0.wrapping_add(0x9E3779B97F4A7C15); let mut z = self.0; z = (z ^ (z >> 30)).wrapping_mul(0xBF58476D1CE4E5B9); z = (z ^ (z >> 27)).wrapping_mul(0x94D049BB133111EB); z ^ (z >> 31) }
    pub fn unit(&mut self) -> f64 { (self.next() >> 11) as f64 / (1u64 << 53) as f64 }
    pub fn pick(&mut self, n: usize) -> usize { (self.next() % n.max(1) as u64) as usize }
}

/// Nada sinus meluruh. Memakai osilator rekursif supaya tidak ada sin/exp per sampel.
fn tone(out: &mut [f32], at: usize, len: usize, hz: f64, amp: f64, decay: f64, attack: f64) {
    let w = 2.0 * PI * hz / RATE as f64; let k = 2.0 * w.cos();
    let (mut y, mut before, mut env) = (0.0, -w.sin(), amp);
    let fall = (-decay / RATE as f64).exp(); let rise = (attack * RATE as f64) as usize;
    let end = (at + len).min(out.len());
    for (i, o) in out[at.min(end)..end].iter_mut().enumerate() {
        *o += (y * if i < rise { env * i as f64 / rise as f64 } else { env }) as f32;
        let next = k * y - before; before = y; y = next; env *= fall;
    }
}
fn stamp(out: &mut [f32], at: usize, hit: &[f32]) { for (o, h) in out[at..].iter_mut().zip(hit) { *o += h } }

/// Musik latar disintesis di ponsel, jadi bebas klaim hak cipta. [film]: garapan film, tanpa ketukan drum video pendek.
pub fn music(mood: MusicMood, samples: usize, seed: u64, film: bool) -> Vec<f32> {
    use MusicMood as M;
    // Tempo, nada dasar, akor, drum (0 tanpa, 1 pelan, 2 penuh), kerasnya latar, dan seringnya petikan.
    let (bpm, root, prog, beat, pad, pluck): (usize, i32, [[i32; 3]; 4], u8, f64, f64) = match mood {
        M::CERIA => (116, 60, [[0, 4, 7], [7, 11, 14], [9, 12, 16], [5, 9, 12]], 2, 0.05, 1.0), M::TEGANG => (96, 57, [[0, 3, 7], [-4, 0, 3], [5, 8, 12], [7, 11, 14]], 2, 0.05, 1.0),
        M::SANTAI => (82, 60, [[0, 4, 11], [9, 12, 19], [2, 5, 12], [7, 11, 17]], 2, 0.05, 1.0), M::EPIK => (104, 55, [[0, 3, 7], [-4, 0, 3], [3, 7, 10], [-2, 2, 5]], 2, 0.05, 1.0),
        M::HOROR => (48, 45, [[0, 1, 7], [0, 6, 13], [-1, 3, 6], [0, 8, 11]], 0, 0.1, 0.07), M::MISTERI => (64, 50, [[0, 3, 7], [1, 5, 8], [0, 3, 10], [-2, 3, 7]], 0, 0.08, 0.3),
        M::SEDIH => (58, 57, [[0, 3, 7], [-4, 0, 3], [-7, -4, 0], [-5, -1, 2]], 0, 0.075, 0.4), M::SEJARAH => (70, 50, [[0, 7, 12], [3, 7, 10], [-2, 5, 10], [0, 3, 7]], 1, 0.085, 0.3),
        M::EDUKASI => (100, 62, [[0, 4, 7], [2, 6, 9], [-3, 0, 4], [5, 9, 12]], 1, 0.045, 0.8), M::AKSI => (138, 52, [[0, 3, 7], [0, 3, 8], [-2, 3, 5], [-4, 0, 3]], 2, 0.05, 1.0),
        M::HARU => (68, 57, [[0, 4, 14], [5, 9, 16], [-3, 4, 12], [7, 11, 14]], 0, 0.075, 0.5), M::LUCU => (124, 60, [[0, 4, 7], [0, 5, 9], [2, 7, 11], [0, 4, 10]], 1, 0.02, 0.9),
    };
    let beat = if film { beat.min(1) } else { beat }; let (pad, pluck) = if film { (pad * 1.3, pluck * 0.6) } else { (pad, pluck) };
    let mut out = vec![0f32; samples];
    let mut dice = Dice(seed);
    let step = RATE * 60 / bpm / 4;
    let hz = |note: i32| 440.0 * 2f64.powf((note - 69) as f64 / 12.0);
    let mut hit = |len: usize, f: &mut dyn FnMut(f64, f64) -> f64| -> Vec<f32> { (0..len).map(|i| f(i as f64 / RATE as f64, dice.unit() * 2.0 - 1.0) as f32).collect() };
    let kick = hit(RATE / 5, &mut |t, _| 0.42 * (-t * 16.0).exp() * (2.0 * PI * (48.0 * t + 5.0 * (1.0 - (-t * 32.0).exp()))).sin());
    // Gendang besar yang bergaung, pengganti drum di garapan film.
    let drum = hit(RATE, &mut |t, n| 0.3 * (-t * 5.0).exp() * (2.0 * PI * (52.0 * t + 1.6 * (1.0 - (-t * 18.0).exp()))).sin() + 0.03 * (-t * 30.0).exp() * n);
    let snare = hit(RATE / 7, &mut |t, n| 0.13 * (-t * 24.0).exp() * n);
    let hat = hit(RATE / 28, &mut |t, n| 0.045 * (-t * 110.0).exp() * n);
    for s in 0..samples.div_ceil(step) {
        let at = s * step; let chord = prog[(s / 16) % 4];
        // Latar tanpa drum dibuat bergelombang: dua nada hampir sama yang saling menjauh.
        if s % 16 == 0 { for n in chord { let f = hz(root + n); let (slow, rise) = if beat == 2 { (0.5, 0.25) } else { (0.35, 1.1) }; tone(&mut out, at, step * 18, f, pad, slow, rise); tone(&mut out, at, step * 18, f * if beat == 2 { 2.0 } else { 1.004 }, pad * if beat == 2 { 0.3 } else { 0.8 }, slow, rise) } }
        if s % 2 == 0 && dice.unit() < pluck { let n = chord[dice.pick(3)]; let (long, decay) = if beat == 2 { (3, 9.0) } else { (12, 2.6) }; tone(&mut out, at, step * long, hz(root + 12 + n), 0.09, decay, 0.0) }
        match beat {
            2 => {
                if s % 4 == 0 || (mood != M::SANTAI && s % 16 == 10) { tone(&mut out, at, step * 3, hz(root - 24 + chord[0]), 0.16, 5.0, 0.0) }
                if s % 8 == 0 { stamp(&mut out, at, &kick) }
                if s % 8 == 4 { stamp(&mut out, at, &snare) }
                if s % 2 == 0 { stamp(&mut out, at, &hat) }
            }
            1 => { if s % 16 == 0 { tone(&mut out, at, step * 14, hz(root - 12 + chord[0]), 0.12, 1.2, 0.05) } if s % 16 == 0 || s % 32 == 22 { stamp(&mut out, at, &drum) } }
            _ => if s % 32 == 0 { tone(&mut out, at, step * 30, hz(root - 12 + chord[0]), 0.13, 0.5, 0.6) },
        }
    }
    out
}

/// Menyamakan kerasnya suara narator.
pub fn level(mut voice: Vec<f32>) -> Vec<f32> {
    let peak = voice.iter().fold(0f32, |a, v| a.max(v.abs()));
    if peak > 0.01 { for v in &mut voice { *v *= 0.85 / peak } }
    voice
}

/// Musik otomatis mengecil saat maskot bicara. Hanya puncak yang melewati batas yang dilunakkan, suaranya sendiri tidak diubah.
/// [extra]: bunyi kejadian di layar, boleh kosong.
pub fn mix(voice: &[f32], music: &[f32], extra: &[f32]) -> Vec<f32> {
    let voice = level(voice.to_vec());
    let mut env = 0f32;
    let soft = |x: f32| { let a = x.abs(); if a <= 0.88 { x } else { x.signum() * (0.88 + 0.12 * ((a - 0.88) / 0.12).tanh()) } };
    voice.iter().zip(music).enumerate().map(|(i, (v, m))| {
        env += (v.abs() - env) * if v.abs() > env { 0.01 } else { 0.00006 };
        let tail = ((voice.len() - i) as f32 / (RATE / 2) as f32).min(1.0);
        soft(v + extra.get(i).unwrap_or(&0.0) * (1.0 - 0.45 * (env * 3.0).min(1.0)) + m * (0.9 - 0.55 * (env * 3.0).min(1.0)) * tail)
    }).collect()
}

/// Nada dasar orang yang berbicara, dalam hertz: kira-kira di bawah 165 untuk pria dan di atasnya untuk wanita. None bila terlalu sedikit yang terdengar.
pub fn pitch(x: &[f32]) -> Option<f32> {
    const STEP: usize = 6; const HZ: f32 = (RATE / STEP) as f32;
    // Delapan ribu sampel per detik sudah cukup, dan dua puluh detik pertama sudah mewakili.
    let y: Vec<f32> = x.chunks_exact(STEP).take(HZ as usize * 20).map(|c| c.iter().sum::<f32>() / STEP as f32).collect();
    let top = y.chunks(320).map(|c| c.iter().map(|v| v * v).sum::<f32>()).fold(0f32, f32::max); if top < 1e-3 { return None }
    let mut all: Vec<f32> = vec![];
    for f in y.windows(480).step_by(160) {
        let (a, long) = (&f[..320], 160); let e = a.iter().map(|v| v * v).sum::<f32>(); if e < top * 0.05 { continue }
        let like: Vec<f32> = (20..long).map(|lag| { let b = &f[lag..lag + 320]; a.iter().zip(b).map(|(p, q)| p * q).sum::<f32>() / (e * b.iter().map(|v| v * v).sum::<f32>()).sqrt().max(1e-9) }).collect();
        let best = like.iter().fold(0f32, |m, v| m.max(*v)); if best < 0.6 { continue }
        // Puncak pertama yang hampir setinggi puncak tertinggi; kelipatannya selalu sama miripnya.
        if let Some(k) = (1..like.len() - 1).find(|k| like[*k] > best * 0.88 && like[*k] >= like[k - 1] && like[*k] >= like[k + 1]) { all.push(HZ / (k + 20) as f32) }
    }
    if all.len() < 12 { return None } all.sort_by(f32::total_cmp); Some(all[all.len() / 2])
}

/// Kekerasan suara 0..1 di sekitar sampel [c], untuk menggerakkan wajah maskot.
pub fn loudness(x: &[f32], c: usize) -> f32 {
    let part = &x[c.saturating_sub(1200).min(x.len())..(c + 1200).min(x.len())];
    if part.is_empty() { return 0.0 }
    let n = part.len().div_ceil(8);
    (part.iter().step_by(8).map(|s| s.abs()).sum::<f32>() / n as f32 * 6.0).min(1.0)
}
