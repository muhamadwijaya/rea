mod common;
use common::Dir;
use studio::audio::{self, RATE};
use studio::base::*;
use studio::gemini::SpokenWord;
use studio::model::*;
use studio::store::Store;

#[test]
fn jam_maya_masuk_sebelum_skrip_halamannya() {
    use studio::reel::{clocked, titled}; let j = "<script src=\"jam.js\"></script>";
    assert_eq!(clocked("<!DOCTYPE html><html><HEAD lang=x><script>a</script></HEAD>"), format!("<!DOCTYPE html><html><HEAD lang=x>{j}<script>a</script></HEAD>")); assert_eq!(clocked("<!doctype html><header>a</header>"), format!("<!doctype html>{j}<header>a</header>")); assert_eq!(clocked("<p>é</p>"), format!("{j}<p>é</p>"));
    assert_eq!(titled("<TITLE> Bola é </TITLE>"), "Bola é"); assert_eq!(titled("<title>tanpa tutup"), "");
}
use studio::{archive, brain, mesh, roster, schedule, social, transcript};
use std::sync::Arc;

// .cargo/config.toml memakai TZ=UTC. 25 Desember 2026 adalah Jumat (5).
fn ms(day: i64, hour: i64) -> i64 { 1_798_156_800_000 + (day - 25) * DAY + hour * HOUR }
fn h(day: i64, hour: i64, score: i64) -> HourScore { HourScore { day, hour, score } }
fn store(f: &std::path::Path) -> Store { Store::open(f.into(), Arc::new(now), Box::new(|| ())) }

#[test]
fn slot_mengikuti_jam_terbaik_dan_melewati_yang_dipakai() {
    let s = [h(5, 20, 90), h(5, 9, 80), h(5, 13, 10), h(6, 8, 99)];
    assert_eq!(Local::of(ms(25, 10)).weekday, 5);
    assert_eq!(schedule::next_slot(ms(25, 10), &s, 2, &[]), ms(25, 20));
    assert_eq!(schedule::next_slot(ms(25, 10), &s, 2, &[ms(25, 20)]), ms(26, 8));
    assert_eq!(schedule::next_slot(ms(25, 10), &[], 1, &[]), ms(25, 19));
}

#[test]
fn video_yang_tidak_disebarkan_dikenali_dan_dibandingkan_per_cara_terbit() {
    use studio::{model::Platform, reach::reach}; let tt = Platform::TIKTOK;
    let v = |day: i64, views, id: &str| Job { id: format!("j{day}"), platform: tt, stage: Stage::LIVE, published_at: ms(day, 0), remote_id: Some(id.into()), metrics: Metrics { views, at: ms(day + 2, 0), ..Default::default() }, ..Default::default() };
    let mut all: Vec<Job> = (0..6).map(|d| v(d, 300, "7123")).collect(); all.extend((6..16).map(|d| v(d, d % 2, "web-1")));
    let r = reach(tt, &all, false); assert!(r.blocked && r.unseen == 10 && r.before == 300 && r.verdict.contains("bukan salah jam"), "{r:?}"); assert_eq!(r.steps.len(), 3);
    assert_eq!(r.ways.iter().map(|w| (w.videos, w.views)).collect::<Vec<_>>(), [(10, 0), (6, 300)]);
    // Yang dibagikan sendiri memakai nomor pekerjaannya; hasilnya dipisah supaya bisa dibandingkan.
    all.push(v(20, 500, "j20")); assert!(reach(tt, &all, true).ways.iter().any(|w| w.name.starts_with("Dibagikan") && w.views == 500));
    let good: Vec<Job> = (0..5).map(|d| v(d, 200, "7")).collect(); let r = reach(tt, &good, false); assert!(!r.blocked && r.steps.is_empty()); assert!(!reach(tt, &good[..2], false).blocked);
}

#[test]
fn data_nyata_menggeser_skor_jam() {
    let live = |hour, views| Job { stage: Stage::LIVE, published_at: ms(25, hour), metrics: Metrics { views, at: ms(28, hour), ..Default::default() }, ..Default::default() };
    let research = [h(5, 12, 80), h(5, 20, 60)];
    let jobs: Vec<Job> = (0..10).flat_map(|_| [live(20, 1000), live(12, 10)]).collect();
    let out = schedule::blend(&research, &jobs.iter().collect::<Vec<_>>(), &[]);
    let score = |all: &[HourScore], d: i64, h: i64| all.iter().find(|x| (x.day, x.hour) == (d, h)).map_or(-1, |x| x.score);
    assert!(score(&out, 5, 20) > score(&out, 5, 12), "{out:?}");
    assert_eq!(schedule::blend(&research, &[], &[]), research);
    // Shorts yang sedang naik banyak diunggah pukul 9; jam itu muncul walau analis tidak menyebutnya, dan dasarnya ditulis jujur.
    let nine = Local::of(1_798_185_600_000).at(0, 9); let beats: Vec<Beat> = (0..80).map(|i| Beat { id: i.to_string(), at: if i % 4 == 0 { nine + 6 * HOUR } else { nine }, rate: 100 }).collect();
    let out = schedule::blend(&research, &[], &beats); assert!(score(&out, 2, 9) > score(&out, 2, 15)); assert_eq!(schedule::hours_for(2, &out, 1), [9]);
    // Skornya relatif, jadi peta jamnya selalu punya jam terbaik dan terlemah yang jelas bedanya.
    assert_eq!((out.iter().map(|x| x.score).max(), out.iter().map(|x| x.score).min()), (Some(100), Some(0)));
    // Akhir pekan yang polanya lain tidak ikut disamakan dengan hari kerja.
    let monday = Local::of(ms(21, 0)); let split: Vec<Beat> = (0..70).map(|i| { let d = i % 7; Beat { id: i.to_string(), at: monday.at(d as i32, if d >= 5 { 10 } else { 19 }), rate: 100 } }).collect();
    let out = schedule::blend(&[], &[], &split); assert_eq!((schedule::hours_for(2, &out, 1), schedule::hours_for(6, &out, 1)), (vec![19], vec![10]));
    let c = Channel { beats, ..Default::default() }; assert!(schedule::basis(&c, &[]).starts_with("Dihitung dari 80 Shorts")); assert!(schedule::basis(&Channel::default(), &[]).contains("perkiraan tim"));
}

#[test]
fn skema_menutup_properti_tambahan_dan_nama_isian_cocok() {
    let s = Storyboard::schema();
    assert_eq!(s["additionalProperties"], false);
    let shot = &s["properties"]["shots"]["items"];
    assert!(shot["properties"]["setting"]["enum"].as_array().unwrap().iter().any(|v| v == "LUAR_ANGKASA"));
    // Nama di skema harus persis nama yang dibaca serde, termasuk "move" yang merupakan kata kunci Rust.
    let made = serde_json::to_value(&studio::app::sample().shots[0]).unwrap();
    let mut a: Vec<_> = made.as_object().unwrap().keys().cloned().collect(); a.sort();
    let mut b: Vec<_> = shot["required"].as_array().unwrap().iter().map(|v| v.as_str().unwrap().to_string()).collect(); b.sort();
    assert_eq!(a, b); assert!(a.contains(&"move".to_string()));
}

#[test]
fn state_bertahan_dan_berkas_rusak_tidak_dibuang() {
    let d = Dir::new(); let f = d.file("s.json");
    store(&f).update(|s| s.channel_mut(Platform::TIKTOK).account_name = "robo".into());
    assert_eq!(store(&f).get().channel(Platform::TIKTOK).account_name, "robo");
    std::fs::write(&f, "{rusak").unwrap();
    assert_eq!(store(&f).get().staff.len(), 47);
    assert_eq!(std::fs::read_to_string(d.file("s.json.rusak")).unwrap(), "{rusak");
}

#[test]
fn data_lama_mendapat_karyawan_dan_keahlian_tanpa_menimpa_suntingan() {
    let d = Dir::new(); let f = d.file("s.json");
    let mut staff: Vec<Employee> = roster::initial(&Platform::FIRST, 0).into_iter().filter(|e| e.role != Role::MODELER && e.platform.is_some()).collect();
    for e in &mut staff { e.skill.clear(); if e.role == Role::WRITER { e.job_desk = "suntingan".into() } }
    let mut v = serde_json::to_value(AppState { staff, ..Default::default() }).unwrap();
    // Versi 2 belum mengenal pilihan alat, dan versi mendatang bisa membawa isian yang belum dikenal.
    v["company"].as_object_mut().unwrap().remove("tool"); v["baru"] = 1.into();
    std::fs::write(&f, v.to_string()).unwrap();
    let s = store(&f).get();
    assert_eq!(s.staff.len(), 47); assert_eq!(s.staff.iter().filter(|e| e.job_desk == "suntingan").count(), 4);
    assert_eq!(s.company.tool, Tool::BLENDER);
    assert!(!d.file("s.json.rusak").exists());
}

