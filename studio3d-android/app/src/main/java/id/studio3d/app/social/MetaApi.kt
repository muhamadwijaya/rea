package id.studio3d.app.social

import id.studio3d.app.core.Job
import id.studio3d.app.core.Metrics
import id.studio3d.app.core.Script
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.core.Secrets
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

data class MetaPage(val id: String, val name: String, val token: String, val igId: String?, val igName: String?)

/** Koneksi Graph API yang dipakai bersama oleh Instagram dan Facebook. */
class MetaGraph(private val http: Http, private val secrets: Secrets, private val graph: String = "https://graph.facebook.com/$VERSION") {
    val pageToken get() = secrets[SecretKeys.META_PAGE_TOKEN] ?: throw SocialException("Akun Meta belum terhubung")

    /** Menukar token pengguna jadi token jangka panjang (bila App ID diisi) lalu membaca daftar Halaman. */
    suspend fun pages(userToken: String): List<MetaPage> {
        val app = secrets[SecretKeys.META_APP]
        val secret = secrets[SecretKeys.META_SECRET]
        val token = if (app != null && secret != null) {
            get(
                "oauth/access_token", null, "grant_type" to "fb_exchange_token", "client_id" to app,
                "client_secret" to secret, "fb_exchange_token" to userToken,
            )["access_token"].text ?: userToken
        } else userToken
        return get("me/accounts", token, "fields" to "id,name,access_token,instagram_business_account{id,username}", "limit" to "100")["data"].items
            .mapNotNull { p ->
                MetaPage(
                    p["id"].text ?: return@mapNotNull null, p["name"].text.orEmpty(), p["access_token"].text ?: return@mapNotNull null,
                    p["instagram_business_account"]["id"].text, p["instagram_business_account"]["username"].text,
                )
            }
    }

    fun use(page: MetaPage) = secrets.put(
        SecretKeys.META_PAGE to page.id, SecretKeys.META_PAGE_NAME to page.name, SecretKeys.META_PAGE_TOKEN to page.token,
        SecretKeys.META_IG to page.igId, SecretKeys.META_IG_NAME to page.igName,
    )

    suspend fun get(path: String, token: String?, vararg query: Pair<String, String>): JsonElement = http.send(
        Request.Builder().url("$graph/$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build())
            .apply { token?.let { header("Authorization", "Bearer $it") } }.build(),
    ).json

    suspend fun post(path: String, vararg form: Pair<String, String>): JsonElement = http.send(
        Request.Builder().url("$graph/$path").header("Authorization", "Bearer $pageToken")
            .post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()).build(),
    ).json

    suspend fun upload(url: String, video: File) {
        val r = http.send(
            Request.Builder().url(url).header("Authorization", "OAuth $pageToken").header("offset", "0")
                .header("file_size", video.length().toString())
                .post(video.asRequestBody("application/octet-stream".toMediaType())).build(),
        ).json
        if (r["success"].text != "true") throw SocialException("Unggahan ke Meta gagal: ${r["message"].text}")
    }

    companion object { const val VERSION = "v27.0" }
}

class InstagramApi(private val graph: MetaGraph, private val secrets: Secrets, private val pollMs: Long = 5_000) : SocialApi {
    override val connected get() = secrets[SecretKeys.META_IG] != null
    private val ig get() = secrets[SecretKeys.META_IG] ?: throw SocialException("Halaman Facebook ini belum ditautkan ke akun Instagram profesional")

    override suspend fun publish(post: Post, beforeCommit: () -> Unit): Published {
        val video = post.video; val script = post.script
        val container = graph.post(
            "$ig/media", "media_type" to "REELS", "upload_type" to "resumable",
            "caption" to script.fullCaption(2200), "share_to_feed" to "true",
        )
        val id = container["id"].text ?: throw SocialException("Instagram tidak memberi ID kontainer")
        graph.upload(container["uri"].text ?: "https://rupload.facebook.com/ig-api-upload/${MetaGraph.VERSION}/$id", video)
        awaitReady(id)
        beforeCommit()
        val media = graph.post("$ig/media_publish", "creation_id" to id)["id"].text
            ?: throw SocialException("Instagram tidak mengembalikan ID media", definite = false)
        val link = runCatching { graph.get(media, graph.pageToken, "fields" to "permalink")["permalink"].text }.getOrNull()
        return Published(media, link.orEmpty())
    }

