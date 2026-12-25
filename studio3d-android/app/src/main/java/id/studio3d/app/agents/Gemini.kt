package id.studio3d.app.agents

import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import id.studio3d.app.social.Http
import id.studio3d.app.social.SocialException
import id.studio3d.app.social.get
import id.studio3d.app.social.items
import id.studio3d.app.social.text
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.Base64

@kotlinx.serialization.Serializable data class SpokenWord(val text: String, val start: Double, val end: Double)

/** Google AI Studio: suara narator dan transkrip. Keduanya punya tingkat gratis. */
class Gemini(private val http: Http, private val secrets: Secrets, private val base: String = "https://generativelanguage.googleapis.com") {
    val ready get() = secrets[SecretKeys.GEMINI] != null
    private val json = "application/json".toMediaType()
    private fun key() = secrets[SecretKeys.GEMINI] ?: throw AgentException("Kunci Google AI Studio belum diisi di Pengaturan")

    /** WAV 24 kHz. Model berikutnya dicoba bila jatah gratis model pertama habis atau sedang bermasalah. */
    suspend fun speak(text: String, voice: String, style: String): ByteArray {
        var last: SocialException? = null
        for (model in VOICE_MODELS) {
            try {
                val r = interact(buildJsonObject {
                    put("model", model)
                    putJsonArray("input") {
                        addJsonObject {
                            put("type", "user_input")
                            putJsonArray("content") {
                                addJsonObject {
                                    put("type", "text"); put("text", text)
                                    putJsonArray("annotations") { addJsonObject { put("type", "speech_metadata"); put("style", style) } }
                                }
                            }
                        }
                    }
                    putJsonObject("response_format") { put("type", "audio") }
                    putJsonObject("generation_config") { putJsonArray("speech_config") { addJsonObject { put("voice", voice) } } }
                })
                val data = output(r).lastOrNull { it["type"].text == "audio" }["data"].text ?: throw SocialException("Gemini tidak mengirim suara")
                return Base64.getDecoder().decode(data)
            } catch (e: SocialException) {
                if (e.code in BAD_KEY) throw AgentException("Kunci Google AI Studio ditolak: ${e.message}", e)
                last = e
            }
        }
        throw AgentException("Suara Gemini tidak tersedia: ${last?.message}", last)
    }

    /** Transkrip dengan waktu tiap kata, dalam detik sejak awal [audio]. */
    suspend fun transcribe(audio: File, mime: String, languages: List<String>): List<SpokenWord> {
        val start = http.send(
            Request.Builder().url("$base/upload/v1beta/files").header("x-goog-api-key", key())
                .header("X-Goog-Upload-Protocol", "resumable").header("X-Goog-Upload-Command", "start")
                .header("X-Goog-Upload-Header-Content-Length", audio.length().toString()).header("X-Goog-Upload-Header-Content-Type", mime)
                .post("""{"file":{"display_name":"audio"}}""".toRequestBody(json)).build(),
        )
        val session = start.headers["X-Goog-Upload-URL"] ?: throw SocialException("Google tidak memberi alamat unggah")
        val file = http.send(
            Request.Builder().url(session).header("X-Goog-Upload-Offset", "0").header("X-Goog-Upload-Command", "upload, finalize")
                .post(audio.asRequestBody(mime.toMediaType())).build(),
        ).json["file"]
        try {
            val r = interact(buildJsonObject {
                put("model", "gemini-transcribe-1")
                putJsonArray("input") { addJsonObject { put("type", "audio"); put("uri", file["uri"].text); put("mime_type", mime) } }
                putJsonObject("generation_config") {
                    putJsonObject("transcription_config") {
                        putJsonArray("language_codes") { languages.forEach { add(it) } }
                        putJsonObject("mode") { put("type", "verbatim"); putJsonArray("timestamp_granularities") { add("word") } }
                    }
                }
            })
            return output(r).flatMap { it["annotations"].items }.filter { it["type"].text == "word_info" }.mapNotNull { w ->
                val from = seconds(w["start_offset"]); val to = seconds(w["end_offset"]); val word = w["text"].text?.trim()
                if (from == null || to == null || word.isNullOrEmpty()) null else SpokenWord(word, from, to)
            }
        } finally {
            // Berkas dihapus dari Google segera setelah dipakai; bila gagal, Google menghapusnya sendiri setelah 48 jam.
            file["name"].text?.let { name -> runCatching { http.raw(Request.Builder().url("$base/v1beta/$name").header("x-goog-api-key", key()).delete().build()) } }
        }
    }

    private suspend fun interact(body: JsonObject): JsonElement = http.send(
        Request.Builder().url("$base/v1beta/interactions").header("x-goog-api-key", key()).header("Api-Revision", "2026-05-20")
            .post(body.toString().toRequestBody(json)).build(),
    ).json

    private fun output(r: JsonElement) = r["steps"].items.filter { it["type"].text == "model_output" }.flatMap { it["content"].items }
    private fun seconds(e: JsonElement?) = (e as? JsonPrimitive)?.content?.removeSuffix("s")?.toDoubleOrNull()

    companion object {
        private val VOICE_MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts")
        private val BAD_KEY = setOf("401", "403")
        val VOICES = listOf("Puck" to "ceria", "Zephyr" to "cerah", "Fenrir" to "semangat", "Leda" to "muda", "Kore" to "tegas", "Charon" to "informatif", "Aoede" to "ringan", "Sulafat" to "hangat")
    }
}
