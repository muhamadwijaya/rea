//! Persiapan video: suara, musik, dan lini masa dihitung di sini; ponsel tinggal menggambar tiap frame.
use crate::audio::{self, RATE};
use crate::base::*;
use crate::company::Crew;
use crate::gemini::{Gemini, SpokenWord};
use crate::model::*;
use crate::net::{query, Net, Req};
use crate::shelf::{Find, Shelf};
use crate::social::{trends, YouTube};
use crate::store::Store;
use crate::transcript::{captions, time_words};
use crate::workshop::Workshop;
use serde_json::{json, Value};
use std::collections::BTreeMap;
use std::path::{Path, PathBuf};
use std::sync::Arc;

/// Bagian yang hanya bisa dikerjakan Android: GPU, encoder video, suara bawaan, dan brankas kunci.
pub trait Host: Send + Sync { fn on(&self, cmd: &str, arg: Value) -> Res<Value>; }

const GAP: usize = RATE * 18 / 100;
const FPS: usize = 30;

pub struct Studio {
    pub host: Arc<dyn Host>, pub store: Arc<Store>, pub gemini: Arc<Gemini>, pub workshop: Arc<Workshop>, pub youtube: Arc<YouTube>,
    pub files: PathBuf, pub net: Net, pub trends_url: String, pub wiki: String, pub shelf: Shelf,
}

pub fn accent(p: Platform) -> u32 { match p { Platform::YOUTUBE => 0xEC4647, Platform::TIKTOK => 0x00B894, Platform::INSTAGRAM => 0x8A2F9E, Platform::FACEBOOK => 0x257DE0 } }

pub fn took(s: u64) -> String { if s < 90 { format!("{s} detik") } else { format!("{} menit", (s + 30) / 60) } }

impl Studio {
    fn dir(&self, name: &str) -> Res<PathBuf> { let d = self.files.join(name); std::fs::create_dir_all(&d)?; Ok(d) }
    fn size(&self) -> (u32, u32, u32) { if self.store.get().company.full_hd { (1080, 1920, 7_500_000) } else { (720, 1280, 5_000_000) } }

    /// Narator: suara AI Gemini, lalu suara bawaan ponsel bila Gemini tidak tersedia.
    fn speak(&self, lines: &[String], c: &ChannelSettings) -> Res<Vec<Vec<f32>>> {
        let language = self.store.get().company.language.clone();
        if self.gemini.ready() {
            let tone = if c.tone.trim().is_empty() { "ceria dan energik" } else { &c.tone };
            // Satu permintaan untuk seluruh naskah: hemat jatah gratis dan nadanya menyambung antarbaris.
            let wav = self.gemini.speak(&lines.join(" <long pause> "), &c.voice, &format!("{language}, seperti kreator video pendek: {tone}, tempo agak cepat"));
            match wav.and_then(|w| audio::read_wav(&w)) {
                Ok(x) => return Ok(audio::split(&x, lines)),
                Err(e) => self.store.log(format!("{e}. Video ini memakai suara bawaan ponsel."), None, None, true),
            }
        }
        let dir = self.dir("suara")?;
        let said = self.host.on("say", json!({"lines": lines, "language": language, "pitch": c.voice_pitch, "dir": dir}))?;
        let clips: Vec<Option<Vec<f32>>> = lines.iter().enumerate().map(|(i, _)| said[i].text().and_then(|f| std::fs::read(f).ok()).and_then(|b| audio::read_wav(&b).ok())).collect();
        let _ = std::fs::remove_dir_all(dir);
        if clips.iter().all(Option::is_none) { self.store.log(format!("Tidak ada suara: isi kunci Google AI Studio di Pengaturan, atau pasang suara {language} lewat Setelan > Text-to-speech."), None, None, true) }
        Ok(clips.into_iter().zip(lines).map(|(c, l)| c.unwrap_or_else(|| audio::silence(l))).collect())
    }

