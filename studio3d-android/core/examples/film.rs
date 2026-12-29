//! Satu film 2D utuh untuk diperiksa mata: `cargo run --example film -- papan.json lembar.png rencana.json`
//! Papannya Storyboard; lamanya dikira dari panjang kalimat. Hasilnya satu gambar per potongan kamera, dan rencana untuk layar uji di ponsel.
use studio::{anime::{Reel, Show, Studio2D}, film::scene, model::*, transcript::WordTime};
fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect(); let given: serde_json::Value = serde_json::from_str(&std::fs::read_to_string(&a[0]).unwrap()).unwrap(); let board: Storyboard = serde_json::from_value(given["board"].clone()).unwrap(); let models: std::collections::BTreeMap<i64, String> = serde_json::from_value(given["models"].clone()).unwrap();
    let (mut at, mut scenes, mut shots) = (0.0f32, vec![], vec![]);
    for (i, s) in board.shots.iter().enumerate() {
        let n = s.narration.split_whitespace().count(); let long = n as f32 * 0.38 + 0.3; let words: Vec<WordTime> = s.narration.split_whitespace().enumerate().map(|(k, w)| WordTime { word: w.into(), start: k as f32 * 0.38, end: (k + 1) as f32 * 0.38 }).collect();
        let extras: Vec<Option<&String>> = (0..s.extras.len()).map(|k| models.get(&slot(i, k))).collect();
        scenes.push(scene(s, i, i.checked_sub(1).map(|k| &board.shots[k]), at, long, models.get(&(i as i64)).cloned(), &extras, &studio::shots::cues(s, &words))); shots.push(serde_json::json!({"shot": s, "start": at, "seconds": long, "words": words})); at += long;
    }
    let talk: Vec<f32> = (0..(at * 30.0) as usize).map(|f| ((f as f32 * 0.7).sin() * 0.4 + 0.4).max(0.0)).collect(); let reel = Reel { width: 720, height: 1280, fps: 30, talk: talk.clone(), scenes, accent: 0xEC4647, seed: 5 };
    if let Some(p) = a.get(2) { std::fs::write(p, serde_json::json!({"anime": reel, "shots": shots, "talk": talk, "sound": "/data/local/tmp/peraga/suara.wav", "fps": 30, "width": 720, "height": 1280, "bitrate": 5_000_000, "accent": 0xEC4647, "out": "/data/local/tmp/peraga/film.mp4"}).to_string()).unwrap(); }
    // Dengan argumen keempat "-", semua gambarnya dikirim mentah ke ffmpeg lewat keluaran standar.
    if a.get(3).is_some() { use std::io::Write; let film = Studio2D::open(reel); let mut page = vec![0u8; 720 * 1280 * 4]; let mut to = std::io::stdout().lock(); while film.next(&mut page) { to.write_all(&page).unwrap() } return }
    let show = Show::new(reel); let all: Vec<(usize, f32)> = show.reel.scenes.iter().enumerate().flat_map(|(i, s)| s.views.iter().enumerate().map(move |(k, v)| (i, v.at + (s.views.get(k + 1).map_or(s.seconds, |n| n.at) - v.at) * 0.6))).collect();
    let (w, h, across) = (240u32, 427u32, 8u32); let mut sheet = image::RgbaImage::new(w * across, h * (all.len() as u32).div_ceil(across)); let mut page = vec![0u8; 720 * 1280 * 4];
    for (n, (i, t)) in all.iter().enumerate() { show.scene(*i, *t, 0.5, &mut page); let img = image::imageops::thumbnail(&image::RgbaImage::from_raw(720, 1280, page.clone()).unwrap(), w, h); image::imageops::replace(&mut sheet, &img, (n as u32 % across * w) as i64, (n as u32 / across * h) as i64); }
    image::DynamicImage::ImageRgba8(sheet).to_rgb8().save(&a[1]).unwrap(); println!("{} potongan, {at:.1} detik", all.len());
}
