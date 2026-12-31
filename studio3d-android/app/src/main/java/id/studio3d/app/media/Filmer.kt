package id.studio3d.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Native
import id.studio3d.app.core.Shot
import id.studio3d.app.core.WordTime
import id.studio3d.app.core.args
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

private const val SAMPLE_RATE = 48_000

/** Lini masa satu video yang sudah dihitung inti Rust. [talk] kekerasan suara per frame, [sound] WAV 48 kHz mono 16-bit. */
@Serializable
class Film(
    val shots: List<FilmShot>, val talk: List<Float>, val sound: String, val fps: Int, val width: Int, val height: Int, val bitrate: Int,
    val accent: Int, val mascot: String? = null, val size: Float = 1f, val photo: String? = null, val out: String,
    /** Gambar partikel milik pemilik menurut nama efeknya. */ val sprites: Map<String, String> = emptyMap(),
    /** Gaya menara neon, dengan nama channel di pojoknya. */ val neon: Boolean = false, val brand: String = "",
    /** Digambar sebagai kartun 2D. */ val flat: Boolean = false, val troupe: List<Player> = emptyList(), val logo: String? = null, /** Ikonnya berpindah tempat. */ val roam: Boolean = false,
    /** Susunan film ninja 2D; bila ada, gambarnya dibuat inti Rust dan Filament tidak dipakai. */ val anime: JsonElement? = null,
    /** Folder film yang digambar Claude; menang atas [anime]. */ val page: String? = null,
    /** Film panjang. */ val long: Boolean = false, /** [page] berisi animasi HTML milik pemilik. */ val html: Boolean = false,
)
/** Satu gambar kecil per adegan untuk diperiksa sebelum videonya dirender. */
@Serializable class Stills(
    val shots: List<FilmShot>, val accent: Int, val mascot: String? = null, val size: Float = 1f, val photo: String? = null, val dir: String,
    /** Hanya pemandunya yang tampil, menghadap kamera; untuk mengenali siapa dia. */
    val alone: Boolean = false, val neon: Boolean = false, val flat: Boolean = false, val troupe: List<Player> = emptyList(),
)
/** [extras] model tiap benda tambahan dan [cues] detik munculnya, [cuts] pergantian sudut kamera; semuanya dihitung core/src/shots.rs. */
@Serializable class FilmShot(
    val shot: Shot, val start: Float, val seconds: Float, val words: List<WordTime>, val model: String? = null,
    val extras: List<String?> = emptyList(), val cues: List<Float> = emptyList(), val cuts: List<Angle> = emptyList(),
    /** Nomor pemain di [Film.troupe]; -1 pemandunya. */ val cast: List<Int> = emptyList(),
) {
    fun files() = extras.map { it?.let(::File)?.takeIf { f -> f.exists() }?.readBytes() }
}
/** Satu sudut kamera sejak detik [at]. [on]: -1 seluruh adegan, 0 benda utama, 1 dan seterusnya benda tambahan. */
@Serializable class Angle(val at: Float, val view: CameraMove, val on: Int)

/** Mengubah lini masa menjadi MP4 vertikal: Filament → MediaCodec H.264, suara → AAC. Konteks OpenGL-nya terikat pada thread pemanggil. */
class Filmer(private val context: Context, /** Tanpa efek berat; dipakai setelah mesin render sempat mati. */ private val gentle: Boolean = false) {
    /** Juru gambar yang mengerjakan video terakhir sekaligus. */
    private var hands = 1

    /** Mengembalikan nomor adegan yang modelnya tidak bisa dibuka. */
    fun shoot(film: Film, stopped: () -> Boolean, progress: (Int) -> Unit): JsonElement {
        progress(0)
        val wav = ByteBuffer.wrap(File(film.sound).readBytes()).order(ByteOrder.LITTLE_ENDIAN).position(WAV_HEADER) as ByteBuffer
        val audio = AacEncoder.encode(wav.asShortBuffer())
        val out = File(film.out)
        val part = File(out.path + ".part")
        try {
            val skipped = video(film, audio, part, stopped, progress)
            check(part.renameTo(out)) { "Tidak bisa menyimpan video" }
            return args("skipped" to JsonArray(skipped.map(::JsonPrimitive)), "hands" to hands)
        } finally {
            part.delete()
        }
    }

    /** Mengembalikan berkas gambarnya, urut adegan; kosong bila GPU tidak memberi gambar. */
    fun stills(plan: Stills, stopped: () -> Boolean): JsonElement {
        val reader = ImageReader.newInstance(STILL_W, STILL_H, PixelFormat.RGBA_8888, 2)
        val files = mutableListOf<JsonPrimitive>()
        try {
            val stage = Stage3D(reader.surface, STILL_W, STILL_H, context.assets.open("robot.glb").use { it.readBytes() }, plan.accent, plan.photo?.let(::photo), plan.mascot?.let(::read), plan.size, gentle, plan.neon, plan.flat).apply { players = plan.troupe }
            try {
                stage.setOverlay(Bitmap.createBitmap(STILL_W, STILL_H, Bitmap.Config.ARGB_8888))
                for ((i, s) in plan.shots.withIndex()) {
                    if (stopped()) throw IOException("Pratinjau dihentikan")
                    stage.begin(s.shot, i, s.model?.let(::File)?.takeIf { it.exists() }?.readBytes(), s)
                    if (plan.alone) stage.alone()
                    while (true) reader.acquireLatestImage()?.close() ?: break
                    stage.frame(1.6f, 0.4f, 0f, (i + 1) * 1_000_000_000L)
                    val image = next(reader) ?: return JsonArray(emptyList())
                    val picture = image.use {
                        val p = it.planes[0]
                        val wide = Bitmap.createBitmap(p.rowStride / 4, STILL_H, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }
                        Bitmap.createBitmap(wide, 0, 0, STILL_W, STILL_H)
                    }
                    val file = File(plan.dir, "$i.jpg")
                    file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    files += JsonPrimitive(file.path)
                }
            } finally { stage.close() }
        } finally { reader.close() }
        return JsonArray(files)
    }

