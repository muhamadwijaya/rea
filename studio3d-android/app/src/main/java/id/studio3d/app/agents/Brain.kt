package id.studio3d.app.agents

import kotlinx.serialization.KSerializer

class AgentException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** AI sedang tidak tersedia (jatah habis atau semua model sibuk). Pekerjaan ditunda, bukan gagal. */
class PausedException(message: String) : Exception(message)

interface Brain {
    /** Kunci sudah diisi. */
    val ready: Boolean

    /** Tidak sedang menunggu jatah. */
    val available: Boolean

    /** Riset bebas; hasilnya teks. */
    suspend fun research(system: String, prompt: String): String

    /**
     * Satu keputusan agen dengan bentuk keluaran [out]. [check] melempar IllegalArgumentException (lewat require)
     * bila isinya tidak masuk akal, supaya model lain dicoba.
     */
    suspend fun <T> decide(system: String, prompt: String, out: KSerializer<T>, check: (T) -> Unit = {}): T
}
