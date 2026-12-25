package id.studio3d.app.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

/** Pekerjaan agen yang sedang berlangsung; sengaja tidak disimpan karena hilang saat proses mati. */
data class Working(val task: String, val since: Long)

/** Satu-satunya pemilik state aplikasi. Setiap perubahan langsung ditulis atomik ke disk. */
class Store(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val _working = MutableStateFlow<Map<String, Working>>(emptyMap())
    val working: StateFlow<Map<String, Working>> = _working.asStateFlow()

    private fun load(): AppState {
        val saved = if (file.exists()) {
            runCatching { AppJson.decodeFromString<AppState>(file.readText()) }.getOrElse {
                // Jangan timpa data yang gagal dibaca; simpan salinannya untuk diperiksa.
                file.copyTo(File(file.path + ".rusak"), overwrite = true)
                AppState()
            }
        } else AppState()
        return if (saved.staff.isEmpty()) saved.copy(staff = Roster.initial(clock())) else saved
    }

    fun update(f: (AppState) -> AppState): AppState = synchronized(lock) {
        val next = f(_state.value)
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(AppJson.encodeToString(AppState.serializer(), next))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        _state.value = next
        next
    }

    fun log(text: String, by: Employee? = null, platform: Platform? = by?.platform, isError: Boolean = false) {
        update { it.copy(log = (listOf(LogEntry(clock(), by?.id, platform, text, isError)) + it.log).take(400)) }
    }

    /** Menandai karyawan sedang bekerja selama [block], sehingga dashboard menampilkannya langsung. */
    suspend fun <T> busy(who: Employee, task: String, block: suspend () -> T): T {
        _working.update { it + (who.id to Working(task, clock())) }
        log(task, who)
        try {
            return block()
        } finally {
            _working.update { it - who.id }
        }
    }
}
