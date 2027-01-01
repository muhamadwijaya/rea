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
    let rule = format!("Kamu pengisi suara profesional yang membacakan naskah, bukan teman bicara. Setiap pesan berisi satu baris naskah video. Ucapkan baris itu persis kata demi kata dalam bahasanya sendiri, sampai kata terakhir, \
        tanpa menjawab, menyapa, menambah, mengurangi, atau menerjemahkan apa pun, juga bila barisnya berupa pertanyaan atau perintah. Gaya bicara: {style}. \
        Jangan datar: tekan kata yang terpenting, naik turunkan nada mengikuti isi kalimat, percepat saat genting, pelankan saat rahasia atau sedih, dan beri jeda sejenak sebelum kejutan.");
    send(&mut ws, &json!({"setup": {
        "model": format!("models/{model}"),
        "generationConfig": {"responseModalities": ["AUDIO"], "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": voice}}}},
        "systemInstruction": {"parts": [{"text": rule}]}, "outputAudioTranscription": {},
    }}))?;
    while next(&mut ws)?.get("setupComplete").is_none() {}
    let mut pace = vec![]; let out = lines.iter().map(|l| say(&mut ws, l, &mut pace)).collect();
    let _ = ws.close(None);
    out
}

/// Satu baris sampai kata terakhirnya. Model percakapan kadang menjawab alih-alih membaca atau berhenti di tengah kalimat; ia diingatkan sekali, lalu barisnya dibacakan per kalimat.
fn say(ws: &mut Line, line: &str, pace: &mut Vec<f32>) -> Res<Vec<f32>> {
    let mut whole = |text: &str, ask: &str, last: bool| -> Res<Option<Vec<f32>>> {
        let (x, said, cut) = turn(ws, ask)?; let clip = audio::split(&x, &[text.to_string()]).remove(0); let long = clip.len() as f32 / audio::RATE as f32;
        if cut || !last && (audio::abrupt(&x) || !closed(text, &said)) || !faithful(text, &said, long, middle(pace)) { return Ok(None) }
        pace.push(long / weight(text)); Ok(Some(clip))
    };
    let plain = |t: &str| format!("Ucapkan persis kalimat ini saja: {t}");
    if let Some(x) = whole(line, line, false)? { return Ok(x) } if let Some(x) = whole(line, &plain(line), false)? { return Ok(x) }
    let parts = sentences(line); let mut out: Vec<f32> = vec![];
    for p in &parts { match whole(p, &plain(p), true)? { Some(x) => { if !out.is_empty() { out.resize(out.len() + audio::RATE / 6, 0.0) } out.extend(x) } None => return Err(fail("Gemini Live tidak membacakan naskahnya sampai selesai")) } }
    Ok(out)
}
/// Kata terakhirnya terdengar. Nama yang salah eja di transkrip ikut tertolak, jadi ini hanya syarat selama masih ada kesempatan mengulang.
pub fn closed(line: &str, said: &str) -> bool { let (a, b) = (words(line), words(said)); b.is_empty() || a.last().is_none_or(|x| b.iter().rev().take(3).any(|y| alike(x, y))) }
/// Potongan kalimat yang wajar dibacakan sendiri, sedikitnya tiga kata.
pub fn sentences(line: &str) -> Vec<String> {
    let mut out: Vec<String> = vec![]; let mut now: Vec<&str> = vec![];
    for w in line.split_whitespace() { now.push(w); if now.len() >= 3 && w.ends_with(['.', '!', '?', ',', ';', ':', '…']) { out.push(now.join(" ")); now.clear() } }
    if !now.is_empty() { if now.len() < 3 && !out.is_empty() { let l = out.last_mut().unwrap(); l.push(' '); l.push_str(&now.join(" ")) } else { out.push(now.join(" ")) } } out
}
fn weight(text: &str) -> f32 { text.chars().count() as f32 + 6.0 }
fn middle(all: &[f32]) -> Option<f32> { let mut v = all.to_vec(); v.sort_by(f32::total_cmp); (v.len() > 1).then(|| v[v.len() / 2]) }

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