    private suspend fun awaitReady(id: String) {
        repeat(60) {
            val s = graph.get(id, graph.pageToken, "fields" to "status_code,status")
            when (s["status_code"].text) {
                "FINISHED" -> return
                "ERROR", "EXPIRED" -> throw SocialException("Instagram gagal memproses video: ${s["status"].text}")
            }
            delay(pollMs)
        }
        throw SocialException("Instagram belum selesai memproses video", definite = false)
    }

    override suspend fun metrics(jobs: List<Job>): Map<String, Metrics> = jobs.mapNotNull { it.remoteId }.associateWith { id ->
        val m = graph.get("$id/insights", graph.pageToken, "metric" to "views,likes,comments,shares")["data"].items
            .associate { it["name"].text to it["values"][0]["value"].long }
        Metrics(m["views"] ?: 0, m["likes"] ?: 0, m["comments"] ?: 0, m["shares"] ?: 0, System.currentTimeMillis())
    }

    override suspend fun account(): Account {
        val r = graph.get(ig, graph.pageToken, "fields" to "username,followers_count")
        return Account("@" + r["username"].text, r["followers_count"].long)
    }
}

class FacebookApi(private val graph: MetaGraph, private val secrets: Secrets, private val pollMs: Long = 5_000) : SocialApi {
    override val connected get() = secrets[SecretKeys.META_PAGE] != null
    private val page get() = secrets[SecretKeys.META_PAGE] ?: throw SocialException("Halaman Facebook belum dipilih")

    override suspend fun publish(post: Post, beforeCommit: () -> Unit): Published {
        val video = post.video; val script = post.script; val privacy = post.privacy
        val start = graph.post("$page/video_reels", "upload_phase" to "start")
        val id = start["video_id"].text ?: throw SocialException("Facebook tidak memberi video_id")
        graph.upload(start["upload_url"].text ?: throw SocialException("Facebook tidak memberi alamat unggah"), video)
        beforeCommit()
        graph.post(
            "$page/video_reels", "upload_phase" to "finish", "video_id" to id,
            "video_state" to if (privacy == "public") "PUBLISHED" else "DRAFT",
            "title" to script.title.take(255), "description" to script.fullCaption(5000),
        )
        repeat(60) {
            val s = graph.get(id, graph.pageToken, "fields" to "status")["status"]
            if (s["video_status"].text == "error") {
                val why = s["processing_phase"]["error"]["message"].text ?: s["publishing_phase"]["error"]["message"].text
                throw SocialException("Facebook gagal memproses video: $why")
            }
            if (s["publishing_phase"]["status"].text == "complete") return Published(id, "https://www.facebook.com/reel/$id")
            delay(pollMs)
        }
        return Published(id, "https://www.facebook.com/reel/$id", "Facebook masih memproses video ini.")
    }

    override suspend fun metrics(jobs: List<Job>): Map<String, Metrics> = jobs.mapNotNull { it.remoteId }.associateWith { id ->
        val r = graph.get(id, graph.pageToken, "fields" to "views,likes.summary(true).limit(0),comments.summary(true).limit(0)")
        Metrics(r["views"].long, r["likes"]["summary"]["total_count"].long, r["comments"]["summary"]["total_count"].long, 0, System.currentTimeMillis())
    }

    override suspend fun account(): Account {
        val r = graph.get(page, graph.pageToken, "fields" to "name,followers_count")
        return Account(r["name"].text ?: "Facebook", r["followers_count"].long)
    }
}
