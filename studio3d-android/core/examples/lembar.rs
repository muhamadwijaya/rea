//! Lembar contoh film 2D untuk diperiksa mata: `cargo run --release --example lembar -- keluar.png "DESA,SIANG,LARI,SENANG,IKUTI,2,1.0" ...`
//! Tiap contoh: tempat, waktu, lakon, wajah, lensa, jumlah pemain, detik, lalu berkas benda bila ada.
use studio::anime::{cast, Reel, Scene, Show, View};
use studio::model::*;
fn one<T: serde::de::DeserializeOwned>(t: &str) -> T { serde_json::from_value(serde_json::json!(t)).expect(t) }
fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect(); let (w, h) = (360u32, 640u32); let all = &a[1..]; let across = all.len().min(5) as u32; let down = (all.len() as u32).div_ceil(across.max(1));
    let mut sheet = image::RgbaImage::new(across * w, down * h);
    for (i, x) in all.iter().enumerate() {
        let v: Vec<&str> = x.split(',').collect(); let take = Take { place: one(v[0]), hour: one(v[1]), act: one(v[2]), face: one(v[3]), lens: one(v[4]) }; let n: usize = v[5].parse().unwrap(); let t: f32 = v[6].parse().unwrap();
        let mut shot = studio::app::sample().shots[0].clone(); shot.cast = studio::anime::body::HEROES.iter().cycle().skip(i).take(n).map(|h| h.name.to_string()).collect(); let people = if n == 0 { vec![] } else { cast(&shot, take.act, i) };
        let items = v[7..].iter().map(|f| Some(f.to_string())).collect::<Vec<_>>(); let lens = take.lens; let cues = vec![0.3; items.len()];
        let scene = Scene { start: 0.0, seconds: 6.0, take, cast: people, action: Action::MUNCUL, effect: Effect::TIDAK_ADA, items, cues, views: vec![View { at: 0.0, lens, on: 0 }] };
        let show = Show::new(Reel { width: w * 2, height: h * 2, fps: 30, talk: vec![0.5; 200], scenes: vec![scene], accent: 0xEC4647, seed: 11 + i as u64 }); let mut page = vec![0u8; (w * h * 16) as usize];
        show.scene(0, t, 0.6, &mut page); let began = std::time::Instant::now(); for _ in 0..3 { show.scene(0, t, 0.6, &mut page) } eprintln!("{x}: {:?}", began.elapsed() / 3);
        let img = image::imageops::thumbnail(&image::RgbaImage::from_raw(w * 2, h * 2, page).unwrap(), w, h); image::imageops::replace(&mut sheet, &img, (i as u32 % across * w) as i64, (i as u32 / across * h) as i64);
    }
    image::DynamicImage::ImageRgba8(sheet).to_rgb8().save(&a[0]).unwrap();
}
