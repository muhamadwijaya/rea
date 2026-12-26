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
use crate::shelf::Shelf;
use crate::social::*;
use crate::store::Store;
use crate::workshop::{Need, Workshop};
use serde::de::DeserializeOwned;
use serde::Deserialize;
use serde_json::{json, Value};
use std::collections::BTreeMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

#[derive(Deserialize)]
#[serde(default)]
pub struct Links { pub openrouter: String, pub gemini: String, pub youtube: String, pub google: String, pub tiktok: String, pub graph: String, pub trends: String, /** {} diganti kode bahasa. */ pub wiki: String, /** Dua gudang model 3D gratis. */ pub gate: String, pub assets: String, /** Keahlian dari GitHub: pencariannya dan isi berkasnya. */ pub github: String, pub raw: String, pub pack: String, pub skills: String, /** Material dan model bebas pakai. */ pub haven: String, pub cg: String, pub poll: i64 }
impl Default for Links {
    fn default() -> Links {
        Links {
            openrouter: "https://openrouter.ai/api/v1".into(), gemini: "https://generativelanguage.googleapis.com".into(), youtube: "https://www.googleapis.com".into(),
            google: "https://oauth2.googleapis.com".into(), tiktok: "https://open.tiktokapis.com".into(), graph: format!("https://graph.facebook.com/{META_VERSION}"),
            trends: "https://trends.google.com/trending/rss".into(), wiki: "https://{}.wikipedia.org".into(), gate: "https://assets.codepawl.com".into(), assets: "https://3dassets.dev".into(), github: "https://api.github.com".into(), raw: "https://raw.githubusercontent.com".into(), pack: "https://codeload.github.com".into(), skills: "https://skills.sh".into(), haven: "https://api.polyhaven.com".into(), cg: "https://ambientcg.com".into(), poll: 5000,
        }
    }
}
#[derive(Deserialize)]
pub struct Setup { pub files: PathBuf, #[serde(default)] pub natives: PathBuf, #[serde(default)] pub arm: bool, #[serde(default)] pub ca: Option<String>, #[serde(default)] pub links: Links }

pub struct App {
    pub store: Arc<Store>, pub company: Company, pub workshop: Arc<Workshop>, studio: Arc<Studio>, brain: Arc<FreeBrain>,
    youtube: Arc<YouTube>, tiktok: Arc<TikTok>, meta: Arc<Meta>, host: Arc<dyn Host>, stop_login: AtomicBool,
}

/// Mengambil satu isian argumen sesuai jenisnya.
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
        let youtube = Arc::new(YouTube::new(keys.clone(), &l.youtube, &l.google));
        let tiktok = Arc::new(TikTok::new(keys.clone(), &l.tiktok, l.poll));
        let meta = Arc::new(Meta::new(keys, &l.graph, l.poll));
        let h = host.clone();
        let dns = Box::new(move || h.on("dns", Value::Null).map(|v| v.items().iter().filter_map(|x| x.text()).collect()).unwrap_or_default());
        let workshop = Arc::new(Workshop::new(Sandbox::new(&setup.files, setup.natives.clone(), setup.arm, dns), store.clone(), changed(&host)));
        let gemini = Arc::new(Gemini::new(secret.clone(), &l.gemini));
        let w = workshop.clone();
        let mut brain = FreeBrain::new(secret, store.clone(), &l.openrouter, w, Some(gemini.clone()));
        brain.mates = vec![Arc::new(OpenCode::new(workshop.clone())), Arc::new(Antigravity(workshop.clone()))];
        let brain = Arc::new(brain);
        let shelf = Shelf { net: Net::new(1), gate: l.gate.clone(), assets: l.assets.clone(), dir: setup.files.join("gudang") };
        let depot = Depot { net: Net::new(2), api: l.github.clone(), raw: l.raw.clone(), pack: l.pack.clone(), haven: l.haven.clone(), cg: l.cg.clone(), dir: setup.files.join("aset") };
        depot.tidy();
        // Pembacaan yang terputus karena aplikasinya mati tidak akan selesai sendiri.
        if store.get().assets.iter().any(|x| x.stage == AssetStage::READ) { store.update(|s| for x in &mut s.assets { if x.stage == AssetStage::READ { x.stage = AssetStage::FAILED; x.error = "Aplikasi tertutup sebelum selesai dibaca".into() } }) }
        let studio = Arc::new(Studio { depot, host: host.clone(), store: store.clone(), gemini, workshop: workshop.clone(), youtube: youtube.clone(), files: setup.files, net: Net::new(2), trends_url: l.trends.clone(), wiki: l.wiki.clone(), shelf, library: Library { net: Net::new(1), api: l.github.clone(), raw: l.raw.clone(), pack: l.pack.clone(), index: l.skills.clone() } });
        let socials: Socials = [
            (Platform::YOUTUBE, youtube.clone() as Arc<dyn Social>), (Platform::TIKTOK, tiktok.clone()),
            (Platform::INSTAGRAM, Arc::new(Instagram(meta.clone()))), (Platform::FACEBOOK, Arc::new(Facebook(meta.clone()))),
        ].into();
        App { company: Company::new(store.clone(), brain.clone(), studio.clone(), socials), store, workshop, studio, brain, youtube, tiktok, meta, host, stop_login: AtomicBool::new(false) }
    }

    /// Setelah masuk, namanya dibaca supaya pemilik tahu akun mana yang terhubung.
    fn verify(&self, p: Platform) -> Res<Value> {
        let name = self.company.socials[&p].account()?.name;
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
                v["state"]["fyp"] = s.channels.iter().map(|c| (c.platform.name().to_string(), json!(schedule::blend(&c.hours, &s.jobs.iter().filter(|j| j.platform == c.platform).collect::<Vec<_>>())))).collect::<serde_json::Map<_, _>>().into();
                return Ok(v);
            }
            "caption" => return Ok(json!(self.store.get().job(&id()).and_then(Job::post).map(|x| full_caption(&x, 2200)))),
            "tick" => return Ok(json!(c.tick())),
            // Aplikasinya sempat mati mendadak; proses yang baru melaporkan sebabnya.
            "fell" => { let why: String = get(a, "why")?; self.store.log(format!("Aplikasi sempat tertutup: {}. Sudah dibuka lagi dan pekerjaan tim dilanjutkan.", take(&why, 200)), None, None, true) }
            "supervise" => return Ok(json!(c.supervise(get(a, "platform")?))),
            "halt" => { c.halt(); self.host.on("halt", Value::Null)?; }

            "company" => { let v: CompanySettings = serde_json::from_value(a.clone())?; self.store.update(|s| s.company = v) }
            "channel" => { let (p, v): (Platform, ChannelSettings) = (get(a, "platform")?, get(a, "settings")?); self.store.update(|s| s.channel_mut(p).settings = v) }
            "jobDesk" => { let text: String = get(a, "text")?; self.store.update(|s| if let Some(e) = s.staff.iter_mut().find(|e| e.id == id()) { e.job_desk = text }) }
            "recruit" => c.recruit(&id(), get(a, "platform")?)?,
            "answer" => c.answer(&id(), get(a, "yes")?, a["note"].as_str().unwrap_or(""))?,
            "addAsset" => self.add_asset(a["url"].as_str().unwrap_or(""), a["file"].as_str().unwrap_or(""), a["name"].as_str().unwrap_or(""), a["note"].as_str().unwrap_or(""))?,
            "retryAsset" => { let old = self.store.get().assets.iter().find(|x| x.id == id()).cloned().ok_or_else(|| fail("Aset itu sudah dihapus"))?; self.store.update(|s| s.assets.retain(|x| x.id != old.id)); self.add_asset(&old.url, "", "", &old.note)? }
            "removeAsset" => { self.store.update(|s| s.assets.retain(|x| x.id != id())); self.studio.depot.remove(&id()) }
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
            "mascot" => c.mascot(get(a, "platform")?, &get::<String>(a, "file")?, a["size"].as_f64().unwrap_or(1.0))?,
            "character" => c.character(&id(), &get::<String>(a, "file")?, a["size"].as_f64().unwrap_or(1.0))?,
            "recognize" => return Ok(json!(c.recognize(&get::<String>(a, "file")?, a["hint"].as_str().unwrap_or(""))?)),
            "brain" => c.set_brain(&id(), &get::<String>(a, "ai")?, get(a, "only")?, get(a, "all")?)?,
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
            "order" => c.order_now(get(a, "platform")?),
            "approve" => c.approve(&id()),
            "retry" => c.retry(&id()),
            "posted" => c.posted(&id()),
            "revoice" => c.revoice(&id()),
            "tryVoice" => return Ok(json!(self.studio.try_voice(get(a, "platform")?, &get::<String>(a, "voice")?, get(a, "engine")?)?.display().to_string())),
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
            "sample" => { let s = self.store.get(); let out = a["out"].text().unwrap_or_default(); self.studio.shoot(&sample(), Platform::YOUTUBE, &s.channel(Platform::YOUTUBE).settings, &BTreeMap::new(), None, out.as_ref())?; }
            // Hanya dipakai layar uji debug.
            "shoot" => { self.studio.shoot(&get(a, "board")?, Platform::YOUTUBE, &ChannelSettings::default(), &get(a, "models")?, a["photo"].text().as_deref(), a["out"].text().unwrap_or_default().as_ref())?; }

            "models" => return Ok(json!(self.brain.refresh()?.len())),
            "openrouterLogin" => {
                self.stop_login.store(false, Ordering::Relaxed);
                let key = self.brain.sign_in(&|url| { let _ = self.host.on("open", json!(url)); }, &stop)?;
                self.host.on("secrets", json!({"openrouter.key": key}))?;
                self.store.update(|s| { s.ai.blocked_until = 0; s.ai.note.clear() });
                return Ok(json!(self.brain.refresh()?.len()));
            }
            "wakeAi" => self.store.update(|s| for m in s.ai.crew.values_mut() { m.rest_until = 0; m.note.clear() }),
            "stopLogin" => self.stop_login.store(true, Ordering::Relaxed),
            "youtubeStart" => { self.stop_login.store(false, Ordering::Relaxed); return Ok(json!(self.youtube.start_login()?)) }
            "youtubeWait" => { self.youtube.await_login(&serde_json::from_value(a.clone())?, &stop)?; return self.verify(Platform::YOUTUBE) }
            "tiktokLogin" => {
                self.stop_login.store(false, Ordering::Relaxed);
                self.tiktok.login(c.drafts(Platform::TIKTOK), &|url| { let _ = self.host.on("open", json!(url)); }, &stop)?;
                return self.verify(Platform::TIKTOK);
            }
            "metaPages" => return Ok(json!(self.meta.pages(&get::<String>(a, "token")?)?)),
            "metaUse" => { self.meta.choose(&get(a, "page")?); return self.verify(get(a, "platform")?) }
            "disconnect" => {
                let p: Platform = get(a, "platform")?;
                let gone: &[&str] = match p { Platform::YOUTUBE => &["yt.refresh"], Platform::TIKTOK => &["tt.refresh"], _ => &["meta.page_id", "meta.page_token", "meta.page_name", "meta.ig_id", "meta.ig_name"] };
                self.host.on("secrets", json!(gone.iter().map(|k| (*k, Value::Null)).collect::<BTreeMap<_, _>>()))?;
                self.store.update(|s| for x in &mut s.channels { if x.platform == p || (gone.len() > 1 && matches!(x.platform, Platform::INSTAGRAM | Platform::FACEBOOK)) { x.account_name.clear() } });
            }

            "setUp" => self.workshop.set_up(get::<Need>(a, "need")?),
            "cancelSetUp" => self.workshop.cancel(),
            "pasteCode" => self.workshop.paste_code(&get::<String>(a, "code")?),
            "logOut" => self.workshop.log_out(),
            "googleOut" => self.workshop.google_out(),
            "removeWorkshop" => self.workshop.remove(),
            "refreshLogin" => return Ok(json!(self.workshop.refresh_login())),
            "tryWorkshop" => {
                *self.workshop.extra.lock().unwrap() = get::<BTreeMap<String, String>>(a, "env")?.into_iter().collect();
                self.workshop.refresh_login();
                return Ok(json!(self.workshop.build(&Job { id: "uji".into(), storyboard: Some(get(a, "board")?), ..Default::default() }, "", "")));
            }
            _ => return Err(fail(format!("Perintah {cmd} tidak dikenal"))),
        }
        done()
    }
}

