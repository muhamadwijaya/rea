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
        for p in Platform::ALL { if !state.channels.iter().any(|c| c.platform == *p) { state.channels.push(Channel { platform: *p, ..Default::default() }) } }
        roster::complete(&mut state.staff, clock());
        Store { file, state: RwLock::new(Arc::new(state)), write: Mutex::new(()), working: Mutex::default(), clock, changed }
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
        let entry = LogEntry { at: self.now(), employee_id: by.map(|e| e.id.clone()), platform: by.and_then(|e| e.platform).or(platform), text: text.into(), is_error };
        self.update(|s| { s.log.insert(0, entry); s.log.truncate(400) })
    }

    /// Menandai karyawan sedang bekerja selama [f], sehingga dashboard menampilkannya langsung.
    pub fn busy<T>(&self, who: &Employee, task: impl Into<String>, f: impl FnOnce() -> Res<T>) -> Res<T> {
        struct Done<'a>(&'a Store, &'a str);
        impl Drop for Done<'_> { fn drop(&mut self) { self.0.working.lock().unwrap_or_else(|e| e.into_inner()).remove(self.1); (self.0.changed)() } }
        let task = task.into();
        self.working.lock().unwrap().insert(who.id.clone(), Working { task: task.clone(), since: self.now() });
        let _done = Done(self, &who.id);
        self.log(task, Some(who), None, false);
        f()
    }
}
