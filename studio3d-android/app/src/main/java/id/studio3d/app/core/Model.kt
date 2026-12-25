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
}

/** Satu karyawan. [jobDesk] ikut masuk ke instruksi Claude, jadi mengeditnya mengubah cara kerja agen. */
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
    IDEA("Pilih ide"), SCRIPT("Naskah"), STORYBOARD("Storyboard"), QC("Kontrol mutu"), RENDER("Render 3D"),
    APPROVAL("Menunggu izinmu"), READY("Siap tayang"), UPLOADING("Mengunggah"), LIVE("Tayang"), FAILED("Gagal"),
}

@Serializable
data class Metrics(val views: Long = 0, val likes: Long = 0, val comments: Long = 0, val shares: Long = 0, val at: Long = 0)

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
    /** Pita suara maskot, 1.0 = asli. */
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
    val model: String = "claude-opus-5-6",
    val dailyBudgetUsd: Double = 5.0,
    val country: String = "ID",
    val language: String = "Bahasa Indonesia",
    val fullHd: Boolean = true,
)

@Serializable data class Spend(val day: String = "", val usd: Double = 0.0, val totalUsd: Double = 0.0, val calls: Int = 0)

@Serializable
data class AppState(
    val company: CompanySettings = CompanySettings(),
    val channels: List<Channel> = Platform.entries.map { Channel(it) },
    val staff: List<Employee> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val log: List<LogEntry> = emptyList(),
    val report: DailyReport? = null,
    val spend: Spend = Spend(),
) {
    fun channel(p: Platform) = channels.first { it.platform == p }
    fun staffOf(p: Platform) = staff.filter { it.platform == p }
    fun employee(p: Platform?, role: Role) = staff.first { it.platform == p && it.role == role }
    fun withChannel(p: Platform, f: (Channel) -> Channel) = copy(channels = channels.map { if (it.platform == p) f(it) else it })
    fun withJob(id: String, f: (Job) -> Job) = copy(jobs = jobs.map { if (it.id == id) f(it) else it })
}
