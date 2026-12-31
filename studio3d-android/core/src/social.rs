use crate::base::*;
use crate::brain::Secret;
use crate::model::*;
use crate::net::{encode, query, Net, Req};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::io::{BufRead, BufReader, Write};
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

pub type PutSecret = Arc<dyn Fn(&[(&str, Option<String>)]) + Send + Sync>;
#[derive(Clone)]
pub struct Keys { pub get: Secret, pub put: PutSecret }

pub struct Published { pub id: String, pub url: String, pub note: Option<String> }
/// icon: alamat foto profilnya, kosong bila platformnya tidak memberi.
#[derive(Serialize, Default)]
pub struct Account { pub name: String, pub followers: i64, pub icon: String }
/// Yang tertulis di akunnya: penjelasan dan judul videonya. kids: ditandai platformnya sebagai konten anak.
#[derive(Default)]
pub struct About { pub text: String, pub titles: Vec<String>, pub kids: bool }
/// ad: konten afiliasi berbayar. ai: gambar dan suaranya buatan AI.
pub struct Post { pub video: PathBuf, pub script: Script, pub privacy: String, pub ad: bool, pub ai: bool, /** Dibuat untuk anak; YouTube mewajibkannya dinyatakan. */ pub kids: bool, /** Video panjang, bukan Shorts. */ pub long: bool }
impl Post { fn link(&self, id: &str) -> String { if self.long { format!("https://www.youtube.com/watch?v={id}") } else { format!("https://www.youtube.com/shorts/{id}") } } }

pub trait Social: Send + Sync {
    fn connected(&self) -> bool;
    /// [commit] dipanggil tepat sebelum langkah yang bisa membuat video terbit, supaya unggahan ganda bisa dicegah.
    fn publish(&self, post: &Post, commit: &dyn Fn()) -> Res<Published>;
    fn metrics(&self, jobs: &[&Job]) -> Res<HashMap<String, Metrics>>;
    fn account(&self) -> Res<Account>;
    /// Angka dan profilnya bisa dibaca. TikTok yang hanya login di dalam aplikasi bisa menerbitkan tetapi tidak memberi angka.
    fn counted(&self) -> bool { self.connected() }
    /// Tim menerbitkan sendiri lewat akun yang login di dalam aplikasi, tanpa menunggu pemilik.
    fn unattended(&self) -> bool { false }
    /// Video yang tidak ada di jawaban [Social::metrics] memang sudah tidak ada di platformnya, bukan sekadar tidak terdaftar.
    fn exact(&self) -> bool { false }
    /// Bahan untuk mengenali channel ini untuk siapa; kosong bila platformnya tidak memberi.
    fn about(&self) -> Res<About> { Ok(About::default()) }
    /// Video yang sama yang sudah ada di akunnya sejak [since]; dipakai sebelum mengulang unggahan yang nasibnya tidak jelas.
    fn sent(&self, _post: &Post, _since: i64) -> Res<Option<Published>> { Ok(None) }
    /// Draf [id] yang sudah diterbitkan pemiliknya sendiri di aplikasi platformnya.
    fn landed(&self, _id: &str) -> Res<Option<Published>> { Ok(None) }
}

pub fn full_caption(s: &Script, limit: usize) -> String {
    let tags: Vec<String> = s.hashtags.iter().map(|h| format!("#{}", h.trim().trim_start_matches('#').replace(' ', ""))).collect();
    // Caption yang kepanjangan dipotong di bagian penjelasannya; nama pembuat model dan hashtag wajib utuh.
    let (text, credit) = crate::model::CREDITS.iter().find_map(|c| s.caption.split_once(c).map(|(a, b)| (a.trim(), format!("{c}{b}")))).unwrap_or((s.caption.trim(), String::new()));
    let end = format!("{credit}\n\n{}", tags.join(" "));
    take(format!("{}{end}", take(text, limit.saturating_sub(end.chars().count()))).trim(), limit)
}
fn plain(s: &str) -> String { s.replace(['<', '>'], "") }

#[derive(Default)]
struct Token(Mutex<Option<(String, i64)>>);
impl Token {
    fn fresh(&self) -> Option<String> { self.0.lock().unwrap().as_ref().filter(|t| now() < t.1).map(|t| format!("Bearer {}", t.0)) }
    fn set(&self, t: String, seconds: i64) -> String { let b = format!("Bearer {t}"); *self.0.lock().unwrap() = Some((t, now() + (seconds - 60) * 1000)); b }
    fn clear(&self) { *self.0.lock().unwrap() = None }
}

// ---------------------------------------------------------------- YouTube

#[derive(Serialize, Deserialize, Clone)] #[serde(rename_all = "camelCase")]
pub struct DeviceCode { pub user_code: String, pub url: String, pub device_code: String, pub interval: i64, pub expires_at: i64 }

/// [refresh]: nama kunci tempat izin akunnya disimpan; tiap channel punya sendiri.
pub struct YouTube { net: Net, keys: Keys, api: String, auth: String, refresh: String, token: Token }

impl YouTube {
    pub fn new(keys: Keys, api: &str, auth: &str, p: Platform) -> YouTube { YouTube { net: Net::new(3), keys, api: api.into(), auth: auth.into(), refresh: YouTube::key(p), token: Token::default() } }
    pub fn key(p: Platform) -> String { if p.number == 1 { "yt.refresh".into() } else { format!("yt.refresh.{}", p.number) } }
    fn need(&self, k: &str) -> Res<String> { (self.keys.get)(k).ok_or_else(|| refused("Client ID dan secret YouTube belum diisi")) }

    /// OAuth untuk perangkat: pemilik memasukkan kode di google.com/device, tanpa server perantara.
    pub fn start_login(&self) -> Res<DeviceCode> {
        let id = self.need("yt.client_id")?;
        let r = self.net.send(Req::form(format!("{}/device/code", self.auth), &[("client_id", &id), ("scope", "https://www.googleapis.com/auth/youtube")]))?.json;
        let must = |k: &str| r[k].text().ok_or_else(|| refused("Google tidak mengirim kode login"));
        Ok(DeviceCode {
            user_code: must("user_code")?, url: r["verification_url"].text().unwrap_or("https://www.google.com/device".into()), device_code: must("device_code")?,
            interval: r["interval"].long().max(5), expires_at: now() + r["expires_in"].long() * 1000,
        })
    }