#[test]
fn semua_keahlian_karyawan_inti_ada_di_katalog() {
    assert!(roster::agency().len() >= 280);
    for e in roster::initial(&Platform::FIRST, 0) { if !matches!(e.role, Role::RENDER | Role::PUBLISHER) { assert!(roster::talent(&e.skill).is_some_and(|t| t.guide.len() > 100), "{} {}", e.id, e.skill) } }
}

#[test]
fn wav_stereo_24_khz_menjadi_48_khz() {
    let n = 2400; let mut b: Vec<u8> = b"RIFF\0\0\0\0WAVEfmt ".to_vec();
    for v in [16u32, 1 | 2 << 16, 24000, 96000, 4 | 16 << 16] { b.extend(v.to_le_bytes()) }
    b.extend(b"data"); b.extend((-1i32).to_le_bytes());
    for _ in 0..n { b.extend(16384i16.to_le_bytes()); b.extend(0i16.to_le_bytes()) }
    let x = audio::read_wav(&b).unwrap();
    assert_eq!(x.len(), 4800); assert!((x[100] - 0.25).abs() < 0.001);
    let again = audio::read_wav(&audio::write_wav(&x)).unwrap();
    assert_eq!(again.len(), 4800); assert!((again[100] - 0.25).abs() < 0.001);
    assert!(audio::read_wav(b"RIFF").is_err()); assert!(audio::read_wav(&b[..30]).is_err());
}

#[test]
fn suara_24_khz_dinaikkan_tanpa_desis_bayangan() {
    let wav = |hz: f32| { let mut b: Vec<u8> = b"RIFF\0\0\0\0WAVEfmt ".to_vec(); for v in [16u32, 1 | 1 << 16, 24000, 48000, 2 | 16 << 16] { b.extend(v.to_le_bytes()) } b.extend(b"data"); b.extend((-1i32).to_le_bytes());
        for i in 0..24000 { b.extend((((i as f32 * hz * std::f32::consts::TAU / 24000.0).sin() * 16000.0) as i16).to_le_bytes()) } b };
    // Kekuatan satu nada pada rekaman 48 kHz.
    let at = |x: &[f32], hz: f32| { let (mut s, mut c) = (0f32, 0f32); for (i, v) in x[4800..43200].iter().enumerate() { let a = i as f32 * hz * std::f32::consts::TAU / RATE as f32; s += v * a.sin(); c += v * a.cos() } s.hypot(c) / 19200.0 };
    let x = audio::read_wav(&wav(7000.0)).unwrap();
    assert!((at(&x, 7000.0) - 0.488).abs() < 0.01, "{}", at(&x, 7000.0)); assert!(at(&x, 17000.0) < 0.002, "{}", at(&x, 17000.0));
}

#[test]
fn musik_dan_campuran_tidak_pecah() {
    for m in MusicMood::ALL {
        let x = audio::music(*m, RATE * 5, 1, false);
        let top = x.iter().fold(0f32, |a, v| a.max(v.abs())); assert!((0.1..1.2).contains(&top), "{m:?} {top}");
        assert!(audio::mix(&vec![0.0; x.len()], &x, &[]).iter().all(|v| v.abs() <= 1.0));
    }
}

#[test]
fn rekaman_dipotong_di_jeda_antarbaris() {
    let tone = |s: f64| (0..(s * RATE as f64) as usize).map(|i| (i as f32 * 0.05).sin() * 0.5).collect::<Vec<f32>>();
    let hush = |s: f64| vec![0f32; (s * RATE as f64) as usize];
    // Baris kedua punya jeda koma 0,25 detik yang tidak boleh dianggap batas.
    let x = [hush(0.3), tone(2.0), hush(0.7), tone(1.0), hush(0.25), tone(1.0), hush(0.6), tone(1.5), hush(0.4)].concat();
    let s = |v: &[&str]| v.iter().map(|x| x.to_string()).collect::<Vec<_>>();
    let out = audio::split(&x, &s(&["dua puluh huruf kira2", "dua puluh huruf kira2", "lima belas hurf"]));
    for (want, got) in [2.0, 2.25, 1.5].iter().zip(&out) { assert!((want - got.len() as f64 / RATE as f64).abs() < 0.12, "{want} {}", got.len()) }
    assert_eq!(audio::split(&tone(3.0), &s(&["a", "b", "c"])).len(), 3);
    assert_eq!(audio::split(&hush(1.0), &s(&["a", "b"])).len(), 2);
}

#[test]
fn waktu_kata_menutup_seluruh_durasi() {
    let w = transcript::time_words("Halo dunia, ini uji", 2.0);
    assert_eq!(w.len(), 4); assert_eq!(w[0].start, 0.0); assert!((w[3].end - 2.0).abs() < 0.001);
}

#[test]
fn teks_klip_relatif_terhadap_potongan() {
    let w = |t: &str, a: f64, b: f64| SpokenWord { text: t.into(), start: a, end: b };
    let c = transcript::captions(&[w("a", 9.0, 9.4), w("b", 10.0, 10.4), w("c", 10.5, 11.0), w("d", 20.0, 20.5)], 9.9, 12.0);
    assert_eq!(c.iter().map(|x| x.word.as_str()).collect::<Vec<_>>(), ["b", "c"]);
    assert!((c[0].start - 0.1).abs() < 0.001 && (c[0].end - 0.6).abs() < 0.001);
    let lines = transcript::lines(&(0..3000).map(|i| w("k", i as f64, i as f64 + 0.9)).collect::<Vec<_>>());
    assert_eq!(transcript::windows(&lines).into_iter().flatten().collect::<Vec<_>>(), (0..lines.len()).collect::<Vec<_>>(), "semua baris terbaca sekali");
}

fn bricks() -> Vec<Part> {
    let part = |form, color: &str| Part { form, color: color.into(), x: 0, y: 50, z: 0, w: 40, h: 100, d: 40, tilt: 10, turn: 0, glow: true, clear: false, material: String::new(), motion: Motion::DIAM, go_x: 0, go_y: 0, go_z: 0 };
    vec![part(Form::BOLA, "#FF0000"), part(Form::CINCIN, "00ff00"), part(Form::TABUNG, "bukan warna"), part(Form::KERUCUT, "0000FF")]
}

fn wooden() -> Vec<Part> { bricks().into_iter().map(|p| Part { material: if p.form == Form::KERUCUT { "zzz" } else { "Wood" }.into(), glow: false, motion: if p.form == Form::BOLA { Motion::PUTAR } else { Motion::DIAM }, ..p }).collect() }

#[test]
fn material_menempel_dan_yang_tidak_ada_kembali_polos() {
    let asked = std::cell::RefCell::new(vec![]); let b = mesh::assembled(&wooden(), &|n| { asked.borrow_mut().push(n.to_string()); (n == "wood").then(|| b"\x89PNGx".to_vec()) }).unwrap();
    assert_eq!(*asked.borrow(), ["wood", "zzz"], "tiap material diminta sekali");
    let n = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize; let j: serde_json::Value = serde_json::from_slice(&b[20..20 + n]).unwrap();
    let all: Vec<bool> = j["meshes"].as_array().unwrap().iter().flat_map(|m| m["primitives"].as_array().unwrap().clone()).map(|p| { let uv = !p["attributes"]["TEXCOORD_0"].is_null(); assert_eq!(uv, !j["materials"][p["material"].as_u64().unwrap() as usize]["pbrMetallicRoughness"]["baseColorTexture"].is_null()); uv }).collect();
    assert_eq!(all.iter().filter(|x| **x).count(), 2); assert!(all.contains(&false));
    let v = &j["bufferViews"][j["images"][0]["bufferView"].as_u64().unwrap() as usize]; let at = 28 + n + v["byteOffset"].as_u64().unwrap() as usize; assert_eq!(&b[at..at + 5], b"\x89PNGx");
}

#[test]
fn halaman_web_dibaca_isinya_saja() {
    let (t, x) = studio::film::readable_page("<html><head><title>Cadangan</title><meta property=\"og:title\" content=\"Kenapa &quot;laut&quot; asin?\"><meta name=\"description\" content=\"Garam dari batu\"></head><body><nav><p>Menu</p></nav><script>var p='<p>bukan isi artikel yang panjang sekali sampai empat puluh huruf</p'</script><p class=\"a\">Air hujan melarutkan <b>garam</b> dari batuan lalu membawanya ke laut.</p></body></html>");
    assert_eq!(t, "Kenapa \"laut\" asin?"); assert!(x.starts_with("Garam dari batu")); assert!(x.contains("melarutkan garam dari")); assert!(!x.contains("Menu"));
    assert!(mesh::assembled(&bricks()[..1], &|_| None).is_none());
}

