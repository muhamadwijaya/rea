package id.studio3d.app.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** maxSeconds: Facebook menolak Reels di atas 90 detik lewat API, dan Instagram hanya menaruh yang sampai 90 detik di tab Reels; sisanya cadangan karena panjang narasi tidak persis. */
/** Pembawaan karakter unggahan menurut AI. */
@Serializable
data class Persona(val name: String = "", val known: Boolean = false, val gait: String = "BIASA", val flight: String = "TIDAK_BISA", val power: String = "TIDAK_ADA", val note: String = "") {
    val can get() = listOfNotNull(GAITS[gait], if (flight != "TIDAK_BISA") "bisa terbang" else null, POWERS[power]?.let { "$it saat marah" }).joinToString(", ")
    private companion object {
        val GAITS = mapOf("BIASA" to "jalan biasa", "GAGAH" to "jalan gagah", "BERAT" to "jalan berat", "LINCAH" to "jalan lincah", "MENGENDAP" to "jalan mengendap", "KAKU" to "jalan kaku seperti robot", "ANGGUN" to "jalan anggun")
        val POWERS = mapOf(
            "SINAR_TANGAN" to "menembak sinar dari telapak tangan", "SINAR_MATA" to "menembak sinar dari mata", "SINAR_DADA" to "menembak sinar dari dada", "API" to "menyembur api", "PETIR" to "mengeluarkan petir",
            "JARING" to "menembak jaring", "BOLA_ENERGI" to "melempar bola energi", "HANTAMAN" to "menghantam lantai", "TINJU" to "meninju",
        )
    }
}
/** [limbs] sendi yang bekerja, kosong bila modelnya digerakkan sebagai satu badan. [size] tingginya terhadap robot bawaan. */
@Serializable
data class Figure(val persona: Persona = Persona(), val limbs: String = "", val title: String = "", val size: Float = 1f)

enum class Media(val label: String, val videoName: String, val maxSeconds: Int, val accent: Int) {
    YOUTUBE("YouTube", "Shorts", 120, 0xEC4647),
    TIKTOK("TikTok", "Video", 120, 0x00B894),
    INSTAGRAM("Instagram", "Reels", 85, 0x8A2F9E),
    FACEBOOK("Facebook", "Reels", 80, 0x257DE0),
}

/** Satu akun di satu media, dengan timnya sendiri. Ditulis "YOUTUBE" untuk akun pertama dan "YOUTUBE_2" untuk yang kedua. */
@Serializable(PlatformName::class)
data class Platform(val media: Media, val number: Int = 1) : java.io.Serializable {
    val name get() = if (number == 1) media.name else "${media.name}_$number"
    val label get() = if (number == 1) media.label else "${media.label} $number"
    val videoName get() = media.videoName
    val maxSeconds get() = media.maxSeconds
    val accent get() = media.accent
    override fun toString() = name

    companion object {
        val YOUTUBE = Platform(Media.YOUTUBE); val TIKTOK = Platform(Media.TIKTOK); val INSTAGRAM = Platform(Media.INSTAGRAM); val FACEBOOK = Platform(Media.FACEBOOK)
        /** Akun pertama di tiap media; channel tambahan ada di [AppState.channels]. */
        val entries = listOf(YOUTUBE, TIKTOK, INSTAGRAM, FACEBOOK)
        fun parse(t: String): Platform? {
            val m = Media.entries.firstOrNull { t == it.name || t.startsWith("${it.name}_") } ?: return null
            return if (t == m.name) Platform(m) else t.substringAfterLast('_').toIntOrNull()?.takeIf { it > 1 }?.let { Platform(m, it) }
        }
    }
}
object PlatformName : KSerializer<Platform> {
    override val descriptor = PrimitiveSerialDescriptor("Platform", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Platform) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder) = decoder.decodeString().let { Platform.parse(it) ?: throw SerializationException("Platform $it tidak dikenal") }
}

/** Untuk siapa channelnya, apa isinya, dan tampilan videonya. OTOMATIS: dikenali tim dari akunnya. */
enum class Viewer(val label: String) { OTOMATIS("Otomatis"), ANAK("Anak-anak"), REMAJA("Remaja"), MAHASISWA("Mahasiswa dan anak muda"), DEWASA("Dewasa"), PEKERJA("Pekerja dan pebisnis"), ORANG_TUA("Orang tua"), LANSIA("Lansia"), KELUARGA("Keluarga"), UMUM("Semua umur") }
enum class Genre(val label: String) {
    OTOMATIS("Otomatis"), EDUKASI("Edukasi"), FAKTA("Fakta unik"), CERITA("Cerita atau dongeng"), TUTORIAL("Tutorial"), TEKNOLOGI("Teknologi"), DAFTAR("Daftar peringkat"),
    KOMEDI("Komedi"), MOTIVASI("Motivasi"), BISNIS("Bisnis dan keuangan"), KESEHATAN("Kesehatan"), MISTERI("Misteri dan sejarah"), PRODUK("Rekomendasi produk"),
}
enum class Style(val label: String) { OTOMATIS("Otomatis"), CLAUDE("Digambar AI"), ANIME("Film ninja 2D"), DUNIA("Dunia 3D cerah"), NEON("Menara neon 3D"), DATAR("Kartun dari model 3D") }
/** Bentuk video. */
enum class Frame(val label: String) { TEGAK("9:16 tegak"), POTRET("4:5 potret"), KOTAK("1:1 kotak"), LEBAR("16:9 lebar") }
/** Satu gaya gambar film Claude dari katalog Lemo-Opuscar; lihat core/src/looks.rs. [seen] 0 untuk yang sudah ada sejak awal. */
@Serializable data class Look(val slug: String, val name: String = "", val group: String = "", val uses: String = "", val auto: Boolean = true, val seen: Long = 0)
@Serializable data class Looks(val at: Long = 0, val all: List<Look> = emptyList())
/** Yang dikenali tim tentang sebuah channel. [kids]: ditandai untuk anak-anak di YouTube. */
@Serializable data class Nature(val viewer: Viewer = Viewer.OTOMATIS, val genre: Genre = Genre.OTOMATIS, val niche: String = "", val why: String = "", val kids: Boolean = false, val at: Long = 0)

