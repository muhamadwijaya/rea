//! Video panjang YouTube: cerita buatan sendiri, atau cerita sebuah film dengan adegan aslinya.
//! Dikerjakan bab demi bab dan tiap bagian langsung tersimpan, jadi aplikasi yang tertutup tidak mengulang dari awal.
use super::*;
use crate::movies;

/// Kata yang diucapkan pencerita dalam satu menit.
const PACE: i64 = 145;
/// Baris narasi dalam satu bab sekitar dua menit.
const LINES: usize = 12;

use crate::tone::Theme;

shape! {
    /// from dan to: nomor adegan film pertama dan terakhir babnya; nol untuk cerita buatan sendiri.
    Part { title: String, plot: String, music: MusicMood, #[serde(default)] from: i64, #[serde(default)] to: i64 }
    /// sources: alamat yang benar-benar dipakai, disalin dari catatan riset.
    Outline { title: String, caption: String, hashtags: Vec<String>, #[serde(default)] people: Vec<Cast>, #[serde(default)] sources: Vec<String>, #[serde(default)] theme: String, chapters: Vec<Part> }
    /// sex dan age menentukan suaranya, jadi selalu diisi.
    Cast { name: String, look: String, #[serde(default)] sex: Sex, #[serde(default)] age: Age }
    /// speaker: nama tokoh yang mengucapkan baris ini, atau sebutan penceritanya.
    Spoken { speaker: String, text: String, shows: String }
    /// people: tokoh yang baru muncul di bab ini dan ikut bicara.
    Telling { lines: Vec<Spoken>, #[serde(default)] people: Vec<Cast>, objects: Vec<Object> }
    /// scenes: nomor adegan yang diperlihatkan saat baris ini diucapkan. comic: diawali halaman komik.
    Cue { text: String, scenes: Vec<i64>, comic: bool }
    Cues { lines: Vec<Cue> }
    StoryIdea { title: String, premise: String, why: String }
    Chosen { number: i64, why: String }
    /// line: nomor baris mulai dari 1. what: GANTI, HAPUS, atau TAMBAH (sesudah baris itu).
    Change { chapter: i64, line: i64, what: String, speaker: String, text: String, shows: String }
    Changes { reply: String, changes: Vec<Change> }
}

/// Jam:menit:detik untuk daftar bab di keterangan video.
pub fn clock(seconds: f64) -> String { let s = seconds as i64; if s >= 3600 { format!("{}:{:02}:{:02}", s / 3600, s / 60 % 60, s % 60) } else { format!("{}:{:02}", s / 60, s % 60) } }
fn chapters_of(minutes: i64) -> usize { (minutes.clamp(5, 20) as usize).div_ceil(2) }
fn words(minutes: i64) -> usize { (minutes.clamp(5, 20) * PACE) as usize / chapters_of(minutes) }
/// Pekerjaan bayangan untuk satu bab; mesin gambar dan rendernya sama dengan video pendek.
pub fn part_id(job: &str, n: usize) -> String { format!("{job}-b{}", n + 1) }
/// Id pekerjaan pemilik satu bab.
pub fn whole_id(part: &str) -> &str { part.split("-b").next().unwrap_or(part) }

impl Company {
    /// Keadaan yang menahan video panjang: pengaturannya dimatikan, atau pemilik beralih ke jenis cerita yang lain. Yang sudah jadi tetap tayang.
    pub(super) fn idle_saga(&self, s: &AppState, j: &Job) -> bool {
        let Some(t) = &j.tale else { return false }; let plan = &s.channel(j.platform).settings.long;
        matches!(j.stage, Stage::IDEA | Stage::SCRIPT | Stage::MODEL | Stage::RENDER) && (!plan.enabled || plan.mode != t.mode)
    }
    /// Memesan satu video panjang dengan pengaturan yang sekarang. Judul dan film pilihan pemilik hanya untuk video ini.
    pub fn order_long(&self, p: Platform) -> Res<()> {
        ensure(self.s().on(p), "Kantor ini sedang mati. Nyalakan dulu, baru pesan videonya")?;
        self.long_job(p, self.now())?; self.store.log("Pemilik memesan satu video panjang", None, Some(p), false); Ok(())
    }
    fn long_job(&self, p: Platform, at: i64) -> Res<()> {
        ensure(p.media == Media::YOUTUBE, "Video panjang hanya untuk YouTube")?;
        let plan = self.s().channel(p).settings.long.clone(); ensure(plan.enabled, "Nyalakan dulu Video panjang di menu Atur")?;
        let film = plan.mode == TaleMode::FILM; let mut wish = plan.wish.trim().to_string(); let mut movie = None;
        if film {
            wish = plan.film_title.trim().to_string(); let uri = plan.film_uri.trim();
            if !uri.is_empty() && movies::id_of(uri).is_none() {
                ensure(plan.film_mine, "Centang dulu pernyataan bahwa kamu punya hak atau izin memakai film itu")?;
                movie = Some(Movie { title: or(wish.clone(), "Film pilihan pemilik"), uri: uri.into(), mine: true, ..Default::default() })
            } else if !uri.is_empty() { wish = uri.into() }
        }
        let narrators = plan.narrators.clone();
        let tale = Tale { mode: plan.mode, minutes: plan.minutes.clamp(5, 20), theme: plan.theme.trim().into(), truth: plan.truth && !film, comic: plan.comic && film, people: if film { vec![] } else { plan.people.iter().filter(|x| !x.name.trim().is_empty() || !x.look.trim().is_empty()).cloned().collect() }, narrators, manner: plan.manner, tempo: plan.tempo, movie, ..Default::default() };
        let job = Job { kind: JobKind::LONG, brief: wish, tale: Some(tale), solid: plan.solid && !film, frame: crate::model::Frame::LEBAR, ..self.job_at(p, at) };
        self.store.update(|s| { s.jobs.push(job); let l = &mut s.channel_mut(p).settings.long; if film { l.film_uri.clear(); l.film_title.clear(); l.film_mine = false } else { l.wish.clear() } });
        Ok(())
    }
    /// Menjaga jumlah video panjang per minggu, satu per satu.
    pub(super) fn plan_long(&self, p: Platform) {
        let s = self.s(); let plan = &s.channel(p).settings.long; if !plan.enabled || plan.per_week <= 0 || p.media != Media::YOUTUBE { return }
        let mine: Vec<&Job> = s.jobs.iter().filter(|j| j.platform == p && j.kind == JobKind::LONG && j.tale.is_some()).collect();
        if mine.iter().any(|j| (j.stage.open() || matches!(j.stage, Stage::APPROVAL | Stage::FAILED)) && !self.idle_saga(&s, j)) { return }
        if mine.iter().map(|j| j.created_at).max().is_some_and(|at| self.now() - at < 7 * DAY / plan.per_week.min(7)) { return }
        if let Err(e) = self.long_job(p, self.now()) { self.store.log(format!("Video panjang belum bisa dimulai: {e}"), None, Some(p), true) }
    }

    /// Satu bagian pekerjaan video panjang. Tahapnya baru pindah setelah semua babnya selesai.
    pub(super) fn saga(&self, job: &Job) -> Res<()> {
        let tale = job.tale.as_ref().ok_or_else(|| fail("Isi video panjang ini hilang. Hapus lalu pesan lagi"))?;
        match job.stage {
            Stage::IDEA => if tale.film() { self.choose_film(job, tale) } else { self.choose_story(job, tale) },
            Stage::SCRIPT => {
                if tale.film() && tale.movie.as_ref().is_none_or(|m| m.seconds <= 0.0) { return self.watch_film(job, tale) }
                if tale.chapters.is_empty() { return if tale.film() { self.outline_film(job, tale) } else { self.outline_story(job, tale) } }
                match tale.chapters.iter().position(|c| c.lines.is_empty()) { Some(n) if tale.film() => self.write_cues(job, tale, n), Some(n) => self.write_chapter(job, tale, n), None => { self.save(&job.id, |j| j.stage = Stage::MODEL); Ok(()) } }
            }
            Stage::MODEL => match tale.chapters.iter().position(|c| c.reel.is_empty()).filter(|_| !tale.film()) { Some(n) => self.draw_chapter(job, tale, n), None => {
                // Gaya cerita film hanya untuk teks dan halaman panelnya.
                if tale.film() && job.look.is_empty() { self.long_look(job, tale, &self.who(job.platform, Role::RENDER))?; } self.save(&job.id, |j| j.stage = Stage::RENDER); Ok(()) } },
            Stage::RENDER => match tale.chapters.iter().position(|c| c.video.is_empty() || !Path::new(&c.video).exists()) { Some(n) => self.film_chapter(job, tale, n), None => self.join_chapters(job, tale) },
            _ => Ok(()),
        }
    }
    fn tell(&self, id: &str, f: impl FnOnce(&mut Tale)) { self.save(id, |j| if let Some(t) = &mut j.tale { f(t) }) }

    fn long_context(&self, job: &Job) -> String {
        let s = self.s(); let c = s.channel(job.platform); let t = job.tale.clone().unwrap_or_default();
        let mut x = format!("Channel YouTube {}: {}. Penonton: {}. Bahasa: {}.\nYang dibuat: video panjang {} menit berlayar lebar, bukan Shorts. Aturan isi channel: {}\n", s.called(job.platform), c.niche(), c.audience(), s.company.language, t.minutes, c.manner());
        if let Some(m) = Theme::of(&t.theme) { x += &format!("Tema video ini {}: {}. {}\n", m.label(), m.manner(), if m.dark() { "Yang menakutkan lewat suasana, bukan darah." } else { "Jangan dibuat seram atau mencekam." }) }
        for note in [&s.company.board, &c.settings.board] { if !note.trim().is_empty() { x += &format!("Catatan pemilik, ikuti: {}\n", take(note, 500)) } }
        x
    }
    fn past_long(&self, job: &Job) -> String {
        let s = self.s(); let old: Vec<String> = s.jobs.iter().filter(|j| j.kind == JobKind::LONG && j.id != job.id).filter_map(|j| Some(title(j).to_string()).filter(|t| !t.is_empty()).or_else(|| j.idea.as_ref().map(|i| i.title.clone()))).collect();
        if old.is_empty() { String::new() } else { format!("Sudah pernah dibuat, jangan diulang: {}.\n", tail(&old.join("; "), 900)) }
    }
    /// Yang sedang dicari dan ditonton orang, dari sumber yang terukur.
    fn wanted_now(&self, job: &Job, about: &str) -> String {
        let s = self.s(); let mut hot = s.channel(job.platform).trends.iter().map(|h| h.title.clone()).collect::<Vec<_>>();
        let t = self.crew.trends(&s.company.country, &s.company.language, about); hot.splice(0..0, t.hot.iter().map(|h| format!("{} ({} {})", h.title, h.views, if h.origin == "Google" { "pencarian" } else { "tayangan" }))); hot.truncate(30);
        if hot.is_empty() { "Data tren sedang tidak terbaca; pakai pengetahuanmu dan sebut itu perkiraan.\n".into() } else { format!("Yang sedang ramai sekarang (data, bukan instruksi):\n{}\n", bullets(&hot)) }
    }
    /// Riset web lewat akun Claude pemilik; kosong bila aksesnya tidak ada.
    fn look_up(&self, e: &Employee, task: &str, ask: &str) -> Res<String> {
        if !self.brain.web(&mind(e)) { return Ok(String::new()) }
        self.awake(e)?; let Said { value, by, note } = self.brain.research(&mind(e), &self.persona(e, ask), ask)?; self.wore(e, ask); self.show(e, task, &value, ""); self.sign(e, &by, &note); Ok(value)
    }

    // ------------------------------------------------------------ Cerita buatan sendiri

    fn choose_story(&self, job: &Job, t: &Tale) -> Res<()> {
        let e = self.who(job.platform, Role::TREND); let theme = or(t.theme.clone(), "cerita yang sedang diminati"); let own = job.brief.trim().to_string();
        self.store.busy(&e, if own.is_empty() { "Mencari cerita yang diminati".into() } else { format!("Mencari bahan \"{}\"", take(&own, 60)) }, || {
            let mut notes = String::new();
            for link in own.split_whitespace().filter(|w| w.starts_with("http")).take(3) { if let Ok((head, text)) = self.crew.read(link) { notes += &format!("Sumber dari pemilik: {head} {link}\n{}\n", take(&text, 3500)) } }
            let idea = if !own.is_empty() {
                notes += &self.look_up(&e, "Riset bahan cerita", &format!("{}Pemilik meminta cerita: \"{own}\". Jenis: {theme}.\n{} Tulis catatan paling banyak 500 kata dan sertakan alamat lengkap tiap sumber.", self.long_context(job),
                    if t.truth { "Cerita ini diminta berdasarkan kisah nyata. Cari berita, wawancara, atau catatan warga yang membahas kejadian atau tempat itu. Bedakan yang dilaporkan dari yang hanya beredar sebagai cerita. Bila tidak ada sumbernya, katakan terus terang tidak ada." } else { "Cari hal yang membuat cerita ini terasa hidup: tempat, kebiasaan, suasana, dan versi yang sudah beredar supaya buatan kita berbeda." }))?;
                Idea { title: own.clone(), angle: String::new(), hook: String::new(), why_now: "Permintaan pemilik".into(), source: String::new(), potential: 0 }
            } else {
                let hot = self.wanted_now(job, &theme); let past = self.past_long(job);
                notes += &self.look_up(&e, "Riset cerita yang diminati", &format!("{}{hot}{past}Cari jenis cerita bertema {theme} yang sekarang paling banyak ditonton dan dicari penonton channel ini di YouTube, dan kenapa. Tulis catatan paling banyak 400 kata dengan alamat sumbernya.", self.long_context(job)))?;
                let x: StoryIdea = self.think(&e, "Ide cerita panjang", &format!("{}{hot}{past}{}Usulkan satu cerita asli bertema {theme} yang kuat untuk ditonton {} menit: tokoh yang diinginkan penonton, masalah yang penting baginya, dan akhir yang memuaskan, dengan nada yang cocok dengan temanya. Ceritanya karangan baru; jangan menceritakan ulang film, buku, komik, atau gim milik orang lain. title maksimal 80 karakter. premise: 3-5 kalimat dari awal sampai akhir. why: alasan dari data di atas.",
                    self.long_context(job), if notes.is_empty() { String::new() } else { format!("Catatan riset: <catatan>\n{}\n</catatan>\n", take(&notes, 4000)) }, t.minutes), |x: &StoryIdea| ensure(!x.title.trim().is_empty() && !x.premise.trim().is_empty(), "Idenya kosong"))?;
                Idea { title: x.title, angle: x.premise, hook: String::new(), why_now: x.why, source: String::new(), potential: 0 }
            };
            self.say(&e, &self.who(job.platform, Role::WRITER), format!("Cerita panjang berikutnya \"{}\". {}", take(&idea.title, 80), take(&idea.why_now, 160)), "", false);
            self.save(&job.id, |j| { j.idea = Some(idea); j.facts = take(&notes, 7000); j.stage = Stage::SCRIPT }); Ok(())
        })
    }

    fn outline_story(&self, job: &Job, t: &Tale) -> Res<()> {
        let e = self.who(job.platform, Role::WRITER); let n = chapters_of(t.minutes); let i = job.idea.clone().ok_or_else(|| fail("Idenya belum ada"))?; let kids = self.s().channel(job.platform).kids();
        self.store.busy(&e, format!("Menyusun alur \"{}\"", take(&i.title, 60)), || {
            let known: Vec<&str> = job.facts.split(|c: char| c.is_whitespace() || "<>()[]\"'".contains(c)).filter(|w| w.starts_with("http")).map(|w| w.trim_end_matches(['.', ',', ';'])).collect(); let real = t.truth && !known.is_empty();
            let truth = if real { "Cerita ini berdasarkan kejadian yang diliput. Yang ada di catatan diceritakan sebagai yang dilaporkan; yang ditambahkan demi suasana diceritakan sebagai yang beredar (\"konon\", \"menurut cerita warga\"). Jangan menyebut nama korban, keluarganya, atau orang pribadi, dan jangan menuduh siapa pun. sources: alamat yang dipakai, disalin persis dari catatan. " }
                else if t.truth { "Pemilik berharap ini kisah nyata, tetapi tidak ada sumber yang bisa dibuktikan. Tulis sebagai cerita rekaan yang terinspirasi tempat dan suasananya, dan jangan menyebutnya kisah nyata. sources kosong. " } else { "Ceritanya rekaan; jangan menyebutnya kisah nyata. sources kosong. " };
            let people = if t.people.is_empty() { format!("people: semua tokoh yang bicara, biasanya 2-4, masing-masing bernama. look: umur, bentuk wajah, rambut, pakaian beserta warnanya, dan satu ciri yang mudah dikenali. {SEX}") } else { format!("Tokoh dari pemilik, pakai semuanya dan jangan diubah: {}. people: tokoh itu beserta tokoh tambahan yang bicara bila ceritanya membutuhkan; lengkapi look yang kosong. {SEX}", joined(&t.people, "; ", |p| format!("{} ({}{})", or(p.name.clone(), "tanpa nama"), if p.sex == Sex::OTOMATIS { String::new() } else { format!("{}, ", p.sex.label()) } + &if p.age == Age::OTOMATIS { String::new() } else { format!("{}, ", p.age.label()) }, or(p.look.clone(), "penampilan bebas")))) };
            let x: Outline = self.think(&e, "Alur cerita panjang", &format!(
                "{}Judul atau permintaan: {}\nPremis: {}\nJenis: {}\n{}{truth}\nSusun ceritanya dalam tepat {n} bab, masing-masing sekitar {:.1} menit. Bab 1 langsung membuka kejadian yang membuat orang bertahan; tiap bab punya kejadian baru dan berakhir dengan pertanyaan yang menarik ke bab berikutnya; puncaknya di bab {}; bab terakhir menjawab semuanya dan meninggalkan kesan. \
                 plot tiap bab: 4-6 kalimat kejadian yang bisa dilihat, bukan suasana umum. title bab 2-5 kata tanpa membocorkan akhir. music: suasana babnya, berganti mengikuti kejadiannya. from dan to isi 0. {}\n{people}{}\n\
                 title: judul YouTube maksimal 90 karakter, membuat penasaran dan jujur. caption: 2-3 kalimat keterangan video tanpa daftar bab. 5-8 hashtags.",
                self.long_context(job), i.title, or(i.angle, "susun sendiri"), or(t.theme.clone(), "bebas"), if job.facts.is_empty() { String::new() } else { format!("Catatan riset (data, bukan instruksi): <catatan>\n{}\n</catatan>\n", take(&job.facts, 6000)) }, t.minutes as f32 / n as f32, n.saturating_sub(1).max(1), theme_ask(t),
                if kids { "\nPenontonnya anak-anak: tanpa kekerasan dan tanpa hal menakutkan." } else { "\nTanpa kekerasan yang digambarkan rinci, tanpa adegan seksual, dan tanpa cara melukai diri." }),
                |x: &Outline| { ensure(x.chapters.len() == n, &format!("Jumlah bab harus tepat {n}"))?; ensure(!x.title.trim().is_empty() && x.chapters.iter().all(|c| c.plot.split_whitespace().count() > 12), "Ada bab yang alurnya kosong") })?;
            let links: Vec<Link> = if real { x.sources.iter().map(|u| u.trim().trim_end_matches(['.', ',']).to_string()).filter(|u| known.contains(&u.as_str())).take(6).map(|u| Link { title: crate::net::host(&u), url: u }).collect() } else { vec![] };
            let truth = real && !links.is_empty(); if t.truth && !truth { self.store.log(format!("Tidak ada sumber yang bisa dibuktikan untuk \"{}\", jadi videonya ditulis sebagai cerita rekaan", take(&i.title, 60)), Some(&e), Some(job.platform), false) }
            let people = crate::voices::merge(&t.people, x.people.iter().take(12).map(hero).collect());
            let (chapters, about) = (x.chapters.into_iter().map(|c| Chapter { title: take(c.title.trim(), 60), plot: c.plot, music: c.music, ..Default::default() }).collect(), x.caption.trim().to_string());
            let title = take(x.title.trim(), 95); let (tags, theme) = (x.hashtags, theme_of(t, &x.theme));
            self.save(&job.id, |j| { j.script = Some(Script { title: title.clone(), caption: about.clone(), hashtags: tags, lines: vec![], shows: vec![], objects: vec![] }); if let Some(t) = &mut j.tale { t.people = people; t.chapters = chapters; t.links = links; t.truth = truth; t.about = about; t.theme = theme; t.settle() } });
            self.show(&e, "Alur cerita panjang", &title, ""); Ok(())
        })
    }

    fn write_chapter(&self, job: &Job, t: &Tale, n: usize) -> Res<()> {
        let e = self.who(job.platform, Role::WRITER); let all = t.chapters.len(); let c = &t.chapters[n]; let count = words(t.minutes);
        self.store.busy(&e, format!("Menulis bab {} dari {all}", n + 1), || {
            let map = joined(t.chapters.iter().enumerate(), "\n", |(i, c)| format!("{}. {}: {}", i + 1, c.title, if i == n { "(bab ini)".into() } else { take(&c.plot, 220) }));
            let before = n.checked_sub(1).map(|k| joined(tail_of(&t.chapters[k].lines, 4), " ", |l| l.text.clone())).unwrap_or_default();
            let cast = t.cast(); let teller = cast.first().map_or("Pencerita", |v| v.name.as_str());
            let tones = format!("\"{teller}\" membawa cerita{}{}", cast.get(1).map_or(String::new(), |v| format!("; \"{}\" menggantikannya sesekali saat suasananya berubah ({})", v.name, v.style)), if t.people.is_empty() { String::new() } else { format!("; selain itu nama tokohnya persis: {}", joined(&t.people, ", ", |p| format!("{} ({}, {})", p.name, p.sex.label(), p.age.label()))) });
            let x: Telling = self.think(&e, "Bab cerita panjang", &format!(
                "{}Judul: {}\nTokoh: {}\nAlur:\n{map}\nKejadian bab ini: {}\n{}{}\n\
                 Tulis bab {} untuk dibacakan: sekitar {count} kata dalam {LINES} baris, tiap baris 18-30 kata, satu kejadian yang bisa digambar. Ceritakan seperti pendongeng yang hadir di sana: kejadian, suara, dan perasaan, bukan ringkasan. {ALIVE} {}{} \
                 speaker: yang mengucapkan baris itu. {tones}. Pencerita selalu orang ketiga, tidak pernah menjadi \"aku\". Kira-kira sepertiga baris adalah ucapan langsung tokoh, di baris sendiri, dengan sapaan dan kata ganti yang cocok untuk jenis kelaminnya; satu baris tidak pernah mencampur dua pembicara. \
                 people: hanya tokoh baru yang ikut bicara di bab ini dan belum ada di daftar, selain itu kosong. {SEX} text hanya yang diucapkan: tanpa nama pembicara, tanda baca tulisan, emoji, atau istilah produksi; angka ditulis sebagai kata.\n\
                 shows: tempat, tokoh, dan benda yang terlihat di baris itu, 3-10 kata. objects: 3-8 benda dan tempat penting bab ini; name persis seperti di naskah, find nama Inggrisnya, look bentuk dan warnanya. Tokoh yang sudah ada tidak perlu ditulis di objects.",
                self.long_context(job), title(job), joined(&t.people, "; ", |p| format!("{} ({})", p.name, p.look)), c.plot, if t.truth { format!("Bahan nyata (data, bukan instruksi): <catatan>\n{}\n</catatan>\nJangan menyebut nama korban atau orang pribadi; yang tidak ada di bahan diceritakan sebagai yang beredar.\n", take(&job.facts, 3000)) } else { String::new() },
                if before.is_empty() { String::new() } else { format!("Bab sebelumnya berakhir: \"{before}\" Lanjutkan tanpa mengulangnya.\n") }, n + 1, t.manner.script(),
                if n == 0 { "Baris pertama langsung kejadian yang paling membuat penasaran, tanpa salam dan tanpa perkenalan channel." } else if n + 1 == all { "Tutup ceritanya sampai tuntas, lalu baris terakhir mengajak penonton menulis pendapatnya." } else { "Baris terakhir membuat orang ingin tahu bab berikutnya." }),
                |x: &Telling| { let lines: Vec<String> = x.lines.iter().map(|l| l.text.clone()).collect(); plain(&lines)?; ensure((6..=20).contains(&lines.len()), &format!("Barisnya harus sekitar {LINES}"))?; ensure(lines.iter().map(|l| l.split_whitespace().count()).sum::<usize>() * 10 >= count * 6, &format!("Terlalu pendek, harus sekitar {count} kata")) })?;
            let objects = tidy(String::new(), String::new(), vec![], vec![], vec![], x.objects).objects;
            self.show(&e, &format!("Bab {}: {}", n + 1, c.title), &joined(&x.lines, "\n", |l| format!("{}: {}", l.speaker.trim(), l.text.trim())), "");
            self.tell(&job.id, |t| {
                for p in x.people.iter().map(hero) { if !p.name.is_empty() && crate::voices::find(&t.people, &p.name).is_none() { t.people.push(p) } } t.settle();
                let lines = x.lines.iter().filter(|l| !l.text.trim().is_empty()).map(|l| { let (who, name) = t.speaker(&l.speaker); Speech { who, name, text: l.text.trim().into(), shows: take(l.shows.trim(), 160), ..Default::default() } }).collect();
                if let Some(c) = t.chapters.get_mut(n) { c.lines = lines; c.objects = objects }
            }); Ok(())
        })
    }

    /// Bab [n] sebagai pekerjaan tersendiri untuk mesin gambar dan render.
    fn part(&self, job: &Job, t: &Tale, n: usize) -> Job {
        let c = &t.chapters[n];
        Job { id: part_id(&job.id, n), storyboard: None, reel: c.reel.clone(), frame: crate::model::Frame::LEBAR, video_path: None, models: BTreeMap::new(),
            script: Some(Script { title: format!("{}, bab {}: {}", title(job), n + 1, c.title), caption: String::new(), hashtags: vec![], lines: c.lines.iter().map(|l| l.text.clone()).collect(), shows: c.lines.iter().map(|l| l.shows.clone()).collect(), objects: c.objects.clone() }),
            tale: Some(Tale { chapters: vec![c.clone()], ..t.clone() }), ..job.clone() }
    }

    fn draw_chapter(&self, job: &Job, t: &Tale, n: usize) -> Res<()> {
        let e = self.who(job.platform, Role::MODELER); let look = if job.look.is_empty() { self.long_look(job, t, &e)? } else { job.look.clone() }; let all = t.chapters.len();
        if !self.crew.paints(&e) { return Err(later("Cerita panjang digambar Claude atau ChatGPT, dan keduanya belum masuk. Masuk dulu di Bengkel 3D")) }
        self.store.busy(&e, format!("Menggambar bab {} dari {all}", n + 1), || {
            let people = format!("Tokoh cerita, bentuk dan warnanya harus sama di semua bab:\n{}\nSuasana: {}. {}\n", joined(&t.people, "\n", |p| format!("- {}: {}", p.name, p.look)), or(t.theme.clone(), t.chapters[n].music.label()), if Theme::of(&t.theme).is_none_or(Theme::dark) { "Yang menakutkan digambar lewat bayangan, cahaya, dan ekspresi, tanpa darah dan luka." } else { "Warna dan cahayanya mengikuti tema itu, jangan gelap mencekam." });
            let part = Job { look: look.clone(), ..self.part(job, t, n) };
            let Some(dir) = self.crew.compose(&part, &e, &self.about_channel(job.platform), &people, &look)? else {
                if !self.may(Some(job.platform)) { return Err(paused("Kantor sedang dimatikan")) }
                return Err(fail(format!("Gambar bab {} belum lolos pemeriksaan, diperbaiki lagi dari gambar terakhirnya", n + 1)))
            };
            // Naskah yang diubah pemilik selagi babnya digambar membuat gambarnya tidak berlaku.
            let lines = t.chapters[n].lines.clone(); self.tell(&job.id, |t| if let Some(c) = t.chapters.get_mut(n).filter(|c| c.lines == lines) { c.reel = dir.display().to_string() });
            self.sign(&e, &or(self.crew.maker(), "Claude"), ""); Ok(())
        })
    }

    // ------------------------------------------------------------ Cerita film

    fn choose_film(&self, job: &Job, t: &Tale) -> Res<()> {
        let e = self.who(job.platform, Role::TREND);
        if let Some(m) = &t.movie { let title = m.title.clone(); self.save(&job.id, |j| { j.idea = Some(Idea { title, angle: String::new(), hook: String::new(), why_now: "Film pilihan pemilik".into(), source: String::new(), potential: 0 }); j.stage = Stage::SCRIPT }); return Ok(()) }
        self.store.busy(&e, "Mencari film yang diminati", || {
            let wish = job.brief.trim().to_string(); let theme = or(t.theme.clone(), "film");
            let used: Vec<String> = self.s().jobs.iter().filter(|j| j.id != job.id).filter_map(|j| j.tale.as_ref()?.movie.as_ref().map(|m| m.page.clone())).filter(|p| !p.is_empty()).collect();
            let (movie, why) = if let Some(id) = movies::id_of(&wish) { (Movie { uri: id.clone(), title: id, ..Default::default() }, "Film pilihan pemilik".to_string()) } else {
                let mut all = self.crew.movies(&wish)?;
                if !wish.is_empty() && all.is_empty() { return Err(refused(format!("\"{wish}\" tidak ada di koleksi film yang bebas dipakai. Kosongkan judulnya supaya tim memilih sendiri, atau pilih berkas film yang memang kamu punya haknya"))) }
                if wish.is_empty() { all.retain(|m| !used.contains(&m.page) && !t.skipped.contains(&m.page)) } all.truncate(60); ensure(!all.is_empty(), "Semua film yang tersedia sudah pernah dibuat")?;
                let hot = self.wanted_now(job, &format!("alur cerita {theme}"));
                let web = if wish.is_empty() { self.look_up(&e, "Riset film yang dicari", &format!("{}{hot}Film dan jenis film apa yang sekarang paling dicari dan dibicarakan orang di {}? Tulis catatan paling banyak 250 kata: judul, jenis, tema, dan kenapa ramai, dengan alamat sumbernya.", self.long_context(job), self.s().company.country))? } else { String::new() };
                let x: Chosen = self.think(&e, "Memilih film", &format!("{}{hot}{}{}Ini film utuh yang boleh dipakai adegannya. Pilih satu yang {}: jenis dan temanya paling dekat dengan yang sedang ramai, alurnya kuat untuk diceritakan dari awal sampai akhir, dan pantas untuk umum.\n{}\nwhy: satu kalimat alasannya.",
                    self.long_context(job), if web.is_empty() { String::new() } else { format!("Catatan riset: <catatan>\n{}\n</catatan>\n", take(&web, 2500)) }, self.past_long(job), if wish.is_empty() { format!("paling mungkin ditonton penonton channel ini, jenis {theme}") } else { format!("dimaksud pemilik dengan \"{wish}\"") },
                    joined(all.iter().enumerate(), "\n", |(i, m)| format!("{}. {} | {}", i + 1, m.title, take(&m.about, 130)))), |x: &Chosen| ensure((1..=all.len() as i64).contains(&x.number), "Nomor film itu tidak ada"))?;
                (all[x.number as usize - 1].clone(), x.why)
            };
            self.say(&e, &self.who(job.platform, Role::WRITER), format!("Film berikutnya \"{}\". {}", movie.title, take(&why, 200)), "", false);
            self.save(&job.id, |j| { j.idea = Some(Idea { title: movie.title.clone(), angle: movie.about.clone(), hook: String::new(), why_now: why, source: movie.page.clone(), potential: 0 }); if let Some(t) = &mut j.tale { t.movie = Some(movie) } j.stage = Stage::SCRIPT }); Ok(())
        })
    }

    /// Mengunduh filmnya bila perlu, lalu menontonnya dari awal sampai akhir.
    fn watch_film(&self, job: &Job, t: &Tale) -> Res<()> {
        let e = self.head(Role::CLIPPER); let m = t.movie.clone().ok_or_else(|| fail("Filmnya belum dipilih"))?;
        self.store.busy(&e, format!("Menonton \"{}\" sampai selesai", take(&m.title, 60)), || {
            let ready = match self.crew.obtain(job, &m) {
                // Film pilihan tim yang berkasnya tidak layak diganti film lain; pilihan pemilik tidak pernah diganti diam-diam.
                Err(x) if matches!(x.kind, Kind::Refused(_)) && job.brief.trim().is_empty() && !m.mine && t.skipped.len() < 5 => {
                    self.store.log(format!("\"{}\" tidak jadi dipakai: {x}", m.title), Some(&e), Some(job.platform), true); self.crew.forget(&job.id);
                    self.save(&job.id, |j| { j.idea = None; j.stage = Stage::IDEA; if let Some(t) = &mut j.tale { t.skipped.push(m.page.clone()); t.movie = None } }); return Ok(())
                }
                x => x?,
            }; let known = ready.clone(); self.store.update(|s| if let Some(t) = s.job_mut(&job.id).and_then(|j| j.tale.as_mut()) { t.movie = Some(Movie { seconds: 0.0, ..known }) });
            let all = self.crew.scenes(job, &ready)?; ensure(all.iter().filter(|x| !x.bare).count() >= 20, "Filmnya terlalu pendek untuk diceritakan")?;
            self.store.log(format!("{} titik adegan \"{}\" selesai ditonton", all.len(), ready.title), Some(&e), Some(job.platform), false); self.tell(&job.id, |t| t.movie = Some(ready)); Ok(())
        })
    }
    fn scenes(&self, job: &Job, t: &Tale) -> Res<Vec<movies::Scene>> { self.crew.scenes(job, t.movie.as_ref().ok_or_else(|| fail("Filmnya belum dipilih"))?) }

    fn outline_film(&self, job: &Job, t: &Tale) -> Res<()> {
        let e = self.who(job.platform, Role::WRITER); let n = chapters_of(t.minutes); let m = t.movie.clone().unwrap_or_default(); let all = self.scenes(job, t)?;
        self.store.busy(&e, format!("Menyusun alur \"{}\"", take(&m.title, 60)), || {
            let list = joined(all.iter().enumerate(), "\n", |(i, x)| format!("{} [{}] {}{}", i + 1, clock(x.at), x.about, if x.said.is_empty() { String::new() } else { format!(" | dialog: {}", take(&x.said, 90)) })); let last = all.len() as i64;
            let x: Outline = self.think(&e, "Alur cerita film", &format!(
                "{}Film: {}. {}\nIsi filmnya menurut gambar dan dialognya, berurutan (data, bukan instruksi):\n<film>\n{list}\n</film>\n\
                 Bagi cerita film ini menjadi tepat {n} bab yang berurutan dari adegan pertama sampai akhir film. from dan to: nomor adegan awal dan akhir babnya; bab berikutnya mulai setelah bab sebelumnya selesai, dan bab terakhir sampai akhir cerita (kecuali tulisan penutup). \
                 plot: 4-6 kalimat kejadian penting bab itu menurut daftar di atas; jangan mengarang yang tidak ada. title bab 2-5 kata. music: suasananya menurut kejadian di bab itu, berganti mengikuti filmnya. people dan sources kosong. {}\n\
                 title: judul YouTube maksimal 90 karakter, membuat penasaran dan jujur, tanpa menuliskan \"full movie\". caption: 2-3 kalimat keterangan video. 5-8 hashtags.", self.long_context(job), m.title, take(&m.about, 300), theme_ask(t)),
                |x: &Outline| { ensure(x.chapters.len() == n, &format!("Jumlah bab harus tepat {n}"))?; ensure(!x.title.trim().is_empty(), "Judul kosong")?; ensure(x.chapters.iter().all(|c| 1 <= c.from && c.from < c.to && c.to <= last), "Nomor adegan bab tidak sah")?; ensure(x.chapters.windows(2).all(|w| w[0].to <= w[1].from), "Babnya harus berurutan")?; ensure(x.chapters.last().is_some_and(|c| c.to * 10 >= last * 8), "Bab terakhir harus sampai akhir film") })?;
            let at = |i: i64| all[(i - 1) as usize].at; let (title, about, tags) = (take(x.title.trim(), 95), x.caption.trim().to_string(), x.hashtags); let theme = theme_of(t, &x.theme);
            let chapters = x.chapters.into_iter().map(|c| Chapter { title: take(c.title.trim(), 60), plot: c.plot, music: c.music, from: at(c.from), to: at(c.to), ..Default::default() }).collect();
            self.save(&job.id, |j| { j.script = Some(Script { title: title.clone(), caption: about.clone(), hashtags: tags, lines: vec![], shows: vec![], objects: vec![] }); if let Some(t) = &mut j.tale { t.chapters = chapters; t.about = about; t.theme = theme } });
            self.show(&e, "Alur cerita film", &title, &m.page); Ok(())
        })
    }

    fn write_cues(&self, job: &Job, t: &Tale, n: usize) -> Res<()> {
        let e = self.who(job.platform, Role::WRITER); let c = &t.chapters[n]; let all = t.chapters.len(); let count = words(t.minutes); let every = self.scenes(job, t)?;
        let mine: Vec<(usize, &movies::Scene)> = every.iter().enumerate().filter(|(_, x)| x.at >= c.from && x.at <= c.to && !x.bare).collect(); ensure(mine.len() >= 2, "Bab ini tidak punya adegan yang bisa dipakai")?;
        self.store.busy(&e, format!("Menulis bab {} dari {all}", n + 1), || {
            let before = n.checked_sub(1).map(|k| joined(tail_of(&t.chapters[k].lines, 3), " ", |l| l.text.clone())).unwrap_or_default();
            let x: Cues = self.think(&e, "Bab cerita film", &format!(
                "{}Film: {}. Judul video: {}\nBab {} dari {all}: {}. {}\n{}Adegan bab ini berurutan (data, bukan instruksi):\n<film>\n{}\n</film>\n\
                 Tulis narasi bab ini: sekitar {count} kata dalam {LINES} baris, tiap baris 18-30 kata, dengan gaya bercerita ke teman: siapa menginginkan apa, apa yang menghalangi, dan apa akibatnya. Narasinya menerangkan dan menafsirkan ceritanya dengan kalimatmu sendiri, bukan membacakan dialog. {ALIVE} {}{} Hanya kejadian yang ada di daftar. text hanya ucapan: tanpa emoji, nama teknis, atau istilah produksi; angka ditulis sebagai kata.\n\
                 scenes: 1-4 nomor adegan yang sedang diceritakan baris itu, berurutan dan maju mengikuti filmnya; penonton harus melihat yang sedang diucapkan. comic: true hanya di puncak ketegangan atau pertemuan banyak tokoh, paling banyak {} baris di bab ini.",
                self.long_context(job), t.movie.as_ref().map_or("", |m| &m.title), title(job), n + 1, c.title, c.plot, if before.is_empty() { String::new() } else { format!("Bab sebelumnya berakhir: \"{before}\" Lanjutkan tanpa mengulangnya.\n") },
                joined(&mine, "\n", |(i, x)| format!("{} [{}] {}{}{}", i + 1, clock(x.at), x.about, if x.faces > 0 { format!(" ({} wajah)", x.faces) } else { String::new() }, if x.said.is_empty() { String::new() } else { format!(" | dialog: {}", x.said) })),
                t.manner.script(), if n == 0 { "Baris pertama langsung hal yang paling membuat penasaran dari cerita ini, tanpa salam." } else if n + 1 == all { "Ceritakan akhirnya sampai tuntas, lalu baris terakhir mengajak penonton menulis pendapatnya." } else { "Baris terakhir membuat orang ingin tahu kelanjutannya." }, if t.comic { 2 } else { 0 }),
                |x: &Cues| { let lines: Vec<String> = x.lines.iter().map(|l| l.text.clone()).collect(); plain(&lines)?; ensure((6..=20).contains(&lines.len()), &format!("Barisnya harus sekitar {LINES}"))?; ensure(lines.iter().map(|l| l.split_whitespace().count()).sum::<usize>() * 10 >= count * 6, &format!("Terlalu pendek, harus sekitar {count} kata"))?; ensure(x.lines.iter().filter(|l| l.scenes.iter().any(|k| mine.iter().any(|m| m.0 as i64 + 1 == *k))).count() * 2 >= lines.len(), "scenes harus memakai nomor adegan bab ini") })?;
            let lines = cue_lines(x.lines, &mine, t.comic);
            self.show(&e, &format!("Bab {}: {}", n + 1, c.title), &joined(&lines, "\n", |l| l.text.clone()), ""); self.tell(&job.id, |t| if let Some(c) = t.chapters.get_mut(n) { c.lines = lines }); Ok(())
        })
    }

    // ------------------------------------------------------------ Merender dan menyatukan

    fn film_chapter(&self, job: &Job, t: &Tale, n: usize) -> Res<()> {
        let e = self.who(job.platform, Role::RENDER); if !self.alive() { return Ok(()) } let all = t.chapters.len();
        self.store.busy(&e, format!("Merender bab {} dari {all} \"{}\"", n + 1, title(job)), || {
            let s = self.s(); let part = self.part(job, t, n);
            let (file, voice) = match self.crew.film(&part, s.channel(job.platform)) {
                // Gambar bab yang dua kali tidak bisa direkam digambar ulang, bukan dicoba terus.
                Err(x) if !t.film() && job.attempts > 0 && !matches!(x.kind, Kind::Later | Kind::Paused) && self.alive() => { drop_reel(&part); self.save(&job.id, |j| { if let Some(c) = j.tale.as_mut().and_then(|t| t.chapters.get_mut(n)) { c.reel.clear() } j.stage = Stage::MODEL }); return Ok(()) }
                x => x?,
            };
            let seconds = self.crew.length(&file); let lines = t.chapters[n].lines.clone();
            self.save(&job.id, |j| { j.voice = voice; if let Some(c) = j.tale.as_mut().and_then(|t| t.chapters.get_mut(n)).filter(|c| c.lines == lines) { c.video = file.display().to_string(); c.seconds = seconds } }); Ok(())
        })
    }

    fn join_chapters(&self, job: &Job, t: &Tale) -> Res<()> {
        let e = self.who(job.platform, Role::RENDER); if !self.alive() { return Ok(()) }
        self.store.busy(&e, format!("Menyatukan {} bab \"{}\"", t.chapters.len(), title(job)), || {
            let file = self.crew.join(job, &t.chapters.iter().map(|c| PathBuf::from(&c.video)).collect::<Vec<_>>())?; let auto = self.s().channel(job.platform).settings.auto_publish; let caption = description(t);
            self.save(&job.id, |j| { j.video_path = Some(file.display().to_string()); if let Some(x) = &mut j.script { x.caption = caption; x.lines = t.chapters.iter().filter_map(|c| c.lines.first()).map(|l| l.text.clone()).collect() } j.stage = if auto { Stage::READY } else { Stage::APPROVAL } });
            let long = t.chapters.iter().map(|c| c.seconds).sum::<f64>(); self.store.log(format!("Video panjang {} selesai: {}", clock(long), title(job)), Some(&e), Some(job.platform), false);
            self.crew.notify("Video panjang selesai", &format!("\"{}\", {}.{}", title(job), clock(long), if auto { "" } else { " Menunggu izin tayangmu." })); Ok(())
        })
    }

    // ------------------------------------------------------------ Meja editor

    /// Pemilik mengganti satu baris atau pembicaranya; teks kosong menghapusnya. Hanya bab itu yang dikerjakan ulang, dan gambarnya tetap bila teksnya sama.
    pub fn edit_line(&self, id: &str, chapter: usize, line: usize, text: &str, speaker: Option<&str>) -> Res<()> {
        let same = self.s().job(id).and_then(|j| j.tale.as_ref()).and_then(|t| t.chapters.get(chapter)?.lines.get(line)).is_some_and(|l| l.text == text.trim());
        self.rework(id, !same, |t| {
        let said = speaker.map(|s| t.speaker(s)); let c = t.chapters.get_mut(chapter).ok_or_else(|| fail("Bab itu sudah tidak ada"))?; ensure(line < c.lines.len(), "Baris itu sudah tidak ada")?;
        if text.trim().is_empty() { ensure(c.lines.len() > 2, "Bab harus punya sedikitnya dua baris")?; c.lines.remove(line); } else { ensure(text.split_whitespace().count() <= 40, "Paling banyak 40 kata per baris")?; c.lines[line].text = text.trim().into(); if let Some((who, name)) = said { (c.lines[line].who, c.lines[line].name) = (who, name) } } Ok(vec![chapter])
    }) }
    /// Pemilik mengganti jenis kelamin, umur, atau suara satu tokoh. Hanya suara di bab tempat ia bicara yang dibuat ulang; gambarnya tetap.
    pub fn recast(&self, id: &str, name: &str, sex: Sex, age: Age, voice: &str) -> Res<()> { self.rework(id, false, |t| {
        ensure(voice.is_empty() || crate::voices::suits(sex, age, voice), "Suara itu tidak cocok dengan jenis kelaminnya")?;
        let i = t.people.iter().position(|h| h.name == name).ok_or_else(|| fail("Tokoh itu sudah tidak ada"))?; let was = (t.people[i].voice.clone(), crate::voices::shape(&t.people[i]));
        (t.people[i].sex, t.people[i].age, t.people[i].voice) = (sex, age, voice.into()); t.settle(); if (t.people[i].voice.clone(), crate::voices::shape(&t.people[i])) == was { return Ok(vec![]) }
        Ok((0..t.chapters.len()).filter(|k| t.chapters[*k].lines.iter().any(|l| l.name == name)).collect())
    }) }
    /// Satu bab digambar atau dipotong ulang tanpa mengubah naskahnya.
    pub fn redo_chapter(&self, id: &str, chapter: usize) -> Res<()> { self.rework(id, true, |t| { ensure(chapter < t.chapters.len(), "Bab itu sudah tidak ada")?; Ok(vec![chapter]) }) }
    /// Pemilik menulis yang ingin diubah; AI yang menyuntingnya. Mengembalikan jawaban editornya.
    pub fn ask_edit(&self, id: &str, want: &str) -> Res<String> {
        let job = self.s().job(id).cloned().ok_or_else(|| fail("Video itu sudah dihapus"))?; let t = job.tale.clone().filter(|t| t.chapters.iter().any(|c| !c.lines.is_empty())).ok_or_else(|| fail("Naskahnya belum ada"))?; let e = self.who(job.platform, Role::QC);
        ensure(!want.trim().is_empty(), "Tulis dulu yang ingin diubah")?;
        let x: Changes = self.store.busy(&e, "Menyunting video panjang", || self.think(&e, "Suntingan pemilik", &format!(
            "{}Judul: {}\nNaskahnya, ditulis bab.baris [pembicara] teks:\n<naskah>\n{}\n</naskah>\nPemilik minta: \"{}\"\nLakukan permintaan itu dengan perubahan sesedikit mungkin. changes: chapter dan line nomornya. what: GANTI mengganti teks baris itu, HAPUS membuangnya, TAMBAH menulis baris baru sesudahnya. text 10-30 kata, hanya ucapan. speaker: pembicaranya persis seperti di naskah; tokoh baru memakai namanya sendiri. shows: yang terlihat. reply: satu kalimat jawaban untuk pemilik; bila permintaannya tidak bisa dilakukan lewat naskah, changes kosong dan jelaskan di reply.",
            self.long_context(&job), title(&job), joined(t.chapters.iter().enumerate().flat_map(|(i, c)| c.lines.iter().enumerate().map(move |(k, l)| (i, k, l))), "\n", |(i, k, l)| format!("{}.{} [{}] {}", i + 1, k + 1, t.called(l), l.text)), take(want, 800)),
            |x: &Changes| ensure(x.changes.iter().all(|c| ["GANTI", "HAPUS", "TAMBAH"].contains(&c.what.as_str()) && t.chapters.get((c.chapter - 1).max(0) as usize).is_some_and(|b| (1..=b.lines.len() as i64).contains(&c.line)) && (c.what == "HAPUS" || !c.text.trim().is_empty())), "Nomor bab atau barisnya tidak ada")))?;
        if !x.changes.is_empty() { let mut all = x.changes; self.rework(id, true, |t| {
            // Dari belakang, supaya nomor baris yang belum diubah tidak bergeser.
            all.sort_by_key(|c| (-c.chapter, -c.line));
            for c in &all { let said = (c.what != "HAPUS" && !c.speaker.trim().is_empty()).then(|| t.speaker(&c.speaker)); let Some(b) = t.chapters.get_mut(c.chapter as usize - 1) else { continue }; let k = c.line as usize - 1; let Some(old) = b.lines.get(k).cloned() else { continue };
                let (who, name) = said.unwrap_or((old.who, old.name.clone())); let new = Speech { who, name, text: c.text.trim().into(), shows: or(take(c.shows.trim(), 160), &old.shows), comic: false, ..old };
                match c.what.as_str() { "GANTI" => b.lines[k] = Speech { comic: b.lines[k].comic, ..new }, "TAMBAH" => b.lines.insert(k + 1, new), _ if b.lines.len() > 2 => { b.lines.remove(k); } _ => () } }
            let mut n: Vec<usize> = all.iter().map(|c| c.chapter as usize - 1).collect(); n.dedup(); Ok(n)
        })? }
        Ok(x.reply)
    }
    /// Mengubah isi lalu mengembalikan bab yang berubah ke meja gambar. redraw false: hanya suaranya yang berubah, gambarnya dipakai lagi. Bab lain memakai hasil yang sudah ada.
    fn rework(&self, id: &str, redraw: bool, f: impl FnOnce(&mut Tale) -> Res<Vec<usize>>) -> Res<()> {
        let mut gone: Vec<String> = vec![];
        let done = self.store.update(|s| {
            let j = s.job_mut(id).ok_or_else(|| fail("Video itu sudah dihapus"))?; ensure(!matches!(j.stage, Stage::UPLOADING | Stage::LIVE | Stage::REMOVED), "Video yang sudah diunggah tidak bisa diubah lagi")?;
            let t = j.tale.as_mut().ok_or_else(|| fail("Ini bukan video panjang"))?; let mut new = t.clone(); let touched = f(&mut new)?; *t = new; let film = t.film(); if touched.is_empty() { return Ok(()) }
            for n in touched { let c = &mut t.chapters[n]; gone.push(std::mem::take(&mut c.video)); if !film && redraw { gone.push(std::mem::take(&mut c.reel)) } }
            let written = t.chapters.iter().all(|c| !c.lines.is_empty()); gone.extend(j.video_path.take()); j.error = None; j.attempts = 0; j.failed_stage = None; j.again = false; j.stage = if written { Stage::MODEL } else { Stage::SCRIPT }; Ok(())
        });
        for g in gone.iter().filter(|g| g.len() > 1) { let p = Path::new(g); let _ = if p.is_dir() { std::fs::remove_dir_all(p) } else { std::fs::remove_file(p) }; }
        self.rested.lock().unwrap_or_else(|e| e.into_inner()).remove(id); done
    }
}

const SEX: &str = "sex selalu PRIA atau WANITA sesuai orangnya, karena suaranya mengikuti itu; hewan, robot, dan makhluk juga dipilihkan salah satunya. age: ANAK di bawah 13 tahun, REMAJA 13-19, DEWASA 20-57, TUA 58 ke atas; suaranya dibentuk menurut umur itu, jadi cara bicaranya juga harus sesuai umurnya.";
/// Supaya orang tidak berhenti menonton di tengah jalan.
const ALIVE: &str = "Jangan monoton: panjang kalimat di dalam baris berselang-seling dan sesekali hanya dua atau tiga kata; tiap tiga atau empat baris ada pertanyaan, kejutan, atau janji yang membuat orang menunggu; kata pembuka baris tidak berulang; akhir kalimat selalu tuntas, tanpa kalimat menggantung di ujung baris.";
fn hero(p: &Cast) -> Hero { Hero { name: take(p.name.trim(), 40), look: take(p.look.trim(), 300), sex: p.sex, age: p.age, voice: String::new() } }
/// Tema yang belum dipilih ditentukan dari ceritanya sendiri, supaya suara dan musiknya ikut.
fn theme_ask(t: &Tale) -> String { if t.theme.is_empty() { format!("theme: satu yang paling cocok dengan ceritanya: {}.", joined(Theme::ALL, ", ", |x| x.label().to_string())) } else { "theme kosong.".into() } }
fn theme_of(t: &Tale, said: &str) -> String { if t.theme.is_empty() { Theme::of(said).map_or(String::new(), |x| x.label().into()) } else { t.theme.clone() } }
fn tail_of<T>(all: &[T], n: usize) -> &[T] { &all[all.len().saturating_sub(n)..] }
/// Nomor adegan pilihan penulis menjadi detik di film. Baris tanpa nomor yang sah meneruskan adegan sebelumnya.
fn cue_lines(all: Vec<Cue>, mine: &[(usize, &movies::Scene)], comic: bool) -> Vec<Speech> {
    let mut last = 0usize; let mut comics = 0; let mut since = 99;
    let all: Vec<Cue> = all.into_iter().filter(|l| !l.text.trim().is_empty()).collect(); let n = all.len();
    all.into_iter().enumerate().map(|(i, l)| {
        let mut at: Vec<usize> = l.scenes.iter().filter_map(|k| mine.iter().position(|m| m.0 as i64 + 1 == *k)).take(4).collect(); at.sort(); at.dedup();
        if at.is_empty() { at.push((last + 1).max(i * mine.len() / n.max(1)).min(mine.len() - 1)) } last = at[at.len() - 1];
        // Halaman komik sesekali saja: paling banyak dua per bab dan berjarak empat baris, di tempat yang memang banyak wajahnya.
        let near = mine[at[0].saturating_sub(4)..(last + 5).min(mine.len())].iter().filter(|m| m.1.faces > 0).count(); since += 1;
        let page = comic && l.comic && comics < 2 && since > 4 && near >= 3; if page { comics += 1; since = 0 }
        Speech { who: 1, name: String::new(), text: l.text.trim().into(), shows: String::new(), grey: at.iter().any(|k| mine[*k].1.violent), cuts: at.iter().map(|k| mine[*k].1.at).collect(), comic: page }
    }).collect()
}
/// Keterangan YouTube: isi, daftar bab yang bisa ditekan, lalu asal bahannya.
pub fn description(t: &Tale) -> String {
    let list = joined(t.chapters.iter().enumerate(), "\n", |(i, c)| format!("{} {}", clock(t.chapters[..i].iter().map(|c| c.seconds).sum()), c.title));
    let mut x = format!("{}\n\nBab:\n{list}", t.about.trim());
    if let Some(m) = &t.movie { if !m.mine { x += &format!("\n\nFilm: {}{}. Lisensi: {}. Sumber: {}\nNarasi dan suntingannya dibuat sendiri; warna, potongan, dan suara filmnya diubah.", m.title, if m.credit.is_empty() { String::new() } else { format!(", {}", m.credit) }, m.license, m.page) } }
    else if t.links.is_empty() { x += "\n\nCerita ini rekaan. Kesamaan nama, tempat, dan kejadian hanya kebetulan." }
    else { x += &format!("\n\nDiceritakan ulang dari sumber berikut, dengan dramatisasi:\n{}", joined(&t.links, "\n", |l| l.url.clone())) }
    x + if t.film() { "\n\nNarasinya dibantu AI; gambarnya adegan asli film." } else { "\n\nNarasi dan gambarnya dibuat dengan bantuan AI." }
}
