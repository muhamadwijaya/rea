use crate::base::*;
use serde_json::Value;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use ureq::tls::{Certificate, RootCerts, TlsConfig};
use ureq::{http, SendBody};

pub enum Body { None, Bytes(Vec<u8>, &'static str), File(PathBuf, Option<(u64, u64)>, String) }
pub struct Req { method: &'static str, url: String, headers: Vec<(String, String)>, body: Body }

impl Req {
    pub fn get(url: impl Into<String>) -> Req { Req { method: "GET", url: url.into(), headers: vec![], body: Body::None } }
    pub fn delete(url: impl Into<String>) -> Req { Req { method: "DELETE", ..Req::get(url) } }
    pub fn json(url: impl Into<String>, v: &Value) -> Req { Req { method: "POST", body: Body::Bytes(v.to_string().into_bytes(), "application/json; charset=UTF-8"), ..Req::get(url) } }
    pub fn form(url: impl Into<String>, pairs: &[(&str, &str)]) -> Req {
        Req { method: "POST", body: Body::Bytes(query(pairs).into_bytes(), "application/x-www-form-urlencoded"), ..Req::get(url) }
    }
    pub fn file(method: &'static str, url: impl Into<String>, f: &Path, mime: &str) -> Req { Req { method, body: Body::File(f.into(), None, mime.into()), ..Req::get(url) } }
    /// Hanya [len] bita mulai dari [from].
    pub fn part(method: &'static str, url: impl Into<String>, f: &Path, from: u64, len: u64, mime: &str) -> Req { Req { method, body: Body::File(f.into(), Some((from, len)), mime.into()), ..Req::get(url) } }
    pub fn header(mut self, k: &str, v: impl Into<String>) -> Req { self.headers.push((k.into(), v.into())); self }
    pub fn host(&self) -> String { host(&self.url) }
}

pub fn host(url: &str) -> String { url.split("://").nth(1).unwrap_or(url).split(['/', '?']).next().unwrap_or("").split(':').next().unwrap_or("").into() }
pub fn encode(s: &str) -> String {
    s.bytes().map(|b| if b.is_ascii_alphanumeric() || b"-._~".contains(&b) { (b as char).to_string() } else { format!("%{b:02X}") }).collect()
}
pub fn decode(s: &str) -> String {
    let b = s.as_bytes(); let mut out = vec![]; let mut i = 0;
    while i < b.len() {
        match b[i] {
            b'%' if i + 2 < b.len() + 0 && u8::from_str_radix(&String::from_utf8_lossy(&b[i + 1..i + 3]), 16).is_ok() => {
                out.push(u8::from_str_radix(&String::from_utf8_lossy(&b[i + 1..i + 3]), 16).unwrap()); i += 3
            }
            b'+' => { out.push(b' '); i += 1 }
            c => { out.push(c); i += 1 }
        }
    }
    String::from_utf8_lossy(&out).into()
}
pub fn query(pairs: &[(&str, &str)]) -> String { pairs.iter().map(|(k, v)| format!("{}={}", encode(k), encode(v))).collect::<Vec<_>>().join("&") }

pub struct Reply { pub code: u16, pub headers: http::HeaderMap, pub body: String, pub json: Value }
impl Reply { pub fn header(&self, k: &str) -> Option<String> { self.headers.get(k).and_then(|v| v.to_str().ok()).map(String::from) } }

/// Sertifikat tambahan; hanya diisi oleh build debug untuk pengujian lewat proxy.
static EXTRA_CA: Mutex<Option<Vec<u8>>> = Mutex::new(None);
pub fn trust(pem: &str) { *EXTRA_CA.lock().unwrap() = Some(pem.as_bytes().to_vec()) }

/// Server unggah Meta menaruh alasannya di debug_info, kadang sebagai JSON di dalam teks.
fn debug(v: &Value) -> Option<String> {
    let d = &v["debug_info"]; let text = d["message"].text()?;
    let inner = serde_json::from_str::<Value>(&text).ok().and_then(|x| x["error"]["message"].text().or(x["message"].text()));
    Some(format!("{} ({})", inner.unwrap_or(text), d["type"].text().unwrap_or_default()))
}

pub struct Net { read: Duration, agent: Mutex<Option<ureq::Agent>> }

impl Net {
    pub fn new(read_minutes: u64) -> Net { Net { read: Duration::from_secs(read_minutes * 60), agent: Mutex::new(None) } }

    fn agent(&self) -> ureq::Agent {
        self.agent.lock().unwrap().get_or_insert_with(|| {
            let tls = match EXTRA_CA.lock().unwrap().as_ref() {
                None => TlsConfig::builder().root_certs(RootCerts::WebPki).build(),
                Some(pem) => {
                    let certs: Vec<_> = ureq::tls::parse_pem(pem).filter_map(|p| match p { Ok(ureq::tls::PemItem::Certificate(c)) => Some(c), _ => None }).collect::<Vec<Certificate<'static>>>();
                    TlsConfig::builder().root_certs(RootCerts::Specific(Arc::new(certs))).build()
                }
            };
            ureq::Agent::config_builder().tls_config(tls).http_status_as_error(false).user_agent("Studio3D/3")
                .timeout_connect(Some(Duration::from_secs(30))).timeout_recv_response(Some(self.read)).timeout_recv_body(Some(self.read * 4)).build().into()
        }).clone()
    }

    fn open(&self, r: &Req) -> Res<http::Response<ureq::Body>> {
        let mut b = http::Request::builder().method(r.method).uri(&r.url);
        for (k, v) in &r.headers { b = b.header(k, v) }
        let lost = |e| unknown(format!("Koneksi ke {} gagal ({e})", r.host()));
        let bad = |e: http::Error| fail(format!("Alamat tidak sah: {e}"));
        match &r.body {
            Body::None => self.agent().run(b.body(()).map_err(bad)?).map_err(lost),
            Body::Bytes(v, mime) => self.agent().run(b.header("Content-Type", *mime).body(v.as_slice()).map_err(bad)?).map_err(lost),
            Body::File(p, part, mime) => {
                let mut f = std::fs::File::open(p)?;
                let (from, size) = match part { Some(x) => *x, None => (0, f.metadata()?.len()) };
                f.seek(SeekFrom::Start(from))?;
                self.agent().run(b.header("Content-Type", mime).header("Content-Length", size.to_string()).body(SendBody::from_owned_reader(f.take(size))).map_err(bad)?).map_err(lost)
            }
        }
    }

    /// Jawaban apa adanya, termasuk yang berstatus galat.
    pub fn raw(&self, r: Req) -> Res<Reply> {
        let mut a = self.open(&r)?;
        let body = a.body_mut().with_config().limit(96 << 20).read_to_vec().map_err(|_| unknown(format!("Koneksi ke {} terputus", r.host())))?;
        let body = String::from_utf8_lossy(&body).into_owned();
        Ok(Reply { code: a.status().as_u16(), headers: a.headers().clone(), json: serde_json::from_str(&body).unwrap_or(Value::Null), body })
    }

    /// Seperti [raw], beserta alamat terakhir setelah semua pengalihan diikuti.
    pub fn follow(&self, r: Req) -> Res<(String, Reply)> {
        use ureq::ResponseExt;
        let mut a = self.open(&r)?; let end = a.get_uri().to_string();
        let body = a.body_mut().with_config().limit(6 << 20).read_to_vec().map_err(|_| unknown(format!("Koneksi ke {} terputus", r.host())))?;
        Ok((end, Reply { code: a.status().as_u16(), headers: a.headers().clone(), json: Value::Null, body: String::from_utf8_lossy(&body).into_owned() }))
    }

    /// Isi yang dibaca sambil diunduh, tanpa menampung semuanya di memori.
    pub fn stream(&self, url: &str) -> Res<(u16, impl Read)> {
        let a = self.open(&Req::get(url).header("Accept-Encoding", "identity"))?;
        Ok((a.status().as_u16(), a.into_body().into_with_config().limit(u64::MAX).reader()))
    }

    /// Jawaban sukses saja; galat dari server menjadi Fail beserta kodenya.
    pub fn send(&self, r: Req) -> Res<Reply> {
        let host = r.host();
        let a = self.raw(r)?;
        // TikTok menyertakan objek error berkode "ok" pada jawaban yang sukses.
        let e = &a.json["error"];
        // Google menaruh alasannya di daftar "errors"; "code"-nya hanya angka HTTP.
        let code = e["errors"][0]["reason"].text().or(e["code"].text()).or(e["type"].text()).or(e.text()).unwrap_or_default();
        if !(200..300).contains(&a.code) || (!e.is_null() && code != "ok") {
            let why = e["message"].text().or(a.json["error_description"].text()).or(debug(&a.json)).unwrap_or(format!("HTTP {}", a.code));
            return Err(Fail { kind: if a.code < 500 { Kind::Refused(code) } else { Kind::Unknown }, text: format!("{host}: {why}") });
        }
        Ok(a)
    }

    /// Mengunduh ke [to]; bagian yang sudah ada dilanjutkan. [tick] menerima persen dan boleh membatalkan.
    pub fn download(&self, url: &str, to: &Path, label: &str, tick: &dyn Fn(i32) -> Res<()>) -> Res<String> {
        let mut failures = 0;
        loop {
            let mut moved = false;
            match self.piece(url, to, label, tick, &mut moved) {
                Ok(kind) => return Ok(kind),
                Err(e) if e.kind != Kind::Unknown => return Err(e),
                Err(e) => {
                    if moved { failures = 0 }
                    failures += 1;
                    if failures >= 5 { return Err(e) }
                    sleep(2000 * failures);
                }
            }
        }
    }

    fn piece(&self, url: &str, to: &Path, label: &str, tick: &dyn Fn(i32) -> Res<()>, moved: &mut bool) -> Res<String> {
        let have = std::fs::metadata(to).map(|m| m.len()).unwrap_or(0);
        let mut req = Req::get(url).header("Accept-Encoding", "identity");
        if have > 0 { req = req.header("Range", format!("bytes={have}-")) }
        let a = self.open(&req)?;
        let code = a.status().as_u16();
        let kind = a.headers().get("content-type").and_then(|v| v.to_str().ok()).unwrap_or("").to_string();
        if code == 416 { return Ok(kind) }
        // Server yang sedang sibuk dicoba lagi setelah jeda yang dimintanya.
        if [429, 502, 503, 504].contains(&code) { let wait = a.headers().get("retry-after").and_then(|v| v.to_str().ok()?.parse::<u64>().ok()).unwrap_or(0); sleep(wait.min(30) as i64 * 1000); return Err(unknown(format!("{label} belum bisa diunduh: HTTP {code}"))) }
        if !(200..300).contains(&code) { return Err(refused(format!("{label} tidak bisa diunduh: HTTP {code}"))) }
        let append = code == 206;
        let mut got = if append { have } else { 0 };
        let total = a.headers().get("content-length").and_then(|v| v.to_str().ok()?.parse::<u64>().ok()).unwrap_or(0) + got;
        let mut out = std::fs::OpenOptions::new().create(true).write(true).append(append).truncate(!append).open(to)?;
        let mut input = a.into_body().into_with_config().limit(u64::MAX).reader();
        let mut buf = vec![0u8; 1 << 16];
        let mut shown = -1;
        loop {
            let n = input.read(&mut buf).map_err(|_| unknown(format!("Unduhan {label} terputus")))?;
            if n == 0 { break }
            out.write_all(&buf[..n])?;
            got += n as u64; *moved = true;
            let pct = if total > 0 { (got * 100 / total) as i32 } else { 0 };
            if pct != shown { shown = pct; tick(pct)?; }
        }
        if total > 0 && got < total { return Err(unknown(format!("Unduhan {label} terputus"))) }
        Ok(kind)
    }
}
