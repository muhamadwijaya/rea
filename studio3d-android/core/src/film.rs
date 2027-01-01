//! Persiapan video: suara, musik, dan lini masa dihitung di sini; ponsel tinggal menggambar tiap frame.
use crate::busana::Dress;
use crate::anime::{self, Reel, Scene, Show};
use crate::audio::{self, RATE};
use crate::brain::Choice;
use crate::base::*;
use crate::company::Crew;
use crate::foley::{self, Kind as Noise, Sight, Sound};
use crate::gemini::{Gemini, SpokenWord};
use crate::model::*;
use crate::net::{query, Net, Req};
use crate::reel;
use crate::library::{Library, Repo};
use crate::depot::Depot;
use crate::icons::Icons;
use crate::shelf::{Find, Shelf};
use crate::social::{trends, Trends, YouTube};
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
    pub files: PathBuf, pub net: Net, pub trends_url: String, pub wiki: String, pub shelf: Shelf, pub icons: Icons, pub library: Library, pub depot: Depot,
    /// Akun Instagram pemilik, untuk membaca akun contoh; dan alamat situs YouTube.
    pub instagram: crate::social::Instagram, pub tube: String,
    /// Alamat Google Sheet; lain hanya saat pengujian.
    pub sheets: String,
    /// Pemeriksa gambar gratis cadangan, untuk saat Gemini tidak bisa dipakai.
    pub eyes: Arc<crate::brain::FreeBrain>,
    /// Alamat Internet Archive; lain hanya saat pengujian.
    pub archive: String,
    /// Alamat katalog musik; lain hanya saat pengujian.
    pub songs: String,
}

pub fn accent(p: Platform) -> u32 { match p.media { Media::YOUTUBE => 0xEC4647, Media::TIKTOK => 0x00B894, Media::INSTAGRAM => 0x8A2F9E, Media::FACEBOOK => 0x257DE0 } }

pub fn took(s: u64) -> String { if s < 90 { format!("{s} detik") } else { format!("{} menit", (s + 30) / 60) } }

