use crate::base::*;
use crate::gemini::Gemini;
use crate::model::FreeAi;
use crate::net::{Net, Req};
use crate::store::Store;
use serde::de::DeserializeOwned;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Condvar, Mutex};

pub type Secret = Arc<dyn Fn(&str) -> Option<String> + Send + Sync>;
/// Claude lewat akun langganan pemilik, tanpa API. None berarti sedang tidak tersedia.
pub trait Claude: Send + Sync {
    fn ready(&self) -> bool;
    /// Riset dengan akses web.
    fn research(&self, system: &str, prompt: &str) -> Option<String>;
    /// Jawaban teks beserta token yang dipakai.
    fn answer(&self, system: &str, prompt: &str) -> Option<(String, i64)>;
}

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

/// Otak karyawan: hanya model OpenRouter berharga nol. Daftarnya diperbarui sendiri, dan model yang gagal
/// langsung diganti model gratis berikutnya sampai ada yang menjawab dengan benar.
pub struct FreeBrain {
    pub net: Net, pub secret: Secret, pub store: Arc<Store>, pub base: String, pub claude: Arc<dyn Claude>,
    /// Tingkat gratis Google AI Studio, dipakai bila model gratis dan Claude sama-sama tidak tersedia.
    pub spare: Option<Arc<Gemini>>, spare_rest: AtomicI64,
    models: Mutex<(Vec<FreeModel>, i64)>, resting: Mutex<HashMap<String, i64>>, turns: (Mutex<u8>, Condvar),
}

struct Turn<'a>(&'a FreeBrain);
impl Drop for Turn<'_> { fn drop(&mut self) { *self.0.turns.0.lock().unwrap() -= 1; self.0.turns.1.notify_one() } }

enum Miss { Skip(String, i64), Stop(Fail) }

impl FreeBrain {
    pub fn new(secret: Secret, store: Arc<Store>, base: &str, claude: Arc<dyn Claude>, spare: Option<Arc<Gemini>>) -> FreeBrain {
        FreeBrain { net: Net::new(3), secret, store, base: base.into(), claude, spare, spare_rest: AtomicI64::new(0), models: Default::default(), resting: Default::default(), turns: Default::default() }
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
            if s.ai.day != day { s.ai.day = day; s.ai.calls = 0; s.ai.switches = 0; s.ai.claude_calls = 0; s.ai.claude_tokens = 0 }
            f(&mut s.ai)
        })
    }
    fn pause(&self, until: i64, why: &str) -> Fail { self.note(|a| { a.blocked_until = until; a.note = why.into() }); paused(why) }

    fn ask(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<Value> {
        let _turn = {
            let mut n = self.turns.0.lock().unwrap();
            while *n >= 2 { n = self.turns.1.wait(n).unwrap() }
            *n += 1;
            Turn(self)
        };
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
                            self.note(|a| { a.calls += 1; a.last_model = m.id.clone(); a.blocked_until = 0; a.note.clear() });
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
            self.note(|a| { a.claude_calls += 1; a.claude_tokens += tokens; a.last_model = "Claude".into() });
            match read(&text) { Ok(v) => return Some(v), Err(e) => more = format!("\n\nJawabanmu sebelumnya ditolak pemeriksa: {}. Perbaiki.", take(&e.text, 200)) }
        }
        None
    }

    fn has_spare(&self) -> bool { self.spare.as_ref().is_some_and(|g| g.ready()) && self.store.now() >= self.spare_rest.load(Ordering::Relaxed) }
    fn by_spare(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Option<Value> {
        if !self.has_spare() { return None }
        match self.spare.as_ref()?.write(system, prompt, schema).and_then(|t| read(&t)) {
            Ok(v) => { self.note(|a| a.last_model = "Gemini (Google AI Studio)".into()); Some(v) }
            // Jatah gratisnya habis atau jawabannya kacau: jangan dibombardir.
            Err(e) => { self.spare_rest.store(self.store.now() + if e.kind == Kind::Invalid { MINUTE } else { 30 * MINUTE }, Ordering::Relaxed); None }
        }
    }

    /// Model gratis dulu; begitu jatahnya habis atau semuanya bermasalah, Claude langsung mengambil alih, lalu Gemini gratis.
    fn think(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<Value> {
        let e = match self.ask(system, prompt, schema, read) { Ok(v) => return Ok(v), Err(e) => e };
        self.by_claude(system, prompt, read).or_else(|| self.by_spare(system, prompt, schema, read)).ok_or(e)
    }
}

fn strict(system: &str, schema: &Value) -> String { format!("{system}\n\nJawab HANYA dengan satu objek JSON yang mengikuti skema ini, tanpa teks lain:\n{schema}") }
fn parsed(t: &str, check: &dyn Fn(Value) -> Res<()>) -> Res<Value> { let v: Value = serde_json::from_str(object_in(t)?)?; check(v.clone())?; Ok(v) }

impl Brain for FreeBrain {
    fn ready(&self) -> bool { (self.secret)("openrouter.key").is_some() || self.standby() || self.has_spare() }
    fn available(&self) -> bool { self.free() || self.standby() || self.has_spare() }
    fn thrifty(&self) -> bool { !self.free() }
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
