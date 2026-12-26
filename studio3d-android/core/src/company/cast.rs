//! Direktur mengenali timnya yang sebenarnya, menunjuk siapa mengerjakan apa untuk tiap video, dan memohon anggota yang belum ada kepada pemilik.
use super::*;

shape! {
    /// number: nomor anggota di daftar tim. lead: ia yang mengerjakan langkah itu, bukan sekadar memberi masukan.
    Seat { number: i64, step: Step, task: String, lead: bool }
    /// search: 2-4 kata bahasa Inggris untuk mencari orangnya di bursa kerja.
    Ask { title: String, desk: String, why: String, search: String, step: Step }
    Casting { plan: String, seats: Vec<Seat>, #[serde(default)] prayers: Vec<Ask>, #[serde(default)] message: String }
}

/// Pemberi masukan paling banyak per video, supaya jatah AI gratis cukup untuk produksinya.
const HELPERS: usize = 5;
/// Doa yang menunggu jawaban paling banyak per channel; sisanya dipanjatkan setelah pemilik menjawab.
const PRAYERS: usize = 3;
/// Doa yang ditolak tidak diulang selama ini.
const PATIENT: i64 = 14 * DAY;
/// Langkah yang tanpa penanggung jawab videonya tidak bisa jadi.
const MUST: [Step; 6] = [Step::NASKAH, Step::ADEGAN, Step::MUTU, Step::MODEL, Step::RENDER, Step::TAYANG];

fn same(a: &str, b: &str) -> bool { a.trim().to_lowercase() == b.trim().to_lowercase() }
/// Kecocokan orang di bursa kerja dengan yang dicari; nama jabatan lebih menentukan daripada penjelasannya.
fn suits(t: &roster::Talent, want: &str) -> usize {
    let has = |text: &str, w: &str| text.to_lowercase().split(|c: char| !c.is_alphanumeric()).any(|x| x == w);
    want.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| w.len() > 1).map(|w| if has(&t.name, w) || has(&t.id, w) { 3 } else { has(&t.about, w) as usize }).sum()
}

impl Company {
    /// Anggota yang bisa dipakai channel ini: timnya sendiri dan spesialis yang direkrut untuk semua channel.
    pub fn team(&self, p: Platform) -> Vec<Employee> {
        self.s().staff.iter().filter(|e| e.platform == Some(p) || (e.platform.is_none() && e.role == Role::SPECIALIST)).cloned().collect()
    }
    /// Daftar anggota menurut keadaan saat ini: fungsi, keahlian yang dipelajari, rekam jejak, dan bebannya.
    fn roll(&self, p: Platform, team: &[Employee]) -> String {
        let s = self.s();
        joined(team.iter().enumerate(), "\n", |(i, e)| {
            let learned = joined(e.skills.iter().filter_map(|id| s.skills.iter().find(|k| &k.id == id)), ", ", |k| k.title.clone());
            let load = s.jobs.iter().filter(|j| j.platform == p && j.stage.open() && j.crew.iter().any(|d| d.who == e.id && d.done == 0)).count();
            format!("{}. {}, {}{}. Fungsi: {}{} Tugas selesai {}, dikembalikan {}, sedang memegang {load} video.", i + 1, e.name, e.title, if self.now() - e.hired_at < 3 * DAY && e.role == Role::SPECIALIST { " (anggota baru)" } else { "" },
                full_stop(&take(&e.job_desk, 220)), if learned.is_empty() { String::new() } else { format!(" Belajar dari {learned}.") }, e.done, e.faults)
        })
    }