@Serializable
enum class Role(val title: String) {
    DIRECTOR_GENERAL("Direktur Utama"),
    CHANNEL_HEAD("Direktur Channel"),
    TREND("Periset Tren"),
    TIMING("Analis Jam FYP"),
    WRITER("Penulis Naskah"),
    DIRECTOR("Sutradara"),
    QC("Editor & Kontrol Mutu"),
    RENDER("Teknisi Render"),
    PUBLISHER("Staf Penayangan"),
    ANALYST("Analis Data"),
    SPECIALIST("Spesialis Tren"),
    MODELER("Desainer Benda"),
    CLIPPER("Editor Klip"),
    AFFILIATE("Manajer Afiliasi"),
    REBUILDER("Tim Rekonstruksi"),
    SCOUT("Pemburu Aset 3D"),
}

/** Satu karyawan. [jobDesk] ikut masuk ke instruksi AI, jadi mengeditnya mengubah cara kerja agen. */
@Serializable
data class Employee(
    val id: String,
    val platform: Platform? = null,
    val role: Role,
    val name: String,
    val title: String,
    val jobDesk: String,
    val hiredAt: Long = 0,
    val hiredBecause: String = "",
    /** Nama keahlian dari The Agency yang dipelajari karyawan ini, kosong bila tidak ada. */
    val skill: String = "",
    /** Berkas GLB pilihan pemilik, kosong bila memakai robot bawaan. */
    val character: String = "",
    /** AI pilihan pemilik, misalnya "Claude:opus"; kosong berarti dipilihkan. [brainOnly]: menunggu AI itu, tidak digantikan. */
    val brain: String = "",
    val brainOnly: Boolean = false,
    /** Id repositori di [AppState.skills]. */
    val skills: List<String> = emptyList(),
    val done: Int = 0,
    val faults: Int = 0,
)

@Serializable enum class Setting3D { STUDIO, TAMAN, KOTA, MALAM, PASIR, SALJU, LUAR_ANGKASA, PANGGUNG, RUANG_TAMU, DAPUR, KAMAR_MANDI, LABORATORIUM, BENGKEL, HUTAN, BAWAH_LAUT, BAWAH_TANAH, DALAM_TUBUH, MENARA_NEON }

@Serializable
enum class Move(val clip: String) {
    DIAM("Idle"), JALAN("Walking"), LARI("Running"), JOGET("Dance"), MELAMBAI("Wave"), MENGANGGUK("Yes"),
    MENGGELENG("No"), LOMPAT("Jump"), MEMUKUL("Punch"), JEMPOL("ThumbsUp"), JATUH("Death"), DUDUK("Sitting"),
}

@Serializable enum class Mood { NETRAL, MARAH, KAGET, SEDIH }

@Serializable enum class CameraMove { ORBIT, MENDEKAT, MENJAUH, RENDAH, TURUN_DARI_ATAS, CLOSE_UP, GESER_SAMPING }

@Serializable
enum class Prop {
    POHON, GEDUNG, RUMAH, KOIN, ROKET, PONSEL, HATI, BINTANG, KADO, BUKU, PIALA, PLANET,
    AWAN, GRAFIK_NAIK, LAMPU_IDE, PETIR, MOBIL, BURGER, GUNUNG, TANDA_TANYA, MATAHARI, BULAN, BUMI, METEOR,
    LUBANG_HITAM, SATELIT, API, AIR, OMBAK, ES, GUNUNG_API, PELANGI, BUNGA, DAUN, KRISTAL, KUCING,
    ANJING, IKAN, BURUNG, LEBAH, GAJAH, DINOSAURUS, ORANG, OTAK, MATA, GIGI, TULANG, VIRUS,
    DNA, ATOM, JAM, JAM_PASIR, KOMPUTER, KAMERA, TELEVISI, SPEAKER, MIKROFON, GITAR, KUNCI, GEMBOK,
    UANG, BOLA, BALON, KEMBANG_API, LAMPION, PAYUNG, PINTU, CERMIN, TEKO, BOTOL, PESAWAT, KAPAL,
    KERETA, SEPEDA, PIZZA, KOPI, APEL, TELUR, NASI, ES_KRIM, MAGNET, LABU_KIMIA, TELESKOP, TERMOMETER,
    TIMBANGAN, PANAH, CENTANG, SILANG, KHUSUS,
}

/** Gerak benda utama; penjelasan tiap nilai ada di core/src/model.rs. */
@Serializable enum class Action { MUNCUL, BERPUTAR, MELAYANG, MEMBESAR, MENGECIL, JATUH, MELUNCUR, BERGETAR, BERDENYUT, MELOMPAT, BERAYUN, MELINTAS, MELELEH, BERBARIS, MENGORBIT, RAKIT, URAI, TERBANG, TUMPUK, SPIRAL, GELINDING }

@Serializable enum class Effect { TIDAK_ADA, PERCIKAN, KILAU, CONFETTI, API, ASAP, HUJAN, SALJU, GELEMBUNG, DAUN, HATI, KOIN, DEBU, LISTRIK, LEDAKAN, KABUT, UAP, AURA, KUNANG_KUNANG, CIPRATAN }