/// Papan yang hanya berisi ucapan dan musiknya; gambarnya datang dari film.js.
fn narrated(x: &Script, music: MusicMood) -> Storyboard {
    Storyboard { music, shots: x.lines.iter().map(|l| Shot { narration: l.clone(), headline: String::new(), setting: Setting3D::STUDIO, r#move: Move::DIAM, mood: Mood::NETRAL, camera: CameraMove::ORBIT, props: vec![], hero: String::new(), find: String::new(), subject: Prop::BINTANG, action: Action::MUNCUL, effect: Effect::TIDAK_ADA, robot: Presenter::TIDAK_ADA, extras: vec![], play: Play::TIDAK_ADA, cast: vec![], take: None }).collect() }
}

/// Video panjang memakai laju bit lebih rendah supaya berkasnya masih wajar diunggah dari ponsel.
fn lighter(bitrate: u32) -> u32 { bitrate * 3 / 5 }
fn hex(c: [u8; 3]) -> i64 { (c[0] as i64) << 16 | (c[1] as i64) << 8 | c[2] as i64 }
fn or_calm(style: &str) -> &str { if style.trim().is_empty() { "tenang dan hangat" } else { style.trim() } }
/// Video panjang selalu mendahulukan Gemini Live, yang jatah gratisnya paling longgar.
fn long_voice(ch: &Channel, job: &Job) -> ChannelSettings { if job.tale.is_some() { ChannelSettings { voice_engine: VoiceEngine::LIVE, ..ch.settings.clone() } } else { ch.settings.clone() } }
/// Siapa memakai suara apa, untuk ditunjukkan kepada pemilik.
fn cast_names(t: &Tale) -> String { let mut v: Vec<String> = t.cast().iter().take(if t.people.iter().any(|h| !h.voice.is_empty()) { 2 } else { 4 }).map(|n| n.voice.clone()).filter(|v| !v.is_empty()).collect(); v.dedup(); v.extend(t.people.iter().filter(|h| !h.voice.is_empty()).map(|h| format!("{} {}", h.name, h.voice))); v.join(", ") }
/// Rekaman suara satu video, termasuk yang dipisah menurut pencerita.
fn drop_voices(kept: &Path) {
    let _ = std::fs::remove_file(kept); let (Some(dir), Some(stem)) = (kept.parent(), kept.file_stem().and_then(|s| s.to_str())) else { return };
    for f in std::fs::read_dir(dir).into_iter().flatten().flatten() { let n = f.file_name(); if n.to_string_lossy().starts_with(&format!("{stem}-s")) && n.to_string_lossy().ends_with(".suara") { let _ = std::fs::remove_file(f.path()); } }
}

/// Peran yang diperdengarkan contohnya. shape: seperti Tale::shape.
pub struct Part { pub style: String, pub shape: (f32, f32), pub hero: bool }
impl Part {
    fn text(&self, language: &str) -> &'static str {
        match (self.hero, language.contains("Inggris"), language.contains("Melayu")) {
            (true, true, _) => "Wait, don't go yet! Did you hear that? Come on, let's take a look together.", (true, _, true) => "Tunggu, jangan pergi dulu! Kamu dengar bunyi itu? Mari, kita tengok bersama-sama.", (true, ..) => "Tunggu, jangan pergi dulu! Kamu dengar suara itu? Ayo, kita lihat bersama-sama.",
            (_, true, _) => "Nobody believed him back then. And then, one morning, everything changed. How? This is how it happened.", (_, _, true) => "Tiada siapa percaya kepadanya waktu itu. Lalu, pada suatu pagi, semuanya berubah. Bagaimana boleh jadi? Begini ceritanya.", _ => "Tidak ada yang percaya padanya waktu itu. Lalu, suatu pagi, semuanya berubah. Bagaimana bisa? Begini ceritanya.",
        }
    }
}

impl Studio {
    /// Satu bab cerita film: adegan aslinya dipotong mengikuti narasi. Suara filmnya diganti narasi dan musik sendiri.
    fn weave(&self, job: &Job, ch: &Channel, t: &Tale, out: &Path) -> Res<(PathBuf, String)> {
        let (m, part) = (t.movie.as_ref().ok_or_else(|| fail("Filmnya belum dipilih"))?, t.chapters.first().ok_or_else(|| fail("Babnya kosong"))?);
        let lines: Vec<String> = part.lines.iter().map(|l| l.text.clone()).collect(); let kept = out.with_extension("suara"); let c = long_voice(ch, job);
        let (clips, engine) = self.cast_voices(&lines, &c, Some(t), &kept)?; let (voice, times, _) = Self::timeline(&lines, &clips, true); let (w, h, bitrate) = self.size(Frame::LEBAR, c.pixels);
        let scenes = self.scenes(job, m).unwrap_or_default(); let pages = self.dir("klip")?.join(format!("{}-komik", job.id)); std::fs::create_dir_all(&pages)?; let dress = self.dress(&job.look);
        let mut sights: Vec<Sight> = vec![]; let see = |at: f64| scenes.iter().rev().find(|s| s.at <= at + 1.0).map(|s| s.about.clone()).unwrap_or_default();
        let mut items: Vec<Value> = vec![]; let mut texts: Vec<Value> = vec![]; let ms = |s: f32| (s as f64 * 1000.0).round() as i64; let end = ms(voice.len() as f32 / RATE as f32);
        for (i, l) in part.lines.iter().enumerate() {
            let from = ms(times[i].start); let until = times.get(i + 1).map_or(end, |n| ms(n.start)); let mut left = until - from;
            let first = sights.len(); if l.grey { sights.push(Sight { at: times[i].start, kind: Some(Noise::BOOM), gain: 0.6, ..Default::default() }) }
            if l.comic { match self.comic(m, &scenes, part, l, &pages, i, (w, h), &dress) {
                Ok(all) if !all.is_empty() => { let page = (left * 45 / 100).min(4500); let each = (page / (all.len() as i64 + 1)).max(300); for (k, f) in all.iter().enumerate() {
                    sights.push(Sight { at: times[i].start + (each * k as i64) as f32 / 1000.0, kind: Some(if k + 1 == all.len() { Noise::THUMP } else { Noise::PAPER }), gain: 0.9, ..Default::default() }); let long = if k + 1 == all.len() { page - each * (all.len() as i64 - 1) } else { each }; items.push(json!({"image": f, "ms": long})) } left -= page }
                Ok(_) => (), Err(e) => self.store.log(format!("Halaman komik dilewati: {e}"), None, Some(job.platform), true),
            } }
            let few = cuts(&l.cuts, left, m.seconds, l.grey); let mut at = (until - left) as f32 / 1000.0;
            // Tiap pergantian adegan berbunyi; pergantian kalimat sedikit lebih terasa.
            for (k, c) in few.iter().enumerate() { let long = c["ms"].as_i64().unwrap_or(0) as f32 / 1000.0; let from = c["from"].as_i64().unwrap_or(0) as f64 / 1000.0; sights.push(Sight { at, kind: (sights.len() > first || i > 0 || k > 0).then_some(Noise::SLIDE), gain: if k == 0 { 0.65 } else { 0.4 }, about: see(from), long }); at += long }
            items.extend(few);
            for few in chunks(&times[i].words) { texts.push(json!({"text": few.0, "start": times[i].start + few.1, "end": times[i].start + few.2})) }
        }
        let sound = out.with_extension("wav"); let mix = self.score(&job.id, job.platform, &c.long.tune, mood_of(t, part.music), ch.kids(), true, voice, &times, &sights, &[]); std::fs::write(&sound, audio::write_wav(&mix))?;
        let began = std::time::Instant::now();
        let done = self.host.on("weave", json!({"uri": m.uri, "items": items, "texts": texts, "paper": hex(dress.paper), "ink": hex(dress.ink), "accent": hex(dress.accent), "sound": sound, "width": w, "height": h, "bitrate": lighter(bitrate), "logo": ch.badge(), "out": out}));
        let _ = std::fs::remove_file(sound); let _ = std::fs::remove_dir_all(pages); done?; drop_voices(&kept);
        self.store.log(format!("Bab {} detik dirangkai dari {} potongan dalam {}", end / 1000, items.len(), took(began.elapsed().as_secs())), None, Some(job.platform), false);
        Ok((out.into(), if engine == VoiceEngine::PONSEL { engine.label().into() } else { format!("{}, {}", cast_names(t), engine.label()) }))
    }
    /// Warna dan sentuhan gaya pilihan pemilik. Tanpa internet, warna dasar kelompoknya yang dipakai.
    fn dress(&self, look: &str) -> Dress {
        if look.is_empty() { return Dress::default() } let group = crate::looks::catalog(&self.files).all.into_iter().find(|l| l.slug == look).map(|l| l.group).unwrap_or_default();
        Dress::of(look, &group, &crate::looks::guide(&self.net, &self.library.raw, &self.files, look).unwrap_or_default())
    }
    /// Halaman komik dari wajah-wajah di sekitar adegan ini: satu berkas untuk tiap panel yang bertambah.
    fn comic(&self, m: &Movie, scenes: &[crate::movies::Scene], part: &Chapter, l: &Speech, dir: &Path, n: usize, (w, h): (u32, u32), dress: &Dress) -> Res<Vec<PathBuf>> {
        let near = l.cuts.first().copied().unwrap_or(part.from); let mut from: Vec<&crate::movies::Scene> = scenes.iter().filter(|s| s.faces > 0 && !s.bare && s.at >= part.from && s.at <= part.to).collect();
        from.sort_by(|a, b| (a.at - near).abs().total_cmp(&(b.at - near).abs())); from.truncate(5); from.sort_by(|a, b| a.at.total_cmp(&b.at)); if from.len() < 3 { return Ok(vec![]) }
        let made = self.host.on("frames", json!({"uri": m.uri, "at": from.iter().map(|s| s.at).collect::<Vec<_>>(), "width": 960, "faces": true, "dir": dir}))?;
        let panels: Vec<crate::comic::Panel> = from.iter().enumerate().filter_map(|(i, s)| { let f = &made["face"][i]; Some(crate::comic::Panel { image: image::open(made["files"][i].text()?).ok()?.to_rgb8(), face: (f[0].as_f64().unwrap_or(0.5) as f32, f[1].as_f64().unwrap_or(0.4) as f32), grey: s.violent }) }).collect();
        if panels.len() < 3 { return Ok(vec![]) } let panels = crate::comic::dressed(panels, dress);
        (1..=panels.len()).map(|k| { let f = dir.join(format!("halaman-{n}-{k}.jpg")); crate::comic::page(&panels, k, w, h, dress).save(&f).map_err(|e| fail(format!("Halaman komik tidak tersimpan: {e}")))?; Ok(f) }).collect()
    }
    /// Merekam animasi HTML pemilik dengan musik latar. Semuanya di ponsel.
    fn play(&self, job: &Job, ch: &Channel, out: &Path) -> Res<(PathBuf, String)> {
        let dir = Path::new(&job.reel); let long = job.kind == JobKind::LONG; let (w, h, bitrate) = self.size(job.frame, ch.settings.pixels);
        let seconds = if job.seconds > 0.0 { job.seconds } else { let v = self.host.on("page", json!({"dir": dir, "width": w, "height": h, "html": true, "long": long}))?["seconds"].as_f64().unwrap_or(0.0); if v > 0.0 { v.clamp(2.0, if long { 1200.0 } else { 180.0 }) } else { 15.0 } };
        let n = (seconds * RATE as f64) as usize; let sound = out.with_extension("wav"); let mood = if ch.kids() { MusicMood::CERIA } else { MusicMood::SANTAI };
        std::fs::write(&sound, audio::write_wav(&self.score(&job.id, job.platform, if long { &ch.settings.long.tune } else { &ch.settings.tune }, mood, ch.kids(), long, vec![0.0; n], &[], &[], &[])))?;
        let one = narrated(&Script { lines: vec![String::new()], title: String::new(), caption: String::new(), hashtags: vec![], shows: vec![], objects: vec![] }, mood).shots.remove(0); let began = std::time::Instant::now();
        let done = self.host.on("film", json!({"page": dir, "html": true, "shots": [{"shot": one, "start": 0, "seconds": seconds, "words": [], "model": null}], "talk": vec![0.0; (seconds * FPS as f64) as usize], "sound": sound, "fps": FPS, "width": w, "height": h, "bitrate": if long { lighter(bitrate) } else { bitrate }, "accent": accent(job.platform), "logo": ch.badge(), "roam": ch.settings.logo_roams && !long, "brand": ch.name(), "out": out, "long": long}));
        let _ = std::fs::remove_file(sound); done?; self.store.log(format!("Animasi HTML {} detik dirender dalam {}", seconds.round(), took(began.elapsed().as_secs())), None, Some(job.platform), false);
        Ok((out.into(), "tanpa narator, hanya musik".into()))
    }
    /// Mencampur narasi, musik, dan bunyinya. Musiknya menurut pengaturan [tune] dan naik turun mengikuti ceritanya.
    fn score(&self, id: &str, p: Platform, tune: &Tune, mood: MusicMood, kids: bool, film: bool, voice: Vec<f32>, lines: &[reel::Line], sights: &[Sight], given: &[Sound]) -> Vec<f32> {
        let n = voice.len(); let drama = foley::drama(lines); let mut music = self.tune(id, p, tune, mood, n, film);
        if !lines.is_empty() { drama.shape(&mut music, if film { 1.0 } else { 0.55 }) } let loud = tune.loud.clamp(20, 200) as f32 / 100.0; if loud != 1.0 { for v in &mut music { *v *= loud } }
        let sounds = if tune.effects { foley::plan(lines, sights, given, &drama, mood, film, kids) } else { vec![] };
        audio::mix(&voice, &music, &foley::effects(&sounds, if sounds.is_empty() { 0 } else { n }))
    }
    /// Musik latar sepanjang [n] sampel. Lagu yang dipakai dicatat di pekerjaannya supaya pembuatnya disebut di keterangan video.
    fn tune(&self, id: &str, p: Platform, tune: &Tune, mood: MusicMood, n: usize, film: bool) -> Vec<f32> {
        let whole = crate::company::saga::whole_id(id).to_string(); let chapter = id.rsplit_once("-b").filter(|_| whole != id).and_then(|x| x.1.parse().ok()).unwrap_or(0i64);
        let note = |title: Option<String>| self.store.update(|s| if let Some(j) = s.job_mut(&whole) { match title { Some(t) => { j.songs.insert(chapter, t); } None => { j.songs.remove(&chapter); } } });
        let own = || audio::music(mood, n, fingerprint(&[id, mood.name()]), film);
        match tune.way { MusicWay::TANPA => { note(None); return vec![0.0; n] } MusicWay::PONSEL => { note(None); return own() } _ => () }
        for s in self.choose(&whole, chapter, p, tune, mood, n / RATE) {
            match crate::music::fetch(&self.net, &self.songs, &self.files, &s, n as f64 / RATE as f64 + 4.0).and_then(|f| crate::music::track(&std::fs::read(f)?, n)) {
                Ok(x) => { self.store.log(format!("Musik latar: \"{}\", suasana {}", s.title, mood.label()), None, Some(p), false); note(Some(s.title)); return x }
                Err(e) => self.store.log(e.to_string(), None, Some(p), true),
            }
        }
        self.store.log("Musik dari internet belum bisa diambil, jadi dipakai musik buatan ponsel", None, Some(p), true); note(None); own()
    }
    /// Paling banyak tiga calon lagu, yang terbaik lebih dulu. Lagu yang baru dipakai channel ini tidak diulang selama masih ada yang lain.
    fn choose(&self, whole: &str, chapter: i64, p: Platform, tune: &Tune, mood: MusicMood, seconds: usize) -> Vec<crate::music::Song> {
        let all = crate::company::Crew::songs(self, false).all; let s = self.store.get(); let was = s.job(whole).and_then(|j| j.songs.get(&chapter).cloned());
        let used: Vec<&String> = s.jobs.iter().rev().filter(|j| j.platform == p).take(40).flat_map(|j| j.songs.iter().filter(|(k, _)| j.id != whole || **k != chapter).map(|x| x.1)).collect();
        let mut from: Vec<crate::music::Song> = if tune.way == MusicWay::PILIHAN { all.iter().filter(|x| tune.picked.contains(&x.title)).cloned().collect() } else { vec![] };
        if from.is_empty() {
            from = all.into_iter().filter(|x| x.moods.contains(&mood) && x.seconds >= 40).collect(); from.sort_by_key(|x| (-crate::music::fit(mood, x), x.seconds < seconds as i64)); from.truncate(40);
        }
        // Diacak tetap menurut pekerjaannya, lalu yang paling jarang dipakai didahulukan; render ulang memakai lagu yang sama.
        from.sort_by_cached_key(|x| (was.as_ref() != Some(&x.title), used.iter().filter(|u| **u == &x.title).count(), fingerprint(&[whole, &chapter.to_string(), &x.title]))); from.truncate(3); from
    }
    /// Contoh musik: awal lagu [title], atau bila kosong, cuplikan suasana lengkap dengan bunyinya.
    pub fn try_music(&self, title: &str, mood: MusicMood, film: bool) -> Res<PathBuf> {
        if !title.is_empty() { let all = crate::company::Crew::songs(self, false).all; let s = all.iter().find(|x| x.title == title).ok_or_else(|| fail("Lagu itu tidak ada lagi di katalognya"))?; return crate::music::fetch(&self.net, &self.songs, &self.files, s, 45.0) }
        let out = self.dir("contoh-suara")?.join(format!("suasana-{}-{film}.wav", mood.name())); let text = crate::tone::sample(mood); let n = RATE * 16;
        let lines: Vec<reel::Line> = text.iter().enumerate().map(|(i, t)| reel::Line { text: t.to_string(), start: i as f32 * 5.0, seconds: 5.0, words: time_words(t, 4.5) }).collect();
        let sights: Vec<Sight> = lines.iter().skip(1).map(|l| Sight { at: l.start, kind: Some(Noise::SLIDE), gain: 0.65, ..Default::default() }).collect();
        // Tanpa pekerjaan: lagunya dipilih seperti biasa, tetapi tidak dicatat.
        let x = self.score("contoh", Platform::YOUTUBE, &Tune::default(), mood, false, film, vec![0.0; n], &lines, &sights, &[]); std::fs::write(&out, audio::write_wav(&x))?; Ok(out)
    }
    fn dir(&self, name: &str) -> Res<PathBuf> { let d = self.files.join(name); std::fs::create_dir_all(&d)?; Ok(d) }
    /// Lebar, tinggi, dan laju bit. Gambar yang lebih besar tidak perlu laju bit sebanding luasnya.
    fn size(&self, frame: Frame, pixels: i64) -> (u32, u32, u32) {
        let side = match pixels { 540 | 720 | 1080 => pixels as u32, _ => if self.store.get().company.full_hd { 1080 } else { 720 } };
        let (w, h) = frame.pixels(side); (w, h, (5_000_000.0 * ((w * h) as f64 / 921_600.0).sqrt()) as u32)
    }

    /// Gaya bicara narator untuk satu channel.
    fn style(&self, c: &ChannelSettings) -> String {
        let tone = if c.tone.trim().is_empty() { "ceria dan energik" } else { &c.tone };
        format!("{}, seperti kreator video pendek: {tone}, tempo agak cepat", self.store.get().company.language)
    }

    /// Narator beserta mesin yang terpakai. Suara AI yang sudah jadi disimpan di [kept] supaya render yang diulang tidak memakan jatah lagi.
    fn speak(&self, lines: &[String], c: &ChannelSettings, kept: &Path) -> Res<(Vec<Vec<f32>>, VoiceEngine)> { self.voice(lines, c, &self.style(c), kept) }
    /// Satu bab video panjang: tiap baris dibacakan suaranya sendiri. Baris satu suara dibacakan sekaligus supaya nadanya menyambung.
    pub fn cast_voices(&self, lines: &[String], c: &ChannelSettings, tale: Option<&Tale>, kept: &Path) -> Res<(Vec<Vec<f32>>, VoiceEngine)> {
        let Some((t, part)) = tale.and_then(|t| Some((t, t.chapters.first()?))) else { return self.speak(lines, c, kept) };
        // Rekaman mentahnya yang disimpan, jadi mengganti umur atau tempo tidak memakan jatah lagi.
        let (raw, engine) = self.record(lines, c, t, part, kept)?;
        Ok((raw.into_iter().enumerate().map(|(i, x)| { let (tone, tempo) = t.shape(part.lines.get(i).unwrap_or(&Speech::default())); audio::reshape(&x, tone, tempo) }).collect(), engine))
    }
    fn record(&self, lines: &[String], c: &ChannelSettings, t: &Tale, part: &Chapter, kept: &Path) -> Res<(Vec<Vec<f32>>, VoiceEngine)> {
        let who: Vec<Narrator> = (0..lines.len()).map(|i| part.lines.get(i).map_or_else(|| t.voice(&Speech::default()), |l| t.voice(l))).map(|n| Narrator { voice: if n.voice.is_empty() { c.voice.clone() } else { n.voice }, ..n }).collect();
        let mut out: Vec<Vec<f32>> = vec![vec![]; lines.len()]; let mut used = VoiceEngine::LIVE; let mut all: Vec<Narrator> = vec![]; for v in &who { if !all.contains(v) { all.push(v.clone()) } }
        let phone = || Ok((self.phone(lines, &who.iter().map(|n| n.voice.clone()).collect::<Vec<_>>(), "suara")?, VoiceEngine::PONSEL));
        if !self.gemini.ready() || c.voice_engine == VoiceEngine::PONSEL { return phone() }
        for (k, v) in all.iter().enumerate() {
            let mine: Vec<usize> = (0..lines.len()).filter(|i| who[*i] == *v).collect(); let few: Vec<String> = mine.iter().map(|i| lines[*i].clone()).collect();
            // Arahan gaya sengaja pendek dan sama bentuknya: arahan panjang membuat suaranya bergeser dari yang dipilih.
            let style = format!("{}, {}, jeda alami, suasana {}", self.store.get().company.language, or_calm(&v.style), mood_of(t, part.music).label().to_lowercase());
            let own = ChannelSettings { voice: v.voice.clone(), ..c.clone() };
            match self.ai_voice(&few, &own, &style, &kept.with_file_name(format!("{}-s{k}.suara", kept.file_stem().and_then(|n| n.to_str()).unwrap_or("bab")))) {
                Ok((clips, engine)) => { used = engine; for (i, x) in mine.into_iter().zip(clips) { out[i] = x } }
                // Satu bab tidak pernah mencampur suara AI dan suara ponsel.
                Err(e) if c.voice_spare == VoiceSpare::PONSEL => { self.store.log(format!("{e}. Bab ini memakai suara bawaan ponsel dengan nada berbeda untuk tiap tokoh."), None, None, true); return phone() }
                Err(e) => return Err(e),
            }
        }
        Ok((out, used))
    }
    fn voice(&self, lines: &[String], c: &ChannelSettings, style: &str, kept: &Path) -> Res<(Vec<Vec<f32>>, VoiceEngine)> {
        let phone = || Ok((self.phone(lines, &vec![c.voice.clone(); lines.len()], "suara")?, VoiceEngine::PONSEL));
        if !self.gemini.ready() || c.voice_engine == VoiceEngine::PONSEL { return phone() }
        match self.ai_voice(lines, c, style, kept) { Err(e) if c.voice_spare == VoiceSpare::PONSEL => { self.store.log(format!("{e}. Video ini memakai suara bawaan ponsel."), None, None, true); phone() } x => x }
    }
    /// Satu suara Gemini, dari mesin pilihan atau cadangannya. Rekaman yang nadanya jelas bukan suara itu tidak dipakai selama masih ada mesin lain.
    fn ai_voice(&self, lines: &[String], c: &ChannelSettings, style: &str, kept: &Path) -> Res<(Vec<Vec<f32>>, VoiceEngine)> {
        use VoiceEngine as E;
        // "utuh": rekaman dari versi yang belum memeriksa akhir kalimatnya tidak dipakai lagi.
        let mark = fingerprint(&["utuh", &lines.join("\n"), style, &c.voice]);
        if let Some((engine, clips)) = std::fs::read(kept).ok().and_then(|b| unpack(&b, mark)) {
            if clips.len() == lines.len() && (engine == c.voice_engine || c.voice_spare != VoiceSpare::TUNGGU) { return Ok((clips, engine)) }
        }
        let mut last: Option<Fail> = None; let mut odd = None; let keep = |clips: &[Vec<f32>], engine: E| { let _ = std::fs::write(kept, pack(clips, engine, mark)); };
        for engine in std::iter::once(c.voice_engine).chain([E::STUDIO, E::LIVE, E::RINGAN].into_iter().filter(|e| *e != c.voice_engine && c.voice_spare != VoiceSpare::TUNGGU)) {
            match self.gemini.read(lines, &c.voice, style, engine) {
                Ok(clips) if !crate::voices::fits(&c.voice, &clips) => { self.store.log(format!("Rekaman {} dari {} nadanya tidak seperti {}, dicoba mesin lain", c.voice, engine.label(), if crate::voices::sex_of(&c.voice) == Sex::PRIA { "suara pria" } else { "suara wanita" }), None, None, false); odd.get_or_insert((clips, engine)); }
                Ok(clips) => {
                    if engine != c.voice_engine { self.store.log(format!("{} tidak bisa dipakai, video ini memakai {}. {}", c.voice_engine.label(), engine.label(), last.as_ref().map_or(String::new(), Fail::to_string)), None, None, false) }
                    keep(&clips, engine); return Ok((clips, engine));
                }
                // Yang akan pulih sendiri lebih penting diketahui daripada naskah yang ditolak satu mesin.
                Err(e) => if last.as_ref().is_none_or(|x: &Fail| x.kind != Kind::Later) { last = Some(e) }
            }
        }
        // Semua mesin yang menjawab memberi nada serupa, jadi mungkin memang begitu gayanya; videonya tidak ditahan.
        if let Some((clips, engine)) = odd { self.store.log(format!("Nada suara {} tetap tidak biasa. Dengarkan videonya sebelum tayang", c.voice), None, None, true); keep(&clips, engine); return Ok((clips, engine)) }
        Err(last.unwrap_or_else(|| fail("Suara AI tidak tersedia")))
    }

    /// Suara bawaan ponsel, satu rekaman per baris. Ponsel hanya punya satu suara, jadi nadanya digeser mendekati suara Gemini pilihan tiap baris di [voices].
    fn phone(&self, lines: &[String], voices: &[String], dir: &str) -> Res<Vec<Vec<f32>>> {
        let plain = self.utter(lines, &vec![1.0; lines.len()], dir)?; let now = audio::pitch(&plain.concat());
        let tones: Vec<f32> = voices.iter().map(|v| crate::voices::shift(v, now)).collect(); if tones.iter().all(|t| (t - 1.0).abs() < 0.08) { return Ok(plain) }
        self.utter(lines, &tones, dir)
    }
    fn utter(&self, lines: &[String], tones: &[f32], dir: &str) -> Res<Vec<Vec<f32>>> {
        // Dua video bisa dibacakan bersamaan, jadi tiap permintaan punya folder sendiri.
        let language = self.store.get().company.language.clone(); let dir = self.dir(&format!("{dir}-{}", random_hex(4)))?;
        let said = self.host.on("say", json!({"lines": lines, "tones": tones, "language": language, "dir": dir}))?;
        let clips: Vec<Option<Vec<f32>>> = lines.iter().enumerate().map(|(i, _)| said[i].text().and_then(|f| std::fs::read(f).ok()).and_then(|b| audio::read_wav(&b).ok())).collect();
        let _ = std::fs::remove_dir_all(dir);
        if clips.iter().all(Option::is_none) { self.store.log(format!("Tidak ada suara: isi kunci Google AI Studio di Pengaturan, atau pasang suara {language} lewat Setelan > Text-to-speech."), None, None, true) }
        Ok(clips.into_iter().zip(lines).map(|(c, l)| c.unwrap_or_else(|| audio::silence(l))).collect())
    }

    /// Contoh satu suara dengan gaya bicara channel [p], persis dari mesin [engine]. Contoh suara AI disimpan, jadi memutarnya lagi tidak memakan jatah.
    /// [part]: suara ini sebagai pencerita atau tokoh video panjang, lengkap dengan umur dan temponya.
    pub fn try_voice(&self, p: Platform, voice: &str, engine: VoiceEngine, part: Option<Part>) -> Res<PathBuf> {
        if voice.is_empty() || !voice.chars().all(|c| c.is_ascii_alphanumeric()) { return Err(fail("Suara ini tidak dikenal")) }
        let s = self.store.get(); let style = part.as_ref().map_or_else(|| self.style(&s.channel(p).settings), |x| format!("{}, {}, jeda alami", s.company.language, or_calm(&x.style)));
        let text = if let Some(x) = &part { x.text(&s.company.language) } else if s.company.language.contains("Inggris") { "One day on Venus is longer than its whole year! How is that possible? Come on, let's find out together." }
            else if s.company.language.contains("Melayu") { "Satu hari di planet Zuhrah lebih lama daripada satu tahunnya! Macam mana boleh jadi? Jom, kita cari tahu bersama-sama." }
            else { "Satu hari di planet Venus lebih lama dari satu tahunnya! Kok bisa? Yuk, kita cari tahu bareng-bareng." };
        let dir = self.dir("contoh-suara")?; let lines = [text.to_string()];
        let shaped = |raw: PathBuf| -> Res<PathBuf> {
            let Some((tone, tempo)) = part.as_ref().map(|x| x.shape).filter(|x| *x != (1.0, 1.0)) else { return Ok(raw) };
            let out = raw.with_extension(format!("{:.0}-{:.0}.wav", tone * 100.0, tempo * 100.0)); std::fs::write(&out, audio::write_wav(&audio::reshape(&audio::read_wav(&std::fs::read(raw)?)?, tone, tempo)))?; Ok(out)
        };
        let (out, x) = if engine == VoiceEngine::PONSEL {
            let clip = self.phone(&lines, &[voice.to_string()], "suara-coba")?.remove(0);
            if clip.iter().all(|v| *v == 0.0) { return Err(fail("Ponsel ini belum punya suara untuk bahasa itu. Pasang lewat Setelan > Text-to-speech")) }
            (dir.join("ponsel.wav"), clip)
        } else {
            let out = dir.join(format!("{voice}-{}-{:x}.wav", engine.name(), fingerprint(&[text, &style])));
            if out.exists() { return shaped(out) }
            if !self.gemini.ready() { return Err(fail("Isi kunci Google AI Studio di Pengaturan dulu. Gratis dari aistudio.google.com/apikey")) }
            // Penggantinya tidak diputar diam-diam: yang didengar harus sama dengan yang dipilih.
            (out, self.gemini.read(&lines, voice, &style, engine)?.remove(0))
        };
        std::fs::write(&out, audio::write_wav(&audio::level(x)))?;
        shaped(out)
    }

    /// Gambar partikel pemilik untuk efek yang dipakai naskah ini.
    fn sprites(&self, board: &Storyboard) -> BTreeMap<&'static str, PathBuf> {
        let assets = &self.store.get().assets; if assets.iter().all(|a| a.particles == 0) { return BTreeMap::new() }
        let mut all: Vec<Effect> = board.shots.iter().map(|s| s.effect).collect(); all.sort(); all.dedup();
        all.into_iter().filter_map(|e| {
            let words: &[&str] = match e {
                Effect::API => &["flame", "fire"], Effect::ASAP => &["smoke"], Effect::KABUT => &["fog", "smoke", "cloud"], Effect::UAP => &["steam", "smoke"], Effect::PERCIKAN => &["spark"], Effect::KILAU => &["star", "flare"],
                Effect::LEDAKAN => &["explosion", "muzzle", "fire"], Effect::LISTRIK => &["lightning", "electric"], Effect::HUJAN => &["rain"], Effect::SALJU => &["snow", "snowflake"], Effect::GELEMBUNG => &["bubble"], Effect::DEBU => &["dust"],
                Effect::AURA => &["aura", "magic", "twirl"], Effect::KUNANG_KUNANG => &["glow", "light"], Effect::CIPRATAN => &["splash", "drop"], _ => return None,
            };
            Some((e.name(), self.depot.sprite(assets, words)?))
        }).collect()
    }

    /// Rekaman semua baris disambung, dengan letak tiap baris dan katanya, serta kerasnya suara tiap gambar.
    /// [tale]: video panjang, yang napas antarbarisnya lebih lega dan berhenti sejenak sebelum kejutan.
    pub fn timeline(lines: &[String], clips: &[Vec<f32>], tale: bool) -> (Vec<f32>, Vec<reel::Line>, Vec<f32>) {
        let mut voice = vec![]; let mut all = vec![];
        for (i, (text, clip)) in lines.iter().zip(clips).enumerate() {
            // Akhir bab diberi hening yang cukup, jadi pergantian bab tidak pernah memotong kata terakhir.
            let gap = if !tale { GAP } else { RATE / 100 * match lines.get(i + 1) { None => 70, Some(n) => 34 + if text.trim_end().ends_with(['?', '…']) || text.trim_end().ends_with("...") { 20 } else { 0 } + if crate::foley::twist(n) { 26 } else { 0 } } };
            all.push(reel::Line { text: text.clone(), start: voice.len() as f32 / RATE as f32, seconds: (clip.len() + gap) as f32 / RATE as f32, words: time_words(text, clip.len() as f32 / RATE as f32) });
            voice.extend_from_slice(clip); voice.resize(voice.len() + gap, 0.0);
        }
        let talk = (0..voice.len() * FPS / RATE).map(|f| (audio::loudness(&voice, f * RATE / FPS) * 100.0).round() / 100.0).collect();
        (voice, all, talk)
    }

    /// [page]: folder film buatan Claude; bila ada, gambarnya dari sana.
    pub fn shoot(&self, id: &str, board: &Storyboard, p: Platform, c: &ChannelSettings, tale: Option<&Tale>, models: &BTreeMap<i64, String>, photo: Option<&str>, page: Option<(&Path, Frame, bool)>, out: &Path) -> Res<VoiceEngine> {
        let lines: Vec<String> = board.shots.iter().map(|s| s.narration.clone()).collect();
        let kept = out.with_extension("suara");
        let (clips, engine) = self.cast_voices(&lines, c, tale, &kept)?;
        let (voice, times, talk) = Self::timeline(&lines, &clips, tale.is_some());
        let mut shots = vec![]; let mut scenes = vec![]; let film = page.is_none() && self.store.get().channel(p).anime(); let (troupe, casts) = players(&self.store.get(), board, p);
        for i in 0..clips.len() {
            let model = models.get(&(i as i64)).filter(|m| Path::new(m).exists());
            let reel::Line { words, start, seconds: long, .. } = times[i].clone(); let mut shot = board.shots[i].clone(); if page.is_some() { shot.headline.clear() } let shot = &shot;
            let extras = extra_files(shot, i, models); let cues = crate::shots::cues(shot, &words); let ready: Vec<bool> = extras.iter().map(Option::is_some).collect();
            if film { let past = i.checked_sub(1).map(|k| &board.shots[k]); scenes.push(scene(shot, i, past, start, long, photo.map(String::from).or_else(|| model.cloned()), &extras, &cues)) }
            shots.push(json!({"shot": shot, "start": start, "seconds": long, "cuts": crate::shots::cuts(shot, i, long, &cues, &ready), "words": words, "model": model, "extras": extras, "cues": cues, "cast": casts[i]}));
        }
        // Film yang sudah digambar tetap memakai bentuk saat ia digambar.
        let frame = page.map_or_else(|| if p.media == Media::FACEBOOK { Frame::TEGAK } else { c.frame }, |x| x.1); let solid = page.is_some_and(|x| x.2); let page = page.map(|x| x.0); let (w, h, bitrate) = self.size(frame, c.pixels); let bitrate = if tale.is_some() { lighter(bitrate) } else { bitrate };
        // Waktunya ditulis ulang dari rekaman yang dipakai sekarang, jadi mengganti suara tidak perlu menggambar ulang filmnya.
        let sounds = match page { Some(d) => { reel::write(d, &reel::Data { canvas: frame.canvas(), width: w, height: h, lines: &times, talk: &talk, photo: photo.is_some(), solid }, photo.map(Path::new))?; reel::tried(self.host.on("page", reel::trial(d, w, h, &[], tale.is_some()))?)?.sounds } None => vec![] };
        let seed = fingerprint(&[&lines.concat()]); let (said, sound) = (voice.len() / RATE, out.with_extension("wav")); let kids = self.store.get().channel(p).kids();
        let mut sights: Vec<Sight> = times.iter().skip(1).map(|l| Sight { at: l.start, kind: Some(Noise::SLIDE), gain: 0.55, ..Default::default() }).collect();
        // Film buatan AI sudah menentukan bunyi kejadiannya sendiri; yang lain diturunkan dari arahan adegannya.
        if page.is_none() { for (x, l) in shots.iter().zip(&times) { let shot: Shot = serde_json::from_value(x["shot"].clone())?; sights.extend(stirred(&shot, l)); for c in x["cues"].items() { if let Some(at) = c.as_f64() { sights.push(Sight { at: l.start + at as f32, kind: Some(Noise::POP), gain: 0.6, ..Default::default() }) } } } }
        let (tune, mood) = match tale { Some(t) => (&c.long.tune, mood_of(t, board.music)), None => (&c.tune, board.music) };
        std::fs::write(&sound, audio::write_wav(&self.score(id, p, tune, mood, kids, tale.is_some(), voice, &times, &sights, &sounds)))?;
        let began = std::time::Instant::now();
        let reel = film.then(|| Reel { width: w, height: h, fps: FPS as u32, talk: talk.clone(), scenes, accent: accent(p), seed });
        let s = self.store.get(); let guide = s.mascot(p);
        let done = self.host.on("film", json!({"anime": reel, "page": page, "shots": shots, "talk": talk, "sound": sound, "fps": FPS, "width": w, "height": h, "bitrate": bitrate, "accent": accent(p), "neon": s.channel(p).neon(), "flat": s.channel(p).flat(), "troupe": troupe, "logo": s.channel(p).badge(), "roam": s.channel(p).settings.logo_roams && tale.is_none(), "brand": s.channel(p).name(), "mascot": guide, "size": s.size(guide), "photo": photo, "sprites": self.sprites(board), "out": out, "long": tale.is_some()}));
        let _ = std::fs::remove_file(sound);
        let done = done?;
        let hands = done["hands"].long(); self.store.log(format!("Video {said} detik dirender dalam {}{}", took(began.elapsed().as_secs()), if hands > 1 { format!(" oleh {hands} juru gambar sekaligus") } else { String::new() }), None, Some(p), false);
        for s in done["skipped"].items() { self.store.log(format!("Model 3D untuk adegan {} tidak bisa dibuka, dipakai properti bawaan", s.long() + 1), None, Some(p), true) }
        drop_voices(&kept);
        Ok(engine)
    }
}

/// Suasana satu bab, disesuaikan dengan temanya.
fn mood_of(t: &Tale, m: MusicMood) -> MusicMood { crate::tone::Theme::of(&t.theme).map_or(m, |x| x.mood(m)) }
/// Bunyi yang terlihat di satu adegan 2D atau 3D: partikelnya, lalu gerak bendanya.
fn stirred(s: &Shot, l: &reel::Line) -> Vec<Sight> {
    use Noise as K; let mut out = vec![]; let mut add = |after: f32, kind: K, gain: f32| out.push(Sight { at: l.start + after, kind: Some(kind), gain, long: l.seconds - after, ..Default::default() });
    match s.effect {
        Effect::HUJAN => add(0.0, K::RAIN, 0.5), Effect::API => add(0.0, K::FIRE, 0.55), Effect::SALJU | Effect::KABUT | Effect::DEBU => add(0.0, K::WIND, 0.35), Effect::GELEMBUNG | Effect::CIPRATAN => add(0.0, K::WATER, 0.45), Effect::KUNANG_KUNANG => add(0.0, K::NIGHT, 0.35),
        Effect::LEDAKAN => add(0.5, K::BOOM, 0.9), Effect::LISTRIK => add(0.5, K::THUNDER, 0.6), Effect::PERCIKAN => add(0.5, K::SWORD, 0.4), Effect::KILAU | Effect::AURA => add(0.5, K::SPARKLE, 0.6), Effect::CONFETTI => add(0.4, K::CHEER, 0.5), Effect::KOIN => add(0.5, K::COIN, 0.7),
        Effect::HATI => add(0.5, K::DING, 0.5), Effect::UAP | Effect::ASAP => add(0.5, K::WHOOSH, 0.3), Effect::DAUN => add(0.0, K::BIRDS, 0.35), Effect::TIDAK_ADA => (),
    }
    match s.action {
        Action::JATUH | Action::TUMPUK => add(0.9, K::THUMP, 0.7), Action::MELUNCUR | Action::MELINTAS | Action::TERBANG | Action::SPIRAL => add(0.6, K::WHOOSH, 0.6), Action::MEMBESAR => add(0.3, K::RISE, 0.5), Action::MELOMPAT => add(0.6, K::POP, 0.6), Action::GELINDING => add(0.6, K::STEP, 0.6),
        Action::RAKIT | Action::URAI => add(0.7, K::CLICK, 0.8), Action::MELELEH => add(0.6, K::SPLASH, 0.4), Action::BERDENYUT => add(0.5, K::HEART, 0.45), Action::MUNCUL => add(0.35, K::POP, 0.5), _ => (),
    }
    out
}

/// Potongan film yang mengisi [left] milidetik. Tiap potongan sedikitnya dua setengah detik, jadi baris pendek memakai lebih sedikit adegan.
pub fn cuts(at: &[f64], left: i64, seconds: f64, grey: bool) -> Vec<Value> {
    if left <= 0 || at.is_empty() { return vec![] } let n = ((left / 2500).max(1) as usize).min(at.len()); let step = at.len() as f64 / n as f64;
    (0..n).map(|k| { let ms = left * (k as i64 + 1) / n as i64 - left * k as i64 / n as i64; let from = at[(k as f64 * step) as usize].min(seconds - ms as f64 / 1000.0 - 0.5).max(0.0); json!({"from": (from * 1000.0).round() as i64, "ms": ms, "grey": grey}) }).collect()
}
/// Teks kecil bergaya manga: paling banyak tujuh kata sekali tampil, dipotong di tanda baca bila bisa.
pub fn chunks(words: &[crate::transcript::WordTime]) -> Vec<(String, f32, f32)> {
    let mut out: Vec<(String, f32, f32)> = vec![]; let mut n = 0;
    for w in words {
        let fresh = n == 0 || n >= 7 || (n >= 3 && out.last().is_some_and(|o| o.0.ends_with([',', '.', '!', '?', ';', ':'])));
        if fresh { out.push((w.word.clone(), w.start, w.end)); n = 1 } else if let Some(o) = out.last_mut() { o.0 += " "; o.0 += &w.word; o.2 = w.end; n += 1 }
    }
    for i in 1..out.len() { let next = out[i].1; if next - out[i - 1].2 < 0.8 { out[i - 1].2 = next } } out
}

/// Ukuran semua karakter unggahan yang boleh dimuat bersamaan, dan banyaknya; ponsel menengah kehabisan memori di atas ini.
const HEAVY: u64 = 160 << 20;
const FACES: usize = 6;
/// Pemain seluruh video, dan nomornya di tiap adegan. Nomor -1 adalah pemandunya. Unggahan yang tidak muat digantikan robot.
fn players(s: &AppState, b: &Storyboard, p: Platform) -> (Vec<Value>, Vec<Vec<i64>>) {
    let mut all: Vec<Value> = vec![]; let mut names: Vec<String> = vec![]; let (mut weight, mut faces) = (0u64, 0usize); let troupe = s.troupe(p);
    let casts = b.shots.iter().map(|x| {
        if x.play == Play::TIDAK_ADA { return vec![] }
        let guide = (x.robot != Presenter::TIDAK_ADA).then_some(-1);
        guide.into_iter().chain(x.cast.iter().take(CROWD).enumerate().map(|(k, n)| names.iter().position(|m| m == n).unwrap_or_else(|| {
            // Karakter yang sudah dihapus pemilik sejak storyboard dibuat diganti robot.
            let m = troupe.iter().find(|m| &m.name == n); let bytes = m.filter(|m| !m.file.is_empty()).and_then(|m| std::fs::metadata(&m.file).ok()).map(|f| f.len());
            let fits = bytes.is_some_and(|b| faces < FACES && weight + b <= HEAVY); if fits { faces += 1; weight += bytes.unwrap_or(0) }
            let color = m.map(|m| m.color).filter(|c| *c != 0).unwrap_or([0xE94B4B, 0x3D7BF2, 0x35B96B, 0xF4B72E, 0x9A5CF0, 0x1FB8B0][(k + names.len()) % 6]);
            all.push(json!({"file": m.filter(|_| fits).map(|m| &m.file), "size": m.map_or(1.0, |m| m.size.clamp(0.75, 1.3)), "color": color})); names.push(n.clone()); names.len() - 1
        }) as i64)).collect()
    }).collect();
    (all, casts)
}

/// Satu adegan film 2D. Berkas model 3D tidak bisa digambar di sini, jadi adegannya tampil tanpa benda itu.
pub fn scene(shot: &Shot, i: usize, before: Option<&Shot>, start: f32, seconds: f32, main: Option<String>, extras: &[Option<&String>], cues: &[f32]) -> Scene {
    let t = anime::take(shot, i); let fresh = before.is_none_or(|b| anime::take(b, i.saturating_sub(1)).place != t.place);
    let items: Vec<Option<String>> = std::iter::once(main).chain(extras.iter().map(|x| x.cloned())).map(|f| f.filter(|f| !f.ends_with(".glb") && Path::new(f).exists())).collect();
    let cues: Vec<f32> = std::iter::once(anime::arrival(t.act)).chain(cues.iter().copied()).collect(); let ready: Vec<bool> = items.iter().map(Option::is_some).collect();
    let views = anime::views(&t, i, fresh, seconds, &cues, &ready);
    Scene { start, seconds, cast: anime::cast(shot, t.act, i), take: t, action: shot.action, effect: shot.effect, items, cues, views }
}

/// Berkas benda tambahan satu adegan, urut menurut naskahnya; None bila modelnya tidak ada.
fn extra_files<'a>(shot: &Shot, i: usize, models: &'a BTreeMap<i64, String>) -> Vec<Option<&'a String>> {
    (0..shot.extras.len().min(EXTRAS)).map(|k| models.get(&slot(i, k)).filter(|m| Path::new(m).exists())).collect()
}