    /// Sutradara mengajukan kebutuhan video, lalu direktur channel menunjuk orang dari tim yang ada dan menyusun urutan kerjanya.
    pub(super) fn cast(&self, job: &Job) -> Res<Job> {
        if !job.crew.is_empty() || job.kind == JobKind::CLIP { return Ok(job.clone()) }
        let p = job.platform; let team = self.team(p);
        let (boss, maker) = (self.who(p, Role::CHANNEL_HEAD), self.who(p, Role::DIRECTOR));
        let about = format!("Ide: {}\nBrief: {}", job.idea.as_ref().map_or("", |i| &i.title), job.brief);
        let made = self.store.busy(&boss, "Menunjuk anggota untuk video ini", || {
            let needs = if self.brain.thrifty() { String::new() } else {
                let a: Advice = self.think(&maker, "Kebutuhan video", &format!("{}\n{about}\nSebelum produksi, sampaikan ke direktur apa yang benar-benar dibutuhkan video ini: benda 3D apa saja, cara kerja atau efek apa yang harus diperagakan, fakta apa yang harus dicek, dan keahlian apa yang menentukan hasilnya. suggestions: 2-4 kebutuhan, masing-masing satu kalimat.", self.context(p)), |a: &Advice| ensure(!a.suggestions.is_empty(), "Kebutuhan kosong"))?;
                a.suggestions.join("; ")
            };
            let s = self.s();
            let past = joined(s.prayers.iter().filter(|x| x.platform == Some(p) && (x.stage == PrayerStage::ASKED || (x.stage == PrayerStage::REFUSED && self.now() - x.answered_at < PATIENT))), "; ", |x| format!("{} ({})", x.title, if x.stage == PrayerStage::ASKED { "masih menunggu jawaban" } else { "ditolak pemilik" }));
            let c: Casting = self.think(&boss, "Pembagian tugas", &format!(
                "{}\n{about}\n{}\nTimmu saat ini berjumlah {} orang:\n{}\n\n\
                 Bentuk tim khusus untuk video ini saja. Baca fungsi tiap orang, lalu tunjuk hanya yang benar-benar dibutuhkan video ini; jangan menyalin susunan yang sama untuk semua video. \
                 seats berurutan sesuai alur kerjanya. step: FAKTA mencari dan mengecek fakta, NASKAH, ADEGAN menyusun adegan 3D, MUTU memeriksa, MODEL membuat benda 3D, RENDER, TAYANG. \
                 Tiap step punya tepat satu lead yang mengerjakannya; anggota lain di step yang sama memberi masukan lebih dulu, paling banyak {HELPERS} orang seluruhnya. Spesialis boleh menjadi lead bila fungsinya memang itu. \
                 task: perintah konkret untuk orang itu di video ini, sebutkan benda, bagian, atau hasil yang harus ia serahkan. plan: 2-3 kalimat arahanmu untuk seluruh tim.\n\
                 prayers: anggota yang dibutuhkan video ini tetapi fungsinya tidak dimiliki siapa pun di daftar, paling banyak satu, dan kosong bila tim sudah cukup. Permohonan ini dikirim kepada pemilik (kami menyebutnya GOD). title jabatannya, desk tugas utamanya, why alasan dari kebutuhan video ini, search kata kunci bahasa Inggris. Jangan memohon lagi: {}.{}",
                self.context(p), if needs.is_empty() { String::new() } else { format!("Kebutuhan menurut {}: {needs}", maker.name) }, team.len(), self.roll(p, &team), or(past, "tidak ada"), hand_over(&self.who(p, Role::WRITER)),
            ), |c: &Casting| { ensure(!c.plan.trim().is_empty(), "Rencana kosong")?; ensure(c.seats.iter().any(|x| x.number >= 1 && x.number as usize <= team.len()), "Belum ada yang ditunjuk") })?;
            Ok((needs, c))
        });
        let (needs, c) = match made {
            Ok(x) => x,
            Err(x) if x.kind == Kind::Paused => return Err(x),
            // Videonya tetap jalan dengan penanggung jawab tiap jabatan dan spesialis bergiliran.
            Err(x) => { self.store.log(format!("Penunjukan tim untuk {} gagal, dipakai penanggung jawab tiap jabatan: {x}", name(job)), Some(&boss), None, true); (String::new(), Casting { plan: String::new(), seats: vec![], prayers: vec![], message: String::new() }) }
        };
        let crew = self.seats(job, &team, &c.seats);
        self.store.update(|s| if let Some(j) = s.job_mut(&job.id) { j.crew = crew.clone(); j.plan = take(c.plan.trim(), 600) });
        if !c.plan.trim().is_empty() {
            self.store.log(format!("Tim untuk {}, {} dari {} anggota: {}", name(job), people(&crew), team.len(), flow(&crew)), Some(&boss), None, false);
            if !needs.is_empty() { self.converse(&maker, &boss, vec![format!("Untuk {} kita butuh: {needs}", name(job)), c.plan.clone()], "", false) }
            for d in crew.iter().filter(|d| !d.lead || !matches!(d.step, Step::RENDER | Step::TAYANG)) { if let Some(e) = team.iter().find(|e| e.id == d.who) { self.say(&boss, e, &d.task, "", false) } }
        }
        for a in c.prayers.iter().take(1) { self.pray(p, &boss, &job.id, a) }
        self.s().job(&job.id).cloned().ok_or_else(|| fail("Pekerjaan sudah dihapus"))
    }