/** Peran robot di satu adegan. */
@Serializable enum class Presenter { TIDAK_ADA, DI_SAMPING, UTAMA }

/** Yang dilakukan para karakter bersama-sama di satu adegan; lihat core/src/troupe.rs. */
@Serializable enum class Play { TIDAK_ADA, MENGOBROL, MEMEGANG, MENYERAHKAN, MENGGOTONG, BERTARUNG, MENGEJAR, BERSORAK, MENARI, BERBARIS, TERKEJUT, MEMERIKSA }

@Serializable enum class MusicMood(val label: String) {
    CERIA("Ceria"), TEGANG("Tegang"), SANTAI("Santai"), EPIK("Epik"), HOROR("Horor"), MISTERI("Misteri"), SEDIH("Sedih"), SEJARAH("Sejarah"), EDUKASI("Edukasi"), AKSI("Aksi"), HARU("Haru"), LUCU("Lucu")
}
@Serializable enum class MusicWay(val label: String) { OTOMATIS("Otomatis"), PILIHAN("Pilih sendiri"), PONSEL("Buatan ponsel"), TANPA("Tanpa musik") }
/** Musik dan bunyi; lihat core/src/music.rs. [picked]: judul lagu dari katalog. [loud]: kerasnya musik dalam persen. */
@Serializable data class Tune(val way: MusicWay = MusicWay.OTOMATIS, val picked: List<String> = emptyList(), val loud: Int = 100, val effects: Boolean = true)
@Serializable data class Song(val title: String, val seconds: Int = 0, val seen: Long = 0, val moods: List<MusicMood> = emptyList())
@Serializable data class Songs(val at: Long = 0, val all: List<Song> = emptyList())

@Serializable
data class Shot(
    val narration: String,
    val headline: String,
    val setting: Setting3D,
    val move: Move,
    val mood: Mood,
    val camera: CameraMove,
    val props: List<Prop>,
    /** Benda utama yang dimodelkan khusus di bengkel, kosong bila cukup dengan properti bawaan. */
    val hero: String = "",
    /** Nama bendanya dalam bahasa Inggris, untuk mencarinya di gudang benda 3D. */
    val find: String = "",
    /** Benda yang sedang dijelaskan; tampil besar di tengah selama robot bukan pemeran utama. */
    val subject: Prop = Prop.BINTANG,
    val action: Action = Action.MUNCUL,
    val effect: Effect = Effect.TIDAK_ADA,
    val robot: Presenter = Presenter.UTAMA,
    /** Benda lain yang ikut diucapkan; muncul saat kata [Extra.say] terdengar. */
    val extras: List<Extra> = emptyList(),
    val play: Play = Play.TIDAK_ADA,
    val cast: List<String> = emptyList(),
)

@Serializable data class Extra(val find: String, val hero: String, val say: String)

@Serializable data class Storyboard(val music: MusicMood, val shots: List<Shot>)

@Serializable
data class Idea(
    val title: String,
    val angle: String,
    val hook: String,
    val whyNow: String,
    val source: String,
    /** Perkiraan potensi 0-100 menurut agen riset, bukan data terukur. */
    val potential: Int,
)

@Serializable
data class Script(
    val title: String,
    val caption: String,
    val hashtags: List<String>,
    val lines: List<String>,
    val shows: List<String> = emptyList(),
)

@Serializable
enum class Stage(val label: String) {
    IDEA("Pilih ide"), SCRIPT("Naskah"), STORYBOARD("Storyboard"), QC("Kontrol mutu"), MODEL("Gambar benda"), RENDER("Render"),
    APPROVAL("Menunggu izinmu"), READY("Siap tayang"), UPLOADING("Mengunggah"), LIVE("Tayang"), SHARE("Siap dibagikan"), FAILED("Gagal"),
    /** Pernah tayang, lalu dihapus pemilik dari platformnya. */
    REMOVED("Dihapus");
    /** Masih dikerjakan tim atau menunggu jadwal. */
    val going get() = this !in setOf(LIVE, FAILED, SHARE, REMOVED)
}

@Serializable
data class Metrics(val views: Long = 0, val likes: Long = 0, val comments: Long = 0, val shares: Long = 0, val at: Long = 0)

@Serializable enum class JobKind(val label: String) { SHORT("Video 3D"), CLIP("Klip"), AFFILIATE("Afiliasi"), LONG("Video panjang") }
@Serializable enum class TaleMode(val label: String) { CERITA("Cerita buatan sendiri"), FILM("Cerita film") }

/** Potongan dari [ClipSource], dalam detik. */
@Serializable data class ClipCut(val sourceId: String, val start: Double, val end: Double)

@Serializable enum class SourceStage(val label: String) { DOWNLOAD("Mengunduh"), LISTEN("Mentranskrip"), PICK("Memilih momen"), DONE("Selesai"), FAILED("Gagal") }

/** Video panjang yang dipotong jadi klip vertikal. [uri] bisa berkas ponsel, atau tautan sampai selesai diunduh. */
@Serializable
data class ClipSource(
    val id: String,
    val title: String,
    val uri: String,
    val createdAt: Long,
    val platforms: List<Platform>,
    val count: Int = 3,
    val seconds: Int = 35,
    /** true: gambar memenuhi layar dan sisi kiri-kanan terpotong. */
    val crop: Boolean = true,
    val credit: String = "",
    val rules: String = "",
    /** Bayaran kampanye clipper per 1.000 tayangan, dalam rupiah. */
    val ratePerMille: Long = 0,
    val productId: String? = null,
    val stage: SourceStage = SourceStage.LISTEN,
    val failedStage: SourceStage? = null,
    val attempts: Int = 0,
    val error: String? = null,
)

