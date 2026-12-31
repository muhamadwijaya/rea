//! Denyut kantor: memantau yang sedang naik, menyadari video yang dihapus pemilik, mengerjakan catatannya, dan mendorong tim mengejar target.
//! Semuanya memakai angka yang sudah ada, tanpa AI, kecuali saat pemilik menulis catatan baru.
use super::*;
use crate::model::Metrics;

/// Jarak antara dua pemeriksaan sebelum video dianggap benar-benar dihapus.
pub(super) const SURE: i64 = 10 * MINUTE;
/// Video pengganti paling banyak sehari tiap channel, supaya bersih-bersih besar tidak membanjiri antrean.
const STAND_INS: usize = 3;
/// Catatan yang masih diketik ditunggu selesai dulu.
const TYPING: i64 = 15_000;

shape! {
    /// Pemahaman direktur atas catatan pemilik. per_day dan seconds: -1 bila tidak disebut; niche kosong bila tidak disebut.
    /// renew: arah isi videonya berubah, sehingga ide lama harus dibuang.
    Heard { reply: String, #[serde(default = "same")] per_day: i64, #[serde(default = "same")] seconds: i64, #[serde(default)] niche: String, #[serde(default)] renew: bool, #[serde(default)] orders: Vec<Asked> }
    Asked { platform: String, title: String, angle: String, hook: String, brief: String, topic: String }
}

fn same() -> i64 { -1 }
/// Dua judul yang membahas hal yang sama.
pub(super) fn alike(a: &str, b: &str) -> bool {
    let words = |t: &str| { let mut w: Vec<String> = t.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| w.chars().count() > 3 || t.chars().count() < 12 && !w.is_empty()).map(String::from).collect(); w.sort(); w.dedup(); w };
    let (a, b) = (words(a), words(b)); let same = a.iter().filter(|w| b.contains(w)).count();
    same > 0 && same * 10 >= (a.len() + b.len() - same) * 6
}
fn longest(p: Platform) -> i64 { match p.media { Media::INSTAGRAM => 85, Media::FACEBOOK => 80, _ => 120 } }

impl Company {
    // ------------------------------------------------------------ Yang sedang naik

    /// Sinyal tren untuk periset, lengkap dengan angkanya.
    pub(super) fn signals(c: &Channel) -> String {
        let row = |h: &Hot| match h.origin.as_str() {
            "Google" => format!("- {} (dicari {}+ kali{})", h.title, h.views, if h.news.is_empty() { String::new() } else { format!("; berita: {}", h.news) }),
            _ => format!("- {} ({} tayangan, {} per jam)", h.title, h.views, h.rate),
        };
        let part = |name: &str, origin: &str| { let t = joined(c.trends.iter().filter(|h| h.origin == origin), "\n", row); if t.is_empty() { String::new() } else { format!("{name}:\n{t}\n\n") } };
        let all = part("SHORTS SEBIDANG YANG SEDANG NAIK", "Shorts sebidang") + &part("SHORTS UMUM YANG SEDANG NAIK", "Shorts umum") + &part("PENCARIAN GOOGLE YANG SEDANG NAIK", "Google");
        let all = if c.trouble.is_empty() { all } else { format!("{all}(tidak lengkap: {})", c.trouble) };
        or(all.trim().into(), "(belum ada sinyal terukur)")
    }

    /// Membaca sinyal tren dan jam unggahnya. Tidak memakai AI; jatah pencarian YouTube 100 kali sehari dibagi rata ke semua channel.
    pub(super) fn watch_trends(&self, p: Platform) -> Res<()> {
        let s = self.s(); let gap = (4 * HOUR).max(self.open_offices().len() as i64 * 36 * MINUTE);
        if self.now() - s.channel(p).trends_at < gap { return Ok(()) }
        self.store.busy(&self.who(p, Role::TREND), "Memantau yang sedang naik", || {
            let t = self.crew.trends(&s.company.country, &s.company.language, &s.channel(p).niche()); let now = self.now();
            let pick = |origin: &str, n: usize| t.hot.iter().filter(|h| h.origin == origin).take(n).cloned().collect::<Vec<_>>();
            let hot = [pick("Shorts sebidang", 10), pick("Shorts umum", 6), pick("Google", 10)].concat();
            let was = schedule::hours_for(1, &self.scores(p), 3); let news = !hot.is_empty();
            self.store.update(|s| {
                let c = s.channel_mut(p); c.trends_at = now; c.trouble = t.trouble.clone(); if news { c.trends = hot }
                for h in t.hot.iter().filter(|h| h.at > 0 && !h.url.is_empty()) { c.beats.retain(|b| b.id != h.url); c.beats.push(Beat { id: h.url.clone(), at: h.at, rate: h.rate }) }
                c.beats.retain(|b| now - b.at < 14 * DAY); let extra = c.beats.len().saturating_sub(300); c.beats.drain(..extra);
            });
            if self.s().channel(p).beats.len() >= schedule::ENOUGH && schedule::hours_for(1, &self.scores(p), 3) != was {
                self.move_slots(p); self.store.log("Jam FYP bergeser menurut Shorts yang sedang naik, jadwal video ikut dipindah", Some(&self.who(p, Role::TIMING)), None, false)
            }
            Ok(())
        })
    }
    fn scores(&self, p: Platform) -> Vec<HourScore> { let s = self.s(); let c = s.channel(p); schedule::blend(&c.hours, &s.jobs.iter().filter(|j| j.platform == p).collect::<Vec<_>>(), &c.beats) }

