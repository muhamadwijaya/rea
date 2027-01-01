//! Perakitan dan daftar perintah yang bisa dipanggil layar.
use crate::base::*;
use crate::brain::{FreeBrain, Secret};
use crate::company::{Company, Socials};
use crate::depot::Depot;
use crate::film::{Host, Studio};
use crate::gemini::Gemini;
use crate::library::Library;
use crate::mates::{Antigravity, OpenCode};
use crate::model::*;
use crate::net::Net;
use crate::roster;
use crate::schedule;
use crate::sandbox::Sandbox;
use crate::icons::Icons;
use crate::shelf::Shelf;
use crate::social::*;
use crate::store::Store;
use crate::workshop::{Need, Workshop};
use serde::de::DeserializeOwned;
use serde::Deserialize;
use serde_json::{json, Value};
use std::collections::{BTreeMap, HashMap};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, RwLock};

#[derive(Deserialize)]
#[serde(default)]
pub struct Links { pub openrouter: String, pub gemini: String, pub youtube: String, pub google: String, pub tiktok: String, pub graph: String, pub trends: String, /** {} diganti kode bahasa. */ pub wiki: String, pub sheets: String, /** Film bebas. */ pub archive: String, /** Lagu latar gratis. */ pub songs: String, /** Dua gudang model 3D gratis. */ pub gate: String, pub assets: String, /** Keahlian dari GitHub: pencariannya dan isi berkasnya. */ pub github: String, pub raw: String, pub pack: String, pub skills: String, /** Material dan model bebas pakai. */ pub haven: String, pub cg: String, /** Gambar benda 2D. */ pub icons: String, pub poll: i64 }
impl Default for Links {
    fn default() -> Links {
        Links {
            openrouter: "https://openrouter.ai/api/v1".into(), gemini: "https://generativelanguage.googleapis.com".into(), youtube: "https://www.googleapis.com".into(),
            google: "https://oauth2.googleapis.com".into(), tiktok: "https://open.tiktokapis.com".into(), graph: format!("https://graph.facebook.com/{META_VERSION}"),
            trends: "https://trends.google.com/trending/rss".into(), wiki: "https://{}.wikipedia.org".into(), sheets: "https://docs.google.com".into(), archive: crate::movies::ARCHIVE.into(), songs: crate::music::HOME.into(), gate: "https://assets.codepawl.com".into(), assets: "https://3dassets.dev".into(), github: "https://api.github.com".into(), raw: "https://raw.githubusercontent.com".into(), pack: "https://codeload.github.com".into(), skills: "https://skills.sh".into(), haven: "https://api.polyhaven.com".into(), cg: "https://ambientcg.com".into(), icons: "https://api.iconify.design".into(), poll: 5000,
        }
    }
}
#[derive(Deserialize)]
pub struct Setup { pub files: PathBuf, #[serde(default)] pub natives: PathBuf, #[serde(default)] pub arm: bool, #[serde(default)] pub ca: Option<String>, #[serde(default)] pub links: Links }

pub struct App {
    pub store: Arc<Store>, pub company: Company, pub workshop: Arc<Workshop>, pub studio: Arc<Studio>, brain: Arc<FreeBrain>,
    /// Akun YouTube tiap channel; daftarnya bertambah selama aplikasi dipakai.
    youtube: RwLock<HashMap<Platform, Arc<YouTube>>>, door: Box<dyn Fn(Platform) -> Arc<YouTube> + Send + Sync>, tiktok: Arc<TikTok>, meta: Arc<Meta>, host: Arc<dyn Host>, stop_login: AtomicBool,
}

/// Mengambil satu isian argumen sesuai jenisnya.
/// Peran untuk contoh suara: tokoh dengan umurnya, atau pencerita dengan cara bercerita dan temponya. Tanpa keduanya, suara channel biasa.
fn part(a: &Value) -> Res<Option<crate::film::Part>> {
    if a["hero"].is_object() { let h: Hero = get(a, "hero")?; return Ok(Some(crate::film::Part { style: "percakapan alami, sesuai perasaannya".into(), shape: crate::voices::shape(&h), hero: true })) }
    if a["teller"].is_object() { let t: Tale = get(a, "teller")?; return Ok(Some(crate::film::Part { style: t.cast().swap_remove(0).style, shape: (1.0, t.tempo.clamp(80, 125) as f32 / 100.0), hero: false })) }
    Ok(None)
}
fn get<T: DeserializeOwned>(a: &Value, k: &str) -> Res<T> { serde_json::from_value(a[k].clone()).map_err(|e| fail(format!("Argumen {k}: {e}"))) }
fn done() -> Res<Value> { Ok(Value::Null) }

impl App {
    pub fn open(setup: Setup, host: Arc<dyn Host>) -> App {
        if let Some(ca) = &setup.ca { crate::net::trust(ca) }
        let l = &setup.links;
        let changed = |h: &Arc<dyn Host>| -> Box<dyn Fn() + Send + Sync> { let h = h.clone(); Box::new(move || { let _ = h.on("changed", Value::Null); }) };
        let store = Arc::new(Store::open(setup.files.join("perusahaan.json"), Arc::new(now), changed(&host)));
        let h = host.clone();
        let secret: Secret = Arc::new(move |k| h.on("secret", json!(k)).ok()?.text().filter(|t| !t.trim().is_empty()));
        let h = host.clone();
        let put: PutSecret = Arc::new(move |pairs| { let m: BTreeMap<_, _> = pairs.iter().cloned().collect(); let _ = h.on("secrets", json!(m)); });
        let keys = Keys { get: secret.clone(), put };
        let (k, api, auth) = (keys.clone(), l.youtube.clone(), l.google.clone());
        let door = Box::new(move |p: Platform| Arc::new(YouTube::new(k.clone(), &api, &auth, p)));
        let tubes: HashMap<Platform, Arc<YouTube>> = store.get().channels.iter().map(|c| c.platform).filter(|p| p.media == Media::YOUTUBE).map(|p| (p, door(p))).collect();
        let youtube = tubes[&Platform::YOUTUBE].clone();
        let tiktok = Arc::new(TikTok::new(keys.clone(), &l.tiktok, l.poll, { let h = host.clone(); Box::new(move |act, post| h.on("window", json!({"site": Media::TIKTOK, "act": act, "post": post}))) }));
        let meta = Arc::new(Meta::new(keys, &l.graph, l.poll).windowed({ let h = host.clone(); move |m, act, post| h.on("window", json!({"site": m, "act": act, "post": post})) }));
        let h = host.clone();
        let dns = Box::new(move || h.on("dns", Value::Null).map(|v| v.items().iter().filter_map(|x| x.text()).collect()).unwrap_or_default());
        let workshop = Arc::new(Workshop::new(Sandbox::new(&setup.files, setup.natives.clone(), setup.arm, dns), store.clone(), changed(&host)));
        let gemini = Arc::new(Gemini::new(secret.clone(), &l.gemini));
        let w = workshop.clone();
        let mut brain = FreeBrain::new(secret, store.clone(), &l.openrouter, w, Some(gemini.clone()));
        brain.mates = vec![Arc::new(OpenCode::new(workshop.clone())), Arc::new(Antigravity(workshop.clone()))];
        let brain = Arc::new(brain);
        let shelf = Shelf { net: Net::new(1), gate: l.gate.clone(), assets: l.assets.clone(), dir: setup.files.join("gudang") };
        let files = setup.files.clone(); let depot = Depot { net: Net::new(2), api: l.github.clone(), raw: l.raw.clone(), pack: l.pack.clone(), haven: l.haven.clone(), cg: l.cg.clone(), dir: setup.files.join("aset") };
        depot.tidy();
        // Pembacaan yang terputus karena aplikasinya mati tidak akan selesai sendiri.
        if store.get().assets.iter().any(|x| x.stage == AssetStage::READ) { store.update(|s| for x in &mut s.assets { if x.stage == AssetStage::READ { x.stage = AssetStage::FAILED; x.error = "Aplikasi tertutup sebelum selesai dibaca".into() } }) }
        let studio = Arc::new(Studio { eyes: brain.clone(), instagram: Instagram(meta.clone()), tube: "https://www.youtube.com".into(), depot, host: host.clone(), store: store.clone(), gemini, workshop: workshop.clone(), youtube: youtube.clone(), files: setup.files, net: Net::new(2), trends_url: l.trends.clone(), wiki: l.wiki.clone(), sheets: l.sheets.clone(), archive: l.archive.clone(), songs: l.songs.clone(), shelf, icons: Icons { net: Net::new(1), home: l.icons.clone(), dir: files.join("gambar") }, library: Library { net: Net::new(1), api: l.github.clone(), raw: l.raw.clone(), pack: l.pack.clone(), index: l.skills.clone() } });
        let mut socials: Socials = [
            (Platform::TIKTOK, tiktok.clone() as Arc<dyn Social>),
            (Platform::INSTAGRAM, Arc::new(Instagram(meta.clone()))), (Platform::FACEBOOK, Arc::new(Facebook(meta.clone()))),
        ].into();
        for (p, y) in &tubes { socials.insert(*p, y.clone()); }
        App { company: Company::new(store.clone(), brain.clone(), studio.clone(), socials), store, workshop, studio, brain, youtube: RwLock::new(tubes), door, tiktok, meta, host, stop_login: AtomicBool::new(false) }
    }

