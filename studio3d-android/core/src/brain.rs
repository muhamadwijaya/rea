use crate::base::*;
use crate::gemini::Gemini;
use crate::model::{FreeAi, Mate as Record};
use crate::net::{Net, Req};
use crate::store::Store;
use serde::de::DeserializeOwned;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::{Arc, Condvar, Mutex};

pub type Secret = Arc<dyn Fn(&str) -> Option<String> + Send + Sync>;
/// Claude lewat akun langganan pemilik, tanpa API. None berarti sedang tidak tersedia.
pub trait Claude: Send + Sync {
    fn ready(&self) -> bool;
    /// Riset dengan akses web.
    fn research(&self, system: &str, prompt: &str) -> Option<String>;
    /// Jawaban teks beserta token yang dipakai.
    fn answer(&self, system: &str, prompt: &str) -> Option<(String, i64)>;
    /// Tidak sedang mengerjakan hal lain.
    fn idle(&self) -> bool { true }
}

/// AI gratis tambahan yang masuk dengan caranya sendiri. Jawabannya nama model dan teksnya.
pub trait Mate: Send + Sync {
    fn name(&self) -> &'static str;
    fn ready(&self) -> bool;
    fn answer(&self, system: &str, prompt: &str) -> Result<(String, String), Tired>;
}
/// Alasan gagal dan lama istirahatnya dalam milidetik.
pub struct Tired { pub why: String, pub rest: i64 }