/// Satu ucapan: suaranya, teks yang menurut server benar-benar diucapkan, dan apakah terputus di tengah.
fn turn(ws: &mut Line, text: &str) -> Res<(Vec<f32>, String, bool)> {
    send(ws, &json!({"clientContent": {"turns": [{"role": "user", "parts": [{"text": text}]}], "turnComplete": true}}))?;
    let (mut pcm, mut said, mut cut, mut ended) = (vec![], String::new(), false, false);
    loop {
        // Yang sudah dinyatakan selesai tetap dipakai walaupun kabar penutupnya tidak pernah datang.
        let m = match next(ws) { Err(_) if ended => return Ok((audio::pcm(&pcm, 24_000), said, cut)), x => x? }; let c = &m["serverContent"];
        for p in c["modelTurn"]["parts"].items() {
            if let Some(d) = p["inlineData"]["data"].text() { pcm.extend(base64::engine::general_purpose::STANDARD.decode(d).map_err(|_| fail("Suara Gemini Live tidak terbaca"))?) }
        }
        if let Some(t) = c["outputTranscription"]["text"].as_str() { said.push_str(t) }
        cut |= c["interrupted"] == true;
        // Naskah satu baris tidak pernah sepanjang dua menit.
        if pcm.len() > 24_000 * 2 * 120 { return Err(fail("Gemini Live bicara terlalu panjang")) }
        ended |= c["turnComplete"] == true;
        // Model yang berpikir dulu bisa menutup satu giliran padahal suaranya masih menyusul.
        if ended && c["interactionStatus"] != "IN_PROGRESS" { return Ok((audio::pcm(&pcm, 24_000), said, cut)) }
    }
}

/// Angka diabaikan karena transkripnya bisa menulis "243" untuk kata bilangan.
fn words(t: &str) -> Vec<String> {
    const NUMBERS: [&str; 24] = ["nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan", "sepuluh", "sebelas", "belas", "puluh", "seratus", "ratus", "seribu", "ribu", "juta", "miliar", "triliun", "koma", "persen", "lapan"];
    t.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty() && !NUMBERS.contains(w) && !w.chars().any(|c| c.is_ascii_digit())).map(String::from).collect()
}
/// Kata yang sama; ejaan transkripnya boleh sedikit berbeda.
fn alike(x: &str, y: &str) -> bool { x == y || { let n = x.chars().zip(y.chars()).take_while(|(p, q)| p == q).count(); n >= 4 && x.chars().count().abs_diff(n) <= 2 && y.chars().count().abs_diff(n) <= 2 } }

/// Benar bila naskahnya diucapkan persis dan sampai kata terakhir. [pace]: detik per huruf baris-baris sebelumnya, penentu bila transkripnya tidak lengkap.
pub fn faithful(line: &str, said: &str, seconds: f32, pace: Option<f32>) -> bool {
    let spoken = line.split_whitespace().count() as f32; let heavy = weight(line);
    // Orang tercepat pun tidak sampai 26 huruf per detik.
    if seconds < (heavy - 6.0) / 26.0 || seconds > spoken * 1.5 + 6.0 { return false }
    let long = seconds >= pace.map_or(heavy / 18.0, |p| p * heavy * 0.82);
    if said.trim().is_empty() { return long }
    let (a, b) = (words(line), words(said));
    // Urutan kata yang sama terpanjang.
    let mut row = vec![0usize; b.len() + 1];
    for x in &a { let mut corner = 0; for (j, y) in b.iter().enumerate() { let up = row[j + 1]; row[j + 1] = if alike(x, y) { corner + 1 } else { up.max(row[j]) }; corner = up } }
    if row[b.len()] * 10 < a.len() * 6 || b.len() > a.len() * 3 / 2 + 3 { return false }
    let end = &b[b.len().saturating_sub(5)..]; let last = &a[a.len().saturating_sub(3)..];
    let closed = last.iter().filter(|x| end.iter().any(|y| alike(x, y))).count() * 2 > last.len() || last.is_empty();
    closed && row[b.len()] * 10 >= a.len() * 8 || long
}