    /// Merapikan penunjukan: satu penanggung jawab per langkah, tanpa orang kembar, dan langkah wajib selalu terisi.
    fn seats(&self, job: &Job, team: &[Employee], picks: &[Seat]) -> Vec<Duty> {
        let duty = |e: &Employee, step, task: &str, lead| Duty { who: e.id.clone(), name: e.name.clone(), title: e.title.clone(), step, task: take(task.trim(), 400), lead, ..Default::default() };
        let mut all: Vec<Duty> = vec![];
        for x in picks {
            let Some(e) = (x.number as usize).checked_sub(1).and_then(|i| team.get(i)) else { continue };
            // Masukan soal fakta dipakai penulis, jadi disampaikan saat naskahnya disusun.
            let x = &if x.step == Step::FAKTA && !x.lead { Seat { step: Step::NASKAH, ..x.clone() } } else { x.clone() };
            // Render dan unggah dikerjakan mesin di ponsel, jadi penanggung jawabnya selalu jabatan aslinya.
            let machine = matches!(x.step, Step::RENDER | Step::TAYANG); if machine && e.role != x.step.core() { continue }
            if all.iter().any(|d| d.who == e.id && d.step == x.step) { continue }
            let lead = x.lead && !all.iter().any(|d| d.step == x.step && d.lead);
            if !lead && (machine || all.iter().filter(|d| !d.lead).count() >= HELPERS) { continue }
            all.push(duty(e, x.step, &x.task, lead))
        }
        if picks.is_empty() { for e in self.advisors(job) { all.push(duty(&e, Step::NASKAH, "Beri masukan untuk naskah dan visualnya dari keahlianmu.", false)) } }
        let mut must = MUST.to_vec(); if !job.topic.trim().is_empty() && job.product_id.is_none() { must.push(Step::FAKTA) }
        for step in must {
            if all.iter().any(|d| d.step == step && d.lead) { continue }
            let e = self.who(job.platform, step.core());
            match all.iter_mut().find(|d| d.step == step && d.who == e.id) { Some(d) => d.lead = true, None => all.push(duty(&e, step, &e.job_desk, true)) }
        }
        // Di satu langkah, yang memberi masukan bekerja sebelum penanggung jawabnya; urutan pilihan direktur dipertahankan.
        all.sort_by_key(|d| (d.step, d.lead)); all
    }

