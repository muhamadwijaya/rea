//! Data perusahaan. Nama isian di JSON sama dengan versi 2, jadi data lama terbaca apa adanya.
use crate::{names, shape};
use serde::{Deserialize, Deserializer, Serialize};
use std::collections::BTreeMap;

names! {
    Platform { YOUTUBE = "YouTube", TIKTOK = "TikTok", INSTAGRAM = "Instagram", FACEBOOK = "Facebook" }
    Role {
        DIRECTOR_GENERAL = "Direktur Utama", CHANNEL_HEAD = "Kepala Channel", TREND = "Periset Tren", TIMING = "Analis Jam FYP",
        WRITER = "Penulis Naskah", DIRECTOR = "Sutradara 3D", QC = "Editor & Kontrol Mutu", RENDER = "Teknisi Render",
        PUBLISHER = "Staf Penayangan", ANALYST = "Analis Data", SPECIALIST = "Spesialis Tren", MODELER = "Desainer Model 3D",
        CLIPPER = "Editor Klip", AFFILIATE = "Manajer Afiliasi"
    }
    Setting3D { STUDIO, TAMAN, KOTA, MALAM, PASIR, SALJU, LUAR_ANGKASA, PANGGUNG }
    Move { DIAM, JALAN, LARI, JOGET, MELAMBAI, MENGANGGUK, MENGGELENG, LOMPAT, MEMUKUL, JEMPOL, JATUH, DUDUK }
    Mood { NETRAL, MARAH, KAGET, SEDIH }
    CameraMove { ORBIT, MENDEKAT, MENJAUH, RENDAH, TURUN_DARI_ATAS, CLOSE_UP, GESER_SAMPING }
    Prop {
        POHON, GEDUNG, RUMAH, KOIN, ROKET, PONSEL, HATI, BINTANG, KADO, BUKU, PIALA, PLANET, AWAN, GRAFIK_NAIK,
        LAMPU_IDE, PETIR, MOBIL, BURGER, GUNUNG, TANDA_TANYA
    }
    MusicMood { CERIA, TEGANG, SANTAI, EPIK }
    Stage { IDEA, SCRIPT, STORYBOARD, QC, MODEL, RENDER, APPROVAL, READY, UPLOADING, LIVE, SHARE, FAILED }
    JobKind { SHORT, CLIP, AFFILIATE }
    SourceStage { DOWNLOAD, LISTEN, PICK, DONE, FAILED }
    AffiliateStore {
        SHOPEE = "Shopee", TIKTOK_SHOP = "TikTok Shop", TOKOPEDIA = "Tokopedia", LAZADA = "Lazada", YOUTUBE = "YouTube Shopping", LAIN = "Lainnya"
    }
    /// Alat pembuat model di bengkel.
    Tool { BLENDER = "Blender", SOLIDCRAFT = "SolidCraft" }
}

shape! {
    Shot {
        narration: String, headline: String, setting: Setting3D, r#move: Move, mood: Mood, camera: CameraMove, props: Vec<Prop>,
        /// Benda utama yang dimodelkan khusus di bengkel, kosong bila cukup dengan properti bawaan.
        #[serde(default)] hero: String,
    }
    Storyboard { music: MusicMood, shots: Vec<Shot> }
    /// potential: perkiraan 0-100 menurut agen riset, bukan data terukur.
    Idea { title: String, angle: String, hook: String, why_now: String, source: String, potential: i64 }
    Script { title: String, caption: String, hashtags: Vec<String>, lines: Vec<String> }
    /// day 1 = Senin … 7 = Minggu, jam menurut zona waktu ponsel.
    HourScore { day: i64, hour: i64, score: i64 }
}

impl Default for Platform { fn default() -> Self { Platform::YOUTUBE } }

/// Nilai enum tak dikenal (misalnya dari versi lebih baru) kembali ke bawaan, bukan menggagalkan seluruh data.
fn lenient<'de, D: Deserializer<'de>, T: Deserialize<'de> + Default>(d: D) -> Result<T, D::Error> {
    Ok(T::deserialize(serde_json::Value::deserialize(d)?).unwrap_or_default())
}

