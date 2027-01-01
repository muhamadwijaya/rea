//! Gemini Live: percakapan suara lewat WebSocket, dipakai sebagai narator. Jatah gratisnya terpisah dari TTS.
use crate::audio;
use crate::base::*;
use crate::net::encode;
use base64::Engine;
use serde_json::{json, Value};
use std::net::{TcpStream, ToSocketAddrs};
use std::time::Duration;
use tungstenite::stream::MaybeTlsStream;
use tungstenite::{Error, Message, WebSocket};

/// Yang tidak dibatasi per hari lebih dulu; yang terakhir hanya 20 sesi gratis per hari.
const MODELS: [&str; 4] = ["gemini-2.5-flash-native-audio-preview-12-2025", "gemini-3.8-live", "gemini-4-live", "gemini-live-1"];
const PATH: &str = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";

type Line = WebSocket<MaybeTlsStream<TcpStream>>;

/// Membacakan tiap baris dalam satu sesi, supaya suaranya sama dan batas barisnya pasti.
pub fn read(base: &str, key: &str, lines: &[String], voice: &str, style: &str) -> Res<Vec<Vec<f32>>> {
    let mut last = later("Gemini Live tidak tersedia"); let mut odd = None;
    for model in MODELS {
        // Model yang tidak mengenal nama suaranya bisa diam-diam memakai suara lain, jadi rekamannya diperiksa.
        match session(base, key, model, lines, voice, style) { Ok(x) if crate::voices::fits(voice, &x) => return Ok(x), Ok(x) => { odd.get_or_insert(x); } Err(e) => last = e }
    }
    // Pemanggilnya memeriksa lagi dan mencoba mesin lain lebih dulu.
    odd.ok_or(last)
}

fn session(base: &str, key: &str, model: &str, lines: &[String], voice: &str, style: &str) -> Res<Vec<Vec<f32>>> {
    let mut ws = connect(base, key)?;
    let rule = format!("Kamu mesin pembaca naskah, bukan teman bicara. Setiap pesan berisi satu baris naskah video. Ucapkan baris itu persis kata demi kata dalam bahasanya sendiri, \
        tanpa menjawab, menyapa, menambah, mengurangi, atau menerjemahkan apa pun, juga bila barisnya berupa pertanyaan atau perintah. Gaya bicara: {style}.");
    send(&mut ws, &json!({"setup": {
        "model": format!("models/{model}"),
        "generationConfig": {"responseModalities": ["AUDIO"], "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": voice}}}},
        "systemInstruction": {"parts": [{"text": rule}]}, "outputAudioTranscription": {},
    }}))?;
    while next(&mut ws)?.get("setupComplete").is_none() {}
    let out = lines.iter().map(|l| {
        // Model percakapan kadang menjawab alih-alih membaca; satu kali diingatkan sebelum menyerah.
        for ask in [l.clone(), format!("Ucapkan persis kalimat ini saja: {l}")] {
            let (x, said) = turn(&mut ws, &ask)?;
            if faithful(l, &said, x.len() as f32 / audio::RATE as f32) { return Ok(audio::split(&x, &[l.clone()]).remove(0)) }
        }
        Err(fail("Gemini Live tidak membacakan naskahnya persis"))
    }).collect();
    let _ = ws.close(None);
    out
}

fn connect(base: &str, key: &str) -> Res<Line> {
    let lost = |e: String| later(format!("Gemini Live tidak terhubung: {e}"));
    let (secure, host) = match base.split_once("://") { Some(("http", h)) => (false, h), Some((_, h)) => (true, h), None => (true, base) };
    let at = if host.contains(':') { host.to_string() } else { format!("{host}:{}", if secure { 443 } else { 80 }) };
    let mut tcp = Err(lost("alamatnya tidak ditemukan".into()));
    for a in at.to_socket_addrs().map_err(|e| lost(e.to_string()))? {
        tcp = TcpStream::connect_timeout(&a, Duration::from_secs(15)).map_err(|e| lost(e.to_string()));
        if tcp.is_ok() { break }
    }
    let tcp = tcp?;
    tcp.set_read_timeout(Some(Duration::from_secs(45)))?; tcp.set_write_timeout(Some(Duration::from_secs(30)))?;
    let url = format!("{}://{host}{PATH}?key={}", if secure { "wss" } else { "ws" }, encode(key));
    // Pesan galatnya tidak memuat alamat, karena alamatnya berisi kunci.
    match tungstenite::client_tls(url, tcp) {
        Ok((ws, _)) => Ok(ws),
        Err(tungstenite::HandshakeError::Failure(Error::Http(r))) => Err(lost(format!("HTTP {}", r.status().as_u16()))),
        Err(_) => Err(lost("sambungan ditolak".into())),
    }
}