    pub fn shoot(&self, board: &Storyboard, p: Platform, c: &ChannelSettings, models: &BTreeMap<i64, String>, photo: Option<&str>, out: &Path) -> Res<()> {
        let lines: Vec<String> = board.shots.iter().map(|s| s.narration.clone()).collect();
        let clips = self.speak(&lines, c)?;
        let mut voice = vec![]; let mut shots = vec![];
        for (i, clip) in clips.iter().enumerate() {
            let seconds = clip.len() as f32 / RATE as f32;
            let model = models.get(&(i as i64)).filter(|m| Path::new(m).exists());
            shots.push(json!({"shot": board.shots[i], "start": voice.len() as f64 / RATE as f64, "seconds": (clip.len() + GAP) as f64 / RATE as f64, "words": time_words(&lines[i], seconds), "model": model}));
            voice.extend_from_slice(clip); voice.resize(voice.len() + GAP, 0.0);
        }
        let talk: Vec<f32> = (0..voice.len() * FPS / RATE).map(|f| (audio::loudness(&voice, f * RATE / FPS) * 100.0).round() / 100.0).collect();
        let seed = lines.concat().bytes().fold(7u64, |a, b| a.wrapping_mul(31).wrapping_add(b as u64));
        let sound = out.with_extension("wav");
        std::fs::write(&sound, audio::write_wav(&audio::mix(&voice, &audio::music(board.music, voice.len(), seed))))?;
        let (w, h, bitrate) = self.size();
        let began = std::time::Instant::now();
        let s = self.store.get(); let guide = s.mascot(p);
        let done = self.host.on("film", json!({"shots": shots, "talk": talk, "sound": sound, "fps": FPS, "width": w, "height": h, "bitrate": bitrate, "accent": accent(p), "mascot": guide, "size": s.size(guide), "photo": photo, "out": out}));
        let _ = std::fs::remove_file(sound);
        let done = done?;
        self.store.log(format!("Video {} detik dirender dalam {}", voice.len() / RATE, took(began.elapsed().as_secs())), None, Some(p), false);
        for s in done["skipped"].items() { self.store.log(format!("Model 3D untuk adegan {} tidak bisa dibuka, dipakai properti bawaan", s.long() + 1), None, Some(p), true) }
        Ok(())
    }
}

/// Teks yang terbaca dari halaman web: judul, deskripsi, lalu isi paragrafnya.
pub fn readable_page(html: &str) -> (String, String) {
    let unescape = |t: &str| t.replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    let low = html.to_ascii_lowercase();
    let between = |a: &str, b: &str| { let i = low.find(a)?; let i = i + low[i..].find('>')? + 1; Some(html[i..i + low[i..].find(b)?].to_string()) };
    let meta = |name: &str| {
        let i = [format!("property=\"{name}\""), format!("name=\"{name}\"")].iter().find_map(|k| low.find(k.as_str()))?;
        let from = low[..i].rfind('<')?; let to = i + low[i..].find('>')?; let tag = &html[from..to];
        let c = tag.to_ascii_lowercase().find("content=\"")? + 9; Some(unescape(&tag[c..c + tag[c..].find('"')?]))
    };
    let title = meta("og:title").or_else(|| between("<title", "</title>").map(|t| unescape(t.trim()))).unwrap_or_default();
    let mut body = String::new();
    // Skrip, gaya, dan navigasi bukan isi artikel.
    let mut i = 0;
    while let Some(k) = low[i..].find("<p") {
        let a = i + k; let Some(open) = low[a..].find('>') else { break };
        let Some(end) = low[a..].find("</p>") else { break };
        i = a + end + 4;
        if !matches!(low.as_bytes().get(a + 2), Some(b'>' | b' ' | b'\n')) || open > end { i = a + 2; continue }
        let mut inside = false;
        let t: String = html[a + open + 1..a + end].chars().filter(|c| match c { '<' => { inside = true; false } '>' => { let was = inside; inside = false; !was } _ => !inside }).collect();
        let t = unescape(t.split_whitespace().collect::<Vec<_>>().join(" ").as_str());
        if t.chars().count() > 40 { body.push_str(&t); body.push('\n') }
        if body.len() > 14_000 { break }
    }
    (title, format!("{}\n{body}", meta("og:description").or_else(|| meta("description")).unwrap_or_default()).trim().into())
}

impl Studio {
    fn page(&self, url: &str) -> Res<(String, String)> {
        // Banyak situs hanya melayani peramban biasa; isinya dibaca sekali atas permintaan pemilik.
        let r = self.net.raw(Req::get(url).header("Accept", "text/html").header("Accept-Language", "id,en;q=0.8"))?;
        if !(200..300).contains(&r.code) { return Err(refused(format!("{} menjawab HTTP {}", crate::net::host(url), r.code))) }
        Ok(readable_page(&r.body))
    }
}

impl Crew for Studio {
    fn facts(&self, topic: &str, language: &str) -> Option<(String, String)> {
        let home = if language.contains("Indonesia") { "id" } else { "en" };
        for lang in [home, "en"] {
            let q = query(&[("action", "query"), ("generator", "search"), ("gsrsearch", topic), ("gsrlimit", "1"), ("prop", "extracts|info"), ("inprop", "url"), ("explaintext", "1"), ("exlimit", "1"), ("format", "json")]);
            let Ok(r) = self.net.send(Req::get(format!("{}/w/api.php?{q}", self.wiki.replace("{}", lang)))) else { continue };
            let Some(p) = r.json["query"]["pages"].as_object().and_then(|m| m.values().next()) else { continue };
            let text = p["extract"].text().unwrap_or_default();
            if text.chars().count() > 200 { return Some((format!("{}: {}", p["title"].text().unwrap_or_default(), take(&text, 4000)), p["fullurl"].text().unwrap_or_default())) }
        }
        None
    }