    /// Setelah masuk, namanya dibaca supaya pemilik tahu akun mana yang terhubung.
    fn verify(&self, p: Platform) -> Res<Value> {
        let account = self.company.social(p).account()?; self.company.badge(p, &account); let name = account.name;
        self.store.update(|s| s.channel_mut(p).account_name = name.clone());
        Ok(json!(name))
    }

    /// Aset langsung tampil di daftar selagi isinya dibaca, dan tetap tampil beserta sebabnya bila gagal.
    fn add_asset(&self, url: &str, file: &str, name: &str, note: &str) -> Res<()> {
        let url = url.trim(); if url.is_empty() && file.is_empty() { return Err(fail("Tempel tautannya atau pilih berkasnya dulu")) }
        if !url.is_empty() && self.store.get().assets.iter().any(|x| x.url == url && x.stage != AssetStage::FAILED) { return Err(fail("Tautan itu sudah ada di gudang")) }
        let wait = random_hex(8); let at = now();
        self.store.update(|s| { s.assets.retain(|x| url.is_empty() || x.url != url); s.assets.insert(0, Asset { id: wait.clone(), at, url: url.into(), title: if name.is_empty() { url.into() } else { name.into() }, note: note.into(), stage: AssetStage::READ, ..Default::default() }) });
        let got = if file.is_empty() { self.studio.depot.open(url, note) } else { self.studio.depot.import(file.as_ref(), name, note) };
        let mut kept = false;
        self.store.update(|s| if let Some(x) = s.assets.iter_mut().find(|x| x.id == wait) { kept = true; match &got { Ok(a) => *x = Asset { at, ..a.clone() }, Err(e) => { x.stage = AssetStage::FAILED; x.error = e.text.clone() } } });
        let a = got?; if !kept { self.studio.depot.remove(&a.id); return Ok(()) }
        self.store.log(format!("Aset 3D baru untuk tim: {} ({} model, {} material, {} partikel)", a.title, a.models, a.materials, a.particles), None, None, false);
        Ok(())
    }

