use crate::base::*;
use crate::brain::Secret;
use crate::audio;
use crate::model::VoiceEngine;
use crate::net::{Net, Req};
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::path::Path;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SpokenWord { pub text: String, pub start: f64, pub end: f64 }

/// Terlalu singkat untuk naskahnya: pasti ada yang belum terucap.
fn hurried(line: &str, clip: &[f32]) -> bool { (clip.len() as f32 / audio::RATE as f32) < line.chars().count() as f32 / 26.0 }

/// Google AI Studio: suara narator dan transkrip. Keduanya punya tingkat gratis.
pub struct Gemini { pub net: Net, pub secret: Secret, pub base: String }

impl Gemini {
    pub fn new(secret: Secret, base: &str) -> Gemini { Gemini { net: Net::new(15), secret, base: base.into() } }
    pub fn ready(&self) -> bool { (self.secret)("gemini.key").is_some() }
    fn key(&self) -> Res<String> { (self.secret)("gemini.key").ok_or_else(|| fail("Kunci Google AI Studio belum diisi di Pengaturan")) }

    /// Membacakan [lines] dengan satu mesin, satu rekaman 48 kHz per baris. Galat Later berarti jatah, kunci, atau jaringan; naskahnya sendiri tidak bermasalah.
    pub fn read(&self, lines: &[String], voice: &str, style: &str, engine: VoiceEngine) -> Res<Vec<Vec<f32>>> {
        match engine {
            VoiceEngine::LIVE => crate::live::read(&self.base, &self.key()?, lines, voice, style),
            // Satu permintaan untuk seluruh naskah: hemat jatah gratis dan nadanya menyambung antarbaris.
            _ => {
                let (clips, whole) = self.say(lines, voice, style, engine)?; if whole { return Ok(clips) }
                // Rekaman yang berhenti sebelum naskahnya selesai, atau batas barisnya meleset, dibuat ulang dalam dua bagian yang lebih pendek.
                let mut out = vec![]; for part in lines.chunks(lines.len().div_ceil(2).max(1)) { let (x, ok) = self.say(part, voice, style, engine)?; if !ok && part.iter().zip(&x).any(|(l, c)| hurried(l, c)) { return Err(fail(format!("{} berhenti sebelum naskahnya selesai", engine.label()))) } out.extend(x) }
                Ok(out)
            }
        }
    }
    /// Satu rekaman dan apakah semua barisnya terdengar utuh.
    fn say(&self, lines: &[String], voice: &str, style: &str, engine: VoiceEngine) -> Res<(Vec<Vec<f32>>, bool)> {
        let x = audio::read_wav(&self.tts(&lines.join(" <long pause> "), voice, style, engine)?)?; let clips = audio::split(&x, lines);
        let mut pace: Vec<f32> = lines.iter().zip(&clips).map(|(l, c)| c.len() as f32 / l.chars().count().max(1) as f32).collect(); let mine = pace.clone(); pace.sort_by(f32::total_cmp); let mid = pace[pace.len() / 2];
        // Baris pendek wajar lebih cepat atau lambat, jadi hanya baris panjang yang dibandingkan.
        let even = lines.iter().zip(&mine).all(|(l, p)| l.chars().count() < 40 || (mid * 0.5..mid * 2.0).contains(p));
        let whole = even && !audio::abrupt(&x) && lines.iter().zip(&clips).all(|(l, c)| !hurried(l, c)); Ok((clips, whole))
    }

    fn tts(&self, text: &str, voice: &str, style: &str, engine: VoiceEngine) -> Res<Vec<u8>> {
        let r = self.interact(&json!({
            "model": if engine == VoiceEngine::STUDIO { "gemini-3.8-flash-tts" } else { "gemini-3.8-flash-lite-tts" },
            "input": [{"type": "user_input", "content": [{"type": "text", "text": text, "annotations": [{"type": "speech_metadata", "style": style}]}]}],
            "response_format": {"type": "audio"},
            "generation_config": {"speech_config": [{"voice": voice}]},
        })).map_err(|e| {
            let code = match &e.kind { Kind::Refused(c) => c.as_str(), _ => "" };
            if matches!(code, "401" | "403") || e.text.contains("API key") { later(format!("Kunci Google AI Studio kosong atau ditolak, periksa di Pengaturan: {e}")) }
            // Naskah yang ditolak tidak akan diterima bila ditunggu.
            else if matches!(code, "400" | "invalid_request") { fail(format!("Gemini menolak naskah ini: {e}")) }
            else { later(format!("Jatah {} habis atau layanannya bermasalah: {e}", engine.label())) }
        })?;
        let data = output(&r).iter().rev().find(|c| c["type"] == "audio").and_then(|c| c["data"].text()).ok_or_else(|| fail("Gemini tidak mengirim suara"))?;
        base64::engine::general_purpose::STANDARD.decode(data).map_err(|_| fail("Suara Gemini tidak terbaca"))
    }

    /// Jawaban teks; dipakai sebagai cadangan gratis kedua untuk otak karyawan.
    pub fn write(&self, system: &str, prompt: &str, schema: Option<&Value>) -> Res<String> {
        let mut last = fail("Gemini tidak menjawab");
        for model in ["gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite"] {
            let mut body = json!({"model": model, "input": [{"type": "text", "text": format!("{system}\n\n{prompt}")}]});
            if let Some(s) = schema { body["response_format"] = json!({"type": "text", "mime_type": "application/json", "schema": s}) }
            match self.interact(&body) {
                Ok(r) => { let t: String = output(&r).iter().filter_map(|c| c["text"].text()).collect(); if !t.trim().is_empty() { return Ok(t) } }
                Err(e) => last = e,
            }
        }
        Err(last)
    }

