package com.sharx.code.backend.remote

import com.sharx.code.backend.local.AppSettings
import com.sharx.code.backend.local.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class GeminiException(message: String, val code: Int = 0) : Exception(message)

data class GeminiModel(val name: String, val displayName: String, val methods: List<String>)

data class GeminiText(val text: String, val model: String, val grounded: Boolean)

/**
 * Klien REST Google AI Studio (Gemini API).
 * Dokumentasi: https://ai.google.dev/api — API key dibuat di https://aistudio.google.com/apikey
 */
class GeminiClient(private val settings: SettingsStore, private val json: Json) {

    suspend fun listModels(apiKey: String = settings.current.apiKey): List<GeminiModel> {
        requireKey(apiKey)
        val body = request("GET", "$BASE/models?pageSize=1000", apiKey, null)
        val models = json.parseToJsonElement(body).jsonObject["models"]?.jsonArray ?: JsonArray(emptyList())
        return models.map { element ->
            val obj = element.jsonObject
            GeminiModel(
                name = obj.str("name").removePrefix("models/"),
                displayName = obj.str("displayName"),
                methods = obj["supportedGenerationMethods"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            )
        }
    }

    /** Menentukan model aktif. Mode "auto" memilih Gemini Flash stabil terbaru dan menyegarkannya berkala. */
    suspend fun resolveModel(force: Boolean = false): String {
        val current = settings.current
        if (current.model != AppSettings.AUTO_MODEL) return current.model
        val fresh = current.resolvedModel.isNotBlank() &&
            System.currentTimeMillis() - current.resolvedAt < MODEL_REFRESH_MS
        if (fresh && !force) return current.resolvedModel
        val best = runCatching { pickBestModel(listModels()) }.getOrNull()
            ?: return current.resolvedModel.ifBlank { AppSettings.FALLBACK_MODEL }
        settings.update { it.copy(resolvedModel = best, resolvedAt = System.currentTimeMillis()) }
        return best
    }

    /**
     * Memanggil generateContent. [schema] memakai format OpenAPI subset Gemini.
     * [useSearch] mengaktifkan grounding Google Search (data terbaru); mode ini tidak memakai JSON mode.
     */
    suspend fun generate(
        prompt: String,
        system: String,
        schema: JsonObject? = null,
        jsonMode: Boolean = schema != null,
        useSearch: Boolean = false,
        temperature: Double = 0.4,
    ): GeminiText {
        val apiKey = settings.current.apiKey
        requireKey(apiKey)
        val body = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { addJsonObject { put("text", prompt) } }
                }
            }
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { addJsonObject { put("text", system) } }
            }
            if (useSearch) putJsonArray("tools") { addJsonObject { putJsonObject("google_search") {} } }
            putJsonObject("generationConfig") {
                put("temperature", temperature)
                if (jsonMode && !useSearch) {
                    put("responseMimeType", "application/json")
                    if (schema != null) put("responseSchema", schema)
                }
            }
        }.toString()

        var model = resolveModel()
        val raw = try {
            request("POST", "$BASE/models/$model:generateContent", apiKey, body)
        } catch (e: GeminiException) {
            // Model lama bisa dihapus Google: pilih ulang model terbaru lalu coba sekali lagi.
            if (e.code == 404 && settings.current.model == AppSettings.AUTO_MODEL) {
                model = resolveModel(force = true)
                request("POST", "$BASE/models/$model:generateContent", apiKey, body)
            } else {
                throw e
            }
        }
        return parseText(raw, model)
    }

    /** Ambil objek JSON dari jawaban model (juga menangani blok ```json). */
    fun extractJson(text: String): JsonObject {
        val trimmed = text.trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```").trim()
        runCatching { return json.parseToJsonElement(trimmed).jsonObject }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start in 0 until end) {
            runCatching { return json.parseToJsonElement(trimmed.substring(start, end + 1)).jsonObject }
        }
        throw GeminiException("Jawaban AI bukan JSON yang valid. Coba lagi.")
    }

    private fun parseText(raw: String, model: String): GeminiText {
        val root = json.parseToJsonElement(raw).jsonObject
        val candidates = root["candidates"]?.jsonArray
        if (candidates.isNullOrEmpty()) {
            val reason = root["promptFeedback"]?.jsonObject?.str("blockReason").orEmpty()
            throw GeminiException("AI tidak memberi jawaban${if (reason.isNotBlank()) " ($reason)" else ""}.")
        }
        val first = candidates.first().jsonObject
        val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
        val text = parts.joinToString("") { it.jsonObject.str("text") }
        if (text.isBlank()) {
            throw GeminiException("Jawaban AI kosong (${first.str("finishReason").ifBlank { "tanpa alasan" }}).")
        }
        return GeminiText(text = text, model = model, grounded = first["groundingMetadata"] != null)
    }

    private suspend fun request(method: String, url: String, apiKey: String, body: String?): String =
        withContext(Dispatchers.IO) {
            val conn = try {
                (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 20_000
                    readTimeout = 120_000
                    setRequestProperty("x-goog-api-key", apiKey)
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    if (body != null) {
                        doOutput = true
                        outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    }
                }
            } catch (e: IOException) {
                throw GeminiException("Tidak bisa terhubung ke Google AI Studio. Periksa koneksi internet.")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw GeminiException(describeError(text, code), code)
                text
            } catch (e: IOException) {
                throw GeminiException("Koneksi ke Google AI Studio terputus: ${e.message ?: "IO error"}")
            } finally {
                conn.disconnect()
            }
        }

    private fun describeError(body: String, code: Int): String {
        val message = runCatching {
            json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.str("message")
        }.getOrNull().orEmpty()
        val hint = when {
            code == 400 && message.contains("API key", ignoreCase = true) -> "API key tidak valid."
            code == 401 || code == 403 -> "API key ditolak atau tidak punya akses."
            code == 404 -> "Model tidak ditemukan."
            code == 429 -> "Kuota Google AI Studio habis / terlalu banyak permintaan. Coba lagi nanti."
            code >= 500 -> "Server Google AI Studio sedang bermasalah."
            else -> "Permintaan gagal (HTTP $code)."
        }
        return if (message.isBlank()) hint else "$hint $message"
    }

    private fun requireKey(apiKey: String) {
        if (apiKey.isBlank()) {
            throw GeminiException("API key Google AI Studio belum diisi. Buka Pengaturan untuk menambahkannya.")
        }
    }

    companion object {
        const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        private const val MODEL_REFRESH_MS = 3L * 24 * 60 * 60 * 1000

        private val STABLE_FLASH = Regex("^gemini-(\\d+(?:\\.\\d+)?)-flash$")
        private val PREVIEW_FLASH = Regex("^gemini-(\\d+(?:\\.\\d+)?)-flash-preview(?:-[\\w-]+)?$")
        private val NON_TEXT = listOf("image", "tts", "audio", "live", "embedding", "lite")

        /** Pilih Gemini Flash terbaru: stabil bernomor > alias latest > preview > flash lain. */
        fun pickBestModel(models: List<GeminiModel>): String? {
            val names = models.filter { "generateContent" in it.methods }.map { it.name }
            fun newest(regex: Regex) = names
                .mapNotNull { name -> regex.find(name)?.groupValues?.get(1)?.toDoubleOrNull()?.let { name to it } }
                .maxByOrNull { it.second }?.first
            return newest(STABLE_FLASH)
                ?: names.firstOrNull { it == "gemini-flash-latest" }
                ?: newest(PREVIEW_FLASH)
                ?: names.firstOrNull { name -> "flash" in name && NON_TEXT.none { it in name } }
        }
    }
}

/** Pembuat skema JSON (OpenAPI subset) untuk structured output Gemini. */
object Schema {
    fun str(description: String? = null) = buildJsonObject {
        put("type", "STRING")
        description?.let { put("description", it) }
    }

    fun int() = buildJsonObject { put("type", "INTEGER") }
    fun bool() = buildJsonObject { put("type", "BOOLEAN") }
    fun arr(items: JsonObject) = buildJsonObject {
        put("type", "ARRAY")
        put("items", items)
    }

    fun obj(vararg props: Pair<String, JsonObject>, required: List<String> = props.map { it.first }) =
        buildJsonObject {
            put("type", "OBJECT")
            putJsonObject("properties") { props.forEach { (k, v) -> put(k, v) } }
            putJsonArray("required") { required.forEach { add(it) } }
        }
}

internal fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.bool(key: String): Boolean =
    (this[key] as? JsonPrimitive)?.contentOrNull?.equals("true", ignoreCase = true) == true