    fn read(&self, url: &str) -> Res<(String, String)> {
        let host = crate::net::host(url).trim_start_matches("www.").trim_start_matches("m.").to_string();
        let embed = match host.as_str() { "youtube.com" | "youtu.be" => "https://www.youtube.com/oembed", "tiktok.com" | "vt.tiktok.com" | "vm.tiktok.com" => "https://www.tiktok.com/oembed", _ => "" };
        if embed.is_empty() {
            let (title, text) = self.page(url)?;
            return if text.chars().count() < 60 { Err(fail("Isi halaman ini tidak bisa dibaca. Coba tautan lain, atau tulis keinginanmu di kolom pesan")) } else { Ok((title, text)) };
        }
        let known = self.net.send(Req::get(format!("{embed}?{}", query(&[("url", url), ("format", "json")])))).ok().map(|r| r.json).unwrap_or_default();
        let title = known["title"].text().unwrap_or_default();
        let by = known["author_name"].text().unwrap_or_default();
        if embed.contains("youtube") && self.gemini.ready() {
            match self.gemini.watch(url, "Tonton video ini lalu tulis dalam bahasa Indonesia: topiknya, isi penjelasannya urut dari awal sampai akhir, benda yang ditampilkan, gaya visual dan temponya, serta apa yang membuatnya menarik. Tulis hanya yang benar-benar ada di video.") {
                Ok(seen) => return Ok((title, format!("Kreator: {by}\nHasil menonton videonya:\n{seen}"))),
                Err(e) => self.store.log(format!("Video dari pemilik tidak bisa ditonton AI, dipakai judul dan deskripsinya: {e}"), None, None, true),
            }
        }
        let (name, about) = self.page(url).unwrap_or_default();
        let title = if title.is_empty() { name } else { title };
        if title.is_empty() && about.is_empty() { return Err(fail("Video ini tidak bisa dibaca. Pastikan videonya publik")) }
        Ok((title, format!("Kreator: {by}\nHanya judul dan deskripsinya yang terbaca, videonya sendiri tidak ditonton.\n{about}")))
    }

    fn keep(&self, job: &Job, n: i64, glb: &[u8]) -> Res<String> {
        let dir = self.workshop.models_of(&job.id); std::fs::create_dir_all(&dir)?;
        let f = dir.join(format!("model{}.glb", n + 1)); std::fs::write(&f, glb)?;
        Ok(f.display().to_string())
    }

    fn trends(&self, country: &str) -> String { trends(&self.net, &self.youtube, &self.trends_url, country) }
    fn model(&self, job: &Job) -> BTreeMap<i64, String> { self.workshop.build(job) }

    fn shelf(&self, want: &str) -> Vec<Find> { self.shelf.search(want) }
    fn picture(&self, f: &Find) -> Option<Vec<u8>> { self.shelf.picture(f) }
    /// Disalin ke folder pekerjaannya, supaya menghapus video tidak ikut menghapus gudangnya.
    fn fetch(&self, job: &Job, f: &Find) -> Res<String> {
        let from = self.shelf.fetch(f)?;
        let dir = self.workshop.models_of(&job.id); std::fs::create_dir_all(&dir)?;
        let to = dir.join(format!("benda-{}", from.file_name().unwrap_or_default().to_string_lossy()));
        std::fs::copy(&from, &to)?;
        let _ = std::fs::copy(from.with_extension("webp"), to.with_extension("webp"));
        Ok(to.display().to_string())
    }
    fn look(&self, ask: &str, pictures: &[(String, Vec<u8>)], schema: &Value) -> Option<Value> {
        if !self.gemini.ready() { return None }
        match self.gemini.look(ask, pictures, schema) { Ok(v) => Some(v), Err(e) => { self.store.log(format!("Gambar tidak bisa diperiksa AI: {e}"), None, None, true); None } }
    }
    fn portrait(&self, file: &str) -> Option<Vec<u8>> {
        if !self.gemini.ready() { return None }
        let dir = self.dir("potret").ok()?;
        let shot = json!({"narration": "", "headline": "", "setting": "STUDIO", "move": "DIAM", "mood": "NETRAL", "camera": "MENDEKAT", "props": [], "robot": "UTAMA", "effect": "TIDAK_ADA", "subject": "BINTANG", "action": "MUNCUL", "hero": "", "find": ""});
        let done = self.host.on("stills", json!({"shots": [{"shot": shot, "start": 0, "seconds": 4, "words": [], "model": null}], "accent": 0x5B6CFF, "mascot": file, "photo": null, "dir": dir, "alone": true}));
        let got = done.ok().and_then(|v| std::fs::read(v.items().first()?.text()?).ok()); let _ = std::fs::remove_dir_all(dir); got
    }
    fn preview(&self, job: &Job, _: &Channel) -> Vec<Vec<u8>> {
        let Some(b) = &job.storyboard else { return vec![] };
        let s = self.store.get();
        let photo = s.product(&job.product_id).and_then(|p| p.photo_path.as_deref());
        let shots: Vec<Value> = b.shots.iter().enumerate().map(|(i, x)| json!({"shot": x, "start": 0, "seconds": 4, "words": [], "model": job.models.get(&(i as i64)).filter(|m| Path::new(m).exists())})).collect();
        let Ok(dir) = self.dir(&format!("tinjau-{}", job.id)) else { return vec![] };
        let guide = s.mascot(job.platform);
        let done = self.host.on("stills", json!({"shots": shots, "accent": accent(job.platform), "mascot": guide, "size": s.size(guide), "photo": photo, "dir": dir}));
        let all = match done { Ok(v) => v.items().iter().filter_map(|f| std::fs::read(f.text()?).ok()).collect(), Err(e) => { self.store.log(format!("Pratinjau adegan gagal: {e}"), None, Some(job.platform), true); vec![] } };
        let _ = std::fs::remove_dir_all(dir);
        all
    }