@Serializable enum class AffiliateStore(val label: String) { SHOPEE("Shopee"), TIKTOK_SHOP("TikTok Shop"), TOKOPEDIA("Tokopedia"), LAZADA("Lazada"), YOUTUBE("YouTube Shopping"), LAIN("Lainnya") }

@Serializable
data class Product(
    val id: String,
    val name: String,
    val store: AffiliateStore,
    val link: String,
    val facts: String,
    val price: String = "",
    val photoPath: String? = null,
    val platforms: List<Platform> = emptyList(),
    /** Satu video baru per hari per platform. */
    val daily: Boolean = false,
    val lastOrderedAt: Long = 0,
    /** Berasal dari Google Sheet pemilik. */
    val sheet: Boolean = false,
    val addedAt: Long = 0,
    val state: LinkState = LinkState.BARU,
    /** Alasan keadaannya, dari angka nyata. */
    val why: String = "",
    /** Jumlah terjual menurut sheet, -1 bila kolomnya tidak ada. */
    val sold: Long = -1,
    val rounds: Int = 0,
    val target: String = "",
)

/** Keadaan satu tautan afiliasi. */
enum class LinkState(val label: String) {
    DIBACA("Mengenali barangnya"), BARU("Belum masuk konten"), DIJADWALKAN("Dijadwalkan"), TAYANG("Sudah tayang"), LEMAH("Tidak laku"),
    DIREKONSTRUKSI("Dibidik ulang"), ISTIRAHAT("Diistirahatkan"), TAK_DIKENAL("Barang tidak dikenali"),
}
@Serializable data class SheetState(val url: String = "", val at: Long = 0, val changedAt: Long = 0, val rows: Int = 0, val error: String = "")

@Serializable
data class Job(
    val id: String,
    val platform: Platform,
    val slotAt: Long,
    val createdAt: Long,
    val stage: Stage = Stage.IDEA,
    val idea: Idea? = null,
    val brief: String = "",
    val script: Script? = null,
    val storyboard: Storyboard? = null,
    val qcNote: String = "",
    val revisions: Int = 0,
    val videoPath: String? = null,
    val remoteId: String? = null,
    val url: String? = null,
    val publishedAt: Long = 0,
    val metrics: Metrics = Metrics(),
    val error: String? = null,
    /** Tahap yang diulang ketika pemilik menekan "Coba lagi". */
    val failedStage: Stage? = null,
    val attempts: Int = 0,
    /** Pemilik menekan Coba lagi dan hasilnya belum ada. */
    val again: Boolean = false,
    val kind: JobKind = JobKind.SHORT,
    val clip: ClipCut? = null,
    val productId: String? = null,
    /** Tujuan tanpa API unggah (Shopee Video): video dibagikan sendiri oleh pemilik. */
    val shareTo: String? = null,
    /** Nomor shot ke berkas GLB buatan bengkel. */
    val models: Map<Int, String> = emptyMap(),
    /** Nomor shot ke pembuat model yang wajib disebut di caption. */
    val credits: Map<Int, String> = emptyMap(),
    /** Nomor benda ke asal modelnya: nama, pustaka, dan lisensi. */
    val sources: Map<Int, String> = emptyMap(),
    val pushes: Int = 0,
    /** Sebab TikTok di dalam aplikasi berhenti dan butuh pemilik. */
    val halt: String = "",
    /** Suara yang benar-benar dipakai di videonya. */
    val voice: String = "",
    /** Bahan fakta yang dibaca tim, dan alamatnya. */
    val facts: String = "",
    val factUrl: String = "",
    /** Yang ditunjuk direktur untuk video ini, urut menurut langkahnya, beserta arah umumnya. */
    val crew: List<Duty> = emptyList(),
    val plan: String = "",
    /** Judul video terhapus yang digantikan video ini. */
    val standsIn: String = "",
    /** Nama gaya gambar film AI-nya; kosong untuk film bawaan. */
    val lookName: String = "",
    /** Digambar 3D dengan Three.js. */
    val solid: Boolean = false,
    /** Token langganan (Claude atau ChatGPT) dan token AI gratis yang terpakai untuk video ini. */
    val tokens: Long = 0,
    val freeTokens: Long = 0,
    /** Isi video panjang; kosong untuk video lain. */
    val tale: Tale? = null,
)

/** Langkah satu video, menurut urutannya. */
@Serializable enum class Step(val label: String) { FAKTA("cek fakta"), NASKAH("naskah"), ADEGAN("adegan 3D"), MUTU("kontrol mutu"), MODEL("model 3D"), RENDER("render"), TAYANG("tayang") }
/** Tugas satu orang di satu video. [lead] mengerjakan langkahnya, selain itu memberi masukan yang tersimpan di [note]. */
@Serializable data class Duty(val who: String = "", val name: String = "", val title: String = "", val step: Step = Step.NASKAH, val task: String = "", val lead: Boolean = false, val done: Long = 0, val note: String = "")

@Serializable enum class PrayerStage { ASKED, GRANTED, REFUSED }
/** Permohonan direktur kepada pemilik untuk anggota yang belum ada di timnya. */
@Serializable data class Prayer(
    val id: String = "", val at: Long = 0, val platform: Platform? = null, val by: String = "", val title: String = "", val desk: String = "", val why: String = "",
    val step: Step = Step.NASKAH, val talent: String = "", val job: String = "", val stage: PrayerStage = PrayerStage.ASKED, val answeredAt: Long = 0, val answer: String = "", val name: String = "",
)

