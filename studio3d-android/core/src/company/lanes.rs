//! Jalur produksi yang berjalan bersamaan: menulis, menggambar, merender, dan mengunggah. Yang sudah jadi tidak menunggu yang belum.
use super::*;
use std::time::Duration;

#[derive(Clone, Copy, PartialEq)]
enum Lane { Write, Draw, Render, Ship }
/// Jalur, untuk film panjang atau bukan, dan banyaknya tangan. Film panjang punya tangan sendiri di tiap tahap, jadi video pendek tidak pernah mengantre di belakangnya.
const LANES: [(Lane, bool, usize); 7] = [(Lane::Write, false, 3), (Lane::Write, true, 1), (Lane::Draw, false, 1), (Lane::Draw, true, 1), (Lane::Render, false, 1), (Lane::Render, true, 1), (Lane::Ship, false, 2)];
fn long(j: &Job) -> bool { j.kind == JobKind::LONG }
impl Lane {
    fn of(j: &Job) -> Option<(Lane, bool)> { Some(match j.stage {
        // Mencari film atau cerita panjang bisa lama, jadi tidak dikerjakan di meja pemilih ide video pendek.
        Stage::IDEA if long(j) => (Lane::Write, true),
        Stage::SCRIPT | Stage::STORYBOARD | Stage::QC => (Lane::Write, long(j)), Stage::MODEL => (Lane::Draw, long(j)), Stage::RENDER => (Lane::Render, long(j)), Stage::READY => (Lane::Ship, false), _ => return None,
    }) }
}
/// Dilepas walau pekerjaannya panik, supaya jalur lain tidak menunggu selamanya.
struct Count<'a>(&'a AtomicUsize);
impl Drop for Count<'_> { fn drop(&mut self) { self.0.fetch_sub(1, Ordering::SeqCst); } }
struct Bell<'a>(&'a AtomicBool);
impl Drop for Bell<'_> { fn drop(&mut self) { self.0.store(true, Ordering::SeqCst) } }

impl Company {
    /// Menjalankan [office] sambil semua jalur bekerja, lalu menunggu sampai tidak ada lagi yang bisa dimajukan pada putaran ini.
    pub(super) fn with_lanes(&self, office: impl FnOnce()) {
        self.rested.lock().unwrap_or_else(|e| e.into_inner()).clear();
        let (stop, busy) = (AtomicBool::new(false), AtomicUsize::new(0)); let (stop, busy) = (&stop, &busy);
        std::thread::scope(|t| {
            let _end = Bell(stop);
            for (lane, long, hands) in LANES { for _ in 0..hands { t.spawn(move || self.lane((lane, long), stop, busy)); } }
            office();
            while self.alive() {
                let idle = busy.load(Ordering::SeqCst) == 0; let s = self.s();
                // Pesanan baru dan topik yang diganti di tengah putaran tidak menunggu putaran berikutnya.
                let fresh: Vec<Platform> = self.open_offices().into_iter().filter(|p| s.jobs.iter().any(|j| j.platform == *p && self.wants_idea(j))).collect();
                if !fresh.is_empty() { for p in fresh { self.pick_ideas(p) } continue }
                if idle && !s.jobs.iter().any(|j| self.movable(&s, j)) { break }
                std::thread::sleep(Duration::from_millis(30));
            }
        })
    }