    /// Ide di meja riset sudah basi: trennya berganti, atau umurnya lewat. Riset hanya memakai AI bila sinyalnya memang berubah.
    pub(super) fn stale(&self, p: Platform) -> bool {
        let s = self.s(); let c = s.channel(p); let age = self.now() - c.researched_at;
        if c.settings.posts_per_day <= 0 && c.researched_at > 0 || self.now() - c.tried_at < HOUR { return false }
        let new = c.trends.iter().filter(|h| !c.studied.contains(&h.title)).count();
        c.ideas.is_empty() || age > if self.saver() { 2 * DAY } else { DAY } || (new * 3 >= c.trends.len().max(1) && age > if self.saver() { 12 } else { 6 } * HOUR)
    }
    /// Pemilik minta riset ulang sekarang.
    pub fn scout(&self, p: Platform) {
        self.store.update(|s| { let c = s.channel_mut(p); c.trends_at = 0; c.researched_at = 0; c.tried_at = 0 });
        self.store.log("Pemilik meminta riset tren baru", None, Some(p), false);
    }
    /// Membuang ide yang sudah pernah dibuat atau kembar, dan menulis sumbernya menurut angka yang benar-benar ada.
    pub(super) fn fresh_ideas(&self, p: Platform, mut ideas: Vec<Idea>) -> Vec<Idea> {
        let s = self.s(); let c = s.channel(p);
        for i in &mut ideas {
            if let Some(h) = c.trends.iter().find(|h| i.source.to_lowercase().contains(&h.title.to_lowercase()) || alike(&h.title, &i.source)) {
                i.source = if h.origin == "Google" { format!("Google, \"{}\" dicari {}+ kali", h.title, h.views) } else { format!("{}, \"{}\" ditonton {} kali per jam", h.origin, h.title, h.rate) }
            }
        }
        self.unused(c, &s.jobs, ideas)
    }
    /// Tanpa yang ditolak pemilik, yang kembar, dan yang sudah pernah dibuat; yang paling berpotensi di depan.
    pub(super) fn unused(&self, c: &Channel, jobs: &[Job], mut ideas: Vec<Idea>) -> Vec<Idea> {
        let p = c.platform; ideas.retain(|i| !c.refused.iter().any(|t| alike(t, &i.title)));
        let mut kept: Vec<Idea> = vec![];
        for i in &ideas { if !kept.iter().any(|k| alike(&k.title, &i.title)) && !jobs.iter().filter(|j| j.platform == p).filter_map(|j| j.idea.as_ref()).any(|u| alike(&u.title, &i.title)) { kept.push(i.clone()) } }
        // Semuanya pernah dibuat: lebih baik dipilih manusia atau model lain daripada tim berhenti.
        let mut out = if kept.is_empty() { ideas } else { kept }; out.sort_by_key(|i| -i.potential); out
    }

    // ------------------------------------------------------------ Video yang dihapus pemilik

    /// Membandingkan video yang tercatat tayang dengan yang masih ada di platformnya.
    pub(super) fn notice_removed(&self, p: Platform, live: &[&Job], found: &HashMap<String, Metrics>) {
        let now = self.now(); let mut gone = vec![];
        // Tidak satu pun ketemu dari banyak video lebih mungkin berarti akunnya berganti, bukan semuanya dihapus.
        if found.is_empty() && live.len() > 3 { return self.guarded(Some(p), || Err(fail("Tidak satu pun video lama ditemukan di akun ini. Pastikan akun yang terhubung masih akun yang sama"))) }
        for j in live {
            // Yang diterbitkan pemilik sendiri tidak punya nomor video, jadi tidak bisa dicek.
            let Some(id) = j.remote_id.as_ref().filter(|id| **id != j.id && !id.starts_with(crate::social::WEB_ID)) else { continue };
            let lost = !found.contains_key(id) && now - j.published_at > HOUR;
            if lost && j.missing_at > 0 && now - j.missing_at >= SURE { gone.push(j.id.clone()) }
            else if lost != (j.missing_at > 0) { self.store.update(|s| if let Some(x) = s.job_mut(&j.id) { x.missing_at = if lost { now } else { 0 } }) }
        }
        for id in gone { let _ = self.removed(&id); }
    }

