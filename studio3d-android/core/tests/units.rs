mod common;
use common::Dir;
use studio::audio::{self, RATE};
use studio::base::*;
use studio::gemini::SpokenWord;
use studio::model::*;
use studio::store::Store;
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
fn data_nyata_menggeser_skor_jam() {
    let live = |hour, views| Job { stage: Stage::LIVE, published_at: ms(25, hour), metrics: Metrics { views, at: 1, ..Default::default() }, ..Default::default() };
    let research = [h(5, 12, 80), h(5, 20, 60)];
    let jobs: Vec<Job> = (0..10).flat_map(|_| [live(20, 1000), live(12, 10)]).collect();
    let out = schedule::blend(&research, &jobs.iter().collect::<Vec<_>>());
    assert!(out[1].score > out[0].score);
    assert_eq!(schedule::blend(&research, &[]), research);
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
    assert_eq!(store(&f).get().staff.len(), 43);
    assert_eq!(std::fs::read_to_string(d.file("s.json.rusak")).unwrap(), "{rusak");
}

#[test]
fn data_lama_mendapat_karyawan_dan_keahlian_tanpa_menimpa_suntingan() {
    let d = Dir::new(); let f = d.file("s.json");
    let mut staff: Vec<Employee> = roster::initial(0).into_iter().filter(|e| e.role != Role::MODELER && e.platform.is_some()).collect();
    for e in &mut staff { e.skill.clear(); if e.role == Role::WRITER { e.job_desk = "suntingan".into() } }
    let mut v = serde_json::to_value(AppState { staff, ..Default::default() }).unwrap();
    // Versi 2 belum mengenal pilihan alat, dan versi mendatang bisa membawa isian yang belum dikenal.
    v["company"].as_object_mut().unwrap().remove("tool"); v["baru"] = 1.into();
    std::fs::write(&f, v.to_string()).unwrap();
    let s = store(&f).get();
    assert_eq!(s.staff.len(), 43); assert_eq!(s.staff.iter().filter(|e| e.job_desk == "suntingan").count(), 4);
    assert_eq!(s.company.tool, Tool::BLENDER);
    assert!(!d.file("s.json.rusak").exists());
}

#[test]
fn semua_keahlian_karyawan_inti_ada_di_katalog() {
    assert!(roster::agency().len() >= 280);
    for e in roster::initial(0) { if !matches!(e.role, Role::RENDER | Role::PUBLISHER) { assert!(roster::talent(&e.skill).is_some_and(|t| t.guide.len() > 100), "{} {}", e.id, e.skill) } }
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
fn musik_dan_campuran_tidak_pecah() {
    for m in MusicMood::ALL {
        let x = audio::music(*m, RATE * 5, 1);
        let top = x.iter().fold(0f32, |a, v| a.max(v.abs())); assert!((0.1..1.2).contains(&top), "{m:?} {top}");
        assert!(audio::mix(&vec![0.0; x.len()], &x).iter().all(|v| v.abs() <= 1.0));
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
    let part = |form, color: &str| Part { form, color: color.into(), x: 0, y: 50, z: 0, w: 40, h: 100, d: 40, tilt: 10, turn: 0, glow: true };
    vec![part(Form::BOLA, "#FF0000"), part(Form::CINCIN, "00ff00"), part(Form::TABUNG, "bukan warna"), part(Form::KERUCUT, "0000FF")]
}

#[test]
fn halaman_web_dibaca_isinya_saja() {
    let (t, x) = studio::film::readable_page("<html><head><title>Cadangan</title><meta property=\"og:title\" content=\"Kenapa &quot;laut&quot; asin?\"><meta name=\"description\" content=\"Garam dari batu\"></head><body><nav><p>Menu</p></nav><script>var p='<p>bukan isi artikel yang panjang sekali sampai empat puluh huruf</p'</script><p class=\"a\">Air hujan melarutkan <b>garam</b> dari batuan lalu membawanya ke laut.</p></body></html>");
    assert_eq!(t, "Kenapa \"laut\" asin?"); assert!(x.starts_with("Garam dari batu")); assert!(x.contains("melarutkan garam dari")); assert!(!x.contains("Menu"));
    assert!(mesh::assembled(&bricks()[..1]).is_none());
}

#[test]
fn semua_model_bawaan_berupa_glb_sah() {
    let all = Prop::ALL.iter().map(|p| mesh::prop(*p)).chain(Effect::ALL.iter().map(|e| mesh::bit(*e))).chain(mesh::assembled(&bricks())).chain([mesh::ground(1), mesh::stage(1, 2), mesh::textured(true), studio::office::Office::new(10, 1).room(0xEC4647, false)]);
    for b in all {
        let at = |i: usize| u32::from_le_bytes(b[i..i + 4].try_into().unwrap()) as usize;
        assert_eq!(at(0), 0x46546C67); assert_eq!(at(8), b.len());
        let j: serde_json::Value = serde_json::from_slice(&b[20..20 + at(12)]).unwrap();
        for a in j["accessors"].as_array().unwrap() { if let Some(m) = a["min"].as_array() { assert!(m.iter().all(|v| v.is_number()), "batas mesh harus angka") } }
    }
}

#[test]
fn rss_pkce_dan_json_terbungkus() {
    let rss = "<rss><channel><title>x</title><item><title>Timnas &amp; Piala</title><ht:approx_traffic>2000+</ht:approx_traffic></item><item><title>Gerhana</title></item></channel></rss>";
    assert_eq!(social::parse_trends(rss), ["Timnas & Piala (2000+ pencarian)", "Gerhana"]);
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
