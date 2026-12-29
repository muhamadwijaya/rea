//! Tim gudang 3D: mendaftar pustaka model gratis, mencari yang baru di GitHub, dan menjawab pembuat model sebelum ada yang dibuat dari nol.
//! Juga saran skill tiap jabatan yang diperbarui sendiri dari GitHub.
use super::*;
use std::sync::OnceLock;

/// Pustaka yang langsung didaftar sejak aplikasi dipasang: domain publik (CC0), kecuali Asia 3D yang CC-BY sehingga pembuatnya disebut di caption.
/// Shooter Asset Library dan repositori KayKit sengaja tidak didaftar: hampir semua isinya sudah ada di pustaka pertama.
pub const LIBRARIES: [(&str, &str); 6] = [
    ("https://github.com/Papyszoo/CC0-Public-Domain-Models", "Model Kenney, Quaternius, KayKit, dan Poly Haven"),
    ("https://github.com/mintdotgg/free-3d-models", "Model realistis bertekstur untuk benda sehari-hari"),
    ("https://github.com/ToxSam/open-source-3D-assets", "Model bergaya permainan"),
    ("https://github.com/PandhuWibowo/asia-3d-assets", "Benda dan bangunan Indonesia: warung, gerobak bakso, angkot, gamelan, Monas, Borobudur"),
    ("https://github.com/Vuena/free-game-assets-mega-starter-cc0", "Hewan, kendaraan, dan benda bergaya kartun"),
    ("https://github.com/Vuena/free-low-poly-characters-cc0", "Tokoh kartun kotak yang bisa bergerak"),
];
/// Kelompok benda yang dicari bergiliran di GitHub, dua tiap hari.
const HUNTS: [&str; 50] = ["realistic human", "cartoon character", "anime", "animal", "dinosaur", "robot", "monster", "car", "motorcycle", "truck", "aircraft", "ship", "train", "city", "house", "building", "industrial", "road", "bridge", "interior", "furniture", "forest", "tree", "plant", "mountain terrain", "ocean", "planet", "space", "food", "drink", "electronics", "computer", "mechanical", "medical", "anatomy", "clothing", "hair", "vfx", "sci-fi", "fantasy", "low poly", "modular", "CAD", "cc0", "glb", "gltf", "weapon", "sports", "music instrument", "toy"];
const WEEK: i64 = 7 * DAY;
/// Repositori yang isinya lebih sedikit dari ini tidak sepadan dengan tempatnya di daftar.
const WORTH: i64 = 15;
/// Saran skill hanya dari repositori yang bintangnya setinggi ini.
const STARS: i64 = 500;

fn same_repo(a: &str, b: &str) -> bool { matches!((crate::library::place(a), crate::library::place(b)), (Ok(a), Ok(b)) if a.0.eq_ignore_ascii_case(&b.0) && a.1.eq_ignore_ascii_case(&b.1)) }
fn bundled() -> &'static BTreeMap<String, Vec<Tip>> { static ALL: OnceLock<BTreeMap<String, Vec<Tip>>> = OnceLock::new(); ALL.get_or_init(|| serde_json::from_str(include_str!("../../data/tips.json")).expect("daftar saran skill utuh")) }
/// Kata pencarian GitHub untuk skill satu jabatan, dan yang dipelajari lebih dulu dari hasilnya.
fn subject(r: Role) -> (&'static str, &'static str) {
    match r {
        Role::DIRECTOR_GENERAL => ("business strategy skills claude", "growth strategy"), Role::CHANNEL_HEAD => ("content strategy skills claude", "content strategy"),
        Role::TREND | Role::SPECIALIST => ("social media research skills claude", "trends"), Role::TIMING => ("social media skills claude", "posting schedule"),
        Role::WRITER => ("copywriting skills claude", "hooks script"), Role::DIRECTOR => ("video skill claude motion", "shots motion"), Role::QC => ("video editing skill claude", "quality review"),
        Role::RENDER => ("threejs skills claude", "lighting performance"), Role::PUBLISHER => ("seo skills claude", "titles keywords"), Role::ANALYST => ("marketing analytics skills claude", "analytics"),
        Role::MODELER => ("blender skills claude", "modeling"), Role::CLIPPER => ("video editing skill claude", "cuts captions"), Role::AFFILIATE | Role::REBUILDER => ("affiliate marketing skills claude", "conversion"), Role::SCOUT => ("3d skills claude", "gltf assets"),
    }
}