@Serializable enum class ThingKind(val label: String) { BENDA("benda"), PERABOT("perabot"), HEWAN("hewan"), TANAMAN("tanaman"), MESIN("mesin"), KENDARAAN("kendaraan"), MATERIAL("contoh material"), TOKOH("tokoh") }
@Serializable enum class Drift(val label: String) { DIAM("diam di tempatnya"), BERKELIARAN("berjalan keliling kantor"), MELAYANG("melayang di tempatnya"), BERPUTAR("berputar di tempatnya") }
/** Benda pemilik di kantor. [size] tingginya dalam meter; [x] dan [z] meter dari tengah tepi depan ruangan; [turn] derajat. */
@Serializable data class Thing(
    val id: String = "", val at: Long = 0, val room: String = "", val file: String = "", val title: String = "", val name: String = "", val kind: ThingKind = ThingKind.BENDA, val motion: Drift = Drift.DIAM,
    val usable: Boolean = false, val how: String = "", val size: Float = 0.8f, val x: Float = 0f, val z: Float = 0f, val turn: Float = 0f, val color: String = "", val glow: Boolean = false, val known: Boolean = false, val note: String = "",
)

@Serializable enum class AssetStage { READ, DONE, FAILED }
/** Satu isi gudang aset 3D milik pemilik. [some] contoh nama isinya. */
@Serializable data class Asset(
    val id: String = "", val at: Long = 0, val url: String = "", val title: String = "", val note: String = "", val stage: AssetStage = AssetStage.DONE, val error: String = "",
    val license: String = "", val credit: String = "", val models: Int = 0, val materials: Int = 0, val particles: Int = 0, val some: List<String> = emptyList(), val used: Int = 0,
    /** Didaftar sendiri oleh tim gudang. */
    val auto: Boolean = false,
)

/** [day] 1 = Senin … 7 = Minggu, jam menurut zona waktu ponsel. */
@Serializable data class HourScore(val day: Int, val hour: Int, val score: Int)

/** Hasil satu cara menerbitkan dan penilaian penyebarannya, dari core/src/reach.rs. */
@Serializable data class Way(val name: String, val videos: Int, val views: Long)
@Serializable data class Reach(val latest: Long = 0, val before: Long = 0, val unseen: Int = 0, val of: Int = 0, val blocked: Boolean = false, val ways: List<Way> = emptyList(), val verdict: String = "", val steps: List<String> = emptyList())

@Serializable data class Snapshot(val day: String, val views: Long, val likes: Long, val followers: Long)

@Serializable
data class Playbook(
    val rules: List<String> = emptyList(),
    val avoid: List<String> = emptyList(),
    val version: Int = 0,
    val updatedAt: Long = 0,
    val history: List<String> = emptyList(),
)

/** Mesin suara narator. Jatah gratisnya dihitung sendiri-sendiri. */
@Serializable enum class VoiceEngine(val label: String) { STUDIO("Gemini TTS"), LIVE("Gemini Live"), RINGAN("TTS ringan"), PONSEL("Suara ponsel") }

/** Yang dilakukan bila mesin suara pilihan tidak bisa dipakai. */
@Serializable enum class VoiceSpare(val label: String) { AI("Pakai mesin AI lain"), TUNGGU("Tunggu"), PONSEL("Boleh suara ponsel") }

@Serializable
data class ChannelSettings(
    val enabled: Boolean = false,
    val niche: String = "Fakta unik dan sains sehari-hari yang bikin penasaran",
    val audience: String = "Anak muda Indonesia 16-30 tahun",
    val tone: String = "Santai, cepat, lucu, bahasa sehari-hari",
    val postsPerDay: Int = 1,
    val seconds: Int = 30,
    val autoPublish: Boolean = true,
    /** Tayang begitu selesai dirender, bukan menunggu jam ramainya. */
    val instant: Boolean = true,
    val privacy: String = "public",
    /** Pemilik menerbitkan sendiri lewat aplikasi platformnya; tim hanya menyiapkan video dan caption. */
    val byApp: Boolean = false,
    /** Nama suara Gemini. */
    val voice: String = "Puck",
    val voiceEngine: VoiceEngine = VoiceEngine.STUDIO,
    val voiceSpare: VoiceSpare = VoiceSpare.AI,
    /** Catatan pemilik di papan tulis; ikut dibaca tim saat bekerja. */
    val board: String = "",
    /** Penonton yang dituju, boleh beberapa; kosong berarti dikenali tim. */
    val viewers: List<Viewer> = emptyList(),
    val genre: Genre = Genre.OTOMATIS,
    val style: Style = Style.OTOMATIS, /** Kode gaya yang boleh dipakai; kosong berarti dipilih tim. */ val looks: List<String> = emptyList(),
    val frame: Frame = Frame.TEGAK, /** Sisi pendek video; 0 mengikuti Pengaturan. */ val pixels: Int = 0,
    /** Film gambar AI dibuat 3D dengan Three.js, bukan 2D. */
    val solid: Boolean = false,
    /** Robot bawaan yang boleh meramaikan video. */
    val crowd: Int = 6,
    /** Ikon channel tampil di pojok kanan atas sepanjang video. */
    val logo: Boolean = true,
    /** Di video pendek ikonnya berpindah tempat supaya sulit dipotong atau ditutup pembajak. */
    val logoRoams: Boolean = true,
    /** Video panjang channel ini. */
    val tune: Tune = Tune(),
    val long: LongPlan = LongPlan(),
)

