package id.studio3d.app.trend

import id.studio3d.app.social.Http
import id.studio3d.app.social.YouTubeApi
import okhttp3.Request

/** Sinyal tren terukur yang diberikan ke periset, di luar pencarian web milik Claude. */
class TrendSources(
    private val http: Http,
    private val youtube: YouTubeApi,
    private val trendsUrl: String = "https://trends.google.com/trending/rss",
) {
    /** Sumber yang gagal dilaporkan apa adanya supaya agen tidak mengira tidak ada tren. */
    suspend fun collect(country: String): String {
        val google = runCatching {
            parseTrends(http.send(Request.Builder().url("$trendsUrl?geo=$country").build()).body).joinToString("\n") { "- $it" }
        }.getOrElse { "(tidak tersedia: ${it.message})" }
        val popular = if (!youtube.connected) "(tidak tersedia: YouTube belum terhubung)" else runCatching {
            youtube.popular(country).joinToString("\n") { "- $it" }
        }.getOrElse { "(tidak tersedia: ${it.message})" }
        return "PENCARIAN GOOGLE YANG SEDANG NAIK ($country):\n$google\n\nVIDEO YOUTUBE TERPOPULER ($country):\n$popular"
    }

    companion object {
        private val item = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
        private val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
        private val traffic = Regex("<ht:approx_traffic>(.*?)</ht:approx_traffic>")

        fun parseTrends(rss: String): List<String> = item.findAll(rss).mapNotNull { m ->
            val name = title.find(m.groupValues[1])?.groupValues?.get(1)?.removePrefix("<![CDATA[")?.removeSuffix("]]>")?.trim()
                ?.replace("&amp;", "&")?.replace("&#39;", "'")?.replace("&quot;", "\"") ?: return@mapNotNull null
            traffic.find(m.groupValues[1])?.let { "$name (${it.groupValues[1]} pencarian)" } ?: name
        }.take(25).toList()
    }
}
