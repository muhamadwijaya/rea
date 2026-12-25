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
        (Role::CHANNEL_HEAD, Some(Platform::YOUTUBE)) => "marketing-video-optimization-specialist",
        (Role::CHANNEL_HEAD, Some(Platform::TIKTOK)) => "marketing-tiktok-strategist",
        (Role::CHANNEL_HEAD, Some(Platform::INSTAGRAM)) => "marketing-instagram-curator",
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

const NAMES: [[&str; 10]; 4] = [
    ["Raka", "Sinta", "Bimo", "Laras", "Damar", "Wulan", "Jaya", "Putri", "Galih", "Seno"],
    ["Nadia", "Fajar", "Kirana", "Reza", "Ayu", "Tegar", "Mira", "Bagas", "Citra", "Aldo"],
    ["Amara", "Dimas", "Lintang", "Yoga", "Sekar", "Ilham", "Tiara", "Arga", "Melati", "Nares"],
    ["Bayu", "Ratna", "Surya", "Indah", "Krisna", "Dewi", "Panji", "Kartika", "Hendra", "Joko"],
];
const TEAM: [(Role, &str); 10] = [
    (Role::CHANNEL_HEAD, "Memilih ide terbaik dari meja riset, menulis brief produksi, dan menjaga arah channel sesuai niche dan playbook."),
    (Role::TREND, "Memantau tren, topik panas, dan format yang sedang naik, lalu mengubahnya jadi ide video 3D pendek yang orisinal."),
    (Role::TIMING, "Meriset jam ramai penonton per hari dan menggabungkannya dengan performa nyata channel untuk menentukan jadwal tayang."),
    (Role::WRITER, "Menulis hook 2 detik pertama, naskah narasi, judul, caption, dan hashtag."),
    (Role::DIRECTOR, "Menerjemahkan naskah jadi adegan 3D: latar, gerak maskot, ekspresi, kamera, dan properti."),
    (Role::QC, "Memeriksa fakta, hak cipta, aturan platform, dan daya tarik hook sebelum video dirender. Berhak menolak."),
    (Role::RENDER, "Merender adegan 3D, suara, musik, dan teks menjadi video vertikal 9:16 di ponsel ini."),
    (Role::PUBLISHER, "Mengunggah video tepat pada slotnya dan memastikan statusnya tayang."),
    (Role::ANALYST, "Membaca angka performa, memperbarui playbook, dan mengusulkan perekrutan spesialis saat tren berubah."),
    (Role::MODELER, "Membangun benda 3D khusus tiap video di bengkel lewat Claude Code, lalu menyerahkannya ke Teknisi Render."),
];

fn person(id: String, platform: Option<Platform>, role: Role, name: &str, desk: &str, now: i64) -> Employee {
    Employee { id, platform, role, name: name.into(), title: role.label().into(), job_desk: desk.into(), hired_at: now, skill: skill(platform, role).into(), ..Default::default() }
}

pub fn initial(now: i64) -> Vec<Employee> {
    let mut all = vec![
        person("ceo".into(), None, Role::DIRECTOR_GENERAL, "Ibu Maharani", "Mengawasi keempat tim, membandingkan hasil antar channel, dan menulis resume harian untuk pemilik.", now),
        person("clipper".into(), None, Role::CLIPPER, "Rangga", "Mendengarkan video panjang, memilih momen paling kuat, lalu memotongnya jadi klip vertikal berteks.", now),
        person("affiliate".into(), None, Role::AFFILIATE, "Vina", "Menyusun sudut jual yang jujur untuk produk afiliasi dan membagi videonya ke tiap platform.", now),
    ];
    for (p, names) in Platform::ALL.iter().zip(NAMES) {
        for ((role, desk), name) in TEAM.iter().zip(names) { all.push(person(format!("{}-{}", p.name(), role.name()), Some(*p), *role, name, desk, now)) }
    }
    all
}

/// Menambah karyawan inti dan keahlian yang belum ada pada data versi lama, tanpa mengubah yang sudah disunting pemilik.
pub fn complete(staff: &mut Vec<Employee>, now: i64) {
    for new in initial(now) {
        match staff.iter_mut().find(|e| e.id == new.id) {
            None => staff.push(new),
            Some(old) => if old.skill.is_empty() { old.skill = new.skill },
        }
    }
}

/// Merekrut dari The Agency. Nama panggilan diambil dari daftar yang belum dipakai tim itu.
pub fn recruit(staff: &[Employee], t: &Talent, platform: Option<Platform>, why: &str, now: i64) -> Employee {
    const POOL: [&str; 24] = ["Rara", "Gilang", "Maya", "Rendra", "Salsa", "Bima", "Kinan", "Oka", "Tari", "Yudha", "Nisa", "Ezra", "Wira", "Alya", "Danu", "Mega", "Rizal", "Ghea", "Tama", "Laila", "Hanif", "Dara", "Bagus", "Intan"];
    let free = POOL.iter().find(|n| !staff.iter().any(|e| e.name == **n)).map(|n| n.to_string()).unwrap_or_else(|| format!("Staf {}", staff.len() + 1));
    Employee { id: format!("agen-{}", random_hex(6)), platform, role: Role::SPECIALIST, name: free, title: t.name.clone(), job_desk: t.about.clone(), hired_at: now, hired_because: why.into(), skill: t.id.clone() }
}