/// Rekaman tiap baris dalam satu berkas: penanda naskah, mesin suara, panjang tiap baris, lalu WAV-nya.
fn pack(clips: &[Vec<f32>], engine: VoiceEngine, mark: u64) -> Vec<u8> {
    let mut b = mark.to_le_bytes().to_vec(); b.push(engine as u8); b.extend((clips.len() as u32).to_le_bytes());
    for c in clips { b.extend((c.len() as u32).to_le_bytes()) }
    b.extend(audio::write_wav(&clips.concat())); b
}
fn unpack(b: &[u8], mark: u64) -> Option<(VoiceEngine, Vec<Vec<f32>>)> {
    let int = |p: usize| Some(u32::from_le_bytes(b.get(p..p + 4)?.try_into().ok()?) as usize);
    if b.get(..8)? != mark.to_le_bytes() { return None }
    let engine = *VoiceEngine::ALL.get(*b.get(8)? as usize)?; let n = int(9)?.min(b.len());
    let sizes = (0..n).map(|i| int(13 + i * 4)).collect::<Option<Vec<_>>>()?;
    let x = audio::read_wav(b.get(13 + n * 4..)?).ok()?; let mut at = 0;
    Some((engine, sizes.into_iter().map(|s| { let c = x.get(at..at + s).map(<[f32]>::to_vec); at += s; c }).collect::<Option<_>>()?))
}