    pub fn await_login(&self, code: &DeviceCode, stop: &dyn Fn() -> bool) -> Res<()> {
        let mut wait = code.interval;
        while now() < code.expires_at {
            for _ in 0..wait * 4 { sleep(250); if stop() { return Err(fail("Dibatalkan")) } }
            let (id, secret) = (self.need("yt.client_id")?, self.need("yt.client_secret")?);
            let r = self.net.raw(Req::form(format!("{}/token", self.auth), &[
                ("client_id", &id), ("client_secret", &secret), ("device_code", &code.device_code), ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
            ]))?.json;
            match r["error"].text().as_deref() {
                None => {
                    let t = r["refresh_token"].text().ok_or_else(|| refused("Google tidak mengirim refresh token"))?;
                    (self.keys.put)(&[(&self.refresh, Some(t))]);
                    self.token.clear();
                    return Ok(());
                }
                Some("authorization_pending") => {}
                Some("slow_down") => wait += 5,
                Some(e) => return Err(refused(format!("Login YouTube gagal: {}", r["error_description"].text().unwrap_or(e.into())))),
            }
        }
        Err(refused("Kode login YouTube sudah kedaluwarsa"))
    }

    fn bearer(&self) -> Res<String> {
        if let Some(t) = self.token.fresh() { return Ok(t) }
        let refresh = (self.keys.get)(&self.refresh).ok_or_else(|| refused("Akun YouTube belum terhubung"))?;
        let (id, secret) = (self.need("yt.client_id")?, self.need("yt.client_secret")?);
        let r = self.net.send(Req::form(format!("{}/token", self.auth), &[("client_id", &id), ("client_secret", &secret), ("grant_type", "refresh_token"), ("refresh_token", &refresh)]))?.json;
        Ok(self.token.set(r["access_token"].text().ok_or_else(|| refused("Token YouTube tidak diterima"))?, r["expires_in"].long()))
    }

    fn get(&self, path: &str, q: &[(&str, &str)]) -> Res<Value> {
        Ok(self.net.send(Req::get(format!("{}/youtube/v3/{path}?{}", self.api, query(q))).header("Authorization", self.bearer()?))?.json)
    }

    /// Shorts tiga hari terakhir yang paling cepat ditonton: yang sebidang dengan [niche], dan yang umum di negaranya.
    /// Daftar "terpopuler" YouTube tidak dipakai karena sejak Juli 2025 isinya hanya musik, film, dan game.
    pub fn rising(&self, country: &str, language: &str, niche: &str) -> Res<Vec<Hot>> {
        let since = utc(now() - 3 * DAY); let mut out: Vec<Hot> = vec![]; let mut why = None;
        let words: Vec<String> = niche.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| w.chars().count() > 3 && !["yang", "untuk", "dari", "dengan", "bikin", "atau", "dalam", "sehari", "hari", "tentang"].contains(w)).take(5).map(String::from).collect();
        for (origin, q) in [("Shorts sebidang", words.join("|")), ("Shorts umum", String::new())] {
            if origin == "Shorts sebidang" && q.is_empty() { continue }
            let mut ask = vec![("part", "id"), ("type", "video"), ("order", "viewCount"), ("videoDuration", "short"), ("publishedAfter", since.as_str()), ("regionCode", country), ("relevanceLanguage", language), ("maxResults", "50")];
            if !q.is_empty() { ask.push(("q", &q)) }
            let found = self.get("search", &ask).and_then(|r| {
                let ids: Vec<String> = r["items"].items().iter().filter_map(|v| v["id"]["videoId"].text()).collect();
                if ids.is_empty() { Ok(Value::Null) } else { self.get("videos", &[("part", "snippet,statistics"), ("id", &ids.join(","))]) }
            });
            match found {
                Err(e) => why = Some(e),
                Ok(r) => for v in r["items"].items() {
                    let (Some(id), Some(title)) = (v["id"].text(), v["snippet"]["title"].text()) else { continue };
                    let (at, views) = (stamp(&v["snippet"]["publishedAt"].text().unwrap_or_default()), v["statistics"]["viewCount"].long()); let url = format!("https://www.youtube.com/shorts/{id}");
                    if at == 0 || views < 500 || out.iter().any(|h| h.url == url) { continue }
                    out.push(Hot { title: take(&title, 110), origin: origin.into(), url, views, rate: views / ((now() - at) / HOUR).max(1), at, ..Default::default() })
                }
            }
        }
        match why { Some(e) if out.is_empty() => Err(e), _ => { out.sort_by_key(|h| -h.rate); Ok(out) } }
    }
}

impl Social for YouTube {
    fn exact(&self) -> bool { true }
    fn connected(&self) -> bool { (self.keys.get)(&self.refresh).is_some() }

