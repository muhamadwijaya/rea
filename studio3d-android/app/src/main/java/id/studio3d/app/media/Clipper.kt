package id.studio3d.app.media

import android.content.Context
import android.graphics.Bitmap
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
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import id.studio3d.app.core.WordTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException

/** Potongan video yang diminta inti Rust, dalam detik. */
@Serializable
class Cut(
    val uri: String, val start: Double, val end: Double, val words: List<WordTime>, val crop: Boolean,
    val width: Int, val height: Int, val bitrate: Int, val accent: Int, val out: String, val logo: String? = null, val roam: Boolean = false,
)

/** Memotong video panjang menjadi klip 9:16 berteks dengan Media3 (encoder perangkat keras ponsel). */
@OptIn(UnstableApi::class)
class Clipper(private val context: Context) {
    fun audio(uri: String, out: String, stopped: () -> Boolean) =
        one(EditedMediaItem.Builder(MediaItem.fromUri(uri)).setRemoveVideo(true).build(), File(out), 0, stopped)

    fun cut(c: Cut, stopped: () -> Boolean) {
        val item = MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs((c.start * 1000).toLong()).setEndPositionMs((c.end * 1000).toLong()).build(),
        ).build()
        val frame = Presentation.createForWidthAndHeight(c.width, c.height, if (c.crop) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT)
        val text = OverlayEffect(listOf(CaptionOverlay(c.words, Overlay(c.width, c.height, c.accent or (0xFF shl 24), logo = c.logo, roam = c.out.hashCode().takeIf { c.roam }))))
        one(EditedMediaItem.Builder(item).setEffects(Effects(emptyList(), listOf(frame, text))).build(), File(c.out), c.bitrate, stopped)
    }

    private fun one(item: EditedMediaItem, out: File, bitrate: Int, stopped: () -> Boolean) =
        export(context, Composition.Builder(EditedMediaItemSequence.Builder(item).build()).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build(), out, bitrate, stopped)
    private class CaptionOverlay(private val words: List<WordTime>, private val overlay: Overlay) : BitmapOverlay() {
        private var shown: Bitmap = overlay.bitmap.copy(Bitmap.Config.ARGB_8888, false)
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = presentationTimeUs / 1e6f
            // Teks hilang saat jeda bicara yang panjang.
            val now = words.indexOfFirst { t < it.end }.takeIf { it >= 0 && words[it].start - t < 0.6f } ?: -1
            val from = now / 3 * 3
            if (overlay.draw(if (now < 0) emptyList() else words.subList(from, minOf(from + 3, words.size)), t, "", at = t)) shown = overlay.bitmap.copy(Bitmap.Config.ARGB_8888, false)
            return shown
        }
    }
}

/** Transformer harus dipakai dari thread yang punya Looper, jadi thread pemanggil menunggu thread utama. */
@OptIn(UnstableApi::class)
internal fun export(context: Context, composition: Composition, out: File, bitrate: Int, stopped: () -> Boolean) = runBlocking(Dispatchers.Main) {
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
    try {
        transformer.start(composition, part.path)
        while (!done.isCompleted) {
            if (stopped()) throw IOException("Pemotongan dihentikan")
            delay(300)
        }
        done.await()
        check(part.renameTo(out)) { "Tidak bisa menyimpan video" }
    } finally {
        transformer.cancel()
        part.delete()
    }
}
