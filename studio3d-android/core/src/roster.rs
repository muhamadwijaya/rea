//! Karyawan inti tiap tim, dan bursa kerja berisi ratusan spesialis dari The Agency.
use crate::base::*;
use crate::model::*;
use serde::{Deserialize, Serialize};
use std::sync::OnceLock;

#[derive(Debug, Serialize, Deserialize)]
pub struct Talent { pub id: String, pub name: String, pub division: String, pub about: String, #[serde(skip_serializing)] pub guide: String }
#[derive(Deserialize)]
struct Agency { agents: Vec<Talent> }

/// Katalog The Agency (MIT, github.com/msitarzewski/agency-agents), disarikan oleh tools/agency.py.
pub fn agency() -> &'static [Talent] {
    static ALL: OnceLock<Vec<Talent>> = OnceLock::new();
    ALL.get_or_init(|| serde_json::from_str::<Agency>(include_str!("../data/agency.json")).expect("katalog agensi utuh").agents)
}
pub fn talent(id: &str) -> Option<&'static Talent> { agency().iter().find(|t| t.id == id) }

fn skill(p: Option<Platform>, r: Role) -> &'static str {
    match (r, p) {
        (Role::DIRECTOR_GENERAL, _) => "specialized-chief-of-staff",
        (Role::CLIPPER, _) => "marketing-short-video-editing-coach",
        (Role::AFFILIATE, _) => "paid-media-creative-strategist",
        (Role::REBUILDER, _) => "marketing-growth-hacker",
        (Role::SCOUT, _) => "technical-artist",
        (Role::CHANNEL_HEAD, Some(Platform { media: Media::YOUTUBE, .. })) => "marketing-video-optimization-specialist",
        (Role::CHANNEL_HEAD, Some(Platform { media: Media::TIKTOK, .. })) => "marketing-tiktok-strategist",
        (Role::CHANNEL_HEAD, Some(Platform { media: Media::INSTAGRAM, .. })) => "marketing-instagram-curator",
        (Role::CHANNEL_HEAD, _) => "marketing-social-media-strategist",
        (Role::TREND, _) => "product-trend-researcher",
        (Role::TIMING, _) => "project-management-experiment-tracker",
        (Role::WRITER, _) => "marketing-content-creator",
        (Role::DIRECTOR, _) => "design-visual-storyteller",
        (Role::QC, _) => "testing-reality-checker",
        (Role::ANALYST, _) => "support-analytics-reporter",
        (Role::MODELER, _) => "technical-artist",
        _ => "",
    }
}

/// Arah tiap tim, supaya empat channel tidak menjadi salinan satu sama lain.
pub fn direction(p: Platform) -> &'static str {
    match p.media {
        Media::YOUTUBE => "penjelasan yang dicari orang: satu pertanyaan jelas, jawaban tuntas, judul yang mudah ditemukan di pencarian, dan akhir yang menyambung ke awal supaya ditonton ulang.",
        Media::TIKTOK => "ikut percakapan yang sedang ramai: kejutan di detik pertama, tempo cepat, humor, dan ajakan membalas lewat komentar.",
        Media::INSTAGRAM => "indah dan layak dibagikan: visual paling rapi, satu gagasan yang enak disimpan atau dikirim ke teman, teks sedikit.",
        Media::FACEBOOK => "hangat untuk keluarga dan penonton lebih dewasa: hal sehari-hari yang berguna, tempo lebih tenang, dan pertanyaan yang memancing cerita pengalaman.",
    }
}

