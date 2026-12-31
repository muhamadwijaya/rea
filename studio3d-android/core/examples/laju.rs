//! Mengukur lamanya menggambar satu gambar film 2D: cargo run --release --example laju
use studio::anime::{arrival, body::HEROES, views, Reel, Scene, Show};
use studio::model::*;

fn main() {
    let n = 24; let scenes: Vec<Scene> = (0..n).map(|i| {
        let take = Take { place: Place::ALL[i % Place::ALL.len()], hour: Hour::ALL[i % Hour::ALL.len()], act: Act::ALL[i % Act::ALL.len()], face: Face::ALL[0], lens: Lens::ALL[i % Lens::ALL.len()] };
        let cues = vec![arrival(take.act)];
        Scene { start: i as f32 * 4.0, seconds: 4.0, cast: vec![i % HEROES.len(), (i + 3) % HEROES.len()], views: views(&take, i, true, 4.0, &cues, &[false]), take, action: Action::ALL[i % Action::ALL.len()], effect: Effect::ALL[i % Effect::ALL.len()], items: vec![None], cues }
    }).collect();
    let show = Show::new(Reel { width: 720, height: 1280, fps: 30, talk: vec![0.5; n * 120], scenes, accent: 0x5B6CFF, seed: 7 }); let mut page = vec![0u8; 720 * 1280 * 4];
    let mut all: Vec<f64> = (0..n * 6).map(|k| { let t = std::time::Instant::now(); show.scene(k % n, 0.4 + (k / n) as f32 * 0.6, 0.5, &mut page); t.elapsed().as_secs_f64() * 1e3 }).collect();
    all.sort_by(f64::total_cmp); println!("tengah {:.1} ms, 90% di bawah {:.1} ms, jumlah {:.0} ms", all[all.len() / 2], all[all.len() * 9 / 10], all.iter().sum::<f64>());
}