/// Video contoh yang bisa dibuat tanpa akun apa pun.
pub fn sample() -> Storyboard {
    use {CameraMove as C, Mood as M, Move as G, Prop as P, Setting3D as S};
    use {Action as A, Effect as E, Presenter as R};
    let shot = |narration: &str, headline: &str, setting, subject, action, effect, robot, camera, props: &[P]| Shot {
        narration: narration.into(), headline: headline.into(), setting, r#move: if robot == R::UTAMA { G::MELAMBAI } else { G::MENGANGGUK }, mood: M::NETRAL, camera, props: props.to_vec(), hero: String::new(), find: String::new(), subject, action, effect, robot, extras: vec![],
    };
    Storyboard { music: MusicMood::CERIA, shots: vec![
        shot("Satu hari di planet Venus lebih lama dari satu tahunnya! Kok bisa?", "VENUS", S::LUAR_ANGKASA, P::PLANET, A::MEMBESAR, E::KILAU, R::DI_SAMPING, C::MENDEKAT, &[P::JAM, P::TANDA_TANYA]),
        shot("Venus berputar sangat lambat. Sekali putaran butuh dua ratus empat puluh tiga hari bumi.", "BERPUTAR LAMBAT", S::LUAR_ANGKASA, P::PLANET, A::BERPUTAR, E::DEBU, R::TIDAK_ADA, C::ORBIT, &[P::JAM_PASIR, P::BUMI]),
        shot("Padahal mengelilingi matahari cuma dua ratus dua puluh lima hari.", "MENGELILINGI MATAHARI", S::LUAR_ANGKASA, P::MATAHARI, A::MENGORBIT, E::API, R::TIDAK_ADA, C::TURUN_DARI_ATAS, &[P::PLANET, P::BUMI]),
        shot("Jadi di sana kamu ulang tahun sebelum harimu selesai!", "ULANG TAHUN", S::PANGGUNG, P::KADO, A::MELOMPAT, E::CONFETTI, R::DI_SAMPING, C::MENJAUH, &[P::BALON, P::BINTANG, P::KEMBANG_API]),
    ] }
}
