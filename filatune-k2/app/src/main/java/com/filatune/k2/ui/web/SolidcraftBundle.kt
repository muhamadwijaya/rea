package com.filatune.k2.ui.web

import android.content.res.AssetManager
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Build web SolidCraft yang dibundel di aset APK rilis (`assets/solidcraft/`, lihat third_party/solidcraft).
 *
 * Halaman disajikan dari origin HTTPS tetap [HOST] (seperti WebViewAssetLoader) agar penyimpanan browser,
 * modul JS, dan WebAssembly bekerja seperti di situs aslinya, tanpa jaringan. Build debug tidak membawanya.
 */
object SolidcraftBundle {
    const val HOST = "appassets.androidplatform.net"
    const val PREFIX = "/solidcraft/"
    const val HOME = "https://$HOST${PREFIX}index.html"
    private const val ASSET_DIR = "solidcraft"

    /** Versi yang dibundel (dibaca dari build.json), atau null bila APK ini tidak membawa SolidCraft. */
    fun version(assets: AssetManager): String? = try {
        val text = assets.open("$ASSET_DIR/build.json").use { it.readBytes().decodeToString() }
        org.json.JSONObject(text).optString("version").ifBlank { null }
    } catch (_: Exception) {
        null
    }

    /**
     * Baris pertama di `<head>` halaman yang dibundel:
     * - service worker dimatikan: di browser ia menyalin WASM 257 MB ke cache agar situs bisa offline, di APK
     *   semua file sudah lokal sehingga salinan itu hanya membuang memori & penyimpanan setiap kali dibuka;
     * - kepadatan piksel kanvas dibatasi [MAX_PIXEL_RATIO]: SolidCraft (egui + wgpu) menggambar seluruh layarnya
     *   lewat GPU di kanvas seukuran piksel asli layar (layar 1440p ≈ 3,5×). Pekerjaan GPU WebView berjalan
     *   di thread render aplikasi, jadi kanvas sebesar itu bisa menahan thread utama sampai ANR. Pada 2× jumlah
     *   piksel turun ±3× sementara teks tetap tajam;
     * - ukuran kanvas mengikuti batas itu juga: eframe mengukur kanvas dari
     *   `ResizeObserverEntry.devicePixelContentBoxSize` (piksel asli layar, 3,5×) tetapi membagi dengan
     *   `devicePixelRatio` yang sudah dibatasi (2×). Hasilnya egui mengira layar 1,75× lebih lebar: UI mengecil ke
     *   tata letak desktop dan setiap sentuhan jatuh di tempat lain. Tanpa properti itu eframe memakai
     *   `contentBoxSize × devicePixelRatio`, jadi kanvas, tata letak, dan sentuhan memakai skala yang sama;
     * - penangkap ekspor ([WebHolder.SHIM]) dipasang sebelum skrip halaman berjalan.
     */
    internal fun headScript(shim: String) =
        "<script>try{delete Navigator.prototype.serviceWorker}catch(e){}\n$PIXEL_RATIO_CAP\n$CANVAS_SIZE_FROM_CAP\n" +
            "$shim\n</script>"

    internal const val MAX_PIXEL_RATIO = 2

    private const val PIXEL_RATIO_CAP =
        "try{var d=Object.getOwnPropertyDescriptor(window,'devicePixelRatio')||" +
            "Object.getOwnPropertyDescriptor(Window.prototype,'devicePixelRatio');" +
            "if(d&&d.get){Object.defineProperty(window,'devicePixelRatio',{configurable:true,enumerable:true," +
            "get:function(){return Math.min(d.get.call(window),$MAX_PIXEL_RATIO)}})}}catch(e){}"

    internal const val CANVAS_SIZE_FROM_CAP =
        "try{delete ResizeObserverEntry.prototype.devicePixelContentBoxSize}catch(e){}"

    internal fun patchIndex(html: String, shim: String): String {
        val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html) ?: return headScript(shim) + html
        return html.substring(0, head.range.last + 1) + headScript(shim) + html.substring(head.range.last + 1)
    }

    /** Jenis isi per ekstensi; WebAssembly wajib `application/wasm` agar bisa dikompilasi sambil diunduh. */
    internal fun mimeOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "wasm" -> "application/wasm"
        "css" -> "text/css"
        "json" -> "application/json"
        "webmanifest" -> "application/manifest+json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "txt" -> "text/plain"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "woff2" -> "font/woff2"
        else -> "application/octet-stream"
    }

    /**
     * Path aset untuk [url], atau null bila bukan milik bundel. Path dengan `..`, `\`, atau segmen kosong
     * ditolak sehingga halaman tidak bisa membaca aset lain di APK.
     */
    internal fun assetPath(url: Uri): String? {
        if (url.scheme != "https" || url.host != HOST) return null
        val path = url.path ?: return null
        if (!path.startsWith(PREFIX)) return null
        val rel = path.removePrefix(PREFIX).ifEmpty { "index.html" }
        val parts = rel.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it.contains('\\') }) return null
        return "$ASSET_DIR/$rel"
    }

    /** Respons untuk permintaan ke bundel; null = bukan milik bundel (WebView memprosesnya seperti biasa). */
    fun intercept(assets: AssetManager, request: WebResourceRequest, shim: String): WebResourceResponse? =
        respond(request.url, request.method) { assets.open(it) }.let { r -> r?.toWebResponse(shim) }

    internal class Reply(val status: Int, val mime: String, val path: String?, val body: InputStream?)

    internal fun respond(url: Uri, method: String?, open: (String) -> InputStream): Reply? {
        if (url.scheme != "https" || url.host != HOST) return null
        val path = assetPath(url) ?: return Reply(404, "text/plain", null, null)
        if (method != null && method != "GET" && method != "HEAD") return Reply(405, "text/plain", path, null)
        val stream = try {
            open(path)
        } catch (_: FileNotFoundException) {
            return Reply(404, "text/plain", path, null)
        } catch (_: java.io.IOException) {
            return Reply(404, "text/plain", path, null)
        }
        return Reply(200, mimeOf(path), path, stream)
    }

    private fun Reply.toWebResponse(shim: String): WebResourceResponse {
        val headers = mapOf("Cache-Control" to "no-cache")
        val stream = body
        if (status != 200 || stream == null) {
            val reason = if (status == 405) "Method Not Allowed" else "Not Found"
            return WebResourceResponse(mime, "utf-8", status, reason, headers, ByteArrayInputStream(ByteArray(0)))
        }
        val data = if (path == "$ASSET_DIR/index.html") {
            val html = stream.use { it.readBytes().decodeToString() }
            ByteArrayInputStream(patchIndex(html, shim).encodeToByteArray())
        } else {
            stream
        }
        val charset = if (mime.startsWith("text/") || mime.endsWith("json") || mime.endsWith("+xml")) "utf-8" else null
        return WebResourceResponse(mime, charset, 200, "OK", headers, data)
    }
}