    /// Menjawab pertanyaan tentang beberapa gambar sekaligus. Tiap gambar didahului keterangannya.
    pub fn look(&self, ask: &str, pictures: &[(String, Vec<u8>)], schema: &Value) -> Res<Value> {
        let mut input = vec![json!({"type": "text", "text": ask})];
        for (label, b) in pictures {
            let Some(mime) = picture_type(b) else { continue };
            input.push(json!({"type": "text", "text": label}));
            input.push(json!({"type": "image", "data": base64::engine::general_purpose::STANDARD.encode(b), "mime_type": mime}));
        }
        let mut last = fail("Gemini tidak menjawab");
        for model in ["gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite"] {
            match self.interact(&json!({"model": model, "input": input, "response_format": {"type": "text", "mime_type": "application/json", "schema": schema}})) {
                Ok(r) => { let t: String = output(&r).iter().filter_map(|c| c["text"].text()).collect(); if let Some(v) = crate::brain::object_in(&t).ok().and_then(|j| serde_json::from_str(j).ok()) { return Ok(v) } }
                Err(e) => last = e,
            }
        }
        Err(last)
    }

    /// Menonton video YouTube publik lewat alamatnya, lalu menuliskan isinya.
    pub fn watch(&self, url: &str, ask: &str) -> Res<String> {
        let mut last = fail("Gemini tidak menjawab");
        for model in ["gemini-3.8-flash", "gemini-3.5-flash-lite"] {
            match self.interact(&json!({"model": model, "input": [{"type": "text", "text": ask}, {"type": "video", "uri": url}]})) {
                Ok(r) => { let t: String = output(&r).iter().filter_map(|c| c["text"].text()).collect(); if !t.trim().is_empty() { return Ok(t) } }
                Err(e) => last = e,
            }
        }
        Err(last)
    }

    /// Transkrip dengan waktu tiap kata, dalam detik sejak awal [audio]. Bahasa dideteksi sendiri.
    pub fn transcribe(&self, audio: &Path, mime: &str) -> Res<Vec<SpokenWord>> {
        let size = std::fs::metadata(audio)?.len();
        let start = self.net.send(
            Req::json(format!("{}/upload/v1beta/files", self.base), &json!({"file": {"display_name": "audio"}})).header("x-goog-api-key", self.key()?)
                .header("X-Goog-Upload-Protocol", "resumable").header("X-Goog-Upload-Command", "start")
                .header("X-Goog-Upload-Header-Content-Length", size.to_string()).header("X-Goog-Upload-Header-Content-Type", mime),
        )?;
        let session = start.header("X-Goog-Upload-URL").ok_or_else(|| refused("Google tidak memberi alamat unggah"))?;
        let file = self.net.send(Req::file("POST", session, audio, mime).header("X-Goog-Upload-Offset", "0").header("X-Goog-Upload-Command", "upload, finalize"))?.json["file"].clone();
        let heard = self.interact(&json!({
            "model": "gemini-transcribe-1",
            "input": [{"type": "audio", "uri": file["uri"], "mime_type": mime}],
            "generation_config": {"transcription_config": {"language_codes": [], "mode": {"type": "verbatim", "timestamp_granularities": ["word"]}}},
        }));
        // Berkas dihapus dari Google segera setelah dipakai; bila gagal, Google menghapusnya sendiri setelah 48 jam.
        if let (Some(name), Ok(key)) = (file["name"].text(), self.key()) { let _ = self.net.raw(Req::delete(format!("{}/v1beta/{name}", self.base)).header("x-goog-api-key", key)); }
        let seconds = |v: &Value| v.text().and_then(|t| t.trim_end_matches('s').parse::<f64>().ok());
        Ok(output(&heard?).iter().flat_map(|c| c["annotations"].items()).filter(|a| a["type"] == "word_info").filter_map(|w| {
            let text = w["text"].text()?.trim().to_string();
            if text.is_empty() { return None }
            Some(SpokenWord { text, start: seconds(&w["start_offset"])?, end: seconds(&w["end_offset"])? })
        }).collect())
    }

    fn interact(&self, body: &Value) -> Res<Value> {
        let r = self.net.send(Req::json(format!("{}/v1beta/interactions", self.base), body).header("x-goog-api-key", self.key()?).header("Api-Revision", "2026-05-20"))?.json; crate::base::meter::free(r["usage"]["total_tokens"].long()); Ok(r)
    }
}

/// Jenis gambar menurut isinya, bukan nama berkasnya.
pub fn picture_type(b: &[u8]) -> Option<&'static str> {
    if b.starts_with(b"\x89PNG") { Some("image/png") } else if b.starts_with(&[0xFF, 0xD8]) { Some("image/jpeg") } else if b.len() > 12 && &b[..4] == b"RIFF" && &b[8..12] == b"WEBP" { Some("image/webp") } else { None }
}

fn output(r: &Value) -> Vec<Value> {
    r["steps"].items().iter().filter(|s| s["type"] == "model_output").flat_map(|s| s["content"].items().to_vec()).collect()
}