#[test]
fn semua_model_bawaan_berupa_glb_sah() {
    let all = Prop::ALL.iter().map(|p| mesh::prop(*p)).chain(Effect::ALL.iter().map(|e| mesh::bit(*e, ""))).chain(mesh::assembled(&bricks(), &|_| None)).chain(mesh::assembled(&wooden(), &|n| (n == "wood").then(|| b"\x89PNGx".to_vec()))).chain(Power::ALL.iter().map(|p| mesh::ray(p.name(), 0x66CCFF))).chain([mesh::ray("JET", 1)]).chain([mesh::textured(true)]).chain((0..=12).map(|n| studio::office::Office::new(10, 1).part(n, 0xEC4647))).chain([studio::ship::fitting(true, 1), studio::ship::fitting(false, 1)]);
    for b in all {
        let at = |i: usize| u32::from_le_bytes(b[i..i + 4].try_into().unwrap()) as usize;
        assert_eq!(at(0), 0x46546C67); assert_eq!(at(8), b.len());
        let j: serde_json::Value = serde_json::from_slice(&b[20..20 + at(12)]).unwrap();
        for a in j["accessors"].as_array().unwrap() { if let Some(m) = a["min"].as_array() { assert!(m.iter().all(|v| v.is_number()), "batas mesh harus angka") } }
    }
}