    /// Satu video tayang sudah dihapus pemilik: dicatat, tidak diulang, dan langsung dibuatkan penggantinya.
    pub fn removed(&self, id: &str) -> Res<()> {
        let s = self.s(); let j = s.job(id).filter(|j| j.stage == Stage::LIVE).ok_or_else(|| fail("Video ini tidak tercatat sedang tayang"))?;
        let (p, now) = (j.platform, self.now()); drop_files(j);
        self.store.record("pemilik", None, Some(p), &format!("Menghapus video yang sudah tayang: {}. Jangan membuat yang serupa", name(j)));
        self.store.update(|s| if let Some(x) = s.job_mut(id) { x.stage = Stage::REMOVED; x.missing_at = now; x.video_path = None; x.models.clear(); x.reel.clear() });
        let (head, trend) = (self.who(p, Role::CHANNEL_HEAD), self.who(p, Role::TREND));
        let today = s.jobs.iter().filter(|x| x.platform == p && !x.stands_in.is_empty() && now - x.created_at < DAY).count();
        // Video lama tidak perlu diganti, dan channel yang hanya menerima pesanan menunggu pesanan.
        if now - j.published_at > 30 * DAY || today >= STAND_INS || s.channel(p).settings.posts_per_day <= 0 || j.share_to.is_some() {
            self.store.log(format!("{} sudah dihapus dari {}", capital(&name(j)), p.label()), Some(&head), None, false); return Ok(())
        }
        let slot = self.free_slot(p);
        let new = match (j.kind, s.product(&j.product_id)) { (JobKind::AFFILIATE, Some(x)) => Job { slot_at: slot, ..self.sell(x, p, None) }, _ => self.job_at(p, slot) };
        self.store.update(|s| s.jobs.push(Job { stands_in: title(j).into(), ..new }));
        self.store.log(format!("{} sudah dihapus dari {}. Video penggantinya dikerjakan sekarang, tayang {}", capital(&name(j)), p.label(), self.when(slot)), Some(&head), None, false);
        self.say(&head, &trend, format!("Pemilik menghapus {} setelah {} tayangan. Artinya belum memuaskan. Siapkan penggantinya dengan topik lain, sekarang.", name(j), j.metrics.views), &self.fresh(&["Siap, saya cari topik yang lebih kuat dari yang sedang naik.", "Baik, yang serupa tidak saya usulkan lagi.", "Mengerti. Penggantinya saya dahulukan.", "Oke, saya bandingkan dulu dengan tren hari ini supaya tidak salah pilih lagi."]), true);
        Ok(())
    }

    // ------------------------------------------------------------ Catatan pemilik

    /// Catatan baru di papan tulis dikerjakan direktur pada putaran itu juga. Satu catatan satu kali baca, jadi tidak memakan token berulang.
    pub(super) fn heed(&self) {
        let s = self.s(); if self.now() - s.board_at < TYPING { return }
        let boards = std::iter::once((None, s.company.board.clone())).chain(self.open_offices().into_iter().map(|p| (Some(p), s.channel(p).settings.board.clone())));
        for (p, board) in boards {
            let (key, text) = (p.map(Platform::name).unwrap_or_default(), take(board.trim(), 1000)); let old = s.notes.get(&key);
            if old.map_or("", |n| &n.text) == text { continue }
            if text.is_empty() { self.store.update(|s| { s.notes.remove(&key); }); continue }
            let tries = old.map_or(0, |n| n.tries);
            self.guarded(p, || self.obey(p, &key, &text).map_err(|e| {
                // Jatah AI habis bukan kegagalan; catatannya dibaca begitu jatahnya pulih.
                if e.kind != Kind::Paused { self.store.update(|s| { let n = s.notes.entry(key.clone()).or_default(); n.tries = tries + 1; if n.tries >= 3 { *n = Heed { text: text.clone(), at: self.now(), reply: format!("Catatannya belum bisa saya kerjakan: {e}. Ubah sedikit kalimatnya supaya saya coba lagi."), ..Default::default() } } }) }
                e
            }));
        }
    }

