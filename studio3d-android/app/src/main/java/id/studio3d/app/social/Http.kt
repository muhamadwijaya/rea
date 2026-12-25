package id.studio3d.app.social

import id.studio3d.app.core.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** [definite] berarti server menjawab dan menolak, jadi pasti tidak ada yang terbit. */
class SocialException(message: String, val code: String = "", val definite: Boolean = true, cause: Throwable? = null) :
    Exception(message, cause)

class Http(client: OkHttpClient = OkHttpClient(), readMinutes: Long = 3) {
    private val client = client.newBuilder().connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(readMinutes, TimeUnit.MINUTES).writeTimeout(10, TimeUnit.MINUTES).build()

    class Reply(val code: Int, val headers: okhttp3.Headers, val body: String) {
        val json: JsonElement by lazy { runCatching { AppJson.parseToJsonElement(body) }.getOrDefault(JsonObject(emptyMap())) }
    }

    suspend fun raw(request: Request): Reply = withContext(Dispatchers.IO) {
        try {
            client.newCall(request).execute().use { Reply(it.code, it.headers, it.body?.string().orEmpty()) }
        } catch (e: IOException) {
            throw SocialException("Koneksi ke ${request.url.host} gagal", definite = false, cause = e)
        }
    }

    suspend fun send(request: Request): Reply {
        val r = raw(request)
        // TikTok menyertakan objek error berkode "ok" pada jawaban yang sukses.
        val error = r.json["error"]
        val code = error["code"].text ?: error["type"].text ?: error.text ?: ""
        if (r.code !in 200..299 || (error != null && code != "ok")) {
            val message = error["message"].text ?: r.json["error_description"].text ?: "HTTP ${r.code}"
            throw SocialException("${request.url.host}: $message", code, definite = r.code < 500)
        }
        return r
    }
}

operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
operator fun JsonElement?.get(index: Int): JsonElement? = (this as? JsonArray)?.getOrNull(index)
val JsonElement?.text: String? get() = (this as? JsonPrimitive)?.contentOrNull
val JsonElement?.long: Long get() = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } ?: 0
val JsonElement?.items: List<JsonElement> get() = (this as? JsonArray).orEmpty()