    fn publish(&self, post: &Post, commit: &dyn Fn()) -> Res<Published> {
        let s = &post.script;
        let tags: Vec<String> = s.hashtags.iter().take(12).map(|h| take(h.trim_start_matches('#'), 30)).collect();
        let mut body = json!({
            "snippet": {"title": plain(&take(&s.title, 100)), "description": plain(&full_caption(s, 4900)), "categoryId": "24", "tags": tags},
            "status": {"privacyStatus": post.privacy, "selfDeclaredMadeForKids": post.kids},
        });
        if post.ad { body["paidProductPlacementDetails"] = json!({"hasPaidProductPlacement": true}) }
        let part = if post.ad { "snippet,status,paidProductPlacementDetails" } else { "snippet,status" };
        let size = std::fs::metadata(&post.video)?.len();
        let start = self.net.send(
            Req::json(format!("{}/upload/youtube/v3/videos?uploadType=resumable&part={part}", self.api), &body)
                .header("Authorization", self.bearer()?).header("X-Upload-Content-Type", "video/mp4").header("X-Upload-Content-Length", size.to_string()),
        ).map_err(|e| match &e.kind {
            Kind::Refused(c) if c == "uploadLimitExceeded" => later("Jatah unggah harian channel YouTube-mu habis. Supaya jatahnya bertambah, buka YouTube Studio > Setelan > Channel > Kelayakan fitur, lalu aktifkan Fitur lanjutan. Verifikasi nomor HP saja tidak menambah jatah"),
            Kind::Refused(c) if c == "quotaExceeded" || c == "dailyLimitExceeded" => later("Jatah harian proyek Google Cloud-mu habis"),
            _ => e,
        })?;
        let session = start.header("Location").ok_or_else(|| refused("YouTube tidak memberi alamat unggah"))?;
        let bearer = self.bearer()?;
        commit();
        let done = self.net.send(Req::file("PUT", session, &post.video, "video/mp4").header("Authorization", bearer))?.json;
        let id = done["id"].text().ok_or_else(|| unknown("YouTube tidak mengembalikan ID video"))?;
        let note = done["status"]["privacyStatus"].text().filter(|a| *a != post.privacy)
            .map(|a| format!("YouTube menyetel video ini \"{a}\", bukan \"{}\". Proyek API mungkin belum lolos audit.", post.privacy));
        Ok(Published { url: post.link(&id), id, note })
    }

    fn sent(&self, post: &Post, since: i64) -> Res<Option<Published>> {
        let r = self.get("channels", &[("part", "contentDetails"), ("mine", "true")])?;
        let Some(list) = r["items"][0]["contentDetails"]["relatedPlaylists"]["uploads"].text() else { return Ok(None) };
        let all = match self.get("playlistItems", &[("part", "snippet"), ("playlistId", &list), ("maxResults", "50")]) {
            // Channel yang belum punya video belum punya daftarnya.
            Err(e) if matches!(&e.kind, Kind::Refused(c) if c == "playlistNotFound") => return Ok(None),
            r => r?,
        };
        let title = plain(&take(&post.script.title, 100));
        Ok(all["items"].items().iter().map(|v| &v["snippet"]).find(|v| v["title"].text().is_some_and(|t| t.trim() == title.trim()) && v["publishedAt"].text().is_some_and(|t| stamp(&t) >= since))
            .and_then(|v| v["resourceId"]["videoId"].text()).map(|id| Published { url: post.link(&id), id, note: None }))
    }

    fn metrics(&self, jobs: &[&Job]) -> Res<HashMap<String, Metrics>> {
        let ids: Vec<&str> = jobs.iter().filter_map(|j| j.remote_id.as_deref()).collect();
        let mut out = HashMap::new();
        for part in ids.chunks(50) {
            for v in self.get("videos", &[("part", "statistics"), ("id", &part.join(","))])?["items"].items() {
                let s = &v["statistics"];
                if let Some(id) = v["id"].text() { out.insert(id, Metrics { views: s["viewCount"].long(), likes: s["likeCount"].long(), comments: s["commentCount"].long(), shares: 0, at: now() }); }
            }
        }
        Ok(out)
    }

    fn account(&self) -> Res<Account> {
        let r = self.get("channels", &[("part", "snippet,statistics"), ("mine", "true")])?;
        let c = &r["items"][0];
        if c.is_null() { return Err(refused("Akun Google ini belum punya channel YouTube")) }
        Ok(Account { name: c["snippet"]["title"].text().unwrap_or("YouTube".into()), followers: c["statistics"]["subscriberCount"].long(), icon: ["high", "medium", "default"].iter().find_map(|k| c["snippet"]["thumbnails"][*k]["url"].text()).unwrap_or_default() })
    }

    fn about(&self) -> Res<About> {
        let r = self.get("channels", &[("part", "snippet,status,contentDetails,brandingSettings"), ("mine", "true")])?; let c = &r["items"][0];
        let mut out = About { text: format!("{}\n{}", c["snippet"]["description"].text().unwrap_or_default(), c["brandingSettings"]["channel"]["keywords"].text().unwrap_or_default()), titles: vec![], kids: c["status"]["madeForKids"] == true || c["status"]["selfDeclaredMadeForKids"] == true };
        // Channel yang belum punya video tidak punya daftar unggahan; itu bukan kegagalan.
        if let Some(list) = c["contentDetails"]["relatedPlaylists"]["uploads"].text() {
            if let Ok(v) = self.get("playlistItems", &[("part", "snippet"), ("playlistId", &list), ("maxResults", "15")]) { out.titles = v["items"].items().iter().filter_map(|x| x["snippet"]["title"].text()).collect() }
        }
        Ok(out)
    }
}

// ---------------------------------------------------------------- TikTok

/// Jendela satu platform di dalam aplikasi: "fill" memasukkan video dan keterangannya, "press" menekan tombol terbitnya.
pub type Window = Box<dyn Fn(&str, Value) -> Res<Value> + Send + Sync>;
pub struct TikTok { net: Net, keys: Keys, api: String, poll: i64, token: Token, window: Window }
/// Penanda bahwa pemilik sudah login di jendela TikTok. Cookie-nya sendiri tetap di WebView dan tidak pernah dibaca inti ini.
pub const TT_WEB: &str = "tt.web";
/// Kode penolakan: videonya belum terkirim dan perlu tangan pemilik.
pub const BY_HAND: &str = "by_hand";
/// Halamannya belum mau diisi dan belum ada yang ditekan, jadi aman dicoba lagi sendiri.
pub const STUCK: &str = "stuck";
/// Yang diisikan ke halaman unggahnya, dipakai tim maupun jendela yang dibuka pemilik.
pub fn web_post(post: &Post, m: Media) -> Value {
    let mut caption = full_caption(&post.script, if m == Media::FACEBOOK { 4900 } else { 2150 });
    // Halaman web Instagram dan Facebook tidak punya sakelar label AI, jadi keterangannya yang mengatakannya.
    if post.ai && m != Media::TIKTOK { caption.push_str(" #dibuatdenganAI") }
    json!({"video": post.video, "caption": caption, "privacy": post.privacy, "ai": post.ai, "ad": post.ad})
}
/// Penanda login di jendela aplikasi untuk tiap platform. YouTube tidak punya: jalur resminya sudah bisa menerbitkan sendiri.
pub fn web_key(m: Media) -> Option<&'static str> { match m { Media::TIKTOK => Some(TT_WEB), Media::INSTAGRAM => Some("ig.web"), Media::FACEBOOK => Some("fb.web"), _ => None } }
/// ID video yang terbit lewat jendela aplikasi. Platformnya tidak memberi ID aslinya, jadi angkanya tidak bisa ditanyakan.
pub const WEB_ID: &str = "web-";