impl Company {
    fn tried(&self, what: &str, rest: i64) -> bool { self.s().tried.get(what).is_some_and(|t| self.now() - t < rest) }
    fn mark(&self, what: &str) { let at = self.now(); self.store.update(|s| { s.tried.insert(what.into(), at); if s.tried.len() > 2000 { s.tried.retain(|_, t| at - *t < 60 * DAY) } }) }
    pub(super) fn remember(&self, key: &str, f: &Find) {
        let at = self.now();
        self.store.update(|s| {
            let used = s.picked.get(key).map_or(0, |k| k.used) + 1; s.picked.insert(key.into(), Picked { id: f.id.clone(), title: f.title.clone(), glb: f.glb.clone(), credit: f.credit.clone(), used, at });
            if s.picked.len() > 1000 { if let Some(old) = s.picked.iter().min_by_key(|x| x.1.at).map(|x| x.0.clone()) { s.picked.remove(&old); } }
        })
    }

    /// Satu langkah kecil tiap putaran, supaya produksinya tidak menunggu: mendaftar pustaka bawaan, mendaftar ulang yang lama, atau mencari yang baru.
    pub(super) fn stock_up(&self) {
        let s = self.s(); if !s.company.scouting { return }
        let (hunter, keeper) = { let of = |id: &str| s.staff.iter().find(|e| e.id == id).cloned().unwrap_or_else(|| self.head(Role::SCOUT)); (of("scout-hunter"), of("scout-keeper")) };
        for (url, note) in LIBRARIES {
            if s.gone.iter().any(|g| same_repo(g, url)) || s.assets.iter().any(|a| same_repo(&a.url, url)) || self.tried(url, 6 * HOUR) { continue }
            return self.guarded(None, || self.enlist_library(&keeper, url, note, 1).map(|_| ()))
        }
        if let Some(old) = s.assets.iter().find(|a| a.auto && a.stage == AssetStage::DONE && self.now() - a.checked > WEEK && !self.tried(&format!("ulang {}", a.url), DAY)) {
            return self.guarded(None, || self.store.busy(&keeper, format!("Memperbarui daftar {}", old.title), || {
                self.mark(&format!("ulang {}", old.url)); let new = Asset { checked: self.now(), ..self.crew.renew(old)? };
                // Lisensi yang berubah menjadi terbatas mencabut seluruh pustakanya; video yang sudah jadi tidak berubah.
                if !new.license.is_empty() && !open_license(&new.license) {
                    self.crew.discard(&old.id); let mine = format!("aset:{}:", old.id);
                    self.store.update(|s| { s.assets.retain(|a| a.id != old.id); s.gone.push(old.url.clone()); s.picked.retain(|_, k| !k.id.starts_with(&mine)) });
                    self.store.log(format!("{} dicabut dari gudang: lisensinya sekarang {}", old.title, new.license), Some(&keeper), None, true); return Ok(())
                }
                if new.models > old.models { self.store.log(format!("{} bertambah {} model", old.title, new.models - old.models), Some(&keeper), None, false) }
                self.store.update(|s| if let Some(a) = s.assets.iter_mut().find(|a| a.id == old.id) { *a = new }); Ok(())
            }))
        }
        let words = &format!("{} 3d models", HUNTS[(self.now() / (DAY / 2)).rem_euclid(HUNTS.len() as i64) as usize]);
        if !self.tried(&format!("berburu {words}"), 2 * DAY) { self.guarded(None, || self.store.busy(&hunter, format!("Mencari repositori model 3D: {words}"), || { self.mark(&format!("berburu {words}")); self.hunt(&hunter, words, 2, WORTH).map(|_| ()) })) }
    }