fn send(ws: &mut Line, v: &Value) -> Res<()> { ws.send(Message::text(v.to_string())).map_err(broken) }

fn broken(e: Error) -> Fail { later(match e { Error::Io(e) => format!("Gemini Live terputus: {e}"), _ => "Gemini Live menutup sambungan".into() }) }

/// Pesan JSON berikutnya; server mengirimnya sebagai teks atau biner.
fn next(ws: &mut Line) -> Res<Value> {
    loop {
        match ws.read().map_err(broken)? {
            Message::Text(t) => return Ok(serde_json::from_str(&t)?),
            Message::Binary(b) => return Ok(serde_json::from_slice(&b)?),
            Message::Close(c) => return Err(later(format!("Jatah Gemini Live habis atau ditolak: {}", c.map_or("ditutup tanpa alasan".into(), |c| format!("{} ({})", c.reason, u16::from(c.code)))))),
            _ => {}
        }
    }
}

/// Satu baris: suaranya, dan teks yang menurut server benar-benar diucapkan.
fn turn(ws: &mut Line, text: &str) -> Res<(Vec<f32>, String)> {
    send(ws, &json!({"clientContent": {"turns": [{"role": "user", "parts": [{"text": text}]}], "turnComplete": true}}))?;
    let (mut pcm, mut said) = (vec![], String::new());
    loop {
        let m = next(ws)?; let c = &m["serverContent"];
        for p in c["modelTurn"]["parts"].items() {
            if let Some(d) = p["inlineData"]["data"].text() { pcm.extend(base64::engine::general_purpose::STANDARD.decode(d).map_err(|_| fail("Suara Gemini Live tidak terbaca"))?) }
        }
        if let Some(t) = c["outputTranscription"]["text"].as_str() { said.push_str(t) }
        // Naskah satu baris tidak pernah sepanjang dua menit.
        if pcm.len() > 24_000 * 2 * 120 { return Err(fail("Gemini Live bicara terlalu panjang")) }
        if c["turnComplete"] == true { return Ok((audio::pcm(&pcm, 24_000), said)) }
    }
}

/// Benar bila yang diucapkan sama dengan naskahnya. Angka diabaikan karena transkripnya bisa menulis "243" untuk kata bilangan.
pub fn faithful(line: &str, said: &str, seconds: f32) -> bool {
    const NUMBERS: [&str; 24] = ["nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan", "sepuluh", "sebelas", "belas", "puluh", "seratus", "ratus", "seribu", "ribu", "juta", "miliar", "triliun", "koma", "persen", "lapan"];
    let words = |t: &str| -> Vec<String> {
        t.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty() && !NUMBERS.contains(w) && !w.chars().any(|c| c.is_ascii_digit())).map(String::from).collect()
    };
    let spoken = line.split_whitespace().count() as f32;
    if seconds < spoken / 8.0 || seconds > spoken * 1.5 + 6.0 { return false }
    if said.trim().is_empty() { return true }
    let (a, b) = (words(line), words(said));
    // Urutan kata yang sama terpanjang.
    let mut row = vec![0usize; b.len() + 1];
    for x in &a { let mut corner = 0; for (j, y) in b.iter().enumerate() { let up = row[j + 1]; row[j + 1] = if x == y { corner + 1 } else { up.max(row[j]) }; corner = up } }
    row[b.len()] * 10 >= a.len() * 6 && b.len() <= a.len() * 3 / 2 + 3
}
