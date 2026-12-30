//! AI gratis tambahan yang bekerja di samping Claude: DeepSeek dan kawan-kawan lewat OpenCode, serta Gemini lewat Antigravity.
//! Keduanya program resmi yang dijalankan apa adanya di bengkel, di folder kosong dan dengan semua alatnya dimatikan.
use crate::base::*;
use crate::brain::{Mate, Tired};
use crate::workshop::{Workshop, ANTIGRAVITY, OPENCODE};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

pub struct OpenCode { w: Arc<Workshop>, models: Mutex<(Vec<String>, i64)>, resting: Mutex<HashMap<String, i64>> }
pub struct Antigravity(pub Arc<Workshop>);

const FIRST: &str = "opencode/deepseek-v4.1-flash-free";

/// Hanya yang gratis; DeepSeek dan Qwen terbaru didahulukan. Nemotron dilewati karena pembuatnya hanya mengizinkan percobaan.
pub fn free_list(text: &str) -> Vec<String> {
    let mut all: Vec<String> = text.lines().map(str::trim).filter(|l| l.starts_with("opencode/") && (l.ends_with("-free") || *l == "opencode/big-pickle") && !l.contains("nemotron")).map(String::from).collect();
    all.sort_by_key(|m| (["deepseek", "qwen", "glm"].iter().position(|k| m.contains(k)).unwrap_or(9), std::cmp::Reverse(m.clone())));
    all
}
/// Isi jawaban dari aliran peristiwa JSON OpenCode, atau alasan kegagalannya.
pub fn spoken(out: &str) -> Result<String, String> {
    let mut text = String::new();
    for v in out.lines().filter_map(|l| serde_json::from_str::<Value>(l).ok()) {
        match v["type"].as_str() {
            Some("text") => text += &v["part"]["text"].text().unwrap_or_default(),
            Some("step_finish") if v["part"]["reason"] == "length" => return Err("jawaban terpotong".into()),
            Some("error") => return Err(v["error"]["data"]["message"].text().or(v["error"]["name"].text()).unwrap_or("galat tidak dikenal".into())),
            _ => (),
        }
    }
    if text.trim().is_empty() { Err("jawaban kosong".into()) } else { Ok(text) }
}
/// OpenCode terus mencoba sendiri saat ditolak; galatnya hanya muncul di catatan ini.
pub fn trouble(line: &str) -> Option<String> {
    if !line.contains("level=ERROR") || !line.contains("stream error") { return None }
    let t = line.split_once("error.error=")?.1.trim_start_matches('"');
    Some(t.split('"').next()?.trim_start_matches("AI_APICallError: ").into())
}
pub fn spent(why: &str) -> bool { let w = why.to_lowercase(); ["limit", "quota", "exhausted", "429"].iter().any(|k| w.contains(k)) }