/// Nama berkas dari nama benda.
pub(crate) fn slug(t: &str) -> String { t.to_lowercase().split(|c: char| !c.is_ascii_alphanumeric()).filter(|w| !w.is_empty()).collect::<Vec<_>>().join("-").chars().take(60).collect() }

/// Penanda isi yang tetap antarversi aplikasi.
pub(crate) fn fingerprint(parts: &[&str]) -> u64 { parts.join("\n").bytes().fold(7u64, |a, b| a.wrapping_mul(31).wrapping_add(b as u64)) }

pub fn unescape(t: &str) -> String { t.replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&") }
/// Isi satu tag meta, misalnya og:image.
pub fn meta(html: &str, name: &str) -> Option<String> {
    let low = html.to_ascii_lowercase();
    let i = [format!("property=\"{name}\""), format!("name=\"{name}\"")].iter().find_map(|k| low.find(k.as_str()))?;
    let from = low[..i].rfind('<')?; let to = i + low[i..].find('>')?; let tag = &html[from..to];
    let c = tag.to_ascii_lowercase().find("content=\"")? + 9; Some(unescape(&tag[c..c + tag[c..].find('"')?]))
}

/// Teks yang terbaca dari halaman web: judul, deskripsi, lalu isi paragrafnya.
pub fn readable_page(html: &str) -> (String, String) {
    let low = html.to_ascii_lowercase();
    let between = |a: &str, b: &str| { let i = low.find(a)?; let i = i + low[i..].find('>')? + 1; Some(html[i..i + low[i..].find(b)?].to_string()) };
    let meta = |name: &str| meta(html, name);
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

    fn sheet(&self, link: &str) -> Res<Vec<crate::sheet::Row>> { crate::sheet::read(&self.net, &self.sheets, link) }
    fn goods(&self, link: &str, id: &str) -> Res<(crate::sheet::Goods, Option<String>)> {
        let g = crate::sheet::goods(&self.net, link)?;
        let photo = if g.photo.is_empty() { None } else { crate::sheet::photo(&self.net, &g.photo) };
        let file = match photo { Some(b) => { let f = self.dir("produk")?.join(format!("{id}.jpg")); std::fs::write(&f, b)?; Some(f.display().to_string()) } None => None };
        Ok((g, file))
    }
    fn notify(&self, title: &str, text: &str) { let _ = self.host.on("notify", json!({"title": title, "text": text})); }
    fn rival(&self, url: &str) -> Res<(String, Vec<Hot>)> { crate::rival::videos(&self.net, &self.instagram, &self.tube, url) }
    fn trends(&self, country: &str, language: &str, niche: &str) -> Trends { trends(&self.net, &self.youtube, &self.trends_url, country, if language.contains("Indonesia") { "id" } else { "en" }, niche) }
    /// Benda buatan bengkel disimpan menurut namanya, jadi benda yang sama di video berikutnya tidak memakan token lagi.
    fn model(&self, job: &Job, by: &Employee) -> BTreeMap<i64, String> {
        let shots = job.storyboard.as_ref().map(|b| b.shots.as_slice()).unwrap_or_default(); let own = self.files.join("buatan");
        let kept = |s: &Shot| { let n = slug(&s.find); (!n.is_empty()).then(|| own.join(format!("{n}.glb"))) };
        let mut rest = job.clone(); let mut made = BTreeMap::new();
        for (i, s) in shots.iter().enumerate() {
            if !s.has_hero() || job.models.contains_key(&(i as i64)) { continue }
            let Some(f) = kept(s).filter(|f| crate::mesh::usable(f)) else { continue };
            if let Ok(to) = std::fs::read(&f).map_err(Fail::from).and_then(|b| self.keep(job, i as i64, &b)) { self.store.log(format!("Benda \"{}\" buatan Blender sebelumnya dipakai lagi", s.find), Some(by), Some(job.platform), false); rest.models.insert(i as i64, to.clone()); made.insert(i as i64, to); }
        }
        let new = self.workshop.build(&rest, &Choice::of(by), &self.store.get().studied(by, &shots.iter().map(|s| format!("{} {}", s.hero, s.find)).collect::<Vec<_>>().join(" ")));
        for (i, f) in &new { if let Some(to) = shots.get(*i as usize).and_then(kept) { let _ = std::fs::create_dir_all(&own); let _ = std::fs::copy(f, &to); } }
        made.extend(new); made
    }
    fn library(&self, link: &str, note: &str) -> Res<Asset> { self.depot.open(link, note) }
    fn discard(&self, asset: &str) { self.depot.remove(asset) }
    fn renew(&self, a: &Asset) -> Res<Asset> { self.depot.renew(a) }
    fn hunt(&self, words: &str) -> Res<Vec<Repo>> { self.library.repos(words) }
    fn find_skills(&self, want: &str) -> Res<Vec<Repo>> { self.library.search(want) }
    fn open_skill(&self, link: &str) -> Res<Skill> { self.library.open(link) }
    fn read_skill(&self, s: &Skill, files: &[String]) -> Res<String> { self.library.read(s, files) }

    /// Aset pemilik lebih dulu, lalu gudang gratis; keduanya tetap dipilih AI dengan melihat isinya.
    fn shelf(&self, want: &str) -> Vec<Find> {
        let mut own = self.depot.search(&self.store.get().assets, want);
        if own.iter().any(|f| crate::shelf::sure(want, &f.title)) { return own }
        own.extend(self.shelf.search(want)); own.truncate(5); own
    }
    fn drawing(&self, name: &str, strict: bool) -> Option<(String, String)> {
        if let Some(x) = self.icons.again(name) { return Some(x) }
        let x = self.icons.find(name, strict)?; if strict { self.icons.keep(name, &x.0, &x.1) } Some(x)
    }
    fn remember_drawing(&self, name: &str, svg: &str) { self.icons.keep(name, svg, "") }
    fn forget_drawing(&self, name: &str) { self.icons.forget(name) }
    fn keep_drawing(&self, job: &Job, slot: i64, svg: &str) -> Res<String> {
        let dir = self.workshop.models_of(&job.id); std::fs::create_dir_all(&dir)?;
        // Nama barunya ikut isinya, supaya pengganti yang ditolak editor terlihat sebagai berkas lain.
        let f = dir.join(format!("gambar{}-{:x}.svg", slot + 1, fingerprint(&[svg]))); std::fs::write(&f, svg)?; Ok(f.display().to_string())
    }
    fn material(&self, name: &str) -> Option<Vec<u8>> { self.depot.material(&self.store.get().assets, name) }
    fn stock(&self, kind: AssetPart, most: usize) -> Vec<String> { self.depot.names(&self.store.get().assets, kind, most) }
    fn picture(&self, f: &Find) -> Option<Vec<u8>> { self.shelf.picture(f) }
    /// Disalin ke folder pekerjaannya, supaya menghapus video tidak ikut menghapus gudangnya.
    fn fetch(&self, job: &Job, f: &Find) -> Res<String> {
        let own = f.id.strip_prefix("aset:").and_then(|x| x.split(':').next());
        let from = if own.is_some() { self.depot.model(&f.id)? } else { self.shelf.fetch(f)? };
        if let Some(id) = own { self.store.update(|s| if let Some(a) = s.assets.iter_mut().find(|a| a.id == id) { a.used += 1 }) }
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
    fn icon(&self, p: Platform, url: &str) -> Res<String> {
        if !url.starts_with("https://") { return Err(fail("Alamat foto profil tidak dikenal")) }
        let to = self.dir("logo")?.join(format!("{}-akun", p.name())); let part = to.with_extension("part"); let _ = std::fs::remove_file(&part);
        let got = self.net.download(url, &part, "Foto profil", &|_| Ok(())).and_then(|_| { let b = std::fs::read(&part)?; ensure(b.len() < 8 << 20 && image::guess_format(&b).is_ok(), "Foto profil tidak bisa dibaca")?; std::fs::rename(&part, &to)?; Ok(()) });
        let _ = std::fs::remove_file(&part); got.map(|_| to.to_string_lossy().into())
    }
    fn portrait(&self, file: &str) -> Option<Vec<u8>> {
        if !self.gemini.ready() { return None }
        let dir = self.dir("potret").ok()?;
        let shot = json!({"narration": "", "headline": "", "setting": "STUDIO", "move": "DIAM", "mood": "NETRAL", "camera": "MENDEKAT", "props": [], "robot": "UTAMA", "effect": "TIDAK_ADA", "subject": "BINTANG", "action": "MUNCUL", "hero": "", "find": "", "extras": []});
        let done = self.host.on("stills", json!({"shots": [{"shot": shot, "start": 0, "seconds": 4, "words": [], "model": null}], "accent": 0x5B6CFF, "mascot": file, "photo": null, "dir": dir, "alone": true}));
        let got = done.ok().and_then(|v| std::fs::read(v.items().first()?.text()?).ok()); let _ = std::fs::remove_dir_all(dir); got
    }
    fn preview(&self, job: &Job, _: &Channel) -> Vec<Vec<u8>> {
        let Some(b) = &job.storyboard else { return vec![] };
        let s = self.store.get();
        let photo = s.product(&job.product_id).and_then(|p| p.photo_path.as_deref());
        if s.channel(job.platform).anime() {
            // Digambar langsung di sini, tanpa mesin 3D ponsel. Saatnya dipilih ketika bendanya sedang disorot.
            let (w, h) = s.channel(job.platform).frame().canvas(); let (w, h) = (w / 2, h / 2);
            let scenes = b.shots.iter().enumerate().map(|(i, x)| scene(x, i, i.checked_sub(1).map(|k| &b.shots[k]), 0.0, 4.0, photo.map(String::from).or_else(|| job.models.get(&(i as i64)).cloned()), &[], &[])).collect();
            let show = Show::new(Reel { width: w, height: h, fps: FPS as u32, talk: vec![], scenes, accent: accent(job.platform), seed: fingerprint(&[&job.id]) }); let mut page = vec![0u8; (w * h * 4) as usize];
            return (0..b.shots.len()).filter_map(|i| { show.scene(i, 2.1, 0.4, &mut page); let rgb: Vec<u8> = page.chunks_exact(4).flat_map(|p| [p[0], p[1], p[2]]).collect(); let mut out = vec![]; image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, 82).encode(&rgb, w, h, image::ExtendedColorType::Rgb8).ok().map(|_| out) }).collect();
        }
        let (troupe, casts) = players(&s, b, job.platform);
        let shots: Vec<Value> = b.shots.iter().enumerate().map(|(i, x)| json!({"shot": x, "start": 0, "seconds": 4, "words": [], "model": job.models.get(&(i as i64)).filter(|m| Path::new(m).exists()), "extras": extra_files(x, i, &job.models), "cast": casts[i]})).collect();
        let Ok(dir) = self.dir(&format!("tinjau-{}", job.id)) else { return vec![] };
        let guide = s.mascot(job.platform);
        let done = self.host.on("stills", json!({"shots": shots, "accent": accent(job.platform), "neon": s.channel(job.platform).neon(), "flat": s.channel(job.platform).flat(), "troupe": troupe, "mascot": guide, "size": s.size(guide), "photo": photo, "dir": dir}));
        let all = match done { Ok(v) => v.items().iter().filter_map(|f| std::fs::read(f.text()?).ok()).collect(), Err(e) => { self.store.log(format!("Pratinjau adegan gagal: {e}"), None, Some(job.platform), true); vec![] } };
        let _ = std::fs::remove_dir_all(dir);
        all
    }

    fn styles(&self, fresh: bool) -> crate::looks::Catalog {
        let now = self.store.now(); let old = crate::looks::catalog(&self.files); if !fresh && now - old.at < crate::looks::DAY { return old }
        match crate::looks::refresh(&self.net, &self.library.raw, &self.files, now) {
            Ok(new) if !new.is_empty() => { let text = format!("Gaya film baru dari Lemo-Opuscar: {}", new.join(", ")); self.store.log(text.clone(), None, None, false); self.notify("Ada gaya video baru", &text) }
            Ok(_) => (),
            Err(e) => self.store.log(format!("Daftar gaya film belum bisa diperbarui: {e}"), None, None, true),
        }
        crate::looks::catalog(&self.files)
    }
    fn songs(&self, fresh: bool) -> crate::music::Songs {
        let now = self.store.now(); let old = crate::music::catalog(&self.files); if !fresh && now - old.at < crate::looks::DAY { return old }
        match crate::music::refresh(&self.net, &self.songs, &self.files, now) {
            Ok(new) if !new.is_empty() => { let text = take(&new.join(", "), 200); self.store.log(format!("Lagu gratis baru: {text}"), None, None, false); self.notify("Ada lagu gratis baru", &text) }
            Ok(_) => (),
            Err(e) => { self.store.log(format!("Daftar musik belum bisa diperbarui: {e}"), None, None, true); crate::music::postpone(&self.files, now) }
        }
        crate::music::catalog(&self.files)
    }
    fn keep_html(&self, job: &Job, html: &str) -> Res<String> {
        let dir = self.workshop.models_of(&job.id).join("html"); std::fs::create_dir_all(&dir)?; std::fs::write(dir.join("animasi.html"), reel::clocked(html))?; std::fs::write(dir.join("jam.js"), reel::CLOCK)?; Ok(dir.display().to_string())
    }
    fn paints(&self, by: &Employee) -> bool { let who = Choice::of(by); self.workshop.hand(&who).is_some() || self.workshop.tired(&who) }
    fn maker(&self) -> String { self.workshop.made_by() }
    fn compose(&self, job: &Job, by: &Employee, about: &str, orders: &str, look: &str) -> Res<Option<PathBuf>> {
        let who = Choice::of(by); let s = self.store.get(); let ch = s.channel(job.platform);
        // Jatah yang habis pulih sendiri; menunggu lebih baik daripada gambar dengan gaya lain.
        let rest = || if self.workshop.hand(&who).is_none() { Err(later("Jatah Claude dan ChatGPT-mu sedang habis. Filmnya digambar begitu jatahnya pulih")) } else { Ok(None) };
        if self.workshop.hand(&who).is_none() { return rest() }
        let script = job.script.as_ref().ok_or_else(|| fail("Naskah belum ada"))?;
        // Kalimat yang akan diucapkan di videonya, sama dengan yang dipakai shoot().
        let lines = &job.storyboard.as_ref().map_or_else(|| script.lines.clone(), |b| b.shots.iter().map(|s| s.narration.clone()).collect());
        let out = self.dir("video")?.join(format!("{}.mp4", job.id));
        let (clips, _) = self.cast_voices(lines, &long_voice(ch, job), job.tale.as_ref(), &out.with_extension("suara"))?; let (_, times, talk) = Self::timeline(lines, &clips, job.tale.is_some());
        let dir = self.workshop.models_of(&job.id).join("film"); let inside = format!("/kerja/{}/film", job.id);
        // Pemeriksaannya cukup setengah ukuran; perkakasnya menggambar dengan satuan yang sama.
        let frame = if job.tale.is_some() { Frame::LEBAR } else { ch.frame() }; let (w, h) = frame.canvas(); let (w, h) = (w / 2, h / 2); let photo = s.product(&job.product_id).and_then(|p| p.photo_path.as_deref()).map(Path::new).filter(|p| p.exists());
        reel::write(&dir, &reel::Data { canvas: frame.canvas(), width: w, height: h, lines: &times, talk: &talk, photo: photo.is_some(), solid: job.solid }, photo)?;
        let guide = crate::looks::useful(&crate::looks::guide(&self.net, &self.library.raw, &self.files, look)?); let style = crate::looks::catalog(&self.files).all.into_iter().find(|l| l.slug == look).map_or_else(|| look.to_string(), |l| if l.name.eq_ignore_ascii_case(look) { l.name } else { format!("{} ({})", l.name, look.replace('-', " ")) });
        // Bab lanjutan memakai kode tokoh bab pertama.
        let saga = job.tale.as_ref().map(|_| { let first = crate::company::saga::part_id(crate::company::saga::whole_id(&job.id), 0); if first == job.id { String::new() } else { std::fs::read_to_string(self.workshop.models_of(&first).join("film/film.js")).ok().and_then(|c| reel::cast_in(&c)).unwrap_or_default() } });
        let brief = reel::Brief { saga, title: &script.title, about, orders, learned: &take(&s.studied(by, &lines.join(" ")), 1500), script, kids: ch.kids(), photo, look, style: &style, frame, solid: job.solid };
        let judge = |files: &[PathBuf]| -> Option<Vec<String>> { let all: Vec<_> = files.iter().enumerate().filter_map(|(i, f)| Some((format!("Lembar {}", i + 1), std::fs::read(f).ok()?))).collect(); let (ask, schema) = (reel::question(&brief, &times, &guide), reel::Verdict::schema()); let v = self.look(&ask, &all, &schema).or_else(|| self.eyes.look(&ask, &all, &schema).ok())?; Some(reel::faults(serde_json::from_value(v).ok()?, times.len())) };
        // Ponsel tanpa WebGL ketahuan di sini, sebelum satu token pun terpakai.
        if job.solid && !std::fs::read_to_string(dir.join("untuk")).is_ok_and(|k| k.starts_with("3D ")) && self.host.on("page", reel::trial(&dir, w, h, &[], job.tale.is_some())).and_then(reel::tried).is_ok_and(|t| t.errors.iter().any(|e| e.contains("WebGL"))) { return Err(fail("WebView ponsel ini tidak menyediakan WebGL untuk animasi 3D. Perbarui Android System WebView di Play Store, atau pilih 2D di menu Atur")) }
        let made = reel::compose(&|what, system, prompt, see| { let made = self.workshop.create(&who, what, system, prompt, see); if let Some((_, n)) = &made { crate::base::meter::paid(*n); let gpt = self.maker() == "ChatGPT"; self.store.update(|s| if gpt { s.ai.gpt_calls += 1; s.ai.gpt_tokens += n } else { s.ai.claude_calls += 1; s.ai.claude_tokens += n }) } made }, &brief, &times, &guide, &dir, &inside, &|at| self.host.on("page", reel::trial(&dir, w, h, at, job.tale.is_some())).and_then(reel::tried), &judge, &|t| self.store.log(t, Some(by), Some(job.platform), false));
        for f in std::fs::read_dir(&dir)?.flatten().map(|f| f.path()) { if f.extension().is_some_and(|x| x == "jpg") { let _ = std::fs::remove_file(f); } }
        match made {
            Some(_) => Ok(Some(dir)),
            None => rest(),
        }
    }
    fn film(&self, job: &Job, ch: &Channel) -> Res<(PathBuf, String)> {
        let dir = self.dir("video")?; let out = dir.join(format!("{}.mp4", job.id));
        let s = self.store.get();
        // Rekaman suara milik pekerjaan yang sudah dihapus tidak dipakai lagi.
        for f in std::fs::read_dir(&dir)?.flatten().map(|f| f.path()).filter(|f| f.extension().is_some_and(|x| x == "suara")) {
            if f.file_stem().and_then(|n| n.to_str()).is_none_or(|n| s.job(crate::company::saga::whole_id(n.split("-s").next().unwrap_or(n))).is_none()) { let _ = std::fs::remove_file(f); }
        }
        if job.html() { return self.play(job, ch, &out) }
        if let Some(t) = job.tale.as_ref().filter(|t| t.film()) { return self.weave(job, ch, t, &out) }
        let photo = s.product(&job.product_id).and_then(|p| p.photo_path.as_deref());
        // Film gambar AI langsung dari naskahnya, tanpa storyboard.
        let board = match (&job.storyboard, &job.script) { (Some(b), _) => b.clone(), (None, Some(x)) if job.page().is_some() => narrated(x, if let Some(c) = job.tale.as_ref().and_then(|t| t.chapters.first()) { c.music } else { crate::tone::guess(&format!("{} {}", x.title, x.lines.join(" ")), ch.kids()) }), _ => return Err(fail("Storyboard belum ada")) };
        let engine = self.shoot(&job.id, &board, job.platform, &long_voice(ch, job), job.tale.as_ref(), &job.models, photo, job.page().map(|d| (d, job.frame, job.solid)), &out)?;
        Ok((out, if engine == VoiceEngine::PONSEL { engine.label().into() } else { format!("{}, {}", job.tale.as_ref().map_or_else(|| ch.settings.voice.clone(), cast_names), engine.label()) }))
    }

    fn movies(&self, words: &str) -> Res<Vec<Movie>> { crate::movies::list(&self.net, &self.archive, words) }
    fn obtain(&self, job: &Job, m: &Movie) -> Res<Movie> {
        let id = crate::company::saga::whole_id(&job.id); let mut out = m.clone(); let dir = self.dir("klip")?; let file = dir.join(format!("{}.mp4", id));
        if !m.mine {
            if !file.exists() {
                // Yang terputus di tengah unduhan kembali ke halaman asalnya; bagian yang sudah ada dilanjutkan.
                let code = crate::movies::id_of(&m.page).unwrap_or_else(|| m.uri.clone()); let (found, subs) = crate::movies::open(&self.net, &self.archive, &code)?; self.store.log(format!("Mengunduh film \"{}\", {}", found.title, found.license), None, Some(job.platform), false);
                if let Some(u) = subs { if let Ok(r) = self.net.send(Req::get(u)) { std::fs::write(dir.join(format!("{}.srt", id)), r.body)? } }
                self.download(&ClipSource { id: id.into(), uri: found.uri.clone(), ..Default::default() })?; out = found;
            }
            out.uri = format!("file://{}", file.display());
        } else if m.uri.starts_with("http") { out.uri = if file.exists() { format!("file://{}", file.display()) } else { self.download(&ClipSource { id: id.into(), uri: m.uri.clone(), ..Default::default() })? } }
        out.seconds = self.host.on("frames", json!({"uri": out.uri, "at": [], "width": 0, "faces": false, "dir": dir}))?["seconds"].as_f64().unwrap_or(0.0);
        if out.seconds < 240.0 { return Err(refused("Filmnya harus utuh, sedikitnya empat menit")) } Ok(out)
    }
    fn scenes(&self, job: &Job, m: &Movie) -> Res<Vec<crate::movies::Scene>> {
        use crate::movies::{self, Scene}; const FEW: usize = 36; let id = crate::company::saga::whole_id(&job.id);
        let dir = self.dir("klip")?; let saved = dir.join(format!("{}.adegan.json", id)); let half = dir.join(format!("{}.sebagian.json", id));
        let read = |f: &Path| -> Option<Vec<Scene>> { serde_json::from_slice(&std::fs::read(f).ok()?).ok() }; if let Some(all) = read(&saved) { return Ok(all) }
        if !self.gemini.ready() { return Err(later("Isi kunci Google AI Studio di Pengaturan supaya tim bisa menonton filmnya. Gratis dari aistudio.google.com/apikey")) }
        let points = movies::points(m.seconds); let mut all = read(&half).unwrap_or_default(); let shots = self.dir("klip/bingkai")?;
        while all.len() < points.len() {
            let from = all.len(); let few = &points[from..(from + FEW).min(points.len())];
            let made = self.host.on("frames", json!({"uri": m.uri, "at": few, "width": 384, "faces": false, "dir": shots}))?;
            let pictures: Vec<(String, Vec<u8>)> = few.iter().enumerate().filter_map(|(i, t)| Some((format!("Gambar {} ({})", i + 1, crate::company::saga::clock(*t)), std::fs::read(made["files"][i].text()?).ok()?))).collect();
            // Yang ditolak penyaring Gemini atau tidak terjawab dianggap tidak layak tampil, dan sisanya tetap ditonton.
            let seen: Option<movies::Looked> = if pictures.is_empty() { None } else { match self.gemini.look(&movies::question(&m.title), &pictures, &movies::Looked::schema()) {
                Ok(v) => serde_json::from_value(v).ok(), Err(e) if e.kind == Kind::Other || matches!(e.kind, Kind::Refused(_)) && !all.is_empty() => None,
                Err(e) if matches!(e.kind, Kind::Refused(_) | Kind::Unknown) => return Err(later(format!("Gemini belum bisa menonton filmnya: {e}"))), Err(e) => return Err(e),
            } };
            for (i, t) in few.iter().enumerate() { let x = seen.as_ref().and_then(|s| s.frames.iter().find(|f| f.number == i as i64 + 1)); all.push(Scene { at: *t, about: x.map_or_else(|| "tidak terbaca".into(), |x| take(x.about.trim(), 140)), faces: x.map_or(0, |x| x.faces.clamp(0, 20)), violent: x.is_some_and(|x| x.violent), bare: x.is_none_or(|x| x.bare), said: String::new() }) }
            std::fs::write(&half, serde_json::to_vec(&all)?)?;
        }
        let _ = std::fs::remove_dir_all(&shots); if all.iter().filter(|x| x.bare).count() * 2 > all.len() { let _ = std::fs::remove_file(&half); return Err(refused("Sebagian besar film ini tidak bisa dibaca atau tidak pantas tampil")) }
        // Dialognya dari teks film bila ada, selain itu didengarkan. Tanpa dialog pun ceritanya masih terbaca dari gambarnya.
        let srt = std::fs::read_to_string(dir.join(format!("{}.srt", id))).map(|t| movies::subtitles(&t)).unwrap_or_default();
        let said = if !srt.is_empty() { srt } else { match self.transcribe(&ClipSource { id: id.into(), uri: m.uri.clone(), ..Default::default() }) {
            Ok(words) => crate::transcript::lines(&words).into_iter().map(|l| (l.start, l.text)).collect(),
            Err(e) => { self.store.log(format!("Dialog film tidak terbaca, ceritanya disusun dari gambarnya: {e}"), None, Some(job.platform), true); vec![] }
        } };
        movies::voiced(&mut all, &said); std::fs::write(&saved, serde_json::to_vec(&all)?)?; let _ = std::fs::remove_file(half); Ok(all)
    }
    fn length(&self, file: &Path) -> f64 { self.host.on("frames", json!({"uri": format!("file://{}", file.display()), "at": [], "width": 0, "faces": false, "dir": self.files})).ok().and_then(|v| v["seconds"].as_f64()).unwrap_or(0.0) }
    fn join(&self, job: &Job, parts: &[PathBuf]) -> Res<PathBuf> {
        let out = self.dir("video")?.join(format!("{}.mp4", job.id)); let s = self.store.get(); let (w, h, bitrate) = self.size(Frame::LEBAR, s.channel(job.platform).settings.pixels);
        self.host.on("join", json!({"parts": parts, "out": out, "width": w, "height": h, "bitrate": lighter(bitrate)}))?; Ok(out)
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
        if let Some(same) = s.jobs.iter().filter(|j| j.id != job.id && j.clip.as_ref() == Some(cut) && { let (a, b) = (s.channel(j.platform), s.channel(job.platform)); (a.frame(), a.settings.pixels) == (b.frame(), b.settings.pixels) }).filter_map(|j| j.video_path.as_ref()).find(|v| Path::new(v).exists()) { std::fs::copy(same, &out)?; return Ok(out) }
        let src = s.source(&cut.source_id).ok_or_else(|| fail("Video sumber sudah dihapus"))?;
        let words = captions(&self.transcribe(src)?, cut.start, cut.end);
        let kit = self.store.get(); let ch = kit.channel(job.platform); let (w, h, bitrate) = self.size(ch.frame(), ch.settings.pixels);
        self.host.on("cut", json!({"uri": src.uri, "start": cut.start, "end": cut.end, "words": words, "crop": src.crop, "width": w, "height": h, "bitrate": bitrate, "accent": accent(job.platform), "logo": self.store.get().channel(job.platform).badge(), "roam": self.store.get().channel(job.platform).settings.logo_roams, "out": out}))?;
        Ok(out)
    }
}
