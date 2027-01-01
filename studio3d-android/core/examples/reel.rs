//! Menyiapkan halaman film buatan Claude dengan naskah contoh, untuk dilihat di peramban komputer.
//! cargo run --example reel -- <folder> [film.js] [lebar tinggi]
//! Bila folder itu berisi bunyi.json (hasil report() dari halamannya), musik dan bunyinya ditulis ke suara.wav.
use studio::{audio, film::Studio, reel};
fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect(); let dir = std::path::Path::new(&a[0]);
    let lines: Vec<String> = studio::app::sample().shots.iter().map(|s| s.narration.clone()).collect();
    let clips: Vec<Vec<f32>> = lines.iter().map(|l| audio::silence(l)).collect(); let (_, times, _) = Studio::timeline(&lines, &clips, false);
    let end = times.last().map_or(0.0, |l| l.start + l.seconds); let talk: Vec<f32> = (0..(end * 30.0) as usize).map(|f| (f as f32 * 0.9).sin().abs()).collect();
    let size = |k: usize, d: u32| a.get(k).and_then(|x| x.parse().ok()).unwrap_or(d);
    let (wide, high) = (size(2, 720), size(3, 1280)); let shape = *studio::model::Frame::ALL.iter().find(|f| f.pixels(wide.min(high)) == (wide, high)).expect("bentuknya tidak ada di pilihan");
    let solid = std::env::var("RUANG").is_ok(); reel::write(dir, &reel::Data { canvas: shape.canvas(), width: wide, height: high, lines: &times, talk: &talk, photo: false, solid }, None).unwrap();
    std::fs::write(dir.join("film.js"), a.get(1).map_or(if solid { reel::SAMPLE3 } else { reel::SAMPLE }.into(), |f| std::fs::read_to_string(f).unwrap())).unwrap();
    if let Some(all) = std::fs::read_to_string(dir.join("bunyi.json")).ok().and_then(|t| serde_json::from_str::<reel::Tried>(&t).ok()) {
        let n = (end * audio::RATE as f32) as usize; let quiet = vec![0.0; n];
        std::fs::write(dir.join("suara.wav"), audio::write_wav(&audio::mix(&quiet, &audio::music(studio::model::MusicMood::CERIA, n, 5, false), &studio::foley::effects(&all.sounds, n)))).unwrap();
    }
    println!("{}", serde_json::to_string(&reel::moments(&times)).unwrap());
}
