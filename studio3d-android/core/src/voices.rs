//! Suara tiap orang di video: jenis kelamin dan nada 30 suara Gemini, pembagiannya kepada tokoh, dan pemeriksaan rekamannya.
//! Hanya berkas ini yang menentukan suara mana pria dan mana wanita; daftar di ui/VoiceSettings.kt mengikutinya dan dijaga uji.
use crate::audio;
use crate::model::{Age, Hero, Narrator, Sex};
use Sex::{OTOMATIS, PRIA as P, WANITA as W};

/// pitch: nada dasar contoh resminya dalam hertz, rata-rata dua cara ukur. faint: nadanya dekat dengan jenis kelamin lain, jadi dipakai tokoh paling akhir.
pub struct Voice { pub name: &'static str, pub sex: Sex, pub pitch: f32, pub age: Age, pub faint: bool }
const fn v(name: &'static str, sex: Sex, pitch: f32, age: Age, faint: bool) -> Voice { Voice { name, sex, pitch, age, faint } }
/// Jenis kelaminnya menurut daftar Chirp 3 HD Google.
pub const ALL: [Voice; 30] = [
    v("Puck", P, 108.0, Age::REMAJA, false), v("Sadaltager", P, 191.0, Age::DEWASA, true), v("Fenrir", P, 125.0, Age::REMAJA, false), v("Charon", P, 164.0, Age::DEWASA, true), v("Achird", P, 162.0, Age::REMAJA, false), v("Sadachbia", P, 128.0, Age::REMAJA, false),
    v("Zubenelgenubi", P, 152.0, Age::DEWASA, false), v("Umbriel", P, 141.0, Age::DEWASA, false), v("Algieba", P, 100.0, Age::DEWASA, false), v("Iapetus", P, 170.0, Age::DEWASA, true), v("Rasalgethi", P, 152.0, Age::TUA, false), v("Orus", P, 140.0, Age::DEWASA, false),
    v("Alnilam", P, 140.0, Age::DEWASA, false), v("Schedar", P, 120.0, Age::DEWASA, false), v("Enceladus", P, 124.0, Age::DEWASA, true), v("Algenib", P, 93.0, Age::TUA, false),
    v("Leda", W, 177.0, Age::REMAJA, false), v("Zephyr", W, 227.0, Age::REMAJA, false), v("Kore", W, 251.0, Age::DEWASA, false), v("Aoede", W, 180.0, Age::REMAJA, false), v("Sulafat", W, 215.0, Age::DEWASA, false), v("Laomedeia", W, 161.0, Age::REMAJA, true), v("Autonoe", W, 180.0, Age::DEWASA, false),
    v("Callirrhoe", W, 145.0, Age::DEWASA, true), v("Despina", W, 264.0, Age::REMAJA, false), v("Erinome", W, 174.0, Age::DEWASA, false), v("Gacrux", W, 188.0, Age::TUA, false), v("Pulcherrima", W, 169.0, Age::TUA, true), v("Vindemiatrix", W, 164.0, Age::TUA, true), v("Achernar", W, 200.0, Age::DEWASA, false),
];
pub fn of(name: &str) -> Option<&'static Voice> { ALL.iter().find(|x| x.name == name) }
pub fn sex_of(name: &str) -> Sex { of(name).map_or(OTOMATIS, |x| x.sex) }

const MEN: &[&str] = &["laki", "lelaki", "pria", "cowok", "cowo", "pemuda", "bapak", "pak", "ayah", "papa", "kakek", "mbah", "paman", "om", "mas", "bang", "abang", "raja", "pangeran", "putra", "suami", "duda", "ustaz", "male", "man", "boy", "mr", "kumis", "berkumis", "jenggot", "berjenggot", "berjanggut",
    "raka", "budi", "andi", "dimas", "bayu", "arif", "agus", "joko", "rizky", "fajar", "reza", "doni", "eko", "hendra", "rudi", "bima", "galih", "yusuf", "ahmad", "muhammad", "aldi", "iwan", "udin", "arya", "damar"];
const WOMEN: &[&str] = &["perempuan", "wanita", "cewek", "cewe", "gadis", "ibu", "bu", "mama", "bunda", "nenek", "bibi", "bude", "tante", "mbak", "ratu", "putri", "istri", "janda", "ustazah", "hijab", "berhijab", "kerudung", "berkerudung", "jilbab", "berjilbab", "gaun", "bergaun", "female", "woman", "girl", "mrs",
    "sari", "siti", "dewi", "rina", "ani", "ayu", "maya", "lina", "nina", "wati", "sinta", "laras", "intan", "nisa", "aisyah", "fitri", "indah", "mira", "dina", "ratna", "yuni", "melati", "citra", "kirana", "nadia", "rini"];
fn words(t: &str) -> Vec<String> { t.to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).map(String::from).collect() }
/// Jenis kelamin dari nama dan cirinya. Kata yang paling awal yang menentukan, karena ciri bisa menyebut orang lain ("mirip ibu").
pub fn guess(name: &str, look: &str) -> Sex {
    for text in [look, name] { for w in words(text) { if MEN.contains(&w.as_str()) { return P } if WOMEN.contains(&w.as_str()) { return W } } } OTOMATIS
}
/// Umur tokoh: pilihan pemilik atau penulisnya, atau dibaca dari nama dan cirinya.
pub fn age(h: &Hero) -> Age {
    if h.age != Age::OTOMATIS { return h.age }
    let w = words(&format!("{} {}", h.name, h.look)); let has = |all: &[&str]| w.iter().any(|x| all.contains(&x.as_str()));
    // "umur 12 tahun" lebih pasti daripada katanya.
    let years = w.windows(2).find(|x| x[1] == "tahun" || x[1] == "thn").and_then(|x| x[0].parse::<u32>().ok());
    // "anak buah" dan "anak sulung" bukan anak kecil.
    let child = has(&["bocah", "balita", "cilik"]) || w.windows(2).any(|x| ["anak", "gadis", "si"].contains(&x[0].as_str()) && ["kecil", "laki", "perempuan", "sd", "tk"].contains(&x[1].as_str()));
    match years { Some(n) if n < 13 => Age::ANAK, Some(n) if n < 20 => Age::REMAJA, Some(n) if n >= 58 => Age::TUA, Some(_) => Age::DEWASA, None if has(&["kakek", "nenek", "mbah", "tua", "sepuh", "lansia", "beruban", "keriput"]) => Age::TUA, None if child => Age::ANAK, None if has(&["anak", "remaja", "gadis", "pelajar", "siswa", "siswi", "smp", "sma"]) => Age::REMAJA, None => Age::DEWASA }
}
/// Suara yang wajar untuk tokoh ini. Anak laki-laki belum berubah suaranya, jadi dipinjamkan suara tinggi seperti di film animasi.
pub fn suits(sex: Sex, age: Age, voice: &str) -> bool { let s = sex_of(voice); s != OTOMATIS && (sex == OTOMATIS || s == sex || age == Age::ANAK && s == W) }
/// Perawakan dan tempo suara tokoh menurut umurnya, untuk audio::reshape. Tidak ada suara Gemini yang benar-benar anak atau lansia.
pub fn shape(h: &Hero) -> (f32, f32) {
    let Some(v) = of(&h.voice) else { return (1.0, 1.0) };
    match age(h) {
        Age::ANAK => ((if h.sex == P { 255.0 } else { 275.0 } / v.pitch).clamp(1.12, 1.32), 1.02), Age::REMAJA => ((if v.sex == P { 150.0 } else { 232.0 } / v.pitch).clamp(1.03, 1.14), 1.03),
        Age::TUA => (if v.age == Age::TUA { 0.97 } else { 0.92 }, 0.9), _ => (1.0, 1.0),
    }
}

/// Nama yang sama, atau yang satu adalah bagian utuh dari yang lain seperti "Sari" dan "Bu Sari".
fn same(a: &str, b: &str) -> u8 {
    let (a, b) = (words(a), words(b)); if a.is_empty() || b.is_empty() { return 0 } if a == b { return 2 }
    let (few, all) = if a.len() < b.len() { (&a, &b) } else { (&b, &a) }; u8::from(all.windows(few.len()).any(|w| w == few.as_slice()))
}
/// Letak tokoh bernama [name]; None bila tidak ada atau bisa berarti dua orang.
pub fn find(people: &[Hero], name: &str) -> Option<usize> {
    if let Some(i) = people.iter().position(|p| same(&p.name, name) == 2) { return Some(i) }
    let near: Vec<usize> = (0..people.len()).filter(|i| same(&people[*i].name, name) == 1).collect(); (near.len() == 1).then(|| near[0])
}
/// Tokoh buatan AI digabung dengan pilihan pemilik. Nama, ciri, jenis kelamin, dan suara dari pemilik tidak pernah ditimpa.
pub fn merge(own: &[Hero], mut said: Vec<Hero>) -> Vec<Hero> {
    for (i, o) in own.iter().enumerate() {
        let sex = if o.sex == OTOMATIS { sex_of(&o.voice) } else { o.sex };
        match if o.name.trim().is_empty() { Some(i).filter(|i| *i < said.len()) } else { find(&said, &o.name) } {
            Some(k) => { let x = &mut said[k]; if !o.name.trim().is_empty() { x.name = o.name.trim().into() } if !o.look.trim().is_empty() { x.look = o.look.trim().into() } if sex != OTOMATIS { x.sex = sex } if o.age != Age::OTOMATIS { x.age = o.age } x.voice = o.voice.clone() }
            None => said.push(Hero { sex, ..o.clone() }),
        }
    }
    said.retain(|h| !h.name.trim().is_empty()); said
}
/// Memberi tiap tokoh suara sendiri yang sesuai jenis kelamin dan umurnya. [cast]: dua suara pencerita yang tidak boleh dipakai tokoh, lalu suara yang didahulukan. Yang sudah punya suara yang cocok tidak diubah.
pub fn assign(people: &mut [Hero], cast: &[Narrator]) {
    for h in people.iter_mut() { if h.sex == OTOMATIS { h.sex = Some(sex_of(&h.voice)).filter(|s| *s != OTOMATIS).unwrap_or_else(|| guess(&h.name, &h.look)) } h.age = age(h); if !suits(h.sex, h.age, &h.voice) { h.voice.clear() } }
    for i in 0..people.len() {
        // Tokoh yang benar-benar tidak jelas, misalnya robot, mengisi pihak yang lebih sedikit.
        if people[i].sex == OTOMATIS { let n = |s: Sex| people.iter().filter(|p| p.sex == s).count(); people[i].sex = if n(W) < n(P) { W } else { P } }
        if !people[i].voice.is_empty() { continue }
        let taken: Vec<String> = people.iter().map(|p| p.voice.clone()).chain(cast.iter().take(2).map(|n| n.voice.clone())).filter(|v| !v.is_empty()).collect();
        let (sex, age) = (if people[i].age == Age::ANAK { W } else { people[i].sex }, if people[i].age == Age::ANAK { Age::REMAJA } else { people[i].age }); let used = |v: &str| taken.iter().filter(|t| *t == v).count();
        let first = cast.iter().skip(2).filter_map(|n| of(&n.voice)).find(|x| x.sex == sex && age == Age::DEWASA && used(x.name) == 0);
        // Sesudah itu yang nadanya paling jauh dari suara yang sudah dipakai, supaya tiap tokoh mudah dibedakan.
        let far = |x: &Voice| taken.iter().filter_map(|t| of(t)).map(|t| (x.pitch / t.pitch).ln().abs()).fold(9f32, f32::min);
        let pick = first.or_else(|| ALL.iter().filter(|x| x.sex == sex).min_by(|a, b| (used(a.name), a.faint, a.age != age).cmp(&(used(b.name), b.faint, b.age != age)).then(far(b).total_cmp(&far(a)))));
        if let Some(x) = pick { people[i].voice = x.name.into() }
    }
}

/// Nada rekaman masih wajar untuk suara yang diminta. Hanya yang jelas tertukar yang ditolak, karena gaya bicara ikut menaikkan dan menurunkan nada.
pub fn fits(voice: &str, clips: &[Vec<f32>]) -> bool {
    let Some(v) = of(voice) else { return true };
    let wrong = |x: &[f32], slack: f32| audio::pitch(x).is_some_and(|hz| if v.sex == P { hz > (v.pitch * 1.5).clamp(190.0, 225.0) * slack } else { hz < (v.pitch / 1.5).clamp(110.0, 130.0) / slack });
    // Satu baris pendek bisa diteriakkan, jadi batasnya lebih longgar daripada untuk seluruh rekaman.
    !clips.iter().any(|c| wrong(c, 1.2)) && !wrong(&clips.concat(), 1.0)
}
/// Setelan nada suara ponsel supaya mendekati [voice]; [now]: nada suara ponsel yang terukur.
pub fn shift(voice: &str, now: Option<f32>) -> f32 { match (of(voice), now) { (Some(v), Some(hz)) => (v.pitch / hz).clamp(0.55, 1.8), _ => 1.0 } }