/// Lewat akun yang login di dalam aplikasi, tanpa API. Apa pun yang tidak dikenali di halamannya berhenti sebelum tombol terbitnya ditekan.
fn post_web(window: &dyn Fn(&str, Value) -> Res<Value>, m: Media, post: &Post, commit: &dyn Fn()) -> Res<Published> {
    // Login dan verifikasi hanya bisa diselesaikan pemilik; sisanya dicoba lagi oleh tim.
    let by_hand = |r: &Value| Fail { kind: Kind::Refused(if matches!(r["state"].text().as_deref(), Some("login" | "check" | "issue")) { BY_HAND } else { STUCK }.into()), text: r["note"].text().unwrap_or(format!("Halaman {} tidak bisa diisi otomatis", m.label())) };
    let r = window("fill", web_post(post, m))?;
    if r["state"] != "ready" { return Err(by_hand(&r)) }
    commit();
    let r = window("press", Value::Null).map_err(|e| unknown(e.text))?;
    match r["state"].text().as_deref() {
        Some("posted") => Ok(Published { id: format!("{WEB_ID}{}", now()), url: String::new(), note: None }),
        // Tombolnya belum sempat ditekan, jadi pasti belum terbit.
        Some("untouched") => Err(by_hand(&r)),
        _ => Err(unknown(format!("{} tidak memberi kepastian videonya sudah terbit", m.label()))),
    }
}
pub const TIKTOK_REDIRECT: &str = "http://127.0.0.1:3455/callback/";
const TIKTOK_SCOPES: &str = "user.info.basic,user.info.stats,video.list,video.publish";
/// Privasi channel yang mengirim video ke kotak masuk TikTok, lalu pemilik menerbitkannya sendiri. Aturan audit Direct Post tidak berlaku di sini.
pub const DRAFT: &str = "draft";
/// TikTok memakai hex, bukan base64url seperti RFC 7636.
pub fn hex_sha256(s: &str) -> String { hex(&Sha256::digest(s.as_bytes())) }

impl TikTok {
    pub fn new(keys: Keys, api: &str, poll: i64, window: Window) -> TikTok { TikTok { net: Net::new(3), keys, api: api.into(), poll, token: Token::default(), window } }
    pub fn web(&self) -> bool { (self.keys.get)(TT_WEB).is_some() }

    fn need(&self, k: &str) -> Res<String> { (self.keys.get)(k).ok_or_else(|| refused("Client key dan secret TikTok belum diisi")) }

    /// Login Kit untuk desktop: browser kembali ke server kecil di 127.0.0.1 ponsel ini.
    /// Izin mengirim [draft] hanya diminta bila dipakai, karena TikTok menolak login yang meminta izin di luar daftar aplikasinya.
    pub fn login(&self, draft: bool, open: &dyn Fn(&str), stop: &dyn Fn() -> bool) -> Res<()> {
        let scopes = if draft { format!("{TIKTOK_SCOPES},video.upload") } else { TIKTOK_SCOPES.into() };
        let (verifier, state) = (random_hex(48), random_hex(16));
        let (key, secret) = (self.need("tt.client_key")?, self.need("tt.client_secret")?);
        let server = std::net::TcpListener::bind("127.0.0.1:3455").map_err(|_| fail("Login TikTok lain masih berjalan, coba lagi sebentar"))?;
        server.set_nonblocking(true)?;
        open(&format!("https://www.tiktok.com/v2/auth/authorize/?{}", query(&[
            ("client_key", &key), ("response_type", "code"), ("scope", &scopes), ("redirect_uri", TIKTOK_REDIRECT), ("state", &state),
            ("code_challenge", &hex_sha256(&verifier)), ("code_challenge_method", "S256"),
        ])));
        let code = await_code(&server, "TikTok", Some(&state), stop)?;
        self.save(&[("client_key", &key), ("client_secret", &secret), ("code", &code), ("grant_type", "authorization_code"), ("redirect_uri", TIKTOK_REDIRECT), ("code_verifier", &verifier)])?;
        Ok(())
    }

    fn save(&self, form: &[(&str, &str)]) -> Res<String> {
        let r = self.net.send(Req::form(format!("{}/v2/oauth/token/", self.api), form))?.json;
        let access = r["access_token"].text().ok_or_else(|| refused("TikTok tidak mengirim token"))?;
        // TikTok merotasi refresh token, jadi yang baru harus selalu disimpan.
        if let Some(t) = r["refresh_token"].text() { (self.keys.put)(&[("tt.refresh", Some(t))]) }
        Ok(self.token.set(access, r["expires_in"].long()))
    }

    fn bearer(&self) -> Res<String> {
        if let Some(t) = self.token.fresh() { return Ok(t) }
        let refresh = (self.keys.get)("tt.refresh").ok_or_else(|| refused("Akun TikTok belum terhubung"))?;
        self.save(&[("client_key", &self.need("tt.client_key")?), ("client_secret", &self.need("tt.client_secret")?), ("grant_type", "refresh_token"), ("refresh_token", &refresh)])
    }

    fn post(&self, path: &str, body: Value) -> Res<Value> {
        Ok(self.net.send(Req::json(format!("{}{path}", self.api), &body).header("Authorization", self.bearer()?))?.json["data"].clone())
    }