@Serializable enum class Sex(val label: String) { OTOMATIS("Otomatis"), PRIA("Laki-laki"), WANITA("Perempuan") }
@Serializable enum class Age(val label: String) { OTOMATIS("Umur otomatis"), ANAK("Anak"), REMAJA("Remaja"), DEWASA("Dewasa"), TUA("Lansia") }
/** Cara pencerita membawakan cerita; arahannya ada di core/src/tone.rs. */
@Serializable enum class Manner(val label: String, val about: String) {
    OTOMATIS("Ikuti tema", "Gaya bicaranya mengikuti tema, atau yang kamu tulis sendiri."), MEMIKAT("Memikat", "Seperti membocorkan rahasia besar sedikit demi sedikit."), AKRAB("Akrab", "Santai, seperti bercerita ke sahabat."), TEGANG("Menegangkan", "Pelan dan menahan napas, lalu menekan saat genting."),
    SEMANGAT("Semangat", "Penuh tenaga, makin lama makin seru."), DOKUMENTER("Dokumenter", "Berwibawa dan jernih."), DONGENG("Dongeng", "Hangat dan penuh takjub."), JENAKA("Jenaka", "Ekspresif, seperti menahan tawa."),
}
/** Tokoh cerita dan cara bercerita; lihat LongPlan di core/src/model.rs. */
@Serializable data class Hero(val name: String = "", val look: String = "", val sex: Sex = Sex.OTOMATIS, val age: Age = Age.OTOMATIS, /** Kosong berarti dipilihkan tim menurut jenis kelaminnya. */ val voice: String = "")
@Serializable data class Narrator(val name: String = "", val voice: String = "", val style: String = "")
@Serializable data class LongPlan(
    val enabled: Boolean = false, val minutes: Int = 10, val perWeek: Int = 1, val mode: TaleMode = TaleMode.CERITA, val theme: String = "", val wish: String = "", val truth: Boolean = false,
    val people: List<Hero> = emptyList(), /** Kosong berarti suaranya mengikuti tema. */ val narrators: List<Narrator> = emptyList(), val looks: List<String> = emptyList(), /** Cerita buatan sendiri dibuat 3D. */ val solid: Boolean = false,
    val manner: Manner = Manner.OTOMATIS, /** Kecepatan bicara pencerita dalam persen. */ val tempo: Int = 100,
    val filmUri: String = "", val filmTitle: String = "", val filmMine: Boolean = false, val comic: Boolean = true, val tune: Tune = Tune(),
)
@Serializable data class Speech(val who: Int = 0, val text: String = "", /** Tokoh yang bicara; kosong berarti pencerita. */ val name: String = "", val shows: String = "", val cuts: List<Double> = emptyList(), val grey: Boolean = false, val comic: Boolean = false)
@Serializable data class Chapter(val title: String = "", val plot: String = "", val lines: List<Speech> = emptyList(), val reel: String = "", val video: String = "", val seconds: Double = 0.0)
@Serializable data class Movie(val title: String = "", val page: String = "", val license: String = "", val mine: Boolean = false, val seconds: Double = 0.0)
@Serializable data class Link(val title: String = "", val url: String = "")
/** Isi satu video panjang. */
@Serializable data class Tale(
    val mode: TaleMode = TaleMode.CERITA, val minutes: Int = 10, val truth: Boolean = false, val people: List<Hero> = emptyList(), val narrators: List<Narrator> = emptyList(),
    val chapters: List<Chapter> = emptyList(), val movie: Movie? = null, val links: List<Link> = emptyList(),
)

@Serializable
data class Channel(
    val platform: Platform,
    val settings: ChannelSettings = ChannelSettings(),
    val ideas: List<Idea> = emptyList(),
    val researchedAt: Long = 0,
    val hours: List<HourScore> = emptyList(),
    val hoursNote: String = "",
    val hoursAt: Long = 0,
    val playbook: Playbook = Playbook(),
    val snapshots: List<Snapshot> = emptyList(),
    val metricsAt: Long = 0,
    val accountName: String = "",
    val nature: Nature = Nature(),
    val rivals: List<Rival> = emptyList(),
    /** Nama dari pemilik, dipakai sebelum akunnya terhubung. */
    val title: String = "",
    /** Logo pilihan pemilik, dan foto profil akunnya yang dipakai bila tidak ada pilihan. */
    val logo: String = "",
    val avatar: String = "",
    /** Yang sedang naik menurut pemantauan terakhir, dan sebab bila ada sumber yang tidak terbaca. */
    val trends: List<Hot> = emptyList(),
    val trendsAt: Long = 0,
    val trouble: String = "",
)

/** Satu hal yang sedang naik. [rate] tayangan per jam untuk Shorts, [views] jumlah pencarian untuk Google. */
@Serializable data class Hot(val title: String = "", val origin: String = "", val url: String = "", val views: Long = 0, val rate: Long = 0, val at: Long = 0, val news: String = "")

/** Akun contoh dari pemilik. [usual]: rata-rata tayangan yang terbaca, [window]: hanya bisa dibaca dari halamannya. */
@Serializable data class Rival(val id: String = "", val url: String = "", val name: String = "", val usual: Long = 0, val top: List<Hot> = emptyList(), val pattern: String = "", val window: Boolean = false, val readAt: Long = 0, val learnedAt: Long = 0, val error: String = "")

/** Catatan pemilik yang terakhir dibaca direktur, jawabannya, dan yang benar-benar dilakukan. */
@Serializable data class Heed(val text: String = "", val at: Long = 0, val reply: String = "", val done: List<String> = emptyList())

@Serializable data class LogEntry(val at: Long, val employeeId: String?, val platform: Platform?, val text: String, val isError: Boolean = false)

/** Ucapan antar karyawan: pesan AI saat menyerahkan pekerjaan, atau teguran atasan dengan fakta pekerjaan. */
@Serializable data class Talk(val at: Long, val from: String, val to: String, val text: String, val reply: String = "", val scold: Boolean = false, val more: List<String> = emptyList(), val agreed: String = "") {
    /** Semua ucapannya berurutan, bergantian mulai dari [from]. */
    val lines get() = if (reply.isEmpty()) listOf(text) else listOf(text, reply) + more
}

