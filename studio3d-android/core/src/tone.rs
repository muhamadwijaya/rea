//! Tema video panjang. Satu pilihan menentukan nada naskah, suara pencerita dan pemerannya, serta suasana musiknya, jadi hanya film horor yang terdengar seram.
use crate::model::{MusicMood, Narrator};
use crate::names;
use MusicMood as M;

names! {
    Theme {
        EDUKASI = "Edukasi", SEJARAH = "Sejarah", PETUALANGAN = "Petualangan", DRAMA = "Drama", KOMEDI = "Komedi", KELUARGA = "Keluarga", MOTIVASI = "Motivasi", FANTASI = "Fantasi",
        FIKSI_ILMIAH = "Fiksi ilmiah", AKSI = "Aksi", ROMANSA = "Romansa", KRIMINAL = "Kriminal", MISTERI = "Misteri", HOROR = "Horor"
    }
}

names! {
    /// Cara pencerita membawakan ceritanya. OTOMATIS mengikuti tema.
    Manner { OTOMATIS = "Ikuti tema", MEMIKAT = "Memikat", AKRAB = "Akrab", TEGANG = "Menegangkan", SEMANGAT = "Semangat", DOKUMENTER = "Dokumenter", DONGENG = "Dongeng", JENAKA = "Jenaka" }
}
impl Default for Manner { fn default() -> Self { Manner::OTOMATIS } }
impl Manner {
    /// Arahan untuk mesin suaranya; None berarti gaya milik suaranya sendiri.
    pub fn style(self) -> Option<&'static str> {
        Some(match self {
            Manner::OTOMATIS => return None, Manner::MEMIKAT => "memikat dan penuh rasa ingin tahu, seperti membocorkan rahasia besar", Manner::AKRAB => "akrab dan spontan, seperti bercerita ke sahabat", Manner::TEGANG => "pelan dan menahan napas, lalu menekan saat genting",
            Manner::SEMANGAT => "bersemangat dan penuh tenaga, makin lama makin seru", Manner::DOKUMENTER => "berwibawa dan jernih, seperti narator dokumenter bioskop", Manner::DONGENG => "hangat dan penuh takjub, seperti pendongeng", Manner::JENAKA => "jenaka dan ekspresif, seperti menahan tawa",
        })
    }
    /// Arahan untuk penulis naskahnya.
    pub fn script(self) -> &'static str {
        match self {
            Manner::OTOMATIS => "", Manner::MEMIKAT => "Penceritanya membuka satu rahasia kecil setiap kali, dan menahan yang terbesar. ", Manner::AKRAB => "Penceritanya bicara ke satu orang, santai, dengan celetukan dan reaksi pribadi. ", Manner::TEGANG => "Penceritanya menahan informasi, memberi tahu bahaya sebelum tokohnya tahu. ",
            Manner::SEMANGAT => "Penceritanya antusias, kalimatnya aktif, tiap kejadian terasa lebih besar dari sebelumnya. ", Manner::DOKUMENTER => "Penceritanya tenang dan tepat, memakai rincian nyata yang mengejutkan. ", Manner::DONGENG => "Penceritanya memakai gambaran yang indah dan pengulangan kecil khas dongeng. ", Manner::JENAKA => "Penceritanya mengomentari kejadian dengan perbandingan konyol, tanpa merendahkan siapa pun. ",
        }
    }
}