    /// Penanggung jawab satu langkah; jabatan aslinya bila videonya dari versi lama atau orangnya sudah keluar.
    pub(super) fn doer(&self, job: &Job, step: Step) -> Employee {
        let s = self.s();
        job.crew.iter().find(|d| d.step == step && d.lead).and_then(|d| s.staff.iter().find(|e| e.id == d.who)).cloned().unwrap_or_else(|| self.who(job.platform, step.core()))
    }
    /// Arahan direktur untuk penanggung jawab langkah ini, setelah anggota lain di langkah yang sama memberi masukan. Tiap orang membaca masukan sebelumnya.
    pub(super) fn direction(&self, job: &Job, step: Step) -> Res<String> {
        let s = self.s(); let lead = self.doer(job, step);
        let mut heard: Vec<String> = vec![];
        for (i, d) in job.crew.iter().enumerate().filter(|(_, d)| d.step == step && !d.lead) {
            let Some(e) = s.staff.iter().find(|e| e.id == d.who) else { continue };
            if !d.note.is_empty() { heard.push(format!("{} ({}): {}", e.name, e.title, d.note)); continue }
            // Saat Claude menggantikan, sudut pandangnya cukup disebut; rapat terpisah memboroskan token.
            if self.brain.thrifty() { heard.push(format!("Terapkan sudut pandang {}: {}", e.title, d.task)); continue }
            let work = joined(job.script.iter().flat_map(|x| &x.lines), "\n", |l| format!("- {l}"));
            let a = self.store.busy(e, format!("Memberi masukan {}", step.label()), || self.think::<Advice>(e, &format!("Masukan {}", step.label()), &format!(
                "{}\nBrief: {}\nRencana direktur: {}\nPerintah direktur untukmu: {}\n{}{}Beri maksimal 3 saran konkret yang langsung bisa dipakai {} ({}).", self.context(job.platform), job.brief, job.plan, d.task,
                if work.is_empty() { String::new() } else { format!("Naskahnya:\n{work}\n") }, if heard.is_empty() { String::new() } else { format!("Masukan rekan sebelumnya, lengkapi dan jangan diulang:\n{}\n", bullets(&heard)) }, lead.name, lead.title,
            ), |_| Ok(())))?;
            let note = take(&a.suggestions.join("; "), 700);
            if let Some(x) = a.suggestions.first() { self.say(e, &lead, x, "", false) }
            let at = self.now();
            self.store.update(|s| if let Some(d) = s.job_mut(&job.id).and_then(|j| j.crew.get_mut(i)) { d.note = note.clone(); d.done = at });
            if !note.is_empty() { heard.push(format!("{} ({}): {note}", e.name, e.title)) }
        }
        let mut t = String::new();
        if !job.plan.is_empty() { t += &format!("Rencana direktur untuk video ini: {}\n", job.plan) }
        if let Some(d) = job.crew.iter().find(|d| d.step == step && d.lead && !job.plan.is_empty()) { t += &format!("Perintah direktur untukmu: {}\n", d.task) }
        if !heard.is_empty() { t += &format!("Masukan rekan satu proyek, pakai yang cocok:\n{}\n", bullets(&heard)) }
        Ok(t)
    }
    pub(super) fn finish(&self, id: &str, step: Step) {
        let at = self.now();
        self.store.update(|s| if let Some(j) = s.job_mut(id) { for d in j.crew.iter_mut().filter(|d| d.step == step && d.lead) { d.done = at } });
    }

    // ------------------------------------------------------------ Anggota baru dan doa direktur

    /// Direktur langsung tahu ada anggota baru; video yang naskahnya belum ditulis disusun ulang timnya.
    pub(super) fn welcome(&self, new: &Employee) {
        for p in Platform::ALL.iter().filter(|p| new.platform.is_none_or(|x| x == **p)) {
            let boss = self.who(*p, Role::CHANNEL_HEAD); let team = self.team(*p);
            self.store.update(|s| for j in s.jobs.iter_mut().filter(|j| j.platform == *p && j.stage.open() && j.script.is_none()) { j.crew.clear(); j.plan.clear() });
            let extra = joined(team.iter().filter(|e| e.role == Role::SPECIALIST), ", ", |e| format!("{} ({})", e.name, e.title));
            self.store.log(format!("Mencatat anggota baru {}, {}. Tim sekarang {} orang, spesialisnya: {extra}", new.name, new.title, team.len()), Some(&boss), None, false);
            self.converse(&boss, new, vec![format!("Selamat datang {}. Kamu anggota ke-{} tim {}. Tugasmu: {}", new.name, team.len(), p.label(), take(&new.job_desk, 110)), self.fresh(&["Siap. Tunjuk saya kalau videonya butuh keahlian ini.", "Terima kasih, saya pelajari dulu arah channel kita.", "Siap bekerja. Video mana yang paling butuh bantuan?"])], "", false);
        }
    }

