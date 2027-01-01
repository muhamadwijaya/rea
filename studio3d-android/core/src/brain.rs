use crate::base::*;
use base64::Engine;
use crate::gemini::Gemini;
use crate::model::{FreeAi, Mate as Record};
use crate::net::{Net, Req};
use crate::store::Store;
use crate::workshop::{is_gpt, GPT};
use serde::de::DeserializeOwned;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::{Arc, Condvar, Mutex};

pub type Secret = Arc<dyn Fn(&str) -> Option<String> + Send + Sync>;
/// Claude atau ChatGPT lewat akun langganan pemilik, tanpa API. None berarti sedang tidak tersedia.
pub trait Claude: Send + Sync {
    /// [model] di semua fungsi ini: opus, sonnet, atau haiku; kosong berarti Claude pilihan di Bengkel. "gpt" berarti ChatGPT pilihan di Bengkel, dan yang diawali "gpt-" model ChatGPT tertentu.
    fn ready(&self, model: &str) -> bool;
    /// Riset dengan akses web.
    fn research(&self, model: &str, system: &str, prompt: &str) -> Option<String>;
    /// Jawaban teks beserta token yang dipakai.
    fn answer(&self, model: &str, system: &str, prompt: &str) -> Option<(String, i64)>;
    /// Tidak sedang mengerjakan hal lain.
    fn idle(&self) -> bool { true }
}

/// AI gratis tambahan yang masuk dengan caranya sendiri. Jawabannya nama model dan teksnya.
pub trait Mate: Send + Sync {
    fn name(&self) -> &'static str;
    fn ready(&self) -> bool;
    /// [model] kosong: dipilihkan.
    fn answer(&self, model: &str, system: &str, prompt: &str) -> Result<(String, String), Tired>;
    /// Model gratis yang sudah diketahui tersedia.
    fn models(&self) -> Vec<String> { vec![] }
}
/// Alasan gagal dan lama istirahatnya dalam milidetik.
pub struct Tired { pub why: String, pub rest: i64 }

/// Otak yang dipilih pemilik untuk satu karyawan. ai kosong berarti dipilihkan; wait: lebih baik menunggu daripada digantikan AI lain.
#[derive(Debug, Clone, Default)]
pub struct Choice { pub ai: String, pub wait: bool }
impl Choice {
    fn parts(&self) -> (&str, &str) { self.ai.split_once(':').unwrap_or((&self.ai, "")) }
    /// Nama yang bisa dibaca pemilik.
    pub fn name(&self) -> String { match self.parts() { (CLAUDE, m) if !m.is_empty() => claude_name(m), (CHATGPT, m) if !m.is_empty() => format!("ChatGPT {m}"), (a, "") => a.into(), (_, m) => m.into() } }
    /// Model langganan pemilik yang dipilih, menurut sebutan di trait Claude; None bila bukan Claude atau ChatGPT.
    pub fn engine(&self) -> Option<&str> { match self.parts() { (CLAUDE, m) => Some(m), (CHATGPT, "") => Some(GPT), (CHATGPT, m) => Some(m), _ => None } }
    pub fn of(e: &crate::model::Employee) -> Choice { Choice { ai: e.brain.clone(), wait: e.brain_only } }
    pub fn known(ai: &str) -> bool {
        match ai.split_once(':') { None => ["", OPENROUTER, GEMINI, CLAUDE, CHATGPT, OPENCODE, "Antigravity"].contains(&ai), Some((CLAUDE, m)) => ["opus", "sonnet", "haiku"].contains(&m), Some((CHATGPT, m)) => m.starts_with("gpt-") && m.chars().all(|c| c.is_ascii_alphanumeric() || ".-".contains(c)), Some((a, m)) => [OPENROUTER, OPENCODE].contains(&a) && !m.is_empty() }
    }
}
/// Jawaban, AI yang membuatnya, dan alasan bila itu bukan AI pilihan pemilik.
#[derive(Debug, Clone, Default)]
pub struct Said<V = Value> { pub value: V, pub by: String, pub note: String }

