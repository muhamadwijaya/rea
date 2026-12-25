package id.studio3d.app.social

import id.studio3d.app.core.Job
import id.studio3d.app.core.Metrics
import id.studio3d.app.core.Script
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

class TikTokApi(
    private val http: Http,
    private val secrets: Secrets,
    private val api: String = "https://open.tiktokapis.com",
    private val pollMs: Long = 5_000,
) : SocialApi {
    private var token: Pair<String, Long>? = null
    override val connected get() = secrets[SecretKeys.TT_REFRESH] != null

    /** Login Kit untuk desktop: browser kembali ke server kecil di 127.0.0.1 ponsel ini. */
    suspend fun login(openBrowser: (String) -> Unit) = withContext(Dispatchers.IO) {
        val verifier = random(48)
        val state = random(16)
        ServerSocket(PORT, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val url = "https://www.tiktok.com/v2/auth/authorize/".toHttpUrl().newBuilder()
                .addQueryParameter("client_key", need(SecretKeys.TT_KEY)).addQueryParameter("response_type", "code")
                .addQueryParameter("scope", SCOPES).addQueryParameter("redirect_uri", REDIRECT).addQueryParameter("state", state)
                .addQueryParameter("code_challenge", hexSha256(verifier)).addQueryParameter("code_challenge_method", "S256").build()
            openBrowser(url.toString())
            val code = awaitCode(server, state)
            saveTokens(
                FormBody.Builder().add("client_key", need(SecretKeys.TT_KEY)).add("client_secret", need(SecretKeys.TT_SECRET))
                    .add("code", code).add("grant_type", "authorization_code").add("redirect_uri", REDIRECT).add("code_verifier", verifier).build(),
            )
        }
    }

    private fun awaitCode(server: ServerSocket, state: String): String {
        val deadline = System.currentTimeMillis() + 5 * 60_000
        while (true) {
            server.soTimeout = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(1)
            val socket = try {
                server.accept()
            } catch (e: SocketTimeoutException) {
                throw SocialException("Login TikTok tidak diselesaikan dalam 5 menit", cause = e)
            }
            socket.use {
                it.soTimeout = 5_000
                // Browser bisa membuka koneksi kosong atau meminta favicon; abaikan.
                val path = runCatching { it.getInputStream().bufferedReader().readLine() }.getOrNull()?.split(" ")?.getOrNull(1)
                val url = path?.let { p -> runCatching { "http://127.0.0.1$p".toHttpUrl() }.getOrNull() }
                val ours = url?.encodedPath == "/callback/" && url.queryParameter("state") == state
                val page = if (ours) "Selesai. Kembali ke aplikasi Studio 3D." else "Halaman tidak dikenal."
                it.getOutputStream().write(
                    "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n<h2>$page</h2>".toByteArray(),
                )
                if (ours) {
                    return url!!.queryParameter("code")
                        ?: throw SocialException("TikTok menolak login: ${url.queryParameter("error_description") ?: url.queryParameter("error")}")
                }
            }
        }
    }

    private suspend fun saveTokens(body: FormBody): String {
        val r = http.send(Request.Builder().url("$api/v2/oauth/token/").post(body).build()).json
        val access = r["access_token"].text ?: throw SocialException("TikTok tidak mengirim token")
        // TikTok merotasi refresh token, jadi yang baru harus selalu disimpan.
        r["refresh_token"].text?.let { secrets.put(SecretKeys.TT_REFRESH to it) }
        token = access to System.currentTimeMillis() + (r["expires_in"].long - 60) * 1000
        return access
    }

    private suspend fun bearer(): String {
        token?.let { (t, until) -> if (System.currentTimeMillis() < until) return "Bearer $t" }
        val refresh = secrets[SecretKeys.TT_REFRESH] ?: throw SocialException("Akun TikTok belum terhubung")
        return "Bearer " + saveTokens(
            FormBody.Builder().add("client_key", need(SecretKeys.TT_KEY)).add("client_secret", need(SecretKeys.TT_SECRET))
                .add("grant_type", "refresh_token").add("refresh_token", refresh).build(),
        )
    }

    private fun need(key: String) = secrets[key] ?: throw SocialException("Client key dan secret TikTok belum diisi")

    private suspend fun post(path: String, body: JsonObject) = http.send(
        Request.Builder().url("$api$path").header("Authorization", bearer())
            .post(body.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())).build(),
    ).json["data"]

    override suspend fun publish(post: Post, beforeCommit: () -> Unit): Published {
        val video = post.video; val script = post.script; val privacy = post.privacy
        val creator = post("/v2/post/publish/creator_info/query/", JsonObject(emptyMap()))
        val allowed = creator["privacy_level_options"].items.mapNotNull { it.text }
        val level = if (privacy == "public") "PUBLIC_TO_EVERYONE" else "SELF_ONLY"
        if (level !in allowed) throw SocialException("Akun TikTok ini tidak mengizinkan privasi $level", "privacy_level_option_mismatch")
        val size = video.length()
        val init = try {
            post(
                "/v2/post/publish/video/init/",
                buildJsonObject {
                    putJsonObject("post_info") {
                        put("title", script.fullCaption(2200)); put("privacy_level", level)
                        put("disable_duet", false); put("disable_comment", false); put("disable_stitch", false)
                        // TikTok menolak label kerja sama berbayar pada video pribadi.
                        put("brand_content_toggle", post.ad && level != "SELF_ONLY"); put("brand_organic_toggle", false); put("is_aigc", post.ai)
                    }
                    // Satu potongan utuh berlaku sampai 64 MB; video 60 detik kita jauh di bawahnya.
                    putJsonObject("source_info") {
                        put("source", "FILE_UPLOAD"); put("video_size", size); put("chunk_size", size); put("total_chunk_count", 1)
                    }
                },
            )
        } catch (e: SocialException) {
            if (e.code != "unaudited_client_can_only_post_to_private_accounts") throw e
            throw SocialException("Aplikasi TikTok-mu belum lolos audit. Ubah privasi channel ke \"Pribadi\" atau ajukan audit di developers.tiktok.com", e.code)
        }
        val publishId = init["publish_id"].text ?: throw SocialException("TikTok tidak memberi publish_id")
        val uploadUrl = init["upload_url"].text ?: throw SocialException("TikTok tidak memberi alamat unggah")
        beforeCommit()
        http.send(
            Request.Builder().url(uploadUrl).header("Content-Range", "bytes 0-${size - 1}/$size")
                .put(video.asRequestBody("video/mp4".toMediaType())).build(),
        )
        repeat(60) {
            delay(pollMs)
            val status = post("/v2/post/publish/status/fetch/", buildJsonObject { put("publish_id", publishId) })
            when (status["status"].text) {
                "PUBLISH_COMPLETE" -> {
                    // Ejaan "publicaly" memang dari TikTok; hanya terisi untuk video publik.
                    val id = status["publicaly_available_post_id"][0].text
                    val user = creator["creator_username"].text
                    return Published(id ?: publishId, if (id != null && user != null) "https://www.tiktok.com/@$user/video/$id" else "")
                }
                "FAILED" -> throw SocialException("TikTok gagal memproses video: ${status["fail_reason"].text}")
            }
        }
        throw SocialException("TikTok belum selesai memproses video", definite = false)
    }

    override suspend fun metrics(jobs: List<Job>): Map<String, Metrics> {
        val data = post("/v2/video/list/?fields=id,title,view_count,like_count,comment_count,share_count", buildJsonObject { put("max_count", 20) })
        val videos = data["videos"].items
        return jobs.mapNotNull { job ->
            val remote = job.remoteId ?: return@mapNotNull null
            val caption = job.script?.caption?.trim().orEmpty()
            val v = videos.firstOrNull { it["id"].text == remote }
                ?: videos.firstOrNull { caption.isNotEmpty() && it["title"].text.orEmpty().startsWith(caption.take(60)) }
                ?: return@mapNotNull null
            remote to Metrics(v["view_count"].long, v["like_count"].long, v["comment_count"].long, v["share_count"].long, System.currentTimeMillis())
        }.toMap()
    }

    override suspend fun account(): Account {
        val r = http.send(
            Request.Builder().url("$api/v2/user/info/?fields=open_id,display_name,follower_count").header("Authorization", bearer()).build(),
        ).json["data"]["user"]
        return Account(r["display_name"].text ?: "TikTok", r["follower_count"].long)
    }

    companion object {
        private const val PORT = 3455
        const val REDIRECT = "http://127.0.0.1:$PORT/callback/"
        const val SCOPES = "user.info.basic,user.info.stats,video.list,video.publish"

        private fun random(bytes: Int) = ByteArray(bytes).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

        /** TikTok memakai hex, bukan base64url seperti RFC 7636. */
        fun hexSha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
