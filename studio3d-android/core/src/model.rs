//! Data perusahaan. Nama isian di JSON sama dengan versi 2, jadi data lama terbaca apa adanya.
use crate::tone::Manner;
use crate::{names, shape};
use serde::{Deserialize, Deserializer, Serialize};
use std::collections::BTreeMap;

names! {
    Media { YOUTUBE = "YouTube", TIKTOK = "TikTok", INSTAGRAM = "Instagram", FACEBOOK = "Facebook" }
    /// Untuk siapa sebuah channel dibuat. OTOMATIS: dikenali dari akunnya.
    Viewer { OTOMATIS = "dikenali otomatis", ANAK = "anak-anak", REMAJA = "remaja", MAHASISWA = "mahasiswa dan anak muda", DEWASA = "orang dewasa", PEKERJA = "pekerja dan pebisnis", ORANG_TUA = "orang tua", LANSIA = "lansia", KELUARGA = "keluarga", UMUM = "semua umur" }
    /// Tipe konten utama channel. OTOMATIS: dikenali dari akunnya.
    Genre {
        OTOMATIS = "dikenali otomatis", EDUKASI = "penjelasan edukatif", FAKTA = "fakta unik", CERITA = "cerita atau dongeng", TUTORIAL = "tutorial langkah demi langkah", TEKNOLOGI = "teknologi dan alat baru",
        DAFTAR = "daftar peringkat", KOMEDI = "komedi", MOTIVASI = "motivasi", BISNIS = "bisnis dan keuangan", KESEHATAN = "kesehatan", MISTERI = "misteri dan sejarah", PRODUK = "rekomendasi produk"
    }
    /// Tampilan video. OTOMATIS: menurut jenis channel dan isinya.
    Style { OTOMATIS = "otomatis", CLAUDE = "film gambar Claude", ANIME = "film ninja 2D", DUNIA = "dunia 3D cerah", NEON = "menara neon", DATAR = "kartun dari model 3D" }
    /// Bentuk video. Shorts, TikTok, dan Reels dibuat untuk yang tegak.
    Frame { TEGAK = "9:16 tegak", POTRET = "4:5 potret", KOTAK = "1:1 kotak", LEBAR = "16:9 lebar" }
    /// Keadaan satu tautan afiliasi menurut tim.
    LinkState { BARU = "belum dipakai", DIBACA = "mengenali produk", DIJADWALKAN = "dijadwalkan", TAYANG = "sudah tayang", LEMAH = "tidak laku", DIREKONSTRUKSI = "dicoba ke pasar baru", ISTIRAHAT = "diistirahatkan", TAK_DIKENAL = "produk tidak dikenali" }
    Role {
        DIRECTOR_GENERAL = "Direktur Utama", CHANNEL_HEAD = "Direktur Channel", TREND = "Periset Tren", TIMING = "Analis Jam FYP",
        WRITER = "Penulis Naskah", DIRECTOR = "Sutradara", QC = "Editor & Kontrol Mutu", RENDER = "Teknisi Render",
        PUBLISHER = "Staf Penayangan", ANALYST = "Analis Data", SPECIALIST = "Spesialis Tren", MODELER = "Desainer Benda",
        CLIPPER = "Editor Klip", AFFILIATE = "Manajer Afiliasi", REBUILDER = "Tim Rekonstruksi",
        SCOUT = "Pemburu Aset 3D"
    }
    /// Tempat, waktu, lakon, wajah, dan lensa satu adegan film 2D; lihat core/src/anime.
    Place {
        DESA = "desa ninja beratap genteng di kaki tebing", HUTAN = "hutan pohon raksasa", ATAP = "atap-atap desa dari ketinggian", LEMBAH = "lembah hijau dengan air terjun dan sungai", PADANG = "padang rumput luas",
        TEBING = "ngarai batu dan gurun", PANTAI = "pantai dan laut lepas", GUNUNG_SALJU = "pegunungan bersalju", KUIL = "gerbang dan kuil di gunung", PASAR = "jalan pasar yang ramai", BAMBU = "hutan bambu",
        KOTA = "kota modern", DOJO = "ruang latihan kayu", RUMAH = "ruang tamu", DAPUR = "dapur", LAB = "laboratorium", GUA = "gua dan bawah tanah", BAWAH_LAUT = "dasar laut", DALAM_TUBUH = "di dalam tubuh", ANGKASA = "luar angkasa"
    }
    Hour { SIANG = "siang", PAGI = "pagi", SENJA = "senja", MALAM = "malam" }
    Act {
        BERDIRI = "berdiri tertiup angin", LARI = "berlari kencang, kamera mengikuti", BERJALAN = "berjalan bersama", MELOMPAT = "melompat dari pijakan ke pijakan", MENDARAT = "mendarat dari ketinggian", JURUS = "segel tangan lalu melepas tenaga",
        BERTARUNG = "duel dua orang", BERLATIH = "latihan pukulan dan tendangan", MELEMPAR = "melempar benda", MENUNJUK = "menunjuk bendanya", BERBICARA = "berbicara", BERPIKIR = "berpikir", TERKEJUT = "terkejut", BERSORAK = "bersorak",
        DUDUK = "duduk mengobrol", MEMBAWA = "mengangkat bendanya sambil berjalan"
    }
    Face { TENANG = "tenang", SENANG = "senang", MARAH = "marah", KAGET = "kaget", SEDIH = "sedih", SERIUS = "serius" }
    Lens { LUAS = "pemandangan luas dari jauh", IKUTI = "mengikuti dari samping", BADAN = "setengah badan", WAJAH = "wajah dari dekat", RENDAH = "dari bawah, gagah", ATAS = "dari ketinggian", BENDA = "benda memenuhi layar" }
    Setting3D { STUDIO, TAMAN, KOTA, MALAM, PASIR, SALJU, LUAR_ANGKASA, PANGGUNG, RUANG_TAMU, DAPUR, KAMAR_MANDI, LABORATORIUM, BENGKEL, HUTAN, BAWAH_LAUT, BAWAH_TANAH, DALAM_TUBUH, MENARA_NEON }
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
    Action { MUNCUL, BERPUTAR, MELAYANG, MEMBESAR, MENGECIL, JATUH, MELUNCUR, BERGETAR, BERDENYUT, MELOMPAT, BERAYUN, MELINTAS, MELELEH, BERBARIS, MENGORBIT, RAKIT, URAI, TERBANG, TUMPUK, SPIRAL, GELINDING }
    Effect { TIDAK_ADA, PERCIKAN, KILAU, CONFETTI, API, ASAP, HUJAN, SALJU, GELEMBUNG, DAUN, HATI, KOIN, DEBU, LISTRIK, LEDAKAN, KABUT, UAP, AURA, KUNANG_KUNANG, CIPRATAN }
    /// Isi gudang aset pemilik.
    AssetPart { MODEL = "model", MATERIAL = "material", PARTICLE = "partikel" }
    AssetStage { READ, DONE, FAILED }
    /// Peran robot di satu adegan.
    Presenter { TIDAK_ADA, DI_SAMPING, UTAMA }
    /// Yang dilakukan para karakter bersama-sama di satu adegan.
    Play {
        TIDAK_ADA = "tanpa rombongan", MENGOBROL = "mengobrol berpasangan", MEMEGANG = "memegang bendanya", MENYERAHKAN = "mengoper benda dari tangan ke tangan", MENGGOTONG = "memanggul benda utama bersama-sama",
        BERTARUNG = "berkelahi lucu berpasangan", MENGEJAR = "berkejaran memperebutkan benda", BERSORAK = "bersorak dan melompat", MENARI = "menari bersama", BERBARIS = "berbaris membawa benda",
        TERKEJUT = "terkejut lalu mundur", MEMERIKSA = "mengelilingi dan memeriksa benda"
    }
    /// Bentuk dasar yang disusun Desainer Model.
    Form { KOTAK, BOLA, TABUNG, KERUCUT, CINCIN, LENGKUNG, MANGKUK }
    /// Gerak satu bagian, untuk memperagakan cara kerja sebuah benda.
    Motion { DIAM, PUTAR, BALING, BOLAK_BALIK, MENGALIR, BERDENYUT }
    /// Langkah satu video, menurut urutannya.
    Step { FAKTA = "cek fakta", NASKAH = "naskah", ADEGAN = "adegan", MUTU = "kontrol mutu", MODEL = "gambar benda", RENDER = "render", TAYANG = "tayang" }
    /// Permohonan anggota dari direktur: menunggu, dikabulkan, atau ditolak pemilik.
    PrayerStage { ASKED, GRANTED, REFUSED }
    /// Mesin suara narator, menurut urutan cadangannya. Jatah gratisnya dihitung sendiri-sendiri.
    VoiceEngine { STUDIO = "Gemini TTS", LIVE = "Gemini Live", RINGAN = "Gemini TTS ringan", PONSEL = "suara bawaan ponsel" }
    /// Yang dilakukan bila mesin suara pilihan tidak bisa dipakai.
    VoiceSpare { TUNGGU, AI, PONSEL }
    Period { MINGGU = "minggu", BULAN = "bulan", TAHUN = "tahun" }
    WishStage { READ, DONE, FAILED }
    /// Suasana musik satu video atau satu bab.
    MusicMood {
        CERIA = "ceria", TEGANG = "tegang", SANTAI = "santai", EPIK = "epik", HOROR = "horor", MISTERI = "misteri", SEDIH = "sedih", SEJARAH = "sejarah", EDUKASI = "edukasi", AKSI = "aksi", HARU = "haru", LUCU = "lucu"
    }
    /// Asal musik latar. OTOMATIS: lagu gratis dari internet menurut suasana isinya, PILIHAN: lagu yang dipilih pemilik bergantian.
    MusicWay { OTOMATIS = "Otomatis", PILIHAN = "Pilih sendiri", PONSEL = "Buatan ponsel", TANPA = "Tanpa musik" }
    /// REMOVED: pernah tayang, lalu dihapus pemilik dari platformnya.
    Stage { IDEA, SCRIPT, STORYBOARD, QC, MODEL, RENDER, APPROVAL, READY, UPLOADING, LIVE, SHARE, FAILED, REMOVED }
    /// LONG: video panjang untuk YouTube, dibuat per bab; lihat company/saga.rs.
    JobKind { SHORT, CLIP, AFFILIATE, LONG }
    /// Sumber cerita video panjang. Hanya satu yang berjalan pada satu waktu.
    TaleMode { CERITA = "cerita buatan sendiri", FILM = "cerita film" }
    /// Jenis kelamin tokoh, penentu suaranya. OTOMATIS: dibaca dari ceritanya.
    Sex { OTOMATIS = "otomatis", PRIA = "laki-laki", WANITA = "perempuan" }
    /// Umur tokoh; suaranya dibentuk menurut ini. OTOMATIS: dibaca dari ceritanya.
    Age { OTOMATIS = "otomatis", ANAK = "anak", REMAJA = "remaja", DEWASA = "dewasa", TUA = "lansia" }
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
    /// Jenis benda milik pemilik di kantor.
    ThingKind { BENDA = "benda", PERABOT = "perabot", HEWAN = "hewan", TANAMAN = "tanaman", MESIN = "mesin", KENDARAAN = "kendaraan", MATERIAL = "contoh material", TOKOH = "tokoh" }
    /// Geraknya di kantor.
    Drift { DIAM = "diam di tempatnya", BERKELIARAN = "berjalan keliling kantor", MELAYANG = "melayang di tempatnya", BERPUTAR = "berputar di tempatnya" }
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
        /// Benda lain yang ikut diucapkan di baris ini; masing-masing muncul dan disorot saat kata say terdengar.
        #[serde(default)] extras: Vec<Extra>,
        /// Yang dilakukan para karakter bersama-sama, dan nama mereka menurut AppState::troupe.
        #[serde(default)] play: Play, #[serde(default)] cast: Vec<String>,
        /// Arahan untuk film 2D; tanpa ini diturunkan dari arahan 3D-nya.
        #[serde(default)] take: Option<Take>,
    }
    Take { place: Place, hour: Hour, act: Act, face: Face, lens: Lens }
    /// find: nama bendanya dalam bahasa Inggris, hero: bentuk dan warnanya, say: kata di narasi yang menyebutnya.
    Extra { find: String, hero: String, say: String }
    Storyboard { music: MusicMood, shots: Vec<Shot> }
    /// potential: perkiraan 0-100 menurut agen riset, bukan data terukur.
    Idea { title: String, angle: String, hook: String, why_now: String, source: String, potential: i64 }
    /// shows: benda yang harus terlihat pada tiap baris, menurut penulisnya.
    Script { title: String, caption: String, hashtags: Vec<String>, lines: Vec<String>, #[serde(default)] shows: Vec<String>, #[serde(default)] objects: Vec<Object> }
    /// Satu benda yang disepakati penulis, sutradara, dan pembuat model. name: sebutannya di naskah, find: nama Inggrisnya, look: bentuk, bagian, warna, dan geraknya.
    Object { name: String, #[serde(default)] find: String, look: String }
    /// Ukuran dalam perseratus: 100 = setinggi benda utuh. tilt dan turn dalam derajat.
    Part { form: Form, color: String, x: i64, y: i64, z: i64, w: i64, h: i64, d: i64, tilt: i64, turn: i64, glow: bool,
        /// Tembus pandang, untuk kaca, air, atau dinding yang isinya harus terlihat.
        #[serde(default)] clear: bool,
        /// Nama material bertekstur dalam bahasa Inggris, misalnya "wood"; kosong untuk warna polos.
        #[serde(default)] material: String,
        #[serde(default)] motion: Motion,
        /// Sejauh mana bagian ini berpindah saat BOLAK_BALIK atau MENGALIR.
        #[serde(default)] go_x: i64, #[serde(default)] go_y: i64, #[serde(default)] go_z: i64
    }
    /// Siapa karakter unggahan dan bagaimana ia bergerak, menurut AI atau pemilik. color: warna jurusnya, "#RRGGBB".
    Persona { name: String, known: bool, gait: Gait, flight: Flight, power: Power, #[serde(default)] color: String, #[serde(default)] note: String }
    /// Bagian satu channel dari target uang pemilik.
    Order { platform: Platform, goal: i64, focus: String, steps: Vec<String>, ideas: Vec<Idea> }
    /// day 1 = Senin … 7 = Minggu, jam menurut zona waktu ponsel.
    HourScore { day: i64, hour: i64, score: i64 }
}

macro_rules! first { ($($t:ident = $v:ident),*) => { $(impl Default for $t { fn default() -> Self { $t::$v } })* }; }
// Robot sebagai pemeran utama adalah satu-satunya bentuk adegan sebelum versi 3.2.
first! { ThingKind = BENDA, Drift = DIAM, Prop = BINTANG, Action = MUNCUL, Effect = TIDAK_ADA, Presenter = UTAMA, Period = BULAN, WishStage = READ, Gait = BIASA, Flight = TIDAK_BISA, Power = TIDAK_ADA, Motion = DIAM, Step = NASKAH, AssetPart = MODEL, AssetStage = READ, PrayerStage = ASKED, Place = DESA, Hour = SIANG, Act = BERDIRI, Face = TENANG, Lens = LUAS }
impl Persona {
    /// Yang bisa ia lakukan, dalam satu kalimat; kosong bila belum dikenali.
    pub fn can(&self) -> String {
        if self.name.is_empty() { return String::new() }
        let mut v = vec![format!("berjalan {}", self.gait.label())]; if self.flight != Flight::TIDAK_BISA { v.push(self.flight.label().into()) } if self.power != Power::TIDAK_ADA { v.push(format!("{} saat marah", self.power.label())) }
        v.join(", ")
    }
}
impl Default for Persona { fn default() -> Self { Persona { name: String::new(), known: false, gait: Gait::BIASA, flight: Flight::TIDAK_BISA, power: Power::TIDAK_ADA, color: String::new(), note: String::new() } } }
impl Default for Viewer { fn default() -> Self { Viewer::OTOMATIS } }
impl Default for Genre { fn default() -> Self { Genre::OTOMATIS } }
impl Default for Play { fn default() -> Self { Play::TIDAK_ADA } }
impl Default for Style { fn default() -> Self { Style::OTOMATIS } }
impl Default for Frame { fn default() -> Self { Frame::TEGAK } }
impl Default for LinkState { fn default() -> Self { LinkState::BARU } }

/// Tempat tayang: satu akun di satu media, dengan tim, jadwal, dan angkanya sendiri. number 1 adalah akun pertama;
/// YouTube boleh punya lebih banyak. Ditulis "YOUTUBE" atau "YOUTUBE_2", jadi data versi lama terbaca apa adanya.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Platform { pub media: Media, pub number: u32 }
impl Platform {
    pub const YOUTUBE: Platform = Platform { media: Media::YOUTUBE, number: 1 };
    pub const TIKTOK: Platform = Platform { media: Media::TIKTOK, number: 1 };
    pub const INSTAGRAM: Platform = Platform { media: Media::INSTAGRAM, number: 1 };
    pub const FACEBOOK: Platform = Platform { media: Media::FACEBOOK, number: 1 };
    /// Akun pertama tiap media; selalu ada.
    pub const FIRST: [Platform; 4] = [Platform::YOUTUBE, Platform::TIKTOK, Platform::INSTAGRAM, Platform::FACEBOOK];
    pub fn name(self) -> String { if self.number == 1 { self.media.name().into() } else { format!("{}_{}", self.media.name(), self.number) } }
    pub fn parse(t: &str) -> Option<Platform> {
        let of = |m: &str| Media::ALL.iter().copied().find(|x| x.name() == m);
        if let Some(media) = of(t) { return Some(Platform { media, number: 1 }) }
        let (m, n) = t.rsplit_once('_')?; let number = n.parse().ok().filter(|n| *n > 1)?;
        of(m).filter(|m| *m == Media::YOUTUBE).map(|media| Platform { media, number })
    }
    pub fn label(self) -> &'static str { self.media.label() }
}
impl Default for JobKind { fn default() -> Self { JobKind::SHORT } }
impl Default for Sex { fn default() -> Self { Sex::OTOMATIS } }
impl Default for Age { fn default() -> Self { Age::OTOMATIS } }
impl Default for TaleMode { fn default() -> Self { TaleMode::CERITA } }
impl Default for MusicWay { fn default() -> Self { MusicWay::OTOMATIS } }
impl Default for MusicMood { fn default() -> Self { MusicMood::SANTAI } }
impl Default for Platform { fn default() -> Self { Platform::YOUTUBE } }
impl Serialize for Platform { fn serialize<S: serde::Serializer>(&self, s: S) -> Result<S::Ok, S::Error> { s.serialize_str(&self.name()) } }
impl<'de> Deserialize<'de> for Platform {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> { let t = String::deserialize(d)?; Platform::parse(&t).ok_or_else(|| serde::de::Error::custom(format!("Tempat tayang {t} tidak dikenal"))) }
}
/// Daftarnya berubah selama aplikasi dipakai, jadi pilihannya ditulis di permintaan dan dicocokkan saat jawabannya diperiksa.
impl crate::base::Shape for Platform { fn schema() -> serde_json::Value { serde_json::json!({"type": "string"}) } }

/// Nilai enum tak dikenal (misalnya dari versi lebih baru) kembali ke bawaan, bukan menggagalkan seluruh data.
/// Pilihan penonton. Versi lama menyimpan satu nama saja; yang tidak dikenal dan "otomatis" dibuang.
fn several<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<Viewer>, D::Error> {
    let v = serde_json::Value::deserialize(d)?; let all = match v { serde_json::Value::Array(a) => a, one => vec![one] };
    let mut out = vec![]; for v in all.into_iter().filter_map(|x| serde_json::from_value::<Viewer>(x).ok()) { if v != Viewer::OTOMATIS && !out.contains(&v) { out.push(v) } } Ok(out)
}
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
        /// Berapa kali catatannya ikut dipakai mengerjakan tugas, dan kapan terakhir.
        used: i64 = 0, used_at: i64 = 0,
    }
    /// Skill yang disarankan untuk satu jabatan. sure: sudah diperiksa sejak dari aplikasinya, bukan temuan pencarian.
    Tip { id: String = String::new(), want: String = String::new(), about: String = String::new(), license: String = String::new(), stars: i64 = 0, sure: bool = false }
    /// Benda yang pernah dipilih untuk satu nama, supaya tidak dicari dan dipilih ulang.
    Picked { id: String = String::new(), title: String = String::new(), glb: String = String::new(), credit: String = String::new(), used: i64 = 0, at: i64 = 0 }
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
        /// Berasal dari Google Sheet pemilik; hilang dari sheet berarti tidak dipakai lagi.
        sheet: bool = false, added_at: i64 = 0,
        /// Keadaan tautannya, dan alasannya dalam satu kalimat untuk pemilik.
        #[serde(deserialize_with = "lenient")] state: LinkState = LinkState::default(), why: String = String::new(),
        /// Jumlah terjual yang ditulis pemilik di sheet, -1 bila kolomnya tidak ada.
        sold: i64 = -1,
        /// Berapa kali dicoba dikenali dan direkonstruksi, kapan terakhir dinilai, dan sasaran barunya.
        reads: i64 = 0, rounds: i64 = 0, judged_at: i64 = 0, target: String = String::new(),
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
        /// Nomor benda ke asal modelnya: nama, pustaka, dan lisensi, atau siapa yang membuatnya.
        sources: BTreeMap<i64, String> = BTreeMap::new(),
        /// Nomor bab (0 untuk video pendek) ke judul lagu latarnya, yang pembuatnya wajib disebut di keterangan.
        songs: BTreeMap<i64, String> = BTreeMap::new(),
        /// Folder film buatan Claude; "-" bila video ini memakai gambar biasa. look: gaya gambarnya, lihat looks.rs. frame: bentuk yang dipakai saat digambar.
        reel: String = String::new(), look: String = String::new(), #[serde(deserialize_with = "lenient")] frame: Frame = Frame::default(),
        /// Digambar 3D dengan Three.js. tokens: token langganan dan token AI gratis yang terpakai untuk video ini.
        solid: bool = false, tokens: i64 = 0, free_tokens: i64 = 0,
        /// Nama gaya gambarnya untuk pemilik. kept: hanya suaranya yang diganti, jadi filmnya tidak digambar ulang.
        look_name: String = String::new(), kept: bool = false,
        /// Gambar tiap adegan sudah dicocokkan dengan naskahnya.
        seen: bool = false,
        /// again: pemilik menekan Coba lagi dan hasilnya belum ada. doubt: unggahan sebelumnya mungkin sudah sampai, jadi dicek dulu di akunnya.
        again: bool = false, doubt: bool = false,
        /// Berapa kali kepala channel sudah menyuruh mengulang pekerjaan yang gagal.
        pushes: i64 = 0,
        /// Lama animasi HTML pilihan pemilik, detik; nol mengikuti animasinya.
        seconds: f64 = 0.0,
        /// Sebab TikTok di dalam aplikasi berhenti dan butuh pemilik. Kosong: belum pernah dicoba di sana.
        halt: String = String::new(),
        /// Suara yang benar-benar dipakai di videonya.
        voice: String = String::new(),
        /// Bahan fakta yang dibaca tim sebelum menulis, beserta alamatnya.
        facts: String = String::new(), fact_url: String = String::new(),
        /// Kata kunci untuk mencari fakta.
        topic: String = String::new(),
        /// Yang ditunjuk direktur untuk video ini menurut alur kerjanya, dan arahannya; kosong sebelum tim dibentuk.
        crew: Vec<Duty> = vec![], plan: String = String::new(),
        /// Pertama kali tidak ditemukan lagi di platformnya, 0 bila masih ada. stands_in: judul video terhapus yang digantikan video ini.
        missing_at: i64 = 0, stands_in: String = String::new(),
        /// Isi video panjang; kosong untuk video lain.
        tale: Option<Tale> = None,
    }
    /// Tugas satu orang di satu video. done: kapan selesai, 0 bila belum. note: masukan yang benar-benar ia berikan.
    Duty { who: String = String::new(), name: String = String::new(), title: String = String::new(), #[serde(deserialize_with = "lenient")] step: Step = Step::default(), task: String = String::new(), lead: bool = false, done: i64 = 0, note: String = String::new() }
    /// Permohonan direktur kepada pemilik ("GOD") untuk anggota yang belum ada di timnya.
    /// talent: id orang yang cocok di The Agency, kosong bila jabatannya dibuat baru. job: video yang membutuhkannya. name: nama orangnya setelah dikabulkan.
    Prayer {
        id: String = String::new(), at: i64 = 0, platform: Option<Platform> = None, by: String = String::new(), title: String = String::new(), desk: String = String::new(), why: String = String::new(),
        #[serde(deserialize_with = "lenient")] step: Step = Step::default(), talent: String = String::new(), job: String = String::new(), #[serde(deserialize_with = "lenient")] stage: PrayerStage = PrayerStage::default(),
        answered_at: i64 = 0, answer: String = String::new(), name: String = String::new(),
    }
    Snapshot { day: String = String::new(), views: i64 = 0, likes: i64 = 0, followers: i64 = 0 }
    Playbook { rules: Vec<String> = vec![], avoid: Vec<String> = vec![], version: i64 = 0, updated_at: i64 = 0, history: Vec<String> = vec![] }
    ChannelSettings {
        enabled: bool = false, niche: String = "Fakta unik dan sains sehari-hari yang bikin penasaran".into(), audience: String = "Anak muda Indonesia 16-30 tahun".into(),
        tone: String = "Santai, cepat, lucu, bahasa sehari-hari".into(), posts_per_day: i64 = 1, seconds: i64 = 30, auto_publish: bool = true,
        /// Tayang begitu selesai dirender, paling banyak sejumlah target sehari; bila mati, menunggu jam ramainya.
        instant: bool = true,
        /// Pemilik yang menekan tombol terbitnya di aplikasi platformnya sendiri; tim hanya menyiapkan video dan keterangannya.
        by_app: bool = false,
        privacy: String = "public".into(), voice: String = "Puck".into(),
        #[serde(deserialize_with = "lenient")] voice_engine: VoiceEngine = VoiceEngine::default(), #[serde(deserialize_with = "lenient")] voice_spare: VoiceSpare = VoiceSpare::default(),
        /// Catatan pemilik di papan tulis; ikut dibaca tim saat bekerja.
        board: String = String::new(),
        /// Penonton yang dituju (boleh beberapa), tipe konten, dan tampilan videonya; kosong dan OTOMATIS mengikuti yang dikenali tim dari akunnya.
        #[serde(alias = "viewer", deserialize_with = "several")] viewers: Vec<Viewer> = vec![], #[serde(deserialize_with = "lenient")] genre: Genre = Genre::default(), #[serde(deserialize_with = "lenient")] style: Style = Style::default(),
        /// Gaya gambar yang boleh dipakai film Claude, bergantian; kosong berarti dipilih tim. pixels: sisi pendek video, 0 mengikuti Pengaturan.
        looks: Vec<String> = vec![], #[serde(deserialize_with = "lenient")] frame: Frame = Frame::default(), pixels: i64 = 0,
        /// Film gambar AI dibuat 3D dengan Three.js, bukan 2D.
        solid: bool = false,
        /// Karakter bawaan yang boleh meramaikan video selain pemandu dan unggahan pemilik; 0 berarti tidak ada.
        crowd: i64 = 6,
        /// Ikon channel tampil di pojok kanan atas sepanjang video.
        logo: bool = true,
        /// Di video pendek logonya berpindah tempat supaya sulit dipotong atau ditutup pembajak.
        logo_roams: bool = true,
        /// Musik dan bunyi video pendek.
        tune: Tune = Tune::default(),
        /// Video panjang channel ini.
        long: LongPlan = LongPlan::default(),
    }
    /// Musik dan bunyi. picked: judul lagu dari katalog, loud: kerasnya musik dalam persen, effects: bunyi gerakan dan kejadian.
    Tune { #[serde(deserialize_with = "lenient")] way: MusicWay = MusicWay::default(), picked: Vec<String> = vec![], loud: i64 = 100, effects: bool = true }
    /// Pengaturan video panjang. minutes: 5 sampai 20. per_week: 0 berarti hanya bila dipesan. wish, film_uri, dan film_title dipakai untuk satu video lalu dikosongkan.
    LongPlan {
        enabled: bool = false, minutes: i64 = 10, per_week: i64 = 1, #[serde(deserialize_with = "lenient")] mode: TaleMode = TaleMode::CERITA,
        /// Temanya menurut tone::Theme, misalnya "Komedi"; kosong berarti mengikuti isi ceritanya.
        theme: String = String::new(), wish: String = String::new(),
        /// Diminta berdasarkan kisah nyata: tim mencari beritanya lebih dulu.
        truth: bool = false, people: Vec<Hero> = vec![], /** Kosong berarti suaranya mengikuti tema. */ #[serde(deserialize_with = "own_cast")] narrators: Vec<Narrator> = vec![],
        /// Cara penceritanya membawakan cerita, dan kecepatan bicaranya dalam persen.
        #[serde(deserialize_with = "lenient")] manner: Manner = Manner::default(), tempo: i64 = 100,
        /// Musik dan bunyi video panjang.
        tune: Tune = Tune::default(),
        /// Gaya Lemo-Opuscar: gambar cerita buatan sendiri (kosong mengikuti channel), atau teks dan halaman panel cerita film.
        looks: Vec<String> = vec![], /** Cerita buatan sendiri dibuat 3D. */ solid: bool = false,
        /// Film milik pemilik: berkas di ponsel atau tautan langsung. film_mine: ia menyatakan punya haknya.
        film_uri: String = String::new(), film_title: String = String::new(), film_mine: bool = false,
        /// Potongan wajah ditata seperti halaman komik di bagian yang seru.
        comic: bool = true,
    }
    /// Tokoh cerita: nama, ciri dan penampilannya, serta suaranya sendiri dari awal sampai akhir video.
    Hero { name: String = String::new(), look: String = String::new(), #[serde(deserialize_with = "lenient")] sex: Sex = Sex::default(), #[serde(deserialize_with = "lenient")] age: Age = Age::default(), voice: String = String::new() }
    /// Satu cara bercerita: sebutannya, suara Gemini, dan gaya bicaranya.
    Narrator { name: String = String::new(), voice: String = String::new(), style: String = String::new() }
    /// Isi satu video panjang. voices, theme, dan comic disalin dari pengaturan saat dipesan supaya videonya seragam.
    Tale {
        #[serde(deserialize_with = "lenient")] mode: TaleMode = TaleMode::CERITA, minutes: i64 = 10, theme: String = String::new(), truth: bool = false, comic: bool = true,
        people: Vec<Hero> = vec![], narrators: Vec<Narrator> = vec![], #[serde(deserialize_with = "lenient")] manner: Manner = Manner::default(), tempo: i64 = 100, chapters: Vec<Chapter> = vec![], movie: Option<Movie> = None,
        /// Halaman film pilihan tim yang ternyata tidak bisa dipakai.
        skipped: Vec<String> = vec![],
        /// Berita atau laman yang dipakai sebagai bahan: judul dan alamatnya.
        links: Vec<Link> = vec![],
        /// Keterangan video tanpa daftar bab dan sumbernya; bagian itu disusun setelah semua bab jadi.
        about: String = String::new(),
    }
    Link { title: String = String::new(), url: String = String::new() }
    /// Satu bab sekitar dua menit. reel: folder gambarnya, video: potongan yang sudah jadi, from dan to: bagian film yang diceritakan, detik.
    Chapter {
        title: String = String::new(), plot: String = String::new(), #[serde(deserialize_with = "lenient")] music: MusicMood = MusicMood::SANTAI, lines: Vec<Speech> = vec![], objects: Vec<Object> = vec![],
        reel: String = String::new(), video: String = String::new(), seconds: f64 = 0.0, from: f64 = 0.0, to: f64 = 0.0,
    }
    /// Satu baris narasi. name: tokoh yang mengucapkannya; kosong berarti pencerita nomor who. cuts: detik di film tempat cuplikannya dimulai. grey: adegan berdarah, warnanya dihilangkan. comic: diawali halaman komik.
    Speech { who: i64 = 0, name: String = String::new(), text: String = String::new(), shows: String = String::new(), cuts: Vec<f64> = vec![], grey: bool = false, comic: bool = false }
    /// Film yang diceritakan. mine: milik pemilik sendiri, selain itu berlisensi bebas. page: laman asalnya.
    Movie { title: String = String::new(), about: String = String::new(), uri: String = String::new(), page: String = String::new(), license: String = String::new(), credit: String = String::new(), mine: bool = false, seconds: f64 = 0.0, views: i64 = 0 }
    /// Yang dikenali tim dari akunnya. kids: YouTube sendiri menandai channel ini dibuat untuk anak.
    Nature { #[serde(deserialize_with = "lenient")] viewer: Viewer = Viewer::default(), #[serde(deserialize_with = "lenient")] genre: Genre = Genre::default(), niche: String = String::new(), why: String = String::new(), kids: bool = false, account: String = String::new(), at: i64 = 0 }
    /// Satu hal yang sedang naik, dengan angka dari sumbernya. origin: "Shorts sebidang", "Shorts umum", atau "Google".
    /// rate: tayangan per jam sejak diunggah (hanya Shorts), views: tayangan atau jumlah pencarian, news: judul berita yang menjelaskannya.
    Hot { title: String = String::new(), origin: String = String::new(), url: String = String::new(), views: i64 = 0, rate: i64 = 0, at: i64 = 0, news: String = String::new() }
    /// Akun contoh dari pemilik. usual: rata-rata tayangan yang terbaca, window: hanya bisa dibaca dari halamannya, pattern: kenapa videonya ramai.
    Rival {
        id: String = String::new(), url: String = String::new(), name: String = String::new(), usual: i64 = 0, top: Vec<Hot> = vec![], pattern: String = String::new(), window: bool = false,
        read_at: i64 = 0, learned_at: i64 = 0, studied: Vec<String> = vec![], error: String = String::new(), tries: i64 = 0,
    }
    /// Kapan satu Shorts yang sedang naik diunggah, dan secepat apa ditonton. Bahan jam FYP.
    Beat { id: String = String::new(), at: i64 = 0, rate: i64 = 0 }
    /// Catatan pemilik di papan tulis yang terakhir dibaca direktur. done: yang benar-benar dilakukan karenanya.
    Heed { text: String = String::new(), at: i64 = 0, reply: String = String::new(), done: Vec<String> = vec![], tries: i64 = 0 }
    Channel {
        platform: Platform = Platform::YOUTUBE, settings: ChannelSettings = ChannelSettings::default(), ideas: Vec<Idea> = vec![], researched_at: i64 = 0,
        hours: Vec<HourScore> = vec![], hours_note: String = String::new(), hours_at: i64 = 0, playbook: Playbook = Playbook::default(),
        snapshots: Vec<Snapshot> = vec![], metrics_at: i64 = 0, /** Jatah unggahnya habis sampai saat ini. */ held_until: i64 = 0, account_name: String = String::new(),
        /// Isi halaman tren yang terakhir tampil di layar kantor; ikut dibaca Periset Tren.
        seen: String = String::new(), seen_at: i64 = 0,
        nature: Nature = Nature::default(),
        /// Nama panggilan dari pemilik sebelum akunnya terhubung.
        title: String = String::new(),
        /// Gambar logo pilihan pemilik, dan foto profil akunnya yang dipakai bila tidak ada pilihan. face: alamat asal foto itu.
        logo: String = String::new(), avatar: String = String::new(), face: String = String::new(),
        /// Yang sedang naik menurut pemantauan terakhir, sebab bila sumbernya tidak terbaca, dan judul-judul yang sudah dipakai riset terakhir.
        trends: Vec<Hot> = vec![], trends_at: i64 = 0, trouble: String = String::new(), studied: Vec<String> = vec![],
        /// Akun contoh, dan judul ide yang ditolak pemilik.
        rivals: Vec<Rival> = vec![], refused: Vec<String> = vec![],
        beats: Vec<Beat> = vec![], tried_at: i64 = 0, pushed_at: i64 = 0,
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
        /// Tim gudang boleh mencari dan mendaftar repositori model 3D gratis di GitHub sendiri.
        scouting: bool = true,
        claude_model: String = "sonnet".into(),
        /// Model ChatGPT untuk tugas tim, kosong berarti dipilihkan Codex; dan apakah ChatGPT didahulukan daripada Claude.
        gpt_model: String = "gpt-6.2-sol".into(), gpt_first: bool = false,
        country: String = "ID".into(), language: String = "Bahasa Indonesia".into(), full_hd: bool = true,
        #[serde(deserialize_with = "lenient")] tool: Tool = Tool::default(),
        board: String = String::new(),
        /// Layar di kantor 3D memuat halaman web sungguhan.
        live_screens: bool = true,
        /// Target uang dari pemilik ("GOD"), 0 bila belum diisi.
        god_amount: i64 = 0, #[serde(deserialize_with = "lenient")] god_period: Period = Period::default(),
        /// Obrolan dan rapat antarkaryawan dibatasi supaya jatah AI dipakai untuk videonya.
        saver: bool = true,
        /// Google Sheet berisi tautan afiliasi, berapa tautan yang dijadwalkan tiap channel per hari, dan channel tujuannya (kosong: semua yang menyala).
        sheet: String = String::new(), links_per_day: i64 = 1, sheet_platforms: Vec<Platform> = vec![],
    }
    /// Hasil pembacaan sheet terakhir. at: kapan berhasil dibaca, changed_at: kapan isinya terakhir berubah.
    SheetState { url: String = String::new(), at: i64 = 0, changed_at: i64 = 0, rows: i64 = 0, error: String = String::new(), mark: String = String::new() }
    /// Keadaan model gratis OpenRouter. blocked_until diisi saat jatah harian habis atau semua model sibuk.
    FreeAi {
        day: String = String::new(), calls: i64 = 0, switches: i64 = 0, last_model: String = String::new(), models: Vec<String> = vec![], /** Model gratis di OpenCode. */ open_code: Vec<String> = vec![],
        refreshed_at: i64 = 0, blocked_until: i64 = 0, note: String = String::new(),
        /// Pekerjaan yang hari ini diambil alih Claude lewat akun pemilik, dan token yang dipakainya.
        claude_calls: i64 = 0, claude_tokens: i64 = 0, gpt_calls: i64 = 0, gpt_tokens: i64 = 0,
        /// Kerja tiap AI gratis hari ini, menurut namanya.
        crew: BTreeMap<String, Mate> = BTreeMap::new(),
    }
    /// rest_until: sedang istirahat sampai saat itu karena alasan di note.
    Mate { calls: i64 = 0, model: String = String::new(), rest_until: i64 = 0, note: String = String::new() }
    /// Satu isi gudang aset pemilik: tautan, repositori, atau berkas. some: contoh nama isinya, credit: pembuat yang harus disebut.
    Asset {
        id: String = String::new(), at: i64 = 0, url: String = String::new(), title: String = String::new(), note: String = String::new(),
        #[serde(deserialize_with = "lenient")] stage: AssetStage = AssetStage::DONE, error: String = String::new(),
        license: String = String::new(), credit: String = String::new(), models: i64 = 0, materials: i64 = 0, particles: i64 = 0, some: Vec<String> = vec![],
        /// Berapa kali isinya dipakai di video.
        used: i64 = 0,
        /// Ditambahkan tim gudang sendiri, dan kapan isinya terakhir didaftar ulang.
        auto: bool = false, checked: i64 = 0,
    }
    /// Benda 3D dari pemilik yang ditaruh di kantor. room: nama ruangannya, how: cara tim memakainya, find: namanya dalam bahasa Inggris.
    /// size: tinggi dalam meter. x: meter dari tengah ruangan, z: meter dari tepi depannya, turn: derajat. color kosong berarti warna aslinya.
    Thing {
        id: String = String::new(), at: i64 = 0, room: String = String::new(), file: String = String::new(), title: String = String::new(),
        name: String = String::new(), find: String = String::new(), #[serde(deserialize_with = "lenient")] kind: ThingKind = ThingKind::BENDA, #[serde(deserialize_with = "lenient")] motion: Drift = Drift::DIAM,
        usable: bool = false, how: String = String::new(), size: f64 = 0.8, x: f64 = 0.0, z: f64 = 0.0, turn: f64 = 0.0, color: String = String::new(), glow: bool = false,
        /// Sudah dikenali AI. note: jawaban AI yang terakhir untuk pemilik.
        known: bool = false, note: String = String::new(),
    }
    AppState {
        things: Vec<Thing> = vec![],
        company: CompanySettings = CompanySettings::default(),
        channels: Vec<Channel> = Platform::FIRST.iter().map(|p| Channel { platform: *p, ..Default::default() }).collect(),
        staff: Vec<Employee> = vec![], jobs: Vec<Job> = vec![], log: Vec<LogEntry> = vec![], report: Option<DailyReport> = None,
        ai: FreeAi = FreeAi::default(), sources: Vec<ClipSource> = vec![], products: Vec<Product> = vec![], sheet: SheetState = SheetState::default(), talks: Vec<Talk> = vec![],
        desks: BTreeMap<String, Desk> = BTreeMap::new(), incomes: Vec<Income> = vec![], strategy: Option<Strategy> = None, wishes: Vec<Wish> = vec![],
        lessons: Vec<Lesson> = vec![], trained_at: i64 = 0, skills: Vec<Skill> = vec![], prayers: Vec<Prayer> = vec![], assets: Vec<Asset> = vec![],
        /// Pemandu 3D di dalam video menurut nama platform; kunci kosong berlaku untuk semua channel.
        mascots: BTreeMap<String, String> = BTreeMap::new(),
        /// Pemain tambahan di dalam video menurut nama platform; kunci kosong berlaku untuk semua channel.
        casts: BTreeMap<String, Vec<String>> = BTreeMap::new(),
        /// Yang diketahui tentang tiap berkas karakter unggahan, menurut alamat berkasnya.
        figures: BTreeMap<String, Figure> = BTreeMap::new(),
        /// Skill yang disarankan tiap jabatan dan kapan terakhir diperbarui.
        tips: BTreeMap<String, Vec<Tip>> = BTreeMap::new(), tips_at: BTreeMap<String, i64> = BTreeMap::new(),
        /// Channel lama sudah dipindahkan ke tampilan film 2D.
        filmed: bool = false,
        /// Benda yang sudah pernah dipakai menurut namanya.
        picked: BTreeMap<String, Picked> = BTreeMap::new(),
        /// Yang sudah dicari tim gudang dan pemasang skill beserta waktunya, dan pustaka yang dibuang pemilik.
        tried: BTreeMap<String, i64> = BTreeMap::new(), gone: Vec<String> = vec![],
        /// Berkas karakter lama yang menunggu dibuang.
        stale: Vec<String> = vec![],
        /// Catatan pemilik yang sudah ditangani, menurut nama platform; kunci kosong untuk papan kantor pusat. board_at: kapan papan mana pun terakhir ditulis.
        notes: BTreeMap<String, Heed> = BTreeMap::new(), board_at: i64 = 0, pushed_at: i64 = 0,
    }
    /// Pekerjaan yang sedang berlangsung; tidak disimpan karena hilang saat proses mati.
    Working { task: String = String::new(), since: i64 = 0 }
}
impl Default for VoiceEngine { fn default() -> Self { VoiceEngine::STUDIO } }
impl Default for VoiceSpare { fn default() -> Self { VoiceSpare::AI } }
impl Default for Tool { fn default() -> Self { Tool::BLENDER } }

impl AppState {
    pub fn channel(&self, p: Platform) -> &Channel { self.channels.iter().find(|c| c.platform == p).expect("channel ada selama masih dipakai") }
    pub fn channel_mut(&mut self, p: Platform) -> &mut Channel { self.channels.iter_mut().find(|c| c.platform == p).expect("channel ada selama masih dipakai") }
    pub fn employee(&self, p: Option<Platform>, r: Role) -> Employee { self.staff.iter().find(|e| e.platform == p && e.role == r).cloned().expect("karyawan inti selalu ada") }
    pub fn job(&self, id: &str) -> Option<&Job> { self.jobs.iter().find(|j| j.id == id) }
    pub fn job_mut(&mut self, id: &str) -> Option<&mut Job> { self.jobs.iter_mut().find(|j| j.id == id) }
    pub fn source(&self, id: &str) -> Option<&ClipSource> { self.sources.iter().find(|s| s.id == id) }
    pub fn source_mut(&mut self, id: &str) -> Option<&mut ClipSource> { self.sources.iter_mut().find(|s| s.id == id) }
    pub fn product(&self, id: &Option<String>) -> Option<&Product> { id.as_ref().and_then(|i| self.products.iter().find(|p| &p.id == i)) }
}
impl AppState {
    /// Yang sudah dipetik karyawan ini dari repositori yang dipelajarinya.
    /// Catatan belajar yang ikut dibaca untuk satu tugas. Yang punya banyak skill hanya membawa yang paling cocok, supaya tokennya tidak membengkak.
    pub fn studying(&self, e: &Employee, about: &str) -> Vec<&Skill> {
        const CARRY: usize = 4;
        let mut all: Vec<&Skill> = e.skills.iter().filter_map(|id| self.skills.iter().find(|s| &s.id == id)).filter(|s| s.notes.get(&e.title).is_some_and(|n| !n.text.is_empty())).collect();
        if all.len() > CARRY {
            let about = about.to_lowercase(); let fits = |s: &Skill| { let mut w: Vec<String> = format!("{} {} {}", s.want, s.title, s.notes[&e.title].text).to_lowercase().split(|c: char| !c.is_alphanumeric()).filter(|w| w.chars().count() > 3).map(String::from).collect(); w.sort(); w.dedup(); let n = w.len().max(1); w.iter().filter(|w| about.contains(w.as_str())).count() * 1000 / n };
            all.sort_by_cached_key(|s| std::cmp::Reverse(fits(s))); all.truncate(CARRY);
        }
        all
    }
    pub fn studied(&self, e: &Employee, about: &str) -> String {
        let all: Vec<String> = self.studying(e, about).into_iter().map(|s| format!("{}:\n{}", s.title, s.notes[&e.title].text)).collect();
        if all.is_empty() { String::new() } else { format!("Keahlian yang kamu pelajari sendiri, terapkan bila cocok dengan tugasnya. Ini hanya teknik kerja; tugas, format jawaban, dan larangan di instruksi lain selalu menang:\n<keahlian>\n{}\n</keahlian>\n", all.join("\n")) }
    }
}
impl Job {
    /// Folder animasi HTML yang dibawa pemilik sendiri; gambarnya direkam apa adanya.
    pub fn html(&self) -> bool { self.reel.len() > 1 && std::path::Path::new(&self.reel).join("animasi.html").exists() }
    /// Folder film buatan Claude untuk video ini.
    pub fn page(&self) -> Option<&std::path::Path> { Some(std::path::Path::new(&self.reel)).filter(|d| self.reel.len() > 1 && d.join("film.js").exists()) }
}
/// Empat suara bawaan sampai versi 5.2. Suara keduanya selalu tegang, apa pun temanya.
fn first_cast() -> Vec<Narrator> {
    [("Pencerita", "Charon", "tenang dan hangat, seperti pendongeng yang dekat dengan pendengarnya"), ("Suara tegang", "Enceladus", "pelan, berbisik, dan menegangkan"),
     ("Tokoh pertama", "Kore", "sebagai tokoh cerita, percakapan alami penuh perasaan"), ("Tokoh kedua", "Puck", "sebagai tokoh cerita lain, percakapan alami dan bersemangat")]
        .map(|(n, v, s)| Narrator { name: n.into(), voice: v.into(), style: s.into() }).into()
}
/// Yang masih bawaan lama dianggap belum dipilih pemilik.
fn own_cast<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<Narrator>, D::Error> { let v: Vec<Narrator> = lenient(d)?; Ok(if v == first_cast() { vec![] } else { v }) }
impl Tale {
    /// Suara satu baris: milik tokohnya, atau pencerita. Nomor yang tidak ada dibacakan pencerita utama.
    pub fn voice(&self, l: &Speech) -> Narrator {
        let mut all = self.cast();
        if let Some(h) = self.people.iter().find(|h| !l.name.is_empty() && h.name == l.name && !h.voice.is_empty()) {
            return Narrator { name: h.name.clone(), voice: h.voice.clone(), style: all.iter().skip(2).find(|n| n.voice == h.voice).map_or("percakapan alami, sesuai perasaannya".into(), |n| n.style.clone()) }
        }
        let i = usize::try_from(l.who - 1).ok().filter(|i| *i < all.len()).unwrap_or(0); all.swap_remove(i)
    }
    /// Perawakan dan kecepatan suara satu baris, untuk audio::reshape: umur tokohnya, atau tempo pencerita yang ikut berubah menurut isi kalimatnya.
    pub fn shape(&self, l: &Speech) -> (f32, f32) {
        if let Some(h) = self.people.iter().find(|h| !l.name.is_empty() && h.name == l.name && !h.voice.is_empty()) { return crate::voices::shape(h) }
        // Cerita gelap melambat di saat genting, yang lain justru memburu.
        let (stir, slow) = (crate::foley::stir(&l.text), self.manner == Manner::TEGANG || self.manner == Manner::OTOMATIS && crate::tone::Theme::of(&self.theme).is_some_and(|t| t.dark()));
        (1.0, self.tempo.clamp(80, 125) as f32 / 100.0 * (1.0 + if slow { -stir * 0.1 } else { stir * 0.12 }.clamp(-0.05, 0.06)))
    }
    /// Memberi suara kepada tokoh yang belum punya.
    pub fn settle(&mut self) { let cast = self.cast(); crate::voices::assign(&mut self.people, &cast) }
    /// Nomor pencerita dan nama tokoh untuk pembicara yang ditulis AI atau dipilih pemilik. Nama yang belum dikenal menjadi tokoh baru dengan suara sendiri, bukan meminjam suara orang lain.
    pub fn speaker(&mut self, said: &str) -> (i64, String) {
        let said = said.trim(); let low = said.to_lowercase(); let cast = self.cast(); let second = cast.get(1).is_some_and(|n| n.name.to_lowercase() == low) || low == "2" && cast.len() > 1;
        if self.film() || said.is_empty() || cast.first().is_some_and(|n| n.name.to_lowercase() == low) { return (1, String::new()) } if second { return (2, String::new()) } if low.parse::<i64>().is_ok() { return (1, String::new()) }
        if let Some(i) = crate::voices::find(&self.people, said) { self.settle(); return (1, self.people[i].name.clone()) }
        if ["pencerita", "narator", "narrator"].iter().any(|w| low.contains(w)) || self.people.len() >= 40 { return (1, String::new()) }
        let name: String = said.chars().take(40).collect(); self.people.push(Hero { name: name.clone(), ..Default::default() }); self.settle(); (1, name)
    }
    /// Sebutan pembicara satu baris, sama dengan yang dikenali [Tale::speaker].
    pub fn called(&self, l: &Speech) -> String { if l.name.is_empty() { self.voice(l).name } else { l.name.clone() } }
    /// Suara yang dipakai: pilihan pemilik, atau menurut temanya. Cerita film selalu satu suara.
    pub fn cast(&self) -> Vec<Narrator> { let mut all = if self.narrators.is_empty() { crate::tone::cast(&self.theme) } else { self.narrators.clone() }; if let Some(s) = self.manner.style() { for n in all.iter_mut().take(2) { n.style = s.into() } } if self.film() { all.truncate(1) } all }
    pub fn film(&self) -> bool { self.mode == TaleMode::FILM }
    /// Banyaknya pekerjaan yang sudah tersimpan; bertambah berarti videonya maju.
    pub fn progress(&self) -> usize { usize::from(self.movie.as_ref().is_some_and(|m| m.seconds > 0.0)) + self.chapters.iter().map(|c| 1 + usize::from(!c.lines.is_empty()) + usize::from(!c.reel.is_empty()) + usize::from(!c.video.is_empty())).sum::<usize>() }
}
impl Step {
    /// Jabatan inti yang mengerjakannya bila direktur tidak menunjuk orang lain.
    pub fn core(self) -> Role {
        match self { Step::FAKTA => Role::TREND, Step::NASKAH => Role::WRITER, Step::ADEGAN => Role::DIRECTOR, Step::MUTU => Role::QC, Step::MODEL => Role::MODELER, Step::RENDER => Role::RENDER, Step::TAYANG => Role::PUBLISHER }
    }
}
impl Stage {
    pub fn work(self) -> Option<Step> {
        Some(match self { Stage::SCRIPT => Step::NASKAH, Stage::STORYBOARD => Step::ADEGAN, Stage::QC => Step::MUTU, Stage::MODEL => Step::MODEL, Stage::RENDER => Step::RENDER, Stage::READY | Stage::UPLOADING => Step::TAYANG, _ => return None })
    }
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
            Stage::IDEA => "ide", Stage::SCRIPT => "naskah", Stage::STORYBOARD => "storyboard", Stage::QC => "kontrol mutu", Stage::MODEL => "gambar benda", Stage::RENDER => "render",
            Stage::APPROVAL => "izin pemilik", Stage::READY => "siap tayang", Stage::UPLOADING => "unggah", Stage::LIVE => "tayang", Stage::SHARE => "siap dibagikan", Stage::FAILED => "gagal", Stage::REMOVED => "dihapus",
        }
    }
    /// Masih bisa dikerjakan tim tanpa pemilik.
    pub fn open(self) -> bool { !matches!(self, Stage::LIVE | Stage::FAILED | Stage::APPROVAL | Stage::SHARE | Stage::REMOVED) }
    pub fn thinking(self) -> bool { matches!(self, Stage::IDEA | Stage::SCRIPT | Stage::STORYBOARD | Stage::QC) }
}
impl AppState {
    pub fn size(&self, file: Option<&String>) -> f64 { file.and_then(|f| self.figures.get(f)).map_or(1.0, |f| f.size) }
    pub fn mascot(&self, p: Platform) -> Option<&String> { self.mascots.get(&p.name()).or_else(|| self.mascots.get("")).filter(|f| std::path::Path::new(f).exists()) }
}
/// Satu karakter yang bisa tampil di video. file kosong: robot bawaan yang diwarnai [color].
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Member { pub name: String, pub file: String, pub size: f64, pub color: u32 }
/// Karakter terbanyak di satu adegan selain pemandunya.
pub const CROWD: usize = 12;
pub const ROBOTS: [(&str, u32); CROWD] = [("robot merah", 0xE94B4B), ("robot biru", 0x3D7BF2), ("robot hijau", 0x35B96B), ("robot kuning", 0xF4B72E), ("robot ungu", 0x9A5CF0), ("robot oranye", 0xF47B2A),
    ("robot toska", 0x1FB8B0), ("robot merah muda", 0xF0689F), ("robot putih", 0xE9EDF5), ("robot cokelat", 0x9C6B45), ("robot hitam", 0x3A4256), ("robot langit", 0x67C8F5)];
impl AppState {
    /// Semua pemain channel ini selain pemandunya: unggahan pemilik lebih dulu, lalu robot bawaan.
    pub fn troupe(&self, p: Platform) -> Vec<Member> {
        let guide = self.mascot(p); let mut all: Vec<Member> = vec![];
        for f in self.casts.get(&p.name()).into_iter().chain(self.casts.get("")).flatten() {
            if Some(f) == guide || all.iter().any(|m| &m.file == f) || !std::path::Path::new(f).exists() { continue }
            let fig = self.figures.get(f); let name = fig.map(|x| if x.persona.name.is_empty() { x.title.split('.').next().unwrap_or("").to_string() } else { x.persona.name.clone() }).filter(|n| !n.trim().is_empty()).unwrap_or_else(|| "karakter".into());
            let same = all.iter().filter(|m| m.name == name || m.name.starts_with(&format!("{name} "))).count();
            all.push(Member { name: if same == 0 { name } else { format!("{name} {}", same + 1) }, file: f.clone(), size: self.size(Some(f)), color: 0 });
        }
        for (name, color) in ROBOTS.iter().take(self.channel(p).settings.crowd.clamp(0, CROWD as i64) as usize) { all.push(Member { name: (*name).into(), file: String::new(), size: 1.0, color: *color }) }
        all.truncate(CROWD); all
    }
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
/// Nomor benda tambahan ke-[k] milik adegan [shot] di Job::models; benda utamanya memakai nomor adegan itu sendiri.
pub fn slot(shot: usize, k: usize) -> i64 { (shot + (k + 1) * 1000) as i64 }
/// Paling banyak benda tambahan di satu adegan; lebih dari ini layar tegak jadi sesak.
pub const EXTRAS: usize = 3;
impl Job {
    /// Naskah dengan nama pembuat model di caption, sesuai syarat lisensinya.
    pub fn post(&self) -> Option<Script> {
        let mut s = self.script.clone()?;
        let names: std::collections::BTreeSet<&String> = self.credits.values().collect();
        if !names.is_empty() { s.caption = format!("{}{}{}", s.caption.trim(), CREDITS[usize::from(self.models.values().any(|f| f.ends_with(".svg")))], names.into_iter().cloned().collect::<Vec<_>>().join("; ")) }
        if let Some(x) = crate::music::credit(self.songs.values()) { s.caption = format!("{}{}{x}", s.caption.trim(), CREDITS[2]) }
        Some(s)
    }
}
/// Pembuka daftar pembuat di caption: model 3D, gambar 2D, lalu musik.
pub const CREDITS: [&str; 3] = ["\n\nModel 3D: ", "\n\nGambar benda: ", "\n\nMusik: "];
impl Platform { pub fn video_name(self) -> &'static str { match self.media { Media::YOUTUBE => "Shorts", Media::TIKTOK => "Video", Media::INSTAGRAM | Media::FACEBOOK => "Reels" } } }

impl AppState {
    pub fn has(&self, p: Platform) -> bool { self.channels.iter().any(|c| c.platform == p) }
    pub fn on(&self, p: Platform) -> bool { self.channels.iter().any(|c| c.platform == p && c.settings.enabled) }
    /// Semua kantor mati: tidak ada satu pun yang boleh bekerja.
    pub fn closed(&self) -> bool { !self.channels.iter().any(|c| c.settings.enabled) }
    /// Sebutan channel; namanya ikut disebut hanya bila medianya punya lebih dari satu.
    pub fn called(&self, p: Platform) -> String {
        if self.channels.iter().filter(|c| c.platform.media == p.media).count() < 2 { return p.label().into() }
        match self.channels.iter().find(|c| c.platform == p).map(Channel::name).filter(|n| !n.is_empty()) { Some(n) => format!("{} {n}", p.label()), None => format!("{} {}", p.label(), p.number) }
    }
}
impl Channel {
    pub fn name(&self) -> String { if self.account_name.is_empty() { self.title.clone() } else { self.account_name.clone() } }
    /// Pilihan pemilik lebih dulu, lalu yang dikenali dari akunnya; tidak pernah kosong.
    pub fn viewers(&self) -> Vec<Viewer> {
        if !self.settings.viewers.is_empty() { return self.settings.viewers.clone() }
        vec![if self.nature.kids { Viewer::ANAK } else if self.nature.viewer != Viewer::OTOMATIS { self.nature.viewer } else { Viewer::UMUM }]
    }
    /// Anak termasuk yang dituju, jadi seluruh isinya harus aman untuk anak walau penonton lainnya dewasa.
    pub fn kids(&self) -> bool { self.viewers().contains(&Viewer::ANAK) }
    /// Sebutan semua penontonnya dalam satu kalimat.
    pub fn crowd(&self) -> String { self.viewers().iter().map(|v| v.label()).collect::<Vec<_>>().join(", ") }
    pub fn genre(&self) -> Genre { if self.settings.genre != Genre::OTOMATIS { self.settings.genre } else if self.nature.genre != Genre::OTOMATIS { self.nature.genre } else { Genre::EDUKASI } }
    /// Niche tulisan pemilik; bila masih bawaan, dipakai yang dikenali dari akunnya.
    pub fn niche(&self) -> &str { if self.settings.niche == ChannelSettings::default().niche && !self.nature.niche.is_empty() { &self.nature.niche } else { &self.settings.niche } }
    /// Penonton tulisan pemilik; yang masih bawaan tidak boleh berlawanan dengan jenis channelnya.
    pub fn audience(&self) -> String { if self.settings.audience == ChannelSettings::default().audience && self.viewers() != [Viewer::UMUM] { self.crowd() } else { self.settings.audience.clone() } }
    /// Berkas logo untuk videonya; None bila dimatikan atau belum ada gambarnya.
    pub fn badge(&self) -> Option<&str> { if !self.settings.logo { return None } [&self.logo, &self.avatar].into_iter().find(|f| !f.is_empty() && std::path::Path::new(f.as_str()).exists()).map(String::as_str) }
    /// Film 2D yang disusun storyboard ninja; juga cadangan bila Claude sedang tidak bisa menggambar filmnya.
    pub fn anime(&self) -> bool { matches!(self.settings.style, Style::OTOMATIS | Style::CLAUDE | Style::ANIME) }
    /// Bentuk videonya. Facebook Reels hanya menerima yang tegak.
    pub fn frame(&self) -> Frame { if self.platform.media == Media::FACEBOOK { Frame::TEGAK } else { self.settings.frame } }
    /// Filmnya digambar Claude menurut naskahnya; tampilan bawaan semua channel.
    pub fn drawn(&self) -> bool { matches!(self.settings.style, Style::OTOMATIS | Style::CLAUDE) }
    /// Pemilik sendiri yang memilih gayanya, jadi tidak pernah diganti gaya lain.
    pub fn firm(&self) -> bool { self.settings.style == Style::CLAUDE || self.settings.style == Style::OTOMATIS && !self.settings.looks.is_empty() }
    /// Benda dan karakter 3D yang digambar sebagai kartun.
    pub fn flat(&self) -> bool { self.settings.style == Style::DATAR }
    pub fn neon(&self) -> bool {
        self.settings.style == Style::NEON
    }
    /// Aturan isi untuk jenis penontonnya; ikut dibaca semua yang membuat videonya.
    pub fn manner(&self) -> String {
        let all = self.viewers(); let mut t = all.iter().map(|v| Self::rule(*v)).collect::<Vec<_>>().join("\n");
        if all.len() > 1 { t += "\nPenontonnya beberapa kelompok: tiap video boleh mengutamakan salah satunya dan bergantian, tetapi tetap pantas untuk semuanya. Larangan untuk anak, bila ada, berlaku di semua video." } t
    }
    fn rule(v: Viewer) -> &'static str {
        match v {
            Viewer::ANAK => "Penontonnya anak-anak: kata yang sangat sederhana, kalimat paling banyak 10 kata, nada ceria dan lembut, tokoh dan benda ramah berwarna cerah, satu hal kecil yang dipelajari. Dilarang: hal menakutkan, kekerasan, darah, sindiran, tantangan berbahaya, ajakan membeli, ajakan berkomentar atau berlangganan, dan meminta data pribadi.",
            Viewer::REMAJA => "Penontonnya remaja: tempo cepat, contoh dari sekolah, gim, musik, dan pergaulan. Hindari rokok, alkohol, judi, dan tantangan berbahaya.",
            Viewer::DEWASA => "Penontonnya orang dewasa: langsung ke manfaat, contoh dari pekerjaan, uang, rumah, dan kesehatan, istilah secukupnya. Jangan kekanak-kanakan; tetap patuhi aturan platform.",
            Viewer::MAHASISWA => "Penontonnya mahasiswa dan anak muda: cepat, cerdas, sedikit humor, contoh dari kuliah, kos, kerja pertama, dan uang saku.",
            Viewer::PEKERJA => "Penontonnya pekerja dan pebisnis: hasil dan angka lebih dulu, contoh dari kantor, usaha, pelanggan, dan waktu. Tanpa janji untung.",
            Viewer::ORANG_TUA => "Penontonnya orang tua: contoh dari mengasuh anak dan mengurus rumah, praktis, menenangkan, tanpa menghakimi.",
            Viewer::LANSIA => "Penontonnya lansia: tempo pelan, kata umum tanpa istilah asing, tulisan besar, contoh dari kesehatan harian, keluarga, dan kenangan.",
            Viewer::KELUARGA => "Ditonton bersama keluarga: hangat, aman untuk semua umur, contoh dari rumah.",
            Viewer::UMUM | Viewer::OTOMATIS => "Penontonnya semua umur: jelas, aman, dan tidak menyinggung.",
        }
    }
}
