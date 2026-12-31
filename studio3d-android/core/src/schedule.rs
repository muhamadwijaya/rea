use crate::base::{Local, DAY, HOUR};
use crate::model::{Beat, Channel, HourScore, Job, Stage};

/// Dipakai sebelum riset jam pertama selesai.
const FALLBACK: [i64; 12] = [19, 12, 17, 21, 7, 15, 10, 20, 13, 9, 16, 18];

/// Data nyata sudah cukup untuk menentukan jam tanpa perkiraan AI.
pub const ENOUGH: usize = 40;

/// Rata-rata bergerak, supaya satu video tidak membuat jamnya melonjak sendirian.
fn smooth(v: &[f64; 24]) -> [f64; 24] { std::array::from_fn(|h| v[(h + 23) % 24] * 0.25 + v[h] * 0.5 + v[(h + 1) % 24] * 0.25) }
/// Hari kerja dan akhir pekan punya kebiasaan menonton yang berbeda.
fn weekend(day: usize) -> bool { day >= 5 }

/// Jam unggah Shorts yang sedang naik di negara penonton, 0-100 per hari dan jam. Yang ditonton lebih cepat dihitung lebih berat.
/// Satu hari saja datanya sedikit, jadi polanya dilengkapi hari sejenis lalu semua hari.
fn market(beats: &[Beat]) -> [[f64; 24]; 7] {
    let mut raw = [[0.0; 24]; 7];
    for b in beats { let l = Local::of(b.at); raw[(l.weekday as usize + 6) % 7][l.hour as usize % 24] += (b.rate.max(0) as f64).sqrt() }
    // Bentuk harinya, bukan ramainya: hari yang kebetulan lebih sering dipantau tidak boleh menang.
    let shape = |days: &dyn Fn(usize) -> bool| -> Option<[f64; 24]> {
        let mut v = [0.0; 24]; for (d, r) in raw.iter().enumerate() { if days(d) { for h in 0..24 { v[h] += r[h] } } }
        let sum: f64 = v.iter().sum(); (sum > 0.0).then(|| smooth(&v).map(|x| x / sum))
    };
    let all = shape(&|_| true);
    let mut out: [[f64; 24]; 7] = std::array::from_fn(|d| {
        let parts = [(0.45, shape(&|x| x == d)), (0.35, shape(&|x| weekend(x) == weekend(d))), (0.2, all)];
        let weight: f64 = parts.iter().filter(|p| p.1.is_some()).map(|p| p.0).sum();
        std::array::from_fn(|h| if weight > 0.0 { parts.iter().filter_map(|(w, v)| v.map(|v| w * v[h])).sum::<f64>() / weight } else { 0.0 })
    });
    let top = out.iter().flatten().cloned().fold(0.0, f64::max); if top > 0.0 { for x in out.iter_mut().flatten() { *x *= 100.0 / top } }
    out
}

/// Video channel ini yang umurnya sudah sehari. Tayangannya dibagi umur (paling banyak tiga hari) supaya video lama tidak menang karena lebih tua.
/// Yang nyaris tidak disebarkan platformnya dilewati: angkanya tidak bercerita apa pun tentang jam.
fn own<'a>(jobs: &[&'a Job]) -> Vec<(&'a Job, f64)> {
    jobs.iter().filter(|j| j.stage == Stage::LIVE && j.metrics.at - j.published_at >= DAY && j.metrics.views >= crate::reach::UNSEEN).map(|j| (*j, j.metrics.views as f64 / ((j.metrics.at - j.published_at) as f64 / HOUR as f64).min(72.0))).collect()
}