impl Theme {
    /// Tema dari tulisan pemilik atau jawaban AI; None bila bebas atau tidak dikenal.
    pub fn of(text: &str) -> Option<Theme> { let t = text.trim().to_lowercase().replace('_', " "); Theme::ALL.iter().copied().find(|x| x.label().to_lowercase() == t || x.name().to_lowercase().replace('_', " ") == t) }
    /// Boleh menakutkan.
    pub fn dark(self) -> bool { matches!(self, Theme::HOROR | Theme::MISTERI | Theme::KRIMINAL) }
    /// Cara bercerita, untuk penulis naskahnya.
    pub fn manner(self) -> &'static str {
        match self {
            Theme::EDUKASI => "menjelaskan dengan jernih dan antusias lewat contoh nyata, penuh rasa ingin tahu", Theme::SEJARAH => "khidmat dan berwibawa seperti film dokumenter, dengan rincian zamannya", Theme::PETUALANGAN => "penuh semangat dan rasa takjub menemukan hal baru",
            Theme::DRAMA => "dekat dengan perasaan tokohnya, tulus, dan tidak berlebihan", Theme::KOMEDI => "ringan dan jenaka, dengan kejadian konyol dan celetukan", Theme::KELUARGA => "hangat, ramah, dan ceria, aman ditonton anak", Theme::MOTIVASI => "jujur tentang susahnya, lalu membangkitkan semangat",
            Theme::FANTASI => "ajaib dan penuh imajinasi seperti dongeng", Theme::FIKSI_ILMIAH => "takjub pada teknologi dan akibatnya, masuk akal", Theme::AKSI => "cepat dan padat, kalimat pendek, bahaya yang jelas", Theme::ROMANSA => "lembut, manis, dan malu-malu",
            Theme::KRIMINAL => "teliti seperti penyelidik, petunjuk dibuka satu per satu", Theme::MISTERI => "tenang dan penuh teka-teki, penonton ikut menebak", Theme::HOROR => "mencekam dan perlahan, rasa takut dibangun dari hal kecil",
        }
    }
    /// Empat suara tema ini: pencerita, suara kedua pencerita yang sejenis supaya tidak terdengar berganti orang, lalu tokoh perempuan dan laki-laki pertama. Tokoh berikutnya mendapat suaranya dari voices::assign.
    fn cast(self) -> [(&'static str, &'static str, &'static str); 4] {
        const ONE: &str = "Tokoh perempuan"; const TWO: &str = "Tokoh laki-laki";
        match self {
            Theme::EDUKASI => [("Pencerita", "Rasalgethi", "jelas dan antusias, seperti guru favorit"), ("Suara penasaran", "Umbriel", "ingin tahu dan ceria, mengajak berpikir"), (ONE, "Autonoe", "ramah dan lugas"), (TWO, "Achird", "ramah dan santai")],
            Theme::SEJARAH => [("Pencerita", "Charon", "berwibawa dan khidmat, seperti narator dokumenter"), ("Suara saksi", "Alnilam", "mengenang dengan hormat"), (ONE, "Kore", "tegas dan bermartabat"), (TWO, "Orus", "mantap dan bermartabat")],
            Theme::PETUALANGAN => [("Pencerita", "Alnilam", "bersemangat dan penuh takjub"), ("Suara bersemangat", "Fenrir", "cepat dan berapi-api"), (ONE, "Zephyr", "cerah, berani, dan penasaran"), (TWO, "Puck", "lincah dan percaya diri")],
            Theme::DRAMA => [("Pencerita", "Algieba", "halus dan hangat, penuh perasaan"), ("Suara hati", "Achird", "lembut, merenung, dan jujur"), (ONE, "Sulafat", "hangat, perasaannya terasa di suaranya"), (TWO, "Umbriel", "tenang, menahan perasaan")],
            Theme::KOMEDI => [("Pencerita", "Puck", "jenaka dan ceria, seperti teman yang pandai melucu"), ("Suara celetukan", "Sadachbia", "iseng dan spontan, seperti menahan tawa"), (ONE, "Zephyr", "riang dan heboh"), (TWO, "Zubenelgenubi", "santai dan polos")],
            Theme::KELUARGA => [("Pencerita", "Sulafat", "hangat dan ramah, seperti membacakan cerita untuk anak"), ("Suara ceria", "Autonoe", "ceria dan lucu"), (ONE, "Leda", "riang dan polos"), (TWO, "Puck", "ceria dan bersemangat")],
            Theme::MOTIVASI => [("Pencerita", "Alnilam", "mantap dan meyakinkan, makin lama makin bersemangat"), ("Suara penyemangat", "Fenrir", "berapi-api tetapi tulus"), (ONE, "Kore", "tegar dan percaya diri"), (TWO, "Achird", "rendah hati dan jujur")],
            Theme::FANTASI => [("Pencerita", "Algieba", "halus dan ajaib, seperti pendongeng kerajaan"), ("Suara ajaib", "Umbriel", "mulus dan penuh rahasia yang indah"), (ONE, "Aoede", "ringan dan penuh harap"), (TWO, "Rasalgethi", "bijak dan hangat")],
            Theme::FIKSI_ILMIAH => [("Pencerita", "Charon", "tenang, cerdas, dan takjub"), ("Suara komputer", "Schedar", "jernih, rapi, dan datar"), (ONE, "Kore", "tegas dan cerdas"), (TWO, "Orus", "lugas dan waspada")],
            Theme::AKSI => [("Pencerita", "Orus", "mantap dan cepat, penuh tenaga"), ("Suara genting", "Fenrir", "mendesak dan cepat"), (ONE, "Kore", "tegas dan berani"), (TWO, "Algenib", "serak dan keras hati")],
            Theme::ROMANSA => [("Pencerita", "Achernar", "lirih, manis, dan hangat"), ("Suara rindu", "Sulafat", "halus dan penuh rindu"), (ONE, "Aoede", "ringan dan malu-malu"), (TWO, "Umbriel", "lembut dan tulus")],
            Theme::KRIMINAL => [("Pencerita", "Charon", "tenang dan teliti, seperti penyelidik"), ("Suara petunjuk", "Schedar", "datar dan dingin, mengungkap fakta"), (ONE, "Gacrux", "tenang dan curiga"), (TWO, "Algenib", "serak dan gugup")],
            Theme::MISTERI => [("Pencerita", "Charon", "tenang dan penuh teka-teki"), ("Suara rahasia", "Algieba", "pelan, seperti membuka rahasia"), (ONE, "Kore", "waspada dan penasaran"), (TWO, "Umbriel", "tenang, menyimpan sesuatu")],
            Theme::HOROR => [("Pencerita", "Charon", "pelan, rendah, dan mencekam"), ("Suara tegang", "Enceladus", "berbisik dan menegangkan"), (ONE, "Achernar", "lirih dan ketakutan"), (TWO, "Algenib", "serak dan cemas")],
        }
    }
    /// Suasana bab yang wajar untuk tema ini. Yang seram hanya untuk tema yang memang gelap.
    pub fn mood(self, m: MusicMood) -> MusicMood {
        match (self, m) {
            (Theme::HOROR, M::CERIA | M::LUCU | M::EPIK) => M::MISTERI, (Theme::HOROR, M::AKSI | M::TEGANG) => M::HOROR,
            (Theme::KOMEDI | Theme::KELUARGA | Theme::EDUKASI, M::HOROR) => M::LUCU, (t, M::HOROR) if !t.dark() => M::TEGANG,
            (Theme::EDUKASI, M::SANTAI) => M::EDUKASI, (Theme::SEJARAH, M::SANTAI) => M::SEJARAH, _ => m,
        }
    }
}

