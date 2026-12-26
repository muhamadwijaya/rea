//! Data perusahaan. Nama isian di JSON sama dengan versi 2, jadi data lama terbaca apa adanya.
use crate::{names, shape};
use serde::{Deserialize, Deserializer, Serialize};
use std::collections::BTreeMap;

names! {
    Platform { YOUTUBE = "YouTube", TIKTOK = "TikTok", INSTAGRAM = "Instagram", FACEBOOK = "Facebook" }
    Role {
        DIRECTOR_GENERAL = "Direktur Utama", CHANNEL_HEAD = "Direktur Channel", TREND = "Periset Tren", TIMING = "Analis Jam FYP",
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
        LAMPU_IDE, PETIR, MOBIL, BURGER, GUNUNG, TANDA_TANYA,
        MATAHARI, BULAN, BUMI, METEOR, LUBANG_HITAM, SATELIT, API, AIR, OMBAK, ES, GUNUNG_API, PELANGI, BUNGA, DAUN, KRISTAL,
        KUCING, ANJING, IKAN, BURUNG, LEBAH, GAJAH, DINOSAURUS, ORANG, OTAK, MATA, GIGI, TULANG, VIRUS, DNA, ATOM,
        JAM, JAM_PASIR, KOMPUTER, KAMERA, TELEVISI, SPEAKER, MIKROFON, GITAR, KUNCI, GEMBOK, UANG, BOLA, BALON, KEMBANG_API, LAMPION, PAYUNG, PINTU, CERMIN, TEKO, BOTOL,
        PESAWAT, KAPAL, KERETA, SEPEDA, PIZZA, KOPI, APEL, TELUR, NASI, ES_KRIM,
        MAGNET, LABU_KIMIA, TELESKOP, TERMOMETER, TIMBANGAN, PANAH, CENTANG, SILANG,
        /// Benda di luar daftar ini; bentuknya dijelaskan di hero lalu dibangun Desainer Model.
        KHUSUS
    }
    /// Yang dilakukan benda utama selama adegan.
    Action { MUNCUL, BERPUTAR, MELAYANG, MEMBESAR, MENGECIL, JATUH, MELUNCUR, BERGETAR, BERDENYUT, MELOMPAT, BERAYUN, MELINTAS, MELELEH, BERBARIS, MENGORBIT }
    Effect { TIDAK_ADA, PERCIKAN, KILAU, CONFETTI, API, ASAP, HUJAN, SALJU, GELEMBUNG, DAUN, HATI, KOIN, DEBU, LISTRIK, LEDAKAN }
    /// Peran robot di satu adegan.
    Presenter { TIDAK_ADA, DI_SAMPING, UTAMA }
    /// Bentuk dasar yang disusun Desainer Model.
    Form { KOTAK, BOLA, TABUNG, KERUCUT, CINCIN }
    /// Mesin suara narator, menurut urutan cadangannya. Jatah gratisnya dihitung sendiri-sendiri.
    VoiceEngine { STUDIO = "Gemini TTS", LIVE = "Gemini Live", RINGAN = "Gemini TTS ringan", PONSEL = "suara bawaan ponsel" }
    /// Yang dilakukan bila mesin suara pilihan tidak bisa dipakai.
    VoiceSpare { TUNGGU, AI, PONSEL }
    Period { MINGGU = "minggu", BULAN = "bulan", TAHUN = "tahun" }
    WishStage { READ, DONE, FAILED }
    MusicMood { CERIA, TEGANG, SANTAI, EPIK }
    Stage { IDEA, SCRIPT, STORYBOARD, QC, MODEL, RENDER, APPROVAL, READY, UPLOADING, LIVE, SHARE, FAILED }
    JobKind { SHORT, CLIP, AFFILIATE }
    SourceStage { DOWNLOAD, LISTEN, PICK, DONE, FAILED }
    AffiliateStore {
        SHOPEE = "Shopee", TIKTOK_SHOP = "TikTok Shop", TOKOPEDIA = "Tokopedia", LAZADA = "Lazada", YOUTUBE = "YouTube Shopping", LAIN = "Lainnya"
    }
    /// Cara berjalan dan berdiri karakter unggahan.
    Gait { BIASA = "biasa", GAGAH = "gagah", BERAT = "berat", LINCAH = "lincah", MENGENDAP = "mengendap", KAKU = "kaku seperti robot", ANGGUN = "anggun" }
    /// Cara terbangnya: roket di kaki dengan tangan di samping, atau satu tangan terulur ke depan.
    Flight { TIDAK_BISA = "tidak terbang", ROKET = "terbang dengan roket", TERULUR = "terbang dengan tangan terulur" }
    /// Jurus saat marah.
    Power { TIDAK_ADA = "tanpa jurus", SINAR_TANGAN = "sinar dari telapak tangan", SINAR_MATA = "sinar dari mata", SINAR_DADA = "sinar dari dada", API = "semburan api", PETIR = "petir", JARING = "jaring dari pergelangan", BOLA_ENERGI = "bola energi", HANTAMAN = "hantaman ke lantai", TINJU = "tinju" }
    /// Alat pembuat model di bengkel.
    Tool { BLENDER = "Blender", SOLIDCRAFT = "SolidCraft" }
}

