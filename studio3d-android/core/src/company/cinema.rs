//! Film ninja 2D: penyutradaraan bergaya film laga, dan gambar bendanya. Pengganti storyboard dan model 3D untuk channel yang memakainya.
use super::*;
use crate::anime::body::HEROES;

shape! {
    /// main dan others: nama benda dari daftar penulis. motion: gerak benda utamanya.
    Frame { place: Place, hour: Hour, act: Act, face: Face, lens: Lens, cast: Vec<String>, headline: String, #[serde(default)] main: String, #[serde(default)] others: Vec<String>, #[serde(default)] motion: Action, #[serde(default)] effect: Effect }
    Frames { music: MusicMood, shots: Vec<Frame> }
    /// svg: gambar vektor utuh satu benda.
    Sketch { number: i64, svg: String }
    Sketches { items: Vec<Sketch> }
    /// look: nama gaya dari daftar.
    Taste { look: String }
}

/// Tempat terbuka yang boleh saling menggantikan tanpa mengubah isi cerita.
const WIDE: [Place; 9] = [Place::DESA, Place::HUTAN, Place::ATAP, Place::LEMBAH, Place::KUIL, Place::PADANG, Place::TEBING, Place::BAMBU, Place::PASAR];
/// Benda yang digambar AI dalam satu pertanyaan.
const FEW: usize = 3;

/// Menjaga filmnya terus bergerak, apa pun jawaban AI-nya: tidak ada lakon, lensa, atau tempat yang berulang-ulang.
pub fn vary(shots: &mut [Take], kids: bool) {
    const ACTS: [Act; 9] = [Act::LARI, Act::MENUNJUK, Act::JURUS, Act::MELOMPAT, Act::BERBICARA, Act::MENDARAT, Act::BERPIKIR, Act::MEMBAWA, Act::TERKEJUT]; const LENSES: [Lens; 4] = [Lens::LUAS, Lens::IKUTI, Lens::RENDAH, Lens::ATAS];
    let mut acts: HashMap<Act, usize> = HashMap::new(); let mut places: HashMap<Place, usize> = HashMap::new(); let (mut a, mut l) = (0, 0);
    for i in 0..shots.len() {
        let before = i.checked_sub(1).map(|k| shots[k].clone()); let s = &mut shots[i];
        if kids && s.act == Act::BERTARUNG { s.act = Act::BERLATIH }
        if i == 0 && matches!(s.act, Act::BERDIRI | Act::BERBICARA | Act::BERPIKIR | Act::DUDUK) { s.act = Act::MENDARAT }
        if before.as_ref().is_some_and(|b| b.act == s.act) || acts.get(&s.act).copied().unwrap_or(0) >= 2 { for _ in 0..ACTS.len() { let n = ACTS[a % ACTS.len()]; a += 1; if before.as_ref().is_none_or(|b| b.act != n) && acts.get(&n).copied().unwrap_or(0) < 2 { s.act = n; break } } }
        // Dua adegan berturut-turut di satu tempat masih satu kejadian; lebih dari itu terasa tidak ke mana-mana.
        if WIDE.contains(&s.place) && places.get(&s.place).copied().unwrap_or(0) >= 2 { if let Some(n) = WIDE.iter().find(|p| !places.contains_key(p)) { s.place = *n } }
        if before.as_ref().is_some_and(|b| b.lens == s.lens) { while before.as_ref().is_some_and(|b| b.lens == LENSES[l % 4]) { l += 1 } s.lens = LENSES[l % 4]; l += 1 }
        *acts.entry(s.act).or_default() += 1; *places.entry(s.place).or_default() += 1;
    }
}

/// Nama pilihannya; keterangannya hanya ditulis bila menambah arti.
fn menu<T: Copy>(all: &[T], name: fn(T) -> &'static str, label: fn(T) -> &'static str) -> String { joined(all.iter(), ", ", |x| { let (n, l) = (name(*x), label(*x)); if l.split(' ').count() < 3 || l.starts_with(&n.to_lowercase()[..n.len().min(6)]) { n.to_string() } else { format!("{n} ({l})") } }) }

impl Company {
    /// Yang ditambahkan ke tugas penulis supaya naskahnya bisa difilmkan.
    pub(super) fn film_writing() -> String { format!(
        "Videonya film animasi ninja 2D dengan tokoh tetap: {}. Tulis seperti petualangan singkat: baris 1 membuka masalah atau tantangan yang mengejutkan, lalu tokohnya mencari jawabannya dari tempat ke tempat, menemui rintangan, dan baris terakhir jawabannya terungkap. \
         Tiap baris berisi satu kejadian yang bisa dilihat di tempat yang jelas, dan bendanya disebut dengan namanya saat ia tampak. Nama tokoh boleh disebut 1-3 kali; fakta topiknya tetap yang utama dan tidak boleh diubah demi cerita. Jangan menyebut anime, karakter, jurus, atau istilah milik orang lain.\n",
        joined(HEROES.iter(), ", ", |h| format!("{} ({})", h.name, h.about))) }

    pub(super) fn direct_film(&self, job: &Job, e: &Employee, orders: &str) -> Res<()> {
        let x = script(job)?; let lines = &x.lines; let s = self.s(); let ch = s.channel(job.platform); let kids = ch.viewer() == Viewer::ANAK; let selling = job.product_id.is_some();
        let list = if selling { "Foto produknya tampil otomatis, jadi main dan others kosong. ".to_string() } else { format!("Benda yang disepakati penulis:\n{}\nmain: name benda utama baris itu, others: 0-2 benda lain yang juga diucapkan di baris itu, disalin persis dari daftar; kosong bila barisnya memang tidak membahas benda. ", joined(&x.objects, "\n", |o| format!("- {}: {}", o.name, take(&o.look, 120)))) };
        let ask = format!(
            "{}\nJudul: {}\nKamu menyutradarai film ninja 2D berlayar tegak. Arahkan tepat {} shot, satu untuk tiap baris dan urutannya sama.\n\
             Aturan utama: penonton MELIHAT yang sedang diucapkan; tempat, lakon, dan bendanya memperagakan kalimat itu. {list}\n\
             Alurnya seperti film laga: buka dengan tempat yang luas, ada perjalanan, rintangan, puncak, lalu penutup yang lega. Pindah tempat minimal {} kali; lakon yang sama paling banyak dua kali dan tidak berturut-turut; lensa berganti tiap shot.\n\
             place: {}. Tempat yang disebut di kalimat didahulukan; isi tubuh, laut, bawah tanah, dan antariksa memakai tempatnya sendiri.\nhour: PAGI, SIANG, SENJA, MALAM menurut suasana.\n\
             act: {}. JURUS memunculkan benda utamanya, MEMBAWA mengangkatnya, LARI dan MELOMPAT mengejarnya.{}\n\
             face: TENANG, SENANG, MARAH, KAGET, SEDIH, SERIUS.\nlens: {}.\n\
             cast: 1-4 nama: {}. Tokoh utamanya sama sepanjang film, lawan bicaranya berganti; BERTARUNG, BERBICARA, dan DUDUK butuh dua.\n\
             motion: gerak benda utama menurut kalimatnya: MEMBESAR, MENGECIL, JATUH, MELAYANG, BERGETAR, BERDENYUT, MELUNCUR, MELOMPAT, atau MUNCUL. effect hanya bila cuaca atau kejadiannya disebut, selain itu TIDAK_ADA.\n\
             headline: 1-3 kata kunci dari baris itu.\n{}",
            self.about_channel(job.platform) + orders, x.title, lines.len(), (lines.len() / 2).clamp(2, 5), menu(Place::ALL, Place::name, Place::label), menu(Act::ALL, Act::name, Act::label), if kids { " BERTARUNG jangan dipakai." } else { "" }, menu(Lens::ALL, Lens::name, Lens::label), joined(HEROES.iter(), ", ", |h| h.name.into()),
            joined(lines.iter().enumerate(), "\n", |(i, l)| format!("{}. {l}{}", i + 1, x.shows.get(i).filter(|t| !t.is_empty()).map(|t| format!(" [tampilkan: {t}]")).unwrap_or_default())),
        );
        let made = self.think(e, "Storyboard", &ask, |b: &Frames| ensure(b.shots.len() == lines.len(), "Jumlah shot tidak sama"))?;
        let mut takes: Vec<Take> = made.shots.iter().map(|f| Take { place: f.place, hour: f.hour, act: f.act, face: f.face, lens: f.lens }).collect(); vary(&mut takes, kids);
        let shots = made.shots.into_iter().zip(takes).enumerate().map(|(i, (f, t))| {
            // Aturan pemilihan bendanya sama dengan adegan 3D; hanya arahannya yang berbeda.
            let cast = f.cast.iter().filter_map(|c| HEROES.iter().find(|h| h.name.eq_ignore_ascii_case(c.trim()))).map(|h| h.name.to_string()).collect();
            let scene = Scene { headline: f.headline, setting: Setting3D::STUDIO, r#move: Move::DIAM, mood: Mood::NETRAL, camera: CameraMove::ORBIT, props: vec![], action: f.motion, effect: f.effect, robot: Presenter::TIDAK_ADA, subject: Prop::KHUSUS, main: f.main, others: f.others, play: Play::TIDAK_ADA, cast };
            let mut s = cast_scene(scene, i, x, selling); s.narration = lines[i].clone(); s.headline = headline(&s.headline, &s.narration); s.extras.truncate(2); s.take = Some(t); s
        }).collect::<Vec<_>>();
        let n = shots.len(); self.save(&job.id, |j| { j.storyboard = Some(Storyboard { music: made.music, shots }); j.stage = Stage::QC });
        self.say(e, &self.doer(job, Step::MUTU), format!("Storyboard {} siap, {n} adegan. Tolong diperiksa.", name(job)), "", false); Ok(())
    }

    /// Gambar 2D semua benda di naskah: yang pernah dipakai, pustaka gratis yang namanya sama, lalu digambar AI menurut keterangan penulisnya.
    /// [refused]: nama benda yang gambarnya sudah terbukti tidak cocok. Hasilnya nomor benda, berkas, dan pembuatnya.
    pub(super) fn sketch(&self, job: &Job, e: &Employee, orders: &str, all: &[Want], refused: &[String]) -> Res<Vec<(i64, String, String)>> {
        let key = |w: &Want| or(w.find.trim().to_lowercase(), &take(w.hero, 60)); let mut wants: Vec<&Want> = vec![]; for w in all { if !wants.iter().any(|x| key(x) == key(w)) { wants.push(w) } } wants.truncate(MOST);
        let mut out = vec![]; let mut left = vec![]; let saver = self.saver();
        let mut use_it = |w: &Want, svg: &str, credit: &str| -> Res<()> { for x in all.iter().filter(|x| key(x) == key(w)) { out.push((x.slot, self.crew.keep_drawing(job, x.slot, svg)?, credit.to_string())) } Ok(()) };
        for w in wants { let wrong = refused.contains(&key(w)); let near = || if saver && !w.find.trim().is_empty() { self.crew.drawing(&key(w), false) } else { None }; match (!wrong).then(|| self.crew.drawing(&key(w), true).or_else(near)).flatten() { Some((svg, credit)) => use_it(w, &svg, &credit)?, None => left.push(w) } }
        for (n, few) in left.chunks(FEW).enumerate() {
            let ask = format!(
                "{orders}Gambar benda berikut untuk film animasi 2D, masing-masing sebagai satu SVG utuh. number sama dengan nomor bendanya.\n{}\n\
                 viewBox='0 0 200 200', bendanya memenuhi 180 satuan, tanpa latar, bayangan, orang, tulisan, atau merek. 10-40 elemen path, circle, ellipse, rect, atau polygon saja; atribut memakai kutip tunggal; tanpa style, script, gambar luar, filter, atau animasi. \
                 Siluetnya harus langsung dikenali anak kecil. Warna cerah, tiap bagian tiga nada: gelap, dasar, dan terang seperti cel shading anime, cahaya dari kanan atas; garis detail #1B1826 setebal 2-4. Bila keterangannya penampang atau cara kerja, perlihatkan bagian dalamnya dengan jelas.",
                joined(few.iter().enumerate(), "\n", |(i, w)| format!("{}. {} (diucapkan: \"{}\")", i + 1, w.hero, take(w.narration, 120))));
            let made: Res<Sketches> = if n * FEW >= if saver { 3 } else { 9 } { Ok(Sketches { items: vec![] }) } else { self.think(e, "Gambar benda 2D", &ask, |b: &Sketches| ensure(b.items.iter().any(|i| crate::anime::item::sound(&i.svg)), "Tidak ada gambar yang bisa dibaca")) };
            let made = match made { Ok(m) => m.items, Err(x) if e.brain_only && x.kind == Kind::Paused => return Err(x), Err(x) => { self.store.log(format!("Sebagian benda tidak sempat digambar, dicarikan yang mirip: {x}"), Some(e), None, true); vec![] } };
            for (i, w) in few.iter().enumerate() {
                match made.iter().find(|m| m.number == i as i64 + 1 && crate::anime::item::sound(&m.svg)) { Some(m) => { self.crew.remember_drawing(&key(w), &m.svg); use_it(w, &m.svg, "")? } None => if let Some((svg, credit)) = self.crew.drawing(&key(w), false) { use_it(w, &svg, &credit)? } }
            }
        }
        Ok(out)
    }

    /// Meminta Claude menggambar seluruh filmnya. false: tim melanjutkan dengan gambar biasa.
    pub(super) fn compose(&self, job: &Job, e: &Employee, orders: &str) -> Res<bool> {
        let s = self.s(); let ch = s.channel(job.platform); let x = script(job)?;
        let other = |why: &str| { self.store.log(format!("{} memakai film ninja bawaan: {why}", name(job)), Some(e), None, true); self.save(&job.id, |j| j.reel = "-".into()); Ok(false) };
        if !self.crew.paints(e) { return other("Claude di Bengkel belum masuk") }
        self.store.busy(e, format!("Claude menggambar film \"{}\"", title(job)), || {
            let all = self.crew.styles(false).all; let mine: Vec<&String> = ch.settings.looks.iter().filter(|l| all.iter().any(|x| x.slug == **l)).collect();
            let look = if !job.look.is_empty() && (mine.is_empty() || mine.contains(&&job.look)) { job.look.clone() } else {
                // Gaya yang baru dipakai channel ini tidak ditawarkan lagi, supaya videonya tidak seragam.
                let mut from: Vec<&crate::looks::Look> = all.iter().filter(|l| if mine.is_empty() { l.auto } else { mine.contains(&&l.slug) }).collect();
                let mut used: Vec<(i64, &String)> = s.jobs.iter().filter(|j| j.platform == job.platform && j.id != job.id && !j.look.is_empty()).map(|j| (j.created_at, &j.look)).collect(); used.sort(); used.reverse();
                let mut recent: Vec<&String> = vec![]; for (_, l) in used { if !recent.contains(&l) { recent.push(l) } } recent.truncate(from.len().saturating_sub(1).min(6)); from.retain(|l| !recent.contains(&&l.slug));
                if let [one] = from[..] { one.slug.clone() } else {
                    let ask = format!("{}\nPilih satu gaya gambar yang paling memperjelas isi video ini dan disukai penontonnya. Cerita dan tokoh cocok dengan kartun, cara kerja dengan gaya penampang atau papan tulis, sejarah dengan gaya cetak atau kertas. Isi look dengan kode di depan namanya.\nJudul: {}\nNaskah: {}\nGaya:\n{}", self.about_channel(job.platform), x.title, x.lines.join(" "), joined(from.iter(), "\n", |l| format!("{}: {}{}", l.slug, l.name, if l.uses.is_empty() { String::new() } else { format!(" ({})", l.uses) })));
                    self.think(e, "Gaya film", &ask, |t: &Taste| ensure(from.iter().any(|l| l.slug == t.look.trim()), "Kode gaya itu tidak ada di daftar"))?.look.trim().to_string()
                }
            };
            let label = all.iter().find(|l| l.slug == look).map_or_else(|| look.clone(), |l| l.name.clone()); let frame = ch.frame();
            self.save(&job.id, |j| { j.look = look.clone(); j.frame = frame });
            let done = match self.crew.compose(job, e, &self.about_channel(job.platform), orders, &look) {
                Ok(d) => d,
                // Menunggu jatah atau kantor yang dimatikan bukan kegagalan filmnya.
                Err(x) if matches!(x.kind, Kind::Later | Kind::Paused) => return Err(x),
                Err(x) => { self.store.log(format!("Film dari Claude batal: {x}"), Some(e), None, true); None }
            };
            let Some(dir) = done else {
                if !self.may(Some(job.platform)) { return Err(paused("Kantor sedang dimatikan")) }
                return other("jatah Claude habis atau filmnya tetap rusak")
            };
            self.save(&job.id, |j| { j.reel = dir.display().to_string(); j.models.clear(); j.credits.clear(); j.sources.clear(); j.seen = true; j.stage = Stage::RENDER });
            self.show(e, "Film buatan Claude", &format!("Gaya: {}\n{}", label, x.lines.join("\n")), ""); self.sign(e, "Claude", "");
            self.say(e, &self.doer(job, Step::RENDER), format!("Film {} selesai digambar, gayanya {}. Silakan dirender.", name(job), label), "", false); Ok(true)
        })
    }

    pub(super) fn draw_items(&self, job: &Job, e: &Employee, orders: &str) -> Res<()> {
        let shots = &board(job)?.shots; let all = wanted(shots);
        self.store.busy(e, "Menggambar benda 2D", || {
            let (mut models, mut credits, mut sources) = (BTreeMap::new(), BTreeMap::new(), BTreeMap::new());
            for (slot, file, credit) in self.sketch(job, e, orders, &all, &[])? { if let Some(w) = all.iter().find(|w| w.slot == slot) { sources.insert(slot, format!("{} ({})", or(w.find.into(), &take(w.hero, 40)), if credit.is_empty() { "gambar 2D" } else { &credit })); } models.insert(slot, file); if !credit.is_empty() { credits.insert(slot, credit); } }
            let n = models.len(); self.save(&job.id, |j| { j.models = models; j.credits = credits; j.sources = sources; j.seen = false; j.stage = Stage::RENDER });
            if !all.is_empty() { self.store.log(format!("{n} dari {} benda di naskah sudah punya gambar 2D", all.len()), Some(e), None, false) }
            self.say(e, &self.doer(job, Step::RENDER), format!("Gambar benda {} selesai. Silakan dirender.", name(job)), "", false); Ok(())
        })
    }

    /// Storyboard yang disusun untuk gaya gambar lain harus diarahkan ulang sebelum dirender.
    pub(super) fn restyle(&self, job: &Job) -> bool {
        // Pemilik beralih dari film gambar Claude selagi filmnya menunggu direkam.
        if job.page().is_some() && !self.s().channel(job.platform).drawn() && self.s().channel(job.platform).anime() { drop_reel(job); self.save(&job.id, |j| { j.reel = "-".into(); j.seen = false; j.stage = Stage::MODEL }); return true }
        let anime = self.s().channel(job.platform).anime(); let Some(b) = &job.storyboard else { return false }; if job.script.is_none() || b.shots.iter().all(|s| s.take.is_some() == anime) { return false }
        self.save(&job.id, |j| { j.storyboard = None; j.models.clear(); j.credits.clear(); j.sources.clear(); j.reel.clear(); j.seen = false; j.stage = Stage::STORYBOARD });
        self.store.log(format!("Adegan {} disusun ulang sebagai {}", name(job), if anime { "film ninja 2D" } else { "video 3D" }), None, Some(job.platform), false); true
    }
}