    /// Mendaftar satu pustaka. Yang isinya kurang dari [least] model tidak disimpan.
    fn enlist_library(&self, e: &Employee, url: &str, note: &str, least: i64) -> Res<bool> {
        self.mark(url);
        self.store.busy(e, format!("Mendaftar isi {}", url.trim_start_matches("https://github.com/")), || {
            let a = self.crew.library(url, note)?; let at = self.now();
            if a.models < least { self.crew.discard(&a.id); return Ok(false) }
            let (title, n) = (a.title.clone(), a.models);
            self.store.update(|s| s.assets.push(Asset { auto: true, checked: at, at, ..a }));
            self.store.log(format!("Gudang bertambah: {title}, {n} model 3D gratis"), Some(e), None, false); Ok(true)
        })
    }
    /// Repositori baru berlisensi bebas. Tanpa lisensi yang jelas tidak pernah diambil.
    fn hunt(&self, e: &Employee, words: &str, most: usize, least: i64) -> Res<bool> {
        let s = self.s(); let mut got = 0;
        for r in self.crew.hunt(words)? {
            if got >= most { break }
            if !open_license(&r.license) || self.tried(&r.url, 30 * DAY) || s.gone.iter().any(|g| same_repo(g, &r.url)) || s.assets.iter().any(|a| same_repo(&a.url, &r.url)) { continue }
            // Satu repositori yang gagal dibaca tidak menghentikan yang lain, kecuali jatah GitHub-nya habis.
            match self.enlist_library(e, &r.url, &take(&r.about, 120), least) { Ok(true) => got += 1, Ok(false) => {} Err(x) if x.kind == Kind::Later => return Err(x), Err(_) => {} }
        }
        Ok(got > 0)
    }
    /// Benda yang belum dimiliki gudang dicari khusus di GitHub, paling banyak dua tiap video. True bila gudangnya bertambah.
    pub(super) fn seek_models(&self, lack: &[Want]) -> bool {
        let s = self.s(); if !s.company.scouting { return false }
        let e = s.staff.iter().find(|e| e.id == "scout-hunter").cloned().unwrap_or_else(|| self.head(Role::SCOUT)); let mut more = false;
        let mut names: Vec<String> = lack.iter().map(|w| w.find.trim().to_lowercase()).filter(|n| !n.is_empty()).collect(); names.dedup();
        for n in names.into_iter().filter(|n| !self.tried(&format!("benda {n}"), 14 * DAY)).take(2) {
            self.mark(&format!("benda {n}"));
            more |= self.store.busy(&e, format!("Mencari \"{n}\" di GitHub"), || self.hunt(&e, &format!("{n} 3d model glb"), 1, 1)).unwrap_or(false);
        }
        more
    }
    /// Asal satu benda untuk catatan video: nama modelnya, pustakanya, dan lisensinya.
    pub(super) fn origin(&self, find: &str) -> Option<String> {
        let s = self.s(); let k = s.picked.get(&find.trim().to_lowercase())?;
        let from = match k.id.strip_prefix("aset:").and_then(|x| x.split(':').next()) {
            Some(id) => { let a = s.assets.iter().find(|a| a.id == id)?; if a.license.is_empty() { a.title.clone() } else { format!("{}, {}", a.title, a.license) } }
            None if !k.credit.is_empty() => k.credit.clone(), None => crate::net::host(&k.glb).to_string(),
        };
        Some(format!("{} ({from})", k.title))
    }
    /// Percakapan pembuat model dengan kepala gudang, dengan hasil yang sebenarnya.
    pub(super) fn consult(&self, maker: &Employee, keeper: &Employee, shots: &[Shot], made: &BTreeMap<i64, String>) {
        let all = wanted(shots); if all.is_empty() { return }
        let (have, lack): (Vec<&Want>, Vec<&Want>) = all.iter().partition(|w| made.contains_key(&w.slot)); let names = |v: &[&Want]| { let mut n: Vec<&str> = v.iter().map(|w| if w.find.is_empty() { w.hero } else { w.find }).collect(); n.sort(); n.dedup(); take(&n.join(", "), 120) };
        let reply = if lack.is_empty() { format!("Ada semua: {}. Tidak perlu buat baru.", names(&have)) } else if have.is_empty() { format!("Belum ada yang cocok untuk {}. Silakan buat sendiri.", names(&lack)) } else { format!("Ada {}. Yang belum ada {}, itu saja yang dibuat.", names(&have), names(&lack)) };
        self.say(maker, keeper, format!("Sebelum saya buat, gudang punya {}?", names(&all.iter().collect::<Vec<_>>())), &reply, false)
    }