/// Suara bawaan menurut tema; yang bebas memakai pencerita netral.
pub fn cast(theme: &str) -> Vec<Narrator> {
    Theme::of(theme).map_or([("Pencerita", "Charon", "tenang dan hangat, seperti pendongeng yang dekat dengan pendengarnya"), ("Suara kedua", "Algieba", "hangat, mengikuti perasaan di kalimatnya"), ("Tokoh perempuan", "Kore", "percakapan alami penuh perasaan"), ("Tokoh laki-laki", "Puck", "percakapan alami dan bersemangat")], Theme::cast)
        .map(|(n, v, s)| Narrator { name: n.into(), voice: v.into(), style: s.into() }).into()
}

/// Kata yang menunjukkan suasana, untuk naskah yang tidak punya keterangan suasananya. Tidak memakai AI.
const SIGNS: [(MusicMood, &[&str]); 9] = [
    (M::HOROR, &["hantu", "arwah", "kuntilanak", "pocong", "seram", "angker", "kutukan", "mayat", "kuburan", "iblis", "horor", "gentayangan"]),
    (M::MISTERI, &["misteri", "misterius", "rahasia", "hilang", "aneh", "teka", "terungkap", "tersembunyi", "segitiga", "konspirasi", "ufo", "alien"]),
    (M::SEJARAH, &["sejarah", "kerajaan", "raja", "ratu", "perang", "kuno", "abad", "masehi", "firaun", "penjajah", "kemerdekaan", "majapahit", "romawi", "mesir", "candi", "purba"]),
    (M::SEDIH, &["sedih", "menangis", "meninggal", "kehilangan", "perpisahan", "duka", "kesepian", "miskin", "yatim"]),
    (M::HARU, &["ibu", "ayah", "keluarga", "sahabat", "cinta", "berjuang", "impian", "berhasil", "bangkit", "harapan", "semangat"]),
    (M::AKSI, &["kejar", "balapan", "ledakan", "tercepat", "serang", "bertarung", "pertarungan", "juara", "petinju", "roket"]),
    (M::LUCU, &["lucu", "kocak", "konyol", "ngakak", "iseng", "kentut", "kucing", "bayi"]),
    (M::EPIK, &["terbesar", "raksasa", "galaksi", "semesta", "planet", "gunung", "terkuat", "samudra", "antariksa", "matahari", "dinosaurus"]),
    (M::EDUKASI, &["tubuh", "otak", "sel", "ilmuwan", "penelitian", "cara", "kenapa", "mengapa", "ternyata", "sains", "belajar", "fakta", "tips", "uang"]),
];
pub fn guess(text: &str, kids: bool) -> MusicMood {
    let words: Vec<String> = text.split_whitespace().map(stem).collect();
    let best = SIGNS.iter().filter(|(m, _)| !kids || !matches!(m, M::HOROR | M::MISTERI | M::SEDIH)).map(|(m, w)| (words.iter().filter(|x| w.contains(&x.as_str())).count(), *m)).fold((0, if kids { M::CERIA } else { M::SANTAI }), |a, b| if b.0 > a.0 { b } else { a }); best.1
}
/// Kata tanpa tanda baca dan akhiran ganti, supaya "pintunya" dikenali sebagai "pintu".
pub fn stem(word: &str) -> String {
    let w: String = word.chars().filter(|c| c.is_alphanumeric()).flat_map(char::to_lowercase).collect();
    for end in ["nya", "lah", "kah", "pun", "ku", "mu"] { if let Some(x) = w.strip_suffix(end) { if x.chars().count() > 3 { return x.into() } } } w
}