    fn obey(&self, p: Option<Platform>, key: &str, text: &str) -> Res<()> {
        let boss = p.map_or_else(|| self.head(Role::DIRECTOR_GENERAL), |p| self.who(p, Role::CHANNEL_HEAD));
        let on: Vec<Platform> = p.map_or_else(|| self.open_offices(), |p| vec![p]);
        self.store.busy(&boss, "Mengerjakan catatan pemilik", || {
            let s = self.s();
            let state = joined(&on, "\n", |p| { let c = s.channel(*p); format!("- {}: niche {}, {} video per hari, {} detik, sedang dikerjakan: {}. Sedang naik: {}", p.name(), c.niche(), c.settings.posts_per_day, c.settings.seconds, or(joined(s.jobs.iter().filter(|j| j.platform == *p && j.stage.open()).take(4), "; ", name), "kosong"), or(joined(c.trends.iter().take(6), "; ", |h| h.title.clone()), "belum terbaca")) });
            let (h, _) = self.lead::<Heard>(&boss, "Menjawab catatan pemilik", &format!(
                "Pemilik menulis catatan ini di papan tulis kantor: \"{text}\"\nChannel yang kamu pimpin (kode: keadaan):\n{state}\nBahasa konten: {}. Sekarang {}.\n\n\
                 Kerjakan sekarang juga apa yang ia mau. orders: paling banyak 3 video untuk diproduksi hari ini yang melaksanakan catatan itu; platform berisi kode channelnya persis; brief 3-5 kalimat alur; topic 2-4 kata kunci ensiklopedia. \
                 Bila catatannya hanya arahan umum soal isi video, isi satu video pertama yang menerapkannya; kosongkan bila catatannya bukan soal isi video. \
                 perDay dan seconds: angka baru hanya bila pemilik memintanya, selain itu -1. niche: bidang baru hanya bila ia minta ganti bidang, selain itu kosong. renew: true bila arah isinya berubah sehingga ide lama tidak cocok lagi. \
                 reply: 1-2 kalimat langsung kepada pemilik: apa yang kamu pahami dan apa yang kamu kerjakan sekarang. Bila ada yang tidak bisa dilakukan tim (misalnya mendaftar program atau membayar iklan), katakan terus terang. Jangan menjanjikan hasil, tayangan, atau uang.",
                s.company.language, Local::of(self.now()).full(),
            ), |h| ensure(!h.reply.trim().is_empty() && h.orders.iter().all(|o| !o.title.trim().is_empty() && !o.brief.trim().is_empty()), "Jawaban kosong"))?;
            let mut done = vec![];
            for p in &on {
                let was = s.channel(*p).settings.clone(); let called = s.called(*p);
                self.store.update(|s| {
                    let c = s.channel_mut(*p);
                    if (0..=10).contains(&h.per_day) && h.per_day != was.posts_per_day { c.settings.posts_per_day = h.per_day; done.push(format!("{called}: target jadi {} video per hari", h.per_day)) }
                    let long = h.seconds.min(longest(*p)); if h.seconds >= 15 && long != was.seconds { c.settings.seconds = long; done.push(format!("{called}: durasi jadi {long} detik")) }
                    if h.niche.trim().chars().count() > 3 && h.niche.trim() != was.niche { c.settings.niche = take(h.niche.trim(), 200); c.trends_at = 0; done.push(format!("{called}: niche jadi {}", c.settings.niche)) }
                    if h.renew { c.ideas.clear(); c.researched_at = 0; c.tried_at = 0; done.push(format!("{called}: ide lama dibuang, riset ulang")) }
                });
            }
            for o in h.orders.iter().take(3) {
                let Some(p) = Platform::parse(o.platform.trim()).filter(|p| on.contains(p)) else { continue };
                let slot = self.free_slot(p);
                let job = Job { stage: Stage::SCRIPT, idea: Some(Idea { title: o.title.clone(), angle: o.angle.clone(), hook: o.hook.clone(), why_now: "Catatan pemilik di papan tulis".into(), source: "Pemilik".into(), potential: 100 }), brief: o.brief.clone(), topic: o.topic.clone(), ..self.job_at(p, slot) };
                self.store.update(|s| s.jobs.push(job)); done.push(format!("Video \"{}\" dikerjakan sekarang, tayang di {} {}", o.title, s.called(p), self.when(slot)));
                self.say(&boss, &self.who(p, if p == boss.platform.unwrap_or(p) && boss.platform.is_some() { Role::WRITER } else { Role::CHANNEL_HEAD }), format!("Pemilik menulis: \"{}\". Kerjakan \"{}\" sekarang, dahulukan dari yang lain.", take(text, 80), o.title), &self.fresh(&["Siap, saya kerjakan sekarang.", "Baik, yang lain saya geser dulu.", "Dimengerti, ini langsung saya mulai.", "Oke, permintaan pemilik nomor satu."]), false);
            }
            self.store.log(format!("Menjawab catatan pemilik: {}", h.reply), Some(&boss), None, false);
            self.store.record("pemilik", Some(&boss), p, &format!("Menulis catatan: {text}. Dikerjakan: {}", or(done.join("; "), "tidak ada perubahan")));
            self.store.update(|s| { s.notes.insert(key.into(), Heed { text: text.into(), at: self.now(), reply: h.reply.trim().into(), done, tries: 0 }); });
            Ok(())
        })
    }

