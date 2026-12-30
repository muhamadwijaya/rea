use crate::base::{Local, DAY, HOUR};
use crate::model::{Beat, Channel, HourScore, Job, Stage};
use std::collections::HashMap;

/// Dipakai sebelum riset jam pertama selesai.
const FALLBACK: [i64; 12] = [19, 12, 17, 21, 7, 15, 10, 20, 13, 9, 16, 18];

/// Data nyata sudah cukup untuk menentukan jam tanpa perkiraan AI.
pub const ENOUGH: usize = 40;
const HOURS: usize = 6;

/// Rata-rata bergerak, supaya satu video tidak membuat jamnya melonjak sendirian.
fn smooth(v: [f64; 24]) -> [f64; 24] { std::array::from_fn(|h| v[(h + 23) % 24] * 0.25 + v[h] * 0.5 + v[(h + 1) % 24] * 0.25) }

/// Jam unggah Shorts yang sedang naik di negara penonton, 0-100. Yang ditonton lebih cepat dihitung lebih berat.
fn market(beats: &[Beat]) -> [f64; 24] {
    let mut v = [0.0; 24];
    for b in beats { v[Local::of(b.at).hour as usize % 24] += (b.rate.max(0) as f64).sqrt() }
    let v = smooth(v); let top = v.iter().cloned().fold(0.0, f64::max);
    v.map(|x| if top > 0.0 { x / top * 100.0 } else { 0.0 })
}

/// Video channel ini yang umurnya sudah sehari. Tayangannya dibagi umur (paling banyak tiga hari) supaya video lama tidak menang karena lebih tua.
fn own<'a>(jobs: &[&'a Job]) -> Vec<(&'a Job, f64)> {
    jobs.iter().filter(|j| j.stage == Stage::LIVE && j.metrics.at - j.published_at >= DAY).map(|j| (*j, j.metrics.views as f64 / ((j.metrics.at - j.published_at) as f64 / HOUR as f64).min(72.0))).collect()
}

/// Skor jam dari tiga bahan: hasil video channel ini sendiri, jam unggah Shorts yang sedang naik, dan perkiraan analis.
/// Bobot data nyata naik bersama jumlahnya, sehingga perkiraan makin kecil perannya. Hasilnya jam-jam terkuat tiap hari.
pub fn blend(research: &[HourScore], jobs: &[&Job], beats: &[Beat]) -> Vec<HourScore> {
    let live = own(jobs);
    if live.is_empty() && beats.is_empty() { return research.to_vec() }
    let mean = (live.iter().map(|x| x.1).sum::<f64>() / live.len().max(1) as f64).max(0.01);
    let mut by_hour: HashMap<i64, Vec<f64>> = HashMap::new();
    for (j, rate) in &live { by_hour.entry(Local::of(j.published_at).hour as i64).or_default().push(*rate) }
    let near = market(beats);
    let (mine, others) = ((live.len() as f64 / 20.0).min(1.0) * 0.6, (beats.len() as f64 / 60.0).min(1.0) * 0.5);
    let guess = if research.is_empty() { 0.0 } else { (1.0 - mine - others).max(0.1) };
    let mut out = vec![];
    for day in 1..=7 {
        let mut all: Vec<HourScore> = (0..24).filter_map(|hour| {
            let said = research.iter().find(|h| (h.day, h.hour) == (day, hour));
            let proved = by_hour.get(&hour).map(|v| (v.iter().sum::<f64>() / v.len() as f64 / mean * 50.0).clamp(0.0, 100.0));
            // Jam yang tidak disebut bahan mana pun tidak ditawarkan.
            if said.is_none() && proved.is_none() && near[hour as usize] <= 0.0 { return None }
            let parts = [proved.map(|x| (mine, x)), Some((others, near[hour as usize])).filter(|x| x.0 > 0.0), Some((guess, said.map_or(20.0, |h| h.score as f64))).filter(|x| x.0 > 0.0)];
            let total: f64 = parts.iter().flatten().map(|x| x.0).sum();
            (total > 0.0).then(|| HourScore { day, hour, score: (parts.iter().flatten().map(|x| x.0 * x.1).sum::<f64>() / total).round() as i64 })
        }).collect();
        all.sort_by_key(|h| -h.score); all.truncate(HOURS); all.sort_by_key(|h| h.hour); out.extend(all);
    }
    out
}

/// Dasar jam FYP dalam kalimat, supaya pemilik tahu mana yang diukur dan mana yang diperkirakan.
pub fn basis(c: &Channel, jobs: &[&Job]) -> String {
    let (n, m) = (own(jobs).len(), c.beats.len()); let mut t = vec![];
    if m > 0 { t.push(format!("{m} Shorts yang sedang naik di negara penontonmu")) }
    if n > 0 { t.push(format!("{n} video channel ini sendiri")) }
    let real = if t.is_empty() { "Belum ada data terukur; ini perkiraan tim.".into() } else { format!("Dihitung dari {}{}.", t.join(" dan "), if c.hours.is_empty() || m >= 60 && n >= 20 { "" } else { ", dilengkapi perkiraan analis" }) };
    format!("{real} Ini jam yang peluangnya paling besar, bukan jaminan masuk FYP.")
}

pub fn hours_for(day: i64, scores: &[HourScore], count: usize) -> Vec<i64> {
    let mut ranked: Vec<_> = scores.iter().filter(|h| h.day == day).collect();
    ranked.sort_by_key(|h| -h.score);
    let mut out = vec![];
    for h in ranked.iter().map(|h| h.hour).chain(FALLBACK) { if !out.contains(&h) { out.push(h) } }
    out.truncate(count);
    out.sort();
    out
}

/// Slot berikutnya setelah [now] yang belum dipakai pekerjaan lain.
pub fn next_slot(now: i64, scores: &[HourScore], per_day: i64, taken: &[i64]) -> i64 {
    let today = Local::of(now);
    for d in 0..=60 {
        let weekday = (today.weekday as i64 - 1 + d) % 7 + 1;
        for h in hours_for(weekday, scores, per_day.max(1) as usize) {
            let at = today.at(d as i32, h as i32);
            if at > now && !taken.contains(&at) { return at }
        }
    }
    today.at(61, 19)
}