pub trait Brain: Send + Sync {
    /// Kunci sudah diisi.
    fn ready(&self) -> bool;
    /// Tidak sedang menunggu jatah.
    fn available(&self) -> bool;
    fn research(&self, who: &Choice, system: &str, prompt: &str) -> Res<Said<String>>;
    /// Jawaban JSON menurut skema; [check] menolak isi yang tidak masuk akal supaya model lain dicoba.
    fn answer(&self, who: &Choice, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Said>;
    /// Untuk keputusan pimpinan: Claude didahulukan bila tersedia dan pemilik tidak memilih AI lain.
    fn lead(&self, who: &Choice, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Said> { self.answer(who, system, prompt, schema, check) }
    /// Riset benar-benar bisa membuka web, bukan sekadar mengingat.
    fn web(&self, _who: &Choice) -> bool { true }
    /// Jatah gratis habis dan Claude sedang menggantikan: tugas tambahan yang bisa dilewati sebaiknya dilewati.
    fn thrifty(&self) -> bool { false }
}

pub fn decide<T: Shape + DeserializeOwned>(b: &dyn Brain, who: &Choice, system: &str, prompt: &str, check: impl Fn(&T) -> Res<()>) -> Res<Said<T>> {
    let s = b.answer(who, system, prompt, T::schema(), &|v| check(&serde_json::from_value::<T>(v)?))?;
    Ok(Said { value: serde_json::from_value(s.value)?, by: s.by, note: s.note })
}

/// Satu model gratis. schema: menerima JSON Schema; json: hanya mode JSON biasa.
#[derive(Debug, Clone, PartialEq)]
pub struct FreeModel { pub id: String, pub schema: bool, pub json: bool, /** Bisa melihat gambar. */ pub eyes: bool }

const ROUTER: &str = "openrouter/free";
const REFRESH: i64 = 6 * HOUR;
const OPENROUTER: &str = "OpenRouter";
const GEMINI: &str = "Gemini";
const CLAUDE: &str = "Claude";
const CHATGPT: &str = "ChatGPT";
const OPENCODE: &str = "OpenCode";
fn claude_name(m: &str) -> String { let mut c = m.chars(); format!("Claude {}{}", c.next().map(|x| x.to_uppercase().to_string()).unwrap_or_default(), c.as_str()) }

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

    /// Menyimpan daftar model gratis AI lain supaya bisa dipilih pemilik; banyaknya dikembalikan.
    pub fn meet(&self) -> usize {
        let all: Vec<String> = self.mates.iter().filter(|m| m.ready()).flat_map(|m| m.models()).collect(); let n = all.len();
        if n > 0 { self.note(|a| a.open_code = all) } n
    }

    fn note(&self, f: impl FnOnce(&mut FreeAi)) {
        let day = Local::of(self.store.now()).date();
        self.store.update(|s| {
            if s.ai.day != day { s.ai.day = day; s.ai.calls = 0; s.ai.switches = 0; s.ai.claude_calls = 0; s.ai.claude_tokens = 0; s.ai.gpt_calls = 0; s.ai.gpt_tokens = 0; for m in s.ai.crew.values_mut() { m.calls = 0 } }
            f(&mut s.ai)
        })
    }
    fn pause(&self, until: i64, why: &str) -> Fail { self.note(|a| { a.blocked_until = until; a.note = why.into() }); paused(why) }

    /// Menjawab pertanyaan tentang gambar dengan model gratis yang bisa melihat, untuk saat Gemini tidak bisa dipakai.
    pub fn look(&self, ask: &str, pictures: &[(String, Vec<u8>)], schema: &Value) -> Res<Value> {
        self.ask("", "Kamu pemeriksa gambar yang teliti. Jawab hanya dengan JSON sesuai skemanya.", &format!("{ask}\n\nSkema jawaban:\n{schema}"), pictures, Some(schema), &|t| Ok(serde_json::from_str(object_in(t)?)?)).map(|x| x.0)
    }

    /// [one] membatasi ke satu model gratis pilihan pemilik. Bila ada [pictures], hanya model yang bisa melihat yang ditanya. Jawabannya beserta nama modelnya.
    fn ask(&self, one: &str, system: &str, prompt: &str, pictures: &[(String, Vec<u8>)], schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<(Value, String)> {
        let key = (self.secret)("openrouter.key").ok_or_else(|| fail("Kunci OpenRouter belum diisi di Pengaturan"))?;
        if self.store.now() < self.store.get().ai.blocked_until { return Err(paused(self.store.get().ai.note.clone())) }
        if self.resting.lock().unwrap().get(one).is_some_and(|t| *t > self.store.now()) { return Err(paused(format!("{one} sedang istirahat setelah gagal"))) }
        let mut tried: Vec<String> = vec![];
        let mut last = "tidak ada jawaban".to_string();
        // Putaran kedua memakai daftar terbaru, untuk model yang baru muncul sejak daftar terakhir.
        for round in 0..2 {
            if (!one.is_empty() || !pictures.is_empty()) && !tried.is_empty() { break }
            let (empty, at) = { let m = self.models.lock().unwrap(); (m.0.is_empty(), m.1) };
            if round == 1 || empty || self.store.now() - at > REFRESH {
                if let Err(e) = self.refresh() { if empty { return Err(paused(format!("Daftar model OpenRouter tidak bisa diambil: {e}"))) } }
            }
            let mut queue: Vec<FreeModel> = self.models.lock().unwrap().0.iter().filter(|m| !tried.contains(&m.id) && (one.is_empty() || m.id == one) && (pictures.is_empty() || m.eyes)).cloned().collect();
            let now = self.store.now();
            { let rest = self.resting.lock().unwrap(); queue.sort_by_key(|m| rest.get(&m.id).copied().filter(|t| *t > now).unwrap_or(0)); }
            for m in queue {
                tried.push(m.id.clone());
                let (why, rest) = match self.call(&key, &m, system, prompt, pictures, schema) {
                    Ok(text) => match read(&text) {
                        Ok(v) => {
                            self.resting.lock().unwrap().remove(&m.id);
                            self.note(|a| { a.calls += 1; a.last_model = m.id.clone(); a.blocked_until = 0; a.note.clear() }); self.did(OPENROUTER, &m.id, None);
                            return Ok((v, m.id));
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
        // Satu model atau pemeriksa gambar yang bermasalah tidak menghentikan model gratis lain.
        if !pictures.is_empty() { return Err(paused(format!("Pemeriksa gambar gratis belum bisa dipakai: {last}"))) }
        if !one.is_empty() { return Err(paused(if tried.is_empty() { format!("{one} sudah tidak gratis di OpenRouter") } else { last })) }
        Err(self.pause(self.store.now() + 10 * MINUTE, &format!("Semua {} model gratis sedang bermasalah, dicoba lagi otomatis. Terakhir {last}", tried.len())))
    }

    fn call(&self, key: &str, m: &FreeModel, system: &str, prompt: &str, pictures: &[(String, Vec<u8>)], schema: Option<&Value>) -> Result<String, Miss> {
        let content = if pictures.is_empty() { json!(prompt) } else {
            let mut all = vec![json!({"type": "text", "text": prompt})];
            for (label, b) in pictures { if let Some(mime) = crate::gemini::picture_type(b) { all.push(json!({"type": "text", "text": label})); all.push(json!({"type": "image_url", "image_url": {"url": format!("data:{mime};base64,{}", base64::engine::general_purpose::STANDARD.encode(b))}})) } }
            json!(all)
        };
        let mut body = json!({"model": m.id, "max_tokens": 12000, "messages": [{"role": "system", "content": system}, {"role": "user", "content": content}]});
        if let Some(s) = schema {
            if m.schema { body["response_format"] = json!({"type": "json_schema", "json_schema": {"name": "jawaban", "strict": true, "schema": s}}) }
            else if m.json { body["response_format"] = json!({"type": "json_object"}) }
        }
        let skip = |why: &str, minutes: i64| Err(Miss::Skip(why.into(), minutes * MINUTE));
        let mut waited = false;
        loop {
            let Ok(r) = self.net.raw(Req::json(format!("{}/chat/completions", self.base), &body).header("Authorization", format!("Bearer {key}"))) else { return skip("koneksi gagal", 2) };
            // OpenRouter bisa mengirim galat di dalam jawaban 200.
            crate::base::meter::free(r.json["usage"]["total_tokens"].long());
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
    /// Langganan pemilik yang siap mengambil alih, yang didahulukan lebih dulu.
    fn chiefs(&self) -> Vec<(&'static str, &'static str)> { if self.store.get().company.claude_backup { self.order().into_iter().filter(|c| self.claude.ready(c.1)).collect() } else { vec![] } }
    fn order(&self) -> [(&'static str, &'static str); 2] { if self.store.get().company.gpt_first { [(CHATGPT, GPT), (CLAUDE, "")] } else { [(CLAUDE, ""), (CHATGPT, GPT)] } }
    fn standby(&self) -> bool { !self.chiefs().is_empty() }
    /// Ada karyawan yang oleh pemilik memang diberi otak Claude atau ChatGPT.
    fn employed(&self) -> bool { self.store.get().staff.iter().any(|e| Choice::of(e).engine().is_some_and(|m| self.claude.ready(m))) }

    fn by_chief(&self, skip: &[&str], system: &str, prompt: &str, read: &dyn Fn(&str) -> Res<Value>) -> Option<(Value, String)> { self.chiefs().into_iter().filter(|c| !skip.contains(&c.0)).find_map(|c| self.ask_claude(c.1, system, prompt, read)) }
    fn claude_called(&self, model: &str) -> String {
        if model == GPT { let m = self.store.get().company.gpt_model.clone(); return if m.is_empty() { CHATGPT.into() } else { format!("{CHATGPT} {m}") } }
        if is_gpt(model) { return format!("{CHATGPT} {model}") }
        if model.is_empty() { claude_name(&self.store.get().company.claude_model) } else { claude_name(model) }
    }
    fn ask_claude(&self, model: &str, system: &str, prompt: &str, read: &dyn Fn(&str) -> Res<Value>) -> Option<(Value, String)> {
        let mut more = String::new();
        for _ in 0..2 {
            let (text, tokens) = self.claude.answer(model, system, &format!("{prompt}{more}"))?; crate::base::meter::paid(tokens);
            let who = if is_gpt(model) { CHATGPT } else { CLAUDE };
            self.note(|a| { if who == CLAUDE { a.claude_calls += 1; a.claude_tokens += tokens } else { a.gpt_calls += 1; a.gpt_tokens += tokens } a.last_model = who.into() }); self.did(who, "langganan pemilik", None);
            match read(&text) { Ok(v) => return Some((v, self.claude_called(model))), Err(e) => more = format!("\n\nJawabanmu sebelumnya ditolak pemeriksa: {}. Perbaiki.", take(&e.text, 200)) }
        }
        None
    }

    /// Langganan yang bisa membuka web untuk orang ini.
    fn browsers<'a>(&self, who: &'a Choice) -> Vec<&'a str> { match who.engine() { Some(m) => vec![m], None if who.ai.is_empty() => self.order().map(|c| c.1).to_vec(), None => vec![] } }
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
    fn by_spare(&self, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<(Value, String)> {
        let g = self.spare.as_ref().ok_or_else(|| fail("Gemini belum diisi"))?;
        match g.write(system, prompt, schema).and_then(|t| read(&t)) {
            Ok(v) => { self.did(GEMINI, "Google AI Studio", None); let by = "Gemini (Google AI Studio)"; self.note(|a| a.last_model = by.into()); Ok((v, by.into())) }
            // Jatah gratisnya habis atau jawabannya kacau: jangan dibombardir.
            Err(e) => { self.did(GEMINI, "", Some(&Tired { why: take(&e.text, 200), rest: if e.kind == Kind::Invalid { MINUTE } else { 30 * MINUTE } })); Err(paused(e.text)) }
        }
    }
    fn by_mate(&self, m: &dyn Mate, model: &str, system: &str, prompt: &str, read: &dyn Fn(&str) -> Res<Value>) -> Res<(Value, String)> {
        let tired = match m.answer(model, system, prompt) {
            Ok((model, text)) => match read(&text) {
                Ok(v) => { self.did(m.name(), &model, None); let all = m.models(); if !all.is_empty() { self.note(|a| a.open_code = all) } let by = format!("{model} ({})", m.name()); self.note(|a| a.last_model = by.clone()); return Ok((v, by)) }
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
        // Jatah OpenRouter habis: langganan pemilik langsung mengambil alih, dan yang lain membantu bila ia sedang sibuk.
        else if let Some(c) = self.chiefs().first() { all.push((c.0, 1, 0)) }
        for m in &self.mates { if self.rested(m.name()) && m.ready() { all.push((m.name(), 1, 1)) } }
        if self.has_spare() { all.push((GEMINI, 1, 2)) }
        all
    }
    /// Tempat kosong pada AI yang paling longgar di antara yang [ok]; menunggu bila semuanya sedang bekerja.
    fn seat(&self, ok: &dyn Fn(&str) -> bool) -> Option<Seat<'_>> {
        loop {
            let open: Vec<_> = self.roster().into_iter().filter(|x| ok(x.0)).collect();
            if open.is_empty() { return None }
            let calls = |n: &str| self.store.get().ai.crew.get(n).map_or(0, |m| m.calls);
            let mut held = self.seats.0.lock().unwrap_or_else(|e| e.into_inner());
            let load = |n: &str| held.get(n).copied().unwrap_or(0);
            let best = open.iter().filter(|x| load(x.0) < x.1 && (![CLAUDE, CHATGPT].contains(&x.0) || open.len() == 1 || self.claude.idle()))
                .min_by_key(|x| (x.2, load(x.0), calls(x.0))).map(|x| x.0);
            if let Some(n) = best { *held.entry(n).or_insert(0) += 1; return Some(Seat(self, n)) }
            // Batas waktunya supaya AI yang baru selesai beristirahat ikut terlihat.
            drop(self.seats.1.wait_timeout(held, std::time::Duration::from_secs(3)));
        }
    }

    /// Semua AI gratis bekerja bersamaan: tiap tugas diberikan kepada yang longgar, dan yang gagal langsung digantikan AI lain.
    /// Claude memimpin, dan mengambil alih begitu jatah OpenRouter habis atau yang gratis tidak ada yang bisa.
    /// [skip]: yang baru saja gagal untuk tugas ini.
    fn think(&self, skip: Option<&'static str>, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<(Value, String)> {
        let mut tried: Vec<&'static str> = skip.into_iter().collect(); let mut why: Option<Fail> = None;
        while let Some(seat) = self.seat(&|n| !tried.contains(&n)) {
            tried.push(seat.1);
            match self.sit(seat.1, "", system, prompt, schema, read) { Ok(v) => return Ok(v), Err(e) => if why.is_none() || seat.1 == OPENROUTER { why = Some(e) } }
        }
        if let Some(v) = self.by_chief(&tried, system, prompt, read) { return Ok(v) }
        let ai = self.store.get().ai.clone();
        Err(why.unwrap_or_else(|| if ai.blocked_until > self.store.now() { paused(ai.note) } else if self.ready() { paused("Semua AI sedang beristirahat") } else { fail("Belum ada AI yang masuk. Hubungkan OpenRouter di Pengaturan atau pasang regu AI di Bengkel") }))
    }

    /// Mengerjakan satu tugas dengan AI bernama [ai].
    fn sit(&self, ai: &str, model: &str, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<(Value, String)> {
        match ai {
            OPENROUTER => self.ask(model, system, prompt, &[], schema, read),
            GEMINI => self.by_spare(system, prompt, schema, read),
            CLAUDE => self.ask_claude(model, system, prompt, read).ok_or_else(|| paused("Claude sedang tidak bisa menjawab")),
            CHATGPT => self.ask_claude(if model.is_empty() { GPT } else { model }, system, prompt, read).ok_or_else(|| paused("ChatGPT sedang tidak bisa menjawab")),
            n => self.mates.iter().find(|m| m.name() == n).map(|m| self.by_mate(m.as_ref(), model, system, prompt, read)).unwrap_or_else(|| Err(paused("AI tidak ditemukan"))),
        }
    }

    /// Dengan AI pilihan pemilik lebih dulu. Bila ia tidak bisa, digantikan AI lain beserta alasannya, atau ditunggu bila pemilik memilih begitu.
    fn work(&self, who: &Choice, system: &str, prompt: &str, schema: Option<&Value>, read: &dyn Fn(&str) -> Res<Value>) -> Res<Said> {
        let (ai, model) = who.parts();
        if ai.is_empty() { let (value, by) = self.think(None, system, prompt, schema, read)?; return Ok(Said { value, by, note: String::new() }) }
        let got = if let Some(engine) = who.engine() {
            // Bengkel mengerjakan tugas langganan satu per satu, jadi antreannya di sana.
            if self.claude.ready(engine) { self.sit(ai, model, system, prompt, schema, read) } else { Err(paused("belum masuk di Bengkel, atau jatah langganannya sedang habis")) }
        } else {
            match self.seat(&|n| n == ai) { Some(_seat) => self.sit(ai, model, system, prompt, schema, read), None => Err(paused(self.absent(ai))) }
        };
        let e = match got { Ok((value, by)) => return Ok(Said { value, by, note: String::new() }), Err(e) => e };
        let note = format!("{} sedang tidak bisa dipakai: {}", who.name(), take(&e.text, 200));
        if who.wait { return Err(paused(format!("{note}. Tugasnya menunggu, sesuai pilihanmu"))) }
        let skip = [CLAUDE, CHATGPT, GEMINI].into_iter().chain(self.mates.iter().map(|m| m.name())).find(|n| *n == ai);
        let (value, by) = self.think(skip, system, prompt, schema, read)?;
        Ok(Said { value, by, note })
    }
    /// Kenapa AI itu sedang tidak ada di daftar kerja.
    fn absent(&self, ai: &str) -> String {
        let a = self.store.get().ai.clone();
        let why = if ai == OPENROUTER { a.note.clone() } else { a.crew.get(ai).filter(|m| m.rest_until > self.store.now()).map(|m| m.note.clone()).unwrap_or_default() };
        if why.is_empty() { "belum dipasang atau belum masuk".into() } else { why }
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

fn strict(system: &str, schema: &Value) -> String { format!("{system}\n\nJawab HANYA dengan satu objek JSON yang mengikuti skema ini, tanpa teks lain. Semua isian wajib ada; pilihan dipisah garis tegak:\n{}", outline(schema)) }
/// Skema dalam bentuk ringkas. Artinya sama dengan JSON Schema-nya, tetapi tokennya jauh lebih sedikit.
fn outline(s: &Value) -> String {
    if let Some(e) = s["enum"].as_array() { return e.iter().filter_map(|x| x.as_str()).collect::<Vec<_>>().join("|") }
    match s["type"].as_str() {
        Some("object") => format!("{{{}}}", s["properties"].as_object().map(|p| p.iter().map(|(k, v)| format!("\"{k}\":{}", outline(v))).collect::<Vec<_>>().join(",")).unwrap_or_default()),
        Some("array") => format!("[{}]", outline(&s["items"])),
        Some("integer") => "bulat".into(), Some("boolean") => "true|false".into(), Some("string") => "teks".into(), _ => "apa saja".into(),
    }
}
fn parsed(t: &str, check: &dyn Fn(Value) -> Res<()>) -> Res<Value> { let v: Value = serde_json::from_str(object_in(t)?)?; check(v.clone())?; Ok(v) }

impl Brain for FreeBrain {
    fn ready(&self) -> bool { (self.secret)("openrouter.key").is_some() || self.standby() || self.employed() || self.spare.as_ref().is_some_and(|g| g.ready()) || self.mates.iter().any(|m| m.ready()) }
    fn available(&self) -> bool { !self.roster().is_empty() || self.standby() || self.employed() }
    fn thrifty(&self) -> bool { !self.free() && !self.mates.iter().any(|m| self.rested(m.name()) && m.ready()) }
    fn web(&self, who: &Choice) -> bool { let (ai, model) = who.parts(); _ = (ai, model); self.store.get().company.claude_research && self.browsers(who).iter().any(|m| self.claude.ready(m)) }
    fn research(&self, who: &Choice, system: &str, prompt: &str) -> Res<Said<String>> {
        for m in self.browsers(who) { if let Some(value) = self.claude.research(m, system, prompt) { return Ok(Said { value, by: self.claude_called(m), note: String::new() }) } }
        let system = format!("{system}\nKamu tidak punya akses web saat ini. Pakai hanya data yang diberikan dan pengetahuan umum; tandai jelas mana yang perkiraan, dan jangan menyebut sumber yang tidak ada di data.");
        let s = self.work(who, &system, prompt, None, &|t| Ok(Value::String(t.into())))?;
        Ok(Said { value: s.value.text().unwrap_or_default(), by: s.by, note: s.note })
    }
    fn answer(&self, who: &Choice, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Said> {
        self.work(who, &strict(system, &schema), prompt, Some(&schema), &|t| parsed(t, check))
    }
    fn lead(&self, who: &Choice, system: &str, prompt: &str, schema: Value, check: &dyn Fn(Value) -> Res<()>) -> Res<Said> {
        if who.ai.is_empty() { if let Some((value, by)) = self.by_chief(&[], &strict(system, &schema), prompt, &|t| parsed(t, check)) { return Ok(Said { value, by, note: String::new() }) } }
        self.answer(who, system, prompt, schema, check)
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
        wanted.then(|| (m["created"].long(), FreeModel { schema: has("structured_outputs"), json: has("response_format"), eyes: m["architecture"]["input_modalities"].items().iter().any(|v| v == "image"), id }))
    }).collect();
    found.sort_by_key(|(at, m)| (m.id == ROUTER, !m.schema, !m.json, -at));
    found.into_iter().map(|f| f.1).collect()
}