@Serializable data class DailyReport(val at: Long, val headline: String, val points: List<String>, val nextFocus: String)

@Serializable enum class Tool(val label: String) { BLENDER("Blender"), SOLIDCRAFT("SolidCraft") }

@Serializable
data class CompanySettings(
    /** Riset web memakai Claude Code (kuota langganan) bila sudah login. */
    val claudeResearch: Boolean = true,
    /** Alias model Claude Code untuk bengkel 3D. */
    val claudeModel: String = "sonnet",
    /** Model ChatGPT di Codex; kosong berarti bawaannya. [gptFirst]: ChatGPT memimpin, Claude yang menggantikan. */
    val gptModel: String = "gpt-6.2-sol", val gptFirst: Boolean = false,
    /** Tim mencari dan mempelajari repositori keahlian sendiri dari tautan pemilik. */
    val selfTaught: Boolean = true,
    /** Tim gudang mencari repositori model 3D gratis di GitHub sendiri. */
    val scouting: Boolean = true,
    val country: String = "ID",
    val language: String = "Bahasa Indonesia",
    val fullHd: Boolean = true,
    val tool: Tool = Tool.BLENDER,
    val board: String = "",
    /** Layar di kantor 3D memuat halaman web sungguhan. */
    val liveScreens: Boolean = true,
    /** Claude atau ChatGPT mengambil alih seluruh tim saat jatah model gratis habis. */
    val claudeBackup: Boolean = true,
    /** Target uang dari pemilik, dalam rupiah; 0 bila belum diisi. */
    val godAmount: Long = 0,
    val godPeriod: Period = Period.BULAN,
    /** Tugas AI digabung dan yang tidak mendesak dijarangkan. */
    val saver: Boolean = true,
    /** Tautan Google Sheet berisi tautan afiliasi. */
    val sheet: String = "",
    val linksPerDay: Int = 1,
    /** Kosong berarti semua channel yang boleh memuat tautan. */
    val sheetPlatforms: List<Platform> = emptyList(),
)

@Serializable enum class Period(val label: String, val adjective: String) { MINGGU("minggu", "Mingguan"), BULAN("bulan", "Bulanan"), TAHUN("tahun", "Tahunan") }

/** Hasil kerja nyata terakhir seorang karyawan. */
@Serializable data class Desk(val at: Long = 0, val task: String = "", val text: String = "", val url: String = "", val by: String = "", val note: String = "")

/** Repositori panduan yang dipelajari tim; [notes] catatan belajarnya menurut jabatan. */
@Serializable
data class Skill(
    val id: String = "", val url: String = "", val title: String = "", val about: String = "", val license: String = "", val stars: Int = 0,
    val files: List<String> = emptyList(), val auto: Boolean = false, val at: Long = 0, val notes: Map<String, Study> = emptyMap(),
    val used: Int = 0, val usedAt: Long = 0,
)
/** Skill yang disarankan untuk satu jabatan. [sure]: sudah diperiksa sejak dari aplikasinya. */
@Serializable data class Tip(val id: String = "", val want: String = "", val about: String = "", val license: String = "", val stars: Int = 0, val sure: Boolean = false)
@Serializable data class Study(val text: String = "", val error: String = "", val tries: Int = 0)
/** Hasil pencarian di GitHub. */
@Serializable data class Repo(val id: String, val about: String = "", val url: String = "", val license: String = "", val stars: Int = 0, val installs: Int = 0)

@Serializable data class Income(val id: String = "", val at: Long = 0, val platform: Platform? = null, val amount: Long = 0, val note: String = "")

@Serializable data class Order(val platform: Platform, val goal: Long, val focus: String, val steps: List<String> = emptyList())

/** Rencana direktur utama untuk mengejar target pemilik. */
@Serializable
data class Strategy(
    val at: Long = 0, val amount: Long = 0, val period: Period = Period.BULAN, val byClaude: Boolean = false,
    val summary: String = "", val reality: String = "", val needs: List<String> = emptyList(), val orders: List<Order> = emptyList(),
)

@Serializable enum class WishStage { READ, DONE, FAILED }

/** Permintaan pemilik lewat tautan. */
@Serializable
data class Wish(
    val id: String = "", val at: Long = 0, val url: String = "", val note: String = "", val platforms: List<Platform> = emptyList(),
    val stage: WishStage = WishStage.READ, val error: String? = null, val title: String = "", val understood: String = "",
)

@Serializable data class Lesson(val at: Long = 0, val platform: Platform? = null, val role: Role? = null, val text: String = "")

/** Keadaan model gratis OpenRouter. [blockedUntil] diisi saat jatah harian habis atau semua model sibuk. */
@Serializable
data class FreeAi(
    val day: String = "", val calls: Int = 0, val switches: Int = 0,
    val lastModel: String = "", val models: List<String> = emptyList(), /** Model gratis di OpenCode. */ val openCode: List<String> = emptyList(), val refreshedAt: Long = 0,
    val blockedUntil: Long = 0, val note: String = "",
    /** Yang hari ini diambil alih Claude lewat akun pemilik. */
    val claudeCalls: Int = 0, val claudeTokens: Long = 0, val gptCalls: Int = 0, val gptTokens: Long = 0,
    /** Kerja tiap AI hari ini, menurut namanya. */
    val crew: Map<String, Mate> = emptyMap(),
)
@Serializable data class Mate(val calls: Int = 0, val model: String = "", val restUntil: Long = 0, val note: String = "")