    fn lane(&self, lane: (Lane, bool), stop: &AtomicBool, busy: &AtomicUsize) {
        while self.alive() {
            busy.fetch_add(1, Ordering::SeqCst); let count = Count(busy);
            if let Some(j) = self.take_next(lane) {
                self.guarded(Some(j.platform), || self.step(&j));
                let mut held = self.held.lock().unwrap_or_else(|e| e.into_inner()); held.remove(&j.id); if lane.0 == Lane::Ship { held.remove(&j.platform.name()); }
                continue
            }
            drop(count);
            if stop.load(Ordering::SeqCst) { return }
            std::thread::sleep(Duration::from_millis(30));
        }
    }
    /// Satu langkah. Yang tidak maju (gagal, menunggu jatah) baru dicoba lagi pada putaran berikutnya.
    fn step(&self, j: &Job) -> Res<()> {
        let (paid, free) = crate::base::meter::read(); let done = self.advance(&j.id);
        // Yang gagal pun memakai token, jadi selalu dicatat.
        let (now_paid, now_free) = crate::base::meter::read(); if (now_paid, now_free) != (paid, free) { self.store.update(|s| if let Some(x) = s.job_mut(&j.id) { x.tokens += now_paid - paid; x.free_tokens += now_free - free }) }
        // Video panjang maju sebagian demi sebagian di tahap yang sama.
        let size = |j: &Job| j.tale.as_ref().map_or(0, Tale::progress);
        if self.s().job(&j.id).is_some_and(|x| x.stage == j.stage && size(x) <= size(j)) { self.rested.lock().unwrap_or_else(|e| e.into_inner()).insert(j.id.clone()); }
        done
    }
    fn take_next(&self, lane: (Lane, bool)) -> Option<Job> {
        let mut held = self.held.lock().unwrap_or_else(|e| e.into_inner()); let s = self.s();
        // Satu akun mengunggah satu video dalam satu waktu; akun lain tidak ikut menunggu.
        let j = s.jobs.iter().filter(|j| Lane::of(j) == Some(lane) && !held.contains(&j.id) && (lane.0 != Lane::Ship || !held.contains(&j.platform.name())) && self.movable(&s, j)).min_by_key(|j| (!j.again, j.slot_at))?.clone();
        held.insert(j.id.clone());
        if lane.0 == Lane::Ship { held.insert(j.platform.name()); if self.tardy(&s, &j) { self.rested.lock().unwrap_or_else(|e| e.into_inner()).insert(format!("terlambat {}", j.platform.name())); } }
        Some(j)
    }
    fn is_rested(&self, id: &str) -> bool { self.rested.lock().unwrap_or_else(|e| e.into_inner()).contains(id) }
    fn movable(&self, s: &AppState, j: &Job) -> bool {
        let Some((lane, _)) = Lane::of(j) else { return false }; if self.is_rested(&j.id) || !self.may(Some(j.platform)) || self.idle_saga(s, j) { return false }
        match lane {
            // Jatah AI habis: tunda tahap yang butuh berpikir, tetapi render dan penayangan tetap jalan.
            Lane::Write => self.brain.available(),
            Lane::Draw | Lane::Render => true,
            // Video jadi menunggu sampai akunnya terhubung, bukan dianggap gagal.
            Lane::Ship => self.due(s, j) && (self.drafts(j.platform) || self.by_app(j.platform) || self.social(j.platform).connected()),
        }
    }
    fn wants_idea(&self, j: &Job) -> bool { j.stage == Stage::IDEA && !long(j) && !self.is_rested(&j.id) && self.may(Some(j.platform)) && self.brain.available() }
    /// Topik dipilih satu per satu di tiap channel, supaya dua video tidak mengambil ide yang sama.
    pub(super) fn pick_ideas(&self, p: Platform) {
        loop {
            let s = self.s(); let Some(j) = s.jobs.iter().filter(|j| j.platform == p && self.wants_idea(j)).min_by_key(|j| j.slot_at).cloned() else { return };
            self.guarded(Some(p), || self.step(&j));
            // Langkah yang tidak sempat dijalankan karena kantornya mati tidak diulang terus.
            if self.s().job(&j.id).is_some_and(|x| x.stage == Stage::IDEA) { self.rested.lock().unwrap_or_else(|e| e.into_inner()).insert(j.id.clone()); }
        }
    }

    /// Sudah lewat jauh dari jadwalnya, misalnya karena akunnya baru dihubungkan.
    fn tardy(&self, s: &AppState, j: &Job) -> bool { !j.again && !self.at_once(s, j) && j.slot_at < self.now() - HOUR }
    /// Boleh tayang tanpa menunggu slotnya: pemilik memilih langsung tayang dan target hari ini belum penuh.
    fn at_once(&self, s: &AppState, j: &Job) -> bool {
        let c = s.channel(j.platform); if !c.settings.instant || self.now() < c.held_until { return false }
        let today = Local::of(self.now()).date(); let up = s.jobs.iter().filter(|x| x.platform == j.platform && x.kind != JobKind::LONG && x.stage == Stage::LIVE && Local::of(x.published_at).date() == today).count() as i64;
        j.kind == JobKind::LONG || c.settings.posts_per_day <= 0 || up < c.settings.posts_per_day
    }
    /// Detak datang tiap 15 menit, jadi slot yang sebentar lagi ikut diambil. Tumpukan yang terlambat tayang satu per putaran.
    fn due(&self, s: &AppState, j: &Job) -> bool {
        j.again || self.at_once(s, j) || j.slot_at - self.now() <= 7 * MINUTE && !(self.tardy(s, j) && self.is_rested(&format!("terlambat {}", j.platform.name())))
    }
}
