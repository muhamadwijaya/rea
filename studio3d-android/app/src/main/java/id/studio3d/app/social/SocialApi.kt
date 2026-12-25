package id.studio3d.app.social

import id.studio3d.app.core.Job
import id.studio3d.app.core.Metrics
import id.studio3d.app.core.Script
import java.io.File

data class Published(val id: String, val url: String, val note: String? = null)
data class Account(val name: String, val followers: Long)

interface SocialApi {
    val connected: Boolean

    /** Panggil [beforeCommit] tepat sebelum langkah yang bisa membuat video terbit, supaya unggahan ganda bisa dicegah. */
    suspend fun publish(video: File, script: Script, privacy: String, beforeCommit: () -> Unit): Published
    suspend fun metrics(jobs: List<Job>): Map<String, Metrics>
    suspend fun account(): Account
}

fun Script.fullCaption(limit: Int): String {
    val tags = hashtags.joinToString(" ") { "#" + it.trim().removePrefix("#").replace(" ", "") }
    return "${caption.trim()}\n\n$tags".trim().take(limit)
}