    fn send(&self, init: &Value, video: &std::path::Path, size: u64, commit: &dyn Fn()) -> Res<String> {
        let publish_id = init["publish_id"].text().ok_or_else(|| refused("TikTok tidak memberi publish_id"))?;
        let url = init["upload_url"].text().ok_or_else(|| refused("TikTok tidak memberi alamat unggah"))?;
        let (chunk, parts) = pieces(size);
        commit();
        for i in 0..parts {
            let from = i * chunk; let to = if i + 1 == parts { size } else { from + chunk };
            self.net.send(Req::part("PUT", url.clone(), video, from, to - from, "video/mp4").header("Content-Range", format!("bytes {from}-{}/{size}", to.saturating_sub(1))))?;
        }
        Ok(publish_id)
    }

    /// Menunggu sampai [publish_id] mencapai [goal]. PUBLISH_COMPLETE selalu berarti selesai.
    fn settle(&self, publish_id: &str, goal: &str) -> Res<Value> {
        for _ in 0..60 {
            sleep(self.poll);
            let s = self.post("/v2/post/publish/status/fetch/", json!({"publish_id": publish_id}))?;
            match s["status"].text().as_deref() {
                Some(x) if x == goal || x == "PUBLISH_COMPLETE" => return Ok(s),
                Some("FAILED") => return Err(refused(format!("TikTok gagal memproses video: {}", s["fail_reason"].text().unwrap_or_default()))),
                _ => {}
            }
        }
        Err(unknown("TikTok belum selesai memproses video"))
    }

    fn draft(&self, post: &Post, commit: &dyn Fn()) -> Res<Published> {
        let size = std::fs::metadata(&post.video)?.len();
        let init = self.post("/v2/post/publish/inbox/video/init/", json!({"source_info": source(size)})).map_err(|e| match &e.kind {
            Kind::Refused(c) if c == "scope_not_authorized" => refused("TikTok belum mengizinkan aplikasi ini mengirim draf. Tambahkan izin video.upload di developers.tiktok.com, lalu tekan Hubungkan TikTok lagi"),
            Kind::Refused(c) if c == "spam_risk_too_many_pending_share" => refused("Sudah ada 5 draf yang belum kamu terbitkan di TikTok dalam 24 jam ini"),
            _ => e,
        })?;
        let id = self.send(&init, &post.video, size, commit)?;
        self.settle(&id, "SEND_TO_USER_INBOX")?;
        Ok(Published { id, url: String::new(), note: None })
    }
}

/// Satu potongan utuh berlaku sampai 64 MB. Di atas itu, potongan terakhir ikut memuat sisanya.
fn pieces(size: u64) -> (u64, u64) { if size <= CHUNK * 2 { (size, 1) } else { (CHUNK, size / CHUNK) } }
fn source(size: u64) -> Value { let (chunk, parts) = pieces(size); json!({"source": "FILE_UPLOAD", "video_size": size, "chunk_size": chunk, "total_chunk_count": parts}) }

/// Menunggu peramban kembali ke 127.0.0.1 membawa kode. [state] None: layanan itu tidak memantulkan penanda, kodenya terkunci oleh PKCE.
pub fn await_code(server: &std::net::TcpListener, whose: &str, state: Option<&str>, stop: &dyn Fn() -> bool) -> Res<String> {
    let deadline = now() + 5 * MINUTE;
    loop {
        if stop() { return Err(fail("Dibatalkan")) }
        if now() > deadline { return Err(refused(format!("Login {whose} tidak diselesaikan dalam 5 menit"))) }
        let Ok((mut socket, _)) = server.accept() else { sleep(150); continue };
        let _ = socket.set_nonblocking(false);
        let _ = socket.set_read_timeout(Some(std::time::Duration::from_secs(5)));
        // Browser bisa membuka koneksi kosong atau meminta favicon; abaikan.
        let mut line = String::new();
        let _ = BufReader::new(&socket).read_line(&mut line);
        let path = line.split(' ').nth(1).unwrap_or("");
        let args: HashMap<&str, String> = path.strip_prefix("/callback").and_then(|p| p.trim_start_matches('/').strip_prefix('?')).unwrap_or("").split('&').filter_map(|p| p.split_once('=')).map(|(k, v)| (k, crate::net::decode(v))).collect();
        let ours = match state { Some(x) => args.get("state").is_some_and(|s| s == x), None => args.contains_key("code") || args.contains_key("error") };
        let page = if ours { "Selesai. Kembali ke aplikasi Studio 3D." } else { "Halaman tidak dikenal." };
        let _ = write!(socket, "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n<h2>{page}</h2>");
        if ours {
            return args.get("code").cloned().ok_or_else(|| refused(format!("{whose} menolak login: {}", args.get("error_description").or(args.get("error")).cloned().unwrap_or_default())));
        }
    }
}

const CHUNK: u64 = 32_000_000;

impl Social for TikTok {
    fn connected(&self) -> bool { self.web() || self.counted() }
    fn unattended(&self) -> bool { self.web() }
    fn counted(&self) -> bool { (self.keys.get)("tt.refresh").is_some() }

    fn publish(&self, post: &Post, commit: &dyn Fn()) -> Res<Published> {
        if self.web() { return post_web(&self.window, Media::TIKTOK, post, commit) }
        if post.privacy == DRAFT { return self.draft(post, commit) }
        let creator = self.post("/v2/post/publish/creator_info/query/", json!({}))?;
        let level = if post.privacy == "public" { "PUBLIC_TO_EVERYONE" } else { "SELF_ONLY" };
        if !creator["privacy_level_options"].items().iter().any(|v| v == level) { return Err(refused(format!("Akun TikTok ini tidak mengizinkan privasi {level}"))) }
        let size = std::fs::metadata(&post.video)?.len();
        let init = self.post("/v2/post/publish/video/init/", json!({
            "post_info": {
                "title": full_caption(&post.script, 2200), "privacy_level": level, "disable_duet": false, "disable_comment": false, "disable_stitch": false,
                // TikTok menolak label kerja sama berbayar pada video pribadi.
                "brand_content_toggle": post.ad && level != "SELF_ONLY", "brand_organic_toggle": false, "is_aigc": post.ai,
            },
            "source_info": source(size),
        })).map_err(|e| match &e.kind {
            Kind::Refused(c) if c == "unaudited_client_can_only_post_to_private_accounts" =>
                refused("Aplikasi TikTok-mu belum lolos audit, jadi belum boleh menerbitkan sendiri. Buka Atur, pilih \"Draf\", lalu tekan Coba lagi"),
            _ => e,
        })?;
        let publish_id = self.send(&init, &post.video, size, commit)?;
        let s = self.settle(&publish_id, "PUBLISH_COMPLETE")?;
        // Ejaan "publicaly" memang dari TikTok; hanya terisi untuk video publik.
        let id = s["publicaly_available_post_id"][0].text();
        let url = match (&id, creator["creator_username"].text()) { (Some(i), Some(u)) => format!("https://www.tiktok.com/@{u}/video/{i}"), _ => String::new() };
        Ok(Published { id: id.unwrap_or(publish_id), url, note: None })
    }

