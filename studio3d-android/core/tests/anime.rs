//! Film 2D: setiap tempat, lakon, dan lensa harus menghasilkan gambar yang ada isinya.
use studio::anime::{arrival, body::HEROES, item, views, Reel, Scene, Show, Studio2D};
use studio::model::*;
use std::collections::HashMap;

const SVG: &str = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 200'><circle cx='100' cy='100' r='90' fill='#e00000'/><rect x='70' y='70' width='60' height='60' fill='#ffff00'/></svg>";
const W: u32 = 180; const H: u32 = 320;
fn svg(name: &str) -> String { let f = std::env::temp_dir().join(format!("studio-{}-{name}.svg", std::process::id())); std::fs::write(&f, SVG).unwrap(); f.display().to_string() }
fn reel(all: Vec<(Take, Option<String>)>) -> Reel {
    let scenes = all.into_iter().enumerate().map(|(i, (take, f))| { let cues = vec![arrival(take.act)]; let ready = [f.is_some()]; Scene { start: i as f32 * 4.0, seconds: 4.0, cast: vec![i % HEROES.len(), (i + 3) % HEROES.len()], views: views(&take, i, true, 4.0, &cues, &ready), take, action: Action::ALL[i % Action::ALL.len()], effect: Effect::ALL[i % Effect::ALL.len()], items: vec![f], cues } }).collect::<Vec<_>>();
    Reel { width: W, height: H, fps: 30, talk: vec![0.5; scenes.len() * 120], scenes, accent: 0x5B6CFF, seed: 7 }
}
/// Bagian layar yang ditempati warna terbanyak.
fn plain(page: &[u8]) -> f32 { let mut seen: HashMap<[u8; 3], usize> = HashMap::new(); for p in page.chunks_exact(4) { *seen.entry([p[0] / 24, p[1] / 24, p[2] / 24]).or_default() += 1 } *seen.values().max().unwrap() as f32 / (W * H) as f32 }

#[test]
fn tidak_ada_tempat_lakon_atau_lensa_yang_layarnya_kosong() {
    let f = svg("semua"); let n = Place::ALL.len() * 4;
    let all: Vec<_> = (0..n).map(|i| (Take { place: Place::ALL[i / 4], hour: Hour::ALL[i % Hour::ALL.len()], act: Act::ALL[i % Act::ALL.len()], face: Face::ALL[i % Face::ALL.len()], lens: Lens::ALL[(i / 2) % Lens::ALL.len()] }, (i % 3 > 0).then(|| f.clone()))).collect();
    let show = Show::new(reel(all)); let show = &show;
    std::thread::scope(|s| for k in 0..4 { s.spawn(move || for i in (k..n).step_by(4) { let mut page = vec![0u8; (W * H * 4) as usize]; for t in [0.5, 2.3, 3.7] { show.scene(i, t, 0.5, &mut page); let p = plain(&page); assert!(p < 0.72, "adegan {i} detik {t}: {:?} {:.0}% satu warna", show.reel.scenes[i].take, p * 100.0); assert!(page.chunks_exact(4).all(|p| p[3] == 255)) } }); });
}

#[test]
fn benda_yang_disorot_terlihat_utuh_dan_jelas() {
    let f = svg("sorot");
    for act in Act::ALL {
        let show = Show::new(reel(vec![(Take { place: Place::PADANG, hour: Hour::SIANG, act: *act, face: Face::SENANG, lens: Lens::LUAS }, Some(f.clone()))])); let on = show.reel.scenes[0].views.iter().find(|v| v.lens == Lens::BENDA).unwrap_or_else(|| panic!("{act:?} tidak menyorot bendanya")).at;
        let mut page = vec![0u8; (W * H * 4) as usize]; let mut best = 0;
        for k in 0..6 { show.scene(0, on + 0.25 + k as f32 * 0.15, 0.5, &mut page);
            let red = |x: u32, y: u32| { let p = &page[((y * W + x) * 4) as usize..]; p[0] > 150 && p[1] < 60 && p[2] < 60 }; let all: Vec<(u32, u32)> = (0..H).flat_map(|y| (0..W).map(move |x| (x, y))).filter(|(x, y)| red(*x, *y)).collect(); if all.is_empty() { continue }
            let (a, b) = (all.iter().map(|p| p.0).min().unwrap(), all.iter().map(|p| p.0).max().unwrap()); if a > 0 && b < W - 1 { best = best.max(b - a) } }
        assert!(best > W / 4, "{act:?}: lebar benda yang terlihat utuh hanya {best} dari {W}");
    }
}

#[test]
fn kamera_terus_berganti_sudut_dan_tempat_baru_dibuka_lebar() {
    for act in Act::ALL { for lens in Lens::ALL { for secs in [1.0, 3.0, 6.0, 11.0] {
        let t = Take { place: Place::DESA, hour: Hour::SIANG, act: *act, face: Face::SENANG, lens: *lens }; let v = views(&t, 3, true, secs, &[0.4, 2.0], &[true, false]);
        assert!(matches!(v[0].lens, Lens::LUAS | Lens::ATAS | Lens::IKUTI) && v[0].at == 0.0); assert!(v.iter().all(|x| x.on <= 0 && x.at < secs));
        for w in v.windows(2) { assert!(w[1].at - w[0].at > 0.9 && w[1].at - w[0].at <= 2.8, "{w:?}"); assert!((w[0].lens, w[0].on) != (w[1].lens, w[1].on), "{w:?}") } assert!(secs - v.last().unwrap().at <= 2.8);
    } } }
}

#[test]
fn film_diputar_berurutan_dan_sama_dengan_gambar_satuannya() {
    let mut r = reel(vec![(Take { place: Place::ATAP, hour: Hour::MALAM, act: Act::MELOMPAT, face: Face::SERIUS, lens: Lens::IKUTI }, None)]); r.talk.truncate(40); let show = Show::new(r.clone()); let film = Studio2D::open(r); let (mut a, mut b) = (vec![0u8; (W * H * 4) as usize], vec![0u8; (W * H * 4) as usize]); let mut n = 0;
    while film.next(&mut a) { if n % 13 == 0 { show.draw(n, &mut b); assert!(a == b, "gambar {n} berbeda") } n += 1 } assert_eq!(n, 40);
    // Ditutup di tengah jalan tidak boleh menggantung.
    drop(Studio2D::open(show.reel.clone()));
}

#[test]
fn hanya_gambar_yang_sah_yang_diterima() {
    assert!(item::sound(SVG)); for bad in ["", "<svg>", "bukan svg", "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 9 9'></svg>", "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 9 9'><image href='file:///etc/passwd' width='9' height='9'/></svg>"] { assert!(!item::sound(bad), "{bad}") }
}