pub trait Brain: Send + Sync {
    /// Kunci sudah diisi.
    fn ready(&self) -> bool;
    /// Tidak sedang menunggu jatah.
    fn available(&self) -> bool;
    fn research(&self, system: &str, prompt: &str) -> Res<String>;
    /// Jawaban JSON menurut skema; [check] menolak isi yang tidak masuk akal supaya model lain dicoba.
    fn answer(&self, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Value>;
    /// Untuk keputusan pimpinan: Claude didahulukan bila tersedia. Nilai kedua menandai jawabannya dari Claude.
    fn lead(&self, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<(Value, bool)> { Ok((self.answer(system, prompt, schema, check)?, false)) }
    /// Jatah gratis habis dan Claude sedang menggantikan: tugas tambahan yang bisa dilewati sebaiknya dilewati.
    fn thrifty(&self) -> bool { false }
}

pub fn decide<T: Shape + DeserializeOwned>(b: &dyn Brain, system: &str, prompt: &str, check: impl Fn(&T) -> Res<()>) -> Res<T> {
    let v = b.answer(system, prompt, T::schema(), &|v| check(&serde_json::from_value::<T>(v)?))?;
    Ok(serde_json::from_value(v)?)
}

/// Satu model gratis. schema: menerima JSON Schema; json: hanya mode JSON biasa.
#[derive(Debug, Clone, PartialEq)]
pub struct FreeModel { pub id: String, pub schema: bool, pub json: bool }

const ROUTER: &str = "openrouter/free";
const REFRESH: i64 = 6 * HOUR;
const OPENROUTER: &str = "OpenRouter";
const GEMINI: &str = "Gemini";
const CLAUDE: &str = "Claude";

/// Otak karyawan: hanya model OpenRouter berharga nol. Daftarnya diperbarui sendiri, dan model yang gagal
/// langsung diganti model gratis berikutnya sampai ada yang menjawab dengan benar.
pub struct FreeBrain {
    pub net: Net, pub secret: Secret, pub store: Arc<Store>, pub base: String, pub claude: Arc<dyn Claude>,
    /// Tingkat gratis Google AI Studio.
    pub spare: Option<Arc<Gemini>>,
    /// AI gratis lain yang ikut bekerja bersamaan.
    pub mates: Vec<Arc<dyn Mate>>,
    models: Mutex<(Vec<FreeModel>, i64)>, resting: Mutex<HashMap<String, i64>>,
    /// Berapa tugas yang sedang dipegang tiap AI.
    seats: (Mutex<HashMap<&'static str, usize>>, Condvar),
}

/// Tempat kerja pada satu AI; dilepas sendiri begitu tugasnya selesai.
struct Seat<'a>(&'a FreeBrain, &'static str);
impl Drop for Seat<'_> { fn drop(&mut self) { if let Some(n) = self.0.seats.0.lock().unwrap_or_else(|e| e.into_inner()).get_mut(self.1) { *n -= 1 } self.0.seats.1.notify_all() } }

enum Miss { Skip(String, i64), Stop(Fail) }

impl FreeBrain {
    pub fn new(secret: Secret, store: Arc<Store>, base: &str, claude: Arc<dyn Claude>, spare: Option<Arc<Gemini>>) -> FreeBrain {
        FreeBrain { net: Net::new(3), secret, store, base: base.into(), claude, spare, mates: vec![], models: Default::default(), resting: Default::default(), seats: Default::default() }
    }

    /// Mengambil daftar model gratis terbaru; dipanggil otomatis, juga dari tombol di Pengaturan.
    pub fn refresh(&self) -> Res<Vec<FreeModel>> {
        let found = free_models(&self.net.send(Req::get(format!("{}/models", self.base)))?.json);
        if found.is_empty() { return Err(fail("OpenRouter sedang tidak punya model gratis")) }
        let now = self.store.now();
        *self.models.lock().unwrap() = (found.clone(), now);
        let ids: Vec<String> = found.iter().map(|m| m.id.clone()).collect();
        let old = self.store.update(|s| { s.ai.refreshed_at = now; std::mem::replace(&mut s.ai.models, ids.clone()) });
        let fresh: Vec<_> = ids.into_iter().filter(|i| !old.contains(i)).take(3).collect();
        if !old.is_empty() && !fresh.is_empty() { self.store.log(format!("Model gratis baru di OpenRouter: {}", fresh.join(", ")), None, None, false) }
        Ok(found)
    }

    fn note(&self, f: impl FnOnce(&mut FreeAi)) {
        let day = Local::of(self.store.now()).date();
        self.store.update(|s| {
            if s.ai.day != day { s.ai.day = day; s.ai.calls = 0; s.ai.switches = 0; s.ai.claude_calls = 0; s.ai.claude_tokens = 0; for m in s.ai.crew.values_mut() { m.calls = 0 } }
            f(&mut s.ai)
        })
    }
    fn pause(&self, until: i64, why: &str) -> Fail { self.note(|a| { a.blocked_until = until; a.note = why.into() }); paused(why) }

    fn ask(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<Value> {
        let key = (self.secret)("openrouter.key").ok_or_else(|| fail("Kunci OpenRouter belum diisi di Pengaturan"))?;
        if self.store.now() < self.store.get().ai.blocked_until { return Err(paused(self.store.get().ai.note.clone())) }
        let mut tried: Vec<String> = vec![];
        let mut last = "tidak ada jawaban".to_string();
        // Putaran kedua memakai daftar terbaru, untuk model yang baru muncul sejak daftar terakhir.
        for round in 0..2 {
            let (empty, at) = { let m = self.models.lock().unwrap(); (m.0.is_empty(), m.1) };
            if round == 1 || empty || self.store.now() - at > REFRESH {
                if let Err(e) = self.refresh() { if empty { return Err(paused(format!("Daftar model OpenRouter tidak bisa diambil: {e}"))) } }
            }
            let mut queue: Vec<FreeModel> = self.models.lock().unwrap().0.iter().filter(|m| !tried.contains(&m.id)).cloned().collect();
            let now = self.store.now();
            { let rest = self.resting.lock().unwrap(); queue.sort_by_key(|m| rest.get(&m.id).copied().filter(|t| *t > now).unwrap_or(0)); }
            for m in queue {
                tried.push(m.id.clone());
                let (why, rest) = match self.call(&key, &m, system, prompt, schema) {
                    Ok(text) => match read(&text) {
                        Ok(v) => {
                            self.resting.lock().unwrap().remove(&m.id);
                            self.note(|a| { a.calls += 1; a.last_model = m.id.clone(); a.blocked_until = 0; a.note.clear() }); self.did(OPENROUTER, &m.id, None);
                            return Ok(v);
                        }
                        Err(_) => ("jawaban tidak sesuai format".to_string(), 30 * MINUTE),
                    },
                    Err(Miss::Stop(e)) => return Err(e),
                    Err(Miss::Skip(why, rest)) => (why, rest),
                };
                last = format!("{}: {why}", m.id);
                self.resting.lock().unwrap().insert(m.id, self.store.now() + rest);
                self.note(|a| { a.calls += 1; a.switches += 1 });
            }
        }
        Err(self.pause(self.store.now() + 10 * MINUTE, &format!("Semua {} model gratis sedang bermasalah, dicoba lagi otomatis. Terakhir {last}", tried.len())))
    }

    fn call(&self, key: &str, m: &FreeModel, system: &str, prompt: &str, schema: Option<&Value>) -> Result<String, Miss> {
        let mut body = json!({"model": m.id, "max_tokens": 12000, "messages": [{"role": "system", "content": system}, {"role": "user", "content": prompt}]});
        if let Some(s) = schema {
            if m.schema { body["response_format"] = json!({"type": "json_schema", "json_schema": {"name": "jawaban", "strict": true, "schema": s}}) }
            else if m.json { body["response_format"] = json!({"type": "json_object"}) }
        }
        let skip = |why: &str, minutes: i64| Err(Miss::Skip(why.into(), minutes * MINUTE));
        let mut waited = false;
        loop {
            let Ok(r) = self.net.raw(Req::json(format!("{}/chat/completions", self.base), &body).header("Authorization", format!("Bearer {key}"))) else { return skip("koneksi gagal", 2) };
            // OpenRouter bisa mengirim galat di dalam jawaban 200.
            let choice = &r.json["choices"][0];
            let error = if r.json["error"].is_null() { &choice["error"] } else { &r.json["error"] };
            if error.is_null() && (200..300).contains(&r.code) {
                if choice["finish_reason"] == "length" { return skip("jawaban terpotong", 10) }
                let text = without_thoughts(&choice["message"]["content"].text().unwrap_or_default());
                return if text.is_empty() { skip("jawaban kosong", 10) } else { Ok(text) };
            }
            let code = match error["code"].long() { 0 => r.code as i64, c => c };
            let why = error["message"].text().unwrap_or(format!("HTTP {}", r.code));
            let reset = error["metadata"]["headers"]["X-RateLimit-Reset"].text().or(r.header("X-RateLimit-Reset")).and_then(|t| t.parse::<i64>().ok());
            let now = self.store.now();
            return match code {
                401 => Err(Miss::Stop(fail("Kunci OpenRouter ditolak. Periksa kembali di Pengaturan"))),
                402 => Err(Miss::Stop(fail(format!("Saldo OpenRouter minus, sehingga model gratis ikut ditolak: {why}")))),
                // Batas akun, bukan batas model: pindah model tidak menolong.
                429 if why.contains("per-day") => Err(Miss::Stop(self.pause(reset.unwrap_or(now + HOUR), "Jatah harian model gratis OpenRouter habis, tim lanjut otomatis setelah jatah kembali"))),
                429 if why.contains("per-min") && !waited => { waited = true; sleep((reset.unwrap_or(0) - now).clamp(5_000, 60_000)); continue }
                429 => skip("sedang ramai", 3),
                400 | 404 => skip(&why, 360),
                _ => skip(&why, 5),
            };
        }
    }
}

impl FreeBrain {
    fn free(&self) -> bool { (self.secret)("openrouter.key").is_some() && self.store.now() >= self.store.get().ai.blocked_until }
    fn standby(&self) -> bool { self.store.get().company.claude_backup && self.claude.ready() }

    fn by_claude(&self, system: &str, prompt: &str, read: &dyn Fn(&str) -> Res<Value>) -> Option<Value> {
        if !self.standby() { return None }
        let mut more = String::new();
        for _ in 0..2 {
            let (text, tokens) = self.claude.answer(system, &format!("{prompt}{more}"))?;
            self.note(|a| { a.claude_calls += 1; a.claude_tokens += tokens; a.last_model = CLAUDE.into() }); self.did(CLAUDE, "langganan pemilik", None);
            match read(&text) { Ok(v) => return Some(v), Err(e) => more = format!("\n\nJawabanmu sebelumnya ditolak pemeriksa: {}. Perbaiki.", take(&e.text, 200)) }
        }
        None
    }

    /// Mencatat hasil kerja satu AI; [tired] membuatnya istirahat.
    fn did(&self, who: &str, model: &str, tired: Option<&Tired>) {
        let now = self.store.now();
        self.note(|a| {
            let m = a.crew.entry(who.into()).or_insert_with(Record::default);
            m.calls += 1;
            if !model.is_empty() { m.model = model.into() }
            match tired { Some(t) => { m.rest_until = now + t.rest; m.note = t.why.clone() } None => { m.rest_until = 0; m.note.clear() } }
        });
    }
    fn rested(&self, who: &str) -> bool { self.store.get().ai.crew.get(who).is_none_or(|m| m.rest_until <= self.store.now()) }

    fn has_spare(&self) -> bool { self.spare.as_ref().is_some_and(|g| g.ready()) && self.rested(GEMINI) }
    fn by_spare(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<Value> {
        let g = self.spare.as_ref().ok_or_else(|| fail("Gemini belum diisi"))?;
        match g.write(system, prompt, schema).and_then(|t| read(&t)) {
            Ok(v) => { self.did(GEMINI, "Google AI Studio", None); self.note(|a| a.last_model = "Gemini (Google AI Studio)".into()); Ok(v) }
            // Jatah gratisnya habis atau jawabannya kacau: jangan dibombardir.
            Err(e) => { self.did(GEMINI, "", Some(&Tired { why: take(&e.text, 200), rest: if e.kind == Kind::Invalid { MINUTE } else { 30 * MINUTE } })); Err(paused(e.text)) }
        }
    }
    fn by_mate(&self, m: &dyn Mate, system: &str, prompt: &str, read: &dyn Fn(&str) -> Res<Value>) -> Res<Value> {
        let tired = match m.answer(system, prompt) {
            Ok((model, text)) => match read(&text) {
                Ok(v) => { self.did(m.name(), &model, None); self.note(|a| a.last_model = format!("{model} ({})", m.name())); return Ok(v) }
                Err(_) => Tired { why: format!("{model}: jawaban tidak sesuai format"), rest: 5 * MINUTE },
            },
            Err(t) => t,
        };
        self.did(m.name(), "", Some(&tired));
        Err(paused(format!("{}: {}", m.name(), tired.why)))
    }

    /// AI yang sedang bisa dipakai: nama, batas tugas serentak, dan urutan pilihan saat sama-sama longgar.
    fn roster(&self) -> Vec<(&'static str, usize, u8)> {
        let mut all = vec![];
        if self.free() { all.push((OPENROUTER, 2, 1)) }
        // Jatah OpenRouter habis: Claude langsung mengambil alih, dan yang lain membantu bila ia sedang sibuk.
        else if self.standby() { all.push((CLAUDE, 1, 0)) }
        for m in &self.mates { if self.rested(m.name()) && m.ready() { all.push((m.name(), 1, 1)) } }
        if self.has_spare() { all.push((GEMINI, 1, 2)) }
        all
    }
    /// Tempat kosong pada AI yang paling longgar; menunggu bila semuanya sedang bekerja.
    fn seat(&self, tried: &[&'static str]) -> Option<Seat<'_>> {
        loop {
            let open: Vec<_> = self.roster().into_iter().filter(|x| !tried.contains(&x.0)).collect();
            if open.is_empty() { return None }
            let calls = |n: &str| self.store.get().ai.crew.get(n).map_or(0, |m| m.calls);
            let mut held = self.seats.0.lock().unwrap_or_else(|e| e.into_inner());
            let load = |n: &str| held.get(n).copied().unwrap_or(0);
            let best = open.iter().filter(|x| load(x.0) < x.1 && (x.0 != CLAUDE || open.len() == 1 || self.claude.idle()))
                .min_by_key(|x| (x.2, load(x.0), calls(x.0))).map(|x| x.0);
            if let Some(n) = best { *held.entry(n).or_insert(0) += 1; return Some(Seat(self, n)) }
            // Batas waktunya supaya AI yang baru selesai beristirahat ikut terlihat.
            drop(self.seats.1.wait_timeout(held, std::time::Duration::from_secs(3)));
        }
    }

    /// Semua AI gratis bekerja bersamaan: tiap tugas diberikan kepada yang longgar, dan yang gagal langsung digantikan AI lain.
    /// Claude memimpin, dan mengambil alih begitu jatah OpenRouter habis atau yang gratis tidak ada yang bisa.
    fn think(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<Value> {
        let mut tried = vec![]; let mut why: Option<Fail> = None;
        while let Some(seat) = self.seat(&tried) {
            tried.push(seat.1);
            let got = match seat.1 {
                OPENROUTER => self.ask(system, prompt, schema, read),
                GEMINI => self.by_spare(system, prompt, schema, read),
                CLAUDE => self.by_claude(system, prompt, read).ok_or_else(|| paused("Claude sedang tidak bisa menjawab")),
                n => self.mates.iter().find(|m| m.name() == n).map(|m| self.by_mate(m.as_ref(), system, prompt, read)).unwrap_or_else(|| Err(paused("AI tidak ditemukan"))),
            };
            match got { Ok(v) => return Ok(v), Err(e) => if why.is_none() || seat.1 == OPENROUTER { why = Some(e) } }
        }
        if !tried.contains(&CLAUDE) { if let Some(v) = self.by_claude(system, prompt, read) { return Ok(v) } }
        let ai = self.store.get().ai.clone();
        Err(why.unwrap_or_else(|| if ai.blocked_until > self.store.now() { paused(ai.note) } else if self.ready() { paused("Semua AI sedang beristirahat") } else { fail("Belum ada AI yang masuk. Hubungkan OpenRouter di Pengaturan atau pasang regu AI di Bengkel") }))
    }

    /// Masuk ke OpenRouter lewat peramban, tanpa menyalin kunci. Hasilnya kunci milik pemilik yang dibuatkan OpenRouter.
    pub fn sign_in(&self, open: &dyn Fn(&str), stop: &dyn Fn() -> bool) -> Res<String> {
        use base64::Engine; use sha2::Digest;
        let verifier = random_hex(48);
        let server = std::net::TcpListener::bind("127.0.0.1:3456").map_err(|_| fail("Login OpenRouter lain masih berjalan, coba lagi sebentar"))?;
        server.set_nonblocking(true)?;
        let challenge = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(sha2::Sha256::digest(verifier.as_bytes()));
        open(&format!("https://openrouter.ai/auth?{}", crate::net::query(&[("callback_url", "http://localhost:3456/callback"), ("code_challenge", &challenge), ("code_challenge_method", "S256"), ("key_label", "Studio 3D")])));
        let code = crate::social::await_code(&server, "OpenRouter", None, stop)?;
        self.net.send(Req::json(format!("{}/auth/keys", self.base), &json!({"code": code, "code_verifier": verifier, "code_challenge_method": "S256"})))?.json["key"].text().ok_or_else(|| refused("OpenRouter tidak mengirim kunci"))
    }
}

fn strict(system: &str, schema: &Value) -> String { format!("{system}\n\nJawab HANYA dengan satu objek JSON yang mengikuti skema ini, tanpa teks lain:\n{schema}") }
fn parsed(t: &str, check: &dyn Fn(Value) -> Res<()>) -> Res<Value> { let v: Value = serde_json::from_str(object_in(t)?)?; check(v.clone())?; Ok(v) }

impl Brain for FreeBrain {
    fn ready(&self) -> bool { (self.secret)("openrouter.key").is_some() || self.standby() || self.spare.as_ref().is_some_and(|g| g.ready()) || self.mates.iter().any(|m| m.ready()) }
    fn available(&self) -> bool { !self.roster().is_empty() || self.standby() }
    fn thrifty(&self) -> bool { !self.free() && !self.mates.iter().any(|m| self.rested(m.name()) && m.ready()) }
    fn research(&self, system: &str, prompt: &str) -> Res<String> {
        if let Some(t) = self.claude.research(system, prompt) { return Ok(t) }
        let system = format!("{system}\nKamu tidak punya akses web saat ini. Pakai hanya data yang diberikan dan pengetahuan umum; tandai jelas mana yang perkiraan, dan jangan menyebut sumber yang tidak ada di data.");
        Ok(self.think(&system, prompt, None, &|t| Ok(Value::String(t.into())))?.text().unwrap_or_default())
    }
    fn answer(&self, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Value> {
        self.think(&strict(system, &schema), prompt, Some(&schema), &|t| parsed(t, check))
    }
    fn lead(&self, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<(Value, bool)> {
        if let Some(v) = self.by_claude(&strict(system, &schema), prompt, &|t| parsed(t, check)) { return Ok((v, true)) }
        Ok((self.answer(system, prompt, schema, check)?, false))
    }
}

fn without_thoughts(s: &str) -> String {
    let mut out = String::new(); let mut rest = s;
    while let Some(a) = rest.find("<think>") {
        out.push_str(&rest[..a]);
        match rest[a..].find("</think>") { Some(b) => rest = &rest[a + b + 8..], None => { rest = ""; break } }
    }
    out.push_str(rest);
    out.trim().into()
}

/// Sebagian model membungkus JSON dengan pagar kode atau kalimat pembuka.
pub fn object_in(s: &str) -> Res<&str> {
    match (s.find('{'), s.rfind('}')) { (Some(a), Some(b)) if a < b => Ok(&s[a..=b]), _ => Err(Fail { kind: Kind::Invalid, text: "Tidak ada JSON".into() }) }
}

fn zero(v: &Value) -> bool {
    match v {
        Value::Null => true,
        Value::Array(a) => a.iter().all(zero),
        Value::Object(o) => o.values().all(zero),
        v => v.text().and_then(|t| t.parse::<f64>().ok()) == Some(0.0),
    }
}

/// Ukuran model dalam miliar parameter dari namanya, misalnya "gemma-27b-it" → 27.
fn billions(id: &str) -> Option<f64> {
    let b = id.as_bytes();
    for i in 0..b.len() {
        if !b[i].is_ascii_digit() || (i > 0 && (b[i - 1].is_ascii_digit() || b[i - 1] == b'.')) { continue }
        let mut j = i;
        while j < b.len() && (b[j].is_ascii_digit() || (b[j] == b'.' && b.get(j + 1).is_some_and(|c| c.is_ascii_digit()))) { j += 1 }
        if b.get(j) == Some(&b'b') && !b.get(j + 1).is_some_and(|c| c.is_ascii_lowercase()) { return id[i..j].parse().ok() }
    }
    None
}

/// Hanya model yang SEMUA komponen harganya nol: sebagian model bertarif token nol tetap menagih per permintaan.
/// Urutan: yang mendukung skema dulu, lalu yang terbaru. Router acak "openrouter/free" jadi cadangan terakhir.
pub fn free_models(list: &Value) -> Vec<FreeModel> {
    let mut found: Vec<(i64, FreeModel)> = list["data"].items().iter().filter_map(|m| {
        let id = m["id"].text()?;
        let price = m["pricing"].as_object()?;
        let wanted = (id.ends_with(":free") || id == ROUTER) && !id.starts_with('~') && !id.contains("toolcall")
            && price.contains_key("prompt") && price.values().all(zero)
            && m["architecture"]["output_modalities"] == json!(["text"]) && m["context_length"].long() >= 32_000 && billions(&id).is_none_or(|b| b >= 12.0);
        let has = |p: &str| m["supported_parameters"].items().iter().any(|v| v == p);
        wanted.then(|| (m["created"].long(), FreeModel { schema: has("structured_outputs"), json: has("response_format"), id }))
    }).collect();
    found.sort_by_key(|(at, m)| (m.id == ROUTER, !m.schema, !m.json, -at));
    found.into_iter().map(|f| f.1).collect()
}