const NAMES: [[&str; 10]; 4] = [
    ["Raka", "Sinta", "Bimo", "Laras", "Damar", "Wulan", "Jaya", "Putri", "Galih", "Seno"],
    ["Nadia", "Fajar", "Kirana", "Reza", "Ayu", "Tegar", "Mira", "Bagas", "Citra", "Aldo"],
    ["Amara", "Dimas", "Lintang", "Yoga", "Sekar", "Ilham", "Tiara", "Arga", "Melati", "Nares"],
    ["Bayu", "Ratna", "Surya", "Indah", "Krisna", "Dewi", "Panji", "Kartika", "Hendra", "Joko"],
];
const TEAM: [(Role, &str); 10] = [
    (Role::CHANNEL_HEAD, "Memimpin tim channel mencapai bagian target uang dari pemilik: memilih ide yang paling menghasilkan, menulis brief produksi, dan menjaga arah channel."),
    (Role::TREND, "Memantau tren, topik panas, dan format yang sedang naik, lalu mengubahnya jadi ide video animasi pendek yang orisinal."),
    (Role::TIMING, "Meriset jam ramai penonton per hari dan menggabungkannya dengan performa nyata channel untuk menentukan jadwal tayang."),
    (Role::WRITER, "Menulis hook 2 detik pertama, naskah narasi, judul, caption, dan hashtag."),
    (Role::DIRECTOR, "Menerjemahkan tiap kalimat naskah jadi adegan yang memperlihatkan benda yang sedang dijelaskan, lengkap dengan gerak, partikel, dan kameranya."),
    (Role::QC, "Memeriksa fakta, kejelasan, dan kecocokan gambar sebelum video dirender, lalu langsung membetulkan yang salah."),
    (Role::RENDER, "Merender adegan, suara, musik, dan teks menjadi video di ponsel ini, dengan ukuran pilihan pemilik."),
    (Role::PUBLISHER, "Mengunggah video tepat pada slotnya dan memastikan statusnya tayang."),
    (Role::ANALYST, "Membaca angka performa, memperbarui playbook, dan mengusulkan perekrutan spesialis saat tren berubah."),
    (Role::MODELER, "Membuat gambar benda khusus tiap video, 2D atau 3D menurut tampilan channelnya, lalu menyerahkannya ke Teknisi Render."),
];

/// Tim gudang 3D melayani semua channel. Pembuat model bertanya ke sini dulu sebelum membuat apa pun.
const SCOUTS: [(&str, &str, &str, &str); 3] = [
    ("scout", "Kala", "Kepala Gudang 3D", "Menjawab permintaan benda dari pembuat model: mencari di gudang, memilih yang paling mirip dengan naskah, dan hanya bila benar-benar tidak ada mengizinkan modelnya dibuat dari nol."),
    ("scout-hunter", "Elang", "Pemburu Aset GitHub", "Mencari repositori model 3D gratis berlisensi bebas di GitHub setiap hari, dan mencari khusus saat ada benda yang belum dimiliki gudang."),
    ("scout-keeper", "Tara", "Pustakawan Aset 3D", "Mendaftar isi tiap repositori, memperbaruinya tiap minggu, dan menyimpan model yang sudah pernah dipakai supaya bisa dipakai lagi."),
];

fn person(id: String, platform: Option<Platform>, role: Role, name: &str, desk: &str, now: i64) -> Employee {
    Employee { id, platform, role, name: name.into(), title: role.label().into(), job_desk: desk.into(), hired_at: now, skill: skill(platform, role).into(), ..Default::default() }
}

pub fn initial(on: &[Platform], now: i64) -> Vec<Employee> {
    let mut all = vec![
        person("ceo".into(), None, Role::DIRECTOR_GENERAL, "Ibu Maharani", "Memimpin para direktur channel mencapai target uang pemilik, mencari ide yang menghasilkan, melatih tim, dan menulis resume harian.", now),
        person("clipper".into(), None, Role::CLIPPER, "Rangga", "Mendengarkan video panjang, memilih momen paling kuat, lalu memotongnya jadi klip vertikal berteks.", now),
        person("affiliate".into(), None, Role::AFFILIATE, "Vina", "Menyusun sudut jual yang jujur untuk produk afiliasi dan membagi videonya ke tiap platform.", now),
        person("rebuilder".into(), None, Role::REBUILDER, "Bastian", "Membedah tautan afiliasi yang tidak laku: mencari siapa pembeli sebenarnya, mengganti sudut cerita dan channel tujuannya, lalu menyerahkannya lagi ke tim.", now),
    ];
    for (id, name, title, desk) in SCOUTS { all.push(Employee { title: title.into(), ..person(id.into(), None, Role::SCOUT, name, desk, now) }) }
    for (i, p) in on.iter().enumerate() {
        // Empat tim pertama memakai nama tetap; tim channel tambahan bergiliran dari daftar yang sama dengan nama belakang channelnya.
        let first = Platform::FIRST.iter().position(|x| x == p); let names = NAMES[first.unwrap_or(i % 4)];
        for ((role, desk), name) in TEAM.iter().zip(names) { all.push(person(format!("{}-{}", p.name(), role.name()), Some(*p), *role, &if first.is_some() { name.to_string() } else { format!("{name} {}", p.number) }, desk, now)) }
    }
    all
}

