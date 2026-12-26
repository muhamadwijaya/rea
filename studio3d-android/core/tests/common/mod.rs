#![allow(dead_code)]
use serde_json::Value;
use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use studio::social::Keys;

/// Folder sementara yang dihapus sendiri.
pub struct Dir(pub PathBuf);
impl Dir {
    pub fn new() -> Dir { let d = std::env::temp_dir().join(format!("studio-{}", studio::base::random_hex(8))); std::fs::create_dir_all(&d).unwrap(); Dir(d) }
    pub fn file(&self, name: &str) -> PathBuf { self.0.join(name) }
}
impl Drop for Dir { fn drop(&mut self) { let _ = std::fs::remove_dir_all(&self.0); } }

pub fn keys(pairs: &[(&str, &str)]) -> (Keys, Arc<Mutex<HashMap<String, String>>>) {
    let map = Arc::new(Mutex::new(pairs.iter().map(|(k, v)| (k.to_string(), v.to_string())).collect::<HashMap<_, _>>()));
    let (a, b) = (map.clone(), map.clone());
    (Keys {
        get: Arc::new(move |k| a.lock().unwrap().get(k).cloned()),
        put: Arc::new(move |p| { let mut m = b.lock().unwrap(); for (k, v) in p { match v { Some(v) => { m.insert(k.to_string(), v.clone()); } None => { m.remove(*k); } } } }),
    }, map)
}

#[derive(Clone, Debug)]
pub struct Seen { pub method: String, pub path: String, pub headers: HashMap<String, String>, pub body: String }
impl Seen { pub fn json(&self) -> Value { serde_json::from_str(&self.body).unwrap() } }
pub struct Reply { pub code: u16, pub headers: Vec<(String, String)>, pub body: Vec<u8> }
pub fn ok(body: impl Into<Vec<u8>>) -> Reply { Reply { code: 200, headers: vec![], body: body.into() } }
impl Reply { pub fn code(mut self, c: u16) -> Reply { self.code = c; self } pub fn with(mut self, k: &str, v: String) -> Reply { self.headers.push((k.into(), v)); self } }

/// Server HTTP kecil yang mencatat permintaan yang benar-benar terkirim.
pub struct Server { pub url: String, pub seen: Arc<Mutex<Vec<Seen>>> }
impl Server {
    pub fn new(reply: impl Fn(&str, &Seen) -> Reply + Send + Sync + 'static) -> Server {
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}", l.local_addr().unwrap());
        let seen: Arc<Mutex<Vec<Seen>>> = Default::default();
        let (base, all, reply) = (url.clone(), seen.clone(), Arc::new(reply));
        std::thread::spawn(move || for s in l.incoming().flatten() {
            let (base, all, reply) = (base.clone(), all.clone(), reply.clone());
            std::thread::spawn(move || {
                let mut r = BufReader::new(s.try_clone().unwrap()); let mut line = String::new();
                if r.read_line(&mut line).unwrap_or(0) == 0 { return }
                let mut first = line.split(' '); let (method, path) = (first.next().unwrap().to_string(), first.next().unwrap().to_string());
                let mut headers = HashMap::new();
                loop { let mut h = String::new(); r.read_line(&mut h).unwrap(); let Some((k, v)) = h.trim().split_once(": ") else { break }; headers.insert(k.to_lowercase(), v.to_string()); }
                let mut body = vec![0; headers.get("content-length").map_or(0, |n: &String| n.parse().unwrap())]; r.read_exact(&mut body).unwrap();
                let q = Seen { method, path, headers, body: String::from_utf8_lossy(&body).into() };
                all.lock().unwrap().push(q.clone());
                let a = reply(&base, &q);
                let extra: String = a.headers.iter().map(|(k, v)| format!("{k}: {v}\r\n")).collect();
                let mut s = s; let _ = write!(s, "HTTP/1.1 {} X\r\nContent-Length: {}\r\nConnection: close\r\n{extra}\r\n", a.code, a.body.len()); let _ = s.write_all(&a.body);
            });
        });
        Server { url, seen }
    }
    pub fn all(&self) -> Vec<Seen> { self.seen.lock().unwrap().clone() }
}
