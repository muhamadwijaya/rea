package id.studio3d.app.core

import kotlinx.serialization.Serializable

@Serializable
enum class Platform(val label: String, val videoName: String, val maxSeconds: Int) {
    YOUTUBE("YouTube", "Shorts", 60),
    TIKTOK("TikTok", "Video", 60),
    INSTAGRAM("Instagram", "Reels", 60),
    FACEBOOK("Facebook", "Reels", 60),
}

@Serializable
enum class Role(val title: String) {
    DIRECTOR_GENERAL("Direktur Utama"),
    CHANNEL_HEAD("Kepala Channel"),
    TREND("Periset Tren"),
    TIMING("Analis Jam FYP"),
    WRITER("Penulis Naskah"),
    DIRECTOR("Sutradara 3D"),
    QC("Editor & Kontrol Mutu"),
    RENDER("Teknisi Render"),
    PUBLISHER("Staf Penayangan"),
    ANALYST("Analis Data"),
    SPECIALIST("Spesialis Tren"),
    MODELER("Desainer Model 3D"),
    CLIPPER("Editor Klip"),
    AFFILIATE("Manajer Afiliasi"),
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
)

@Serializable enum class Setting3D { STUDIO, TAMAN, KOTA, MALAM, PASIR, SALJU, LUAR_ANGKASA, PANGGUNG }

@Serializable
enum class Move(val clip: String) {
    DIAM("Idle"), JALAN("Walking"), LARI("Running"), JOGET("Dance"), MELAMBAI("Wave"), MENGANGGUK("Yes"),
    MENGGELENG("No"), LOMPAT("Jump"), MEMUKUL("Punch"), JEMPOL("ThumbsUp"), JATUH("Death"), DUDUK("Sitting"),
}

@Serializable enum class Mood { NETRAL, MARAH, KAGET, SEDIH }

@Serializable enum class CameraMove { ORBIT, MENDEKAT, MENJAUH, RENDAH, TURUN_DARI_ATAS, CLOSE_UP, GESER_SAMPING }

@Serializable
enum class Prop {
    POHON, GEDUNG, RUMAH, KOIN, ROKET, PONSEL, HATI, BINTANG, KADO, BUKU, PIALA, PLANET, AWAN, GRAFIK_NAIK,
    LAMPU_IDE, PETIR, MOBIL, BURGER, GUNUNG, TANDA_TANYA,
}

@Serializable enum class MusicMood { CERIA, TEGANG, SANTAI, EPIK }

@Serializable
data class Shot(
    val narration: String,
    val headline: String,
    val setting: Setting3D,
    val move: Move,
    val mood: Mood,
    val camera: CameraMove,
    val props: List<Prop>,
    /** Benda utama yang dimodelkan khusus di SolidCraft, kosong bila cukup dengan properti bawaan. */
    val hero: String = "",
)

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
)

@Serializable
enum class Stage(val label: String) {
    IDEA("Pilih ide"), SCRIPT("Naskah"), STORYBOARD("Storyboard"), QC("Kontrol mutu"), MODEL("Model 3D"), RENDER("Render"),
    APPROVAL("Menunggu izinmu"), READY("Siap tayang"), UPLOADING("Mengunggah"), LIVE("Tayang"), SHARE("Siap dibagikan"), FAILED("Gagal"),
}

@Serializable
data class Metrics(val views: Long = 0, val likes: Long = 0, val comments: Long = 0, val shares: Long = 0, val at: Long = 0)

@Serializable enum class JobKind(val label: String) { SHORT("Video 3D"), CLIP("Klip"), AFFILIATE("Afiliasi") }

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
)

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
    val kind: JobKind = JobKind.SHORT,
    val clip: ClipCut? = null,
    val productId: String? = null,
    /** Tujuan tanpa API unggah (Shopee Video): video dibagikan sendiri oleh pemilik. */
    val shareTo: String? = null,
    /** Nomor shot ke berkas GLB buatan SolidCraft. */
    val models: Map<Int, String> = emptyMap(),
)

/** [day] 1 = Senin … 7 = Minggu, jam menurut zona waktu ponsel. */
@Serializable data class HourScore(val day: Int, val hour: Int, val score: Int)

@Serializable data class Snapshot(val day: String, val views: Long, val likes: Long, val followers: Long)

@Serializable
data class Playbook(
    val rules: List<String> = emptyList(),
    val avoid: List<String> = emptyList(),
    val version: Int = 0,
    val updatedAt: Long = 0,
    val history: List<String> = emptyList(),
)

@Serializable
data class ChannelSettings(
    val enabled: Boolean = false,
    val niche: String = "Fakta unik dan sains sehari-hari yang bikin penasaran",
    val audience: String = "Anak muda Indonesia 16-30 tahun",
    val tone: String = "Santai, cepat, lucu, bahasa sehari-hari",
    val postsPerDay: Int = 1,
    val seconds: Int = 30,
    val autoPublish: Boolean = true,
    val privacy: String = "public",
    /** Nama suara Gemini. */
    val voice: String = "Puck",
    /** Nada suara bawaan ponsel, dipakai hanya bila Gemini tidak tersedia. 1.0 = asli. */
    val voicePitch: Float = 1.15f,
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
)

@Serializable data class LogEntry(val at: Long, val employeeId: String?, val platform: Platform?, val text: String, val isError: Boolean = false)

@Serializable data class DailyReport(val at: Long, val headline: String, val points: List<String>, val nextFocus: String)

@Serializable
data class CompanySettings(
    /** Riset web memakai Claude Code (kuota langganan) bila sudah login. */
    val claudeResearch: Boolean = true,
    /** Alias model Claude Code untuk bengkel 3D. */
    val claudeModel: String = "sonnet",
    val country: String = "ID",
    val language: String = "Bahasa Indonesia",
    val fullHd: Boolean = true,
)

/** Keadaan model gratis OpenRouter. [blockedUntil] diisi saat jatah harian habis atau semua model sibuk. */
@Serializable
data class FreeAi(
    val day: String = "", val calls: Int = 0, val switches: Int = 0,
    val lastModel: String = "", val models: List<String> = emptyList(), val refreshedAt: Long = 0,
    val blockedUntil: Long = 0, val note: String = "",
)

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
) {
    fun channel(p: Platform) = channels.first { it.platform == p }
    fun staffOf(p: Platform) = staff.filter { it.platform == p }
    fun employee(p: Platform?, role: Role) = staff.first { it.platform == p && it.role == role }
    fun withChannel(p: Platform, f: (Channel) -> Channel) = copy(channels = channels.map { if (it.platform == p) f(it) else it })
    fun withSource(id: String, f: (ClipSource) -> ClipSource) = copy(sources = sources.map { if (it.id == id) f(it) else it })
    fun product(id: String?) = products.firstOrNull { it.id == id }
    fun withJob(id: String, f: (Job) -> Job) = copy(jobs = jobs.map { if (it.id == id) f(it) else it })
}
