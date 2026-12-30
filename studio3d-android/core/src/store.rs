use crate::base::*;
use crate::model::*;
use crate::roster;
use std::collections::BTreeMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, RwLock};

pub type Clock = Arc<dyn Fn() -> i64 + Send + Sync>;

/// Satu-satunya pemilik state aplikasi. Setiap perubahan langsung ditulis atomik ke disk.
pub struct Store {
    file: PathBuf,
    state: RwLock<Arc<AppState>>,
    write: Mutex<()>,
    working: Mutex<BTreeMap<String, Working>>,
    clock: Clock,
    archive: PathBuf,
    changed: Box<dyn Fn() + Send + Sync>,
}

impl Store {
    pub fn open(file: PathBuf, clock: Clock, changed: Box<dyn Fn() + Send + Sync>) -> Store {
        let mut state = match std::fs::read_to_string(&file) {
            Ok(text) => serde_json::from_str::<AppState>(&text).unwrap_or_else(|_| {
                // Jangan timpa data yang gagal dibaca; simpan salinannya untuk diperiksa.
                let _ = std::fs::copy(&file, file.with_extension("json.rusak"));
                AppState::default()
            }),
            Err(_) => AppState::default(),
        };
        for p in Platform::FIRST { if !state.has(p) { state.channels.push(Channel { platform: p, ..Default::default() }) } }
        // Tampilan 3D yang dipilih sebelum film 2D ada diganti sekali; sesudahnya pilihan pemilik tidak disentuh.
        if !state.filmed { state.filmed = true; for c in &mut state.channels { c.settings.style = Style::default() } }
        let on: Vec<Platform> = state.channels.iter().map(|c| c.platform).collect(); roster::complete(&mut state.staff, &on, clock());
        Store { archive: file.with_file_name("aktivitas.jsonl"), file, state: RwLock::new(Arc::new(state)), write: Mutex::new(()), working: Mutex::default(), clock, changed }
    }

    pub fn now(&self) -> i64 { (self.clock)() }
    pub fn get(&self) -> Arc<AppState> { self.state.read().unwrap().clone() }
    pub fn working(&self) -> BTreeMap<String, Working> { self.working.lock().unwrap().clone() }

    pub fn update<T>(&self, f: impl FnOnce(&mut AppState) -> T) -> T {
        let out = {
            let _one = self.write.lock().unwrap_or_else(|e| e.into_inner());
            let mut next = (*self.get()).clone();
            let out = f(&mut next);
            let tmp = self.file.with_extension("json.tmp");
            if let Some(dir) = self.file.parent() { let _ = std::fs::create_dir_all(dir); }
            let saved = serde_json::to_vec(&next).map_err(|e| e.to_string())
                .and_then(|b| std::fs::write(&tmp, b).and_then(|_| std::fs::rename(&tmp, &self.file)).map_err(|e| e.to_string()));
            // Disk penuh: tetap jalan dari memori, dan pemilik diberi tahu.
            if let Err(e) = saved { next.log.insert(0, LogEntry { at: self.now(), text: format!("Data tidak bisa disimpan: {e}"), is_error: true, ..Default::default() }) }
            *self.state.write().unwrap() = Arc::new(next);
            out
        };
        (self.changed)();
        out
    }

    pub fn log(&self, text: impl Into<String>, by: Option<&Employee>, platform: Option<Platform>, is_error: bool) {
        let text = text.into();
        self.record(if is_error { "kendala" } else { "kerja" }, by, platform, &text);
        let entry = LogEntry { at: self.now(), employee_id: by.map(|e| e.id.clone()), platform: by.and_then(|e| e.platform).or(platform), text, is_error };
        self.update(|s| { s.log.insert(0, entry); s.log.truncate(400) })
    }

    /// Arsip lengkap semua aktivitas, bahan latihan tim. Berkas penuh digeser menjadi satu arsip lama.
    pub fn record(&self, kind: &str, by: Option<&Employee>, platform: Option<Platform>, text: &str) {
        use std::io::Write;
        let line = serde_json::json!({"at": self.now(), "kind": kind, "who": by.map(|e| &e.name), "role": by.map(|e| e.role.name()), "platform": by.and_then(|e| e.platform).or(platform), "text": take(text, 6000)});
        let _one = self.write.lock().unwrap_or_else(|e| e.into_inner());
        if std::fs::metadata(&self.archive).is_ok_and(|m| m.len() > 8_000_000) { let _ = std::fs::rename(&self.archive, self.archive.with_extension("lama.jsonl")); }
        // Gagal menulis arsip tidak boleh menghentikan produksi; state utama melaporkan sendiri bila disk penuh.
        if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open(&self.archive) { let _ = writeln!(f, "{line}"); }
    }

    /// Aktivitas sejak [since], terbaru di belakang.
    pub fn records(&self, since: i64) -> Vec<serde_json::Value> {
        [self.archive.with_extension("lama.jsonl"), self.archive.clone()].iter().filter_map(|f| std::fs::read_to_string(f).ok())
            .flat_map(|t| t.lines().filter_map(|l| serde_json::from_str::<serde_json::Value>(l).ok()).filter(|v| v["at"].long() >= since).collect::<Vec<_>>()).collect()
    }

    /// Menandai karyawan sedang bekerja selama [f], sehingga dashboard menampilkannya langsung.
    pub fn busy<T>(&self, who: &Employee, task: impl Into<String>, f: impl FnOnce() -> Res<T>) -> Res<T> {
        struct Done<'a>(&'a Store, &'a str, String);
        impl Drop for Done<'_> { // Orang yang sama bisa memegang dua video; yang dihapus hanya tugas yang ini.
        fn drop(&mut self) { let mut w = self.0.working.lock().unwrap_or_else(|e| e.into_inner()); if w.get(self.1).is_some_and(|x| x.task == self.2) { w.remove(self.1); } drop(w); (self.0.changed)() } }
        let task = task.into();
        self.working.lock().unwrap().insert(who.id.clone(), Working { task: task.clone(), since: self.now() });
        let _done = Done(self, &who.id, task.clone());
        self.log(task, Some(who), None, false);
        let out = f();
        // Menunggu jatah AI bukan kesalahan karyawannya.
        if !out.as_ref().is_err_and(|e| e.kind == Kind::Paused) { let ok = out.is_ok(); self.update(|s| if let Some(e) = s.staff.iter_mut().find(|e| e.id == who.id) { if ok { e.done += 1 } else { e.faults += 1 } }) }
        out
    }
}