impl OpenCode {
    pub fn new(w: Arc<Workshop>) -> OpenCode { OpenCode { w, models: Default::default(), resting: Default::default() } }
    fn config(system: &str) -> String {
        json!({"share": "disabled", "autoupdate": false, "snapshot": false, "permission": {"*": "deny"}, "agent": {"staf": {"mode": "primary", "prompt": system, "tools": {"*": false}}}}).to_string()
    }
    fn list(&self) -> Vec<String> {
        let mut m = self.models.lock().unwrap_or_else(|e| e.into_inner());
        if now() - m.1 > 12 * HOUR {
            let found = self.w.side(&[OPENCODE, "models", "opencode"], &[("OPENCODE_CONFIG_CONTENT", &Self::config(""))], &|_, _| false).map(|r| free_list(&r.out)).unwrap_or_default();
            // Daftar yang gagal diambil dicoba lagi sejam kemudian, bukan pada tiap tugas.
            *m = if found.is_empty() { (vec![FIRST.into()], now() - 11 * HOUR) } else { (found, now()) };
        }
        let rest = self.resting.lock().unwrap_or_else(|e| e.into_inner());
        m.0.iter().filter(|x| rest.get(*x).is_none_or(|t| *t < now())).cloned().collect()
    }
}
impl Mate for OpenCode {
    fn name(&self) -> &'static str { "OpenCode" }
    fn ready(&self) -> bool { self.w.bx.has_open_code() }
    fn models(&self) -> Vec<String> { let _ = self.list(); self.models.lock().unwrap_or_else(|e| e.into_inner()).0.iter().map(|m| m.trim_start_matches("opencode/").into()).collect() }
    fn answer(&self, model: &str, system: &str, prompt: &str) -> Result<(String, String), Tired> {
        let mut last = if model.is_empty() { Tired { why: "tidak ada model gratis".into(), rest: HOUR } } else { Tired { why: format!("{model} sedang istirahat atau sudah tidak gratis"), rest: MINUTE } };
        for m in self.list().into_iter().filter(|m| model.is_empty() || m.trim_start_matches("opencode/") == model).take(2) {
            let why = Mutex::new(None);
            let args = [OPENCODE, "run", "--pure", "--print-logs", "--log-level", "ERROR", "--format", "json", "--title", "tugas", "--agent", "staf", "-m", &m, "--", prompt];
            let r = self.w.side(&args, &[("OPENCODE_CONFIG_CONTENT", &Self::config(system))], &|l, bad| {
                if bad { if let Some(t) = trouble(l) { *why.lock().unwrap() = Some(t); return true } }
                false
            });
            let got = match (why.into_inner().unwrap(), r) { (Some(t), _) => Err(t), (None, Ok(r)) => spoken(&r.out), (None, Err(e)) => Err(e.text) };
            match got {
                Ok(t) => return Ok((m.trim_start_matches("opencode/").into(), t)),
                // Jatahnya berlaku untuk semua model sekaligus.
                Err(t) if spent(&t) => return Err(Tired { why: "Jatah gratis OpenCode untuk jaringan ini sedang habis".into(), rest: HOUR }),
                Err(t) => { self.resting.lock().unwrap().insert(m.clone(), now() + HOUR); last = Tired { why: format!("{m}: {}", take(&t, 160)), rest: 10 * MINUTE } }
            }
        }
        Err(last)
    }
}

/// Satu baris JSON berisi status akhir.
pub fn verdict(line: &str) -> Option<Value> { serde_json::from_str::<Value>(line).ok().filter(|v| v["status"].is_string()) }

impl Mate for Antigravity {
    fn name(&self) -> &'static str { "Antigravity" }
    fn ready(&self) -> bool { self.0.google_ready() }
    fn answer(&self, _: &str, system: &str, prompt: &str) -> Result<(String, String), Tired> {
        let ask = format!("--print={system}\n\n{prompt}");
        let args = [ANTIGRAVITY, "--settings", r#"{"permissions":{"deny":["*"]}}"#, &ask, "--output-format", "json", "--disable-slash-commands", "--no-server", "--print-timeout", "3m"];
        let r = self.0.side(&args, &[], &|l, bad| !bad && verdict(l).is_some()).map_err(|e| Tired { why: e.text, rest: 10 * MINUTE })?;
        let v = r.out.lines().find_map(verdict).or_else(|| serde_json::from_str(crate::brain::object_in(&r.out).ok()?).ok()).unwrap_or(Value::Null);
        let text = v["response"].text().unwrap_or_default();
        if v["status"] != "ERROR" && !text.trim().is_empty() { return Ok(("Gemini".into(), text)) }
        let why = v["error"].text().filter(|t| !t.is_empty()).unwrap_or_else(|| crate::sandbox::tail_of(&r));
        if why.contains("authenticat") || why.contains("sign in") { self.0.google_lost(); return Err(Tired { why: "Perlu masuk ulang ke akun Google di Bengkel".into(), rest: MINUTE }) }
        Err(Tired { rest: if spent(&why) { 3 * HOUR } else { 10 * MINUTE }, why: take(&why, 200) })
    }
}
