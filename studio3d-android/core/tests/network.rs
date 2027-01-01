//! Klien asli melawan server tiruan: memeriksa bentuk permintaan yang benar-benar terkirim.
mod common;
use common::*;
use serde_json::{json, Value};
use std::cell::Cell;
use std::sync::atomic::{AtomicU16, Ordering};
use std::sync::{Arc, Mutex};
use studio::base::*;
use studio::brain::{decide, free_models, Brain, Choice, Claude, FreeBrain, Mate, Said, Tired};
use studio::company::Brief;
use studio::gemini::{Gemini, SpokenWord};
use studio::model::{Script, VoiceEngine};
use studio::social::*;
use studio::shelf::Shelf;
use studio::store::Store;

fn post(d: &Dir, privacy: &str, ad: bool) -> Post {
    let video = d.file("v.mp4"); std::fs::write(&video, vec![0; 1000]).unwrap();
    Post { video, script: Script { title: "Judul".into(), caption: "Halo".into(), hashtags: vec!["fakta".into(), "#3d".into()], lines: vec!["a".into()], shows: vec![], objects: vec![] }, privacy: privacy.into(), ad, ai: true, kids: false, long: false }
}

#[test]
fn youtube_mengunggah_bertahap_dan_melaporkan_privasi_yang_dipaksa() {
    let s = Server::new(|url, q| match q.path.as_str() {
        "/token" => ok(r#"{"access_token":"T","expires_in":3600}"#),
        p if p.starts_with("/upload") => ok("{}").with("Location", format!("{url}/sesi")),
        _ => ok(r#"{"id":"vid","status":{"privacyStatus":"private"}}"#),
    });
    let d = Dir::new(); let committed = Cell::new(false);
    let yt = YouTube::new(keys(&[("yt.client_id", "i"), ("yt.client_secret", "s"), ("yt.refresh", "r")]).0, &s.url, &s.url, studio::model::Platform::YOUTUBE);
    let out = yt.publish(&post(&d, "public", true), &|| committed.set(true)).unwrap();
    assert_eq!(out.id, "vid"); assert!(out.note.unwrap().contains("private")); assert!(committed.get());
    let q = s.all();
    assert_eq!(q[1].json()["status"]["privacyStatus"], "public"); assert_eq!(q[1].json()["paidProductPlacementDetails"]["hasPaidProductPlacement"], true);
    assert!(q[1].path.contains("paidProductPlacementDetails")); assert_eq!(q[2].method, "PUT"); assert_eq!(q[2].headers["authorization"], "Bearer T");
    assert_eq!(q[2].body.len(), 1000); assert!(!q[2].headers.contains_key("transfer-encoding"));
}

#[test]
fn tiktok_menyimpan_refresh_token_baru_dan_mengambil_id_publik() {
    let s = Server::new(|url, q| match q.path.as_str() {
        p if p.starts_with("/v2/oauth") => ok(r#"{"access_token":"T","refresh_token":"baru","expires_in":86400}"#),
        p if p.contains("creator_info") => ok(r#"{"data":{"creator_username":"robo","privacy_level_options":["PUBLIC_TO_EVERYONE","SELF_ONLY"]},"error":{"code":"ok"}}"#),
        p if p.contains("video/init") => ok(format!(r#"{{"data":{{"publish_id":"p1","upload_url":"{url}/up"}},"error":{{"code":"ok"}}}}"#)),
        "/up" => ok("").code(201),
        _ => ok(r#"{"data":{"status":"PUBLISH_COMPLETE","publicaly_available_post_id":[7123]},"error":{"code":"ok"}}"#),
    });
    let (k, map) = keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "lama")]);
    let out = TikTok::new(k, &s.url, 1, shut()).publish(&post(&Dir::new(), "public", false), &|| ()).unwrap();
    assert_eq!(out.url, "https://www.tiktok.com/@robo/video/7123"); assert_eq!(map.lock().unwrap()["tt.refresh"], "baru");
    assert_eq!(s.all().iter().find(|q| q.path == "/up").unwrap().headers["content-range"], "bytes 0-999/1000");
}

#[test]
fn tiktok_belum_diaudit_memberi_petunjuk_sebelum_mengunggah() {
    let s = Server::new(|_, q| match q.path.as_str() {
        p if p.starts_with("/v2/oauth") => ok(r#"{"access_token":"T","expires_in":86400}"#),
        p if p.contains("creator_info") => ok(r#"{"data":{"privacy_level_options":["PUBLIC_TO_EVERYONE"]},"error":{"code":"ok"}}"#),
        _ => ok(r#"{"error":{"code":"unaudited_client_can_only_post_to_private_accounts","message":"x"}}"#).code(403),
    });
    let tt = TikTok::new(keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "r")]).0, &s.url, 1, shut());
    let e = tt.publish(&post(&Dir::new(), "public", false), &|| panic!("tidak boleh lanjut")).err().unwrap();
    assert!(e.text.contains("audit")); assert!(matches!(e.kind, Kind::Refused(_)));
}

#[test]
fn video_besar_dikirim_ke_tiktok_per_potongan() {
    let s = Server::new(|url, q| match q.path.as_str() {
        p if p.starts_with("/v2/oauth") => ok(r#"{"access_token":"T","expires_in":86400}"#),
        p if p.contains("creator_info") => ok(r#"{"data":{"privacy_level_options":["SELF_ONLY"]},"error":{"code":"ok"}}"#),
        p if p.contains("video/init") => ok(format!(r#"{{"data":{{"publish_id":"p1","upload_url":"{url}/up"}},"error":{{"code":"ok"}}}}"#)),
        "/up" => ok("").code(206),
        _ => ok(r#"{"data":{"status":"PUBLISH_COMPLETE"},"error":{"code":"ok"}}"#),
    });
    let d = Dir::new(); let p = post(&d, "private", false);
    std::fs::File::create(&p.video).unwrap().set_len(70_000_000).unwrap();
    TikTok::new(keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "r")]).0, &s.url, 1, shut()).publish(&p, &|| ()).unwrap();
    let all = s.all();
    let info = all.iter().find(|q| q.path.contains("video/init")).unwrap().json()["source_info"].clone();
    assert_eq!((info["chunk_size"].as_u64(), info["total_chunk_count"].as_u64()), (Some(32_000_000), Some(2)));
    let sent: Vec<_> = all.iter().filter(|q| q.path == "/up").map(|q| (q.headers["content-range"].clone(), q.body.len())).collect();
    assert_eq!(sent, [("bytes 0-31999999/70000000".to_string(), 32_000_000), ("bytes 32000000-69999999/70000000".to_string(), 38_000_000)]);
}

fn meta(s: &Server) -> Arc<Meta> { Arc::new(Meta::new(keys(&[("meta.page_id", "pg"), ("meta.page_token", "PT"), ("meta.ig_id", "ig")]).0, &s.url, 1)) }

#[test]
fn instagram_menunggu_siap_lalu_menerbitkan() {
    let polls = Arc::new(AtomicU16::new(0)); let n = polls.clone();
    let s = Server::new(move |url, q| match q.path.as_str() {
        "/ig/media" => ok(format!(r#"{{"id":"c1","uri":"{url}/rup"}}"#)),
        "/rup" => ok(r#"{"success":true}"#),
        p if p.starts_with("/c1") => ok(format!(r#"{{"status_code":"{}"}}"#, if n.fetch_add(1, Ordering::SeqCst) == 0 { "IN_PROGRESS" } else { "FINISHED" })),
        "/ig/media_publish" => ok(r#"{"id":"m1"}"#),
        _ => ok(r#"{"permalink":"https://ig/r/1"}"#),
    });
    let out = Instagram(meta(&s)).publish(&post(&Dir::new(), "public", false), &|| assert_eq!(polls.load(Ordering::SeqCst), 2)).unwrap();
    assert_eq!((out.id.as_str(), out.url.as_str()), ("m1", "https://ig/r/1"));
    let q = s.all().into_iter().find(|q| q.path == "/rup").unwrap();
    assert_eq!(q.headers["file_size"], "1000"); assert_eq!(q.headers["authorization"], "OAuth PT");
}

#[test]
fn facebook_mulai_unggah_selesai() {
    let s = Server::new(|url, q| match q.path.as_str() {
        "/pg/video_reels" => ok(format!(r#"{{"video_id":"v1","upload_url":"{url}/rup","success":true}}"#)),
        "/rup" => ok(r#"{"success":true}"#),
        _ => ok(r#"{"status":{"video_status":"ready","publishing_phase":{"status":"complete"}}}"#),
    });
    assert_eq!(Facebook(meta(&s)).publish(&post(&Dir::new(), "private", false), &|| ()).unwrap().id, "v1");
    assert!(s.all().iter().any(|q| q.body.contains("upload_phase=finish") && q.body.contains("video_state=DRAFT")));
}

// ---------------------------------------------------------------- Model gratis

fn model(id: &str, created: i64, extra: Value, params: &[&str]) -> Value {
    let mut price = json!({"prompt": "0", "completion": "0"});
    for (k, v) in extra.as_object().into_iter().flatten() { price[k] = v.clone() }
    json!({"id": id, "created": created, "context_length": 131072, "architecture": {"output_modalities": ["text"]}, "pricing": price, "supported_parameters": params})
}
fn catalog() -> Value {
    let r = ["response_format"];
    json!({"data": [
        model("a/lama:free", 1, json!({}), &r), model("b/baru:free", 9, json!({}), &r), model("c/skema:free", 2, json!({}), &["response_format", "structured_outputs"]),
        model("d/berbayar:free", 99, json!({"request": "0.04"}), &r), model("e/kecil-3b:free", 98, json!({}), &r), model("~f/alias:free", 97, json!({}), &r),
        model("openrouter/free", 96, json!({}), &r), model("g/tanpa-label", 95, json!({}), &r), model("h/tier:free", 94, json!({"overrides": [{"prompt": "0.1"}]}), &r),
    ]})
}
fn answer(t: &str) -> Reply { ok(json!({"choices": [{"message": {"content": t}, "finish_reason": "stop"}]}).to_string()) }
/// Claude tiruan: jawaban kosong berarti belum masuk.
struct Boss(Vec<&'static str>, std::sync::Mutex<usize>);
impl Claude for Boss {
    fn ready(&self, _: &str) -> bool { !self.0.is_empty() }
    fn research(&self, _: &str, _: &str, _: &str) -> Option<String> { None }
    fn answer(&self, _: &str, _: &str, _: &str) -> Option<(String, i64)> { let mut n = self.1.lock().unwrap(); *n += 1; self.0.get(*n - 1).map(|t| (t.to_string(), 900)) }
}
fn boss(a: &[&'static str]) -> Arc<Boss> { Arc::new(Boss(a.to_vec(), Default::default())) }
fn brain(s: &Server, d: &Dir) -> FreeBrain {
    let store = Arc::new(Store::open(d.file("s.json"), Arc::new(now), Box::new(|| ())));
    FreeBrain::new(keys(&[("openrouter.key", "sk-or")]).0.get, store, &s.url, boss(&[]), None)
}
fn asked(s: &Server) -> Vec<String> { s.all().iter().filter(|q| q.path.contains("chat")).map(|q| q.json()["model"].as_str().unwrap().to_string()).collect() }
fn brief(b: &FreeBrain) -> Res<Brief> { by(b, "", false).map(|s| s.value) }
fn by(b: &FreeBrain, ai: &str, wait: bool) -> Res<Said<Brief>> { decide(b, &Choice { ai: ai.into(), wait }, "sys", "halo", |b: &Brief| ensure(b.idea_number > 0, "nol")) }

#[test]
fn hanya_yang_benar_benar_gratis_dan_pendukung_skema_didahulukan() {
    let ids: Vec<_> = free_models(&catalog()).into_iter().map(|m| m.id).collect();
    assert_eq!(ids, ["c/skema:free", "b/baru:free", "a/lama:free", "openrouter/free"]);
}

#[test]
fn model_yang_gagal_diganti_berikutnya_sampai_berhasil() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { match q.json()["model"].as_str().unwrap() {
        "c/skema:free" => ok(r#"{"error":{"code":429,"message":"Provider returned error"}}"#).code(429),
        "b/baru:free" => ok(r#"{"choices":[{"error":{"code":502,"message":"mati"},"finish_reason":"error"}]}"#),
        "a/lama:free" => answer("Maaf, saya tidak bisa"),
        _ => answer("<think>{x}</think>Ini:\n```json\n{\"ideaNumber\":2,\"brief\":\"b\"}\n```"),
    } });
    let d = Dir::new(); let b = brain(&s, &d);
    assert_eq!(brief(&b).unwrap(), Brief { idea_number: 2, brief: "b".into(), topic: String::new(), message: String::new() });
    assert_eq!(asked(&s), ["c/skema:free", "b/baru:free", "a/lama:free", "openrouter/free"]);
    let first = &s.all()[1];
    assert_eq!(first.json()["response_format"]["type"], "json_schema"); assert_eq!(first.headers["authorization"], "Bearer sk-or");
    let ai = b.store.get().ai.clone(); assert_eq!((ai.last_model.as_str(), ai.switches), ("openrouter/free", 3));
    brief(&b).unwrap();
    assert_eq!(asked(&s).len(), 5, "model yang baru gagal diistirahatkan"); assert_eq!(asked(&s)[4], "openrouter/free");
    assert_eq!(s.all().iter().filter(|q| q.path.contains("models")).count(), 1);
}

#[test]
fn jawaban_yang_ditolak_pemeriksa_memicu_model_lain() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { answer(&json!({"ideaNumber": if q.body.contains("c/skema") { 0 } else { 3 }, "brief": "b"}).to_string()) });
    assert_eq!(brief(&brain(&s, &Dir::new())).unwrap().idea_number, 3);
}

#[test]
fn jatah_harian_habis_ditunda_tanpa_mencoba_model_lain() {
    let reset = now() + 7_000_000;
    let s = Server::new(move |_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { ok(json!({"error": {"code": 429, "message": "Rate limit exceeded: free-models-per-day", "metadata": {"headers": {"X-RateLimit-Reset": reset.to_string()}}}}).to_string()).code(429) });
    let d = Dir::new(); let b = brain(&s, &d);
    assert_eq!(brief(&b).unwrap_err().kind, Kind::Paused);
    assert_eq!(asked(&s).len(), 1); assert_eq!(b.store.get().ai.blocked_until, reset); assert!(!b.available());
}

#[test]
fn claude_mengambil_alih_saat_jatah_habis_lalu_gemini_gratis() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) }
        else if q.path.contains("interactions") { ok(r#"{"steps":[{"type":"model_output","content":[{"type":"text","text":"{\"ideaNumber\":7,\"brief\":\"g\"}"}]}]}"#) }
        else { ok(r#"{"error":{"code":429,"message":"Rate limit exceeded: free-models-per-day"}}"#).code(429) });
    let d = Dir::new(); let mut b = brain(&s, &d); assert!(!b.thrifty());
    // Jawaban pertama ditolak pemeriksa, lalu dibetulkan Claude sendiri.
    b.claude = boss(&[r#"{"ideaNumber":0,"brief":"b"}"#, r#"{"ideaNumber":4,"brief":"b"}"#, r#"{"ideaNumber":5,"brief":"b"}"#]);
    assert_eq!(brief(&b).unwrap().idea_number, 4); assert!(b.available() && b.thrifty());
    assert_eq!(brief(&b).unwrap().idea_number, 5); assert_eq!(asked(&s).len(), 1, "OpenRouter tidak diganggu lagi sampai jatahnya kembali");
    let ai = b.store.get().ai.clone(); assert_eq!((ai.claude_calls, ai.claude_tokens, ai.last_model.as_str()), (3, 2700, "Claude"));
    // Pemilik mematikan Claude cadangan: Gemini gratis maju.
    b.store.update(|s| s.company.claude_backup = false); assert!(!b.available());
    b.spare = Some(Arc::new(Gemini::new(keys(&[("gemini.key", "g")]).0.get, &s.url)));
    assert!(b.available()); assert_eq!(brief(&b).unwrap().idea_number, 7);
    assert_eq!(s.all().last().unwrap().json()["response_format"]["mime_type"], "application/json");
}

#[test]
fn semua_model_gagal_ditunda_dan_kunci_salah_dijelaskan() {
    for code in [503u16, 401] {
        let s = Server::new(move |_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { ok(json!({"error": {"code": code, "message": "x"}}).to_string()).code(code) });
        let e = brief(&brain(&s, &Dir::new())).unwrap_err();
        if code == 503 { assert_eq!(e.kind, Kind::Paused); assert_eq!(asked(&s).len(), 4) } else { assert!(e.text.contains("ditolak")); assert_eq!(asked(&s).len(), 1) }
    }
}

// ---------------------------------------------------------------- Regu AI gratis

/// AI tambahan tiruan: lama kerjanya, jawabannya, dan jumlah panggilannya.
struct Helper { name: &'static str, ms: i64, text: Result<&'static str, i64>, calls: AtomicU16, /** Model yang terakhir diminta. */ model: Mutex<String> }
impl Mate for Helper {
    fn name(&self) -> &'static str { self.name }
    fn ready(&self) -> bool { true }
    fn models(&self) -> Vec<String> { vec!["glm-free".into()] }
    fn answer(&self, model: &str, _: &str, _: &str) -> Result<(String, String), Tired> { *self.model.lock().unwrap() = model.into(); self.calls.fetch_add(1, Ordering::SeqCst); sleep(self.ms); self.text.map(|t| ("m".into(), t.into())).map_err(|rest| Tired { why: "jatah habis".into(), rest }) }
}
fn helper(name: &'static str, ms: i64, text: Result<&'static str, i64>) -> Arc<Helper> { Arc::new(Helper { name, ms, text, calls: AtomicU16::new(0), model: Mutex::default() }) }
const GOOD: &str = r#"{"ideaNumber":3,"brief":"b"}"#;

#[test]
fn semua_ai_gratis_bekerja_pada_saat_yang_sama() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { sleep(300); answer(GOOD) });
    let d = Dir::new(); let mut b = brain(&s, &d); let (x, y) = (helper("OpenCode", 300, Ok(GOOD)), helper("Antigravity", 300, Ok(GOOD)));
    b.mates = vec![x.clone(), y.clone()];
    let _ = b.refresh();
    let began = std::time::Instant::now();
    std::thread::scope(|t| for _ in 0..4 { t.spawn(|| assert_eq!(brief(&b).unwrap().idea_number, 3)); });
    // Berurutan butuh 1.200 ms; bersamaan satu giliran saja.
    assert!(began.elapsed().as_millis() < 900, "{:?}", began.elapsed());
    assert_eq!((x.calls.load(Ordering::SeqCst), y.calls.load(Ordering::SeqCst), asked(&s).len()), (1, 1, 2));
    let ai = b.store.get().ai.clone(); assert_eq!(ai.crew.values().map(|m| m.calls).sum::<i64>(), 4);
}

#[test]
fn ai_yang_habis_jatah_istirahat_dan_diganti_yang_lain() {
    let s = Server::new(|_, _| ok("{}").code(500));
    let d = Dir::new(); let mut b = brain(&s, &d); b.secret = keys(&[]).0.get;
    let (x, y) = (helper("OpenCode", 0, Err(HOUR)), helper("Antigravity", 0, Ok(GOOD)));
    b.mates = vec![x.clone(), y.clone()];
    for _ in 0..3 { assert_eq!(brief(&b).unwrap().idea_number, 3); }
    assert_eq!((x.calls.load(Ordering::SeqCst), y.calls.load(Ordering::SeqCst)), (1, 3), "yang istirahat tidak ditanya lagi");
    assert!(b.store.get().ai.crew["OpenCode"].rest_until > now() + 50 * MINUTE); assert!(!b.thrifty());
    // Semua habis: pekerjaan ditunda, bukan digagalkan.
    b.mates = vec![x.clone(), helper("Antigravity", 0, Err(HOUR))];
    assert_eq!(brief(&b).unwrap_err().kind, Kind::Paused); assert!(!b.available());
}

#[test]
fn claude_memimpin_setelah_openrouter_habis_dan_yang_gratis_tetap_membantu() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { ok(r#"{"error":{"code":429,"message":"free-models-per-day"}}"#).code(429) });
    let d = Dir::new(); let mut b = brain(&s, &d); b.claude = boss(&[GOOD]);
    let x = helper("OpenCode", 0, Ok(GOOD)); b.mates = vec![x.clone()];
    b.store.update(|s| s.ai.blocked_until = now() + HOUR);
    brief(&b).unwrap(); assert_eq!((b.store.get().ai.claude_calls, x.calls.load(Ordering::SeqCst)), (1, 0));
    // Claude tiruan hanya punya satu jawaban; berikutnya dikerjakan yang gratis.
    brief(&b).unwrap(); assert_eq!(x.calls.load(Ordering::SeqCst), 1);
}

#[test]
fn otak_pilihan_dipakai_dan_diganti_atau_ditunggu_bila_tidak_bisa() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) } else if q.body.contains("b/baru") { ok(r#"{"error":{"code":503,"message":"penuh"}}"#).code(503) } else { answer(GOOD) });
    let d = Dir::new(); let mut b = brain(&s, &d); let x = helper("OpenCode", 0, Ok(GOOD)); b.mates = vec![x.clone()];
    // Claude yang dipilih tidak bergantung pada izin cadangan.
    b.store.update(|s| s.company.claude_backup = false); b.claude = boss(&[GOOD]);
    let r = by(&b, "Claude:opus", true).unwrap(); assert_eq!((r.by.as_str(), r.note.as_str()), ("Claude Opus", ""));
    let r = by(&b, "OpenRouter:a/lama:free", false).unwrap(); assert_eq!(r.by, "a/lama:free"); assert_eq!(asked(&s), ["a/lama:free"], "hanya model pilihannya");
    let r = by(&b, "OpenRouter:b/baru:free", false).unwrap(); assert_ne!(r.by, "b/baru:free"); assert!(r.note.starts_with("b/baru:free sedang tidak bisa"), "{}", r.note);
    b.claude = boss(&[]); let e = by(&b, "Claude:opus", true).unwrap_err(); assert_eq!(e.kind, Kind::Paused); assert!(e.text.contains("Claude Opus"));
    assert_eq!(by(&b, "OpenCode", true).unwrap().by, "m (OpenCode)");
    assert_eq!(b.store.get().ai.open_code, ["glm-free"], "daftar modelnya bisa dipilih pemilik"); by(&b, "OpenCode:glm-free", true).unwrap(); assert_eq!(*x.model.lock().unwrap(), "glm-free");
    assert!(by(&b, "Antigravity", false).unwrap().note.contains("belum dipasang")); assert!(b.available(), "satu model bermasalah tidak menghentikan yang lain");
}

#[test]
fn perpustakaan_membaca_panduan_dari_github() {
    use studio::library::*;
    let s = Server::new(|_, q| match q.path.split('?').next().unwrap() {
        "/search/repositories" => ok(json!({"items": [{"full_name": "a/b", "description": "x", "html_url": "https://github.com/a/b", "stargazers_count": 9, "license": {"spdx_id": "NOASSERTION"}}]}).to_string()),
        "/repos/a/b" => ok(r#"{"full_name":"a/b","html_url":"https://github.com/a/b","stargazers_count":9,"license":{"spdx_id":"MIT"}}"#),
        "/repos/a/b/git/trees/HEAD" | "/repos/a/b/git/trees/main" => ok(json!({"tree": [{"type": "blob", "path": "README.md", "size": 9}, {"type": "blob", "path": "skills/gerak cepat/SKILL.md", "size": 9}, {"type": "blob", "path": "skills/lain/SKILL.md", "size": 9}, {"type": "blob", "path": "skills/besar/SKILL.md", "size": 900_000}, {"type": "blob", "path": "x.py", "size": 9}]}).to_string()),
        "/a/b/main/skills/gerak%20cepat/SKILL.md" => ok("Isi [r](references/r.md) [luar](https://x.id/a.md) [naik](../../../../k.md)"),
        "/a/b/main/skills/gerak%20cepat/references/r.md" => ok("Rujukan"),
        "/repos/a/batas" => ok("{}").code(403),
        _ => ok("{}").code(404),
    });
    let l = Library { net: studio::net::Net::new(1), api: s.url.clone(), raw: s.url.clone(), pack: s.url.clone(), index: s.url.clone() };
    let found = l.search("animasi \"3D\" stars:>1").unwrap(); assert_eq!((found.len(), found[0].license.as_str()), (1, "")); assert!(!s.all()[0].path.contains("%3A%3E"), "{}", s.all()[0].path);
    assert_eq!(l.open("https://github.com/a/b").unwrap().files.len(), 2, "hanya SKILL.md yang wajar ukurannya");
    let k = l.open("https://github.com/a/b/tree/main/skills/gerak%20cepat").unwrap(); assert_eq!((k.branch.as_str(), k.title.as_str(), k.license.as_str(), k.files.len()), ("main", "gerak cepat", "MIT", 1));
    let t = l.read(&k, &k.files).unwrap(); assert!(t.contains("Isi") && t.contains("Rujukan")); assert!(!s.all().iter().any(|q| q.path.ends_with("k.md") || q.path.contains("x.id")));
    assert!(l.open("a/tidakada").unwrap_err().text.contains("tidak ditemukan")); 
    for bad in ["https://gitlab.com/a/b", "a", "../x", "https://github.com/a/..", "https://github.com.jahat.id/a/b"] { assert!(place(bad).is_err(), "{bad}") }
}

#[test]
fn repositori_tetap_terpasang_saat_jatah_api_github_habis() {
    use studio::library::*;
    let pack = |files: &[(&str, &str)]| { let mut t = tar::Builder::new(flate2::write::GzEncoder::new(vec![], Default::default())); for (p, x) in files { let mut h = tar::Header::new_gnu(); h.set_size(x.len() as u64); h.set_mode(0o644); t.append_data(&mut h, format!("b-123/{p}"), x.as_bytes()).unwrap(); } t.into_inner().unwrap().finish().unwrap() };
    let full = pack(&[("LICENSE", "MIT License\n\nPermission is hereby granted, free\nof charge, to any person"), ("README.md", "Halo"), ("run.sh", "rm"), ("skills/gerak/SKILL.md", "Isi [r](r.md)"), ("skills/gerak/r.md", "Rujukan"), ("skills/lain/SKILL.md", "Lain")]);
    let cut = full[..full.len() / 2].to_vec();
    let s = Server::new(move |_, q| match q.path.split('?').next().unwrap() {
        "/api/search" => ok(r#"{"skills":[{"source":"a/b","skillId":"gerak","installs":900},{"source":"situs.id","skillId":"x"}]}"#),
        "/a/b/tar.gz/HEAD" => ok(full.clone()), "/a/putus/tar.gz/HEAD" => ok(cut.clone()), "/a/hilang/tar.gz/HEAD" => ok("").code(404),
        _ => ok(r#"{"message":"API rate limit exceeded"}"#).code(403),
    });
    let l = Library { net: studio::net::Net::new(1), api: s.url.clone(), raw: s.url.clone(), pack: s.url.clone(), index: s.url.clone() };
    let found = l.search("gerak").unwrap(); assert_eq!((found.len(), found[0].installs), (1, 900));
    let k = l.open(&found[0].url).unwrap(); assert_eq!((k.id.as_str(), k.license.as_str(), k.files.clone()), ("a/b/skills/gerak", "MIT", vec!["skills/gerak/SKILL.md".to_string()]));
    let t = l.read(&k, &k.files).unwrap(); assert!(t.contains("Isi") && t.contains("Rujukan") && !t.contains("Lain"), "{t}");
    assert_eq!(s.all().iter().filter(|q| q.path.contains("tar.gz")).count(), 2, "sekali untuk daftar, sekali untuk isinya");
    assert_eq!(l.open("https://github.com/a/b?hl=id-ID").unwrap().files.len(), 2);
    assert!(l.open("a/putus").unwrap_err().text.contains("terputus")); assert!(l.open("a/hilang").unwrap_err().text.contains("tidak ditemukan"));
}

#[test]
fn masuk_openrouter_menukar_kode_dengan_kunci() {
    let s = Server::new(|_, _| ok(r#"{"key":"sk-or-baru"}"#)); let d = Dir::new(); let b = brain(&s, &d);
    let page = std::sync::Mutex::new(String::new());
    let key = b.sign_in(&|u| {
        *page.lock().unwrap() = u.into();
        std::thread::spawn(|| for path in ["/favicon.ico", "/callback?code=abc"] { use std::io::*; let mut c = std::net::TcpStream::connect("127.0.0.1:3456").unwrap(); write!(c, "GET {path} HTTP/1.1\r\n\r\n").unwrap(); let _ = c.read_to_string(&mut String::new()); });
    }, &|| false).unwrap();
    assert_eq!(key, "sk-or-baru"); let q = &s.all()[0]; let sent = q.json(); assert_eq!((q.path.as_str(), &sent["code"]), ("/auth/keys", &json!("abc")));
    // Tantangan di alamat harus sidik dari rahasia yang dikirim saat menukar.
    use base64::Engine; use sha2::Digest;
    let want = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(sha2::Sha256::digest(sent["code_verifier"].as_str().unwrap()));
    assert!(page.lock().unwrap().contains(&format!("code_challenge={want}&code_challenge_method=S256")));
}

// ---------------------------------------------------------------- Gudang benda 3D

#[test]
fn gudang_mencari_dua_sumber_dan_hanya_menerima_yang_cocok() {
    let good = studio::mesh::prop(studio::model::Prop::ROKET);
    let webp = { let mut j: Vec<u8> = br#"{"asset":{"version":"2.0"},"extensionsUsed":["EXT_texture_webp"],"meshes":[{}]}"#.to_vec(); while j.len() % 4 != 0 { j.push(b' ') } let mut b = b"glTF\x02\0\0\0".to_vec(); b.extend((20 + j.len() as u32).to_le_bytes()); b.extend((j.len() as u32).to_le_bytes()); b.extend(b"JSON"); b.extend(j); b };
    assert!(String::from_utf8_lossy(&good).contains("meshes"));
    let s = Server::new(move |url, q| match q.path.split('?').next().unwrap() {
        "/api/search" => ok(json!({"results": [
            {"id": "poly/a b", "title": "Rocket ship", "source": "google-poly-glb", "triangles": 900}, {"id": "abo/x", "title": "Rocket", "source": "abo-glb", "triangles": 900},
            {"id": "poly/berat", "title": "Rocket", "source": "google-poly-glb", "triangles": 9_000_000}, {"id": "poly/lain", "title": "Banana", "source": "google-poly-glb", "triangles": 90}]}).to_string()),
        "/api/asset/poly/a%20b" => ok(json!({"title": "Rocket ship", "credit": "\"Rocket ship\" by Budi, CC BY 3.0. Via asset-gate", "credit_needed": true, "needs": [], "glb_url": format!("{url}/r.glb"), "thumbnail": null}).to_string()),
        "/api/v1/assets" => ok(json!({"data": [
            {"id": "1", "title": "Rocket (Space Kit)", "summary": "s", "cdnUrl": format!("{url}/w.glb"), "thumbnailUrl": "", "category": {"slug": "props"}, "license": {"attributionRequired": false}, "stats": {"triangles": 50, "extensionsUsed": []}},
            {"id": "2", "title": "Rocket Base", "cdnUrl": "x", "category": {"slug": "environments"}, "license": {}, "stats": {"triangles": 50}}]}).to_string()),
        _ => ok("tidak ada").code(404),
    });
    let d = Dir::new(); let shelf = Shelf { net: studio::net::Net::new(1), gate: s.url.clone(), assets: s.url.clone(), dir: d.file("gudang") };
    let got = shelf.search("rockets"); assert_eq!(got.iter().map(|f| f.title.as_str()).collect::<Vec<_>>(), ["Rocket", "Rocket ship"], "yang namanya persis lebih dulu");
    assert_eq!(got[1].credit, "\"Rocket ship\" by Budi, CC BY 3.0"); assert!(got[0].credit.is_empty());
    // Isi berkasnya tetap diperiksa walau keterangannya bersih.
    std::fs::create_dir_all(d.file("gudang")).unwrap();
    let put = |f: &studio::shelf::Find, b: &[u8]| std::fs::write(d.file("gudang").join(format!("{}.glb", &hex_sha256(&f.id)[..24])), b).unwrap();
    put(&got[0], &webp); put(&got[1], &good); assert!(shelf.fetch(&got[0]).is_err()); assert!(shelf.fetch(&got[1]).is_ok());
    assert!(shelf.search("the").is_empty());
}

#[test]
fn gemini_melihat_gambar_beserta_keterangannya() {
    let s = Server::new(|_, _| ok(r#"{"steps":[{"type":"model_output","content":[{"type":"text","text":"{\"picks\":[]}"}]}]}"#));
    let g = Gemini::new(keys(&[("gemini.key", "g")]).0.get, &s.url);
    let v = g.look("pilih", &[("Calon 1".into(), b"RIFF\0\0\0\0WEBPxx".to_vec()), ("rusak".into(), vec![1, 2])], &json!({"type": "object"})).unwrap(); assert!(v["picks"].is_array());
    let i = s.all()[0].json()["input"].clone(); assert_eq!(i.as_array().unwrap().len(), 3); assert_eq!((&i[1]["text"], &i[2]["mime_type"]), (&json!("Calon 1"), &json!("image/webp")));
}

// ---------------------------------------------------------------- Gemini dan unduhan

#[test]
fn permintaan_tts_dan_penyebab_gagalnya() {
    let wav = |n: usize| { use base64::Engine; base64::engine::general_purpose::STANDARD.encode(studio::audio::write_wav(&vec![0.3; n])) };
    let s = Server::new(move |_, q| if !q.body.contains("lite") { ok(r#"{"error":{"code":429,"message":"quota"}}"#).code(429) } else { ok(json!({"steps": [{"type": "thought"}, {"type": "model_output", "content": [{"type": "audio", "data": wav(48_000)}]}]}).to_string()) });
    let g = Gemini::new(keys(&[("gemini.key", "g")]).0.get, &s.url); let halo = ["halo".to_string()];
    assert_eq!(g.read(&halo, "Puck", "ceria", VoiceEngine::RINGAN).unwrap()[0].len(), 48_000);
    let all = s.all(); let q = all.last().unwrap(); let b = q.json();
    assert_eq!(b["generation_config"]["speech_config"][0]["voice"], "Puck"); assert_eq!(b["response_format"]["type"], "audio");
    assert_eq!(b["input"][0]["content"][0]["annotations"][0]["style"], "ceria"); assert_eq!(q.headers["x-goog-api-key"], "g"); assert_eq!(q.headers["api-revision"], "2026-05-20");
    let e = g.read(&halo, "Puck", "ceria", VoiceEngine::STUDIO).unwrap_err(); assert_eq!(e.kind, Kind::Later); assert!(e.text.contains("Gemini TTS") && e.text.contains("quota"));
    let bad = Server::new(|_, _| ok(r#"{"error":{"code":400,"message":"blocked"}}"#).code(400));
    assert_eq!(Gemini::new(keys(&[("gemini.key", "g")]).0.get, &bad.url).read(&halo, "Puck", "", VoiceEngine::STUDIO).unwrap_err().kind, Kind::Other, "naskah yang ditolak tidak ditunggu");
}

/// Server Live tiruan. Model pertama kehabisan jatah; model berikutnya menjawab dulu, lalu membaca setelah diingatkan.
#[test]
fn gemini_live_membacakan_tiap_baris_persis() {
    use base64::Engine; use tungstenite::{accept_hdr, handshake::server::Request, protocol::{frame::coding::CloseCode, CloseFrame}, Message};
    let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap(); let url = format!("http://{}", l.local_addr().unwrap());
    let log: Arc<std::sync::Mutex<Vec<Value>>> = Default::default(); let seen = log.clone();
    std::thread::spawn(move || for s in l.incoming().flatten() {
        let mut path = String::new();
        let Ok(mut ws) = accept_hdr(s, |r: &Request, a| { path = r.uri().to_string(); Ok(a) }) else { continue };
        assert!(path.ends_with("BidiGenerateContent?key=k%2Fy"), "{path}");
        while let Ok(m) = ws.read() {
            let Message::Text(t) = m else { break }; let v: Value = serde_json::from_str(&t).unwrap(); seen.lock().unwrap().push(v.clone());
            if let Some(m) = v["setup"]["model"].as_str() {
                if m.contains("2.5") { let _ = ws.close(Some(CloseFrame { code: CloseCode::Error, reason: "You exceeded your current quota".into() })); continue }
                ws.send(Message::binary(json!({"setupComplete": {}}).to_string().into_bytes())).unwrap(); continue
            }
            let ask = v["clientContent"]["turns"][0]["parts"][0]["text"].as_str().unwrap().to_string();
            let said = if ask == "Kok bisa begitu?" { "Pertanyaan bagus, jadi begini penjelasannya" } else { ask.trim_start_matches("Ucapkan persis kalimat ini saja: ") };
            let pcm: Vec<u8> = (0..26_000).flat_map(|i| (if i < 24_000 { ((i as f32 * 0.04).sin() * 9000.0) as i16 } else { 0 }).to_le_bytes()).collect();
            for half in pcm.chunks(24_000) { ws.send(Message::text(json!({"serverContent": {"modelTurn": {"parts": [{"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": base64::engine::general_purpose::STANDARD.encode(half)}}]}}}).to_string())).unwrap(); }
            ws.send(Message::text(json!({"serverContent": {"outputTranscription": {"text": said}}}).to_string())).unwrap();
            ws.send(Message::text(json!({"serverContent": {"turnComplete": true}}).to_string())).unwrap();
        }
    });
    let g = Gemini::new(keys(&[("gemini.key", "k/y")]).0.get, &url); let lines = ["Venus berputar lambat.".to_string(), "Kok bisa begitu?".to_string()];
    let x = g.read(&lines, "Sadaltager", "ceria", VoiceEngine::LIVE).unwrap();
    assert_eq!(x.len(), 2); for c in &x { assert!((c.len() as f32 / 48_000.0 - 1.0).abs() < 0.1, "{}", c.len()) }
    let all = log.lock().unwrap(); assert_eq!(all.len(), 5, "dua setup, lalu tiga ucapan dalam satu sesi");
    assert_eq!(all[1]["setup"]["generationConfig"]["speechConfig"]["voiceConfig"]["prebuiltVoiceConfig"]["voiceName"], "Sadaltager"); assert_eq!(all[1]["setup"]["generationConfig"]["responseModalities"][0], "AUDIO");
}

/// Ponsel yang suaranya selalu 200 hertz, digeser menurut nada yang diminta.
struct Robot;
impl studio::film::Host for Robot {
    fn on(&self, cmd: &str, arg: Value) -> Res<Value> {
        Ok(match cmd { "secret" if arg == "gemini.key" => json!("g"), "say" => { let dir = std::path::PathBuf::from(arg["dir"].as_str().unwrap()); json!(arg["tones"].as_array().unwrap().iter().enumerate().map(|(i, t)| { let f = dir.join(format!("{i}.wav")); std::fs::write(&f, tone(200.0 * t.as_f64().unwrap() as f32)).unwrap(); f.display().to_string() }).collect::<Vec<_>>()) } _ => Value::Null })
    }
}
/// Dua detik bersuara, lalu hening seperti rekaman yang selesai.
fn tone(hz: f32) -> Vec<u8> { studio::audio::write_wav(&(0..104_000).map(|i| if i < 96_000 { (i as f32 / 48_000.0 * hz * std::f32::consts::TAU).sin() * 0.3 } else { 0.0 }).collect::<Vec<_>>()) }

/// TTS pertama membacakan tokoh pria dengan suara wanita; rekaman itu dibuang dan mesin berikutnya yang dipakai. Tanpa jatah, suara ponsel tetap membedakan tokohnya.
#[test]
fn suara_tokoh_yang_tertukar_tidak_dipakai() {
    use base64::Engine; use studio::model::*; let wav = |hz: f32| base64::engine::general_purpose::STANDARD.encode(tone(hz)); let (high, low) = (wav(240.0), wav(110.0)); let empty = Arc::new(std::sync::atomic::AtomicBool::new(false)); let out = empty.clone();
    let s = Server::new(move |_, q| { if out.load(Ordering::SeqCst) { return ok(r#"{"error":{"code":429,"message":"quota"}}"#).code(429) }
        let v: Value = serde_json::from_str(&q.body).unwrap_or_default(); let Some(voice) = v["generation_config"]["speech_config"][0]["voice"].as_str() else { return ok("").code(404) }; let man = studio::voices::sex_of(voice) == Sex::PRIA && v["model"].as_str().unwrap().contains("lite");
        ok(json!({"steps": [{"type": "model_output", "content": [{"type": "audio", "data": if man { &low } else { &high }}]}]}).to_string()) });
    let d = Dir::new(); let app = studio::app::App::open(serde_json::from_value(json!({"files": d.0, "links": {"gemini": s.url}})).unwrap(), Arc::new(Robot));
    let mut t = Tale { people: vec![Hero { name: "Raka".into(), sex: Sex::PRIA, ..Default::default() }, Hero { name: "Dewi".into(), sex: Sex::WANITA, ..Default::default() }], ..Default::default() }; t.settle();
    let text = ["Malam itu sunyi sekali.", "Siapa di sana?", "Ini aku, Dewi.", "Masuklah cepat."].map(String::from); t.chapters = vec![Chapter { lines: text.iter().zip(["", "Raka", "Dewi", "Raka"]).map(|(x, n)| Speech { who: 1, name: n.into(), text: x.clone(), ..Default::default() }).collect(), ..Default::default() }];
    let c = ChannelSettings { voice_engine: VoiceEngine::STUDIO, ..Default::default() }; let hz = |x: &[Vec<f32>]| x.iter().map(|c| studio::audio::pitch(c).unwrap_or(0.0)).collect::<Vec<_>>();
    let x = hz(&app.studio.cast_voices(&text, &c, Some(&t), &d.file("bab.suara")).unwrap().0); assert!(x[0] < 130.0 && x[1] < 130.0 && x[2] > 200.0 && x[3] < 130.0, "{x:?}");
    let asked = s.all().len(); app.studio.cast_voices(&text, &c, Some(&t), &d.file("bab.suara")).unwrap(); assert_eq!(s.all().len(), asked, "rekaman yang lolos dipakai lagi");
    empty.store(true, Ordering::SeqCst); assert_eq!(app.studio.cast_voices(&text, &c, Some(&t), &d.file("lain.suara")).unwrap_err().kind, Kind::Later, "menunggu, bukan satu suara untuk semua");
    let (x, by) = app.studio.cast_voices(&text, &ChannelSettings { voice_spare: VoiceSpare::PONSEL, ..c }, Some(&t), &d.file("lain.suara")).unwrap(); let x = hz(&x); assert_eq!(by, VoiceEngine::PONSEL); assert!(x[1] < 165.0 && x[2] > 200.0 && x[1] == x[3] && (x[0] - x[1]).abs() > 5.0, "{x:?}");
}

/// Sambungan terenkripsi yang gagal dilaporkan sebagai galat biasa, dan kuncinya tidak ikut tertulis.
#[test]
fn gemini_live_terenkripsi_tidak_membocorkan_kunci() {
    let s = Server::new(|_, _| ok("bukan tls"));
    let e = Gemini::new(keys(&[("gemini.key", "RAHASIA")]).0.get, &s.url.replace("http://", "https://")).read(&["halo".into()], "Puck", "", VoiceEngine::LIVE).unwrap_err();
    assert_eq!(e.kind, Kind::Later); assert!(e.text.contains("tidak terhubung") && !e.text.contains("RAHASIA"), "{}", e.text);
}

#[test]
fn ucapan_dicocokkan_dengan_naskah() {
    use studio::live::faithful;
    let l = "Sekali putaran butuh dua ratus empat puluh tiga hari bumi.";
    assert!(faithful(l, " Sekali putaran butuh 243 hari Bumi.", 4.0, None)); assert!(faithful(l, "", 4.0, None));
    assert!(!faithful(l, "Baik, saya siap membantu membacakan naskahnya untuk Anda.", 4.0, None)); assert!(!faithful(l, "", 0.4, None)); assert!(!faithful(l, &format!("{l} Nah, menarik sekali bukan? Venus memang planet yang unik dan penuh kejutan, yuk bahas lagi."), 9.0, None));
    // Berhenti sebelum kata terakhir: ketahuan dari kata penutupnya, atau dari lamanya bila transkripnya sendiri yang tertinggal.
    let l = "Raka membuka pintu tua itu pelan-pelan, lalu melihat ibunya berdiri di halaman sambil tersenyum."; let cut = "Raka membuka pintu tua itu pelan-pelan, lalu melihat ibunya"; let pace = Some(0.065);
    assert!(faithful(l, l, 6.2, pace)); assert!(!faithful(l, cut, 3.9, pace), "kalimat terpotong diterima"); assert!(!faithful(l, cut, 3.9, None)); assert!(!faithful(l, "", 3.9, pace)); assert!(faithful(l, cut, 6.4, pace), "suaranya utuh, transkripnya yang kurang");
    assert!(faithful(l, "Raka membuka pintu tua itu pelan pelan lalu melihat ibunya berdiri di halaman sambil tersenyumm", 6.2, pace));
    use studio::live::{closed, sentences}; assert!(closed(l, l) && closed(l, "") && !closed(l, l.trim_end_matches(" tersenyum.")) && closed("Beratnya dua ratus kilo.", "Beratnya 200 kilo"));  assert_eq!(sentences("Ia diam. Lalu, tanpa menoleh ke belakang, ia pergi jauh."), ["Ia diam. Lalu,", "tanpa menoleh ke belakang,", "ia pergi jauh."]); assert_eq!(sentences("Hanya satu kalimat saja, kan?"), ["Hanya satu kalimat saja, kan?"]);
}

#[test]
fn transkrip_mengunggah_membaca_waktu_kata_lalu_menghapus_berkas() {
    let s = Server::new(|url, q| match q.path.as_str() {
        p if p.starts_with("/upload") => ok("{}").with("X-Goog-Upload-URL", format!("{url}/sesi")),
        "/sesi" => ok(r#"{"file":{"name":"files/abc","uri":"https://g/files/abc"}}"#),
        p if p.ends_with("interactions") => ok(r#"{"steps":[{"type":"model_output","content":[{"type":"text","text":"Halo","annotations":[{"type":"word_info","text":"Halo","start_offset":"0.100s","end_offset":"0.400s"}]}]}]}"#),
        _ => ok("{}"),
    });
    let d = Dir::new(); let f = d.file("a.m4a"); std::fs::write(&f, [1, 2]).unwrap();
    assert_eq!(Gemini::new(keys(&[("gemini.key", "g")]).0.get, &s.url).transcribe(&f, "audio/m4a").unwrap(), [SpokenWord { text: "Halo".into(), start: 0.1, end: 0.4 }]);
    let q = s.all(); assert_eq!((q[3].method.as_str(), q[3].path.as_str()), ("DELETE", "/v1beta/files/abc")); assert!(q[2].body.contains("https://g/files/abc"));
}

#[test]
fn unduhan_terputus_dilanjutkan_dan_bisa_dibatalkan() {
    // Permintaan pertama putus di tengah; berikutnya harus meminta sisanya saja.
    let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap(); let url = format!("http://{}/f", l.local_addr().unwrap());
    let asked = std::thread::spawn(move || {
        use std::io::{Read, Write}; let mut seen = vec![];
        for i in 0..2 {
            let (mut s, _) = l.accept().unwrap(); let mut b = [0; 4096]; let n = s.read(&mut b).unwrap(); seen.push(String::from_utf8_lossy(&b[..n]).to_lowercase());
            if i == 0 { write!(s, "HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\n01234").unwrap() } else { write!(s, "HTTP/1.1 206 X\r\nContent-Length: 5\r\nConnection: close\r\n\r\n56789").unwrap() }
        }
        seen
    });
    let d = Dir::new(); let f = d.file("f"); let net = studio::net::Net::new(1);
    net.download(&url, &f, "uji", &|_| Ok(())).unwrap();
    assert_eq!(std::fs::read_to_string(&f).unwrap(), "0123456789"); assert!(asked.join().unwrap()[1].contains("range: bytes=5-"));
    let s = Server::new(|_, _| ok("x".repeat(100)));
    assert_eq!(net.download(&s.url, &d.file("g"), "uji", &|_| Err(fail("Dibatalkan"))).unwrap_err().text, "Dibatalkan");
}

/// Ponsel tiruan: render pertama gagal, berikutnya berhasil. Mencatat perintah yang diterima.
struct Phone { fails: AtomicU16, asked: std::sync::Mutex<Vec<String>> }
impl studio::film::Host for Phone {
    fn on(&self, cmd: &str, arg: Value) -> Res<Value> {
        self.asked.lock().unwrap().push(cmd.into());
        match cmd {
            "secret" => Ok(if arg == "gemini.key" { json!("g") } else { Value::Null }),
            "page" => { let d = std::path::Path::new(arg["dir"].as_str().unwrap()); assert!(std::fs::read_to_string(d.join("data.js")).unwrap().contains("Satu hari di planet Venus")); assert!(d.join("kit.js").exists() && d.join("film.js").exists()); Ok(json!({"errors": [], "sounds": [{"at": 0.5, "kind": "pop", "gain": 1}], "cost": 20.0, "stills": []})) }
            "film" if !arg["page"].is_null() => { assert!(arg["anime"].is_null()); assert!(arg["shots"].as_array().unwrap().iter().all(|s| s["shot"]["headline"] == ""), "judulnya sudah ada di gambarnya"); Ok(json!({"skipped": []})) }
            "film" => { let reel: studio::anime::Reel = serde_json::from_value(arg["anime"].clone()).unwrap(); let last = reel.scenes.last().unwrap(); assert!((last.start + last.seconds - reel.talk.len() as f32 / 30.0).abs() < 0.1 && reel.scenes.iter().all(|s| !s.views.is_empty() && s.views[0].at == 0.0)); assert!(arg["sound"].text().is_some_and(|f| std::fs::metadata(f).unwrap().len() > 48_000)); if self.fails.try_update(Ordering::SeqCst, Ordering::SeqCst, |n| n.checked_sub(1)).is_ok() { Err(fail("ponsel panas")) } else { Ok(json!({"skipped": []})) } }
            "say" => panic!("suara ponsel tidak boleh dipakai"),
            _ => Ok(Value::Null),
        }
    }
}

#[test]
fn contoh_suara_disimpan_dan_render_ulang_tidak_memakan_jatah() {
    use base64::Engine;
    let d = Dir::new(); let tone: Vec<f32> = (0..48_000 * 40).map(|i| if i < 48_000 * 39 { (i as f32 * 0.0157).sin() * 0.3 } else { 0.0 }).collect();
    let sound = base64::engine::general_purpose::STANDARD.encode(studio::audio::write_wav(&tone));
    let full = Arc::new(std::sync::atomic::AtomicBool::new(false)); let empty = full.clone();
    let s = Server::new(move |_, q| if empty.load(Ordering::SeqCst) && !q.body.contains("lite") { ok(r#"{"error":{"code":429,"message":"quota"}}"#).code(429) } else { ok(json!({"steps": [{"type": "model_output", "content": [{"type": "audio", "data": sound}]}]}).to_string()) });
    let host = Arc::new(Phone { fails: AtomicU16::new(1), asked: Default::default() });
    let app = studio::app::App::open(serde_json::from_value(json!({"files": d.0, "links": {"gemini": s.url}})).unwrap(), host.clone());
    let hear = |voice: &str, engine: &str| app.call("tryVoice", &json!({"platform": "YOUTUBE", "voice": voice, "engine": engine}));
    let a = hear("Kore", "STUDIO").unwrap(); assert_eq!(hear("Kore", "STUDIO").unwrap(), a); assert_eq!(s.all().len(), 1, "contoh kedua kali diputar dari simpanan");
    let wav = studio::audio::read_wav(&std::fs::read(a.as_str().unwrap()).unwrap()).unwrap(); assert!((wav.iter().fold(0f32, |m, v| m.max(v.abs())) - 0.85).abs() < 0.01);
    assert_ne!(hear("Kore", "RINGAN").unwrap(), a); assert_eq!(s.all().len(), 2);
    assert!(hear("../x", "STUDIO").is_err()); assert_eq!(s.all().len(), 2);
    let film = || app.call("sample", &json!({"out": d.file("v.mp4")}));
    let mut c = serde_json::to_value(studio::model::ChannelSettings::default()).unwrap(); c["style"] = json!("ANIME"); app.call("channel", &json!({"platform": "YOUTUBE", "settings": c})).unwrap();
    assert_eq!(film().unwrap_err().text, "ponsel panas"); film().unwrap(); assert_eq!(s.all().len(), 3, "render ulang memakai rekaman yang sama");
    film().unwrap(); assert_eq!(s.all().len(), 4, "video berikutnya direkam baru"); assert!(!d.file("v.suara").exists());
    // Jatah suara penuh habis: contohnya mengaku habis, bukan diam-diam diganti; video turun hanya bila diizinkan.
    full.store(true, Ordering::SeqCst); assert!(hear("Leda", "STUDIO").unwrap_err().text.contains("Jatah Gemini TTS habis"));
    film().unwrap();
    let mut c = serde_json::to_value(studio::model::ChannelSettings::default()).unwrap(); c["voiceSpare"] = json!("TUNGGU");
    app.call("channel", &json!({"platform": "YOUTUBE", "settings": c})).unwrap(); assert_eq!(film().unwrap_err().kind, Kind::Later);
    // Tampilan bawaan: contohnya film gambar Claude yang ikut di aplikasi.
    full.store(false, Ordering::SeqCst); app.call("channel", &json!({"platform": "YOUTUBE", "settings": studio::model::ChannelSettings::default()})).unwrap(); film().unwrap(); assert!(host.asked.lock().unwrap().contains(&"page".to_string()));
}

// ---------------------------------------------------------------- Film buatan Claude

fn story() -> (Script, Vec<studio::reel::Line>) {
    let lines: Vec<String> = ["Lebah minum nektar.", "Madu jadi kental."].map(String::from).into(); let clips: Vec<Vec<f32>> = lines.iter().map(|l| studio::audio::silence(l)).collect();
    let times = studio::film::Studio::timeline(&lines, &clips, false).1; (serde_json::from_value(json!({"title": "Madu", "caption": "", "hashtags": [], "lines": lines})).unwrap(), times)
}
fn paint(d: &Dir, answers: &[&str], tries: Vec<studio::reel::Tried>) -> (Option<(studio::reel::Tried, i64)>, Vec<(String, Option<String>)>) { paint_by(d, answers, tries, None) }
fn paint_by(d: &Dir, answers: &[&str], tries: Vec<studio::reel::Tried>, judged: Option<Vec<String>>) -> (Option<(studio::reel::Tried, i64)>, Vec<(String, Option<String>)>) {
    let (script, times) = story(); let asked = std::cell::RefCell::new(vec![]); let left = std::cell::RefCell::new(answers.iter().map(|a| a.to_string()).collect::<std::collections::VecDeque<_>>()); let tries = std::cell::RefCell::new(std::collections::VecDeque::from(tries));
    let b = studio::reel::Brief { saga: None, solid: false, title: "Madu", about: "", orders: "", learned: "", script: &script, kids: true, photo: None, look: "watercolor", style: "Cat air", frame: studio::model::Frame::TEGAK };
    let r = studio::reel::compose(&|_, _, p, see| { asked.borrow_mut().push((p.to_string(), see.map(String::from))); left.borrow_mut().pop_front().map(|a| (a, 1000)) }, &b, &times, "# Gaya\nPANDUAN-GAYA\n## 1. Essence\nciri utamanya\n", &d.0, "/kerja/j/film",
        &|at| { assert_eq!(at.len(), 4); Ok(tries.borrow_mut().pop_front().unwrap_or_default()) }, &|_| judged.clone(), &|_| ());
    (r, asked.into_inner())
}
#[test]
fn film_3d_meminta_three_js_dan_menulis_perkakasnya() {
    let (script, times) = story(); let d = Dir::new(); let mut asked = String::new(); let told = std::cell::RefCell::new(&mut asked);
    let b = studio::reel::Brief { saga: None, solid: true, title: "Madu", about: "", orders: "", learned: "", script: &script, kids: false, photo: None, look: "claymation", style: "Tanah liat", frame: studio::model::Frame::TEGAK };
    let _ = studio::reel::compose(&|_, system, p, _| { told.borrow_mut().push_str(&format!("{system}\n{p}")); None }, &b, &times, "PANDUAN", &d.0, "/kerja/x", &|_| Ok(Default::default()), &|_| None, &|_| ());
    for want in ["Three.js", "S.fx(nama", "S.person(", "ledakan", "PANDUAN", "Terjemahkan gayanya ke 3D"] { assert!(asked.contains(want), "{want}") } for not in ["{tools}", "{cam}", "Canvas 2D. Kamu", "digambar versi 2D-nya", "cache(); jangan"] { assert!(!asked.contains(not), "{not}") }
    let data = |solid| studio::reel::Data { canvas: (1080, 1920), width: 540, height: 960, lines: &times, talk: &[], photo: false, solid }; let page = || std::fs::read_to_string(d.0.join("index.html")).unwrap();
    studio::reel::write(&d.0, &data(false), None).unwrap(); assert!(!page().contains("three.js") && !d.0.join("ruang.js").exists());
    studio::reel::write(&d.0, &data(true), None).unwrap(); let p = page(); let at = |s: &str| p.find(s).unwrap(); assert!(at("kit.js") < at("three.js") && at("three.js") < at("ruang.js") && at("ruang.js") < at("film.js")); assert!(d.0.join("ruang.js").exists());
}
fn wrong(e: &str) -> studio::reel::Tried { studio::reel::Tried { errors: vec![e.into()], ..Default::default() } }

#[test]
fn film_claude_ditulis_dilihat_lalu_dibetulkan_potongannya_saja() {
    let d = Dir::new(); let still = d.0.join("0.jpg"); image::RgbImage::from_fn(36, 64, |x, y| image::Rgb([(x * 7) as u8, (y * 3) as u8, 90])).save(&still).unwrap();
    let seen = studio::reel::Tried { stills: vec![still.display().to_string()], errors: vec!["scene 1: x is not defined".into()], ..Default::default() };
    let (r, asked) = paint(&d, &["Ini filmnya:\n```js\nscene(0, a);\nscene(1, x);\n```", "<<<LAMA\nscene(1, x);\n===BARU\nscene(1, b);\n>>>\n<<<LAMA\ntidak ada\n===BARU\nz\n>>>"], vec![seen]);
    assert_eq!(r.unwrap().1, 2000); assert_eq!(std::fs::read_to_string(d.0.join("film.js")).unwrap().trim(), "scene(0, a);\nscene(1, b);");
    let (first, see) = &asked[0]; assert!(first.contains("PANDUAN-GAYA") && first.contains("Lebah minum nektar.") && first.contains("at(i, 'kata')") && first.contains("anak-anak") && see.is_none());
    let (second, see) = &asked[1]; assert!(second.contains("x is not defined") && !second.contains("PANDUAN-GAYA"), "perbaikan tidak membayar panduannya lagi"); assert!(see.is_none() && !second.contains(".jpg"), "kode yang rusak tidak perlu dilihat gambarnya");
    assert!(second.contains("scene(1, x);") && !second.contains("scene(0, a);") && second.contains("scene(0) sudah benar"), "adegan yang benar tidak dibayar lagi");
}

#[test]
fn film_yang_lolos_pemeriksa_gratis_hanya_memanggil_claude_sekali() {
    let still = |d: &Dir| { let f = d.0.join("0.jpg"); image::RgbImage::from_fn(36, 64, |x, y| image::Rgb([(x * 7) as u8, (y * 3) as u8, 90])).save(&f).unwrap(); f.display().to_string() }; let code = "```js\nscene(0, a); scene(1, b);\n```";
    let seen = |d: &Dir| studio::reel::Tried { stills: vec![still(d)], ..Default::default() };
    let d = Dir::new(); let (r, asked) = paint_by(&d, &[code], vec![seen(&d)], Some(vec![])); assert_eq!((r.unwrap().1, asked.len()), (1000, 1)); assert!(asked[0].0.contains("GAYA WAJIB: Cat air"));
    // Yang dikeluhkan pemeriksanya sampai ke Claude, bersama gayanya.
    let d = Dir::new(); let (r, asked) = paint_by(&d, &[code, "COCOK"], vec![seen(&d)], Some(vec![format!("{}: baris 1: madunya tidak terlihat", studio::reel::MISS)])); assert!(r.is_some()); assert_eq!(asked.len(), 2); assert!(asked[1].0.contains("madunya tidak terlihat"));
    // Hanya gambar baris yang salah yang ikut, dan Claude tidak pernah dipanggil sekadar untuk melihat.
    let two = |d: &Dir| { let f = still(d); studio::reel::Tried { stills: vec![f.clone(), f.clone(), f.clone(), f], ..Default::default() } }; let split = "```js\nconst A = 1;\nscene(0, a);\nscene(1, b);\n```"; let edit = "<<<LAMA\nscene(1, b);\n===BARU\nscene(1, c);\n>>>";
    let d = Dir::new(); let (r, asked) = paint_by(&d, &[split, edit], vec![two(&d)], Some(vec![format!("{}: baris 1: madunya tidak terlihat", studio::reel::MISS)])); assert!(r.is_some()); let (p, see) = &asked[1];
    assert!(p.contains("/kerja/j/film/salah1.jpg") && p.contains("untuk baris 1.") && p.contains("bergaya Cat air") && p.contains("const A = 1;") && !p.contains("scene(0, a)") && see.is_some(), "{p}"); assert!(std::fs::read_to_string(d.0.join("film.js")).unwrap().contains("scene(0, a);\nscene(1, c);"));
    let d = Dir::new(); let (r, asked) = paint_by(&d, &[code], vec![two(&d)], None); assert!(r.is_some()); assert_eq!(asked.len(), 1, "pemeriksa gratis habis: Claude tidak menggantikannya");
    // Film yang tadinya rusak tetap dilihat pemeriksa gratis setelah bisa dijalankan.
    let d = Dir::new(); let (r, asked) = paint_by(&d, &[split, edit, "COCOK"], vec![wrong("scene 1: rusak"), two(&d)], Some(vec![format!("{}: baris 0: lebahnya terpotong", studio::reel::MISS)])); assert!(r.is_some()); assert!(asked.len() == 3 && asked[2].0.contains("lebahnya terpotong"));
}

#[test]
fn perbaikan_film_hanya_mengirim_adegan_yang_salah() {
    use studio::reel::{excerpt, patch, wrong_scenes, SAMPLE}; let e = |x: &str| vec![x.to_string()];
    assert_eq!(wrong_scenes(&e("scene 2: x"), 4), Some(vec![2])); assert_eq!(wrong_scenes(&[e("at(1): kata \"9\" tidak"), e("tidak nyambung: baris 3: kosong"), e("sound: baris 9 tidak ada")].concat(), 4), Some(vec![1, 3]));
    for x in ["film.js baris 2: Unexpected token", "over: x", "cut 2: x", "at: baris 9 tidak ada"] { assert_eq!(wrong_scenes(&[e("scene 0: y"), e(x)].concat(), 4), None, "{x}") }
    let part = excerpt(SAMPLE, Some(&[2])); assert_eq!(excerpt(SAMPLE, None), SAMPLE); assert!(part.contains("\nscene(2,") && part.contains("function venus(") && !part.contains("\nscene(1,")); println!("contoh: {} -> {} huruf", SAMPLE.len(), part.len());
    // Potongan yang kembar di adegan lain tetap terpasang di adegan yang diperlihatkan.
    let code = "scene(0, () => {\n  a();\n});\nscene(1, () => {\n  a();\n});\n"; let edit = "<<<LAMA\n  a();\n===BARU\n  b();\n>>>"; assert_eq!(patch(code, edit, None).1, 0); assert_eq!(patch(code, edit, Some(&[1])).0, "scene(0, () => {\n  a();\n});\nscene(1, () => {\n  b();\n});\n");
}

#[test]
fn gambar_diperiksa_model_gratis_yang_bisa_melihat() {
    let see = |id: &str, at: i64, eyes: &[&str]| { let mut m = model(id, at, json!({}), &["response_format"]); m["architecture"]["input_modalities"] = json!(eyes); m };
    let list = json!({"data": [see("a/buta:free", 9, &["text"]), see("b/lihat:free", 8, &["text", "image"]), see("c/lihat:free", 7, &["image", "text"])]}).to_string(); let bad = Arc::new(std::sync::atomic::AtomicBool::new(false)); let down = bad.clone();
    let s = Server::new(move |_, q| if q.path.contains("models") { ok(list.clone()) } else if down.load(Ordering::SeqCst) || q.json()["model"] == "b/lihat:free" { answer("tidak tahu") } else { answer("{\"scenes\":[]}") });
    let d = Dir::new(); let b = brain(&s, &d); let png = |n: u8| { let mut v = vec![]; image::RgbImage::from_pixel(2, 2, image::Rgb([n, 0, 0])).write_to(&mut std::io::Cursor::new(&mut v), image::ImageFormat::Png).unwrap(); ("Lembar 1".to_string(), v) };
    assert_eq!(b.look("cek", &[png(1)], &json!({"type": "object"})).unwrap(), json!({"scenes": []})); assert_eq!(asked(&s), ["b/lihat:free", "c/lihat:free"]);
    let sent = s.all().last().unwrap().json(); assert!(sent["messages"][1]["content"][2]["image_url"]["url"].as_str().unwrap().starts_with("data:image/png;base64,"));
    // Pemeriksa gambar yang habis tidak menghentikan tim yang bekerja dengan teks.
    bad.store(true, Ordering::SeqCst); assert!(b.look("cek", &[png(2)], &json!({})).is_err()); assert_eq!(b.store.get().ai.blocked_until, 0);
}

#[test]
fn panduan_gaya_dipangkas_tanpa_membuang_ciri_gambarnya() {
    let g = "# Blueprint\nkepala\n## 1. Essence\ngaris putih\n## 2. Materials & rendering\nkertas biru\n## 7. Sound palette\nbunyi mesin\n## 10. Engine\nberkas\n## 11. Variation space\nragam\n"; let u = studio::looks::useful(g);
    assert!(u.contains("garis putih") && u.contains("kertas biru") && u.contains("kepala")); for x in ["bunyi mesin", "berkas", "ragam"] { assert!(!u.contains(x)) } let e = studio::looks::essence(g); assert!(e.contains("garis putih") && e.contains("kertas biru") && !e.contains("kepala")); assert_eq!(studio::looks::essence("tanpa judul"), "tanpa judul\n".trim_end());
}

#[test]
fn film_claude_yang_rusak_tidak_dipakai_dan_yang_terputus_dilanjutkan() {
    let code = "```js\nscene(0, a); scene(1, b);\n```"; let edit = "<<<LAMA\nscene(1, b);\n===BARU\nscene(1, c);\n>>>";
    let d = Dir::new(); let bad = || wrong("scene 0: rusak"); assert!(paint(&d, &[code, edit, "COCOK"], vec![bad(), bad()]).0.is_none());
    // Perbaikan yang merusak film yang tadinya jalan dibuang.
    let d = Dir::new(); let (r, _) = paint(&d, &[code, edit], vec![wrong("at(1): kata \"x\" tidak diucapkan di baris ini"), bad()]); assert!(r.is_some()); assert!(std::fs::read_to_string(d.0.join("film.js")).unwrap().contains("scene(1, b)"));
    // Jatah habis saat memperbaiki: berikutnya tidak menulis dari awal.
    let d = Dir::new(); assert!(paint(&d, &[code], vec![bad()]).0.is_none()); let (r, asked) = paint(&d, &[edit], vec![bad(), Default::default()]); assert!(r.is_some()); assert!(asked.len() == 1 && asked[0].0.contains("scene 0: rusak"));
    // Kata yang meleset tidak membatalkan filmnya; jawaban tanpa kode membatalkannya.
    assert!(paint(&Dir::new(), &[code, "COCOK"], vec![wrong("at(0): kata \"x\" tidak diucapkan")]).0.is_some()); assert!(paint(&Dir::new(), &["maaf"], vec![]).0.is_none());
}

#[test]
fn panduan_gaya_diunduh_sekali_dari_sumbernya() {
    let s = Server::new(|_, q| if q.path.contains("/styles/cel-anime-80s/STYLE.md") { ok("g".repeat(1200)) } else { ok("").code(404) }); let d = Dir::new(); let net = studio::net::Net::new(1); let read = |x: &str| studio::looks::guide(&net, &s.url, &d.0, x);
    for _ in 0..2 { assert_eq!(read("cel-anime-80s").unwrap().len(), 1200) } assert_eq!(s.all().len(), 1);
    assert!(read("ukiyoe").is_err()); let n = s.all().len(); assert!(read("../rahasia").is_err()); assert_eq!(s.all().len(), n, "nama yang tidak aman tidak pernah diminta");
}

#[test]
fn gaya_baru_di_repo_langsung_masuk_daftar_pilihan() {
    use studio::looks::*; let style = |slug: &str, en: &str| json!({"slug": slug, "en": en, "cat_en": "Cartoons", "uses": ["Komedi", "Anak"]});
    let list = Arc::new(Mutex::new(json!([style("whiteboard", "Whiteboard Explainer"), style("clay-puppet", "Clay Puppet"), style("../jahat", "x")]))); let l = list.clone();
    let s = Server::new(move |_, q| if q.path.ends_with("/catalog.json") { ok(l.lock().unwrap().to_string()) } else { ok("").code(404) }); let d = Dir::new(); let net = studio::net::Net::new(1);
    assert_eq!(catalog(&d.0).all.len(), 99, "daftar bawaan tersedia sebelum internetnya terjangkau");
    assert_eq!(refresh(&net, &s.url, &d.0, 5).unwrap(), ["Clay Puppet"]); let c = catalog(&d.0); assert_eq!(c.all.iter().map(|x| (x.slug.as_str(), x.name.as_str(), x.seen)).collect::<Vec<_>>(), [("clay-puppet", "Clay Puppet", 5), ("whiteboard", "Papan tulis putih", 0)]); assert_eq!((c.at, c.all[0].group.as_str(), c.all[0].auto), (5, "Kartun", true));
    assert!(refresh(&net, &s.url, &d.0, 9).unwrap().is_empty()); assert_eq!(catalog(&d.0).all[0].seen, 5, "tanda barunya tidak diperbarui terus");
    *list.lock().unwrap() = json!({"bentuk": "lain"}); assert!(refresh(&net, &s.url, &d.0, 10).is_err()); assert_eq!(catalog(&d.0).all.len(), 2, "daftar lama tidak hilang");
}

#[test]
fn benda_yang_diucapkan_harus_tampil_pada_katanya() {
    let (mut s, lines) = story(); s.objects = serde_json::from_value(json!([{"name": "lebah pekerja", "find": "", "look": ""}, {"name": "nektar", "find": "", "look": ""}])).unwrap(); let said = |a: &[&str], b: &[&str]| [a, b].map(|x| x.iter().map(|w| w.to_string()).collect::<Vec<_>>());
    let m = studio::reel::missing(&s, &lines, &said(&["Lebah"], &[])); assert_eq!(m.len(), 2, "{m:?}"); assert!(m[0].contains("nektar") && m[0].contains("at(0, 'nektar')") && m[1].contains("baris 1"));
    assert!(studio::reel::missing(&s, &lines, &said(&["Lebah", "nektar."], &["kental."])).is_empty()); assert!(!studio::reel::Tried { errors: m, ..Default::default() }.broken(), "kurang nyambung diperbaiki, bukan dibuang");
}

#[test]
fn ukuran_video_mengikuti_pilihan() {
    use studio::model::Frame::*; assert_eq!([TEGAK, POTRET, KOTAK, LEBAR].map(|f| f.pixels(1080)), [(1080, 1920), (1080, 1350), (1080, 1080), (1920, 1080)]); assert!([TEGAK, POTRET, KOTAK, LEBAR].iter().all(|f| { let (w, h) = f.pixels(540); w % 2 == 0 && h % 2 == 0 }));
}

#[test]
fn bunyi_film_terdengar_dan_tidak_melewati_batas() {
    let all: Vec<studio::foley::Sound> = ["pop", "whoosh", "ding", "thump", "click", "paper", "splash", "rise", "crash", "sparkle", "wind", "step"].iter().map(|k| serde_json::from_value(json!({"at": 0.1, "kind": k, "gain": 1.0})).unwrap()).collect();
    for x in &all { let v = studio::foley::effects(std::slice::from_ref(x), 96_000); let peak = v.iter().fold(0f32, |m, s| m.max(s.abs())); assert!((0.02..1.0).contains(&peak), "{} {peak}", x.kind) }
    assert!(studio::foley::effects(&all, 100).iter().all(|v| *v == 0.0), "bunyi setelah film selesai dilewati");
}

// ---------------------------------------------------------------- Gudang aset pemilik

fn depot(s: &Server, d: &Dir) -> studio::depot::Depot { studio::depot::Depot { net: studio::net::Net::new(1), api: s.url.clone(), raw: format!("{}/raw", s.url), pack: format!("{}/pack", s.url), haven: s.url.clone(), cg: s.url.clone(), dir: d.file("aset") } }
fn png(c: [u8; 4]) -> Vec<u8> { let mut b = std::io::Cursor::new(vec![]); image::RgbaImage::from_pixel(4, 4, image::Rgba(c)).write_to(&mut b, image::ImageFormat::Png).unwrap(); b.into_inner() }
fn zipped(files: &[(&str, Vec<u8>)]) -> Vec<u8> { use std::io::Write; let mut z = zip::ZipWriter::new(std::io::Cursor::new(vec![])); for (n, b) in files { z.start_file(*n, zip::write::SimpleFileOptions::default()).unwrap(); z.write_all(b).unwrap() } z.finish().unwrap().into_inner() }
/// glTF dengan data dan gambar terpisah, seperti yang dibagikan kebanyakan situs aset.
fn loose() -> (Vec<u8>, Vec<u8>) {
    let mut bin = vec![]; for v in [0f32, 0., 0., 1., 0., 0., 0., 1., 0.] { bin.extend(v.to_le_bytes()) }
    (json!({"asset": {"version": "2.0"}, "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"mesh": 0}], "meshes": [{"primitives": [{"attributes": {"POSITION": 0}, "material": 0}]}], "materials": [{"pbrMetallicRoughness": {"baseColorTexture": {"index": 0}}}], "textures": [{"source": 0}], "images": [{"uri": "tex/kayu%20tua.png"}],
        "accessors": [{"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3", "min": [0, 0, 0], "max": [1, 1, 0]}], "bufferViews": [{"buffer": 0, "byteLength": 36}], "buffers": [{"uri": "data.bin", "byteLength": 36}]}).to_string().into_bytes(), bin)
}

#[test]
fn repositori_aset_didaftar_dan_modelnya_diambil_saat_perlu() {
    let glb = studio::mesh::prop(studio::model::Prop::ROKET); let (gltf, bin) = loose();
    let s = Server::new(move |_, q| match q.path.split('?').next().unwrap() {
        "/repos/a/b/git/trees/HEAD" => ok(json!({"tree": [{"type": "blob", "path": "models/WoodenChair.glb", "size": 9}, {"type": "blob", "path": "models/WoodenChair.gltf", "size": 9}, {"type": "blob", "path": "models/Avocado/glTF/scene.gltf", "size": 9}, {"type": "blob", "path": "fx/smoke_01.png", "size": 9}, {"type": "blob", "path": "mat/Brick_Color.jpg", "size": 9}, {"type": "blob", "path": "mat/Brick_NormalGL.jpg", "size": 9}, {"type": "blob", "path": "jalan.sh", "size": 9}]}).to_string()),
        "/repos/a/b" => ok(r#"{"license":{"spdx_id":"MIT"}}"#),
        "/raw/a/b/HEAD/models/WoodenChair.glb" => ok(glb.clone()), "/raw/a/b/HEAD/models/Avocado/glTF/scene.gltf" => ok(gltf.clone()), "/raw/a/b/HEAD/models/Avocado/glTF/data.bin" => ok(bin.clone()),
        "/raw/a/b/HEAD/models/Avocado/glTF/tex/kayu%20tua.png" | "/raw/a/b/HEAD/fx/smoke_01.png" => ok(png([200, 200, 200, 90])), "/raw/a/b/HEAD/mat/Brick_Color.jpg" => ok(png([180, 80, 60, 255])),
        _ => ok("").code(404),
    });
    let d = Dir::new(); let p = depot(&s, &d); let a = p.open("https://github.com/a/b", "untuk video rumah").unwrap();
    assert_eq!((a.models, a.materials, a.particles, a.license.as_str(), a.credit.as_str()), (2, 1, 1, "MIT", "a/b di GitHub (MIT)")); assert!(!s.all().iter().any(|q| q.path.starts_with("/raw")), "isinya belum diunduh");
    let all = [a.clone()]; let f = p.search(&all, "wooden chair"); assert_eq!((f.len(), f[0].title.as_str()), (1, "wooden chair")); assert!(f[0].about.contains("untuk video rumah"));
    assert!(studio::mesh::usable(&p.model(&f[0].id).unwrap())); p.model(&f[0].id).unwrap(); assert_eq!(s.all().iter().filter(|q| q.path.ends_with("Chair.glb")).count(), 1, "diunduh sekali saja");
    // glTF yang terpisah-pisah menjadi satu GLB utuh.
    let one = std::fs::read(p.model(&p.search(&all, "avocado")[0].id).unwrap()).unwrap(); let n = u32::from_le_bytes(one[12..16].try_into().unwrap()) as usize; let j: Value = serde_json::from_slice(&one[20..20 + n]).unwrap();
    assert!(j["images"][0]["uri"].is_null() && j["buffers"][0]["uri"].is_null()); assert_eq!(j["buffers"].as_array().unwrap().len(), 1); assert_eq!(j["images"][0]["mimeType"], "image/png");
    assert!(p.sprite(&all, &["fog", "smoke"]).unwrap().exists()); assert!(p.sprite(&all, &["fire"]).is_none()); assert!(p.material(&all, "Brick").is_some());
    assert!(p.search(&all, "kidney").is_empty()); p.remove(&a.id); assert!(p.model(&f[0].id).is_err()); assert!(d.0.exists());
}

#[test]
fn berkas_zip_halaman_dan_tautan_buntu() {
    let glb = studio::mesh::prop(studio::model::Prop::BUKU); let (gltf, bin) = loose(); let both = zipped(&[("kit/../../jahat.glb", glb.clone()), ("kit/Lampu Meja.gltf", gltf), ("kit/data.bin", bin), ("kit/tex/kayu tua.png", png([1, 2, 3, 255])), ("kit/baca.txt", vec![1])]);
    let zip = both.clone(); let cg = zipped(&[("Wood1_1K-JPG_Color.jpg", png([120, 80, 40, 255])), ("Wood1_1K-JPG_NormalGL.jpg", png([128, 128, 255, 255]))]);
    let s = Server::new(move |_, q| match q.path.as_str() {
        "/unduh/paket.zip" => ok(zip.clone()), "/toko/benda" => ok(r#"<title>Toko Benda</title><a href="/unduh/paket.zip">Unduh</a>"#), "/kosong" => ok("<title>x</title>Masuk dulu"),
        p if p.starts_with("/api/v2/full_json") => ok(r#"{"foundAssets":[{"assetId":"Wood1"}]}"#), p if p.starts_with("/get?file=Wood1") => ok(cg.clone()), _ => ok("").code(403),
    });
    let d = Dir::new(); let p = depot(&s, &d);
    let a = p.open(&format!("{}/toko/benda", s.url), "").unwrap(); assert_eq!((a.title.as_str(), a.models, a.some.clone()), ("Toko Benda", 1, vec!["lampu meja".to_string()])); assert!(!d.file("aset/jahat.glb").exists() && !d.file("jahat.glb").exists());
    assert!(studio::mesh::usable(&p.model(&p.search(&[a], "lampu meja")[0].id).unwrap()));
    for bad in ["/kosong", "/tolak"] { assert!(p.open(&format!("{}{bad}", s.url), "").unwrap_err().text.contains("lewat peramban")) }
    assert!(p.open("ftp://x/y.glb", "").is_err()); assert_eq!(std::fs::read_dir(d.file("aset")).unwrap().count(), 1, "yang gagal tidak meninggalkan sampah");
    // Berkas dari ponsel, dan material gratis yang diambil sekali.
    let f = d.file("pilih"); std::fs::write(&f, &glb).unwrap(); let a = p.import(&f, "Buku Biru.glb", "").unwrap(); assert!(!f.exists()); assert_eq!(a.title, "buku biru"); assert!(p.model(&p.search(&[a], "buku biru")[0].id).is_ok());
    std::fs::write(&f, b"halo").unwrap(); assert!(p.import(&f, "catatan.pdf", "").is_err());
    let m = p.material(&[], "wood").unwrap(); assert!(m.starts_with(&[0xFF, 0xD8])); p.material(&[], "wood").unwrap(); assert_eq!(s.all().iter().filter(|q| q.path.starts_with("/get")).count(), 1);
}

/// Dijalankan sendiri dengan `--ignored`: memastikan situs aslinya masih berbentuk seperti yang dibaca aplikasi.
#[test]
#[ignore]
fn situs_aset_yang_sebenarnya() {
    if let Ok(f) = std::env::var("SSL_CERT_FILE") { studio::net::trust(&std::fs::read_to_string(f).unwrap()) }
    let d = Dir::new(); let p = studio::depot::Depot { net: studio::net::Net::new(1), api: "https://api.github.com".into(), raw: "https://raw.githubusercontent.com".into(), pack: "https://codeload.github.com".into(), haven: "https://api.polyhaven.com".into(), cg: "https://ambientcg.com".into(), dir: d.file("aset") };
    let a = p.open("https://github.com/Papyszoo/CC0-Public-Domain-Models", "").unwrap(); println!("papyszoo {}", a.models); for w in ["rocket", "burger", "barrel"] { let f = p.search(&[a.clone()], w); println!("{w}: {:?}", f.iter().map(|x| &x.title).collect::<Vec<_>>()); let g = p.model(&f[0].id).unwrap(); assert!(studio::mesh::usable(&g)); assert!(p.net.send(studio::net::Req::get(f[0].thumb.clone())).unwrap().body.len() > 500) }
    // Katalognya asli; hanya daftar berkas API GitHub yang ditiru, karena jatahnya kecil.
    let s = Server::new(|_, q| if q.path.contains("/git/trees/") { ok(json!({"tree": [{"type": "blob", "path": "catalog.json", "size": 9}]}).to_string()) } else { ok(r#"{"license":{"spdx_id":"CC0-1.0"}}"#) });
    let q = studio::depot::Depot { api: s.url.clone(), net: studio::net::Net::new(1), raw: p.raw.clone(), pack: p.pack.clone(), haven: p.haven.clone(), cg: p.cg.clone(), dir: d.file("lain") };
    let t = std::time::Instant::now(); let m = q.open("https://github.com/mintdotgg/free-3d-models", "").unwrap(); assert!(m.models > 5000, "{m:?}"); println!("mint {} model, {:?}", m.models, t.elapsed());
    let t = std::time::Instant::now(); let f = q.search(&[m], "coffee machine"); println!("{:?} {:?}", f.iter().map(|x| (&x.title, &x.about)).collect::<Vec<_>>(), t.elapsed()); assert!(studio::mesh::usable(&q.model(&f[0].id).unwrap()));
    let a = p.open("https://polyhaven.com/a/ArmChair_01", "").unwrap(); println!("{a:?}"); let f = p.search(&[a], "arm chair"); let g = p.model(&f[0].id).unwrap(); println!("{} bait", std::fs::metadata(&g).unwrap().len());
    let a = p.open("https://ambientcg.com/view?id=Wood049", ""); println!("{a:?}"); a.unwrap(); println!("{} bait bata", p.material(&[], "brick").unwrap().len());
}

/// Pustaka bawaan yang isinya berkas: TREES=folder berisi daftar berkasnya (`git ls-tree -r --name-only HEAD > nama.txt`) cargo test --test network -- --ignored pustaka_berkas
#[test]
#[ignore]
fn pustaka_berkas_yang_sebenarnya() {
    if let Ok(f) = std::env::var("SSL_CERT_FILE") { studio::net::trust(&std::fs::read_to_string(f).unwrap()) }
    let trees = std::env::var("TREES").unwrap(); let d = Dir::new();
    let s = Server::new(move |_, q| if let Some(n) = q.path.split("/git/trees/").next().filter(|_| q.path.contains("/git/trees/")).and_then(|p| p.rsplit('/').next()) {
        let all: Vec<Value> = std::fs::read_to_string(format!("{trees}/{n}.txt")).unwrap().lines().map(|l| json!({"type": "blob", "path": l, "size": 9})).collect(); ok(json!({"tree": all}).to_string())
    } else { ok(r#"{"license":{"spdx_id":"CC-BY-4.0"}}"#) });
    let q = studio::depot::Depot { api: s.url.clone(), net: studio::net::Net::new(2), raw: "https://raw.githubusercontent.com".into(), pack: String::new(), haven: String::new(), cg: String::new(), dir: d.file("lain") }; let mut bad = vec![];
    for (url, words) in [("PandhuWibowo/asia-3d-assets", vec!["bakso cart", "angkot", "monas", "warung", "gong", "police officer", "becak"]), ("Vuena/free-game-assets-mega-starter-cc0", vec!["fox", "owl"]), ("Vuena/free-low-poly-characters-cc0", vec!["wizard", "astronaut"])] {
        let a = q.open(&format!("https://github.com/{url}"), "").unwrap(); println!("{url}: {} model, {} material, {} partikel", a.models, a.materials, a.particles); let own = [studio::model::Asset { auto: true, ..a }];
        for w in words { match q.search(&own, w).first() { None => bad.push(format!("{w}: tidak ditemukan")), Some(f) => match q.model(&f.id) { Ok(g) => println!("  {w}: {} {} KB", f.title, std::fs::metadata(g).unwrap().len() / 1024), Err(e) => bad.push(format!("{w}: {e}")) } } }
    }
    assert!(bad.is_empty(), "{bad:#?}");
}

#[test]
fn draf_tiktok_masuk_kotak_masuk_tanpa_direct_post() {
    let s = Server::new(|url, q| match q.path.as_str() {
        p if p.starts_with("/v2/oauth") => ok(r#"{"access_token":"T","expires_in":86400}"#),
        p if p.contains("inbox/video/init") => ok(format!(r#"{{"data":{{"publish_id":"d1","upload_url":"{url}/up"}},"error":{{"code":"ok"}}}}"#)),
        "/up" => ok("").code(201),
        p if p.contains("status/fetch") => ok(r#"{"data":{"status":"SEND_TO_USER_INBOX"},"error":{"code":"ok"}}"#),
        p => panic!("tidak boleh memanggil {p}"),
    });
    let tt = TikTok::new(keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "r")]).0, &s.url, 1, shut());
    let out = tt.publish(&post(&Dir::new(), "draft", false), &|| ()).unwrap(); assert_eq!((out.id.as_str(), out.url.as_str()), ("d1", ""));
    assert!(tt.landed("d1").unwrap().is_none(), "belum diterbitkan pemilik");
    let s = Server::new(|_, q| if q.path.starts_with("/v2/oauth") { ok(r#"{"access_token":"T","expires_in":86400}"#) } else { ok(r#"{"error":{"code":"scope_not_authorized","message":"x"}}"#).code(401) });
    let e = TikTok::new(keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "r")]).0, &s.url, 1, shut()).publish(&post(&Dir::new(), "draft", false), &|| panic!("tidak boleh lanjut")).err().unwrap();
    assert!(e.text.contains("video.upload"), "{e}");
}

#[test]
fn halaman_yang_tidak_terdaftar_dicari_dari_tokennya_dan_sebabnya_disebut() {
    let ask = |scopes: &'static str, targets: &'static str, page: &'static str| {
        let s = Server::new(move |_, q| match q.path.as_str() {
            p if p.starts_with("/me/accounts") => ok(r#"{"data":[]}"#),
            p if p.starts_with("/debug_token") => ok(format!(r#"{{"data":{{"scopes":[{scopes}],"granular_scopes":[{{"scope":"pages_show_list"{targets}}},{{"scope":"instagram_basic","target_ids":["99"]}}]}}}}"#)),
            p if p.starts_with("/55") => ok(page), p => panic!("tidak boleh memanggil {p}"),
        });
        Meta::new(keys(&[]).0, &s.url, 1).pages("UT").map_err(|e| e.text)
    };
    let all = r#""pages_show_list","pages_read_engagement","pages_manage_posts""#; let to = r#","target_ids":["55"]"#;
    let got = ask(all, to, r#"{"id":"55","name":"Toko","access_token":"PT","instagram_business_account":{"id":"7","username":"toko"}}"#).unwrap();
    assert_eq!((got.len(), got[0].token.as_str(), got[0].ig_name.as_deref()), (1, "PT", Some("toko")));
    assert!(ask(r#""pages_show_list""#, "", "{}").unwrap_err().contains("pages_read_engagement, pages_manage_posts"));
    assert!(ask(all, to, r#"{"id":"55","name":"Toko"}"#).unwrap_err().contains("business_management"));
    assert!(ask(all, "", "{}").unwrap_err().contains("centang Halamannya"));
}

#[test]
fn jatah_unggah_youtube_habis_berarti_menunggu() {
    for (code, reason, word) in [(400, "uploadLimitExceeded", Some("Fitur lanjutan")), (403, "quotaExceeded", Some("Google Cloud")), (400, "invalidTitle", None)] {
        let s = Server::new(move |_, q| if q.path.starts_with("/upload") { ok(format!(r#"{{"error":{{"code":{code},"message":"tolak","errors":[{{"reason":"{reason}"}}]}}}}"#)).code(code) } else { ok(r#"{"access_token":"A","expires_in":3600}"#) });
        let yt = YouTube::new(keys(&[("yt.client_id", "i"), ("yt.client_secret", "s"), ("yt.refresh", "r")]).0, &s.url, &s.url, studio::model::Platform::YOUTUBE);
        let e = yt.publish(&post(&Dir::new(), "public", false), &|| panic!("belum terunggah")).err().unwrap();
        match word { Some(w) => { assert!(e.kind == Kind::Later); assert!(e.text.contains(w)) } None => assert!(matches!(e.kind, Kind::Refused(_))) }
    }
}

#[test]
fn mp4_dirapikan_untuk_reels_dan_alasan_penolakan_meta_terbaca() {
    let make = |name: &[u8; 4], body: &[u8]| [&(body.len() as u32 + 8).to_be_bytes()[..], name, body].concat();
    let ftyp = make(b"ftyp", b"mp42isom"); let free = make(b"free", &[0; 40]); let mdat = make(b"mdat", b"AAAABBBB");
    let base = (ftyp.len() + free.len() + 8) as u32;
    let stco = make(b"stco", &[0u32, 2, base, base + 4].iter().flat_map(|x| x.to_be_bytes()).collect::<Vec<_>>());
    let trak = make(b"trak", &[make(b"edts", &[0; 8]), make(b"mdia", &make(b"minf", &make(b"stbl", &stco)))].concat());
    let d = Dir::new(); let f = d.file("v.mp4"); std::fs::write(&f, [ftyp, free, mdat, make(b"moov", &trak)].concat()).unwrap();
    studio::mp4::web_ready(&f).unwrap(); let b = std::fs::read(&f).unwrap();
    let find = |n: &[u8]| b.windows(4).position(|w| w == n);
    assert!(find(b"moov") < find(b"mdat") && find(b"edts").is_none());
    let at = find(b"stco").unwrap() + 12; let spot = |i: usize| u32::from_be_bytes(b[at + i * 4..at + 4 + i * 4].try_into().unwrap()) as usize;
    assert_eq!((&b[spot(0)..spot(0) + 4], &b[spot(1)..spot(1) + 4]), (&b"AAAA"[..], &b"BBBB"[..]));
    studio::mp4::web_ready(&f).unwrap(); assert_eq!(std::fs::read(&f).unwrap(), b, "yang sudah rapi tidak disentuh");
    std::fs::write(&f, b"bukan video").unwrap(); studio::mp4::web_ready(&f).unwrap(); assert_eq!(std::fs::read(&f).unwrap(), b"bukan video");

    let s = Server::new(|url, q| if q.path == "/rup" { ok(r#"{"debug_info":{"retriable":false,"type":"ProcessingFailedError","message":"{\"success\":false,\"error\":{\"message\":\"video ditolak\"}}"}}"#).code(400) } else { ok(format!(r#"{{"id":"c1","uri":"{url}/rup"}}"#)) });
    let e = Instagram(meta(&s)).publish(&post(&Dir::new(), "public", false), &|| panic!("belum terbit")).err().unwrap();
    assert!(e.text.contains("video ditolak (ProcessingFailedError)"), "{}", e.text);
}

/// Berkas nyata: MP4_IN=a.mp4 cargo test --test network -- --ignored rapikan_berkas
#[test]
#[ignore]
fn rapikan_berkas() { studio::mp4::web_ready(std::env::var("MP4_IN").unwrap().as_ref()).unwrap() }

// ---------------------------------------------------------------- TikTok tanpa API, gudang, dan saran skill

/// Jendela TikTok yang tidak boleh terbuka.
fn meta_web(ready: Value) -> (Arc<Meta>, Arc<Mutex<Vec<String>>>) {
    let acts = Arc::new(Mutex::new(vec![])); let a = acts.clone();
    let m = Meta::new(keys(&[("ig.web", "1"), ("fb.web", "1"), ("meta.ig_id", "ig"), ("meta.page_id", "pg")]).0, "http://127.0.0.1:9", 1).windowed(move |m, act, v| { a.lock().unwrap().push(format!("{m:?} {act} {}", v["caption"].as_str().unwrap_or("").contains("#dibuatdenganAI"))); Ok(if act == "fill" { ready.clone() } else { json!({"state": "posted"}) }) });
    (Arc::new(m), acts)
}

#[test]
fn instagram_dan_facebook_yang_login_di_aplikasi_terbit_tanpa_api() {
    let d = Dir::new(); let (m, acts) = meta_web(json!({"state": "ready"}));
    for (api, name) in [(&Instagram(m.clone()) as &dyn Social, "INSTAGRAM"), (&Facebook(m.clone()), "FACEBOOK")] {
        acts.lock().unwrap().clear(); assert!(api.connected() && api.unattended() && api.counted());
        let x = api.publish(&post(&d, "public", false), &|| ()).unwrap(); assert!(x.id.starts_with("web-"));
        assert_eq!(*acts.lock().unwrap(), [format!("{name} fill true"), format!("{name} press false")]);
        // Tidak punya nomor asli, jadi angkanya tidak ditanyakan ke Graph API.
        let j = studio::model::Job { remote_id: Some(x.id), ..Default::default() }; assert!(api.metrics(&[&j]).unwrap().is_empty());
    }
    let (m, acts) = meta_web(json!({"state": "check", "note": "minta verifikasi"})); let e = Instagram(m).publish(&post(&d, "public", false), &|| panic!("belum ada yang ditekan")).err().unwrap();
    assert!(matches!(e.kind, Kind::Refused(c) if c == BY_HAND) && acts.lock().unwrap().len() == 1);
}

fn shut() -> Window { Box::new(|_, _| panic!("jalur API tidak membuka jendela TikTok")) }

#[test]
fn tiktok_yang_login_di_aplikasi_terbit_tanpa_api_dan_tidak_pernah_dobel() {
    let run = |fill: Value, press: Result<Value, ()>, privacy: &str| {
        let acts = Arc::new(Mutex::new(Vec::<String>::new())); let (a, b) = (acts.clone(), acts.clone());
        let w: Window = Box::new(move |act, v| { a.lock().unwrap().push(act.into()); if act == "fill" { assert!(v["caption"].as_str().unwrap().contains('#') && v["ai"] == true); Ok(fill.clone()) } else { press.clone().map_err(|_| fail("jendelanya mati")) } });
        let out = TikTok::new(keys(&[("tt.web", "1")]).0, "http://127.0.0.1:9", 1, w).publish(&post(&Dir::new(), privacy, false), &|| b.lock().unwrap().push("commit".into())); let acts = acts.lock().unwrap().clone(); (out, acts)
    };
    let (ok, acts) = run(json!({"state": "ready"}), Ok(json!({"state": "posted"})), "public"); assert!(ok.unwrap().id.starts_with("web-")); assert_eq!(acts, ["fill", "commit", "press"]);
    let hand = |e: studio::base::Fail| matches!(e.kind, Kind::Refused(c) if c == BY_HAND); let stuck = |e: studio::base::Fail| matches!(e.kind, Kind::Refused(c) if c == STUCK);
    let (e, acts) = run(json!({"state": "login", "note": "minta login"}), Err(()), "public"); let e = e.err().unwrap(); assert_eq!(e.text, "minta login"); assert!(hand(e)); assert_eq!(acts, ["fill"], "belum ada yang ditekan");
    let (e, _) = run(json!({"state": "ready"}), Ok(json!({"state": "untouched"})), "public"); assert!(stuck(e.err().unwrap()));
    let (e, acts) = run(json!({"state": "changed", "note": "berubah"}), Err(()), "public"); assert!(stuck(e.err().unwrap()) && acts == ["fill"], "dicoba lagi oleh tim, bukan diserahkan ke pemilik");
    // Setelah Post mungkin tertekan, nasibnya tidak diketahui dan tidak boleh diulang sendiri.
    for press in [Err(()), Ok(json!({"state": "unsure"}))] { let (e, _) = run(json!({"state": "ready"}), press, "public"); assert!(matches!(e.err().unwrap().kind, Kind::Unknown)) }
    let (ok, _) = run(json!({"state": "ready"}), Ok(json!({"state": "posted"})), "draft"); assert!(ok.is_ok(), "akun yang login di aplikasi tidak memakai draf");
}

#[test]
fn katalog_model_di_repositori_terbaca_beserta_fotonya() {
    let glb = studio::mesh::prop(studio::model::Prop::ROKET);
    let s = Server::new(move |url, q| match q.path.split('?').next().unwrap() {
        "/repos/a/b/git/trees/HEAD" => { let all = ["package.json", "data/katalog.json", "models/Red Robot.glb", "models/Red Robot_thumbnail.png", "fx/smoke_01.png"].map(|p| json!({"type": "blob", "path": p, "size": 9})); ok(json!({"tree": all}).to_string()) }
        "/repos/a/b" => ok(r#"{"license":{"spdx_id":"CC0-1.0"}}"#), "/raw/a/b/HEAD/package.json" => panic!("bukan katalog"),
        "/raw/a/b/HEAD/data/katalog.json" => ok(json!({"models": [
            {"slug": "coffee-machine", "name": "Coffee Machine", "glbUrl": "https://cdn.contoh/x", "glbBytes": 900, "imageUrl": "https://cdn.contoh/x.webp", "description": "A shiny espresso machine with two cups"},
            {"id": 7, "name": "Dompet", "model_file_url": "https://cdn.contoh/dompet.glb", "license": "CC-BY-NC"}, {"name": "tanpa berkas"}, {"name": "tidak aman", "glb": "http://cdn.contoh/y.glb"}]}).to_string()),
        "/raw/a/b/HEAD/models/Red%20Robot.glb" => { let _ = url; ok(glb.clone()) }
        _ => ok("").code(404),
    });
    let d = Dir::new(); let p = depot(&s, &d); let a = p.open("https://github.com/a/b", "").unwrap(); assert_eq!((a.models, a.particles, a.materials), (2, 1, 0), "foto robot bukan bahan, dan yang lisensinya terbatas dilewati");
    let own = studio::model::Asset { auto: true, ..a.clone() }; let f = p.search(&[own.clone()], "coffee machine"); assert_eq!((f.len(), f[0].about.as_str(), f[0].thumb.as_str()), (1, "A shiny espresso machine with two cups", "https://cdn.contoh/x.webp"));
    let r = p.search(&[own.clone()], "red robot"); assert!(r[0].thumb.ends_with("/models/Red%20Robot_thumbnail.png"), "{}", r[0].thumb); p.model(&r[0].id).unwrap();
    // Mendaftar ulang tidak membuang model yang sudah diunduh dan tidak mengganti namanya di gudang.
    let new = p.renew(&own).unwrap(); assert!(new.id == a.id && new.auto); p.model(&r[0].id).unwrap(); assert_eq!(s.all().iter().filter(|q| q.path.ends_with("Robot.glb")).count(), 1);
    // Isi pustaka bawaan ikut di dalam aplikasi, jadi terdaftar tanpa jaringan.
    let n = s.all().len(); let big = p.open("https://github.com/Papyszoo/CC0-Public-Domain-Models", "").unwrap(); assert!(big.models > 5000 && big.license == "CC0-1.0", "{}", big.models); assert_eq!(s.all().len(), n);
    let both = [studio::model::Asset { auto: true, ..big }, studio::model::Asset { auto: false, ..a }]; let f = p.search(&both, "robot"); assert_eq!(f[0].title, "red robot", "pilihan pemilik di depan"); assert!(f.len() >= 3 && f[1].thumb.contains("/raw/Papyszoo/"), "{:?}", f.iter().map(|x| (&x.title, &x.thumb)).collect::<Vec<_>>());
}

#[test]
fn model_gudang_yang_rusak_atau_terlalu_berat_ditolak_dan_simpanannya_dibatasi() {
    use studio::mesh::{flaw, pack, unfit};
    let good = studio::mesh::prop(studio::model::Prop::ROKET); assert_eq!(unfit(&good), None);
    assert!(flaw(&good[..good.len() / 2]).is_some(), "terpotong"); assert!(flaw(b"version https://git-lfs.github.com/spec/v1").is_some());
    let shape = |count: u64, long: u64, more: &str| pack(&format!(r#"{{"asset":{{"version":"2.0"}},"buffers":[{{"byteLength":{long}}}],"bufferViews":[{{"buffer":0,"byteLength":{long}}}],"accessors":[{{"bufferView":0,"componentType":5126,"type":"VEC3","count":{count}}}],"meshes":[{{"primitives":[{{"attributes":{{"POSITION":0}}}}]}}]{more}}}"#), &vec![0u8; long as usize]);
    assert_eq!(unfit(&shape(3, 36, "")), None); assert_eq!(flaw(&shape(300, 36, "")), Some("datanya terpotong"));
    assert!(unfit(&shape(3, 36, r#","images":[{"uri":"kayu.png"}]"#)).unwrap().contains("gambarnya"));
    assert!(unfit(&shape(2_400_000, 28_800_000, "")).unwrap().contains("terlalu berat"));
    let glb = good.clone(); let s = Server::new(move |_, q| match q.path.split('?').next().unwrap() {
        "/repos/a/b/git/trees/HEAD" => { let all = ["m/Kursi.glb", "m/Kursi_lod1.glb", "m/Kursi_far.glb", "m/Meja_lod2.glb", "m/Rusak.glb"].map(|p| json!({"type": "blob", "path": p, "size": 9})); ok(json!({"tree": all}).to_string()) }
        "/repos/a/b" => ok(r#"{"license":{"spdx_id":"CC-BY-4.0"}}"#), "/raw/a/b/HEAD/m/Rusak.glb" => ok(glb[..900].to_vec()), x if x.ends_with(".glb") => ok(glb.clone()), _ => ok("").code(404),
    });
    let d = Dir::new(); let p = depot(&s, &d); let a = p.open("https://github.com/a/b", "").unwrap(); assert_eq!(a.models, 3, "versi kasar yang punya versi utuh dilewati: {:?}", a.some);
    let own = [studio::model::Asset { auto: true, ..a }]; let id = |w: &str| p.search(&own, w)[0].id.clone();
    assert!(p.model(&id("rusak")).is_err()); let one = p.model(&id("kursi")).unwrap(); let two = p.model(&id("meja lod")).unwrap();
    let old = std::time::SystemTime::now() - std::time::Duration::from_secs(9000); std::fs::File::options().append(true).open(&one).unwrap().set_modified(old).unwrap();
    p.trim(std::fs::metadata(&two).unwrap().len()); assert!(!one.exists() && two.exists(), "yang lama tidak dipakai dibuang lebih dulu"); assert!(p.model(&id("kursi")).is_ok(), "diunduh lagi saat perlu");
}

#[test]
fn gambar_benda_2d_dicari_menurut_nama_dan_disimpan() {
    use studio::icons::{near, Icons};
    assert_eq!(near("rockets", "rocket"), Some(0)); assert_eq!(near("rocket", "sprocket"), None); assert!(near("honey jar", "jar") < near("honey jar", "olive-jar")); assert_eq!(near("shark", "person-shark"), None); assert_eq!(near("", "x"), None);
    let svg = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 10 10'><circle cx='5' cy='5' r='4' fill='red'/><path d='M1 1h4v4z' fill='blue'/></svg>";
    let s = Server::new(move |_, q| match q.path.split('?').next().unwrap() { "/search" => ok(r#"{"icons":["twemoji:jar","noto:honey-pot","fluent-emoji-flat:honey-pot","noto:pot","jahat:pot","twemoji:../pot"]}"#), "/noto/honey-pot.svg" | "/twemoji/jar.svg" => ok(svg), _ => ok("x").code(404) });
    let d = Dir::new(); let i = Icons { net: studio::net::Net::new(1), home: s.url.clone(), dir: d.file("gambar") };
    assert_eq!(i.find("honey pot", true).unwrap(), (svg.to_string(), String::new())); assert!(i.find("tea pot", true).is_none()); assert_eq!(i.find("jar", true).unwrap().1, "Twemoji (CC BY 4.0)");
    assert!(i.again("Honey Pot").is_none()); i.keep("honey pot", svg, "Oleh A"); assert_eq!(i.again("Honey Pot").unwrap(), (svg.to_string(), "Oleh A".into())); i.keep("honey pot", svg, ""); assert_eq!(i.again("honey pot").unwrap().1, ""); i.forget("honey pot"); assert!(i.again("honey pot").is_none());
}

#[test]
fn shorts_yang_naik_diurutkan_menurut_kecepatan_tonton() {
    let ago = |h: i64| utc(now() - h * HOUR);
    let (a, b) = (ago(2), ago(40));
    let s = Server::new(move |_, q| if q.path.contains("/search") { ok(if q.path.contains("&q=") || q.path.contains("?q=") { r#"{"items":[{"id":{"videoId":"tua"}},{"id":{"videoId":"baru"}},{"id":{"videoId":"sepi"}}]}"# } else { r#"{"items":[{"id":{"videoId":"baru"}}]}"# }) }
        else if q.path.contains("/videos") { ok(json!({"items": [
            {"id": "tua", "snippet": {"title": "Lama ramai", "publishedAt": b}, "statistics": {"viewCount": "40000"}}, {"id": "baru", "snippet": {"title": "Baru meledak", "publishedAt": a}, "statistics": {"viewCount": "20000"}},
            {"id": "sepi", "snippet": {"title": "Sepi", "publishedAt": a}, "statistics": {"viewCount": "3"}}]}).to_string()) }
        else { ok(r#"{"access_token":"A","expires_in":3600}"#) });
    let yt = YouTube::new(keys(&[("yt.client_id", "i"), ("yt.client_secret", "s"), ("yt.refresh", "r")]).0, &s.url, &s.url, studio::model::Platform::YOUTUBE);
    let got = yt.rising("ID", "id", "Fakta unik dan sains sehari-hari yang bikin penasaran").unwrap();
    assert_eq!(got.iter().map(|h| (h.title.as_str(), h.rate, h.origin.as_str())).collect::<Vec<_>>(), [("Baru meledak", 10_000, "Shorts sebidang"), ("Lama ramai", 1000, "Shorts sebidang")]);
    let asks: Vec<String> = s.all().into_iter().filter(|q| q.path.contains("/search")).map(|q| q.path).collect(); assert_eq!(asks.len(), 2, "dua pencarian saja supaya jatahnya cukup");
    assert!(asks[0].contains("order=viewCount") && asks[0].contains("videoDuration=short") && asks[0].contains("publishedAfter=20") && asks[0].contains("fakta"), "{}", asks[0]);
}

#[test]
fn video_meta_yang_terhapus_tidak_menggagalkan_angka_lainnya() {
    let s = Server::new(|_, q| if q.path.starts_with("/hilang") { ok(r#"{"error":{"code":100,"error_subcode":33,"message":"Unsupported get request. Object with ID 'hilang' does not exist, cannot be loaded due to missing permissions"}}"#).code(400) }
        else if q.path.starts_with("/tolak") { ok(r#"{"error":{"code":190,"message":"token kedaluwarsa"}}"#).code(400) } else { ok(r#"{"views":7,"data":[{"name":"views","values":[{"value":7}]}]}"#) });
    let job = |id: &str| studio::model::Job { remote_id: Some(id.into()), ..Default::default() }; let (a, b, c) = (job("ada"), job("hilang"), job("tolak"));
    for api in [&Instagram(meta(&s)) as &dyn Social, &Facebook(meta(&s))] {
        let got = api.metrics(&[&a, &b]).unwrap(); assert_eq!((got.len(), got["ada"].views, api.exact()), (1, 7, true)); assert!(api.metrics(&[&a, &c]).is_err(), "token mati bukan video terhapus");
    }
}

/// Dijalankan sendiri: sumber tren Google yang sungguhan.
#[test] #[ignore]
fn google_trends_sungguhan() {
    let t = studio::social::trends(&studio::net::Net::new(2), &YouTube::new(keys(&[]).0, "http://127.0.0.1:1", "http://127.0.0.1:1", studio::model::Platform::YOUTUBE), "https://trends.google.com/trending/rss", "ID", "id", "sains");
    for h in &t.hot { println!("{} | {} | {} | {}", h.title, h.views, utc(h.at), h.news) } println!("{}", t.trouble); assert!(t.hot.len() > 5 && t.hot.iter().all(|h| h.at > now() - 3 * DAY));
}

#[test]
fn akun_contoh_youtube_dari_umpan_terbuka_dan_instagram_dari_jalur_resmi() {
    let id = "UCX6OQ3DkcsbYNE6H8uQQuVA"; let entry = |n: i64| format!("<entry><yt:videoId>v{n}</yt:videoId><title>Judul &amp; {n}</title><published>2026-01-01T00:00:00+00:00</published><media:statistics views=\"{}\"/></entry>", n * 1000);
    let s = Server::new(move |_, q| match q.path.as_str() {
        "/@ramai" => ok(format!(r#"<html><link rel="canonical" href="https://www.youtube.com/channel/{id}"></html>"#)),
        p if p.contains("playlist_id=UUPS") => ok("tidak ada").code(404),
        p if p.contains("playlist_id=UULP") => ok(format!("<feed><author><name>Si Ramai</name></author>{}{}{}</feed>", entry(1), entry(2), entry(3))),
        p if p.contains("business_discovery") => if p.contains("pribadi") { ok(r#"{"error":{"code":110,"message":"Invalid user id"}}"#).code(400) } else { ok(r#"{"business_discovery":{"media":{"data":[{"media_product_type":"REELS","view_count":900,"caption":"Halo\ndunia","permalink":"https://www.instagram.com/reel/a/","timestamp":"2026-01-01T00:00:00+0000"},{"media_product_type":"FEED","like_count":3}]}}}"#) },
        _ => ok("<html></html>"),
    });
    let net = studio::net::Net::new(1); let read = |l: &str| studio::rival::videos(&net, &Instagram(meta(&s)), &s.url, l);
    let (name, all) = read("https://youtube.com/@ramai").unwrap(); assert_eq!((name.as_str(), all.len(), all[2].views, all[2].title.as_str(), all[2].url.as_str()), ("Si Ramai", 3, 3000, "Judul & 3", "https://www.youtube.com/shorts/v3")); assert!(all[0].at > 0);
    assert!(read("https://youtube.com/@hilang").err().unwrap().text.contains("tidak ditemukan"));
    let (_, ig) = read("https://www.instagram.com/ramai").unwrap(); assert_eq!((ig.len(), ig[0].views, ig[0].title.as_str()), (1, 900, "Halo"));
    for l in ["https://www.instagram.com/pribadi", "https://www.tiktok.com/@a"] { assert!(matches!(read(l).err().unwrap().kind, Kind::Refused(c) if c == studio::rival::WINDOW), "{l}") }
}

/// Dijalankan sendiri: umpan YouTube yang sungguhan.
#[test] #[ignore]
fn akun_contoh_sungguhan() {
    let s = Server::new(|_, _| ok("{}")); let (name, all) = studio::rival::videos(&studio::net::Net::new(2), &Instagram(meta(&s)), "https://www.youtube.com", "https://www.youtube.com/@kokbisa").unwrap();
    println!("{name}"); for h in &all { println!("{} | {} | {}", h.views, h.title, h.url) } assert!(all.len() >= 3);
}

/// Codex asli di Linux mini, dengan server tiruan di CODEX_URL dan .../gagal. NATIVES berisi libproot.so untuk komputer ini.
#[test] #[ignore]
fn codex_sungguhan() {
    use studio::workshop::{Need, Workshop}; use studio::sandbox::Sandbox; use std::os::unix::fs::PermissionsExt;
    if let Ok(f) = std::env::var("SSL_CERT_FILE") { studio::net::trust(&std::fs::read_to_string(f).unwrap()) }
    let var = |n: &str| std::env::var(n).unwrap(); let files = std::path::PathBuf::from(var("FILES")); let home = files.join("bengkel");
    let store = Arc::new(Store::open(files.join("s.json"), Arc::new(now), Box::new(|| ())));
    store.update(|s| s.channels[0].settings.enabled = true);
    let open = || Workshop::new(Sandbox::new(&files, var("NATIVES").into(), false, Box::new(|| vec!["1.1.1.1".into()])), store.clone(), Box::new(|| ()));
    let w = Arc::new(open()); w.set_up(Need::CODEX); let s = w.state(); assert!(s.codex, "{:?}", s.error); assert_eq!(s.gpt_in, Some(false));
    // Kode masuk yang sungguhan muncul, lalu dibatalkan.
    let x = w.clone(); let t = std::thread::spawn(move || x.set_up(Need::CHATGPT));
    let begin = now(); while w.state().login_code.is_none() && now() - begin < 20_000 { std::thread::sleep(std::time::Duration::from_millis(200)) }
    let s = w.state(); println!("masuk: {:?} kode {:?} galat {:?}", s.login_page, s.login_code.map(|c| c.len()), s.error); w.cancel(); t.join().unwrap();
    // Selanjutnya Codex yang sama diarahkan ke server tiruan.
    let bin = home.join("linux/opt/codex/bin"); if !bin.join("asli").exists() { std::fs::rename(bin.join("codex"), bin.join("asli")).unwrap() }
    let aim = |url: &str| { std::fs::write(bin.join("codex"), format!("#!/bin/sh\nif [ \"$1\" = exec ]; then shift; exec /opt/codex/bin/asli exec -c 'model_providers.uji={{name=\"uji\",base_url=\"{url}\",wire_api=\"responses\"}}' -c 'model_provider=\"uji\"' \"$@\"; fi\necho Logged in\n")).unwrap(); std::fs::set_permissions(bin.join("codex"), std::fs::Permissions::from_mode(0o755)).unwrap() };
    aim(&var("CODEX_URL")); let w = open(); assert!(w.refresh_gpt());
    let a = w.answer("gpt", "sys", "halo"); println!("jawab {a:?} {:?}", w.state().error); assert!(a.is_some());
    println!("riset {:?}", w.research("gpt", "sys", "halo").expect("riset"));
    let film = w.models_of("j").join("film"); std::fs::create_dir_all(&film).unwrap(); image::RgbImage::new(40, 40).save(film.join("lembar1.jpg")).unwrap();
    println!("film {:?}", w.create(&Default::default(), "Film", "SISTEM", "lihat /kerja/j/film/lembar1.jpg", Some("/kerja/j/film")).expect("film")); assert_eq!(w.made_by(), "ChatGPT");
    aim(&var("CODEX_GAGAL")); let w = open(); w.refresh_gpt(); assert!(w.answer("gpt", "sys", "halo").is_none());
    println!("galat {:?}", w.state().error); assert!(w.tired(&Default::default()) && !w.ready("gpt"));
}

/// Claude dan ChatGPT tiruan: tiap mesin punya sisa jawabannya sendiri, dan yang dipanggil dicatat.
struct Pair(Mutex<std::collections::HashMap<String, usize>>, Mutex<Vec<String>>);
impl Claude for Pair {
    fn ready(&self, m: &str) -> bool { self.0.lock().unwrap().get(m).is_some_and(|n| *n > 0) }
    fn research(&self, m: &str, _: &str, _: &str) -> Option<String> { self.answer(m, "", "").map(|_| format!("web {m}")) }
    fn answer(&self, m: &str, _: &str, _: &str) -> Option<(String, i64)> { self.1.lock().unwrap().push(m.into()); let mut all = self.0.lock().unwrap(); let n = all.get_mut(m).filter(|n| **n > 0)?; *n -= 1; Some((GOOD.into(), 50)) }
}
fn pair(a: &[(&str, usize)]) -> Arc<Pair> { Arc::new(Pair(Mutex::new(a.iter().map(|(m, n)| (m.to_string(), *n)).collect()), Default::default())) }

#[test]
fn chatgpt_menggantikan_claude_dan_sebaliknya() {
    let s = Server::new(|_, q| if q.path.contains("models") { ok(catalog().to_string()) } else { ok(r#"{"error":{"code":429,"message":"free-models-per-day"}}"#).code(429) });
    let d = Dir::new(); let mut b = brain(&s, &d); b.store.update(|s| s.ai.blocked_until = now() + HOUR);
    // Jatah gratis habis: Claude dulu, lalu ChatGPT begitu Claude tidak bisa.
    b.claude = pair(&[("", 1), ("gpt", 2)]);
    assert_eq!(by(&b, "", false).unwrap().by, "Claude Sonnet"); assert_eq!(by(&b, "", false).unwrap().by, "ChatGPT gpt-6.2-sol");
    let ai = b.store.get().ai.clone(); assert_eq!((ai.claude_calls, ai.gpt_calls, ai.gpt_tokens, ai.last_model.as_str()), (1, 1, 50, "ChatGPT")); assert!(ai.crew.contains_key("ChatGPT"));
    // Yang dipilih pemilik habis: digantikan, atau ditunggu bila ia melarang.
    b.claude = pair(&[("opus", 0), ("gpt", 1)]);
    let r = by(&b, "Claude:opus", false).unwrap(); assert_eq!(r.by, "ChatGPT gpt-6.2-sol"); assert!(r.note.contains("Claude Opus"), "{}", r.note);
    assert_eq!(by(&b, "Claude:opus", true).unwrap_err().kind, Kind::Paused);
    assert_eq!(by(&b, "ChatGPT", true).unwrap_err().kind, Kind::Paused);
    // Pemilik mendahulukan ChatGPT; riset web juga berpindah sendiri.
    b.store.update(|s| s.company.gpt_first = true); let p = pair(&[("", 5), ("gpt", 1)]); b.claude = p.clone();
    assert_eq!(by(&b, "", false).unwrap().by, "ChatGPT gpt-6.2-sol"); assert_eq!(by(&b, "", false).unwrap().by, "Claude Sonnet");
    let web = |b: &FreeBrain| b.research(&Choice::default(), "s", "p").unwrap(); let r = web(&b); assert_eq!((r.value.as_str(), r.by.as_str()), ("web ", "Claude Sonnet"));
    b.claude = pair(&[("gpt", 1)]); assert_eq!(web(&b).value, "web gpt"); assert_eq!(p.1.lock().unwrap().first().map(String::as_str), Some("gpt"));
}

#[test]
fn youtube_mencari_unggahan_yang_nasibnya_tidak_jelas() {
    let find = |items: Value, code: u16| {
        let s = Server::new(move |_, q| match q.path.as_str() {
            "/token" => ok(r#"{"access_token":"T","expires_in":3600}"#),
            p if p.contains("/channels") => ok(r#"{"items":[{"contentDetails":{"relatedPlaylists":{"uploads":"UU1"}}}]}"#),
            _ => ok(items.to_string()).code(code),
        });
        let yt = YouTube::new(keys(&[("yt.client_id", "i"), ("yt.client_secret", "s"), ("yt.refresh", "r")]).0, &s.url, &s.url, studio::model::Platform::YOUTUBE);
        yt.sent(&post(&Dir::new(), "public", false), stamp("2026-12-30T10:00:00Z")).map(|x| x.map(|x| x.id))
    };
    let title = post(&Dir::new(), "public", false).script.title; let item = |id: &str, t: &str, at: &str| json!({"snippet": {"title": t, "publishedAt": at, "resourceId": {"videoId": id}}});
    let all = json!({"items": [item("lain", "Judul lain", "2026-12-30T12:00:00Z"), item("lama", &title, "2026-12-01T10:00:00Z"), item("ini", &title, "2026-12-30T11:00:00Z")]});
    assert_eq!(find(all, 200).unwrap().as_deref(), Some("ini")); assert_eq!(find(json!({"items": []}), 200).unwrap(), None);
    assert_eq!(find(json!({"error": {"code": 404, "message": "x", "errors": [{"reason": "playlistNotFound"}]}}), 404).unwrap(), None); assert!(find(json!({"error": {"code": 500, "message": "x"}}), 500).is_err());
}

// ---------------------------------------------------------------- Cerita film

/// Ponsel tiruan yang filmnya berisi gambar buatan; mencatat rangkaian yang diminta.
struct Cinema(Mutex<Vec<(String, Value)>>);
impl studio::film::Host for Cinema {
    fn on(&self, cmd: &str, arg: Value) -> Res<Value> {
        if cmd != "secret" && cmd != "changed" { self.0.lock().unwrap().push((cmd.into(), arg.clone())) }
        match cmd {
            "secret" => Ok(if arg == "gemini.key" { json!("g") } else { Value::Null }),
            "frames" => {
                let files: Vec<Value> = arg["at"].as_array().unwrap().iter().enumerate().map(|(i, t)| { let f = std::path::Path::new(arg["dir"].as_str().unwrap()).join(format!("bingkai-{i}.jpg")); image::RgbImage::from_pixel(64, 48, image::Rgb([200, (t.as_f64().unwrap() as u32 % 200) as u8, 40])).save(&f).unwrap(); json!(f) }).collect();
                Ok(json!({"seconds": 1600.0, "face": files.iter().map(|_| json!([0.5, 0.4])).collect::<Vec<_>>(), "files": files}))
            }
            "weave" => { assert!(std::fs::metadata(arg["sound"].as_str().unwrap()).unwrap().len() > 48_000); for i in arg["items"].as_array().unwrap() { if let Some(f) = i["image"].as_str() { assert_eq!(image::image_dimensions(f).unwrap(), (1920, 1080)) } } std::fs::write(arg["out"].as_str().unwrap(), "v").unwrap(); Ok(Value::Null) }
            _ => Ok(Value::Null),
        }
    }
}

#[test]
fn film_bebas_dicari_diunduh_ditonton_lalu_dirangkai() {
    use base64::Engine; use studio::company::Crew; use studio::model::*;
    let tone: Vec<f32> = (0..48_000 * 13).map(|i| if i < 48_000 * 12 { (i as f32 * 0.05).sin() * 0.3 } else { 0.0 }).collect(); let sound = base64::engine::general_purpose::STANDARD.encode(studio::audio::write_wav(&tone));
    let film = |id: &str, title: &str, l: &str, topic: &str| json!({"identifier": id, "title": title, "licenseurl": l, "subject": topic, "year": "1940", "downloads": 9});
    let (pd, nc) = ("http://creativecommons.org/publicdomain/mark/1.0/", "http://creativecommons.org/licenses/by-nc/4.0/");
    let s = Server::new(move |_, q| match q.path.as_str() {
        p if p.starts_with("/advancedsearch") => ok(json!({"response": {"docs": [film("gadis", "Gadis Berita", pd, "komedi"), film("nc", "Tidak Komersial", nc, ""), film("buruk", "Kisah Aneh", pd, "exploitation"), film("essex", "Essex Road", pd, "drama")]}}).to_string()),
        "/metadata/gadis" => ok(json!({"metadata": film("gadis", "Gadis Berita", pd, "komedi"), "files": [
            {"name": "besar.mp4", "size": "9000000000", "length": "5400", "height": "1080"}, {"name": "kecil.mp4", "size": "50", "length": "5400", "height": "120"}, {"name": "pas 1.mp4", "size": "500", "length": "5400", "height": "480"}, {"name": "gadis.asr.srt", "size": "9"}]}).to_string()),
        "/metadata/nc" => ok(json!({"metadata": film("nc", "Tidak Komersial", nc, ""), "files": []}).to_string()),
        "/download/gadis/pas%201.mp4" => ok("berkas film").with("Content-Type", "video/mp4".into()),
        "/download/gadis/gadis.asr.srt" => ok("1\n00:00:03,500 --> 00:00:05,000\nHalo <i>semua</i>\n\n2\n00:00:11,000 --> 00:00:12,000\nLari!\n"),
        _ if q.body.contains("frames") => ok(json!({"steps": [{"type": "model_output", "content": [{"type": "text", "text": json!({"frames": (1..=36).map(|n| json!({"number": n, "about": format!("orang berjalan {n}"), "faces": 2, "violent": n == 3, "bare": n == 5})).collect::<Vec<_>>()}).to_string()}]}]}).to_string()),
        _ => ok(json!({"steps": [{"type": "model_output", "content": [{"type": "audio", "data": sound}]}]}).to_string()),
    });
    let d = Dir::new(); let host = Arc::new(Cinema(Default::default()));
    let app = studio::app::App::open(serde_json::from_value(json!({"files": d.0, "links": {"gemini": s.url, "archive": s.url, "songs": s.url}})).unwrap(), host.clone()); let studio = &app.studio;
    let all = studio.movies("").unwrap(); assert_eq!(all.iter().map(|m| m.title.as_str()).collect::<Vec<_>>(), ["Gadis Berita (1940)", "Essex Road (1940)"], "hanya yang boleh dipakai komersial dan pantas"); assert_eq!(all[0].license, "Domain publik");
    studio.movies("gadis berita").unwrap(); assert!(s.all().last().unwrap().path.contains("title"));
    let mut job = Job { id: "f1".into(), kind: JobKind::LONG, frame: Frame::LEBAR, ..Default::default() }; let m = studio.obtain(&job, &Movie { page: format!("{}/details/gadis", "https://archive.org"), uri: "gadis".into(), ..Default::default() }).unwrap();
    assert_eq!(std::fs::read_to_string(m.uri.trim_start_matches("file://")).unwrap(), "berkas film"); assert_eq!(m.seconds, 1600.0); assert!(matches!(studio.obtain(&Job { id: "f2".into(), ..Default::default() }, &Movie { uri: "nc".into(), ..Default::default() }).unwrap_err().kind, Kind::Refused(_)));
    let scenes = studio.scenes(&job, &m).unwrap(); assert_eq!(scenes.len(), studio::movies::points(1600.0).len()); assert!(scenes[0].said == "Halo semua" && scenes[1].said == "Lari!" && scenes[2].violent && scenes[4].bare);
    let n = s.all().len(); studio.scenes(&job, &m).unwrap(); assert_eq!(s.all().len(), n, "film hanya ditonton sekali");
    // Satu bab: komik di baris pertama, lalu potongan film yang berdarah.
    let line = |text: &str, cuts: Vec<f64>, comic: bool| Speech { who: 1, text: text.into(), cuts, grey: !comic, comic, ..Default::default() };
    let part = Chapter { title: "Awal".into(), music: MusicMood::TEGANG, from: 0.0, to: 200.0, lines: vec![line("Seorang wartawan perempuan masuk ke kantor lamanya dan semua orang langsung menoleh kepadanya.", vec![10.0, 26.0], true), line("Ia tidak tahu mantan suaminya sudah menyiapkan rencana besar.", vec![1599.0], false)], ..Default::default() };
    let script = Script { title: "Gadis".into(), caption: String::new(), hashtags: vec![], lines: part.lines.iter().map(|l| l.text.clone()).collect(), shows: vec![], objects: vec![] };
    job.id = "f1-b1".into(); job.script = Some(script); job.tale = Some(Tale { mode: TaleMode::FILM, narrators: vec![], movie: Some(m), chapters: vec![part], comic: true, ..Default::default() });
    let ch = Channel { settings: ChannelSettings { pixels: 1080, ..Default::default() }, ..Default::default() }; let (file, voice) = studio.film(&job, &ch).unwrap(); assert!(file.exists() && voice.contains("Charon"), "{voice}");
    let asked = host.0.lock().unwrap(); let w = &asked.iter().find(|a| a.0 == "weave").unwrap().1; let items = w["items"].as_array().unwrap(); let pages = items.iter().filter(|i| !i["image"].is_null()).count(); assert_eq!(pages, 5, "panelnya muncul satu per satu");
    let long: i64 = items.iter().map(|i| i["ms"].as_i64().unwrap()).sum(); assert!((long - 12_000).abs() < 2_000, "gambarnya sepanjang suaranya: {long}");
    let last = items.last().unwrap(); assert_eq!(last["grey"], true); assert!(last["from"].as_i64().unwrap() + last["ms"].as_i64().unwrap() <= 1_600_000, "tidak melewati akhir film"); assert!(items.iter().filter(|i| i["image"].is_null()).all(|i| i["ms"].as_i64().unwrap() >= 2_000));
    assert!(w["texts"].as_array().unwrap().iter().all(|t| t["text"].as_str().unwrap().split(' ').count() <= 7)); assert_eq!((w["width"].as_i64(), w["height"].as_i64()), (Some(1920), Some(1080)));
    // Baris panjang dibacakan suaranya masing-masing, dan rekaman sementaranya dibersihkan.
    assert!(!std::fs::read_dir(d.0.join("video")).unwrap().flatten().any(|f| f.file_name().to_string_lossy().ends_with(".suara")));
}

#[test]
fn lagu_gratis_diperbarui_dipilih_menurut_suasana_dan_dihemat_unduhannya() {
    use studio::company::Crew; use studio::model::*; use std::sync::atomic::{AtomicUsize, Ordering::SeqCst}; static ROUND: AtomicUsize = AtomicUsize::new(0);
    let by = "http://creativecommons.org/licenses/by/4.0/"; let one = move |t: &str, feel: &str, l: &str| json!({"title": t, "filename": format!("{t}.mp3"), "length": "00:03:20", "feel": feel, "instruments": "Piano", "license": l, "url": "https://tempat.lain/x.mp3"});
    let s = Server::new(move |_, q| match q.path.as_str() {
        "/pieces.json" => { let mut all = vec![one("Gelap Satu", "Dark, Eerie", by), one("Gelap Dua", "Eerie, Unnerving", by), one("Riang", "Bright, Bouncy", by), one("Terlarang", "Eerie", "http://creativecommons.org/licenses/by-nc/4.0/"), json!({"title": "../jahat", "filename": "../jahat.mp3", "length": "00:03:20", "license": by})]; if ROUND.fetch_add(1, SeqCst) > 0 { all.push(one("Lagu Baru", "Bright", by)) } ok(Value::from(all).to_string()) }
        // Rangka MP3 hening; cukup untuk memeriksa unduhan dan pembacaannya.
        p if p.starts_with("/mp3-royaltyfree/") => { let mut f = vec![0xFFu8, 0xFB, 0x90, 0xC4]; f.resize(417, 0); Reply { code: 200, body: f.repeat(if p.contains("Dua") { 40 } else { 4000 }), headers: vec![] } }
        _ => ok("{}"),
    });
    let d = Dir::new(); let app = studio::app::App::open(serde_json::from_value(json!({"files": d.0, "links": {"songs": s.url}})).unwrap(), Arc::new(Cinema(Default::default()))); let studio = &app.studio;
    let all = studio.songs(false).all; assert_eq!(all.iter().map(|x| x.title.as_str()).collect::<Vec<_>>(), ["Gelap Satu", "Gelap Dua", "Riang"], "yang lisensinya melarang penghasilan dan nama berkas berbahaya dibuang"); assert_eq!(all[0].seconds, 200);
    studio.songs(false); assert_eq!(s.all().len(), 1, "sekali sehari saja"); assert!(studio.songs(true).all.iter().any(|x| x.title == "Lagu Baru" && x.seen > 0)); assert!(app.store.get().log.iter().any(|l| l.text.contains("Lagu gratis baru: Lagu Baru")));
    // Hanya bagian yang dibutuhkan yang diunduh, dan yang sudah ada dipakai lagi.
    let f = studio.try_music("Gelap Satu", MusicMood::SANTAI, false).unwrap(); let size = std::fs::metadata(&f).unwrap().len(); assert!(size < 4000 * 417 + 1 && size >= 1_600_000, "{size}"); let n = s.all().len(); studio.try_music("Gelap Satu", MusicMood::SANTAI, false).unwrap(); assert_eq!(s.all().len(), n);
    assert!(studio.try_music("Tidak Ada", MusicMood::SANTAI, false).is_err()); assert!(s.all().iter().all(|q| q.path.starts_with("/pieces") || q.path.starts_with("/mp3-royaltyfree/")));
}

/// Gemini Live yang berhenti di tengah kalimat panjang: barisnya dibacakan per kalimat sampai kata terakhir, dan yang hanya separuh tidak pernah dipakai.
#[test]
fn kalimat_yang_terputus_dibacakan_sampai_selesai() {
    use base64::Engine; use tungstenite::{accept, Message};
    let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap(); let url = format!("http://{}", l.local_addr().unwrap()); let log: Arc<std::sync::Mutex<Vec<String>>> = Default::default(); let seen = log.clone();
    std::thread::spawn(move || for s in l.incoming().flatten() {
        let Ok(mut ws) = accept(s) else { continue };
        while let Ok(Message::Text(t)) = ws.read() {
            let v: Value = serde_json::from_str(&t).unwrap(); if v["setup"].is_object() { ws.send(Message::text(json!({"setupComplete": {}}).to_string())).unwrap(); continue }
            let ask = v["clientContent"]["turns"][0]["parts"][0]["text"].as_str().unwrap().trim_start_matches("Ucapkan persis kalimat ini saja: ").to_string(); seen.lock().unwrap().push(ask.clone());
            let words: Vec<&str> = ask.split(' ').collect(); let said = words[..words.len().min(7)].join(" "); let n = said.chars().count() * 1700; // sekitar 14 huruf per detik
            let pcm: Vec<u8> = (0..n + 3000).flat_map(|i| (if i < n { ((i as f32 * 0.04).sin() * 9000.0) as i16 } else { 0 }).to_le_bytes()).collect();
            ws.send(Message::text(json!({"serverContent": {"modelTurn": {"parts": [{"inlineData": {"data": base64::engine::general_purpose::STANDARD.encode(&pcm)}}]}, "outputTranscription": {"text": said}}}).to_string())).unwrap();
            // Model yang berpikir dulu menutup giliran lebih awal daripada pekerjaannya.
            ws.send(Message::text(json!({"serverContent": {"turnComplete": true, "interactionStatus": "IN_PROGRESS"}}).to_string())).unwrap(); ws.send(Message::text(json!({"serverContent": {"turnComplete": true, "interactionStatus": "IDLE"}}).to_string())).unwrap();
        }
    });
    let g = Gemini::new(keys(&[("gemini.key", "k")]).0.get, &url); let long = "Raka membuka pintu tua itu pelan-pelan, lalu melihat ibunya berdiri di halaman."; let secs = |t: &str| t.chars().count() as f32 / 14.1;
    let x = g.read(&["Malam itu sunyi sekali.".into(), long.into()], "Sadaltager", "tenang", VoiceEngine::LIVE).unwrap(); let got = x[1].len() as f32 / 48_000.0; assert!(got > secs(long) * 0.95, "{got} dari {} detik", secs(long));
    assert_eq!(*log.lock().unwrap(), ["Malam itu sunyi sekali.", long, long, "Raka membuka pintu tua itu pelan-pelan,", "lalu melihat ibunya berdiri di halaman."]);
    // Kalimat yang tidak bisa dipecah dan selalu terputus dianggap gagal, bukan dipakai separuh.
    assert!(g.read(&["Raka akhirnya melihat ibunya berdiri sendirian di halaman rumah yang kosong".into()], "Sadaltager", "tenang", VoiceEngine::LIVE).is_err());
}
