//! Klien asli melawan server tiruan: memeriksa bentuk permintaan yang benar-benar terkirim.
mod common;
use common::*;
use serde_json::{json, Value};
use std::cell::Cell;
use std::sync::atomic::{AtomicU16, Ordering};
use std::sync::Arc;
use studio::base::*;
use studio::brain::{decide, free_models, Brain, Claude, FreeBrain, Mate, Tired};
use studio::company::Brief;
use studio::gemini::{Gemini, SpokenWord};
use studio::model::Script;
use studio::social::*;
use studio::shelf::Shelf;
use studio::store::Store;

fn post(d: &Dir, privacy: &str, ad: bool) -> Post {
    let video = d.file("v.mp4"); std::fs::write(&video, vec![0; 1000]).unwrap();
    Post { video, script: Script { title: "Judul".into(), caption: "Halo".into(), hashtags: vec!["fakta".into(), "#3d".into()], lines: vec!["a".into()], shows: vec![] }, privacy: privacy.into(), ad, ai: true }
}

#[test]
fn youtube_mengunggah_bertahap_dan_melaporkan_privasi_yang_dipaksa() {
    let s = Server::new(|url, q| match q.path.as_str() {
        "/token" => ok(r#"{"access_token":"T","expires_in":3600}"#),
        p if p.starts_with("/upload") => ok("{}").with("Location", format!("{url}/sesi")),
        _ => ok(r#"{"id":"vid","status":{"privacyStatus":"private"}}"#),
    });
    let d = Dir::new(); let committed = Cell::new(false);
    let yt = YouTube::new(keys(&[("yt.client_id", "i"), ("yt.client_secret", "s"), ("yt.refresh", "r")]).0, &s.url, &s.url);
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
    let out = TikTok::new(k, &s.url, 1).publish(&post(&Dir::new(), "public", false), &|| ()).unwrap();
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
    let tt = TikTok::new(keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "r")]).0, &s.url, 1);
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
    TikTok::new(keys(&[("tt.client_key", "k"), ("tt.client_secret", "s"), ("tt.refresh", "r")]).0, &s.url, 1).publish(&p, &|| ()).unwrap();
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
    fn ready(&self) -> bool { !self.0.is_empty() }
    fn research(&self, _: &str, _: &str) -> Option<String> { None }
    fn answer(&self, _: &str, _: &str) -> Option<(String, i64)> { let mut n = self.1.lock().unwrap(); *n += 1; self.0.get(*n - 1).map(|t| (t.to_string(), 900)) }
}
fn boss(a: &[&'static str]) -> Arc<Boss> { Arc::new(Boss(a.to_vec(), Default::default())) }
fn brain(s: &Server, d: &Dir) -> FreeBrain {
    let store = Arc::new(Store::open(d.file("s.json"), Arc::new(now), Box::new(|| ())));
    FreeBrain::new(keys(&[("openrouter.key", "sk-or")]).0.get, store, &s.url, boss(&[]), None)
}
fn asked(s: &Server) -> Vec<String> { s.all().iter().filter(|q| q.path.contains("chat")).map(|q| q.json()["model"].as_str().unwrap().to_string()).collect() }
fn brief(b: &FreeBrain) -> Res<Brief> { decide(b, "sys", "halo", |b: &Brief| ensure(b.idea_number > 0, "nol")) }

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
struct Helper { name: &'static str, ms: i64, text: Result<&'static str, i64>, calls: AtomicU16 }
impl Mate for Helper {
    fn name(&self) -> &'static str { self.name }
    fn ready(&self) -> bool { true }
    fn answer(&self, _: &str, _: &str) -> Result<(String, String), Tired> { self.calls.fetch_add(1, Ordering::SeqCst); sleep(self.ms); self.text.map(|t| ("m".into(), t.into())).map_err(|rest| Tired { why: "jatah habis".into(), rest }) }
}
fn helper(name: &'static str, ms: i64, text: Result<&'static str, i64>) -> Arc<Helper> { Arc::new(Helper { name, ms, text, calls: AtomicU16::new(0) }) }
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
fn suara_gemini_pindah_model_saat_jatah_habis() {
    let s = Server::new(|_, q| if !q.body.contains("lite") { ok(r#"{"error":{"code":429,"message":"quota"}}"#).code(429) } else { ok(r#"{"steps":[{"type":"thought"},{"type":"model_output","content":[{"type":"audio","data":"AQID"}]}]}"#) });
    assert_eq!(Gemini::new(keys(&[("gemini.key", "g")]).0.get, &s.url).speak("halo", "Puck", "ceria").unwrap(), [1, 2, 3]);
    let all = s.all(); let q = all.last().unwrap(); let b = q.json();
    assert_eq!(b["generation_config"]["speech_config"][0]["voice"], "Puck"); assert_eq!(b["response_format"]["type"], "audio");
    assert_eq!(b["input"][0]["content"][0]["annotations"][0]["style"], "ceria"); assert_eq!(q.headers["x-goog-api-key"], "g"); assert_eq!(q.headers["api-revision"], "2026-05-20");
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