/// Tiga kalimat pendek untuk memperdengarkan satu suasana.
pub fn sample(m: MusicMood) -> [&'static str; 3] {
    match m {
        M::HOROR => ["Malam itu ia menyusuri lorong yang gelap.", "Pintu di ujung sana berderit pelan.", "Tiba-tiba terdengar bisikan hantu, ia berteriak ketakutan!"], M::MISTERI => ["Hujan turun di desa yang sepi.", "Sebuah surat ditemukan di dalam peti.", "Ternyata isinya rahasia yang hilang puluhan tahun!"],
        M::SEJARAH => ["Lonceng kerajaan berbunyi pagi itu.", "Pasukan berkuda mendekat ke gerbang.", "Seketika perang pecah, pedang melawan pedang!"], M::EDUKASI => ["Di dalam buku ini ada pertanyaan sederhana.", "Kenapa hujan bisa turun?", "Ternyata jawabannya ada di laut, sungguh mustahil dipercaya!"],
        M::SEDIH => ["Hujan turun pelan di stasiun.", "Ia menunggu kereta terakhir sendirian.", "Ternyata ayahnya sudah meninggal."], M::HARU => ["Pagi itu ibunya tersenyum hangat.", "Ia membuka surat dengan tangan gemetar.", "Ternyata ia berhasil, akhirnya perjuangannya terbayar!"],
        M::AKSI => ["Mobil itu melaju dikejar musuh.", "Ia melompat lalu berlari di atas atap.", "Tiba-tiba jembatan runtuh oleh ledakan!"], M::TEGANG => ["Jam berdetak di ruangan itu.", "Jantungnya berdebar, langkah kaki mendekat.", "Tiba-tiba pintunya diketuk, ia terjebak!"],
        M::EPIK => ["Kapal itu menembus badai di laut lepas.", "Di depan mereka berdiri pulau raksasa.", "Ternyata mereka harus melawan dan menyerang!"], M::LUCU => ["Seekor kucing naik ke lemari.", "Gelas di atasnya pecah satu per satu.", "Ternyata ia sendiri yang kaget dan kabur!"],
        M::CERIA => ["Burung bernyanyi di taman pagi ini.", "Anak-anak berlari membawa balon.", "Akhirnya mereka menang dan bersorak, mustahil dilupakan!"], M::SANTAI => ["Ombak datang pelan di pantai.", "Ia membuka buku di bawah pohon.", "Sore itu terasa hangat dan damai."],
    }
}
