package id.studio3d.app.social

import id.studio3d.app.core.Job
import id.studio3d.app.core.Metrics
import id.studio3d.app.core.Script
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class DeviceCode(val userCode: String, val url: String, internal val deviceCode: String, internal val intervalSec: Long, internal val expiresAt: Long)

class YouTubeApi(
    private val http: Http,
    private val secrets: Secrets,
    private val api: String = "https://www.googleapis.com",
    private val auth: String = "https://oauth2.googleapis.com",
) : SocialApi {
    private var token: Pair<String, Long>? = null
    override val connected get() = secrets[SecretKeys.YT_REFRESH] != null

    /** OAuth untuk perangkat: pemilik memasukkan kode di google.com/device, tanpa server perantara. */
    suspend fun startLogin(): DeviceCode {
        val r = http.send(
            Request.Builder().url("$auth/device/code").post(
                FormBody.Builder().add("client_id", need(SecretKeys.YT_ID)).add("scope", "https://www.googleapis.com/auth/youtube").build(),
            ).build(),
        ).json
        return DeviceCode(
            r["user_code"].text!!, r["verification_url"].text ?: "https://www.google.com/device", r["device_code"].text!!,
            r["interval"].long.coerceAtLeast(5), System.currentTimeMillis() + r["expires_in"].long * 1000,
        )
    }

    suspend fun awaitLogin(code: DeviceCode) {
        var wait = code.intervalSec
        while (System.currentTimeMillis() < code.expiresAt) {
            delay(wait * 1000)
            val r = http.raw(
                Request.Builder().url("$auth/token").post(
                    FormBody.Builder().add("client_id", need(SecretKeys.YT_ID)).add("client_secret", need(SecretKeys.YT_SECRET))
                        .add("device_code", code.deviceCode).add("grant_type", "urn:ietf:params:oauth:grant-type:device_code").build(),
                ).build(),
            ).json
            when (val error = r["error"].text) {
                null -> {
                    secrets.put(SecretKeys.YT_REFRESH to (r["refresh_token"].text ?: throw SocialException("Google tidak mengirim refresh token")))
                    token = null
                    return
                }
                "authorization_pending" -> Unit
                "slow_down" -> wait += 5
                else -> throw SocialException("Login YouTube gagal: ${r["error_description"].text ?: error}", error)
            }
        }
        throw SocialException("Kode login YouTube sudah kedaluwarsa")
    }

    private fun need(key: String) = secrets[key] ?: throw SocialException("Client ID dan secret YouTube belum diisi")

    private suspend fun bearer(): String {
        token?.let { (t, until) -> if (System.currentTimeMillis() < until) return "Bearer $t" }
        val refresh = secrets[SecretKeys.YT_REFRESH] ?: throw SocialException("Akun YouTube belum terhubung")
        val r = http.send(
            Request.Builder().url("$auth/token").post(
                FormBody.Builder().add("client_id", need(SecretKeys.YT_ID)).add("client_secret", need(SecretKeys.YT_SECRET))
                    .add("grant_type", "refresh_token").add("refresh_token", refresh).build(),
            ).build(),
        ).json
        val t = r["access_token"].text ?: throw SocialException("Token YouTube tidak diterima")
        token = t to System.currentTimeMillis() + (r["expires_in"].long - 60) * 1000
        return "Bearer $t"
    }

    override suspend fun publish(post: Post, beforeCommit: () -> Unit): Published {
        val video = post.video; val script = post.script; val privacy = post.privacy
        val body = buildJsonObject {
            putJsonObject("snippet") {
                put("title", script.title.take(100).replace("<", "").replace(">", ""))
                put("description", script.fullCaption(4900).replace("<", "").replace(">", ""))
                put("categoryId", "24")
                putJsonArray("tags") { script.hashtags.take(12).forEach { add(it.removePrefix("#").take(30)) } }
            }
            putJsonObject("status") {
                put("privacyStatus", privacy)
                put("selfDeclaredMadeForKids", false)
            }
            if (post.ad) putJsonObject("paidProductPlacementDetails") { put("hasPaidProductPlacement", true) }
        }
        val start = http.send(
            Request.Builder().url("$api/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status${if (post.ad) ",paidProductPlacementDetails" else ""}")
                .header("Authorization", bearer()).header("X-Upload-Content-Type", "video/mp4")
                .header("X-Upload-Content-Length", video.length().toString())
                .post(body.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())).build(),
        )
        val session = start.headers["Location"] ?: throw SocialException("YouTube tidak memberi alamat unggah")
        beforeCommit()
        val done = http.send(
            Request.Builder().url(session).header("Authorization", bearer()).put(video.asRequestBody("video/mp4".toMediaType())).build(),
        ).json
        val id = done["id"].text ?: throw SocialException("YouTube tidak mengembalikan ID video", definite = false)
        val actual = done["status"]["privacyStatus"].text
        return Published(
            id, "https://www.youtube.com/shorts/$id",
            if (actual != null && actual != privacy) "YouTube menyetel video ini \"$actual\", bukan \"$privacy\". Proyek API mungkin belum lolos audit." else null,
        )
    }

    override suspend fun metrics(jobs: List<Job>): Map<String, Metrics> = jobs.mapNotNull { it.remoteId }.chunked(50).flatMap { ids ->
        get("videos", "part" to "statistics", "id" to ids.joinToString(","))["items"].items.map { v ->
            val s = v["statistics"]
            v["id"].text!! to Metrics(s["viewCount"].long, s["likeCount"].long, s["commentCount"].long, 0, System.currentTimeMillis())
        }
    }.toMap()

    override suspend fun account(): Account {
        val c = get("channels", "part" to "snippet,statistics", "mine" to "true")["items"][0]
            ?: throw SocialException("Akun Google ini belum punya channel YouTube")
        return Account(c["snippet"]["title"].text ?: "YouTube", c["statistics"]["subscriberCount"].long)
    }

    /** Judul video terpopuler di negara penonton, bahan mentah untuk periset tren. */
    suspend fun popular(country: String): List<String> =
        get("videos", "part" to "snippet", "chart" to "mostPopular", "regionCode" to country, "maxResults" to "25")["items"].items
            .mapNotNull { it["snippet"]["title"].text }

    private suspend fun get(path: String, vararg query: Pair<String, String>) = http.send(
        Request.Builder().url("$api/youtube/v3/$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build())
            .header("Authorization", bearer()).build(),
    ).json
}
