package id.studio3d.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import id.studio3d.app.agents.VideoMaker
import id.studio3d.app.core.Channel
import id.studio3d.app.core.ChannelSettings
import id.studio3d.app.core.Job
import id.studio3d.app.core.Platform
import id.studio3d.app.core.Storyboard
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

fun Platform.accent(): Int = when (this) {
    Platform.YOUTUBE -> 0xEC4647
    Platform.TIKTOK -> 0x00B894
    Platform.INSTAGRAM -> 0x8A2F9E
    Platform.FACEBOOK -> 0x257DE0
}

class RenderSpec(val width: Int, val height: Int, val fps: Int, val bitrate: Int) {
    companion object {
        val FULL_HD = RenderSpec(1080, 1920, 30, 7_500_000)
        val HD = RenderSpec(720, 1280, 30, 5_000_000)
    }
}

/** Bahan khusus satu video: model buatan SolidCraft per nomor shot dan foto produk. */
class Extras(val models: Map<Int, File> = emptyMap(), val photo: Bitmap? = null)

/** Mengubah storyboard menjadi MP4 vertikal: Filament → MediaCodec H.264, suara + musik → AAC. */
class VideoStudio(
    private val context: Context,
    private val spec: () -> RenderSpec,
    private val language: () -> String,
    private val photoOf: (Job) -> String?,
    private val voice: Voice,
    private val onSkippedModel: (String) -> Unit,
) : VideoMaker {
    override suspend fun make(job: Job, channel: Channel, progress: (Int) -> Unit): File {
        val photo = photoOf(job)?.let { path ->
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(path, it) }
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / 1024).coerceAtLeast(1) })
        }
        val out = File(File(context.filesDir, "video").apply { mkdirs() }, "${job.id}.mp4")
        render(
            checkNotNull(job.storyboard), job.platform.accent(), channel.settings, spec(), out,
            Extras(job.models.mapValues { File(it.value) }, photo),
            progress,
        )
        return out
    }

    suspend fun render(board: Storyboard, accent: Int, settings: ChannelSettings, spec: RenderSpec, out: File, extras: Extras = Extras(), progress: (Int) -> Unit) {
        val clips = voice.speak(board.shots.map { it.narration }, language(), settings)
        val gap = (GAP * SAMPLE_RATE).toInt()
        val sound = FloatArray(clips.sumOf { it.samples.size + gap })
        val starts = IntArray(clips.size)
        var at = 0
        clips.forEachIndexed { i, c -> starts[i] = at; c.samples.copyInto(sound, at); at += c.samples.size + gap }
        val audio = AacEncoder.encode(Audio.mix(sound, Audio.music(board.music, sound.size, board.hashCode())))

        // Konteks OpenGL terikat pada satu thread.
        val thread = Executors.newSingleThreadExecutor { Thread(it, "render3d") }.asCoroutineDispatcher()
        val part = File(out.path + ".part")
        try {
            withContext(thread) { video(board, clips, starts, sound, audio, accent, spec, extras, part, progress) }
            check(part.renameTo(out)) { "Tidak bisa menyimpan video" }
        } finally {
            part.delete()
            thread.close()
        }
    }

    private suspend fun video(
        board: Storyboard, clips: List<VoiceClip>, starts: IntArray, voice: FloatArray, audio: EncodedAudio,
        accent: Int, spec: RenderSpec, extras: Extras, file: File, progress: (Int) -> Unit,
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, spec.width, spec.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, spec.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, spec.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val sink = Sink(codec, muxer, audio)
            val stage = Stage3D(surface, spec.width, spec.height, context.assets.open("robot.glb").use { it.readBytes() }, accent, extras.photo)
            try {
                val overlay = Overlay(spec.width, spec.height, accent or (0xFF shl 24))
                val frames = (voice.size.toLong() * spec.fps / SAMPLE_RATE).toInt()
                var index = -1
                var words = emptyList<WordTime>()
                for (f in 0 until frames) {
                    coroutineContext.ensureActive()
                    val sample = (f.toLong() * SAMPLE_RATE / spec.fps).toInt()
                    val now = starts.indexOfLast { it <= sample }
                    if (now != index) {
                        index = now
                        words = timeWords(board.shots[now].narration, clips[now].seconds)
                        if (!stage.begin(board.shots[now], now, extras.models[now]?.takeIf { it.exists() }?.readBytes())) onSkippedModel("Model 3D untuk adegan ${now + 1} tidak bisa dibuka, dipakai properti bawaan")
                    }
                    val t = (sample - starts[now]) / SAMPLE_RATE.toFloat()
                    if (overlay.draw(words, t, board.shots[now].headline)) stage.setOverlay(overlay.bitmap)
                    stage.frame(t, t / (clips[now].seconds + GAP), Audio.loudness(voice, sample / SAMPLE_RATE.toFloat()), f * 1_000_000_000L / spec.fps)
                    sink.drain(false)
                    if (f % spec.fps == 0) progress(f * 100 / frames)
                }
                codec.signalEndOfInputStream()
                sink.drain(true)
            } finally {
                stage.close()
                surface.release()
            }
            muxer.stop()
            codec.stop()
        } finally {
            codec.release()
            muxer.release()
        }
    }

    private class Sink(private val codec: MediaCodec, private val muxer: MediaMuxer, private val audio: EncodedAudio) {
        private val info = MediaCodec.BufferInfo()
        private var video = -1
        private var sound = -1
        private var next = 0

        fun drain(toEnd: Boolean) {
            while (true) {
                val i = codec.dequeueOutputBuffer(info, if (toEnd) 100_000 else 0)
                when {
                    i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!toEnd) return
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        video = muxer.addTrack(codec.outputFormat)
                        sound = muxer.addTrack(audio.format)
                        muxer.start()
                    }
                    i >= 0 -> {
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0) {
                            writeAudio(info.presentationTimeUs)
                            muxer.writeSampleData(video, codec.getOutputBuffer(i)!!, info)
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { writeAudio(Long.MAX_VALUE); return }
                    }
                }
            }
        }

        private fun writeAudio(until: Long) {
            while (next < audio.packets.size && audio.packets[next].us <= until) {
                val p = audio.packets[next++]
                val b = MediaCodec.BufferInfo().apply { set(0, p.data.size, p.us, MediaCodec.BUFFER_FLAG_KEY_FRAME) }
                muxer.writeSampleData(sound, ByteBuffer.wrap(p.data), b)
            }
        }
    }

    private companion object { const val GAP = 0.18f }
}