    fn landed(&self, id: &str) -> Res<Option<Published>> {
        let s = self.post("/v2/post/publish/status/fetch/", json!({"publish_id": id}))?;
        Ok((s["status"] == "PUBLISH_COMPLETE").then(|| Published { id: s["publicaly_available_post_id"][0].text().unwrap_or(id.into()), url: String::new(), note: None }))
    }

    fn metrics(&self, jobs: &[&Job]) -> Res<HashMap<String, Metrics>> {
        let data = self.post("/v2/video/list/?fields=id,title,view_count,like_count,comment_count,share_count", json!({"max_count": 20}))?;
        let videos = data["videos"].items();
        Ok(jobs.iter().filter_map(|j| {
            let remote = j.remote_id.clone()?;
            let start = take(j.script.as_ref().map_or("", |s| s.caption.trim()), 60);
            let v = videos.iter().find(|v| v["id"].text().as_ref() == Some(&remote))
                .or_else(|| videos.iter().find(|v| !start.is_empty() && v["title"].text().unwrap_or_default().starts_with(&start)))?;
            Some((remote, Metrics { views: v["view_count"].long(), likes: v["like_count"].long(), comments: v["comment_count"].long(), shares: v["share_count"].long(), at: now() }))
        }).collect())
    }

    fn account(&self) -> Res<Account> {
        let r = self.net.send(Req::get(format!("{}/v2/user/info/?fields=open_id,display_name,avatar_url,follower_count", self.api)).header("Authorization", self.bearer()?))?.json;
        let u = &r["data"]["user"];
        Ok(Account { name: u["display_name"].text().unwrap_or("TikTok".into()), followers: u["follower_count"].long(), icon: u["avatar_url"].text().unwrap_or_default() })
    }
}

// ---------------------------------------------------------------- Meta

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)] #[serde(rename_all = "camelCase")]
pub struct MetaPage { pub id: String, pub name: String, pub token: String, pub ig_id: Option<String>, pub ig_name: Option<String> }

pub const META_VERSION: &str = "v27.0";
/// Koneksi Graph API yang dipakai bersama oleh Instagram dan Facebook.
pub struct Meta { net: Net, keys: Keys, graph: String, poll: i64, window: Box<dyn Fn(Media, &str, Value) -> Res<Value> + Send + Sync> }