/// Skor jam dari tiga bahan: hasil video channel ini sendiri, jam unggah Shorts yang sedang naik, dan perkiraan analis.
/// Bobot data nyata naik bersama jumlahnya, sehingga perkiraan makin kecil perannya. Skornya relatif: jam terbaik seminggu 100, terlemah 0.
pub fn blend(research: &[HourScore], jobs: &[&Job], beats: &[Beat]) -> Vec<HourScore> {
    let live = own(jobs);
    if live.is_empty() && beats.is_empty() { return research.to_vec() }
    let mean = (live.iter().map(|x| x.1).sum::<f64>() / live.len().max(1) as f64).max(0.01);
    let mine: Vec<(usize, i64, f64)> = live.iter().map(|(j, rate)| { let l = Local::of(j.published_at); ((l.weekday as usize + 6) % 7, l.hour as i64, *rate) }).collect();
    let near = market(beats);
    let (own, others) = ((live.len() as f64 / 20.0).min(1.0) * 0.6, (beats.len() as f64 / 60.0).min(1.0) * 0.5);
    let guess = if research.is_empty() { 0.0 } else { (1.0 - own - others).max(0.1) };
    let mut raw: Vec<(i64, i64, f64)> = vec![];
    for day in 1..=7i64 { for hour in 0..24i64 {
        let d = day as usize - 1; let said = research.iter().find(|h| (h.day, h.hour) == (day, hour));
        // Hasil di hari dan jam yang sama paling berarti, lalu hari sejenis, lalu jam sebelahnya. Dua video khayalan setara rata-rata menahan satu video keberuntungan.
        let (sum, seen) = mine.iter().fold((0.0, 0.0), |(s, n), (x, h, rate)| {
            let gap = (h - hour).rem_euclid(24).min((hour - h).rem_euclid(24)); if gap > 1 { return (s, n) }
            let w = (if *x == d { 1.0 } else if weekend(*x) == weekend(d) { 0.7 } else { 0.4 }) * if gap == 1 { 0.4 } else { 1.0 }; (s + w * rate, n + w)
        });
        // Jam yang tidak disebut bahan mana pun tidak ditawarkan.
        if said.is_none() && seen <= 0.0 && near[d][hour as usize] <= 0.0 { continue }
        let proved = (seen > 0.0).then(|| ((sum + mean * 2.0) / (seen + 2.0) / mean * 50.0).clamp(0.0, 100.0));
        let parts = [proved.map(|x| (own, x)), Some((others, near[d][hour as usize])).filter(|x| x.0 > 0.0), Some((guess, said.map_or(20.0, |h| h.score as f64))).filter(|x| x.0 > 0.0)];
        let total: f64 = parts.iter().flatten().map(|x| x.0).sum();
        if total > 0.0 { raw.push((day, hour, parts.iter().flatten().map(|x| x.0 * x.1).sum::<f64>() / total)) }
    } }
    let (low, top) = raw.iter().fold((f64::MAX, f64::MIN), |(a, b), x| (a.min(x.2), b.max(x.2)));
    raw.into_iter().map(|(day, hour, x)| HourScore { day, hour, score: if top > low { ((x - low) / (top - low) * 100.0).round() as i64 } else { 50 } }).collect()
}

/// Dasar jam FYP dalam kalimat, supaya pemilik tahu mana yang diukur dan mana yang diperkirakan.
pub fn basis(c: &Channel, jobs: &[&Job]) -> String {
    let (n, m) = (own(jobs).len(), c.beats.len()); let mut t = vec![];
    if m > 0 { t.push(format!("{m} Shorts YouTube yang sedang naik di negara penontonmu")) }
    if n > 0 { t.push(format!("{n} video channel ini sendiri")) }
    let real = if t.is_empty() { "Belum ada data terukur; ini perkiraan tim.".into() } else { format!("Dihitung dari {}{}.", t.join(" dan "), if c.hours.is_empty() || m >= 60 && n >= 20 { "" } else { ", dilengkapi perkiraan analis" }) };
    let proxy = if m > 0 && c.platform.media != crate::model::Media::YOUTUBE { format!(" {} tidak membagikan jam ramainya, jadi Shorts dipakai sebagai pembanding.", c.platform.media.label()) } else { String::new() };
    format!("{real}{proxy} Ini jam yang peluangnya paling besar, bukan jaminan masuk FYP.")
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
