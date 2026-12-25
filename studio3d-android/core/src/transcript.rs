use crate::gemini::SpokenWord;
use crate::shape;
use serde::Serialize;
use std::ops::Range;

shape! {
    Moment { from_line: i64, to_line: i64, title: String, caption: String, hashtags: Vec<String>, reason: String, score: i64 }
    Moments { clips: Vec<Moment> }
}

/// Satu kalimat transkrip dengan waktunya.
#[derive(Debug, Clone)]
pub struct Line { pub start: f64, pub end: f64, pub text: String }
#[derive(Debug, Clone)]
pub struct Pick { pub start: f64, pub end: f64, pub moment: Moment }
/// Satu kata teks layar, detik sejak awal klip atau adegan.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct WordTime { pub word: String, pub start: f32, pub end: f32 }

pub fn lines(words: &[SpokenWord]) -> Vec<Line> {
    let mut out = vec![]; let mut from = 0;
    for (i, w) in words.iter().enumerate() {
        let gap = words.get(i + 1).map_or(9.0, |n| n.start - w.end);
        let n = i + 1 - from;
        if gap > 0.7 || (w.text.ends_with(['.', '!', '?']) && n >= 3) || n >= 18 {
            let part = &words[from..=i];
            out.push(Line { start: part[0].start, end: w.end, text: part.iter().map(|w| w.text.as_str()).collect::<Vec<_>>().join(" ") });
            from = i + 1;
        }
    }
    out
}

/// Model gratis punya konteks terbatas, jadi video panjang dibaca per 20 menit.
pub fn windows(lines: &[Line]) -> Vec<Range<usize>> {
    let mut out = vec![]; let mut from = 0;
    for i in 0..lines.len() { if lines[i].end - lines[from].start > 1200.0 || i + 1 == lines.len() { out.push(from..i + 1); from = i + 1 } }
    out
}

pub fn print(lines: &[Line], r: Range<usize>) -> String { r.map(|i| format!("{} [{}s] {}", i + 1, lines[i].start as i64, lines[i].text)).collect::<Vec<_>>().join("\n") }

/// Mengubah nomor baris menjadi waktu, membuang yang tumpang tindih, dan menjaga panjangnya di sekitar target.
pub fn choose(lines: &[Line], mut moments: Vec<Moment>, count: usize, seconds: f64) -> Vec<Pick> {
    moments.sort_by_key(|m| -m.score);
    let mut out: Vec<Pick> = vec![];
    if lines.is_empty() { return out }
    let last = lines.len() - 1;
    let line = |n: i64| (n - 1).clamp(0, last as i64) as usize;
    for m in moments {
        if out.len() == count { break }
        let a = line(m.from_line.min(m.to_line)); let mut b = line(m.from_line.max(m.to_line));
        let len = |b: usize| lines[b].end - lines[a].start;
        while b > a && len(b) > seconds * 1.6 { b -= 1 }
        while b < last && len(b) < seconds * 0.5 && len(b + 1) <= seconds * 1.6 { b += 1 }
        let start = (lines[a].start - 0.15).max(0.0);
        // Satu baris bisa lebih panjang dari batas bila transkripnya tanpa tanda baca.
        let end = (lines[b].end + 0.35).min(start + seconds * 1.6);
        if end - start < 5.0 || out.iter().any(|p| start < p.end && end > p.start) { continue }
        out.push(Pick { start, end, moment: m });
    }
    out
}

/// Kata-kata di dalam potongan, dengan waktu relatif terhadap awal potongan.
pub fn captions(words: &[SpokenWord], start: f64, end: f64) -> Vec<WordTime> {
    let inside: Vec<_> = words.iter().filter(|w| w.end > start && w.start < end).collect();
    inside.iter().enumerate().map(|(i, w)| {
        let next = inside.get(i + 1).map_or(w.end, |n| n.start);
        let until = if next - w.end < 0.8 { next.max(w.end) } else { w.end };
        WordTime { word: w.text.clone(), start: ((w.start - start) as f32).max(0.0), end: (until - start) as f32 }
    }).collect()
}

/// Membagi durasi baris ke kata-katanya menurut panjang huruf, dengan jeda di tanda baca.
pub fn time_words(text: &str, seconds: f32) -> Vec<WordTime> {
    let words: Vec<&str> = text.split_whitespace().collect();
    let weight: Vec<f32> = words.iter().map(|w| w.chars().count() as f32 + 2.0 + if w.ends_with(['.', ',', '!', '?']) { 3.0 } else { 0.0 }).collect();
    let total: f32 = weight.iter().sum::<f32>().max(1.0);
    let mut at = 0.0;
    words.iter().zip(weight).map(|(w, k)| { let start = at; at += k / total * seconds; WordTime { word: w.to_string(), start, end: at } }).collect()
}
