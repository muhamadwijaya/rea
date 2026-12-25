package id.studio3d.app.clip

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import id.studio3d.app.agents.SpokenWord
import id.studio3d.app.agents.VideoMaker
import id.studio3d.app.core.AppJson
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ClipSource
import id.studio3d.app.core.Job
import id.studio3d.app.core.Store
import id.studio3d.app.render.Overlay
import id.studio3d.app.render.RenderSpec
import id.studio3d.app.render.WordTime
import id.studio3d.app.render.accent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Bagian Android dari clipper; dipisah supaya alurnya bisa diuji tanpa ponsel. */
interface ClipTools {
    /** Mengunduh [ClipSource.uri] dan mengembalikan alamat berkas lokalnya. */
    suspend fun download(source: ClipSource): String
    suspend fun transcribe(source: ClipSource): List<SpokenWord>
    fun forget(id: String)
}

/** Memotong video panjang menjadi klip 9:16 berteks dengan Media3 (encoder perangkat keras ponsel). */
@OptIn(UnstableApi::class)
class Clipper(
    private val context: Context,
    private val store: Store,
    private val spec: () -> RenderSpec,
    private val listen: suspend (File) -> List<SpokenWord>,
) : ClipTools, VideoMaker {
    private val dir get() = File(context.filesDir, "klip").apply { mkdirs() }
    private val words = ListSerializer(SpokenWord.serializer())
    private val client = OkHttpClient()

    override suspend fun download(source: ClipSource): String = withContext(Dispatchers.IO) {
        val out = File(dir, "${source.id}.mp4")
        val part = File(out.path + ".part")
        client.newCall(Request.Builder().url(source.uri).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Video tidak bisa diunduh: HTTP ${r.code}")
            val type = r.header("Content-Type").orEmpty()
            if (!type.startsWith("video/") && !type.startsWith("application/octet-stream")) {
                throw IOException("Tautan ini bukan berkas video langsung. Unduh videonya dulu, lalu pilih dari ponsel")
            }
            part.outputStream().use { r.body!!.byteStream().copyTo(it) }
        }
        check(part.renameTo(out)) { "Video tidak bisa disimpan" }
        Uri.fromFile(out).toString()
    }

    override suspend fun transcribe(source: ClipSource): List<SpokenWord> {
        val saved = File(dir, "${source.id}.json")
        if (saved.exists()) return AppJson.decodeFromString(words, saved.readText())
        val audio = File(dir, "${source.id}.m4a")
        try {
            export(EditedMediaItem.Builder(MediaItem.fromUri(source.uri)).setRemoveVideo(true).build(), audio) { }
            return listen(audio).also { saved.writeText(AppJson.encodeToString(words, it)) }
        } finally {
            audio.delete()
        }
    }

    override fun forget(id: String) { dir.listFiles()?.filter { it.name.startsWith("$id.") }?.forEach { it.delete() } }

    override suspend fun make(job: Job, channel: Channel, progress: (Int) -> Unit): File {
        val cut = checkNotNull(job.clip)
        val out = File(File(context.filesDir, "video").apply { mkdirs() }, "${job.id}.mp4")
        // Potongan yang sama untuk platform lain tidak perlu dirender dua kali.
        store.state.value.jobs.firstOrNull { it.id != job.id && it.clip == cut && it.videoPath?.let(::File)?.exists() == true }?.let {
            return withContext(Dispatchers.IO) { File(it.videoPath!!).copyTo(out, overwrite = true) }
        }
        val source = store.state.value.sources.firstOrNull { it.id == cut.sourceId } ?: throw IOException("Video sumber sudah dihapus")
        val captions = Transcript.captions(transcribe(source), cut.start, cut.end)
        cut(source.uri, cut.start, cut.end, captions, source.crop, spec(), job.platform.accent(), out, progress)
        return out
    }

    suspend fun cut(uri: String, start: Double, end: Double, captions: List<WordTime>, crop: Boolean, spec: RenderSpec, accent: Int, out: File, progress: (Int) -> Unit) {
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs((start * 1000).toLong()).setEndPositionMs((end * 1000).toLong()).build(),
        ).build()
        val frame = Presentation.createForWidthAndHeight(spec.width, spec.height, if (crop) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT)
        val text = OverlayEffect(listOf(CaptionOverlay(captions, Overlay(spec.width, spec.height, accent or (0xFF shl 24)))))
        export(EditedMediaItem.Builder(item).setEffects(Effects(emptyList(), listOf(frame, text))).build(), out, spec.bitrate, progress)
    }

    /** Transformer harus dipakai dari thread yang punya Looper. */
    private suspend fun export(item: EditedMediaItem, out: File, bitrate: Int = 0, progress: (Int) -> Unit) = withContext(Dispatchers.Main) {
        val part = File(out.path + ".part")
        val done = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC).apply {
            if (bitrate > 0) {
                setVideoMimeType(MimeTypes.VIDEO_H264)
                setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build())
            }
        }.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, result: ExportResult) { done.complete(Unit) }
            override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                done.completeExceptionally(IOException("Video tidak bisa diproses: ${e.errorCodeName}", e))
            }
        }).build()
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(item).build()).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
        try {
            transformer.start(composition, part.path)
            val holder = ProgressHolder()
            while (!done.isCompleted) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
                delay(300)
            }
            done.await()
            check(part.renameTo(out)) { "Tidak bisa menyimpan video" }
        } finally {
            transformer.cancel()
            part.delete()
        }
    }

    private class CaptionOverlay(private val words: List<WordTime>, private val overlay: Overlay) : BitmapOverlay() {
        private var shown: Bitmap = overlay.bitmap.copy(Bitmap.Config.ARGB_8888, false)
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = presentationTimeUs / 1e6f
            // Teks hilang saat jeda bicara yang panjang.
            val now = words.indexOfFirst { t < it.end }.takeIf { it >= 0 && words[it].start - t < 0.6f } ?: -1
            val from = now / 3 * 3
            if (overlay.draw(if (now < 0) emptyList() else words.subList(from, minOf(from + 3, words.size)), t, "")) shown = overlay.bitmap.copy(Bitmap.Config.ARGB_8888, false)
            return shown
        }
    }
}
