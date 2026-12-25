package id.studio3d.app

import android.app.Application
import id.studio3d.app.agents.FreeBrain
import id.studio3d.app.agents.Gemini
import id.studio3d.app.agents.Orchestrator
import id.studio3d.app.clip.Clipper
import id.studio3d.app.core.KeystoreSecrets
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Store
import id.studio3d.app.render.RenderSpec
import id.studio3d.app.render.VideoStudio
import id.studio3d.app.render.Voice
import id.studio3d.app.social.FacebookApi
import id.studio3d.app.social.Http
import id.studio3d.app.social.InstagramApi
import id.studio3d.app.social.MetaGraph
import id.studio3d.app.social.TikTokApi
import id.studio3d.app.social.YouTubeApi
import id.studio3d.app.trend.TrendSources
import id.studio3d.app.work.CompanyWorker
import id.studio3d.app.workshop.Sandbox
import id.studio3d.app.workshop.Workshop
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
    val gemini by lazy { Gemini(Http(readMinutes = 15), secrets) }
    val workshop by lazy { Workshop(Sandbox(this, http), store) }
    val brain by lazy { FreeBrain(http, secrets, store, web = workshop::research) }
    private val spec = { if (store.state.value.company.fullHd) RenderSpec.FULL_HD else RenderSpec.HD }
    val video by lazy {
        VideoStudio(
            this, spec,
            language = { store.state.value.company.language },
            photoOf = { job -> store.state.value.product(job.productId)?.photoPath },
            voice = Voice(this, gemini) { store.log(it, isError = true) },
            onSkippedModel = { store.log(it, isError = true) },
        )
    }
    val clipper by lazy {
        Clipper(this, store, spec) { audio ->
            // Bahasa dideteksi otomatis karena video sumber bisa berbahasa apa saja.
            gemini.transcribe(audio, "audio/m4a", emptyList())
        }
    }
    val company by lazy {
        Orchestrator(store, brain, TrendSources(http, youtube)::collect, socials, video, clipper, clipper, workshop::build)
    }

    override fun onCreate() {
        super.onCreate()
        startHeartbeat()
    }

    protected open fun startHeartbeat() = CompanyWorker.schedule(this)
}
