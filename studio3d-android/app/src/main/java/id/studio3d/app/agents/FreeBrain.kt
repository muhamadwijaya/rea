package id.studio3d.app.agents

import id.studio3d.app.core.AppJson
import id.studio3d.app.core.FreeAi
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import id.studio3d.app.core.Store
import id.studio3d.app.social.Http
import id.studio3d.app.social.SocialException
import id.studio3d.app.social.get
import id.studio3d.app.social.items
import id.studio3d.app.social.long
import id.studio3d.app.social.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** Satu model gratis. [schema]: menerima JSON Schema; [json]: hanya mode JSON biasa. */
class FreeModel(val id: String, val schema: Boolean, val json: Boolean)

/**
 * Otak karyawan: hanya model OpenRouter berharga nol. Daftarnya diperbarui sendiri, dan model yang gagal
 * langsung diganti model gratis berikutnya sampai ada yang menjawab dengan benar.
 */
class FreeBrain(
    private val http: Http,
    private val secrets: Secrets,
    private val store: Store,
    private val base: String = "https://openrouter.ai/api/v1",
    private val clock: () -> Long = System::currentTimeMillis,
    /** Riset dengan akses web, atau null bila tidak tersedia. */
    private val web: suspend (String, String) -> String? = { _, _ -> null },
) : Brain {
    private val turns = Semaphore(2)
    private val resting = ConcurrentHashMap<String, Long>()
    @Volatile private var models = emptyList<FreeModel>()
    @Volatile private var loadedAt = 0L

    override val ready get() = secrets[SecretKeys.OPENROUTER] != null
    override val available get() = clock() >= store.state.value.ai.blockedUntil

    override suspend fun research(system: String, prompt: String): String =
        web(system, prompt) ?: ask(
            "$system\nKamu tidak punya akses web saat ini. Pakai hanya data yang diberikan dan pengetahuan umum; tandai jelas mana yang perkiraan, dan jangan menyebut sumber yang tidak ada di data.",
            prompt, null,
        ) { it }

    override suspend fun <T> decide(system: String, prompt: String, out: KSerializer<T>, check: (T) -> Unit): T {
        val schema = toJson(jsonSchemaOf(out.descriptor))
        return ask("$system\n\nJawab HANYA dengan satu objek JSON yang mengikuti skema ini, tanpa teks lain:\n$schema", prompt, schema) {
            AppJson.decodeFromString(out, objectIn(it)).also(check)
        }
    }

    /** Mengambil daftar model gratis terbaru; dipanggil otomatis, juga dari tombol di Pengaturan. */
    suspend fun refresh(): List<FreeModel> {
        val found = freeModels(http.send(Request.Builder().url("$base/models").build()).json)
        if (found.isEmpty()) throw AgentException("OpenRouter sedang tidak punya model gratis")
        val old = store.state.value.ai.models
        models = found; loadedAt = clock()
        store.update { s -> s.copy(ai = s.ai.copy(models = found.map { it.id }, refreshedAt = loadedAt)) }
        val fresh = found.map { it.id } - old.toSet()
        if (old.isNotEmpty() && fresh.isNotEmpty()) store.log("Model gratis baru di OpenRouter: ${fresh.take(3).joinToString()}")
        return found
    }

    private suspend fun <T> ask(system: String, prompt: String, schema: JsonElement?, read: (String) -> T): T = turns.withPermit {
        val key = secrets[SecretKeys.OPENROUTER] ?: throw AgentException("Kunci OpenRouter belum diisi di Pengaturan")
        if (!available) throw PausedException(store.state.value.ai.note)
        val tried = mutableSetOf<String>()
        var last = "tidak ada jawaban"
        // Putaran kedua memakai daftar terbaru, untuk model yang baru muncul sejak daftar terakhir.
        for (round in 0..1) {
            if (round == 1 || models.isEmpty() || clock() - loadedAt > REFRESH) {
                try { refresh() } catch (e: SocialException) { if (models.isEmpty()) throw PausedException("Daftar model OpenRouter tidak bisa diambil: ${e.message}") }
            }
            val queue = models.filter { it.id !in tried }.sortedBy { (resting[it.id] ?: 0).let { until -> if (until > clock()) until else 0 } }
            for (m in queue) {
                tried += m.id
                try {
                    val answer = read(call(key, m, system, prompt, schema))
                    resting.remove(m.id)
                    note { it.copy(calls = it.calls + 1, lastModel = m.id, blockedUntil = 0, note = "") }
                    return@withPermit answer
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Skip) {
                    last = "${m.id}: ${e.message}"
                    resting[m.id] = clock() + e.restMs
                } catch (e: IllegalArgumentException) {
                    // SerializationException termasuk di sini: jawabannya bukan JSON yang diminta.
                    last = "${m.id}: jawaban tidak sesuai format"
                    resting[m.id] = clock() + 30 * MINUTE
                }
                note { it.copy(calls = it.calls + 1, switches = it.switches + 1) }
            }
        }
        pause(clock() + 10 * MINUTE, "Semua ${tried.size} model gratis sedang bermasalah, dicoba lagi otomatis. Terakhir $last")
    }

    private class Skip(message: String, val restMs: Long) : Exception(message)

    private suspend fun call(key: String, m: FreeModel, system: String, prompt: String, schema: JsonElement?): String {
        val body = buildJsonObject {
            put("model", m.id)
            put("max_tokens", 12_000)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject { put("role", "user"); put("content", prompt) }
            }
            if (schema != null && m.schema) putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") { put("name", "jawaban"); put("strict", true); put("schema", schema) }
            } else if (schema != null && m.json) putJsonObject("response_format") { put("type", "json_object") }
        }
        var waited = false
        while (true) {
            val r = try {
                http.raw(
                    Request.Builder().url("$base/chat/completions").header("Authorization", "Bearer $key")
                        .post(body.toString().toRequestBody("application/json".toMediaType())).build(),
                )
            } catch (e: SocialException) {
                throw Skip("koneksi gagal", 2 * MINUTE)
            }
            // OpenRouter bisa mengirim galat di dalam jawaban 200.
            val choice = r.json["choices"][0]
            val error = r.json["error"] ?: choice["error"]
            val code = error["code"].long.toInt().takeIf { it != 0 } ?: r.code
            if (error == null && r.code in 200..299) {
                if (choice["finish_reason"].text == "length") throw Skip("jawaban terpotong", 10 * MINUTE)
                return choice["message"]["content"].text?.replace(THINK, "")?.trim()?.ifEmpty { null } ?: throw Skip("jawaban kosong", 10 * MINUTE)
            }
            val message = error["message"].text ?: "HTTP ${r.code}"
            val reset = (error["metadata"]["headers"]["X-RateLimit-Reset"].text ?: r.headers["X-RateLimit-Reset"])?.toLongOrNull()
            when {
                code == 401 -> throw AgentException("Kunci OpenRouter ditolak. Periksa kembali di Pengaturan")
                code == 402 -> throw AgentException("Saldo OpenRouter minus, sehingga model gratis ikut ditolak: $message")
                // Batas akun, bukan batas model: pindah model tidak menolong.
                code == 429 && "per-day" in message -> pause(reset ?: (clock() + 60 * MINUTE), "Jatah harian model gratis OpenRouter habis, tim lanjut otomatis setelah jatah kembali")
                code == 429 && "per-min" in message && !waited -> { waited = true; delay(((reset ?: 0) - clock()).coerceIn(5_000, 60_000)) }
                code == 429 -> throw Skip("sedang ramai", 3 * MINUTE)
                code == 400 || code == 404 -> throw Skip(message, 6 * 60 * MINUTE)
                else -> throw Skip(message, 5 * MINUTE)
            }
        }
    }

    private fun pause(until: Long, why: String): Nothing {
        note { it.copy(blockedUntil = until, note = why) }
        throw PausedException(why)
    }

    private fun note(f: (FreeAi) -> FreeAi) = store.update { s ->
        val day = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        s.copy(ai = f(if (s.ai.day == day) s.ai else s.ai.copy(day = day, calls = 0, switches = 0)))
    }

    companion object {
        private const val MINUTE = 60_000L
        private const val REFRESH = 6 * 60 * MINUTE
        private val THINK = Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)
        private val SIZE = Regex("(?<![\\d.])(\\d+(?:\\.\\d+)?)b(?![a-z])")

        /**
         * Hanya model yang SEMUA komponen harganya nol: sebagian model bertarif token nol tetap menagih per permintaan.
         * Urutan: yang mendukung skema dulu, lalu yang terbaru. Router acak "openrouter/free" jadi cadangan terakhir.
         */
        fun freeModels(list: JsonElement): List<FreeModel> = list["data"].items.filter { m ->
            val prices = (m["pricing"] as? JsonObject).orEmpty()
            val id = m["id"].text.orEmpty()
            val size = SIZE.find(id)?.groupValues?.get(1)?.toDoubleOrNull()
            (id.endsWith(":free") || id == ROUTER) && !id.startsWith("~") &&
                "prompt" in prices && prices.values.all(::isZero) &&
                m["architecture"]["output_modalities"].items.map { it.text } == listOf("text") &&
                m["context_length"].long >= 32_000 && (size == null || size >= 12) && "toolcall" !in id
        }.map { m ->
            val p = m["supported_parameters"].items.mapNotNull { it.text }
            m["created"].long to FreeModel(m["id"].text!!, "structured_outputs" in p, "response_format" in p)
        }.sortedWith(compareBy({ it.second.id == ROUTER }, { !it.second.schema }, { !it.second.json }, { -it.first })).map { it.second }

        private const val ROUTER = "openrouter/free"

        private fun isZero(e: JsonElement): Boolean = when (e) {
            is JsonPrimitive -> e.contentOrNull.let { it == null || it.toDoubleOrNull() == 0.0 }
            is JsonObject -> e.values.all(::isZero)
            is JsonArray -> e.all(::isZero)
        }

        /** Sebagian model membungkus JSON dengan pagar kode atau kalimat pembuka. */
        fun objectIn(s: String): String {
            val from = s.indexOf('{'); val to = s.lastIndexOf('}')
            require(from in 0 until to) { "Tidak ada JSON" }
            return s.substring(from, to + 1)
        }

        fun toJson(v: Any?): JsonElement = when (v) {
            is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
            is List<*> -> JsonArray(v.map(::toJson))
            is Boolean -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            else -> JsonPrimitive(v?.toString())
        }
    }
}