#[test]
fn rss_pkce_dan_json_terbungkus() {
    assert_eq!(utc(stamp("2026-12-29T10:11:12Z")), "2026-12-29T10:11:12Z"); assert_eq!(utc(stamp("Tue, 29 Dec 2026 17:20:00 -0800")), "2026-12-30T01:20:00Z"); assert_eq!((stamp("1970-01-01T00:00:00Z"), utc(stamp("2028-02-29T23:59:59Z")).as_str(), stamp("kemarin")), (0, "2028-02-29T23:59:59Z", 0));
    let rss = "<rss><channel><title>x</title><item><title>Timnas &amp; Piala</title><ht:approx_traffic>2000+</ht:approx_traffic><pubDate>Tue, 29 Dec 2026 17:20:00 -0800</pubDate><ht:news_item><ht:news_item_title>Timnas &quot;menang&quot;</ht:news_item_title></ht:news_item></item><item><title>Gerhana</title></item></channel></rss>";
    let t = social::parse_trends(rss); assert_eq!((t[0].title.as_str(), t[0].views, t[0].news.as_str(), t[1].title.as_str(), t.len()), ("Timnas & Piala", 2000, "Timnas \"menang\"", "Gerhana", 2)); assert!(t[0].at > 0);
    assert_eq!(social::hex_sha256("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    assert_eq!(brain::object_in("Ini: {\"a\":{}} ya").unwrap(), "{\"a\":{}}"); assert!(brain::object_in("maaf").is_err());
    assert_eq!(studio::net::decode("a%20b+c%2"), "a b c%2");
}

#[test]
fn arsip_dibuka_lengkap_dengan_tautan_dan_izin() {
    use std::os::unix::fs::PermissionsExt;
    let d = Dir::new(); let src = d.file("src"); std::fs::create_dir_all(src.join("bin")).unwrap(); let long = "n".repeat(120);
    std::fs::write(src.join("bin/alat"), "halo").unwrap(); std::fs::set_permissions(src.join("bin/alat"), std::fs::Permissions::from_mode(0o755)).unwrap();
    std::fs::write(src.join(&long), "panjang").unwrap();
    std::os::unix::fs::symlink("bin/alat", src.join("tautan")).unwrap(); std::fs::hard_link(src.join("bin/alat"), src.join("kembar")).unwrap();
    for format in ["gnu", "pax"] {
        let (gz, out) = (d.file("a.tgz"), d.file(format));
        assert!(std::process::Command::new("tar").args([&format!("--format={format}"), "-czf"]).arg(&gz).arg("-C").arg(&src).arg(".").status().unwrap().success());
        archive::untar(std::fs::File::open(&gz).unwrap(), &out, |p| Some(p.into())).unwrap();
        let read = |n: &str| std::fs::read_to_string(out.join(n)).unwrap();
        assert_eq!((read("tautan"), read("kembar"), read(&long)), ("halo".into(), "halo".into(), "panjang".into()));
        assert!(std::fs::metadata(out.join("bin/alat")).unwrap().permissions().mode() & 0o100 != 0);
        assert!(archive::untar(std::fs::File::open(&gz).unwrap(), &d.file("z"), |_| Some("../jahat".into())).is_err());
    }
}

#[test]
fn keluaran_program_ai_tambahan_dibaca() {
    use studio::mates::{free_list, spoken, trouble, verdict};
    assert_eq!(free_list("opencode/glm-5.3-flash-free\nopencode/gpt-6\nopencode/nemotron-3.5-lightning-free\nopencode/deepseek-v4.1-flash-free\nopencode/qwen4-free\nacak"), ["opencode/deepseek-v4.1-flash-free", "opencode/qwen4-free", "opencode/glm-5.3-flash-free"]);
    assert_eq!(spoken("{\"type\":\"step_start\"}\n{\"type\":\"text\",\"part\":{\"text\":\"{\\\"a\\\":\"}}\n{\"type\":\"text\",\"part\":{\"text\":\"1}\"}}\n{\"type\":\"step_finish\",\"part\":{\"reason\":\"stop\"}}").unwrap(), "{\"a\":1}");
    assert_eq!(spoken("{\"type\":\"error\",\"error\":{\"name\":\"UnknownError\",\"data\":{\"message\":\"rusak\"}}}").unwrap_err(), "rusak"); assert!(spoken("").is_err());
    assert_eq!(trouble("timestamp=x level=ERROR run=a message=\"stream error\" agent=staf error.error=\"AI_APICallError: Free usage limit reached.\"").unwrap(), "Free usage limit reached."); assert!(trouble("level=ERROR message=\"lain\"").is_none());
    assert_eq!(verdict("{\"status\":\"ERROR\",\"error\":\"x\"}").unwrap()["error"], "x"); assert!(verdict("Fetching").is_none());
}

#[test]
fn nama_benda_dicocokkan_per_kata() {
    use studio::shelf::{fits, sure};
    assert!(sure("Kidney", "kidneys")); assert!(sure("honey jar", "Honey Jar 3D")); assert!(!sure("sun", "Staring at the Sun Glasses")); assert!(fits("ant", "Plant").is_none()); assert!(fits("coffee cup", "Cup").is_some());
    assert!(fits("rocket", "Rocket") > fits("rocket", "Rocket Launcher Base"));
}

#[test]
fn pembuat_model_disebut_di_caption_dan_tidak_terpotong() {
    use studio::model::{Job, Script};
    let j = Job { script: Some(Script { title: "t".into(), caption: "panjang ".repeat(400), hashtags: vec!["fakta".into()], lines: vec![], shows: vec![], objects: vec![] }), credits: [(0, "Ginjal by A".to_string()), (1, "Ginjal by A".into()), (2, "Otak by B".into())].into(), ..Default::default() };
    let c = studio::social::full_caption(&j.post().unwrap(), 300); assert!(c.chars().count() <= 300); assert!(c.ends_with("Model 3D: Ginjal by A; Otak by B\n\n#fakta"), "{c}");
}

#[test]
fn batas_posisi_yang_dipadatkan_dikembalikan_ke_ukuran_asli() {
    let glb = |j: &str| { let mut j = j.as_bytes().to_vec(); while j.len() % 4 != 0 { j.push(b' ') } let mut b = b"glTF\x02\0\0\0".to_vec(); b.extend((20 + j.len() as u32 + 4).to_le_bytes()); b.extend((j.len() as u32).to_le_bytes()); b.extend(b"JSON"); b.extend(j); b.extend(b"SISA"); b };
    let read = |b: &[u8]| { let n = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize; assert_eq!(b.len(), u32::from_le_bytes(b[8..12].try_into().unwrap()) as usize); assert_eq!(&b[20 + n..], b"SISA"); serde_json::from_slice::<serde_json::Value>(&b[20..20 + n]).unwrap() };
    let out = studio::mesh::true_bounds(&glb(r#"{"accessors":[{"componentType":5122,"normalized":true,"min":[-32768],"max":[32767]},{"componentType":5122,"normalized":true},{"componentType":5126,"min":[-9],"max":[9]}]}"#)).unwrap(); let j = read(&out);
    assert_eq!((j["accessors"][0]["min"][0].as_f64(), j["accessors"][0]["max"][0].as_f64(), j["accessors"][2]["max"][0].as_f64()), (Some(-1.0), Some(1.0), Some(9.0)));
    assert!(j["accessors"][1].get("max").is_none(), "null membuat berkasnya ditolak");
    assert!(studio::mesh::true_bounds(&glb(r#"{"accessors":[{"componentType":5126,"max":[9]}]}"#)).is_none()); assert!(studio::mesh::true_bounds(b"pendek").is_none());
}

/// Kubus Z ke atas dalam sentimeter, bahannya ditulis dengan warna polos.
const USDA: &str = "#usda 1.0\n(\n    defaultPrim = \"A\"\n    metersPerUnit = 0.01\n    upAxis = \"Z\"\n)\ndef Xform \"A\"\n{\n    def Mesh \"M\" (\n        prepend apiSchemas = [\"MaterialBindingAPI\"]\n    )\n    {\n        int[] faceVertexCounts = [4]\n        int[] faceVertexIndices = [0, 1, 2, 3]\n        point3f[] points = [(0, 0, 0), (100, 0, 0), (100, 0, 200), (0, 0, 200)]\n        uniform token subdivisionScheme = \"none\"\n        rel material:binding = </A/Cat>\n    }\n    def Material \"Cat\"\n    {\n        token outputs:surface.connect = </A/Cat/S.outputs:surface>\n        def Shader \"S\"\n        {\n            uniform token info:id = \"UsdPreviewSurface\"\n            color3f inputs:diffuseColor = (1, 0, 0)\n            token outputs:surface\n        }\n    }\n}\n";

#[test]
fn usdz_menjadi_glb() {
    use std::io::Write;
    let d = Dir::new(); let f = d.file("a.usdz"); let mut z = zip::ZipWriter::new(std::fs::File::create(&f).unwrap()); z.start_file("a.usda", zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored)).unwrap(); z.write_all(USDA.as_bytes()).unwrap(); z.finish().unwrap();
    let b = studio::usdz::glb(&f).unwrap(); let n = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize; let j: serde_json::Value = serde_json::from_slice(&b[20..20 + n]).unwrap();
    assert_eq!(j["materials"][0]["pbrMetallicRoughness"]["baseColorFactor"][1], 0.0); assert_eq!(j["materials"][0]["pbrMetallicRoughness"]["baseColorFactor"][0], 1.0); assert!(mesh::sound(&b));
    std::fs::write(&f, b"PK\x03\x04 rusak").unwrap(); assert!(studio::usdz::glb(&f).is_err());
}

#[test]
fn yang_bisa_terbang_terbang_di_jalan_jauh() {
    let mut o = studio::office::Office::new(12, 5); o.wings(0, true); o.talk(0, 11, &[2.0, 1.0], true);
    let (mut high, mut other) = (0f32, 0f32);
    for _ in 0..600 { o.step(0.05, &[false; 12]); let v = o.frame(); assert_eq!(v.len(), 12 * 9); high = high.max(v[8]); other = other.max(v[17]); }
    assert!(high > 0.95 && other == 0.0, "{high} {other}");
}

#[test]
fn robot_tidak_membawa_sisa_gerak_sebelumnya() {
    let glb = std::fs::read(concat!(env!("CARGO_MANIFEST_DIR"), "/../app/src/main/assets/robot.glb")).expect("robot.glb diunduh oleh Gradle; bangun aplikasinya sekali dulu"); let out = studio::rig::steady(&glb).unwrap();
    let j = |b: &[u8]| { let n = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize; serde_json::from_slice::<serde_json::Value>(&b[20..20 + n]).unwrap() };
    let moved = |a: &serde_json::Value| a["channels"].as_array().unwrap().iter().filter(|c| c["target"]["path"] != "weights").map(|c| (c["target"]["node"].as_u64().unwrap(), c["target"]["path"].as_str().unwrap().to_string())).collect::<std::collections::BTreeSet<_>>();
    let all: Vec<_> = j(&out)["animations"].as_array().unwrap().iter().map(moved).collect();
    assert!(all.len() == 18 && all.windows(2).all(|w| w[0] == w[1]), "tiap gerak menulis simpul yang sama");
    assert!(j(&glb)["animations"].as_array().unwrap().iter().map(moved).any(|m| m != all[0]), "berkas aslinya memang tidak seragam");
}

#[test]
fn sheet_dibaca_apa_adanya() {
    use studio::sheet::{address, rows, shop};
    let base = "https://docs.google.com"; let id = "1AbCdEfGhIjKlMnOp";
    assert_eq!(address(base, &format!("https://docs.google.com/spreadsheets/d/{id}/edit?usp=sharing#gid=42")).unwrap(), format!("{base}/spreadsheets/d/{id}/export?format=csv&gid=42"));
    assert!(address(base, "https://docs.google.com/spreadsheets/d/e/2PACX-abcdefghijk/pubhtml").unwrap().contains("/d/e/2PACX-abcdefghijk/pub?output=csv"));
    for bad in ["https://jahat.id/spreadsheets/d/1AbCdEfGhIjKlMnOp/edit", "https://docs.google.com.jahat.id/spreadsheets/d/1AbCdEfGhIjKlMnOp", "https://docs.google.com/document/d/1AbCdEfGhIjKlMnOp", ""] { assert!(address(base, bad).is_err(), "{bad}") }
    let r = rows("\u{feff}Nama Produk,Link Affiliate,Harga,Terjual\r\n\"Botol \"\"Dingin\"\", 1 L\",https://s.shopee.co.id/x,Rp50.000,\"1.200\"\r\nkosong,,,\r\n,https://s.shopee.co.id/x,,\r\n");
    assert_eq!(r.len(), 1, "baris tanpa tautan dan tautan kembar dilewati"); assert_eq!((r[0].name.as_str(), r[0].price.as_str(), r[0].sold), ("Botol \"Dingin\", 1 L", "Rp50.000", 1200));
    let r = rows("https://vt.tokopedia.com/a\nTas,https://s.shopee.co.id/b"); assert_eq!((r.len(), r[1].name.as_str(), r[0].sold), (2, "Tas", -1), "tanpa judul kolom pun terbaca");
    assert!(shop("https://s.shopee.co.id/x").is_some() && shop("https://shopee.co.id.jahat.id/x").is_none());
}

#[test]
fn tautan_akun_dan_jumlah_tayangan_terbaca() {
    use studio::rival::{amount, on_page, whose};
    for (link, media, name, page) in [("https://youtube.com/@Kok.bisa?si=1", Media::YOUTUBE, "Kok.bisa", "https://www.youtube.com/@Kok.bisa"), ("www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA/shorts", Media::YOUTUBE, "UCX6OQ3DkcsbYNE6H8uQQuVA", "https://www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA"),
        ("https://www.tiktok.com/@a_b?_t=x", Media::TIKTOK, "a_b", "https://www.tiktok.com/@a_b"), ("https://www.instagram.com/natgeo/?igsh=z", Media::INSTAGRAM, "natgeo", "https://www.instagram.com/natgeo/reels/"),
        ("https://m.facebook.com/profile.php?id=123&x=1", Media::FACEBOOK, "123", "https://www.facebook.com/profile.php?id=123&sk=reels_tab"), ("https://facebook.com/natgeo", Media::FACEBOOK, "natgeo", "https://www.facebook.com/natgeo/reels/")] {
        assert_eq!(whose(link).unwrap(), (media, name.to_string(), page.to_string()), "{link}");
    }
    for bad in ["https://youtube.com/shorts/abc", "https://youtu.be/abc", "https://www.tiktok.com/@a/video/1", "https://vt.tiktok.com/x", "https://www.instagram.com/reel/x", "https://www.facebook.com/share/1a/", "https://contoh.com/@a", "https://www.youtube.com/", "https://youtube.com.jahat.id/@a", ""] { assert!(whose(bad).is_err(), "{bad}") }
    for (t, n) in [("1.2M", 1_200_000), ("1,2 jt", 1_200_000), ("345 rb", 345_000), ("67K", 67_000), ("12.345", 12_345), ("2,3 miliar", 2_300_000_000), ("812", 812), ("baru", 0), ("", 0)] { assert_eq!(amount(t), n, "{t}") }
    assert!(on_page(Media::TIKTOK, &serde_json::json!({"bukan": "daftar"})).is_empty());
}

#[test]
fn keluaran_codex_dibaca_dan_kode_masuknya_ditemukan() {
    use studio::workshop::*; use studio::brain::Choice;
    let good = "bukan json\n{\"type\":\"error\",\"message\":\"Reconnecting... 2/5\"}\n{\"type\":\"item.completed\",\"item\":{\"type\":\"agent_message\",\"text\":\"awal\"}}\n{\"type\":\"item.completed\",\"item\":{\"type\":\"agent_message\",\"text\":\"halo\"}}\n{\"type\":\"turn.completed\",\"usage\":{\"input_tokens\":100,\"cached_input_tokens\":20,\"output_tokens\":7}}";
    let v = told(good).unwrap(); assert_eq!(v["result"], "halo"); assert_eq!(v["usage"]["input_tokens"], 100);
    let bad = "{\"type\":\"error\",\"message\":\"x\"}\n{\"type\":\"turn.failed\",\"error\":{\"message\":\"You’ve hit your usage limit. Try again later.\"}}";
    let why = told(bad).unwrap_err(); assert!(why.contains("usage limit") && studio::mates::spent(&why)); assert_eq!(told("").unwrap_err(), "");
    assert!(no_model("The 'gpt-6.3-astra' model is not supported when using Codex with a ChatGPT account.")); assert!(!no_model("usage limit"));
    let shown = plain("1. Buka \u{1b}[94mhttps://auth.openai.com/codex/device\u{1b}[0m\n2. Kode (one-time, 15 min)\n   \u{1b}[94mABCD-12EF3\u{1b}[0m\n");
    assert!(shown.contains("https://auth.openai.com/codex/device\n")); assert_eq!(one_time(&shown).as_deref(), Some("ABCD-12EF3")); assert_eq!(one_time("one-time code 15-20"), None);
    let e = |ai: &str| Choice { ai: ai.into(), wait: false }.engine().map(String::from);
    assert_eq!((e("ChatGPT"), e("ChatGPT:gpt-6-luna"), e("Claude:opus"), e(""), e("Gemini")), (Some("gpt".into()), Some("gpt-6-luna".into()), Some("opus".into()), None, None));
    assert!(Choice::known("ChatGPT") && Choice::known("ChatGPT:gpt-6-luna") && !Choice::known("ChatGPT:gpt-6; rm"));
}

#[test]
fn paket_codex_ditaruh_tanpa_folder_jenis_prosesor() {
    use studio::sandbox::packed;
    assert_eq!(packed("package/vendor/aarch64-unknown-linux-musl/bin/codex").as_deref(), Some("bin/codex"));
    assert_eq!(packed("package/claude").as_deref(), Some("claude")); assert_eq!(packed("package/vendor/aarch64-unknown-linux-musl/codex-resources/voice/x"), None);
}

#[test]
fn halaman_komik_terisi_panel_demi_panel() {
    use studio::{busana::Dress, comic::{dressed, page, Panel}}; let page = |all: &[Panel], k: usize, w: u32, h: u32| page(&dressed(all.to_vec(), &Dress::default()), k, w, h, &Dress::default()); let red = || Panel { image: image::RgbImage::from_pixel(90, 60, image::Rgb([220, 40, 40])), face: (0.5, 0.4), grey: false };
    let count = |p: &image::RgbImage| p.pixels().filter(|c| c.0[0] > 180 && c.0[1] < 90).count() * 100 / (320 * 180);
    for n in 2..=5 { let all: Vec<Panel> = (0..n).map(|_| red()).collect(); let filled: Vec<usize> = (1..=n).map(|k| count(&page(&all, k, 320, 180))).collect(); assert!(filled.windows(2).all(|w| w[0] < w[1]) && filled[n - 1] > 75, "{n} panel: {filled:?}") }
    let grey = page(&[Panel { grey: true, ..red() }, red()], 1, 320, 180); assert!(grey.pixels().all(|c| c.0.iter().max().unwrap() - c.0.iter().min().unwrap() < 30), "adegan berdarah tanpa warna");
}

#[test]
fn semua_gaya_opuscar_terpakai_di_cerita_film_dan_hurufnya_terbaca() {
    use studio::busana::{contrast, Dress, Touch}; let dir = std::env::temp_dir().join("tanpa-katalog"); let all = studio::looks::catalog(&dir).all; assert!(all.len() >= 99);
    let face = image::RgbImage::from_fn(120, 90, |x, y| if (x as i32 - 60).pow(2) + (y as i32 - 45).pow(2) < 900 { image::Rgb([224, 172, 140]) } else { image::Rgb([20 + x as u8, 60, 40 + y as u8]) });
    for l in &all { let d = Dress::of(&l.slug, &l.group, ""); assert_ne!(d, Dress::default(), "{} belum punya busana", l.slug); assert!(contrast(d.paper, d.ink) >= 6.0, "{}", l.slug); let a = d.paint(&face, false); assert_eq!(a.dimensions(), (120, 90)); assert!(a != face, "{}", l.slug) }
    let g = "- **Paper** `#F3F0E8`, **ink** `#121212`\n- Spot `#F03C1E`, key `#00FF00`\n| PAPER | `#000000` |"; let d = Dress::of("manga-panels", "Kartun", g); assert_eq!((d.paper, d.ink, d.accent, d.touch), ([0xF3, 0xF0, 0xE8], [0x12, 0x12, 0x12], [0xF0, 0x3C, 0x1E], Touch::Manga));
    let d = Dress::of("x", "Cahaya", "background #101018, text #181820, glow #40E0FF"); assert_eq!(d.paper, [16, 16, 24]); assert!(contrast(d.paper, d.ink) >= 6.0, "huruf gelap di latar gelap diganti"); assert_eq!(Dress::of("baru", "Kelompok baru", g), Dress::default());
}

#[test]
fn potongan_film_dan_teks_manga_mengikuti_narasi() {
    use studio::{film::{chunks, cuts}, movies, reel, transcript::WordTime};
    let c = cuts(&[10.0, 20.0, 30.0, 40.0], 9_000, 600.0, false); assert_eq!(c.len(), 3); assert_eq!(c.iter().map(|x| x["ms"].as_i64().unwrap()).sum::<i64>(), 9_000); assert_eq!(cuts(&[10.0, 20.0], 1_200, 600.0, true).len(), 1); assert!(cuts(&[], 5_000, 600.0, false).is_empty());
    let w: Vec<WordTime> = "Malam itu, ia pulang sendirian lewat jalan kecil yang gelap dan sepi sekali.".split(' ').enumerate().map(|(i, w)| WordTime { word: w.into(), start: i as f32 * 0.4, end: i as f32 * 0.4 + 0.3 }).collect();
    let t = chunks(&w); assert!(t.iter().all(|x| x.0.split(' ').count() <= 7)); assert_eq!(t.iter().map(|x| x.0.as_str()).collect::<Vec<_>>().join(" "), w.iter().map(|x| x.word.as_str()).collect::<Vec<_>>().join(" ")); assert!(t.windows(2).all(|a| a[0].2 <= a[1].1 + 0.01));
    assert!(movies::free("http://creativecommons.org/licenses/by-nc-sa/3.0/").is_none() && movies::free("https://creativecommons.org/licenses/by-nd/4.0/").is_none() && movies::free("").is_none()); assert_eq!(movies::free("http://creativecommons.org/licenses/by-sa/3.0/"), Some("CC BY-SA"));
    assert_eq!(movies::id_of("https://archive.org/details/his_girl_friday?x=1").as_deref(), Some("his_girl_friday")); assert_eq!(movies::id_of("https://contoh.id/film.mp4"), None);
    assert!(movies::points(7_200.0).len() <= 420 && movies::points(300.0).len() > 30);
    let code = "const w = 3;\n// TOKOH MULAI\nfunction tokohRaka(c, x, y) { c.fillRect(x, y, 3, 3) }\n// TOKOH SELESAI\nscene(0, a);"; let kin = reel::cast_in(code).unwrap(); assert!(kin.contains("tokohRaka") && !kin.contains("const w") && reel::cast_in(&kin).is_some()); assert!(reel::cast_in("scene(0, a)").is_none());
    assert_eq!((studio::company::saga::whole_id("abc-b12"), studio::company::saga::clock(3_725.0)), ("abc", "1:02:05".to_string()));
}

#[test]
fn suasana_lagu_dipilih_dari_keterangan_pembuatnya() {
    use studio::music::{credit, fit, lay, Song}; let song = |feel: &str| Song { feel: feel.into(), ..Default::default() };
    for (m, yes, no) in [(MusicMood::HOROR, "Dark, Eerie, Unnerving", "Bouncy, Bright, Humorous"), (MusicMood::EDUKASI, "Bright, Calming", "Dark, Eerie"), (MusicMood::SEJARAH, "Epic, Somber", "Grooving, Humorous"), (MusicMood::LUCU, "Bouncy, Humorous", "Somber, Dark"), (MusicMood::HARU, "Calming, Uplifting", "Aggressive, Intense")] {
        assert!(fit(m, &song(yes)) >= 3, "{m:?}"); assert!(fit(m, &song(no)) <= 0, "{m:?} {}", fit(m, &song(no)));
    }
    assert_eq!(fit(MusicMood::SANTAI, &song("")), 0); assert_eq!(credit([].iter()), None);
    let c = credit(["B".to_string(), "A".into(), "B".into()].iter()).unwrap(); assert!(c.starts_with("\"A\", \"B\" oleh Kevin MacLeod (incompetech.com)") && c.contains("creativecommons.org/licenses/by/4.0"), "{c}");
    // Lagu pelan yang diawali hening dan lebih pendek dari videonya: mulai langsung, cukup keras, dan sambungannya tidak meletup.
    let x: Vec<f32> = vec![0.0; 44_100].into_iter().chain((0..44_100 * 10).map(|i| (i as f32 * 0.03).sin() * 0.02)).collect(); let y = lay(x, 44_100, RATE * 25).unwrap(); assert_eq!(y.len(), RATE * 25);
    let loud = |a: &[f32]| (a.iter().map(|v| v * v).sum::<f32>() / a.len() as f32).sqrt(); for s in 0..25 { let l = loud(&y[s * RATE..(s + 1) * RATE]); assert!((0.04..0.16).contains(&l), "detik {s}: {l}") }
    assert!(y.windows(2).all(|w| (w[1] - w[0]).abs() < 0.03)); assert!(lay(vec![0.1; 100], 44_100, RATE).is_err());
}

fn said(all: &[&str]) -> Vec<studio::reel::Line> { all.iter().enumerate().map(|(i, t)| studio::reel::Line { text: t.to_string(), start: i as f32 * 8.0, seconds: 8.0, words: studio::transcript::time_words(t, 7.0) }).collect() }

#[test]
fn bunyi_mengikuti_yang_diceritakan() {
    use studio::foley::{drama, effects, plan, Kind, Sight, Sound};
    let lines = said(&["Hujan turun di desa itu sejak pagi.", "Ia mengetuk pintunya pelan lalu menunggu.", "Semuanya terasa tenang dan biasa saja.", "Tiba-tiba musuh menyerang, ia berteriak ketakutan!", "Ia kabur dikejar sampai ke sungai."]); let d = drama(&lines);
    assert_eq!(d.peaks.len(), 1); assert!((d.peaks[0] - 24.0).abs() < 0.5, "{:?}", d.peaks); assert!(d.heat[3].1 > d.heat[2].1 + 0.2, "{:?}", d.heat);
    let cut = Sight { at: 8.0, kind: Some(Kind::SLIDE), gain: 0.6, ..Default::default() }; let all = plan(&lines, &[cut], &[], &d, MusicMood::HOROR, true, false); let has = |k: &str| all.iter().any(|s| s.kind == k);
    for k in ["rain", "birds", "slide", "knock", "rise", "sting", "drone", "water"] { assert!(has(k), "{k} tidak ada: {:?}", all.iter().map(|s| &s.kind).collect::<Vec<_>>()) } assert!(all.iter().filter(|s| s.kind == "rain").all(|s| s.long > 5.0), "hujannya latar, bukan sesaat");
    // Tema lain memakai kejutan yang lain, dan channel anak tidak diberi bunyi menakutkan.
    let fun = plan(&lines, &[], &[], &d, MusicMood::LUCU, true, false); assert!(fun.iter().all(|s| s.kind != "sting" && s.kind != "drone") && fun.iter().any(|s| s.kind == "pop"));
    let kids = plan(&said(&["Hantu itu berbisik lalu menembak dengan pistol.", "Jantungnya berdebar ketakutan."]), &[], &[], &Default::default(), MusicMood::HOROR, true, true); assert!(kids.is_empty(), "{kids:?}");
    assert!(plan(&said(&["Semuanya berjalan seperti rencana."]), &[], &[], &Default::default(), MusicMood::SANTAI, false, false).is_empty());
    for k in Kind::ALL { for long in [0.0, 5.0] { let x = effects(&[Sound { at: 0.2, kind: k.name().to_lowercase(), gain: 1.0, long }], RATE * 6); let top = x.iter().fold(0f32, |a, v| a.max(v.abs())); let avg = x.iter().sum::<f32>() / x.len() as f32; assert!((0.02..1.0).contains(&top) && x.iter().all(|v| v.is_finite()) && avg.abs() < 0.02, "{k:?} puncak {top} rata {avg}"); assert!(x[..RATE / 6].iter().all(|v| *v == 0.0)); } }
}

#[test]
fn musik_naik_turun_mengikuti_cerita() {
    let lines = said(&["Pagi itu tenang dan damai.", "Ia tersenyum lalu tidur lagi.", "Semuanya terasa biasa dan hangat.", "Tiba-tiba ledakan! Musuh menyerang dan rumahnya runtuh!", "Ia kabur, terjebak, dan berteriak panik!"]);
    let d = studio::foley::drama(&lines); let mut x: Vec<f32> = (0..RATE * 40).map(|i| (i as f32 * 0.03).sin() * 0.1).collect(); d.shape(&mut x, 1.0);
    let loud = |from: f32, to: f32| { let a = &x[(from * RATE as f32) as usize..(to * RATE as f32) as usize]; (a.iter().map(|v| v * v).sum::<f32>() / a.len() as f32).sqrt() }; let p = d.peaks[0];
    assert!(loud(p + 0.3, p + 3.0) > loud(10.0, 20.0) * 1.6, "puncaknya harus terasa: {} {}", loud(p + 0.3, p + 3.0), loud(10.0, 20.0)); assert!(loud(p - 0.45, p - 0.05) < loud(10.0, 20.0) * 0.5, "hening sesaat sebelum kejutan");
}

#[test]
fn tiap_tema_punya_suara_sendiri_dan_hanya_horor_yang_berbisik() {
    use studio::tone::{cast, guess, Theme}; assert_eq!(*Theme::ALL.last().unwrap(), Theme::HOROR);
    for t in Theme::ALL { let c = cast(t.label()); assert_eq!(c.len(), 4); assert_eq!(Theme::of(&t.name().to_lowercase()), Some(*t)); assert_eq!(c.iter().any(|n| n.style.contains("berbisik")), *t == Theme::HOROR, "{t:?}"); let mut v: Vec<_> = c.iter().map(|n| &n.voice).collect(); v.sort(); v.dedup(); assert_eq!(v.len(), 4, "{t:?} memakai suara kembar");
        for m in MusicMood::ALL { assert!(t.dark() || t.mood(*m) != MusicMood::HOROR, "{t:?}") } }
    assert!(cast("").iter().all(|n| !n.style.contains("tegang") && !n.style.contains("berbisik"))); assert_eq!(Theme::of("apa saja"), None);
    for (t, m) in [("Rumah angker penuh hantu dan arwah", MusicMood::HOROR), ("Raja Majapahit memimpin perang", MusicMood::SEJARAH), ("Kenapa otak butuh tidur menurut ilmuwan", MusicMood::EDUKASI), ("Kucing lucu dan kocak", MusicMood::LUCU), ("Halo semua", MusicMood::SANTAI)] { assert_eq!(guess(t, false), m, "{t}") } assert_eq!(guess("Hantu seram", true), MusicMood::CERIA);
    // Suara bawaan lama yang tersimpan di ponsel dianggap belum dipilih; yang diubah pemilik tetap.
    let old = |name: &str| serde_json::from_value::<LongPlan>(serde_json::json!({"theme": "Komedi", "narrators": [{"name": "Pencerita", "voice": "Charon", "style": "tenang dan hangat, seperti pendongeng yang dekat dengan pendengarnya"}, {"name": name, "voice": "Enceladus", "style": "pelan, berbisik, dan menegangkan"},
        {"name": "Tokoh pertama", "voice": "Kore", "style": "sebagai tokoh cerita, percakapan alami penuh perasaan"}, {"name": "Tokoh kedua", "voice": "Puck", "style": "sebagai tokoh cerita lain, percakapan alami dan bersemangat"}]})).unwrap().narrators.len(); assert_eq!((old("Suara tegang"), old("Suaraku")), (0, 4));
}

/// Suara tiruan yang kaya nada seperti suara orang, [hz] nada dasarnya.
fn hum(hz: f32, seconds: f32) -> Vec<f32> { (0..(seconds * RATE as f32) as usize).map(|i| { let p = i as f32 / RATE as f32 * hz * std::f32::consts::TAU; (1..8).map(|k| (p * k as f32).sin() / k as f32).sum::<f32>() * 0.2 }).collect() }

#[test]
fn suara_yang_tertukar_ketahuan_dari_nadanya() {
    use studio::{audio::pitch, voices::{fits, of, shift, ALL}};
    for hz in [85.0, 110.0, 165.0, 220.0, 300.0] { let p = pitch(&hum(hz, 2.0)).unwrap(); assert!((p / hz - 1.0).abs() < 0.03, "{hz} terbaca {p}") } assert_eq!(pitch(&vec![0.0; RATE]), None);
    for v in ALL { assert!(fits(v.name, &[hum(v.pitch, 3.0), hum(v.pitch * 1.2, 3.0), hum(v.pitch * 0.85, 3.0)]), "{} ditolak padahal nadanya sendiri", v.name) }
    assert!(!fits("Puck", &[hum(230.0, 3.0)]), "pria bersuara wanita"); assert!(!fits("Kore", &[hum(105.0, 3.0)]), "wanita bersuara pria"); assert!(!fits("Kore", &[hum(250.0, 9.0), hum(95.0, 3.0)]), "berubah di tengah jalan"); assert!(fits("Tidak ada", &[hum(50.0, 1.0)]));
    assert!(shift("Puck", Some(210.0)) < 0.6 && shift("Kore", Some(120.0)) > 1.7); assert_eq!(shift("Puck", None), 1.0); assert_eq!(of("x").map(|v| v.pitch), None);
}

#[test]
fn berapa_pun_tokohnya_suaranya_sendiri_dan_sesuai_jenis_kelaminnya() {
    use studio::voices::{assign, find, guess, merge, sex_of}; use Sex::{OTOMATIS as O, PRIA as P, WANITA as W};
    let h = |name: &str, look: &str, sex: Sex| Hero { name: name.into(), look: look.into(), sex, ..Default::default() };
    for (n, l, s) in [("Raka", "pemuda berkumis", P), ("Kirana", "jaket biru", W), ("Pak Tono", "topi", P), ("Bu Sari", "", W), ("Alex", "perempuan 20 tahun, mirip ayahnya", W), ("Zed", "robot perak", O)] { assert_eq!(guess(n, l), s, "{n}") }
    for theme in studio::tone::Theme::ALL.iter().map(|t| t.label()).chain([""]) {
        let cast = studio::tone::cast(theme); let mut all: Vec<Hero> = (0..22).map(|i| h(&format!("Tokoh {i}"), ["remaja 15 tahun", "", "kakek tua"][i % 3], if i % 2 == 0 { P } else { W })).collect(); assign(&mut all, &cast);
        let mut v: Vec<_> = all.iter().map(|x| x.voice.clone()).collect(); assert!(all.iter().all(|x| sex_of(&x.voice) == x.sex), "{theme}"); assert!(!v.contains(&cast[0].voice) && !v.contains(&cast[1].voice), "{theme}: tokoh meminjam suara pencerita"); v.sort(); v.dedup(); assert_eq!(v.len(), 22, "{theme}: ada suara kembar");
        assert_eq!(sex_of(&cast[0].voice), sex_of(&cast[1].voice), "{theme}: penceritanya berganti jenis kelamin"); assert_eq!((sex_of(&cast[2].voice), sex_of(&cast[3].voice)), (W, P), "{theme}");
        // Tokoh yang datang belakangan tidak menggeser suara yang sudah dibagikan.
        let was = all.clone(); all.push(h("Zed", "robot perak", O)); assign(&mut all, &cast); assert_eq!(all[..22], was[..]); assert!(!all[22].voice.is_empty() && all[22].sex != O);
    }
    // Lebih banyak tokoh daripada suara: tetap dibagi dan tidak pernah salah jenis kelamin.
    let mut many: Vec<Hero> = (0..40).map(|i| h(&format!("T{i}"), "", P)).collect(); assign(&mut many, &[]); assert!(many.iter().all(|x| sex_of(&x.voice) == P));
    // Pilihan pemilik menang atas jawaban AI; suara yang bertentangan dengan jenis kelaminnya dilepas.
    let own = [Hero { voice: "Kore".into(), ..h("Raka", "", O) }, Hero { voice: "Puck".into(), ..h("Dewi", "gaun merah", W) }, h("Togar", "", P)];
    let mut x = merge(&own, vec![h("raka", "jaket", P), h("Dewi", "lain", P), h("Naga", "hijau", W)]); assign(&mut x, &studio::tone::cast("Drama"));
    assert_eq!(x.iter().map(|p| p.name.as_str()).collect::<Vec<_>>(), ["Raka", "Dewi", "Naga", "Togar"]); assert_eq!((x[0].sex, x[0].voice.as_str(), x[0].look.as_str()), (W, "Kore", "jaket")); assert_eq!((x[1].sex, sex_of(&x[1].voice), x[1].look.as_str()), (W, W, "gaun merah"));
    assert_eq!((find(&x, "naga"), find(&x, "Si Naga"), find(&x, "Nagasari")), (Some(2), Some(2), None)); assert_eq!(find(&[h("Bu Sari", "", W), h("Mbak Sari", "", W)], "Sari"), None, "bisa dua orang");
}

#[test]
fn pembicara_selalu_menemukan_suaranya_sendiri() {
    let mut t = Tale { theme: "Drama".into(), people: vec![Hero { name: "Raka".into(), sex: Sex::PRIA, ..Default::default() }, Hero { name: "Dewi".into(), sex: Sex::WANITA, ..Default::default() }], ..Default::default() }; t.settle();
    for (said, want) in [("Pencerita", (1, "")), ("narator", (1, "")), ("", (1, "")), ("Suara hati", (2, "")), ("7", (1, "")), ("raka", (1, "Raka")), ("Nenek Ijah", (1, "Nenek Ijah"))] { assert_eq!(t.speaker(said), (want.0, want.1.to_string()), "{said}") }
    assert_eq!(t.people.len(), 3, "nenek itu menjadi tokoh baru"); assert_eq!(t.people[2].sex, Sex::WANITA); let line = |who: i64, name: &str| Speech { who, name: name.into(), ..Default::default() };
    let all: Vec<String> = [line(1, ""), line(2, ""), line(1, "Raka"), line(1, "Dewi"), line(1, "Nenek Ijah")].iter().map(|l| t.voice(l).voice).collect(); let mut one = all.clone(); one.sort(); one.dedup(); assert_eq!(one.len(), 5, "{all:?}");
    // Cerita lama tanpa nama tokoh tetap dibacakan seperti dulu.
    assert_eq!((t.voice(&line(3, "")).name.as_str(), t.voice(&line(9, "")).name.as_str(), t.voice(&line(1, "Hilang")).name.as_str()), ("Tokoh perempuan", "Pencerita", "Pencerita"));
    let old: Tale = serde_json::from_value(serde_json::json!({"people": [{"name": "Raka", "look": "jaket"}], "chapters": [{"lines": [{"who": 4, "text": "x"}]}]})).unwrap(); assert_eq!(old.voice(&old.chapters[0].lines[0]).name, "Tokoh laki-laki");
    t.mode = TaleMode::FILM; assert_eq!(t.speaker("Raka"), (1, String::new()));
}

#[test]
fn daftar_suara_di_layar_sama_dengan_di_mesin() {
    let kt = include_str!("../../app/src/main/java/id/studio3d/app/ui/VoiceSettings.kt"); let list = kt.split("internal val VOICES").nth(1).unwrap(); let (men, women) = list.split_once("\"Wanita\"").unwrap();
    for v in studio::voices::ALL { let key = format!("\"{}\" to", v.name); assert_eq!((men.contains(&key), women.contains(&key)), (v.sex == Sex::PRIA, v.sex == Sex::WANITA), "{}", v.name) } assert_eq!(list.matches("\" to \"").count(), 30);
}

#[test]
fn keterangan_video_menyebut_pembuat_lagunya() {
    let script = Script { title: "A".into(), caption: "Isi.".into(), hashtags: vec![], lines: vec![], shows: vec![], objects: vec![] };
    let j = Job { script: Some(script.clone()), songs: [(1, "Volatile Reaction".to_string()), (2, "Aftermath".into())].into(), ..Default::default() }; let c = j.post().unwrap().caption; assert!(c.contains("Musik: \"Aftermath\", \"Volatile Reaction\" oleh Kevin MacLeod"), "{c}");
    assert_eq!(Job { script: Some(script), ..Default::default() }.post().unwrap().caption, "Isi.", "musik buatan ponsel tidak butuh keterangan");
}

#[test]
fn ujung_kata_yang_pelan_tidak_terpangkas() {
    // Bunyi yang meluruh pelan sampai hening, seperti "...tersenyum".
    let word = |s: f32, fade: f32| { let x = hum(150.0, s + fade); let n = x.len() as f32; let f = fade * RATE as f32; x.into_iter().enumerate().map(|(i, v)| { let left = n - i as f32; v * if left < f { (left / f).powi(3) } else { 1.0 } }).collect::<Vec<f32>>() }; let hush = |s: f32| vec![0f32; (s * RATE as f32) as usize];
    let s = |v: &[&str]| v.iter().map(|x| x.to_string()).collect::<Vec<_>>(); let loud = |x: &[f32]| x.iter().map(|v| (*v as f64).powi(2)).sum::<f64>();
    let x = [hush(0.2), word(1.5, 0.5), hush(0.6), word(1.5, 0.5), hush(0.3)].concat(); let out = audio::split(&x, &s(&["dua puluh huruf kira2", "dua puluh huruf kira2"]));
    for c in &out { assert!(c.len() as f32 / RATE as f32 > 1.9, "ekornya {} detik", c.len() as f32 / RATE as f32) } assert!(out.iter().map(|c| loud(c)).sum::<f64>() > loud(&x) * 0.9999);
    // Tanpa jeda sama sekali pun tidak ada suara yang hilang; paling jauh batasnya bergeser.
    let run = [hush(0.1), hum(150.0, 4.0), hush(0.1)].concat(); let out = audio::split(&run, &s(&["a b c", "d e f", "g h i"])); assert!(out.iter().map(|c| loud(c)).sum::<f64>() > loud(&run) * 0.999); assert!(out.iter().all(|c| c.len() > RATE / 2));
    assert!(audio::abrupt(&hum(150.0, 1.0))); assert!(!audio::abrupt(&x)); assert!(!audio::abrupt(&hush(1.0)));
}

#[test]
fn umur_dan_tempo_membentuk_suara_tanpa_memotongnya() {
    use audio::{pitch, reshape}; let secs = |x: &[f32]| x.len() as f32 / RATE as f32;
    for (hz, tone, tempo) in [(177.0, 1.28, 1.02), (120.0, 1.1, 1.03), (140.0, 0.92, 0.9), (110.0, 1.0, 1.2), (93.0, 0.97, 0.8), (230.0, 1.0, 0.85)] {
        let x = hum(hz, 3.0); let y = reshape(&x, tone, tempo); let p = pitch(&y).unwrap();
        assert!((p / (hz * tone) - 1.0).abs() < 0.03, "{hz} x {tone}: terbaca {p}"); assert!((secs(&y) - 3.0 / tempo).abs() < 0.02, "{} detik", secs(&y));
        // Kerasnya merata: sambungan yang meleset akan saling menghapus.
        let part: Vec<f32> = y.chunks_exact(RATE / 20).map(|c| (c.iter().map(|v| v * v).sum::<f32>() / c.len() as f32).sqrt()).collect(); let (low, top) = part[1..part.len() - 1].iter().fold((9f32, 0f32), |a, v| (a.0.min(*v), a.1.max(*v))); assert!(low > top * 0.75, "{hz} x {tone} / {tempo}: {low} sampai {top}");
    }
    let x = hum(150.0, 1.0); assert_eq!(reshape(&x, 1.0, 1.0), x); assert!(reshape(&[], 1.2, 1.0).is_empty()); assert_eq!(reshape(&vec![0.0; RATE], 1.2, 0.9).iter().filter(|v| **v != 0.0).count(), 0);
}

#[test]
fn suara_tokoh_mengikuti_umurnya() {
    use studio::voices::{age, merge, sex_of, shape, suits}; let h = |name: &str, look: &str, sex: Sex, age: Age| Hero { name: name.into(), look: look.into(), sex, age, ..Default::default() };
    for (look, want) in [("anak laki-laki, kaus merah", Age::ANAK), ("umur 9 tahun", Age::ANAK), ("gadis kecil berkepang", Age::ANAK), ("siswi SMA", Age::REMAJA), ("17 tahun", Age::REMAJA), ("nelayan 40 tahun", Age::DEWASA), ("anak buah kapal, 35 tahun", Age::DEWASA), ("kakek beruban", Age::TUA), ("", Age::DEWASA)] { assert_eq!(age(&h("X", look, Sex::PRIA, Age::OTOMATIS)), want, "{look}") }
    let mut t = Tale { people: vec![h("Budi", "", Sex::PRIA, Age::ANAK), h("Lala", "", Sex::WANITA, Age::ANAK), h("Raka", "", Sex::PRIA, Age::REMAJA), h("Pak Tono", "", Sex::PRIA, Age::DEWASA), h("Mbah Karso", "", Sex::PRIA, Age::OTOMATIS), h("Nenek Ijah", "", Sex::WANITA, Age::TUA)], ..Default::default() }; t.settle();
    let hz = |i: usize| studio::voices::of(&t.people[i].voice).unwrap().pitch * shape(&t.people[i]).0; let all: Vec<f32> = (0..6).map(hz).collect();
    assert!(all[0] > 200.0 && all[1] > 200.0, "anak: {all:?}"); assert!((120.0..190.0).contains(&all[2]), "remaja: {all:?}"); assert!(all[4] < 160.0); assert_eq!(shape(&t.people[3]), (1.0, 1.0)); assert!(shape(&t.people[4]).1 < 0.95 && shape(&t.people[5]).1 < 0.95, "lansia lebih lambat"); assert_eq!(t.people[4].age, Age::TUA);
    let mut v: Vec<&str> = t.people.iter().map(|p| p.voice.as_str()).collect(); v.sort(); v.dedup(); assert_eq!(v.len(), 6);
    // Yang tumbuh dewasa berganti ke suara pria; suara wanita hanya boleh untuk anak laki-laki.
    assert_eq!(sex_of(&t.people[0].voice), Sex::WANITA); t.people[0].age = Age::DEWASA; t.settle(); assert_eq!(sex_of(&t.people[0].voice), Sex::PRIA); assert!(!suits(Sex::WANITA, Age::ANAK, "Puck") && suits(Sex::PRIA, Age::ANAK, "Leda") && !suits(Sex::PRIA, Age::REMAJA, "Leda"));
    assert_eq!(merge(&[h("Budi", "", Sex::OTOMATIS, Age::TUA)], vec![h("Budi", "", Sex::PRIA, Age::ANAK)])[0].age, Age::TUA); let old: Hero = serde_json::from_value(serde_json::json!({"name": "Raka", "age": "ngawur"})).unwrap(); assert_eq!(old.age, Age::OTOMATIS);
}

#[test]
fn pencerita_bisa_diatur_dan_tidak_datar() {
    use studio::{film::Studio, tone::Manner}; let say = |x: &str| Speech { who: 1, text: x.into(), ..Default::default() };
    let t = Tale { theme: "Petualangan".into(), ..Default::default() }; let (calm, hot) = (t.shape(&say("Pagi itu tenang dan damai.")).1, t.shape(&say("Lari! Ledakan itu mengejar mereka!")).1); assert!(calm < 1.0 && hot > 1.0 && hot < 1.1, "{calm} {hot}");
    let dark = Tale { theme: "Horor".into(), ..Default::default() }; assert!(dark.shape(&say("Lari! Ledakan itu mengejar mereka!")).1 < 1.0, "cerita gelap melambat saat genting"); assert!((Tale { tempo: 120, ..t.clone() }.shape(&say("Ia duduk.")).1 - 1.2).abs() < 0.01);
    for m in Manner::ALL { let x = Tale { manner: *m, ..t.clone() }; let c = x.cast(); assert_eq!(c[0].style == t.cast()[0].style, *m == Manner::OTOMATIS, "{m:?}"); assert_eq!(c[2], t.cast()[2], "tokohnya tidak ikut berubah"); assert!(c[0].style.split_whitespace().count() <= 12) }
    // Napas lebih panjang setelah pertanyaan dan sebelum kejutan, dan akhir bab selalu hening.
    let lines = ["Ia duduk.", "Siapa di sana?", "Ia diam.", "Tiba-tiba pintunya terbuka."].map(String::from); let clips = vec![vec![0.1f32; RATE]; 4]; let gap = |tale: bool| Studio::timeline(&lines, &clips, tale).1.iter().map(|l| ((l.seconds - 1.0) * 100.0).round() as i64).collect::<Vec<_>>();
    assert_eq!(gap(false), [18; 4]); assert_eq!(gap(true), [34, 54, 60, 70]);
}