    fn film(&self, job: &Job, ch: &Channel) -> Res<PathBuf> {
        let out = self.dir("video")?.join(format!("{}.mp4", job.id));
        let s = self.store.get();
        let photo = s.product(&job.product_id).and_then(|p| p.photo_path.as_deref());
        self.shoot(job.storyboard.as_ref().ok_or_else(|| fail("Storyboard belum ada"))?, job.platform, &ch.settings, &job.models, photo, &out)?;
        Ok(out)
    }

    fn download(&self, src: &ClipSource) -> Res<String> {
        let dir = self.dir("klip")?;
        let (out, part) = (dir.join(format!("{}.mp4", src.id)), dir.join(format!("{}.part", src.id)));
        let kind = self.net.download(&src.uri, &part, "Video", &|_| Ok(()))?;
        if !kind.starts_with("video/") && !kind.starts_with("application/octet-stream") {
            let _ = std::fs::remove_file(&part);
            return Err(fail("Tautan ini bukan berkas video langsung. Unduh videonya dulu, lalu pilih dari ponsel"));
        }
        std::fs::rename(part, &out)?;
        Ok(format!("file://{}", out.display()))
    }

    fn transcribe(&self, src: &ClipSource) -> Res<Vec<SpokenWord>> {
        let dir = self.dir("klip")?;
        let saved = dir.join(format!("{}.json", src.id));
        if let Some(w) = std::fs::read(&saved).ok().and_then(|b| serde_json::from_slice(&b).ok()) { return Ok(w) }
        let audio = dir.join(format!("{}.m4a", src.id));
        let words = self.host.on("audio", json!({"uri": src.uri, "out": audio})).and_then(|_| self.gemini.transcribe(&audio, "audio/m4a"));
        let _ = std::fs::remove_file(audio);
        let words = words?;
        std::fs::write(saved, serde_json::to_vec(&words)?)?;
        Ok(words)
    }

    fn forget(&self, id: &str) {
        for f in std::fs::read_dir(self.files.join("klip")).into_iter().flatten().flatten() { if f.file_name().to_string_lossy().starts_with(&format!("{id}.")) { let _ = std::fs::remove_file(f.path()); } }
    }

    fn clip(&self, job: &Job) -> Res<PathBuf> {
        let cut = job.clip.as_ref().ok_or_else(|| fail("Potongan belum ditentukan"))?;
        let out = self.dir("video")?.join(format!("{}.mp4", job.id));
        let s = self.store.get();
        // Potongan yang sama untuk platform lain tidak perlu dirender dua kali.
        if let Some(same) = s.jobs.iter().filter(|j| j.id != job.id && j.clip.as_ref() == Some(cut)).filter_map(|j| j.video_path.as_ref()).find(|v| Path::new(v).exists()) { std::fs::copy(same, &out)?; return Ok(out) }
        let src = s.source(&cut.source_id).ok_or_else(|| fail("Video sumber sudah dihapus"))?;
        let words = captions(&self.transcribe(src)?, cut.start, cut.end);
        let (w, h, bitrate) = self.size();
        self.host.on("cut", json!({"uri": src.uri, "start": cut.start, "end": cut.end, "words": words, "crop": src.crop, "width": w, "height": h, "bitrate": bitrate, "accent": accent(job.platform), "out": out}))?;
        Ok(out)
    }
}