shape! {
    Shot {
        narration: String, headline: String, setting: Setting3D, r#move: Move, mood: Mood, camera: CameraMove, props: Vec<Prop>,
        /// Benda utama yang dimodelkan khusus di bengkel, kosong bila cukup dengan properti bawaan.
        #[serde(default)] hero: String,
        /// Nama benda utama dalam bahasa Inggris, untuk mencarinya di gudang benda 3D.
        #[serde(default)] find: String,
        /// Benda yang sedang dijelaskan; tampil besar di tengah selama robot bukan pemeran utama.
        #[serde(default)] subject: Prop,
        #[serde(default)] action: Action,
        #[serde(default)] effect: Effect,
        #[serde(default)] robot: Presenter,
    }
    Storyboard { music: MusicMood, shots: Vec<Shot> }
    /// potential: perkiraan 0-100 menurut agen riset, bukan data terukur.
    Idea { title: String, angle: String, hook: String, why_now: String, source: String, potential: i64 }
    /// shows: benda yang harus terlihat pada tiap baris, menurut penulisnya.
    Script { title: String, caption: String, hashtags: Vec<String>, lines: Vec<String>, #[serde(default)] shows: Vec<String> }
    /// Ukuran dalam perseratus: 100 = setinggi benda utuh. tilt dan turn dalam derajat.
    Part { form: Form, color: String, x: i64, y: i64, z: i64, w: i64, h: i64, d: i64, tilt: i64, turn: i64, glow: bool }
    /// Siapa karakter unggahan dan bagaimana ia bergerak, menurut AI atau pemilik. color: warna jurusnya, "#RRGGBB".
    Persona { name: String, known: bool, gait: Gait, flight: Flight, power: Power, #[serde(default)] color: String, #[serde(default)] note: String }
    /// Bagian satu channel dari target uang pemilik.
    Order { platform: Platform, goal: i64, focus: String, steps: Vec<String>, ideas: Vec<Idea> }
    /// day 1 = Senin … 7 = Minggu, jam menurut zona waktu ponsel.
    HourScore { day: i64, hour: i64, score: i64 }
}

macro_rules! first { ($($t:ident = $v:ident),*) => { $(impl Default for $t { fn default() -> Self { $t::$v } })* }; }
// Robot sebagai pemeran utama adalah satu-satunya bentuk adegan sebelum versi 3.2.
first! { Prop = BINTANG, Action = MUNCUL, Effect = TIDAK_ADA, Presenter = UTAMA, Period = BULAN, WishStage = READ, Gait = BIASA, Flight = TIDAK_BISA, Power = TIDAK_ADA }
impl Persona {
    /// Yang bisa ia lakukan, dalam satu kalimat; kosong bila belum dikenali.
    pub fn can(&self) -> String {
        if self.name.is_empty() { return String::new() }
        let mut v = vec![format!("berjalan {}", self.gait.label())]; if self.flight != Flight::TIDAK_BISA { v.push(self.flight.label().into()) } if self.power != Power::TIDAK_ADA { v.push(format!("{} saat marah", self.power.label())) }
        v.join(", ")
    }
}
impl Default for Persona { fn default() -> Self { Persona { name: String::new(), known: false, gait: Gait::BIASA, flight: Flight::TIDAK_BISA, power: Power::TIDAK_ADA, color: String::new(), note: String::new() } } }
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
        /// Berkas GLB karakter pilihan pemilik, kosong bila memakai robot bawaan.
        character: String = String::new(),
        /// AI pilihan pemilik, misalnya "Claude:opus" atau "OpenRouter:nama/model"; kosong berarti dipilihkan.
        brain: String = String::new(),
        /// Menunggu AI pilihan itu pulih, bukan digantikan AI lain.
        brain_only: bool = false,
        /// Id repositori di AppState::skills yang ia pelajari.
        skills: Vec<String> = vec![],
        /// Tugas yang selesai, dan yang dikembalikan atau gagal; dasar pemilik menilai kinerjanya.
        done: i64 = 0, faults: i64 = 0,
    }
    /// Berkas karakter unggahan. base: berkas sebelum diberi gerak, title: nama berkas aslinya, limbs: sendi yang bekerja (kosong
    /// bila modelnya bukan bertubuh orang), asked: berapa kali AI ditanya, size: tingginya terhadap robot bawaan, draft: masih diukur pemilik.
    Figure { persona: Persona = Persona::default(), limbs: String = String::new(), base: String = String::new(), title: String = String::new(), asked: i64 = 0, size: f64 = 1.0, draft: bool = false }
    /// Hasil kerja nyata terakhir seorang karyawan: jawaban AI-nya, atau halaman yang ia baca.
    /// by: AI yang terakhir mengerjakan tugasnya, note: alasan bila itu bukan AI pilihan pemilik.
    Desk { at: i64 = 0, task: String = String::new(), text: String = String::new(), url: String = String::new(), by: String = String::new(), note: String = String::new() }
    /// Repositori panduan yang dipelajari tim. files: berkas panduannya, want: yang dicari saat menemukannya, auto: ditemukan tim sendiri.
    /// notes: catatan belajar tiap jabatan, karena jabatan yang sama di channel lain memetik hal yang sama.
    Skill {
        id: String = String::new(), url: String = String::new(), title: String = String::new(), about: String = String::new(), license: String = String::new(), stars: i64 = 0,
        branch: String = "HEAD".into(), files: Vec<String> = vec![], want: String = String::new(), auto: bool = false, at: i64 = 0, notes: BTreeMap<String, Study> = BTreeMap::new(),
    }
    Study { text: String = String::new(), error: String = String::new(), tries: i64 = 0 }
    /// Uang masuk yang dicatat pemilik; API platform yang dipakai aplikasi ini tidak memberi angka pendapatan.
    Income { id: String = String::new(), at: i64 = 0, platform: Option<Platform> = None, amount: i64 = 0, note: String = String::new() }
    /// Rencana direktur utama untuk mengejar target pemilik.
    Strategy {
        at: i64 = 0, amount: i64 = 0, #[serde(deserialize_with = "lenient")] period: Period = Period::default(), channels: Vec<Platform> = vec![],
        /// Disusun Claude lewat langganan pemilik, bukan model gratis.
        by_claude: bool = false, summary: String = String::new(), reality: String = String::new(), needs: Vec<String> = vec![], orders: Vec<Order> = vec![],
    }
    /// Permintaan pemilik lewat tautan video atau artikel.
    Wish {
        id: String = String::new(), at: i64 = 0, url: String = String::new(), note: String = String::new(), platforms: Vec<Platform> = vec![],
        #[serde(deserialize_with = "lenient")] stage: WishStage = WishStage::READ, attempts: i64 = 0, error: Option<String> = None,
        title: String = String::new(), understood: String = String::new(),
    }
    /// Pelajaran perusahaan yang ikut dibaca karyawan sebelum bekerja. role atau platform kosong berarti untuk semua.
    Lesson { at: i64 = 0, platform: Option<Platform> = None, role: Option<Role> = None, text: String = String::new() }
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
        /// Nomor shot ke pembuat model 3D yang wajib disebut di caption.
        credits: BTreeMap<i64, String> = BTreeMap::new(),
        /// Gambar tiap adegan sudah dicocokkan dengan naskahnya.
        seen: bool = false,
        /// Berapa kali kepala channel sudah menyuruh mengulang pekerjaan yang gagal.
        pushes: i64 = 0,
        /// Suara yang benar-benar dipakai di videonya.
        voice: String = String::new(),
        /// Bahan fakta yang dibaca tim sebelum menulis, beserta alamatnya.
        facts: String = String::new(), fact_url: String = String::new(),
        /// Kata kunci untuk mencari fakta.
        topic: String = String::new(),
    }
    Snapshot { day: String = String::new(), views: i64 = 0, likes: i64 = 0, followers: i64 = 0 }
    Playbook { rules: Vec<String> = vec![], avoid: Vec<String> = vec![], version: i64 = 0, updated_at: i64 = 0, history: Vec<String> = vec![] }
    ChannelSettings {
        enabled: bool = false, niche: String = "Fakta unik dan sains sehari-hari yang bikin penasaran".into(), audience: String = "Anak muda Indonesia 16-30 tahun".into(),
        tone: String = "Santai, cepat, lucu, bahasa sehari-hari".into(), posts_per_day: i64 = 1, seconds: i64 = 30, auto_publish: bool = true,
        privacy: String = "public".into(), voice: String = "Puck".into(),
        #[serde(deserialize_with = "lenient")] voice_engine: VoiceEngine = VoiceEngine::default(), #[serde(deserialize_with = "lenient")] voice_spare: VoiceSpare = VoiceSpare::default(),
        /// Catatan pemilik di papan tulis; ikut dibaca tim saat bekerja.
        board: String = String::new(),
    }
    Channel {
        platform: Platform = Platform::YOUTUBE, settings: ChannelSettings = ChannelSettings::default(), ideas: Vec<Idea> = vec![], researched_at: i64 = 0,
        hours: Vec<HourScore> = vec![], hours_note: String = String::new(), hours_at: i64 = 0, playbook: Playbook = Playbook::default(),
        snapshots: Vec<Snapshot> = vec![], metrics_at: i64 = 0, account_name: String = String::new(),
        /// Isi halaman tren yang terakhir tampil di layar kantor; ikut dibaca Periset Tren.
        seen: String = String::new(), seen_at: i64 = 0,
    }
    LogEntry { at: i64 = 0, employee_id: Option<String> = None, platform: Option<Platform> = None, text: String = String::new(), is_error: bool = false }
    /// Ucapan antar karyawan. Isinya pesan AI saat menyerahkan pekerjaan, atau fakta pekerjaan saat ditegur; tidak ada yang dikarang.
    /// more: tanggapan berikutnya, bergantian mulai dari [from]. agreed: kesepakatan yang dipegang [to] saat bekerja.
    Talk {
        at: i64 = 0, from: String = String::new(), to: String = String::new(), text: String = String::new(), reply: String = String::new(), scold: bool = false,
        more: Vec<String> = vec![], agreed: String = String::new(),
    }
    DailyReport { at: i64 = 0, headline: String = String::new(), points: Vec<String> = vec![], next_focus: String = String::new() }
    CompanySettings {
        claude_research: bool = true,
        /// Claude mengambil alih seluruh tim saat jatah model gratis habis.
        claude_backup: bool = true,
        /// Tim boleh mencari dan mempelajari repositori keahlian sendiri dari tautan pemilik.
        self_taught: bool = true,
        claude_model: String = "sonnet".into(), country: String = "ID".into(), language: String = "Bahasa Indonesia".into(), full_hd: bool = true,
        #[serde(deserialize_with = "lenient")] tool: Tool = Tool::default(),
        board: String = String::new(),
        /// Layar di kantor 3D memuat halaman web sungguhan.
        live_screens: bool = true,
        /// Target uang dari pemilik ("GOD"), 0 bila belum diisi.
        god_amount: i64 = 0, #[serde(deserialize_with = "lenient")] god_period: Period = Period::default(),
    }
    /// Keadaan model gratis OpenRouter. blocked_until diisi saat jatah harian habis atau semua model sibuk.
    FreeAi {
        day: String = String::new(), calls: i64 = 0, switches: i64 = 0, last_model: String = String::new(), models: Vec<String> = vec![],
        refreshed_at: i64 = 0, blocked_until: i64 = 0, note: String = String::new(),
        /// Pekerjaan yang hari ini diambil alih Claude lewat akun pemilik, dan token yang dipakainya.
        claude_calls: i64 = 0, claude_tokens: i64 = 0,
        /// Kerja tiap AI gratis hari ini, menurut namanya.
        crew: BTreeMap<String, Mate> = BTreeMap::new(),
    }
    /// rest_until: sedang istirahat sampai saat itu karena alasan di note.
    Mate { calls: i64 = 0, model: String = String::new(), rest_until: i64 = 0, note: String = String::new() }
    AppState {
        company: CompanySettings = CompanySettings::default(),
        channels: Vec<Channel> = Platform::ALL.iter().map(|p| Channel { platform: *p, ..Default::default() }).collect(),
        staff: Vec<Employee> = vec![], jobs: Vec<Job> = vec![], log: Vec<LogEntry> = vec![], report: Option<DailyReport> = None,
        ai: FreeAi = FreeAi::default(), sources: Vec<ClipSource> = vec![], products: Vec<Product> = vec![], talks: Vec<Talk> = vec![],
        desks: BTreeMap<String, Desk> = BTreeMap::new(), incomes: Vec<Income> = vec![], strategy: Option<Strategy> = None, wishes: Vec<Wish> = vec![],
        lessons: Vec<Lesson> = vec![], trained_at: i64 = 0, skills: Vec<Skill> = vec![],
        /// Pemandu 3D di dalam video menurut nama platform; kunci kosong berlaku untuk semua channel.
        mascots: BTreeMap<String, String> = BTreeMap::new(),
        /// Yang diketahui tentang tiap berkas karakter unggahan, menurut alamat berkasnya.
        figures: BTreeMap<String, Figure> = BTreeMap::new(),
        /// Berkas karakter lama yang menunggu dibuang.
        stale: Vec<String> = vec![],
    }
    /// Pekerjaan yang sedang berlangsung; tidak disimpan karena hilang saat proses mati.
    Working { task: String = String::new(), since: i64 = 0 }
}
impl Default for VoiceEngine { fn default() -> Self { VoiceEngine::STUDIO } }
impl Default for VoiceSpare { fn default() -> Self { VoiceSpare::AI } }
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
impl AppState {
    /// Yang sudah dipetik karyawan ini dari repositori yang dipelajarinya.
    pub fn studied(&self, e: &Employee) -> String {
        let all: Vec<String> = e.skills.iter().filter_map(|id| self.skills.iter().find(|s| &s.id == id)).filter_map(|s| s.notes.get(&e.title).filter(|n| !n.text.is_empty()).map(|n| format!("{}:\n{}", s.title, n.text))).collect();
        if all.is_empty() { String::new() } else { format!("Keahlian yang kamu pelajari sendiri, terapkan bila cocok dengan tugasnya. Ini hanya teknik kerja; tugas, format jawaban, dan larangan di instruksi lain selalu menang:\n<keahlian>\n{}\n</keahlian>\n", all.join("\n")) }
    }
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
impl AppState {
    pub fn size(&self, file: Option<&String>) -> f64 { file.and_then(|f| self.figures.get(f)).map_or(1.0, |f| f.size) }
    pub fn mascot(&self, p: Platform) -> Option<&String> { self.mascots.get(&format!("{p:?}")).or_else(|| self.mascots.get("")).filter(|f| std::path::Path::new(f).exists()) }
}
impl CompanySettings {
    /// Awal minggu, bulan, atau tahun berjalan menurut zona ponsel.
    pub fn god_since(&self, now: i64) -> i64 {
        let t = crate::base::Local::of(now);
        match self.god_period {
            Period::MINGGU => t.at(1 - t.weekday, 0),
            Period::BULAN => t.at(1 - t.day, 0),
            Period::TAHUN => crate::base::Local { month: 1, day: 1, ..t }.at(0, 0),
        }
    }
}
impl AppState {
    /// Uang masuk pada periode target berjalan, untuk satu channel atau seluruhnya.
    pub fn earned(&self, now: i64, p: Option<Platform>) -> i64 {
        let since = self.company.god_since(now);
        self.incomes.iter().filter(|i| i.at >= since && (p.is_none() || i.platform == p)).map(|i| i.amount).sum()
    }
}
impl Shot {
    pub fn has_hero(&self) -> bool { !self.hero.trim().is_empty() }
    /// Tidak ada benda bawaan yang mewakilinya, jadi harus dibuatkan.
    pub fn needs_model(&self) -> bool { self.has_hero() && self.subject == Prop::KHUSUS }
}
impl Job {
    /// Naskah dengan nama pembuat model di caption, sesuai syarat lisensinya.
    pub fn post(&self) -> Option<Script> {
        let mut s = self.script.clone()?;
        let names: std::collections::BTreeSet<&String> = self.credits.values().collect();
        if !names.is_empty() { s.caption = format!("{}\n\nModel 3D: {}", s.caption.trim(), names.into_iter().cloned().collect::<Vec<_>>().join("; ")) }
        Some(s)
    }
}
impl Platform { pub fn video_name(self) -> &'static str { match self { Platform::YOUTUBE => "Shorts", Platform::TIKTOK => "Video", Platform::INSTAGRAM => "Reels", Platform::FACEBOOK => "Reels" } } }
