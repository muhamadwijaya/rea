package id.studio3d.app

import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.SecretKeys
import id.studio3d.app.media.Clipper
import id.studio3d.app.media.Narrator
import id.studio3d.app.media.Renderer
import id.studio3d.app.media.TikTok
import id.studio3d.app.media.TikTokDesk
import id.studio3d.app.work.CompanyWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicInteger

/** Hal-hal yang hanya bisa dilakukan lewat Android, dipanggil oleh inti Rust: kunci terenkripsi, GPU, encoder, dan suara bawaan. */
class Phone(private val app: StudioApp) {
    /** Persen render yang sedang berjalan. */
    val progress = MutableStateFlow(0)
    private val halts = AtomicInteger()
    private val tiktok by lazy { TikTokDesk(app) }

    fun on(cmd: String, arg: JsonElement): JsonElement {
        val start = halts.get()
        val stopped = { halts.get() != start }
        when (cmd) {
            "secret" -> return JsonPrimitive(app.secrets[arg.jsonPrimitive.content])
            "secrets" -> { if (arg.jsonObject[SecretKeys.TT_WEB] == JsonNull) Handler(Looper.getMainLooper()).post { TikTok.forget() }; app.secrets.put(*arg.jsonObject.map { (k, v) -> k to v.jsonPrimitive.contentOrNull }.toTypedArray()) }
            "tiktok" -> return arg.jsonObject.let { tiktok.run(it.getValue("act").jsonPrimitive.content, it.getValue("post"), stopped) }
            "dns" -> return JsonArray(servers().map(::JsonPrimitive))
            "say" -> return JsonArray(Narrator(app).speak(AppJson.decodeFromJsonElement(arg)).map { JsonPrimitive(it) })
            "film" -> return Renderer(app).run(cmd, arg, stopped) { progress.value = it }
            "stills", "page" -> return Renderer(app).run(cmd, arg, stopped)
            "cut" -> Clipper(app).cut(AppJson.decodeFromJsonElement(arg), stopped)
            "audio" -> Clipper(app).audio(arg.jsonObject.getValue("uri").jsonPrimitive.content, arg.jsonObject.getValue("out").jsonPrimitive.content, stopped)
            "open" -> app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(arg.jsonPrimitive.content)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "notify" -> arg.jsonObject.let { CompanyWorker.tell(app, it.getValue("title").jsonPrimitive.content, it.getValue("text").jsonPrimitive.content) }
            "halt" -> halts.incrementAndGet()
            else -> error("Perintah $cmd tidak dikenal")
        }
        return JsonNull
    }

    private fun servers(): List<String> {
        val net = app.getSystemService(Application.CONNECTIVITY_SERVICE) as ConnectivityManager
        return net.getLinkProperties(net.activeNetwork)?.dnsServers.orEmpty().mapNotNull { it.hostAddress }
    }
}