class AudioPacket(val data: ByteArray, val us: Long)
class EncodedAudio(val format: MediaFormat, val packets: List<AudioPacket>)

object AacEncoder {
    fun encode(mono: FloatArray): EncodedAudio {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            codec.start()
            val info = MediaCodec.BufferInfo()
            val packets = mutableListOf<AudioPacket>()
            var format: MediaFormat? = null
            var pos = 0
            var fed = false
            while (true) {
                if (!fed) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                    val b = codec.getInputBuffer(i)!!.apply { clear() }
                    val n = minOf(b.remaining() / 4, mono.size - pos)
                    val us = pos * 1_000_000L / SAMPLE_RATE
                    val shorts = b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                    for (k in 0 until n) { val s = (mono[pos + k].coerceIn(-1f, 1f) * 32767).toInt().toShort(); shorts.put(s); shorts.put(s) }
                    pos += n
                    fed = pos >= mono.size
                    codec.queueInputBuffer(i, 0, n * 4, us, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
                if (o >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val data = ByteArray(info.size)
                        codec.getOutputBuffer(o)!!.apply { position(info.offset); get(data) }
                        packets += AudioPacket(data, info.presentationTimeUs)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return EncodedAudio(checkNotNull(format) { "Encoder audio tidak memberi format" }, packets)
        } finally {
            codec.release()
        }
    }
}