    // ------------------------------------------------------------ Saran skill

    /// Saran bawaan langsung terlihat, sebelum kantornya pernah menyala.
    pub(super) fn seed_tips(&self) { for (r, v) in bundled() { if !self.s().tips.contains_key(r) { self.store.update(|s| { s.tips.insert(r.clone(), v.clone()); }) } } }
    /// Memperbarui saran satu jabatan, lalu memasang satu skill untuk jabatan yang belum punya.
    pub(super) fn suggest(&self) {
        let s = self.s();
        if let Some(r) = Role::ALL.iter().copied().filter(|r| s.tips_at.get(r.name()).is_none_or(|t| self.now() - t >= DAY)).min_by_key(|r| s.tips_at.get(r.name()).copied().unwrap_or(0)) { self.guarded(None, || self.refresh_tips(r)) }
        if s.company.self_taught && self.thinks() { self.equip_team() }
    }
    fn refresh_tips(&self, r: Role) -> Res<()> {
        let at = self.now(); self.store.update(|s| { s.tips_at.insert(r.name().into(), at); });
        let base = bundled().get(r.name()).cloned().unwrap_or_default(); let (words, want) = subject(r);
        // Bintang bawaan dibaca ulang dalam satu permintaan, lalu yang baru dicari.
        let ours = if base.is_empty() { vec![] } else { self.crew.hunt(&joined(&base, " ", |t| format!("repo:{}", t.id)))? };
        let new = self.crew.hunt(&format!("{words} stars:>={STARS}"))?;
        let mut all: Vec<Tip> = base.into_iter().map(|t| match ours.iter().find(|x| x.id.eq_ignore_ascii_case(&t.id)) { Some(x) => Tip { stars: x.stars, ..t }, None => t }).collect();
        for x in new { if x.stars >= STARS && open_license(&x.license) && x.about.to_lowercase().contains("skill") && !all.iter().any(|t| t.id.eq_ignore_ascii_case(&x.id)) { all.push(Tip { id: x.id, want: want.into(), about: x.about, license: x.license, stars: x.stars, sure: false }) } }
        all.sort_by_key(|t| (!t.sure, -t.stars)); all.truncate(8); self.store.update(|s| { s.tips.insert(r.name().into(), all); }); Ok(())
    }
    /// Jabatan yang belum punya skill mendapat saran teratasnya; tim gudang terus menambah, kira-kira satu tiap hari. Berjarak dua jam supaya jatah AI tetap untuk videonya.
    fn equip_team(&self) {
        let s = self.s(); if self.tried("pasang skill", 2 * HOUR) { return }
        let hungry = |e: &Employee| if e.role == Role::SCOUT { !self.tried(&format!("skill {}", e.title), 3 * DAY) } else { !s.staff.iter().any(|x| x.title == e.title && !x.skills.is_empty()) };
        for e in s.staff.iter().filter(|e| e.role != Role::SPECIALIST && e.platform.is_none_or(|p| s.on(p)) && hungry(e)) {
            let Some(t) = s.tips.get(e.role.name()).into_iter().flatten().find(|t| !e.skills.iter().any(|i| *i == t.id || i.starts_with(&format!("{}/", t.id))) && !self.tried(&format!("skill {} {}", e.title, t.id), 30 * DAY)) else { continue };
            self.mark("pasang skill"); self.mark(&format!("skill {}", e.title)); self.mark(&format!("skill {} {}", e.title, t.id));
            return self.guarded(None, || {
                let new = Skill { auto: true, want: t.want.clone(), ..self.crew.open_skill(&format!("https://github.com/{}", t.id))? }; if !open_license(&new.license) { return Ok(()) }
                let who: Vec<Employee> = s.staff.iter().filter(|x| x.title == e.title).cloned().collect();
                self.store.log(format!("{} dipasang untuk {}: {} bintang", new.id, e.title, t.stars), Some(e), None, false); self.adopt(new, &who); Ok(())
            })
        }
    }
}