@Serializable
data class AppState(
    val company: CompanySettings = CompanySettings(),
    val channels: List<Channel> = Platform.entries.map { Channel(it) },
    val staff: List<Employee> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val log: List<LogEntry> = emptyList(),
    val report: DailyReport? = null,
    val ai: FreeAi = FreeAi(),
    val sources: List<ClipSource> = emptyList(),
    val products: List<Product> = emptyList(),
    /** Terbaru lebih dulu. */
    val talks: List<Talk> = emptyList(),
    /** Skor jam yang dipakai jadwal: perkiraan analis digabung dengan performa nyata, dihitung inti Rust. */
    val fyp: Map<Platform, List<HourScore>> = emptyMap(),
    /** Dasar jam FYP dalam kalimat: berapa yang diukur dan berapa yang diperkirakan. */
    val fypNotes: Map<Platform, String> = emptyMap(),
    /** Seberapa jauh video tiap channel disebarkan platformnya. */
    val reach: Map<Platform, Reach> = emptyMap(),
    /** Catatan pemilik yang sudah ditangani, menurut nama platform; kunci kosong untuk papan kantor pusat. */
    val notes: Map<String, Heed> = emptyMap(),
    val desks: Map<String, Desk> = emptyMap(),
    val incomes: List<Income> = emptyList(),
    val strategy: Strategy? = null,
    val wishes: List<Wish> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val prayers: List<Prayer> = emptyList(),
    val assets: List<Asset> = emptyList(),
    val things: List<Thing> = emptyList(),
    val skills: List<Skill> = emptyList(),
    val tips: Map<String, List<Tip>> = emptyMap(),
    /** Pemandu 3D di dalam video menurut nama platform; kunci kosong berlaku untuk semua channel. */
    val mascots: Map<String, String> = emptyMap(),
    /** Pemain tambahan di dalam video; kuncinya sama dengan [mascots]. */
    val casts: Map<String, List<String>> = emptyMap(),
    /** Yang diketahui tentang tiap berkas karakter unggahan, menurut alamat berkasnya. */
    val figures: Map<String, Figure> = emptyMap(),
    val trainedAt: Long = 0,
    /** Uang masuk pada periode target berjalan, dihitung inti Rust. */
    val earned: Map<Platform, Long> = emptyMap(),
    val earnedAll: Long = 0,
    val sheet: SheetState = SheetState(),
) {
    fun channel(p: Platform) = channels.firstOrNull { it.platform == p } ?: Channel(p)
    /** Bagian yang isinya sama memakai objek lama, jadi Compose melewati kartu yang tidak berubah. */
    fun keep(old: AppState) = copy(
        channels = old.channels.takeIf { it == channels } ?: channels, staff = old.staff.takeIf { it == staff } ?: staff, jobs = reuse(old.jobs, jobs) { it.id }, products = reuse(old.products, products) { it.id },
        talks = old.talks.takeIf { it == talks } ?: talks, things = old.things.takeIf { it == things } ?: things, figures = old.figures.takeIf { it == figures } ?: figures, assets = old.assets.takeIf { it == assets } ?: assets,
        skills = old.skills.takeIf { it == skills } ?: skills, lessons = old.lessons.takeIf { it == lessons } ?: lessons, log = old.log.takeIf { it == log } ?: log,
    )
    private fun <T> reuse(old: List<T>, new: List<T>, id: (T) -> String): List<T> { if (old == new) return old; val by = old.associateBy(id); return new.map { x -> by[id(x)]?.takeIf { it == x } ?: x } }
    fun has(p: Platform) = channels.any { it.platform == p }
    val platforms get() = channels.map { it.platform }
    /** Sebutan channel untuk pemilik: nama akunnya bila di media itu ada lebih dari satu. */
    fun called(p: Platform): String {
        if (channels.count { it.platform.media == p.media } < 2) return p.label
        val c = channel(p); return c.accountName.ifEmpty { c.title }.ifEmpty { p.label }
    }
    fun staffOf(p: Platform) = staff.filter { it.platform == p }
    fun employee(p: Platform?, role: Role) = staff.firstOrNull { it.platform == p && it.role == role }
    fun withChannel(p: Platform, f: (Channel) -> Channel) = copy(channels = channels.map { if (it.platform == p) f(it) else it })
}

/** Pekerjaan agen yang sedang berlangsung; tidak disimpan karena hilang saat proses mati. */
@Serializable data class Working(val task: String, val since: Long)

/** Keadaan Bengkel 3D (Linux mini berisi Blender, SolidCraft, dan Claude Code). */
@Serializable
data class Shop(
    val supported: Boolean = false, val installed: Boolean = false, val blender: Boolean = false, val web: Boolean = false,
    /** null: belum diperiksa. */
    val loggedIn: Boolean? = null,
    val version: String = "", val doing: String? = null, val percent: Int = 0, val error: String? = null,
    /** Halaman masuk yang harus dibuka di peramban. */
    val loginPage: String? = null,
    /** Kode sekali pakai yang harus diketik di halaman itu. */
    val loginCode: String? = null,
    val codex: Boolean = false, val gptIn: Boolean? = null,
    /** AI gratis tambahan yang ikut bekerja di samping Claude. */
    val openCode: Boolean = false, val antigravity: Boolean = false, val googleIn: Boolean? = null,
)

enum class Need { INSTALL, LOGIN, WEB, UPDATE, OPENCODE, ANTIGRAVITY, GOOGLE, CODEX, CHATGPT }

/** Satu spesialis di katalog The Agency. */
@Serializable data class Talent(val id: String, val name: String, val division: String, val about: String)

@Serializable data class DeviceCode(val userCode: String, val url: String, val deviceCode: String, val interval: Long, val expiresAt: Long)

@Serializable data class MetaPage(val id: String, val name: String, val token: String, val igId: String? = null, val igName: String? = null)

/** Teks yang menyala mengikuti suara, dalam detik. */
@Serializable data class WordTime(val word: String, val start: Float, val end: Float)