    // ------------------------------------------------------------ Dorongan direktur

    /// Direktur menagih target beberapa kali sehari dengan angka yang sebenarnya, tanpa AI.
    pub(super) fn drive(&self, p: Platform) {
        let s = self.s(); let (now, c) = (self.now(), s.channel(p)); let clock = Local::of(now);
        if c.settings.posts_per_day <= 0 || now - c.pushed_at < 4 * HOUR || !(6..23).contains(&clock.hour) { return }
        self.store.update(|s| s.channel_mut(p).pushed_at = now);
        let mine: Vec<&Job> = s.jobs.iter().filter(|j| j.platform == p && j.share_to.is_none()).collect();
        let up = mine.iter().filter(|j| j.stage == Stage::LIVE && Local::of(j.published_at).date() == clock.date()).count() as i64;
        let Some(next) = mine.iter().filter(|j| j.stage.open() && j.stage != Stage::READY).min_by_key(|j| j.slot_at) else { return self.shame(p) };
        let who = self.who(p, next.stage.owner().0); let boss = self.who(p, Role::CHANNEL_HEAD);
        let gain = match c.snapshots.as_slice() { [.., a, b] => format!(", tayangan bertambah {} sejak kemarin", (b.views - a.views).max(0)), _ => String::new() };
        let ask = self.fresh(&["Selesaikan sekarang, jangan tunggu jam tayangnya dekat.", "Saya mau itu maju satu tahap pada putaran ini.", "Jangan berhenti sebelum itu siap tayang.", "Kerjakan dulu itu, yang lain menyusul."]);
        let to = if who.id == boss.id { self.who(p, Role::TREND) } else { who };
        self.say(&boss, &to, format!("Hari ini baru {up} dari {} video tayang{gain}. {} masih di tahap {}. {ask}", c.settings.posts_per_day, capital(&name(next)), next.stage.step()), &self.fresh(&["Siap, saya kebut sekarang.", "Baik, langsung saya kerjakan.", "Oke, ini yang saya dahulukan.", "Dimengerti, tidak saya tunda."]), up < c.settings.posts_per_day);
        self.shame(p)
    }

    /// Dua kali sehari direktur utama mengingatkan jarak ke target uang pemilik.
    fn shame(&self, p: Platform) {
        let s = self.s(); let now = self.now(); let Some(plan) = s.strategy.as_ref().filter(|_| s.company.god_amount > 0) else { return };
        let goal = plan.orders.iter().find(|o| o.platform == p).map_or(0, |o| o.goal); let got = s.earned(now, Some(p));
        if goal <= 0 || got >= goal { return }
        let mine = self.store.update(|s| { let due = now - s.pushed_at >= 12 * HOUR; if due { s.pushed_at = now } due }); if !mine { return }
        let feel = self.fresh(&["Saya malu melaporkan angka ini ke pemilik.", "Saya tidak enak hati menghadap pemilik dengan angka segini.", "Pemilik sudah percaya kepada kita, dan ini belum pantas.", "Targetnya besar, dan sejauh ini kerja kita belum sebanding. Saya malu."]);
        let answer = self.fresh(&["Saya juga malu. Tim saya dorong lagi hari ini.", "Itu tanggung jawab saya. Topiknya saya ambil dari yang sedang naik.", "Dimengerti. Tidak ada slot yang boleh kosong hari ini.", "Saya terima. Yang performanya lemah tidak kami ulang."]);
        self.say(&self.head(Role::DIRECTOR_GENERAL), &self.who(p, Role::CHANNEL_HEAD), format!("{} baru {} dari {} per {}. {feel}", s.called(p), money(got), money(goal), s.company.god_period.label()), &answer, true);
    }
}