    private fun next(reader: ImageReader): Image? {
        repeat(100) { reader.acquireLatestImage()?.let { return it }; Thread.sleep(20) }
        return null
    }

    private fun read(path: String) = File(path).takeIf { it.exists() }?.readBytes()

    private fun photo(path: String): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(path, it) }
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / 1024).coerceAtLeast(1) })
    }

    private fun video(film: Film, audio: EncodedAudio, file: File, stopped: () -> Boolean, progress: (Int) -> Unit): List<Int> {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, film.width, film.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, film.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, film.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val skipped = mutableListOf<Int>()
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val sink = Sink(codec, muxer, audio)
            if (film.page != null || film.anime != null) try { drawn(film, surface, sink, stopped, progress); codec.signalEndOfInputStream(); sink.drain(true) } finally { surface.release() }
            else {
            val stage = Stage3D(surface, film.width, film.height, context.assets.open("robot.glb").use { it.readBytes() }, film.accent, film.photo?.let(::photo), film.mascot?.let(::read), film.size, gentle, film.neon, film.flat).apply { sprites = film.sprites; players = film.troupe }
            try {
                val overlay = Overlay(film.width, film.height, film.accent or (0xFF shl 24), film.neon, film.brand, film.shots.size, film.logo, film.talk.size.takeIf { film.roam })
                var index = -1
                for ((f, talk) in film.talk.withIndex()) {
                    if (stopped()) throw IOException("Render dihentikan")
                    val at = f / film.fps.toFloat()
                    val now = film.shots.indexOfLast { it.start <= at }.coerceAtLeast(0)
                    val s = film.shots[now]
                    if (now != index) {
                        index = now
                        if (!stage.begin(s.shot, now, s.model?.let(::File)?.takeIf { it.exists() }?.readBytes(), s, now == film.shots.lastIndex)) skipped += now
                    }
                    val t = at - s.start
                    if (overlay.draw(s.words, t, s.shot.headline, now, at)) stage.setOverlay(overlay.bitmap)
                    stage.frame(t, t / s.seconds, talk, f * 1_000_000_000L / film.fps)
                    sink.drain(false)
                    if (f % film.fps == 0) progress(f * 100 / film.talk.size)
                }
                codec.signalEndOfInputStream()
                sink.drain(true)
            } finally {
                stage.close()
                surface.release()
            }
            }
            muxer.stop()
            codec.stop()
        } finally {
            codec.release()
            muxer.release()
        }
        return skipped
    }

    /** Gambar dari halaman film atau inti Rust ditempel ke encoder, lalu tulisan dan ikon channel di atasnya. */
    private fun drawn(film: Film, surface: android.view.Surface, sink: Sink, stopped: () -> Boolean, progress: (Int) -> Unit) {
        val web: Frames? = film.page?.let { if (film.html) HtmlStage(context, File(it), film.width, film.height, film.fps) else PageFrames(context, it, film.width, film.height, film.fps, if (gentle) 1 else ((Runtime.getRuntime().availableProcessors() + 1) / 2).coerceIn(1, if (film.long) 3 else 4), film.talk.size) }
        val id = if (web == null) Native.animeOpen(film.anime.toString()) else 0L
        try {
            Projector(surface, film.width, film.height).use { screen ->
                val page = ByteBuffer.allocateDirect(film.width * film.height * 4)
                val overlay = Overlay(film.width, film.height, film.accent or (0xFF shl 24), false, film.brand, film.shots.size, film.logo, film.talk.size.takeIf { film.roam })
                for (f in film.talk.indices) {
                    if (stopped()) throw IOException("Render dihentikan")
                    val at = f / film.fps.toFloat(); val now = film.shots.indexOfLast { it.start <= at }.coerceAtLeast(0); val s = film.shots[now]
                    if (web != null) web.next(f, page) else check(Native.animeNext(id, page)) { "Gambar film habis sebelum suaranya selesai" }
                    if (overlay.draw(s.words, at - s.start, s.shot.headline, now, at)) screen.caption(overlay.bitmap)
                    screen.show(page, f * 1_000_000_000L / film.fps)
                    sink.drain(false)
                    if (f % film.fps == 0) progress(f * 100 / film.talk.size)
                }
            }
            hands = web?.hands ?: 1
        } finally { web?.close(); if (web == null) Native.animeClose(id) }
    }

    private companion object { const val WAV_HEADER = 44; const val STILL_W = 288; const val STILL_H = 512 }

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
}

class AudioPacket(val data: ByteArray, val us: Long)
class EncodedAudio(val format: MediaFormat, val packets: List<AudioPacket>)

object AacEncoder {
    fun encode(mono: ShortBuffer): EncodedAudio {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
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
                    val n = minOf(b.remaining() / 4, mono.limit() - pos)
                    val us = pos * 1_000_000L / SAMPLE_RATE
                    val shorts = b.order(ByteOrder.nativeOrder()).asShortBuffer()
                    for (k in 0 until n) { val s = mono[pos + k]; shorts.put(s); shorts.put(s) }
                    pos += n
                    fed = pos >= mono.limit()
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