    /// Akun YouTube yang dituju perintah ini.
    fn tube(&self, a: &Value) -> Res<(Platform, Arc<YouTube>)> { let p: Platform = get(a, "platform")?; let y = self.youtube.read().unwrap_or_else(|e| e.into_inner()).get(&p).cloned().ok_or_else(|| fail("Channel ini sudah tidak ada"))?; Ok((p, y)) }

    /// Kantor baru saja dimatikan: yang sedang berjalan untuknya ikut dihentikan saat itu juga, termasuk Claude di bengkel.
    fn shut(&self, p: Platform) -> Res<()> {
        let s = self.store.get(); let team = format!("{}-", p.name());
        if s.closed() { self.company.halt(); self.workshop.quit(); self.host.on("halt", Value::Null)?; }
        else if self.store.working().keys().any(|k| *k == format!("{team}RENDER")) { self.host.on("halt", Value::Null)?; }
        self.store.log("Kantor dimatikan. Semua pekerjaannya berhenti dan AI tidak dipakai", None, Some(p), false);
        Ok(())
    }

    pub fn call(&self, cmd: &str, a: &Value) -> Res<Value> {
        let c = &self.company;
        let id = || a["id"].text().unwrap_or_default();
        let stop = || self.stop_login.load(Ordering::Relaxed);
        match cmd {
            "state" => {
                let s = self.store.get(); let mut v = json!({"state": &*s, "working": self.store.working(), "shop": self.workshop.state()});
                // Skor jam yang benar-benar dipakai jadwal, sudah digabung dengan performa nyata.
                v["state"]["earned"] = s.channels.iter().map(|c| (c.platform.name().to_string(), json!(s.earned(now(), Some(c.platform))))).collect::<serde_json::Map<_, _>>().into();
                v["state"]["earnedAll"] = json!(s.earned(now(), None));
                v["state"]["fyp"] = s.channels.iter().map(|c| (c.platform.name().to_string(), json!(schedule::blend(&c.hours, &s.jobs.iter().filter(|j| j.platform == c.platform).collect::<Vec<_>>(), &c.beats)))).collect::<serde_json::Map<_, _>>().into();
                v["state"]["reach"] = s.channels.iter().map(|c| (c.platform.name().to_string(), json!(crate::reach::reach(c.platform, &s.jobs, c.settings.by_app)))).collect::<serde_json::Map<_, _>>().into();
                v["state"]["fypNotes"] = s.channels.iter().map(|c| (c.platform.name().to_string(), json!(schedule::basis(c, &s.jobs.iter().filter(|j| j.platform == c.platform).collect::<Vec<_>>())))).collect::<serde_json::Map<_, _>>().into();
                return Ok(v);
            }
            "caption" => return Ok(json!(self.store.get().job(&id()).and_then(Job::post).map(|x| full_caption(&x, 2200)))),
            "webPost" => { c.claim(&id()); let s = self.store.get(); let j = s.job(&id()).ok_or_else(|| fail("Pekerjaan sudah dihapus"))?; return Ok(web_post(&c.post_of(j)?, j.platform.media)) }
            "tick" => return Ok(json!(c.tick())),
            // Aplikasinya sempat mati mendadak; proses yang baru melaporkan sebabnya.
            "fell" => { let why: String = get(a, "why")?; self.store.log(format!("Aplikasi sempat tertutup: {}. Sudah dibuka lagi dan pekerjaan tim dilanjutkan.", take(&why, 200)), None, None, true) }
            "supervise" => return Ok(json!(c.supervise(get(a, "platform")?))),
            "halt" => { c.halt(); self.host.on("halt", Value::Null)?; }

            "company" => { let v: CompanySettings = serde_json::from_value(a.clone())?; let at = now(); self.store.update(|s| { if s.company.board != v.board { s.board_at = at } s.company = v }) }
            "channel" => {
                let (p, v): (Platform, ChannelSettings) = (get(a, "platform")?, get(a, "settings")?); let off = !v.enabled;
                let at = now();
                let was = self.store.update(|s| { if s.has(p) && s.channel(p).settings.board != v.board { s.board_at = at } s.channels.iter_mut().find(|c| c.platform == p).map(|c| std::mem::replace(&mut c.settings, v).enabled) }) == Some(true);
                if was && off { self.shut(p)? }
            }
            "jobDesk" => { let text: String = get(a, "text")?; self.store.update(|s| if let Some(e) = s.staff.iter_mut().find(|e| e.id == id()) { e.job_desk = text }) }
            "recruit" => c.recruit(&id(), get(a, "platform")?)?,
            "answer" => c.answer(&id(), get(a, "yes")?, a["note"].as_str().unwrap_or(""))?,
            "addAsset" => self.add_asset(a["url"].as_str().unwrap_or(""), a["file"].as_str().unwrap_or(""), a["name"].as_str().unwrap_or(""), a["note"].as_str().unwrap_or(""))?,
            "retryAsset" => { let old = self.store.get().assets.iter().find(|x| x.id == id()).cloned().ok_or_else(|| fail("Aset itu sudah dihapus"))?; self.store.update(|s| s.assets.retain(|x| x.id != old.id)); self.add_asset(&old.url, "", "", &old.note)? }
            "removeAsset" => { self.store.update(|s| { let away: Vec<String> = s.assets.iter().filter(|x| x.id == id() && !x.url.is_empty()).map(|x| x.url.clone()).collect(); s.gone.extend(away); s.assets.retain(|x| x.id != id()) }); self.studio.depot.remove(&id()) }
            "addThing" => {
                let mut file: String = a["file"].text().unwrap_or_default(); let asset = a["asset"].text().unwrap_or_default();
                if !asset.is_empty() { let from = self.studio.depot.first(&asset)?; let to = std::path::Path::new(&get::<String>(a, "folder")?).join(format!("{}.unggahan", random_hex(8))); if let Some(d) = to.parent() { std::fs::create_dir_all(d)? } std::fs::copy(from, &to)?; file = to.to_string_lossy().into(); }
                return Ok(json!(c.add_thing(&get::<String>(a, "room")?, &file, a["title"].as_str().unwrap_or(""), a["hint"].as_str().unwrap_or(""))?))
            }
            "knowThing" => return Ok(json!(c.know_thing(&id(), a["hint"].as_str().unwrap_or(""))?)),
            "editThing" => return Ok(json!(c.edit_thing(&id(), &get::<String>(a, "want")?)?)),
            "placeThing" => c.place_thing(&id(), a["room"].as_str().unwrap_or(""), get(a, "x")?, get(a, "z")?, get(a, "turn")?, get(a, "size")?)?,
            "removeThing" => c.remove_thing(&id()),
            // Benda kantor ikut masuk gudang, supaya tim 3D bisa memakainya di video.
            "shareThing" => {
                let t = self.store.get().things.iter().find(|t| t.id == id()).cloned().ok_or_else(|| fail("Benda itu sudah tidak ada di kantor"))?;
                let name = format!("{}.glb", if t.find.is_empty() { &t.name } else { &t.find }.replace(['/', '\\'], " ")); let copy = std::path::Path::new(&t.file).with_extension("salin");
                std::fs::copy(&t.file, &copy)?; self.add_asset("", &copy.to_string_lossy(), &name, &format!("Dari kantor: {}", t.name))?
            }
            "removePrayer" => self.store.update(|s| s.prayers.retain(|x| x.id != id() || x.stage == PrayerStage::ASKED)),
            "dismiss" => c.dismiss(&id()),
            "rename" => c.rename(&id(), &get::<String>(a, "name")?)?,
            "prepare" => return Ok(c.prepare(&get::<String>(a, "file")?, a["title"].as_str().unwrap_or(""))?),
            "forget" => c.forget(&get::<String>(a, "file")?),
            "logo" => c.logo(get(a, "platform")?, &get::<String>(a, "file")?),
            "cast" => c.enlist(get(a, "platform")?, &get::<String>(a, "file")?, a["size"].as_f64().unwrap_or(1.0))?,
            "uncast" => c.dismiss_actor(get(a, "platform")?, &get::<String>(a, "file")?),
            "mascot" => c.mascot(get(a, "platform")?, &get::<String>(a, "file")?, a["size"].as_f64().unwrap_or(1.0))?,
            "character" => c.character(&id(), &get::<String>(a, "file")?, a["size"].as_f64().unwrap_or(1.0))?,
            "recognize" => return Ok(json!(c.recognize(&get::<String>(a, "file")?, a["hint"].as_str().unwrap_or(""))?)),
            "brain" => c.set_brain(&id(), &get::<String>(a, "ai")?, get(a, "only")?, get(a, "all")?)?,
            "brains" => c.set_every_brain(&get::<String>(a, "ai")?, get(a, "only")?)?,
            "findSkills" => return Ok(json!(c.crew.find_skills(&get::<String>(a, "query")?)?)),
            "learnSkill" => return Ok(json!(c.learn_skill(&id(), &get::<String>(a, "link")?, a["want"].as_str().unwrap_or(""), get(a, "all")?)?)),
            "dropSkill" => c.drop_skill(&id(), &get::<String>(a, "skill")?),
            "train" => c.train(true)?,
            "agency" => return Ok(json!(roster::agency())),

            "god" => {
                let (amount, period): (i64, Period) = (get(a, "amount")?, get(a, "period")?);
                self.store.record("pemilik", None, None, &format!("Menetapkan target {amount} rupiah per {}", period.label()));
                self.store.update(|s| { s.company.god_amount = amount.max(0); s.company.god_period = period; if amount <= 0 { s.strategy = None } })
            }
            "income" => {
                let i = Income { id: random_hex(8), at: now(), platform: get(a, "platform")?, amount: get(a, "amount")?, note: a["note"].text().unwrap_or_default() };
                if i.amount == 0 { return Err(fail("Isi nominalnya dulu")) }
                self.store.record("uang", None, i.platform, &format!("Uang masuk {} rupiah. {}", i.amount, i.note));
                self.store.update(|s| { s.incomes.insert(0, i); s.incomes.truncate(500) })
            }
            "removeIncome" => self.store.update(|s| s.incomes.retain(|i| i.id != id())),
            "wish" => c.wish(&get::<String>(a, "url")?, &a["note"].text().unwrap_or_default(), get(a, "platforms")?)?,
            "retryWish" => c.retry_wish(&id()),
            "removeWish" => self.store.update(|s| s.wishes.retain(|w| w.id != id())),
            "seen" => { let (p, text): (Platform, String) = (get(a, "platform")?, get(a, "text")?); let at = now(); self.store.update(|s| { let c = s.channel_mut(p); c.seen = take(&text, 4000); c.seen_at = at }) }
            "order" => c.order_now(get(a, "platform")?)?,
            "importHtml" => c.import_html(get(a, "platform")?, a["html"].as_str().unwrap_or(""), a["title"].as_str().unwrap_or(""), a["seconds"].as_f64().unwrap_or(0.0), a["long"] == true)?,
            "orderLong" => c.order_long(get(a, "platform")?)?,
            "editLine" => c.edit_line(&id(), get(a, "chapter")?, get(a, "line")?, a["text"].as_str().unwrap_or(""), a["speaker"].as_str())?,
            "recast" => c.recast(&id(), a["name"].as_str().unwrap_or(""), get(a, "sex")?, get(a, "age")?, a["voice"].as_str().unwrap_or(""))?,
            "redoChapter" => c.redo_chapter(&id(), get(a, "chapter")?)?,
            "askEdit" => return Ok(json!(c.ask_edit(&id(), a["want"].as_str().unwrap_or(""))?)),
            "addRival" => { let r = c.add_rival(get(a, "platform")?, &get::<String>(a, "url")?)?; return Ok(json!(r)) }
            "removeRival" => c.remove_rival(get(a, "platform")?, &id()),
            "retryRival" => c.retry_rival(get(a, "platform")?, &id()),
            "rivalPage" => return Ok(json!(c.rival_page(get(a, "platform")?, &id(), &a["rows"])?)),
            "dropIdea" => c.drop_idea(get(a, "platform")?, &get::<String>(a, "title")?),
            "scout" => c.scout(get(a, "platform")?),
            "removed" => c.removed(&id())?,
            "approve" => c.approve(&id()),
            "retry" => c.retry(&id()),
            "posted" => c.posted(&id()),
            "pressing" => c.pressing(&id())?,
            "unpressed" => c.unpressed(&id()),
            "resume" => c.resume(get(a, "platform")?),
            "redraw" => c.redraw(&id()),
            "revoice" => c.revoice(&id()),
            "tryVoice" => return Ok(json!(self.studio.try_voice(get(a, "platform")?, &get::<String>(a, "voice")?, get(a, "engine")?, part(a)?)?.display().to_string())),
            "discard" => c.discard(&id()),
            "addSource" => c.add_source(serde_json::from_value(a.clone())?),
            "retrySource" => c.retry_source(&id()),
            "removeSource" => c.remove_source(&id()),
            "addProduct" => { let p: Product = serde_json::from_value(a.clone())?; self.store.update(|s| s.products.push(p)) }
            "daily" => { let on: bool = get(a, "on")?; self.store.update(|s| if let Some(p) = s.products.iter_mut().find(|p| p.id == id()) { p.daily = on }) }
            "removeProduct" => {
                if let Some(f) = self.store.get().product(&Some(id())).and_then(|p| p.photo_path.as_ref()) { let _ = std::fs::remove_file(f); }
                self.store.update(|s| s.products.retain(|p| p.id != id()))
            }
            "affiliate" => c.order_affiliate(&id(), a["shareTo"].text().as_deref()),
            "sample" => {
                let s = self.store.get(); let solid = s.channel(Platform::YOUTUBE).settings.solid; let out = a["out"].text().unwrap_or_default(); let mut models = BTreeMap::new();
                // Film gambar Claude punya contoh bawaan, jadi bisa dilihat sebelum Claude masuk di Bengkel.
                let page = if s.channel(Platform::YOUTUBE).drawn() && s.channel(Platform::YOUTUBE).frame() == Frame::TEGAK { let d = Path::new(&out).with_file_name("contoh-film"); std::fs::create_dir_all(&d)?; std::fs::write(d.join("film.js"), if solid { crate::reel::SAMPLE3 } else { crate::reel::SAMPLE })?; Some(d) } else { None };
                if page.is_none() && s.channel(Platform::YOUTUBE).anime() { for (i, (n, svg)) in [("venus", VENUS), ("venus", VENUS), ("matahari", SUN), ("kado", GIFT)].into_iter().enumerate() { let f = Path::new(&out).with_file_name(format!("contoh-{n}.svg")); std::fs::write(&f, svg)?; models.insert(i as i64, f.display().to_string()); } }
                self.studio.shoot("contoh", &sample(), Platform::YOUTUBE, &s.channel(Platform::YOUTUBE).settings, None, &models, None, page.as_deref().map(|d| (d, Frame::TEGAK, solid)), out.as_ref())?;
            }
            // Hanya dipakai layar uji debug.
            "shoot" => { self.studio.shoot("contoh", &get(a, "board")?, Platform::YOUTUBE, &ChannelSettings::default(), None, &get(a, "models")?, a["photo"].text().as_deref(), None, a["out"].text().unwrap_or_default().as_ref())?; }

            "models" => { let more = self.brain.meet(); return match self.brain.refresh() { Ok(all) => Ok(json!(all.len() + more)), Err(_) if more > 0 => Ok(json!(more)), Err(e) => Err(e) } }
            "openrouterLogin" => {
                self.stop_login.store(false, Ordering::Relaxed);
                let key = self.brain.sign_in(&|url| { let _ = self.host.on("open", json!(url)); }, &stop)?;
                self.host.on("secrets", json!({"openrouter.key": key}))?;
                self.store.update(|s| { s.ai.blocked_until = 0; s.ai.note.clear() });
                return Ok(json!(self.brain.refresh()?.len()));
            }
            "wakeAi" => self.store.update(|s| for m in s.ai.crew.values_mut() { m.rest_until = 0; m.note.clear() }),
            "stopLogin" => self.stop_login.store(true, Ordering::Relaxed),
            "youtubeStart" => { self.stop_login.store(false, Ordering::Relaxed); return Ok(json!(self.tube(a)?.1.start_login()?)) }
            "youtubeWait" => {
                let (p, y) = self.tube(a)?; y.await_login(&serde_json::from_value(a["code"].clone())?, &stop)?;
                let name = self.verify(p)?; self.store.update(|s| s.channel_mut(p).nature = Nature::default());
                // Google selalu menawarkan akun yang terakhir dipakai, jadi salah pilih akun mudah terjadi tanpa disadari.
                let s = self.store.get(); let same = s.channels.iter().find(|c| c.platform != p && c.platform.media == Media::YOUTUBE && c.account_name == name.as_str().unwrap_or("") && !c.account_name.is_empty());
                if let Some(c) = same { self.store.log(format!("Akun \"{}\" juga dipakai {}. Bila tidak sengaja, putuskan lalu hubungkan lagi dan pilih channel lain di halaman Google", c.account_name, if c.platform.number == 1 { "channel pertama".into() } else { format!("channel ke-{}", c.platform.number) }), None, Some(p), true) }
                return Ok(name);
            }
            "addChannel" => {
                let p = c.add_channel(a["title"].as_str().unwrap_or(""), a["niche"].as_str().unwrap_or(""), get(a, "viewers")?, get(a, "genre")?);
                let y = (self.door)(p); self.youtube.write().unwrap_or_else(|e| e.into_inner()).insert(p, y.clone()); c.link(p, Some(y));
                return Ok(json!(p));
            }
            "removeChannel" => {
                let p: Platform = get(a, "platform")?; c.remove_channel(p)?;
                self.youtube.write().unwrap_or_else(|e| e.into_inner()).remove(&p);
                self.host.on("secrets", json!({YouTube::key(p): Value::Null}))?;
            }
            "styles" => return Ok(serde_json::to_value(crate::company::Crew::styles(&*self.studio, a["fresh"] == true))?),
            "songs" => return Ok(serde_json::to_value(crate::company::Crew::songs(&*self.studio, a["fresh"] == true))?),
            "tryMusic" => return Ok(json!(self.studio.try_music(&a["title"].text().unwrap_or_default(), if a["mood"].is_null() { MusicMood::SANTAI } else { get(a, "mood")? }, a["film"] == true)?.display().to_string())),
            "voicesFor" => return Ok(serde_json::to_value(crate::tone::cast(&a["theme"].text().unwrap_or_default()))?),
            "stylePicture" => return Ok(json!(crate::looks::picture(&self.studio.net, &self.studio.library.raw, &self.studio.files, &a["slug"].text().unwrap_or_default())?)),
            "learnKind" => { let p: Platform = get(a, "platform")?; self.store.update(|s| s.channel_mut(p).nature.at = 0) }
            "bindSheet" => return Ok(json!(c.bind_sheet(&get::<String>(a, "link")?)?)),
            "readSheet" => return Ok(json!(c.read_sheet())),
            "retryLink" => self.store.update(|s| if let Some(p) = s.products.iter_mut().find(|p| p.id == id()) { p.state = if p.name.is_empty() { LinkState::DIBACA } else { LinkState::BARU }; p.reads = 0; p.rounds = 0; p.why.clear() }),
            "tiktokLogin" => {
                self.stop_login.store(false, Ordering::Relaxed);
                self.tiktok.login(c.drafts(Platform::TIKTOK), &|url| { let _ = self.host.on("open", json!(url)); }, &stop)?;
                return self.verify(Platform::TIKTOK);
            }
            "metaPages" => return Ok(json!(self.meta.pages(&get::<String>(a, "token")?)?)),
            "metaUse" => { self.meta.choose(&get(a, "page")?); return self.verify(get(a, "platform")?) }
            "disconnect" => {
                let p: Platform = get(a, "platform")?;
                let own = YouTube::key(p); let web = web_key(p.media).filter(|k| self.host.on("secret", json!(k)).ok().and_then(|v| v.text()).is_some());
                let shared = web.is_none() && matches!(p.media, Media::INSTAGRAM | Media::FACEBOOK);
                // Login di jendela aplikasi milik satu platform; koneksi API Meta dipakai bersama, jadi hanya dilepas bila itu yang dipakai.
                let gone: &[&str] = match (p.media, web) { (Media::YOUTUBE, _) => &[&own], (Media::TIKTOK, _) => &["tt.refresh", TT_WEB], (_, Some(k)) => &[k], _ => &["meta.page_id", "meta.page_token", "meta.page_name", "meta.ig_id", "meta.ig_name"] };
                self.host.on("secrets", json!(gone.iter().map(|k| (*k, Value::Null)).collect::<BTreeMap<_, _>>()))?;
                self.store.update(|s| for x in &mut s.channels { if x.platform == p || shared && matches!(x.platform.media, Media::INSTAGRAM | Media::FACEBOOK) { x.account_name.clear(); let _ = std::fs::remove_file(std::mem::take(&mut x.avatar)); x.face.clear() } });
            }

            "setUp" => self.workshop.set_up(get::<Need>(a, "need")?),
            "cancelSetUp" => self.workshop.cancel(),
            "pasteCode" => self.workshop.paste_code(&get::<String>(a, "code")?),
            "logOut" => self.workshop.log_out(),
            "gptOut" => self.workshop.gpt_out(),
            "googleOut" => self.workshop.google_out(),
            "removeWorkshop" => self.workshop.remove(),
            "refreshLogin" => { self.workshop.refresh_gpt(); return Ok(json!(self.workshop.refresh_login())) }
            "tryWorkshop" => {
                *self.workshop.extra.lock().unwrap() = get::<BTreeMap<String, String>>(a, "env")?.into_iter().collect();
                self.workshop.refresh_login();
                return Ok(json!(self.workshop.build(&Job { id: "uji".into(), storyboard: Some(get(a, "board")?), ..Default::default() }, &Default::default(), "")));
            }
            _ => return Err(fail(format!("Perintah {cmd} tidak dikenal"))),
        }
        done()
    }
}

/// Video contoh yang bisa dibuat tanpa akun apa pun.
/// Benda untuk video contoh saat tampilannya film 2D.
const VENUS: &str = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 200'><circle cx='100' cy='100' r='92' fill='#C9772B'/><path d='M100 8 A92 92 0 0 1 188 128 A100 100 0 0 1 40 30 A92 92 0 0 1 100 8 Z' fill='#EFA94A'/><path d='M14 78 Q60 62 104 80 T190 76 L192 96 Q150 108 104 96 T10 100 Z' fill='#F7D08A'/><path d='M22 138 Q70 122 120 138 T180 142 L170 160 Q120 150 90 154 T34 160 Z' fill='#A85A1C'/><path d='M66 24 Q110 40 160 34 L170 44 Q116 56 52 36 Z' fill='#FBE3B2'/></svg>";
const SUN: &str = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 200'><path d='M100 0 L116 34 L146 10 L148 48 L188 44 L166 76 L200 96 L166 116 L188 150 L150 148 L146 190 L116 162 L100 200 L82 164 L52 190 L50 150 L10 154 L34 118 L0 100 L34 78 L12 44 L50 48 L54 10 L84 34 Z' fill='#F2801E'/><circle cx='100' cy='100' r='62' fill='#FFC52E'/><path d='M100 38 A62 62 0 0 1 160 116 A70 70 0 0 1 60 52 A62 62 0 0 1 100 38 Z' fill='#FFE680'/></svg>";
const GIFT: &str = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 200'><rect x='22' y='84' width='156' height='110' rx='8' fill='#B8243A'/><rect x='100' y='84' width='78' height='110' rx='8' fill='#E0364F'/><rect x='12' y='56' width='176' height='38' rx='8' fill='#F0506A'/><rect x='84' y='56' width='32' height='138' fill='#FFC52E'/><path d='M100 56 C60 0 20 30 52 54 Z' fill='#FFD96A'/><path d='M100 56 C140 0 180 30 148 54 Z' fill='#FFC52E'/></svg>";

pub fn sample() -> Storyboard {
    use {CameraMove as C, Mood as M, Move as G, Prop as P, Setting3D as S};
    use {Action as A, Effect as E, Presenter as R};
    let shot = |narration: &str, headline: &str, setting, subject, action, effect, robot, camera, props: &[P]| Shot {
        narration: narration.into(), headline: headline.into(), setting, r#move: if robot == R::UTAMA { G::MELAMBAI } else { G::MENGANGGUK }, mood: M::NETRAL, camera, props: props.to_vec(), hero: String::new(), find: String::new(), subject, action, effect, robot, extras: vec![], play: Play::TIDAK_ADA, cast: vec![], take: None,
    };
    let crowd = |mut s: Shot, play: Play, n: usize| { s.play = play; s.cast = ROBOTS.iter().take(n).map(|r| r.0.into()).collect(); s };
    let film = |mut s: Shot, place, hour, act, face, lens, who: &[&str]| { s.take = Some(Take { place, hour, act, face, lens }); s.cast.extend(who.iter().map(|w| w.to_string())); s };
    let mut b = Storyboard { music: MusicMood::CERIA, shots: vec![
        shot("Satu hari di planet Venus lebih lama dari satu tahunnya! Kok bisa?", "VENUS", S::LUAR_ANGKASA, P::PLANET, A::MEMBESAR, E::KILAU, R::DI_SAMPING, C::MENDEKAT, &[P::JAM, P::TANDA_TANYA]),
        crowd(shot("Venus berputar sangat lambat. Sekali putaran butuh dua ratus empat puluh tiga hari bumi.", "BERPUTAR LAMBAT", S::LUAR_ANGKASA, P::PLANET, A::BERPUTAR, E::DEBU, R::TIDAK_ADA, C::ORBIT, &[P::JAM_PASIR, P::BUMI]), Play::MEMERIKSA, 5),
        shot("Padahal mengelilingi matahari cuma dua ratus dua puluh lima hari.", "MENGELILINGI MATAHARI", S::LUAR_ANGKASA, P::MATAHARI, A::MENGORBIT, E::API, R::TIDAK_ADA, C::TURUN_DARI_ATAS, &[P::PLANET, P::BUMI]),
        crowd(shot("Jadi di sana kamu ulang tahun sebelum harimu selesai!", "ULANG TAHUN", S::PANGGUNG, P::KADO, A::MELOMPAT, E::CONFETTI, R::DI_SAMPING, C::MENJAUH, &[P::BALON, P::BINTANG, P::KEMBANG_API]), Play::BERSORAK, 8),
    ] };
    let (t, all) = ((Hour::SIANG, Hour::PAGI, Hour::SENJA), std::mem::take(&mut b.shots)); let mut all = all.into_iter(); let mut next = || all.next().expect("empat adegan");
    b.shots = vec![
        film(next(), Place::DESA, t.0, Act::MENDARAT, Face::KAGET, Lens::LUAS, &["Raka"]), film(next(), Place::ANGKASA, t.0, Act::MENUNJUK, Face::SERIUS, Lens::IKUTI, &["Guru Arga", "Raka"]),
        film(next(), Place::TEBING, t.2, Act::LARI, Face::SERIUS, Lens::IKUTI, &["Raka", "Sela"]), film(next(), Place::KUIL, t.1, Act::BERSORAK, Face::SENANG, Lens::ATAS, &["Raka", "Sela", "Bima"]),
    ];
    b
}
