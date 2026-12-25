mod common;
use common::Dir;
use serde_json::{json, Value};
use std::collections::{BTreeMap, HashMap, VecDeque};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicI64, Ordering};
use std::sync::{Arc, Mutex};
use studio::base::*;
use studio::brain::Brain;
use studio::company::{Company, Crew, Socials};
use studio::gemini::SpokenWord;
use studio::model::*;
use studio::social::*;
use studio::store::Store;

const YT: Platform = Platform::YOUTUBE;
type Publish = Box<dyn Fn(&dyn Fn()) -> Res<()> + Send + Sync>;

/// Dunia tiruan: otak, kru, dan media sosial yang semua tindakannya tercatat.
struct World {
    dir: PathBuf, clock: Arc<AtomicI64>, prompts: Mutex<Vec<String>>, verdicts: Mutex<VecDeque<(bool, &'static str)>>, hero: Mutex<String>, built: Mutex<BTreeMap<i64, String>>,
    posts: Mutex<Vec<(bool, bool, String)>>, publish: Mutex<Publish>, broke: AtomicBool, spent: AtomicBool, offline: AtomicBool,
}
impl World {
    fn now(&self) -> i64 { self.clock.load(Ordering::SeqCst) }
    fn asked(&self, all: &[&str]) -> bool { self.prompts.lock().unwrap().iter().any(|p| all.iter().all(|t| p.contains(t))) }
    fn publishes(&self) -> usize { self.posts.lock().unwrap().len() }
}

struct Mind(Arc<World>);
impl Brain for Mind {
    fn ready(&self) -> bool { true }
    fn available(&self) -> bool { !self.0.spent.load(Ordering::SeqCst) }
    fn research(&self, _: &str, p: &str) -> Res<String> {
        if self.0.broke.load(Ordering::SeqCst) { self.0.spent.store(true, Ordering::SeqCst); return Err(paused("jatah")) }
        self.0.prompts.lock().unwrap().push(p.into()); Ok("catatan riset".into())
    }
    fn answer(&self, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Value> {
        self.0.prompts.lock().unwrap().push(format!("{system}\n{prompt}"));
        let idea = |t: &str, p: i64| json!({"title": t, "angle": "", "hook": "", "whyNow": "", "source": "", "potential": p});
        let moment = |a: i64, b: i64, t: &str, s: i64| json!({"fromLine": a, "toLine": b, "title": t, "caption": "c", "hashtags": ["a"], "reason": "", "score": s});
        let shot = json!({"narration": "diubah", "headline": "", "setting": "STUDIO", "move": "DIAM", "mood": "NETRAL", "camera": "ORBIT", "props": [], "hero": *self.0.hero.lock().unwrap()});
        let has = |k: &str| schema["properties"].get(k).is_some();
        let v = if has("ideas") { json!({"ideas": [idea("A", 50), idea("B", 90)]}) }
            else if has("hours") { json!({"hours": (1..8).map(|d| json!({"day": d, "hour": 10, "score": 90})).collect::<Vec<_>>(), "note": "uji"}) }
            else if has("ideaNumber") { json!({"ideaNumber": 1, "brief": "brief", "message": "Buka dengan planetnya, ya"}) }
            else if has("lines") { json!({"title": "Judul", "caption": "Caption", "hashtags": ["fakta"], "lines": ["Satu", "Dua"]}) }
            else if has("shots") { json!({"music": "CERIA", "shots": [shot, shot]}) }
            else if has("approved") { let (a, n) = self.0.verdicts.lock().unwrap().pop_front().unwrap_or((true, "")); json!({"approved": a, "note": n}) }
            else if has("rules") { json!({"rules": ["hook tanya"], "avoid": [], "summary": "belajar", "hire": [{"talent": "marketing-tiktok-strategist", "reason": "tren meme"}], "dismiss": []}) }
            else if has("suggestions") { json!({"suggestions": ["pakai meme"]}) }
            else if has("clips") { json!({"clips": [moment(1, 3, "Lemah", 40), moment(5, 7, "Kuat", 90), moment(6, 8, "Tumpang tindih", 80)]}) }
            else { json!({"headline": "Baik", "points": ["a"], "nextFocus": "b"}) };
        check(v.clone())?; Ok(v)
    }
}

struct Hands(Arc<World>);
impl Crew for Hands {
    fn trends(&self, _: &str) -> String { "tren".into() }
    fn film(&self, j: &Job, _: &Channel) -> Res<PathBuf> { let f = self.0.dir.join(format!("{}.mp4", j.id)); std::fs::write(&f, "v")?; Ok(f) }
    fn clip(&self, j: &Job) -> Res<PathBuf> { self.film(j, &Channel::default()) }
    fn download(&self, _: &ClipSource) -> Res<String> { Ok("file:///lokal.mp4".into()) }
    // 120 kata, satu kata per detik, kalimat tiap 10 kata.
    fn transcribe(&self, _: &ClipSource) -> Res<Vec<SpokenWord>> { Ok((0..120).map(|i| SpokenWord { text: if i % 10 == 9 { format!("titik{i}.") } else { format!("kata{i}") }, start: i as f64, end: i as f64 + 0.8 }).collect()) }
    fn forget(&self, _: &str) {}
    fn model(&self, _: &Job) -> BTreeMap<i64, String> { self.0.built.lock().unwrap().clone() }
}

struct Net(Arc<World>);
impl Social for Net {
    fn connected(&self) -> bool { !self.0.offline.load(Ordering::SeqCst) }
    fn publish(&self, p: &Post, commit: &dyn Fn()) -> Res<Published> {
        let n = { let mut l = self.0.posts.lock().unwrap(); l.push((p.ad, p.ai, p.script.caption.clone())); l.len() };
        (self.0.publish.lock().unwrap())(commit)?;
        Ok(Published { id: format!("id{n}"), url: "https://x".into(), note: None })
    }
    fn metrics(&self, jobs: &[&Job]) -> Res<HashMap<String, Metrics>> { Ok(jobs.iter().map(|j| (j.remote_id.clone().unwrap(), Metrics { views: 100, likes: 5, comments: 1, shares: 0, at: self.0.now() })).collect()) }
    fn account(&self) -> Res<Account> { Ok(Account { name: "Robo".into(), followers: 7 }) }
}

struct Play { w: Arc<World>, c: Company, _dir: Dir }
impl Play {
    fn new() -> Play {
        let dir = Dir::new();
        // 25 Desember 2026 08.00 UTC
        let clock = Arc::new(AtomicI64::new(1_798_185_600_000));
        let w = Arc::new(World {
            dir: dir.0.clone(), clock: clock.clone(), prompts: Default::default(), verdicts: Default::default(), hero: Default::default(), built: Default::default(),
            posts: Default::default(), publish: Mutex::new(Box::new(|commit| { commit(); Ok(()) })), broke: AtomicBool::new(false), spent: AtomicBool::new(false), offline: AtomicBool::new(false),
        });
        let store = Arc::new(Store::open(dir.file("s.json"), Arc::new(move || clock.load(Ordering::SeqCst)), Box::new(|| ())));
        let social: Arc<dyn Social> = Arc::new(Net(w.clone()));
        let socials: Socials = Platform::ALL.iter().map(|p| (*p, social.clone())).collect();
        Play { c: Company::new(store, Arc::new(Mind(w.clone())), Arc::new(Hands(w.clone())), socials), w, _dir: dir }
    }
    fn s(&self) -> Arc<AppState> { self.c.store.get() }
    fn job(&self) -> Job { assert_eq!(self.s().jobs.len(), 1); self.s().jobs[0].clone() }
    fn enable(&self) { self.c.store.update(|s| s.channel_mut(YT).settings.enabled = true) }
    fn order(&self) { self.c.order_now(YT); assert!(self.c.tick()) }
    fn at(&self, t: i64) { self.w.clock.store(t, Ordering::SeqCst) }
}

#[test]
fn dari_ide_sampai_tayang_tepat_di_slotnya() {
    let p = Play::new(); p.enable(); p.c.tick();
    let j = p.job();
    assert_eq!(j.stage, Stage::READY); assert_eq!(j.idea.unwrap().title, "B"); assert_eq!(p.w.publishes(), 0);
    assert_eq!(j.storyboard.unwrap().shots.iter().map(|s| s.narration.as_str()).collect::<Vec<_>>(), ["Satu", "Dua"], "narasi mengikuti naskah");
    p.at(j.slot_at); p.c.tick();
    assert_eq!(p.s().job(&j.id).unwrap().stage, Stage::LIVE); assert_eq!(p.w.publishes(), 1);
    assert!(p.s().report.is_some()); assert!(p.c.store.working().is_empty());
    assert!(p.w.asked(&["Penulis Naskah", "<panduan>"]), "keahlian The Agency ikut di instruksi");
}

#[test]
fn channel_mati_tidak_mengerjakan_apa_pun() { let p = Play::new(); p.c.tick(); assert!(p.s().jobs.is_empty()); assert!(p.w.prompts.lock().unwrap().is_empty()) }

#[test]
fn editor_meminta_revisi_lalu_menyetujui() {
    let p = Play::new(); p.w.verdicts.lock().unwrap().push_back((false, "hook lemah")); p.order();
    assert_eq!(p.job().stage, Stage::LIVE); assert!(p.w.asked(&["Catatan revisi dari editor: hook lemah"]));
}

#[test]
fn ditolak_terus_berakhir_gagal_tanpa_tayang() {
    let p = Play::new(); p.w.verdicts.lock().unwrap().extend([(false, "salah"); 5]); p.order();
    assert_eq!(p.job().stage, Stage::FAILED); assert_eq!(p.w.publishes(), 0);
}

#[test]
fn unggahan_yang_nasibnya_tidak_jelas_tidak_diulang() {
    let p = Play::new(); *p.w.publish.lock().unwrap() = Box::new(|commit| { commit(); Err(unknown("putus")) });
    p.order(); p.c.tick();
    assert_eq!(p.w.publishes(), 1); assert_eq!(p.job().stage, Stage::FAILED); assert!(p.job().error.unwrap().contains("Cek akunmu"));
}

#[test]
fn gagal_sebelum_unggah_dicoba_tiga_kali_lalu_bisa_diulang_pemilik() {
    let p = Play::new(); *p.w.publish.lock().unwrap() = Box::new(|_| Err(refused("token")));
    p.c.order_now(YT); for _ in 0..5 { p.c.tick(); }
    assert_eq!(p.w.publishes(), 3); assert_eq!(p.job().failed_stage, Some(Stage::READY));
    *p.w.publish.lock().unwrap() = Box::new(|_| Ok(()));
    p.c.retry(&p.job().id); p.c.tick();
    assert_eq!(p.job().stage, Stage::LIVE);
}

#[test]
fn proses_mati_saat_mengunggah_tidak_menggandakan_video() {
    let p = Play::new(); p.c.store.update(|s| s.jobs.push(Job { id: "j".into(), stage: Stage::UPLOADING, ..Default::default() })); p.enable();
    p.c.tick();
    assert_eq!(p.w.publishes(), 0); assert_eq!(p.s().job("j").unwrap().stage, Stage::FAILED);
}

#[test]
fn tanpa_tayang_otomatis_menunggu_izin() {
    let p = Play::new(); p.c.store.update(|s| s.channel_mut(YT).settings.auto_publish = false); p.order();
    assert_eq!(p.job().stage, Stage::APPROVAL); assert_eq!(p.w.publishes(), 0);
    p.c.approve(&p.job().id); p.c.tick(); assert_eq!(p.job().stage, Stage::LIVE);
}

#[test]
fn tim_belajar_merekrut_dan_masukannya_dipakai() {
    let p = Play::new(); p.enable(); let now = p.w.now();
    p.c.store.update(|s| for i in 0..3 { s.jobs.push(Job { id: format!("l{i}"), slot_at: i, stage: Stage::LIVE, remote_id: Some(format!("r{i}")), published_at: now, metrics: Metrics { views: 10, at: now, ..Default::default() }, ..Default::default() }) });
    p.c.tick();
    let s = p.s(); assert_eq!(s.channel(YT).playbook.version, 1); assert_eq!(s.channel(YT).snapshots[0].followers, 7);
    let hired: Vec<_> = s.staff.iter().filter(|e| e.role == Role::SPECIALIST).collect();
    assert_eq!(hired.len(), 1); assert_eq!((hired[0].skill.as_str(), hired[0].platform), ("marketing-tiktok-strategist", Some(YT)));
    p.order();
    assert!(p.w.asked(&[&format!("Masukan {}: pakai meme", hired[0].title)])); assert!(p.w.asked(&["hook tanya"]));
}

#[test]
fn rekrutan_pemilik_bergiliran_dan_tidak_bisa_ganda() {
    let p = Play::new(); let all = studio::roster::agency();
    for t in &all[..5] { p.c.recruit(&t.id, None).unwrap() }
    assert!(p.c.recruit(&all[0].id, None).is_err()); assert!(p.c.recruit("tidak-ada", None).is_err());
    for _ in 0..2 { p.order(); p.at(p.w.now() + 1000) }
    let advised = p.w.prompts.lock().unwrap().iter().filter(|t| t.contains("maksimal 3 saran")).count();
    assert_eq!(advised, 6, "tiga masukan per video"); assert!(all[..5].iter().all(|t| p.w.asked(&["maksimal 3 saran", &t.name])), "semua kebagian giliran");
    let names: std::collections::HashSet<_> = p.s().staff.iter().map(|e| e.name.clone()).collect(); assert_eq!(names.len(), p.s().staff.len());
    let id = p.s().staff.last().unwrap().id.clone(); p.c.dismiss(&id); p.c.dismiss("ceo"); assert_eq!(p.s().staff.len(), 47);
}

#[test]
fn jatah_ai_habis_menunda_bukan_menggagalkan() {
    let p = Play::new(); p.w.broke.store(true, Ordering::SeqCst); p.c.order_now(YT); for _ in 0..4 { p.c.tick(); }
    assert_eq!(p.job().stage, Stage::IDEA); assert_eq!(p.s().log.iter().filter(|l| l.text == "jatah").count(), 1);
}

#[test]
fn benda_utama_dimodelkan_dan_video_tetap_jadi_tanpa_bengkel() {
    let p = Play::new(); *p.w.hero.lock().unwrap() = "roket merah".into(); *p.w.built.lock().unwrap() = [(0, "/x/model1.glb".to_string())].into();
    p.order();
    assert_eq!(p.job().models.len(), 1); assert!(p.s().log.iter().any(|l| l.employee_id.as_deref() == Some("YOUTUBE-MODELER") && l.text.contains("roket merah")));
    p.w.built.lock().unwrap().clear(); p.order();
    assert!(p.s().jobs.iter().all(|j| j.stage == Stage::LIVE));
}

#[test]
fn video_panjang_jadi_klip_tanpa_tumpang_tindih_di_tiap_platform() {
    let p = Play::new();
    p.c.add_source(ClipSource { id: "s".into(), title: "Podcast".into(), uri: "https://x/v.mp4".into(), platforms: vec![YT, Platform::TIKTOK], count: 3, seconds: 30, credit: "Budi".into(), stage: SourceStage::DOWNLOAD, ..Default::default() });
    p.c.tick();
    let s = p.s(); assert_eq!(s.sources[0].stage, SourceStage::DONE); assert_eq!(s.jobs.len(), 4);
    let mine: Vec<&Job> = s.jobs.iter().filter(|j| j.platform == YT).collect();
    let script = |i: usize| mine[i].script.clone().unwrap();
    assert_eq!((script(0).title.as_str(), script(1).title.as_str()), ("Kuat", "Lemah")); assert!(script(0).caption.contains("Sumber: Budi"));
    let c = mine[0].clip.clone().unwrap(); assert!((c.start - 39.85).abs() < 0.01 && (c.end - 70.15).abs() < 0.01);
    assert_ne!(mine[0].slot_at, mine[1].slot_at, "tiap klip punya jam tayang sendiri");
    assert!(s.jobs.iter().all(|j| j.stage == Stage::READY && j.video_path.is_some()), "klip langsung dipotong pada putaran yang sama");
    p.at(mine.iter().map(|j| j.slot_at).max().unwrap()); p.c.tick();
    let first = p.w.posts.lock().unwrap()[0].clone(); assert!(!first.0 && !first.1);
}

#[test]
fn video_afiliasi_memuat_tautan_dan_label_iklan() {
    let p = Play::new();
    p.c.store.update(|s| s.products.push(Product { id: "p".into(), name: "Blender Mini".into(), store: AffiliateStore::SHOPEE, link: "https://shope.ee/x".into(), facts: "baterai 2000 mAh".into(), platforms: vec![YT], daily: true, ..Default::default() }));
    p.c.order_affiliate("p", Some("Shopee Video")); p.c.tick(); p.c.tick();
    let s = p.s(); let mine: Vec<&Job> = s.jobs.iter().filter(|j| j.share_to.is_none()).collect();
    assert_eq!(mine.len(), 1, "satu kali per hari"); assert_eq!(s.jobs.iter().find(|j| j.share_to.is_some()).unwrap().stage, Stage::SHARE);
    let caption = &mine[0].script.as_ref().unwrap().caption; assert!(caption.contains("https://shope.ee/x") && caption.contains("afiliasi"));
    assert!(p.w.asked(&["baterai 2000 mAh", "Jangan mengaku pernah memakai"])); assert_eq!(p.w.publishes(), 0);
    p.at(mine[0].slot_at); p.c.tick();
    assert!(p.w.posts.lock().unwrap().iter().any(|x| x.0 && x.2.contains("shope")));
}

#[test]
fn target_langsung_dikerjakan_walau_riset_jam_belum_ada() {
    let p = Play::new(); p.c.store.update(|s| { let c = &mut s.channel_mut(YT).settings; c.enabled = true; c.posts_per_day = 3 });
    p.c.tick();
    let s = p.s(); assert_eq!(s.jobs.len(), 3); assert!(s.jobs.iter().all(|j| j.stage == Stage::READY), "semua video jadi pada putaran pertama");
    let mut at: Vec<_> = s.jobs.iter().map(|j| j.slot_at).collect(); at.sort(); at.dedup(); assert_eq!(at.len(), 3);
    assert!(s.jobs.iter().any(|j| Local::of(j.slot_at).hour == 10), "jam hasil riset langsung dipakai");
    p.c.tick(); assert_eq!(p.s().jobs.len(), 3, "tidak menumpuk di putaran berikutnya");
}

#[test]
fn video_gagal_disuruh_ulang_dengan_batas() {
    let p = Play::new(); p.enable(); p.w.verdicts.lock().unwrap().extend([(false, "klaim salah"); 3]);
    p.c.tick(); assert_eq!(p.job().stage, Stage::FAILED);
    p.at(p.w.now() + 15 * MINUTE); p.c.tick();
    let j = p.job(); assert_eq!((j.stage, j.pushes), (Stage::READY, 1));
    assert!(p.s().talks.iter().any(|t| t.scold && t.from == "YOUTUBE-CHANNEL_HEAD" && t.text.contains("klaim salah")));
    p.w.verdicts.lock().unwrap().extend([(false, "salah"); 99]); p.order();
    for _ in 0..6 { p.at(p.w.now() + 15 * MINUTE); p.c.tick(); }
    assert!(p.s().jobs.iter().any(|j| j.stage == Stage::FAILED && j.pushes == 3), "berhenti setelah tiga kali");
}

#[test]
fn akun_belum_terhubung_menahan_video_jadi_lalu_tayang_bergiliran() {
    let p = Play::new(); p.enable(); p.w.offline.store(true, Ordering::SeqCst);
    for _ in 0..24 * 6 { p.at(p.w.now() + HOUR); p.c.tick(); }
    let s = p.s(); assert_eq!(s.jobs.len(), 3, "stok dibatasi tiga hari"); assert!(s.jobs.iter().all(|j| j.stage == Stage::READY));
    p.w.offline.store(false, Ordering::SeqCst);
    p.c.tick(); assert_eq!(p.w.publishes(), 1); p.c.tick(); assert_eq!(p.w.publishes(), 2);
}

#[test]
fn percakapan_berasal_dari_pesan_ai_dan_keadaan_pekerjaan() {
    let p = Play::new(); p.enable(); p.c.store.update(|s| s.channel_mut(YT).settings.board = "Bahas planet minggu ini".into());
    p.c.tick(); assert!(p.w.asked(&["papan tulis", "Bahas planet minggu ini"]));
    let s = p.s(); let said = |from: &str, to: &str| s.talks.iter().find(|t| !t.scold && t.from == format!("YOUTUBE-{from}") && t.to == format!("YOUTUBE-{to}")).map(|t| t.text.clone()).unwrap_or_default();
    assert_eq!(said("CHANNEL_HEAD", "WRITER"), "Buka dengan planetnya, ya");
    assert!(said("WRITER", "DIRECTOR").contains("Judul")); assert!(said("RENDER", "PUBLISHER").contains("sudah jadi. Jadwalnya"));
    // Setiap yang menganggur ditegur sekali, lalu diberi jeda.
    p.at(p.w.now() + HOUR); p.c.store.update(|s| s.talks.clear());
    let team = s.staff.iter().filter(|e| e.platform == Some(YT)).count() - 1;
    for _ in 0..team + 3 { p.c.supervise(Some(YT)); }
    let s = p.s(); assert_eq!(s.talks.len(), team); assert!(s.talks.iter().all(|t| t.scold && !t.reply.is_empty()));
    assert!(s.talks.iter().any(|t| t.to == "YOUTUBE-PUBLISHER" && t.reply.contains("Saya unggah")));
    // Channel mati: alasannya jujur, dan tidak ada yang dijalankan.
    assert!(!p.c.supervise(Some(Platform::TIKTOK))); assert!(p.s().talks[0].reply.contains("dimatikan pemilik"));
    for _ in 0..6 { p.c.supervise(None); }
    assert!(p.s().talks.iter().any(|t| t.from == "ceo" && t.to == "YOUTUBE-CHANNEL_HEAD"));
}