    /// Mencatat permohonan anggota kepada pemilik. Yang sudah ada orangnya, sedang menunggu, atau baru ditolak tidak diulang.
    pub(super) fn pray(&self, p: Platform, boss: &Employee, job: &str, a: &Ask) {
        let title = take(a.title.trim(), 60); if title.is_empty() || a.why.trim().is_empty() { return }
        let team = self.team(p); let s = self.s();
        let found = talent(a.search.trim()).or_else(|| roster::agency().iter().map(|t| (suits(t, &a.search), t)).filter(|x| x.0 >= 3).max_by_key(|x| x.0).map(|x| x.1));
        if team.iter().any(|e| same(&e.title, &title) || found.is_some_and(|t| e.role == Role::SPECIALIST && e.skill == t.id)) { return }
        let mine: Vec<&Prayer> = s.prayers.iter().filter(|x| x.platform == Some(p)).collect();
        let alike = |x: &Prayer| same(&x.title, &title) || (!x.talent.is_empty() && found.is_some_and(|t| t.id == x.talent));
        if mine.iter().any(|x| alike(x) && (x.stage == PrayerStage::ASKED || (x.stage == PrayerStage::REFUSED && self.now() - x.answered_at < PATIENT))) || mine.iter().filter(|x| x.stage == PrayerStage::ASKED).count() >= PRAYERS { return }
        let new = Prayer { id: random_hex(8), at: self.now(), platform: Some(p), by: boss.id.clone(), title: title.clone(), desk: take(a.desk.trim(), 400), why: take(a.why.trim(), 400), step: a.step, talent: found.map(|t| t.id.clone()).unwrap_or_default(), job: job.into(), ..Default::default() };
        self.store.update(|s| { s.prayers.insert(0, new); s.prayers.truncate(60) });
        self.store.log(format!("Berdoa kepada GOD memohon anggota {title}: {}", a.why.trim()), Some(boss), None, false);
        self.crew.notify(&format!("Doa {} untuk GOD", boss.name), &format!("Tim {} butuh {title}. {}", p.label(), a.why.trim()));
    }

    /// Jawaban pemilik. Yang dikabulkan langsung direkrut dan masuk ke video yang membutuhkannya selama langkahnya belum lewat.
    pub fn answer(&self, id: &str, yes: bool, note: &str) -> Res<()> {
        let Some(x) = self.s().prayers.iter().find(|x| x.id == id && x.stage == PrayerStage::ASKED).cloned() else { return Err(fail("Doa ini sudah dijawab")) };
        let p = x.platform.unwrap_or_default(); let boss = self.who(p, Role::CHANNEL_HEAD); let now = self.now(); let note = take(note.trim(), 300);
        self.store.record("pemilik", None, Some(p), &format!("{} doa {}: {}. {note}", if yes { "Mengabulkan" } else { "Menolak" }, boss.name, x.title));
        let new = self.store.update(|s| {
            let mut new = None;
            if yes {
                let because = format!("Direkrut pemilik atas doa {}: {}", boss.name, x.why);
                let mut e = match talent(&x.talent) { Some(t) => roster::recruit(&s.staff, t, Some(p), &because, now), None => roster::invent(&s.staff, Some(p), &because, now) };
                e.title = x.title.clone(); if !x.desk.is_empty() { e.job_desk = x.desk.clone() }
                if !note.is_empty() { e.job_desk = format!("{} Pesan pemilik: {note}", full_stop(&e.job_desk)) }
                s.staff.push(e.clone()); new = Some(e);
            }
            if let Some(y) = s.prayers.iter_mut().find(|y| y.id == id) { y.stage = if yes { PrayerStage::GRANTED } else { PrayerStage::REFUSED }; y.answered_at = now; y.answer = note.clone(); y.name = new.as_ref().map(|e| e.name.clone()).unwrap_or_default() }
            new
        });
        let Some(e) = new else { self.store.log(format!("Doa memohon {} belum dikabulkan. {note}", x.title), Some(&boss), None, false); return Ok(()) };
        self.store.log(format!("Doa dikabulkan. {} bergabung sebagai {}", e.name, e.title), Some(&e), None, false);
        self.welcome(&e);
        // Video yang memintanya sudah punya naskah: ia masuk sebagai pemberi masukan di langkah yang belum dikerjakan.
        self.store.update(|s| if let Some(j) = s.job_mut(&x.job).filter(|j| !j.crew.is_empty() && !matches!(x.step, Step::RENDER | Step::TAYANG)) {
            if let Some(i) = j.crew.iter().position(|d| d.step == x.step && d.lead && d.done == 0) { j.crew.insert(i, Duty { who: e.id.clone(), name: e.name.clone(), title: e.title.clone(), step: x.step, task: x.why.clone(), ..Default::default() }) }
        });
        Ok(())
    }
}

fn people(crew: &[Duty]) -> usize { crew.iter().map(|d| &d.who).collect::<std::collections::BTreeSet<_>>().len() }
/// Alur kerja satu video dalam satu kalimat.
fn flow(crew: &[Duty]) -> String {
    let mut steps: Vec<Step> = crew.iter().map(|d| d.step).collect(); steps.dedup();
    joined(steps, " → ", |s| format!("{} ({})", s.label(), joined(crew.iter().filter(|d| d.step == s), ", ", |d| d.name.clone())))
}
