use crate::base::Local;
use crate::model::{HourScore, Job, Stage};
use std::collections::HashMap;

/// Dipakai sebelum riset jam pertama selesai.
const FALLBACK: [i64; 5] = [19, 12, 17, 21, 7];

/// Menggabungkan perkiraan agen dengan performa nyata. Bobot data nyata naik bersama jumlah video (penuh pada 20),
/// sehingga jadwal makin mengikuti penonton channel itu sendiri.
pub fn blend(research: &[HourScore], jobs: &[&Job]) -> Vec<HourScore> {
    let live: Vec<_> = jobs.iter().filter(|j| j.stage == Stage::LIVE && j.metrics.at > 0).collect();
    if live.is_empty() { return research.to_vec() }
    let mean = (live.iter().map(|j| j.metrics.views as f64).sum::<f64>() / live.len() as f64).max(1.0);
    let mut by_hour: HashMap<i64, Vec<f64>> = HashMap::new();
    for j in &live { by_hour.entry(Local::of(j.published_at).hour as i64).or_default().push(j.metrics.views as f64) }
    let weight = (live.len() as f64 / 20.0).min(1.0) * 0.7;
    research.iter().map(|h| match by_hour.get(&h.hour) {
        None => h.clone(),
        Some(v) => {
            let own = (v.iter().sum::<f64>() / v.len() as f64 / mean * 50.0).clamp(0.0, 100.0);
            HourScore { score: (h.score as f64 * (1.0 - weight) + own * weight).round() as i64, ..h.clone() }
        }
    }).collect()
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
