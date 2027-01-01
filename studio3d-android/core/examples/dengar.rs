//! Membuat contoh suasana film dari katalog musik aslinya, untuk didengar atau diukur di komputer.
//! cargo run --example dengar -- <folder> [SUASANA ...]
use studio::{company::Crew, model::MusicMood};
struct Diam;
impl studio::film::Host for Diam { fn on(&self, _: &str, _: serde_json::Value) -> studio::base::Res<serde_json::Value> { Ok(serde_json::Value::Null) } }
fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect(); let ca = std::env::var("SSL_CERT_FILE").ok().and_then(|f| std::fs::read_to_string(f).ok());
    let app = studio::app::App::open(serde_json::from_value(serde_json::json!({"files": a[0], "ca": ca})).unwrap(), std::sync::Arc::new(Diam)); let all = app.studio.songs(false).all;
    println!("{} lagu", all.len());
    for m in MusicMood::ALL { println!("{}: {} lagu", m.label(), all.iter().filter(|s| s.moods.contains(m)).count()); if a[1..].iter().any(|x| x == m.name()) { println!("  {}", app.studio.try_music("", *m, true).unwrap().display()) } }
    for n in app.store.get().log.iter() { println!("{}", n.text) }
}