impl Meta {
    pub fn new(keys: Keys, graph: &str, poll: i64) -> Meta { Meta { net: Net::new(3), keys, graph: graph.into(), poll, window: Box::new(|_, _, _| Err(refused("Jendela aplikasinya tidak tersedia"))) } }
    /// Dengan jendela di dalam aplikasi untuk akun yang login tanpa API.
    pub fn windowed(self, window: impl Fn(Media, &str, Value) -> Res<Value> + Send + Sync + 'static) -> Meta { Meta { window: Box::new(window), ..self } }
    /// Pemilik sudah login [m] di jendela aplikasi, seperti TikTok.
    fn web(&self, m: Media) -> bool { web_key(m).is_some_and(|k| (self.keys.get)(k).is_some()) }
    fn post_web(&self, m: Media, post: &Post, commit: &dyn Fn()) -> Res<Published> { post_web(&|act, v| (self.window)(m, act, v), m, post, commit) }
    fn page_token(&self) -> Res<String> { (self.keys.get)("meta.page_token").ok_or_else(|| refused("Akun Meta belum terhubung")) }

    /// Menukar token pengguna jadi token jangka panjang (bila App ID diisi) lalu membaca daftar Halaman.
    pub fn pages(&self, user: &str) -> Res<Vec<MetaPage>> {
        let mut token = user.to_string();
        if let (Some(app), Some(secret)) = ((self.keys.get)("meta.app_id"), (self.keys.get)("meta.app_secret")) {
            let r = self.get("oauth/access_token", None, &[("grant_type", "fb_exchange_token"), ("client_id", &app), ("client_secret", &secret), ("fb_exchange_token", user)])?;
            if let Some(t) = r["access_token"].text() { token = t }
        }
        const FIELDS: &str = "id,name,access_token,instagram_business_account{id,username}";
        let page = |p: &Value| {
            let ig = &p["instagram_business_account"];
            Some(MetaPage { id: p["id"].text()?, name: p["name"].text().unwrap_or_default(), token: p["access_token"].text()?, ig_id: ig["id"].text(), ig_name: ig["username"].text() })
        };
        let r = self.get("me/accounts", Some(&token), &[("fields", FIELDS), ("limit", "100")])?;
        let listed: Vec<MetaPage> = r["data"].items().iter().filter_map(page).collect();
        if !listed.is_empty() { return Ok(listed) }
        // Halaman milik portofolio bisnis bisa tidak ikut terdaftar walau sudah dicentang saat login. Nomornya tetap tercatat di tokennya.
        let info = self.get("debug_token", Some(&token), &[("input_token", &token)])?["data"].clone();
        let mut ids: Vec<String> = info["granular_scopes"].items().iter().filter(|g| g["scope"].text().is_some_and(|s| s.starts_with("pages_"))).flat_map(|g| g["target_ids"].items().iter().filter_map(|x| x.text()).collect::<Vec<_>>()).collect();
        ids.sort(); ids.dedup();
        let mut why = None; let mut found = vec![];
        for id in &ids { match self.get(id, Some(&token), &[("fields", FIELDS)]) { Ok(p) => found.extend(page(&p)), Err(e) => why = Some(e.text) } }
        if !found.is_empty() { return Ok(found) }
        let has: Vec<String> = info["scopes"].items().iter().filter_map(|x| x.text()).collect();
        let lacks = |all: &[&str]| all.iter().filter(|x| !has.iter().any(|h| h == *x)).copied().collect::<Vec<_>>().join(", ");
        let lost = lacks(&["pages_show_list", "pages_read_engagement", "pages_manage_posts"]);
        Err(refused(if !lost.is_empty() { format!("Token ini belum punya izin {lost}. Tambahkan di Graph API Explorer, lalu tekan Generate Access Token lagi.") }
        else if !ids.is_empty() { format!("Halamannya sudah dicentang, tapi Meta tidak memberi kuncinya.{} {}", if lacks(&["business_management"]).is_empty() { "" } else { " Tambahkan izin business_management, lalu buat token baru." }, why.unwrap_or("Pastikan akun Facebook ini punya kendali penuh atas Halamannya.".into())) }
        else { format!("Izinnya lengkap, tapi tidak ada Halaman yang ikut. Pastikan akun Facebook yang login adalah pengelola Halamannya, lalu di jendela login pilih Edit setelan dan centang Halamannya.{}", if lacks(&["business_management"]).is_empty() { "" } else { " Bila Halamannya ada di Meta Business Suite, tambahkan juga izin business_management." }) }))
    }
    pub fn choose(&self, p: &MetaPage) {
        (self.keys.put)(&[
            ("meta.page_id", Some(p.id.clone())), ("meta.page_name", Some(p.name.clone())), ("meta.page_token", Some(p.token.clone())),
            ("meta.ig_id", p.ig_id.clone()), ("meta.ig_name", p.ig_name.clone()),
        ])
    }

    fn get(&self, path: &str, token: Option<&str>, q: &[(&str, &str)]) -> Res<Value> {
        let mut r = Req::get(format!("{}/{path}?{}", self.graph, query(q)));
        if let Some(t) = token { r = r.header("Authorization", format!("Bearer {t}")) }
        Ok(self.net.send(r)?.json)
    }
    fn read(&self, path: &str, q: &[(&str, &str)]) -> Res<Value> { self.get(path, Some(&self.page_token()?), q) }
    fn post(&self, path: &str, form: &[(&str, &str)]) -> Res<Value> {
        Ok(self.net.send(Req::form(format!("{}/{path}", self.graph), form).header("Authorization", format!("Bearer {}", self.page_token()?)))?.json)
    }
    fn upload(&self, url: &str, video: &std::path::Path) -> Res<()> {
        crate::mp4::web_ready(video)?;
        let size = std::fs::metadata(video)?.len();
        let r = self.net.send(Req::file("POST", url, video, "application/octet-stream").header("Authorization", format!("OAuth {}", self.page_token()?)).header("offset", "0").header("file_size", size.to_string()))?.json;
        if r["success"].text().as_deref() == Some("true") { Ok(()) } else { Err(refused(format!("Unggahan ke Meta gagal: {}", r["message"].text().unwrap_or_default()))) }
    }
}

/// Angka tiap video. Yang sudah dihapus dilewati; dulu satu video terhapus menggagalkan angka semua video lainnya.
fn each(jobs: &[&Job], read: impl Fn(&str) -> Res<Metrics>) -> Res<HashMap<String, Metrics>> {
    let mut out = HashMap::new();
    for id in jobs.iter().filter_map(|j| j.remote_id.clone()).filter(|i| !i.starts_with(WEB_ID)) {
        match read(&id) {
            Ok(m) => { out.insert(id, m); }
            Err(e) if matches!(&e.kind, Kind::Refused(c) if c == "100") && e.text.contains("does not exist") => {}
            Err(e) => return Err(e),
        }
    }
    Ok(out)
}

pub struct Instagram(pub Arc<Meta>);
impl Instagram {
    /// Membaca isian [fields] lewat akun Instagram pemilik.
    pub fn read_own(&self, fields: &str) -> Res<Value> { self.0.read(&self.id()?, &[("fields", fields)]) }
    fn id(&self) -> Res<String> { (self.0.keys.get)("meta.ig_id").ok_or_else(|| refused("Halaman Facebook ini belum ditautkan ke akun Instagram profesional")) }
}
impl Social for Instagram {
    fn exact(&self) -> bool { true }
    fn connected(&self) -> bool { self.unattended() || self.counted() }
    fn unattended(&self) -> bool { self.0.web(Media::INSTAGRAM) }
    fn counted(&self) -> bool { (self.0.keys.get)("meta.ig_id").is_some() }
    fn publish(&self, post: &Post, commit: &dyn Fn()) -> Res<Published> {
        if self.unattended() { return self.0.post_web(Media::INSTAGRAM, post, commit) }
        let ig = self.id()?;
        let c = self.0.post(&format!("{ig}/media"), &[("media_type", "REELS"), ("upload_type", "resumable"), ("caption", &full_caption(&post.script, 2200))])?;
        let id = c["id"].text().ok_or_else(|| refused("Instagram tidak memberi ID kontainer"))?;
        self.0.upload(&c["uri"].text().unwrap_or(format!("https://rupload.facebook.com/ig-api-upload/{META_VERSION}/{id}")), &post.video)?;
        for tries in 0.. {
            let s = self.0.read(&id, &[("fields", "status_code,status")])?;
            match s["status_code"].text().as_deref() {
                Some("FINISHED") => break,
                Some("ERROR" | "EXPIRED") => return Err(refused(format!("Instagram gagal memproses video: {}", s["status"].text().unwrap_or_default()))),
                _ if tries >= 60 => return Err(refused("Instagram belum selesai memproses video")),
                _ => sleep(self.0.poll),
            }
        }
        commit();
        let media = self.0.post(&format!("{ig}/media_publish"), &[("creation_id", &id)])?["id"].text().ok_or_else(|| unknown("Instagram tidak mengembalikan ID media"))?;
        let url = self.0.read(&media, &[("fields", "permalink")]).ok().and_then(|r| r["permalink"].text()).unwrap_or_default();
        Ok(Published { id: media, url, note: None })
    }
    fn metrics(&self, jobs: &[&Job]) -> Res<HashMap<String, Metrics>> {
        each(jobs, |id| {
            let r = self.0.read(&format!("{id}/insights"), &[("metric", "views,likes,comments,shares")])?;
            let of = |k: &str| r["data"].items().iter().find(|m| m["name"] == k).map_or(0, |m| m["values"][0]["value"].long());
            Ok(Metrics { views: of("views"), likes: of("likes"), comments: of("comments"), shares: of("shares"), at: now() })
        })
    }
    fn account(&self) -> Res<Account> {
        let r = self.0.read(&self.id()?, &[("fields", "username,followers_count,profile_picture_url")])?;
        Ok(Account { name: format!("@{}", r["username"].text().unwrap_or_default()), followers: r["followers_count"].long(), icon: r["profile_picture_url"].text().unwrap_or_default() })
    }
}

pub struct Facebook(pub Arc<Meta>);
impl Facebook { fn page(&self) -> Res<String> { (self.0.keys.get)("meta.page_id").ok_or_else(|| refused("Halaman Facebook belum dipilih")) } }
impl Social for Facebook {
    fn exact(&self) -> bool { true }
    fn connected(&self) -> bool { self.unattended() || self.counted() }
    fn unattended(&self) -> bool { self.0.web(Media::FACEBOOK) }
    fn counted(&self) -> bool { (self.0.keys.get)("meta.page_id").is_some() }
    fn publish(&self, post: &Post, commit: &dyn Fn()) -> Res<Published> {
        if self.unattended() { return self.0.post_web(Media::FACEBOOK, post, commit) }
        let path = format!("{}/video_reels", self.page()?);
        let start = self.0.post(&path, &[("upload_phase", "start")])?;
        let id = start["video_id"].text().ok_or_else(|| refused("Facebook tidak memberi video_id"))?;
        self.0.upload(&start["upload_url"].text().ok_or_else(|| refused("Facebook tidak memberi alamat unggah"))?, &post.video)?;
        commit();
        self.0.post(&path, &[
            ("upload_phase", "finish"), ("video_id", &id), ("video_state", if post.privacy == "public" { "PUBLISHED" } else { "DRAFT" }),
            ("title", &take(&post.script.title, 255)), ("description", &full_caption(&post.script, 5000)),
        ])?;
        let url = format!("https://www.facebook.com/reel/{id}");
        for _ in 0..60 {
            let r = self.0.read(&id, &[("fields", "status")])?;
            let s = &r["status"];
            if s["video_status"] == "error" {
                let why = s["processing_phase"]["error"]["message"].text().or(s["publishing_phase"]["error"]["message"].text()).unwrap_or_default();
                return Err(refused(format!("Facebook gagal memproses video: {why}")));
            }
            if s["publishing_phase"]["status"] == "complete" { return Ok(Published { id, url, note: None }) }
            sleep(self.0.poll);
        }
        Ok(Published { id, url, note: Some("Facebook masih memproses video ini.".into()) })
    }
    fn metrics(&self, jobs: &[&Job]) -> Res<HashMap<String, Metrics>> {
        each(jobs, |id| {
            let r = self.0.read(id, &[("fields", "views,likes.summary(true).limit(0),comments.summary(true).limit(0)")])?;
            let of = |k: &str| r[k]["summary"]["total_count"].long();
            Ok(Metrics { views: r["views"].long(), likes: of("likes"), comments: of("comments"), shares: 0, at: now() })
        })
    }
    fn account(&self) -> Res<Account> {
        let r = self.0.read(&self.page()?, &[("fields", "name,followers_count,picture.type(large){url}")])?;
        Ok(Account { name: r["name"].text().unwrap_or("Facebook".into()), followers: r["followers_count"].long(), icon: r["picture"]["data"]["url"].text().unwrap_or_default() })
    }
}

// ---------------------------------------------------------------- Tren

/// Sinyal tren terukur untuk periset, dan sebab sumber yang tidak terbaca supaya tidak disangka tidak ada tren.
#[derive(Default, Clone)]
pub struct Trends { pub hot: Vec<Hot>, pub trouble: String }

pub fn trends(net: &Net, yt: &YouTube, base: &str, country: &str, language: &str, niche: &str) -> Trends {
    let mut t = Trends::default(); let mut lost = vec![];
    if yt.connected() { match yt.rising(country, language, niche) { Ok(v) => t.hot.extend(v), Err(e) => lost.push(e.text) } } else { lost.push("Shorts yang sedang naik tidak terbaca karena YouTube belum terhubung".into()) }
    match net.send(Req::get(format!("{base}?geo={}", encode(country)))) { Ok(r) => t.hot.extend(parse_trends(&r.body)), Err(e) => lost.push(e.text) }
    t.trouble = lost.join(". "); t
}

pub fn parse_trends(rss: &str) -> Vec<Hot> {
    fn tag(s: &str, t: &str) -> Option<String> {
        let a = s.find(&format!("<{t}>"))? + t.len() + 2; let raw = &s[a..a + s[a..].find(&format!("</{t}>"))?];
        Some(raw.trim().trim_start_matches("<![CDATA[").trim_end_matches("]]>").trim().replace("&#39;", "'").replace("&apos;", "'").replace("&quot;", "\"").replace("&amp;", "&"))
    }
    let mut all: Vec<Hot> = rss.split("<item>").skip(1).filter_map(|i| {
        let count = |t: String| { let n: i64 = t.chars().filter(char::is_ascii_digit).collect::<String>().parse().unwrap_or(0); n * if t.contains('M') { 1_000_000 } else if t.contains('K') { 1000 } else { 1 } };
        Some(Hot {
            title: tag(i, "title").filter(|t| !t.is_empty())?, origin: "Google".into(), views: tag(i, "ht:approx_traffic").map_or(0, count), at: tag(i, "pubDate").map_or(0, |t| stamp(&t)),
            news: take(&tag(i, "ht:news_item_title").unwrap_or_default(), 140), ..Default::default()
        })
    }).collect();
    all.sort_by_key(|h| -h.views); all
}