/// Job desk bawaan sampai versi 3.1.
const BEFORE: [&str; 5] = [
    "Memilih ide terbaik dari meja riset, menulis brief produksi, dan menjaga arah channel sesuai niche dan playbook.",
    "Menerjemahkan naskah jadi adegan: latar, gerak maskot, ekspresi, kamera, dan properti.",
    "Memeriksa fakta, hak cipta, aturan platform, dan daya tarik hook sebelum video dirender. Berhak menolak.",
    "Memimpin keempat direktur channel mencapai target uang pemilik, mencari ide yang menghasilkan, melatih tim, dan menulis resume harian.",
    "Mengawasi keempat tim, membandingkan hasil antar channel, dan menulis resume harian untuk pemilik.",
];

/// Menambah karyawan inti dan keahlian yang belum ada pada data versi lama, tanpa mengubah yang sudah disunting pemilik.
pub fn complete(staff: &mut Vec<Employee>, on: &[Platform], now: i64) {
    for new in initial(on, now) {
        match staff.iter_mut().find(|e| e.id == new.id) {
            None => staff.push(new),
            Some(old) => {
                if old.skill.is_empty() { old.skill = new.skill }
                // Jabatan dan job desk bawaan mengikuti versi terbaru; yang ditulis ulang pemilik dibiarkan.
                old.title = new.title;
                if BEFORE.contains(&old.job_desk.as_str()) { old.job_desk = new.job_desk }
            }
        }
    }
}

const POOL: [&str; 40] = ["Rara", "Gilang", "Maya", "Rendra", "Salsa", "Bima", "Kinan", "Oka", "Tari", "Yudha", "Nisa", "Ezra", "Wira", "Alya", "Danu", "Mega", "Rizal", "Ghea", "Tama", "Laila", "Hanif", "Dara", "Bagus", "Intan",
    "Satria", "Kemala", "Pandu", "Anggun", "Rafi", "Safira", "Guntur", "Vania", "Elang", "Naura", "Teguh", "Zahra", "Arya", "Kania", "Bram", "Sari"];
fn free_name(staff: &[Employee], than: &str) -> String { POOL.iter().find(|n| **n != than && !staff.iter().any(|e| e.name == **n)).map(|n| n.to_string()).unwrap_or_else(|| format!("Staf {}", staff.len() + 1)) }

/// Orang baru di kursi yang sama, dengan job desk dan keahlian resmi jabatannya.
pub fn replace(staff: &[Employee], old: &Employee, now: i64) -> Employee {
    let seat = initial(old.platform.as_slice(), now).into_iter().find(|e| e.id == old.id).unwrap_or_else(|| old.clone());
    Employee { name: free_name(staff, &old.name), hired_because: format!("Menggantikan {} yang diberhentikan pemilik", old.name), done: 0, faults: 0, character: String::new(),
        // Otak dan bahan belajar melekat pada kursinya, supaya pilihan pemilik tidak hilang.
        brain: old.brain.clone(), brain_only: old.brain_only, skills: old.skills.clone(), ..seat }
}

/// Orang baru untuk jabatan yang tidak ada di The Agency; jabatan dan tugasnya diisi pemanggil.
pub fn invent(staff: &[Employee], platform: Option<Platform>, why: &str, now: i64) -> Employee {
    Employee { id: format!("agen-{}", random_hex(6)), platform, role: Role::SPECIALIST, name: free_name(staff, ""), hired_at: now, hired_because: why.into(), ..Default::default() }
}

/// Merekrut dari The Agency. Nama panggilan diambil dari daftar yang belum dipakai tim itu.
pub fn recruit(staff: &[Employee], t: &Talent, platform: Option<Platform>, why: &str, now: i64) -> Employee {
    Employee { id: format!("agen-{}", random_hex(6)), platform, role: Role::SPECIALIST, name: free_name(staff, ""), title: t.name.clone(), job_desk: t.about.clone(), hired_at: now, hired_because: why.into(), skill: t.id.clone(), ..Default::default() }
}
