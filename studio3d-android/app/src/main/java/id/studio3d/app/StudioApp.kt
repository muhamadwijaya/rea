package id.studio3d.app

import android.app.Application
import id.studio3d.app.agents.ClaudeBrain
import id.studio3d.app.agents.Orchestrator
import id.studio3d.app.core.KeystoreSecrets
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Store
import id.studio3d.app.render.RenderSpec
import id.studio3d.app.render.VideoStudio
import id.studio3d.app.social.FacebookApi
import id.studio3d.app.social.Http
import id.studio3d.app.social.InstagramApi
import id.studio3d.app.social.MetaGraph
import id.studio3d.app.social.TikTokApi
import id.studio3d.app.social.YouTubeApi
import id.studio3d.app.trend.TrendSources
import id.studio3d.app.work.CompanyWorker
import java.io.File

open class StudioApp : Application() {
    val store by lazy { Store(File(filesDir, "perusahaan.json")) }
    val secrets by lazy { KeystoreSecrets(this) }
    private val http by lazy { Http() }
    val youtube by lazy { YouTubeApi(http, secrets) }
    val tiktok by lazy { TikTokApi(http, secrets) }
    val meta by lazy { MetaGraph(http, secrets) }
    val socials by lazy {
        mapOf(
            Platform.YOUTUBE to youtube, Platform.TIKTOK to tiktok,
            Platform.INSTAGRAM to InstagramApi(meta, secrets), Platform.FACEBOOK to FacebookApi(meta, secrets),
        )
    }
    val video by lazy {
        VideoStudio(
            this,
            spec = { if (store.state.value.company.fullHd) RenderSpec.FULL_HD else RenderSpec.HD },
            language = { store.state.value.company.language },
            onSilent = { store.log("Suara Bahasa Indonesia belum terpasang di ponsel, video dibuat tanpa narasi. Pasang lewat Setelan > Text-to-speech.", isError = true) },
        )
    }
    val company by lazy {
        Orchestrator(store, ClaudeBrain(secrets, store), TrendSources(http, youtube)::collect, socials, video)
    }

    override fun onCreate() {
        super.onCreate()
        startHeartbeat()
    }

    protected open fun startHeartbeat() = CompanyWorker.schedule(this)
}