macro_rules! data {
    ($($(#[$m:meta])* $name:ident { $($(#[$f:meta])* $field:ident : $t:ty = $d:expr),* $(,)? })*) => { $(
        $(#[$m])* #[derive(Debug, Clone, PartialEq, Serialize, Deserialize)] #[serde(rename_all = "camelCase", default)]
        pub struct $name { $($(#[$f])* pub $field: $t),* }
        impl Default for $name { fn default() -> Self { $name { $($field: $d),* } } }
    )* };
}

data! {
    /// Satu karyawan. job_desk ikut masuk ke instruksi AI, jadi mengeditnya mengubah cara kerja agen.
    Employee {
        id: String = String::new(), platform: Option<Platform> = None, role: Role = Role::SPECIALIST, name: String = String::new(),
        title: String = String::new(), job_desk: String = String::new(), hired_at: i64 = 0, hired_because: String = String::new(),
        /// Keahlian dari The Agency yang dipelajari karyawan ini, kosong bila tidak ada.
        skill: String = String::new(),
    }
    Metrics { views: i64 = 0, likes: i64 = 0, comments: i64 = 0, shares: i64 = 0, at: i64 = 0 }
    /// Potongan dari ClipSource, dalam detik.
    ClipCut { source_id: String = String::new(), start: f64 = 0.0, end: f64 = 0.0 }
    ClipSource {
        id: String = String::new(), title: String = String::new(), uri: String = String::new(), created_at: i64 = 0, platforms: Vec<Platform> = vec![],
        count: i64 = 3, seconds: i64 = 35, crop: bool = true, credit: String = String::new(), rules: String = String::new(),
        rate_per_mille: i64 = 0, product_id: Option<String> = None, stage: SourceStage = SourceStage::LISTEN,
        failed_stage: Option<SourceStage> = None, attempts: i64 = 0, error: Option<String> = None,
    }
    Product {
        id: String = String::new(), name: String = String::new(), store: AffiliateStore = AffiliateStore::LAIN, link: String = String::new(), facts: String = String::new(),
        price: String = String::new(), photo_path: Option<String> = None, platforms: Vec<Platform> = vec![], daily: bool = false, last_ordered_at: i64 = 0,
    }
    Job {
        id: String = String::new(), platform: Platform = Platform::YOUTUBE, slot_at: i64 = 0, created_at: i64 = 0, stage: Stage = Stage::IDEA,
        idea: Option<Idea> = None, brief: String = String::new(), script: Option<Script> = None, storyboard: Option<Storyboard> = None,
        qc_note: String = String::new(), revisions: i64 = 0, video_path: Option<String> = None, remote_id: Option<String> = None, url: Option<String> = None,
        published_at: i64 = 0, metrics: Metrics = Metrics::default(), error: Option<String> = None, failed_stage: Option<Stage> = None, attempts: i64 = 0,
        kind: JobKind = JobKind::SHORT, clip: Option<ClipCut> = None, product_id: Option<String> = None, share_to: Option<String> = None,
        /// Nomor shot ke berkas GLB buatan bengkel.
        models: BTreeMap<i64, String> = BTreeMap::new(),
        /// Berapa kali kepala channel sudah menyuruh mengulang pekerjaan yang gagal.
        pushes: i64 = 0,
    }
    Snapshot { day: String = String::new(), views: i64 = 0, likes: i64 = 0, followers: i64 = 0 }
    Playbook { rules: Vec<String> = vec![], avoid: Vec<String> = vec![], version: i64 = 0, updated_at: i64 = 0, history: Vec<String> = vec![] }
    ChannelSettings {
        enabled: bool = false, niche: String = "Fakta unik dan sains sehari-hari yang bikin penasaran".into(), audience: String = "Anak muda Indonesia 16-30 tahun".into(),
        tone: String = "Santai, cepat, lucu, bahasa sehari-hari".into(), posts_per_day: i64 = 1, seconds: i64 = 30, auto_publish: bool = true,
        privacy: String = "public".into(), voice: String = "Puck".into(), voice_pitch: f32 = 1.15,
        /// Catatan pemilik di papan tulis; ikut dibaca tim saat bekerja.
        board: String = String::new(),
    }
    Channel {
        platform: Platform = Platform::YOUTUBE, settings: ChannelSettings = ChannelSettings::default(), ideas: Vec<Idea> = vec![], researched_at: i64 = 0,
        hours: Vec<HourScore> = vec![], hours_note: String = String::new(), hours_at: i64 = 0, playbook: Playbook = Playbook::default(),
        snapshots: Vec<Snapshot> = vec![], metrics_at: i64 = 0, account_name: String = String::new(),
    }
    LogEntry { at: i64 = 0, employee_id: Option<String> = None, platform: Option<Platform> = None, text: String = String::new(), is_error: bool = false }
    /// Ucapan antar karyawan. Isinya pesan AI saat menyerahkan pekerjaan, atau fakta pekerjaan saat ditegur; tidak ada yang dikarang.
    Talk { at: i64 = 0, from: String = String::new(), to: String = String::new(), text: String = String::new(), reply: String = String::new(), scold: bool = false }
    DailyReport { at: i64 = 0, headline: String = String::new(), points: Vec<String> = vec![], next_focus: String = String::new() }
    CompanySettings {
        claude_research: bool = true, claude_model: String = "sonnet".into(), country: String = "ID".into(), language: String = "Bahasa Indonesia".into(), full_hd: bool = true,
        #[serde(deserialize_with = "lenient")] tool: Tool = Tool::default(),
        board: String = String::new(),
        /// Layar di kantor 3D memuat halaman web sungguhan.
        live_screens: bool = true,
    }
    /// Keadaan model gratis OpenRouter. blocked_until diisi saat jatah harian habis atau semua model sibuk.
    FreeAi {
        day: String = String::new(), calls: i64 = 0, switches: i64 = 0, last_model: String = String::new(), models: Vec<String> = vec![],
        refreshed_at: i64 = 0, blocked_until: i64 = 0, note: String = String::new(),
    }
    AppState {
        company: CompanySettings = CompanySettings::default(),
        channels: Vec<Channel> = Platform::ALL.iter().map(|p| Channel { platform: *p, ..Default::default() }).collect(),
        staff: Vec<Employee> = vec![], jobs: Vec<Job> = vec![], log: Vec<LogEntry> = vec![], report: Option<DailyReport> = None,
        ai: FreeAi = FreeAi::default(), sources: Vec<ClipSource> = vec![], products: Vec<Product> = vec![], talks: Vec<Talk> = vec![],
    }
    /// Pekerjaan yang sedang berlangsung; tidak disimpan karena hilang saat proses mati.
    Working { task: String = String::new(), since: i64 = 0 }
}
impl Default for Tool { fn default() -> Self { Tool::BLENDER } }

impl AppState {
    pub fn channel(&self, p: Platform) -> &Channel { self.channels.iter().find(|c| c.platform == p).expect("empat channel selalu ada") }
    pub fn channel_mut(&mut self, p: Platform) -> &mut Channel { self.channels.iter_mut().find(|c| c.platform == p).expect("empat channel selalu ada") }
    pub fn employee(&self, p: Option<Platform>, r: Role) -> Employee { self.staff.iter().find(|e| e.platform == p && e.role == r).cloned().expect("karyawan inti selalu ada") }
    pub fn job(&self, id: &str) -> Option<&Job> { self.jobs.iter().find(|j| j.id == id) }
    pub fn job_mut(&mut self, id: &str) -> Option<&mut Job> { self.jobs.iter_mut().find(|j| j.id == id) }
    pub fn source(&self, id: &str) -> Option<&ClipSource> { self.sources.iter().find(|s| s.id == id) }
    pub fn source_mut(&mut self, id: &str) -> Option<&mut ClipSource> { self.sources.iter_mut().find(|s| s.id == id) }
    pub fn product(&self, id: &Option<String>) -> Option<&Product> { id.as_ref().and_then(|i| self.products.iter().find(|p| &p.id == i)) }
}
impl Stage {
    /// Siapa yang mengerjakan tahap ini, dan urutannya di jalur produksi.
    pub fn owner(self) -> (Role, usize) {
        match self {
            Stage::IDEA => (Role::TREND, 0), Stage::SCRIPT => (Role::WRITER, 1), Stage::STORYBOARD => (Role::DIRECTOR, 2), Stage::QC => (Role::QC, 3),
            Stage::MODEL => (Role::MODELER, 4), Stage::RENDER => (Role::RENDER, 5), _ => (Role::PUBLISHER, 6),
        }
    }
    /// Nama tahap dalam kalimat.
    pub fn step(self) -> &'static str {
        match self {
            Stage::IDEA => "ide", Stage::SCRIPT => "naskah", Stage::STORYBOARD => "storyboard", Stage::QC => "kontrol mutu", Stage::MODEL => "model 3D", Stage::RENDER => "render",
            Stage::APPROVAL => "izin pemilik", Stage::READY => "siap tayang", Stage::UPLOADING => "unggah", Stage::LIVE => "tayang", Stage::SHARE => "siap dibagikan", Stage::FAILED => "gagal",
        }
    }
    /// Masih bisa dikerjakan tim tanpa pemilik.
    pub fn open(self) -> bool { !matches!(self, Stage::LIVE | Stage::FAILED | Stage::APPROVAL | Stage::SHARE) }
    pub fn thinking(self) -> bool { matches!(self, Stage::IDEA | Stage::SCRIPT | Stage::STORYBOARD | Stage::QC) }
}
impl Shot { pub fn has_hero(&self) -> bool { !self.hero.trim().is_empty() } }
impl Platform { pub fn video_name(self) -> &'static str { match self { Platform::YOUTUBE => "Shorts", Platform::TIKTOK => "Video", Platform::INSTAGRAM => "Reels", Platform::FACEBOOK => "Reels" } } }
